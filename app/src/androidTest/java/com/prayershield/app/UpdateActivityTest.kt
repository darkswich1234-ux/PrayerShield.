package com.prayershield.app

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.prayershield.app.ui.UpdateActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The update screen and the version comparison it depends on. */
@RunWith(AndroidJUnit4::class)
class UpdateActivityTest {

    @Test
    fun opensAndChecksWithoutCrashing() {
        val scenario = ActivityScenario.launch(UpdateActivity::class.java)
        try {
            scenario.onActivity { activity ->
                assertFalse(activity.isFinishing)
            }
        } finally {
            scenario.close()
        }
    }

    @Test
    fun comparesPublishedTagsToTheInstalledVersion() {
        assertTrue(AppUpdater.isNewer("2.4", "2.3"))
        assertTrue(AppUpdater.isNewer("v2.10.1", "2.9"))
        assertFalse(AppUpdater.isNewer("2.3", "2.4"))
        assertFalse(AppUpdater.isNewer("2.4", "2.4"))
        // A development build of the same version is not an update target.
        assertFalse(AppUpdater.isNewer("2.4", "2.4-dev"))
        assertFalse(AppUpdater.isNewer("newest", "2.4"))
    }

    @Test
    fun readsTheVersionFromTheBuild() {
        assertEquals(BuildConfig.VERSION_NAME, AppUpdater.installedVersion)
    }
}
