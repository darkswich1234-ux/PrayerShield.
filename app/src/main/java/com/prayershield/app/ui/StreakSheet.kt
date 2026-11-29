package com.prayershield.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.prayershield.app.PrayerManager
import com.prayershield.app.StreakApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val Gold = Color(0xFFE3C88F)
private val Sage = Color(0xFF8FA596)
private val Navy = Color(0xFF0E1B3D)

/**
 * The streak drawer: current/best totals, streak freezes, and a calendar of the
 * days that kept the chain alive. Everything is read from the local preferences,
 * so opening it costs a handful of set lookups and no network or background work.
 */
@Composable
fun StreakSheet(onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.92f).padding(vertical = 20.dp),
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier.padding(20.dp).verticalScroll(rememberScrollState())
            ) {
                StreakHeader(onDismiss)
                Spacer(Modifier.height(16.dp))
                StreakNumbers()
                Spacer(Modifier.height(16.dp))
                FreezeCard()
                Spacer(Modifier.height(20.dp))
                StreakCalendar()
                Spacer(Modifier.height(14.dp))
                CalendarLegend()
                Spacer(Modifier.height(18.dp))
                PublishSection()
            }
        }
    }
}

@Composable
private fun StreakHeader(onDismiss: () -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Your streak",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss) {
                Icon(Icons.Filled.Close, contentDescription = "Close")
            }
        }
        Text(
            "A day counts when all five prayers are marked.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun StreakNumbers() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val current = PrayerManager.getCurrentStreak(context)
    val best = PrayerManager.getBestStreak(context)
    val total = PrayerManager.getCompletedDates(context).size

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatBox("Current", current.toString(), Modifier.weight(1f))
        StatBox("Best", best.toString(), Modifier.weight(1f))
        StatBox("Days", total.toString(), Modifier.weight(1f))
    }
}

@Composable
private fun StatBox(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 14.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun FreezeCard() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val available = PrayerManager.getAvailableFreezes(context)
    val earned = PrayerManager.getFreezesEarned(context)
    val untilNext = PrayerManager.getDaysUntilNextFreeze(context)

    val detail = when {
        available > 0 -> "$available ready — a missed day is covered automatically."
        earned >= PrayerManager.MAX_FREEZES -> "Both earned. Missed days are covered automatically."
        else -> "Earn one every 7 completed days — $untilNext to go."
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Gold.copy(alpha = 0.16f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(shape = CircleShape, color = Gold, modifier = Modifier.size(38.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Text("❄", fontSize = 18.sp, color = Navy)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Streak freezes",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(detail, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(PrayerManager.MAX_FREEZES) { index ->
                    val filled = index < available
                    Box(
                        modifier = Modifier.size(12.dp).clip(CircleShape).background(
                            if (filled) Gold else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.22f)
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun StreakCalendar() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val monthOffset = androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val month = remember(monthOffset.intValue) {
        Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, monthOffset.intValue)
        }
    }
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    val monthFmt = remember { SimpleDateFormat("MMMM yyyy", Locale.US) }
    val completed = PrayerManager.getCompletedDates(context)
    val frozen = PrayerManager.getFrozenDates(context)
    val today = fmt.format(Date())

    val firstDayOffset = month.get(Calendar.DAY_OF_WEEK) - 1
    val daysInMonth = month.getActualMaximum(Calendar.DAY_OF_MONTH)
    val cells = buildList<Int?> {
        repeat(firstDayOffset) { add(null) }
        for (day in 1..daysInMonth) add(day)
        while (size % 7 != 0) add(null)
    }

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                monthFmt.format(month.time),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Text(
                "‹",
                fontSize = 22.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clip(CircleShape).clickable { monthOffset.intValue -= 1 }.padding(horizontal = 10.dp)
            )
            Text(
                "›",
                fontSize = 22.sp,
                color = if (monthOffset.intValue >= 0) {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(enabled = monthOffset.intValue < 0) { monthOffset.intValue += 1 }
                    .padding(horizontal = 10.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth()) {
            listOf("S", "M", "T", "W", "T", "F", "S").forEach { label ->
                Text(
                    label,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { day ->
                    Box(modifier = Modifier.weight(1f).aspectRatio(1f).padding(2.dp)) {
                        if (day == null) return@Box
                        val key = fmt.format(
                            Calendar.getInstance().apply {
                                time = month.time
                                set(Calendar.DAY_OF_MONTH, day)
                            }.time
                        )
                        DayCell(
                            day = day,
                            completed = completed.contains(key),
                            frozen = frozen.contains(key),
                            isToday = key == today
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCell(day: Int, completed: Boolean, frozen: Boolean, isToday: Boolean) {
    val background = when {
        completed -> Gold
        frozen -> Sage
        else -> Color.Transparent
    }
    val shape = CircleShape
    val border = if (isToday && background == Color.Transparent) {
        Modifier.border(1.5.dp, Gold, shape)
    } else {
        Modifier
    }
    Box(
        modifier = Modifier.fillMaxSize().clip(shape).background(background).then(border),
        contentAlignment = Alignment.Center
    ) {
        Text(
            day.toString(),
            fontSize = 12.sp,
            fontWeight = if (completed || frozen || isToday) FontWeight.Bold else FontWeight.Normal,
            color = when {
                completed || frozen -> Navy
                isToday -> Gold
                else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
            }
        )
    }
}

@Composable
private fun CalendarLegend() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        LegendDot(Gold, "Done")
        Spacer(Modifier.width(14.dp))
        LegendDot(Sage, "Freeze")
        Spacer(Modifier.width(14.dp))
        Text(
            "Mark all five to light a day",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PublishSection() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var url by remember { mutableStateOf(StreakApi.publicUrl(context)) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (url == null) "Publish your streak" else "Published",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        url ?: "Creates a public link. Only your name, streak and today's five beads are sent.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(10.dp))
                Button(
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { runCatching { StreakApi.publish(context) } }
                            busy = false
                            result
                                .onSuccess { url = it }
                                .onFailure { error = it.message ?: "Could not publish" }
                        }
                    },
                    enabled = !busy
                ) {
                    Text(if (busy) "…" else if (url == null) "Publish" else "Update")
                }
            }
            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
