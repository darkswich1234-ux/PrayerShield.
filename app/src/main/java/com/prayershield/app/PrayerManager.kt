package com.prayershield.app

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import java.text.SimpleDateFormat
import java.util.*

/**
 * Central place for all app state: prayer times, which apps are blocked,
 * and whether each prayer has been marked "done" today.
 */
object PrayerManager {

    private const val PREFS = "prayer_shield_prefs"
    const val REMINDER_CHANNEL = "prayer_reminders"
    const val SILENT_REMINDER_CHANNEL = "prayer_reminders_silent"
    const val SETUP_CHANNEL = "blocking_setup"
    private const val BLOCKER_PROMPT_DATE = "blocker_prompt_date"
    private const val TIMES_UPDATED_AT = "prayer_times_updated_at"
    private const val LOCATION_PROMPT_DATE = "location_prompt_date"
    val PRAYERS = listOf("Fajr", "Dhuhr", "Asr", "Maghrib", "Isha")

    // Default times in "minutes since midnight"
    private val DEFAULT_TIMES = mapOf(
        "Fajr" to (5 * 60),
        "Dhuhr" to (13 * 60),
        "Asr" to (16 * 60 + 30),
        "Maghrib" to (19 * 60),
        "Isha" to (20 * 60 + 30),
    )

    // How long after a prayer's start time the block window stays active if not marked prayed
    const val GRACE_MINUTES = 6 * 60 

    // Packages that should never be blocked
    val ALWAYS_ALLOWED = setOf(
        "com.prayershield.app",
        "com.sleepshield.app",
        "com.android.systemui",
        "com.android.settings",
        "com.android.dialer",
        "com.google.android.dialer",
        "com.android.phone",
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun yesterdayKey(): String {
        val cal = Calendar.getInstance()
        cal.add(Calendar.DATE, -1)
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
    }

    fun getPrayerTimeMinutes(context: Context, prayer: String): Int {
        return prefs(context).getInt("time_$prayer", DEFAULT_TIMES[prayer] ?: 0)
    }

    fun setPrayerTimeMinutes(context: Context, prayer: String, minutes: Int) {
        prefs(context).edit { putInt("time_$prayer", minutes) }
    }

    /**
     * The six-hourly update runs in the background, and Android only allows that
     * with "Allow all the time" location. With "While using the app" the worker
     * cannot read a fix at all, so the app has to say so instead of keeping the
     * old times without a word.
     */
    fun hasBackgroundLocation(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    }

    /** True when automatic times are switched on but cannot run in the background. */
    fun isAutoLocationStuck(context: Context): Boolean =
        isAutoLocationEnabled(context) && !hasBackgroundLocation(context)

    /** When the times last came from a location fix; 0 when that has never happened. */
    fun getPrayerTimesUpdatedAt(context: Context): Long = prefs(context).getLong(TIMES_UPDATED_AT, 0L)

    fun markPrayerTimesUpdated(context: Context) {
        prefs(context).edit { putLong(TIMES_UPDATED_AT, System.currentTimeMillis()) }
    }

    /** At most one "allow all the time" prompt a day, like the blocker prompt. */
    fun shouldPromptBackgroundLocation(context: Context): Boolean =
        isAutoLocationStuck(context) &&
            prefs(context).getString(LOCATION_PROMPT_DATE, null) != todayKey()

    fun markBackgroundLocationPrompted(context: Context) {
        prefs(context).edit { putString(LOCATION_PROMPT_DATE, todayKey()) }
    }

    fun getUserName(context: Context): String {
        return prefs(context).getString("user_name", "") ?: ""
    }

    fun setUserName(context: Context, name: String) {
        prefs(context).edit { putString("user_name", name) }
    }

    fun isPrayed(context: Context, prayer: String): Boolean {
        return isPrayedOnDate(context, prayer, todayKey())
    }

    private fun isPrayedOnDate(context: Context, prayer: String, date: String): Boolean {
        val storedDate = prefs(context).getString("prayed_date_$prayer", "")
        return storedDate == date
    }

    fun markPrayed(context: Context, prayer: String) {
        // If we are currently in a wrap-around window from yesterday, mark it for yesterday.
        val nowMinutes = currentMinutes()
        val start = getPrayerTimeMinutes(context, prayer)
        val targetDate = if (nowMinutes < start && isTimeInRange(nowMinutes, start, start + GRACE_MINUTES)) {
            yesterdayKey()
        } else {
            todayKey()
        }
        
        prefs(context).edit { putString("prayed_date_$prayer", targetDate) }
        recordDayCompletionIfNeeded(context, targetDate)
        syncStreak(context)
    }

    fun allPrayedToday(context: Context): Boolean {
        return allPrayedOnDate(context, todayKey())
    }

    private fun allPrayedOnDate(context: Context, date: String): Boolean {
        return PRAYERS.all { isAccountedOnDate(context, it, date) }
    }

    /**
     * Whether Fajr is exempt: many people do not pick up their phone on waking, so
     * skipping it keeps the day (and the streak) from breaking for that reason alone.
     */
    fun isFajrSkipped(context: Context): Boolean {
        return prefs(context).getBoolean("skip_fajr", false)
    }

    fun setSkipFajr(context: Context, skip: Boolean) {
        prefs(context).edit { putBoolean("skip_fajr", skip) }
        val today = todayKey()
        if (skip) {
            recordDayCompletionIfNeeded(context, today)
        } else if (!allPrayedOnDate(context, today)) {
            // The exemption may have been what completed today; revoke the day with it.
            val completed = HashSet(getCompletedDates(context))
            if (completed.remove(today)) {
                prefs(context).edit { putStringSet(COMPLETED_DATES, completed) }
            }
        }
        syncStreak(context)
    }

    /** Prayed, or exempt for the day. This is what the streak counts. */
    fun isAccounted(context: Context, prayer: String): Boolean {
        return isAccountedOnDate(context, prayer, todayKey())
    }

    private fun isAccountedOnDate(context: Context, prayer: String, date: String): Boolean {
        if (isPrayedOnDate(context, prayer, date)) return true
        return prayer == "Fajr" && isFajrSkipped(context)
    }

    private fun recordDayCompletionIfNeeded(context: Context, date: String) {
        if (!allPrayedOnDate(context, date)) return
        val completed = HashSet(prefs(context).getStringSet("completed_dates", emptySet()) ?: emptySet())
        completed.add(date)
        prefs(context).edit { putStringSet("completed_dates", completed) }
    }

    // ---- Streak rewards -------------------------------------------------

    private const val COMPLETED_DATES = "completed_dates"
    private const val FROZEN_DATES = "frozen_dates"
    private const val FREEZES_EARNED = "freezes_earned"
    private const val DAYS_PER_FREEZE = 7
    const val MAX_FREEZES = 2

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    fun getCompletedDates(context: Context): Set<String> =
        prefs(context).getStringSet(COMPLETED_DATES, emptySet()) ?: emptySet()

    fun getFrozenDates(context: Context): Set<String> =
        prefs(context).getStringSet(FROZEN_DATES, emptySet()) ?: emptySet()

    /** Days that keep the chain alive: fully prayed, or covered by a freeze. */
    private fun keptDates(context: Context): Set<String> =
        HashSet(getCompletedDates(context)).apply { addAll(getFrozenDates(context)) }

    fun getFreezesEarned(context: Context): Int = prefs(context).getInt(FREEZES_EARNED, 0)

    fun getAvailableFreezes(context: Context): Int =
        (getFreezesEarned(context) - getFrozenDates(context).size).coerceIn(0, MAX_FREEZES)

    fun getDaysUntilNextFreeze(context: Context): Int {
        if (getFreezesEarned(context) >= MAX_FREEZES) return 0
        return DAYS_PER_FREEZE - (getCompletedDates(context).size % DAYS_PER_FREEZE)
    }

    /**
     * Recomputes earned freezes and, when a streak was running into yesterday
     * and yesterday was missed, spends one freeze to protect it. Called on open
     * and after marking a prayer; it is the only writer of [FROZEN_DATES].
     */
    fun syncStreak(context: Context) {
        val completed = getCompletedDates(context).size
        val earned = minOf(MAX_FREEZES, completed / DAYS_PER_FREEZE)
        if (earned != getFreezesEarned(context)) {
            prefs(context).edit { putInt(FREEZES_EARNED, earned) }
        }

        if (completed == 0) return

        // A day that was frozen and later completed no longer needs the freeze.
        val frozenDates = HashSet(getFrozenDates(context))
        val alreadyCompleted = getCompletedDates(context)
        val refundable = frozenDates.filter { alreadyCompleted.contains(it) }.toSet()
        if (refundable.isNotEmpty()) {
            frozenDates.removeAll(refundable)
            prefs(context).edit { putStringSet(FROZEN_DATES, frozenDates) }
        }

        val kept = keptDates(context)
        // Never freeze a day that is already complete — that would spend a freeze
        // on nothing, which is exactly what the refund above undid.
        if (kept.contains(yesterdayKey())) return
        if (getAvailableFreezes(context) <= 0) return

        val dayBefore = Calendar.getInstance().apply { add(Calendar.DATE, -2) }
        val streakWasRunning = kept.contains(dateFormat.format(dayBefore.time))
        if (!streakWasRunning) return

        val frozen = HashSet(getFrozenDates(context)).apply { add(yesterdayKey()) }
        prefs(context).edit { putStringSet(FROZEN_DATES, frozen) }
    }

    fun getCurrentStreak(context: Context): Int {
        val kept = keptDates(context)
        val cal = Calendar.getInstance()
        val nowMinutes = currentMinutes()

        if (!kept.contains(todayKey())) {
            if (nowMinutes < 4 * 60 && !kept.contains(yesterdayKey())) {
                // Early morning grace: yesterday can still be finished.
                cal.add(Calendar.DATE, -2)
            } else {
                cal.add(Calendar.DATE, -1)
            }
        }

        var streak = 0
        while (kept.contains(dateFormat.format(cal.time))) {
            streak++
            cal.add(Calendar.DATE, -1)
        }
        return streak
    }

    fun getBestStreak(context: Context): Int {
        val kept = keptDates(context)
        if (kept.isEmpty()) return 0
        val dates = kept.mapNotNull { runCatching { dateFormat.parse(it) }.getOrNull() }.sortedBy { it.time }
        if (dates.isEmpty()) return 0

        val cal = Calendar.getInstance().apply { time = dates.first() }
        val end = dates.last().time
        var run = 0
        var best = 0
        while (cal.timeInMillis <= end) {
            if (kept.contains(dateFormat.format(cal.time))) {
                run++
                if (run > best) best = run
            } else {
                run = 0
            }
            cal.add(Calendar.DATE, 1)
        }
        return best
    }

    fun isProtectSettingsEnabled(context: Context): Boolean {
        return prefs(context).getBoolean("protect_settings", false)
    }

    fun setProtectSettingsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean("protect_settings", enabled) }
    }

    fun getBlockedApps(context: Context): MutableSet<String> {
        return HashSet(prefs(context).getStringSet("blocked_apps", emptySet()) ?: emptySet())
    }

    fun setBlockedApps(context: Context, packages: Set<String>) {
        prefs(context).edit { putStringSet("blocked_apps", packages) }
    }

    fun activeUnprayedWindow(context: Context): String? {
        val nowMinutes = currentMinutes()
        for (prayer in PRAYERS) {
            val start = getPrayerTimeMinutes(context, prayer)
            val end = start + GRACE_MINUTES
            if (isTimeInRange(nowMinutes, start, end)) {
                // If nowMinutes < start, we are checking yesterday's instance of this prayer
                val checkDate = if (nowMinutes < start) yesterdayKey() else todayKey()
                if (!isPrayedOnDate(context, prayer, checkDate)) {
                    return prayer
                }
            }
        }
        return null
    }

    fun canMarkPrayed(context: Context, prayer: String): Boolean {
        val nowMinutes = currentMinutes()
        val prayerStart = getPrayerTimeMinutes(context, prayer)

        // Check if we are in the wrap-around window for YESTERDAY'S prayer
        if (nowMinutes < prayerStart && isTimeInRange(nowMinutes, prayerStart, prayerStart + GRACE_MINUTES)) {
            return !isPrayedOnDate(context, prayer, yesterdayKey())
        }

        // From the prayer's time onward it stays markable for the rest of the
        // day, so a prayer marked late still counts. Marking before the time
        // has arrived is never allowed.
        if (isPrayedOnDate(context, prayer, todayKey())) return false
        return nowMinutes >= prayerStart
    }

    private fun currentMinutes(): Int {
        val cal = Calendar.getInstance()
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }

    private fun isTimeInRange(now: Int, start: Int, end: Int): Boolean {
        val dayMinutes = 24 * 60
        return if (end <= dayMinutes) {
            now in start until end
        } else {
            now >= start || now < (end - dayMinutes)
        }
    }

    /**
     * Blocking only happens through the accessibility service, and Android
     * leaves it off after some app updates or a restore, so the app asks
     * people to switch it back on rather than failing silently.
     */
    fun isBlockerServiceEnabled(context: Context): Boolean {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE)
            as? android.view.accessibility.AccessibilityManager ?: return false
        val services = manager.getEnabledAccessibilityServiceList(
            android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK
        )
        return services.any { info ->
            val service = info.resolveInfo?.serviceInfo ?: return@any false
            service.packageName == context.packageName &&
                service.name == BlockerAccessibilityService::class.java.name
        }
    }

    /** At most one prompt a day, and only when there is something to block. */
    fun shouldPromptBlockerSetup(context: Context): Boolean {
        if (getBlockedApps(context).isEmpty()) return false
        if (isBlockerServiceEnabled(context)) return false
        return prefs(context).getString(BLOCKER_PROMPT_DATE, null) != todayKey()
    }

    fun markBlockerPrompted(context: Context) {
        prefs(context).edit { putString(BLOCKER_PROMPT_DATE, todayKey()) }
    }

    fun isAppBlockedNow(context: Context, packageName: String): Boolean {
        if (packageName in ALWAYS_ALLOWED) return false
        if (packageName !in getBlockedApps(context)) return false
        
        // Don't block during Safe Times (e.g. School)
        if (isSafeTimeActive(context)) return false
        
        return activeUnprayedWindow(context) != null
    }

    fun hasSeenTipDialog(context: Context): Boolean {
        return prefs(context).getBoolean("seen_tip_dialog", false)
    }

    fun setSeenTipDialog(context: Context) {
        prefs(context).edit { putBoolean("seen_tip_dialog", true) }
    }

    private const val AUTO_LOCATION_ENABLED = "auto_location_enabled"
    private const val UI_STYLE = "ui_style"
    private const val AMOLED_BLACK = "amoled_black"
    private const val DYNAMIC_STREAK_BACKGROUND = "dynamic_streak_background"
    private const val SAFE_TIMES_ENABLED = "safe_times_enabled"
    private const val SAFE_START_MINUTES = "safe_start_minutes"
    private const val SAFE_END_MINUTES = "safe_end_minutes"
    private const val SAFE_DAYS = "safe_days"

    fun isAutoLocationEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(AUTO_LOCATION_ENABLED, false)
    }

    fun setAutoLocationEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(AUTO_LOCATION_ENABLED, enabled) }
        if (enabled) {
            LocationUpdateWorker.schedule(context)
        }
    }

    fun getUiStyle(context: Context): String {
        return prefs(context).getString(UI_STYLE, "Classic") ?: "Classic"
    }

    fun setUiStyle(context: Context, style: String) {
        prefs(context).edit { putString(UI_STYLE, style) }
    }

    fun isAmoledBlackEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(AMOLED_BLACK, false)
    }

    fun setAmoledBlackEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(AMOLED_BLACK, enabled) }
    }

    fun isDynamicStreakBackgroundEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(DYNAMIC_STREAK_BACKGROUND, true)
    }

    fun setDynamicStreakBackgroundEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(DYNAMIC_STREAK_BACKGROUND, enabled) }
    }

    /**
     * When on, a prayer is only marked through the guided prayer session. It is the
     * default, and Settings turns it off for anyone who would rather just tap.
     */
    fun isGuidedMarkRequired(context: Context): Boolean {
        return prefs(context).getBoolean("guided_mark_required", true)
    }

    fun setGuidedMarkRequired(context: Context, required: Boolean) {
        prefs(context).edit { putBoolean("guided_mark_required", required) }
    }

    /**
     * Whether stills from the camera may be uploaded with a coaching request.
     * Off means tips are written from timings alone and no image leaves the phone.
     */
    fun sendStillsToAi(context: Context): Boolean {
        return prefs(context).getBoolean("coach_send_stills", true)
    }

    fun setSendStillsToAi(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean("coach_send_stills", enabled) }
    }

    /**
     * Which camera the guided prayer session uses: the back one is for a phone propped
     * up in front of you, the front one for a phone you can see yourself in.
     */
    fun useBackCamera(context: Context): Boolean {
        return prefs(context).getBoolean("guided_back_camera", false)
    }

    fun setUseBackCamera(context: Context, back: Boolean) {
        prefs(context).edit { putBoolean("guided_back_camera", back) }
    }

    /** Shown once, before the first guided prayer can send anything to the AI. */
    fun hasSeenAiDisclosure(context: Context): Boolean {
        return prefs(context).getBoolean("ai_disclosure_seen", false)
    }

    fun setSeenAiDisclosure(context: Context) {
        prefs(context).edit { putBoolean("ai_disclosure_seen", true) }
    }

    fun isSafeTimesEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(SAFE_TIMES_ENABLED, false)
    }

    fun setSafeTimesEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(SAFE_TIMES_ENABLED, enabled) }
    }

    fun getSafeStartTime(context: Context): Int {
        return prefs(context).getInt(SAFE_START_MINUTES, 8 * 60) // Default 8:00 AM
    }

    fun setSafeStartTime(context: Context, minutes: Int) {
        prefs(context).edit { putInt(SAFE_START_MINUTES, minutes) }
    }

    fun getSafeEndTime(context: Context): Int {
        return prefs(context).getInt(SAFE_END_MINUTES, 15 * 60) // Default 3:00 PM
    }

    fun setSafeEndTime(context: Context, minutes: Int) {
        prefs(context).edit { putInt(SAFE_END_MINUTES, minutes) }
    }

    /** Calendar.SUNDAY..SATURDAY (1..7) values. Safe Times only apply on these days. */
    fun getSafeDays(context: Context): Set<Int> {
        val stored = prefs(context).getString(SAFE_DAYS, null) ?: return (1..7).toSet()
        return stored.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
    }

    fun setSafeDays(context: Context, days: Set<Int>) {
        prefs(context).edit { putString(SAFE_DAYS, days.sorted().joinToString(",")) }
    }

    fun isSafeTimeActive(context: Context): Boolean {
        if (!isSafeTimesEnabled(context)) return false

        val start = getSafeStartTime(context)
        val end = getSafeEndTime(context)
        val now = currentMinutes()
        if (!isTimeInRange(now, start, end)) return false

        val days = getSafeDays(context)
        if (days.isEmpty()) return false
        val today = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK)
        // A window that crossed midnight belongs to the day it started on.
        val day = if (start > end && now < end) (today + 5) % 7 + 1 else today
        return days.contains(day)
    }

    /**
     * True when a reminder must stay quiet: during Safe Times (school/work),
     * or whenever the phone is on silent/vibrate or in Do Not Disturb.
     */
    fun shouldRemindSilently(context: Context): Boolean {
        if (isSafeTimeActive(context)) return true

        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audio != null && audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return true

        val notifications =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (notifications != null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            notifications.isNotificationPolicyAccessGranted &&
            notifications.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        ) {
            return true
        }
        return false
    }

    /**
     * Logic for the "Smart Reminder": If Duhr window ends (start of Asr)
     * BEFORE safe time ends (school ends), and Duhr isn't prayed,
     * the user might miss Duhr while in school.
     */
    fun shouldNotifyForPrayerBreak(context: Context): Boolean {
        if (!isSafeTimeActive(context)) return false
        if (isPrayed(context, "Dhuhr")) return false

        val asrStart = getPrayerTimeMinutes(context, "Asr")
        val safeEnd = getSafeEndTime(context)
        
        // If Asr starts before school ends, you're going to miss Duhr!
        return asrStart < safeEnd
    }

    fun notifyPrayerTimesChanged(context: Context) {
        val intent = Intent("com.prayershield.app.PRAYER_TIMES_CHANGED")
            .setPackage("com.sleepshield.app")
        context.sendBroadcast(intent)
        
        // Check for prayer break reminder
        if (shouldNotifyForPrayerBreak(context)) {
            sendPrayerBreakNotification(context)
        }

        // Edited or location-derived times must show up on the widgets now, not
        // at the next 30-minute tick.
        PrayerWidgetProvider.refreshAll(context)
        PrayerGridWidgetProvider.refreshAll(context)
        WidgetRefreshScheduler.scheduleNext(context)
    }

    private fun sendPrayerBreakNotification(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                return
            }
        }

        val silent = shouldRemindSilently(context)
        val builder = NotificationCompat.Builder(
            context,
            if (silent) SILENT_REMINDER_CHANNEL else REMINDER_CHANNEL
        )
            .setSmallIcon(R.drawable.ic_tab_prayer)
            .setContentTitle("Dhuhr Prayer Break")
            .setContentText("Dhuhr will end before school does. Ask to pray now!")
            .setPriority(
                if (silent) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_HIGH
            )
            .setSilent(silent)
            .setAutoCancel(true)
        if (silent) {
            // Below Android 8 there are no channels, so silence the notification itself.
            builder.setSound(null).setVibrate(null)
        }

        val notificationManager = NotificationManagerCompat.from(context)
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            notificationManager.notify(1001, builder.build())
        }
    }

    fun resetToday(context: Context) {
        prefs(context).edit {
            PRAYERS.forEach { prayer ->
                remove("prayed_date_$prayer")
            }
        }
    }
}
