package com.aimit.network

import com.aimit.domain.model.CandlePoint
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.utils.io.ByteReadChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

class SmartApiException(
  message: String,
  val errorCode: String = "",
) : Exception(message)

class SmartApiRestAdapter(
  private val httpClient: HttpClient = createSmartApiHttpClient(),
) {
  companion object {
    const val BASE_URL = "https://apiconnect.angelone.in"
    const val LOGIN_PATH = "/rest/auth/angelbroking/user/v1/loginByPassword"
    const val HISTORICAL_CANDLE_PATH = "/rest/secure/angelbroking/historical/v1/getCandleData"
    const val SCRIP_MASTER_URL =
      "https://margincalculator.angelbroking.com/OpenAPI_File/files/OpenAPIScripMaster.json"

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
  }

  suspend fun login(
    apiKey: String,
    clientCode: String,
    pin: String,
    totp: String,
  ): Result<SmartApiSessionData> {
    return runCatchingApi {
      require(apiKey.isNotBlank()) { "Angel One API Key is required." }
      require(clientCode.isNotBlank()) { "Angel One Client Code is required." }
      require(pin.isNotBlank()) { "Angel One Trading PIN is required." }
      require(totp.length == 6 && totp.all { it.isDigit() }) {
        "Valid 6-digit TOTP is required."
      }

      val httpResponse =
        httpClient.post("$BASE_URL$LOGIN_PATH") {
          contentType(ContentType.Application.Json)
          header(HttpHeaders.Accept, ContentType.Application.Json.toString())
          header("X-UserType", "USER")
          header("X-SourceID", "WEB")
          header("X-ClientLocalIP", "192.168.1.1")
          header("X-ClientPublicIP", "106.193.147.98")
          header("X-MACAddress", "fe80::216e:6507:4b9c:904")
          header("X-PrivateKey", apiKey.trim())
          setBody(
            SmartApiLoginRequest(
              clientcode = clientCode.trim().uppercase(),
              password = pin.trim(),
              totp = totp.trim(),
            )
          )
        }

      if (!httpResponse.status.isSuccess()) {
        val rawBody = httpResponse.bodyAsText()
        throw SmartApiException(
          message = "Angel One Login HTTP ${httpResponse.status.value}: ${rawBody.take(180)}"
        )
      }

      val response = httpResponse.body<SmartApiLoginResponse>()
      val session = response.data
      if (!response.status || session == null || session.jwtToken.isBlank()) {
        val code = response.errorcode.uppercase()
        val friendlyMsg =
          when {
            code == "AB1009" || response.message.contains("totp", ignoreCase = true) ->
              "Invalid TOTP (AB1009). Enter correct Base32 TOTP secret or enter the fresh 6-digit Authenticator code."
            code == "AB1000" || code == "AB1004" || response.message.contains("password", ignoreCase = true) ->
              "Invalid Client Code or MPIN (AB1000). Please check your Angel One User ID and MPIN."
            code == "AB1001" || response.message.contains("apikey", ignoreCase = true) ->
              "Invalid SmartAPI Key (AB1001). Check the API key from smartapi.angelone.in."
            code == "AB1008" ->
              "Account is blocked/dormant. Please activate your Angel One account."
            response.message.isNotBlank() -> response.message
            else -> "Angel One login failed (code: ${response.errorcode.ifBlank { "unknown" }})."
          }
        throw SmartApiException(
          message = friendlyMsg,
          errorCode = response.errorcode,
        )
      }
      session
    }
  }

  @OptIn(io.ktor.utils.io.InternalAPI::class)
  suspend fun fetchInstrumentMaster(
    maxLimit: Int = 3000,
  ): Result<List<SmartApiInstrumentDto>> {
    return runCatchingApi {
      val httpResponse =
        httpClient.get(SCRIP_MASTER_URL) {
          header(HttpHeaders.Accept, ContentType.Application.Json.toString())
        }
      if (!httpResponse.status.isSuccess()) {
        throw SmartApiException(
          message = "Instrument Master HTTP ${httpResponse.status.value}"
        )
      }

      val channel: ByteReadChannel = httpResponse.bodyAsChannel()
      val results = ArrayList<SmartApiInstrumentDto>(minOf(maxLimit, 500))
      val buffer = ByteArray(32 * 1024)
      val sb = StringBuilder()
      var inObject = false

      while (!channel.isClosedForRead && results.size < maxLimit) {
        val hasData = channel.awaitContent(1)
        if (!hasData) break
        val readBytes = channel.readBuffer.readAtMostTo(buffer, 0, buffer.size)
        if (readBytes <= 0) break
        val textChunk = buffer.decodeToString(0, readBytes)

        for (ch in textChunk) {
          if (ch == '{') {
            inObject = true
            sb.clear()
            sb.append(ch)
          } else if (ch == '}' && inObject) {
            sb.append(ch)
            inObject = false
            val objStr = sb.toString()
            sb.clear()
            try {
              val dto = SmartApiJson.decodeFromString<SmartApiInstrumentDto>(objStr)
              val seg = dto.exch_seg.trim().uppercase()
              // Keep active NSE/BSE and liquid index futures
              if (seg == "NSE" || seg == "BSE" || (seg == "NFO" && (dto.name.startsWith("NIFTY") || dto.name.startsWith("BANKNIFTY")))) {
                if (dto.token.isNotBlank() && dto.symbol.isNotBlank()) {
                  results.add(dto)
                  if (results.size >= maxLimit) break
                }
              }
            } catch (_: Throwable) {
              // Ignore single item malformed error
            }
          } else if (inObject) {
            sb.append(ch)
          }
        }
      }
      results
    }
  }

  suspend fun fetchHistoricalCandles(
    apiKey: String,
    jwtToken: String,
    exchange: String,
    symbolToken: String,
    interval: String = "FIVE_MINUTE",
    fromDate: String,
    toDate: String,
  ): Result<List<CandlePoint>> {
    return runCatchingApi {
      require(jwtToken.isNotBlank()) { "JWT session token missing. Please authenticate first." }
      require(symbolToken.isNotBlank()) { "Symbol token is required." }

      val bearer = if (jwtToken.startsWith("Bearer ", ignoreCase = true)) jwtToken else "Bearer $jwtToken"
      val httpResponse =
        httpClient.post("$BASE_URL$HISTORICAL_CANDLE_PATH") {
          contentType(ContentType.Application.Json)
          header(HttpHeaders.Accept, ContentType.Application.Json.toString())
          header(HttpHeaders.Authorization, bearer)
          header("X-UserType", "USER")
          header("X-SourceID", "WEB")
          header("X-ClientLocalIP", "192.168.1.1")
          header("X-ClientPublicIP", "106.193.147.98")
          header("X-MACAddress", "fe80::216e:6507:4b9c:904")
          header("X-PrivateKey", apiKey.trim())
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

      if (!httpResponse.status.isSuccess()) {
        val rawBody = httpResponse.bodyAsText()
        throw SmartApiException(
          message = "Historical Data HTTP ${httpResponse.status.value}: ${rawBody.take(180)}"
        )
      }

      val response = httpResponse.body<SmartApiHistoricalResponse>()
      if (!response.status) {
        throw SmartApiException(
          message = response.message.ifBlank { "Failed to fetch historical candles." },
          errorCode = response.errorcode,
        )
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
