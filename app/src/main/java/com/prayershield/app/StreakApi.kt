package com.prayershield.app

import android.content.Context
import android.util.Base64
import androidx.core.content.edit
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.Locale

/**
 * Publishes a streak snapshot to the Prayer Shield streak API.
 *
 * The handle and its secret are generated on this device and stay in the local
 * preferences (which are already excluded from backups). The server only ever
 * sees the secret's SHA-256, and nothing is sent unless the user taps publish —
 * there is no background sync, worker or polling.
 */
object StreakApi {

    private const val BASE_URL = "https://prayer-shield-streak-api-2vvten-preview.freebuff.site"
    private const val PREFS = "prayer_shield_prefs"
    private const val KEY_HANDLE = "streak_handle"
    private const val KEY_SECRET = "streak_secret"
    private const val TIMEOUT_MS = 12_000
    private const val ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"

    private val random = SecureRandom()

    /** The public page for this device's handle, or null until it has published once. */
    fun publicUrl(context: Context): String? =
        handle(context)?.let { pageUrl(it) }

    fun publish(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        var handle = prefs.getString(KEY_HANDLE, null)
        var secret = prefs.getString(KEY_SECRET, null)

        if (handle == null || secret == null) {
            handle = newHandle(context)
            secret = newSecret()
            prefs.edit {
                putString(KEY_HANDLE, handle)
                putString(KEY_SECRET, secret)
            }
        }

        val body = JSONObject().apply {
            put("name", PrayerManager.getUserName(context).take(40))
            put("streak", PrayerManager.getCurrentStreak(context))
            put("best", PrayerManager.getBestStreak(context))
            put("days", PrayerManager.getCompletedDates(context).size)
            put(
                "beads",
                PrayerManager.PRAYERS.joinToString("") {
                    if (PrayerManager.isPrayed(context, it)) "1" else "0"
                }
            )
        }

        val connection = (URL("$BASE_URL/v1/streaks/$handle").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            doOutput = true
            setRequestProperty("content-type", "application/json")
            setRequestProperty("x-streak-key", secret)
        }

        return try {
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = connection.responseCode
            when {
                code in 200..299 -> pageUrl(handle)
                // Published moments ago; the snapshot on the server is already current.
                code == 429 -> pageUrl(handle)
                code == 403 -> throw IOException("That handle belongs to another device.")
                else -> throw IOException("Could not publish (server said $code).")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun pageUrl(handle: String) = "$BASE_URL/v1/streaks/$handle"

    private fun handle(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_HANDLE, null)

    private fun newHandle(context: Context): String {
        val base = PrayerManager.getUserName(context)
            .lowercase(Locale.US)
            .filter { it in 'a'..'z' || it in '0'..'9' }
            .take(12)
            .ifBlank { "friend" }
        val suffix = (1..5).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")
        return "$base-$suffix"
    }

    private fun newSecret(): String =
        ByteArray(32)
            .also { random.nextBytes(it) }
            .let {
                Base64.encodeToString(
                    it,
                    Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
                )
            }
}
