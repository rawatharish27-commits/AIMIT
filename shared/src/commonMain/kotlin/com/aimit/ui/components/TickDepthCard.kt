package com.aimit.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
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
import com.aimit.domain.model.LiveQuoteState
import com.aimit.domain.model.TickTapeEntry
import com.aimit.network.IstDateTimeUtil
import com.aimit.network.RateLimiterSnapshot
import com.aimit.ui.theme.AimitColors
import com.aimit.ui.theme.LocalMonoFontFamily
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun TickDepthCard(
  liveQuote: LiveQuoteState?,
  recentTicks: List<TickTapeEntry>,
  rateLimiter: RateLimiterSnapshot,
  hasJwtSession: Boolean,
  onFetchRestQuote: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val monoFont = LocalMonoFontFamily.current

  Surface(
    modifier = modifier.fillMaxWidth().testTag("tick_depth_card"),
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
        Column {
          Text(
            text = "TICK-BY-TICK & MARKET DEPTH (MODE 3)",
            style = MaterialTheme.typography.labelMedium,
            color = AimitColors.CyanAccent,
          )
          Text(
            text =
              "API Rate: ${rateLimiter.totalRequests} reqs • Throttled: ${rateLimiter.throttledCount} • 403s: ${rateLimiter.rateLimit403Count}",
            fontFamily = monoFont,
            fontSize = 10.sp,
            color = AimitColors.TextMuted,
          )
        }

        if (hasJwtSession) {
          OutlinedButton(
            onClick = onFetchRestQuote,
            modifier = Modifier.height(34.dp).testTag("fetch_rest_quote_button"),
            border = BorderStroke(1.dp, AimitColors.CyanAccent.copy(alpha = 0.5f)),
          ) {
            Text(
              text = "REST Quote",
              fontFamily = monoFont,
              fontSize = 10.sp,
              color = AimitColors.CyanAccent,
            )
          }
        }
      }

      if (liveQuote == null) {
        Text(
          text =
            "Awaiting SmartStream WebSocket v2 binary packets or tap REST Quote after login to inspect Mode-3 Snap Quote, OI, Circuit Limits, and Best 5 Depth.",
          style = MaterialTheme.typography.bodySmall,
          color = AimitColors.TextSecondary,
        )
      } else {
        // Key quote stats strip
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .background(AimitColors.ObsidianVoid, RoundedCornerShape(8.dp))
              .border(1.dp, AimitColors.TerminalBorder, RoundedCornerShape(8.dp))
              .padding(horizontal = 10.dp, vertical = 8.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          MetricMini("ATP", formatNum(liveQuote.averageTradedPrice))
          MetricMini("VOL", liveQuote.volumeForDay.toString())
          MetricMini("OI", liveQuote.openInterest.toString())
          MetricMini("UC/LC", "${formatNum(liveQuote.upperCircuit)}/${formatNum(liveQuote.lowerCircuit)}")
        }

        // Best 5 Buy vs Sell Depth
        if (liveQuote.bestFiveBuy.isNotEmpty() || liveQuote.bestFiveSell.isNotEmpty()) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Column(
              modifier =
                Modifier.weight(1f)
                  .background(AimitColors.EmeraldBull.copy(alpha = 0.06f), RoundedCornerShape(8.dp))
                  .border(1.dp, AimitColors.EmeraldBull.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                  .padding(8.dp),
              verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
              Text(
                text = "BID (QTY • PRICE)",
                fontFamily = monoFont,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = AimitColors.EmeraldBull,
              )
              liveQuote.bestFiveBuy.take(5).forEach { lvl ->
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Text(
                    text = "${lvl.quantity} (${lvl.orders})",
                    fontFamily = monoFont,
                    fontSize = 10.sp,
                    color = AimitColors.TextSecondary,
                  )
                  Text(
                    text = formatNum(lvl.price),
                    fontFamily = monoFont,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AimitColors.EmeraldBull,
                  )
                }
              }
            }

            Column(
              modifier =
                Modifier.weight(1f)
                  .background(AimitColors.CrimsonBear.copy(alpha = 0.06f), RoundedCornerShape(8.dp))
                  .border(1.dp, AimitColors.CrimsonBear.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                  .padding(8.dp),
              verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
              Text(
                text = "ASK (PRICE • QTY)",
                fontFamily = monoFont,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = AimitColors.CrimsonBear,
              )
              liveQuote.bestFiveSell.take(5).forEach { lvl ->
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Text(
                    text = formatNum(lvl.price),
                    fontFamily = monoFont,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AimitColors.CrimsonBear,
                  )
                  Text(
                    text = "${lvl.quantity} (${lvl.orders})",
                    fontFamily = monoFont,
                    fontSize = 10.sp,
                    color = AimitColors.TextSecondary,
                  )
                }
              }
            }
          }
        }

        // Tick-by-tick tape
        if (recentTicks.isNotEmpty()) {
          HorizontalDivider(color = AimitColors.TerminalBorder.copy(alpha = 0.5f))
          Text(
            text = "LIVE TICK TAPE (SEQ • TIME • LTP • LTQ)",
            fontFamily = monoFont,
            fontSize = 9.sp,
            color = AimitColors.TextMuted,
          )
          Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            recentTicks.take(5).forEach { tick ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = "#${tick.sequenceNumber} • ${IstDateTimeUtil.formatIstTimeShort(tick.timestampMs)}",
                  fontFamily = monoFont,
                  fontSize = 10.sp,
                  color = AimitColors.TextSecondary,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                  text = "₹${formatNum(tick.ltp)}  (Qty ${tick.ltq})",
                  fontFamily = monoFont,
                  fontSize = 10.sp,
                  fontWeight = FontWeight.SemiBold,
                  color = AimitColors.TextPrimary,
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun MetricMini(label: String, value: String) {
  val monoFont = LocalMonoFontFamily.current
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(
      text = label,
      fontFamily = monoFont,
      fontSize = 9.sp,
      color = AimitColors.TextMuted,
    )
    Text(
      text = value,
      fontFamily = monoFont,
      fontSize = 11.sp,
      fontWeight = FontWeight.Bold,
      color = AimitColors.TextPrimary,
    )
  }
}

private fun formatNum(value: Double): String {
  val rounded = (value * 100.0).roundToInt() / 100.0
  val whole = rounded.toLong()
  val frac = abs(((rounded - whole) * 100.0).roundToInt()).toString().padStart(2, '0')
  return "$whole.$frac"
}
