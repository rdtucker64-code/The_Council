package com.dmgallery.campfire.estimator.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.dmgallery.campfire.estimator.*
import com.dmgallery.campfire.estimator.DisplayMode
import com.dmgallery.campfire.estimator.pdf.ContractorProfileDialog
import com.dmgallery.campfire.estimator.pdf.EstimateCsvExporter
import com.dmgallery.campfire.estimator.pdf.EstimatePdfGenerator
import com.dmgallery.campfire.estimator.pdf.PdfShareHelper

/**
 * Project screen: estimate, scope checklist, actual-vs-quoted, photos.
 *
 * The scope sheet becomes a punch list — the same rows, now checkable — and the
 * estimate is editable in place, with change orders appended as new revisions so
 * the original quote is never overwritten.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectDetailScreen(
    project: ProjectEntity,
    estimates: List<EstimateEntity>,
    activeEstimateId: String?,
    lines: List<EstimateLineEntity>,
    fees: List<EstimateFeeEntity>,
    scopeItems: List<ScopeItemEntity>,
    photos: List<ProjectPhotoEntity>,
    actualMaterialCost: Double,
    receipts: List<ReceiptEntity> = emptyList(),
    onBack: () -> Unit,
    onToggleScopeItem: (ScopeItemEntity, Boolean) -> Unit,
    onEditScopeItem: (ScopeItemEntity) -> Unit,
    onAddScopeItem: (phase: String) -> Unit,
    onDeleteScopeItem: (ScopeItemEntity) -> Unit,
    onSelectEstimate: (String) -> Unit,
    onAddChangeOrder: () -> Unit,
    onEditEstimate: () -> Unit,
    onAddPhoto: (phase: String) -> Unit,
    onCompressPhotos: () -> Unit,
    onSetStatus: (String) -> Unit,
    onScanReceipt: () -> Unit = {},
    onDeleteReceipt: (String) -> Unit = {},
    onDeleteProject: () -> Unit = {}
) {
    val context = LocalContext.current
    var tab by remember { mutableStateOf(0) }
    var editingScope by remember { mutableStateOf<ScopeItemEntity?>(null) }
    var showProfileDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showExportPdfFormatDialog by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val activeEstimate = estimates.firstOrNull { it.id == activeEstimateId }
    val presentation = remember(lines, fees, activeEstimate) {
        EstimateMath.present(
            lines, fees,
            activeEstimate?.displayMode ?: DisplayMode.ITEMIZED,
            activeEstimate?.hideMarkup ?: true
        )
    }
    val doneCount = scopeItems.count { it.done }
    val quoteMaterials = presentation.totals.materials
    val variance = actualMaterialCost - quoteMaterials

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Project?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Are you sure you want to delete \"${project.name}\"? This will delete the project, estimates, lines, and attached photos. Any receipts will be kept safe and only untagged from this project.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteProject()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            project.name,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            project.address.ifBlank { project.priceRegion },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete Project", tint = MaterialTheme.colorScheme.error)
                    }
                    IconButton(onClick = { showProfileDialog = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Business Profile")
                    }
                    StatusChip(project.status)
                    Spacer(Modifier.width(8.dp))
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 12.dp) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Estimate") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Scope") })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Actuals") })
                Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("Photos") })
                Tab(selected = tab == 4, onClick = { tab = 4 }, text = { Text("Receipts (${receipts.size})") })
            }

            when (tab) {
                0 -> EstimateTab(
                    estimates = estimates,
                    activeEstimate = activeEstimate,
                    presentation = presentation,
                    onSelectEstimate = onSelectEstimate,
                    onAddChangeOrder = onAddChangeOrder,
                    onEditEstimate = onEditEstimate,
                    onExportPdf = { showExportPdfFormatDialog = true }
                )
                1 -> ScopeTab(
                    scopeItems = scopeItems,
                    doneCount = doneCount,
                    onToggle = onToggleScopeItem,
                    onEdit = { editingScope = it },
                    onAdd = onAddScopeItem,
                    onDelete = onDeleteScopeItem
                )
                2 -> ActualsTab(
                    quotedMaterials = quoteMaterials,
                    actualMaterialCost = actualMaterialCost,
                    grandTotal = presentation.totals.grandTotal,
                    variance = variance,
                    receiptsCount = receipts.size,
                    onOpenReceipts = { tab = 4 }
                )
                3 -> PhotosTab(
                    photos = photos,
                    onAddPhoto = onAddPhoto,
                    onCompress = onCompressPhotos,
                    compressed = project.compressed
                )
                4 -> ProjectReceiptsTab(
                    receipts = receipts,
                    onScanReceipt = onScanReceipt,
                    onDeleteReceipt = onDeleteReceipt
                )
            }
        }
    }

    if (showExportPdfFormatDialog) {
        AlertDialog(
            onDismissRequest = { showExportPdfFormatDialog = false },
            title = { Text("Export Customer PDF", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Pick Summary or Itemized for this PDF. You can come back right away and export the other format too.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = {
                            showExportPdfFormatDialog = false
                            activeEstimate?.let { est ->
                                val file = EstimatePdfGenerator(context).generate(
                                    project = project,
                                    estimate = est,
                                    lines = lines,
                                    fees = fees,
                                    scopeItems = scopeItems,
                                    displayMode = DisplayMode.PHASE_SUMMARY
                                )
                                PdfShareHelper.shareOrView(context, file, "Estimate Summary - ${project.name}")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Summary PDF (Materials + Labour per phase)", fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = {
                            showExportPdfFormatDialog = false
                            activeEstimate?.let { est ->
                                val file = EstimatePdfGenerator(context).generate(
                                    project = project,
                                    estimate = est,
                                    lines = lines,
                                    fees = fees,
                                    scopeItems = scopeItems,
                                    displayMode = DisplayMode.ITEMIZED
                                )
                                PdfShareHelper.shareOrView(context, file, "Estimate Itemized - ${project.name}")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Itemized PDF (Full lines & incidentals)", fontWeight = FontWeight.Bold)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showExportPdfFormatDialog = false }) { Text("Cancel") }
            }
        )
    }

    editingScope?.let { item ->
        ScopeItemEditDialog(
            item = item,
            onDismiss = { editingScope = null },
            onSave = { updated ->
                onEditScopeItem(updated)
                editingScope = null
            }
        )
    }

    if (showProfileDialog) {
        ContractorProfileDialog(onDismiss = { showProfileDialog = false })
    }
}

/**
 * Scope item editor + note field.
 *
 * Checkbox tapping stays fast (complete on site, one thumb), while editing the
 * wording or adding a note is deliberate. The note field matters because scope
 * changes are usually "customer asked for X" — losing that context is how a
 * change order argument starts.
 */
@Composable
private fun ScopeItemEditDialog(
    item: ScopeItemEntity,
    onDismiss: () -> Unit,
    onSave: (ScopeItemEntity) -> Unit
) {
    var description by remember { mutableStateOf(item.description) }
    var qty by remember { mutableStateOf(if (item.qty > 0.0) trim(item.qty) else "") }
    var unit by remember { mutableStateOf(item.unit) }
    var notes by remember { mutableStateOf(item.notes) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Edit scope item", fontWeight = FontWeight.Bold)
                Text(
                    Phases.display(item.phase),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qty,
                        onValueChange = { qty = it },
                        label = { Text("Qty") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = unit,
                        onValueChange = { unit = it },
                        label = { Text("Unit") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Note (why it changed, who asked)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                if (item.origin == "generated") {
                    Text(
                        "Originally generated. Editing it marks nothing automatically — " +
                            "the estimate is unchanged.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    item.copy(
                        description = description,
                        qty = qty.toDoubleOrNull() ?: item.qty,
                        unit = unit,
                        notes = notes
                    )
                )
            }) { Text("SAVE") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("CANCEL") } }
    )
}

private fun trim(d: Double): String =
    if (d == d.toLong().toDouble()) d.toLong().toString() else d.toString()

// ─── Estimate tab ────────────────────────────────────────────────────────────

@Composable
private fun EstimateTab(
    estimates: List<EstimateEntity>,
    activeEstimate: EstimateEntity?,
    presentation: EstimateMath.QuotePresentation,
    onSelectEstimate: (String) -> Unit,
    onAddChangeOrder: () -> Unit,
    onEditEstimate: () -> Unit,
    onExportPdf: () -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (estimates.size > 1) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    )
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("REVISIONS", fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelLarge)
                        estimates.forEach { e ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable { onSelectEstimate(e.id) }
                                    .padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "${e.title} (rev ${e.revision})",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (e.id == activeEstimate?.id) FontWeight.Bold
                                    else FontWeight.Normal
                                )
                                Text(
                                    Money.fmt(e.grandTotal),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (e.id == activeEstimate?.id) FontWeight.Bold
                                    else FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = onEditEstimate, modifier = Modifier.weight(1f)) {
                    Text("EDIT QUOTE")
                }
                Button(
                    onClick = onExportPdf,
                    modifier = Modifier.weight(1.3f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("EXPORT PDF")
                }
                OutlinedButton(
                    onClick = onAddChangeOrder,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("CHANGE")
                }
            }
        }

        itemsIndexed(items = presentation.phases, key = { index, phase -> "${phase.phase}_$index" }) { _, phase ->
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            phase.label.uppercase(),
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleSmall,
                            letterSpacing = 0.5.sp
                        )
                        Text(
                            Money.fmt(phase.materials + phase.labor),
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    if (presentation.showItemizedLines) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            phase.lines.forEach { l ->
                                EstimateDetailLineRow(l)
                            }
                        }
                    } else {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Materials", style = MaterialTheme.typography.bodyMedium)
                            Text(Money.fmt(phase.materials), style = MaterialTheme.typography.bodyMedium)
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Labor", style = MaterialTheme.typography.bodyMedium)
                            Text(Money.fmt(phase.labor), style = MaterialTheme.typography.bodyMedium)
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    Spacer(Modifier.height(8.dp))

                    // Subtotal Bar matching SimplyWise
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Materials ${Money.fmt(phase.materials)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Labor ${Money.fmt(phase.labor)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Total ${Money.fmt(phase.materials + phase.labor)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("TOTALS", fontWeight = FontWeight.ExtraBold,
                        style = MaterialTheme.typography.labelLarge)
                    SumRow("Materials", presentation.totals.materials)
                    SumRow("Labour", presentation.totals.labor)
                    presentation.feesAsShown.forEach { SumRow(it.label, it.amount) }
                    if (presentation.rolledUpHiddenFees > 0.0) {
                        SumRow("Other costs & fees", presentation.rolledUpHiddenFees)
                    }
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Grand total", fontWeight = FontWeight.ExtraBold)
                        Text(
                            Money.fmt(presentation.totals.grandTotal),
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EstimateDetailLineRow(line: EstimateLineEntity) {
    val isLabor = line.trade.contains("labor", ignoreCase = true) ||
            line.description.contains("labor", ignoreCase = true) ||
            line.unit.equals("hrs", ignoreCase = true) ||
            line.laborUnitCost > 0.0

    val iconText = if (isLabor) "🔨" else scopeItemIcon(line.description, line.trade, line.unit)
    val badgeBg = if (isLabor) Color(0xFFFFE8D6) else Color(0xFFFFF0D6)

    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                LineNamer.clean(line.description),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(2.dp))
            val detail = when {
                line.laborUnitCost > 0.0 && line.unit.equals("hrs", ignoreCase = true) ->
                    "${trim(line.qty)} HRS × ${Money.fmt(line.laborUnitCost)}"
                line.qty > 0.0 && (line.materialUnitCost + line.laborUnitCost) > 0.0 ->
                    "${trim(line.qty)} ${line.unit.uppercase()} × ${Money.fmt(line.materialUnitCost + line.laborUnitCost)}"
                line.qty > 0.0 ->
                    "${trim(line.qty)} ${line.unit.uppercase()}"
                else -> ""
            }
            if (detail.isNotBlank()) {
                Text(
                    detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.width(8.dp))

        // Badge icon
        Box(
            modifier = Modifier
                .size(26.dp)
                .background(badgeBg, RoundedCornerShape(13.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(iconText, fontSize = 12.sp)
        }

        Spacer(Modifier.width(8.dp))

        Text(
            Money.fmt(line.lineTotal),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun SumRow(label: String, amount: Double) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        Text(Money.fmt(amount), style = MaterialTheme.typography.bodySmall)
    }
}

// ─── Scope tab ───────────────────────────────────────────────────────────────

@Composable
private fun ScopeTab(
    scopeItems: List<ScopeItemEntity>,
    doneCount: Int,
    onToggle: (ScopeItemEntity, Boolean) -> Unit,
    onEdit: (ScopeItemEntity) -> Unit,
    onAdd: (phase: String) -> Unit,
    onDelete: (ScopeItemEntity) -> Unit
) {
    val byPhase = remember(scopeItems) {
        scopeItems.groupBy { it.phase }.toSortedMap(compareBy { Phases.index(it) })
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Overall Completion Card
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                )
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "PROJECT SCOPE COMPLETION",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelLarge,
                            letterSpacing = 0.5.sp
                        )
                        Text(
                            "$doneCount / ${scopeItems.size} items",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = {
                            if (scopeItems.isEmpty()) 0f
                            else doneCount.toFloat() / scopeItems.size
                        },
                        modifier = Modifier.fillMaxWidth().height(8.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                }
            }
        }

        // Each Phase as a Grouped Card
        byPhase.forEach { (phase, items) ->
            item(key = "phase_card_$phase") {
                val phaseDone = items.count { it.done }
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    Phases.display(phase).uppercase(),
                                    fontWeight = FontWeight.ExtraBold,
                                    style = MaterialTheme.typography.titleSmall,
                                    letterSpacing = 0.5.sp
                                )
                                Text(
                                    "$phaseDone / ${items.size} tasks done",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onAdd(phase) }, modifier = Modifier.size(32.dp)) {
                                Icon(
                                    Icons.Default.Add,
                                    contentDescription = "Add scope item",
                                    modifier = Modifier.size(20.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        Spacer(Modifier.height(8.dp))

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items.forEach { item ->
                                ScopeRow(
                                    item = item,
                                    onToggle = { onToggle(item, it) },
                                    onEdit = { onEdit(item) },
                                    onDelete = { onDelete(item) }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (scopeItems.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text("📋", fontSize = 32.sp)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "No scope items yet",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Save an estimate or tap + next to a phase to add work items.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ScopeRow(
    item: ScopeItemEntity,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val isLabor = item.trade.contains("labor", ignoreCase = true) ||
            item.description.contains("labor", ignoreCase = true) ||
            item.unit.equals("hrs", ignoreCase = true)
    val icon = scopeItemIcon(item.description, item.trade, item.unit)
    val badgeBg = if (isLabor) Color(0xFFFFE8D6) else Color(0xFFFFF0D6)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (item.done)
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.15f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = item.done,
                onCheckedChange = onToggle,
                modifier = Modifier.size(32.dp)
            )

            Spacer(Modifier.width(8.dp))

            // Trade icon badge
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .background(badgeBg, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(icon, fontSize = 13.sp)
            }

            Spacer(Modifier.width(10.dp))

            Column(
                Modifier.weight(1f).clickable(onClick = onEdit)
            ) {
                Text(
                    item.description,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (item.done) FontWeight.Normal else FontWeight.SemiBold,
                    textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None,
                    color = if (item.done)
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    else MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (item.qty > 0.0) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        ) {
                            Text(
                                "${trim(item.qty)} ${item.unit.uppercase()}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (item.origin == "manual") {
                        Text(
                            "manual",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (item.notes.isNotBlank()) {
                        Text(
                            "📝 ${item.notes}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }

            IconButton(onClick = onEdit, modifier = Modifier.size(28.dp)) {
                Icon(
                    Icons.Default.Edit,
                    contentDescription = "Edit",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "Delete",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

private fun scopeItemIcon(description: String, trade: String, unit: String): String {
    val d = description.lowercase()
    val u = unit.uppercase()
    return when {
        u == "HRS" || d.contains("labor") || d.contains("labour") || trade.contains("labor") -> "🔨"
        d.contains("block") || d.contains("concrete") || d.contains("gravel") || d.contains("foundation") || d.contains("footing") -> "🧱"
        d.contains("hanger") || d.contains("tie") || d.contains("connector") || d.contains("screw") || d.contains("nail") || d.contains("fastener") || d.contains("hardware") || d.contains("anchor") || d.contains("bolt") -> "🧰"
        d.contains("lumber") || d.contains("timber") || d.contains("post") || d.contains("beam") || d.contains("rafter") || d.contains("ledger") || d.contains("plywood") || d.contains("sheathing") || d.contains("board") -> "🪵"
        d.contains("paint") || d.contains("primer") || d.contains("stain") -> "🎨"
        d.contains("roof") || d.contains("shingle") || d.contains("underlayment") -> "🏠"
        d.contains("drywall") || d.contains("sheetrock") -> "🪚"
        else -> "🛒"
    }
}

// ─── Actuals tab ─────────────────────────────────────────────────────────────

@Composable
private fun ActualsTab(
    quotedMaterials: Double,
    actualMaterialCost: Double,
    grandTotal: Double,
    variance: Double,
    receiptsCount: Int,
    onOpenReceipts: () -> Unit
) {
    val onTrack = variance <= 0.0
    val pct = if (quotedMaterials > 0.0) (actualMaterialCost / quotedMaterials * 100) else 0.0

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card {
                Column(Modifier.padding(16.dp)) {
                    Text("ACTUAL MATERIAL COST", fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        Money.fmt(actualMaterialCost),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (onTrack) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error
                    )
                    Text(
                        "from receipts tagged to this project",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(14.dp))
                    SumRow("Quoted materials", quotedMaterials)
                    SumRow("Actual materials", actualMaterialCost)
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            if (onTrack) "Under budget" else "Over budget",
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            Money.fmt(kotlin.math.abs(variance)),
                            fontWeight = FontWeight.ExtraBold,
                            color = if (onTrack) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.error
                        )
                    }
                    if (quotedMaterials > 0.0) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${String.format("%.0f", pct)}% of quoted materials spent",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                )
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text("Contract value", fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(Money.fmt(grandTotal),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Actuals only count receipts tagged to this project. Items you keep " +
                            "untagged stay out of every project total — that's deliberate, so a " +
                            "shared Home Depot run can be split accurately.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onOpenReceipts,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("VIEW PROJECT RECEIPTS ($receiptsCount)")
                    }
                }
            }
        }
    }
}

// ─── Project Receipts Tab ───────────────────────────────────────────────────

@Composable
private fun ProjectReceiptsTab(
    receipts: List<ReceiptEntity>,
    onScanReceipt: () -> Unit,
    onDeleteReceipt: (String) -> Unit = {}
) {
    var receiptToDelete by remember { mutableStateOf<ReceiptEntity?>(null) }

    if (receiptToDelete != null) {
        AlertDialog(
            onDismissRequest = { receiptToDelete = null },
            title = { Text("Delete Receipt?") },
            text = {
                Text(
                    "Are you sure you want to delete this receipt? " +
                    "This will remove saved items, price observations, and update actual costs on this project."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        receiptToDelete?.let { onDeleteReceipt(it.id) }
                        receiptToDelete = null
                    }
                ) {
                    Text("Confirm", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { receiptToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "PROJECT RECEIPTS",
                    fontWeight = FontWeight.ExtraBold,
                    style = MaterialTheme.typography.titleMedium,
                    letterSpacing = 1.sp
                )
                Button(
                    onClick = onScanReceipt,
                    shape = RoundedCornerShape(0.dp)
                ) {
                    Text("+ SCAN RECEIPT")
                }
            }
        }

        if (receipts.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            "No receipts tagged to this project yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Scan a receipt or tag existing receipt items to this project to track actual costs.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(items = receipts, key = { it.id }) { r ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    r.vendor.ifBlank { "Receipt" },
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                if (r.purchaseDate > 0) {
                                    Spacer(Modifier.height(4.dp))
                                    val dateStr = remember(r.purchaseDate) {
                                        java.text.SimpleDateFormat("MMM d, yyyy", java.util.Locale.US).format(java.util.Date(r.purchaseDate))
                                    }
                                    Text(
                                        dateStr,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Text(
                                Money.fmt(r.total),
                                fontWeight = FontWeight.ExtraBold,
                                style = MaterialTheme.typography.titleMedium
                            )
                            IconButton(onClick = { receiptToDelete = r }) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Delete Receipt",
                                    tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ─── Photos tab ──────────────────────────────────────────────────────────────

@Composable
private fun PhotosTab(
    photos: List<ProjectPhotoEntity>,
    onAddPhoto: (phase: String) -> Unit,
    onCompress: () -> Unit,
    compressed: Boolean
) {
    val totalBytes = photos.sumOf { it.currentBytes }
    var phasePicker by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { phasePicker = true },
                    modifier = Modifier.weight(1f),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("ADD PHOTO")
                }
                OutlinedButton(
                    onClick = onCompress,
                    enabled = !compressed && photos.isNotEmpty(),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (compressed) "COMPRESSED" else "COMPRESS")
                }
            }
        }

        item {
            Text(
                "${photos.size} photos · ${"%.1f".format(totalBytes / 1_048_576.0)} MB",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (photos.isEmpty()) {
            item {
                Text(
                    "Tag photos by phase as the job progresses. They stay on the project as " +
                        "reference after completion, and flagged ones are reusable for marketing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            val byPhase = photos.groupBy { it.phase.ifBlank { "untagged" } }
            byPhase.forEach { (phase, list) ->
                item(key = "ph_$phase") {
                    Text(
                        (if (phase == "untagged") "UNTAGGED" else Phases.display(phase).uppercase()),
                        fontWeight = FontWeight.ExtraBold,
                        style = MaterialTheme.typography.titleSmall,
                        letterSpacing = 1.sp,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                items(items = list, key = { it.id }) { photo ->
                    var fullScreen by remember { mutableStateOf(false) }
                    val file = remember(photo.filePath) { java.io.File(photo.filePath) }

                    Card(modifier = Modifier.fillMaxWidth().clickable { fullScreen = true }) {
                        Column(Modifier.padding(10.dp)) {
                            if (file.exists()) {
                                AsyncImage(
                                    model = file,
                                    contentDescription = photo.caption.ifBlank { "Project photo" },
                                    contentScale = ContentScale.FillWidth,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 220.dp)
                                )
                            } else {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(120.dp)
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "Image missing from storage",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            if (photo.caption.isNotBlank()) {
                                Text(photo.caption, style = MaterialTheme.typography.bodySmall)
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "${"%.2f".format(photo.currentBytes / 1_048_576.0)} MB" +
                                        if (photo.compressed) " · compressed" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (photo.usableForAds) {
                                    Text(
                                        "★ marketing",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }

                    if (fullScreen && file.exists()) {
                        Dialog(onDismissRequest = { fullScreen = false }) {
                            Surface(color = MaterialTheme.colorScheme.background) {
                                AsyncImage(
                                    model = file,
                                    contentDescription = photo.caption,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        fullScreen = false
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (phasePicker) {
        val phases = Phases.ORDER
        AlertDialog(
            onDismissRequest = { phasePicker = false },
            title = { Text("Tag photo to phase") },
            text = {
                LazyColumn {
                    items(items = phases) { p ->
                        Text(
                            Phases.display(p),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    phasePicker = false
                                    onAddPhoto(p)
                                }
                                .padding(vertical = 10.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { phasePicker = false }) { Text("CANCEL") }
            }
        )
    }
}
