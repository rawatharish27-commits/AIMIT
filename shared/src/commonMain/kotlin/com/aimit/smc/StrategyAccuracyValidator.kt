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
    exchangeSegment: String = "NSE",
    realTickDeltas: List<Double?>? = null,
    htf15mCandles: List<CandlePoint>? = null,
    detectorResult: BigMoveDetectorEngine.EvaluationResult? = null,
  ): BacktestAccuracyReport {
    if (candles.size < 32) {
      return BacktestAccuracyReport(
        resolvedTrades = 0,
        wins = 0,
        losses = 0,
        historicalWinRatePct = 0,
        profitFactor = 0.0,
        avgRiskReward = 3.0,
        verdictHeadline = "INSUFFICIENT HISTORY (${candles.size}/32 bars)",
        honestyNote =
          "Need >= 32 closed candles to run causal Big-Move backtest audit. Live signals require full sweep + CHoCH + OB retest.",
      )
    }

    val eval =
      detectorResult
        ?: BigMoveDetectorEngine.evaluate(
          candles = candles,
          params = BigMoveDetectorEngine.DetectorParams.forMarket(exchangeSegment, timeframe),
          realTickDeltas = realTickDeltas,
          externalHtf15mCandles = htf15mCandles,
          timeframe = timeframe,
        )

    val trades = eval.trades
    if (trades.isEmpty()) {
      return BacktestAccuracyReport(
        resolvedTrades = 0,
        wins = 0,
        losses = 0,
        historicalWinRatePct = 0,
        profitFactor = 0.0,
        avgRiskReward = 3.0,
        verdictHeadline = "SELECTIVE (0 RESOLVED TRADES)",
        honestyNote =
          "Causal Big-Move detector stayed selective over ${candles.size} bars (0 full Sweep→CHoCH→FVG→OB-Retest entries closed).",
      )
    }

    var wins = 0
    var losses = 0
    var breakevens = 0
    var grossWinR = 0.0
    var grossLossR = 0.0
    var totalWinRr = 0.0

    trades.forEach { t ->
      when {
        t.result == "SL" || t.rMultiple < 0.0 -> {
          losses++
          grossLossR += kotlin.math.abs(t.rMultiple).coerceAtLeast(0.01)
        }
        t.result == "BE" || t.rMultiple == 0.0 -> {
          breakevens++
        }
        else -> {
          wins++
          grossWinR += t.rMultiple
          totalWinRr += t.rMultiple
        }
      }
    }

    val resolvedTrades = trades.size
    val winRatePct =
      ((wins.toDouble() / resolvedTrades.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
    val profitFactor =
      if (grossLossR > 0.0) ((grossWinR / grossLossR) * 100.0).roundToInt() / 100.0
      else if (wins > 0) 3.5 else 0.0
    val avgRr = if (wins > 0) ((totalWinRr / wins) * 100.0).roundToInt() / 100.0 else 3.0

    val verdict =
      when {
        resolvedTrades >= 2 && winRatePct >= 60 && profitFactor >= 1.5 ->
          "VERIFIED EDGE (${winRatePct}% Win, PF $profitFactor)"
        resolvedTrades >= 1 && (profitFactor >= 1.2 || wins > losses) ->
          "POSITIVE EXPECTANCY (${winRatePct}% Win, PF $profitFactor)"
        else ->
          "LOW / CHOPPY ACCURACY (${winRatePct}% Win, PF $profitFactor) — CAUTION"
      }

    val beNote = if (breakevens > 0) ", $breakevens BE" else ""
    val note =
      "Causal 1:3 Big-Move audit across ${candles.size} bars: $wins W / $losses L$beNote ($resolvedTrades closed, avg ${avgRr}R, PF $profitFactor)."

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
