package com.dmgallery.campfire

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NestedArcGenerationTest {

    private fun setupRepo(): Triple<StoryRepository, InMemoryKbEntryDao, InMemoryCharacterDao> {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val charDao = InMemoryCharacterDao()
        val relDao = InMemoryRelationDao()
        return Triple(StoryRepository(storyDao, kbDao, campDao, charDao, relDao), kbDao, charDao)
    }

    @Test
    fun testValidatorRepairsSkeletonItemFlowDagAndBreaksCycles() {
        val malformed = ShortArcSpec(
            title = "Broken Cult Arc",
            hookSummary = "Stop the hidden cult",
            factionOrFaithName = "Ash Covenant",
            beats = listOf(
                ArcBeatDraft(
                    idx = 0,
                    beatType = ArcBeatType.DUNGEON_CRAWL,
                    text = "Storm the Ash Covenant Hideout",
                    targetLocationName = "Ash Hideout",
                    requiredEntryItem = "Cultist Seal",
                    rewardItem = "Secret Ledger"
                )
            ),
            clues = listOf(
                ArcClueDraft("Clue A", "Cyclic clue", "Town Square", beatIdx = 0, prerequisiteClueTitle = "Clue A"),
                ArcClueDraft("Clue B", "Forward-prereq clue", "Town Square", beatIdx = 0, prerequisiteClueTitle = "Clue C"),
                ArcClueDraft("Clue C", "Later clue", "Ash Hideout", beatIdx = 2, prerequisiteClueTitle = "Clue A")
            )
        )

        val repaired = NestedArcValidator.validateAndRepairArc(
            raw = malformed,
            existingLocationNames = listOf("Town Square", "Ash Hideout"),
            existingNpcNames = listOf("Mayor Vance", "Brother Malakor")
        )

        assertTrue(repaired.beats.size in 4..6)
        assertEquals(ArcBeatType.INVESTIGATE, repaired.beats.first().beatType)
        assertEquals(ArcBeatType.TURN_IN, repaired.beats.last().beatType)

        // Producer-Before-Consumer DAG check: Cultist Seal must be produced before DUNGEON_CRAWL consumes it
        val crawlIdx = repaired.beats.indexOfFirst { it.beatType == ArcBeatType.DUNGEON_CRAWL }
        val producerIdx = repaired.beats.indexOfFirst { it.rewardItem.equals("Cultist Seal", ignoreCase = true) }
        assertTrue("Producer beat ($producerIdx) must precede crawl ($crawlIdx)", producerIdx in 0 until crawlIdx)

        // Cycle check: Clue A self-loop and Clue B forward-prereq must be cleared
        val clueA = repaired.clues.first { it.title == "Clue A" }
        val clueB = repaired.clues.first { it.title == "Clue B" }
        val clueC = repaired.clues.first { it.title == "Clue C" }
        assertEquals("", clueA.prerequisiteClueTitle)
        assertEquals("", clueB.prerequisiteClueTitle)
        assertEquals("Clue A", clueC.prerequisiteClueTitle)

        // Non-empty world mutations
        assertTrue(repaired.onSuccess.worldFactText.isNotBlank())
        assertTrue(repaired.onFailure.worldFactText.isNotBlank())
        assertTrue(repaired.onUnchecked.worldFactText.isNotBlank())
    }

    @Test
    fun testValidatorRepairsAllThreeCrawlTopologiesAndGenericRoomNames() {
        val genericGauntlet = DungeonCrawlSpec(
            questId = "q1",
            stepId = "s1",
            siteLocationId = "loc1",
            siteName = "Cult Hideout",
            topology = CrawlTopology.LINEAR_GAUNTLET,
            objectiveText = "Find ledger",
            targetRoomName = "Room 3",
            rooms = listOf(CrawlRoomSpec("R1", "Entry", "Entry hall"))
        )
        val fixedGauntlet = NestedArcValidator.validateAndRepairCrawl(genericGauntlet)
        assertTrue(fixedGauntlet.rooms.size in 3..5)
        assertFalse(fixedGauntlet.targetRoomName.equals("Room 3", ignoreCase = true))
        assertTrue(fixedGauntlet.rooms.last().isObjectiveRoom)
        assertEquals(fixedGauntlet.rooms.size - 1, fixedGauntlet.edges.size)

        val smallExploration = genericGauntlet.copy(topology = CrawlTopology.EXPLORATION_ROOMS, targetRoomName = "Attic Shrine")
        val fixedExp = NestedArcValidator.validateAndRepairCrawl(smallExploration)
        assertTrue(fixedExp.rooms.size in 4..6)

        val singleSite = genericGauntlet.copy(topology = CrawlTopology.SINGLE_SITE_ENCOUNTER, siteName = "Crossroads Camp")
        val fixedSingle = NestedArcValidator.validateAndRepairCrawl(singleSite)
        assertEquals(1, fixedSingle.rooms.size)
        assertEquals(0, fixedSingle.edges.size)
    }

    @Test
    fun testGeneratorExpandsHookAndPrefetchesCrawlBetweenTurns() = runBlocking {
        val (repo, _, charDao) = setupRepo()
        val cid = "camp_gen_test"
        val dao = repo.storyDao
        charDao.save(CharacterEntity(cid, CharacterSheet().toJson().toString(), 1L))
        dao.saveState(StoryStateEntity(cid, schemaVersion = 2, day = 1, currentLocationId = "${cid}_L1"))
        dao.saveLocation(LocationEntity("${cid}_L1", cid, "L1", "Oakhaven"))
        dao.saveLocation(LocationEntity("${cid}_L2", cid, "L2", "Iron Mine"))
        dao.saveFaction(FactionEntity("${cid}_F1", cid, "F1", "Iron Syndicate", influence = "Moderate"))
        dao.saveNpc(NpcEntity("${cid}_N1", cid, "N1", "Warden Cole"))

        val skin = CampaignSkin.defaultFantasy()
        val hooks = NestedArcGenerator.generateOpenWorldArcHooks(repo, cid, skin) { _, _ ->
            """
                HOOK: Iron Syndicate Seizure
                Faction: Iron Syndicate
                Rumor: Miners whisper of mercenaries massing at Iron Mine.
                Location: Iron Mine
                Days: 6
                Success: Iron Syndicate lost control of Iron Mine.
                Failure: Iron Syndicate fortified Iron Mine.
                Unchecked: Iron Syndicate seized Iron Mine unopposed.
            """.trimIndent()
        }
        assertEquals(1, hooks.size)
        assertEquals("Iron Syndicate Seizure", hooks.first().title)

        val expanded = NestedArcGenerator.expandHookIntoShortArc(
            repo = repo,
            campaignId = cid,
            hookTitle = "Iron Syndicate Seizure",
            hookSummary = "Stop the mine takeover",
            factionOrFaithName = "Iron Syndicate",
            skin = skin
        ) { _, _ ->
            """
                BEAT: INVESTIGATE | Question miners in Oakhaven | Oakhaven | Warden Cole | |
                BEAT: ACQUIRE | Obtain mine Foreman Pass | Oakhaven | Warden Cole | | Foreman Pass
                BEAT: DUNGEON_CRAWL | Infiltrate Iron Mine | Iron Mine | | Foreman Pass | Syndicate Orders
                BEAT: TURN_IN | Deliver Syndicate Orders to Warden Cole | Oakhaven | Warden Cole | Syndicate Orders |
                CLUE: Broken Pickaxe | Marked with syndicate seal | Oakhaven | 0
                SUCCESS: Iron Syndicate was driven out of Iron Mine.
                FAILURE: Iron Syndicate locked down Iron Mine.
            """.trimIndent()
        }
        assertEquals(4, expanded.beats.size)

        // Between-turn prefetch caches next beat's crawl when beat 1 (ACQUIRE) is active and beat 2 is DUNGEON_CRAWL
        val q = dao.getQuests(cid).first { it.title == "Iron Syndicate Seizure" }
        val steps = dao.getStepsForQuest(q.id).sortedBy { it.idx }
        dao.saveQuestStep(steps[0].copy(status = "DONE"))
        dao.saveQuestStep(steps[1].copy(status = "ACTIVE"))

        NestedArcGenerator.prefetchUpcomingCrawlBetweenTurns(this, repo, cid, skin) { _, _ ->
            """
                ROOM: Mine Mouth | Timber-shored tunnel | Guard | 1 | false
                ROOM: Ore Gallery | Echoing rail cavern | Guard | 1 | false
                ROOM: Foreman's Office | Map-strewn chamber | Syndicate Boss | 1 | true
            """.trimIndent()
        }
        // Let background coroutine finish
        var cached: DungeonCrawlSpec? = null
        repeat(20) {
            val st = dao.getState(cid)!!
            cached = NestedFlagsCodec.getPrefetchedCrawl(JSONObject(st.flags), steps[2].id)
            if (cached != null) return@repeat
            delay(25)
        }
        assertNotNull("Between-turn prefetch must cache beat 2's DungeonCrawlSpec", cached)
        assertEquals(3, cached!!.rooms.size)
    }

    @Test
    fun testTokenBudgetAndPromptAssemblerCompactEnvelope() {
        val beat = BeatDirector.assembleBeat(
            playerAction = "Inspect the desk",
            outcome = "Succeeded on Investigation check.",
            locationName = "Red Rock Inn",
            locationDescription = "Smoke-stained tavern.",
            presentNpcs = listOf(
                BeatNpc("n1", "Barkeep Tessa", VoiceArchetype.WARM, "Welcome!", "friendly")
            ),
            revealText = "Found Ashen Wax Seal",
            worldClockEvent = null,
            exits = listOf("Red Rock Square"),
            pois = listOf("Back Booth"),
            sceneGoal = "Investigate the disappearances",
            parentArcSummary = "Root Out the Whispering Veil Cult",
            crawlStatusLine = "Whispering Veil Hideout [LINEAR_GAUNTLET | DISGUISED] — Target: Cult Leader's Study",
            recentWorldFacts = listOf("Fact 1", "Fact 2", "Fact 3", "Fact 4 should be trimmed")
        )
        val prompt = PromptAssembler.buildNarratorTurnPrompt(beat)
        assertTrue(prompt.contains("ARC: Root Out the Whispering Veil Cult"))
        assertTrue(prompt.contains("CRAWL: Whispering Veil Hideout"))
        assertTrue(prompt.contains("Fact 1 | Fact 2 | Fact 3"))
        assertFalse("Must cap recent world facts to 3", prompt.contains("Fact 4"))
        assertFalse("Must forbid numbered options", prompt.contains("word-for-word"))
        assertTrue(SentencePieceTokenEstimator.countTokens(prompt) <= 550)
        assertTrue(DndConfig.EFFECTIVE_PLAY_CONTEXT_CAP < 5000)
    }

    @Test
    fun testJournalWorldChangesRumorsAndQuestPinning() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_journal_m3"
        charDao.save(CharacterEntity(cid, CharacterSheet().toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        // Initially Q3 is UNDISCOVERED, so World & Rumors must hide it!
        val initialWorldItems = repo.getJournalWorldChangesAndRumors(cid)
        assertTrue("Undiscovered hooks must stay hidden", initialWorldItems.none { it.title.contains("Crossroads") })

        // Flip Q3 to RUMORED -> now visible in World & Rumors!
        NestedArcEngine.tickBackgroundArcClocks(repo, cid, newDay = 6)
        val afterRumor = repo.getJournalWorldChangesAndRumors(cid)
        assertTrue("Rumored hook should appear in World & Rumors", afterRumor.any { it.kind == "RUMOR" && it.title.contains("Crossroads") })

        // Toggle quest pin on Q1
        val q1Id = "${cid}_Q1"
        val quests1 = repo.getJournalQuests(cid)
        assertTrue(quests1.first { it.rawQuestId == q1Id }.isPinned)
        repo.setPinnedQuest(cid, q1Id)
        val quests2 = repo.getJournalQuests(cid)
        assertFalse(quests2.first { it.rawQuestId == q1Id }.isPinned)
    }
}
