package com.dmgallery.campfire.estimator.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The three-button estimator landing screen.
 *
 * Styling deliberately mirrors Campfire's existing [HomeBigButton]:
 * sharp corners, 2dp primary border, ExtraBold + 2.sp letterspacing.
 */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EstimatorHomeScreen(
    projectCount: Int?,
    onNewEstimate: () -> Unit,
    onUploadReceipt: () -> Unit,
    onViewProjects: () -> Unit,
    onViewReceipts: () -> Unit = {},
    onViewArchives: () -> Unit = {},
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "ESTIMATOR",
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 2.sp
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Text(
                "Cost estimating & receipts",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(bottom = 8.dp)
            )

            EstimatorBigButton(
                emoji = "🧾",
                text = "NEW ESTIMATE",
                subtitle = "Build a scope sheet and itemized quote from photos and a description",
                onClick = onNewEstimate
            )

            EstimatorBigButton(
                emoji = "📸",
                text = "UPLOAD RECEIPT",
                subtitle = "Scan a receipt, tag items to projects, and feed the cost database",
                onClick = onUploadReceipt
            )

            EstimatorBigButton(
                emoji = "📚",
                text = "VIEW RECEIPTS",
                subtitle = "Browse saved receipts, inspect items and manage price observations",
                onClick = onViewReceipts
            )

            EstimatorBigButton(
                emoji = "📁",
                text = "VIEW PROJECTS",
                subtitle = when (projectCount) {
                    null -> "Open saved estimates, scope sheets and photos"
                    0 -> "No projects yet"
                    1 -> "1 project saved"
                    else -> "$projectCount projects saved"
                },
                onClick = onViewProjects
            )

            EstimatorBigButton(
                emoji = "📦",
                text = "YEAR ARCHIVES",
                subtitle = "View accountant tax archives or archive current work for a fresh year",
                onClick = onViewArchives
            )

            Spacer(Modifier.height(8.dp))

            Text(
                "Estimates are generated on-device by the loaded model. " +
                    "All quantities and prices are computed locally.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
        }
    }
}

@Composable
fun EstimatorBigButton(
    emoji: String,
    text: String,
    subtitle: String,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth(0.92f)
            .clickable(enabled = enabled, onClick = onClick),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            2.dp,
            if (enabled) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
        )
    ) {
        Column(
            modifier = Modifier.padding(vertical = 22.dp, horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(text = emoji, fontSize = 30.sp)
            Spacer(Modifier.height(10.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 2.sp,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}
