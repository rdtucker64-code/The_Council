package com.dmgallery.campfire

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun KiwixDownloaderScreen(
    vm: ChatViewModel,
    onNavigateHome: () -> Unit
) {
    val context = LocalContext.current
    val downloadStates by DownloadState.states.collectAsState()

    var searchQuery by rememberSaveable { mutableStateOf("wikipedia") }
    var selectedLang by rememberSaveable { mutableStateOf("eng") }
    var catalogItems by remember { mutableStateOf<List<KiwixCatalogItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()

    fun loadCatalog() {
        scope.launch {
            isLoading = true
            val items = KiwixCatalogFetcher.fetchCatalog(searchQuery, selectedLang)
            catalogItems = items
            isLoading = false
        }
    }

    LaunchedEffect(selectedLang) {
        loadCatalog()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Kiwix Online ZIM Catalog", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateHome) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { loadCatalog() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh catalog")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Search Input Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search catalog (e.g. wikipedia, medical)...") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    shape = RoundedCornerShape(0.dp)
                )

                Button(
                    onClick = { loadCatalog() },
                    shape = RoundedCornerShape(0.dp)
                ) {
                    Text("Search")
                }
            }

            // Language Filter Chips
            Text(
                "Filter Language:",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold
            )

            val languages = listOf(
                "all" to "Any",
                "eng" to "English",
                "spa" to "Spanish",
                "fra" to "French",
                "deu" to "German"
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                languages.forEach { (code, label) ->
                    FilterChip(
                        selected = selectedLang.equals(code, ignoreCase = true),
                        onClick = { selectedLang = code },
                        label = { Text(label) },
                        shape = RoundedCornerShape(0.dp)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

            if (isLoading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text("Querying Kiwix online catalog...", style = MaterialTheme.typography.bodySmall)
                    }
                }
            } else if (catalogItems.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "No ZIM archives found matching '$searchQuery'. Try another query or language.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(catalogItems, key = { it.id }) { item ->
                        val entryId = "zim_${Math.abs(item.id.hashCode())}"
                        val catalogEntry = ModelCatalogEntry(
                            id = entryId,
                            displayName = item.title,
                            kind = ModelKind.ZIM,
                            files = listOf(
                                ModelFileSpec(
                                    url = item.downloadUrl,
                                    fileName = item.fileName,
                                    expectedSize = item.sizeBytes
                                )
                            ),
                            unzip = false,
                            creditText = "Kiwix ZIM Archive (${item.title})",
                            relativeSubDir = "models/kiwix"
                        )

                        val downloadItemState = downloadStates[entryId] ?: DownloadState.get(entryId)
                        val filesDir = context.getExternalFilesDir(null) ?: context.filesDir
                        val isInstalled = ModelDownloadService.isInstalled(filesDir, catalogEntry) ||
                            ZimArchiveManager.findAllZimFiles(context).any { it.name.equals(item.fileName, ignoreCase = true) }

                        val sizeMb = String.format(Locale.US, "%.1f MB", item.sizeBytes / (1024.0 * 1024.0))
                        val sizeGb = String.format(Locale.US, "%.2f GB", item.sizeBytes / (1024.0 * 1024.0 * 1024.0))
                        val sizeStr = if (item.sizeBytes >= 1024L * 1024L * 1024L) sizeGb else sizeMb

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(0.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        item.title,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )

                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier.padding(start = 8.dp)
                                    ) {
                                        Text(
                                            item.lang.uppercase(),
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }

                                Text(
                                    item.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "Size: $sizeStr",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.outline
                                    )

                                    if (isInstalled) {
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = MaterialTheme.colorScheme.tertiaryContainer
                                        ) {
                                            Text(
                                                "Installed",
                                                style = MaterialTheme.typography.labelMedium,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer
                                            )
                                        }
                                    } else if (downloadItemState.status == DownloadStatus.DOWNLOADING) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                            Text(
                                                downloadItemState.message,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    } else {
                                        Button(
                                            onClick = {
                                                ModelCatalog.addDynamicEntry(catalogEntry)
                                                vm.trackDownloadStarted(item.downloadUrl)
                                                val intent = Intent(context, ModelDownloadService::class.java).apply {
                                                    putExtra(ModelDownloadService.EXTRA_ACTION, ModelDownloadService.ACTION_START)
                                                    putExtra(ModelDownloadService.EXTRA_MODEL_ID, catalogEntry.id)
                                                }
                                                ContextCompat.startForegroundService(context, intent)
                                            },
                                            shape = RoundedCornerShape(0.dp)
                                        ) {
                                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Download")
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
