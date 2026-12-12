package com.aimit.smc

import com.aimit.domain.model.CandlePoint
import com.aimit.domain.model.ResearchSignalAction

enum class SmcDirection(val label: String) {
  BULLISH("BULLISH"),
  BEARISH("BEARISH"),
  NEUTRAL("NEUTRAL");

  companion object {
    fun fromStorage(raw: String): SmcDirection =
      entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NEUTRAL
  }
}

enum class SmcZoneType(val label: String) {
  BOS("BOS"),
  CHOCH("CHoCH"),
  BULLISH_FVG("Bull FVG"),
  BEARISH_FVG("Bear FVG"),
  BSL("BSL"),
  SSL("SSL"),
  BULLISH_OB("Bull OB"),
  BEARISH_OB("Bear OB"),
  REGIME("Regime"),
  ORDER_FLOW("Order Flow"),
  VWAP_BIAS("VWAP Bias");

  companion object {
    fun fromStorage(raw: String): SmcZoneType =
      entries.firstOrNull {
        it.name.equals(raw, ignoreCase = true) || it.label.equals(raw, ignoreCase = true)
      } ?: BOS
  }
}

enum class ZoneStatus(val label: String) {
  ACTIVE("ACTIVE"),
  MITIGATED("MITIGATED");

  companion object {
    fun fromStorage(raw: String): ZoneStatus =
      if (raw.equals("MITIGATED", ignoreCase = true)) MITIGATED else ACTIVE
  }
}

enum class MarketRegime(val label: String) {
  TRENDING_UP("Trending Up"),
  TRENDING_DOWN("Trending Down"),
  RANGING("Ranging"),
  HIGH_VOLATILITY("High Volatility");

  companion object {
    fun fromStorage(raw: String): MarketRegime =
      entries.firstOrNull {
        it.name.equals(raw, ignoreCase = true) || it.label.equals(raw, ignoreCase = true)
      } ?: RANGING
  }
}

data class AgentResultItem(
  val resultId: String,
  val agentName: String,
  val token: String,
  val timeframe: String,
  val zoneType: SmcZoneType,
  val direction: SmcDirection,
  val priceLevel: Double,
  val zoneHigh: Double,
  val zoneLow: Double,
  val confidence: Double,
  val status: ZoneStatus,
  val candleTimestampMs: Long,
  val summary: String,
  val createdAt: Long,
)

data class AgentVoteSummary(
  val agentName: String,
  val direction: SmcDirection,
  val confidence: Double,
  val weight: Double,
  val summary: String,
)

data class ResearchSignal(
  val signalId: String,
  val token: String,
  val symbol: String,
  val timeframe: String,
  val action: ResearchSignalAction,
  val confidencePct: Int,
  val bullishScore: Double,
  val bearishScore: Double,
  val regime: MarketRegime,
  val entryPrice: Double,
  val stopLoss: Double?,
  val targetPrice: Double?,
  val activeAgentsCount: Int,
  val conflictSummary: String,
  val rationale: String,
  val candleTimestampMs: Long,
  val createdAt: Long,
  val agentVotes: List<AgentVoteSummary> = emptyList(),
)

interface SmcAgent {
  val name: String

  fun analyze(
    token: String,
    timeframe: String,
    candles: List<CandlePoint>,
  ): List<AgentResultItem>
}
