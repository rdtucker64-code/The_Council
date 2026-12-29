package com.dmgallery.campfire.ui.shell

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Architecture
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dmgallery.campfire.AppScreen
import com.dmgallery.campfire.ChatViewModel
import com.dmgallery.campfire.CouncilRenameDialog
import com.dmgallery.campfire.assistant.AssistantMicPermission
import com.dmgallery.campfire.assistant.AssistantVoiceLoopController
import com.dmgallery.campfire.assistant.LiveAmplitudeMeter
import com.dmgallery.campfire.assistant.VoiceLoopState
import com.dmgallery.campfire.assistant.voiceErrorTitle
import com.dmgallery.campfire.estimator.ProjectEntity
import com.dmgallery.campfire.nudge.ui.BriefHomeCard
import com.dmgallery.campfire.ui.theme.CardBorderSubtle
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class HomeModuleCardSpec(
    val title: String,
    val subtitle: String,
    val verb: String,
    val icon: ImageVector,
    val accentVerb: Boolean = false,
    val targetScreen: AppScreen
)

object HomeGreetingFormatter {
    fun greetingForHour(hourOfDay: Int, ownerName: String): String {
        val base = when (hourOfDay) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            in 17..21 -> "Good evening"
            else -> "Late session"
        }
        val cleanName = ownerName.trim()
        return if (cleanName.isNotEmpty()) "$base, $cleanName" else base
    }
}

@Composable
fun CouncilHomeScreen(
    vm: ChatViewModel,
    estimatorProjects: List<ProjectEntity>,
    onSelectTab: (CouncilShellTab) -> Unit,
    onOpenDrawer: () -> Unit,
    onOpenSettings: () -> Unit,
    onNavigateToScreen: (AppScreen) -> Unit,
    onSendFromDock: (text: String, fromVoice: Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var dockInput by rememberSaveable { mutableStateOf("") }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showStatusDialog by remember { mutableStateOf(false) }
    var micDenied by remember { mutableStateOf(false) }

    val voiceLoop = remember { AssistantVoiceLoopController.create(context) }
    DisposableEffect(Unit) {
        onDispose { voiceLoop.release() }
    }
    val voiceState by voiceLoop.state.collectAsState()
    val voiceAmplitude by voiceLoop.amplitude.collectAsState()
    val isListening = voiceState is VoiceLoopState.Listening
    val isTranscribing = voiceState is VoiceLoopState.Transcribing

    val recordAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            micDenied = false
            voiceLoop.clearError()
            voiceLoop.startListening(
                onStopSpeaking = { vm.stopSpeaking() },
                onTranscript = { transcript ->
                    if (transcript.isNotBlank()) {
                        dockInput = ""
                        onSendFromDock(transcript, true)
                    }
                }
            )
        } else {
            micDenied = true
        }
    }

    fun onDockMicTap() {
        if (!vm.ready || vm.busy || isTranscribing) return
        if (isListening) {
            voiceLoop.stopAndTranscribe { transcript ->
                if (transcript.isNotBlank()) {
                    dockInput = ""
                    onSendFromDock(transcript, true)
                }
            }
            return
        }
        vm.stopSpeaking()
        if (AssistantMicPermission.hasRecordAudioPermission(context)) {
            micDenied = false
            voiceLoop.clearError()
            voiceLoop.startListening(
                onStopSpeaking = { vm.stopSpeaking() },
                onTranscript = { transcript ->
                    if (transcript.isNotBlank()) {
                        dockInput = ""
                        onSendFromDock(transcript, true)
                    }
                }
            )
        } else {
            recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val greeting = remember(vm.ownerName) {
        val hour = try { LocalTime.now().hour } catch (_: Throwable) { 12 }
        HomeGreetingFormatter.greetingForHour(hour, vm.ownerName)
    }

    val contextLine = remember(vm.ready, vm.activeLoadedModelName, vm.status) {
        val dayStr = try {
            LocalDate.now().format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH))
        } catch (_: Throwable) {
            "Today"
        }
        val modelNote = when {
            vm.ready -> "Local · ${vm.activeLoadedModelName.substringBeforeLast(".").ifBlank { "Model ready" }}"
            vm.status.startsWith("ERROR:") -> "Model error · tap status"
            else -> "Local · waking model"
        }
        "$dayStr · $modelNote"
    }

    val estimatorSubtitle = remember(estimatorProjects.size) {
        when (estimatorProjects.size) {
            0 -> "Quotes, takeoffs, and receipt logs"
            1 -> "1 job on file · quotes & receipts"
            else -> "${estimatorProjects.size} jobs on file · quotes & receipts"
        }
    }
    val dndSubtitle = remember(vm.campaigns) {
        val latest = vm.campaigns.firstOrNull()?.name
        when {
            vm.campaigns.isEmpty() -> "Tabletop campaigns and solo sessions"
            vm.campaigns.size == 1 && !latest.isNullOrBlank() -> "Continue $latest"
            else -> "${vm.campaigns.size} campaigns · latest: ${latest ?: "Adventure"}"
        }
    }

    val moduleCards = remember(estimatorSubtitle, dndSubtitle) {
        listOf(
            HomeModuleCardSpec(
                title = "Image Gen",
                subtitle = "On-device SDXL & QNN image studio",
                verb = "Create",
                icon = Icons.Default.AutoAwesome,
                targetScreen = AppScreen.LOCAL_DREAM
            ),
            HomeModuleCardSpec(
                title = "Music Studio",
                subtitle = "16-bit synth loops and riff sequencer",
                verb = "Compose",
                icon = Icons.Default.MusicNote,
                targetScreen = AppScreen.MUSIC_STUDIO
            ),
            HomeModuleCardSpec(
                title = "Estimator",
                subtitle = estimatorSubtitle,
                verb = "Review",
                icon = Icons.Default.Architecture,
                accentVerb = true,
                targetScreen = AppScreen.ESTIMATOR_HOME
            ),
            HomeModuleCardSpec(
                title = "D&D",
                subtitle = dndSubtitle,
                verb = "Play",
                icon = Icons.Default.Casino,
                targetScreen = AppScreen.DND_LIST
            ),
            HomeModuleCardSpec(
                title = "Chess",
                subtitle = "Play Maia or sharpen tactics offline",
                verb = "Play",
                icon = Icons.Default.GridView,
                targetScreen = AppScreen.CHESS
            )
        )
    }

    if (showRenameDialog) {
        CouncilRenameDialog(
            currentName = vm.ownerName,
            onDismiss = { showRenameDialog = false },
            onSave = { newName ->
                vm.updateOwnerName(newName)
                showRenameDialog = false
            }
        )
    }

    if (showStatusDialog) {
        AlertDialog(
            onDismissRequest = { showStatusDialog = false },
            title = { Text(if (vm.ready) "Model Status" else "Model Status / Error") },
            text = {
                Text(
                    text = if (vm.ready) {
                        "Model loaded and ready: ${vm.activeLoadedModelName}"
                    } else {
                        vm.status.ifBlank { "Model is not loaded yet." }
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                if (!vm.ready && vm.crashedModelName == null) {
                    TextButton(onClick = {
                        showStatusDialog = false
                        scope.launch {
                            try {
                                vm.reloadEngine()
                            } catch (_: Throwable) {}
                        }
                    }) { Text("Retry Load") }
                } else {
                    TextButton(onClick = { showStatusDialog = false }) { Text("OK") }
                }
            },
            dismissButton = {
                if (!vm.ready && vm.crashedModelName == null) {
                    TextButton(onClick = { showStatusDialog = false }) { Text("Close") }
                }
            }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CouncilTopPillBar(
                selectedTab = CouncilShellTab.HOME,
                ownerName = vm.ownerName,
                onSelectTab = onSelectTab,
                onOpenDrawer = onOpenDrawer,
                onOpenSettings = onOpenSettings
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.96f))
                    .imePadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (val vs = voiceState) {
                    is VoiceLoopState.Listening -> {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                LiveAmplitudeMeter(
                                    amplitude = voiceAmplitude,
                                    barColor = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Listening... tap stop to send",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { voiceLoop.cancel() },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Text("Cancel", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                    is VoiceLoopState.Transcribing -> {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Text(
                                    text = "Transcribing with Whisper...",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                    is VoiceLoopState.Error -> {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = voiceErrorTitle(vs.kind),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    Text(
                                        text = vs.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                                TextButton(onClick = { voiceLoop.clearError() }) {
                                    Text("Dismiss", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                    is VoiceLoopState.Idle -> Unit
                }

                if (micDenied) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Microphone permission needed for voice input.",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = {
                                micDenied = false
                                runCatching {
                                    context.startActivity(AssistantMicPermission.buildAppSettingsIntent(context))
                                }
                            }) { Text("Settings", style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                }

                // Subtle context line above the pinned message dock
                Text(
                    text = contextLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(horizontal = 10.dp)
                        .clickable { showStatusDialog = true }
                )

                CouncilUnifiedComposer(
                    value = dockInput,
                    onValueChange = { dockInput = it },
                    placeholder = when {
                        isListening -> "Listening... tap stop to send"
                        isTranscribing -> "Transcribing..."
                        else -> "Ask the Council..."
                    },
                    enabled = vm.ready,
                    busy = vm.busy,
                    canSend = dockInput.isNotBlank(),
                    isListening = isListening,
                    isTranscribing = isTranscribing,
                    onAttachClick = {
                        onSelectTab(CouncilShellTab.CHAT)
                    },
                    onMicClick = { onDockMicTap() },
                    onSendClick = {
                        val text = dockInput.trim()
                        if (text.isNotEmpty()) {
                            dockInput = ""
                            onSendFromDock(text, false)
                        }
                    },
                    onStopClick = { vm.stopGeneration() }
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Calm editorial header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { showRenameDialog = true },
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = vm.councilName.uppercase(Locale.ENGLISH),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = greeting,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.width(12.dp))

                // Subtle model readiness indicator pill
                Surface(
                    onClick = { showStatusDialog = true },
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, CardBorderSubtle)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        vm.ready -> Color(0xFF4CAF50)
                                        vm.status.startsWith("ERROR:") -> MaterialTheme.colorScheme.error
                                        else -> Color(0xFFFFA726)
                                    }
                                )
                        )
                        Text(
                            text = when {
                                vm.ready -> "Ready"
                                vm.status.startsWith("ERROR:") -> "Error"
                                else -> "Loading"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Existing Daily Brief renders as Home cards (read-only)
            BriefHomeCard(
                onOpenBriefSettings = { onNavigateToScreen(AppScreen.NUDGES) },
                showEmptyPlaceholder = true
            )

            // Module cards below Brief (Phase 1 static order; ranking arrives in Phase 2)
            Text(
                text = "WORKSPACES",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp)
            )

            moduleCards.forEach { spec ->
                HomeModuleCard(
                    spec = spec,
                    onClick = { onNavigateToScreen(spec.targetScreen) }
                )
            }

            // Secondary quiet access for Knowledge Bases & Coding Agent so existing modules stay reachable
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SecondaryHomePillCard(
                    title = "Knowledge Bases",
                    icon = Icons.AutoMirrored.Filled.LibraryBooks,
                    onClick = { onNavigateToScreen(AppScreen.KB_HUB) },
                    modifier = Modifier.weight(1f)
                )
                SecondaryHomePillCard(
                    title = "Coding Agent",
                    icon = Icons.Default.Code,
                    onClick = { onNavigateToScreen(AppScreen.CODING_HOME) },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun HomeModuleCard(
    spec: HomeModuleCardSpec,
    onClick: () -> Unit
) {
    CouncilFeedCard(onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = spec.icon,
                            contentDescription = null,
                            tint = if (spec.accentVerb) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = spec.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = spec.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            CouncilVerbChip(
                verb = spec.verb,
                accent = spec.accentVerb
            )
        }
    }
}

@Composable
private fun SecondaryHomePillCard(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, CardBorderSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
