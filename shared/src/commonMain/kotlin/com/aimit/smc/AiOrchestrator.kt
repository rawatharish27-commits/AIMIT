package com.aimit.smc

import com.aimit.db.currentTimeMillis
import com.aimit.domain.model.CandlePoint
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

  fun evaluate(
    token: String,
    symbol: String,
    timeframe: String,
    candles: List<CandlePoint>,
    latestTick: LiveMarketTick? = null,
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

    val structureResults = structureAgent.analyze(token, timeframe, candles)
    val fvgResults = fvgAgent.analyze(token, timeframe, candles)
    val liquidityResults = liquidityAgent.analyze(token, timeframe, candles)
    val orderBlockResults = orderBlockAgent.analyze(token, timeframe, candles)
    val regimeAssessment = regimeAgent.assess(token, timeframe, candles)
    val regimeResults = regimeAssessment?.let { listOf(it.resultItem) } ?: emptyList()
    val orderFlowResults = orderFlowAgent.analyzeWithTick(token, timeframe, candles, latestTick)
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

    val perAgentOutputs =
      listOf(
        structureAgent.name to structureResults,
        fvgAgent.name to fvgResults,
        liquidityAgent.name to liquidityResults,
        orderBlockAgent.name to orderBlockResults,
        regimeAgent.name to regimeResults,
        orderFlowAgent.name to orderFlowResults,
        sessionVwapAgent.name to vwapResults,
      )

    var bullishScore = 0.0
    var bearishScore = 0.0
    var bullishCount = 0
    var bearishCount = 0
    val bullishAgents = mutableListOf<String>()
    val bearishAgents = mutableListOf<String>()
    val votes = mutableListOf<AgentVoteSummary>()

    perAgentOutputs.forEach { (agentName, results) ->
      val weight = AGENT_WEIGHTS[agentName] ?: 1.0
      val representative =
        results.firstOrNull { it.status == ZoneStatus.ACTIVE && it.direction != SmcDirection.NEUTRAL }
          ?: results.firstOrNull()

      if (representative != null) {
        votes.add(
          AgentVoteSummary(
            agentName = agentName,
            direction = representative.direction,
            confidence = representative.confidence,
            weight = weight,
            summary = representative.summary,
          )
        )
        when (representative.direction) {
          SmcDirection.BULLISH -> {
            bullishScore += representative.confidence * weight
            bullishCount++
            bullishAgents.add(agentName.removeSuffix("Agent"))
          }
          SmcDirection.BEARISH -> {
            bearishScore += representative.confidence * weight
            bearishCount++
            bearishAgents.add(agentName.removeSuffix("Agent"))
          }
          SmcDirection.NEUTRAL -> Unit
        }
      } else {
        votes.add(
          AgentVoteSummary(
            agentName = agentName,
            direction = SmcDirection.NEUTRAL,
            confidence = 0.0,
            weight = weight,
            summary = "No active setup",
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
        MarketRegime.RANGING -> 0.36
        MarketRegime.HIGH_VOLATILITY -> 0.44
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
          val conf =
            (52.0 + netMargin * 34.0 + (bullishCount / 7.0) * 14.0)
              .roundToInt()
              .coerceIn(58, 94)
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
        bearishScore > bullishScore && bearishCount >= 3 && netMargin >= requiredNetMargin -> {
          val conf =
            (52.0 + netMargin * 34.0 + (bearishCount / 7.0) * 14.0)
              .roundToInt()
              .coerceIn(58, 94)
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

  private data class SignalDecision(
    val action: ResearchSignalAction,
    val confidencePct: Int,
    val stopLoss: Double?,
    val targetPrice: Double?,
    val rationale: String,
  )
}
