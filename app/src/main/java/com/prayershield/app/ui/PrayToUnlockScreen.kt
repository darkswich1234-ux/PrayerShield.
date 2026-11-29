package com.prayershield.app.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prayershield.app.MainActivity
import com.prayershield.app.PrayerManager
import com.prayershield.app.ui.theme.PrayerShieldTheme

private val Gold = Color(0xFFE3C88F)
private val Sage = Color(0xFF8FA596)
private val Ink = Color(0xFF0E1B3D)

/**
 * Shown instead of the blocked app while a prayer window is open.
 *
 * The point is to make the choice honest and easy: the app name is on screen, the
 * one thing that unlocks it is marking (or praying) that prayer, and getting out is
 * a single tap rather than a fight.
 */
@Composable
fun PrayToUnlockScreen(
    appName: String,
    prayer: String?,
    onPray: () -> Unit,
    onOpenApp: () -> Unit,
    onDismiss: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 28.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(76.dp)
                .clip(CircleShape)
                .background(Gold.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = null,
                tint = Gold,
                modifier = Modifier.size(32.dp)
            )
        }

        Spacer(Modifier.height(22.dp))

        Text(
            if (prayer != null) "Pray $prayer to unlock" else "Pray to unlock",
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(14.dp))

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        ) {
            Text(
                appName,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        Spacer(Modifier.height(16.dp))

        Text(
            if (prayer != null) {
                "You asked Prayer Shield to keep this app closed during $prayer. " +
                    "Mark it done and it opens straight away."
            } else {
                "This app stays closed until your current prayer is marked."
            },
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(28.dp))

        Button(
            onClick = onPray,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Ink)
        ) {
            Text("Pray now", fontWeight = FontWeight.Bold)
        }

        Spacer(Modifier.height(6.dp))

        TextButton(onClick = onOpenApp, modifier = Modifier.fillMaxWidth()) {
            Text(
                "Open Prayer Shield",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
            Text("Not now", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Spacer(Modifier.height(26.dp))

        Text(
            "Marking a prayer is between you and Allah — this screen only asks, it cannot check.",
            fontSize = 11.sp,
            color = Sage,
            textAlign = TextAlign.Center
        )
    }
}

/** Hosts the unlock screen, and the guided session when the user taps Pray now. */
class PrayToUnlockActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val blockedPackage = intent.getStringExtra(EXTRA_APP_PACKAGE).orEmpty()
        val appName = labelOf(blockedPackage)
        val prayer = PrayerManager.activeUnprayedWindow(this)
        // Dismissing has to leave the blocked app behind; finishing alone would
        // just hand the user straight back to it, which re-blocks on the spot.
        onBackPressedDispatcher.addCallback(
            this,
            object : androidx.activity.OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    leaveToHome()
                }
            }
        )

        setContent {
            PrayerShieldTheme(useAmoled = PrayerManager.isAmoledBlackEnabled(this)) {
                var praying by remember { mutableStateOf(false) }

                if (praying) {
                    GuidedPrayerSheet(
                        prayer = prayer,
                        onCompleted = {
                            prayer?.let { PrayerManager.markPrayed(this, it) }
                            finish()
                        },
                        onDismiss = { finish() }
                    )
                } else {
                    PrayToUnlockScreen(
                        appName = appName,
                        prayer = prayer,
                        onPray = { praying = true },
                        onOpenApp = {
                            startActivity(Intent(this, MainActivity::class.java))
                            finish()
                        },
                        onDismiss = { leaveToHome() }
                    )
                }
            }
        }
    }

    private fun leaveToHome() {
        startActivity(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        finish()
    }

    private fun labelOf(packageName: String): String {
        if (packageName.isBlank()) return "this app"
        return runCatching {
            val info = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(info).toString()
        }.getOrElse { packageName }
    }

    companion object {
        const val EXTRA_APP_PACKAGE = "app_package"

        fun intentFor(context: Context, packageName: String): Intent =
            Intent(context, PrayToUnlockActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_APP_PACKAGE, packageName)
    }
}
