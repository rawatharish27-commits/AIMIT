package com.aimit

import com.aimit.data.TerminalRepository
import com.aimit.db.DatabaseDriverFactory
import com.aimit.db.DatabaseProvider
import com.aimit.domain.model.CandlePoint
import com.aimit.domain.model.ResearchSignalAction
import com.aimit.network.LiveMarketTick
import com.aimit.smc.AiOrchestrator
import com.aimit.smc.LiquidityAgent
import com.aimit.smc.MarketRegime
import com.aimit.smc.OrderBlockAgent
import com.aimit.smc.OrderFlowAgent
import com.aimit.smc.RegimeAgent
import com.aimit.smc.SessionVwapAgent
import com.aimit.smc.SmcDirection
import com.aimit.smc.SmcZoneType
import com.aimit.viewmodel.DashboardViewModel
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiOrchestratorTest {

  @Test
  fun liquidityAgentDetectsEqualHighsBslAndSweep() {
    val baseTs = 1_765_440_000_000L
    val candles =
      listOf(
        CandlePoint(baseTs + 0 * 60_000L, 100.0, 101.0, 99.0, 100.5, 100),
        CandlePoint(baseTs + 1 * 60_000L, 100.5, 102.0, 100.0, 101.5, 100),
        CandlePoint(baseTs + 2 * 60_000L, 101.5, 105.0, 101.0, 104.0, 150), // Swing High 105.0
        CandlePoint(baseTs + 3 * 60_000L, 104.0, 104.2, 101.0, 101.5, 120),
        CandlePoint(baseTs + 4 * 60_000L, 101.5, 102.5, 100.5, 102.0, 100),
        CandlePoint(baseTs + 5 * 60_000L, 102.0, 105.04, 101.8, 104.2, 160), // Equal High ~105.0
        CandlePoint(baseTs + 6 * 60_000L, 104.2, 104.5, 101.5, 102.0, 110),
        CandlePoint(baseTs + 7 * 60_000L, 102.0, 103.0, 101.0, 102.5, 100),
        CandlePoint(baseTs + 8 * 60_000L, 102.5, 106.2, 102.2, 103.8, 250), // Sweeps 105.0 & closes below
      )

    val results = LiquidityAgent().analyze("99926000", "5m", candles)
    assertTrue(results.any { it.zoneType == SmcZoneType.BSL && it.direction == SmcDirection.BEARISH })
  }

  @Test
  fun orderBlockAndOrderFlowAndVwapAgentsAnalyzeRealCandleFeatures() {
    val baseTs = 1_765_440_000_000L
    val candles =
      listOf(
        CandlePoint(baseTs + 0 * 60_000L, 100.0, 100.6, 99.5, 100.3, 100),
        CandlePoint(baseTs + 1 * 60_000L, 100.3, 100.8, 99.9, 100.5, 100),
        CandlePoint(baseTs + 2 * 60_000L, 100.5, 101.0, 100.1, 100.7, 100),
        CandlePoint(baseTs + 3 * 60_000L, 100.7, 101.1, 100.2, 100.9, 100),
        CandlePoint(baseTs + 4 * 60_000L, 100.9, 101.2, 100.4, 100.8, 100),
        CandlePoint(baseTs + 5 * 60_000L, 100.8, 101.0, 99.8, 99.9, 150), // Bearish candle (OB)
        CandlePoint(baseTs + 6 * 60_000L, 99.9, 104.5, 99.9, 104.2, 420), // Bullish displacement
        CandlePoint(baseTs + 7 * 60_000L, 104.2, 105.8, 103.8, 105.5, 380),
        CandlePoint(baseTs + 8 * 60_000L, 105.5, 107.2, 105.0, 106.9, 360),
        CandlePoint(baseTs + 9 * 60_000L, 106.9, 108.5, 106.4, 108.2, 400),
      )

    val obResults = OrderBlockAgent().analyze("99926000", "5m", candles)
    assertTrue(obResults.any { it.zoneType == SmcZoneType.BULLISH_OB })

    val bullishTick =
      LiveMarketTick(
        token = "99926000",
        exchangeType = 1,
        subscriptionMode = 2,
        sequenceNumber = 1L,
        exchangeTimestampMs = baseTs + 9 * 60_000L,
        lastTradedPrice = 108.2,
        lastTradedQty = 50L,
        totalBuyQty = 9500.0,
        totalSellQty = 2100.0,
      )
    val flowResults = OrderFlowAgent().analyzeWithTick("99926000", "5m", candles, bullishTick)
    assertEquals(1, flowResults.size)
    assertEquals(SmcDirection.BULLISH, flowResults[0].direction)

    val vwapResults = SessionVwapAgent().analyze("99926000", "5m", candles)
    assertEquals(1, vwapResults.size)
    assertEquals(SmcDirection.BULLISH, vwapResults[0].direction)
  }

  @Test
  fun regimeAgentAndOrchestratorGenerateBuySellAndWaitSignals() {
    val bullCandles =
      BigMoveTestFixtures.buildBullishBigMoveScenario(includeSweep = true, includeRetest = true)
    val regime = RegimeAgent().assess("99926000", "5m", bullCandles)
    assertNotNull(regime)

    val bullOutput =
      AiOrchestrator().evaluate(
        token = "99926000",
        symbol = "NIFTY",
        timeframe = "5m",
        candles = bullCandles,
      )
    assertEquals(ResearchSignalAction.BUY, bullOutput.researchSignal.action)
    assertTrue(bullOutput.researchSignal.confidencePct >= 58)
    assertNotNull(bullOutput.researchSignal.stopLoss)
    assertNotNull(bullOutput.researchSignal.targetPrice)
    assertTrue(bullOutput.researchSignal.stopLoss!! < bullOutput.researchSignal.entryPrice)
    assertTrue(bullOutput.researchSignal.targetPrice!! > bullOutput.researchSignal.entryPrice)
    assertEquals(com.aimit.smc.DetectorStage.ENTRY, bullOutput.researchSignal.detectorState?.stage)
    assertTrue(bullOutput.researchSignal.detectorState?.checklist?.allPassed == true)

    val bearCandles =
      BigMoveTestFixtures.buildBearishBigMoveScenario(includeSweep = true, includeRetest = true)
    val bearOutput =
      AiOrchestrator().evaluate(
        token = "99926000",
        symbol = "NIFTY",
        timeframe = "5m",
        candles = bearCandles,
      )
    assertEquals(ResearchSignalAction.SELL, bearOutput.researchSignal.action)
    assertTrue(bearOutput.researchSignal.confidencePct >= 58)
    assertNotNull(bearOutput.researchSignal.stopLoss)
    assertNotNull(bearOutput.researchSignal.targetPrice)
    assertTrue(bearOutput.researchSignal.stopLoss!! > bearOutput.researchSignal.entryPrice)
    assertTrue(bearOutput.researchSignal.targetPrice!! < bearOutput.researchSignal.entryPrice)
    assertEquals(com.aimit.smc.DetectorStage.ENTRY, bearOutput.researchSignal.detectorState?.stage)

    // Tight ranging series without sweep/CHoCH -> WAIT (foolproof selectivity)
    val baseTs = BigMoveTestFixtures.istMillis(2026, 4, 15, 9, 30)
    val rangingCandles =
      List(25) { idx ->
        val base = if (idx % 2 == 0) 100.0 else 100.15
        CandlePoint(
          timestampMs = baseTs + idx * 300_000L,
          open = base,
          high = 100.35,
          low = 99.85,
          close = if (idx % 2 == 0) 100.15 else 100.0,
          volume = 100L,
        )
      }
    val waitOutput =
      AiOrchestrator().evaluate(
        token = "99926000",
        symbol = "NIFTY",
        timeframe = "5m",
        candles = rangingCandles,
      )
    assertEquals(ResearchSignalAction.WAIT, waitOutput.researchSignal.action)
  }

  @Test
  fun candleCloseAutomaticallyTriggersAiOrchestratorAndUpdatesViewModel() = runBlocking {
    val tempDir = Files.createTempDirectory("aimit_phase4_test").toFile()
    val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    try {
      val database = DatabaseProvider.createDatabase(DatabaseDriverFactory(tempDir))
      val repository = TerminalRepository(database)
      val viewModel = DashboardViewModel(repository, scope = testScope, autoSyncOnStartup = false)

      withTimeout(3000L) {
        viewModel.uiState.first { it.isDatabaseReady }
      }

      val candles =
        BigMoveTestFixtures.buildBullishBigMoveScenario(includeSweep = true, includeRetest = true)

      // Feed historical warmup + OHLC ticks so every 5m candle matches the Big-Move setup & triggers on candle close
      candles.forEachIndexed { idx, c ->
        val seqBase = idx * 4L + 1L
        val ticks =
          listOf(
            c.timestampMs + 1_000L to c.open,
            c.timestampMs + 60_000L to c.high,
            c.timestampMs + 120_000L to c.low,
            c.timestampMs + 180_000L to c.close,
          )
        ticks.forEachIndexed { subIdx, (ts, px) ->
          repository.processLiveTick(
            token = "99926000",
            exchange = "NSE",
            timeframe = "5m",
            symbol = "NIFTY",
            tick =
              LiveMarketTick(
                token = "99926000",
                exchangeType = 1,
                subscriptionMode = 2,
                sequenceNumber = seqBase + subIdx,
                exchangeTimestampMs = ts,
                lastTradedPrice = px,
                lastTradedQty = c.volume / 4L,
                totalBuyQty = 8500.0,
                totalSellQty = 2000.0,
              ),
          )
        }
      }
      // Close final bar (bar 38) by emitting tick in next 5m bucket
      repository.processLiveTick(
        token = "99926000",
        exchange = "NSE",
        timeframe = "5m",
        symbol = "NIFTY",
        tick =
          LiveMarketTick(
            token = "99926000",
            exchangeType = 1,
            subscriptionMode = 2,
            sequenceNumber = 999L,
            exchangeTimestampMs = candles.last().timestampMs + 301_000L,
            lastTradedPrice = candles.last().close,
            lastTradedQty = 100L,
            totalBuyQty = 8500.0,
            totalSellQty = 2000.0,
          ),
      )

      val updatedState =
        withTimeout(5000L) {
          viewModel.uiState.first {
            it.researchResult.action == ResearchSignalAction.BUY &&
              it.metrics.researchSignalsCount > 0L
          }
        }
      assertEquals("BUY", updatedState.researchResult.headline)
      assertTrue(updatedState.researchResult.confidencePct >= 58)
      assertNotNull(updatedState.researchResult.detectorState)
      assertTrue(updatedState.smcZones.isNotEmpty())
    } finally {
      testScope.cancel()
      tempDir.deleteRecursively()
    }
  }
}
