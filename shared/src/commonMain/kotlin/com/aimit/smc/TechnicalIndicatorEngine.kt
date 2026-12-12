package com.aimit.smc

import com.aimit.domain.model.CandlePoint
import com.aimit.network.LiveMarketTick
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class StructureLabel(val label: String) {
  HH("HH"),
  HL("HL"),
  LH("LH"),
  LL("LL"),
  NONE("--"),
}

enum class TrapType(val label: String) {
  BULL_TRAP("Bull Trap (SL Hunt)"),
  BEAR_TRAP("Bear Trap (SL Hunt)"),
  NONE("No Trap"),
}

enum class OiBuildupType(val label: String) {
  LONG_BUILDUP("Long Buildup"),
  SHORT_BUILDUP("Short Buildup"),
  SHORT_COVERING("Short Covering"),
  LONG_UNWINDING("Long Unwinding"),
  NEUTRAL("Neutral OI"),
}

data class PivotLevels(
  val pivot: Double,
  val r1: Double,
  val r2: Double,
  val s1: Double,
  val s2: Double,
)

data class MacdValues(
  val macdLine: Double,
  val signalLine: Double,
  val histogram: Double,
)

data class TechnicalSnapshot(
  val rsi14: Double,
  val macd: MacdValues,
  val ema9: Double,
  val ema21: Double,
  val ema50: Double,
  val sma200: Double,
  val multiMaBullishAligned: Boolean,
  val multiMaBearishAligned: Boolean,
  val vwap: Double,
  val vwapUpperBand: Double,
  val vwapLowerBand: Double,
  val pivots: PivotLevels,
  val volumeSpikeRatio: Double,
  val priceMomentumPct: Double,
  val deltaPct: Double,
  val cumulativeDelta: Double,
  val marketDepthImbalancePct: Double,
  val openInterest: Long,
  val oiChange: Long,
  val oiBuildup: OiBuildupType,
  val structureSequence: List<StructureLabel>,
  val latestStructureTag: StructureLabel,
  val trapType: TrapType,
  val trapLevel: Double?,
  val priceActionPattern: String,
  val atr14: Double,
)

object TechnicalIndicatorEngine {

  fun computeSnapshot(
    candles: List<CandlePoint>,
    latestTick: LiveMarketTick? = null,
    previousOpenInterest: Long = 0L,
  ): TechnicalSnapshot {
    if (candles.isEmpty()) {
      return TechnicalSnapshot(
        rsi14 = 50.0,
        macd = MacdValues(0.0, 0.0, 0.0),
        ema9 = 0.0,
        ema21 = 0.0,
        ema50 = 0.0,
        sma200 = 0.0,
        multiMaBullishAligned = false,
        multiMaBearishAligned = false,
        vwap = 0.0,
        vwapUpperBand = 0.0,
        vwapLowerBand = 0.0,
        pivots = PivotLevels(0.0, 0.0, 0.0, 0.0, 0.0),
        volumeSpikeRatio = 1.0,
        priceMomentumPct = 0.0,
        deltaPct = 0.0,
        cumulativeDelta = 0.0,
        marketDepthImbalancePct = 0.0,
        openInterest = latestTick?.openInterest ?: 0L,
        oiChange = 0L,
        oiBuildup = OiBuildupType.NEUTRAL,
        structureSequence = emptyList(),
        latestStructureTag = StructureLabel.NONE,
        trapType = TrapType.NONE,
        trapLevel = null,
        priceActionPattern = "Awaiting Data",
        atr14 = 0.0,
      )
    }

    val closes = candles.map { it.close }
    val latest = candles.last()
    val ltp = latestTick?.lastTradedPrice?.takeIf { it > 0.0 } ?: latest.close

    val rsi = computeRsi(closes, 14)
    val macd = computeMacd(closes)
    val ema9 = computeEma(closes, 9)
    val ema21 = computeEma(closes, 21)
    val ema50 = computeEma(closes, 50)
    val sma200 = computeSma(closes, min(200, closes.size))

    val multiBull = ltp > ema9 && ema9 > ema21 && ema21 >= ema50
    val multiBear = ltp < ema9 && ema9 < ema21 && ema21 <= ema50

    val (vwap, vwapStd) = computeSessionVwapWithStd(candles.takeLast(75))
    val pivots = computeStandardPivots(candles)
    val atr14 = computeAtr(candles, 14)

    // Volume with Price Momentum
    val volWindow = candles.takeLast(20)
    val avgVol = volWindow.map { it.volume.toDouble() }.average().coerceAtLeast(1.0)
    val recentVol = latest.volume.toDouble().coerceAtLeast(1.0)
    val volumeSpikeRatio = (recentVol / avgVol).coerceIn(0.1, 10.0)
    val prevCloseRef = candles.getOrNull(candles.size - 4)?.close ?: candles.first().open
    val priceMomentumPct = if (prevCloseRef > 0.0) ((ltp - prevCloseRef) / prevCloseRef) * 100.0 else 0.0

    // Delta & Market Depth Calculation
    var cumDelta = 0.0
    var buyVol = 0.0
    var sellVol = 0.0
    candles.takeLast(14).forEach { c ->
      val range = (c.high - c.low).coerceAtLeast(0.0)
      val wVol = if (c.volume > 0L) c.volume.toDouble() else 1.0
      val buyShare =
        if (range > 0.0) ((c.close - c.low) / range).coerceIn(0.05, 0.95)
        else if (c.close >= c.open) 0.7 else 0.3
      val b = wVol * buyShare
      val s = wVol * (1.0 - buyShare)
      buyVol += b
      sellVol += s
      cumDelta += (b - s)
    }
    val deltaPct = if (buyVol + sellVol > 0.0) ((buyVol - sellVol) / (buyVol + sellVol)) * 100.0 else 0.0

    val depthImbalancePct = computeMarketDepthImbalancePct(latestTick)

    // Open Interest & Change in OI analysis
    val currentOi = latestTick?.openInterest ?: 0L
    val oiChange = if (currentOi > 0L && previousOpenInterest > 0L) currentOi - previousOpenInterest else 0L
    val oiBuildup = classifyOiBuildup(priceMomentumPct, oiChange, currentOi)

    // Swing structure HH / HL / LH / LL
    val sequence = computeSwingSequence(candles)
    val latestTag = sequence.lastOrNull() ?: StructureLabel.NONE

    // Trap & SL Hunt detection
    val (trapType, trapLevel) = detectTrapAndSlHunt(candles)

    // Price Action Candlestick Pattern
    val paPattern = detectPriceActionPattern(candles)

    return TechnicalSnapshot(
      rsi14 = rsi,
      macd = macd,
      ema9 = ema9,
      ema21 = ema21,
      ema50 = ema50,
      sma200 = sma200,
      multiMaBullishAligned = multiBull,
      multiMaBearishAligned = multiBear,
      vwap = vwap,
      vwapUpperBand = vwap + vwapStd,
      vwapLowerBand = vwap - vwapStd,
      pivots = pivots,
      volumeSpikeRatio = volumeSpikeRatio,
      priceMomentumPct = priceMomentumPct,
      deltaPct = deltaPct,
      cumulativeDelta = cumDelta,
      marketDepthImbalancePct = depthImbalancePct,
      openInterest = currentOi,
      oiChange = oiChange,
      oiBuildup = oiBuildup,
      structureSequence = sequence.takeLast(6),
      latestStructureTag = latestTag,
      trapType = trapType,
      trapLevel = trapLevel,
      priceActionPattern = paPattern,
      atr14 = atr14,
    )
  }

  fun computeRsi(closes: List<Double>, period: Int = 14): Double {
    if (closes.size <= period) {
      if (closes.size < 2) return 50.0
      var gains = 0.0
      var losses = 0.0
      for (i in 1 until closes.size) {
        val diff = closes[i] - closes[i - 1]
        if (diff > 0) gains += diff else losses += abs(diff)
      }
      val avgG = gains / (closes.size - 1)
      val avgL = losses / (closes.size - 1)
      if (avgL == 0.0) return if (avgG > 0.0) 80.0 else 50.0
      val rs = avgG / avgL
      return (100.0 - (100.0 / (1.0 + rs))).coerceIn(5.0, 95.0)
    }

    var avgGain = 0.0
    var avgLoss = 0.0
    for (i in 1..period) {
      val diff = closes[i] - closes[i - 1]
      if (diff > 0) avgGain += diff else avgLoss += abs(diff)
    }
    avgGain /= period
    avgLoss /= period

    for (i in (period + 1) until closes.size) {
      val diff = closes[i] - closes[i - 1]
      val g = if (diff > 0) diff else 0.0
      val l = if (diff < 0) abs(diff) else 0.0
      avgGain = (avgGain * (period - 1) + g) / period
      avgLoss = (avgLoss * (period - 1) + l) / period
    }

    if (avgLoss <= 1e-9) return if (avgGain > 0.0) 85.0 else 50.0
    val rs = avgGain / avgLoss
    return (100.0 - (100.0 / (1.0 + rs))).coerceIn(1.0, 99.0)
  }

  fun computeEmaSeries(values: List<Double>, period: Int): List<Double> {
    if (values.isEmpty()) return emptyList()
    val k = 2.0 / (period + 1)
    val result = ArrayList<Double>(values.size)
    var ema = values.first()
    result.add(ema)
    for (i in 1 until values.size) {
      ema = values[i] * k + ema * (1.0 - k)
      result.add(ema)
    }
    return result
  }

  fun computeEma(values: List<Double>, period: Int): Double =
    computeEmaSeries(values, period).lastOrNull() ?: 0.0

  fun computeSma(values: List<Double>, period: Int): Double {
    if (values.isEmpty()) return 0.0
    val slice = values.takeLast(period.coerceAtLeast(1))
    return slice.average()
  }

  fun computeMacd(closes: List<Double>): MacdValues {
    if (closes.size < 2) return MacdValues(0.0, 0.0, 0.0)
    val ema12 = computeEmaSeries(closes, 12)
    val ema26 = computeEmaSeries(closes, 26)
    val macdSeries = ema12.indices.map { idx -> ema12[idx] - ema26[idx] }
    val signalSeries = computeEmaSeries(macdSeries, 9)
    val macdLine = macdSeries.last()
    val signalLine = signalSeries.last()
    return MacdValues(
      macdLine = macdLine,
      signalLine = signalLine,
      histogram = macdLine - signalLine,
    )
  }

  fun computeSessionVwapWithStd(candles: List<CandlePoint>): Pair<Double, Double> {
    if (candles.isEmpty()) return 0.0 to 0.0
    var pvSum = 0.0
    var volSum = 0.0
    val typicals = ArrayList<Double>(candles.size)
    candles.forEach { c ->
      val tp = (c.high + c.low + c.close) / 3.0
      val w = if (c.volume > 0L) c.volume.toDouble() else 1.0
      pvSum += tp * w
      volSum += w
      typicals.add(tp)
    }
    val vwap = if (volSum > 0.0) pvSum / volSum else candles.last().close
    val variance = typicals.map { (it - vwap) * (it - vwap) }.average()
    return vwap to sqrt(variance.coerceAtLeast(0.0))
  }

  fun computeStandardPivots(candles: List<CandlePoint>): PivotLevels {
    if (candles.isEmpty()) return PivotLevels(0.0, 0.0, 0.0, 0.0, 0.0)
    val window = if (candles.size > 12) candles.dropLast(1).takeLast(24) else candles
    val high = window.maxOf { it.high }
    val low = window.minOf { it.low }
    val close = window.last().close
    val p = (high + low + close) / 3.0
    val r1 = 2 * p - low
    val s1 = 2 * p - high
    val r2 = p + (high - low)
    val s2 = p - (high - low)
    return PivotLevels(pivot = p, r1 = r1, r2 = r2, s1 = s1, s2 = s2)
  }

  fun computeAtr(candles: List<CandlePoint>, period: Int = 14): Double {
    val window = candles.takeLast(period + 1)
    if (window.size < 2) {
      val last = candles.last()
      return max(last.high - last.low, last.close * 0.0025)
    }
    var trSum = 0.0
    for (i in 1 until window.size) {
      val curr = window[i]
      val prev = window[i - 1]
      trSum += max(curr.high - curr.low, max(abs(curr.high - prev.close), abs(curr.low - prev.close)))
    }
    return (trSum / (window.size - 1)).coerceAtLeast(candles.last().close * 0.001)
  }

  fun computeMarketDepthImbalancePct(tick: LiveMarketTick?): Double {
    if (tick == null) return 0.0
    val depthBuy = tick.bestFiveBuy.sumOf { it.quantity }.toDouble()
    val depthSell = tick.bestFiveSell.sumOf { it.quantity }.toDouble()
    val totalBuy = if (depthBuy > 0.0) depthBuy else tick.totalBuyQty
    val totalSell = if (depthSell > 0.0) depthSell else tick.totalSellQty
    val sum = totalBuy + totalSell
    return if (sum > 0.0) ((totalBuy - totalSell) / sum) * 100.0 else 0.0
  }

  fun classifyOiBuildup(priceMomentumPct: Double, oiChange: Long, currentOi: Long): OiBuildupType {
    if (currentOi <= 0L || oiChange == 0L) return OiBuildupType.NEUTRAL
    return when {
      priceMomentumPct >= 0.05 && oiChange > 0L -> OiBuildupType.LONG_BUILDUP
      priceMomentumPct <= -0.05 && oiChange > 0L -> OiBuildupType.SHORT_BUILDUP
      priceMomentumPct >= 0.05 && oiChange < 0L -> OiBuildupType.SHORT_COVERING
      priceMomentumPct <= -0.05 && oiChange < 0L -> OiBuildupType.LONG_UNWINDING
      else -> OiBuildupType.NEUTRAL
    }
  }

  fun computeSwingSequence(candles: List<CandlePoint>, lookback: Int = 2): List<StructureLabel> {
    if (candles.size < lookback * 2 + 2) return emptyList()
    val labels = mutableListOf<StructureLabel>()
    var prevHigh: Double? = null
    var prevLow: Double? = null

    for (i in lookback until (candles.size - lookback)) {
      val h = candles[i].high
      val l = candles[i].low
      var isHigh = true
      var isLow = true
      for (offset in 1..lookback) {
        if (h <= candles[i - offset].high || h < candles[i + offset].high) isHigh = false
        if (l >= candles[i - offset].low || l > candles[i + offset].low) isLow = false
      }
      if (isHigh) {
        prevHigh?.let { ph ->
          labels.add(if (h > ph) StructureLabel.HH else StructureLabel.LH)
        }
        prevHigh = h
      }
      if (isLow) {
        prevLow?.let { pl ->
          labels.add(if (l > pl) StructureLabel.HL else StructureLabel.LL)
        }
        prevLow = l
      }
    }
    return labels
  }

  fun detectTrapAndSlHunt(candles: List<CandlePoint>): Pair<TrapType, Double?> {
    if (candles.size < 8) return TrapType.NONE to null
    val recentWindow = candles.dropLast(1).takeLast(12)
    val resistance = recentWindow.maxOf { it.high }
    val support = recentWindow.minOf { it.low }
    val avgVol = recentWindow.map { it.volume.toDouble() }.average().coerceAtLeast(1.0)
    val last = candles.last()
    val range = (last.high - last.low).coerceAtLeast(0.01)
    val upperWickRatio = (last.high - max(last.open, last.close)) / range
    val lowerWickRatio = (min(last.open, last.close) - last.low) / range

    // Bull Trap (Buy-side SL Hunt above resistance & snap back below resistance)
    if (last.high > resistance && last.close < resistance && (upperWickRatio >= 0.35 || last.volume >= avgVol * 1.15)) {
      return TrapType.BULL_TRAP to resistance
    }

    // Bear Trap (Sell-side SL Hunt below support & snap back above support)
    if (last.low < support && last.close > support && (lowerWickRatio >= 0.35 || last.volume >= avgVol * 1.15)) {
      return TrapType.BEAR_TRAP to support
    }

    return TrapType.NONE to null
  }

  fun detectPriceActionPattern(candles: List<CandlePoint>): String {
    if (candles.size < 2) return "Single Bar"
    val curr = candles.last()
    val prev = candles[candles.size - 2]
    val range = (curr.high - curr.low).coerceAtLeast(0.01)
    val body = abs(curr.close - curr.open)
    val upperWick = curr.high - max(curr.open, curr.close)
    val lowerWick = min(curr.open, curr.close) - curr.low

    return when {
      curr.close > curr.open && prev.close < prev.open && curr.close >= prev.open && curr.open <= prev.close ->
        "Bullish Engulfing"
      curr.close < curr.open && prev.close > prev.open && curr.close <= prev.open && curr.open >= prev.close ->
        "Bearish Engulfing"
      lowerWick > body * 2.0 && upperWick < body ->
        "Bullish Hammer / SSL Rejection"
      upperWick > body * 2.0 && lowerWick < body ->
        "Shooting Star / BSL Rejection"
      curr.high <= prev.high && curr.low >= prev.low ->
        "Inside Bar Compression"
      curr.close > prev.high && body / range >= 0.6 ->
        "Bullish Expansion Breakout"
      curr.close < prev.low && body / range >= 0.6 ->
        "Bearish Expansion Breakdown"
      curr.close >= curr.open -> "Bullish Continuation"
      else -> "Bearish Continuation"
    }
  }

  /**
   * Resamples lower-timeframe candles (e.g. 5m) into higher-timeframe candles (e.g. 15m)
   * using real timestamp buckets so Multi-Timeframe verification is always aligned and deterministic.
   */
  fun resampleCandles(candles: List<CandlePoint>, bucketMinutes: Int = 15): List<CandlePoint> {
    if (candles.isEmpty()) return emptyList()
    val bucketMs = bucketMinutes * 60_000L
    return candles
      .sortedBy { it.timestampMs }
      .groupBy { (it.timestampMs / bucketMs) * bucketMs }
      .entries
      .sortedBy { it.key }
      .map { (bucketTs, group) ->
        CandlePoint(
          timestampMs = bucketTs,
          open = group.first().open,
          high = group.maxOf { it.high },
          low = group.minOf { it.low },
          close = group.last().close,
          volume = group.sumOf { it.volume },
        )
      }
  }

  fun format2(value: Double): String {
    val rounded = (value * 100.0).roundToInt() / 100.0
    val whole = rounded.toLong()
    val frac = abs(((rounded - whole) * 100.0).roundToInt()).toString().padStart(2, '0')
    return "$whole.$frac"
  }
}
