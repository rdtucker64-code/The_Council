package com.dmgallery.campfire

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Regression tests for the D&D state-integrity fixes: one source of truth for time, story rows,
 * the world clock, and table-owned fields edited by hand in the KB editor.
 */
class Part7StateIntegrityTest {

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
        CampaignAliasResolver.clearActiveSkin()
    }

    private suspend fun seedClockCampaign(id: String): String {
        val flags = JSONObject()
            .put(
                "stages",
                JSONArray()
                    .put("Stage 1: Distant alarms")
                    .put("Stage 2: Lower gates breached")
                    .put("Stage 3: Courtyard overrun")
                    .put("Stage 4: Roof extraction")
            )
            .put("turnsPerStage", 3)
            .put("waveEnemy", "Goblin Skirmisher x2")
            .toString()

        storyDao.saveState(
            StoryStateEntity(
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
        )
        storyDao.saveLocation(
            LocationEntity(
                id = "${id}_L1",
                campaignId = id,
                rosterId = "L1",
                name = "Stairwell B",
                visited = true
            )
        )

        val kbId = DndConfig.campaignKbId(id)
        KbNotes.saveFromData(
            dao = kbDao,
            kbId = kbId,
            id = "${id}_escape",
            noteData = NoteData(
                "LORE",
                "Escape State",
                linkedMapOf(
                    "Clock" to "Stage 1: Distant alarms; Stage 2: Lower gates breached; Stage 3: Courtyard overrun; Stage 4: Roof extraction",
                    "Turns per stage" to "3",
                    "Turn counter" to "0",
                    "Current stage" to "Stage 1: Distant alarms"
                )
            ),
            pinned = true,
            topic = "DM Only: Story"
        )
        return kbId
    }

    @Test
    fun turnTickAdvancesClockExactlyOnceAndMirrorsNote() = runBlocking {
        val camp = "camp_fix1_turns"
        val kbId = seedClockCampaign(camp)

        val first = repo.advanceTime(camp, reason = "exploration")
        assertEquals("exploration turn costs 5 minutes", 5, first.deltaMinutes)
        assertEquals(485, storyDao.getState(camp)!!.minuteOfDay)
        assertEquals("one turn == one clock tick", 1, storyDao.getState(camp)!!.clockValue)

        // A second turn must build on the persisted clock, not restart it and not double-tick.
        repo.advanceTime(camp, reason = "exploration")
        val state = storyDao.getState(camp)!!
        assertEquals(490, state.minuteOfDay)
        assertEquals(2, state.clockValue)
        assertFalse("stage must not advance before turnsPerStage", state.worldStage.contains("Lower gates"))

        val escapeNote = kbDao.getById("${camp}_escape", kbId)!!
        assertTrue(
            "Escape State note mirrors the single clock authority",
            escapeNote.content.contains("Turn counter: 2")
        )
    }

    @Test
    fun clearStoryDataRemovesEveryStoryRowAndImportCache() = runBlocking {
        val camp = "camp_fix2_clear"
        seedClockCampaign(camp)
        storyDao.saveNpc(
            NpcEntity(
                id = "${camp}_N1",
                campaignId = camp,
                rosterId = "N1",
                name = "Mira",
                metState = "MET",
                attitude = 0,
                status = "ALIVE"
            )
        )

        // Prime the in-memory import cache.
        repo.ensureImported(camp)
        assertTrue(storyDao.getLocations(camp).isNotEmpty())

        repo.clearStoryData(camp)

        assertNull("story_state cleared", storyDao.getState(camp))
        assertTrue("locations cleared", storyDao.getLocations(camp).isEmpty())
        assertTrue("npcs cleared", storyDao.getNpcs(camp).isEmpty())
        assertTrue("quest steps cleared", storyDao.getQuestSteps(camp).isEmpty())
    }

    @Test
    fun rollAttitudePenaltySurvivesSyncMirror() = runBlocking {
        val camp = "camp_fix4_attitude"
        val kbId = seedNpcCampaign(camp, "Mira", "neutral (0)")

        val change = repo.updateNpcAttitude(camp, "Mira", -3)
        assertEquals(0 to -3, change)
        assertEquals(-3, storyDao.getNpcs(camp).first().attitude)

        // Mirror twice: the note must never push a stale attitude back over the table.
        repo.syncMirror(camp)
        repo.syncMirror(camp)

        assertEquals(-3, storyDao.getNpcs(camp).first().attitude)
        assertTrue(
            "note reflects the table attitude",
            kbDao.getById("${camp}_npc", kbId)!!.content.contains("-3")
        )
    }

    @Test
    fun manualKbEditWritesThroughToTables() = runBlocking {
        val camp = "camp_fix4_manual"
        val kbId = seedNpcCampaign(camp, "Mira", "neutral (0)")

        val saved = KbNotes.saveFromText(
            dao = kbDao,
            kbId = kbId,
            id = "${camp}_npc",
            kind = "NPC",
            title = "Mira",
            content = "Attitude: hostile (-5)\nMet: yes\nFound at: Market"
        )
        repo.syncManualNoteToTables(camp, saved.id)

        val npc = storyDao.getNpcs(camp).first()
        assertEquals("manual attitude edit reaches the npc table", -5, npc.attitude)
        assertEquals("manual Met edit reaches the npc table", "MET", npc.metState)
    }

    private suspend fun seedNpcCampaign(camp: String, npcName: String, attitude: String): String {
        storyDao.saveState(
            StoryStateEntity(
                campaignId = camp,
                schemaVersion = 1,
                day = 1,
                minuteOfDay = 480,
                currentLocationId = "${camp}_L1",
                clockUnit = "none",
                clockValue = 0,
                clockMax = 0,
                flags = "{}",
                legacyMode = false
            )
        )
        storyDao.saveLocation(
            LocationEntity(
                id = "${camp}_L1",
                campaignId = camp,
                rosterId = "L1",
                name = "Market",
                visited = true
            )
        )

        val kbId = DndConfig.campaignKbId(camp)
        val noteId = "${camp}_npc"
        KbNotes.saveFromData(
            dao = kbDao,
            kbId = kbId,
            id = noteId,
            noteData = NoteData(
                "NPC",
                npcName,
                linkedMapOf("Attitude" to attitude, "Found at" to "Market")
            ),
            topic = "NPCs"
        )
        storyDao.saveNpc(
            NpcEntity(
                id = "${camp}_N1",
                campaignId = camp,
                rosterId = "N1",
                name = npcName,
                kbEntryId = noteId,
                lastSeenLocationId = "${camp}_L1",
                metState = "UNKNOWN",
                attitude = 0,
                status = "ALIVE"
            )
        )
        return kbId
    }
}
