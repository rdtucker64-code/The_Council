package com.dmgallery.campfire.assistant

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.dmgallery.campfire.*
import com.dmgallery.campfire.estimator.Question
import com.dmgallery.campfire.estimator.QuestionKind
import com.dmgallery.campfire.estimator.QuestionOption
import com.google.ai.edge.litertlm.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Floating assistant overlay presented over any app when the side button is held.
 * Routes through the exact same guards as main chat: ToolGate, ProfileEntity toggles,
 * TurnGuard, AssistantPromptAssembler personality, clarifying chips, and safe error mapping.
 * Outward actions require explicit Approve/Decline confirmation before executing.
 */
@Composable
fun CampfireAssistantOverlay(
    context: Context,
    onDismiss: () -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    val voiceEngine = remember { CampfireVoiceEngine(context) }
    val voiceLoop = remember { AssistantVoiceLoopController.create(context) }
    DisposableEffect(Unit) {
        onDispose {
            voiceLoop.release()
            voiceEngine.release()
        }
    }

    val engineStatus by LlmEngineManager.engineStatus.collectAsState()
    val voiceLoopState by voiceLoop.state.collectAsState()
    val micAmplitude by voiceLoop.amplitude.collectAsState()

    var inputText by remember { mutableStateOf("") }
    var lastUserMessage by remember { mutableStateOf("") }
    var responseText by remember { mutableStateOf("") }
    var localStatus by remember { mutableStateOf<String?>(null) }
    var isThinking by remember { mutableStateOf(false) }
    // null = smart default (ON for voice-initiated turns, OFF for typed turns)
    var autoSpeakOverride by remember { mutableStateOf<Boolean?>(null) }
    var lastTurnWasVoice by remember { mutableStateOf(false) }
    var needsMicPermission by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<PendingOutwardAction?>(null) }
    var pendingClarify by remember { mutableStateOf<Question?>(null) }
    var nextFromClarifyChip by remember { mutableStateOf(false) }
    val actionPills = remember { mutableStateListOf<String>() }

    val effectiveAutoSpeak = AutoSpeakPolicy.shouldAutoSpeak(
        isVoiceInitiated = lastTurnWasVoice,
        userToggleOverride = autoSpeakOverride,
        profileDefaultAutoSpeak = false
    )
    val isListening = voiceLoopState is VoiceLoopState.Listening
    val isTranscribing = voiceLoopState is VoiceLoopState.Transcribing

    val actionGate = remember {
        PhoneActionGate(
            context = context,
            source = "overlay",
            onPendingAction = { action ->
                coroutineScope.launch(Dispatchers.Main) {
                    pendingAction = action
                }
            }
        )
    }

    val statusText = when {
        isListening -> "Listening... Tap mic to send"
        isTranscribing -> "Transcribing..."
        voiceEngine.isSpeaking -> "Speaking..."
        localStatus != null -> localStatus!!
        else -> OverlayAgentController.formatEngineStatusLabel(engineStatus)
    }

    fun dismissOverlay() {
        voiceLoop.cancel()
        voiceEngine.stopSpeaking()
        onDismiss()
    }

    fun processPrompt(
        prompt: String,
        fromClarifyChip: Boolean = false,
        fromVoice: Boolean = false
    ) {
        val trimmed = prompt.trim()
        if (trimmed.isBlank() || isThinking) return
        focusManager.clearFocus()
        voiceEngine.stopSpeaking()
        lastUserMessage = trimmed
        lastTurnWasVoice = fromVoice
        isThinking = true
        localStatus = "Thinking..."
        responseText = ""
        pendingClarify = null
        actionPills.clear()

        coroutineScope.launch(Dispatchers.IO) {
            var tempConv: Conversation? = null
            try {
                val generalProfile = try {
                    DatabaseProvider.get(context).profileDao().getById("general")
                } catch (_: Throwable) {
                    null
                }
                val todayStr = try {
                    ZonedDateTime.now().format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.ENGLISH))
                } catch (_: Throwable) {
                    ""
                }

                val plan = OverlayAgentController.planTurn(
                    userMessage = trimmed,
                    profile = generalProfile,
                    todayStr = todayStr
                )

                val toolList = OverlayAgentController.buildToolProviders(
                    context = context,
                    plan = plan,
                    actionGate = actionGate,
                    onSources = { s -> coroutineScope.launch(Dispatchers.Main) { actionPills.add(s) } }
                )

                val engine = LlmEngineManager.ensureEngine(context)
                LlmEngineManager.markBusy(true, "Thinking...")

                val config = ConversationConfig(
                    systemInstruction = Contents.of(plan.systemPrompt),
                    thinkingConfig = ThinkingConfig(enableThinking = false),
                    samplerConfig = SamplerConfig(
                        topK = generalProfile?.topK ?: 40,
                        topP = (generalProfile?.topP ?: 0.95f).toDouble(),
                        temperature = (generalProfile?.temperature ?: 0.7f).toDouble()
                    ),
                    maxOutputToken = (generalProfile?.maxTokens ?: 512).coerceAtMost(1024),
                    tools = toolList
                )

                LlmEngineManager.engineMutex.withLock {
                    tempConv = engine.createConversation(config)
                    val sb = StringBuilder()
                    tempConv?.sendMessageStream(trimmed)?.collect { chunk ->
                        sb.append(chunk.toString())
                        // Strip CLARIFY markers during streaming so raw tags never flash in the UI
                        val preview = OverlayAgentController.sanitizeReply(
                            rawReply = sb.toString(),
                            userMessage = trimmed,
                            fromClarifyChip = fromClarifyChip
                        )
                        withContext(Dispatchers.Main) {
                            responseText = preview.text
                            localStatus = "Responding..."
                        }
                    }

                    val finalReply = OverlayAgentController.sanitizeReply(
                        rawReply = sb.toString(),
                        userMessage = trimmed,
                        fromClarifyChip = fromClarifyChip
                    )
                    withContext(Dispatchers.Main) {
                        responseText = finalReply.text
                        pendingClarify = finalReply.clarifyQuestion
                        localStatus = null
                        val shouldSpeak = AutoSpeakPolicy.shouldAutoSpeak(
                            isVoiceInitiated = fromVoice,
                            userToggleOverride = autoSpeakOverride,
                            profileDefaultAutoSpeak = false
                        )
                        if (shouldSpeak && finalReply.text.isNotBlank()) {
                            val selection = AssistantVoicePreferences.resolveVoiceSelection(
                                context = context,
                                profileId = AssistantVoicePreferences.DEFAULT_PROFILE_ID,
                                availableVoices = voiceEngine.getAvailableVoices(),
                                allowFallbackWhenDisabled = true
                            )
                            voiceEngine.speak(finalReply.text, selection.voiceId, selection.speed)
                        }
                    }
                }
            } catch (t: Throwable) {
                val safeMsg = AssistantErrorMapper.toUserSafeMessage(
                    t,
                    "The assistant model is temporarily busy. Please try again in a moment."
                )
                withContext(Dispatchers.Main) {
                    responseText = safeMsg
                    localStatus = "Unavailable"
                }
            } finally {
                LlmEngineManager.markBusy(false)
                withContext(Dispatchers.Main) {
                    isThinking = false
                }
                try { tempConv?.close() } catch (_: Exception) {}
            }
        }
    }

    fun onMicButtonTap() {
        if (isTranscribing || isThinking) return
        if (isListening) {
            voiceLoop.stopAndTranscribe { transcript ->
                inputText = ""
                processPrompt(transcript, fromVoice = true)
            }
            return
        }

        // Stop any active TTS immediately when the user starts talking again.
        voiceEngine.stopSpeaking()

        if (!AssistantMicPermission.hasRecordAudioPermission(context)) {
            needsMicPermission = true
            return
        }

        needsMicPermission = false
        voiceLoop.clearError()
        voiceLoop.startListening(
            onStopSpeaking = { voiceEngine.stopSpeaking() },
            onTranscript = { transcript ->
                inputText = ""
                processPrompt(transcript, fromVoice = true)
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { dismissOverlay() }
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 16.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                ),
            shape = RoundedCornerShape(28.dp),
            tonalElevation = 8.dp,
            shadowElevation = 16.dp,
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                // Header Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.LocalFireDepartment,
                            contentDescription = "Assistant Logo",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "Campfire Assistant",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (engineStatus.state == LlmEngineManager.EngineLifecycleState.ERROR) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                val next = !effectiveAutoSpeak
                                autoSpeakOverride = next
                                if (!next) voiceEngine.stopSpeaking()
                            }
                        ) {
                            Icon(
                                imageVector = if (effectiveAutoSpeak) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                                contentDescription = if (effectiveAutoSpeak) "Auto-speak on (tap to mute)" else "Auto-speak off (tap to enable)",
                                tint = if (effectiveAutoSpeak) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { dismissOverlay() }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Tap-to-stop Speaking Pill
                AnimatedVisibility(visible = voiceEngine.isSpeaking) {
                    Surface(
                        onClick = { voiceEngine.stopSpeaking() },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Stop,
                                contentDescription = "Stop speaking",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Speaking · Tap to stop",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                // Listening / Transcribing / Voice Error Strip
                when (val vs = voiceLoopState) {
                    is VoiceLoopState.Listening -> {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val dotScale = (10f + micAmplitude * 10f).dp
                                Box(
                                    modifier = Modifier
                                        .size(dotScale)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.error)
                                )
                                Text(
                                    text = "Listening... Tap stop to send",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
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
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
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
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }
                    is VoiceLoopState.Error -> {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = AssistantErrorMapper.sanitizeMessage(
                                        vs.message,
                                        "Couldn't capture voice input. Try again."
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { voiceLoop.clearError() },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Text("Dismiss", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                    is VoiceLoopState.Idle -> Unit
                }

                // RECORD_AUDIO Permission Flow (non-Activity overlay surface)
                AnimatedVisibility(visible = needsMicPermission) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Microphone permission required",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "Grant microphone access so the assistant can listen to voice commands.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = { needsMicPermission = false }) {
                                    Text("Dismiss")
                                }
                                TextButton(
                                    onClick = {
                                        needsMicPermission = false
                                        try {
                                            context.startActivity(
                                                AssistantMicPermission.buildAppSettingsIntent(context)
                                            )
                                            dismissOverlay()
                                        } catch (_: Exception) {
                                            localStatus = "Open Android Settings to grant microphone permission."
                                        }
                                    }
                                ) {
                                    Text("Settings")
                                }
                                Button(
                                    onClick = {
                                        needsMicPermission = false
                                        try {
                                            context.startActivity(
                                                AssistantMicPermission.buildRequestPermissionIntent(context)
                                            )
                                            dismissOverlay()
                                        } catch (_: Exception) {
                                            localStatus = "Open The Council to grant microphone permission."
                                        }
                                    }
                                ) {
                                    Text("Allow Mic")
                                }
                            }
                        }
                    }
                }

                // Action Pills (tool execution notifications)
                if (actionPills.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(actionPills) { pill ->
                            SuggestionChip(
                                onClick = {},
                                label = { Text(pill, style = MaterialTheme.typography.labelSmall) },
                                colors = SuggestionChipDefaults.suggestionChipColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    labelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            )
                        }
                    }
                }

                // User Message / Voice Transcript Bubble
                AnimatedVisibility(visible = lastUserMessage.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.widthIn(max = 280.dp)
                        ) {
                            Text(
                                text = lastUserMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                // Explicit Outward-Action Approval Card
                pendingAction?.let { action ->
                    Spacer(modifier = Modifier.height(10.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (action.irreversible) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            }
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Confirm Action: ${action.title}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = action.irreversibilityLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (action.irreversible) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                }
                            )
                            if (action.recipient.isNotBlank()) {
                                Text(
                                    text = "To: ${action.recipient}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            if (action.content.isNotBlank()) {
                                Text(
                                    text = action.content,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(
                                    onClick = {
                                        val msg = actionGate.decline(action.id)
                                        pendingAction = null
                                        actionPills.add("Cancelled")
                                        responseText = msg
                                    }
                                ) {
                                    Text("Decline")
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Button(
                                    onClick = {
                                        val msg = actionGate.approve(action.id)
                                        pendingAction = null
                                        responseText = msg
                                    }
                                ) {
                                    Text("Approve")
                                }
                            }
                        }
                    }
                }

                // Response Area
                AnimatedVisibility(visible = responseText.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp)
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = responseText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                // Inline Clarifying Chips (matches main chat; no separate popup)
                pendingClarify?.let { q ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = q.prompt,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { pendingClarify = null },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Text("Dismiss", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            val chipOptions = when (q.kind) {
                                QuestionKind.YES_NO -> q.options.ifEmpty {
                                    listOf(QuestionOption("yes", "Yes"), QuestionOption("no", "No"))
                                }
                                QuestionKind.CHOICE, QuestionKind.SCOPE -> q.options
                                else -> emptyList()
                            }
                            if (chipOptions.isNotEmpty()) {
                                LazyRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(chipOptions) { opt ->
                                        AssistChip(
                                            onClick = {
                                                pendingClarify = null
                                                nextFromClarifyChip = true
                                                processPrompt(opt.label, fromClarifyChip = true, fromVoice = lastTurnWasVoice)
                                            },
                                            label = { Text(opt.label) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Input Field & Action Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        modifier = Modifier.weight(1f),
                        placeholder = {
                            Text(
                                when {
                                    isListening -> "Listening... Tap stop to send"
                                    isTranscribing -> "Transcribing..."
                                    else -> "Ask anything, estimate, alarm..."
                                }
                            )
                        },
                        shape = RoundedCornerShape(24.dp),
                        singleLine = true,
                        enabled = !isThinking && !isTranscribing,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = {
                            if (inputText.isNotBlank()) {
                                val p = inputText
                                val fromChip = nextFromClarifyChip
                                nextFromClarifyChip = false
                                inputText = ""
                                processPrompt(p, fromClarifyChip = fromChip, fromVoice = false)
                            }
                        })
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    FilledIconButton(
                        onClick = { onMicButtonTap() },
                        enabled = !isThinking && !isTranscribing,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = if (isListening) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSecondaryContainer
                        ),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = if (isListening) Icons.Default.Stop else Icons.Default.Mic,
                            contentDescription = if (isListening) "Stop recording and send" else "Tap to talk"
                        )
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    FilledIconButton(
                        onClick = {
                            if (inputText.isNotBlank()) {
                                val p = inputText
                                val fromChip = nextFromClarifyChip
                                nextFromClarifyChip = false
                                inputText = ""
                                processPrompt(p, fromClarifyChip = fromChip, fromVoice = false)
                            }
                        },
                        enabled = inputText.isNotBlank() && !isThinking && !isListening && !isTranscribing,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowUpward,
                            contentDescription = "Send"
                        )
                    }
                }
            }
        }
    }
}
