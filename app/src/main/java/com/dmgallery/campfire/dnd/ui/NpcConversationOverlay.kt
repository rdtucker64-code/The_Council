package com.dmgallery.campfire.dnd.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

data class ConversationBubble(
    val fromUser: Boolean,
    val speakerName: String,
    val text: String,
    val debugPrompt: String = ""
)

/**
 * Frozen, read-only payload archived into a MessageEntity (stats = "ConversationCard")
 * when a conversation ends. Stays right where it happened in the chat timeline and
 * cannot be restarted; starting a new conversation later saves a new card.
 */
data class ArchivedConversationPayload(
    val npcName: String,
    val summary: String,
    val lines: List<ConversationBubble>
) {
    fun toJsonString(): String {
        val arr = JSONArray()
        for (line in lines) {
            arr.put(
                JSONObject()
                    .put("fromUser", line.fromUser)
                    .put("speakerName", line.speakerName)
                    .put("text", line.text)
            )
        }
        return JSONObject()
            .put("npcName", npcName)
            .put("summary", summary)
            .put("lines", arr)
            .toString()
    }

    companion object {
        fun fromJsonString(raw: String): ArchivedConversationPayload? {
            return runCatching {
                val obj = JSONObject(raw)
                val npcName = obj.optString("npcName").trim()
                if (npcName.isBlank()) return null
                val summary = obj.optString("summary").trim()
                val arr = obj.optJSONArray("lines") ?: JSONArray()
                val lines = (0 until arr.length()).mapNotNull { i ->
                    val item = arr.optJSONObject(i) ?: return@mapNotNull null
                    val text = item.optString("text").trim()
                    if (text.isBlank()) return@mapNotNull null
                    ConversationBubble(
                        fromUser = item.optBoolean("fromUser", false),
                        speakerName = item.optString("speakerName").ifBlank { npcName },
                        text = text
                    )
                }
                ArchivedConversationPayload(npcName, summary, lines)
            }.getOrNull()
        }
    }
}

/**
 * Read-only expandable card left behind in the main chat timeline after a conversation ends.
 * Cannot be restarted or replied to.
 */
@Composable
fun ArchivedConversationCard(
    payload: ArchivedConversationPayload,
    onSpeak: (text: String, speakerName: String) -> Unit,
    isSpeakingText: (String) -> Boolean,
    onStopSpeaking: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "💬 Conversation with ${payload.npcName} (Ended)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (payload.summary.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = payload.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (expanded) 4 else 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = if (expanded) "Collapse transcript" else "Expand transcript",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (expanded && payload.lines.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    payload.lines.forEach { bubble ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            color = if (bubble.fromUser) {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                        ) {
                            Column(modifier = Modifier.padding(8.dp)) {
                                Text(
                                    text = if (bubble.fromUser) "You" else bubble.speakerName,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (bubble.fromUser) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    }
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = bubble.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (!bubble.fromUser && bubble.text.isNotBlank()) {
                                    val speaking = isSpeakingText(bubble.text)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        IconButton(
                                            onClick = {
                                                if (speaking) onStopSpeaking()
                                                else onSpeak(bubble.text, bubble.speakerName)
                                            },
                                            modifier = Modifier.size(20.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (speaking) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                                                contentDescription = if (speaking) "Stop speaking" else "Read aloud",
                                                tint = if (speaking) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Separate expandable Conversation Card for 1-on-1 NPC dialogue, isolated from the main
 * D&D narration chat (similar to how CombatScreen isolates combat turns).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NpcConversationCard(
    npcName: String,
    lines: List<ConversationBubble>,
    busy: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onSend: (String) -> Unit,
    onLeave: () -> Unit,
    onSpeak: (text: String, speakerName: String) -> Unit,
    isSpeakingText: (String) -> Boolean,
    onStopSpeaking: () -> Unit,
    modifier: Modifier = Modifier
) {
    var draft by remember { mutableStateOf("") }
    var inspectedPrompt by remember { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboardManager.current
    val listState = rememberLazyListState()

    if (inspectedPrompt != null) {
        AlertDialog(
            onDismissRequest = { inspectedPrompt = null },
            title = { Text("Exact Gemma Prompt (Conversation)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) },
            text = {
                SelectionContainer {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = inspectedPrompt.orEmpty(),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(inspectedPrompt.orEmpty()))
                    inspectedPrompt = null
                }) { Text("Copy") }
            },
            dismissButton = {
                TextButton(onClick = { inspectedPrompt = null }) { Text("Close") }
            }
        )
    }

    LaunchedEffect(lines.size, lines.lastOrNull()?.text) {
        if (expanded && lines.isNotEmpty()) {
            listState.animateScrollToItem(lines.lastIndex)
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        tonalElevation = 4.dp
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val boundedHeight = constraints.hasBoundedHeight
            Column(modifier = Modifier.fillMaxWidth()) {
            // Header bar: NPC name + Expand/Collapse + Leave button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "💬 $npcName",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!expanded) {
                        val preview = lines.lastOrNull()?.text.orEmpty().ifBlank { "Tap expand to continue talking" }
                        Text(
                            text = preview,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onToggleExpand,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = if (expanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                            contentDescription = if (expanded) "Collapse conversation" else "Expand conversation",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    FilledTonalButton(
                        onClick = onLeave,
                        enabled = !busy,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.heightIn(min = 32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "End conversation",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "Leave",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            if (expanded) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                // Dedicated scrollable transcript for THIS conversation only (sized to stay above IME keyboard)
                val transcriptModifier = if (boundedHeight) {
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 260.dp)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 96.dp, max = 260.dp)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                }
                LazyColumn(
                    state = listState,
                    modifier = transcriptModifier,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (lines.isEmpty()) {
                        item {
                            Text(
                                text = "$npcName looks at you, waiting for you to speak.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        items(lines) { bubble ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(
                                        onClick = {},
                                        onLongClick = {
                                            if (bubble.debugPrompt.isNotBlank()) {
                                                inspectedPrompt = bubble.debugPrompt
                                            }
                                        }
                                    ),
                                shape = RoundedCornerShape(10.dp),
                                color = if (bubble.fromUser) {
                                    MaterialTheme.colorScheme.surfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                                )
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    if (!bubble.fromUser) {
                                        Text(
                                            text = bubble.speakerName,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(Modifier.height(3.dp))
                                    }
                                    Text(
                                        text = bubble.text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (!bubble.fromUser && bubble.text.isNotBlank() && bubble.text != "...") {
                                        val speaking = isSpeakingText(bubble.text)
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.End
                                        ) {
                                            IconButton(
                                                onClick = {
                                                    if (speaking) onStopSpeaking()
                                                    else onSpeak(bubble.text, bubble.speakerName)
                                                },
                                                modifier = Modifier.size(22.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (speaking) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                                                    contentDescription = if (speaking) "Stop speaking" else "Read aloud",
                                                    tint = if (speaking) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                // Dedicated conversation input row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = { Text("Speak to $npcName...", style = MaterialTheme.typography.bodySmall) },
                        singleLine = false,
                        maxLines = 3,
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledIconButton(
                        onClick = {
                            val trimmed = draft.trim()
                            if (trimmed.isNotBlank() && !busy) {
                                draft = ""
                                onSend(trimmed)
                            }
                        },
                        enabled = !busy && draft.isNotBlank(),
                        modifier = Modifier.size(44.dp)
                    ) {
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send to $npcName",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
            }
        }
    }
}
