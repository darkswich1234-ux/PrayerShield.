package com.prayershield.app

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

class PrayerGridWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_MARK_PRAYED = "com.prayershield.app.ACTION_MARK_PRAYED_GRID_WIDGET"
        const val EXTRA_PRAYER = "extra_prayer"

        private val PRAYER_ROWS = mapOf(
            "Fajr" to R.id.gridRowFajr,
            "Dhuhr" to R.id.gridRowDhuhr,
            "Asr" to R.id.gridRowAsr,
            "Maghrib" to R.id.gridRowMaghrib,
            "Isha" to R.id.gridRowIsha
        )
        private val PRAYER_TIME_IDS = mapOf(
            "Fajr" to R.id.gridTimeFajr,
            "Dhuhr" to R.id.gridTimeDhuhr,
            "Asr" to R.id.gridTimeAsr,
            "Maghrib" to R.id.gridTimeMaghrib,
            "Isha" to R.id.gridTimeIsha
        )

        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, PrayerGridWidgetProvider::class.java)
            )
            if (ids.isNotEmpty()) {
                val intent = Intent(context, PrayerGridWidgetProvider::class.java)
                intent.action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                context.sendBroadcast(intent)
            }
        }

        /** Builds the grid widget; shared with the debug render harness. */
        internal fun buildViews(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.prayer_widget_grid)

            val activePrayer = PrayerManager.activeUnprayedWindow(context)
            views.applyPrayerDots(context, activePrayer)
            views.setTextViewText(
                R.id.gridStreak,
                PrayerManager.getCurrentStreak(context).toString()
            )

            for (prayer in PrayerManager.PRAYERS) {
                val timeId = PRAYER_TIME_IDS[prayer] ?: continue
                views.setTextViewText(
                    timeId,
                    prayerTimeLabel(PrayerManager.getPrayerTimeMinutes(context, prayer))
                )

                val rowId = PRAYER_ROWS[prayer] ?: continue
                // Each row is its own one-tap mark, so the widget needs no
                // extra button row (and therefore no row that could clip).
                val markable = PrayerManager.canMarkPrayed(context, prayer)
                views.setOnClickPendingIntent(
                    rowId,
                    markPendingIntent(
                        context,
                        PrayerGridWidgetProvider::class.java,
                        ACTION_MARK_PRAYED,
                        prayer
                    )
                )
                val state = when {
                    PrayerManager.isPrayed(context, prayer) -> R.string.widget_state_prayed
                    prayer == activePrayer -> R.string.widget_state_due
                    else -> R.string.widget_state_upcoming
                }
                val description = context.getString(
                    R.string.widget_row_desc_format,
                    prayer,
                    prayerTimeLabel(PrayerManager.getPrayerTimeMinutes(context, prayer)),
                    context.getString(state)
                ) + if (markable) {
                    ". " + context.getString(R.string.widget_row_tap_hint)
                } else {
                    ""
                }
                views.setWidgetDescription(rowId, description)
            }

            val markable = PrayerManager.PRAYERS.find { PrayerManager.canMarkPrayed(context, it) }
            val nextPrayer = nextPrayerName(context)
            val status = when {
                markable != null -> context.getString(R.string.widget_grid_ready_format, markable)
                PrayerManager.allPrayedToday(context) -> context.getString(R.string.all_caught_up)
                // The time would push the header past the streak pill at 2x2,
                // and every row already shows its own time.
                nextPrayer != null -> context.getString(R.string.widget_next_format, nextPrayer)
                else -> context.getString(R.string.widget_no_prayer_set)
            }
            views.setTextViewText(R.id.gridWidgetStatus, status)
            views.setOnClickPendingIntent(R.id.gridWidgetRoot, openAppPendingIntent(context))
            return views
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        if (PrayerManager.isAutoLocationEnabled(context)) {
            LocationUpdateWorker.schedule(context)
        }
        val views = buildViews(context)
        for (id in appWidgetIds) {
            appWidgetManager.updateAppWidget(id, views)
        }
        WidgetRefreshScheduler.scheduleNext(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_MARK_PRAYED) {
            val prayer = intent.getStringExtra(EXTRA_PRAYER)
            if (prayer != null && PrayerManager.canMarkPrayed(context, prayer)) {
                PrayerManager.markPrayed(context, prayer)
                refreshAll(context)
                PrayerWidgetProvider.refreshAll(context)
                WidgetRefreshScheduler.scheduleNext(context)
            }
        }
    }
}
