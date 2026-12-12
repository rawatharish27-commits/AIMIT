package com.aimit.db

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.io.File

actual class DatabaseDriverFactory(
  private val dbDir: File = File(System.getProperty("user.home"), ".aimit")
) {
  actual fun createDriver(): SqlDriver {
    if (!dbDir.exists()) {
      dbDir.mkdirs()
    }
    val dbFile = File(dbDir, "aimit.db")
    val isNewDb = !dbFile.exists()
    val driver = JdbcSqliteDriver("jdbc:sqlite:${dbFile.absolutePath}")
    if (isNewDb) {
      AimitDatabase.Schema.create(driver)
    } else {
      ensureSchemaExists(driver)
    }
    return driver
  }

  private fun ensureSchemaExists(driver: SqlDriver) {
    val hasAppSettings =
      driver
        .executeQuery(
          identifier = null,
          sql = "SELECT name FROM sqlite_master WHERE type='table' AND name='app_settings';",
          mapper = { cursor -> QueryResult.Value(cursor.next().value) },
          parameters = 0,
        )
        .value
    if (!hasAppSettings) {
      AimitDatabase.Schema.create(driver)
    }
  }
}

actual fun currentTimeMillis(): Long = System.currentTimeMillis()
