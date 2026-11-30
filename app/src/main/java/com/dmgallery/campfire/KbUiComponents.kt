package com.dmgallery.campfire

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatTimestamp(timestamp: Long): String {
    val diff = System.currentTimeMillis() - timestamp
    val seconds = diff / 1000
    val minutes = seconds / 60
    val hours = minutes / 60
    val days = hours / 24

    return when {
        seconds < 60 -> "Just now"
        minutes < 60 -> "${minutes}m ago"
        hours < 24 -> "${hours}h ago"
        days < 7 -> "${days}d ago"
        else -> SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(timestamp))
    }
}

@Composable
fun ThinkingBlock(thinking: String, streaming: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (streaming) "Thinking..." else "Thought process",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Hide thinking" else "Show thinking",
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(18.dp)
                )
            }
            AnimatedVisibility(visible = expanded) {
                SelectionContainer {
                    Text(
                        thinking.trim(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 8.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KbScreen(
    vm: ChatViewModel,
    title: String,
    onNavigateHome: () -> Unit
) {
    var editing by remember { mutableStateOf<KbEntryEntity?>(null) }
    var creating by remember { mutableStateOf(false) }
    var pendingNewDraft by remember { mutableStateOf<KbEntryEntity?>(null) }
    var deleting by remember { mutableStateOf<KbEntryEntity?>(null) }
    var showSpoilers by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateHome) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showSpoilers = !showSpoilers }) {
                        Icon(
                            if (showSpoilers) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                            contentDescription = "Show or hide DM-only lines"
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { creating = true }) {
                Icon(Icons.Default.Add, contentDescription = "Add note")
            }
        }
    ) { innerPadding ->
        if (vm.kbEntries.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.Psychology,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.outline
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "No notes yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.outline
                    )
                    Text(
                        "Tap + to add one.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
        } else {
            val grouped = vm.kbEntries.groupBy { it.topic }.toSortedMap()
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(top = 12.dp, bottom = 88.dp)
            ) {
                grouped.forEach { (topic, entries) ->
                    item(key = "topic-$topic") {
                        Text(
                            topic,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    items(entries, key = { it.id }) { entry ->
                        Card(
                            onClick = { editing = entry },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            entry.title,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (entry.pinned) {
                                            Spacer(Modifier.width(8.dp))
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.primaryContainer
                                            ) {
                                                Text(
                                                    "Pinned",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        val hasPdf = remember(entry.content, entry.data) {
                                            entry.content.contains(".pdf", ignoreCase = true) || entry.data.contains(".pdf", ignoreCase = true)
                                        }
                                        val hasPhoto = remember(entry.data) {
                                            entry.data.contains("imagePath", ignoreCase = true)
                                        }
                                        if (hasPhoto) {
                                            Spacer(Modifier.width(6.dp))
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.secondaryContainer
                                            ) {
                                                Text(
                                                    "📷 Photo",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        if (hasPdf) {
                                            Spacer(Modifier.width(6.dp))
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.tertiaryContainer
                                            ) {
                                                Text(
                                                    "📄 PDF",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        NoteFormat.preview(entry.content, showSpoilers),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        "Updated ${formatTimestamp(entry.updatedAt)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.outline
                                    )
                                }
                                IconButton(onClick = { deleting = entry }) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Delete note",
                                        tint = MaterialTheme.colorScheme.outline,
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

    if (creating) {
        KbNoteDetailsDialog(
            initialTopic = "User Projects",
            initialTitle = "",
            isNew = true,
            onDismiss = { creating = false },
            onConfirm = { newTopic, newTitle ->
                creating = false
                val now = System.currentTimeMillis()
                pendingNewDraft = KbEntryEntity(
                    id = "",
                    kbId = "",
                    topic = newTopic,
                    title = newTitle,
                    content = "",
                    pinned = false,
                    createdAt = now,
                    updatedAt = now
                )
            }
        )
    }

    val activeEntry = editing ?: pendingNewDraft
    if (activeEntry != null) {
        key(activeEntry.id.ifBlank { "new-${activeEntry.title}" }) {
            KbEntryDialog(
                entry = activeEntry,
                relations = vm.activeRelations,
                onDeleteRelation = { id: String -> vm.deleteRelation(id) },
                onRename = { newTitle, newTopic ->
                    if (activeEntry.id.isNotBlank()) {
                        vm.renameKbEntry(activeEntry.id, newTitle, newTopic)
                    }
                },
                onDismiss = {
                    editing = null
                    pendingNewDraft = null
                },
                onSave = { topic: String, title: String, content: String, pinned: Boolean ->
                    vm.saveKbEntry(activeEntry.id.ifBlank { null }, topic, title, content, pinned)
                    editing = null
                    pendingNewDraft = null
                }
            )
            Unit
        }
    }

    deleting?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this note?") },
            text = { Text("\"${entry.title}\" will be removed from the knowledge base.") },
            confirmButton = {
                Button(
                    onClick = {
                        vm.deleteKbEntry(entry.id)
                        deleting = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun KbNoteDetailsDialog(
    initialTopic: String,
    initialTitle: String,
    isNew: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (topic: String, title: String) -> Unit
) {
    var topic by rememberSaveable { mutableStateOf(initialTopic.ifBlank { "User Projects" }) }
    var title by rememberSaveable { mutableStateOf(initialTitle) }

    val quickTopics = remember {
        listOf("User Projects", "User Info", "To Do", "User Home", "User Tools", "User Vehicles", "User Preferences", "People", "Decisions")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "New note" else "Edit title & category") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickTopics.forEach { cat ->
                        FilterChip(
                            selected = topic.equals(cat, ignoreCase = true),
                            onClick = { topic = cat },
                            label = { Text(cat.removePrefix("User "), style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                OutlinedTextField(
                    value = topic,
                    onValueChange = { topic = it },
                    label = { Text("Category / Topic") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Project or Note Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(topic.trim().ifBlank { "User Projects" }, title.trim()) },
                enabled = title.isNotBlank() && topic.isNotBlank()
            ) { Text(if (isNew) "Next" else "Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun KbEntryDialog(
    entry: KbEntryEntity?,
    relations: List<RelationEntity> = emptyList(),
    onDeleteRelation: (String) -> Unit = {},
    onRename: ((newTitle: String, newTopic: String) -> Unit)? = null,
    onDismiss: () -> Unit,
    onSave: (topic: String, title: String, content: String, pinned: Boolean) -> Unit
) {
    var topic by rememberSaveable { mutableStateOf(entry?.topic?.ifBlank { "User Projects" } ?: "User Projects") }
    var title by rememberSaveable { mutableStateOf(entry?.title ?: "") }
    var content by rememberSaveable { mutableStateOf(entry?.content ?: "") }
    var pinned by remember { mutableStateOf(entry?.pinned ?: false) }
    var showDetailsEditor by remember { mutableStateOf(false) }

    val ctx = androidx.compose.ui.platform.LocalContext.current
    val imgPath = remember(entry?.data) {
        if (!entry?.data.isNullOrBlank()) {
            runCatching { org.json.JSONObject(entry!!.data).optString("imagePath", "") }.getOrDefault("")
        } else ""
    }
    val imgFile = remember(imgPath) { if (imgPath.isNotBlank()) java.io.File(imgPath) else null }
    val hasImage = imgFile != null && imgFile.exists()

    val pdfPath = remember(content, entry?.data) {
        var p = ""
        if (!entry?.data.isNullOrBlank()) {
            p = runCatching { org.json.JSONObject(entry!!.data).optString("pdfPath", "") }.getOrDefault("")
        }
        if (p.isBlank()) {
            val pdfLine = content.lines().firstOrNull { it.contains("Estimate PDF", ignoreCase = true) || it.startsWith("PDF:", ignoreCase = true) }
            if (pdfLine != null) {
                p = pdfLine.substringAfter(":").trim().removePrefix("**").removeSuffix("**").trim()
            }
        }
        p
    }
    val pdfFile = remember(pdfPath) { if (pdfPath.isNotBlank()) java.io.File(pdfPath) else null }
    val hasPdf = pdfFile != null && pdfFile.exists()

    val touching = remember(entry, relations) {
        if (entry == null) emptyList()
        else relations.filter { r ->
            r.fromName.equals(entry.title, ignoreCase = true) || r.toName.equals(entry.title, ignoreCase = true)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 6.dp,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.85f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 18.dp, vertical = 14.dp)
            ) {
                // Header: plain text title + small category label + discreet pen icon on the right
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = title.ifBlank { "Untitled" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = topic.removePrefix("User "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { showDetailsEditor = true },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = "Edit title and category",
                            tint = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                // Main focus: note text fills available vertical space
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    placeholder = { Text("Write note (Markdown supported)...") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )

                // Optional attachments & connections in a compact, bounded area below the text
                if (hasImage || hasPdf || touching.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 170.dp)
                            .padding(top = 8.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (hasImage && imgFile != null) {
                            AsyncImage(
                                model = imgFile,
                                contentDescription = "Attached project photo",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 130.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Crop
                            )
                        }
                        if (hasPdf && pdfFile != null) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        try {
                                            val uri = androidx.core.content.FileProvider.getUriForFile(
                                                ctx,
                                                "${ctx.packageName}.fileprovider",
                                                pdfFile
                                            )
                                            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                                setDataAndType(uri, "application/pdf")
                                                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                            ctx.startActivity(intent)
                                        } catch (_: Exception) {}
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("📄", fontSize = 18.sp)
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "View Estimate PDF",
                                            fontWeight = FontWeight.SemiBold,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Text(
                                            pdfFile.name,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                                        )
                                    }
                                    Icon(
                                        Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = "Open PDF",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                        if (touching.isNotEmpty()) {
                            Text(
                                "Connections",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            touching.forEach { r ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    val relDisplay = r.rel.replace('_', ' ')
                                    val secretTag = if (r.secret) " (secret)" else ""
                                    Text(
                                        "${r.fromName} — $relDisplay → ${r.toName}$secretTag",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { onDeleteRelation(r.id) },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Delete,
                                            contentDescription = "Delete relation",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom bar: Pin toggle on the same row as Cancel & Save
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { pinned = !pinned }
                    ) {
                        Text(
                            "Pin to chats",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(6.dp))
                        Switch(
                            checked = pinned,
                            onCheckedChange = { pinned = it }
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(Modifier.width(4.dp))
                    Button(
                        onClick = { onSave(topic, title, content, pinned) },
                        enabled = title.isNotBlank() && content.isNotBlank()
                    ) { Text("Save") }
                }
            }
        }
    }

    if (showDetailsEditor) {
        KbNoteDetailsDialog(
            initialTopic = topic,
            initialTitle = title,
            isNew = false,
            onDismiss = { showDetailsEditor = false },
            onConfirm = { newTopic, newTitle ->
                topic = newTopic
                title = newTitle
                showDetailsEditor = false
                if (entry != null && entry.id.isNotBlank()) {
                    onRename?.invoke(newTitle, newTopic)
                }
            }
        )
    }
}

@Composable
fun KbProposalDialog(vm: ChatViewModel) {
    vm.pendingKbProposal?.let { proposal ->
        var topic by remember(proposal) { mutableStateOf(proposal.topic) }
        var title by remember(proposal) { mutableStateOf(proposal.title) }
        var content by remember(proposal) { mutableStateOf(proposal.content) }

        AlertDialog(
            onDismissRequest = { },
            title = {
                Text(if (proposal.isEdit) "Update this note?" else "Save to knowledge base?")
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (proposal.isEdit && proposal.oldContent != null) {
                        Text(
                            "Current note:",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            proposal.oldContent,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                        Text(
                            "Proposed change:",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    OutlinedTextField(
                        value = topic,
                        onValueChange = { topic = it },
                        label = { Text("Topic") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = content,
                        onValueChange = { content = it },
                        label = { Text("Note") },
                        minLines = 3,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.resolveKbProposal(KbDecision(true, topic, title, content))
                    },
                    enabled = title.isNotBlank() && content.isNotBlank()
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        vm.resolveKbProposal(KbDecision(false, "", "", ""))
                    }
                ) { Text("Don't save") }
            }
        )
    }
}
