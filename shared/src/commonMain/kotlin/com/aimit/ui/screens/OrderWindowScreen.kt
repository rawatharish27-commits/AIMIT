package com.aimit.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aimit.domain.model.DashboardUiState
import com.aimit.domain.model.SmartApiOrderDuration
import com.aimit.domain.model.SmartApiOrderType
import com.aimit.domain.model.SmartApiOrderVariety
import com.aimit.domain.model.SmartApiProductType
import com.aimit.domain.model.TradeSide
import com.aimit.domain.model.TradingMode
import com.aimit.network.SmartApiOrderBookItem
import com.aimit.ui.theme.AimitColors
import com.aimit.ui.theme.LocalMonoFontFamily
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun OrderWindowScreen(
  uiState: DashboardUiState,
  onRefreshBooks: () -> Unit,
  onEstimateCost: (side: TradeSide, product: SmartApiProductType, qty: Int, price: Double) -> Unit,
  onPlaceLiveOrder: (
    side: TradeSide,
    variety: SmartApiOrderVariety,
    product: SmartApiProductType,
    orderType: SmartApiOrderType,
    duration: SmartApiOrderDuration,
    qty: Int,
    price: Double,
    triggerPrice: Double,
    stopLoss: Double,
    targetSquareOff: Double,
  ) -> Unit,
  onPlacePaperOrder: (
    side: TradeSide,
    qty: Long,
    stopLoss: Double?,
    targetPrice: Double?,
    signalSource: String,
  ) -> Unit = { _, _, _, _, _ -> },
  onClearDraft: () -> Unit = {},
  onModifyOrder: (order: SmartApiOrderBookItem, newPrice: Double, newQty: Int) -> Unit,
  onCancelOrder: (variety: String, orderId: String) -> Unit,
  onCreateGttRule: (
    side: TradeSide,
    product: SmartApiProductType,
    qty: Int,
    price: Double,
    triggerPrice: Double,
  ) -> Unit,
  onOpenCredentials: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val monoFont = LocalMonoFontFamily.current
  val s = uiState.settings
  val liveLtp = uiState.liveQuote?.ltp ?: uiState.candles.lastOrNull()?.close ?: 0.0
  val orderWindow = uiState.liveOrderWindow
  val draft = uiState.pendingOrderDraft

  var side by remember { mutableStateOf(TradeSide.BUY) }
  var variety by remember { mutableStateOf(SmartApiOrderVariety.NORMAL) }
  var product by remember { mutableStateOf(SmartApiProductType.INTRADAY) }
  var orderType by remember { mutableStateOf(SmartApiOrderType.MARKET) }
  var duration by remember { mutableStateOf(SmartApiOrderDuration.DAY) }

  var qtyText by remember { mutableStateOf("1") }
  var priceText by remember(liveLtp) {
    mutableStateOf(if (liveLtp > 0.0) formatMoney(liveLtp) else "0")
  }
  var triggerText by remember { mutableStateOf("0") }
  var slText by remember { mutableStateOf("0") }
  var targetText by remember { mutableStateOf("0") }
  var draftBannerSource by remember { mutableStateOf<String?>(null) }
  var showConfirmDialog by remember { mutableStateOf(false) }

  // Pre-fill Order Window when redirected from Execute BUY/SELL on Dashboard, Screener, or Watchlist
  LaunchedEffect(draft?.draftId) {
    if (draft != null) {
      side = draft.side
      variety = draft.preferredVariety
      product = draft.preferredProduct
      qtyText = draft.suggestedQty.coerceAtLeast(1).toString()
      val effectiveEntry = if (draft.entryPrice > 0.0) draft.entryPrice else liveLtp
      if (effectiveEntry > 0.0) {
        priceText = formatMoney(effectiveEntry)
      }
      slText = draft.stopLoss?.let { formatMoney(it) } ?: "0"
      targetText = draft.targetPrice?.let { formatMoney(it) } ?: "0"
      draftBannerSource = "${draft.sourceLabel} • ${draft.symbol} ${draft.side.label}"
      onClearDraft()
    }
  }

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
    modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    // 1. Order Ticket Header
    Surface(
      modifier = Modifier.fillMaxWidth().testTag("live_order_window_card"),
      shape = MaterialTheme.shapes.medium,
      color = AimitColors.TerminalSurface,
      border = BorderStroke(1.dp, AimitColors.TerminalBorder),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "Manual Order Window",
              style = MaterialTheme.typography.titleMedium,
              color = AimitColors.TextPrimary,
            )
            Text(
              text = "${s.selectedSymbol} (${s.selectedExchange}:${s.selectedToken}) • LTP ₹${formatMoney(liveLtp)}",
              fontFamily = monoFont,
              fontSize = 11.sp,
              color = AimitColors.CyanAccent,
            )
          }

          Box(
            modifier =
              Modifier.background(
                  color =
                    if (s.tradingMode == TradingMode.LIVE) AimitColors.CrimsonBear.copy(alpha = 0.16f)
                    else AimitColors.CyanAccent.copy(alpha = 0.16f),
                  shape = RoundedCornerShape(6.dp),
                )
                .border(
                  1.dp,
                  if (s.tradingMode == TradingMode.LIVE) AimitColors.CrimsonBear.copy(alpha = 0.5f)
                  else AimitColors.CyanAccent.copy(alpha = 0.5f),
                  RoundedCornerShape(6.dp),
                )
                .padding(horizontal = 8.dp, vertical = 4.dp)
          ) {
            Text(
              text = if (s.tradingMode == TradingMode.LIVE) "LIVE SMARTAPI" else "PAPER / LIVE TICKET",
              fontFamily = monoFont,
              fontSize = 10.sp,
              fontWeight = FontWeight.Bold,
              color =
                if (s.tradingMode == TradingMode.LIVE) AimitColors.CrimsonBear
                else AimitColors.CyanAccent,
            )
          }
        }

        draftBannerSource?.let { label ->
          Surface(
            modifier = Modifier.fillMaxWidth().testTag("prefilled_order_draft_banner"),
            shape = RoundedCornerShape(8.dp),
            color = AimitColors.CyanAccent.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, AimitColors.CyanAccent.copy(alpha = 0.45f)),
          ) {
            Text(
              text = "Pre-filled from $label. Enter Qty, choose Normal/MIS & review SL/Target before placing order.",
              style = MaterialTheme.typography.bodySmall,
              color = AimitColors.CyanAccent,
              modifier = Modifier.padding(10.dp),
            )
          }
        }

        if (!s.hasJwtSession) {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp),
            color = AimitColors.AmberWait.copy(alpha = 0.1f),
            border = BorderStroke(1.dp, AimitColors.AmberWait.copy(alpha = 0.45f)),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(10.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "Connect Angel One SmartAPI for live brokerage orders, or execute in Paper Mode below.",
                style = MaterialTheme.typography.bodySmall,
                color = AimitColors.TextPrimary,
                modifier = Modifier.weight(1f),
              )
              TextButton(onClick = onOpenCredentials) {
                Text("Connect", color = AimitColors.CyanAccent)
              }
            }
          }
        }

        // BUY / SELL Toggle
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          TradeSide.entries.forEach { option ->
            val selected = side == option
            val accent = if (option == TradeSide.BUY) AimitColors.EmeraldBull else AimitColors.CrimsonBear
            Box(
              modifier =
                Modifier.weight(1f)
                  .clip(RoundedCornerShape(8.dp))
                  .background(if (selected) accent.copy(alpha = 0.22f) else AimitColors.ObsidianVoid)
                  .border(1.dp, if (selected) accent else AimitColors.TerminalBorder, RoundedCornerShape(8.dp))
                  .clickable { side = option }
                  .padding(vertical = 10.dp)
                  .testTag("order_side_${option.name.lowercase()}"),
              contentAlignment = Alignment.Center,
            ) {
              Text(
                text = option.label,
                fontFamily = monoFont,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) accent else AimitColors.TextSecondary,
              )
            }
          }
        }

        // Product Type Pills (Normal Delivery CNC / Intraday MIS / CarryForward NRML)
        Text("PRODUCT TYPE (MIS / NORMAL)", fontFamily = monoFont, fontSize = 10.sp, color = AimitColors.TextMuted)
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          val productLabel: (SmartApiProductType) -> String = { p ->
            when (p) {
              SmartApiProductType.INTRADAY -> "MIS (Intraday)"
              SmartApiProductType.DELIVERY -> "Normal (Delivery/CNC)"
              SmartApiProductType.CARRYFORWARD -> "Normal (NRML/F&O)"
              SmartApiProductType.MARGIN -> "Margin"
            }
          }
          SmartApiProductType.entries.forEach { item ->
            SelectableChip(
              label = productLabel(item),
              selected = product == item,
              onClick = { product = item },
              testTag = "product_chip_${item.name.lowercase()}",
            )
          }
        }

        // Variety Pills
        Text("ORDER VARIETY", fontFamily = monoFont, fontSize = 10.sp, color = AimitColors.TextMuted)
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          SmartApiOrderVariety.entries.forEach { item ->
            SelectableChip(
              label = item.label,
              selected = variety == item,
              onClick = { variety = item },
            )
          }
        }

        // Order Type & Duration
        Text("ORDER TYPE & VALIDITY", fontFamily = monoFont, fontSize = 10.sp, color = AimitColors.TextMuted)
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          SmartApiOrderType.entries.forEach { item ->
            SelectableChip(
              label = item.label,
              selected = orderType == item,
              onClick = { orderType = item },
            )
          }
          SmartApiOrderDuration.entries.forEach { d ->
            SelectableChip(
              label = d.label,
              selected = duration == d,
              onClick = { duration = d },
            )
          }
        }

        // Quantity / Price / Trigger Price
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedTextField(
            value = qtyText,
            onValueChange = { qtyText = it.filter { ch -> ch.isDigit() } },
            label = { Text("Qty") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            colors = textFieldColors,
            modifier = Modifier.weight(1f).testTag("live_order_qty"),
          )
          OutlinedTextField(
            value = priceText,
            onValueChange = { priceText = it },
            label = { Text(if (orderType == SmartApiOrderType.MARKET) "Est. Price" else "Limit Price") },
            enabled = orderType != SmartApiOrderType.MARKET,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            colors = textFieldColors,
            modifier = Modifier.weight(1f).testTag("live_order_price"),
          )
          OutlinedTextField(
            value = triggerText,
            onValueChange = { triggerText = it },
            label = { Text("Trigger") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            colors = textFieldColors,
            modifier = Modifier.weight(1f).testTag("live_order_trigger"),
          )
        }

        // Always expose SL & Target fields so user can edit/verify SL and Target before sending order
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedTextField(
            value = slText,
            onValueChange = { slText = it },
            label = { Text("Stop Loss (SL)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            colors = textFieldColors,
            modifier = Modifier.weight(1f).testTag("live_order_sl"),
          )
          OutlinedTextField(
            value = targetText,
            onValueChange = { targetText = it },
            label = { Text("Target Price") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            colors = textFieldColors,
            modifier = Modifier.weight(1f).testTag("live_order_target"),
          )
        }

        // Margin & Charges Estimator
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          OutlinedButton(
            onClick = {
              val q = qtyText.toIntOrNull() ?: 1
              val p = priceText.toDoubleOrNull()?.takeIf { it > 0.0 } ?: liveLtp
              onEstimateCost(side, product, q, p)
            },
            enabled = s.hasJwtSession,
            border = BorderStroke(1.dp, AimitColors.CyanAccent.copy(alpha = 0.5f)),
            modifier = Modifier.testTag("estimate_margin_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Calculate,
              contentDescription = null,
              tint = AimitColors.CyanAccent,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text("Check Margin & Charges", fontSize = 11.sp, color = AimitColors.CyanAccent)
          }

          if (orderWindow.estimatedMargin != null || orderWindow.estimatedCharges != null) {
            Column(horizontalAlignment = Alignment.End) {
              orderWindow.estimatedMargin?.let {
                Text(
                  text = "Margin: ₹${formatMoney(it)}",
                  fontFamily = monoFont,
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Bold,
                  color = AimitColors.TextPrimary,
                )
              }
              orderWindow.estimatedCharges?.let {
                Text(
                  text = "Est. Tax/Brok: ₹${formatMoney(it)}",
                  fontFamily = monoFont,
                  fontSize = 10.sp,
                  color = AimitColors.TextSecondary,
                )
              }
            }
          }
        }

        // Place Live Order, Paper Order & GTT buttons
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Button(
            onClick = { showConfirmDialog = true },
            enabled = s.hasJwtSession && !orderWindow.isSubmitting,
            modifier = Modifier.weight(1.4f).testTag("place_live_order_button"),
            colors =
              ButtonDefaults.buttonColors(
                containerColor = if (side == TradeSide.BUY) AimitColors.EmeraldBull else AimitColors.CrimsonBear,
                contentColor = Color.White,
              ),
          ) {
            if (orderWindow.isSubmitting) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
            } else {
              Icon(imageVector = Icons.Outlined.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("LIVE ${side.label}", fontWeight = FontWeight.Bold, fontSize = 11.sp)
            }
          }

          OutlinedButton(
            onClick = {
              val q = (qtyText.toLongOrNull() ?: 1L).coerceAtLeast(1L)
              val sl = slText.toDoubleOrNull()?.takeIf { it > 0.0 }
              val tp = targetText.toDoubleOrNull()?.takeIf { it > 0.0 }
              onPlacePaperOrder(side, q, sl, tp, "ORDER_WINDOW")
            },
            modifier = Modifier.weight(1.1f).testTag("place_paper_from_order_window_button"),
            border = BorderStroke(1.dp, AimitColors.CyanAccent.copy(alpha = 0.6f)),
          ) {
            Text("PAPER ${side.label}", fontFamily = monoFont, fontWeight = FontWeight.Bold, fontSize = 11.sp, color = AimitColors.CyanAccent)
          }

          OutlinedButton(
            onClick = {
              val q = qtyText.toIntOrNull() ?: 1
              val p = priceText.toDoubleOrNull()?.takeIf { it > 0.0 } ?: liveLtp
              val trig = triggerText.toDoubleOrNull()?.takeIf { it > 0.0 } ?: p
              onCreateGttRule(side, product, q, p, trig)
            },
            enabled = s.hasJwtSession && !orderWindow.isSubmitting,
            modifier = Modifier.weight(0.7f).testTag("create_gtt_button"),
            border = BorderStroke(1.dp, AimitColors.TerminalBorderBright),
          ) {
            Text("GTT", fontFamily = monoFont, fontWeight = FontWeight.Bold, fontSize = 11.sp, color = AimitColors.TextPrimary)
          }
        }

        orderWindow.lastOrderMessage?.let { msg ->
          Text(
            text = msg,
            fontFamily = monoFont,
            fontSize = 11.sp,
            color = AimitColors.EmeraldBull,
          )
        }
        orderWindow.lastOrderError?.let { err ->
          val isStaticIpErr =
            err.contains("AG7002", ignoreCase = true) ||
              err.contains("registered IP", ignoreCase = true)
          if (isStaticIpErr) {
            Surface(
              modifier = Modifier.fillMaxWidth().testTag("ag7002_static_ip_card"),
              shape = RoundedCornerShape(8.dp),
              color = AimitColors.AmberWait.copy(alpha = 0.12f),
              border = BorderStroke(1.dp, AimitColors.AmberWait.copy(alpha = 0.55f)),
            ) {
              Column(
                modifier = Modifier.fillMaxWidth().padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Text(
                  text = "ANGEL ONE STATIC IP REQUIRED (AG7002)",
                  fontFamily = monoFont,
                  fontSize = 10.sp,
                  fontWeight = FontWeight.Bold,
                  color = AimitColors.AmberWait,
                )
                Text(
                  text = err,
                  style = MaterialTheme.typography.bodySmall,
                  color = AimitColors.TextPrimary,
                )
                uiState.lastDetectedPublicIp?.let { ip ->
                  Text(
                    text = "Detected Device IP: $ip  -> Add at smartapi.angelone.in -> My Apps -> Static IP",
                    fontFamily = monoFont,
                    fontSize = 10.sp,
                    color = AimitColors.CyanAccent,
                  )
                }
                OutlinedButton(
                  onClick = {
                    val q = (qtyText.toLongOrNull() ?: 1L).coerceAtLeast(1L)
                    val sl = slText.toDoubleOrNull()?.takeIf { it > 0.0 }
                    val tp = targetText.toDoubleOrNull()?.takeIf { it > 0.0 }
                    onPlacePaperOrder(side, q, sl, tp, "PAPER_FALLBACK")
                  },
                  border = BorderStroke(1.dp, AimitColors.CyanAccent.copy(alpha = 0.6f)),
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Text(
                    text = "Simulate ${side.label} in Paper Mode Now",
                    fontFamily = monoFont,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = AimitColors.CyanAccent,
                  )
                }
              }
            }
          } else {
            Text(
              text = err,
              fontFamily = monoFont,
              fontSize = 11.sp,
              color = AimitColors.CrimsonBear,
            )
          }
        }
        uiState.paperTradeTicket.lastExecutionMessage?.let { msg ->
          Text(
            text = "Paper Trade: $msg",
            fontFamily = monoFont,
            fontSize = 11.sp,
            color = AimitColors.CyanAccent,
          )
        }
        uiState.paperTradeTicket.lastRejectionReason?.let { err ->
          Text(
            text = err,
            fontFamily = monoFont,
            fontSize = 11.sp,
            color = AimitColors.CrimsonBear,
          )
        }
      }
    }

    // 2. Live OrderBook, TradeBook & GTT Rules
    Surface(
      modifier = Modifier.fillMaxWidth().testTag("live_order_book_card"),
      shape = MaterialTheme.shapes.medium,
      color = AimitColors.TerminalSurface,
      border = BorderStroke(1.dp, AimitColors.TerminalBorder),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "OrderBook (${orderWindow.orderBook.size}) • TradeBook (${orderWindow.tradeBook.size}) • GTT (${orderWindow.gttRules.size})",
            style = MaterialTheme.typography.titleSmall,
            color = AimitColors.TextPrimary,
          )
          IconButton(onClick = onRefreshBooks, enabled = s.hasJwtSession && !orderWindow.isLoadingBooks) {
            if (orderWindow.isLoadingBooks) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), color = AimitColors.CyanAccent, strokeWidth = 2.dp)
            } else {
              Icon(imageVector = Icons.Outlined.Refresh, contentDescription = "Refresh OrderBook", tint = AimitColors.CyanAccent)
            }
          }
        }

        if (orderWindow.orderBook.isEmpty()) {
          Text(
            text = "No Angel One orders for today yet. Tap refresh after connecting.",
            style = MaterialTheme.typography.bodySmall,
            color = AimitColors.TextMuted,
          )
        } else {
          orderWindow.orderBook.take(12).forEach { ord ->
            val isPending =
              ord.orderstatus.equals("open", ignoreCase = true) ||
                ord.orderstatus.equals("trigger pending", ignoreCase = true) ||
                ord.status.equals("open", ignoreCase = true)
            Column(
              modifier =
                Modifier.fillMaxWidth()
                  .background(AimitColors.ObsidianVoid, RoundedCornerShape(8.dp))
                  .border(1.dp, AimitColors.TerminalBorder, RoundedCornerShape(8.dp))
                  .padding(10.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = "${ord.transactiontype} ${ord.tradingsymbol} (${ord.producttype})",
                  fontFamily = monoFont,
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Bold,
                  color =
                    if (ord.transactiontype == "BUY") AimitColors.EmeraldBull
                    else AimitColors.CrimsonBear,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = ord.orderstatus.ifBlank { ord.status }.uppercase(),
                  fontFamily = monoFont,
                  fontSize = 10.sp,
                  fontWeight = FontWeight.Bold,
                  color = AimitColors.CyanAccent,
                )
              }
              Text(
                text = "Qty ${ord.quantity} • Avg ₹${formatMoney(ord.averageprice)} • Lim ₹${formatMoney(ord.price)} • #${ord.orderid}",
                fontFamily = monoFont,
                fontSize = 10.sp,
                color = AimitColors.TextSecondary,
              )
              if (ord.text.isNotBlank()) {
                Text(text = ord.text, fontSize = 10.sp, color = AimitColors.AmberWait)
              }
              if (isPending) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  OutlinedButton(
                    onClick = {
                      val q = ord.quantity.toIntOrNull() ?: 1
                      val bumped = if (ord.price > 0) ord.price + 0.5 else liveLtp
                      onModifyOrder(ord, bumped, q)
                    },
                    modifier = Modifier.height(30.dp),
                  ) {
                    Text("+0.50 Modify", fontSize = 10.sp, color = AimitColors.CyanAccent)
                  }
                  OutlinedButton(
                    onClick = { onCancelOrder(ord.variety, ord.orderid) },
                    modifier = Modifier.height(30.dp),
                    border = BorderStroke(1.dp, AimitColors.CrimsonBear.copy(alpha = 0.5f)),
                  ) {
                    Text("Cancel", fontSize = 10.sp, color = AimitColors.CrimsonBear)
                  }
                }
              }
            }
          }
        }

        if (orderWindow.tradeBook.isNotEmpty()) {
          HorizontalDivider(color = AimitColors.TerminalBorder)
          Text("EXECUTED TRADES", fontFamily = monoFont, fontSize = 10.sp, color = AimitColors.TextMuted)
          orderWindow.tradeBook.take(8).forEach { trade ->
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = "${trade.transactiontype} ${trade.tradingsymbol} x${trade.fillsize}",
                fontFamily = monoFont,
                fontSize = 10.sp,
                color = AimitColors.TextPrimary,
              )
              Text(
                text = "@ ₹${trade.fillprice} • ${trade.filltime}",
                fontFamily = monoFont,
                fontSize = 10.sp,
                color = AimitColors.EmeraldBull,
              )
            }
          }
        }
      }
    }
  }

  if (showConfirmDialog) {
    val q = qtyText.toIntOrNull() ?: 1
    val p = priceText.toDoubleOrNull() ?: 0.0
    val trig = triggerText.toDoubleOrNull() ?: 0.0
    val sl = slText.toDoubleOrNull() ?: 0.0
    val tp = targetText.toDoubleOrNull() ?: 0.0

    AlertDialog(
      onDismissRequest = { showConfirmDialog = false },
      containerColor = AimitColors.TerminalSurfaceElevated,
      title = {
        Text("Confirm Live Angel One Order", color = AimitColors.TextPrimary)
      },
      text = {
        Text(
          text = "Send ${side.label} $q ${s.selectedSymbol} (${s.selectedExchange}) via ${variety.apiValue} / ${product.apiValue} / ${orderType.apiValue}?",
          style = MaterialTheme.typography.bodyMedium,
          color = AimitColors.TextSecondary,
        )
      },
      confirmButton = {
        Button(
          onClick = {
            showConfirmDialog = false
            onPlaceLiveOrder(side, variety, product, orderType, duration, q, p, trig, sl, tp)
          },
          colors =
            ButtonDefaults.buttonColors(
              containerColor = if (side == TradeSide.BUY) AimitColors.EmeraldBull else AimitColors.CrimsonBear,
              contentColor = Color.White,
            ),
        ) {
          Text("Confirm & Send", fontWeight = FontWeight.Bold)
        }
      },
      dismissButton = {
        TextButton(onClick = { showConfirmDialog = false }) {
          Text("Cancel", color = AimitColors.TextSecondary)
        }
      },
    )
  }
}

@Composable
private fun SelectableChip(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
  testTag: String? = null,
) {
  val monoFont = LocalMonoFontFamily.current
  val baseModifier =
    Modifier.clip(RoundedCornerShape(6.dp))
      .background(if (selected) AimitColors.CyanAccent.copy(alpha = 0.18f) else AimitColors.ObsidianVoid)
      .border(
        1.dp,
        if (selected) AimitColors.CyanAccent else AimitColors.TerminalBorder,
        RoundedCornerShape(6.dp),
      )
      .clickable(onClick = onClick)
      .padding(horizontal = 10.dp, vertical = 6.dp)

  Box(
    modifier = if (testTag != null) baseModifier.testTag(testTag) else baseModifier
  ) {
    Text(
      text = label,
      fontFamily = monoFont,
      fontSize = 10.sp,
      fontWeight = FontWeight.SemiBold,
      color = if (selected) AimitColors.CyanAccent else AimitColors.TextSecondary,
    )
  }
}

private fun formatMoney(value: Double): String {
  val scaled = (value * 100.0).roundToInt() / 100.0
  val whole = scaled.toLong()
  val frac = abs(((scaled - whole) * 100.0).roundToInt()).toString().padStart(2, '0')
  return "$whole.$frac"
}
