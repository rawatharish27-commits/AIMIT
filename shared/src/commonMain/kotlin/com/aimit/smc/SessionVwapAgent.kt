package com.aimit.smc

import com.aimit.db.currentTimeMillis
import com.aimit.domain.model.CandlePoint
import kotlin.math.abs
import kotlin.math.roundToInt

class SessionVwapAgent(
  private val htfPivotLen: Int = 2,
) : SmcAgent {
  override val name: String = "SessionVwapAgent"

  override fun analyze(
    token: String,
    timeframe: String,
    candles: List<CandlePoint>,
  ): List<AgentResultItem> {
    if (candles.size < 5) return emptyList()

    val window = candles.takeLast(60)
    val latest = window.last()

    val snap = TechnicalIndicatorEngine.computeSnapshot(candles)
    val vwap = snap.vwap
    val ema9 = snap.ema9
    val ema21 = snap.ema21

    // Causal 15m HTF pivot bias matching Python indicators.py (+1 HH+HL, -1 LH+LL, 0 neutral)
    val ind =
      BigMoveDetectorEngine.computeIndicators(
        candles = candles,
        params = BigMoveDetectorEngine.DetectorParams(htfPivot = htfPivotLen),
        timeframe = timeframe,
      )
    val htfBias = ind.htfBias.lastOrNull() ?: 0

    val diffPct = if (vwap > 0.0) ((latest.close - vwap) / vwap) * 100.0 else 0.0
    val rsiBull = snap.rsi14 in 48.0..76.0
    val rsiBear = snap.rsi14 in 24.0..52.0
    val macdBull = snap.macd.histogram >= 0.0 || snap.macd.macdLine >= snap.macd.signalLine
    val macdBear = snap.macd.histogram <= 0.0 || snap.macd.macdLine <= snap.macd.signalLine

    val direction =
      when {
        htfBias > 0 && latest.close >= vwap -> SmcDirection.BULLISH
        htfBias < 0 && latest.close <= vwap -> SmcDirection.BEARISH
        latest.close > vwap && ema9 >= ema21 && rsiBull && macdBull -> SmcDirection.BULLISH
        latest.close < vwap && ema9 <= ema21 && rsiBear && macdBear -> SmcDirection.BEARISH
        latest.close > vwap && ema9 > ema21 -> SmcDirection.BULLISH
        latest.close < vwap && ema9 < ema21 -> SmcDirection.BEARISH
        else -> SmcDirection.NEUTRAL
      }

    val confluenceBonus =
      if ((direction == SmcDirection.BULLISH && rsiBull && macdBull) ||
        (direction == SmcDirection.BEARISH && rsiBear && macdBear)
      ) 0.12 else 0.0
    val htfBonus = if ((direction == SmcDirection.BULLISH && htfBias > 0) || (direction == SmcDirection.BEARISH && htfBias < 0)) 0.10 else 0.0
    val confidence = (0.54 + abs(diffPct) * 0.4 + confluenceBonus + htfBonus).coerceIn(0.52, 0.94)
    val htfLabel = when {
      htfBias > 0 -> "15m +1"
      htfBias < 0 -> "15m -1"
      else -> "15m 0"
    }
    val now = currentTimeMillis()

    return listOf(
      AgentResultItem(
        resultId = "${name}_${token}_${timeframe}_${latest.timestampMs}",
        agentName = name,
        token = token,
        timeframe = timeframe,
        zoneType = SmcZoneType.VWAP_BIAS,
        direction = direction,
        priceLevel = vwap,
        zoneHigh = maxOf(latest.close, vwap),
        zoneLow = minOf(latest.close, vwap),
        confidence = confidence,
        status = ZoneStatus.ACTIVE,
        candleTimestampMs = latest.timestampMs,
        summary =
          "$htfLabel • VWAP ${format2(vwap)} (${if (diffPct >= 0) "+" else ""}${format2(diffPct)}%) • RSI ${snap.rsi14.roundToInt()} • MACD ${format2(snap.macd.histogram)}",
        createdAt = now,
      )
    )
  }

  private fun format2(v: Double): String {
    val rounded = (v * 100.0).roundToInt() / 100.0
    val whole = rounded.toLong()
    val frac = abs(((rounded - whole) * 100.0).roundToInt()).toString().padStart(2, '0')
    return "$whole.$frac"
  }
}
