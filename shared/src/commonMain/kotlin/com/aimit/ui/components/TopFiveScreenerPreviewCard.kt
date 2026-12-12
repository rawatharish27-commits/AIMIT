package com.aimit.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aimit.domain.model.ResearchSignalAction
import com.aimit.domain.model.ScreenerTradeSetup
import com.aimit.domain.model.TradeSide
import com.aimit.smc.TechnicalIndicatorEngine
import com.aimit.ui.theme.AimitColors
import com.aimit.ui.theme.LocalMonoFontFamily

/**
 * Home Dashboard Top 20 Agent-Reconfirmed Trades Preview Card:
 * Displays trades only AFTER Screener Discovery -> 7-Agent Sequential Reconfirmation ->
 * MTF Gate -> Coupled SL/TP Engine pass.
 */
@Composable
fun TopFiveScreenerPreviewCard(
  setups: List<ScreenerTradeSetup>,
  isScanning: Boolean,
  onOpenFullScreener: () -> Unit,
  onScanNow: () -> Unit,
  onExecuteSetup: (ScreenerTradeSetup) -> Unit,
  modifier: Modifier = Modifier,
) {
  val monoFont = LocalMonoFontFamily.current
  var showAllTwenty by remember { mutableStateOf(false) }
  val visibleSetups = if (showAllTwenty) setups.take(20) else setups.take(5)

  Surface(
    modifier = modifier.fillMaxWidth().testTag("dashboard_screener_preview_card"),
    shape = MaterialTheme.shapes.medium,
    color = AimitColors.TerminalSurface,
    border = BorderStroke(1.dp, AimitColors.TerminalBorder),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
          Icon(
            imageVector = Icons.Outlined.FilterList,
            contentDescription = "Reconfirmed Strategy Screener",
            tint = AimitColors.CyanAccent,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Column {
            Text(
              text = "Top ${setups.size.coerceIn(5, 20)} Reconfirmed Trades",
              style = MaterialTheme.typography.titleMedium,
              color = AimitColors.TextPrimary,
            )
            Text(
              text = "Equities • F&O • Indices • MCX • 7-Agent Verified",
              fontFamily = monoFont,
              fontSize = 10.sp,
              color = AimitColors.TextMuted,
            )
          }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          OutlinedButton(
            onClick = onScanNow,
            enabled = !isScanning,
            border = BorderStroke(1.dp, AimitColors.CyanAccent.copy(alpha = 0.5f)),
            modifier = Modifier.testTag("dashboard_scan_screener_button"),
          ) {
            Text(if (isScanning) "Scanning..." else "Scan", fontFamily = monoFont, fontSize = 10.sp, color = AimitColors.CyanAccent)
          }
          OutlinedButton(
            onClick = onOpenFullScreener,
            border = BorderStroke(1.dp, AimitColors.TerminalBorderBright),
            modifier = Modifier.testTag("open_full_screener_button"),
          ) {
            Text("All", fontFamily = monoFont, fontSize = 10.sp, color = AimitColors.TextPrimary)
          }
        }
      }

      if (setups.isEmpty()) {
        Text(
          text = "No agent-reconfirmed BUY/SELL setups cached yet. Tap 'Scan' to run the Screener -> 7-Agent Reconfirmation cycle across Equities, F&O, Indices & MCX.",
          style = MaterialTheme.typography.bodySmall,
          color = AimitColors.TextSecondary,
        )
      } else {
        visibleSetups.forEach { setup ->
          val isBuy = setup.action == ResearchSignalAction.BUY
          val sideColor = if (isBuy) AimitColors.EmeraldBull else AimitColors.CrimsonBear

          Row(
            modifier =
              Modifier.fillMaxWidth()
                .background(AimitColors.ObsidianVoid, RoundedCornerShape(8.dp))
                .border(1.dp, sideColor.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                .clickable { onExecuteSetup(setup) }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                  modifier =
                    Modifier.background(sideColor.copy(alpha = 0.16f), RoundedCornerShape(4.dp))
                      .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                  Text(
                    text = "#${setup.rank} ${setup.action.label}",
                    fontFamily = monoFont,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = sideColor,
                  )
                }
                Text(
                  text = setup.symbol,
                  fontFamily = monoFont,
                  fontSize = 12.sp,
                  fontWeight = FontWeight.Bold,
                  color = AimitColors.TextPrimary,
                )
                Text(
                  text = "${setup.timeframeUsed.uppercase()} • ${setup.backtestWinRatePct}% ACC",
                  fontFamily = monoFont,
                  fontSize = 9.sp,
                  color = AimitColors.CyanAccent,
                )
              }
              Text(
                text =
                  "Entry ₹${TechnicalIndicatorEngine.format2(setup.entryPrice)} • SL ₹${TechnicalIndicatorEngine.format2(setup.stopLoss)} • T1 ₹${TechnicalIndicatorEngine.format2(setup.targetPrice)} • T3 ₹${TechnicalIndicatorEngine.format2(setup.target3Runner)}",
                fontFamily = monoFont,
                fontSize = 9.sp,
                color = AimitColors.TextSecondary,
              )
              if (setup.setupPatternTag.isNotBlank() || setup.optionSuggestion.isNotBlank()) {
                Text(
                  text = listOfNotNull(
                    setup.setupPatternTag.takeIf { it.isNotBlank() },
                    setup.optionSuggestion.takeIf { it.isNotBlank() },
                  ).joinToString(" | "),
                  fontFamily = monoFont,
                  fontSize = 9.sp,
                  color = AimitColors.AmberWait,
                )
              }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Button(
              onClick = { onExecuteSetup(setup) },
              colors = ButtonDefaults.buttonColors(containerColor = sideColor, contentColor = Color.White),
              modifier = Modifier.testTag("preview_execute_${setup.symbol}"),
            ) {
              Text(
                text = if (isBuy) TradeSide.BUY.label else TradeSide.SELL.label,
                fontFamily = monoFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
              )
            }
          }
        }

        if (setups.size > 5) {
          OutlinedButton(
            onClick = { showAllTwenty = !showAllTwenty },
            border = BorderStroke(1.dp, AimitColors.CyanAccent.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth().testTag("toggle_top_20_button"),
          ) {
            Text(
              text = if (showAllTwenty) "Show Top 5 Only" else "Show All ${setups.size} Reconfirmed Trades",
              fontFamily = monoFont,
              fontSize = 10.sp,
              color = AimitColors.CyanAccent,
            )
          }
        }
      }
    }
  }
}
