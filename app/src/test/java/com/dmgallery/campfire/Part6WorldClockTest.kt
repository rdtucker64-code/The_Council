package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import kotlinx.coroutines.runBlocking

class Part6WorldClockTest {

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
        CampaignAliasResolver.clear()
    }

    private suspend fun seedEscapeClockCampaign(id: String = "camp_part6_escape"): StoryStateEntity {
        val knobs = CampaignKnobs(drive = "threat clock", clockUnit = "turns")
        val skin = CampaignSkin(
            enemyNames = mapOf(
                "minion" to listOf("Goblin"),
                "brute" to listOf("Orc Berserker")
            )
        )
        CampaignAliasResolver.setActiveSkin(campaignId = id, skin = skin, knobs = knobs)

        val stages = JSONArray()
            .put("Stage 1: Distant alarms — DM only: guards alerted")
            .put("Stage 2: Breached lower gates [WAVE] — DM only: second patrol spawns")
            .put("Stage 3: Courtyard overrun [WAVE] — DM only: brute joins the assault")
            .put("Stage 4: Roof extraction — DM only: helicopter arrives")

        val flags = JSONObject()
            .put("stages", stages)
            .put("turnsPerStage", 3)
            .put("waveEnemy", "Goblin Skirmisher x2")
            .toString()

        val state = StoryStateEntity(
            campaignId = id,
            schemaVersion = 1,
            day = 1,
            minuteOfDay = 480,
            currentLocationId = "${id}_L1",
            worldStage = "Stage 1: Distant alarms",
            clockUnit = "turns",
            clockValue = 0,
            clockMax = 12,
            flags = flags,
            legacyMode = false
        )
        storyDao.saveState(state)

        val loc1 = LocationEntity(
            id = "${id}_L1",
            campaignId = id,
            rosterId = "L1",
            name = "Stairwell B",
            region = "Concrete fire stairs",
            visited = true
        )
        storyDao.saveLocation(loc1)

        return state
    }

    private suspend fun seedOpenWorldCampaign(id: String = "camp_part6_world"): StoryStateEntity {
        val knobs = CampaignKnobs(drive = "job board", clockUnit = "days")
        CampaignAliasResolver.setActiveSkin(campaignId = id, skin = CampaignSkin(), knobs = knobs)

        val stages = JSONArray()
            .put("Stage 1: Rumors in the valley")
            .put("Stage 2: Bandit blockades on main roads")
            .put("Stage 3: War mobilization")
            .put("Stage 4: Total siege")

        val flags = JSONObject()
            .put("stages", stages)
            .put("turnsPerStage", 7)
            .toString()

        val state = StoryStateEntity(
            campaignId = id,
            schemaVersion = 1,
            day = 1,
            minuteOfDay = 1400, // 23:20 (11:20 PM)
            currentLocationId = "${id}_L1",
            worldStage = "Stage 1: Rumors in the valley",
            clockUnit = "days",
            clockValue = 0,
            clockMax = 28,
            flags = flags,
            legacyMode = false
        )
        storyDao.saveState(state)

        val loc1 = LocationEntity(
            id = "${id}_L1",
            campaignId = id,
            rosterId = "L1",
            name = "Town Square",
            region = "Cobblestone square",
            visited = true
        )
        storyDao.saveLocation(loc1)

        return state
    }

    @Test
    fun testTurnsBasedClockAdvanceAndWaveTrigger() = runBlocking {
        val campId = "camp_turns_advance"
        seedEscapeClockCampaign(campId)

        // Turn 1 and 2: within stage 1
        val res1 = repo.tickWorldClock(campId, ticks = 2)
        assertFalse("Stage should not advance at turn 2", res1.first)
        assertNull(res1.second)
        assertNull(res1.third)

        val stateAfter2 = storyDao.getState(campId)!!
        assertEquals(2, stateAfter2.clockValue)

        // Turn 3: reaches turnsPerStage (3) -> advances to Stage 2!
        val res2 = repo.tickWorldClock(campId, ticks = 1)
        assertTrue("Stage 2 triggers at turn 3", res2.first)
        assertNotNull("Triggered detail provided", res2.second)
        assertTrue(res2.second!!.contains("Breached lower gates"))
        assertNotNull("Wave enemy spawned", res2.third)
        assertTrue("Uses custom or minion wave enemy", res2.third!!.contains("Goblin"))

        val stateAfter3 = storyDao.getState(campId)!!
        assertEquals(3, stateAfter3.clockValue)
        assertEquals("Stage 2: Breached lower gates", stateAfter3.worldStage)

        val logs = DndLogger.getMemoryLogs()
        assertTrue("TIME_ADVANCE logged", logs.any { it.contains("TIME_ADVANCE") && it.contains("clockUnit='turns'") })
        assertTrue("CLOCK_STAGE logged", logs.any { it.contains("CLOCK_STAGE") && it.contains("Breached lower gates") })
    }

    @Test
    fun testDaysBasedClockAdvanceCrossingMidnight() = runBlocking {
        val campId = "camp_days_advance"
        seedOpenWorldCampaign(campId)

        // Day 1 at 23:20 (1400 min). Advance by 60 minutes -> crosses midnight to Day 2 at 00:20 (20 min)
        val timeRes = repo.advanceTime(campId, reason = "Long journey", minutesOverride = 60)
        assertEquals(2, timeRes.newDay)
        assertEquals(20, timeRes.newMinute)
        assertEquals(1, timeRes.dayAdvanced)

        val stateAfter = storyDao.getState(campId)!!
        assertEquals(2, stateAfter.day)
        assertEquals(1, stateAfter.clockValue) // clockValue incremented by 1 day!
    }

    @Test
    fun testClockNeverAdvancesPastClockMax() = runBlocking {
        val campId = "camp_clock_max"
        seedEscapeClockCampaign(campId)

        // Set clock near max: 11 of 12
        val state = storyDao.getState(campId)!!.copy(clockValue = 11, clockMax = 12)
        storyDao.saveState(state)

        // Tick by 5: should clamp at exactly 12, never 16
        repo.tickWorldClock(campId, ticks = 5)
        val stateAfter = storyDao.getState(campId)!!
        assertEquals("Clock value must be capped at clockMax", 12, stateAfter.clockValue)

        // Tick further: remains 12
        repo.tickWorldClock(campId, ticks = 3)
        val stateAfterFurther = storyDao.getState(campId)!!
        assertEquals("Clock value must remain capped at clockMax", 12, stateAfterFurther.clockValue)
    }

    @Test
    fun testSafeClockIndicatorFormatAndDmSecretSanitization() = runBlocking {
        val campId = "camp_safe_indicator"
        seedEscapeClockCampaign(campId)

        // At turn 0: stage 1 of 4
        val indicator = repo.getPlayerSafeClockIndicator(campId)
        assertNotNull(indicator)
        assertEquals("Stage 1 of 4 — Stage 1: Distant alarms", indicator)

        // Build StoryBlock: ensure safe clock indicator is present and contains no DM secrets
        val storyBlock = repo.buildStoryBlock(campId)
        assertTrue(storyBlock.contains("Clock: Stage 1 of 4 — Stage 1: Distant alarms"))
        assertFalse("StoryBlock must never leak DM secrets", storyBlock.contains("DM only"))
        assertFalse("StoryBlock must not leak future wave enemies", storyBlock.contains("brute joins the assault"))

        // Tick to stage 2: indicator updates to Stage 2 of 4
        repo.tickWorldClock(campId, ticks = 3)
        val indicatorStage2 = repo.getPlayerSafeClockIndicator(campId)
        assertNotNull(indicatorStage2)
        assertEquals("Stage 2 of 4 — Stage 2: Breached lower gates", indicatorStage2)
    }

    @Test
    fun testPresetMappingCorrectness() = runBlocking {
        // Escape preset
        val escapeKnobs = CampaignKnobs(drive = "threat clock", clockUnit = "turns")
        assertEquals("threat clock", escapeKnobs.drive)
        assertEquals("turns", escapeKnobs.clockUnit)

        // Open world preset
        val openKnobs = CampaignKnobs(drive = "job board", clockUnit = "days")
        assertEquals("days", openKnobs.clockUnit)

        // Mystery preset
        val mysteryKnobs = CampaignKnobs(drive = "hidden answer", clockUnit = "none")
        assertEquals("none", mysteryKnobs.clockUnit)
    }
}
