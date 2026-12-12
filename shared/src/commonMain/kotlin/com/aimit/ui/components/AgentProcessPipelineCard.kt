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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.SyncAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import com.aimit.domain.model.ResearchSignalAction
import com.aimit.smc.AgentVoteSummary
import com.aimit.smc.BacktestAccuracyReport
import com.aimit.smc.MultiTimeframeStatus
import com.aimit.smc.ResearchSignal
import com.aimit.smc.SmcDirection
import com.aimit.smc.TechnicalIndicatorEngine
import com.aimit.smc.TechnicalSnapshot
import com.aimit.smc.TrapType
import com.aimit.ui.theme.AimitColors
import com.aimit.ui.theme.LocalMonoFontFamily
import kotlin.math.roundToInt

/**
 * Full 7-Agent Live Process + 5m/15m Multi-Timeframe Confirmation + Technical Indicators +
 * Walk-Forward Strategy Accuracy Audit card on the Dashboard.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AgentProcessPipelineCard(
  latestSignal: ResearchSignal?,
  hasCandles: Boolean,
  onRunAnalysisNow: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val monoFont = LocalMonoFontFamily.current

  Surface(
    modifier = modifier.fillMaxWidth().testTag("agent_process_pipeline_card"),
    shape = MaterialTheme.shapes.medium,
    color = AimitColors.TerminalSurface,
    border = BorderStroke(1.dp, AimitColors.TerminalBorder),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      // Header
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
          Icon(
            imageVector = Icons.Outlined.Psychology,
            contentDescription = "7 Agent Process",
            tint = AimitColors.CyanAccent,
            modifier = Modifier.size(20.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Column {
            Text(
              text = "7-Agent Live Consensus Pipeline",
              style = MaterialTheme.typography.titleMedium,
              color = AimitColors.TextPrimary,
            )
            Text(
              text = "Big-Move 7-Check Pipeline • TickCVD + Causal 15m + OB Retest (1:3 R:R)",
              fontFamily = monoFont,
              fontSize = 10.sp,
              color = AimitColors.TextMuted,
            )
          }
        }

        OutlinedButton(
          onClick = onRunAnalysisNow,
          enabled = hasCandles,
          border = BorderStroke(1.dp, AimitColors.CyanAccent.copy(alpha = 0.55f)),
          modifier = Modifier.height(34.dp).testTag("run_7_agent_analysis_button"),
        ) {
          Text("Re-Analyze", fontFamily = monoFont, fontSize = 10.sp, color = AimitColors.CyanAccent)
        }
      }

      if (latestSignal == null || latestSignal.agentVotes.isEmpty()) {
        Text(
          text =
            "Sync Angel One candles or tap Re-Analyze to inspect live step-by-step calculations of all 7 AI agents (Structure, Liquidity/Trap, FVG, OrderBlock/MA/Pivots, OrderFlow/Depth/OI/Delta, Regime, VWAP/RSI/MACD).",
          style = MaterialTheme.typography.bodySmall,
          color = AimitColors.TextSecondary,
        )
        return@Column
      }

      // 1. Multi-Timeframe (5m vs 15m) Confirmation Strip
      MtfConfirmationStrip(signal = latestSignal)

      // 1b. Cyclical Strategy Verification Log (Data -> 7 Agents -> MTF -> Coupled SL/TP -> Options -> Audit)
      if (latestSignal.reconfirmationSteps.isNotEmpty()) {
        Column(
          modifier =
            Modifier.fillMaxWidth()
              .background(AimitColors.ObsidianVoid, RoundedCornerShape(8.dp))
              .border(1.dp, AimitColors.CyanAccent.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
              .padding(10.dp),
          verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
          Text(
            text = "CYCLICAL VERIFICATION ENGINE (${latestSignal.assetClass.label.uppercase()})",
            fontFamily = monoFont,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = AimitColors.CyanAccent,
          )
          latestSignal.reconfirmationSteps.forEach { step ->
            Text(
              text = step,
              fontFamily = monoFont,
              fontSize = 9.sp,
              color = AimitColors.TextSecondary,
            )
          }
        }
      }

      // 2. Step-by-Step 7 Agent Pipeline
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        latestSignal.agentVotes.forEachIndexed { index, vote ->
          AgentPipelineStepRow(stepNumber = index + 1, vote = vote)
        }
      }

      // 2b. Big-Move Causal Telemetry (Wilder ATR, TickCVD Coverage, 15m Bias, Discipline)
      latestSignal.detectorState?.let { det ->
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .background(AimitColors.TerminalSurfaceElevated, RoundedCornerShape(8.dp))
              .border(1.dp, AimitColors.TerminalBorder, RoundedCornerShape(8.dp))
              .padding(8.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          IndicatorCell(
            label = "Wilder ATR(14)",
            value = TechnicalIndicatorEngine.format2(det.atrWilder),
            color = AimitColors.CyanAccent,
            modifier = Modifier.weight(1f),
          )
          IndicatorCell(
            label = "TickCVD / Z",
            value = "${det.cvdCoveragePct}% (${TechnicalIndicatorEngine.format2(det.cvdZ)})",
            color = if (det.checklist.cvd) AimitColors.EmeraldBull else AimitColors.TextSecondary,
            modifier = Modifier.weight(1.1f),
          )
          IndicatorCell(
            label = "15m Causal Bias",
            value =
              when {
                det.htfBiasValue > 0 -> "BULL (+1)"
                det.htfBiasValue < 0 -> "BEAR (-1)"
                else -> "NEUTRAL (0)"
              },
            color =
              when {
                det.htfBiasValue > 0 -> AimitColors.EmeraldBull
                det.htfBiasValue < 0 -> AimitColors.CrimsonBear
                else -> AimitColors.TextMuted
              },
            modifier = Modifier.weight(1f),
          )
        }
      }

      // 3. Full Technical Indicators & Market Microstructure Snapshot
      latestSignal.technicalSnapshot?.let { snap ->
        TechnicalIndicatorsGrid(snap = snap)
      }

      // 4. Honest Walk-Forward Strategy Accuracy Audit
      AccuracyAuditCard(report = latestSignal.backtestReport, signalConfidence = latestSignal.confidencePct)
    }
  }
}

@Composable
private fun MtfConfirmationStrip(signal: ResearchSignal) {
  val monoFont = LocalMonoFontFamily.current
  val mtfColor =
    when (signal.mtfStatus) {
      MultiTimeframeStatus.CONFIRMED_BULL -> AimitColors.EmeraldBull
      MultiTimeframeStatus.CONFIRMED_BEAR -> AimitColors.CrimsonBear
      MultiTimeframeStatus.CONFLICT -> AimitColors.AmberWait
      else -> AimitColors.CyanAccent
    }

  Surface(
    modifier = Modifier.fillMaxWidth().testTag("mtf_confirmation_strip"),
    shape = RoundedCornerShape(8.dp),
    color = mtfColor.copy(alpha = 0.1f),
    border = BorderStroke(1.dp, mtfColor.copy(alpha = 0.45f)),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
        Icon(
          imageVector = Icons.Outlined.SyncAlt,
          contentDescription = "MTF Confirmation",
          tint = mtfColor,
          modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Column {
          Text(
            text = signal.mtfStatus.label,
            fontFamily = monoFont,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = mtfColor,
          )
          Text(
            text = "5m Vote: ${signal.tf5mAction.label}  •  15m Vote: ${signal.tf15mAction.label}",
            fontFamily = monoFont,
            fontSize = 10.sp,
            color = AimitColors.TextPrimary,
          )
        }
      }

      Box(
        modifier =
          Modifier.background(AimitColors.ObsidianVoid, RoundedCornerShape(6.dp))
            .border(1.dp, mtfColor.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
      ) {
        Text(
          text = "FINAL: ${signal.action.label}",
          fontFamily = monoFont,
          fontSize = 11.sp,
          fontWeight = FontWeight.ExtraBold,
          color = mtfColor,
        )
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgentPipelineStepRow(
  stepNumber: Int,
  vote: AgentVoteSummary,
) {
  val monoFont = LocalMonoFontFamily.current
  val dirColor =
    when (vote.direction) {
      SmcDirection.BULLISH -> AimitColors.EmeraldBull
      SmcDirection.BEARISH -> AimitColors.CrimsonBear
      SmcDirection.NEUTRAL -> AimitColors.TextMuted
    }
  val confPct = (vote.confidence * 100.0).roundToInt().coerceIn(0, 100)

  Column(
    modifier =
      Modifier.fillMaxWidth()
        .background(AimitColors.ObsidianVoid, RoundedCornerShape(8.dp))
        .border(1.dp, AimitColors.TerminalBorder, RoundedCornerShape(8.dp))
        .padding(10.dp),
    verticalArrangement = Arrangement.spacedBy(5.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
        Box(
          modifier =
            Modifier.size(20.dp)
              .background(AimitColors.CyanAccent.copy(alpha = 0.16f), RoundedCornerShape(5.dp)),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            text = "$stepNumber",
            fontFamily = monoFont,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = AimitColors.CyanAccent,
          )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = "${vote.agentName} (${vote.weight}x)",
          fontFamily = monoFont,
          fontSize = 11.sp,
          fontWeight = FontWeight.Bold,
          color = AimitColors.TextPrimary,
        )
      }

      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
          text = "$confPct%",
          fontFamily = monoFont,
          fontSize = 10.sp,
          fontWeight = FontWeight.Bold,
          color = dirColor,
        )
        Box(
          modifier =
            Modifier.background(dirColor.copy(alpha = 0.15f), RoundedCornerShape(5.dp))
              .border(1.dp, dirColor.copy(alpha = 0.45f), RoundedCornerShape(5.dp))
              .padding(horizontal = 7.dp, vertical = 2.dp)
        ) {
          Text(
            text = vote.direction.label,
            fontFamily = monoFont,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = dirColor,
          )
        }
      }
    }

    LinearProgressIndicator(
      progress = { (vote.confidence).toFloat().coerceIn(0f, 1f) },
      modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
      color = dirColor,
      trackColor = AimitColors.TerminalSurfaceElevated,
    )

    if (vote.processDetail.isNotBlank()) {
      Text(
        text = vote.processDetail,
        style = MaterialTheme.typography.bodySmall,
        fontSize = 11.sp,
        color = AimitColors.TextSecondary,
      )
    }

    Text(
      text = "Result: ${vote.summary}",
      fontFamily = monoFont,
      fontSize = 10.sp,
      color = AimitColors.TextPrimary,
    )

    if (vote.metricsAnalyzed.isNotEmpty()) {
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        vote.metricsAnalyzed.forEach { metric ->
          Box(
            modifier =
              Modifier.background(AimitColors.TerminalSurfaceElevated, RoundedCornerShape(4.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp)
          ) {
            Text(
              text = metric,
              fontFamily = monoFont,
              fontSize = 9.sp,
              color = AimitColors.CyanAccent,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun TechnicalIndicatorsGrid(snap: TechnicalSnapshot) {
  val monoFont = LocalMonoFontFamily.current
  val trapColor =
    if (snap.trapType == TrapType.NONE) AimitColors.EmeraldBull else AimitColors.CrimsonBear

  Column(
    modifier =
      Modifier.fillMaxWidth()
        .background(AimitColors.TerminalSurfaceElevated, RoundedCornerShape(8.dp))
        .border(1.dp, AimitColors.TerminalBorder, RoundedCornerShape(8.dp))
        .padding(10.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Text(
      text = "REAL-TIME TECHNICAL & MICROSTRUCTURE MATRIX",
      fontFamily = monoFont,
      fontSize = 10.sp,
      fontWeight = FontWeight.Bold,
      color = AimitColors.CyanAccent,
    )

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      IndicatorCell(
        label = "RSI (14)",
        value = "${snap.rsi14.roundToInt()}",
        color =
          when {
            snap.rsi14 >= 70.0 -> AimitColors.CrimsonBear
            snap.rsi14 <= 30.0 -> AimitColors.EmeraldBull
            else -> AimitColors.TextPrimary
          },
        modifier = Modifier.weight(1f),
      )
      IndicatorCell(
        label = "MACD Hist",
        value = TechnicalIndicatorEngine.format2(snap.macd.histogram),
        color = if (snap.macd.histogram >= 0.0) AimitColors.EmeraldBull else AimitColors.CrimsonBear,
        modifier = Modifier.weight(1f),
      )
      IndicatorCell(
        label = "Session VWAP",
        value = TechnicalIndicatorEngine.format2(snap.vwap),
        color = AimitColors.CyanAccent,
        modifier = Modifier.weight(1f),
      )
    }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      IndicatorCell(
        label = "Multi-MA (9/21/50)",
        value = "${TechnicalIndicatorEngine.format2(snap.ema9)} / ${TechnicalIndicatorEngine.format2(snap.ema21)}",
        color = if (snap.ema9 >= snap.ema21) AimitColors.EmeraldBull else AimitColors.CrimsonBear,
        modifier = Modifier.weight(1.3f),
      )
      IndicatorCell(
        label = "SMA 200",
        value = TechnicalIndicatorEngine.format2(snap.sma200),
        color = AimitColors.TextPrimary,
        modifier = Modifier.weight(0.9f),
      )
      IndicatorCell(
        label = "Pivot P (S1/R1)",
        value = "${TechnicalIndicatorEngine.format2(snap.pivots.pivot)}",
        color = AimitColors.AmberWait,
        modifier = Modifier.weight(0.9f),
      )
    }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      IndicatorCell(
        label = "Vol Spike & Mom",
        value = "${((snap.volumeSpikeRatio * 10).roundToInt() / 10.0)}x (${TechnicalIndicatorEngine.format2(snap.priceMomentumPct)}%)",
        color = if (snap.priceMomentumPct >= 0.0) AimitColors.EmeraldBull else AimitColors.CrimsonBear,
        modifier = Modifier.weight(1f),
      )
      IndicatorCell(
        label = "Delta / Depth",
        value = "${snap.deltaPct.roundToInt()}% / ${snap.marketDepthImbalancePct.roundToInt()}%",
        color = if (snap.deltaPct + snap.marketDepthImbalancePct >= 0.0) AimitColors.EmeraldBull else AimitColors.CrimsonBear,
        modifier = Modifier.weight(1f),
      )
      IndicatorCell(
        label = "OI Analysis",
        value = "${snap.oiBuildup.label} (${if (snap.oiChange >= 0) "+" else ""}${snap.oiChange})",
        color = AimitColors.CyanAccent,
        modifier = Modifier.weight(1f),
      )
    }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      IndicatorCell(
        label = "Structure (HH/HL/LH/LL)",
        value = snap.structureSequence.takeLast(5).joinToString(" → ") { it.label }.ifBlank { "Forming" },
        color = AimitColors.TextPrimary,
        modifier = Modifier.weight(1.1f),
      )
      IndicatorCell(
        label = "Trap / SL Hunt",
        value = snap.trapType.label,
        color = trapColor,
        modifier = Modifier.weight(0.9f),
      )
    }
  }
}

@Composable
private fun IndicatorCell(
  label: String,
  value: String,
  color: Color,
  modifier: Modifier = Modifier,
) {
  val monoFont = LocalMonoFontFamily.current
  Column(
    modifier =
      modifier
        .background(AimitColors.ObsidianVoid, RoundedCornerShape(6.dp))
        .padding(horizontal = 8.dp, vertical = 6.dp),
    verticalArrangement = Arrangement.spacedBy(2.dp),
  ) {
    Text(text = label, fontFamily = monoFont, fontSize = 9.sp, color = AimitColors.TextMuted)
    Text(
      text = value,
      fontFamily = monoFont,
      fontSize = 10.sp,
      fontWeight = FontWeight.Bold,
      color = color,
    )
  }
}

@Composable
private fun AccuracyAuditCard(
  report: BacktestAccuracyReport,
  signalConfidence: Int,
) {
  val monoFont = LocalMonoFontFamily.current
  val badgeColor =
    when {
      report.resolvedTrades < 3 -> AimitColors.AmberWait
      report.historicalWinRatePct >= 65 -> AimitColors.EmeraldBull
      report.historicalWinRatePct >= 50 -> AimitColors.CyanAccent
      else -> AimitColors.CrimsonBear
    }

  Surface(
    modifier = Modifier.fillMaxWidth().testTag("accuracy_audit_card"),
    shape = RoundedCornerShape(8.dp),
    color = AimitColors.ObsidianVoid,
    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f)),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(10.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            imageVector = Icons.Outlined.FactCheck,
            contentDescription = "Strategy Accuracy Audit",
            tint = badgeColor,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = "STRATEGY ACCURACY AUDIT",
            fontFamily = monoFont,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = badgeColor,
          )
        }
        Text(
          text = report.verdictHeadline,
          fontFamily = monoFont,
          fontSize = 10.sp,
          fontWeight = FontWeight.ExtraBold,
          color = badgeColor,
        )
      }

      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
          text =
            if (report.resolvedTrades > 0)
              "Verified Win Rate: ${report.historicalWinRatePct}% (${report.wins}W / ${report.losses}L • ${report.resolvedTrades} trades)"
            else "Signal Score: $signalConfidence% (Needs ≥32 historical bars for win-rate)",
          fontFamily = monoFont,
          fontSize = 10.sp,
          fontWeight = FontWeight.SemiBold,
          color = AimitColors.TextPrimary,
        )
        if (report.resolvedTrades > 0) {
          Text(
            text = "PF ${TechnicalIndicatorEngine.format2(report.profitFactor)}",
            fontFamily = monoFont,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = AimitColors.CyanAccent,
          )
        }
      }

      HorizontalDivider(color = AimitColors.TerminalBorder.copy(alpha = 0.6f))

      Text(
        text = report.honestyNote,
        style = MaterialTheme.typography.bodySmall,
        fontSize = 11.sp,
        color = AimitColors.TextSecondary,
      )
    }
  }
}
