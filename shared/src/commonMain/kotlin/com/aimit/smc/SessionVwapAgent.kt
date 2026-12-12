package com.aimit.smc

import com.aimit.db.currentTimeMillis
import com.aimit.domain.model.CandlePoint
import kotlin.math.abs
import kotlin.math.roundToInt

class SessionVwapAgent : SmcAgent {
  override val name: String = "SessionVwapAgent"

  override fun analyze(
    token: String,
    timeframe: String,
    candles: List<CandlePoint>,
  ): List<AgentResultItem> {
    if (candles.size < 5) return emptyList()

    val window = candles.takeLast(60)
    val latest = window.last()

    var pvSum = 0.0
    var volSum = 0.0
    window.forEach { c ->
      val typical = (c.high + c.low + c.close) / 3.0
      val weight = if (c.volume > 0L) c.volume.toDouble() else 1.0
      pvSum += typical * weight
      volSum += weight
    }

    val vwap = if (volSum > 0.0) pvSum / volSum else latest.close
    val ema9 = computeEma(window.map { it.close }, period = 9)
    val ema21 = computeEma(window.map { it.close }, period = 21)

    val diffPct = if (vwap > 0.0) ((latest.close - vwap) / vwap) * 100.0 else 0.0
    val direction =
      when {
        latest.close > vwap && ema9 >= ema21 -> SmcDirection.BULLISH
        latest.close < vwap && ema9 <= ema21 -> SmcDirection.BEARISH
        else -> SmcDirection.NEUTRAL
      }

    val confidence = (0.52 + abs(diffPct) * 0.4).coerceIn(0.52, 0.88)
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
        summary = "VWAP ${format2(vwap)} (${if (diffPct >= 0) "+" else ""}${format2(diffPct)}%)",
        createdAt = now,
      )
    )
  }

  private fun computeEma(values: List<Double>, period: Int): Double {
    if (values.isEmpty()) return 0.0
    val k = 2.0 / (period + 1)
    var ema = values.first()
    for (i in 1 until values.size) {
      ema = values[i] * k + ema * (1.0 - k)
    }
    return ema
  }

  private fun format2(v: Double): String {
    val rounded = (v * 100.0).roundToInt() / 100.0
    val whole = rounded.toLong()
    val frac = abs(((rounded - whole) * 100.0).roundToInt()).toString().padStart(2, '0')
    return "$whole.$frac"
  }
}
