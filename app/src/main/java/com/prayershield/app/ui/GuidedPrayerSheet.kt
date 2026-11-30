package com.prayershield.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.material.icons.filled.Refresh
import com.prayershield.app.CoachFrame
import com.prayershield.app.CoachResult
import com.prayershield.app.PrayerManager
import com.prayershield.app.CoachStep
import com.prayershield.app.StreakApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

private val Gold = Color(0xFFE3C88F)
private val Sage = Color(0xFF8FA596)
private val Ink = Color(0xFF0E1B3D)

private data class Posture(val id: String, val label: String, val rakAh: Int)

private fun rakAh(number: Int) = listOf(
    Posture("standing", "Qiyam", number),
    Posture("ruku", "Ruku", number),
    Posture("standing", "Qiyam", number),
    Posture("sujud", "Sujud", number),
    Posture("jalsa", "Jalsa", number),
    Posture("sujud", "Sujud", number),
    Posture("jalsa", "Jalsa", number),
)

/** Two rak'ah and the closing salam, used by the tap-through fallback. */
private val SEQUENCE: List<Posture> = rakAh(1) + rakAh(2) + Posture("salam", "Salam", 2)

/**
 * Times a prayer and asks the Worker for short tips afterwards.
 *
 * The camera reads body landmarks on the device and turns them into postures; only
 * the resulting timings are uploaded. If camera permission is refused, the same
 * session can be tapped through by hand.
 */
@Composable
fun GuidedPrayerSheet(
    prayer: String? = null,
    onCompleted: (() -> Unit)? = null,
    onMarkWithoutSession: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var completedSent by remember { mutableStateOf(false) }
    val sendStills = remember { PrayerManager.sendStillsToAi(context) }

    var cameraRunning by remember { mutableStateOf(false) }
    var manualStarted by remember { mutableStateOf(false) }
    var index by remember { mutableIntStateOf(0) }
    var elapsed by remember { mutableIntStateOf(0) }
    val manualSteps = remember { mutableStateListOf<CoachStep>() }
    var sending by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<CoachResult?>(null) }
    var lastSession by remember { mutableStateOf<List<CoachStep>>(emptyList()) }
    var lastFrames by remember { mutableStateOf<List<CoachFrame>>(emptyList()) }
    var permissionNote by remember { mutableStateOf<String?>(null) }

    var cameraAllowed by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        cameraAllowed = granted
        if (granted) {
            cameraRunning = true
        } else {
            permissionNote = "Camera stayed off. You can tap through each position instead."
        }
    }

    fun send(session: List<CoachStep>, frames: List<CoachFrame> = emptyList()) {
        if (session.isEmpty()) return
        lastSession = session
        // With stills turned off nothing but numbers leaves the phone.
        val outgoing = if (sendStills) frames else emptyList()
        lastFrames = outgoing
        cameraRunning = false
        manualStarted = false
        // The prayer counts as done once a session has been timed, whatever the server says.
        if (!completedSent) {
            completedSent = true
            onCompleted?.invoke()
        }
        sending = true
        scope.launch {
            result = StreakApi.coach(context, session, outgoing)
            sending = false
        }
    }

    fun advance() {
        val posture = SEQUENCE[index]
        manualSteps.add(CoachStep(posture.id, elapsed.coerceAtLeast(1)))
        if (index == SEQUENCE.lastIndex) send(manualSteps.toList()) else index += 1
    }

    LaunchedEffect(manualStarted, index) {
        if (!manualStarted) return@LaunchedEffect
        elapsed = 0
        while (true) {
            delay(1_000)
            elapsed += 1
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.94f).padding(vertical = 16.dp),
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier.padding(18.dp).verticalScroll(rememberScrollState())
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (prayer != null) "Guided prayer · $prayer" else "Guided prayer",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Close")
                    }
                }

                when {
                    sending -> Sending()

                    result != null -> Result(
                        result = result!!,
                        onRetry = {
                            result = null
                            send(lastSession, lastFrames)
                        }
                    )

                    cameraRunning -> CameraRunning(
                        sendStills = sendStills,
                        onFinish = { steps, frames -> send(steps, frames) },
                        onStop = { cameraRunning = false }
                    )

                    manualStarted -> Running(
                        posture = SEQUENCE[index],
                        stepNumber = index + 1,
                        total = SEQUENCE.size,
                        elapsed = elapsed,
                        onNext = { advance() }
                    )

                    else -> Intro(
                        cameraAllowed = cameraAllowed,
                        note = permissionNote,
                        sendStills = sendStills,
                        prayer = prayer,
                        onCamera = {
                            if (cameraAllowed) cameraRunning = true
                            else permissionLauncher.launch(Manifest.permission.CAMERA)
                        },
                        onManual = { manualStarted = true },
                        onMarkDirectly = onMarkWithoutSession?.let { mark ->
                            { mark(); onDismiss() }
                        }
                    )
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    if (sendStills) {
                        "Posture detection runs on this phone. A few stills and the timings are " +
                            "sent when you finish, and nothing is stored."
                    } else {
                        "Posture detection runs on this phone. Only the timings are sent when you " +
                            "finish, and nothing is stored."
                    },
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun Intro(
    cameraAllowed: Boolean,
    note: String?,
    sendStills: Boolean,
    prayer: String?,
    onCamera: () -> Unit,
    onManual: () -> Unit,
    onMarkDirectly: (() -> Unit)?
) {
    Column {
        Text(
            "Prop the phone up so it can see your whole body and start. The camera follows " +
                "each posture — qiyam, ruku, sujud, jalsa — and times how long you hold it.",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        Text(
            if (sendStills) {
                "When you finish, a few still frames plus the timings go to an AI so it can see " +
                    "how you hold each position and write the tips. Nothing is stored."
            } else {
                "Stills are off in Settings, so only the timings go to the AI and the tips come " +
                    "from those. No image leaves this phone."
            },
            fontSize = 12.sp,
            color = Gold
        )

        note?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, fontSize = 12.sp, color = Gold)
        }

        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onCamera,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Ink)
        ) {
            Text(if (cameraAllowed) "Start with camera" else "Allow camera", fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(2.dp))
        TextButton(onClick = onManual, modifier = Modifier.fillMaxWidth()) {
            Text(
                "Tap through instead",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (onMarkDirectly != null) {
            TextButton(onClick = onMarkDirectly, modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Mark ${prayer ?: "it"} done without timing",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                )
            }
        }
    }
}

@Composable
private fun CameraRunning(
    sendStills: Boolean,
    onFinish: (List<CoachStep>, List<CoachFrame>) -> Unit,
    onStop: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val tracker = remember { PoseTracker() }
    val handler = remember { Handler(Looper.getMainLooper()) }
    val frames = remember { mutableStateListOf<CoachFrame>() }
    val pendingPosture = remember { AtomicReference(PrayerPose.STANDING) }
    val frameCount = remember { AtomicInteger(0) }
    var shown by remember { mutableStateOf<String?>(null) }
    var steps by remember { mutableIntStateOf(0) }
    var seconds by remember { mutableIntStateOf(0) }

    var useBack by remember { mutableStateOf(PrayerManager.useBackCamera(context)) }
    val activity = remember { context.findActivity() }

    val controller = remember {
        LifecycleCameraController(context).apply {
            cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA
        }
    }

    // Rebinding is the supported way to change camera while the controller is live.
    DisposableEffect(lifecycleOwner, useBack) {
        // Auto-rotate while the session is open, then put the phone back as it was.
        val previousOrientation = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
        // A prayer lasts longer than the screen timeout; keep the display awake meanwhile.
        val window = activity?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        controller.cameraSelector =
            if (useBack) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
        val executor = Executors.newSingleThreadExecutor()
        val analyzer = PrayerPoseAnalyzer(
            onPose = { posture, confidence ->
                val committed = tracker.onPosture(posture, confidence)
                if (committed) pendingPosture.set(posture)
                handler.post {
                    if (shown != posture) shown = posture
                    steps = tracker.committedCount
                }
                committed
            },
            onFrame = { image ->
                // No still is even encoded when the setting is off.
                if (sendStills && frameCount.get() < MAX_FRAMES) {
                    frameCount.incrementAndGet()
                    val posture = pendingPosture.get()
                    handler.post { frames.add(CoachFrame(posture, image)) }
                }
            }
        )
        controller.setImageAnalysisAnalyzer(executor, analyzer)
        controller.bindToLifecycle(lifecycleOwner)

        onDispose {
            controller.clearImageAnalysisAnalyzer()
            controller.unbind()
            executor.shutdown()
            analyzer.close()
            activity?.requestedOrientation =
                previousOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // The clock only runs from the first confirmed posture, i.e. once prayer actually starts.
    LaunchedEffect(steps) {
        if (steps == 0) return@LaunchedEffect
        while (true) {
            delay(1_000)
            seconds += 1
        }
    }

    Column {
        Box(modifier = Modifier.fillMaxWidth()) {
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp)
                    .clip(RoundedCornerShape(20.dp)),
                factory = { ctx ->
                    PreviewView(ctx).apply {
                        this.controller = controller
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                    }
                }
            )
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xCC0E1B3D),
                modifier = Modifier.align(Alignment.TopStart).padding(10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        PrayerPose.label(shown),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (shown == null) MaterialTheme.colorScheme.onSurfaceVariant else Gold
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        clock(seconds),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Surface(
                shape = CircleShape,
                color = Color(0xCC0E1B3D),
                modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .clickable {
                            useBack = !useBack
                            PrayerManager.setUseBackCamera(context, useBack)
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = if (useBack) "Switch to front camera" else "Switch to back camera",
                        tint = Gold,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (useBack) "Front" else "Back",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Gold
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xCC0E1B3D),
                modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)
            ) {
                Text(
                    "$steps steps",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Sage
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            if (shown == null) {
                "Step back until your head and feet are both in frame. The timer starts with " +
                    "your first posture."
            } else {
                "Hold each position; the timer moves on when your posture changes."
            },
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!sendStills) {
            Spacer(Modifier.height(4.dp))
            Text(
                "Stills are off in Settings — the tips will use timings only.",
                fontSize = 11.sp,
                color = Gold
            )
        }

        Spacer(Modifier.height(10.dp))
        Button(
            onClick = { onFinish(tracker.snapshot(), frames.toList()) },
            enabled = steps > 0,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Ink)
        ) {
            Text("Finish and get tips", fontWeight = FontWeight.Bold)
        }
        TextButton(onClick = onStop, modifier = Modifier.fillMaxWidth()) {
            Text(
                "Use the camera differently",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun Running(
    posture: Posture,
    stepNumber: Int,
    total: Int,
    elapsed: Int,
    onNext: () -> Unit
) {
    Column {
        Spacer(Modifier.height(6.dp))
        Text(
            "Rak'ah ${posture.rakAh} · step $stepNumber of $total",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        Text(posture.label, fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Gold)
        Spacer(Modifier.height(4.dp))
        Text(
            clock(elapsed),
            fontSize = 44.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(18.dp))
        Button(
            onClick = onNext,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Ink)
        ) {
            Text(
                if (stepNumber == total) "Finish and get tips" else "Next position",
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun Sending() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            color = Gold,
            strokeWidth = 2.dp
        )
        Spacer(Modifier.width(10.dp))
        Text("Asking for tips…", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Result(result: CoachResult, onRetry: () -> Unit) {
    Column {
        when (result) {
            is CoachResult.Tips -> {
                Text("Three things to try", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                result.tips.forEachIndexed { position, tip ->
                    Row(modifier = Modifier.padding(bottom = 10.dp)) {
                        Box(modifier = Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                            Text(
                                (position + 1).toString(),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Gold
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(tip, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }

            is CoachResult.NotConfigured -> {
                Surface(shape = RoundedCornerShape(16.dp), color = Gold.copy(alpha = 0.14f)) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            "Coaching isn't set up yet",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = Gold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            result.message,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Your session was timed and nothing was sent. Once the key is in, " +
                                "pray again and the tips appear here.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onRetry,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                ) {
                    Text("Try again")
                }
            }

            is CoachResult.QuotaExceeded -> {
                Text("That's today's coaching", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "You've used all ${result.limit} calls for today. They reset at midnight UTC; " +
                        "your timed session is still counted here.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            is CoachResult.Failed -> {
                Text("Couldn't get tips", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(
                    result.message,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onRetry,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                ) {
                    Text("Try again")
                }
            }
        }
    }
}

/**
 * Turns a stream of per-frame postures into a timeline of held positions.
 *
 * A posture has to appear in a few consecutive frames before it counts, which keeps
 * a single bad frame from splitting a raka'h in two.
 */
private class PoseTracker {

    private val timeline = mutableListOf<CoachStep>()
    private var stable: String? = null
    private var candidate: String? = null
    private var candidateSince = 0L
    private var switchedAt = System.currentTimeMillis()
    private var stableConfidence = 0f

    val committedCount: Int get() = timeline.size

    /** Returns true when the committed posture changed. */
    @Synchronized
    fun onPosture(posture: String, confidence: Float): Boolean {
        // A weak read is treated as "nothing seen" rather than as a posture.
        if (confidence < MIN_CONFIDENCE) return false

        val now = System.currentTimeMillis()
        if (posture != candidate) {
            candidate = posture
            candidateSince = now
            return false
        }
        // The pose has to hold for a beat, not just a few frames, before it counts.
        if (now - candidateSince < HOLD_MS) return false
        if (posture == stable) return false

        stable?.let { previous ->
            val seconds = ((now - switchedAt) / 1000L).toInt()
            if (seconds >= 1) timeline += CoachStep(previous, seconds, stableConfidence)
        }
        stable = posture
        stableConfidence = confidence
        switchedAt = now
        return true
    }

    @Synchronized
    fun snapshot(): List<CoachStep> {
        val now = System.currentTimeMillis()
        val out = timeline.toMutableList()
        stable?.let { current ->
            val seconds = ((now - switchedAt) / 1000L).toInt()
            if (seconds >= 1) out += CoachStep(current, seconds, stableConfidence)
        }
        return out
    }

    private companion object {
        const val HOLD_MS = 900L
        const val MIN_CONFIDENCE = 0.6f
    }
}

/** Two stills: enough to judge posture, and within the vision model's token budget. */
private const val MAX_FRAMES = 2

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}

private fun clock(seconds: Int): String {
    val minutes = seconds / 60
    val rest = seconds % 60
    return "$minutes:${rest.toString().padStart(2, '0')}"
}
