package com.dmgallery.campfire.dnd.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dmgallery.campfire.BeatTextCleaner
import com.dmgallery.campfire.ChatViewModel
import com.dmgallery.campfire.CombatTurnPanel
import com.dmgallery.campfire.DmReplyParser
import com.dmgallery.campfire.performFlee

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CombatScreen(
    vm: ChatViewModel,
    modifier: Modifier = Modifier,
    onReturnToChat: () -> Unit = {}
) {
    val combatState = vm.combatState
    val sheet = vm.sheet
    if (!combatState.active || sheet == null) {
        LaunchedEffect(Unit) {
            onReturnToChat()
        }
        return
    }

    var showFleeDialog by remember { mutableStateOf(false) }
    BackHandler(enabled = combatState.active) {
        showFleeDialog = true
    }

    if (showFleeDialog) {
        AlertDialog(
            onDismissRequest = { showFleeDialog = false },
            title = { Text("Combat in Progress") },
            text = { Text("You cannot leave combat until it is resolved. You must either defeat all enemies, successfully flee from the fight, or conclude the encounter.") },
            confirmButton = {
                val isDown = (vm.sheet?.hp ?: 1) <= 0
                Button(
                    onClick = {
                        showFleeDialog = false
                        vm.performFlee()
                    },
                    enabled = !vm.busy && !isDown
                ) {
                    Text("Attempt Flee")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showFleeDialog = false }) {
                    Text("Resume Fight")
                }
            }
        )
    }

    // Find the latest DM combat message in chat messages
    val lastDmMessage = remember(vm.messages.size, vm.messages.lastOrNull()?.text, vm.busy) {
        vm.messages.lastOrNull { !it.fromUser && it.text.isNotBlank() }
    }

    val rawNarration = lastDmMessage?.let { DmReplyParser.parse(it.text).narration }.orEmpty()
    val cleanNarration = remember(rawNarration) { BeatTextCleaner.cleanCombatNarration(rawNarration, maxSentences = 3) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("⚔️ Combat Encounter", fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer
                        ) {
                            Text(
                                "Round ${combatState.round}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                },
                actions = {
                    val isDown = (vm.sheet?.hp ?: 1) <= 0
                    FilledTonalButton(
                        onClick = { vm.performFlee() },
                        enabled = !vm.busy && !isDown
                    ) {
                        Text("💨 Flee")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top/Center: Main Tactical BattleMap View & Controls
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                CombatTurnPanel(vm = vm)
            }

            // Bottom: Scrollable DM Combat Prose Bubble
            CombatDmProseBubble(
                narrationText = cleanNarration.ifBlank { "Combat is underway. Choose your tactical action above." },
                thinkingText = lastDmMessage?.thinking.orEmpty(),
                isBusy = vm.busy
            )
        }
    }
}

@Composable
fun CombatDmProseBubble(
    narrationText: String,
    thinkingText: String = "",
    isBusy: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 90.dp, max = 180.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "📜 DM Narration",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                if (isBusy) {
                    Text(
                        "⚔️ Resolving turn...",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Text(
                text = narrationText,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
