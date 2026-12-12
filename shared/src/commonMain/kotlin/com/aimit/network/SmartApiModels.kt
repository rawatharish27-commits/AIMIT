package com.aimit.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

@Serializable
data class SmartApiLoginRequest(
  val clientcode: String,
  val password: String,
  val totp: String,
)

@Serializable
data class SmartApiLoginResponse(
  val status: Boolean = false,
  val message: String = "",
  val errorcode: String = "",
  val data: SmartApiSessionData? = null,
)

@Serializable
data class SmartApiSessionData(
  val jwtToken: String = "",
  val refreshToken: String = "",
  val feedToken: String = "",
)

@Serializable
data class SmartApiInstrumentDto(
  val token: String = "",
  val symbol: String = "",
  val name: String = "",
  val expiry: String = "",
  val strike: String = "-1",
  val lotsize: String = "1",
  val instrumenttype: String = "",
  val exch_seg: String = "",
  val tick_size: String = "0.05",
)

@Serializable
data class SmartApiHistoricalRequest(
  val exchange: String,
  val symboltoken: String,
  val interval: String,
  val fromdate: String,
  val todate: String,
)

@Serializable
data class SmartApiHistoricalResponse(
  val status: Boolean = false,
  val message: String = "",
  val errorcode: String = "",
  val data: List<List<JsonPrimitive>> = emptyList(),
)
