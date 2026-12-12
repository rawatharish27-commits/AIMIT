package com.aimit

import com.aimit.data.TerminalRepository
import com.aimit.db.DatabaseDriverFactory
import com.aimit.db.DatabaseProvider
import com.aimit.network.IstDateTimeUtil
import com.aimit.network.SmartApiRestAdapter
import com.aimit.network.TotpGenerator
import com.aimit.network.createSmartApiHttpClient
import com.aimit.viewmodel.DashboardViewModel
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartApiIntegrationTest {

  @Test
  fun istDateTimeParsesAndFormatsAccurately() {
    val epoch = IstDateTimeUtil.parseSmartApiTimestampToEpochMillis("2026-12-11T09:15:00+0530")
    val formatted = IstDateTimeUtil.formatIstForSmartApi(epoch)
    assertEquals("2026-12-11 09:15", formatted)
  }

  @Test
  fun totpGeneratorProducesValidSixDigitCode() {
    val otp = TotpGenerator.generateTotp("JBSWY3DPEHPK3PXP", timeMillis = 59_000L)
    assertEquals(6, otp.length)
    assertTrue(otp.all { it.isDigit() })
  }

  @Test
  fun smartApiAdapterRepositoryAndViewModelSyncEndToEnd() = runBlocking {
    val tempDir = Files.createTempDirectory("aimit_phase2_test").toFile()
    try {
      val mockEngine = MockEngine { request ->
        val headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        when {
          request.url.encodedPath.endsWith("loginByPassword") ->
            respond(
              content =
                """{"status":true,"message":"SUCCESS","errorcode":"","data":{"jwtToken":"jwt_123","refreshToken":"ref_123","feedToken":"feed_123"}}""",
              status = HttpStatusCode.OK,
              headers = headers,
            )
          request.url.toString().contains("OpenAPIScripMaster.json") ->
            respond(
              content =
                """[{"token":"99926000","symbol":"NIFTY","name":"NIFTY","expiry":"","strike":"-1","lotsize":"25","instrumenttype":"AMXIDX","exch_seg":"NSE","tick_size":"0.05"}]""",
              status = HttpStatusCode.OK,
              headers = headers,
            )
          request.url.encodedPath.endsWith("getCandleData") ->
            respond(
              content =
                """{"status":true,"message":"SUCCESS","errorcode":"","data":[["2026-12-11T09:15:00+0530",24500.0,24520.5,24490.0,24515.25,100000],["2026-12-11T09:20:00+0530",24515.25,24540.0,24510.0,24535.5,120000]]}""",
              status = HttpStatusCode.OK,
              headers = headers,
            )
          else -> respond("Not found", HttpStatusCode.NotFound)
        }
      }

      val adapter = SmartApiRestAdapter(createSmartApiHttpClient(mockEngine))
      val database = DatabaseProvider.createDatabase(DatabaseDriverFactory(tempDir))
      val repository = TerminalRepository(database, adapter)
      val vmScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
      val viewModel = DashboardViewModel(repository, scope = vmScope, autoSyncOnStartup = false)

      viewModel.saveCredentialsAndSync(
        apiKey = "test_key",
        clientCode = "A12345",
        pin = "1234",
        totpSecret = "JBSWY3DPEHPK3PXP",
        manualTotpOverride = "",
        forceRefreshInstruments = false,
      )

      val state =
        withTimeout(5000L) {
          viewModel.uiState.first {
            it.metrics.instrumentsCount == 1L && it.candles.size == 2 && !it.isSyncing
          }
        }

      assertTrue(state.settings.hasJwtSession)
      assertEquals(2, state.candles.size)
      assertEquals(24535.5, state.candles.last().close, 0.001)
      assertEquals(1, repository.searchInstruments("NIFTY").size)

      viewModel.onCleared()
    } finally {
      tempDir.deleteRecursively()
    }
  }
}
