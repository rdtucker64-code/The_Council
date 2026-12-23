package com.dmgallery.campfire.dnd

import com.dmgallery.campfire.BattleMap
import com.dmgallery.campfire.LocationEntity
import com.dmgallery.campfire.TileType

enum class SpaceKind {
    ROOM,
    HALLWAY,
    OPEN_AREA,
    COURTYARD,
    OUTDOOR,
    CAVE_CHAMBER,
    STAIRWELL
}

enum class BoundaryKind(val tileType: TileType) {
    WALLS(TileType.WALL),
    FENCE(TileType.FENCE),
    TREELINE(TileType.TREE),
    CLIFF(TileType.CLIFF),
    WATER(TileType.WATER)
}

/**
 * Deterministic building classifications that govern hallway widths (zero RNG).
 * - RESIDENTIAL: 2 tiles wide
 * - COMMERCIAL_STANDARD (taverns, shops, workshops, temples): 3 tiles wide
 * - COMMERCIAL_LARGE (guild halls, manors, barracks, markets, keeps): 4 main / 3 secondary
 * - DUNGEON (crypts, caves, sewers, ruins): 3 main / 2 secondary
 * - OUTDOOR_SITE: 3 tiles wide
 */
enum class BuildingClass(
    val mainHallwayWidth: Int,
    val secondaryHallwayWidth: Int
) {
    RESIDENTIAL(2, 2),
    COMMERCIAL_STANDARD(3, 3),
    COMMERCIAL_LARGE(4, 3),
    DUNGEON(3, 2),
    OUTDOOR_SITE(3, 3)
}

enum class LayoutKind {
    RECT,
    L_SHAPE,
    CORRIDOR,
    CAVE_BLOB,
    OPEN_FIELD
}

data class PropSlot(
    val catalogChoices: List<String>,
    val zone: String,
    val minCount: Int,
    val maxCount: Int
)

data class RoomArchetype(
    val id: String,
    val kind: SpaceKind,
    val buildingClass: BuildingClass,
    val widthRange: IntRange,
    val heightRange: IntRange,
    val layout: LayoutKind,
    val boundary: BoundaryKind,
    val slots: List<PropSlot>
)

/**
 * Registry of 20+ procedural room and site archetypes sized by purpose,
 * plus deterministic hallway-width and outdoor-sizing helpers.
 */
object RoomArchetypes {

    val ALL: Map<String, RoomArchetype> = listOf(
        RoomArchetype(
            id = "closet_storage",
            kind = SpaceKind.ROOM,
            buildingClass = BuildingClass.RESIDENTIAL,
            widthRange = 6..8,
            heightRange = 6..8,
            layout = LayoutKind.RECT,
            boundary = BoundaryKind.WALLS,
            slots = listOf(
                PropSlot(listOf("crate", "barrel"), "wall", 1, 2),
                PropSlot(listOf("chest"), "corner", 0, 1)
            )
        ),
        RoomArchetype(
            id = "bedroom",
            kind = SpaceKind.ROOM,
            buildingClass = BuildingClass.RESIDENTIAL,
            widthRange = 7..9,
            heightRange = 7..9,
            layout = LayoutKind.RECT,
            boundary = BoundaryKind.WALLS,
            slots = listOf(
                PropSlot(listOf("bed"), "wall", 1, 1),
                PropSlot(listOf("desk"), "corner", 1, 1),
                PropSlot(listOf("chest"), "near", 1, 1),
                PropSlot(listOf("wardrobe"), "wall", 0, 1)
            )
        ),
        RoomArchetype(
            id = "house_living",
            kind = SpaceKind.OPEN_AREA,
            buildingClass = BuildingClass.RESIDENTIAL,
            widthRange = 10..12,
            heightRange = 9..11,
            layout = LayoutKind.L_SHAPE,
            boundary = BoundaryKind.WALLS,
            slots = listOf(
                PropSlot(listOf("hearth"), "wall", 1, 1),
                PropSlot(listOf("table"), "interior", 1, 1),
                PropSlot(listOf("chair"), "near", 2, 2),
                PropSlot(listOf("chest", "bookshelf"), "wall", 1, 1)
            )
        ),
        RoomArchetype(
            id = "kitchen",
            kind = SpaceKind.ROOM,
            buildingClass = BuildingClass.RESIDENTIAL,
            widthRange = 8..11,
            heightRange = 8..10,
            layout = LayoutKind.RECT,
            boundary = BoundaryKind.WALLS,
            slots = listOf(
                PropSlot(listOf("hearth"), "wall", 1, 1),
                PropSlot(listOf("table"), "interior", 1, 1),
                PropSlot(listOf("barrel", "crate"), "wall", 2, 3)
            )
        ),
        RoomArchetype(
            id = "office_study",
            kind = SpaceKind.ROOM,
            buildingClass = BuildingClass.COMMERCIAL_STANDARD,
            widthRange = 9..12,
            heightRange = 9..11,
            layout = LayoutKind.RECT,
            boundary = BoundaryKind.WALLS,
            slots = listOf(
                PropSlot(listOf("desk"), "corner", 1, 1),
                PropSlot(listOf("bookshelf"), "wall", 1, 2),
                PropSlot(listOf("chair"), "near", 1, 1),
                PropSlot(listOf("chest"), "wall", 1, 1)
            )
        ),
        RoomArchetype(
            id = "shop_floor",
            kind = SpaceKind.OPEN_AREA,
            buildingClass = BuildingClass.COMMERCIAL_STANDARD,
            widthRange = 10..13,
            heightRange = 10..12,
            layout = LayoutKind.RECT,
            boundary = BoundaryKind.WALLS,
            slots = listOf(
                PropSlot(listOf("bar_counter"), "wall", 1, 1),
                PropSlot(listOf("market_stall", "table"), "interior", 1, 2),
                PropSlot(listOf("crate", "barrel"), "wall", 2, 3),
                PropSlot(listOf("chest"), "corner", 1, 1)
            )
        ),
        RoomArchetype(
            id = "smithy_workshop",
            kind = SpaceKind.OPEN_AREA,
            buildingClass = BuildingClass.COMMERCIAL_STANDARD,
            widthRange = 11..14,
            heightRange = 10..13,
            layout = LayoutKind.L_SHAPE,
            boundary = BoundaryKind.WALLS,
            slots = listOf(
                PropSlot(listOf("hearth"), "wall", 1, 1),
                PropSlot(listOf("weapon_rack"), "wall", 1, 2),
                PropSlot(listOf("table"), "interior", 1, 1),
                PropSlot(listOf("barrel", "crate"), "wall", 2, 3)
            )
        ),
        RoomArchetype(
            id = "tavern_common",
            kind = SpaceKind.OPEN_AREA,
            buildingClass = BuildingClass.COMMERCIAL_STANDARD,
            widthRange = 16..22,
            heightRange = 12..16,
            layout = LayoutKind.RECT,
            boundary = BoundaryKind.WALLS,
            slots = listOf(
                PropSlot(listOf("bar_counter"), "wall", 1, 1),
                PropSlot(listOf("hearth"), "wall", 1, 1),
                PropSlot(listOf("table"), "interior", 3, 4),
                PropSlot(listOf("chair"), "near", 3, 4),
                PropSlot(listOf("barrel"), "wall", 1, 2)
            )
        ),
        RoomArchetype(
            id = "temple_nave",
            kind = SpaceKind.OPEN_AREA,
            buildingClass = BuildingClass.COMMERCIAL_STANDARD,
            widthRange = 16..22,
            heightRange = 14..18,
            layout = LayoutKind.RECT,
            boundary = BoundaryKind.WALLS,
            slots = listOf(
                PropSlot(listOf("altar"), "wall", 1, 1),
                PropSlot(listOf("pillar"), "interior", 2, 4),
                PropSlot(listOf("bookshelf"), "wall", 1, 1),
                PropSlot(listOf("chest"), "corner", 1, 1)
            )
        ),
        RoomArchetype(
            id = "great_hall",
            kind = SpaceKind.OPEN_AREA,
            buildingClass = BuildingClass.COMMERCIAL_LARGE,
            widthRange = 18..24,
            heightRange = 14..18,
            layout = LayoutKind.RECT,
            boundary = BoundaryKind.WALLS,
            slots = listOf(
                PropSlot(listOf("hearth"), "wall", 1, 1),
                PropSlot(listOf("table"), "interior", 2, 3),
                PropSlot(listOf("pillar"), "interior", 2, 4),
                PropSlot(listOf("weapon_rack", "bookshelf"), "wall", 1, 2),
                PropSlot(listOf("chest"), "corner", 1, 1)
            )
        ),
        RoomArchetype(
            id = "guild_hall",
            kind = SpaceKind.OPEN_AREA,
            buildingClass = BuildingClass.COMMERCIAL_LARGE,
            widthRange = 18..24,
            heightRange = 14..18,
            layout = LayoutKind.L_SHAPE,
            boundary = BoundaryKind.WALLS,
            slots = listOf(
                PropSlot(listOf("bar_counter"), "wall", 1, 1),
                PropSlot(listOf("desk"), "corner", 1, 1),
                PropSlot(listOf("table"), "interior", 2, 3),
                PropSlot(listOf("weapon_rack"), "wall", 1, 2),
                PropSlot(listOf("bookshelf"), "wall", 1, 1)
            )
        ),
        RoomArchetype(
            id = "warehouse",
            kind = SpaceKind.OPEN_AREA,
            buildingClass = BuildingClass.COMMERCIAL_LARGE,
            widthRange = 14..18,
            heightRange = 12..16,
            layout = LayoutKind.RECT,
            boundary = BoundaryKind.WALLS,
            slots = listOf(
                PropSlot(listOf("crate"), "interior", 3, 5),
                PropSlot(listOf("barrel"), "wall", 2, 4),
                PropSlot(listOf("chest"), "corner", 1, 1)
            )
        ),
        RoomArchetype(
            id = "cellar",
            kind = SpaceKind.ROOM,
            buildingClass = BuildingClass.COMMERCIAL_STANDARD,
            widthRange = 10..14,
            heightRange = 9..12,
            layout = LayoutKind.L_SHAPE,
            boundary = BoundaryKind.WALLS,
            slots = listOf(
                PropSlot(listOf("barrel"), "wall", 2, 4),
                PropSlot(listOf("crate"), "interior", 2, 3),
                PropSlot(listOf("chest"), "corner", 1, 1)
            )
        ),
        RoomArchetype(
            id = "cave_chamber",
            kind = SpaceKind.CAVE_CHAMBER,
            buildingClass = BuildingClass.DUNGEON,
            widthRange = 12..18,
            heightRange = 11..16,
            layout = LayoutKind.CAVE_BLOB,
            boundary = BoundaryKind.WALLS,
            slots = listOf(
                PropSlot(listOf("pillar"), "interior", 1, 3),
                PropSlot(listOf("chest", "crate"), "wall", 1, 2)
            )
        ),
        RoomArchetype(
            id = "crypt_vault",
            kind = SpaceKind.CAVE_CHAMBER,
            buildingClass = BuildingClass.DUNGEON,
            widthRange = 12..16,
            heightRange = 12..16,
            layout = LayoutKind.RECT,
            boundary = BoundaryKind.WALLS,
            slots = listOf(
                PropSlot(listOf("altar"), "interior", 1, 1),
                PropSlot(listOf("pillar"), "interior", 2, 4),
                PropSlot(listOf("chest"), "wall", 1, 2)
            )
        ),
        RoomArchetype(
            id = "ship_deck",
            kind = SpaceKind.OPEN_AREA,
            buildingClass = BuildingClass.COMMERCIAL_STANDARD,
            widthRange = 18..24,
            heightRange = 9..11,
            layout = LayoutKind.RECT,
            boundary = BoundaryKind.WATER,
            slots = listOf(
                PropSlot(listOf("barrel"), "wall", 2, 3),
                PropSlot(listOf("crate"), "interior", 2, 3),
                PropSlot(listOf("chest"), "corner", 1, 1)
            )
        ),
        RoomArchetype(
            id = "hallway",
            kind = SpaceKind.HALLWAY,
            buildingClass = BuildingClass.COMMERCIAL_STANDARD,
            widthRange = 8..16,
            heightRange = 5..6,
            layout = LayoutKind.CORRIDOR,
            boundary = BoundaryKind.WALLS,
            slots = listOf(
                PropSlot(listOf("crate", "barrel"), "wall", 0, 1)
            )
        ),
        RoomArchetype(
            id = "stairwell",
            kind = SpaceKind.STAIRWELL,
            buildingClass = BuildingClass.COMMERCIAL_STANDARD,
            widthRange = 7..9,
            heightRange = 7..9,
            layout = LayoutKind.RECT,
            boundary = BoundaryKind.WALLS,
            slots = listOf(
                PropSlot(listOf("crate"), "corner", 0, 1)
            )
        ),
        RoomArchetype(
            id = "courtyard",
            kind = SpaceKind.COURTYARD,
            buildingClass = BuildingClass.COMMERCIAL_STANDARD,
            widthRange = 12..16,
            heightRange = 10..14,
            layout = LayoutKind.OPEN_FIELD,
            boundary = BoundaryKind.FENCE,
            slots = listOf(
                PropSlot(listOf("barrel", "crate"), "wall", 1, 2),
                PropSlot(listOf("table"), "interior", 0, 1)
            )
        ),
        RoomArchetype(
            id = "outdoor_clearing",
            kind = SpaceKind.OUTDOOR,
            buildingClass = BuildingClass.OUTDOOR_SITE,
            widthRange = 20..28,
            heightRange = 18..24,
            layout = LayoutKind.OPEN_FIELD,
            boundary = BoundaryKind.TREELINE,
            slots = listOf(
                PropSlot(listOf("crate", "barrel"), "interior", 1, 2),
                PropSlot(listOf("chest"), "interior", 0, 1)
            )
        ),
        RoomArchetype(
            id = "outdoor_road",
            kind = SpaceKind.OUTDOOR,
            buildingClass = BuildingClass.OUTDOOR_SITE,
            widthRange = 24..34,
            heightRange = 16..22,
            layout = LayoutKind.OPEN_FIELD,
            boundary = BoundaryKind.TREELINE,
            slots = listOf(
                PropSlot(listOf("crate", "barrel"), "interior", 1, 2)
            )
        ),
        RoomArchetype(
            id = "outdoor_battlefield",
            kind = SpaceKind.OUTDOOR,
            buildingClass = BuildingClass.OUTDOOR_SITE,
            widthRange = 32..48,
            heightRange = 24..36,
            layout = LayoutKind.OPEN_FIELD,
            boundary = BoundaryKind.TREELINE,
            slots = listOf(
                PropSlot(listOf("crate", "barrel"), "interior", 2, 4)
            )
        )
    ).associateBy { it.id }

    fun get(id: String): RoomArchetype = ALL[id] ?: ALL.getValue("bedroom")

    /**
     * Strictly deterministic hallway width by building class (ZERO RNG):
     * - Houses / cabins: 2
     * - Taverns, shops, workshops, temples: 3
     * - Guild halls, manors, barracks, markets, keeps: 4 (secondary halls 3)
     */
    fun hallwayWidthFor(buildingClass: BuildingClass, isSecondary: Boolean = false): Int =
        if (isSecondary) buildingClass.secondaryHallwayWidth else buildingClass.mainHallwayWidth

    /**
     * Scales bounded outdoor maps cleanly by encounter/POI needs, clamped to MAX_GRID_DIM (64).
     */
    fun outdoorSizeFor(enemyCount: Int, isPoi: Boolean): Pair<Int, Int> {
        val baseW = when {
            enemyCount >= 6 -> 38
            enemyCount >= 3 -> 30
            isPoi -> 26
            else -> 22
        }
        val baseH = when {
            enemyCount >= 6 -> 28
            enemyCount >= 3 -> 22
            isPoi -> 20
            else -> 18
        }
        return baseW.coerceIn(18, BattleMap.MAX_GRID_DIM) to baseH.coerceIn(16, BattleMap.MAX_GRID_DIM)
    }

    fun inferBuildingClass(locationName: String, description: String = "", layoutType: String = ""): BuildingClass {
        val text = "$locationName $description $layoutType".lowercase()
        val largeHints = listOf("manor", "guild", "barracks", "keep", "castle", "palace", "citadel", "market", "great hall", "mansion")
        val dungeonHints = listOf("cave", "cavern", "crypt", "tomb", "dungeon", "sewer", "ruin", "catacomb", "lair", "mine")
        val residentialHints = listOf("house", "cottage", "cabin", "home", "apartment", "shack", "quarters", "bedroom")
        val commercialStdHints = listOf("inn", "tavern", "shop", "store", "smith", "forge", "temple", "chapel", "church", "office", "hall", "warehouse", "apothecary", "bakery", "stable")
        val outdoorHints = listOf("road", "forest", "woods", "clearing", "camp", "trail", "ridge", "meadow", "swamp", "marsh", "beach", "field")
        return when {
            largeHints.any { text.contains(it) } -> BuildingClass.COMMERCIAL_LARGE
            dungeonHints.any { text.contains(it) } -> BuildingClass.DUNGEON
            residentialHints.any { text.contains(it) } -> BuildingClass.RESIDENTIAL
            commercialStdHints.any { text.contains(it) } -> BuildingClass.COMMERCIAL_STANDARD
            layoutType.equals("OUTDOOR", ignoreCase = true) || layoutType.equals("STREET", ignoreCase = true) -> BuildingClass.OUTDOOR_SITE
            outdoorHints.any { text.contains(it) } -> BuildingClass.OUTDOOR_SITE
            else -> BuildingClass.COMMERCIAL_STANDARD
        }
    }

    fun inferBoundaryKind(terrain: String, locationName: String, description: String): BoundaryKind {
        val text = "$terrain $locationName $description".lowercase()
        return when {
            listOf("river", "lake", "ocean", "sea", "harbor", "dock", "ship", "boat", "riverboat", "coast")
                .any { text.contains(it) } -> BoundaryKind.WATER
            listOf("cliff", "canyon", "ridge", "mountain", "crag", "pass")
                .any { text.contains(it) } -> BoundaryKind.CLIFF
            listOf("yard", "courtyard", "farm", "pasture", "garden", "estate", "compound")
                .any { text.contains(it) } -> BoundaryKind.FENCE
            else -> BoundaryKind.TREELINE
        }
    }

    fun isOutdoorLocation(location: LocationEntity?): Boolean {
        if (location == null) return false
        val lt = location.layoutType.trim().uppercase()
        if (lt == "OUTDOOR" || lt == "STREET") return true
        val text = "${location.name} ${location.baseDescription} ${location.terrain}".lowercase()
        val indoorHints = listOf("inn", "tavern", "shop", "house", "cabin", "office", "hall", "room", "temple", "cave", "crypt", "cellar", "warehouse", "smithy")
        if (indoorHints.any { text.contains(it) }) return false
        return listOf("road", "forest", "woods", "clearing", "camp", "trail", "ridge", "meadow", "swamp", "marsh", "field", "glade", "crossroads")
            .any { text.contains(it) }
    }
}
