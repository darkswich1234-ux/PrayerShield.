package com.prayershield.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * Blocking is done by an accessibility service, which Android can leave switched
 * off. Without it nothing locks and the app looks broken, so on launch we say so
 * once a day and offer the one tap that fixes it.
 */
object BlockerSetupNotifier {

    private const val NOTIFICATION_ID = 4802

    fun check(context: Context) {
        val manager = NotificationManagerCompat.from(context)

        if (PrayerManager.isBlockerServiceEnabled(context)) {
            manager.cancel(NOTIFICATION_ID)
            return
        }
        if (!PrayerManager.shouldPromptBlockerSetup(context)) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    PrayerManager.SETUP_CHANNEL,
                    "Blocking setup",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply { description = "Reminder to turn app blocking back on" }
            )
        }

        val settingsIntent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            settingsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val body = "Apps won't lock during prayer until you turn on Prayer Shield's accessibility service. Tap to enable it."
        val notification = NotificationCompat.Builder(context, PrayerManager.SETUP_CHANNEL)
            .setSmallIcon(R.drawable.ic_tab_protect)
            .setContentTitle("App blocking is off")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        // Android 13+ can refuse without POST_NOTIFICATIONS; that is not worth a crash.
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
        PrayerManager.markBlockerPrompted(context)
    }
}
