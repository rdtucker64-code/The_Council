package com.dmgallery.campfire.dnd.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dmgallery.campfire.*

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DndSession0Screen(
    vm: ChatViewModel,
    onBack: () -> Unit,
    onBuildStarted: () -> Unit
) {
    val buildPermContext = androidx.compose.ui.platform.LocalContext.current
    val buildPermLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { }

    val titleText = vm.session0Input.name.ifBlank { "Open World Session 0" }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (vm.session0ReviewingCanon) "Review Campaign Canon" else titleText,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (vm.session0ReviewingCanon && !vm.session0Distilling) {
                                vm.backToSession0Chat()
                            } else {
                                onBack()
                            }
                        }
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (!vm.session0ReviewingCanon && vm.session0Messages.isNotEmpty()) {
                        TextButton(
                            onClick = { vm.distillSession0Canon() },
                            enabled = vm.ready && !vm.busy && !vm.session0Busy
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Review Canon")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (vm.session0ReviewingCanon) {
            Session0CanonReviewPane(
                vm = vm,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding(),
                onBackToChat = { vm.backToSession0Chat() },
                onCommitAndBuild = { finalCanon ->
                    if (android.os.Build.VERSION.SDK_INT >= 33 &&
                        androidx.core.content.ContextCompat.checkSelfPermission(
                            buildPermContext,
                            android.Manifest.permission.POST_NOTIFICATIONS
                        ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                    ) {
                        buildPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    }
                    vm.commitSession0AndBuild(finalCanon, onBuildStarted)
                }
            )
        } else {
            Session0ChatPane(
                vm = vm,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding(),
                onReviewCanon = { vm.distillSession0Canon() }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Session0ChatPane(
    vm: ChatViewModel,
    modifier: Modifier = Modifier,
    onReviewCanon: () -> Unit
) {
    var draft by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(vm.session0Messages.size, vm.session0Streaming.length) {
        val total = vm.session0Messages.size + if (vm.session0Busy) 1 else 0
        if (total > 0) {
            listState.animateScrollToItem(total - 1)
        }
    }

    Column(modifier = modifier) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                "Brainstorm your world's themes, factions, lore, and optional character tie-in. Anything left open will be generated to fit.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(vm.session0Messages) { idx, msg ->
                val isLast = idx == vm.session0Messages.lastIndex
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = if (msg.fromUser) Alignment.End else Alignment.Start
                ) {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (msg.fromUser) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        ),
                        modifier = Modifier.widthIn(max = 340.dp)
                    ) {
                        Text(
                            text = msg.text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (msg.fromUser) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(12.dp)
                        )
                    }

                    if (!msg.fromUser && isLast && !vm.session0Busy && msg.suggestions.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            msg.suggestions.forEach { chip ->
                                SuggestionChip(
                                    onClick = { vm.sendSession0Message(chip) },
                                    label = { Text(chip, style = MaterialTheme.typography.labelMedium) }
                                )
                            }
                        }
                    }
                }
            }

            if (vm.session0Busy) {
                item {
                    val displayStream = vm.session0Streaming
                        .substringBefore("SUGGESTIONS:", vm.session0Streaming)
                        .trim()
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.widthIn(max = 340.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text(
                                text = displayStream.ifBlank { "Gemma is thinking of ideas..." },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        vm.session0Error?.let { err ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            ) {
                Text(
                    err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        if (vm.session0Messages.any { it.fromUser } && !vm.session0Busy) {
            OutlinedButton(
                onClick = onReviewCanon,
                enabled = vm.ready && !vm.busy,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Review Canon & Build World")
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text("Share an idea, tweak a pitch, or skip...") },
                maxLines = 4,
                enabled = !vm.session0Busy,
                modifier = Modifier.weight(1f)
            )
            if (vm.session0Busy) {
                IconButton(onClick = { vm.cancelSession0() }) {
                    Icon(Icons.Default.Close, contentDescription = "Stop")
                }
            } else {
                IconButton(
                    onClick = {
                        val toSend = draft.trim()
                        if (toSend.isNotBlank()) {
                            draft = ""
                            vm.sendSession0Message(toSend)
                        }
                    },
                    enabled = draft.isNotBlank() && vm.ready && !vm.busy
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                }
            }
        }
    }
}

@Composable
private fun Session0CanonReviewPane(
    vm: ChatViewModel,
    modifier: Modifier = Modifier,
    onBackToChat: () -> Unit,
    onCommitAndBuild: (CampaignCanon) -> Unit
) {
    if (vm.session0Distilling) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Card(
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator()
                    Text("Distilling agreed Campaign Canon...", fontWeight = FontWeight.Bold)
                    Text(
                        "Separating what you locked in from what stays open for Gemma to invent.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        return
    }

    var settingAndTone by remember(vm.session0Canon) { mutableStateOf(vm.session0Canon.settingAndTone) }
    var coreThemes by remember(vm.session0Canon) { mutableStateOf(vm.session0Canon.coreThemes) }
    var centralTension by remember(vm.session0Canon) { mutableStateOf(vm.session0Canon.centralTension) }
    var factionsAndGoals by remember(vm.session0Canon) { mutableStateOf(vm.session0Canon.factionsAndGoals) }
    var worldLoreAndRules by remember(vm.session0Canon) { mutableStateOf(vm.session0Canon.worldLoreAndRules) }
    var keyPlacesAndNpcs by remember(vm.session0Canon) { mutableStateOf(vm.session0Canon.keyPlacesAndNpcs) }
    var playerCharacterTieIn by remember(vm.session0Canon) { mutableStateOf(vm.session0Canon.playerCharacterTieIn) }
    var avoid by remember(vm.session0Canon) { mutableStateOf(vm.session0Canon.avoid) }

    fun currentCanon() = CampaignCanon(
        settingAndTone = settingAndTone.trim(),
        coreThemes = coreThemes.trim(),
        centralTension = centralTension.trim(),
        factionsAndGoals = factionsAndGoals.trim(),
        worldLoreAndRules = worldLoreAndRules.trim(),
        keyPlacesAndNpcs = keyPlacesAndNpcs.trim(),
        playerCharacterTieIn = playerCharacterTieIn.trim(),
        avoid = avoid.trim()
    )

    Column(modifier = modifier) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "Everything filled in below will be treated as Campaign Canon during world generation and live play. Leave any field blank to keep it Open (Gemma decides).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            CanonField("Setting & Tone", settingAndTone) { settingAndTone = it }
            CanonField("Core Themes", coreThemes) { coreThemes = it }
            CanonField("Central Tension / Threat", centralTension) { centralTension = it }
            CanonField("Factions & Goals", factionsAndGoals) { factionsAndGoals = it }
            CanonField("World Lore & Rules", worldLoreAndRules) { worldLoreAndRules = it }
            CanonField("Key Places & NPCs", keyPlacesAndNpcs) { keyPlacesAndNpcs = it }
            CanonField("Player Character / Tie-In", playerCharacterTieIn) { playerCharacterTieIn = it }
            CanonField("Avoid / Non-Negotiables", avoid) { avoid = it }
        }

        HorizontalDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = {
                    vm.updateSession0Canon(currentCanon())
                    onBackToChat()
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("Back to Chat")
            }
            Button(
                onClick = { onCommitAndBuild(currentCanon()) },
                enabled = vm.ready && !vm.busy && !vm.buildRunning,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Build World")
            }
        }
    }
}

@Composable
private fun CanonField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(CampaignCanon.OPEN_MARKER) },
        minLines = 2,
        maxLines = 5,
        modifier = Modifier.fillMaxWidth()
    )
}
