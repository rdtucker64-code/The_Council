package com.dmgallery.campfire

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AcceptanceTestSuiteTest {

    // Acceptance Test 1: Generate 10 campaigns per archetype
    @Test
    fun acceptanceTest1_NameGenerationAndBlacklist() {
        val archetypes = listOf("mystery", "escape_siege", "dungeon", "open-world", "adventure")
        val skin = CampaignSkin.defaultFantasy()

        for (arch in archetypes) {
            val template = BackboneTemplates.getTemplate(arch)
            for (seed in 0..9) {
                val roster = NameGenerator.generateRoster("real-world", null, skin, template, seed.toLong())

                assertTrue("Tradition must not be blank", roster.tradition.isNotBlank())

                val firstNames = roster.allNpcFirstNames()
                for (bName in NameGenerator.BLACKLISTED_NAMES) {
                    assertFalse(
                        "Blacklisted name '$bName' found in archetype '$arch' seed $seed",
                        firstNames.any { it.equals(bName, ignoreCase = true) }
                    )
                }

                assertEquals(
                    "First names must be completely unique in $arch seed $seed",
                    firstNames.size,
                    firstNames.distinct().size
                )

                val surnames = roster.npcNamesBySlot.values.map { it.second }
                assertEquals(
                    "Surnames must be completely unique in $arch seed $seed",
                    surnames.size,
                    surnames.distinct().size
                )
            }
        }
    }

    // Acceptance Test 2: Information Hiding Audit
    @Test
    fun acceptanceTest2_InformationHidingAudit() {
        val beat = Beat(
            playerAction = "Examine the bookshelf",
            mechanicalOutcome = "Succeeded on Investigation check.",
            locationName = "Study",
            locationDescription = "A quiet room.",
            presentNpcs = listOf(BeatNpc("N1", "Lord Vance", VoiceArchetype.FORMAL, "Greetings.", "Neutral")),
            revealText = "A hidden compartment behind the portrait",
            worldClockEvent = null,
            exits = listOf("Hallway"),
            pointsOfInterest = listOf("Bookshelf"),
            sceneGoal = "Find the missing ledger"
        )

        val options = listOf(
            StructuredAppOption("Examine the bookshelf.", "Investigation", Difficulty.MEDIUM, AppOptionAction.Examine("Bookshelf")),
            StructuredAppOption("Talk to Lord Vance.", null, null, AppOptionAction.Talk("N1", "Lord Vance")),
            StructuredAppOption("Leave to Hallway.", null, null, AppOptionAction.Move("P2", "Hallway"))
        )

        val sysPrompt = PromptAssembler.buildNarratorSystemPrompt("serious", CampaignSkin.defaultFantasy())
        val turnPrompt = PromptAssembler.buildNarratorTurnPrompt(beat, options)

        val fullPrompt = "$sysPrompt\n$turnPrompt"

        assertFalse("Prompt must not contain '[DM ONLY SECRET]'", fullPrompt.contains("[DM ONLY SECRET]"))
        assertFalse("Prompt must not contain secret truth strings", fullPrompt.contains("killer_is_suspect_2"))
        assertFalse("Prompt must not contain 'Knows:' fields", fullPrompt.contains("Knows:"))
        assertFalse("Prompt must not contain story arc dumps", fullPrompt.contains("STORY ARC & WORLD BACKGROUND"))
    }

    // Acceptance Test 3: Clue Pacing, Prerequisite & Pity Rule
    @Test
    fun acceptanceTest3_CluePacingAndPityRule() {
        val clueDirector = ClueDirector(pityThreshold = 4)
        val clues = listOf(
            TrackedClue("C1", "Torn letter", "P1", "search", "SEC1", false),
            TrackedClue("C2", "Secret key", "P1", "search", "SEC2", false)
        )

        // Turn 1 (turnsSinceLastReveal = 0) -> Denied
        val eval1 = clueDirector.evaluateClueReveal(clues, "P1", "Hall", emptyList(), emptyList(), 1, 0, true)
        assertNull("Reveal denied in same scene turn", eval1.eligibleClue)

        // Turn 2 (turnsSinceLastReveal = 2) -> Allowed on success
        val eval2 = clueDirector.evaluateClueReveal(clues, "P1", "Hall", emptyList(), emptyList(), 2, 2, true)
        assertNotNull("Reveal granted on success after cooldown", eval2.eligibleClue)
        assertEquals("C1", eval2.eligibleClue?.title)

        // Turn 3: Pity rule after 4 turns without reveal
        val evalPity = clueDirector.evaluateClueReveal(clues, "P1", "Hall", emptyList(), emptyList(), 5, 3, false, turnsWithoutRevealInLocation = 4)
        assertNotNull("Pity rule must grant clue", evalPity.eligibleClue)
        assertTrue("isPityTriggered must be true", evalPity.isPityTriggered)
    }

    // Acceptance Test 4: Clue Truth Separation
    @Test
    fun acceptanceTest4_ClueTruthSeparation() {
        val rawBlocks = listOf(
            RawBlock("SECRET", "Motive of Greed", listOf("Truth: killer_is_suspect_2")),
            RawBlock("CLUE", "Letter Lead", listOf("Clue: A suspicious transaction receipt", "Found at: Library", "Route: search", "Points to: Motive of Greed"))
        )

        val repaired = CampaignBuilder.stripAndRepairStoryBlocks(rawBlocks, listOf("Library"), listOf("Butler Vance"))
        val clueBlock = repaired.first { it.kind == "CLUE" }

        val clueContent = clueBlock.body.joinToString(" ")
        assertFalse("Clue text must not contain secret's truth 'killer_is_suspect_2'", clueContent.contains("killer_is_suspect_2"))
    }

    // Acceptance Test 5: Campaign Solvability Guarantee
    @Test
    fun acceptanceTest5_CampaignSolvabilityGuarantee() {
        val archetypes = listOf("mystery", "escape_siege", "dungeon", "open-world", "adventure")

        for (arch in archetypes) {
            val template = BackboneTemplates.getTemplate(arch)
            for (sec in template.secrets) {
                val pointingClues = template.clues.filter { it.pointsToSecretId == sec.secretId }
                assertTrue("Secret '${sec.secretId}' in '$arch' must have at least 2 clues", pointingClues.size >= 2)
                assertTrue("Clues for '${sec.secretId}' must use distinct routes", pointingClues.map { it.route }.distinct().size >= 2)
            }
            for (step in template.questSteps) {
                assertTrue("Quest step ${step.stepIdx} in '$arch' must have 2 distinct routes", step.primaryRoute != step.secondaryRoute)
            }
        }
    }

    // Acceptance Test 6: Text Cleaner Formatting
    @Test
    fun acceptanceTest6_TextCleanerFormatting() {
        val dirty1 = "the....whispers....they're coming..for...us."
        val clean1 = BeatTextCleaner.clean(dirty1)
        assertEquals("the. whispers. they're coming. for. us.", clean1)

        val dirty2 = "w-we must t-talk immediately!!"
        val clean2 = BeatTextCleaner.clean(dirty2)
        assertEquals("we must talk immediately!", clean2)
    }

    // Acceptance Test 7: App-Generated Options & Action Classifier
    @Test
    fun acceptanceTest7_AppOptionsAndClassifier() = runBlocking {
        val exits = listOf("P2" to "Library")
        val npcs = listOf("N1" to "Lord Vance")

        // No search option when no POI/eligible clue
        val options1 = AppOptionGenerator.generateOptions(exits, emptyList(), npcs, "Explore", false)
        assertEquals(3, options1.size)
        assertFalse("No search roll option when no POI or eligible clue exists", options1.any { it.action is AppOptionAction.Examine })

        // Classifier test
        val classifier = ActionClassifier()
        val classified = classifier.classify("Lockpick the desk drawer carefully", exits, npcs, emptyList())
        assertTrue("Custom lockpick action requires roll", classified.requiresRoll)
        assertEquals("Sleight of Hand", classified.skill)
    }

    // Acceptance Test 8: Legacy Backward Compatibility (Normal Non-Legacy v1 Campaign with no template)
    @Test
    fun acceptanceTest8_LegacyBackwardCompatibility() = runBlocking {
        val storyDao = FakeStoryDao2()
        val kbDao = FakeKbDao2()
        val campaignDao = FakeCampaignDao2()
        val repo = StoryRepository(storyDao, kbDao, campaignDao)

        val campaignId = "camp_v1_legacy_test"
        campaignDao.save(CampaignEntity(id = campaignId, name = "Legacy Campaign", premise = "Legacy Premise", createdAt = System.currentTimeMillis(), updatedAt = System.currentTimeMillis(), buildState = "{\"engine\": \"v1\"}"))

        val isLegacy = repo.isLegacyEngine(campaignId)
        assertTrue("Campaign with buildState {\"engine\": \"v1\"} and no template must be detected as legacy engine", isLegacy)
    }
}

private class FakeCampaignDao2 : CampaignDao {
    val campaigns = mutableMapOf<String, CampaignEntity>()
    override fun observeAll(): Flow<List<CampaignEntity>> = TODO()
    override suspend fun getById(id: String): CampaignEntity? = campaigns[id]
    override suspend fun save(campaign: CampaignEntity) { campaigns[campaign.id] = campaign }
    override suspend fun delete(id: String) { campaigns.remove(id) }
}

private class FakeStoryDao2 : StoryDao {
    val states = mutableMapOf<String, StoryStateEntity>()
    override suspend fun getState(campaignId: String): StoryStateEntity? = states[campaignId]
    override fun observeState(campaignId: String) = TODO()
    override suspend fun saveState(state: StoryStateEntity) { states[state.campaignId] = state }
    override suspend fun getLocations(campaignId: String) = emptyList<LocationEntity>()
    override fun observeLocations(campaignId: String) = TODO()
    override suspend fun saveLocation(location: LocationEntity) {}
    override suspend fun saveLocations(locations: List<LocationEntity>) {}
    override suspend fun getEdges(campaignId: String) = emptyList<LocationEdgeEntity>()
    override fun observeEdges(campaignId: String) = TODO()
    override suspend fun saveEdge(edge: LocationEdgeEntity) {}
    override suspend fun saveEdges(edges: List<LocationEdgeEntity>) {}
    override suspend fun getNpcs(campaignId: String) = emptyList<NpcEntity>()
    override fun observeNpcs(campaignId: String) = TODO()
    override suspend fun saveNpc(npc: NpcEntity) {}
    override suspend fun saveNpcs(npcs: List<NpcEntity>) {}
    override suspend fun getFactions(campaignId: String) = emptyList<FactionEntity>()
    override suspend fun saveFaction(faction: FactionEntity) {}
    override suspend fun saveFactions(factions: List<FactionEntity>) {}
    override suspend fun getQuests(campaignId: String) = emptyList<QuestEntity>()
    override fun observeQuests(campaignId: String) = TODO()
    override suspend fun saveQuest(quest: QuestEntity) {}
    override suspend fun saveQuests(quests: List<QuestEntity>) {}
    override suspend fun getQuestSteps(campaignId: String) = emptyList<QuestStepEntity>()
    override suspend fun getStepsForQuest(questId: String) = emptyList<QuestStepEntity>()
    override fun observeQuestSteps(campaignId: String) = TODO()
    override suspend fun saveQuestStep(step: QuestStepEntity) {}
    override suspend fun saveQuestSteps(steps: List<QuestStepEntity>) {}
    override suspend fun getClues(campaignId: String) = emptyList<ClueEntity>()
    override fun observeClues(campaignId: String) = TODO()
    override suspend fun saveClue(clue: ClueEntity) {}
    override suspend fun saveClues(clues: List<ClueEntity>) {}
    override suspend fun getEvents(campaignId: String) = emptyList<StoryEventEntity>()
    override suspend fun saveEvent(event: StoryEventEntity) {}
    override suspend fun getProposals(campaignId: String) = emptyList<ProposalEntity>()
    override fun observePendingProposals(campaignId: String) = TODO()
    override suspend fun saveProposal(proposal: ProposalEntity) {}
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

private class FakeKbDao2 : KbEntryDao {
    override fun observeForKb(kbId: String) = TODO()
    override suspend fun getAllForKb(kbId: String) = emptyList<KbEntryEntity>()
    override suspend fun getById(id: String, kbId: String) = null
    override suspend fun getPinned(kbId: String) = emptyList<KbEntryEntity>()
    override suspend fun search(kbId: String, pattern: String, limit: Int) = emptyList<KbEntryEntity>()
    override suspend fun save(entry: KbEntryEntity) {}
    override suspend fun delete(id: String, kbId: String) {}
    override suspend fun deleteAllForKb(kbId: String) {}
}
