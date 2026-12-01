package com.prayershield.app

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Moves the app's data to another phone without a computer.
 *
 * Everything the app keeps lives in one preferences file: prayer history, blocked
 * apps, prayer times, Safe Times, the streak identity and the settings. Android
 * backups deliberately skip that file, so this writes it to a file the user owns,
 * encrypted with a passphrase only they know. The file is unreadable without it,
 * and a wrong passphrase changes nothing on the phone.
 */
object DataBackup {

    /** Any file type: the contents are opaque once encrypted. */
    const val FILE_MIME = "application/octet-stream"
    const val MIN_PASSPHRASE = 8

    private const val PREFS_NAME = "prayer_shield_prefs"
    private const val FORMAT = "prayer-shield-backup"
    private const val VERSION = 1
    private const val KDF = "PBKDF2WithHmacSHA1"
    // Deliberately slow: the file carries the league key, so guessing the
    // passphrase has to cost real time. New exports use this count.
    private const val ITERATIONS = 600_000
    // The first build wrote 120k; accept that band so an older export still
    // opens, without letting a crafted file pin the phone for minutes.
    private const val MIN_ITERATIONS = 100_000
    private const val MAX_ITERATIONS = 2_000_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    // AES-256. The first build derived 128 bits; the envelope records the width
    // so an export from that build still opens.
    private const val KEY_BITS = 256
    private const val LEGACY_KEY_BITS = 128
    // A real export is tens of kilobytes; this only stops a picked file from
    // being read into memory without limit.
    private const val MAX_FILE_BYTES = 2 * 1024 * 1024

    class WrongPassphrase : Exception("Wrong passphrase")
    class NotABackup : Exception("Not a Prayer Shield backup")

    private val random = SecureRandom()

    fun suggestedName(): String =
        "prayer-shield-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".psbackup"

    /** Encrypts every preference into [uri]. Returns how many settings were written. */
    fun export(
        context: Context,
        uri: Uri,
        passphrase: String,
        prefs: SharedPreferences = preferences(context)
    ): Int {
        require(passphrase.length >= MIN_PASSPHRASE) {
            "Use at least $MIN_PASSPHRASE characters"
        }

        val all = prefs.all
        val payload = encodeEntries(all).toByteArray(StandardCharsets.UTF_8)

        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            deriveKey(passphrase, salt, ITERATIONS, KEY_BITS),
            GCMParameterSpec(TAG_BITS, iv)
        )
        val sealed = cipher.doFinal(payload)

        val envelope = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("kdf", KDF)
            .put("iterations", ITERATIONS)
            .put("keyBits", KEY_BITS)
            .put("salt", base64(salt))
            .put("iv", base64(iv))
            .put("data", base64(sealed))

        val stream = context.contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException("Could not open the file for writing")
        stream.use { it.write(envelope.toString().toByteArray(StandardCharsets.UTF_8)) }
        return all.size
    }

    /**
     * Decrypts [uri] and replaces every preference with its contents.
     *
     * [refresh] exists for the tests: they run the decryption and the preferences
     * write but have no widgets or alarms to notify.
     */
    fun import(
        context: Context,
        uri: Uri,
        passphrase: String,
        prefs: SharedPreferences = preferences(context),
        refresh: Boolean = true
    ): Int {
        val text = context.contentResolver.openInputStream(uri)
            ?.use { String(it.readAtMost(MAX_FILE_BYTES), StandardCharsets.UTF_8) }
            ?: throw IOException("Could not open the file")

        val envelope = readEnvelope(text)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        try {
            cipher.init(
                Cipher.DECRYPT_MODE,
                deriveKey(passphrase, envelope.salt, envelope.iterations, envelope.keyBits),
                GCMParameterSpec(TAG_BITS, envelope.iv)
            )
        } catch (e: GeneralSecurityException) {
            throw NotABackup()
        }
        val plain = try {
            cipher.doFinal(envelope.sealed)
        } catch (e: GeneralSecurityException) {
            throw WrongPassphrase()
        }

        val entries = try {
            decodeEntries(String(plain, StandardCharsets.UTF_8))
        } catch (e: Exception) {
            throw NotABackup()
        }

        // The file is fully decrypted and parsed before anything is written, so a
        // wrong passphrase or a damaged file leaves the current data untouched.
        val previous = prefs.all
        val editor = prefs.edit().clear()
        applyEntries(editor, entries)
        // commit() so the widgets and the next screen read the restored values now.
        if (!editor.commit()) {
            // commit() has already replaced the in-memory map even when the disk
            // write fails, so put the old values back before reporting the failure.
            val rollback = prefs.edit().clear()
            applyEntries(rollback, previous)
            val rolledBack = rollback.commit()
            throw IOException(
                if (rolledBack) {
                    "Could not save the restored settings; the old data was left in place."
                } else {
                    "Could not save the restored settings, and the old data may be incomplete."
                }
            )
        }

        // The data is already on disk. A widget or alarm failure must not turn a
        // successful restore into an error, so refreshing happens best-effort.
        if (refresh) runCatching { PrayerManager.notifyPrayerTimesChanged(context) }
        return entries.size
    }

    private fun deriveKey(
        passphrase: String,
        salt: ByteArray,
        iterations: Int,
        keyBits: Int
    ): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, keyBits)
        val bytes = try {
            SecretKeyFactory.getInstance(KDF).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return SecretKeySpec(bytes, "AES")
    }

    private class Envelope(
        val salt: ByteArray,
        val iv: ByteArray,
        val sealed: ByteArray,
        val iterations: Int,
        val keyBits: Int
    )

    /**
     * Validates every field before the key derivation runs, so a malformed file
     * is reported as "not a backup" instead of crashing or tying up the phone.
     */
    private fun readEnvelope(text: String): Envelope {
        val json = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw NotABackup()
        }
        if (json.optString("format") != FORMAT) throw NotABackup()
        if (json.optInt("version", 0) !in 1..VERSION) throw NotABackup()
        if (json.optString("kdf") != KDF) throw NotABackup()

        val iterations = json.optInt("iterations", ITERATIONS)
        if (iterations !in MIN_ITERATIONS..MAX_ITERATIONS) throw NotABackup()
        val keyBits = json.optInt("keyBits", LEGACY_KEY_BITS)
        if (keyBits != 128 && keyBits != 256) throw NotABackup()

        val salt = decodeField(json, "salt")
        val iv = decodeField(json, "iv")
        val sealed = decodeField(json, "data")
        if (salt.size != SALT_BYTES) throw NotABackup()
        if (iv.size != IV_BYTES) throw NotABackup()
        if (sealed.size <= TAG_BITS / 8) throw NotABackup()

        return Envelope(salt, iv, sealed, iterations, keyBits)
    }

    private fun decodeField(json: JSONObject, name: String): ByteArray =
        try {
            unBase64(json.getString(name))
        } catch (e: Exception) {
            throw NotABackup()
        }

    private fun applyEntries(editor: SharedPreferences.Editor, entries: Map<String, *>) {
        entries.forEach { (key, value) ->
            when (value) {
                is String -> editor.putString(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Set<*> -> editor.putStringSet(key, value.map { it.toString() }.toSet())
            }
        }
    }

    private fun InputStream.readAtMost(limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = read(chunk)
            if (read < 0) break
            total += read
            if (total > limit) throw NotABackup()
            out.write(chunk, 0, read)
        }
        return out.toByteArray()
    }

    /** Preferences keep their types, so sets and numbers come back as they were. */
    private fun encodeEntries(all: Map<String, *>): String {
        val entries = JSONArray()
        all.forEach { (key, value) ->
            val entry = JSONObject().put("k", key)
            when (value) {
                is String -> entry.put("t", "string").put("v", value)
                is Int -> entry.put("t", "int").put("v", value)
                is Long -> entry.put("t", "long").put("v", value)
                is Float -> entry.put("t", "float").put("v", value.toDouble())
                is Boolean -> entry.put("t", "boolean").put("v", value)
                is Set<*> -> entry.put("t", "set").put("v", JSONArray(value.map { it.toString() }))
                else -> return@forEach
            }
            entries.put(entry)
        }
        return JSONObject().put("entries", entries).toString()
    }

    private fun decodeEntries(json: String): Map<String, Any> {
        val entries = JSONObject(json).getJSONArray("entries")
        val restored = LinkedHashMap<String, Any>(entries.length())
        for (i in 0 until entries.length()) {
            val entry = entries.getJSONObject(i)
            val key = entry.getString("k")
            restored[key] = when (entry.getString("t")) {
                "string" -> entry.getString("v")
                "int" -> entry.getInt("v")
                "long" -> entry.getLong("v")
                "float" -> entry.getDouble("v").toFloat()
                "boolean" -> entry.getBoolean("v")
                "set" -> {
                    val values = entry.getJSONArray("v")
                    (0 until values.length()).map { values.getString(it) }.toSet()
                }
                else -> continue
            }
        }
        return restored
    }

    private fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun base64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun unBase64(text: String): ByteArray = Base64.decode(text, Base64.NO_WRAP)
}
