package com.aimit.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOne
import app.cash.sqldelight.coroutines.mapToOneOrNull
import com.aimit.db.AimitDatabase
import com.aimit.db.App_settings
import com.aimit.db.currentTimeMillis
import com.aimit.domain.model.AppSettingsState
import com.aimit.domain.model.CandlePoint
import com.aimit.domain.model.DatabaseMetrics
import com.aimit.domain.model.FeedStatus
import com.aimit.domain.model.InstrumentItem
import com.aimit.domain.model.PaperAccountSummary
import com.aimit.domain.model.PositionStatus
import com.aimit.domain.model.ResearchSignalAction
import com.aimit.domain.model.SyncSummary
import com.aimit.domain.model.TradeSide
import com.aimit.domain.model.TradingMode
import com.aimit.domain.model.VirtualOrderItem
import com.aimit.domain.model.VirtualPositionItem
import com.aimit.network.IstDateTimeUtil
import com.aimit.network.LiveMarketTick
import com.aimit.network.SmartApiRestAdapter
import com.aimit.network.SmartApiWebSocketAdapter
import com.aimit.network.TotpGenerator
import com.aimit.network.WebSocketFeedEvent
import com.aimit.smc.AgentResultItem
import com.aimit.smc.AiOrchestrator
import com.aimit.smc.MarketRegime
import com.aimit.smc.OrchestratorOutput
import com.aimit.smc.ResearchSignal
import com.aimit.smc.SmcDirection
import com.aimit.smc.SmcZoneType
import com.aimit.smc.ZoneStatus
import com.aimit.trading.PaperOrderExecutor
import com.aimit.trading.PaperOrderExecutor.Companion.toDomain
import com.aimit.trading.PaperOrderOutcome
import com.aimit.trading.RiskCheckInput
import com.aimit.trading.RiskCheckResult
import com.aimit.trading.RiskEngine
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class TerminalRepository(
  private val database: AimitDatabase,
  private val smartApiAdapter: SmartApiRestAdapter = SmartApiRestAdapter(),
  private val webSocketAdapter: SmartApiWebSocketAdapter = SmartApiWebSocketAdapter(),
  private val aiOrchestrator: AiOrchestrator = AiOrchestrator(),
  private val riskEngine: RiskEngine = RiskEngine(),
  private val paperOrderExecutor: PaperOrderExecutor = PaperOrderExecutor(database, riskEngine),
) {

  suspend fun ensureInitialized() =
    withContext(Dispatchers.IO) {
      database.appSettingsQueries.insertDefaultSettingsIfEmpty(currentTimeMillis())
    }

  private fun seedFallbackBenchmarkInstruments() {
    database.transaction {
      database.instrumentsQueries.upsertInstrument(
        token = "99926000",
        symbol = "NIFTY",
        name = "NIFTY 50",
        expiry = "",
        strike = -1.0,
        lot_size = 25L,
        instrument_type = "INDEX",
        exch_seg = "NSE",
        tick_size = 0.05,
      )
      database.instrumentsQueries.upsertInstrument(
        token = "99926009",
        symbol = "BANKNIFTY",
        name = "NIFTY BANK",
        expiry = "",
        strike = -1.0,
        lot_size = 15L,
        instrument_type = "INDEX",
        exch_seg = "NSE",
        tick_size = 0.05,
      )
      database.instrumentsQueries.upsertInstrument(
        token = "99926037",
        symbol = "FINNIFTY",
        name = "NIFTY FIN SERVICE",
        expiry = "",
        strike = -1.0,
        lot_size = 25L,
        instrument_type = "INDEX",
        exch_seg = "NSE",
        tick_size = 0.05,
      )
      database.instrumentsQueries.upsertInstrument(
        token = "99919000",
        symbol = "SENSEX",
        name = "BSE SENSEX",
        expiry = "",
        strike = -1.0,
        lot_size = 10L,
        instrument_type = "INDEX",
        exch_seg = "BSE",
        tick_size = 0.05,
      )
      database.instrumentsQueries.upsertInstrument(
        token = "2885",
        symbol = "RELIANCE",
        name = "RELIANCE INDUSTRIES",
        expiry = "",
        strike = -1.0,
        lot_size = 1L,
        instrument_type = "EQ",
        exch_seg = "NSE",
        tick_size = 0.05,
      )
      database.instrumentsQueries.upsertInstrument(
        token = "1333",
        symbol = "HDFCBANK",
        name = "HDFC BANK",
        expiry = "",
        strike = -1.0,
        lot_size = 1L,
        instrument_type = "EQ",
        exch_seg = "NSE",
        tick_size = 0.05,
      )
      database.instrumentsQueries.upsertInstrument(
        token = "11536",
        symbol = "TCS",
        name = "TATA CONSULTANCY SERVICES",
        expiry = "",
        strike = -1.0,
        lot_size = 1L,
        instrument_type = "EQ",
        exch_seg = "NSE",
        tick_size = 0.05,
      )
      database.instrumentsQueries.upsertInstrument(
        token = "1594",
        symbol = "INFY",
        name = "INFOSYS",
        expiry = "",
        strike = -1.0,
        lot_size = 1L,
        instrument_type = "EQ",
        exch_seg = "NSE",
        tick_size = 0.05,
      )
      database.instrumentsQueries.upsertInstrument(
        token = "3045",
        symbol = "SBIN",
        name = "STATE BANK OF INDIA",
        expiry = "",
        strike = -1.0,
        lot_size = 1L,
        instrument_type = "EQ",
        exch_seg = "NSE",
        tick_size = 0.05,
      )
    }
  }

  suspend fun getSettingsSnapshot(): AppSettingsState =
    withContext(Dispatchers.IO) {
      database.appSettingsQueries.getSettings().executeAsOneOrNull()?.toDomain()
        ?: AppSettingsState()
    }

  fun observeSettings(): Flow<AppSettingsState> {
    return database.appSettingsQueries
      .getSettings()
      .asFlow()
      .mapToOneOrNull(Dispatchers.IO)
      .map { row -> row?.toDomain() ?: AppSettingsState() }
  }

  fun observeDatabaseMetrics(token: String, timeframe: String): Flow<DatabaseMetrics> {
    val instrumentsFlow =
      database.instrumentsQueries.countInstruments().asFlow().mapToOne(Dispatchers.IO)
    val candlesFlow =
      database.historicalCandlesQueries
        .countCandlesForToken(token, timeframe)
        .asFlow()
        .mapToOne(Dispatchers.IO)
    val ordersFlow =
      database.virtualOrdersQueries.countOrders().asFlow().mapToOne(Dispatchers.IO)
    val positionsFlow =
      database.virtualPositionsQueries
        .getOpenPositions()
        .asFlow()
        .mapToList(Dispatchers.IO)
        .map { it.size.toLong() }
    val agentResultsFlow =
      database.agentResultsQueries
        .countResultsForToken(token, timeframe)
        .asFlow()
        .mapToOne(Dispatchers.IO)
    val researchSignalsFlow =
      database.researchSignalsQueries
        .countSignalsForToken(token, timeframe)
        .asFlow()
        .mapToOne(Dispatchers.IO)

    return combine(
      instrumentsFlow,
      candlesFlow,
      ordersFlow,
      positionsFlow,
      agentResultsFlow,
      researchSignalsFlow,
    ) { counts: Array<Long> ->
      DatabaseMetrics(
        instrumentsCount = counts[0],
        candlesCount = counts[1],
        ordersCount = counts[2],
        openPositionsCount = counts[3],
        agentResultsCount = counts[4],
        researchSignalsCount = counts[5],
      )
    }
  }

  fun observeHistoricalCandles(
    token: String,
    timeframe: String,
    limit: Long = 200L,
  ): Flow<List<CandlePoint>> {
    return database.historicalCandlesQueries
      .getCandlesForToken(token = token, timeframe = timeframe, value_ = limit)
      .asFlow()
      .mapToList(Dispatchers.IO)
      .map { rows ->
        rows.map { candle ->
          CandlePoint(
            timestampMs = candle.timestamp_ms,
            open = candle.open_,
            high = candle.high,
            low = candle.low,
            close = candle.close,
            volume = candle.volume,
          )
        }
      }
  }

  fun observeAgentResults(token: String, timeframe: String): Flow<List<AgentResultItem>> {
    return database.agentResultsQueries
      .getResultsForToken(token = token, timeframe = timeframe)
      .asFlow()
      .mapToList(Dispatchers.IO)
      .map { rows ->
        rows.map { row ->
          AgentResultItem(
            resultId = row.result_id,
            agentName = row.agent_name,
            token = row.token,
            timeframe = row.timeframe,
            zoneType = SmcZoneType.fromStorage(row.zone_type),
            direction = SmcDirection.fromStorage(row.direction),
            priceLevel = row.price_level,
            zoneHigh = row.zone_high,
            zoneLow = row.zone_low,
            confidence = row.confidence,
            status = ZoneStatus.fromStorage(row.status),
            candleTimestampMs = row.candle_timestamp_ms,
            summary = row.summary,
            createdAt = row.created_at,
          )
        }
      }
  }

  fun observeLatestResearchSignal(token: String, timeframe: String): Flow<ResearchSignal?> {
    return database.researchSignalsQueries
      .getLatestSignalForToken(token = token, timeframe = timeframe)
      .asFlow()
      .mapToOneOrNull(Dispatchers.IO)
      .map { row ->
        row?.let {
          ResearchSignal(
            signalId = it.signal_id,
            token = it.token,
            symbol = it.symbol,
            timeframe = it.timeframe,
            action =
              ResearchSignalAction.entries.firstOrNull { act ->
                act.name.equals(it.action, ignoreCase = true)
              } ?: ResearchSignalAction.WAIT,
            confidencePct = it.confidence_pct.toInt(),
            bullishScore = it.bullish_score,
            bearishScore = it.bearish_score,
            regime = MarketRegime.fromStorage(it.regime),
            entryPrice = it.entry_price,
            stopLoss = it.stop_loss,
            targetPrice = it.target_price,
            activeAgentsCount = it.active_agents_count.toInt(),
            conflictSummary = it.conflict_summary,
            rationale = it.rationale,
            candleTimestampMs = it.candle_timestamp_ms,
            createdAt = it.created_at,
          )
        }
      }
  }

  fun observeVirtualOrders(): Flow<List<VirtualOrderItem>> {
    return database.virtualOrdersQueries
      .getAllOrders()
      .asFlow()
      .mapToList(Dispatchers.IO)
      .map { rows -> rows.map { it.toDomain() } }
  }

  fun observeAllPositions(): Flow<List<VirtualPositionItem>> {
    return database.virtualPositionsQueries
      .getAllPositions()
      .asFlow()
      .mapToList(Dispatchers.IO)
      .map { rows -> rows.map { it.toDomain() } }
  }

  fun computePaperAccountSummary(
    settings: AppSettingsState,
    allPositions: List<VirtualPositionItem>,
    allOrders: List<VirtualOrderItem>,
  ): PaperAccountSummary {
    return riskEngine.computeAccountSummary(
      settings = settings,
      allPositions = allPositions,
      filledOrders = allOrders,
    )
  }

  suspend fun previewPaperRiskCheck(
    side: TradeSide,
    quantity: Long,
    referencePrice: Double,
    stopLoss: Double?,
  ): RiskCheckResult =
    withContext(Dispatchers.IO) {
      val settings = getSettingsSnapshot()
      val allPositions =
        database.virtualPositionsQueries.getAllPositions().executeAsList().map { it.toDomain() }
      val openPositions = allPositions.filter { it.status == PositionStatus.OPEN }
      val allOrders =
        database.virtualOrdersQueries.getAllOrders().executeAsList().map { it.toDomain() }

      riskEngine.evaluate(
        RiskCheckInput(
          settings = settings,
          token = settings.selectedToken,
          side = side,
          quantity = quantity,
          referencePrice = referencePrice,
          stopLoss = stopLoss,
          openPositions = openPositions,
          allPositions = allPositions,
          filledOrders = allOrders,
        )
      )
    }

  suspend fun executePaperOrder(
    side: TradeSide,
    quantity: Long,
    liveWebSocketPrice: Double,
    latestTick: LiveMarketTick? = null,
    stopLoss: Double? = null,
    targetPrice: Double? = null,
    signalSource: String = "MANUAL",
  ): PaperOrderOutcome =
    withContext(Dispatchers.IO) {
      val settings = getSettingsSnapshot()
      val tickSize =
        database.instrumentsQueries
          .getInstrumentByToken(settings.selectedToken)
          .executeAsOneOrNull()
          ?.tick_size ?: 0.05

      paperOrderExecutor.executeMarketOrder(
        settings = settings,
        token = settings.selectedToken,
        symbol = settings.selectedSymbol,
        exchangeSegment = settings.selectedExchange,
        side = side,
        quantity = quantity,
        liveQuotePrice = liveWebSocketPrice,
        latestTick = latestTick,
        tickSize = tickSize,
        stopLoss = stopLoss,
        targetPrice = targetPrice,
        signalSource = signalSource,
      )
    }

  suspend fun closeVirtualPosition(
    positionId: String,
    liveWebSocketPrice: Double,
    latestTick: LiveMarketTick? = null,
  ): PaperOrderOutcome =
    withContext(Dispatchers.IO) {
      val settings = getSettingsSnapshot()
      val position =
        database.virtualPositionsQueries
          .getOpenPositions()
          .executeAsList()
          .map { it.toDomain() }
          .firstOrNull { it.positionId == positionId }
          ?: throw IllegalStateException("Open virtual position $positionId not found.")

      val tickSize =
        database.instrumentsQueries
          .getInstrumentByToken(position.token)
          .executeAsOneOrNull()
          ?.tick_size ?: 0.05

      paperOrderExecutor.closePositionAtLivePrice(
        settings = settings,
        position = position,
        liveQuotePrice = liveWebSocketPrice,
        latestTick = latestTick,
        tickSize = tickSize,
      )
    }

  suspend fun searchInstruments(query: String): List<InstrumentItem> =
    withContext(Dispatchers.IO) {
      val trimmed = query.trim()
      database.instrumentsQueries
        .searchInstruments(trimmed, trimmed)
        .executeAsList()
        .map { row ->
          InstrumentItem(
            token = row.token,
            symbol = row.symbol,
            name = row.name,
            expiry = row.expiry,
            strike = row.strike,
            lotSize = row.lot_size,
            instrumentType = row.instrument_type,
            exchangeSegment = row.exch_seg,
            tickSize = row.tick_size,
          )
        }
    }

  suspend fun updateTradingMode(mode: TradingMode) =
    withContext(Dispatchers.IO) {
      database.appSettingsQueries.updateTradingMode(
        trading_mode = mode.label,
        updated_at = currentTimeMillis(),
      )
    }

  suspend fun updateFeedStatus(status: FeedStatus) =
    withContext(Dispatchers.IO) {
      database.appSettingsQueries.updateFeedStatus(
        feed_status = status.label,
        updated_at = currentTimeMillis(),
      )
    }

  suspend fun saveCredentials(
    apiKey: String,
    clientCode: String,
    pin: String,
    totpSecret: String,
  ) =
    withContext(Dispatchers.IO) {
      database.appSettingsQueries.updateCredentials(
        api_key = apiKey.trim(),
        client_code = clientCode.trim(),
        pin = pin.trim(),
        totp_secret = totpSecret.trim(),
        updated_at = currentTimeMillis(),
      )
    }

  suspend fun updateSelectedInstrument(symbol: String, token: String, exchange: String) =
    withContext(Dispatchers.IO) {
      database.appSettingsQueries.updateSelectedInstrument(
        selected_symbol = symbol,
        selected_token = token,
        selected_exchange = exchange,
        updated_at = currentTimeMillis(),
      )
    }

  suspend fun updateTimeframe(timeframe: String) =
    withContext(Dispatchers.IO) {
      database.appSettingsQueries.updateTimeframe(
        timeframe = timeframe,
        updated_at = currentTimeMillis(),
      )
    }

  fun streamInstrumentTicks(exchange: String, token: String): Flow<WebSocketFeedEvent> = flow {
    val rawSettings =
      withContext(Dispatchers.IO) { database.appSettingsQueries.getSettings().executeAsOneOrNull() }
    if (
      rawSettings == null ||
        rawSettings.api_key.isBlank() ||
        rawSettings.client_code.isBlank() ||
        rawSettings.feed_token.isBlank()
    ) {
      emit(
        WebSocketFeedEvent.Disconnected(
          "Angel One feed token missing. Authenticate first to stream live ticks."
        )
      )
      return@flow
    }
    emitAll(
      webSocketAdapter.streamInstrument(
        apiKey = rawSettings.api_key,
        clientCode = rawSettings.client_code,
        jwtToken = rawSettings.jwt_token,
        feedToken = rawSettings.feed_token,
        exchangeSegment = exchange,
        token = token,
      )
    )
  }

  suspend fun processLiveTick(
    token: String,
    exchange: String,
    timeframe: String,
    tick: LiveMarketTick,
    symbol: String = "",
  ) =
    withContext(Dispatchers.IO) {
      val bucketMs = computeCandleBucketMs(tick.exchangeTimestampMs, timeframe)
      val existing =
        database.historicalCandlesQueries
          .getLatestCandle(token = token, timeframe = timeframe)
          .executeAsOneOrNull()

      val ltp = tick.lastTradedPrice
      val tickVol = tick.lastTradedQty.coerceAtLeast(0L)

      val isNewCandle = existing == null || existing.timestamp_ms < bucketMs
      if (existing != null && existing.timestamp_ms == bucketMs) {
        database.historicalCandlesQueries.upsertCandle(
          token = token,
          exch_seg = exchange,
          timeframe = timeframe,
          timestamp_ms = bucketMs,
          open_ = existing.open_,
          high = max(existing.high, ltp),
          low = min(existing.low, ltp),
          close = ltp,
          volume = existing.volume + tickVol,
        )
      } else if (isNewCandle) {
        database.historicalCandlesQueries.upsertCandle(
          token = token,
          exch_seg = exchange,
          timeframe = timeframe,
          timestamp_ms = bucketMs,
          open_ = ltp,
          high = ltp,
          low = ltp,
          close = ltp,
          volume = tickVol,
        )
      }

      // Update mark-to-market unrealized PnL for any open virtual positions on every real live tick
      updateOpenPositionsOnLiveTick(token = token, ltp = ltp)

      // Automatically trigger the 7-agent AI Orchestrator when a real candle closes (new bucket opens)
      if (isNewCandle) {
        runAiOrchestratorForStoredCandles(
          token = token,
          symbol = symbol,
          timeframe = timeframe,
          latestTick = tick,
        )
      }
    }

  private fun updateOpenPositionsOnLiveTick(token: String, ltp: Double) {
    val openRows = database.virtualPositionsQueries.getOpenPositions().executeAsList()
    if (openRows.isEmpty()) return
    database.transaction {
      openRows
        .filter { it.token == token }
        .forEach { pos ->
          val side = TradeSide.fromStorage(pos.side)
          val newUnrealized =
            PaperOrderExecutor.computeUnrealized(
              side = side,
              avgEntry = pos.average_entry_price,
              ltp = ltp,
              qty = pos.quantity,
            )
          database.virtualPositionsQueries.updatePositionLtpAndPnl(
            last_traded_price = ltp,
            unrealized_pnl = newUnrealized,
            position_id = pos.position_id,
          )
        }
    }
  }

  suspend fun runSmcAgentsForStoredCandles(
    token: String,
    timeframe: String,
  ): List<AgentResultItem> =
    runAiOrchestratorForStoredCandles(token = token, timeframe = timeframe).agentResults

  suspend fun runAiOrchestratorForStoredCandles(
    token: String,
    symbol: String = "",
    timeframe: String,
    latestTick: LiveMarketTick? = null,
  ): OrchestratorOutput =
    withContext(Dispatchers.IO) {
      val candles =
        database.historicalCandlesQueries
          .getCandlesForToken(token = token, timeframe = timeframe, value_ = 250L)
          .executeAsList()
          .map { row ->
            CandlePoint(
              timestampMs = row.timestamp_ms,
              open = row.open_,
              high = row.high,
              low = row.low,
              close = row.close,
              volume = row.volume,
            )
          }

      val resolvedSymbol =
        symbol.ifBlank {
          database.appSettingsQueries.getSettings().executeAsOneOrNull()?.selected_symbol ?: token
        }

      val output =
        aiOrchestrator.evaluate(
          token = token,
          symbol = resolvedSymbol,
          timeframe = timeframe,
          candles = candles,
          latestTick = latestTick,
        )

      if (candles.isEmpty()) return@withContext output

      database.transaction {
        database.agentResultsQueries.clearResultsForToken(token = token, timeframe = timeframe)
        output.agentResults.forEach { item ->
          database.agentResultsQueries.upsertAgentResult(
            result_id = item.resultId,
            agent_name = item.agentName,
            token = item.token,
            timeframe = item.timeframe,
            zone_type = item.zoneType.name,
            direction = item.direction.name,
            price_level = item.priceLevel,
            zone_high = item.zoneHigh,
            zone_low = item.zoneLow,
            confidence = item.confidence,
            status = item.status.name,
            candle_timestamp_ms = item.candleTimestampMs,
            summary = item.summary,
            created_at = item.createdAt,
          )
        }

        val sig = output.researchSignal
        database.researchSignalsQueries.insertResearchSignal(
          signal_id = sig.signalId,
          token = sig.token,
          symbol = sig.symbol,
          timeframe = sig.timeframe,
          action = sig.action.name,
          confidence_pct = sig.confidencePct.toLong(),
          bullish_score = sig.bullishScore,
          bearish_score = sig.bearishScore,
          regime = sig.regime.name,
          entry_price = sig.entryPrice,
          stop_loss = sig.stopLoss,
          target_price = sig.targetPrice,
          active_agents_count = sig.activeAgentsCount.toLong(),
          conflict_summary = sig.conflictSummary,
          rationale = sig.rationale,
          candle_timestamp_ms = sig.candleTimestampMs,
          created_at = sig.createdAt,
        )
      }
      output
    }

  suspend fun syncWithAngelOne(
    manualTotpOverride: String = "",
    forceRefreshInstruments: Boolean = false,
    onProgress: (String) -> Unit = {},
  ): Result<SyncSummary> =
    withContext(Dispatchers.IO) {
      try {
        val rawSettings =
          database.appSettingsQueries.getSettings().executeAsOneOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Settings row missing."))

        if (
          rawSettings.api_key.isBlank() ||
            rawSettings.client_code.isBlank() ||
            rawSettings.pin.isBlank() ||
            (rawSettings.totp_secret.isBlank() && manualTotpOverride.isBlank())
        ) {
          return@withContext Result.failure(
            IllegalStateException(
              "Angel One credentials missing in app_settings. Enter API Key, Client Code, PIN, and TOTP."
            )
          )
        }

        onProgress("Authenticating with Angel One SmartAPI...")
        val totpCode =
          TotpGenerator.resolveTotpCode(
            secretOrCode = rawSettings.totp_secret,
            manualTotpOverride = manualTotpOverride,
          )
        val session =
          smartApiAdapter
            .login(
              apiKey = rawSettings.api_key,
              clientCode = rawSettings.client_code,
              pin = rawSettings.pin,
              totp = totpCode,
            )
            .getOrElse { error ->
              database.appSettingsQueries.updateSyncStatus(
                last_sync_status = "Auth failed: ${error.message ?: "Unknown error"}",
                last_sync_at = currentTimeMillis(),
                updated_at = currentTimeMillis(),
              )
              return@withContext Result.failure(error)
            }

        database.appSettingsQueries.updateSessionTokens(
          jwt_token = session.jwtToken,
          refresh_token = session.refreshToken,
          feed_token = session.feedToken,
          updated_at = currentTimeMillis(),
        )

        var totalInstruments = database.instrumentsQueries.countInstruments().executeAsOne()
        if (totalInstruments == 0L || forceRefreshInstruments) {
          onProgress("Downloading OpenAPIScripMaster.json...")
          val instrumentResult = smartApiAdapter.fetchInstrumentMaster()
          val instrumentList = instrumentResult.getOrNull()
          if (instrumentList != null && instrumentList.isNotEmpty()) {
            onProgress("Indexing ${instrumentList.size} instruments in SQLite...")
            database.transaction {
              if (forceRefreshInstruments) {
                database.instrumentsQueries.clearInstruments()
              }
              instrumentList.forEach { dto ->
                if (dto.token.isNotBlank() && dto.symbol.isNotBlank() && dto.exch_seg.isNotBlank()) {
                  database.instrumentsQueries.upsertInstrument(
                    token = dto.token,
                    symbol = dto.symbol,
                    name = dto.name,
                    expiry = dto.expiry,
                    strike = dto.strike.toDoubleOrNull() ?: -1.0,
                    lot_size = dto.lotsize.toLongOrNull() ?: 1L,
                    instrument_type = dto.instrumenttype,
                    exch_seg = dto.exch_seg,
                    tick_size = dto.tick_size.toDoubleOrNull() ?: 0.05,
                  )
                }
              }
            }
            totalInstruments = database.instrumentsQueries.countInstruments().executeAsOne()
          } else if (totalInstruments == 0L) {
            seedFallbackBenchmarkInstruments()
            totalInstruments = database.instrumentsQueries.countInstruments().executeAsOne()
          }
        }

        val candleCount =
          fetchAndPersistHistoricalCandlesInternal(
            apiKey = rawSettings.api_key,
            jwtToken = session.jwtToken,
            exchange = rawSettings.selected_exchange,
            token = rawSettings.selected_token,
            symbol = rawSettings.selected_symbol,
            timeframe = rawSettings.timeframe,
            onProgress = onProgress,
          )
            .getOrElse { error ->
              database.appSettingsQueries.updateSyncStatus(
                last_sync_status = "Candle sync failed: ${error.message}",
                last_sync_at = currentTimeMillis(),
                updated_at = currentTimeMillis(),
              )
              return@withContext Result.failure(error)
            }

        val now = currentTimeMillis()
        val syncLabel =
          "REST Synced ${IstDateTimeUtil.formatIstTimeShort(now)} IST ($candleCount candles)"
        database.appSettingsQueries.updateSyncStatus(
          last_sync_status = syncLabel,
          last_sync_at = now,
          updated_at = now,
        )

        Result.success(
          SyncSummary(
            instrumentsSaved = totalInstruments,
            candlesSaved = candleCount,
          )
        )
      } catch (t: Throwable) {
        Result.failure(t)
      }
    }

  suspend fun fetchHistoricalCandlesForSelectedInstrument(
    onProgress: (String) -> Unit = {}
  ): Result<Int> =
    withContext(Dispatchers.IO) {
      val rawSettings =
        database.appSettingsQueries.getSettings().executeAsOneOrNull()
          ?: return@withContext Result.failure(IllegalStateException("Settings row missing."))

      if (rawSettings.jwt_token.isBlank()) {
        return@withContext syncWithAngelOne(onProgress = onProgress).map { it.candlesSaved }
      }

      val result =
        fetchAndPersistHistoricalCandlesInternal(
          apiKey = rawSettings.api_key,
          jwtToken = rawSettings.jwt_token,
          exchange = rawSettings.selected_exchange,
          token = rawSettings.selected_token,
          symbol = rawSettings.selected_symbol,
          timeframe = rawSettings.timeframe,
          onProgress = onProgress,
        )
      if (result.isSuccess) {
        val now = currentTimeMillis()
        val count = result.getOrDefault(0)
        database.appSettingsQueries.updateSyncStatus(
          last_sync_status =
            "REST Synced ${IstDateTimeUtil.formatIstTimeShort(now)} IST ($count candles)",
          last_sync_at = now,
          updated_at = now,
        )
      }
      result
    }

  private suspend fun fetchAndPersistHistoricalCandlesInternal(
    apiKey: String,
    jwtToken: String,
    exchange: String,
    token: String,
    symbol: String,
    timeframe: String,
    onProgress: (String) -> Unit,
  ): Result<Int> {
    onProgress("Fetching $timeframe candles for $symbol ($exchange:$token)...")
    val (fromDate, toDate) = IstDateTimeUtil.defaultHistoricalWindow(daysBack = 5)
    val interval = SmartApiRestAdapter.mapTimeframeToSmartApiInterval(timeframe)

    val candles =
      smartApiAdapter
        .fetchHistoricalCandles(
          apiKey = apiKey,
          jwtToken = jwtToken,
          exchange = exchange,
          symbolToken = token,
          interval = interval,
          fromDate = fromDate,
          toDate = toDate,
        )
        .getOrElse {
          return Result.failure(it)
        }

    onProgress("Saving ${candles.size} candles & running 7-agent AI Orchestrator...")
    database.transaction {
      candles.forEach { candle ->
        database.historicalCandlesQueries.upsertCandle(
          token = token,
          exch_seg = exchange,
          timeframe = timeframe,
          timestamp_ms = candle.timestampMs,
          open_ = candle.open,
          high = candle.high,
          low = candle.low,
          close = candle.close,
          volume = candle.volume,
        )
      }
    }
    runAiOrchestratorForStoredCandles(token = token, symbol = symbol, timeframe = timeframe)
    return Result.success(candles.size)
  }

  private fun computeCandleBucketMs(timestampMs: Long, timeframe: String): Long {
    val intervalMs =
      when (timeframe.lowercase()) {
        "1m" -> 60_000L
        "3m" -> 180_000L
        "5m" -> 300_000L
        "10m" -> 600_000L
        "15m" -> 900_000L
        "30m" -> 1_800_000L
        "1h" -> 3_600_000L
        "1d" -> 86_400_000L
        else -> 300_000L
      }
    return (timestampMs / intervalMs) * intervalMs
  }

  private fun App_settings.toDomain(): AppSettingsState {
    return AppSettingsState(
      tradingMode = TradingMode.fromStorage(trading_mode),
      feedStatus = FeedStatus.fromStorage(feed_status),
      selectedSymbol = selected_symbol,
      selectedToken = selected_token,
      selectedExchange = selected_exchange,
      timeframe = timeframe,
      virtualCapital = virtual_capital,
      dailyLossLimit = daily_loss_limit,
      maxDrawdownPct = max_drawdown_pct,
      apiKey = api_key,
      clientCode = client_code,
      pin = pin,
      totpSecret = totp_secret,
      hasJwtSession = jwt_token.isNotBlank(),
      lastSyncStatus = last_sync_status,
      lastSyncAt = last_sync_at,
      updatedAt = updated_at,
    )
  }
}
