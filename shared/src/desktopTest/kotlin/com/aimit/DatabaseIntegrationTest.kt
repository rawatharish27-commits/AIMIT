package com.aimit

import com.aimit.data.TerminalRepository
import com.aimit.db.DatabaseDriverFactory
import com.aimit.db.DatabaseProvider
import com.aimit.domain.model.FeedStatus
import com.aimit.domain.model.TradingMode
import com.aimit.viewmodel.DashboardViewModel
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DatabaseIntegrationTest {
  @Test
  fun firstLaunchInitializesAllFiveTablesAndSeedsAppSettings() = runBlocking {
    val tempDir = Files.createTempDirectory("aimit_test_db").toFile()
    try {
      val database = DatabaseProvider.createDatabase(DatabaseDriverFactory(tempDir))
      val repository = TerminalRepository(database)
      repository.ensureInitialized()

      val settings = repository.observeSettings().first()
      assertEquals(TradingMode.PAPER, settings.tradingMode)
      assertEquals(FeedStatus.OFFLINE, settings.feedStatus)

      // Verify all 5 tables exist and are queryable
      assertEquals(0L, database.instrumentsQueries.countInstruments().executeAsOne())
      assertEquals(
        0L,
        database.historicalCandlesQueries.countCandlesForToken("99926000", "5m").executeAsOne(),
      )
      assertEquals(0L, database.virtualOrdersQueries.countOrders().executeAsOne())
      assertEquals(0, database.virtualPositionsQueries.getOpenPositions().executeAsList().size)

      // Verify ViewModel reflects DB updates
      val vmScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
      val viewModel = DashboardViewModel(repository, scope = vmScope)
      kotlinx.coroutines.withTimeout(3000L) {
        viewModel.uiState.first { it.isDatabaseReady }
      }
      viewModel.setTradingMode(TradingMode.LIVE)

      val updated = kotlinx.coroutines.withTimeout(3000L) {
        repository.observeSettings().first { it.tradingMode == TradingMode.LIVE }
      }
      assertEquals(TradingMode.LIVE, updated.tradingMode)
      assertTrue(viewModel.uiState.value.isDatabaseReady)
      viewModel.onCleared()
    } finally {
      tempDir.deleteRecursively()
    }
  }
}
