package com.example

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/**
 * Foreground Service (dataSync) that keeps Angel One SmartAPI WebSocket streaming,
 * candle aggregation, 7-agent MTF AI confirmation, and Price/Trap alerts running even when
 * the app is minimized or the device screen is turned off.
 */
class AimitLiveFeedService : Service() {

  companion object {
    const val NOTIFICATION_ID = 7001
    const val ACTION_START_OR_UPDATE = "com.example.AIMIT_FEED_START_UPDATE"
    const val ACTION_STOP = "com.example.AIMIT_FEED_STOP"
    const val EXTRA_STATUS_TEXT = "extra_status_text"
  }

  private var wakeLock: PowerManager.WakeLock? = null

  override fun onCreate() {
    super.onCreate()
    AimitSessionHolder.ensureNotificationChannels(this)
    acquireWakeLock()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP) {
      releaseWakeLock()
      stopForeground(STOP_FOREGROUND_REMOVE)
      stopSelf()
      return START_NOT_STICKY
    }

    val statusText =
      intent?.getStringExtra(EXTRA_STATUS_TEXT)
        ?: "Angel One SmartAPI WebSocket & 7-Agent Signals active"

    val notification = buildFeedNotification(statusText)
    val fgType =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
      } else {
        0
      }
    ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgType)
    return START_STICKY
  }

  override fun onDestroy() {
    releaseWakeLock()
    super.onDestroy()
  }

  override fun onBind(intent: Intent?): IBinder? = null

  private fun acquireWakeLock() {
    if (wakeLock?.isHeld == true) return
    val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
    wakeLock =
      pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AIMIT:LiveFeedWakeLock").apply {
        setReferenceCounted(false)
        acquire(6 * 60 * 60 * 1000L) // Up to 6h trading session safety cap
      }
  }

  private fun releaseWakeLock() {
    runCatching {
      if (wakeLock?.isHeld == true) {
        wakeLock?.release()
      }
    }
    wakeLock = null
  }

  private fun buildFeedNotification(statusText: String): Notification {
    val openIntent =
      Intent(this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
    val openPending =
      PendingIntent.getActivity(
        this,
        0,
        openIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val stopIntent =
      Intent(this, AimitLiveFeedService::class.java).apply {
        action = ACTION_STOP
      }
    val stopPending =
      PendingIntent.getService(
        this,
        1,
        stopIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    return NotificationCompat.Builder(this, AimitSessionHolder.CHANNEL_FEED_ID)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentTitle("AIMIT Terminal • Live Feed Active")
      .setContentText(statusText)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
      .setContentIntent(openPending)
      .addAction(0, "Stop Feed", stopPending)
      .build()
  }
}
