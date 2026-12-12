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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aimit.domain.model.DashboardUiState
import com.aimit.domain.model.ResearchSignalAction
import com.aimit.domain.model.ScreenerFilter
import com.aimit.domain.model.ScreenerTradeSetup
import com.aimit.domain.model.TradeSide
import com.aimit.smc.TechnicalIndicatorEngine
import com.aimit.ui.theme.AimitColors
import com.aimit.ui.theme.LocalMonoFontFamily

@Composable
fun ScreenerScreen(
  uiState: DashboardUiState,
  onSelectFilter: (ScreenerFilter) -> Unit,
  onScanScreener: () -> Unit,
  onOpenChart: (ScreenerTradeSetup) -> Unit,
  onExecuteSetup: (ScreenerTradeSetup) -> Unit,
  modifier: Modifier = Modifier,
) {
  val monoFont = LocalMonoFontFamily.current

  Column(
    modifier = modifier.fillMaxSize().padding(bottom = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Header & Filter Bar
    Surface(
      modifier = Modifier.fillMaxWidth().testTag("screener_header_card"),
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
              contentDescription = "Strategy Screener",
              tint = AimitColors.CyanAccent,
              modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
              Text(
                text = "Top 20 Cyclical AI Screener",
                style = MaterialTheme.typography.titleMedium,
                color = AimitColors.TextPrimary,
              )
              Text(
                text = "Screener -> 7-Agent Reconfirmation -> Coupled SL/TP & Options",
                fontFamily = monoFont,
                fontSize = 10.sp,
                color = AimitColors.TextMuted,
              )
            }
          }

          Button(
            onClick = onScanScreener,
            enabled = !uiState.isScanningScreener,
            colors =
              ButtonDefaults.buttonColors(
                containerColor = AimitColors.CyanAccent,
                contentColor = AimitColors.ObsidianVoid,
              ),
            modifier = Modifier.testTag("scan_screener_button"),
          ) {
            if (uiState.isScanningScreener) {
              CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                color = AimitColors.ObsidianVoid,
                strokeWidth = 2.dp,
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text("Scanning...", fontWeight = FontWeight.Bold, fontSize = 11.sp)
            } else {
              Icon(imageVector = Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Scan Top 20", fontWeight = FontWeight.Bold, fontSize = 11.sp)
            }
          }
        }

        // Filter Chips (ALL / BUY / SELL / NSE 500 / Indices / Commodity)
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          ScreenerFilter.entries.forEach { filter ->
            val selected = uiState.screenerFilter == filter
            val accent =
              when (filter) {
                ScreenerFilter.BUY -> AimitColors.EmeraldBull
                ScreenerFilter.SELL -> AimitColors.CrimsonBear
                else -> AimitColors.CyanAccent
              }
            Box(
              modifier =
                Modifier.clip(RoundedCornerShape(7.dp))
                  .background(if (selected) accent.copy(alpha = 0.18f) else AimitColors.ObsidianVoid)
                  .border(
                    1.dp,
                    if (selected) accent else AimitColors.TerminalBorder,
                    RoundedCornerShape(7.dp),
                  )
                  .clickable { onSelectFilter(filter) }
                  .padding(horizontal = 10.dp, vertical = 6.dp)
                  .testTag("screener_filter_${filter.name.lowercase()}")
            ) {
              Text(
                text = filter.label,
                fontFamily = monoFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) accent else AimitColors.TextSecondary,
              )
            }
          }
        }

        uiState.lastScreenerRunMessage?.let { msg ->
          Text(
            text = msg,
            fontFamily = monoFont,
            fontSize = 10.sp,
            color = AimitColors.CyanAccent,
          )
        }
      }
    }

    if (uiState.screenerSetups.isEmpty()) {
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = AimitColors.TerminalSurface,
        border = BorderStroke(1.dp, AimitColors.TerminalBorder),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(20.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text = "No Reconfirmed Setups Ready Yet",
            style = MaterialTheme.typography.titleSmall,
            color = AimitColors.TextPrimary,
          )
          Text(
            text =
              "Tap 'Scan Top 20' after connecting Angel One SmartAPI. The Screener evaluates Equity Stocks, Equity F&O, Indices, and MCX Commodities across MTF, runs all 7 agents sequentially, and promotes only reconfirmed setups.",
            style = MaterialTheme.typography.bodySmall,
            color = AimitColors.TextSecondary,
          )
        }
      }
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        items(uiState.screenerSetups, key = { "${it.token}_${it.action.name}" }) { setup ->
          ScreenerSetupCard(
            setup = setup,
            onOpenChart = { onOpenChart(setup) },
            onExecuteSetup = { onExecuteSetup(setup) },
          )
        }
      }
    }
  }
}

@Composable
private fun ScreenerSetupCard(
  setup: ScreenerTradeSetup,
  onOpenChart: () -> Unit,
  onExecuteSetup: () -> Unit,
) {
  val monoFont = LocalMonoFontFamily.current
  val isBuy = setup.action == ResearchSignalAction.BUY
  val sideColor = if (isBuy) AimitColors.EmeraldBull else AimitColors.CrimsonBear

  Surface(
    modifier = Modifier.fillMaxWidth().testTag("screener_setup_${setup.symbol}"),
    shape = MaterialTheme.shapes.medium,
    color = AimitColors.TerminalSurface,
    border = BorderStroke(1.dp, sideColor.copy(alpha = 0.45f)),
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
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Box(
            modifier =
              Modifier.background(sideColor.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                .border(1.dp, sideColor.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp)
          ) {
            Text(
              text = "#${setup.rank} ${setup.action.label}",
              fontFamily = monoFont,
              fontSize = 11.sp,
              fontWeight = FontWeight.ExtraBold,
              color = sideColor,
            )
          }

          Column {
            Text(
              text = "${setup.symbol} (${setup.exchangeSegment})",
              style = MaterialTheme.typography.titleSmall,
              color = AimitColors.TextPrimary,
            )
            Text(
              text = "${setup.category.label} • ${setup.timeframeUsed.uppercase()} • ${setup.alignedAgentsCount}/7 Agents • RECONFIRMED",
              fontFamily = monoFont,
              fontSize = 10.sp,
              color = AimitColors.TextMuted,
            )
          }
        }

        Column(horizontalAlignment = Alignment.End) {
          Text(
            text = "${setup.confidencePct}% CONF",
            fontFamily = monoFont,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = sideColor,
          )
          Text(
            text = "Hist Win ${setup.backtestWinRatePct}%",
            fontFamily = monoFont,
            fontSize = 10.sp,
            color = AimitColors.CyanAccent,
          )
        }
      }

      if (setup.setupPatternTag.isNotBlank()) {
        Text(
          text = "PATTERN: ${setup.setupPatternTag} (R:R 1:${TechnicalIndicatorEngine.format2(setup.riskRewardRatio)})",
          fontFamily = monoFont,
          fontSize = 10.sp,
          fontWeight = FontWeight.Bold,
          color = AimitColors.AmberWait,
        )
      }

      // Entry / Stop Loss / T1 / T2 / T3 Runner Box
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .background(AimitColors.ObsidianVoid, RoundedCornerShape(8.dp))
            .border(1.dp, AimitColors.TerminalBorder, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        ScreenerMetricCol(
          label = if (isBuy) "BUY" else "SELL",
          value = "₹${TechnicalIndicatorEngine.format2(setup.entryPrice)}",
          color = AimitColors.TextPrimary,
        )
        ScreenerMetricCol(
          label = "SL",
          value = "₹${TechnicalIndicatorEngine.format2(setup.stopLoss)}",
          color = AimitColors.CrimsonBear,
        )
        ScreenerMetricCol(
          label = "T1",
          value = "₹${TechnicalIndicatorEngine.format2(setup.targetPrice)}",
          color = AimitColors.EmeraldBull,
        )
        ScreenerMetricCol(
          label = "T2",
          value = "₹${TechnicalIndicatorEngine.format2(setup.target2)}",
          color = AimitColors.EmeraldBull,
        )
        ScreenerMetricCol(
          label = "T3 RUN",
          value = "₹${TechnicalIndicatorEngine.format2(setup.target3Runner)}",
          color = AimitColors.CyanAccent,
        )
      }

      if (setup.optionSuggestion.isNotBlank()) {
        Text(
          text = "OPTIONS ENGINE: ${setup.optionSuggestion}",
          fontFamily = monoFont,
          fontSize = 10.sp,
          fontWeight = FontWeight.SemiBold,
          color = AimitColors.CyanAccent,
        )
      }

      Text(
        text = "${setup.mtfStatus.label} • ${setup.indicatorsSummary}",
        fontFamily = monoFont,
        fontSize = 10.sp,
        color = AimitColors.CyanAccent,
      )

      Text(
        text = setup.rationale,
        style = MaterialTheme.typography.bodySmall,
        color = AimitColors.TextSecondary,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedButton(
          onClick = onOpenChart,
          border = BorderStroke(1.dp, AimitColors.TerminalBorderBright),
          modifier = Modifier.weight(0.9f),
        ) {
          Icon(imageVector = Icons.Outlined.ShowChart, contentDescription = null, modifier = Modifier.size(16.dp), tint = AimitColors.CyanAccent)
          Spacer(modifier = Modifier.width(6.dp))
          Text("Chart", color = AimitColors.TextPrimary, fontSize = 11.sp)
        }

        Button(
          onClick = onExecuteSetup,
          colors = ButtonDefaults.buttonColors(containerColor = sideColor, contentColor = Color.White),
          modifier = Modifier.weight(1.4f).testTag("screener_execute_${setup.symbol}"),
        ) {
          Icon(imageVector = Icons.Outlined.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = "Execute ${if (isBuy) TradeSide.BUY.label else TradeSide.SELL.label} → Order",
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
          )
        }
      }
    }
  }
}

@Composable
private fun ScreenerMetricCol(label: String, value: String, color: Color) {
  val monoFont = LocalMonoFontFamily.current
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(text = label, fontFamily = monoFont, fontSize = 9.sp, color = AimitColors.TextMuted)
    Text(text = value, fontFamily = monoFont, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = color)
  }
}
