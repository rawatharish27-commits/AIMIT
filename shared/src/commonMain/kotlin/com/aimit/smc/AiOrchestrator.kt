package com.aimit.smc

import com.aimit.db.currentTimeMillis
import com.aimit.domain.model.CandlePoint
import com.aimit.domain.model.InstrumentItem
import com.aimit.domain.model.ResearchSignalAction
import com.aimit.network.LiveMarketTick
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class OrchestratorOutput(
  val agentResults: List<AgentResultItem>,
  val researchSignal: ResearchSignal,
)

class AiOrchestrator(
  private val structureAgent: StructureAgent = StructureAgent(),
  private val fvgAgent: FvgAgent = FvgAgent(),
  private val liquidityAgent: LiquidityAgent = LiquidityAgent(),
  private val orderBlockAgent: OrderBlockAgent = OrderBlockAgent(),
  private val regimeAgent: RegimeAgent = RegimeAgent(),
  private val orderFlowAgent: OrderFlowAgent = OrderFlowAgent(),
  private val sessionVwapAgent: SessionVwapAgent = SessionVwapAgent(),
) {
  companion object {
    private val AGENT_WEIGHTS =
      mapOf(
        "StructureAgent" to 1.30,
        "OrderBlockAgent" to 1.15,
        "OrderFlowAgent" to 1.15,
        "LiquidityAgent" to 1.10,
        "FvgAgent" to 1.00,
        "RegimeAgent" to 0.90,
        "SessionVwapAgent" to 0.85,
      )
  }

  /**
   * Full Cyclical Multi-Agent + Multi-Timeframe (1m/5m/15m/1h/1d) +
   * Coupled StopLossTargetEngine + Options & Greeks + Walk-Forward Accuracy evaluation.
   * Ensures 5m and 15m never show contradicting BUY vs SELL trades.
   */
  fun evaluate(
    token: String,
    symbol: String,
    timeframe: String,
    candles: List<CandlePoint>,
    latestTick: LiveMarketTick? = null,
    htf15mCandles: List<CandlePoint>? = null,
    ltf5mCandles: List<CandlePoint>? = null,
    previousOpenInterest: Long = 0L,
    includeBacktest: Boolean = true,
    exchangeSegment: String = "NSE",
    instrumentType: String = "",
    candlesByTimeframe: Map<String, List<CandlePoint>> = emptyMap(),
    availableDerivatives: List<InstrumentItem> = emptyList(),
  ): OrchestratorOutput {
    if (candles.isEmpty()) {
      return evaluateSingleTimeframe(
        token = token,
        symbol = symbol,
        timeframe = timeframe,
        candles = candles,
        latestTick = latestTick,
        previousOpenInterest = previousOpenInterest,
      )
    }

    val primaryOut =
      evaluateSingleTimeframe(
        token = token,
        symbol = symbol,
        timeframe = timeframe,
        candles = candles,
        latestTick = latestTick,
        previousOpenInterest = previousOpenInterest,
      )

    val tfLower = timeframe.lowercase()
    val resolved5m =
      when {
        !ltf5mCandles.isNullOrEmpty() -> ltf5mCandles
        !candlesByTimeframe["5m"].isNullOrEmpty() -> candlesByTimeframe["5m"]!!
        tfLower == "5m" -> candles
        else -> emptyList()
      }
    val resolved15m =
      when {
        !htf15mCandles.isNullOrEmpty() -> htf15mCandles
        !candlesByTimeframe["15m"].isNullOrEmpty() -> candlesByTimeframe["15m"]!!
        tfLower == "15m" -> candles
        resolved5m.isNotEmpty() -> TechnicalIndicatorEngine.resampleCandles(resolved5m, 15)
        else -> emptyList()
      }

    val eval5m =
      when {
        tfLower == "5m" -> primaryOut.researchSignal
        resolved5m.size >= 10 ->
          evaluateSingleTimeframe(token, symbol, "5m", resolved5m, latestTick, previousOpenInterest)
            .researchSignal
        else -> null
      }

    val eval15m =
      when {
        tfLower == "15m" -> primaryOut.researchSignal
        resolved15m.size >= 10 ->
          evaluateSingleTimeframe(token, symbol, "15m", resolved15m, latestTick, previousOpenInterest)
            .researchSignal
        else -> null
      }

    val tf5mAction = eval5m?.action ?: primaryOut.researchSignal.action
    val tf15mAction = eval15m?.action ?: primaryOut.researchSignal.action

    val snap = primaryOut.researchSignal.technicalSnapshot
    val resampledTrend =
      if (eval15m == null && resolved15m.size >= 3) {
        val htfSnap = TechnicalIndicatorEngine.computeSnapshot(resolved15m)
        when {
          htfSnap.ema9 > htfSnap.ema21 && resolved15m.last().close > resolved15m.first().open ->
            ResearchSignalAction.BUY
          htfSnap.ema9 < htfSnap.ema21 && resolved15m.last().close < resolved15m.first().open ->
            ResearchSignalAction.SELL
          else -> ResearchSignalAction.WAIT
        }
      } else {
        tf15mAction
      }

    val effective15mBias = if (eval15m != null) tf15mAction else resampledTrend
    var finalSignal = primaryOut.researchSignal

    val mtfStatus: MultiTimeframeStatus
    if (eval5m != null && eval15m != null) {
      mtfStatus =
        when {
          tf5mAction == ResearchSignalAction.BUY && tf15mAction == ResearchSignalAction.BUY ->
            MultiTimeframeStatus.CONFIRMED_BULL
          tf5mAction == ResearchSignalAction.SELL && tf15mAction == ResearchSignalAction.SELL ->
            MultiTimeframeStatus.CONFIRMED_BEAR
          else -> MultiTimeframeStatus.CONFLICT
        }

      if (finalSignal.action != ResearchSignalAction.WAIT && mtfStatus == MultiTimeframeStatus.CONFLICT) {
        finalSignal =
          finalSignal.copy(
            action = ResearchSignalAction.WAIT,
            confidencePct = min(finalSignal.confidencePct, 44),
            stopLoss = null,
            targetPrice = null,
            rationale =
              "MTF Conflict Blocked: 5m=${tf5mAction.label} vs 15m=${tf15mAction.label}. Both 5m and 15m must confirm the same direction before entry.",
          )
      }
    } else if (
      finalSignal.action != ResearchSignalAction.WAIT &&
        effective15mBias != ResearchSignalAction.WAIT &&
        effective15mBias != finalSignal.action
    ) {
      mtfStatus = MultiTimeframeStatus.CONFLICT
      finalSignal =
        finalSignal.copy(
          action = ResearchSignalAction.WAIT,
          confidencePct = min(finalSignal.confidencePct, 42),
          stopLoss = null,
          targetPrice = null,
          rationale =
            "HTF Bias Conflict: $timeframe=${finalSignal.action.label} opposes 15m bias=${effective15mBias.label}. Waiting for MTF sync.",
        )
    } else {
      mtfStatus =
        when {
          finalSignal.action == ResearchSignalAction.BUY && effective15mBias == ResearchSignalAction.BUY ->
            MultiTimeframeStatus.CONFIRMED_BULL
          finalSignal.action == ResearchSignalAction.SELL && effective15mBias == ResearchSignalAction.SELL ->
            MultiTimeframeStatus.CONFIRMED_BEAR
          resolved15m.size < 10 -> MultiTimeframeStatus.SINGLE_TF
          else -> MultiTimeframeStatus.INSUFFICIENT
        }
    }

    // Build Multi-Timeframe live summary matrix (1m / 5m / 15m / 1h / 1d)
    val allTfSources =
      linkedMapOf(
        "1m" to (candlesByTimeframe["1m"] ?: if (tfLower == "1m") candles else emptyList()),
        "5m" to resolved5m,
        "15m" to resolved15m,
        "1h" to (candlesByTimeframe["1h"] ?: if (tfLower == "1h") candles else emptyList()),
        "1d" to (candlesByTimeframe["1d"] ?: if (tfLower == "1d") candles else emptyList()),
      )
    val mtfMatrix =
      allTfSources.map { (tfKey, list) ->
        if (list.size >= 5) {
          val s = TechnicalIndicatorEngine.computeSnapshot(list.takeLast(120))
          val bias =
            when {
              s.ema9 > s.ema21 && s.rsi14 >= 52.0 && s.macd.histogram >= 0.0 -> ResearchSignalAction.BUY
              s.ema9 < s.ema21 && s.rsi14 <= 48.0 && s.macd.histogram <= 0.0 -> ResearchSignalAction.SELL
              else -> ResearchSignalAction.WAIT
            }
          val trend =
            when {
              s.multiMaBullishAligned -> "Multi-MA Bull"
              s.multiMaBearishAligned -> "Multi-MA Bear"
              s.ema9 > s.ema21 -> "EMA9>21 Up"
              s.ema9 < s.ema21 -> "EMA9<21 Down"
              else -> "Balanced"
            }
          MtfTimeframeSummary(tfKey, list.size, bias, s.rsi14, trend)
        } else {
          MtfTimeframeSummary(tfKey, list.size, ResearchSignalAction.WAIT, 50.0, if (list.isEmpty()) "No Data" else "Warmup")
        }
      }

    // Run real walk-forward backtest audit & calibrate confidence honestly
    val backtestReport =
      if (includeBacktest && candles.size >= 32) {
        StrategyAccuracyValidator.validateOnHistory(
          token = token,
          symbol = symbol,
          timeframe = timeframe,
          candles = candles,
          orchestrator = this,
        )
      } else {
        BacktestAccuracyReport()
      }

    val calibratedConfidence =
      if (backtestReport.resolvedTrades >= 3 && finalSignal.action != ResearchSignalAction.WAIT) {
        val blended = (finalSignal.confidencePct * 0.60 + backtestReport.historicalWinRatePct * 0.40)
          .roundToInt()
        if (backtestReport.historicalWinRatePct < 55) blended.coerceIn(45, 76)
        else blended.coerceIn(55, 92)
      } else if (finalSignal.action != ResearchSignalAction.WAIT) {
        finalSignal.confidencePct.coerceAtMost(78)
      } else {
        finalSignal.confidencePct
      }

    // Coupled Stop-Loss & Dynamic Big-Target Engine (uses 7-agent zones + HTF + Snapshots)
    val slTargetPlan =
      if (snap != null && finalSignal.action != ResearchSignalAction.WAIT) {
        StopLossTargetEngine.computePlan(
          action = finalSignal.action,
          entryPrice = finalSignal.entryPrice,
          candles = candles,
          agentResults = primaryOut.agentResults,
          snapshot = snap,
          regime = finalSignal.regime,
          mtfStatus = mtfStatus,
          htfCandles = resolved15m.takeIf { it.isNotEmpty() },
        )
      } else null

    val assetClass = MarketAssetClass.infer(exchangeSegment, instrumentType, symbol)
    val optionsPlan =
      if (snap != null && finalSignal.entryPrice > 0.0) {
        OptionsDerivativesAnalyzer.evaluateOptionSetup(
          symbol = symbol,
          exchangeSegment = exchangeSegment,
          action = finalSignal.action,
          confidencePct = calibratedConfidence,
          spotPrice = finalSignal.entryPrice,
          slTargetPlan = slTargetPlan,
          snapshot = snap,
          regime = finalSignal.regime,
          mtfStatus = mtfStatus,
          availableDerivatives = availableDerivatives,
        )
      } else null

    // If user is directly trading an Options contract and the Options Risk Gate rejects it -> enforce WAIT
    val isOptionContract =
      instrumentType.uppercase().startsWith("OPT") ||
        symbol.uppercase().endsWith("CE") ||
        symbol.uppercase().endsWith("PE")
    if (isOptionContract && optionsPlan != null && !optionsPlan.isApprovedByAgents && finalSignal.action != ResearchSignalAction.WAIT) {
      finalSignal =
        finalSignal.copy(
          action = ResearchSignalAction.WAIT,
          confidencePct = min(calibratedConfidence, 45),
          stopLoss = null,
          targetPrice = null,
          rationale = "Options Safety Gate: ${optionsPlan.cautionNote}",
        )
    }

    val finalSl = if (finalSignal.action != ResearchSignalAction.WAIT) slTargetPlan?.stopLoss ?: finalSignal.stopLoss else null
    val finalTp = if (finalSignal.action != ResearchSignalAction.WAIT) slTargetPlan?.primaryTarget ?: finalSignal.targetPrice else null

    val reconfirmationSteps =
      buildList {
        add("1. Data Cycle: ${candles.size} bars ($timeframe) + ${resolved15m.size} HTF bars (15m)")
        add("2. 7-Agent Scan: ${finalSignal.activeAgentsCount}/7 active • ${finalSignal.conflictSummary}")
        add("3. MTF Gate: ${mtfStatus.label} (5m=${tf5mAction.label}, 15m=${tf15mAction.label})")
        if (slTargetPlan != null) {
          add("4. SL/TP Engine: ${slTargetPlan.setupPatternTag} (R:R 1:${slTargetPlan.riskRewardRatio})")
        } else {
          add("4. SL/TP Engine: Standing aside until structural invalidation aligns")
        }
        if (optionsPlan != null) {
          add("5. Options Check: ${optionsPlan.contractSymbol} | Δ ${optionsPlan.delta} | ${if (optionsPlan.isApprovedByAgents) "APPROVED" else "GATED"}")
        }
        if (backtestReport.resolvedTrades > 0) {
          add("6. Audit: ${backtestReport.wins}/${backtestReport.resolvedTrades} wins (${backtestReport.historicalWinRatePct}%)")
        }
      }

    val updatedRationale =
      buildString {
        append(finalSignal.rationale)
        if (slTargetPlan?.isBigExpansionSetup == true) {
          append(" • [${slTargetPlan.setupPatternTag} 1:${slTargetPlan.riskRewardRatio}]")
        }
        if (snap != null) {
          append(
            " | RSI ${snap.rsi14.roundToInt()}, MACD ${TechnicalIndicatorEngine.format2(snap.macd.histogram)}, " +
              "Struct ${snap.latestStructureTag.label}, PA ${snap.priceActionPattern}"
          )
          if (snap.trapType != TrapType.NONE) {
            append(", ${snap.trapType.label}")
          }
        }
      }

    return OrchestratorOutput(
      agentResults = primaryOut.agentResults,
      researchSignal =
        finalSignal.copy(
          confidencePct = calibratedConfidence,
          stopLoss = finalSl,
          targetPrice = finalTp,
          rationale = updatedRationale,
          mtfStatus = mtfStatus,
          tf5mAction = tf5mAction,
          tf15mAction = effective15mBias,
          backtestReport = backtestReport,
          slTargetPlan = if (finalSignal.action != ResearchSignalAction.WAIT) slTargetPlan else null,
          optionsPlan = optionsPlan,
          mtfMatrix = mtfMatrix,
          assetClass = assetClass,
          reconfirmationSteps = reconfirmationSteps,
        ),
    )
  }

  fun evaluateSingleTimeframe(
    token: String,
    symbol: String,
    timeframe: String,
    candles: List<CandlePoint>,
    latestTick: LiveMarketTick? = null,
    previousOpenInterest: Long = 0L,
  ): OrchestratorOutput {
    val now = currentTimeMillis()
    if (candles.isEmpty()) {
      return OrchestratorOutput(
        agentResults = emptyList(),
        researchSignal =
          ResearchSignal(
            signalId = "SIG_${token}_${timeframe}_0",
            token = token,
            symbol = symbol,
            timeframe = timeframe,
            action = ResearchSignalAction.WAIT,
            confidencePct = 0,
            bullishScore = 0.0,
            bearishScore = 0.0,
            regime = MarketRegime.RANGING,
            entryPrice = 0.0,
            stopLoss = null,
            targetPrice = null,
            activeAgentsCount = 0,
            conflictSummary = "No candle data",
            rationale = "Awaiting real historical or live candles for $symbol before running 7-agent orchestration.",
            candleTimestampMs = 0L,
            createdAt = now,
          ),
      )
    }

    val snap = TechnicalIndicatorEngine.computeSnapshot(candles, latestTick, previousOpenInterest)

    val structureResults = structureAgent.analyze(token, timeframe, candles)
    val fvgResults = fvgAgent.analyze(token, timeframe, candles)
    val liquidityResults = liquidityAgent.analyze(token, timeframe, candles)
    val orderBlockResults = orderBlockAgent.analyze(token, timeframe, candles)
    val regimeAssessment = regimeAgent.assess(token, timeframe, candles)
    val regimeResults = regimeAssessment?.let { listOf(it.resultItem) } ?: emptyList()
    val orderFlowResults =
      orderFlowAgent.analyzeWithTick(token, timeframe, candles, latestTick, previousOpenInterest)
    val vwapResults = sessionVwapAgent.analyze(token, timeframe, candles)

    val allResults =
      (structureResults +
          fvgResults +
          liquidityResults +
          orderBlockResults +
          regimeResults +
          orderFlowResults +
          vwapResults)
        .sortedByDescending { it.candleTimestampMs }

    val perAgentSpecs =
      listOf(
        AgentEvalSpec(
          agentName = structureAgent.name,
          results = structureResults,
          processDetail =
            "Analyzes BOS, CHoCH, HH/HL/LH/LL swing legs & Price Action (${snap.priceActionPattern})",
          metricsAnalyzed =
            listOf(
              "Seq: ${snap.structureSequence.takeLast(4).joinToString("→") { it.label }.ifBlank { "--" }}",
              "PA: ${snap.priceActionPattern}",
            ),
        ),
        AgentEvalSpec(
          agentName = liquidityAgent.name,
          results = liquidityResults,
          processDetail =
            "Scans Buy-Side (BSL) & Sell-Side (SSL) pools, EQH/EQL, Stop-Loss Hunts & Traps",
          metricsAnalyzed =
            listOf(
              "Trap: ${snap.trapType.label}",
              "Pools: ${liquidityResults.size}",
            ),
        ),
        AgentEvalSpec(
          agentName = fvgAgent.name,
          results = fvgResults,
          processDetail = "Detects 3-candle displacement Fair Value Gaps & mitigation status",
          metricsAnalyzed =
            listOf(
              "Active FVG: ${fvgResults.count { it.status == ZoneStatus.ACTIVE }}",
              "Mitigated: ${fvgResults.count { it.status == ZoneStatus.MITIGATED }}",
            ),
        ),
        AgentEvalSpec(
          agentName = orderBlockAgent.name,
          results = orderBlockResults,
          processDetail =
            "Identifies institutional Order Blocks, EMA 9/21/50 & SMA 200 trend, Floor Pivots",
          metricsAnalyzed =
            listOf(
              "EMA9/21: ${TechnicalIndicatorEngine.format2(snap.ema9)}/${TechnicalIndicatorEngine.format2(snap.ema21)}",
              "Pivot P: ${TechnicalIndicatorEngine.format2(snap.pivots.pivot)}",
            ),
        ),
        AgentEvalSpec(
          agentName = orderFlowAgent.name,
          results = orderFlowResults,
          processDetail =
            "Computes Volume Momentum (${((snap.volumeSpikeRatio * 10).roundToInt() / 10.0)}x), Delta, Best-5 Depth & OI Buildup",
          metricsAnalyzed =
            listOf(
              "Delta: ${snap.deltaPct.roundToInt()}%",
              "Depth: ${snap.marketDepthImbalancePct.roundToInt()}%",
              "OI: ${snap.oiBuildup.label}",
            ),
        ),
        AgentEvalSpec(
          agentName = regimeAgent.name,
          results = regimeResults,
          processDetail =
            "Classifies Trending/Ranging/High-Vol via Efficiency Ratio & ATR (${TechnicalIndicatorEngine.format2(snap.atr14)})",
          metricsAnalyzed =
            listOf(
              "Regime: ${regimeAssessment?.regime?.label ?: "Ranging"}",
              "ATR14: ${TechnicalIndicatorEngine.format2(snap.atr14)}",
            ),
        ),
        AgentEvalSpec(
          agentName = sessionVwapAgent.name,
          results = vwapResults,
          processDetail =
            "Evaluates Session VWAP (±1σ), RSI(14)=${snap.rsi14.roundToInt()} & MACD(${TechnicalIndicatorEngine.format2(snap.macd.histogram)})",
          metricsAnalyzed =
            listOf(
              "VWAP: ${TechnicalIndicatorEngine.format2(snap.vwap)}",
              "RSI14: ${snap.rsi14.roundToInt()}",
              "MACD: ${TechnicalIndicatorEngine.format2(snap.macd.histogram)}",
            ),
        ),
      )

    var bullishScore = 0.0
    var bearishScore = 0.0
    var bullishCount = 0
    var bearishCount = 0
    val bullishAgents = mutableListOf<String>()
    val bearishAgents = mutableListOf<String>()
    val votes = mutableListOf<AgentVoteSummary>()

    perAgentSpecs.forEach { spec ->
      val weight = AGENT_WEIGHTS[spec.agentName] ?: 1.0
      val representative =
        spec.results.firstOrNull { it.status == ZoneStatus.ACTIVE && it.direction != SmcDirection.NEUTRAL }
          ?: spec.results.firstOrNull()

      if (representative != null) {
        votes.add(
          AgentVoteSummary(
            agentName = spec.agentName,
            direction = representative.direction,
            confidence = representative.confidence,
            weight = weight,
            summary = representative.summary,
            processDetail = spec.processDetail,
            metricsAnalyzed = spec.metricsAnalyzed,
          )
        )
        when (representative.direction) {
          SmcDirection.BULLISH -> {
            bullishScore += representative.confidence * weight
            bullishCount++
            bullishAgents.add(spec.agentName.removeSuffix("Agent"))
          }
          SmcDirection.BEARISH -> {
            bearishScore += representative.confidence * weight
            bearishCount++
            bearishAgents.add(spec.agentName.removeSuffix("Agent"))
          }
          SmcDirection.NEUTRAL -> Unit
        }
      } else {
        votes.add(
          AgentVoteSummary(
            agentName = spec.agentName,
            direction = SmcDirection.NEUTRAL,
            confidence = 0.0,
            weight = weight,
            summary = "No active setup",
            processDetail = spec.processDetail,
            metricsAnalyzed = spec.metricsAnalyzed,
          )
        )
      }
    }

    val regime = regimeAssessment?.regime ?: MarketRegime.RANGING
    val totalDirectionalScore = bullishScore + bearishScore
    val maxScore = max(bullishScore, bearishScore)
    val minScore = min(bullishScore, bearishScore)
    val conflictRatio = if (maxScore > 0.0) minScore / maxScore else 1.0
    val netMargin =
      if (totalDirectionalScore > 0.0) abs(bullishScore - bearishScore) / totalDirectionalScore
      else 0.0

    val requiredNetMargin =
      when (regime) {
        MarketRegime.TRENDING_UP,
        MarketRegime.TRENDING_DOWN -> 0.28
        MarketRegime.RANGING -> 0.38
        MarketRegime.HIGH_VOLATILITY -> 0.45
      }

    val latestCandle = candles.last()
    val entryPrice = latestTick?.lastTradedPrice ?: latestCandle.close
    val atrEstimate = estimateAtr(candles)

    val activeAgentsCount = votes.count { it.confidence > 0.0 }
    val conflictSummary =
      when {
        bullishAgents.isNotEmpty() && bearishAgents.isNotEmpty() ->
          "Bullish: ${bullishAgents.joinToString(", ")} vs Bearish: ${bearishAgents.joinToString(", ")}"
        bullishAgents.isNotEmpty() -> "Aligned Bullish: ${bullishAgents.joinToString(", ")}"
        bearishAgents.isNotEmpty() -> "Aligned Bearish: ${bearishAgents.joinToString(", ")}"
        else -> "All 7 agents neutral"
      }

    val hasStrongConflict = conflictRatio >= 0.55 && bullishCount >= 2 && bearishCount >= 2
    val bullTrapBlocked = snap.trapType == TrapType.BULL_TRAP
    val bearTrapBlocked = snap.trapType == TrapType.BEAR_TRAP

    val (action, confidencePct, stopLoss, targetPrice, rationale) =
      when {
        candles.size < 10 ->
          SignalDecision(
            action = ResearchSignalAction.WAIT,
            confidencePct = 20,
            stopLoss = null,
            targetPrice = null,
            rationale = "Insufficient candles (${candles.size}/10 minimum) for multi-agent confirmation.",
          )
        hasStrongConflict ->
          SignalDecision(
            action = ResearchSignalAction.WAIT,
            confidencePct = ((1.0 - conflictRatio) * 100.0).roundToInt().coerceIn(25, 52),
            stopLoss = null,
            targetPrice = null,
            rationale = "Conflict detected ($conflictSummary) in ${regime.label} regime. Standing aside.",
          )
        bullishScore > bearishScore && bullishCount >= 3 && netMargin >= requiredNetMargin -> {
          if (bullTrapBlocked) {
            SignalDecision(
              action = ResearchSignalAction.WAIT,
              confidencePct = 42,
              stopLoss = null,
              targetPrice = null,
              rationale = "Bull Trap / BSL SL-Hunt detected near ${TechnicalIndicatorEngine.format2(snap.trapLevel ?: entryPrice)}. Avoiding false breakout BUY.",
            )
          } else {
            val conf =
              (52.0 + netMargin * 28.0 + (bullishCount / 7.0) * 12.0)
                .roundToInt()
                .coerceIn(58, 90)
            val structuralStop =
              findBullishStop(
                entryPrice = entryPrice,
                atr = atrEstimate,
                candles = candles,
                results = allResults,
              )
            val risk = max(entryPrice - structuralStop, atrEstimate * 0.8)
            val target = entryPrice + risk * 2.0
            SignalDecision(
              action = ResearchSignalAction.BUY,
              confidencePct = conf,
              stopLoss = structuralStop,
              targetPrice = target,
              rationale =
                "$bullishCount/7 agents aligned Bullish (${bullishAgents.joinToString(", ")}) in ${regime.label} regime.",
            )
          }
        }
        bearishScore > bullishScore && bearishCount >= 3 && netMargin >= requiredNetMargin -> {
          if (bearTrapBlocked) {
            SignalDecision(
              action = ResearchSignalAction.WAIT,
              confidencePct = 42,
              stopLoss = null,
              targetPrice = null,
              rationale = "Bear Trap / SSL SL-Hunt detected near ${TechnicalIndicatorEngine.format2(snap.trapLevel ?: entryPrice)}. Avoiding false breakdown SELL.",
            )
          } else {
            val conf =
              (52.0 + netMargin * 28.0 + (bearishCount / 7.0) * 12.0)
                .roundToInt()
                .coerceIn(58, 90)
            val structuralStop =
              findBearishStop(
                entryPrice = entryPrice,
                atr = atrEstimate,
                candles = candles,
                results = allResults,
              )
            val risk = max(structuralStop - entryPrice, atrEstimate * 0.8)
            val target = entryPrice - risk * 2.0
            SignalDecision(
              action = ResearchSignalAction.SELL,
              confidencePct = conf,
              stopLoss = structuralStop,
              targetPrice = target,
              rationale =
                "$bearishCount/7 agents aligned Bearish (${bearishAgents.joinToString(", ")}) in ${regime.label} regime.",
            )
          }
        }
        else ->
          SignalDecision(
            action = ResearchSignalAction.WAIT,
            confidencePct = (30.0 + netMargin * 30.0).roundToInt().coerceIn(30, 55),
            stopLoss = null,
            targetPrice = null,
            rationale =
              "Low directional conviction ($conflictSummary) in ${regime.label} regime. Awaiting clearer confluence.",
          )
      }

    val signal =
      ResearchSignal(
        signalId = "SIG_${token}_${timeframe}_${latestCandle.timestampMs}",
        token = token,
        symbol = symbol,
        timeframe = timeframe,
        action = action,
        confidencePct = confidencePct,
        bullishScore = (bullishScore * 100.0).roundToInt() / 100.0,
        bearishScore = (bearishScore * 100.0).roundToInt() / 100.0,
        regime = regime,
        entryPrice = entryPrice,
        stopLoss = stopLoss,
        targetPrice = targetPrice,
        activeAgentsCount = activeAgentsCount,
        conflictSummary = conflictSummary,
        rationale = rationale,
        candleTimestampMs = latestCandle.timestampMs,
        createdAt = now,
        agentVotes = votes,
        technicalSnapshot = snap,
      )

    return OrchestratorOutput(
      agentResults = allResults,
      researchSignal = signal,
    )
  }

  private fun estimateAtr(candles: List<CandlePoint>, period: Int = 14): Double {
    val window = candles.takeLast(period + 1)
    if (window.size < 2) {
      val last = candles.last()
      return max(last.high - last.low, last.close * 0.0025)
    }
    var trSum = 0.0
    for (i in 1 until window.size) {
      val curr = window[i]
      val prev = window[i - 1]
      trSum +=
        max(
          curr.high - curr.low,
          max(abs(curr.high - prev.close), abs(curr.low - prev.close)),
        )
    }
    return (trSum / (window.size - 1)).coerceAtLeast(candles.last().close * 0.001)
  }

  private fun findBullishStop(
    entryPrice: Double,
    atr: Double,
    candles: List<CandlePoint>,
    results: List<AgentResultItem>,
  ): Double {
    val candidate =
      results
        .filter {
          it.status == ZoneStatus.ACTIVE &&
            it.direction == SmcDirection.BULLISH &&
            (it.zoneType == SmcZoneType.BULLISH_OB || it.zoneType == SmcZoneType.BULLISH_FVG) &&
            it.zoneLow < entryPrice
        }
        .maxByOrNull { it.zoneLow }
        ?.zoneLow
        ?: candles.takeLast(6).minOf { it.low }

    val buffered = candidate - atr * 0.25
    return min(buffered, entryPrice - atr * 0.75)
  }

  private fun findBearishStop(
    entryPrice: Double,
    atr: Double,
    candles: List<CandlePoint>,
    results: List<AgentResultItem>,
  ): Double {
    val candidate =
      results
        .filter {
          it.status == ZoneStatus.ACTIVE &&
            it.direction == SmcDirection.BEARISH &&
            (it.zoneType == SmcZoneType.BEARISH_OB || it.zoneType == SmcZoneType.BEARISH_FVG) &&
            it.zoneHigh > entryPrice
        }
        .minByOrNull { it.zoneHigh }
        ?.zoneHigh
        ?: candles.takeLast(6).maxOf { it.high }

    val buffered = candidate + atr * 0.25
    return max(buffered, entryPrice + atr * 0.75)
  }

  private data class AgentEvalSpec(
    val agentName: String,
    val results: List<AgentResultItem>,
    val processDetail: String,
    val metricsAnalyzed: List<String>,
  )

  private data class SignalDecision(
    val action: ResearchSignalAction,
    val confidencePct: Int,
    val stopLoss: Double?,
    val targetPrice: Double?,
    val rationale: String,
  )
}
