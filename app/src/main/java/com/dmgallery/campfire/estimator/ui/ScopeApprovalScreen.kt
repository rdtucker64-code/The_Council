@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.dmgallery.campfire.estimator.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dmgallery.campfire.estimator.*
import java.util.UUID

/**
 * SCOPE APPROVAL SCREEN
 * ─────────────────────────────────────────────────────────────────────────────
 * Shows the detailed Scope of Work (SOW) structured as sequential project
 * workflow phases and bulletized action items.
 *
 * Allows the user to:
 *  - Include / exclude phases or individual tasks.
 *  - Edit task descriptions, trades, quantities, units, and notes.
 *  - Add new tasks to any phase or add custom phases.
 *  - Finalize & approve the scope before any project cost is calculated.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScopeApprovalScreen(
    workflow: ScopeWorkflow,
    onWorkflowChanged: (ScopeWorkflow) -> Unit,
    onApprove: (ScopeWorkflow) -> Unit,
    onBack: () -> Unit
) {
    var phases by remember(workflow) { mutableStateOf(workflow.phases) }
    var removedItems by remember(workflow) { mutableStateOf(workflow.removedItems) }
    var editingItemTarget by remember { mutableStateOf<Pair<String, ScopeTaskItem>?>(null) } // (phaseId, item)
    var addingItemToPhaseId by remember { mutableStateOf<String?>(null) }
    var showAddPhaseDialog by remember { mutableStateOf(false) }

    fun notifyChanged(updatedPhases: List<WorkflowPhase>, updatedRemoved: List<String> = removedItems) {
        phases = updatedPhases
        removedItems = updatedRemoved
        val updatedWorkflow = workflow.copy(phases = updatedPhases, removedItems = updatedRemoved)
        onWorkflowChanged(updatedWorkflow)
    }

    val activeCount = phases.filter { it.isIncluded }.sumOf { p -> p.items.count { it.isIncluded } }
    val totalPhases = phases.count { it.isIncluded }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            workflow.projectName.ifBlank { "Project Scope" },
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                        Text(
                            "FINALIZE SCOPE OF WORK",
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.sp,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 6.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "$totalPhases Phases • $activeCount Tasks",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Spacer(Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onBack,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("DISCARD")
                        }

                        Button(
                            onClick = {
                                val finalized = workflow.copy(phases = phases, removedItems = removedItems)
                                onApprove(finalized)
                            },
                            enabled = activeCount > 0,
                            modifier = Modifier.weight(2f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("APPROVE SCOPE & BUILD COST", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp)
        ) {
            // Project Name & Scope Header
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            "PROJECT",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            workflow.projectName.ifBlank { "New Project" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (workflow.brief.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                workflow.brief,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (phases.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                "AI Model Required",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "An AI model is required to automatically draft project phases from your brief. Please ensure an AI model is loaded, or tap '+ Add Phase' below to build your scope manually.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            // Informational banner explaining the Scope-First process
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            Icons.Default.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                "Project Workflow & Execution Phases",
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Review and customize the workflow phases and action items below. " +
                                    "Once finalized, the estimator will calculate material and labor costs directly " +
                                    "off each approved item.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Phase cards
            itemsIndexed(items = phases, key = { index, p -> "${p.id}_$index" }) { index, phase ->
                PhaseCard(
                    phase = phase,
                    onTogglePhase = { included ->
                        val updated = phases.mapIndexed { i, it ->
                            if (i == index) it.copy(isIncluded = included) else it
                        }
                        notifyChanged(updated)
                    },
                    onToggleTask = { taskId, included ->
                        val updated = phases.mapIndexed { i, p ->
                            if (i == index) {
                                p.copy(items = p.items.map { if (it.id == taskId) it.copy(isIncluded = included) else it })
                            } else p
                        }
                        notifyChanged(updated)
                    },
                    onEditTask = { item ->
                        editingItemTarget = Pair(phase.id, item)
                    },
                    onDeleteTask = { taskId ->
                        val deletedDesc = phases.getOrNull(index)?.items?.firstOrNull { it.id == taskId }?.description
                        val updated = phases.mapIndexed { i, p ->
                            if (i == index) {
                                p.copy(items = p.items.filter { it.id != taskId })
                            } else p
                        }
                        val updatedRemoved = if (!deletedDesc.isNullOrBlank()) {
                            (removedItems + deletedDesc).distinct()
                        } else {
                            removedItems
                        }
                        notifyChanged(updated, updatedRemoved)
                    },
                    onAddTask = {
                        addingItemToPhaseId = phase.id
                    }
                )
            }

            // Add custom phase button
            item {
                OutlinedButton(
                    onClick = { showAddPhaseDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("+ Add Project Phase", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    // Edit task dialog
    if (editingItemTarget != null) {
        val (phaseId, item) = editingItemTarget!!
        EditTaskDialog(
            item = item,
            onDismiss = { editingItemTarget = null },
            onSave = { updatedItem ->
                val updated = phases.map { p ->
                    if (p.id == phaseId) {
                        p.copy(items = p.items.map { if (it.id == updatedItem.id) updatedItem else it })
                    } else p
                }
                notifyChanged(updated)
                editingItemTarget = null
            }
        )
    }

    // Add task dialog
    if (addingItemToPhaseId != null) {
        val phaseId = addingItemToPhaseId!!
        EditTaskDialog(
            item = ScopeTaskItem(
                phaseId = phaseId,
                description = "",
                trade = phaseId,
                qty = 1.0,
                unit = "lot"
            ),
            isNew = true,
            onDismiss = { addingItemToPhaseId = null },
            onSave = { newItem ->
                val updated = phases.map { p ->
                    if (p.id == phaseId) {
                        p.copy(items = p.items + newItem)
                    } else p
                }
                notifyChanged(updated)
                addingItemToPhaseId = null
            }
        )
    }

    // Add phase dialog
    if (showAddPhaseDialog) {
        AddPhaseDialog(
            onDismiss = { showAddPhaseDialog = false },
            onAdd = { phaseId, phaseName ->
                val nextOrder = (phases.maxOfOrNull { it.order } ?: 0) + 1
                val newPhase = WorkflowPhase(
                    id = phaseId,
                    name = phaseName,
                    order = nextOrder,
                    isIncluded = true,
                    items = emptyList()
                )
                notifyChanged(phases + newPhase)
                showAddPhaseDialog = false
            }
        )
    }
}

@Composable
private fun PhaseCard(
    phase: WorkflowPhase,
    onTogglePhase: (Boolean) -> Unit,
    onToggleTask: (String, Boolean) -> Unit,
    onEditTask: (ScopeTaskItem) -> Unit,
    onDeleteTask: (String) -> Unit,
    onAddTask: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            1.dp,
            if (phase.isIncluded) MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f)
        ),
        colors = CardDefaults.cardColors(
            containerColor = if (phase.isIncluded) MaterialTheme.colorScheme.surface
            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Phase Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = if (phase.isIncluded) 0.15f else 0.05f)
                    ) {
                        Text(
                            "${phase.order}",
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Spacer(Modifier.width(10.dp))

                    Column {
                        val displayName = if (phase.name.isBlank() || phase.name.equals(phase.id, ignoreCase = true) || phase.name.length > 35) {
                            Phases.display(phase.id)
                        } else {
                            Phases.display(phase.id, phase.name)
                        }
                        Text(
                            displayName,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (phase.isIncluded) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                        )
                        Text(
                            "${phase.items.count { it.isIncluded }} of ${phase.items.size} tasks active",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Switch(
                    checked = phase.isIncluded,
                    onCheckedChange = onTogglePhase
                )
            }

            if (phase.isIncluded) {
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                Spacer(Modifier.height(8.dp))

                if (phase.items.isEmpty()) {
                    Text(
                        "No tasks added to this phase yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        phase.items.forEach { item ->
                            TaskRow(
                                item = item,
                                onToggle = { onToggleTask(item.id, it) },
                                onEdit = { onEditTask(item) },
                                onDelete = { onDeleteTask(item.id) }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                TextButton(
                    onClick = onAddTask,
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add Task", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun TaskRow(
    item: ScopeTaskItem,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (item.isIncluded) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.15f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = item.isIncluded,
                onCheckedChange = onToggle,
                modifier = Modifier.size(24.dp)
            )

            Spacer(Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    item.description,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (item.isIncluded) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                )

                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (item.trade.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                        ) {
                            Text(
                                item.trade.uppercase(),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }

                    if (ScopeCostCalculator.taskNeedsDimension(item, item.phaseId)) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f)
                        ) {
                            Text(
                                if (item.qtySource == QtySource.DEFAULT && item.qty > 0.0) {
                                    "⚠ Default: ${if (item.qty % 1.0 == 0.0) item.qty.toInt() else item.qty} ${item.unit}"
                                } else {
                                    "⚠ Needs measurement"
                                },
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    } else if (item.qty > 0.0) {
                        Text(
                            "${if (item.qty % 1.0 == 0.0) item.qty.toInt().toString() else item.qty.toString()} ${item.unit}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (item.notes.isNotBlank()) {
                        val isForgotten = item.notes.contains("commonly forgotten", ignoreCase = true)
                        if (isForgotten) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                            ) {
                                Text(
                                    "Added: commonly forgotten",
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        } else {
                            Text(
                                "• ${item.notes}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Default.Edit,
                    contentDescription = "Edit task",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }

            IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "Delete task",
                    tint = MaterialTheme.colorScheme.error.copy(alpha = 0.7f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun EditTaskDialog(
    item: ScopeTaskItem,
    isNew: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (ScopeTaskItem) -> Unit
) {
    var description by remember { mutableStateOf(item.description) }
    var trade by remember { mutableStateOf(item.trade) }
    var qtyStr by remember { mutableStateOf(item.qty.toString()) }
    var unit by remember { mutableStateOf(item.unit) }
    var notes by remember { mutableStateOf(item.notes) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "Add Work Task" else "Edit Work Task") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Task Description") },
                    placeholder = { Text("e.g. Relocate shower drain 18 inches") },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qtyStr,
                        onValueChange = { qtyStr = it },
                        label = { Text("Qty") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = unit,
                        onValueChange = { unit = it },
                        label = { Text("Unit") },
                        placeholder = { Text("ea, lf, lot") },
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = trade,
                    onValueChange = { trade = it },
                    label = { Text("Trade") },
                    placeholder = { Text("plumbing, carpentry, etc.") },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes / Specifications (Optional)") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsedQty = qtyStr.toDoubleOrNull()
                    val hasQty = parsedQty != null && parsedQty > 0.0
                    onSave(
                        item.copy(
                            description = description.trim(),
                            trade = trade.trim().lowercase(),
                            qty = parsedQty ?: 0.0,
                            qtyKnown = hasQty,
                            qtySource = if (hasQty) QtySource.MEASURED else QtySource.UNKNOWN,
                            unit = unit.trim().ifBlank { "lot" },
                            notes = notes.trim()
                        )
                    )
                },
                enabled = description.isNotBlank()
            ) {
                Text(if (isNew) "Add Task" else "Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun AddPhaseDialog(
    onDismiss: () -> Unit,
    onAdd: (phaseId: String, phaseName: String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    val phases = Phases.ORDER

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Construction Phase") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Phase Name") },
                    placeholder = { Text("e.g. Masonry, Landscaping, Framing") },
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    "Quick Pick Standard Phases:",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val quickPicks = listOf(Phases.FRAMING, Phases.PLUMBING, Phases.ELECTRICAL, Phases.DRYWALL, Phases.PAINT)
                    quickPicks.forEach { p ->
                        AssistChip(
                            onClick = { name = Phases.display(p) },
                            label = { Text(Phases.display(p), style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val id = name.lowercase().trim().replace(" ", "_").replace("&", "")
                    onAdd(id, name.trim())
                },
                enabled = name.isNotBlank()
            ) {
                Text("Add Phase")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
