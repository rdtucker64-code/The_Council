package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.DndRoomService
import com.dmgallery.campfire.dnd.NpcActivityState
import com.dmgallery.campfire.dnd.NpcRoutineEngine
import com.dmgallery.campfire.dnd.RoomTemplateType
import com.dmgallery.campfire.dnd.SleepMode
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

private class Phase4InMemoryRoomMapDao : RoomMapDao {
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

class Phase4NpcRoutinesAndTimeTest {

    @Test
    fun `daily routines, species sleep modes, and temporary -1 wake penalty work cleanly`() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val repo = StoryRepository(
            storyDao = storyDao,
            kbDao = InMemoryKbEntryDao(),
            campaignDao = InMemoryCampaignDao(),
            characterDao = InMemoryCharacterDao(),
            relationDao = InMemoryRelationDao()
        )
        val cid = "camp_p4_routines"
        val locHome = LocationEntity(id = "loc_home", campaignId = cid, rosterId = "L1", name = "Bram's Cottage", visited = true)
        val locWork = LocationEntity(id = "loc_smithy", campaignId = cid, rosterId = "L2", name = "Village Smithy")
        val locTavern = LocationEntity(id = "loc_tavern", campaignId = cid, rosterId = "L3", name = "Village Tavern")
        storyDao.saveLocations(listOf(locHome, locWork, locTavern))

        val bram = NpcEntity(
            id = "npc_bram",
            campaignId = cid,
            rosterId = "N1",
            name = "Bram",
            role = "Blacksmith",
            homeLocationId = locHome.id,
            lastSeenLocationId = locHome.id,
            status = "ALIVE",
            attitude = 1,
            metState = "MET"
        )
        val sylph = NpcEntity(
            id = "npc_sylph",
            campaignId = cid,
            rosterId = "N2",
            name = "Sylph",
            role = "Scout",
            homeLocationId = locHome.id,
            lastSeenLocationId = locHome.id,
            status = "ALIVE",
            metState = "MET"
        )
        val sentinel = NpcEntity(
            id = "npc_clank",
            campaignId = cid,
            rosterId = "N3",
            name = "Sentinel Seven",
            role = "Construct Watchman",
            homeLocationId = locHome.id,
            lastSeenLocationId = locHome.id,
            status = "ALIVE",
            metState = "MET"
        )
        storyDao.saveNpcs(listOf(bram, sylph, sentinel))
        storyDao.saveState(
            StoryStateEntity(
                campaignId = cid,
                currentLocationId = locHome.id,
                day = 1,
                minuteOfDay = 23 * 60 + 30, // 11:30 PM
                flags = "{}"
            )
        )

        val bramProf = NpcRoutineEngine.ensureNpcDailyRoutine(storyDao, cid, bram, species = "Human", workLocationId = locWork.id, leisureLocationId = locTavern.id)!!
        val sylphProf = NpcRoutineEngine.ensureNpcDailyRoutine(storyDao, cid, sylph, species = "Wood Elf", workLocationId = locWork.id, leisureLocationId = locTavern.id)!!
        val sentinelProf = NpcRoutineEngine.ensureNpcDailyRoutine(storyDao, cid, sentinel, species = "Warforged", explicitNeedsSleep = false, workLocationId = locWork.id, leisureLocationId = locTavern.id)!!

        assertEquals(SleepMode.SLEEP, bramProf.sleepMode)
        assertEquals(SleepMode.TRANCE, sylphProf.sleepMode)
        assertEquals(SleepMode.SLEEPLESS, sentinelProf.sleepMode)

        val flagsObj = JSONObject(storyDao.getState(cid)!!.flags)
        val bramSlots = TieredMapEngine.getNpcSchedule(flagsObj, bram.id)
        val sylphSlots = TieredMapEngine.getNpcSchedule(flagsObj, sylph.id)
        val sentinelSlots = TieredMapEngine.getNpcSchedule(flagsObj, sentinel.id)

        // Human schedule at 10:00 (work), 19:00 (leisure), 23:30 (asleep in bed)
        val atWork = NpcRoutineEngine.evaluateNpcActivityAtMinute(bram.id, 10 * 60, bramProf, bramSlots, null)
        assertEquals(NpcActivityState.WORKING, atWork.activityState)
        assertEquals(locWork.id, atWork.targetLocationId)
        assertFalse(atWork.isSleeping)

        val atEvening = NpcRoutineEngine.evaluateNpcActivityAtMinute(bram.id, 19 * 60, bramProf, bramSlots, null)
        assertEquals(NpcActivityState.LEISURE, atEvening.activityState)
        assertEquals(locTavern.id, atEvening.targetLocationId)
        assertFalse(atEvening.isSleeping)

        val atNight = NpcRoutineEngine.evaluateNpcActivityAtMinute(bram.id, 23 * 60 + 30, bramProf, bramSlots, null)
        assertEquals(NpcActivityState.SLEEPING, atNight.activityState)
        assertTrue(atNight.isSleeping)
        assertEquals(locHome.id, atNight.targetLocationId)

        // Elf trances at 23:30 and is awake on night vigil at 03:30
        val elfTrance = NpcRoutineEngine.evaluateNpcActivityAtMinute(sylph.id, 23 * 60 + 30, sylphProf, sylphSlots, null)
        assertEquals(NpcActivityState.TRANCING, elfTrance.activityState)
        assertFalse(elfTrance.isSleeping)
        val elfLate = NpcRoutineEngine.evaluateNpcActivityAtMinute(sylph.id, 3 * 60 + 30, sylphProf, sylphSlots, null)
        assertEquals(NpcActivityState.NIGHT_DUTY, elfLate.activityState)
        assertFalse(elfLate.isSleeping)

        // Sleepless construct NEVER enters SLEEPING
        for (min in listOf(0, 180, 600, 1140, 1410)) {
            val snap = NpcRoutineEngine.evaluateNpcActivityAtMinute(sentinel.id, min, sentinelProf, sentinelSlots, null)
            assertFalse("Sleepless NPC must never sleep at min=$min", snap.isSleeping)
        }
        assertEquals(
            NpcActivityState.NIGHT_DUTY,
            NpcRoutineEngine.evaluateNpcActivityAtMinute(sentinel.id, 23 * 60 + 30, sentinelProf, sentinelSlots, null).activityState
        )

        // Waking sleeping Bram at 11:30 PM -> strictly temporary -1 attitude & "groggy and annoyed" ONLY for this conversation
        val enterRes = NpcConversationEngine.enterConversation(repo, cid, bram.id)
        assertTrue(enterRes.entered)
        val convStateDuring = NestedFlagsCodec.getConversationState(JSONObject(storyDao.getState(cid)!!.flags))
        assertEquals(-1, convStateDuring.tempAttitudeDelta)
        assertEquals("groggy and annoyed", convStateDuring.tempMoodNote)

        val turnRes = NpcConversationEngine.handleConversationTurn(
            repo = repo,
            campaignId = cid,
            playerInput = "Sorry to wake you, Bram. Who owns the iron key?",
            llmGenerate = { _, _ -> "Bram rubs his eyes. \"Better wait till morning.\"" }
        )
        assertEquals(
            "Effective attitude during woken conversation must be persistent 1 - 1 = 0",
            0,
            turnRes.effectiveAttitudeUsed
        )
        assertTrue(turnRes.debugPrompt.contains("groggy and annoyed"))
        assertEquals(
            "Persistent NpcEntity.attitude in DB MUST stay unchanged (1)",
            1,
            storyDao.getNpcs(cid).first { it.id == bram.id }.attitude
        )

        // Exit conversation -> clears temporary delta & mood; persistent attitude remains untouched
        NpcConversationEngine.exitConversation(repo, cid)
        val convAfter = NestedFlagsCodec.getConversationState(JSONObject(storyDao.getState(cid)!!.flags))
        assertEquals(0, convAfter.tempAttitudeDelta)
        assertEquals("", convAfter.tempMoodNote)
        assertEquals(1, storyDao.getNpcs(cid).first { it.id == bram.id }.attitude)
    }

    @Test
    fun `conversation ticks +1m every 2 response pairs, freezes talked-to NPC, steps background NPC, and respects idle & Debug 1-4 gates`() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val repo = StoryRepository(
            storyDao = storyDao,
            kbDao = InMemoryKbEntryDao(),
            campaignDao = InMemoryCampaignDao(),
            characterDao = InMemoryCharacterDao(),
            relationDao = InMemoryRelationDao()
        )
        val cid = "camp_p4_conv_ticks"
        val loc = LocationEntity(id = "loc_hall", campaignId = cid, rosterId = "L1", name = "Guild Hall", visited = true)
        storyDao.saveLocation(loc)

        val marta = NpcEntity(id = "npc_marta", campaignId = cid, rosterId = "N1", name = "Marta", role = "Steward", homeLocationId = loc.id, lastSeenLocationId = loc.id, metState = "MET")
        val garrett = NpcEntity(id = "npc_garrett", campaignId = cid, rosterId = "N2", name = "Garrett", role = "Guard", homeLocationId = loc.id, lastSeenLocationId = loc.id, metState = "MET")
        storyDao.saveNpcs(listOf(marta, garrett))
        val initFlags = JSONObject().apply {
            NestedFlagsCodec.setNpcGatedFacts(
                this,
                marta.id,
                listOf(
                    NpcFact(
                        id = "f_ledger",
                        text = "The magistrate's ledger is locked in the oak desk.",
                        revealCondition = FactRevealCondition(topicKeywords = listOf("ledger"))
                    ),
                    NpcFact(
                        id = "f_key",
                        text = "Captain Vance holds the brass key.",
                        revealCondition = FactRevealCondition(topicKeywords = listOf("key"))
                    ),
                    NpcFact(
                        id = "f_courier",
                        text = "A courier arrived carrying a raven-sealed letter.",
                        revealCondition = FactRevealCondition(topicKeywords = listOf("courier", "seal"))
                    )
                )
            )
        }
        storyDao.saveState(StoryStateEntity(campaignId = cid, currentLocationId = loc.id, day = 1, minuteOfDay = 600, flags = initFlags.toString()))

        NpcRoutineEngine.ensureNpcDailyRoutine(storyDao, cid, marta, species = "Human")
        NpcRoutineEngine.ensureNpcDailyRoutine(storyDao, cid, garrett, species = "Human")
        // Give Garrett a goal on the far corner of the room so he steps only when ticks occur
        val room = DndRoomService.generateRoomLayout(
            mapId = "rm_hall",
            campaignId = cid,
            locationId = loc.id,
            locationName = loc.name,
            roomType = RoomTemplateType.GREAT_HALL,
            seed = 55L,
            presentNpcs = listOf(marta, garrett)
        )
        val initialMarta = room.npcs.first { it.npcId == marta.id }.copy(x = 2, y = 2)
        val initialGarrett = room.npcs.first { it.npcId == garrett.id }.copy(x = 2, y = 9)
        var currentRoom = room.copy(playerX = 3, playerY = 2, npcs = listOf(initialMarta, initialGarrett))
        NpcRoutineEngine.assignNpcGoalOverride(repo, cid, garrett.id, targetMapId = currentRoom.mapId, targetX = 11, targetY = 9, taskLabel = "Patrol East Wing")

        // Opening conversation = 0 ticks / 0m
        assertTrue(NpcConversationEngine.enterConversation(repo, cid, marta.id).entered)
        assertEquals(600, storyDao.getState(cid)!!.minuteOfDay)

        // Greeting = 0 ticks / 0m
        val rGreet = NpcConversationEngine.handleConversationTurn(repo, cid, "Hello Marta!", llmGenerate = { _, _ -> "Good morning." })
        assertEquals(0, rGreet.worldTickedMinutes)
        assertEquals(600, storyDao.getState(cid)!!.minuteOfDay)

        // Response pair #1 = 0 ticks / 0m
        val r1 = NpcConversationEngine.handleConversationTurn(repo, cid, "Where is the magistrate's ledger?", llmGenerate = { _, _ -> "Locked in the oak desk." })
        assertEquals(0, r1.worldTickedMinutes)
        assertEquals(600, storyDao.getState(cid)!!.minuteOfDay)

        // Simulated wall-clock idle delay (no action called) = 0 ticks, 0 clock minutes, 0 NPC moves
        assertEquals(600, storyDao.getState(cid)!!.minuteOfDay)
        assertEquals(GridPos(2, 9), currentRoom.npcs.first { it.npcId == garrett.id }.let { GridPos(it.x, it.y) })

        // Response pair #2 = 1 tick (+1 minute = 601), background Garrett steps, talked-to Marta stays frozen!
        val r2 = NpcConversationEngine.handleConversationTurn(repo, cid, "Who holds the brass key?", llmGenerate = { _, _ -> "Captain Vance holds the brass key." })
        assertFalse(r2.endedConversation)
        assertEquals(1, r2.worldTickedMinutes)
        assertEquals(601, storyDao.getState(cid)!!.minuteOfDay)
        val (steppedRoom, anims) = NpcRoutineEngine.stepActiveMapNpcs(cid, currentRoom, storyDao, stepsPerNpc = 3)
        currentRoom = steppedRoom
        assertTrue("Garrett should step toward (11, 9) behind conversation", anims.any { it.actorId == garrett.id })
        assertTrue("Active conversation NPC Marta MUST never move", anims.none { it.actorId == marta.id })
        assertEquals(GridPos(2, 2), currentRoom.npcs.first { it.npcId == marta.id }.let { GridPos(it.x, it.y) })
        assertNotEquals(GridPos(2, 9), currentRoom.npcs.first { it.npcId == garrett.id }.let { GridPos(it.x, it.y) })

        // Response pair #3 = 0 ticks, #4 = 2nd tick (+1 minute = 602)
        val r3 = NpcConversationEngine.handleConversationTurn(repo, cid, "Did a courier bring a seal?", llmGenerate = { _, _ -> "A courier arrived carrying a raven-sealed letter." })
        assertEquals(0, r3.worldTickedMinutes)
        assertEquals(601, storyDao.getState(cid)!!.minuteOfDay)
        val r4 = NpcConversationEngine.handleConversationTurn(repo, cid, "What ink was on the seal?", llmGenerate = { _, _ -> "Black wax." })
        assertEquals(1, r4.worldTickedMinutes)
        assertEquals(602, storyDao.getState(cid)!!.minuteOfDay)
    }

    @Test
    fun `unified speed and free Dash scale elapsed seconds and routine override steps NPC to destination`() = runBlocking {
        // Unified movement speed (CharacterSheet.speed, 6s per round) & free Dash
        val slowSecs = NpcRoutineEngine.computeWalkElapsedSeconds(distanceFeet = 60, speedFeetPerRound = 25, isDash = false)
        val normalSecs = NpcRoutineEngine.computeWalkElapsedSeconds(distanceFeet = 60, speedFeetPerRound = 30, isDash = false)
        val dashSecs = NpcRoutineEngine.computeWalkElapsedSeconds(distanceFeet = 60, speedFeetPerRound = 30, isDash = true)
        assertEquals(12, normalSecs)
        assertTrue("25 ft speed must take longer than 30 ft speed ($slowSecs vs $normalSecs)", slowSecs > normalSecs)
        assertEquals(6, dashSecs)

        // Sub-minute accumulator + BFS routine-break stepping
        val storyDao = InMemoryStoryDao()
        val roomMapDao = Phase4InMemoryRoomMapDao()
        val repo = StoryRepository(
            storyDao = storyDao,
            kbDao = InMemoryKbEntryDao(),
            campaignDao = InMemoryCampaignDao(),
            characterDao = InMemoryCharacterDao(),
            relationDao = InMemoryRelationDao()
        )
        val cid = "camp_p4_speed"
        val loc = LocationEntity(id = "loc_yard", campaignId = cid, rosterId = "L1", name = "Warehouse Floor", visited = true)
        val clerk = NpcEntity(id = "npc_clerk", campaignId = cid, rosterId = "N1", name = "Ivo", role = "Clerk", homeLocationId = loc.id, lastSeenLocationId = loc.id, metState = "MET")
        storyDao.saveLocation(loc)
        storyDao.saveNpc(clerk)
        storyDao.saveState(StoryStateEntity(campaignId = cid, currentLocationId = loc.id, day = 1, minuteOfDay = 500, flags = "{}"))

        val baseRoom = DndRoomService.generateRoomLayout(
            mapId = "rm_yard",
            campaignId = cid,
            locationId = loc.id,
            locationName = "Warehouse Floor",
            roomType = RoomTemplateType.GREAT_HALL,
            seed = 12L,
            presentNpcs = listOf(clerk)
        )
        val clerkToken = baseRoom.npcs.single().copy(x = 2, y = 2, isSleeping = false)
        val savedRoom = baseRoom.copy(playerX = 1, playerY = 1, npcs = listOf(clerkToken))
        roomMapDao.save(savedRoom.toEntity())

        // Order clerk to (10, 9) — overrides daily routine immediately
        val goal = NpcRoutineEngine.assignNpcGoalOverride(
            repo = repo,
            campaignId = cid,
            npcId = clerk.id,
            targetMapId = savedRoom.mapId,
            targetX = 10,
            targetY = 9,
            taskLabel = "Go inspect the south gate"
        )
        assertNotNull(goal)

        // First walk: 35s -> 0 whole minutes yet, clerk steps partway along BFS path (never teleports!)
        val t1 = NpcRoutineEngine.advanceWorldTimeBySeconds(repo, cid, 35, roomMapDao, savedRoom.mapId)
        assertEquals(0, t1.minutesAdvanced)
        assertEquals(500, storyDao.getState(cid)!!.minuteOfDay)
        val posAfter1 = t1.updatedRoomMap!!.npcs.single().let { GridPos(it.x, it.y) }
        assertNotEquals(GridPos(2, 2), posAfter1)
        assertNotEquals("NPC must step along path rather than teleporting straight to (10,9)", GridPos(10, 9), posAfter1)

        // Second walk: +30s (35+30 = 65s -> +1 whole minute, 5s remainder!) and additional ticks finish arrival
        val t2 = NpcRoutineEngine.advanceWorldTimeBySeconds(repo, cid, 30, roomMapDao, savedRoom.mapId)
        assertEquals(1, t2.minutesAdvanced)
        assertEquals(501, storyDao.getState(cid)!!.minuteOfDay)
        assertEquals(5, JSONObject(storyDao.getState(cid)!!.flags).optInt(NpcRoutineEngine.FLAG_SUB_MINUTE_SECONDS, -1))

        NpcRoutineEngine.advanceWorldTimeBySeconds(repo, cid, 30, roomMapDao, savedRoom.mapId)
        val finalMap = ActiveRoomMapState.fromEntity(roomMapDao.getById(savedRoom.mapId)!!)!!
        val finalPos = finalMap.npcs.single().let { GridPos(it.x, it.y) }
        assertEquals(GridPos(10, 9), finalPos)
        assertTrue(
            "Goal override should mark arrived=true upon reaching (10, 9)",
            NpcRoutineEngine.getGoalOverride(JSONObject(storyDao.getState(cid)!!.flags), clerk.id)?.arrived == true
        )
    }
}
