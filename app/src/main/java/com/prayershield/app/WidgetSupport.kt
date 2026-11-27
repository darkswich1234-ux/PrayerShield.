package com.prayershield.app

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import java.util.Calendar

internal fun prayerTimeLabel(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    val amPm = if (h < 12) "AM" else "PM"
    val h12 = when {
        h == 0 -> 12
        h > 12 -> h - 12
        else -> h
    }
    return "$h12:${m.toString().padStart(2, '0')} $amPm"
}

internal fun nextPrayerName(context: Context): String? {
    val now = Calendar.getInstance()
    val nowMinutes = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
    var best: String? = null
    var bestDiff = Int.MAX_VALUE
    for (prayer in PrayerManager.PRAYERS) {
        val time = PrayerManager.getPrayerTimeMinutes(context, prayer)
        val diff = if (time >= nowMinutes) time - nowMinutes else (time + 24 * 60) - nowMinutes
        if (diff < bestDiff) {
            bestDiff = diff
            best = prayer
        }
    }
    return best
}

internal fun prayerDotDrawable(prayed: Boolean, active: Boolean): Int = when {
    prayed -> R.drawable.widget_dot_done
    active -> R.drawable.widget_dot_due
    else -> R.drawable.widget_dot_pending
}

private val PRAYER_DOT_IDS = mapOf(
    "Fajr" to R.id.dotFajr,
    "Dhuhr" to R.id.dotDhuhr,
    "Asr" to R.id.dotAsr,
    "Maghrib" to R.id.dotMaghrib,
    "Isha" to R.id.dotIsha
)

internal fun markPendingIntent(
    context: Context,
    receiver: Class<*>,
    action: String,
    prayer: String
): PendingIntent {
    val intent = Intent(context, receiver).apply {
        this.action = action
        putExtra(PrayerWidgetProvider.EXTRA_PRAYER, prayer)
    }
    return PendingIntent.getBroadcast(
        context,
        prayer.hashCode(),
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

internal fun openAppPendingIntent(context: Context): PendingIntent {
    val intent = Intent(context, MainActivity::class.java)
    return PendingIntent.getActivity(
        context,
        0,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

/** RemoteViews.setContentDescription only exists from Android 12. */
internal fun RemoteViews.setWidgetDescription(viewId: Int, text: CharSequence) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setContentDescription(viewId, text)
}

/**
 * Paints the five bead dots (sage = prayed, gold = due now, hollow = upcoming)
 * and describes each one for screen readers.
 */
internal fun RemoteViews.applyPrayerDots(context: Context, activePrayer: String?) {
    for (prayer in PrayerManager.PRAYERS) {
        val dotId = PRAYER_DOT_IDS[prayer] ?: continue
        val prayed = PrayerManager.isPrayed(context, prayer)
        val active = prayer == activePrayer
        setInt(dotId, "setBackgroundResource", prayerDotDrawable(prayed, active))
        setWidgetDescription(
            dotId,
            context.getString(
                R.string.widget_state_desc_format,
                prayer,
                context.getString(
                    when {
                        prayed -> R.string.widget_state_prayed
                        active -> R.string.widget_state_due
                        else -> R.string.widget_state_upcoming
                    }
                )
            )
        )
    }
}
