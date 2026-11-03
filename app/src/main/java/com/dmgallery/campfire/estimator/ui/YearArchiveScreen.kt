package com.dmgallery.campfire.estimator.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.dmgallery.campfire.estimator.Money
import com.dmgallery.campfire.estimator.YearArchiveEntity
import java.io.File
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YearArchiveScreen(
    archives: List<YearArchiveEntity>,
    onArchiveCurrentYear: (year: Int, title: String) -> Unit,
    onDeleteArchive: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var showArchiveDialog by remember { mutableStateOf(false) }
    var selectedArchiveForSummary by remember { mutableStateOf<YearArchiveEntity?>(null) }

    val currentYear = remember { Calendar.getInstance().get(Calendar.YEAR) }
    var archiveTitleInput by remember { mutableStateOf("Year $currentYear Complete Handoff") }

    if (showArchiveDialog) {
        AlertDialog(
            onDismissRequest = { showArchiveDialog = false },
            title = { Text("Archive Current Work & Clear Slate?") },
            text = {
                Column {
                    Text(
                        "This will generate a compressed archive (ZIP) containing all tax reports, " +
                        "receipt images, and project breakdowns, and clear the active database for a fresh year."
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = archiveTitleInput,
                        onValueChange = { archiveTitleInput = it },
                        label = { Text("Archive Title") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showArchiveDialog = false
                        onArchiveCurrentYear(currentYear, archiveTitleInput.ifBlank { "Year $currentYear Archive" })
                    }
                ) {
                    Text("CONFIRM & CLEAR SLATE", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showArchiveDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    selectedArchiveForSummary?.let { archive ->
        var summaryText by remember { mutableStateOf("Loading summary...") }
        LaunchedEffect(archive) {
            val txtFile = File(context.filesDir, "archives/${archive.year}/ACCOUNTANT_SUMMARY_${archive.year}.txt")
            summaryText = if (txtFile.exists()) txtFile.readText() else "Summary file not found at ${txtFile.absolutePath}"
        }

        AlertDialog(
            onDismissRequest = { selectedArchiveForSummary = null },
            title = { Text("ACCOUNTANT SUMMARY - YEAR ${archive.year}") },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(summaryText, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedArchiveForSummary = null }) {
                    Text("CLOSE")
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("YEAR ARCHIVES", fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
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
                            "ACCOUNTANT YEAR-END ARCHIVER",
                            fontWeight = FontWeight.ExtraBold,
                            style = MaterialTheme.typography.titleMedium,
                            letterSpacing = 1.sp
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Archive current projects and receipts into a compressed ZIP file for your accountant, " +
                            "and start a clean slate for the new year. Cost book pricing intelligence will be preserved.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = { showArchiveDialog = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(0.dp)
                        ) {
                            Icon(Icons.Default.Archive, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("ARCHIVE CURRENT WORK & CLEAR SLATE", fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }

            item {
                Text(
                    "PAST YEAR ARCHIVES (${archives.size})",
                    fontWeight = FontWeight.ExtraBold,
                    style = MaterialTheme.typography.titleSmall,
                    letterSpacing = 1.sp
                )
            }

            if (archives.isEmpty()) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Box(Modifier.padding(24.dp), contentAlignment = Alignment.Center) {
                            Text(
                                "No year archives created yet.\nArchive current work when you're ready to hand off to your accountant.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(archives, key = { it.id }) { archive ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "YEAR ${archive.year} ARCHIVE",
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    archive.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text("Quoted Revenue", style = MaterialTheme.typography.labelSmall)
                                    Text(Money.fmt(archive.totalRevenue), fontWeight = FontWeight.Bold)
                                }
                                Column {
                                    Text("Material Actuals", style = MaterialTheme.typography.labelSmall)
                                    Text(Money.fmt(archive.totalMaterialActuals), fontWeight = FontWeight.Bold)
                                }
                                Column {
                                    Text("Shop Overhead", style = MaterialTheme.typography.labelSmall)
                                    Text(Money.fmt(archive.totalShopOverhead), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.tertiary)
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "${archive.projectCount} project(s) · ${archive.receiptCount} receipt(s)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { selectedArchiveForSummary = archive },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("VIEW SUMMARY")
                                }
                                Button(
                                    onClick = {
                                        shareArchiveZip(context, File(archive.archiveZipPath))
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("SHARE ZIP")
                                }
                                IconButton(onClick = { onDeleteArchive(archive.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete Archive", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun shareArchiveZip(context: Context, zipFile: File) {
    if (!zipFile.exists()) return
    runCatching {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            zipFile
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share Accountant Archive ZIP"))
    }
}