package com.dmgallery.campfire.nudge.ui

import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dmgallery.campfire.DatabaseProvider
import com.dmgallery.campfire.nudge.NudgeScheduler
import com.dmgallery.campfire.nudge.PersonalProjectEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonalProjectsScreen(
    highlightProjectId: String? = null,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { DatabaseProvider.get(context) }
    val projects by db.personalProjectDao().observeActive().collectAsState(initial = emptyList())

    var editing by remember { mutableStateOf<PersonalProjectEntity?>(null) }

    LaunchedEffect(highlightProjectId, projects) {
        if (highlightProjectId != null && editing == null) {
            projects.firstOrNull { it.id == highlightProjectId }?.let { editing = it }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Personal Projects", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        editing = PersonalProjectEntity(
                            id = UUID.randomUUID().toString(),
                            name = "",
                            note = "",
                            scheduleDow = 6, // Saturday
                            scheduleMinute = 18 * 60, // 6:00 PM
                            repeats = true,
                            scheduleEnabled = true,
                            createdAt = System.currentTimeMillis()
                        )
                    }) {
                        Icon(Icons.Default.Add, contentDescription = "New project")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (projects.isEmpty()) {
                Text(
                    "Add a personal project with an optional schedule and note (e.g. Saturday 18:00, CoreXY hot end mount).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            projects.forEach { proj ->
                Surface(
                    onClick = { editing = proj },
                    shape = RoundedCornerShape(0.dp),
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(proj.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            if (proj.note.isNotBlank()) {
                                Text(proj.note, style = MaterialTheme.typography.bodySmall)
                            }
                            val schedLabel = if (proj.scheduleEnabled && proj.scheduleMinute != null) {
                                "${dayLabel(proj.scheduleDow)} ${formatMin(proj.scheduleMinute)}" +
                                    if (proj.repeats) " (repeats)" else " (once)"
                            } else "No schedule"
                            Text(
                                schedLabel + if (proj.muted) " • Muted" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = {
                            scope.launch(Dispatchers.IO) {
                                NudgeScheduler.cancelProject(context, proj.id)
                                db.personalProjectDao().delete(proj.id)
                            }
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete")
                        }
                    }
                }
            }
        }
    }

    editing?.let { initial ->
        var name by remember(initial.id) { mutableStateOf(initial.name) }
        var note by remember(initial.id) { mutableStateOf(initial.note) }
        var schedEnabled by remember(initial.id) { mutableStateOf(initial.scheduleEnabled) }
        var dow by remember(initial.id) { mutableStateOf(initial.scheduleDow) }
        var minute by remember(initial.id) { mutableStateOf(initial.scheduleMinute ?: (18 * 60)) }
        var repeats by remember(initial.id) { mutableStateOf(initial.repeats) }
        var muted by remember(initial.id) { mutableStateOf(initial.muted) }

        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(if (initial.name.isBlank()) "New Project" else "Edit Project") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Project name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Note (e.g. CoreXY hot end mount)") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 2
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Schedule reminder")
                        Switch(checked = schedEnabled, onCheckedChange = { schedEnabled = it })
                    }
                    if (schedEnabled) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    dow = when (dow) {
                                        null -> 1
                                        7 -> null
                                        else -> dow!! + 1
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(0.dp)
                            ) { Text(dayLabel(dow)) }
                            OutlinedButton(
                                onClick = {
                                    TimePickerDialog(
                                        context,
                                        { _, h, m -> minute = h * 60 + m },
                                        minute / 60,
                                        minute % 60,
                                        true
                                    ).show()
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(0.dp)
                            ) { Text(formatMin(minute)) }
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Repeat")
                            Switch(checked = repeats, onCheckedChange = { repeats = it })
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Muted")
                        Switch(checked = muted, onCheckedChange = { muted = it })
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val cleanName = name.trim()
                        if (cleanName.isNotEmpty()) {
                            val updated = initial.copy(
                                name = cleanName,
                                note = note.trim(),
                                scheduleEnabled = schedEnabled,
                                scheduleDow = dow,
                                scheduleMinute = minute,
                                repeats = repeats,
                                muted = muted,
                                snoozedUntil = 0L
                            )
                            scope.launch(Dispatchers.IO) {
                                db.personalProjectDao().upsert(updated)
                                NudgeScheduler.scheduleProject(context, updated)
                            }
                            editing = null
                        }
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editing = null }) { Text("Cancel") }
            }
        )
    }
}

private fun dayLabel(dow: Int?): String = when (dow) {
    1 -> "Mon"
    2 -> "Tue"
    3 -> "Wed"
    4 -> "Thu"
    5 -> "Fri"
    6 -> "Sat"
    7 -> "Sun"
    else -> "Daily"
}

private fun formatMin(min: Int): String = "%02d:%02d".format((min / 60).coerceIn(0, 23), (min % 60).coerceIn(0, 59))
