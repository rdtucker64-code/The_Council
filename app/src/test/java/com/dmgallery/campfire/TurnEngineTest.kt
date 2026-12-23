package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnEngineTest {

    @Test
    fun testTurnEngineMysteryVerticalSlice() {
        runBlocking {
            val storyDao = FakeStoryDao()
            val kbDao = FakeKbDao()
            val repo = StoryRepository(storyDao, kbDao)

            val campaignId = "camp_mystery_test_1"
            storyDao.saveState(StoryStateEntity(campaignId = campaignId, currentLocationId = "P1"))
            storyDao.saveLocation(LocationEntity("P1", campaignId, "R1", "Great Hall", visited = true))
            storyDao.saveLocation(LocationEntity("P2", campaignId, "R2", "Library"))
            storyDao.saveEdge(LocationEdgeEntity("E1", campaignId, "P1", "P2"))
            storyDao.saveNpc(NpcEntity("N1", campaignId, "RN1", "Lord Vance", metState = "MET", homeLocationId = "P1", lastSeenLocationId = "P1"))
            storyDao.saveClue(ClueEntity("C1", campaignId, "RC1", title = "Poison Vial", text = "Vial found near garden door", locationId = "P1", route = "search", pointsTo = "SEC1", status = "HIDDEN"))

            val roster = CampaignRoster(
                tradition = "Welsh",
                heroName = "HeroBryn",
                npcNamesBySlot = mapOf("N1" to ("Lord" to "Vance")),
                placeNamesBySlot = mapOf("P1" to "Great Hall", "P2" to "Library")
            )

            val turnEngine = TurnEngine(repo)

            val result = turnEngine.executeTurn(
                campaignId = campaignId,
                playerInput = "Examine the dark corner of the room",
                roster = roster
            ) { _, _ ->
                "The moonlight cast long shadows across the Great Hall as Lord Vance gestured toward the locked door."
            }

            assertNotNull("Result narration should not be null", result.narrationText)
            assertTrue("Result narration should not be empty", result.narrationText.isNotBlank())
            assertFalse("Narration should not contain blacklisted names", result.narrationText.contains("Elara"))
        }
    }

    private suspend fun seedPilotHouseFixture(
        storyDao: FakeStoryDao,
        campaignId: String,
        lockAllExits: Boolean = false
    ) {
        val pilotId = "${campaignId}_L1"
        val promenadeId = "${campaignId}_L2"
        val purserId = "${campaignId}_L6"
        storyDao.saveState(StoryStateEntity(campaignId = campaignId, currentLocationId = pilotId))
        storyDao.saveLocation(LocationEntity(pilotId, campaignId, "L1", "Pilot House", visited = true))
        storyDao.saveLocation(LocationEntity(promenadeId, campaignId, "L2", "Promenade", visited = true))
        storyDao.saveLocation(LocationEntity(purserId, campaignId, "L6", "Purser's Office", visited = true))
        storyDao.saveEdge(LocationEdgeEntity("E1", campaignId, pilotId, promenadeId, travelMinutes = 4, locked = lockAllExits))
        storyDao.saveEdge(LocationEdgeEntity("E2", campaignId, pilotId, purserId, travelMinutes = 4, locked = lockAllExits))
        storyDao.saveNpc(
            NpcEntity(
                id = "${campaignId}_N1",
                campaignId = campaignId,
                rosterId = "N1",
                name = "Captain Josiah Odell",
                role = "Riverboat Captain",
                metState = "MET",
                homeLocationId = pilotId,
                lastSeenLocationId = pilotId
            )
        )
        storyDao.saveNpc(
            NpcEntity(
                id = "${campaignId}_N6",
                campaignId = campaignId,
                rosterId = "N6",
                name = "Alistair Ames",
                role = "Ship's Purser",
                metState = "MET",
                homeLocationId = purserId,
                lastSeenLocationId = purserId
            )
        )
    }

    @Test
    fun testMovementIntentPrioritizedOverConversationInPilotHouse() = runBlocking {
        // 1. "i leave to go to find ames" -> moves to Purser's Office
        run {
            val storyDao = FakeStoryDao()
            val repo = StoryRepository(storyDao, FakeKbDao())
            val cid = "camp_move_ames_1"
            seedPilotHouseFixture(storyDao, cid)
            val engine = TurnEngine(repo)

            val res = engine.executeTurn(
                campaignId = cid,
                playerInput = "i leave to go to find ames",
                recentExchangeSummary = "\"Find who did this before Natchez.\""
            ) { _, _ -> "You step into the Purser's Office." }

            assertEquals("Should move to Purser's Office", "${cid}_L6", storyDao.getState(cid)?.currentLocationId)
            assertEquals("Should be in NARRATION mode, not conversation with Odell", ChatInteractionMode.NARRATION, res.interactionMode)
            assertEquals("Should not be talking to Captain Odell", null, res.activeConversationNpcName)
        }

        // 2. "go find purser ames" -> moves to Purser's Office even when Odell spoke last turn
        run {
            val storyDao = FakeStoryDao()
            val repo = StoryRepository(storyDao, FakeKbDao())
            val cid = "camp_move_ames_2"
            seedPilotHouseFixture(storyDao, cid)
            val engine = TurnEngine(repo)

            val res = engine.executeTurn(
                campaignId = cid,
                playerInput = "go find purser ames",
                recentExchangeSummary = "\"Purser Ames has the office keys.\""
            ) { _, _ -> "You head down to the Purser's Office." }

            assertEquals("Should move to Purser's Office", "${cid}_L6", storyDao.getState(cid)?.currentLocationId)
            assertEquals("Should be in NARRATION mode", ChatInteractionMode.NARRATION, res.interactionMode)
        }

        // 3. "i ask the captain about ames" -> stays in Pilot House as conversation
        run {
            val storyDao = FakeStoryDao()
            val repo = StoryRepository(storyDao, FakeKbDao())
            val cid = "camp_social_ames_3"
            seedPilotHouseFixture(storyDao, cid)
            val engine = TurnEngine(repo)

            val res = engine.executeTurn(
                campaignId = cid,
                playerInput = "i ask the captain about ames"
            ) { _, _ -> "Purser Ames keeps the spare keys in his booth." }

            assertEquals("Should remain in Pilot House", "${cid}_L1", storyDao.getState(cid)?.currentLocationId)
            assertEquals("Should enter conversation with Captain Odell", "Captain Josiah Odell", res.activeConversationNpcName)
            assertEquals(ChatInteractionMode.CONVERSATION, res.interactionMode)
        }

        // 4. "i ask the captain to leave" -> false positive guard, stays as conversation
        run {
            val storyDao = FakeStoryDao()
            val repo = StoryRepository(storyDao, FakeKbDao())
            val cid = "camp_social_guard_4"
            seedPilotHouseFixture(storyDao, cid)
            val engine = TurnEngine(repo)

            val res = engine.executeTurn(
                campaignId = cid,
                playerInput = "i ask the captain to leave"
            ) { _, _ -> "I cannot abandon the helm, inspector." }

            assertEquals("Should remain in Pilot House", "${cid}_L1", storyDao.getState(cid)?.currentLocationId)
            assertEquals("Should stay as conversation with Captain Odell", "Captain Josiah Odell", res.activeConversationNpcName)
            assertEquals(ChatInteractionMode.CONVERSATION, res.interactionMode)
        }

        // 5. "i leave the room" -> exits to adjacent area (Promenade)
        run {
            val storyDao = FakeStoryDao()
            val repo = StoryRepository(storyDao, FakeKbDao())
            val cid = "camp_leave_room_5"
            seedPilotHouseFixture(storyDao, cid)
            val engine = TurnEngine(repo)

            val res = engine.executeTurn(
                campaignId = cid,
                playerInput = "i leave the room"
            ) { _, _ -> "You step out onto the Promenade." }

            assertEquals("Should exit to adjacent Promenade", "${cid}_L2", storyDao.getState(cid)?.currentLocationId)
            assertEquals(ChatInteractionMode.NARRATION, res.interactionMode)
        }

        // 6. "go find captain flint" (unknown NPC) -> clear fallback, no conversation hijack
        run {
            val storyDao = FakeStoryDao()
            val repo = StoryRepository(storyDao, FakeKbDao())
            val cid = "camp_unknown_npc_6"
            seedPilotHouseFixture(storyDao, cid)
            val engine = TurnEngine(repo)

            val res = engine.executeTurn(
                campaignId = cid,
                playerInput = "go find captain flint",
                recentExchangeSummary = "\"Find who did this.\""
            ) { _, _ -> "Should not be called" }

            assertEquals("Should remain in Pilot House", "${cid}_L1", storyDao.getState(cid)?.currentLocationId)
            assertTrue("Should explain unknown NPC location, got: ${res.narrationText}", res.narrationText.contains("don't know where", ignoreCase = true))
            assertEquals(ChatInteractionMode.NARRATION, res.interactionMode)
        }

        // 7. "i leave the room" when all exits are locked -> clear blocked fallback
        run {
            val storyDao = FakeStoryDao()
            val repo = StoryRepository(storyDao, FakeKbDao())
            val cid = "camp_locked_exit_7"
            seedPilotHouseFixture(storyDao, cid, lockAllExits = true)
            val engine = TurnEngine(repo)

            val res = engine.executeTurn(
                campaignId = cid,
                playerInput = "i leave the room"
            ) { _, _ -> "Should not be called" }

            assertEquals("Should remain in Pilot House when exits are locked", "${cid}_L1", storyDao.getState(cid)?.currentLocationId)
            assertTrue("Should explain way out is blocked, got: ${res.narrationText}", res.narrationText.contains("blocked", ignoreCase = true))
            assertEquals(ChatInteractionMode.NARRATION, res.interactionMode)
        }
    }
}

private class FakeStoryDao : StoryDao {
    val states = mutableMapOf<String, StoryStateEntity>()
    val locations = mutableListOf<LocationEntity>()
    val edges = mutableListOf<LocationEdgeEntity>()
    val npcs = mutableListOf<NpcEntity>()
    val factions = mutableListOf<FactionEntity>()
    val quests = mutableListOf<QuestEntity>()
    val questSteps = mutableListOf<QuestStepEntity>()
    val clues = mutableListOf<ClueEntity>()
    val events = mutableListOf<StoryEventEntity>()
    val proposals = mutableListOf<ProposalEntity>()

    override suspend fun getState(campaignId: String): StoryStateEntity? = states[campaignId]
    override fun observeState(campaignId: String): Flow<StoryStateEntity?> = TODO()
    override suspend fun saveState(state: StoryStateEntity) { states[state.campaignId] = state }

    override suspend fun getLocations(campaignId: String): List<LocationEntity> = locations.filter { it.campaignId == campaignId }
    override fun observeLocations(campaignId: String): Flow<List<LocationEntity>> = TODO()
    override suspend fun saveLocation(location: LocationEntity) { locations.removeAll { it.id == location.id }; locations.add(location) }
    override suspend fun saveLocations(locations: List<LocationEntity>) { locations.forEach { saveLocation(it) } }

    override suspend fun getEdges(campaignId: String): List<LocationEdgeEntity> = edges.filter { it.campaignId == campaignId }
    override fun observeEdges(campaignId: String): Flow<List<LocationEdgeEntity>> = TODO()
    override suspend fun saveEdge(edge: LocationEdgeEntity) { edges.removeAll { it.id == edge.id }; edges.add(edge) }
    override suspend fun saveEdges(edges: List<LocationEdgeEntity>) { edges.forEach { saveEdge(it) } }

    override suspend fun getNpcs(campaignId: String): List<NpcEntity> = npcs.filter { it.campaignId == campaignId }
    override fun observeNpcs(campaignId: String): Flow<List<NpcEntity>> = TODO()
    override suspend fun saveNpc(npc: NpcEntity) { npcs.removeAll { it.id == npc.id }; npcs.add(npc) }
    override suspend fun saveNpcs(npcs: List<NpcEntity>) { npcs.forEach { saveNpc(it) } }

    override suspend fun getFactions(campaignId: String): List<FactionEntity> = factions.filter { it.campaignId == campaignId }
    override suspend fun saveFaction(faction: FactionEntity) { factions.add(faction) }
    override suspend fun saveFactions(factions: List<FactionEntity>) { this.factions.addAll(factions) }

    override suspend fun getQuests(campaignId: String): List<QuestEntity> = quests.filter { it.campaignId == campaignId }
    override fun observeQuests(campaignId: String): Flow<List<QuestEntity>> = TODO()
    override suspend fun saveQuest(quest: QuestEntity) { quests.add(quest) }
    override suspend fun saveQuests(quests: List<QuestEntity>) { this.quests.addAll(quests) }

    override suspend fun getQuestSteps(campaignId: String): List<QuestStepEntity> = questSteps.filter { it.campaignId == campaignId }
    override suspend fun getStepsForQuest(questId: String): List<QuestStepEntity> = questSteps.filter { it.questId == questId }
    override fun observeQuestSteps(campaignId: String): Flow<List<QuestStepEntity>> = TODO()
    override suspend fun saveQuestStep(step: QuestStepEntity) { questSteps.add(step) }
    override suspend fun saveQuestSteps(steps: List<QuestStepEntity>) { this.questSteps.addAll(steps) }

    override suspend fun getClues(campaignId: String): List<ClueEntity> = clues.filter { it.campaignId == campaignId }
    override fun observeClues(campaignId: String): Flow<List<ClueEntity>> = TODO()
    override suspend fun saveClue(clue: ClueEntity) { clues.removeAll { it.id == clue.id }; clues.add(clue) }
    override suspend fun saveClues(clues: List<ClueEntity>) { this.clues.addAll(clues) }

    override suspend fun getEvents(campaignId: String): List<StoryEventEntity> = events.filter { it.campaignId == campaignId }
    override suspend fun saveEvent(event: StoryEventEntity) { events.add(event) }
    override suspend fun getLocationEvents(campaignId: String, locationId: String): List<LocationEventEntity> = emptyList()
    override suspend fun getAllLocationEvents(campaignId: String): List<LocationEventEntity> = emptyList()
    override suspend fun saveLocationEvent(event: LocationEventEntity) {}
    override suspend fun saveLocationEvents(events: List<LocationEventEntity>) {}

    override suspend fun getProposals(campaignId: String): List<ProposalEntity> = proposals.filter { it.campaignId == campaignId }
    override fun observePendingProposals(campaignId: String): Flow<List<ProposalEntity>> = TODO()
    override suspend fun saveProposal(proposal: ProposalEntity) { proposals.add(proposal) }

    override suspend fun deleteStateForCampaign(campaignId: String) {}
    override suspend fun deleteLocationsForCampaign(campaignId: String) {}
    override suspend fun deleteEdgesForCampaign(campaignId: String) {}
    override suspend fun deleteNpcsForCampaign(campaignId: String) {}
    override suspend fun deleteFactionsForCampaign(campaignId: String) {}
    override suspend fun deleteQuestsForCampaign(campaignId: String) {}
    override suspend fun deleteQuestStepsForCampaign(campaignId: String) {}
    override suspend fun deleteCluesForCampaign(campaignId: String) {}
    override suspend fun deleteEventsForCampaign(campaignId: String) {}
    override suspend fun deleteLocationEventsForCampaign(campaignId: String) {}
    override suspend fun deleteProposalsForCampaign(campaignId: String) {}
}

private class FakeKbDao : KbEntryDao {
    override fun observeForKb(kbId: String): Flow<List<KbEntryEntity>> = TODO()
    override suspend fun getAllForKb(kbId: String): List<KbEntryEntity> = emptyList()
    override suspend fun getById(id: String, kbId: String): KbEntryEntity? = null
    override suspend fun getPinned(kbId: String): List<KbEntryEntity> = emptyList()
    override suspend fun search(kbId: String, pattern: String, limit: Int): List<KbEntryEntity> = emptyList()
    override suspend fun save(entry: KbEntryEntity) {}
    override suspend fun delete(id: String, kbId: String) {}
    override suspend fun deleteAllForKb(kbId: String) {}
}
