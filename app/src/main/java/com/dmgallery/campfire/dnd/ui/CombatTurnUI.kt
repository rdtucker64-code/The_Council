package com.dmgallery.campfire

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp

@Composable
fun EconomyPip(label: String, available: Boolean, note: String = "") {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (available) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    ) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (available) "*" else "o", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelMedium)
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
fun TurnBtn(text: String, enabled: Boolean, onClick: () -> Unit) {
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
fun PickDialog(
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

/**
 * Out-of-combat walkable room map panel mounted in ActiveChatScreen for non-one-shot D&D campaigns.
 * Shares the exact same [BattleMapView] and room layout that combat runs on when a fight starts.
 */
@Composable
fun RoomWalkMapPanel(
    vm: ChatViewModel,
    modifier: Modifier = Modifier
) {
    val room = vm.activeRoomMap ?: return
    if (vm.combatState.active) return

    var selectedNpc by remember { mutableStateOf<MapNpcToken?>(null) }
    var selectedTroop by remember { mutableStateOf<TroopEntity?>(null) }
    var selectedFurniture by remember { mutableStateOf<Pair<FurnitureObject, GridPos>?>(null) }
    var selectedExit by remember { mutableStateOf<MapExit?>(null) }
    var showSelfMenu by remember { mutableStateOf(false) }

    val inExpandedConv = !vm.activeConversationNpcName.isNullOrBlank() && vm.conversationCardExpanded

    Column(modifier = modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        BattleMapView(
            grid = room.grid,
            playerX = room.playerX,
            playerY = room.playerY,
            playerElevatedObjectId = room.playerElevatedObjectId,
            enemies = emptyList(),
            allies = vm.turnState.allies,
            npcs = room.npcs,
            exits = room.exits,
            troops = if (room.roomType.startsWith("TOWN_", ignoreCase = true)) vm.activeTownTroops else emptyList(),
            isCombatActive = false,
            moveAnimations = vm.mapMoveAnimations,
            animationNonce = vm.mapAnimationNonce,
            userExpanded = vm.walkMapExpanded,
            onToggleExpanded = { vm.walkMapExpanded = !vm.walkMapExpanded },
            isConversationExpanded = inExpandedConv,
            interactionEnabled = !vm.busy && !vm.conversationBusy,
            floorIndex = room.floorIndex,
            roomType = room.roomType,
            isDashEnabled = vm.walkDashEnabled,
            onToggleDash = { vm.walkDashEnabled = !vm.walkDashEnabled },
            onTapTarget = { target ->
                when (target) {
                    is MapTapTarget.Ground -> {
                        vm.walkPlayerOnRoomMap(target.gridX, target.gridY)
                    }
                    is MapTapTarget.NpcToken -> {
                        selectedNpc = target.npc
                    }
                    is MapTapTarget.TroopToken -> {
                        selectedTroop = target.troop
                    }
                    is MapTapTarget.Furniture -> {
                        selectedFurniture = target.furniture to GridPos(target.gridX, target.gridY)
                    }
                    is MapTapTarget.ExitTile -> {
                        selectedExit = target.exit
                    }
                    is MapTapTarget.Self -> {
                        showSelfMenu = true
                    }
                    is MapTapTarget.EnemyToken -> Unit
                }
            }
        )

        if (vm.walkMapMessage.isNotBlank() && vm.walkMapExpanded && !inExpandedConv) {
            Text(
                text = vm.walkMapMessage,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }

    selectedNpc?.let { npc ->
        val distFt = BattleMap.distanceFeet(room.playerX, room.playerY, npc.x, npc.y, room.grid.feetPerSquare)
        val roleTail = if (npc.roleHint.isNotBlank()) " · ${npc.roleHint}" else ""
        PickDialog(
            title = "${npc.name} [${npc.renderedAscii}]",
            subtitle = "Position (${npc.x}, ${npc.y}) · ${distFt}ft away$roleTail",
            options = listOf(
                "Talk to ${npc.name}" to {
                    selectedNpc = null
                    vm.walkToAndTalkToNpcOnRoomMap(npc)
                },
                "Examine ${npc.name}" to {
                    selectedNpc = null
                    vm.walkMapMessage = "${npc.name} stands at (${npc.x}, ${npc.y})${if (npc.roleHint.isNotBlank()) " (${npc.roleHint})" else ""}."
                },
                "Attack ${npc.name} (Start Fight Here)" to {
                    selectedNpc = null
                    vm.attackNpcOnRoomMap(npc)
                }
            ),
            onDismiss = { selectedNpc = null }
        )
    }

    selectedTroop?.let { troop ->
        val distFt = BattleMap.distanceFeet(room.playerX, room.playerY, troop.x, troop.y, room.grid.feetPerSquare)
        val sideLabel = if (troop.isAllied) "Allied Formation" else "Hostile Force"
        val opts = buildList {
            if (troop.isAllied) {
                add(
                    (if (troop.playerAttached) "Detach from ${troop.name}" else "Join ${troop.name}") to {
                        selectedTroop = null
                        vm.toggleAttachToTroopOnTownMap(troop)
                    }
                )
                add(
                    "March to ${troop.name} (${troop.x}, ${troop.y})" to {
                        selectedTroop = null
                        vm.walkPlayerOnRoomMap(troop.x, troop.y)
                    }
                )
            } else {
                add(
                    "Engage ${troop.name} (Zoom In -> Wave 1)" to {
                        selectedTroop = null
                        vm.engageEnemyTroopOnTownMap(troop)
                    }
                )
            }
            add(
                "Inspect Roster (${troop.mix().formatSummary()})" to {
                    selectedTroop = null
                    vm.walkMapMessage = "${troop.name} ${troop.asciiBadge()}: ${troop.mix().formatSummary()} at (${troop.x}, ${troop.y})."
                }
            )
        }
        PickDialog(
            title = "${troop.name} ${troop.asciiBadge()}",
            subtitle = "$sideLabel · ${troop.poolCount} units · ${troop.footprintDim()}x${troop.footprintDim()} · ${distFt}ft away",
            options = opts,
            onDismiss = { selectedTroop = null }
        )
    }

    selectedFurniture?.let { (obj, tapPos) ->
        val distFt = BattleMap.distanceFeet(room.playerX, room.playerY, tapPos.x, tapPos.y, room.grid.feetPerSquare)
        val options = mutableListOf<Pair<String, () -> Unit>>()
        if (obj.interactable) {
            options.add(
                "${obj.interactionVerb}: ${obj.name}" to {
                    selectedFurniture = null
                    vm.interactWithFurnitureOnRoomMap(obj, sendSearchToChat = false)
                }
            )
            options.add(
                "Search ${obj.name} thoroughly (Ask DM / Roll)" to {
                    selectedFurniture = null
                    vm.interactWithFurnitureOnRoomMap(obj, sendSearchToChat = true)
                }
            )
        }
        if (obj.climbable && room.playerElevatedObjectId != obj.id) {
            options.add(
                "Climb onto ${obj.name} (DC ${obj.climbDc}, +extra move)" to {
                    selectedFurniture = null
                    vm.climbFurnitureOnRoomMap(obj, tapPos.x, tapPos.y)
                }
            )
        }
        if (!obj.blocksMovement && !(room.playerX == tapPos.x && room.playerY == tapPos.y)) {
            options.add(
                "Walk onto square (${tapPos.x}, ${tapPos.y})" to {
                    selectedFurniture = null
                    vm.walkPlayerOnRoomMap(tapPos.x, tapPos.y)
                }
            )
        }
        PickDialog(
            title = "${obj.name} [${obj.asciiTag}]",
            subtitle = "Size: ${obj.widthFeet}x${obj.depthFeet}ft · Pos (${tapPos.x}, ${tapPos.y}) · ${distFt}ft away" +
                if (obj.grantsCover) " · Grants Cover" else "",
            options = options,
            onDismiss = { selectedFurniture = null }
        )
    }

    selectedExit?.let { exit ->
        val exitSubtitle = if (exit.kind == MapExitKind.WINDOW && exit.sourceFloorIndex > 0) {
            "Floor ${exit.sourceFloorIndex + 1} window (${exit.x}, ${exit.y}) · Climbing out risks ${exit.sourceFloorIndex}d6 fall damage (DC 12 Acrobatics for half)"
        } else {
            "Exit at (${exit.x}, ${exit.y})"
        }
        val exitOpts = buildList {
            add(
                "${exit.kind.defaultVerb}: ${exit.label}" to {
                    selectedExit = null
                    vm.stepThroughMapExit(exit)
                }
            )
            if (exit.kind != MapExitKind.WINDOW) {
                add(
                    "Walk to exit (${exit.x}, ${exit.y})" to {
                        selectedExit = null
                        vm.walkPlayerOnRoomMap(exit.x, exit.y)
                    }
                )
            }
        }
        PickDialog(
            title = "${exit.label} [${exit.kind.asciiGlyph}]",
            subtitle = exitSubtitle,
            options = exitOpts,
            onDismiss = { selectedExit = null }
        )
    }

    if (showSelfMenu) {
        val selfOpts = mutableListOf<Pair<String, () -> Unit>>()
        val exitHere = room.exits.firstOrNull { it.x == room.playerX && it.y == room.playerY }
        if (exitHere != null) {
            selfOpts.add(
                "${exitHere.kind.defaultVerb}: ${exitHere.label} [${exitHere.kind.asciiGlyph}]" to {
                    showSelfMenu = false
                    vm.stepThroughMapExit(exitHere)
                }
            )
        }
        val smallHere = room.grid.objectsAt(room.playerX, room.playerY).filter { !it.blocksMovement && it.interactable }
        for (obj in smallHere) {
            selfOpts.add(
                "${obj.interactionVerb}: ${obj.name} [${obj.asciiTag}]" to {
                    showSelfMenu = false
                    vm.interactWithFurnitureOnRoomMap(obj, sendSearchToChat = false)
                }
            )
        }
        val elevObj = room.grid.objectById(room.playerElevatedObjectId)
        if (elevObj != null) {
            val stepDownSquare = listOf(
                GridPos(room.playerX, room.playerY + 1),
                GridPos(room.playerX, room.playerY - 1),
                GridPos(room.playerX + 1, room.playerY),
                GridPos(room.playerX - 1, room.playerY)
            ).firstOrNull { room.grid.isPassable(it.x, it.y) && room.npcs.none { n -> n.x == it.x && n.y == it.y } }
            if (stepDownSquare != null) {
                selfOpts.add(
                    "Step down from ${elevObj.name} to (${stepDownSquare.x}, ${stepDownSquare.y})" to {
                        showSelfMenu = false
                        vm.walkPlayerOnRoomMap(stepDownSquare.x, stepDownSquare.y)
                    }
                )
            }
        }
        val attachedHere = vm.activeTownTroops.firstOrNull { it.playerAttached && it.isActive() }
        if (attachedHere != null) {
            selfOpts.add(
                "Detach from ${attachedHere.name} ${attachedHere.asciiBadge()}" to {
                    showSelfMenu = false
                    vm.toggleAttachToTroopOnTownMap(attachedHere)
                }
            )
        }
        if (room.roomType.startsWith("TOWN_", ignoreCase = true) && vm.activeTownTroops.none { it.isActive() }) {
            selfOpts.add(
                "Muster Skirmish Troops (Test Town Battle)" to {
                    showSelfMenu = false
                    vm.spawnTownSkirmishTroopsOnActiveMap()
                }
            )
        }
        selfOpts.add(
            "Look around room (Ask DM)" to {
                showSelfMenu = false
                vm.send("I look around ${room.locationName}.")
            }
        )
        PickDialog(
            title = "${vm.sheet?.name ?: "You"} (@ at ${room.playerX}, ${room.playerY})",
            subtitle = if (elevObj != null) "Standing on ${elevObj.name} (+1 high ground in combat)" else "Standing on open floor",
            options = selfOpts,
            onDismiss = { showSelfMenu = false }
        )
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
    val scaleFt = combat.grid.feetPerSquare

    var expanded by rememberSaveable { mutableStateOf(true) }
    var dialog by remember { mutableStateOf("") }
    var selectedTile by remember { mutableStateOf<GridPos?>(null) }
    var selectedEnemyId by remember { mutableStateOf<String?>(null) }
    var selectedFurniture by remember { mutableStateOf<Pair<FurnitureObject, GridPos>?>(null) }
    var targetingAoeSpell by remember { mutableStateOf<SpellEntry?>(null) }

    val features = remember(sheet.cls, sheet.level, sheet.subclass, sheet.abilities) {
        val automated = setOf(
            "Second Wind", "Action Surge", "Rage", "Reckless Attack", "Frenzy",
            "Cunning Action", "Fast Hands", "Lay on Hands", "Divine Smite",
            "Sacred Weapon", "Vow of Enmity", "Channel Divinity: Preserve Life",
            "Channel Divinity: Radiance of the Dawn", "Bardic Inspiration", "Cutting Words",
            "Wild Shape", "Combat Wild Shape: Heal", "Natural Recovery", "Arcane Recovery",
            "Arcane Ward", "Hex", "Hunter's Mark", "Flurry of Blows", "Patient Defense",
            "Step of the Wind", "Precision Attack", "Trip Attack", "Tides of Chaos", "Quickened Spell"
        )
        DndRules.featuresForClassAndLevel(sheet.cls, sheet.level, sheet.subclass, sheet.abilities)
            .filter { it.name in automated }
    }

    val blockedTiles = remember(combat.enemies, turn.allies) {
        val set = mutableSetOf<GridPos>()
        combat.enemies.filter { !it.isDown }.forEach { set.add(GridPos(it.x, it.y)) }
        turn.allies.filter { !it.isDown }.forEach { set.add(GridPos(it.x, it.y)) }
        set
    }

    // Single-pass distance field for OSRS menu cost lookups (0 per-cell searches!)
    val playerDistanceField = remember(combat.grid, combat.playerX, combat.playerY, blockedTiles, combat.playerElevatedObjectId) {
        BattleMap.computeDistanceField(
            grid = combat.grid,
            startX = combat.playerX,
            startY = combat.playerY,
            blocked = blockedTiles,
            elevatedObjectId = combat.playerElevatedObjectId
        )
    }

    fun standard(kind: String) {
        vm.doTurnAction { s -> CombatTurns.takeAction(vm.combatState, vm.turnState, s, kind) }
    }

    val order = CombatTurns.orderOf(combat, turn, sheet.mod(1))
    fun nameOf(id: String): String = when {
        id == "player" -> "You (@)"
        else -> combat.enemies.firstOrNull { it.id == id }?.label
            ?: turn.allies.firstOrNull { it.id == id }?.let { "Ally: ${it.label}" }
            ?: id
    }

    val aoeTargetRule = targetingAoeSpell?.let { DndRules.findSpellRule(it.name) }
    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0
    val bodyExpanded = expanded && !isImeVisible
    val nonCombatantNpcs = remember(vm.activeRoomMap?.npcs, combat.enemies) {
        vm.activeRoomMap?.npcs.orEmpty().filter { npc ->
            combat.enemies.none { !it.isDown && it.label.equals(npc.name, ignoreCase = true) }
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = if (isImeVisible) 64.dp else 440.dp)
                .verticalScroll(rememberScrollState())
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header: round + scene location + End Turn
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f).clickable { expanded = !expanded }) {
                    Text(
                        "Combat Round ${combat.round} · ${combat.grid.locationName} ${if (bodyExpanded) "[-]" else "[+]"}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    if (!isImeVisible) {
                        val activeEng = vm.activeTroopEngagement
                        val waveSub = if (activeEng != null) {
                            val alPool = vm.activeTownTroops.firstOrNull { it.id == activeEng.alliedTroopId }?.poolCount ?: 0
                            val enPool = vm.activeTownTroops.firstOrNull { it.id == activeEng.enemyTroopId }?.poolCount ?: 0
                            "[WAVE ${activeEng.waveNumber}] Allied Pool: $alPool · Enemy Pool: $enPool · Flee=Return"
                        } else {
                            "Tap foe=Attack · Tap ground=Move/AoE · Tap [bed]/[dsk]=Climb/Cover · Drag=Pan"
                        }
                        Text(
                            waveSub,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = if (activeEng != null) FontFamily.Monospace else null,
                            color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (downed && vm.canYieldCurrentFight) {
                        OutlinedButton(
                            onClick = { vm.performYieldAtZeroHp() },
                            enabled = enabled,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) { Text("Yield", fontWeight = FontWeight.Bold) }
                    }
                    Button(
                        onClick = { if (downed) vm.performDeathSave() else vm.endPlayerTurn() },
                        enabled = enabled,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)
                    ) { Text(if (downed) "Death Save" else "End Turn >", fontWeight = FontWeight.Bold) }
                }
            }

            // Action + Movement economy pips
            if (!isImeVisible) Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                EconomyPip(
                    "Move",
                    econ.movementLeft > 0 && !downed,
                    " ${econ.movementLeft * scaleFt}/${econ.movementMax * scaleFt}ft (${econ.movementLeft})"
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
                if (combat.playerElevatedObjectId.isNotBlank()) {
                    val objName = combat.grid.objectById(combat.playerElevatedObjectId)?.name ?: "Elevated"
                    EconomyPip("High Ground: $objName (+1 Atk)", true)
                }
                if (econ.dodging) EconomyPip("Dodging", true)
                if (econ.disengaged) EconomyPip("Disengaged", true)
                if (sheet.isRaging) EconomyPip("Raging", true, " (${sheet.rageRoundsLeft})")
                if (econ.acBonus > 0) EconomyPip("AC +${econ.acBonus}", true)
            }

            if (vm.turnMessage.isNotBlank() && !isImeVisible) {
                Text(
                    vm.turnMessage,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold
                )
            }

            if (bodyExpanded) {
                // Shared Two-Layer Scrollable ASCII BattleMapView
                BattleMapView(
                    grid = combat.grid,
                    playerX = combat.playerX,
                    playerY = combat.playerY,
                    playerElevatedObjectId = combat.playerElevatedObjectId,
                    enemies = combat.enemies,
                    allies = turn.allies,
                    npcs = nonCombatantNpcs,
                    exits = vm.activeRoomMap?.exits.orEmpty(),
                    isCombatActive = true,
                    movementBudgetSpaces = econ.movementLeft,
                    aoeTargetingSpellName = targetingAoeSpell?.name,
                    aoeRangeSpaces = aoeTargetRule?.rangeSpaces ?: 12,
                    moveAnimations = vm.mapMoveAnimations,
                    animationNonce = vm.mapAnimationNonce,
                    userExpanded = true,
                    onToggleExpanded = { expanded = !expanded },
                    interactionEnabled = enabled && !downed,
                    onCancelAoeTargeting = { targetingAoeSpell = null },
                    onTapTarget = { target ->
                        val pendingAoe = targetingAoeSpell
                        if (pendingAoe != null) {
                            val (tx, ty) = when (target) {
                                is MapTapTarget.Ground -> target.gridX to target.gridY
                                is MapTapTarget.EnemyToken -> target.enemy.x to target.enemy.y
                                is MapTapTarget.Furniture -> target.gridX to target.gridY
                                is MapTapTarget.ExitTile -> target.exit.x to target.exit.y
                                is MapTapTarget.NpcToken -> target.npc.x to target.npc.y
                                is MapTapTarget.TroopToken -> target.troop.x to target.troop.y
                                is MapTapTarget.Self -> combat.playerX to combat.playerY
                            }
                            targetingAoeSpell = null
                            vm.doTurnAction { s ->
                                CombatTurns.castAoeSpellOnGround(vm.combatState, vm.turnState, s, pendingAoe, tx, ty)
                            }
                            return@BattleMapView
                        }

                        when (target) {
                            is MapTapTarget.Self -> {
                                dialog = "self"
                            }
                            is MapTapTarget.EnemyToken -> {
                                selectedEnemyId = target.enemy.id
                                dialog = "enemy_menu"
                            }
                            is MapTapTarget.Furniture -> {
                                selectedFurniture = target.furniture to GridPos(target.gridX, target.gridY)
                                dialog = "furniture_menu"
                            }
                            is MapTapTarget.Ground -> {
                                selectedTile = GridPos(target.gridX, target.gridY)
                                dialog = "ground_menu"
                            }
                            is MapTapTarget.ExitTile -> {
                                selectedTile = GridPos(target.exit.x, target.exit.y)
                                dialog = "ground_menu"
                            }
                            is MapTapTarget.NpcToken -> {
                                selectedTile = GridPos(target.npc.x, target.npc.y)
                                dialog = "ground_menu"
                            }
                            is MapTapTarget.TroopToken -> {
                                selectedTile = GridPos(target.troop.x, target.troop.y)
                                dialog = "ground_menu"
                            }
                        }
                    }
                )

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
                        TurnBtn("Flee", canStart) { vm.performFlee() }
                        TurnBtn("Item", canStart) { dialog = "item" }
                        if (sheet.spells.isNotEmpty()) TurnBtn("Spells", enabled) { dialog = "spell" }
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
                        TurnBtn("Reaction", enabled && !econ.reactionUsed && econ.readiedReaction.isEmpty()) { dialog = "reaction" }
                        TurnBtn("+ Companion", enabled) { dialog = "companion" }
                    }
                }

                // Combatants list (also clickable to open the OSRS enemy menu!)
                HorizontalDivider()
                combat.enemies.forEachIndexed { idx, en ->
                    val dist = BattleMap.distanceFeet(combat.playerX, combat.playerY, en.x, en.y, scaleFt)
                    val arms = buildString {
                        append(en.attackName)
                        if (en.hasRangedAttack) append(" / ${en.rangedAttackName}")
                    }
                    CombatantRow(
                        tokenTag = asciiTokenForEnemy(en, idx),
                        name = "${en.label} (${en.x},${en.y})",
                        ac = en.ac,
                        hp = en.hp,
                        hpMax = en.hpMax,
                        weaponSummary = arms,
                        distanceFeet = dist,
                        onTapToken = {
                            if (enabled && !downed) {
                                selectedEnemyId = en.id
                                dialog = "enemy_menu"
                            }
                        },
                        onAdjust = { d -> vm.updateEnemyHp(en.id, d) }
                    )
                }
                turn.allies.forEachIndexed { idx, al ->
                    CombatantRow(
                        tokenTag = "A${idx + 1}",
                        name = "Ally: ${al.label} (${al.x},${al.y})",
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

    // ---- OSRS-Style Tile, Furniture & Token Menus ----
    when (dialog) {
        "ground_menu" -> {
            val pos = selectedTile
            if (pos == null) {
                dialog = ""
            } else {
                val tile = combat.grid.tileAt(pos.x, pos.y)
                val distSpaces = BattleMap.chebyshevDistance(combat.playerX, combat.playerY, pos.x, pos.y)
                val pathRes = playerDistanceField.reconstructPathTo(pos.x, pos.y)
                val aoeSpells = DndRules.aoeSpellsForGround(sheet, distSpaces)
                val options = mutableListOf<Pair<String, () -> Unit>>()

                if (combat.grid.isPassableForMover(pos.x, pos.y, combat.playerElevatedObjectId) && pathRes.reachable) {
                    if (pathRes.totalCost <= econ.movementLeft) {
                        options.add(
                            "Walk here (${pathRes.totalCost * scaleFt} ft / ${pathRes.totalCost} move)" to {
                                dialog = ""
                                vm.doTurnAction { s ->
                                    CombatTurns.movePlayer(vm.combatState, vm.turnState, s, pos.x, pos.y)
                                }
                            }
                        )
                    } else if (econ.canStartAction && pathRes.totalCost <= econ.movementLeft + (sheet.speed / scaleFt).coerceAtLeast(1)) {
                        options.add(
                            "Dash & Walk here (${pathRes.totalCost * scaleFt} ft — uses Action + Move)" to {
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

                val climbableHere = combat.grid.climbableObjectAt(pos.x, pos.y)
                if (climbableHere != null && distSpaces <= 1 && combat.playerElevatedObjectId != climbableHere.id) {
                    options.add(
                        "Climb onto ${climbableHere.name} (DC ${climbableHere.climbDc})" to {
                            dialog = ""
                            vm.doTurnAction { s ->
                                CombatTurns.climbFurniture(vm.combatState, vm.turnState, s, pos.x, pos.y)
                            }
                        }
                    )
                }

                if (econ.actionAvailable) {
                    for (sp in aoeSpells) {
                        val rule = DndRules.findSpellRule(sp.name)
                        val radiusFt = (rule?.aoeRadiusSpaces ?: 1) * scaleFt
                        val slotTag = if (sp.level == 0) "cantrip" else "L${sp.level} slot"
                        options.add(
                            "Cast ${sp.name} here ($slotTag · ${radiusFt}ft radius)" to {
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
                    subtitle = "Distance: $distSpaces ${if (distSpaces == 1) "space" else "spaces"} (${distSpaces * scaleFt} ft) · Move left: ${econ.movementLeft * scaleFt} ft",
                    options = options,
                    onDismiss = { dialog = "" }
                )
            }
        }

        "furniture_menu" -> {
            val pair = selectedFurniture
            if (pair == null) {
                dialog = ""
            } else {
                val (obj, tapPos) = pair
                val distSpaces = BattleMap.chebyshevDistance(combat.playerX, combat.playerY, tapPos.x, tapPos.y)
                val options = mutableListOf<Pair<String, () -> Unit>>()

                if (obj.climbable && combat.playerElevatedObjectId != obj.id) {
                    if (distSpaces <= 1) {
                        options.add(
                            "Climb onto ${obj.name} (DC ${obj.climbDc}, +1 extra move)" to {
                                dialog = ""
                                vm.doTurnAction { s ->
                                    CombatTurns.climbFurniture(vm.combatState, vm.turnState, s, tapPos.x, tapPos.y)
                                }
                            }
                        )
                    } else if (econ.movementLeft > 0) {
                        val adjSteps = BattleMap.moveTowardsSteps(
                            grid = combat.grid,
                            startX = combat.playerX,
                            startY = combat.playerY,
                            targetX = tapPos.x,
                            targetY = tapPos.y,
                            maxSpaces = econ.movementLeft,
                            blocked = blockedTiles,
                            stopAdjacent = true,
                            elevatedObjectId = combat.playerElevatedObjectId
                        )
                        if (adjSteps.isNotEmpty()) {
                            val adj = adjSteps.last()
                            options.add(
                                "Move beside ${obj.name} (${adj.x}, ${adj.y})" to {
                                    dialog = ""
                                    vm.doTurnAction { s ->
                                        CombatTurns.movePlayer(vm.combatState, vm.turnState, s, adj.x, adj.y)
                                    }
                                }
                            )
                        }
                    }
                }

                if (!obj.blocksMovement && !(combat.playerX == tapPos.x && combat.playerY == tapPos.y)) {
                    val pathRes = playerDistanceField.reconstructPathTo(tapPos.x, tapPos.y)
                    if (pathRes.reachable && pathRes.totalCost <= econ.movementLeft) {
                        options.add(
                            "Move onto square (${tapPos.x}, ${tapPos.y}) (${pathRes.totalCost * scaleFt} ft)" to {
                                dialog = ""
                                vm.doTurnAction { s ->
                                    CombatTurns.movePlayer(vm.combatState, vm.turnState, s, tapPos.x, tapPos.y)
                                }
                            }
                        )
                    }
                }

                if ((obj.interactable || obj.grantsCover) && distSpaces <= 1) {
                    val label = if (obj.grantsCover && obj.blocksMovement) {
                        "Take Cover / ${obj.interactionVerb} (${obj.name})"
                    } else {
                        "${obj.interactionVerb}: ${obj.name}"
                    }
                    options.add(
                        label to {
                            dialog = ""
                            vm.doTurnAction { s ->
                                CombatTurns.interactWithFurniture(vm.combatState, vm.turnState, s, obj.id)
                            }
                        }
                    )
                }

                PickDialog(
                    title = "${obj.name} [${obj.asciiTag}] (${obj.widthFeet}x${obj.depthFeet}ft)",
                    subtitle = "Square (${tapPos.x}, ${tapPos.y}) · ${distSpaces * scaleFt} ft away" +
                        if (obj.grantsCover) " · Low Cover (+2 AC)" else "",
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
                val elevBonus = BattleMap.elevationAttackBonus(
                    attackerElevated = combat.playerElevatedObjectId.isNotBlank(),
                    targetElevated = combat.grid.climbableObjectAt(foe.x, foe.y) != null
                )

                val rangeCategory = when {
                    distSpaces == 1 -> "Adjacent Melee Range ($scaleFt ft)"
                    distSpaces == 2 -> "Close / Reach / Ranged (${scaleFt * 2} ft)"
                    else -> "Ranged Distance (${distSpaces * scaleFt} ft / $distSpaces spaces)"
                }

                if (econ.actionAvailable) {
                    for (atk in validAttacks) {
                        val atkType = if (distSpaces == 1) "Melee" else "Ranged"
                        val bonusTag = signed(atk.bonus + elevBonus) + if (elevBonus > 0) " [high ground]" else ""
                        options.add(
                            "$atkType Attack: ${atk.name} ($bonusTag, ${atk.damage})" to {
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
                            "$spellType: ${sp.name} ($slotTag)" to {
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

                // Offer quick option to step adjacent if reachable
                if (distSpaces > 1 && econ.movementLeft > 0) {
                    val adjSteps = BattleMap.moveTowardsSteps(
                        grid = combat.grid,
                        startX = combat.playerX,
                        startY = combat.playerY,
                        targetX = foe.x,
                        targetY = foe.y,
                        maxSpaces = econ.movementLeft,
                        blocked = blockedTiles,
                        stopAdjacent = true,
                        elevatedObjectId = combat.playerElevatedObjectId
                    )
                    if (adjSteps.isNotEmpty()) {
                        val adjTile = adjSteps.last()
                        val path = playerDistanceField.reconstructPathTo(adjTile.x, adjTile.y)
                        if (path.reachable && path.totalCost <= econ.movementLeft) {
                            val reachesMelee = BattleMap.chebyshevDistance(adjTile.x, adjTile.y, foe.x, foe.y) == 1
                            val moveLabel = if (reachesMelee) {
                                "Move adjacent to ${foe.label} (${path.totalCost * scaleFt} ft)"
                            } else {
                                "Move closer to ${foe.label} -> (${adjTile.x}, ${adjTile.y}) (${path.totalCost * scaleFt} ft)"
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
            val smallObjsHere = combat.grid.objectsAt(combat.playerX, combat.playerY).filter { !it.blocksMovement && it.interactable }
            for (obj in smallObjsHere) {
                selfOptions.add(
                    "${obj.interactionVerb}: ${obj.name} [${obj.asciiTag}]" to {
                        dialog = ""
                        vm.doTurnAction { s -> CombatTurns.interactWithFurniture(vm.combatState, vm.turnState, s, obj.id) }
                    }
                )
            }
            if (canStart) {
                selfOptions.add("Dodge (Action)" to { dialog = ""; standard("Dodge") })
                selfOptions.add("Dash (+${sheet.speed} ft movement, Action)" to { dialog = ""; standard("Dash") })
                selfOptions.add("Disengage (No opportunity attacks, Action)" to { dialog = ""; standard("Disengage") })
                selfOptions.add("Hide (Stealth check, Action)" to { dialog = ""; standard("Hide") })
            }
            for (sp in sheet.spells) {
                val rule = DndRules.findSpellRule(sp.name)
                if (rule != null && (!rule.targetsEnemy || rule.isHealing)) {
                    val isBonus = rule.isBonusAction
                    val ok = if (isBonus) !econ.bonusUsed else econ.actionAvailable
                    if (ok) {
                        selfOptions.add(
                            "Cast ${sp.name} (${if (isBonus) "Bonus" else "Action"})" to {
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
                        "Use ${item.name} (x${item.qty}, Action)" to {
                            dialog = ""
                            vm.doTurnAction { s -> CombatTurns.useItem(vm.combatState, vm.turnState, s, item) }
                        }
                    )
                }
            }
            PickDialog(
                title = "${sheet.name} (@ at ${combat.playerX}, ${combat.playerY})",
                subtitle = "HP ${sheet.hp}/${sheet.hpMax} · AC ${sheet.ac + econ.acBonus} · Move ${econ.movementLeft * scaleFt}/${econ.movementMax * scaleFt} ft",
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
                subtitle = "Select an AoE spell to tap where it lands on the map, or cast directly:",
                options = sheet.spells.sortedBy { it.level }.map { sp ->
                    val rule = DndRules.findSpellRule(sp.name)
                    val tag = when {
                        rule?.isAoe == true -> "AoE — tap ground to aim"
                        rule?.isMeleeSpell == true -> "Melee ${scaleFt}ft"
                        rule?.isHealing == true -> "Heal"
                        else -> "${(rule?.rangeSpaces ?: 12) * scaleFt}ft"
                    }
                    "${sp.name} (${if (sp.level == 0) "cantrip" else "L${sp.level}"} · $tag)" to {
                        dialog = ""
                        if (rule?.isAoe == true) {
                            targetingAoeSpell = sp
                        } else {
                            val target = livingFoes.minByOrNull {
                                BattleMap.chebyshevDistance(combat.playerX, combat.playerY, it.x, it.y)
                            }
                            vm.doTurnAction { s ->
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
