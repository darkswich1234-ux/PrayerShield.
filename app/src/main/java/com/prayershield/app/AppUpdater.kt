package com.prayershield.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** A published release, as the project's GitHub releases describe it. */
data class AppRelease(
    val version: String,
    val apkUrl: String,
    val sizeBytes: Long
)

/**
 * Installs new versions straight from the project's public GitHub releases, so an
 * installed copy can move forward without a computer or a downloads folder.
 *
 * Only public release metadata and the APK itself are fetched; nothing on the
 * phone is uploaded, and the app never installs anything silently — Android's own
 * installer always asks the user first.
 */
object AppUpdater {

    private const val RELEASES_API =
        "https://api.github.com/repos/darkswich1234-ux/PrayerShield./releases/latest"
    private const val TIMEOUT_MS = 20_000
    private const val DOWNLOAD_TIMEOUT_MS = 60_000
    private const val APK_MIME = "application/vnd.android.package-archive"

    /** The version this build was compiled with, straight from Gradle. */
    val installedVersion: String get() = BuildConfig.VERSION_NAME

    /**
     * The newest published release when it is later than [current], otherwise null.
     * Throws an IOException with a readable message when GitHub cannot be reached.
     */
    suspend fun checkNewer(current: String = installedVersion): AppRelease? =
        withContext(Dispatchers.IO) {
            val connection = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("accept", "application/vnd.github+json")
                setRequestProperty("user-agent", "PrayerShield/$current")
            }
            try {
                when (val code = connection.responseCode) {
                    in 200..299 -> Unit
                    403, 429 -> throw IOException(
                        "GitHub is limiting update checks right now. Try again later."
                    )
                    404 -> throw IOException("No release has been published yet.")
                    else -> throw IOException("GitHub answered with code $code.")
                }
                val release = JSONObject(
                    connection.inputStream.bufferedReader().use { it.readText() }
                )
                val tag = release.optString("tag_name").trim()
                val apk = pickApk(release, tag) ?: return@withContext null
                if (!isNewer(tag, current)) return@withContext null
                AppRelease(
                    version = tag.trim().removePrefix("v").removePrefix("V"),
                    apkUrl = apk.optString("browser_download_url"),
                    sizeBytes = apk.optLong("size")
                )
            } finally {
                connection.disconnect()
            }
        }

    /** True when [candidate] names a later version than [current]. */
    fun isNewer(candidate: String, current: String): Boolean {
        val newer = numberParts(candidate)
        val older = numberParts(current)
        if (newer.isEmpty() || older.isEmpty()) return false
        for (index in 0 until maxOf(newer.size, older.size)) {
            val left = newer.getOrElse(index) { 0 }
            val right = older.getOrElse(index) { 0 }
            if (left != right) return left > right
        }
        return false
    }

    /**
     * Downloads the release APK into the cache and returns it. [onProgress] gets
     * 0..100. Anything without the zip header every APK starts with is discarded
     * instead of being handed to the installer.
     */
    suspend fun download(
        context: Context,
        release: AppRelease,
        onProgress: (Int) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, "PrayerShield-${release.version}.apk")
        val partial = File(dir, "PrayerShield-${release.version}.apk.part")

        if (release.sizeBytes > 0 && target.length() == release.sizeBytes) {
            onProgress(100)
            return@withContext target
        }

        val connection = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = DOWNLOAD_TIMEOUT_MS
            setRequestProperty("accept", "application/octet-stream")
            setRequestProperty("user-agent", "PrayerShield/$installedVersion")
        }

        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("Download failed (GitHub said $code).")
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: release.sizeBytes

            connection.inputStream.use { input ->
                partial.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var copied = 0L
                    var reported = -1
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        copied += read
                        if (total > 0) {
                            val percent = ((copied * 100) / total).toInt().coerceIn(0, 100)
                            if (percent != reported) {
                                reported = percent
                                onProgress(percent)
                            }
                        }
                    }
                }
            }

            if (partial.length() < 1024) throw IOException("The download came back empty.")
            val header = partial.inputStream().use { stream -> ByteArray(2).also { stream.read(it) } }
            if (header[0] != 'P'.code.toByte() || header[1] != 'K'.code.toByte()) {
                throw IOException("That download was not an APK.")
            }
            if (target.exists()) target.delete()
            if (!partial.renameTo(target)) throw IOException("Could not save the download.")
            onProgress(100)
            target
        } finally {
            connection.disconnect()
            if (partial.exists()) partial.delete()
        }
    }

    /**
     * Hands the APK to Android's installer. False means install permission is
     * missing and the system settings screen for it was opened instead.
     */
    fun install(context: Context, apk: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, APK_MIME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return true
    }

    /** Prefers the asset named after the tag, and falls back to any APK attached. */
    private fun pickApk(release: JSONObject, tag: String): JSONObject? {
        val assets = release.optJSONArray("assets") ?: return null
        val apks = (0 until assets.length())
            .mapNotNull { assets.optJSONObject(it) }
            .filter {
                it.optString("name").endsWith(".apk", ignoreCase = true) &&
                    it.optString("browser_download_url").isNotBlank()
            }
        val version = tag.removePrefix("v").removePrefix("V")
        return apks.firstOrNull {
            it.optString("name").equals("PrayerShield-$version.apk", ignoreCase = true)
        } ?: apks.firstOrNull()
    }

    /** "v2.4-dev" and "2.4" both read as 2.4; a missing part counts as zero. */
    private fun numberParts(version: String) = version.trim()
        .removePrefix("v")
        .removePrefix("V")
        .split('.', '-', '+')
        .map { it.takeWhile(Char::isDigit) }
        .takeWhile { it.isNotEmpty() }
        .map { it.toIntOrNull() ?: 0 }
}
