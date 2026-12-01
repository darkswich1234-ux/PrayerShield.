package com.prayershield.app

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Base64
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Runs the shipping backup code on a real Android runtime: every preference type
 * goes in, the file is sealed, the phone is changed, and only the right passphrase
 * puts the data back. It writes to a test-only preferences file, so the app's real
 * data is never read or touched.
 */
@RunWith(AndroidJUnit4::class)
class DataBackupTest {

    private companion object {
        const val TEST_PREFS = "prayer_shield_backup_test"
        const val PASSPHRASE = "correct horse battery staple"
    }

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs: SharedPreferences by lazy {
        context.getSharedPreferences(TEST_PREFS, Context.MODE_PRIVATE)
    }
    private val files = mutableListOf<File>()

    @Before
    fun clearPreferences() {
        context.deleteSharedPreferences(TEST_PREFS)
    }

    @After
    fun cleanUp() {
        // Remove the test file itself, not just its contents, so the app's data
        // directory looks exactly as it did before the test ran.
        context.deleteSharedPreferences(TEST_PREFS)
        files.forEach { it.delete() }
    }

    @Test
    fun exportThenImportRestoresEveryPreferenceType() {
        seed()
        val original = prefs.all.toMap()
        val uri = newBackupFile("roundtrip.psbackup")

        val exported = DataBackup.export(context, uri, PASSPHRASE, prefs)
        assertEquals(original.size, exported)

        val raw = context.contentResolver.openInputStream(uri)!!.use {
            it.readBytes().toString(Charsets.UTF_8)
        }
        assertTrue(raw.contains("\"format\":\"prayer-shield-backup\""))
        assertTrue(raw.contains("\"iterations\":600000"))
        assertTrue(raw.contains("\"keyBits\":256"))
        assertFalse("the file must not leak stored values", raw.contains("Mohammad"))
        assertFalse(raw.contains("not-a-real-secret"))
        assertFalse(raw.contains("blocked_apps"))

        // Change the phone the way a stale install would look.
        prefs.edit().clear()
            .putString("user_name", "Someone else")
            .putInt("time_Fajr", 1)
            .putString("intruder_only", "should disappear")
            .putStringSet("blocked_apps", setOf("com.example.three"))
            .commit()
        val beforeFailedImport = prefs.all.toMap()

        assertThrows(DataBackup.WrongPassphrase::class.java) {
            DataBackup.import(context, uri, "wrong passphrase", prefs, refresh = false)
        }
        assertEquals(
            "a wrong passphrase must leave every preference untouched",
            beforeFailedImport,
            prefs.all
        )

        val restored = DataBackup.import(context, uri, PASSPHRASE, prefs, refresh = false)
        assertEquals(original.size, restored)
        assertEquals(original, prefs.all)
    }

    @Test
    fun damagedAndForeignFilesChangeNothing() {
        seed()
        val uri = newBackupFile("damaged.psbackup")
        DataBackup.export(context, uri, PASSPHRASE, prefs)

        // Flip one ciphertext character: the GCM tag no longer authenticates.
        val envelope = JSONObject(
            context.contentResolver.openInputStream(uri)!!.use {
                it.readBytes().toString(Charsets.UTF_8)
            }
        )
        val data = envelope.getString("data")
        val at = data.length / 2
        val replacement = if (data[at] == 'A') 'B' else 'A'
        envelope.put("data", data.substring(0, at) + replacement + data.substring(at + 1))
        context.contentResolver.openOutputStream(uri, "wt")!!.use {
            it.write(envelope.toString().toByteArray(Charsets.UTF_8))
        }

        prefs.edit().clear().putString("user_name", "Unchanged").commit()
        val before = prefs.all.toMap()

        assertThrows(DataBackup.WrongPassphrase::class.java) {
            DataBackup.import(context, uri, PASSPHRASE, prefs, refresh = false)
        }
        assertEquals(before, prefs.all)

        // A file that is not a backup is named as such, not as a bad passphrase.
        val junk = newBackupFile("junk.psbackup")
        context.contentResolver.openOutputStream(junk, "wt")!!.use {
            it.write("this is not a backup".toByteArray(Charsets.UTF_8))
        }
        assertThrows(DataBackup.NotABackup::class.java) {
            DataBackup.import(context, junk, PASSPHRASE, prefs, refresh = false)
        }
        assertEquals(before, prefs.all)
    }

    /**
     * The first build wrote 120k iterations and a 128-bit key without a keyBits
     * field. A file made then must still open, or an early backup is stranded.
     */
    @Test
    fun opensALegacyExport() {
        val uri = newBackupFile("legacy.psbackup")
        val payload = """{"entries":[{"k":"user_name","t":"string","v":"Old phone"}]}"""
        val salt = ByteArray(16) { it.toByte() }
        val iv = ByteArray(12) { (it + 1).toByte() }
        val spec = PBEKeySpec(PASSPHRASE.toCharArray(), salt, 120_000, 128)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
        spec.clearPassword()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key, "AES"),
            GCMParameterSpec(128, iv)
        )
        val sealed = cipher.doFinal(payload.toByteArray(Charsets.UTF_8))
        val envelope = JSONObject()
            .put("format", "prayer-shield-backup")
            .put("version", 1)
            .put("kdf", "PBKDF2WithHmacSHA1")
            .put("iterations", 120_000)
            .put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            .put("data", Base64.encodeToString(sealed, Base64.NO_WRAP))
        context.contentResolver.openOutputStream(uri, "wt")!!.use {
            it.write(envelope.toString().toByteArray(Charsets.UTF_8))
        }

        assertEquals(1, DataBackup.import(context, uri, PASSPHRASE, prefs, refresh = false))
        assertEquals("Old phone", prefs.getString("user_name", null))
    }

    private fun seed() {
        prefs.edit()
            .putString("user_name", "Mohammad")
            .putInt("time_Fajr", 367)
            .putLong("prayer_times_updated_at", 1_700_000_000_123L)
            .putFloat("coach_weight", 0.75f)
            .putBoolean("auto_location_enabled", true)
            .putStringSet("blocked_apps", setOf("com.example.one", "com.example.two"))
            .putStringSet("empty_set", emptySet())
            .putString("streak_handle", "ps-testhandle")
            .putString("streak_secret", "not-a-real-secret")
            .commit()
    }

    /**
     * A real content:// URI from the app's own FileProvider, so export and import
     * go through the same ContentResolver path the system file picker uses.
     */
    private fun newBackupFile(name: String): Uri {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, name).apply { if (exists()) delete() }
        files.add(file)
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }
}
