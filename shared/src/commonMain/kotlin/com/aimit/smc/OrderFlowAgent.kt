package com.aimit.smc

import com.aimit.db.currentTimeMillis
import com.aimit.domain.model.CandlePoint
import com.aimit.network.LiveMarketTick
import kotlin.math.abs
import kotlin.math.roundToInt

class OrderFlowAgent(
  private val lookback: Int = 10,
) : SmcAgent {
  override val name: String = "OrderFlowAgent"

  override fun analyze(
    token: String,
    timeframe: String,
    candles: List<CandlePoint>,
  ): List<AgentResultItem> {
    return analyzeWithTick(token, timeframe, candles, latestTick = null)
  }

  fun analyzeWithTick(
    token: String,
    timeframe: String,
    candles: List<CandlePoint>,
    latestTick: LiveMarketTick? = null,
    previousOpenInterest: Long = 0L,
    realTickDeltas: List<Double?>? = null,
  ): List<AgentResultItem> {
    if (candles.isEmpty()) return emptyList()

    val window = candles.takeLast(lookback)
    val latest = window.last()
    val snap = TechnicalIndicatorEngine.computeSnapshot(candles, latestTick, previousOpenInterest)

    val mergedCvd = TickCvdEngine.mergeCvd(candles, realTickDeltas)
    val cvdArr = mergedCvd.cumulativeCvd
    val cvdLen = 12
    val hasCvdHistory = cvdArr.size > cvdLen
    var cvdUp = false
    var cvdDn = false
    var cvdZ = 0.0
    if (cvdArr.isNotEmpty()) {
      var ema = cvdArr[0]
      val k = 2.0 / 25.0
      for (i in 1 until cvdArr.size) {
        ema = k * cvdArr[i] + (1.0 - k) * ema
      }
      if (hasCvdHistory) {
        val lastCvd = cvdArr.last()
        val prevCvd = cvdArr[cvdArr.size - 1 - cvdLen]
        val diff = lastCvd - prevCvd
        cvdUp = diff > 0.0 && lastCvd > ema
        cvdDn = diff < 0.0 && lastCvd < ema
        val recentDiffs =
          (1 until cvdArr.size).map { idx -> cvdArr[idx] - cvdArr[idx - 1] }.takeLast(100)
        val minRequired = if (candles.size >= 21) 20 else 5
        if (recentDiffs.size >= minRequired) {
          val mean = recentDiffs.average()
          val variance =
            recentDiffs.sumOf { (it - mean) * (it - mean) } / (recentDiffs.size - 1).coerceAtLeast(1)
          val std = kotlin.math.sqrt(variance).coerceAtLeast(1e-9)
          cvdZ = diff / (std * kotlin.math.sqrt(cvdLen.toDouble()))
        }
      }
    }

    var buyPressure = 0.0
    var sellPressure = 0.0
    window.forEach { c ->
      val range = (c.high - c.low).coerceAtLeast(0.0)
      val weightVol = if (c.volume > 0L) c.volume.toDouble() else 1.0
      if (range > 0.0) {
        val closeRatio = ((c.close - c.low) / range).coerceIn(0.0, 1.0)
        buyPressure += weightVol * closeRatio
        sellPressure += weightVol * (1.0 - closeRatio)
      } else {
        if (c.close >= c.open) buyPressure += weightVol else sellPressure += weightVol
      }
    }

    val totalCandleVol = (buyPressure + sellPressure).coerceAtLeast(1.0)
    val candleDeltaRatio = (buyPressure - sellPressure) / totalCandleVol

    val bookDeltaRatio =
      if (latestTick != null && (latestTick.totalBuyQty + latestTick.totalSellQty) > 0.0) {
        val totalBook = latestTick.totalBuyQty + latestTick.totalSellQty
        (latestTick.totalBuyQty - latestTick.totalSellQty) / totalBook
      } else {
        null
      }

    val combinedDelta =
      if (bookDeltaRatio != null) candleDeltaRatio * 0.65 + bookDeltaRatio * 0.35
      else candleDeltaRatio

    val oiBoost =
      when (snap.oiBuildup) {
        OiBuildupType.LONG_BUILDUP, OiBuildupType.SHORT_COVERING -> 0.08
        OiBuildupType.SHORT_BUILDUP, OiBuildupType.LONG_UNWINDING -> -0.08
        OiBuildupType.NEUTRAL -> 0.0
      }

    val cvdBiasBoost =
      when {
        cvdUp -> 0.14
        cvdDn -> -0.14
        else -> 0.0
      }

    val finalScore = combinedDelta + oiBoost + cvdBiasBoost
    val direction =
      when {
        cvdUp && combinedDelta >= -0.05 -> SmcDirection.BULLISH
        cvdDn && combinedDelta <= 0.05 -> SmcDirection.BEARISH
        finalScore >= 0.10 -> SmcDirection.BULLISH
        finalScore <= -0.10 -> SmcDirection.BEARISH
        else -> SmcDirection.NEUTRAL
      }

    val deltaPct = (combinedDelta * 100.0).roundToInt()
    val volMult = ((snap.volumeSpikeRatio * 10.0).roundToInt() / 10.0)
    val cvdZRounded = (cvdZ * 100.0).roundToInt() / 100.0
    val confidence =
      (0.52 + abs(finalScore) * 0.65 + if (cvdUp || cvdDn) 0.10 else 0.0)
        .coerceIn(0.50, 0.95)
    val now = currentTimeMillis()

    val cvdLabel =
      when {
        cvdUp -> "CVD▲ (Z=${if (cvdZRounded >= 0) "+" else ""}$cvdZRounded)"
        cvdDn -> "CVD▼ (Z=$cvdZRounded)"
        else -> "CVD Neutral"
      }
    val covNote = if (mergedCvd.coveragePct > 0) " • TickCov ${mergedCvd.coveragePct}%" else " • Proxy"
    val bookNote =
      if (bookDeltaRatio != null) " • Depth ${(bookDeltaRatio * 100).roundToInt()}%"
      else ""
    val oiNote =
      if (snap.openInterest > 0L) " • OI ${snap.openInterest} (${snap.oiBuildup.label})"
      else ""

    return listOf(
      AgentResultItem(
        resultId = "${name}_${token}_${timeframe}_${latest.timestampMs}",
        agentName = name,
        token = token,
        timeframe = timeframe,
        zoneType = SmcZoneType.ORDER_FLOW,
        direction = direction,
        priceLevel = latest.close,
        zoneHigh = latest.high,
        zoneLow = latest.low,
        confidence = confidence,
        status = ZoneStatus.ACTIVE,
        candleTimestampMs = latest.timestampMs,
        summary = "$cvdLabel$covNote • Delta ${if (deltaPct >= 0) "+" else ""}$deltaPct% • Vol ${volMult}x$bookNote$oiNote",
        createdAt = now,
      )
    )
  }
}
