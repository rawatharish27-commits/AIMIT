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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aimit.domain.model.DashboardUiState
import com.aimit.network.SmartApiPositionItem
import com.aimit.ui.theme.AimitColors
import com.aimit.ui.theme.LocalMonoFontFamily
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun PortfolioScreen(
  uiState: DashboardUiState,
  onVerifyConnectivity: () -> Unit,
  onRefreshJwt: () -> Unit,
  onLogout: () -> Unit,
  onRefreshPortfolio: () -> Unit,
  onConvertPosition: (SmartApiPositionItem, String) -> Unit,
  onOpenCredentials: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val monoFont = LocalMonoFontFamily.current
  val s = uiState.settings
  val diag = uiState.connectivity
  val portfolio = uiState.portfolio
  val rate = uiState.rateLimiter

  Column(
    modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    // 1. Angel One SmartAPI Connectivity, JWT / Bearer / Feed Token Diagnostics
    Surface(
      modifier = Modifier.fillMaxWidth().testTag("smartapi_connectivity_card"),
      shape = MaterialTheme.shapes.medium,
      color = AimitColors.TerminalSurface,
      border =
        BorderStroke(
          1.dp,
          if (diag.isSessionVerified) AimitColors.EmeraldBull.copy(alpha = 0.55f)
          else AimitColors.TerminalBorder,
        ),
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
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
              imageVector = if (diag.isSessionVerified) Icons.Outlined.CheckCircle else Icons.Outlined.VerifiedUser,
              contentDescription = null,
              tint = if (diag.isSessionVerified) AimitColors.EmeraldBull else AimitColors.CyanAccent,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = "Angel One SmartAPI v2 Diagnostics",
              style = MaterialTheme.typography.titleMedium,
              color = AimitColors.TextPrimary,
            )
          }

          Box(
            modifier =
              Modifier.background(
                  color =
                    if (s.hasJwtSession) AimitColors.EmeraldBull.copy(alpha = 0.14f)
                    else AimitColors.CrimsonBear.copy(alpha = 0.14f),
                  shape = RoundedCornerShape(6.dp),
                )
                .padding(horizontal = 8.dp, vertical = 3.dp)
          ) {
            Text(
              text = if (s.hasJwtSession) "JWT ACTIVE" else "DISCONNECTED",
              fontFamily = monoFont,
              fontSize = 10.sp,
              fontWeight = FontWeight.Bold,
              color = if (s.hasJwtSession) AimitColors.EmeraldBull else AimitColors.CrimsonBear,
            )
          }
        }

        Column(
          modifier =
            Modifier.fillMaxWidth()
              .background(AimitColors.ObsidianVoid, RoundedCornerShape(8.dp))
              .border(1.dp, AimitColors.TerminalBorder, RoundedCornerShape(8.dp))
              .padding(10.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          DiagLine("Account", if (s.clientCode.isBlank()) "Not Configured" else "${s.clientCode} (${diag.profile?.name ?: "Unverified"})")
          DiagLine("Bearer JWT", if (s.hasJwtSession) "Bearer ${s.jwtTokenPreview}" else "Missing")
          DiagLine("Refresh / Feed", "Refresh: ${if (s.hasRefreshToken) "OK" else "No"} • Feed: ${if (s.hasFeedToken) "OK" else "No"}")
          DiagLine("WebSocket v2", "${s.feedStatus.label} • Ticks: ${diag.totalTicksReceived}")
          DiagLine("Rate Limiter", "${rate.totalRequests} calls • Throttled: ${rate.throttledCount} • 403s: ${rate.rateLimit403Count}")
          diag.profile?.let { prof ->
            DiagLine("Exchanges", prof.exchanges.joinToString(", "))
          }
          Text(
            text = diag.lastCheckMessage,
            fontFamily = monoFont,
            fontSize = 10.sp,
            color = if (diag.isSessionVerified) AimitColors.EmeraldBull else AimitColors.AmberWait,
          )
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          if (!s.hasJwtSession) {
            Button(
              onClick = onOpenCredentials,
              modifier = Modifier.weight(1f).testTag("connect_angel_portfolio_button"),
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = AimitColors.CyanAccent,
                  contentColor = AimitColors.ObsidianVoid,
                ),
            ) {
              Text("Connect Angel One Account", fontWeight = FontWeight.Bold)
            }
          } else {
            OutlinedButton(
              onClick = onVerifyConnectivity,
              modifier = Modifier.weight(1f).testTag("verify_connectivity_button"),
              border = BorderStroke(1.dp, AimitColors.CyanAccent.copy(alpha = 0.55f)),
            ) {
              Text("Verify Profile", fontSize = 11.sp, color = AimitColors.CyanAccent)
            }
            OutlinedButton(
              onClick = onRefreshJwt,
              modifier = Modifier.weight(1f).testTag("refresh_jwt_button"),
            ) {
              Text("Refresh JWT", fontSize = 11.sp, color = AimitColors.TextPrimary)
            }
            OutlinedButton(
              onClick = onLogout,
              modifier = Modifier.weight(0.8f).testTag("logout_smartapi_button"),
              border = BorderStroke(1.dp, AimitColors.CrimsonBear.copy(alpha = 0.5f)),
            ) {
              Text("Logout", fontSize = 11.sp, color = AimitColors.CrimsonBear)
            }
          }
        }
      }
    }

    // 2. RMS Funds & Margin Card
    Surface(
      modifier = Modifier.fillMaxWidth().testTag("rms_funds_card"),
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
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
              imageVector = Icons.Outlined.AccountBalance,
              contentDescription = null,
              tint = AimitColors.CyanAccent,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = "Portfolio, Funds & RMS",
              style = MaterialTheme.typography.titleMedium,
              color = AimitColors.TextPrimary,
            )
          }
          IconButton(onClick = onRefreshPortfolio, enabled = s.hasJwtSession && !portfolio.isLoading) {
            if (portfolio.isLoading) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), color = AimitColors.CyanAccent, strokeWidth = 2.dp)
            } else {
              Icon(imageVector = Icons.Outlined.Refresh, contentDescription = "Sync Portfolio", tint = AimitColors.CyanAccent)
            }
          }
        }

        val rms = portfolio.rms
        if (rms == null) {
          Text(
            text = portfolio.statusMessage ?: "Connect Angel One and tap refresh to load live RMS funds, Holdings, and Positions.",
            style = MaterialTheme.typography.bodySmall,
            color = AimitColors.TextSecondary,
          )
        } else {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            FundCell("Net Margin", "₹${rms.net}")
            FundCell("Available Cash", "₹${rms.availablecash}")
            FundCell("Collateral", "₹${rms.collateral}")
            FundCell("Utilised Span", "₹${rms.utilisedspan}")
          }
        }

        // Holdings
        HorizontalDivider(color = AimitColors.TerminalBorder)
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = "Demat Holdings (${portfolio.holdings.size})",
            style = MaterialTheme.typography.titleSmall,
            color = AimitColors.TextPrimary,
          )
          portfolio.totalHoldingSummary?.let { tot ->
            Text(
              text = "Val ₹${formatMoney(tot.totalholdingvalue)} • P&L ₹${formatMoney(tot.totalprofitandloss)}",
              fontFamily = monoFont,
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              color = if (tot.totalprofitandloss >= 0) AimitColors.EmeraldBull else AimitColors.CrimsonBear,
            )
          }
        }

        if (portfolio.holdings.isEmpty()) {
          Text("No demat holdings loaded.", style = MaterialTheme.typography.bodySmall, color = AimitColors.TextMuted)
        } else {
          portfolio.holdings.take(15).forEach { h ->
            Row(
              modifier =
                Modifier.fillMaxWidth()
                  .background(AimitColors.ObsidianVoid, RoundedCornerShape(8.dp))
                  .border(1.dp, AimitColors.TerminalBorder, RoundedCornerShape(8.dp))
                  .padding(10.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column {
                Text(h.tradingsymbol, fontFamily = monoFont, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = AimitColors.TextPrimary)
                Text("Qty ${h.quantity} • Avg ₹${formatMoney(h.averageprice)} • LTP ₹${formatMoney(h.ltp)}", fontFamily = monoFont, fontSize = 10.sp, color = AimitColors.TextSecondary)
              }
              Column(horizontalAlignment = Alignment.End) {
                val pnlCol = if (h.profitandloss >= 0) AimitColors.EmeraldBull else AimitColors.CrimsonBear
                Text("${if (h.profitandloss >= 0) "+" else ""}₹${formatMoney(h.profitandloss)}", fontFamily = monoFont, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = pnlCol)
                Text("${formatMoney(h.pnlpercentage)}%", fontFamily = monoFont, fontSize = 10.sp, color = pnlCol)
              }
            }
          }
        }

        // Net Positions
        HorizontalDivider(color = AimitColors.TerminalBorder)
        Text(
          text = "Live Positions (${portfolio.positions.size})",
          style = MaterialTheme.typography.titleSmall,
          color = AimitColors.TextPrimary,
        )

        if (portfolio.positions.isEmpty()) {
          Text("No open intraday/carryforward positions.", style = MaterialTheme.typography.bodySmall, color = AimitColors.TextMuted)
        } else {
          portfolio.positions.take(15).forEach { pos ->
            val netQty = pos.netqty.toIntOrNull() ?: 0
            val pnlVal = pos.pnl.toDoubleOrNull() ?: 0.0
            val pnlCol = if (pnlVal >= 0.0) AimitColors.EmeraldBull else AimitColors.CrimsonBear
            Row(
              modifier =
                Modifier.fillMaxWidth()
                  .background(AimitColors.ObsidianVoid, RoundedCornerShape(8.dp))
                  .border(1.dp, AimitColors.TerminalBorder, RoundedCornerShape(8.dp))
                  .padding(10.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text("${pos.tradingsymbol} (${pos.producttype})", fontFamily = monoFont, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AimitColors.TextPrimary)
                Text("NetQty $netQty • Avg ₹${pos.avgnetprice} • LTP ₹${pos.ltp}", fontFamily = monoFont, fontSize = 10.sp, color = AimitColors.TextSecondary)
              }
              Column(horizontalAlignment = Alignment.End) {
                Text("₹${pos.pnl}", fontFamily = monoFont, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = pnlCol)
                if (netQty != 0) {
                  val targetProduct = if (pos.producttype.equals("INTRADAY", true)) "DELIVERY" else "INTRADAY"
                  OutlinedButton(
                    onClick = { onConvertPosition(pos, targetProduct) },
                    modifier = Modifier.height(28.dp),
                  ) {
                    Text("To $targetProduct", fontSize = 9.sp, color = AimitColors.CyanAccent)
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun DiagLine(label: String, value: String) {
  val monoFont = LocalMonoFontFamily.current
  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(text = label, fontFamily = monoFont, fontSize = 10.sp, color = AimitColors.TextMuted)
    Text(text = value, fontFamily = monoFont, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = AimitColors.TextPrimary)
  }
}

@Composable
private fun FundCell(label: String, value: String) {
  val monoFont = LocalMonoFontFamily.current
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(value, fontFamily = monoFont, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AimitColors.TextPrimary)
    Text(label, style = MaterialTheme.typography.labelSmall, color = AimitColors.TextMuted)
  }
}

private fun formatMoney(value: Double): String {
  val scaled = (value * 100.0).roundToInt() / 100.0
  val whole = scaled.toLong()
  val frac = abs(((scaled - whole) * 100.0).roundToInt()).toString().padStart(2, '0')
  return "$whole.$frac"
}
