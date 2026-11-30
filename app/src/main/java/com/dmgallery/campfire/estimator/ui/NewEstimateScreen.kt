package com.dmgallery.campfire.estimator.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dmgallery.campfire.estimator.Phases
import com.dmgallery.campfire.estimator.TakeoffKeys
import com.dmgallery.campfire.estimator.pdf.ContractorProfile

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
    val context = LocalContext.current
    val initialProfileRate = remember {
        val r = ContractorProfile.load(context).defaultHourlyRate
        if (r > 0.0) (if (r % 1.0 == 0.0) r.toInt().toString() else r.toString()) else ""
    }
    var brief by rememberSaveable { mutableStateOf("") }
    var useVision by rememberSaveable { mutableStateOf(true) }
    var sqftInput by rememberSaveable { mutableStateOf("") }
    var lengthFtInput by rememberSaveable { mutableStateOf("") }
    var widthFtInput by rememberSaveable { mutableStateOf("") }
    var daysInput by rememberSaveable { mutableStateOf("") }
    var rateInput by rememberSaveable { mutableStateOf(initialProfileRate) }

    val canGenerate = brief.isNotBlank() && isModelReady

    fun buildInitialTakeoff(): Map<String, Double> {
        val map = mutableMapOf<String, Double>()
        val sqft = sqftInput.trim().toDoubleOrNull()?.takeIf { it > 0.0 }
        val len = lengthFtInput.trim().toDoubleOrNull()?.takeIf { it > 0.0 }
        val wid = widthFtInput.trim().toDoubleOrNull()?.takeIf { it > 0.0 }
        val days = daysInput.trim().toDoubleOrNull()?.takeIf { it > 0.0 }
        val rate = rateInput.trim().toDoubleOrNull()?.takeIf { it > 0.0 }

        if (len != null) map[TakeoffKeys.ROOM_LENGTH_FT] = len
        if (wid != null) map[TakeoffKeys.ROOM_WIDTH_FT] = wid
        if (sqft != null) {
            map[TakeoffKeys.PROJECT_SQFT] = sqft
        } else if (len != null && wid != null) {
            map[TakeoffKeys.PROJECT_SQFT] = len * wid
        }
        if (days != null) map[TakeoffKeys.DURATION_DAYS] = days
        if (rate != null) map[TakeoffKeys.LABOR_RATE] = rate
        return map
    }

    Scaffold(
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
                                "", brief.trim(), buildInitialTakeoff(), useVision,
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
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            StepBrief(
                brief = brief,
                onBriefChange = { brief = it },
                sqftInput = sqftInput,
                onSqftChange = { sqftInput = it },
                lengthFtInput = lengthFtInput,
                onLengthFtChange = { lengthFtInput = it },
                widthFtInput = widthFtInput,
                onWidthFtChange = { widthFtInput = it },
                daysInput = daysInput,
                onDaysChange = { daysInput = it },
                rateInput = rateInput,
                onRateChange = { rateInput = it },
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
    sqftInput: String,
    onSqftChange: (String) -> Unit,
    lengthFtInput: String,
    onLengthFtChange: (String) -> Unit,
    widthFtInput: String,
    onWidthFtChange: (String) -> Unit,
    daysInput: String,
    onDaysChange: (String) -> Unit,
    rateInput: String,
    onRateChange: (String) -> Unit,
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

    Text("Measurements & Timeline (optional)", fontWeight = FontWeight.Bold)
    Text(
        "Fill in any known numbers up front — leave blank to be asked during clarification.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = sqftInput,
            onValueChange = onSqftChange,
            label = { Text("Area (sq ft)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = daysInput,
            onValueChange = onDaysChange,
            label = { Text("Days") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = rateInput,
            onValueChange = onRateChange,
            label = { Text("Rate ($/hr)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1f)
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = lengthFtInput,
            onValueChange = onLengthFtChange,
            label = { Text("Length (ft)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = widthFtInput,
            onValueChange = onWidthFtChange,
            label = { Text("Width (ft)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1f)
        )
    }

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
