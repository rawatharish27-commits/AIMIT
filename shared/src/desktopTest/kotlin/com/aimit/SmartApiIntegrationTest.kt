package com.aimit

import com.aimit.data.TerminalRepository
import com.aimit.db.DatabaseDriverFactory
import com.aimit.db.DatabaseProvider
import com.aimit.network.IstDateTimeUtil
import com.aimit.network.SmartApiConvertPositionRequest
import com.aimit.network.SmartApiPlaceOrderRequest
import com.aimit.network.SmartApiRateBucket
import com.aimit.network.SmartApiRateLimiter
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
import java.util.concurrent.atomic.AtomicInteger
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
  fun rateLimiterEnforcesBucketSpacingAndRecordsTelemetry() = runBlocking {
    var fakeTime = 1_000L
    val sleptMs = mutableListOf<Long>()
    val limiter =
      SmartApiRateLimiter(
        clockMs = { fakeTime },
        sleeper = { ms ->
          sleptMs.add(ms)
          fakeTime += ms
        },
      )

    repeat(3) {
      limiter.throttle(SmartApiRateBucket.PORTFOLIO_BOOKS) { "ok" }
    }

    assertEquals(3L, limiter.snapshot.value.totalRequests)
    assertTrue(limiter.snapshot.value.throttledCount >= 2L)
    assertTrue(sleptMs.sum() >= 2_000L)
  }

  @Test
  fun restAdapterAutoRefreshesExpiredJwtAndSupportsPortfolioAndOrderApis() = runBlocking {
    val tempDir = Files.createTempDirectory("aimit_smartapi_full_test").toFile()
    try {
      val profileAttempts = AtomicInteger(0)
      var sawBearerHeader = false

      val mockEngine = MockEngine { request ->
        val headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        val path = request.url.encodedPath
        val authHeader = request.headers[HttpHeaders.Authorization].orEmpty()
        if (authHeader.startsWith("Bearer ")) {
          sawBearerHeader = true
        }

        when {
          path.endsWith("loginByPassword") ->
            respond(
              content =
                """{"status":true,"message":"SUCCESS","errorcode":"","data":{"jwtToken":"jwt_initial","refreshToken":"ref_123","feedToken":"feed_123"}}""",
              status = HttpStatusCode.OK,
              headers = headers,
            )
          path.endsWith("generateTokens") ->
            respond(
              content =
                """{"status":true,"message":"SUCCESS","errorcode":"","data":{"jwtToken":"jwt_refreshed","refreshToken":"ref_456","feedToken":"feed_456"}}""",
              status = HttpStatusCode.OK,
              headers = headers,
            )
          path.endsWith("getProfile") -> {
            if (profileAttempts.getAndIncrement() == 0) {
              respond(
                content = """{"status":false,"message":"Invalid Token","errorcode":"AG8001"}""",
                status = HttpStatusCode.OK,
                headers = headers,
              )
            } else {
              respond(
                content =
                  """{"status":true,"message":"SUCCESS","errorcode":"","data":{"clientcode":"A12345","name":"HARISH TEST","exchanges":["NSE","NFO"],"products":["INTRADAY","DELIVERY"]}}""",
                status = HttpStatusCode.OK,
                headers = headers,
              )
            }
          }
          path.endsWith("getRMS") ->
            respond(
              content =
                """{"status":true,"message":"SUCCESS","errorcode":"","data":{"net":"150000.00","availablecash":"120000.00","collateral":"30000.00","utilisedspan":"0.00"}}""",
              status = HttpStatusCode.OK,
              headers = headers,
            )
          path.endsWith("getAllHolding") ->
            respond(
              content =
                """{"status":true,"message":"SUCCESS","errorcode":"","data":{"holdings":[{"tradingsymbol":"SBIN-EQ","exchange":"NSE","symboltoken":"3045","quantity":10,"averageprice":550.0,"ltp":600.0,"profitandloss":500.0,"pnlpercentage":9.09}],"totalholding":{"totalholdingvalue":6000.0,"totalinvvalue":5500.0,"totalprofitandloss":500.0,"totalpnlpercentage":9.09}}}""",
              status = HttpStatusCode.OK,
              headers = headers,
            )
          path.endsWith("getPosition") ->
            respond(
              content =
                """{"status":true,"message":"SUCCESS","errorcode":"","data":[{"exchange":"NSE","symboltoken":"3045","producttype":"INTRADAY","tradingsymbol":"SBIN-EQ","netqty":"5","avgnetprice":"590.0","ltp":"600.0","pnl":"50.0"}]}""",
              status = HttpStatusCode.OK,
              headers = headers,
            )
          path.endsWith("placeOrder") ->
            respond(
              content =
                """{"status":true,"message":"SUCCESS","errorcode":"","data":{"script":"SBIN-EQ","orderid":"26121200001","uniqueorderid":"uid-123"}}""",
              status = HttpStatusCode.OK,
              headers = headers,
            )
          path.endsWith("getOrderBook") ->
            respond(
              content =
                """{"status":true,"message":"SUCCESS","errorcode":"","data":[{"variety":"NORMAL","ordertype":"MARKET","producttype":"INTRADAY","duration":"DAY","price":0.0,"quantity":"5","tradingsymbol":"SBIN-EQ","transactiontype":"BUY","exchange":"NSE","symboltoken":"3045","averageprice":600.0,"orderid":"26121200001","orderstatus":"complete","status":"complete","uniqueorderid":"uid-123"}]}""",
              status = HttpStatusCode.OK,
              headers = headers,
            )
          path.endsWith("getTradeBook") ->
            respond(
              content =
                """{"status":true,"message":"SUCCESS","errorcode":"","data":[{"exchange":"NSE","producttype":"INTRADAY","tradingsymbol":"SBIN-EQ","symboltoken":"3045","transactiontype":"BUY","fillprice":"600.0","fillsize":"5","orderid":"26121200001","fillid":"fill-1","filltime":"09:30:00"}]}""",
              status = HttpStatusCode.OK,
              headers = headers,
            )
          path.endsWith("ruleList") ->
            respond(
              content = """{"status":true,"message":"SUCCESS","errorcode":"","data":[]}""",
              status = HttpStatusCode.OK,
              headers = headers,
            )
          path.endsWith("convertPosition") ->
            respond(
              content = """{"status":true,"message":"SUCCESS","errorcode":""}""",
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
          path.endsWith("getMarketData") ->
            respond(
              content =
                """{"status":true,"message":"SUCCESS","errorcode":"","data":{"fetched":[{"exchange":"NSE","tradingSymbol":"NIFTY","symbolToken":"99926000","ltp":24535.5,"open":24500.0,"high":24550.0,"low":24480.0,"close":24515.0,"netChange":20.5,"percentChange":0.08,"tradeVolume":100000,"opnInterest":50000}]}}""",
              status = HttpStatusCode.OK,
              headers = headers,
            )
          path.endsWith("getCandleData") ->
            respond(
              content =
                """{"status":true,"message":"SUCCESS","errorcode":"","data":[["2026-12-11T09:15:00+0530",24500.0,24520.5,24490.0,24515.25,100000],["2026-12-11T09:20:00+0530",24515.25,24540.0,24510.0,24535.5,120000]]}""",
              status = HttpStatusCode.OK,
              headers = headers,
            )
          else -> respond("Not found: $path", HttpStatusCode.NotFound)
        }
      }

      val fastLimiter = SmartApiRateLimiter(sleeper = { _ -> })
      val adapter = SmartApiRestAdapter(createSmartApiHttpClient(mockEngine), rateLimiter = fastLimiter)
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
        withTimeout(15000L) {
          viewModel.uiState.first {
            it.metrics.instrumentsCount == 1L &&
              it.candles.size == 2 &&
              !it.isSyncing &&
              it.connectivity.isSessionVerified
          }
        }

      assertTrue(sawBearerHeader)
      assertTrue(state.settings.hasJwtSession)
      assertEquals("HARISH TEST", state.connectivity.profile?.name)
      assertEquals(24535.5, state.candles.last().close, 0.001)

      val portfolio = repository.brokerageGateway.fetchPortfolioSnapshot().getOrThrow()
      assertEquals("150000.00", portfolio.rms?.net)
      assertEquals(1, portfolio.holdings.size)
      assertEquals(1, portfolio.positions.size)

      val orderRes =
        repository.brokerageGateway
          .placeLiveOrder(
            SmartApiPlaceOrderRequest(
              variety = "NORMAL",
              tradingsymbol = "SBIN-EQ",
              symboltoken = "3045",
              transactiontype = "BUY",
              exchange = "NSE",
              ordertype = "MARKET",
              producttype = "INTRADAY",
              duration = "DAY",
              quantity = "5",
            )
          )
          .getOrThrow()
      assertEquals("26121200001", orderRes.orderid)

      val books = repository.brokerageGateway.fetchOrderAndTradeBooks().getOrThrow()
      assertEquals(1, books.orderBook.size)
      assertEquals(1, books.tradeBook.size)

      val converted =
        repository.brokerageGateway
          .convertPosition(
            SmartApiConvertPositionRequest(
              exchange = "NSE",
              symboltoken = "3045",
              oldproducttype = "INTRADAY",
              newproducttype = "DELIVERY",
              tradingsymbol = "SBIN-EQ",
              transactiontype = "BUY",
              quantity = 5,
            )
          )
          .getOrThrow()
      assertTrue(converted)

      viewModel.onCleared()
    } finally {
      tempDir.deleteRecursively()
    }
  }
}
