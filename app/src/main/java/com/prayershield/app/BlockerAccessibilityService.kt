package com.prayershield.app

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import com.prayershield.app.ui.PrayToUnlockActivity

class BlockerAccessibilityService : AccessibilityService() {

    private var lastToastPackage: String? = null
    private var lastToastTime: Long = 0
    private var lastBlockPackage: String? = null
    private var lastBlockTime: Long = 0
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val packageName = event?.packageName?.toString() ?: return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        if (PrayerManager.isAppBlockedNow(this, packageName)) {
            blockUserApp(packageName)
            return
        }

        // Always block the system uninstall-confirmation dialog while a prayer is due,
        // regardless of the user's blocked-app list.
        val isUninstallDialog = (packageName == "com.android.packageinstaller") ||
                (packageName == "com.google.android.packageinstaller")
        if (isUninstallDialog && PrayerManager.activeUnprayedWindow(this) != null) {
            blockWithToast(packageName)
            return
        }

        // Optional stronger protection: block the whole Settings app while a prayer is due,
        // so the device-admin deactivation screen (Settings > Security > Device admin apps)
        // isn't reachable either. Off by default since it blocks all Settings access, not just that screen.
        val isSettingsApp = packageName == "com.android.settings"
        if (isSettingsApp && PrayerManager.isProtectSettingsEnabled(this) && PrayerManager.activeUnprayedWindow(this) != null) {
            blockWithToast(packageName)
            return
        }
    }

    /** Only apps the user put on their own block list get the full unlock screen. */
    private fun blockUserApp(packageName: String) {
        // One window change per launch would be enough; a blocked app can emit
        // several in a row, and reloading the screen for each one fights itself.
        val now = android.os.SystemClock.elapsedRealtime()
        if (packageName == lastBlockPackage && now - lastBlockTime < 3000) return
        lastBlockPackage = packageName
        lastBlockTime = now

        performGlobalAction(GLOBAL_ACTION_HOME)
        // Going home first and showing the screen a moment later keeps the home
        // action from pulling the screen straight back down.
        mainHandler.postDelayed({
            val shown = runCatching {
                startActivity(PrayToUnlockActivity.intentFor(this, packageName))
            }.isSuccess
            if (!shown) blockWithToast(packageName)
        }, 250)
    }

    /** Uninstall dialogs and Settings keep the old toast; they are not the user's own apps. */
    private fun blockWithToast(packageName: String) {
        performGlobalAction(GLOBAL_ACTION_HOME)

        val now = System.currentTimeMillis()
        if (packageName != lastToastPackage || now - lastToastTime > 3000) {
            Toast.makeText(
                this,
                "Mark your current prayer as done to unlock this.",
                Toast.LENGTH_LONG,
            ).show()
            lastToastPackage = packageName
            lastToastTime = now
        }
    }

    override fun onInterrupt() {}
}