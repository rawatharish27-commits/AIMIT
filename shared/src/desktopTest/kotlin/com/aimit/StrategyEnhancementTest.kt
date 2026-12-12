package com.aimit

import com.aimit.data.MarketUniverseCatalog
import com.aimit.data.TerminalRepository
import com.aimit.db.DatabaseDriverFactory
import com.aimit.db.DatabaseProvider
import com.aimit.domain.model.AlertConditionType
import com.aimit.domain.model.CandlePoint
import com.aimit.domain.model.ResearchSignalAction
import com.aimit.domain.model.ScreenerFilter
import com.aimit.domain.model.TerminalTab
import com.aimit.domain.model.TradeSide
import com.aimit.domain.model.WatchlistCategory
import com.aimit.domain.model.WatchlistItem
import com.aimit.network.LiveMarketTick
import com.aimit.network.MarketDepthLevel
import com.aimit.network.SmartApiException
import com.aimit.network.SmartApiPlaceOrderRequest
import com.aimit.network.SmartApiRestAdapter
import com.aimit.network.createSmartApiHttpClient
import com.aimit.smc.AgentResultItem
import com.aimit.smc.AiOrchestrator
import com.aimit.smc.MarketAssetClass
import com.aimit.smc.MarketRegime
import com.aimit.smc.MultiTimeframeStatus
import com.aimit.smc.OiBuildupType
import com.aimit.smc.OptionsDerivativesAnalyzer
import com.aimit.smc.ScreenerCandidateInput
import com.aimit.smc.ScreenerEngine
import com.aimit.smc.SmcDirection
import com.aimit.smc.SmcZoneType
import com.aimit.smc.StopLossTargetEngine
import com.aimit.smc.StrategyAccuracyValidator
import com.aimit.smc.TechnicalIndicatorEngine
import com.aimit.smc.TrapType
import com.aimit.smc.ZoneStatus
import com.aimit.viewmodel.DashboardViewModel
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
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

class StrategyEnhancementTest {

  private fun buildTrendCandles(
    count: Int,
    startPrice: Double,
    stepPerBar: Double,
    intervalMs: Long = 300_000L,
    baseTs: Long = 1_765_440_000_000L,
  ): List<CandlePoint> {
    var price = startPrice
    return List(count) { idx ->
      val pullback = if (idx % 5 == 3) -stepPerBar * 1.4 else stepPerBar
      val open = price
      val close = (price + pullback).coerceAtLeast(1.0)
      price = close
      CandlePoint(
        timestampMs = baseTs + idx * intervalMs,
        open = open,
        high = maxOf(open, close) + kotlin.math.abs(stepPerBar) * 0.45,
        low = minOf(open, close) - kotlin.math.abs(stepPerBar) * 0.35,
        close = close,
        volume = 350L + (idx % 7) * 80L,
      )
    }
  }

  @Test
  fun technicalIndicatorEngineComputesFullIndicatorSuiteAndOiBuildup() {
    val candles = buildTrendCandles(count = 40, startPrice = 100.0, stepPerBar = 0.75)
    val tick =
      LiveMarketTick(
        token = "2885",
        exchangeType = 1,
        subscriptionMode = 3,
        sequenceNumber = 42L,
        exchangeTimestampMs = candles.last().timestampMs + 10_000L,
        lastTradedPrice = candles.last().close + 0.5,
        lastTradedQty = 120L,
        totalBuyQty = 14_000.0,
        totalSellQty = 3_500.0,
        openInterest = 1_250_000L,
        bestFiveBuy = listOf(MarketDepthLevel(flag = 1, quantity = 5000, price = candles.last().close, orders = 12)),
        bestFiveSell = listOf(MarketDepthLevel(flag = 0, quantity = 1200, price = candles.last().close + 0.1, orders = 4)),
      )

    val snap =
      TechnicalIndicatorEngine.computeSnapshot(
        candles = candles,
        latestTick = tick,
        previousOpenInterest = 1_100_000L,
      )

    assertTrue(snap.rsi14 in 1.0..99.0)
    assertTrue(snap.ema9 > snap.ema21)
    assertTrue(snap.ema21 >= snap.ema50)
    assertTrue(snap.multiMaBullishAligned)
    assertTrue(snap.vwap > 0.0)
    assertTrue(snap.pivots.r1 > snap.pivots.pivot)
    assertTrue(snap.pivots.pivot > snap.pivots.s1)
    assertTrue(snap.marketDepthImbalancePct > 20.0)
    assertTrue(snap.deltaPct > 0.0)
    assertEquals(OiBuildupType.LONG_BUILDUP, snap.oiBuildup)
    assertTrue(snap.structureSequence.isNotEmpty())
  }

  @Test
  fun technicalIndicatorEngineDetectsBullTrapSlHunt() {
    val baseTs = 1_765_440_000_000L
    val candles =
      mutableListOf(
        CandlePoint(baseTs + 0 * 300_000L, 100.0, 102.0, 99.5, 101.2, 200),
        CandlePoint(baseTs + 1 * 300_000L, 101.2, 103.5, 100.8, 103.0, 220),
        CandlePoint(baseTs + 2 * 300_000L, 103.0, 105.0, 102.5, 104.2, 240),
        CandlePoint(baseTs + 3 * 300_000L, 104.2, 104.8, 101.8, 102.3, 190),
        CandlePoint(baseTs + 4 * 300_000L, 102.3, 104.5, 102.0, 104.0, 210),
        CandlePoint(baseTs + 5 * 300_000L, 104.0, 105.0, 103.0, 104.4, 230),
        CandlePoint(baseTs + 6 * 300_000L, 104.4, 104.9, 103.2, 104.1, 200),
        CandlePoint(baseTs + 7 * 300_000L, 104.1, 104.8, 103.5, 104.3, 210),
        // Sweeps resistance 105.0 up to 107.2 with heavy upper wick & closes back below 105.0
        CandlePoint(baseTs + 8 * 300_000L, 104.3, 107.2, 103.4, 103.8, 650),
      )

    val (trapType, trapLevel) = TechnicalIndicatorEngine.detectTrapAndSlHunt(candles)
    assertEquals(TrapType.BULL_TRAP, trapType)
    assertNotNull(trapLevel)
    assertEquals(105.0, trapLevel!!, 0.01)
  }

  @Test
  fun aiOrchestratorBlocksConflicting5mAnd15mSignalsAndConfirmsAlignedMtf() {
    val start15m = BigMoveTestFixtures.istMillis(2026, 4, 15, 9, 15)
    val candles5mBull =
      BigMoveTestFixtures.buildBullishBigMoveScenario(includeSweep = true, includeRetest = true)
    val candles15mBear =
      buildTrendCandles(
        count = 24,
        startPrice = 52_000.0,
        stepPerBar = -65.0,
        intervalMs = 900_000L,
        baseTs = start15m,
      )
    val candles15mBull =
      buildTrendCandles(
        count = 24,
        startPrice = 49_000.0,
        stepPerBar = 65.0,
        intervalMs = 900_000L,
        baseTs = start15m,
      )

    val orchestrator = AiOrchestrator()

    // 5m BUY vs 15m SELL must be blocked -> WAIT with CONFLICT
    val conflictOut =
      orchestrator.evaluate(
        token = "99926000",
        symbol = "NIFTY",
        timeframe = "5m",
        candles = candles5mBull,
        htf15mCandles = candles15mBear,
        ltf5mCandles = candles5mBull,
        includeBacktest = false,
      )
    assertEquals(MultiTimeframeStatus.CONFLICT, conflictOut.researchSignal.mtfStatus)
    assertEquals(ResearchSignalAction.WAIT, conflictOut.researchSignal.action)
    assertEquals(7, conflictOut.researchSignal.agentVotes.size)

    // Aligned 5m BUY + 15m BUY -> CONFIRMED_BULL + BUY
    val alignedOut =
      orchestrator.evaluate(
        token = "99926000",
        symbol = "NIFTY",
        timeframe = "5m",
        candles = candles5mBull,
        htf15mCandles = candles15mBull,
        ltf5mCandles = candles5mBull,
        includeBacktest = false,
      )
    assertEquals(MultiTimeframeStatus.CONFIRMED_BULL, alignedOut.researchSignal.mtfStatus)
    assertEquals(ResearchSignalAction.BUY, alignedOut.researchSignal.action)
    assertTrue(alignedOut.researchSignal.confidencePct in 58..99)
    assertNotNull(alignedOut.researchSignal.stopLoss)
    assertNotNull(alignedOut.researchSignal.targetPrice)
  }

  @Test
  fun strategyAccuracyValidatorAuditsWalkForwardWinRateHonestly() {
    val closedSetupHistory =
      BigMoveTestFixtures.buildBullishBigMoveScenario(
        includeSweep = true,
        includeRetest = true,
        includeTp1AndTp2 = true,
      )
    val report =
      StrategyAccuracyValidator.validateOnHistory(
        token = "2885",
        symbol = "RELIANCE",
        timeframe = "5m",
        candles = closedSetupHistory,
        orchestrator = AiOrchestrator(),
      )
    assertTrue(report.resolvedTrades > 0)
    assertTrue(report.historicalWinRatePct in 0..100)
    assertTrue(report.honestyNote.isNotBlank())
  }

  @Test
  fun marketUniverseCatalogContainsTop500NseStocksIndicesAndMcxCommodities() {
    assertEquals(500, MarketUniverseCatalog.TOP_500_NSE_SYMBOLS.size)
    assertTrue(MarketUniverseCatalog.INDICES.any { it.symbol == "NIFTY" })
    assertTrue(MarketUniverseCatalog.INDICES.any { it.symbol == "BANKNIFTY" })
    assertTrue(MarketUniverseCatalog.INDICES.any { it.symbol == "SENSEX" })
    assertTrue(MarketUniverseCatalog.COMMODITIES.any { it.symbol == "GOLD" && it.exchangeSegment == "MCX" })
    assertTrue(MarketUniverseCatalog.COMMODITIES.any { it.symbol == "CRUDEOIL" && it.exchangeSegment == "MCX" })
    assertTrue(MarketUniverseCatalog.COMMODITIES.any { it.symbol == "SILVER" && it.exchangeSegment == "MCX" })
    assertTrue(MarketUniverseCatalog.ALL_SEED_INSTRUMENTS.size >= 515)
  }

  @Test
  fun screenerEngineFiltersTop5BuyAndSellAndCommoditySetups() {
    val start15m = BigMoveTestFixtures.istMillis(2026, 4, 15, 9, 15)
    val bull5m = BigMoveTestFixtures.buildBullishBigMoveScenario(includeSweep = true, includeRetest = true)
    val bull15m = buildTrendCandles(24, 49_000.0, 50.0, 900_000L, baseTs = start15m)
    val bear5m = BigMoveTestFixtures.buildBearishBigMoveScenario(includeSweep = true, includeRetest = true)
    val bear15m = buildTrendCandles(24, 51_500.0, -50.0, 900_000L, baseTs = start15m)

    val candidates =
      listOf(
        ScreenerCandidateInput(
          item =
            WatchlistItem(
              token = "2885",
              symbol = "RELIANCE",
              name = "Reliance",
              exchangeSegment = "NSE",
              category = WatchlistCategory.NSE500,
              isPinned = true,
              lotSize = 1L,
              tickSize = 0.05,
              lastPrice = bull5m.last().close,
              changePct = 1.4,
              openInterest = 0L,
              updatedAt = 0L,
            ),
          candles5m = bull5m,
          candles15m = bull15m,
          livePrice = bull5m.last().close,
        ),
        ScreenerCandidateInput(
          item =
            WatchlistItem(
              token = "MCX_GOLD",
              symbol = "GOLD",
              name = "MCX Gold",
              exchangeSegment = "MCX",
              category = WatchlistCategory.COMMODITY,
              isPinned = true,
              lotSize = 100L,
              tickSize = 1.0,
              lastPrice = bear5m.last().close,
              changePct = -1.1,
              openInterest = 12_000L,
              updatedAt = 0L,
            ),
          candles5m = bear5m,
          candles15m = bear15m,
          livePrice = bear5m.last().close,
        ),
      )

    val buyOnly = ScreenerEngine.scanTopSetups(candidates, filter = ScreenerFilter.BUY)
    assertTrue(buyOnly.isNotEmpty())
    assertTrue(buyOnly.all { it.action == ResearchSignalAction.BUY })
    assertTrue(buyOnly.all { it.stopLoss < it.entryPrice && it.targetPrice > it.entryPrice })

    val sellOnly = ScreenerEngine.scanTopSetups(candidates, filter = ScreenerFilter.SELL)
    assertTrue(sellOnly.isNotEmpty())
    assertTrue(sellOnly.all { it.action == ResearchSignalAction.SELL })
    assertTrue(sellOnly.all { it.stopLoss > it.entryPrice && it.targetPrice < it.entryPrice })

    val commodityOnly = ScreenerEngine.scanTopSetups(candidates, filter = ScreenerFilter.COMMODITY)
    assertEquals(1, commodityOnly.size)
    assertEquals("GOLD", commodityOnly.first().symbol)
  }

  @Test
  fun watchlistAlertsAndOrderWindowRedirectWorkEndToEnd() = runBlocking {
    val tempDir = Files.createTempDirectory("aimit_enhancement_test").toFile()
    val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    try {
      val database = DatabaseProvider.createDatabase(DatabaseDriverFactory(tempDir))
      val repository = TerminalRepository(database)
      val viewModel = DashboardViewModel(repository, scope = testScope, autoSyncOnStartup = false)

      withTimeout(3000L) { viewModel.uiState.first { it.isDatabaseReady } }

      // Watchlist contains NSE 500 + Indices + Commodities
      val watchlistCount = database.watchlistQueries.countWatchlistItems().executeAsOne()
      assertTrue("Expected >= 515 seeded watchlist rows, got $watchlistCount", watchlistCount >= 515L)

      // Create Price Above alert and trigger it via live tick
      repository.createAlert(
        token = "99926000",
        symbol = "NIFTY",
        exchangeSegment = "NSE",
        conditionType = AlertConditionType.ABOVE,
        targetPrice = 24_500.0,
      )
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
            sequenceNumber = 1L,
            exchangeTimestampMs = 1_765_440_000_000L,
            lastTradedPrice = 24_512.0,
          ),
      )

      val triggered =
        withTimeout(3000L) {
          repository.observeAlerts().first { list -> list.any { it.isTriggered && it.symbol == "NIFTY" } }
        }
      assertTrue(triggered.any { it.isTriggered })

      // Clicking Execute BUY redirects straight to ORDER_WINDOW with pre-filled Entry/SL/Target
      viewModel.openOrderWindowWithDraft(
        token = "2885",
        symbol = "RELIANCE",
        exchangeSegment = "NSE",
        side = TradeSide.BUY,
        entryPrice = 2950.0,
        stopLoss = 2925.0,
        targetPrice = 3000.0,
        sourceLabel = "Test Screener",
      )

      val orderState =
        withTimeout(3000L) {
          viewModel.uiState.first {
            it.currentTab == TerminalTab.ORDER_WINDOW && it.pendingOrderDraft?.symbol == "RELIANCE"
          }
        }
      assertEquals(TradeSide.BUY, orderState.pendingOrderDraft!!.side)
      assertEquals(2925.0, orderState.pendingOrderDraft!!.stopLoss!!, 0.01)
      assertEquals(3000.0, orderState.pendingOrderDraft!!.targetPrice!!, 0.01)
    } finally {
      testScope.cancel()
      tempDir.deleteRecursively()
    }
  }

  @Test
  fun smartApiRestAdapterHandlesAg7002EmptyDataErrorWithoutJsonCrash() = runBlocking {
    val mockEngine =
      MockEngine { request ->
        val path = request.url.encodedPath
        if (path.contains("placeOrder")) {
          respond(
            content =
              """{"success":false,"message":"223.191.121.230 is not a registered IP, please check your registered IP.","errorCode":"AG7002","data":""}""",
            status = HttpStatusCode.OK,
            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
          )
        } else {
          respond(
            content = """{"status":true,"message":"SUCCESS","errorcode":"","data":{}}""",
            status = HttpStatusCode.OK,
            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
          )
        }
      }

    val adapter = SmartApiRestAdapter(httpClient = createSmartApiHttpClient(mockEngine))
    val result =
      adapter.placeOrder(
        apiKey = "test-key",
        jwtToken = "test-jwt",
        request =
          SmartApiPlaceOrderRequest(
            variety = "NORMAL",
            tradingsymbol = "APARINDS-EQ",
            symboltoken = "11491",
            transactiontype = "SELL",
            exchange = "NSE",
            ordertype = "LIMIT",
            producttype = "INTRADAY",
            duration = "DAY",
            price = "14600.0",
            quantity = "10",
          ),
      )

    assertTrue("Expected failure on AG7002, not crash or success", result.isFailure)
    val err = result.exceptionOrNull()
    assertTrue("Expected SmartApiException", err is SmartApiException)
    assertEquals("AG7002", (err as SmartApiException).errorCode)
    assertEquals("223.191.121.230", adapter.lastDetectedPublicIp)
    assertTrue(err.message!!.contains("223.191.121.230"))
  }

  @Test
  fun stopLossTargetEngineComputesDynamicBigTargetsForBuyAndSell() {
    val bullCandles = buildTrendCandles(30, 1000.0, 4.0)
    val snap = TechnicalIndicatorEngine.computeSnapshot(bullCandles)
    val entry = bullCandles.last().close
    val now = bullCandles.last().timestampMs
    val agentResults =
      listOf(
        AgentResultItem(
          resultId = "1",
          agentName = "Structure",
          token = "2885",
          timeframe = "5m",
          zoneType = SmcZoneType.CHOCH,
          direction = SmcDirection.BULLISH,
          priceLevel = entry - 8.0,
          zoneHigh = entry - 5.0,
          zoneLow = entry - 10.0,
          confidence = 0.85,
          status = ZoneStatus.ACTIVE,
          candleTimestampMs = now,
          summary = "Bull CHoCH",
          createdAt = now,
        ),
        AgentResultItem(
          resultId = "2",
          agentName = "OrderBlock",
          token = "2885",
          timeframe = "5m",
          zoneType = SmcZoneType.BULLISH_OB,
          direction = SmcDirection.BULLISH,
          priceLevel = entry - 12.0,
          zoneHigh = entry - 9.0,
          zoneLow = entry - 14.0,
          confidence = 0.82,
          status = ZoneStatus.ACTIVE,
          candleTimestampMs = now,
          summary = "Bull OB",
          createdAt = now,
        ),
        AgentResultItem(
          resultId = "3",
          agentName = "Liquidity",
          token = "2885",
          timeframe = "5m",
          zoneType = SmcZoneType.SSL,
          direction = SmcDirection.BULLISH,
          priceLevel = entry - 15.0,
          zoneHigh = entry - 13.0,
          zoneLow = entry - 16.0,
          confidence = 0.8,
          status = ZoneStatus.ACTIVE,
          candleTimestampMs = now,
          summary = "SSL Sweep",
          createdAt = now,
        ),
      )

    val buyPlan =
      StopLossTargetEngine.computePlan(
        action = ResearchSignalAction.BUY,
        entryPrice = entry,
        candles = bullCandles,
        agentResults = agentResults,
        snapshot = snap,
        regime = MarketRegime.TRENDING_UP,
        mtfStatus = MultiTimeframeStatus.CONFIRMED_BULL,
      )!!

    assertTrue(buyPlan.isBigExpansionSetup)
    assertTrue(buyPlan.stopLoss < entry)
    assertTrue(buyPlan.target1 > entry)
    assertTrue(buyPlan.target2 >= buyPlan.target1)
    assertTrue(buyPlan.target3Runner > buyPlan.target2)
    assertTrue(buyPlan.riskRewardRatio >= 1.5)

    val bearCandles = buildTrendCandles(30, 1000.0, -4.0)
    val bearSnap = TechnicalIndicatorEngine.computeSnapshot(bearCandles)
    val bearEntry = bearCandles.last().close
    val sellPlan =
      StopLossTargetEngine.computePlan(
        action = ResearchSignalAction.SELL,
        entryPrice = bearEntry,
        candles = bearCandles,
        agentResults = emptyList(),
        snapshot = bearSnap,
        regime = MarketRegime.TRENDING_DOWN,
        mtfStatus = MultiTimeframeStatus.CONFIRMED_BEAR,
      )!!

    assertTrue(sellPlan.stopLoss > bearEntry)
    assertTrue(sellPlan.target1 < bearEntry)
    assertTrue(sellPlan.target2 <= sellPlan.target1)
    assertTrue(sellPlan.target3Runner <= sellPlan.target2)
    assertTrue(sellPlan.riskRewardRatio >= 1.5)
  }

  @Test
  fun optionsDerivativesAnalyzerComputesGreeksAndEnforcesRiskGate() {
    val bullCandles = buildTrendCandles(30, 24_200.0, 22.0)
    val snap = TechnicalIndicatorEngine.computeSnapshot(bullCandles)
    val spot = bullCandles.last().close
    val slPlan =
      StopLossTargetEngine.computePlan(
        action = ResearchSignalAction.BUY,
        entryPrice = spot,
        candles = bullCandles,
        agentResults = emptyList(),
        snapshot = snap,
        regime = MarketRegime.TRENDING_UP,
        mtfStatus = MultiTimeframeStatus.CONFIRMED_BULL,
      )

    val callPlan =
      OptionsDerivativesAnalyzer.evaluateOptionSetup(
        symbol = "NIFTY",
        exchangeSegment = "NSE",
        action = ResearchSignalAction.BUY,
        confidencePct = 78,
        spotPrice = spot,
        slTargetPlan = slPlan,
        snapshot = snap,
        regime = MarketRegime.TRENDING_UP,
        mtfStatus = MultiTimeframeStatus.CONFIRMED_BULL,
      )!!
    assertEquals("CE", callPlan.optionRight)
    assertTrue(callPlan.delta > 0.0)
    assertTrue(callPlan.estimatedPremium >= 1.0)
    assertTrue(callPlan.optionStopLoss < callPlan.estimatedPremium)
    assertTrue(callPlan.optionTarget1 > callPlan.estimatedPremium)
    assertTrue(callPlan.isApprovedByAgents)

    val putPlan =
      OptionsDerivativesAnalyzer.evaluateOptionSetup(
        symbol = "BANKNIFTY",
        exchangeSegment = "NSE",
        action = ResearchSignalAction.SELL,
        confidencePct = 76,
        spotPrice = 52_100.0,
        slTargetPlan = slPlan,
        snapshot = snap,
        regime = MarketRegime.TRENDING_DOWN,
        mtfStatus = MultiTimeframeStatus.CONFIRMED_BEAR,
      )!!
    assertEquals("PE", putPlan.optionRight)
    assertTrue(putPlan.delta < 0.0)

    val blockedWaitPlan =
      OptionsDerivativesAnalyzer.evaluateOptionSetup(
        symbol = "NIFTY",
        exchangeSegment = "NSE",
        action = ResearchSignalAction.WAIT,
        confidencePct = 40,
        spotPrice = spot,
        slTargetPlan = null,
        snapshot = snap,
        regime = MarketRegime.RANGING,
        mtfStatus = MultiTimeframeStatus.CONFLICT,
      )!!
    assertEquals(false, blockedWaitPlan.isApprovedByAgents)
  }

  @Test
  fun screenerEngineRunCycleVerifiesTop20AcrossSegregatedAssetClasses() {
    val start15m = BigMoveTestFixtures.istMillis(2026, 4, 15, 9, 15)
    val bull5m = BigMoveTestFixtures.buildBullishBigMoveScenario(includeSweep = true, includeRetest = true)
    val bull15m = buildTrendCandles(24, 49_000.0, 50.0, 900_000L, baseTs = start15m)
    val bear5m = BigMoveTestFixtures.buildBearishBigMoveScenario(includeSweep = true, includeRetest = true)
    val bear15m = buildTrendCandles(24, 51_500.0, -50.0, 900_000L, baseTs = start15m)

    val foItem =
      WatchlistItem(
        token = "NFO_FUT_1",
        symbol = "BANKNIFTY FUT",
        name = "BANKNIFTY",
        exchangeSegment = "NFO",
        category = WatchlistCategory.FUTURES,
        isPinned = true,
        lotSize = 75L,
        tickSize = 0.05,
        lastPrice = bull5m.last().close,
        changePct = 2.1,
        openInterest = 450_000L,
        updatedAt = 0L,
      )
    val commItem =
      WatchlistItem(
        token = "MCX_GOLD",
        symbol = "GOLD",
        name = "MCX Gold",
        exchangeSegment = "MCX",
        category = WatchlistCategory.COMMODITY,
        isPinned = true,
        lotSize = 100L,
        tickSize = 1.0,
        lastPrice = bear5m.last().close,
        changePct = -1.3,
        openInterest = 22_000L,
        updatedAt = 0L,
      )

    val cycle =
      ScreenerEngine.runCycle(
        candidates =
          listOf(
            ScreenerCandidateInput(foItem, bull5m, bull15m, livePrice = bull5m.last().close),
            ScreenerCandidateInput(commItem, bear5m, bear15m, livePrice = bear5m.last().close),
          ),
        filter = ScreenerFilter.ALL,
        maxResults = 20,
      )

    assertEquals(2, cycle.setups.size)
    assertEquals(2, cycle.verifiedSignals.size)
    assertTrue(cycle.setups.any { it.category == WatchlistCategory.FUTURES || it.category == WatchlistCategory.DERIVATIVE_FO })
    assertTrue(cycle.setups.any { it.category == WatchlistCategory.COMMODITY })
    assertTrue(cycle.verifiedSignals.any { it.assetClass == MarketAssetClass.OPTIONS || it.assetClass == MarketAssetClass.FUTURES })
    assertTrue(cycle.verifiedSignals.any { it.assetClass == MarketAssetClass.COMMODITY })
    assertTrue(cycle.setups.all { it.target3Runner != null && it.setupPatternTag.isNotBlank() })
  }

  @Test
  fun processLiveTickUpdatesAllFiveTimeframesInSqlDelightAndPurgesCorruptedMcxOptions() = runBlocking {
    val tempDir = Files.createTempDirectory("aimit_mtf_tick_test").toFile()
    try {
      val database = DatabaseProvider.createDatabase(DatabaseDriverFactory(tempDir))
      // Insert a corrupted MCX option row on Watchlist as happened to NATURALGAS in Screenshot 1
      database.watchlistQueries.upsertWatchlistItem(
        token = "467042",
        symbol = "NATURALGAS19FEB27100CE",
        name = "Natural Gas Opt",
        exch_seg = "MCX",
        category = WatchlistCategory.COMMODITY.name,
        is_pinned = 1L,
        lot_size = 1250L,
        tick_size = 0.05,
        last_price = 135.2,
        change_pct = 0.0,
        open_interest = 0L,
        updated_at = 1_765_440_000_000L,
      )

      val repository = TerminalRepository(database)
      repository.ensureInitialized()

      val watchlistAfterInit = repository.observeWatchlist().first()
      assertTrue(
        "Corrupted MCX option in COMMODITY watchlist should have been purged",
        watchlistAfterInit.none { it.category == WatchlistCategory.COMMODITY && it.symbol.endsWith("CE") },
      )

      // Feed a live primary tick -> must update 1m, 5m, 15m, 1h, 1d candles simultaneously
      repository.processLiveTick(
        token = "2885",
        exchange = "NSE",
        timeframe = "5m",
        symbol = "RELIANCE",
        tick =
          LiveMarketTick(
            token = "2885",
            exchangeType = 1,
            subscriptionMode = 3,
            sequenceNumber = 10L,
            exchangeTimestampMs = 1_765_440_120_000L,
            lastTradedPrice = 1425.5,
            lastTradedQty = 50L,
          ),
      )

      for (tf in listOf("1m", "5m", "15m", "1h", "1d")) {
        val count = database.historicalCandlesQueries.countCandlesForToken("2885", tf).executeAsOne()
        assertTrue("Expected at least 1 candle updated for timeframe $tf, got $count", count >= 1L)
      }
    } finally {
      tempDir.deleteRecursively()
    }
  }
}
