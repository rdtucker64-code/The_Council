package com.dmgallery.campfire

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Pure deterministic sync of present living NPCs onto passable non-occupied squares of [grid],
 * preserving previously saved coordinates for NPCs still present in the room.
 */
fun syncNpcsOntoRoomGrid(
    grid: BattleGrid,
    playerX: Int,
    playerY: Int,
    presentEntities: List<NpcEntity>,
    existingTokens: List<MapNpcToken>
): List<MapNpcToken> {
    if (presentEntities.isEmpty()) return emptyList()
    val existingById = existingTokens.associateBy { it.npcId }
    val occupied = HashSet<GridPos>().apply {
        add(GridPos(playerX, playerY))
    }
    val out = ArrayList<MapNpcToken>(presentEntities.size)
    presentEntities.forEachIndexed { idx, npc ->
        val prev = existingById[npc.id]
        val pos = if (prev != null &&
            grid.isPassable(prev.x, prev.y) &&
            GridPos(prev.x, prev.y) !in occupied
        ) {
            GridPos(prev.x, prev.y)
        } else {
            BattleMap.pickSpawnPosition(grid, idx, occupied)
        }
        occupied.add(pos)
        val asciiLabel = prev?.asciiLabel?.takeIf { it.isNotBlank() } ?: "N${idx + 1}"
        out.add(
            MapNpcToken(
                npcId = npc.id,
                name = NpcConversationEngine.publicDisplayName(npc),
                asciiLabel = asciiLabel,
                x = pos.x,
                y = pos.y,
                attitude = npc.attitude,
                roleHint = npc.role,
                isSleeping = prev?.isSleeping == true
            )
        )
    }
    return out
}

/**
 * Adds visible doors on the room map for LocationEdgeEntity neighbors of the current location,
 * including locked neighbors (labeled "... (Locked)"). Only runs while a non-completed episode is active.
 */
suspend fun syncEpisodeLocationExits(
    campaignId: String,
    map: ActiveRoomMapState,
    storyRepository: StoryRepository
): ActiveRoomMapState {
    if (map.locationId.isBlank()) return map
    val state = storyRepository.getState(campaignId) ?: return map
    val flagsObj = runCatching { JSONObject(state.flags.orEmpty()) }.getOrDefault(JSONObject())
    val runtime = NestedFlagsCodec.getActiveEpisode(flagsObj) ?: return map
    if (runtime.completed) return map
    val locations = storyRepository.getLocations(campaignId)
    val edges = storyRepository.getEdges(campaignId)
    return attachLocationNeighborExits(map, map.locationId, locations, edges)
}

fun attachLocationNeighborExits(
    map: ActiveRoomMapState,
    currentLocationId: String,
    locations: List<LocationEntity>,
    edges: List<LocationEdgeEntity>
): ActiveRoomMapState {
    val locById = locations.associateBy { it.id }
    val neighborEdges = edges
        .filter { !it.hidden && (it.fromId == currentLocationId || it.toId == currentLocationId) }
        .groupBy { if (it.fromId == currentLocationId) it.toId else it.fromId }
    if (neighborEdges.isEmpty()) return map

    val exits = map.exits.toMutableList()
    val lockedByDest = LinkedHashMap<String, Boolean>()
    for ((destId, outgoing) in neighborEdges) {
        val loc = locById[destId] ?: continue
        val edgeToDest = outgoing.firstOrNull { it.fromId == currentLocationId && it.toId == destId }
            ?: outgoing.first()
        val locked = edgeToDest.locked
        lockedByDest[destId] = locked
        val label = if (locked) "${loc.name} (Locked)" else loc.name
        val idx = exits.indexOfFirst { it.destLocationId == destId && it.destMapId.isBlank() }
        if (idx >= 0 && exits[idx].label != label) {
            exits[idx] = exits[idx].copy(label = label)
        }
    }

    val missing = lockedByDest.keys.filter { destId ->
        locById[destId] != null && exits.none { it.destLocationId == destId && it.destMapId.isBlank() }
    }
    if (missing.isEmpty()) {
        return if (exits != map.exits) map.copy(exits = exits) else map
    }

    val rows = map.grid.rows.map { it.toCharArray() }.toTypedArray()
    val h = map.grid.height
    val w = map.grid.width
    if (h < 5 || w < 5) return map

    val occupied = exits.map { GridPos(it.x, it.y) }.toMutableSet()
    val midX = w / 2
    val midY = h / 2
    val yOffsets = (0 until maxOf(midX, midY, w, h)).flatMap { d -> if (d == 0) listOf(0) else listOf(d, -d) }
    val xOffsets = yOffsets
    val west = yOffsets.map { midY + it }.filter { it in 1 until h - 1 }.map { GridPos(0, it) to GridPos(1, it) }
    val east = yOffsets.map { midY + it }.filter { it in 1 until h - 1 }.map { GridPos(w - 1, it) to GridPos(w - 2, it) }
    val north = xOffsets.map { midX + it }.filter { it in 1 until w - 1 }.map { GridPos(it, 0) to GridPos(it, 1) }
    val south = xOffsets.map { midX + it }.filter { it in 1 until w - 1 }.map { GridPos(it, h - 1) to GridPos(it, h - 2) }
    val sides = listOf(west, east, north, south)
    val candidates = ArrayList<Pair<GridPos, GridPos>>()
    val maxSide = sides.maxOfOrNull { it.size } ?: 0
    for (i in 0 until maxSide) {
        for (side in sides) {
            if (i < side.size) candidates.add(side[i])
        }
    }

    var currentGrid = map.grid
    for (destId in missing) {
        val loc = locById[destId] ?: continue
        val locked = lockedByDest[destId] == true
        val label = if (locked) "${loc.name} (Locked)" else loc.name
        var placed = false
        for ((pos, inside) in candidates) {
            if (pos in occupied) continue
            if (currentGrid.objectsAt(pos.x, pos.y).isNotEmpty()) continue
            if (!currentGrid.isPassable(inside.x, inside.y)) continue
            val oldPos = rows[pos.y][pos.x]
            val oldInside = rows[inside.y][inside.x]
            rows[pos.y][pos.x] = TileType.FLOOR.glyph
            rows[inside.y][inside.x] = TileType.FLOOR.glyph
            val tryGrid = currentGrid.copy(rows = rows.map { String(it) })
            val field = BattleMap.computeDistanceField(tryGrid, map.playerX, map.playerY)
            if (tryGrid.isPassable(pos.x, pos.y) && field.isReachable(pos.x, pos.y)) {
                currentGrid = tryGrid
                occupied.add(pos)
                exits.add(
                    MapExit(
                        id = "exit_${currentLocationId}_loc_$destId",
                        kind = MapExitKind.DOOR,
                        x = pos.x,
                        y = pos.y,
                        label = label,
                        destLocationId = destId,
                        sourceFloorIndex = map.floorIndex
                    )
                )
                placed = true
                break
            } else {
                rows[pos.y][pos.x] = oldPos
                rows[inside.y][inside.x] = oldInside
            }
        }
        if (!placed) continue
    }

    return if (currentGrid != map.grid || exits != map.exits) {
        map.copy(grid = currentGrid, exits = exits)
    } else map
}

/**
 * Builds default ASCII exits (`+` Door) on perimeter openings of a room grid, linking to connected unlocked
 * LocationEdgeEntity neighbors when available.
 */
fun buildDefaultRoomExits(
    grid: BattleGrid,
    currentLocationId: String,
    locationsById: Map<String, LocationEntity>,
    edges: List<LocationEdgeEntity>,
    floorIndex: Int = 0
): List<MapExit> {
    val connectedLocs = edges
        .filter { !it.hidden && !it.locked && (it.fromId == currentLocationId || it.toId == currentLocationId) }
        .mapNotNull { e ->
            val otherId = if (e.fromId == currentLocationId) e.toId else e.fromId
            locationsById[otherId]
        }
        .distinctBy { it.id }

    val candidateOpenings = ArrayList<GridPos>()
    val midX = (grid.width / 2).coerceIn(1, (grid.width - 2).coerceAtLeast(1))
    val midY = (grid.height / 2).coerceIn(1, (grid.height - 2).coerceAtLeast(1))
    val perimeterDoors = listOf(
        GridPos(midX, grid.height - 1),
        GridPos(midX, 0),
        GridPos(0, midY),
        GridPos(grid.width - 1, midY)
    )
    for (p in perimeterDoors) {
        if (grid.inBounds(p.x, p.y) && grid.tileAt(p.x, p.y).passable) {
            candidateOpenings.add(p)
        }
    }
    if (candidateOpenings.isEmpty()) {
        candidateOpenings.add(GridPos(midX, (grid.height - 1).coerceAtLeast(0)))
    }

    val exits = ArrayList<MapExit>()
    if (connectedLocs.isEmpty()) {
        val first = candidateOpenings.first()
        exits.add(
            MapExit(
                id = "exit_${currentLocationId}_0",
                kind = MapExitKind.DOOR,
                x = first.x,
                y = first.y,
                label = "Doorway",
                sourceFloorIndex = floorIndex
            )
        )
    } else {
        connectedLocs.take(candidateOpenings.size).forEachIndexed { idx, destLoc ->
            val pos = candidateOpenings[idx]
            exits.add(
                MapExit(
                    id = "exit_${currentLocationId}_${destLoc.id}",
                    kind = MapExitKind.DOOR,
                    x = pos.x,
                    y = pos.y,
                    label = "To ${destLoc.name}",
                    destLocationId = destLoc.id,
                    sourceFloorIndex = floorIndex
                )
            )
        }
    }
    return exits
}

/**
 * Resolves or creates the persistent [ActiveRoomMapState] in [RoomMapDao] for the campaign's active room/floor/town,
 * honoring saved `activeRoomMapId` across force-stop & restart, and delegating to [DndTownMapGenerator] or [DndRoomService].
 * Strictly skips Debug #1–#4 one-shot campaigns.
 */
suspend fun resolveOrCreatePersistentRoomMap(
    campaignId: String,
    storyRepository: StoryRepository,
    campaignDao: CampaignDao? = null,
    floorIndex: Int = 0,
    llmProposalCall: (suspend (systemPrompt: String, userPrompt: String) -> String)? = null
): ActiveRoomMapState? {
    if (!storyRepository.hasRoomMapStorage) return null

    val state = storyRepository.getState(campaignId)
    val locations = storyRepository.getLocations(campaignId)
    val curLoc = locations.firstOrNull { it.id == state?.currentLocationId }
        ?: locations.firstOrNull { it.visited }
        ?: locations.firstOrNull()

    val skin = CampaignAliasResolver.getActiveSkin() ?: CampaignSkin.defaultFantasy()

    // 1. Restore exact active map ID when it still matches the campaign and current location
    val flagsObj = runCatching { JSONObject(state?.flags.orEmpty()) }.getOrDefault(JSONObject())
    val activeMapId = NestedFlagsCodec.getActiveRoomMapId(flagsObj)
    val activeEpisodeLocation = curLoc != null && EpisodeRunner.isActiveEpisodeLocation(flagsObj, curLoc.id)
    if (activeMapId.isNotBlank() && floorIndex == 0) {
        val savedEntity = storyRepository.getRoomMap(activeMapId)
        val expectedEpisodeMapId = curLoc?.let { "rm_${campaignId}_${it.id}_f0" }.orEmpty()
        val staleEpisodeSite = activeEpisodeLocation && savedEntity != null && savedEntity.id != expectedEpisodeMapId
        if (savedEntity != null && savedEntity.campaignId == campaignId && (curLoc == null || savedEntity.locationId == curLoc.id) && !staleEpisodeSite) {
            val loaded = ActiveRoomMapState.fromEntity(savedEntity, curLoc?.name ?: "Area")
            if (loaded != null) {
                val synced = if (EpisodeTownMap.isExteriorLocation(curLoc)) {
                    loaded
                } else {
                    syncEpisodeLocationExits(campaignId, loaded, storyRepository)
                }
                if (synced != loaded) storyRepository.saveRoomMap(synced.toEntity())
                return synced
            }
        }
    }

    // 2. Towns / settlements generate a walkable town layer + multi-floor linked buildings; rooms use DndRoomService
    val resolved = if (curLoc != null && EpisodeTownMap.isExteriorLocation(curLoc) && floorIndex == 0) {
        EpisodeTownMap.resolveOrCreateExteriorTownMap(
            campaignId = campaignId,
            location = curLoc,
            storyRepository = storyRepository,
            skin = skin
        )
    } else if (curLoc != null && com.dmgallery.campfire.dnd.DndTownMapGenerator.isSettlementOrTownLocation(curLoc) && floorIndex == 0) {
        val townMap = com.dmgallery.campfire.dnd.DndTownMapGenerator.resolveOrCreateTownMaps(
            campaignId = campaignId,
            settlementLocation = curLoc,
            storyRepository = storyRepository,
            campaignDao = campaignDao,
            skin = skin
        )
        val outId = "site_${campaignId}_${curLoc.id}_outskirts"
        if (townMap != null && townMap.exits.none { it.destMapId == outId }) {
            val gx = (townMap.grid.width - 1).coerceAtLeast(1)
            val gy = (townMap.grid.height / 2).coerceIn(1, (townMap.grid.height - 2).coerceAtLeast(1))
            if (townMap.exits.none { it.x == gx && it.y == gy }) {
                val updatedRows = townMap.grid.rows.toMutableList()
                val chars = updatedRows[gy].toCharArray()
                chars[gx] = TileType.FLOOR.glyph
                if (gx - 1 in chars.indices) chars[gx - 1] = TileType.FLOOR.glyph
                updatedRows[gy] = String(chars)
                val gateExit = MapExit(
                    id = "${townMap.mapId}_east_outskirts",
                    kind = MapExitKind.DOOR_OPEN,
                    x = gx,
                    y = gy,
                    label = "${curLoc.name} Outskirts",
                    destLocationId = curLoc.id,
                    destMapId = outId,
                    sourceFloorIndex = 0
                )
                val withOutskirts = townMap.copy(
                    grid = townMap.grid.copy(rows = updatedRows),
                    exits = townMap.exits + gateExit
                )
                storyRepository.saveRoomMap(withOutskirts.toEntity())
                withOutskirts
            } else {
                townMap
            }
        } else {
            townMap
        }
    } else {
        com.dmgallery.campfire.dnd.DndRoomService.resolveOrCreateSiteSpace(
            campaignId = campaignId,
            location = curLoc,
            floorIndex = floorIndex,
            storyRepository = storyRepository,
            campaignDao = campaignDao,
            skin = skin,
            llmProposalCall = llmProposalCall
        )
    }

    if (resolved != null && state != null) {
        if (activeMapId != resolved.mapId) {
            storyRepository.updateStateFlags(campaignId) { stNow, updatedFlags ->
                NestedFlagsCodec.setActiveRoomMapId(updatedFlags, resolved.mapId)
                stNow
            }
        }
        val allClues = storyRepository.getClues(campaignId)
        val anchored = PropInteraction.anchorCluesToProps(allClues, resolved.locationId, resolved.grid, resolved.seed)
        anchored.zip(allClues).forEach { (after, before) ->
            if (after != before) storyRepository.saveClue(after)
        }
    }
    return resolved
}

fun ChatViewModel.refreshActiveRoomMap(campaignId: String? = currentCampaignId) {
    if (!walkableExplorationEnabled) {
        activeRoomMap = null
        activeTownTroops = emptyList()
        return
    }
    val cid = campaignId ?: return
    scope.launch {
        val resolved = resolveOrCreatePersistentRoomMap(
            campaignId = cid,
            storyRepository = storyRepository,
            campaignDao = campaignDao
        )
        activeRoomMap = resolved
        refreshActiveTownTroops(cid, resolved)
    }
}

internal suspend fun ChatViewModel.refreshActiveTownTroops(
    campaignId: String? = currentCampaignId,
    room: ActiveRoomMapState? = activeRoomMap
) {
    val cid = campaignId
    if (cid == null || !walkableExplorationEnabled) {
        activeTownTroops = emptyList()
        return
    }
    val st = storyRepository.getState(cid)
    val fl = runCatching { JSONObject(st?.flags.orEmpty()) }.getOrDefault(JSONObject())
    val eng = NestedFlagsCodec.getTroopEngagement(fl)
    activeTroopEngagement = eng
    val townId = eng?.townMapId
        ?: room?.takeIf { com.dmgallery.campfire.dnd.DndTownMapGenerator.isTownMapType(it.roomType) }?.mapId
    activeTownTroops = if (!townId.isNullOrBlank()) {
        storyRepository.getTroopsForTownMap(cid, townId)
    } else {
        emptyList()
    }
}

internal suspend fun ChatViewModel.persistActiveRoomMapState(updated: ActiveRoomMapState) {
    activeRoomMap = updated
    storyRepository.saveRoomMap(updated.toEntity())
}

internal fun ChatViewModel.syncRoomMapFromCombatState(combat: CombatState) {
    val room = activeRoomMap ?: return
    val updated = room.copy(
        grid = combat.grid,
        playerX = combat.playerX.coerceIn(0, combat.grid.width - 1),
        playerY = combat.playerY.coerceIn(0, combat.grid.height - 1),
        playerElevatedObjectId = combat.playerElevatedObjectId
    )
    activeRoomMap = updated
    scope.launch {
        storyRepository.saveRoomMap(updated.toEntity())
    }
}

internal fun ChatViewModel.clearMapMoveAnimations() {
    mapMoveAnimations = emptyList()
    mapAnimationNonce = 0L
}

internal fun ChatViewModel.emitMapMoveAnimations(anims: List<ActorMoveAnimation>) {
    if (anims.isEmpty()) return
    val nonEmpty = anims.filter { it.steps.isNotEmpty() }
    if (nonEmpty.isEmpty()) return
    mapMoveAnimations = nonEmpty
    mapAnimationNonce += 1L
}

/**
 * Starts or updates combat on the SAME map the player is already standing on (reusing furniture,
 * player coordinates, elevated furniture state, and present NPC coordinates).
 */
fun ChatViewModel.beginOrUpdateCombatOnActiveMap(
    encounterPairs: List<Pair<String, Int>>,
    npcStatsMap: Map<String, EnemyStats>,
    namedNpcList: List<String>,
    sceneLocation: String,
    sceneDescription: String,
    isReinforcements: Boolean = false,
    encounterId: String = "",
    enemyNpcIdByName: Map<String, String> = emptyMap(),
    preferAdjacentForFirstEnemy: Boolean = false,
    enemyRoleByName: Map<String, String> = emptyMap(),
    skipOpeningEnemyTurns: Boolean = false
) {
    val wasActive = combatState.active
    if (!wasActive) {
        takeCombatSnapshot()
        lastPlayerCombatRoll = null
        lastEnemyCombatRoll = null
    }

    val room = activeRoomMap
    val knownPositions = LinkedHashMap<String, GridPos>()
    val mergedNpcIds = LinkedHashMap<String, String>(enemyNpcIdByName)
    // Populate from presentSceneNpcs so Enemy.sourceNpcId maps cleanly even while walkable maps are frozen
    presentSceneNpcs.forEach { (npcId, npcName) ->
        if (npcId.isNotBlank() && mergedNpcIds.keys.none { it.equals(npcName, ignoreCase = true) }) {
            mergedNpcIds[npcName] = npcId
        }
    }
    room?.npcs?.forEach { token ->
        knownPositions[token.name.lowercase()] = GridPos(token.x, token.y)
        if (token.npcId.isNotBlank() && mergedNpcIds.keys.none { it.equals(token.name, ignoreCase = true) }) {
            mergedNpcIds[token.name] = token.npcId
        }
    }

    combatState = CombatEngine.startOrUpdateCombat(
        currentState = combatState,
        encounterPairs = encounterPairs,
        playerDexMod = sheet?.mod(1) ?: 0,
        npcStatsMap = npcStatsMap,
        namedNpcList = namedNpcList,
        sceneLocation = room?.locationName ?: sceneLocation,
        sceneDescription = sceneDescription,
        playerLevel = sheet?.level ?: 1,
        existingRoomGrid = room?.grid,
        initialPlayerX = room?.playerX,
        initialPlayerY = room?.playerY,
        initialPlayerElevatedObjectId = room?.playerElevatedObjectId.orEmpty(),
        knownNpcPositions = knownPositions,
        isReinforcements = isReinforcements,
        encounterId = encounterId,
        enemyNpcIdByName = mergedNpcIds,
        preferAdjacentForFirstEnemy = preferAdjacentForFirstEnemy,
        enemyRoleByName = enemyRoleByName
    )
    if (!wasActive && combatState.active && sheet != null) {
        val prevSheet = sheet!!
        val opened = if (skipOpeningEnemyTurns) {
            // Amendment 7: when player initiates with an explicit narration attack, initialize combat order
            // and let the player's declared opening attack resolve BEFORE enemy retaliation!
            val ordered = CombatTurns.withOrder(combatState, turnState.copy(log = emptyList(), dmPieces = emptyList()), prevSheet.mod(1))
            CombatTurns.startPlayerTurn(ordered, turnState.copy(log = emptyList(), dmPieces = emptyList()), prevSheet)
        } else {
            CombatTurns.openCombat(combatState, turnState, prevSheet)
        }
        combatState = opened.combat
        turnState = opened.turn
        sheet = opened.sheet
        emitMapMoveAnimations(opened.moveAnimations)
        // Always persist opening-round HP/condition changes atomically to Room so HP never reverts on next turn
        if (opened.sheet != prevSheet) {
            val cidNow = currentCampaignId
            if (cidNow != null) {
                scope.launch {
                    storyRepository.saveCharacterSheet(cidNow, opened.sheet)
                }
            }
            val hpDiff = opened.sheet.hp - prevSheet.hp
            if (hpDiff < 0) {
                turnMessage = "Enemy acts first! You took ${-hpDiff} damage (${opened.sheet.hp}/${opened.sheet.hpMax} HP)."
            }
        }
    }
    if (combatState.active) {
        syncRoomMapFromCombatState(combatState)
        currentCampaignId?.let { saveCombatAndTurnState(it) }
        refreshCanYieldFlag()
        dndOverlay = DndOverlay.Combat
    }
}

// ------------------------------------------------ Out-of-Combat OSRS Map Actions

internal fun ChatViewModel.currentStepDelayMs(): Long =
    if (walkDashEnabled) 95L else 165L

internal suspend fun ChatViewModel.stepBackgroundNpcsOnActiveMap(stepsPerNpc: Int = 3) {
    val cid = currentCampaignId ?: return
    val room = activeRoomMap ?: return
    val (stepped, anims) = com.dmgallery.campfire.dnd.NpcRoutineEngine.stepActiveMapNpcs(
        campaignId = cid,
        roomMap = room,
        storyRepository = storyRepository,
        stepsPerNpc = stepsPerNpc
    )
    if (stepped != room) {
        persistActiveRoomMapState(stepped)
    }
    emitMapMoveAnimations(anims)
}

fun ChatViewModel.walkPlayerOnRoomMap(destX: Int, destY: Int) {
    if (busy || combatState.active) return
    val room = activeRoomMap ?: return
    if (destX == room.playerX && destY == room.playerY) {
        walkMapMessage = "Already standing at ($destX, $destY)."
        return
    }
    val blockedNpcs = room.npcs.map { GridPos(it.x, it.y) }.toSet()
    val pathRes = BattleMap.findPath(
        grid = room.grid,
        startX = room.playerX,
        startY = room.playerY,
        destX = destX,
        destY = destY,
        blocked = blockedNpcs,
        elevatedObjectId = room.playerElevatedObjectId
    )
    if (!pathRes.reachable || pathRes.path.isEmpty()) {
        val climbable = room.grid.climbableObjectAt(destX, destY)
        walkMapMessage = if (climbable != null) {
            "${climbable.name} blocks floor movement — choose Climb onto ${climbable.name} (DC ${climbable.climbDc})."
        } else {
            "No clear path to ($destX, $destY)."
        }
        return
    }
    val nextElevated = if (room.playerElevatedObjectId.isNotBlank() &&
        room.grid.blockingObjectAt(destX, destY)?.id == room.playerElevatedObjectId
    ) room.playerElevatedObjectId else ""

    val distanceFeet = pathRes.totalCost * room.grid.feetPerSquare
    val speedFt = sheet?.speed ?: 30
    val isDash = walkDashEnabled
    val elapsedHalfSecs = com.dmgallery.campfire.dnd.NpcRoutineEngine.computeWalkElapsedHalfSeconds(distanceFeet, speedFt, isDash)
    val elapsedSecsLabel = if (elapsedHalfSecs % 2 == 0) "${elapsedHalfSecs / 2}s" else "${elapsedHalfSecs / 2}.5s"
    val verb = if (isDash) "Dashed" else "Walked"

    val updated = room.copy(
        playerX = destX,
        playerY = destY,
        playerElevatedObjectId = nextElevated
    )
    val smallHere = room.grid.objectsAt(destX, destY).firstOrNull { !it.blocksMovement && it.interactable }
    walkMapMessage = if (smallHere != null) {
        "$verb ${distanceFeet}ft ($elapsedSecsLabel) to ($destX, $destY) — standing beside ${smallHere.name} (tap [${smallHere.asciiTag}] to ${smallHere.interactionVerb})."
    } else {
        "$verb ${distanceFeet}ft ($elapsedSecsLabel) to ($destX, $destY)."
    }
    val playerAnim = ActorMoveAnimation("player", pathRes.path)
    scope.launch {
        persistActiveRoomMapState(updated)
        val cid = currentCampaignId
        if (cid != null) {
            val movedAnims = mutableListOf(playerAnim)
            var extraNotice = ""
            var pendingInterceptId: String? = null
            var currentTroops: List<TroopEntity> = emptyList()

            // If walking on a 10-ft town map with an attached allied troop, move that troop along with @
            val isTown = com.dmgallery.campfire.dnd.DndTownMapGenerator.isTownMapType(updated.roomType)
                currentTroops = if (isTown) storyRepository.getTroopsForTownMap(cid, updated.mapId) else emptyList()

                if (isTown && currentTroops.isNotEmpty()) {
                    val attachedIdx = currentTroops.indexOfFirst { it.playerAttached && it.isActive() }
                    if (attachedIdx >= 0) {
                        val attached = currentTroops[attachedIdx].copy(x = destX, y = destY)
                        storyRepository.saveTroop(attached)
                        movedAnims.add(ActorMoveAnimation(attached.id, pathRes.path))
                    }
                    val roundsElapsed = ((elapsedHalfSecs + 11) / 12).coerceIn(1, 4)
                    val stepRes = TroopEngine.stepBackgroundTownTroops(
                        campaignId = cid,
                        townMap = updated,
                        storyRepository = storyRepository,
                        campaignDao = campaignDao,
                        rounds = roundsElapsed,
                        playerOutOfCombat = true,
                        stepSeed = System.currentTimeMillis()
                    )
                    currentTroops = stepRes.updatedTroops
                    activeTownTroops = currentTroops
                    movedAnims.addAll(stepRes.moveAnimations)
                    if (stepRes.autoResolveLogs.isNotEmpty()) {
                        extraNotice = " | " + stepRes.autoResolveLogs.joinToString(" | ")
                    }
                    pendingInterceptId = stepRes.pendingPlayerInterceptEnemyId
                }

            val tick = com.dmgallery.campfire.dnd.NpcRoutineEngine.advanceWorldTimeByHalfSeconds(
                repo = storyRepository,
                campaignId = cid,
                deltaHalfSeconds = elapsedHalfSecs,
                activeMapId = updated.mapId
            )
            tick.updatedRoomMap?.let { activeRoomMap = it }
            emitMapMoveAnimations(movedAnims + tick.npcMoveAnimations)
            refreshHudStatus(cid)
            if (extraNotice.isNotBlank()) {
                walkMapMessage += extraNotice
            }
            if (pendingInterceptId != null) {
                val foeTroop = currentTroops.firstOrNull { it.id == pendingInterceptId && it.isActive() }
                if (foeTroop != null) {
                    engageEnemyTroopInternal(cid, activeRoomMap ?: updated, foeTroop)
                }
            }
        } else {
            emitMapMoveAnimations(listOf(playerAnim))
        }
    }
}

fun ChatViewModel.climbFurnitureOnRoomMap(furniture: FurnitureObject, targetX: Int, targetY: Int) {
    if (busy || combatState.active) return
    val room = activeRoomMap ?: return
    val currentSheet = sheet ?: CharacterSheet()
    val blockedNpcs = room.npcs.map { GridPos(it.x, it.y) }.toSet()

    scope.launch {
        var curX = room.playerX
        var curY = room.playerY
        var curElev = room.playerElevatedObjectId
        val approachSteps = ArrayList<GridPos>()

        if (BattleMap.chebyshevDistance(curX, curY, targetX, targetY) > 1) {
            val maxWalk = (room.grid.width * room.grid.height).coerceAtLeast(20)
            val stepsToAdj = BattleMap.moveTowardsSteps(
                grid = room.grid,
                startX = curX,
                startY = curY,
                targetX = targetX,
                targetY = targetY,
                maxSpaces = maxWalk,
                blocked = blockedNpcs,
                stopAdjacent = true,
                elevatedObjectId = curElev
            )
            if (stepsToAdj.isNotEmpty()) {
                approachSteps.addAll(stepsToAdj)
                val adj = stepsToAdj.last()
                curX = adj.x
                curY = adj.y
                if (curElev.isNotBlank() && room.grid.blockingObjectAt(curX, curY)?.id != curElev) {
                    curElev = ""
                }
            }
        }

        val moveAllowance = maxOf((currentSheet.speed / room.grid.feetPerSquare.coerceAtLeast(5)), 2)
        val climbRes = BattleMap.attemptClimbFurniture(
            grid = room.grid,
            startX = curX,
            startY = curY,
            destX = targetX,
            destY = targetY,
            currentElevatedObjectId = curElev,
            movementLeft = moveAllowance,
            sheet = currentSheet,
            blocked = blockedNpcs
        )
        if (climbRes.climbed && (climbRes.newX != curX || climbRes.newY != curY)) {
            approachSteps.add(GridPos(climbRes.newX, climbRes.newY))
        }
        val updated = room.copy(
            playerX = climbRes.newX,
            playerY = climbRes.newY,
            playerElevatedObjectId = climbRes.elevatedObjectId
        )
        walkMapMessage = climbRes.message
        if (approachSteps.isNotEmpty()) {
            emitMapMoveAnimations(listOf(ActorMoveAnimation("player", approachSteps)))
        }
        persistActiveRoomMapState(updated)
        currentCampaignId?.let { cid ->
            val approachHalf = com.dmgallery.campfire.dnd.NpcRoutineEngine.computeWalkElapsedHalfSeconds(
                approachSteps.size * room.grid.feetPerSquare,
                sheet?.speed ?: 30,
                walkDashEnabled
            )
            val tick = com.dmgallery.campfire.dnd.NpcRoutineEngine.advanceWorldTimeByHalfSeconds(
                repo = storyRepository,
                campaignId = cid,
                deltaHalfSeconds = approachHalf + com.dmgallery.campfire.dnd.NpcRoutineEngine.ACTION_ROUND_HALF_SECONDS,
                activeMapId = updated.mapId
            )
            tick.updatedRoomMap?.let { activeRoomMap = it }
            refreshHudStatus(cid)
        }
    }
}

fun ChatViewModel.interactWithFurnitureOnRoomMap(
    furniture: FurnitureObject,
    sendSearchToChat: Boolean = false
) {
    if (busy || combatState.active) return
    val room = activeRoomMap ?: return
    val blockedNpcs = room.npcs.map { GridPos(it.x, it.y) }.toSet()

    scope.launch {
        var curX = room.playerX
        var curY = room.playerY
        var curElev = room.playerElevatedObjectId
        val steps = ArrayList<GridPos>()

        if (!furniture.blocksMovement) {
            // Small furniture (e.g. 2x2 ft chest): walk right onto its square if not already on/adjacent!
            val onSquare = curX == furniture.gridX && curY == furniture.gridY
            if (!onSquare && room.grid.isPassable(furniture.gridX, furniture.gridY) && GridPos(furniture.gridX, furniture.gridY) !in blockedNpcs) {
                val p = BattleMap.findPath(room.grid, curX, curY, furniture.gridX, furniture.gridY, blockedNpcs, curElev)
                if (p.reachable && p.path.isNotEmpty()) {
                    steps.addAll(p.path)
                    curX = furniture.gridX
                    curY = furniture.gridY
                    curElev = ""
                }
            }
        } else {
            // Blocking furniture (desk, bed): walk adjacent if > 1 square away
            val minDist = furniture.occupiedSquares().minOfOrNull { BattleMap.chebyshevDistance(curX, curY, it.x, it.y) } ?: 99
            if (minDist > 1) {
                val approach = BattleMap.moveTowardsSteps(
                    grid = room.grid,
                    startX = curX,
                    startY = curY,
                    targetX = furniture.gridX,
                    targetY = furniture.gridY,
                    maxSpaces = room.grid.width * room.grid.height,
                    blocked = blockedNpcs,
                    stopAdjacent = true,
                    elevatedObjectId = curElev
                )
                if (approach.isNotEmpty()) {
                    steps.addAll(approach)
                    val last = approach.last()
                    curX = last.x
                    curY = last.y
                    if (curElev.isNotBlank() && room.grid.blockingObjectAt(curX, curY)?.id != curElev) {
                        curElev = ""
                    }
                }
            }
        }

        val updatedObj = furniture.copy(opened = true)
        val updatedGrid = room.grid.withUpdatedObject(updatedObj)
        val updatedRoom = room.copy(
            grid = updatedGrid,
            playerX = curX,
            playerY = curY,
            playerElevatedObjectId = curElev
        )
        if (steps.isNotEmpty()) {
            emitMapMoveAnimations(listOf(ActorMoveAnimation("player", steps)))
        }
        persistActiveRoomMapState(updatedRoom)
        walkMapMessage = "${furniture.interactionVerb}: ${furniture.name} (${furniture.widthFeet}x${furniture.depthFeet}ft)."

        if (sendSearchToChat) {
            if (steps.isNotEmpty()) delay((steps.size * 90L).coerceAtMost(600L))
            send("I inspect and search the ${furniture.name.lowercase()}.")
        }
    }
}

fun ChatViewModel.walkToAndTalkToNpcOnRoomMap(npcToken: MapNpcToken) {
    if (busy || combatState.active) return
    val room = activeRoomMap ?: return
    val otherBlocked = room.npcs.filter { it.npcId != npcToken.npcId }.map { GridPos(it.x, it.y) }.toSet()

    scope.launch {
        var curX = room.playerX
        var curY = room.playerY
        var curElev = room.playerElevatedObjectId
        val dist = BattleMap.chebyshevDistance(curX, curY, npcToken.x, npcToken.y)
        val steps = if (dist > 1) {
            BattleMap.moveTowardsSteps(
                grid = room.grid,
                startX = curX,
                startY = curY,
                targetX = npcToken.x,
                targetY = npcToken.y,
                maxSpaces = room.grid.width * room.grid.height,
                blocked = otherBlocked + GridPos(npcToken.x, npcToken.y),
                stopAdjacent = true,
                elevatedObjectId = curElev
            )
        } else emptyList()

        if (steps.isNotEmpty()) {
            val dest = steps.last()
            curX = dest.x
            curY = dest.y
            if (curElev.isNotBlank() && room.grid.blockingObjectAt(curX, curY)?.id != curElev) {
                curElev = ""
            }
            emitMapMoveAnimations(listOf(ActorMoveAnimation("player", steps)))
            persistActiveRoomMapState(
                room.copy(playerX = curX, playerY = curY, playerElevatedObjectId = curElev)
            )
            delay((steps.size * currentStepDelayMs()).coerceAtMost(900L))
            currentCampaignId?.let { cid ->
                val walkHalf = com.dmgallery.campfire.dnd.NpcRoutineEngine.computeWalkElapsedHalfSeconds(
                    steps.size * room.grid.feetPerSquare,
                    sheet?.speed ?: 30,
                    walkDashEnabled
                )
                com.dmgallery.campfire.dnd.NpcRoutineEngine.advanceWorldTimeByHalfSeconds(
                    repo = storyRepository,
                    campaignId = cid,
                    deltaHalfSeconds = walkHalf,
                    activeMapId = room.mapId
                )
                refreshHudStatus(cid)
            }
        }
        walkMapMessage = "Talking to ${npcToken.name}."
        startConversationWithNpc(npcToken.npcId, npcToken.name)
    }
}

fun ChatViewModel.lookAtNpcOnRoomMap(npcToken: MapNpcToken) {
    val cid = currentCampaignId ?: return
    scope.launch {
        val npc = storyRepository.getNpcs(cid).firstOrNull { it.id == npcToken.npcId }
        val flagsObj = runCatching { JSONObject(storyRepository.getState(cid)?.flags.orEmpty()) }.getOrDefault(JSONObject())
        val profile = npc?.let { NestedFlagsCodec.getNpcProfile(flagsObj, it.id) }
        val desc = buildString {
            append(npcToken.name)
            val role = profile?.publicRole?.takeIf { it.isNotBlank() } ?: npcToken.roleHint
            if (role.isNotBlank()) append(" — $role.")
            val pers = profile?.publicPersonality?.takeIf { it.isNotBlank() }
            if (!pers.isNullOrBlank()) append("\n$pers")
            if (npcToken.isSleeping) append("\nCurrently asleep.")
        }
        dndOverlay = DndOverlay.Result(title = npcToken.name, text = desc)
    }
}

fun ChatViewModel.lookAtFurnitureOnRoomMap(furniture: FurnitureObject) {
    val statusNote = when {
        furniture.opened -> "Already searched."
        furniture.locked -> "Locked (DC ${furniture.lockDc})."
        furniture.climbable -> "Sturdy enough to climb (DC ${furniture.climbDc})."
        else -> "Stands ready for closer inspection."
    }
    val coverNote = if (furniture.grantsCover) " Provides low cover (+2 AC)." else ""
    dndOverlay = DndOverlay.Result(
        title = furniture.name,
        text = "Size: ${furniture.widthFeet}x${furniture.depthFeet} ft. $statusNote$coverNote"
    )
}

fun ChatViewModel.isMerchantNpc(npcToken: MapNpcToken): Boolean {
    val role = npcToken.roleHint.lowercase()
    return listOf("merchant", "shop", "smith", "blacksmith", "apothecary", "trader", "barkeep", "innkeeper", "proprietor", "vendor", "baker")
        .any { role.contains(it) } ||
        activeShops.any {
            (it.shopkeeperNpcId.isNotBlank() && it.shopkeeperNpcId == npcToken.npcId) ||
                (it.shopkeeperNpcId.isBlank() && it.shopkeeperName.equals(npcToken.name, ignoreCase = true))
        }
}

fun ChatViewModel.openShopOverlayForNpc(npcToken: MapNpcToken) {
    if (busy || combatState.active) return
    val cid = currentCampaignId ?: return
    val room = activeRoomMap ?: return
    scope.launch {
        val skin = CampaignAliasResolver.getActiveSkin() ?: CampaignSkin.defaultFantasy()
        val settlement = com.dmgallery.campfire.dnd.DndTownService.resolveOrCreateSettlement(
            campaignId = cid,
            locationName = room.locationName,
            storyRepository = storyRepository,
            skin = skin
        )
        val shops = com.dmgallery.campfire.dnd.DndTownService.ensureShopsForSettlement(
            campaignId = cid,
            settlement = settlement,
            storyRepository = storyRepository,
            skin = skin
        )
        activeShops = shops
        activeResolvedShops = storyRepository.getResolvedShops(cid)
        val matched = shops.firstOrNull { it.shopkeeperNpcId.isNotBlank() && it.shopkeeperNpcId == npcToken.npcId }
            ?: shops.firstOrNull { it.shopkeeperNpcId.isBlank() && it.shopkeeperName.equals(npcToken.name, ignoreCase = true) }
            ?: shops.firstOrNull {
                val r = npcToken.roleHint.lowercase()
                (r.contains("smith") && it.type.contains("smith", ignoreCase = true)) ||
                    (r.contains("apoth") && it.type.contains("apoth", ignoreCase = true)) ||
                    ((r.contains("barkeep") || r.contains("inn") || r.contains("tavern")) && it.type.contains("tavern", ignoreCase = true))
            }
            ?: shops.firstOrNull()
        if (matched != null) {
            dndOverlay = DndOverlay.Shop(shop = matched, npcName = npcToken.name)
        } else {
            dndOverlay = DndOverlay.Result(npcToken.name, "${npcToken.name} has nothing for sale right now.")
        }
    }
}

fun ChatViewModel.buyShopItem(shop: ShopEntity, item: ShopItem) {
    val cid = currentCampaignId ?: return
    scope.launch {
        val res = storyRepository.resolveTradePurchase(
            campaignId = cid,
            itemName = item.name,
            quantity = 1,
            unitPrice = item.costGp,
            merchantName = shop.shopkeeperName.ifBlank { shop.name },
            locationId = shop.locationId
        )
        res.updatedSheet?.let { sheet = it }
        if (!res.success) {
            walkMapMessage = res.summary
            return@launch
        }
        val shopTick = com.dmgallery.campfire.dnd.NpcRoutineEngine.advanceWorldTimeByHalfSeconds(
            repo = storyRepository,
            campaignId = cid,
            deltaHalfSeconds = com.dmgallery.campfire.dnd.NpcRoutineEngine.ACTION_ROUND_HALF_SECONDS,
            activeMapId = activeRoomMap?.mapId
        )
        shopTick.updatedRoomMap?.let { activeRoomMap = it }
        refreshHudStatus(cid)
        walkMapMessage = res.summary
    }
}

fun ChatViewModel.sellInventoryItem(item: ItemEntry, sellPriceGp: Int) {
    val cid = currentCampaignId ?: return
    if (item.qty <= 0) return
    scope.launch {
        val deterministicPrice = if (sellPriceGp > 0) {
            sellPriceGp
        } else {
            val snap = storyRepository.buildDmStateSnapshot(cid)
            com.dmgallery.campfire.dnd.CommerceActionResolver.computeDeterministicSellPrice(item.name, snap.presentShops)
        }
        val res = storyRepository.resolveTradeSale(
            campaignId = cid,
            itemName = item.name,
            quantity = 1,
            unitPrice = deterministicPrice
        )
        res.updatedSheet?.let { sheet = it }
        if (!res.success) {
            walkMapMessage = res.summary
            return@launch
        }
        val shopTick = com.dmgallery.campfire.dnd.NpcRoutineEngine.advanceWorldTimeByHalfSeconds(
            repo = storyRepository,
            campaignId = cid,
            deltaHalfSeconds = com.dmgallery.campfire.dnd.NpcRoutineEngine.ACTION_ROUND_HALF_SECONDS,
            activeMapId = activeRoomMap?.mapId
        )
        shopTick.updatedRoomMap?.let { activeRoomMap = it }
        refreshHudStatus(cid)
        walkMapMessage = res.summary
    }
}

fun ChatViewModel.resolveFurnitureInteraction(
    furniture: FurnitureObject,
    rollSuccess: Boolean? = null,
    rollKind: PropRollKind? = null
) {
    if (busy || combatState.active) return
    val room = activeRoomMap ?: return
    val cid = currentCampaignId ?: return
    val blockedNpcs = room.npcs.map { GridPos(it.x, it.y) }.toSet()

    scope.launch {
        var curX = room.playerX
        var curY = room.playerY
        var curElev = room.playerElevatedObjectId
        val steps = ArrayList<GridPos>()

        if (!furniture.blocksMovement) {
            val onSquare = curX == furniture.gridX && curY == furniture.gridY
            if (!onSquare && room.grid.isPassable(furniture.gridX, furniture.gridY) && GridPos(furniture.gridX, furniture.gridY) !in blockedNpcs) {
                val p = BattleMap.findPath(room.grid, curX, curY, furniture.gridX, furniture.gridY, blockedNpcs, curElev)
                if (p.reachable && p.path.isNotEmpty()) {
                    steps.addAll(p.path)
                    curX = furniture.gridX
                    curY = furniture.gridY
                    curElev = ""
                }
            }
        } else {
            val minDist = furniture.occupiedSquares().minOfOrNull { BattleMap.chebyshevDistance(curX, curY, it.x, it.y) } ?: 99
            if (minDist > 1) {
                val approach = BattleMap.moveTowardsSteps(
                    grid = room.grid,
                    startX = curX,
                    startY = curY,
                    targetX = furniture.gridX,
                    targetY = furniture.gridY,
                    maxSpaces = room.grid.width * room.grid.height,
                    blocked = blockedNpcs,
                    stopAdjacent = true,
                    elevatedObjectId = curElev
                )
                if (approach.isNotEmpty()) {
                    steps.addAll(approach)
                    val last = approach.last()
                    curX = last.x
                    curY = last.y
                    if (curElev.isNotBlank() && room.grid.blockingObjectAt(curX, curY)?.id != curElev) {
                        curElev = ""
                    }
                }
            }
        }

        if (steps.isNotEmpty()) {
            emitMapMoveAnimations(listOf(ActorMoveAnimation("player", steps)))
            persistActiveRoomMapState(room.copy(playerX = curX, playerY = curY, playerElevatedObjectId = curElev))
            delay((steps.size * currentStepDelayMs()).coerceAtMost(900L))
        }

        val approachHalfSecs = com.dmgallery.campfire.dnd.NpcRoutineEngine.computeWalkElapsedHalfSeconds(
            steps.size * room.grid.feetPerSquare,
            sheet?.speed ?: 30,
            walkDashEnabled
        )

        val skin = CampaignAliasResolver.getActiveSkin() ?: CampaignSkin.defaultFantasy()
        val allClues = storyRepository.getClues(cid)
        val anchored = allClues.firstOrNull { it.anchorObjectId == furniture.id && !it.found }
        val rngSeed = room.seed xor furniture.id.hashCode().toLong() xor (rollKind?.ordinal?.toLong() ?: 0L)
        val outcome = PropInteraction.resolve(
            prop = furniture,
            anchoredClue = anchored,
            sheet = sheet,
            rng = kotlin.random.Random(rngSeed),
            skin = skin,
            rollSuccess = rollSuccess,
            rollKind = rollKind
        )

        if (outcome.needsRoll != null) {
            if (approachHalfSecs > 0) {
                val walkTick = com.dmgallery.campfire.dnd.NpcRoutineEngine.advanceWorldTimeByHalfSeconds(
                    repo = storyRepository,
                    campaignId = cid,
                    deltaHalfSeconds = approachHalfSecs,
                    activeMapId = room.mapId
                )
                walkTick.updatedRoomMap?.let { activeRoomMap = it }
                refreshHudStatus(cid)
            }
            pendingPropRollTarget = furniture to outcome.needsRoll
            walkMapMessage = outcome.needsRoll.reason
            return@launch
        }

        val actionTick = com.dmgallery.campfire.dnd.NpcRoutineEngine.advanceWorldTimeByHalfSeconds(
            repo = storyRepository,
            campaignId = cid,
            deltaHalfSeconds = approachHalfSecs + com.dmgallery.campfire.dnd.NpcRoutineEngine.ACTION_ROUND_HALF_SECONDS,
            activeMapId = room.mapId
        )
        actionTick.updatedRoomMap?.let { activeRoomMap = it }
        refreshHudStatus(cid)

        val staysLocked = furniture.locked && !outcome.unlockedNow && !furniture.opened
        val updatedProp = furniture.copy(
            opened = !staysLocked,
            locked = if (outcome.unlockedNow) false else furniture.locked,
            trapped = if (outcome.trapTriggered) false else furniture.trapped
        )
        val latestRoom = activeRoomMap ?: room
        persistActiveRoomMapState(
            latestRoom.copy(grid = latestRoom.grid.withUpdatedObject(updatedProp))
        )

        val curSheet = sheet
        if (curSheet != null && (outcome.goldFound > 0 || outcome.lootItems.isNotEmpty() || outcome.trapDamage > 0)) {
            var nextSheet: CharacterSheet = curSheet
            if (outcome.goldFound > 0) {
                nextSheet = nextSheet.copy(gold = nextSheet.gold + outcome.goldFound)
            }
            outcome.lootItems.forEach { itemName ->
                nextSheet = nextSheet.withItemAdded(itemName, 1)
            }
            if (outcome.trapDamage > 0) {
                nextSheet = nextSheet.copy(hp = (nextSheet.hp - outcome.trapDamage).coerceAtLeast(0))
            }
            sheet = nextSheet
            storyRepository.saveCharacterEntity(CharacterEntity(cid, nextSheet.toJson().toString(), System.currentTimeMillis()))
        }

        val unlockedClue = outcome.unlockedClue
        if (unlockedClue != null) {
            storyRepository.markClueFound(cid, unlockedClue.id)
            storyRepository.evaluateQuestTriggers(campaignId = cid, foundClueId = unlockedClue.id)
        }

        val flavor = runPropNarratorFlavor(
            campaignId = cid,
            locationName = latestRoom.locationName,
            actionText = "Search ${furniture.name}",
            outcomeSummary = outcome.mechanicalSummary,
            revealText = outcome.unlockedClue?.let { "${it.title}: ${it.text}" }
        ).ifBlank { outcome.mechanicalSummary }

        walkMapMessage = outcome.mechanicalSummary
        appendAdventureLogEntry(
            userAction = "Searched ${furniture.name}",
            narratorReply = flavor
        )
        refreshJournalUnreadBadge(cid)
        dndOverlay = DndOverlay.Result(
            title = furniture.name,
            text = flavor,
            loot = buildList {
                if (outcome.goldFound > 0) add("${outcome.goldFound} ${skin.currencyPlural}")
                addAll(outcome.lootItems)
            },
            clueTitle = outcome.unlockedClue?.title
        )
    }
}

fun ChatViewModel.attackNpcOnRoomMap(npcToken: MapNpcToken) {
    if (busy || combatState.active) return
    val cid = currentCampaignId ?: return
    scope.launch {
        val allNotes = kbEntryDao.getAllForKb(campaignKbId(cid))
        val (sceneLoc, sceneDesc, npcStats) = extractSceneAndNpcStats(allNotes, sheet?.level ?: 1)
        walkMapMessage = "Combat started with ${npcToken.name}!"
        beginOrUpdateCombatOnActiveMap(
            encounterPairs = listOf(npcToken.name to 1),
            npcStatsMap = npcStats,
            namedNpcList = allNotes.map { it.title } + npcToken.name,
            sceneLocation = activeRoomMap?.locationName ?: sceneLoc,
            sceneDescription = sceneDesc
        )
    }
}

fun ChatViewModel.stepThroughMapExit(exit: MapExit) {
    if (busy || combatState.active) return
    val room = activeRoomMap ?: return
    val cid = currentCampaignId ?: return
    val blockedNpcs = room.npcs.map { GridPos(it.x, it.y) }.toSet()

    scope.launch {
        // Wall-mounted windows (:) sit on '#' walls -> step adjacent instead of trying to stand on the wall tile
        var doorApproachSteps = 0
        if (exit.kind == MapExitKind.WINDOW) {
            if (BattleMap.chebyshevDistance(room.playerX, room.playerY, exit.x, exit.y) > 1) {
                val approach = BattleMap.moveTowardsSteps(
                    grid = room.grid,
                    startX = room.playerX,
                    startY = room.playerY,
                    targetX = exit.x,
                    targetY = exit.y,
                    maxSpaces = room.grid.width * room.grid.height,
                    blocked = blockedNpcs,
                    stopAdjacent = true,
                    elevatedObjectId = room.playerElevatedObjectId
                )
                if (approach.isNotEmpty()) {
                    doorApproachSteps = approach.size
                    val adj = approach.last()
                    emitMapMoveAnimations(listOf(ActorMoveAnimation("player", approach)))
                    persistActiveRoomMapState(room.copy(playerX = adj.x, playerY = adj.y, playerElevatedObjectId = ""))
                    delay((approach.size * currentStepDelayMs()).coerceAtMost(900L))
                }
            }
        } else {
            val p = BattleMap.findPath(room.grid, room.playerX, room.playerY, exit.x, exit.y, blockedNpcs, room.playerElevatedObjectId)
            if (p.reachable && p.path.isNotEmpty()) {
                doorApproachSteps = p.path.size
                emitMapMoveAnimations(listOf(ActorMoveAnimation("player", p.path)))
                persistActiveRoomMapState(room.copy(playerX = exit.x, playerY = exit.y, playerElevatedObjectId = ""))
                delay((p.path.size * currentStepDelayMs()).coerceAtMost(900L))
            }
        }

        val currentRoomNow = activeRoomMap ?: room
        val skin = CampaignAliasResolver.getActiveSkin() ?: CampaignSkin.defaultFantasy()
        if (exit.destMapId.isNotBlank()) {
            if (storyRepository.getRoomMap(exit.destMapId) == null) {
                val allLocs = storyRepository.getLocations(cid)
                val targetLoc = allLocs.firstOrNull {
                    it.id == exit.destLocationId.ifBlank { currentRoomNow.locationId }
                }
                com.dmgallery.campfire.dnd.DndRoomService.ensureLinkedSiteSpace(
                    campaignId = cid,
                    targetSpaceId = exit.destMapId,
                    location = targetLoc,
                    storyRepository = storyRepository,
                    skin = skin
                )
            }
            val res = com.dmgallery.campfire.dnd.DndRoomService.traverseMapExit(
                currentMap = currentRoomNow,
                exit = exit,
                sheet = sheet,
                storyRepository = storyRepository
            )
            if (res.moved && res.destinationMap != null) {
                var destMap: ActiveRoomMapState = res.destinationMap
                clearMapMoveAnimations()
                // Advance time for walking to + passing through the doorway (6s action + approach movement)
                val doorHalf = com.dmgallery.campfire.dnd.NpcRoutineEngine.computeWalkElapsedHalfSeconds(
                    doorApproachSteps * currentRoomNow.grid.feetPerSquare,
                    sheet?.speed ?: 30,
                    walkDashEnabled
                ) + com.dmgallery.campfire.dnd.NpcRoutineEngine.ACTION_ROUND_HALF_SECONDS
                val dispersalNote: String? = null
                run {
                    // Enforce single-map ownership: every living NPC belongs to strictly one currentMapId
                    val stNow = storyRepository.getState(cid)
                    val flNow = runCatching { JSONObject(stNow?.flags.orEmpty()) }.getOrDefault(JSONObject())
                    var flagsChanged = false
                    val allAlive = storyRepository.getNpcs(cid).filter { it.status == "ALIVE" }
                    val npcIdsOnOtherMapsSameLoc = storyRepository.getRoomMapsForCampaign(cid)
                        .filter { it.id != destMap.mapId && it.locationId == destMap.locationId }
                        .flatMap { ent -> ActiveRoomMapState.fromEntity(ent)?.npcs.orEmpty().map { it.npcId } }
                        .toSet()
                    val presentHere = allAlive.filter { npc ->
                        val prof = com.dmgallery.campfire.dnd.NpcRoutineEngine.getRoutineProfile(flNow, npc.id)
                        val curMapId = prof?.currentMapId.orEmpty()
                        if (curMapId.isNotBlank()) {
                            curMapId == destMap.mapId
                        } else {
                            val slots = TieredMapEngine.getNpcSchedule(flNow, npc.id)
                            val goal = com.dmgallery.campfire.dnd.NpcRoutineEngine.getGoalOverride(flNow, npc.id)
                            val snap = com.dmgallery.campfire.dnd.NpcRoutineEngine.evaluateNpcActivityAtMinute(
                                npc.id, stNow?.minuteOfDay ?: 480, prof, slots, goal
                            )
                            if (snap.targetMapId.isNotBlank()) {
                                if (snap.targetMapId == destMap.mapId) {
                                    com.dmgallery.campfire.dnd.NpcRoutineEngine.setNpcCurrentMapId(flNow, npc.id, destMap.mapId)
                                    flagsChanged = true
                                    true
                                } else {
                                    false
                                }
                            } else {
                                val atLoc = npc.lastSeenLocationId == destMap.locationId ||
                                    (npc.lastSeenLocationId.isBlank() && npc.homeLocationId == destMap.locationId)
                                if (atLoc && npc.id !in npcIdsOnOtherMapsSameLoc) {
                                    com.dmgallery.campfire.dnd.NpcRoutineEngine.setNpcCurrentMapId(flNow, npc.id, destMap.mapId)
                                    flagsChanged = true
                                    true
                                } else {
                                    false
                                }
                            }
                        }
                    }
                    if (flagsChanged && stNow != null) {
                        storyRepository.saveStateLocked(cid, stNow.copy(flags = flNow.toString()))
                    }
                    val syncedTokens = syncNpcsOntoRoomGrid(destMap.grid, destMap.playerX, destMap.playerY, presentHere, destMap.npcs)
                    if (syncedTokens != destMap.npcs) {
                        destMap = destMap.copy(npcs = syncedTokens)
                        storyRepository.saveRoomMap(destMap.toEntity())
                    }
                }
                val doorTick = com.dmgallery.campfire.dnd.NpcRoutineEngine.advanceWorldTimeByHalfSeconds(
                    repo = storyRepository,
                    campaignId = cid,
                    deltaHalfSeconds = doorHalf,
                    activeMapId = destMap.mapId
                )
                destMap = doorTick.updatedRoomMap ?: destMap
                activeRoomMap = destMap
                walkMapMessage = if (!dispersalNote.isNullOrBlank()) "$dispersalNote ${res.message}" else res.message
                refreshActiveTownTroops(cid, destMap)
                refreshHudStatus(cid)
                run {
                    val adjExits = destMap.exits.mapNotNull { adj ->
                        adj.destMapId.takeIf { it.isNotBlank() && it != currentRoomNow.mapId }
                    }.distinct()
                    if (adjExits.isNotEmpty()) {
                        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                            val locs = storyRepository.getLocations(cid)
                            for (adjId in adjExits) {
                                if (storyRepository.getRoomMap(adjId) == null) {
                                    val adjExit = destMap.exits.firstOrNull { it.destMapId == adjId }
                                    val adjLoc = locs.firstOrNull {
                                        it.id == adjExit?.destLocationId?.ifBlank { destMap.locationId }
                                    }
                                    com.dmgallery.campfire.dnd.DndRoomService.ensureLinkedSiteSpace(
                                        campaignId = cid,
                                        targetSpaceId = adjId,
                                        location = adjLoc,
                                        storyRepository = storyRepository,
                                        skin = skin
                                    )
                                }
                            }
                        }
                    }
                }
                if (res.updatedSheet != null && res.updatedSheet != sheet) {
                    sheet = res.updatedSheet
                    storyRepository.saveCharacterEntity(CharacterEntity(cid, res.updatedSheet.toJson().toString(), System.currentTimeMillis()))
                }
            } else {
                walkMapMessage = res.message.ifBlank { "That way is blocked." }
            }
        } else if (exit.destLocationId.isNotBlank()) {
            val stNow = storyRepository.getState(cid)
            val curLocNow = stNow?.currentLocationId.orEmpty()
            val edgesNow = storyRepository.getEdges(cid)
            val lockedEdge = edgesNow.any {
                !it.hidden && it.locked &&
                    ((it.fromId == curLocNow && it.toId == exit.destLocationId) ||
                        (it.toId == curLocNow && it.fromId == exit.destLocationId))
            }
            if (lockedEdge) {
                val destName = storyRepository.getLocations(cid).firstOrNull { it.id == exit.destLocationId }?.name
                    ?: exit.label
                val check = EpisodeRunner.findLocationUnlockCheck(storyRepository, cid, exit.destLocationId)
                if (check != null) {
                    pendingExitLockTarget = exit to check
                    walkMapMessage = "The door to $destName is locked."
                } else {
                    walkMapMessage = "The door to $destName is locked."
                }
                return@launch
            }
            val skin = CampaignAliasResolver.getActiveSkin() ?: CampaignSkin.defaultFantasy()
            val travel = TieredMapEngine.travelToLocation(storyRepository, cid, exit.destLocationId, skin)
            if (travel.moved) {
                storyRepository.updateStateFlags(cid) { st, fl ->
                    NestedFlagsCodec.setActiveRoomMapId(fl, null)
                    st
                }
                val nextMap = resolveOrCreatePersistentRoomMap(
                    campaignId = cid,
                    storyRepository = storyRepository,
                    campaignDao = campaignDao
                )
                clearMapMoveAnimations()
                activeRoomMap = nextMap
                refreshActiveTownTroops(cid, nextMap)
                walkMapMessage = "Entered ${travel.toName}."
            } else {
                walkMapMessage = travel.message.ifBlank { "That exit is locked or blocked." }
            }
        } else {
            walkMapMessage = "Stepped up to ${exit.label}."
        }
    }
}

// ------------------------------------------------ Phase 5: Town Troop Interactions

fun ChatViewModel.spawnTownSkirmishTroopsOnActiveMap() {
    if (busy || combatState.active) return
    val cid = currentCampaignId ?: return
    val room = activeRoomMap ?: return
    if (!com.dmgallery.campfire.dnd.DndTownMapGenerator.isTownMapType(room.roomType)) {
        walkMapMessage = "Troop formations operate on town and battlefield maps."
        return
    }
    scope.launch {
        val spawned = TroopEngine.spawnDefaultTownSkirmishTroops(
            campaignId = cid,
            townMap = room,
            storyRepository = storyRepository,
            campaignDao = campaignDao
        )
        activeTownTroops = spawned
        walkMapMessage = if (spawned.isNotEmpty()) {
            "Mustered ${spawned.size} troop formations on ${room.locationName}."
        } else {
            "No troop formations created."
        }
    }
}

fun ChatViewModel.toggleAttachToTroopOnTownMap(troop: TroopEntity) {
    if (busy || combatState.active) return
    val cid = currentCampaignId ?: return
    if (!troop.isAllied || !troop.isActive()) return
    val attach = !troop.playerAttached
    scope.launch {
        val updated = TroopEngine.attachOrDetachPlayer(cid, troop.id, attach, storyRepository)
        if (updated.isNotEmpty()) {
            activeTownTroops = updated
            walkMapMessage = if (attach) {
                "Joined ${troop.name} (${troop.poolCount} units). Moving moves your banner together."
            } else {
                "Detached from ${troop.name}."
            }
        }
    }
}

fun ChatViewModel.engageEnemyTroopOnTownMap(enemyTroop: TroopEntity) {
    if (busy || combatState.active) return
    val cid = currentCampaignId ?: return
    val room = activeRoomMap ?: return
    scope.launch {
        engageEnemyTroopInternal(cid, room, enemyTroop)
    }
}

internal suspend fun ChatViewModel.engageEnemyTroopInternal(
    campaignId: String,
    townMap: ActiveRoomMapState,
    enemyTroop: TroopEntity
) {
    if (!enemyTroop.isActive()) return
    val currentSheet = ensureSheet(campaignId) ?: sheet ?: CharacterSheet()
    sheet = currentSheet
    val currentTroops = storyRepository.getTroopsForTownMap(campaignId, townMap.mapId)
    val attachedAlly = currentTroops.firstOrNull { it.isAllied && it.isActive() && it.playerAttached }
        ?: currentTroops.firstOrNull {
            it.isAllied && it.isActive() &&
                BattleMap.chebyshevDistance(it.x, it.y, enemyTroop.x, enemyTroop.y) <= maxOf(it.footprintDim(), enemyTroop.footprintDim()) + 1
        }

    takeCombatSnapshot()
    val started = TroopEngine.startWaveEngagement(
        campaignId = campaignId,
        townMap = townMap,
        alliedTroop = attachedAlly,
        enemyTroop = enemyTroop,
        sheet = currentSheet,
        existingCompanions = turnState.allies,
        storyRepository = storyRepository,
        campaignDao = campaignDao
    ) ?: return

    activeTroopEngagement = started.engagement
    activeRoomMap = started.waveMap
    activeTownTroops = storyRepository.getTroopsForTownMap(campaignId, townMap.mapId)
    combatState = started.combatState
    turnState = started.turnState
    saveCombatAndTurnState(campaignId)
    refreshCanYieldFlag()
    walkMapMessage = "Zoomed into ${started.waveMap.locationName} (Wave 1 vs ${enemyTroop.name})!"
}

// ------------------------------------------------ DM Chat -> Map Walk Sync

data class DmTurnMapTransition(
    val roomChanged: Boolean = false,
    val preTransitionSteps: List<GridPos> = emptyList(),
    val targetNpcToken: MapNpcToken? = null,
    val walkToNpcSteps: List<GridPos> = emptyList(),
    val updatedDestMap: ActiveRoomMapState? = null
)

/**
 * Computes physical map steps when a DM chat command moves to another room ("go to the promenade")
 * or initiates a conversation with an NPC in the current room ("talk to Pip").
 */
fun planDmTurnMapTransition(
    prevRoom: ActiveRoomMapState?,
    destRoom: ActiveRoomMapState?,
    conversationNpcName: String?
): DmTurnMapTransition {
    if (destRoom == null) return DmTurnMapTransition()

    val roomChanged = prevRoom != null && prevRoom.mapId != destRoom.mapId
    if (roomChanged) {
        val prev = prevRoom!!
        val connectingExit = prev.exits.firstOrNull {
            it.destMapId == destRoom.mapId ||
                (destRoom.locationId.isNotBlank() && it.destLocationId == destRoom.locationId)
        }
        val preSteps = if (connectingExit != null &&
            (prev.playerX != connectingExit.x || prev.playerY != connectingExit.y)
        ) {
            val blockedNpcs = prev.npcs.map { GridPos(it.x, it.y) }.toSet()
            BattleMap.findPath(
                grid = prev.grid,
                startX = prev.playerX,
                startY = prev.playerY,
                destX = connectingExit.x,
                destY = connectingExit.y,
                blocked = blockedNpcs,
                elevatedObjectId = prev.playerElevatedObjectId
            ).path
        } else emptyList()

        // Land at the paired doorway inside the destination room if available
        val landedDest = if (connectingExit != null &&
            connectingExit.destX in 0 until destRoom.grid.width &&
            connectingExit.destY in 0 until destRoom.grid.height &&
            destRoom.grid.isPassable(connectingExit.destX, connectingExit.destY)
        ) {
            destRoom.copy(
                playerX = connectingExit.destX,
                playerY = connectingExit.destY,
                playerElevatedObjectId = ""
            )
        } else {
            val revExit = destRoom.exits.firstOrNull {
                it.destMapId == prev.mapId ||
                    (prev.locationId.isNotBlank() && it.destLocationId == prev.locationId)
            }
            if (revExit != null) {
                val adj = listOf(
                    GridPos(revExit.x, (revExit.y + 1).coerceIn(1, destRoom.grid.height - 2)),
                    GridPos(revExit.x, (revExit.y - 1).coerceIn(1, destRoom.grid.height - 2)),
                    GridPos((revExit.x + 1).coerceIn(1, destRoom.grid.width - 2), revExit.y),
                    GridPos((revExit.x - 1).coerceIn(1, destRoom.grid.width - 2), revExit.y)
                ).firstOrNull { destRoom.grid.isPassable(it.x, it.y) }
                if (adj != null) destRoom.copy(playerX = adj.x, playerY = adj.y, playerElevatedObjectId = "")
                else destRoom
            } else destRoom
        }
        return DmTurnMapTransition(
            roomChanged = true,
            preTransitionSteps = preSteps,
            updatedDestMap = landedDest
        )
    }

    // Same room: if DM chat initiated conversation with an NPC, walk @ adjacent to that NPC
    val npcName = conversationNpcName?.trim().orEmpty()
    if (npcName.isNotBlank()) {
        val npcToken = destRoom.npcs.firstOrNull { it.name.equals(npcName, ignoreCase = true) }
            ?: destRoom.npcs.firstOrNull {
                npcName.lowercase().contains(it.name.lowercase()) ||
                    it.name.lowercase().contains(npcName.lowercase())
            }
        if (npcToken != null) {
            val startX = prevRoom?.playerX ?: destRoom.playerX
            val startY = prevRoom?.playerY ?: destRoom.playerY
            val startElev = prevRoom?.playerElevatedObjectId ?: destRoom.playerElevatedObjectId
            val dist = BattleMap.chebyshevDistance(startX, startY, npcToken.x, npcToken.y)
            val steps = if (dist > 1) {
                val otherBlocked = destRoom.npcs
                    .filter { it.npcId != npcToken.npcId }
                    .map { GridPos(it.x, it.y) }
                    .toSet()
                BattleMap.moveTowardsSteps(
                    grid = destRoom.grid,
                    startX = startX,
                    startY = startY,
                    targetX = npcToken.x,
                    targetY = npcToken.y,
                    maxSpaces = destRoom.grid.width * destRoom.grid.height,
                    blocked = otherBlocked + GridPos(npcToken.x, npcToken.y),
                    stopAdjacent = true,
                    elevatedObjectId = startElev
                )
            } else emptyList()

            val walkedMap = if (steps.isNotEmpty()) {
                val dest = steps.last()
                val nextElev = if (startElev.isNotBlank() &&
                    destRoom.grid.blockingObjectAt(dest.x, dest.y)?.id != startElev
                ) "" else startElev
                destRoom.copy(
                    playerX = dest.x,
                    playerY = dest.y,
                    playerElevatedObjectId = nextElev
                )
            } else destRoom

            return DmTurnMapTransition(
                roomChanged = false,
                targetNpcToken = npcToken,
                walkToNpcSteps = steps,
                updatedDestMap = walkedMap
            )
        }
    }

    return DmTurnMapTransition(updatedDestMap = destRoom)
}

internal suspend fun ChatViewModel.syncMapAfterDmTurn(
    prevRoom: ActiveRoomMapState?,
    destRoom: ActiveRoomMapState?,
    conversationNpcName: String?
) {
    val plan = planDmTurnMapTransition(
        prevRoom = prevRoom,
        destRoom = destRoom,
        conversationNpcName = conversationNpcName
    )
    val wasInDmChat = showDmChatScreen

    if (plan.roomChanged && prevRoom != null && plan.updatedDestMap != null) {
        if (wasInDmChat) showDmChatScreen = false
        if (plan.preTransitionSteps.isNotEmpty()) {
            activeRoomMap = prevRoom
            emitMapMoveAnimations(listOf(ActorMoveAnimation("player", plan.preTransitionSteps)))
            delay((plan.preTransitionSteps.size * currentStepDelayMs()).coerceAtMost(900L))
        }
        clearMapMoveAnimations()
        persistActiveRoomMapState(plan.updatedDestMap)
        currentCampaignId?.let { refreshActiveTownTroops(it, plan.updatedDestMap) }
        walkMapMessage = "Walked to ${plan.updatedDestMap.locationName}."
        return
    }

    val targetNpc = plan.targetNpcToken
    val finalMap = plan.updatedDestMap ?: destRoom
    if (targetNpc != null && finalMap != null) {
        if (wasInDmChat && plan.walkToNpcSteps.isNotEmpty()) {
            showDmChatScreen = false
        }
        persistActiveRoomMapState(finalMap)
        if (plan.walkToNpcSteps.isNotEmpty()) {
            emitMapMoveAnimations(listOf(ActorMoveAnimation("player", plan.walkToNpcSteps)))
            delay((plan.walkToNpcSteps.size * currentStepDelayMs()).coerceAtMost(900L))
            clearMapMoveAnimations()
        }
        walkMapMessage = "Talking to ${targetNpc.name}."
        dndOverlay = DndOverlay.Dialogue(npcId = targetNpc.npcId, npcName = targetNpc.name)
        return
    }

    if (finalMap != null) {
        activeRoomMap = finalMap
    }
}
