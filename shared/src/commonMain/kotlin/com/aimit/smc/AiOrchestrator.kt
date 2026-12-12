package com.aimit.smc

import com.aimit.db.currentTimeMillis
import com.aimit.domain.model.CandlePoint
import com.aimit.domain.model.InstrumentItem
import com.aimit.domain.model.ResearchSignalAction
import com.aimit.network.LiveMarketTick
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
        "LiquidityAgent" to 1.25,
        "StructureAgent" to 1.30,
        "RegimeAgent" to 1.00,
        "FvgAgent" to 1.05,
        "OrderFlowAgent" to 1.20,
        "SessionVwapAgent" to 1.15,
        "OrderBlockAgent" to 1.25,
      )
  }

  /**
   * Full Causal Multi-Agent Big-Move Pipeline (Python Strategy Parity):
   *   1. LiquidityAgent  -> SSL / BSL Sweep (`swingLen = 5`, `sweepWin = 25`)
   *   2. StructureAgent  -> CHoCH / BOS after sweep
   *   3. RegimeAgent     -> Wilder ATR(14) + Displacement (`body >= 1.3 ATR`, `bodyRatio >= 0.6`)
   *   4. FvgAgent        -> 3-candle FVG & OB/FVG Overlap confluence
   *   5. OrderFlowAgent  -> Tick-Level + Proxy CVD (`cvdLen = 12`, `ema = 24`, `cvd_z`), Depth & OI
   *   6. SessionVwapAgent-> Causal 15m HTF Pivot Bias (`+1/-1/0`) + VWAP/RSI/MACD
   *   7. OrderBlockAgent -> OB Retest Entry Zone `[zlo..zhi]`, Space/Opp-OB Gates & Daily Lock
   *
   * Foolproof execution gate: `BUY`/`SELL` fires ONLY on `ENTRY` / `TAKE_PROFIT_WARNING`
   * after an OB retest passes all 7 checkpoints and risk/space/daily gates.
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
    realTickDeltas: List<Double?>? = null,
    enforceSessionFilter: Boolean = true,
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
            rationale = "Awaiting real historical or live candles for $symbol before running 7-agent Big-Move orchestration.",
            candleTimestampMs = 0L,
            createdAt = now,
            detectorState = DetectorStateSnapshot(reason = "No candles available"),
          ),
      )
    }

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

    // 1. Run single-pass O(N) causal Big-Move Detector
    val params =
      BigMoveDetectorEngine.DetectorParams.forMarket(
        exchangeSegment = exchangeSegment,
        timeframe = timeframe,
        enforceSessionFilter = enforceSessionFilter,
      )
    val eval =
      BigMoveDetectorEngine.evaluate(
        candles = candles,
        params = params,
        realTickDeltas = realTickDeltas,
        externalHtf15mCandles = resolved15m.takeIf { it.isNotEmpty() },
        timeframe = timeframe,
      )
    val det = eval.snapshot
    val ind = eval.indicators
    val cl = det.checklist

    // 2. Run all 7 underlying SMC / OrderFlow / Indicator agents
    val snap = TechnicalIndicatorEngine.computeSnapshot(candles, latestTick, previousOpenInterest)
    val structureResults = structureAgent.analyze(token, timeframe, candles)
    val fvgResults = fvgAgent.analyze(token, timeframe, candles)
    val liquidityResults = liquidityAgent.analyze(token, timeframe, candles)
    val rawOrderBlockResults = orderBlockAgent.analyze(token, timeframe, candles)
    val regimeAssessment = regimeAgent.assess(token, timeframe, candles)
    val regimeResults = regimeAssessment?.let { listOf(it.resultItem) } ?: emptyList()
    val orderFlowResults =
      orderFlowAgent.analyzeWithTick(
        token = token,
        timeframe = timeframe,
        candles = candles,
        latestTick = latestTick,
        previousOpenInterest = previousOpenInterest,
        realTickDeltas = realTickDeltas,
      )
    val vwapResults = sessionVwapAgent.analyze(token, timeframe, candles)

    val latestCandle = candles.last()
    val setupObZoneItem =
      eval.activeSetupZone?.let { (zlo, zhi) ->
        val dir = det.direction ?: ResearchSignalAction.BUY
        val smcDir = if (dir == ResearchSignalAction.BUY) SmcDirection.BULLISH else SmcDirection.BEARISH
        val zoneType = if (dir == ResearchSignalAction.BUY) SmcZoneType.BULLISH_OB else SmcZoneType.BEARISH_OB
        AgentResultItem(
          resultId = "BigMoveOB_${token}_${timeframe}_${latestCandle.timestampMs}",
          agentName = orderBlockAgent.name,
          token = token,
          timeframe = timeframe,
          zoneType = zoneType,
          direction = smcDir,
          priceLevel = (zlo + zhi) * 0.5,
          zoneHigh = zhi,
          zoneLow = zlo,
          confidence = (det.confidencePct / 100.0).coerceIn(0.60, 0.99),
          status = ZoneStatus.ACTIVE,
          candleTimestampMs = latestCandle.timestampMs,
          summary =
            "${det.stage.label}: ${dir.label} OB Zone [${format2(zlo)}–${format2(zhi)}]" +
              if (det.obFvgOverlap) " + FVG Overlap" else "",
          createdAt = now,
        )
      }

    val orderBlockResults =
      if (setupObZoneItem != null) listOf(setupObZoneItem) + rawOrderBlockResults
      else rawOrderBlockResults

    val allResults =
      (structureResults +
          fvgResults +
          liquidityResults +
          orderBlockResults +
          regimeResults +
          orderFlowResults +
          vwapResults)
        .sortedByDescending { it.candleTimestampMs }

    val detSmcDir =
      when (det.direction) {
        ResearchSignalAction.BUY -> SmcDirection.BULLISH
        ResearchSignalAction.SELL -> SmcDirection.BEARISH
        else -> SmcDirection.NEUTRAL
      }
    val htfSmcDir =
      when {
        det.htfBiasValue > 0 -> SmcDirection.BULLISH
        det.htfBiasValue < 0 -> SmcDirection.BEARISH
        else -> SmcDirection.NEUTRAL
      }
    val cvdLastIdx = (ind.cvdUp.size - 1).coerceAtLeast(0)
    val cvdSmcDir =
      when {
        ind.cvdUp.getOrNull(cvdLastIdx) == true -> SmcDirection.BULLISH
        ind.cvdDn.getOrNull(cvdLastIdx) == true -> SmcDirection.BEARISH
        else -> orderFlowResults.firstOrNull()?.direction ?: SmcDirection.NEUTRAL
      }

    fun checkTag(ok: Boolean): String = if (ok) "PASS" else "WAIT"

    // 3. Build 7 Agent Vote Summaries strictly aligned to the 7 Python Strategy Checkpoints
    val votes =
      listOf(
        AgentVoteSummary(
          agentName = liquidityAgent.name,
          direction =
            if (cl.sweep && detSmcDir != SmcDirection.NEUTRAL) detSmcDir
            else liquidityResults.firstOrNull { it.status == ZoneStatus.ACTIVE }?.direction ?: SmcDirection.NEUTRAL,
          confidence = if (cl.sweep) 0.88 else (liquidityResults.firstOrNull()?.confidence ?: 0.0),
          weight = AGENT_WEIGHTS[liquidityAgent.name] ?: 1.25,
          summary =
            if (cl.sweep) "Checkpoint 1 [PASS]: ${det.direction?.label ?: ""} Liquidity Sweep confirmed"
            else (liquidityResults.firstOrNull()?.summary ?: "Checkpoint 1 [WAIT]: Scanning SSL/BSL pools (swingLen=${params.swingLen})"),
          processDetail = "1. Liquidity Sweep (SSL/BSL stop-run within ${params.sweepWin} bars)",
          metricsAnalyzed =
            listOf(
              "1.Sweep: ${checkTag(cl.sweep)}",
              "Pools: ${liquidityResults.size}",
              "Trap: ${snap.trapType.label}",
            ),
        ),
        AgentVoteSummary(
          agentName = structureAgent.name,
          direction =
            if (cl.structureBreak && detSmcDir != SmcDirection.NEUTRAL) detSmcDir
            else structureResults.firstOrNull { it.status == ZoneStatus.ACTIVE }?.direction ?: SmcDirection.NEUTRAL,
          confidence = if (cl.structureBreak) 0.90 else (structureResults.firstOrNull()?.confidence ?: 0.0),
          weight = AGENT_WEIGHTS[structureAgent.name] ?: 1.30,
          summary =
            if (cl.structureBreak) "Checkpoint 2 [PASS]: Post-sweep CHoCH/BOS structural break confirmed"
            else (structureResults.firstOrNull()?.summary ?: "Checkpoint 2 [WAIT]: Awaiting CHoCH/BOS close beyond swing"),
          processDetail = "2. Market Structure (CHoCH / BOS after sweep + ${snap.priceActionPattern})",
          metricsAnalyzed =
            listOf(
              "2.Break: ${checkTag(cl.structureBreak)}",
              "Seq: ${snap.structureSequence.takeLast(4).joinToString("→") { it.label }.ifBlank { "--" }}",
            ),
        ),
        AgentVoteSummary(
          agentName = regimeAgent.name,
          direction =
            if (cl.displacement && detSmcDir != SmcDirection.NEUTRAL) detSmcDir
            else regimeResults.firstOrNull()?.direction ?: SmcDirection.NEUTRAL,
          confidence = if (cl.displacement) 0.86 else (regimeResults.firstOrNull()?.confidence ?: 0.0),
          weight = AGENT_WEIGHTS[regimeAgent.name] ?: 1.00,
          summary =
            if (cl.displacement) "Checkpoint 3 [PASS]: Displacement candle >= ${params.dispMult}x Wilder ATR (${format2(det.atrWilder)})"
            else (regimeResults.firstOrNull()?.summary ?: "Checkpoint 3 [WAIT]: No >= ${params.dispMult}x ATR displacement in window"),
          processDetail = "3. Displacement & Wilder ATR(${params.atrLen}) [body >= ${params.dispMult}x ATR, bodyRatio >= ${params.bodyRatio}]",
          metricsAnalyzed =
            listOf(
              "3.Disp: ${checkTag(cl.displacement)}",
              "W-ATR: ${format2(det.atrWilder)}",
              "Regime: ${regimeAssessment?.regime?.label ?: "Ranging"}",
            ),
        ),
        AgentVoteSummary(
          agentName = fvgAgent.name,
          direction =
            if (cl.fvg && detSmcDir != SmcDirection.NEUTRAL) detSmcDir
            else fvgResults.firstOrNull { it.status == ZoneStatus.ACTIVE }?.direction ?: SmcDirection.NEUTRAL,
          confidence =
            if (cl.fvg) (if (det.obFvgOverlap) 0.94 else 0.84)
            else (fvgResults.firstOrNull()?.confidence ?: 0.0),
          weight = AGENT_WEIGHTS[fvgAgent.name] ?: 1.05,
          summary =
            when {
              cl.fvg && det.obFvgOverlap -> "Checkpoint 4 [PASS]: 3-candle FVG overlaps Order Block (+15% score)"
              cl.fvg -> "Checkpoint 4 [PASS]: Displacement FVG imbalance confirmed"
              else -> fvgResults.firstOrNull()?.summary ?: "Checkpoint 4 [WAIT]: No active FVG imbalance in displacement"
            },
          processDetail = "4. Fair Value Gap & OB+FVG Overlap confluence",
          metricsAnalyzed =
            listOf(
              "4.FVG: ${checkTag(cl.fvg)}",
              "Overlap: ${if (det.obFvgOverlap) "YES" else "NO"}",
              "Active: ${fvgResults.count { it.status == ZoneStatus.ACTIVE }}",
            ),
        ),
        AgentVoteSummary(
          agentName = orderFlowAgent.name,
          direction =
            if (cl.cvd && detSmcDir != SmcDirection.NEUTRAL) detSmcDir
            else cvdSmcDir,
          confidence =
            if (cl.cvd) 0.88
            else (orderFlowResults.firstOrNull()?.confidence ?: 0.0),
          weight = AGENT_WEIGHTS[orderFlowAgent.name] ?: 1.20,
          summary =
            orderFlowResults.firstOrNull()?.summary
              ?: "Checkpoint 5 [${checkTag(cl.cvd)}]: TickCVD Cov ${det.cvdCoveragePct}% • cvd_z=${format2(det.cvdZ)}",
          processDetail = "5. Tick-Level & Proxy CVD (${params.cvdLen}-bar & EMA-24), Z-score, Depth & OI",
          metricsAnalyzed =
            listOf(
              "5.CVD: ${checkTag(cl.cvd)}",
              "cvd_z: ${format2(det.cvdZ)}",
              "TickCov: ${det.cvdCoveragePct}%",
            ),
        ),
        AgentVoteSummary(
          agentName = sessionVwapAgent.name,
          direction =
            if (htfSmcDir != SmcDirection.NEUTRAL) htfSmcDir
            else vwapResults.firstOrNull()?.direction ?: SmcDirection.NEUTRAL,
          confidence =
            when {
              cl.htfBias && htfSmcDir != SmcDirection.NEUTRAL -> 0.88
              !cl.htfBias -> 0.82
              else -> vwapResults.firstOrNull()?.confidence ?: 0.55
            },
          weight = AGENT_WEIGHTS[sessionVwapAgent.name] ?: 1.15,
          summary =
            when {
              det.htfBiasValue > 0 -> "Checkpoint 6 [15m BULL +1]: Causal 15m HH+HL + VWAP ${format2(snap.vwap)}"
              det.htfBiasValue < 0 -> "Checkpoint 6 [15m BEAR -1]: Causal 15m LH+LL + VWAP ${format2(snap.vwap)}"
              else -> "Checkpoint 6 [15m NEUTRAL 0]: Does not block LTF setup • VWAP ${format2(snap.vwap)}"
            },
          processDetail = "6. Causal 15m HTF Pivot Bias (+1/-1/0) + Session VWAP, RSI(${snap.rsi14.roundToInt()}) & MACD",
          metricsAnalyzed =
            listOf(
              "6.15mHTF: ${when { det.htfBiasValue > 0 -> "BULL(+1)"; det.htfBiasValue < 0 -> "BEAR(-1)"; else -> "NEUT(0)" }}",
              "Gate: ${checkTag(cl.htfBias)}",
              "RSI: ${snap.rsi14.roundToInt()}",
            ),
        ),
        AgentVoteSummary(
          agentName = orderBlockAgent.name,
          direction =
            if (det.stage in setOf(DetectorStage.ARMED, DetectorStage.ENTRY, DetectorStage.TAKE_PROFIT_WARNING) && detSmcDir != SmcDirection.NEUTRAL) {
              detSmcDir
            } else {
              orderBlockResults.firstOrNull { it.status == ZoneStatus.ACTIVE }?.direction ?: SmcDirection.NEUTRAL
            },
          confidence =
            when (det.stage) {
              DetectorStage.ENTRY, DetectorStage.TAKE_PROFIT_WARNING -> (det.confidencePct / 100.0).coerceIn(0.65, 0.99)
              DetectorStage.ARMED -> (det.confidencePct / 100.0).coerceIn(0.60, 0.95)
              else -> orderBlockResults.firstOrNull()?.confidence ?: 0.0
            },
          weight = AGENT_WEIGHTS[orderBlockAgent.name] ?: 1.25,
          summary =
            when {
              det.entryZoneLow != null && det.entryZoneHigh != null ->
                "${det.stage.label}: OB Zone [${format2(det.entryZoneLow)}–${format2(det.entryZoneHigh)}] • Sig ${det.signalsToday}/${det.maxSignalsPerDay} • SL ${det.consecSl}/${det.maxConsecSl}"
              else ->
                "Checkpoint 7 [${checkTag(cl.session)}]: Fresh OBs=${det.freshObCount} • Daily ${det.signalsToday}/${det.maxSignalsPerDay}, SL ${det.consecSl}/${det.maxConsecSl}"
            },
          processDetail = "7. OB Retest Entry Zone, Space >= 2R Gate, Opposing-OB Filter & Daily Discipline Lock",
          metricsAnalyzed =
            listOf(
              "7.Session: ${checkTag(cl.session)}",
              "Stage: ${det.stage.name}",
              "Daily: ${det.signalsToday}/${det.maxSignalsPerDay}",
            ),
        ),
      )

    var bullishScore = 0.0
    var bearishScore = 0.0
    val bullishAgents = mutableListOf<String>()
    val bearishAgents = mutableListOf<String>()
    votes.forEach { v ->
      when (v.direction) {
        SmcDirection.BULLISH -> {
          bullishScore += v.confidence * v.weight
          bullishAgents.add(v.agentName.removeSuffix("Agent"))
        }
        SmcDirection.BEARISH -> {
          bearishScore += v.confidence * v.weight
          bearishAgents.add(v.agentName.removeSuffix("Agent"))
        }
        SmcDirection.NEUTRAL -> Unit
      }
    }

    val regime = regimeAssessment?.regime ?: MarketRegime.RANGING
    val activeAgentsCount = votes.count { it.confidence > 0.0 }
    val conflictSummary =
      when {
        det.stage == DetectorStage.ENTRY || det.stage == DetectorStage.TAKE_PROFIT_WARNING ->
          "7/7 Big-Move Confirmed (${det.direction?.label ?: ""}) • ${cl.passedCount}/7 Checks"
        det.stage == DetectorStage.ARMED ->
          "7/7 ARMED (${det.direction?.label ?: ""}) • Waiting OB Retest"
        bullishAgents.isNotEmpty() && bearishAgents.isNotEmpty() ->
          "Bull: ${bullishAgents.joinToString(", ")} vs Bear: ${bearishAgents.joinToString(", ")}"
        bullishAgents.isNotEmpty() -> "Watching Bull (${cl.passedCount}/7): ${bullishAgents.joinToString(", ")}"
        bearishAgents.isNotEmpty() -> "Watching Bear (${cl.passedCount}/7): ${bearishAgents.joinToString(", ")}"
        else -> "Checklist ${cl.passedCount}/7 • ${det.stage.label}"
      }

    // 4. Determine strict Entry Action + External 15m MTF Safety Check
    val entryPrice = latestTick?.lastTradedPrice ?: latestCandle.close
    var finalAction =
      when (det.stage) {
        DetectorStage.ENTRY,
        DetectorStage.TAKE_PROFIT_WARNING -> det.direction ?: ResearchSignalAction.WAIT
        else -> ResearchSignalAction.WAIT
      }

    val causal15m = resolved15m.filter { it.timestampMs <= latestCandle.timestampMs }
    val external15mBias =
      if (causal15m.size >= 10 && tfLower != "15m") {
        val htfSnap = TechnicalIndicatorEngine.computeSnapshot(causal15m.takeLast(80))
        val firstOpen = causal15m.first().open
        val lastClose = causal15m.last().close
        when {
          htfSnap.ema9 > htfSnap.ema21 * 1.0015 &&
            lastClose > firstOpen * 1.0015 &&
            htfSnap.rsi14 >= 54.0 -> ResearchSignalAction.BUY
          htfSnap.ema9 < htfSnap.ema21 * 0.9985 &&
            lastClose < firstOpen * 0.9985 &&
            htfSnap.rsi14 <= 46.0 -> ResearchSignalAction.SELL
          else -> ResearchSignalAction.WAIT
        }
      } else {
        ResearchSignalAction.WAIT
      }

    val tf15mAction =
      when {
        det.htfBiasValue > 0 -> ResearchSignalAction.BUY
        det.htfBiasValue < 0 -> ResearchSignalAction.SELL
        else -> external15mBias
      }
    val tf5mAction = det.direction ?: finalAction

    var mtfStatus: MultiTimeframeStatus =
      when {
        finalAction == ResearchSignalAction.BUY && tf15mAction == ResearchSignalAction.SELL -> MultiTimeframeStatus.CONFLICT
        finalAction == ResearchSignalAction.SELL && tf15mAction == ResearchSignalAction.BUY -> MultiTimeframeStatus.CONFLICT
        det.direction == ResearchSignalAction.BUY && tf15mAction == ResearchSignalAction.BUY -> MultiTimeframeStatus.CONFIRMED_BULL
        det.direction == ResearchSignalAction.SELL && tf15mAction == ResearchSignalAction.SELL -> MultiTimeframeStatus.CONFIRMED_BEAR
        det.htfBiasValue == 0 && resolved15m.size < 10 -> MultiTimeframeStatus.SINGLE_TF
        finalAction == ResearchSignalAction.BUY -> MultiTimeframeStatus.CONFIRMED_BULL
        finalAction == ResearchSignalAction.SELL -> MultiTimeframeStatus.CONFIRMED_BEAR
        else -> MultiTimeframeStatus.SINGLE_TF
      }

    var finalRationale = det.reason.ifBlank { "Scanning structure for Sweep + CHoCH + OB Retest." }
    var finalDetectorSnapshot = det

    if (finalAction != ResearchSignalAction.WAIT && mtfStatus == MultiTimeframeStatus.CONFLICT) {
      finalAction = ResearchSignalAction.WAIT
      finalRationale =
        "MTF Conflict Blocked: $timeframe=${det.direction?.label ?: "WAIT"} opposes 15m HTF bias=${tf15mAction.label}."
      finalDetectorSnapshot =
        det.copy(
          stage = DetectorStage.NO_TRADE,
          checklist = det.checklist.copy(htfBias = false),
          reason = finalRationale,
        )
    }

    // 5. Build MTF Matrix (1m / 5m / 15m / 1h / 1d)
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
          MtfTimeframeSummary(
            tfKey,
            list.size,
            ResearchSignalAction.WAIT,
            50.0,
            if (list.isEmpty()) "No Data" else "Warmup",
          )
        }
      }

    // 6. Reuse single-pass Detector evaluation for historical accuracy audit (O(N), zero extra loop)
    val backtestReport =
      if (includeBacktest && candles.size >= 32) {
        StrategyAccuracyValidator.validateOnHistory(
          token = token,
          symbol = symbol,
          timeframe = timeframe,
          candles = candles,
          orchestrator = this,
          exchangeSegment = exchangeSegment,
          realTickDeltas = realTickDeltas,
          htf15mCandles = resolved15m.takeIf { it.isNotEmpty() },
          detectorResult = eval,
        )
      } else {
        BacktestAccuracyReport()
      }

    val rawConfidence =
      when {
        candles.size < 10 -> 20
        finalAction != ResearchSignalAction.WAIT -> det.confidencePct.coerceIn(58, 99)
        finalDetectorSnapshot.stage == DetectorStage.ARMED -> det.confidencePct.coerceIn(55, 95)
        finalDetectorSnapshot.stage == DetectorStage.WATCH ->
          (35 + cl.passedCount * 4).coerceIn(35, 58)
        else -> (20 + cl.passedCount * 4).coerceIn(20, 48)
      }

    val calibratedConfidence =
      if (backtestReport.resolvedTrades >= 3 && finalAction != ResearchSignalAction.WAIT) {
        val blended = (rawConfidence * 0.65 + backtestReport.historicalWinRatePct * 0.35).roundToInt()
        if (backtestReport.historicalWinRatePct < 45) blended.coerceIn(50, 78)
        else blended.coerceIn(58, 96)
      } else {
        rawConfidence
      }

    // 7. Coupled SL/Target Engine synced directly to Big-Move Detector levels
    val slTargetPlan =
      if (finalAction != ResearchSignalAction.WAIT) {
        StopLossTargetEngine.computePlan(
          action = finalAction,
          entryPrice = entryPrice,
          candles = candles,
          agentResults = allResults,
          snapshot = snap,
          regime = regime,
          mtfStatus = mtfStatus,
          htfCandles = resolved15m.takeIf { it.isNotEmpty() },
          detectorState = finalDetectorSnapshot,
        )
      } else {
        null
      }

    val assetClass = MarketAssetClass.infer(exchangeSegment, instrumentType, symbol)
    val optionsPlan =
      if (entryPrice > 0.0) {
        OptionsDerivativesAnalyzer.evaluateOptionSetup(
          symbol = symbol,
          exchangeSegment = exchangeSegment,
          action = finalAction,
          confidencePct = calibratedConfidence,
          spotPrice = entryPrice,
          slTargetPlan = slTargetPlan,
          snapshot = snap,
          regime = regime,
          mtfStatus = mtfStatus,
          availableDerivatives = availableDerivatives,
        )
      } else {
        null
      }

    val isOptionContract =
      instrumentType.uppercase().startsWith("OPT") ||
        symbol.uppercase().endsWith("CE") ||
        symbol.uppercase().endsWith("PE")
    if (
      isOptionContract &&
        optionsPlan != null &&
        !optionsPlan.isApprovedByAgents &&
        finalAction != ResearchSignalAction.WAIT
    ) {
      finalAction = ResearchSignalAction.WAIT
      finalRationale = "Options Safety Gate: ${optionsPlan.cautionNote}"
      finalDetectorSnapshot =
        finalDetectorSnapshot.copy(stage = DetectorStage.NO_TRADE, reason = finalRationale)
    }

    val finalSl = if (finalAction != ResearchSignalAction.WAIT) slTargetPlan?.stopLoss ?: finalDetectorSnapshot.stopLoss else null
    val finalTp = if (finalAction != ResearchSignalAction.WAIT) slTargetPlan?.primaryTarget ?: finalDetectorSnapshot.tp2 else null

    val reconfirmationSteps =
      buildList {
        add("1. Data & TickCVD: ${candles.size} bars ($timeframe) + ${resolved15m.size} HTF bars • TickCov ${det.cvdCoveragePct}% (cvd_z=${format2(det.cvdZ)})")
        add("2. 7-Check Gate: Sweep=${checkTag(cl.sweep)} Break=${checkTag(cl.structureBreak)} Disp=${checkTag(cl.displacement)} FVG=${checkTag(cl.fvg)} CVD=${checkTag(cl.cvd)} 15m=${checkTag(cl.htfBias)} Sess=${checkTag(cl.session)}")
        add("3. Stage Machine: ${finalDetectorSnapshot.stage.label} • Wilder ATR=${format2(det.atrWilder)} • Overlap=${det.obFvgOverlap}")
        if (slTargetPlan != null) {
          add("4. Big-Move Risk: SL ${format2(slTargetPlan.stopLoss)} | TP1(1R→BE) ${format2(slTargetPlan.target1)} | TP2(3R) ${format2(slTargetPlan.target2)}")
        } else if (finalDetectorSnapshot.stage == DetectorStage.ARMED && finalDetectorSnapshot.entryZoneLow != null && finalDetectorSnapshot.entryZoneHigh != null) {
          add("4. Armed OB Zone: [${format2(finalDetectorSnapshot.entryZoneLow)} – ${format2(finalDetectorSnapshot.entryZoneHigh)}] • SL ${format2(finalDetectorSnapshot.stopLoss ?: 0.0)}")
        } else {
          add("4. Daily Discipline: Signals ${det.signalsToday}/${det.maxSignalsPerDay} • Consec SL ${det.consecSl}/${det.maxConsecSl}${if (det.isDailyLocked) " [LOCKED]" else ""}")
        }
        if (optionsPlan != null) {
          add("5. Options Check: ${optionsPlan.contractSymbol} | Δ ${optionsPlan.delta} | ${if (optionsPlan.isApprovedByAgents) "APPROVED" else "GATED"}")
        }
        if (backtestReport.resolvedTrades > 0) {
          add("6. Audit: ${backtestReport.wins}/${backtestReport.resolvedTrades} wins (${backtestReport.historicalWinRatePct}%, PF ${backtestReport.profitFactor})")
        }
      }

    val updatedRationale =
      buildString {
        append(finalRationale)
        if (finalAction != ResearchSignalAction.WAIT && slTargetPlan != null) {
          append(" • [1:${slTargetPlan.riskRewardRatio} R:R]")
        }
        append(
          " | Checks ${cl.passedCount}/7 | TickCVD ${det.cvdCoveragePct}% (Z=${format2(det.cvdZ)}) | " +
            "W-ATR ${format2(det.atrWilder)} | RSI ${snap.rsi14.roundToInt()}"
        )
      }

    val signal =
      ResearchSignal(
        signalId = "SIG_${token}_${timeframe}_${latestCandle.timestampMs}",
        token = token,
        symbol = symbol,
        timeframe = timeframe,
        action = finalAction,
        confidencePct = calibratedConfidence,
        bullishScore = (bullishScore * 100.0).roundToInt() / 100.0,
        bearishScore = (bearishScore * 100.0).roundToInt() / 100.0,
        regime = regime,
        entryPrice = entryPrice,
        stopLoss = finalSl,
        targetPrice = finalTp,
        activeAgentsCount = activeAgentsCount,
        conflictSummary = conflictSummary,
        rationale = updatedRationale,
        candleTimestampMs = latestCandle.timestampMs,
        createdAt = now,
        agentVotes = votes,
        mtfStatus = mtfStatus,
        tf5mAction = tf5mAction,
        tf15mAction = tf15mAction,
        backtestReport = backtestReport,
        technicalSnapshot = snap,
        slTargetPlan = if (finalAction != ResearchSignalAction.WAIT) slTargetPlan else null,
        optionsPlan = optionsPlan,
        mtfMatrix = mtfMatrix,
        assetClass = assetClass,
        reconfirmationSteps = reconfirmationSteps,
        detectorState = finalDetectorSnapshot.copy(confidencePct = calibratedConfidence),
      )

    return OrchestratorOutput(
      agentResults = allResults,
      researchSignal = signal,
    )
  }

  fun evaluateSingleTimeframe(
    token: String,
    symbol: String,
    timeframe: String,
    candles: List<CandlePoint>,
    latestTick: LiveMarketTick? = null,
    previousOpenInterest: Long = 0L,
    exchangeSegment: String = "NSE",
    realTickDeltas: List<Double?>? = null,
    enforceSessionFilter: Boolean = true,
  ): OrchestratorOutput {
    return evaluate(
      token = token,
      symbol = symbol,
      timeframe = timeframe,
      candles = candles,
      latestTick = latestTick,
      previousOpenInterest = previousOpenInterest,
      includeBacktest = false,
      exchangeSegment = exchangeSegment,
      realTickDeltas = realTickDeltas,
      enforceSessionFilter = enforceSessionFilter,
    )
  }

  private fun format2(value: Double): String {
    val rounded = (value * 100.0).roundToInt() / 100.0
    val whole = rounded.toLong()
    val frac = kotlin.math.abs(((rounded - whole) * 100.0).roundToInt()).toString().padStart(2, '0')
    return "$whole.$frac"
  }
}
