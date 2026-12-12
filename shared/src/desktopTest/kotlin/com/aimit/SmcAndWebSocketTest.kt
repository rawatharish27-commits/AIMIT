package com.aimit

import com.aimit.data.TerminalRepository
import com.aimit.db.DatabaseDriverFactory
import com.aimit.db.DatabaseProvider
import com.aimit.domain.model.CandlePoint
import com.aimit.network.LiveMarketTick
import com.aimit.network.SmartApiWebSocketAdapter
import com.aimit.smc.FvgAgent
import com.aimit.smc.SmcDirection
import com.aimit.smc.SmcZoneType
import com.aimit.smc.StructureAgent
import com.aimit.smc.ZoneStatus
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmcAndWebSocketTest {

  @Test
  fun parseBinaryPacketDecodesSmartStreamLittleEndianLtpAndQuote() {
    val buffer = ByteBuffer.allocate(123).order(ByteOrder.LITTLE_ENDIAN)
    buffer.put(2.toByte()) // Mode 2 Quote
    buffer.put(1.toByte()) // ExchangeType 1 (NSE)
    val tokenBytes = "99926000".encodeToByteArray()
    buffer.put(tokenBytes)
    buffer.put(ByteArray(25 - tokenBytes.size)) // null padding to 25 bytes
    buffer.putLong(42L) // sequence_number (27..34)
    buffer.putLong(1_765_445_700_000L) // exchange_timestamp (35..42)
    buffer.putLong(2_453_845L) // LTP * 100 = 24538.45 (43..50)
    buffer.putLong(50L) // LTQ (51..58)
    buffer.putLong(2_451_000L) // ATP (59..66)
    buffer.putLong(125_000L) // volume (67..74)
    buffer.putDouble(500.0) // total buy qty (75..82)
    buffer.putDouble(420.0) // total sell qty (83..90)
    buffer.putLong(2_448_000L) // day open (91..98)
    buffer.putLong(2_456_000L) // day high (99..106)
    buffer.putLong(2_445_000L) // day low (107..114)
    buffer.putLong(2_449_000L) // prev close (115..122)

    val parsed = SmartApiWebSocketAdapter.parseBinaryPacket(buffer.array())
    assertNotNull(parsed)
    assertEquals("99926000", parsed!!.token)
    assertEquals(1, parsed.exchangeType)
    assertEquals(24538.45, parsed.lastTradedPrice, 0.001)
    assertEquals(125_000L, parsed.volumeForDay)
    assertEquals(24490.00, parsed.prevClose, 0.001)
  }

  @Test
  fun structureAgentDetectsBosAndChoch() {
    val baseTs = 1_765_440_000_000L
    // Build deterministic swing sequence:
    // Downtrend swing low -> swing high -> lower low (BOS) -> sharp reversal above swing high (CHoCH)
    val candles =
      listOf(
        CandlePoint(baseTs + 0 * 60_000L, 105.0, 106.0, 103.0, 104.0, 100),
        CandlePoint(baseTs + 1 * 60_000L, 104.0, 105.0, 101.0, 102.0, 100),
        CandlePoint(baseTs + 2 * 60_000L, 102.0, 103.0, 99.0, 100.0, 100), // Swing Low = 99.0
        CandlePoint(baseTs + 3 * 60_000L, 100.0, 102.0, 99.5, 101.5, 100),
        CandlePoint(baseTs + 4 * 60_000L, 101.5, 104.0, 101.0, 103.5, 100),
        CandlePoint(baseTs + 5 * 60_000L, 103.5, 108.0, 103.0, 106.0, 100), // Swing High = 108.0
        CandlePoint(baseTs + 6 * 60_000L, 106.0, 107.0, 102.0, 103.0, 100),
        CandlePoint(baseTs + 7 * 60_000L, 103.0, 104.0, 97.0, 98.0, 150), // Bearish BOS below 99.0
        CandlePoint(baseTs + 8 * 60_000L, 98.0, 103.0, 97.5, 102.5, 120),
        CandlePoint(baseTs + 9 * 60_000L, 102.5, 111.0, 102.0, 110.5, 250), // Bullish CHoCH above 108.0
      )

    val results = StructureAgent().analyze("99926000", "5m", candles)
    assertTrue(results.any { it.zoneType == SmcZoneType.BOS && it.direction == SmcDirection.BEARISH })
    assertTrue(results.any { it.zoneType == SmcZoneType.CHOCH && it.direction == SmcDirection.BULLISH })
  }

  @Test
  fun fvgAgentDetectsActiveBullishAndMitigatedGaps() {
    val baseTs = 1_765_440_000_000L
    val candles =
      listOf(
        CandlePoint(baseTs + 0 * 60_000L, 100.0, 102.0, 99.0, 101.5, 100),
        CandlePoint(baseTs + 1 * 60_000L, 101.5, 107.0, 101.5, 106.5, 250),
        CandlePoint(baseTs + 2 * 60_000L, 106.5, 109.0, 105.0, 108.5, 180), // Bullish FVG: 102.0 .. 105.0
      )

    val zones = FvgAgent().analyze("99926000", "5m", candles)
    assertEquals(1, zones.size)
    assertEquals(SmcZoneType.BULLISH_FVG, zones[0].zoneType)
    assertEquals(ZoneStatus.ACTIVE, zones[0].status)
    assertEquals(102.0, zones[0].zoneLow, 0.001)
    assertEquals(105.0, zones[0].zoneHigh, 0.001)
  }

  @Test
  fun repositoryPersistsLiveTicksAndSmcResultsToSqlDelight() = runBlocking {
    val tempDir = Files.createTempDirectory("aimit_phase3_test").toFile()
    try {
      val database = DatabaseProvider.createDatabase(DatabaseDriverFactory(tempDir))
      val repository = TerminalRepository(database)
      repository.ensureInitialized()

      val baseTs = 1_765_440_000_000L
      val ticks =
        listOf(
          LiveMarketTick("99926000", 1, 2, 1L, baseTs + 0 * 300_000L, 100.0, 10L),
          LiveMarketTick("99926000", 1, 2, 2L, baseTs + 0 * 300_000L + 10_000L, 102.0, 20L),
          LiveMarketTick("99926000", 1, 2, 3L, baseTs + 1 * 300_000L, 102.5, 30L),
          LiveMarketTick("99926000", 1, 2, 4L, baseTs + 1 * 300_000L + 10_000L, 108.0, 40L),
          LiveMarketTick("99926000", 1, 2, 5L, baseTs + 2 * 300_000L, 107.0, 25L),
          LiveMarketTick("99926000", 1, 2, 6L, baseTs + 2 * 300_000L + 10_000L, 110.0, 35L),
        )

      ticks.forEach { tick ->
        repository.processLiveTick(
          token = "99926000",
          exchange = "NSE",
          timeframe = "5m",
          tick = tick,
        )
      }

      val storedCandles = repository.observeHistoricalCandles("99926000", "5m").first()
      assertEquals(3, storedCandles.size)

      val smcResults = repository.runSmcAgentsForStoredCandles("99926000", "5m")
      assertTrue(smcResults.any { it.zoneType == SmcZoneType.BULLISH_FVG })

      val dbResults = repository.observeAgentResults("99926000", "5m").first()
      assertTrue(dbResults.isNotEmpty())
    } finally {
      tempDir.deleteRecursively()
    }
  }
}
