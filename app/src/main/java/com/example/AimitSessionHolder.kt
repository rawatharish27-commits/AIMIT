package com.example

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.aimit.data.BackgroundMonitorBridge
import com.aimit.data.TerminalRepository
import com.aimit.db.AimitDatabase
import com.aimit.db.DatabaseDriverFactory
import com.aimit.db.DatabaseProvider
import com.aimit.viewmodel.DashboardViewModel

/**
 * Process-scoped holder keeping SQLDelight, SmartAPI WebSocket, 7-Agent Orchestrator,
 * and Alert Evaluator alive across screen-off and background transitions.
 */
object AimitSessionHolder {
  const val CHANNEL_FEED_ID = "aimit_live_feed"
  const val CHANNEL_ALERT_ID = "aimit_price_alerts"

  @Volatile private var database: AimitDatabase? = null
  @Volatile private var repository: TerminalRepository? = null
  @Volatile private var viewModel: DashboardViewModel? = null
  @Volatile private var bridge: AndroidBackgroundBridge? = null

  fun getOrCreateViewModel(context: Context): DashboardViewModel {
    val existing = viewModel
    if (existing != null) return existing
    synchronized(this) {
      viewModel?.let { return it }
      val appContext = context.applicationContext
      ensureNotificationChannels(appContext)
      val androidBridge = AndroidBackgroundBridge(appContext)
      val db = DatabaseProvider.createDatabase(DatabaseDriverFactory(appContext))
      val repo = TerminalRepository(database = db, backgroundMonitorBridge = androidBridge)
      val vm = DashboardViewModel(repository = repo, backgroundMonitorBridge = androidBridge)
      bridge = androidBridge
      database = db
      repository = repo
      viewModel = vm
      return vm
    }
  }

  fun ensureNotificationChannels(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      val feedChannel =
        NotificationChannel(
            CHANNEL_FEED_ID,
            "AIMIT Live Market Stream",
            NotificationManager.IMPORTANCE_LOW,
          )
          .apply {
            description = "Keeps Angel One tick stream and 7-agent signals active while screen is off"
            setShowBadge(false)
          }
      val alertChannel =
        NotificationChannel(
            CHANNEL_ALERT_ID,
            "AIMIT Price & Signal Alerts",
            NotificationManager.IMPORTANCE_HIGH,
          )
          .apply {
            description = "Instant alerts for Price Breakouts, 5m+15m Signals & SL Hunts"
          }
      manager.createNotificationChannel(feedChannel)
      manager.createNotificationChannel(alertChannel)
    }
  }

  private class AndroidBackgroundBridge(
    private val appContext: Context,
  ) : BackgroundMonitorBridge {
    override fun startBackgroundFeed(statusMessage: String) {
      ensureNotificationChannels(appContext)
      val intent =
        Intent(appContext, AimitLiveFeedService::class.java).apply {
          action = AimitLiveFeedService.ACTION_START_OR_UPDATE
          putExtra(AimitLiveFeedService.EXTRA_STATUS_TEXT, statusMessage)
        }
      runCatching { ContextCompat.startForegroundService(appContext, intent) }
    }

    override fun updateBackgroundStatus(statusMessage: String) {
      val intent =
        Intent(appContext, AimitLiveFeedService::class.java).apply {
          action = AimitLiveFeedService.ACTION_START_OR_UPDATE
          putExtra(AimitLiveFeedService.EXTRA_STATUS_TEXT, statusMessage)
        }
      runCatching { appContext.startService(intent) }
    }

    override fun stopBackgroundFeed() {
      val intent =
        Intent(appContext, AimitLiveFeedService::class.java).apply {
          action = AimitLiveFeedService.ACTION_STOP
        }
      runCatching { appContext.stopService(intent) }
    }

    override fun notifyAlert(alertId: String, title: String, message: String) {
      ensureNotificationChannels(appContext)
      val openIntent =
        Intent(appContext, MainActivity::class.java).apply {
          flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
      val pendingIntent =
        PendingIntent.getActivity(
          appContext,
          alertId.hashCode(),
          openIntent,
          PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
      val notif =
        NotificationCompat.Builder(appContext, CHANNEL_ALERT_ID)
          .setSmallIcon(R.mipmap.ic_launcher)
          .setContentTitle(title)
          .setContentText(message)
          .setStyle(NotificationCompat.BigTextStyle().bigText(message))
          .setPriority(NotificationCompat.PRIORITY_HIGH)
          .setAutoCancel(true)
          .setContentIntent(pendingIntent)
          .build()

      val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      runCatching { nm.notify(alertId.hashCode(), notif) }
    }
  }
}
