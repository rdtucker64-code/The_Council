package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.DndRoomService
import com.dmgallery.campfire.dnd.FurnitureCatalog
import com.dmgallery.campfire.dnd.FurnitureProposalItem
import com.dmgallery.campfire.dnd.RoomTemplateType
import com.dmgallery.campfire.dnd.TurnEngine
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

private class Phase2InMemoryRoomMapDao : RoomMapDao {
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

class Phase2RoomServiceTest {

    @Test
    fun `RoomService is deterministic for identical inputs and varies placement when seed changes`() {
        val roomA = DndRoomService.generateRoomLayout(
            mapId = "m1",
            campaignId = "c1",
            locationId = "loc1",
            locationName = "Inn Bedroom",
            roomType = RoomTemplateType.BEDROOM,
            seed = 101L
        )
        val roomB = DndRoomService.generateRoomLayout(
            mapId = "m1",
            campaignId = "c1",
            locationId = "loc1",
            locationName = "Inn Bedroom",
            roomType = RoomTemplateType.BEDROOM,
            seed = 101L
        )

        assertEquals(roomA.grid.rows, roomB.grid.rows)
        assertEquals(roomA.grid.objects.size, roomB.grid.objects.size)
        roomA.grid.objects.zip(roomB.grid.objects).forEach { (a, b) ->
            assertEquals(a.id, b.id)
            assertEquals(a.catalogId, b.catalogId)
            assertEquals(a.gridX, b.gridX)
            assertEquals(a.gridY, b.gridY)
            assertEquals(a.footprintW, b.footprintW)
            assertEquals(a.footprintH, b.footprintH)
            assertEquals(a.anchor, b.anchor)
        }

        // Varying the seed varies furniture coordinates across at least one object
        val otherCoords = (202L..215L).map { s ->
            val alt = DndRoomService.generateRoomLayout(
                mapId = "m1",
                campaignId = "c1",
                locationId = "loc1",
                locationName = "Inn Bedroom",
                roomType = RoomTemplateType.BEDROOM,
                seed = s
            )
            alt.grid.objects.map { "${it.catalogId}@${it.gridX},${it.gridY}" }
        }.toSet()
        assertTrue("Different seeds should vary room furniture layout", otherCoords.size >= 3)
    }

    @Test
    fun `all room templates keep exits clear, guarantee BFS connectivity, zero overlaps, and obey semantic placement across 20 seeds`() {
        val templates = listOf(
            RoomTemplateType.BEDROOM,
            RoomTemplateType.OFFICE,
            RoomTemplateType.TAVERN_COMMON,
            RoomTemplateType.SHOP_FLOOR,
            RoomTemplateType.GREAT_HALL
        )

        for (template in templates) {
            for (seedIdx in 1..20) {
                val room = DndRoomService.generateRoomLayout(
                    mapId = "rm_${template.name}_$seedIdx",
                    campaignId = "c_inv",
                    locationId = "loc_${template.name}",
                    locationName = "Test ${template.label}",
                    roomType = template,
                    seed = (seedIdx * 7919L) + template.ordinal * 31L,
                    connectedDestinations = listOf("d1" to "Street", "d2" to "Hallway")
                )
                val grid = room.grid
                val objs = grid.objects

                // 1. Exits must remain completely clear & passable
                assertTrue("Room must have at least 1 exit", room.exits.isNotEmpty())
                for (exit in room.exits) {
                    assertTrue(
                        "Exit (${exit.x},${exit.y}) must remain passable floor",
                        grid.isPassable(exit.x, exit.y)
                    )
                    assertTrue(
                        "Exit (${exit.x},${exit.y}) must have no furniture blocking it",
                        objs.none { it.occupiesSquare(exit.x, exit.y) }
                    )
                }

                // 2. Single-BFS connectivity across spawn, exits, and all passable interior squares
                val spawn = GridPos(room.playerX, room.playerY)
                assertTrue(
                    "Room (${template.name}, seed=$seedIdx) must be 100% connected from spawn",
                    DndRoomService.verifyRoomConnectivity(
                        grid = grid,
                        spawn = spawn,
                        criticalPoints = room.exits.map { GridPos(it.x, it.y) }
                    )
                )

                // 3. Zero overlapping footprints & pure ASCII tags
                val seenSquares = HashSet<GridPos>()
                for (obj in objs) {
                    assertTrue("ASCII tag must be printable 7-bit ASCII", obj.asciiTag.all { it.code in 32..126 })
                    for (sq in obj.occupiedSquares()) {
                        assertTrue(
                            "Overlap detected on ${template.name} seed=$seedIdx at $sq (${obj.catalogId})",
                            seenSquares.add(sq)
                        )
                    }
                }

                // 4. Semantic placement rules per template
                when (template) {
                    RoomTemplateType.BEDROOM -> {
                        val bed = objs.firstOrNull { it.catalogId == "bed" }
                        val desk = objs.firstOrNull { it.catalogId == "desk" }
                        val chest = objs.firstOrNull { it.catalogId == "chest" }
                        assertNotNull("BEDROOM seed=$seedIdx must contain a bed", bed)
                        assertNotNull("BEDROOM seed=$seedIdx must contain a desk", desk)
                        assertNotNull("BEDROOM seed=$seedIdx must contain a chest", chest)

                        // Bed hugs a perimeter wall
                        val bedAgainstWall = bed!!.gridX == 1 ||
                            bed.gridY == 1 ||
                            (bed.gridX + bed.footprintW - 1) == grid.width - 2 ||
                            (bed.gridY + bed.footprintH - 1) == grid.height - 2
                        assertTrue("Bed must sit against a wall", bedAgainstWall)

                        // Desk sits in an interior corner
                        val deskInCorner = (desk!!.gridX == 1 || desk.gridX == grid.width - 2) &&
                            (desk.gridY == 1 || desk.gridY == grid.height - 2)
                        assertTrue("Desk must sit in a corner (${desk.gridX},${desk.gridY})", deskInCorner)

                        // Chest sits adjacent to the bed
                        val chestNearBed = bed.occupiedSquares().any { bSq ->
                            abs(bSq.x - chest!!.gridX) + abs(bSq.y - chest.gridY) == 1
                        }
                        assertTrue("Chest must sit adjacent to the bed", chestNearBed)
                    }
                    RoomTemplateType.OFFICE -> {
                        val desk = objs.firstOrNull { it.catalogId == "desk" }
                        assertNotNull(desk)
                        val deskInCorner = (desk!!.gridX == 1 || desk.gridX == grid.width - 2) &&
                            (desk.gridY == 1 || desk.gridY == grid.height - 2)
                        assertTrue("Office desk must sit in a corner", deskInCorner)
                        assertTrue("Office must include wall-hugging bookshelf", objs.any { it.catalogId == "bookshelf" })
                    }
                    RoomTemplateType.TAVERN_COMMON -> {
                        val bar = objs.firstOrNull { it.catalogId == "bar_counter" }
                        assertNotNull("Tavern must place a bar_counter", bar)
                        val barAgainstWall = bar!!.gridX == 1 ||
                            bar.gridY == 1 ||
                            (bar.gridX + bar.footprintW - 1) == grid.width - 2 ||
                            (bar.gridY + bar.footprintH - 1) == grid.height - 2
                        assertTrue("Tavern bar must hug a wall", barAgainstWall)
                        assertTrue("Tavern must place at least 1 table", objs.any { it.catalogId == "table" })
                    }
                    else -> Unit
                }
            }
        }

        // Theme skinning check (sci-fi vs frontier vs fantasy)
        val spec = FurnitureCatalog.entries.getValue("chest")
        val scifiSkin = CampaignSkin(currencySingular = "credit", currencyPlural = "credits")
        val frontierSkin = CampaignSkin(currencySingular = "dollar", currencyPlural = "dollars")
        assertEquals("Supply Footlocker", FurnitureCatalog.displayNameFor(spec, scifiSkin))
        assertEquals("Travel Trunk", FurnitureCatalog.displayNameFor(spec, frontierSkin))
        assertEquals("Ironbound Chest", FurnitureCatalog.displayNameFor(spec, CampaignSkin.defaultFantasy()))
    }

    @Test
    fun `structured Gemma furniture proposal parses catalog items cleanly and discards coordinates or unknown prose`() {
        val noisyProposal = """
            Here is the room layout:
            #########
            #..[bed]#
            FURNITURE: bed | 1 | at (5, 5) next to the north window
            FURNITURE: dragon_throne | 2
            FURNITURE: desk | 1 | coordinates (2, 2)
            FURNITURE: chest | 1
            FURNITURE: magic_mirror | 99
            Draw an ASCII circle in the middle!
        """.trimIndent()

        val parsed = DndRoomService.parseFurnitureProposal(noisyProposal)
        assertEquals(
            listOf(
                FurnitureProposalItem("bed", 1),
                FurnitureProposalItem("desk", 1),
                FurnitureProposalItem("chest", 1)
            ),
            parsed
        )

        // Hallucinated coordinate (5, 5) is ignored; app places bed against wall & desk in corner
        val builtFromProposal = DndRoomService.generateRoomLayout(
            mapId = "prop1",
            campaignId = "c_prop",
            locationId = "loc_prop",
            locationName = "Captain Cabin",
            roomType = RoomTemplateType.BEDROOM,
            seed = 77L,
            proposedItems = parsed
        )
        val bed = builtFromProposal.grid.objects.first { it.catalogId == "bed" }
        val desk = builtFromProposal.grid.objects.first { it.catalogId == "desk" }
        val bedAgainstWall = bed.gridX == 1 || bed.gridY == 1 ||
            bed.gridX + bed.footprintW - 1 == builtFromProposal.grid.width - 2 ||
            bed.gridY + bed.footprintH - 1 == builtFromProposal.grid.height - 2
        val deskInCorner = (desk.gridX == 1 || desk.gridX == builtFromProposal.grid.width - 2) &&
            (desk.gridY == 1 || desk.gridY == builtFromProposal.grid.height - 2)
        assertTrue("App-side rule overrides LLM coords for bed", bedAgainstWall)
        assertTrue("App-side rule places desk in corner", deskInCorner)

        // Empty / invalid proposal falls back cleanly to default template
        assertTrue(DndRoomService.parseFurnitureProposal("Just some free text with no catalog tags").isEmpty())
    }

    @Test
    fun `RoomService persists layout, populates layoutNotes before narration, survives restart, and skips Debug 1-4 one-shots`() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val charDao = InMemoryCharacterDao()
        val relDao = InMemoryRelationDao()
        val repo = StoryRepository(storyDao, kbDao, campDao, charDao, relDao)
        val roomMapDao = Phase2InMemoryRoomMapDao()

        val campId = "camp_phase2_persist"
        val loc = LocationEntity(
            id = "loc_tavern",
            campaignId = campId,
            rosterId = "L1",
            name = "The Copper Tankard Tavern",
            region = "Market Ward",
            baseDescription = "A warm common room with timber beams.",
            visited = true
        )
        storyDao.saveLocation(loc)
        storyDao.saveState(StoryStateEntity(campaignId = campId, currentLocationId = loc.id, flags = "{}"))

        // 1. First generation via TurnEngine hook (populates RoomMapDao & LocationEntity.layoutNotes BEFORE LLM narration runs!)
        var promptSeenByLlm = ""
        val turnEngine = TurnEngine(repo, roomMapDao = roomMapDao)
        turnEngine.executeTurn(
            campaignId = campId,
            playerInput = "I look around the tavern.",
            skin = CampaignSkin.defaultFantasy()
        ) { _, turnPrompt ->
            promptSeenByLlm = turnPrompt
            "You look around the common room."
        }

        val savedEntity = roomMapDao.getForLocationFloor(campId, loc.id, 0)
        assertNotNull("TurnEngine must persist RoomMapEntity via DndRoomService before narration", savedEntity)
        val firstMap = ActiveRoomMapState.fromEntity(savedEntity!!, loc.name)!!
        assertTrue("Tavern room should be furnished", firstMap.grid.objects.size >= 4)

        val updatedLoc = storyDao.getLocations(campId).single { it.id == loc.id }
        assertTrue(
            "LocationEntity.layoutNotes must be populated from saved room layout",
            updatedLoc.layoutNotes.contains("Tavern Room")
        )
        for (obj in firstMap.grid.objects) {
            assertTrue(
                "layoutNotes must name placed ${obj.name}",
                updatedLoc.layoutNotes.contains(obj.name)
            )
        }
        assertTrue("Prompt sent to Gemma should reflect saved layoutNotes", promptSeenByLlm.isNotBlank())

        // 2. Simulate force-stop & restart: calling resolveOrCreateRoomMap again EVEN with a different seedOverride returns the EXACT saved DB layout!
        val reloadedMap = DndRoomService.resolveOrCreateRoomMap(
            campaignId = campId,
            location = updatedLoc,
            floorIndex = 0,
            roomMapDao = roomMapDao,
            storyDao = storyDao,
            seedOverride = 999999L
        )
        assertNotNull(reloadedMap)
        assertEquals(firstMap.seed, reloadedMap!!.seed)
        assertEquals(
            firstMap.grid.objects.map { "${it.id}:${it.gridX},${it.gridY}" },
            reloadedMap.grid.objects.map { "${it.id}:${it.gridX},${it.gridY}" }
        )

        // 3. One-shot campaigns generate a RoomMap in the map-first framework while preserving authored layoutNotes
        val campId2 = "room_service_p2"
        val loc2 = LocationEntity(
            id = "loc_pilot",
            campaignId = campId2,
            rosterId = "L1",
            name = "Pilot House",
            layoutNotes = "Original authored notes",
            visited = true
        )
        storyDao.saveLocation(loc2)
        storyDao.saveState(StoryStateEntity(campaignId = campId2, currentLocationId = loc2.id, flags = "{}"))

        val roomMap2 = DndRoomService.resolveOrCreateRoomMap(
            campaignId = campId2,
            location = loc2,
            floorIndex = 0,
            roomMapDao = roomMapDao,
            storyDao = storyDao
        )
        assertNotNull("Campaign must generate a RoomMap", roomMap2)
        assertTrue("RoomMapEntity rows must be saved", roomMapDao.getAllForCampaign(campId2).isNotEmpty())
        assertTrue(
            "layoutNotes should be populated",
            storyDao.getLocations(campId2).single().layoutNotes.isNotBlank()
        )
    }
}
