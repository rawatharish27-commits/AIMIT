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
  ): List<AgentResultItem> {
    if (candles.isEmpty()) return emptyList()

    val window = candles.takeLast(lookback)
    val latest = window.last()
    val snap = TechnicalIndicatorEngine.computeSnapshot(candles, latestTick, previousOpenInterest)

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

    val finalScore = combinedDelta + oiBoost
    val direction =
      when {
        finalScore >= 0.10 -> SmcDirection.BULLISH
        finalScore <= -0.10 -> SmcDirection.BEARISH
        else -> SmcDirection.NEUTRAL
      }

    val deltaPct = (combinedDelta * 100.0).roundToInt()
    val volMult = ((snap.volumeSpikeRatio * 10.0).roundToInt() / 10.0)
    val confidence =
      (0.52 + abs(finalScore) * 0.78 + if (snap.volumeSpikeRatio >= 1.25) 0.06 else 0.0)
        .coerceIn(0.50, 0.94)
    val now = currentTimeMillis()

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
        summary = "Delta ${if (deltaPct >= 0) "+" else ""}$deltaPct% • Vol ${volMult}x$bookNote$oiNote",
        createdAt = now,
      )
    )
  }
}
