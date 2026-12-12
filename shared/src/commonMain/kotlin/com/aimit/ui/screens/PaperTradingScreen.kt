package com.aimit.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.TrendingDown
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aimit.domain.model.DashboardUiState
import com.aimit.domain.model.OrderStatus
import com.aimit.domain.model.PositionStatus
import com.aimit.domain.model.TradeSide
import com.aimit.domain.model.VirtualOrderItem
import com.aimit.domain.model.VirtualPositionItem
import com.aimit.network.IstDateTimeUtil
import com.aimit.ui.theme.AimitColors
import com.aimit.ui.theme.LocalMonoFontFamily
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun PaperTradingScreen(
  uiState: DashboardUiState,
  onExecuteOrder: (side: TradeSide, qty: Long, stopLoss: Double?, targetPrice: Double?, source: String) -> Unit,
  onClosePosition: (positionId: String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val monoFont = LocalMonoFontFamily.current
  val summary = uiState.paperSummary
  val ticket = uiState.paperTradeTicket
  val quote = uiState.liveQuote
  val referencePrice = quote?.ltp ?: uiState.candles.lastOrNull()?.close ?: 24500.0

  var qtyText by remember(ticket.quantityText) { mutableStateOf(ticket.quantityText) }
  var slText by remember(ticket.stopLossText) { mutableStateOf(ticket.stopLossText) }
  var tpText by remember(ticket.targetPriceText) { mutableStateOf(ticket.targetPriceText) }

  val textFieldColors =
    OutlinedTextFieldDefaults.colors(
      focusedBorderColor = AimitColors.CyanAccent,
      unfocusedBorderColor = AimitColors.TerminalBorder,
      focusedTextColor = AimitColors.TextPrimary,
      unfocusedTextColor = AimitColors.TextPrimary,
      focusedLabelColor = AimitColors.CyanAccent,
      unfocusedLabelColor = AimitColors.TextSecondary,
    )

  Column(
    modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    // 1. Account Metrics Strip
    Surface(
      modifier = Modifier.fillMaxWidth().testTag("paper_account_summary_card"),
      shape = MaterialTheme.shapes.medium,
      color = AimitColors.TerminalSurface,
      border = BorderStroke(1.dp, AimitColors.TerminalBorder),
    ) {
      Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
              imageVector = Icons.Outlined.AccountBalanceWallet,
              contentDescription = null,
              tint = AimitColors.CyanAccent,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = "Virtual Paper Account (${uiState.settings.selectedSymbol})",
              style = MaterialTheme.typography.titleMedium,
              color = AimitColors.TextPrimary,
            )
          }

          val pnlColor =
            if (summary.totalPnl >= 0.0) AimitColors.EmeraldBull else AimitColors.CrimsonBear
          Text(
            text = "Total P&L: ${if (summary.totalPnl >= 0.0) "+" else ""}₹${formatMoney(summary.totalPnl)}",
            fontFamily = monoFont,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = pnlColor,
          )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          AccountMetricCell(label = "Total Equity", value = "₹${formatMoney(summary.totalEquity)}")
          AccountMetricCell(label = "Available Margin", value = "₹${formatMoney(summary.availableBalance)}")
          AccountMetricCell(label = "Realized P&L", value = "₹${formatMoney(summary.realizedPnl)}")
          AccountMetricCell(label = "Unrealized P&L", value = "₹${formatMoney(summary.unrealizedPnl)}")
          AccountMetricCell(label = "Daily Loss Limit", value = "₹${formatMoney(summary.dailyLossRemaining)} left")
        }
      }
    }

    // 2. Paper Order Ticket Panel
    Surface(
      modifier = Modifier.fillMaxWidth().testTag("paper_order_ticket_card"),
      shape = MaterialTheme.shapes.medium,
      color = AimitColors.TerminalSurface,
      border = BorderStroke(1.dp, AimitColors.TerminalBorder),
    ) {
      Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Text(
          text = "Quick Execution Ticket",
          style = MaterialTheme.typography.titleMedium,
          color = AimitColors.TextPrimary,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          text = "Market order with real-time slippage, Indian brokerage charges, and risk check validation against live LPT (₹${formatMoney(referencePrice)}).",
          style = MaterialTheme.typography.bodySmall,
          color = AimitColors.TextSecondary,
        )

        Spacer(modifier = Modifier.height(14.dp))

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          OutlinedTextField(
            value = qtyText,
            onValueChange = { qtyText = it },
            label = { Text("Quantity") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            colors = textFieldColors,
            modifier = Modifier.weight(1f).testTag("input_order_qty"),
          )
          OutlinedTextField(
            value = slText,
            onValueChange = { slText = it },
            label = { Text("Stop Loss (Opt)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            colors = textFieldColors,
            modifier = Modifier.weight(1f).testTag("input_order_sl"),
          )
          OutlinedTextField(
            value = tpText,
            onValueChange = { tpText = it },
            label = { Text("Target (Opt)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            colors = textFieldColors,
            modifier = Modifier.weight(1f).testTag("input_order_tp"),
          )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          Button(
            onClick = {
              val q = qtyText.toLongOrNull() ?: 25L
              val sl = slText.toDoubleOrNull()
              val tp = tpText.toDoubleOrNull()
              onExecuteOrder(TradeSide.BUY, q, sl, tp, "MANUAL")
            },
            modifier = Modifier.weight(1f).testTag("paper_buy_button"),
            colors = ButtonDefaults.buttonColors(containerColor = AimitColors.EmeraldBull, contentColor = Color.White),
          ) {
            Icon(imageVector = Icons.AutoMirrored.Outlined.TrendingUp, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("BUY MARKET", fontWeight = FontWeight.Bold)
          }

          Button(
            onClick = {
              val q = qtyText.toLongOrNull() ?: 25L
              val sl = slText.toDoubleOrNull()
              val tp = tpText.toDoubleOrNull()
              onExecuteOrder(TradeSide.SELL, q, sl, tp, "MANUAL")
            },
            modifier = Modifier.weight(1f).testTag("paper_sell_button"),
            colors = ButtonDefaults.buttonColors(containerColor = AimitColors.CrimsonBear, contentColor = Color.White),
          ) {
            Icon(imageVector = Icons.AutoMirrored.Outlined.TrendingDown, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("SELL MARKET", fontWeight = FontWeight.Bold)
          }
        }

        if (ticket.lastExecutionMessage != null) {
          Spacer(modifier = Modifier.height(10.dp))
          Row(
            modifier =
              Modifier.fillMaxWidth()
                .background(AimitColors.EmeraldBull.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                .border(1.dp, AimitColors.EmeraldBull.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(imageVector = Icons.Outlined.CheckCircle, contentDescription = null, tint = AimitColors.EmeraldBull, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = ticket.lastExecutionMessage!!,
              fontFamily = monoFont,
              fontSize = 11.sp,
              color = AimitColors.TextPrimary,
            )
          }
        }

        if (ticket.lastRejectionReason != null) {
          Spacer(modifier = Modifier.height(10.dp))
          Row(
            modifier =
              Modifier.fillMaxWidth()
                .background(AimitColors.CrimsonBear.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                .border(1.dp, AimitColors.CrimsonBear.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(imageVector = Icons.Outlined.Warning, contentDescription = null, tint = AimitColors.CrimsonBear, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = ticket.lastRejectionReason!!,
              style = MaterialTheme.typography.bodySmall,
              color = AimitColors.TextPrimary,
            )
          }
        }
      }
    }

    // 3. Open Positions & Order History
    Surface(
      modifier = Modifier.fillMaxWidth().testTag("paper_positions_card"),
      shape = MaterialTheme.shapes.medium,
      color = AimitColors.TerminalSurface,
      border = BorderStroke(1.dp, AimitColors.TerminalBorder),
    ) {
      Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        val openPositions = uiState.allPositions.filter { it.status == PositionStatus.OPEN }
        Text(
          text = "Open Positions (${openPositions.size})",
          style = MaterialTheme.typography.titleMedium,
          color = AimitColors.TextPrimary,
        )
        Spacer(modifier = Modifier.height(8.dp))

        if (openPositions.isEmpty()) {
          Box(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            contentAlignment = Alignment.Center,
          ) {
            Text(
              text = "No open virtual positions. Execute a market order above or accept an AI Orchestrator signal.",
              style = MaterialTheme.typography.bodySmall,
              color = AimitColors.TextMuted,
            )
          }
        } else {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            openPositions.forEach { pos ->
              PositionRow(position = pos, onClose = { onClosePosition(pos.positionId) })
            }
          }
        }

        Spacer(modifier = Modifier.height(16.dp))
        HorizontalDivider(color = AimitColors.TerminalBorder)
        Spacer(modifier = Modifier.height(12.dp))

        Text(
          text = "Virtual Order History (${uiState.virtualOrders.size})",
          style = MaterialTheme.typography.titleMedium,
          color = AimitColors.TextPrimary,
        )
        Spacer(modifier = Modifier.height(8.dp))

        if (uiState.virtualOrders.isEmpty()) {
          Text(
            text = "No simulated orders recorded yet.",
            style = MaterialTheme.typography.bodySmall,
            color = AimitColors.TextMuted,
          )
        } else {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            uiState.virtualOrders.take(10).forEach { order ->
              OrderRow(order = order)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun AccountMetricCell(label: String, value: String) {
  val monoFont = LocalMonoFontFamily.current
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(
      text = value,
      fontFamily = monoFont,
      fontSize = 12.sp,
      fontWeight = FontWeight.Bold,
      color = AimitColors.TextPrimary,
    )
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = AimitColors.TextMuted,
    )
  }
}

@Composable
private fun PositionRow(position: VirtualPositionItem, onClose: () -> Unit) {
  val monoFont = LocalMonoFontFamily.current
  val sideColor = if (position.side == TradeSide.BUY) AimitColors.EmeraldBull else AimitColors.CrimsonBear
  val pnlColor = if (position.unrealizedPnl >= 0.0) AimitColors.EmeraldBull else AimitColors.CrimsonBear

  Row(
    modifier =
      Modifier.fillMaxWidth()
        .background(AimitColors.TerminalSurfaceElevated, RoundedCornerShape(8.dp))
        .border(1.dp, AimitColors.TerminalBorder, RoundedCornerShape(8.dp))
        .padding(12.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
          modifier =
            Modifier.background(sideColor.copy(alpha = 0.15f), RoundedCornerShape(4.dp))
              .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
          Text(
            text = position.side.label,
            fontFamily = monoFont,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = sideColor,
          )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = position.symbol,
          style = MaterialTheme.typography.titleSmall,
          color = AimitColors.TextPrimary,
        )
      }
      Spacer(modifier = Modifier.height(4.dp))
      Text(
        text = "Qty ${position.quantity} @ ${formatMoney(position.averageEntryPrice)} • LTP ${formatMoney(position.lastTradedPrice)}",
        fontFamily = monoFont,
        fontSize = 10.sp,
        color = AimitColors.TextSecondary,
      )
    }

    Spacer(modifier = Modifier.width(8.dp))

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      Column(horizontalAlignment = Alignment.End) {
        Text(
          text = "${if (position.unrealizedPnl >= 0.0) "+" else ""}₹${formatMoney(position.unrealizedPnl)}",
          fontFamily = monoFont,
          fontSize = 12.sp,
          fontWeight = FontWeight.Bold,
          color = pnlColor,
        )
        Text(
          text = "Unrealized P&L",
          style = MaterialTheme.typography.labelSmall,
          color = AimitColors.TextMuted,
        )
      }

      OutlinedButton(
        onClick = onClose,
        modifier = Modifier.height(32.dp),
        border = BorderStroke(1.dp, AimitColors.CrimsonBear.copy(alpha = 0.5f)),
      ) {
        Text("Exit", fontFamily = monoFont, fontSize = 11.sp, color = AimitColors.CrimsonBear)
      }
    }
  }
}

@Composable
private fun OrderRow(order: VirtualOrderItem) {
  val monoFont = LocalMonoFontFamily.current
  val sideColor = if (order.side == TradeSide.BUY) AimitColors.EmeraldBull else AimitColors.CrimsonBear
  val isFilled = order.status == OrderStatus.FILLED

  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
      Text(
        text = order.side.label,
        fontFamily = monoFont,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        color = sideColor,
      )
      Spacer(modifier = Modifier.width(8.dp))
      Text(
        text = "${order.symbol} • ${order.quantity} units @ ${if (isFilled) formatMoney(order.filledPrice) else "Req ${formatMoney(order.requestedPrice)}"}",
        fontFamily = monoFont,
        fontSize = 10.sp,
        color = AimitColors.TextPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }

    Text(
      text = order.status.label,
      fontFamily = monoFont,
      fontSize = 10.sp,
      fontWeight = FontWeight.Bold,
      color = if (isFilled) AimitColors.EmeraldBull else AimitColors.CrimsonBear,
    )
  }
}

private fun formatMoney(value: Double): String {
  val scaled = (value * 100.0).roundToInt() / 100.0
  val whole = scaled.toLong()
  val frac = abs(((scaled - whole) * 100.0).roundToInt()).toString().padStart(2, '0')
  return "$whole.$frac"
}
