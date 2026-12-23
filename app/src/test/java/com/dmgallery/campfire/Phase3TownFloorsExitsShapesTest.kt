package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.DndRoomService
import com.dmgallery.campfire.dnd.DndTownMapGenerator
import com.dmgallery.campfire.dnd.RoomTemplateType
import com.dmgallery.campfire.dnd.TownLayoutType
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

private class Phase3InMemoryRoomMapDao : RoomMapDao {
    val rows = LinkedHashMap<String, RoomMapEntity>()

    override suspend fun getById(id: String): RoomMapEntity? = rows[id]

    override suspend fun getForLocationFloor(
        campaignId: String,
        locationId: String,
        floorIndex: Int
    ): RoomMapEntity? = rows.values.firstOrNull {
        it.campaignId == campaignId && it.locationId == locationId && it.floorIndex == floorIndex
    }

    override suspend fun getAllForCampaign(campaignId: String): List<RoomMapEntity> =
        rows.values.filter { it.campaignId == campaignId }

    override suspend fun save(roomMap: RoomMapEntity) {
        rows[roomMap.id] = roomMap
    }

    override suspend fun deleteForCampaign(campaignId: String) {
        rows.values.filter { it.campaignId == campaignId }.map { it.id }.forEach { rows.remove(it) }
    }
}

class Phase3TownFloorsExitsShapesTest {

    @Test
    fun `exits traverse door, stairs up and down across distinct floor records, and upstairs window deals fall damage`() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val charDao = InMemoryCharacterDao()
        val relDao = InMemoryRelationDao()
        val repo = StoryRepository(storyDao, kbDao, campDao, charDao, relDao)
        val roomMapDao = Phase3InMemoryRoomMapDao()

        val campId = "camp_phase3_exits"
        val townLoc = LocationEntity(
            id = "loc_oakhill",
            campaignId = campId,
            rosterId = "L1",
            name = "Oakhill Village",
            region = "Farming Valley",
            baseDescription = "A quiet farming village around a dusty green.",
            visited = true
        )
        storyDao.saveLocation(townLoc)
        storyDao.saveState(StoryStateEntity(campaignId = campId, currentLocationId = townLoc.id, flags = "{}"))

        // Resolve town + multi-floor building maps into RoomMapDao
        val townMap = DndTownMapGenerator.resolveOrCreateTownMaps(
            campaignId = campId,
            settlementLocation = townLoc,
            townTypeOverride = TownLayoutType.FARMING_TOWN,
            roomMapDao = roomMapDao,
            storyDao = storyDao,
            seedOverride = 42L
        )
        assertNotNull("Town map must be generated and persisted", townMap)

        // Verify 2-floor Tavern exists as TWO distinct RoomMapEntity records linked via stairs
        val allSaved = roomMapDao.getAllForCampaign(campId)
        val tavernF0Entity = allSaved.firstOrNull { it.id.contains("tavern") && it.floorIndex == 0 }
        val tavernF1Entity = allSaved.firstOrNull { it.id.contains("tavern") && it.floorIndex == 1 }
        assertNotNull("Tavern Floor 0 entity must be saved", tavernF0Entity)
        assertNotNull("Tavern Floor 1 entity must be saved", tavernF1Entity)
        assertNotEquals(tavernF0Entity!!.id, tavernF1Entity!!.id)

        val baseSheet = CharacterSheet(
            name = "Rowan",
            cls = "Fighter",
            level = 2,
            hp = 20,
            hpMax = 20,
            abilities = listOf(14, 10, 14, 10, 10, 10) // +0 DEX / Acrobatics
        )

        // 1. Traverse DOOR (+) from town street -> Tavern Floor 0
        val townDoor = townMap!!.exits.first { it.kind == MapExitKind.DOOR && it.destMapId == tavernF0Entity.id }
        val enterRes = DndRoomService.traverseMapExit(
            currentMap = townMap,
            exit = townDoor,
            roomMapDao = roomMapDao,
            storyDao = storyDao,
            sheet = baseSheet
        )
        assertTrue(enterRes.moved)
        val floor0 = enterRes.destinationMap!!
        assertEquals(tavernF0Entity.id, floor0.mapId)
        assertEquals(0, floor0.floorIndex)
        assertEquals(townDoor.destX, floor0.playerX)
        assertEquals(townDoor.destY, floor0.playerY)
        assertTrue("Landing square inside tavern door must be passable", floor0.grid.isPassable(floor0.playerX, floor0.playerY))

        // 2. Traverse STAIRS_UP (<) Floor 0 -> Floor 1
        val stairsUp = floor0.exits.first { it.kind == MapExitKind.STAIRS_UP }
        assertEquals('<', stairsUp.kind.asciiGlyph)
        val upRes = DndRoomService.traverseMapExit(
            currentMap = floor0,
            exit = stairsUp,
            roomMapDao = roomMapDao,
            storyDao = storyDao,
            sheet = baseSheet
        )
        assertTrue(upRes.moved)
        val floor1 = upRes.destinationMap!!
        assertEquals(tavernF1Entity.id, floor1.mapId)
        assertEquals(1, floor1.floorIndex)
        assertEquals(stairsUp.destX, floor1.playerX)
        assertEquals(stairsUp.destY, floor1.playerY)
        assertTrue(floor1.grid.isPassable(floor1.playerX, floor1.playerY))

        // Verify activeRoomMapId in StoryStateEntity.flags persists Floor 1 across simulated force-stop & restart!
        val flagsOnFloor1 = JSONObject(storyDao.getState(campId)!!.flags)
        assertEquals(floor1.mapId, NestedFlagsCodec.getActiveRoomMapId(flagsOnFloor1))
        val restoredAfterRestart = resolveOrCreatePersistentRoomMap(
            campaignId = campId,
            storyRepository = repo,
            roomMapDao = roomMapDao
        )
        assertNotNull(restoredAfterRestart)
        assertEquals(floor1.mapId, restoredAfterRestart!!.mapId)
        assertEquals(1, restoredAfterRestart.floorIndex)

        // 3. Traverse STAIRS_DOWN (>) Floor 1 -> Floor 0
        val stairsDown = floor1.exits.first { it.kind == MapExitKind.STAIRS_DOWN }
        assertEquals('>', stairsDown.kind.asciiGlyph)
        val downRes = DndRoomService.traverseMapExit(
            currentMap = floor1,
            exit = stairsDown,
            roomMapDao = roomMapDao,
            storyDao = storyDao,
            sheet = baseSheet
        )
        assertTrue(downRes.moved)
        assertEquals(floor0.mapId, downRes.destinationMap!!.mapId)
        assertEquals(0, downRes.destinationMap!!.floorIndex)

        // 4. Traverse Floor 1 WINDOW (:) with deterministic RNG:
        //    Case A: 1d6 = 5, d20 = 2 (FAIL DC 12) -> takes full 5 fall damage & lands outside on town map
        val floor1Win = floor1.exits.first { it.kind == MapExitKind.WINDOW }
        assertEquals(':', floor1Win.kind.asciiGlyph)
        assertEquals(1, floor1Win.sourceFloorIndex)
        val failWindowRng = object : Random() {
            private var callIdx = 0
            override fun nextBits(bitCount: Int): Int = 0
            override fun nextInt(from: Int, until: Int): Int {
                callIdx++
                return if (callIdx == 1) 5 else 2 // first 1d6=5, then d20=2 (< DC 12)
            }
        }
        val winFailRes = DndRoomService.traverseMapExit(
            currentMap = floor1,
            exit = floor1Win,
            roomMapDao = roomMapDao,
            storyDao = storyDao,
            sheet = baseSheet,
            random = failWindowRng
        )
        assertTrue(winFailRes.moved)
        assertEquals(townMap.mapId, winFailRes.destinationMap!!.mapId)
        assertEquals(0, winFailRes.destinationMap!!.floorIndex)
        assertEquals(floor1Win.destX, winFailRes.destinationMap!!.playerX)
        assertEquals(floor1Win.destY, winFailRes.destinationMap!!.playerY)
        assertTrue(
            "Town landing outside upstairs window must be passable outdoor ground",
            winFailRes.destinationMap!!.grid.isPassable(winFailRes.destinationMap!!.playerX, winFailRes.destinationMap!!.playerY)
        )
        assertNotNull(winFailRes.fallResult)
        assertFalse(winFailRes.fallResult!!.acrobaticsPassed)
        assertEquals(5, winFailRes.fallResult!!.finalDamage)
        assertEquals(15, winFailRes.updatedSheet!!.hp)

        //    Case B: 1d6 = 5, d20 = 18 (PASS DC 12) -> halves 5 -> 2 fall damage
        val passWindowRng = object : Random() {
            private var callIdx = 0
            override fun nextBits(bitCount: Int): Int = 0
            override fun nextInt(from: Int, until: Int): Int {
                callIdx++
                return if (callIdx == 1) 5 else 18 // 1d6=5, then d20=18 (>= DC 12)
            }
        }
        val winPassRes = DndRoomService.traverseMapExit(
            currentMap = floor1,
            exit = floor1Win,
            roomMapDao = roomMapDao,
            storyDao = storyDao,
            sheet = baseSheet,
            random = passWindowRng
        )
        assertTrue(winPassRes.fallResult!!.acrobaticsPassed)
        assertEquals(2, winPassRes.fallResult!!.finalDamage)
        assertEquals(18, winPassRes.updatedSheet!!.hp)

        //    Case C: Ground-floor WINDOW (sourceFloorIndex == 0) deals 0 damage
        val floor0Win = floor0.exits.first { it.kind == MapExitKind.WINDOW }
        assertEquals(0, floor0Win.sourceFloorIndex)
        val groundWinRes = DndRoomService.traverseMapExit(
            currentMap = floor0,
            exit = floor0Win,
            roomMapDao = roomMapDao,
            storyDao = storyDao,
            sheet = baseSheet
        )
        assertEquals(0, groundWinRes.fallResult!!.finalDamage)
        assertEquals(20, groundWinRes.updatedSheet!!.hp)
    }

    @Test
    fun `three town types produce distinct layouts with connected streets to every door and window and skip Debug 1-4`() = runBlocking {
        val bundles = TownLayoutType.values().associateWith { tType ->
            DndTownMapGenerator.generateTownBundle(
                campaignId = "camp_towns",
                settlementLocationId = "loc_${tType.name}",
                townName = "Test ${tType.label}",
                townType = tType,
                seed = 777L
            )
        }

        // Verify structural distinctiveness across all 3 templates
        val farmingChars = bundles.getValue(TownLayoutType.FARMING_TOWN).townMap.grid.rows.joinToString("")
        assertTrue("Farming town should have plowed crop fields (~)", farmingChars.contains(TileType.DIFFICULT.glyph))
        assertTrue("Farming town should have fence/hedge cover (=)", farmingChars.contains(TileType.COVER.glyph))

        val cityGrid = bundles.getValue(TownLayoutType.GRID_CITY).townMap.grid
        // Straight East-West cross-street row y=12 must be 100% passable open street across all avenues
        assertTrue(
            "Grid City must have continuous East-West avenue along y=12",
            (1 until cityGrid.width - 1).all { x -> cityGrid.isPassable(x, 12) }
        )

        val keepGrid = bundles.getValue(TownLayoutType.FORTIFIED_KEEP).townMap.grid
        val keepChars = keepGrid.rows.joinToString("")
        assertTrue("Fortified Keep must have battlement cover (=)", keepChars.contains(TileType.COVER.glyph))
        // Perimeter curtain wall on y=1 inside rim should contain solid stone walls (#)
        assertTrue(
            "Fortified Keep must have stone outer curtain wall along y=1",
            (2 until keepGrid.width - 2).count { x -> keepGrid.tileAt(x, 1) == TileType.WALL } >= 15
        )

        // Verify street BFS connectivity to EVERY building's exterior door landing AND window landing + pure ASCII
        for ((tType, bundle) in bundles) {
            val tm = bundle.townMap
            val spawn = GridPos(tm.playerX, tm.playerY)
            assertTrue("Town $tType spawn must be passable", tm.grid.isPassable(spawn.x, spawn.y))
            val field = BattleMap.computeDistanceField(tm.grid, spawn.x, spawn.y)

            assertTrue("Town $tType must generate multiple buildings", bundle.buildings.size >= 4)
            for (b in bundle.buildings) {
                assertTrue(
                    "Town $tType: building ${b.name} outsideDoor ${b.outsideDoorPos} must be passable",
                    tm.grid.isPassable(b.outsideDoorPos.x, b.outsideDoorPos.y)
                )
                assertTrue(
                    "Town $tType: building ${b.name} outsideDoor must be reachable along walkable streets",
                    field.isReachable(b.outsideDoorPos.x, b.outsideDoorPos.y)
                )
                assertTrue(
                    "Town $tType: building ${b.name} outsideWindow ${b.outsideWindowPos} must be passable",
                    tm.grid.isPassable(b.outsideWindowPos.x, b.outsideWindowPos.y)
                )
                assertTrue(
                    "Town $tType: building ${b.name} outsideWindow must be reachable along walkable streets",
                    field.isReachable(b.outsideWindowPos.x, b.outsideWindowPos.y)
                )
            }

            // Pure ASCII glyph check across town map & all building floor maps
            for (map in listOf(tm) + bundle.buildingFloors) {
                map.grid.rows.forEach { row ->
                    assertTrue(row.all { ch -> ch.code in 32..126 })
                }
                map.exits.forEach { ex ->
                    assertTrue(ex.kind.asciiGlyph.code in 32..126)
                }
            }
        }
    }

    @Test
    fun `same town style creates unique layouts for different settlements and seeds`() {
        for (townType in TownLayoutType.entries) {
            val layouts = (1L..4L).map { seed ->
                val bundle = DndTownMapGenerator.generateTownBundle(
                    campaignId = "camp_unique_${townType.name}",
                    settlementLocationId = "loc_$seed",
                    townName = "Town $seed",
                    townType = townType,
                    seed = seed * 7919L
                )
                val names = bundle.buildings.joinToString("|") { "${it.name}@${it.rectX},${it.rectY},${it.rectW},${it.rectH}" }
                bundle.townMap.grid.rows.joinToString("\n") + names
            }.toSet()
            assertEquals("Each ${townType.name} settlement should have a unique layout", 4, layouts.size)
        }
    }

    @Test
    fun `non-square room shapes carve distinct geometry with full BFS connectivity and zero furniture overlaps`() {
        val shapes = listOf(
            RoomTemplateType.ALLEYWAY,
            RoomTemplateType.MARKETPLACE,
            RoomTemplateType.DUNGEON_WEAVE,
            RoomTemplateType.WAREHOUSE
        )

        for (shape in shapes) {
            for (seed in listOf(11L, 42L, 99L, 313L)) {
                val room = DndRoomService.generateRoomLayout(
                    mapId = "shape_${shape.name}_$seed",
                    campaignId = "camp_shapes",
                    locationId = "loc_${shape.name}",
                    locationName = shape.label,
                    roomType = shape,
                    seed = seed,
                    connectedDestinations = listOf("d1" to "Main Street", "d2" to "Side Gate")
                )
                val grid = room.grid
                val spawn = GridPos(room.playerX, room.playerY)
                assertTrue(
                    "Shape ${shape.name} (seed=$seed) must keep 100% BFS connectivity",
                    DndRoomService.verifyRoomConnectivity(grid, spawn, listOf(spawn))
                )

                // Zero furniture overlap & pure printable ASCII
                val seen = HashSet<GridPos>()
                for (obj in grid.objects) {
                    assertTrue(obj.asciiTag.all { it.code in 32..126 })
                    for (sq in obj.occupiedSquares()) {
                        assertTrue("No overlapping furniture in ${shape.name}", seen.add(sq))
                    }
                }

                when (shape) {
                    RoomTemplateType.ALLEYWAY -> {
                        assertTrue("Alleyway must be wide non-square corridor", grid.width > grid.height)
                        val midY = grid.height / 2
                        assertTrue(
                            "Alleyway central West-to-East corridor along y=$midY must be 100% passable",
                            (0 until grid.width).all { x -> grid.isPassable(x, midY) }
                        )
                        // Top row facade is solid wall (#)
                        assertTrue((0 until grid.width).all { x -> grid.tileAt(x, 0) == TileType.WALL })
                    }
                    RoomTemplateType.MARKETPLACE -> {
                        assertTrue(
                            "Marketplace must include [stl] market stalls",
                            grid.objects.any { it.catalogId == "market_stall" && it.asciiTag == "stl" }
                        )
                        val midX = grid.width / 2
                        val midY = grid.height / 2
                        assertTrue(
                            "Marketplace central aisles must stay clear",
                            (0 until grid.height).all { y -> grid.isPassable(midX, y) } &&
                                (0 until grid.width).all { x -> grid.isPassable(x, midY) }
                        )
                    }
                    RoomTemplateType.DUNGEON_WEAVE -> {
                        // Must have significant interior stone walls (#), not just an empty outer rectangle
                        var interiorWalls = 0
                        var interiorFloors = 0
                        for (y in 2 until grid.height - 2) {
                            for (x in 2 until grid.width - 2) {
                                if (grid.tileAt(x, y) == TileType.WALL) interiorWalls++
                                else interiorFloors++
                            }
                        }
                        assertTrue(
                            "Dungeon weave must carve passages through solid stone (found interiorWalls=$interiorWalls)",
                            interiorWalls >= 18
                        )
                        assertTrue("Dungeon weave must have multiple carved chambers/corridors", interiorFloors >= 24)
                    }
                    RoomTemplateType.WAREHOUSE -> {
                        val midX = grid.width / 2
                        assertTrue(
                            "Warehouse central freight aisle must stay clear",
                            (1 until grid.height - 1).all { y -> grid.isPassable(midX, y) }
                        )
                        assertTrue(
                            "Warehouse must place crates or barrels",
                            grid.objects.any { it.catalogId == "crate" || it.catalogId == "barrel" }
                        )
                    }
                    else -> Unit
                }
            }
        }
    }
}
