package com.aimit.trading

import com.aimit.domain.model.TradeSide
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

data class SimulatedFillResult(
  val requestedPrice: Double,
  val filledPrice: Double,
  val slippagePerUnit: Double,
  val totalSlippageCost: Double,
  val brokerageTotal: Double,
  val brokerageBreakdown: String,
)

class SimulatedFillEngine {

  fun simulateMarketFill(
    side: TradeSide,
    quantity: Long,
    liveWebSocketPrice: Double,
    tickSize: Double = 0.05,
    totalBuyDepthQty: Double = 0.0,
    totalSellDepthQty: Double = 0.0,
  ): SimulatedFillResult {
    val effectiveTick = if (tickSize > 0.0) tickSize else 0.05
    val notional = liveWebSocketPrice * quantity.coerceAtLeast(1L)

    // Base spread + size market impact (1.5 bps base + up to 10 bps for larger order notional)
    val sizeImpactRatio = (notional / 10_000_000.0) * 0.00025
    val depthImbalanceRatio =
      if (totalBuyDepthQty + totalSellDepthQty > 0.0) {
        val total = totalBuyDepthQty + totalSellDepthQty
        val adverseDepth =
          if (side == TradeSide.BUY) totalBuyDepthQty / total else totalSellDepthQty / total
        (adverseDepth * 0.0001).coerceAtLeast(0.0)
      } else {
        0.0
      }

    val slippageRatio = (0.00015 + sizeImpactRatio + depthImbalanceRatio).coerceIn(0.0001, 0.0015)
    val rawSlippage = liveWebSocketPrice * slippageRatio
    val ticks = ceil(rawSlippage / effectiveTick).toLong().coerceAtLeast(1L)
    val slippagePerUnit = roundToTick(ticks * effectiveTick, effectiveTick)

    val filledPrice =
      when (side) {
        TradeSide.BUY -> roundToTick(liveWebSocketPrice + slippagePerUnit, effectiveTick)
        TradeSide.SELL ->
          max(effectiveTick, roundToTick(liveWebSocketPrice - slippagePerUnit, effectiveTick))
      }

    val actualSlipPerUnit = abs(filledPrice - liveWebSocketPrice)
    val totalSlippageCost = round2(actualSlipPerUnit * quantity)

    // Indian Equity/F&O Intraday Brokerage & Statutory Charges (Angel One fee schedule)
    val turnover = filledPrice * quantity
    val flatBrokerage = min(20.0, turnover * 0.0003)
    val exchangeTxnCharge = turnover * 0.0000325
    val sebiFee = turnover * 0.000001
    val stt = if (side == TradeSide.SELL) turnover * 0.00025 else 0.0
    val stampDuty = if (side == TradeSide.BUY) turnover * 0.00003 else 0.0
    val gst = (flatBrokerage + exchangeTxnCharge + sebiFee) * 0.18
    val brokerageTotal =
      round2(flatBrokerage + exchangeTxnCharge + sebiFee + stt + stampDuty + gst)

    val breakdown =
      "Brk ₹${round2(flatBrokerage)} + STT/Stamp ₹${round2(stt + stampDuty)} + Exch/GST ₹${round2(exchangeTxnCharge + sebiFee + gst)}"

    return SimulatedFillResult(
      requestedPrice = liveWebSocketPrice,
      filledPrice = filledPrice,
      slippagePerUnit = round2(actualSlipPerUnit),
      totalSlippageCost = totalSlippageCost,
      brokerageTotal = brokerageTotal,
      brokerageBreakdown = breakdown,
    )
  }

  private fun roundToTick(price: Double, tickSize: Double): Double {
    val steps = round(price / tickSize)
    return round2(steps * tickSize)
  }

  private fun round2(value: Double): Double = round(value * 100.0) / 100.0
}
