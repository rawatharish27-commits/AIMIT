package com.aimit.smc

import com.aimit.db.currentTimeMillis
import com.aimit.domain.model.CandlePoint
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

class RegimeAgent(
  private val lookback: Int = 14,
  private val dispMult: Double = 1.3,
  private val minBodyRatio: Double = 0.6,
  private val dispWindowBars: Int = 3,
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

    // Wilder's ATR across all candles matching Python indicators.py: ewm(alpha=1/atr_len, adjust=False)
    val atrSeries = DoubleArray(candles.size) { Double.NaN }
    var ewmAtr = candles[0].high - candles[0].low
    val alphaAtr = 1.0 / lookback.coerceAtLeast(1)
    for (i in 1 until candles.size) {
      val curr = candles[i]
      val prev = candles[i - 1]
      val tr =
        max(
          curr.high - curr.low,
          max(abs(curr.high - prev.close), abs(curr.low - prev.close)),
        )
      ewmAtr = alphaAtr * tr + (1.0 - alphaAtr) * ewmAtr
      if (i + 1 >= lookback) {
        atrSeries[i] = ewmAtr
      }
    }

    val window = candles.takeLast(lookback + 1)
    val latest = window.last()
    val first = window.first()

    var pathLength = 0.0
    for (i in 1 until window.size) {
      pathLength += abs(window[i].close - window[i - 1].close)
    }

    val netMove = latest.close - first.close
    val efficiencyRatio =
      if (pathLength > 0.0) (abs(netMove) / pathLength).coerceIn(0.0, 1.0) else 0.0
    val wilderAtr = atrSeries.last().takeIf { !it.isNaN() } ?: ewmAtr
    val atrPct = if (latest.close > 0.0) (wilderAtr / latest.close) * 100.0 else 0.0

    // Check Python displacement rule in recent dispWin (=3) bars
    var recentBullDisp = false
    var recentBearDisp = false
    val startDisp = (candles.size - dispWindowBars).coerceAtLeast(0)
    for (i in startDisp until candles.size) {
      val a = atrSeries[i]
      if (!a.isNaN() && a > 0.0) {
        val c = candles[i]
        val body = abs(c.close - c.open)
        val rng = max(c.high - c.low, 1e-9)
        if (body >= dispMult * a && (body / rng) >= minBodyRatio) {
          if (c.close > c.open) recentBullDisp = true
          else if (c.close < c.open) recentBearDisp = true
        }
      }
    }

    val regime =
      when {
        atrPct >= 1.80 || (atrPct >= 1.10 && efficiencyRatio < 0.40) ->
          MarketRegime.HIGH_VOLATILITY
        efficiencyRatio >= 0.30 && netMove > 0.0 -> MarketRegime.TRENDING_UP
        efficiencyRatio >= 0.30 && netMove < 0.0 -> MarketRegime.TRENDING_DOWN
        else -> MarketRegime.RANGING
      }

    val direction =
      when {
        recentBullDisp && !recentBearDisp -> SmcDirection.BULLISH
        recentBearDisp && !recentBullDisp -> SmcDirection.BEARISH
        regime == MarketRegime.TRENDING_UP -> SmcDirection.BULLISH
        regime == MarketRegime.TRENDING_DOWN -> SmcDirection.BEARISH
        else -> SmcDirection.NEUTRAL
      }

    val confidence =
      when {
        recentBullDisp || recentBearDisp -> (0.72 + efficiencyRatio * 0.22).coerceIn(0.70, 0.95)
        regime == MarketRegime.TRENDING_UP || regime == MarketRegime.TRENDING_DOWN ->
          (0.60 + efficiencyRatio * 0.35).coerceIn(0.60, 0.95)
        regime == MarketRegime.HIGH_VOLATILITY -> 0.72
        else -> 0.65
      }

    val dispLabel =
      when {
        recentBullDisp -> "Disp BULL (>=${dispMult}x ATR)"
        recentBearDisp -> "Disp BEAR (>=${dispMult}x ATR)"
        else -> "No Disp"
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
          "${regime.label} (ER ${(efficiencyRatio * 100).roundToInt()}%, W-ATR ${format2(wilderAtr)}/${format2(atrPct)}%, $dispLabel)",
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
