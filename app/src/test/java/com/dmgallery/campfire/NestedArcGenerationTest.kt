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
        val dao = repo
        charDao.save(CharacterEntity(cid, CharacterSheet().toJson().toString(), 1L))
        dao.saveStateLocked(cid, StoryStateEntity(cid, schemaVersion = 2, day = 1, currentLocationId = "${cid}_L1"))
        dao.saveLocation(LocationEntity("${cid}_L1", cid, "L1", "Market Town"))
        dao.saveLocation(LocationEntity("${cid}_L2", cid, "L2", "North Quarry"))
        dao.saveFaction(FactionEntity("${cid}_F1", cid, "F1", "Quarry Guild", influence = "Moderate"))
        dao.saveNpc(NpcEntity("${cid}_N1", cid, "N1", "Foreman Reed", factionId = "${cid}_F1", homeLocationId = "${cid}_L1", lastSeenLocationId = "${cid}_L1"))

        val skin = CampaignSkin.defaultFantasy()
        val hooks = NestedArcGenerator.generateOpenWorldArcHooks(repo, cid, skin) { _, _ ->
            """
                HOOK: Quarry Takeover
                Faction: Quarry Guild
                Rumor: Workers whisper of mercenaries massing at North Quarry.
                Location: North Quarry
                Days: 6
                Success: Quarry Guild lost control of North Quarry.
                Failure: Quarry Guild fortified North Quarry.
                Unchecked: Quarry Guild seized North Quarry unopposed.
            """.trimIndent()
        }
        assertEquals(1, hooks.size)
        assertTrue(hooks.first().title.isNotBlank())

        // expandHookIntoShortArc now delegates to SeasonEngine.startSeasonFromHook (returns empty legacy beats, creates active season + OFFERED lead quest)
        val expanded = NestedArcGenerator.expandHookIntoShortArc(
            repo = repo,
            campaignId = cid,
            hookTitle = hooks.first().title,
            hookSummary = "Stop the quarry takeover",
            factionOrFaithName = "Quarry Guild",
            skin = skin
        ) { _, _ -> "" }
        assertTrue("Delegated hook expansion must not emit legacy 4-beat sprawl", expanded.beats.isEmpty())
        val seasons = NestedFlagsCodec.getFactionSeasons(JSONObject(dao.getState(cid)!!.flags))
        assertTrue("Delegated hook expansion must create an active faction season", seasons.any { it.status == SeasonStatus.ACTIVE })
        val leadQuest = dao.getQuests(cid).firstOrNull { it.id == seasons.first().leadQuestId }
        assertNotNull("Delegated season must seed a lead quest", leadQuest)
        assertEquals("OFFERED", leadQuest!!.status)

        // Between-turn prefetch still caches an upcoming DUNGEON_CRAWL beat when a multi-step quest has one
        val crawlQuestId = "${cid}_Q_CRAWL"
        dao.saveQuest(QuestEntity(crawlQuestId, cid, "Q_CRAWL", "Quarry Infiltration", status = "ACTIVE"))
        val step0 = QuestStepEntity("${crawlQuestId}_S0", cid, crawlQuestId, "S0", idx = 0, text = "Gather intel", status = "DONE")
        val step1 = QuestStepEntity("${crawlQuestId}_S1", cid, crawlQuestId, "S1", idx = 1, text = "Acquire pass", status = "ACTIVE", routes = BeatMetaSpec(beatType = ArcBeatType.ACQUIRE).toJsonString())
        val step2 = QuestStepEntity("${crawlQuestId}_S2", cid, crawlQuestId, "S2", idx = 2, text = "Infiltrate quarry", status = "PENDING", triggerType = "VISIT_LOCATION", triggerRef = "${cid}_L2", routes = BeatMetaSpec(beatType = ArcBeatType.DUNGEON_CRAWL, crawlTopology = CrawlTopology.LINEAR_GAUNTLET).toJsonString())
        dao.saveQuestStep(step0)
        dao.saveQuestStep(step1)
        dao.saveQuestStep(step2)

        NestedArcGenerator.prefetchUpcomingCrawlBetweenTurns(this, repo, cid, skin) { _, _ ->
            """
                ROOM: Quarry Mouth | Timber-shored tunnel | Guard | 1 | false
                ROOM: Stone Gallery | Echoing rail cavern | Guard | 1 | false
                ROOM: Foreman's Office | Map-strewn chamber | Boss | 1 | true
            """.trimIndent()
        }
        var cached: DungeonCrawlSpec? = null
        repeat(20) {
            val st = dao.getState(cid)!!
            cached = NestedFlagsCodec.getPrefetchedCrawl(JSONObject(st.flags), step2.id)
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
