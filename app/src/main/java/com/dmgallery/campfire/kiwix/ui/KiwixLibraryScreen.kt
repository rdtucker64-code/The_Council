package com.dmgallery.campfire

import android.app.Application
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class InstalledZimBook(
    val file: File,
    val name: String,
    val sizeText: String,
    val assignedCategory: String
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun KiwixLibraryScreen(
    vm: ChatViewModel,
    onNavigateHome: () -> Unit,
    onNavigateToDownloader: () -> Unit,
    onNavigateToReader: (String?) -> Unit
) {
    val context = LocalContext.current
    val downloadStates by DownloadState.states.collectAsState()

    var newCategoryText by rememberSaveable { mutableStateOf("") }
    var installedZims by remember { mutableStateOf<List<InstalledZimBook>>(emptyList()) }
    var isScanning by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()

    fun scanLocalZimFiles() {
        isScanning = true
        scope.launch(Dispatchers.IO) {
            try {
                val foundFiles = ZimArchiveManager.findAllZimFiles(context)

                val savedMap = try {
                    vm.kiwixBookDao.getAllList().associate { it.bookName to it.category }
                } catch (_: Exception) {
                    emptyMap()
                }

                val zims = foundFiles.map { file ->
                    val sizeMb = String.format(Locale.US, "%.1f MB", file.length() / (1024.0 * 1024.0))
                    val sizeGb = String.format(Locale.US, "%.2f GB", file.length() / (1024.0 * 1024.0 * 1024.0))
                    val sizeStr = if (file.length() >= 1024L * 1024L * 1024L) sizeGb else sizeMb

                    InstalledZimBook(
                        file = file,
                        name = file.name,
                        sizeText = sizeStr,
                        assignedCategory = savedMap[file.name] ?: ""
                    )
                }

                withContext(Dispatchers.Main) {
                    installedZims = zims
                }
            } catch (e: Exception) {
                android.util.Log.e("KiwixLibrary", "Error scanning ZIM files", e)
            } finally {
                withContext(Dispatchers.Main) {
                    isScanning = false
                }
            }
        }
    }

    LaunchedEffect(vm.kiwixCategories, downloadStates) {
        scanLocalZimFiles()
    }

    val importZimLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { selectedUri ->
            isScanning = true
            scope.launch(Dispatchers.IO) {
                try {
                    var fileName = "imported_${System.currentTimeMillis()}.zim"
                    if (selectedUri.scheme == "content") {
                        context.contentResolver.query(selectedUri, null, null, null, null)?.use { cursor ->
                            val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                            if (nameIndex != -1 && cursor.moveToFirst()) {
                                val fName = cursor.getString(nameIndex)
                                if (!fName.isNullOrBlank()) fileName = fName
                            }
                        }
                    } else if (selectedUri.scheme == "file") {
                        selectedUri.path?.let { p ->
                            val fName = File(p).name
                            if (fName.isNotBlank()) fileName = fName
                        }
                    }

                    val targetDir = File(context.getExternalFilesDir(null), "models/kiwix")
                    if (!targetDir.exists()) {
                        targetDir.mkdirs()
                    }

                    val destinationFile = File(targetDir, fileName)
                    context.contentResolver.openInputStream(selectedUri)?.use { input ->
                        java.io.FileOutputStream(destinationFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                } catch (e: Exception) {
                    android.util.Log.e("KiwixLibrary", "Error importing ZIM file", e)
                } finally {
                    withContext(Dispatchers.Main) {
                        scanLocalZimFiles()
                    }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Kiwix Library & Categories", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateHome) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { scanLocalZimFiles() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // TOP SECTION: Native Reader & Model Manager Actions
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(0.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.MenuBook,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                "Native Kiwix ZIM Reader",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "Read offline ZIM archives locally using native libzim integration",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onNavigateToReader(null) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(0.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.Book, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Read Library", style = MaterialTheme.typography.labelMedium)
                        }

                        OutlinedButton(
                            onClick = onNavigateToDownloader,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(0.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Download ZIMs", style = MaterialTheme.typography.labelMedium)
                        }

                        OutlinedButton(
                            onClick = { importZimLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(0.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Import .ZIM File", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            // MIDDLE SECTION: Category Manager
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(0.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Category,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Category Manager",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Add custom category row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = newCategoryText,
                            onValueChange = { newCategoryText = it },
                            placeholder = { Text("New category name (e.g. History)") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            shape = RoundedCornerShape(0.dp)
                        )

                        Button(
                            onClick = {
                                if (newCategoryText.isNotBlank()) {
                                    vm.addKiwixCategory(newCategoryText)
                                    newCategoryText = ""
                                }
                            },
                            enabled = newCategoryText.isNotBlank(),
                            shape = RoundedCornerShape(0.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Add")
                            Spacer(Modifier.width(4.dp))
                            Text("Add")
                        }
                    }

                    // Existing Category chips
                    Text(
                        "Active Knowledge Categories:",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        vm.kiwixCategories.forEach { categoryEntity ->
                            val isDefault = categoryEntity.name.equals("General", ignoreCase = true)
                            InputChip(
                                selected = true,
                                onClick = { },
                                label = { Text(categoryEntity.name) },
                                trailingIcon = if (!isDefault) {
                                    {
                                        IconButton(
                                            onClick = { vm.deleteKiwixCategory(categoryEntity.name) },
                                            modifier = Modifier.size(18.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Delete,
                                                contentDescription = "Delete category",
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                } else null,
                                shape = RoundedCornerShape(0.dp)
                            )
                        }
                    }
                }
            }

            // BOTTOM SECTION: Local Installed ZIM Library
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(0.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        "Installed ZIM Archives (${installedZims.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )

                    if (isScanning) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    } else if (installedZims.isEmpty()) {
                        Text(
                            "No local .zim files found. Use 'Download ZIMs' above to download reference archives.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    } else {
                        installedZims.forEach { zimBook ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(0.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        zimBook.name,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Text(
                                        "Size: ${zimBook.sizeText} • Path: ${zimBook.file.absolutePath}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.outline
                                    )

                                    Text(
                                        "Assigned Category:",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold
                                    )

                                    var menuExpanded by remember { mutableStateOf(false) }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box {
                                                OutlinedButton(
                                                    onClick = { menuExpanded = true },
                                                    shape = RoundedCornerShape(0.dp)
                                                ) {
                                                    Text(if (zimBook.assignedCategory.isBlank()) "Unassigned" else zimBook.assignedCategory)
                                                }

                                                DropdownMenu(
                                                    expanded = menuExpanded,
                                                    onDismissRequest = { menuExpanded = false }
                                                ) {
                                                    DropdownMenuItem(
                                                        text = { Text("Unassigned") },
                                                        onClick = {
                                                            menuExpanded = false
                                                            vm.assignKiwixBookCategory(zimBook.name, "")
                                                            scanLocalZimFiles()
                                                        }
                                                    )
                                                    vm.kiwixCategories.forEach { cat ->
                                                        DropdownMenuItem(
                                                            text = { Text(cat.name) },
                                                            onClick = {
                                                                menuExpanded = false
                                                                vm.assignKiwixBookCategory(zimBook.name, cat.name)
                                                                scanLocalZimFiles()
                                                            }
                                                        )
                                                    }
                                                }
                                            }

                                            Button(
                                                onClick = { onNavigateToReader("https://campfire.zim/${android.net.Uri.encode(zimBook.name)}/__main__") },
                                                shape = RoundedCornerShape(0.dp)
                                            ) {
                                                Icon(Icons.Default.Book, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Open in Reader", style = MaterialTheme.typography.labelMedium)
                                            }
                                        }

                                        IconButton(
                                            onClick = {
                                                vm.deleteZimFile(zimBook.file)
                                                scanLocalZimFiles()
                                            }
                                        ) {
                                            Icon(
                                                Icons.Default.Delete,
                                                contentDescription = "Delete ZIM file",
                                                tint = MaterialTheme.colorScheme.error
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
