package com.aimit.data

/**
 * Multiplatform bridge to control OS-level background feed keeping (e.g. Android Foreground Service)
 * and trigger native alert notifications when the app is minimized or the screen is off.
 */
interface BackgroundMonitorBridge {
  fun startBackgroundFeed(statusMessage: String = "Streaming Angel One live ticks & 7-agent signals")

  fun updateBackgroundStatus(statusMessage: String)

  fun stopBackgroundFeed()

  fun notifyAlert(alertId: String, title: String, message: String)
}

object NoOpBackgroundMonitorBridge : BackgroundMonitorBridge {
  override fun startBackgroundFeed(statusMessage: String) = Unit

  override fun updateBackgroundStatus(statusMessage: String) = Unit

  override fun stopBackgroundFeed() = Unit

  override fun notifyAlert(alertId: String, title: String, message: String) = Unit
}
