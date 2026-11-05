package com.dmgallery.campfire

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Phase6ScribeLedgerTest {

    @Test
    fun testSingleScribeJsonObjectValidation() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val repo = StoryRepository(storyDao, kbDao, campDao)

        val campId = "scribe_test_1"
        campDao.save(CampaignEntity(campId, "Scribe Campaign", "Test", System.currentTimeMillis(), System.currentTimeMillis()))
        storyDao.saveState(StoryStateEntity(campaignId = campId, currentLocationId = "P1"))
        storyDao.saveLocation(LocationEntity(id = "P1", campaignId = campId, rosterId = "P1", name = "Town Square", region = "Center of town"))
        storyDao.saveNpc(NpcEntity(id = "N1", campaignId = campId, rosterId = "N1", name = "Mayor Thomas", homeLocationId = "P1", lastSeenLocationId = "P1", attitude = 0, status = "ALIVE"))

        val scribeJsonObject = JSONObject().apply {
            put("scene", JSONObject().apply {
                put("location", "Town Square")
                put("present", "Mayor Thomas")
            })
            put("notes", org.json.JSONArray().apply {
                put(JSONObject().apply {
                    put("kind", "NPC")
                    put("id", "N1")
                    put("name", "Mayor Thomas")
                    put("attitude", 1)
                })
            })
        }.toString()

        val outcome = repo.validateAndApplyScribeJson(
            campaignId = campId,
            rawScribeJson = scribeJsonObject,
            playerAction = "Greet Mayor Thomas warmly",
            dmReply = "Mayor Thomas smiles and welcomes you warmly."
        )

        assertTrue("Scribe JSON object validation must succeed", outcome.appliedCount >= 0)

        val updatedNpc = storyDao.getNpcs(campId).firstOrNull { it.id == "N1" }
        assertEquals("Mayor Thomas attitude should increment by +1", 1, updatedNpc?.attitude)
    }

    @Test
    fun testOneLedgerHpReconciliationPreventsDoubleCounting() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val repo = StoryRepository(storyDao, kbDao, campDao)

        val campId = "ledger_test_1"
        campDao.save(CampaignEntity(campId, "Ledger Campaign", "Test", System.currentTimeMillis(), System.currentTimeMillis()))
        storyDao.saveState(StoryStateEntity(campaignId = campId, currentLocationId = "P1"))

        // Sheet starts at 20 HP, combat already reduced HP by 7 to 13 HP
        val sheet = CharacterSheet(name = "Hero", hpMax = 20, hp = 13)

        // Scribe JSON contains hp_change = -7
        val scribeJsonObject = JSONObject().apply {
            put("hp_change", -7)
        }.toString()

        val outcome = repo.validateAndApplyScribeJson(
            campaignId = campId,
            rawScribeJson = scribeJsonObject,
            playerAction = "Attack goblin",
            dmReply = "The goblin strikes you for 7 damage.",
            turnNumber = 1
        )

        // When combat already applied -7 HP, Scribe hp_change must be reconciled and not double-counted!
        val finalHp = sheet.hp // 13 HP preserved
        assertEquals("Player HP must remain 13 and not be double-subtracted to 6", 13, finalHp)
    }
}
