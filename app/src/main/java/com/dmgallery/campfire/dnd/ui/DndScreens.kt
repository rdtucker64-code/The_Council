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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dmgallery.campfire.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DndListScreen(
    vm: ChatViewModel,
    onNavigateHome: () -> Unit,
    onOpenCampaign: (String) -> Unit,
    onBuild: () -> Unit,
    onOpenBuild: (String) -> Unit
) {
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<CampaignEntity?>(null) }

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
                            if (campaign.buildIncomplete()) onOpenBuild(campaign.id) else onOpenCampaign(campaign.id)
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
                                if (campaign.buildIncomplete()) {
                                    Text(
                                        "Build unfinished. Tap to resume.",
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
                                vm.startCampaignSession(campaign.id, DM_PROFILE_ID)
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
    onStarted: () -> Unit
) {
    var name by rememberSaveable { mutableStateOf("") }
    var idea by rememberSaveable { mutableStateOf("") }
    var genres by remember { mutableStateOf(setOf<String>()) }
    var length by remember { mutableStateOf("Short arc") }
    var ownCharacter by remember { mutableStateOf(false) }
    var charName by rememberSaveable { mutableStateOf("") }
    var charRace by rememberSaveable { mutableStateOf("") }
    var charClass by rememberSaveable { mutableStateOf("") }
    var charHp by rememberSaveable { mutableStateOf("") }
    var charNotes by rememberSaveable { mutableStateOf("") }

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
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                "Describe the game you want, as little or as much as you like. Gemma will build the world, factions, places, NPCs, " +
                        "a story with secrets and clues, and your character. It takes a while, so plan on 10 to 20 minutes.",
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
                listOf("One-shot", "Short arc", "Long campaign").forEach { l ->
                    FilterChip(
                        selected = length == l,
                        onClick = { length = l },
                        label = { Text(l) }
                    )
                }
            }

            HorizontalDivider()

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("I'll create my character", fontWeight = FontWeight.Bold)
                    Text(
                        if (ownCharacter) "Fill in what you want. Anything you leave blank, Gemma chooses."
                        else "Off: Gemma creates a character that fits the story.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = ownCharacter, onCheckedChange = { ownCharacter = it })
            }

            if (ownCharacter) {
                OutlinedTextField(
                    value = charName,
                    onValueChange = { charName = it },
                    label = { Text("Character name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = charRace,
                        onValueChange = { charRace = it },
                        label = { Text("Race") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = charClass,
                        onValueChange = { charClass = it },
                        label = { Text("Class") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = charHp,
                    onValueChange = { charHp = it },
                    label = { Text("HP") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = charNotes,
                    onValueChange = { charNotes = it },
                    label = { Text("Anything else about them (optional)") },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            val buildPermContext = androidx.compose.ui.platform.LocalContext.current
            val buildPermLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
            ) { }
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
                            ownCharacter = ownCharacter,
                            charName = charName.trim(),
                            charRace = charRace.trim(),
                            charClass = charClass.trim(),
                            charHp = charHp.trim(),
                            charNotes = charNotes.trim()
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
                    vm.buildRunning -> "Building. Keep the app open and the screen on; progress is saved after every step."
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
                            else -> Text("○", color = MaterialTheme.colorScheme.outline)
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        step.label,
                        fontWeight = if (step.state == 1) FontWeight.Bold else FontWeight.Normal,
                        color = if (step.state == 0) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface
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
                            vm.startCampaignSession(id, DM_PROFILE_ID)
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
            }
        }
    }
}
