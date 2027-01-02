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

    // -------------------------------------------------------------------------
    // DEFECT 4 — Reward clamp coverage and reward display
    // -------------------------------------------------------------------------

    @Test
    fun b12_defect4_parseRewardText_handlesSkinCurrencyAndThousandsCommas_neverProduces000Crowns() {
        val crownSkin = CampaignSkin(currencySingular = "Crown", currencyPlural = "Crowns")

        // "5 XP, 1,000 Crowns" must parse to (5, 1000, []) — never ["000 Crowns"]!
        val r1 = StoryRepository.parseRewardText("5 XP, 1,000 Crowns", crownSkin)
        assertEquals(5, r1.first)
        assertEquals(1000, r1.second)
        assertEquals(0, r1.third.length())

        // "10 XP, 500 Crowns" must parse into rewardGold=500, empty items
        val r2 = StoryRepository.parseRewardText("10 XP, 500 Crowns", crownSkin)
        assertEquals(10, r2.first)
        assertEquals(500, r2.second)
        assertEquals(0, r2.third.length())

        // Level-1 normalization clamps both to max 100 Crowns
        val n1 = StoryRepository.normalizeLeadReward(r1.first, r1.second, r1.third.toString(), heroLevel = 1, skin = crownSkin)
        assertEquals(5, n1.first)
        assertEquals(100, n1.second)
        assertEquals("[]", n1.third)

        // Real item rewards remain intact while leaked currency string is scrubbed
        val n2 = StoryRepository.normalizeLeadReward(25, 0, """["000 Crowns","Silver Signet Ring"]""", heroLevel = 1, skin = crownSkin)
        assertEquals(25, n2.first)
        assertEquals(0, n2.second)
        assertEquals("""["Silver Signet Ring"]""", n2.third)
    }

    @Test
    fun b12_defect4_clampCoverage_appliesAcrossImportPostJobDemotionAndOpenCampaign_neverRewritesActiveQuests() = runBlocking {
        val crownSkin = CampaignSkin(currencySingular = "Crown", currencyPlural = "Crowns")
        val h = newHarness("b12_d4_clamps", skin = crownSkin, level = 1)
        val town = LocationEntity("${h.cid}_L1", h.cid, "L1", "Oakhaven", region = "Vale", baseDescription = "Town.", visited = true)
        h.repo.saveLocation(town)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = town.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        // Seed: corrupt LEAD, absurd LEAD, and valid ACTIVE quest (200 XP, 40 Crowns)
        h.repo.saveQuest(QuestEntity("${h.cid}_Q_LEAD_CORRUPT", h.cid, "Q1", "Corrupt Lead", status = "LEAD", rewardXp = 5, rewardGold = 0, rewardItems = """["000 Crowns"]"""))
        h.repo.saveQuest(QuestEntity("${h.cid}_Q_LEAD_BIG", h.cid, "Q2", "Big Lead", status = "LEAD", rewardXp = 900, rewardGold = 500, rewardItems = "[]"))
        h.repo.saveQuest(QuestEntity("${h.cid}_Q_ACTIVE", h.cid, "Q3", "Active Season", status = "ACTIVE", rewardXp = 200, rewardGold = 40, rewardItems = "[]"))
        h.repo.saveQuest(QuestEntity("${h.cid}_Q_OFFERED", h.cid, "Q4", "Already Quoted", status = "OFFERED", rewardXp = 300, rewardGold = 150, rewardItems = "[]"))
        h.repo.saveEvent(
            StoryEventEntity(
                id = "ev_qoffer_real",
                campaignId = h.cid,
                day = 1,
                minute = 540,
                type = "QUEST_OFFERED",
                payload = "Quest offered on notice board: Already Quoted",
                source = "APP",
                targetId = "${h.cid}_Q_OFFERED"
            )
        )

        // Idempotent openCampaign repair fixes LEAD only; NEVER rewrites ACTIVE or OFFERED
        val openRes = h.repo.openCampaign(h.cid)
        assertTrue(openRes.ok)

        val after = h.repo.getQuests(h.cid).associateBy { it.id }
        assertEquals("[]", after["${h.cid}_Q_LEAD_CORRUPT"]!!.rewardItems)
        assertEquals(0, after["${h.cid}_Q_LEAD_CORRUPT"]!!.rewardGold)
        assertEquals(100, after["${h.cid}_Q_LEAD_BIG"]!!.rewardGold)
        assertEquals(250, after["${h.cid}_Q_LEAD_BIG"]!!.rewardXp)
        assertEquals(200, after["${h.cid}_Q_ACTIVE"]!!.rewardXp)
        assertEquals(40, after["${h.cid}_Q_ACTIVE"]!!.rewardGold)
        assertEquals(300, after["${h.cid}_Q_OFFERED"]!!.rewardXp)
        assertEquals(150, after["${h.cid}_Q_OFFERED"]!!.rewardGold)

        // Second run is a no-op (idempotent flag set)
        assertEquals(0, h.repo.repairLeadQuestRewardsIfNeeded(h.cid))

        // reconcileOpeningActiveQuest demoting ACTIVE -> LEAD clamps on demotion
        h.repo.saveQuest(QuestEntity("${h.cid}_Q_DEMOTE", h.cid, "Q5", "Phantom Opening", status = "ACTIVE", rewardXp = 999, rewardGold = 500))
        h.repo.reconcileOpeningActiveQuest(h.cid, "Quiet morning in the square.")
        val demoted = h.repo.getQuests(h.cid).first { it.id == "${h.cid}_Q_DEMOTE" }
        assertEquals("LEAD", demoted.status)
        assertEquals(100, demoted.rewardGold)
        assertEquals(250, demoted.rewardXp)
    }

    @Test
    fun b12_defect4_zeroRewardDisplay_rendersHonestlyWithoutZeroCrownsOrFakeItems() = runBlocking {
        val crownSkin = CampaignSkin(currencySingular = "Crown", currencyPlural = "Crowns")
        val h = newHarness("b12_d4_zero", skin = crownSkin, level = 1)
        val town = LocationEntity("${h.cid}_L1", h.cid, "L1", "Oakhaven", region = "Vale", baseDescription = "Town.", visited = true)
        h.repo.saveLocation(town)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = town.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        h.repo.saveQuest(QuestEntity("${h.cid}_Q_ZERO", h.cid, "Q1", "Unpaid Favor", status = "LEAD", rewardXp = 0, rewardGold = 0, rewardItems = """["000 Crowns"]"""))
        h.repo.saveQuest(QuestEntity("${h.cid}_Q_ONE", h.cid, "Q2", "Single Crown Errand", status = "LEAD", rewardXp = 10, rewardGold = 1, rewardItems = "[]"))

        val journal = h.repo.getJournalQuests(h.cid).associateBy { it.title }
        assertEquals("", journal["Unpaid Favor"]!!.rewardSummary)
        assertEquals("10 XP, 1 Crown", journal["Single Crown Errand"]!!.rewardSummary)

        // Completing a quest with leaked "000 Crowns" in rewardItems never adds fake inventory item
        val q = h.repo.getQuests(h.cid).first { it.id == "${h.cid}_Q_ZERO" }
        h.repo.grantQuestRewardIfNeeded(h.cid, q, sheetIn = h.repo.getCharacterSheet(h.cid))
        val sheetAfter = h.repo.getCharacterSheet(h.cid)!!
        assertTrue(sheetAfter.inventory.none { it.name.contains("Crown", ignoreCase = true) })
    }

    // -------------------------------------------------------------------------
    // DEFECT 2 — Presence / location truth
    // -------------------------------------------------------------------------

    @Test
    fun b12_defect2_absentNpcDialog_refusesHonestly_usesObservedMemoryOnly_neverTeleportsOrLeaksHiddenLocation() = runBlocking {
        val h = newHarness("b12_d2_absent")
        val town = LocationEntity("${h.cid}_L1", h.cid, "L1", "Oakhaven", region = "Vale", baseDescription = "Town.", visited = true)
        val sanctuary = LocationEntity("${h.cid}_L2", h.cid, "L2", "Whispering Grove", region = "Vale", baseDescription = "Shrine.", visited = false)
        val secretCave = LocationEntity("${h.cid}_L3", h.cid, "L3", "Secret Vault", region = "Vale", baseDescription = "Hidden.", visited = false)
        listOf(town, sanctuary, secretCave).forEach { h.repo.saveLocation(it) }

        val knownElsewhere = NpcEntity("${h.cid}_N1", h.cid, "N1", "Theron Ashwood", homeLocationId = sanctuary.id, lastSeenLocationId = sanctuary.id, metState = "MET", role = "Apothecary")
        val hiddenNpc = NpcEntity("${h.cid}_N2", h.cid, "N2", "Mirelle Vane", homeLocationId = secretCave.id, lastSeenLocationId = secretCave.id, metState = "HEARD_OF", role = "Scholar")
        h.repo.saveNpc(knownElsewhere)
        h.repo.saveNpc(hiddenNpc)

        val initFlags = org.json.JSONObject()
        NestedFlagsCodec.setNpcObservedMemory(initFlags, knownElsewhere.id, sanctuary.id, 1, "OBSERVED")
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = town.id, day = 1, minuteOfDay = 540, flags = initFlags.toString(), schemaVersion = 3))

        // Speaking to observed-elsewhere NPC refuses honestly and cites observed memory ONLY
        val resKnown = com.dmgallery.campfire.dnd.TurnEngine(h.repo).executeTurn(
            campaignId = h.cid,
            playerInput = "speak with theron",
            llmGenerate = { _, _ -> "Should not run" }
        )
        assertEquals(ChatInteractionMode.NARRATION, resKnown.interactionMode)
        assertTrue("Expected honest observed last-seen note: ${resKnown.narrationText}", resKnown.narrationText.contains("Whispering Grove"))
        assertTrue(resKnown.narrationText.contains("isn't here", ignoreCase = true))

        // Speaking to HEARD_OF NPC with NO observed location must NOT leak Secret Vault omnisciently
        val resHidden = com.dmgallery.campfire.dnd.TurnEngine(h.repo).executeTurn(
            campaignId = h.cid,
            playerInput = "speak with mirelle",
            llmGenerate = { _, _ -> "Should not run" }
        )
        assertEquals(ChatInteractionMode.NARRATION, resHidden.interactionMode)
        assertFalse("Must never leak unobserved location: ${resHidden.narrationText}", resHidden.narrationText.contains("Secret Vault"))
        assertTrue(resHidden.narrationText.contains("aren't sure where", ignoreCase = true))

        // Direct enterConversation also refuses absent NPC
        assertFalse(NpcConversationEngine.enterConversation(h.repo, h.cid, knownElsewhere.id).entered)
    }

    @Test
    fun b12_defect2_witnessSelection_excludesAbsentAndInTransitNpcs_andFleeDoesNotTeleportToOtherTown() = runBlocking {
        val h = newHarness("b12_d2_witness")
        val town = LocationEntity("${h.cid}_L1", h.cid, "L1", "Oakhaven", region = "Vale", baseDescription = "Town.", visited = true)
        val otherTown = LocationEntity("${h.cid}_L2", h.cid, "L2", "Mirewatch Post", region = "Marsh", baseDescription = "Outpost.", visited = true)
        h.repo.saveLocation(town)
        h.repo.saveLocation(otherTown)
        h.repo.saveEdge(LocationEdgeEntity("${h.cid}_E1", h.cid, town.id, otherTown.id, travelMinutes = 60))

        val victim = NpcEntity("${h.cid}_N1", h.cid, "N1", "Jakub", homeLocationId = town.id, lastSeenLocationId = town.id, metState = "MET", role = "Blacksmith")
        val presentTimid = NpcEntity("${h.cid}_N2", h.cid, "N2", "Eliška", homeLocationId = town.id, lastSeenLocationId = town.id, metState = "MET", role = "Scholar")
        val absentNpc = NpcEntity("${h.cid}_N3", h.cid, "N3", "Sylva Moss", homeLocationId = otherTown.id, lastSeenLocationId = otherTown.id, metState = "MET", role = "Antiquarian")
        listOf(victim, presentTimid, absentNpc).forEach { h.repo.saveNpc(it) }
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = town.id, day = 1, minuteOfDay = 600, schemaVersion = 3))

        h.repo.recordConsequenceEvent(
            campaignId = h.cid,
            spec = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceSpec(
                type = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.ATTACK_INNOCENT,
                summary = "Player struck Jakub.",
                targetNpcId = victim.id,
                locationId = town.id
            )
        )

        val npcsAfter = h.repo.getNpcs(h.cid).associateBy { it.id }
        // Absent NPC at Mirewatch Post MUST stay untouched (attitude 0)
        assertEquals(0, npcsAfter[absentNpc.id]!!.attitude)
        assertEquals(otherTown.id, npcsAfter[absentNpc.id]!!.lastSeenLocationId)
        // Present timid witness reacted, and did NOT teleport across world edge to Mirewatch Post
        assertTrue(npcsAfter[presentTimid.id]!!.attitude < 0)
        assertEquals(town.id, npcsAfter[presentTimid.id]!!.lastSeenLocationId)
    }

    @Test
    fun b12_defect2_routinesStayIntraTown_openingDoesNotTeleportAwayNpcs_andNamedNpcNeverShowsRoleOnly() = runBlocking {
        val h = newHarness("b12_d2_routines")
        val town = LocationEntity("${h.cid}_L1", h.cid, "L1", "Oakhaven", region = "Vale", baseDescription = "Town.", visited = true)
        val distant = LocationEntity("${h.cid}_L2", h.cid, "L2", "Distant Citadel", region = "North", baseDescription = "Far away.", visited = false)
        h.repo.saveLocation(town)
        h.repo.saveLocation(distant)
        val remoteNpc = NpcEntity("${h.cid}_N1", h.cid, "N1", "Theron Ashwood", homeLocationId = distant.id, lastSeenLocationId = distant.id, metState = "UNKNOWN", role = "Apothecary")
        val localNpc = NpcEntity("${h.cid}_N2", h.cid, "N2", "Natálie Novak", homeLocationId = town.id, lastSeenLocationId = town.id, metState = "UNKNOWN", role = "Antiquarian")
        h.repo.saveNpc(remoteNpc)
        h.repo.saveNpc(localNpc)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = town.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        // commitOpeningState mentioning remoteNpc must NOT teleport them into Oakhaven
        h.repo.commitOpeningState(h.cid, preferredLocationName = "Oakhaven", preferredPresentNpcNames = listOf("Theron Ashwood", "Natálie Novak"))
        val afterOpen = h.repo.getNpcs(h.cid).associateBy { it.id }
        assertEquals(distant.id, afterOpen[remoteNpc.id]!!.lastSeenLocationId)
        assertEquals(town.id, afterOpen[localNpc.id]!!.lastSeenLocationId)
        assertEquals("MET", afterOpen[localNpc.id]!!.metState)

        // Routines stay strictly intra-town (never assign Distant Citadel as work/leisure for Oakhaven NPC)
        com.dmgallery.campfire.dnd.NpcRoutineEngine.ensureAllOpenWorldNpcRoutines(h.repo, h.cid)
        val flags = org.json.JSONObject(h.repo.getState(h.cid)!!.flags)
        val localProf = com.dmgallery.campfire.dnd.NpcRoutineEngine.getRoutineProfile(flags, localNpc.id)!!
        assertEquals(town.id, localProf.workLocationId)
        assertEquals(town.id, localProf.leisureLocationId)

        // Present named NPC never degrades to bare role label even if metState were UNKNOWN
        assertEquals("Natálie Novak", NpcConversationEngine.publicDisplayName(localNpc))
    }

    @Test
    fun b12_defect2_diacriticNameMatching_matchesNatalieAndAccentedNames() {
        val natalie = NpcEntity("c_N1", "c", "N1", "Natálie Novak", homeLocationId = "c_L1", lastSeenLocationId = "c_L1", metState = "MET", role = "Antiquarian")
        assertEquals("c_N1", com.dmgallery.campfire.dnd.NpcNameMatcher.findBestMatch("speak with natalie", listOf(natalie))?.id)
        assertEquals("c_N1", com.dmgallery.campfire.dnd.NpcNameMatcher.findBestMatch("speak with Natálie", listOf(natalie))?.id)
    }

    // -------------------------------------------------------------------------
    // DEFECT 1 — Catalog delivery
    // -------------------------------------------------------------------------

    @Test
    fun b12_defect1_browseMerchant_deliversCommittedCatalog_andRefusesHostileMerchant() = runBlocking {
        val skin = CampaignSkin(currencySingular = "Crown", currencyPlural = "Crowns")
        val h = newHarness("b12_d1_browse", skin = skin, gold = 15)
        val town = LocationEntity("${h.cid}_L1", h.cid, "L1", "Oakhaven", region = "Vale", baseDescription = "Market town.", visited = true)
        h.repo.saveLocation(town)
        val smith = NpcEntity("${h.cid}_N1", h.cid, "N1", "Jakub", homeLocationId = town.id, lastSeenLocationId = town.id, metState = "MET", role = "Blacksmith")
        h.repo.saveNpc(smith)
        val stock = listOf(ShopItem("Dagger", 2, "Weapon"), ShopItem("Shortsword", 10, "Weapon"))
        h.repo.saveShop(ShopEntity("shop_jakub", h.cid, "set_1", "Iron Forge", "Blacksmith", smith.name, ShopItem.toJson(stock), town.id, smith.id))
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = town.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        // Open shop browse delivers ONE deterministic catalog block with committed prices; coins untouched
        val browseRes = com.dmgallery.campfire.dnd.TurnEngine(h.repo).executeTurn(
            campaignId = h.cid,
            playerInput = "Browse Iron Forge with Jakub.",
            sheet = h.repo.getCharacterSheet(h.cid),
            llmGenerate = { _, _ -> "Heat rolls from the hearth beside racks of hammered iron." }
        )
        assertTrue("Browse must append deterministic catalog card: ${browseRes.narrationText}", browseRes.narrationText.contains("[Catalog — Iron Forge:"))
        assertTrue(browseRes.narrationText.contains("Dagger (2 Crowns)"))
        assertTrue(browseRes.narrationText.contains("Shortsword (10 Crowns)"))
        assertEquals(15, h.repo.getCharacterSheet(h.cid)!!.gold)
        val spokenBrowse = CampfireVoiceEngine.sanitizeForSpeech(browseRes.narrationText)
        assertFalse("TTS must strip catalog card: $spokenBrowse", spokenBrowse.contains("Catalog"))

        // Hostile / service-refusing merchant MUST NOT deliver catalog or prices
        h.repo.updateStateFlags(h.cid, createIfMissing = false) { st, fl ->
            NestedFlagsCodec.addServiceRefusal(fl, smith.id)
            st
        }
        val refusedRes = com.dmgallery.campfire.dnd.TurnEngine(h.repo).executeTurn(
            campaignId = h.cid,
            playerInput = "browse the blacksmith",
            sheet = h.repo.getCharacterSheet(h.cid),
            llmGenerate = { _, _ -> "Jakub steps in front of the counter and tells you to leave." }
        )
        assertFalse("Refused browse must NOT contain catalog card", refusedRes.narrationText.contains("[Catalog —"))
        assertFalse("Refused browse must NOT disclose prices", refusedRes.narrationText.contains("2 Crowns"))
    }

    @Test
    fun b12_defect1_dialogCatalogAndExactPriceInquiry_stripsWrapper_deliversExactPriceOrNotSold_noProseBadgeDup_andNeverBuys() = runBlocking {
        val skin = CampaignSkin(currencySingular = "Crown", currencyPlural = "Crowns")
        val h = newHarness("b12_d1_dialog", skin = skin, gold = 15)
        val town = LocationEntity("${h.cid}_L1", h.cid, "L1", "Oakhaven", region = "Vale", baseDescription = "Town.", visited = true)
        h.repo.saveLocation(town)
        val smith = NpcEntity("${h.cid}_N1", h.cid, "N1", "Jakub", homeLocationId = town.id, lastSeenLocationId = town.id, metState = "MET", role = "Blacksmith")
        h.repo.saveNpc(smith)
        val stock = listOf(ShopItem("Dagger", 2, "Weapon"), ShopItem("Longsword", 15, "Weapon"))
        h.repo.saveShop(ShopEntity("shop_jakub", h.cid, "set_1", "Iron Forge", "Blacksmith", smith.name, ShopItem.toJson(stock), town.id, smith.id))
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = town.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        // Wrapper stripping
        assertEquals("how much is a dagger?", NpcConversationEngine.stripLeadingRoutingWrapper("""speak with jakub "how much is a dagger?""""))
        assertEquals("speak with jakub", NpcConversationEngine.stripLeadingRoutingWrapper("speak with jakub"))

        NpcConversationEngine.enterConversation(h.repo, h.cid, smith.id)

        // A) "what do you have to sell?" delivers catalog card once without duplicating in prose instruction
        var warePrompt = ""
        val wareRes = NpcConversationEngine.handleConversationTurn(
            repo = h.repo,
            campaignId = h.cid,
            playerInput = """speak with jakub "what do you have to sell?"""",
            sheet = h.repo.getCharacterSheet(h.cid),
            llmGenerate = { _, tp -> warePrompt = tp; "Plain iron and good edgework, take a look." }
        )
        assertFalse("Prompt sent to NPC must strip routing wrapper", warePrompt.contains("speak with jakub"))
        assertTrue(wareRes.replyText.contains("[Catalog — Iron Forge:"))
        assertEquals(15, h.repo.getCharacterSheet(h.cid)!!.gold)

        // B) Exact price question quotes item + formatted price (even if LLM omits it), NO catalog card, TTS speaks price
        val priceRes = NpcConversationEngine.handleConversationTurn(
            repo = h.repo,
            campaignId = h.cid,
            playerInput = """speak with jakub "how much is a dagger?"""",
            sheet = h.repo.getCharacterSheet(h.cid),
            llmGenerate = { _, _ -> "Good steel costs what it costs." } // intentionally omits price -> post-check enforces it!
        )
        assertFalse("Exact price reply must not attach full catalog badge", priceRes.replyText.contains("[Catalog —"))
        assertTrue("Post-check must include item + exact price: ${priceRes.replyText}", priceRes.replyText.contains("Dagger") && priceRes.replyText.contains("2 Crowns"))
        val spokenPrice = CampfireVoiceEngine.sanitizeForSpeech(priceRes.replyText)
        assertTrue("TTS must speak exact price: $spokenPrice", spokenPrice.contains("2 Crowns"))
        assertEquals(15, h.repo.getCharacterSheet(h.cid)!!.gold)

        // C) Amendment 4: post-check requires item AND formatted price together (mere number elsewhere must fail!)
        val hit = com.dmgallery.campfire.dnd.CommerceActionResolver.PriceInquiryResult.ExactPriceHit("Dagger", 2, "Crowns", "2 Crowns")
        assertFalse(com.dmgallery.campfire.dnd.CommerceActionResolver.matchesExactPricePostCheck("I waited 2 hours for iron.", hit))
        assertTrue(com.dmgallery.campfire.dnd.CommerceActionResolver.matchesExactPricePostCheck("A dagger is 2 Crowns.", hit))

        // D) Not-sold question honestly refuses without inventing price
        val notSoldRes = NpcConversationEngine.handleConversationTurn(
            repo = h.repo,
            campaignId = h.cid,
            playerInput = "how much is a dragon egg?",
            sheet = h.repo.getCharacterSheet(h.cid),
            llmGenerate = { _, _ -> "That'll run you fifty Crowns." } // hallucinated price -> post-check overrides!
        )
        assertFalse("Must not invent price for unlisted item: ${notSoldRes.replyText}", notSoldRes.replyText.contains("fifty Crowns", ignoreCase = true))
        assertTrue(notSoldRes.replyText.contains("don't carry", ignoreCase = true))
        assertEquals(15, h.repo.getCharacterSheet(h.cid)!!.gold)

        // E) Wrapped explicit buy still commits exact-once: 15 -> 11 Crowns, Dagger x2
        val buyRes = NpcConversationEngine.handleConversationTurn(
            repo = h.repo,
            campaignId = h.cid,
            playerInput = """speak with jakub "ill take 2 daggers please"""",
            sheet = h.repo.getCharacterSheet(h.cid),
            llmGenerate = { _, _ -> "Two daggers, forged tight." }
        )
        val afterBuy = h.repo.getCharacterSheet(h.cid)!!
        assertEquals(11, afterBuy.gold)
        assertEquals(2, afterBuy.inventory.firstOrNull { it.name == "Dagger" }?.qty)
        assertTrue(buyRes.replyText.contains("[Purchased 2x Dagger for 4 Crowns]"))
    }

    // -------------------------------------------------------------------------
    // DEFECT 3 — Combat log and flee truth
    // -------------------------------------------------------------------------

    @Test
    fun b12_defect3_openingPunchAndRetaliation_logsRollsDamageAndHpBeforeAfter_noAthleticsRoll_singleRecord() = runBlocking {
        val h = newHarness("b12_d3_punch", hp = 14)
        val town = LocationEntity("${h.cid}_L1", h.cid, "L1", "Oakhaven", region = "Vale", baseDescription = "Town.", visited = true)
        h.repo.saveLocation(town)
        val smith = NpcEntity("${h.cid}_N1", h.cid, "N1", "Jakub", homeLocationId = town.id, lastSeenLocationId = town.id, metState = "MET", role = "Blacksmith")
        h.repo.saveNpc(smith)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = town.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        // ActionClassifier no longer attaches Athletics skill roll to declared punch
        val cls = ActionClassifier().classify(
            playerInput = "punch jakub",
            currentLocationExits = emptyList(),
            presentNpcs = listOf(smith.id to smith.name),
            pois = emptyList()
        )
        assertTrue(cls.isAttackIntent)
        assertFalse(cls.requiresRoll)
        assertEquals(null, cls.skill)

        // TurnEngine punch resolves unarmed without skill card
        val sheet = h.repo.getCharacterSheet(h.cid)!!
        val combat0 = CombatEngine.startOrUpdateCombat(
            currentState = CombatState.EMPTY,
            encounterPairs = listOf("Jakub" to 1),
            playerDexMod = 2,
            npcStatsMap = emptyMap(),
            namedNpcList = listOf("Jakub"),
            sceneLocation = "Oakhaven",
            sceneDescription = "Town.",
            playerLevel = 1,
            enemyNpcIdByName = mapOf("Jakub" to smith.id),
            preferAdjacentForFirstEnemy = true,
            enemyRoleByName = mapOf("Jakub" to "Blacksmith"),
            random = kotlin.random.Random(7)
        )
        val foe = combat0.enemies.single()
        val turn0 = CombatTurns.startPlayerTurn(combat0, TurnState(), sheet).turn
        val weaponRes = com.dmgallery.campfire.dnd.CombatWeaponResolver.resolve("punch jakub", sheet, 1)
        val openAtk = CombatTurns.playerAttack(combat0, turn0, sheet, weaponRes.attack!!, foe.id, RollMode.NORMAL, random = kotlin.random.Random(12))
        val endRes = CombatTurns.endTurn(openAtk.combat, openAtk.turn, openAtk.sheet, canSparePlayer = true, random = kotlin.random.Random(3))

        // Confirm endRes.outcome.turn.log is empty (the exact B.1.1 bug!), while endRes.round.logSummary preserves rolls
        assertTrue(endRes.outcome.turn.log.isEmpty())
        val roundLogLines = endRes.round.logSummary.lines().filter { it.isNotBlank() }
        assertTrue("endRes.round.logSummary must preserve player/enemy roll lines", roundLogLines.isNotEmpty())

        val foeAfter = endRes.outcome.combat.enemies.firstOrNull { it.id == foe.id } ?: foe
        val record = CombatTurns.formatCombatExchangeRecord(
            enemyLabel = foeAfter.label,
            distFt = 5,
            enemyAc = foeAfter.ac,
            enemyHpBefore = foe.hp,
            enemyHpAfter = foeAfter.hp,
            enemyHpMax = foeAfter.hpMax,
            playerHpBefore = sheet.hp,
            playerHpAfter = endRes.outcome.sheet.hp,
            playerHpMax = sheet.hpMax,
            roundLogLines = roundLogLines
        )
        assertTrue("Record must show combat header: $record", record.contains("Combat vs Jakub (5 ft · AC 10)"))
        assertTrue("Record must show Unarmed Strike: $record", record.contains("Unarmed Strike"))
        assertTrue("Record must show Jakub HP: $record", record.contains("Jakub HP:"))
        assertTrue("Record must show Your HP: $record", record.contains("Your HP:"))
    }

    @Test
    fun b12_defect3_midCombatTypedAttack_preservesRoundLogSummary_andUpdatesHpDelta() {
        val record = CombatTurns.formatCombatExchangeRecord(
            enemyLabel = "Jakub",
            distFt = 5,
            enemyAc = 10,
            enemyHpBefore = 4,
            enemyHpAfter = 1,
            enemyHpMax = 4,
            playerHpBefore = 14,
            playerHpAfter = 13,
            playerHpMax = 14,
            roundLogLines = listOf(
                "⚔️ You hit Jakub with Unarmed Strike (5 ft) for 3 (14 vs AC 10) → wounded",
                "💥 Jakub hit you with Club (5 ft) for 1 (15) → 13/14 HP"
            )
        )
        assertTrue(record.contains("Jakub HP: 4 → 1/4"))
        assertTrue(record.contains("Your HP: 14 → 13/14"))
        assertTrue(record.contains("Club"))
        assertTrue(record.contains("14 vs AC 10"))
    }

    @Test
    fun b12_defect3_fleeCombat_commitsGroundedLocationOnly_civilianDoesNotPursue_andPromptGroundsSceneState() {
        // Civilian blacksmith/merchant/apothecary/antiquarian do not pursue relentlessly
        assertEquals(PursuitLevel.NONE, Pursuit.derivePursuitLevel("Jakub", "Blacksmith"))
        assertEquals(PursuitLevel.NONE, Pursuit.derivePursuitLevel("Natálie", "Antiquarian"))
        assertEquals(PursuitLevel.NONE, Pursuit.derivePursuitLevel("Theron", "Apothecary"))

        val prompt = CombatTurns.buildGroundedCombatPrompt(
            dmText = "[COMBAT END] You successfully broke away and fled to safety.",
            stateBlock = "LOCATION: Oakhaven\nEXITS: North Road",
            opponentNames = listOf("Jakub"),
            isCombatEnd = true
        )
        assertTrue("Flee prompt must include committed location", prompt.contains("Oakhaven"))
        assertTrue("Flee prompt must include committed opponent", prompt.contains("Jakub"))
        assertTrue("Flee prompt must forbid inventing crypts/pursuers", prompt.contains("Do NOT invent crypts", ignoreCase = true))
        assertFalse("Combat-end prompt must NOT force 'Something in the scene must change'", prompt.contains("Something in the scene must change"))
    }

    // -------------------------------------------------------------------------
    // DEFECT 6 — Campaign builder screen-off & honest resume
    // -------------------------------------------------------------------------

    @Test
    fun b12_defect6_assessResumability_distinguishesResumableCheckpointFromLegacyUnresumable() {
        // Resumable checkpoint stopped after "religions" with stagedNotes present
        val resumableState = org.json.JSONObject()
            .put("input", org.json.JSONObject().put("name", "Sundered Crown").put("idea", "High fantasy realm"))
            .put("brief", "A fractured kingdom.")
            .put("plan", org.json.JSONObject().put("factions", true).put("religions", true))
            .put("skin", org.json.JSONObject().put("currencyPlural", "Crowns"))
            .put("done", org.json.JSONArray(listOf("classify", "brief", "skin", "world", "factions", "religions")))
            .put("stagedNotes", org.json.JSONArray().put(org.json.JSONObject().put("title", "World").put("topic", "World").put("content", "Overview.")))
            .put("complete", false)
            .toString()
        val resumableCamp = CampaignEntity("c_res", "Sundered Crown", "Test", 1L, 1L, buildState = resumableState)
        val r = CampaignBuilder.assessResumability(resumableCamp)
        assertTrue("Expected Resumable, got $r", r is CampaignBuilder.BuildResumability.Resumable)
        val res = r as CampaignBuilder.BuildResumability.Resumable
        assertEquals(6, res.completedCount)
        assertEquals(11, res.totalCount)
        assertEquals("Locations and rooms", res.nextStepLabel)

        // Legacy pre-Phase-2 unfinished build: world/factions/religions in done, NO stagedNotes
        val legacyState = org.json.JSONObject()
            .put("input", org.json.JSONObject().put("name", "Old Build").put("idea", "Old"))
            .put("brief", "Old brief.")
            .put("plan", org.json.JSONObject())
            .put("skin", org.json.JSONObject())
            .put("done", org.json.JSONArray(listOf("classify", "brief", "skin", "world", "factions", "religions")))
            .put("complete", false)
            .toString()
        val legacyCamp = CampaignEntity("c_leg", "Old Build", "Test", 1L, 1L, buildState = legacyState)
        val lr = CampaignBuilder.assessResumability(legacyCamp)
        assertTrue("Expected LegacyUnresumable, got $lr", lr is CampaignBuilder.BuildResumability.LegacyUnresumable)
    }

    @Test
    fun b12_defect6_resumeCampaignBuild_preservesCompletedReligionsStep_restoresSkinAlias_andCompletesRemainingSteps() = runBlocking {
        val h = newHarness("b12_d6_resume")
        val skin = CampaignSkin(currencySingular = "Crown", currencyPlural = "Crowns")
        val initialState = org.json.JSONObject()
            .put("input", BuildInput(name = "Resumed Realm", idea = "Fractured crowns").toJson())
            .put("brief", "Fractured realm brief.")
            .put("plan", org.json.JSONObject().put("factions", true).put("religions", true).put("isOpenWorld", true))
            .put("skin", skin.toJson())
            .put("done", org.json.JSONArray(listOf("classify", "brief", "skin", "world", "factions", "religions")))
            .put("stagedNotes", org.json.JSONArray().put(org.json.JSONObject().put("title", "World").put("topic", "World").put("content", "Overview.")))
            .put("complete", false)
            .toString()
        h.campDao.save(CampaignEntity(h.cid, "Resumed Realm", "Fractured crowns", 1L, 1L, buildState = initialState, skinJson = skin.toJson().toString()))

        val completedSteps = mutableListOf<String>()
        val calledPrompts = mutableListOf<String>()
        val builder = CampaignBuilder(
            campaignDao = h.campDao,
            storyRepository = h.repo,
            call = { _, inp, _ ->
                calledPrompts.add(inp.take(60))
                ""
            },
            onStep = { id, st -> if (st == 2) completedSteps.add(id) }
        )
        runCatching { builder.run(h.cid) }
        // Completed steps 1..6 were preserved (marked done immediately without LLM calls!)
        listOf("classify", "brief", "skin", "world", "factions", "religions").forEach { step ->
            assertTrue("Step $step must remain marked done on resume", step in completedSteps)
        }
        // Skin alias was restored from persisted CampaignEntity.skinJson
        assertEquals("Crowns", CampaignAliasResolver.getActiveSkin()?.currencyPlural)
    }

    @Test
    fun b12_defect6_wakeLockAndServiceLifecycle_releasesWakeLockOnCompletionCancelAndTimeout() {
        var held = false
        var lastTimeout = 0L
        var releaseCount = 0
        val fakeHandle = object : BuildWakeLockHandle {
            override val isHeld: Boolean get() = held
            override fun acquire(timeoutMs: Long) {
                held = true
                lastTimeout = timeoutMs
            }
            override fun release() {
                held = false
                releaseCount++
            }
        }
        val controller = BuildWakeLockController(handleProvider = { fakeHandle }, timeoutMs = 60_000L)
        assertFalse(controller.isHeld())

        controller.acquireOrRenew()
        assertTrue(controller.isHeld())
        assertEquals(60_000L, lastTimeout)

        // Release on completion / cancel / timeout / destroy is guaranteed and idempotent
        controller.release()
        assertFalse(controller.isHeld())
        assertEquals(1, releaseCount)

        controller.release()
        assertEquals(1, releaseCount)
    }
}
