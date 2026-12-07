package com.prayershield.app.ui

import android.app.TimePickerDialog
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.prayershield.app.*
import com.prayershield.app.ui.theme.PrayerShieldTheme
import java.text.SimpleDateFormat
import java.util.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ComposeDashboard(
    onSwitchToClassic: () -> Unit,
    onRequestLocation: () -> Unit
) {
    val context = LocalContext.current
    var isAmoled by remember { mutableStateOf(PrayerManager.isAmoledBlackEnabled(context)) }
    
    PrayerShieldTheme(useAmoled = isAmoled) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            MainContent(
                onSwitchToClassic = onSwitchToClassic,
                onRequestLocation = onRequestLocation,
                isAmoled = isAmoled,
                onAmoledToggle = {
                    isAmoled = it
                    PrayerManager.setAmoledBlackEnabled(context, it)
                }
            )
        }
    }
}

enum class DashboardTab { PRAYERS, LEAGUE, PROTECT }

@Composable
fun MainContent(
    onSwitchToClassic: () -> Unit,
    onRequestLocation: () -> Unit,
    isAmoled: Boolean,
    onAmoledToggle: (Boolean) -> Unit
) {
    var currentTab by remember { mutableStateOf(DashboardTab.PRAYERS) }
    var showApps by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var showAiNotice by remember { mutableStateOf(!PrayerManager.hasSeenAiDisclosure(context)) }
    val navColors = NavigationBarItemDefaults.colors(
        selectedIconColor = MaterialTheme.colorScheme.onSurface,
        selectedTextColor = MaterialTheme.colorScheme.onSurface,
        indicatorColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
    )
    
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.background) {
                NavigationBarItem(
                    selected = currentTab == DashboardTab.PRAYERS,
                    onClick = { currentTab = DashboardTab.PRAYERS },
                    icon = { Icon(Icons.Default.Home, contentDescription = "Prayers") },
                    label = { Text("Prayers") },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = currentTab == DashboardTab.LEAGUE,
                    onClick = { currentTab = DashboardTab.LEAGUE },
                    icon = {
                        Icon(
                            painter = painterResource(com.prayershield.app.R.drawable.ic_trophy),
                            contentDescription = "League"
                        )
                    },
                    label = { Text("League") },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = currentTab == DashboardTab.PROTECT,
                    onClick = { currentTab = DashboardTab.PROTECT },
                    icon = { Icon(Icons.Default.Settings, contentDescription = "Settings") },
                    label = { Text("Settings") },
                    colors = navColors
                )
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            when (currentTab) {
                DashboardTab.PRAYERS -> PrayersTab(onRequestLocation)
                DashboardTab.LEAGUE -> LeagueTab()
                DashboardTab.PROTECT -> if (showApps) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, end = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { showApps = false }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to settings")
                            }
                            Text("Blocked apps", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                        AppsTab()
                    }
                } else {
                    ProtectTab(onSwitchToClassic, isAmoled, onAmoledToggle, onOpenApps = { showApps = true })
                }
            }
        }
    }

    if (showAiNotice) {
        AlertDialog(
            onDismissRequest = { },
            title = {
                Text("Tips come from an AI", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "When you finish a guided prayer, a few still frames of you praying and the " +
                        "timings of each position are sent to an AI service (Groq or Google Gemini, " +
                        "whichever this server is set to) so it can check your posture and write your " +
                        "tips. No audio is recorded and nothing is stored.\n\n" +
                        "Posture detection itself runs on this phone; guided prayer can be turned off " +
                        "in Settings.",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    PrayerManager.setSeenAiDisclosure(context)
                    showAiNotice = false
                }) {
                    Text("Got it", fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
fun PrayersTab(onRequestLocation: () -> Unit) {
    val context = LocalContext.current
    var streak by remember { mutableIntStateOf(PrayerManager.getCurrentStreak(context)) }
    var activePrayer by remember { mutableStateOf(PrayerManager.activeUnprayedWindow(context)) }
    var showStreakSheet by remember { mutableStateOf(false) }
    var showGuidedPrayer by remember { mutableStateOf(false) }
    val requireGuidedMark = remember { PrayerManager.isGuidedMarkRequired(context) }
    var guidedPrayerFor by remember { mutableStateOf<String?>(null) }

    // Automatic times cannot run in the background without "Allow all the time",
    // and the grant is given in Android Settings, so check again on every resume.
    var locationStuck by remember { mutableStateOf(PrayerManager.isAutoLocationStuck(context)) }
    LifecycleResumeEffect(Unit) {
        locationStuck = PrayerManager.isAutoLocationStuck(context)
        onPauseOrDispose { }
    }

    val scope = rememberCoroutineScope()

    fun refreshAfterMark() {
        PrayerManager.syncStreak(context)
        streak = PrayerManager.getCurrentStreak(context)
        activePrayer = PrayerManager.activeUnprayedWindow(context)
        PrayerWidgetProvider.refreshAll(context)
        PrayerGridWidgetProvider.refreshAll(context)
        scope.launch { StreakApi.autoPublish(context) }
    }

    // Award freezes, protect a missed day and sync the public streak once per open.
    LaunchedEffect(Unit) {
        PrayerManager.syncStreak(context)
        streak = PrayerManager.getCurrentStreak(context)
        StreakApi.autoPublish(context)
    }
    
    val doneToday = PrayerManager.PRAYERS.count { PrayerManager.isAccounted(context, it) }
    val allDone = doneToday == PrayerManager.PRAYERS.size
    val dynamicStreakBackground = PrayerManager.isDynamicStreakBackgroundEnabled(context)
    
    val nextPrayer = remember(activePrayer, allDone, doneToday) {
        if (activePrayer != null || allDone) null
        else {
            val nowMinutes = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
            PrayerManager.PRAYERS.find { !PrayerManager.isPrayed(context, it) && PrayerManager.getPrayerTimeMinutes(context, it) > nowMinutes }
                ?: PrayerManager.PRAYERS.firstOrNull { !PrayerManager.isPrayed(context, it) }
        }
    }

    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(scrollState).padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        DashboardHeader(
            streak = streak,
            userName = PrayerManager.getUserName(context),
            onStreakClick = { showStreakSheet = true }
        )

        Spacer(Modifier.height(20.dp))

        PrayerProgressCard(
            streak = streak,
            doneToday = doneToday,
            activePrayer = activePrayer,
            allDone = allDone,
            nextPrayer = nextPrayer,
            dynamicSky = dynamicStreakBackground
        )

        Spacer(Modifier.height(20.dp))

        if (locationStuck) {
            LocationWarningCard(
                onAllowAllTheTime = { openAppLocationSettings(context) },
                onUpdateNow = onRequestLocation
            )
            Spacer(Modifier.height(12.dp))
        }

        PrayerManager.PRAYERS.forEach { prayer ->
            PrayerRow(
                prayer = prayer,
                activePrayer = activePrayer,
                requireGuided = requireGuidedMark,
                onGuidedRequested = { guidedPrayerFor = prayer }
            ) {
                refreshAfterMark()
            }
            Spacer(Modifier.height(10.dp))
        }

        Spacer(Modifier.height(6.dp))

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Guided prayer", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Time your positions and get three tips.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = { showGuidedPrayer = true }) {
                    Text(
                        "Start",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFE3C88F)
                    )
                }
            }
        }

        Spacer(Modifier.height(24.dp))

        Button(
            onClick = onRequestLocation,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
        ) {
            Icon(Icons.Default.LocationOn, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Update Location")
        }

        Spacer(Modifier.height(24.dp))

        Text("Edit prayer times", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.Start))
        Spacer(Modifier.height(8.dp))

        PrayerManager.PRAYERS.forEach { prayer ->
            EditTimeRow(prayer) {
                activePrayer = PrayerManager.activeUnprayedWindow(context)
            }
        }
    }

    if (showStreakSheet) {
        StreakSheet(onDismiss = { showStreakSheet = false })
    }

    if (showGuidedPrayer) {
        GuidedPrayerSheet(onDismiss = { showGuidedPrayer = false })
    }

    guidedPrayerFor?.let { prayer ->
        val markDone = {
            PrayerManager.markPrayed(context, prayer)
            refreshAfterMark()
            Toast.makeText(context, "$prayer marked as prayed!", Toast.LENGTH_SHORT).show()
        }
        GuidedPrayerSheet(
            prayer = prayer,
            onCompleted = markDone,
            onMarkWithoutSession = markDone,
            onDismiss = { guidedPrayerFor = null }
        )
    }
}

@Composable
fun DashboardHeader(streak: Int, userName: String, onStreakClick: () -> Unit = {}) {
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 4..11 -> "Good morning,"
            in 12..16 -> "Good afternoon,"
            in 17..21 -> "Good evening,"
            else -> "Peaceful night,"
        }
    }
    val pillColor = MaterialTheme.colorScheme.surface
    val accent = Color(0xFF8FA596)
    val displayName = userName.trim().ifBlank { "Assalamu alaikum" }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val compact = maxWidth < 340.dp

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = greeting,
                    fontSize = if (compact) 13.sp else 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = displayName,
                    fontSize = if (compact) 20.sp else 24.sp,
                    lineHeight = if (compact) 24.sp else 29.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    // Two lines keep longer names readable instead of clipping them.
                    maxLines = 2
                )
            }
            Spacer(Modifier.width(if (compact) 8.dp else 12.dp))
            Surface(
                shape = RoundedCornerShape(50),
                color = pillColor,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { onStreakClick() }
            ) {
                Row(
                    modifier = Modifier.padding(
                        horizontal = if (compact) 11.dp else 14.dp,
                        vertical = if (compact) 8.dp else 9.dp
                    ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = streak.toString(),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.width(6.dp))
                    Canvas(modifier = Modifier.size(if (compact) 16.dp else 20.dp)) {
                        drawMoon(
                            center = Offset(size.width / 2f, size.height / 2f),
                            radius = size.minDimension * 0.40f,
                            color = accent,
                            cutoutColor = pillColor
                        )
                    }
                }
            }
        }
    }
}

private data class SkyPalette(val top: Color, val bottom: Color, val ink: Color)

private val NoorIvory = Color(0xFFF8F6F1)
private val NoorNavy = Color(0xFF0E1B3D)

// Sky gradients from the newer build, chosen by the prayer in focus.
private fun skyPalette(focus: String?): SkyPalette = when (focus) {
    "Fajr" -> SkyPalette(Color(0xFF1E2A5A), Color(0xFF7A6BAE), NoorIvory)
    "Dhuhr" -> SkyPalette(Color(0xFF4F9BE0), Color(0xFFD9F0FB), NoorNavy)
    "Asr" -> SkyPalette(Color(0xFF5C86C4), Color(0xFFF2D9A6), NoorNavy)
    "Maghrib" -> SkyPalette(Color(0xFF3B2F6B), Color(0xFFF2875E), NoorIvory)
    "Isha" -> SkyPalette(Color(0xFF060B1F), Color(0xFF1B2A4E), NoorIvory)
    else -> {
        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60f
        when {
            hour in 5f..8f -> SkyPalette(Color(0xFF9DB8DE), Color(0xFFF7C9A6), NoorNavy)
            hour in 8f..16f -> SkyPalette(Color(0xFF6FA8DC), Color(0xFFD6ECF8), NoorNavy)
            hour in 16f..18.5f -> SkyPalette(Color(0xFF4A4E8C), Color(0xFFF09A6B), NoorIvory)
            else -> SkyPalette(Color(0xFF060B1F), Color(0xFF1B2A4E), NoorIvory)
        }
    }
}

@Composable
fun PrayerProgressCard(
    streak: Int,
    doneToday: Int,
    activePrayer: String?,
    allDone: Boolean,
    nextPrayer: String?,
    dynamicSky: Boolean = true
) {
    val context = LocalContext.current
    val focus = activePrayer ?: nextPrayer
    val sky = remember(focus) { skyPalette(focus) }
    val skyTop = if (dynamicSky) sky.top else MaterialTheme.colorScheme.surface
    val skyBottom = if (dynamicSky) sky.bottom else MaterialTheme.colorScheme.surface
    val ink = if (dynamicSky) sky.ink else MaterialTheme.colorScheme.onSurface
    val gold = Color(0xFFE3C88F)
    val track = ink.copy(alpha = 0.25f)
    val heroShape = RoundedCornerShape(28.dp)
    val nextTime = nextPrayer?.let { minutesToLabel(PrayerManager.getPrayerTimeMinutes(context, it)) }
    val statusText = when {
        activePrayer != null -> "$activePrayer due now"
        allDone -> "All done"
        nextPrayer != null -> "Next: $nextPrayer"
        else -> "All done"
    }
    val detailText = when {
        activePrayer != null -> "Complete it to unlock your apps."
        allDone -> "Every prayer marked for today"
        nextTime != null -> "Starts at $nextTime"
        else -> ""
    }

    Card(
        modifier = Modifier.fillMaxWidth().background(
            Brush.verticalGradient(listOf(skyTop, skyBottom)),
            heroShape
        ),
        shape = heroShape,
        colors = CardDefaults.cardColors(containerColor = Color.Transparent)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(modifier = Modifier.fillMaxWidth().height(268.dp)) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeWidth = 12.dp.toPx()
                    val centerX = size.width / 2f
                    val radius = size.width / 2f - 30.dp.toPx()
                    val centerY = 30.dp.toPx() + radius
                    // Matches the reference: a shallow 172-degree dome of thick gold beads.
                    val startAngle = 184f
                    val totalSweep = 172f
                    val gap = 9f
                    val segments = PrayerManager.PRAYERS.size
                    val segmentSweep = (totalSweep - gap * (segments - 1)) / segments
                    // One bead per prayer: a bead turns gold when that prayer is done.
                    val filled = doneToday.coerceIn(0, segments)

                    for (i in 0 until segments) {
                        drawArc(
                            color = if (i < filled) gold else track,
                            startAngle = startAngle + i * (segmentSweep + gap),
                            sweepAngle = segmentSweep,
                            useCenter = false,
                            topLeft = Offset(centerX - radius, centerY - radius),
                            size = Size(radius * 2, radius * 2),
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                        )
                    }

                    // The sun and crescent sit just below the open ends of the arch.
                    val endsY = centerY - radius * 0.0698f
                    drawSun(
                        center = Offset(16.dp.toPx(), endsY + 66.dp.toPx()),
                        radius = 11.dp.toPx(),
                        color = Color(0xFFF2C14E)
                    )
                    drawCrescent(
                        center = Offset(size.width - 17.dp.toPx(), endsY + 66.dp.toPx()),
                        radius = 13.dp.toPx(),
                        color = NoorIvory.copy(alpha = 0.32f)
                    )
                }

                Column(
                    modifier = Modifier.align(Alignment.Center).offset(y = 40.dp).padding(horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = streak.toString(),
                        fontSize = 48.sp,
                        fontWeight = FontWeight.Bold,
                        color = ink
                    )
                    Text(
                        text = "Today",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ink.copy(alpha = 0.72f)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = statusText,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = ink,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = detailText,
                        fontSize = 12.sp,
                        color = ink.copy(alpha = 0.78f),
                        textAlign = TextAlign.Center,
                        maxLines = 2
                    )
                }
            }

            TextButton(
                onClick = { StreakCard.share(context) },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Share,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = ink.copy(alpha = 0.85f)
                )
                Spacer(Modifier.width(6.dp))
                Text("Share streak", fontSize = 13.sp, color = ink.copy(alpha = 0.85f))
            }
        }
    }
}

private fun DrawScope.drawSun(center: Offset, radius: Float, color: Color) {
    drawCircle(color = color, radius = radius * 0.5f, center = center)
    for (i in 0 until 8) {
        val angle = Math.toRadians((i * 45).toDouble())
        val dx = (Math.cos(angle) * radius).toFloat()
        val dy = (Math.sin(angle) * radius).toFloat()
        drawLine(
            color = color,
            start = Offset(center.x + dx * 0.75f, center.y + dy * 0.75f),
            end = Offset(center.x + dx, center.y + dy),
            strokeWidth = radius * 0.16f,
            cap = StrokeCap.Round
        )
    }
}

private fun DrawScope.drawMoon(center: Offset, radius: Float, color: Color, cutoutColor: Color) {
    drawCircle(color = color, radius = radius, center = center)
    drawCircle(
        color = cutoutColor,
        radius = radius * 0.86f,
        center = Offset(center.x + radius * 0.46f, center.y - radius * 0.14f)
    )
}

private fun DrawScope.drawCrescent(center: Offset, radius: Float, color: Color) {
    val outer = Path().apply { addOval(Rect(center = center, radius = radius)) }
    val inner = Path().apply {
        addOval(
            Rect(
                center = Offset(center.x + radius * 0.46f, center.y - radius * 0.14f),
                radius = radius * 0.86f
            )
        )
    }
    val crescent = Path().apply { op(outer, inner, PathOperation.Difference) }
    drawPath(path = crescent, color = color)
}

@Composable
fun EditTimeRow(prayer: String, onTimeChanged: () -> Unit) {
    val context = LocalContext.current
    var minutes by remember { mutableIntStateOf(PrayerManager.getPrayerTimeMinutes(context, prayer)) }
    
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Text(prayer, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        
        TextButton(
            onClick = {
                val h = minutes / 60
                val m = minutes % 60
                TimePickerDialog(context, { _, hour, minute ->
                    val newMinutes = hour * 60 + minute
                    PrayerManager.setPrayerTimeMinutes(context, prayer, newMinutes)
                    minutes = newMinutes
                    if (prayer == "Fajr") {
                        PrayerManager.notifyPrayerTimesChanged(context)
                    }
                    onTimeChanged()
                }, h, m, false).show()
            },
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary)
        ) {
            Text(minutesToLabel(minutes), fontWeight = FontWeight.Bold)
        }
    }
}

data class AppInfo(val name: String, val packageName: String, val icon: Drawable)

@Composable
fun AppsTab() {
    val context = LocalContext.current
    val pm = context.packageManager
    
    val essentialKeywords = remember {
        listOf(
            "dialer", "contacts", "messaging", "mms", "sms", "camera",
            "deskclock", "clock", "settings", "phone", "maps", "gmail",
            "prayershield"
        )
    }

    fun isEssential(packageName: String): Boolean {
        val lower = packageName.lowercase()
        return essentialKeywords.any { lower.contains(it) }
    }
    
    val installedApps = remember {
        val intent = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            .map { 
                AppInfo(
                    it.loadLabel(pm).toString(),
                    it.activityInfo.packageName,
                    it.loadIcon(pm)
                )
            }
            .distinctBy { it.packageName }
            .filter { it.packageName != context.packageName } // Don't block self
            .sortedBy { it.name.lowercase() }
    }
    
    val blockedApps = remember { mutableStateListOf<String>().apply { addAll(PrayerManager.getBlockedApps(context)) } }
    
    Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Protected Apps", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                val currentlyBlocked = PrayerManager.getBlockedApps(context)
                val allPkgs = installedApps.map { it.packageName }.toSet()
                
                if (currentlyBlocked.size >= allPkgs.size) {
                    PrayerManager.setBlockedApps(context, emptySet())
                    blockedApps.clear()
                } else {
                    PrayerManager.setBlockedApps(context, allPkgs)
                    blockedApps.clear()
                    blockedApps.addAll(allPkgs)
                }
                PrayerWidgetProvider.refreshAll(context)
                PrayerGridWidgetProvider.refreshAll(context)
            }) {
                Text(if (blockedApps.size >= installedApps.size) "Clear All" else "Select All")
            }
        }
        
        Text("Selected apps will be restricted during prayer times.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        
        Spacer(Modifier.height(16.dp))

        Button(
            onClick = {
                val nonEssential = installedApps.filter { !isEssential(it.packageName) }.map { it.packageName }.toSet()
                PrayerManager.setBlockedApps(context, nonEssential)
                blockedApps.clear()
                blockedApps.addAll(nonEssential)
                PrayerWidgetProvider.refreshAll(context)
                PrayerGridWidgetProvider.refreshAll(context)
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
        ) {
            Text("Block All Except Essential", fontSize = 14.sp)
        }
        
        Spacer(Modifier.height(16.dp))
        
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
            items(installedApps) { app ->
                val isBlocked = blockedApps.contains(app.packageName)
                Card(
                    modifier = Modifier.fillMaxWidth().clickable {
                        val newSet = PrayerManager.getBlockedApps(context)
                        if (isBlocked) {
                            newSet.remove(app.packageName)
                            blockedApps.remove(app.packageName)
                        } else {
                            newSet.add(app.packageName)
                            blockedApps.add(app.packageName)
                        }
                        PrayerManager.setBlockedApps(context, newSet)
                        PrayerWidgetProvider.refreshAll(context)
                        PrayerGridWidgetProvider.refreshAll(context)
                    },
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isBlocked) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                    ),
                    border = if (isBlocked) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)) else null
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            bitmap = app.icon.toBitmap().asImageBitmap(),
                            contentDescription = null,
                            modifier = Modifier.size(44.dp).clip(CircleShape)
                        )
                        Spacer(Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(app.name, fontWeight = if (isBlocked) FontWeight.Bold else FontWeight.Normal, fontSize = 16.sp)
                            Text(app.packageName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                        Checkbox(
                            checked = isBlocked,
                            onCheckedChange = null,
                            colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ProtectTab(
    onSwitchToClassic: () -> Unit,
    isAmoled: Boolean,
    onAmoledToggle: (Boolean) -> Unit,
    onOpenApps: () -> Unit
) {
    val context = LocalContext.current
    var isProtectSettings by remember { mutableStateOf(PrayerManager.isProtectSettingsEnabled(context)) }
    var isAutoLocation by remember { mutableStateOf(PrayerManager.isAutoLocationEnabled(context)) }
    var isSafeTimes by remember { mutableStateOf(PrayerManager.isSafeTimesEnabled(context)) }
    var userName by remember { mutableStateOf(PrayerManager.getUserName(context)) }
    var dynamicSky by remember { mutableStateOf(PrayerManager.isDynamicStreakBackgroundEnabled(context)) }
    var guidedRequired by remember { mutableStateOf(PrayerManager.isGuidedMarkRequired(context)) }
    var sendStills by remember { mutableStateOf(PrayerManager.sendStillsToAi(context)) }
    var skipFajr by remember { mutableStateOf(PrayerManager.isFajrSkipped(context)) }
    var backgroundLocationOk by remember { mutableStateOf(PrayerManager.hasBackgroundLocation(context)) }
    LifecycleResumeEffect(Unit) {
        backgroundLocationOk = PrayerManager.hasBackgroundLocation(context)
        onPauseOrDispose { }
    }
    
    val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    val adminComp = ComponentName(context, PrayerShieldDeviceAdminReceiver::class.java)
    var isAdminActive by remember { mutableStateOf(dpm.isAdminActive(adminComp)) }

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
        Text("Personalization", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        
        SettingsCard {
            NameSettingRow(userName) {
                userName = it
                PrayerManager.setUserName(context, it)
            }
            Spacer(Modifier.height(16.dp))
            ToggleRow("AMOLED Black", "True black background for OLED screens.", isAmoled, onAmoledToggle)
            Spacer(Modifier.height(16.dp))
            ToggleRow(
                "Dynamic Streak Background",
                "Sky gradient that changes with the prayer in focus.",
                dynamicSky
            ) {
                dynamicSky = it
                PrayerManager.setDynamicStreakBackgroundEnabled(context, it)
            }
            Spacer(Modifier.height(16.dp))
            ToggleRow(
                "Require Guided Prayer",
                "A prayer is only marked after a timed guided session.",
                guidedRequired
            ) {
                guidedRequired = it
                PrayerManager.setGuidedMarkRequired(context, it)
            }
            Spacer(Modifier.height(16.dp))
            ToggleRow(
                "Send Stills to AI",
                "Attach two frames of your posture to the request. Off keeps every image on the phone.",
                sendStills
            ) {
                sendStills = it
                PrayerManager.setSendStillsToAi(context, it)
            }
            Spacer(Modifier.height(16.dp))
            ToggleRow(
                "Skip Fajr",
                "Fajr no longer breaks the streak — the day counts on the other four.",
                skipFajr
            ) {
                skipFajr = it
                PrayerManager.setSkipFajr(context, it)
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onOpenApps,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) {
                Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Blocked apps")
            }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    PrayerManager.setUiStyle(context, "Classic")
                    onSwitchToClassic()
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
            ) {
                Text("Switch to Classic UI")
            }
        }

        Spacer(Modifier.height(32.dp))
        Text("Safe Times (School/Work)", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))

        SettingsCard {
            ToggleRow("Safe Times Enabled", "Don't block apps during these hours.", isSafeTimes) {
                isSafeTimes = it
                PrayerManager.setSafeTimesEnabled(context, it)
                if (it && PrayerManager.shouldNotifyForPrayerBreak(context)) {
                    PrayerManager.notifyPrayerTimesChanged(context)
                }
            }
            Spacer(Modifier.height(16.dp))
            
            var safeStart by remember { mutableIntStateOf(PrayerManager.getSafeStartTime(context)) }
            var safeEnd by remember { mutableIntStateOf(PrayerManager.getSafeEndTime(context)) }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        TimePickerDialog(context, { _, h, m ->
                            val mins = h * 60 + m
                            PrayerManager.setSafeStartTime(context, mins)
                            safeStart = mins
                        }, safeStart / 60, safeStart % 60, false).show()
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
                ) {
                    Text("Start: ${minutesToLabel(safeStart)}", fontSize = 12.sp)
                }

                Button(
                    onClick = {
                        TimePickerDialog(context, { _, h, m ->
                            val mins = h * 60 + m
                            PrayerManager.setSafeEndTime(context, mins)
                            safeEnd = mins
                        }, safeEnd / 60, safeEnd % 60, false).show()
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
                ) {
                    Text("End: ${minutesToLabel(safeEnd)}", fontSize = 12.sp)
                }
            }

            Spacer(Modifier.height(12.dp))
            var safeDays by remember { mutableStateOf(PrayerManager.getSafeDays(context)) }
            val dayChoices = listOf(
                Calendar.MONDAY to "Mo",
                Calendar.TUESDAY to "Tu",
                Calendar.WEDNESDAY to "We",
                Calendar.THURSDAY to "Th",
                Calendar.FRIDAY to "Fr",
                Calendar.SATURDAY to "Sa",
                Calendar.SUNDAY to "Su"
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                dayChoices.forEach { (day, label) ->
                    val on = day in safeDays
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (on) Color(0xFF8FA596) else MaterialTheme.colorScheme.surfaceVariant)
                            .clickable {
                                val next = if (on) safeDays - day else safeDays + day
                                safeDays = next
                                PrayerManager.setSafeDays(context, next)
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            label,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (on) Color(0xFF0E1B3D) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Safe Times apply only on the days selected here. Every day is on by default; turn off the ones that aren't school or work.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(32.dp))
        Text("Integrations", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))

        SettingsCard {
            ToggleRow("Auto Location", "Update prayer times in the background.", isAutoLocation) {
                isAutoLocation = it
                PrayerManager.setAutoLocationEnabled(context, it)
            }
            if (isAutoLocation && !backgroundLocationOk) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Paused: the app only has location while it is open, so the times may be " +
                        "stale. It needs Location set to \"Allow all the time\".",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.error
                )
                TextButton(
                    onClick = { openAppLocationSettings(context) },
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text("Open location settings", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        Spacer(Modifier.height(32.dp))
        Text("Security", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))

        SettingsCard {
            ToggleRow("Protect Settings", "Block Settings app during prayer times.", isProtectSettings) {
                isProtectSettings = it
                PrayerManager.setProtectSettingsEnabled(context, it)
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    if (!isAdminActive) {
                        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComp)
                            putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Protects the app from being uninstalled.")
                        }
                        context.startActivity(intent)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                enabled = !isAdminActive
            ) {
                Text(if (isAdminActive) "Uninstall Protection is ON" else "Enable Uninstall Protection")
            }
        }

        Spacer(Modifier.height(32.dp))
        Text("Backup", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))

        BackupSettingsCard()

        Spacer(Modifier.height(32.dp))
        Text("App updates", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))

        UpdateSettingsCard()

        Spacer(Modifier.height(32.dp))

        Button(
            onClick = {
                PrayerManager.resetToday(context)
                PrayerWidgetProvider.refreshAll(context)
                PrayerGridWidgetProvider.refreshAll(context)
                Toast.makeText(context, "Progress reset for today", Toast.LENGTH_SHORT).show()
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text("Reset Today's Progress")
        }
    }
}

@Composable
fun NameSettingRow(name: String, onNameChange: (String) -> Unit) {
    var showDialog by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth().clickable { showDialog = true },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Your Name", fontWeight = FontWeight.Bold)
            Text(
                text = name.ifBlank { "Shown in the dashboard greeting" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text("Edit", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
    }

    if (showDialog) {
        var draft by remember { mutableStateOf(name) }
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text("Your name") },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { if (it.length <= 24) draft = it },
                    singleLine = true,
                    placeholder = { Text("e.g. Mohammad") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onNameChange(draft.trim())
                    showDialog = false
                }) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = if (MaterialTheme.colorScheme.background == Color.Black) Color(0xFF111111) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(20.dp), content = content)
    }
}

@Composable
fun ToggleRow(title: String, desc: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** Sits above the prayer list when automatic times cannot run in the background. */
@Composable
fun LocationWarningCard(onAllowAllTheTime: () -> Unit, onUpdateNow: () -> Unit) {
    val context = LocalContext.current
    val updatedAt = remember { PrayerManager.getPrayerTimesUpdatedAt(context) }
    val lastUpdate = if (updatedAt > 0L) {
        "Last updated " + SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(updatedAt)) + "."
    } else {
        "No time has come from a location fix yet."
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(
                "Prayer times may be stale",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Automatic updates need location set to \"Allow all the time\". Right now they " +
                    "only run while the app is open. $lastUpdate",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
            )
            Spacer(Modifier.height(4.dp))
            Row {
                TextButton(onClick = onAllowAllTheTime, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text(
                        "Allow all the time",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
                TextButton(onClick = onUpdateNow, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text(
                        "Update now",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }
    }
}

private fun openAppLocationSettings(context: Context) {
    context.startActivity(
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        )
    )
}

/** Export and import of everything the app keeps, protected by a passphrase. */
@Composable
internal fun BackupSettingsCard(onRestored: (() -> Unit)? = null) {
    val context = LocalContext.current
    BackupSettingsCard(
        onRestored = onRestored,
        importBackup = { uri, pass -> DataBackup.import(context, uri, pass) }
    )
}

/**
 * The same card with the restore action injected, so the import confirmation can
 * be driven by a test without writing over the phone's real preferences.
 */
@Composable
internal fun BackupSettingsCard(
    onRestored: (() -> Unit)?,
    importBackup: (Uri, String) -> Int
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showDialog by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var passphrase by remember { mutableStateOf("") }
    var pendingImport by remember { mutableStateOf<Pair<Uri, String>?>(null) }
    // Key derivation takes a moment on purpose, so the buttons say something is
    // happening instead of letting a second tap start another file.
    var working by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(DataBackup.FILE_MIME)
    ) { uri ->
        if (uri == null) {
            passphrase = ""
            return@rememberLauncherForActivityResult
        }
        val pass = passphrase
        passphrase = ""
        scope.launch {
            working = true
            val outcome = withContext(Dispatchers.IO) {
                runCatching { DataBackup.export(context, uri, pass) }
            }
            withContext(Dispatchers.Main) {
                working = false
                val message = outcome.fold(
                    onSuccess = { "Encrypted backup saved ($it settings)" },
                    onFailure = { "Export failed: ${it.message ?: "unknown error"}" }
                )
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) {
            passphrase = ""
            return@rememberLauncherForActivityResult
        }
        // Hold the file until the confirmation below says yes.
        pendingImport = uri to passphrase
        passphrase = ""
    }

    fun runImport(uri: Uri, pass: String) {
        scope.launch {
            working = true
            val outcome = withContext(Dispatchers.IO) {
                runCatching { importBackup(uri, pass) }
            }
            withContext(Dispatchers.Main) {
                working = false
                outcome.onSuccess { restored ->
                    Toast.makeText(context, "Restored $restored settings", Toast.LENGTH_LONG).show()
                    // Every screen reads the new values from a fresh start. A host that
                    // also has to change UI style can replace the whole activity.
                    if (onRestored != null) onRestored()
                    else (context as? android.app.Activity)?.recreate()
                }.onFailure { error ->
                    val message = when (error) {
                        is DataBackup.WrongPassphrase ->
                            "Wrong passphrase, or the file is damaged - nothing was changed"
                        is DataBackup.NotABackup -> "That file is not a Prayer Shield backup"
                        else -> "Import failed: ${error.message ?: "unknown error"}"
                    }
                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    SettingsCard {
        Text("Move your data", fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(
            "History, blocked apps, prayer times, Safe Times and the league identity go into " +
                "one password-protected file. Android backups skip all of it, so this file is " +
                "the only copy you can move to a new phone yourself.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { importing = false; showDialog = true },
                modifier = Modifier.weight(1f),
                enabled = !working,
                shape = RoundedCornerShape(12.dp)
            ) { Text("Export", fontSize = 13.sp) }
            Button(
                onClick = { importing = true; showDialog = true },
                modifier = Modifier.weight(1f),
                enabled = !working,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) { Text("Import", fontSize = 13.sp) }
        }
        if (working) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Working on the encrypted file...",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Keep the passphrase somewhere safe. Without it the file cannot be opened, and " +
                "nobody can recover it for you.",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    if (showDialog) {
        var pass by remember { mutableStateOf("") }
        var again by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(if (importing) "Import from a backup" else "Export a backup") },
            text = {
                Column {
                    Text(
                        if (importing) {
                            "Enter the passphrase you used when you exported this file. Nothing " +
                                "on the phone changes unless it decrypts."
                        } else {
                            "Choose a passphrase of at least ${DataBackup.MIN_PASSPHRASE} characters. " +
                                "It is the only way to open the file again."
                        },
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = pass,
                        onValueChange = { pass = it; error = null },
                        label = { Text("Passphrase") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (!importing) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = again,
                            onValueChange = { again = it; error = null },
                            label = { Text("Repeat passphrase") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    error?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    when {
                        pass.length < DataBackup.MIN_PASSPHRASE ->
                            error = "Use at least ${DataBackup.MIN_PASSPHRASE} characters"
                        !importing && pass != again -> error = "The passphrases do not match"
                        else -> {
                            passphrase = pass
                            showDialog = false
                            if (importing) importLauncher.launch(arrayOf("*/*"))
                            else exportLauncher.launch(DataBackup.suggestedName())
                        }
                    }
                }) {
                    Text(if (importing) "Choose file" else "Save file")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) { Text("Cancel") }
            }
        )
    }

    // The last gate before the file replaces anything: importing clears every
    // preference first, so this is the only place the old data can still win.
    pendingImport?.let { (uri, pass) ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = {
                Text("Replace everything on this phone?", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "Import takes over the whole phone: your prayer history, streak, " +
                        "blocked apps, prayer times, Safe Times, settings and league identity " +
                        "are replaced by the backup's contents. What is on the phone now is " +
                        "deleted and cannot be recovered unless you exported it first.",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingImport = null
                    runImport(uri, pass)
                }) {
                    Text(
                        "Replace my data",
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingImport = null }) { Text("Cancel") }
            }
        )
    }
}

internal fun minutesToLabel(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    val amPm = if (h < 12) "AM" else "PM"
    val h12 = when {
        h == 0 -> 12
        h > 12 -> h - 12
        else -> h
    }
    return "$h12:${m.toString().padStart(2, '0')} $amPm"
}
