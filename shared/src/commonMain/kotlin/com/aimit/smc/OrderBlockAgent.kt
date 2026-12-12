package com.aimit.smc

import com.aimit.db.currentTimeMillis
import com.aimit.domain.model.CandlePoint
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

class OrderBlockAgent(
  private val displacementMultiplier: Double = 1.3,
  private val minBodyRatio: Double = 0.6,
  private val obLookback: Int = 15,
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

    // Wilder's ATR(14) matching Python indicators.py
    val atrLen = 14
    val atrSeries = DoubleArray(candles.size) { Double.NaN }
    var ewmAtr = candles[0].high - candles[0].low
    val alphaAtr = 1.0 / atrLen.toDouble()
    for (i in 1 until candles.size) {
      val c = candles[i]
      val prevC = candles[i - 1].close
      val tr = max(c.high - c.low, max(abs(c.high - prevC), abs(c.low - prevC)))
      ewmAtr = alphaAtr * tr + (1.0 - alphaAtr) * ewmAtr
      if (i + 1 >= atrLen) {
        atrSeries[i] = ewmAtr
      }
    }

    for (i in 5 until candles.size) {
      val impulse = candles[i]
      val impulseBody = abs(impulse.close - impulse.open)
      val impulseRng = max(impulse.high - impulse.low, 1e-9)
      val bodyRatio = impulseBody / impulseRng
      val wilderAtr = atrSeries[i]
      val isBigMove =
        if (!wilderAtr.isNaN() && wilderAtr > 0.0) {
          impulseBody >= displacementMultiplier * wilderAtr && bodyRatio >= minBodyRatio
        } else {
          val avgBody =
            candles.subList(max(0, i - 10), i).map { abs(it.close - it.open) }.average().coerceAtLeast(0.01)
          impulseBody >= avgBody * displacementMultiplier && bodyRatio >= minBodyRatio
        }

      if (!isBigMove) continue

      val lookStart = max(0, i - obLookback)

      // Bullish Order Block: last bearish candle within obLookback=15 bars before bullish displacement
      if (impulse.close > impulse.open) {
        val obCandleIdx = (i - 1 downTo lookStart).firstOrNull { candles[it].close < candles[it].open }
        if (obCandleIdx != null) {
          val obCandle = candles[obCandleIdx]
          val obHigh = obCandle.high
          val obLow = obCandle.low
          val invalidated = (i + 1 until candles.size).any { j -> candles[j].close < obLow }
          val status = if (invalidated) ZoneStatus.MITIGATED else ZoneStatus.ACTIVE
          val baseScale = if (!wilderAtr.isNaN() && wilderAtr > 0.0) wilderAtr else 1.0
          val ratio = (impulseBody / baseScale).coerceIn(1.2, 3.0)
          val confidence = ((if (status == ZoneStatus.ACTIVE) 0.64 else 0.42) + (ratio - 1.2) * 0.14).coerceIn(0.45, 0.94)

          results.add(
            AgentResultItem(
              resultId = "${name}_${token}_${timeframe}_BULL_OB_${obCandle.timestampMs}",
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
              candleTimestampMs = obCandle.timestampMs,
              summary = "Bullish OB ${format2(obLow)} – ${format2(obHigh)} (${status.label})",
              createdAt = now,
            )
          )
        }
      }

      // Bearish Order Block: last bullish candle within obLookback=15 bars before bearish displacement
      if (impulse.close < impulse.open) {
        val obCandleIdx = (i - 1 downTo lookStart).firstOrNull { candles[it].close > candles[it].open }
        if (obCandleIdx != null) {
          val obCandle = candles[obCandleIdx]
          val obHigh = obCandle.high
          val obLow = obCandle.low
          val invalidated = (i + 1 until candles.size).any { j -> candles[j].close > obHigh }
          val status = if (invalidated) ZoneStatus.MITIGATED else ZoneStatus.ACTIVE
          val baseScale = if (!wilderAtr.isNaN() && wilderAtr > 0.0) wilderAtr else 1.0
          val ratio = (impulseBody / baseScale).coerceIn(1.2, 3.0)
          val confidence = ((if (status == ZoneStatus.ACTIVE) 0.64 else 0.42) + (ratio - 1.2) * 0.14).coerceIn(0.45, 0.94)

          results.add(
            AgentResultItem(
              resultId = "${name}_${token}_${timeframe}_BEAR_OB_${obCandle.timestampMs}",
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
              candleTimestampMs = obCandle.timestampMs,
              summary = "Bearish OB ${format2(obLow)} – ${format2(obHigh)} (${status.label})",
              createdAt = now,
            )
          )
        }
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
