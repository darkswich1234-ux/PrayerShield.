package com.prayershield.app

import android.content.Context
import android.util.Base64
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

data class LeagueEntry(
    val rank: Int,
    val name: String,
    val streak: Int,
    val week: Int,
    val handle: String = ""
)

/** One posture held during a guided prayer, as the detector saw it. */
data class CoachStep(val position: String, val seconds: Int, val confidence: Float = 0.9f)

/** A still from the camera, kept only to send with the coaching request. */
data class CoachFrame(val position: String, val image: String)

sealed interface CoachResult {
    data class Tips(val tips: List<String>) : CoachResult
    data class NotConfigured(val message: String) : CoachResult
    data class QuotaExceeded(val limit: Int) : CoachResult
    data class Failed(val message: String) : CoachResult
}

/**
 * Keeps the public streak in sync with the local one.
 *
 * A random handle and secret are generated on this device the first time the app
 * needs them and stay in the local preferences (which are excluded from backups).
 * Publishing happens on its own after the app opens or a prayer is marked, at most
 * once every ten minutes — there is no upload button and no background service.
 */
object StreakApi {

    private const val BASE_URL = "https://prayer-shield-streak-api-2vvten.freebuff.site"
    private const val PREFS = "prayer_shield_prefs"
    private const val KEY_HANDLE = "streak_handle"
    private const val KEY_SECRET = "streak_secret"
    private const val KEY_LAST_PUBLISH = "streak_last_publish"
    private const val KEY_PAUSED = "streak_publish_paused"
    private const val TIMEOUT_MS = 12_000
    private const val PUBLISH_GAP_MS = 10 * 60 * 1000L
    private const val ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"
    private const val KEY_LEAGUE_NAME = "league_name"
    const val MAX_LEAGUE_NAME = 24

    private val random = SecureRandom()

    /** The random league name for this install, created on first use. */
    fun handle(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(KEY_HANDLE, null)?.let { return it }

        val generated = "ps-" + (1..8).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")
        val secret = newSecret()
        prefs.edit {
            putString(KEY_HANDLE, generated)
            putString(KEY_SECRET, secret)
        }
        return generated
    }

    fun publicUrl(context: Context): String = pageUrl(handle(context))

    /** The optional name the user picked for the leaderboard; empty means the handle. */
    fun leagueName(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LEAGUE_NAME, null)
            ?.trim()
            .orEmpty()

    /** Saves the leaderboard name, or clears it back to the handle when blank. */
    fun setLeagueName(context: Context, name: String) {
        val cleaned = sanitizeLeagueName(name)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            if (cleaned.isEmpty()) remove(KEY_LEAGUE_NAME) else putString(KEY_LEAGUE_NAME, cleaned)
        }
    }

    /**
     * Same character set the Worker accepts, applied before saving so the name
     * the dialog shows is exactly the name the leaderboard will show.
     */
    fun sanitizeLeagueName(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("[^\\p{L}\\p{N} ._'-]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAX_LEAGUE_NAME)
            .trim()
        // Punctuation alone is not a name; let it fall back to the handle.
        return if (cleaned.any { it.isLetterOrDigit() }) cleaned else ""
    }

    /** What the leaderboard shows: the chosen name, otherwise the random handle. */
    fun displayName(context: Context): String = leagueName(context).ifBlank { handle(context) }

    /**
     * Publishes in the background, throttled. Failures are swallowed on purpose:
     * the local streak is the source of truth, the public one catches up later.
     */
    suspend fun autoPublish(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_PAUSED, false)) return
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_LAST_PUBLISH, 0L) < PUBLISH_GAP_MS) return

        val published = withContext(Dispatchers.IO) { runCatching { publish(context) }.isSuccess }
        if (published) {
            prefs.edit { putLong(KEY_LAST_PUBLISH, now) }
        }
    }

    /** True once the user removed their public streak; blocks background publishing. */
    fun isPublishingPaused(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_PAUSED, false)

    fun setPublishingPaused(context: Context, paused: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(KEY_PAUSED, paused) }
    }

    /**
     * Deletes the published row using the handle's own key, then keeps publishing off.
     * A 404 counts as success: the row is already gone, which is the requested end state.
     */
    suspend fun unpublish(context: Context): Boolean = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val handle = handle(context)
        val secret = prefs.getString(KEY_SECRET, null) ?: newSecret().also {
            prefs.edit { putString(KEY_SECRET, it) }
        }

        val connection = open("$BASE_URL/v1/streaks/$handle", "DELETE").apply {
            setRequestProperty("x-streak-key", secret)
        }

        try {
            when (val code = connection.responseCode) {
                in 200..299, 404 -> {
                    setPublishingPaused(context, true)
                    true
                }
                403 -> throw IOException("This league name belongs to another device.")
                else -> throw IOException("Could not remove it (server said $code).")
            }
        } finally {
            connection.disconnect()
        }
    }

    /** Publishes right now and switches background publishing back on. Blocking call. */
    suspend fun republish(context: Context): String = withContext(Dispatchers.IO) {
        val url = publish(context)
        setPublishingPaused(context, false)
        url
    }

    /** Publishes right now, even if the background throttle is still running. */
    suspend fun syncNow(context: Context): String = withContext(Dispatchers.IO) {
        val url = publish(context, throwOnThrottle = true)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putLong(KEY_LAST_PUBLISH, System.currentTimeMillis())
        }
        url
    }

    fun publish(context: Context, throwOnThrottle: Boolean = false): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val handle = handle(context)
        val secret = prefs.getString(KEY_SECRET, null) ?: newSecret().also {
            prefs.edit { putString(KEY_SECRET, it) }
        }

        val body = JSONObject().apply {
            // The public identity is the leaderboard name the user picked, or the
            // generated handle by default. The real name never goes out unless the
            // user typed it into that field.
            put("name", displayName(context))
            put("streak", PrayerManager.getCurrentStreak(context))
            put("best", PrayerManager.getBestStreak(context))
            put("days", PrayerManager.getCompletedDates(context).size)
            put("week", weekCount(context))
            put(
                "beads",
                PrayerManager.PRAYERS.joinToString("") {
                    if (PrayerManager.isPrayed(context, it)) "1" else "0"
                }
            )
        }

        val connection = open("$BASE_URL/v1/streaks/$handle", "POST").apply {
            doOutput = true
            setRequestProperty("content-type", "application/json")
            setRequestProperty("x-streak-key", secret)
        }

        return try {
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
            when (val code = connection.responseCode) {
                in 200..299 -> pageUrl(handle)
                // Published moments ago; the stored snapshot is already current.
                // A name change wants to know it did not land yet, so the screen can
                // say it will appear at the next update instead of claiming success.
                429 -> if (throwOnThrottle) {
                    throw IOException("The leaderboard updated a moment ago.")
                } else {
                    pageUrl(handle)
                }
                403 -> throw IOException("This league name belongs to another device.")
                else -> throw IOException("Could not publish (server said $code).")
            }
        } finally {
            connection.disconnect()
        }
    }

    suspend fun leaderboard(): List<LeagueEntry> = withContext(Dispatchers.IO) {
        val connection = open("$BASE_URL/v1/leaderboard", "GET")
        try {
            if (connection.responseCode !in 200..299) throw IOException("Could not load the race.")
            val payload = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val entries = payload.optJSONArray("entries") ?: return@withContext emptyList()
            (0 until entries.length()).map { index ->
                val entry = entries.getJSONObject(index)
                LeagueEntry(
                    rank = entry.optInt("rank", index + 1),
                    name = entry.optString("name", "—"),
                    streak = entry.optInt("streak"),
                    week = entry.optInt("week"),
                    handle = entry.optString("handle", "")
                )
            }
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Asks the Worker for coaching on a finished session. Only timings are sent; the
     * AI key lives on the server, so the worst case here is a "not configured" answer.
     */
    suspend fun coach(
        context: Context,
        session: List<CoachStep>,
        frames: List<CoachFrame> = emptyList()
    ): CoachResult = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val handle = handle(context)
        val secret = prefs.getString(KEY_SECRET, null) ?: newSecret().also {
            prefs.edit { putString(KEY_SECRET, it) }
        }

        val payload = JSONObject().apply {
            put("handle", handle)
            put(
                "session",
                JSONArray().apply {
                    session.forEach { step ->
                        put(
                            JSONObject().apply {
                                put("position", step.position)
                                put("seconds", step.seconds)
                                put("confidence", step.confidence.toDouble())
                            }
                        )
                    }
                }
            )
            put(
                "frames",
                JSONArray().apply {
                    frames.forEach { frame ->
                        put(
                            JSONObject().apply {
                                put("position", frame.position)
                                put("image", frame.image)
                            }
                        )
                    }
                }
            )
        }

        val connection = open("$BASE_URL/v1/coach", "POST").apply {
            doOutput = true
            setRequestProperty("content-type", "application/json")
            setRequestProperty("x-streak-key", secret)
        }

        try {
            connection.outputStream.use { it.write(payload.toString().toByteArray()) }
            val code = connection.responseCode
            val text = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }
                .orEmpty()
            val body = runCatching { JSONObject(text) }.getOrNull()

            when {
                code in 200..299 -> {
                    val array = body?.optJSONArray("tips")
                    val tips = buildList {
                        if (array != null) for (index in 0 until array.length()) {
                            array.optString(index).takeIf { it.isNotBlank() }?.let { add(it) }
                        }
                    }
                    if (tips.isEmpty()) CoachResult.Failed("No tips came back. Try again.")
                    else CoachResult.Tips(tips)
                }
                code == 503 -> CoachResult.NotConfigured(
                    body?.optString("message").orEmpty().ifBlank { "Coaching is not set up yet." }
                )
                code == 429 && body?.optString("error") == "quota_exceeded" ->
                    CoachResult.QuotaExceeded(body.optInt("limit", 5))

                code == 429 -> CoachResult.Failed(
                    body?.optString("message").orEmpty()
                        .ifBlank { "Coaching is busy right now. Try again in a minute." }
                )
                code == 403 -> CoachResult.Failed("This league name belongs to another device.")
                // The model answered, but the server dropped it for not quoting the timings.
                code == 502 && body?.optString("error") == "no_tips" -> CoachResult.Failed(
                    "The AI answered without quoting your measured timings, so no tips were " +
                        "kept. Try again."
                )
                else -> CoachResult.Failed("Coaching is unavailable right now (server said $code).")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun open(url: String, method: String) =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("accept", "application/json")
        }

    private fun pageUrl(handle: String) = "$BASE_URL/v1/streaks/$handle"

    /** Days completed since Monday, which is what the weekly race ranks. */
    private fun weekCount(context: Context): Int {
        val completed = PrayerManager.getCompletedDates(context)
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance().apply {
            firstDayOfWeek = Calendar.MONDAY
            set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
        }
        var count = 0
        repeat(7) {
            if (completed.contains(format.format(cal.time))) count++
            cal.add(Calendar.DATE, 1)
        }
        return count
    }

    private fun newSecret(): String =
        ByteArray(32)
            .also { random.nextBytes(it) }
            .let { Base64.encodeToString(it, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP) }
}
