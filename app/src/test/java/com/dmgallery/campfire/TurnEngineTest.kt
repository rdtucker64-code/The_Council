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
            storyDao.saveClue(ClueEntity("C1", campaignId, "RC1", title = "Poison Vial", text = "Vial found near garden door", locationId = "P1", route = "search", pointsTo = "SEC1", found = false))

            val roster = NameGenerator.generateRoster("Welsh", "HeroBryn", CampaignSkin.defaultFantasy(), BackboneTemplates.getTemplate("mystery"), 123L)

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
            assertEquals("Should produce 3 options", 3, result.options.size)
            assertFalse("Narration should not contain blacklisted names", result.narrationText.contains("Elara"))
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
    override suspend fun saveLocation(location: LocationEntity) { locations.add(location) }
    override suspend fun saveLocations(locations: List<LocationEntity>) { this.locations.addAll(locations) }

    override suspend fun getEdges(campaignId: String): List<LocationEdgeEntity> = edges.filter { it.campaignId == campaignId }
    override fun observeEdges(campaignId: String): Flow<List<LocationEdgeEntity>> = TODO()
    override suspend fun saveEdge(edge: LocationEdgeEntity) { edges.add(edge) }
    override suspend fun saveEdges(edges: List<LocationEdgeEntity>) { this.edges.addAll(edges) }

    override suspend fun getNpcs(campaignId: String): List<NpcEntity> = npcs.filter { it.campaignId == campaignId }
    override fun observeNpcs(campaignId: String): Flow<List<NpcEntity>> = TODO()
    override suspend fun saveNpc(npc: NpcEntity) { npcs.add(npc) }
    override suspend fun saveNpcs(npcs: List<NpcEntity>) { this.npcs.addAll(npcs) }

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
