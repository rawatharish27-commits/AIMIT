package com.aimit.smc

import com.aimit.db.currentTimeMillis
import com.aimit.domain.model.CandlePoint
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

class FvgAgent(
  private val minGapRatio: Double = 0.0001, // minimum 0.01% gap imbalance filter
) : SmcAgent {
  override val name: String = "FvgAgent"

  override fun analyze(
    token: String,
    timeframe: String,
    candles: List<CandlePoint>,
  ): List<AgentResultItem> {
    if (candles.size < 3) return emptyList()

    val now = currentTimeMillis()
    val results = mutableListOf<AgentResultItem>()

    for (i in 0..(candles.size - 3)) {
      val c0 = candles[i]
      val c1 = candles[i + 1]
      val c2 = candles[i + 2]
      val midRange = max(c1.high - c1.low, 0.01)

      // Python indicators.py: bull_fvg[i+2] = df["low"].iloc[i+2] > df["high"].iloc[i]
      if (c2.low > c0.high && c1.close >= c1.open) {
        val gapLow = c0.high
        val gapHigh = c2.low
        val gapSize = gapHigh - gapLow
        if (c1.close > 0.0 && (gapSize / c1.close) >= minGapRatio) {
          val isMitigated = (i + 3 until candles.size).any { j -> candles[j].low <= gapLow }
          val status = if (isMitigated) ZoneStatus.MITIGATED else ZoneStatus.ACTIVE
          val impulseRatio = (gapSize / midRange).coerceIn(0.1, 1.0)
          val confidence =
            ((if (status == ZoneStatus.ACTIVE) 0.70 else 0.45) + impulseRatio * 0.24)
              .coerceIn(0.45, 0.95)

          results.add(
            AgentResultItem(
              resultId = "${name}_${token}_${timeframe}_BULL_${c1.timestampMs}",
              agentName = name,
              token = token,
              timeframe = timeframe,
              zoneType = SmcZoneType.BULLISH_FVG,
              direction = SmcDirection.BULLISH,
              priceLevel = (gapLow + gapHigh) / 2.0,
              zoneHigh = gapHigh,
              zoneLow = gapLow,
              confidence = confidence,
              status = status,
              candleTimestampMs = c1.timestampMs,
              summary =
                "Bullish FVG ${format2(gapLow)} – ${format2(gapHigh)} (${status.label})",
              createdAt = now,
            )
          )
        }
      }

      // Python indicators.py: bear_fvg[i+2] = df["high"].iloc[i+2] < df["low"].iloc[i]
      if (c2.high < c0.low && c1.close <= c1.open) {
        val gapLow = c2.high
        val gapHigh = c0.low
        val gapSize = gapHigh - gapLow
        if (c1.close > 0.0 && (gapSize / c1.close) >= minGapRatio) {
          val isMitigated = (i + 3 until candles.size).any { j -> candles[j].high >= gapHigh }
          val status = if (isMitigated) ZoneStatus.MITIGATED else ZoneStatus.ACTIVE
          val impulseRatio = (gapSize / midRange).coerceIn(0.1, 1.0)
          val confidence =
            ((if (status == ZoneStatus.ACTIVE) 0.70 else 0.45) + impulseRatio * 0.24)
              .coerceIn(0.45, 0.95)

          results.add(
            AgentResultItem(
              resultId = "${name}_${token}_${timeframe}_BEAR_${c1.timestampMs}",
              agentName = name,
              token = token,
              timeframe = timeframe,
              zoneType = SmcZoneType.BEARISH_FVG,
              direction = SmcDirection.BEARISH,
              priceLevel = (gapLow + gapHigh) / 2.0,
              zoneHigh = gapHigh,
              zoneLow = gapLow,
              confidence = confidence,
              status = status,
              candleTimestampMs = c1.timestampMs,
              summary =
                "Bearish FVG ${format2(gapLow)} – ${format2(gapHigh)} (${status.label})",
              createdAt = now,
            )
          )
        }
      }
    }

    return results.sortedByDescending { it.candleTimestampMs }.take(25)
  }

  private fun format2(v: Double): String {
    val rounded = (v * 100.0).roundToInt() / 100.0
    val whole = rounded.toLong()
    val frac = abs(((rounded - whole) * 100.0).roundToInt()).toString().padStart(2, '0')
    return "$whole.$frac"
  }
}
