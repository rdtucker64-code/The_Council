package com.dmgallery.campfire

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KiwixLibraryScreen(
    vm: ChatViewModel,
    onNavigateHome: () -> Unit
) {
    var books by remember { mutableStateOf<List<KiwixBook>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedTabCategory by remember { mutableStateOf("All") }

    val scope = rememberCoroutineScope()

    fun fetchBooks() {
        scope.launch {
            loading = true
            errorMessage = null
            try {
                val savedMap = vm.kiwixBookDao.getAllList().associate { it.bookName to it.category }
                books = KiwixClient.getBooks(savedMap, forceRefresh = true)
            } catch (e: Exception) {
                errorMessage = e.message ?: "Failed to connect to Kiwix server on localhost:8888"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        fetchBooks()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Kiwix Library Manager", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateHome) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { fetchBooks() }) {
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Status Info Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Book,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            "Local Kiwix Server (127.0.0.1:8888)",
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            "Assign books to categories (Shop, Medical, General) to target search queries.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text("Fetching catalog from http://127.0.0.1:8888...", style = MaterialTheme.typography.bodySmall)
                    }
                }
            } else if (errorMessage != null) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            "Connection Error",
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            "Could not connect to Kiwix server on http://127.0.0.1:8888: $errorMessage",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Button(onClick = { fetchBooks() }) {
                            Text("Retry Connection")
                        }
                    }
                }
            } else {
                // Search bar
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Search books by title or ID...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )

                // Category Filter Tabs
                val tabs = listOf("All", "Shop", "Medical", "General", "Unassigned")
                PrimaryScrollableTabRow(
                    selectedTabIndex = tabs.indexOf(selectedTabCategory).coerceAtLeast(0),
                    edgePadding = 0.dp
                ) {
                    tabs.forEach { tab ->
                        Tab(
                            selected = selectedTabCategory == tab,
                            onClick = { selectedTabCategory = tab },
                            text = { Text(tab) }
                        )
                    }
                }

                val filteredBooks = books.filter { book ->
                    val matchesSearch = searchQuery.isBlank() ||
                            book.title.contains(searchQuery, ignoreCase = true) ||
                            book.name.contains(searchQuery, ignoreCase = true)

                    val matchesCategory = when (selectedTabCategory) {
                        "All" -> true
                        "Unassigned" -> book.category.isNullOrBlank()
                        else -> book.category.equals(selectedTabCategory, ignoreCase = true)
                    }

                    matchesSearch && matchesCategory
                }.sortedBy { it.category.isNullOrBlank() }

                if (filteredBooks.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "No books found matching criteria.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(filteredBooks, key = { it.name }) { book ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (book.category.isNullOrBlank())
                                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f)
                                    else
                                        MaterialTheme.colorScheme.surfaceVariant
                                )
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        book.title,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                    Text(
                                        "ID: ${book.name}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.outline
                                    )
                                    Spacer(Modifier.height(8.dp))

                                    Text(
                                        "Assign Category:",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val categories = listOf("Shop", "Medical", "General")
                                        categories.forEach { cat ->
                                            val isSelected = book.category.equals(cat, ignoreCase = true)
                                            FilterChip(
                                                selected = isSelected,
                                                onClick = {
                                                    scope.launch {
                                                        val newCat = if (isSelected) "" else cat
                                                        vm.kiwixBookDao.save(KiwixBookEntity(book.name, newCat))
                                                        val savedMap = vm.kiwixBookDao.getAllList().associate { it.bookName to it.category }
                                                        books = KiwixClient.getBooks(savedMap, forceRefresh = true)
                                                    }
                                                },
                                                label = { Text(cat) }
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
