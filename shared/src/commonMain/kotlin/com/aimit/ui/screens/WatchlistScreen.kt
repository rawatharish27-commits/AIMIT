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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aimit.domain.model.AlertConditionType
import com.aimit.domain.model.DashboardUiState
import com.aimit.domain.model.TradeSide
import com.aimit.domain.model.WatchlistCategory
import com.aimit.domain.model.WatchlistItem
import com.aimit.smc.TechnicalIndicatorEngine
import com.aimit.ui.theme.AimitColors
import com.aimit.ui.theme.LocalMonoFontFamily

@Composable
fun WatchlistScreen(
  uiState: DashboardUiState,
  onSelectCategory: (WatchlistCategory) -> Unit,
  onQueryChange: (String) -> Unit,
  onRefreshQuotes: () -> Unit,
  onTogglePin: (WatchlistItem) -> Unit,
  onOpenChart: (WatchlistItem) -> Unit,
  onQuickOrder: (WatchlistItem, TradeSide) -> Unit,
  onQuickAlert: (WatchlistItem) -> Unit,
  modifier: Modifier = Modifier,
) {
  val monoFont = LocalMonoFontFamily.current

  val filteredItems =
    remember(uiState.watchlistItems, uiState.watchlistCategory, uiState.watchlistQuery) {
      val q = uiState.watchlistQuery.trim()
      uiState.watchlistItems.filter { item ->
        val matchesCategory =
          when (uiState.watchlistCategory) {
            WatchlistCategory.ALL -> true
            WatchlistCategory.PINNED -> item.isPinned
            else -> item.category == uiState.watchlistCategory
          }
        val matchesQuery =
          q.isEmpty() ||
            item.symbol.contains(q, ignoreCase = true) ||
            item.name.contains(q, ignoreCase = true)
        matchesCategory && matchesQuery
      }
    }

  val nseCount = remember(uiState.watchlistItems) { uiState.watchlistItems.count { it.category == WatchlistCategory.NSE500 } }
  val foCount = remember(uiState.watchlistItems) { uiState.watchlistItems.count { it.category == WatchlistCategory.DERIVATIVE_FO } }
  val mcxCount = remember(uiState.watchlistItems) { uiState.watchlistItems.count { it.category == WatchlistCategory.COMMODITY } }
  val idxCount = remember(uiState.watchlistItems) { uiState.watchlistItems.count { it.category == WatchlistCategory.INDEX } }

  Column(
    modifier = modifier.fillMaxSize().padding(bottom = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Surface(
      modifier = Modifier.fillMaxWidth().testTag("watchlist_header_card"),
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
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "Market Watchlist (Segregated)",
              style = MaterialTheme.typography.titleMedium,
              color = AimitColors.TextPrimary,
            )
            Text(
              text = "$nseCount Equities • $foCount F&O • $idxCount Indices • $mcxCount MCX",
              fontFamily = monoFont,
              fontSize = 10.sp,
              color = AimitColors.CyanAccent,
            )
          }

          OutlinedButton(
            onClick = onRefreshQuotes,
            border = BorderStroke(1.dp, AimitColors.CyanAccent.copy(alpha = 0.5f)),
            modifier = Modifier.testTag("refresh_watchlist_quotes_button"),
          ) {
            Icon(imageVector = Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp), tint = AimitColors.CyanAccent)
            Spacer(modifier = Modifier.width(6.dp))
            Text("Live Quotes", fontFamily = monoFont, fontSize = 10.sp, color = AimitColors.CyanAccent)
          }
        }

        OutlinedTextField(
          value = uiState.watchlistQuery,
          onValueChange = onQueryChange,
          placeholder = { Text("Search RELIANCE, GOLD, CRUDEOIL, NIFTY, TATA...") },
          leadingIcon = {
            Icon(imageVector = Icons.Outlined.Search, contentDescription = null, tint = AimitColors.CyanAccent)
          },
          singleLine = true,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = AimitColors.CyanAccent,
              unfocusedBorderColor = AimitColors.TerminalBorder,
              focusedTextColor = AimitColors.TextPrimary,
              unfocusedTextColor = AimitColors.TextPrimary,
            ),
          modifier = Modifier.fillMaxWidth().testTag("watchlist_search_input"),
        )

        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          WatchlistCategory.entries.forEach { cat ->
            val selected = uiState.watchlistCategory == cat
            val accent =
              when (cat) {
                WatchlistCategory.COMMODITY -> AimitColors.AmberWait
                WatchlistCategory.DERIVATIVE_FO -> AimitColors.EmeraldBull
                else -> AimitColors.CyanAccent
              }
            Box(
              modifier =
                Modifier.clip(RoundedCornerShape(7.dp))
                  .background(if (selected) accent.copy(alpha = 0.18f) else AimitColors.ObsidianVoid)
                  .border(1.dp, if (selected) accent else AimitColors.TerminalBorder, RoundedCornerShape(7.dp))
                  .clickable { onSelectCategory(cat) }
                  .padding(horizontal = 10.dp, vertical = 6.dp)
                  .testTag("watchlist_cat_${cat.name.lowercase()}")
            ) {
              Text(
                text = cat.label,
                fontFamily = monoFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) accent else AimitColors.TextSecondary,
              )
            }
          }
        }
      }
    }

    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      items(filteredItems, key = { it.token }) { item ->
        WatchlistItemRow(
          item = item,
          onTogglePin = { onTogglePin(item) },
          onOpenChart = { onOpenChart(item) },
          onBuy = { onQuickOrder(item, TradeSide.BUY) },
          onSell = { onQuickOrder(item, TradeSide.SELL) },
          onAlert = { onQuickAlert(item) },
        )
      }
    }
  }
}

@Composable
private fun WatchlistItemRow(
  item: WatchlistItem,
  onTogglePin: () -> Unit,
  onOpenChart: () -> Unit,
  onBuy: () -> Unit,
  onSell: () -> Unit,
  onAlert: () -> Unit,
) {
  val monoFont = LocalMonoFontFamily.current
  val hasQuote = item.lastPrice > 0.0
  val chgColor = if (item.changePct >= 0.0) AimitColors.EmeraldBull else AimitColors.CrimsonBear

  Surface(
    modifier =
      Modifier.fillMaxWidth()
        .clickable(onClick = onOpenChart)
        .testTag("watchlist_row_${item.symbol}"),
    shape = RoundedCornerShape(10.dp),
    color = AimitColors.TerminalSurface,
    border = BorderStroke(1.dp, AimitColors.TerminalBorder),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
          IconButton(
            onClick = onTogglePin,
            modifier = Modifier.size(34.dp).testTag("pin_${item.symbol}"),
          ) {
            Icon(
              imageVector = if (item.isPinned) Icons.Outlined.Star else Icons.Outlined.StarBorder,
              contentDescription = if (item.isPinned) "Unpin" else "Pin",
              tint = if (item.isPinned) AimitColors.AmberWait else AimitColors.TextMuted,
              modifier = Modifier.size(18.dp),
            )
          }
          Spacer(modifier = Modifier.width(4.dp))
          Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(
                text = item.symbol,
                style = MaterialTheme.typography.titleSmall,
                color = AimitColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Box(
                modifier =
                  Modifier.background(
                      if (item.category == WatchlistCategory.COMMODITY) AimitColors.AmberWait.copy(alpha = 0.14f)
                      else AimitColors.CyanAccent.copy(alpha = 0.12f),
                      RoundedCornerShape(4.dp),
                    )
                    .padding(horizontal = 5.dp, vertical = 1.dp)
              ) {
                Text(
                  text = item.exchangeSegment,
                  fontFamily = monoFont,
                  fontSize = 9.sp,
                  fontWeight = FontWeight.Bold,
                  color =
                    if (item.category == WatchlistCategory.COMMODITY) AimitColors.AmberWait
                    else AimitColors.CyanAccent,
                )
              }
            }
            Text(
              text = "${item.name} • Lot ${item.lotSize}",
              style = MaterialTheme.typography.bodySmall,
              fontSize = 11.sp,
              color = AimitColors.TextMuted,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        Column(horizontalAlignment = Alignment.End) {
          Text(
            text = if (hasQuote) "₹${TechnicalIndicatorEngine.format2(item.lastPrice)}" else "Tap for Chart",
            fontFamily = monoFont,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = if (hasQuote) AimitColors.TextPrimary else AimitColors.TextSecondary,
          )
          if (hasQuote) {
            val sign = if (item.changePct >= 0.0) "+" else ""
            Text(
              text = "$sign${TechnicalIndicatorEngine.format2(item.changePct)}%" +
                if (item.openInterest > 0L) " • OI ${item.openInterest}" else "",
              fontFamily = monoFont,
              fontSize = 10.sp,
              fontWeight = FontWeight.SemiBold,
              color = chgColor,
            )
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        OutlinedButton(
          onClick = onAlert,
          border = BorderStroke(1.dp, AimitColors.TerminalBorderBright),
          modifier = Modifier.weight(0.8f),
        ) {
          Icon(imageVector = Icons.Outlined.NotificationsActive, contentDescription = "Alert", tint = AimitColors.AmberWait, modifier = Modifier.size(14.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text("Alert", fontSize = 10.sp, color = AimitColors.TextPrimary)
        }
        Button(
          onClick = onBuy,
          colors = ButtonDefaults.buttonColors(containerColor = AimitColors.EmeraldBull, contentColor = Color.White),
          modifier = Modifier.weight(1f).testTag("watchlist_buy_${item.symbol}"),
        ) {
          Text("BUY", fontFamily = monoFont, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Button(
          onClick = onSell,
          colors = ButtonDefaults.buttonColors(containerColor = AimitColors.CrimsonBear, contentColor = Color.White),
          modifier = Modifier.weight(1f).testTag("watchlist_sell_${item.symbol}"),
        ) {
          Text("SELL", fontFamily = monoFont, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
      }
    }
  }
}
