package com.dmgallery.campfire

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for phone playtest issues:
 * - Episode cast gets distinct NPC profiles (voice/role) at episode start.
 * - Keyword rules fire inside the direct NPC conversation path and unlock/give items.
 * - Request-style questions (\"Can you give me the office key?\") match keyword rules.
 * - Episode location neighbors (including locked rooms) appear as room-map doors and expose lock checks.
 */
class PlaytestBugfixTest {

    private fun newRepo(): Triple<StoryRepository, InMemoryStoryDao, InMemoryCharacterDao> {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val charDao = InMemoryCharacterDao()
        return Triple(StoryRepository(storyDao = storyDao, kbDao = kbDao, characterDao = charDao), storyDao, charDao)
    }

    private val distinctCast = mapOf(
        "npc_name_host_official" to "Tomas Reed",
        "npc_name_insider" to "Maren Vance",
        "npc_name_sharp_guest" to "Clara Pike",
        "npc_name_staff_member" to "Bram Cole"
    )

    @Test
    fun episodeCastProfilesHaveRoleAndVoice() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "bf_profiles"
        EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON, filledTexts = distinctCast)
        val flags = JSONObject(storyDao.getState(cid)!!.flags)
        val profiles = storyDao.getNpcs(cid).mapNotNull { NestedFlagsCodec.getNpcProfile(flags, it.id) }
        assertEquals(4, profiles.size)
        assertTrue(profiles.all { it.voice.isNotBlank() && it.publicRole.isNotBlank() })
        assertTrue("Voices should not all be identical", profiles.map { it.voice.substringBefore(';') }.distinct().size >= 2)
    }

    @Test
    fun conversationKeywordRuleFiresAndUnlocksOfficeWithItem() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "bf_keyword_conv"
        val sheet = CharacterSheet(name = "Sleuth")
        repo.saveCharacterSheet(cid, sheet)
        val rt = EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON, filledTexts = distinctCast)
        val officeId = rt.locationBindings.getValue("locked_office")
        assertTrue(
            "Both directions touching a locked room should start locked",
            storyDao.getEdges(cid).filter { it.fromId == officeId || it.toId == officeId }.all { it.locked }
        )

        val host = storyDao.getNpcs(cid).first { it.rosterId == "host_official" }
        NpcConversationEngine.enterConversation(repo, cid, host.id)
        val res = NpcConversationEngine.handleConversationTurn(
            repo = repo,
            campaignId = cid,
            playerInput = "the office key, i need it",
            sheet = sheet,
            llmGenerate = { _, _ -> error("LLM must not be called for a matched keyword rule") }
        )
        assertTrue(res.endedConversation)
        assertTrue("Reply should name the key: ${res.replyText}", res.replyText.contains("Office Key", ignoreCase = true))
        assertTrue(repo.getCharacterSheet(cid)!!.inventory.any { it.name.equals("Office Key", ignoreCase = true) })
        assertTrue(
            "Office edges should be unlocked",
            storyDao.getEdges(cid).filter { it.toId == officeId }.all { !it.locked }
        )
    }

    @Test
    fun requestQuestionsMatchButNonRequestQuestionsDoNot() {
        assertTrue(EpisodeRunner.matchesActionKeywords(listOf("office key"), "Can you give me the office key?"))
        assertTrue(EpisodeRunner.matchesActionKeywords(listOf("office key"), "Please, the office key?"))
        assertFalse(EpisodeRunner.matchesActionKeywords(listOf("unlock the office"), "Should I unlock the office?"))
        assertFalse(EpisodeRunner.matchesActionKeywords(listOf("office key"), "Where is the office key?"))
    }

    @Test
    fun lockedRoomDoorExistsOnRoomMapAndLockCheckUnlocksIt() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "bf_map_lock"
        val sheet = CharacterSheet(name = "Sleuth")
        repo.saveCharacterSheet(cid, sheet)
        val rt = EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON, filledTexts = distinctCast)
        val hubId = rt.locationBindings.getValue("hub_lounge")
        val officeId = rt.locationBindings.getValue("locked_office")
        val townLoc = storyDao.getLocations(cid).first { EpisodeTownMap.isExteriorLocation(it) }

        val rows = buildList {
            add("#########")
            repeat(5) { add("#.......#") }
            add("#########")
        }
        val grid = BattleGrid(width = 9, height = 7, locationName = "Hub Lounge", rows = rows)
        val map = ActiveRoomMapState(
            mapId = "rm_test",
            campaignId = cid,
            locationId = hubId,
            locationName = "Hub Lounge",
            grid = grid,
            playerX = 4,
            playerY = 3
        )
        val synced = attachLocationNeighborExits(map, hubId, storyDao.getLocations(cid), storyDao.getEdges(cid))
        val locExits = synced.exits.filter { it.destLocationId.isNotBlank() && it.destMapId.isBlank() }
        assertEquals(3, locExits.count { it.destLocationId != townLoc.id })
        assertTrue("Hub map should have a street door to the town", locExits.any { it.destLocationId == townLoc.id })
        val officeExit = locExits.first { it.destLocationId == officeId }
        assertTrue("Locked exit label should show Locked: ${officeExit.label}", officeExit.label.contains("Locked", ignoreCase = true))
        assertTrue("Exit tile should be passable", synced.grid.isPassable(officeExit.x, officeExit.y))

        val check = EpisodeRunner.findLocationUnlockCheck(repo, cid, officeId)
        assertNotNull(check)
        assertEquals("pick_office_lock", check!!.rollKey)
        assertEquals("Sleight of Hand", check.skill)
        assertEquals(12, check.dc)

        val typedAction = EpisodeRunner.findMatchingLocationLockAction(repo, cid, "I pick the lock on the door", hubId, sheet)
        assertNotNull(typedAction)
        assertEquals("pick_office_lock", typedAction!!.rollKey)

        val res = EpisodeRunner.dispatch(
            repo,
            cid,
            EpisodeEvent.RollResolved(rollKey = "pick_office_lock", skill = "Sleight of Hand", dc = 12, passed = true),
            sheet
        )
        assertTrue("unlock_office_via_lockpick" in res.firedRuleIds)
        assertTrue(storyDao.getEdges(cid).filter { it.toId == officeId || it.fromId == officeId }.all { !it.locked })
    }

    @Test
    fun hubRoomMapIsOneRoomWithSeparatedInsideAndStreetDoors() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "bf_hub_site"
        val rt = EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON, filledTexts = distinctCast)
        val hubId = rt.locationBindings.getValue("hub_lounge")
        val hubLoc = storyDao.getLocations(cid).first { it.id == hubId }
        val townLoc = storyDao.getLocations(cid).first { EpisodeTownMap.isExteriorLocation(it) }
        val roomMapDao = InMemoryEpisodeRoomMapDao()
        val mapRepo = StoryRepository(storyDao = storyDao, kbDao = InMemoryKbEntryDao(), roomMapDao = roomMapDao)
        val map = com.dmgallery.campfire.dnd.DndRoomService.resolveOrCreateSiteSpace(
            campaignId = cid,
            location = hubLoc,
            storyRepository = mapRepo,
            skin = CampaignSkin.defaultFantasy()
        )
        assertNotNull(map)
        assertEquals("Hub Lounge", map!!.locationName)
        assertEquals("TAVERN_COMMON", map.roomType)
        assertEquals(1, roomMapDao.getAllForCampaign(cid).count { it.locationId == hubId })
        val destIds = map.exits
            .filter { it.destLocationId.isNotBlank() && it.destMapId.isBlank() }
            .map { it.destLocationId }
            .toSet()
        val expected = setOf(
            rt.locationBindings.getValue("victim_room"),
            rt.locationBindings.getValue("service_area"),
            rt.locationBindings.getValue("locked_office"),
            townLoc.id
        )
        assertEquals("Hub map exits should be the inside doors plus the town door", expected, destIds)
        val townExit = map.exits.first { it.destLocationId == townLoc.id }
        assertEquals("Street door should sit on the south wall", map.grid.height - 1, townExit.y)
        val internalExits = map.exits.filter { it.destLocationId in expected && it.destLocationId != townLoc.id }
        assertTrue("Inside doors must stay away from the street door", internalExits.none {
            kotlin.math.abs(it.x - townExit.x) + kotlin.math.abs(it.y - townExit.y) <= 2
        })
    }

    @Test
    fun episodeRoomsAreSingleRoomsWithoutExtraSiteSpaces() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "bf_single_rooms"
        val rt = EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON, filledTexts = distinctCast)
        val roomMapDao = InMemoryEpisodeRoomMapDao()
        val mapRepo = StoryRepository(storyDao = storyDao, kbDao = InMemoryKbEntryDao(), roomMapDao = roomMapDao)
        val expectedTypes = mapOf(
            "hub_lounge" to "TAVERN_COMMON",
            "victim_room" to "BEDROOM",
            "service_area" to "WAREHOUSE",
            "locked_office" to "OFFICE"
        )
        for ((slot, expectedType) in expectedTypes) {
            val locId = rt.locationBindings.getValue(slot)
            val loc = storyDao.getLocations(cid).first { it.id == locId }
            val map = com.dmgallery.campfire.dnd.DndRoomService.resolveOrCreateSiteSpace(
                campaignId = cid,
                location = loc,
                storyRepository = mapRepo,
                skin = CampaignSkin.defaultFantasy()
            )
            assertNotNull(map)
            assertEquals(expectedType, map!!.roomType)
            assertEquals(loc.name, map.locationName)
            assertEquals("Each episode room must have one map", 1, roomMapDao.getAllForCampaign(cid).count { it.locationId == locId })
            assertTrue(map.exits.isNotEmpty())
        }
    }

    @Test
    fun closedCircleEpisodeGetsOneExteriorTownWithDoorBackToBuilding() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "bf_town"
        EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON, filledTexts = distinctCast)
        val state = storyDao.getState(cid)!!
        val flags = JSONObject(state.flags)
        assertTrue(EpisodeRunner.isClosedCircleCampaign(flags))

        val townLoc = storyDao.getLocations(cid).first { EpisodeTownMap.isExteriorLocation(it) }
        assertEquals(1, storyDao.getLocations(cid).count { EpisodeTownMap.isExteriorLocation(it) })
        val hubId = NestedFlagsCodec.getActiveEpisode(flags)!!.locationBindings.getValue("hub_lounge")
        assertTrue(storyDao.getEdges(cid).any { it.fromId == hubId && it.toId == townLoc.id && !it.locked })

        val roomMapDao = InMemoryEpisodeRoomMapDao()
        val mapRepo = StoryRepository(storyDao = storyDao, kbDao = InMemoryKbEntryDao(), roomMapDao = roomMapDao)
        val map = EpisodeTownMap.resolveOrCreateExteriorTownMap(
            campaignId = cid,
            location = townLoc,
            storyRepository = mapRepo,
            skin = CampaignSkin.defaultFantasy()
        )
        assertNotNull(map)
        assertTrue(map!!.roomType.startsWith("TOWN_"))
        assertTrue("Town spawn must be passable", map.grid.isPassable(map.playerX, map.playerY))
        val backDoor = map.exits.firstOrNull { it.destLocationId == hubId && it.destMapId.isBlank() }
        assertNotNull("Town map needs a door back into the building", backDoor)
        assertTrue("Building door tile must be passable", map.grid.isPassable(backDoor!!.x, backDoor.y))
        assertEquals(1, map.exits.size)
    }
}

private class InMemoryEpisodeRoomMapDao : RoomMapDao {
    private val rows = LinkedHashMap<String, RoomMapEntity>()
    override suspend fun getById(id: String): RoomMapEntity? = rows[id]
    override suspend fun getForLocationFloor(campaignId: String, locationId: String, floorIndex: Int): RoomMapEntity? =
        rows.values.firstOrNull { it.campaignId == campaignId && it.locationId == locationId && it.floorIndex == floorIndex }
    override suspend fun getAllForCampaign(campaignId: String): List<RoomMapEntity> =
        rows.values.filter { it.campaignId == campaignId }
    override suspend fun save(roomMap: RoomMapEntity) { rows[roomMap.id] = roomMap }
    override suspend fun deleteForCampaign(campaignId: String) {
        rows.values.filter { it.campaignId == campaignId }.map { it.id }.forEach { rows.remove(it) }
    }
}
