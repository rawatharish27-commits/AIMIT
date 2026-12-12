package com.aimit.smc

import com.aimit.domain.model.CandlePoint
import com.aimit.domain.model.ResearchSignalAction

enum class MarketAssetClass(val label: String) {
  EQUITY("Equity Stocks"),
  FUTURES("Futures"),
  OPTIONS("Options"),
  DERIVATIVE_FO("Equity F&O"),
  COMMODITY("MCX Commodity"),
  INDEX("Indices");

  companion object {
    fun infer(exchangeSegment: String, instrumentType: String = "", symbol: String = ""): MarketAssetClass {
      val seg = exchangeSegment.trim().uppercase()
      val type = instrumentType.trim().uppercase()
      val sym = symbol.trim().uppercase()
      return when {
        seg == "MCX" || type == "FUTCOM" || type == "OPTFUT" -> COMMODITY
        sym.endsWith("CE") || sym.endsWith("PE") || type.startsWith("OPT") || sym.contains("27MAR24500CE") -> OPTIONS
        type.startsWith("FUT") || sym.endsWith("FUT") -> FUTURES
        seg == "NFO" || seg == "BFO" -> DERIVATIVE_FO
        type == "INDEX" || sym in setOf("NIFTY", "BANKNIFTY", "FINNIFTY", "MIDCPNIFTY", "SENSEX", "INDIAVIX", "NIFTYIT", "NIFTYAUTO") ->
          INDEX
        else -> EQUITY
      }
    }
  }
}

data class OptionChainStrikeRow(
  val strikePrice: Double,
  val strike: Double = strikePrice,
  val isAtm: Boolean = false,
  val callToken: String = "",
  val callSymbol: String = "",
  val callTradingSymbol: String = callSymbol,
  val callLtp: Double = 0.0,
  val callChangePct: Double = 0.0,
  val callOi: Long = 0L,
  val callDelta: Double = 0.0,
  val callIv: Double = 0.0,
  val putToken: String = "",
  val putSymbol: String = "",
  val putTradingSymbol: String = putSymbol,
  val putLtp: Double = 0.0,
  val putChangePct: Double = 0.0,
  val putOi: Long = 0L,
  val putDelta: Double = 0.0,
  val putIv: Double = 0.0,
)

data class OptionChainState(
  val underlyingSymbol: String = "NIFTY",
  val underlyingExchange: String = "NSE",
  val spotPrice: Double = 24500.0,
  val atmStrike: Double = spotPrice,
  val impliedVolPct: Double = 18.0,
  val expiryLabel: String = "Current Expiry",
  val pcr: Double = 1.0,
  val maxPainStrike: Double = 24500.0,
  val strikes: List<OptionChainStrikeRow> = emptyList(),
)

data class SystemCycleState(
  val isRunning: Boolean = false,
  val currentStageName: String = "Standby",
  val stageIndex: Int = 0,
  val totalStages: Int = 6,
  val scannedTotalCount: Int = 0,
  val totalUniverseCount: Int = 560,
  val scannedStocksCount: Int = 0,
  val scannedFuturesCount: Int = 0,
  val scannedOptionsCount: Int = 0,
  val scannedIndicesCount: Int = 0,
  val scannedCommoditiesCount: Int = 0,
  val currentEvaluatingSymbol: String = "",
  val passingStructureCount: Int = 0,
  val passingLiquidityCount: Int = 0,
  val passingSevenAgentCount: Int = 0,
  val verifiedTradesCount: Int = 0,
  val lastCycleCompletedAtMs: Long = 0L,
  val cycleLogs: List<String> = emptyList(),
)

enum class SmcDirection(val label: String) {
  BULLISH("BULLISH"),
  BEARISH("BEARISH"),
  NEUTRAL("NEUTRAL");

  companion object {
    fun fromStorage(raw: String): SmcDirection =
      entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NEUTRAL
  }
}

enum class SmcZoneType(val label: String) {
  BOS("BOS"),
  CHOCH("CHoCH"),
  BULLISH_FVG("Bull FVG"),
  BEARISH_FVG("Bear FVG"),
  BSL("BSL"),
  SSL("SSL"),
  BULLISH_OB("Bull OB"),
  BEARISH_OB("Bear OB"),
  REGIME("Regime"),
  ORDER_FLOW("Order Flow"),
  VWAP_BIAS("VWAP Bias"),
  TRAP_HUNT("SL Hunt / Trap"),
  PIVOT_MA("Pivot & Multi-MA");

  companion object {
    fun fromStorage(raw: String): SmcZoneType =
      entries.firstOrNull {
        it.name.equals(raw, ignoreCase = true) || it.label.equals(raw, ignoreCase = true)
      } ?: BOS
  }
}

enum class ZoneStatus(val label: String) {
  ACTIVE("ACTIVE"),
  MITIGATED("MITIGATED");

  companion object {
    fun fromStorage(raw: String): ZoneStatus =
      if (raw.equals("MITIGATED", ignoreCase = true)) MITIGATED else ACTIVE
  }
}

enum class MarketRegime(val label: String) {
  TRENDING_UP("Trending Up"),
  TRENDING_DOWN("Trending Down"),
  RANGING("Ranging"),
  HIGH_VOLATILITY("High Volatility");

  companion object {
    fun fromStorage(raw: String): MarketRegime =
      entries.firstOrNull {
        it.name.equals(raw, ignoreCase = true) || it.label.equals(raw, ignoreCase = true)
      } ?: RANGING
  }
}

enum class MultiTimeframeStatus(val label: String) {
  CONFIRMED_BULL("5m + 15m BULL CONFIRMED"),
  CONFIRMED_BEAR("5m + 15m BEAR CONFIRMED"),
  CONFLICT("5m vs 15m CONFLICT (WAIT)"),
  SINGLE_TF("SINGLE TF ONLY"),
  INSUFFICIENT("INSUFFICIENT HTF DATA"),
}

data class SlTargetPlan(
  val entryPrice: Double,
  val stopLoss: Double,
  val target1: Double,
  val target2: Double,
  val target3Runner: Double,
  val primaryTarget: Double,
  val riskRewardRatio: Double,
  val setupPatternTag: String,
  val isBigExpansionSetup: Boolean,
  val slAnchorReason: String,
  val tpAnchorReason: String,
)

data class OptionsTradePlan(
  val contractSymbol: String,
  val contractToken: String,
  val exchangeSegment: String,
  val instrumentType: String,
  val optionRight: String, // "CE", "PE", "FUT"
  val strikePrice: Double,
  val expiryLabel: String,
  val spotPrice: Double,
  val estimatedPremium: Double,
  val optionStopLoss: Double,
  val optionTarget1: Double,
  val optionTarget2: Double,
  val impliedVolPct: Double,
  val delta: Double,
  val gamma: Double,
  val thetaPerDay: Double,
  val vega: Double,
  val pcrBias: String,
  val isApprovedByAgents: Boolean,
  val cautionNote: String,
)

data class MtfTimeframeSummary(
  val timeframe: String,
  val candlesCount: Int,
  val bias: ResearchSignalAction,
  val rsi14: Double,
  val trendLabel: String,
)

data class BacktestAccuracyReport(
  val resolvedTrades: Int = 0,
  val wins: Int = 0,
  val losses: Int = 0,
  val historicalWinRatePct: Int = 0,
  val profitFactor: Double = 0.0,
  val avgRiskReward: Double = 2.0,
  val verdictHeadline: String = "UNVERIFIED",
  val honestyNote: String =
    "Awaiting sufficient historical candles for walk-forward strategy validation.",
)

data class AgentResultItem(
  val resultId: String,
  val agentName: String,
  val token: String,
  val timeframe: String,
  val zoneType: SmcZoneType,
  val direction: SmcDirection,
  val priceLevel: Double,
  val zoneHigh: Double,
  val zoneLow: Double,
  val confidence: Double,
  val status: ZoneStatus,
  val candleTimestampMs: Long,
  val summary: String,
  val createdAt: Long,
)

data class AgentVoteSummary(
  val agentName: String,
  val direction: SmcDirection,
  val confidence: Double,
  val weight: Double,
  val summary: String,
  val processDetail: String = "",
  val metricsAnalyzed: List<String> = emptyList(),
)

enum class DetectorStage(val label: String) {
  IDLE("IDLE"),
  WATCH("WATCH • SWEEP"),
  ARMED("ARMED • OB RETEST"),
  ENTRY("ENTRY ACTIVE"),
  TAKE_PROFIT_WARNING("TP1 HIT • BE SL"),
  TRADE_CLOSED("TRADE CLOSED"),
  NO_TRADE("NO TRADE"),
}

data class StrategyChecklist(
  val sweep: Boolean = false,
  val structureBreak: Boolean = false,
  val displacement: Boolean = false,
  val fvg: Boolean = false,
  val cvd: Boolean = false,
  val htfBias: Boolean = false,
  val session: Boolean = false,
) {
  val passedCount: Int
    get() = listOf(sweep, structureBreak, displacement, fvg, cvd, htfBias, session).count { it }

  val allPassed: Boolean
    get() = passedCount == 7
}

data class DetectorClosedTrade(
  val timestampMs: Long,
  val entryTimestampMs: Long,
  val direction: ResearchSignalAction,
  val entryPrice: Double,
  val exitPrice: Double,
  val result: String,
  val rMultiple: Double,
)

data class DetectorStateSnapshot(
  val stage: DetectorStage = DetectorStage.IDLE,
  val direction: ResearchSignalAction? = null,
  val entryZoneLow: Double? = null,
  val entryZoneHigh: Double? = null,
  val stopLoss: Double? = null,
  val tp1: Double? = null,
  val tp2: Double? = null,
  val tp1Hit: Boolean = false,
  val riskReward: Double = 3.0,
  val confidencePct: Int = 0,
  val checklist: StrategyChecklist = StrategyChecklist(),
  val cvdZ: Double = 0.0,
  val cvdCoveragePct: Int = 0,
  val obFvgOverlap: Boolean = false,
  val signalsToday: Int = 0,
  val consecSl: Int = 0,
  val maxSignalsPerDay: Int = 2,
  val maxConsecSl: Int = 2,
  val isDailyLocked: Boolean = false,
  val htfBiasValue: Int = 0,
  val atrWilder: Double = 0.0,
  val freshObCount: Int = 0,
  val reason: String = "",
  val recentTrades: List<DetectorClosedTrade> = emptyList(),
)

data class ResearchSignal(
  val signalId: String,
  val token: String,
  val symbol: String,
  val timeframe: String,
  val action: ResearchSignalAction,
  val confidencePct: Int,
  val bullishScore: Double,
  val bearishScore: Double,
  val regime: MarketRegime,
  val entryPrice: Double,
  val stopLoss: Double?,
  val targetPrice: Double?,
  val activeAgentsCount: Int,
  val conflictSummary: String,
  val rationale: String,
  val candleTimestampMs: Long,
  val createdAt: Long,
  val agentVotes: List<AgentVoteSummary> = emptyList(),
  val mtfStatus: MultiTimeframeStatus = MultiTimeframeStatus.SINGLE_TF,
  val tf5mAction: ResearchSignalAction = ResearchSignalAction.WAIT,
  val tf15mAction: ResearchSignalAction = ResearchSignalAction.WAIT,
  val backtestReport: BacktestAccuracyReport = BacktestAccuracyReport(),
  val technicalSnapshot: TechnicalSnapshot? = null,
  val slTargetPlan: SlTargetPlan? = null,
  val optionsPlan: OptionsTradePlan? = null,
  val mtfMatrix: List<MtfTimeframeSummary> = emptyList(),
  val assetClass: MarketAssetClass = MarketAssetClass.EQUITY,
  val reconfirmationSteps: List<String> = emptyList(),
  val detectorState: DetectorStateSnapshot? = null,
)

interface SmcAgent {
  val name: String

  fun analyze(
    token: String,
    timeframe: String,
    candles: List<CandlePoint>,
  ): List<AgentResultItem>
}
