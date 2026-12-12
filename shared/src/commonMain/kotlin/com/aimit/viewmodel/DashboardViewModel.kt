package com.aimit.viewmodel

import com.aimit.data.BackgroundMonitorBridge
import com.aimit.data.MarketUniverseCatalog
import com.aimit.data.NoOpBackgroundMonitorBridge
import com.aimit.data.TerminalRepository
import com.aimit.db.currentTimeMillis
import com.aimit.domain.model.AlertConditionType
import com.aimit.domain.model.CandlePoint
import com.aimit.domain.model.ConnectivityDiagnostics
import com.aimit.domain.model.DashboardUiState
import com.aimit.domain.model.DatabaseMetrics
import com.aimit.domain.model.FeedStatus
import com.aimit.domain.model.InstrumentItem
import com.aimit.domain.model.InstrumentPickerCategory
import com.aimit.domain.model.LiveOrderWindowState
import com.aimit.domain.model.LiveQuoteState
import com.aimit.domain.model.MarqueeIndexQuote
import com.aimit.domain.model.PendingOrderDraft
import com.aimit.domain.model.ResearchResultState
import com.aimit.domain.model.ResearchSignalAction
import com.aimit.domain.model.ScreenerFilter
import com.aimit.domain.model.SmartApiOrderDuration
import com.aimit.domain.model.SmartApiOrderType
import com.aimit.domain.model.SmartApiOrderVariety
import com.aimit.domain.model.SmartApiPortfolioState
import com.aimit.domain.model.SmartApiProductType
import com.aimit.domain.model.TerminalModule
import com.aimit.domain.model.TerminalTab
import com.aimit.domain.model.TickTapeEntry
import com.aimit.domain.model.TradeSide
import com.aimit.domain.model.TradingMode
import com.aimit.domain.model.VirtualOrderItem
import com.aimit.domain.model.VirtualPositionItem
import com.aimit.domain.model.WatchlistCategory
import com.aimit.domain.model.WatchlistItem
import com.aimit.network.MarketDepthLevel
import com.aimit.network.SmartApiConvertPositionRequest
import com.aimit.network.SmartApiGttCreateRequest
import com.aimit.network.SmartApiModifyOrderRequest
import com.aimit.network.SmartApiOrderBookItem
import com.aimit.network.SmartApiPlaceOrderRequest
import com.aimit.network.WebSocketFeedEvent
import com.aimit.smc.AgentResultItem
import com.aimit.smc.DetectorStage
import com.aimit.smc.ResearchSignal
import com.aimit.smc.TechnicalIndicatorEngine
import com.aimit.trading.PaperOrderOutcome
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModel(
  private val repository: TerminalRepository,
  private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
  private val autoSyncOnStartup: Boolean = true,
  private val backgroundMonitorBridge: BackgroundMonitorBridge = NoOpBackgroundMonitorBridge,
) {
  private val _uiState = MutableStateFlow(DashboardUiState())
  val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

  private var hasAttemptedStartupSync = false
  private var webSocketJob: Job? = null
  private var quoteRefreshJob: Job? = null
  private var lastNotifUpdateMs: Long = 0L
  private var lastChainRefreshMs: Long = 0L

  init {
    observeRateLimiter()
    observeTriggeredAlerts()
    observeWatchlistAndAlerts()
    observeUniverseCoverage()
    initializeAndObserveDatabase()
  }

  private fun observeUniverseCoverage() {
    scope.launch {
      repository.observeUniverseCoverageCounts().collect { counts ->
        val root = _uiState.value.selectedOptionChainRoot
        val chain = repository.buildLiveOptionChain(root)
        _uiState.update {
          it.copy(
            universeCounts = counts,
            optionChain = chain,
          )
        }
      }
    }
  }

  private fun observeRateLimiter() {
    scope.launch {
      repository.rateLimiterState.collect { snap ->
        _uiState.update { it.copy(rateLimiter = snap) }
      }
    }
  }

  private fun observeTriggeredAlerts() {
    scope.launch {
      repository.triggeredAlerts.collect { alert ->
        _uiState.update { it.copy(latestTriggeredAlertBanner = alert) }
      }
    }
  }

  private fun observeWatchlistAndAlerts() {
    scope.launch {
      combine(repository.observeWatchlist(), repository.observeAlerts()) { watchlist, alerts ->
        watchlist to alerts
      }.collect { (watchlist, alerts) ->
        val defaultMarquee =
          watchlist
            .filter {
              it.category == WatchlistCategory.INDEX || it.category == WatchlistCategory.COMMODITY
            }
            .map { row ->
              val existing = _uiState.value.marqueeQuotes.firstOrNull { it.token == row.token }
              val ltp = if (row.lastPrice > 0.0) row.lastPrice else existing?.ltp ?: 0.0
              val chgPct = if (row.lastPrice > 0.0) row.changePct else existing?.changePct ?: 0.0
              MarqueeIndexQuote(
                token = row.token,
                symbol = row.symbol,
                exchangeSegment = row.exchangeSegment,
                ltp = ltp,
                change = if (ltp > 0.0) ltp * (chgPct / 100.0) else 0.0,
                changePct = chgPct,
                isCommodity = row.category == WatchlistCategory.COMMODITY,
              )
            }
            .ifEmpty {
              MarketUniverseCatalog.INDICES.map {
                MarqueeIndexQuote(
                  token = it.token,
                  symbol = it.symbol,
                  exchangeSegment = it.exchangeSegment,
                  ltp = 0.0,
                  change = 0.0,
                  changePct = 0.0,
                  isCommodity = false,
                )
              }
            }

        _uiState.update { current ->
          current.copy(
            watchlistItems = watchlist,
            alerts = alerts,
            marqueeQuotes = defaultMarquee,
          )
        }
      }
    }
  }

  private fun initializeAndObserveDatabase() {
    scope.launch {
      try {
        repository.ensureInitialized()
        repository.updateFeedStatus(FeedStatus.OFFLINE)

        if (autoSyncOnStartup && !hasAttemptedStartupSync) {
          hasAttemptedStartupSync = true
          val snapshot = repository.getSettingsSnapshot()
          if (snapshot.hasApiCredentials) {
            launchSync(manualTotpOverride = "", forceRefreshInstruments = false)
          }
        }

        repository
          .observeSettings()
          .flatMapLatest { settings ->
            val metricsFlow = repository.observeDatabaseMetrics(settings.selectedToken, settings.timeframe)
            val candlesFlow = repository.observeHistoricalCandles(settings.selectedToken, settings.timeframe)
            val smcFlow = repository.observeAgentResults(settings.selectedToken, settings.timeframe)
            val signalFlow = repository.observeLatestResearchSignal(settings.selectedToken, settings.timeframe)
            val ordersFlow = repository.observeVirtualOrders()
            val positionsFlow = repository.observeAllPositions()

            combine(metricsFlow, candlesFlow, smcFlow, signalFlow, ordersFlow, positionsFlow) { arr ->
              @Suppress("UNCHECKED_CAST")
              ObservedBundle(
                settings = settings,
                metrics = arr[0] as DatabaseMetrics,
                candles = arr[1] as List<CandlePoint>,
                smcZones = arr[2] as List<AgentResultItem>,
                latestSignal = arr[3] as ResearchSignal?,
                orders = arr[4] as List<VirtualOrderItem>,
                positions = arr[5] as List<VirtualPositionItem>,
              )
            }
          }
          .catch { throwable ->
            _uiState.update {
              it.copy(
                isLoading = false,
                errorMessage = throwable.message ?: "Failed to read local SQLDelight database.",
              )
            }
          }
          .collect { bundle ->
            val settings = bundle.settings
            val metrics = bundle.metrics
            val candles = bundle.candles
            val smcZones = bundle.smcZones
            val latestSignal = bundle.latestSignal
            val orders = bundle.orders
            val positions = bundle.positions

            val researchState =
              if (latestSignal != null) {
                val det = latestSignal.detectorState
                val stageHeadline =
                  if (latestSignal.action != ResearchSignalAction.WAIT) {
                    latestSignal.action.label
                  } else {
                    when {
                      det == null -> latestSignal.action.label
                      det.isDailyLocked -> "LOCKED"
                      det.stage == DetectorStage.ARMED -> "ARMED OB"
                      det.stage == DetectorStage.WATCH -> "WATCH"
                      det.stage == DetectorStage.TRADE_CLOSED -> "CLOSED"
                      det.stage == DetectorStage.NO_TRADE -> "NO TRADE"
                      else -> latestSignal.action.label
                    }
                  }
                ResearchResultState(
                  action = latestSignal.action,
                  confidencePct = latestSignal.confidencePct,
                  headline = stageHeadline,
                  summary = latestSignal.rationale,
                  regimeLabel = latestSignal.regime.label,
                  entryPrice = latestSignal.entryPrice,
                  stopLoss = latestSignal.stopLoss,
                  targetPrice = latestSignal.targetPrice,
                  bullishScore = latestSignal.bullishScore,
                  bearishScore = latestSignal.bearishScore,
                  activeAgentsCount = latestSignal.activeAgentsCount,
                  conflictSummary = latestSignal.conflictSummary,
                  detectorState = det,
                )
              } else {
                val fallbackSummary =
                  when {
                    candles.isNotEmpty() ->
                      "Loaded ${candles.size} real ${settings.selectedSymbol} (${settings.timeframe}) candles. Tap AI Research or wait for next candle close for 7-agent MTF signal."
                    settings.hasApiCredentials ->
                      "Credentials saved in app_settings. Tap Sync to fetch real ${settings.selectedSymbol} historical candles & run 7-agent AI analysis."
                    else ->
                      "Configure Angel One SmartAPI credentials to stream real live prices, candles, and 7-agent AI signals."
                  }
                ResearchResultState(
                  action = ResearchSignalAction.WAIT,
                  confidencePct = 0,
                  headline = "WAIT",
                  summary = fallbackSummary,
                )
              }

            val paperSummary = repository.computePaperAccountSummary(settings, positions, orders)

            _uiState.update { current ->
              current.copy(
                isLoading = false,
                isDatabaseReady = true,
                settings = settings,
                metrics = metrics,
                candles = candles,
                smcZones = smcZones,
                latestSignal = latestSignal,
                virtualOrders = orders,
                allPositions = positions,
                paperSummary = paperSummary,
                researchResult = researchState,
              )
            }
          }
      } catch (t: Throwable) {
        _uiState.update {
          it.copy(
            isLoading = false,
            errorMessage = t.message ?: "Unable to initialize local SQLDelight database.",
          )
        }
      }
    }
  }

  fun toggleLiveFeed() {
    if (_uiState.value.settings.feedStatus == FeedStatus.LIVE || _uiState.value.isWebSocketConnecting) {
      disconnectLiveFeed()
    } else {
      connectLiveFeed()
    }
  }

  fun toggleBackgroundService(enabled: Boolean) {
    _uiState.update { it.copy(isBackgroundServiceEnabled = enabled) }
    if (enabled && _uiState.value.settings.feedStatus == FeedStatus.LIVE) {
      backgroundMonitorBridge.startBackgroundFeed(
        "Monitoring ${_uiState.value.settings.selectedSymbol} + Indices & Alerts"
      )
    } else if (!enabled) {
      backgroundMonitorBridge.stopBackgroundFeed()
    }
  }

  fun connectLiveFeed() {
    val settings = _uiState.value.settings
    if (!settings.hasJwtSession) {
      if (settings.hasApiCredentials) {
        launchSync(manualTotpOverride = "", forceRefreshInstruments = false)
      } else {
        _uiState.update { it.copy(showCredentialsDialog = true) }
      }
      return
    }

    if (_uiState.value.isBackgroundServiceEnabled) {
      backgroundMonitorBridge.startBackgroundFeed(
        "Streaming ${settings.selectedSymbol}, Indices & MCX Alerts"
      )
    }

    webSocketJob?.cancel()
    webSocketJob =
      scope.launch {
        repository
          .streamAllTrackedTicks(
            activeExchange = settings.selectedExchange,
            activeToken = settings.selectedToken,
          )
          .collect { event ->
            when (event) {
              WebSocketFeedEvent.Connecting -> {
                _uiState.update { it.copy(isWebSocketConnecting = true) }
              }
              WebSocketFeedEvent.Connected -> {
                _uiState.update { it.copy(isWebSocketConnecting = false, errorMessage = null) }
                repository.updateFeedStatus(FeedStatus.LIVE)
                refreshMarqueeQuotes()
                startPeriodicQuoteRefreshLoop()
              }
              is WebSocketFeedEvent.HeartbeatAck -> {
                _uiState.update { current ->
                  current.copy(
                    connectivity = current.connectivity.copy(lastHeartbeatAckMs = event.timestampMs)
                  )
                }
              }
              is WebSocketFeedEvent.Reconnecting -> {
                _uiState.update {
                  it.copy(
                    isWebSocketConnecting = true,
                    syncProgressMessage = event.reason,
                  )
                }
              }
              is WebSocketFeedEvent.Tick -> {
                val tick = event.tick
                val activeSettings = _uiState.value.settings
                val isPrimary = tick.token == activeSettings.selectedToken
                val refClose =
                  if (tick.prevClose > 0.0) tick.prevClose
                  else if (isPrimary) _uiState.value.candles.lastOrNull()?.open ?: tick.lastTradedPrice
                  else tick.lastTradedPrice
                val change = tick.lastTradedPrice - refClose
                val changePct =
                  if (refClose > 0.0) (change / refClose) * 100.0 else 0.0

                _uiState.update { current ->
                  val updatedMarquee =
                    current.marqueeQuotes.map { m ->
                      if (m.token == tick.token) {
                        m.copy(
                          ltp = tick.lastTradedPrice,
                          change = change,
                          changePct = (changePct * 100.0).roundToInt() / 100.0,
                        )
                      } else m
                    }

                  if (isPrimary) {
                    val tapeEntry =
                      TickTapeEntry(
                        sequenceNumber = tick.sequenceNumber,
                        timestampMs = tick.exchangeTimestampMs,
                        ltp = tick.lastTradedPrice,
                        ltq = tick.lastTradedQty,
                        openInterest = tick.openInterest,
                      )
                    val updatedTape = (listOf(tapeEntry) + current.recentTicks).take(12)
                    current.copy(
                      marqueeQuotes = updatedMarquee,
                      liveQuote =
                        LiveQuoteState(
                          token = tick.token,
                          ltp = tick.lastTradedPrice,
                          change = change,
                          changePct = changePct,
                          dayOpen = tick.dayOpen,
                          dayHigh = tick.dayHigh,
                          dayLow = tick.dayLow,
                          prevClose = refClose,
                          volumeForDay = tick.volumeForDay,
                          lastTickTimestampMs = tick.exchangeTimestampMs,
                          sequenceNumber = tick.sequenceNumber,
                          subscriptionMode = tick.subscriptionMode,
                          lastTradedQty = tick.lastTradedQty,
                          averageTradedPrice = tick.averageTradedPrice,
                          totalBuyQty = tick.totalBuyQty,
                          totalSellQty = tick.totalSellQty,
                          openInterest = tick.openInterest,
                          upperCircuit = tick.upperCircuit,
                          lowerCircuit = tick.lowerCircuit,
                          week52High = tick.week52High,
                          week52Low = tick.week52Low,
                          bestFiveBuy = tick.bestFiveBuy,
                          bestFiveSell = tick.bestFiveSell,
                        ),
                      recentTicks = updatedTape,
                      connectivity =
                        current.connectivity.copy(
                          totalTicksReceived = current.connectivity.totalTicksReceived + 1L
                        ),
                    )
                  } else {
                    current.copy(
                      marqueeQuotes = updatedMarquee,
                      connectivity =
                        current.connectivity.copy(
                          totalTicksReceived = current.connectivity.totalTicksReceived + 1L
                        ),
                    )
                  }
                }

                if (isPrimary && _uiState.value.isBackgroundServiceEnabled) {
                  val nowMs = currentTimeMillis()
                  if (nowMs - lastNotifUpdateMs >= 4_000L) {
                    lastNotifUpdateMs = nowMs
                    backgroundMonitorBridge.updateBackgroundStatus(
                      "${activeSettings.selectedSymbol} ₹${TechnicalIndicatorEngine.format2(tick.lastTradedPrice)} • Signals & Alerts Active"
                    )
                  }
                }

                repository.processLiveTick(
                  token = if (isPrimary) activeSettings.selectedToken else tick.token,
                  exchange = activeSettings.selectedExchange,
                  timeframe = activeSettings.timeframe,
                  tick = tick,
                  symbol = if (isPrimary) activeSettings.selectedSymbol else tick.token,
                  isPrimaryActiveToken = isPrimary,
                )

                val tickNowMs = currentTimeMillis()
                if (tickNowMs - lastChainRefreshMs >= 3_000L) {
                  lastChainRefreshMs = tickNowMs
                  refreshDashboardOptionChain()
                }
              }
              is WebSocketFeedEvent.Disconnected -> {
                quoteRefreshJob?.cancel()
                quoteRefreshJob = null
                _uiState.update {
                  it.copy(
                    isWebSocketConnecting = false,
                    syncProgressMessage = null,
                    errorMessage = event.reason,
                  )
                }
                repository.updateFeedStatus(FeedStatus.OFFLINE)
                backgroundMonitorBridge.stopBackgroundFeed()
              }
            }
          }
      }
  }

  private fun startPeriodicQuoteRefreshLoop() {
    quoteRefreshJob?.cancel()
    quoteRefreshJob =
      scope.launch {
        var batchIdx = 0
        while (isActive) {
          delay(20_000L)
          if (_uiState.value.settings.hasJwtSession) {
            repository.refreshQuotesBatchForFeed(batchIdx++)
            refreshDashboardOptionChain()
          }
        }
      }
  }

  fun disconnectLiveFeed() {
    webSocketJob?.cancel()
    webSocketJob = null
    quoteRefreshJob?.cancel()
    quoteRefreshJob = null
    backgroundMonitorBridge.stopBackgroundFeed()
    scope.launch {
      _uiState.update { it.copy(isWebSocketConnecting = false) }
      repository.updateFeedStatus(FeedStatus.OFFLINE)
    }
  }

  fun refreshMarqueeQuotes() {
    scope.launch {
      val updated = repository.refreshMarqueeAndWatchlistQuotes()
      if (updated.isNotEmpty()) {
        _uiState.update { it.copy(marqueeQuotes = updated) }
      }
    }
  }

  fun syncMarketData(
    manualTotpOverride: String = "",
    forceRefreshInstruments: Boolean = false,
  ) {
    if (_uiState.value.isSyncing) return
    val currentSettings = _uiState.value.settings
    if (!currentSettings.hasApiCredentials && manualTotpOverride.isBlank()) {
      _uiState.update { it.copy(showCredentialsDialog = true) }
      return
    }
    launchSync(manualTotpOverride, forceRefreshInstruments)
  }

  private fun launchSync(
    manualTotpOverride: String,
    forceRefreshInstruments: Boolean,
  ) {
    scope.launch {
      _uiState.update {
        it.copy(
          isSyncing = true,
          syncProgressMessage = "Connecting to Angel One SmartAPI...",
          errorMessage = null,
        )
      }
      val result =
        repository.syncWithAngelOne(
          manualTotpOverride = manualTotpOverride,
          forceRefreshInstruments = forceRefreshInstruments,
          onProgress = { msg -> _uiState.update { it.copy(syncProgressMessage = msg) } },
        )
      _uiState.update { current ->
        current.copy(
          isSyncing = false,
          syncProgressMessage = null,
          lastDetectedPublicIp = repository.lastDetectedPublicIp() ?: current.lastDetectedPublicIp,
          errorMessage = result.exceptionOrNull()?.message,
        )
      }
      if (result.isSuccess) {
        verifySmartApiConnectivity()
        refreshMarqueeQuotes()
        refreshDashboardOptionChain()
        scanScreener(fetchFromRemote = false)
        connectLiveFeed()
      }
    }
  }

  fun syncFiveYearHistory() {
    if (_uiState.value.isSyncing) return
    val s = _uiState.value.settings
    if (!s.hasApiCredentials && !s.hasJwtSession) {
      _uiState.update { it.copy(showCredentialsDialog = true) }
      return
    }
    scope.launch {
      _uiState.update {
        it.copy(
          isSyncing = true,
          syncProgressMessage = "Syncing 5-Year Multi-Timeframe (5m/15m/1h/1d) history for ${s.selectedSymbol}...",
          errorMessage = null,
        )
      }
      val result =
        repository.fetchHistoricalCandlesForSelectedInstrument(
          deepFiveYearMode = true,
          onProgress = { msg -> _uiState.update { it.copy(syncProgressMessage = msg) } },
        )
      _uiState.update { current ->
        current.copy(
          isSyncing = false,
          syncProgressMessage = null,
          lastDetectedPublicIp = repository.lastDetectedPublicIp() ?: current.lastDetectedPublicIp,
          errorMessage = result.exceptionOrNull()?.message,
        )
      }
    }
  }

  fun saveCredentialsAndSync(
    apiKey: String,
    clientCode: String,
    pin: String,
    totpSecret: String,
    manualTotpOverride: String,
    forceRefreshInstruments: Boolean,
  ) {
    scope.launch {
      repository.saveCredentials(
        apiKey = apiKey.trim(),
        clientCode = clientCode.trim().uppercase(),
        pin = pin.trim(),
        totpSecret = totpSecret.trim().replace(" ", "").uppercase(),
      )
      _uiState.update {
        it.copy(
          isSyncing = true,
          syncProgressMessage = "Connecting to Angel One SmartAPI...",
          errorMessage = null,
        )
      }
      val result =
        repository.syncWithAngelOne(
          manualTotpOverride = manualTotpOverride,
          forceRefreshInstruments = forceRefreshInstruments,
          onProgress = { msg -> _uiState.update { it.copy(syncProgressMessage = msg) } },
        )
      if (result.isSuccess) {
        _uiState.update {
          it.copy(
            showCredentialsDialog = false,
            isSyncing = false,
            syncProgressMessage = null,
            lastDetectedPublicIp = repository.lastDetectedPublicIp() ?: it.lastDetectedPublicIp,
            errorMessage = null,
          )
        }
        verifySmartApiConnectivity()
        refreshMarqueeQuotes()
        refreshDashboardOptionChain()
        scanScreener(fetchFromRemote = false)
        connectLiveFeed()
      } else {
        _uiState.update {
          it.copy(
            isSyncing = false,
            syncProgressMessage = null,
            lastDetectedPublicIp = repository.lastDetectedPublicIp() ?: it.lastDetectedPublicIp,
            errorMessage = result.exceptionOrNull()?.message ?: "Angel One connection failed.",
          )
        }
      }
    }
  }

  fun verifySmartApiConnectivity() {
    scope.launch {
      val result = repository.brokerageGateway.verifyConnectivity()
      result
        .onSuccess { diag ->
          _uiState.update { current ->
            current.copy(
              connectivity =
                diag.copy(
                  lastHeartbeatAckMs = current.connectivity.lastHeartbeatAckMs,
                  totalTicksReceived = current.connectivity.totalTicksReceived,
                )
            )
          }
        }
        .onFailure { err ->
          _uiState.update { current ->
            current.copy(
              connectivity =
                current.connectivity.copy(
                  isSessionVerified = false,
                  lastCheckMessage = err.message ?: "Connectivity check failed.",
                )
            )
          }
        }
    }
  }

  fun refreshJwtSession() {
    scope.launch {
      val result = repository.brokerageGateway.refreshJwtSession()
      result
        .onSuccess {
          verifySmartApiConnectivity()
          _uiState.update { it.copy(errorMessage = null) }
        }
        .onFailure { err ->
          _uiState.update { it.copy(errorMessage = "JWT Refresh failed: ${err.message}") }
        }
    }
  }

  fun logoutAngelOne() {
    disconnectLiveFeed()
    scope.launch {
      repository.brokerageGateway.logoutSession()
      _uiState.update {
        it.copy(
          connectivity =
            ConnectivityDiagnostics(
              isSessionVerified = false,
              lastCheckMessage = "Logged out from Angel One SmartAPI.",
            ),
          portfolio = SmartApiPortfolioState(),
          liveOrderWindow = LiveOrderWindowState(),
        )
      }
    }
  }

  fun fetchRestMarketQuote() {
    val s = _uiState.value.settings
    if (!s.hasJwtSession) return
    scope.launch {
      val res = repository.brokerageGateway.fetchFullMarketQuote(s.selectedExchange, s.selectedToken)
      res.onSuccess { quote ->
        if (quote != null && quote.ltp > 0.0) {
          _uiState.update { current ->
            current.copy(
              liveQuote =
                LiveQuoteState(
                  token = quote.symbolToken.ifBlank { s.selectedToken },
                  ltp = quote.ltp,
                  change = quote.netChange,
                  changePct = quote.percentChange,
                  dayOpen = quote.open,
                  dayHigh = quote.high,
                  dayLow = quote.low,
                  prevClose = quote.close,
                  volumeForDay = quote.tradeVolume,
                  lastTickTimestampMs = currentTimeMillis(),
                  subscriptionMode = 3,
                  lastTradedQty = quote.lastTradeQty,
                  averageTradedPrice = quote.avgPrice,
                  totalBuyQty = quote.totBuyQuan,
                  totalSellQty = quote.totSellQuan,
                  openInterest = quote.opnInterest,
                  upperCircuit = quote.upperCircuit,
                  lowerCircuit = quote.lowerCircuit,
                  bestFiveBuy =
                    quote.depth?.buy?.map {
                      MarketDepthLevel(0, it.quantity, it.price, it.orders)
                    } ?: emptyList(),
                  bestFiveSell =
                    quote.depth?.sell?.map {
                      MarketDepthLevel(0, it.quantity, it.price, it.orders)
                    } ?: emptyList(),
                )
            )
          }
        }
      }
    }
  }

  // --- Watchlist, Screener, Alerts & Order Redirect ---

  fun onWatchlistCategorySelected(category: WatchlistCategory) {
    _uiState.update { it.copy(watchlistCategory = category) }
  }

  fun onWatchlistQueryChanged(query: String) {
    _uiState.update { it.copy(watchlistQuery = query) }
  }

  fun toggleWatchlistPin(item: WatchlistItem) {
    scope.launch { repository.toggleWatchlistPin(item.token, !item.isPinned) }
  }

  fun selectWatchlistItem(item: WatchlistItem) {
    scope.launch {
      val resolved = repository.resolveWatchlistItemToken(item)
      selectInstrument(
        InstrumentItem(
          token = resolved.token,
          symbol = resolved.symbol,
          name = resolved.name,
          expiry = "",
          strike = -1.0,
          lotSize = resolved.lotSize,
          instrumentType = resolved.category.name,
          exchangeSegment = resolved.exchangeSegment,
          tickSize = resolved.tickSize,
        )
      )
      _uiState.update { it.copy(currentTab = TerminalTab.DASHBOARD) }
    }
  }

  fun selectMarqueeQuote(quote: MarqueeIndexQuote) {
    val item =
      _uiState.value.watchlistItems.firstOrNull { it.token == quote.token }
        ?: WatchlistItem(
          token = quote.token,
          symbol = quote.symbol,
          name = quote.symbol,
          exchangeSegment = quote.exchangeSegment,
          category = if (quote.isCommodity) WatchlistCategory.COMMODITY else WatchlistCategory.INDEX,
          isPinned = true,
          lotSize = 1L,
          tickSize = 0.05,
          lastPrice = quote.ltp,
          changePct = quote.changePct,
          openInterest = 0L,
          updatedAt = 0L,
        )
    selectWatchlistItem(item)
  }

  fun onScreenerFilterSelected(filter: ScreenerFilter) {
    _uiState.update { it.copy(screenerFilter = filter) }
    scanScreener(fetchFromRemote = false)
  }

  fun scanScreener(fetchFromRemote: Boolean = true) {
    if (_uiState.value.isScanningScreener) return
    val filter = _uiState.value.screenerFilter
    scope.launch {
      _uiState.update {
        it.copy(
          isScanningScreener = true,
          lastScreenerRunMessage = "Running Screener -> Sequential 7-Agent MTF Reconfirmation...",
        )
      }
      val setups =
        repository.runStrategyScreener(
          filter = filter,
          fetchMissingCandlesFromAngelOne = fetchFromRemote,
          onProgress = { msg -> _uiState.update { it.copy(lastScreenerRunMessage = msg) } },
          onCycleProgress = { cycleState -> _uiState.update { it.copy(systemCycle = cycleState) } },
        )
      _uiState.update {
        it.copy(
          isScanningScreener = false,
          screenerSetups = setups,
          lastScreenerRunMessage =
            if (setups.isEmpty()) "No 7-agent MTF reconfirmed setups yet. Tap Scan after connecting Angel One."
            else "Verified ${setups.size} trades (${setups.count { s -> s.action == ResearchSignalAction.BUY }} BUY • ${setups.count { s -> s.action == ResearchSignalAction.SELL }} SELL) across MTF",
        )
      }
    }
  }

  fun createAlert(
    token: String,
    symbol: String,
    exchangeSegment: String,
    conditionType: AlertConditionType,
    targetPrice: Double,
  ) {
    scope.launch {
      repository.createAlert(
        token = token,
        symbol = symbol,
        exchangeSegment = exchangeSegment,
        conditionType = conditionType,
        targetPrice = targetPrice,
      )
    }
  }

  fun toggleAlert(alertId: String, active: Boolean) {
    scope.launch { repository.toggleAlert(alertId, active) }
  }

  fun deleteAlert(alertId: String) {
    scope.launch { repository.deleteAlert(alertId) }
  }

  fun dismissAlertBanner() {
    _uiState.update { it.copy(latestTriggeredAlertBanner = null) }
  }

  /**
   * Clicking BUY / SELL Execute anywhere routes directly to the Order Window pre-filled
   * so the user can edit Qty, Normal (Delivery) vs MIS (Intraday), SL/Target, and place the order manually.
   */
  fun openOrderWindowWithDraft(
    symbol: String,
    token: String,
    exchangeSegment: String,
    side: TradeSide,
    entryPrice: Double,
    stopLoss: Double?,
    targetPrice: Double?,
    sourceLabel: String = "AI Signal",
  ) {
    scope.launch {
      val currentSettings = _uiState.value.settings
      if (currentSettings.selectedToken != token || currentSettings.selectedExchange != exchangeSegment) {
        repository.updateSelectedInstrument(symbol, token, exchangeSegment)
      }
      val matchedLot =
        _uiState.value.watchlistItems
          .firstOrNull { it.token == token }
          ?.lotSize
          ?.toInt()
          ?.coerceAtLeast(1) ?: 1

      val draft =
        PendingOrderDraft(
          draftId = currentTimeMillis(),
          token = token,
          symbol = symbol,
          exchangeSegment = exchangeSegment,
          side = side,
          suggestedQty = matchedLot,
          entryPrice = entryPrice,
          stopLoss = stopLoss,
          targetPrice = targetPrice,
          preferredProduct = SmartApiProductType.INTRADAY,
          preferredVariety =
            if (stopLoss != null && targetPrice != null) SmartApiOrderVariety.NORMAL
            else SmartApiOrderVariety.NORMAL,
          sourceLabel = sourceLabel,
        )

      _uiState.update {
        it.copy(
          pendingOrderDraft = draft,
          currentTab = TerminalTab.ORDER_WINDOW,
        )
      }
      if (currentSettings.hasJwtSession) {
        refreshOrderAndTradeBooks()
      }
    }
  }

  fun clearPendingOrderDraft() {
    _uiState.update { it.copy(pendingOrderDraft = null) }
  }

  // --- Portfolio & Live Order Window ---

  fun refreshPortfolio() {
    scope.launch {
      _uiState.update {
        it.copy(portfolio = it.portfolio.copy(isLoading = true, statusMessage = null))
      }
      val res = repository.brokerageGateway.fetchPortfolioSnapshot()
      res
        .onSuccess { snap ->
          _uiState.update { it.copy(portfolio = snap) }
        }
        .onFailure { err ->
          _uiState.update {
            it.copy(
              portfolio =
                it.portfolio.copy(
                  isLoading = false,
                  statusMessage = err.message ?: "Failed to load portfolio.",
                )
            )
          }
        }
    }
  }

  fun convertLivePosition(
    exchange: String,
    symbolToken: String,
    tradingSymbol: String,
    oldProductType: String,
    newProductType: String,
    transactionType: String,
    quantity: Int,
  ) {
    scope.launch {
      val res =
        repository.brokerageGateway.convertPosition(
          SmartApiConvertPositionRequest(
            exchange = exchange,
            symboltoken = symbolToken,
            oldproducttype = oldProductType,
            newproducttype = newProductType,
            tradingsymbol = tradingSymbol,
            transactiontype = transactionType,
            quantity = quantity,
          )
        )
      res
        .onSuccess { refreshPortfolio() }
        .onFailure { err ->
          _uiState.update { it.copy(errorMessage = "Convert position failed: ${err.message}") }
        }
    }
  }

  fun refreshOrderAndTradeBooks() {
    scope.launch {
      _uiState.update {
        it.copy(liveOrderWindow = it.liveOrderWindow.copy(isLoadingBooks = true, lastOrderError = null))
      }
      val res = repository.brokerageGateway.fetchOrderAndTradeBooks()
      res
        .onSuccess { books ->
          _uiState.update { current ->
            current.copy(
              liveOrderWindow =
                current.liveOrderWindow.copy(
                  isLoadingBooks = false,
                  orderBook = books.orderBook,
                  tradeBook = books.tradeBook,
                  gttRules = books.gttRules,
                )
            )
          }
        }
        .onFailure { err ->
          _uiState.update {
            it.copy(
              liveOrderWindow =
                it.liveOrderWindow.copy(
                  isLoadingBooks = false,
                  lastOrderError = err.message ?: "Failed to load OrderBook.",
                )
            )
          }
        }
    }
  }

  fun estimateLiveOrderCost(
    side: TradeSide,
    product: SmartApiProductType,
    quantity: Int,
    price: Double,
  ) {
    val s = _uiState.value.settings
    if (!s.hasJwtSession || quantity <= 0 || price <= 0.0) return
    scope.launch {
      repository.brokerageGateway
        .estimateOrderMarginAndCharges(
          exchange = s.selectedExchange,
          symbol = s.selectedSymbol,
          token = s.selectedToken,
          side = side.label,
          productType = product.apiValue,
          quantity = quantity,
          price = price,
        )
        .onSuccess { (margin, charges) ->
          _uiState.update {
            it.copy(
              liveOrderWindow =
                it.liveOrderWindow.copy(
                  estimatedMargin = margin,
                  estimatedCharges = charges,
                )
            )
          }
        }
    }
  }

  fun placeLiveSmartApiOrder(
    side: TradeSide,
    variety: SmartApiOrderVariety,
    product: SmartApiProductType,
    orderType: SmartApiOrderType,
    duration: SmartApiOrderDuration,
    quantity: Int,
    price: Double,
    triggerPrice: Double,
    stopLoss: Double,
    targetSquareOff: Double,
  ) {
    val s = _uiState.value.settings
    scope.launch {
      _uiState.update {
        it.copy(
          liveOrderWindow =
            it.liveOrderWindow.copy(
              isSubmitting = true,
              lastOrderError = null,
              lastOrderMessage = null,
            )
        )
      }
      val tradingSymbol =
        if (s.selectedExchange.equals("NSE", ignoreCase = true) && !s.selectedSymbol.endsWith("-EQ")) {
          s.selectedSymbol
        } else s.selectedSymbol

      val req =
        SmartApiPlaceOrderRequest(
          variety = variety.apiValue,
          tradingsymbol = tradingSymbol,
          symboltoken = s.selectedToken,
          transactiontype = side.label,
          exchange = s.selectedExchange,
          ordertype = orderType.apiValue,
          producttype = product.apiValue,
          duration = duration.apiValue,
          price = if (orderType == SmartApiOrderType.MARKET) "0" else price.toString(),
          triggerprice = triggerPrice.toString(),
          squareoff = targetSquareOff.toString(),
          stoploss = stopLoss.toString(),
          quantity = quantity.toString(),
        )
      repository.brokerageGateway
        .placeLiveOrder(req)
        .onSuccess { data ->
          _uiState.update {
            it.copy(
              liveOrderWindow =
                it.liveOrderWindow.copy(
                  isSubmitting = false,
                  lastOrderMessage =
                    "Order Placed! ID: ${data.orderid} (Unique: ${data.uniqueorderid})",
                )
            )
          }
          refreshOrderAndTradeBooks()
        }
        .onFailure { err ->
          val errMsg = err.message.orEmpty()
          val detectedIp =
            Regex("""\b\d{1,3}(?:\.\d{1,3}){3}\b""").find(errMsg)?.value
              ?: repository.lastDetectedPublicIp()
              ?: _uiState.value.lastDetectedPublicIp
              ?: "223.191.121.230"

          val isIpMismatch = errMsg.contains("AG7002", ignoreCase = true) ||
            errMsg.contains("registered IP", ignoreCase = true) ||
            errMsg.contains("not a registered IP", ignoreCase = true)

          if (isIpMismatch && _uiState.value.autoPaperFailoverOnIpMismatch) {
            val executionPrice =
              if (price > 0.0) price
              else (_uiState.value.liveQuote?.ltp ?: _uiState.value.candles.lastOrNull()?.close ?: 0.0)
            scope.launch {
              repository.executePaperOrder(
                side = side,
                quantity = quantity.toLong(),
                liveWebSocketPrice = executionPrice,
                stopLoss = stopLoss.takeIf { it > 0.0 },
                targetPrice = targetSquareOff.takeIf { it > 0.0 },
                signalSource = "Auto-Failover (AG7002 DHCP IP Safeguard)",
              )
            }
            _uiState.update {
              it.copy(
                lastDetectedPublicIp = detectedIp,
                showDhcpAssistantDialog = true,
                liveOrderWindow =
                  it.liveOrderWindow.copy(
                    isSubmitting = false,
                    lastOrderError = null,
                    lastOrderMessage =
                      "AG7002 Safeguard: Mobile DHCP IP ($detectedIp) not registered in Angel One. Auto-safeguarded & executed in Paper Mode @ ₹$executionPrice with live ticks! Tap DHCP icon to copy your IP.",
                  ),
              )
            }
          } else {
            _uiState.update {
              it.copy(
                lastDetectedPublicIp = detectedIp,
                liveOrderWindow =
                  it.liveOrderWindow.copy(
                    isSubmitting = false,
                    lastOrderError = err.message ?: "SmartAPI placeOrder failed.",
                  ),
              )
            }
          }
        }
    }
  }

  fun modifyLiveOrderPrice(order: SmartApiOrderBookItem, newPrice: Double, newQty: Int) {
    scope.launch {
      repository.brokerageGateway
        .modifyLiveOrder(
          SmartApiModifyOrderRequest(
            variety = order.variety.ifBlank { "NORMAL" },
            orderid = order.orderid,
            ordertype = order.ordertype.ifBlank { "LIMIT" },
            producttype = order.producttype.ifBlank { "INTRADAY" },
            duration = order.duration.ifBlank { "DAY" },
            price = newPrice.toString(),
            triggerprice = order.triggerprice.toString(),
            quantity = newQty.toString(),
            tradingsymbol = order.tradingsymbol,
            symboltoken = order.symboltoken,
            exchange = order.exchange,
          )
        )
        .onSuccess {
          _uiState.update {
            it.copy(
              liveOrderWindow =
                it.liveOrderWindow.copy(lastOrderMessage = "Modified order ${order.orderid}")
            )
          }
          refreshOrderAndTradeBooks()
        }
        .onFailure { err ->
          _uiState.update {
            it.copy(
              liveOrderWindow =
                it.liveOrderWindow.copy(lastOrderError = err.message ?: "Modify order failed.")
            )
          }
        }
    }
  }

  fun cancelLiveOrder(variety: String, orderId: String) {
    scope.launch {
      repository.brokerageGateway
        .cancelLiveOrder(variety.ifBlank { "NORMAL" }, orderId)
        .onSuccess {
          _uiState.update {
            it.copy(
              liveOrderWindow =
                it.liveOrderWindow.copy(lastOrderMessage = "Cancelled order $orderId")
            )
          }
          refreshOrderAndTradeBooks()
        }
        .onFailure { err ->
          _uiState.update {
            it.copy(
              liveOrderWindow =
                it.liveOrderWindow.copy(lastOrderError = err.message ?: "Cancel order failed.")
            )
          }
        }
    }
  }

  fun createGttRule(
    side: TradeSide,
    product: SmartApiProductType,
    quantity: Int,
    price: Double,
    triggerPrice: Double,
  ) {
    val s = _uiState.value.settings
    scope.launch {
      repository.brokerageGateway
        .createGttRule(
          SmartApiGttCreateRequest(
            tradingsymbol = s.selectedSymbol,
            symboltoken = s.selectedToken,
            exchange = s.selectedExchange,
            transactiontype = side.label,
            producttype = product.apiValue,
            price = price,
            qty = quantity,
            disclosedqty = quantity,
            triggerprice = triggerPrice,
          )
        )
        .onSuccess { ruleId ->
          _uiState.update {
            it.copy(
              liveOrderWindow =
                it.liveOrderWindow.copy(lastOrderMessage = "GTT Rule Created #$ruleId")
            )
          }
          refreshOrderAndTradeBooks()
        }
        .onFailure { err ->
          _uiState.update {
            it.copy(
              liveOrderWindow =
                it.liveOrderWindow.copy(lastOrderError = err.message ?: "GTT create failed.")
            )
          }
        }
    }
  }

  fun openCredentialsDialog() {
    _uiState.update { it.copy(showCredentialsDialog = true) }
  }

  fun dismissCredentialsDialog() {
    _uiState.update { it.copy(showCredentialsDialog = false) }
  }

  fun openInstrumentPicker(category: InstrumentPickerCategory = _uiState.value.instrumentPickerCategory) {
    _uiState.update {
      it.copy(
        showInstrumentPickerDialog = true,
        instrumentQuery = "",
        instrumentPickerCategory = category,
      )
    }
    loadInstrumentResults("", category)
  }

  fun dismissInstrumentPicker() {
    _uiState.update { it.copy(showInstrumentPickerDialog = false) }
  }

  fun onInstrumentPickerCategorySelected(category: InstrumentPickerCategory) {
    _uiState.update { it.copy(instrumentPickerCategory = category) }
    loadInstrumentResults(_uiState.value.instrumentQuery, category)
  }

  fun onInstrumentQueryChanged(query: String) {
    _uiState.update { it.copy(instrumentQuery = query) }
    loadInstrumentResults(query, _uiState.value.instrumentPickerCategory)
  }

  private fun loadInstrumentResults(
    query: String,
    category: InstrumentPickerCategory = _uiState.value.instrumentPickerCategory,
  ) {
    scope.launch {
      val items = repository.searchInstruments(query, category)
      _uiState.update { it.copy(searchResults = items) }
    }
  }

  fun selectInstrument(instrument: InstrumentItem) {
    scope.launch {
      // Clear stale previous-stock quote, ticks, zones, and signal immediately so old metrics never bleed across stocks
      _uiState.update {
        it.copy(
          liveQuote = null,
          recentTicks = emptyList(),
          smcZones = emptyList(),
          latestSignal = null,
        )
      }
      val resolvedItem =
        if (
          instrument.token.startsWith("NSE500_") ||
            instrument.token.startsWith("MCX_") ||
            instrument.token.startsWith("NFO_") ||
            instrument.token.startsWith("BFO_")
        ) {
          val wItem = _uiState.value.watchlistItems.firstOrNull { it.token == instrument.token }
          if (wItem != null) {
            val r = repository.resolveWatchlistItemToken(wItem)
            instrument.copy(token = r.token, symbol = r.symbol, lotSize = r.lotSize, tickSize = r.tickSize)
          } else instrument
        } else instrument

      repository.updateSelectedInstrument(
        symbol = resolvedItem.symbol,
        token = resolvedItem.token,
        exchange = resolvedItem.exchangeSegment,
      )
      _uiState.update {
        it.copy(
          showInstrumentPickerDialog = false,
          isSyncing = true,
          syncProgressMessage = "Loading MTF candles & 7-Agent research for ${resolvedItem.symbol}...",
          errorMessage = null,
        )
      }
      val hasSessionOrCreds = _uiState.value.settings.hasJwtSession || _uiState.value.settings.hasApiCredentials
      if (hasSessionOrCreds) {
        val result =
          repository.fetchHistoricalCandlesForSelectedInstrument(
            onProgress = { msg -> _uiState.update { it.copy(syncProgressMessage = msg) } }
          )
        _uiState.update { current ->
          current.copy(
            isSyncing = false,
            syncProgressMessage = null,
            errorMessage = result.exceptionOrNull()?.message,
          )
        }
        if (result.isSuccess) {
          connectLiveFeed()
          fetchRestMarketQuote()
        }
      } else {
        repository.runAiOrchestratorForStoredCandles(
          token = resolvedItem.token,
          symbol = resolvedItem.symbol,
          timeframe = _uiState.value.settings.timeframe,
        )
        _uiState.update { it.copy(isSyncing = false, syncProgressMessage = null) }
      }
    }
  }

  fun selectTimeframe(timeframe: String) {
    scope.launch {
      repository.updateTimeframe(timeframe)
      val s = _uiState.value.settings
      if (s.hasJwtSession || s.hasApiCredentials) {
        _uiState.update {
          it.copy(
            isSyncing = true,
            syncProgressMessage = "Loading $timeframe & MTF candles for ${s.selectedSymbol}...",
            errorMessage = null,
          )
        }
        val result =
          repository.fetchHistoricalCandlesForSelectedInstrument(
            onProgress = { msg -> _uiState.update { it.copy(syncProgressMessage = msg) } }
          )
        _uiState.update { current ->
          current.copy(
            isSyncing = false,
            syncProgressMessage = null,
            errorMessage = result.exceptionOrNull()?.message,
          )
        }
      } else {
        repository.runAiOrchestratorForStoredCandles(
          token = s.selectedToken,
          symbol = s.selectedSymbol,
          timeframe = timeframe,
        )
      }
    }
  }

  fun onModeBadgeClicked() {
    _uiState.update { it.copy(showModeSwitchDialog = true) }
  }

  fun dismissModeSwitchDialog() {
    _uiState.update { it.copy(showModeSwitchDialog = false) }
  }

  fun setTradingMode(mode: TradingMode) {
    scope.launch {
      repository.updateTradingMode(mode)
      _uiState.update { it.copy(showModeSwitchDialog = false) }
    }
  }

  fun onModuleClicked(module: TerminalModule) {
    _uiState.update { it.copy(activeModuleDetail = module) }
  }

  fun dismissModuleDetail() {
    _uiState.update { it.copy(activeModuleDetail = null) }
  }

  fun clearError() {
    _uiState.update { it.copy(errorMessage = null) }
  }

  fun switchTab(tab: TerminalTab) {
    _uiState.update { it.copy(currentTab = tab) }
    if (tab == TerminalTab.PORTFOLIO && _uiState.value.settings.hasJwtSession) {
      refreshPortfolio()
    } else if (tab == TerminalTab.ORDER_WINDOW && _uiState.value.settings.hasJwtSession) {
      refreshOrderAndTradeBooks()
    } else if (tab == TerminalTab.SCREENER && _uiState.value.screenerSetups.isEmpty()) {
      scanScreener(fetchFromRemote = false)
    }
  }

  fun executePaperOrder(
    side: TradeSide,
    quantity: Long,
    stopLoss: Double?,
    targetPrice: Double?,
    signalSource: String,
  ) {
    val quotePrice = _uiState.value.liveQuote?.ltp ?: _uiState.value.candles.lastOrNull()?.close ?: 0.0
    if (quotePrice <= 0.0) {
      _uiState.update { it.copy(errorMessage = "Awaiting real live price before executing order.") }
      return
    }
    scope.launch {
      val outcome =
        repository.executePaperOrder(
          side = side,
          quantity = quantity,
          liveWebSocketPrice = quotePrice,
          stopLoss = stopLoss,
          targetPrice = targetPrice,
          signalSource = signalSource,
        )
      when (outcome) {
        is PaperOrderOutcome.Filled -> {
          _uiState.update { current ->
            current.copy(
              dismissedAiPromptSignalId =
                if (signalSource == "AI_SIGNAL") current.latestSignal?.signalId
                else current.dismissedAiPromptSignalId,
              paperTradeTicket =
                current.paperTradeTicket.copy(
                  lastExecutionMessage =
                    "Filled ${outcome.order.side.label} ${outcome.order.quantity} @ ${outcome.fillResult.filledPrice} (Slippage ₹${outcome.fillResult.totalSlippageCost}, ${outcome.fillResult.brokerageBreakdown})",
                  lastRejectionReason = null,
                ),
            )
          }
        }
        is PaperOrderOutcome.Rejected -> {
          _uiState.update { current ->
            current.copy(
              paperTradeTicket =
                current.paperTradeTicket.copy(
                  lastRejectionReason = "Order rejected by RiskEngine: ${outcome.reason}",
                  lastExecutionMessage = null,
                ),
            )
          }
        }
      }
    }
  }

  fun closeVirtualPosition(positionId: String) {
    val quotePrice = _uiState.value.liveQuote?.ltp ?: _uiState.value.candles.lastOrNull()?.close ?: 0.0
    if (quotePrice <= 0.0) return
    scope.launch {
      repository.closeVirtualPosition(positionId = positionId, liveWebSocketPrice = quotePrice)
    }
  }

  fun dismissAiPrompt(signalId: String) {
    _uiState.update { it.copy(dismissedAiPromptSignalId = signalId) }
  }

  fun runAiAnalysisNow() {
    val activeSettings = _uiState.value.settings
    scope.launch {
      repository.runAiOrchestratorForStoredCandles(
        token = activeSettings.selectedToken,
        symbol = activeSettings.selectedSymbol,
        timeframe = activeSettings.timeframe,
      )
    }
  }

  fun toggleAutoPaperFailover(enabled: Boolean) {
    _uiState.update { it.copy(autoPaperFailoverOnIpMismatch = enabled) }
  }

  fun openDhcpAssistantDialog(detectedIp: String? = null) {
    _uiState.update {
      it.copy(
        showDhcpAssistantDialog = true,
        lastDetectedPublicIp = detectedIp ?: it.lastDetectedPublicIp ?: "223.191.121.230",
      )
    }
  }

  fun dismissDhcpAssistantDialog() {
    _uiState.update { it.copy(showDhcpAssistantDialog = false) }
  }

  fun selectOptionChainUnderlying(root: String) {
    val cleanRoot = root.uppercase().trim()
    val spotHint =
      if (_uiState.value.settings.selectedSymbol.equals(cleanRoot, ignoreCase = true)) {
        _uiState.value.liveQuote?.ltp ?: _uiState.value.candles.lastOrNull()?.close
      } else null
    val chain = repository.buildLiveOptionChain(cleanRoot, spotPriceOverride = spotHint)
    _uiState.update {
      it.copy(
        selectedOptionChainRoot = cleanRoot,
        optionChain = chain,
      )
    }
  }

  fun refreshDashboardOptionChain() {
    val root = _uiState.value.selectedOptionChainRoot
    val spotHint =
      if (_uiState.value.settings.selectedSymbol.equals(root, ignoreCase = true)) {
        _uiState.value.liveQuote?.ltp ?: _uiState.value.candles.lastOrNull()?.close
      } else null
    val chain = repository.buildLiveOptionChain(root, spotPriceOverride = spotHint)
    val counts = repository.getUniverseCoverageCounts()
    _uiState.update { it.copy(optionChain = chain, universeCounts = counts) }
  }

  fun openOptionChain(underlyingSymbol: String = _uiState.value.selectedOptionChainRoot) {
    val cleanRoot = underlyingSymbol.uppercase().trim().removeSuffix("-EQ").substringBefore(" ")
    val spotHint =
      if (_uiState.value.settings.selectedSymbol.equals(cleanRoot, ignoreCase = true)) {
        _uiState.value.liveQuote?.ltp ?: _uiState.value.candles.lastOrNull()?.close
      } else null
    val chain = repository.buildLiveOptionChain(cleanRoot, spotPriceOverride = spotHint)
    _uiState.update {
      it.copy(
        selectedOptionChainRoot = cleanRoot,
        optionChain = chain,
        showOptionChainModal = true,
      )
    }
  }

  fun dismissOptionChainModal() {
    _uiState.update { it.copy(showOptionChainModal = false) }
  }

  fun onCleared() {
    webSocketJob?.cancel()
    quoteRefreshJob?.cancel()
    backgroundMonitorBridge.stopBackgroundFeed()
    scope.cancel()
  }

  private data class ObservedBundle(
    val settings: com.aimit.domain.model.AppSettingsState,
    val metrics: com.aimit.domain.model.DatabaseMetrics,
    val candles: List<com.aimit.domain.model.CandlePoint>,
    val smcZones: List<com.aimit.smc.AgentResultItem>,
    val latestSignal: com.aimit.smc.ResearchSignal?,
    val orders: List<VirtualOrderItem>,
    val positions: List<VirtualPositionItem>,
  )
}
