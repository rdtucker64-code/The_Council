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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
 * Kokoro-82M TTS settings, saved blends library, and voice audition screen.
 * Piper remains an always-available fallback.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun KokoroSpikeScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val store = remember(context) { KokoroModelStore(context) }
    val blendStore = remember(context) { KokoroBlendStore(context) }
    val engine = remember(context) { KokoroOnnxEngine(context) }

    val repo = remember(context) { blendStore.loadRepository() }
    var libraryState by remember { mutableStateOf(repo.state) }
    var preferredBackend by remember { mutableStateOf(blendStore.getPreferredBackend()) }
    var modelStatus by remember { mutableStateOf(store.inspectStatus()) }

    val initialBlend = remember { libraryState.assignedBlend() }
    var editorVoiceA by remember { mutableStateOf(initialBlend.primaryVoiceA) }
    var editorVoiceB by remember { mutableStateOf(initialBlend.primaryVoiceB) }
    var editorBlendPercent by remember { mutableFloatStateOf(initialBlend.blendPercentForUi) }
    var editorSpeed by remember { mutableFloatStateOf(initialBlend.speed) }
    var editorPauseScale by remember { mutableFloatStateOf(initialBlend.pauseScale) }
    var loadedBlendId by remember { mutableStateOf<String?>(initialBlend.id) }

    var downloadProgress by remember { mutableStateOf<KokoroModelStore.DownloadProgress?>(null) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }
    var speakJob by remember { mutableStateOf<Job?>(null) }

    var auditionText by remember { mutableStateOf(KokoroCatalog.PRESET_LINES.first().text) }
    var isSpeaking by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var lastTimings by remember { mutableStateOf<KokoroOnnxEngine.Timings?>(null) }

    var showDownloadPromptDialog by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var saveDialogName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<SavedKokoroBlend?>(null) }
    var renameText by remember { mutableStateOf("") }

    fun syncRepo() {
        libraryState = repo.state
        blendStore.saveRepository(repo)
    }

    fun currentEditorVoices(): List<KokoroVoiceWeight> {
        val alpha = KokoroMath.clampBlendPercent(editorBlendPercent) / 100f
        return if (alpha <= 0f) {
            listOf(KokoroVoiceWeight(editorVoiceA, 1f))
        } else if (alpha >= 1f) {
            listOf(KokoroVoiceWeight(editorVoiceB, 1f))
        } else {
            listOf(
                KokoroVoiceWeight(editorVoiceA, 1f - alpha),
                KokoroVoiceWeight(editorVoiceB, alpha)
            )
        }
    }

    fun currentEditorBlend(): SavedKokoroBlend {
        return SavedKokoroBlend(
            id = loadedBlendId ?: "adhoc",
            name = "Audition",
            voices = currentEditorVoices(),
            speed = editorSpeed,
            pauseScale = editorPauseScale
        ).normalized()
    }

    fun loadBlendIntoEditor(blend: SavedKokoroBlend) {
        loadedBlendId = blend.id
        editorVoiceA = blend.primaryVoiceA
        editorVoiceB = blend.primaryVoiceB
        editorBlendPercent = blend.blendPercentForUi
        editorSpeed = blend.speed
        editorPauseScale = blend.pauseScale
    }

    fun startDownload() {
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
    }

    DisposableEffect(Unit) {
        onDispose {
            downloadJob?.cancel()
            speakJob?.cancel()
            engine.release()
        }
    }

    if (showDownloadPromptDialog) {
        AlertDialog(
            onDismissRequest = { showDownloadPromptDialog = false },
            title = { Text("Download Kokoro Model?") },
            text = {
                Text(
                    "Kokoro model files (${KokoroCatalog.MODEL_DISPLAY_SIZE} + ${KokoroCatalog.VOICES_DISPLAY_SIZE}) " +
                        "are not downloaded yet. Download now to enable Kokoro, or keep using Piper?"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDownloadPromptDialog = false
                        startDownload()
                    }
                ) { Text("Download") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDownloadPromptDialog = false
                        preferredBackend = KokoroTtsBackend.PIPER
                        blendStore.setPreferredBackend(KokoroTtsBackend.PIPER)
                        statusMessage = "Keeping Piper as assistant TTS."
                    }
                ) { Text("Keep Piper") }
            }
        )
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Save Voice Blend") },
            text = {
                OutlinedTextField(
                    value = saveDialogName,
                    onValueChange = { saveDialogName = it },
                    label = { Text("Blend name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val created = repo.create(
                            name = saveDialogName.ifBlank { "Custom Blend" },
                            voices = currentEditorVoices(),
                            speed = editorSpeed,
                            pauseScale = editorPauseScale
                        )
                        syncRepo()
                        loadedBlendId = created.id
                        showSaveDialog = false
                        statusMessage = "Saved blend '${created.name}'."
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("Cancel") }
            }
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename Blend") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("New name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        repo.rename(target.id, renameText)
                        syncRepo()
                        renameTarget = null
                    }
                ) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Voice & Kokoro TTS",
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
            // 1. Assistant TTS Backend toggle
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, CardBorderSubtle)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Assistant TTS Engine",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    val decision = KokoroFallbackPolicy.decide(preferredBackend, modelStatus)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = preferredBackend == KokoroTtsBackend.KOKORO,
                            onClick = {
                                if (modelStatus is KokoroModelStore.Status.Ready) {
                                    preferredBackend = KokoroTtsBackend.KOKORO
                                    blendStore.setPreferredBackend(KokoroTtsBackend.KOKORO)
                                    statusMessage = "Kokoro enabled for assistant replies."
                                } else {
                                    showDownloadPromptDialog = true
                                }
                            },
                            label = { Text("Kokoro (24 kHz)") }
                        )
                        FilterChip(
                            selected = preferredBackend == KokoroTtsBackend.PIPER,
                            onClick = {
                                preferredBackend = KokoroTtsBackend.PIPER
                                blendStore.setPreferredBackend(KokoroTtsBackend.PIPER)
                                statusMessage = "Piper enabled for assistant replies."
                            },
                            label = { Text("Piper (fallback)") }
                        )
                    }
                    val assigned = libraryState.assignedBlend()
                    Text(
                        text = decision.statusMessage
                            ?: if (preferredBackend == KokoroTtsBackend.KOKORO) {
                                "Active assistant voice: ${assigned.name} (${assigned.summaryLabel()})"
                            } else {
                                "Piper is active for chat and overlay replies."
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (decision.statusMessage != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            // 2. Saved Blends library
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, CardBorderSubtle)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Saved Blends",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    libraryState.blends.forEach { blend ->
                        val isAssigned = blend.id == libraryState.assignedAssistantBlendId
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = if (loadedBlendId == blend.id) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                            } else {
                                MaterialTheme.colorScheme.background
                            },
                            border = BorderStroke(
                                1.dp,
                                if (isAssigned) MaterialTheme.colorScheme.primary else CardBorderSubtle
                            )
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (isAssigned) "${blend.name} · Assistant" else blend.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "${blend.summaryLabel()} · ${"%.2f".format(blend.speed)}× · Pause ${"%.2f".format(blend.pauseScale)}×",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Row {
                                        if (!isAssigned) {
                                            IconButton(
                                                onClick = {
                                                    repo.setAssignedAssistantBlend(blend.id)
                                                    syncRepo()
                                                    statusMessage = "Assigned '${blend.name}' as assistant voice."
                                                }
                                            ) {
                                                Icon(Icons.Default.Check, contentDescription = "Set as assistant")
                                            }
                                        }
                                        IconButton(
                                            onClick = {
                                                renameTarget = blend
                                                renameText = blend.name
                                            }
                                        ) {
                                            Icon(Icons.Default.Edit, contentDescription = "Rename")
                                        }
                                        IconButton(
                                            onClick = {
                                                val dup = repo.duplicate(blend.id)
                                                syncRepo()
                                                dup?.let { loadBlendIntoEditor(it) }
                                            }
                                        ) {
                                            Icon(Icons.Default.ContentCopy, contentDescription = "Duplicate")
                                        }
                                        IconButton(
                                            onClick = {
                                                repo.delete(blend.id)
                                                syncRepo()
                                                if (loadedBlendId == blend.id) {
                                                    loadBlendIntoEditor(repo.getAssignedAssistantBlend())
                                                }
                                            }
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete")
                                        }
                                    }
                                }
                                TextButton(onClick = { loadBlendIntoEditor(blend) }) {
                                    Text("Load into editor")
                                }
                            }
                        }
                    }
                }
            }

            // 3. Voice Blend Editor
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, CardBorderSubtle)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Voice Recipe Editor",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    VoiceDropdown(
                        label = "Voice A (0%)",
                        selectedId = editorVoiceA,
                        onSelected = { editorVoiceA = it }
                    )

                    VoiceDropdown(
                        label = "Voice B (100%)",
                        selectedId = editorVoiceB,
                        onSelected = { editorVoiceB = it }
                    )

                    Column {
                        val bPct = editorBlendPercent.roundToInt()
                        val aPct = 100 - bPct
                        Text(
                            text = "Blend: $aPct% $editorVoiceA / $bPct% $editorVoiceB (L2-renormalized)",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Slider(
                            value = editorBlendPercent,
                            onValueChange = { editorBlendPercent = it },
                            valueRange = 0f..100f
                        )
                    }

                    Column {
                        Text(
                            text = "Speed: ${"%.2f".format(editorSpeed)}× (native Kokoro speed)",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Slider(
                            value = editorSpeed,
                            onValueChange = { editorSpeed = it },
                            valueRange = KokoroCatalog.MIN_SPEED..KokoroCatalog.MAX_SPEED
                        )
                    }

                    Column {
                        Text(
                            text = "Punctuation pause ceiling: ${"%.2f".format(editorPauseScale)}× " +
                                "(period ${(350 * editorPauseScale).roundToInt()} ms, " +
                                "colon ${(250 * editorPauseScale).roundToInt()} ms, " +
                                "comma ${(150 * editorPauseScale).roundToInt()} ms)",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Slider(
                            value = editorPauseScale,
                            onValueChange = { editorPauseScale = it },
                            valueRange = KokoroSilenceTrimmer.MIN_PAUSE_SCALE..KokoroSilenceTrimmer.MAX_PAUSE_SCALE
                        )
                    }

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                saveDialogName = ""
                                showSaveDialog = true
                            }
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Save as blend")
                        }
                        OutlinedButton(
                            onClick = {
                                val targetId = loadedBlendId
                                if (targetId != null && libraryState.blends.any { it.id == targetId }) {
                                    val existing = libraryState.blends.first { it.id == targetId }
                                    repo.update(
                                        existing.copy(
                                            voices = currentEditorVoices(),
                                            speed = editorSpeed,
                                            pauseScale = editorPauseScale
                                        )
                                    )
                                    repo.setAssignedAssistantBlend(targetId)
                                    syncRepo()
                                    statusMessage = "Updated '${existing.name}' and set as assistant voice."
                                } else {
                                    saveDialogName = "Assistant Custom"
                                    showSaveDialog = true
                                }
                            }
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Set as assistant voice")
                        }
                    }
                }
            }

            // 4. Audition text & Speak/Stop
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
                                    val sanitized = com.dmgallery.campfire.CampfireVoiceEngine.sanitizeForSpeech(auditionText)
                                    engine.speakBlend(
                                        text = sanitized.ifBlank { auditionText },
                                        blend = currentEditorBlend(),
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

            // 5. Timings card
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
                        Text(
                            text = "First-audio latency: ${t.firstAudioLatencyMs} ms",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text("Model load: ${t.modelLoadMs} ms $loadTag", style = MaterialTheme.typography.bodySmall)
                        Text("G2P time: ${t.g2pMs} ms", style = MaterialTheme.typography.bodySmall)
                        Text("Synthesis time: ${t.synthesisMs} ms", style = MaterialTheme.typography.bodySmall)
                        Text("Audio duration: ${t.audioDurationMs} ms (${"%.2f".format(t.audioDurationMs / 1000f)} s)", style = MaterialTheme.typography.bodySmall)
                        Text("Real-time factor (RTF): ${"%.2f".format(t.rtf)}×  (< 1.0× = faster than real-time)", style = MaterialTheme.typography.bodySmall)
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

            // 6. Model Management card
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
                                onClick = { startDownload() },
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

            Text(
                text = "Runtime: ONNX Runtime 1.18.0 direct (style tensor input, streaming AudioTrack).\n" +
                    "G2P: Existing PiperG2P + CMUdict (assets/cmudict.dict, ~3.6 MB).\n" +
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
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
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
