package com.prayershield.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prayershield.app.LeagueEntry
import com.prayershield.app.PrayerManager
import com.prayershield.app.StreakApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

private val Gold = Color(0xFFE3C88F)
private val Sage = Color(0xFF8FA596)
private val Muted = Color(0xFF9AA7C0)

private data class LeagueTier(val name: String, val color: Color, val minStreak: Int)

private val TIERS = listOf(
    LeagueTier("Bronze", Color(0xFFB07A4A), 0),
    LeagueTier("Silver", Color(0xFFB9C2CC), 7),
    LeagueTier("Gold", Color(0xFFE3C88F), 30),
    LeagueTier("Platinum", Color(0xFF9ED7C6), 60),
    LeagueTier("Diamond", Color(0xFF8FB8E8), 120),
)

private const val PROMOTION_SPOTS = 3

/**
 * Weekly race, laid out like a league: your tier, the trophies you have unlocked,
 * how long is left, and the table. The countdown ticks once a minute while the
 * tab is open; nothing runs in the background.
 */
@Composable
fun LeagueTab() {
    val context = LocalContext.current
    val myHandle = remember { StreakApi.handle(context) }
    val best = remember { PrayerManager.getBestStreak(context) }
    val tier = TIERS.last { best >= it.minStreak }
    val nextTier = TIERS.firstOrNull { it.minStreak > best }

    var entries by remember { mutableStateOf<List<LeagueEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var millisLeft by remember { mutableLongStateOf(millisUntilReset()) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(reload) {
        loading = true
        error = null
        val result = runCatching { StreakApi.leaderboard() }
        loading = false
        result.onSuccess { entries = it }.onFailure { error = it.message ?: "Could not load the race." }
    }

    LaunchedEffect(Unit) {
        while (true) {
            millisLeft = millisUntilReset()
            delay(60_000)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
    ) {
        Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 14.dp)) {
            Text(
                "${tier.name} League",
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ClockGlyph(Muted)
                Spacer(Modifier.width(6.dp))
                Text(
                    timeLeftLabel(millisLeft),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Muted
                )
            }
            Spacer(Modifier.height(18.dp))
            TrophyStrip(best = best, current = tier)
            if (nextTier != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Reach a ${nextTier.minStreak}-day streak for ${nextTier.name}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))

        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            LeagueNameCard(onNameSaved = { reload++ })
            Spacer(Modifier.height(16.dp))
            Text(
                "Days kept since Monday decide the race.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(14.dp))

            when {
                loading -> Box(Modifier.fillMaxWidth().height(140.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Gold, strokeWidth = 2.dp)
                }

                error != null -> Text(
                    error ?: "",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                entries.isEmpty() -> EmptyLeague(millisLeft)

                else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    entries.forEachIndexed { index, entry ->
                        LeagueRow(entry, isMe = entry.handle == myHandle)
                        if (index == PROMOTION_SPOTS - 1 && entries.size > PROMOTION_SPOTS) {
                            PromotionLine()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyLeague(millisLeft: Long) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(96.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(com.prayershield.app.R.drawable.ic_trophy),
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = Gold.copy(alpha = 0.55f)
            )
        }
        Spacer(Modifier.height(18.dp))
        Text(
            "The next leaderboard starts in",
            fontSize = 15.sp,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(4.dp))
        Text(
            timeLeftLabel(millisLeft).lowercase(),
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = Sage
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Keep every prayer today and you enter it with progress.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun TrophyStrip(best: Int, current: LeagueTier) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TIERS.forEach { tier ->
            val unlocked = best >= tier.minStreak
            val isCurrent = tier == current
            Box(
                modifier = Modifier.size(if (isCurrent) 68.dp else 54.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isCurrent) {
                    Box(
                        modifier = Modifier.fillMaxSize().clip(CircleShape)
                            .background(tier.color.copy(alpha = 0.16f))
                    )
                }
                Icon(
                    painter = painterResource(com.prayershield.app.R.drawable.ic_trophy),
                    contentDescription = tier.name,
                    modifier = Modifier.size(if (isCurrent) 42.dp else 30.dp),
                    tint = if (unlocked) {
                        tier.color
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
                    }
                )
            }
        }
    }
}

@Composable
private fun PromotionLine() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = Sage.copy(alpha = 0.4f)
        )
        Text(
            "  promotion zone  ",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = Sage
        )
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = Sage.copy(alpha = 0.4f)
        )
    }
}

@Composable
private fun LeagueRow(entry: LeagueEntry, isMe: Boolean) {
    val promoted = entry.rank <= PROMOTION_SPOTS
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (isMe) Gold.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                entry.rank.toString(),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = if (promoted) Gold else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(32.dp)
            )
            if (promoted) {
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowUp,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = Sage
                )
                Spacer(Modifier.width(2.dp))
            } else {
                Spacer(Modifier.width(17.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    entry.name + if (isMe) "  (you)" else "",
                    fontSize = 15.sp,
                    fontWeight = if (isMe) FontWeight.Bold else FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                // A chosen name always keeps its handle underneath, so nobody can
                // pass themselves off as another racer.
                if (entry.handle.isNotBlank() && entry.handle != entry.name) {
                    Text(
                        "@${entry.handle}",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                "${entry.week}/7",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = Sage
            )
            Spacer(Modifier.width(10.dp))
            Text(
                "${entry.streak}d",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * The random name this install races under, with the control that takes it out of
 * the leaderboard (or puts it back). Lives here rather than in the streak drawer so
 * the calendar stays about days.
 */
@Composable
private fun LeagueNameCard(onNameSaved: () -> Unit) {
    val context = LocalContext.current
    val handle = remember { StreakApi.handle(context) }
    val scope = rememberCoroutineScope()
    var customName by remember { mutableStateOf(StreakApi.leagueName(context)) }
    var editing by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(StreakApi.isPublishingPaused(context)) }
    var confirming by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Text(
                "Your league name",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "@$handle",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = Gold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                if (customName.isBlank()) {
                    "Shown on the leaderboard as @$handle."
                } else {
                    "Shown on the leaderboard as \"$customName\"."
                },
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Text(
                if (paused) {
                    "Not in the leaderboard. Your streak still counts on this device."
                } else {
                    "Your streak updates here in the background under this name — " +
                        "nothing else about you is shared."
                },
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            note?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, fontSize = 12.sp, color = Sage)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(enabled = !busy, onClick = { editing = true }) {
                    Text(
                        "Change name",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    enabled = !busy,
                    onClick = {
                        if (paused) {
                            scope.launch {
                                busy = true
                                val result = runCatching { StreakApi.republish(context) }
                                busy = false
                                result.onSuccess {
                                    paused = false
                                    note = "Back in the leaderboard."
                                    onNameSaved()
                                }.onFailure { note = it.message ?: "Could not publish." }
                            }
                        } else {
                            confirming = true
                        }
                    }
                ) {
                    Text(
                        if (paused) "Publish again" else "Remove my public streak",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (paused) Gold else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (editing) {
        var draft by remember { mutableStateOf(customName) }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = {
                Text("Leaderboard name", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                Column {
                    Text(
                        "The name people see in this week's race. Your @$handle stays " +
                            "under it, so nobody can answer for you.",
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = draft,
                        onValueChange = {
                            if (it.length <= StreakApi.MAX_LEAGUE_NAME) draft = it
                        },
                        singleLine = true,
                        label = { Text("Name") },
                        placeholder = { Text("@$handle", fontSize = 14.sp) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Up to ${StreakApi.MAX_LEAGUE_NAME} letters, numbers, spaces and " +
                            ". _ ' -. Use a nickname rather than your full name: anyone with " +
                            "the leaderboard link can see it. Leave it empty to use @$handle.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        StreakApi.setLeagueName(context, draft)
                        customName = StreakApi.leagueName(context)
                        editing = false
                        note = null
                        if (paused) {
                            note = "Saved. Publishing is off, so it will show when you publish again."
                        } else {
                            scope.launch {
                                busy = true
                                val result = runCatching { StreakApi.syncNow(context) }
                                busy = false
                                result.onSuccess {
                                    note = "Leaderboard name saved."
                                    onNameSaved()
                                }.onFailure {
                                    note = "Saved; it will show after the next update."
                                }
                            }
                        }
                    }
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editing = false }) {
                    Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = {
                Text("Remove your public streak?", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "Your @$handle row leaves the leaderboard and nothing else is kept. " +
                        "Your streak keeps counting here, and publishing stays off until you turn it back on.",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirming = false
                        scope.launch {
                            busy = true
                            val result = runCatching { StreakApi.unpublish(context) }
                            busy = false
                            result.onSuccess {
                                paused = true
                                note = "Removed from the leaderboard."
                            }.onFailure { note = it.message ?: "Could not remove it." }
                        }
                    }
                ) {
                    Text("Remove", color = Gold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) {
                    Text("Keep it", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }
}

@Composable
private fun ClockGlyph(tint: Color) {
    Canvas(modifier = Modifier.size(13.dp)) {
        val r = size.minDimension / 2f
        val stroke = 1.4.dp.toPx()
        drawCircle(color = tint, radius = r - stroke / 2f, style = Stroke(width = stroke))
        drawLine(tint, center, Offset(center.x, center.y - r * 0.5f), stroke, cap = StrokeCap.Round)
        drawLine(tint, center, Offset(center.x + r * 0.4f, center.y), stroke, cap = StrokeCap.Round)
    }
}

private fun millisUntilReset(): Long {
    val now = Calendar.getInstance()
    val reset = Calendar.getInstance().apply {
        firstDayOfWeek = Calendar.MONDAY
        set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        if (!after(now)) add(Calendar.DAY_OF_WEEK, 7)
    }
    return reset.timeInMillis - now.timeInMillis
}

private fun timeLeftLabel(millis: Long): String {
    val totalMinutes = (millis / 60_000L).coerceAtLeast(0)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours >= 1 -> "$hours HOUR${if (hours == 1L) "" else "S"}"
        else -> "$minutes MINUTES"
    }
}
