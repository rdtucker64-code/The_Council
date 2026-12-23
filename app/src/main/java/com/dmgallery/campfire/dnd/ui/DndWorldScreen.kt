package com.dmgallery.campfire

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dmgallery.campfire.dnd.ui.HeroStatusPill
import com.dmgallery.campfire.dnd.ui.NpcConversationCard
import kotlinx.coroutines.delay

/**
 * Top-down Gameboy/RPG map-first screen for standard D&D campaigns.
 * The map fills the viewport; dialogue, combat HUD, shops, travel, and results render as overlays.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DndWorldScreen(
    vm: ChatViewModel,
    onOpenSheet: () -> Unit,
    onOpenTravel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val room = vm.activeRoomMap
    val skin = remember(vm.currentCampaignId, room?.mapId) { CampaignAliasResolver.getActiveSkin() }

    // Keep overlay synchronized when combat starts/ends externally
    LaunchedEffect(vm.combatState.active) {
        if (vm.combatState.active && vm.dndOverlay !is DndOverlay.Combat) {
            vm.dndOverlay = DndOverlay.Combat
        } else if (!vm.combatState.active && vm.dndOverlay is DndOverlay.Combat) {
            vm.highlightExitsForFlee = false
            vm.dndOverlay = DndOverlay.None
        }
    }

    // Auto-clear reputation toast after 3.2s
    LaunchedEffect(vm.reputationToast) {
        if (!vm.reputationToast.isNullOrBlank()) {
            delay(3200L)
            vm.reputationToast = null
        }
    }

    var selectedNpc by remember { mutableStateOf<MapNpcToken?>(null) }
    var confirmAttackNpc by remember { mutableStateOf<MapNpcToken?>(null) }
    var selectedFurniture by remember { mutableStateOf<Pair<FurnitureObject, GridPos>?>(null) }
    var selectedTroop by remember { mutableStateOf<TroopEntity?>(null) }
    var selectedWindowExit by remember { mutableStateOf<MapExit?>(null) }
    var showSelfMenu by remember { mutableStateOf(false) }
    var showFreeActionDialog by remember { mutableStateOf(false) }
    var freeActionDraft by remember { mutableStateOf("") }

    // Combat overlay sub-menus
    var combatDialog by remember { mutableStateOf("") }
    var combatEnemyId by remember { mutableStateOf<String?>(null) }
    var combatFurniture by remember { mutableStateOf<Pair<FurnitureObject, GridPos>?>(null) }
    var combatTile by remember { mutableStateOf<GridPos?>(null) }
    var targetingAoeSpell by remember { mutableStateOf<SpellEntry?>(null) }

    val activeSheet = vm.sheet
    val hpFraction = if (activeSheet != null && activeSheet.hpMax > 0) {
        activeSheet.hp.toFloat() / activeSheet.hpMax.toFloat()
    } else 1f

    Column(modifier = modifier.fillMaxSize().background(Color(0xFF0B0E13))) {
        // ---------------- TOP COMPACT HUD (OUTSIDE THE MAP AREA) ----------------
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (vm.activePlayerState != null) {
                HeroStatusPill(
                    state = vm.activePlayerState!!,
                    onModifyHp = { delta -> vm.modifyHeroHp(delta) },
                    onModifyGold = { delta -> vm.modifyHeroGold(delta) },
                    onClick = onOpenSheet
                )
            }

            if (room != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xCC11161E),
                    border = BorderStroke(1.dp, Color(0xFF2E3A48)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val floorTag = if (room.floorIndex > 0) " (Fl.${room.floorIndex + 1})" else ""
                        Text(
                            text = "${room.locationName}$floorTag",
                            color = Color(0xFFE0F2F1),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (vm.hudClockText.isNotBlank()) {
                            Text(
                                text = vm.hudClockText,
                                color = Color(0xFFFFE082),
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (vm.hudObjectiveText.isNotBlank() && vm.dndOverlay is DndOverlay.None) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xB8141B24),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Goal: ${vm.hudObjectiveText}",
                        color = Color(0xFFB0BEC5),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
            }

            // Local site pursuit indicator ONLY (RELENTLESS world pursuers NEVER get a HUD countdown!)
            if (vm.activeLocalPursuitSummary.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xDD6A1B1B),
                    border = BorderStroke(1.dp, Color(0xFFEF5350))
                ) {
                    Text(
                        text = vm.activeLocalPursuitSummary,
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            if (!vm.reputationToast.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xEE1B2635),
                    border = BorderStroke(1.dp, Color(0xFF80CBC4)),
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text(
                        text = vm.reputationToast.orEmpty(),
                        color = Color(0xFFE0F2F1),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }

            if (vm.dndOverlay is DndOverlay.Combat && vm.combatState.active && activeSheet != null) {
                CombatTopStrip(vm = vm, sheet = activeSheet)
            }
        }

        // ---------------- MAP AREA ----------------
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            // ---------------- LAYER 1: FULL-SCREEN TOP-DOWN MAP ----------------
        if (room != null) {
            val isCombat = vm.combatState.active
            val combat = vm.combatState
            val turn = vm.turnState
            val econ = turn.economy
            val aoeRule = targetingAoeSpell?.let { DndRules.findSpellRule(it.name) }
            val nonCombatantNpcs = remember(room.npcs, combat.enemies, isCombat) {
                if (!isCombat) room.npcs
                else room.npcs.filter { npc ->
                    combat.enemies.none { !it.isDown && it.label.equals(npc.name, ignoreCase = true) }
                }
            }

            AnimatedContent(
                targetState = room,
                contentKey = { it.mapId },
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(180)) },
                label = "RoomTransition"
            ) { renderedRoom ->
                val activeHere = renderedRoom.mapId == room.mapId
                val combatHere = isCombat && activeHere
                BattleMapView(
                    grid = if (combatHere) combat.grid else renderedRoom.grid,
                    playerX = if (combatHere) combat.playerX else renderedRoom.playerX,
                    playerY = if (combatHere) combat.playerY else renderedRoom.playerY,
                    playerElevatedObjectId = if (combatHere) combat.playerElevatedObjectId else renderedRoom.playerElevatedObjectId,
                    enemies = if (combatHere) combat.enemies else emptyList(),
                    allies = turn.allies,
                    npcs = if (activeHere) nonCombatantNpcs else renderedRoom.npcs,
                    exits = renderedRoom.exits,
                    troops = if (!combatHere && renderedRoom.roomType.startsWith("TOWN_", ignoreCase = true)) vm.activeTownTroops else emptyList(),
                    isCombatActive = combatHere,
                    movementBudgetSpaces = if (combatHere) econ.movementLeft else 0,
                    aoeTargetingSpellName = if (combatHere) targetingAoeSpell?.name else null,
                    aoeRangeSpaces = aoeRule?.rangeSpaces ?: 12,
                    moveAnimations = if (activeHere) vm.mapMoveAnimations else emptyList(),
                    animationNonce = if (activeHere) vm.mapAnimationNonce else 0L,
                    mapKey = renderedRoom.mapId,
                    isDashEnabled = vm.walkDashEnabled,
                    fullScreen = true,
                    skin = skin,
                    pursuerNpcIds = vm.activePursuerNpcIds,
                    highlightExitsForFlee = isCombat && vm.highlightExitsForFlee,
                    playerHpFraction = hpFraction,
                    interactionEnabled = !vm.busy && !vm.conversationBusy &&
                        (vm.dndOverlay is DndOverlay.None || vm.dndOverlay is DndOverlay.Combat),
                    onCancelAoeTargeting = { targetingAoeSpell = null },
                    onTapTarget = { target ->
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (isCombat) {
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
                            if (vm.highlightExitsForFlee && target is MapTapTarget.ExitTile) {
                                vm.highlightExitsForFlee = false
                                vm.stepThroughMapExitInCombat(target.exit)
                                return@BattleMapView
                            }
                            when (target) {
                                is MapTapTarget.Self -> combatDialog = "self"
                                is MapTapTarget.EnemyToken -> {
                                    combatEnemyId = target.enemy.id
                                    combatDialog = "enemy_menu"
                                }
                                is MapTapTarget.Furniture -> {
                                    combatFurniture = target.furniture to GridPos(target.gridX, target.gridY)
                                    combatDialog = "furniture_menu"
                                }
                                is MapTapTarget.Ground -> {
                                    combatTile = GridPos(target.gridX, target.gridY)
                                    combatDialog = "ground_menu"
                                }
                                is MapTapTarget.ExitTile -> {
                                    combatTile = GridPos(target.exit.x, target.exit.y)
                                    combatDialog = "exit_combat_menu:${target.exit.id}"
                                }
                                is MapTapTarget.NpcToken -> {
                                    combatTile = GridPos(target.npc.x, target.npc.y)
                                    combatDialog = "ground_menu"
                                }
                                is MapTapTarget.TroopToken -> {
                                    combatTile = GridPos(target.troop.x, target.troop.y)
                                    combatDialog = "ground_menu"
                                }
                            }
                        } else {
                            when (target) {
                                is MapTapTarget.Ground -> vm.walkPlayerOnRoomMap(target.gridX, target.gridY)
                                is MapTapTarget.ExitTile -> {
                                    if (target.exit.kind == MapExitKind.WINDOW && target.exit.sourceFloorIndex > 0) {
                                        selectedWindowExit = target.exit
                                    } else {
                                        vm.stepThroughMapExit(target.exit)
                                    }
                                }
                                is MapTapTarget.NpcToken -> selectedNpc = target.npc
                                is MapTapTarget.Furniture -> selectedFurniture = target.furniture to GridPos(target.gridX, target.gridY)
                                is MapTapTarget.TroopToken -> selectedTroop = target.troop
                                is MapTapTarget.Self -> showSelfMenu = true
                                is MapTapTarget.EnemyToken -> Unit
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color(0xFF80CBC4))
            }
        }

        // ---------------- LAYER 4: ACTIVE OVERLAYS ON TOP OF THE MAP ----------------
        when (val overlay = vm.dndOverlay) {
            is DndOverlay.Dialogue -> {
                DialogueOverlayBox(
                    vm = vm,
                    npcName = overlay.npcName,
                    onLeave = { vm.exitActiveConversation() },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(8.dp)
                )
            }

            is DndOverlay.Result -> {
                ResultPopupOverlay(
                    result = overlay,
                    onDismiss = { vm.dndOverlay = DndOverlay.None },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(10.dp)
                )
            }

            is DndOverlay.Shop -> {
                ShopOverlayCard(
                    shop = overlay.shop,
                    npcName = overlay.npcName,
                    sheet = activeSheet,
                    statusMessage = vm.walkMapMessage,
                    onBuy = { item -> vm.buyShopItem(overlay.shop, item) },
                    onSell = { item, price -> vm.sellInventoryItem(item, price) },
                    onDismiss = { vm.dndOverlay = DndOverlay.None },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(10.dp)
                )
            }

            is DndOverlay.Combat -> Unit

            is DndOverlay.Travel -> {
                TravelOverlay(
                    originId = vm.activeTravelOriginId,
                    initialDestId = overlay.targetLocationId,
                    nodes = vm.activeTravelNodes,
                    edges = vm.activeTravelEdges,
                    progress = vm.activeTravelProgress,
                    clockText = vm.hudClockText,
                    questTargetIds = vm.activeTravelQuestTargets,
                    busy = vm.busy,
                    onStartTravel = { plan -> vm.startTravelPlan(plan) },
                    onAdvanceLeg = { vm.advanceActiveTravelLeg() },
                    onResolveEncounter = { action -> vm.resolvePendingTravelEncounter(action) },
                    onTurnBack = { vm.turnBackTravel() },
                    onMakeCamp = { vm.makeCampDuringTravel() },
                    onDismiss = { vm.dndOverlay = DndOverlay.None },
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .padding(12.dp)
                )
            }

            DndOverlay.None -> Unit
        }
        }

        // ---------------- BOTTOM EXPLORATION CONTROLS (OUTSIDE THE MAP AREA) ----------------
        if (vm.dndOverlay is DndOverlay.None) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (vm.walkMapMessage.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xCC11161E),
                        border = BorderStroke(1.dp, Color(0xFF2E3A48))
                    ) {
                        Text(
                            text = vm.walkMapMessage,
                            color = Color(0xFFA5D6A7),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xE6141A23),
                    border = BorderStroke(1.dp, Color(0xFF39495A)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (vm.canUseOverlandTravel) {
                            Button(
                                onClick = onOpenTravel,
                                enabled = !vm.busy,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.weight(1f)
                            ) { Text("Travel", maxLines = 1, fontSize = 12.sp) }
                        }

                        FilledTonalButton(
                            onClick = { showFreeActionDialog = true },
                            enabled = !vm.busy,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1.2f)
                        ) { Text(if (vm.busy) "..." else "Action", maxLines = 1, fontSize = 12.sp) }

                        OutlinedButton(
                            onClick = { vm.walkDashEnabled = !vm.walkDashEnabled },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Text(
                                if (vm.walkDashEnabled) "Dash:ON" else "Dash",
                                color = if (vm.walkDashEnabled) Color(0xFFA5D6A7) else Color(0xFFCFD8DC),
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                        }

                        OutlinedButton(
                            onClick = onOpenSheet,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) { Text("Sheet", fontSize = 12.sp, maxLines = 1) }
                    }
                }
            }
        }

        // ---------------- COMBAT BOTTOM DOCK (OUTSIDE THE MAP AREA) ----------------
        if (vm.dndOverlay is DndOverlay.Combat && vm.combatState.active && activeSheet != null) {
            CombatBottomDock(
                vm = vm,
                sheet = activeSheet,
                onOpenSubDialog = { combatDialog = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp)
            )
        }
    }

    // ---------------- TAP CONTEXT MENUS (EXPLORATION) ----------------
    selectedNpc?.let { npc ->
        val distFt = if (room != null) BattleMap.distanceFeet(room.playerX, room.playerY, npc.x, npc.y, room.grid.feetPerSquare) else 0
        val opts = buildList {
            add("Talk to ${npc.name}" to {
                selectedNpc = null
                vm.walkToAndTalkToNpcOnRoomMap(npc)
            })
            if (vm.isMerchantNpc(npc)) {
                add("Trade with ${npc.name}" to {
                    selectedNpc = null
                    vm.openShopOverlayForNpc(npc)
                })
            }
            add("Look at ${npc.name}" to {
                selectedNpc = null
                vm.lookAtNpcOnRoomMap(npc)
            })
            add("Attack ${npc.name}" to {
                selectedNpc = null
                confirmAttackNpc = npc
            })
        }
        PickDialog(
            title = "${npc.name} [${npc.renderedAscii}]",
            subtitle = "${distFt}ft away" + if (npc.roleHint.isNotBlank()) " · ${npc.roleHint}" else "",
            options = opts,
            onDismiss = { selectedNpc = null }
        )
    }

    confirmAttackNpc?.let { npc ->
        AlertDialog(
            onDismissRequest = { confirmAttackNpc = null },
            title = { Text("Attack ${npc.name}?", fontWeight = FontWeight.Bold) },
            text = { Text("This will start combat right here and turn ${npc.name} hostile.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmAttackNpc = null
                        vm.attackNpcOnRoomMap(npc)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Attack") }
            },
            dismissButton = {
                TextButton(onClick = { confirmAttackNpc = null }) { Text("Cancel") }
            }
        )
    }

    selectedFurniture?.let { (obj, tapPos) ->
        val distFt = if (room != null) BattleMap.distanceFeet(room.playerX, room.playerY, tapPos.x, tapPos.y, room.grid.feetPerSquare) else 0
        val opts = buildList {
            add("Look at ${obj.name}" to {
                selectedFurniture = null
                vm.lookAtFurnitureOnRoomMap(obj)
            })
            if (obj.interactable) {
                val verb = if (obj.locked && !obj.opened) "Pick Lock / Open" else obj.interactionVerb
                add("$verb ${obj.name}" to {
                    selectedFurniture = null
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    vm.resolveFurnitureInteraction(obj)
                })
            }
            if (obj.climbable && room?.playerElevatedObjectId != obj.id) {
                add("Climb onto ${obj.name} (DC ${obj.climbDc})" to {
                    selectedFurniture = null
                    vm.climbFurnitureOnRoomMap(obj, tapPos.x, tapPos.y)
                })
            }
            if (!obj.blocksMovement && room != null && !(room.playerX == tapPos.x && room.playerY == tapPos.y)) {
                add("Walk onto square (${tapPos.x}, ${tapPos.y})" to {
                    selectedFurniture = null
                    vm.walkPlayerOnRoomMap(tapPos.x, tapPos.y)
                })
            }
        }
        PickDialog(
            title = "${obj.name} [${obj.asciiTag}]",
            subtitle = "${obj.widthFeet}x${obj.depthFeet}ft · ${distFt}ft away" + if (obj.opened) " · Searched" else "",
            options = opts,
            onDismiss = { selectedFurniture = null }
        )
    }

    selectedTroop?.let { troop ->
        val opts = buildList {
            if (troop.isAllied) {
                add((if (troop.playerAttached) "Detach from ${troop.name}" else "Join ${troop.name}") to {
                    selectedTroop = null
                    vm.toggleAttachToTroopOnTownMap(troop)
                })
                add("March to ${troop.name}" to {
                    selectedTroop = null
                    vm.walkPlayerOnRoomMap(troop.x, troop.y)
                })
            } else {
                add("Engage ${troop.name}" to {
                    selectedTroop = null
                    vm.engageEnemyTroopOnTownMap(troop)
                })
            }
        }
        PickDialog(
            title = "${troop.name} ${troop.asciiBadge()}",
            subtitle = "${troop.poolCount} units · ${troop.mix().formatSummary()}",
            options = opts,
            onDismiss = { selectedTroop = null }
        )
    }

    selectedWindowExit?.let { exit ->
        PickDialog(
            title = "${exit.label} [${exit.kind.asciiGlyph}]",
            subtitle = "Floor ${exit.sourceFloorIndex + 1} window — climbing out risks ${exit.sourceFloorIndex}d6 fall damage.",
            options = listOf(
                "Climb Out Window" to {
                    selectedWindowExit = null
                    vm.stepThroughMapExit(exit)
                }
            ),
            onDismiss = { selectedWindowExit = null }
        )
    }

    if (showSelfMenu && room != null) {
        val selfOpts = mutableListOf<Pair<String, () -> Unit>>()
        room.exits.firstOrNull { it.x == room.playerX && it.y == room.playerY }?.let { exitHere ->
            selfOpts.add("${exitHere.kind.defaultVerb}: ${exitHere.label}" to {
                showSelfMenu = false
                vm.stepThroughMapExit(exitHere)
            })
        }
        room.grid.objectsAt(room.playerX, room.playerY).filter { !it.blocksMovement && it.interactable }.forEach { obj ->
            selfOpts.add("${obj.interactionVerb}: ${obj.name}" to {
                showSelfMenu = false
                vm.resolveFurnitureInteraction(obj)
            })
        }
        room.grid.objectById(room.playerElevatedObjectId)?.let { elevObj ->
            val adj = listOf(
                GridPos(room.playerX, room.playerY + 1),
                GridPos(room.playerX, room.playerY - 1),
                GridPos(room.playerX + 1, room.playerY),
                GridPos(room.playerX - 1, room.playerY)
            ).firstOrNull { room.grid.isPassable(it.x, it.y) }
            if (adj != null) {
                selfOpts.add("Climb down from ${elevObj.name}" to {
                    showSelfMenu = false
                    vm.walkPlayerOnRoomMap(adj.x, adj.y)
                })
            }
        }
        if (selfOpts.isEmpty()) {
            selfOpts.add("Look around here" to {
                showSelfMenu = false
                vm.performFreeActionOnMap("I look around carefully.")
            })
        }
        PickDialog(
            title = "${activeSheet?.name ?: "Hero"} @ (${room.playerX}, ${room.playerY})",
            options = selfOpts,
            onDismiss = { showSelfMenu = false }
        )
    }

    if (showFreeActionDialog) {
        AlertDialog(
            onDismissRequest = { showFreeActionDialog = false },
            title = { Text("Do Something Else", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = freeActionDraft,
                    onValueChange = { freeActionDraft = it },
                    placeholder = { Text("Describe what you try to do...") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val action = freeActionDraft.trim()
                        freeActionDraft = ""
                        showFreeActionDialog = false
                        if (action.isNotBlank()) vm.performFreeActionOnMap(action)
                    }
                ) { Text("Act") }
            },
            dismissButton = {
                TextButton(onClick = { showFreeActionDialog = false }) { Text("Cancel") }
            }
        )
    }

    // ---------------- COMBAT SUB-DIALOGS ----------------
    if (vm.combatState.active && activeSheet != null && combatDialog.isNotBlank()) {
        val combat = vm.combatState
        val turn = vm.turnState
        val econ = turn.economy
        val scaleFt = combat.grid.feetPerSquare.coerceAtLeast(5)
        val blockedTiles = remember(combat) {
            combat.enemies.filter { !it.isDown }.map { GridPos(it.x, it.y) }.toSet() +
                turn.allies.filter { !it.isDown }.map { GridPos(it.x, it.y) }.toSet()
        }
        val distField = remember(combat) {
            BattleMap.computeDistanceField(combat.grid, combat.playerX, combat.playerY, blockedTiles, combat.playerElevatedObjectId)
        }
        val canStart = !vm.busy && activeSheet.hp > 0 && econ.canStartAction

        when {
            combatDialog == "enemy_menu" -> {
                val foe = combat.enemies.firstOrNull { it.id == combatEnemyId && !it.isDown }
                if (foe == null) {
                    combatDialog = ""
                } else {
                    val dist = BattleMap.chebyshevDistance(combat.playerX, combat.playerY, foe.x, foe.y)
                    val attacks = DndRules.resolvePlayerAttacksForDistance(activeSheet, dist)
                    val spells = DndRules.spellsForEnemyAtDistance(activeSheet, dist)
                    val opts = mutableListOf<Pair<String, () -> Unit>>()
                    if (econ.actionAvailable) {
                        for (atk in attacks) {
                            opts.add("${if (dist == 1) "Melee" else "Ranged"}: ${atk.name} (${atk.damage})" to {
                                combatDialog = ""
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                vm.doTurnAction { s -> CombatTurns.playerAttack(vm.combatState, vm.turnState, s, atk, foe.id) }
                            })
                        }
                    }
                    for (sp in spells) {
                        val rule = DndRules.findSpellRule(sp.name)
                        val ok = if (rule?.isBonusAction == true) !econ.bonusUsed else econ.actionAvailable
                        if (ok) {
                            opts.add("Cast ${sp.name}" to {
                                combatDialog = ""
                                vm.doTurnAction { s ->
                                    if (rule?.isAoe == true) CombatTurns.castAoeSpellOnGround(vm.combatState, vm.turnState, s, sp, foe.x, foe.y)
                                    else CombatTurns.castSpell(vm.combatState, vm.turnState, s, sp, foe.id)
                                }
                            })
                        }
                    }
                    if (dist > 1 && econ.movementLeft > 0) {
                        val steps = BattleMap.moveTowardsSteps(
                            combat.grid, combat.playerX, combat.playerY, foe.x, foe.y,
                            econ.movementLeft, blockedTiles, stopAdjacent = true, elevatedObjectId = combat.playerElevatedObjectId
                        )
                        if (steps.isNotEmpty()) {
                            val dest = steps.last()
                            opts.add("Move closer (${dest.x}, ${dest.y})" to {
                                combatDialog = ""
                                vm.doTurnAction { s -> CombatTurns.movePlayer(vm.combatState, vm.turnState, s, dest.x, dest.y) }
                            })
                        }
                    }
                    PickDialog(
                        title = "${foe.label} (HP ${foe.hp}/${foe.hpMax} · AC ${foe.ac})",
                        subtitle = "${dist * scaleFt} ft away",
                        options = opts,
                        onDismiss = { combatDialog = "" }
                    )
                }
            }

            combatDialog == "ground_menu" -> {
                val pos = combatTile
                if (pos == null) combatDialog = "" else {
                    val pathRes = distField.reconstructPathTo(pos.x, pos.y)
                    val opts = mutableListOf<Pair<String, () -> Unit>>()
                    if (combat.grid.isPassableForMover(pos.x, pos.y, combat.playerElevatedObjectId) && pathRes.reachable) {
                        if (pathRes.totalCost <= econ.movementLeft) {
                            opts.add("Move here (${pathRes.totalCost * scaleFt} ft)" to {
                                combatDialog = ""
                                vm.doTurnAction { s -> CombatTurns.movePlayer(vm.combatState, vm.turnState, s, pos.x, pos.y) }
                            })
                        } else if (econ.canStartAction && pathRes.totalCost <= econ.movementLeft + (activeSheet.speed / scaleFt).coerceAtLeast(1)) {
                            opts.add("Dash & Move (${pathRes.totalCost * scaleFt} ft)" to {
                                combatDialog = ""
                                vm.doTurnAction { s ->
                                    val dashed = CombatTurns.takeAction(vm.combatState, vm.turnState, s, "Dash")
                                    if (dashed.ok) CombatTurns.movePlayer(dashed.combat, dashed.turn, dashed.sheet, pos.x, pos.y) else dashed
                                }
                            })
                        }
                    }
                    PickDialog(title = "Square (${pos.x}, ${pos.y})", options = opts, onDismiss = { combatDialog = "" })
                }
            }

            combatDialog.startsWith("exit_combat_menu:") -> {
                val exitId = combatDialog.removePrefix("exit_combat_menu:")
                val exit = room?.exits?.firstOrNull { it.id == exitId }
                if (exit == null) combatDialog = "" else {
                    PickDialog(
                        title = "${exit.label} [${exit.kind.asciiGlyph}]",
                        subtitle = "Disengage first to avoid Opportunity Attacks while running.",
                        options = listOf(
                            "Run through exit (Disengage if ready)" to {
                                combatDialog = ""
                                vm.stepThroughMapExitInCombat(exit)
                            },
                            "Move toward exit" to {
                                combatDialog = ""
                                val path = distField.reconstructPathTo(exit.x, exit.y)
                                val steps = path.path.take(econ.movementLeft)
                                if (steps.isNotEmpty()) {
                                    val dest = steps.last()
                                    vm.doTurnAction { s -> CombatTurns.movePlayer(vm.combatState, vm.turnState, s, dest.x, dest.y) }
                                }
                            }
                        ),
                        onDismiss = { combatDialog = "" }
                    )
                }
            }

            combatDialog == "furniture_menu" -> {
                val pair = combatFurniture
                if (pair == null) combatDialog = "" else {
                    val (obj, tapPos) = pair
                    val dist = BattleMap.chebyshevDistance(combat.playerX, combat.playerY, tapPos.x, tapPos.y)
                    val opts = mutableListOf<Pair<String, () -> Unit>>()
                    if (obj.climbable && combat.playerElevatedObjectId != obj.id && dist <= 1) {
                        opts.add("Climb onto ${obj.name} (DC ${obj.climbDc})" to {
                            combatDialog = ""
                            vm.doTurnAction { s -> CombatTurns.climbFurniture(vm.combatState, vm.turnState, s, tapPos.x, tapPos.y) }
                        })
                    }
                    if ((obj.interactable || obj.grantsCover) && dist <= 1) {
                        opts.add("${obj.interactionVerb}: ${obj.name}" to {
                            combatDialog = ""
                            vm.doTurnAction { s -> CombatTurns.interactWithFurniture(vm.combatState, vm.turnState, s, obj.id) }
                        })
                    }
                    PickDialog(title = obj.name, options = opts, onDismiss = { combatDialog = "" })
                }
            }

            combatDialog == "item" -> PickDialog(
                title = "Use Item",
                options = activeSheet.inventory.filter { DndRules.findConsumableRule(it.name) != null }.map { item ->
                    "${item.name} x${item.qty}" to {
                        combatDialog = ""
                        vm.doTurnAction { s -> CombatTurns.useItem(vm.combatState, vm.turnState, s, item) }
                    }
                },
                onDismiss = { combatDialog = "" }
            )

            combatDialog == "spell" -> {
                val living = combat.enemies.filter { !it.isDown }
                PickDialog(
                    title = "Cast Spell",
                    options = activeSheet.spells.sortedBy { it.level }.map { sp ->
                        val rule = DndRules.findSpellRule(sp.name)
                        "${sp.name} (${if (sp.level == 0) "cantrip" else "L${sp.level}"})" to {
                            combatDialog = ""
                            if (rule?.isAoe == true) targetingAoeSpell = sp
                            else {
                                val target = living.minByOrNull { BattleMap.chebyshevDistance(combat.playerX, combat.playerY, it.x, it.y) }
                                vm.doTurnAction { s -> CombatTurns.castSpell(vm.combatState, vm.turnState, s, sp, target?.id) }
                            }
                        }
                    },
                    onDismiss = { combatDialog = "" }
                )
            }

            combatDialog == "self" -> PickDialog(
                title = "Actions",
                options = buildList {
                    if (canStart) {
                        add("Dodge" to { combatDialog = ""; vm.doTurnAction { s -> CombatTurns.takeAction(vm.combatState, vm.turnState, s, "Dodge") } })
                        add("Dash" to { combatDialog = ""; vm.doTurnAction { s -> CombatTurns.takeAction(vm.combatState, vm.turnState, s, "Dash") } })
                        add("Disengage" to { combatDialog = ""; vm.doTurnAction { s -> CombatTurns.takeAction(vm.combatState, vm.turnState, s, "Disengage") } })
                        add("Hide" to { combatDialog = ""; vm.doTurnAction { s -> CombatTurns.takeAction(vm.combatState, vm.turnState, s, "Hide") } })
                    }
                },
                onDismiss = { combatDialog = "" }
            )
        }
    }
}

@Composable
private fun CombatTopStrip(vm: ChatViewModel, sheet: CharacterSheet) {
    val combat = vm.combatState
    val econ = vm.turnState.economy
    val order = remember(combat, vm.turnState, sheet) {
        CombatTurns.orderOf(combat, vm.turnState, sheet.mod(1))
    }
    fun nameOf(id: String): String = when (id) {
        "player" -> "You"
        else -> combat.enemies.firstOrNull { it.id == id }?.label
            ?: vm.turnState.allies.firstOrNull { it.id == id }?.label
            ?: id
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color(0xD9321417),
        border = BorderStroke(1.dp, Color(0xFFEF5350)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "R${combat.round}",
                    color = Color(0xFFFFCDD2),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelSmall
                )
                for (id in order) {
                    val isMe = id == "player"
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isMe) Color(0xFFD32F2F) else Color(0xFF4A2024)
                    ) {
                        Text(
                            nameOf(id),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isMe) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val scaleFt = combat.grid.feetPerSquare.coerceAtLeast(5)
                    EconomyPip("Move", econ.movementLeft > 0, " ${econ.movementLeft * scaleFt}ft")
                    EconomyPip("Act", econ.actionAvailable)
                    EconomyPip("Bns", !econ.bonusUsed)
                    if (econ.disengaged) EconomyPip("Diseng", true)
                }

                // Live player & enemy attack/roll readout filling the space next to Move / Action / Bonus
                val pRoll = vm.lastPlayerCombatRoll
                val eRoll = vm.lastEnemyCombatRoll
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xAA170B0D),
                    border = BorderStroke(1.dp, Color(0x66FFAB91)),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Text(
                            text = if (pRoll != null) {
                                val rollPart = if (pRoll.rollText.isNotBlank()) " · ${pRoll.rollText}" else ""
                                "⚔ ${pRoll.attackName}$rollPart (${pRoll.outcomeText})"
                            } else {
                                "⚔ Your roll: —"
                            },
                            color = when {
                                pRoll == null -> Color(0xFF90A4AE)
                                pRoll.isHit -> Color(0xFFFFE082)
                                else -> Color(0xFFCFD8DC)
                            },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (eRoll != null) {
                                val rollPart = if (eRoll.rollText.isNotBlank()) " · ${eRoll.rollText}" else ""
                                "🛡 ${eRoll.actor}: ${eRoll.attackName}$rollPart (${eRoll.outcomeText})"
                            } else {
                                "🛡 Foe roll: —"
                            },
                            color = when {
                                eRoll == null -> Color(0xFF78909C)
                                eRoll.isHit -> Color(0xFFFFAB91)
                                else -> Color(0xFFB0BEC5)
                            },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CombatBottomDock(
    vm: ChatViewModel,
    sheet: CharacterSheet,
    onOpenSubDialog: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val econ = vm.turnState.economy
    val downed = sheet.hp <= 0
    val enabled = !vm.busy
    val canStart = enabled && !downed && econ.canStartAction

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = Color(0xE8181316),
        border = BorderStroke(1.dp, Color(0xFF8E3B3B))
    ) {
        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (vm.turnMessage.isNotBlank()) {
                Text(
                    vm.turnMessage,
                    color = Color(0xFFFFAB91),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (!downed) {
                    TurnBtn("Disengage", canStart) {
                        vm.doTurnAction { s -> CombatTurns.takeAction(vm.combatState, vm.turnState, s, "Disengage") }
                    }
                    TurnBtn("Dash", canStart) {
                        vm.doTurnAction { s -> CombatTurns.takeAction(vm.combatState, vm.turnState, s, "Dash") }
                    }
                    TurnBtn("Item", canStart) { onOpenSubDialog("item") }
                    if (sheet.spells.isNotEmpty()) {
                        TurnBtn("Spell", enabled) { onOpenSubDialog("spell") }
                    }
                    TurnBtn(if (vm.highlightExitsForFlee) "Tap Exit" else "Flee", enabled) {
                        if (vm.activeRoomMap?.exits?.isNotEmpty() == true) {
                            vm.highlightExitsForFlee = !vm.highlightExitsForFlee
                            vm.turnMessage = if (vm.highlightExitsForFlee) {
                                "Disengage and tap a glowing exit tile to flee!"
                            } else ""
                        } else {
                            vm.performFlee()
                        }
                    }
                } else if (vm.canYieldCurrentFight) {
                    TurnBtn("Yield", enabled) { vm.performYieldAtZeroHp() }
                }
                Button(
                    onClick = { if (downed) vm.performDeathSave() else vm.endPlayerTurn() },
                    enabled = enabled,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(if (downed) "Death Save" else "End Turn", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun DialogueOverlayBox(
    vm: ChatViewModel,
    npcName: String,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier
) {
    val quickReplies = remember(npcName) {
        listOf(
            "What's going on around here?",
            "Seen anything unusual lately?",
            "Goodbye."
        )
    }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!vm.conversationBusy) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                quickReplies.forEach { reply ->
                    AssistChip(
                        onClick = {
                            if (reply == "Goodbye.") onLeave() else vm.sendConversationMessage(reply)
                        },
                        label = { Text(reply, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
        }
        NpcConversationCard(
            npcName = npcName,
            lines = vm.conversationBubbles,
            busy = vm.conversationBusy,
            expanded = true,
            onToggleExpand = {},
            onSend = { msg -> vm.sendConversationMessage(msg) },
            onLeave = onLeave,
            onSpeak = { text, speaker -> vm.speakMessage(text, speakerName = speaker) },
            isSpeakingText = { text ->
                val clean = vm.voiceEngine.cleanTextForSpeech(text)
                vm.voiceEngine.isSpeaking && vm.voiceEngine.currentlySpeakingText == clean
            },
            onStopSpeaking = { vm.stopSpeaking() }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResultPopupOverlay(
    result: DndOverlay.Result,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    var visibleChars by remember(result.text) { mutableIntStateOf(0) }
    LaunchedEffect(result.text) {
        visibleChars = 0
        while (visibleChars < result.text.length) {
            delay(10L)
            visibleChars = (visibleChars + 2).coerceAtMost(result.text.length)
        }
    }
    val shownText = if (visibleChars >= result.text.length) result.text else result.text.take(visibleChars)

    Surface(
        modifier = modifier.clickable {
            if (visibleChars < result.text.length) visibleChars = result.text.length
        },
        shape = RoundedCornerShape(14.dp),
        color = Color(0xF2121821),
        border = BorderStroke(2.dp, Color(0xFF80CBC4))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    result.title,
                    color = Color(0xFF80CBC4),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color(0xFFCFD8DC))
                }
            }
            Text(
                text = shownText,
                color = Color(0xFFECEFF1),
                style = MaterialTheme.typography.bodyMedium
            )
            if (result.clueTitle != null || result.loot.isNotEmpty() || result.rollSummary != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    result.rollSummary?.let {
                        SuggestionChip(onClick = {}, label = { Text(it, style = MaterialTheme.typography.labelSmall) })
                    }
                    result.clueTitle?.let {
                        SuggestionChip(onClick = {}, label = { Text("Clue: $it", style = MaterialTheme.typography.labelSmall) })
                    }
                    result.loot.forEach { item ->
                        SuggestionChip(onClick = {}, label = { Text("+ $item", style = MaterialTheme.typography.labelSmall) })
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(onClick = onDismiss) { Text("Continue") }
            }
        }
    }
}

@Composable
private fun ShopOverlayCard(
    shop: ShopEntity,
    npcName: String,
    sheet: CharacterSheet?,
    statusMessage: String,
    onBuy: (ShopItem) -> Unit,
    onSell: (ItemEntry, Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    var tab by remember { mutableIntStateOf(0) }
    val stock = remember(shop.id, shop.inventoryJson) { ShopItem.fromJson(shop.inventoryJson) }
    val inv = sheet?.inventory.orEmpty()

    Surface(
        modifier = modifier.heightIn(max = 420.dp),
        shape = RoundedCornerShape(14.dp),
        color = Color(0xF5141A22),
        border = BorderStroke(2.dp, Color(0xFFFFD54F))
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(shop.name, color = Color(0xFFFFE082), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    Text("$npcName · Gold: ${sheet?.gold ?: 0}", color = Color(0xFFCFD8DC), style = MaterialTheme.typography.labelSmall)
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color(0xFFCFD8DC))
                }
            }
            if (statusMessage.isNotBlank()) {
                Text(statusMessage, color = Color(0xFFA5D6A7), style = MaterialTheme.typography.labelSmall)
            }
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Buy") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Sell") })
            }
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (tab == 0) {
                    items(stock) { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.name, color = Color.White, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                if (item.description.isNotBlank()) {
                                    Text(item.description, color = Color(0xFF90A4AE), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            OutlinedButton(
                                onClick = { onBuy(item) },
                                enabled = (sheet?.gold ?: 0) >= item.costGp,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                            ) {
                                Text("${item.costGp}g", fontSize = 11.sp)
                            }
                        }
                    }
                } else {
                    items(inv.filter { it.qty > 0 }) { item ->
                        val sellVal = 2
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${item.name} x${item.qty}",
                                color = Color.White,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(
                                onClick = { onSell(item, sellVal) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                            ) {
                                Text("Sell ${sellVal}g", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
