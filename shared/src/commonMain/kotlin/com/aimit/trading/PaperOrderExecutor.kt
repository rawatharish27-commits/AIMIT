package com.aimit.trading

import com.aimit.db.AimitDatabase
import com.aimit.db.Virtual_orders
import com.aimit.db.Virtual_positions
import com.aimit.db.currentTimeMillis
import com.aimit.domain.model.AppSettingsState
import com.aimit.domain.model.OrderStatus
import com.aimit.domain.model.PositionStatus
import com.aimit.domain.model.TradeSide
import com.aimit.domain.model.VirtualOrderItem
import com.aimit.domain.model.VirtualPositionItem
import com.aimit.network.LiveMarketTick
import kotlin.math.min

sealed class PaperOrderOutcome {
  data class Filled(
    val order: VirtualOrderItem,
    val fillResult: SimulatedFillResult,
    val position: VirtualPositionItem,
    val riskCheck: RiskCheckResult,
  ) : PaperOrderOutcome()

  data class Rejected(
    val order: VirtualOrderItem,
    val riskCheck: RiskCheckResult,
    val reason: String,
  ) : PaperOrderOutcome()
}

class PaperOrderExecutor(
  private val database: AimitDatabase,
  private val riskEngine: RiskEngine = RiskEngine(),
  private val fillEngine: SimulatedFillEngine = SimulatedFillEngine(),
) {

  fun executeMarketOrder(
    settings: AppSettingsState,
    token: String,
    symbol: String,
    exchangeSegment: String,
    side: TradeSide,
    quantity: Long,
    liveQuotePrice: Double,
    latestTick: LiveMarketTick? = null,
    tickSize: Double = 0.05,
    stopLoss: Double? = null,
    targetPrice: Double? = null,
    signalSource: String = "MANUAL",
  ): PaperOrderOutcome {
    val now = currentTimeMillis()
    val allPositions = database.virtualPositionsQueries.getAllPositions().executeAsList().map { it.toDomain() }
    val openPositions = allPositions.filter { it.status == PositionStatus.OPEN }
    val allOrders = database.virtualOrdersQueries.getAllOrders().executeAsList().map { it.toDomain() }

    val riskResult =
      riskEngine.evaluate(
        RiskCheckInput(
          settings = settings,
          token = token,
          side = side,
          quantity = quantity,
          referencePrice = liveQuotePrice,
          stopLoss = stopLoss,
          openPositions = openPositions,
          allPositions = allPositions,
          filledOrders = allOrders,
          nowMillis = now,
        )
      )

    val orderId = "ORD_${token}_${now}_${allOrders.size + 1}"

    if (!riskResult.approved) {
      val reason = riskResult.reasons.joinToString(" ")
      val rejectedOrder =
        VirtualOrderItem(
          orderId = orderId,
          token = token,
          symbol = symbol,
          exchangeSegment = exchangeSegment,
          side = side,
          orderType = "MARKET",
          quantity = quantity,
          requestedPrice = liveQuotePrice,
          filledPrice = 0.0,
          slippage = 0.0,
          brokerage = 0.0,
          status = OrderStatus.REJECTED,
          signalSource = signalSource,
          createdAt = now,
          filledAt = null,
        )
      database.virtualOrdersQueries.insertOrder(
        order_id = rejectedOrder.orderId,
        token = rejectedOrder.token,
        symbol = rejectedOrder.symbol,
        exch_seg = rejectedOrder.exchangeSegment,
        side = rejectedOrder.side.name,
        order_type = rejectedOrder.orderType,
        quantity = rejectedOrder.quantity,
        requested_price = rejectedOrder.requestedPrice,
        filled_price = rejectedOrder.filledPrice,
        slippage = rejectedOrder.slippage,
        brokerage = rejectedOrder.brokerage,
        status = rejectedOrder.status.name,
        signal_source = rejectedOrder.signalSource,
        created_at = rejectedOrder.createdAt,
        filled_at = rejectedOrder.filledAt,
      )
      return PaperOrderOutcome.Rejected(
        order = rejectedOrder,
        riskCheck = riskResult,
        reason = reason,
      )
    }

    val fillResult =
      fillEngine.simulateMarketFill(
        side = side,
        quantity = quantity,
        liveWebSocketPrice = liveQuotePrice,
        tickSize = tickSize,
        totalBuyDepthQty = latestTick?.totalBuyQty ?: 0.0,
        totalSellDepthQty = latestTick?.totalSellQty ?: 0.0,
      )

    val filledOrder =
      VirtualOrderItem(
        orderId = orderId,
        token = token,
        symbol = symbol,
        exchangeSegment = exchangeSegment,
        side = side,
        orderType = "MARKET",
        quantity = quantity,
        requestedPrice = fillResult.requestedPrice,
        filledPrice = fillResult.filledPrice,
        slippage = fillResult.totalSlippageCost,
        brokerage = fillResult.brokerageTotal,
        status = OrderStatus.FILLED,
        signalSource = signalSource,
        createdAt = now,
        filledAt = now,
      )

    val resultingPosition =
      database.transactionWithResult {
        database.virtualOrdersQueries.insertOrder(
          order_id = filledOrder.orderId,
          token = filledOrder.token,
          symbol = filledOrder.symbol,
          exch_seg = filledOrder.exchangeSegment,
          side = filledOrder.side.name,
          order_type = filledOrder.orderType,
          quantity = filledOrder.quantity,
          requested_price = filledOrder.requestedPrice,
          filled_price = filledOrder.filledPrice,
          slippage = filledOrder.slippage,
          brokerage = filledOrder.brokerage,
          status = filledOrder.status.name,
          signal_source = filledOrder.signalSource,
          created_at = filledOrder.createdAt,
          filled_at = filledOrder.filledAt,
        )

        val existingOpen =
          openPositions.firstOrNull { it.token == token && it.exchangeSegment == exchangeSegment }
            ?: openPositions.firstOrNull { it.token == token }

        when {
          existingOpen == null -> {
            val newPos =
              VirtualPositionItem(
                positionId = "POS_${token}_${now}_${allPositions.size + 1}",
                token = token,
                symbol = symbol,
                exchangeSegment = exchangeSegment,
                side = side,
                quantity = quantity,
                averageEntryPrice = fillResult.filledPrice,
                lastTradedPrice = liveQuotePrice,
                realizedPnl = 0.0,
                unrealizedPnl = computeUnrealized(side, fillResult.filledPrice, liveQuotePrice, quantity),
                stopLoss = stopLoss,
                targetPrice = targetPrice,
                status = PositionStatus.OPEN,
                openedAt = now,
                closedAt = null,
              )
            upsertPositionRow(newPos)
            newPos
          }
          existingOpen.side == side -> {
            val newQty = existingOpen.quantity + quantity
            val weightedAvg =
              ((existingOpen.averageEntryPrice * existingOpen.quantity) +
                (fillResult.filledPrice * quantity)) / newQty.toDouble()
            val updated =
              existingOpen.copy(
                quantity = newQty,
                averageEntryPrice = weightedAvg,
                lastTradedPrice = liveQuotePrice,
                unrealizedPnl = computeUnrealized(side, weightedAvg, liveQuotePrice, newQty),
                stopLoss = stopLoss ?: existingOpen.stopLoss,
                targetPrice = targetPrice ?: existingOpen.targetPrice,
              )
            upsertPositionRow(updated)
            updated
          }
          else -> {
            // Opposite side reduces, closes, or flips the existing open position
            val closedQty = min(existingOpen.quantity, quantity)
            val realizedDelta =
              computeUnrealized(
                side = existingOpen.side,
                avgEntry = existingOpen.averageEntryPrice,
                ltp = fillResult.filledPrice,
                qty = closedQty,
              )
            val totalRealized = existingOpen.realizedPnl + realizedDelta

            when {
              quantity < existingOpen.quantity -> {
                val remainingQty = existingOpen.quantity - quantity
                val reduced =
                  existingOpen.copy(
                    quantity = remainingQty,
                    lastTradedPrice = liveQuotePrice,
                    realizedPnl = totalRealized,
                    unrealizedPnl =
                      computeUnrealized(
                        existingOpen.side,
                        existingOpen.averageEntryPrice,
                        liveQuotePrice,
                        remainingQty,
                      ),
                  )
                upsertPositionRow(reduced)
                reduced
              }
              quantity == existingOpen.quantity -> {
                val closed =
                  existingOpen.copy(
                    lastTradedPrice = fillResult.filledPrice,
                    realizedPnl = totalRealized,
                    unrealizedPnl = 0.0,
                    status = PositionStatus.CLOSED,
                    closedAt = now,
                  )
                upsertPositionRow(closed)
                closed
              }
              else -> {
                // Close old position & open flipped remainder
                val closed =
                  existingOpen.copy(
                    lastTradedPrice = fillResult.filledPrice,
                    realizedPnl = totalRealized,
                    unrealizedPnl = 0.0,
                    status = PositionStatus.CLOSED,
                    closedAt = now,
                  )
                upsertPositionRow(closed)

                val flippedQty = quantity - existingOpen.quantity
                val flipped =
                  VirtualPositionItem(
                    positionId = "POS_${token}_${now}_${allPositions.size + 2}",
                    token = token,
                    symbol = symbol,
                    exchangeSegment = exchangeSegment,
                    side = side,
                    quantity = flippedQty,
                    averageEntryPrice = fillResult.filledPrice,
                    lastTradedPrice = liveQuotePrice,
                    realizedPnl = 0.0,
                    unrealizedPnl =
                      computeUnrealized(side, fillResult.filledPrice, liveQuotePrice, flippedQty),
                    stopLoss = stopLoss,
                    targetPrice = targetPrice,
                    status = PositionStatus.OPEN,
                    openedAt = now,
                    closedAt = null,
                  )
                upsertPositionRow(flipped)
                flipped
              }
            }
          }
        }
      }

    return PaperOrderOutcome.Filled(
      order = filledOrder,
      fillResult = fillResult,
      position = resultingPosition,
      riskCheck = riskResult,
    )
  }

  fun closePositionAtLivePrice(
    settings: AppSettingsState,
    position: VirtualPositionItem,
    liveQuotePrice: Double,
    latestTick: LiveMarketTick? = null,
    tickSize: Double = 0.05,
  ): PaperOrderOutcome {
    return executeMarketOrder(
      settings = settings,
      token = position.token,
      symbol = position.symbol,
      exchangeSegment = position.exchangeSegment,
      side = position.side.opposite(),
      quantity = position.quantity,
      liveQuotePrice = liveQuotePrice,
      latestTick = latestTick,
      tickSize = tickSize,
      stopLoss = null,
      targetPrice = null,
      signalSource = "POSITION_EXIT",
    )
  }

  private fun upsertPositionRow(pos: VirtualPositionItem) {
    database.virtualPositionsQueries.upsertPosition(
      position_id = pos.positionId,
      token = pos.token,
      symbol = pos.symbol,
      exch_seg = pos.exchangeSegment,
      side = pos.side.name,
      quantity = pos.quantity,
      average_entry_price = pos.averageEntryPrice,
      last_traded_price = pos.lastTradedPrice,
      realized_pnl = pos.realizedPnl,
      unrealized_pnl = pos.unrealizedPnl,
      stop_loss = pos.stopLoss,
      target_price = pos.targetPrice,
      status = pos.status.name,
      opened_at = pos.openedAt,
      closed_at = pos.closedAt,
    )
  }

  companion object {
    fun computeUnrealized(
      side: TradeSide,
      avgEntry: Double,
      ltp: Double,
      qty: Long,
    ): Double {
      val diff = if (side == TradeSide.BUY) (ltp - avgEntry) else (avgEntry - ltp)
      return kotlin.math.round(diff * qty * 100.0) / 100.0
    }

    fun Virtual_orders.toDomain(): VirtualOrderItem =
      VirtualOrderItem(
        orderId = order_id,
        token = token,
        symbol = symbol,
        exchangeSegment = exch_seg,
        side = TradeSide.fromStorage(side),
        orderType = order_type,
        quantity = quantity,
        requestedPrice = requested_price,
        filledPrice = filled_price,
        slippage = slippage,
        brokerage = brokerage,
        status = OrderStatus.fromStorage(status),
        signalSource = signal_source,
        createdAt = created_at,
        filledAt = filled_at,
      )

    fun Virtual_positions.toDomain(): VirtualPositionItem =
      VirtualPositionItem(
        positionId = position_id,
        token = token,
        symbol = symbol,
        exchangeSegment = exch_seg,
        side = TradeSide.fromStorage(side),
        quantity = quantity,
        averageEntryPrice = average_entry_price,
        lastTradedPrice = last_traded_price,
        realizedPnl = realized_pnl,
        unrealizedPnl = unrealized_pnl,
        stopLoss = stop_loss,
        targetPrice = target_price,
        status = PositionStatus.fromStorage(status),
        openedAt = opened_at,
        closedAt = closed_at,
      )
  }
}
