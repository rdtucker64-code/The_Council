package com.dmgallery.campfire.kokoro

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dmgallery.campfire.ui.theme.CardBorderSubtle
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Self-contained Kokoro-82M ONNX spike screen.
 * Does NOT replace Piper or integrate with assistant/overlay/NPC flows.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun KokoroSpikeScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val store = remember(context) { KokoroModelStore(context) }
    val recipeStore = remember(context) { KokoroRecipeStore(context) }
    val engine = remember(context) { KokoroOnnxEngine(context) }

    var modelStatus by remember { mutableStateOf(store.inspectStatus()) }
    var downloadProgress by remember { mutableStateOf<KokoroModelStore.DownloadProgress?>(null) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }
    var speakJob by remember { mutableStateOf<Job?>(null) }

    var recipe by remember { mutableStateOf(recipeStore.load()) }
    var auditionText by remember { mutableStateOf(KokoroCatalog.PRESET_LINES.first().text) }
    var isSpeaking by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var lastTimings by remember { mutableStateOf<KokoroOnnxEngine.Timings?>(null) }

    fun updateRecipe(next: KokoroRecipe) {
        val normalized = next.normalized()
        recipe = normalized
        recipeStore.save(normalized)
    }

    DisposableEffect(Unit) {
        onDispose {
            downloadJob?.cancel()
            speakJob?.cancel()
            engine.release()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Kokoro TTS Spike",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Model download / status card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, CardBorderSubtle)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Model Files (app-private storage)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    when (val st = modelStatus) {
                        is KokoroModelStore.Status.NotDownloaded -> {
                            Text(
                                text = "Not downloaded · Model ${KokoroCatalog.MODEL_DISPLAY_SIZE} + Voices ${KokoroCatalog.VOICES_DISPLAY_SIZE} + config.json",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        is KokoroModelStore.Status.PartialOrCorrupt -> {
                            Text(
                                text = "Incomplete/corrupt (${KokoroModelStore.formatBytes(st.bytesOnDisk)}): ${st.reason}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        is KokoroModelStore.Status.Ready -> {
                            Text(
                                text = "Ready · ${KokoroModelStore.formatBytes(st.totalBytes)} on disk " +
                                    "(model ${KokoroModelStore.formatBytes(st.modelBytes)}, " +
                                    "voices ${KokoroModelStore.formatBytes(st.voicesBytes)}, " +
                                    "config ${KokoroModelStore.formatBytes(st.configBytes)})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    downloadProgress?.let { prog ->
                        LinearProgressIndicator(
                            progress = { prog.overallFraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                        val totalLabel = if (prog.fileTotalBytes > 0L) {
                            KokoroModelStore.formatBytes(prog.fileTotalBytes)
                        } else "?"
                        Text(
                            text = "Step ${prog.stepIndex + 1}/${prog.totalSteps}: ${prog.fileName} " +
                                "(${KokoroModelStore.formatBytes(prog.fileDownloadedBytes)} / $totalLabel)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (downloadJob?.isActive == true) {
                            OutlinedButton(
                                onClick = {
                                    downloadJob?.cancel()
                                    downloadJob = null
                                    downloadProgress = null
                                    modelStatus = store.inspectStatus()
                                    statusMessage = "Download cancelled."
                                }
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Cancel")
                            }
                        } else {
                            Button(
                                onClick = {
                                    statusMessage = null
                                    downloadJob = scope.launch {
                                        val res = store.downloadAll { p ->
                                            downloadProgress = p
                                        }
                                        downloadProgress = null
                                        downloadJob = null
                                        modelStatus = store.inspectStatus()
                                        res.onSuccess {
                                            statusMessage = "Downloaded and verified."
                                        }.onFailure { err ->
                                            statusMessage = "Download failed: ${err.message}"
                                        }
                                    }
                                },
                                enabled = !isSpeaking
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(if (modelStatus is KokoroModelStore.Status.Ready) "Re-download" else "Download")
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                speakJob?.cancel()
                                engine.unload()
                                store.deleteAll()
                                modelStatus = store.inspectStatus()
                                lastTimings = null
                                statusMessage = "Deleted Kokoro model files."
                            },
                            enabled = downloadJob?.isActive != true && modelStatus !is KokoroModelStore.Status.NotDownloaded
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Delete")
                        }
                    }
                }
            }

            // 2. Voice A / Voice B / Blend / Speed card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, CardBorderSubtle)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Voice Recipe (persists across restart)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    VoiceDropdown(
                        label = "Voice A (0%)",
                        selectedId = recipe.voiceA,
                        onSelected = { updateRecipe(recipe.copy(voiceA = it)) }
                    )

                    VoiceDropdown(
                        label = "Voice B (100%)",
                        selectedId = recipe.voiceB,
                        onSelected = { updateRecipe(recipe.copy(voiceB = it)) }
                    )

                    Column {
                        val bPct = recipe.blendPercent.roundToInt()
                        val aPct = 100 - bPct
                        Text(
                            text = "Blend: $aPct% ${recipe.voiceA} / $bPct% ${recipe.voiceB} (L2-renormalized)",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Slider(
                            value = recipe.blendPercent,
                            onValueChange = { updateRecipe(recipe.copy(blendPercent = it)) },
                            valueRange = 0f..100f
                        )
                    }

                    Column {
                        Text(
                            text = "Speed: ${"%.2f".format(recipe.speed)}× (native Kokoro speed)",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Slider(
                            value = recipe.speed,
                            onValueChange = { updateRecipe(recipe.copy(speed = it)) },
                            valueRange = KokoroCatalog.MIN_SPEED..KokoroCatalog.MAX_SPEED
                        )
                    }
                }
            }

            // 3. Audition text & controls
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, CardBorderSubtle)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Audition Text",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KokoroCatalog.PRESET_LINES.forEach { preset ->
                            FilterChip(
                                selected = auditionText == preset.text,
                                onClick = { auditionText = preset.text },
                                label = { Text(preset.label) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = auditionText,
                        onValueChange = { auditionText = it },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 6,
                        label = { Text("Text to speak") }
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = {
                                statusMessage = null
                                speakJob?.cancel()
                                speakJob = scope.launch {
                                    engine.speak(
                                        text = auditionText,
                                        recipe = recipe,
                                        modelFile = store.modelFile,
                                        voicesFile = store.voicesFile,
                                        configFile = store.configFile,
                                        onStart = { isSpeaking = true },
                                        onTimings = { lastTimings = it },
                                        onDone = { isSpeaking = false },
                                        onError = { err ->
                                            isSpeaking = false
                                            statusMessage = err
                                        }
                                    )
                                }
                            },
                            enabled = modelStatus is KokoroModelStore.Status.Ready && !isSpeaking && auditionText.isNotBlank()
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Speak")
                        }

                        OutlinedButton(
                            onClick = {
                                speakJob?.cancel()
                                engine.stop()
                                isSpeaking = false
                            },
                            enabled = isSpeaking
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Stop")
                        }
                    }

                    statusMessage?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 4. Timings card
            lastTimings?.let { t ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, CardBorderSubtle)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Measured Timings",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        val loadTag = if (t.modelWasCached) "(cached)" else "(first load)"
                        Text("Model load: ${t.modelLoadMs} ms $loadTag", style = MaterialTheme.typography.bodySmall)
                        Text("G2P time: ${t.g2pMs} ms", style = MaterialTheme.typography.bodySmall)
                        Text("Synthesis time: ${t.synthesisMs} ms", style = MaterialTheme.typography.bodySmall)
                        Text("Audio duration: ${t.audioDurationMs} ms (${"%.2f".format(t.audioDurationMs / 1000f)} s)", style = MaterialTheme.typography.bodySmall)
                        Text("Real-time factor (RTF): ${"%.2f".format(t.rtf)}×  (< 1.0× = faster than real-time)", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        Text("Chunks: ${t.chunkCount} · Model inputs: ${t.activeInputsSummary}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (t.ipaPreview.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text("IPA preview:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = t.ipaPreview,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // 5. Provenance note
            Text(
                text = "Spike only · Piper remains the assistant TTS.\n" +
                    "Runtime: ONNX Runtime 1.18.0 direct (style tensor input).\n" +
                    "G2P: Existing PiperG2P + CMUdict (assets/cmudict.dict, ~3.6 MB). " +
                    "General American pronunciations; no espeak-ng/misaki added.\n" +
                    KokoroCatalog.LICENSE_SUMMARY,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VoiceDropdown(
    label: String,
    selectedId: String,
    onSelected: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedVoice = remember(selectedId) {
        KokoroCatalog.ENGLISH_VOICES.firstOrNull { it.id == selectedId }
            ?: KokoroCatalog.ENGLISH_VOICES.first()
    }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded }
    ) {
        OutlinedTextField(
            value = selectedVoice.label,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            KokoroCatalog.ENGLISH_VOICES.forEach { voice ->
                DropdownMenuItem(
                    text = { Text(voice.label) },
                    onClick = {
                        onSelected(voice.id)
                        expanded = false
                    }
                )
            }
        }
    }
}
