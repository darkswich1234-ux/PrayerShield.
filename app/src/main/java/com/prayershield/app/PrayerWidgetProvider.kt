package com.prayershield.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews

class PrayerWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_MARK_PRAYED = "com.prayershield.app.ACTION_MARK_PRAYED_WIDGET"
        const val EXTRA_PRAYER = "extra_prayer"

        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, PrayerWidgetProvider::class.java)
            )
            if (ids.isNotEmpty()) {
                val intent = Intent(context, PrayerWidgetProvider::class.java)
                intent.action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                context.sendBroadcast(intent)
            }
        }

        /**
         * Builds the full widget content. [onUpdate] renders this into each
         * widget id; the debug render harness uses the same function so what it
         * shows is exactly what the launcher shows.
         */
        internal fun buildViews(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.prayer_widget)

            val activePrayer = PrayerManager.activeUnprayedWindow(context)
            val streak = PrayerManager.getCurrentStreak(context)
            views.setTextViewText(R.id.widgetStreak, streak.toString())
            views.applyPrayerDots(context, activePrayer)

            val markable = PrayerManager.PRAYERS.find { PrayerManager.canMarkPrayed(context, it) }
            val nextPrayer = nextPrayerName(context)
            val nextTime = nextPrayer?.let {
                prayerTimeLabel(PrayerManager.getPrayerTimeMinutes(context, it))
            }

            when {
                markable != null -> {
                    // Just the prayer name: at a 2x1 cell the headline has ~90dp
                    // beside the streak pill, so "Dhuhr is ready" would ellipsize.
                    views.setTextViewText(R.id.widgetTitle, markable)
                    views.setTextViewText(
                        R.id.widgetSubtitle,
                        context.getString(R.string.widget_unlock_hint)
                    )
                    views.setTextViewText(
                        R.id.widgetMarkButton,
                        context.getString(R.string.widget_mark_chip_short)
                    )
                    views.setViewVisibility(R.id.widgetMarkButton, View.VISIBLE)
                    val markPending = markPendingIntent(
                        context,
                        PrayerWidgetProvider::class.java,
                        ACTION_MARK_PRAYED,
                        markable
                    )
                    views.setOnClickPendingIntent(R.id.widgetMarkButton, markPending)
                    views.setWidgetDescription(
                        R.id.widgetMarkButton,
                        context.getString(R.string.widget_mark_button_format, markable)
                    )
                }
                PrayerManager.allPrayedToday(context) -> {
                    views.setTextViewText(
                        R.id.widgetTitle,
                        context.getString(R.string.all_caught_up)
                    )
                    views.setTextViewText(
                        R.id.widgetSubtitle,
                        if (nextPrayer != null && nextTime != null) {
                            context.getString(
                                R.string.widget_next_time_format,
                                nextPrayer,
                                nextTime
                            )
                        } else {
                            context.getString(R.string.all_caught_up_sub)
                        }
                    )
                    views.setViewVisibility(R.id.widgetMarkButton, View.GONE)
                }
                nextPrayer != null && nextTime != null -> {
                    views.setTextViewText(
                        R.id.widgetTitle,
                        context.getString(R.string.widget_next_format, nextPrayer)
                    )
                    views.setTextViewText(
                        R.id.widgetSubtitle,
                        context.getString(R.string.widget_starts_at_format, nextTime)
                    )
                    views.setViewVisibility(R.id.widgetMarkButton, View.GONE)
                }
                else -> {
                    views.setTextViewText(
                        R.id.widgetTitle,
                        context.getString(R.string.widget_no_prayer_set)
                    )
                    views.setTextViewText(R.id.widgetSubtitle, "")
                    views.setViewVisibility(R.id.widgetMarkButton, View.GONE)
                }
            }

            views.setOnClickPendingIntent(R.id.widgetRoot, openAppPendingIntent(context))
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
                PrayerGridWidgetProvider.refreshAll(context)
                WidgetRefreshScheduler.scheduleNext(context)
            }
        }
    }
}
