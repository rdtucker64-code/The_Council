package com.dmgallery.campfire.estimator.receipts.ui

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.dmgallery.campfire.estimator.Money
import com.dmgallery.campfire.estimator.ProjectEntity
import com.dmgallery.campfire.estimator.ReceiptEntity
import com.dmgallery.campfire.estimator.ReceiptItemEntity
import com.dmgallery.campfire.estimator.ShopCategories
import com.dmgallery.campfire.estimator.receipts.ui.FullScreenImageViewerDialog
import com.dmgallery.campfire.estimator.receipts.ReceiptViewModel
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Saved receipts. The receipt image is the artifact that matters for IRS
 * substantiation, so it's shown inline rather than hidden behind a link.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptListScreen(
    vm: ReceiptViewModel,
    onBack: () -> Unit,
    onNewReceipt: () -> Unit
) {
    val receipts by vm.observeReceipts().collectAsState(initial = emptyList())
    val projects by vm.observeProjects().collectAsState(initial = emptyList())
    var selectedTab by remember { mutableStateOf(0) }
    var openId by remember { mutableStateOf<String?>(null) }
    var receiptToDelete by remember { mutableStateOf<ReceiptEntity?>(null) }

    if (openId != null) {
        ReceiptDetailScreen(
            vm = vm,
            receiptId = openId!!,
            projects = projects,
            onBack = { openId = null }
        )
        return
    }

    if (receiptToDelete != null) {
        AlertDialog(
            onDismissRequest = { receiptToDelete = null },
            title = { Text("Delete Receipt?") },
            text = {
                Text(
                    "Are you sure you want to delete this receipt? " +
                    "This will remove saved items, price observations, and update actual costs on any tagged projects."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        receiptToDelete?.let { vm.deleteReceipt(it.id) }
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

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("RECEIPTS & TAXES", fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        TextButton(onClick = onNewReceipt) { Text("SCAN") }
                    }
                )
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("ALL RECEIPTS (${receipts.size})") }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("TAX SUMMARY") }
                    )
                }
            }
        }
    ) { padding ->
        if (selectedTab == 1) {
            TaxHandoffSummaryView(
                receipts = receipts,
                projects = projects,
                vm = vm,
                modifier = Modifier.padding(padding)
            )
        } else if (receipts.isEmpty()) {
            Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "No receipts yet.\nScan one to start building your cost & tax database.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(receipts, key = { it.id }) { r ->
                    ReceiptRow(
                        receipt = r,
                        projectName = projects.firstOrNull { it.id == r.defaultProjectId }?.name,
                        onClick = { openId = r.id },
                        onDeleteClick = { receiptToDelete = r }
                    )
                }
            }
        }
    }
}

@Composable
private fun ReceiptRow(
    receipt: ReceiptEntity,
    projectName: String?,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val fmt = remember { SimpleDateFormat("MMM d, yyyy", Locale.US) }
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val file = remember(receipt.imagePath) { File(receipt.imagePath) }
            if (file.exists()) {
                AsyncImage(
                    model = file,
                    contentDescription = "Receipt",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(64.dp)
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    receipt.vendor.ifBlank { "Unknown vendor" },
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    fmt.format(Date(receipt.purchaseDate)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (projectName != null) {
                    Text(
                        projectName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Text(
                        "split / untagged",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                Money.fmt(receipt.total),
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.bodyMedium
            )
            IconButton(onClick = onDeleteClick) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "Delete Receipt",
                    tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
                )
            }
        }
    }
}

/**
 * Single receipt: the photo, the printed totals, and every item with its own
 * project tag. Editing a tag here writes to the cost book immediately.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReceiptDetailScreen(
    vm: ReceiptViewModel,
    receiptId: String,
    projects: List<ProjectEntity>,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var receipt by remember { mutableStateOf<ReceiptEntity?>(null) }
    val items by vm.observeItems(receiptId).collectAsState(initial = emptyList())
    var showDeleteDialog by remember { mutableStateOf(false) }
    var isImageExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(receiptId) { receipt = vm.getReceipt(receiptId) }

    val path = receipt?.imagePath
    val imageFile = remember(path) { path?.let { File(it) } }

    if (isImageExpanded && imageFile != null && imageFile.exists()) {
        FullScreenImageViewerDialog(
            imageFile = imageFile,
            onDismiss = { isImageExpanded = false }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete Receipt?") },
            text = {
                Text(
                    "Are you sure you want to delete this receipt? " +
                    "This will permanently remove saved items, price observations, and update actual costs on any tagged projects."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        vm.deleteReceipt(receiptId)
                        onBack()
                    }
                ) {
                    Text("Confirm", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        receipt?.vendor?.ifBlank { "Receipt" } ?: "Receipt",
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showDeleteDialog = true }) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Delete Receipt",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                if (imageFile != null && imageFile.exists()) {
                    AsyncImage(
                        model = imageFile,
                        contentDescription = "Receipt image - tap to expand",
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { isImageExpanded = true }
                    )
                    Text(
                        "Tap photo to zoom & verify prices",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                } else {
                    Text(
                        "Image missing from storage.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            item {
                Card {
                    Column(Modifier.padding(14.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Total", fontWeight = FontWeight.Bold)
                            Text(
                                Money.fmt(receipt?.total ?: 0.0),
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }

            item {
                Text(
                    "${items.size} ITEMS",
                    fontWeight = FontWeight.ExtraBold,
                    style = MaterialTheme.typography.titleSmall,
                    letterSpacing = 1.sp
                )
            }

            items(items, key = { it.id }) { item ->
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
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                item.description,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(Money.fmt(item.lineTotal),
                                style = MaterialTheme.typography.bodyMedium)
                        }
                        Spacer(Modifier.height(6.dp))
                        Surface(
                            color = tagContainerColor,
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp),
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
                                onClick = {
                                    vm.updateItemTag(item, null, null, null)
                                    menuOpen = false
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
                                            vm.updateItemProject(item, p.id, item.phase)
                                            menuOpen = false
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
                                        vm.updateItemShopCategory(item, cat)
                                        menuOpen = false
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TaxHandoffSummaryView(
    receipts: List<ReceiptEntity>,
    projects: List<ProjectEntity>,
    vm: ReceiptViewModel,
    modifier: Modifier = Modifier
) {
    val fmt = remember { SimpleDateFormat("MMM d, yyyy", Locale.US) }
    var allItems by remember { mutableStateOf<List<ReceiptItemEntity>>(emptyList()) }

    LaunchedEffect(receipts) {
        val list = mutableListOf<ReceiptItemEntity>()
        for (r in receipts) {
            list.addAll(vm.getItems(r.id))
        }
        allItems = list
    }

    val shopItems = remember(allItems) { allItems.filter { it.shopCategory != null } }
    val projectItems = remember(allItems) { allItems.filter { it.projectId != null } }

    val shopTotal = remember(shopItems) { shopItems.sumOf { it.lineTotal } }
    val projectTotal = remember(projectItems) { projectItems.sumOf { it.lineTotal } }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                )
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        "ACCOUNTANT TAX HANDOFF SUMMARY",
                        fontWeight = FontWeight.ExtraBold,
                        style = MaterialTheme.typography.titleMedium,
                        letterSpacing = 1.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Every tagged item references its original receipt vendor, date, total, and receipt image for IRS compliance.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("SHOP OVERHEAD", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            Text(Money.fmt(shopTotal), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.tertiary)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("PROJECT MATERIALS", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            Text(Money.fmt(projectTotal), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }

        // ─── 1. Shop Categories Breakdown ────────────────────────────────────
        item {
            Text(
                "🏪 SHOP / BUSINESS OVERHEAD",
                fontWeight = FontWeight.ExtraBold,
                style = MaterialTheme.typography.titleSmall,
                letterSpacing = 1.sp,
                color = MaterialTheme.colorScheme.tertiary
            )
        }

        items(ShopCategories.ALL) { category ->
            val catItems = shopItems.filter { it.shopCategory == category }
            val catTotal = catItems.sumOf { it.lineTotal }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${ShopCategories.icon(category)} ${ShopCategories.label(category)} (${catItems.size})",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            Money.fmt(catTotal),
                            fontWeight = FontWeight.ExtraBold,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }

                    if (catItems.isEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "No items tagged to ${ShopCategories.label(category)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Spacer(Modifier.height(8.dp))
                        HorizontalDivider()
                        Spacer(Modifier.height(8.dp))
                        catItems.forEach { item ->
                            val parentReceipt = receipts.firstOrNull { it.id == item.receiptId }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        item.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        Money.fmt(item.lineTotal),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                if (parentReceipt != null) {
                                    val dateStr = fmt.format(Date(parentReceipt.purchaseDate))
                                    val imgName = if (parentReceipt.imagePath.isNotBlank()) File(parentReceipt.imagePath).name else "No image"
                                    Text(
                                        "Receipt: ${parentReceipt.vendor.ifBlank { "Receipt" }} · $dateStr · Total: ${Money.fmt(parentReceipt.total)} · Image: $imgName",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // ─── 2. Project Materials Breakdown ──────────────────────────────────
        item {
            Spacer(Modifier.height(8.dp))
            Text(
                "📁 JOB-COSTED PROJECT MATERIALS",
                fontWeight = FontWeight.ExtraBold,
                style = MaterialTheme.typography.titleSmall,
                letterSpacing = 1.sp,
                color = MaterialTheme.colorScheme.primary
            )
        }

        items(projects) { project ->
            val pItems = projectItems.filter { it.projectId == project.id }
            val pTotal = pItems.sumOf { it.lineTotal }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            project.name,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            Money.fmt(pTotal),
                            fontWeight = FontWeight.ExtraBold,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    if (pItems.isEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "No receipts tagged to this project",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Spacer(Modifier.height(8.dp))
                        HorizontalDivider()
                        Spacer(Modifier.height(8.dp))
                        pItems.forEach { item ->
                            val parentReceipt = receipts.firstOrNull { it.id == item.receiptId }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        item.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        Money.fmt(item.lineTotal),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                if (parentReceipt != null) {
                                    val dateStr = fmt.format(Date(parentReceipt.purchaseDate))
                                    val imgName = if (parentReceipt.imagePath.isNotBlank()) File(parentReceipt.imagePath).name else "No image"
                                    Text(
                                        "Receipt: ${parentReceipt.vendor.ifBlank { "Receipt" }} · $dateStr · Total: ${Money.fmt(parentReceipt.total)} · Image: $imgName",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
