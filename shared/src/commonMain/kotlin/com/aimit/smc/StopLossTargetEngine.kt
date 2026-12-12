package com.aimit.smc

import com.aimit.domain.model.CandlePoint
import com.aimit.domain.model.ResearchSignalAction
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Coupled Stop-Loss & Dynamic Big-Target Engine.
 * Works directly inside the 7-Agent + MTF cycle (never independently):
 * uses Structure (BOS/CHoCH swings), Liquidity (BSL/SSL + SL Hunts/Traps),
 * Order Blocks, FVG imbalances, Pivots (R1/R2/S1/S2), VWAP, and Regime ATR.
 */
object StopLossTargetEngine {

  fun computePlan(
    action: ResearchSignalAction,
    entryPrice: Double,
    candles: List<CandlePoint>,
    agentResults: List<AgentResultItem>,
    snapshot: TechnicalSnapshot,
    regime: MarketRegime,
    mtfStatus: MultiTimeframeStatus,
    htfCandles: List<CandlePoint>? = null,
    detectorState: DetectorStateSnapshot? = null,
  ): SlTargetPlan? {
    if (
      detectorState != null &&
        (detectorState.stage == DetectorStage.ENTRY ||
          detectorState.stage == DetectorStage.TAKE_PROFIT_WARNING) &&
        detectorState.direction != null &&
        detectorState.stopLoss != null &&
        detectorState.tp1 != null &&
        detectorState.tp2 != null &&
        entryPrice > 0.0
    ) {
      val dir = if (detectorState.direction == ResearchSignalAction.BUY) 1 else -1
      val sl = detectorState.stopLoss
      val risk = max(abs(entryPrice - sl), snapshot.atr14 * 0.25)
      val tp1 = detectorState.tp1
      val tp2 = detectorState.tp2
      val tp3Runner = round2(max(0.05, entryPrice + dir * risk * 4.5))
      val rr = (((abs(tp2 - entryPrice)) / risk) * 100.0).roundToInt() / 100.0
      val overlapTag = if (detectorState.obFvgOverlap) " + OB/FVG Overlap" else ""
      return SlTargetPlan(
        entryPrice = entryPrice,
        stopLoss = round2(sl),
        target1 = round2(tp1),
        target2 = round2(tp2),
        target3Runner = tp3Runner,
        primaryTarget = round2(tp2),
        riskRewardRatio = rr.coerceAtLeast(1.5),
        setupPatternTag = "Big-Move Sweep→CHoCH→OB Retest$overlapTag",
        isBigExpansionSetup = true,
        slAnchorReason =
          if (detectorState.tp1Hit) "TP1 Hit → SL trailed to Breakeven (${round2(sl)})"
          else "OB/Sweep Extreme ± 0.1 ATR (${round2(sl)})",
        tpAnchorReason = "TP1 1R→BE (${round2(tp1)}) • TP2 3R (${round2(tp2)}) • Runner ${round2(tp3Runner)}",
      )
    }

    if (action == ResearchSignalAction.WAIT || entryPrice <= 0.0 || candles.isEmpty()) {
      return null
    }

    val atr = max(snapshot.atr14, entryPrice * 0.0015)
    val htfAtr =
      if (!htfCandles.isNullOrEmpty()) max(TechnicalIndicatorEngine.computeAtr(htfCandles, 14), atr)
      else atr * 1.4

    val hasBosOrChoch =
      agentResults.any {
        it.status == ZoneStatus.ACTIVE &&
          (it.zoneType == SmcZoneType.BOS || it.zoneType == SmcZoneType.CHOCH) &&
          ((action == ResearchSignalAction.BUY && it.direction == SmcDirection.BULLISH) ||
            (action == ResearchSignalAction.SELL && it.direction == SmcDirection.BEARISH))
      }
    val hasSweepOrTrap =
      (action == ResearchSignalAction.BUY &&
        (snapshot.trapType == TrapType.BEAR_TRAP ||
          agentResults.any { it.zoneType == SmcZoneType.SSL && it.direction == SmcDirection.BULLISH })) ||
        (action == ResearchSignalAction.SELL &&
          (snapshot.trapType == TrapType.BULL_TRAP ||
            agentResults.any { it.zoneType == SmcZoneType.BSL && it.direction == SmcDirection.BEARISH }))
    val hasObOrFvg =
      agentResults.any {
        it.status == ZoneStatus.ACTIVE &&
          ((action == ResearchSignalAction.BUY &&
            (it.zoneType == SmcZoneType.BULLISH_OB || it.zoneType == SmcZoneType.BULLISH_FVG)) ||
            (action == ResearchSignalAction.SELL &&
              (it.zoneType == SmcZoneType.BEARISH_OB || it.zoneType == SmcZoneType.BEARISH_FVG)))
      }
    val hasMomentumFlow =
      (action == ResearchSignalAction.BUY && (snapshot.deltaPct > 5.0 || snapshot.volumeSpikeRatio >= 1.2)) ||
        (action == ResearchSignalAction.SELL && (snapshot.deltaPct < -5.0 || snapshot.volumeSpikeRatio >= 1.2))
    val mtfConfirmed =
      mtfStatus == MultiTimeframeStatus.CONFIRMED_BULL ||
        mtfStatus == MultiTimeframeStatus.CONFIRMED_BEAR

    val isBigExpansion =
      (hasSweepOrTrap && hasBosOrChoch && hasObOrFvg) ||
        (mtfConfirmed && hasBosOrChoch && hasMomentumFlow &&
          (regime == MarketRegime.TRENDING_UP || regime == MarketRegime.TRENDING_DOWN))

    val setupTag =
      when {
        action == ResearchSignalAction.BUY && hasSweepOrTrap && hasBosOrChoch ->
          "SSL Hunt + CHoCH/BOS Bull Expansion"
        action == ResearchSignalAction.SELL && hasSweepOrTrap && hasBosOrChoch ->
          "BSL Hunt + CHoCH/BOS Bear Expansion"
        isBigExpansion ->
          "${action.label} MTF Institutional Continuation"
        hasObOrFvg ->
          "${action.label} OB/FVG Structural Setup"
        else ->
          "${action.label} Multi-Agent Confluence"
      }

    return if (action == ResearchSignalAction.BUY) {
      val obLow =
        agentResults
          .filter {
            it.status == ZoneStatus.ACTIVE &&
              it.direction == SmcDirection.BULLISH &&
              (it.zoneType == SmcZoneType.BULLISH_OB || it.zoneType == SmcZoneType.BULLISH_FVG) &&
              it.zoneLow < entryPrice
          }
          .maxByOrNull { it.zoneLow }
          ?.zoneLow
      val recentSwingLow = candles.takeLast(10).minOf { it.low }
      val trapLow = if (snapshot.trapType == TrapType.BEAR_TRAP) snapshot.trapLevel else null
      val structuralAnchor =
        listOfNotNull(obLow, trapLow, recentSwingLow).maxOrNull() ?: (entryPrice - atr * 1.2)
      val slBuffer = atr * 0.30
      val rawSl = min(structuralAnchor - slBuffer, entryPrice - atr * 0.85)
      val maxRiskCap = max(atr * 2.8, entryPrice * 0.035)
      val stopLoss = max(rawSl, entryPrice - maxRiskCap).coerceAtLeast(0.05)
      val risk = max(entryPrice - stopLoss, atr * 0.75)

      val opposingBsl =
        agentResults
          .filter { it.zoneType == SmcZoneType.BSL && it.priceLevel > entryPrice + risk * 1.6 }
          .minByOrNull { it.priceLevel }
          ?.priceLevel

      val t1 = entryPrice + risk * 2.0
      val pivotR2 = snapshot.pivots.r2.takeIf { it > entryPrice + risk * 2.3 }
      val structuralT2 = listOfNotNull(opposingBsl, pivotR2).minOrNull()
      val t2 =
        if (structuralT2 != null) max(structuralT2, entryPrice + risk * 3.0)
        else entryPrice + max(risk * 3.2, htfAtr * 2.4)
      val t3 = max(t2 + risk * 1.5, entryPrice + risk * 4.8)

      val primaryTp = if (isBigExpansion) t2 else t1
      val rr = (((primaryTp - entryPrice) / risk) * 100.0).roundToInt() / 100.0

      SlTargetPlan(
        entryPrice = entryPrice,
        stopLoss = round2(stopLoss),
        target1 = round2(t1),
        target2 = round2(t2),
        target3Runner = round2(t3),
        primaryTarget = round2(primaryTp),
        riskRewardRatio = rr.coerceAtLeast(1.5),
        setupPatternTag = setupTag,
        isBigExpansionSetup = isBigExpansion,
        slAnchorReason =
          when {
            obLow != null -> "Below Bull OB (${round2(obLow)}) + ATR cushion"
            trapLow != null -> "Below SSL Trap Wick (${round2(trapLow)})"
            else -> "Below 10-bar Swing Low (${round2(recentSwingLow)})"
          },
        tpAnchorReason =
          if (isBigExpansion) "Big-Target Liquidity/Pivot R2 (${round2(t2)}) • Runner ${round2(t3)}"
          else "1:2 Structural Target (${round2(t1)}) • Extended ${round2(t2)}",
      )
    } else {
      val obHigh =
        agentResults
          .filter {
            it.status == ZoneStatus.ACTIVE &&
              it.direction == SmcDirection.BEARISH &&
              (it.zoneType == SmcZoneType.BEARISH_OB || it.zoneType == SmcZoneType.BEARISH_FVG) &&
              it.zoneHigh > entryPrice
          }
          .minByOrNull { it.zoneHigh }
          ?.zoneHigh
      val recentSwingHigh = candles.takeLast(10).maxOf { it.high }
      val trapHigh = if (snapshot.trapType == TrapType.BULL_TRAP) snapshot.trapLevel else null
      val structuralAnchor =
        listOfNotNull(obHigh, trapHigh, recentSwingHigh).minOrNull() ?: (entryPrice + atr * 1.2)
      val slBuffer = atr * 0.30
      val rawSl = max(structuralAnchor + slBuffer, entryPrice + atr * 0.85)
      val maxRiskCap = max(atr * 2.8, entryPrice * 0.035)
      val stopLoss = min(rawSl, entryPrice + maxRiskCap)
      val risk = max(stopLoss - entryPrice, atr * 0.75)

      val opposingSsl =
        agentResults
          .filter { it.zoneType == SmcZoneType.SSL && it.priceLevel in 0.05..(entryPrice - risk * 1.6) }
          .maxByOrNull { it.priceLevel }
          ?.priceLevel

      val t1 = max(0.05, entryPrice - risk * 2.0)
      val pivotS2 = snapshot.pivots.s2.takeIf { it in 0.05..(entryPrice - risk * 2.3) }
      val structuralT2 = listOfNotNull(opposingSsl, pivotS2).maxOrNull()
      val t2 =
        if (structuralT2 != null) min(structuralT2, entryPrice - risk * 3.0).coerceAtLeast(0.05)
        else max(0.05, entryPrice - max(risk * 3.2, htfAtr * 2.4))
      val t3 = max(0.05, min(t2 - risk * 1.5, entryPrice - risk * 4.8))

      val primaryTp = if (isBigExpansion) t2 else t1
      val rr = (((entryPrice - primaryTp) / risk) * 100.0).roundToInt() / 100.0

      SlTargetPlan(
        entryPrice = entryPrice,
        stopLoss = round2(stopLoss),
        target1 = round2(t1),
        target2 = round2(t2),
        target3Runner = round2(t3),
        primaryTarget = round2(primaryTp),
        riskRewardRatio = rr.coerceAtLeast(1.5),
        setupPatternTag = setupTag,
        isBigExpansionSetup = isBigExpansion,
        slAnchorReason =
          when {
            obHigh != null -> "Above Bear OB (${round2(obHigh)}) + ATR cushion"
            trapHigh != null -> "Above BSL Trap Wick (${round2(trapHigh)})"
            else -> "Above 10-bar Swing High (${round2(recentSwingHigh)})"
          },
        tpAnchorReason =
          if (isBigExpansion) "Big-Target Liquidity/Pivot S2 (${round2(t2)}) • Runner ${round2(t3)}"
          else "1:2 Structural Target (${round2(t1)}) • Extended ${round2(t2)}",
      )
    }
  }

  private fun round2(v: Double): Double = (v * 100.0).roundToInt() / 100.0
}
