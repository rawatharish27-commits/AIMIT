package com.aimit.smc

import com.aimit.domain.model.CandlePoint
import com.aimit.domain.model.ResearchSignalAction
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Performs real walk-forward backtesting on historical candles to audit whether
 * the strategy's historical win-rate truly supports high-confidence claims.
 * Prevents misleading 80%+ confidence claims when historical win-rate is lower.
 */
object StrategyAccuracyValidator {

  fun validateOnHistory(
    token: String,
    symbol: String,
    timeframe: String,
    candles: List<CandlePoint>,
    orchestrator: AiOrchestrator,
  ): BacktestAccuracyReport {
    if (candles.size < 32) {
      return BacktestAccuracyReport(
        resolvedTrades = 0,
        wins = 0,
        losses = 0,
        historicalWinRatePct = 0,
        profitFactor = 0.0,
        avgRiskReward = 2.0,
        verdictHeadline = "INSUFFICIENT HISTORY (${candles.size}/32 bars)",
        honestyNote =
          "Need >= 32 candles to backtest past trade outcomes. Live confidence is capped until verified.",
      )
    }

    var wins = 0
    var losses = 0
    var grossWinR = 0.0
    var grossLossR = 0.0
    var totalRr = 0.0

    val step = max(2, candles.size / 18)
    var idx = 22
    while (idx < candles.size - 5) {
      val slice = candles.subList(0, idx + 1)
      val eval =
        orchestrator.evaluateSingleTimeframe(
          token = token,
          symbol = symbol,
          timeframe = timeframe,
          candles = slice,
          latestTick = null,
          previousOpenInterest = 0L,
        )
      val sig = eval.researchSignal
      val sl = sig.stopLoss
      val tp = sig.targetPrice

      if (sig.action != ResearchSignalAction.WAIT && sl != null && tp != null && sig.entryPrice > 0.0) {
        val futureBars = candles.subList(idx + 1, minOf(candles.size, idx + 14))
        var resolved = false
        for (bar in futureBars) {
          if (sig.action == ResearchSignalAction.BUY) {
            if (bar.low <= sl) {
              losses++
              grossLossR += 1.0
              resolved = true
              break
            } else if (bar.high >= tp) {
              val rr = ((tp - sig.entryPrice) / (sig.entryPrice - sl).coerceAtLeast(0.01)).coerceIn(1.0, 4.0)
              wins++
              grossWinR += rr
              totalRr += rr
              resolved = true
              break
            }
          } else {
            if (bar.high >= sl) {
              losses++
              grossLossR += 1.0
              resolved = true
              break
            } else if (bar.low <= tp) {
              val rr = ((sig.entryPrice - tp) / (sl - sig.entryPrice).coerceAtLeast(0.01)).coerceIn(1.0, 4.0)
              wins++
              grossWinR += rr
              totalRr += rr
              resolved = true
              break
            }
          }
        }
        if (resolved) {
          idx += max(step, 3)
          continue
        }
      }
      idx += step
    }

    val resolvedTrades = wins + losses
    if (resolvedTrades == 0) {
      return BacktestAccuracyReport(
        resolvedTrades = 0,
        wins = 0,
        losses = 0,
        historicalWinRatePct = 0,
        profitFactor = 0.0,
        avgRiskReward = 2.0,
        verdictHeadline = "NO RESOLVED SETUPS IN WINDOW",
        honestyNote =
          "Strategy stayed selective (WAIT) or setups did not hit SL/TP inside test window. Verify with higher history.",
      )
    }

    val winRatePct = ((wins.toDouble() / resolvedTrades.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
    val profitFactor =
      if (grossLossR > 0.0) ((grossWinR / grossLossR) * 100.0).roundToInt() / 100.0
      else if (wins > 0) 3.5 else 0.0
    val avgRr = if (wins > 0) ((totalRr / wins) * 100.0).roundToInt() / 100.0 else 2.0

    val verdict =
      when {
        resolvedTrades >= 4 && winRatePct >= 65 && profitFactor >= 1.5 ->
          "VERIFIED HIGH PROBABILITY (${winRatePct}% Win, PF $profitFactor)"
        resolvedTrades >= 3 && winRatePct >= 45 && profitFactor >= 1.2 ->
          "MODERATE POSITIVE EXPECTANCY (${winRatePct}% Win, PF $profitFactor)"
        else ->
          "LOW / CHOPPY ACCURACY (${winRatePct}% Win, PF $profitFactor) — CAUTION"
      }

    val note =
      when {
        winRatePct >= 80 ->
          "Walk-forward audit confirmed $wins/$resolvedTrades wins ($winRatePct% @ 1:$avgRr R:R). Real 80%+ sample verified on current regime; continue strict SL discipline."
        winRatePct >= 55 ->
          "Honest audit: Real backtest hit rate is $winRatePct% ($wins/$resolvedTrades trades, PF $profitFactor). Prior 80%+ badge measured vote consensus only—at 1:$avgRr R:R, $winRatePct% is strongly profitable."
        else ->
          "Honest audit: Historical accuracy is $winRatePct% ($wins/$resolvedTrades trades). Avoid oversized risk; wait for cleaner 5m+15m MTF alignment."
      }

    return BacktestAccuracyReport(
      resolvedTrades = resolvedTrades,
      wins = wins,
      losses = losses,
      historicalWinRatePct = winRatePct,
      profitFactor = profitFactor,
      avgRiskReward = avgRr,
      verdictHeadline = verdict,
      honestyNote = note,
    )
  }
}
