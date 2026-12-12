package com.aimit.smc

import com.aimit.db.currentTimeMillis
import com.aimit.domain.model.CandlePoint
import kotlin.math.abs
import kotlin.math.roundToInt

class LiquidityAgent(
  private val equalLevelToleranceRatio: Double = 0.0008, // 0.08%
  private val swingLookback: Int = 2,
) : SmcAgent {
  override val name: String = "LiquidityAgent"

  override fun analyze(
    token: String,
    timeframe: String,
    candles: List<CandlePoint>,
  ): List<AgentResultItem> {
    if (candles.size < swingLookback * 2 + 3) return emptyList()

    val now = currentTimeMillis()
    val results = mutableListOf<AgentResultItem>()

    val swingHighs = mutableListOf<Pair<Int, CandlePoint>>()
    val swingLows = mutableListOf<Pair<Int, CandlePoint>>()

    for (i in swingLookback until (candles.size - swingLookback)) {
      if (isSwingHigh(candles, i)) swingHighs.add(i to candles[i])
      if (isSwingLow(candles, i)) swingLows.add(i to candles[i])
    }

    // Detect Equal Highs (BSL) and sweeps
    for (idx in 1 until swingHighs.size) {
      val prev = swingHighs[idx - 1]
      val curr = swingHighs[idx]
      val diffRatio = abs(curr.second.high - prev.second.high) / curr.second.high.coerceAtLeast(1.0)
      if (diffRatio <= equalLevelToleranceRatio) {
        val level = (prev.second.high + curr.second.high) / 2.0
        val swept =
          (curr.first + 1 until candles.size).any { j ->
            candles[j].high > level && candles[j].close < level
          }
        val status = if (swept) ZoneStatus.MITIGATED else ZoneStatus.ACTIVE
        val direction = if (swept) SmcDirection.BEARISH else SmcDirection.NEUTRAL
        val summary =
          if (swept) "BSL Sweep at ${format2(level)} (bearish rejection)"
          else "Equal Highs BSL pool resting at ${format2(level)}"

        results.add(
          AgentResultItem(
            resultId = "${name}_${token}_${timeframe}_BSL_${curr.second.timestampMs}",
            agentName = name,
            token = token,
            timeframe = timeframe,
            zoneType = SmcZoneType.BSL,
            direction = direction,
            priceLevel = level,
            zoneHigh = maxOf(prev.second.high, curr.second.high),
            zoneLow = minOf(prev.second.high, curr.second.high),
            confidence = if (swept) 0.78 else 0.65,
            status = status,
            candleTimestampMs = curr.second.timestampMs,
            summary = summary,
            createdAt = now,
          )
        )
      }
    }

    // Detect Equal Lows (SSL) and sweeps
    for (idx in 1 until swingLows.size) {
      val prev = swingLows[idx - 1]
      val curr = swingLows[idx]
      val diffRatio = abs(curr.second.low - prev.second.low) / curr.second.low.coerceAtLeast(1.0)
      if (diffRatio <= equalLevelToleranceRatio) {
        val level = (prev.second.low + curr.second.low) / 2.0
        val swept =
          (curr.first + 1 until candles.size).any { j ->
            candles[j].low < level && candles[j].close > level
          }
        val status = if (swept) ZoneStatus.MITIGATED else ZoneStatus.ACTIVE
        val direction = if (swept) SmcDirection.BULLISH else SmcDirection.NEUTRAL
        val summary =
          if (swept) "SSL Sweep at ${format2(level)} (bullish reclaim)"
          else "Equal Lows SSL pool resting at ${format2(level)}"

        results.add(
          AgentResultItem(
            resultId = "${name}_${token}_${timeframe}_SSL_${curr.second.timestampMs}",
            agentName = name,
            token = token,
            timeframe = timeframe,
            zoneType = SmcZoneType.SSL,
            direction = direction,
            priceLevel = level,
            zoneHigh = maxOf(prev.second.low, curr.second.low),
            zoneLow = minOf(prev.second.low, curr.second.low),
            confidence = if (swept) 0.78 else 0.65,
            status = status,
            candleTimestampMs = curr.second.timestampMs,
            summary = summary,
            createdAt = now,
          )
        )
      }
    }

    // Check most recent swing sweep even without equal highs/lows
    val latestCandle = candles.last()
    swingHighs.lastOrNull { it.first < candles.lastIndex }?.let { (_, swingHigh) ->
      if (latestCandle.high > swingHigh.high && latestCandle.close < swingHigh.high) {
        results.add(
          AgentResultItem(
            resultId = "${name}_${token}_${timeframe}_BSL_SWEEP_${latestCandle.timestampMs}",
            agentName = name,
            token = token,
            timeframe = timeframe,
            zoneType = SmcZoneType.BSL,
            direction = SmcDirection.BEARISH,
            priceLevel = swingHigh.high,
            zoneHigh = latestCandle.high,
            zoneLow = swingHigh.high,
            confidence = 0.80,
            status = ZoneStatus.ACTIVE,
            candleTimestampMs = latestCandle.timestampMs,
            summary = "Bearish BSL Sweep above ${format2(swingHigh.high)}",
            createdAt = now,
          )
        )
      }
    }

    swingLows.lastOrNull { it.first < candles.lastIndex }?.let { (_, swingLow) ->
      if (latestCandle.low < swingLow.low && latestCandle.close > swingLow.low) {
        results.add(
          AgentResultItem(
            resultId = "${name}_${token}_${timeframe}_SSL_SWEEP_${latestCandle.timestampMs}",
            agentName = name,
            token = token,
            timeframe = timeframe,
            zoneType = SmcZoneType.SSL,
            direction = SmcDirection.BULLISH,
            priceLevel = swingLow.low,
            zoneHigh = swingLow.low,
            zoneLow = latestCandle.low,
            confidence = 0.80,
            status = ZoneStatus.ACTIVE,
            candleTimestampMs = latestCandle.timestampMs,
            summary = "Bullish SSL Sweep below ${format2(swingLow.low)}",
            createdAt = now,
          )
        )
      }
    }

    val (trapType, trapLevel) = TechnicalIndicatorEngine.detectTrapAndSlHunt(candles)
    if (trapType != TrapType.NONE && trapLevel != null) {
      val trapDir =
        if (trapType == TrapType.BEAR_TRAP) SmcDirection.BULLISH else SmcDirection.BEARISH
      results.add(
        AgentResultItem(
          resultId = "${name}_${token}_${timeframe}_TRAP_${latestCandle.timestampMs}",
          agentName = name,
          token = token,
          timeframe = timeframe,
          zoneType = SmcZoneType.TRAP_HUNT,
          direction = trapDir,
          priceLevel = trapLevel,
          zoneHigh = maxOf(trapLevel, latestCandle.high),
          zoneLow = minOf(trapLevel, latestCandle.low),
          confidence = 0.84,
          status = ZoneStatus.ACTIVE,
          candleTimestampMs = latestCandle.timestampMs,
          summary = "${trapType.label} near ${format2(trapLevel)}",
          createdAt = now,
        )
      )
    }

    return results.distinctBy { it.resultId }.sortedByDescending { it.candleTimestampMs }.take(22)
  }

  private fun isSwingHigh(candles: List<CandlePoint>, idx: Int): Boolean {
    val candidate = candles[idx].high
    for (offset in 1..swingLookback) {
      if (candidate <= candles[idx - offset].high) return false
      if (candidate < candles[idx + offset].high) return false
    }
    return true
  }

  private fun isSwingLow(candles: List<CandlePoint>, idx: Int): Boolean {
    val candidate = candles[idx].low
    for (offset in 1..swingLookback) {
      if (candidate >= candles[idx - offset].low) return false
      if (candidate > candles[idx + offset].low) return false
    }
    return true
  }

  private fun format2(v: Double): String {
    val rounded = (v * 100.0).roundToInt() / 100.0
    val whole = rounded.toLong()
    val frac = abs(((rounded - whole) * 100.0).roundToInt()).toString().padStart(2, '0')
    return "$whole.$frac"
  }
}
