package com.aimit.trading

import com.aimit.db.currentTimeMillis
import com.aimit.domain.model.AppSettingsState
import com.aimit.domain.model.OrderStatus
import com.aimit.domain.model.PaperAccountSummary
import com.aimit.domain.model.PositionStatus
import com.aimit.domain.model.TradeSide
import com.aimit.domain.model.VirtualOrderItem
import com.aimit.domain.model.VirtualPositionItem
import com.aimit.network.IstDateTimeUtil
import kotlin.math.abs
import kotlin.math.max

data class RiskCheckInput(
  val settings: AppSettingsState,
  val token: String,
  val side: TradeSide,
  val quantity: Long,
  val referencePrice: Double,
  val stopLoss: Double?,
  val openPositions: List<VirtualPositionItem>,
  val allPositions: List<VirtualPositionItem>,
  val filledOrders: List<VirtualOrderItem>,
  val nowMillis: Long = currentTimeMillis(),
)

data class RiskCheckResult(
  val approved: Boolean,
  val reasons: List<String>,
  val dailyNetPnl: Double,
  val remainingDailyLossBudget: Double,
  val currentDrawdownPct: Double,
  val availableMargin: Double,
  val requiredMargin: Double,
)

class RiskEngine(
  private val intradayMarginRate: Double = 0.20,
) {

  fun computeAccountSummary(
    settings: AppSettingsState,
    allPositions: List<VirtualPositionItem>,
    filledOrders: List<VirtualOrderItem>,
    nowMillis: Long = currentTimeMillis(),
  ): PaperAccountSummary {
    val openPositions = allPositions.filter { it.status == PositionStatus.OPEN }
    val closedPositions = allPositions.filter { it.status == PositionStatus.CLOSED }

    val realizedPnl = allPositions.sumOf { it.realizedPnl }
    val unrealizedPnl = openPositions.sumOf { it.unrealizedPnl }
    val totalBrokerage =
      filledOrders.filter { it.status == OrderStatus.FILLED }.sumOf { it.brokerage }

    val totalPnl = realizedPnl + unrealizedPnl - totalBrokerage
    val totalEquity = settings.virtualCapital + totalPnl
    val blockedMargin =
      openPositions.sumOf { it.averageEntryPrice * it.quantity * intradayMarginRate }
    val availableBalance = (totalEquity - blockedMargin).coerceAtLeast(0.0)

    val drawdownPct =
      if (settings.virtualCapital > 0.0) {
        ((settings.virtualCapital - totalEquity) / settings.virtualCapital * 100.0).coerceAtLeast(0.0)
      } else {
        0.0
      }

    val dailyNetPnl = computeDailyNetPnl(allPositions, filledOrders, nowMillis)
    val dailyLossUsed = max(0.0, -dailyNetPnl)
    val dailyLossRemaining = (settings.dailyLossLimit - dailyLossUsed).coerceAtLeast(0.0)

    return PaperAccountSummary(
      initialCapital = settings.virtualCapital,
      availableBalance = availableBalance,
      blockedMargin = blockedMargin,
      realizedPnl = realizedPnl,
      unrealizedPnl = unrealizedPnl,
      totalBrokeragePaid = totalBrokerage,
      totalPnl = totalPnl,
      totalEquity = totalEquity,
      currentDrawdownPct = drawdownPct,
      dailyLossRemaining = dailyLossRemaining,
      openPositionsCount = openPositions.size,
      closedPositionsCount = closedPositions.size,
    )
  }

  fun evaluate(input: RiskCheckInput): RiskCheckResult {
    val reasons = mutableListOf<String>()

    if (input.quantity <= 0L) {
      reasons.add("Order quantity must be greater than zero.")
    }
    if (input.referencePrice <= 0.0) {
      reasons.add("Live market price must be greater than zero.")
    }

    val summary =
      computeAccountSummary(
        settings = input.settings,
        allPositions = input.allPositions,
        filledOrders = input.filledOrders,
        nowMillis = input.nowMillis,
      )

    val dailyNetPnl =
      computeDailyNetPnl(input.allPositions, input.filledOrders, input.nowMillis)

    // Determine whether this order strictly reduces or closes an existing open position
    val existingOpenForToken =
      input.openPositions.firstOrNull { it.token == input.token && it.status == PositionStatus.OPEN }
    val isPureExitOrReduce =
      existingOpenForToken != null &&
        existingOpenForToken.side != input.side &&
        input.quantity <= existingOpenForToken.quantity

    val newExposureQty =
      if (existingOpenForToken != null && existingOpenForToken.side != input.side) {
        (input.quantity - existingOpenForToken.quantity).coerceAtLeast(0L)
      } else {
        input.quantity
      }
    val requiredMargin = newExposureQty * input.referencePrice * intradayMarginRate

    if (isPureExitOrReduce) {
      return RiskCheckResult(
        approved = reasons.isEmpty(),
        reasons = reasons,
        dailyNetPnl = dailyNetPnl,
        remainingDailyLossBudget = summary.dailyLossRemaining,
        currentDrawdownPct = summary.currentDrawdownPct,
        availableMargin = summary.availableBalance,
        requiredMargin = 0.0,
      )
    }

    // 1. Check Daily Loss Limit (already breached or worst-case SL risk exceeds budget)
    val dailyLossUsed = max(0.0, -dailyNetPnl)
    if (dailyLossUsed >= input.settings.dailyLossLimit) {
      reasons.add(
        "Daily loss limit reached (₹${format2(dailyLossUsed)} / ₹${format2(input.settings.dailyLossLimit)})."
      )
    } else if (input.stopLoss != null && input.stopLoss > 0.0 && newExposureQty > 0L) {
      val riskPerUnit =
        when (input.side) {
          TradeSide.BUY -> (input.referencePrice - input.stopLoss).coerceAtLeast(0.0)
          TradeSide.SELL -> (input.stopLoss - input.referencePrice).coerceAtLeast(0.0)
        }
      val worstCaseTradeRisk = riskPerUnit * newExposureQty
      if (worstCaseTradeRisk > summary.dailyLossRemaining) {
        reasons.add(
          "Stop-loss risk (₹${format2(worstCaseTradeRisk)}) exceeds remaining daily loss budget (₹${format2(summary.dailyLossRemaining)})."
        )
      }
    }

    // 2. Check Max Drawdown %
    if (summary.currentDrawdownPct >= input.settings.maxDrawdownPct) {
      reasons.add(
        "Max drawdown limit breached (${format2(summary.currentDrawdownPct)}% >= ${format2(input.settings.maxDrawdownPct)}%)."
      )
    }

    // 3. Check Virtual Margin Availability
    if (requiredMargin > summary.availableBalance) {
      reasons.add(
        "Insufficient virtual margin: required ₹${format2(requiredMargin)}, available ₹${format2(summary.availableBalance)}."
      )
    }

    return RiskCheckResult(
      approved = reasons.isEmpty(),
      reasons = reasons,
      dailyNetPnl = dailyNetPnl,
      remainingDailyLossBudget = summary.dailyLossRemaining,
      currentDrawdownPct = summary.currentDrawdownPct,
      availableMargin = summary.availableBalance,
      requiredMargin = requiredMargin,
    )
  }

  private fun computeDailyNetPnl(
    allPositions: List<VirtualPositionItem>,
    filledOrders: List<VirtualOrderItem>,
    nowMillis: Long,
  ): Double {
    val startOfDayMs = IstDateTimeUtil.startOfIstDayMs(nowMillis)
    val todayRealized =
      allPositions
        .filter { (it.closedAt ?: it.openedAt) >= startOfDayMs }
        .sumOf { it.realizedPnl }
    val openUnrealized =
      allPositions
        .filter { it.status == PositionStatus.OPEN }
        .sumOf { it.unrealizedPnl }
    val todayBrokerage =
      filledOrders
        .filter { it.status == OrderStatus.FILLED && (it.filledAt ?: it.createdAt) >= startOfDayMs }
        .sumOf { it.brokerage }
    return todayRealized + openUnrealized - todayBrokerage
  }

  private fun format2(value: Double): String {
    val scaled = kotlin.math.round(value * 100.0) / 100.0
    val whole = scaled.toLong()
    val frac = abs(kotlin.math.round((scaled - whole) * 100.0).toLong()).toString().padStart(2, '0')
    return "$whole.$frac"
  }
}
