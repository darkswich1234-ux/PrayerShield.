package com.prayershield.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.google.android.material.color.DynamicColors

class PrayerShieldApp : Application() {
    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        LocationUpdateWorker.schedule(this)
        WidgetRefreshScheduler.scheduleNext(this)
        // On Android 12+ this repaints the app's Material3 components using
        // colors extracted from the user's wallpaper (Material You).
        // On older Android versions it's a no-op and the fallback color in
        // themes.xml/colors.xml is used instead.
        DynamicColors.applyToActivitiesIfAvailable(this)
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            val reminders = NotificationChannel(
                PrayerManager.REMINDER_CHANNEL,
                "Prayer Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifications for prayer breaks during safe times"
            }
            // Channel sound is fixed at creation and per-notification sound is
            // ignored on Android 8+, so quiet reminders need their own channel.
            val silent = NotificationChannel(
                PrayerManager.SILENT_REMINDER_CHANNEL,
                "Prayer Reminders (silent)",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Same reminders, with no sound or vibration"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(true)
            }
            manager.createNotificationChannels(listOf(reminders, silent))
        }
    }
}
