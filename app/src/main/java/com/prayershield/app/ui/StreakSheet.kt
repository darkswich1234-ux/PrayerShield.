package com.prayershield.app.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.prayershield.app.PrayerManager
import com.prayershield.app.StreakApi
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val Gold = Color(0xFFE3C88F)
private val Sage = Color(0xFF8FA596)
private val Navy = Color(0xFF0E1B3D)

/**
 * The streak drawer: current/best totals, streak freezes, a calendar of kept days
 * and the random league name this install publishes under. Everything is read from
 * local preferences, so opening it costs no network or background work.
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
                LeagueNameCard()
                Spacer(Modifier.height(16.dp))
                FreezeCard()
                Spacer(Modifier.height(20.dp))
                StreakCalendar()
                Spacer(Modifier.height(14.dp))
                CalendarLegend()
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
    val context = LocalContext.current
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
    val context = LocalContext.current
    val available = PrayerManager.getAvailableFreezes(context)
    val earned = PrayerManager.getFreezesEarned(context)
    val untilNext = PrayerManager.getDaysUntilNextFreeze(context)

    val detail = when {
        available > 0 -> "$available ready — a missed day is covered automatically."
        earned >= PrayerManager.MAX_FREEZES -> "Both earned. Missed days are covered automatically."
        else -> "Earn one every 7 completed days — $untilNext to go."
    }

    Surface(shape = RoundedCornerShape(18.dp), color = Gold.copy(alpha = 0.16f)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(shape = CircleShape, color = Gold, modifier = Modifier.size(38.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    // Frost: six arms, each with two small branches.
                    Canvas(modifier = Modifier.size(20.dp)) {
                        val c = Offset(size.width / 2f, size.height / 2f)
                        val radius = size.minDimension / 2f
                        val stroke = 1.5.dp.toPx()
                        repeat(6) { index ->
                            val angle = Math.toRadians((index * 60).toDouble())
                            val cosA = kotlin.math.cos(angle).toFloat()
                            val sinA = kotlin.math.sin(angle).toFloat()
                            drawLine(
                                color = Navy,
                                start = c,
                                end = Offset(c.x + cosA * radius, c.y + sinA * radius),
                                strokeWidth = stroke,
                                cap = StrokeCap.Round
                            )
                            val branchRoot = Offset(c.x + cosA * radius * 0.6f, c.y + sinA * radius * 0.6f)
                            listOf(-40.0, 40.0).forEach { offsetDegrees ->
                                val branchAngle = Math.toRadians(index * 60.0 + offsetDegrees)
                                drawLine(
                                    color = Navy,
                                    start = branchRoot,
                                    end = Offset(
                                        branchRoot.x + kotlin.math.cos(branchAngle).toFloat() * radius * 0.34f,
                                        branchRoot.y + kotlin.math.sin(branchAngle).toFloat() * radius * 0.34f
                                    ),
                                    strokeWidth = stroke,
                                    cap = StrokeCap.Round
                                )
                            }
                        }
                    }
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
                    Box(
                        modifier = Modifier.size(12.dp).clip(CircleShape).background(
                            if (index < available) Gold else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.22f)
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun StreakCalendar() {
    val context = LocalContext.current
    val monthOffset = remember { androidx.compose.runtime.mutableIntStateOf(0) }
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
private fun LeagueNameCard() {
    val context = LocalContext.current
    val handle = remember { StreakApi.handle(context) }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Text(
                "Your league name",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "@$handle",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = Gold
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Made on this device. Your streak updates in the background under this name — " +
                    "nothing else about you is shared.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
