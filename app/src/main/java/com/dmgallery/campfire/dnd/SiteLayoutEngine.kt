package com.dmgallery.campfire.dnd

import com.dmgallery.campfire.*
import kotlin.math.abs
import kotlin.random.Random

enum class Side {
    NORTH, SOUTH, EAST, WEST;

    fun opposite(): Side = when (this) {
        NORTH -> SOUTH
        SOUTH -> NORTH
        EAST -> WEST
        WEST -> EAST
    }
}

data class SpaceSpec(
    val spaceId: String,
    val name: String,
    val kind: SpaceKind,
    val archetypeId: String,
    val floorIndex: Int,
    val width: Int,
    val height: Int,
    val boundary: BoundaryKind,
    val hallwayWidth: Int = 3
)

data class SpaceLink(
    val fromSpaceId: String,
    val toSpaceId: String,
    val sideFrom: Side,
    val exitKind: MapExitKind = MapExitKind.DOOR,
    val sideTo: Side = sideFrom.opposite(),
    val slotFrom: Int = 0,
    val slotTo: Int = 0
)

data class SiteSpec(
    val siteId: String,
    val locationId: String,
    val buildingClass: BuildingClass,
    val entrySpaceId: String,
    val spaces: List<SpaceSpec>,
    val links: List<SpaceLink>
)

/**
 * Generates multi-space connected sites (open floor plans, deterministic-width hallways,
 * side rooms, courtyards, and bounded outdoor battlefields/clearings) and validates
 * full BFS reachability from player spawn to every exit and interactable prop.
 */
object SiteLayoutEngine {

    fun effectiveDimensions(space: SpaceSpec): Pair<Int, Int> {
        val w = space.width.coerceIn(6, BattleMap.MAX_GRID_DIM)
        val h = if (space.kind == SpaceKind.HALLWAY) {
            (space.hallwayWidth.coerceIn(2, 4) + 2).coerceIn(4, BattleMap.MAX_GRID_DIM)
        } else {
            space.height.coerceIn(6, BattleMap.MAX_GRID_DIM)
        }
        return w to h
    }

    fun doorAndLandingFor(side: Side, gridW: Int, gridH: Int, slotOffset: Int = 0): Pair<GridPos, GridPos> {
        val midX = (gridW / 2 + slotOffset).coerceIn(1, (gridW - 2).coerceAtLeast(1))
        val midY = (gridH / 2 + slotOffset).coerceIn(1, (gridH - 2).coerceAtLeast(1))
        return when (side) {
            Side.NORTH -> GridPos(midX, 0) to GridPos(midX, 1)
            Side.SOUTH -> GridPos(midX, gridH - 1) to GridPos(midX, (gridH - 2).coerceAtLeast(1))
            Side.WEST -> GridPos(0, midY) to GridPos(1, midY)
            Side.EAST -> GridPos(gridW - 1, midY) to GridPos((gridW - 2).coerceAtLeast(1), midY)
        }
    }

    /**
     * Ensures no two links ever share the same (spaceId, side, slotOffset) endpoint,
     * guaranteeing strictly 1-to-1 reciprocal doorways between pairs of rooms.
     */
    fun normalizeLinkSlots(links: List<SpaceLink>): List<SpaceLink> {
        if (links.isEmpty()) return emptyList()
        data class EndpointRef(val linkIdx: Int, val isFrom: Boolean, val spaceId: String, val side: Side)
        val refs = ArrayList<EndpointRef>(links.size * 2)
        links.forEachIndexed { idx, l ->
            refs.add(EndpointRef(idx, true, l.fromSpaceId, l.sideFrom))
            refs.add(EndpointRef(idx, false, l.toSpaceId, l.sideTo))
        }
        val assignedFrom = IntArray(links.size) { links[it].slotFrom }
        val assignedTo = IntArray(links.size) { links[it].slotTo }
        val grouped = refs.groupBy { it.spaceId to it.side }
        for ((_, group) in grouped) {
            if (group.size <= 1) continue
            val offsets = when (group.size) {
                2 -> listOf(-2, 2)
                3 -> listOf(-3, 0, 3)
                else -> group.indices.map { i -> (i - group.size / 2) * 2 }
            }
            group.forEachIndexed { i, ref ->
                val cur = if (ref.isFrom) assignedFrom[ref.linkIdx] else assignedTo[ref.linkIdx]
                val chosen = if (cur != 0) cur else offsets[i]
                if (ref.isFrom) assignedFrom[ref.linkIdx] = chosen else assignedTo[ref.linkIdx] = chosen
            }
        }
        return links.mapIndexed { idx, l ->
            l.copy(slotFrom = assignedFrom[idx], slotTo = assignedTo[idx])
        }
    }

    fun buildSiteSpec(
        campaignId: String,
        location: LocationEntity?,
        skin: CampaignSkin,
        seed: Long,
        purpose: String = "",
        enemyCount: Int = 0
    ): SiteSpec {
        val locId = location?.id ?: "${campaignId}_site"
        val locName = location?.name?.ifBlank { "Location" } ?: "Location"
        val desc = location?.baseDescription?.ifBlank { location.region }.orEmpty()
        val siteId = "site_${campaignId}_$locId"
        val bClass = RoomArchetypes.inferBuildingClass(locName, "$desc $purpose", location?.layoutType.orEmpty())
        val rng = Random(seed)
        val text = "$locName $desc $purpose".lowercase()

        fun pickDim(range: IntRange): Int =
            if (range.first >= range.last) range.first else rng.nextInt(range.first, range.last + 1)

        fun spId(suffix: String): String = "${siteId}_$suffix"

        // 1. Bounded outdoor sites (ambush, clearing, road, POI outdoors)
        if (bClass == BuildingClass.OUTDOOR_SITE || RoomArchetypes.isOutdoorLocation(location)) {
            val isBattle = enemyCount >= 3 || purpose.contains("combat", ignoreCase = true)
            val archId = when {
                isBattle -> "outdoor_battlefield"
                text.contains("road") || text.contains("trail") -> "outdoor_road"
                else -> "outdoor_clearing"
            }
            val (ow, oh) = RoomArchetypes.outdoorSizeFor(enemyCount, isPoi = purpose.isNotBlank())
            val boundary = RoomArchetypes.inferBoundaryKind(location?.terrain.orEmpty(), locName, desc)
            val space = SpaceSpec(
                spaceId = spId("out"),
                name = locName,
                kind = SpaceKind.OUTDOOR,
                archetypeId = archId,
                floorIndex = 0,
                width = ow,
                height = oh,
                boundary = boundary
            )
            return SiteSpec(siteId, locId, BuildingClass.OUTDOOR_SITE, space.spaceId, listOf(space), emptyList())
        }

        // 2. Dungeons / Caves / Crypts: chained chambers + deterministic dungeon corridors + loop
        if (bClass == BuildingClass.DUNGEON) {
            val hw = RoomArchetypes.hallwayWidthFor(BuildingClass.DUNGEON)
            val archChamber = if (text.contains("crypt") || text.contains("tomb") || text.contains("vault")) "crypt_vault" else "cave_chamber"
            val entryArch = RoomArchetypes.get(archChamber)
            val entry = SpaceSpec(spId("c1"), "$locName Entry", SpaceKind.CAVE_CHAMBER, archChamber, 0, pickDim(entryArch.widthRange), pickDim(entryArch.heightRange), BoundaryKind.WALLS)
            val hall = SpaceSpec(spId("h1"), "$locName Passage", SpaceKind.HALLWAY, "hallway", 0, 12, hw + 2, BoundaryKind.WALLS, hallwayWidth = hw)
            val deep = SpaceSpec(spId("c2"), "$locName Deep Chamber", SpaceKind.CAVE_CHAMBER, archChamber, 0, pickDim(entryArch.widthRange), pickDim(entryArch.heightRange), BoundaryKind.WALLS)
            val side = SpaceSpec(spId("c3"), "$locName Side Alcove", SpaceKind.ROOM, "cellar", 0, 10, 9, BoundaryKind.WALLS)
            val links = listOf(
                SpaceLink(entry.spaceId, hall.spaceId, Side.NORTH, MapExitKind.DOOR_OPEN),
                SpaceLink(hall.spaceId, deep.spaceId, Side.NORTH, MapExitKind.DOOR_OPEN),
                SpaceLink(hall.spaceId, side.spaceId, Side.EAST, MapExitKind.DOOR_OPEN),
                SpaceLink(side.spaceId, deep.spaceId, Side.NORTH, MapExitKind.DOOR_OPEN) // loop!
            )
            return SiteSpec(siteId, locId, BuildingClass.DUNGEON, entry.spaceId, listOf(entry, hall, deep, side), links)
        }

        // 3. Houses / Cabins (Residential: 2-tile deterministic hallway)
        if (bClass == BuildingClass.RESIDENTIAL) {
            val hw = RoomArchetypes.hallwayWidthFor(BuildingClass.RESIDENTIAL)
            val livingArch = RoomArchetypes.get("house_living")
            val bedArch = RoomArchetypes.get("bedroom")
            val kitArch = RoomArchetypes.get("kitchen")
            val living = SpaceSpec(spId("living"), "$locName Common Room", SpaceKind.OPEN_AREA, "house_living", 0, pickDim(livingArch.widthRange), pickDim(livingArch.heightRange), BoundaryKind.WALLS)
            val hall = SpaceSpec(spId("hall"), "$locName Hallway", SpaceKind.HALLWAY, "hallway", 0, 10, hw + 2, BoundaryKind.WALLS, hallwayWidth = hw)
            val bed = SpaceSpec(spId("bed"), "$locName Bedroom", SpaceKind.ROOM, "bedroom", 0, pickDim(bedArch.widthRange), pickDim(bedArch.heightRange), BoundaryKind.WALLS)
            val kit = SpaceSpec(spId("kitchen"), "$locName Kitchen", SpaceKind.ROOM, "kitchen", 0, pickDim(kitArch.widthRange), pickDim(kitArch.heightRange), BoundaryKind.WALLS)
            val links = listOf(
                SpaceLink(living.spaceId, hall.spaceId, Side.NORTH),
                SpaceLink(hall.spaceId, bed.spaceId, Side.EAST),
                SpaceLink(hall.spaceId, kit.spaceId, Side.WEST)
            )
            return SiteSpec(siteId, locId, BuildingClass.RESIDENTIAL, living.spaceId, listOf(living, hall, bed, kit), links)
        }

        // 4. Large Commercial / Manor / Guild / Keep (4-wide main hallway, 3-wide secondary)
        if (bClass == BuildingClass.COMMERCIAL_LARGE) {
            val hwMain = RoomArchetypes.hallwayWidthFor(BuildingClass.COMMERCIAL_LARGE, isSecondary = false)
            val hwSec = RoomArchetypes.hallwayWidthFor(BuildingClass.COMMERCIAL_LARGE, isSecondary = true)
            val greatArch = RoomArchetypes.get(if (text.contains("guild")) "guild_hall" else "great_hall")
            val studyArch = RoomArchetypes.get("office_study")
            val storeArch = RoomArchetypes.get("warehouse")
            val bedArch = RoomArchetypes.get("bedroom")
            val main = SpaceSpec(spId("main"), "$locName Great Hall", SpaceKind.OPEN_AREA, greatArch.id, 0, pickDim(greatArch.widthRange), pickDim(greatArch.heightRange), BoundaryKind.WALLS)
            val hall = SpaceSpec(spId("hall"), "$locName Main Corridor", SpaceKind.HALLWAY, "hallway", 0, 14, hwMain + 2, BoundaryKind.WALLS, hallwayWidth = hwMain)
            val study = SpaceSpec(spId("study"), "$locName Study", SpaceKind.ROOM, "office_study", 0, pickDim(studyArch.widthRange), pickDim(studyArch.heightRange), BoundaryKind.WALLS)
            val store = SpaceSpec(spId("store"), "$locName Vaulted Storage", SpaceKind.OPEN_AREA, "warehouse", 0, pickDim(storeArch.widthRange), pickDim(storeArch.heightRange), BoundaryKind.WALLS)
            val upperHall = SpaceSpec(spId("up_hall"), "$locName Upper Gallery", SpaceKind.HALLWAY, "hallway", 1, 12, hwSec + 2, BoundaryKind.WALLS, hallwayWidth = hwSec)
            val upperSuite = SpaceSpec(spId("up_suite"), "$locName Master Chambers", SpaceKind.ROOM, "bedroom", 1, pickDim(bedArch.widthRange), pickDim(bedArch.heightRange), BoundaryKind.WALLS)
            val links = listOf(
                SpaceLink(main.spaceId, hall.spaceId, Side.NORTH),
                SpaceLink(hall.spaceId, study.spaceId, Side.EAST),
                SpaceLink(hall.spaceId, store.spaceId, Side.WEST),
                SpaceLink(hall.spaceId, upperHall.spaceId, Side.NORTH, MapExitKind.STAIRS_UP),
                SpaceLink(upperHall.spaceId, upperSuite.spaceId, Side.EAST)
            )
            return SiteSpec(siteId, locId, BuildingClass.COMMERCIAL_LARGE, main.spaceId, listOf(main, hall, study, store, upperHall, upperSuite), links)
        }

        // 5. Standard Commercial: Tavern / Inn / Shop / Workshop / Temple (3-wide hallway)
        val hw = RoomArchetypes.hallwayWidthFor(BuildingClass.COMMERCIAL_STANDARD)
        return if (text.contains("shop") || text.contains("store") || text.contains("smith") || text.contains("forge") || text.contains("apothecary")) {
            val archId = if (text.contains("smith") || text.contains("forge")) "smithy_workshop" else "shop_floor"
            val frontArch = RoomArchetypes.get(archId)
            val backArch = RoomArchetypes.get("warehouse")
            val yardArch = RoomArchetypes.get("courtyard")
            val front = SpaceSpec(spId("front"), locName, SpaceKind.OPEN_AREA, archId, 0, pickDim(frontArch.widthRange), pickDim(frontArch.heightRange), BoundaryKind.WALLS)
            val back = SpaceSpec(spId("back"), "$locName Backroom", SpaceKind.OPEN_AREA, "warehouse", 0, pickDim(backArch.widthRange), pickDim(backArch.heightRange), BoundaryKind.WALLS)
            val yard = SpaceSpec(spId("yard"), "$locName Side Yard", SpaceKind.COURTYARD, "courtyard", 0, pickDim(yardArch.widthRange), pickDim(yardArch.heightRange), BoundaryKind.FENCE)
            val links = listOf(
                SpaceLink(front.spaceId, back.spaceId, Side.NORTH),
                SpaceLink(back.spaceId, yard.spaceId, Side.EAST),
                SpaceLink(front.spaceId, yard.spaceId, Side.EAST) // loop back to street/yard!
            )
            SiteSpec(siteId, locId, BuildingClass.COMMERCIAL_STANDARD, front.spaceId, listOf(front, back, yard), links)
        } else {
            val commonArch = RoomArchetypes.get(if (text.contains("temple") || text.contains("chapel") || text.contains("church")) "temple_nave" else "tavern_common")
            val kitArch = RoomArchetypes.get("kitchen")
            val bedArch = RoomArchetypes.get("bedroom")
            val yardArch = RoomArchetypes.get("courtyard")
            val common = SpaceSpec(spId("common"), locName, SpaceKind.OPEN_AREA, commonArch.id, 0, pickDim(commonArch.widthRange), pickDim(commonArch.heightRange), BoundaryKind.WALLS)
            val hall = SpaceSpec(spId("hall"), "$locName Hallway", SpaceKind.HALLWAY, "hallway", 0, 12, hw + 2, BoundaryKind.WALLS, hallwayWidth = hw)
            val kitchen = SpaceSpec(spId("kitchen"), "$locName Kitchen", SpaceKind.ROOM, "kitchen", 0, pickDim(kitArch.widthRange), pickDim(kitArch.heightRange), BoundaryKind.WALLS)
            val guest1 = SpaceSpec(spId("guest1"), "$locName Guest Room 1", SpaceKind.ROOM, "bedroom", 0, pickDim(bedArch.widthRange), pickDim(bedArch.heightRange), BoundaryKind.WALLS)
            val yard = SpaceSpec(spId("yard"), "$locName Back Courtyard", SpaceKind.COURTYARD, "courtyard", 0, pickDim(yardArch.widthRange), pickDim(yardArch.heightRange), BoundaryKind.FENCE)
            val links = listOf(
                SpaceLink(common.spaceId, hall.spaceId, Side.NORTH),
                SpaceLink(hall.spaceId, kitchen.spaceId, Side.WEST),
                SpaceLink(hall.spaceId, guest1.spaceId, Side.EAST),
                SpaceLink(kitchen.spaceId, yard.spaceId, Side.NORTH),
                SpaceLink(hall.spaceId, yard.spaceId, Side.NORTH) // loop!
            )
            SiteSpec(siteId, locId, BuildingClass.COMMERCIAL_STANDARD, common.spaceId, listOf(common, hall, kitchen, guest1, yard), links)
        }
    }
}

object RoomGenerator {

    fun generateSpace(
        site: SiteSpec,
        space: SpaceSpec,
        seed: Long,
        skin: CampaignSkin? = null,
        presentNpcs: List<NpcEntity> = emptyList(),
        proposedItems: List<FurnitureProposalItem> = emptyList(),
        externalExits: List<MapExit> = emptyList()
    ): ActiveRoomMapState {
        val arch = RoomArchetypes.get(space.archetypeId)
        val w = space.width.coerceIn(6, BattleMap.MAX_GRID_DIM)
        val h = if (space.kind == SpaceKind.HALLWAY) {
            (space.hallwayWidth.coerceIn(2, 4) + 2).coerceIn(4, BattleMap.MAX_GRID_DIM)
        } else {
            space.height.coerceIn(6, BattleMap.MAX_GRID_DIM)
        }

        for (attempt in 0 until 8) {
            val attemptState = stampAttempt(
                site = site,
                space = space,
                arch = arch,
                w = w,
                h = h,
                seed = seed + attempt * 31L,
                skin = skin,
                presentNpcs = presentNpcs,
                proposedItems = proposedItems,
                externalExits = externalExits
            )
            if (validate(attemptState)) return attemptState
        }

        return fallbackTemplate(site, space, w, h, seed, presentNpcs, externalExits)
    }

    private fun stampAttempt(
        site: SiteSpec,
        space: SpaceSpec,
        arch: RoomArchetype,
        w: Int,
        h: Int,
        seed: Long,
        skin: CampaignSkin?,
        presentNpcs: List<NpcEntity>,
        proposedItems: List<FurnitureProposalItem>,
        externalExits: List<MapExit>
    ): ActiveRoomMapState {
        val rng = Random(seed)
        val boundaryGlyph = space.boundary.tileType.glyph
        val tiles = Array(h) { y ->
            CharArray(w) { x ->
                if (x == 0 || y == 0 || x == w - 1 || y == h - 1) boundaryGlyph else TileType.FLOOR.glyph
            }
        }

        // Shape carving by LayoutKind
        when (arch.layout) {
            LayoutKind.L_SHAPE -> {
                val cutW = (w / 3).coerceIn(2, (w - 4).coerceAtLeast(2))
                val cutH = (h / 3).coerceIn(2, (h - 4).coerceAtLeast(2))
                val topLeft = (seed and 1L) == 0L
                for (y in 1..cutH) {
                    for (x in 1..cutW) {
                        val cx = if (topLeft) x else (w - 1 - x)
                        if (cx in 1 until (w - 1) && y in 1 until (h - 1)) {
                            tiles[y][cx] = boundaryGlyph
                        }
                    }
                }
            }
            LayoutKind.CAVE_BLOB -> {
                for (y in 1 until h - 1) {
                    for (x in 1 until w - 1) {
                        val edgeDist = minOf(x, y, w - 1 - x, h - 1 - y)
                        if (edgeDist == 1 && rng.nextInt(100) < 35) {
                            tiles[y][x] = boundaryGlyph
                        } else if (edgeDist >= 3 && rng.nextInt(100) < 8) {
                            tiles[y][x] = TileType.DIFFICULT.glyph
                        }
                    }
                }
            }
            LayoutKind.OPEN_FIELD -> {
                // Sprinkle low cover / difficult terrain patches indoors/outdoors while keeping wide paths
                val patchCount = (w * h / 45).coerceIn(2, 10)
                repeat(patchCount) {
                    val px = rng.nextInt(2, (w - 2).coerceAtLeast(3))
                    val py = rng.nextInt(2, (h - 2).coerceAtLeast(3))
                    if (tiles[py][px] == TileType.FLOOR.glyph) {
                        tiles[py][px] = if (rng.nextBoolean()) TileType.COVER.glyph else TileType.DIFFICULT.glyph
                    }
                }
            }
            LayoutKind.CORRIDOR, LayoutKind.RECT -> Unit
        }

        val exits = ArrayList<MapExit>()
        val reserved = HashSet<GridPos>()

        fun openExitAt(pos: GridPos, inside: GridPos) {
            tiles[pos.y][pos.x] = TileType.FLOOR.glyph
            tiles[inside.y][inside.x] = TileType.FLOOR.glyph
            reserved.add(pos)
            reserved.add(inside)
        }

        // Build internal site links (strictly 1-to-1 bidirectional paired doors with unique wall slots)
        val normalizedLinks = SiteLayoutEngine.normalizeLinkSlots(site.links)
        val outgoing = normalizedLinks.filter { it.fromSpaceId == space.spaceId }
        val incoming = normalizedLinks.filter { it.toSpaceId == space.spaceId }

        for (link in outgoing) {
            val dest = site.spaces.firstOrNull { it.spaceId == link.toSpaceId } ?: continue
            val (destW, destH) = SiteLayoutEngine.effectiveDimensions(dest)
            val (myDoor, myInside) = SiteLayoutEngine.doorAndLandingFor(link.sideFrom, w, h, link.slotFrom)
            val (_, destInside) = SiteLayoutEngine.doorAndLandingFor(link.sideTo, destW, destH, link.slotTo)
            openExitAt(myDoor, myInside)
            exits.add(
                MapExit(
                    id = "exit_${space.spaceId}_to_${dest.spaceId}_${link.sideFrom.name}_${link.slotFrom}",
                    kind = link.exitKind,
                    x = myDoor.x,
                    y = myDoor.y,
                    label = dest.name,
                    destLocationId = site.locationId,
                    destMapId = dest.spaceId,
                    destX = destInside.x,
                    destY = destInside.y,
                    sourceFloorIndex = space.floorIndex
                )
            )
        }

        for (link in incoming) {
            val src = site.spaces.firstOrNull { it.spaceId == link.fromSpaceId } ?: continue
            val (srcW, srcH) = SiteLayoutEngine.effectiveDimensions(src)
            val (myDoor, myInside) = SiteLayoutEngine.doorAndLandingFor(link.sideTo, w, h, link.slotTo)
            val (_, srcInside) = SiteLayoutEngine.doorAndLandingFor(link.sideFrom, srcW, srcH, link.slotFrom)
            val returnKind = when (link.exitKind) {
                MapExitKind.STAIRS_UP -> MapExitKind.STAIRS_DOWN
                MapExitKind.STAIRS_DOWN -> MapExitKind.STAIRS_UP
                else -> link.exitKind
            }
            if (exits.none { it.x == myDoor.x && it.y == myDoor.y }) {
                openExitAt(myDoor, myInside)
                exits.add(
                    MapExit(
                        id = "exit_${space.spaceId}_to_${src.spaceId}_${link.sideTo.name}_${link.slotTo}",
                        kind = returnKind,
                        x = myDoor.x,
                        y = myDoor.y,
                        label = src.name,
                        destLocationId = site.locationId,
                        destMapId = src.spaceId,
                        destX = srcInside.x,
                        destY = srcInside.y,
                        sourceFloorIndex = space.floorIndex
                    )
                )
            }
        }

        for (ext in externalExits) {
            if (ext.x in 0 until w && ext.y in 0 until h && exits.none { it.x == ext.x && it.y == ext.y }) {
                if (ext.kind != MapExitKind.WINDOW) {
                    tiles[ext.y][ext.x] = TileType.FLOOR.glyph
                }
                reserved.add(GridPos(ext.x, ext.y))
                exits.add(ext)
            }
        }

        // Default South entrance if no exits placed yet
        val defaultSpawn = if (exits.isNotEmpty()) {
            val first = exits.first()
            val near = listOf(
                GridPos(first.x, (first.y - 1).coerceIn(1, h - 2)),
                GridPos(first.x, (first.y + 1).coerceIn(1, h - 2)),
                GridPos((first.x + 1).coerceIn(1, w - 2), first.y),
                GridPos((first.x - 1).coerceIn(1, w - 2), first.y)
            ).firstOrNull { tiles[it.y][it.x] == TileType.FLOOR.glyph } ?: GridPos(w / 2, h / 2)
            near
        } else {
            val sp = GridPos(w / 2, (h - 2).coerceAtLeast(1))
            tiles[sp.y][sp.x] = TileType.FLOOR.glyph
            sp
        }
        reserved.add(defaultSpawn)

        // Stamp furniture from archetype slots (or LLM proposal overrides)
        val placedObjects = ArrayList<FurnitureObject>()
        val occupiedSquares = HashSet<GridPos>()
        var objIdx = 1

        fun tryPlaceCatalogId(catalogId: String, customName: String = "") {
            val spec = FurnitureCatalog.entries[catalogId] ?: return
            val candidates = DndRoomService.buildCandidatesForSpec(spec, w, h, tiles, placedObjects, rng)
            for (cand in candidates) {
                val sqs = cand.occupiedSquares()
                val validTiles = sqs.all { sq ->
                    sq.x in 1 until (w - 1) && sq.y in 1 until (h - 1) &&
                        tiles[sq.y][sq.x] == TileType.FLOOR.glyph &&
                        sq !in reserved &&
                        sq !in occupiedSquares
                }
                if (!validTiles) continue

                val displayName = customName.takeIf { it.isNotBlank() } ?: FurnitureCatalog.displayNameFor(spec, skin)
                val isChestOrBox = catalogId == "chest"
                val shouldLock = isChestOrBox && (site.buildingClass == BuildingClass.DUNGEON || site.buildingClass == BuildingClass.COMMERCIAL_LARGE) && rng.nextInt(100) < 35
                val shouldTrap = shouldLock && site.buildingClass == BuildingClass.DUNGEON && rng.nextInt(100) < 30
                val finalized = cand.copy(
                    id = "${space.spaceId}_obj_${objIdx++}",
                    name = displayName,
                    locked = shouldLock,
                    lockDc = 12 + (space.floorIndex.coerceAtLeast(0)),
                    trapped = shouldTrap,
                    trapDc = 12
                )
                placedObjects.add(finalized)
                occupiedSquares.addAll(sqs)
                break
            }
        }

        if (proposedItems.isNotEmpty()) {
            proposedItems.forEach { item ->
                repeat(item.count.coerceIn(1, 3)) { tryPlaceCatalogId(item.catalogId) }
            }
        } else {
            for (slot in arch.slots) {
                val count = if (slot.minCount >= slot.maxCount) slot.minCount else rng.nextInt(slot.minCount, slot.maxCount + 1)
                repeat(count) {
                    val cat = slot.catalogChoices[rng.nextInt(slot.catalogChoices.size)]
                    tryPlaceCatalogId(cat)
                }
            }
        }

        val grid = BattleGrid(
            width = w,
            height = h,
            locationName = space.name,
            rows = tiles.map { String(it) },
            feetPerSquare = if (space.kind == SpaceKind.OUTDOOR) 10 else 5,
            objects = placedObjects
        )
        val npcs = syncNpcsOntoRoomGrid(grid, defaultSpawn.x, defaultSpawn.y, presentNpcs, emptyList())
        return ActiveRoomMapState(
            mapId = space.spaceId,
            campaignId = site.siteId.removePrefix("site_").removeSuffix("_${site.locationId}"),
            locationId = site.locationId,
            locationName = space.name,
            floorIndex = space.floorIndex,
            roomType = space.archetypeId,
            seed = seed,
            grid = grid,
            playerX = defaultSpawn.x,
            playerY = defaultSpawn.y,
            npcs = npcs,
            exits = exits,
            siteId = site.siteId,
            spaceKind = space.kind.name
        )
    }

    /**
     * Flood-fills from player spawn to verify:
     * 1) All exits are reachable (or adjacent for windows).
     * 2) All interactable furniture objects are reachable or adjacent to a reachable tile.
     * 3) At least 4 passable NPC spawn tiles exist.
     */
    fun validate(state: ActiveRoomMapState): Boolean {
        val g = state.grid
        if (!g.isPassable(state.playerX, state.playerY)) return false
        val field = BattleMap.computeDistanceField(g, state.playerX, state.playerY)

        for (exit in state.exits) {
            if (exit.kind == MapExitKind.WINDOW) {
                val adj = listOf(
                    GridPos(exit.x - 1, exit.y), GridPos(exit.x + 1, exit.y),
                    GridPos(exit.x, exit.y - 1), GridPos(exit.x, exit.y + 1)
                ).any { g.inBounds(it.x, it.y) && field.isReachable(it.x, it.y) }
                if (!adj) return false
            } else {
                if (!field.isReachable(exit.x, exit.y)) return false
            }
        }

        for (obj in g.objects.filter { it.interactable }) {
            val reachable = if (!obj.blocksMovement) {
                field.isReachable(obj.gridX, obj.gridY)
            } else {
                obj.occupiedSquares().any { sq ->
                    (-1..1).any { dx ->
                        (-1..1).any { dy ->
                            val nx = sq.x + dx
                            val ny = sq.y + dy
                            g.inBounds(nx, ny) && field.isReachable(nx, ny)
                        }
                    }
                }
            }
            if (!reachable) return false
        }

        var passableCount = 0
        for (y in 1 until g.height - 1) {
            for (x in 1 until g.width - 1) {
                if (g.isPassable(x, y) && field.isReachable(x, y)) passableCount++
            }
        }
        return passableCount >= 4
    }

    private fun fallbackTemplate(
        site: SiteSpec,
        space: SpaceSpec,
        w: Int,
        h: Int,
        seed: Long,
        presentNpcs: List<NpcEntity>,
        externalExits: List<MapExit>
    ): ActiveRoomMapState {
        val boundaryGlyph = space.boundary.tileType.glyph
        val tiles = Array(h) { y ->
            CharArray(w) { x ->
                if (x == 0 || y == 0 || x == w - 1 || y == h - 1) boundaryGlyph else TileType.FLOOR.glyph
            }
        }
        val midX = w / 2
        val exits = ArrayList<MapExit>()
        val normalizedLinks = SiteLayoutEngine.normalizeLinkSlots(site.links)
        normalizedLinks.forEachIndexed { idx, link ->
            when {
                link.fromSpaceId == space.spaceId -> {
                    val dest = site.spaces.firstOrNull { it.spaceId == link.toSpaceId } ?: return@forEachIndexed
                    val (destW, destH) = SiteLayoutEngine.effectiveDimensions(dest)
                    val (pos, inside) = SiteLayoutEngine.doorAndLandingFor(link.sideFrom, w, h, link.slotFrom)
                    val (_, destInside) = SiteLayoutEngine.doorAndLandingFor(link.sideTo, destW, destH, link.slotTo)
                    tiles[pos.y][pos.x] = TileType.FLOOR.glyph
                    tiles[inside.y][inside.x] = TileType.FLOOR.glyph
                    exits.add(
                        MapExit(
                            id = "fb_exit_${space.spaceId}_$idx",
                            kind = link.exitKind,
                            x = pos.x,
                            y = pos.y,
                            label = dest.name,
                            destLocationId = site.locationId,
                            destMapId = dest.spaceId,
                            destX = destInside.x,
                            destY = destInside.y,
                            sourceFloorIndex = space.floorIndex
                        )
                    )
                }
                link.toSpaceId == space.spaceId -> {
                    val src = site.spaces.firstOrNull { it.spaceId == link.fromSpaceId } ?: return@forEachIndexed
                    val (srcW, srcH) = SiteLayoutEngine.effectiveDimensions(src)
                    val (pos, inside) = SiteLayoutEngine.doorAndLandingFor(link.sideTo, w, h, link.slotTo)
                    val (_, srcInside) = SiteLayoutEngine.doorAndLandingFor(link.sideFrom, srcW, srcH, link.slotFrom)
                    val retKind = when (link.exitKind) {
                        MapExitKind.STAIRS_UP -> MapExitKind.STAIRS_DOWN
                        MapExitKind.STAIRS_DOWN -> MapExitKind.STAIRS_UP
                        else -> link.exitKind
                    }
                    tiles[pos.y][pos.x] = TileType.FLOOR.glyph
                    tiles[inside.y][inside.x] = TileType.FLOOR.glyph
                    exits.add(
                        MapExit(
                            id = "fb_exit_${space.spaceId}_$idx",
                            kind = retKind,
                            x = pos.x,
                            y = pos.y,
                            label = src.name,
                            destLocationId = site.locationId,
                            destMapId = src.spaceId,
                            destX = srcInside.x,
                            destY = srcInside.y,
                            sourceFloorIndex = space.floorIndex
                        )
                    )
                }
            }
        }
        externalExits.forEach { ext ->
            if (ext.x in 0 until w && ext.y in 0 until h) {
                tiles[ext.y][ext.x] = TileType.FLOOR.glyph
                exits.add(ext)
            }
        }
        val spawn = GridPos(midX, (h - 2).coerceAtLeast(1))
        tiles[spawn.y][spawn.x] = TileType.FLOOR.glyph
        val grid = BattleGrid(
            width = w,
            height = h,
            locationName = space.name,
            rows = tiles.map { String(it) },
            feetPerSquare = if (space.kind == SpaceKind.OUTDOOR) 10 else 5,
            objects = emptyList()
        )
        return ActiveRoomMapState(
            mapId = space.spaceId,
            campaignId = site.siteId.removePrefix("site_").removeSuffix("_${site.locationId}"),
            locationId = site.locationId,
            locationName = space.name,
            floorIndex = space.floorIndex,
            roomType = space.archetypeId,
            seed = seed,
            grid = grid,
            playerX = spawn.x,
            playerY = spawn.y,
            npcs = syncNpcsOntoRoomGrid(grid, spawn.x, spawn.y, presentNpcs, emptyList()),
            exits = exits,
            siteId = site.siteId,
            spaceKind = space.kind.name
        )
    }

    /**
     * Generates a bounded outdoor encounter map scaled to [enemyCount] and [terrain].
     */
    fun generateOutdoorEncounterMap(
        campaignId: String,
        title: String,
        terrain: String,
        enemyCount: Int,
        skin: CampaignSkin?,
        seed: Long
    ): ActiveRoomMapState {
        val (w, h) = RoomArchetypes.outdoorSizeFor(enemyCount, isPoi = false)
        val boundary = RoomArchetypes.inferBoundaryKind(terrain, title, "")
        val siteId = "site_enc_${campaignId}_${abs(seed % 100000)}"
        val space = SpaceSpec(
            spaceId = "enc_${campaignId}_${abs(seed % 100000)}",
            name = title,
            kind = SpaceKind.OUTDOOR,
            archetypeId = "outdoor_clearing",
            floorIndex = 0,
            width = w,
            height = h,
            boundary = boundary
        )
        val site = SiteSpec(siteId, "road_enc", BuildingClass.OUTDOOR_SITE, space.spaceId, listOf(space), emptyList())
        return generateSpace(site, space, seed, skin).copy(campaignId = campaignId)
    }
}
