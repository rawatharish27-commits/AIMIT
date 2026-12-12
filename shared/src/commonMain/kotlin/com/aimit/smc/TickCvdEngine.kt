package com.aimit.smc

import com.aimit.domain.model.CandlePoint
import com.aimit.network.IstDateTimeUtil
import com.aimit.network.LiveMarketTick
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Tick-level Cumulative Volume Delta (CVD) engine ported 1:1 from Python `tick_cvd.py`.
 *
 * Classifies each live WebSocket volume chunk as buyer- or seller-initiated using:
 * 1. Quote rule against Best-5 Bid/Ask (`price >= ask -> +1`, `price <= bid -> -1`, else vs mid)
 * 2. Tick rule fallback (`price > prev -> +1`, `price < prev -> -1`, else `prevSide`)
 *
 * Unobserved / partially observed historical bars automatically fall back to the candle
 * volume-delta proxy inside [mergeCvd] so the CVD series is always continuous.
 */
class TickCvdEngine(
  val minTicks: Int = 30,
  val maxStartGapSec: Double = 20.0,
) {
  data class BarDeltaBucket(
    var delta: Double = 0.0,
    var tickCount: Int = 0,
    var firstGapSec: Double = Double.MAX_VALUE,
  )

  private data class TokenTracker(
    var prevVol: Long? = null,
    var prevPrice: Double? = null,
    var prevSide: Int = 0,
    val bars: MutableMap<Long, BarDeltaBucket> = LinkedHashMap(),
  )

  data class MergedCvdSeries(
    val perBarDelta: DoubleArray,
    val cumulativeCvd: DoubleArray,
    val coverageRatio: Double,
    val coveragePct: Int,
  )

  private val trackers = HashMap<String, TokenTracker>()

  fun onTick(
    tick: LiveMarketTick,
    exchangeSegment: String = "NSE",
    tfMs: Long = 300_000L,
  ): Boolean {
    if (tick.token.isBlank() || tick.lastTradedPrice <= 0.0 || tick.exchangeTimestampMs <= 0L) {
      return false
    }
    if (!isInTickSession(tick.exchangeTimestampMs, exchangeSegment)) {
      return false
    }

    val tracker = trackers.getOrPut(tick.token) { TokenTracker() }
    val price = tick.lastTradedPrice
    val side = classifySide(tick, tracker)

    val dv: Long
    if (tick.volumeForDay > 0L) {
      val prevVol = tracker.prevVol
      if (prevVol == null || tick.volumeForDay < prevVol) {
        // First tick observed OR new session volume rollover
        tracker.prevVol = tick.volumeForDay
        tracker.prevPrice = price
        return false
      }
      dv = tick.volumeForDay - prevVol
      tracker.prevVol = tick.volumeForDay
    } else {
      val prevPrice = tracker.prevPrice
      if (prevPrice == null) {
        tracker.prevPrice = price
        return false
      }
      dv = tick.lastTradedQty.coerceAtLeast(0L)
    }

    tracker.prevPrice = price
    if (side != 0) {
      tracker.prevSide = side
    }

    val barOpenMs = alignToIstBucket(tick.exchangeTimestampMs, tfMs)
    val gapSec = ((tick.exchangeTimestampMs - barOpenMs).coerceAtLeast(0L)) / 1000.0
    val bucket =
      tracker.bars[barOpenMs]
        ?: BarDeltaBucket(delta = 0.0, tickCount = 0, firstGapSec = gapSec).also {
          if (tracker.bars.size > 600) {
            val oldest = tracker.bars.keys.firstOrNull()
            if (oldest != null) tracker.bars.remove(oldest)
          }
          tracker.bars[barOpenMs] = it
        }

    bucket.tickCount += 1
    if (dv > 0L && side != 0) {
      bucket.delta += side * dv.toDouble()
    }
    return true
  }

  fun deltaForCandles(
    token: String,
    candles: List<CandlePoint>,
    tfMs: Long = 300_000L,
  ): List<Double?> {
    val tracker = trackers[token] ?: return List(candles.size) { null }
    return candles.map { c ->
      val barOpen = alignToIstBucket(c.timestampMs, tfMs)
      val rec = tracker.bars[barOpen]
      if (rec != null && rec.tickCount >= minTicks && rec.firstGapSec <= maxStartGapSec) {
        rec.delta
      } else {
        null
      }
    }
  }

  fun barBucketFor(token: String, barOpenMs: Long): BarDeltaBucket? =
    trackers[token]?.bars?.get(barOpenMs)

  fun snapshotCoverage(
    token: String,
    candles: List<CandlePoint>,
    tfMs: Long = 300_000L,
  ): Int {
    if (candles.isEmpty()) return 0
    val deltas = deltaForCandles(token, candles, tfMs)
    val covered = deltas.count { it != null }
    return ((covered.toDouble() / candles.size.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
  }

  fun mergeCvd(
    token: String,
    candles: List<CandlePoint>,
    tfMs: Long = 300_000L,
  ): MergedCvdSeries = mergeCvd(candles, deltaForCandles(token, candles, tfMs))

  companion object {
    private const val IST_OFFSET_MS = 19_800_000L

    fun candleDeltaProxy(candle: CandlePoint): Double {
      val rng = max(candle.high - candle.low, 1e-9)
      val vol = candle.volume.coerceAtLeast(0L).toDouble()
      return vol * (2.0 * candle.close - candle.high - candle.low) / rng
    }

    fun mergeCvd(
      candles: List<CandlePoint>,
      realDeltas: List<Double?>?,
    ): MergedCvdSeries {
      val n = candles.size
      if (n == 0) {
        return MergedCvdSeries(DoubleArray(0), DoubleArray(0), 0.0, 0)
      }
      val deltas = DoubleArray(n)
      val cvd = DoubleArray(n)
      var covered = 0
      var running = 0.0

      for (i in 0 until n) {
        val real = realDeltas?.getOrNull(i)
        val d =
          if (real != null && !real.isNaN()) {
            covered++
            real
          } else {
            candleDeltaProxy(candles[i])
          }
        deltas[i] = d
        running += d
        cvd[i] = running
      }

      val covRatio = covered.toDouble() / n.toDouble()
      val covPct = (covRatio * 100.0).roundToInt().coerceIn(0, 100)
      return MergedCvdSeries(
        perBarDelta = deltas,
        cumulativeCvd = cvd,
        coverageRatio = covRatio,
        coveragePct = covPct,
      )
    }

    fun alignToIstBucket(timestampMs: Long, tfMs: Long): Long {
      if (tfMs <= 0L) return timestampMs
      val istMs = timestampMs + IST_OFFSET_MS
      var q = istMs / tfMs
      if ((istMs xor tfMs) < 0L && q * tfMs != istMs) q--
      return (q * tfMs) - IST_OFFSET_MS
    }

    fun isInTickSession(timestampMs: Long, exchangeSegment: String): Boolean {
      val parts = IstDateTimeUtil.epochMillisToIstParts(timestampMs)
      val secOfDay = parts.hour * 3600 + parts.minute * 60 + parts.second
      return if (exchangeSegment.equals("MCX", ignoreCase = true)) {
        secOfDay in (9 * 3600)..(23 * 3600 + 30 * 60 - 1)
      } else {
        // NSE/NFO/BSE: 09:15:00 .. < 15:30:00 IST
        secOfDay in (9 * 3600 + 15 * 60)..(15 * 3600 + 30 * 60 - 1)
      }
    }

    private fun classifySide(tick: LiveMarketTick, tracker: TokenTracker): Int {
      val price = tick.lastTradedPrice
      val bid = tick.bestFiveBuy.asSequence().filter { it.price > 0.0 }.maxOfOrNull { it.price }
      val ask = tick.bestFiveSell.asSequence().filter { it.price > 0.0 }.minOfOrNull { it.price }

      if (bid != null && ask != null && ask >= bid) {
        if (price >= ask) return +1
        if (price <= bid) return -1
        val mid = 0.5 * (bid + ask)
        if (price > mid) return +1
        if (price < mid) return -1
      }

      val prev = tracker.prevPrice
      return if (prev != null) {
        when {
          price > prev -> +1
          price < prev -> -1
          else -> tracker.prevSide
        }
      } else {
        0
      }
    }
  }
}
