package com.prayershield.app.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.core.app.ActivityOptionsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.prayershield.app.ui.theme.PrayerShieldTheme
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Drives the destructive import path through the real Compose card with a fake
 * file picker and a fake restore, so the phone's preferences are never written.
 * Cancel must do nothing; only "Replace my data" may call the restore.
 */
@RunWith(AndroidJUnit4::class)
class BackupImportGateTest {

    @get:Rule
    val compose = createComposeRule()

    private val picker = TestActivityResultRegistry()
    private val imported = AtomicReference<Pair<Uri, String>?>(null)
    private val restored = AtomicInteger(0)
    private val backupUri = Uri.parse("content://test/backup.psbackup")

    @Test
    fun cancelLeavesEverythingAlone() {
        showCard()
        stageFile()

        compose.onNodeWithText("Replace everything on this phone?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()

        compose.onNodeWithText("Replace everything on this phone?").assertDoesNotExist()
        assertNull(imported.get())
        assertEquals(0, restored.get())
    }

    @Test
    fun confirmRunsTheRestore() {
        showCard()
        stageFile()

        compose.onNodeWithText("Replace everything on this phone?").assertIsDisplayed()
        compose.onNodeWithText("Replace my data").performClick()

        compose.waitUntil(5_000) { imported.get() != null }
        assertEquals(backupUri, imported.get()!!.first)
        assertEquals(PASSPHRASE, imported.get()!!.second)
        compose.waitUntil(5_000) { restored.get() == 1 }
    }

    private fun showCard() {
        compose.setContent {
            CompositionLocalProvider(
                LocalActivityResultRegistryOwner provides TestOwner(picker)
            ) {
                PrayerShieldTheme {
                    BackupSettingsCard(
                        onRestored = { restored.incrementAndGet() },
                        importBackup = { uri, pass ->
                            imported.set(uri to pass)
                            3
                        }
                    )
                }
            }
        }
    }

    private fun stageFile() {
        compose.onNodeWithText("Import").performClick()
        compose.onNode(hasSetTextAction()).performTextInput(PASSPHRASE)
        compose.onNodeWithText("Choose file").performClick()
        compose.waitUntil(5_000) { picker.requestCode != null }
        compose.runOnUiThread { picker.deliver(backupUri) }
        compose.waitForIdle()
    }

    private class TestOwner(registry: ActivityResultRegistry) : ActivityResultRegistryOwner {
        override val activityResultRegistry: ActivityResultRegistry = registry
    }

    private class TestActivityResultRegistry : ActivityResultRegistry() {
        var requestCode: Int? = null

        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?
        ) {
            this.requestCode = requestCode
        }

        fun deliver(uri: Uri) {
            dispatchResult(
                requestCode ?: error("The picker was never opened"),
                Activity.RESULT_OK,
                Intent().setData(uri)
            )
        }
    }

    private companion object {
        const val PASSPHRASE = "correct horse battery staple"
    }
}
