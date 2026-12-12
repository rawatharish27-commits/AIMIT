package com.aimit.smc

import com.aimit.db.currentTimeMillis
import com.aimit.domain.model.CandlePoint
import com.aimit.domain.model.InstrumentItem
import com.aimit.domain.model.ResearchSignalAction
import com.aimit.domain.model.ScreenerFilter
import com.aimit.domain.model.ScreenerTradeSetup
import com.aimit.domain.model.WatchlistCategory
import com.aimit.domain.model.WatchlistItem
import kotlin.math.abs
import kotlin.math.roundToInt

data class ScreenerCandidateInput(
  val item: WatchlistItem,
  val candles5m: List<CandlePoint>,
  val candles15m: List<CandlePoint>,
  val candles1h: List<CandlePoint> = emptyList(),
  val candles1d: List<CandlePoint> = emptyList(),
  val livePrice: Double? = null,
  val realTickDeltas: List<Double?>? = null,
)

data class ScreenerCycleResult(
  val setups: List<ScreenerTradeSetup>,
  val verifiedSignals: List<ResearchSignal>,
)

/**
 * Cyclical 2-Stage Strategy Screener:
 * Stage 1 (Screener Discovery): scans MTF candles across Equity Stocks, Equity F&O,
 *   MCX Commodities, and Indices to surface active directional candidates.
 * Stage 2 (Sequential 7-Agent Reconfirmation): passes each candidate one-by-one through
 *   BigMoveDetectorEngine (Sweep -> CHoCH/BOS -> Disp -> FVG -> TickCVD -> Causal 15m HTF -> OB Retest),
 *   Coupled StopLossTargetEngine, OptionsDerivativesAnalyzer, and StrategyAccuracyValidator.
 *   Only reconfirmed ENTRY setups enter the Top 10 / Top 20 list.
 */
object ScreenerEngine {

  fun scanTopSetups(
    candidates: List<ScreenerCandidateInput>,
    orchestrator: AiOrchestrator = AiOrchestrator(),
    filter: ScreenerFilter = ScreenerFilter.ALL,
    minRiskReward: Double = 1.5,
    maxResults: Int = 20,
    availableDerivatives: List<InstrumentItem> = emptyList(),
    enforceSessionFilter: Boolean = true,
  ): List<ScreenerTradeSetup> =
    runCycle(
      candidates = candidates,
      orchestrator = orchestrator,
      filter = filter,
      minRiskReward = minRiskReward,
      maxResults = maxResults,
      availableDerivatives = availableDerivatives,
      enforceSessionFilter = enforceSessionFilter,
    ).setups

  fun runCycle(
    candidates: List<ScreenerCandidateInput>,
    orchestrator: AiOrchestrator = AiOrchestrator(),
    filter: ScreenerFilter = ScreenerFilter.ALL,
    minRiskReward: Double = 1.5,
    maxResults: Int = 20,
    availableDerivatives: List<InstrumentItem> = emptyList(),
    enforceSessionFilter: Boolean = true,
    onItemEvaluated: ((scanned: Int, total: Int, candidate: ScreenerCandidateInput, isVerified: Boolean) -> Unit)? = null,
  ): ScreenerCycleResult {
    val now = currentTimeMillis()
    val rawSetups = ArrayList<ScreenerTradeSetup>()
    val verifiedSignals = ArrayList<ResearchSignal>()
    var scannedCount = 0

    candidates.forEach { candidate ->
      scannedCount++
      val (primaryTf, primaryCandles) =
        when {
          candidate.candles5m.size >= 12 -> "5m" to candidate.candles5m
          candidate.candles15m.size >= 12 -> "15m" to candidate.candles15m
          candidate.candles1h.size >= 12 -> "1h" to candidate.candles1h
          candidate.candles1d.size >= 12 -> "1d" to candidate.candles1d
          else -> {
            onItemEvaluated?.invoke(scannedCount, candidates.size, candidate, false)
            return@forEach
          }
        }

      val effective15m =
        when {
          candidate.candles15m.size >= 10 -> candidate.candles15m
          candidate.candles5m.size >= 10 -> TechnicalIndicatorEngine.resampleCandles(candidate.candles5m, 15)
          else -> emptyList()
        }

      val candlesMap =
        mapOf(
          "5m" to candidate.candles5m,
          "15m" to effective15m,
          "1h" to candidate.candles1h,
          "1d" to candidate.candles1d,
        )

      // Sequential Stage 2: 7-Agent Big-Move Reconfirmation + Coupled SL/Target + Options Gate
      val output =
        orchestrator.evaluate(
          token = candidate.item.token,
          symbol = candidate.item.symbol,
          timeframe = primaryTf,
          candles = primaryCandles,
          htf15mCandles = effective15m.takeIf { it.isNotEmpty() },
          ltf5mCandles = candidate.candles5m.takeIf { it.isNotEmpty() },
          previousOpenInterest = candidate.item.openInterest,
          includeBacktest = primaryCandles.size >= 32,
          exchangeSegment = candidate.item.exchangeSegment,
          candlesByTimeframe = candlesMap,
          availableDerivatives = availableDerivatives,
          realTickDeltas = candidate.realTickDeltas,
          enforceSessionFilter = enforceSessionFilter,
        )

      val sig = output.researchSignal
      if (sig.action == ResearchSignalAction.WAIT) {
        onItemEvaluated?.invoke(scannedCount, candidates.size, candidate, false)
        return@forEach
      }
      val sl = sig.stopLoss ?: run {
        onItemEvaluated?.invoke(scannedCount, candidates.size, candidate, false)
        return@forEach
      }
      val target = sig.targetPrice ?: run {
        onItemEvaluated?.invoke(scannedCount, candidates.size, candidate, false)
        return@forEach
      }
      val entry = candidate.livePrice?.takeIf { it > 0.0 } ?: sig.entryPrice
      if (entry <= 0.0) {
        onItemEvaluated?.invoke(scannedCount, candidates.size, candidate, false)
        return@forEach
      }

      val risk = abs(entry - sl)
      val reward = abs(target - entry)
      if (risk <= 0.0 || reward <= 0.0) {
        onItemEvaluated?.invoke(scannedCount, candidates.size, candidate, false)
        return@forEach
      }
      val rr = ((reward / risk) * 100.0).roundToInt() / 100.0
      if (rr < minRiskReward) {
        onItemEvaluated?.invoke(scannedCount, candidates.size, candidate, false)
        return@forEach
      }

      if (sig.action == ResearchSignalAction.BUY && !(sl < entry && target > entry)) {
        onItemEvaluated?.invoke(scannedCount, candidates.size, candidate, false)
        return@forEach
      }
      if (sig.action == ResearchSignalAction.SELL && !(sl > entry && target < entry)) {
        onItemEvaluated?.invoke(scannedCount, candidates.size, candidate, false)
        return@forEach
      }

      // Never allow conflicting 5m vs 15m into Screener Top 10 / Top 20
      if (sig.mtfStatus == MultiTimeframeStatus.CONFLICT) {
        onItemEvaluated?.invoke(scannedCount, candidates.size, candidate, false)
        return@forEach
      }

      val alignedCount =
        sig.agentVotes.count {
          (sig.action == ResearchSignalAction.BUY && it.direction == SmcDirection.BULLISH) ||
            (sig.action == ResearchSignalAction.SELL && it.direction == SmcDirection.BEARISH)
        }
      if (alignedCount < 3) {
        onItemEvaluated?.invoke(scannedCount, candidates.size, candidate, false)
        return@forEach
      }

      onItemEvaluated?.invoke(scannedCount, candidates.size, candidate, true)
      verifiedSignals.add(sig)

      val snap = sig.technicalSnapshot
      val indicatorNote =
        if (snap != null) {
          "RSI ${snap.rsi14.roundToInt()} • MACD ${TechnicalIndicatorEngine.format2(snap.macd.histogram)} • " +
            "VWAP ${TechnicalIndicatorEngine.format2(snap.vwap)} • ${snap.structureSequence.takeLast(3).joinToString("→") { it.label }.ifBlank { snap.priceActionPattern }} • " +
            "OI ${snap.oiBuildup.label}"
        } else {
          sig.conflictSummary
        }

      val winRate =
        if (sig.backtestReport.resolvedTrades >= 3) sig.backtestReport.historicalWinRatePct
        else sig.confidencePct

      val plan = sig.slTargetPlan
      val opt = sig.optionsPlan
      val optSummary =
        if (opt != null && (opt.isApprovedByAgents || candidate.item.category == WatchlistCategory.INDEX || candidate.item.category == WatchlistCategory.DERIVATIVE_FO)) {
          "${opt.contractSymbol} (${opt.expiryLabel.substringBefore("(").trim()}) • Δ ${opt.delta} • Prem ~${TechnicalIndicatorEngine.format2(opt.estimatedPremium)}"
        } else ""

      rawSetups.add(
        ScreenerTradeSetup(
          rank = 0,
          token = candidate.item.token,
          symbol = candidate.item.symbol,
          exchangeSegment = candidate.item.exchangeSegment,
          category = candidate.item.category,
          action = sig.action,
          entryPrice = entry,
          stopLoss = sl,
          targetPrice = target,
          target2 = plan?.target2 ?: target,
          target3Runner = plan?.target3Runner ?: target,
          riskRewardRatio = plan?.riskRewardRatio ?: rr,
          confidencePct = sig.confidencePct,
          backtestWinRatePct = winRate,
          mtfStatus = sig.mtfStatus,
          regimeLabel = sig.regime.label,
          alignedAgentsCount = alignedCount,
          rationale = sig.rationale,
          indicatorsSummary = indicatorNote,
          updatedAtMs = now,
          setupPatternTag = plan?.setupPatternTag ?: "${sig.action.label} MTF Setup",
          timeframeUsed = primaryTf,
          isAgentReconfirmed = true,
          reconfirmationSteps = sig.reconfirmationSteps,
          optionSuggestion = optSummary,
          optionContractSymbol = opt?.contractSymbol ?: "",
          optionContractToken = opt?.contractToken ?: "",
          optionExchangeSegment = opt?.exchangeSegment ?: "",
          optionEstimatedPremium = opt?.estimatedPremium ?: 0.0,
          optionStopLoss = opt?.optionStopLoss,
          optionTarget = opt?.optionTarget1,
        )
      )
    }

    val categoryFiltered =
      when (filter) {
        ScreenerFilter.ALL -> rawSetups
        ScreenerFilter.BUY -> rawSetups.filter { it.action == ResearchSignalAction.BUY }
        ScreenerFilter.SELL -> rawSetups.filter { it.action == ResearchSignalAction.SELL }
        ScreenerFilter.NSE500 -> rawSetups.filter { it.category == WatchlistCategory.NSE500 }
        ScreenerFilter.FUTURES -> rawSetups.filter { it.category == WatchlistCategory.FUTURES || it.category == WatchlistCategory.DERIVATIVE_FO }
        ScreenerFilter.OPTIONS -> rawSetups.filter { it.category == WatchlistCategory.OPTIONS || it.optionSuggestion.isNotBlank() }
        ScreenerFilter.DERIVATIVE_FO -> rawSetups.filter { it.category == WatchlistCategory.DERIVATIVE_FO || it.category == WatchlistCategory.FUTURES }
        ScreenerFilter.INDEX -> rawSetups.filter { it.category == WatchlistCategory.INDEX }
        ScreenerFilter.COMMODITY -> rawSetups.filter { it.category == WatchlistCategory.COMMODITY }
      }

    fun rankScore(setup: ScreenerTradeSetup): Double {
      val mtfBonus =
        if (setup.mtfStatus == MultiTimeframeStatus.CONFIRMED_BULL ||
          setup.mtfStatus == MultiTimeframeStatus.CONFIRMED_BEAR
        ) 14.0 else 0.0
      val rrBonus = (setup.riskRewardRatio * 3.0).coerceAtMost(15.0)
      return setup.confidencePct * 0.60 + setup.backtestWinRatePct * 0.30 +
        setup.alignedAgentsCount * 2.5 + mtfBonus + rrBonus
    }

    val ranked =
      when (filter) {
        ScreenerFilter.BUY,
        ScreenerFilter.SELL ->
          categoryFiltered
            .sortedByDescending(::rankScore)
            .take(minOf(10, maxResults))
            .mapIndexed { idx, item -> item.copy(rank = idx + 1) }
        else -> {
          // Balanced Top 10 BUY + Top 10 SELL -> Top 20 Reconfirmed Trades
          val half = (maxResults / 2).coerceAtLeast(5)
          val buys = categoryFiltered.filter { it.action == ResearchSignalAction.BUY }.sortedByDescending(::rankScore).take(half)
          val sells = categoryFiltered.filter { it.action == ResearchSignalAction.SELL }.sortedByDescending(::rankScore).take(half)
          (buys + sells)
            .sortedByDescending(::rankScore)
            .take(maxResults)
            .mapIndexed { idx, item -> item.copy(rank = idx + 1) }
        }
      }

    val rankedTokens = ranked.map { it.token }.toSet()
    return ScreenerCycleResult(
      setups = ranked,
      verifiedSignals = verifiedSignals.filter { it.token in rankedTokens },
    )
  }
}
