package com.aimit.domain.model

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
)

data class DatabaseMetrics(
  val instrumentsCount: Long = 0L,
  val candlesCount: Long = 0L,
  val ordersCount: Long = 0L,
  val openPositionsCount: Long = 0L,
  val agentResultsCount: Long = 0L,
  val researchSignalsCount: Long = 0L,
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
)

data class SyncSummary(
  val instrumentsSaved: Long,
  val candlesSaved: Int,
)

data class DashboardUiState(
  val currentTab: TerminalTab = TerminalTab.DASHBOARD,
  val isLoading: Boolean = true,
  val isDatabaseReady: Boolean = false,
  val isSyncing: Boolean = false,
  val isWebSocketConnecting: Boolean = false,
  val syncProgressMessage: String? = null,
  val settings: AppSettingsState = AppSettingsState(),
  val metrics: DatabaseMetrics = DatabaseMetrics(),
  val candles: List<CandlePoint> = emptyList(),
  val liveQuote: LiveQuoteState? = null,
  val smcZones: List<com.aimit.smc.AgentResultItem> = emptyList(),
  val latestSignal: com.aimit.smc.ResearchSignal? = null,
  val dismissedAiPromptSignalId: String? = null,
  val virtualOrders: List<VirtualOrderItem> = emptyList(),
  val allPositions: List<VirtualPositionItem> = emptyList(),
  val paperSummary: PaperAccountSummary = PaperAccountSummary(),
  val paperTradeTicket: PaperTradeTicketState = PaperTradeTicketState(),
  val searchResults: List<InstrumentItem> = emptyList(),
  val instrumentQuery: String = "",
  val researchResult: ResearchResultState = ResearchResultState(),
  val activeModuleDetail: TerminalModule? = null,
  val showModeSwitchDialog: Boolean = false,
  val showCredentialsDialog: Boolean = false,
  val showInstrumentPickerDialog: Boolean = false,
  val errorMessage: String? = null,
)
