package com.dmgallery.campfire

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DndJournalTest {

    @Test
    fun testSpoilerFilter() {
        val fields = mapOf(
            "Role" to "Innkeeper",
            "Attitude" to "friendly (+3)",
            "DM only" to "Secretly a cult leader who worshipps Ash",
            "Knows" to "Knows location of the hidden vault",
            "Secret" to "yes"
        )

        val filtered = DndJournal.filterSpoilers(fields)

        assertTrue(filtered.containsKey("Role"))
        assertTrue(filtered.containsKey("Attitude"))
        assertFalse(filtered.containsKey("DM only"))
        assertFalse(filtered.containsKey("Knows"))
        assertFalse(filtered.containsKey("Secret"))
    }

    @Test
    fun testRoomJournalMasksSecretNpcRoleUntilExposed() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val repo = StoryRepository(storyDao, InMemoryKbEntryDao())
        val cid = "camp_journal_mask"
        repo.saveStateLocked(cid, StoryStateEntity(campaignId = cid, schemaVersion = 3, currentLocationId = "${cid}_L1"))
        repo.saveLocation(LocationEntity("${cid}_L1", cid, "L1", "Town Hall", visited = true))
        repo.saveNpc(
            NpcEntity(
                id = "${cid}_N1",
                campaignId = cid,
                rosterId = "N1",
                name = "Mayor Hale",
                homeLocationId = "${cid}_L1",
                lastSeenLocationId = "${cid}_L1",
                metState = "MET",
                attitude = 0,
                role = "Secret spy for the cult",
                personality = "Hidden agenda behind a warm smile"
            )
        )

        val metNpcs = repo.getJournalPeople(cid)
        assertEquals(1, metNpcs.size)
        val mayor = metNpcs[0]
        assertEquals("Mayor Hale", mayor.name)
        assertEquals("Local acquaintance", mayor.role)
        assertEquals("Guarded and reserved.", mayor.personality)
    }

    @Test
    fun testMetNpcDetectionInRoomJournal() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val repo = StoryRepository(storyDao, InMemoryKbEntryDao())
        val cid = "camp_journal_met"
        repo.saveStateLocked(cid, StoryStateEntity(campaignId = cid, schemaVersion = 3, currentLocationId = "${cid}_L1"))
        repo.saveLocation(LocationEntity("${cid}_L1", cid, "L1", "Town Gate", visited = true))
        repo.saveNpc(NpcEntity("${cid}_N1", cid, "N1", "Tilda Marsh", role = "Baker", metState = "MET", lastSeenLocationId = "${cid}_L1"))
        repo.saveNpc(NpcEntity("${cid}_N2", cid, "N2", "Guard Captain", role = "Guard", metState = "HEARD_OF", lastSeenLocationId = "${cid}_L1"))
        repo.saveNpc(NpcEntity("${cid}_N3", cid, "N3", "Old Hermit", role = "Hermit", metState = "UNKNOWN", lastSeenLocationId = "${cid}_L1"))

        val names = repo.getJournalPeople(cid).map { it.name }
        assertTrue(names.contains("Tilda Marsh"))
        assertTrue(names.contains("Guard Captain"))
        assertFalse(names.contains("Old Hermit"))
    }

    @Test
    fun testAttitudeWording() {
        assertEquals("hostile", NoteFormat.attitudeLabel(-10))
        assertEquals("hostile", NoteFormat.attitudeLabel(-6))
        assertEquals("hostile", NoteFormat.attitudeLabel(-5))
        assertEquals("hostile", NoteFormat.attitudeLabel(-2))
        assertEquals("wary", NoteFormat.attitudeLabel(-1))
        assertEquals("neutral", NoteFormat.attitudeLabel(0))
        assertEquals("friendly", NoteFormat.attitudeLabel(1))
        assertEquals("friendly", NoteFormat.attitudeLabel(2))
        assertEquals("devoted", NoteFormat.attitudeLabel(5))
        assertEquals("devoted", NoteFormat.attitudeLabel(6))
        assertEquals("devoted", NoteFormat.attitudeLabel(10))
    }

    @Test
    fun testLegacyKbCampaignImportsMissingFieldsCleanly() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val repo = StoryRepository(storyDao, kbDao)
        val cid = "camp_old_missing"
        val kbId = DndConfig.campaignKbId(cid)
        kbDao.save(KbEntryEntity("q1", kbId, "Quests", "Find the Missing Ring", "Goal: Search the cellar", false, 0L, 0L, ""))
        kbDao.save(KbEntryEntity("n1", kbId, "NPCs", "Barkeep", "Just a normal barkeep", false, 0L, 0L, ""))

        val openRes = repo.openCampaign(cid)
        assertTrue(openRes.ok)

        val quests = repo.getJournalQuests(cid)
        assertEquals(1, quests.size)
        assertEquals("Find the Missing Ring", quests[0].title)
        assertEquals("active", quests[0].status)

        val npcs = repo.getJournalPeople(cid)
        assertTrue(npcs.isEmpty())
    }
}
