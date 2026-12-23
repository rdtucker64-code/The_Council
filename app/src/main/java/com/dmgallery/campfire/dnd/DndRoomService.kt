package com.dmgallery.campfire.dnd

import com.dmgallery.campfire.*
import kotlin.random.Random

/**
 * Room template families for procedural room furnishing.
 * Templates define default furniture inventories and size defaults, reskinned dynamically by [CampaignSkin].
 */
enum class RoomTemplateType(
    val defaultWidth: Int,
    val defaultHeight: Int,
    val label: String
) {
    BEDROOM(9, 9, "Bedroom"),
    OFFICE(9, 9, "Office"),
    TAVERN_COMMON(12, 10, "Tavern Room"),
    SHOP_FLOOR(10, 9, "Shop"),
    GREAT_HALL(13, 11, "Great Hall"),
    ALLEYWAY(16, 7, "Alleyway"),
    MARKETPLACE(15, 13, "Marketplace"),
    DUNGEON_WEAVE(15, 13, "Dungeon Chamber"),
    WAREHOUSE(14, 11, "Warehouse");

    companion object {
        fun fromString(raw: String?): RoomTemplateType? {
            if (raw.isNullOrBlank()) return null
            val norm = raw.trim().uppercase().replace(' ', '_').replace('-', '_')
            return values().firstOrNull { it.name == norm }
        }

        fun infer(locationName: String, description: String = "", layoutType: String = ""): RoomTemplateType {
            fromString(layoutType)?.let { return it }
            val text = "$locationName $description $layoutType".lowercase()
            fun hasTerm(term: String): Boolean = if (term.contains(' ')) {
                text.contains(term)
            } else {
                Regex("\\b" + Regex.escape(term) + "\\b").containsMatchIn(text)
            }
            return when {
                listOf("bedroom", "quarters", "sleeping", "bunk", "bedchamber", "dorm", "guest room", "inn room", "cabin").any { hasTerm(it) } -> BEDROOM
                listOf("office", "study", "library", "archive", "scriptorium", "parlor", "chambers", "mayor", "captain").any { hasTerm(it) } -> OFFICE
                listOf("tavern", "inn", "bar", "saloon", "pub", "taproom", "alehouse", "cantina", "mess hall").any { hasTerm(it) } -> TAVERN_COMMON
                listOf("shop", "store", "smithy", "forge", "blacksmith", "apothecary", "merchant", "armory", "general", "outfitter").any { hasTerm(it) } -> SHOP_FLOOR
                listOf("warehouse", "storage", "storehouse", "cellar", "cargo", "dockhouse", "barn", "mill").any { hasTerm(it) } -> WAREHOUSE
                listOf("alley", "alleyway", "lane", "passage", "backstreet").any { hasTerm(it) } -> ALLEYWAY
                listOf("market", "bazaar", "plaza", "square", "stalls").any { hasTerm(it) } -> MARKETPLACE
                listOf("dungeon", "crypt", "tomb", "cave", "cavern", "sewer", "catacomb", "vault", "ruin", "lair").any { hasTerm(it) } -> DUNGEON_WEAVE
                listOf("hall", "hallway", "corridor", "throne", "temple", "chapel", "church", "cathedral", "keep", "court", "manor").any { hasTerm(it) } -> GREAT_HALL
                else -> BEDROOM
            }
        }
    }
}

enum class FurniturePlacementRule {
    WALL_HUG,
    CORNER,
    NEAR_COMPANION,
    INTERIOR
}

data class FurnitureCatalogSpec(
    val catalogId: String,
    val asciiTag: String,
    val widthFeet: Float,
    val depthFeet: Float,
    val footprintW: Int,
    val footprintH: Int,
    val blocksMovement: Boolean,
    val grantsCover: Boolean,
    val climbable: Boolean,
    val climbDc: Int,
    val interactable: Boolean,
    val interactionVerb: String,
    val placementRule: FurniturePlacementRule,
    val companionCatalogIds: List<String> = emptyList(),
    val canRotateVertical: Boolean = false,
    val fantasyName: String,
    val scifiName: String,
    val frontierName: String
)

/**
 * Fixed app-owned furniture catalog. Gemma may propose items strictly by these catalog IDs;
 * coordinates, footprints, collision, cover, and rendering are owned exclusively by the app.
 */
object FurnitureCatalog {
    val entries: Map<String, FurnitureCatalogSpec> = listOf(
        FurnitureCatalogSpec(
            catalogId = "bed",
            asciiTag = "bed",
            widthFeet = 7f,
            depthFeet = 4f,
            footprintW = 2,
            footprintH = 1,
            blocksMovement = true,
            grantsCover = true,
            climbable = true,
            climbDc = FurnitureObject.DEFAULT_CLIMB_DC,
            interactable = true,
            interactionVerb = "Inspect Bed",
            placementRule = FurniturePlacementRule.WALL_HUG,
            canRotateVertical = true,
            fantasyName = "Wooden Bed",
            scifiName = "Bunk Cot",
            frontierName = "Iron-Frame Bed"
        ),
        FurnitureCatalogSpec(
            catalogId = "chest",
            asciiTag = "ch",
            widthFeet = 2f,
            depthFeet = 2f,
            footprintW = 1,
            footprintH = 1,
            blocksMovement = false,
            grantsCover = false,
            climbable = false,
            climbDc = FurnitureObject.DEFAULT_CLIMB_DC,
            interactable = true,
            interactionVerb = "Open Chest",
            placementRule = FurniturePlacementRule.NEAR_COMPANION,
            companionCatalogIds = listOf("bed", "desk", "bar_counter"),
            fantasyName = "Ironbound Chest",
            scifiName = "Supply Footlocker",
            frontierName = "Travel Trunk"
        ),
        FurnitureCatalogSpec(
            catalogId = "desk",
            asciiTag = "dsk",
            widthFeet = 4f,
            depthFeet = 2.5f,
            footprintW = 1,
            footprintH = 1,
            blocksMovement = true,
            grantsCover = true,
            climbable = true,
            climbDc = FurnitureObject.DEFAULT_CLIMB_DC,
            interactable = true,
            interactionVerb = "Search Desk",
            placementRule = FurniturePlacementRule.CORNER,
            fantasyName = "Oak Writing Desk",
            scifiName = "Terminal Desk",
            frontierName = "Roll-Top Desk"
        ),
        FurnitureCatalogSpec(
            catalogId = "chair",
            asciiTag = "chr",
            widthFeet = 2f,
            depthFeet = 2f,
            footprintW = 1,
            footprintH = 1,
            blocksMovement = false,
            grantsCover = false,
            climbable = false,
            climbDc = FurnitureObject.DEFAULT_CLIMB_DC,
            interactable = true,
            interactionVerb = "Inspect Chair",
            placementRule = FurniturePlacementRule.NEAR_COMPANION,
            companionCatalogIds = listOf("desk", "table", "bar_counter"),
            fantasyName = "Wooden Chair",
            scifiName = "Metal Stool",
            frontierName = "Spindle Chair"
        ),
        FurnitureCatalogSpec(
            catalogId = "table",
            asciiTag = "tbl",
            widthFeet = 6.5f,
            depthFeet = 3.5f,
            footprintW = 2,
            footprintH = 1,
            blocksMovement = true,
            grantsCover = true,
            climbable = true,
            climbDc = FurnitureObject.DEFAULT_CLIMB_DC,
            interactable = true,
            interactionVerb = "Examine Table",
            placementRule = FurniturePlacementRule.INTERIOR,
            canRotateVertical = true,
            fantasyName = "Trestle Table",
            scifiName = "Alloy Mess Table",
            frontierName = "Saloon Table"
        ),
        FurnitureCatalogSpec(
            catalogId = "wardrobe",
            asciiTag = "cab",
            widthFeet = 4f,
            depthFeet = 2.5f,
            footprintW = 1,
            footprintH = 1,
            blocksMovement = true,
            grantsCover = true,
            climbable = false,
            climbDc = FurnitureObject.DEFAULT_CLIMB_DC,
            interactable = true,
            interactionVerb = "Open Wardrobe",
            placementRule = FurniturePlacementRule.WALL_HUG,
            fantasyName = "Oak Wardrobe",
            scifiName = "Gear Locker",
            frontierName = "Cedar Armoire"
        ),
        FurnitureCatalogSpec(
            catalogId = "bookshelf",
            asciiTag = "bk",
            widthFeet = 4.5f,
            depthFeet = 2f,
            footprintW = 1,
            footprintH = 1,
            blocksMovement = true,
            grantsCover = true,
            climbable = false,
            climbDc = FurnitureObject.DEFAULT_CLIMB_DC,
            interactable = true,
            interactionVerb = "Search Shelves",
            placementRule = FurniturePlacementRule.WALL_HUG,
            fantasyName = "Oak Bookshelf",
            scifiName = "Data Archive Rack",
            frontierName = "Ledger Bookcase"
        ),
        FurnitureCatalogSpec(
            catalogId = "bar_counter",
            asciiTag = "bar",
            widthFeet = 9f,
            depthFeet = 3f,
            footprintW = 2,
            footprintH = 1,
            blocksMovement = true,
            grantsCover = true,
            climbable = true,
            climbDc = FurnitureObject.DEFAULT_CLIMB_DC,
            interactable = true,
            interactionVerb = "Inspect Counter",
            placementRule = FurniturePlacementRule.WALL_HUG,
            canRotateVertical = true,
            fantasyName = "Tavern Bar",
            scifiName = "Service Counter",
            frontierName = "Walnut Saloon Bar"
        ),
        FurnitureCatalogSpec(
            catalogId = "hearth",
            asciiTag = "hrt",
            widthFeet = 4.5f,
            depthFeet = 2.5f,
            footprintW = 1,
            footprintH = 1,
            blocksMovement = true,
            grantsCover = true,
            climbable = false,
            climbDc = FurnitureObject.DEFAULT_CLIMB_DC,
            interactable = true,
            interactionVerb = "Inspect Hearth",
            placementRule = FurniturePlacementRule.WALL_HUG,
            fantasyName = "Stone Hearth",
            scifiName = "Thermal Core",
            frontierName = "Potbelly Stove"
        ),
        FurnitureCatalogSpec(
            catalogId = "crate",
            asciiTag = "crt",
            widthFeet = 2.5f,
            depthFeet = 2.5f,
            footprintW = 1,
            footprintH = 1,
            blocksMovement = false,
            grantsCover = true,
            climbable = true,
            climbDc = FurnitureObject.DEFAULT_CLIMB_DC,
            interactable = true,
            interactionVerb = "Search Crate",
            placementRule = FurniturePlacementRule.CORNER,
            fantasyName = "Cargo Crate",
            scifiName = "Plasteel Crate",
            frontierName = "Shipping Crate"
        ),
        FurnitureCatalogSpec(
            catalogId = "barrel",
            asciiTag = "brl",
            widthFeet = 2.5f,
            depthFeet = 2.5f,
            footprintW = 1,
            footprintH = 1,
            blocksMovement = false,
            grantsCover = true,
            climbable = false,
            climbDc = FurnitureObject.DEFAULT_CLIMB_DC,
            interactable = true,
            interactionVerb = "Inspect Barrel",
            placementRule = FurniturePlacementRule.CORNER,
            fantasyName = "Ale Barrel",
            scifiName = "Fuel Drum",
            frontierName = "Whiskey Cask"
        ),
        FurnitureCatalogSpec(
            catalogId = "pillar",
            asciiTag = "plr",
            widthFeet = 4f,
            depthFeet = 4f,
            footprintW = 1,
            footprintH = 1,
            blocksMovement = true,
            grantsCover = true,
            climbable = false,
            climbDc = FurnitureObject.DEFAULT_CLIMB_DC,
            interactable = false,
            interactionVerb = "Examine Pillar",
            placementRule = FurniturePlacementRule.INTERIOR,
            fantasyName = "Stone Pillar",
            scifiName = "Support Column",
            frontierName = "Timber Post"
        ),
        FurnitureCatalogSpec(
            catalogId = "weapon_rack",
            asciiTag = "wep",
            widthFeet = 4f,
            depthFeet = 2f,
            footprintW = 1,
            footprintH = 1,
            blocksMovement = true,
            grantsCover = true,
            climbable = false,
            climbDc = FurnitureObject.DEFAULT_CLIMB_DC,
            interactable = true,
            interactionVerb = "Inspect Rack",
            placementRule = FurniturePlacementRule.WALL_HUG,
            fantasyName = "Weapon Rack",
            scifiName = "Armory Locker",
            frontierName = "Rifle Rack"
        ),
        FurnitureCatalogSpec(
            catalogId = "altar",
            asciiTag = "alt",
            widthFeet = 7f,
            depthFeet = 3.5f,
            footprintW = 2,
            footprintH = 1,
            blocksMovement = true,
            grantsCover = true,
            climbable = true,
            climbDc = FurnitureObject.DEFAULT_CLIMB_DC,
            interactable = true,
            interactionVerb = "Examine Altar",
            placementRule = FurniturePlacementRule.WALL_HUG,
            canRotateVertical = false,
            fantasyName = "Carved Altar",
            scifiName = "Command Console",
            frontierName = "Speaker Dais"
        ),
        FurnitureCatalogSpec(
            catalogId = "market_stall",
            asciiTag = "stl",
            widthFeet = 6f,
            depthFeet = 3f,
            footprintW = 2,
            footprintH = 1,
            blocksMovement = true,
            grantsCover = true,
            climbable = true,
            climbDc = FurnitureObject.DEFAULT_CLIMB_DC,
            interactable = true,
            interactionVerb = "Browse Stall",
            placementRule = FurniturePlacementRule.INTERIOR,
            canRotateVertical = false,
            fantasyName = "Market Stall",
            scifiName = "Vendor Kiosk",
            frontierName = "Trading Stand"
        )
    ).associateBy { it.catalogId }

    val validIds: Set<String> = entries.keys

    fun displayNameFor(spec: FurnitureCatalogSpec, skin: CampaignSkin?): String {
        if (skin == null) return spec.fantasyName
        val currency = "${skin.currencySingular} ${skin.currencyPlural}".lowercase()
        val weapons = skin.weaponNames.values.joinToString(" ").lowercase()
        val isScifi = currency.contains("credit") || currency.contains("scrap") ||
            weapons.contains("laser") || weapons.contains("plasma") || weapons.contains("blaster")
        val isFrontier = currency.contains("dollar") || currency.contains("cent") ||
            weapons.contains("revolver") || weapons.contains("rifle") || weapons.contains("derringer")
        return when {
            isScifi -> spec.scifiName
            isFrontier -> spec.frontierName
            else -> spec.fantasyName
        }
    }
}

data class FurnitureProposalItem(
    val catalogId: String,
    val count: Int = 1
)

data class WindowFallResult(
    val floorDropped: Int,
    val diceRolled: Int,
    val rawDamage: Int,
    val acrobaticsRoll: Int,
    val acrobaticsMod: Int,
    val acrobaticsTotal: Int,
    val acrobaticsPassed: Boolean,
    val finalDamage: Int,
    val updatedSheet: CharacterSheet,
    val message: String
)

data class ExitTraversalResult(
    val moved: Boolean,
    val destinationMap: ActiveRoomMapState?,
    val updatedSheet: CharacterSheet?,
    val fallResult: WindowFallResult? = null,
    val message: String
)

/**
 * Procedural Room Service mirroring [DndTownService] (`resolveOrCreate*` + `ensure*` object-service pattern).
 *
 * Responsibilities:
 * - Deterministically generates and persists two-layer room layouts into [RoomMapDao] from (roomType, size, seed).
 * - Accepts optional structured-only Gemma catalog proposals (`FURNITURE: <catalog_id> | <count>`), discarding any
 *   coordinates, unknown items, or prose.
 * - Enforces app-side placement rules (bed against wall, desk in corner, chest near bed, doors/exits clear,
 *   zero overlap, and verified single-BFS path connectivity).
 * - Summarizes placed furniture into [LocationEntity.layoutNotes] BEFORE narration so Gemma narrates from saved state.
 * - Generates persistent room and site layouts cleanly for all campaigns.
 */
object DndRoomService {

    private const val MAX_TOTAL_PROPOSED_ITEMS = 8
    private const val MAX_COUNT_PER_CATALOG_ITEM = 4

    /** Default deterministic template inventories, reskinned at placement time by [CampaignSkin]. */
    fun defaultItemsForTemplate(template: RoomTemplateType): List<FurnitureProposalItem> = when (template) {
        RoomTemplateType.BEDROOM -> listOf(
            FurnitureProposalItem("bed", 1),
            FurnitureProposalItem("desk", 1),
            FurnitureProposalItem("chest", 1),
            FurnitureProposalItem("chair", 1),
            FurnitureProposalItem("wardrobe", 1)
        )
        RoomTemplateType.OFFICE -> listOf(
            FurnitureProposalItem("desk", 1),
            FurnitureProposalItem("bookshelf", 2),
            FurnitureProposalItem("chair", 1),
            FurnitureProposalItem("chest", 1),
            FurnitureProposalItem("hearth", 1)
        )
        RoomTemplateType.TAVERN_COMMON -> listOf(
            FurnitureProposalItem("bar_counter", 1),
            FurnitureProposalItem("hearth", 1),
            FurnitureProposalItem("table", 2),
            FurnitureProposalItem("chair", 2),
            FurnitureProposalItem("barrel", 1)
        )
        RoomTemplateType.SHOP_FLOOR -> listOf(
            FurnitureProposalItem("bar_counter", 1),
            FurnitureProposalItem("weapon_rack", 1),
            FurnitureProposalItem("bookshelf", 1),
            FurnitureProposalItem("chest", 1),
            FurnitureProposalItem("crate", 1)
        )
        RoomTemplateType.GREAT_HALL -> listOf(
            FurnitureProposalItem("altar", 1),
            FurnitureProposalItem("hearth", 1),
            FurnitureProposalItem("pillar", 2),
            FurnitureProposalItem("table", 2),
            FurnitureProposalItem("weapon_rack", 1)
        )
        RoomTemplateType.WAREHOUSE -> listOf(
            FurnitureProposalItem("crate", 3),
            FurnitureProposalItem("barrel", 2),
            FurnitureProposalItem("pillar", 2),
            FurnitureProposalItem("desk", 1)
        )
        RoomTemplateType.ALLEYWAY -> listOf(
            FurnitureProposalItem("crate", 2),
            FurnitureProposalItem("barrel", 2)
        )
        RoomTemplateType.MARKETPLACE -> listOf(
            FurnitureProposalItem("market_stall", 4),
            FurnitureProposalItem("crate", 2),
            FurnitureProposalItem("barrel", 2)
        )
        RoomTemplateType.DUNGEON_WEAVE -> listOf(
            FurnitureProposalItem("pillar", 2),
            FurnitureProposalItem("chest", 1),
            FurnitureProposalItem("crate", 1)
        )
    }

    /**
     * Builds the tightly constrained prompt if Gemma is asked to propose room furniture.
     * Gemma chooses ONLY catalog IDs and counts; never coordinates or ASCII maps.
     */
    fun buildFurnitureProposalPrompts(
        locationName: String,
        roomType: RoomTemplateType,
        sceneDescription: String
    ): Pair<String, String> {
        val allowed = FurnitureCatalog.validIds.sorted().joinToString(", ")
        val sys = "Select furniture for a tabletop RPG room using ONLY IDs from this fixed catalog: [$allowed]. " +
            "Output 2 to 6 lines strictly in this format and nothing else:\n" +
            "FURNITURE: <catalog_id> | <count 1-3>\n" +
            "Never output coordinates, positions, room sizes, or prose."
        val usr = buildString {
            append("ROOM: $locationName (${roomType.label})\n")
            if (sceneDescription.isNotBlank()) append("DESCRIPTION: ${sceneDescription.take(240)}\n")
        }
        return sys to usr
    }

    /**
     * Strictly parses structured `FURNITURE: <catalog_id> | <count>` lines against [FurnitureCatalog].
     * Any coordinates, unknown catalog IDs, or free-text layout lines are silently discarded.
     */
    fun parseFurnitureProposal(raw: String): List<FurnitureProposalItem> {
        if (raw.isBlank()) return emptyList()
        val countsById = LinkedHashMap<String, Int>()
        var total = 0
        val lineRegex = Regex("""^FURNITURE\s*:\s*([a-zA-Z0-9_ -]+)\s*\|\s*(\d+).*$""", RegexOption.IGNORE_CASE)

        for (line in raw.lines()) {
            val trimmed = line.trim()
            if (!trimmed.startsWith("FURNITURE", ignoreCase = true)) continue
            val m = lineRegex.matchEntire(trimmed) ?: continue
            val rawId = m.groupValues[1].trim().lowercase().replace(' ', '_').replace('-', '_')
            if (rawId !in FurnitureCatalog.validIds) continue
            val requestedCount = m.groupValues[2].toIntOrNull()?.coerceIn(1, MAX_COUNT_PER_CATALOG_ITEM) ?: 1
            val current = countsById[rawId] ?: 0
            val allowedToAdd = minOf(requestedCount, MAX_COUNT_PER_CATALOG_ITEM - current, MAX_TOTAL_PROPOSED_ITEMS - total)
            if (allowedToAdd > 0) {
                countsById[rawId] = current + allowedToAdd
                total += allowedToAdd
            }
            if (total >= MAX_TOTAL_PROPOSED_ITEMS) break
        }

        return countsById.entries.map { (id, count) -> FurnitureProposalItem(id, count) }
    }

    /**
     * Deterministic seed derivation from campaign, location, floor, and template.
     */
    fun computeRoomSeed(
        campaignId: String,
        locationId: String,
        floorIndex: Int = 0,
        roomType: RoomTemplateType
    ): Long {
        val key = "$campaignId|$locationId|$floorIndex|${roomType.name}"
        var h = -3750763034362895579L
        for (ch in key) {
            h = h xor ch.code.toLong()
            h *= 1099511628211L
        }
        return h
    }

    /**
     * Resolves an existing persisted room map or creates, furnishes, saves, and summarizes a new one.
     * Hard Debug #1–#4 gate: returns `null` for any one-shot campaign without writing DB state.
     */
    suspend fun resolveOrCreateRoomMap(
        campaignId: String,
        location: LocationEntity?,
        floorIndex: Int = 0,
        roomMapDao: RoomMapDao,
        storyDao: StoryDao,
        campaignDao: CampaignDao? = null,
        skin: CampaignSkin? = null,
        seedOverride: Long? = null,
        widthOverride: Int? = null,
        heightOverride: Int? = null,
        llmProposalCall: (suspend (systemPrompt: String, userPrompt: String) -> String)? = null
    ): ActiveRoomMapState? {
        val locations = storyDao.getLocations(campaignId)
        val curLoc = location
            ?: run {
                val st = storyDao.getState(campaignId)
                locations.firstOrNull { it.id == st?.currentLocationId }
                    ?: locations.firstOrNull { it.visited }
                    ?: locations.firstOrNull()
            }

        val locId = curLoc?.id ?: "${campaignId}_default_room"
        val locName = curLoc?.name?.ifBlank { "Room" } ?: "Room"
        val presentNpcs = storyDao.getNpcs(campaignId).filter {
            it.status == "ALIVE" &&
                (it.lastSeenLocationId == locId || (it.lastSeenLocationId.isBlank() && it.homeLocationId == locId))
        }
        val edges = storyDao.getEdges(campaignId)
        val locationsById = locations.associateBy { it.id }

        val existing = roomMapDao.getForLocationFloor(campaignId, locId, floorIndex)
        if (existing != null) {
            val loaded = ActiveRoomMapState.fromEntity(existing, locName)
            if (loaded != null) {
                val syncedNpcs = syncNpcsOntoRoomGrid(
                    grid = loaded.grid,
                    playerX = loaded.playerX,
                    playerY = loaded.playerY,
                    presentEntities = presentNpcs,
                    existingTokens = loaded.npcs
                )
                val syncedExits = if (loaded.exits.isNotEmpty()) {
                    loaded.exits
                } else {
                    buildDefaultRoomExits(loaded.grid, locId, locationsById, edges, floorIndex)
                }
                val updated = loaded.copy(locationName = locName, npcs = syncedNpcs, exits = syncedExits)
                if (syncedNpcs != loaded.npcs || syncedExits != loaded.exits) {
                    roomMapDao.save(updated.toEntity())
                }
                if (curLoc != null && curLoc.layoutNotes.isBlank()) {
                    val summary = buildLayoutNotesSummary(
                        roomType = RoomTemplateType.fromString(updated.roomType)
                            ?: RoomTemplateType.infer(locName, curLoc.baseDescription, curLoc.layoutType),
                        grid = updated.grid,
                        exits = updated.exits
                    )
                    storyDao.saveLocation(curLoc.copy(layoutNotes = summary))
                }
                return updated
            }
        }

        return ensureRoomFurnished(
            campaignId = campaignId,
            location = curLoc,
            locId = locId,
            locName = locName,
            floorIndex = floorIndex,
            roomMapDao = roomMapDao,
            storyDao = storyDao,
            locationsById = locationsById,
            edges = edges,
            presentNpcs = presentNpcs,
            skin = skin,
            seedOverride = seedOverride,
            widthOverride = widthOverride,
            heightOverride = heightOverride,
            llmProposalCall = llmProposalCall
        )
    }

    /**
     * Generates, validates, persists, and syncs a freshly furnished room layout into [RoomMapDao]
     * and [LocationEntity.layoutNotes] (before Gemma narrates).
     */
    suspend fun ensureRoomFurnished(
        campaignId: String,
        location: LocationEntity?,
        locId: String = location?.id ?: "${campaignId}_default_room",
        locName: String = location?.name?.ifBlank { "Room" } ?: "Room",
        floorIndex: Int = 0,
        roomMapDao: RoomMapDao,
        storyDao: StoryDao,
        locationsById: Map<String, LocationEntity> = emptyMap(),
        edges: List<LocationEdgeEntity> = emptyList(),
        presentNpcs: List<NpcEntity> = emptyList(),
        skin: CampaignSkin? = null,
        seedOverride: Long? = null,
        widthOverride: Int? = null,
        heightOverride: Int? = null,
        llmProposalCall: (suspend (systemPrompt: String, userPrompt: String) -> String)? = null
    ): ActiveRoomMapState {
        val desc = location?.baseDescription?.ifBlank { location.region }.orEmpty()
        val roomType = RoomTemplateType.infer(locName, desc, location?.layoutType.orEmpty())
        val seed = seedOverride ?: computeRoomSeed(campaignId, locId, floorIndex, roomType)
        val width = (widthOverride ?: roomType.defaultWidth).coerceIn(7, BattleMap.MAX_GRID_DIM)
        val height = (heightOverride ?: roomType.defaultHeight).coerceIn(7, BattleMap.MAX_GRID_DIM)

        val proposedFromLlm = if (llmProposalCall != null) {
            val (sysP, usrP) = buildFurnitureProposalPrompts(locName, roomType, desc)
            val raw = runCatching { llmProposalCall(sysP, usrP) }.getOrDefault("")
            parseFurnitureProposal(raw)
        } else {
            emptyList()
        }

        val connectedLocs = edges
            .filter { !it.hidden && !it.locked && (it.fromId == locId || it.toId == locId) }
            .mapNotNull { e ->
                val otherId = if (e.fromId == locId) e.toId else e.fromId
                locationsById[otherId]
            }
            .distinctBy { it.id }

        val generated = generateRoomLayout(
            mapId = "rm_${campaignId}_${locId}_f$floorIndex",
            campaignId = campaignId,
            locationId = locId,
            locationName = locName,
            floorIndex = floorIndex,
            roomType = roomType,
            width = width,
            height = height,
            seed = seed,
            skin = skin,
            proposedItems = proposedFromLlm,
            connectedDestinations = connectedLocs.map { it.id to it.name },
            presentNpcs = presentNpcs
        )

        // Persist room layout with IDs BEFORE any narration can reference it
        roomMapDao.save(generated.toEntity())

        // Write saved-state furniture summary into LocationEntity.layoutNotes for PromptAssembler
        if (location != null) {
            val summary = buildLayoutNotesSummary(roomType, generated.grid, generated.exits)
            if (summary.isNotBlank()) {
                storyDao.saveLocation(location.copy(layoutNotes = summary))
            }
        }

        return generated
    }

    /**
     * Pure deterministic room generator: carves room shapes (square/alcoved, alleyway corridor,
     * open marketplace plaza, winding dungeon passages, or freight warehouse), builds doors/stairs/windows,
     * reserves exit buffers, and places furniture according to strict placement & BFS connectivity rules.
     */
    fun generateRoomLayout(
        mapId: String,
        campaignId: String,
        locationId: String,
        locationName: String,
        floorIndex: Int = 0,
        roomType: RoomTemplateType,
        width: Int = roomType.defaultWidth,
        height: Int = roomType.defaultHeight,
        seed: Long = computeRoomSeed(campaignId, locationId, floorIndex, roomType),
        skin: CampaignSkin? = null,
        proposedItems: List<FurnitureProposalItem> = emptyList(),
        connectedDestinations: List<Pair<String, String>> = emptyList(),
        presentNpcs: List<NpcEntity> = emptyList(),
        extraExits: List<MapExit> = emptyList(),
        doorOverridePositions: List<Pair<GridPos, MapExit>>? = null
    ): ActiveRoomMapState {
        val w = width.coerceIn(7, BattleMap.MAX_GRID_DIM)
        val h = height.coerceIn(7, BattleMap.MAX_GRID_DIM)
        val rng = Random(seed)

        val midX = (w / 2).coerceIn(2, w - 3)
        val midY = (h / 2).coerceIn(2, h - 3)
        val exits = ArrayList<MapExit>()
        val reservedSquares = HashSet<GridPos>()

        // 1. Carve base 5 ft tile shape (shape-specific geometry before furniture placement)
        val tiles = Array(h) { y ->
            CharArray(w) { x ->
                if (x == 0 || y == 0 || x == w - 1 || y == h - 1) TileType.WALL.glyph else TileType.FLOOR.glyph
            }
        }
        var defaultSpawn = GridPos(midX, (h - 2).coerceAtLeast(1))

        when (roomType) {
            RoomTemplateType.ALLEYWAY -> {
                // Narrow cobbled lane running West-to-East flanked by deep building facades (#) & small side alcoves
                for (y in 0 until h) {
                    for (x in 0 until w) {
                        val isCenterBand = y in (midY - 1).coerceAtLeast(1)..(midY + 1).coerceAtMost(h - 2)
                        tiles[y][x] = if (isCenterBand) TileType.FLOOR.glyph else TileType.WALL.glyph
                    }
                }
                // Carve 2-3 1-tile recessed alcoves off the lane for crates/barrels without narrowing the main passage
                val alcoveCols = listOf(2, w / 2, (w - 3).coerceAtLeast(3)).distinct().filter { it in 1 until (w - 1) }
                alcoveCols.forEachIndexed { i, ax ->
                    val ay = if ((i + (seed.toInt() and 1)) % 2 == 0) (midY - 2).coerceAtLeast(1) else (midY + 2).coerceAtMost(h - 2)
                    if (ay in 1 until (h - 1)) {
                        tiles[ay][ax] = TileType.FLOOR.glyph
                    }
                }
                // Keep the centerline completely unobstructed end-to-end
                for (x in 0 until w) {
                    tiles[midY][x] = TileType.FLOOR.glyph
                    reservedSquares.add(GridPos(x, midY))
                }
                defaultSpawn = GridPos(1, midY)
            }
            RoomTemplateType.MARKETPLACE -> {
                // Open plaza perimeter with wide 3-tile street entrances on all 4 sides and clear cross-aisles
                for (dx in -1..1) {
                    val sx = (midX + dx).coerceIn(1, w - 2)
                    tiles[0][sx] = TileType.FLOOR.glyph
                    tiles[h - 1][sx] = TileType.FLOOR.glyph
                    reservedSquares.add(GridPos(sx, 0))
                    reservedSquares.add(GridPos(sx, 1))
                    reservedSquares.add(GridPos(sx, h - 1))
                    reservedSquares.add(GridPos(sx, h - 2))
                }
                for (dy in -1..1) {
                    val sy = (midY + dy).coerceIn(1, h - 2)
                    tiles[sy][0] = TileType.FLOOR.glyph
                    tiles[sy][w - 1] = TileType.FLOOR.glyph
                    reservedSquares.add(GridPos(0, sy))
                    reservedSquares.add(GridPos(1, sy))
                    reservedSquares.add(GridPos(w - 1, sy))
                    reservedSquares.add(GridPos(w - 2, sy))
                }
                // Keep central North-South & West-East market aisles clear
                for (y in 1 until h - 1) reservedSquares.add(GridPos(midX, y))
                for (x in 1 until w - 1) reservedSquares.add(GridPos(x, midY))
                defaultSpawn = GridPos(midX, h - 2)
            }
            RoomTemplateType.DUNGEON_WEAVE -> {
                // Carved winding corridors & interconnected chambers inside solid stone (#), NOT a square box
                for (y in 0 until h) {
                    for (x in 0 until w) tiles[y][x] = TileType.WALL.glyph
                }
                fun carveRect(x1: Int, y1: Int, x2: Int, y2: Int) {
                    val loX = minOf(x1, x2).coerceIn(1, w - 2)
                    val hiX = maxOf(x1, x2).coerceIn(1, w - 2)
                    val loY = minOf(y1, y2).coerceAtLeast(1).coerceAtMost(h - 2)
                    val hiY = maxOf(y1, y2).coerceAtLeast(1).coerceAtMost(h - 2)
                    for (cy in loY..hiY) {
                        for (cx in loX..hiX) {
                            tiles[cy][cx] = TileType.FLOOR.glyph
                        }
                    }
                }
                // 3-4 chambers arranged deterministically (varying horizontal/vertical orientation by seed parity)
                val flip = (seed and 1L) != 0L
                val cSouth = GridPos(midX, h - 3)
                val cLeft = GridPos(if (flip) w - 4 else 3, h / 2)
                val cRight = GridPos(if (flip) 3 else w - 4, (h / 2 - 1).coerceIn(2, h - 4))
                val cNorth = GridPos(midX, 3)

                // Carve 3x3 chambers + 2-tile-wide weaving L-corridors between them (never diagonal pinches!)
                carveRect(cSouth.x - 1, cSouth.y - 1, cSouth.x + 1, h - 2)
                carveRect(cLeft.x - 1, cLeft.y - 1, cLeft.x + 1, cLeft.y + 1)
                carveRect(cRight.x - 1, cRight.y - 1, cRight.x + 1, cRight.y + 1)
                carveRect(cNorth.x - 1, 1, cNorth.x + 1, cNorth.y + 1)

                // Winding corridor 1: south chamber -> side chamber 1
                carveRect(minOf(cSouth.x, cLeft.x), cSouth.y - 1, maxOf(cSouth.x, cLeft.x) + 1, cSouth.y)
                carveRect(cLeft.x, minOf(cSouth.y, cLeft.y), cLeft.x + 1, maxOf(cSouth.y, cLeft.y))
                // Winding corridor 2: side chamber 1 -> north chamber -> side chamber 2
                carveRect(cLeft.x, cNorth.y, cLeft.x + 1, cLeft.y)
                carveRect(minOf(cLeft.x, cNorth.x), cNorth.y, maxOf(cLeft.x, cNorth.x) + 1, cNorth.y + 1)
                carveRect(minOf(cNorth.x, cRight.x), cNorth.y, maxOf(cNorth.x, cRight.x) + 1, cNorth.y + 1)
                carveRect(cRight.x - 1, minOf(cNorth.y, cRight.y), cRight.x, maxOf(cNorth.y, cRight.y))

                // Doorway at south midX
                tiles[h - 1][midX] = TileType.FLOOR.glyph
                defaultSpawn = GridPos(midX, h - 2)
            }
            RoomTemplateType.WAREHOUSE -> {
                // Straight freight aisle from south doorway to north wall
                for (y in 1 until h - 1) {
                    reservedSquares.add(GridPos(midX, y))
                }
                defaultSpawn = GridPos(midX, h - 2)
            }
            RoomTemplateType.TAVERN_COMMON -> {
                // Optional alcoved interior spur along a non-corner side when tavern is wide enough
                if (w >= 11 && h >= 9) {
                    val spurX = if ((seed and 1L) == 0L) 3 else w - 4
                    tiles[h - 3][spurX] = TileType.WALL.glyph
                    tiles[h - 2][spurX] = TileType.WALL.glyph
                }
                defaultSpawn = GridPos(midX, h - 2)
            }
            else -> Unit
        }

        // 2. Carve doorways & merge exits
        val activeDoors = ArrayList<Triple<GridPos, GridPos, String>>()
        if (doorOverridePositions != null && doorOverridePositions.isNotEmpty()) {
            doorOverridePositions.forEach { (doorPos, overrideExit) ->
                tiles[doorPos.y][doorPos.x] = TileType.FLOOR.glyph
                val entryPos = GridPos(
                    x = doorPos.x + when {
                        doorPos.x <= 0 -> 1
                        doorPos.x >= w - 1 -> -1
                        else -> 0
                    },
                    y = doorPos.y + when {
                        doorPos.y <= 0 -> 1
                        doorPos.y >= h - 1 -> -1
                        else -> 0
                    }
                ).let { GridPos(it.x.coerceIn(1, w - 2), it.y.coerceIn(1, h - 2)) }
                tiles[entryPos.y][entryPos.x] = TileType.FLOOR.glyph
                reservedSquares.add(doorPos)
                reservedSquares.add(entryPos)
                exits.add(overrideExit)
                activeDoors.add(Triple(doorPos, entryPos, overrideExit.label))
            }
        } else if (roomType == RoomTemplateType.ALLEYWAY) {
            val westDoor = Triple(GridPos(0, midY), GridPos(1, midY), "West Street")
            val eastDoor = Triple(GridPos(w - 1, midY), GridPos(w - 2, midY), "East Street")
            val alleyDoors = listOf(westDoor, eastDoor)
            alleyDoors.forEachIndexed { idx, (doorPos, entryPos, fallbackLabel) ->
                tiles[doorPos.y][doorPos.x] = TileType.FLOOR.glyph
                tiles[entryPos.y][entryPos.x] = TileType.FLOOR.glyph
                reservedSquares.add(doorPos)
                reservedSquares.add(entryPos)
                val dest = connectedDestinations.getOrNull(idx)
                exits.add(
                    MapExit(
                        id = "exit_${locationId}_f${floorIndex}_$idx",
                        kind = MapExitKind.DOOR_OPEN,
                        x = doorPos.x,
                        y = doorPos.y,
                        label = if (dest != null) "To ${dest.second}" else fallbackLabel,
                        destLocationId = dest?.first.orEmpty(),
                        sourceFloorIndex = floorIndex
                    )
                )
                activeDoors.add(Triple(doorPos, entryPos, fallbackLabel))
            }
        } else {
            val doorSlots = listOf(
                Triple(GridPos(midX, h - 1), GridPos(midX, h - 2), "South Door"),
                Triple(GridPos(midX, 0), GridPos(midX, 1), "North Door"),
                Triple(GridPos(0, midY), GridPos(1, midY), "West Door"),
                Triple(GridPos(w - 1, midY), GridPos(w - 2, midY), "East Door")
            )
            val doorCount = connectedDestinations.size.coerceIn(1, doorSlots.size)
            doorSlots.take(doorCount).forEachIndexed { idx, (doorPos, entryPos, fallbackLabel) ->
                tiles[doorPos.y][doorPos.x] = TileType.FLOOR.glyph
                tiles[entryPos.y][entryPos.x] = TileType.FLOOR.glyph
                reservedSquares.add(doorPos)
                reservedSquares.add(entryPos)
                val deeperX = (entryPos.x + (entryPos.x - doorPos.x)).coerceIn(1, w - 2)
                val deeperY = (entryPos.y + (entryPos.y - doorPos.y)).coerceIn(1, h - 2)
                if (w >= 9 && h >= 9 && tiles[deeperY][deeperX] == TileType.FLOOR.glyph) {
                    reservedSquares.add(GridPos(deeperX, deeperY))
                }
                if (roomType == RoomTemplateType.DUNGEON_WEAVE) {
                    // Connect extra dungeon doorways smoothly to interior carved tiles
                    var cx = entryPos.x
                    var cy = entryPos.y
                    while (cx != midX || cy != midY) {
                        tiles[cy][cx] = TileType.FLOOR.glyph
                        if (cx < midX) cx++ else if (cx > midX) cx--
                        tiles[cy][cx] = TileType.FLOOR.glyph
                        if (cy < midY) cy++ else if (cy > midY) cy--
                    }
                }
                val dest = connectedDestinations.getOrNull(idx)
                exits.add(
                    MapExit(
                        id = "exit_${locationId}_f${floorIndex}_$idx",
                        kind = if (roomType == RoomTemplateType.MARKETPLACE) MapExitKind.DOOR_OPEN else MapExitKind.DOOR,
                        x = doorPos.x,
                        y = doorPos.y,
                        label = if (dest != null) "To ${dest.second}" else fallbackLabel,
                        destLocationId = dest?.first.orEmpty(),
                        sourceFloorIndex = floorIndex
                    )
                )
                activeDoors.add(Triple(doorPos, entryPos, fallbackLabel))
            }
        }

        val playerSpawn = if (activeDoors.isNotEmpty() && roomType != RoomTemplateType.ALLEYWAY) {
            activeDoors.first().second
        } else {
            defaultSpawn
        }
        reservedSquares.add(playerSpawn)

        val criticalWalkPoints = ArrayList<GridPos>().apply {
            add(playerSpawn)
            activeDoors.forEach { (doorPos, entryPos, _) ->
                add(doorPos)
                add(entryPos)
            }
        }

        // Merge extraExits (STAIRS_UP <, STAIRS_DOWN >, WINDOW :, extra DOOR +) cleanly
        for (ex in extraExits) {
            val exX = ex.x.coerceIn(0, w - 1)
            val exY = ex.y.coerceIn(0, h - 1)
            val normExit = ex.copy(x = exX, y = exY)
            if (ex.kind == MapExitKind.WINDOW) {
                // Exterior window stays on wall (#) while its immediate interior square is kept clear & reachable
                tiles[exY][exX] = TileType.WALL.glyph
                val inX = when {
                    exX == 0 -> 1
                    exX == w - 1 -> w - 2
                    else -> exX.coerceIn(1, w - 2)
                }
                val inY = when {
                    exY == 0 -> 1
                    exY == h - 1 -> h - 2
                    else -> exY.coerceIn(1, h - 2)
                }
                tiles[inY][inX] = TileType.FLOOR.glyph
                reservedSquares.add(GridPos(inX, inY))
                criticalWalkPoints.add(GridPos(inX, inY))
            } else {
                tiles[exY][exX] = TileType.FLOOR.glyph
                reservedSquares.add(GridPos(exX, exY))
                criticalWalkPoints.add(GridPos(exX, exY))
            }
            if (exits.none { it.x == normExit.x && it.y == normExit.y && it.kind == normExit.kind }) {
                exits.add(normExit)
            }
        }

        // 3. Determine item queue: validated Gemma proposal if non-empty, otherwise template defaults
        val itemsToPlace = if (proposedItems.isNotEmpty()) {
            proposedItems.filter { it.catalogId in FurnitureCatalog.validIds && it.count > 0 }
        } else {
            defaultItemsForTemplate(roomType)
        }.ifEmpty { defaultItemsForTemplate(roomType) }

        val expandedSpecs = ArrayList<FurnitureCatalogSpec>()
        for (item in itemsToPlace) {
            val spec = FurnitureCatalog.entries[item.catalogId] ?: continue
            repeat(item.count.coerceIn(1, MAX_COUNT_PER_CATALOG_ITEM)) {
                if (expandedSpecs.size < MAX_TOTAL_PROPOSED_ITEMS) {
                    expandedSpecs.add(spec)
                }
            }
        }
        val orderedSpecs = expandedSpecs.sortedBy { spec ->
            when (spec.placementRule) {
                FurniturePlacementRule.WALL_HUG -> 0
                FurniturePlacementRule.CORNER -> 1
                FurniturePlacementRule.INTERIOR -> 2
                FurniturePlacementRule.NEAR_COMPANION -> 3
            }
        }

        val baseRows = tiles.map { String(it) }
        val placedObjects = ArrayList<FurnitureObject>()
        val occupiedSquares = HashSet<GridPos>()
        val countsByCatalog = HashMap<String, Int>()

        for (spec in orderedSpecs) {
            val idxForCat = (countsByCatalog[spec.catalogId] ?: 0) + 1
            val candidates = buildCandidatesForSpec(
                spec = spec,
                width = w,
                height = h,
                tiles = tiles,
                placedObjects = placedObjects,
                rng = rng
            )

            var chosen: FurnitureObject? = null
            for (cand in candidates) {
                val obj = cand.copy(
                    id = "${locationId}_f${floorIndex}_${spec.catalogId}_$idxForCat",
                    name = FurnitureCatalog.displayNameFor(spec, skin)
                )
                val footprint = obj.occupiedSquares()

                val validBoundsAndClear = footprint.all { sq ->
                    sq.x in 1 until (w - 1) &&
                        sq.y in 1 until (h - 1) &&
                        tiles[sq.y][sq.x] == TileType.FLOOR.glyph &&
                        sq !in reservedSquares &&
                        sq !in occupiedSquares
                }
                if (!validBoundsAndClear) continue

                if (obj.blocksMovement) {
                    val trialGrid = BattleGrid(
                        width = w,
                        height = h,
                        rows = baseRows,
                        locationName = locationName,
                        feetPerSquare = 5,
                        objects = placedObjects + obj
                    )
                    if (!verifyRoomConnectivity(trialGrid, playerSpawn, criticalWalkPoints)) {
                        continue
                    }
                }

                chosen = obj
                break
            }

            if (chosen != null) {
                placedObjects.add(chosen)
                occupiedSquares.addAll(chosen.occupiedSquares())
                countsByCatalog[spec.catalogId] = idxForCat
            }
        }

        val finalGrid = BattleGrid(
            width = w,
            height = h,
            rows = baseRows,
            locationName = locationName,
            feetPerSquare = 5,
            objects = placedObjects
        )

        val placedNpcs = syncNpcsOntoRoomGrid(
            grid = finalGrid,
            playerX = playerSpawn.x,
            playerY = playerSpawn.y,
            presentEntities = presentNpcs,
            existingTokens = emptyList()
        )

        return ActiveRoomMapState(
            mapId = mapId,
            campaignId = campaignId,
            locationId = locationId,
            locationName = locationName,
            floorIndex = floorIndex,
            roomType = roomType.name,
            seed = seed,
            grid = finalGrid,
            playerX = playerSpawn.x,
            playerY = playerSpawn.y,
            playerElevatedObjectId = "",
            npcs = placedNpcs,
            exits = exits
        )
    }

    /**
     * Generates deterministic shuffled candidate placements honoring [FurniturePlacementRule].
     */
    private val siteProposalCache = LinkedHashMap<String, List<FurnitureProposalItem>>()

    private fun computeFnvSeed(key: String): Long {
        var h = -3750763034362895579L
        for (ch in key) {
            h = h xor ch.code.toLong()
            h *= 1099511628211L
        }
        return h
    }

    private suspend fun getCachedSiteFurniture(
        archetype: RoomArchetype,
        locationName: String,
        description: String,
        skin: CampaignSkin,
        llmProposalCall: (suspend (systemPrompt: String, userPrompt: String) -> String)?
    ): List<FurnitureProposalItem> {
        val skinKey = "${skin.currencySingular}|${skin.species.firstOrNull().orEmpty()}"
        val key = "${archetype.id}|$skinKey"
        synchronized(siteProposalCache) {
            siteProposalCache[key]?.let { return it }
        }
        val items = if (llmProposalCall != null) {
            try {
                val (sys, usr) = buildFurnitureProposalPrompts(
                    locationName = "$locationName (${archetype.id})",
                    roomType = RoomTemplateType.TAVERN_COMMON,
                    sceneDescription = description
                )
                val raw = llmProposalCall(sys, usr)
                parseFurnitureProposal(raw)
            } catch (_: Exception) {
                emptyList()
            }
        } else {
            emptyList()
        }
        synchronized(siteProposalCache) {
            if (siteProposalCache.size >= 48) {
                siteProposalCache.entries.firstOrNull()?.let { siteProposalCache.remove(it.key) }
            }
            siteProposalCache[key] = items
        }
        return items
    }

    private suspend fun persistSiteSpace(
        state: ActiveRoomMapState,
        roomMapDao: RoomMapDao
    ) {
        roomMapDao.save(state.toEntity())
    }

    /**
     * Episode rooms are single rooms, not multi-space sites. Each bound episode location gets
     * exactly one map, with inside room doors on separate walls and the street door on the south wall.
     */
    private suspend fun resolveOrCreateEpisodeRoom(
        campaignId: String,
        location: LocationEntity,
        roomMapDao: RoomMapDao,
        storyDao: StoryDao,
        skin: CampaignSkin
    ): ActiveRoomMapState {
        val locId = location.id
        val locName = location.name.ifBlank { "Room" }
        val desc = location.baseDescription.ifBlank { location.region }
        val roomType = RoomTemplateType.infer(locName, desc, location.layoutType)
        val seed = computeRoomSeed(campaignId, locId, 0, roomType)
        val mapId = "rm_${campaignId}_${locId}_f0"
        val existing = roomMapDao.getById(mapId)
        if (existing != null) {
            val loaded = ActiveRoomMapState.fromEntity(existing, locName)
            if (loaded != null) {
                val synced = syncEpisodeLocationExits(campaignId, loaded, storyDao)
                if (synced != loaded) roomMapDao.save(synced.toEntity())
                return synced
            }
        }

        val allLocs = storyDao.getLocations(campaignId)
        val locById = allLocs.associateBy { it.id }
        val edges = storyDao.getEdges(campaignId)
        val townLoc = allLocs.firstOrNull { EpisodeTownMap.isExteriorLocation(it) }
        val neighborEdges = edges.filter { !it.hidden && (it.fromId == locId || it.toId == locId) }
        val internalByDest = LinkedHashMap<String, LocationEdgeEntity>()
        var townEdge: LocationEdgeEntity? = null
        for (e in neighborEdges) {
            val otherId = if (e.fromId == locId) e.toId else e.fromId
            if (otherId == locId) continue
            if (townLoc != null && otherId == townLoc.id) {
                townEdge = e
                continue
            }
            internalByDest.putIfAbsent(otherId, e)
        }

        val w = roomType.defaultWidth
        val h = roomType.defaultHeight
        val midX = (w / 2).coerceIn(2, w - 3)
        val midY = (h / 2).coerceIn(2, h - 3)
        val usedPositions = HashSet<GridPos>()
        val doorOverrides = ArrayList<Pair<GridPos, MapExit>>()
        fun addDoor(pos: GridPos, destLoc: LocationEntity, kind: MapExitKind, locked: Boolean) {
            if (!usedPositions.add(pos)) return
            val label = if (locked) "${destLoc.name} (Locked)" else destLoc.name
            doorOverrides.add(
                pos to MapExit(
                    id = "exit_${locId}_loc_${destLoc.id}",
                    kind = kind,
                    x = pos.x,
                    y = pos.y,
                    label = label,
                    destLocationId = destLoc.id,
                    sourceFloorIndex = 0
                )
            )
        }

        // Street door on the south wall, apart from inside room doors.
        if (townLoc != null && townEdge != null) {
            addDoor(GridPos(midX, h - 1), townLoc, MapExitKind.DOOR_OPEN, townEdge.locked)
        }
        val internalSlots = listOf(
            GridPos(midX, 0),
            GridPos(0, midY),
            GridPos(w - 1, midY),
            GridPos((midX - 2).coerceIn(2, w - 3), 0),
            GridPos((midX + 2).coerceIn(2, w - 3), 0),
            GridPos(0, (midY - 2).coerceIn(2, h - 3)),
            GridPos(0, (midY + 2).coerceIn(2, h - 3)),
            GridPos(w - 1, (midY - 2).coerceIn(2, h - 3)),
            GridPos(w - 1, (midY + 2).coerceIn(2, h - 3))
        )
        var slotIdx = 0
        for ((destId, edge) in internalByDest) {
            val destLoc = locById[destId] ?: continue
            while (slotIdx < internalSlots.size && internalSlots[slotIdx] in usedPositions) slotIdx++
            if (slotIdx >= internalSlots.size) break
            addDoor(internalSlots[slotIdx++], destLoc, MapExitKind.DOOR, edge.locked)
        }

        val presentNpcs = storyDao.getNpcs(campaignId).filter {
            it.status == "ALIVE" &&
                (it.lastSeenLocationId == locId || (it.lastSeenLocationId.isBlank() && it.homeLocationId == locId))
        }
        val generated = generateRoomLayout(
            mapId = mapId,
            campaignId = campaignId,
            locationId = locId,
            locationName = locName,
            floorIndex = 0,
            roomType = roomType,
            width = w,
            height = h,
            seed = seed,
            skin = skin,
            connectedDestinations = emptyList(),
            presentNpcs = presentNpcs,
            doorOverridePositions = doorOverrides.ifEmpty { null }
        )
        roomMapDao.save(generated.toEntity())
        if (location.layoutNotes.isBlank()) {
            val summary = buildLayoutNotesSummary(roomType, generated.grid, generated.exits)
            if (summary.isNotBlank()) storyDao.saveLocation(location.copy(layoutNotes = summary))
        }
        return generated
    }

    /**
     * Resolves or procedurally generates the entry space of a multi-space site
     * (open floor plan, deterministic hallway, linked side rooms, or bounded outdoor arena).
     */
    suspend fun resolveOrCreateSiteSpace(
        campaignId: String,
        location: LocationEntity?,
        floorIndex: Int = 0,
        roomMapDao: RoomMapDao,
        storyDao: StoryDao,
        campaignDao: CampaignDao? = null,
        skin: CampaignSkin = CampaignSkin.defaultFantasy(),
        purpose: String = "",
        enemyCount: Int = 0,
        llmProposalCall: (suspend (systemPrompt: String, userPrompt: String) -> String)? = null
    ): ActiveRoomMapState? {
        val locId = location?.id ?: "${campaignId}_site"
        if (floorIndex != 0) {
            return resolveOrCreateRoomMap(
                campaignId = campaignId,
                location = location,
                floorIndex = floorIndex,
                roomMapDao = roomMapDao,
                storyDao = storyDao,
                campaignDao = campaignDao,
                skin = skin,
                llmProposalCall = llmProposalCall
            )
        }
        val stateForEpisode = storyDao.getState(campaignId)
        val flagsForEpisode = runCatching {
            org.json.JSONObject(stateForEpisode?.flags.orEmpty())
        }.getOrDefault(org.json.JSONObject())
        if (location != null && EpisodeRunner.isActiveEpisodeLocation(flagsForEpisode, location.id)) {
            return resolveOrCreateEpisodeRoom(
                campaignId = campaignId,
                location = location,
                roomMapDao = roomMapDao,
                storyDao = storyDao,
                skin = skin
            )
        }
        val locName = location?.name ?: "Area"
        val existingList = roomMapDao.getAllForCampaign(campaignId).filter { it.locationId == locId }
        val existingEntry = existingList.firstOrNull { it.floorIndex == 0 && it.siteId.isNotBlank() }
        if (existingEntry != null) {
            val parsed = ActiveRoomMapState.fromEntity(existingEntry, locName)
            if (parsed != null) {
                val synced = syncEpisodeLocationExits(campaignId, parsed, storyDao)
                if (synced != parsed) roomMapDao.save(synced.toEntity())
                return synced
            }
        }
        val existingLegacy = roomMapDao.getById("${campaignId}_${locId}_fl0")
        if (existingLegacy != null) {
            val parsed = ActiveRoomMapState.fromEntity(existingLegacy, locName)
            if (parsed != null) {
                val synced = syncEpisodeLocationExits(campaignId, parsed, storyDao)
                if (synced != parsed) roomMapDao.save(synced.toEntity())
                return synced
            }
        }

        val seed = computeFnvSeed("site|$campaignId|$locId|$purpose")
        val site = SiteLayoutEngine.buildSiteSpec(
            campaignId = campaignId,
            location = location,
            skin = skin,
            seed = seed,
            purpose = purpose,
            enemyCount = enemyCount
        )
        val entrySpace = site.spaces.firstOrNull { it.spaceId == site.entrySpaceId } ?: site.spaces.first()
        val existingSpaceEntity = roomMapDao.getById(entrySpace.spaceId)
        if (existingSpaceEntity != null) {
            val parsed = ActiveRoomMapState.fromEntity(existingSpaceEntity, entrySpace.name)
            if (parsed != null) {
                val synced = syncEpisodeLocationExits(campaignId, parsed, storyDao)
                if (synced != parsed) roomMapDao.save(synced.toEntity())
                return synced
            }
        }

        val allNpcs = storyDao.getNpcs(campaignId)
        val presentNpcs = allNpcs.filter {
            it.lastSeenLocationId == locId || (it.lastSeenLocationId.isBlank() && it.homeLocationId == locId)
        }
        val arch = RoomArchetypes.get(entrySpace.archetypeId)
        val proposed = getCachedSiteFurniture(
            archetype = arch,
            locationName = entrySpace.name,
            description = location?.baseDescription.orEmpty(),
            skin = skin,
            llmProposalCall = llmProposalCall
        )
        val state = RoomGenerator.generateSpace(
            site = site,
            space = entrySpace,
            seed = seed,
            skin = skin,
            presentNpcs = presentNpcs,
            proposedItems = proposed
        )
        val synced = syncEpisodeLocationExits(campaignId, state, storyDao)
        persistSiteSpace(synced, roomMapDao)
        return synced
    }

    /**
     * Lazily generates a linked site space (or town outskirts clearing) by [targetSpaceId].
     */
    suspend fun ensureLinkedSiteSpace(
        campaignId: String,
        targetSpaceId: String,
        location: LocationEntity?,
        roomMapDao: RoomMapDao,
        storyDao: StoryDao,
        skin: CampaignSkin = CampaignSkin.defaultFantasy(),
        llmProposalCall: (suspend (systemPrompt: String, userPrompt: String) -> String)? = null
    ): ActiveRoomMapState? {
        if (targetSpaceId.isBlank()) return null
        val locName = location?.name ?: "Room"
        val existing = roomMapDao.getById(targetSpaceId)
        if (existing != null) {
            val parsed = ActiveRoomMapState.fromEntity(existing, locName)
            if (parsed != null) return parsed
        }
        val locId = location?.id ?: targetSpaceId.removePrefix("site_${campaignId}_").substringBefore("_")
        val seed = computeFnvSeed("site|$campaignId|$locId|")
        val site = SiteLayoutEngine.buildSiteSpec(
            campaignId = campaignId,
            location = location,
            skin = skin,
            seed = seed
        )
        val matched = site.spaces.firstOrNull { it.spaceId == targetSpaceId }
        val space = if (matched != null) {
            matched
        } else if (targetSpaceId.endsWith("_outskirts")) {
            val (ow, oh) = RoomArchetypes.outdoorSizeFor(enemyCount = 1, isPoi = true)
            val boundary = RoomArchetypes.inferBoundaryKind(location?.terrain.orEmpty(), location?.name.orEmpty(), "")
            SpaceSpec(
                spaceId = targetSpaceId,
                name = "${location?.name ?: "Town"} Outskirts",
                kind = SpaceKind.OUTDOOR,
                archetypeId = "outdoor_clearing",
                floorIndex = 0,
                width = ow,
                height = oh,
                boundary = boundary
            )
        } else {
            return null
        }

        val spaceSeed = computeFnvSeed("space|$campaignId|$targetSpaceId")
        val allNpcs = storyDao.getNpcs(campaignId)
        val presentNpcs = if (space.spaceId == site.entrySpaceId) {
            allNpcs.filter {
                it.lastSeenLocationId == locId || (it.lastSeenLocationId.isBlank() && it.homeLocationId == locId)
            }
        } else {
            emptyList()
        }
        val arch = RoomArchetypes.get(space.archetypeId)
        val proposed = getCachedSiteFurniture(
            archetype = arch,
            locationName = space.name,
            description = location?.baseDescription.orEmpty(),
            skin = skin,
            llmProposalCall = llmProposalCall
        )
        val effectiveSite = if (matched != null) site else site.copy(spaces = listOf(space))
        val returnExits = if (targetSpaceId.endsWith("_outskirts")) {
            val townEntity = roomMapDao.getAllForCampaign(campaignId)
                .firstOrNull { it.locationId == locId && it.floorIndex == 0 && !it.id.endsWith("_outskirts") }
            val townState = townEntity?.let { ActiveRoomMapState.fromEntity(it, locName) }
            if (townState != null) {
                listOf(
                    MapExit(
                        id = "${targetSpaceId}_to_town",
                        kind = MapExitKind.DOOR_OPEN,
                        x = space.width / 2,
                        y = 0,
                        label = "Back to ${location?.name ?: "Town"}",
                        destLocationId = locId,
                        destMapId = townState.mapId,
                        destX = (townState.grid.width - 2).coerceAtLeast(1),
                        destY = townState.grid.height / 2,
                        sourceFloorIndex = 0
                    )
                )
            } else emptyList()
        } else {
            emptyList()
        }
        val state = RoomGenerator.generateSpace(
            site = effectiveSite,
            space = space,
            seed = spaceSeed,
            skin = skin,
            presentNpcs = presentNpcs,
            proposedItems = proposed,
            externalExits = returnExits
        )
        persistSiteSpace(state, roomMapDao)
        return state
    }

    internal fun buildCandidatesForSpec(
        spec: FurnitureCatalogSpec,
        width: Int,
        height: Int,
        tiles: Array<CharArray>,
        placedObjects: List<FurnitureObject>,
        rng: Random
    ): List<FurnitureObject> {
        fun makeObj(
            gx: Int,
            gy: Int,
            fw: Int,
            fh: Int,
            wFt: Float,
            dFt: Float,
            anchor: SubCellAnchor
        ): FurnitureObject = FurnitureObject(
            id = "cand",
            catalogId = spec.catalogId,
            name = spec.fantasyName,
            asciiTag = spec.asciiTag,
            gridX = gx,
            gridY = gy,
            widthFeet = wFt,
            depthFeet = dFt,
            footprintW = fw,
            footprintH = fh,
            anchor = anchor,
            blocksMovement = spec.blocksMovement,
            grantsCover = spec.grantsCover,
            climbable = spec.climbable,
            climbDc = spec.climbDc,
            interactable = spec.interactable,
            interactionVerb = spec.interactionVerb
        )

        val cornerCandidates = mutableListOf<FurnitureObject>().apply {
            if (spec.footprintW == 1 && spec.footprintH == 1) {
                add(makeObj(1, 1, 1, 1, spec.widthFeet, spec.depthFeet, SubCellAnchor.TOP_LEFT))
                add(makeObj(width - 2, 1, 1, 1, spec.widthFeet, spec.depthFeet, SubCellAnchor.TOP_RIGHT))
                add(makeObj(1, height - 2, 1, 1, spec.widthFeet, spec.depthFeet, SubCellAnchor.BOTTOM_LEFT))
                add(makeObj(width - 2, height - 2, 1, 1, spec.widthFeet, spec.depthFeet, SubCellAnchor.BOTTOM_RIGHT))
            }
        }

        val wallCandidates = mutableListOf<FurnitureObject>().apply {
            for (x in 1..(width - 1 - spec.footprintW)) {
                if ((0 until spec.footprintW).all { dx -> tiles[0][x + dx] == TileType.WALL.glyph }) {
                    add(makeObj(x, 1, spec.footprintW, spec.footprintH, spec.widthFeet, spec.depthFeet, SubCellAnchor.NORTH_EDGE))
                }
                if ((0 until spec.footprintW).all { dx -> tiles[height - 1][x + dx] == TileType.WALL.glyph }) {
                    add(makeObj(x, height - 1 - spec.footprintH, spec.footprintW, spec.footprintH, spec.widthFeet, spec.depthFeet, SubCellAnchor.SOUTH_EDGE))
                }
            }
            val vFw = if (spec.canRotateVertical) spec.footprintH else spec.footprintW
            val vFh = if (spec.canRotateVertical) spec.footprintW else spec.footprintH
            val vWFt = if (spec.canRotateVertical) spec.depthFeet else spec.widthFeet
            val vDFt = if (spec.canRotateVertical) spec.widthFeet else spec.depthFeet
            for (y in 1..(height - 1 - vFh)) {
                if ((0 until vFh).all { dy -> tiles[y + dy][0] == TileType.WALL.glyph }) {
                    add(makeObj(1, y, vFw, vFh, vWFt, vDFt, SubCellAnchor.WEST_EDGE))
                }
                if ((0 until vFh).all { dy -> tiles[y + dy][width - 1] == TileType.WALL.glyph }) {
                    add(makeObj(width - 1 - vFw, y, vFw, vFh, vWFt, vDFt, SubCellAnchor.EAST_EDGE))
                }
            }
            // Support interior wall-hugging slots too (important for ALLEYWAY and DUNGEON_WEAVE!)
            for (y in 2 until (height - 1 - spec.footprintH)) {
                for (x in 1..(width - 1 - spec.footprintW)) {
                    val northWall = (0 until spec.footprintW).all { dx -> tiles[y - 1][x + dx] == TileType.WALL.glyph }
                    val southWall = (0 until spec.footprintW).all { dx -> tiles[y + spec.footprintH][x + dx] == TileType.WALL.glyph }
                    if (northWall) add(makeObj(x, y, spec.footprintW, spec.footprintH, spec.widthFeet, spec.depthFeet, SubCellAnchor.NORTH_EDGE))
                    if (southWall) add(makeObj(x, y, spec.footprintW, spec.footprintH, spec.widthFeet, spec.depthFeet, SubCellAnchor.SOUTH_EDGE))
                }
            }
        }

        val interiorCandidates = mutableListOf<FurnitureObject>().apply {
            val minX = if (width >= 9) 2 else 1
            val maxX = (width - 1 - spec.footprintW - (if (width >= 9) 1 else 0)).coerceAtLeast(minX)
            val minY = if (height >= 9) 2 else 1
            val maxY = (height - 1 - spec.footprintH - (if (height >= 9) 1 else 0)).coerceAtLeast(minY)
            for (y in minY..maxY) {
                for (x in minX..maxX) {
                    add(makeObj(x, y, spec.footprintW, spec.footprintH, spec.widthFeet, spec.depthFeet, SubCellAnchor.CENTER))
                }
            }
        }

        return when (spec.placementRule) {
            FurniturePlacementRule.CORNER -> {
                cornerCandidates.shuffled(rng) + wallCandidates.shuffled(rng) + interiorCandidates.shuffled(rng)
            }
            FurniturePlacementRule.WALL_HUG -> {
                wallCandidates.shuffled(rng) + interiorCandidates.shuffled(rng)
            }
            FurniturePlacementRule.INTERIOR -> {
                interiorCandidates.shuffled(rng) + wallCandidates.shuffled(rng)
            }
            FurniturePlacementRule.NEAR_COMPANION -> {
                val nearList = mutableListOf<FurnitureObject>()
                val companions = spec.companionCatalogIds.flatMap { cid ->
                    placedObjects.filter { it.catalogId == cid }
                }
                val seen = HashSet<GridPos>()
                for (comp in companions) {
                    val compSquares = comp.occupiedSquares()
                    val adjCandidates = mutableListOf<Pair<GridPos, SubCellAnchor>>()
                    for (sq in compSquares) {
                        val neighbors = listOf(
                            GridPos(sq.x - 1, sq.y) to SubCellAnchor.EAST_EDGE,
                            GridPos(sq.x + 1, sq.y) to SubCellAnchor.WEST_EDGE,
                            GridPos(sq.x, sq.y - 1) to SubCellAnchor.SOUTH_EDGE,
                            GridPos(sq.x, sq.y + 1) to SubCellAnchor.NORTH_EDGE
                        )
                        for ((nPos, anchorTowardComp) in neighbors) {
                            if (nPos.x in 1 until (width - 1) && nPos.y in 1 until (height - 1) && seen.add(nPos)) {
                                val finalAnchor = when {
                                    nPos.y == 1 && nPos.x == 1 -> SubCellAnchor.TOP_LEFT
                                    nPos.y == 1 && nPos.x == width - 2 -> SubCellAnchor.TOP_RIGHT
                                    nPos.y == height - 2 && nPos.x == 1 -> SubCellAnchor.BOTTOM_LEFT
                                    nPos.y == height - 2 && nPos.x == width - 2 -> SubCellAnchor.BOTTOM_RIGHT
                                    else -> anchorTowardComp
                                }
                                adjCandidates.add(nPos to finalAnchor)
                            }
                        }
                    }
                    adjCandidates.shuffle(rng)
                    for ((pos, anchor) in adjCandidates) {
                        nearList.add(makeObj(pos.x, pos.y, spec.footprintW, spec.footprintH, spec.widthFeet, spec.depthFeet, anchor))
                    }
                }
                nearList + cornerCandidates.shuffled(rng) + wallCandidates.shuffled(rng) + interiorCandidates.shuffled(rng)
            }
        }
    }

    /**
     * Approved Phase 0 / Phase 3 window fall rule:
     * - Ground floor (`sourceFloorIndex <= 0`): `0` fall damage.
     * - Upper floors (`sourceFloorIndex >= 1`): `1d6` bludgeoning per floor above ground (`max 6d6`),
     *   with a DC 12 DEX (Acrobatics) check to halve damage (rounded down).
     */
    fun resolveWindowFallDamage(
        sourceFloorIndex: Int,
        sheet: CharacterSheet,
        random: Random = Random.Default
    ): WindowFallResult {
        if (sourceFloorIndex <= 0) {
            return WindowFallResult(
                floorDropped = 0,
                diceRolled = 0,
                rawDamage = 0,
                acrobaticsRoll = 0,
                acrobaticsMod = 0,
                acrobaticsTotal = 0,
                acrobaticsPassed = true,
                finalDamage = 0,
                updatedSheet = sheet,
                message = "You slip safely out the ground-floor window (0 fall damage)."
            )
        }
        val dice = sourceFloorIndex.coerceIn(1, 6)
        var rawDmg = 0
        repeat(dice) {
            rawDmg += random.nextInt(1, 7)
        }
        val modInfo = RollEngine.modifierFor(sheet, "Acrobatics")
        val d20 = random.nextInt(1, 21)
        val total = d20 + modInfo.modifier
        val passed = total >= 12
        val finalDmg = if (passed) rawDmg / 2 else rawDmg
        val updated = sheet.withHpChange(-finalDmg)
        val modSign = if (modInfo.modifier >= 0) "+${modInfo.modifier}" else "${modInfo.modifier}"
        val outcomeTag = if (passed) "Pass - halved" else "Fail"
        val msg = "Climbed out Floor ${sourceFloorIndex + 1} window: Acrobatics $d20$modSign=$total vs DC 12 ($outcomeTag), took $finalDmg bludgeoning damage (${updated.hp}/${updated.hpMax} HP)."
        return WindowFallResult(
            floorDropped = sourceFloorIndex,
            diceRolled = dice,
            rawDamage = rawDmg,
            acrobaticsRoll = d20,
            acrobaticsMod = modInfo.modifier,
            acrobaticsTotal = total,
            acrobaticsPassed = passed,
            finalDamage = finalDmg,
            updatedSheet = updated,
            message = msg
        )
    }

    /**
     * Traverses a linked [MapExit] (`DOOR`, `STAIRS_UP`, `STAIRS_DOWN`, or `WINDOW`) directly between
     * persisted [RoomMapEntity] maps, updating player landing coordinates, active map ID, and window fall damage.
     */
    suspend fun traverseMapExit(
        currentMap: ActiveRoomMapState,
        exit: MapExit,
        roomMapDao: RoomMapDao,
        storyDao: StoryDao,
        sheet: CharacterSheet?,
        random: Random = Random.Default,
        storyRepository: StoryRepository? = null
    ): ExitTraversalResult {
        if (exit.destMapId.isBlank()) {
            return ExitTraversalResult(
                moved = false,
                destinationMap = null,
                updatedSheet = sheet,
                message = ""
            )
        }
        val destEntity = roomMapDao.getById(exit.destMapId)
            ?: return ExitTraversalResult(
                moved = false,
                destinationMap = null,
                updatedSheet = sheet,
                message = "The way to ${exit.label} is not mapped yet."
            )
        val destMap = ActiveRoomMapState.fromEntity(destEntity, exit.label)
            ?: return ExitTraversalResult(
                moved = false,
                destinationMap = null,
                updatedSheet = sheet,
                message = "Could not load ${exit.label}."
            )

        val desiredX = if (exit.destX in 0 until destMap.grid.width) exit.destX else destMap.playerX
        val desiredY = if (exit.destY in 0 until destMap.grid.height) exit.destY else destMap.playerY
        val landPos = if (destMap.grid.isPassable(desiredX, desiredY)) {
            GridPos(desiredX, desiredY)
        } else {
            nearestPassableTile(destMap.grid, desiredX, desiredY) ?: GridPos(destMap.playerX, destMap.playerY)
        }

        val fallResult = if (exit.kind == MapExitKind.WINDOW && sheet != null) {
            resolveWindowFallDamage(exit.sourceFloorIndex, sheet, random)
        } else {
            null
        }

        val updatedDest = destMap.copy(
            playerX = landPos.x,
            playerY = landPos.y,
            playerElevatedObjectId = ""
        )
        roomMapDao.save(updatedDest.toEntity())

        val st = storyDao.getState(currentMap.campaignId)
        if (st != null) {
            val allLocs = storyDao.getLocations(currentMap.campaignId)
            val destLoc = exit.destLocationId.takeIf { it.isNotBlank() }?.let { dl ->
                allLocs.firstOrNull { it.id == dl }
            }
            if (destLoc != null && !destLoc.visited) {
                storyDao.saveLocation(destLoc.copy(visited = true))
            }
            val flagUpdater: (StoryStateEntity, org.json.JSONObject) -> StoryStateEntity = { stateNow, fl ->
                NestedFlagsCodec.setActiveRoomMapId(fl, updatedDest.mapId)
                if (destLoc != null) {
                    val entered = fl.optJSONArray("enteredLocIds") ?: org.json.JSONArray()
                    val already = (0 until entered.length()).any { entered.optString(it) == destLoc.id }
                    if (!already) {
                        entered.put(destLoc.id)
                        fl.put("enteredLocIds", entered)
                    }
                }
                stateNow
            }
            if (storyRepository != null) {
                storyRepository.movePlayerTo(currentMap.campaignId, destLoc?.id.orEmpty(), flagUpdater)
            } else {
                StoryRepository.updateLocationDirect(storyDao, currentMap.campaignId, destLoc?.id.orEmpty(), flagUpdater)
            }
        }

        val msg = when {
            fallResult != null -> fallResult.message
            exit.kind == MapExitKind.STAIRS_UP -> "Climbed stairs up to ${updatedDest.locationName} (Floor ${updatedDest.floorIndex + 1})."
            exit.kind == MapExitKind.STAIRS_DOWN -> "Descended stairs to ${updatedDest.locationName} (Floor ${updatedDest.floorIndex + 1})."
            else -> "Entered ${updatedDest.locationName}."
        }
        return ExitTraversalResult(
            moved = true,
            destinationMap = updatedDest,
            updatedSheet = fallResult?.updatedSheet ?: sheet,
            fallResult = fallResult,
            message = msg
        )
    }

    private fun nearestPassableTile(grid: BattleGrid, targetX: Int, targetY: Int): GridPos? {
        var best: GridPos? = null
        var bestDist = Int.MAX_VALUE
        for (y in 0 until grid.height) {
            for (x in 0 until grid.width) {
                if (!grid.isPassable(x, y)) continue
                val d = BattleMap.chebyshevDistance(x, y, targetX, targetY)
                if (d < bestDist) {
                    bestDist = d
                    best = GridPos(x, y)
                }
            }
        }
        return best
    }

    /**
     * Runs ONE [BattleMap.computeDistanceField] pass from [spawn] to verify:
     * 1. Every critical exit (or interior adjacent tile for wall windows) is reachable.
     * 2. No passable interior floor square is cut off into an unreachable pocket.
     */
    internal fun verifyRoomConnectivity(
        grid: BattleGrid,
        spawn: GridPos,
        criticalPoints: List<GridPos>
    ): Boolean {
        if (!grid.isPassable(spawn.x, spawn.y)) return false
        val field = BattleMap.computeDistanceField(grid, spawn.x, spawn.y, blocked = emptySet())
        for (pt in criticalPoints) {
            if (!grid.isPassable(pt.x, pt.y) || !field.isReachable(pt.x, pt.y)) return false
        }
        for (y in 1 until grid.height - 1) {
            for (x in 1 until grid.width - 1) {
                if (grid.isPassable(x, y) && !field.isReachable(x, y)) return false
            }
        }
        return true
    }

    /**
     * Generates a concise, grounded description of the saved furniture layout for [LocationEntity.layoutNotes],
     * ensuring Gemma narrates strictly from saved room state.
     */
    fun buildLayoutNotesSummary(
        roomType: RoomTemplateType,
        grid: BattleGrid,
        exits: List<MapExit>
    ): String {
        val wFt = grid.width * grid.feetPerSquare
        val hFt = grid.height * grid.feetPerSquare
        val itemParts = grid.objects.map { obj ->
            val posDesc = describePosition(obj, grid.width, grid.height)
            "${obj.name} ($posDesc)"
        }
        val exitParts = exits.map { ex ->
            val side = when {
                ex.y <= 0 -> "north wall"
                ex.y >= grid.height - 1 -> "south wall"
                ex.x <= 0 -> "west wall"
                ex.x >= grid.width - 1 -> "east wall"
                else -> "interior"
            }
            "${ex.label} ($side)"
        }
        return buildString {
            append("${roomType.label} (${wFt}x${hFt} ft)")
            if (itemParts.isNotEmpty()) {
                append(": ").append(itemParts.joinToString(", "))
            }
            if (exitParts.isNotEmpty()) {
                append(". Exits: ").append(exitParts.joinToString(", "))
            }
            append(".")
        }
    }

    private fun describePosition(obj: FurnitureObject, width: Int, height: Int): String {
        val nearNorth = obj.gridY <= 1
        val nearSouth = obj.gridY + obj.footprintH - 1 >= height - 2
        val nearWest = obj.gridX <= 1
        val nearEast = obj.gridX + obj.footprintW - 1 >= width - 2
        return when {
            nearNorth && nearWest && obj.footprintW == 1 && obj.footprintH == 1 -> "northwest corner"
            nearNorth && nearEast && obj.footprintW == 1 && obj.footprintH == 1 -> "northeast corner"
            nearSouth && nearWest && obj.footprintW == 1 && obj.footprintH == 1 -> "southwest corner"
            nearSouth && nearEast && obj.footprintW == 1 && obj.footprintH == 1 -> "southeast corner"
            nearNorth -> "north wall"
            nearSouth -> "south wall"
            nearWest -> "west wall"
            nearEast -> "east wall"
            else -> "center floor"
        }
    }
}
