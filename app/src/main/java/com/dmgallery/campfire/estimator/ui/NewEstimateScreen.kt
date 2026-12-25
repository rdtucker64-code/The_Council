package com.dmgallery.campfire.estimator.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Create-estimate screen.
 *
 * Name, description, and photos. Free text is where the model is genuinely useful,
 * so the user stays in natural language while the model proposes any needed measurements.
 */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewEstimateScreen(
    isModelReady: Boolean,
    errorBanner: String? = null,
    initialBrief: String = "",
    onPhotosSelected: () -> Unit,
    photoCount: Int,
    onGenerate: (
        name: String,
        brief: String,
        takeoff: Map<String, Double>,
        useVision: Boolean,
        skipQuestions: Boolean
    ) -> Unit,
    onBack: () -> Unit
) {
    var brief by rememberSaveable(initialBrief) { mutableStateOf(initialBrief) }
    var useVision by rememberSaveable { mutableStateOf(true) }

    val canGenerate = brief.isNotBlank() && isModelReady

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "NEW ESTIMATE",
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
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(16.dp)
                ) {
                    Button(
                        onClick = {
                            onGenerate(
                                "", brief.trim(), emptyMap(), useVision,
                                false
                            )
                        },
                        enabled = canGenerate,
                        modifier = Modifier.fillMaxWidth(),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp)
                    ) {
                        Text(
                            text = "BUILD SCOPE OF WORK",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            StepBrief(
                brief = brief,
                onBriefChange = { brief = it },
                photoCount = photoCount,
                onPhotosSelected = onPhotosSelected,
                useVision = useVision,
                onUseVisionChange = { useVision = it },
                isModelReady = isModelReady,
                errorBanner = errorBanner
            )
        }
    }
}

@Composable
private fun StepBrief(
    brief: String,
    onBriefChange: (String) -> Unit,
    photoCount: Int,
    onPhotosSelected: () -> Unit,
    useVision: Boolean,
    onUseVisionChange: (Boolean) -> Unit,
    isModelReady: Boolean,
    errorBanner: String? = null
) {
    if (!isModelReady) {
        Card(colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        )) {
            Text(
                "No model is loaded. Open Model Manager and load a model before generating an estimate.",
                modifier = Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
        }
    } else if (!errorBanner.isNullOrBlank()) {
        Card(colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        )) {
            Text(
                errorBanner,
                modifier = Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
        }
    }

    OutlinedTextField(
        value = brief,
        onValueChange = onBriefChange,
        label = { Text("Describe the project") },
        placeholder = {
            Text(
                "What's the job, what's existing, what's the finish level, and anything the " +
                    "customer is supplying. Dimensions here help even if you fill in the next step."
            )
        },
        minLines = 6,
        modifier = Modifier.fillMaxWidth()
    )

    HorizontalDivider(Modifier.padding(vertical = 4.dp))

    Text("Photos", fontWeight = FontWeight.Bold)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = onPhotosSelected) {
            Text(if (photoCount == 0) "ADD PHOTOS" else "$photoCount PHOTO${if (photoCount == 1) "" else "S"}")
        }
    }

    if (photoCount > 0) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Checkbox(checked = useVision, onCheckedChange = onUseVisionChange)
            Text(
                "Send photos to the model for context",
                style = MaterialTheme.typography.bodySmall
            )
        }
        Text(
            "Requires a vision-capable model (Gemma 4 / Gemma 3n) with the vision backend " +
                "enabled in EngineConfig. Photos are always saved to the project either way.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    InfoCard(
        "How the estimate is built",
        "The model reads your description and photos, detects required trades, and asks " +
            "clarifying questions for any measurements needed. Quantities are computed using " +
            "standard formulas, and prices come from your receipt database."
    )
}

@Composable
fun InfoCard(title: String, body: String) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        )
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
