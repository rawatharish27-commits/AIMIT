package com.aimit.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aimit.domain.model.ResearchSignalAction
import com.aimit.smc.ResearchSignal
import com.aimit.ui.theme.AimitColors
import com.aimit.ui.theme.LocalMonoFontFamily
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun AiTradePromptBanner(
  latestSignal: ResearchSignal?,
  dismissedSignalId: String?,
  onTakeAiTrade: (signal: ResearchSignal) -> Unit,
  onDismiss: (signalId: String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val monoFont = LocalMonoFontFamily.current
  val show =
    latestSignal != null &&
      latestSignal.action != ResearchSignalAction.WAIT &&
      latestSignal.signalId != dismissedSignalId

  AnimatedVisibility(visible = show, modifier = modifier.fillMaxWidth()) {
    if (latestSignal != null) {
      val signalColor =
        if (latestSignal.action == ResearchSignalAction.BUY) AimitColors.EmeraldBull else AimitColors.CrimsonBear
      val det = latestSignal.detectorState
      val slText = latestSignal.stopLoss?.let { " • SL ${formatPrice(it)}" } ?: ""
      val tp1Text = (latestSignal.slTargetPlan?.target1 ?: det?.tp1)?.let { " • TP1 ${formatPrice(it)}" } ?: ""
      val tp2Text = latestSignal.targetPrice?.let { " • TP2 ${formatPrice(it)}" } ?: ""
      val obText =
        if (det?.entryZoneLow != null && det.entryZoneHigh != null) {
          " • OB [${formatPrice(det.entryZoneLow)}–${formatPrice(det.entryZoneHigh)}]"
        } else ""
      val overlapTag = if (det?.obFvgOverlap == true) " • OB+FVG" else ""

      Surface(
        modifier = Modifier.fillMaxWidth().testTag("ai_trade_prompt_banner"),
        shape = RoundedCornerShape(12.dp),
        color = AimitColors.TerminalSurfaceElevated,
        border = BorderStroke(1.2.dp, signalColor.copy(alpha = 0.65f)),
      ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Box(
                modifier =
                  Modifier.background(signalColor.copy(alpha = 0.18f), RoundedCornerShape(6.dp))
                    .border(1.dp, signalColor.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
              ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = signalColor,
                    modifier = Modifier.size(14.dp),
                  )
                  Spacer(modifier = Modifier.width(5.dp))
                  Text(
                    text = "BIG-MOVE ${latestSignal.action.label} (${latestSignal.confidencePct}%$overlapTag)",
                    fontFamily = monoFont,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = signalColor,
                  )
                }
              }
            }

            IconButton(
              onClick = { onDismiss(latestSignal.signalId) },
              modifier = Modifier.size(28.dp).testTag("dismiss_ai_prompt_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "Dismiss",
                tint = AimitColors.TextMuted,
                modifier = Modifier.size(16.dp),
              )
            }
          }

          Spacer(modifier = Modifier.height(8.dp))

          Text(
            text = "${latestSignal.symbol} ${latestSignal.timeframe}$obText$slText$tp1Text$tp2Text",
            fontFamily = monoFont,
            fontSize = 11.sp,
            color = AimitColors.TextPrimary,
          )
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = latestSignal.rationale,
            style = MaterialTheme.typography.bodySmall,
            color = AimitColors.TextSecondary,
          )

          Spacer(modifier = Modifier.height(10.dp))

          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Button(
              onClick = { onTakeAiTrade(latestSignal) },
              colors = ButtonDefaults.buttonColors(containerColor = signalColor, contentColor = Color.White),
              modifier = Modifier.testTag("execute_ai_trade_button"),
            ) {
              Text("Execute ${latestSignal.action.label} → Order Window", fontWeight = FontWeight.Bold)
            }
          }
        }
      }
    }
  }
}

private fun formatPrice(value: Double): String {
  val rounded = (value * 100.0).roundToInt() / 100.0
  val whole = rounded.toLong()
  val frac = abs(((rounded - whole) * 100.0).roundToInt()).toString().padStart(2, '0')
  return "$whole.$frac"
}
