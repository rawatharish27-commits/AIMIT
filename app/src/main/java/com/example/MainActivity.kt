package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import com.aimit.data.TerminalRepository
import com.aimit.db.DatabaseDriverFactory
import com.aimit.db.DatabaseProvider
import com.aimit.ui.DashboardScreen
import com.aimit.ui.theme.AimitTheme
import com.aimit.viewmodel.DashboardViewModel
import com.example.ui.theme.InterFontFamily
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
    )

    val database = DatabaseProvider.createDatabase(DatabaseDriverFactory(applicationContext))
    val repository = TerminalRepository(database)

    setContent {
      val viewModel = remember { DashboardViewModel(repository) }
      DisposableEffect(viewModel) { onDispose { viewModel.onCleared() } }

      AimitTheme(
        displayFontFamily = SpaceGroteskFontFamily,
        bodyFontFamily = InterFontFamily,
        monoFontFamily = JetBrainsMonoFontFamily,
      ) {
        DashboardScreen(viewModel = viewModel)
      }
    }
  }
}
