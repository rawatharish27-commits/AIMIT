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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CandlestickChart
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aimit.domain.model.TradeSide
import com.aimit.smc.OptionChainState
import com.aimit.smc.OptionChainStrikeRow
import com.aimit.ui.theme.AimitColors
import com.aimit.ui.theme.LocalMonoFontFamily
import kotlin.math.roundToInt

@Composable
fun OptionChainDialog(
  chainState: OptionChainState,
  onSelectOptionTrade: (token: String, symbol: String, side: TradeSide, price: Double, strike: Double, right: String) -> Unit,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
  selectedUnderlying: String = chainState.underlyingSymbol,
  onSelectUnderlying: ((String) -> Unit)? = null,
  onRefreshChain: (() -> Unit)? = null,
) {
  val monoFont = LocalMonoFontFamily.current
  val underlyingRoots = listOf("NIFTY", "BANKNIFTY", "SENSEX", "FINNIFTY", "MIDCPNIFTY")

  AlertDialog(
    onDismissRequest = onDismiss,
    modifier = modifier.fillMaxWidth().testTag("option_chain_dialog"),
    containerColor = AimitColors.TerminalSurfaceElevated,
    title = {
      Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
              imageVector = Icons.Outlined.CandlestickChart,
              contentDescription = "Option Chain",
              tint = AimitColors.CyanAccent,
              modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = "${chainState.underlyingSymbol} OPTION CHAIN",
              style = MaterialTheme.typography.titleMedium,
              color = AimitColors.TextPrimary,
              fontWeight = FontWeight.Bold,
            )
          }
          Row(verticalAlignment = Alignment.CenterVertically) {
            if (onRefreshChain != null) {
              TextButton(onClick = onRefreshChain) {
                Text("Refresh", fontFamily = monoFont, fontSize = 11.sp, color = AimitColors.CyanAccent)
              }
            }
            IconButton(onClick = onDismiss) {
              Icon(Icons.Outlined.Close, contentDescription = "Close", tint = AimitColors.TextMuted)
            }
          }
        }

        // Underlyings selector row (NIFTY, BANKNIFTY, SENSEX, FINNIFTY)
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          underlyingRoots.forEach { root ->
            val isSelected = root.equals(selectedUnderlying, ignoreCase = true)
            Box(
              modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(
                  if (isSelected) AimitColors.CyanAccent.copy(alpha = 0.22f)
                  else AimitColors.ObsidianVoid
                )
                .border(
                  1.dp,
                  if (isSelected) AimitColors.CyanAccent else AimitColors.TerminalBorder,
                  RoundedCornerShape(6.dp)
                )
                .clickable { onSelectUnderlying?.invoke(root) }
                .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
              Text(
                text = root,
                fontFamily = monoFont,
                fontSize = 10.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (isSelected) AimitColors.CyanAccent else AimitColors.TextSecondary,
              )
            }
          }
        }

        Text(
          text = "Spot: ₹${chainState.spotPrice} • Expiry: ${chainState.expiryLabel} • Strikes: ${chainState.strikes.size}",
          fontFamily = monoFont,
          fontSize = 11.sp,
          color = AimitColors.CyanAccent,
        )
      }
    },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth().height(420.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        // Summary Metrics Bar: PCR, Max Pain, ATM Strike
        Row(
          modifier = Modifier.fillMaxWidth()
            .background(AimitColors.ObsidianVoid, RoundedCornerShape(6.dp))
            .border(1.dp, AimitColors.TerminalBorder, RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("PCR", fontFamily = monoFont, fontSize = 9.sp, color = AimitColors.TextMuted)
            Text(
              text = chainState.pcr.toString(),
              fontFamily = monoFont,
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              color = if (chainState.pcr >= 1.0) AimitColors.EmeraldBull else AimitColors.CrimsonBear,
            )
          }
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("MAX PAIN", fontFamily = monoFont, fontSize = 9.sp, color = AimitColors.TextMuted)
            Text(
              text = "₹${chainState.maxPainStrike.toInt()}",
              fontFamily = monoFont,
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              color = AimitColors.AmberWait,
            )
          }
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("ATM STRIKE", fontFamily = monoFont, fontSize = 9.sp, color = AimitColors.TextMuted)
            Text(
              text = "₹${chainState.atmStrike.toInt()}",
              fontFamily = monoFont,
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              color = AimitColors.CyanAccent,
            )
          }
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("IV", fontFamily = monoFont, fontSize = 9.sp, color = AimitColors.TextMuted)
            Text(
              text = "${(chainState.impliedVolPct * 100.0).roundToInt() / 100.0}%",
              fontFamily = monoFont,
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              color = AimitColors.TextPrimary,
            )
          }
        }

        // Table Header
        Row(
          modifier = Modifier.fillMaxWidth()
            .background(AimitColors.TerminalSurface, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 5.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "CALLS (CE)",
            modifier = Modifier.weight(1.3f),
            fontFamily = monoFont,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = AimitColors.EmeraldBull,
            textAlign = TextAlign.Center,
          )
          Text(
            text = "STRIKE",
            modifier = Modifier.weight(0.9f),
            fontFamily = monoFont,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = AimitColors.TextPrimary,
            textAlign = TextAlign.Center,
          )
          Text(
            text = "PUTS (PE)",
            modifier = Modifier.weight(1.3f),
            fontFamily = monoFont,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = AimitColors.CrimsonBear,
            textAlign = TextAlign.Center,
          )
        }

        // Strike Rows
        LazyColumn(
          modifier = Modifier.weight(1f),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          items(chainState.strikes, key = { it.strike }) { row ->
            StrikeRowItem(
              row = row,
              onSelectCall = {
                onSelectOptionTrade(
                  row.callToken,
                  row.callTradingSymbol,
                  TradeSide.BUY,
                  row.callLtp,
                  row.strike,
                  "CE",
                )
              },
              onSelectPut = {
                onSelectOptionTrade(
                  row.putToken,
                  row.putTradingSymbol,
                  TradeSide.BUY,
                  row.putLtp,
                  row.strike,
                  "PE",
                )
              },
            )
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) {
        Text("Close", color = AimitColors.CyanAccent)
      }
    },
  )
}

@Composable
private fun StrikeRowItem(
  row: OptionChainStrikeRow,
  onSelectCall: () -> Unit,
  onSelectPut: () -> Unit,
) {
  val monoFont = LocalMonoFontFamily.current
  val isAtm = row.isAtm

  val rowBackground =
    if (isAtm) AimitColors.CyanAccent.copy(alpha = 0.12f)
    else AimitColors.ObsidianVoid.copy(alpha = 0.5f)

  val borderStroke =
    if (isAtm) BorderStroke(1.dp, AimitColors.CyanAccent.copy(alpha = 0.6f))
    else BorderStroke(1.dp, AimitColors.TerminalBorder.copy(alpha = 0.4f))

  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(4.dp),
    color = rowBackground,
    border = borderStroke,
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      // Calls side
      Row(
        modifier = Modifier.weight(1.3f).clickable(onClick = onSelectCall),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column {
          Text(
            text = "Δ${row.callDelta} • IV ${row.callIv}%",
            fontFamily = monoFont,
            fontSize = 8.sp,
            color = AimitColors.TextMuted,
          )
          Text(
            text = "₹${row.callLtp}",
            fontFamily = monoFont,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = AimitColors.EmeraldBull,
          )
        }
        Box(
          modifier = Modifier.clip(RoundedCornerShape(3.dp))
            .background(AimitColors.EmeraldBull.copy(alpha = 0.18f))
            .border(1.dp, AimitColors.EmeraldBull.copy(alpha = 0.5f), RoundedCornerShape(3.dp))
            .padding(horizontal = 5.dp, vertical = 2.dp),
        ) {
          Text(
            text = "BUY CE",
            fontFamily = monoFont,
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            color = AimitColors.EmeraldBull,
          )
        }
      }

      // Strike center
      Column(
        modifier = Modifier.weight(0.9f),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        if (isAtm) {
          Text(
            text = "ATM",
            fontFamily = monoFont,
            fontSize = 7.sp,
            fontWeight = FontWeight.ExtraBold,
            color = AimitColors.CyanAccent,
          )
        }
        Text(
          text = row.strike.toInt().toString(),
          fontFamily = monoFont,
          fontSize = 12.sp,
          fontWeight = FontWeight.ExtraBold,
          color = if (isAtm) AimitColors.CyanAccent else AimitColors.TextPrimary,
        )
      }

      // Puts side
      Row(
        modifier = Modifier.weight(1.3f).clickable(onClick = onSelectPut),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Box(
          modifier = Modifier.clip(RoundedCornerShape(3.dp))
            .background(AimitColors.CrimsonBear.copy(alpha = 0.18f))
            .border(1.dp, AimitColors.CrimsonBear.copy(alpha = 0.5f), RoundedCornerShape(3.dp))
            .padding(horizontal = 5.dp, vertical = 2.dp),
        ) {
          Text(
            text = "BUY PE",
            fontFamily = monoFont,
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            color = AimitColors.CrimsonBear,
          )
        }
        Column(horizontalAlignment = Alignment.End) {
          Text(
            text = "Δ${row.putDelta} • IV ${row.putIv}%",
            fontFamily = monoFont,
            fontSize = 8.sp,
            color = AimitColors.TextMuted,
          )
          Text(
            text = "₹${row.putLtp}",
            fontFamily = monoFont,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = AimitColors.CrimsonBear,
          )
        }
      }
    }
  }
}
