package com.dmgallery.campfire.estimator.receipts.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.dmgallery.campfire.estimator.receipts.CostKeyMatcher
import com.dmgallery.campfire.estimator.Money
import com.dmgallery.campfire.estimator.Phases
import com.dmgallery.campfire.estimator.ShopCategories
import com.dmgallery.campfire.estimator.ProjectEntity
import com.dmgallery.campfire.estimator.ReceiptItemEntity
import com.dmgallery.campfire.estimator.receipts.ParsedReceipt
import com.dmgallery.campfire.estimator.receipts.ReceiptParser
import com.dmgallery.campfire.estimator.receipts.ReceiptViewModel
import java.io.File
import java.util.UUID

/**
 * Step 2: review what was read, inspect photo / OCR text, edit and manually enter items.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptReviewScreen(
    vm: ReceiptViewModel,
    parsed: ParsedReceipt,
    imagePath: String,
    projects: List<ProjectEntity>,
    onSaved: (String) -> Unit,
    onDiscard: () -> Unit
) {
    var items by remember(parsed) {
        mutableStateOf(vm.draftItems(parsed, defaultProjectId = null))
    }
    var defaultProjectId by remember { mutableStateOf<String?>(null) }
    var editingItem by remember { mutableStateOf<ReceiptItemEntity?>(null) }
    var showPhoto by remember { mutableStateOf(true) }
    var showRawText by remember { mutableStateOf(false) }
    var isImageExpanded by remember { mutableStateOf(false) }

    val savedId by vm.savedReceiptId.collectAsState()
    LaunchedEffect(savedId) { savedId?.let(onSaved) }

    val liveParsed = remember(parsed, items) {
        val convertedItems = items.map { item ->
            com.dmgallery.campfire.estimator.receipts.ParsedItem(
                rawText = item.rawText,
                description = item.description,
                qty = item.qty,
                unit = item.unit,
                unitPrice = item.unitPrice,
                lineTotal = item.lineTotal,
                costKey = item.costKey,
                discount = item.discount,
                originalUnitPrice = item.originalUnitPrice
            )
        }
        ReceiptParser.finalize(parsed.copy(items = convertedItems))
    }

    val taggedTotal = Money.round(items.filter { it.projectId != null }.sumOf { it.lineTotal })
    val untaggedCount = items.count { it.projectId == null }

    if (isImageExpanded && File(imagePath).exists()) {
        FullScreenImageViewerDialog(
            imageFile = File(imagePath),
            onDismiss = { isImageExpanded = false }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("REVIEW RECEIPT", fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp)
                        Text(
                            parsed.vendor.ifBlank { "Scanned receipt" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(16.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Column {
                            Text("TAGGED", fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelMedium)
                            if (untaggedCount > 0) {
                                Text(
                                    "$untaggedCount item(s) untagged — excluded from project costs",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            Money.fmt(taggedTotal),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = onDiscard, modifier = Modifier.weight(1f)) {
                            Text("DISCARD")
                        }
                        Button(
                            onClick = {
                                vm.saveReceipt(parsed, imagePath, items, defaultProjectId)
                            },
                            modifier = Modifier.weight(1.6f),
                            shape = RoundedCornerShape(0.dp)
                        ) {
                            Text("SAVE RECEIPT", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // ─── 1. Photo preview ──────────────────────────────────────────────
            item {
                val file = remember(imagePath) { File(imagePath) }
                if (file.exists()) {
                    Card {
                        Column(Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showPhoto = !showPhoto },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("RECEIPT PHOTO", fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.labelLarge)
                                Text(
                                    if (showPhoto) "Hide" else "Tap photo to expand",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (showPhoto) {
                                Spacer(Modifier.height(8.dp))
                                AsyncImage(
                                    model = file,
                                    contentDescription = "Receipt photo - tap to expand",
                                    contentScale = ContentScale.FillWidth,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 280.dp)
                                        .clickable { isImageExpanded = true }
                                )
                                Text(
                                    "Tap photo to zoom & verify prices",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                    }
                }
            }

            // ─── 2. As Printed totals & Diagnostics ───────────────────────────
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    )
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text("AS PRINTED", fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.height(6.dp))
                        sumRow("Subtotal", liveParsed.subtotal)
                        sumRow("Tax", liveParsed.salesTax)
                        if (liveParsed.otherFees > 0.0) sumRow("Fees", liveParsed.otherFees)
                        if (liveParsed.deposits > 0.0) sumRow("Deposits", liveParsed.deposits)
                        if (liveParsed.discounts > 0.0) sumRow("Discounts", -liveParsed.discounts)
                        sumRow("Total", liveParsed.total, bold = true)

                        if (liveParsed.confidence < 0.6) {
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "The line items don't add up to the printed total. " +
                                        "Check the list below before saving.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }

                        if (liveParsed.diagnostics.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            liveParsed.diagnostics.forEach { diag ->
                                Text(
                                    "• $diag",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // ─── 3. Raw OCR Text toggle ───────────────────────────────────────
            if (parsed.rawLines.isNotEmpty()) {
                item {
                    Card {
                        Column(Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showRawText = !showRawText },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "RAW OCR TEXT (${parsed.rawLines.size} lines)",
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    if (showRawText) "Hide" else "Show",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (showRawText) {
                                Spacer(Modifier.height(8.dp))
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(4.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(10.dp)) {
                                        parsed.rawLines.forEach { line ->
                                            Text(
                                                line,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ─── 4. Whole-receipt project or shop tag ────────────────────────
            item {
                var expanded by remember { mutableStateOf(false) }
                var defaultShopCategory by remember { mutableStateOf<String?>(null) }
                val label = when {
                    defaultProjectId != null -> projects.firstOrNull { it.id == defaultProjectId }?.name ?: "Project"
                    defaultShopCategory != null -> ShopCategories.label(defaultShopCategory)
                    else -> "No tag — tag items individually"
                }

                Card {
                    Column(Modifier.padding(14.dp)) {
                        Text("TAG WHOLE RECEIPT", fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { expanded = true },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(label) }

                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            DropdownMenuItem(
                                text = { Text("Untagged") },
                                onClick = {
                                    defaultProjectId = null
                                    defaultShopCategory = null
                                    items = items.map { it.copy(projectId = null, shopCategory = null) }
                                    expanded = false
                                }
                            )
                            if (projects.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("PROJECTS", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) },
                                    onClick = {},
                                    enabled = false
                                )
                                projects.forEach { p ->
                                    DropdownMenuItem(
                                        text = { Text("   ${p.name}") },
                                        onClick = {
                                            defaultProjectId = p.id
                                            defaultShopCategory = null
                                            items = items.map { it.copy(projectId = p.id, shopCategory = null) }
                                            expanded = false
                                        }
                                    )
                                }
                            }
                            DropdownMenuItem(
                                text = { Text("SHOP OVERHEAD", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.tertiary) },
                                onClick = {},
                                enabled = false
                            )
                            ShopCategories.ALL.forEach { cat ->
                                DropdownMenuItem(
                                    text = { Text("   ${ShopCategories.icon(cat)} ${ShopCategories.label(cat)}") },
                                    onClick = {
                                        defaultProjectId = null
                                        defaultShopCategory = cat
                                        items = items.map { it.copy(projectId = null, shopCategory = cat) }
                                        expanded = false
                                    }
                                )
                            }
                        }

                        if (defaultProjectId != null || defaultShopCategory != null) {
                            Text(
                                "Individual items below can be moved to a different project or category.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                    }
                }
            }

            // ─── 5. Items section header & manual add button ─────────────────
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${items.size} LINE ITEMS",
                        fontWeight = FontWeight.ExtraBold,
                        style = MaterialTheme.typography.titleSmall,
                        letterSpacing = 1.sp
                    )
                    TextButton(
                        onClick = {
                            editingItem = ReceiptItemEntity(
                                id = UUID.randomUUID().toString(),
                                receiptId = "",
                                rawText = "",
                                description = "",
                                qty = 1.0,
                                unit = "EA",
                                unitPrice = 0.0,
                                lineTotal = 0.0,
                                projectId = defaultProjectId
                            )
                        }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("ADD ITEM", fontWeight = FontWeight.Bold)
                    }
                }
            }

            // ─── 6. Item rows ────────────────────────────────────────────────
            items(items, key = { it.id }) { item ->
                ReceiptItemRow(
                    item = item,
                    projects = projects,
                    onTagChange = { pid, shopCat ->
                        items = items.map {
                            if (it.id == item.id) it.copy(projectId = pid, shopCategory = shopCat) else it
                        }
                    },
                    onEdit = { editingItem = item },
                    onDelete = {
                        items = items.filter { it.id != item.id }
                    }
                )
            }

            // ─── 7. Unresolved lines card with "Add as item" actions ───────────
            if (parsed.unresolved.isNotEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer
                        )
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text(
                                "${parsed.unresolved.size} unparsed line(s)",
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Spacer(Modifier.height(6.dp))
                            parsed.unresolved.forEach { line ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "• $line",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        onClick = {
                                            editingItem = ReceiptItemEntity(
                                                id = UUID.randomUUID().toString(),
                                                receiptId = "",
                                                rawText = line,
                                                description = line,
                                                qty = 1.0,
                                                unit = "EA",
                                                unitPrice = 0.0,
                                                lineTotal = 0.0,
                                                projectId = defaultProjectId,
                                                costKey = CostKeyMatcher.match(line)
                                            )
                                        }
                                    ) {
                                        Text("Add", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editingItem?.let { item ->
        EditReceiptItemDialog(
            item = item,
            onDismiss = { editingItem = null },
            onSave = { updated ->
                items = if (items.any { it.id == updated.id }) {
                    items.map { if (it.id == updated.id) updated else it }
                } else {
                    items + updated
                }
                editingItem = null
            }
        )
    }
}

// ─── Rows ────────────────────────────────────────────────────────────────────

@Composable
private fun ReceiptItemRow(
    item: ReceiptItemEntity,
    projects: List<ProjectEntity>,
    onTagChange: (projectId: String?, shopCategory: String?) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val projectName = projects.firstOrNull { it.id == item.projectId }?.name
    val shopLabel = if (item.shopCategory != null) ShopCategories.label(item.shopCategory) else null

    val tagText = when {
        projectName != null -> projectName
        shopLabel != null -> "${ShopCategories.icon(item.shopCategory)} $shopLabel"
        else -> "UNTAGGED"
    }

    val tagContainerColor = when {
        projectName != null -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
        shopLabel != null -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.18f)
        else -> MaterialTheme.colorScheme.surfaceVariant
    }

    val tagTextColor = when {
        projectName != null -> MaterialTheme.colorScheme.primary
        shopLabel != null -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card {
        Column(Modifier.padding(12.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f).clickable(onClick = onEdit)) {
                    Text(item.description.ifBlank { "Untitled Item" }, style = MaterialTheme.typography.bodyMedium)
                    val basePricePart = if (item.originalUnitPrice != null && item.originalUnitPrice > 0.0 && item.discount > 0.0) {
                        "${trim(item.qty)} @ ${Money.fmt(item.originalUnitPrice)} ${item.unit}"
                    } else {
                        "${trim(item.qty)} @ ${Money.fmt(item.unitPrice)} ${item.unit}"
                    }
                    val discountPart = if (item.discount > 0.0) "  ·  Discount: -${Money.fmt(item.discount)}" else ""
                    val costKeyPart = if (item.costKey != null) "  ·  ${item.costKey}" else ""
                    Text(
                        basePricePart + discountPart + costKeyPart,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    Money.fmt(item.lineTotal),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "Delete item",
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = tagContainerColor,
                    shape = RoundedCornerShape(0.dp),
                    modifier = Modifier.clickable { menuOpen = true }
                ) {
                    Text(
                        tagText,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = tagTextColor
                    )
                }

                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Untagged") },
                        onClick = { onTagChange(null, null); menuOpen = false }
                    )
                    if (projects.isNotEmpty()) {
                        DropdownMenuItem(
                            text = { Text("PROJECTS", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) },
                            onClick = {},
                            enabled = false
                        )
                        projects.forEach { p ->
                            DropdownMenuItem(
                                text = { Text("   ${p.name}") },
                                onClick = { onTagChange(p.id, null); menuOpen = false }
                            )
                        }
                    }
                    DropdownMenuItem(
                        text = { Text("SHOP OVERHEAD", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.tertiary) },
                        onClick = {},
                        enabled = false
                    )
                    ShopCategories.ALL.forEach { cat ->
                        DropdownMenuItem(
                            text = { Text("   ${ShopCategories.icon(cat)} ${ShopCategories.label(cat)}") },
                            onClick = { onTagChange(null, cat); menuOpen = false }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun sumRow(label: String, amount: Double, bold: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal
        )
        Text(
            Money.fmt(amount),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal
        )
    }
}

@Composable
fun FullScreenImageViewerDialog(
    imageFile: File,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)

    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.2f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                }
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 5f)
                            if (scale > 1f) {
                                offset = Offset(
                                    x = offset.x + pan.x,
                                    y = offset.y + pan.y
                                )
                            } else {
                                offset = Offset.Zero
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = imageFile,
                    contentDescription = "Full sized receipt image",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y
                        )
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .align(Alignment.TopEnd),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Pinch or double-tap to zoom",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier
                        .background(
                            Color.Black.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(4.dp)
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .background(
                            Color.Black.copy(alpha = 0.6f),
                            shape = CircleShape
                        )
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Close",
                        tint = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun EditReceiptItemDialog(
    item: ReceiptItemEntity,
    onDismiss: () -> Unit,
    onSave: (ReceiptItemEntity) -> Unit
) {
    var desc by remember { mutableStateOf(item.description) }
    var qty by remember { mutableStateOf(trim(item.qty)) }
    var unitPrice by remember { mutableStateOf(trim(item.unitPrice)) }
    var phase by remember { mutableStateOf(item.phase) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (item.description.isBlank()) "Add item" else "Edit item", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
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
                        value = unitPrice,
                        onValueChange = { unitPrice = it },
                        label = { Text("Unit price") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
                Text(
                    "Phase (optional)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                DropdownPhasePicker(current = phase, onPick = { phase = it })
                Text(
                    "Line total = qty × unit price. Saving updates your cost database.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val q = qty.toDoubleOrNull() ?: item.qty
                val u = unitPrice.toDoubleOrNull() ?: item.unitPrice
                val cleanDesc = desc.trim()
                onSave(
                    item.copy(
                        description = cleanDesc,
                        qty = q,
                        unitPrice = u,
                        lineTotal = Money.round(q * u),
                        costKey = CostKeyMatcher.match(cleanDesc) ?: item.costKey,
                        phase = phase
                    )
                )
            }) { Text("SAVE") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("CANCEL") } }
    )
}

@Composable
private fun DropdownPhasePicker(current: String?, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(current?.let { Phases.display(it) } ?: "No phase")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("No phase") },
                onClick = { onPick(null); open = false }
            )
            Phases.ORDER.forEach { p ->
                DropdownMenuItem(
                    text = { Text(Phases.display(p)) },
                    onClick = { onPick(p); open = false }
                )
            }
        }
    }
}

private fun trim(d: Double): String =
    if (d == d.toLong().toDouble()) d.toLong().toString() else d.toString()
