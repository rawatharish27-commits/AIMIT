package com.aimit.db

import app.cash.sqldelight.db.SqlDriver

expect class DatabaseDriverFactory {
  fun createDriver(): SqlDriver
}

expect fun currentTimeMillis(): Long
