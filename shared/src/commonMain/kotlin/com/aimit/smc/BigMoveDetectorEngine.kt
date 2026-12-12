package com.aimit.smc

import com.aimit.domain.model.CandlePoint
import com.aimit.domain.model.ResearchSignalAction
import com.aimit.network.IstDateTimeUtil
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Deterministic, causal Big-Move Detector ported 1:1 from Python (`config.py`, `indicators.py`, `detector.py`).
 *
 * Pipeline stages:
 *   Liquidity Sweep -> CHoCH/BOS -> Displacement (+FVG) -> CVD & 15m Causal HTF Bias ->
 *   Order-Block Retest -> Risk/Space/Opposing-OB Gates -> ENTRY (TP1 1R -> BE, TP2 3R).
 *
 * Runs in a single linear O(N) pass so mobile inference & historical accuracy audit run in < 2ms.
 */
object BigMoveDetectorEngine {

  data class DetectorParams(
    val atrLen: Int = 14,
    val dispMult: Double = 1.3,
    val bodyRatio: Double = 0.6,
    val swingLen: Int = 5,
    val sweepWin: Int = 25,
    val dispWin: Int = 3,
    val retestWin: Int = 30,
    val obLookback: Int = 15,
    val needFvg: Boolean = true,
    val useCvd: Boolean = true,
    val cvdLen: Int = 12,
    val htfRuleMinutes: Int = 15,
    val htfPivot: Int = 2,
    val slBufferAtr: Double = 0.1,
    val maxSlAtr: Double = 2.5,
    val tp1R: Double = 1.0,
    val tp2R: Double = 3.0,
    val minSpaceR: Double = 2.0,
    val oppObAtr: Double = 1.0,
    val beOnTp1: Boolean = true,
    val maxSignalsPerDay: Int = 2,
    val maxConsecSl: Int = 2,
    val sessionStartMin: Int = 9 * 60 + 30,  // 09:30 IST
    val sessionEndMin: Int = 15 * 60,        // 15:00 IST
    val squareOffMin: Int = 15 * 60 + 15,    // 15:15 IST
    val enforceSessionFilter: Boolean = true,
  ) {
    companion object {
      fun forMarket(
        exchangeSegment: String,
        timeframe: String,
        enforceSessionFilter: Boolean = true,
      ): DetectorParams {
        val tf = timeframe.lowercase()
        val isIntradayFilter = enforceSessionFilter && tf != "1d" && tf != "1h"
        return if (exchangeSegment.equals("MCX", ignoreCase = true)) {
          DetectorParams(
            sessionStartMin = 9 * 60 + 30,
            sessionEndMin = 23 * 60,
            squareOffMin = 23 * 60 + 25,
            enforceSessionFilter = isIntradayFilter,
          )
        } else {
          DetectorParams(enforceSessionFilter = isIntradayFilter)
        }
      }
    }
  }

  data class IndicatorSeries(
    val atr: DoubleArray,
    val bullDisp: BooleanArray,
    val bearDisp: BooleanArray,
    val bullFvg: BooleanArray,
    val bearFvg: BooleanArray,
    val cvd: DoubleArray,
    val cvdUp: BooleanArray,
    val cvdDn: BooleanArray,
    val cvdZ: DoubleArray,
    val htfBias: IntArray,
    val coveragePct: Int,
  )

  data class OrderBlockRecord(
    val direction: Int, // +1 bullish, -1 bearish
    val low: Double,
    val high: Double,
    val barIdx: Int,
  )

  private data class SwingPoint(
    val price: Double,
    var swept: Boolean = false,
    val barIdx: Int = 0,
  )

  private data class PendingSetup(
    val dir: Int,
    val bar: Int,
    val zoneLow: Double,
    val zoneHigh: Double,
    val stopLoss: Double,
    val confidencePct: Int,
    val checklist: StrategyChecklist,
    val obFvgOverlap: Boolean,
    val cvdZ: Double,
  )

  private data class OpenPosition(
    val dir: Int,
    val entry: Double,
    var stopLoss: Double,
    val origRisk: Double,
    val tp1: Double,
    val tp2: Double,
    var tp1Hit: Boolean = false,
    val entryTimestampMs: Long,
    val zoneLow: Double,
    val zoneHigh: Double,
    val confidencePct: Int,
    val checklist: StrategyChecklist,
    val obFvgOverlap: Boolean,
    val cvdZ: Double,
  )

  data class DetectorEvent(
    val timestampMs: Long,
    val status: DetectorStage,
    val direction: ResearchSignalAction?,
    val entryPrice: Double? = null,
    val exitPrice: Double? = null,
    val zoneLow: Double? = null,
    val zoneHigh: Double? = null,
    val stopLoss: Double? = null,
    val tp1: Double? = null,
    val tp2: Double? = null,
    val confidencePct: Int = 0,
    val checklist: StrategyChecklist = StrategyChecklist(),
    val obFvgOverlap: Boolean = false,
    val cvdZ: Double = 0.0,
    val result: String? = null,
    val rMultiple: Double = 0.0,
    val reason: String = "",
  )

  data class EvaluationResult(
    val snapshot: DetectorStateSnapshot,
    val indicators: IndicatorSeries,
    val events: List<DetectorEvent>,
    val trades: List<DetectorClosedTrade>,
    val freshObs: List<OrderBlockRecord>,
    val activeSetupZone: Pair<Double, Double>?,
  )

  fun computeIndicators(
    candles: List<CandlePoint>,
    params: DetectorParams = DetectorParams(),
    realTickDeltas: List<Double?>? = null,
    externalHtf15mCandles: List<CandlePoint>? = null,
    timeframe: String = "5m",
  ): IndicatorSeries {
    val n = candles.size
    if (n == 0) {
      return IndicatorSeries(
        atr = DoubleArray(0),
        bullDisp = BooleanArray(0),
        bearDisp = BooleanArray(0),
        bullFvg = BooleanArray(0),
        bearFvg = BooleanArray(0),
        cvd = DoubleArray(0),
        cvdUp = BooleanArray(0),
        cvdDn = BooleanArray(0),
        cvdZ = DoubleArray(0),
        htfBias = IntArray(0),
        coveragePct = 0,
      )
    }

    // 1. Wilder's ATR: tr.ewm(alpha=1/atr_len, adjust=False, min_periods=atr_len).mean()
    val atr = DoubleArray(n) { Double.NaN }
    var ewmAtr = candles[0].high - candles[0].low
    val alphaAtr = 1.0 / params.atrLen.coerceAtLeast(1)
    if (params.atrLen <= 1) atr[0] = ewmAtr
    for (i in 1 until n) {
      val c = candles[i]
      val prevC = candles[i - 1].close
      val tr = max(c.high - c.low, max(abs(c.high - prevC), abs(c.low - prevC)))
      ewmAtr = alphaAtr * tr + (1.0 - alphaAtr) * ewmAtr
      if (i + 1 >= params.atrLen) {
        atr[i] = ewmAtr
      }
    }

    // 2. Displacement
    val bullDisp = BooleanArray(n)
    val bearDisp = BooleanArray(n)
    for (i in 0 until n) {
      val a = atr[i]
      if (!a.isNaN() && a > 0.0) {
        val c = candles[i]
        val body = abs(c.close - c.open)
        val rng = max(c.high - c.low, 1e-9)
        val big = body >= params.dispMult * a && (body / rng) >= params.bodyRatio
        bullDisp[i] = big && c.close > c.open
        bearDisp[i] = big && c.close < c.open
      }
    }

    // 3. Fair Value Gap (FVG)
    val bullFvg = BooleanArray(n)
    val bearFvg = BooleanArray(n)
    for (i in 2 until n) {
      bullFvg[i] = candles[i].low > candles[i - 2].high
      bearFvg[i] = candles[i].high < candles[i - 2].low
    }

    // 4. CVD (real tick deltas merged with candle delta proxy)
    val mergedCvd = TickCvdEngine.mergeCvd(candles, realTickDeltas)
    val cvd = mergedCvd.cumulativeCvd
    val cvdEma = DoubleArray(n)
    val kEma = 2.0 / (24.0 + 1.0)
    cvdEma[0] = cvd[0]
    for (i in 1 until n) {
      cvdEma[i] = kEma * cvd[i] + (1.0 - kEma) * cvdEma[i - 1]
    }

    // Delta series = diff(cvd), matching pandas cvd.diff().rolling(100, min_periods=20).std()
    val deltaDiff = DoubleArray(n) { if (it == 0) Double.NaN else cvd[it] - cvd[it - 1] }
    val scale = rollingSampleStd(deltaDiff, window = 100, minPeriods = 20)
    val cvdUp = BooleanArray(n)
    val cvdDn = BooleanArray(n)
    val cvdZ = DoubleArray(n)
    val sqrtLen = sqrt(params.cvdLen.coerceAtLeast(1).toDouble())
    for (i in params.cvdLen until n) {
      val diffCvd = cvd[i] - cvd[i - params.cvdLen]
      cvdUp[i] = diffCvd > 0.0 && cvd[i] > cvdEma[i]
      cvdDn[i] = diffCvd < 0.0 && cvd[i] < cvdEma[i]
      val s = scale[i]
      cvdZ[i] = if (!s.isNaN() && s > 1e-9) diffCvd / (s * sqrtLen) else 0.0
    }

    // 5. Causal 15m HTF bias
    val htfBias = computeCausalHtfBias(candles, params, externalHtf15mCandles, timeframe)

    return IndicatorSeries(
      atr = atr,
      bullDisp = bullDisp,
      bearDisp = bearDisp,
      bullFvg = bullFvg,
      bearFvg = bearFvg,
      cvd = cvd,
      cvdUp = cvdUp,
      cvdDn = cvdDn,
      cvdZ = cvdZ,
      htfBias = htfBias,
      coveragePct = mergedCvd.coveragePct,
    )
  }

  fun evaluate(
    candles: List<CandlePoint>,
    params: DetectorParams = DetectorParams(),
    realTickDeltas: List<Double?>? = null,
    externalHtf15mCandles: List<CandlePoint>? = null,
    timeframe: String = "5m",
  ): EvaluationResult {
    val ind = computeIndicators(candles, params, realTickDeltas, externalHtf15mCandles, timeframe)
    val n = candles.size
    if (n == 0) {
      return EvaluationResult(
        snapshot = DetectorStateSnapshot(reason = "No candles available"),
        indicators = ind,
        events = emptyList(),
        trades = emptyList(),
        freshObs = emptyList(),
        activeSetupZone = null,
      )
    }

    val swingsH = ArrayList<SwingPoint>()
    val swingsL = ArrayList<SwingPoint>()
    val freshObs = ArrayList<OrderBlockRecord>()
    val events = ArrayList<DetectorEvent>()
    val trades = ArrayList<DetectorClosedTrade>()

    var ssBar: Int? = null
    var ssPx: Double? = null
    var bsBar: Int? = null
    var bsPx: Double? = null
    var pend: PendingSetup? = null
    var pos: OpenPosition? = null

    var curIstDay = Long.MIN_VALUE
    var sigsToday = 0
    var consecSl = 0
    var currentStage = DetectorStage.IDLE
    var latestStageReason = "Scanning structure for sweep + CHoCH/BOS"
    var latestChecklist = StrategyChecklist(session = isInSession(candles.last().timestampMs, params))
    var latestDirection: ResearchSignalAction? = null

    fun isDailyLocked(): Boolean =
      sigsToday >= params.maxSignalsPerDay || consecSl >= params.maxConsecSl

    fun dirLabel(d: Int): ResearchSignalAction =
      if (d > 0) ResearchSignalAction.BUY else ResearchSignalAction.SELL

    fun managePosition(i: Int) {
      val p = pos ?: return
      val bar = candles[i]
      val d = p.dir
      val slHit = (d == 1 && bar.low <= p.stopLoss) || (d == -1 && bar.high >= p.stopLoss)
      val tp1Now = !p.tp1Hit && ((d == 1 && bar.high >= p.tp1) || (d == -1 && bar.low <= p.tp1))
      val tp2Hit = (d == 1 && bar.high >= p.tp2) || (d == -1 && bar.low <= p.tp2)

      val exitPx: Double?
      val result: String?
      when {
        // Conservative rule: if SL and TP occur in same candle, SL hits first
        slHit -> {
          exitPx = p.stopLoss
          result = if (p.tp1Hit && abs(p.stopLoss - p.entry) < 1e-6) "BE" else "SL"
        }
        tp2Hit -> {
          exitPx = p.tp2
          result = "TP2"
        }
        params.enforceSessionFilter && istMinuteOfDay(bar.timestampMs) >= params.squareOffMin -> {
          exitPx = bar.close
          result = "SQUARE_OFF"
        }
        else -> {
          exitPx = null
          result = null
        }
      }

      if (exitPx != null && result != null) {
        val rMult = d * (exitPx - p.entry) / max(p.origRisk, 1e-9)
        if (result == "SL") consecSl += 1 else consecSl = 0
        trades.add(
          DetectorClosedTrade(
            timestampMs = bar.timestampMs,
            entryTimestampMs = p.entryTimestampMs,
            direction = dirLabel(d),
            entryPrice = p.entry,
            exitPrice = exitPx,
            result = result,
            rMultiple = ((rMult * 100.0).roundToInt() / 100.0),
          )
        )
        events.add(
          DetectorEvent(
            timestampMs = bar.timestampMs,
            status = DetectorStage.TRADE_CLOSED,
            direction = dirLabel(d),
            entryPrice = p.entry,
            exitPrice = exitPx,
            zoneLow = p.zoneLow,
            zoneHigh = p.zoneHigh,
            stopLoss = p.stopLoss,
            tp1 = p.tp1,
            tp2 = p.tp2,
            confidencePct = p.confidencePct,
            checklist = p.checklist,
            obFvgOverlap = p.obFvgOverlap,
            cvdZ = p.cvdZ,
            result = result,
            rMultiple = ((rMult * 100.0).roundToInt() / 100.0),
            reason = "Trade closed: $result (${if (rMult >= 0) "+" else ""}${format2(rMult)}R)",
          )
        )
        pos = null
        currentStage = DetectorStage.TRADE_CLOSED
        latestStageReason = "Closed $result (${format2(rMult)}R)"
        return
      }

      if (tp1Now) {
        p.tp1Hit = true
        if (params.beOnTp1) {
          p.stopLoss = p.entry
        }
        events.add(
          DetectorEvent(
            timestampMs = bar.timestampMs,
            status = DetectorStage.TAKE_PROFIT_WARNING,
            direction = dirLabel(d),
            entryPrice = p.entry,
            zoneLow = p.zoneLow,
            zoneHigh = p.zoneHigh,
            stopLoss = p.stopLoss,
            tp1 = p.tp1,
            tp2 = p.tp2,
            confidencePct = p.confidencePct,
            checklist = p.checklist,
            obFvgOverlap = p.obFvgOverlap,
            cvdZ = p.cvdZ,
            reason = "TP1 (1R) hit — SL moved to breakeven ${format2(p.entry)}",
          )
        )
        currentStage = DetectorStage.TAKE_PROFIT_WARNING
        latestStageReason = "TP1 hit, SL at breakeven ${format2(p.entry)}"
      }
    }

    fun updateSwings(i: Int) {
      val s = params.swingLen
      if (i < 2 * s) return
      val c = i - s
      var isHigh = true
      var isLow = true
      val hc = candles[c].high
      val lc = candles[c].low
      for (k in (c - s) until c) {
        if (candles[k].high >= hc) isHigh = false
        if (candles[k].low <= lc) isLow = false
      }
      for (k in (c + 1)..i) {
        if (candles[k].high > hc) isHigh = false
        if (candles[k].low < lc) isLow = false
      }
      if (isHigh) {
        swingsH.add(SwingPoint(price = hc, swept = false, barIdx = c))
        if (swingsH.size > 12) swingsH.removeAt(0)
      }
      if (isLow) {
        swingsL.add(SwingPoint(price = lc, swept = false, barIdx = c))
        if (swingsL.size > 12) swingsL.removeAt(0)
      }
      val curHigh = candles[i].high
      val curLow = candles[i].low
      swingsH.forEach { if (curHigh > it.price) it.swept = true }
      swingsL.forEach { if (curLow < it.price) it.swept = true }
    }

    fun updateFreshObs(i: Int) {
      val closeI = candles[i].close
      freshObs.removeAll { ob ->
        (i - ob.barIdx) > 300 ||
          (ob.direction == 1 && closeI < ob.low) ||
          (ob.direction == -1 && closeI > ob.high)
      }
      val dBar = i - 1
      if (dBar < 1) return
      if (ind.bullDisp[dBar]) {
        findObZone(candles, dBar, 1, params.obLookback)?.let { freshObs.add(it) }
      }
      if (ind.bearDisp[dBar]) {
        findObZone(candles, dBar, -1, params.obLookback)?.let { freshObs.add(it) }
      }
    }

    fun checkRisk(i: Int, dir: Int, entry: Double, sl: Double): String? {
      val atrVal = ind.atr[i]
      if (atrVal.isNaN() || atrVal <= 0.0) return "atr warmup"
      val risk = abs(entry - sl)
      if (risk <= 0.0 || risk > params.maxSlAtr * atrVal) return "sl distance"
      if (isDailyLocked()) {
        return "daily lock (sig $sigsToday/${params.maxSignalsPerDay}, SL $consecSl/${params.maxConsecSl})"
      }
      val nearestLiquidity =
        if (dir == 1) {
          swingsH.filter { !it.swept && it.price > entry }.minOfOrNull { it.price }
        } else {
          swingsL.filter { !it.swept && it.price < entry }.maxOfOrNull { it.price }
        }
      if (nearestLiquidity != null && (dAbsRoom(dir, entry, nearestLiquidity) / risk) < params.minSpaceR) {
        return "<2R to liquidity"
      }
      val oppBlocked =
        freshObs.any { ob ->
          ob.direction == -dir &&
            if (dir == 1) ob.high >= entry && (ob.low - entry) <= params.oppObAtr * atrVal
            else ob.low <= entry && (entry - ob.high) <= params.oppObAtr * atrVal
        }
      if (oppBlocked) return "opposing OB nearby"
      return null
    }

    fun trySetup(i: Int) {
      val bar = candles[i]
      val prevClose = if (i > 0) candles[i - 1].close else bar.close
      val bullBrk = swingsH.isNotEmpty() && bar.close > swingsH.last().price && prevClose <= swingsH.last().price
      val bearBrk = swingsL.isNotEmpty() && bar.close < swingsL.last().price && prevClose >= swingsL.last().price

      var d = 0
      var swBar: Int? = null
      var swPx: Double? = null
      if (bullBrk && ssBar != null && (i - ssBar!!) <= params.sweepWin) {
        d = 1
        swBar = ssBar
        swPx = ssPx
      } else if (bearBrk && bsBar != null && (i - bsBar!!) <= params.sweepWin) {
        d = -1
        swBar = bsBar
        swPx = bsPx
      }
      if (d == 0 || swBar == null || swPx == null) return

      val a0 = max(swBar, i - params.dispWin)
      var dispBar: Int? = null
      for (k in i downTo a0) {
        if ((d == 1 && ind.bullDisp[k]) || (d == -1 && ind.bearDisp[k])) {
          dispBar = k
          break
        }
      }
      val fvgIndices =
        (a0..i).filter { k ->
          (d == 1 && ind.bullFvg[k]) || (d == -1 && ind.bearFvg[k])
        }
      val fvgOk = !params.needFvg || fvgIndices.isNotEmpty()
      val cvdOk = !params.useCvd || (if (d == 1) ind.cvdUp[i] else ind.cvdDn[i])
      val biasOk = d * ind.htfBias[i] >= 0
      val sessionOk = isInSession(bar.timestampMs, params)

      val cl =
        StrategyChecklist(
          sweep = true,
          structureBreak = true,
          displacement = dispBar != null,
          fvg = fvgOk,
          cvd = cvdOk,
          htfBias = biasOk,
          session = sessionOk,
        )
      latestChecklist = cl
      latestDirection = dirLabel(d)

      if (!cl.allPassed || dispBar == null) {
        latestStageReason = missingReason(cl)
        if (sessionOk) {
          currentStage = DetectorStage.NO_TRADE
        }
        return
      }

      val ob = findObZone(candles, dispBar, d, params.obLookback)
      val atrVal = ind.atr[i]
      if (ob == null || atrVal.isNaN() || atrVal <= 0.0) {
        latestStageReason = if (ob == null) "no opposing OB before displacement" else "ATR warmup"
        return
      }

      val zlo = ob.low
      val zhi = ob.high
      val sl =
        if (d == 1) min(zlo, swPx) - params.slBufferAtr * atrVal
        else max(zhi, swPx) + params.slBufferAtr * atrVal

      var overlap = false
      for (fk in fvgIndices) {
        if (fk >= 2) {
          val glo = if (d == 1) candles[fk - 2].high else candles[fk].high
          val ghi = if (d == 1) candles[fk].low else candles[fk - 2].low
          if (max(zlo, glo) < min(zhi, ghi)) {
            overlap = true
            break
          }
        }
      }

      val cvdScore = min(max(d * ind.cvdZ[i], 0.0) / 1.5, 1.0)
      val conf =
        (70.0 * (cl.passedCount / 7.0) + (if (overlap) 15.0 else 0.0) + 15.0 * cvdScore)
          .roundToInt()
          .coerceIn(50, 99)

      pend =
        PendingSetup(
          dir = d,
          bar = i,
          zoneLow = zlo,
          zoneHigh = zhi,
          stopLoss = sl,
          confidencePct = conf,
          checklist = cl,
          obFvgOverlap = overlap,
          cvdZ = ind.cvdZ[i],
        )
      if (d == 1) {
        ssBar = null
        ssPx = null
      } else {
        bsBar = null
        bsPx = null
      }

      currentStage = DetectorStage.ARMED
      latestStageReason = "ARMED ${dirLabel(d).label} — waiting OB retest [${format2(zlo)} – ${format2(zhi)}]"
      events.add(
        DetectorEvent(
          timestampMs = bar.timestampMs,
          status = DetectorStage.ARMED,
          direction = dirLabel(d),
          zoneLow = zlo,
          zoneHigh = zhi,
          stopLoss = sl,
          confidencePct = conf,
          checklist = cl,
          obFvgOverlap = overlap,
          cvdZ = ind.cvdZ[i],
          reason = latestStageReason,
        )
      )
    }

    fun checkRetest(i: Int) {
      val q = pend ?: return
      if (i <= q.bar) return
      val bar = candles[i]
      val d = q.dir
      val sessionExpired = params.enforceSessionFilter && istMinuteOfDay(bar.timestampMs) >= params.sessionEndMin
      val ageExpired = (i - q.bar) > params.retestWin
      val brokenZone = (d == 1 && bar.close < q.zoneLow) || (d == -1 && bar.close > q.zoneHigh)
      if (sessionExpired || ageExpired || brokenZone) {
        pend = null
        currentStage = DetectorStage.NO_TRADE
        latestStageReason =
          when {
            sessionExpired -> "Armed zone expired at session close"
            ageExpired -> "Armed OB retest timed out (>${params.retestWin} bars)"
            else -> "OB invalidated on close through zone"
          }
        events.add(
          DetectorEvent(
            timestampMs = bar.timestampMs,
            status = DetectorStage.NO_TRADE,
            direction = dirLabel(d),
            zoneLow = q.zoneLow,
            zoneHigh = q.zoneHigh,
            checklist = q.checklist,
            reason = latestStageReason,
          )
        )
        return
      }

      val touched =
        if (d == 1) bar.low <= q.zoneHigh && bar.close > q.zoneLow
        else bar.high >= q.zoneLow && bar.close < q.zoneHigh
      if (!touched) return

      pend = null
      val entry = bar.close
      val rejectReason = checkRisk(i, d, entry, q.stopLoss)
      if (rejectReason != null || !q.checklist.allPassed) {
        val reason = rejectReason ?: missingReason(q.checklist)
        currentStage = DetectorStage.NO_TRADE
        latestStageReason = "Entry blocked: $reason"
        events.add(
          DetectorEvent(
            timestampMs = bar.timestampMs,
            status = DetectorStage.NO_TRADE,
            direction = dirLabel(d),
            entryPrice = entry,
            zoneLow = q.zoneLow,
            zoneHigh = q.zoneHigh,
            stopLoss = q.stopLoss,
            confidencePct = q.confidencePct,
            checklist = q.checklist,
            obFvgOverlap = q.obFvgOverlap,
            cvdZ = q.cvdZ,
            reason = latestStageReason,
          )
        )
        return
      }

      val risk = abs(entry - q.stopLoss)
      val tp1 = entry + d * risk * params.tp1R
      val tp2 = entry + d * risk * params.tp2R
      sigsToday += 1
      pos =
        OpenPosition(
          dir = d,
          entry = entry,
          stopLoss = q.stopLoss,
          origRisk = risk,
          tp1 = tp1,
          tp2 = tp2,
          tp1Hit = false,
          entryTimestampMs = bar.timestampMs,
          zoneLow = q.zoneLow,
          zoneHigh = q.zoneHigh,
          confidencePct = q.confidencePct,
          checklist = q.checklist,
          obFvgOverlap = q.obFvgOverlap,
          cvdZ = q.cvdZ,
        )
      currentStage = DetectorStage.ENTRY
      latestStageReason =
        "OB retest confirmed @ ${format2(entry)} (SL ${format2(q.stopLoss)} | TP1 ${format2(tp1)} | TP2 ${format2(tp2)})"
      events.add(
        DetectorEvent(
          timestampMs = bar.timestampMs,
          status = DetectorStage.ENTRY,
          direction = dirLabel(d),
          entryPrice = entry,
          zoneLow = q.zoneLow,
          zoneHigh = q.zoneHigh,
          stopLoss = q.stopLoss,
          tp1 = tp1,
          tp2 = tp2,
          confidencePct = q.confidencePct,
          checklist = q.checklist,
          obFvgOverlap = q.obFvgOverlap,
          cvdZ = q.cvdZ,
          reason = latestStageReason,
        )
      )
    }

    for (i in 0 until n) {
      val bar = candles[i]
      val istDay = IstDateTimeUtil.startOfIstDayMs(bar.timestampMs)
      if (istDay != curIstDay) {
        curIstDay = istDay
        sigsToday = 0
        consecSl = 0
        if (pos == null && pend == null) {
          currentStage = DetectorStage.IDLE
        }
      }

      if (pos != null) {
        managePosition(i)
      }
      updateSwings(i)
      updateFreshObs(i)

      // Mark liquidity sweeps on bar i
      if (swingsH.isNotEmpty() && bar.high > swingsH.last().price && bar.close < swingsH.last().price) {
        swingsH.last().swept = true
        bsBar = i
        bsPx = bar.high
        if (isInSession(bar.timestampMs, params) && pos == null && pend == null) {
          currentStage = DetectorStage.WATCH
          latestDirection = ResearchSignalAction.SELL
          latestStageReason = "BSL swept @ ${format2(swingsH.last().price)} — watching Bearish CHoCH/BOS"
          latestChecklist =
            StrategyChecklist(
              sweep = true,
              cvd = ind.cvdDn[i],
              htfBias = -ind.htfBias[i] >= 0,
              session = true,
            )
          events.add(
            DetectorEvent(
              timestampMs = bar.timestampMs,
              status = DetectorStage.WATCH,
              direction = ResearchSignalAction.SELL,
              zoneLow = swingsH.last().price,
              zoneHigh = bar.high,
              checklist = latestChecklist,
              reason = latestStageReason,
            )
          )
        }
      }
      if (swingsL.isNotEmpty() && bar.low < swingsL.last().price && bar.close > swingsL.last().price) {
        swingsL.last().swept = true
        ssBar = i
        ssPx = bar.low
        if (isInSession(bar.timestampMs, params) && pos == null && pend == null) {
          currentStage = DetectorStage.WATCH
          latestDirection = ResearchSignalAction.BUY
          latestStageReason = "SSL swept @ ${format2(swingsL.last().price)} — watching Bullish CHoCH/BOS"
          latestChecklist =
            StrategyChecklist(
              sweep = true,
              cvd = ind.cvdUp[i],
              htfBias = ind.htfBias[i] >= 0,
              session = true,
            )
          events.add(
            DetectorEvent(
              timestampMs = bar.timestampMs,
              status = DetectorStage.WATCH,
              direction = ResearchSignalAction.BUY,
              zoneLow = bar.low,
              zoneHigh = swingsL.last().price,
              checklist = latestChecklist,
              reason = latestStageReason,
            )
          )
        }
      }

      if (pos == null && pend == null) {
        trySetup(i)
      }
      if (pend != null) {
        checkRetest(i)
      }
    }

    val lastIdx = n - 1
    val lastBar = candles[lastIdx]
    val sessionNow = isInSession(lastBar.timestampMs, params)
    val atrLast = ind.atr[lastIdx].takeIf { !it.isNaN() } ?: 0.0

    val activePos = pos
    val activePend = pend
    val activeSweepBull = ssBar != null && (lastIdx - ssBar!!) <= params.sweepWin
    val activeSweepBear = bsBar != null && (lastIdx - bsBar!!) <= params.sweepWin

    val snapshot: DetectorStateSnapshot =
      when {
        activePos != null ->
          DetectorStateSnapshot(
            stage = if (activePos.tp1Hit) DetectorStage.TAKE_PROFIT_WARNING else DetectorStage.ENTRY,
            direction = dirLabel(activePos.dir),
            entryZoneLow = activePos.zoneLow,
            entryZoneHigh = activePos.zoneHigh,
            stopLoss = round2(activePos.stopLoss),
            tp1 = round2(activePos.tp1),
            tp2 = round2(activePos.tp2),
            tp1Hit = activePos.tp1Hit,
            riskReward = params.tp2R,
            confidencePct = activePos.confidencePct,
            checklist = activePos.checklist,
            cvdZ = round2(ind.cvdZ[lastIdx]),
            cvdCoveragePct = ind.coveragePct,
            obFvgOverlap = activePos.obFvgOverlap,
            signalsToday = sigsToday,
            consecSl = consecSl,
            maxSignalsPerDay = params.maxSignalsPerDay,
            maxConsecSl = params.maxConsecSl,
            isDailyLocked = isDailyLocked(),
            htfBiasValue = ind.htfBias[lastIdx],
            atrWilder = round2(atrLast),
            freshObCount = freshObs.size,
            reason = latestStageReason,
            recentTrades = trades.takeLast(12),
          )
        activePend != null -> {
          val estEntry = if (activePend.dir == 1) activePend.zoneHigh else activePend.zoneLow
          val estRisk = max(abs(estEntry - activePend.stopLoss), atrLast * 0.5)
          val estTp1 = estEntry + activePend.dir * estRisk * params.tp1R
          val estTp2 = estEntry + activePend.dir * estRisk * params.tp2R
          DetectorStateSnapshot(
            stage = DetectorStage.ARMED,
            direction = dirLabel(activePend.dir),
            entryZoneLow = round2(activePend.zoneLow),
            entryZoneHigh = round2(activePend.zoneHigh),
            stopLoss = round2(activePend.stopLoss),
            tp1 = round2(estTp1),
            tp2 = round2(estTp2),
            tp1Hit = false,
            riskReward = params.tp2R,
            confidencePct = activePend.confidencePct,
            checklist = activePend.checklist,
            cvdZ = round2(ind.cvdZ[lastIdx]),
            cvdCoveragePct = ind.coveragePct,
            obFvgOverlap = activePend.obFvgOverlap,
            signalsToday = sigsToday,
            consecSl = consecSl,
            maxSignalsPerDay = params.maxSignalsPerDay,
            maxConsecSl = params.maxConsecSl,
            isDailyLocked = isDailyLocked(),
            htfBiasValue = ind.htfBias[lastIdx],
            atrWilder = round2(atrLast),
            freshObCount = freshObs.size,
            reason = latestStageReason,
            recentTrades = trades.takeLast(12),
          )
        }
        else -> {
          val liveDir =
            when {
              activeSweepBull -> ResearchSignalAction.BUY
              activeSweepBear -> ResearchSignalAction.SELL
              else -> latestDirection
            }
          val liveChecklist =
            if (currentStage == DetectorStage.NO_TRADE) {
              latestChecklist.copy(session = sessionNow)
            } else {
              val dSign =
                when (liveDir) {
                  ResearchSignalAction.BUY -> 1
                  ResearchSignalAction.SELL -> -1
                  else -> 0
                }
              StrategyChecklist(
                sweep = activeSweepBull || activeSweepBear,
                structureBreak = false,
                displacement =
                  when (dSign) {
                    1 -> ind.bullDisp[lastIdx]
                    -1 -> ind.bearDisp[lastIdx]
                    else -> ind.bullDisp[lastIdx] || ind.bearDisp[lastIdx]
                  },
                fvg =
                  when (dSign) {
                    1 -> ind.bullFvg[lastIdx]
                    -1 -> ind.bearFvg[lastIdx]
                    else -> ind.bullFvg[lastIdx] || ind.bearFvg[lastIdx]
                  },
                cvd =
                  when (dSign) {
                    1 -> ind.cvdUp[lastIdx]
                    -1 -> ind.cvdDn[lastIdx]
                    else -> ind.cvdUp[lastIdx] || ind.cvdDn[lastIdx]
                  },
                htfBias =
                  if (dSign != 0) dSign * ind.htfBias[lastIdx] >= 0
                  else true,
                session = sessionNow,
              )
            }
          val resolvedStage =
            when {
              isDailyLocked() -> DetectorStage.NO_TRADE
              activeSweepBull || activeSweepBear -> DetectorStage.WATCH
              currentStage == DetectorStage.NO_TRADE || currentStage == DetectorStage.TRADE_CLOSED -> currentStage
              else -> DetectorStage.IDLE
            }
          val resolvedReason =
            when {
              isDailyLocked() ->
                "Daily Discipline Lock active (Signals $sigsToday/${params.maxSignalsPerDay}, Consec SL $consecSl/${params.maxConsecSl})"
              !sessionNow && params.enforceSessionFilter ->
                "Outside market entry window (${formatClock(params.sessionStartMin)}–${formatClock(params.sessionEndMin)} IST)"
              else -> latestStageReason
            }
          DetectorStateSnapshot(
            stage = resolvedStage,
            direction = liveDir,
            entryZoneLow = null,
            entryZoneHigh = null,
            stopLoss = null,
            tp1 = null,
            tp2 = null,
            tp1Hit = false,
            riskReward = params.tp2R,
            confidencePct = 0,
            checklist = liveChecklist,
            cvdZ = round2(ind.cvdZ[lastIdx]),
            cvdCoveragePct = ind.coveragePct,
            obFvgOverlap = false,
            signalsToday = sigsToday,
            consecSl = consecSl,
            maxSignalsPerDay = params.maxSignalsPerDay,
            maxConsecSl = params.maxConsecSl,
            isDailyLocked = isDailyLocked(),
            htfBiasValue = ind.htfBias[lastIdx],
            atrWilder = round2(atrLast),
            freshObCount = freshObs.size,
            reason = resolvedReason,
            recentTrades = trades.takeLast(12),
          )
        }
      }

    val setupZone =
      activePos?.let { it.zoneLow to it.zoneHigh } ?: activePend?.let { it.zoneLow to it.zoneHigh }

    return EvaluationResult(
      snapshot = snapshot,
      indicators = ind,
      events = events,
      trades = trades,
      freshObs = freshObs.toList(),
      activeSetupZone = setupZone,
    )
  }

  private fun findObZone(
    candles: List<CandlePoint>,
    dispBar: Int,
    dir: Int,
    lookback: Int,
  ): OrderBlockRecord? {
    val start = max(0, dispBar - lookback)
    for (k in dispBar - 1 downTo start) {
      val c = candles[k]
      val isOpp = if (dir == 1) c.close < c.open else c.close > c.open
      if (isOpp) {
        return OrderBlockRecord(direction = dir, low = c.low, high = c.high, barIdx = k)
      }
    }
    return null
  }

  private fun computeCausalHtfBias(
    baseCandles: List<CandlePoint>,
    params: DetectorParams,
    externalHtfCandles: List<CandlePoint>?,
    timeframe: String,
  ): IntArray {
    val n = baseCandles.size
    if (n == 0) return IntArray(0)

    val tfLower = timeframe.lowercase()
    val baseBarMs =
      when (tfLower) {
        "1m" -> 60_000L
        "5m" -> 300_000L
        "15m" -> 900_000L
        "1h" -> 3_600_000L
        "1d" -> 86_400_000L
        else ->
          if (n >= 2) (baseCandles[1].timestampMs - baseCandles[0].timestampMs).coerceAtLeast(60_000L)
          else 300_000L
      }
    val htfMs = params.htfRuleMinutes.coerceAtLeast(15) * 60_000L

    // Aggregate base candles into 15m buckets if external 15m isn't richer/provided
    data class HtfBar(val openMs: Long, var high: Double, var low: Double)

    val htfBars =
      if (!externalHtfCandles.isNullOrEmpty() && externalHtfCandles.size >= 5 && tfLower != "15m") {
        externalHtfCandles.map { HtfBar(it.timestampMs, it.high, it.low) }
      } else {
        val map = LinkedHashMap<Long, HtfBar>()
        for (c in baseCandles) {
          val bucket = TickCvdEngine.alignToIstBucket(c.timestampMs, htfMs)
          val existing = map[bucket]
          if (existing == null) {
            map[bucket] = HtfBar(bucket, c.high, c.low)
          } else {
            existing.high = max(existing.high, c.high)
            existing.low = min(existing.low, c.low)
          }
        }
        map.values.sortedBy { it.openMs }
      }

    if (htfBars.isEmpty()) return IntArray(n) { 0 }

    val p = params.htfPivot
    val ph = ArrayList<Double>()
    val pl = ArrayList<Double>()
    var curBias = 0
    val availTimes = LongArray(htfBars.size) { htfBars[it].openMs + htfMs }
    val biasAtAvail = IntArray(htfBars.size)

    for (k in htfBars.indices) {
      val j = k - p
      if (j >= p) {
        val hj = htfBars[j].high
        val lj = htfBars[j].low
        var isPh = true
        var isPl = true
        for (m in (j - p) until j) {
          if (htfBars[m].high >= hj) isPh = false
          if (htfBars[m].low <= lj) isPl = false
        }
        for (m in (j + 1)..k) {
          if (htfBars[m].high > hj) isPh = false
          if (htfBars[m].low < lj) isPl = false
        }
        if (isPh) ph.add(hj)
        if (isPl) pl.add(lj)
        if (ph.size >= 2 && pl.size >= 2) {
          val phLast = ph[ph.size - 1]
          val phPrev = ph[ph.size - 2]
          val plLast = pl[pl.size - 1]
          val plPrev = pl[pl.size - 2]
          curBias =
            when {
              phLast > phPrev && plLast > plPrev -> +1
              phLast < phPrev && plLast < plPrev -> -1
              else -> 0
            }
        }
      }
      biasAtAvail[k] = curBias
    }

    // Causal forward-fill: base bar at open `ts` sees HTF bars with availFrom <= ts + baseBarMs
    val out = IntArray(n)
    var hIdx = 0
    var activeBias = 0
    for (i in 0 until n) {
      val baseCloseMs = baseCandles[i].timestampMs + baseBarMs
      while (hIdx < availTimes.size && availTimes[hIdx] <= baseCloseMs) {
        activeBias = biasAtAvail[hIdx]
        hIdx++
      }
      out[i] = activeBias
    }
    return out
  }

  private fun rollingSampleStd(values: DoubleArray, window: Int, minPeriods: Int): DoubleArray {
    val n = values.size
    val out = DoubleArray(n) { Double.NaN }
    for (i in 0 until n) {
      val start = max(0, i - window + 1)
      var count = 0
      var mean = 0.0
      var m2 = 0.0
      for (k in start..i) {
        val x = values[k]
        if (!x.isNaN()) {
          count++
          val delta = x - mean
          mean += delta / count
          val delta2 = x - mean
          m2 += delta * delta2
        }
      }
      if (count >= minPeriods && count > 1) {
        out[i] = sqrt(m2 / (count - 1).toDouble())
      }
    }
    return out
  }

  private fun isInSession(timestampMs: Long, params: DetectorParams): Boolean {
    if (!params.enforceSessionFilter) return true
    val minOfDay = istMinuteOfDay(timestampMs)
    return minOfDay in params.sessionStartMin until params.sessionEndMin
  }

  private fun istMinuteOfDay(timestampMs: Long): Int {
    val parts = IstDateTimeUtil.epochMillisToIstParts(timestampMs)
    return parts.hour * 60 + parts.minute
  }

  private fun dAbsRoom(dir: Int, entry: Double, targetLevel: Double): Double =
    if (dir == 1) targetLevel - entry else entry - targetLevel

  private fun missingReason(cl: StrategyChecklist): String =
    when {
      !cl.session -> "outside session"
      !cl.displacement -> "no displacement"
      !cl.fvg -> "no FVG"
      !cl.cvd -> "CVD disagree"
      !cl.htfBias -> "15m bias opposes"
      !cl.sweep -> "no liquidity sweep"
      !cl.structureBreak -> "no CHoCH/BOS break"
      else -> "gate blocked"
    }

  private fun formatClock(minOfDay: Int): String {
    val h = (minOfDay / 60).toString().padStart(2, '0')
    val m = (minOfDay % 60).toString().padStart(2, '0')
    return "$h:$m"
  }

  private fun round2(v: Double): Double = (v * 100.0).roundToInt() / 100.0

  private fun format2(v: Double): String {
    val rounded = (v * 100.0).roundToInt() / 100.0
    val whole = rounded.toLong()
    val frac = abs(((rounded - whole) * 100.0).roundToInt()).toString().padStart(2, '0')
    return "$whole.$frac"
  }
}
