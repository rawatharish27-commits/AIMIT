package com.aimit.smc

import com.aimit.db.currentTimeMillis
import com.aimit.domain.model.CandlePoint
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

class RegimeAgent(
  private val lookback: Int = 14,
) : SmcAgent {
  override val name: String = "RegimeAgent"

  data class RegimeAssessment(
    val regime: MarketRegime,
    val efficiencyRatio: Double,
    val atrPercent: Double,
    val resultItem: AgentResultItem,
  )

  override fun analyze(
    token: String,
    timeframe: String,
    candles: List<CandlePoint>,
  ): List<AgentResultItem> {
    return assess(token, timeframe, candles)?.let { listOf(it.resultItem) } ?: emptyList()
  }

  fun assess(
    token: String,
    timeframe: String,
    candles: List<CandlePoint>,
  ): RegimeAssessment? {
    if (candles.size < lookback + 1) return null

    val window = candles.takeLast(lookback + 1)
    val latest = window.last()
    val first = window.first()

    var pathLength = 0.0
    var trSum = 0.0
    for (i in 1 until window.size) {
      val curr = window[i]
      val prev = window[i - 1]
      pathLength += abs(curr.close - prev.close)
      val tr =
        max(
          curr.high - curr.low,
          max(abs(curr.high - prev.close), abs(curr.low - prev.close)),
        )
      trSum += tr
    }

    val netMove = latest.close - first.close
    val efficiencyRatio =
      if (pathLength > 0.0) (abs(netMove) / pathLength).coerceIn(0.0, 1.0) else 0.0
    val atr = trSum / lookback.toDouble()
    val atrPct = if (latest.close > 0.0) (atr / latest.close) * 100.0 else 0.0

    val regime =
      when {
        atrPct >= 1.80 || (atrPct >= 1.10 && efficiencyRatio < 0.40) ->
          MarketRegime.HIGH_VOLATILITY
        efficiencyRatio >= 0.30 && netMove > 0.0 -> MarketRegime.TRENDING_UP
        efficiencyRatio >= 0.30 && netMove < 0.0 -> MarketRegime.TRENDING_DOWN
        else -> MarketRegime.RANGING
      }

    val direction =
      when (regime) {
        MarketRegime.TRENDING_UP -> SmcDirection.BULLISH
        MarketRegime.TRENDING_DOWN -> SmcDirection.BEARISH
        MarketRegime.RANGING,
        MarketRegime.HIGH_VOLATILITY -> SmcDirection.NEUTRAL
      }

    val confidence =
      when (regime) {
        MarketRegime.TRENDING_UP,
        MarketRegime.TRENDING_DOWN -> (0.60 + efficiencyRatio * 0.35).coerceIn(0.60, 0.95)
        MarketRegime.HIGH_VOLATILITY -> 0.72
        MarketRegime.RANGING -> 0.65
      }

    val now = currentTimeMillis()
    val item =
      AgentResultItem(
        resultId = "${name}_${token}_${timeframe}_${latest.timestampMs}",
        agentName = name,
        token = token,
        timeframe = timeframe,
        zoneType = SmcZoneType.REGIME,
        direction = direction,
        priceLevel = latest.close,
        zoneHigh = latest.high,
        zoneLow = latest.low,
        confidence = confidence,
        status = ZoneStatus.ACTIVE,
        candleTimestampMs = latest.timestampMs,
        summary =
          "${regime.label} (ER ${(efficiencyRatio * 100).roundToInt()}%, ATR ${format2(atrPct)}%)",
        createdAt = now,
      )

    return RegimeAssessment(
      regime = regime,
      efficiencyRatio = efficiencyRatio,
      atrPercent = atrPct,
      resultItem = item,
    )
  }

  private fun format2(v: Double): String {
    val rounded = (v * 100.0).roundToInt() / 100.0
    val whole = rounded.toLong()
    val frac = abs(((rounded - whole) * 100.0).roundToInt()).toString().padStart(2, '0')
    return "$whole.$frac"
  }
}
