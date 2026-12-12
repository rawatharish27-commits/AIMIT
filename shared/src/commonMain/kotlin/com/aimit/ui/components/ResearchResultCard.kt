package com.aimit.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import com.aimit.domain.model.DatabaseMetrics
import com.aimit.domain.model.ResearchResultState
import com.aimit.domain.model.ResearchSignalAction
import com.aimit.smc.DetectorStage
import com.aimit.smc.OptionsTradePlan
import com.aimit.smc.ResearchSignal
import com.aimit.smc.StrategyChecklist
import com.aimit.ui.theme.AimitColors
import com.aimit.ui.theme.LocalMonoFontFamily
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)

@Composable
fun ResearchResultCard(
  researchResult: ResearchResultState,
  metrics: DatabaseMetrics,
  isDatabaseReady: Boolean,
  latestSignal: ResearchSignal? = null,
  onExecuteSignalClick: (() -> Unit)? = null,
  onExecuteOptionClick: ((OptionsTradePlan) -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  val monoFont = LocalMonoFontFamily.current
  val det = researchResult.detectorState ?: latestSignal?.detectorState
  val signalColor =
    when {
      researchResult.action == ResearchSignalAction.BUY -> AimitColors.EmeraldBull
      researchResult.action == ResearchSignalAction.SELL -> AimitColors.CrimsonBear
      det?.stage == DetectorStage.ARMED -> AimitColors.CyanAccent
      det?.isDailyLocked == true -> AimitColors.CrimsonBear
      else -> AimitColors.AmberWait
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

      // Big-Move Strategy Checkpoints (7/7) & Daily Discipline / TickCVD Bar
      if (det != null) {
        Spacer(modifier = Modifier.height(12.dp))
        BigMoveChecklistStrip(
          checklist = det.checklist,
          stage = det.stage,
          signalsToday = det.signalsToday,
          maxSignalsPerDay = det.maxSignalsPerDay,
          consecSl = det.consecSl,
          maxConsecSl = det.maxConsecSl,
          isDailyLocked = det.isDailyLocked,
          cvdCoveragePct = det.cvdCoveragePct,
          cvdZ = det.cvdZ,
          obFvgOverlap = det.obFvgOverlap,
        )
      }

      val plan = latestSignal?.slTargetPlan
      val isArmedOrLive =
        (researchResult.action != ResearchSignalAction.WAIT &&
          researchResult.entryPrice != null &&
          researchResult.stopLoss != null &&
          researchResult.targetPrice != null) ||
          (det != null &&
            det.stage == DetectorStage.ARMED &&
            det.entryZoneLow != null &&
            det.entryZoneHigh != null &&
            det.stopLoss != null)
      if (isArmedOrLive) {
        val displayEntry =
          if (researchResult.action != ResearchSignalAction.WAIT && researchResult.entryPrice != null) {
            formatSignalPrice(researchResult.entryPrice)
          } else if (det?.entryZoneLow != null && det.entryZoneHigh != null) {
            "${formatSignalPrice(det.entryZoneLow)}–${formatSignalPrice(det.entryZoneHigh)}"
          } else "--"
        val displaySl = researchResult.stopLoss ?: det?.stopLoss ?: 0.0
        val displayTp1 = plan?.target1 ?: det?.tp1
        val displayTp2 = researchResult.targetPrice ?: plan?.target2 ?: det?.tp2
        val headerTag =
          when {
            det?.stage == DetectorStage.ARMED ->
              "ARMED ${det.direction?.label ?: ""} • WAITING OB RETEST${if (det.obFvgOverlap) " + FVG" else ""}"
            det?.stage == DetectorStage.TAKE_PROFIT_WARNING ->
              "TP1 HIT • SL AT BREAKEVEN (${formatSignalPrice(displaySl)})"
            plan != null -> plan.setupPatternTag.uppercase()
            else -> "BIG-MOVE OB RETEST PLAN"
          }
        Spacer(modifier = Modifier.height(12.dp))
        Column(
          modifier =
            Modifier.fillMaxWidth()
              .background(AimitColors.ObsidianVoid.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
              .border(1.dp, signalColor.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
              .padding(horizontal = 12.dp, vertical = 8.dp)
              .testTag("research_trade_plan_strip"),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = headerTag,
              fontFamily = monoFont,
              fontSize = 9.sp,
              fontWeight = FontWeight.Bold,
              color = if (det?.stage == DetectorStage.ARMED) AimitColors.CyanAccent else AimitColors.AmberWait,
              modifier = Modifier.weight(1f),
            )
            Text(
              text = "R:R 1:${formatScore(plan?.riskRewardRatio ?: det?.riskReward ?: 3.0)}",
              fontFamily = monoFont,
              fontSize = 9.sp,
              fontWeight = FontWeight.Bold,
              color = AimitColors.CyanAccent,
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            TradeLevelItem(
              label = if (det?.stage == DetectorStage.ARMED) "OB ZONE" else "ENTRY",
              value = displayEntry,
              color = AimitColors.TextPrimary,
            )
            TradeLevelItem(
              label = if (det?.tp1Hit == true) "SL (BE)" else "STOP LOSS",
              value = formatSignalPrice(displaySl),
              color = AimitColors.CrimsonBear,
            )
            if (displayTp1 != null) {
              TradeLevelItem(
                label = "TP1 (1R→BE)",
                value = formatSignalPrice(displayTp1),
                color = AimitColors.EmeraldBull,
              )
            }
            if (displayTp2 != null) {
              TradeLevelItem(
                label = "TP2 (3R)",
                value = formatSignalPrice(displayTp2),
                color = AimitColors.EmeraldBull,
              )
            }
          }

          if (plan != null && plan.tpAnchorReason.isNotBlank()) {
            Text(
              text = "${plan.slAnchorReason} • ${plan.tpAnchorReason}",
              fontFamily = monoFont,
              fontSize = 9.sp,
              color = AimitColors.TextMuted,
            )
          }
        }

        if (researchResult.action != ResearchSignalAction.WAIT && onExecuteSignalClick != null) {
          Spacer(modifier = Modifier.height(10.dp))
          Button(
            onClick = onExecuteSignalClick,
            colors = ButtonDefaults.buttonColors(containerColor = signalColor, contentColor = Color.White),
            modifier = Modifier.fillMaxWidth().testTag("research_card_execute_button"),
          ) {
            Icon(imageVector = Icons.Outlined.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Execute ${researchResult.action.label} → Order Window", fontWeight = FontWeight.Bold)
          }
        }
      }

      // Options & Derivatives Analysis Section (Strike, Expiry, Greeks & Safety Gate)
      val optPlan = latestSignal?.optionsPlan
      if (optPlan != null) {
        Spacer(modifier = Modifier.height(10.dp))
        val optAccent = if (optPlan.isApprovedByAgents) AimitColors.CyanAccent else AimitColors.AmberWait
        Column(
          modifier =
            Modifier.fillMaxWidth()
              .background(AimitColors.ObsidianVoid.copy(alpha = 0.78f), RoundedCornerShape(8.dp))
              .border(1.dp, optAccent.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
              .padding(horizontal = 12.dp, vertical = 9.dp)
              .testTag("research_options_plan_card"),
          verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "OPTIONS ENGINE: ${optPlan.contractSymbol}",
              fontFamily = monoFont,
              fontSize = 10.sp,
              fontWeight = FontWeight.Bold,
              color = optAccent,
            )
            Text(
              text = if (optPlan.isApprovedByAgents) "APPROVED" else "GATED (HIGH RISK)",
              fontFamily = monoFont,
              fontSize = 9.sp,
              fontWeight = FontWeight.Bold,
              color = if (optPlan.isApprovedByAgents) AimitColors.EmeraldBull else AimitColors.AmberWait,
            )
          }
          Text(
            text = "Expiry ${optPlan.expiryLabel} • Prem ~₹${formatSignalPrice(optPlan.estimatedPremium)} • ${optPlan.pcrBias}",
            fontFamily = monoFont,
            fontSize = 9.sp,
            color = AimitColors.TextPrimary,
          )
          Text(
            text = "Greeks: Δ ${optPlan.delta} | Θ ${optPlan.thetaPerDay}/day | Γ ${optPlan.gamma} | ν ${optPlan.vega} | IV ${optPlan.impliedVolPct}%",
            fontFamily = monoFont,
            fontSize = 9.sp,
            color = AimitColors.TextSecondary,
          )
          if (optPlan.cautionNote.isNotBlank()) {
            Text(
              text = optPlan.cautionNote,
              fontFamily = monoFont,
              fontSize = 9.sp,
              color = if (optPlan.isApprovedByAgents) AimitColors.TextMuted else AimitColors.AmberWait,
            )
          }
          if (optPlan.isApprovedByAgents && onExecuteOptionClick != null) {
            Button(
              onClick = { onExecuteOptionClick(optPlan) },
              colors = ButtonDefaults.buttonColors(
                containerColor = AimitColors.CyanAccent,
                contentColor = AimitColors.ObsidianVoid,
              ),
              modifier = Modifier.fillMaxWidth().testTag("execute_option_button"),
            ) {
              Text(
                text = "Execute ${optPlan.optionRight} (${optPlan.contractSymbol}) → Order Window",
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
              )
            }
          }
        }
      }

      Spacer(modifier = Modifier.height(14.dp))
      HorizontalDivider(color = AimitColors.TerminalBorder)
      Spacer(modifier = Modifier.height(8.dp))

      if (metrics.selectedSymbolLabel.isNotBlank() || metrics.totalAllCandlesCount > 0L) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = "Scope: ${metrics.selectedSymbolLabel.ifBlank { "Selected" }}",
            fontFamily = monoFont,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            color = AimitColors.CyanAccent,
          )
          Text(
            text = "Total DB Candles: ${metrics.totalAllCandlesCount}",
            fontFamily = monoFont,
            fontSize = 9.sp,
            color = AimitColors.TextMuted,
          )
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        DbMetricPill(label = "Scrip Master", value = metrics.instrumentsCount.toString())
        DbMetricPill(label = "Sym Bars", value = metrics.candlesCount.toString())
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BigMoveChecklistStrip(
  checklist: StrategyChecklist,
  stage: DetectorStage,
  signalsToday: Int,
  maxSignalsPerDay: Int,
  consecSl: Int,
  maxConsecSl: Int,
  isDailyLocked: Boolean,
  cvdCoveragePct: Int,
  cvdZ: Double,
  obFvgOverlap: Boolean,
) {
  val monoFont = LocalMonoFontFamily.current
  val items =
    listOf(
      "Sweep" to checklist.sweep,
      "CHoCH" to checklist.structureBreak,
      "Disp" to checklist.displacement,
      "FVG" to checklist.fvg,
      "CVD" to checklist.cvd,
      "15m" to checklist.htfBias,
      "Sess" to checklist.session,
    )

  Column(
    modifier =
      Modifier.fillMaxWidth()
        .background(AimitColors.ObsidianVoid.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
        .border(1.dp, AimitColors.TerminalBorder, RoundedCornerShape(8.dp))
        .padding(horizontal = 10.dp, vertical = 8.dp)
        .testTag("big_move_checklist_strip"),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "BIG-MOVE 7-CHECK GATE (${checklist.passedCount}/7) • ${stage.label}",
        fontFamily = monoFont,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        color = if (checklist.allPassed) AimitColors.EmeraldBull else AimitColors.CyanAccent,
      )
      if (obFvgOverlap) {
        Text(
          text = "OB+FVG",
          fontFamily = monoFont,
          fontSize = 9.sp,
          fontWeight = FontWeight.Bold,
          color = AimitColors.AmberWait,
        )
      }
    }

    FlowRow(
      horizontalArrangement = Arrangement.spacedBy(5.dp),
      verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      items.forEach { (label, passed) ->
        val pillColor = if (passed) AimitColors.EmeraldBull else AimitColors.TextMuted
        Box(
          modifier =
            Modifier.background(
                color = if (passed) pillColor.copy(alpha = 0.14f) else AimitColors.TerminalSurfaceElevated,
                shape = RoundedCornerShape(5.dp),
              )
              .border(
                width = 1.dp,
                color = if (passed) pillColor.copy(alpha = 0.55f) else AimitColors.TerminalBorder,
                shape = RoundedCornerShape(5.dp),
              )
              .padding(horizontal = 6.dp, vertical = 3.dp)
        ) {
          Text(
            text = "${if (passed) "✓" else "•"} $label",
            fontFamily = monoFont,
            fontSize = 9.sp,
            fontWeight = if (passed) FontWeight.Bold else FontWeight.Medium,
            color = pillColor,
          )
        }
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "TickCVD: ${cvdCoveragePct}% cov • Z=${formatScore(cvdZ)}",
        fontFamily = monoFont,
        fontSize = 9.sp,
        color = if (cvdCoveragePct > 0) AimitColors.CyanAccent else AimitColors.TextMuted,
      )
      Text(
        text = "Daily: Sig $signalsToday/$maxSignalsPerDay • SL $consecSl/$maxConsecSl${if (isDailyLocked) " [LOCKED]" else ""}",
        fontFamily = monoFont,
        fontSize = 9.sp,
        fontWeight = if (isDailyLocked) FontWeight.Bold else FontWeight.Normal,
        color = if (isDailyLocked) AimitColors.CrimsonBear else AimitColors.TextSecondary,
      )
    }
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
