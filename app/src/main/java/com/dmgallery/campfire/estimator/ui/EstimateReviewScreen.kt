@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.dmgallery.campfire.estimator.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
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
import com.dmgallery.campfire.estimator.DisplayMode
import com.dmgallery.campfire.estimator.EstimateMath.FeeRow
import com.dmgallery.campfire.estimator.EstimateMath.PresentedPhase

/**
 * Estimate Review Screen matching SimplyWise design.
 *
 * All items — materials, labor, markup, taxes, fees, and sections — are fully
 * editable, deletable, and expandable.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EstimateReviewScreen(
    projectName: String,
    initialClientName: String = "",
    initialClientAddress: String = "",
    lines: List<EstimateLineEntity>,
    fees: List<EstimateFeeEntity>,
    displayMode: String,
    hideMarkup: Boolean,
    gaps: List<String>,
    warnings: List<String>,
    onDisplayModeChange: (String) -> Unit,
    onHideMarkupChange: (Boolean) -> Unit,
    onEditLine: (EstimateLineEntity) -> Unit,
    onDeleteLine: (EstimateLineEntity) -> Unit,
    onAddLine: (phase: String) -> Unit,
    onEditFee: (EstimateFeeEntity) -> Unit,
    onDeleteFee: (EstimateFeeEntity) -> Unit = {},
    onAddFee: (kind: String, defaultLabel: String) -> Unit = { _, _ -> },
    onRenamePhase: (oldPhase: String, newName: String) -> Unit = { _, _ -> },
    onDeletePhase: (phase: String) -> Unit = {},
    onAddPhase: (phaseName: String) -> Unit = {},
    onExportPdf: (clientPhone: String) -> Unit = {},
    onApproveQuote: (clientName: String, clientPhone: String, clientAddress: String) -> Unit = { _, _, _ -> },
    onSave: () -> Unit = {},
    onDiscard: () -> Unit
) {
    val presentation = remember(lines.toList(), fees.toList(), displayMode, hideMarkup) {
        EstimateMath.present(lines.toList(), fees.toList(), displayMode, hideMarkup)
    }
    val resolvedFees = remember(lines.toList(), fees.toList()) {
        EstimateMath.resolveFees(fees.toList(), presentation.totals.materials, presentation.totals.labor)
    }

    var editingLine by remember { mutableStateOf<EstimateLineEntity?>(null) }
    var editingFee by remember { mutableStateOf<EstimateFeeEntity?>(null) }
    var creatingFeeKind by remember { mutableStateOf<String?>(null) }
    var renamingPhaseTarget by remember { mutableStateOf<PresentedPhase?>(null) }
    var addingNewPhase by remember { mutableStateOf(false) }
    var activeAiSuggestion by remember { mutableStateOf<String?>(null) }
    var showApproveDialog by remember { mutableStateOf(false) }
    var clientName by remember(initialClientName) { mutableStateOf(initialClientName) }
    var clientPhone by remember { mutableStateOf("") }
    var clientAddress by remember(initialClientAddress) { mutableStateOf(initialClientAddress) }

    // Collapsed state tracking for sections
    var collapsedSections by remember { mutableStateOf<Set<String>>(emptySet()) }

    var showExportFormatDialog by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("REVIEW", fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp)
                        Text(
                            projectName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showExportFormatDialog = true }) {
                        Icon(Icons.Default.Share, contentDescription = "Export Printable PDF")
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 6.dp) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Total: ", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            if (presentation.hasUnmeasuredLines) {
                                Text(
                                    "Needs measurements",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.error
                                )
                            } else {
                                Text(
                                    Money.fmt(presentation.totals.grandTotal),
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        // Quick pencil to adjust markup/total
                        IconButton(
                            onClick = {
                                val markupFee = resolvedFees.firstOrNull { it.kind == FeeKinds.MARKUP }
                                    ?: fees.firstOrNull { it.kind == FeeKinds.MARKUP }
                                if (markupFee != null) {
                                    editingFee = markupFee
                                }
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit markup/total", modifier = Modifier.size(18.dp))
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = onDiscard,
                            modifier = Modifier.weight(0.9f),
                            shape = RoundedCornerShape(24.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                        ) {
                            Text("DISCARD", maxLines = 1, softWrap = false, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { showExportFormatDialog = true },
                            modifier = Modifier.weight(1.2f),
                            shape = RoundedCornerShape(24.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(2.dp))
                            Text("PRINT / PDF", maxLines = 1, softWrap = false, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = { showApproveDialog = true },
                            enabled = !presentation.hasUnmeasuredLines,
                            modifier = Modifier
                                .weight(1.4f)
                                .height(48.dp),
                            shape = RoundedCornerShape(24.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                        ) {
                            Text(
                                if (presentation.hasUnmeasuredLines) "Measurements Needed" else "Approve Quote",
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                fontSize = if (presentation.hasUnmeasuredLines) 12.sp else 13.sp
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // ─── Format & presentation controls ─────────────────────────────
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    ),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text("QUOTE FORMAT", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.height(6.dp))

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                selected = displayMode == DisplayMode.ITEMIZED,
                                onClick = { onDisplayModeChange(DisplayMode.ITEMIZED) }
                            )
                            Column(Modifier.clickable { onDisplayModeChange(DisplayMode.ITEMIZED) }) {
                                Text("Full itemized", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Every material and labour line",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                selected = displayMode == DisplayMode.PHASE_SUMMARY,
                                onClick = { onDisplayModeChange(DisplayMode.PHASE_SUMMARY) }
                            )
                            Column(Modifier.clickable { onDisplayModeChange(DisplayMode.PHASE_SUMMARY) }) {
                                Text("Materials + labour by phase", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "One summary row per phase",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        HorizontalDivider(Modifier.padding(vertical = 8.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onHideMarkupChange(!hideMarkup) }
                        ) {
                            Switch(checked = hideMarkup, onCheckedChange = onHideMarkupChange)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text("Hide markup among fees", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    if (hideMarkup) "Markup folded into phase labour"
                                    else "Markup shown as its own line",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // ─── Warnings / Gaps ────────────────────────────────────────────
            if (presentation.hasUnmeasuredLines) {
                item {
                    BannerCard(
                        title = "Measurements needed before approving quote",
                        items = presentation.unmeasuredDescriptions.map {
                            "$it — tap item to enter quantity"
                        },
                        container = MaterialTheme.colorScheme.errorContainer,
                        onContainer = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
            if (warnings.isNotEmpty()) {
                item {
                    BannerCard(
                        title = "Generation warnings",
                        items = warnings,
                        container = MaterialTheme.colorScheme.errorContainer,
                        onContainer = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
            if (gaps.isNotEmpty()) {
                item {
                    BannerCard(
                        title = "Possible gaps in scope",
                        items = gaps,
                        container = MaterialTheme.colorScheme.secondaryContainer,
                        onContainer = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }

            // ─── Labour Overview & Editable Duration (single-man baseline, no helper UI) ──
            val allLaborLines = lines.filter {
                it.unit.equals("HRS", ignoreCase = true) || (it.laborTotal > 0.0 && it.materialTotal == 0.0)
            }
            if (allLaborLines.isNotEmpty()) {
                item {
                    LabourOverviewCard(
                        laborLines = allLaborLines,
                        onApplyDays = { newDays ->
                            val repriced = EstimateMath.repriceLaborForDurationDays(lines, newDays)
                            repriced.forEach { onEditLine(it) }
                        }
                    )
                }
            }

            // ─── Markup Audit & Quick-Edit Card (Round Six: 3 modes, folded into customer phase labour) ──
            item {
                val markupFee = resolvedFees.firstOrNull { it.kind == FeeKinds.MARKUP }
                    ?: fees.firstOrNull { it.kind == FeeKinds.MARKUP }
                MarkupAuditCard(
                    markupFee = markupFee,
                    computedMarkup = presentation.markupAmount,
                    onEditMarkup = {
                        if (markupFee != null) {
                            editingFee = markupFee
                        } else {
                            onAddFee(FeeKinds.MARKUP, "Markup")
                        }
                    }
                )
            }

            // ─── Trade Sections (e.g. Lean-to Framing & Sheathing) ───────────
            itemsIndexed(presentation.phases, key = { index, phase -> "${phase.phase}_$index" }) { _, phase ->
                val isCollapsed = phase.phase in collapsedSections
                PhaseSectionCard(
                    phase = phase,
                    isCollapsed = isCollapsed,
                    itemized = true,
                    onToggleCollapse = {
                        collapsedSections = if (isCollapsed) collapsedSections - phase.phase else collapsedSections + phase.phase
                    },
                    onRename = { renamingPhaseTarget = phase },
                    onDeleteSection = { onDeletePhase(phase.phase) },
                    onEditLine = { editingLine = it },
                    onDeleteLine = onDeleteLine,
                    onAddLine = { onAddLine(phase.phase) },
                    onAiSuggestion = { activeAiSuggestion = it }
                )
            }

            // ─── "OTHER" Section (Custom non-markup fees; markup lives in MarkupAuditCard when hideMarkup is on) ──
            val otherFees = resolvedFees.filter {
                it.kind == FeeKinds.OTHER || (!hideMarkup && it.kind == FeeKinds.MARKUP)
            }
            if (otherFees.isNotEmpty() || !hideMarkup) {
                item {
                    val isCollapsed = "other" in collapsedSections
                    val otherTotal = otherFees.sumOf { it.computedAmount }

                    FeeSectionCard(
                        title = "Other",
                        sectionTotal = otherTotal,
                        fees = otherFees,
                        isCollapsed = isCollapsed,
                        onToggleCollapse = {
                            collapsedSections = if (isCollapsed) collapsedSections - "other" else collapsedSections + "other"
                        },
                        onEditFee = { editingFee = it },
                        onDeleteFee = onDeleteFee,
                        onAddFee = { onAddFee(FeeKinds.OTHER, "Custom Fee") }
                    )
                }
            }

            // ─── "TAX & FEES" Section ───────────────────────────────────────
            item {
                val taxFees = resolvedFees.filter { it.kind != FeeKinds.MARKUP && it.kind != FeeKinds.OTHER }
                val isCollapsed = "tax_fees" in collapsedSections
                val taxFeesTotal = taxFees.sumOf { it.computedAmount }

                FeeSectionCard(
                    title = "Tax & Fees",
                    sectionTotal = taxFeesTotal,
                    fees = taxFees,
                    isCollapsed = isCollapsed,
                    onToggleCollapse = {
                        collapsedSections = if (isCollapsed) collapsedSections - "tax_fees" else collapsedSections + "tax_fees"
                    },
                    onEditFee = { editingFee = it },
                    onDeleteFee = onDeleteFee,
                    onAddFee = { onAddFee(FeeKinds.PERMIT, "Permit / Fee") }
                )
            }

            // ─── "+ Add Section" Button ─────────────────────────────────────
            item {
                OutlinedButton(
                    onClick = { addingNewPhase = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("+ Add section", fontWeight = FontWeight.Bold)
                }
            }

            // ─── Overall Totals Summary Card ────────────────────────────────
            item {
                Card(shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("SUMMARY", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                        TotalRow("Materials", presentation.totals.materials)
                        TotalRow("Labour (pre-markup)", presentation.preMarkupLabor)
                        if (presentation.markupAmount > 0.0) {
                            TotalRow("Markup (folded into customer labour)", presentation.markupAmount)
                        }
                        if (presentation.rolledUpHiddenFees > 0.0) {
                            TotalRow("Other fees", presentation.rolledUpHiddenFees)
                        }
                        if (presentation.totals.visibleFees > 0.0) {
                            TotalRow("Fees & tax", presentation.totals.visibleFees)
                        }
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Grand total", fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium)
                            if (presentation.hasUnmeasuredLines) {
                                Text(
                                    "Blocked — measurements needed",
                                    fontWeight = FontWeight.ExtraBold,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            } else {
                                Text(
                                    Money.fmt(presentation.totals.grandTotal),
                                    fontWeight = FontWeight.ExtraBold,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(30.dp))
            }
        }
    }

    // ── Dialogs ─────────────────────────────────────────────────────────────

    if (showExportFormatDialog) {
        AlertDialog(
            onDismissRequest = { showExportFormatDialog = false },
            title = { Text("Export Customer PDF", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Choose the customer copy format for this PDF. Your internal review stays itemized, and you can immediately save the other format too.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = {
                            showExportFormatDialog = false
                            onDisplayModeChange(DisplayMode.PHASE_SUMMARY)
                            onExportPdf(clientPhone)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Summary PDF (Materials + Labour per phase)", fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = {
                            showExportFormatDialog = false
                            onDisplayModeChange(DisplayMode.ITEMIZED)
                            onExportPdf(clientPhone)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Itemized PDF (Full lines & incidentals)", fontWeight = FontWeight.Bold)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showExportFormatDialog = false }) { Text("CANCEL") }
            }
        )
    }

    editingFee?.let { fee ->
        FeeEditDialog(
            fee = fee,
            onDismiss = { editingFee = null },
            onSave = { updated ->
                onEditFee(updated)
                editingFee = null
            },
            onDelete = {
                onDeleteFee(fee)
                editingFee = null
            }
        )
    }

    editingLine?.let { line ->
        LineEditDialog(
            line = line,
            onDismiss = { editingLine = null },
            onSave = { updated ->
                onEditLine(updated)
                editingLine = null
            }
        )
    }

    renamingPhaseTarget?.let { phase ->
        var phaseNameDraft by remember { mutableStateOf(phase.label) }
        AlertDialog(
            onDismissRequest = { renamingPhaseTarget = null },
            title = { Text("Rename section", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = phaseNameDraft,
                    onValueChange = { phaseNameDraft = it },
                    label = { Text("Section Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = phaseNameDraft.trim()
                        if (trimmed.isNotEmpty()) {
                            onRenamePhase(phase.phase, trimmed)
                            renamingPhaseTarget = null
                        }
                    }
                ) { Text("RENAME") }
            },
            dismissButton = {
                TextButton(onClick = { renamingPhaseTarget = null }) { Text("CANCEL") }
            }
        )
    }

    if (addingNewPhase) {
        var newPhaseName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { addingNewPhase = false },
            title = { Text("Add new section", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newPhaseName,
                    onValueChange = { newPhaseName = it },
                    label = { Text("Section Name (e.g. Electrical, Finishes)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = newPhaseName.trim()
                        if (trimmed.isNotEmpty()) {
                            onAddPhase(trimmed)
                            addingNewPhase = false
                        }
                    },
                    enabled = newPhaseName.isNotBlank()
                ) { Text("ADD SECTION") }
            },
            dismissButton = {
                TextButton(onClick = { addingNewPhase = false }) { Text("CANCEL") }
            }
        )
    }

    activeAiSuggestion?.let { suggestion ->
        AlertDialog(
            onDismissRequest = { activeAiSuggestion = null },
            title = { Text("AI Suggestion", fontWeight = FontWeight.Bold) },
            text = {
                Text("Would you like to adjust this item according to: \"$suggestion\"? You can edit any individual rate, quantity, or lumber grade directly.")
            },
            confirmButton = {
                Button(onClick = { activeAiSuggestion = null }) { Text("OK") }
            }
        )
    }

    if (showApproveDialog) {
        AlertDialog(
            onDismissRequest = { showApproveDialog = false },
            title = {
                Text("Approve Quote & File Project", fontWeight = FontWeight.Bold)
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Enter the client details to finalize this quote and file it into an active project.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = clientName,
                        onValueChange = { clientName = it },
                        label = { Text("Client Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = clientPhone,
                        onValueChange = { clientPhone = it },
                        label = { Text("Phone Number") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = clientAddress,
                        onValueChange = { clientAddress = it },
                        label = { Text("Job / Client Address") },
                        singleLine = false,
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showApproveDialog = false
                        onApproveQuote(clientName.trim(), clientPhone.trim(), clientAddress.trim())
                    }
                ) {
                    Text("APPROVE & FILE")
                }
            },
            dismissButton = {
                TextButton(onClick = { showApproveDialog = false }) {
                    Text("CANCEL")
                }
            }
        )
    }
}

/**
 * Trade Section Card (Framing, Roofing, etc.) with collapse, edit, delete, item lines,
 * subtotal, and AI suggestions.
 */
@Composable
private fun PhaseSectionCard(
    phase: PresentedPhase,
    isCollapsed: Boolean,
    itemized: Boolean,
    onToggleCollapse: () -> Unit,
    onRename: () -> Unit,
    onDeleteSection: () -> Unit,
    onEditLine: (EstimateLineEntity) -> Unit,
    onDeleteLine: (EstimateLineEntity) -> Unit,
    onAddLine: () -> Unit,
    onAiSuggestion: (String) -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(14.dp)) {
            // ── Section Header ──────────────────────────────────────────────
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(onClick = onToggleCollapse, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = if (isCollapsed) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                            contentDescription = "Collapse section"
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        phase.label,
                        fontWeight = FontWeight.ExtraBold,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    IconButton(onClick = onRename, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Edit, contentDescription = "Rename section", modifier = Modifier.size(15.dp))
                    }
                    IconButton(onClick = onDeleteSection, modifier = Modifier.size(28.dp)) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Delete section",
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }

                Text(
                    Money.fmt(phase.materials + phase.labor),
                    fontWeight = FontWeight.ExtraBold,
                    style = MaterialTheme.typography.titleSmall
                )
            }

            if (!isCollapsed) {
                Spacer(Modifier.height(10.dp))

                if (itemized) {
                    phase.lines.forEach { line ->
                        val isLabor = line.unit.equals("HRS", ignoreCase = true) || (line.laborTotal > 0 && line.materialTotal == 0.0)
                        val icon = if (isLabor) "🔨" else "🛒"
                        val isClientSuppliedLine = !isLabor && LineNamer.isCustomerSupplied(line.description)
                        val needsPrice = !isLabor && !line.owned && !line.excludeFromTotal &&
                            line.materialUnitCost <= 0.0 && !isClientSuppliedLine
                        val sanityWarning = if (!isLabor && !line.owned && !line.excludeFromTotal &&
                            !isClientSuppliedLine && line.source != LineSource.COST_BOOK
                        ) {
                            PriceSanity.installedRateWarning(line.description, line.unit, line.materialUnitCost)
                        } else null
                        val showUnverified = !isLabor && !line.owned && !line.excludeFromTotal &&
                            !isClientSuppliedLine && line.priceUnverified

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onEditLine(line) }
                                .padding(vertical = 4.dp),
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(icon, fontSize = 16.sp, modifier = Modifier.padding(end = 8.dp))

                                Column(Modifier.weight(1f)) {
                                    Text(
                                        LineNamer.clean(line.description),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    val sourceLabel = if (!isLabor && !isClientSuppliedLine && !line.owned) {
                                        " · ${LineSource.displayLabel(line.source)}"
                                    } else ""
                                    val subText = when {
                                        isClientSuppliedLine -> "${trim(line.qty)} ${line.unit} · Customer supplied"
                                        line.owned -> "${trim(line.qty)} ${line.unit} · Owned (excluded from total)"
                                        line.excludeFromTotal -> "${trim(line.qty)} ${line.unit} · Excluded from total"
                                        line.needsMeasurement -> "Qty needed (${line.unit}) × ${Money.fmt(line.materialUnitCost)}"
                                        isLabor -> "${trim(line.qty)} ${line.unit} × ${Money.fmt(line.laborUnitCost)}/hr"
                                        else -> "${trim(line.qty)} ${line.unit} × ${Money.fmt(line.materialUnitCost)}$sourceLabel" +
                                            if (line.laborTotal > 0) " + ${Money.fmt(line.laborTotal)} labour" else ""
                                    }
                                    Text(
                                        subText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (line.needsMeasurement && !isClientSuppliedLine) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (line.basis.isNotBlank()) {
                                        Text(
                                            "Basis: ${line.basis}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                                        )
                                    }

                                    // Status badge placed below subtitle inside weight(1f) column so narrow screens never squeeze description text vertically
                                    when {
                                        isClientSuppliedLine -> {
                                            Text(
                                                "Customer supplied",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        line.needsMeasurement -> {
                                            Text(
                                                "⚠ Needs measurement",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                        needsPrice -> {
                                            Text(
                                                "⚠ Price needed",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                        sanityWarning != null -> {
                                            Text(
                                                "⚠ High unit price — confirm material-only",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                        showUnverified -> {
                                            Text(
                                                "⚠ Unverified, confirm price",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                        !isLabor && line.confidence < 0.6 -> {
                                            Text(
                                                "check price",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }

                                Text(
                                    Money.fmt(line.lineTotal),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp)
                                )

                                IconButton(onClick = { onEditLine(line) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Default.Edit, contentDescription = "Edit line", modifier = Modifier.size(14.dp))
                                }

                                IconButton(onClick = { onDeleteLine(line) }, modifier = Modifier.size(28.dp)) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Remove line",
                                        modifier = Modifier.size(14.dp),
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                } else {
                    RowLine("Materials", phase.materials)
                    RowLine("Labour", phase.labor)
                }

                Spacer(Modifier.height(8.dp))

                // ── "+ Add Item" Button (styled like SimplyWise light blue box) ───
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onAddLine() },
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "+ Add Item",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // ── Section Subtotal ─────────────────────────────────────────
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Materials: ${Money.fmt(phase.materials)}", style = MaterialTheme.typography.labelSmall)
                        Text("Labor: ${Money.fmt(phase.labor)}", style = MaterialTheme.typography.labelSmall)
                        Text("Total: ${Money.fmt(phase.materials + phase.labor)}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

/**
 * Fee / Markup / Tax Section Card (matching SimplyWise Other / Tax & Fees sections).
 * Each row is completely editable with pencil and trash buttons!
 */
@Composable
private fun FeeSectionCard(
    title: String,
    sectionTotal: Double,
    fees: List<EstimateFeeEntity>,
    isCollapsed: Boolean,
    onToggleCollapse: () -> Unit,
    onEditFee: (EstimateFeeEntity) -> Unit,
    onDeleteFee: (EstimateFeeEntity) -> Unit,
    onAddFee: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(14.dp)) {
            // Header
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(onClick = onToggleCollapse, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = if (isCollapsed) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                            contentDescription = "Collapse section"
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        title,
                        fontWeight = FontWeight.ExtraBold,
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                Text(
                    Money.fmt(sectionTotal),
                    fontWeight = FontWeight.ExtraBold,
                    style = MaterialTheme.typography.titleSmall
                )
            }

            if (!isCollapsed) {
                Spacer(Modifier.height(10.dp))

                fees.forEach { fee ->
                    val rateDesc = if (fee.flatAmount > 0.0) {
                        "Flat amount"
                    } else {
                        String.format("%.2f%% of %s", fee.ratePct * 100.0, fee.appliesTo)
                    }

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onEditFee(fee) }
                            .padding(vertical = 3.dp),
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(fee.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text(rateDesc, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }

                            Text(
                                Money.fmt(fee.computedAmount),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )

                            IconButton(onClick = { onEditFee(fee) }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit fee", modifier = Modifier.size(14.dp))
                            }

                            IconButton(onClick = { onDeleteFee(fee) }, modifier = Modifier.size(28.dp)) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Delete fee",
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                // "+ Add Item" Button
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onAddFee() },
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "+ Add Item",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BannerCard(
    title: String,
    items: List<String>,
    container: Color,
    onContainer: Color
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = container),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(title, fontWeight = FontWeight.Bold, color = onContainer)
            Spacer(Modifier.height(6.dp))
            items.forEach { w ->
                Text("• $w", style = MaterialTheme.typography.bodySmall, color = onContainer)
            }
        }
    }
}

@Composable
private fun RowLine(label: String, amount: Double) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        Text(Money.fmt(amount), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun TotalRow(label: String, amount: Double) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(Money.fmt(amount), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Line editor dialog for editing description, qty, unit, unit price, and labor.
 */
@Composable
private fun LineEditDialog(
    line: EstimateLineEntity,
    onDismiss: () -> Unit,
    onSave: (EstimateLineEntity) -> Unit
) {
    var description by remember { mutableStateOf(line.description) }
    var qty by remember { mutableStateOf(trim(line.qty)) }
    var unit by remember { mutableStateOf(line.unit) }
    var matUnit by remember { mutableStateOf(trim(line.materialUnitCost)) }
    var laborUnit by remember { mutableStateOf(trim(line.laborUnitCost)) }
    var laborTotal by remember { mutableStateOf(trim(line.laborTotal)) }
    var waste by remember { mutableStateOf(trim(line.wastePct * 100)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit item", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qty,
                        onValueChange = { qty = it },
                        label = { Text("Qty") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = unit,
                        onValueChange = { unit = it },
                        label = { Text("Unit (EA, PIECE, HRS)") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = matUnit,
                        onValueChange = { matUnit = it },
                        label = { Text("Material Unit Cost $") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = waste,
                        onValueChange = { waste = it },
                        label = { Text("Waste %") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
                OutlinedTextField(
                    value = laborTotal,
                    onValueChange = { laborTotal = it },
                    label = { Text("Labor Total $") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                val q = qty.toDoubleOrNull() ?: line.qty
                val mu = matUnit.toDoubleOrNull() ?: line.materialUnitCost
                val w = (waste.toDoubleOrNull() ?: (line.wastePct * 100)) / 100.0
                val lt = laborTotal.toDoubleOrNull() ?: line.laborTotal
                onSave(
                    line.copy(
                        description = description,
                        qty = Money.round(q),
                        unit = unit,
                        materialUnitCost = mu,
                        wastePct = w,
                        materialTotal = Money.round(q * (1.0 + w) * mu),
                        laborTotal = Money.round(lt),
                        source = LineSource.MANUAL,
                        confidence = 1.0,
                        needsMeasurement = if (q > 0.0) false else line.needsMeasurement,
                        priceUnverified = if (mu > 0.0) false else line.priceUnverified
                    )
                )
            }) { Text("SAVE") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("CANCEL") }
        }
    )
}

/**
 * Fee editor dialog for editing markup, taxes, fees, flat rates, and percentages.
 */
@Composable
private fun FeeEditDialog(
    fee: EstimateFeeEntity,
    onDismiss: () -> Unit,
    onSave: (EstimateFeeEntity) -> Unit,
    onDelete: (EstimateFeeEntity) -> Unit
) {
    val usesFlat = fee.flatAmount > 0.0
    var label by remember { mutableStateOf(fee.label) }
    var isFlat by remember { mutableStateOf(usesFlat) }
    var rate by remember { mutableStateOf(if (usesFlat) "" else trim(fee.ratePct * 100)) }
    var flat by remember { mutableStateOf(if (usesFlat) trim(fee.flatAmount) else "") }
    var appliesTo by remember { mutableStateOf(fee.appliesTo) }
    var hidden by remember { mutableStateOf(fee.hiddenFromCustomer) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit ${fee.label}", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Label") },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = !isFlat, onClick = { isFlat = false })
                    Text("Percentage", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.width(16.dp))
                    RadioButton(selected = isFlat, onClick = { isFlat = true })
                    Text("Flat amount", style = MaterialTheme.typography.bodySmall)
                }

                if (isFlat) {
                    OutlinedTextField(
                        value = flat,
                        onValueChange = { flat = it },
                        label = { Text("Amount $") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = rate,
                        onValueChange = { rate = it },
                        label = { Text("Rate % (e.g. 18.00)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Applied to:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val baseOptions = if (fee.kind == FeeKinds.MARKUP) {
                            listOf("materials" to "% of materials", "subtotal" to "% of mat + labour")
                        } else {
                            listOf("subtotal" to "subtotal", "materials" to "materials", "labor" to "labor")
                        }
                        baseOptions.forEach { (base, baseLabel) ->
                            FilterChip(
                                selected = appliesTo == base,
                                onClick = { appliesTo = base },
                                label = { Text(baseLabel, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(checked = hidden, onCheckedChange = { hidden = it })
                    Column {
                        Text("Charge but hide from client", style = MaterialTheme.typography.bodySmall)
                        Text(
                            "Folds into “Other costs & fees” when hide-markup is active.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val r = (rate.toDoubleOrNull() ?: 0.0) / 100.0
                val f = flat.toDoubleOrNull() ?: 0.0
                onSave(
                    fee.copy(
                        label = label,
                        ratePct = if (isFlat) 0.0 else r,
                        flatAmount = if (isFlat) f else 0.0,
                        appliesTo = if (isFlat) "subtotal" else appliesTo,
                        hiddenFromCustomer = hidden
                    )
                )
            }) { Text("SAVE") }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = { onDelete(fee) },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("DELETE")
                }
                TextButton(onClick = onDismiss) { Text("CANCEL") }
            }
        }
    )
}

@Composable
private fun MarkupAuditCard(
    markupFee: EstimateFeeEntity?,
    computedMarkup: Double,
    onEditMarkup: () -> Unit
) {
    val modeLabel = when {
        markupFee == null || (markupFee.flatAmount <= 0.0 && markupFee.ratePct <= 0.0) -> "None ($0.00)"
        markupFee.flatAmount > 0.0 -> "Flat dollar amount (${Money.fmt(markupFee.flatAmount)})"
        markupFee.appliesTo == "materials" -> "${trim(Money.round(markupFee.ratePct * 100.0))}% of materials"
        else -> "${trim(Money.round(markupFee.ratePct * 100.0))}% of materials + labour"
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.3f)
        ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("MARKUP (INTERNAL AUDIT)", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                Text(
                    "$modeLabel · ${Money.fmt(computedMarkup)}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Distributed proportionally into phase labour on customer copies.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(
                onClick = onEditMarkup,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text("Edit", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun LabourOverviewCard(
    laborLines: List<EstimateLineEntity>,
    onApplyDays: (Double) -> Unit
) {
    val totalHours = Money.round(laborLines.sumOf { it.qty })
    val totalDays = Money.round(totalHours / 8.0)
    val totalLaborDollars = Money.round(laborLines.sumOf { it.laborTotal })
    val isEstimated = laborLines.any { it.description.contains("est. from tasks", ignoreCase = true) }
    var showEditDaysDialog by remember { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)
        ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "LABOUR OVERVIEW",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        "${trim(totalHours)} hrs (${trim(totalDays)} days) · ${Money.fmt(totalLaborDollars)}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        if (isEstimated) "Estimated from tasks (days not set)" else "Confirmed duration",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = { showEditDaysDialog = true },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("Edit days", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 2.dp))

            laborLines.forEach { line ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        Phases.display(line.phase),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "${trim(line.qty)} hrs × ${Money.fmt(line.laborUnitCost)}/hr",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }

    if (showEditDaysDialog) {
        var daysText by remember(totalDays) { mutableStateOf(trim(totalDays)) }
        AlertDialog(
            onDismissRequest = { showEditDaysDialog = false },
            title = { Text("Adjust Job Duration (Days)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Reprices labour across phases proportionally (8 hrs/day).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = daysText,
                        onValueChange = { daysText = it },
                        label = { Text("Days") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val parsed = daysText.toDoubleOrNull()
                        if (parsed != null && parsed > 0.0) {
                            onApplyDays(parsed)
                            showEditDaysDialog = false
                        }
                    }
                ) {
                    Text("APPLY")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditDaysDialog = false }) {
                    Text("CANCEL")
                }
            }
        )
    }
}

/** Trims trailing .0 so quantities read as "24" not "24.0". */
private fun trim(d: Double): String =
    if (d == d.toLong().toDouble()) d.toLong().toString() else d.toString()
