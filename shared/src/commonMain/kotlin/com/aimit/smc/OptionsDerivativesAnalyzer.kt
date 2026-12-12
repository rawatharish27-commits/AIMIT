package com.aimit.smc

import com.aimit.domain.model.InstrumentItem
import com.aimit.domain.model.InstrumentQuoteRecord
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
        val normStrike = normalizeStrike(inst.strike, inst.symbol)
        (instName == cleanRoot || inst.symbol.uppercase().startsWith(cleanRoot)) &&
          (instType.startsWith("OPT") || instType.startsWith("FUT")) &&
          (abs(normStrike - recommendedStrike) < step * 0.4 ||
            inst.symbol.uppercase().contains("${recommendedStrike.toInt()}$optionRight"))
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

  fun normalizeStrike(rawStrike: Double, symbol: String): Double {
    if (rawStrike <= 0.0) return rawStrike
    val sym = symbol.uppercase()
    if ((sym.endsWith("CE") || sym.endsWith("PE")) && rawStrike >= 5000.0) {
      val div100 = rawStrike / 100.0
      val divInt = div100.roundToInt()
      if (divInt > 0 && abs(div100 - divInt) < 0.05 && sym.contains(divInt.toString())) {
        return div100
      }
      if (rawStrike >= 500_000.0) {
        return div100
      }
    }
    return rawStrike
  }

  fun parseExpirySortKey(expiry: String): Long {
    if (expiry.isBlank()) return Long.MAX_VALUE
    val clean = expiry.trim().uppercase()
    val match = Regex("""^(\d{1,2})([A-Z]{3})(\d{2,4})$""").find(clean) ?: return Long.MAX_VALUE - 1
    val day = match.groupValues[1].toIntOrNull() ?: return Long.MAX_VALUE - 1
    val monStr = match.groupValues[2]
    val yearRaw = match.groupValues[3].toIntOrNull() ?: return Long.MAX_VALUE - 1
    val year = if (yearRaw < 100) 2000 + yearRaw else yearRaw
    val month =
      when (monStr) {
        "JAN" -> 1
        "FEB" -> 2
        "MAR" -> 3
        "APR" -> 4
        "MAY" -> 5
        "JUN" -> 6
        "JUL" -> 7
        "AUG" -> 8
        "SEP" -> 9
        "OCT" -> 10
        "NOV" -> 11
        "DEC" -> 12
        else -> 13
      }
    return year * 10_000L + month * 100L + day
  }

  fun buildOptionChain(
    underlyingSymbol: String,
    spotPrice: Double,
    availableDerivatives: List<InstrumentItem> = emptyList(),
    snapshot: TechnicalSnapshot? = null,
    liveQuotesByToken: Map<String, InstrumentQuoteRecord> = emptyMap(),
    exchangeSegmentHint: String? = null,
  ): OptionChainState {
    val cleanRoot =
      underlyingSymbol.uppercase()
        .removeSuffix("-EQ")
        .removeSuffix(" FUT")
        .replace(Regex("""\d{2}[A-Z]{3}\d{2}.*"""), "")
        .ifBlank { underlyingSymbol.uppercase() }

    val defaultSpot =
      when (cleanRoot) {
        "BANKNIFTY" -> 52_000.0
        "SENSEX" -> 80_500.0
        "FINNIFTY" -> 23_800.0
        "MIDCPNIFTY" -> 12_500.0
        else -> 24_500.0
      }
    val safeSpot = if (spotPrice > 0.0) spotPrice else defaultSpot
    val step = strikeStepFor(cleanRoot, safeSpot)
    val atmStrike = ((safeSpot / step).roundToInt() * step).coerceAtLeast(step)

    val dailyVolPct =
      snapshot?.let { (it.atr14 / safeSpot) * sqrt(18.0) * 100.0 } ?: 16.5
    val iv = (dailyVolPct / 100.0).coerceIn(0.11, 0.65)
    val timeYears = 4.0 / 365.0
    val riskFree = 0.068

    val matchingOptions =
      availableDerivatives.filter { inst ->
        val instName = inst.name.uppercase()
        val sym = inst.symbol.uppercase()
        val isOpt = inst.instrumentType.uppercase().startsWith("OPT") || sym.endsWith("CE") || sym.endsWith("PE")
        isOpt && (instName == cleanRoot || sym.startsWith(cleanRoot))
      }

    val nearestExpiry =
      matchingOptions
        .map { it.expiry.trim() }
        .filter { it.isNotBlank() }
        .minByOrNull { parseExpirySortKey(it) }
    val activeExpiryOptions =
      if (nearestExpiry != null) matchingOptions.filter { it.expiry.equals(nearestExpiry, ignoreCase = true) }
      else matchingOptions

    val strikeOffsets = (-6..6)
    var totalCallOi = 0L
    var totalPutOi = 0L

    val strikeRows =
      strikeOffsets.map { offset ->
        val strike = atmStrike + offset * step
        val strikeIntStr = strike.roundToInt().toString()
        val isAtm = offset == 0

        val callGreeks = computeBlackScholesGreeks(safeSpot, strike, timeYears, riskFree, iv, isCall = true)
        val putGreeks = computeBlackScholesGreeks(safeSpot, strike, timeYears, riskFree, iv, isCall = false)

        val callMatch =
          activeExpiryOptions.firstOrNull { inst ->
            val sym = inst.symbol.uppercase()
            val normStrike = normalizeStrike(inst.strike, sym)
            sym.endsWith("CE") &&
              (abs(normStrike - strike) < step * 0.35 || sym.endsWith("${strikeIntStr}CE"))
          }
        val putMatch =
          activeExpiryOptions.firstOrNull { inst ->
            val sym = inst.symbol.uppercase()
            val normStrike = normalizeStrike(inst.strike, sym)
            sym.endsWith("PE") &&
              (abs(normStrike - strike) < step * 0.35 || sym.endsWith("${strikeIntStr}PE"))
          }

        val callQuote = callMatch?.let { liveQuotesByToken[it.token] }
        val putQuote = putMatch?.let { liveQuotesByToken[it.token] }

        val resolvedCallLtp =
          callQuote?.ltp?.takeIf { it > 0.0 }?.let { round2(it) } ?: round2(callGreeks.price)
        val resolvedCallChg =
          callQuote?.takeIf { it.ltp > 0.0 }?.changePct?.let { round2(it) } ?: 0.0
        val resolvedCallOi = callQuote?.openInterest ?: 0L

        val resolvedPutLtp =
          putQuote?.ltp?.takeIf { it > 0.0 }?.let { round2(it) } ?: round2(putGreeks.price)
        val resolvedPutChg =
          putQuote?.takeIf { it.ltp > 0.0 }?.changePct?.let { round2(it) } ?: 0.0
        val resolvedPutOi = putQuote?.openInterest ?: 0L

        totalCallOi += resolvedCallOi
        totalPutOi += resolvedPutOi

        OptionChainStrikeRow(
          strikePrice = strike,
          isAtm = isAtm,
          callToken = callMatch?.token.orEmpty(),
          callSymbol = callMatch?.symbol ?: "$cleanRoot ${formatStrike(strike)} CE",
          callLtp = resolvedCallLtp,
          callChangePct = resolvedCallChg,
          callOi = resolvedCallOi,
          callDelta = round2(callGreeks.delta),
          callIv = round2(iv * 100.0),
          putToken = putMatch?.token.orEmpty(),
          putSymbol = putMatch?.symbol ?: "$cleanRoot ${formatStrike(strike)} PE",
          putLtp = resolvedPutLtp,
          putChangePct = resolvedPutChg,
          putOi = resolvedPutOi,
          putDelta = round2(putGreeks.delta),
          putIv = round2(iv * 100.0),
        )
      }

    val pcr =
      if (totalCallOi > 0L) round2(totalPutOi.toDouble() / totalCallOi.toDouble())
      else 1.0

    // Compute Max Pain strike when real OI exists across strikes, otherwise ATM strike
    val maxPain =
      if (totalCallOi + totalPutOi > 0L) {
        strikeRows.minByOrNull { candidateRow ->
          val k = candidateRow.strikePrice
          strikeRows.sumOf { r ->
            val callPain = max(0.0, k - r.strikePrice) * r.callOi.toDouble()
            val putPain = max(0.0, r.strikePrice - k) * r.putOi.toDouble()
            callPain + putPain
          }
        }?.strikePrice ?: atmStrike
      } else {
        atmStrike
      }

    val resolvedExchange =
      exchangeSegmentHint?.takeIf { it.isNotBlank() }
        ?: activeExpiryOptions.firstOrNull()?.exchangeSegment?.takeIf { it.isNotBlank() }
        ?: when {
          cleanRoot == "SENSEX" || cleanRoot == "BANKEX" -> "BFO"
          cleanRoot in setOf("GOLD", "GOLDM", "CRUDEOIL", "CRUDEOILM", "NATURALGAS", "SILVER", "SILVERM") -> "MCX"
          else -> "NFO"
        }

    return OptionChainState(
      underlyingSymbol = cleanRoot,
      underlyingExchange = resolvedExchange,
      spotPrice = round2(safeSpot),
      atmStrike = atmStrike,
      impliedVolPct = round2(iv * 100.0),
      expiryLabel = nearestExpiry?.takeIf { it.isNotBlank() } ?: defaultExpiryScheduleLabel(cleanRoot, resolvedExchange),
      pcr = pcr,
      maxPainStrike = maxPain,
      strikes = strikeRows,
    )
  }

  private fun round2(v: Double): Double = (v * 100.0).roundToInt() / 100.0
  private fun round4(v: Double): Double = (v * 10000.0).roundToInt() / 10000.0
}
