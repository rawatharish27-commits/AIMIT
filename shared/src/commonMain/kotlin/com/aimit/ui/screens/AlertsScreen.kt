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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aimit.domain.model.AlertConditionType
import com.aimit.domain.model.DashboardUiState
import com.aimit.domain.model.PriceAlertItem
import com.aimit.smc.TechnicalIndicatorEngine
import com.aimit.ui.theme.AimitColors
import com.aimit.ui.theme.LocalMonoFontFamily

@Composable
fun AlertsScreen(
  uiState: DashboardUiState,
  onCreateAlert: (
    token: String,
    symbol: String,
    exchange: String,
    condition: AlertConditionType,
    targetPrice: Double,
  ) -> Unit,
  onToggleAlert: (alertId: String, active: Boolean) -> Unit,
  onDeleteAlert: (alertId: String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val monoFont = LocalMonoFontFamily.current
  val s = uiState.settings
  val currentLtp = uiState.liveQuote?.ltp ?: uiState.candles.lastOrNull()?.close ?: 0.0

  var selectedCondition by remember { mutableStateOf(AlertConditionType.ABOVE) }
  var targetPriceText by remember(s.selectedToken, currentLtp) {
    mutableStateOf(if (currentLtp > 0.0) TechnicalIndicatorEngine.format2(currentLtp) else "")
  }

  Column(
    modifier = modifier.fillMaxSize().padding(bottom = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Create Alert Card
    Surface(
      modifier = Modifier.fillMaxWidth().testTag("create_alert_card"),
      shape = MaterialTheme.shapes.medium,
      color = AimitColors.TerminalSurface,
      border = BorderStroke(1.dp, AimitColors.TerminalBorder),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            imageVector = Icons.Outlined.NotificationsActive,
            contentDescription = "Alert System",
            tint = AimitColors.AmberWait,
            modifier = Modifier.size(20.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Column {
            Text(
              text = "Real-Time Alert System",
              style = MaterialTheme.typography.titleMedium,
              color = AimitColors.TextPrimary,
            )
            Text(
              text = "Monitoring ${s.selectedSymbol} (${s.selectedExchange}) even with screen off",
              fontFamily = monoFont,
              fontSize = 10.sp,
              color = AimitColors.CyanAccent,
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          AlertConditionType.entries.forEach { cond ->
            val selected = selectedCondition == cond
            Box(
              modifier =
                Modifier.clip(RoundedCornerShape(7.dp))
                  .background(
                    if (selected) AimitColors.AmberWait.copy(alpha = 0.18f)
                    else AimitColors.ObsidianVoid
                  )
                  .border(
                    1.dp,
                    if (selected) AimitColors.AmberWait else AimitColors.TerminalBorder,
                    RoundedCornerShape(7.dp),
                  )
                  .clickable { selectedCondition = cond }
                  .padding(horizontal = 10.dp, vertical = 6.dp)
                  .testTag("alert_cond_${cond.name.lowercase()}")
            ) {
              Text(
                text = cond.label,
                fontFamily = monoFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) AimitColors.AmberWait else AimitColors.TextSecondary,
              )
            }
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (selectedCondition == AlertConditionType.ABOVE || selectedCondition == AlertConditionType.BELOW) {
            OutlinedTextField(
              value = targetPriceText,
              onValueChange = { targetPriceText = it },
              label = { Text("Trigger Price") },
              singleLine = true,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
              colors =
                OutlinedTextFieldDefaults.colors(
                  focusedBorderColor = AimitColors.CyanAccent,
                  unfocusedBorderColor = AimitColors.TerminalBorder,
                  focusedTextColor = AimitColors.TextPrimary,
                  unfocusedTextColor = AimitColors.TextPrimary,
                ),
              modifier = Modifier.weight(1f).testTag("alert_price_input"),
            )
          } else {
            Text(
              text =
                if (selectedCondition == AlertConditionType.MTF_SIGNAL)
                  "Triggers automatically when 5m + 15m confirm BUY or SELL"
                else "Triggers automatically on Bull/Bear Trap or SL Hunt sweep",
              style = MaterialTheme.typography.bodySmall,
              color = AimitColors.TextSecondary,
              modifier = Modifier.weight(1f),
            )
          }

          Button(
            onClick = {
              val price = targetPriceText.toDoubleOrNull() ?: currentLtp
              onCreateAlert(
                s.selectedToken,
                s.selectedSymbol,
                s.selectedExchange,
                selectedCondition,
                price,
              )
            },
            colors =
              ButtonDefaults.buttonColors(
                containerColor = AimitColors.AmberWait,
                contentColor = AimitColors.ObsidianVoid,
              ),
            modifier = Modifier.testTag("create_alert_button"),
          ) {
            Text("Set Alert", fontWeight = FontWeight.Bold, fontSize = 11.sp)
          }
        }
      }
    }

    // Active & Triggered Alerts List
    if (uiState.alerts.isEmpty()) {
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = AimitColors.TerminalSurface,
        border = BorderStroke(1.dp, AimitColors.TerminalBorder),
      ) {
        Text(
          text = "No alerts created yet. Add a Price Above/Below, 5m+15m Signal, or SL Hunt alert above — or tap Alert on any stock in the Watchlist.",
          style = MaterialTheme.typography.bodySmall,
          color = AimitColors.TextSecondary,
          modifier = Modifier.padding(16.dp),
        )
      }
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        items(uiState.alerts, key = { it.alertId }) { alert ->
          AlertRowCard(
            alert = alert,
            onToggle = { onToggleAlert(alert.alertId, it) },
            onDelete = { onDeleteAlert(alert.alertId) },
          )
        }
      }
    }
  }
}

@Composable
private fun AlertRowCard(
  alert: PriceAlertItem,
  onToggle: (Boolean) -> Unit,
  onDelete: () -> Unit,
) {
  val monoFont = LocalMonoFontFamily.current
  val statusColor =
    when {
      alert.isTriggered -> AimitColors.EmeraldBull
      alert.isActive -> AimitColors.AmberWait
      else -> AimitColors.TextMuted
    }

  Surface(
    modifier = Modifier.fillMaxWidth().testTag("alert_row_${alert.alertId}"),
    shape = RoundedCornerShape(10.dp),
    color = AimitColors.TerminalSurface,
    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f)),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          Text(
            text = "${alert.symbol} (${alert.exchangeSegment})",
            style = MaterialTheme.typography.titleSmall,
            color = AimitColors.TextPrimary,
          )
          Box(
            modifier =
              Modifier.background(statusColor.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp)
          ) {
            Text(
              text =
                if (alert.isTriggered) "TRIGGERED"
                else if (alert.isActive) "ACTIVE"
                else "PAUSED",
              fontFamily = monoFont,
              fontSize = 9.sp,
              fontWeight = FontWeight.Bold,
              color = statusColor,
            )
          }
        }
        Text(
          text =
            if (alert.conditionType == AlertConditionType.ABOVE || alert.conditionType == AlertConditionType.BELOW)
              "${alert.conditionType.label} ₹${TechnicalIndicatorEngine.format2(alert.targetPrice)}"
            else alert.conditionType.label,
          fontFamily = monoFont,
          fontSize = 11.sp,
          color = AimitColors.CyanAccent,
        )
        if (alert.triggeredMessage.isNotBlank()) {
          Text(
            text = alert.triggeredMessage,
            style = MaterialTheme.typography.bodySmall,
            color = AimitColors.EmeraldBull,
          )
        }
      }

      Row(verticalAlignment = Alignment.CenterVertically) {
        if (!alert.isTriggered) {
          Switch(checked = alert.isActive, onCheckedChange = onToggle)
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
          Icon(
            imageVector = Icons.Outlined.DeleteOutline,
            contentDescription = "Delete Alert",
            tint = AimitColors.CrimsonBear,
            modifier = Modifier.size(18.dp),
          )
        }
      }
    }
  }
}
