package com.aimit.smc

import com.aimit.db.currentTimeMillis
import com.aimit.domain.model.CandlePoint
import kotlin.math.abs
import kotlin.math.roundToInt

class LiquidityAgent(
  private val equalLevelToleranceRatio: Double = 0.0008, // 0.08%
  private val swingLookback: Int = 5,
  private val sweepWindowBars: Int = 25,
) : SmcAgent {
  override val name: String = "LiquidityAgent"

  override fun analyze(
    token: String,
    timeframe: String,
    candles: List<CandlePoint>,
  ): List<AgentResultItem> {
    val effLookback = if (candles.size >= 20) swingLookback else minOf(swingLookback, 2)
    if (candles.size < effLookback * 2 + 3) return emptyList()

    val now = currentTimeMillis()
    val results = mutableListOf<AgentResultItem>()

    val swingHighs = mutableListOf<Pair<Int, CandlePoint>>()
    val swingLows = mutableListOf<Pair<Int, CandlePoint>>()

    for (i in effLookback until (candles.size - effLookback)) {
      if (isSwingHigh(candles, i, effLookback)) swingHighs.add(i to candles[i])
      if (isSwingLow(candles, i, effLookback)) swingLows.add(i to candles[i])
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
            confidence = if (swept) 0.80 else 0.65,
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
            confidence = if (swept) 0.80 else 0.65,
            status = status,
            candleTimestampMs = curr.second.timestampMs,
            summary = summary,
            createdAt = now,
          )
        )
      }
    }

    // Check recent sweeps within Python sweepWin (=25 bars) causally
    val lastIdx = candles.lastIndex
    val minSweepBar = (lastIdx - sweepWindowBars).coerceAtLeast(0)
    for (j in minSweepBar..lastIdx) {
      val bar = candles[j]
      val priorSwingHigh = swingHighs.lastOrNull { it.first + effLookback <= j }?.second
      if (priorSwingHigh != null && bar.high > priorSwingHigh.high && bar.close < priorSwingHigh.high) {
        results.add(
          AgentResultItem(
            resultId = "${name}_${token}_${timeframe}_BSL_SWEEP_${bar.timestampMs}",
            agentName = name,
            token = token,
            timeframe = timeframe,
            zoneType = SmcZoneType.BSL,
            direction = SmcDirection.BEARISH,
            priceLevel = priorSwingHigh.high,
            zoneHigh = bar.high,
            zoneLow = priorSwingHigh.high,
            confidence = 0.84,
            status = ZoneStatus.ACTIVE,
            candleTimestampMs = bar.timestampMs,
            summary = "Bearish BSL Sweep above ${format2(priorSwingHigh.high)} (swingLen=$effLookback)",
            createdAt = now,
          )
        )
      }
      val priorSwingLow = swingLows.lastOrNull { it.first + effLookback <= j }?.second
      if (priorSwingLow != null && bar.low < priorSwingLow.low && bar.close > priorSwingLow.low) {
        results.add(
          AgentResultItem(
            resultId = "${name}_${token}_${timeframe}_SSL_SWEEP_${bar.timestampMs}",
            agentName = name,
            token = token,
            timeframe = timeframe,
            zoneType = SmcZoneType.SSL,
            direction = SmcDirection.BULLISH,
            priceLevel = priorSwingLow.low,
            zoneHigh = priorSwingLow.low,
            zoneLow = bar.low,
            confidence = 0.84,
            status = ZoneStatus.ACTIVE,
            candleTimestampMs = bar.timestampMs,
            summary = "Bullish SSL Sweep below ${format2(priorSwingLow.low)} (swingLen=$effLookback)",
            createdAt = now,
          )
        )
      }
    }

    val latestCandle = candles.last()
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
          confidence = 0.85,
          status = ZoneStatus.ACTIVE,
          candleTimestampMs = latestCandle.timestampMs,
          summary = "${trapType.label} near ${format2(trapLevel)}",
          createdAt = now,
        )
      )
    }

    return results.distinctBy { it.resultId }.sortedByDescending { it.candleTimestampMs }.take(22)
  }

  private fun isSwingHigh(candles: List<CandlePoint>, idx: Int, lookback: Int): Boolean {
    val candidate = candles[idx].high
    for (offset in 1..lookback) {
      if (candidate <= candles[idx - offset].high) return false
      if (candidate < candles[idx + offset].high) return false
    }
    return true
  }

  private fun isSwingLow(candles: List<CandlePoint>, idx: Int, lookback: Int): Boolean {
    val candidate = candles[idx].low
    for (offset in 1..lookback) {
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
