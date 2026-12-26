package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.DndTownMapGenerator
import com.dmgallery.campfire.dnd.NpcRoutineEngine
import com.dmgallery.campfire.dnd.TownLayoutType
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MovementTimeAndRoutineTest {

    private class InMemoryRoomMapDao : RoomMapDao {
        private val rows = LinkedHashMap<String, RoomMapEntity>()
        override suspend fun getById(id: String): RoomMapEntity? = rows[id]
        override suspend fun getForLocationFloor(campaignId: String, locationId: String, floorIndex: Int): RoomMapEntity? =
            rows.values.firstOrNull { it.campaignId == campaignId && it.locationId == locationId && it.floorIndex == floorIndex }
        override suspend fun getAllForCampaign(campaignId: String): List<RoomMapEntity> =
            rows.values.filter { it.campaignId == campaignId }
        override suspend fun save(roomMap: RoomMapEntity) { rows[roomMap.id] = roomMap }
        override suspend fun deleteForCampaign(campaignId: String) {
            rows.entries.removeAll { it.value.campaignId == campaignId }
        }
    }

    @Test
    fun normal30ftAndDash60ftBothEqualExactlySixSeconds() {
        // Normal walk: 30ft at 30ft/round = 12 half-seconds = 6s
        assertEquals(12, NpcRoutineEngine.computeWalkElapsedHalfSeconds(30, 30, isDash = false))
        assertEquals(6, NpcRoutineEngine.computeWalkElapsedSeconds(30, 30, isDash = false))

        // Dash walk: 60ft at 30ft/round = 12 half-seconds = 6s
        assertEquals(12, NpcRoutineEngine.computeWalkElapsedHalfSeconds(60, 30, isDash = true))
        assertEquals(6, NpcRoutineEngine.computeWalkElapsedSeconds(60, 30, isDash = true))

        // 12 individual 5-ft Dash steps accumulate to exact 12 half-seconds = 6s
        var totalHalf = 0
        repeat(12) {
            totalHalf += NpcRoutineEngine.computeWalkElapsedHalfSeconds(5, 30, isDash = true)
        }
        assertEquals(12, totalHalf)
    }

    @Test
    fun openWorldTownNpcsReceiveHomesJobsAndMoveLocally() = runBlocking {
        val cid = "open_world_routine_test"
        val storyDao = InMemoryStoryDao()
        val roomMapDao = InMemoryRoomMapDao()
        val repo = StoryRepository(
            storyDao,
            InMemoryKbEntryDao(),
            InMemoryCampaignDao(),
            InMemoryCharacterDao(),
            InMemoryRelationDao(),
            roomMapDao = roomMapDao
        )
        val townLoc = LocationEntity(
            id = "${cid}_L1",
            campaignId = cid,
            rosterId = "L1",
            name = "Brindleford",
            region = "A lively river village with a tavern, smithy, and timber cottages.",
            visited = true
        )
        storyDao.saveLocation(townLoc)
        storyDao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 600, currentLocationId = townLoc.id))
        storyDao.saveNpc(NpcEntity("${cid}_N1", cid, "N1", "Bram Ironhand", homeLocationId = townLoc.id, lastSeenLocationId = townLoc.id, role = "Blacksmith"))
        storyDao.saveNpc(NpcEntity("${cid}_N2", cid, "N2", "Maren Kettle", homeLocationId = townLoc.id, lastSeenLocationId = townLoc.id, role = "Town Guard"))

        val townMap = DndTownMapGenerator.resolveOrCreateTownMaps(
            campaignId = cid,
            settlementLocation = townLoc,
            townTypeOverride = TownLayoutType.FARMING_TOWN,
            storyRepository = repo
        )
        assertNotNull(townMap)

        val fl = JSONObject(storyDao.getState(cid)!!.flags)
        val smithProfile = NpcRoutineEngine.getRoutineProfile(fl, "${cid}_N1")
        assertNotNull("Blacksmith must receive a daily routine profile", smithProfile)
        assertTrue("Blacksmith must have a residential homeMapId", smithProfile!!.homeMapId.isNotBlank())
        assertTrue("Blacksmith must have a workplace workMapId", smithProfile.workMapId.isNotBlank())
        assertTrue("Blacksmith must have a leisureMapId", smithProfile.leisureMapId.isNotBlank())

        // Guard (N2) works on town streets during daytime (minute 600 = 10:00 AM) and should move locally on time ticks
        val guardStart = townMap!!.npcs.firstOrNull { it.npcId == "${cid}_N2" }
        assertNotNull("Guard should be on town street during daytime work hours", guardStart)
        val tick = NpcRoutineEngine.advanceWorldTimeByHalfSeconds(
            repo = repo,
            campaignId = cid,
            deltaHalfSeconds = 12,
            activeMapId = townMap.mapId
        )
        assertTrue("Town guard should walk ambient waypoints instead of standing static", tick.npcMoveAnimations.isNotEmpty())
    }

    @Test
    fun dmChatTalkAndMoveCommandsPlanPhysicalWalksOnMap() = runBlocking {
        val cid = "dm_chat_walk_sync_test"
        val storyDao = InMemoryStoryDao()
        val roomMapDao = InMemoryRoomMapDao()
        val repo = StoryRepository(storyDao, InMemoryKbEntryDao(), roomMapDao = roomMapDao)
        val townLoc = LocationEntity(
            id = "${cid}_L1",
            campaignId = cid,
            rosterId = "L1",
            name = "Brindleford",
            region = "A timber village with a tavern and smithy.",
            visited = true
        )
        storyDao.saveLocation(townLoc)
        storyDao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 600, currentLocationId = townLoc.id))
        storyDao.saveNpc(NpcEntity("${cid}_N1", cid, "N1", "Maren Kettle", homeLocationId = townLoc.id, lastSeenLocationId = townLoc.id, role = "Town Guard"))

        val townMap = DndTownMapGenerator.resolveOrCreateTownMaps(
            campaignId = cid,
            settlementLocation = townLoc,
            townTypeOverride = TownLayoutType.FARMING_TOWN,
            storyRepository = repo
        )!!
        val buildingExit = townMap.exits.first { it.destMapId.isNotBlank() }
        val buildingMap = ActiveRoomMapState.fromEntity(roomMapDao.getById(buildingExit.destMapId)!!)!!

        // 1. Same-room talk walks @ adjacent to the NPC
        val guard = townMap.npcs.first()
        val talkPlan = planDmTurnMapTransition(
            prevRoom = townMap,
            destRoom = townMap,
            conversationNpcName = guard.name
        )
        assertEquals(guard.npcId, talkPlan.targetNpcToken?.npcId)
        val walkedPos = talkPlan.updatedDestMap!!
        assertTrue(
            "Player must end adjacent to ${guard.name} (${guard.x},${guard.y}), got (${walkedPos.playerX},${walkedPos.playerY})",
            BattleMap.chebyshevDistance(walkedPos.playerX, walkedPos.playerY, guard.x, guard.y) <= 1
        )

        // 2. Room-to-room move walks @ to exit door and lands at paired landing
        val movePlan = planDmTurnMapTransition(
            prevRoom = townMap,
            destRoom = buildingMap,
            conversationNpcName = null
        )
        assertTrue(movePlan.roomChanged)
        assertTrue("Player must walk to exit door before transitioning", movePlan.preTransitionSteps.isNotEmpty())
        assertEquals(buildingExit.destX, movePlan.updatedDestMap!!.playerX)
        assertEquals(buildingExit.destY, movePlan.updatedDestMap!!.playerY)
    }

    @Test
    fun openWorldTownPopulatesUniqueQuickPullNpcsWithStrictSingleMapOwnership() = runBlocking {
        val cid = "town_unique_pop_test"
        val storyDao = InMemoryStoryDao()
        val roomMapDao = InMemoryRoomMapDao()
        val repo = StoryRepository(storyDao, InMemoryKbEntryDao(), roomMapDao = roomMapDao)
        val townLoc = LocationEntity(
            id = "${cid}_L1",
            campaignId = cid,
            rosterId = "L1",
            name = "Oakhaven",
            region = "A timber crossroads town with a tavern, smithy, market stall, and cottages.",
            visited = true
        )
        storyDao.saveLocation(townLoc)
        storyDao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 600, currentLocationId = townLoc.id))
        // Start with only 1 NPC; quick-pull should populate the town to 6..8 unique NPCs
        storyDao.saveNpc(NpcEntity("${cid}_N1", cid, "N1", "Seren Vale", homeLocationId = townLoc.id, lastSeenLocationId = townLoc.id, role = "Innkeeper"))

        val townMap = DndTownMapGenerator.resolveOrCreateTownMaps(
            campaignId = cid,
            settlementLocation = townLoc,
            townTypeOverride = TownLayoutType.FARMING_TOWN,
            storyRepository = repo
        )
        assertNotNull(townMap)

        val allNpcs = storyDao.getNpcs(cid).filter { it.status == "ALIVE" }
        assertTrue("Town should populate 6..8 living NPCs, got ${allNpcs.size}", allNpcs.size in 6..8)
        assertEquals(
            "Every town NPC must have a unique name",
            allNpcs.size,
            allNpcs.map { it.name.trim().lowercase() }.toSet().size
        )

        // Every NPC must appear on strictly ONE persisted map across town street + all building floors
        val allMaps = roomMapDao.getAllForCampaign(cid).mapNotNull { ActiveRoomMapState.fromEntity(it) }
        val fl = JSONObject(storyDao.getState(cid)!!.flags)
        for (npc in allNpcs) {
            val prof = NpcRoutineEngine.getRoutineProfile(fl, npc.id)
            assertNotNull("Every town NPC must have a routine profile: ${npc.name}", prof)
            assertTrue("Every town NPC must have a non-blank currentMapId: ${npc.name}", prof!!.currentMapId.isNotBlank())
            val mapsContainingNpc = allMaps.filter { m -> m.npcs.any { it.npcId == npc.id } }
            assertEquals(
                "NPC ${npc.name} (${npc.id}) must appear on strictly 1 map, found on ${mapsContainingNpc.map { it.mapId }}",
                1,
                mapsContainingNpc.size
            )
            assertEquals(prof.currentMapId, mapsContainingNpc.first().mapId)
        }
    }

    @Test
    fun npcMultiFloorCrossBuildingRoutingTakesHopByHopExits() = runBlocking {
        val cid = "hop_by_hop_routing_test"
        val storyDao = InMemoryStoryDao()
        val roomMapDao = InMemoryRoomMapDao()
        val repo = StoryRepository(storyDao, InMemoryKbEntryDao(), roomMapDao = roomMapDao)
        val townLoc = LocationEntity(
            id = "${cid}_L1",
            campaignId = cid,
            rosterId = "L1",
            name = "Millbrook",
            region = "A farming town with cottages, a tavern, and a blacksmith.",
            visited = true
        )
        storyDao.saveLocation(townLoc)
        storyDao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 600, currentLocationId = townLoc.id))

        val townMap = DndTownMapGenerator.resolveOrCreateTownMaps(
            campaignId = cid,
            settlementLocation = townLoc,
            townTypeOverride = TownLayoutType.FARMING_TOWN,
            storyRepository = repo
        )!!
        val allMaps = roomMapDao.getAllForCampaign(cid).mapNotNull { ActiveRoomMapState.fromEntity(it) }
        val upperFloor = allMaps.firstOrNull { it.floorIndex > 0 }
        assertNotNull("Town should include at least one 2nd-floor interior", upperFloor)
        val groundOfUpper = allMaps.first { it.mapId == upperFloor!!.exits.first { ex -> ex.kind == MapExitKind.STAIRS_DOWN }.destMapId }
        val otherBuildingGround = allMaps.first { it.mapId != townMap.mapId && it.mapId != groundOfUpper.mapId && it.floorIndex == 0 }

        // Hop 1: Upper floor -> ground floor via STAIRS_DOWN
        val hop1 = NpcRoutineEngine.findNextHopExitTowardMap(cid, upperFloor!!, otherBuildingGround.mapId, repo)
        assertNotNull("Must find hop 1 from upper floor", hop1)
        assertEquals(MapExitKind.STAIRS_DOWN, hop1!!.kind)
        assertEquals(groundOfUpper.mapId, hop1.destMapId)

        // Hop 2: Ground floor -> town street via DOOR
        val hop2 = NpcRoutineEngine.findNextHopExitTowardMap(cid, groundOfUpper, otherBuildingGround.mapId, repo)
        assertNotNull("Must find hop 2 from ground floor", hop2)
        assertEquals(townMap.mapId, hop2!!.destMapId)

        // Hop 3: Town street -> target building ground floor
        val hop3 = NpcRoutineEngine.findNextHopExitTowardMap(cid, townMap, otherBuildingGround.mapId, repo)
        assertNotNull("Must find hop 3 from town street", hop3)
        assertEquals(otherBuildingGround.mapId, hop3!!.destMapId)
    }
}
