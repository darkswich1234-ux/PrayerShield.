package com.prayershield.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Calendar

/**
 * Refreshes both widgets the moment a prayer window opens (and at midnight,
 * when "today's" state resets), so the widgets never sit stale.
 */
class WidgetRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        PrayerWidgetProvider.refreshAll(context)
        PrayerGridWidgetProvider.refreshAll(context)
        WidgetRefreshScheduler.scheduleNext(context)
    }
}

object WidgetRefreshScheduler {
    private const val REQUEST_CODE = 7301

    /**
     * Arms a single alarm for the next prayer start or midnight, whichever is
     * sooner.
     *
     * Exact alarms are used whenever the app holds the grant, because an
     * inexact alarm carries a one-hour window and can surface the widget long
     * after the prayer began. When the grant is missing we fall back to
     * [AlarmManager.setAlarmClock], which is always exact and exempt from Doze
     * without any permission.
     */
    fun scheduleNext(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pending = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            Intent(context, WidgetRefreshReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Drop the previous trigger first: prayer times can change, and a
        // leftover window would fire at the old time.
        alarmManager.cancel(pending)

        val triggerAt = nextBoundaryAtMillis(context)
        val canBeExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            alarmManager.canScheduleExactAlarms()
        if (canBeExact) {
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAt,
                    pending
                )
                return
            } catch (e: SecurityException) {
                // Grant revoked between the check and the call; fall through.
            }
        }

        alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, null), pending)
    }

    /** Next prayer start, or midnight, whichever comes first. */
    private fun nextBoundaryAtMillis(context: Context): Long {
        val now = Calendar.getInstance()
        var best: Calendar? = null

        for (prayer in PrayerManager.PRAYERS) {
            val minutes = PrayerManager.getPrayerTimeMinutes(context, prayer)
            if (minutes < 0 || minutes >= 24 * 60) continue
            val at = Calendar.getInstance().apply {
                timeInMillis = now.timeInMillis
                set(Calendar.HOUR_OF_DAY, minutes / 60)
                set(Calendar.MINUTE, minutes % 60)
                set(Calendar.SECOND, 1)
                set(Calendar.MILLISECOND, 0)
            }
            if (!at.after(now)) at.add(Calendar.DAY_OF_YEAR, 1)
            if (best == null || at.before(best)) best = at
        }

        val midnight = Calendar.getInstance().apply {
            timeInMillis = now.timeInMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 1)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, 1)
        }

        return if (best == null || midnight.before(best)) {
            midnight.timeInMillis
        } else {
            best.timeInMillis
        }
    }
}
