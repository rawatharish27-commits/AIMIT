package com.aimit.desktop

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import com.aimit.data.TerminalRepository
import com.aimit.db.DatabaseDriverFactory
import com.aimit.db.DatabaseProvider
import com.aimit.ui.DashboardScreen
import com.aimit.ui.theme.AimitTheme
import com.aimit.viewmodel.DashboardViewModel

fun main() = application {
  val database = remember { DatabaseProvider.createDatabase(DatabaseDriverFactory()) }
  val repository = remember(database) { TerminalRepository(database) }
  val viewModel = remember(repository) { DashboardViewModel(repository) }

  DisposableEffect(viewModel) { onDispose { viewModel.onCleared() } }

  Window(
    onCloseRequest = ::exitApplication,
    title = "AIMIT 1.0 • Local AI Trading Terminal",
    state = WindowState(width = 1180.dp, height = 780.dp),
  ) {
    AimitTheme { DashboardScreen(viewModel = viewModel) }
  }
}
