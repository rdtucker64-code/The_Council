package com.dmgallery.campfire

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun EconomyPip(label: String, available: Boolean, note: String = "") {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (available) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    ) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (available) "●" else "○", style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.width(4.dp))
            Text(
                label + note,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                textDecoration = if (available) null else TextDecoration.LineThrough
            )
        }
    }
}

@Composable
private fun TurnBtn(text: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
    ) { Text(text, style = MaterialTheme.typography.labelMedium) }
}

@Composable
private fun CombatantRow(
    tokenTag: String,
    name: String,
    ac: Int,
    hp: Int,
    hpMax: Int,
    weaponSummary: String = "",
    distanceFeet: Int? = null,
    onTapToken: (() -> Unit)? = null,
    onAdjust: ((Int) -> Unit)? = null
) {
    val dead = hp <= 0
    val frac = if (hpMax > 0) (hp.toFloat() / hpMax).coerceIn(0f, 1f) else 0f
    Column(
        Modifier
            .fillMaxWidth()
            .let { if (onTapToken != null && !dead) it.clickable { onTapToken() } else it }
            .padding(vertical = 2.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = if (dead) Color.DarkGray else Color(0xFFB71C1C)
            ) {
                Text(
                    tokenTag,
                    color = Color.White,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.width(6.dp))
            Text("AC $ac", style = MaterialTheme.typography.labelSmall)
            if (distanceFeet != null && !dead) {
                Spacer(Modifier.width(6.dp))
                Text("${distanceFeet}ft", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(6.dp))
            Text(if (dead) "DEAD" else "HP $hp/$hpMax", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (onAdjust != null) {
                IconButton(onClick = { onAdjust(-1) }, modifier = Modifier.size(24.dp)) { Text("-", fontWeight = FontWeight.Bold) }
                IconButton(onClick = { onAdjust(1) }, modifier = Modifier.size(24.dp)) { Text("+", fontWeight = FontWeight.Bold) }
            }
        }
        if (weaponSummary.isNotBlank() && !dead) {
            Text(
                "Arms: $weaponSummary",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LinearProgressIndicator(
            progress = { frac },
            modifier = Modifier.fillMaxWidth().height(4.dp),
            color = if (dead) Color.Gray else if (frac > 0.5f) Color(0xFF4CAF50) else Color(0xFFE53935)
        )
    }
}

@Composable
private fun PickDialog(
    title: String,
    subtitle: String = "",
    options: List<Pair<String, () -> Unit>>,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (subtitle.isNotBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (options.isEmpty()) Text("No valid actions available for this distance/turn state.")
                options.forEach { (label, action) ->
                    OutlinedButton(
                        onClick = action,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Text(label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

private fun tokenLabelForEnemy(enemy: Enemy, index: Int): String {
    val first = enemy.label.trim().firstOrNull { it.isLetter() }?.uppercaseChar() ?: 'E'
    val numMatch = Regex("(\\d+)$").find(enemy.label.trim())
    return if (numMatch != null) {
        "$first${numMatch.groupValues[1]}"
    } else {
        "$first${index + 1}"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CombatTurnPanel(vm: ChatViewModel) {
    val combat = vm.combatState
    val turn = vm.turnState
    val sheet = vm.sheet
    if (!combat.active || sheet == null) return

    val econ = turn.economy
    val enabled = !vm.busy
    val downed = sheet.hp <= 0
    val canStart = enabled && !downed && econ.canStartAction

    var expanded by rememberSaveable { mutableStateOf(true) }
    var dialog by remember { mutableStateOf("") }
    var selectedTile by remember { mutableStateOf<GridPos?>(null) }
    var selectedEnemyId by remember { mutableStateOf<String?>(null) }

    val features = remember(sheet.cls, sheet.level) {
        DndRules.featuresForClassAndLevel(sheet.cls, sheet.level)
            .filter { it.name in setOf("Second Wind", "Action Surge", "Rage", "Cunning Action") }
    }

    val blockedTiles = remember(combat.enemies, turn.allies, combat.playerX, combat.playerY) {
        val set = mutableSetOf<GridPos>()
        combat.enemies.filter { !it.isDown }.forEach { set.add(GridPos(it.x, it.y)) }
        turn.allies.filter { !it.isDown }.forEach { set.add(GridPos(it.x, it.y)) }
        set
    }

    fun standard(kind: String) {
        vm.doTurnAction { s -> CombatTurns.takeAction(vm.combatState, vm.turnState, s, kind) }
    }

    val order = CombatTurns.orderOf(combat, turn, sheet.mod(1))
    fun nameOf(id: String): String = when {
        id == "player" -> "You (@)"
        else -> combat.enemies.firstOrNull { it.id == id }?.label
            ?: turn.allies.firstOrNull { it.id == id }?.let { "🤝 ${it.label}" }
            ?: id
    }

    Surface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header: round + scene location + End Turn
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f).clickable { expanded = !expanded }) {
                    Text(
                        "⚔️ Round ${combat.round} · ${combat.grid.locationName} ${if (expanded) "▾" else "▸"}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Tap ground to Move / AoE · Tap enemy to Attack / Cast · Tap @ for Self",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (downed) {
                        val canYield = EnemyLethalityClassifier.canSparePlayer(
                            enemies = combat.enemies,
                            isClimax = false,
                            entryState = CrawlEntryState.NORMAL,
                            factions = emptyList()
                        )
                        if (canYield) {
                            OutlinedButton(
                                onClick = { vm.performYieldAtZeroHp() },
                                enabled = enabled,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) { Text("🏳️ Yield", fontWeight = FontWeight.Bold) }
                        }
                    }
                    Button(
                        onClick = { if (downed) vm.performDeathSave() else vm.endPlayerTurn() },
                        enabled = enabled,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)
                    ) { Text(if (downed) "🎲 Death Save" else "End Turn ▶", fontWeight = FontWeight.Bold) }
                }
            }

            // Action + Movement economy pips
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                EconomyPip(
                    "Move",
                    econ.movementLeft > 0 && !downed,
                    " ${econ.movementLeft * 5}/${econ.movementMax * 5}ft (${econ.movementLeft})"
                )
                val actionNote = buildString {
                    if (econ.attacksLeft > 0) append(" (${econ.attacksLeft} atk left)")
                    if (econ.extraActions > 0) append(" +${econ.extraActions}")
                }
                EconomyPip("Action", econ.actionAvailable && !downed, actionNote)
                EconomyPip("Bonus", !econ.bonusUsed && !downed)
                EconomyPip(
                    "Reaction", !econ.reactionUsed && !downed,
                    if (econ.readiedReaction.isNotEmpty() && !econ.reactionUsed) " (${econ.readiedReaction})" else ""
                )
                if (econ.dodging) EconomyPip("Dodging", true)
                if (econ.disengaged) EconomyPip("Disengaged", true)
                if (sheet.isRaging) EconomyPip("Raging", true, " (${sheet.rageRoundsLeft})")
                if (econ.acBonus > 0) EconomyPip("AC +${econ.acBonus}", true)
            }

            if (vm.turnMessage.isNotBlank()) {
                Text(
                    vm.turnMessage,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold
                )
            }

            if (expanded) {
                // OSRS-Style Interactive ASCII Battlemap Grid
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFF14181D),
                    border = BorderStroke(1.dp, Color(0xFF3A4452)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        for (y in 0 until combat.grid.height) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                for (x in 0 until combat.grid.width) {
                                    val isPlayer = x == combat.playerX && y == combat.playerY
                                    val enemyIdx = combat.enemies.indexOfFirst { !it.isDown && it.x == x && it.y == y }
                                    val enemyHere = if (enemyIdx >= 0) combat.enemies[enemyIdx] else null
                                    val allyIdx = turn.allies.indexOfFirst { !it.isDown && it.x == x && it.y == y }
                                    val allyHere = if (allyIdx >= 0) turn.allies[allyIdx] else null
                                    val tile = combat.grid.tileAt(x, y)

                                    val pathCost = if (!isPlayer && enemyHere == null && allyHere == null && tile.passable && econ.movementLeft > 0) {
                                        val p = BattleMap.findPath(combat.grid, combat.playerX, combat.playerY, x, y, blockedTiles)
                                        if (p.reachable) p.totalCost else 999
                                    } else 999
                                    val isReachableNow = pathCost <= econ.movementLeft

                                    val bgColor = when {
                                        isPlayer -> Color(0xFF1B5E20)
                                        enemyHere != null -> Color(0xFFB71C1C)
                                        allyHere != null -> Color(0xFF0D47A1)
                                        !tile.passable -> Color(0xFF2C3038)
                                        isReachableNow -> Color(0xFF1E3329)
                                        tile == TileType.COVER -> Color(0xFF3E3524)
                                        tile == TileType.DIFFICULT -> Color(0xFF282438)
                                        else -> Color(0xFF1C222B)
                                    }
                                    val borderColor = when {
                                        isPlayer -> Color(0xFF66BB6A)
                                        enemyHere != null -> Color(0xFFEF5350)
                                        allyHere != null -> Color(0xFF42A5F5)
                                        isReachableNow -> Color(0xFF2E5741)
                                        else -> Color(0xFF2B3340)
                                    }
                                    val cellText = when {
                                        isPlayer -> "@"
                                        enemyHere != null -> tokenLabelForEnemy(enemyHere, enemyIdx)
                                        allyHere != null -> "A${allyIdx + 1}"
                                        else -> tile.glyph.toString()
                                    }
                                    val textColor = when {
                                        isPlayer -> Color(0xFFA5D6A7)
                                        enemyHere != null -> Color(0xFFFFCDD2)
                                        allyHere != null -> Color(0xFFBBDEFB)
                                        !tile.passable -> Color(0xFF78909C)
                                        tile == TileType.COVER -> Color(0xFFFFE082)
                                        tile == TileType.DIFFICULT -> Color(0xFFB39DDB)
                                        isReachableNow -> Color(0xFF81C784)
                                        else -> Color(0xFF90A4AE)
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(bgColor)
                                            .border(1.dp, borderColor, RoundedCornerShape(4.dp))
                                            .clickable(enabled = enabled && !downed) {
                                                when {
                                                    isPlayer -> {
                                                        dialog = "self"
                                                    }
                                                    enemyHere != null -> {
                                                        selectedEnemyId = enemyHere.id
                                                        dialog = "enemy_menu"
                                                    }
                                                    else -> {
                                                        selectedTile = GridPos(x, y)
                                                        dialog = "ground_menu"
                                                    }
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = cellText,
                                            color = textColor,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(4.dp))
                        Text(
                            "@ You (${combat.playerX},${combat.playerY}) · E# Enemy · . Open · = Cover (+2 AC) · ~ Difficult · # Wall",
                            color = Color(0xFFB0BEC5),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                // Turn order
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Order:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    for (id in order) {
                        val me = id == "player"
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (me) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.15f)
                        ) {
                            Text(
                                nameOf(id),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (me) FontWeight.ExtraBold else FontWeight.Normal,
                                color = if (me) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                if (!downed) {
                    Text("Self / Utility / Bonus Actions", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        TurnBtn("Dodge", canStart) { standard("Dodge") }
                        TurnBtn("Dash", canStart) { standard("Dash") }
                        TurnBtn("Disengage", canStart) { standard("Disengage") }
                        TurnBtn("Hide", canStart) { standard("Hide") }
                        TurnBtn("💨 Flee", canStart) { vm.performFlee() }
                        TurnBtn("🧪 Item", canStart) { dialog = "item" }
                        if (sheet.spells.isNotEmpty()) TurnBtn("✨ Spells", enabled) { dialog = "spell" }
                        for (f in features) {
                            val usesLeft = if (f.usesMax > 0) f.usesMax - (sheet.featureUses[f.name] ?: 0) else -1
                            val label = f.name + if (usesLeft >= 0) " ($usesLeft)" else ""
                            val ok = when (f.name) {
                                "Action Surge" -> enabled && usesLeft != 0
                                "Rage" -> enabled && !econ.bonusUsed && usesLeft != 0 && !sheet.isRaging
                                else -> enabled && !econ.bonusUsed && usesLeft != 0
                            }
                            TurnBtn(label, ok) {
                                if (f.name == "Cunning Action") dialog = "cunning"
                                else vm.doTurnAction { s -> CombatTurns.useFeature(vm.combatState, vm.turnState, s, f.name) }
                            }
                        }
                        TurnBtn("↩️ Reaction", enabled && !econ.reactionUsed && econ.readiedReaction.isEmpty()) { dialog = "reaction" }
                        TurnBtn("🤝 + Companion", enabled) { dialog = "companion" }
                    }
                }

                // Combatants list (also clickable to open the OSRS enemy menu!)
                HorizontalDivider()
                combat.enemies.forEachIndexed { idx, en ->
                    val dist = BattleMap.distanceFeet(combat.playerX, combat.playerY, en.x, en.y)
                    val arms = buildString {
                        append(en.attackName)
                        if (en.hasRangedAttack) append(" / ${en.rangedAttackName}")
                    }
                    CombatantRow(
                        tokenTag = tokenLabelForEnemy(en, idx),
                        name = "${en.label} (${en.x},${en.y})",
                        ac = en.ac,
                        hp = en.hp,
                        hpMax = en.hpMax,
                        weaponSummary = arms,
                        distanceFeet = dist,
                        onTapToken = {
                            selectedEnemyId = en.id
                            dialog = "enemy_menu"
                        },
                        onAdjust = { d -> vm.updateEnemyHp(en.id, d) }
                    )
                }
                turn.allies.forEachIndexed { idx, al ->
                    CombatantRow(
                        tokenTag = "A${idx + 1}",
                        name = "🤝 ${al.label} (${al.x},${al.y})",
                        ac = al.ac,
                        hp = al.hp,
                        hpMax = al.hpMax
                    )
                }

                if (turn.log.isNotEmpty()) {
                    HorizontalDivider()
                    for (msg in turn.log.takeLast(8)) {
                        Text(msg, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }

    // ---- OSRS-Style Tile & Token Menus ----
    when (dialog) {
        "ground_menu" -> {
            val pos = selectedTile
            if (pos == null) {
                dialog = ""
            } else {
                val tile = combat.grid.tileAt(pos.x, pos.y)
                val distSpaces = BattleMap.chebyshevDistance(combat.playerX, combat.playerY, pos.x, pos.y)
                val pathRes = BattleMap.findPath(combat.grid, combat.playerX, combat.playerY, pos.x, pos.y, blockedTiles)
                val aoeSpells = DndRules.aoeSpellsForGround(sheet, distSpaces)
                val options = mutableListOf<Pair<String, () -> Unit>>()

                if (tile.passable && pathRes.reachable) {
                    if (pathRes.totalCost <= econ.movementLeft) {
                        options.add(
                            "🥾 Walk here (${pathRes.totalCost * 5} ft / ${pathRes.totalCost} move)" to {
                                dialog = ""
                                vm.doTurnAction { s ->
                                    CombatTurns.movePlayer(vm.combatState, vm.turnState, s, pos.x, pos.y)
                                }
                            }
                        )
                    } else if (econ.canStartAction && pathRes.totalCost <= econ.movementLeft + (sheet.speed / 5).coerceAtLeast(1)) {
                        options.add(
                            "💨 Dash & Walk here (${pathRes.totalCost * 5} ft — uses Action + Move)" to {
                                dialog = ""
                                vm.doTurnAction { s ->
                                    val dashed = CombatTurns.takeAction(vm.combatState, vm.turnState, s, "Dash")
                                    if (dashed.ok) {
                                        CombatTurns.movePlayer(dashed.combat, dashed.turn, dashed.sheet, pos.x, pos.y)
                                    } else dashed
                                }
                            }
                        )
                    }
                }

                if (econ.actionAvailable) {
                    for (sp in aoeSpells) {
                        val rule = DndRules.findSpellRule(sp.name)
                        val radiusFt = (rule?.aoeRadiusSpaces ?: 1) * 5
                        val slotTag = if (sp.level == 0) "cantrip" else "L${sp.level} slot"
                        options.add(
                            "💥 Cast ${sp.name} here ($slotTag · ${radiusFt}ft radius)" to {
                                dialog = ""
                                vm.doTurnAction { s ->
                                    CombatTurns.castAoeSpellOnGround(vm.combatState, vm.turnState, s, sp, pos.x, pos.y)
                                }
                            }
                        )
                    }
                }

                PickDialog(
                    title = "${tile.label} (${pos.x}, ${pos.y})",
                    subtitle = "Distance: $distSpaces ${if (distSpaces == 1) "space" else "spaces"} (${distSpaces * 5} ft) · Move left: ${econ.movementLeft * 5} ft",
                    options = options,
                    onDismiss = { dialog = "" }
                )
            }
        }

        "enemy_menu" -> {
            val foe = combat.enemies.firstOrNull { it.id == selectedEnemyId && !it.isDown }
            if (foe == null) {
                dialog = ""
            } else {
                val distSpaces = BattleMap.chebyshevDistance(combat.playerX, combat.playerY, foe.x, foe.y)
                val validAttacks = DndRules.resolvePlayerAttacksForDistance(sheet, distSpaces)
                val validSpells = DndRules.spellsForEnemyAtDistance(sheet, distSpaces)
                val options = mutableListOf<Pair<String, () -> Unit>>()

                val rangeCategory = when {
                    distSpaces == 1 -> "Adjacent Melee Range (5 ft)"
                    distSpaces == 2 -> "Close / Reach / Ranged (10 ft)"
                    else -> "Ranged Distance (${distSpaces * 5} ft / $distSpaces spaces)"
                }

                if (econ.actionAvailable) {
                    for (atk in validAttacks) {
                        val icon = if (distSpaces == 1) "⚔️" else "🏹"
                        val atkType = if (distSpaces == 1) "Melee" else "Ranged"
                        options.add(
                            "$icon $atkType Attack: ${atk.name} (${signed(atk.bonus)}, ${atk.damage})" to {
                                dialog = ""
                                vm.doTurnAction { s ->
                                    CombatTurns.playerAttack(vm.combatState, vm.turnState, s, atk, foe.id)
                                }
                            }
                        )
                    }
                }

                for (sp in validSpells) {
                    val rule = DndRules.findSpellRule(sp.name)
                    val isBonus = rule?.isBonusAction == true
                    val canCast = if (isBonus) !econ.bonusUsed else econ.actionAvailable
                    if (canCast) {
                        val spellType = when {
                            rule?.isAoe == true -> "AoE Spell"
                            rule?.isMeleeSpell == true -> "Melee Spell Attack"
                            rule?.isAttack == true -> "Ranged Spell Attack"
                            else -> "Spell"
                        }
                        val slotTag = if (sp.level == 0) "cantrip" else "L${sp.level}"
                        options.add(
                            "✨ $spellType: ${sp.name} ($slotTag)" to {
                                dialog = ""
                                vm.doTurnAction { s ->
                                    if (rule?.isAoe == true) {
                                        CombatTurns.castAoeSpellOnGround(vm.combatState, vm.turnState, s, sp, foe.x, foe.y)
                                    } else {
                                        CombatTurns.castSpell(vm.combatState, vm.turnState, s, sp, foe.id)
                                    }
                                }
                            }
                        )
                    }
                }

                // If enemy is not adjacent, offer a quick option to move adjacent if reachable!
                if (distSpaces > 1 && econ.movementLeft > 0) {
                    val adjTile = BattleMap.moveTowards(
                        grid = combat.grid,
                        startX = combat.playerX,
                        startY = combat.playerY,
                        targetX = foe.x,
                        targetY = foe.y,
                        maxSpaces = econ.movementLeft,
                        blocked = blockedTiles,
                        stopAdjacent = true
                    )
                    if (adjTile.x != combat.playerX || adjTile.y != combat.playerY) {
                        val path = BattleMap.findPath(combat.grid, combat.playerX, combat.playerY, adjTile.x, adjTile.y, blockedTiles)
                        if (path.reachable && path.totalCost <= econ.movementLeft) {
                            val reachesMelee = BattleMap.chebyshevDistance(adjTile.x, adjTile.y, foe.x, foe.y) == 1
                            val moveLabel = if (reachesMelee) {
                                "🥾 Move adjacent to ${foe.label} (${path.totalCost * 5} ft)"
                            } else {
                                "🥾 Move closer to ${foe.label} -> (${adjTile.x}, ${adjTile.y}) (${path.totalCost * 5} ft)"
                            }
                            options.add(
                                moveLabel to {
                                    dialog = ""
                                    vm.doTurnAction { s ->
                                        CombatTurns.movePlayer(vm.combatState, vm.turnState, s, adjTile.x, adjTile.y)
                                    }
                                }
                            )
                        }
                    }
                }

                PickDialog(
                    title = "${foe.label} (HP ${foe.hp}/${foe.hpMax} · AC ${foe.ac})",
                    subtitle = "$rangeCategory · Wields: ${foe.attackName}${if (foe.hasRangedAttack) " / ${foe.rangedAttackName}" else ""}",
                    options = options,
                    onDismiss = { dialog = "" }
                )
            }
        }

        "self" -> {
            val selfOptions = mutableListOf<Pair<String, () -> Unit>>()
            if (canStart) {
                selfOptions.add("🛡️ Dodge (Action)" to { dialog = ""; standard("Dodge") })
                selfOptions.add("💨 Dash (+${sheet.speed} ft movement, Action)" to { dialog = ""; standard("Dash") })
                selfOptions.add("↪️ Disengage (No opportunity attacks, Action)" to { dialog = ""; standard("Disengage") })
                selfOptions.add("🫥 Hide (Stealth check, Action)" to { dialog = ""; standard("Hide") })
            }
            for (sp in sheet.spells) {
                val rule = DndRules.findSpellRule(sp.name)
                if (rule != null && (!rule.targetsEnemy || rule.isHealing)) {
                    val isBonus = rule.isBonusAction
                    val ok = if (isBonus) !econ.bonusUsed else econ.actionAvailable
                    if (ok) {
                        selfOptions.add(
                            "💚 Cast ${sp.name} (${if (isBonus) "Bonus" else "Action"})" to {
                                dialog = ""
                                vm.doTurnAction { s -> CombatTurns.castSpell(vm.combatState, vm.turnState, s, sp, null) }
                            }
                        )
                    }
                }
            }
            for (item in sheet.inventory.filter { DndRules.findConsumableRule(it.name) != null }) {
                if (canStart) {
                    selfOptions.add(
                        "🧪 Use ${item.name} (x${item.qty}, Action)" to {
                            dialog = ""
                            vm.doTurnAction { s -> CombatTurns.useItem(vm.combatState, vm.turnState, s, item) }
                        }
                    )
                }
            }
            PickDialog(
                title = "${sheet.name} (@ at ${combat.playerX}, ${combat.playerY})",
                subtitle = "HP ${sheet.hp}/${sheet.hpMax} · AC ${sheet.ac + econ.acBonus} · Move ${econ.movementLeft * 5}/${econ.movementMax * 5} ft",
                options = selfOptions,
                onDismiss = { dialog = "" }
            )
        }

        "item" -> PickDialog(
            title = "Use an item (Action)",
            options = sheet.inventory.filter { DndRules.findConsumableRule(it.name) != null }.map { item ->
                "${item.name} x${item.qty}" to {
                    dialog = ""
                    vm.doTurnAction { s -> CombatTurns.useItem(vm.combatState, vm.turnState, s, item) }
                }
            },
            onDismiss = { dialog = "" }
        )

        "spell" -> {
            val livingFoes = combat.enemies.filter { !it.isDown }
            PickDialog(
                title = "Cast a spell",
                subtitle = "Tip: You can also tap an enemy or ground tile directly to cast!",
                options = sheet.spells.sortedBy { it.level }.map { sp ->
                    val rule = DndRules.findSpellRule(sp.name)
                    val tag = when {
                        rule?.isAoe == true -> "AoE"
                        rule?.isMeleeSpell == true -> "Melee 5ft"
                        rule?.isHealing == true -> "Heal"
                        else -> "${(rule?.rangeSpaces ?: 12) * 5}ft"
                    }
                    "${sp.name} (${if (sp.level == 0) "cantrip" else "L${sp.level}"} · $tag)" to {
                        dialog = ""
                        val target = livingFoes.minByOrNull {
                            BattleMap.chebyshevDistance(combat.playerX, combat.playerY, it.x, it.y)
                        }
                        vm.doTurnAction { s ->
                            if (rule?.isAoe == true && target != null) {
                                CombatTurns.castAoeSpellOnGround(vm.combatState, vm.turnState, s, sp, target.x, target.y)
                            } else {
                                CombatTurns.castSpell(vm.combatState, vm.turnState, s, sp, target?.id)
                            }
                        }
                    }
                },
                onDismiss = { dialog = "" }
            )
        }

        "cunning" -> PickDialog(
            title = "Cunning Action (Bonus)",
            options = listOf("Hide", "Dash", "Disengage").map { opt ->
                opt to {
                    dialog = ""
                    vm.doTurnAction { s -> CombatTurns.useFeature(vm.combatState, vm.turnState, s, "Cunning Action", opt) }
                }
            },
            onDismiss = { dialog = "" }
        )

        "reaction" -> PickDialog(
            title = "Reaction",
            options = CombatTurns.availableReactions(sheet).map { label ->
                label to {
                    dialog = ""
                    vm.doTurnAction { s -> CombatTurns.useReaction(vm.combatState, vm.turnState, s, label) }
                }
            },
            onDismiss = { dialog = "" }
        )

        "companion" -> QuickAddDialog(
            title = "Add companion",
            labels = listOf("Name", "Creature type (e.g. Wolf, Guard)"),
            onDismiss = { dialog = "" },
            onConfirm = { v ->
                vm.addCompanion(v[0], v.getOrElse(1) { "" }.ifBlank { v[0] })
                dialog = ""
            }
        )
    }
}
