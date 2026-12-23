package com.dmgallery.campfire.nudge.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dmgallery.campfire.DatabaseProvider
import com.dmgallery.campfire.nudge.BriefSummarizer
import com.dmgallery.campfire.nudge.NudgePrefs
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun BriefHomeCard() {
    val context = LocalContext.current
    if (!NudgePrefs.isBriefEnabled(context)) return

    val db = remember { DatabaseProvider.get(context) }
    val today = remember { LocalDate.now(ZoneId.systemDefault()).toString() }
    val brief by db.briefDao().observeForDay(today).collectAsState(initial = null)
    val bullets = remember(brief?.itemsJson) {
        brief?.itemsJson?.let { BriefSummarizer.decodeBulletsJson(it) }.orEmpty()
    }
    if (bullets.isEmpty()) return

    Surface(
        shape = RoundedCornerShape(0.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "Today's Brief",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            bullets.forEach { b ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = b.link.startsWith("https://", ignoreCase = true) || b.link.startsWith("http://", ignoreCase = true)) {
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(b.link)))
                            } catch (_: Throwable) {}
                        }
                ) {
                    Text(
                        "${b.source}: ${b.title}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        b.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
