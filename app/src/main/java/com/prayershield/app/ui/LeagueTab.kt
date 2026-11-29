package com.prayershield.app.ui

import androidx.compose.foundation.background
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prayershield.app.LeagueEntry
import com.prayershield.app.StreakApi

private val Gold = Color(0xFFE3C88F)
private val Sage = Color(0xFF8FA596)

/**
 * Weekly trophy race: whoever kept the most days since Monday leads.
 * Read-only, fetched once when the tab is opened — no polling.
 */
@Composable
fun LeagueTab() {
    val context = LocalContext.current
    val myHandle = remember { StreakApi.handle(context) }
    var entries by remember { mutableStateOf<List<LeagueEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val result = runCatching { StreakApi.leaderboard() }
        loading = false
        result.onSuccess { entries = it }
            .onFailure { error = it.message ?: "Could not load the race." }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)
    ) {
        Text(
            "Weekly trophy race",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            "Days kept since Monday. You are @$myHandle — your streak syncs on its own.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(18.dp))

        when {
            loading -> Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Gold, strokeWidth = 2.dp)
            }
            error != null -> Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            ) {
                Text(
                    error ?: "",
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            entries.isEmpty() -> Text(
                "No one has raced yet this week. Keep a day and you are first.",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                entries.forEach { entry -> LeagueRow(entry, isMe = entry.name == myHandle) }
            }
        }
    }
}

@Composable
private fun LeagueRow(entry: LeagueEntry, isMe: Boolean) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (isMe) Gold.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                entry.rank.toString(),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = if (entry.rank <= 3) Gold else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(34.dp)
            )
            Text(
                entry.name + if (isMe) "  (you)" else "",
                fontSize = 15.sp,
                fontWeight = if (isMe) FontWeight.Bold else FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(8.dp).clip(CircleShape).background(Sage))
            Spacer(Modifier.width(6.dp))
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
