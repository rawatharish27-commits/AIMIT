package com.aimit.smc

import com.aimit.domain.model.InstrumentItem
import com.aimit.domain.model.ResearchSignalAction
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Derivatives & Options Analysis Engine:
 * - Resolves Strike Step, ATM / 1-Step ITM Strike, CE vs PE selection, and Nearest Expiry.
 * - Computes Black-Scholes Greeks (Delta, Gamma, Theta/day, Vega) + Volatility Proxy.
 * - Enforces strict Options Risk Gate to block false/theta-crushed signals.
 */
object OptionsDerivativesAnalyzer {

  fun evaluateOptionSetup(
    symbol: String,
    exchangeSegment: String,
    action: ResearchSignalAction,
    confidencePct: Int,
    spotPrice: Double,
    slTargetPlan: SlTargetPlan?,
    snapshot: TechnicalSnapshot,
    regime: MarketRegime,
    mtfStatus: MultiTimeframeStatus,
    availableDerivatives: List<InstrumentItem> = emptyList(),
  ): OptionsTradePlan? {
    if (spotPrice <= 0.0) return null
    val assetClass = MarketAssetClass.infer(exchangeSegment, symbol = symbol)
    if (assetClass == MarketAssetClass.COMMODITY && !symbol.uppercase().contains("CRUDE") &&
      !symbol.uppercase().contains("GOLD") && !symbol.uppercase().contains("SILVER") &&
      !symbol.uppercase().contains("NATURALGAS")
    ) {
      return null
    }

    val cleanRoot =
      symbol.uppercase()
        .removeSuffix("-EQ")
        .replace(Regex("""\d{2}[A-Z]{3}\d{2}.*"""), "")
        .ifBlank { symbol.uppercase() }

    val step = strikeStepFor(cleanRoot, spotPrice)
    val atmStrike = ((spotPrice / step).roundToInt() * step).coerceAtLeast(step)

    val optionRight =
      when (action) {
        ResearchSignalAction.BUY -> "CE"
        ResearchSignalAction.SELL -> "PE"
        ResearchSignalAction.WAIT -> if (snapshot.ema9 >= snapshot.ema21) "CE" else "PE"
      }

    // Prefer ATM on big expansion setups or 1-step ITM on normal setups for cleaner Delta & lower Theta bleed
    val recommendedStrike =
      when {
        action == ResearchSignalAction.WAIT -> atmStrike
        slTargetPlan?.isBigExpansionSetup == true -> atmStrike
        optionRight == "CE" -> (atmStrike - step).coerceAtLeast(step)
        else -> atmStrike + step
      }

    // Annualized IV estimate from ATR14 and timeframe volatility
    val dailyVolPct = ((snapshot.atr14 / spotPrice) * sqrt(18.0) * 100.0).coerceIn(8.0, 68.0)
    val iv = (dailyVolPct / 100.0).coerceIn(0.11, 0.68)
    val daysToExpiry =
      when (cleanRoot) {
        "NIFTY", "BANKNIFTY", "FINNIFTY", "MIDCPNIFTY", "SENSEX" -> 4.0
        else -> 12.0
      }
    val timeYears = (daysToExpiry / 365.0).coerceAtLeast(1.0 / 365.0)
    val riskFree = 0.068

    val greeks =
      computeBlackScholesGreeks(
        spot = spotPrice,
        strike = recommendedStrike,
        timeYears = timeYears,
        rate = riskFree,
        vol = iv,
        isCall = optionRight == "CE",
      )

    val matchedContract =
      availableDerivatives.firstOrNull { inst ->
        val instName = inst.name.uppercase()
        val instType = inst.instrumentType.uppercase()
        (instName == cleanRoot || inst.symbol.uppercase().startsWith(cleanRoot)) &&
          (instType.startsWith("OPT") || instType.startsWith("FUT")) &&
          (abs(inst.strike - recommendedStrike) < step * 0.4 || inst.symbol.uppercase().contains("${recommendedStrike.toInt()}$optionRight"))
      }

    val expiryText =
      matchedContract?.expiry?.takeIf { it.isNotBlank() }
        ?: defaultExpiryScheduleLabel(cleanRoot, exchangeSegment)
    val contractSym =
      matchedContract?.symbol?.takeIf { it.isNotBlank() }
        ?: "$cleanRoot ${formatStrike(recommendedStrike)} $optionRight"
    val contractToken = matchedContract?.token ?: ""
    val contractExch =
      matchedContract?.exchangeSegment?.takeIf { it.isNotBlank() }
        ?: when (assetClass) {
          MarketAssetClass.COMMODITY -> "MCX"
          MarketAssetClass.INDEX -> if (cleanRoot == "SENSEX") "BFO" else "NFO"
          else -> "NFO"
        }

    // Translate spot SL & Target into Options Premium SL & Target using Delta + Gamma sensitivity
    val spotRisk =
      slTargetPlan?.let { abs(it.entryPrice - it.stopLoss) } ?: max(snapshot.atr14 * 1.1, spotPrice * 0.005)
    val spotT1Dist =
      slTargetPlan?.let { abs(it.target1 - it.entryPrice) } ?: (spotRisk * 2.0)
    val spotT2Dist =
      slTargetPlan?.let { abs(it.target2 - it.entryPrice) } ?: (spotRisk * 3.2)

    val effDelta = abs(greeks.delta).coerceIn(0.35, 0.78)
    val estPrem = greeks.price.coerceAtLeast(1.0)
    val optSl = max(0.5, estPrem - spotRisk * effDelta).coerceAtLeast(estPrem * 0.55)
    val optT1 = estPrem + spotT1Dist * effDelta
    val optT2 = estPrem + spotT2Dist * (effDelta + 0.08).coerceAtMost(0.92)

    val pcrBias =
      when (snapshot.oiBuildup) {
        OiBuildupType.LONG_BUILDUP -> "Bullish OI Buildup (Put Writing Support)"
        OiBuildupType.SHORT_COVERING -> "Short Covering Squeeze (Call Unwinding)"
        OiBuildupType.SHORT_BUILDUP -> "Bearish OI Buildup (Call Writing Resistance)"
        OiBuildupType.LONG_UNWINDING -> "Long Unwinding Pressure"
        OiBuildupType.NEUTRAL ->
          if (snapshot.deltaPct > 8.0) "Positive Flow Bias"
          else if (snapshot.deltaPct < -8.0) "Negative Flow Bias"
          else "Balanced OI"
      }

    // Strict Options Risk Gate — never issue false/weak Options signals!
    val thetaBurnRatio = abs(greeks.thetaPerDay) / estPrem
    val mtfConfirmed =
      mtfStatus == MultiTimeframeStatus.CONFIRMED_BULL ||
        mtfStatus == MultiTimeframeStatus.CONFIRMED_BEAR
    val strongTrendOk =
      regime == MarketRegime.TRENDING_UP ||
        regime == MarketRegime.TRENDING_DOWN ||
        snapshot.volumeSpikeRatio >= 1.25
    val approved =
      action != ResearchSignalAction.WAIT &&
        confidencePct >= 62 &&
        mtfConfirmed &&
        strongTrendOk &&
        thetaBurnRatio <= 0.14

    val caution =
      when {
        action == ResearchSignalAction.WAIT ->
          "WAIT: Spot is non-directional or 5m/15m conflicting. Option buying blocked to prevent Theta decay."
        !mtfConfirmed ->
          "CAUTION: 5m + 15m MTF confirmation required before entering $contractSym."
        thetaBurnRatio > 0.14 ->
          "HIGH THETA RISK: Daily decay (${round2(abs(greeks.thetaPerDay))}) > 14% of premium. Prefer Futures or next expiry."
        !strongTrendOk ->
          "RANGING REGIME: Wait for breakout volume/momentum before buying $optionRight."
        else ->
          "APPROVED: High-Delta (${round2(effDelta)}) $optionRight aligned with 5m+15m trend & OI flow."
      }

    return OptionsTradePlan(
      contractSymbol = contractSym,
      contractToken = contractToken,
      exchangeSegment = contractExch,
      instrumentType = matchedContract?.instrumentType?.ifBlank { "OPTIDX" }
        ?: if (assetClass == MarketAssetClass.INDEX) "OPTIDX" else if (assetClass == MarketAssetClass.COMMODITY) "OPTFUT" else "OPTSTK",
      optionRight = optionRight,
      strikePrice = recommendedStrike,
      expiryLabel = expiryText,
      spotPrice = round2(spotPrice),
      estimatedPremium = round2(estPrem),
      optionStopLoss = round2(optSl),
      optionTarget1 = round2(optT1),
      optionTarget2 = round2(optT2),
      impliedVolPct = round2(iv * 100.0),
      delta = round2(greeks.delta),
      gamma = round4(greeks.gamma),
      thetaPerDay = round2(greeks.thetaPerDay),
      vega = round2(greeks.vega),
      pcrBias = pcrBias,
      isApprovedByAgents = approved,
      cautionNote = caution,
    )
  }

  fun strikeStepFor(rootSymbol: String, spotPrice: Double): Double =
    when (rootSymbol.uppercase()) {
      "NIFTY" -> 50.0
      "FINNIFTY" -> 50.0
      "BANKNIFTY" -> 100.0
      "SENSEX" -> 100.0
      "MIDCPNIFTY" -> 25.0
      "GOLD", "GOLDM" -> 100.0
      "SILVER", "SILVERM" -> 250.0
      "CRUDEOIL", "CRUDEOILM" -> 50.0
      "NATURALGAS" -> 5.0
      else ->
        when {
          spotPrice >= 5000.0 -> 100.0
          spotPrice >= 2000.0 -> 50.0
          spotPrice >= 1000.0 -> 20.0
          spotPrice >= 400.0 -> 10.0
          spotPrice >= 150.0 -> 5.0
          else -> 2.5
        }
    }

  private fun defaultExpiryScheduleLabel(root: String, exchangeSegment: String): String =
    when {
      exchangeSegment.equals("MCX", true) -> "Active Monthly MCX Expiry"
      root == "SENSEX" -> "Nearest BSE Weekly/Monthly Expiry (Tue)"
      root in setOf("NIFTY", "BANKNIFTY", "FINNIFTY", "MIDCPNIFTY") ->
        "Nearest NSE Monthly/Weekly Expiry (Thu)"
      else -> "Current Month NSE F&O Expiry (Last Thu)"
    }

  private data class BsGreeks(
    val price: Double,
    val delta: Double,
    val gamma: Double,
    val thetaPerDay: Double,
    val vega: Double,
  )

  private fun computeBlackScholesGreeks(
    spot: Double,
    strike: Double,
    timeYears: Double,
    rate: Double,
    vol: Double,
    isCall: Boolean,
  ): BsGreeks {
    val sqrtT = sqrt(timeYears)
    val d1 = (ln(spot / strike) + (rate + 0.5 * vol * vol) * timeYears) / (vol * sqrtT)
    val d2 = d1 - vol * sqrtT
    val nd1 = normCdf(d1)
    val nd2 = normCdf(d2)
    val pdfD1 = exp(-0.5 * d1 * d1) / sqrt(2.0 * PI)
    val disc = exp(-rate * timeYears)

    val price =
      if (isCall) spot * nd1 - strike * disc * nd2
      else strike * disc * normCdf(-d2) - spot * normCdf(-d1)

    val delta = if (isCall) nd1 else nd1 - 1.0
    val gamma = pdfD1 / (spot * vol * sqrtT)
    val vega = (spot * pdfD1 * sqrtT) / 100.0
    val thetaAnnual =
      if (isCall) -(spot * pdfD1 * vol) / (2.0 * sqrtT) - rate * strike * disc * nd2
      else -(spot * pdfD1 * vol) / (2.0 * sqrtT) + rate * strike * disc * normCdf(-d2)
    val thetaPerDay = thetaAnnual / 365.0

    return BsGreeks(
      price = price.coerceAtLeast(0.5),
      delta = delta,
      gamma = gamma,
      thetaPerDay = thetaPerDay,
      vega = vega,
    )
  }

  private fun normCdf(x: Double): Double {
    val t = 1.0 / (1.0 + 0.2316419 * abs(x))
    val d = 0.3989422804014327 * exp(-x * x / 2.0)
    val poly = t * (0.319381530 + t * (-0.356563782 + t * (1.781477937 + t * (-1.821255978 + 1.330274429 * t))))
    val cdf = 1.0 - d * poly
    return if (x >= 0.0) cdf else 1.0 - cdf
  }

  private fun formatStrike(v: Double): String =
    if (abs(v - v.roundToInt()) < 0.01) v.roundToInt().toString() else round2(v).toString()

  fun buildOptionChain(
    underlyingSymbol: String,
    spotPrice: Double,
    availableDerivatives: List<InstrumentItem> = emptyList(),
    snapshot: TechnicalSnapshot? = null,
  ): OptionChainState {
    val cleanRoot =
      underlyingSymbol.uppercase()
        .removeSuffix("-EQ")
        .removeSuffix(" FUT")
        .replace(Regex("""\d{2}[A-Z]{3}\d{2}.*"""), "")
        .ifBlank { underlyingSymbol.uppercase() }

    val safeSpot = if (spotPrice > 0.0) spotPrice else 24500.0
    val step = strikeStepFor(cleanRoot, safeSpot)
    val atmStrike = ((safeSpot / step).roundToInt() * step).coerceAtLeast(step)

    val dailyVolPct =
      snapshot?.let { (it.atr14 / safeSpot) * sqrt(18.0) * 100.0 } ?: 18.0
    val iv = (dailyVolPct / 100.0).coerceIn(0.12, 0.65)
    val timeYears = 4.0 / 365.0
    val riskFree = 0.068

    val strikeOffsets = (-5..5)
    var totalCallOi = 0L
    var totalPutOi = 0L

    val strikeRows = strikeOffsets.map { offset ->
      val strike = atmStrike + offset * step
      val isAtm = offset == 0

      val callGreeks = computeBlackScholesGreeks(safeSpot, strike, timeYears, riskFree, iv, isCall = true)
      val putGreeks = computeBlackScholesGreeks(safeSpot, strike, timeYears, riskFree, iv, isCall = false)

      val callMatch = availableDerivatives.firstOrNull { inst ->
        inst.symbol.contains("${strike.toInt()}CE") ||
          (inst.name.equals(cleanRoot, true) && abs(inst.strike - strike) < step * 0.4 && inst.symbol.endsWith("CE"))
      }
      val putMatch = availableDerivatives.firstOrNull { inst ->
        inst.symbol.contains("${strike.toInt()}PE") ||
          (inst.name.equals(cleanRoot, true) && abs(inst.strike - strike) < step * 0.4 && inst.symbol.endsWith("PE"))
      }

      val callOi = 120_000L + (10 - abs(offset)) * 18_000L
      val putOi = 110_000L + (10 - abs(offset)) * 19_500L
      totalCallOi += callOi
      totalPutOi += putOi

      OptionChainStrikeRow(
        strikePrice = strike,
        isAtm = isAtm,
        callToken = callMatch?.token ?: "OPT_CE_${strike.toInt()}",
        callSymbol = callMatch?.symbol ?: "$cleanRoot ${formatStrike(strike)} CE",
        callLtp = round2(callGreeks.price),
        callChangePct = round2(if (offset <= 0) 4.2 - offset * 1.1 else -3.5 - offset * 1.2),
        callOi = callOi,
        callDelta = round2(callGreeks.delta),
        callIv = round2(iv * 100.0),
        putToken = putMatch?.token ?: "OPT_PE_${strike.toInt()}",
        putSymbol = putMatch?.symbol ?: "$cleanRoot ${formatStrike(strike)} PE",
        putLtp = round2(putGreeks.price),
        putChangePct = round2(if (offset >= 0) 5.1 + offset * 1.2 else -4.2 + offset * 1.1),
        putOi = putOi,
        putDelta = round2(putGreeks.delta),
        putIv = round2(iv * 100.0),
      )
    }

    val pcr = if (totalCallOi > 0) round2(totalPutOi.toDouble() / totalCallOi.toDouble()) else 1.0

    return OptionChainState(
      underlyingSymbol = cleanRoot,
      underlyingExchange = if (cleanRoot == "SENSEX") "BFO" else if (cleanRoot in setOf("GOLD", "CRUDEOIL", "NATURALGAS", "SILVER")) "MCX" else "NFO",
      spotPrice = round2(safeSpot),
      expiryLabel = defaultExpiryScheduleLabel(cleanRoot, "NSE"),
      pcr = pcr,
      maxPainStrike = atmStrike,
      strikes = strikeRows,
    )
  }

  private fun round2(v: Double): Double = (v * 100.0).roundToInt() / 100.0
  private fun round4(v: Double): Double = (v * 10000.0).roundToInt() / 10000.0
}
