@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.dmgallery.campfire.estimator.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dmgallery.campfire.estimator.*

/**
 * Confirm Screen — Sits between NewEstimateScreen and the questions.
 *
 * Shows the extracted [JobSpec] in plain English: "Shower unit — Replace — supplied by Client".
 * Tapping chips cycles action (REPLACE -> KEEP -> REMOVE -> NEW -> REPAIR)
 * or supplier (CLIENT -> CONTRACTOR -> UNKNOWN).
 * Allows editing quantities with provenance source badges.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpecConfirmScreen(
    initialSpec: JobSpec,
    errorBanner: String? = null,
    onBack: () -> Unit,
    onConfirm: (JobSpec) -> Unit
) {
    var items by remember(initialSpec) { mutableStateOf(initialSpec.items) }
    var exclusions by remember(initialSpec) { mutableStateOf(initialSpec.exclusions) }
    var roomLength by remember(initialSpec) { mutableStateOf(initialSpec.roomLengthFt?.toString() ?: "") }
    var roomWidth by remember(initialSpec) { mutableStateOf(initialSpec.roomWidthFt?.toString() ?: "") }
    var showAddDialog by remember { mutableStateOf(false) }

    fun cycleAction(action: WorkAction?): WorkAction {
        return when (action) {
            WorkAction.REPLACE -> WorkAction.KEEP
            WorkAction.KEEP -> WorkAction.REMOVE
            WorkAction.REMOVE -> WorkAction.NEW
            WorkAction.NEW -> WorkAction.REPAIR
            WorkAction.REPAIR, null -> WorkAction.REPLACE
        }
    }

    fun cycleSupplier(supplier: Supplier): Supplier {
        return when (supplier) {
            Supplier.CLIENT -> Supplier.CONTRACTOR
            Supplier.CONTRACTOR -> Supplier.UNKNOWN
            Supplier.UNKNOWN -> Supplier.CLIENT
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Here's what I understood",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 4.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = { showAddDialog = true },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add item")
                    }
                    Button(
                        onClick = {
                            val confirmedSpec = JobSpec(
                                items = items,
                                exclusions = exclusions,
                                roomLengthFt = roomLength.toDoubleOrNull(),
                                roomWidthFt = roomWidth.toDoubleOrNull(),
                                ceilingFt = initialSpec.ceilingFt,
                                raw = initialSpec.raw
                            )
                            onConfirm(confirmedSpec)
                        },
                        modifier = Modifier.weight(1.2f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Looks right", fontWeight = FontWeight.Bold)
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!errorBanner.isNullOrBlank()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = errorBanner,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            item {
                Text(
                    text = "Tap any chip to adjust action or supplier. We'll only ask questions about what's missing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }

            itemsIndexed(items) { index, item ->
                WorkItemCard(
                    item = item,
                    onActionCycle = {
                        val next = cycleAction(item.action)
                        items = items.toMutableList().also { it[index] = item.copy(action = next) }
                    },
                    onSupplierCycle = {
                        val next = cycleSupplier(item.supplier)
                        items = items.toMutableList().also { it[index] = item.copy(supplier = next) }
                    },
                    onQtyChange = { newQty ->
                        items = items.toMutableList().also { it[index] = item.copy(qty = newQty) }
                    },
                    onDelete = {
                        items = items.toMutableList().also { it.removeAt(index) }
                    }
                )
            }

            item {
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showAddDialog) {
        AddItemDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { newItem ->
                items = items + newItem
                showAddDialog = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkItemCard(
    item: WorkItem,
    onActionCycle: () -> Unit,
    onSupplierCycle: () -> Unit,
    onQtyChange: (Double?) -> Unit,
    onDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.label.ifBlank { item.key },
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (item.note.isNotBlank()) {
                        Text(
                            text = item.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Trade chip if present
                if (item.trade.isNotBlank()) {
                    SuggestionChip(
                        onClick = {},
                        label = {
                            Text(
                                Phases.display(item.trade),
                                fontSize = 11.sp
                            )
                        },
                        modifier = Modifier.height(28.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                }

                // Source badge
                SuggestionChip(
                    onClick = {},
                    label = {
                        Text(
                            item.source.name.lowercase().replaceFirstChar { it.uppercase() },
                            fontSize = 11.sp
                        )
                    },
                    modifier = Modifier.height(28.dp)
                )

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(32.dp).padding(start = 4.dp)
                ) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "Delete",
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Action & Supplier Chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Action chip
                val actionLabel = item.action?.name ?: "Action: Auto"
                FilterChip(
                    selected = item.action != null,
                    onClick = onActionCycle,
                    label = { Text(actionLabel, fontSize = 12.sp) }
                )

                // Supplier chip
                val supplierLabel = when (item.supplier) {
                    Supplier.CLIENT -> "Client supplies"
                    Supplier.CONTRACTOR -> "Contractor supplies"
                    Supplier.UNKNOWN -> "Supplier: Auto"
                }
                FilterChip(
                    selected = item.supplier != Supplier.UNKNOWN,
                    onClick = onSupplierCycle,
                    label = { Text(supplierLabel, fontSize = 12.sp) }
                )
            }

            // Qty input if relevant
            if (item.unit.isNotBlank() || item.qty != null) {
                Spacer(Modifier.height(8.dp))
                var qtyText by remember(item.qty) { mutableStateOf(item.qty?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() } ?: "") }
                OutlinedTextField(
                    value = qtyText,
                    onValueChange = {
                        qtyText = it
                        onQtyChange(it.toDoubleOrNull())
                    },
                    label = { Text("Quantity (${item.unit.ifBlank { "units" }})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().height(56.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddItemDialog(
    onDismiss: () -> Unit,
    onAdd: (WorkItem) -> Unit
) {
    var label by remember { mutableStateOf("") }
    var selectedTrade by remember { mutableStateOf(Phases.ORDER.firstOrNull() ?: Phases.PLUMBING) }
    var tradeExpanded by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf(WorkAction.REPLACE) }
    var supplier by remember { mutableStateOf(Supplier.CONTRACTOR) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Scope Item") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Item name") },
                    placeholder = { Text("e.g. Shower mixing valve") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                ExposedDropdownMenuBox(
                    expanded = tradeExpanded,
                    onExpandedChange = { tradeExpanded = !tradeExpanded },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = Phases.display(selectedTrade),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Trade") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = tradeExpanded) },
                        modifier = Modifier
                            .menuAnchor()
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = tradeExpanded,
                        onDismissRequest = { tradeExpanded = false }
                    ) {
                        Phases.ORDER.forEach { trade ->
                            DropdownMenuItem(
                                text = { Text(Phases.display(trade)) },
                                onClick = {
                                    selectedTrade = trade
                                    tradeExpanded = false
                                }
                            )
                        }
                    }
                }

                Text("Action:", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WorkAction.values().forEach { act ->
                        FilterChip(
                            selected = action == act,
                            onClick = { action = act },
                            label = {
                                Text(
                                    act.name.lowercase().replaceFirstChar { it.uppercase() },
                                    fontSize = 11.sp
                                )
                            }
                        )
                    }
                }

                Text("Supplier:", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Supplier.values().forEach { sup ->
                        val text = when (sup) {
                            Supplier.CONTRACTOR -> "Contractor"
                            Supplier.CLIENT -> "Client"
                            Supplier.UNKNOWN -> "Unknown"
                        }
                        FilterChip(
                            selected = supplier == sup,
                            onClick = { supplier = sup },
                            label = { Text(text, fontSize = 11.sp) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val key = JobSpec.keyFor(label.trim(), selectedTrade)
                    onAdd(
                        WorkItem(
                            key = key,
                            label = label.trim(),
                            trade = selectedTrade,
                            action = action,
                            supplier = supplier,
                            source = Source.DEFAULT
                        )
                    )
                },
                enabled = label.isNotBlank()
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
