package com.aimit.viewmodel

import com.aimit.data.TerminalRepository
import com.aimit.domain.model.CandlePoint
import com.aimit.domain.model.DashboardUiState
import com.aimit.domain.model.DatabaseMetrics
import com.aimit.domain.model.FeedStatus
import com.aimit.domain.model.InstrumentItem
import com.aimit.domain.model.LiveQuoteState
import com.aimit.domain.model.ResearchResultState
import com.aimit.domain.model.ResearchSignalAction
import com.aimit.domain.model.TerminalModule
import com.aimit.domain.model.TerminalTab
import com.aimit.domain.model.TradeSide
import com.aimit.domain.model.TradingMode
import com.aimit.domain.model.VirtualOrderItem
import com.aimit.domain.model.VirtualPositionItem
import com.aimit.network.WebSocketFeedEvent
import com.aimit.smc.AgentResultItem
import com.aimit.smc.ResearchSignal
import com.aimit.trading.PaperOrderOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModel(
  private val repository: TerminalRepository,
  private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
  private val autoSyncOnStartup: Boolean = true,
) {
  private val _uiState = MutableStateFlow(DashboardUiState())
  val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

  private var hasAttemptedStartupSync = false
  private var webSocketJob: Job? = null

  init {
    initializeAndObserveDatabase()
  }

  private fun initializeAndObserveDatabase() {
    scope.launch {
      try {
        repository.ensureInitialized()
        // Reset persisted feed status on cold launch until WebSocket reconnects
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
                ResearchResultState(
                  action = latestSignal.action,
                  confidencePct = latestSignal.confidencePct,
                  headline = latestSignal.action.label,
                  summary = latestSignal.rationale,
                  regimeLabel = latestSignal.regime.label,
                  entryPrice = latestSignal.entryPrice,
                  stopLoss = latestSignal.stopLoss,
                  targetPrice = latestSignal.targetPrice,
                  bullishScore = latestSignal.bullishScore,
                  bearishScore = latestSignal.bearishScore,
                  activeAgentsCount = latestSignal.activeAgentsCount,
                  conflictSummary = latestSignal.conflictSummary,
                )
              } else {
                val fallbackSummary =
                  when {
                    candles.isNotEmpty() ->
                      "Loaded ${candles.size} real ${settings.selectedSymbol} (${settings.timeframe}) candles. Tap AI Research or wait for next candle close for 7-agent signal."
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

    webSocketJob?.cancel()
    webSocketJob =
      scope.launch {
        repository
          .streamInstrumentTicks(
            exchange = settings.selectedExchange,
            token = settings.selectedToken,
          )
          .collect { event ->
            when (event) {
              WebSocketFeedEvent.Connecting -> {
                _uiState.update { it.copy(isWebSocketConnecting = true) }
              }
              WebSocketFeedEvent.Connected -> {
                _uiState.update { it.copy(isWebSocketConnecting = false, errorMessage = null) }
                repository.updateFeedStatus(FeedStatus.LIVE)
              }
              is WebSocketFeedEvent.Tick -> {
                val tick = event.tick
                val activeSettings = _uiState.value.settings
                val referenceClose =
                  if (tick.prevClose > 0.0) tick.prevClose
                  else _uiState.value.candles.lastOrNull()?.open ?: tick.lastTradedPrice
                val change = tick.lastTradedPrice - referenceClose
                val changePct =
                  if (referenceClose > 0.0) (change / referenceClose) * 100.0 else 0.0

                _uiState.update { current ->
                  current.copy(
                    liveQuote =
                      LiveQuoteState(
                        token = tick.token,
                        ltp = tick.lastTradedPrice,
                        change = change,
                        changePct = changePct,
                        dayOpen = tick.dayOpen,
                        dayHigh = tick.dayHigh,
                        dayLow = tick.dayLow,
                        prevClose = referenceClose,
                        volumeForDay = tick.volumeForDay,
                        lastTickTimestampMs = tick.exchangeTimestampMs,
                      )
                  )
                }

                repository.processLiveTick(
                  token = activeSettings.selectedToken,
                  exchange = activeSettings.selectedExchange,
                  timeframe = activeSettings.timeframe,
                  tick = tick,
                  symbol = activeSettings.selectedSymbol,
                )
              }
              is WebSocketFeedEvent.Disconnected -> {
                _uiState.update {
                  it.copy(
                    isWebSocketConnecting = false,
                    errorMessage = event.reason,
                  )
                }
                repository.updateFeedStatus(FeedStatus.OFFLINE)
              }
            }
          }
      }
  }

  fun disconnectLiveFeed() {
    webSocketJob?.cancel()
    webSocketJob = null
    scope.launch {
      _uiState.update { it.copy(isWebSocketConnecting = false) }
      repository.updateFeedStatus(FeedStatus.OFFLINE)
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
          errorMessage = result.exceptionOrNull()?.message,
        )
      }
      if (result.isSuccess) {
        connectLiveFeed()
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
            errorMessage = null,
          )
        }
        connectLiveFeed()
      } else {
        _uiState.update {
          it.copy(
            isSyncing = false,
            syncProgressMessage = null,
            errorMessage = result.exceptionOrNull()?.message ?: "Angel One connection failed.",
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

  fun openInstrumentPicker() {
    _uiState.update { it.copy(showInstrumentPickerDialog = true, instrumentQuery = "") }
    loadInstrumentResults("")
  }

  fun dismissInstrumentPicker() {
    _uiState.update { it.copy(showInstrumentPickerDialog = false) }
  }

  fun onInstrumentQueryChanged(query: String) {
    _uiState.update { it.copy(instrumentQuery = query) }
    loadInstrumentResults(query)
  }

  private fun loadInstrumentResults(query: String) {
    scope.launch {
      val items = repository.searchInstruments(query)
      _uiState.update { it.copy(searchResults = items) }
    }
  }

  fun selectInstrument(instrument: InstrumentItem) {
    scope.launch {
      _uiState.update { it.copy(liveQuote = null) }
      repository.updateSelectedInstrument(
        symbol = instrument.symbol,
        token = instrument.token,
        exchange = instrument.exchangeSegment,
      )
      _uiState.update {
        it.copy(
          showInstrumentPickerDialog = false,
          isSyncing = true,
          syncProgressMessage = "Fetching historical candles for ${instrument.symbol}...",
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
      if (result.isSuccess) {
        connectLiveFeed()
      }
    }
  }

  fun selectTimeframe(timeframe: String) {
    scope.launch {
      repository.updateTimeframe(timeframe)
      if (_uiState.value.settings.hasJwtSession || _uiState.value.settings.hasApiCredentials) {
        _uiState.update {
          it.copy(
            isSyncing = true,
            syncProgressMessage = "Loading $timeframe candles & SMC zones...",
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
              dismissedAiPromptSignalId = if (signalSource == "AI_SIGNAL") current.latestSignal?.signalId else current.dismissedAiPromptSignalId,
              paperTradeTicket =
                current.paperTradeTicket.copy(
                  lastExecutionMessage = "Filled ${outcome.order.side.label} ${outcome.order.quantity} @ ${outcome.fillResult.filledPrice} (Slippage ₹${outcome.fillResult.totalSlippageCost}, ${outcome.fillResult.brokerageBreakdown})",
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

  fun onCleared() {
    webSocketJob?.cancel()
    scope.cancel()
  }

  private data class ObservedBundle(
    val settings: com.aimit.domain.model.AppSettingsState,
    val metrics: com.aimit.domain.model.DatabaseMetrics,
    val candles: List<com.aimit.domain.model.CandlePoint>,
    val smcZones: List<com.aimit.smc.AgentResultItem>,
    val latestSignal: com.aimit.smc.ResearchSignal?,
    val orders: List<com.aimit.domain.model.VirtualOrderItem>,
    val positions: List<com.aimit.domain.model.VirtualPositionItem>,
  )
}
