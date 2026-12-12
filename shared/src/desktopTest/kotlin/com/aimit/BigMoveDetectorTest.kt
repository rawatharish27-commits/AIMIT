package com.aimit

import com.aimit.domain.model.CandlePoint
import com.aimit.domain.model.ResearchSignalAction
import com.aimit.network.LiveMarketTick
import com.aimit.network.MarketDepthLevel
import com.aimit.smc.BigMoveDetectorEngine
import com.aimit.smc.DetectorStage
import com.aimit.smc.TickCvdEngine
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

object BigMoveTestFixtures {
  private val IST = ZoneId.of("Asia/Kolkata")

  fun istMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
    ZonedDateTime.of(year, month, day, hour, minute, 0, 0, IST).toInstant().toEpochMilli()

  /**
   * Builds a clean 5m intraday dataset with realistic ATR (~50 pts), exact isolated swing points
   * (no unintended secondary swing low/high after bars 20 & 29), followed by:
   * Bar 35: SSL Sweep (below 49,890 and close above) or non-sweep dip (low = 49,915)
   * Bar 36: Bearish Order Block candle [49,935 .. 49,972]
   * Bar 37: Bullish Displacement + CHoCH (> 50,080) + FVG (low 49,970 > bar[35].high 49,968) + OB Overlap
   * Bar 38 (optional): OB Retest into [49,935 .. 49,972] -> ENTRY
   * Bars 39-40 (optional): TP1 (1R -> BE) & TP2 (3R exit)
   */
  fun buildBullishBigMoveScenario(
    includeSweep: Boolean = true,
    includeRetest: Boolean = true,
    includeTp1AndTp2: Boolean = false,
    intervalMs: Long = 300_000L,
    startTsMs: Long = istMillis(2026, 4, 15, 9, 30),
    priceOffset: Double = 0.0,
  ): List<CandlePoint> {
    val out = ArrayList<CandlePoint>()
    for (i in 0 until 35) {
      val ts = startTsMs + i * intervalMs
      val bar =
        when (i) {
          20 -> CandlePoint(ts, 50_010.0 + priceOffset, 50_025.0 + priceOffset, 49_890.0 + priceOffset, 49_990.0 + priceOffset, 5_000L) // Strict isolated SSL
          29 -> CandlePoint(ts, 50_020.0 + priceOffset, 50_080.0 + priceOffset, 49_995.0 + priceOffset, 50_025.0 + priceOffset, 5_200L) // Strict isolated BSL
          in 21..34 -> {
            // Strictly monotonic lows (no secondary swingL) & decreasing highs after 29 (no secondary swingH)
            val lo = 49_950.0 + priceOffset + (i - 21) * 3.0
            val hi = (if (i < 29) 50_035.0 + (i - 21) * 3.0 else 50_060.0 - (i - 30) * 4.0) + priceOffset
            val o = lo + 12.0
            val c = hi - 10.0
            CandlePoint(ts, o, hi, lo, c, 4_500L)
          }
          else -> {
            val o = 50_000.0 + priceOffset
            val c = (if (i % 2 == 0) 50_022.0 else 49_988.0) + priceOffset
            CandlePoint(ts, o, maxOf(o, c) + 18.0, minOf(o, c) - 18.0, c, 4_500L)
          }
        }
      out.add(bar)
    }

    // Bar 35: Sweep bar below SSL -> close back above (or above when includeSweep=false)
    val sweepLow = (if (includeSweep) 49_878.0 else 49_915.0) + priceOffset
    out.add(
      CandlePoint(
        timestampMs = startTsMs + 35 * intervalMs,
        open = 49_962.0 + priceOffset,
        high = 49_968.0 + priceOffset,
        low = sweepLow,
        close = 49_956.0 + priceOffset,
        volume = 7_500L,
      )
    )

    // Bar 36: Bearish Order Block candle [49,935 .. 49,972] + offset
    out.add(
      CandlePoint(
        timestampMs = startTsMs + 36 * intervalMs,
        open = 49_960.0 + priceOffset,
        high = 49_972.0 + priceOffset,
        low = 49_935.0 + priceOffset,
        close = 49_940.0 + priceOffset,
        volume = 6_000L,
      )
    )

    // Bar 37: Bullish Displacement + CHoCH (> 50,080) + FVG (low 49,971 > bar[35].high 49,968) + OB Overlap
    out.add(
      CandlePoint(
        timestampMs = startTsMs + 37 * intervalMs,
        open = 49_972.0 + priceOffset,
        high = 50_140.0 + priceOffset,
        low = 49_971.0 + priceOffset,
        close = 50_132.0 + priceOffset,
        volume = 28_000L,
      )
    )

    if (includeRetest) {
      // Bar 38: OB Retest into [49,935 .. 49,972] without sweeping BSL -> ENTRY @ 49,985
      out.add(
        CandlePoint(
          timestampMs = startTsMs + 38 * intervalMs,
          open = 50_065.0 + priceOffset,
          high = 50_070.0 + priceOffset,
          low = 49_955.0 + priceOffset,
          close = 49_985.0 + priceOffset,
          volume = 14_000L,
        )
      )
    }

    if (includeRetest && includeTp1AndTp2) {
      // Bar 39: Hits TP1 (1R ~ 50,099) without hitting SL -> SL moves to Breakeven (49,985)
      out.add(
        CandlePoint(
          timestampMs = startTsMs + 39 * intervalMs,
          open = 49_985.0 + priceOffset,
          high = 50_135.0 + priceOffset,
          low = 49_978.0 + priceOffset,
          close = 50_120.0 + priceOffset,
          volume = 16_000L,
        )
      )
      // Bar 40: Hits TP2 (3R ~ 50,327) -> Closed TP2
      out.add(
        CandlePoint(
          timestampMs = startTsMs + 40 * intervalMs,
          open = 50_120.0 + priceOffset,
          high = 50_400.0 + priceOffset,
          low = 50_110.0 + priceOffset,
          close = 50_380.0 + priceOffset,
          volume = 22_000L,
        )
      )
    }

    return out
  }

  /**
   * Builds a clean mirrored Bearish Big-Move scenario:
   * BSL Sweep -> Bearish CHoCH + Displacement + FVG (+ OB overlap) -> optional OB Retest -> SELL ENTRY.
   */
  fun buildBearishBigMoveScenario(
    includeSweep: Boolean = true,
    includeRetest: Boolean = true,
    intervalMs: Long = 300_000L,
    startTsMs: Long = istMillis(2026, 4, 15, 9, 30),
  ): List<CandlePoint> {
    val out = ArrayList<CandlePoint>()
    for (i in 0 until 35) {
      val ts = startTsMs + i * intervalMs
      val bar =
        when (i) {
          20 -> CandlePoint(ts, 49_990.0, 50_110.0, 49_975.0, 50_010.0, 5_000L) // Strict isolated BSL at 50,110
          29 -> CandlePoint(ts, 49_980.0, 50_005.0, 49_920.0, 49_975.0, 5_200L) // Strict isolated SSL at 49,920
          in 21..34 -> {
            // Strictly monotonic highs (no secondary swingH) & rising lows after 29 (no secondary swingL)
            val hi = 50_050.0 - (i - 21) * 3.0
            val lo = if (i < 29) 49_965.0 - (i - 21) * 3.0 else 49_940.0 + (i - 30) * 4.0
            val o = hi - 12.0
            val c = lo + 10.0
            CandlePoint(ts, o, hi, lo, c, 4_500L)
          }
          else -> {
            val o = 50_000.0
            val c = if (i % 2 == 0) 49_978.0 else 50_012.0
            CandlePoint(ts, o, maxOf(o, c) + 18.0, minOf(o, c) - 18.0, c, 4_500L)
          }
        }
      out.add(bar)
    }

    // Bar 35: BSL Sweep above 50,110 -> close back below 50,110
    val sweepHigh = if (includeSweep) 50_122.0 else 50_085.0
    out.add(
      CandlePoint(
        timestampMs = startTsMs + 35 * intervalMs,
        open = 50_038.0,
        high = sweepHigh,
        low = 50_032.0,
        close = 50_044.0,
        volume = 7_500L,
      )
    )

    // Bar 36: Bullish Order Block candle [50,028 .. 50,065]
    out.add(
      CandlePoint(
        timestampMs = startTsMs + 36 * intervalMs,
        open = 50_040.0,
        high = 50_065.0,
        low = 50_028.0,
        close = 50_060.0,
        volume = 6_000L,
      )
    )

    // Bar 37: Bearish Displacement + CHoCH (< 49,920) + Bear FVG (high 50,029 < bar[35].low 50,032) + OB Overlap
    out.add(
      CandlePoint(
        timestampMs = startTsMs + 37 * intervalMs,
        open = 50_028.0,
        high = 50_029.0,
        low = 49_860.0,
        close = 49_868.0,
        volume = 28_000L,
      )
    )

    if (includeRetest) {
      // Bar 38: OB Retest into [50,028 .. 50,065] without sweeping SSL -> SELL ENTRY @ 50,015
      out.add(
        CandlePoint(
          timestampMs = startTsMs + 38 * intervalMs,
          open = 49_935.0,
          high = 50_045.0,
          low = 49_930.0,
          close = 50_015.0,
          volume = 14_000L,
        )
      )
    }

    return out
  }
}

class BigMoveDetectorTest {

  @Test
  fun detectorArmsOnChochDisplacementFvgAndEntersOnObRetest() {
    val armedCandles = BigMoveTestFixtures.buildBullishBigMoveScenario(includeSweep = true, includeRetest = false)
    val armedEval = BigMoveDetectorEngine.evaluate(armedCandles)
    assertEquals("Expected ARMED, got ${armedEval.snapshot}", DetectorStage.ARMED, armedEval.snapshot.stage)
    assertEquals(ResearchSignalAction.BUY, armedEval.snapshot.direction)
    assertTrue(armedEval.snapshot.checklist.allPassed)
    assertTrue(armedEval.snapshot.obFvgOverlap)
    assertNotNull(armedEval.snapshot.entryZoneLow)
    assertNotNull(armedEval.snapshot.entryZoneHigh)

    val entryCandles = BigMoveTestFixtures.buildBullishBigMoveScenario(includeSweep = true, includeRetest = true)
    val entryEval = BigMoveDetectorEngine.evaluate(entryCandles)
    assertEquals("Expected ENTRY, got ${entryEval.snapshot}", DetectorStage.ENTRY, entryEval.snapshot.stage)
    assertEquals(ResearchSignalAction.BUY, entryEval.snapshot.direction)
    assertTrue(entryEval.snapshot.checklist.allPassed)
    assertNotNull(entryEval.snapshot.stopLoss)
    assertNotNull(entryEval.snapshot.tp1)
    assertNotNull(entryEval.snapshot.tp2)
    assertTrue(entryEval.snapshot.stopLoss!! < 49_985.0)
    assertTrue(entryEval.snapshot.tp2!! > entryEval.snapshot.tp1!!)
    assertEquals(1, entryEval.snapshot.signalsToday)
  }

  @Test
  fun detectorStaysSelectiveWithoutLiquiditySweep() {
    val noSweepCandles = BigMoveTestFixtures.buildBullishBigMoveScenario(includeSweep = false, includeRetest = true)
    val eval = BigMoveDetectorEngine.evaluate(noSweepCandles)
    assertFalse("Expected no setup without sweep, got ${eval.snapshot}", eval.snapshot.stage == DetectorStage.ENTRY || eval.snapshot.stage == DetectorStage.ARMED)
    assertEquals(0, eval.snapshot.signalsToday)
  }

  @Test
  fun detectorTrailsToBreakevenOnTp1AndExitsTp2At3R() {
    val fullCandles =
      BigMoveTestFixtures.buildBullishBigMoveScenario(
        includeSweep = true,
        includeRetest = true,
        includeTp1AndTp2 = true,
      )
    val eval = BigMoveDetectorEngine.evaluate(fullCandles)
    assertEquals("Expected TRADE_CLOSED, got ${eval.snapshot}", DetectorStage.TRADE_CLOSED, eval.snapshot.stage)
    assertEquals(1, eval.trades.size)
    assertEquals("TP2", eval.trades.first().result)
    assertEquals(3.0, eval.trades.first().rMultiple, 0.05)
    assertTrue(eval.events.any { it.status == DetectorStage.TAKE_PROFIT_WARNING })
  }

  @Test
  fun detectorBlocksSetupWhenOpposing15mHtfBiasIsBearish() {
    val bull5m = BigMoveTestFixtures.buildBullishBigMoveScenario(includeSweep = true, includeRetest = true)
    // Start external 15m history early so 2 distinct Lower Highs + 2 distinct Lower Lows close BEFORE bar 37
    val start15m = BigMoveTestFixtures.istMillis(2026, 4, 15, 7, 30)
    val bear15m = ArrayList<CandlePoint>()
    for (k in 0 until 20) {
      val ts = start15m + k * 900_000L
      val (h, l) =
        when (k) {
          3 -> 52_200.0 to 51_800.0   // PH1 = 52,200 (confirmed k=5)
          6 -> 51_300.0 to 50_900.0   // PL1 = 50,900 (confirmed k=8)
          9 -> 51_800.0 to 51_300.0   // PH2 = 51,800 < PH1 (confirmed k=11)
          12 -> 50_800.0 to 50_400.0  // PL2 = 50,400 < PL1 (confirmed k=14 -> causal by 11:15 IST)
          else -> 51_550.0 to 51_100.0
        }
      bear15m.add(CandlePoint(ts, h - 30.0, h, l, l + 30.0, 15_000L))
    }

    val blockedEval =
      BigMoveDetectorEngine.evaluate(
        candles = bull5m,
        externalHtf15mCandles = bear15m,
        timeframe = "5m",
      )
    assertEquals("Expected htfBias -1, got ${blockedEval.snapshot}", -1, blockedEval.snapshot.htfBiasValue)
    assertFalse(blockedEval.snapshot.stage == DetectorStage.ENTRY || blockedEval.snapshot.stage == DetectorStage.ARMED)
    assertEquals(0, blockedEval.snapshot.signalsToday)
  }

  @Test
  fun detectorEnforcesDailyDisciplineLockAfterTwoSignals() {
    val day1Start = BigMoveTestFixtures.istMillis(2026, 4, 15, 9, 30)
    val bars1 =
      BigMoveTestFixtures.buildBullishBigMoveScenario(
        includeSweep = true,
        includeRetest = true,
        includeTp1AndTp2 = true,
        startTsMs = day1Start,
        priceOffset = 0.0,
      )
    val combined = ArrayList(bars1)

    val tAfter1 = bars1.last().timestampMs + 300_000L
    val bars2 =
      BigMoveTestFixtures.buildBullishBigMoveScenario(
        includeSweep = true,
        includeRetest = true,
        includeTp1AndTp2 = true,
        startTsMs = tAfter1,
        priceOffset = 500.0,
      )
    combined.addAll(bars2)

    val tAfter2 = bars2.last().timestampMs + 300_000L
    val bars3 =
      BigMoveTestFixtures.buildBullishBigMoveScenario(
        includeSweep = true,
        includeRetest = true,
        includeTp1AndTp2 = false,
        startTsMs = tAfter2,
        priceOffset = 1000.0,
      )
    combined.addAll(bars3)

    val eval =
      BigMoveDetectorEngine.evaluate(
        candles = combined,
        params = BigMoveDetectorEngine.DetectorParams(enforceSessionFilter = false),
      )
    assertEquals(2, eval.snapshot.signalsToday)
    assertTrue(eval.snapshot.isDailyLocked)
    assertEquals(DetectorStage.NO_TRADE, eval.snapshot.stage)
    assertEquals(2, eval.trades.size)
  }

  @Test
  fun tickCvdClassifiesQuoteRuleTickRuleRolloverAndCoverage() {
    val engine = TickCvdEngine(minTicks = 30, maxStartGapSec = 20.0)
    val bar0 = BigMoveTestFixtures.istMillis(2026, 4, 15, 10, 0)

    var cumVol = 1_000L
    assertFalse(
      engine.onTick(
        LiveMarketTick(
          token = "26009",
          exchangeType = 2,
          subscriptionMode = 3,
          sequenceNumber = 1L,
          exchangeTimestampMs = bar0 + 1_000L,
          lastTradedPrice = 50_000.0,
          volumeForDay = cumVol,
          bestFiveBuy = listOf(MarketDepthLevel(1, 50, 49_998.0, 2)),
          bestFiveSell = listOf(MarketDepthLevel(0, 50, 50_000.0, 2)),
        ),
        exchangeSegment = "NSE",
      )
    )

    for (k in 1..32) {
      cumVol += 100L
      assertTrue(
        engine.onTick(
          LiveMarketTick(
            token = "26009",
            exchangeType = 2,
            subscriptionMode = 3,
            sequenceNumber = k.toLong() + 1L,
            exchangeTimestampMs = bar0 + k * 2_000L,
            lastTradedPrice = 50_002.0,
            volumeForDay = cumVol,
            bestFiveBuy = listOf(MarketDepthLevel(1, 50, 49_999.0, 2)),
            bestFiveSell = listOf(MarketDepthLevel(0, 50, 50_001.0, 2)),
          ),
          exchangeSegment = "NSE",
        )
      )
    }

    val nextDay = BigMoveTestFixtures.istMillis(2026, 4, 16, 9, 15)
    assertFalse(
      engine.onTick(
        LiveMarketTick(
          token = "26009",
          exchangeType = 2,
          subscriptionMode = 3,
          sequenceNumber = 100L,
          exchangeTimestampMs = nextDay + 1_000L,
          lastTradedPrice = 50_100.0,
          volumeForDay = 500L,
        ),
        exchangeSegment = "NSE",
      )
    )

    val candles =
      listOf(
        CandlePoint(bar0 - 300_000L, 49_980.0, 50_010.0, 49_970.0, 49_990.0, 5_000L),
        CandlePoint(bar0, 50_000.0, 50_010.0, 49_990.0, 50_005.0, 3_200L),
      )
    val deltas = engine.deltaForCandles("26009", candles, 300_000L)
    assertNull(deltas[0])
    assertNotNull(deltas[1])
    assertEquals(3200.0, deltas[1]!!, 0.01)

    val merged = engine.mergeCvd("26009", candles, 300_000L)
    assertEquals(50, merged.coveragePct)
    assertEquals(3200.0, merged.perBarDelta[1], 0.01)
  }
}
