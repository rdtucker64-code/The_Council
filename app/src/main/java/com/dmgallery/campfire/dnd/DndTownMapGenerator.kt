package com.dmgallery.campfire.dnd

import com.dmgallery.campfire.*
import org.json.JSONObject
import kotlin.random.Random

/**
 * Three distinct walkable town layout templates (Clarified Phase 3 design):
 * - [FARMING_TOWN]: Scattered cottages/shops, twisty dirt lanes, village green, and fenced crop plots.
 * - [GRID_CITY]: Manhattan-style orthogonal avenues, cross-streets, city blocks, and narrow side alleys.
 * - [FORTIFIED_KEEP]: Thick outer stone curtain wall, south gatehouse, raised battlements (=), and keep buildings.
 */
enum class TownLayoutType(
    val label: String,
    val defaultWidth: Int,
    val defaultHeight: Int
) {
    FARMING_TOWN("Farming Town", 28, 24),
    GRID_CITY("Grid City", 30, 26),
    FORTIFIED_KEEP("Fortified Keep", 28, 26);

    val roomTypeTag: String get() = "TOWN_$name"

    companion object {
        fun fromRoomType(raw: String?): TownLayoutType? {
            if (raw.isNullOrBlank()) return null
            val clean = raw.trim().uppercase().removePrefix("TOWN_")
            return values().firstOrNull { it.name == clean }
        }

        fun infer(locationName: String, description: String = "", layoutType: String = ""): TownLayoutType {
            fromRoomType(layoutType)?.let { return it }
            val text = "$locationName $description".lowercase()
            return when {
                listOf("keep", "fort", "fortress", "citadel", "castle", "bastion", "outpost", "garrison", "stronghold").any { text.contains(it) } -> FORTIFIED_KEEP
                listOf("city", "metropolis", "capital", "district", "ward", "avenue", "guild", "port").any { text.contains(it) } -> GRID_CITY
                else -> FARMING_TOWN
            }
        }
    }
}

data class TownBuildingPlacement(
    val buildingId: String,
    val name: String,
    val floor0Template: RoomTemplateType,
    val upperTemplate: RoomTemplateType,
    val floorCount: Int,
    val rectX: Int,
    val rectY: Int,
    val rectW: Int,
    val rectH: Int,
    val doorPos: GridPos,
    val outsideDoorPos: GridPos,
    val windowPos: GridPos,
    val outsideWindowPos: GridPos
)

data class GeneratedTownBundle(
    val townMap: ActiveRoomMapState,
    val buildingFloors: List<ActiveRoomMapState>,
    val buildings: List<TownBuildingPlacement>
)

/**
 * Generates deterministic walkable town maps (`ROOM_TYPE = TOWN_*`) and multi-floor building interiors
 * linked bidirectionally by ASCII exits (`+` doors, `<`/`>` stairs, `:` exterior windows).
 */
object DndTownMapGenerator {

    private data class BuildingBlueprint(
        val idSuffix: String,
        val name: String,
        val floor0Template: RoomTemplateType,
        val upperTemplate: RoomTemplateType,
        val floorCount: Int,
        val rectX: Int,
        val rectY: Int,
        val rectW: Int,
        val rectH: Int,
        val doorPos: GridPos,
        val outsideDoorPos: GridPos,
        val windowPos: GridPos,
        val outsideWindowPos: GridPos,
        val doorOnTownSide: String = "SOUTH",
        val windowWallSide: String = "EAST"
    )

    fun isTownMapType(roomType: String?): Boolean =
        roomType?.trim()?.uppercase()?.startsWith("TOWN_") == true

    private val INTERIOR_NAME_REGEX = Regex(
        """\b(bedroom|quarters|office|study|tavern|inn|bar|saloon|shop|smithy|forge|apothecary|warehouse|cellar|alley|dungeon|crypt|cave|cavern|hall|room|cabin|vault|corridor|gallery|foyer|auditorium|backstage|kitchen|parlor|deck|house)\b""",
        RegexOption.IGNORE_CASE
    )
    private val SETTLEMENT_KEYWORD_REGEX = Regex(
        """\b(town|village|city|settlement|hamlet|keep|fort|fortress|citadel|castle|outpost|port|haven|crossroads|burg|shire|stead|crossing|hold|borough|metropolis|harbor|harbour)\b""",
        RegexOption.IGNORE_CASE
    )
    private val SETTLEMENT_DESC_CUE_REGEX = Regex(
        """\b(streets|lanes|cottages|villagers|townsfolk|citizens|shops|buildings|houses|market\s+square|town\s+square|village\s+green|docks|districts|wards)\b""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Heuristic distinguishing town/settlement locations from specific interior room locations.
     * Checks interior room keywords strictly against the location's [LocationEntity.name] (word-bounded)
     * so open-world towns whose descriptions mention having a tavern, smithy, or harbor still generate
     * full walkable town layouts with enterable buildings.
     */
    fun isSettlementOrTownLocation(location: LocationEntity?): Boolean {
        if (location == null) return false
        val layoutUp = location.layoutType.trim().uppercase()
        if (layoutUp.startsWith("TOWN_")) return true

        val name = location.name.trim()
        val desc = "${location.baseDescription} ${location.region}".trim()

        // Explicit sub-location inside a parent site or explicitly named single interior room
        if (location.parentId.isNotBlank() && !SETTLEMENT_KEYWORD_REGEX.containsMatchIn(name)) {
            return false
        }
        if (INTERIOR_NAME_REGEX.containsMatchIn(name) && !SETTLEMENT_KEYWORD_REGEX.containsMatchIn(name)) {
            return false
        }
        if (SETTLEMENT_KEYWORD_REGEX.containsMatchIn(name) || SETTLEMENT_KEYWORD_REGEX.containsMatchIn(desc)) {
            return true
        }
        if (location.parentId.isBlank() && SETTLEMENT_DESC_CUE_REGEX.containsMatchIn(desc)) {
            return true
        }
        if (RoomTemplateType.fromString(layoutUp) != null) return false
        return false
    }

    /**
     * Resolves an existing persisted town bundle or creates, links, and saves the walkable town map
     * plus every floor of every building in [RoomMapDao]. Hard-skips Debug #1–#4 one-shot campaigns.
     */
    suspend fun resolveOrCreateTownMaps(
        campaignId: String,
        settlementLocation: LocationEntity?,
        townTypeOverride: TownLayoutType? = null,
        storyRepository: StoryRepository,
        campaignDao: CampaignDao? = null,
        skin: CampaignSkin? = null,
        seedOverride: Long? = null
    ): ActiveRoomMapState? {
        val locations = storyRepository.getLocations(campaignId)
        val loc = settlementLocation ?: locations.firstOrNull { it.visited } ?: locations.firstOrNull()
        val locId = loc?.id ?: "${campaignId}_town"
        val townName = loc?.name?.ifBlank { "Town" } ?: "Town"
        val desc = loc?.baseDescription?.ifBlank { loc.region }.orEmpty()
        val townDescription = desc
        val townType = townTypeOverride ?: TownLayoutType.infer(townName, desc, loc?.layoutType.orEmpty())
        val townMapId = "town_${campaignId}_$locId"

        val presentNpcs = storyRepository.getNpcs(campaignId).filter {
            it.status == "ALIVE" &&
                (it.lastSeenLocationId == locId || (it.lastSeenLocationId.isBlank() && it.homeLocationId == locId))
        }

        val existing = storyRepository.getRoomMap(townMapId) ?: storyRepository.getRoomMapForLocationFloor(campaignId, locId, 0)
        if (existing != null && isTownMapType(existing.roomType)) {
            val loaded = ActiveRoomMapState.fromEntity(existing, townName)
            if (loaded != null) {
                val stNow = storyRepository.getState(campaignId)
                val flNow = runCatching { JSONObject(stNow?.flags.orEmpty()) }.getOrDefault(JSONObject())
                val npcsOnStreet = presentNpcs.filter { npc ->
                    val curMap = NpcRoutineEngine.getRoutineProfile(flNow, npc.id)?.currentMapId.orEmpty()
                    curMap.isBlank() || curMap == loaded.mapId
                }
                val syncedNpcs = syncNpcsOntoRoomGrid(loaded.grid, loaded.playerX, loaded.playerY, npcsOnStreet, loaded.npcs)
                val updated = loaded.copy(locationName = townName, npcs = syncedNpcs)
                if (syncedNpcs != loaded.npcs) {
                    storyRepository.saveRoomMap(updated.toEntity())
                }
                return updated
            }
        }

        val seed = seedOverride ?: DndRoomService.computeRoomSeed(campaignId, locId, 0, RoomTemplateType.MARKETPLACE) xor
            (townType.ordinal * 2654435761L)
        val bundle = generateTownBundle(
            campaignId = campaignId,
            settlementLocationId = locId,
            townName = townName,
            townType = townType,
            seed = seed,
            skin = skin,
            presentNpcs = emptyList(),
            townDescription = townDescription
        )

        storyRepository.saveRoomMap(bundle.townMap.toEntity())
        for (floorMap in bundle.buildingFloors) {
            storyRepository.saveRoomMap(floorMap.toEntity())
        }

        // Fill out the town with unique quick-pull proprietors & townsfolk (6-8 total residents, zero duplicates)
        val populatedTownNpcs = populateQuickPullTownNpcs(
            campaignId = campaignId,
            townLocationId = locId,
            townName = townName,
            bundle = bundle,
            existingTownNpcs = presentNpcs,
            seed = seed,
            storyRepository = storyRepository,
            campaignDao = campaignDao
        )

        // Assign each town NPC one unique role, house, workplace, hangout, and single authoritative currentMapId
        assignTownNpcRoutines(
            campaignId = campaignId,
            townLocationId = locId,
            bundle = bundle,
            presentNpcs = populatedTownNpcs,
            storyRepository = storyRepository
        )

        if (loc != null && loc.layoutNotes.isBlank()) {
            val bNames = bundle.buildings.joinToString(", ") { "${it.name} (${it.floorCount}F)" }
            storyRepository.saveLocation(
                loc.copy(layoutNotes = "${townType.label}: $bNames.")
            )
        }

        val refreshedTown = storyRepository.getRoomMap(townMapId)?.let { ActiveRoomMapState.fromEntity(it, townName) }
        return refreshedTown ?: bundle.townMap
    }

    private data class QuickPullRoleSpec(
        val role: String,
        val personality: String,
        val want: String,
        val voice: String,
        val matchBuildingPredicate: (TownBuildingPlacement) -> Boolean
    )

    /**
     * Deterministically fills an open-world town to 6-8 living persisted NPCs (one proprietor per
     * commercial/civic building plus guards and villagers) using [NameGenerator], guaranteeing
     * unique names, one role per NPC, and zero duplicates across the campaign.
     */
    private suspend fun populateQuickPullTownNpcs(
        campaignId: String,
        townLocationId: String,
        townName: String,
        bundle: GeneratedTownBundle,
        existingTownNpcs: List<NpcEntity>,
        seed: Long,
        storyRepository: StoryRepository,
        campaignDao: CampaignDao?
    ): List<NpcEntity> {
        val allCampaignNpcs = storyRepository.getNpcs(campaignId)
        val usedFullNames = allCampaignNpcs.map { it.name.trim().lowercase() }.toMutableSet()
        val usedSurnames = allCampaignNpcs.mapNotNull { it.name.trim().split(" ").lastOrNull()?.lowercase() }.toMutableSet()
        val existingRolesLower = existingTownNpcs.map { it.role.lowercase() }

        val buildStateJson = campaignDao?.getById(campaignId)?.buildState
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { JSONObject(it) }.getOrNull() }
        val namingStyle = buildStateJson?.optJSONObject("plan")?.optString("nameStyle").orEmpty()
            .ifBlank { buildStateJson?.optString("nameStyle").orEmpty() }
        val javaRand = java.util.Random(seed xor 0x51F15EEDL)
        val tradition = NameGenerator.selectTradition(namingStyle, javaRand)
        val fallbackTradition = NameGenerator.selectTradition("Norse", java.util.Random(seed + 19L))

        fun nextUniqueName(index: Int): String {
            val firsts = tradition.firstNames + fallbackTradition.firstNames
            val lasts = tradition.surnames + fallbackTradition.surnames
            for (attempt in 0 until firsts.size * 2) {
                val fn = firsts[(index * 3 + attempt) % firsts.size]
                val ln = lasts[(index * 5 + attempt * 2) % lasts.size]
                val full = "$fn $ln"
                if (full.lowercase() !in usedFullNames && ln.lowercase() !in usedSurnames) {
                    usedFullNames.add(full.lowercase())
                    usedSurnames.add(ln.lowercase())
                    return full
                }
            }
            for (attempt in 0 until 40) {
                val fn = firsts[(index + attempt) % firsts.size]
                val ln = lasts[(index * 2 + attempt) % lasts.size]
                val full = "$fn $ln"
                if (full.lowercase() !in usedFullNames) {
                    usedFullNames.add(full.lowercase())
                    return full
                }
            }
            return "Townsfolk ${allCampaignNpcs.size + index + 1}"
        }

        val roleQueue = mutableListOf<QuickPullRoleSpec>()
        for (b in bundle.buildings) {
            val bLow = b.name.lowercase()
            when {
                b.floor0Template == RoomTemplateType.TAVERN_COMMON || bLow.contains("tavern") || bLow.contains("mess") -> {
                    if (existingRolesLower.none { it.contains("barkeep") || it.contains("innkeep") || it.contains("tavern") }) {
                        roleQueue.add(
                            QuickPullRoleSpec(
                                role = "Tavern Keeper",
                                personality = "Warm, observant, and quick with a dry joke.",
                                want = "Keep the taproom lively and the regulars out of trouble.",
                                voice = "Easygoing, plainspoken, and gossipy.",
                                matchBuildingPredicate = { it.buildingId == b.buildingId }
                            )
                        )
                    }
                }
                b.floor0Template == RoomTemplateType.SHOP_FLOOR || bLow.contains("smith") || bLow.contains("armory") -> {
                    if (existingRolesLower.none { it.contains("smith") || it.contains("armorer") || it.contains("shop") }) {
                        roleQueue.add(
                            QuickPullRoleSpec(
                                role = if (bLow.contains("armory")) "Armory Merchant" else "Blacksmith",
                                personality = "Sturdy, blunt, and proud of honest steel.",
                                want = "Turn out sturdy gear and keep coal in the forge.",
                                voice = "Short sentences, practical and gruff.",
                                matchBuildingPredicate = { it.buildingId == b.buildingId }
                            )
                        )
                    }
                }
                b.floor0Template == RoomTemplateType.MARKETPLACE || b.floor0Template == RoomTemplateType.WAREHOUSE -> {
                    if (existingRolesLower.none { it.contains("merchant") || it.contains("trader") || it.contains("granary") || it.contains("store") }) {
                        roleQueue.add(
                            QuickPullRoleSpec(
                                role = "Provision Merchant",
                                personality = "Alert, fair-minded, and always tallying crates.",
                                want = "Keep supplies flowing through $townName.",
                                voice = "Brisk, numbers-minded, and polite.",
                                matchBuildingPredicate = { it.buildingId == b.buildingId }
                            )
                        )
                    }
                }
                b.floor0Template == RoomTemplateType.OFFICE || b.floor0Template == RoomTemplateType.GREAT_HALL -> {
                    if (existingRolesLower.none { it.contains("elder") || it.contains("magistrate") || it.contains("mayor") || it.contains("steward") }) {
                        roleQueue.add(
                            QuickPullRoleSpec(
                                role = "Town Steward",
                                personality = "Measured, tired, and fiercely protective of the town.",
                                want = "Maintain order and keep $townName safe.",
                                voice = "Formal but grounded.",
                                matchBuildingPredicate = { it.buildingId == b.buildingId }
                            )
                        )
                    }
                }
            }
        }

        // Add ambient street/resident roles until we reach 6-8 total living residents in this town
        val ambientRoles = listOf(
            QuickPullRoleSpec("Town Guard", "Watchful, steady, and polite unless crossed.", "Keep the gates and lanes peaceful.", "Clipped and alert.") { false },
            QuickPullRoleSpec("Local Farmer", "Weathered, friendly, and quick to talk about the weather.", "Bring in a good harvest and trade at the square.", "Warm and unhurried.") { false },
            QuickPullRoleSpec("Millwright", "Clever with tools, sawdust on their sleeves, curious about travelers.", "Repair carts and millstones around town.", "Terse, curious, and hands-on.") { false },
            QuickPullRoleSpec("Village Herbalist", "Quiet, sharp-eyed, smelling of dried sage.", "Gather remedies and look after neighbors.", "Soft-spoken and observant.") { false }
        )
        val targetTotal = (bundle.buildings.size + 2).coerceIn(6, 8)
        for (amb in ambientRoles) {
            if (existingTownNpcs.size + roleQueue.size >= targetTotal) break
            if (existingRolesLower.none { it.contains(amb.role.lowercase().substringAfterLast(" ")) }) {
                roleQueue.add(amb)
            }
        }

        if (roleQueue.isEmpty()) return existingTownNpcs

        val created = ArrayList<NpcEntity>(roleQueue.size)
        val state = storyRepository.getState(campaignId)
        val flagsObj = runCatching { JSONObject(state?.flags.orEmpty()) }.getOrDefault(JSONObject())
        var nextRosterNum = (allCampaignNpcs.mapNotNull {
            it.rosterId.removePrefix("N").removePrefix("n").toIntOrNull()
        }.maxOrNull() ?: allCampaignNpcs.size) + 1

        roleQueue.forEachIndexed { idx, spec ->
            val fullName = nextUniqueName(idx)
            val rosterId = "N${nextRosterNum++}"
            val npcId = "${campaignId}_town_${townLocationId.takeLast(8)}_$rosterId"
            val first = fullName.substringBefore(" ").trim()
            val aliasesJson = if (first.length >= 3) org.json.JSONArray().put(first).toString() else "[]"
            val npc = NpcEntity(
                id = npcId,
                campaignId = campaignId,
                rosterId = rosterId,
                name = fullName,
                aliases = aliasesJson,
                homeLocationId = townLocationId,
                lastSeenLocationId = townLocationId,
                metState = "UNKNOWN",
                attitude = 0,
                status = "ALIVE",
                role = spec.role,
                personality = spec.personality,
                motivation = spec.want
            )
            storyRepository.saveNpc(npc)
            NestedFlagsCodec.setNpcProfile(
                flagsObj,
                npcId,
                NpcCharacterProfile(
                    publicRole = spec.role,
                    publicWant = spec.want,
                    publicPersonality = spec.personality,
                    voice = spec.voice
                )
            )
            created.add(npc)
        }
        val combinedTownNpcs = existingTownNpcs + created
        // Seed baseline isolated subjective memory for each town NPC (own town + 2 neighbors; stranger to player until met)
        for (townNpc in combinedTownNpcs) {
            if (NestedFlagsCodec.getNpcMemory(flagsObj, townNpc.id).isEmpty()) {
                val neighbors = combinedTownNpcs
                    .filter { it.id != townNpc.id }
                    .take(2)
                    .map { it.name to "${it.role.ifBlank { "local resident" }} in $townName" }
                NestedFlagsCodec.setNpcMemory(
                    flagsObj,
                    townNpc.id,
                    NpcMemoryEngine.buildBaselineMemoryForNpc(
                        npc = townNpc,
                        homeLocationName = townName,
                        homeLocationImpression = "Your home settlement where you work as ${townNpc.role.ifBlank { "a local resident" }}.",
                        coworkerSummaries = neighbors,
                        knowsPlayerAtStart = false
                    )
                )
            }
        }
        if (state != null) {
            storyRepository.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))
        }
        return combinedTownNpcs
    }

    /**
     * Binds each living town NPC to a residential house (`homeMapId`), optional workplace (`workMapId`),
     * evening leisure spot (`leisureMapId`), and single authoritative `currentMapId` inside [bundle],
     * then places each NPC token strictly on their single `currentMapId` (zero duplicates).
     */
    private suspend fun assignTownNpcRoutines(
        campaignId: String,
        townLocationId: String,
        bundle: GeneratedTownBundle,
        presentNpcs: List<NpcEntity>,
        storyRepository: StoryRepository
    ) {
        if (presentNpcs.isEmpty() || bundle.buildings.isEmpty()) return
        val state = storyRepository.getState(campaignId) ?: return
        val floor0ByBuilding = bundle.buildings.associate { b ->
            b.buildingId to "${b.buildingId}_f0"
        }
        val homeCandidates = bundle.buildings.filter {
            it.floor0Template == RoomTemplateType.BEDROOM ||
                it.floor0Template == RoomTemplateType.OFFICE ||
                it.name.contains("Cottage", ignoreCase = true) ||
                it.name.contains("House", ignoreCase = true) ||
                it.name.contains("Townhouse", ignoreCase = true) ||
                it.name.contains("Barracks", ignoreCase = true) ||
                it.name.contains("Mess", ignoreCase = true)
        }.mapNotNull { b ->
            if (b.floorCount > 1) "${b.buildingId}_f1" else floor0ByBuilding[b.buildingId]
        }.ifEmpty { listOf(bundle.townMap.mapId) }

        val tavernMapId = bundle.buildings.firstOrNull {
            it.floor0Template == RoomTemplateType.TAVERN_COMMON || it.name.contains("Tavern", ignoreCase = true)
        }?.let { floor0ByBuilding[it.buildingId] } ?: bundle.townMap.mapId

        val shopMapId = bundle.buildings.firstOrNull {
            it.floor0Template == RoomTemplateType.SHOP_FLOOR || it.floor0Template == RoomTemplateType.MARKETPLACE
        }?.let { floor0ByBuilding[it.buildingId] } ?: bundle.townMap.mapId

        val warehouseMapId = bundle.buildings.firstOrNull {
            it.floor0Template == RoomTemplateType.WAREHOUSE
        }?.let { floor0ByBuilding[it.buildingId] } ?: bundle.townMap.mapId

        val officeMapId = bundle.buildings.firstOrNull {
            it.floor0Template == RoomTemplateType.OFFICE || it.floor0Template == RoomTemplateType.GREAT_HALL
        }?.let { floor0ByBuilding[it.buildingId] } ?: bundle.townMap.mapId

        val npcsByTargetMap = HashMap<String, MutableList<NpcEntity>>()
        presentNpcs.forEachIndexed { idx, npc ->
            val roleLow = npc.role.lowercase()
            val homeMap = homeCandidates[idx % homeCandidates.size]
            val hasFixedJob = roleLow.isNotBlank() && !roleLow.contains("wanderer") && !roleLow.contains("retiree")
            val workMap = when {
                !hasFixedJob -> homeMap
                roleLow.contains("smith") || roleLow.contains("forge") || roleLow.contains("armory") || roleLow.contains("armorer") -> shopMapId
                roleLow.contains("barkeep") || roleLow.contains("inn") || roleLow.contains("tavern") || roleLow.contains("cook") -> tavernMapId
                roleLow.contains("merchant") || roleLow.contains("trader") || roleLow.contains("store") || roleLow.contains("granary") || roleLow.contains("provision") -> warehouseMapId
                roleLow.contains("elder") || roleLow.contains("mayor") || roleLow.contains("magistrate") || roleLow.contains("steward") || roleLow.contains("lord") -> officeMapId
                roleLow.contains("guard") || roleLow.contains("farmer") || roleLow.contains("watch") || roleLow.contains("millwright") || roleLow.contains("herbalist") -> bundle.townMap.mapId
                idx % 2 == 0 -> shopMapId
                else -> bundle.townMap.mapId
            }
            val leisureMap = if (idx % 2 == 0) tavernMapId else bundle.townMap.mapId

            val draftProfile = NpcRoutineProfile(
                npcId = npc.id,
                homeLocationId = townLocationId,
                workLocationId = townLocationId,
                leisureLocationId = townLocationId,
                homeMapId = homeMap,
                workMapId = if (hasFixedJob) workMap else homeMap,
                leisureMapId = leisureMap
            )
            val snap = NpcRoutineEngine.evaluateNpcActivityAtMinute(
                npcId = npc.id,
                minuteOfDay = state.minuteOfDay,
                profile = draftProfile,
                scheduleSlots = emptyList(),
                goalOverride = null
            )
            val initialMapId = snap.targetMapId.ifBlank { bundle.townMap.mapId }

            NpcRoutineEngine.ensureNpcDailyRoutine(
                storyRepository = storyRepository,
                campaignId = campaignId,
                npc = npc.copy(homeLocationId = npc.homeLocationId.ifBlank { townLocationId }),
                workLocationId = townLocationId,
                leisureLocationId = townLocationId,
                homeMapId = homeMap,
                workMapId = workMap,
                leisureMapId = leisureMap,
                hasFixedJob = hasFixedJob,
                currentMapId = initialMapId
            )
            npcsByTargetMap.getOrPut(initialMapId) { mutableListOf() }.add(npc)
        }

        // Sync NPC tokens onto the town street and each building floor strictly by their single currentMapId
        val allMaps = listOf(bundle.townMap) + bundle.buildingFloors
        for (m in allMaps) {
            val scheduledHere = npcsByTargetMap[m.mapId].orEmpty()
            val synced = syncNpcsOntoRoomGrid(m.grid, m.playerX, m.playerY, scheduledHere, emptyList())
            if (synced != m.npcs) {
                storyRepository.saveRoomMap(m.copy(npcs = synced).toEntity())
            }
        }
    }

    /**
     * Generates a complete deterministic walkable town + multi-floor linked building interiors.
     */
    fun generateTownBundle(
        campaignId: String,
        settlementLocationId: String,
        townName: String,
        townType: TownLayoutType,
        seed: Long = 1337L,
        skin: CampaignSkin? = null,
        width: Int = townType.defaultWidth,
        height: Int = townType.defaultHeight,
        presentNpcs: List<NpcEntity> = emptyList(),
        townDescription: String = ""
    ): GeneratedTownBundle {
        val w = width.coerceIn(22, BattleMap.MAX_GRID_DIM)
        val h = height.coerceIn(20, BattleMap.MAX_GRID_DIM)
        val tiles = Array(h) { CharArray(w) { TileType.FLOOR.glyph } }
        val townMapId = "town_${campaignId}_$settlementLocationId"
        val townObjects = mutableListOf<FurnitureObject>()

        var blueprints: List<BuildingBlueprint>
        val spawnPos: GridPos

        when (townType) {
            TownLayoutType.FARMING_TOWN -> {
                spawnPos = GridPos(14, 12)
                // Fenced crop plots (~ plowed dirt with = timber fence lines) around town outskirts
                fun stampCropPlot(x1: Int, y1: Int, x2: Int, y2: Int, fenceRow: Int, gateX: Int) {
                    for (y in y1..y2) {
                        for (x in x1..x2) {
                            if (x in 0 until w && y in 0 until h) {
                                tiles[y][x] = TileType.DIFFICULT.glyph
                            }
                        }
                    }
                    if (fenceRow in 0 until h) {
                        for (x in x1..x2) {
                            if (x != gateX && x in 0 until w) {
                                tiles[fenceRow][x] = TileType.COVER.glyph
                            }
                        }
                    }
                }
                val cropRand = Random(seed xor 0x0C20BEEFL)
                fun seededGate(x1: Int, x2: Int): Int =
                    ((x1 + x2) / 2 + cropRand.nextInt(-1, 2)).coerceIn(x1 + 1, x2 - 1)
                val tlX2 = 4 + cropRand.nextInt(0, 3)
                val tlY2 = 3 + cropRand.nextInt(0, 2)
                stampCropPlot(1, 1, tlX2, tlY2, fenceRow = tlY2, gateX = seededGate(1, tlX2))
                val trX1 = w - 2 - (3 + cropRand.nextInt(0, 3))
                val trY2 = 3 + cropRand.nextInt(0, 2)
                stampCropPlot(trX1, 1, w - 2, trY2, fenceRow = trY2, gateX = seededGate(trX1, w - 2))
                val blX2 = 4 + cropRand.nextInt(0, 3)
                val blY1 = h - 2 - (2 + cropRand.nextInt(0, 2))
                stampCropPlot(1, blY1, blX2, h - 2, fenceRow = blY1, gateX = seededGate(1, blX2))
                val brX1 = w - 2 - (3 + cropRand.nextInt(0, 3))
                val brY1 = h - 2 - (2 + cropRand.nextInt(0, 2))
                stampCropPlot(brX1, brY1, w - 2, h - 2, fenceRow = brY1, gateX = seededGate(brX1, w - 2))

                // Twisty dirt lane & village well/stalls in the green
                townObjects.add(
                    FurnitureObject.table(
                        id = "${townMapId}_green_stall",
                        name = "Village Market Cart",
                        gridX = 10 + cropRand.nextInt(0, 3),
                        gridY = 10 + cropRand.nextInt(0, 2),
                        horizontal = true
                    ).copy(asciiTag = "stl", catalogId = "market_stall")
                )

                blueprints = listOf(
                    BuildingBlueprint(
                        idSuffix = "tavern",
                        name = "Village Tavern",
                        floor0Template = RoomTemplateType.TAVERN_COMMON,
                        upperTemplate = RoomTemplateType.BEDROOM,
                        floorCount = 2,
                        rectX = 8, rectY = 2, rectW = 6, rectH = 5,
                        doorPos = GridPos(11, 6), outsideDoorPos = GridPos(11, 7),
                        windowPos = GridPos(13, 4), outsideWindowPos = GridPos(14, 4),
                        windowWallSide = "EAST"
                    ),
                    BuildingBlueprint(
                        idSuffix = "smithy",
                        name = "Village Smithy",
                        floor0Template = RoomTemplateType.SHOP_FLOOR,
                        upperTemplate = RoomTemplateType.BEDROOM,
                        floorCount = 1,
                        rectX = 16, rectY = 5, rectW = 6, rectH = 5,
                        doorPos = GridPos(16, 7), outsideDoorPos = GridPos(15, 7),
                        windowPos = GridPos(19, 9), outsideWindowPos = GridPos(19, 10),
                        windowWallSide = "SOUTH"
                    ),
                    BuildingBlueprint(
                        idSuffix = "elder",
                        name = "Elder's Cottage",
                        floor0Template = RoomTemplateType.OFFICE,
                        upperTemplate = RoomTemplateType.BEDROOM,
                        floorCount = 2,
                        rectX = 3, rectY = 12, rectW = 6, rectH = 5,
                        doorPos = GridPos(6, 12), outsideDoorPos = GridPos(6, 11),
                        windowPos = GridPos(8, 14), outsideWindowPos = GridPos(9, 14),
                        windowWallSide = "EAST"
                    ),
                    BuildingBlueprint(
                        idSuffix = "granary",
                        name = "Granary Store",
                        floor0Template = RoomTemplateType.WAREHOUSE,
                        upperTemplate = RoomTemplateType.WAREHOUSE,
                        floorCount = 1,
                        rectX = 18, rectY = 14, rectW = 6, rectH = 5,
                        doorPos = GridPos(21, 14), outsideDoorPos = GridPos(21, 13),
                        windowPos = GridPos(18, 16), outsideWindowPos = GridPos(17, 16),
                        windowWallSide = "WEST"
                    ),
                    BuildingBlueprint(
                        idSuffix = "cottage_south",
                        name = "Millwright's Cottage",
                        floor0Template = RoomTemplateType.BEDROOM,
                        upperTemplate = RoomTemplateType.BEDROOM,
                        floorCount = 1,
                        rectX = 10, rectY = 17, rectW = 6, rectH = 5,
                        doorPos = GridPos(13, 17), outsideDoorPos = GridPos(13, 16),
                        windowPos = GridPos(15, 19), outsideWindowPos = GridPos(16, 19),
                        windowWallSide = "EAST"
                    )
                )
            }

            TownLayoutType.GRID_CITY -> {
                spawnPos = GridPos(14, 12)
                // Orthogonal Manhattan city blocks separated by straight avenues & narrow 1-tile alleys:
                // Cross-streets at y=1..2, y=11..13, y=22..24; Avenues at x=1..2, x=14..15, x=27..28; Alleys at x=8 and x=21.
                blueprints = listOf(
                    BuildingBlueprint(
                        idSuffix = "market",
                        name = "Market Exchange",
                        floor0Template = RoomTemplateType.MARKETPLACE,
                        upperTemplate = RoomTemplateType.WAREHOUSE,
                        floorCount = 1,
                        rectX = 3, rectY = 4, rectW = 5, rectH = 6,
                        doorPos = GridPos(5, 9), outsideDoorPos = GridPos(5, 10),
                        windowPos = GridPos(7, 6), outsideWindowPos = GridPos(8, 6),
                        windowWallSide = "EAST"
                    ),
                    BuildingBlueprint(
                        idSuffix = "tavern",
                        name = "Crown & Flagon Tavern",
                        floor0Template = RoomTemplateType.TAVERN_COMMON,
                        upperTemplate = RoomTemplateType.BEDROOM,
                        floorCount = 2,
                        rectX = 9, rectY = 4, rectW = 5, rectH = 6,
                        doorPos = GridPos(11, 9), outsideDoorPos = GridPos(11, 10),
                        windowPos = GridPos(13, 6), outsideWindowPos = GridPos(14, 6),
                        windowWallSide = "EAST"
                    ),
                    BuildingBlueprint(
                        idSuffix = "guild",
                        name = "Magistrate Office",
                        floor0Template = RoomTemplateType.OFFICE,
                        upperTemplate = RoomTemplateType.BEDROOM,
                        floorCount = 2,
                        rectX = 16, rectY = 4, rectW = 5, rectH = 6,
                        doorPos = GridPos(18, 9), outsideDoorPos = GridPos(18, 10),
                        windowPos = GridPos(16, 6), outsideWindowPos = GridPos(15, 6),
                        windowWallSide = "WEST"
                    ),
                    BuildingBlueprint(
                        idSuffix = "armory",
                        name = "Gilded Armory",
                        floor0Template = RoomTemplateType.SHOP_FLOOR,
                        upperTemplate = RoomTemplateType.OFFICE,
                        floorCount = 2,
                        rectX = 22, rectY = 4, rectW = 5, rectH = 6,
                        doorPos = GridPos(24, 9), outsideDoorPos = GridPos(24, 10),
                        windowPos = GridPos(22, 6), outsideWindowPos = GridPos(21, 6),
                        windowWallSide = "WEST"
                    ),
                    BuildingBlueprint(
                        idSuffix = "warehouse",
                        name = "Supply Warehouse",
                        floor0Template = RoomTemplateType.WAREHOUSE,
                        upperTemplate = RoomTemplateType.WAREHOUSE,
                        floorCount = 1,
                        rectX = 4, rectY = 15, rectW = 8, rectH = 6,
                        doorPos = GridPos(8, 15), outsideDoorPos = GridPos(8, 14),
                        windowPos = GridPos(11, 18), outsideWindowPos = GridPos(12, 18),
                        windowWallSide = "EAST"
                    ),
                    BuildingBlueprint(
                        idSuffix = "townhouse",
                        name = "Merchant Townhouse",
                        floor0Template = RoomTemplateType.GREAT_HALL,
                        upperTemplate = RoomTemplateType.BEDROOM,
                        floorCount = 2,
                        rectX = 17, rectY = 15, rectW = 8, rectH = 6,
                        doorPos = GridPos(21, 15), outsideDoorPos = GridPos(21, 14),
                        windowPos = GridPos(17, 18), outsideWindowPos = GridPos(16, 18),
                        windowWallSide = "WEST"
                    )
                )
            }

            TownLayoutType.FORTIFIED_KEEP -> {
                spawnPos = GridPos(14, h - 3)
                // Thick stone outer curtain wall (#) on x=1, x=w-2, y=1, y=h-2
                for (x in 1 until w - 1) {
                    tiles[1][x] = TileType.WALL.glyph
                    tiles[h - 2][x] = TileType.WALL.glyph
                }
                for (y in 1 until h - 1) {
                    tiles[y][1] = TileType.WALL.glyph
                    tiles[y][w - 2] = TileType.WALL.glyph
                }
                // Open 2-tile South Gatehouse so approach road & interior courtyard are connected
                val gateX1 = (w / 2 - 1).coerceIn(2, w - 4)
                val gateX2 = gateX1 + 1
                tiles[h - 2][gateX1] = TileType.FLOOR.glyph
                tiles[h - 2][gateX2] = TileType.FLOOR.glyph

                // Raised battlement cover (=) hugging the inside of the North, West, and East walls
                for (x in 3 until w - 3) {
                    tiles[2][x] = TileType.COVER.glyph
                }
                for (y in 3 until h - 3) {
                    tiles[y][2] = TileType.COVER.glyph
                    tiles[y][w - 3] = TileType.COVER.glyph
                }

                blueprints = listOf(
                    BuildingBlueprint(
                        idSuffix = "citadel",
                        name = "Central Keep",
                        floor0Template = RoomTemplateType.GREAT_HALL,
                        upperTemplate = RoomTemplateType.OFFICE,
                        floorCount = 2,
                        rectX = 10, rectY = 5, rectW = 8, rectH = 5,
                        doorPos = GridPos(14, 9), outsideDoorPos = GridPos(14, 10),
                        windowPos = GridPos(17, 7), outsideWindowPos = GridPos(18, 7),
                        windowWallSide = "EAST"
                    ),
                    BuildingBlueprint(
                        idSuffix = "barracks",
                        name = "Garrison Mess",
                        floor0Template = RoomTemplateType.TAVERN_COMMON,
                        upperTemplate = RoomTemplateType.BEDROOM,
                        floorCount = 2,
                        rectX = 4, rectY = 12, rectW = 6, rectH = 5,
                        doorPos = GridPos(9, 14), outsideDoorPos = GridPos(10, 14),
                        windowPos = GridPos(6, 16), outsideWindowPos = GridPos(6, 17),
                        windowWallSide = "SOUTH"
                    ),
                    BuildingBlueprint(
                        idSuffix = "armory",
                        name = "Keep Armory",
                        floor0Template = RoomTemplateType.SHOP_FLOOR,
                        upperTemplate = RoomTemplateType.OFFICE,
                        floorCount = 1,
                        rectX = 18, rectY = 12, rectW = 6, rectH = 5,
                        doorPos = GridPos(18, 14), outsideDoorPos = GridPos(17, 14),
                        windowPos = GridPos(21, 16), outsideWindowPos = GridPos(21, 17),
                        windowWallSide = "SOUTH"
                    ),
                    BuildingBlueprint(
                        idSuffix = "stores",
                        name = "Provision Store",
                        floor0Template = RoomTemplateType.WAREHOUSE,
                        upperTemplate = RoomTemplateType.WAREHOUSE,
                        floorCount = 1,
                        rectX = 4, rectY = 18, rectW = 6, rectH = 4,
                        doorPos = GridPos(6, 18), outsideDoorPos = GridPos(6, 17),
                        windowPos = GridPos(9, 20), outsideWindowPos = GridPos(10, 20),
                        windowWallSide = "EAST"
                    )
                )
            }
        }

        // Generate a unique seeded layout for this settlement while keeping the three base styles.
        // The fixed blueprints above remain as a safe fallback if random placement cannot fit.
        val fallbackBlueprints = blueprints
        blueprints = buildUniqueTownBlueprints(
            townType = townType,
            townName = townName,
            townDescription = townDescription,
            townMapId = townMapId,
            w = w,
            h = h,
            seed = seed,
            tiles = tiles,
            spawnPos = spawnPos,
            townObjects = townObjects
        ) ?: fallbackBlueprints

        val townExits = ArrayList<MapExit>()
        val allBuildingFloors = ArrayList<ActiveRoomMapState>()
        val placedBuildings = ArrayList<TownBuildingPlacement>()

        // Stamp each building onto town tiles, carve outside landing tiles, and build linked interior floors
        blueprints.forEachIndexed { bIdx, bp ->
            // Stamp solid exterior building footprint onto town grid (# walls on perimeter of building box)
            for (y in bp.rectY until (bp.rectY + bp.rectH)) {
                for (x in bp.rectX until (bp.rectX + bp.rectW)) {
                    if (x in 0 until w && y in 0 until h) {
                        tiles[y][x] = TileType.WALL.glyph
                    }
                }
            }
            // Town door tile (+) & its outside street landing must be passable
            tiles[bp.doorPos.y][bp.doorPos.x] = TileType.FLOOR.glyph
            tiles[bp.outsideDoorPos.y][bp.outsideDoorPos.x] = TileType.FLOOR.glyph
            // Exterior window sits on building wall (#), while its outside street landing is guaranteed clear floor (.)
            tiles[bp.windowPos.y][bp.windowPos.x] = TileType.WALL.glyph
            tiles[bp.outsideWindowPos.y][bp.outsideWindowPos.x] = TileType.FLOOR.glyph

            val buildingSeedBase = seed xor ((bIdx + 1) * 1000003L)
            val floorIds = (0 until bp.floorCount).map { f -> "bldg_${campaignId}_${bp.idSuffix}_f$f" }

            val floorSizes = (0 until bp.floorCount).map { f ->
                val tmpl = if (f == 0) bp.floor0Template else bp.upperTemplate
                tmpl.defaultWidth to tmpl.defaultHeight
            }

            val generatedFloors = ArrayList<ActiveRoomMapState>(bp.floorCount)
            for (fIdx in 0 until bp.floorCount) {
                val floorTmpl = if (fIdx == 0) bp.floor0Template else bp.upperTemplate
                val (rw, rh) = floorSizes[fIdx]
                val stairsX = rw - 2
                val stairsY = 2

                val floorExits = ArrayList<MapExit>()
                // Stairs linking adjacent floors two-way (< Up / > Down) using exact destination coordinates
                if (fIdx > 0) {
                    val (prevW, _) = floorSizes[fIdx - 1]
                    floorExits.add(
                        MapExit(
                            id = "${floorIds[fIdx]}_stairs_dn",
                            kind = MapExitKind.STAIRS_DOWN,
                            x = stairsX,
                            y = stairsY,
                            label = "Stairs Down to Floor $fIdx",
                            destLocationId = settlementLocationId,
                            destMapId = floorIds[fIdx - 1],
                            destX = prevW - 2,
                            destY = 2,
                            sourceFloorIndex = fIdx
                        )
                    )
                }
                if (fIdx + 1 < bp.floorCount) {
                    val (nextW, _) = floorSizes[fIdx + 1]
                    floorExits.add(
                        MapExit(
                            id = "${floorIds[fIdx]}_stairs_up",
                            kind = MapExitKind.STAIRS_UP,
                            x = stairsX,
                            y = stairsY,
                            label = "Stairs Up to Floor ${fIdx + 2}",
                            destLocationId = settlementLocationId,
                            destMapId = floorIds[fIdx + 1],
                            destX = nextW - 2,
                            destY = 2,
                            sourceFloorIndex = fIdx
                        )
                    )
                }

                // Exterior window exit (:) landing OUTSIDE the building on the walkable town street!
                val (winX, winY) = when (bp.windowWallSide) {
                    "WEST" -> 0 to (rh / 2)
                    "NORTH" -> (rw / 2) to 0
                    "SOUTH" -> (rw / 2).coerceAtMost(rw - 3) to (rh - 1)
                    else -> (rw - 1) to (rh / 2)
                }
                floorExits.add(
                    MapExit(
                        id = "${floorIds[fIdx]}_win",
                        kind = MapExitKind.WINDOW,
                        x = winX,
                        y = winY,
                        label = "${bp.name} Window (to $townName)",
                        destLocationId = settlementLocationId,
                        destMapId = townMapId,
                        destX = bp.outsideWindowPos.x,
                        destY = bp.outsideWindowPos.y,
                        sourceFloorIndex = fIdx
                    )
                )

                val doorOverrides = if (fIdx == 0) {
                    listOf(
                        GridPos(rw / 2, rh - 1) to MapExit(
                            id = "${floorIds[0]}_street_door",
                            kind = MapExitKind.DOOR,
                            x = rw / 2,
                            y = rh - 1,
                            label = "Exit to $townName",
                            destLocationId = settlementLocationId,
                            destMapId = townMapId,
                            destX = bp.outsideDoorPos.x,
                            destY = bp.outsideDoorPos.y,
                            sourceFloorIndex = 0
                        )
                    )
                } else {
                    emptyList()
                }

                val roomMap = DndRoomService.generateRoomLayout(
                    mapId = floorIds[fIdx],
                    campaignId = campaignId,
                    locationId = settlementLocationId,
                    locationName = if (bp.floorCount > 1) "${bp.name} (Fl.${fIdx + 1})" else bp.name,
                    floorIndex = fIdx,
                    roomType = floorTmpl,
                    width = rw,
                    height = rh,
                    seed = buildingSeedBase + fIdx * 97L,
                    skin = skin,
                    connectedDestinations = if (fIdx == 0) listOf(settlementLocationId to townName) else emptyList(),
                    extraExits = floorExits,
                    doorOverridePositions = doorOverrides.ifEmpty { null }
                ).let { m ->
                    // Ensure upper-floor spawn sits right by the down stairs
                    if (fIdx > 0) m.copy(playerX = stairsX, playerY = stairsY) else m
                }
                generatedFloors.add(roomMap)
            }

            allBuildingFloors.addAll(generatedFloors)

            // Exterior DOOR exit on the town map entering Floor 0 of this building (1-to-1 paired with street door)
            val floor0 = generatedFloors.first()
            val floor0StreetDoor = floor0.exits.firstOrNull { it.destMapId == townMapId && it.kind == MapExitKind.DOOR }
            val insideDoorX = floor0StreetDoor?.x ?: (floor0.grid.width / 2)
            val insideDoorY = ((floor0StreetDoor?.y ?: (floor0.grid.height - 1)) - 1).coerceIn(1, floor0.grid.height - 2)
            townExits.add(
                MapExit(
                    id = "town_door_${bp.idSuffix}",
                    kind = MapExitKind.DOOR,
                    x = bp.doorPos.x,
                    y = bp.doorPos.y,
                    label = bp.name,
                    destLocationId = settlementLocationId,
                    destMapId = floor0.mapId,
                    destX = insideDoorX,
                    destY = insideDoorY,
                    sourceFloorIndex = 0
                )
            )
            // Ground-floor WINDOW marker on the town wall
            val floor0Win = floor0.exits.firstOrNull { it.kind == MapExitKind.WINDOW }
            val insideWinX = if (floor0Win != null) when {
                floor0Win.x == 0 -> 1
                floor0Win.x >= floor0.grid.width - 1 -> floor0.grid.width - 2
                else -> floor0Win.x
            } else floor0.playerX
            val insideWinY = if (floor0Win != null) when {
                floor0Win.y == 0 -> 1
                floor0Win.y >= floor0.grid.height - 1 -> floor0.grid.height - 2
                else -> floor0Win.y
            } else floor0.playerY
            townExits.add(
                MapExit(
                    id = "town_win_${bp.idSuffix}",
                    kind = MapExitKind.WINDOW,
                    x = bp.windowPos.x,
                    y = bp.windowPos.y,
                    label = "${bp.name} Window",
                    destLocationId = settlementLocationId,
                    destMapId = floor0.mapId,
                    destX = insideWinX,
                    destY = insideWinY,
                    sourceFloorIndex = 0
                )
            )

            placedBuildings.add(
                TownBuildingPlacement(
                    buildingId = "bldg_${campaignId}_${bp.idSuffix}",
                    name = bp.name,
                    floor0Template = bp.floor0Template,
                    upperTemplate = bp.upperTemplate,
                    floorCount = bp.floorCount,
                    rectX = bp.rectX,
                    rectY = bp.rectY,
                    rectW = bp.rectW,
                    rectH = bp.rectH,
                    doorPos = bp.doorPos,
                    outsideDoorPos = bp.outsideDoorPos,
                    windowPos = bp.windowPos,
                    outsideWindowPos = bp.outsideWindowPos
                )
            )
        }

        tiles[spawnPos.y][spawnPos.x] = TileType.FLOOR.glyph
        val townGrid = BattleGrid(
            width = w,
            height = h,
            rows = tiles.map { String(it) },
            locationName = townName,
            feetPerSquare = 10,
            objects = townObjects
        )
        val townNpcs = syncNpcsOntoRoomGrid(
            grid = townGrid,
            playerX = spawnPos.x,
            playerY = spawnPos.y,
            presentEntities = presentNpcs,
            existingTokens = emptyList()
        )
        val townMap = ActiveRoomMapState(
            mapId = townMapId,
            campaignId = campaignId,
            locationId = settlementLocationId,
            locationName = townName,
            floorIndex = 0,
            roomType = townType.roomTypeTag,
            seed = seed,
            grid = townGrid,
            playerX = spawnPos.x,
            playerY = spawnPos.y,
            playerElevatedObjectId = "",
            npcs = townNpcs,
            exits = townExits
        )

        return GeneratedTownBundle(
            townMap = townMap,
            buildingFloors = allBuildingFloors,
            buildings = placedBuildings
        )
    }

    private data class TownBuildSpec(
        val suffix: String,
        val name: String,
        val floor0: RoomTemplateType,
        val upper: RoomTemplateType,
        val floorCount: Int,
        val minW: Int = 5,
        val maxW: Int = 7,
        val minH: Int = 4,
        val maxH: Int = 6
    )

    private fun buildTownBuildSpecs(
        townType: TownLayoutType,
        townName: String,
        townDescription: String,
        rand: Random
    ): List<TownBuildSpec> {
        val usedNames = HashSet<String>()
        fun pickName(pool: List<String>): String {
            for (attempt in pool.indices) {
                val candidate = pool[(rand.nextInt(pool.size) + attempt) % pool.size]
                if (usedNames.add(candidate.lowercase())) return candidate
            }
            val base = pool.first()
            var n = 2
            while (!usedNames.add("$base $n".lowercase())) n++
            return "$base $n"
        }
        fun spec(
            suffix: String,
            pool: List<String>,
            floor0: RoomTemplateType,
            upper: RoomTemplateType,
            floors: Int,
            minW: Int = 5,
            maxW: Int = 7,
            minH: Int = 4,
            maxH: Int = 6
        ) = TownBuildSpec(
            suffix = suffix,
            name = pickName(pool),
            floor0 = floor0,
            upper = upper,
            floorCount = floors,
            minW = minW,
            maxW = maxW,
            minH = minH,
            maxH = maxH
        )

        val tavernNames = listOf(
            "Rusty Anchor Tavern", "Brass Flagon Tavern", "Hollow Stag Inn", "Laughing Goose Tavern",
            "Copper Kettle Inn", "Sleeping Bear Tavern", "Gilded Boar Inn", "Broken Wheel Tavern",
            "Silver Eel Inn", "Crooked Antler Tavern", "Wandering Minstrel Inn"
        )
        val smithNames = listOf(
            "Ironhand Smithy", "Ravenhill Forge", "Brightspark Armory", "Old Anvil Smithy",
            "Copperhammer Forge", "Thorn & Steel Smithy", "Dawnfire Forge", "Emberfall Smithy",
            "Red Ore Armory"
        )
        val marketNames = listOf(
            "Market Exchange", "Wayfarer's Bazaar", "Crossroads Market", "Old Town Market",
            "Provision Market", "Central Market", "Salt & Spice Market"
        )
        val shopNames = listOf(
            "General Store", "Tinker's Goods", "Greenleaf Apothecary", "Weaver's Shop",
            "Traveler's Outfitters", "Hearth & Home Goods", "Cobbler's Corner"
        )
        val warehouseNames = listOf(
            "Granary Store", "Supply Warehouse", "Timber Storehouse", "Weaver's Storehouse",
            "Toll Barn", "Merchant's Warehouse", "Northgate Granary", "Trade Storehouse"
        )
        val waterWarehouseNames = listOf(
            "Harbor Warehouse", "Wharf Storehouse", "Cargo Warehouse"
        )
        val officeNames = listOf(
            "Town Hall", "Magistrate's Office", "Elder's Hall", "Council House",
            "Guildhall", "Moot Hall", "Warden's Office", "Reeve's Hall"
        )
        val residentialNames = listOf(
            "Miller's Cottage", "Thatcher's House", "Weaver's Cottage", "Woodcutter's House",
            "Herbalist's Cottage", "Old Farmhouse", "Stonecrop Cottage", "Cooper's House",
            "Shepherd's Cottage", "Carter's House"
        )
        val townhouseNames = listOf(
            "Merchant Townhouse", "Guild Master's House", "Corner Townhouse",
            "Councilor's Townhouse", "Cobbler's Townhouse", "Vintner's Townhouse"
        )
        val keepNames = listOf(
            "Central Keep", "High Keep", "Warden's Keep", "Old Stone Keep", "Lord's Keep", "Crown Keep"
        )
        val messNames = listOf(
            "Garrison Mess", "Watch House Barracks", "Soldiers' Mess", "Gatehouse Mess",
            "Shield Hall Barracks"
        )
        val chapelNames = listOf(
            "Hearth Shrine", "Old Chapel", "Temple of the Hearth", "Lantern Chapel",
            "Dawn Chapel", "Traveler's Shrine"
        )

        val text = "$townName $townDescription".lowercase()
        fun mentions(vararg terms: String): Boolean = terms.any { text.contains(it) }
        fun pickCivicTemplate(): RoomTemplateType =
            if (rand.nextBoolean()) RoomTemplateType.OFFICE else RoomTemplateType.GREAT_HALL
        fun civicUpper(floor0: RoomTemplateType): RoomTemplateType =
            if (floor0 == RoomTemplateType.OFFICE) RoomTemplateType.BEDROOM else RoomTemplateType.OFFICE

        val specs = ArrayList<TownBuildSpec>()
        when (townType) {
            TownLayoutType.FARMING_TOWN -> {
                specs += spec("tavern", tavernNames, RoomTemplateType.TAVERN_COMMON, RoomTemplateType.BEDROOM, 2)
                specs += spec("smithy", smithNames, RoomTemplateType.SHOP_FLOOR, RoomTemplateType.BEDROOM, 1 + rand.nextInt(0, 2))
                val civic = pickCivicTemplate()
                specs += spec("hall", officeNames, civic, civicUpper(civic), 2)
                specs += spec("cottage_1", residentialNames, RoomTemplateType.BEDROOM, RoomTemplateType.BEDROOM, 1 + rand.nextInt(0, 2))
                specs += spec("granary", warehouseNames, RoomTemplateType.WAREHOUSE, RoomTemplateType.WAREHOUSE, 1)

                val keywordExtras = ArrayList<TownBuildSpec>()
                if (mentions("market", "bazaar", "plaza", "stall", "trade")) {
                    keywordExtras += spec("market", marketNames, RoomTemplateType.MARKETPLACE, RoomTemplateType.MARKETPLACE, 1, 6, 8, 4, 6)
                }
                if (mentions("temple", "chapel", "church", "shrine", "abbey")) {
                    keywordExtras += spec("chapel", chapelNames, RoomTemplateType.GREAT_HALL, RoomTemplateType.OFFICE, 1)
                }
                val randomExtras = listOf("market", "chapel", "cottage", "shop").shuffled(rand).map { kind ->
                    when (kind) {
                        "market" -> spec("market", marketNames, RoomTemplateType.MARKETPLACE, RoomTemplateType.MARKETPLACE, 1, 6, 8, 4, 6)
                        "chapel" -> spec("chapel", chapelNames, RoomTemplateType.GREAT_HALL, RoomTemplateType.OFFICE, 1)
                        "shop" -> spec("shop_2", shopNames, RoomTemplateType.SHOP_FLOOR, RoomTemplateType.BEDROOM, 1 + rand.nextInt(0, 2))
                        else -> spec("cottage_2", residentialNames, RoomTemplateType.BEDROOM, RoomTemplateType.BEDROOM, 1)
                    }
                }
                val maxTotal = 6
                val wantExtras = maxOf(rand.nextInt(0, 2), keywordExtras.size).coerceAtMost(maxTotal - specs.size)
                specs += (keywordExtras + randomExtras).distinctBy { it.suffix }.take(wantExtras)
            }

            TownLayoutType.GRID_CITY -> {
                specs += spec("tavern", tavernNames, RoomTemplateType.TAVERN_COMMON, RoomTemplateType.BEDROOM, 2)
                specs += spec("market", marketNames, RoomTemplateType.MARKETPLACE, RoomTemplateType.WAREHOUSE, 1, 6, 8, 5, 6)
                val civic = pickCivicTemplate()
                specs += spec("hall", officeNames, civic, civicUpper(civic), 2)
                specs += spec("shop", shopNames, RoomTemplateType.SHOP_FLOOR, if (rand.nextBoolean()) RoomTemplateType.BEDROOM else RoomTemplateType.OFFICE, 1 + rand.nextInt(0, 2))
                specs += spec("warehouse", warehouseNames, RoomTemplateType.WAREHOUSE, RoomTemplateType.WAREHOUSE, 1, 6, 8, 4, 6)
                specs += spec("townhouse_1", townhouseNames, RoomTemplateType.BEDROOM, RoomTemplateType.BEDROOM, 2)

                val keywordExtras = ArrayList<TownBuildSpec>()
                if (mentions("temple", "chapel", "church", "shrine", "abbey")) {
                    keywordExtras += spec("chapel", chapelNames, RoomTemplateType.GREAT_HALL, RoomTemplateType.OFFICE, 1)
                }
                if (mentions("dock", "harbor", "harbour", "wharf", "port", "river", "coast")) {
                    keywordExtras += spec("dockside", waterWarehouseNames, RoomTemplateType.WAREHOUSE, RoomTemplateType.WAREHOUSE, 1)
                }
                val randomExtras = listOf("shop", "townhouse", "chapel", "office").shuffled(rand).map { kind ->
                    when (kind) {
                        "shop" -> spec("shop_2", shopNames, RoomTemplateType.SHOP_FLOOR, RoomTemplateType.BEDROOM, 1 + rand.nextInt(0, 2))
                        "townhouse" -> spec("townhouse_2", townhouseNames, RoomTemplateType.BEDROOM, RoomTemplateType.BEDROOM, 1 + rand.nextInt(0, 2))
                        "chapel" -> spec("chapel", chapelNames, RoomTemplateType.GREAT_HALL, RoomTemplateType.OFFICE, 1)
                        else -> spec("office_2", officeNames, RoomTemplateType.OFFICE, RoomTemplateType.BEDROOM, 1)
                    }
                }
                val maxTotal = 7
                val wantExtras = maxOf(rand.nextInt(0, 2), keywordExtras.size).coerceAtMost(maxTotal - specs.size)
                specs += (keywordExtras + randomExtras).distinctBy { it.suffix }.take(wantExtras)
            }

            TownLayoutType.FORTIFIED_KEEP -> {
                specs += spec("citadel", keepNames, RoomTemplateType.GREAT_HALL, RoomTemplateType.OFFICE, 2, 7, 9, 5, 7)
                specs += spec("barracks", messNames, RoomTemplateType.TAVERN_COMMON, RoomTemplateType.BEDROOM, 2, 6, 8, 4, 6)
                specs += spec("armory", smithNames, RoomTemplateType.SHOP_FLOOR, RoomTemplateType.OFFICE, 1 + rand.nextInt(0, 2))
                specs += spec("stores", warehouseNames, RoomTemplateType.WAREHOUSE, RoomTemplateType.WAREHOUSE, 1)

                val keywordExtras = ArrayList<TownBuildSpec>()
                if (mentions("temple", "chapel", "church", "shrine", "abbey")) {
                    keywordExtras += spec("chapel", chapelNames, RoomTemplateType.GREAT_HALL, RoomTemplateType.OFFICE, 1)
                }
                if (mentions("market", "bazaar", "plaza", "stall")) {
                    keywordExtras += spec("market", marketNames, RoomTemplateType.MARKETPLACE, RoomTemplateType.MARKETPLACE, 1, 6, 8, 4, 6)
                }
                val randomExtras = listOf("cottage", "chapel", "watch", "market").shuffled(rand).map { kind ->
                    when (kind) {
                        "cottage" -> spec("cottage", residentialNames, RoomTemplateType.BEDROOM, RoomTemplateType.BEDROOM, 1 + rand.nextInt(0, 2))
                        "chapel" -> spec("chapel", chapelNames, RoomTemplateType.GREAT_HALL, RoomTemplateType.OFFICE, 1)
                        "market" -> spec("market", marketNames, RoomTemplateType.MARKETPLACE, RoomTemplateType.MARKETPLACE, 1, 6, 8, 4, 6)
                        else -> spec("watch", listOf("Watch House", "Gate Office", "Captain's Office", "Guard Room"), RoomTemplateType.OFFICE, RoomTemplateType.BEDROOM, 2)
                    }
                }
                val maxTotal = 6
                val wantExtras = maxOf(rand.nextInt(0, 3), keywordExtras.size.coerceAtMost(2)).coerceAtMost(maxTotal - specs.size)
                specs += (keywordExtras + randomExtras).distinctBy { it.suffix }.take(wantExtras)
            }
        }
        return specs
    }

    private fun buildUniqueTownBlueprints(
        townType: TownLayoutType,
        townName: String,
        townDescription: String,
        townMapId: String,
        w: Int,
        h: Int,
        seed: Long,
        tiles: Array<CharArray>,
        spawnPos: GridPos,
        townObjects: MutableList<FurnitureObject>
    ): List<BuildingBlueprint>? {
        val rand = Random(seed xor 0x5EED70A9L)
        val specs = buildTownBuildSpecs(townType, townName, townDescription, rand)
        val occupied = Array(h) { BooleanArray(w) }
        val footprints = Array(h) { BooleanArray(w) }
        occupied[spawnPos.y][spawnPos.x] = true
        for (obj in townObjects) {
            for (sq in obj.occupiedSquares()) {
                if (sq.x in 0 until w && sq.y in 0 until h) occupied[sq.y][sq.x] = true
            }
        }

        val bounds = when (townType) {
            TownLayoutType.FARMING_TOWN -> listOf(2, w - 3, 2, h - 3)
            TownLayoutType.GRID_CITY -> listOf(2, w - 3, 2, h - 3)
            TownLayoutType.FORTIFIED_KEEP -> listOf(4, w - 5, 4, h - 6)
        }
        val (bx1, bx2, by1, by2) = bounds

        val footprintReserved: (Int, Int) -> Boolean = when (townType) {
            TownLayoutType.FARMING_TOWN -> { x, y ->
                kotlin.math.abs(x - spawnPos.x) <= 3 && kotlin.math.abs(y - spawnPos.y) <= 2
            }
            TownLayoutType.GRID_CITY -> { x, y ->
                val avenueA = w / 3
                val avenueB = (2 * w) / 3
                y == 12 || x == 2 || x == w - 3 || x == avenueA || x == avenueB
            }
            TownLayoutType.FORTIFIED_KEEP -> { x, y ->
                val gate1 = w / 2 - 1
                val gate2 = w / 2
                x in gate1..gate2 && y >= h - 8
            }
        }

        fun inBounds(p: GridPos): Boolean = p.x in 0 until w && p.y in 0 until h
        fun freeForBuilding(x: Int, y: Int): Boolean =
            x in 0 until w && y in 0 until h &&
                tiles[y][x] == TileType.FLOOR.glyph &&
                !occupied[y][x] && !footprintReserved(x, y)
        fun touchesFootprint(x1: Int, y1: Int, x2: Int, y2: Int): Boolean {
            for (yy in (y1 - 1)..(y2 + 1)) {
                for (xx in (x1 - 1)..(x2 + 1)) {
                    if (xx in 0 until w && yy in 0 until h && footprints[yy][xx]) return true
                }
            }
            return false
        }
        fun touchesFootprintCell(x: Int, y: Int): Boolean {
            for (yy in (y - 1)..(y + 1)) {
                for (xx in (x - 1)..(x + 1)) {
                    if (xx in 0 until w && yy in 0 until h && footprints[yy][xx]) return true
                }
            }
            return false
        }

        val sides = listOf("SOUTH", "NORTH", "EAST", "WEST")
        fun tryPlace(spec: TownBuildSpec): BuildingBlueprint? {
            repeat(500) {
                val rw = rand.nextInt(spec.minW, spec.maxW + 1)
                val rh = rand.nextInt(spec.minH, spec.maxH + 1)
                if (rw > bx2 - bx1 + 1 || rh > by2 - by1 + 1) return@repeat
                val rx = bx1 + rand.nextInt(bx2 - bx1 - rw + 2)
                val ry = by1 + rand.nextInt(by2 - by1 - rh + 2)
                val doorSide = sides[rand.nextInt(sides.size)]
                val windowSides = sides.filter { it != doorSide }
                val windowSide = windowSides[rand.nextInt(windowSides.size)]

                fun sideWallAndLanding(side: String): Pair<GridPos, GridPos> = when (side) {
                    "NORTH" -> {
                        val px = rx + 1 + rand.nextInt(rw - 2)
                        GridPos(px, ry) to GridPos(px, ry - 1)
                    }
                    "WEST" -> {
                        val py = ry + 1 + rand.nextInt(rh - 2)
                        GridPos(rx, py) to GridPos(rx - 1, py)
                    }
                    "EAST" -> {
                        val py = ry + 1 + rand.nextInt(rh - 2)
                        GridPos(rx + rw - 1, py) to GridPos(rx + rw, py)
                    }
                    else -> {
                        val px = rx + 1 + rand.nextInt(rw - 2)
                        GridPos(px, ry + rh - 1) to GridPos(px, ry + rh)
                    }
                }

                val (doorPos, outsideDoor) = sideWallAndLanding(doorSide)
                val (windowPos, outsideWindow) = sideWallAndLanding(windowSide)
                if (outsideDoor == spawnPos || outsideWindow == spawnPos) return@repeat
                if (outsideDoor == outsideWindow) return@repeat

                var ok = true
                for (yy in ry until ry + rh) {
                    for (xx in rx until rx + rw) {
                        if (!freeForBuilding(xx, yy)) {
                            ok = false
                            break
                        }
                    }
                    if (!ok) break
                }
                if (!ok) return@repeat
                if (touchesFootprint(rx, ry, rx + rw - 1, ry + rh - 1)) return@repeat
                if (!inBounds(outsideDoor) || !inBounds(outsideWindow)) return@repeat
                if (tiles[outsideDoor.y][outsideDoor.x] != TileType.FLOOR.glyph) return@repeat
                if (tiles[outsideWindow.y][outsideWindow.x] != TileType.FLOOR.glyph) return@repeat
                if (occupied[outsideDoor.y][outsideDoor.x] || occupied[outsideWindow.y][outsideWindow.x]) return@repeat

                for (yy in ry until ry + rh) {
                    for (xx in rx until rx + rw) {
                        footprints[yy][xx] = true
                        occupied[yy][xx] = true
                    }
                }
                occupied[outsideDoor.y][outsideDoor.x] = true
                occupied[outsideWindow.y][outsideWindow.x] = true
                return BuildingBlueprint(
                    idSuffix = spec.suffix,
                    name = spec.name,
                    floor0Template = spec.floor0,
                    upperTemplate = spec.upper,
                    floorCount = spec.floorCount,
                    rectX = rx,
                    rectY = ry,
                    rectW = rw,
                    rectH = rh,
                    doorPos = doorPos,
                    outsideDoorPos = outsideDoor,
                    windowPos = windowPos,
                    outsideWindowPos = outsideWindow,
                    doorOnTownSide = doorSide,
                    windowWallSide = windowSide
                )
            }
            return null
        }

        val placed = ArrayList<BuildingBlueprint>(specs.size)
        for (spec in specs) {
            val placedBp = tryPlace(spec)
            if (placedBp != null) placed.add(placedBp)
        }
        val hasTavernStyle = placed.any {
            it.floor0Template == RoomTemplateType.TAVERN_COMMON && it.floorCount >= 2
        }
        if (placed.size < 4 || !hasTavernStyle) return null
        if (townType != TownLayoutType.FORTIFIED_KEEP && placed.none { it.idSuffix == "tavern" }) return null

        val propNames = when (townType) {
            TownLayoutType.FARMING_TOWN -> listOf("Village Cart", "Produce Stall", "Notice Board")
            TownLayoutType.GRID_CITY -> listOf("Market Stall", "Herald's Cart", "Hitching Post")
            TownLayoutType.FORTIFIED_KEEP -> listOf("Supply Cart", "Guard Post", "Hitching Rail")
        }
        var propSeq = 0
        repeat(1 + rand.nextInt(0, 2)) {
            val propName = propNames[rand.nextInt(propNames.size)]
            for (attempt in 0 until 80) {
                val horizontal = rand.nextBoolean()
                val px = 1 + rand.nextInt(w - 2)
                val py = 1 + rand.nextInt(h - 2)
                val cells = if (horizontal) {
                    listOf(GridPos(px, py), GridPos(px + 1, py))
                } else {
                    listOf(GridPos(px, py), GridPos(px, py + 1))
                }
                var ok = true
                for (c in cells) {
                    if (c.x !in 0 until w || c.y !in 0 until h) { ok = false; break }
                    if (tiles[c.y][c.x] != TileType.FLOOR.glyph) { ok = false; break }
                    if (occupied[c.y][c.x] || c == spawnPos) { ok = false; break }
                    if (townType == TownLayoutType.GRID_CITY && footprintReserved(c.x, c.y)) { ok = false; break }
                    if (touchesFootprintCell(c.x, c.y)) { ok = false; break }
                }
                if (!ok) continue
                for (c in cells) occupied[c.y][c.x] = true
                propSeq++
                townObjects.add(
                    FurnitureObject.table(
                        id = "${townMapId}_prop_$propSeq",
                        name = propName,
                        gridX = px,
                        gridY = py,
                        horizontal = horizontal
                    ).copy(asciiTag = "stl", catalogId = "market_stall")
                )
                break
            }
        }
        return placed
    }
}
