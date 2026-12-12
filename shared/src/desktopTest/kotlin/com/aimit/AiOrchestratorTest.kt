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
    val baseTs = 1_765_440_000_000L
    // Build a clean bullish impulse-pullback-breakout sequence (>= 20 candles)
    val bullishCloses =
      listOf(
        100.0, 100.4, 100.8, 100.3, 99.8, 101.2, 102.0, 102.6, 102.1, 101.7,
        102.9, 103.8, 104.5, 104.1, 103.6, 105.2, 106.4, 107.5, 108.8, 110.2,
      )
    val bullishCandles =
      bullishCloses.mapIndexed { idx, close ->
        val open = if (idx == 0) 99.7 else bullishCloses[idx - 1]
        CandlePoint(
          timestampMs = baseTs + idx * 300_000L,
          open = open,
          high = maxOf(open, close) + 0.35,
          low = minOf(open, close) - 0.25,
          close = close,
          volume = 250L + idx * 20L,
        )
      }

    val regime = RegimeAgent().assess("99926000", "5m", bullishCandles)
    assertNotNull(regime)
    assertEquals(MarketRegime.TRENDING_UP, regime!!.regime)

    val bullOutput =
      AiOrchestrator().evaluate(
        token = "99926000",
        symbol = "NIFTY",
        timeframe = "5m",
        candles = bullishCandles,
      )
    assertEquals(ResearchSignalAction.BUY, bullOutput.researchSignal.action)
    assertTrue(bullOutput.researchSignal.confidencePct >= 58)
    assertNotNull(bullOutput.researchSignal.stopLoss)
    assertNotNull(bullOutput.researchSignal.targetPrice)
    assertTrue(bullOutput.researchSignal.stopLoss!! < bullOutput.researchSignal.entryPrice)
    assertTrue(bullOutput.researchSignal.targetPrice!! > bullOutput.researchSignal.entryPrice)

    // Build a clean bearish downtrend sequence
    val bearishCloses =
      listOf(
        110.0, 109.6, 109.2, 109.7, 110.2, 108.8, 108.0, 107.4, 107.9, 108.3,
        107.1, 106.2, 105.5, 105.9, 106.4, 104.8, 103.6, 102.5, 101.2, 99.8,
      )
    val bearishCandles =
      bearishCloses.mapIndexed { idx, close ->
        val open = if (idx == 0) 110.3 else bearishCloses[idx - 1]
        CandlePoint(
          timestampMs = baseTs + idx * 300_000L,
          open = open,
          high = maxOf(open, close) + 0.25,
          low = minOf(open, close) - 0.35,
          close = close,
          volume = 250L + idx * 20L,
        )
      }

    val bearOutput =
      AiOrchestrator().evaluate(
        token = "99926000",
        symbol = "NIFTY",
        timeframe = "5m",
        candles = bearishCandles,
      )
    assertEquals(ResearchSignalAction.SELL, bearOutput.researchSignal.action)
    assertTrue(bearOutput.researchSignal.confidencePct >= 58)
    assertNotNull(bearOutput.researchSignal.stopLoss)
    assertNotNull(bearOutput.researchSignal.targetPrice)
    assertTrue(bearOutput.researchSignal.stopLoss!! > bearOutput.researchSignal.entryPrice)
    assertTrue(bearOutput.researchSignal.targetPrice!! < bearOutput.researchSignal.entryPrice)

    // Tight ranging series -> WAIT
    val rangingCandles =
      List(20) { idx ->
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

      val baseTs = 1_765_440_000_000L
      val closes =
        listOf(
          100.0, 100.5, 101.0, 100.6, 100.2, 101.4, 102.2, 102.9, 102.5, 102.1,
          103.3, 104.2, 105.0, 104.6, 104.1, 105.8, 107.0, 108.2, 109.5, 111.0,
        )

      // Feed 20 consecutive 5-minute candle ticks so each new bucket closes the prior candle & runs AiOrchestrator
      closes.forEachIndexed { idx, price ->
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
              sequenceNumber = idx.toLong() + 1L,
              exchangeTimestampMs = baseTs + idx * 300_000L,
              lastTradedPrice = price,
              lastTradedQty = 150L,
              totalBuyQty = 8500.0,
              totalSellQty = 2000.0,
            ),
        )
      }

      val latestSignal =
        withTimeout(3000L) {
          repository.observeLatestResearchSignal("99926000", "5m").first { it != null }
        }
      assertNotNull(latestSignal)
      assertEquals(ResearchSignalAction.BUY, latestSignal!!.action)

      val updatedState =
        withTimeout(3000L) {
          viewModel.uiState.first {
            it.researchResult.action == ResearchSignalAction.BUY &&
              it.metrics.researchSignalsCount > 0L
          }
        }
      assertEquals("BUY", updatedState.researchResult.headline)
      assertTrue(updatedState.researchResult.confidencePct >= 58)
      assertTrue(updatedState.smcZones.isNotEmpty())
    } finally {
      testScope.cancel()
      tempDir.deleteRecursively()
    }
  }
}
