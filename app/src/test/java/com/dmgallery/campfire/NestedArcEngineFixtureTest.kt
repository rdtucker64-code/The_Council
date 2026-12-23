package com.dmgallery.campfire

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class NestedArcEngineFixtureTest {

    private fun setupRepo(): Triple<StoryRepository, InMemoryKbEntryDao, InMemoryCharacterDao> {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val charDao = InMemoryCharacterDao()
        val relDao = InMemoryRelationDao()
        val repo = StoryRepository(storyDao, kbDao, campDao, charDao, relDao)
        return Triple(repo, kbDao, charDao)
    }

    @Test
    fun testCultFixtureFullLoop_PersuadedDisguisedWin() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_cult_fixture"
        val sheet = CharacterSheet.fromFields(
            "Alden",
            mapOf("level" to "4", "class" to "Ranger", "race" to "Human", "gold" to "100")
        )
        charDao.save(CharacterEntity(cid, sheet.toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        val dao = repo.storyDao
        val q1Id = "${cid}_Q1"
        val locInnId = "${cid}_L2"
        val locHideoutId = "${cid}_L3"
        val locTownId = "${cid}_L1"
        val npcMalakorId = "${cid}_N2"
        val npcVanceId = "${cid}_N1"
        val clueId = "${cid}_C1"

        // Beat 1: INVESTIGATE -> mark clue C1 found & evaluate beat progression
        val clue = dao.getClues(cid).first { it.id == clueId }
        dao.saveClue(clue.copy(status = "FOUND"))
        val b1 = NestedArcEngine.evaluateBeatProgression(repo, cid, visitedLocationId = locInnId, foundClueId = clueId)
        assertTrue(b1.beatCompleted)
        val stepsAfter1 = dao.getStepsForQuest(q1Id).sortedBy { it.idx }
        assertEquals("DONE", stepsAfter1[0].status)
        assertEquals("ACTIVE", stepsAfter1[1].status)

        // Beat 2: INVESTIGATE (Find the cult hideout) -> mark clue C2 found
        val clue2Id = "${cid}_C2"
        val clue2 = dao.getClues(cid).first { it.id == clue2Id }
        dao.saveClue(clue2.copy(status = "FOUND"))
        val b1b = NestedArcEngine.evaluateBeatProgression(repo, cid, visitedLocationId = "${cid}_L6", foundClueId = clue2Id)
        assertTrue(b1b.beatCompleted)
        val stepsAfter2 = dao.getStepsForQuest(q1Id).sortedBy { it.idx }
        assertEquals("DONE", stepsAfter2[1].status)
        assertEquals("ACTIVE", stepsAfter2[2].status)

        // Beat 3: ACQUIRE via PERSUADED -> grants Cultist Robes and DISGUISED entry state
        val b2 = NestedArcEngine.evaluateBeatProgression(
            repo = repo,
            campaignId = cid,
            actionSkill = "Persuasion",
            actionSuccess = true,
            visitedLocationId = locInnId,
            metNpcId = npcMalakorId
        )
        assertTrue(b2.beatCompleted)
        assertTrue(b2.updatedSheet!!.inventory.any { it.name == "Cultist Robes" })
        val stateAfter2 = dao.getState(cid)!!
        val arcMeta2 = NestedFlagsCodec.getArcMeta(JSONObject(stateAfter2.flags), q1Id)!!
        assertEquals(AcquireApproach.PERSUADED, arcMeta2.acquireApproach)
        assertEquals(CrawlEntryState.DISGUISED, arcMeta2.entryState)

        // Beat 3: Entering Hideout spawns 4-room LINEAR_GAUNTLET crawl
        val b3Enter = NestedArcEngine.evaluateBeatProgression(repo, cid, visitedLocationId = locHideoutId)
        assertNotNull(b3Enter.crawlStarted)
        assertEquals(CrawlTopology.LINEAR_GAUNTLET, b3Enter.crawlStarted!!.topology)
        assertEquals(CrawlEntryState.DISGUISED, b3Enter.crawlStarted!!.entryState)
        assertEquals(4, b3Enter.crawlStarted!!.roomIds.size)
        assertEquals("Cult Leader's Study", b3Enter.crawlStarted!!.targetRoomName)

        // Complete crawl in targetRoomId (Cult Leader's Study)
        val targetRoomId = b3Enter.crawlStarted!!.targetRoomId
        val winRes = CombatRoundResult(
            playerAttack = null,
            enemyAttacks = emptyList(),
            updatedCombatState = CombatState.EMPTY,
            updatedSheet = repo.getCharacterSheet(cid)!!,
            combatEnded = true,
            victory = true,
            defeat = false,
            dmCombatMessage = "Victory",
            logSummary = "Defeated High Confessor Vane"
        )
        val b3Done = NestedArcEngine.evaluateBeatProgression(
            repo = repo,
            campaignId = cid,
            combatResult = winRes,
            visitedLocationId = targetRoomId
        )
        assertTrue(b3Done.crawlCompleted)
        assertTrue(b3Done.beatCompleted)
        assertTrue(b3Done.updatedSheet!!.inventory.any { it.name == "Cultist Ledger" })
        assertNull(NestedFlagsCodec.getActiveCrawl(JSONObject(dao.getState(cid)!!.flags)))

        // Beat 4: TURN_IN ledger to Mayor Vance -> resolves arc DONE and mutates world
        val b4 = NestedArcEngine.evaluateBeatProgression(
            repo = repo,
            campaignId = cid,
            visitedLocationId = locTownId,
            metNpcId = npcVanceId
        )
        assertTrue(b4.arcResolved)
        assertEquals("DONE", b4.arcOutcome)
        assertEquals("DONE", dao.getQuests(cid).first { it.id == q1Id }.status)
        assertFalse(repo.getCharacterSheet(cid)!!.inventory.any { it.name == "Cultist Ledger" })

        val cultFaction = dao.getFactions(cid).first { it.name == "Whispering Veil Cult" }
        assertEquals("Weak", cultFaction.influence)
        val worldFacts = NestedFlagsCodec.getWorldFacts(JSONObject(dao.getState(cid)!!.flags))
        assertTrue(worldFacts.any { it.contains("Cultist Ledger") })

        val worldKb = kbDao.getAllForKb(DndConfig.campaignKbId(cid)).firstOrNull { it.title == "World State" }
        assertNotNull(worldKb)
        assertTrue(worldKb!!.content.contains("Cultist Ledger"))
    }

    @Test
    fun testAcquireApproaches_SneakedFoughtFailedAndNoAttitudeAutoSuccess() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_acquire_modes"
        val sheet = CharacterSheet.fromFields("Lyra", mapOf("level" to "4", "class" to "Rogue", "race" to "Elf"))
        charDao.save(CharacterEntity(cid, sheet.toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        val dao = repo.storyDao
        val q1Id = "${cid}_Q1"
        val locInnId = "${cid}_L2"
        val npcMalakorId = "${cid}_N2"
        val clueId = "${cid}_C1"

        // Advance Beat 1 & Beat 2 so Beat 3 (ACQUIRE) is active
        dao.saveClue(dao.getClues(cid).first { it.id == clueId }.copy(status = "FOUND"))
        NestedArcEngine.evaluateBeatProgression(repo, cid, visitedLocationId = locInnId, foundClueId = clueId)
        val clue2Id = "${cid}_C2"
        dao.saveClue(dao.getClues(cid).first { it.id == clue2Id }.copy(status = "FOUND"))
        NestedArcEngine.evaluateBeatProgression(repo, cid, visitedLocationId = "${cid}_L6", foundClueId = clue2Id)

        // High attitude (>= 3) grants Persuasion Advantage, NEVER auto-success!
        val malakor = dao.getNpcs(cid).first { it.id == npcMalakorId }
        dao.saveNpc(malakor.copy(attitude = 5))
        assertTrue(NestedArcEngine.hasPersuasionAdvantage(dao.getNpcs(cid).first { it.id == npcMalakorId }))
        val noAutoWin = NestedArcEngine.evaluateBeatProgression(
            repo = repo,
            campaignId = cid,
            actionSkill = "Persuasion",
            actionSuccess = false,
            visitedLocationId = locInnId,
            metNpcId = npcMalakorId
        )
        assertFalse("High attitude must NOT auto-succeed ACQUIRE", noAutoWin.beatCompleted)

        // Second failed check -> FAILED approach still advances beat with HIGH_ALERT
        val failAdvance = NestedArcEngine.evaluateBeatProgression(
            repo = repo,
            campaignId = cid,
            actionSkill = "Stealth",
            actionSuccess = false,
            visitedLocationId = locInnId,
            metNpcId = npcMalakorId
        )
        assertTrue(failAdvance.beatCompleted)
        assertTrue(failAdvance.beatFailedWithComplication)
        val meta = NestedFlagsCodec.getArcMeta(JSONObject(dao.getState(cid)!!.flags), q1Id)!!
        assertEquals(AcquireApproach.FAILED, meta.acquireApproach)
        assertEquals(CrawlEntryState.HIGH_ALERT, meta.entryState)
    }

    @Test
    fun testLethalityRules_StrictMeleeExecutionVsSpareCapableAndFleeAtZeroHp() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_lethality"
        val sheet0 = CharacterSheet.fromFields("Kael", mapOf("level" to "4", "class" to "Fighter", "gold" to "100"))
            .copy(hp = 0, ac = 5, deathSaveFailures = 1)
            .withCondition("unconscious")
        charDao.save(CharacterEntity(cid, sheet0.toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        // 1. Flee is blocked when unconscious at 0 HP
        val guard = Enemy("g1", "Guard", "Town Guard", 11, 11, 16, "Spear", 8, "1d6+1 piercing", 1, 10, x = 5, y = 5)
        val combat = CombatState(
            active = true,
            round = 1,
            enemies = listOf(guard),
            turnOrder = listOf("player", "g1"),
            turnIndex = 0,
            playerInitiative = 10,
            playerX = 4,
            playerY = 5
        )
        val fleeBlocked = CombatTurns.fleeCombat(combat, TurnState(), sheet0)
        assertFalse(fleeBlocked.round.combatEnded)
        assertFalse(fleeBlocked.round.fled)

        // 2. Spare-capable vs Lethal classifier
        assertTrue(EnemyLethalityClassifier.canSparePlayer(listOf(guard), isClimax = false, CrawlEntryState.NORMAL, emptyList()))
        val wolf = Enemy("w1", "Wolf", "Dire Wolf", 11, 11, 13, "Bite", 8, "2d4+2 piercing", 2, 10, x = 5, y = 5)
        assertFalse(EnemyLethalityClassifier.canSparePlayer(listOf(wolf), isClimax = false, CrawlEntryState.NORMAL, emptyList()))
        assertFalse(EnemyLethalityClassifier.canSparePlayer(listOf(guard), isClimax = true, CrawlEntryState.NORMAL, emptyList()))

        // 3. Spare-capable enemy does not hit downed player
        val spareTurn = CombatTurns.endTurn(combat, TurnState(), sheet0, Random(1), canSparePlayer = true)
        assertEquals(1, spareTurn.round.updatedSheet.deathSaveFailures)

        // 4. Lethal melee enemy hitting downed player triggers Strict 5e melee execution (+2 failed saves -> 3 = Death)
        val wolfCombat = CombatState(
            active = true,
            round = 1,
            enemies = listOf(wolf),
            turnOrder = listOf("player", "w1"),
            turnIndex = 0,
            playerInitiative = 10,
            playerX = 4,
            playerY = 5
        )
        val lethalTurn = CombatTurns.endTurn(wolfCombat, TurnState(), sheet0, Random(2), canSparePlayer = false)
        assertTrue(lethalTurn.round.updatedSheet.deathSaveFailures >= 3)
        assertTrue(lethalTurn.round.defeat)

        // 5. Death during climax resolves arc FAILED + writes WORLD_FACT
        val dao = repo.storyDao
        val q1Id = "${cid}_Q1"
        dao.getStepsForQuest(q1Id).forEach { dao.saveQuestStep(it.copy(status = if (it.idx < 4) "DONE" else "ACTIVE")) }
        val deathOutcome = NestedArcEngine.resolveCombatEnd(repo, cid, lethalTurn.round, listOf(wolf))
        assertTrue(deathOutcome.arcResolved)
        assertEquals("FAILED", deathOutcome.arcOutcome)
        assertEquals("FAILED", dao.getQuests(cid).first { it.id == q1Id }.status)
        assertTrue(deathOutcome.worldFactsAdded.isNotEmpty())
    }

    @Test
    fun testBackgroundClocks_UndiscoveredBufferAndMidCrawlGraceLock() = runBlocking {
        val (repo, kbDao, charDao) = setupRepo()
        val cid = "camp_clocks"
        charDao.save(CharacterEntity(cid, CharacterSheet().toJson().toString(), 1L))
        CultTestFixture.buildCultFixtureCampaign(repo, cid, kbDao)

        val dao = repo.storyDao
        val q3Id = "${cid}_Q3"

        // Advance time past Q3's initial deadlineDay (5) while Q3 is UNDISCOVERED:
        // Must flip to RUMORED with >= 3 days buffer instead of silently expiring!
        NestedArcEngine.tickBackgroundArcClocks(repo, cid, newDay = 6)
        val metaAfterFlip = NestedFlagsCodec.getArcMeta(JSONObject(dao.getState(cid)!!.flags), q3Id)!!
        assertEquals(ArcDiscoveryState.RUMORED, metaAfterFlip.discoveryState)
        assertTrue("Buffer deadline must be >= currentDay + 3", metaAfterFlip.deadlineDay >= 9)
        assertEquals("OFFERED", dao.getQuests(cid).first { it.id == q3Id }.status)

        // Now start a crawl on Q1 and advance past Q3's buffered deadline (day 10):
        // Mid-crawl grace lock queues Q3's unchecked world event instead of interrupting the crawl!
        val state = dao.getState(cid)!!
        val flagsObj = JSONObject(state.flags)
        NestedFlagsCodec.setActiveCrawl(
            flagsObj,
            ActiveCrawlState(
                questId = "${cid}_Q1",
                stepId = "${cid}_Q1_S3",
                siteLocationId = "${cid}_L3",
                siteName = "Whispering Veil Hideout",
                returnLocationId = "${cid}_L1",
                topology = CrawlTopology.LINEAR_GAUNTLET,
                objectiveText = "Find ledger",
                targetRoomId = "${cid}_L3_R4",
                targetRoomName = "Cult Leader's Study",
                entryState = CrawlEntryState.NORMAL
            )
        )
        dao.saveState(state.copy(flags = flagsObj.toString()))

        NestedArcEngine.tickBackgroundArcClocks(repo, cid, newDay = 10)
        val pending = NestedFlagsCodec.getPendingWorldEvents(JSONObject(dao.getState(cid)!!.flags))
        assertEquals(1, pending.size)
        assertEquals(q3Id, pending.first().questId)

        val facts = mutableListOf<String>()
        val msgs = mutableListOf<String>()
        NestedArcEngine.flushPendingWorldEvents(repo, cid, facts, msgs)
        assertTrue(facts.any { it.contains("Crossroads Camp") })
    }

    @Test
    fun testSchemaV1ToV2LazyMigration() = runBlocking {
        val (repo, _, _) = setupRepo()
        val cid = "camp_migrate_v1"
        val dao = repo.storyDao
        dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 1, legacyMode = false))
        dao.saveQuest(QuestEntity("q_old", cid, "Q1", "Old Quest", status = "ACTIVE"))
        dao.saveQuestStep(QuestStepEntity("s1", cid, "q_old", "Q1.1", 0, "Find clue", status = "ACTIVE", triggerType = "CLUE_FOUND"))
        dao.saveQuestStep(QuestStepEntity("s2", cid, "q_old", "Q1.2", 1, "Get key", status = "PENDING", triggerType = "HAVE_ITEM"))
        dao.saveQuestStep(QuestStepEntity("s3", cid, "q_old", "Q1.3", 2, "Report back", status = "PENDING", triggerType = "MEET_NPC"))

        repo.ensureImported(cid)
        val migrated = dao.getState(cid)!!
        assertEquals(2, migrated.schemaVersion)
        val steps = dao.getStepsForQuest("q_old").sortedBy { it.idx }
        assertEquals(ArcBeatType.INVESTIGATE, BeatMetaSpec.fromRoutesColumn(steps[0].routes).beatType)
        assertEquals(ArcBeatType.ACQUIRE, BeatMetaSpec.fromRoutesColumn(steps[1].routes).beatType)
        assertEquals(ArcBeatType.TURN_IN, BeatMetaSpec.fromRoutesColumn(steps[2].routes).beatType)
    }
}
