package com.aimit.smc

import com.aimit.db.currentTimeMillis
import com.aimit.domain.model.CandlePoint
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class StructureAgent(
  private val swingLookback: Int = 5,
) : SmcAgent {
  override val name: String = "StructureAgent"

  private data class SwingPoint(
    val index: Int,
    val price: Double,
    val timestampMs: Long,
    var broken: Boolean = false,
  )

  override fun analyze(
    token: String,
    timeframe: String,
    candles: List<CandlePoint>,
  ): List<AgentResultItem> {
    val effLookback = if (candles.size >= 20) swingLookback else minOf(swingLookback, 2)
    if (candles.size < effLookback * 2 + 2) return emptyList()

    val now = currentTimeMillis()
    val results = mutableListOf<AgentResultItem>()
    var trend = SmcDirection.NEUTRAL
    var lastSwingHigh: SwingPoint? = null
    var lastSwingLow: SwingPoint? = null

    for (i in (effLookback * 2) until candles.size) {
      val pivotIdx = i - effLookback
      if (isSwingHigh(candles, pivotIdx, effLookback)) {
        lastSwingHigh =
          SwingPoint(
            index = pivotIdx,
            price = candles[pivotIdx].high,
            timestampMs = candles[pivotIdx].timestampMs,
          )
      }
      if (isSwingLow(candles, pivotIdx, effLookback)) {
        lastSwingLow =
          SwingPoint(
            index = pivotIdx,
            price = candles[pivotIdx].low,
            timestampMs = candles[pivotIdx].timestampMs,
          )
      }

      val candle = candles[i]
      val range = max(candle.high - candle.low, 0.01)
      val bodyRatio = abs(candle.close - candle.open) / range

      val highSwing = lastSwingHigh
      if (highSwing != null && !highSwing.broken && candle.close > highSwing.price) {
        highSwing.broken = true
        val isChoch = trend == SmcDirection.BEARISH
        val zoneType = if (isChoch) SmcZoneType.CHOCH else SmcZoneType.BOS
        trend = SmcDirection.BULLISH

        val breakMarginPct = ((candle.close - highSwing.price) / highSwing.price).coerceIn(0.0, 0.02)
        val confidence = (0.55 + bodyRatio * 0.25 + breakMarginPct * 10.0).coerceIn(0.55, 0.96)

        results.add(
          AgentResultItem(
            resultId = "${name}_${token}_${timeframe}_${zoneType.name}_${candle.timestampMs}",
            agentName = name,
            token = token,
            timeframe = timeframe,
            zoneType = zoneType,
            direction = SmcDirection.BULLISH,
            priceLevel = highSwing.price,
            zoneHigh = candle.close,
            zoneLow = highSwing.price,
            confidence = confidence,
            status = ZoneStatus.ACTIVE,
            candleTimestampMs = candle.timestampMs,
            summary =
              "Bullish ${zoneType.label}: candle closed at ${format2(candle.close)} above swing high ${format2(highSwing.price)}",
            createdAt = now,
          )
        )
      }

      val lowSwing = lastSwingLow
      if (lowSwing != null && !lowSwing.broken && candle.close < lowSwing.price) {
        lowSwing.broken = true
        val isChoch = trend == SmcDirection.BULLISH
        val zoneType = if (isChoch) SmcZoneType.CHOCH else SmcZoneType.BOS
        trend = SmcDirection.BEARISH

        val breakMarginPct = ((lowSwing.price - candle.close) / lowSwing.price).coerceIn(0.0, 0.02)
        val confidence = (0.55 + bodyRatio * 0.25 + breakMarginPct * 10.0).coerceIn(0.55, 0.96)

        results.add(
          AgentResultItem(
            resultId = "${name}_${token}_${timeframe}_${zoneType.name}_${candle.timestampMs}",
            agentName = name,
            token = token,
            timeframe = timeframe,
            zoneType = zoneType,
            direction = SmcDirection.BEARISH,
            priceLevel = lowSwing.price,
            zoneHigh = lowSwing.price,
            zoneLow = candle.close,
            confidence = confidence,
            status = ZoneStatus.ACTIVE,
            candleTimestampMs = candle.timestampMs,
            summary =
              "Bearish ${zoneType.label}: candle closed at ${format2(candle.close)} below swing low ${format2(lowSwing.price)}",
            createdAt = now,
          )
        )
      }
    }

    val sequenceTags = TechnicalIndicatorEngine.computeSwingSequence(candles, effLookback).takeLast(4)
    val paPattern = TechnicalIndicatorEngine.detectPriceActionPattern(candles)
    val seqText = if (sequenceTags.isNotEmpty()) sequenceTags.joinToString("→") { it.label } else "--"

    return results
      .map { item ->
        item.copy(
          summary = "${item.summary} • Struct [$seqText] • PA: $paPattern"
        )
      }
      .sortedByDescending { it.candleTimestampMs }
      .take(25)
  }

  private fun isSwingHigh(candles: List<CandlePoint>, idx: Int, lookback: Int): Boolean {
    if (idx < lookback || idx + lookback >= candles.size) return false
    val candidate = candles[idx].high
    for (offset in 1..lookback) {
      if (candidate <= candles[idx - offset].high) return false
      if (candidate < candles[idx + offset].high) return false
    }
    return true
  }

  private fun isSwingLow(candles: List<CandlePoint>, idx: Int, lookback: Int): Boolean {
    if (idx < lookback || idx + lookback >= candles.size) return false
    val candidate = candles[idx].low
    for (offset in 1..lookback) {
      if (candidate >= candles[idx - offset].low) return false
      if (candidate > candles[idx + offset].low) return false
    }
    return true
  }

  private fun format2(v: Double): String {
    val rounded = (v * 100.0).roundToInt() / 100.0
    val whole = rounded.toLong()
    val frac = abs(((rounded - whole) * 100.0).roundToInt()).toString().padStart(2, '0')
    return "$whole.$frac"
  }
}
