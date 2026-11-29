package com.prayershield.app.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prayershield.app.PrayerManager

private val Gold = Color(0xFFE3C88F)
private val Sage = Color(0xFF8FA596)
private val CardNavy = Color(0xFF172A51)

/**
 * One prayer as a full-width row: state bead, name, time, and the tap target on
 * the right. Tapping anywhere on the row marks it, same as before.
 */
@Composable
fun PrayerRow(
    prayer: String,
    activePrayer: String?,
    requireGuided: Boolean = false,
    onGuidedRequested: () -> Unit = {},
    onMarked: () -> Unit
) {
    val context = LocalContext.current
    val isPrayed = PrayerManager.isPrayed(context, prayer)
    val accounted = PrayerManager.isAccounted(context, prayer)
    val isActive = prayer == activePrayer && !accounted
    val markable = !accounted && PrayerManager.canMarkPrayed(context, prayer)
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    val background = when {
        accounted || isActive -> CardNavy
        dark -> Color(0xFF161616)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    }
    val titleColor = if (accounted || isActive) Color(0xFFF8F6F1) else MaterialTheme.colorScheme.onSurface
    val mutedColor = if (accounted || isActive) Color(0xFFC3C9D6) else MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(enabled = !accounted) {
                if (!PrayerManager.canMarkPrayed(context, prayer)) {
                    Toast.makeText(context, "Not time for $prayer yet.", Toast.LENGTH_SHORT).show()
                } else if (requireGuided) {
                    onGuidedRequested()
                } else {
                    PrayerManager.markPrayed(context, prayer)
                    onMarked()
                    Toast.makeText(context, "$prayer marked as prayed!", Toast.LENGTH_SHORT).show()
                }
            },
        shape = RoundedCornerShape(20.dp),
        color = background,
        border = if (isActive) BorderStroke(1.5.dp, Gold) else null
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (accounted) {
                Box(
                    modifier = Modifier.size(30.dp).clip(CircleShape).background(Sage),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = Color(0xFFF8F6F1)
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .border(1.5.dp, mutedColor.copy(alpha = 0.5f), CircleShape)
                )
            }

            Spacer(Modifier.width(14.dp))
            Text(
                text = prayer,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = titleColor,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = minutesToLabel(PrayerManager.getPrayerTimeMinutes(context, prayer)),
                fontSize = 16.sp,
                color = mutedColor
            )
            Spacer(Modifier.width(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (accounted) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = mutedColor
                    )
                } else {
                    Box(
                        modifier = Modifier.size(14.dp).border(
                            1.5.dp,
                            if (markable) Gold else mutedColor.copy(alpha = 0.45f),
                            CircleShape
                        )
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = when {
                        isPrayed -> "Done"
                        accounted -> "Skipped"
                        markable -> if (requireGuided) "Pray" else "Mark"
                        else -> "Later"
                    },
                    fontSize = 14.sp,
                    fontWeight = if (markable) FontWeight.Bold else FontWeight.Normal,
                    color = when {
                        accounted -> mutedColor
                        markable -> Gold
                        else -> mutedColor.copy(alpha = 0.6f)
                    }
                )
            }
        }
    }
}
