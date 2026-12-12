package com.aimit.db

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver

object DatabaseProvider {
  fun createDatabase(driverFactory: DatabaseDriverFactory): AimitDatabase {
    val driver = driverFactory.createDriver()
    ensureAppSettingsColumns(driver)
    ensureAgentResultsTable(driver)
    ensureResearchSignalsTable(driver)
    ensureWatchlistTable(driver)
    ensurePriceAlertsTable(driver)
    ensureInstrumentQuotesTable(driver)
    val database = AimitDatabase(driver)
    database.appSettingsQueries.insertDefaultSettingsIfEmpty(currentTimeMillis())
    return database
  }

  private fun ensureAgentResultsTable(driver: SqlDriver) {
    driver.execute(
      identifier = null,
      sql =
        """
        CREATE TABLE IF NOT EXISTS agent_results (
            result_id TEXT NOT NULL PRIMARY KEY,
            agent_name TEXT NOT NULL,
            token TEXT NOT NULL,
            timeframe TEXT NOT NULL,
            zone_type TEXT NOT NULL,
            direction TEXT NOT NULL,
            price_level REAL NOT NULL,
            zone_high REAL NOT NULL,
            zone_low REAL NOT NULL,
            confidence REAL NOT NULL,
            status TEXT NOT NULL DEFAULT 'ACTIVE',
            candle_timestamp_ms INTEGER NOT NULL,
            summary TEXT NOT NULL,
            created_at INTEGER NOT NULL
        );
        """.trimIndent(),
      parameters = 0,
    )
    driver.execute(
      identifier = null,
      sql =
        "CREATE INDEX IF NOT EXISTS idx_agent_results_lookup ON agent_results(token, timeframe, candle_timestamp_ms DESC);",
      parameters = 0,
    )
  }

  private fun ensureResearchSignalsTable(driver: SqlDriver) {
    driver.execute(
      identifier = null,
      sql =
        """
        CREATE TABLE IF NOT EXISTS research_signals (
            signal_id TEXT NOT NULL PRIMARY KEY,
            token TEXT NOT NULL,
            symbol TEXT NOT NULL,
            timeframe TEXT NOT NULL,
            action TEXT NOT NULL,
            confidence_pct INTEGER NOT NULL,
            bullish_score REAL NOT NULL,
            bearish_score REAL NOT NULL,
            regime TEXT NOT NULL,
            entry_price REAL NOT NULL,
            stop_loss REAL,
            target_price REAL,
            active_agents_count INTEGER NOT NULL,
            conflict_summary TEXT NOT NULL,
            rationale TEXT NOT NULL,
            candle_timestamp_ms INTEGER NOT NULL,
            created_at INTEGER NOT NULL
        );
        """.trimIndent(),
      parameters = 0,
    )
    driver.execute(
      identifier = null,
      sql =
        "CREATE INDEX IF NOT EXISTS idx_research_signals_lookup ON research_signals(token, timeframe, created_at DESC);",
      parameters = 0,
    )
  }

  private fun ensureWatchlistTable(driver: SqlDriver) {
    driver.execute(
      identifier = null,
      sql =
        """
        CREATE TABLE IF NOT EXISTS watchlist_items (
            token TEXT NOT NULL PRIMARY KEY,
            symbol TEXT NOT NULL,
            name TEXT NOT NULL,
            exch_seg TEXT NOT NULL,
            category TEXT NOT NULL DEFAULT 'NSE500',
            is_pinned INTEGER NOT NULL DEFAULT 0,
            lot_size INTEGER NOT NULL DEFAULT 1,
            tick_size REAL NOT NULL DEFAULT 0.05,
            last_price REAL NOT NULL DEFAULT 0.0,
            change_pct REAL NOT NULL DEFAULT 0.0,
            open_interest INTEGER NOT NULL DEFAULT 0,
            updated_at INTEGER NOT NULL DEFAULT 0
        );
        """.trimIndent(),
      parameters = 0,
    )
    driver.execute(
      identifier = null,
      sql =
        "CREATE INDEX IF NOT EXISTS idx_watchlist_category ON watchlist_items(category, is_pinned DESC, symbol ASC);",
      parameters = 0,
    )
  }

  private fun ensurePriceAlertsTable(driver: SqlDriver) {
    driver.execute(
      identifier = null,
      sql =
        """
        CREATE TABLE IF NOT EXISTS price_alerts (
            alert_id TEXT NOT NULL PRIMARY KEY,
            token TEXT NOT NULL,
            symbol TEXT NOT NULL,
            exch_seg TEXT NOT NULL,
            condition_type TEXT NOT NULL,
            target_price REAL NOT NULL DEFAULT 0.0,
            is_active INTEGER NOT NULL DEFAULT 1,
            is_triggered INTEGER NOT NULL DEFAULT 0,
            triggered_message TEXT NOT NULL DEFAULT '',
            created_at INTEGER NOT NULL,
            triggered_at INTEGER
        );
        """.trimIndent(),
      parameters = 0,
    )
    driver.execute(
      identifier = null,
      sql =
        "CREATE INDEX IF NOT EXISTS idx_price_alerts_active ON price_alerts(is_active, is_triggered, created_at DESC);",
      parameters = 0,
    )
  }

  private fun ensureAppSettingsColumns(driver: SqlDriver) {
    val existingColumns =
      driver
        .executeQuery(
          identifier = null,
          sql = "PRAGMA table_info(app_settings);",
          mapper = { cursor ->
            val names = mutableSetOf<String>()
            while (cursor.next().value) {
              cursor.getString(1)?.let { names.add(it) }
            }
            QueryResult.Value(names)
          },
          parameters = 0,
        )
        .value

    val migrations =
      listOf(
        "pin" to "ALTER TABLE app_settings ADD COLUMN pin TEXT NOT NULL DEFAULT '';",
        "totp_secret" to "ALTER TABLE app_settings ADD COLUMN totp_secret TEXT NOT NULL DEFAULT '';",
        "last_sync_status" to
          "ALTER TABLE app_settings ADD COLUMN last_sync_status TEXT NOT NULL DEFAULT 'Not Synced';",
        "last_sync_at" to
          "ALTER TABLE app_settings ADD COLUMN last_sync_at INTEGER NOT NULL DEFAULT 0;",
      )
    migrations.forEach { (columnName, alterSql) ->
      if (existingColumns.isNotEmpty() && columnName !in existingColumns) {
        driver.execute(null, alterSql, 0)
      }
    }
  }

  private fun ensureInstrumentQuotesTable(driver: SqlDriver) {
    driver.execute(
      identifier = null,
      sql =
        """
        CREATE TABLE IF NOT EXISTS instrument_quotes (
            token TEXT NOT NULL PRIMARY KEY,
            exch_seg TEXT NOT NULL,
            ltp REAL NOT NULL DEFAULT 0.0,
            net_change REAL NOT NULL DEFAULT 0.0,
            change_pct REAL NOT NULL DEFAULT 0.0,
            open_interest INTEGER NOT NULL DEFAULT 0,
            volume INTEGER NOT NULL DEFAULT 0,
            day_open REAL NOT NULL DEFAULT 0.0,
            day_high REAL NOT NULL DEFAULT 0.0,
            day_low REAL NOT NULL DEFAULT 0.0,
            prev_close REAL NOT NULL DEFAULT 0.0,
            updated_at INTEGER NOT NULL DEFAULT 0
        );
        """.trimIndent(),
      parameters = 0,
    )
    driver.execute(
      identifier = null,
      sql =
        "CREATE INDEX IF NOT EXISTS idx_instrument_quotes_seg ON instrument_quotes(exch_seg, updated_at DESC);",
      parameters = 0,
    )
    driver.execute(
      identifier = null,
      sql =
        "CREATE INDEX IF NOT EXISTS idx_instruments_type_seg ON instruments(exch_seg, instrument_type, name);",
      parameters = 0,
    )
  }
}
