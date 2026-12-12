package com.aimit.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CandlestickChart
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aimit.domain.model.AppSettingsState
import com.aimit.domain.model.DashboardUiState
import com.aimit.domain.model.FeedStatus
import com.aimit.domain.model.InstrumentItem
import com.aimit.domain.model.InstrumentPickerCategory
import com.aimit.domain.model.PriceAlertItem
import com.aimit.domain.model.ResearchSignalAction
import com.aimit.domain.model.TerminalModule
import com.aimit.domain.model.TerminalTab
import com.aimit.domain.model.TradeSide
import com.aimit.domain.model.TradingMode
import com.aimit.domain.model.UniverseCoverageCounts
import com.aimit.smc.SmcZoneType
import com.aimit.ui.components.AgentProcessPipelineCard
import com.aimit.ui.components.AiTradePromptBanner
import com.aimit.ui.components.ChartCanvasCard
import com.aimit.ui.components.IndexMarqueeTicker
import com.aimit.ui.components.ModuleGrid
import com.aimit.ui.components.OptionChainDialog
import com.aimit.ui.components.ResearchResultCard
import com.aimit.ui.components.SmcZonesCard
import com.aimit.ui.components.TickDepthCard
import com.aimit.ui.components.TopFiveScreenerPreviewCard
import com.aimit.ui.screens.AlertsScreen
import com.aimit.ui.screens.OrderWindowScreen
import com.aimit.ui.screens.PaperTradingScreen
import com.aimit.ui.screens.PortfolioScreen
import com.aimit.ui.screens.ScreenerScreen
import com.aimit.ui.screens.WatchlistScreen
import com.aimit.ui.theme.AimitColors
import com.aimit.ui.theme.LocalMonoFontFamily
import com.aimit.viewmodel.DashboardViewModel
import kotlin.math.abs

@Composable
fun DashboardScreen(
  viewModel: DashboardViewModel,
  modifier: Modifier = Modifier,
) {
  val uiState by viewModel.uiState.collectAsState()

  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = AimitColors.ObsidianVoid,
    contentWindowInsets = WindowInsets.safeDrawing,
  ) { innerPadding ->
    BoxWithConstraints(
      modifier =
        Modifier.fillMaxSize()
          .background(AimitColors.ObsidianVoid)
          .padding(innerPadding)
    ) {
      val isWideLayout = maxWidth >= 840.dp
      val scrollState = rememberScrollState()

      Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Column(
          modifier = Modifier.fillMaxSize().widthIn(max = 1140.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          DashboardHeader(
            uiState = uiState,
            currentTab = uiState.currentTab,
            onTabSelected = viewModel::switchTab,
            onModeClick = viewModel::onModeBadgeClicked,
            onFeedClick = viewModel::toggleLiveFeed,
            onBgServiceToggle = { viewModel.toggleBackgroundService(!uiState.isBackgroundServiceEnabled) },
            onCredentialsClick = viewModel::openCredentialsDialog,
            onSyncClick = { viewModel.syncMarketData() },
          )

          IndexMarqueeTicker(
            quotes = uiState.marqueeQuotes,
            onQuoteClick = viewModel::selectMarqueeQuote,
            onRefreshClick = viewModel::refreshMarqueeQuotes,
          )

          UniverseOptionBar(
            counts = uiState.universeCounts,
            onOpenOptionChain = { viewModel.openOptionChain() },
            onOpenUniverse = { viewModel.openInstrumentPicker(InstrumentPickerCategory.ALL) },
          )

          AnimatedVisibility(visible = uiState.latestTriggeredAlertBanner != null) {
            uiState.latestTriggeredAlertBanner?.let { alert ->
              TriggeredAlertToastBanner(
                alert = alert,
                onDismiss = viewModel::dismissAlertBanner,
              )
            }
          }

          AnimatedVisibility(visible = uiState.errorMessage != null) {
            uiState.errorMessage?.let { error ->
              ErrorBanner(
                message = error,
                onDismiss = viewModel::clearError,
              )
            }
          }

          AiTradePromptBanner(
            latestSignal = uiState.latestSignal,
            dismissedSignalId = uiState.dismissedAiPromptSignalId,
            onTakeAiTrade = { sig ->
              viewModel.openOrderWindowWithDraft(
                symbol = sig.symbol,
                token = sig.token,
                exchangeSegment = uiState.settings.selectedExchange,
                side = if (sig.action == ResearchSignalAction.BUY) TradeSide.BUY else TradeSide.SELL,
                entryPrice = sig.entryPrice,
                stopLoss = sig.stopLoss,
                targetPrice = sig.targetPrice,
                sourceLabel = "AI Signal (${sig.timeframe})",
              )
            },
            onDismiss = viewModel::dismissAiPrompt,
          )

          Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (uiState.currentTab) {
              TerminalTab.DASHBOARD -> {
                Column(
                  modifier = Modifier.fillMaxSize().verticalScroll(scrollState),
                  verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                  if (isWideLayout) {
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.spacedBy(14.dp),
                      verticalAlignment = Alignment.Top,
                    ) {
                      Column(
                        modifier = Modifier.weight(1.35f),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                      ) {
                        ChartCanvasCard(
                          settings = uiState.settings,
                          candles = uiState.candles,
                          liveQuote = uiState.liveQuote,
                          smcZones = uiState.smcZones,
                          isSyncing = uiState.isSyncing,
                          syncProgressMessage = uiState.syncProgressMessage,
                          onInstrumentPickerClick = viewModel::openInstrumentPicker,
                          onTimeframeSelect = viewModel::selectTimeframe,
                          onConfigureCredentialsClick = viewModel::openCredentialsDialog,
                          onSyncNowClick = { viewModel.syncMarketData() },
                          onSyncFiveYearClick = viewModel::syncFiveYearHistory,
                          latestSignal = uiState.latestSignal,
                          chartHeight = 320.dp,
                        )
                        AgentProcessPipelineCard(
                          latestSignal = uiState.latestSignal,
                          hasCandles = uiState.candles.isNotEmpty(),
                          onRunAnalysisNow = viewModel::runAiAnalysisNow,
                        )
                        TickDepthCard(
                          liveQuote = uiState.liveQuote,
                          recentTicks = uiState.recentTicks,
                          rateLimiter = uiState.rateLimiter,
                          hasJwtSession = uiState.settings.hasJwtSession,
                          onFetchRestQuote = viewModel::fetchRestMarketQuote,
                        )
                      }

                      Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                      ) {
                        ResearchResultCard(
                          researchResult = uiState.researchResult,
                          metrics = uiState.metrics,
                          isDatabaseReady = uiState.isDatabaseReady,
                          latestSignal = uiState.latestSignal,
                          onExecuteSignalClick = {
                            val r = uiState.researchResult
                            if (r.action != ResearchSignalAction.WAIT) {
                              viewModel.openOrderWindowWithDraft(
                                symbol = uiState.settings.selectedSymbol,
                                token = uiState.settings.selectedToken,
                                exchangeSegment = uiState.settings.selectedExchange,
                                side = if (r.action == ResearchSignalAction.BUY) TradeSide.BUY else TradeSide.SELL,
                                entryPrice = r.entryPrice ?: (uiState.liveQuote?.ltp ?: 0.0),
                                stopLoss = r.stopLoss,
                                targetPrice = r.targetPrice,
                                sourceLabel = "Research Signal (${uiState.settings.timeframe})",
                              )
                            }
                          },
                          onExecuteOptionClick = { optPlan ->
                            viewModel.openOrderWindowWithDraft(
                              symbol = optPlan.contractSymbol,
                              token = optPlan.contractToken.ifBlank { uiState.settings.selectedToken },
                              exchangeSegment = optPlan.exchangeSegment,
                              side = TradeSide.BUY,
                              entryPrice = optPlan.estimatedPremium,
                              stopLoss = optPlan.optionStopLoss,
                              targetPrice = optPlan.optionTarget1,
                              sourceLabel = "Options Engine (${optPlan.optionRight} ${optPlan.strikePrice.toInt()})",
                            )
                          },
                        )
                        TopFiveScreenerPreviewCard(
                          setups = uiState.screenerSetups,
                          isScanning = uiState.isScanningScreener,
                          onOpenFullScreener = { viewModel.switchTab(TerminalTab.SCREENER) },
                          onScanNow = { viewModel.scanScreener(fetchFromRemote = true) },
                          onExecuteSetup = { setup ->
                            viewModel.openOrderWindowWithDraft(
                              symbol = setup.symbol,
                              token = setup.token,
                              exchangeSegment = setup.exchangeSegment,
                              side = if (setup.action == ResearchSignalAction.BUY) TradeSide.BUY else TradeSide.SELL,
                              entryPrice = setup.entryPrice,
                              stopLoss = setup.stopLoss,
                              targetPrice = setup.targetPrice,
                              sourceLabel = "Cyclical Screener #${setup.rank}",
                            )
                          },
                        )
                        SmcZonesCard(zones = uiState.smcZones)
                        ModuleGrid(
                          columns = 2,
                          onModuleClick = viewModel::onModuleClicked,
                        )
                      }
                    }
                  } else {
                    ChartCanvasCard(
                      settings = uiState.settings,
                      candles = uiState.candles,
                      liveQuote = uiState.liveQuote,
                      smcZones = uiState.smcZones,
                      isSyncing = uiState.isSyncing,
                      syncProgressMessage = uiState.syncProgressMessage,
                      onInstrumentPickerClick = viewModel::openInstrumentPicker,
                      onTimeframeSelect = viewModel::selectTimeframe,
                      onConfigureCredentialsClick = viewModel::openCredentialsDialog,
                      onSyncNowClick = { viewModel.syncMarketData() },
                      onSyncFiveYearClick = viewModel::syncFiveYearHistory,
                      latestSignal = uiState.latestSignal,
                      chartHeight = 240.dp,
                    )

                    ResearchResultCard(
                      researchResult = uiState.researchResult,
                      metrics = uiState.metrics,
                      isDatabaseReady = uiState.isDatabaseReady,
                      latestSignal = uiState.latestSignal,
                      onExecuteSignalClick = {
                        val r = uiState.researchResult
                        if (r.action != ResearchSignalAction.WAIT) {
                          viewModel.openOrderWindowWithDraft(
                            symbol = uiState.settings.selectedSymbol,
                            token = uiState.settings.selectedToken,
                            exchangeSegment = uiState.settings.selectedExchange,
                            side = if (r.action == ResearchSignalAction.BUY) TradeSide.BUY else TradeSide.SELL,
                            entryPrice = r.entryPrice ?: (uiState.liveQuote?.ltp ?: 0.0),
                            stopLoss = r.stopLoss,
                            targetPrice = r.targetPrice,
                            sourceLabel = "Research Signal (${uiState.settings.timeframe})",
                          )
                        }
                      },
                      onExecuteOptionClick = { optPlan ->
                        viewModel.openOrderWindowWithDraft(
                          symbol = optPlan.contractSymbol,
                          token = optPlan.contractToken.ifBlank { uiState.settings.selectedToken },
                          exchangeSegment = optPlan.exchangeSegment,
                          side = TradeSide.BUY,
                          entryPrice = optPlan.estimatedPremium,
                          stopLoss = optPlan.optionStopLoss,
                          targetPrice = optPlan.optionTarget1,
                          sourceLabel = "Options Engine (${optPlan.optionRight} ${optPlan.strikePrice.toInt()})",
                        )
                      },
                    )

                    TopFiveScreenerPreviewCard(
                      setups = uiState.screenerSetups,
                      isScanning = uiState.isScanningScreener,
                      onOpenFullScreener = { viewModel.switchTab(TerminalTab.SCREENER) },
                      onScanNow = { viewModel.scanScreener(fetchFromRemote = true) },
                      onExecuteSetup = { setup ->
                        viewModel.openOrderWindowWithDraft(
                          symbol = setup.symbol,
                          token = setup.token,
                          exchangeSegment = setup.exchangeSegment,
                          side = if (setup.action == ResearchSignalAction.BUY) TradeSide.BUY else TradeSide.SELL,
                          entryPrice = setup.entryPrice,
                          stopLoss = setup.stopLoss,
                          targetPrice = setup.targetPrice,
                          sourceLabel = "Cyclical Screener #${setup.rank}",
                        )
                      },
                    )

                    AgentProcessPipelineCard(
                      latestSignal = uiState.latestSignal,
                      hasCandles = uiState.candles.isNotEmpty(),
                      onRunAnalysisNow = viewModel::runAiAnalysisNow,
                    )

                    TickDepthCard(
                      liveQuote = uiState.liveQuote,
                      recentTicks = uiState.recentTicks,
                      rateLimiter = uiState.rateLimiter,
                      hasJwtSession = uiState.settings.hasJwtSession,
                      onFetchRestQuote = viewModel::fetchRestMarketQuote,
                    )

                    SmcZonesCard(zones = uiState.smcZones)

                    ModuleGrid(
                      columns = 2,
                      onModuleClick = viewModel::onModuleClicked,
                    )
                  }
                }
              }

              TerminalTab.SCREENER -> {
                ScreenerScreen(
                  uiState = uiState,
                  onSelectFilter = viewModel::onScreenerFilterSelected,
                  onScanScreener = { viewModel.scanScreener(fetchFromRemote = true) },
                  onOpenChart = { setup ->
                    viewModel.selectInstrument(
                      InstrumentItem(
                        token = setup.token,
                        symbol = setup.symbol,
                        name = setup.symbol,
                        expiry = "",
                        strike = -1.0,
                        lotSize = 1L,
                        instrumentType = setup.category.name,
                        exchangeSegment = setup.exchangeSegment,
                        tickSize = 0.05,
                      )
                    )
                    viewModel.switchTab(TerminalTab.DASHBOARD)
                  },
                  onExecuteSetup = { setup ->
                    viewModel.openOrderWindowWithDraft(
                      symbol = setup.symbol,
                      token = setup.token,
                      exchangeSegment = setup.exchangeSegment,
                      side = if (setup.action == ResearchSignalAction.BUY) TradeSide.BUY else TradeSide.SELL,
                      entryPrice = setup.entryPrice,
                      stopLoss = setup.stopLoss,
                      targetPrice = setup.targetPrice,
                      sourceLabel = "Cyclical Screener #${setup.rank}",
                    )
                  },
                )
              }

              TerminalTab.WATCHLIST -> {
                WatchlistScreen(
                  uiState = uiState,
                  onSelectCategory = viewModel::onWatchlistCategorySelected,
                  onQueryChange = viewModel::onWatchlistQueryChanged,
                  onRefreshQuotes = viewModel::refreshMarqueeQuotes,
                  onTogglePin = viewModel::toggleWatchlistPin,
                  onOpenChart = viewModel::selectWatchlistItem,
                  onQuickOrder = { item, side ->
                    viewModel.openOrderWindowWithDraft(
                      symbol = item.symbol,
                      token = item.token,
                      exchangeSegment = item.exchangeSegment,
                      side = side,
                      entryPrice = item.lastPrice,
                      stopLoss = null,
                      targetPrice = null,
                      sourceLabel = "Watchlist (${item.category.label})",
                    )
                  },
                  onQuickAlert = { item ->
                    viewModel.selectWatchlistItem(item)
                    viewModel.switchTab(TerminalTab.ALERTS)
                  },
                )
              }

              TerminalTab.ALERTS -> {
                AlertsScreen(
                  uiState = uiState,
                  onCreateAlert = viewModel::createAlert,
                  onToggleAlert = viewModel::toggleAlert,
                  onDeleteAlert = viewModel::deleteAlert,
                )
              }

              TerminalTab.ORDER_WINDOW -> {
                OrderWindowScreen(
                  uiState = uiState,
                  onRefreshBooks = viewModel::refreshOrderAndTradeBooks,
                  onEstimateCost = viewModel::estimateLiveOrderCost,
                  onPlaceLiveOrder = viewModel::placeLiveSmartApiOrder,
                  onPlacePaperOrder = viewModel::executePaperOrder,
                  onClearDraft = viewModel::clearPendingOrderDraft,
                  onModifyOrder = viewModel::modifyLiveOrderPrice,
                  onCancelOrder = viewModel::cancelLiveOrder,
                  onCreateGttRule = viewModel::createGttRule,
                  onOpenCredentials = viewModel::openCredentialsDialog,
                )
              }

              TerminalTab.PORTFOLIO -> {
                PortfolioScreen(
                  uiState = uiState,
                  onVerifyConnectivity = viewModel::verifySmartApiConnectivity,
                  onRefreshJwt = viewModel::refreshJwtSession,
                  onLogout = viewModel::logoutAngelOne,
                  onRefreshPortfolio = viewModel::refreshPortfolio,
                  onConvertPosition = { pos, targetProd ->
                    val netQty = abs(pos.netqty.toIntOrNull() ?: 0)
                    if (netQty > 0) {
                      viewModel.convertLivePosition(
                        exchange = pos.exchange,
                        symbolToken = pos.symboltoken,
                        tradingSymbol = pos.tradingsymbol,
                        oldProductType = pos.producttype,
                        newProductType = targetProd,
                        transactionType = if ((pos.netqty.toIntOrNull() ?: 0) >= 0) "BUY" else "SELL",
                        quantity = netQty,
                      )
                    }
                  },
                  onOpenCredentials = viewModel::openCredentialsDialog,
                )
              }

              TerminalTab.PAPER_TRADING -> {
                PaperTradingScreen(
                  uiState = uiState,
                  onExecuteOrder = viewModel::executePaperOrder,
                  onClosePosition = viewModel::closeVirtualPosition,
                )
              }
            }
          }

          // Aligned Copyright Footer
          CopyrightFooter()
        }
      }
    }
  }

  if (uiState.showModeSwitchDialog) {
    ModeSwitchDialog(
      currentMode = uiState.settings.tradingMode,
      onSelectMode = viewModel::setTradingMode,
      onDismiss = viewModel::dismissModeSwitchDialog,
    )
  }

  if (uiState.showCredentialsDialog) {
    AngelOneCredentialsDialog(
      settings = uiState.settings,
      errorMessage = uiState.errorMessage,
      isSyncing = uiState.isSyncing,
      syncProgressMessage = uiState.syncProgressMessage,
      onSaveAndSync = viewModel::saveCredentialsAndSync,
      onDismiss = viewModel::dismissCredentialsDialog,
    )
  }

  if (uiState.showInstrumentPickerDialog) {
    InstrumentPickerDialog(
      query = uiState.instrumentQuery,
      selectedCategory = uiState.instrumentPickerCategory,
      results = uiState.searchResults,
      totalInstrumentsInDb = uiState.metrics.instrumentsCount,
      universeCounts = uiState.universeCounts,
      onCategoryChange = viewModel::onInstrumentPickerCategorySelected,
      onQueryChange = viewModel::onInstrumentQueryChanged,
      onSelectInstrument = viewModel::selectInstrument,
      onSyncInstruments = { viewModel.syncMarketData(forceRefreshInstruments = true) },
      onDismiss = viewModel::dismissInstrumentPicker,
    )
  }

  if (uiState.showOptionChainModal) {
    OptionChainDialog(
      chainState = uiState.optionChain,
      selectedUnderlying = uiState.selectedOptionChainRoot,
      onSelectUnderlying = viewModel::selectOptionChainUnderlying,
      onRefreshChain = viewModel::refreshDashboardOptionChain,
      onSelectOptionTrade = { token, symbol, side, price, strike, right ->
        viewModel.dismissOptionChainModal()
        viewModel.openOrderWindowWithDraft(
          symbol = symbol,
          token = token,
          exchangeSegment = if (symbol.contains("SENSEX") || symbol.contains("BSE")) "BFO" else "NFO",
          side = side,
          entryPrice = price,
          stopLoss = if (side == TradeSide.BUY) (price * 0.7) else (price * 1.3),
          targetPrice = if (side == TradeSide.BUY) (price * 1.6) else (price * 0.4),
          sourceLabel = "Option Chain ($right ${strike.toInt()})",
        )
      },
      onDismiss = viewModel::dismissOptionChainModal,
    )
  }

  uiState.activeModuleDetail?.let { module ->
    ModuleStatusDialog(
      module = module,
      uiState = uiState,
      onRunAiAnalysis = viewModel::runAiAnalysisNow,
      onDismiss = viewModel::dismissModuleDetail,
    )
  }
}

@Composable
private fun CopyrightFooter() {
  val monoFont = LocalMonoFontFamily.current
  Surface(
    modifier = Modifier.fillMaxWidth().testTag("copyright_footer"),
    shape = RoundedCornerShape(8.dp),
    color = AimitColors.TerminalSurface,
    border = BorderStroke(1.dp, AimitColors.TerminalBorder.copy(alpha = 0.6f)),
  ) {
    Text(
      text = "Copyright © Harish Rawat • AIMIT Quant Terminal (7-Agent MTF Engine)",
      fontFamily = monoFont,
      fontSize = 10.sp,
      fontWeight = FontWeight.Medium,
      color = AimitColors.TextSecondary,
      textAlign = TextAlign.Center,
      modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
    )
  }
}

@Composable
private fun TriggeredAlertToastBanner(
  alert: PriceAlertItem,
  onDismiss: () -> Unit,
) {
  Surface(
    modifier = Modifier.fillMaxWidth().testTag("triggered_alert_banner"),
    shape = RoundedCornerShape(10.dp),
    color = AimitColors.AmberWait.copy(alpha = 0.16f),
    border = BorderStroke(1.dp, AimitColors.AmberWait.copy(alpha = 0.65f)),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
        Icon(
          imageVector = Icons.Outlined.NotificationsActive,
          contentDescription = "Triggered Alert",
          tint = AimitColors.AmberWait,
          modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = alert.triggeredMessage,
          style = MaterialTheme.typography.bodySmall,
          fontWeight = FontWeight.SemiBold,
          color = AimitColors.TextPrimary,
        )
      }
      IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
        Icon(
          imageVector = Icons.Outlined.Close,
          contentDescription = "Dismiss Alert",
          tint = AimitColors.AmberWait,
          modifier = Modifier.size(16.dp),
        )
      }
    }
  }
}

@Composable
private fun DashboardHeader(
  uiState: DashboardUiState,
  currentTab: TerminalTab,
  onTabSelected: (TerminalTab) -> Unit,
  onModeClick: () -> Unit,
  onFeedClick: () -> Unit,
  onBgServiceToggle: () -> Unit,
  onCredentialsClick: () -> Unit,
  onSyncClick: () -> Unit,
) {
  val monoFont = LocalMonoFontFamily.current
  val mode = uiState.settings.tradingMode
  val feed = uiState.settings.feedStatus
  val modeColor =
    if (mode == TradingMode.PAPER) AimitColors.CyanAccent else AimitColors.CrimsonBear
  val feedColor =
    if (feed == FeedStatus.LIVE) AimitColors.EmeraldBull else AimitColors.TextMuted

  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth().testTag("aimit_header"),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          text = "AIMIT",
          style = MaterialTheme.typography.headlineMedium,
          color = AimitColors.TextPrimary,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Box(
          modifier =
            Modifier.background(
                color = AimitColors.CyanAccent.copy(alpha = 0.14f),
                shape = RoundedCornerShape(6.dp),
              )
              .border(
                width = 1.dp,
                color = AimitColors.CyanAccent.copy(alpha = 0.5f),
                shape = RoundedCornerShape(6.dp),
              )
              .padding(horizontal = 8.dp, vertical = 3.dp)
              .testTag("local_badge")
        ) {
          Text(
            text = "PRO",
            fontFamily = monoFont,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp,
            color = AimitColors.CyanAccent,
          )
        }
      }

      Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        // Background / Screen-off monitor toggle pill
        Surface(
          modifier =
            Modifier.height(36.dp)
              .clip(RoundedCornerShape(10.dp))
              .clickable(onClick = onBgServiceToggle)
              .testTag("bg_monitor_toggle_button"),
          shape = RoundedCornerShape(10.dp),
          color =
            if (uiState.isBackgroundServiceEnabled) AimitColors.EmeraldBull.copy(alpha = 0.12f)
            else AimitColors.TerminalSurface,
          border =
            BorderStroke(
              1.dp,
              if (uiState.isBackgroundServiceEnabled) AimitColors.EmeraldBull.copy(alpha = 0.5f)
              else AimitColors.TerminalBorder,
            ),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(
              imageVector = Icons.Outlined.Shield,
              contentDescription = "Background Screen-Off Monitor",
              tint =
                if (uiState.isBackgroundServiceEnabled) AimitColors.EmeraldBull
                else AimitColors.TextMuted,
              modifier = Modifier.size(14.dp),
            )
            Text(
              text = if (uiState.isBackgroundServiceEnabled) "BG ON" else "BG OFF",
              fontFamily = monoFont,
              fontSize = 9.sp,
              fontWeight = FontWeight.Bold,
              color =
                if (uiState.isBackgroundServiceEnabled) AimitColors.EmeraldBull
                else AimitColors.TextMuted,
            )
          }
        }

        Surface(
          modifier =
            Modifier.size(36.dp)
              .clip(RoundedCornerShape(10.dp))
              .clickable(onClick = onCredentialsClick)
              .testTag("angel_credentials_button"),
          shape = RoundedCornerShape(10.dp),
          color = AimitColors.TerminalSurface,
          border =
            BorderStroke(
              1.dp,
              if (uiState.settings.hasApiCredentials) AimitColors.EmeraldBull.copy(alpha = 0.45f)
              else AimitColors.AmberWait.copy(alpha = 0.55f),
            ),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Outlined.Key,
              contentDescription = "Configure Angel One API",
              tint =
                if (uiState.settings.hasApiCredentials) AimitColors.EmeraldBull
                else AimitColors.AmberWait,
              modifier = Modifier.size(18.dp),
            )
          }
        }

        Surface(
          modifier =
            Modifier.size(36.dp)
              .clip(RoundedCornerShape(10.dp))
              .clickable(enabled = !uiState.isSyncing, onClick = onSyncClick)
              .testTag("sync_market_data_button"),
          shape = RoundedCornerShape(10.dp),
          color = AimitColors.TerminalSurface,
          border = BorderStroke(1.dp, AimitColors.TerminalBorder),
        ) {
          Box(contentAlignment = Alignment.Center) {
            if (uiState.isSyncing) {
              CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = AimitColors.CyanAccent,
                strokeWidth = 2.dp,
              )
            } else {
              Icon(
                imageVector = Icons.Outlined.Sync,
                contentDescription = "Sync Angel One Market Data",
                tint = AimitColors.CyanAccent,
                modifier = Modifier.size(18.dp),
              )
            }
          }
        }
      }
    }

    // Aligned Navigation Tabs + Mode / Feed status strip
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .background(AimitColors.TerminalSurface, RoundedCornerShape(10.dp))
            .border(1.dp, AimitColors.TerminalBorder, RoundedCornerShape(10.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        TerminalTab.entries.forEach { tab ->
          val selected = tab == currentTab
          Box(
            modifier =
              Modifier.clip(RoundedCornerShape(8.dp))
                .background(
                  if (selected) AimitColors.CyanAccent.copy(alpha = 0.18f)
                  else Color.Transparent
                )
                .clickable { onTabSelected(tab) }
                .padding(horizontal = 12.dp, vertical = 7.dp)
                .testTag("tab_${tab.name.lowercase()}")
          ) {
            Text(
              text = tab.label,
              fontFamily = monoFont,
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              color = if (selected) AimitColors.CyanAccent else AimitColors.TextSecondary,
            )
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Surface(
          modifier =
            Modifier.weight(1f)
              .defaultMinSize(minHeight = 38.dp)
              .clip(RoundedCornerShape(10.dp))
              .clickable(onClick = onModeClick)
              .testTag("mode_status_chip"),
          shape = RoundedCornerShape(10.dp),
          color = AimitColors.TerminalSurfaceElevated,
          border = BorderStroke(1.dp, modeColor.copy(alpha = 0.45f)),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "Mode: ${mode.label}",
              fontFamily = monoFont,
              fontSize = 11.sp,
              fontWeight = FontWeight.SemiBold,
              color = modeColor,
            )
            Icon(
              imageVector = Icons.Outlined.SwapHoriz,
              contentDescription = "Switch Trading Mode",
              tint = modeColor,
              modifier = Modifier.size(15.dp),
            )
          }
        }

        Surface(
          modifier =
            Modifier.weight(1f)
              .defaultMinSize(minHeight = 38.dp)
              .clip(RoundedCornerShape(10.dp))
              .clickable(onClick = onFeedClick)
              .testTag("feed_status_chip"),
          shape = RoundedCornerShape(10.dp),
          color =
            if (feed == FeedStatus.LIVE) AimitColors.EmeraldBull.copy(alpha = 0.1f)
            else AimitColors.TerminalSurface,
          border =
            BorderStroke(
              1.dp,
              if (feed == FeedStatus.LIVE) AimitColors.EmeraldBull.copy(alpha = 0.55f)
              else AimitColors.TerminalBorder,
            ),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Box(modifier = Modifier.size(7.dp).background(color = feedColor, shape = CircleShape))
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text =
                  if (uiState.isWebSocketConnecting) "Feed: Connecting"
                  else "Feed: ${feed.label}",
                fontFamily = monoFont,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color =
                  if (feed == FeedStatus.LIVE) AimitColors.EmeraldBull
                  else AimitColors.TextSecondary,
              )
            }
            if (uiState.isWebSocketConnecting) {
              CircularProgressIndicator(
                modifier = Modifier.size(12.dp),
                color = AimitColors.CyanAccent,
                strokeWidth = 1.5.dp,
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ErrorBanner(
  message: String,
  onDismiss: () -> Unit,
) {
  Surface(
    modifier = Modifier.fillMaxWidth().testTag("error_banner"),
    shape = RoundedCornerShape(10.dp),
    color = AimitColors.CrimsonBear.copy(alpha = 0.14f),
    border = BorderStroke(1.dp, AimitColors.CrimsonBear.copy(alpha = 0.5f)),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
        color = AimitColors.TextPrimary,
        modifier = Modifier.weight(1f),
      )
      IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
        Icon(
          imageVector = Icons.Outlined.Close,
          contentDescription = "Dismiss Error",
          tint = AimitColors.CrimsonBear,
          modifier = Modifier.size(16.dp),
        )
      }
    }
  }
}

@Composable
private fun AngelOneCredentialsDialog(
  settings: AppSettingsState,
  errorMessage: String? = null,
  isSyncing: Boolean = false,
  syncProgressMessage: String? = null,
  onSaveAndSync: (
    apiKey: String,
    clientCode: String,
    pin: String,
    totpSecret: String,
    manualTotpOverride: String,
    forceRefreshInstruments: Boolean,
  ) -> Unit,
  onDismiss: () -> Unit,
) {
  var apiKey by remember(settings.apiKey) { mutableStateOf(settings.apiKey) }
  var clientCode by remember(settings.clientCode) { mutableStateOf(settings.clientCode) }
  var pin by remember(settings.pin) { mutableStateOf(settings.pin) }
  var totpSecret by remember(settings.totpSecret) { mutableStateOf(settings.totpSecret) }
  var manualTotp by remember { mutableStateOf("") }
  var forceRefreshInstruments by remember { mutableStateOf(false) }

  val textFieldColors =
    OutlinedTextFieldDefaults.colors(
      focusedBorderColor = AimitColors.CyanAccent,
      unfocusedBorderColor = AimitColors.TerminalBorder,
      focusedTextColor = AimitColors.TextPrimary,
      unfocusedTextColor = AimitColors.TextPrimary,
      focusedLabelColor = AimitColors.CyanAccent,
      unfocusedLabelColor = AimitColors.TextSecondary,
    )

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = AimitColors.TerminalSurfaceElevated,
    title = {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "Angel One SmartAPI Setup",
          style = MaterialTheme.typography.titleMedium,
          color = AimitColors.TextPrimary,
        )
        if (isSyncing) {
          CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            color = AimitColors.CyanAccent,
            strokeWidth = 2.dp,
          )
        }
      }
    },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (isSyncing && syncProgressMessage != null) {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp),
            color = AimitColors.CyanAccent.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, AimitColors.CyanAccent.copy(alpha = 0.4f)),
          ) {
            Row(
              modifier = Modifier.padding(10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                color = AimitColors.CyanAccent,
                strokeWidth = 2.dp,
              )
              Text(
                text = syncProgressMessage,
                style = MaterialTheme.typography.bodySmall,
                color = AimitColors.CyanAccent,
              )
            }
          }
        }

        if (errorMessage != null) {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp),
            color = AimitColors.CrimsonBear.copy(alpha = 0.15f),
            border = BorderStroke(1.dp, AimitColors.CrimsonBear.copy(alpha = 0.5f)),
          ) {
            Text(
              text = errorMessage,
              style = MaterialTheme.typography.bodySmall,
              color = AimitColors.TextPrimary,
              modifier = Modifier.padding(10.dp),
            )
          }
        }

        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(8.dp),
          color = AimitColors.ObsidianVoid,
          border = BorderStroke(1.dp, AimitColors.TerminalBorder),
        ) {
          Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
              text = "Angel One Link Guide:",
              style = MaterialTheme.typography.labelMedium,
              color = AimitColors.CyanAccent,
              fontWeight = FontWeight.Bold,
            )
            Text(
              text = "1. SmartAPI Key: smartapi.angelone.in par 'Create an App' karke API Key copy karein.\n2. Client ID: Aapka Angel One User ID (e.g. A123456).\n3. MPIN: 4-digit Trading PIN / Password.\n4. TOTP: Secret Key daalein (auto-refresh hoga) ya 6-digit Authenticator code daalein.",
              style = MaterialTheme.typography.bodySmall,
              color = AimitColors.TextSecondary,
              fontSize = 11.sp,
              lineHeight = 16.sp,
            )
          }
        }

        OutlinedTextField(
          value = apiKey,
          onValueChange = { apiKey = it.trim() },
          label = { Text("SmartAPI Key") },
          singleLine = true,
          colors = textFieldColors,
          modifier = Modifier.fillMaxWidth().testTag("input_api_key"),
        )

        OutlinedTextField(
          value = clientCode,
          onValueChange = { clientCode = it.trim().uppercase() },
          label = { Text("Client ID / Code (e.g. R123456)") },
          singleLine = true,
          colors = textFieldColors,
          modifier = Modifier.fillMaxWidth().testTag("input_client_code"),
        )

        OutlinedTextField(
          value = pin,
          onValueChange = { pin = it.trim() },
          label = { Text("Trading MPIN / Password") },
          singleLine = true,
          visualTransformation = PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
          colors = textFieldColors,
          modifier = Modifier.fillMaxWidth().testTag("input_pin"),
        )

        OutlinedTextField(
          value = totpSecret,
          onValueChange = { totpSecret = it.trim().replace(" ", "").uppercase() },
          label = { Text("TOTP Secret Key (Base32 Key)") },
          placeholder = { Text("e.g. JBSWY3DPEHPK3PXP") },
          singleLine = true,
          colors = textFieldColors,
          modifier = Modifier.fillMaxWidth().testTag("input_totp_secret"),
        )

        OutlinedTextField(
          value = manualTotp,
          onValueChange = { if (it.length <= 6 && it.all { ch -> ch.isDigit() }) manualTotp = it },
          label = { Text("Ya 6-Digit Live TOTP (Optional)") },
          placeholder = { Text("e.g. 123456") },
          singleLine = true,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          colors = textFieldColors,
          modifier = Modifier.fillMaxWidth().testTag("input_manual_totp"),
        )

        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.clickable { forceRefreshInstruments = !forceRefreshInstruments },
        ) {
          Checkbox(
            checked = forceRefreshInstruments,
            onCheckedChange = { forceRefreshInstruments = it },
            colors = CheckboxDefaults.colors(checkedColor = AimitColors.CyanAccent),
          )
          Text(
            text = "Full Instrument Master download karein (NSE 500 + MCX)",
            style = MaterialTheme.typography.bodySmall,
            color = AimitColors.TextSecondary,
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSaveAndSync(
            apiKey.trim(),
            clientCode.trim().uppercase(),
            pin.trim(),
            totpSecret.trim().replace(" ", "").uppercase(),
            manualTotp.trim(),
            forceRefreshInstruments,
          )
        },
        enabled =
          !isSyncing &&
            apiKey.isNotBlank() &&
            clientCode.isNotBlank() &&
            pin.isNotBlank() &&
            (totpSecret.isNotBlank() || manualTotp.length == 6),
        colors =
          ButtonDefaults.buttonColors(
            containerColor = AimitColors.CyanAccent,
            contentColor = AimitColors.ObsidianVoid,
          ),
        modifier = Modifier.testTag("save_and_sync_button"),
      ) {
        Text(
          text = if (isSyncing) "Connecting..." else "Save & Connect API",
          fontWeight = FontWeight.Bold,
        )
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, enabled = !isSyncing) {
        Text("Cancel", color = AimitColors.TextSecondary)
      }
    },
  )
}

@Composable
private fun InstrumentPickerDialog(
  query: String,
  selectedCategory: InstrumentPickerCategory,
  results: List<InstrumentItem>,
  totalInstrumentsInDb: Long,
  universeCounts: UniverseCoverageCounts,
  onCategoryChange: (InstrumentPickerCategory) -> Unit,
  onQueryChange: (String) -> Unit,
  onSelectInstrument: (InstrumentItem) -> Unit,
  onSyncInstruments: () -> Unit,
  onDismiss: () -> Unit,
) {
  val monoFont = LocalMonoFontFamily.current

  AlertDialog(
    onDismissRequest = onDismiss,
    modifier = Modifier.fillMaxWidth().testTag("instrument_picker_dialog"),
    containerColor = AimitColors.TerminalSurfaceElevated,
    title = {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "Instrument Master & Universe (${results.size})",
            style = MaterialTheme.typography.titleMedium,
            color = AimitColors.TextPrimary,
            fontWeight = FontWeight.Bold,
          )
          IconButton(onClick = onDismiss) {
            Icon(Icons.Outlined.Close, contentDescription = "Close", tint = AimitColors.TextMuted)
          }
        }
        Text(
          text = "N500: ${universeCounts.nifty500StocksCount} • F&O: ${universeCounts.futuresCount + universeCounts.optionsCount} • MCX: ${universeCounts.commoditiesCount} • Quotes: ${universeCounts.liveQuotesCount}",
          fontFamily = monoFont,
          fontSize = 10.sp,
          color = AimitColors.CyanAccent,
        )
      }
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Category Filter Chips
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          InstrumentPickerCategory.entries.forEach { cat ->
            val isSelected = cat == selectedCategory
            Box(
              modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(
                  if (isSelected) AimitColors.CyanAccent.copy(alpha = 0.2f)
                  else AimitColors.ObsidianVoid
                )
                .border(
                  1.dp,
                  if (isSelected) AimitColors.CyanAccent else AimitColors.TerminalBorder,
                  RoundedCornerShape(6.dp)
                )
                .clickable { onCategoryChange(cat) }
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .testTag("instrument_category_${cat.name.lowercase()}")
            ) {
              Text(
                text = cat.label,
                fontFamily = monoFont,
                fontSize = 10.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (isSelected) AimitColors.CyanAccent else AimitColors.TextSecondary,
              )
            }
          }
        }

        OutlinedTextField(
          value = query,
          onValueChange = onQueryChange,
          placeholder = { Text("Search NIFTY, GOLD, CRUDEOIL, RELIANCE...") },
          leadingIcon = {
            Icon(
              imageVector = Icons.Outlined.Search,
              contentDescription = null,
              tint = AimitColors.CyanAccent,
            )
          },
          singleLine = true,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = AimitColors.CyanAccent,
              unfocusedBorderColor = AimitColors.TerminalBorder,
              focusedTextColor = AimitColors.TextPrimary,
              unfocusedTextColor = AimitColors.TextPrimary,
            ),
          modifier = Modifier.fillMaxWidth().testTag("instrument_search_input"),
        )

        if (results.isEmpty()) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text =
                if (totalInstrumentsInDb == 0L)
                  "No matching symbols. Connect Angel One to download full NIFTY 500 & F&O master."
                else "No matching instruments found in selected category (${selectedCategory.label}).",
              style = MaterialTheme.typography.bodySmall,
              color = AimitColors.TextSecondary,
              textAlign = TextAlign.Center,
            )
            if (totalInstrumentsInDb == 0L) {
              OutlinedButton(onClick = onSyncInstruments) {
                Text("Download Master (N500+F&O)", color = AimitColors.CyanAccent)
              }
            }
          }
        } else {
          LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
            items(results, key = { "${it.exchangeSegment}_${it.token}" }) { item ->
              Row(
                modifier =
                  Modifier.fillMaxWidth()
                    .clickable { onSelectInstrument(item) }
                    .padding(vertical = 10.dp, horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = item.symbol,
                    style = MaterialTheme.typography.titleSmall,
                    color = AimitColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text = "${item.name} • Lot ${item.lotSize}" + if (item.strike > 0) " • Stk ${item.strike.toInt()}" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = AimitColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                  Text(
                    text = item.exchangeSegment,
                    fontFamily = monoFont,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = AimitColors.CyanAccent,
                  )
                  Text(
                    text = "#${item.token}",
                    fontFamily = monoFont,
                    fontSize = 10.sp,
                    color = AimitColors.TextMuted,
                  )
                }
              }
              HorizontalDivider(color = AimitColors.TerminalBorder.copy(alpha = 0.5f))
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) {
        Text("Close", color = AimitColors.TextSecondary)
      }
    },
  )
}

@Composable
private fun UniverseOptionBar(
  counts: UniverseCoverageCounts,
  onOpenOptionChain: () -> Unit,
  onOpenUniverse: () -> Unit,
) {
  val monoFont = LocalMonoFontFamily.current

  Surface(
    modifier = Modifier.fillMaxWidth().testTag("universe_option_bar"),
    shape = RoundedCornerShape(10.dp),
    color = AimitColors.TerminalSurface,
    border = BorderStroke(1.dp, AimitColors.TerminalBorder),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        modifier = Modifier
          .weight(1f)
          .clip(RoundedCornerShape(6.dp))
          .clickable(onClick = onOpenUniverse)
          .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Icon(
          imageVector = Icons.Outlined.Layers,
          contentDescription = "Synced Market Universe",
          tint = AimitColors.CyanAccent,
          modifier = Modifier.size(16.dp),
        )
        Column {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
              text = "UNIVERSE SYNC",
              fontFamily = monoFont,
              fontSize = 9.sp,
              fontWeight = FontWeight.Bold,
              color = AimitColors.CyanAccent,
            )
            Text(
              text = "• ${counts.totalMasterCount} Instruments",
              fontFamily = monoFont,
              fontSize = 9.sp,
              color = AimitColors.TextMuted,
            )
          }
          Text(
            text = "N500: ${counts.nifty500StocksCount} | F&O: ${counts.futuresCount + counts.optionsCount} | MCX: ${counts.commoditiesCount} | Quotes: ${counts.liveQuotesCount}",
            fontFamily = monoFont,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            color = AimitColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      Surface(
        modifier = Modifier
          .clip(RoundedCornerShape(8.dp))
          .clickable(onClick = onOpenOptionChain)
          .testTag("open_option_chain_button"),
        shape = RoundedCornerShape(8.dp),
        color = AimitColors.CyanAccent.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, AimitColors.CyanAccent.copy(alpha = 0.6f)),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(
            imageVector = Icons.Outlined.CandlestickChart,
            contentDescription = "Live Option Chain",
            tint = AimitColors.CyanAccent,
            modifier = Modifier.size(15.dp),
          )
          Text(
            text = "OPTION CHAIN",
            fontFamily = monoFont,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = AimitColors.CyanAccent,
          )
        }
      }
    }
  }
}

@Composable
private fun ModeSwitchDialog(
  currentMode: TradingMode,
  onSelectMode: (TradingMode) -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = AimitColors.TerminalSurfaceElevated,
    title = {
      Text(
        text = "Execution Mode",
        style = MaterialTheme.typography.titleMedium,
        color = AimitColors.TextPrimary,
      )
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          text =
            "Select the active execution mode stored in SQLDelight app_settings. Paper mode simulates fills with virtual capital; Live mode routes via Angel One SmartAPI.",
          style = MaterialTheme.typography.bodySmall,
          color = AimitColors.TextSecondary,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          OutlinedButton(
            onClick = { onSelectMode(TradingMode.PAPER) },
            modifier = Modifier.weight(1f).testTag("select_paper_mode_button"),
            border =
              BorderStroke(
                1.dp,
                if (currentMode == TradingMode.PAPER) AimitColors.CyanAccent
                else AimitColors.TerminalBorder,
              ),
          ) {
            Text(
              text = "Paper",
              color =
                if (currentMode == TradingMode.PAPER) AimitColors.CyanAccent
                else AimitColors.TextSecondary,
            )
          }
          Button(
            onClick = { onSelectMode(TradingMode.LIVE) },
            modifier = Modifier.weight(1f).testTag("select_live_mode_button"),
            colors =
              ButtonDefaults.buttonColors(
                containerColor =
                  if (currentMode == TradingMode.LIVE) AimitColors.CrimsonBear
                  else AimitColors.TerminalSurface,
                contentColor = Color.White,
              ),
          ) {
            Text("Live")
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) {
        Text("Close", color = AimitColors.TextSecondary)
      }
    },
  )
}

@Composable
private fun ModuleStatusDialog(
  module: TerminalModule,
  uiState: DashboardUiState,
  onRunAiAnalysis: () -> Unit,
  onDismiss: () -> Unit,
) {
  val monoFont = LocalMonoFontFamily.current
  val descriptionText =
    when (module) {
      TerminalModule.TRADE_JOURNAL ->
        "Local virtual_orders and virtual_positions tables are initialized in SQLDelight. Switch to the 'Paper' or 'Orders' tab to view executions."
      else ->
        "Live SQLDelight agent_results & research_signals telemetry powered by Angel One SmartAPI real candles and WebSocket ticks."
    }

  val tableSummary =
    when (module) {
      TerminalModule.MARKET_STRUCTURE -> {
        val items =
          uiState.smcZones.filter {
            it.zoneType == SmcZoneType.BOS ||
              it.zoneType == SmcZoneType.CHOCH ||
              it.zoneType == SmcZoneType.REGIME
          }
        if (items.isEmpty()) "StructureAgent & RegimeAgent: 0 entries for ${uiState.settings.selectedSymbol} (${uiState.settings.timeframe})."
        else items.take(4).joinToString("\n") { "• [${it.zoneType.label}] ${it.summary}" }
      }
      TerminalModule.LIQUIDITY -> {
        val items =
          uiState.smcZones.filter {
            it.zoneType == SmcZoneType.BSL ||
              it.zoneType == SmcZoneType.SSL ||
              it.zoneType == SmcZoneType.TRAP_HUNT
          }
        if (items.isEmpty()) "LiquidityAgent: 0 BSL/SSL/Trap pools detected on ${uiState.settings.selectedSymbol} (${uiState.settings.timeframe})."
        else items.take(4).joinToString("\n") { "• [${it.zoneType.label}] ${it.summary}" }
      }
      TerminalModule.FVG -> {
        val items =
          uiState.smcZones.filter {
            it.zoneType == SmcZoneType.BULLISH_FVG ||
              it.zoneType == SmcZoneType.BEARISH_FVG ||
              it.zoneType == SmcZoneType.BULLISH_OB ||
              it.zoneType == SmcZoneType.BEARISH_OB ||
              it.zoneType == SmcZoneType.PIVOT_MA
          }
        if (items.isEmpty()) "FvgAgent & OrderBlockAgent: 0 active FVG/OB zones on ${uiState.settings.selectedSymbol} (${uiState.settings.timeframe})."
        else items.take(4).joinToString("\n") { "• [${it.zoneType.label}] ${it.summary}" }
      }
      TerminalModule.ORDER_FLOW -> {
        val items =
          uiState.smcZones.filter {
            it.zoneType == SmcZoneType.ORDER_FLOW || it.zoneType == SmcZoneType.VWAP_BIAS
          }
        if (items.isEmpty()) "OrderFlowAgent & SessionVwapAgent: awaiting candle or Mode-3 quote delta on ${uiState.settings.selectedSymbol}."
        else items.take(4).joinToString("\n") { "• [${it.zoneType.label}] ${it.summary}" }
      }
      TerminalModule.AI_RESEARCH -> {
        val sig = uiState.latestSignal
        if (sig == null) {
          "Signal: ${uiState.researchResult.headline} • ${uiState.researchResult.summary}"
        } else {
          buildString {
            appendLine("Signal: ${sig.action.label} (${sig.confidencePct}% conf) • ${sig.mtfStatus.label}")
            appendLine("Bull Score: ${sig.bullishScore} | Bear Score: ${sig.bearishScore}")
            appendLine(sig.conflictSummary)
            append(sig.rationale)
          }
        }
      }
      TerminalModule.TRADE_JOURNAL ->
        "virtual_orders: ${uiState.metrics.ordersCount} • open virtual_positions: ${uiState.metrics.openPositionsCount}"
    }

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = AimitColors.TerminalSurfaceElevated,
    title = {
      Column {
        Text(
          text = module.title,
          style = MaterialTheme.typography.titleMedium,
          color = AimitColors.TextPrimary,
        )
        Text(
          text = module.subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = AimitColors.CyanAccent,
        )
      }
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = descriptionText,
          style = MaterialTheme.typography.bodySmall,
          color = AimitColors.TextSecondary,
        )
        Box(
          modifier =
            Modifier.fillMaxWidth()
              .background(AimitColors.ObsidianVoid, RoundedCornerShape(8.dp))
              .border(1.dp, AimitColors.TerminalBorder, RoundedCornerShape(8.dp))
              .padding(10.dp)
        ) {
          Text(
            text = tableSummary,
            fontFamily = monoFont,
            fontSize = 11.sp,
            color = AimitColors.TextPrimary,
          )
        }
      }
    },
    confirmButton = {
      if (module == TerminalModule.AI_RESEARCH && uiState.candles.isNotEmpty()) {
        Button(
          onClick = {
            onRunAiAnalysis()
            onDismiss()
          },
          colors =
            ButtonDefaults.buttonColors(
              containerColor = AimitColors.CyanAccent,
              contentColor = AimitColors.ObsidianVoid,
            ),
        ) {
          Text("Re-run 7-Agent Engine", fontWeight = FontWeight.Bold)
        }
      } else {
        TextButton(onClick = onDismiss) {
          Text("OK", color = AimitColors.CyanAccent)
        }
      }
    },
    dismissButton =
      if (module == TerminalModule.AI_RESEARCH && uiState.candles.isNotEmpty()) {
        {
          TextButton(onClick = onDismiss) {
            Text("Close", color = AimitColors.TextSecondary)
          }
        }
      } else null,
  )
}
