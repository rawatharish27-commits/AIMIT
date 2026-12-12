package com.aimit.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.TrendingDown
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aimit.domain.model.DatabaseMetrics
import com.aimit.domain.model.ResearchResultState
import com.aimit.domain.model.ResearchSignalAction
import com.aimit.ui.theme.AimitColors
import com.aimit.ui.theme.LocalMonoFontFamily
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun ResearchResultCard(
  researchResult: ResearchResultState,
  metrics: DatabaseMetrics,
  isDatabaseReady: Boolean,
  modifier: Modifier = Modifier,
) {
  val monoFont = LocalMonoFontFamily.current
  val signalColor =
    when (researchResult.action) {
      ResearchSignalAction.BUY -> AimitColors.EmeraldBull
      ResearchSignalAction.SELL -> AimitColors.CrimsonBear
      ResearchSignalAction.WAIT -> AimitColors.AmberWait
    }
  val signalIcon =
    when (researchResult.action) {
      ResearchSignalAction.BUY -> Icons.AutoMirrored.Outlined.TrendingUp
      ResearchSignalAction.SELL -> Icons.AutoMirrored.Outlined.TrendingDown
      ResearchSignalAction.WAIT -> Icons.Outlined.HourglassTop
    }

  Surface(
    modifier = modifier.fillMaxWidth().testTag("research_result_card"),
    shape = MaterialTheme.shapes.medium,
    color = AimitColors.TerminalSurface,
    border = BorderStroke(1.dp, signalColor.copy(alpha = 0.42f)),
  ) {
    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            imageVector = signalIcon,
            contentDescription = "Research Result",
            tint = signalColor,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = "Research Result",
            style = MaterialTheme.typography.titleMedium,
            color = AimitColors.TextPrimary,
          )
        }

        Row(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (researchResult.activeAgentsCount > 0) {
            Box(
              modifier =
                Modifier.background(
                    color = AimitColors.CyanAccent.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(6.dp),
                  )
                  .border(
                    width = 1.dp,
                    color = AimitColors.CyanAccent.copy(alpha = 0.35f),
                    shape = RoundedCornerShape(6.dp),
                  )
                  .padding(horizontal = 7.dp, vertical = 4.dp)
            ) {
              Text(
                text = "${researchResult.activeAgentsCount}/7 AGENTS",
                fontFamily = monoFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = AimitColors.CyanAccent,
              )
            }
          }

          Row(
            modifier =
              Modifier.background(
                  color = AimitColors.TerminalSurfaceElevated,
                  shape = RoundedCornerShape(6.dp),
                )
                .border(
                  width = 1.dp,
                  color = AimitColors.TerminalBorder,
                  shape = RoundedCornerShape(6.dp),
                )
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = Icons.Outlined.Storage,
              contentDescription = "SQLDelight Database Status",
              tint = if (isDatabaseReady) AimitColors.EmeraldBull else AimitColors.TextMuted,
              modifier = Modifier.size(12.dp),
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
              text = if (isDatabaseReady) "SQLITE READY" else "INIT DB",
              fontFamily = monoFont,
              fontSize = 10.sp,
              fontWeight = FontWeight.SemiBold,
              color = if (isDatabaseReady) AimitColors.EmeraldBull else AimitColors.TextMuted,
            )
          }
        }
      }

      Spacer(modifier = Modifier.height(14.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          Box(
            modifier =
              Modifier.background(
                  color = signalColor.copy(alpha = 0.15f),
                  shape = RoundedCornerShape(10.dp),
                )
                .border(
                  width = 1.dp,
                  color = signalColor.copy(alpha = 0.65f),
                  shape = RoundedCornerShape(10.dp),
                )
                .padding(horizontal = 18.dp, vertical = 10.dp)
                .testTag("research_signal_badge"),
            contentAlignment = Alignment.Center,
          ) {
            Text(
              text = researchResult.headline,
              fontFamily = monoFont,
              fontSize = 20.sp,
              fontWeight = FontWeight.ExtraBold,
              letterSpacing = 1.5.sp,
              color = signalColor,
            )
          }
          if (researchResult.confidencePct > 0) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text = "${researchResult.confidencePct}% CONF",
              fontFamily = monoFont,
              fontSize = 10.sp,
              fontWeight = FontWeight.Bold,
              color = signalColor,
              modifier = Modifier.testTag("research_confidence_text"),
            )
          }
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
          if (researchResult.activeAgentsCount > 0) {
            Row(
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = researchResult.regimeLabel.uppercase(),
                fontFamily = monoFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = AimitColors.CyanAccent,
              )
              Text(
                text =
                  "• BULL ${formatScore(researchResult.bullishScore)} / BEAR ${formatScore(researchResult.bearishScore)}",
                fontFamily = monoFont,
                fontSize = 10.sp,
                color = AimitColors.TextMuted,
              )
            }
          }

          Text(
            text = researchResult.summary,
            style = MaterialTheme.typography.bodyMedium,
            color = AimitColors.TextSecondary,
          )
        }
      }

      val totalScore = researchResult.bullishScore + researchResult.bearishScore
      if (totalScore > 0.0) {
        Spacer(modifier = Modifier.height(12.dp))
        val bullFraction = (researchResult.bullishScore / totalScore).toFloat().coerceIn(0.05f, 0.95f)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(
            modifier =
              Modifier.fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(AimitColors.CrimsonBear.copy(alpha = 0.55f))
          ) {
            Box(
              modifier =
                Modifier.fillMaxWidth(bullFraction)
                  .fillMaxHeight()
                  .background(AimitColors.EmeraldBull.copy(alpha = 0.85f))
            )
          }
          if (researchResult.conflictSummary.isNotBlank()) {
            Text(
              text = researchResult.conflictSummary,
              fontFamily = monoFont,
              fontSize = 10.sp,
              color = AimitColors.TextMuted,
            )
          }
        }
      }

      if (
        researchResult.action != ResearchSignalAction.WAIT &&
          researchResult.entryPrice != null &&
          researchResult.stopLoss != null &&
          researchResult.targetPrice != null
      ) {
        Spacer(modifier = Modifier.height(12.dp))
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .background(AimitColors.ObsidianVoid.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
              .border(1.dp, signalColor.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
              .padding(horizontal = 12.dp, vertical = 8.dp)
              .testTag("research_trade_plan_strip"),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          TradeLevelItem(
            label = "ENTRY",
            value = formatSignalPrice(researchResult.entryPrice),
            color = AimitColors.TextPrimary,
          )
          TradeLevelItem(
            label = "STOP LOSS",
            value = formatSignalPrice(researchResult.stopLoss),
            color = AimitColors.CrimsonBear,
          )
          TradeLevelItem(
            label = "TARGET (1:2)",
            value = formatSignalPrice(researchResult.targetPrice),
            color = AimitColors.EmeraldBull,
          )
        }
      }

      Spacer(modifier = Modifier.height(14.dp))
      HorizontalDivider(color = AimitColors.TerminalBorder)
      Spacer(modifier = Modifier.height(10.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        DbMetricPill(label = "Instruments", value = metrics.instrumentsCount.toString())
        DbMetricPill(label = "Candles", value = metrics.candlesCount.toString())
        DbMetricPill(label = "Agents", value = metrics.agentResultsCount.toString())
        DbMetricPill(label = "Signals", value = metrics.researchSignalsCount.toString())
        DbMetricPill(label = "Orders", value = metrics.ordersCount.toString())
      }
    }
  }
}

@Composable
private fun TradeLevelItem(
  label: String,
  value: String,
  color: androidx.compose.ui.graphics.Color,
) {
  val monoFont = LocalMonoFontFamily.current
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(
      text = label,
      fontFamily = monoFont,
      fontSize = 9.sp,
      fontWeight = FontWeight.SemiBold,
      color = AimitColors.TextMuted,
    )
    Text(
      text = value,
      fontFamily = monoFont,
      fontSize = 12.sp,
      fontWeight = FontWeight.Bold,
      color = color,
    )
  }
}

@Composable
private fun DbMetricPill(label: String, value: String) {
  val monoFont = LocalMonoFontFamily.current
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(
      text = value,
      fontFamily = monoFont,
      fontSize = 13.sp,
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

private fun formatScore(score: Double): String {
  val rounded = (score * 10.0).roundToInt() / 10.0
  val whole = rounded.toLong()
  val tenths = abs(((rounded - whole) * 10.0).roundToInt())
  return "$whole.$tenths"
}

private fun formatSignalPrice(value: Double): String {
  val rounded = (value * 100.0).roundToInt() / 100.0
  val whole = rounded.toLong()
  val frac = abs(((rounded - whole) * 100.0).roundToInt()).toString().padStart(2, '0')
  return "$whole.$frac"
}
