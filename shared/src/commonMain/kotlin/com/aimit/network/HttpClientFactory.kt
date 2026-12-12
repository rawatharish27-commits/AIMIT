package com.aimit.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

expect fun createPlatformHttpClientEngine(): HttpClientEngine

val SmartApiJson = Json {
  ignoreUnknownKeys = true
  isLenient = true
  coerceInputValues = true
}

fun createSmartApiHttpClient(
  engine: HttpClientEngine = createPlatformHttpClientEngine()
): HttpClient {
  return HttpClient(engine) {
    install(ContentNegotiation) { json(SmartApiJson) }
    install(WebSockets)
    install(HttpTimeout) {
      connectTimeoutMillis = 20_000L
      socketTimeoutMillis = 90_000L
      requestTimeoutMillis = 90_000L
    }
  }
}
