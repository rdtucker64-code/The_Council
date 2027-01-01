package com.dmgallery.campfire.assistant

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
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
import com.dmgallery.campfire.keyboard.VoiceErrorKind
import com.google.ai.edge.litertlm.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Compact 5-bar live amplitude meter rendered while AudioCapture is actively recording.
 */
@Composable
fun LiveAmplitudeMeter(
    amplitude: Float,
    barColor: Color,
    modifier: Modifier = Modifier
) {
    val clamped = amplitude.coerceIn(0f, 1f)
    // Scale quiet speech so small RMS values (0.02..0.25) produce unmistakable bar motion.
    val visualLevel = (clamped * 4.5f).coerceIn(0f, 1f)
    val weights = listOf(0.45f, 0.75f, 1.0f, 0.8f, 0.5f)
    Row(
        modifier = modifier.height(22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        weights.forEachIndexed { idx, w ->
            val targetHeight = (4f + visualLevel * 18f * w).dp
            val animatedHeight by animateDpAsState(
                targetValue = targetHeight,
                animationSpec = tween(durationMillis = 70),
                label = "amp_bar_$idx"
            )
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(animatedHeight)
                    .clip(RoundedCornerShape(2.dp))
                    .background(barColor)
            )
        }
    }
}

/**
 * Floating assistant overlay presented over any app when the side button is held.
 * Routes through the exact same guards as main chat: ToolGate, ProfileEntity toggles,
 * TurnGuard, AssistantPromptAssembler personality, clarifying chips, and safe error mapping.
 * Outward actions require explicit Approve/Decline confirmation before executing.
 *
 * Voice-invoked session behaviors:
 * - Auto-listens immediately on side-button invocation (no mic tap needed).
 * - TTS is ON by default using the user's selected Piper voice; speaker icon mutes for the session.
 * - After a spoken reply finishes naturally, opens a brief follow-up listening window.
 * - Tapping Stop / response / Mic / Mute immediately interrupts TTS.
 */
@Composable
fun CampfireAssistantOverlay(
    context: Context,
    onDismiss: () -> Unit,
    sessionInvocationId: Int = 1,
    sessionHideId: Int = 0
) {
    val coroutineScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    val voiceEngine = remember { CampfireVoiceEngine(context) }
    val voiceLoop = remember { AssistantVoiceLoopController.create(context) }
    LaunchedEffect(Unit) {
        // Warm up Kokoro asynchronously without blocking mic listening
        voiceEngine.warmUpKokoro()
    }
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
    // Voice-invoked session defaults to TTS ON; speaker icon mutes for this session.
    var sessionMuted by remember { mutableStateOf(false) }
    var lastTurnWasVoice by remember { mutableStateOf(true) }
    var needsMicPermission by remember { mutableStateOf(false) }
    var pendingPhonePermissions by remember { mutableStateOf<List<String>>(emptyList()) }
    var pendingAction by remember { mutableStateOf<PendingOutwardAction?>(null) }
    var pendingClarify by remember { mutableStateOf<Question?>(null) }
    var nextFromClarifyChip by remember { mutableStateOf(false) }
    val actionPills = remember { mutableStateListOf<String>() }

    val effectiveAutoSpeak = AutoSpeakPolicy.shouldAutoSpeak(
        isVoiceInitiated = lastTurnWasVoice,
        userToggleOverride = if (sessionMuted) false else null,
        profileDefaultAutoSpeak = false,
        isVoiceInvokedSession = true
    )
    val listeningState = voiceLoopState as? VoiceLoopState.Listening
    val isListening = listeningState != null
    val isFollowUpListening = listeningState?.isFollowUp == true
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
        isFollowUpListening -> "Listening for follow-up..."
        isListening -> "Listening..."
        isTranscribing -> "Transcribing..."
        voiceEngine.isSpeaking -> voiceEngine.ttsStatusMessage ?: "Speaking..."
        voiceEngine.ttsStatusMessage != null -> voiceEngine.ttsStatusMessage!!
        localStatus != null -> localStatus!!
        else -> OverlayAgentController.formatEngineStatusLabel(engineStatus)
    }

    fun dismissOverlay() {
        voiceLoop.cancel()
        voiceEngine.stopSpeaking()
        onDismiss()
    }

    lateinit var startVoiceCapture: (Boolean) -> Unit

    fun processPrompt(
        prompt: String,
        fromClarifyChip: Boolean = false,
        fromVoice: Boolean = false
    ) {
        val trimmed = prompt.trim()
        if (trimmed.isBlank() || isThinking) return
        focusManager.clearFocus()
        voiceLoop.cancel()
        voiceEngine.stopSpeaking()
        val previousOverlayUserMessage = lastUserMessage
        lastUserMessage = trimmed
        lastTurnWasVoice = fromVoice
        isThinking = true
        localStatus = "Thinking..."
        responseText = ""
        pendingClarify = null
        pendingPhonePermissions = emptyList()
        actionPills.clear()

        coroutineScope.launch(Dispatchers.IO) {
            var tempConv: Conversation? = null
            try {
                val db = try {
                    DatabaseProvider.get(context)
                } catch (_: Throwable) {
                    null
                }
                val generalProfile = try {
                    db?.profileDao()?.getById("general")
                } catch (_: Throwable) {
                    null
                }
                val kbNotes = try {
                    db?.kbEntryDao()?.getAllForKb(GENERAL_KB_ID).orEmpty()
                } catch (_: Throwable) {
                    emptyList()
                }
                val todayStr = try {
                    ZonedDateTime.now().format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.ENGLISH))
                } catch (_: Throwable) {
                    ""
                }

                val permissionChecker = AndroidPhonePermissionChecker(context)
                val phoneCaps = permissionChecker.snapshot(
                    contactsToggleOn = generalProfile?.contactsEnabled == true,
                    phoneToolsToggleOn = generalProfile?.phoneToolsEnabled == true
                )

                val overlayTurnGuard = TurnGuard()
                val searchRouter = db?.let {
                    com.dmgallery.campfire.search.SearchToolSpine.buildRouterFromDatabase(
                        context = context,
                        database = it,
                        profile = generalProfile,
                        turnGuard = overlayTurnGuard
                    )
                }

                val plan = OverlayAgentController.planTurn(
                    userMessage = trimmed,
                    profile = generalProfile,
                    todayStr = todayStr,
                    phoneCapabilities = phoneCaps,
                    kbNotes = kbNotes,
                    searchRouter = searchRouter,
                    recentUserContext = previousOverlayUserMessage
                ).copy(turnGuard = overlayTurnGuard)

                if (plan.routingStatusLine.isNotBlank()) {
                    withContext(Dispatchers.Main) {
                        actionPills.add(plan.routingStatusLine)
                    }
                }

                val toolList = OverlayAgentController.buildToolProviders(
                    context = context,
                    plan = plan,
                    actionGate = actionGate,
                    searchRouter = searchRouter,
                    onSources = { s -> coroutineScope.launch(Dispatchers.Main) { actionPills.add(s) } },
                    onPermissionRequired = { perms ->
                        coroutineScope.launch(Dispatchers.Main) {
                            pendingPhonePermissions = (pendingPhonePermissions + perms).distinct()
                        }
                    },
                    permissionChecker = permissionChecker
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

                val overlayUserPrompt = if (plan.preTurnReferenceBlock.isNotBlank()) {
                    "${plan.preTurnReferenceBlock}\n\nUser message:\n$trimmed"
                } else {
                    trimmed
                }

                LlmEngineManager.engineMutex.withLock {
                    val regResult = com.dmgallery.campfire.search.SearchToolSpine.createConversationOrSurfaceToolError(
                        hasTools = toolList.isNotEmpty(),
                        onStatus = { errMsg ->
                            coroutineScope.launch(Dispatchers.Main) {
                                localStatus = errMsg
                            }
                        }
                    ) {
                        engine.createConversation(config)
                    }
                    if (regResult.conversation == null) {
                        withContext(Dispatchers.Main) {
                            responseText = regResult.errorMessage
                                ?: com.dmgallery.campfire.search.SearchToolSpine.TOOL_REGISTRATION_USER_ERROR
                            localStatus = "Tool error"
                        }
                        return@withLock
                    }
                    tempConv = regResult.conversation
                    val sb = StringBuilder()
                    tempConv?.sendMessageStream(overlayUserPrompt)?.collect { chunk ->
                        sb.append(chunk.toString())
                        val preview = OverlayAgentController.sanitizeReply(
                            rawReply = sb.toString(),
                            userMessage = trimmed,
                            fromClarifyChip = fromClarifyChip
                        )
                        val cleanPreview = com.dmgallery.campfire.search.PseudoToolCallInterceptor.stripStreamingPreview(preview.text)
                        withContext(Dispatchers.Main) {
                            responseText = cleanPreview
                            localStatus = "Responding..."
                        }
                    }

                    // Item 1b: Deterministic plain-text pseudo-call interceptor on Overlay
                    // (max 1 intercepted search per turn; never loops, never displays fake syntax).
                    var effectiveRawReply = sb.toString()
                    if (com.dmgallery.campfire.search.PseudoToolCallInterceptor.detect(effectiveRawReply) != null) {
                        val intercepted = com.dmgallery.campfire.search.PseudoToolCallInterceptor.resolveWithSingleIntercept(
                            pass1Reply = effectiveRawReply,
                            allowSearch = !plan.searchDisabledInProfile,
                            alreadyForceRouted = plan.searchForceRouted,
                            router = searchRouter,
                            excludeNoteIds = plan.recalledKbNoteIds,
                            onRoutingStatus = { statusLine ->
                                coroutineScope.launch(Dispatchers.Main) {
                                    actionPills.add(statusLine)
                                }
                            },
                            pass2Generator = { searchRes ->
                                withContext(Dispatchers.Main) {
                                    responseText = ""
                                    localStatus = "Searching..."
                                }
                                try { tempConv?.close() } catch (_: Exception) {}
                                tempConv = null

                                val pass2Plan = OverlayAgentController.planInterceptedSearchPass(
                                    userMessage = trimmed,
                                    profile = generalProfile,
                                    searchResult = searchRes,
                                    todayStr = todayStr,
                                    phoneCapabilities = phoneCaps,
                                    turnGuard = overlayTurnGuard
                                )
                                val pass2Tools = OverlayAgentController.buildToolProviders(
                                    context = context,
                                    plan = pass2Plan,
                                    actionGate = actionGate,
                                    searchRouter = searchRouter,
                                    onSources = { s -> coroutineScope.launch(Dispatchers.Main) { actionPills.add(s) } },
                                    onPermissionRequired = { perms ->
                                        coroutineScope.launch(Dispatchers.Main) {
                                            pendingPhonePermissions = (pendingPhonePermissions + perms).distinct()
                                        }
                                    },
                                    permissionChecker = permissionChecker
                                )
                                val pass2Config = ConversationConfig(
                                    systemInstruction = Contents.of(pass2Plan.systemPrompt),
                                    thinkingConfig = ThinkingConfig(enableThinking = false),
                                    samplerConfig = SamplerConfig(
                                        topK = generalProfile?.topK ?: 40,
                                        topP = (generalProfile?.topP ?: 0.95f).toDouble(),
                                        temperature = (generalProfile?.temperature ?: 0.7f).toDouble()
                                    ),
                                    maxOutputToken = (generalProfile?.maxTokens ?: 512).coerceAtMost(1024),
                                    tools = pass2Tools
                                )
                                val pass2UserPrompt = "${pass2Plan.preTurnReferenceBlock}\n\nUser message:\n$trimmed"
                                val pass2Reg = com.dmgallery.campfire.search.SearchToolSpine.createConversationOrSurfaceToolError(
                                    hasTools = pass2Tools.isNotEmpty(),
                                    onStatus = { errMsg ->
                                        coroutineScope.launch(Dispatchers.Main) { localStatus = errMsg }
                                    }
                                ) {
                                    engine.createConversation(pass2Config)
                                }
                                val pass2Conv = pass2Reg.conversation ?: return@resolveWithSingleIntercept ""
                                tempConv = pass2Conv
                                val sb2 = StringBuilder()
                                pass2Conv.sendMessageStream(pass2UserPrompt).collect { chunk ->
                                    sb2.append(chunk.toString())
                                    val preview2 = OverlayAgentController.sanitizeReply(
                                        rawReply = sb2.toString(),
                                        userMessage = trimmed,
                                        fromClarifyChip = fromClarifyChip
                                    )
                                    val cleanPreview2 = com.dmgallery.campfire.search.PseudoToolCallInterceptor.stripStreamingPreview(preview2.text)
                                    withContext(Dispatchers.Main) {
                                        responseText = cleanPreview2
                                        localStatus = "Responding..."
                                    }
                                }
                                sb2.toString()
                            }
                        )
                        effectiveRawReply = intercepted.finalReply
                    }

                    val finalReply = OverlayAgentController.sanitizeReply(
                        rawReply = effectiveRawReply,
                        userMessage = trimmed,
                        fromClarifyChip = fromClarifyChip
                    )
                    withContext(Dispatchers.Main) {
                        responseText = finalReply.text
                        pendingClarify = finalReply.clarifyQuestion
                        localStatus = null
                        val shouldSpeak = AutoSpeakPolicy.shouldAutoSpeak(
                            isVoiceInitiated = fromVoice,
                            userToggleOverride = if (sessionMuted) false else null,
                            profileDefaultAutoSpeak = false,
                            isVoiceInvokedSession = true
                        )
                        if (shouldSpeak && finalReply.text.isNotBlank()) {
                            val selection = AssistantVoicePreferences.resolveVoiceSelection(
                                context = context,
                                profileId = AssistantVoicePreferences.DEFAULT_PROFILE_ID,
                                availableVoices = voiceEngine.getAvailableVoices(),
                                allowFallbackWhenDisabled = true
                            )
                            voiceEngine.speak(
                                text = finalReply.text,
                                voiceId = selection.voiceId,
                                speed = selection.speed,
                                onFinished = {
                                    // Brief follow-up listening window after spoken reply finishes naturally.
                                    if (!sessionMuted && !isThinking && pendingAction == null) {
                                        startVoiceCapture(true)
                                    }
                                }
                            )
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

    startVoiceCapture = { isFollowUp: Boolean ->
        if (!isThinking && !isTranscribing) {
            voiceEngine.stopSpeaking()
            if (!AssistantMicPermission.hasRecordAudioPermission(context)) {
                needsMicPermission = true
                voiceLoop.reportPermissionDenied()
            } else {
                needsMicPermission = false
                voiceLoop.clearError()
                val onTranscript: (String) -> Unit = { transcript ->
                    inputText = ""
                    processPrompt(transcript, fromVoice = true)
                }
                if (isFollowUp) {
                    voiceLoop.startFollowUpListening(
                        onStopSpeaking = { voiceEngine.stopSpeaking() },
                        onTranscript = onTranscript
                    )
                } else {
                    voiceLoop.startListening(
                        onStopSpeaking = { voiceEngine.stopSpeaking() },
                        onTranscript = onTranscript
                    )
                }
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
        // Barge-in: interrupts any active TTS and starts listening immediately.
        startVoiceCapture(false)
    }

    // Auto-listen immediately on every side-button / assist invocation (no mic tap needed).
    LaunchedEffect(sessionInvocationId) {
        if (sessionInvocationId > 0) {
            sessionMuted = false
            lastTurnWasVoice = true
            startVoiceCapture(false)
        }
    }

    // Stop mic and TTS cleanly whenever the VoiceInteractionSession hides.
    LaunchedEffect(sessionHideId) {
        if (sessionHideId > 0) {
            voiceLoop.cancel()
            voiceEngine.stopSpeaking()
        }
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
                                sessionMuted = !sessionMuted
                                if (sessionMuted) {
                                    voiceEngine.stopSpeaking()
                                    if (isFollowUpListening) voiceLoop.cancel()
                                }
                            }
                        ) {
                            Icon(
                                imageVector = if (effectiveAutoSpeak) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                                contentDescription = if (effectiveAutoSpeak) "Voice reply on (tap to mute session)" else "Session muted (tap to unmute)",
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

                // Tap-to-stop Speaking Pill (also allows instant barge-in via mic)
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
                                text = "Speaking · Tap to stop or press mic to interrupt",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                // Listening (with live amplitude meter) / Transcribing / Specific Error Strip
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
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                LiveAmplitudeMeter(
                                    amplitude = micAmplitude,
                                    barColor = MaterialTheme.colorScheme.error
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (vs.isFollowUp) "Listening for follow-up..." else "Listening... Tap stop to send",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    Text(
                                        text = String.format(Locale.US, "Mic level: %.3f", micAmplitude),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f)
                                    )
                                }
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
                        if (vs.kind != VoiceErrorKind.NO_PERMISSION || !needsMicPermission) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f),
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
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = voiceErrorTitle(vs.kind),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                        Text(
                                            text = vs.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                    TextButton(
                                        onClick = { voiceLoop.clearError() },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                    ) {
                                        Text("Dismiss", style = MaterialTheme.typography.labelSmall)
                                    }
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
                                text = "Microphone Permission Needed",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "Grant RECORD_AUDIO permission so the assistant can listen to voice commands.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = {
                                    needsMicPermission = false
                                    voiceLoop.clearError()
                                }) {
                                    Text("Dismiss")
                                }
                                TextButton(
                                    onClick = {
                                        needsMicPermission = false
                                        voiceLoop.clearError()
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
                                        voiceLoop.clearError()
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

                // Phone Contacts/SMS Permission Request Card (routes through MainActivity)
                AnimatedVisibility(visible = pendingPhonePermissions.isNotEmpty()) {
                    PhonePermissionPromptCard(
                        permissions = pendingPhonePermissions,
                        onGrant = {
                            val toRequest = pendingPhonePermissions.toTypedArray()
                            pendingPhonePermissions = emptyList()
                            try {
                                context.startActivity(
                                    PhonePermissions.buildRequestPermissionsIntent(context, toRequest)
                                )
                                dismissOverlay()
                            } catch (_: Exception) {
                                localStatus = "Open Settings > Permissions & Defaults to grant access."
                            }
                        },
                        onOpenSettings = {
                            pendingPhonePermissions = emptyList()
                            try {
                                context.startActivity(PhonePermissions.buildAppSettingsIntent(context))
                                dismissOverlay()
                            } catch (_: Exception) {
                                localStatus = "Open Android Settings to grant phone permissions."
                            }
                        },
                        onDismiss = { pendingPhonePermissions = emptyList() },
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }

                // Explicit Outward-Action Approval Card (shared with Main Chat)
                pendingAction?.let { action ->
                    Spacer(modifier = Modifier.height(10.dp))
                    OutwardActionApprovalCard(
                        action = action,
                        onApprove = {
                            val msg = actionGate.approve(action.id)
                            pendingAction = null
                            responseText = msg
                        },
                        onDecline = {
                            val msg = actionGate.decline(action.id)
                            pendingAction = null
                            actionPills.add("Cancelled")
                            responseText = msg
                        }
                    )
                }

                // Response Area (selectable + one-tap Copy; tapping while speaking interrupts TTS)
                AnimatedVisibility(visible = responseText.isNotBlank()) {
                    val overlayClipboard = androidx.compose.ui.platform.LocalClipboardManager.current
                    var overlayCopied by remember(responseText) { mutableStateOf(false) }
                    LaunchedEffect(overlayCopied) {
                        if (overlayCopied) {
                            kotlinx.coroutines.delay(1500L)
                            overlayCopied = false
                        }
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp)
                                .verticalScroll(rememberScrollState())
                                .clickable(
                                    enabled = voiceEngine.isSpeaking,
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { voiceEngine.stopSpeaking() }
                                )
                        ) {
                            SelectionContainer {
                                Text(
                                    text = responseText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (overlayCopied) {
                                Text(
                                    text = "Copied",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(
                                onClick = {
                                    overlayClipboard.setText(androidx.compose.ui.text.AnnotatedString(responseText))
                                    overlayCopied = true
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = if (overlayCopied) Icons.Default.Check else Icons.Default.ContentCopy,
                                    contentDescription = "Copy reply",
                                    tint = if (overlayCopied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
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
                                    isFollowUpListening -> "Listening for follow-up..."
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
