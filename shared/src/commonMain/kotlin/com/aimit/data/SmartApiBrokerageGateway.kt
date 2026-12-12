package com.aimit.data

import com.aimit.db.AimitDatabase
import com.aimit.db.App_settings
import com.aimit.db.currentTimeMillis
import com.aimit.domain.model.ConnectivityDiagnostics
import com.aimit.domain.model.LiveOrderWindowState
import com.aimit.domain.model.SmartApiPortfolioState
import com.aimit.network.RateLimiterSnapshot
import com.aimit.network.SmartApiConvertPositionRequest
import com.aimit.network.SmartApiEstimateChargesOrder
import com.aimit.network.SmartApiEstimateChargesRequest
import com.aimit.network.SmartApiGttCreateRequest
import com.aimit.network.SmartApiGttRuleItem
import com.aimit.network.SmartApiHoldingItem
import com.aimit.network.SmartApiMarginBatchRequest
import com.aimit.network.SmartApiMarginPositionRequest
import com.aimit.network.SmartApiMarketQuoteItem
import com.aimit.network.SmartApiModifyOrderRequest
import com.aimit.network.SmartApiOrderActionData
import com.aimit.network.SmartApiOrderBookItem
import com.aimit.network.SmartApiPlaceOrderRequest
import com.aimit.network.SmartApiRestAdapter
import com.aimit.network.SmartApiSessionData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * Coordinates authenticated Angel One SmartAPI v2 account operations:
 * - JWT / Bearer / Refresh token verification & automatic renewal
 * - Portfolio (RMS Funds, Holdings, Net Positions, Position Conversion)
 * - Live Order Window (Place, Modify, Cancel, OrderBook, TradeBook, GTT, Margin & Brokerage)
 */
class SmartApiBrokerageGateway(
  private val database: AimitDatabase,
  private val smartApiAdapter: SmartApiRestAdapter,
) {
  val rateLimiterState: StateFlow<RateLimiterSnapshot> = smartApiAdapter.rateLimiterState

  private fun readRawSettings(): App_settings {
    return database.appSettingsQueries.getSettings().executeAsOneOrNull()
      ?: throw IllegalStateException("app_settings row not initialized.")
  }

  private suspend fun persistRefreshedSession(session: SmartApiSessionData) {
    val existing = database.appSettingsQueries.getSettings().executeAsOneOrNull()
    val now = currentTimeMillis()
    database.appSettingsQueries.updateSessionTokens(
      jwt_token = SmartApiRestAdapter.stripBearerPrefix(session.jwtToken),
      refresh_token = session.refreshToken.ifBlank { existing?.refresh_token.orEmpty() },
      feed_token = session.feedToken.ifBlank { existing?.feed_token.orEmpty() },
      updated_at = now,
    )
  }

  suspend fun verifyConnectivity(): Result<ConnectivityDiagnostics> =
    withContext(Dispatchers.IO) {
      val s = readRawSettings()
      if (s.api_key.isBlank() || s.jwt_token.isBlank()) {
        return@withContext Result.failure(
          IllegalStateException(
            "No active Angel One JWT session. Enter API Key, Client Code, MPIN, and TOTP to connect."
          )
        )
      }
      val start = currentTimeMillis()
      val profileResult =
        smartApiAdapter.getProfile(
          apiKey = s.api_key,
          jwtToken = s.jwt_token,
          refreshToken = s.refresh_token,
          onTokenRefreshed = ::persistRefreshedSession,
        )
      val latency = (currentTimeMillis() - start).coerceAtLeast(1L)

      profileResult.map { profile ->
        ConnectivityDiagnostics(
          isSessionVerified = true,
          profile = profile,
          lastCheckMessage =
            "Verified ${profile.clientcode} (${profile.name}) via Bearer JWT • ${latency}ms",
          lastVerifiedAtMs = currentTimeMillis(),
          lastRestLatencyMs = latency,
        )
      }
    }

  suspend fun refreshJwtSession(): Result<SmartApiSessionData> =
    withContext(Dispatchers.IO) {
      val s = readRawSettings()
      if (s.api_key.isBlank() || s.refresh_token.isBlank()) {
        return@withContext Result.failure(
          IllegalStateException("Refresh token missing. Please re-authenticate with TOTP.")
        )
      }
      smartApiAdapter
        .generateTokens(
          apiKey = s.api_key,
          jwtToken = s.jwt_token,
          refreshToken = s.refresh_token,
        )
        .onSuccess { persistRefreshedSession(it) }
    }

  suspend fun logoutSession(): Result<Boolean> =
    withContext(Dispatchers.IO) {
      val s = readRawSettings()
      if (s.jwt_token.isNotBlank() && s.api_key.isNotBlank() && s.client_code.isNotBlank()) {
        smartApiAdapter.logout(
          apiKey = s.api_key,
          jwtToken = s.jwt_token,
          clientCode = s.client_code,
        )
      }
      val now = currentTimeMillis()
      database.appSettingsQueries.updateSessionTokens(
        jwt_token = "",
        refresh_token = "",
        feed_token = "",
        updated_at = now,
      )
      database.appSettingsQueries.updateFeedStatus(feed_status = "Offline", updated_at = now)
      Result.success(true)
    }

  suspend fun fetchFullMarketQuote(
    exchange: String,
    token: String,
  ): Result<SmartApiMarketQuoteItem?> =
    withContext(Dispatchers.IO) {
      val s = readRawSettings()
      smartApiAdapter
        .fetchMarketQuote(
          apiKey = s.api_key,
          jwtToken = s.jwt_token,
          mode = "FULL",
          exchangeTokens = mapOf(exchange.trim().uppercase() to listOf(token.trim())),
          refreshToken = s.refresh_token,
          onTokenRefreshed = ::persistRefreshedSession,
        )
        .map { it.firstOrNull() }
    }

  suspend fun fetchPortfolioSnapshot(): Result<SmartApiPortfolioState> =
    withContext(Dispatchers.IO) {
      val s = readRawSettings()
      if (s.jwt_token.isBlank()) {
        return@withContext Result.failure(
          IllegalStateException("Authenticate Angel One SmartAPI to load live Portfolio & Funds.")
        )
      }

      val rms =
        smartApiAdapter
          .getRmsLimits(
            apiKey = s.api_key,
            jwtToken = s.jwt_token,
            refreshToken = s.refresh_token,
            onTokenRefreshed = ::persistRefreshedSession,
          )
          .getOrElse { return@withContext Result.failure(it) }

      val latestSettings = readRawSettings()
      val allHoldingsResult =
        smartApiAdapter.getAllHoldings(
          apiKey = latestSettings.api_key,
          jwtToken = latestSettings.jwt_token,
          refreshToken = latestSettings.refresh_token,
          onTokenRefreshed = ::persistRefreshedSession,
        )
      val (holdingsList, holdingSummary) =
        allHoldingsResult.getOrNull()?.let { it.holdings to it.totalholding }
          ?: (smartApiAdapter
            .getHoldings(
              apiKey = latestSettings.api_key,
              jwtToken = latestSettings.jwt_token,
              refreshToken = latestSettings.refresh_token,
              onTokenRefreshed = ::persistRefreshedSession,
            )
            .getOrDefault(emptyList()) to null)

      val afterHoldings = readRawSettings()
      val positions =
        smartApiAdapter
          .getPositions(
            apiKey = afterHoldings.api_key,
            jwtToken = afterHoldings.jwt_token,
            refreshToken = afterHoldings.refresh_token,
            onTokenRefreshed = ::persistRefreshedSession,
          )
          .getOrDefault(emptyList())

      Result.success(
        SmartApiPortfolioState(
          isLoading = false,
          rms = rms,
          holdings = holdingsList,
          totalHoldingSummary = holdingSummary,
          positions = positions,
          lastRefreshedAtMs = currentTimeMillis(),
          statusMessage =
            "Synced ${holdingsList.size} holdings, ${positions.size} positions",
        )
      )
    }

  suspend fun convertPosition(request: SmartApiConvertPositionRequest): Result<Boolean> =
    withContext(Dispatchers.IO) {
      val s = readRawSettings()
      smartApiAdapter.convertPosition(
        apiKey = s.api_key,
        jwtToken = s.jwt_token,
        request = request,
        refreshToken = s.refresh_token,
        onTokenRefreshed = ::persistRefreshedSession,
      )
    }

  suspend fun fetchOrderAndTradeBooks(): Result<LiveOrderWindowState> =
    withContext(Dispatchers.IO) {
      val s = readRawSettings()
      if (s.jwt_token.isBlank()) {
        return@withContext Result.failure(
          IllegalStateException("Authenticate Angel One SmartAPI to view live OrderBook & TradeBook.")
        )
      }
      val orderBook =
        smartApiAdapter
          .getOrderBook(
            apiKey = s.api_key,
            jwtToken = s.jwt_token,
            refreshToken = s.refresh_token,
            onTokenRefreshed = ::persistRefreshedSession,
          )
          .getOrElse { return@withContext Result.failure(it) }

      val s2 = readRawSettings()
      val tradeBook =
        smartApiAdapter
          .getTradeBook(
            apiKey = s2.api_key,
            jwtToken = s2.jwt_token,
            refreshToken = s2.refresh_token,
            onTokenRefreshed = ::persistRefreshedSession,
          )
          .getOrDefault(emptyList())

      val s3 = readRawSettings()
      val gttRules: List<SmartApiGttRuleItem> =
        smartApiAdapter
          .getGttRuleList(
            apiKey = s3.api_key,
            jwtToken = s3.jwt_token,
            refreshToken = s3.refresh_token,
            onTokenRefreshed = ::persistRefreshedSession,
          )
          .getOrDefault(emptyList())

      Result.success(
        LiveOrderWindowState(
          isLoadingBooks = false,
          orderBook = orderBook,
          tradeBook = tradeBook,
          gttRules = gttRules,
        )
      )
    }

  suspend fun estimateOrderMarginAndCharges(
    exchange: String,
    symbol: String,
    token: String,
    side: String,
    productType: String,
    quantity: Int,
    price: Double,
  ): Result<Pair<Double, Double>> =
    withContext(Dispatchers.IO) {
      val s = readRawSettings()
      val margin =
        smartApiAdapter
          .getMarginRequirement(
            apiKey = s.api_key,
            jwtToken = s.jwt_token,
            request =
              SmartApiMarginBatchRequest(
                positions =
                  listOf(
                    SmartApiMarginPositionRequest(
                      exchange = exchange,
                      qty = quantity,
                      price = price,
                      productType = productType,
                      token = token,
                      tradeType = side,
                    )
                  )
              ),
            refreshToken = s.refresh_token,
            onTokenRefreshed = ::persistRefreshedSession,
          )
          .getOrDefault(price * quantity)

      val s2 = readRawSettings()
      val charges =
        smartApiAdapter
          .estimateCharges(
            apiKey = s2.api_key,
            jwtToken = s2.jwt_token,
            request =
              SmartApiEstimateChargesRequest(
                orders =
                  listOf(
                    SmartApiEstimateChargesOrder(
                      product_type = productType,
                      transaction_type = side,
                      exchange = exchange,
                      symbol_name = symbol,
                      token = token,
                      quantity = quantity.toString(),
                      price = price.toString(),
                    )
                  )
              ),
            refreshToken = s2.refresh_token,
            onTokenRefreshed = ::persistRefreshedSession,
          )
          .getOrNull()
          ?.total_charges ?: 0.0

      Result.success(margin to charges)
    }

  suspend fun placeLiveOrder(request: SmartApiPlaceOrderRequest): Result<SmartApiOrderActionData> =
    withContext(Dispatchers.IO) {
      val s = readRawSettings()
      smartApiAdapter.placeOrder(
        apiKey = s.api_key,
        jwtToken = s.jwt_token,
        request = request,
        refreshToken = s.refresh_token,
        onTokenRefreshed = ::persistRefreshedSession,
      )
    }

  suspend fun modifyLiveOrder(request: SmartApiModifyOrderRequest): Result<SmartApiOrderActionData> =
    withContext(Dispatchers.IO) {
      val s = readRawSettings()
      smartApiAdapter.modifyOrder(
        apiKey = s.api_key,
        jwtToken = s.jwt_token,
        request = request,
        refreshToken = s.refresh_token,
        onTokenRefreshed = ::persistRefreshedSession,
      )
    }

  suspend fun cancelLiveOrder(variety: String, orderId: String): Result<SmartApiOrderActionData> =
    withContext(Dispatchers.IO) {
      val s = readRawSettings()
      smartApiAdapter.cancelOrder(
        apiKey = s.api_key,
        jwtToken = s.jwt_token,
        variety = variety,
        orderId = orderId,
        refreshToken = s.refresh_token,
        onTokenRefreshed = ::persistRefreshedSession,
      )
    }

  suspend fun createGttRule(request: SmartApiGttCreateRequest): Result<Long> =
    withContext(Dispatchers.IO) {
      val s = readRawSettings()
      smartApiAdapter.createGttRule(
        apiKey = s.api_key,
        jwtToken = s.jwt_token,
        request = request,
        refreshToken = s.refresh_token,
        onTokenRefreshed = ::persistRefreshedSession,
      )
    }

  suspend fun checkOrderDetails(uniqueOrderId: String): Result<SmartApiOrderBookItem?> =
    withContext(Dispatchers.IO) {
      val s = readRawSettings()
      smartApiAdapter.getIndividualOrderStatus(
        apiKey = s.api_key,
        jwtToken = s.jwt_token,
        uniqueOrderId = uniqueOrderId,
        refreshToken = s.refresh_token,
        onTokenRefreshed = ::persistRefreshedSession,
      )
    }
}
