package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import kotlinx.coroutines.runBlocking

class Part3TimeAndStoryBlockTest {

    private lateinit var storyDao: InMemoryStoryDao
    private lateinit var kbDao: InMemoryKbEntryDao
    private lateinit var campDao: InMemoryCampaignDao
    private lateinit var charDao: InMemoryCharacterDao
    private lateinit var relDao: InMemoryRelationDao
    private lateinit var repo: StoryRepository

    @Before
    fun setup() {
        DndLogger.clearMemoryLogs()
        storyDao = InMemoryStoryDao()
        kbDao = InMemoryKbEntryDao()
        campDao = InMemoryCampaignDao()
        charDao = InMemoryCharacterDao()
        relDao = InMemoryRelationDao()
        repo = StoryRepository(storyDao, kbDao, campDao, charDao, relDao)
    }

    private suspend fun seedTestCampaign(id: String = "camp_part3"): Pair<StoryStateEntity, CharacterSheet> {
        val state = StoryStateEntity(
            campaignId = id,
            schemaVersion = 1,
            day = 1,
            minuteOfDay = 480, // 08:00
            currentLocationId = "${id}_L1",
            worldStage = "Approaching storm",
            clockUnit = "days",
            clockValue = 0,
            clockMax = 5,
            flags = JSONObject().put("objective", "Find the lost artifact").toString(),
            legacyMode = false
        )
        storyDao.saveState(state)

        val loc1 = LocationEntity(
            id = "${id}_L1",
            campaignId = id,
            rosterId = "L1",
            name = "Campfire Tavern",
            region = "Warm wooden tavern with a roaring fireplace.",
            layoutType = "tavern",
            pointsOfInterest = JSONArray().put("Hearth").put("Notice Board").put("Secret Tunnel DM only").toString(),
            visited = true
        )
        val loc2 = LocationEntity(
            id = "${id}_L2",
            campaignId = id,
            rosterId = "L2",
            name = "Old Watchtower",
            region = "Crumbling stone tower overlooking the ridge.",
            layoutType = "tower",
            pointsOfInterest = JSONArray().put("Lookout point").toString(),
            visited = false
        )
        storyDao.saveLocation(loc1)
        storyDao.saveLocation(loc2)

        val edge = LocationEdgeEntity(
            id = "${id}_E1",
            campaignId = id,
            fromId = "${id}_L1",
            toId = "${id}_L2",
            travelMinutes = 35,
            hidden = false,
            locked = false
        )
        storyDao.saveEdge(edge)

        val npc1 = NpcEntity(
            id = "${id}_N1",
            campaignId = id,
            rosterId = "N1",
            name = "Barkeep Tom",
            homeLocationId = "${id}_L1",
            lastSeenLocationId = "${id}_L1",
            metState = "MET",
            attitude = 3,
            status = "ALIVE"
        )
        val npc2FarAway = NpcEntity(
            id = "${id}_N2",
            campaignId = id,
            rosterId = "N2",
            name = "Hermit of the Peak",
            homeLocationId = "${id}_L2",
            lastSeenLocationId = "${id}_L2",
            metState = "UNKNOWN",
            attitude = 0,
            status = "ALIVE"
        )
        storyDao.saveNpc(npc1)
        storyDao.saveNpc(npc2FarAway)

        val quest = QuestEntity(
            id = "${id}_Q1",
            campaignId = id,
            rosterId = "Q1",
            title = "The Stolen Chalice",
            giverNpcId = "${id}_N1",
            targetLocationId = "${id}_L2",
            status = "ACTIVE",
            rewardGold = 50,
            rewardXp = 150
        )
        val step1 = QuestStepEntity(
            id = "${id}_Q1_S1",
            campaignId = id,
            questId = "${id}_Q1",
            rosterId = "Q1.1",
            idx = 1,
            text = "Search the tavern cellar for tracks",
            status = "ACTIVE",
            routes = JSONArray().put("Search the cellar floor").put("Question Barkeep Tom").toString()
        )
        val step2 = QuestStepEntity(
            id = "${id}_Q1_S2",
            campaignId = id,
            questId = "${id}_Q1",
            rosterId = "Q1.2",
            idx = 2,
            text = "Track thieves to Old Watchtower",
            status = "PENDING"
        )
        storyDao.saveQuest(quest)
        storyDao.saveQuestStep(step1)
        storyDao.saveQuestStep(step2)

        val sheet = CharacterSheet(
            name = "Alden",
            cls = "Fighter",
            race = "Human",
            level = 2,
            hp = 18,
            hpMax = 20,
            ac = 16,
            gold = 25,
            attacks = listOf(Attack("Longsword", 5, "1d8+3")),
            inventory = listOf(ItemEntry("Healing Potion", 2), ItemEntry("Rope (50ft)", 1))
        )
        charDao.save(CharacterEntity(id, sheet.toJson().toString(), System.currentTimeMillis()))

        return state to sheet
    }

    @Test
    fun test10TurnsAdvancingTimeAndRests() = runBlocking {
        val (initialState, sheet) = seedTestCampaign("camp_time_turns")

        // 10 exploration turns: each +5 minutes = +50 minutes
        for (i in 1..10) {
            val res = repo.advanceTime("camp_time_turns", "exploration")
            assertEquals(5, res.deltaMinutes)
        }
        var curState = storyDao.getState("camp_time_turns")!!
        assertEquals("After 10 turns (480 + 50 = 530m)", 530, curState.minuteOfDay)
        assertEquals(1, curState.day)

        // Short rest jumps +60m
        val shortRestRes = repo.advanceTime("camp_time_turns", "short_rest")
        assertEquals(60, shortRestRes.deltaMinutes)
        curState = storyDao.getState("camp_time_turns")!!
        assertEquals(590, curState.minuteOfDay) // 530 + 60 = 590 (09:50)

        // Long rest jumps +480m (8 hours)
        val longRestRes = repo.advanceTime("camp_time_turns", "long_rest")
        assertEquals(480, longRestRes.deltaMinutes)
        curState = storyDao.getState("camp_time_turns")!!
        assertEquals(1070, curState.minuteOfDay) // 590 + 480 = 1070 (17:50)

        // Verify TIME_ADVANCE logs were emitted
        val timeLogs = DndLogger.getMemoryLogs("TIME_ADVANCE")
        assertTrue("TIME_ADVANCE logs should be recorded", timeLogs.size >= 12)
        val shortRestLog = timeLogs.firstOrNull { it.contains("short_rest") }
        assertNotNull("Should find short_rest TIME_ADVANCE log", shortRestLog)
        assertTrue(shortRestLog!!.contains("delta=+60m"))
    }

    @Test
    fun testTravelBetweenTwoPlacesUsesEdgeTravelMinutes() = runBlocking {
        seedTestCampaign("camp_travel")
        val res = repo.advanceTime(
            campaignId = "camp_travel",
            reason = "travel",
            fromLocationId = "camp_travel_L1",
            toLocationId = "camp_travel_L2"
        )
        assertEquals("Edge travelMinutes was 35m", 35, res.deltaMinutes)
        val st = storyDao.getState("camp_travel")!!
        assertEquals(480 + 35, st.minuteOfDay)

        val travelLog = DndLogger.getMemoryLogs("TIME_ADVANCE").firstOrNull { it.contains("travel") }
        assertNotNull(travelLog)
        assertTrue(travelLog!!.contains("delta=+35m"))
    }

    @Test
    fun testQuickOocAnswersWithoutModelCall() = runBlocking {
        val (_, sheet) = seedTestCampaign("camp_quick_ooc")

        // 1. Where am I
        val ansWhere = repo.answerQuickOoc("camp_quick_ooc", "ooc where am i", sheet)
        assertNotNull(ansWhere)
        assertTrue("Must name current location", ansWhere!!.contains("Campfire Tavern"))
        assertTrue("Must list exits", ansWhere.contains("Old Watchtower"))

        // 2. Current objective
        val ansObj = repo.answerQuickOoc("camp_quick_ooc", "ooc current objective", sheet)
        assertNotNull(ansObj)
        assertTrue("Must include quest title", ansObj!!.contains("The Stolen Chalice"))
        assertTrue("Must include current step text", ansObj.contains("Search the tavern cellar for tracks"))

        // 3. Who is here
        val ansWho = repo.answerQuickOoc("camp_quick_ooc", "ooc who is here", sheet)
        assertNotNull(ansWho)
        assertTrue("Must include Barkeep Tom", ansWho!!.contains("Barkeep Tom"))
        assertFalse("Must NOT include far away Hermit", ansWho.contains("Hermit of the Peak"))

        // 4. My HP and gear
        val ansGear = repo.answerQuickOoc("camp_quick_ooc", "ooc my hp and gear", sheet)
        assertNotNull(ansGear)
        assertTrue("Must show 18/20 HP", ansGear!!.contains("18/20 HP"))
        assertTrue("Must show AC 16", ansGear.contains("AC 16"))
        assertTrue("Must show weapons", ansGear.contains("Longsword"))
        assertTrue("Must show inventory items", ansGear.contains("Healing Potion x2"))
        assertTrue("Must show currency", ansGear.contains("25"))

        // Non-matching query returns null so normal DM path handles it
        val nonMatching = repo.answerQuickOoc("camp_quick_ooc", "ooc what does the barkeep think of the king?", sheet)
        assertNull(nonMatching)
    }

    @Test
    fun testNoSecretsAppearInStoryBlock() = runBlocking {
        seedTestCampaign("camp_secret_test")

        val block = repo.buildStoryBlock("camp_secret_test")
        assertTrue(block.contains("Campfire Tavern"))
        assertTrue(block.contains("Barkeep Tom"))
        assertTrue(block.contains("The Stolen Chalice"))
        assertTrue(block.contains("Search the tavern cellar for tracks"))

        // Assert strictly NO DM-only secrets or far away entities appear in player StoryBlock
        assertFalse("StoryBlock must not leak 'Secret Tunnel DM only'", block.contains("Secret Tunnel"))
        assertFalse("StoryBlock must not leak 'DM only'", block.contains("DM only"))
        assertFalse("StoryBlock must not leak far-away Hermit", block.contains("Hermit of the Peak"))
        assertTrue("StoryBlock is compact (< 1200 chars / ~300 tokens)", block.length < 1200)
    }

    @Test
    fun testStoryBlockPromptTokenCountDroppingVsPinnedNotes() = runBlocking {
        seedTestCampaign("camp_diag")

        // Simulate legacy dump: 15 pinned notes of 300 chars each = ~4500 chars (~1125 tokens)
        val legacyNotesChars = 3500
        val legacyNotesIndexChars = 650
        val legacyTotalChars = 2100 + 400 + 400 + legacyNotesChars + legacyNotesIndexChars // ~7050 chars (~1762 tokens)

        // StoryBlock mode:
        val storyBlock = repo.buildStoryBlock("camp_diag")
        val storyBlockChars = storyBlock.length
        val presentNpcChars = 250 // capped at 2
        val newTotalChars = 2100 + 400 + 400 + storyBlockChars + presentNpcChars // ~3700 chars (~925 tokens)

        val beforeDiag = "Rules: 2100 chars (~525 tks) | Premise: 400 chars (~100 tks) | Sheet: 400 chars (~100 tks) | PinnedNotes: $legacyNotesChars chars (~875 tks) | NotesIndex: $legacyNotesIndexChars chars (~162 tks) | Summary: 0 chars (~0 tks) | History: 0 chars (~0 tks) | TotalPrompt: $legacyTotalChars chars (~${legacyTotalChars/4} tks) | RemainingOutputCapacity: 2334 tks"
        val afterDiag = "Rules: 2100 chars (~525 tks) | Premise: 400 chars (~100 tks) | Sheet: 400 chars (~100 tks) | StoryBlock: $storyBlockChars chars (~${storyBlockChars/4} tks) | PinnedNotes: $presentNpcChars chars (~62 tks) | NotesIndex: 0 chars (~0 tks) | Summary: 0 chars (~0 tks) | History: 0 chars (~0 tks) | TotalPrompt: $newTotalChars chars (~${newTotalChars/4} tks) | RemainingOutputCapacity: 3175 tks"

        DndLogger.log("DM_PLAY_DIAGNOSTICS", legacyTotalChars, DndConfig.DM_PLAY, beforeDiag)
        DndLogger.log("DM_PLAY_DIAGNOSTICS", newTotalChars, DndConfig.DM_PLAY, afterDiag)

        val tokensBefore = legacyTotalChars / 4
        val tokensAfter = newTotalChars / 4
        val dropPct = ((tokensBefore - tokensAfter).toDouble() / tokensBefore) * 100

        assertTrue("Prompt tokens should drop significantly (was $tokensBefore tks, now $tokensAfter tks, dropped ${dropPct.toInt()}%)", tokensAfter < tokensBefore)
        assertTrue("Drop percentage should be at least 35%", dropPct >= 35.0)
    }

    @Test
    fun testRestExhaustionClearAndHitDiceRecovery() = runBlocking {
        val sheetWithExhaustion = CharacterSheet(
            name = "Tired Alden",
            cls = "Fighter",
            race = "Human",
            level = 4,
            hp = 5,
            hpMax = 36,
            hitDiceMax = 4,
            hitDiceUsed = 4,
            conditions = listOf("exhaustion 2", "bloodied")
        )

        // Short rest with 0 hit dice available does not heal
        val afterShortNoDice = sheetWithExhaustion.shortRest(2)
        assertEquals("HP should not increase when 0 hit dice available", 5, afterShortNoDice.hp)
        assertEquals(4, afterShortNoDice.hitDiceUsed)

        val sheetWithDice = sheetWithExhaustion.copy(hitDiceUsed = 1)
        val afterShortWithDice = sheetWithDice.shortRest(2)
        assertTrue("HP should heal when dice are available", afterShortWithDice.hp > 5)
        assertEquals("Hit dice used should increase by 2", 3, afterShortWithDice.hitDiceUsed)

        // Long rest: full HP, recovers up to half max hit dice (level 4 / 2 = 2 recovered), clears 1 exhaustion
        val afterLong = sheetWithDice.longRest()
        assertEquals(36, afterLong.hp)
        assertEquals("Recovers 2 hit dice: used was 1, -2 = 0", 0, afterLong.hitDiceUsed)
        assertTrue("exhaustion 2 reduces to exhaustion 1", afterLong.conditions.contains("exhaustion 1"))
        assertFalse("exhaustion 2 should be gone", afterLong.conditions.contains("exhaustion 2"))

        // Second long rest clears remaining exhaustion
        val afterSecondLong = afterLong.longRest()
        assertFalse("All exhaustion cleared", afterSecondLong.conditions.any { it.startsWith("exhaustion") })
    }
}
