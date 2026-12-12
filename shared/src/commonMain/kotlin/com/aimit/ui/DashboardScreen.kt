package com.aimit.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Search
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aimit.domain.model.AppSettingsState
import com.aimit.domain.model.DashboardUiState
import com.aimit.domain.model.FeedStatus
import com.aimit.domain.model.InstrumentItem
import com.aimit.domain.model.ResearchSignalAction
import com.aimit.domain.model.TerminalModule
import com.aimit.domain.model.TerminalTab
import com.aimit.domain.model.TradeSide
import com.aimit.domain.model.TradingMode
import com.aimit.smc.SmcZoneType
import com.aimit.ui.components.AiTradePromptBanner
import com.aimit.ui.components.ChartCanvasCard
import com.aimit.ui.components.ModuleGrid
import com.aimit.ui.components.ResearchResultCard
import com.aimit.ui.components.SmcZonesCard
import com.aimit.ui.screens.PaperTradingScreen
import com.aimit.ui.theme.AimitColors
import com.aimit.ui.theme.LocalMonoFontFamily
import com.aimit.viewmodel.DashboardViewModel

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
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().widthIn(max = 1120.dp),
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          DashboardHeader(
            uiState = uiState,
            currentTab = uiState.currentTab,
            onTabSelected = viewModel::switchTab,
            onModeClick = viewModel::onModeBadgeClicked,
            onFeedClick = viewModel::toggleLiveFeed,
            onCredentialsClick = viewModel::openCredentialsDialog,
            onSyncClick = { viewModel.syncMarketData() },
          )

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
              viewModel.executePaperOrder(
                side = if (sig.action == ResearchSignalAction.BUY) TradeSide.BUY else TradeSide.SELL,
                quantity = 25L,
                stopLoss = sig.stopLoss,
                targetPrice = sig.targetPrice,
                signalSource = "AI_SIGNAL",
              )
            },
            onDismiss = viewModel::dismissAiPrompt,
          )

          when (uiState.currentTab) {
            TerminalTab.DASHBOARD -> {
              Column(
                modifier = Modifier.fillMaxSize().verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(14.dp),
              ) {
                if (isWideLayout) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.Top,
                  ) {
                    Column(
                      modifier = Modifier.weight(1.35f),
                      verticalArrangement = Arrangement.spacedBy(14.dp),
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
                        latestSignal = uiState.latestSignal,
                        chartHeight = 320.dp,
                      )
                      SmcZonesCard(zones = uiState.smcZones)
                      ResearchResultCard(
                        researchResult = uiState.researchResult,
                        metrics = uiState.metrics,
                        isDatabaseReady = uiState.isDatabaseReady,
                      )
                    }

                    Column(
                      modifier = Modifier.weight(1f),
                      verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                      Text(
                        text = "TERMINAL MODULES",
                        style = MaterialTheme.typography.labelMedium,
                        color = AimitColors.TextMuted,
                      )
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
                    latestSignal = uiState.latestSignal,
                    chartHeight = 244.dp,
                  )

                  SmcZonesCard(zones = uiState.smcZones)

                  ModuleGrid(
                    columns = 2,
                    onModuleClick = viewModel::onModuleClicked,
                  )

                  ResearchResultCard(
                    researchResult = uiState.researchResult,
                    metrics = uiState.metrics,
                    isDatabaseReady = uiState.isDatabaseReady,
                  )
                }
              }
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
      results = uiState.searchResults,
      totalInstrumentsInDb = uiState.metrics.instrumentsCount,
      onQueryChange = viewModel::onInstrumentQueryChanged,
      onSelectInstrument = viewModel::selectInstrument,
      onSyncInstruments = { viewModel.syncMarketData(forceRefreshInstruments = true) },
      onDismiss = viewModel::dismissInstrumentPicker,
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
private fun DashboardHeader(
  uiState: DashboardUiState,
  currentTab: TerminalTab,
  onTabSelected: (TerminalTab) -> Unit,
  onModeClick: () -> Unit,
  onFeedClick: () -> Unit,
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
            text = "LOCAL",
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
        Surface(
          modifier =
            Modifier.size(40.dp)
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
            Modifier.size(40.dp)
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

    // Tabs & Mode / Feed status strip
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        modifier =
          Modifier.background(AimitColors.TerminalSurface, RoundedCornerShape(10.dp))
            .border(1.dp, AimitColors.TerminalBorder, RoundedCornerShape(10.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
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

      Surface(
        modifier =
          Modifier.weight(1f)
            .defaultMinSize(minHeight = 40.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onModeClick)
            .testTag("mode_status_chip"),
        shape = RoundedCornerShape(10.dp),
        color = AimitColors.TerminalSurfaceElevated,
        border = BorderStroke(1.dp, modeColor.copy(alpha = 0.45f)),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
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
            .defaultMinSize(minHeight = 40.dp)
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
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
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
              text = "📌 Angel One Link Kaise Karein:",
              style = MaterialTheme.typography.labelMedium,
              color = AimitColors.CyanAccent,
              fontWeight = FontWeight.Bold,
            )
            Text(
              text = "1. SmartAPI Key: smartapi.angelone.in par 'Create an App' karke API Key copy karein.\n2. Client ID: Aapka Angel One User ID (e.g. A123456).\n3. MPIN: 4-digit Trading PIN / Password.\n4. TOTP: smartapi.angelone.in/enable-totp par QR scan karte waqt jo Secret Key milti hai wo daalein (auto-refresh hoga) ya live 6-digit Authenticator code daalein.",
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
            text = "Full Instrument Master download karein (OpenAPI Scrip Master)",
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
  results: List<InstrumentItem>,
  totalInstrumentsInDb: Long,
  onQueryChange: (String) -> Unit,
  onSelectInstrument: (InstrumentItem) -> Unit,
  onSyncInstruments: () -> Unit,
  onDismiss: () -> Unit,
) {
  val monoFont = LocalMonoFontFamily.current

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = AimitColors.TerminalSurfaceElevated,
    title = {
      Text(
        text = "Instruments ($totalInstrumentsInDb)",
        style = MaterialTheme.typography.titleMedium,
        color = AimitColors.TextPrimary,
      )
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
          value = query,
          onValueChange = onQueryChange,
          placeholder = { Text("Search NIFTY, BANKNIFTY, SBIN...") },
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
                  "Instrument Master not downloaded yet. Sync with Angel One to populate SQLDelight."
                else "No matching instruments in SQLDelight.",
              style = MaterialTheme.typography.bodySmall,
              color = AimitColors.TextSecondary,
            )
            if (totalInstrumentsInDb == 0L) {
              OutlinedButton(onClick = onSyncInstruments) {
                Text("Download Master", color = AimitColors.CyanAccent)
              }
            }
          }
        } else {
          LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
            items(results, key = { it.token }) { item ->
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
                    text = "${item.name} • Lot ${item.lotSize}",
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
        "Local virtual_orders and virtual_positions tables are initialized in SQLDelight. Switch to the 'Paper Trade' tab to view live order executions and open positions."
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
            it.zoneType == SmcZoneType.BSL || it.zoneType == SmcZoneType.SSL
          }
        if (items.isEmpty()) "LiquidityAgent: 0 BSL/SSL pools detected on ${uiState.settings.selectedSymbol} (${uiState.settings.timeframe})."
        else items.take(4).joinToString("\n") { "• [${it.zoneType.label}] ${it.summary}" }
      }
      TerminalModule.FVG -> {
        val items =
          uiState.smcZones.filter {
            it.zoneType == SmcZoneType.BULLISH_FVG ||
              it.zoneType == SmcZoneType.BEARISH_FVG ||
              it.zoneType == SmcZoneType.BULLISH_OB ||
              it.zoneType == SmcZoneType.BEARISH_OB
          }
        if (items.isEmpty()) "FvgAgent & OrderBlockAgent: 0 active FVG/OB zones on ${uiState.settings.selectedSymbol} (${uiState.settings.timeframe})."
        else items.take(4).joinToString("\n") { "• [${it.zoneType.label}] ${it.summary}" }
      }
      TerminalModule.ORDER_FLOW -> {
        val items =
          uiState.smcZones.filter {
            it.zoneType == SmcZoneType.ORDER_FLOW || it.zoneType == SmcZoneType.VWAP_BIAS
          }
        if (items.isEmpty()) "OrderFlowAgent & SessionVwapAgent: awaiting candle or Mode-2 quote delta on ${uiState.settings.selectedSymbol}."
        else items.take(4).joinToString("\n") { "• [${it.zoneType.label}] ${it.summary}" }
      }
      TerminalModule.AI_RESEARCH -> {
        val sig = uiState.latestSignal
        if (sig == null) {
          "Signal: ${uiState.researchResult.headline} • ${uiState.researchResult.summary}"
        } else {
          buildString {
            appendLine("Signal: ${sig.action.label} (${sig.confidencePct}% conf) • Regime: ${sig.regime.label}")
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
