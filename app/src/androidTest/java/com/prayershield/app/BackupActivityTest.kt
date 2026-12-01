package com.prayershield.app

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.prayershield.app.ui.BackupActivity
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/** The Classic layout opens this screen; it has to compose without the dashboard. */
@RunWith(AndroidJUnit4::class)
class BackupActivityTest {

    @Test
    fun opensFromTheClassicLayout() {
        val scenario = ActivityScenario.launch(BackupActivity::class.java)
        try {
            scenario.onActivity { activity ->
                assertFalse(activity.isFinishing)
            }
        } finally {
            scenario.close()
        }
    }
}
