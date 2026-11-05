package com.dmgallery.campfire

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import java.util.Locale

@Composable
fun DndCombatCard(
    combatState: CombatState,
    onUpdateEnemyHp: (enemyId: String, delta: Int) -> Unit
) {
    if (combatState.active) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "⚔️ Combat Active - Round ${combatState.round}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (combatState.turnOrder.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Order: ", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
                        combatState.turnOrder.forEachIndexed { idx, id ->
                            val isCurrent = idx == combatState.turnIndex
                            val name = if (id == "player") "You" else combatState.enemies.firstOrNull { it.id == id }?.label ?: id
                            val bgColor = if (isCurrent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.15f)
                            val fgColor = if (isCurrent) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onErrorContainer

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = bgColor,
                                border = BorderStroke(1.dp, if (isCurrent) MaterialTheme.colorScheme.error else Color.Transparent)
                            ) {
                                Text(
                                    text = name,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isCurrent) FontWeight.ExtraBold else FontWeight.Normal,
                                    color = fgColor,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }

                combatState.enemies.forEach { enemy ->
                    val isDead = enemy.isDown
                    val alpha = if (isDead) 0.4f else 1.0f
                    val hpFrac = if (enemy.hpMax > 0) (enemy.hp.toFloat() / enemy.hpMax).coerceIn(0f, 1f) else 0f

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer { this.alpha = alpha },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = enemy.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "AC ${enemy.ac}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (isDead) "DEAD" else "HP ${enemy.hp}/${enemy.hpMax}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isDead) Color.Gray else MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                            Spacer(Modifier.height(3.dp))
                            LinearProgressIndicator(
                                progress = { hpFrac },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                                color = if (isDead) Color.Gray else if (hpFrac > 0.5f) Color(0xFF4CAF50) else Color(0xFFE53935)
                            )
                        }

                        Spacer(Modifier.width(8.dp))

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { onUpdateEnemyHp(enemy.id, -1) },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Text("-", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
                            }
                            IconButton(
                                onClick = { onUpdateEnemyHp(enemy.id, 1) },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Text("+", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
                            }
                        }
                    }
                }
            }
        }
    }
}

data class CombatSessionGroup(
    val sessionId: String,
    val encounterLabel: String,
    val rounds: Int,
    val messages: List<ChatMessage>,
    val isEnded: Boolean
)

sealed class DndChatItem {
    data class SingleMessage(val message: ChatMessage) : DndChatItem()
    data class CombatGroup(val sessionGroup: CombatSessionGroup) : DndChatItem()
}

fun groupDndMessages(messages: List<ChatMessage>, isDndMode: Boolean): List<DndChatItem> {
    if (!isDndMode || messages.isEmpty()) {
        return messages.map { DndChatItem.SingleMessage(it) }
    }

    val result = mutableListOf<DndChatItem>()
    val currentCombatMsgs = mutableListOf<ChatMessage>()
    var combatCounter = 1

    for (m in messages) {
        val isCombat = m.text.startsWith("[COMBAT]") || m.stats.contains("combat_session") || m.text.contains("[ENCOUNTER:")
        if (isCombat) {
            currentCombatMsgs.add(m)
        } else {
            if (currentCombatMsgs.isNotEmpty()) {
                val group = CombatSessionGroup(
                    sessionId = "session_$combatCounter",
                    encounterLabel = "Encounter $combatCounter",
                    rounds = maxOf(1, currentCombatMsgs.size / 2),
                    messages = ArrayList(currentCombatMsgs),
                    isEnded = true
                )
                result.add(DndChatItem.CombatGroup(group))
                currentCombatMsgs.clear()
                combatCounter++
            }
            result.add(DndChatItem.SingleMessage(m))
        }
    }

    if (currentCombatMsgs.isNotEmpty()) {
        val group = CombatSessionGroup(
            sessionId = "session_$combatCounter",
            encounterLabel = "Encounter $combatCounter",
            rounds = maxOf(1, currentCombatMsgs.size / 2),
            messages = ArrayList(currentCombatMsgs),
            isEnded = false
        )
        result.add(DndChatItem.CombatGroup(group))
    }

    return result
}

@Composable
fun CollapsibleCombatLogCard(
    sessionGroup: CombatSessionGroup,
    modifier: Modifier = Modifier
) {
    var isExpanded by rememberSaveable { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Header: Clickable to expand/collapse
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { isExpanded = !isExpanded },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "⚔️ Combat Encounter: ${sessionGroup.encounterLabel}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Text(
                        text = if (sessionGroup.isEnded) "Resolved in ${sessionGroup.rounds} round(s) · ${sessionGroup.messages.size} combat log turns" else "Active · Round ${sessionGroup.rounds}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = if (isExpanded) "Collapse ▲" else "Expand ▼",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // Expanded view: Scrollable log of combat turns
            if (isExpanded) {
                Spacer(Modifier.height(4.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.error.copy(alpha = 0.2f))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    sessionGroup.messages.forEach { m ->
                        val isDm = !m.fromUser
                        val rawText = m.text.removePrefix("[COMBAT]").trim()
                        val narration = DmReplyParser.parse(rawText).narration

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isDm) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (narration.isNotBlank()) narration else rawText,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(8.dp),
                                color = if (isDm) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LootCard(
    loot: LootReward,
    onTakeAll: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "🏆 VICTORY & LOOT",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("✨ +${loot.xp} XP", fontWeight = FontWeight.Bold)
                Text("💰 +${loot.gold} Gold", fontWeight = FontWeight.Bold)
                if (loot.item != null) {
                    Text("📦 ${loot.item.name}", fontWeight = FontWeight.Bold)
                }
            }
            Button(
                onClick = onTakeAll,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Take All")
            }
        }
    }
}

@Composable
fun LevelUpCard(
    newLevel: Int,
    onApplyLevelUp: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.9f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "⭐ LEVEL UP!",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Text(
                "You reached Level $newLevel!",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                "Needs manual update: spell slots, features, ability scores",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )
            Button(
                onClick = onApplyLevelUp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Apply Level Up")
            }
        }
    }
}

@Composable
fun SelectTargetDialog(
    enemies: List<Enemy>,
    onDismiss: () -> Unit,
    onSelectTarget: (targetId: String) -> Unit
) {
    val livingEnemies = enemies.filter { !it.isDown }
    if (livingEnemies.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Select Attack Target") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    livingEnemies.forEach { enemy ->
                        OutlinedButton(
                            onClick = { onSelectTarget(enemy.id) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("${enemy.label} (AC ${enemy.ac}, HP ${enemy.hp}/${enemy.hpMax})")
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun DndRollDialog(
    pendingRollRequest: String?,
    onDismiss: () -> Unit,
    onRoll: (mode: RollMode) -> Unit
) {
    if (pendingRollRequest != null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("🎲 Roll $pendingRollRequest") },
            text = { Text("Select how you want to roll. Your character's modifiers will be applied automatically.") },
            confirmButton = {
                Button(
                    onClick = { onRoll(RollMode.NORMAL) }
                ) { Text("Normal") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onRoll(RollMode.ADVANTAGE) }
                    ) { Text("Advantage") }
                    OutlinedButton(
                        onClick = { onRoll(RollMode.DISADVANTAGE) }
                    ) { Text("Disadvantage") }
                }
            }
        )
    }
}

@Composable
fun DeathCard(
    onRetry: () -> Unit,
    onNewCharacter: () -> Unit,
    onBackToMenu: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.error)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "💀 YOU HAVE FALLEN",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Text(
                "Your character has succumbed to their injuries.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f)
            )

            Spacer(Modifier.height(4.dp))

            Button(
                onClick = onRetry,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) {
                Text("Retry the fight")
            }

            OutlinedButton(
                onClick = onNewCharacter,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Create new character")
            }

            TextButton(
                onClick = onBackToMenu,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Back to campaign menu")
            }
        }
    }
}

private data class ParsedRollCard(
    val skill: String,
    val modStr: String,
    val dice: String,
    val total: String,
    val dc: String,
    val degree: String
)

@Composable
fun RollCardView(
    m: ChatMessage? = null,
    cardText: String = if (m != null) (if (m.stats.contains("[ROLL]")) m.stats else m.text) else "",
    showDc: Boolean = DndConfig.SHOW_DC
) {
    val cleanCardText = remember(cardText) {
        // Never surface the DM-only directive (or the clue it reveals) on a roll card.
        val withoutDirective = cardText
            .replace(Regex("\\[ROLL DIRECTIVE[\\s\\S]*?(\\]|$)"), "")
            .trim()
        if (withoutDirective.contains("[ROLL]")) "[ROLL]" + withoutDirective.substringAfter("[ROLL]") else withoutDirective
    }

    val parsedCard = remember(cleanCardText) {
        val fullMatch = Regex("^\\[ROLL\\] (.*?)(?:\\s*\\(([+-]?\\d+)\\))?: (.*?), total (\\d+) vs DC (\\d+): (.*)", RegexOption.IGNORE_CASE).find(cleanCardText)
        if (fullMatch != null) {
            ParsedRollCard(
                skill = fullMatch.groupValues[1].trim(),
                modStr = fullMatch.groupValues[2].ifBlank { "+0" },
                dice = fullMatch.groupValues[3].trim(),
                total = fullMatch.groupValues[4].trim(),
                dc = fullMatch.groupValues[5].trim(),
                degree = fullMatch.groupValues[6].trim()
            )
        } else {
            val shortMatch = Regex("^\\[ROLL\\] (.*?)(?:\\s*\\(([+-]?\\d+)\\))?: (.*)", RegexOption.IGNORE_CASE).find(cleanCardText)
            if (shortMatch != null) {
                ParsedRollCard(
                    skill = shortMatch.groupValues[1].trim(),
                    modStr = shortMatch.groupValues[2].ifBlank { "+0" },
                    dice = "",
                    total = "",
                    dc = "",
                    degree = shortMatch.groupValues[3].trim()
                )
            } else null
        }
    }

    if (parsedCard != null) {
        val skill = parsedCard.skill
        val modStr = parsedCard.modStr
        val dice = parsedCard.dice
        val total = parsedCard.total
        val dc = parsedCard.dc
        val degree = parsedCard.degree

        val isNat20 = degree.contains("CRITICAL SUCCESS", ignoreCase = true) || dice.contains("20")
        val isNat1 = degree.contains("CRITICAL FAILURE", ignoreCase = true) || dice.contains(" 1 ") || dice.endsWith(" 1")
        val isSuccess = degree.contains("SUCCESS", ignoreCase = true)

        val bgColor = when {
            isNat20 -> Color(0xFFE8F5E9)
            isNat1 -> Color(0xFFFFEBEE)
            isSuccess -> Color(0xFFE8F5E9)
            else -> Color(0xFFFFEBEE)
        }
        val fgColor = when {
            isNat20 -> Color(0xFF2E7D32)
            isNat1 -> Color(0xFFC62828)
            isSuccess -> Color(0xFF2E7D32)
            else -> Color(0xFFC62828)
        }

        Surface(
            modifier = Modifier.widthIn(max = 300.dp),
            shape = RoundedCornerShape(10.dp),
            color = bgColor,
            border = BorderStroke(1.dp, fgColor.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(skill, fontWeight = FontWeight.Bold, color = fgColor, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(modStr, style = MaterialTheme.typography.labelSmall, color = fgColor.copy(alpha = 0.8f))
                }
                if (dice.isNotBlank() && total.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text("$dice = Total $total", style = MaterialTheme.typography.bodySmall, color = fgColor.copy(alpha = 0.9f))
                }
                val dcText = if (showDc && dc.isNotBlank()) " vs DC $dc" else ""
                Spacer(Modifier.height(2.dp))
                Text("$degree$dcText", fontWeight = FontWeight.ExtraBold, color = fgColor, style = MaterialTheme.typography.labelSmall)
            }
        }
    } else {
        Surface(
            modifier = Modifier.widthIn(max = 300.dp),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant
        ) {
            Text(cardText, modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun DndActionDock(
    vm: ChatViewModel,
    parsedReply: DmParsedReply,
    pendingRollRequest: String?,
    pendingRollDifficulty: Difficulty,
    showButtons: Boolean,
    onSelectOption: (DmOption) -> Unit,
    onEditOption: (DmOption) -> Unit,
    onSelectQuickRoll: (skillName: String) -> Unit,
    onSelectRollChip: (skill: String, difficulty: Difficulty) -> Unit,
    onSomethingElse: () -> Unit,
    onOpenSheetTab: (tabIndex: Int) -> Unit = {},
    onRollDeathSave: () -> Unit = {},
    onRecover: () -> Unit = {},
    enabled: Boolean,
    forceCollapsed: Boolean = false
) {
    var userCollapsed by remember(parsedReply) { mutableStateOf(false) }
    val isCollapsed = userCollapsed || forceCollapsed || !enabled
    val isDowned = vm.sheet?.hp == 0
    val isCombatActiveWithEnemies = vm.combatState.active && vm.combatState.enemies.any { !it.isDown }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Drag / Collapse handle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { userCollapsed = !userCollapsed }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                )
            }

            if (!isCollapsed) {


                // Dock Content Container
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    when {
                        isDowned && isCombatActiveWithEnemies -> {
                            Button(
                                onClick = { if (enabled) onRollDeathSave() },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                enabled = enabled,
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                            ) {
                                Text("🎲 Roll Death Save", fontWeight = FontWeight.Bold)
                            }
                        }
                        isDowned -> {
                            Button(
                                onClick = { if (enabled) onRecover() },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                enabled = enabled,
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                            ) {
                                Text("❤️ Recover", fontWeight = FontWeight.Bold)
                            }
                        }
                        parsedReply.pendingRoll != null -> {
                            val (skill, difficulty) = parsedReply.pendingRoll
                            val capSkill = skill.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
                            Button(
                                onClick = { if (enabled) onSelectRollChip(capSkill, difficulty) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                enabled = enabled,
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                            ) {
                                Text("🎲 Roll $capSkill (${difficulty.name.replace('_', ' ')})", fontWeight = FontWeight.Bold)
                            }
                        }
                        vm.combatState.active -> {
                            val combatOptions = remember(vm.combatState.active, vm.sheet?.attacks) {
                                val sheetAttacks = vm.sheet?.attacks.orEmpty()
                                if (sheetAttacks.isNotEmpty()) {
                                    sheetAttacks.map { atk ->
                                        DmOption("Attack with ${atk.name} (${signed(atk.bonus)})", null, null)
                                    }
                                } else {
                                    listOf(DmOption("Basic Attack (+3)", null, null))
                                }
                            }
                            DndOptionButtons(
                                options = combatOptions,
                                onSelectOption = { opt ->
                                    userCollapsed = true
                                    onSelectOption(opt)
                                },
                                onEditOption = onEditOption,
                                onSomethingElse = onSomethingElse,
                                enabled = enabled
                            )
                        }
                        showButtons -> {
                            val optionsToShow = if (parsedReply.options.isNotEmpty()) {
                                parsedReply.options
                            } else {
                                listOf(
                                    DmOption("Look around", null, null),
                                    DmOption("Talk to someone here", null, null),
                                    DmOption("Move on", null, null)
                                )
                            }
                            DndOptionButtons(
                                sheet = vm.sheet,
                                options = optionsToShow,
                                onSelectOption = { opt ->
                                    userCollapsed = true
                                    onSelectOption(opt)
                                },
                                onEditOption = onEditOption,
                                onSomethingElse = onSomethingElse,
                                enabled = enabled
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DndOptionButtons(
    sheet: CharacterSheet? = null,
    options: List<DmOption>,
    onSelectOption: (DmOption) -> Unit,
    onEditOption: (DmOption) -> Unit,
    onSomethingElse: () -> Unit,
    enabled: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        options.forEachIndexed { idx, opt ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .combinedClickable(
                        enabled = enabled,
                        onClick = { onSelectOption(opt) },
                        onLongClick = { onEditOption(opt) }
                    ),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            "${idx + 1}.",
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.titleMedium
                        )

                        if (opt.skill != null) {
                            val mod = if (sheet != null) RollEngine.modifierFor(sheet, opt.skill).modifier else 0
                            val modStr = if (mod >= 0) "+$mod" else "$mod"
                            val dc = opt.difficulty?.dc() ?: 13
                            val diffName = opt.difficulty?.name?.replace('_', ' ') ?: "MEDIUM"

                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Text(
                                    "${opt.skill} ($modStr) • DC $dc ($diffName)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = opt.text,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        OutlinedButton(
            onClick = onSomethingElse,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text("Something else...")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomActionDialog(
    sheet: CharacterSheet?,
    initialText: String = "",
    onDismiss: () -> Unit,
    onSend: (actionText: String, selectedSkill: String?) -> Unit
) {
    var selectedSkill by remember { mutableStateOf<String?>(null) }
    var customText by remember { mutableStateOf(initialText) }
    var isOoc by remember { mutableStateOf(initialText.startsWith("OOC:", ignoreCase = true)) }
    val focusRequester = remember { FocusRequester() }

    val skillList = remember(sheet) {
        val skills = listOf(
            "Perception", "Investigation", "Insight", "Stealth", "Athletics",
            "Sleight of Hand", "Acrobatics", "Arcana", "History", "Nature", "Religion",
            "Animal Handling", "Medicine", "Survival", "Deception", "Intimidation",
            "Performance", "Persuasion"
        )
        skills.map { skillName ->
            val mod = if (sheet != null) {
                val entry = sheet.skills.firstOrNull { it.name.equals(skillName, ignoreCase = true) }
                if (entry != null) entry.mod else {
                    val abbrevIdx = RollEngine.SKILL_ABILITY[skillName.lowercase()] ?: -1
                    if (abbrevIdx >= 0) sheet.mod(abbrevIdx) else 0
                }
            } else 0
            skillName to mod
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Custom Action", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                FilterChip(
                    selected = isOoc,
                    onClick = { isOoc = !isOoc },
                    label = { Text(if (isOoc) "💬 OOC On" else "💬 OOC Off", style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.errorContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onErrorContainer
                    )
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isOoc) {
                    Text(
                        "Quick OOC questions:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val quickChips = listOf(
                            "Where am I",
                            "Current objective",
                            "Who is here",
                            "My HP and gear"
                        )
                        quickChips.forEach { chipLabel ->
                            FilterChip(
                                selected = customText.contains(chipLabel, ignoreCase = true),
                                onClick = {
                                    customText = "OOC: $chipLabel"
                                    onSend("OOC: $chipLabel", null)
                                },
                                label = { Text(chipLabel, style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            )
                        }
                    }
                } else {
                    Text(
                        "Select Ability / Skill for test (optional):",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        skillList.forEach { (skillName, mod) ->
                            val isSelected = selectedSkill == skillName
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    selectedSkill = if (isSelected) null else skillName
                                },
                                label = {
                                    val signStr = if (mod >= 0) "+$mod" else "$mod"
                                    Text("$skillName ($signStr)", style = MaterialTheme.typography.labelSmall)
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = customText,
                    onValueChange = { customText = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                    placeholder = { Text(if (isOoc) "Ask the DM an out-of-character question..." else "Describe what you want to do...") },
                    shape = RoundedCornerShape(12.dp),
                    maxLines = 4
                )

                LaunchedEffect(Unit) {
                    focusRequester.requestFocus()
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (customText.isNotBlank()) {
                        val cleanInput = customText.trim()
                        val finalText = if (isOoc && !cleanInput.startsWith("OOC:", ignoreCase = true)) "OOC: $cleanInput" else cleanInput
                        onSend(finalText, selectedSkill)
                    }
                },
                enabled = customText.isNotBlank()
            ) {
                Text("Send Action")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun StoryProposalCard(
    proposal: ProposalEntity,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    modifier: Modifier = Modifier
) {
    val payload = remember(proposal.payload) {
        runCatching { org.json.JSONObject(proposal.payload) }.getOrNull()
    }
    val name = payload?.optString("name") ?: "New Discovery"
    val summary = payload?.optString("summary") ?: ""

    val (badgeIcon, badgeColor) = when (proposal.kind.uppercase()) {
        "PLACE" -> "📍 Place" to MaterialTheme.colorScheme.primary
        "NPC" -> "👤 NPC" to MaterialTheme.colorScheme.secondary
        "QUEST" -> "📜 Quest" to MaterialTheme.colorScheme.tertiary
        else -> "💡 ${proposal.kind}" to MaterialTheme.colorScheme.outline
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.5f)),
        tonalElevation = 3.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = badgeColor.copy(alpha = 0.15f)
                ) {
                    Text(
                        text = badgeIcon,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeColor,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = "New DM Proposal",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }

            Text(
                text = name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            if (summary.isNotBlank()) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onReject,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier.padding(end = 8.dp)
                ) {
                    Text("Reject")
                }
                Button(
                    onClick = onAccept
                ) {
                    Text("Accept")
                }
            }
        }
    }
}

