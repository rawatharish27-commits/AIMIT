package com.aimit.network

import com.aimit.db.currentTimeMillis
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.header
import io.ktor.http.encodeURLParameter
import io.ktor.websocket.Frame
import io.ktor.websocket.readBytes
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

data class MarketDepthLevel(
  val flag: Int,
  val quantity: Long,
  val price: Double,
  val orders: Int,
)

data class LiveMarketTick(
  val token: String,
  val exchangeType: Int,
  val subscriptionMode: Int,
  val sequenceNumber: Long,
  val exchangeTimestampMs: Long,
  val lastTradedPrice: Double,
  val lastTradedQty: Long = 0L,
  val averageTradedPrice: Double = 0.0,
  val volumeForDay: Long = 0L,
  val totalBuyQty: Double = 0.0,
  val totalSellQty: Double = 0.0,
  val dayOpen: Double = 0.0,
  val dayHigh: Double = 0.0,
  val dayLow: Double = 0.0,
  val prevClose: Double = 0.0,
  val lastTradedTimestampMs: Long = 0L,
  val openInterest: Long = 0L,
  val upperCircuit: Double = 0.0,
  val lowerCircuit: Double = 0.0,
  val week52High: Double = 0.0,
  val week52Low: Double = 0.0,
  val bestFiveBuy: List<MarketDepthLevel> = emptyList(),
  val bestFiveSell: List<MarketDepthLevel> = emptyList(),
)

sealed interface WebSocketFeedEvent {
  data object Connecting : WebSocketFeedEvent

  data object Connected : WebSocketFeedEvent

  data class Tick(val tick: LiveMarketTick) : WebSocketFeedEvent

  data class HeartbeatAck(val timestampMs: Long) : WebSocketFeedEvent

  data class Reconnecting(val attempt: Int, val reason: String?) : WebSocketFeedEvent

  data class Disconnected(val reason: String? = null) : WebSocketFeedEvent
}

@Serializable
private data class WsSubscriptionRequest(
  val correlationID: String,
  val action: Int,
  val params: WsSubscriptionParams,
)

@Serializable
private data class WsSubscriptionParams(
  val mode: Int,
  val tokenList: List<WsTokenGroup>,
)

@Serializable
private data class WsTokenGroup(
  val exchangeType: Int,
  val tokens: List<String>,
)

class SmartApiWebSocketAdapter(
  private val httpClient: HttpClient = createSmartApiHttpClient(),
) {
  companion object {
    const val WS_ENDPOINT = "wss://smartapisocket.angelone.in/smart-stream"
    const val MODE_LTP = 1
    const val MODE_QUOTE = 2
    const val MODE_SNAP_QUOTE = 3
    private const val ACTION_SUBSCRIBE = 1
    private const val ACTION_UNSUBSCRIBE = 0
    private const val HEARTBEAT_INTERVAL_MS = 25_000L

    fun exchangeSegmentToType(exchangeSegment: String): Int =
      when (exchangeSegment.trim().uppercase()) {
        "NSE", "NSE_CM" -> 1
        "NFO", "NSE_FO" -> 2
        "BSE", "BSE_CM" -> 3
        "BFO", "BSE_FO" -> 4
        "MCX", "MCX_FO" -> 5
        "NCX", "NCX_FO" -> 7
        "CDS", "CDE_FO" -> 13
        else -> 1
      }

    fun buildSubscribePayload(
      exchangeSegment: String,
      token: String,
      mode: Int = MODE_SNAP_QUOTE,
      action: Int = ACTION_SUBSCRIBE,
    ): String {
      return buildMultiSubscribePayload(
        tokensByExchange = mapOf(exchangeSegment to listOf(token.trim())),
        mode = mode,
        action = action,
      )
    }

    fun buildMultiSubscribePayload(
      tokensByExchange: Map<String, List<String>>,
      mode: Int = MODE_SNAP_QUOTE,
      action: Int = ACTION_SUBSCRIBE,
    ): String {
      val groups =
        tokensByExchange.entries
          .filter { it.value.isNotEmpty() }
          .map { (seg, tokens) ->
            WsTokenGroup(
              exchangeType = exchangeSegmentToType(seg),
              tokens = tokens.map { it.trim() }.distinct(),
            )
          }
      val firstTok = groups.firstOrNull()?.tokens?.firstOrNull().orEmpty()
      val request =
        WsSubscriptionRequest(
          correlationID = "aimit_${firstTok.take(10)}",
          action = action,
          params =
            WsSubscriptionParams(
              mode = mode,
              tokenList = groups,
            ),
        )
      return SmartApiJson.encodeToString(request)
    }

    fun parseBinaryPacket(bytes: ByteArray): LiveMarketTick? {
      if (bytes.size < 51) return null

      val mode = bytes[0].toInt() and 0xFF
      val exchangeType = bytes[1].toInt() and 0xFF
      val rawToken = bytes.copyOfRange(2, 27)
      val token =
        rawToken
          .takeWhile { it != 0.toByte() }
          .toByteArray()
          .decodeToString()
          .trim()

      if (token.isEmpty()) return null

      val sequenceNumber = readInt64LE(bytes, 27)
      val rawTs = readInt64LE(bytes, 35)
      val exchangeTimestampMs = if (rawTs > 0L) rawTs else currentTimeMillis()
      val divisor = if (exchangeType == 13) 10_000_000.0 else 100.0
      val ltp = readInt64LE(bytes, 43) / divisor
      if (ltp <= 0.0) return null

      if (mode >= MODE_QUOTE && bytes.size >= 123) {
        val lastTradedQty = readInt64LE(bytes, 51)
        val atp = readInt64LE(bytes, 59) / divisor
        val volume = readInt64LE(bytes, 67)
        val totalBuyQty = readFloat64LE(bytes, 75)
        val totalSellQty = readFloat64LE(bytes, 83)
        val dayOpen = readInt64LE(bytes, 91) / divisor
        val dayHigh = readInt64LE(bytes, 99) / divisor
        val dayLow = readInt64LE(bytes, 107) / divisor
        val prevClose = readInt64LE(bytes, 115) / divisor

        // Snap Quote Mode 3 = 379 bytes (Best 5 Buy/Sell Depth + OI + Circuit Limits + 52W H/L)
        if (mode >= MODE_SNAP_QUOTE && bytes.size >= 379) {
          val lastTradedTs = readInt64LE(bytes, 123)
          val openInterest = readInt64LE(bytes, 131)
          // bytes 139..146: OI change % (dummy/unused in SmartAPI v2)
          val buyLevels = ArrayList<MarketDepthLevel>(5)
          val sellLevels = ArrayList<MarketDepthLevel>(5)
          for (idx in 0 until 10) {
            val baseOffset = 147 + idx * 20
            val flag = readUInt16LE(bytes, baseOffset)
            val qty = readInt64LE(bytes, baseOffset + 2)
            val price = readInt64LE(bytes, baseOffset + 10) / divisor
            val orders = readUInt16LE(bytes, baseOffset + 18)
            val entry = MarketDepthLevel(flag = flag, quantity = qty, price = price, orders = orders)
            if (idx < 5) buyLevels.add(entry) else sellLevels.add(entry)
          }
          val upperCircuit = readInt64LE(bytes, 347) / divisor
          val lowerCircuit = readInt64LE(bytes, 355) / divisor
          val week52High = readInt64LE(bytes, 363) / divisor
          val week52Low = readInt64LE(bytes, 371) / divisor

          return LiveMarketTick(
            token = token,
            exchangeType = exchangeType,
            subscriptionMode = mode,
            sequenceNumber = sequenceNumber,
            exchangeTimestampMs = exchangeTimestampMs,
            lastTradedPrice = ltp,
            lastTradedQty = lastTradedQty,
            averageTradedPrice = atp,
            volumeForDay = volume,
            totalBuyQty = totalBuyQty,
            totalSellQty = totalSellQty,
            dayOpen = dayOpen,
            dayHigh = dayHigh,
            dayLow = dayLow,
            prevClose = prevClose,
            lastTradedTimestampMs = lastTradedTs,
            openInterest = openInterest,
            upperCircuit = upperCircuit,
            lowerCircuit = lowerCircuit,
            week52High = week52High,
            week52Low = week52Low,
            bestFiveBuy = buyLevels,
            bestFiveSell = sellLevels,
          )
        }

        return LiveMarketTick(
          token = token,
          exchangeType = exchangeType,
          subscriptionMode = mode,
          sequenceNumber = sequenceNumber,
          exchangeTimestampMs = exchangeTimestampMs,
          lastTradedPrice = ltp,
          lastTradedQty = lastTradedQty,
          averageTradedPrice = atp,
          volumeForDay = volume,
          totalBuyQty = totalBuyQty,
          totalSellQty = totalSellQty,
          dayOpen = dayOpen,
          dayHigh = dayHigh,
          dayLow = dayLow,
          prevClose = prevClose,
        )
      }

      return LiveMarketTick(
        token = token,
        exchangeType = exchangeType,
        subscriptionMode = mode,
        sequenceNumber = sequenceNumber,
        exchangeTimestampMs = exchangeTimestampMs,
        lastTradedPrice = ltp,
      )
    }

    private fun readUInt16LE(bytes: ByteArray, offset: Int): Int {
      return (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun readInt64LE(bytes: ByteArray, offset: Int): Long {
      var result = 0L
      for (i in 0 until 8) {
        result = result or ((bytes[offset + i].toLong() and 0xFFL) shl (8 * i))
      }
      return result
    }

    private fun readFloat64LE(bytes: ByteArray, offset: Int): Double {
      val bits = readInt64LE(bytes, offset)
      return Double.fromBits(bits)
    }
  }

  fun streamInstrument(
    apiKey: String,
    clientCode: String,
    jwtToken: String,
    feedToken: String,
    exchangeSegment: String,
    token: String,
    mode: Int = MODE_SNAP_QUOTE,
    maxReconnectAttempts: Int = 12,
  ): Flow<WebSocketFeedEvent> =
    streamInstruments(
      apiKey = apiKey,
      clientCode = clientCode,
      jwtToken = jwtToken,
      feedToken = feedToken,
      tokensByExchange = mapOf(exchangeSegment to listOf(token)),
      mode = mode,
      maxReconnectAttempts = maxReconnectAttempts,
    )

  fun streamInstruments(
    apiKey: String,
    clientCode: String,
    jwtToken: String,
    feedToken: String,
    tokensByExchange: Map<String, List<String>>,
    mode: Int = MODE_SNAP_QUOTE,
    maxReconnectAttempts: Int = 20,
  ): Flow<WebSocketFeedEvent> = channelFlow {
    if (apiKey.isBlank() || clientCode.isBlank() || feedToken.isBlank()) {
      send(
        WebSocketFeedEvent.Disconnected(
          "Missing Angel One API Key, Client Code, or Feed Token. Authenticate first."
        )
      )
      return@channelFlow
    }

    val cleanedTokens =
      tokensByExchange
        .mapValues { (_, list) -> list.map { it.trim() }.filter { it.isNotEmpty() }.distinct() }
        .filterValues { it.isNotEmpty() }

    if (cleanedTokens.isEmpty()) {
      send(WebSocketFeedEvent.Disconnected("No tokens specified for WebSocket subscription."))
      return@channelFlow
    }

    val url =
      "$WS_ENDPOINT?clientCode=${clientCode.trim().encodeURLParameter()}" +
        "&feedToken=${feedToken.trim().encodeURLParameter()}" +
        "&apiKey=${apiKey.trim().encodeURLParameter()}"

    var attempt = 0
    while (isActive) {
      if (attempt == 0) {
        send(WebSocketFeedEvent.Connecting)
      } else {
        val backoffMs = (2_000L * attempt).coerceAtMost(10_000L)
        send(WebSocketFeedEvent.Reconnecting(attempt, "Reconnecting in ${backoffMs / 1000}s..."))
        delay(backoffMs)
      }

      var shouldRetry = false
      var lastReason: String? = null

      try {
        httpClient.webSocket(
          urlString = url,
          request = {
            if (jwtToken.isNotBlank()) {
              header("Authorization", SmartApiRestAdapter.formatBearerHeader(jwtToken))
            }
            header("x-api-key", apiKey.trim())
            header("x-client-code", clientCode.trim())
            header("x-feed-token", feedToken.trim())
          },
        ) {
          attempt = 0
          send(WebSocketFeedEvent.Connected)
          send(
            Frame.Text(
              buildMultiSubscribePayload(
                tokensByExchange = cleanedTokens,
                mode = mode,
                action = ACTION_SUBSCRIBE,
              )
            )
          )

          val heartbeatJob =
            launch {
              while (isActive) {
                delay(HEARTBEAT_INTERVAL_MS)
                send(Frame.Text("ping"))
              }
            }

          try {
            for (frame in incoming) {
              when (frame) {
                is Frame.Binary -> {
                  val tick = parseBinaryPacket(frame.readBytes())
                  if (tick != null) {
                    send(WebSocketFeedEvent.Tick(tick))
                  }
                }
                is Frame.Text -> {
                  val text = frame.readText()
                  if (text.equals("pong", ignoreCase = true)) {
                    send(WebSocketFeedEvent.HeartbeatAck(currentTimeMillis()))
                  }
                }
                else -> Unit
              }
            }
            lastReason = "WebSocket stream closed by Angel One."
            shouldRetry = attempt < maxReconnectAttempts
          } finally {
            heartbeatJob.cancel()
            runCatching {
              send(
                Frame.Text(
                  buildMultiSubscribePayload(
                    tokensByExchange = cleanedTokens,
                    mode = mode,
                    action = ACTION_UNSUBSCRIBE,
                  )
                )
              )
            }
          }
        }
      } catch (c: CancellationException) {
        throw c
      } catch (t: Throwable) {
        lastReason = t.message ?: "WebSocket connection failed."
        shouldRetry = attempt < maxReconnectAttempts
      }

      if (!shouldRetry) {
        send(WebSocketFeedEvent.Disconnected(lastReason))
        break
      }
      attempt++
    }
  }
}
