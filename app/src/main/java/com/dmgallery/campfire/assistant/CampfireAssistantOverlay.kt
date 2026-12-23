package com.dmgallery.campfire.assistant

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.unit.sp
import com.dmgallery.campfire.*
import com.google.ai.edge.litertlm.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Modern floating assistant overlay presented over any app when the side button is held.
 * Connects directly to the resident LlmEngineManager and all phone/system tools.
 */
@Composable
fun CampfireAssistantOverlay(
    context: Context,
    onDismiss: () -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    val voiceEngine = remember { CampfireVoiceEngine(context) }
    DisposableEffect(Unit) {
        onDispose {
            voiceEngine.release()
        }
    }

    var inputText by remember { mutableStateOf("") }
    var responseText by remember { mutableStateOf("") }
    var statusText by remember { mutableStateOf("Ready") }
    var isThinking by remember { mutableStateOf(false) }
    var isListening by remember { mutableStateOf(false) }
    var isSpeaking by remember { mutableStateOf(false) }
    val actionPills = remember { mutableStateListOf<String>() }
    var autoSpeak by remember { mutableStateOf(true) }

    fun processPrompt(prompt: String) {
        if (prompt.isBlank() || isThinking) return
        focusManager.clearFocus()
        isThinking = true
        statusText = "Thinking..."
        responseText = ""
        actionPills.clear()

        coroutineScope.launch(Dispatchers.IO) {
            var tempConv: Conversation? = null
            try {
                val engine = LlmEngineManager.ensureEngine(context)

                val toolList = mutableListOf<ToolProvider>()
                fun safeTool(block: () -> ToolProvider): ToolProvider? = try { block() } catch (_: Exception) { null }

                safeTool { tool(DateTimeTools(onSources = { s -> coroutineScope.launch { actionPills.add(s) } })) }?.let { toolList.add(it) }
                safeTool { tool(CalculateTools(onSources = { s -> coroutineScope.launch { actionPills.add(s) } })) }?.let { toolList.add(it) }
                safeTool { tool(CalendarTools(context, onSources = { s -> coroutineScope.launch { actionPills.add(s) } })) }?.let { toolList.add(it) }
                safeTool { tool(AlarmTools(context, onSources = { s -> coroutineScope.launch { actionPills.add(s) } })) }?.let { toolList.add(it) }
                safeTool { tool(ReminderTools(context, onSources = { s -> coroutineScope.launch { actionPills.add(s) } })) }?.let { toolList.add(it) }
                safeTool { tool(SmsTools(context, onSources = { s -> coroutineScope.launch { actionPills.add(s) } })) }?.let { toolList.add(it) }
                safeTool { tool(GmailTools(context, onSources = { s -> coroutineScope.launch { actionPills.add(s) } })) }?.let { toolList.add(it) }
                safeTool { tool(SamsungNotesTools(context, onSources = { s -> coroutineScope.launch { actionPills.add(s) } })) }?.let { toolList.add(it) }
                safeTool { tool(DocumentTools(context, onSources = { s -> coroutineScope.launch { actionPills.add(s) } })) }?.let { toolList.add(it) }

                val assistantInstruction = "You are Campfire Assistant, a fast on-device side-button assistant. " +
                        "Answer concisely and directly, and use your phone tools to read and send texts, compose emails, check and add calendar events, set alarms, and create reminders when asked."

                val config = ConversationConfig(
                    systemInstruction = Contents.of(assistantInstruction),
                    thinkingConfig = ThinkingConfig(enableThinking = false),
                    samplerConfig = SamplerConfig(
                        topK = 40,
                        topP = 0.9,
                        temperature = 0.7
                    ),
                    maxOutputToken = 1024,
                    tools = toolList.toList()
                )

                LlmEngineManager.engineMutex.withLock {
                    tempConv = engine.createConversation(config)
                    val sb = StringBuilder()
                    tempConv?.sendMessageStream(prompt)?.collect { chunk ->
                        val token = chunk.toString()
                        sb.append(token)
                        withContext(Dispatchers.Main) {
                            responseText = sb.toString()
                            statusText = "Responding..."
                        }
                    }

                    val fullResponse = sb.toString().trim()
                    withContext(Dispatchers.Main) {
                        statusText = "Ready"
                        if (autoSpeak && fullResponse.isNotBlank()) {
                            isSpeaking = true
                            voiceEngine.speak(fullResponse, voiceId = "")
                        }
                    }
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    responseText = "Error: ${t.localizedMessage ?: t.message}"
                    statusText = "Error"
                }
            } finally {
                withContext(Dispatchers.Main) {
                    isThinking = false
                }
                try { tempConv?.close() } catch (_: Exception) {}
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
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
                    onClick = {} // Intercept click so dialog doesn't dismiss when tapping inside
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
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                autoSpeak = !autoSpeak
                                if (!autoSpeak) voiceEngine.stopSpeaking()
                            }
                        ) {
                            Icon(
                                imageVector = if (autoSpeak) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                                contentDescription = "Toggle TTS",
                                tint = if (autoSpeak) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Action Pills (e.g. tool execution notifications)
                if (actionPills.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        actionPills.forEach { pill ->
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

                // Response Area
                AnimatedVisibility(visible = responseText.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp)
                            .heightIn(max = 280.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = responseText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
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
                        placeholder = { Text("Ask anything, text, call, alarm...") },
                        shape = RoundedCornerShape(24.dp),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = {
                            if (inputText.isNotBlank()) {
                                val p = inputText
                                inputText = ""
                                processPrompt(p)
                            }
                        })
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    // Mic Button
                    FilledIconButton(
                        onClick = {
                            if (isListening) {
                                voiceEngine.stopListening()
                                isListening = false
                                statusText = "Ready"
                            } else {
                                isListening = true
                                statusText = "Listening..."
                                voiceEngine.startListening(
                                    onResult = { spoken ->
                                        isListening = false
                                        inputText = spoken
                                        processPrompt(spoken)
                                    },
                                    onError = { err ->
                                        isListening = false
                                        statusText = "Mic: $err"
                                    }
                                )
                            }
                        },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = if (isListening) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSecondaryContainer
                        ),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = if (isListening) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = "Voice Input"
                        )
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    // Send Button
                    FilledIconButton(
                        onClick = {
                            if (inputText.isNotBlank()) {
                                val p = inputText
                                inputText = ""
                                processPrompt(p)
                            }
                        },
                        enabled = inputText.isNotBlank() && !isThinking,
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
