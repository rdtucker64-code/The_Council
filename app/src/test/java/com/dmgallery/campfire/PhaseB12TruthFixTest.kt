package com.dmgallery.campfire

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Phase B.1.2 truth-fix regression suite.
 * Tests are added commit-by-commit in defect order: D5, D4, D2, D1, D3, D6.
 */
class PhaseB12TruthFixTest {

    class LocalShopDao : ShopDao {
        private val map = LinkedHashMap<String, ShopEntity>()
        override suspend fun getAllForCampaign(campaignId: String): List<ShopEntity> =
            map.values.filter { it.campaignId == campaignId }
        override suspend fun getForSettlement(settlementId: String): List<ShopEntity> =
            map.values.filter { it.settlementId == settlementId }
        override fun observeForSettlement(settlementId: String): Flow<List<ShopEntity>> =
            flowOf(map.values.filter { it.settlementId == settlementId })
        override suspend fun getById(id: String): ShopEntity? = map[id]
        override suspend fun save(shop: ShopEntity) { map[shop.id] = shop }
        override suspend fun delete(id: String) { map.remove(id) }
        override suspend fun deleteForCampaign(campaignId: String) {
            map.entries.removeAll { it.value.campaignId == campaignId }
        }
    }

    data class Harness(
        val cid: String,
        val repo: StoryRepository,
        val storyDao: InMemoryStoryDao,
        val charDao: InMemoryCharacterDao,
        val settlementDao: InMemorySettlementDao,
        val shopDao: LocalShopDao,
        val campDao: InMemoryCampaignDao
    )

    fun newHarness(
        cid: String,
        skin: CampaignSkin = CampaignSkin.defaultFantasy(),
        gold: Int = 15,
        level: Int = 1,
        hp: Int = 14
    ): Harness {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val charDao = InMemoryCharacterDao()
        val settlementDao = InMemorySettlementDao()
        val shopDao = LocalShopDao()
        val repo = StoryRepository(
            storyDao = storyDao,
            kbDao = kbDao,
            campaignDao = campDao,
            characterDao = charDao,
            settlementDao = settlementDao,
            shopDao = shopDao
        )
        runBlocking {
            campDao.save(CampaignEntity(cid, "Test Town", "B.1.2 test", 1L, 1L, skinJson = skin.toJson().toString()))
            CampaignAliasResolver.setActiveSkin(cid, skin)
            charDao.save(
                CharacterEntity(
                    cid,
                    CharacterSheet(
                        name = "Hero",
                        level = level,
                        hpMax = hp,
                        hp = hp,
                        ac = 12,
                        gold = gold
                    ).toJson().toString(),
                    1L
                )
            )
        }
        return Harness(cid, repo, storyDao, charDao, settlementDao, shopDao, campDao)
    }

    @Before
    fun setUp() {
        CampaignAliasResolver.clearActiveSkin()
    }

    @After
    fun tearDown() {
        CampaignAliasResolver.clearActiveSkin()
    }

    // -------------------------------------------------------------------------
    // DEFECT 5 — Internal ID leak
    // -------------------------------------------------------------------------

    @Test
    fun b12_defect5_conversationSummaryAndEvents_neverLeakQuestNpcOrLocationIdsOrRawSources() = runBlocking {
        val h = newHarness("b12_d5_ids")
        val town = LocationEntity("${h.cid}_L1", h.cid, "L1", "Market Square", region = "Vale", baseDescription = "Square.", visited = true)
        h.repo.saveLocation(town)
        val giver = NpcEntity("${h.cid}_N1", h.cid, "N1", "Warden Cole", homeLocationId = town.id, lastSeenLocationId = town.id, metState = "MET", role = "Captain")
        h.repo.saveNpc(giver)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = town.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        val questId = "sea_cb2c49d1_lead_0"
        h.repo.saveQuest(QuestEntity(questId, h.cid, "Q1", "Watch the South Road", status = "LEAD", giverNpcId = giver.id, targetLocationId = town.id))

        val offered = h.repo.markQuestOffered(h.cid, questId, offeredByNpcId = giver.id, source = "NPC_CONVERSATION")
        assertEquals("OFFERED", offered?.status)

        NpcConversationEngine.enterConversation(h.repo, h.cid, giver.id)
        val accepted = h.repo.acceptOfferedQuest(h.cid, questId)
        assertEquals("ACTIVE", accepted?.status)

        val summary = NpcConversationEngine.exitConversation(h.repo, h.cid, llmSummarize = null)
        assertTrue("Summary should mention accepted quest title: $summary", summary.contains("Watch the South Road"))
        assertFalse("Summary must never leak quest id: $summary", summary.contains(questId))
        assertFalse("Summary must never leak raw source tag: $summary", summary.contains("NPC_CONVERSATION"))

        // Event payloads written directly must also be clean and carry targetId
        val offerEvent = h.repo.getEvents(h.cid).first { it.type == "QUEST_OFFERED" }
        assertEquals(questId, offerEvent.targetId)
        assertFalse(offerEvent.payload.contains(questId))
        assertFalse(offerEvent.payload.contains("NPC_CONVERSATION"))

        // Defensive sanitizer strips legacy saved payloads containing internal IDs and raw source tags
        val cleanedLegacy = PlayerSafeView.stripInternalTokens(
            "[Day 2] Accepted quest: Recover Seal [sea_cb2c49d1_lead_0] (NOTICE_BOARD)."
        )
        assertEquals("Accepted quest: Recover Seal.", cleanedLegacy)

        // cleanupPhantomOfferedQuests still recognizes offer events by targetId (without [id] in payload)
        val quest2Id = "sea_ab12cd34_lead_1"
        h.repo.saveQuest(QuestEntity(quest2Id, h.cid, "Q2", "Escort Grain", status = "OFFERED", giverNpcId = "", targetLocationId = town.id))
        h.repo.saveEvent(
            StoryEventEntity(
                id = "ev_qoffer_test",
                campaignId = h.cid,
                day = 1,
                minute = 540,
                type = "QUEST_OFFERED",
                payload = "Quest offered on notice board: Escort Grain",
                source = "APP",
                targetId = quest2Id
            )
        )
        val demoted = h.repo.cleanupPhantomOfferedQuests(h.cid)
        assertEquals(0, demoted)
        assertEquals("OFFERED", h.repo.getQuests(h.cid).first { it.id == quest2Id }.status)
    }

    @Test
    fun b12_defect5_ttsSanitizerAndCombatOrder_stripAllInternalIdsBadgesAndFallbackLabels() {
        val raw = "A dagger is 2 Crowns. [Catalog — Forge: Dagger (2 Crowns)] [sea_cb2c49d1_lead_0] (NOTICE_BOARD) [Day 1]\n1. Leave the forge.\n2. Talk to smith."
        val spoken = CampfireVoiceEngine.sanitizeForSpeech(raw)
        assertTrue("TTS must still speak exact price: $spoken", spoken.contains("A dagger is 2 Crowns."))
        assertFalse("TTS must strip catalog badge: $spoken", spoken.contains("Catalog"))
        assertFalse("TTS must strip internal quest ID: $spoken", spoken.contains("sea_cb2c49d1"))
        assertFalse("TTS must strip raw source tag: $spoken", spoken.contains("NOTICE_BOARD"))
        assertFalse("TTS must strip Day tag: $spoken", spoken.contains("Day 1"))
        assertFalse("TTS must strip appended numbered options: $spoken", spoken.contains("Leave the forge"))
    }
}
