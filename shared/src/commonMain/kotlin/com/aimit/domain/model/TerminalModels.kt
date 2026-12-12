package com.aimit.domain.model

import com.aimit.network.MarketDepthLevel
import com.aimit.network.RateLimiterSnapshot
import com.aimit.network.SmartApiGttRuleItem
import com.aimit.network.SmartApiHoldingItem
import com.aimit.network.SmartApiOrderBookItem
import com.aimit.network.SmartApiPositionItem
import com.aimit.network.SmartApiProfileData
import com.aimit.network.SmartApiRmsData
import com.aimit.network.SmartApiTotalHoldingSummary
import com.aimit.network.SmartApiTradeBookItem

enum class TerminalModule(
  val id: String,
  val title: String,
  val subtitle: String,
) {
  MARKET_STRUCTURE(
    id = "market_structure",
    title = "Market Structure",
    subtitle = "BOS • CHoCH",
  ),
  LIQUIDITY(
    id = "liquidity",
    title = "Liquidity",
    subtitle = "BSL • SSL Pools",
  ),
  FVG(
    id = "fvg",
    title = "FVG",
    subtitle = "Imbalance Zones",
  ),
  ORDER_FLOW(
    id = "order_flow",
    title = "Order Flow",
    subtitle = "Delta • Footprint",
  ),
  AI_RESEARCH(
    id = "ai_research",
    title = "AI Research",
    subtitle = "7-Agent Engine",
  ),
  TRADE_JOURNAL(
    id = "trade_journal",
    title = "Trade Journal",
    subtitle = "Orders & Positions",
  ),
}

data class CandlePoint(
  val timestampMs: Long,
  val open: Double,
  val high: Double,
  val low: Double,
  val close: Double,
  val volume: Long,
)

data class InstrumentItem(
  val token: String,
  val symbol: String,
  val name: String,
  val expiry: String,
  val strike: Double,
  val lotSize: Long,
  val instrumentType: String,
  val exchangeSegment: String,
  val tickSize: Double,
)

data class AppSettingsState(
  val tradingMode: TradingMode = TradingMode.PAPER,
  val feedStatus: FeedStatus = FeedStatus.OFFLINE,
  val selectedSymbol: String = "NIFTY",
  val selectedToken: String = "99926000",
  val selectedExchange: String = "NSE",
  val timeframe: String = "5m",
  val virtualCapital: Double = 1_000_000.0,
  val dailyLossLimit: Double = 25_000.0,
  val maxDrawdownPct: Double = 5.0,
  val apiKey: String = "",
  val clientCode: String = "",
  val pin: String = "",
  val totpSecret: String = "",
  val hasJwtSession: Boolean = false,
  val jwtTokenPreview: String = "",
  val hasRefreshToken: Boolean = false,
  val hasFeedToken: Boolean = false,
  val lastSyncStatus: String = "Not Synced",
  val lastSyncAt: Long = 0L,
  val updatedAt: Long = 0L,
) {
  val hasApiCredentials: Boolean
    get() =
      apiKey.isNotBlank() &&
        clientCode.isNotBlank() &&
        pin.isNotBlank() &&
        totpSecret.isNotBlank()
}

data class TickTapeEntry(
  val sequenceNumber: Long,
  val timestampMs: Long,
  val ltp: Double,
  val ltq: Long,
  val openInterest: Long,
)

data class LiveQuoteState(
  val token: String,
  val ltp: Double,
  val change: Double,
  val changePct: Double,
  val dayOpen: Double,
  val dayHigh: Double,
  val dayLow: Double,
  val prevClose: Double,
  val volumeForDay: Long,
  val lastTickTimestampMs: Long,
  val sequenceNumber: Long = 0L,
  val subscriptionMode: Int = 2,
  val lastTradedQty: Long = 0L,
  val averageTradedPrice: Double = 0.0,
  val totalBuyQty: Double = 0.0,
  val totalSellQty: Double = 0.0,
  val openInterest: Long = 0L,
  val upperCircuit: Double = 0.0,
  val lowerCircuit: Double = 0.0,
  val week52High: Double = 0.0,
  val week52Low: Double = 0.0,
  val bestFiveBuy: List<MarketDepthLevel> = emptyList(),
  val bestFiveSell: List<MarketDepthLevel> = emptyList(),
)

data class DatabaseMetrics(
  val instrumentsCount: Long = 0L,
  val candlesCount: Long = 0L,
  val ordersCount: Long = 0L,
  val openPositionsCount: Long = 0L,
  val agentResultsCount: Long = 0L,
  val researchSignalsCount: Long = 0L,
  val totalAllCandlesCount: Long = 0L,
  val selectedSymbolLabel: String = "",
)

data class ResearchResultState(
  val action: ResearchSignalAction = ResearchSignalAction.WAIT,
  val confidencePct: Int = 0,
  val headline: String = "WAIT",
  val summary: String =
    "Market feed is Offline. Connect Angel One SmartAPI to fetch real historical candles.",
  val regimeLabel: String = "Ranging",
  val entryPrice: Double? = null,
  val stopLoss: Double? = null,
  val targetPrice: Double? = null,
  val bullishScore: Double = 0.0,
  val bearishScore: Double = 0.0,
  val activeAgentsCount: Int = 0,
  val conflictSummary: String = "",
  val detectorState: com.aimit.smc.DetectorStateSnapshot? = null,
)

data class SyncSummary(
  val instrumentsSaved: Long,
  val candlesSaved: Int,
)

data class ConnectivityDiagnostics(
  val isSessionVerified: Boolean = false,
  val profile: SmartApiProfileData? = null,
  val lastCheckMessage: String = "Not tested yet. Connect Angel One credentials or run Diagnostics.",
  val lastVerifiedAtMs: Long = 0L,
  val lastRestLatencyMs: Long? = null,
  val lastHeartbeatAckMs: Long = 0L,
  val totalTicksReceived: Long = 0L,
)

data class SmartApiPortfolioState(
  val isLoading: Boolean = false,
  val rms: SmartApiRmsData? = null,
  val holdings: List<SmartApiHoldingItem> = emptyList(),
  val totalHoldingSummary: SmartApiTotalHoldingSummary? = null,
  val positions: List<SmartApiPositionItem> = emptyList(),
  val lastRefreshedAtMs: Long = 0L,
  val statusMessage: String? = null,
)

data class LiveOrderWindowState(
  val isSubmitting: Boolean = false,
  val isLoadingBooks: Boolean = false,
  val estimatedMargin: Double? = null,
  val estimatedCharges: Double? = null,
  val orderBook: List<SmartApiOrderBookItem> = emptyList(),
  val tradeBook: List<SmartApiTradeBookItem> = emptyList(),
  val gttRules: List<SmartApiGttRuleItem> = emptyList(),
  val lastOrderMessage: String? = null,
  val lastOrderError: String? = null,
)

data class WatchlistItem(
  val token: String,
  val symbol: String,
  val name: String,
  val exchangeSegment: String,
  val category: WatchlistCategory,
  val isPinned: Boolean,
  val lotSize: Long,
  val tickSize: Double,
  val lastPrice: Double,
  val changePct: Double,
  val openInterest: Long,
  val updatedAt: Long,
)

data class MarqueeIndexQuote(
  val token: String,
  val symbol: String,
  val exchangeSegment: String,
  val ltp: Double,
  val change: Double,
  val changePct: Double,
  val isCommodity: Boolean = false,
)

data class ScreenerTradeSetup(
  val rank: Int,
  val token: String,
  val symbol: String,
  val exchangeSegment: String,
  val category: WatchlistCategory,
  val action: ResearchSignalAction,
  val entryPrice: Double,
  val stopLoss: Double,
  val targetPrice: Double,
  val target2: Double = targetPrice,
  val target3Runner: Double = targetPrice,
  val riskRewardRatio: Double,
  val confidencePct: Int,
  val backtestWinRatePct: Int,
  val mtfStatus: com.aimit.smc.MultiTimeframeStatus,
  val regimeLabel: String,
  val alignedAgentsCount: Int,
  val rationale: String,
  val indicatorsSummary: String,
  val updatedAtMs: Long,
  val setupPatternTag: String = "",
  val timeframeUsed: String = "5m",
  val isAgentReconfirmed: Boolean = true,
  val reconfirmationSteps: List<String> = emptyList(),
  val optionSuggestion: String = "",
  val optionContractSymbol: String = "",
  val optionContractToken: String = "",
  val optionExchangeSegment: String = "",
  val optionEstimatedPremium: Double = 0.0,
  val optionStopLoss: Double? = null,
  val optionTarget: Double? = null,
)

data class PriceAlertItem(
  val alertId: String,
  val token: String,
  val symbol: String,
  val exchangeSegment: String,
  val conditionType: AlertConditionType,
  val targetPrice: Double,
  val isActive: Boolean,
  val isTriggered: Boolean,
  val triggeredMessage: String,
  val createdAt: Long,
  val triggeredAt: Long?,
)

data class PendingOrderDraft(
  val draftId: Long,
  val token: String,
  val symbol: String,
  val exchangeSegment: String,
  val side: TradeSide,
  val suggestedQty: Int,
  val entryPrice: Double,
  val stopLoss: Double?,
  val targetPrice: Double?,
  val preferredProduct: SmartApiProductType = SmartApiProductType.INTRADAY,
  val preferredVariety: SmartApiOrderVariety = SmartApiOrderVariety.NORMAL,
  val sourceLabel: String = "AI Strategy",
)

data class InstrumentQuoteRecord(
  val token: String,
  val exchangeSegment: String,
  val ltp: Double,
  val netChange: Double,
  val changePct: Double,
  val openInterest: Long,
  val volume: Long,
  val dayOpen: Double,
  val dayHigh: Double,
  val dayLow: Double,
  val prevClose: Double,
  val updatedAt: Long,
)

data class UniverseCoverageCounts(
  val nifty500StocksCount: Long = 0L,
  val futuresCount: Long = 0L,
  val optionsCount: Long = 0L,
  val indicesCount: Long = 0L,
  val commoditiesCount: Long = 0L,
  val liveQuotesCount: Long = 0L,
  val totalMasterCount: Long = 0L,
)

enum class InstrumentPickerCategory(val label: String) {
  ALL("All"),
  STOCKS_500("Stocks (500)"),
  INDICES("Indices"),
  FUTURES("Futures"),
  OPTIONS("Options"),
  MCX("MCX"),
}

data class DashboardUiState(
  val currentTab: TerminalTab = TerminalTab.DASHBOARD,
  val isLoading: Boolean = true,
  val isDatabaseReady: Boolean = false,
  val isSyncing: Boolean = false,
  val isWebSocketConnecting: Boolean = false,
  val isBackgroundServiceEnabled: Boolean = true,
  val syncProgressMessage: String? = null,
  val settings: AppSettingsState = AppSettingsState(),
  val metrics: DatabaseMetrics = DatabaseMetrics(),
  val universeCounts: UniverseCoverageCounts = UniverseCoverageCounts(),
  val candles: List<CandlePoint> = emptyList(),
  val liveQuote: LiveQuoteState? = null,
  val recentTicks: List<TickTapeEntry> = emptyList(),
  val marqueeQuotes: List<MarqueeIndexQuote> = emptyList(),
  val watchlistItems: List<WatchlistItem> = emptyList(),
  val watchlistCategory: WatchlistCategory = WatchlistCategory.ALL,
  val watchlistQuery: String = "",
  val screenerSetups: List<ScreenerTradeSetup> = emptyList(),
  val screenerFilter: ScreenerFilter = ScreenerFilter.ALL,
  val isScanningScreener: Boolean = false,
  val lastScreenerRunMessage: String? = null,
  val alerts: List<PriceAlertItem> = emptyList(),
  val latestTriggeredAlertBanner: PriceAlertItem? = null,
  val pendingOrderDraft: PendingOrderDraft? = null,
  val rateLimiter: RateLimiterSnapshot = RateLimiterSnapshot(),
  val connectivity: ConnectivityDiagnostics = ConnectivityDiagnostics(),
  val portfolio: SmartApiPortfolioState = SmartApiPortfolioState(),
  val liveOrderWindow: LiveOrderWindowState = LiveOrderWindowState(),
  val smcZones: List<com.aimit.smc.AgentResultItem> = emptyList(),
  val latestSignal: com.aimit.smc.ResearchSignal? = null,
  val dismissedAiPromptSignalId: String? = null,
  val virtualOrders: List<VirtualOrderItem> = emptyList(),
  val allPositions: List<VirtualPositionItem> = emptyList(),
  val paperSummary: PaperAccountSummary = PaperAccountSummary(),
  val paperTradeTicket: PaperTradeTicketState = PaperTradeTicketState(),
  val searchResults: List<InstrumentItem> = emptyList(),
  val instrumentQuery: String = "",
  val instrumentPickerCategory: InstrumentPickerCategory = InstrumentPickerCategory.ALL,
  val researchResult: ResearchResultState = ResearchResultState(),
  val activeModuleDetail: TerminalModule? = null,
  val showModeSwitchDialog: Boolean = false,
  val showCredentialsDialog: Boolean = false,
  val showInstrumentPickerDialog: Boolean = false,
  val showDhcpAssistantDialog: Boolean = false,
  val autoPaperFailoverOnIpMismatch: Boolean = true,
  val systemCycle: com.aimit.smc.SystemCycleState = com.aimit.smc.SystemCycleState(),
  val selectedOptionChainRoot: String = "NIFTY",
  val optionChain: com.aimit.smc.OptionChainState = com.aimit.smc.OptionChainState(),
  val showOptionChainModal: Boolean = false,
  val lastDetectedPublicIp: String? = null,
  val errorMessage: String? = null,
)
