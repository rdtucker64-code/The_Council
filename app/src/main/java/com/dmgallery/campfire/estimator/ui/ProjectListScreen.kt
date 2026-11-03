@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.dmgallery.campfire.estimator.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dmgallery.campfire.estimator.Money
import com.dmgallery.campfire.estimator.ProjectEntity
import com.dmgallery.campfire.estimator.ProjectStatus

import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectListScreen(
    projects: List<ProjectEntity>,
    onOpenProject: (String) -> Unit,
    onOpenArchives: () -> Unit = {},
    onDeleteProject: (String) -> Unit = {},
    onDeleteAllProjects: () -> Unit = {},
    onBack: () -> Unit
) {
    var filter by remember { mutableStateOf<String?>(null) }
    var projectToDelete by remember { mutableStateOf<ProjectEntity?>(null) }
    var showDeleteAllConfirm by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }

    val shown = remember(projects, filter) {
        when (filter) {
            ProjectStatus.ACTIVE -> projects.filter { it.status == ProjectStatus.ACTIVE }
            ProjectStatus.COMPLETE -> projects.filter {
                it.status == ProjectStatus.COMPLETE || it.status == ProjectStatus.ARCHIVED
            }
            else -> projects
        }
    }

    if (projectToDelete != null) {
        AlertDialog(
            onDismissRequest = { projectToDelete = null },
            title = { Text("Delete Project?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Are you sure you want to delete \"${projectToDelete!!.name}\"? This will delete the project, estimates, lines, and attached photos. Any receipts will be kept safe and only untagged from this project.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val p = projectToDelete
                        projectToDelete = null
                        if (p != null) onDeleteProject(p.id)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { projectToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showDeleteAllConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteAllConfirm = false },
            title = { Text("Delete All Projects?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Are you sure you want to delete all ${projects.size} projects? Estimates, lines, and project photos will be removed. All receipt data will remain intact (untagged).")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteAllConfirm = false
                        onDeleteAllProjects()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete All", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAllConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("PROJECTS", fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = onOpenArchives) {
                        Icon(Icons.Default.Archive, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("ARCHIVE", fontWeight = FontWeight.Bold)
                    }
                    if (projects.isNotEmpty()) {
                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Options")
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Delete All Projects", color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = {
                                        Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        showDeleteAllConfirm = true
                                    }
                                )
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text("All") })
                FilterChip(
                    selected = filter == ProjectStatus.ACTIVE,
                    onClick = { filter = ProjectStatus.ACTIVE },
                    label = { Text("Active") }
                )
                FilterChip(
                    selected = filter == ProjectStatus.COMPLETE,
                    onClick = { filter = ProjectStatus.COMPLETE },
                    label = { Text("Completed") }
                )
            }

            if (shown.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "No projects yet.\nCreate an estimate to start one.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(shown, key = { it.id }) { p ->
                        ProjectRow(
                            project = p,
                            onClick = { onOpenProject(p.id) },
                            onDelete = { projectToDelete = p }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectRow(
    project: ProjectEntity,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(14.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    project.name,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StatusChip(project.status)
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Delete project",
                            tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            if (project.clientName.isNotBlank()) {
                Text(
                    project.clientName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("QUOTED", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(Money.fmt(project.quotedTotal), fontWeight = FontWeight.Bold)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("ACTUAL MATERIAL", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        Money.fmt(project.actualMaterialCost),
                        fontWeight = FontWeight.Bold,
                        color = varianceColor(project)
                    )
                }
            }
        }
    }
}

@Composable
fun StatusChip(status: String) {
    val (label, color) = when (status) {
        ProjectStatus.ACTIVE -> "Active" to MaterialTheme.colorScheme.primary
        ProjectStatus.COMPLETE -> "Complete" to MaterialTheme.colorScheme.tertiary
        ProjectStatus.ARCHIVED -> "Archived" to MaterialTheme.colorScheme.outline
        ProjectStatus.ESTIMATING -> "Estimating" to MaterialTheme.colorScheme.secondary
        else -> "Draft" to MaterialTheme.colorScheme.outline
    }
    Surface(
        color = color.copy(alpha = 0.15f),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp)
    ) {
        Text(
            label.uppercase(),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}

/**
 * Red when receipts have blown past the quoted material allowance. This is the
 * single most useful number on the screen, so it gets a colour, not just a figure.
 */
@Composable
private fun varianceColor(project: ProjectEntity): androidx.compose.ui.graphics.Color {
    if (project.quotedTotal <= 0.0) return MaterialTheme.colorScheme.onSurface
    val ratio = project.actualMaterialCost / project.quotedTotal
    return when {
        ratio > 0.9 -> MaterialTheme.colorScheme.error
        ratio > 0.7 -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurface
    }
}
