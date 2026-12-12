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
)

sealed interface WebSocketFeedEvent {
  data object Connecting : WebSocketFeedEvent

  data object Connected : WebSocketFeedEvent

  data class Tick(val tick: LiveMarketTick) : WebSocketFeedEvent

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
    private const val MODE_QUOTE = 2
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
      mode: Int = MODE_QUOTE,
      action: Int = ACTION_SUBSCRIBE,
    ): String {
      val request =
        WsSubscriptionRequest(
          correlationID = "aimit_${token.take(10)}",
          action = action,
          params =
            WsSubscriptionParams(
              mode = mode,
              tokenList =
                listOf(
                  WsTokenGroup(
                    exchangeType = exchangeSegmentToType(exchangeSegment),
                    tokens = listOf(token.trim()),
                  )
                ),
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

      if (mode >= 2 && bytes.size >= 123) {
        return LiveMarketTick(
          token = token,
          exchangeType = exchangeType,
          subscriptionMode = mode,
          sequenceNumber = sequenceNumber,
          exchangeTimestampMs = exchangeTimestampMs,
          lastTradedPrice = ltp,
          lastTradedQty = readInt64LE(bytes, 51),
          averageTradedPrice = readInt64LE(bytes, 59) / divisor,
          volumeForDay = readInt64LE(bytes, 67),
          totalBuyQty = readFloat64LE(bytes, 75),
          totalSellQty = readFloat64LE(bytes, 83),
          dayOpen = readInt64LE(bytes, 91) / divisor,
          dayHigh = readInt64LE(bytes, 99) / divisor,
          dayLow = readInt64LE(bytes, 107) / divisor,
          prevClose = readInt64LE(bytes, 115) / divisor,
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
  ): Flow<WebSocketFeedEvent> = channelFlow {
    if (apiKey.isBlank() || clientCode.isBlank() || feedToken.isBlank()) {
      send(
        WebSocketFeedEvent.Disconnected(
          "Missing Angel One API Key, Client Code, or Feed Token. Authenticate first."
        )
      )
      return@channelFlow
    }

    send(WebSocketFeedEvent.Connecting)

    val url =
      "$WS_ENDPOINT?clientCode=${clientCode.trim().encodeURLParameter()}" +
        "&feedToken=${feedToken.trim().encodeURLParameter()}" +
        "&apiKey=${apiKey.trim().encodeURLParameter()}"

    try {
      httpClient.webSocket(
        urlString = url,
        request = {
          if (jwtToken.isNotBlank()) {
            val bearer =
              if (jwtToken.startsWith("Bearer ", ignoreCase = true)) jwtToken
              else "Bearer $jwtToken"
            header("Authorization", bearer)
          }
          header("x-api-key", apiKey.trim())
          header("x-client-code", clientCode.trim())
          header("x-feed-token", feedToken.trim())
        },
      ) {
        send(WebSocketFeedEvent.Connected)
        send(
          Frame.Text(
            buildSubscribePayload(
              exchangeSegment = exchangeSegment,
              token = token,
              mode = MODE_QUOTE,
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
                  // Expected SmartStream heartbeat ack
                }
              }
              else -> Unit
            }
          }
          send(WebSocketFeedEvent.Disconnected("WebSocket stream closed."))
        } finally {
          heartbeatJob.cancel()
          runCatching {
            send(
              Frame.Text(
                buildSubscribePayload(
                  exchangeSegment = exchangeSegment,
                  token = token,
                  mode = MODE_QUOTE,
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
      send(WebSocketFeedEvent.Disconnected(t.message ?: "WebSocket connection failed."))
    }
  }
}
