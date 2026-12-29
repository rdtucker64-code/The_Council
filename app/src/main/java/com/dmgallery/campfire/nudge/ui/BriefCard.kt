package com.dmgallery.campfire.nudge.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dmgallery.campfire.DatabaseProvider
import com.dmgallery.campfire.nudge.BriefSummarizer
import com.dmgallery.campfire.nudge.NudgePrefs
import com.dmgallery.campfire.ui.shell.CouncilFeedCard
import com.dmgallery.campfire.ui.shell.CouncilVerbChip
import com.dmgallery.campfire.ui.theme.CardBorderSubtle
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun BriefHomeCard(
    onOpenBriefSettings: (() -> Unit)? = null,
    showEmptyPlaceholder: Boolean = false
) {
    val context = LocalContext.current
    if (!NudgePrefs.isBriefEnabled(context)) return

    val db = remember { DatabaseProvider.get(context) }
    val today = remember { LocalDate.now(ZoneId.systemDefault()).toString() }
    val brief by db.briefDao().observeForDay(today).collectAsState(initial = null)
    val bullets = remember(brief?.itemsJson) {
        brief?.itemsJson?.let { BriefSummarizer.decodeBulletsJson(it) }.orEmpty()
    }
    if (bullets.isEmpty()) {
        if (!showEmptyPlaceholder) return
        CouncilFeedCard(onClick = onOpenBriefSettings) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = "DAILY BRIEF",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Waiting for today's digest",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Summarizes your RSS feeds locally on Wi-Fi while charging.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (onOpenBriefSettings != null) {
                    Spacer(Modifier.width(12.dp))
                    CouncilVerbChip(verb = "Check")
                }
            }
        }
        return
    }

    CouncilFeedCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "DAILY BRIEF",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Today's Digest",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            CouncilVerbChip(
                verb = "${bullets.size} items",
                accent = true,
                onClick = onOpenBriefSettings
            )
        }

        bullets.forEachIndexed { idx, b ->
            if (idx > 0) {
                HorizontalDivider(color = CardBorderSubtle)
            }
            val canOpenLink = b.link.startsWith("https://", ignoreCase = true) ||
                b.link.startsWith("http://", ignoreCase = true)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = canOpenLink) {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(b.link)))
                        } catch (_: Throwable) {}
                    }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = b.source.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = b.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = b.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (canOpenLink) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, CardBorderSubtle)
                    ) {
                        Text(
                            text = "Read",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}
