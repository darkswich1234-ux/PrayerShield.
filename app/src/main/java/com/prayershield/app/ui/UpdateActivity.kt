package com.prayershield.app.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prayershield.app.AppRelease
import com.prayershield.app.AppUpdater
import com.prayershield.app.ui.theme.PrayerShieldTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Updates the app from inside the app: it asks GitHub for the newest release,
 * downloads the APK and hands it to Android's installer. Reached from Settings
 * and from the Classic layout's settings.
 */
class UpdateActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PrayerShieldTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 4.dp, top = 8.dp, end = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { finish() }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back"
                                )
                            }
                            Text("App updates", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp, vertical = 8.dp)
                        ) {
                            UpdateCard()
                            Spacer(Modifier.height(24.dp))
                        }
                    }
                }
            }
        }
    }
}

/** The row Settings shows; the real work happens on the update screen. */
@Composable
internal fun UpdateSettingsCard() {
    val context = LocalContext.current
    SettingsCard {
        Text("Version ${AppUpdater.installedVersion}", fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(
            "Fetch the newest release from GitHub and install it here, without a computer.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { context.startActivity(Intent(context, UpdateActivity::class.java)) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) { Text("Check for updates", fontSize = 13.sp) }
    }
}

@Composable
internal fun UpdateCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var release by remember { mutableStateOf<AppRelease?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }

    fun check() {
        if (checking || downloading) return
        scope.launch {
            checking = true
            message = null
            runCatching { AppUpdater.checkNewer() }
                .onSuccess { found ->
                    release = found
                    if (found == null) message = "You have the newest version."
                }
                .onFailure {
                    message = it.message ?: "Could not check for updates."
                }
            checking = false
        }
    }

    fun downloadAndInstall(found: AppRelease) {
        if (downloading) return
        scope.launch {
            downloading = true
            progress = 0
            message = null
            val outcome = runCatching {
                AppUpdater.download(context, found) { percent ->
                    // The download runs off the main thread; state is updated on it.
                    scope.launch(Dispatchers.Main.immediate) { progress = percent }
                }
            }
            downloading = false
            outcome.onSuccess { file ->
                message = if (AppUpdater.install(context, file)) {
                    "Follow the installer to finish."
                } else {
                    "Allow Prayer Shield to install apps, then tap Install again."
                }
            }.onFailure {
                message = "Download failed: ${it.message ?: "unknown error"}"
            }
        }
    }

    // Opening the screen is already the request to check.
    LaunchedEffect(Unit) { check() }

    SettingsCard {
        Text(
            "Installed: ${AppUpdater.installedVersion}",
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Updates come from this project's public GitHub releases. Nothing on the phone is " +
                "sent, and Android asks before it installs anything. Installing over the copy " +
                "you already have keeps your history and settings, as long as both builds " +
                "are signed with the same key.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))

        if (downloading) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Downloading $progress%",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { check() },
                modifier = Modifier.weight(1f),
                enabled = !checking && !downloading,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) { Text(if (checking) "Checking..." else "Check for updates", fontSize = 13.sp) }

            val found = release
            if (found != null) {
                Button(
                    onClick = { downloadAndInstall(found) },
                    modifier = Modifier.weight(1f),
                    enabled = !downloading,
                    shape = RoundedCornerShape(12.dp)
                ) { Text("Install ${found.version}", fontSize = 13.sp) }
            }
        }

        message?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
