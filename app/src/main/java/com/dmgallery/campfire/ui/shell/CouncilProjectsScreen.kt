package com.dmgallery.campfire.ui.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dmgallery.campfire.CampaignEntity
import com.dmgallery.campfire.DatabaseProvider
import com.dmgallery.campfire.estimator.ProjectEntity

/**
 * Phase 1 Projects shell tab: read-only overview of existing long-horizon spaces
 * (Estimator jobs, D&D campaigns, Personal Projects) routing through existing module doors.
 * Full unified project workspaces & linked side chats arrive in Phase 4.
 */
@Composable
fun CouncilProjectsScreen(
    ownerName: String,
    estimatorProjects: List<ProjectEntity>,
    campaigns: List<CampaignEntity>,
    onSelectTab: (CouncilShellTab) -> Unit,
    onOpenDrawer: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenEstimatorProject: (String) -> Unit,
    onOpenEstimatorHome: () -> Unit,
    onOpenCampaign: (String) -> Unit,
    onOpenCampaignList: () -> Unit,
    onOpenPersonalProjects: (String?) -> Unit
) {
    val context = LocalContext.current
    val db = remember { DatabaseProvider.get(context) }
    val personalProjects by db.personalProjectDao().observeActive().collectAsState(initial = emptyList())

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CouncilTopPillBar(
                selectedTab = CouncilShellTab.PROJECTS,
                ownerName = ownerName,
                onSelectTab = onSelectTab,
                onOpenDrawer = onOpenDrawer,
                onOpenSettings = onOpenSettings
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "PROJECTS",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Active Spaces",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Jobs, campaigns, and personal builds in progress.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 1. Estimator jobs
            SectionHeaderRow(
                title = "ESTIMATOR JOBS",
                actionLabel = "Open Estimator",
                onAction = onOpenEstimatorHome
            )
            if (estimatorProjects.isEmpty()) {
                CouncilFeedCard(onClick = onOpenEstimatorHome) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "No jobs on file yet",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Start an estimate or log a receipt in Cost Estimator.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        CouncilVerbChip(verb = "Open", accent = true)
                    }
                }
            } else {
                estimatorProjects.take(5).forEach { job ->
                    CouncilFeedCard(onClick = { onOpenEstimatorProject(job.id) }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = job.name.ifBlank { "Untitled Job" },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val detail = listOfNotNull(
                                    job.clientName.takeIf { it.isNotBlank() },
                                    job.status.takeIf { it.isNotBlank() }?.lowercase()?.replaceFirstChar { it.uppercase() }
                                ).joinToString(" · ")
                                Text(
                                    text = detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            CouncilVerbChip(verb = "Review", accent = true)
                        }
                    }
                }
            }

            // 2. D&D Campaigns
            SectionHeaderRow(
                title = "D&D CAMPAIGNS",
                actionLabel = "All Campaigns",
                onAction = onOpenCampaignList
            )
            if (campaigns.isEmpty()) {
                CouncilFeedCard(onClick = onOpenCampaignList) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "No campaigns yet",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Build a new adventure or resume an existing table.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        CouncilVerbChip(verb = "Create")
                    }
                }
            } else {
                campaigns.take(4).forEach { camp ->
                    CouncilFeedCard(onClick = { onOpenCampaign(camp.id) }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = camp.name.ifBlank { "Untitled Campaign" },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = camp.premise.ifBlank { "Open campaign hub" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            CouncilVerbChip(verb = "Play")
                        }
                    }
                }
            }

            // 3. Personal Projects
            SectionHeaderRow(
                title = "PERSONAL PROJECTS",
                actionLabel = "Manage",
                onAction = { onOpenPersonalProjects(null) }
            )
            if (personalProjects.isEmpty()) {
                CouncilFeedCard(onClick = { onOpenPersonalProjects(null) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "No personal projects tracked",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Add weekend builds or recurring reminders.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        CouncilVerbChip(verb = "Open")
                    }
                }
            } else {
                personalProjects.take(4).forEach { proj ->
                    CouncilFeedCard(onClick = { onOpenPersonalProjects(proj.id) }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = proj.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (proj.note.isNotBlank()) {
                                    Text(
                                        text = proj.note,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            CouncilVerbChip(verb = "Review")
                        }
                    }
                }
            }

            // Honest Phase 1 shell note
            CouncilFeedCard(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            ) {
                Text(
                    text = "Phase 1 Shell Preview",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Unified project folders with linked side chats and shared context are planned for Phase 4. All items above open their existing workspaces directly.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SectionHeaderRow(
    title: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 4.dp)
        )
        TextButton(onClick = onAction) {
            Text(actionLabel, style = MaterialTheme.typography.labelMedium)
        }
    }
}
