package com.dmgallery.campfire.estimator.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dmgallery.campfire.estimator.GenerationProgress

/**
 * Shown while the recursive pipeline runs. Mirrors the DndBuildProgressScreen
 * pattern already in Campfire: a determinate bar once we know the phase count.
 */
@Composable
fun GenerationProgressScreen(
    progress: GenerationProgress,
    onResume: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "BUILDING ESTIMATE",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 2.sp
        )
        Spacer(Modifier.height(28.dp))

        if (progress.total > 0) {
            LinearProgressIndicator(
                progress = {
                    (progress.current.toFloat() / progress.total.toFloat())
                        .coerceIn(0f, 1f)
                },
                modifier = Modifier.fillMaxWidth().height(6.dp)
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "Step ${progress.current} of ${progress.total}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            CircularProgressIndicator(modifier = Modifier.size(40.dp))
        }

        Spacer(Modifier.height(24.dp))
        Text(
            progress.stage,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
        if (progress.detail.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                progress.detail,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }

        if (progress.stage.startsWith("Failed") && onResume != null) {
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onResume,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Resume")
            }
        }

        Spacer(Modifier.height(32.dp))
        Text(
            "The model runs entirely on-device. A full estimate takes several passes, " +
                "so this can take a few minutes on longer jobs.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
