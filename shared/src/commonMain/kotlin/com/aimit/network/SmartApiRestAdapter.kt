package com.aimit.network

import com.aimit.db.currentTimeMillis
import com.aimit.domain.model.CandlePoint
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

class SmartApiException(
  message: String,
  val errorCode: String = "",
  val httpStatus: Int = 0,
) : Exception(message)

class SmartApiRestAdapter(
  private val httpClient: HttpClient = createSmartApiHttpClient(),
  val rateLimiter: SmartApiRateLimiter = SmartApiRateLimiter(),
) {
  val rateLimiterState: StateFlow<RateLimiterSnapshot> = rateLimiter.snapshot
  @kotlin.concurrent.Volatile
  var lastDetectedPublicIp: String? = null
    private set

  companion object {
    const val BASE_URL = "https://apiconnect.angelone.in"

    // Auth & User
    const val LOGIN_PATH = "/rest/auth/angelbroking/user/v1/loginByPassword"
    const val GENERATE_TOKENS_PATH = "/rest/auth/angelbroking/jwt/v1/generateTokens"
    const val GET_PROFILE_PATH = "/rest/secure/angelbroking/user/v1/getProfile"
    const val LOGOUT_PATH = "/rest/secure/angelbroking/user/v1/logout"
    const val GET_RMS_PATH = "/rest/secure/angelbroking/user/v1/getRMS"

    // Historical & Market Data
    const val HISTORICAL_CANDLE_PATH = "/rest/secure/angelbroking/historical/v1/getCandleData"
    const val HISTORICAL_OI_PATH = "/rest/secure/angelbroking/historical/v1/getOIData"
    const val SEARCH_SCRIP_PATH = "/rest/secure/angelbroking/order/v1/searchScrip"
    const val GET_LTP_PATH = "/rest/secure/angelbroking/order/v1/getLtpData"
    const val MARKET_QUOTE_PATH = "/rest/secure/angelbroking/market/v1/quote/"

    // Orders & Books
    const val PLACE_ORDER_PATH = "/rest/secure/angelbroking/order/v1/placeOrder"
    const val MODIFY_ORDER_PATH = "/rest/secure/angelbroking/order/v1/modifyOrder"
    const val CANCEL_ORDER_PATH = "/rest/secure/angelbroking/order/v1/cancelOrder"
    const val ORDER_BOOK_PATH = "/rest/secure/angelbroking/order/v1/getOrderBook"
    const val TRADE_BOOK_PATH = "/rest/secure/angelbroking/order/v1/getTradeBook"
    const val ORDER_DETAILS_PATH = "/rest/secure/angelbroking/order/v1/details"

    // Margin & Brokerage
    const val ESTIMATE_CHARGES_PATH = "/rest/secure/angelbroking/brokerage/v1/estimateCharges"
    const val MARGIN_BATCH_PATH = "/rest/secure/angelbroking/margin/v1/batch"

    // Portfolio & Positions
    const val GET_HOLDING_PATH = "/rest/secure/angelbroking/portfolio/v1/getHolding"
    const val GET_ALL_HOLDING_PATH = "/rest/secure/angelbroking/portfolio/v1/getAllHolding"
    const val GET_POSITION_PATH = "/rest/secure/angelbroking/order/v1/getPosition"
    const val CONVERT_POSITION_PATH = "/rest/secure/angelbroking/order/v1/convertPosition"

    // GTT Rules
    const val GTT_CREATE_PATH = "/rest/secure/angelbroking/gtt/v1/createRule"
    const val GTT_CANCEL_PATH = "/rest/secure/angelbroking/gtt/v1/cancelRule"
    const val GTT_LIST_PATH = "/rest/secure/angelbroking/gtt/v1/ruleList"

    const val SCRIP_MASTER_URL =
      "https://margincalculator.angelbroking.com/OpenAPI_File/files/OpenAPIScripMaster.json"

    private const val MILLIS_PER_DAY = 86_400_000L
    private val IPV4_REGEX = Regex("""\b\d{1,3}(?:\.\d{1,3}){3}\b""")

    fun recommendedDaysBackForTimeframe(timeframe: String, deepFiveYearMode: Boolean = true): Int =
      when (timeframe.lowercase()) {
        "1d" -> 1825 // Full 5 years daily history
        "1h" -> if (deepFiveYearMode) 1825 else 365
        "30m", "15m" -> if (deepFiveYearMode) 180 else 60
        "10m", "5m" -> if (deepFiveYearMode) 90 else 20
        "3m", "1m" -> if (deepFiveYearMode) 30 else 10
        else -> 90
      }

    fun mapTimeframeToSmartApiInterval(timeframe: String): String =
      when (timeframe.lowercase()) {
        "1m" -> "ONE_MINUTE"
        "3m" -> "THREE_MINUTE"
        "5m" -> "FIVE_MINUTE"
        "10m" -> "TEN_MINUTE"
        "15m" -> "FIFTEEN_MINUTE"
        "30m" -> "THIRTY_MINUTE"
        "1h" -> "ONE_HOUR"
        "1d" -> "ONE_DAY"
        else -> "FIVE_MINUTE"
      }

    fun maxDaysPerChunkForInterval(interval: String): Int =
      when (interval.uppercase()) {
        "ONE_MINUTE" -> 30
        "THREE_MINUTE" -> 60
        "FIVE_MINUTE", "TEN_MINUTE" -> 100
        "FIFTEEN_MINUTE", "THIRTY_MINUTE" -> 200
        "ONE_HOUR" -> 400
        "ONE_DAY" -> 2000
        else -> 90
      }

    fun formatBearerHeader(jwtToken: String): String {
      val trimmed = jwtToken.trim()
      return if (trimmed.startsWith("Bearer ", ignoreCase = true)) trimmed else "Bearer $trimmed"
    }

    fun stripBearerPrefix(jwtToken: String): String {
      val trimmed = jwtToken.trim()
      return if (trimmed.startsWith("Bearer ", ignoreCase = true)) trimmed.substring(7).trim()
      else trimmed
    }

    private fun isTokenExpiredError(errorCode: String, message: String): Boolean {
      val code = errorCode.trim().uppercase()
      return code == "AG8001" ||
        code == "AG8002" ||
        code == "AG8003" ||
        code == "AB8050" ||
        code == "AB8051" ||
        message.contains("invalid token", ignoreCase = true) ||
        message.contains("token expired", ignoreCase = true)
    }

    private fun isRateLimitError(httpStatus: Int, errorCode: String, message: String): Boolean {
      return httpStatus == 403 ||
        httpStatus == 429 ||
        errorCode.equals("AB1004", ignoreCase = true) ||
        message.contains("exceeding access rate", ignoreCase = true) ||
        message.contains("rate limit", ignoreCase = true)
    }
  }

  suspend fun ensurePublicIpDetected(): String {
    lastDetectedPublicIp?.let { return it }
    return try {
      val resp = httpClient.get("https://api.ipify.org")
      val ip = resp.bodyAsText().trim()
      if (IPV4_REGEX.matches(ip)) {
        lastDetectedPublicIp = ip
        ip
      } else {
        "106.193.147.98"
      }
    } catch (_: Throwable) {
      lastDetectedPublicIp ?: "106.193.147.98"
    }
  }

  private fun HttpRequestBuilder.applySmartApiHeaders(
    apiKey: String,
    jwtToken: String? = null,
    publicIpOverride: String? = null,
  ) {
    val publicIp = publicIpOverride?.takeIf { it.isNotBlank() } ?: lastDetectedPublicIp ?: "106.193.147.98"
    header(HttpHeaders.Accept, ContentType.Application.Json.toString())
    header("X-UserType", "USER")
    header("X-SourceID", "WEB")
    header("X-ClientLocalIP", "192.168.1.1")
    header("X-ClientPublicIP", publicIp)
    header("X-MACAddress", "fe80::216e:6507:4b9c:904")
    header("X-PrivateKey", apiKey.trim())
    if (!jwtToken.isNullOrBlank()) {
      header(HttpHeaders.Authorization, formatBearerHeader(jwtToken))
    }
  }

  private inline fun <reified T> decodeSmartApiEnvelope(
    rawBody: String,
    httpStatus: Int,
  ): Pair<T?, Triple<Boolean, String, String>> {
    val element = SmartApiJson.parseToJsonElement(rawBody)
    val obj = element as? JsonObject
      ?: throw SmartApiException("Unexpected non-object response from Angel One (HTTP $httpStatus)", httpStatus = httpStatus)

    val ok =
      (obj["status"]?.jsonPrimitive?.booleanOrNull
        ?: obj["success"]?.jsonPrimitive?.booleanOrNull) == true
    val code =
      obj["errorcode"]?.jsonPrimitive?.contentOrNull
        ?: obj["errorCode"]?.jsonPrimitive?.contentOrNull
        ?: ""
    val msg = obj["message"]?.jsonPrimitive?.contentOrNull ?: ""

    if (!ok) {
      return null to Triple(false, code, msg)
    }

    // Sanitize "data": "" so kotlinx.serialization never crashes expecting '{' or '['
    val dataEl = obj["data"]
    val sanitizedObj =
      if (dataEl is JsonPrimitive && dataEl.isString && dataEl.content.isBlank()) {
        JsonObject(obj.toMutableMap().apply { put("data", JsonNull) })
      } else {
        obj
      }
    val decoded = SmartApiJson.decodeFromJsonElement<T>(sanitizedObj)
    return decoded to Triple(true, code, msg)
  }

  private fun formatFriendlyApiError(code: String, msg: String, httpStatus: Int): SmartApiException {
    val normalizedCode = code.trim().uppercase()
    if (normalizedCode == "AG7002" || msg.contains("not a registered IP", ignoreCase = true)) {
      val ipFromMsg = IPV4_REGEX.find(msg)?.value
      if (!ipFromMsg.isNullOrBlank()) {
        lastDetectedPublicIp = ipFromMsg
      }
      val ipDisplay = ipFromMsg ?: lastDetectedPublicIp ?: "current network IP"
      return SmartApiException(
        message =
          "Angel One Static IP Required (AG7002): IP $ipDisplay is not registered in your Angel One SmartAPI App. Register $ipDisplay in smartapi.angelone.in -> My Apps -> Static IP, or use Paper Mode.",
        errorCode = "AG7002",
        httpStatus = httpStatus,
      )
    }
    return SmartApiException(
      message = msg.ifBlank { "SmartAPI error (${code.ifBlank { "unknown" }})" },
      errorCode = code,
      httpStatus = httpStatus,
    )
  }

  private suspend inline fun <reified T> executeWithPolicy(
    bucket: SmartApiRateBucket,
    apiKey: String,
    jwtToken: String,
    refreshToken: String = "",
    noinline onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
    crossinline errorExtractor: (T) -> Triple<Boolean, String, String>,
    crossinline call: suspend (activeJwt: String) -> HttpResponse,
  ): T {
    var activeJwt = jwtToken
    var refreshedOnce = false
    var attempt = 0

    while (true) {
      val response = rateLimiter.throttle(bucket) { call(activeJwt) }
      val statusCode = response.status.value

      if (statusCode == HttpStatusCode.Unauthorized.value && !refreshedOnce && refreshToken.isNotBlank()) {
        refreshedOnce = true
        val refreshed = generateTokens(apiKey = apiKey, jwtToken = activeJwt, refreshToken = refreshToken).getOrNull()
        if (refreshed != null && refreshed.jwtToken.isNotBlank()) {
          activeJwt = refreshed.jwtToken
          onTokenRefreshed?.invoke(refreshed)
          continue
        }
      }

      if (isRateLimitError(statusCode, "", "")) {
        rateLimiter.recordRateLimitHit()
        if (attempt < 2) {
          attempt++
          delay(1000L * (1 shl attempt))
          continue
        }
        val rawBody = response.bodyAsText()
        throw SmartApiException(
          message = "SmartAPI Rate Limit (HTTP $statusCode): ${rawBody.take(160)}",
          httpStatus = statusCode,
        )
      }

      val rawBody = response.bodyAsText()
      if (!response.status.isSuccess()) {
        // Even on 4xx/5xx, Angel One may return JSON error envelope
        val maybeErr =
          runCatching { decodeSmartApiEnvelope<T>(rawBody, statusCode).second }.getOrNull()
        if (maybeErr != null && !maybeErr.first && (maybeErr.second.isNotBlank() || maybeErr.third.isNotBlank())) {
          throw formatFriendlyApiError(maybeErr.second, maybeErr.third, statusCode)
        }
        throw SmartApiException(
          message = "Angel One SmartAPI HTTP $statusCode: ${rawBody.take(180)}",
          httpStatus = statusCode,
        )
      }

      val (decoded, envelope) = decodeSmartApiEnvelope<T>(rawBody, statusCode)
      val (ok, code, msg) = if (decoded != null) errorExtractor(decoded) else envelope

      if (!ok || decoded == null) {
        if (isTokenExpiredError(code, msg) && !refreshedOnce && refreshToken.isNotBlank()) {
          refreshedOnce = true
          val refreshed = generateTokens(apiKey = apiKey, jwtToken = activeJwt, refreshToken = refreshToken).getOrNull()
          if (refreshed != null && refreshed.jwtToken.isNotBlank()) {
            activeJwt = refreshed.jwtToken
            onTokenRefreshed?.invoke(refreshed)
            continue
          }
        }
        if (isRateLimitError(statusCode, code, msg)) {
          rateLimiter.recordRateLimitHit()
          if (attempt < 2) {
            attempt++
            delay(1000L * (1 shl attempt))
            continue
          }
        }
        throw formatFriendlyApiError(code, msg, statusCode)
      }
      return decoded
    }
  }

  // --- 1. Authentication, JWT & Bearer Token Lifecycle ---

  suspend fun login(
    apiKey: String,
    clientCode: String,
    pin: String,
    totp: String,
  ): Result<SmartApiSessionData> = runCatchingApi {
    require(apiKey.isNotBlank()) { "Angel One API Key is required." }
    require(clientCode.isNotBlank()) { "Angel One Client Code is required." }
    require(pin.isNotBlank()) { "Angel One Trading PIN is required." }
    require(totp.length == 6 && totp.all { it.isDigit() }) {
      "Valid 6-digit TOTP is required."
    }

    val httpResponse =
      rateLimiter.throttle(SmartApiRateBucket.AUTH) {
        httpClient.post("$BASE_URL$LOGIN_PATH") {
          contentType(ContentType.Application.Json)
          applySmartApiHeaders(apiKey = apiKey)
          setBody(
            SmartApiLoginRequest(
              clientcode = clientCode.trim().uppercase(),
              password = pin.trim(),
              totp = totp.trim(),
            )
          )
        }
      }

    val rawLoginBody = httpResponse.bodyAsText()
    if (!httpResponse.status.isSuccess()) {
      throw SmartApiException(
        message = "Angel One Login HTTP ${httpResponse.status.value}: ${rawLoginBody.take(180)}",
        httpStatus = httpResponse.status.value,
      )
    }

    val (response, envelope) =
      decodeSmartApiEnvelope<SmartApiLoginResponse>(rawLoginBody, httpResponse.status.value)
    val session = response?.data
    if (response == null || !envelope.first || session == null || session.jwtToken.isBlank()) {
      val code = envelope.second.uppercase()
      val msg = envelope.third
      val friendlyMsg =
        when {
          code == "AG7002" || msg.contains("not a registered IP", ignoreCase = true) ->
            formatFriendlyApiError(code, msg, httpResponse.status.value).message ?: msg
          code == "AB1009" || msg.contains("totp", ignoreCase = true) ->
            "Invalid TOTP (AB1009). Enter correct Base32 TOTP secret or fresh 6-digit Authenticator code."
          code == "AB1000" || code == "AB1004" || msg.contains("password", ignoreCase = true) ->
            "Invalid Client Code or MPIN ($code). Check your Angel One User ID and MPIN."
          code == "AB1001" || msg.contains("apikey", ignoreCase = true) ->
            "Invalid SmartAPI Key (AB1001). Check your key from smartapi.angelone.in."
          code == "AB1008" ->
            "Account is blocked/dormant. Please activate your Angel One account."
          msg.isNotBlank() -> msg
          else -> "Angel One login failed (code: ${code.ifBlank { "unknown" }})."
        }
      throw SmartApiException(
        message = friendlyMsg,
        errorCode = envelope.second,
        httpStatus = httpResponse.status.value,
      )
    }
    session
  }

  suspend fun generateTokens(
    apiKey: String,
    jwtToken: String,
    refreshToken: String,
  ): Result<SmartApiSessionData> = runCatchingApi {
    require(apiKey.isNotBlank()) { "API Key required." }
    require(refreshToken.isNotBlank()) { "Refresh token missing. Please re-authenticate." }

    val httpResponse =
      rateLimiter.throttle(SmartApiRateBucket.AUTH) {
        httpClient.post("$BASE_URL$GENERATE_TOKENS_PATH") {
          contentType(ContentType.Application.Json)
          applySmartApiHeaders(apiKey = apiKey, jwtToken = jwtToken)
          setBody(SmartApiRefreshTokenRequest(refreshToken = refreshToken.trim()))
        }
      }

    val raw = httpResponse.bodyAsText()
    if (!httpResponse.status.isSuccess()) {
      throw SmartApiException(
        message = "JWT Refresh HTTP ${httpResponse.status.value}: ${raw.take(160)}",
        httpStatus = httpResponse.status.value,
      )
    }

    val (response, envelope) =
      decodeSmartApiEnvelope<SmartApiLoginResponse>(raw, httpResponse.status.value)
    val session = response?.data
    if (response == null || !envelope.first || session == null || session.jwtToken.isBlank()) {
      throw formatFriendlyApiError(envelope.second, envelope.third.ifBlank { "JWT refresh failed." }, httpResponse.status.value)
    }
    session
  }

  suspend fun getProfile(
    apiKey: String,
    jwtToken: String,
    refreshToken: String = "",
    onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
  ): Result<SmartApiProfileData> = runCatchingApi {
    require(jwtToken.isNotBlank()) { "JWT session token missing." }
    val resp =
      executeWithPolicy<SmartApiProfileResponse>(
        bucket = SmartApiRateBucket.PORTFOLIO_BOOKS,
        apiKey = apiKey,
        jwtToken = jwtToken,
        refreshToken = refreshToken,
        onTokenRefreshed = onTokenRefreshed,
        errorExtractor = { Triple(it.status, it.errorcode, it.message) },
      ) { activeJwt ->
        httpClient.get("$BASE_URL$GET_PROFILE_PATH") {
          applySmartApiHeaders(apiKey = apiKey, jwtToken = activeJwt)
        }
      }
    resp.data ?: throw SmartApiException("Empty profile payload from Angel One.")
  }

  suspend fun logout(
    apiKey: String,
    jwtToken: String,
    clientCode: String,
  ): Result<Boolean> = runCatchingApi {
    require(jwtToken.isNotBlank()) { "No active JWT session." }
    val resp =
      executeWithPolicy<SmartApiGenericResponse>(
        bucket = SmartApiRateBucket.AUTH,
        apiKey = apiKey,
        jwtToken = jwtToken,
        errorExtractor = { Triple(it.status, it.errorcode, it.message) },
      ) { activeJwt ->
        httpClient.post("$BASE_URL$LOGOUT_PATH") {
          contentType(ContentType.Application.Json)
          applySmartApiHeaders(apiKey = apiKey, jwtToken = activeJwt)
          setBody(SmartApiLogoutRequest(clientcode = clientCode.trim().uppercase()))
        }
      }
    resp.status
  }

  // --- 2. Instrument Master & Scrip Search ---

  @OptIn(io.ktor.utils.io.InternalAPI::class)
  suspend fun fetchInstrumentMaster(
    maxLimit: Int = 250_000,
  ): Result<List<SmartApiInstrumentDto>> = runCatchingApi {
    val httpResponse =
      httpClient.get(SCRIP_MASTER_URL) {
        header(HttpHeaders.Accept, ContentType.Application.Json.toString())
      }
    if (!httpResponse.status.isSuccess()) {
      throw SmartApiException(
        message = "Instrument Master HTTP ${httpResponse.status.value}",
        httpStatus = httpResponse.status.value,
      )
    }

    val bodyText = httpResponse.bodyAsText()
    val results = ArrayList<SmartApiInstrumentDto>(minOf(maxLimit, 16_000))
    val sb = StringBuilder()
    var inObject = false
    var inString = false
    var escaped = false
    var braceDepth = 0

    for (ch in bodyText) {
      if (!inObject) {
        if (ch == '{') {
          inObject = true
          inString = false
          escaped = false
          braceDepth = 1
          sb.clear()
          sb.append(ch)
        }
        continue
      }

      sb.append(ch)
      if (escaped) {
        escaped = false
        continue
      }
      if (ch == '\\' && inString) {
        escaped = true
        continue
      }
      if (ch == '"') {
        inString = !inString
        continue
      }
      if (!inString) {
        if (ch == '{') {
          braceDepth++
        } else if (ch == '}') {
          braceDepth--
          if (braceDepth == 0) {
            inObject = false
            val objStr = sb.toString()
            sb.clear()
            try {
              val dto = SmartApiJson.decodeFromString<SmartApiInstrumentDto>(objStr)
              if (isTrackedMasterInstrument(dto) && dto.token.isNotBlank() && dto.symbol.isNotBlank()) {
                results.add(dto)
                if (results.size >= maxLimit) break
              }
            } catch (_: Throwable) {
              // Skip malformed single item
            }
          }
        }
      }
    }
    results
  }

  private fun isTrackedMasterInstrument(dto: SmartApiInstrumentDto): Boolean {
    val seg = dto.exch_seg.trim().uppercase()
    val instType = dto.instrumenttype.trim().uppercase()
    val nameUpper = dto.name.trim().uppercase()
    val symUpper = dto.symbol.trim().uppercase()

    val isTrackedEqOrIndex =
      (seg == "NSE" && (symUpper.endsWith("-EQ") || instType.isBlank() || instType == "AMXIDX" || instType == "INDEX")) ||
        (seg == "BSE" && (instType.isBlank() || instType == "AMXIDX" || instType == "INDEX" || nameUpper in setOf("SENSEX", "BANKEX", "SENSEX50")))

    val isTrackedMcx =
      seg == "MCX" && (instType == "FUTCOM" || instType == "OPTFUT")

    val isTrackedNfo =
      seg == "NFO" && (
        instType == "FUTIDX" ||
          instType == "FUTSTK" ||
          (instType == "OPTIDX" && nameUpper in setOf("NIFTY", "BANKNIFTY", "FINNIFTY", "MIDCPNIFTY", "NIFTYNXT50")) ||
          instType == "OPTSTK"
        )

    val isTrackedBfo =
      seg == "BFO" && (
        instType == "FUTIDX" ||
          instType == "FUTSTK" ||
          instType == "OPTIDX" ||
          instType == "OPTSTK"
        )

    return isTrackedEqOrIndex || isTrackedMcx || isTrackedNfo || isTrackedBfo
  }

  suspend fun searchScrip(
    apiKey: String,
    jwtToken: String,
    exchange: String,
    query: String,
    refreshToken: String = "",
    onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
  ): Result<List<SmartApiSearchScripItem>> = runCatchingApi {
    require(jwtToken.isNotBlank()) { "JWT token missing." }
    val resp =
      executeWithPolicy<SmartApiSearchScripResponse>(
        bucket = SmartApiRateBucket.MARKET_QUOTE,
        apiKey = apiKey,
        jwtToken = jwtToken,
        refreshToken = refreshToken,
        onTokenRefreshed = onTokenRefreshed,
        errorExtractor = { Triple(it.status, it.errorcode, it.message) },
      ) { activeJwt ->
        httpClient.post("$BASE_URL$SEARCH_SCRIP_PATH") {
          contentType(ContentType.Application.Json)
          applySmartApiHeaders(apiKey = apiKey, jwtToken = activeJwt)
          setBody(
            SmartApiSearchScripRequest(
              exchange = exchange.trim().uppercase(),
              searchscrip = query.trim(),
            )
          )
        }
      }
    resp.data
  }

  // --- 3. Historical Data & Open Interest ---

  suspend fun fetchHistoricalCandles(
    apiKey: String,
    jwtToken: String,
    exchange: String,
    symbolToken: String,
    interval: String = "FIVE_MINUTE",
    fromDate: String,
    toDate: String,
    refreshToken: String = "",
    onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
  ): Result<List<CandlePoint>> = runCatchingApi {
    require(jwtToken.isNotBlank()) { "JWT session token missing. Please authenticate first." }
    require(symbolToken.isNotBlank()) { "Symbol token is required." }

    val response =
      executeWithPolicy<SmartApiHistoricalResponse>(
        bucket = SmartApiRateBucket.HISTORICAL,
        apiKey = apiKey,
        jwtToken = jwtToken,
        refreshToken = refreshToken,
        onTokenRefreshed = onTokenRefreshed,
        errorExtractor = { Triple(it.status, it.errorcode, it.message) },
      ) { activeJwt ->
        httpClient.post("$BASE_URL$HISTORICAL_CANDLE_PATH") {
          contentType(ContentType.Application.Json)
          applySmartApiHeaders(apiKey = apiKey, jwtToken = activeJwt)
          setBody(
            SmartApiHistoricalRequest(
              exchange = exchange.trim(),
              symboltoken = symbolToken.trim(),
              interval = interval,
              fromdate = fromDate,
              todate = toDate,
            )
          )
        }
      }

    response.data
      .mapNotNull { row ->
        if (row.size < 6) return@mapNotNull null
        val timestampIso = row[0].content
        val open = row[1].doubleOrNull ?: return@mapNotNull null
        val high = row[2].doubleOrNull ?: return@mapNotNull null
        val low = row[3].doubleOrNull ?: return@mapNotNull null
        val close = row[4].doubleOrNull ?: return@mapNotNull null
        val volume = row[5].longOrNull ?: row[5].doubleOrNull?.toLong() ?: 0L
        CandlePoint(
          timestampMs = IstDateTimeUtil.parseSmartApiTimestampToEpochMillis(timestampIso),
          open = open,
          high = high,
          low = low,
          close = close,
          volume = volume,
        )
      }
      .sortedBy { it.timestampMs }
  }

  /**
   * Fetches multi-day historical data automatically split into SmartAPI-compliant
   * day chunks (e.g. 30d for 1m, 100d for 5m, 200d for 15m/30m, 400d for 1h, 2000d for 1d)
   * paced through the HISTORICAL rate limiter (max 3 req/sec).
   */
  suspend fun fetchHistoricalCandlesChunked(
    apiKey: String,
    jwtToken: String,
    exchange: String,
    symbolToken: String,
    interval: String,
    totalDaysBack: Int,
    nowMillis: Long = currentTimeMillis(),
    refreshToken: String = "",
    onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
  ): Result<List<CandlePoint>> = runCatchingApi {
    val maxChunkDays = maxDaysPerChunkForInterval(interval)
    val startMillis = nowMillis - totalDaysBack.coerceAtLeast(1).toLong() * MILLIS_PER_DAY
    val merged = LinkedHashMap<Long, CandlePoint>()

    var chunkStart = startMillis
    while (chunkStart < nowMillis) {
      val chunkEnd = minOf(chunkStart + maxChunkDays.toLong() * MILLIS_PER_DAY, nowMillis)
      val fromStr = IstDateTimeUtil.formatIstForSmartApi(chunkStart)
      val toStr = IstDateTimeUtil.formatIstForSmartApi(chunkEnd)
      val chunkCandles =
        fetchHistoricalCandles(
          apiKey = apiKey,
          jwtToken = jwtToken,
          exchange = exchange,
          symbolToken = symbolToken,
          interval = interval,
          fromDate = fromStr,
          toDate = toStr,
          refreshToken = refreshToken,
          onTokenRefreshed = onTokenRefreshed,
        ).getOrThrow()

      chunkCandles.forEach { merged[it.timestampMs] = it }
      if (chunkEnd >= nowMillis) break
      chunkStart = chunkEnd + 60_000L
    }

    merged.values.sortedBy { it.timestampMs }
  }

  suspend fun fetchOpenInterestData(
    apiKey: String,
    jwtToken: String,
    exchange: String,
    symbolToken: String,
    interval: String,
    fromDate: String,
    toDate: String,
    refreshToken: String = "",
    onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
  ): Result<List<SmartApiOiPointDto>> = runCatchingApi {
    require(jwtToken.isNotBlank()) { "JWT token missing." }
    val resp =
      executeWithPolicy<SmartApiOiResponse>(
        bucket = SmartApiRateBucket.HISTORICAL,
        apiKey = apiKey,
        jwtToken = jwtToken,
        refreshToken = refreshToken,
        onTokenRefreshed = onTokenRefreshed,
        errorExtractor = { Triple(it.status, it.errorcode, it.message) },
      ) { activeJwt ->
        httpClient.post("$BASE_URL$HISTORICAL_OI_PATH") {
          contentType(ContentType.Application.Json)
          applySmartApiHeaders(apiKey = apiKey, jwtToken = activeJwt)
          setBody(
            SmartApiHistoricalRequest(
              exchange = exchange.trim(),
              symboltoken = symbolToken.trim(),
              interval = interval,
              fromdate = fromDate,
              todate = toDate,
            )
          )
        }
      }
    resp.data
  }

  // --- 4. Market Data Quotes & LTP ---

  suspend fun fetchLtpData(
    apiKey: String,
    jwtToken: String,
    exchange: String,
    tradingSymbol: String,
    symbolToken: String,
    refreshToken: String = "",
    onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
  ): Result<SmartApiLtpData> = runCatchingApi {
    require(jwtToken.isNotBlank()) { "JWT token missing." }
    val resp =
      executeWithPolicy<SmartApiLtpResponse>(
        bucket = SmartApiRateBucket.MARKET_QUOTE,
        apiKey = apiKey,
        jwtToken = jwtToken,
        refreshToken = refreshToken,
        onTokenRefreshed = onTokenRefreshed,
        errorExtractor = { Triple(it.status, it.errorcode, it.message) },
      ) { activeJwt ->
        httpClient.post("$BASE_URL$GET_LTP_PATH") {
          contentType(ContentType.Application.Json)
          applySmartApiHeaders(apiKey = apiKey, jwtToken = activeJwt)
          setBody(
            SmartApiLtpRequest(
              exchange = exchange.trim(),
              tradingsymbol = tradingSymbol.trim(),
              symboltoken = symbolToken.trim(),
            )
          )
        }
      }
    resp.data ?: throw SmartApiException("Empty LTP payload.")
  }

  suspend fun fetchMarketQuote(
    apiKey: String,
    jwtToken: String,
    mode: String = "FULL",
    exchangeTokens: Map<String, List<String>>,
    refreshToken: String = "",
    onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
  ): Result<List<SmartApiMarketQuoteItem>> = runCatchingApi {
    require(jwtToken.isNotBlank()) { "JWT token missing." }
    val resp =
      executeWithPolicy<SmartApiMarketQuoteResponse>(
        bucket = SmartApiRateBucket.MARKET_QUOTE,
        apiKey = apiKey,
        jwtToken = jwtToken,
        refreshToken = refreshToken,
        onTokenRefreshed = onTokenRefreshed,
        errorExtractor = { Triple(it.status, it.errorcode, it.message) },
      ) { activeJwt ->
        httpClient.post("$BASE_URL$MARKET_QUOTE_PATH") {
          contentType(ContentType.Application.Json)
          applySmartApiHeaders(apiKey = apiKey, jwtToken = activeJwt)
          setBody(SmartApiMarketQuoteRequest(mode = mode.uppercase(), exchangeTokens = exchangeTokens))
        }
      }
    resp.data?.fetched ?: emptyList()
  }

  // --- 5. Order Execution, Books, Charges & Margin ---

  suspend fun placeOrder(
    apiKey: String,
    jwtToken: String,
    request: SmartApiPlaceOrderRequest,
    refreshToken: String = "",
    onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
  ): Result<SmartApiOrderActionData> = runCatchingApi {
    require(jwtToken.isNotBlank()) { "JWT token missing. Authenticate before placing live orders." }
    val resp =
      executeWithPolicy<SmartApiOrderActionResponse>(
        bucket = SmartApiRateBucket.ORDER_EXEC,
        apiKey = apiKey,
        jwtToken = jwtToken,
        refreshToken = refreshToken,
        onTokenRefreshed = onTokenRefreshed,
        errorExtractor = { Triple(it.status, it.errorcode, it.message) },
      ) { activeJwt ->
        httpClient.post("$BASE_URL$PLACE_ORDER_PATH") {
          contentType(ContentType.Application.Json)
          applySmartApiHeaders(apiKey = apiKey, jwtToken = activeJwt)
          setBody(request)
        }
      }
    resp.data ?: throw SmartApiException("Order accepted with empty order data.")
  }

  suspend fun modifyOrder(
    apiKey: String,
    jwtToken: String,
    request: SmartApiModifyOrderRequest,
    refreshToken: String = "",
    onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
  ): Result<SmartApiOrderActionData> = runCatchingApi {
    require(jwtToken.isNotBlank()) { "JWT token missing." }
    val resp =
      executeWithPolicy<SmartApiOrderActionResponse>(
        bucket = SmartApiRateBucket.ORDER_EXEC,
        apiKey = apiKey,
        jwtToken = jwtToken,
        refreshToken = refreshToken,
        onTokenRefreshed = onTokenRefreshed,
        errorExtractor = { Triple(it.status, it.errorcode, it.message) },
      ) { activeJwt ->
        httpClient.post("$BASE_URL$MODIFY_ORDER_PATH") {
          contentType(ContentType.Application.Json)
          applySmartApiHeaders(apiKey = apiKey, jwtToken = activeJwt)
          setBody(request)
        }
      }
    resp.data ?: throw SmartApiException("Empty modify order response.")
  }

  suspend fun cancelOrder(
    apiKey: String,
    jwtToken: String,
    variety: String,
    orderId: String,
    refreshToken: String = "",
    onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
  ): Result<SmartApiOrderActionData> = runCatchingApi {
    require(jwtToken.isNotBlank()) { "JWT token missing." }
    val resp =
      executeWithPolicy<SmartApiOrderActionResponse>(
        bucket = SmartApiRateBucket.ORDER_EXEC,
        apiKey = apiKey,
        jwtToken = jwtToken,
        refreshToken = refreshToken,
        onTokenRefreshed = onTokenRefreshed,
        errorExtractor = { Triple(it.status, it.errorcode, it.message) },
      ) { activeJwt ->
        httpClient.post("$BASE_URL$CANCEL_ORDER_PATH") {
          contentType(ContentType.Application.Json)
          applySmartApiHeaders(apiKey = apiKey, jwtToken = activeJwt)
          setBody(SmartApiCancelOrderRequest(variety = variety, orderid = orderId))
        }
      }
    resp.data ?: throw SmartApiException("Empty cancel order response.")
  }

  suspend fun getOrderBook(
    apiKey: String,
    jwtToken: String,
    refreshToken: String = "",
    onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
  ): Result<List<SmartApiOrderBookItem>> = runCatchingApi {
    require(jwtToken.isNotBlank()) { "JWT token missing." }
    val resp =
      executeWithPolicy<SmartApiOrderBookResponse>(
        bucket = SmartApiRateBucket.PORTFOLIO_BOOKS,
        apiKey = apiKey,
        jwtToken = jwtToken,
        refreshToken = refreshToken,
        onTokenRefreshed = onTokenRefreshed,
        errorExtractor = { Triple(it.status, it.errorcode, it.message) },
      ) { activeJwt ->
        httpClient.get("$BASE_URL$ORDER_BOOK_PATH") {
          applySmartApiHeaders(apiKey = apiKey, jwtToken = activeJwt)
        }
      }
    resp.data ?: emptyList()
  }

  suspend fun getTradeBook(
    apiKey: String,
    jwtToken: String,
    refreshToken: String = "",
    onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
  ): Result<List<SmartApiTradeBookItem>> = runCatchingApi {
    require(jwtToken.isNotBlank()) { "JWT token missing." }
    val resp =
      executeWithPolicy<SmartApiTradeBookResponse>(
        bucket = SmartApiRateBucket.PORTFOLIO_BOOKS,
        apiKey = apiKey,
        jwtToken = jwtToken,
        refreshToken = refreshToken,
        onTokenRefreshed = onTokenRefreshed,
        errorExtractor = { Triple(it.status, it.errorcode, it.message) },
      ) { activeJwt ->
        httpClient.get("$BASE_URL$TRADE_BOOK_PATH") {
          applySmartApiHeaders(apiKey = apiKey, jwtToken = activeJwt)
        }
      }
    resp.data ?: emptyList()
  }

  suspend fun getIndividualOrderStatus(
    apiKey: String,
    jwtToken: String,
    uniqueOrderId: String,
    refreshToken: String = "",
    onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
  ): Result<SmartApiOrderBookItem?> = runCatchingApi {
    require(jwtToken.isNotBlank()) { "JWT token missing." }
    val resp =
      executeWithPolicy<SmartApiIndividualOrderResponse>(
        bucket = SmartApiRateBucket.ORDER_STATUS,
        apiKey = apiKey,
        jwtToken = jwtToken,
        refreshToken = refreshToken,
        onTokenRefreshed = onTokenRefreshed,
        errorExtractor = { Triple(it.status, it.errorcode, it.message) },
      ) { activeJwt ->
        httpClient.get("$BASE_URL$ORDER_DETAILS_PATH/${uniqueOrderId.trim()}") {
          applySmartApiHeaders(apiKey = apiKey, jwtToken = activeJwt)
        }
      }
    resp.data
  }

  suspend fun estimateCharges(
    apiKey: String,
    jwtToken: String,
    request: SmartApiEstimateChargesRequest,
    refreshToken: String = "",
    onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
  ): Result<SmartApiChargesSummary?> = runCatchingApi {
    require(jwtToken.isNotBlank()) { "JWT token missing." }
    val resp =
      executeWithPolicy<SmartApiEstimateChargesResponse>(
        bucket = SmartApiRateBucket.MARKET_QUOTE,
        apiKey = apiKey,
        jwtToken = jwtToken,
        refreshToken = refreshToken,
        onTokenRefreshed = onTokenRefreshed,
        errorExtractor = { Triple(it.status, it.errorcode, it.message) },
      ) { activeJwt ->
        httpClient.post("$BASE_URL$ESTIMATE_CHARGES_PATH") {
          contentType(ContentType.Application.Json)
          applySmartApiHeaders(apiKey = apiKey, jwtToken = activeJwt)
          setBody(request)
        }
      }
    resp.data?.summary
  }

  suspend fun getMarginRequirement(
    apiKey: String,
    jwtToken: String,
    request: SmartApiMarginBatchRequest,
    refreshToken: String = "",
    onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
  ): Result<Double> = runCatchingApi {
    require(jwtToken.isNotBlank()) { "JWT token missing." }
    val resp =
      executeWithPolicy<SmartApiMarginBatchResponse>(
        bucket = SmartApiRateBucket.MARKET_QUOTE,
        apiKey = apiKey,
        jwtToken = jwtToken,
        refreshToken = refreshToken,
        onTokenRefreshed = onTokenRefreshed,
        errorExtractor = { Triple(it.status, it.errorcode, it.message) },
      ) { activeJwt ->
        httpClient.post("$BASE_URL$MARGIN_BATCH_PATH") {
          contentType(ContentType.Application.Json)
          applySmartApiHeaders(apiKey = apiKey, jwtToken = activeJwt)
          setBody(request)
        }
      }
    resp.data?.totalMarginRequired ?: 0.0
  }

  // --- 6. Portfolio, RMS Funds, Holdings & Positions ---

  suspend fun getRmsLimits(
    apiKey: String,
    jwtToken: String,
    refreshToken: String = "",
    onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
  ): Result<SmartApiRmsData> = runCatchingApi {
    require(jwtToken.isNotBlank()) { "JWT token missing." }
    val resp =
      executeWithPolicy<SmartApiRmsResponse>(
        bucket = SmartApiRateBucket.PORTFOLIO_BOOKS,
        apiKey = apiKey,
        jwtToken = jwtToken,
        refreshToken = refreshToken,
        onTokenRefreshed = onTokenRefreshed,
        errorExtractor = { Triple(it.status, it.errorcode, it.message) },
      ) { activeJwt ->
        httpClient.get("$BASE_URL$GET_RMS_PATH") {
          applySmartApiHeaders(apiKey = apiKey, jwtToken = activeJwt)
        }
      }
    resp.data ?: SmartApiRmsData()
  }

  suspend fun getAllHoldings(
    apiKey: String,
    jwtToken: String,
    refreshToken: String = "",
    onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
  ): Result<SmartApiAllHoldingData> = runCatchingApi {
    require(jwtToken.isNotBlank()) { "JWT token missing." }
    val resp =
      executeWithPolicy<SmartApiAllHoldingResponse>(
        bucket = SmartApiRateBucket.PORTFOLIO_BOOKS,
        apiKey = apiKey,
        jwtToken = jwtToken,
        refreshToken = refreshToken,
        onTokenRefreshed = onTokenRefreshed,
        errorExtractor = { Triple(it.status, it.errorcode, it.message) },
      ) { activeJwt ->
        httpClient.get("$BASE_URL$GET_ALL_HOLDING_PATH") {
          applySmartApiHeaders(apiKey = apiKey, jwtToken = activeJwt)
        }
      }
    resp.data ?: SmartApiAllHoldingData()
  }

  suspend fun getHoldings(
    apiKey: String,
    jwtToken: String,
    refreshToken: String = "",
    onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
  ): Result<List<SmartApiHoldingItem>> = runCatchingApi {
    require(jwtToken.isNotBlank()) { "JWT token missing." }
    val resp =
      executeWithPolicy<SmartApiHoldingListResponse>(
        bucket = SmartApiRateBucket.PORTFOLIO_BOOKS,
        apiKey = apiKey,
        jwtToken = jwtToken,
        refreshToken = refreshToken,
        onTokenRefreshed = onTokenRefreshed,
        errorExtractor = { Triple(it.status, it.errorcode, it.message) },
      ) { activeJwt ->
        httpClient.get("$BASE_URL$GET_HOLDING_PATH") {
          applySmartApiHeaders(apiKey = apiKey, jwtToken = activeJwt)
        }
      }
    resp.data ?: emptyList()
  }

  suspend fun getPositions(
    apiKey: String,
    jwtToken: String,
    refreshToken: String = "",
    onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
  ): Result<List<SmartApiPositionItem>> = runCatchingApi {
    require(jwtToken.isNotBlank()) { "JWT token missing." }
    val resp =
      executeWithPolicy<SmartApiPositionResponse>(
        bucket = SmartApiRateBucket.PORTFOLIO_BOOKS,
        apiKey = apiKey,
        jwtToken = jwtToken,
        refreshToken = refreshToken,
        onTokenRefreshed = onTokenRefreshed,
        errorExtractor = { Triple(it.status, it.errorcode, it.message) },
      ) { activeJwt ->
        httpClient.get("$BASE_URL$GET_POSITION_PATH") {
          applySmartApiHeaders(apiKey = apiKey, jwtToken = activeJwt)
        }
      }
    resp.data ?: emptyList()
  }

  suspend fun convertPosition(
    apiKey: String,
    jwtToken: String,
    request: SmartApiConvertPositionRequest,
    refreshToken: String = "",
    onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
  ): Result<Boolean> = runCatchingApi {
    require(jwtToken.isNotBlank()) { "JWT token missing." }
    val resp =
      executeWithPolicy<SmartApiGenericResponse>(
        bucket = SmartApiRateBucket.PORTFOLIO_BOOKS,
        apiKey = apiKey,
        jwtToken = jwtToken,
        refreshToken = refreshToken,
        onTokenRefreshed = onTokenRefreshed,
        errorExtractor = { Triple(it.status, it.errorcode, it.message) },
      ) { activeJwt ->
        httpClient.post("$BASE_URL$CONVERT_POSITION_PATH") {
          contentType(ContentType.Application.Json)
          applySmartApiHeaders(apiKey = apiKey, jwtToken = activeJwt)
          setBody(request)
        }
      }
    resp.status
  }

  // --- 7. GTT Rules ---

  suspend fun createGttRule(
    apiKey: String,
    jwtToken: String,
    request: SmartApiGttCreateRequest,
    refreshToken: String = "",
    onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
  ): Result<Long> = runCatchingApi {
    require(jwtToken.isNotBlank()) { "JWT token missing." }
    val resp =
      executeWithPolicy<SmartApiGttActionResponse>(
        bucket = SmartApiRateBucket.PORTFOLIO_BOOKS,
        apiKey = apiKey,
        jwtToken = jwtToken,
        refreshToken = refreshToken,
        onTokenRefreshed = onTokenRefreshed,
        errorExtractor = { Triple(it.status, it.errorcode, it.message) },
      ) { activeJwt ->
        httpClient.post("$BASE_URL$GTT_CREATE_PATH") {
          contentType(ContentType.Application.Json)
          applySmartApiHeaders(apiKey = apiKey, jwtToken = activeJwt)
          setBody(request)
        }
      }
    resp.data?.id ?: 0L
  }

  suspend fun getGttRuleList(
    apiKey: String,
    jwtToken: String,
    refreshToken: String = "",
    onTokenRefreshed: (suspend (SmartApiSessionData) -> Unit)? = null,
  ): Result<List<SmartApiGttRuleItem>> = runCatchingApi {
    require(jwtToken.isNotBlank()) { "JWT token missing." }
    val resp =
      executeWithPolicy<SmartApiGttRuleListResponse>(
        bucket = SmartApiRateBucket.PORTFOLIO_BOOKS,
        apiKey = apiKey,
        jwtToken = jwtToken,
        refreshToken = refreshToken,
        onTokenRefreshed = onTokenRefreshed,
        errorExtractor = { Triple(it.status, it.errorcode, it.message) },
      ) { activeJwt ->
        httpClient.post("$BASE_URL$GTT_LIST_PATH") {
          contentType(ContentType.Application.Json)
          applySmartApiHeaders(apiKey = apiKey, jwtToken = activeJwt)
          setBody(SmartApiGttRuleListRequest())
        }
      }
    resp.data ?: emptyList()
  }

  private inline fun <T> runCatchingApi(block: () -> T): Result<T> {
    return try {
      Result.success(block())
    } catch (c: CancellationException) {
      throw c
    } catch (t: Throwable) {
      Result.failure(t)
    }
  }
}
