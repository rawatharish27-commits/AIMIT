package com.aimit.smc

import com.aimit.db.currentTimeMillis
import com.aimit.domain.model.CandlePoint
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

class OrderBlockAgent(
  private val displacementMultiplier: Double = 1.45,
) : SmcAgent {
  override val name: String = "OrderBlockAgent"

  override fun analyze(
    token: String,
    timeframe: String,
    candles: List<CandlePoint>,
  ): List<AgentResultItem> {
    if (candles.size < 10) return emptyList()

    val now = currentTimeMillis()
    val results = mutableListOf<AgentResultItem>()

    for (i in 5 until candles.size) {
      val avgBody =
        candles.subList(max(0, i - 10), i).map { abs(it.close - it.open) }.average().coerceAtLeast(0.01)
      val impulse = candles[i]
      val prev = candles[i - 1]
      val impulseBody = abs(impulse.close - impulse.open)

      // Bullish Order Block: last bearish candle before strong bullish displacement
      if (
        impulse.close > impulse.open &&
          impulseBody >= avgBody * displacementMultiplier &&
          prev.close < prev.open &&
          impulse.close > prev.high
      ) {
        val obHigh = prev.high
        val obLow = prev.low
        val invalidated = (i + 1 until candles.size).any { j -> candles[j].close < obLow }
        val status = if (invalidated) ZoneStatus.MITIGATED else ZoneStatus.ACTIVE
        val ratio = (impulseBody / avgBody).coerceIn(1.2, 3.0)
        val confidence = ((if (status == ZoneStatus.ACTIVE) 0.62 else 0.42) + (ratio - 1.2) * 0.14).coerceIn(0.45, 0.92)

        results.add(
          AgentResultItem(
            resultId = "${name}_${token}_${timeframe}_BULL_OB_${prev.timestampMs}",
            agentName = name,
            token = token,
            timeframe = timeframe,
            zoneType = SmcZoneType.BULLISH_OB,
            direction = SmcDirection.BULLISH,
            priceLevel = (obHigh + obLow) / 2.0,
            zoneHigh = obHigh,
            zoneLow = obLow,
            confidence = confidence,
            status = status,
            candleTimestampMs = prev.timestampMs,
            summary = "Bullish OB ${format2(obLow)} – ${format2(obHigh)} (${status.label})",
            createdAt = now,
          )
        )
      }

      // Bearish Order Block: last bullish candle before strong bearish displacement
      if (
        impulse.close < impulse.open &&
          impulseBody >= avgBody * displacementMultiplier &&
          prev.close > prev.open &&
          impulse.close < prev.low
      ) {
        val obHigh = prev.high
        val obLow = prev.low
        val invalidated = (i + 1 until candles.size).any { j -> candles[j].close > obHigh }
        val status = if (invalidated) ZoneStatus.MITIGATED else ZoneStatus.ACTIVE
        val ratio = (impulseBody / avgBody).coerceIn(1.2, 3.0)
        val confidence = ((if (status == ZoneStatus.ACTIVE) 0.62 else 0.42) + (ratio - 1.2) * 0.14).coerceIn(0.45, 0.92)

        results.add(
          AgentResultItem(
            resultId = "${name}_${token}_${timeframe}_BEAR_OB_${prev.timestampMs}",
            agentName = name,
            token = token,
            timeframe = timeframe,
            zoneType = SmcZoneType.BEARISH_OB,
            direction = SmcDirection.BEARISH,
            priceLevel = (obHigh + obLow) / 2.0,
            zoneHigh = obHigh,
            zoneLow = obLow,
            confidence = confidence,
            status = status,
            candleTimestampMs = prev.timestampMs,
            summary = "Bearish OB ${format2(obLow)} – ${format2(obHigh)} (${status.label})",
            createdAt = now,
          )
        )
      }
    }

    val snap = TechnicalIndicatorEngine.computeSnapshot(candles)
    val latest = candles.last()
    val maDir =
      when {
        snap.multiMaBullishAligned -> SmcDirection.BULLISH
        snap.multiMaBearishAligned -> SmcDirection.BEARISH
        else -> SmcDirection.NEUTRAL
      }
    val maLabel =
      when (maDir) {
        SmcDirection.BULLISH -> "Multi-MA Bullish (EMA9>21>50)"
        SmcDirection.BEARISH -> "Multi-MA Bearish (EMA9<21<50)"
        SmcDirection.NEUTRAL -> "Multi-MA Mixed"
      }
    results.add(
      AgentResultItem(
        resultId = "${name}_${token}_${timeframe}_PIVOT_MA_${latest.timestampMs}",
        agentName = name,
        token = token,
        timeframe = timeframe,
        zoneType = SmcZoneType.PIVOT_MA,
        direction = maDir,
        priceLevel = snap.pivots.pivot,
        zoneHigh = snap.pivots.r1,
        zoneLow = snap.pivots.s1,
        confidence = if (maDir == SmcDirection.NEUTRAL) 0.55 else 0.76,
        status = ZoneStatus.ACTIVE,
        candleTimestampMs = latest.timestampMs,
        summary =
          "$maLabel • Pivot ${format2(snap.pivots.pivot)} (R1 ${format2(snap.pivots.r1)} / S1 ${format2(snap.pivots.s1)})",
        createdAt = now,
      )
    )

    return results.sortedByDescending { it.candleTimestampMs }.take(22)
  }

  private fun format2(v: Double): String {
    val rounded = (v * 100.0).roundToInt() / 100.0
    val whole = rounded.toLong()
    val frac = abs(((rounded - whole) * 100.0).roundToInt()).toString().padStart(2, '0')
    return "$whole.$frac"
  }
}
