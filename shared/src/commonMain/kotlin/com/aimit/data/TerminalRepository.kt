package com.aimit.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOne
import app.cash.sqldelight.coroutines.mapToOneOrNull
import com.aimit.db.AimitDatabase
import com.aimit.db.App_settings
import com.aimit.db.currentTimeMillis
import com.aimit.domain.model.AlertConditionType
import com.aimit.domain.model.AppSettingsState
import com.aimit.domain.model.CandlePoint
import com.aimit.domain.model.DatabaseMetrics
import com.aimit.domain.model.FeedStatus
import com.aimit.domain.model.InstrumentItem
import com.aimit.domain.model.InstrumentPickerCategory
import com.aimit.domain.model.InstrumentQuoteRecord
import com.aimit.domain.model.MarqueeIndexQuote
import com.aimit.domain.model.PaperAccountSummary
import com.aimit.domain.model.PositionStatus
import com.aimit.domain.model.PriceAlertItem
import com.aimit.domain.model.ResearchSignalAction
import com.aimit.domain.model.ScreenerFilter
import com.aimit.domain.model.ScreenerTradeSetup
import com.aimit.domain.model.SyncSummary
import com.aimit.domain.model.TradeSide
import com.aimit.domain.model.TradingMode
import com.aimit.domain.model.UniverseCoverageCounts
import com.aimit.domain.model.VirtualOrderItem
import com.aimit.domain.model.VirtualPositionItem
import com.aimit.domain.model.WatchlistCategory
import com.aimit.domain.model.WatchlistItem
import com.aimit.network.IstDateTimeUtil
import com.aimit.network.LiveMarketTick
import com.aimit.network.SmartApiRestAdapter
import com.aimit.network.SmartApiWebSocketAdapter
import com.aimit.network.TotpGenerator
import com.aimit.network.WebSocketFeedEvent
import com.aimit.smc.AgentResultItem
import com.aimit.smc.AiOrchestrator
import com.aimit.smc.MarketRegime
import com.aimit.smc.OptionChainState
import com.aimit.smc.OptionsDerivativesAnalyzer
import com.aimit.smc.OrchestratorOutput
import com.aimit.smc.ResearchSignal
import com.aimit.smc.ScreenerCandidateInput
import com.aimit.smc.ScreenerEngine
import com.aimit.smc.SmcDirection
import com.aimit.smc.SmcZoneType
import com.aimit.smc.TechnicalIndicatorEngine
import com.aimit.smc.TickCvdEngine
import com.aimit.smc.TrapType
import com.aimit.smc.ZoneStatus
import com.aimit.trading.PaperOrderExecutor
import com.aimit.trading.PaperOrderExecutor.Companion.toDomain
import com.aimit.trading.PaperOrderOutcome
import com.aimit.trading.RiskCheckInput
import com.aimit.trading.RiskCheckResult
import com.aimit.trading.RiskEngine
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class TerminalRepository(
  private val database: AimitDatabase,
  private val smartApiAdapter: SmartApiRestAdapter = SmartApiRestAdapter(),
  private val webSocketAdapter: SmartApiWebSocketAdapter = SmartApiWebSocketAdapter(),
  private val aiOrchestrator: AiOrchestrator = AiOrchestrator(),
  private val riskEngine: RiskEngine = RiskEngine(),
  private val paperOrderExecutor: PaperOrderExecutor = PaperOrderExecutor(database, riskEngine),
  private val backgroundMonitorBridge: BackgroundMonitorBridge = NoOpBackgroundMonitorBridge,
) {
  val brokerageGateway: SmartApiBrokerageGateway = SmartApiBrokerageGateway(database, smartApiAdapter)
  val rateLimiterState = smartApiAdapter.rateLimiterState

  private val _richSignalsByKey = MutableStateFlow<Map<String, ResearchSignal>>(emptyMap())
  val richSignalsByKey: StateFlow<Map<String, ResearchSignal>> = _richSignalsByKey.asStateFlow()

  private val _triggeredAlerts = MutableSharedFlow<PriceAlertItem>(extraBufferCapacity = 16)
  val triggeredAlerts: SharedFlow<PriceAlertItem> = _triggeredAlerts.asSharedFlow()

  private val latestOpenInterestByToken = HashMap<String, Long>()
  private val tickCvdMutex = Mutex()
  val tickCvdEngine = TickCvdEngine()

  fun lastDetectedPublicIp(): String? = smartApiAdapter.lastDetectedPublicIp

  suspend fun ensureInitialized() =
    withContext(Dispatchers.IO) {
      database.appSettingsQueries.insertDefaultSettingsIfEmpty(currentTimeMillis())
      database.watchlistQueries.deleteCorruptedCommodityOptions()
      database.watchlistQueries.deletePlaceholderWatchlistItems()
      database.instrumentsQueries.deletePlaceholderInstruments()

      val existingQuotes =
        database.instrumentQuotesQueries.getAllInstrumentQuotes().executeAsList().associateBy { it.token }
      val now = currentTimeMillis()
      database.transaction {
        MarketUniverseCatalog.ALL_SEED_INSTRUMENTS.forEach { spec ->
          val q = existingQuotes[spec.token]
          database.watchlistQueries.insertWatchlistItemIgnore(
            token = spec.token,
            symbol = spec.symbol,
            name = spec.name,
            exch_seg = spec.exchangeSegment,
            category = spec.category.name,
            is_pinned = if (spec.isPinned) 1L else 0L,
            lot_size = spec.lotSize,
            tick_size = spec.tickSize,
            last_price = q?.ltp ?: 0.0,
            change_pct = q?.change_pct ?: 0.0,
            open_interest = q?.open_interest ?: 0L,
            updated_at = q?.updated_at ?: now,
          )
        }
      }
    }

  private fun reconcileWatchlistTokensFromMaster() {
    database.watchlistQueries.deleteCorruptedCommodityOptions()
    database.watchlistQueries.deletePlaceholderWatchlistItems()
    database.instrumentsQueries.deletePlaceholderInstruments()

    val existingQuotes =
      database.instrumentQuotesQueries.getAllInstrumentQuotes().executeAsList().associateBy { it.token }
    val pinnedBenchmarks =
      setOf(
        "RELIANCE", "TCS", "HDFCBANK", "INFY", "ICICIBANK", "SBIN", "BHARTIARTL", "ITC",
        "LT", "AXISBANK", "KOTAKBANK", "BAJFINANCE", "TATAMOTORS", "MARUTI", "SUNPHARMA",
        "TITAN", "ADANIENT", "HCLTECH",
      )
    val now = currentTimeMillis()

    fun upsertWithPreservedQuote(
      token: String,
      symbol: String,
      name: String,
      exchSeg: String,
      category: WatchlistCategory,
      isPinned: Boolean,
      lotSize: Long,
      tickSize: Double,
    ) {
      val q = existingQuotes[token]
      database.watchlistQueries.upsertWatchlistItem(
        token = token,
        symbol = symbol,
        name = name,
        exch_seg = exchSeg,
        category = category.name,
        is_pinned = if (isPinned) 1L else 0L,
        lot_size = lotSize.coerceAtLeast(1L),
        tick_size = tickSize.takeIf { it > 0.0 } ?: 0.05,
        last_price = q?.ltp ?: 0.0,
        change_pct = q?.change_pct ?: 0.0,
        open_interest = q?.open_interest ?: 0L,
        updated_at = q?.updated_at ?: now,
      )
    }

    val equities = database.instrumentsQueries.getEquitiesFromMaster().executeAsList()
    val nifty500Equities =
      equities
        .filter { row -> !isPlaceholderToken(row.token) && MarketUniverseCatalog.isNifty500Symbol(row.symbol) }
        .sortedBy { if (it.exch_seg.equals("NSE", ignoreCase = true) && it.symbol.endsWith("-EQ", ignoreCase = true)) 0 else 1 }
        .distinctBy { it.symbol.removeSuffix("-EQ").uppercase() }

    val futures = database.instrumentsQueries.getFuturesFromMaster().executeAsList()
    val activeFoFutures =
      futures
        .filter { row ->
          !isPlaceholderToken(row.token) &&
            (row.exch_seg.equals("NFO", ignoreCase = true) || row.exch_seg.equals("BFO", ignoreCase = true)) &&
            (row.instrument_type.equals("FUTIDX", ignoreCase = true) || row.instrument_type.equals("FUTSTK", ignoreCase = true))
        }
        .groupBy { "${it.exch_seg.uppercase()}_${it.name.ifBlank { it.symbol }.uppercase()}" }
        .mapNotNull { (_, group) ->
          group.minByOrNull { OptionsDerivativesAnalyzer.parseExpirySortKey(it.expiry) }
        }

    val activeMcxFutures =
      futures
        .filter { row ->
          !isPlaceholderToken(row.token) &&
            row.exch_seg.equals("MCX", ignoreCase = true) &&
            row.instrument_type.equals("FUTCOM", ignoreCase = true) &&
            !row.symbol.endsWith("CE", ignoreCase = true) &&
            !row.symbol.endsWith("PE", ignoreCase = true) &&
            MarketUniverseCatalog.COMMODITY_ROOTS.contains(row.name.trim().uppercase())
        }
        .groupBy { it.name.trim().uppercase() }
        .mapNotNull { (_, group) ->
          group.minByOrNull { OptionsDerivativesAnalyzer.parseExpirySortKey(it.expiry) }
        }

    val indexOptionContracts =
      buildList {
        listOf("NIFTY" to "NFO", "BANKNIFTY" to "NFO", "SENSEX" to "BFO").forEach { (root, exch) ->
          val allForRoot =
            database.instrumentsQueries.getOptionChainContracts(root, exch).executeAsList()
              .filter { !isPlaceholderToken(it.token) }
          if (allForRoot.isNotEmpty()) {
            val nearestExpiry =
              allForRoot
                .map { it.expiry }
                .distinct()
                .minByOrNull { OptionsDerivativesAnalyzer.parseExpirySortKey(it) }
                ?: ""
            val expiryRows = allForRoot.filter { it.expiry.equals(nearestExpiry, ignoreCase = true) }
            val spotHint =
              existingQuotes[MarketUniverseCatalog.INDICES.firstOrNull { it.symbol == root }?.token ?: ""]?.ltp
                ?.takeIf { it > 0.0 }
                ?: run {
                  val sortedStrikes = expiryRows.map { OptionsDerivativesAnalyzer.normalizeStrike(it.strike, it.symbol) }.filter { it > 0.0 }.sorted()
                  if (sortedStrikes.isNotEmpty()) sortedStrikes[sortedStrikes.size / 2] else 0.0
                }
            val selected =
              expiryRows
                .sortedBy {
                  val sNorm = OptionsDerivativesAnalyzer.normalizeStrike(it.strike, it.symbol)
                  if (spotHint > 0.0) kotlin.math.abs(sNorm - spotHint) else sNorm
                }
                .take(40)
            addAll(selected)
          }
        }
      }

    val stockOptionSamples =
      database.instrumentsQueries.getDerivativesFromMaster().executeAsList()
        .filter { !isPlaceholderToken(it.token) && it.instrument_type.equals("OPTSTK", ignoreCase = true) }
        .groupBy { it.name.trim().uppercase() }
        .values
        .mapNotNull { group ->
          val nearExp = group.map { it.expiry }.distinct().minByOrNull { OptionsDerivativesAnalyzer.parseExpirySortKey(it) }
          group.filter { it.expiry.equals(nearExp, ignoreCase = true) }.take(2)
        }
        .flatten()
        .take(120)

    database.transaction {
      // 1. Real Benchmarks / Indices
      MarketUniverseCatalog.INDICES.forEach { spec ->
        upsertWithPreservedQuote(
          token = spec.token,
          symbol = spec.symbol,
          name = spec.name,
          exchSeg = spec.exchangeSegment,
          category = WatchlistCategory.INDEX,
          isPinned = true,
          lotSize = spec.lotSize,
          tickSize = spec.tickSize,
        )
      }

      // 2. All Real NIFTY 500 Stocks downloaded from SmartAPI Master
      nifty500Equities.forEach { eq ->
        val cleanSym = eq.symbol.removeSuffix("-EQ").uppercase()
        upsertWithPreservedQuote(
          token = eq.token,
          symbol = cleanSym,
          name = eq.name.ifBlank { cleanSym },
          exchSeg = eq.exch_seg,
          category = WatchlistCategory.NSE500,
          isPinned = cleanSym in pinnedBenchmarks,
          lotSize = eq.lot_size,
          tickSize = eq.tick_size,
        )
      }

      // 3. Nearest-Expiry Futures for ALL F&O Stocks & Indices
      activeFoFutures.forEach { fut ->
        val isIdx = fut.instrument_type.equals("FUTIDX", ignoreCase = true)
        upsertWithPreservedQuote(
          token = fut.token,
          symbol = fut.symbol,
          name = "${fut.name} ${fut.expiry}".trim(),
          exchSeg = fut.exch_seg,
          category = WatchlistCategory.FUTURES,
          isPinned = isIdx,
          lotSize = fut.lot_size,
          tickSize = fut.tick_size,
        )
      }

      // 4. MCX Commodity Active Futures
      activeMcxFutures.forEach { cmd ->
        val root = cmd.name.trim().uppercase()
        upsertWithPreservedQuote(
          token = cmd.token,
          symbol = cmd.symbol,
          name = "$root ${cmd.expiry}".trim(),
          exchSeg = cmd.exch_seg,
          category = WatchlistCategory.COMMODITY,
          isPinned = root in setOf("GOLD", "SILVER", "CRUDEOIL", "NATURALGAS"),
          lotSize = cmd.lot_size,
          tickSize = cmd.tick_size,
        )
      }

      // 5. Nearest-Expiry Option Chain contracts for NIFTY, BANKNIFTY, SENSEX + top F&O stock options
      (indexOptionContracts + stockOptionSamples).forEach { opt ->
        val normStrike = OptionsDerivativesAnalyzer.normalizeStrike(opt.strike, opt.symbol)
        upsertWithPreservedQuote(
          token = opt.token,
          symbol = opt.symbol,
          name = "${opt.name} ${if (normStrike > 0.0) normStrike.toLong().toString() else ""} ${opt.instrument_type}".trim(),
          exchSeg = opt.exch_seg,
          category = WatchlistCategory.OPTIONS,
          isPinned = opt.instrument_type.equals("OPTIDX", ignoreCase = true),
          lotSize = opt.lot_size,
          tickSize = opt.tick_size,
        )
      }
    }
  }

  suspend fun resolveWatchlistItemToken(item: WatchlistItem): WatchlistItem =
    withContext(Dispatchers.IO) {
      if (!isPlaceholderToken(item.token)) return@withContext item

      val baseSymbol = item.symbol.removeSuffix(" FUT").trim()
      val localMatch =
        database.instrumentsQueries
          .searchInstruments(baseSymbol, baseSymbol)
          .executeAsList()
          .firstOrNull { row ->
            !isPlaceholderToken(row.token) &&
              row.exch_seg.equals(item.exchangeSegment, ignoreCase = true) &&
              when (item.category) {
                WatchlistCategory.COMMODITY ->
                  row.instrument_type.equals("FUTCOM", ignoreCase = true) &&
                    !row.symbol.endsWith("CE", ignoreCase = true) &&
                    !row.symbol.endsWith("PE", ignoreCase = true) &&
                    (row.name.equals(baseSymbol, ignoreCase = true) || row.symbol.startsWith(baseSymbol, ignoreCase = true))
                WatchlistCategory.FUTURES,
                WatchlistCategory.DERIVATIVE_FO ->
                  (row.instrument_type.equals("FUTIDX", ignoreCase = true) ||
                    row.instrument_type.equals("FUTSTK", ignoreCase = true)) &&
                    row.symbol.startsWith(baseSymbol, ignoreCase = true)
                WatchlistCategory.OPTIONS ->
                  row.instrument_type.startsWith("OPT", ignoreCase = true) &&
                    (row.name.equals(baseSymbol, ignoreCase = true) || row.symbol.startsWith(baseSymbol, ignoreCase = true))
                else ->
                  (row.symbol.equals("$baseSymbol-EQ", ignoreCase = true) ||
                    row.symbol.startsWith(baseSymbol, ignoreCase = true) ||
                    row.name.equals(baseSymbol, ignoreCase = true))
              }
          }

      if (localMatch != null) {
        database.watchlistQueries.deleteWatchlistByToken(item.token)
        return@withContext updateResolvedWatchlistToken(
          item = item,
          realToken = localMatch.token,
          resolvedSymbol = localMatch.symbol.removeSuffix("-EQ"),
          lotSize = localMatch.lot_size,
          tickSize = localMatch.tick_size,
        )
      }

      // 2. Fallback to SmartAPI searchScrip if JWT session is active
      val settings = database.appSettingsQueries.getSettings().executeAsOneOrNull()
      if (settings != null && settings.jwt_token.isNotBlank() && settings.api_key.isNotBlank()) {
        val searchRes =
          smartApiAdapter.searchScrip(
            apiKey = settings.api_key,
            jwtToken = settings.jwt_token,
            exchange = item.exchangeSegment,
            query = baseSymbol,
            refreshToken = settings.refresh_token,
          )
        val scrip =
          searchRes.getOrNull()?.firstOrNull { dto ->
            dto.symboltoken.isNotBlank() &&
              when (item.category) {
                WatchlistCategory.COMMODITY ->
                  dto.tradingsymbol.contains("FUT", ignoreCase = true) &&
                    !dto.tradingsymbol.endsWith("CE", ignoreCase = true) &&
                    !dto.tradingsymbol.endsWith("PE", ignoreCase = true)
                WatchlistCategory.DERIVATIVE_FO ->
                  dto.tradingsymbol.contains("FUT", ignoreCase = true)
                else ->
                  dto.tradingsymbol.equals("$baseSymbol-EQ", ignoreCase = true) ||
                    dto.tradingsymbol.startsWith(baseSymbol, ignoreCase = true)
              }
          }
        if (scrip != null) {
          database.watchlistQueries.deleteWatchlistByToken(item.token)
          return@withContext updateResolvedWatchlistToken(
            item = item,
            realToken = scrip.symboltoken,
            resolvedSymbol = scrip.tradingsymbol.removeSuffix("-EQ").ifBlank { item.symbol },
            lotSize = item.lotSize,
            tickSize = item.tickSize,
          )
        }
      }

      item
    }

  private fun updateResolvedWatchlistToken(
    item: WatchlistItem,
    realToken: String,
    resolvedSymbol: String,
    lotSize: Long,
    tickSize: Double,
  ): WatchlistItem {
    val now = currentTimeMillis()
    database.transaction {
      database.instrumentsQueries.upsertInstrument(
        token = realToken,
        symbol = resolvedSymbol,
        name = item.name,
        expiry = "",
        strike = -1.0,
        lot_size = lotSize,
        instrument_type = if (item.category == WatchlistCategory.COMMODITY) "FUTCOM" else "EQ",
        exch_seg = item.exchangeSegment,
        tick_size = tickSize,
      )
      database.watchlistQueries.upsertWatchlistItem(
        token = realToken,
        symbol = resolvedSymbol,
        name = item.name,
        exch_seg = item.exchangeSegment,
        category = item.category.name,
        is_pinned = if (item.isPinned) 1L else 0L,
        lot_size = lotSize,
        tick_size = tickSize,
        last_price = item.lastPrice,
        change_pct = item.changePct,
        open_interest = item.openInterest,
        updated_at = now,
      )
    }
    return item.copy(token = realToken, symbol = resolvedSymbol, lotSize = lotSize, tickSize = tickSize)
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

  fun observeWatchlist(): Flow<List<WatchlistItem>> {
    return database.watchlistQueries
      .getAllWatchlistItems()
      .asFlow()
      .mapToList(Dispatchers.IO)
      .map { rows ->
        rows.map { row ->
          WatchlistItem(
            token = row.token,
            symbol = row.symbol,
            name = row.name,
            exchangeSegment = row.exch_seg,
            category = WatchlistCategory.fromStorage(row.category),
            isPinned = row.is_pinned == 1L,
            lotSize = row.lot_size,
            tickSize = row.tick_size,
            lastPrice = row.last_price,
            changePct = row.change_pct,
            openInterest = row.open_interest,
            updatedAt = row.updated_at,
          )
        }
      }
  }

  suspend fun toggleWatchlistPin(token: String, isPinned: Boolean) =
    withContext(Dispatchers.IO) {
      database.watchlistQueries.setWatchlistPinned(
        is_pinned = if (isPinned) 1L else 0L,
        updated_at = currentTimeMillis(),
        token = token,
      )
    }

  fun observeAlerts(): Flow<List<PriceAlertItem>> {
    return database.priceAlertsQueries
      .getAllAlerts()
      .asFlow()
      .mapToList(Dispatchers.IO)
      .map { rows ->
        rows.map { row ->
          PriceAlertItem(
            alertId = row.alert_id,
            token = row.token,
            symbol = row.symbol,
            exchangeSegment = row.exch_seg,
            conditionType = AlertConditionType.fromStorage(row.condition_type),
            targetPrice = row.target_price,
            isActive = row.is_active == 1L,
            isTriggered = row.is_triggered == 1L,
            triggeredMessage = row.triggered_message,
            createdAt = row.created_at,
            triggeredAt = row.triggered_at,
          )
        }
      }
  }

  suspend fun createAlert(
    token: String,
    symbol: String,
    exchangeSegment: String,
    conditionType: AlertConditionType,
    targetPrice: Double,
  ) =
    withContext(Dispatchers.IO) {
      val now = currentTimeMillis()
      val alertId = "ALT_${token}_${conditionType.name}_$now"
      database.priceAlertsQueries.upsertAlert(
        alert_id = alertId,
        token = token,
        symbol = symbol,
        exch_seg = exchangeSegment,
        condition_type = conditionType.name,
        target_price = targetPrice,
        is_active = 1L,
        is_triggered = 0L,
        triggered_message = "",
        created_at = now,
        triggered_at = null,
      )
    }

  suspend fun toggleAlert(alertId: String, active: Boolean) =
    withContext(Dispatchers.IO) {
      database.priceAlertsQueries.toggleAlertActive(
        is_active = if (active) 1L else 0L,
        alert_id = alertId,
      )
    }

  suspend fun deleteAlert(alertId: String) =
    withContext(Dispatchers.IO) {
      database.priceAlertsQueries.deleteAlert(alertId)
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
    val totalAllCandlesFlow =
      database.historicalCandlesQueries.countAllCandles().asFlow().mapToOne(Dispatchers.IO)
    val settingsFlow =
      database.appSettingsQueries
        .getSettings()
        .asFlow()
        .mapToOneOrNull(Dispatchers.IO)

    val countsFlow =
      combine(
        instrumentsFlow,
        candlesFlow,
        ordersFlow,
        positionsFlow,
        agentResultsFlow,
        researchSignalsFlow,
        totalAllCandlesFlow,
      ) { counts: Array<Long> ->
        counts
      }

    return combine(countsFlow, settingsFlow) { counts, settingsRow ->
      val symbolLabel = settingsRow?.selected_symbol?.takeIf { it.isNotBlank() } ?: token
      DatabaseMetrics(
        instrumentsCount = counts[0],
        candlesCount = counts[1],
        ordersCount = counts[2],
        openPositionsCount = counts[3],
        agentResultsCount = counts[4],
        researchSignalsCount = counts[5],
        totalAllCandlesCount = counts[6],
        selectedSymbolLabel = "$symbolLabel ($timeframe)",
      )
    }
  }

  fun getAvailableDerivatives(): List<InstrumentItem> {
    return try {
      database.instrumentsQueries.getDerivativesFromMaster().executeAsList().map { row ->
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
    } catch (_: Exception) {
      emptyList()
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
    val dbFlow =
      database.researchSignalsQueries
        .getLatestSignalForToken(token = token, timeframe = timeframe)
        .asFlow()
        .mapToOneOrNull(Dispatchers.IO)

    return combine(dbFlow, richSignalsByKey) { row, richMap ->
      val rich = richMap["${token}_${timeframe}"]
      when {
        rich != null && (row == null || rich.candleTimestampMs >= row.candle_timestamp_ms) -> rich
        row != null ->
          ResearchSignal(
            signalId = row.signal_id,
            token = row.token,
            symbol = row.symbol,
            timeframe = row.timeframe,
            action =
              ResearchSignalAction.entries.firstOrNull { act ->
                act.name.equals(row.action, ignoreCase = true)
              } ?: ResearchSignalAction.WAIT,
            confidencePct = row.confidence_pct.toInt(),
            bullishScore = row.bullish_score,
            bearishScore = row.bearish_score,
            regime = MarketRegime.fromStorage(row.regime),
            entryPrice = row.entry_price,
            stopLoss = row.stop_loss,
            targetPrice = row.target_price,
            activeAgentsCount = row.active_agents_count.toInt(),
            conflictSummary = row.conflict_summary,
            rationale = row.rationale,
            candleTimestampMs = row.candle_timestamp_ms,
            createdAt = row.created_at,
          )
        else -> null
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

  suspend fun searchInstruments(
    query: String,
    category: InstrumentPickerCategory = InstrumentPickerCategory.ALL,
  ): List<InstrumentItem> =
    withContext(Dispatchers.IO) {
      val trimmed = query.trim()

      fun com.aimit.db.Instruments.toItem(): InstrumentItem =
        InstrumentItem(
          token = token,
          symbol = symbol,
          name = name,
          expiry = expiry,
          strike = strike,
          lotSize = lot_size,
          instrumentType = instrument_type,
          exchangeSegment = exch_seg,
          tickSize = tick_size,
        )

      fun matchesQuery(item: InstrumentItem): Boolean {
        if (trimmed.isBlank()) return true
        return item.symbol.contains(trimmed, ignoreCase = true) ||
          item.name.contains(trimmed, ignoreCase = true) ||
          item.token.equals(trimmed, ignoreCase = true)
      }

      when (category) {
        InstrumentPickerCategory.STOCKS_500 -> {
          database.instrumentsQueries.getEquitiesFromMaster().executeAsList()
            .filter { !isPlaceholderToken(it.token) && MarketUniverseCatalog.isNifty500Symbol(it.symbol) }
            .sortedBy { if (it.exch_seg.equals("NSE", ignoreCase = true) && it.symbol.endsWith("-EQ", ignoreCase = true)) 0 else 1 }
            .distinctBy { it.symbol.removeSuffix("-EQ").uppercase() }
            .map { it.toItem() }
            .filter { matchesQuery(it) }
        }
        InstrumentPickerCategory.INDICES -> {
          val fromDb =
            database.instrumentsQueries.getIndicesFromMaster().executeAsList()
              .filter { !isPlaceholderToken(it.token) }
              .map { it.toItem() }
          val seeds =
            MarketUniverseCatalog.INDICES.map {
              InstrumentItem(
                token = it.token,
                symbol = it.symbol,
                name = it.name,
                expiry = "",
                strike = -1.0,
                lotSize = it.lotSize,
                instrumentType = "INDEX",
                exchangeSegment = it.exchangeSegment,
                tickSize = it.tickSize,
              )
            }
          (seeds + fromDb)
            .distinctBy { "${it.exchangeSegment}_${it.symbol.uppercase()}" }
            .filter { matchesQuery(it) }
        }
        InstrumentPickerCategory.FUTURES -> {
          database.instrumentsQueries.getFuturesFromMaster().executeAsList()
            .filter {
              !isPlaceholderToken(it.token) &&
                (it.exch_seg.equals("NFO", ignoreCase = true) || it.exch_seg.equals("BFO", ignoreCase = true))
            }
            .sortedBy { OptionsDerivativesAnalyzer.parseExpirySortKey(it.expiry) }
            .map { it.toItem() }
            .filter { matchesQuery(it) }
            .take(600)
        }
        InstrumentPickerCategory.OPTIONS -> {
          database.instrumentsQueries.getDerivativesFromMaster().executeAsList()
            .filter {
              !isPlaceholderToken(it.token) &&
                it.instrument_type.startsWith("OPT", ignoreCase = true)
            }
            .sortedBy { OptionsDerivativesAnalyzer.parseExpirySortKey(it.expiry) }
            .map { it.toItem() }
            .filter { matchesQuery(it) }
            .take(600)
        }
        InstrumentPickerCategory.MCX -> {
          database.instrumentsQueries.getFuturesFromMaster().executeAsList()
            .filter {
              !isPlaceholderToken(it.token) &&
                it.exch_seg.equals("MCX", ignoreCase = true) &&
                !it.symbol.endsWith("CE", ignoreCase = true) &&
                !it.symbol.endsWith("PE", ignoreCase = true)
            }
            .sortedBy { OptionsDerivativesAnalyzer.parseExpirySortKey(it.expiry) }
            .map { it.toItem() }
            .filter { matchesQuery(it) }
            .take(250)
        }
        InstrumentPickerCategory.ALL -> {
          if (trimmed.isNotBlank()) {
            val fromMaster =
              database.instrumentsQueries
                .searchInstruments(trimmed, trimmed)
                .executeAsList()
                .filter { !isPlaceholderToken(it.token) }
                .map { it.toItem() }

            val fromWatchlist =
              database.watchlistQueries
                .searchWatchlist(trimmed, trimmed)
                .executeAsList()
                .filter { !isPlaceholderToken(it.token) }
                .map { row ->
                  InstrumentItem(
                    token = row.token,
                    symbol = row.symbol,
                    name = row.name,
                    expiry = "",
                    strike = -1.0,
                    lotSize = row.lot_size,
                    instrumentType = row.category,
                    exchangeSegment = row.exch_seg,
                    tickSize = row.tick_size,
                  )
                }

            (fromMaster + fromWatchlist)
              .distinctBy { "${it.exchangeSegment}_${it.token}" }
              .take(500)
          } else {
            val fromWatchlist =
              database.watchlistQueries
                .getAllWatchlistItems()
                .executeAsList()
                .filter { !isPlaceholderToken(it.token) }
                .map { row ->
                  InstrumentItem(
                    token = row.token,
                    symbol = row.symbol,
                    name = row.name,
                    expiry = "",
                    strike = -1.0,
                    lotSize = row.lot_size,
                    instrumentType = row.category,
                    exchangeSegment = row.exch_seg,
                    tickSize = row.tick_size,
                  )
                }
            val eqMaster =
              database.instrumentsQueries.getEquitiesFromMaster().executeAsList()
                .filter { !isPlaceholderToken(it.token) && MarketUniverseCatalog.isNifty500Symbol(it.symbol) }
                .map { it.toItem() }
            (fromWatchlist + eqMaster)
              .distinctBy { "${it.exchangeSegment}_${it.token}" }
              .take(650)
          }
        }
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
        mode = SmartApiWebSocketAdapter.MODE_SNAP_QUOTE,
      )
    )
  }

  /**
   * Streams active chart token PLUS Index marquee tokens PLUS pinned watchlist & MCX Commodity
   * contracts simultaneously in Mode 3 Snap Quote over SmartAPI WebSocket v2.
   */
  fun streamAllTrackedTicks(activeExchange: String, activeToken: String): Flow<WebSocketFeedEvent> = flow {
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

    val tokensByExchange =
      withContext(Dispatchers.IO) {
        val grouped = LinkedHashMap<String, MutableList<String>>()
        fun addToken(exch: String, tok: String) {
          if (tok.isBlank() || isPlaceholderToken(tok)) return
          val key = exch.trim().uppercase()
          val list = grouped.getOrPut(key) { mutableListOf() }
          if (tok !in list && grouped.values.sumOf { it.size } < 320) {
            list.add(tok)
          }
        }

        addToken(activeExchange, activeToken)
        MarketUniverseCatalog.INDICES.forEach { addToken(it.exchangeSegment, it.token) }

        val allWatchlist = database.watchlistQueries.getAllWatchlistItems().executeAsList()
        // Priority 1: Pinned benchmarks, Index Futures, MCX Commodities
        allWatchlist
          .filter {
            it.is_pinned == 1L ||
              it.category == WatchlistCategory.INDEX.name ||
              it.category == WatchlistCategory.COMMODITY.name
          }
          .forEach { row -> addToken(row.exch_seg, row.token) }
        // Priority 2: NIFTY/BANKNIFTY/SENSEX Option Chain contracts + Active Futures
        allWatchlist
          .filter { it.category == WatchlistCategory.OPTIONS.name }
          .take(90)
          .forEach { row -> addToken(row.exch_seg, row.token) }
        allWatchlist
          .filter { it.category == WatchlistCategory.FUTURES.name }
          .take(60)
          .forEach { row -> addToken(row.exch_seg, row.token) }
        // Priority 3: NIFTY 500 equities
        allWatchlist
          .filter { it.category == WatchlistCategory.NSE500.name }
          .take(140)
          .forEach { row -> addToken(row.exch_seg, row.token) }

        grouped
      }

    emitAll(
      webSocketAdapter.streamInstruments(
        apiKey = rawSettings.api_key,
        clientCode = rawSettings.client_code,
        jwtToken = rawSettings.jwt_token,
        feedToken = rawSettings.feed_token,
        tokensByExchange = tokensByExchange,
        mode = SmartApiWebSocketAdapter.MODE_SNAP_QUOTE,
      )
    )
  }

  private fun persistQuoteToDb(
    token: String,
    exchangeSegment: String,
    ltp: Double,
    netChange: Double,
    changePct: Double,
    openInterest: Long,
    volume: Long,
    dayOpen: Double,
    dayHigh: Double,
    dayLow: Double,
    prevClose: Double,
  ) {
    if (token.isBlank() || isPlaceholderToken(token) || ltp <= 0.0) return
    val now = currentTimeMillis()
    val roundedPct = ((changePct * 100.0).roundToInt() / 100.0)
    database.instrumentQuotesQueries.upsertInstrumentQuote(
      token = token,
      exch_seg = exchangeSegment.ifBlank { "NSE" },
      ltp = ltp,
      net_change = netChange,
      change_pct = roundedPct,
      open_interest = openInterest,
      volume = volume,
      day_open = dayOpen,
      day_high = dayHigh,
      day_low = dayLow,
      prev_close = prevClose,
      updated_at = now,
    )
    database.watchlistQueries.updateWatchlistQuote(
      last_price = ltp,
      change_pct = roundedPct,
      open_interest = openInterest,
      updated_at = now,
      token = token,
    )
  }

  suspend fun processLiveTick(
    token: String,
    exchange: String,
    timeframe: String,
    tick: LiveMarketTick,
    symbol: String = "",
    isPrimaryActiveToken: Boolean = true,
  ) =
    withContext(Dispatchers.IO) {
      val resolvedToken = tick.token.ifBlank { token }
      val ltp = tick.lastTradedPrice
      val tickVol = tick.lastTradedQty.coerceAtLeast(0L)
      val refClose = if (tick.prevClose > 0.0) tick.prevClose else ltp
      val netChange = if (refClose > 0.0) ltp - refClose else 0.0
      val changePct = if (refClose > 0.0) (netChange / refClose) * 100.0 else 0.0

      persistQuoteToDb(
        token = resolvedToken,
        exchangeSegment = exchange,
        ltp = ltp,
        netChange = netChange,
        changePct = changePct,
        openInterest = tick.openInterest,
        volume = tick.volumeForDay,
        dayOpen = tick.dayOpen,
        dayHigh = tick.dayHigh,
        dayLow = tick.dayLow,
        prevClose = refClose,
      )

      evaluatePriceAlertsForTick(
        token = resolvedToken,
        ltp = ltp,
      )

      updateOpenPositionsOnLiveTick(token = resolvedToken, ltp = ltp)

      val activeBucketMs = computeBucketIntervalMs(timeframe)
      tickCvdMutex.withLock {
        tickCvdEngine.onTick(
          tick = tick.copy(token = resolvedToken),
          exchangeSegment = exchange,
          tfMs = activeBucketMs,
        )
      }

      // Update live OHLCV buckets across ALL timeframes for active token & key MTF buckets for background instruments
      val targetTimeframes =
        if (isPrimaryActiveToken) listOf("1m", "5m", "15m", "1h", "1d")
        else listOf("5m", "15m", "1d")

      var primaryOpenedNewCandle = false
      database.transaction {
        targetTimeframes.forEach { tf ->
          val bucketMs = computeCandleBucketMs(tick.exchangeTimestampMs, tf)
          val existing =
            database.historicalCandlesQueries
              .getLatestCandle(token = resolvedToken, timeframe = tf)
              .executeAsOneOrNull()

          val isNewCandle = existing == null || existing.timestamp_ms < bucketMs
          if (tf.equals(timeframe, ignoreCase = true) && isNewCandle) {
            primaryOpenedNewCandle = true
          }
          if (existing != null && existing.timestamp_ms == bucketMs) {
            database.historicalCandlesQueries.upsertCandle(
              token = resolvedToken,
              exch_seg = exchange,
              timeframe = tf,
              timestamp_ms = bucketMs,
              open_ = existing.open_,
              high = max(existing.high, ltp),
              low = min(existing.low, ltp),
              close = ltp,
              volume = existing.volume + tickVol,
            )
          } else if (isNewCandle) {
            database.historicalCandlesQueries.upsertCandle(
              token = resolvedToken,
              exch_seg = exchange,
              timeframe = tf,
              timestamp_ms = bucketMs,
              open_ = ltp,
              high = ltp,
              low = ltp,
              close = ltp,
              volume = tickVol,
            )
          }
        }
      }

      if (isPrimaryActiveToken && primaryOpenedNewCandle) {
        runAiOrchestratorForStoredCandles(
          token = resolvedToken,
          symbol = symbol,
          timeframe = timeframe,
          latestTick = tick,
        )
      }
      latestOpenInterestByToken[resolvedToken] = tick.openInterest
    }

  private fun evaluatePriceAlertsForTick(token: String, ltp: Double) {
    if (ltp <= 0.0) return
    val active = database.priceAlertsQueries.getActiveAlerts().executeAsList()
    if (active.isEmpty()) return
    val now = currentTimeMillis()

    active.filter { it.token == token }.forEach { row ->
      val type = AlertConditionType.fromStorage(row.condition_type)
      val hit =
        when (type) {
          AlertConditionType.ABOVE -> ltp >= row.target_price
          AlertConditionType.BELOW -> ltp <= row.target_price
          else -> false
        }
      if (hit) {
        val msg =
          "${row.symbol} crossed ${if (type == AlertConditionType.ABOVE) "above" else "below"} ₹${TechnicalIndicatorEngine.format2(row.target_price)} (LTP ₹${TechnicalIndicatorEngine.format2(ltp)})"
        database.priceAlertsQueries.markAlertTriggered(
          triggered_message = msg,
          triggered_at = now,
          alert_id = row.alert_id,
        )
        val alertItem =
          PriceAlertItem(
            alertId = row.alert_id,
            token = row.token,
            symbol = row.symbol,
            exchangeSegment = row.exch_seg,
            conditionType = type,
            targetPrice = row.target_price,
            isActive = false,
            isTriggered = true,
            triggeredMessage = msg,
            createdAt = row.created_at,
            triggeredAt = now,
          )
        _triggeredAlerts.tryEmit(alertItem)
        backgroundMonitorBridge.notifyAlert(
          alertId = row.alert_id,
          title = "AIMIT Price Alert: ${row.symbol}",
          message = msg,
        )
      }
    }
  }

  private fun evaluateSignalAlerts(signal: ResearchSignal) {
    val active = database.priceAlertsQueries.getActiveAlerts().executeAsList()
    if (active.isEmpty()) return
    val now = currentTimeMillis()

    active.filter { it.token == signal.token }.forEach { row ->
      val type = AlertConditionType.fromStorage(row.condition_type)
      val hit =
        when (type) {
          AlertConditionType.MTF_SIGNAL -> signal.action != ResearchSignalAction.WAIT
          AlertConditionType.TRAP_HUNT ->
            signal.technicalSnapshot?.trapType != null &&
              signal.technicalSnapshot.trapType != TrapType.NONE
          else -> false
        }
      if (hit) {
        val msg =
          if (type == AlertConditionType.MTF_SIGNAL) {
            "${signal.symbol} 5m+15m ${signal.action.label} (${signal.confidencePct}%) @ ₹${TechnicalIndicatorEngine.format2(signal.entryPrice)}"
          } else {
            "${signal.symbol} ${signal.technicalSnapshot?.trapType?.label ?: "SL Hunt"} detected near ₹${TechnicalIndicatorEngine.format2(signal.entryPrice)}"
          }
        database.priceAlertsQueries.markAlertTriggered(
          triggered_message = msg,
          triggered_at = now,
          alert_id = row.alert_id,
        )
        val alertItem =
          PriceAlertItem(
            alertId = row.alert_id,
            token = row.token,
            symbol = row.symbol,
            exchangeSegment = row.exch_seg,
            conditionType = type,
            targetPrice = row.target_price,
            isActive = false,
            isTriggered = true,
            triggeredMessage = msg,
            createdAt = row.created_at,
            triggeredAt = now,
          )
        _triggeredAlerts.tryEmit(alertItem)
        backgroundMonitorBridge.notifyAlert(
          alertId = row.alert_id,
          title = "AIMIT AI Alert: ${signal.symbol}",
          message = msg,
        )
      }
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
      val candles = loadCandlesForToken(token, timeframe, 250L)
      val candles1m = if (timeframe.equals("1m", true)) candles else loadCandlesForToken(token, "1m", 180L)
      val candles5m = if (timeframe.equals("5m", true)) candles else loadCandlesForToken(token, "5m", 250L)
      val candles15m = if (timeframe.equals("15m", true)) candles else loadCandlesForToken(token, "15m", 200L)
      val candles1h = if (timeframe.equals("1h", true)) candles else loadCandlesForToken(token, "1h", 200L)
      val candles1d = if (timeframe.equals("1d", true)) candles else loadCandlesForToken(token, "1d", 250L)

      val settingsRow = database.appSettingsQueries.getSettings().executeAsOneOrNull()
      val resolvedSymbol =
        symbol.ifBlank { settingsRow?.selected_symbol ?: token }

      val instRow = database.instrumentsQueries.getInstrumentByToken(token).executeAsOneOrNull()
      val resolvedExchange = instRow?.exch_seg ?: settingsRow?.selected_exchange ?: "NSE"
      val resolvedInstType = instRow?.instrument_type ?: ""

      val baseSearch = resolvedSymbol.substringBefore("-").substringBefore(" ").trim()
      val matchingDerivatives =
        if (baseSearch.length >= 2) {
          database.instrumentsQueries
            .searchInstruments(baseSearch, baseSearch)
            .executeAsList()
            .filter {
              it.exch_seg.equals("NFO", ignoreCase = true) ||
                it.exch_seg.equals("BFO", ignoreCase = true) ||
                it.exch_seg.equals("MCX", ignoreCase = true)
            }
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
        } else emptyList()

      val candlesMap =
        mapOf(
          "1m" to candles1m,
          "5m" to candles5m,
          "15m" to candles15m,
          "1h" to candles1h,
          "1d" to candles1d,
        )

      val prevOi = latestOpenInterestByToken[token] ?: 0L
      val tfIntervalMs = computeBucketIntervalMs(timeframe)
      val realTickDeltas =
        tickCvdMutex.withLock {
          tickCvdEngine.deltaForCandles(token = token, candles = candles, tfMs = tfIntervalMs)
        }
      val output =
        aiOrchestrator.evaluate(
          token = token,
          symbol = resolvedSymbol,
          timeframe = timeframe,
          candles = candles,
          latestTick = latestTick,
          htf15mCandles = candles15m.takeIf { it.isNotEmpty() },
          ltf5mCandles = candles5m.takeIf { it.isNotEmpty() },
          previousOpenInterest = prevOi,
          includeBacktest = candles.size >= 32,
          exchangeSegment = resolvedExchange,
          instrumentType = resolvedInstType,
          candlesByTimeframe = candlesMap,
          availableDerivatives = matchingDerivatives,
          realTickDeltas = realTickDeltas,
        )

      if (candles.isEmpty()) return@withContext output

      _richSignalsByKey.value =
        _richSignalsByKey.value + ("${token}_${timeframe}" to output.researchSignal)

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

      // Only notify if strictly MTF-verified or trap confirmed
      if (output.researchSignal.mtfStatus != com.aimit.smc.MultiTimeframeStatus.CONFLICT) {
        evaluateSignalAlerts(output.researchSignal)
      }
      output
    }

  private fun loadCandlesForToken(token: String, timeframe: String, limit: Long): List<CandlePoint> {
    return database.historicalCandlesQueries
      .getCandlesForToken(token = token, timeframe = timeframe, value_ = limit)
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
  }

  /**
   * Fetches live quotes for all Indices, Commodities, and pinned NSE 500 items with valid tokens
   * so the Right-to-Left Marquee & Watchlist display live prices immediately on connect.
   */
  suspend fun refreshMarqueeAndWatchlistQuotes(): List<MarqueeIndexQuote> =
    withContext(Dispatchers.IO) {
      val s = database.appSettingsQueries.getSettings().executeAsOneOrNull()
      val allWatchlist = database.watchlistQueries.getAllWatchlistItems().executeAsList()

      if (s != null && s.jwt_token.isNotBlank() && s.api_key.isNotBlank()) {
        val toFetch =
          allWatchlist
            .filter {
              !isPlaceholderToken(it.token) &&
                (it.category == WatchlistCategory.INDEX.name ||
                  it.category == WatchlistCategory.COMMODITY.name ||
                  it.is_pinned == 1L)
            }
            .take(50)

        val grouped =
          toFetch.groupBy { it.exch_seg.uppercase() }.mapValues { (_, list) -> list.map { it.token } }

        if (grouped.isNotEmpty()) {
          val quoteRes =
            smartApiAdapter.fetchMarketQuote(
              apiKey = s.api_key,
              jwtToken = s.jwt_token,
              mode = "FULL",
              exchangeTokens = grouped,
              refreshToken = s.refresh_token,
            )
          val fetched = quoteRes.getOrNull().orEmpty()
          if (fetched.isNotEmpty()) {
            database.transaction {
              fetched.forEach { q ->
                val tok = q.symbolToken.trim()
                if (tok.isNotBlank() && q.ltp > 0.0) {
                  persistQuoteToDb(
                    token = tok,
                    exchangeSegment = q.exchange.ifBlank { "NSE" },
                    ltp = q.ltp,
                    netChange = q.netChange,
                    changePct = q.percentChange,
                    openInterest = q.opnInterest,
                    volume = q.tradeVolume,
                    dayOpen = q.open,
                    dayHigh = q.high,
                    dayLow = q.low,
                    prevClose = q.close,
                  )
                }
              }
            }
          }
        }
      }

      // Build current marquee list from Indices + Commodities in watchlist
      val refreshedRows = database.watchlistQueries.getAllWatchlistItems().executeAsList()
      refreshedRows
        .filter {
          it.category == WatchlistCategory.INDEX.name || it.category == WatchlistCategory.COMMODITY.name
        }
        .map { row ->
          val chg =
            if (row.last_price > 0.0 && row.change_pct != 0.0) {
              row.last_price * (row.change_pct / 100.0)
            } else 0.0
          MarqueeIndexQuote(
            token = row.token,
            symbol = row.symbol,
            exchangeSegment = row.exch_seg,
            ltp = row.last_price,
            change = chg,
            changePct = row.change_pct,
            isCommodity = row.category == WatchlistCategory.COMMODITY.name,
          )
        }
    }

  suspend fun syncUniverseQuotesToDatabase(
    maxTokens: Int = 350,
    onProgress: (String) -> Unit = {},
  ): Int =
    withContext(Dispatchers.IO) {
      val s = database.appSettingsQueries.getSettings().executeAsOneOrNull()
        ?: return@withContext 0
      if (s.jwt_token.isBlank() || s.api_key.isBlank()) return@withContext 0

      val watchlist = database.watchlistQueries.getAllWatchlistItems().executeAsList()
      val prioritizedTokens =
        buildList {
          addAll(watchlist.filter { it.category == WatchlistCategory.INDEX.name })
          addAll(watchlist.filter { it.category == WatchlistCategory.COMMODITY.name })
          addAll(watchlist.filter { it.category == WatchlistCategory.OPTIONS.name }.take(96))
          addAll(watchlist.filter { it.category == WatchlistCategory.FUTURES.name }.take(80))
          addAll(watchlist.filter { it.category == WatchlistCategory.NSE500.name }.take(180))
        }
          .filter { !isPlaceholderToken(it.token) }
          .distinctBy { "${it.exch_seg}_${it.token}" }
          .take(maxTokens)

      if (prioritizedTokens.isEmpty()) return@withContext 0

      var updatedCount = 0
      val chunks = prioritizedTokens.chunked(50)
      chunks.forEachIndexed { idx, chunk ->
        onProgress("Syncing real-time quotes (${idx + 1}/${chunks.size}) -> NIFTY 500, F&O & Option Chain...")
        val grouped =
          chunk.groupBy { it.exch_seg.uppercase() }.mapValues { (_, items) -> items.map { it.token } }
        try {
          val res =
            smartApiAdapter.fetchMarketQuote(
              apiKey = s.api_key,
              jwtToken = s.jwt_token,
              mode = "FULL",
              exchangeTokens = grouped,
              refreshToken = s.refresh_token,
            )
          val quotes = res.getOrNull().orEmpty()
          if (quotes.isNotEmpty()) {
            database.transaction {
              quotes.forEach { q ->
                val tok = q.symbolToken.trim()
                if (tok.isNotBlank() && q.ltp > 0.0) {
                  persistQuoteToDb(
                    token = tok,
                    exchangeSegment = q.exchange.ifBlank {
                      chunk.firstOrNull { it.token == tok }?.exch_seg ?: "NSE"
                    },
                    ltp = q.ltp,
                    netChange = q.netChange,
                    changePct = q.percentChange,
                    openInterest = q.opnInterest,
                    volume = q.tradeVolume,
                    dayOpen = q.open,
                    dayHigh = q.high,
                    dayLow = q.low,
                    prevClose = q.close,
                  )
                  updatedCount++
                }
              }
            }
          }
        } catch (_: Throwable) {
          // Non-fatal: continue with remaining chunks
        }
      }
      updatedCount
    }

  suspend fun refreshQuotesBatchForFeed(batchIndex: Int): Int =
    withContext(Dispatchers.IO) {
      val s = database.appSettingsQueries.getSettings().executeAsOneOrNull()
        ?: return@withContext 0
      if (s.jwt_token.isBlank() || s.api_key.isBlank()) return@withContext 0

      val watchlist =
        database.watchlistQueries.getAllWatchlistItems().executeAsList()
          .filter { !isPlaceholderToken(it.token) }
      if (watchlist.isEmpty()) return@withContext 0

      val batchSize = 50
      val start = ((batchIndex.coerceAtLeast(0)) * batchSize) % watchlist.size
      val batch =
        if (start + batchSize <= watchlist.size) watchlist.subList(start, start + batchSize)
        else watchlist.subList(start, watchlist.size) + watchlist.subList(0, (start + batchSize) % watchlist.size)

      val grouped =
        batch.groupBy { it.exch_seg.uppercase() }.mapValues { (_, list) -> list.map { it.token } }
      val fetched =
        try {
          smartApiAdapter.fetchMarketQuote(
            apiKey = s.api_key,
            jwtToken = s.jwt_token,
            mode = "FULL",
            exchangeTokens = grouped,
            refreshToken = s.refresh_token,
          ).getOrNull().orEmpty()
        } catch (_: Throwable) {
          emptyList()
        }
      if (fetched.isNotEmpty()) {
        database.transaction {
          fetched.forEach { q ->
            val tok = q.symbolToken.trim()
            if (tok.isNotBlank() && q.ltp > 0.0) {
              persistQuoteToDb(
                token = tok,
                exchangeSegment = q.exchange.ifBlank {
                  batch.firstOrNull { it.token == tok }?.exch_seg ?: "NSE"
                },
                ltp = q.ltp,
                netChange = q.netChange,
                changePct = q.percentChange,
                openInterest = q.opnInterest,
                volume = q.tradeVolume,
                dayOpen = q.open,
                dayHigh = q.high,
                dayLow = q.low,
                prevClose = q.close,
              )
            }
          }
        }
      }
      fetched.size
    }

  fun getUniverseCoverageCounts(): UniverseCoverageCounts {
    val allWatchlist = database.watchlistQueries.getAllWatchlistItems().executeAsList()
    val equities = database.instrumentsQueries.getEquitiesFromMaster().executeAsList()
    val nifty500Count =
      equities
        .filter { !isPlaceholderToken(it.token) && MarketUniverseCatalog.isNifty500Symbol(it.symbol) }
        .distinctBy { it.symbol.removeSuffix("-EQ").uppercase() }
        .size
        .takeIf { it > 0 }
        ?: allWatchlist.count { it.category == WatchlistCategory.NSE500.name && !isPlaceholderToken(it.token) }
    val derivatives = database.instrumentsQueries.getDerivativesFromMaster().executeAsList()
    val futuresCount = derivatives.count { it.instrument_type.startsWith("FUT", ignoreCase = true) }
    val optionsCount = derivatives.count { it.instrument_type.startsWith("OPT", ignoreCase = true) }
    val indicesCount =
      database.instrumentsQueries.getIndicesFromMaster().executeAsList().size
        .takeIf { it > 0 }
        ?: MarketUniverseCatalog.INDICES.size
    val commoditiesCount = derivatives.count { it.exch_seg.equals("MCX", ignoreCase = true) }
    val liveQuotesCount = database.instrumentQuotesQueries.countInstrumentQuotes().executeAsOne()
    val totalMaster = database.instrumentsQueries.countInstruments().executeAsOne()
    return UniverseCoverageCounts(
      nifty500StocksCount = nifty500Count.toLong(),
      futuresCount = futuresCount.toLong(),
      optionsCount = optionsCount.toLong(),
      indicesCount = indicesCount.toLong(),
      commoditiesCount = commoditiesCount.toLong(),
      liveQuotesCount = liveQuotesCount,
      totalMasterCount = totalMaster,
    )
  }

  fun observeUniverseCoverageCounts(): Flow<UniverseCoverageCounts> {
    val instFlow = database.instrumentsQueries.countInstruments().asFlow().mapToOne(Dispatchers.Default)
    val watchFlow = database.watchlistQueries.countWatchlistItems().asFlow().mapToOne(Dispatchers.Default)
    val quotesFlow = database.instrumentQuotesQueries.countInstrumentQuotes().asFlow().mapToOne(Dispatchers.Default)
    return combine(instFlow, watchFlow, quotesFlow) { _, _, _ ->
      getUniverseCoverageCounts()
    }
  }

  fun buildLiveOptionChain(
    underlyingSymbol: String,
    spotPriceOverride: Double? = null,
  ): OptionChainState {
    val root = underlyingSymbol.uppercase().trim().removeSuffix("-EQ").substringBefore(" ")
    val exchHint = if (root == "SENSEX" || root == "BANKEX") "BFO" else "NFO"
    val directContracts =
      try {
        database.instrumentsQueries.getOptionChainContracts(root, exchHint).executeAsList()
      } catch (_: Exception) {
        emptyList()
      }
    val contracts =
      (if (directContracts.isNotEmpty()) directContracts
      else database.instrumentsQueries.getDerivativesFromMaster().executeAsList())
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

    val quotesMap =
      database.instrumentQuotesQueries.getAllInstrumentQuotes().executeAsList()
        .associate { row ->
          row.token to
            InstrumentQuoteRecord(
              token = row.token,
              exchangeSegment = row.exch_seg,
              ltp = row.ltp,
              netChange = row.net_change,
              changePct = row.change_pct,
              openInterest = row.open_interest,
              volume = row.volume,
              dayOpen = row.day_open,
              dayHigh = row.day_high,
              dayLow = row.day_low,
              prevClose = row.prev_close,
              updatedAt = row.updated_at,
            )
        }

    val spotToken =
      MarketUniverseCatalog.INDICES.firstOrNull { it.symbol.equals(root, ignoreCase = true) }?.token
        ?: database.watchlistQueries.getAllWatchlistItems().executeAsList()
          .firstOrNull { it.symbol.equals(root, ignoreCase = true) }?.token
    val dbSpot = spotToken?.let { tok ->
      quotesMap[tok]?.ltp?.takeIf { it > 0.0 }
        ?: database.historicalCandlesQueries.getCandlesForToken(tok, "5m", 1L).executeAsList().lastOrNull()?.close
    }
    val resolvedSpot =
      (spotPriceOverride?.takeIf { it > 0.0 })
        ?: dbSpot
        ?: when (root) {
          "BANKNIFTY" -> 52000.0
          "SENSEX" -> 80000.0
          else -> 24500.0
        }

    return OptionsDerivativesAnalyzer.buildOptionChain(
      underlyingSymbol = root,
      spotPrice = resolvedSpot,
      availableDerivatives = contracts,
      liveQuotesByToken = quotesMap,
      exchangeSegmentHint = exchHint,
    )
  }

  /**
   * Cyclical 2-Stage Strategy Screener:
   * 1. Scans Stocks (NSE 500), Equity F&O, Indices & MCX Commodities across MTF (5m+15m+1h+1d),
   *    auto-fetching missing historical candles from Angel One REST for top candidates.
   * 2. Passes each candidate sequentially through all 7 AI agents + Coupled StopLossTargetEngine
   *    + OptionsDerivativesAnalyzer + MTF confirmation + Accuracy audit.
   * 3. Emits Top 20 Reconfirmed Setups, stores canonical ResearchSignals, and gates Alerts.
   */
  suspend fun runStrategyScreener(
    filter: ScreenerFilter = ScreenerFilter.ALL,
    fetchMissingCandlesFromAngelOne: Boolean = true,
    onProgress: (String) -> Unit = {},
    onCycleProgress: ((com.aimit.smc.SystemCycleState) -> Unit)? = null,
  ): List<ScreenerTradeSetup> =
    withContext(Dispatchers.IO) {
      val s = database.appSettingsQueries.getSettings().executeAsOneOrNull()
      val allItems =
        database.watchlistQueries.getAllWatchlistItems().executeAsList().map { row ->
          WatchlistItem(
            token = row.token,
            symbol = row.symbol,
            name = row.name,
            exchangeSegment = row.exch_seg,
            category = WatchlistCategory.fromStorage(row.category),
            isPinned = row.is_pinned == 1L,
            lotSize = row.lot_size,
            tickSize = row.tick_size,
            lastPrice = row.last_price,
            changePct = row.change_pct,
            openInterest = row.open_interest,
            updatedAt = row.updated_at,
          )
        }

      val totalUniverse = allItems.size
      val totalStocks = allItems.count { it.category == WatchlistCategory.NSE500 }
      val totalFutures = allItems.count { it.category == WatchlistCategory.FUTURES || it.category == WatchlistCategory.DERIVATIVE_FO }
      val totalOptions = allItems.count { it.category == WatchlistCategory.OPTIONS }
      val totalIndices = allItems.count { it.category == WatchlistCategory.INDEX }
      val totalCommodities = allItems.count { it.category == WatchlistCategory.COMMODITY }

      onCycleProgress?.invoke(
        com.aimit.smc.SystemCycleState(
          isRunning = true,
          currentStageName = "Ingesting Universe ($totalStocks Stocks, $totalFutures Futures, $totalOptions Options, $totalIndices Indices, $totalCommodities Commodities)",
          stageIndex = 1,
          totalStages = 6,
          scannedTotalCount = 0,
          totalUniverseCount = totalUniverse,
          scannedStocksCount = 0,
          scannedFuturesCount = 0,
          scannedOptionsCount = 0,
          scannedIndicesCount = 0,
          scannedCommoditiesCount = 0,
          cycleLogs = listOf("Stage 1: Universe catalog synchronized with SQLDelight cache."),
        )
      )

      if (fetchMissingCandlesFromAngelOne && s != null && s.jwt_token.isNotBlank() && s.api_key.isNotBlank()) {
        val candidatePool =
          allItems.filter { item ->
            !isPlaceholderToken(item.token) &&
              when (filter) {
                ScreenerFilter.INDEX -> item.category == WatchlistCategory.INDEX
                ScreenerFilter.COMMODITY -> item.category == WatchlistCategory.COMMODITY
                ScreenerFilter.FUTURES -> item.category == WatchlistCategory.FUTURES || item.category == WatchlistCategory.DERIVATIVE_FO
                ScreenerFilter.OPTIONS -> item.category == WatchlistCategory.OPTIONS
                ScreenerFilter.DERIVATIVE_FO -> item.category == WatchlistCategory.FUTURES || item.category == WatchlistCategory.DERIVATIVE_FO
                ScreenerFilter.NSE500 -> item.category == WatchlistCategory.NSE500
                else -> item.isPinned ||
                  item.category == WatchlistCategory.INDEX ||
                  item.category == WatchlistCategory.COMMODITY ||
                  item.category == WatchlistCategory.FUTURES ||
                  item.category == WatchlistCategory.OPTIONS ||
                  item.category == WatchlistCategory.DERIVATIVE_FO
              }
          }

        // Balance across categories when filter is ALL/BUY/SELL so every asset class gets scanned
        val prioritized =
          if (filter == ScreenerFilter.ALL || filter == ScreenerFilter.BUY || filter == ScreenerFilter.SELL) {
            val eq = candidatePool.filter { it.category == WatchlistCategory.NSE500 }.take(6)
            val idx = candidatePool.filter { it.category == WatchlistCategory.INDEX }.take(4)
            val fo = candidatePool.filter { it.category == WatchlistCategory.DERIVATIVE_FO }.take(4)
            val cmd = candidatePool.filter { it.category == WatchlistCategory.COMMODITY }.take(4)
            (idx + eq + fo + cmd).distinctBy { it.token }.take(18)
          } else {
            candidatePool.take(16)
          }

        prioritized.forEachIndexed { idx, item ->
          val existing5m =
            database.historicalCandlesQueries.countCandlesForToken(item.token, "5m").executeAsOne()
          val existing15m =
            database.historicalCandlesQueries.countCandlesForToken(item.token, "15m").executeAsOne()
          if (existing5m < 20L || existing15m < 15L) {
            onProgress("Screener (${idx + 1}/${prioritized.size}): syncing ${item.symbol} 5m+15m candles...")
            listOf("5m" to 5, "15m" to 15).forEach { (tf, days) ->
              val curCount = database.historicalCandlesQueries.countCandlesForToken(item.token, tf).executeAsOne()
              if (curCount < 18L) {
                val candlesRes =
                  smartApiAdapter.fetchHistoricalCandlesChunked(
                    apiKey = s.api_key,
                    jwtToken = s.jwt_token,
                    exchange = item.exchangeSegment,
                    symbolToken = item.token,
                    interval = SmartApiRestAdapter.mapTimeframeToSmartApiInterval(tf),
                    totalDaysBack = days,
                    refreshToken = s.refresh_token,
                  )
                candlesRes.getOrNull()?.let { candles ->
                  database.transaction {
                    candles.forEach { c ->
                      database.historicalCandlesQueries.upsertCandle(
                        token = item.token,
                        exch_seg = item.exchangeSegment,
                        timeframe = tf,
                        timestamp_ms = c.timestampMs,
                        open_ = c.open,
                        high = c.high,
                        low = c.low,
                        close = c.close,
                        volume = c.volume,
                      )
                    }
                  }
                }
              }
            }
          }
        }
      }

      onProgress("Running sequential 7-Agent MTF Reconfirmation across Universe...")
      val derivativesMaster =
        database.instrumentsQueries.getDerivativesFromMaster().executeAsList().map { row ->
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

      val candidates =
        allItems.mapNotNull { item ->
          val c5m = loadCandlesForToken(item.token, "5m", 120L)
          val c15m = loadCandlesForToken(item.token, "15m", 100L)
          val c1h = loadCandlesForToken(item.token, "1h", 80L)
          val c1d = loadCandlesForToken(item.token, "1d", 120L)
          val maxLen = maxOf(c5m.size, c15m.size, c1h.size, c1d.size)
          if (maxLen < 12) return@mapNotNull null

          val primaryCandles = if (c5m.size >= 12) c5m else c15m
          val primaryTfMs = if (c5m.size >= 12) 300_000L else 900_000L
          val deltas =
            tickCvdMutex.withLock {
              tickCvdEngine.deltaForCandles(item.token, primaryCandles, primaryTfMs)
            }

          ScreenerCandidateInput(
            item = item,
            candles5m = c5m,
            candles15m = c15m,
            candles1h = c1h,
            candles1d = c1d,
            livePrice = item.lastPrice.takeIf { it > 0.0 },
            realTickDeltas = deltas,
          )
        }

      var stocksScanned = 0
      var futuresScanned = 0
      var optionsScanned = 0
      var indicesScanned = 0
      var commoditiesScanned = 0
      var verifiedCount = 0
      val liveLogs = mutableListOf<String>()

      val cycleResult =
        ScreenerEngine.runCycle(
          candidates = candidates,
          orchestrator = aiOrchestrator,
          filter = filter,
          maxResults = 20,
          availableDerivatives = derivativesMaster,
          onItemEvaluated = { scanned, total, cand, isVerified ->
            when (cand.item.category) {
              WatchlistCategory.NSE500 -> stocksScanned++
              WatchlistCategory.FUTURES, WatchlistCategory.DERIVATIVE_FO -> futuresScanned++
              WatchlistCategory.OPTIONS -> optionsScanned++
              WatchlistCategory.INDEX -> indicesScanned++
              WatchlistCategory.COMMODITY -> commoditiesScanned++
              else -> Unit
            }
            if (isVerified) verifiedCount++
            val logItem =
              if (isVerified) "✔ [Cycle Verified] ${cand.item.symbol} (${cand.item.category.label}) -> 7-Agent MTF Consensus Passed!"
              else "Scanning ${cand.item.symbol} (${cand.item.category.label}) • 5m/15m MTF"
            liveLogs.add(0, logItem)
            if (liveLogs.size > 8) liveLogs.removeLast()

            onCycleProgress?.invoke(
              com.aimit.smc.SystemCycleState(
                isRunning = true,
                currentStageName = "Stage 4: 7-Agent Reconfirmation (${cand.item.symbol})",
                stageIndex = 4,
                totalStages = 6,
                scannedTotalCount = scanned,
                totalUniverseCount = total,
                scannedStocksCount = stocksScanned,
                scannedFuturesCount = futuresScanned,
                scannedOptionsCount = optionsScanned,
                scannedIndicesCount = indicesScanned,
                scannedCommoditiesCount = commoditiesScanned,
                currentEvaluatingSymbol = cand.item.symbol,
                verifiedTradesCount = verifiedCount,
                cycleLogs = liveLogs.toList(),
              )
            )
          },
        )

      val nowCompleted = currentTimeMillis()
      onCycleProgress?.invoke(
        com.aimit.smc.SystemCycleState(
          isRunning = false,
          currentStageName = "Cycle Completed • ${cycleResult.setups.size} Verified Setups Published",
          stageIndex = 6,
          totalStages = 6,
          scannedTotalCount = candidates.size,
          totalUniverseCount = candidates.size,
          scannedStocksCount = stocksScanned,
          scannedFuturesCount = futuresScanned,
          scannedOptionsCount = optionsScanned,
          scannedIndicesCount = indicesScanned,
          scannedCommoditiesCount = commoditiesScanned,
          currentEvaluatingSymbol = "Completed",
          verifiedTradesCount = cycleResult.setups.size,
          lastCycleCompletedAtMs = nowCompleted,
          cycleLogs = listOf("Stage 6 Complete: Verified ${cycleResult.setups.size} canonical setups (${stocksScanned} stocks, ${futuresScanned} futures, ${optionsScanned} options, ${indicesScanned} indices, ${commoditiesScanned} commodities scanned).") + liveLogs.take(5),
        )
      )

      // Persist reconfirmed canonical signals & trigger alerts ONLY after full cycle confirmation
      if (cycleResult.verifiedSignals.isNotEmpty()) {
        val updatedMap = _richSignalsByKey.value.toMutableMap()
        database.transaction {
          cycleResult.verifiedSignals.forEach { sig ->
            updatedMap["${sig.token}_${sig.timeframe}"] = sig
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
        }
        _richSignalsByKey.value = updatedMap
        cycleResult.verifiedSignals.forEach { evaluateSignalAlerts(it) }
      }

      cycleResult.setups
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

        onProgress("Detecting network public IP & authenticating Angel One...")
        smartApiAdapter.ensurePublicIpDetected()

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
          jwt_token = SmartApiRestAdapter.stripBearerPrefix(session.jwtToken),
          refresh_token = session.refreshToken,
          feed_token = session.feedToken,
          updated_at = currentTimeMillis(),
        )

        var totalInstruments = database.instrumentsQueries.countInstruments().executeAsOne()
        val optStkCount = database.instrumentsQueries.countOptStk().executeAsOne()
        if (totalInstruments == 0L || forceRefreshInstruments || (totalInstruments > 10L && optStkCount == 0L)) {
          onProgress("Downloading OpenAPIScripMaster.json (NIFTY 500, Indices, F&O Futures/Options, MCX)...")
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
                  val rawStrike = dto.strike.toDoubleOrNull() ?: -1.0
                  val normalizedStrike = OptionsDerivativesAnalyzer.normalizeStrike(rawStrike, dto.symbol)
                  database.instrumentsQueries.upsertInstrument(
                    token = dto.token,
                    symbol = dto.symbol,
                    name = dto.name,
                    expiry = dto.expiry,
                    strike = normalizedStrike,
                    lot_size = dto.lotsize.toLongOrNull() ?: 1L,
                    instrument_type = dto.instrumenttype,
                    exch_seg = dto.exch_seg,
                    tick_size = dto.tick_size.toDoubleOrNull() ?: 0.05,
                  )
                }
              }
            }
            reconcileWatchlistTokensFromMaster()
            totalInstruments = database.instrumentsQueries.countInstruments().executeAsOne()
          }
        } else {
          reconcileWatchlistTokensFromMaster()
        }

        // Immediately hydrate SQLite instrument_quotes & watchlist_items with real quotes for NIFTY 500, Option Chain, Futures & MCX
        syncUniverseQuotesToDatabase(maxTokens = 350, onProgress = onProgress)

        val candleCount =
          fetchAndPersistHistoricalCandlesInternal(
            apiKey = rawSettings.api_key,
            jwtToken = SmartApiRestAdapter.stripBearerPrefix(session.jwtToken),
            refreshToken = session.refreshToken,
            exchange = rawSettings.selected_exchange,
            token = rawSettings.selected_token,
            symbol = rawSettings.selected_symbol,
            timeframe = rawSettings.timeframe,
            deepFiveYearMode = true,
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
          "REST Synced ${IstDateTimeUtil.formatIstTimeShort(now)} IST ($candleCount bars + 5Y MTF)"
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
    deepFiveYearMode: Boolean = false,
    onProgress: (String) -> Unit = {},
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
          refreshToken = rawSettings.refresh_token,
          exchange = rawSettings.selected_exchange,
          token = rawSettings.selected_token,
          symbol = rawSettings.selected_symbol,
          timeframe = rawSettings.timeframe,
          deepFiveYearMode = deepFiveYearMode,
          onProgress = onProgress,
        )
      if (result.isSuccess) {
        val now = currentTimeMillis()
        val count = result.getOrDefault(0)
        database.appSettingsQueries.updateSyncStatus(
          last_sync_status =
            "REST Synced ${IstDateTimeUtil.formatIstTimeShort(now)} IST ($count ${rawSettings.timeframe} + MTF)",
          last_sync_at = now,
          updated_at = now,
        )
      }
      result
    }

  private suspend fun fetchAndPersistHistoricalCandlesInternal(
    apiKey: String,
    jwtToken: String,
    refreshToken: String = "",
    exchange: String,
    token: String,
    symbol: String,
    timeframe: String,
    deepFiveYearMode: Boolean = false,
    onProgress: (String) -> Unit,
  ): Result<Int> {
    onProgress("Fetching $timeframe candles for $symbol ($exchange:$token)...")
    val daysBack =
      SmartApiRestAdapter.recommendedDaysBackForTimeframe(
        timeframe = timeframe,
        deepFiveYearMode = deepFiveYearMode,
      )
    val interval = SmartApiRestAdapter.mapTimeframeToSmartApiInterval(timeframe)

    val candles =
      smartApiAdapter
        .fetchHistoricalCandlesChunked(
          apiKey = apiKey,
          jwtToken = jwtToken,
          exchange = exchange,
          symbolToken = token,
          interval = interval,
          totalDaysBack = daysBack,
          refreshToken = refreshToken,
          onTokenRefreshed = { refreshed ->
            database.appSettingsQueries.updateSessionTokens(
              jwt_token = SmartApiRestAdapter.stripBearerPrefix(refreshed.jwtToken),
              refresh_token = refreshed.refreshToken.ifBlank { refreshToken },
              feed_token = refreshed.feedToken,
              updated_at = currentTimeMillis(),
            )
          },
        )
        .getOrElse {
          return Result.failure(it)
        }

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

    // Sync Multi-Timeframe stack + 5-Year Daily (1d) history into SQLDelight
    val companionTargets = buildList {
      val tfLower = timeframe.lowercase()
      if (tfLower != "5m") add("5m" to if (deepFiveYearMode) 60 else 5)
      if (tfLower != "15m") add("15m" to if (deepFiveYearMode) 120 else 15)
      if (deepFiveYearMode && tfLower != "1h") add("1h" to 365)
      val dailyCount = database.historicalCandlesQueries.countCandlesForToken(token, "1d").executeAsOne()
      if (tfLower != "1d" && (deepFiveYearMode || dailyCount < 200L)) {
        add("1d" to 1825) // Full 5 years daily history
      }
    }

    companionTargets.forEach { (compTf, compDays) ->
      onProgress("Syncing $compTf (${compDays}d) MTF history for $symbol...")
      val companionRes =
        smartApiAdapter.fetchHistoricalCandlesChunked(
          apiKey = apiKey,
          jwtToken = jwtToken,
          exchange = exchange,
          symbolToken = token,
          interval = SmartApiRestAdapter.mapTimeframeToSmartApiInterval(compTf),
          totalDaysBack = compDays,
          refreshToken = refreshToken,
        )
      companionRes.getOrNull()?.let { compCandles ->
        database.transaction {
          compCandles.forEach { candle ->
            database.historicalCandlesQueries.upsertCandle(
              token = token,
              exch_seg = exchange,
              timeframe = compTf,
              timestamp_ms = candle.timestampMs,
              open_ = candle.open,
              high = candle.high,
              low = candle.low,
              close = candle.close,
              volume = candle.volume,
            )
          }
        }
      }
    }

    onProgress("Running 7-agent MTF AI Orchestrator & SL/TP cycle for $symbol...")
    runAiOrchestratorForStoredCandles(token = token, symbol = symbol, timeframe = timeframe)
    return Result.success(candles.size)
  }

  private fun computeBucketIntervalMs(timeframe: String): Long =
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

  private fun computeCandleBucketMs(timestampMs: Long, timeframe: String): Long {
    val intervalMs = computeBucketIntervalMs(timeframe)
    return (timestampMs / intervalMs) * intervalMs
  }

  private fun isPlaceholderToken(token: String): Boolean =
    token.startsWith("NSE500_") ||
      token.startsWith("MCX_") ||
      token.startsWith("NFO_") ||
      token.startsWith("BFO_")

  private fun App_settings.toDomain(): AppSettingsState {
    val cleanJwt = SmartApiRestAdapter.stripBearerPrefix(jwt_token)
    val preview =
      if (cleanJwt.length > 16) "${cleanJwt.take(8)}…${cleanJwt.takeLast(6)}"
      else cleanJwt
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
      hasJwtSession = cleanJwt.isNotBlank(),
      jwtTokenPreview = preview,
      hasRefreshToken = refresh_token.isNotBlank(),
      hasFeedToken = feed_token.isNotBlank(),
      lastSyncStatus = last_sync_status,
      lastSyncAt = last_sync_at,
      updatedAt = updated_at,
    )
  }
}
