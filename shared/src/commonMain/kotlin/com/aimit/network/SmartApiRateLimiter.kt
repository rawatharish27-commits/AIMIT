package com.aimit.network

import com.aimit.db.currentTimeMillis
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class SmartApiRateBucket(
  val label: String,
  val maxPerSecond: Int,
  val maxPerMinute: Int,
  val minSpacingMs: Long,
) {
  AUTH(label = "Auth / Token", maxPerSecond = 1, maxPerMinute = 20, minSpacingMs = 1000L),
  HISTORICAL(label = "Historical Data", maxPerSecond = 3, maxPerMinute = 180, minSpacingMs = 350L),
  ORDER_EXEC(label = "Order Execution", maxPerSecond = 8, maxPerMinute = 300, minSpacingMs = 125L),
  ORDER_STATUS(label = "Order Status", maxPerSecond = 10, maxPerMinute = 400, minSpacingMs = 100L),
  PORTFOLIO_BOOKS(label = "Portfolio / Books", maxPerSecond = 1, maxPerMinute = 60, minSpacingMs = 1000L),
  MARKET_QUOTE(label = "Market Quote / LTP", maxPerSecond = 1, maxPerMinute = 60, minSpacingMs = 1000L),
}

data class RateLimiterSnapshot(
  val totalRequests: Long = 0L,
  val throttledCount: Long = 0L,
  val rateLimit403Count: Long = 0L,
  val lastBucket: String = "IDLE",
  val lastWaitMs: Long = 0L,
  val lastRequestAtMs: Long = 0L,
)

/**
 * Enforces Angel One SmartAPI v2 per-endpoint rate limits (requests/sec and requests/min)
 * with coroutine-safe per-bucket pacing and exponential backoff tracking on HTTP 403 / AB1004.
 */
class SmartApiRateLimiter(
  private val clockMs: () -> Long = { currentTimeMillis() },
  private val sleeper: suspend (Long) -> Unit = { ms -> delay(ms) },
) {
  private val bucketMutexes = SmartApiRateBucket.entries.associateWith { Mutex() }
  private val bucketTimestamps = SmartApiRateBucket.entries.associateWith { ArrayDeque<Long>() }
  private val lastCallTime = SmartApiRateBucket.entries.associateWith { 0L }.toMutableMap()

  private val _snapshot = MutableStateFlow(RateLimiterSnapshot())
  val snapshot: StateFlow<RateLimiterSnapshot> = _snapshot.asStateFlow()

  suspend fun <T> throttle(bucket: SmartApiRateBucket, block: suspend () -> T): T {
    val mutex = bucketMutexes.getValue(bucket)
    var waitedTotalMs = 0L

    mutex.withLock {
      val queue = bucketTimestamps.getValue(bucket)
      while (true) {
        val now = clockMs()
        val oneSecCutoff = now - 1_000L
        val oneMinCutoff = now - 60_000L

        while (queue.isNotEmpty() && queue.first() < oneMinCutoff) {
          queue.removeFirst()
        }

        val recentSecondCount = queue.count { it >= oneSecCutoff }
        val lastAt = lastCallTime[bucket] ?: 0L
        val sinceLast = now - lastAt

        val waitForSpacing = (bucket.minSpacingMs - sinceLast).coerceAtLeast(0L)
        val waitForSecond =
          if (recentSecondCount >= bucket.maxPerSecond) {
            val oldestInSec = queue.firstOrNull { it >= oneSecCutoff } ?: now
            ((oldestInSec + 1_005L) - now).coerceAtLeast(50L)
          } else 0L
        val waitForMinute =
          if (queue.size >= bucket.maxPerMinute) {
            val oldestInMin = queue.firstOrNull() ?: now
            ((oldestInMin + 60_050L) - now).coerceAtLeast(100L)
          } else 0L

        val requiredWait = maxOf(waitForSpacing, waitForSecond, waitForMinute)
        if (requiredWait > 0L) {
          waitedTotalMs += requiredWait
          sleeper(requiredWait)
        } else {
          val stamp = clockMs()
          queue.addLast(stamp)
          lastCallTime[bucket] = stamp
          break
        }
      }
    }

    _snapshot.update { current ->
      current.copy(
        totalRequests = current.totalRequests + 1L,
        throttledCount = current.throttledCount + if (waitedTotalMs > 0L) 1L else 0L,
        lastBucket = bucket.label,
        lastWaitMs = waitedTotalMs,
        lastRequestAtMs = clockMs(),
      )
    }

    return block()
  }

  fun recordRateLimitHit() {
    _snapshot.update { it.copy(rateLimit403Count = it.rateLimit403Count + 1L) }
  }
}
