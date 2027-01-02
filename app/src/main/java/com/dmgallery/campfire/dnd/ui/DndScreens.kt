package com.dmgallery.campfire.dnd.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dmgallery.campfire.*
import com.dmgallery.campfire.dnd.LayoutLabKind

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DndListScreen(
    vm: ChatViewModel,
    onNavigateHome: () -> Unit,
    onOpenCampaign: (String) -> Unit,
    onBuild: () -> Unit,
    onOpenBuild: (String) -> Unit,
    onOpenSession0: (String) -> Unit = onOpenBuild,
    onOpenDevEpisode: (String) -> Unit = {},
    onOpenLayoutLabSample: (LayoutLabKind, Long) -> Unit = { _, _ -> }
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val isDebugBuild = remember(ctx) { EpisodeRunner.isDebugBuild(ctx) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<CampaignEntity?>(null) }
    var showLayoutLab by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("D&D", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateHome) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { creating = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Blank campaign")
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
            HomeBigButton(
                text = "CREATE A CAMPAIGN",
                onClick = onBuild
            )

            if (isDebugBuild) {
                OutlinedButton(
                    onClick = {
                        vm.launchDevEpisodeSkeleton(
                            skeleton = BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON,
                            onOpened = onOpenDevEpisode
                        )
                    },
                    enabled = !vm.busy,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(0.dp)
                ) {
                    Text("DEV: Launch Murder Mystery (No LLM)", fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = {
                        vm.launchDevFactionSeason(onOpened = onOpenDevEpisode)
                    },
                    enabled = !vm.busy,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(0.dp)
                ) {
                    Text("DEV: Launch Faction Arc Town (No LLM)", fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = { showLayoutLab = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(0.dp)
                ) {
                    Text("DEV: Layout Lab (Random Rooms)", fontWeight = FontWeight.SemiBold)
                }
            }

            Text(
                "Campaigns",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 8.dp)
            )

            if (vm.campaigns.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(0.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "No campaigns yet. Tap 'Create a campaign' above to start one.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            } else {
                vm.campaigns.forEach { campaign ->
                    Card(
                        onClick = {
                            when {
                                campaign.inSession0Draft() -> onOpenSession0(campaign.id)
                                campaign.buildIncomplete() -> onOpenBuild(campaign.id)
                                else -> onOpenCampaign(campaign.id)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(0.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    campaign.name,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (campaign.inSession0Draft()) {
                                    Text(
                                        "Session 0 draft. Tap to continue brainstorming.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                } else if (campaign.buildIncomplete()) {
                                    val resumability = CampaignBuilder.assessResumability(campaign)
                                    val statusText = when (resumability) {
                                        is CampaignBuilder.BuildResumability.Resumable ->
                                            "Build unfinished (${resumability.completedCount}/${resumability.totalCount} steps). Tap to resume."
                                        is CampaignBuilder.BuildResumability.LegacyUnresumable ->
                                            "Build incomplete (cannot resume). Tap to restart or discard."
                                        CampaignBuilder.BuildResumability.Complete ->
                                            "Build unfinished."
                                    }
                                    Text(
                                        statusText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                if (campaign.premise.isNotBlank()) {
                                    Text(
                                        campaign.premise,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    "Updated ${formatTimestamp(campaign.updatedAt)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }
                            IconButton(onClick = { deleting = campaign }) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Delete campaign",
                                    tint = MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLayoutLab && isDebugBuild) {
        LayoutLabDialog(
            onDismiss = { showLayoutLab = false },
            onOpenWalkable = { kind, seed ->
                showLayoutLab = false
                onOpenLayoutLabSample(kind, seed)
            }
        )
    }

    if (creating) {
        CampaignDialog(
            campaign = null,
            onDismiss = { creating = false },
            onSave = { name, premise ->
                vm.saveCampaign(null, name, premise)
                creating = false
            }
        )
    }

    deleting?.let { campaign ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this campaign?") },
            text = {
                Text("\"${campaign.name}\" and all of its notes, sessions and messages will be permanently deleted.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.deleteCampaign(campaign.id)
                        deleting = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    ),
                    shape = RoundedCornerShape(0.dp)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DndCampaignScreen(
    vm: ChatViewModel,
    onBack: () -> Unit,
    onOpenNotes: (String) -> Unit,
    onStartSession: () -> Unit,
    onOpenSession: (String) -> Unit
) {
    val campaign = vm.campaigns.firstOrNull { it.id == vm.selectedCampaignId }
    var editing by remember { mutableStateOf(false) }

    LaunchedEffect(campaign?.id) {
        if (campaign != null) {
            vm.loadCampaignState(campaign.id)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        campaign?.name ?: "Campaign",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (campaign != null) {
                        IconButton(onClick = { editing = true }) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit campaign")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (campaign == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Text("Campaign not found.", color = MaterialTheme.colorScheme.outline)
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (campaign.premise.isNotBlank()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Text(
                            campaign.premise,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }

                ActionCard(
                    title = "Play",
                    subtitle = if (vm.campaignChats.any { it.profileId == DM_PROFILE_ID }) "Resume your adventure" else "Start the adventure",
                    icon = Icons.Default.PlayArrow,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    onClick = {
                        if (vm.ready && !vm.busy) {
                            val existingPlaySession = vm.campaignChats.firstOrNull { it.profileId == DM_PROFILE_ID }
                            if (existingPlaySession != null) {
                                vm.openChat(existingPlaySession.id)
                                onOpenSession(existingPlaySession.id)
                            } else {
                                vm.startBuiltCampaign(campaign.id)
                                onStartSession()
                            }
                        }
                    }
                )

                ActionCard(
                    title = "DM Helper",
                    subtitle = "You run the game and Gemma assists",
                    icon = Icons.Default.Chat,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    onClick = {
                        if (vm.ready && !vm.busy) {
                            vm.startCampaignSession(campaign.id, HELPER_PROFILE_ID)
                            onStartSession()
                        }
                    }
                )

                ActionCard(
                    title = "Campaign Notes",
                    subtitle = "World, NPCs, locations, and the story so far",
                    icon = Icons.Default.Book,
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    onClick = { onOpenNotes(campaign.id) }
                )

                // Discovered Settlements & Shops
                val resolvedSettlements = vm.activeResolvedSettlements.ifEmpty {
                    vm.activeSettlements.map {
                        ResolvedSettlement(it, it.name, it.description, it.controllingFaction)
                    }
                }
                val resolvedShops = vm.activeResolvedShops.ifEmpty {
                    vm.activeShops.map {
                        ResolvedShop(it, it.name, it.shopkeeperName)
                    }
                }
                if (resolvedSettlements.isNotEmpty()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                "🗺️ Discovered Settlements & Shops",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )

                            resolvedSettlements.forEach { rs ->
                                val settlement = rs.settlement
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            "${rs.displayName} (${settlement.type})",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            "Region: ${settlement.region} • Faction: ${rs.controllingFactionName}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            rs.displayDescription,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )

                                        val localShops = resolvedShops.filter { it.shop.settlementId == settlement.id }
                                        if (localShops.isNotEmpty()) {
                                            Spacer(Modifier.height(4.dp))
                                            Text("Shops & Taverns:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                            localShops.forEach { rShop ->
                                                Text(
                                                    "• ${rShop.displayName} (${rShop.shop.type}) — Keeper: ${rShop.shopkeeperDisplayName}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                val helperChats = vm.campaignChats.filter { it.profileId == HELPER_PROFILE_ID }
                if (helperChats.isNotEmpty()) {
                    Text(
                        "DM Helper Sessions",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    helperChats.forEach { chat ->
                        RecentChatRowItem(
                            chat = chat,
                            onClick = { onOpenSession(chat.id) },
                            onDelete = { vm.deleteChat(chat.id) }
                        )
                    }
                }
            }
        }
    }

    if (editing && campaign != null) {
        CampaignDialog(
            campaign = campaign,
            onDismiss = { editing = false },
            onSave = { name, premise ->
                vm.saveCampaign(campaign.id, name, premise)
                editing = false
            }
        )
    }
}

@Composable
fun CampaignDialog(
    campaign: CampaignEntity?,
    onDismiss: () -> Unit,
    onSave: (name: String, premise: String) -> Unit
) {
    var name by rememberSaveable { mutableStateOf(campaign?.name ?: "") }
    var premise by rememberSaveable { mutableStateOf(campaign?.premise ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (campaign == null) "New campaign" else "Edit campaign") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Campaign name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = premise,
                    onValueChange = { premise = it },
                    label = { Text("Premise (genre, tone, the basic idea)") },
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, premise) },
                enabled = name.isNotBlank()
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DndBuilderScreen(
    vm: ChatViewModel,
    onBack: () -> Unit,
    onStarted: () -> Unit,
    onStartSession0: () -> Unit = onStarted
) {
    var name by rememberSaveable { mutableStateOf("") }
    var idea by rememberSaveable { mutableStateOf("") }
    var genres by remember { mutableStateOf(setOf<String>()) }
    var length by remember { mutableStateOf("Open world") }
    var ownCharacter by rememberSaveable { mutableStateOf(false) }

    val allGenres = listOf(
        "High fantasy", "Dark fantasy", "Murder mystery", "Cyberpunk", "Space opera",
        "Western", "Horror", "Political intrigue", "Post-apocalyptic", "Pirates"
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Build a Campaign", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                "Describe the game you want, as little or as much as you like. Gemma will build the world, setting skin, places, NPCs, " +
                        "and story first, then create your character and opening scene.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Campaign name (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = idea,
                onValueChange = { idea = it },
                label = { Text("Your idea (leave empty to be surprised)") },
                minLines = 5,
                maxLines = 12,
                modifier = Modifier.fillMaxWidth()
            )

            Text("Genre hints (optional)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                allGenres.forEach { g ->
                    FilterChip(
                        selected = g in genres,
                        onClick = { genres = if (g in genres) genres - g else genres + g },
                        label = { Text(g) }
                    )
                }
            }

            Text("Length", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Open world", "One-shot", "Short arc").forEach { l ->
                    FilterChip(
                        selected = length == l,
                        onClick = { length = l },
                        label = { Text(l) }
                    )
                }
            }

            val levelHint = when (length) {
                "One-shot" -> "Default character level: 5–10 (leveled encounters, skips lore/factions/religions)."
                "Short arc" -> "Default character level: 3–6."
                else -> "Default character level: 1."
            }
            Text(
                levelHint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )

            HorizontalDivider()

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("I'll create my character", fontWeight = FontWeight.Bold)
                    Text(
                        if (ownCharacter) "On: After the world and setting skin are generated, a card will pop up to customize your character before the opening scene."
                        else "Off: Gemma randomly generates a level-appropriate character (race, class, background, and feats) fitted to the campaign skin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = ownCharacter, onCheckedChange = { ownCharacter = it })
            }

            val buildPermContext = androidx.compose.ui.platform.LocalContext.current
            val buildPermLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
            ) { }
            val isOpenWorldLength = length.equals("Open world", ignoreCase = true)
            if (isOpenWorldLength) {
                Button(
                    onClick = {
                        vm.startSession0(
                            BuildInput(
                                name = name.trim(),
                                idea = idea.trim(),
                                genres = genres.toList(),
                                length = length,
                                ownCharacter = ownCharacter
                            )
                        )
                        onStartSession0()
                    },
                    enabled = vm.ready && !vm.busy && !vm.buildRunning && !vm.session0Busy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Start World-Building Chat")
                }

                OutlinedButton(
                    onClick = {
                        if (android.os.Build.VERSION.SDK_INT >= 33 &&
                            androidx.core.content.ContextCompat.checkSelfPermission(
                                buildPermContext,
                                android.Manifest.permission.POST_NOTIFICATIONS
                            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                        ) {
                            buildPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        }
                        vm.startCampaignBuild(
                            BuildInput(
                                name = name.trim(),
                                idea = idea.trim(),
                                genres = genres.toList(),
                                length = length,
                                ownCharacter = ownCharacter
                            )
                        )
                        onStarted()
                    },
                    enabled = vm.ready && !vm.busy && !vm.buildRunning && !vm.session0Busy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Skip chat & quick build")
                }
            } else {
                Button(
                    onClick = {
                        // Android 13+ needs POST_NOTIFICATIONS before the dataSync foreground service
                        // can show its build notification.
                        if (android.os.Build.VERSION.SDK_INT >= 33 &&
                            androidx.core.content.ContextCompat.checkSelfPermission(
                                buildPermContext,
                                android.Manifest.permission.POST_NOTIFICATIONS
                            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                        ) {
                            buildPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        }
                        vm.startCampaignBuild(
                            BuildInput(
                                name = name.trim(),
                                idea = idea.trim(),
                                genres = genres.toList(),
                                length = length,
                                ownCharacter = ownCharacter
                            )
                        )
                        onStarted()
                    },
                    enabled = vm.ready && !vm.busy && !vm.buildRunning,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Build campaign")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CharacterCreationCardDialog(
    skin: CampaignSkin,
    plan: BuildPlan,
    factions: List<String> = emptyList(),
    religions: List<String> = emptyList(),
    initialNotes: String = "",
    onSubmit: (
        name: String,
        level: Int,
        skinRace: String,
        skinClass: String,
        skinBackground: String,
        feats: List<String>,
        notes: String,
        charFaction: String,
        charFaith: String
    ) -> Unit
) {
    val defaultRange = remember(plan.length) { plan.defaultLevelRange() }
    val selectableLevels = remember(plan.length) {
        when {
            plan.isOneShot -> (5..10).toList()
            plan.isShortArc -> (3..6).toList()
            else -> listOf(1, 2, 3, 4, 5)
        }
    }

    val classOptions = remember(skin) { skin.classOptionsWithBase() }
    val raceOptions = remember(skin) { skin.raceOptionsWithBase() }
    val bgOptions = remember(skin) { skin.backgroundOptionsWithBase() }
    val factionOptions = remember(factions) { listOf("None (Unaffiliated)") + factions }
    val religionOptions = remember(religions) { listOf("None (Unaffiliated)") + religions }

    var charName by rememberSaveable { mutableStateOf("") }
    var selectedLevel by rememberSaveable { mutableStateOf(defaultRange.random()) }
    var selectedClassIdx by rememberSaveable { mutableStateOf((classOptions.indices).random()) }
    var selectedRaceIdx by rememberSaveable { mutableStateOf((raceOptions.indices).random()) }
    var selectedBgIdx by rememberSaveable { mutableStateOf((bgOptions.indices).random()) }
    var selectedFaction by rememberSaveable { mutableStateOf("None (Unaffiliated)") }
    var selectedFaith by rememberSaveable { mutableStateOf("None (Unaffiliated)") }
    var charNotes by rememberSaveable(initialNotes) { mutableStateOf(initialNotes) }

    var classDropdownExpanded by remember { mutableStateOf(false) }
    var raceDropdownExpanded by remember { mutableStateOf(false) }
    var bgDropdownExpanded by remember { mutableStateOf(false) }
    var factionDropdownExpanded by remember { mutableStateOf(false) }
    var faithDropdownExpanded by remember { mutableStateOf(false) }

    val chosenClassTriple = classOptions.getOrElse(selectedClassIdx) { Triple("Fighter", "Fighter", "Fighter (Fighter)") }
    val chosenRaceTriple = raceOptions.getOrElse(selectedRaceIdx) { Triple("Human", "Human", "Human (Human)") }
    val chosenBgTriple = bgOptions.getOrElse(selectedBgIdx) { Triple("Outlander", "Outlander", "Outlander (Outlander)") }

    val maxFeats = remember(chosenClassTriple.first, selectedLevel) {
        DndData.featCountForClassAndLevel(chosenClassTriple.first, selectedLevel)
    }
    var selectedFeats by remember(chosenClassTriple.first, selectedLevel) {
        mutableStateOf(
            DndData.rollRandomFeatsForClass(chosenClassTriple.first, maxFeats).map { it.name }
        )
    }

    AlertDialog(
        onDismissRequest = { /* Keep modal open until character is created */ },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Create Your Character",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        selectedLevel = defaultRange.random()
                        selectedClassIdx = (classOptions.indices).random()
                        selectedRaceIdx = (raceOptions.indices).random()
                        selectedBgIdx = (bgOptions.indices).random()
                        val newBaseClass = classOptions[selectedClassIdx].first
                        val newMaxFeats = DndData.featCountForClassAndLevel(newBaseClass, selectedLevel)
                        selectedFeats = DndData.rollRandomFeatsForClass(newBaseClass, newMaxFeats).map { it.name }
                    }
                ) {
                    Text("🎲 Randomize")
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "Your campaign world and skin are ready! Choose your character's reskinned options below—then Gemma will craft the opening scene and start play.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = charName,
                    onValueChange = { charName = it },
                    label = { Text("Player character name") },
                    placeholder = { Text("Leave blank to let Gemma name them") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    "Level (${plan.length}: default ${defaultRange.first}–${defaultRange.last})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    selectableLevels.forEach { lvl ->
                        FilterChip(
                            selected = selectedLevel == lvl,
                            onClick = { selectedLevel = lvl },
                            label = { Text("Lvl $lvl") }
                        )
                    }
                }

                // Class Selector: e.g. Class: Gunslinger (Ranger)
                ExposedDropdownMenuBox(
                    expanded = classDropdownExpanded,
                    onExpandedChange = { classDropdownExpanded = !classDropdownExpanded }
                ) {
                    OutlinedTextField(
                        value = chosenClassTriple.third,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Class (Skin & Base 5e)") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = classDropdownExpanded) },
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = classDropdownExpanded,
                        onDismissRequest = { classDropdownExpanded = false }
                    ) {
                        classOptions.forEachIndexed { idx, (_, _, label) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = {
                                    selectedClassIdx = idx
                                    classDropdownExpanded = false
                                }
                            )
                        }
                    }
                }

                // Race Selector: e.g. Race: Voidborn (Elf)
                ExposedDropdownMenuBox(
                    expanded = raceDropdownExpanded,
                    onExpandedChange = { raceDropdownExpanded = !raceDropdownExpanded }
                ) {
                    OutlinedTextField(
                        value = chosenRaceTriple.third,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Race / Species (Skin & Base 5e)") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = raceDropdownExpanded) },
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = raceDropdownExpanded,
                        onDismissRequest = { raceDropdownExpanded = false }
                    ) {
                        raceOptions.forEachIndexed { idx, (_, _, label) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = {
                                    selectedRaceIdx = idx
                                    raceDropdownExpanded = false
                                }
                            )
                        }
                    }
                }

                // Background Selector: e.g. Background: Bounty Hunter (Outlander)
                ExposedDropdownMenuBox(
                    expanded = bgDropdownExpanded,
                    onExpandedChange = { bgDropdownExpanded = !bgDropdownExpanded }
                ) {
                    OutlinedTextField(
                        value = chosenBgTriple.third,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Background (Skin & Base 5e)") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = bgDropdownExpanded) },
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = bgDropdownExpanded,
                        onDismissRequest = { bgDropdownExpanded = false }
                    ) {
                        bgOptions.forEachIndexed { idx, (baseBg, _, label) ->
                            val bgSkills = DndData.findBackground(baseBg)?.skills?.joinToString(", ").orEmpty()
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(label, fontWeight = FontWeight.SemiBold)
                                        if (bgSkills.isNotBlank()) {
                                            Text("Skills: $bgSkills", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                                        }
                                    }
                                },
                                onClick = {
                                    selectedBgIdx = idx
                                    bgDropdownExpanded = false
                                }
                            )
                        }
                    }
                }

                if (maxFeats > 0) {
                    Text(
                        "Level Feats (Choose up to $maxFeats from gaining levels)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        DndData.FEATS.forEach { feat ->
                            val isSelected = feat.name in selectedFeats
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    selectedFeats = when {
                                        isSelected -> selectedFeats - feat.name
                                        selectedFeats.size < maxFeats -> selectedFeats + feat.name
                                        else -> selectedFeats.drop(1) + feat.name
                                    }
                                },
                                label = { Text(feat.name) }
                            )
                        }
                    }
                }

                if (factions.isNotEmpty()) {
                    ExposedDropdownMenuBox(
                        expanded = factionDropdownExpanded,
                        onExpandedChange = { factionDropdownExpanded = !factionDropdownExpanded }
                    ) {
                        OutlinedTextField(
                            value = selectedFaction,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Faction (Optional)") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = factionDropdownExpanded) },
                            modifier = Modifier
                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = factionDropdownExpanded,
                            onDismissRequest = { factionDropdownExpanded = false }
                        ) {
                            factionOptions.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option) },
                                    onClick = {
                                        selectedFaction = option
                                        factionDropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                if (religions.isNotEmpty()) {
                    ExposedDropdownMenuBox(
                        expanded = faithDropdownExpanded,
                        onExpandedChange = { faithDropdownExpanded = !faithDropdownExpanded }
                    ) {
                        OutlinedTextField(
                            value = selectedFaith,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Faith / Religion (Optional)") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = faithDropdownExpanded) },
                            modifier = Modifier
                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = faithDropdownExpanded,
                            onDismissRequest = { faithDropdownExpanded = false }
                        ) {
                            religionOptions.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option) },
                                    onClick = {
                                        selectedFaith = option
                                        faithDropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = charNotes,
                    onValueChange = { charNotes = it },
                    label = { Text("Backstory or personal goal (optional)") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSubmit(
                        charName.trim().ifBlank { "Adventurer" },
                        selectedLevel,
                        chosenRaceTriple.second,
                        chosenClassTriple.second,
                        chosenBgTriple.second,
                        selectedFeats,
                        charNotes.trim(),
                        if (selectedFaction.startsWith("None")) "" else selectedFaction,
                        if (selectedFaith.startsWith("None")) "" else selectedFaith
                    )
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Create Character & Make Opening Scene")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DndBuildProgressScreen(
    vm: ChatViewModel,
    onBack: () -> Unit,
    onStartPlaying: () -> Unit,
    onOpenNotes: (String) -> Unit
) {
    val view = LocalView.current
    DisposableEffect(vm.buildRunning) {
        view.keepScreenOn = vm.buildRunning
        onDispose { view.keepScreenOn = false }
    }
    val id = vm.buildCampaignId
    val campaign = vm.campaigns.firstOrNull { it.id == id }

    val funnyMessages = remember {
        listOf(
            "hiding bad guys in the bushes...",
            "planting magical trees...",
            "calculating fall damage...",
            "brewing dubious healing potions...",
            "summoning mimic chests...",
            "generating sarcastic bards...",
            "arguing over rules with gemma...",
            "dusting off ancient dungeon scrolls...",
            "rolling initiative for random tavern patrons...",
            "checking trap tripwires...",
            "honing dragon scales..."
        )
    }
    var funnyIndex by remember { mutableStateOf(0) }
    LaunchedEffect(vm.buildRunning) {
        while (vm.buildRunning) {
            kotlinx.coroutines.delay(2400)
            funnyIndex = (funnyIndex + 1) % funnyMessages.size
        }
    }

    if (vm.buildAwaitingCharacter && !vm.buildRunning && id != null) {
        CharacterCreationCardDialog(
            skin = vm.buildActiveSkin,
            plan = vm.buildActivePlan,
            factions = vm.buildActiveFactions,
            religions = vm.buildActiveReligions,
            initialNotes = vm.buildActiveCanon.extractSuggestedHeroNotes(),
            onSubmit = { name, level, race, cls, bg, feats, notes, faction, faith ->
                vm.submitCustomCharacterAndStart(
                    campaignId = id,
                    charName = name,
                    charLevel = level,
                    charRace = race,
                    charClass = cls,
                    charBackground = bg,
                    charFeats = feats,
                    charNotes = notes,
                    charFaction = faction,
                    charFaith = faith,
                    onReadyToPlay = onStartPlaying
                )
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        campaign?.name ?: "Building campaign",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                when {
                    vm.buildRunning -> "Building with a bounded CPU wake lock. Progress is saved after every step; if Android pauses generation, you can resume from the last completed step."
                    vm.buildAwaitingCharacter -> "World and skin complete! Create your character to generate the opening scene."
                    vm.buildFinished -> "Your campaign is ready."
                    else -> "The build is not finished."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (vm.buildRunning) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(0.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = funnyMessages[funnyIndex],
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            vm.buildSteps.forEach { step ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                        when (step.state) {
                            1 -> CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            2 -> Text("✓", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            3 -> Text("✗", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                            4 -> Text("—", color = MaterialTheme.colorScheme.outline)
                            else -> Text("○", color = MaterialTheme.colorScheme.outline)
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (step.state == 4) "${step.label} (skipped)" else step.label,
                        fontWeight = if (step.state == 1) FontWeight.Bold else FontWeight.Normal,
                        color = if (step.state == 0 || step.state == 4) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            if (vm.buildRunning && vm.buildLive.isNotBlank()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Gemma is writing...", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        Text(
                            vm.buildLive,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            vm.buildError?.let { err ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Text(
                        err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            when {
                vm.buildRunning -> OutlinedButton(
                    onClick = { vm.cancelBuild() },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Stop (progress is kept)") }

                vm.buildFinished && id != null -> {
                    Button(
                        onClick = {
                            vm.startBuiltCampaign(id)
                            onStartPlaying()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Start Playing")
                    }
                    OutlinedButton(
                        onClick = { onOpenNotes(id) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Book, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("View Campaign Notes")
                    }
                }

                !vm.buildRunning && !vm.buildFinished && !vm.buildAwaitingCharacter && id != null -> {
                    when (val r = vm.buildResumability) {
                        is CampaignBuilder.BuildResumability.Resumable -> {
                            Button(
                                onClick = { vm.resumeCampaignBuild(id) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Resume Build (from ${r.nextStepLabel})")
                            }
                            OutlinedButton(
                                onClick = { vm.discardUnfinishedBuild(id) { onBack() } },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Discard Unfinished Build") }
                        }
                        is CampaignBuilder.BuildResumability.LegacyUnresumable -> {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                            ) {
                                Text(
                                    r.reason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                            Button(
                                onClick = { vm.restartBuildFromScratch(id) },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Restart Build from Scratch") }
                            OutlinedButton(
                                onClick = { vm.discardUnfinishedBuild(id) { onBack() } },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Discard Build") }
                        }
                        CampaignBuilder.BuildResumability.Complete -> Unit
                    }
                }
            }
        }
    }
}
