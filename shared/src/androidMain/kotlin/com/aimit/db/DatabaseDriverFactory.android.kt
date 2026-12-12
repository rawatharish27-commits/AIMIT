package com.aimit.db

import android.content.Context
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver

actual class DatabaseDriverFactory(private val context: Context) {
  actual fun createDriver(): SqlDriver {
    return AndroidSqliteDriver(
      schema = AimitDatabase.Schema,
      context = context.applicationContext,
      name = "aimit.db",
    )
  }
}

actual fun currentTimeMillis(): Long = System.currentTimeMillis()
