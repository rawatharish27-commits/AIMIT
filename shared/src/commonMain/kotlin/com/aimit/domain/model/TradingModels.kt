package com.aimit.domain.model

enum class TradingMode(val label: String) {
  PAPER("Paper"),
  LIVE("Live");

  companion object {
    fun fromStorage(raw: String): TradingMode =
      if (raw.equals("Live", ignoreCase = true)) LIVE else PAPER
  }
}

enum class FeedStatus(val label: String) {
  OFFLINE("Offline"),
  LIVE("Live");

  companion object {
    fun fromStorage(raw: String): FeedStatus =
      if (raw.equals("Live", ignoreCase = true)) LIVE else OFFLINE
  }
}

enum class ResearchSignalAction(val label: String) {
  BUY("BUY"),
  SELL("SELL"),
  WAIT("WAIT"),
}

enum class TerminalTab(val label: String) {
  DASHBOARD("Terminal"),
  PAPER_TRADING("Paper Trade"),
}

enum class TradeSide(val label: String) {
  BUY("BUY"),
  SELL("SELL");

  fun opposite(): TradeSide = if (this == BUY) SELL else BUY

  companion object {
    fun fromStorage(raw: String): TradeSide =
      if (raw.equals("SELL", ignoreCase = true)) SELL else BUY
  }
}

enum class OrderStatus(val label: String) {
  FILLED("FILLED"),
  REJECTED("REJECTED"),
  PENDING("PENDING");

  companion object {
    fun fromStorage(raw: String): OrderStatus =
      entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PENDING
  }
}

enum class PositionStatus(val label: String) {
  OPEN("OPEN"),
  CLOSED("CLOSED");

  companion object {
    fun fromStorage(raw: String): PositionStatus =
      if (raw.equals("CLOSED", ignoreCase = true)) CLOSED else OPEN
  }
}

data class VirtualOrderItem(
  val orderId: String,
  val token: String,
  val symbol: String,
  val exchangeSegment: String,
  val side: TradeSide,
  val orderType: String,
  val quantity: Long,
  val requestedPrice: Double,
  val filledPrice: Double,
  val slippage: Double,
  val brokerage: Double,
  val status: OrderStatus,
  val signalSource: String,
  val createdAt: Long,
  val filledAt: Long?,
)

data class VirtualPositionItem(
  val positionId: String,
  val token: String,
  val symbol: String,
  val exchangeSegment: String,
  val side: TradeSide,
  val quantity: Long,
  val averageEntryPrice: Double,
  val lastTradedPrice: Double,
  val realizedPnl: Double,
  val unrealizedPnl: Double,
  val stopLoss: Double?,
  val targetPrice: Double?,
  val status: PositionStatus,
  val openedAt: Long,
  val closedAt: Long?,
)

data class PaperAccountSummary(
  val initialCapital: Double = 1_000_000.0,
  val availableBalance: Double = 1_000_000.0,
  val blockedMargin: Double = 0.0,
  val realizedPnl: Double = 0.0,
  val unrealizedPnl: Double = 0.0,
  val totalBrokeragePaid: Double = 0.0,
  val totalPnl: Double = 0.0,
  val totalEquity: Double = 1_000_000.0,
  val currentDrawdownPct: Double = 0.0,
  val dailyLossRemaining: Double = 25_000.0,
  val openPositionsCount: Int = 0,
  val closedPositionsCount: Int = 0,
)

data class PaperTradeTicketState(
  val quantityText: String = "25",
  val stopLossText: String = "",
  val targetPriceText: String = "",
  val signalSource: String = "MANUAL",
  val lastExecutionMessage: String? = null,
  val lastRejectionReason: String? = null,
  val isExecuting: Boolean = false,
)
