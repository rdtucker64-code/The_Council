package com.dmgallery.campfire.music

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dmgallery.campfire.ChatViewModel
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt


private fun defaultGenreForScene(scene: String): String = when (scene.lowercase()) {
    "combat", "boss", "chase" -> "rock"
    "tavern", "town" -> "folk"
    "calm", "cozy", "sad" -> "lofi"
    "stealth", "dungeon", "horror", "mystery" -> "ambient"
    "adventure", "victory" -> "classical"
    "romance" -> "classical"
    "whimsical" -> "funk"
    else -> "rock"
}

private fun defaultSceneForGenre(genre: String): String = when (genre.lowercase()) {
    "metal", "rock" -> "combat"
    "folk", "country", "pirate" -> "tavern"
    "lofi", "ambient" -> "calm"
    "dubstep", "edm" -> "boss"
    "rap", "hiphop", "funk", "jazz", "soul" -> "town"
    "classical", "orchestral" -> "adventure"
    "middle_eastern" -> "dungeon"
    else -> "combat"
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MusicStudioScreen(
    vm: ChatViewModel? = null,
    onNavigateHome: () -> Unit
) {
    val context = LocalContext.current
    val synth = remember { ChiptuneSynth(context.applicationContext) }
    val scope = rememberCoroutineScope()

    var userPrompt by remember { mutableStateOf("") }
    var isComposing by remember { mutableStateOf(false) }
    var usePresetBpm by remember { mutableStateOf(false) }
    var presetBpmValue by remember { mutableFloatStateOf(120f) }
    var presetsExpanded by remember { mutableStateOf(false) }

    val songsList = remember { mutableStateListOf<SavedSongItem>() }

    LaunchedEffect(Unit) {
        val saved = MusicStore.getAll(context)
        songsList.clear()
        songsList.addAll(saved)
    }

    var currentlyPlayingSongId by remember { mutableStateOf<String?>(null) }
    val selectedScenes = remember { mutableStateListOf<String>() }
    val selectedGenres = remember { mutableStateListOf<String>() }
    var isLooping by remember { mutableStateOf(true) }
    var statusText by remember { mutableStateOf("Ready to play 16-bit music loops") }

    DisposableEffect(Unit) {
        onDispose {
            synth.stop()
        }
    }

    fun playSong(song: SavedSongItem) {
        try {
            synth.stop()
            val track = MusicNotationParser.parseMml(song.title, song.mmlCode, isLooping = isLooping)
            if (track.channels.isEmpty() || track.totalDurationMs == 0L) {
                statusText = "Invalid MML code in '${song.title}'."
                currentlyPlayingSongId = null
                return
            }
            val durSec = String.format(Locale.US, "%.1fs", track.totalDurationMs / 1000.0)
            val modeLabel = if (isLooping) "looping" else "single play"
            statusText = "Synthesizing '${song.title}' (${track.bpm} BPM, $durSec)..."
            currentlyPlayingSongId = song.id
            synth.playTrack(
                track = track,
                onStarted = {
                    if (currentlyPlayingSongId == song.id) {
                        statusText = "Playing '${song.title}' ($modeLabel, ${track.bpm} BPM, $durSec)..."
                    }
                },
                onComplete = {
                    currentlyPlayingSongId = null
                    statusText = "Playback complete."
                },
                onError = { err ->
                    currentlyPlayingSongId = null
                    statusText = "Audio error: $err"
                }
            )
        } catch (e: Exception) {
            statusText = "Error playing music: ${e.message}"
            currentlyPlayingSongId = null
        }
    }

    fun stopPlayback() {
        synth.stop()
        currentlyPlayingSongId = null
        statusText = "Stopped."
    }

    fun deleteSong(song: SavedSongItem) {
        if (currentlyPlayingSongId == song.id) {
            stopPlayback()
        }
        songsList.remove(song)
        MusicStore.remove(context, song.id)
    }

    fun toggleScene(scene: String) {
        if (selectedScenes.contains(scene)) {
            selectedScenes.remove(scene)
        } else {
            if (selectedScenes.size >= 2) selectedScenes.removeAt(0)
            selectedScenes.add(scene)
            if (selectedGenres.isEmpty()) {
                selectedGenres.add(defaultGenreForScene(scene))
            }
        }
    }

    fun toggleGenre(genre: String) {
        if (selectedGenres.contains(genre)) {
            selectedGenres.remove(genre)
        } else {
            if (selectedGenres.size >= 2) selectedGenres.removeAt(0)
            selectedGenres.add(genre)
            if (selectedScenes.isEmpty()) {
                selectedScenes.add(defaultSceneForGenre(genre))
            }
        }
    }

    fun generatePresetLoop() {
        if (selectedScenes.isEmpty() && selectedGenres.isEmpty()) return
        val effScenes = if (selectedScenes.isNotEmpty()) selectedScenes.toList() else listOf(defaultSceneForGenre(selectedGenres.first()))
        val effGenres = if (selectedGenres.isNotEmpty()) selectedGenres.toList() else listOf(defaultGenreForScene(selectedScenes.first()))
        val targetBpm = if (usePresetBpm) presetBpmValue.roundToInt() else null
        val mml = MusicComposer.getPresetMml(scenes = effScenes, genres = effGenres, targetBpm = targetBpm)
        val title = effScenes.joinToString(" ") { presetLabel(it) } + " " + effGenres.joinToString(" ") { presetLabel(it) } + " Preset"
        val existing = songsList.firstOrNull { it.source == "Preset" && it.title.equals(title, ignoreCase = true) }
        val songToPlay = if (existing != null) {
            val fresh = existing.copy(mmlCode = mml)
            val idx = songsList.indexOf(existing)
            if (idx != -1) songsList[idx] = fresh
            MusicStore.update(context, fresh)
            fresh
        } else {
            val newPresetSong = SavedSongItem(title = title, mmlCode = mml, source = "Preset")
            songsList.add(newPresetSong)
            MusicStore.add(context, newPresetSong)
            newPresetSong
        }
        playSong(songToPlay)
    }

    fun composeWithAi() {
        val prompt = userPrompt.trim()
        if (prompt.isBlank() || isComposing) return
        if (vm == null) {
            statusText = "AI Engine is unavailable."
            return
        }

        isComposing = true
        statusText = "AI is composing 16-bit music for: '$prompt'..."
        stopPlayback()

        scope.launch {
            try {
                val result = vm.composeMusicFromPrompt(prompt)
                if (result.mml.isNotBlank()) {
                    val newSong = SavedSongItem(
                        title = result.title,
                        mmlCode = result.mml,
                        source = "AI Generated"
                    )
                    // Persistent addition to bottom of list and disk storage
                    songsList.add(newSong)
                    MusicStore.add(context, newSong)
                    statusText = "Generated '${result.title}'! Saved to list."
                    playSong(newSong)
                    userPrompt = ""
                } else {
                    statusText = "AI returned empty composition. Try another prompt."
                }
            } catch (e: Exception) {
                statusText = "AI composition failed: ${e.message}"
            } finally {
                isComposing = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("16-Bit Music Studio", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = {
                        synth.stop()
                        onNavigateHome()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(0.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "16-Bit Synthesizer Engine",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Composes 30s–60s 16-bit PCM audio loops using Square, Sawtooth, and Triangle wave synthesis.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // AI Prompt Input Section
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(0.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Compose New Song with AI", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = userPrompt,
                        onValueChange = { userPrompt = it },
                        label = { Text("Music Style / Prompt") },
                        placeholder = { Text("e.g. Spooky 16-bit gothic boss fight with heavy bass") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3,
                        enabled = !isComposing,
                        shape = RoundedCornerShape(0.dp)
                    )

                    Button(
                        onClick = { composeWithAi() },
                        enabled = !isComposing && userPrompt.isNotBlank() && (vm?.ready == true),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(0.dp)
                    ) {
                        if (isComposing) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("COMPOSING...")
                        } else {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("COMPOSE WITH AI")
                        }
                    }
                }
            }

            // Presets Selector (collapsible tab)
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(0.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            ) {
                Column(
                    modifier = Modifier.padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { presetsExpanded = !presetsExpanded },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Preset Styles", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            if (selectedScenes.isNotEmpty() || selectedGenres.isNotEmpty()) {
                                Spacer(Modifier.width(8.dp))
                                val selSummary = listOfNotNull(
                                    if (selectedScenes.isNotEmpty()) "${selectedScenes.size} scene(s)" else null,
                                    if (selectedGenres.isNotEmpty()) "${selectedGenres.size} genre(s)" else null
                                ).joinToString(", ")
                                Text(
                                    "($selSummary)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        IconButton(onClick = { presetsExpanded = !presetsExpanded }) {
                            Icon(
                                imageVector = if (presetsExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = if (presetsExpanded) "Hide Presets" else "Show Presets"
                            )
                        }
                    }

                    AnimatedVisibility(visible = presetsExpanded) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Preset Custom BPM Toggle and Slider
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(0.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = if (usePresetBpm) "Preset Tempo: ${presetBpmValue.roundToInt()} BPM" else "Preset Tempo: Style Default",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = if (usePresetBpm) "Custom" else "Auto",
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.padding(end = 4.dp)
                                            )
                                            Switch(
                                                checked = usePresetBpm,
                                                onCheckedChange = { usePresetBpm = it }
                                            )
                                        }
                                    }
                                    if (usePresetBpm) {
                                        Slider(
                                            value = presetBpmValue,
                                            onValueChange = { presetBpmValue = it },
                                            valueRange = 50f..220f,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }

                            Text("Scenes (Select 1 or 2)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MusicComposer.sceneNames().forEach { key ->
                                    PresetButton(presetLabel(key), selectedScenes.contains(key)) { toggleScene(key) }
                                }
                            }
                            Text("Genres (Select 1 or 2)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MusicComposer.genreNames().forEach { key ->
                                    PresetButton(presetLabel(key), selectedGenres.contains(key)) { toggleGenre(key) }
                                }
                            }

                            val canGenPreset = selectedScenes.isNotEmpty() || selectedGenres.isNotEmpty()
                            val scTitle = if (selectedScenes.isNotEmpty()) selectedScenes.joinToString("+") { presetLabel(it) } else "Auto"
                            val gnTitle = if (selectedGenres.isNotEmpty()) selectedGenres.joinToString("+") { presetLabel(it) } else "Auto"
                            Button(
                                onClick = { generatePresetLoop() },
                                enabled = canGenPreset,
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                shape = RoundedCornerShape(0.dp)
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (canGenPreset) "GENERATE LOOP ($scTitle + $gnTitle)" else "SELECT A SCENE OR GENRE",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // Status Bar & Global Loop Toggle
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(0.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(if (currentlyPlayingSongId != null) Color(0xFF4CAF50) else MaterialTheme.colorScheme.outline)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (currentlyPlayingSongId != null) "Playing" else "Stopped",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Loop Music", style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = isLooping,
                                onCheckedChange = {
                                    isLooping = it
                                    val activeSong = songsList.firstOrNull { s -> s.id == currentlyPlayingSongId }
                                    if (activeSong != null) {
                                        playSong(activeSong)
                                    }
                                }
                            )
                        }
                    }

                    Text(
                        statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Songs List Section Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Playable Songs (${songsList.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (currentlyPlayingSongId != null) {
                    OutlinedButton(
                        onClick = { stopPlayback() },
                        shape = RoundedCornerShape(0.dp)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("STOP ALL")
                    }
                }
            }

            // List of Playable Songs
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                songsList.forEach { song ->
                    SongCardItem(
                        song = song,
                        isPlaying = (currentlyPlayingSongId == song.id),
                        onPlay = { playSong(song) },
                        onStop = { stopPlayback() },
                        onDelete = { deleteSong(song) },
                        onMmlChanged = { updatedMml ->
                            val idx = songsList.indexOfFirst { it.id == song.id }
                            if (idx != -1) {
                                val updatedSong = songsList[idx].copy(mmlCode = updatedMml)
                                songsList[idx] = updatedSong
                                MusicStore.update(context, updatedSong)
                                if (currentlyPlayingSongId == song.id) {
                                    playSong(updatedSong)
                                }
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun SongCardItem(
    song: SavedSongItem,
    isPlaying: Boolean,
    onPlay: () -> Unit,
    onStop: () -> Unit,
    onDelete: () -> Unit,
    onMmlChanged: (String) -> Unit
) {
    var expandedMml by remember { mutableStateOf(false) }

    val track = remember(song.mmlCode) {
        runCatching { MusicNotationParser.parseMml(song.title, song.mmlCode) }.getOrNull()
    }
    val durSec = remember(track) {
        val totalMs = track?.totalDurationMs ?: 0L
        String.format(Locale.US, "%.1fs", totalMs / 1000.0)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(0.dp),
        border = BorderStroke(
            1.dp,
            if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
        ),
        colors = CardDefaults.cardColors(
            containerColor = if (isPlaying) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        song.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "${song.source} • $durSec @ ${track?.bpm ?: 120} BPM",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Play / Stop Button Next to Each Song
                    IconButton(onClick = { if (isPlaying) onStop() else onPlay() }) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Stop" else "Play",
                            tint = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    }

                    // Delete Button Next to Each Song
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete Song",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }

                    // Collapsible MML Notation Dropdown Arrow
                    IconButton(onClick = { expandedMml = !expandedMml }) {
                        Icon(
                            imageVector = if (expandedMml) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = if (expandedMml) "Hide MML Notation" else "View MML Notation"
                        )
                    }
                }
            }

            // Collapsible MML Notation View & Edit Dropdown
            AnimatedVisibility(visible = expandedMml) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        "MML Notation Code:",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    OutlinedTextField(
                        value = song.mmlCode,
                        onValueChange = onMmlChanged,
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 6,
                        shape = RoundedCornerShape(0.dp)
                    )
                }
            }
        }
    }
}

private fun presetLabel(key: String): String = when (key) {
    "rap" -> "Rap"
    "edm" -> "EDM"
    "lofi" -> "Lo-Fi"
    "middle_eastern" -> "Middle Eastern"
    "hiphop" -> "Rap"
    "dnb" -> "DnB"
    else -> key.replaceFirstChar { it.uppercase() }
}


@Composable
private fun PresetButton(label: String, selected: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(0.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        colors = if (selected) ButtonDefaults.buttonColors() else ButtonDefaults.outlinedButtonColors()
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}
