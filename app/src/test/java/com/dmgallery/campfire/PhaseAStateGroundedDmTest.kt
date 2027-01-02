package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.CommerceActionResolver
import com.dmgallery.campfire.dnd.TurnEngine
import com.dmgallery.campfire.dnd.TurnOptionGenerator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Phase A — State-grounded DM acceptance & named regression tests:
 * 1. Named regression `invented-crystal`: unseeded items & insufficient funds rejected with zero
 *    mutation; negotiation/question sentences never mutate state; valid buy/sell/pay resolve
 *    atomically through StoryRepository with deterministic 50%-catalog sell formula and StoryEvents.
 * 2. Named regression `phantom-quest-offer`: seeded quests & season leads start as LEAD (never
 *    OFFERED), journal separates Leads from Offered, quests become OFFERED only on in-play offer
 *    events, unpresented opening ACTIVE quests demote to LEAD, and existing saves clean up phantom
 *    OFFERED quests once on openCampaign.
 * 3. Named regression `backwards-option`: options are code-generated from Room STATE, direction-
 *    aware (prioritize forward exits, label dead-end return explicitly, never suggest entering the
 *    current room, omit when empty), and strip stray LLM-authored choices.
 * 4. Full Room STATE block carried in both DM turn paths (TurnEngine narrator & buildStoryBlock).
 * 5. Opening scene commits Room state (hero sheet, inventory, currency, location, MET NPCs, LEAD
 *    quests) BEFORE roundOpening calls the LLM.
 */
class PhaseAStateGroundedDmTest {

    private class LocalInMemoryShopDao : ShopDao {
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

    @Before
    fun resetBefore() {
        CampaignAliasResolver.clearActiveSkin()
    }

    @After
    fun resetAfter() {
        CampaignAliasResolver.clearActiveSkin()
    }

    @Test
    fun regression_inventedCrystal_negotiationNeverMutates_andAtomicCommerceResolvesInCode() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val charDao = InMemoryCharacterDao()
        val settlementDao = InMemorySettlementDao()
        val shopDao = LocalInMemoryShopDao()
        val repo = StoryRepository(
            storyDao = storyDao,
            kbDao = kbDao,
            campaignDao = campDao,
            characterDao = charDao,
            settlementDao = settlementDao,
            shopDao = shopDao
        )

        val cid = "phase_a_invented_crystal"
        val sciFiSkin = CampaignSkin(
            currencySingular = "credit",
            currencyPlural = "credits",
            enemyNames = mapOf("minion" to listOf("Raider"))
        )
        campDao.save(CampaignEntity(cid, "Orbital Salvage", "Space salvagers", 1L, 1L, skinJson = sciFiSkin.toJson().toString()))
        CampaignAliasResolver.setActiveSkin(cid, sciFiSkin)

        val market = LocationEntity(
            id = "${cid}_L1",
            campaignId = cid,
            rosterId = "L1",
            name = "Docking Exchange",
            region = "Station Ring",
            baseDescription = "Crowded supply bay.",
            visited = true
        )
        repo.saveLocation(market)
        repo.saveStateLocked(cid, StoryStateEntity(campaignId = cid, currentLocationId = market.id, day = 1, schemaVersion = 3))

        val merchant = NpcEntity(
            id = "${cid}_N1",
            campaignId = cid,
            rosterId = "N1",
            name = "Quartermaster Lin",
            homeLocationId = market.id,
            lastSeenLocationId = market.id,
            role = "Supply Broker",
            metState = "MET"
        )
        repo.saveNpc(merchant)

        val catalog = listOf(
            ShopItem(name = "Med Patch", costGp = 25, category = "Consumable", description = "Restores health"),
            ShopItem(name = "Hull Torch", costGp = 80, category = "Gear", description = "Cuts bulkheads"),
            ShopItem(name = "Spyglass", costGp = 20, category = "Gear", description = "Long-range optics")
        )
        shopDao.save(
            ShopEntity(
                id = "shop_1",
                campaignId = cid,
                settlementId = "set_1",
                name = "Bay 4 Supply",
                type = "Outfitter",
                shopkeeperName = merchant.name,
                inventoryJson = ShopItem.toJson(catalog),
                locationId = market.id,
                shopkeeperNpcId = merchant.id
            )
        )

        val startSheet = CharacterSheet(
            name = "Hero",
            cls = "Scout",
            hp = 12,
            hpMax = 12,
            gold = 50,
            inventory = listOf(ItemEntry("Spyglass", 1), ItemEntry("Scrap Token", 1))
        )
        repo.saveCharacterSheet(cid, startSheet)

        val engine = TurnEngine(repo)
        val capturedTurnPrompts = mutableListOf<String>()

        // 1. Condition 4: Negotiation / question talk MUST NEVER mutate currency or inventory
        val snapBeforeNeg = repo.buildDmStateSnapshot(cid)
        val negAttempt1 = CommerceActionResolver.tryResolve(
            repo, cid, "How much for a Med Patch, and can you give me a better deal?", snapBeforeNeg
        )
        val negAttempt2 = CommerceActionResolver.tryResolve(
            repo, cid, "Would you take 10 credits for the Hull Torch?", snapBeforeNeg
        )
        assertFalse("Negotiation question must not be handled as a committed trade", negAttempt1.handled)
        assertFalse("Haggling question must not be handled as a committed trade", negAttempt2.handled)
        assertEquals(50, repo.getCharacterSheet(cid)!!.gold)
        assertTrue("Zero trade events on negotiation talk", storyDao.getEvents(cid).isEmpty())

        // 2. Named regression: trying to buy an invented crystal not in shop catalog -> rejected, credits untouched
        engine.executeTurn(
            campaignId = cid,
            playerInput = "Buy the glowing crystal for 30 credits",
            skin = sciFiSkin,
            sheet = repo.getCharacterSheet(cid)
        ) { _, turnPrompt ->
            capturedTurnPrompts.add(turnPrompt)
            "Quartermaster Lin shakes her head; she carries no such item."
        }
        assertEquals("Credits must stay 50 when buying unseeded item", 50, repo.getCharacterSheet(cid)!!.gold)
        assertFalse(repo.getCharacterSheet(cid)!!.inventory.any { it.name.contains("crystal", ignoreCase = true) })
        assertTrue("Zero TRADE_BUY events for unseeded item", storyDao.getEvents(cid).none { it.type == "TRADE_BUY" })
        assertTrue(
            "Turn prompt must instruct narrator that item is not sold",
            capturedTurnPrompts.last().contains("No merchant here sells", ignoreCase = true)
        )

        // 3. Insufficient funds -> rejected cleanly, currency untouched
        engine.executeTurn(
            campaignId = cid,
            playerInput = "Buy Hull Torch",
            skin = sciFiSkin,
            sheet = repo.getCharacterSheet(cid)
        ) { _, turnPrompt ->
            capturedTurnPrompts.add(turnPrompt)
            "You come up short on credits."
        }
        assertEquals(50, repo.getCharacterSheet(cid)!!.gold)
        assertFalse(repo.getCharacterSheet(cid)!!.inventory.any { it.name == "Hull Torch" })

        // 4. Valid purchase -> resolves atomically through StoryRepository, updates Room & feeds updated STATE/TRANSFERS
        engine.executeTurn(
            campaignId = cid,
            playerInput = "Buy Med Patch",
            skin = sciFiSkin,
            sheet = repo.getCharacterSheet(cid)
        ) { _, turnPrompt ->
            capturedTurnPrompts.add(turnPrompt)
            "Quartermaster Lin slides the Med Patch across the counter."
        }
        val afterBuy = repo.getCharacterSheet(cid)!!
        assertEquals("50 - 25 = 25 credits", 25, afterBuy.gold)
        assertTrue("Med Patch added to inventory", afterBuy.inventory.any { it.name == "Med Patch" && it.qty == 1 })
        assertTrue("TRADE_BUY consequence recorded", storyDao.getEvents(cid).any { it.type == "TRADE_BUY" })
        val buyPrompt = capturedTurnPrompts.last()
        assertTrue("Narrator receives exact TRANSFERS", buyPrompt.contains("TRANSFERS:") && buyPrompt.contains("Paid 25 credits"))
        assertTrue("Narrator STATE reflects post-buy currency", buyPrompt.contains("Currency: 25 credits"))
        assertTrue("Narrator STATE reflects post-buy inventory", buyPrompt.contains("Med Patch"))

        // 5. Condition 1: Deterministic sell price = floor(catalog * 0.5).coerceAtLeast(1); unlisted = 1
        assertEquals(10, CommerceActionResolver.computeDeterministicSellPrice("Spyglass", snapBeforeNeg.presentShops))
        assertEquals(1, CommerceActionResolver.computeDeterministicSellPrice("Scrap Token", snapBeforeNeg.presentShops))

        engine.executeTurn(
            campaignId = cid,
            playerInput = "Sell Spyglass",
            skin = sciFiSkin,
            sheet = repo.getCharacterSheet(cid)
        ) { _, _ -> "Lin inspects the optics and counts out your credits." }
        val afterSell = repo.getCharacterSheet(cid)!!
        assertEquals("25 + 10 = 35 credits", 35, afterSell.gold)
        assertFalse("Spyglass removed from inventory", afterSell.inventory.any { it.name == "Spyglass" })
        assertTrue("TRADE_SELL consequence recorded", storyDao.getEvents(cid).any { it.type == "TRADE_SELL" })

        // 6. Explicit payment to present NPC resolves atomically; payment to absent NPC fails cleanly
        engine.executeTurn(
            campaignId = cid,
            playerInput = "Pay 5 credits to Quartermaster Lin",
            skin = sciFiSkin,
            sheet = repo.getCharacterSheet(cid)
        ) { _, _ -> "Lin pockets the five credits." }
        assertEquals("35 - 5 = 30 credits", 30, repo.getCharacterSheet(cid)!!.gold)
        assertTrue("PAYMENT consequence recorded", storyDao.getEvents(cid).any { it.type == "PAYMENT" })

        engine.executeTurn(
            campaignId = cid,
            playerInput = "Pay 5 credits to Absent Admiral",
            skin = sciFiSkin,
            sheet = repo.getCharacterSheet(cid)
        ) { _, _ -> "No one by that name is here." }
        assertEquals("Absent recipient must leave credits unchanged", 30, repo.getCharacterSheet(cid)!!.gold)
    }

    @Test
    fun regression_phantomQuestOffer_leadsStayLeadUntilOffered_activeScrutiny_andOpenCampaignCleanup() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val charDao = InMemoryCharacterDao()
        val repo = StoryRepository(
            storyDao = storyDao,
            kbDao = kbDao,
            campaignDao = campDao,
            characterDao = charDao
        )

        val cid = "phase_a_phantom_offer"
        campDao.save(CampaignEntity(cid, "Void Run", "Open space frontier", 1L, 1L))
        val dock = LocationEntity(id = "${cid}_L1", campaignId = cid, rosterId = "L1", name = "Drydock 9", visited = true)
        val hub = LocationEntity(id = "${cid}_L2", campaignId = cid, rosterId = "L2", name = "Transit Hub", visited = false)
        repo.saveLocation(dock)
        repo.saveLocation(hub)
        val factionId = "${cid}_F1"
        repo.saveFaction(FactionEntity(id = factionId, campaignId = cid, rosterId = "F1", name = "Free Haulers", goals = "Expand trade routes"))
        val broker = NpcEntity(
            id = "${cid}_N1",
            campaignId = cid,
            rosterId = "N1",
            name = "Broker Vex",
            homeLocationId = dock.id,
            lastSeenLocationId = dock.id,
            role = "Dock Broker",
            metState = "MET"
        )
        val factionGiver = NpcEntity(
            id = "${cid}_N2",
            campaignId = cid,
            rosterId = "N2",
            name = "Warden Sol",
            factionId = factionId,
            homeLocationId = hub.id,
            lastSeenLocationId = hub.id,
            role = "Patrol Lead",
            metState = "UNMET"
        )
        repo.saveNpc(broker)
        repo.saveNpc(factionGiver)
        repo.saveStateLocked(cid, StoryStateEntity(campaignId = cid, currentLocationId = dock.id, day = 1, schemaVersion = 3))

        // 1. SeasonEngine seeded leads start as LEAD (never OFFERED)
        val seasons = SeasonEngine.ensureInitialSeasons(repo, cid)
        assertTrue(seasons.isNotEmpty())
        val seasonLeadQuest = repo.getQuests(cid).first { it.id == seasons.first().leadQuestId }
        assertEquals("Seeded season lead must start as LEAD, not OFFERED", "LEAD", seasonLeadQuest.status)

        // Seed an additional unoffered NPC quest as LEAD
        val brokerLead = QuestEntity(
            id = "q_broker_salvage",
            campaignId = cid,
            rosterId = "Q9",
            title = "Recover Beacon Relay",
            status = "LEAD",
            giverNpcId = broker.id,
            targetLocationId = dock.id,
            rewardGold = 45
        )
        repo.saveQuest(brokerLead)
        repo.saveQuestStep(
            QuestStepEntity("q_broker_salvage_S1", cid, brokerLead.id, "Q9.1", 0, "Pull the relay from the hulk.", "Pull the relay from the hulk.", "PENDING")
        )

        // Journal must put seeded hooks in "lead", with ZERO "offered" quests, and STATE block must not claim Offered
        val journalBefore = repo.getJournalQuests(cid)
        assertTrue("No quest should be labeled offered before in-play offer", journalBefore.none { it.status == "offered" })
        assertTrue("Seeded hooks appear in lead section", journalBefore.any { it.rawQuestId == brokerLead.id && it.status == "lead" })
        val stateBlockBefore = repo.formatDmStateBlock(repo.buildDmStateSnapshot(cid))
        assertTrue("Active Quest explicitly none", stateBlockBefore.contains("Active Quest: none"))
        assertFalse("STATE must not list unoffered LEAD as Offered", stateBlockBefore.contains("Offered Quests:"))

        // 2. In-play offer event: asking Broker Vex about work transitions LEAD -> OFFERED and records QUEST_OFFERED event
        val flags = JSONObject()
        NestedFlagsCodec.setConversationState(
            flags,
            ConversationModeState(
                mode = ChatInteractionMode.CONVERSATION,
                activeNpcId = broker.id,
                activeNpcName = broker.name,
                transcript = listOf("You: Evening.", "Broker Vex: What do you need?"),
                responsePairsCount = 1
            )
        )
        repo.saveStateLocked(cid, repo.getState(cid)!!.copy(flags = flags.toString()))

        val convRes = NpcConversationEngine.handleConversationTurn(
            repo = repo,
            campaignId = cid,
            playerInput = "Got any work for me?",
            llmGenerate = { _, _ -> "I can use a capable hand on the docks." }
        )
        assertFalse(convRes.endedConversation)
        assertEquals("OFFERED", repo.getQuests(cid).first { it.id == brokerLead.id }.status)
        assertEquals("Untouched season lead must remain LEAD", "LEAD", repo.getQuests(cid).first { it.id == seasonLeadQuest.id }.status)
        assertTrue(
            "In-play offer must persist QUEST_OFFERED StoryEventEntity",
            storyDao.getEvents(cid).any { it.type == "QUEST_OFFERED" && (it.targetId == brokerLead.id || it.payload.contains(brokerLead.title)) }
        )
        val journalAfter = repo.getJournalQuests(cid)
        assertTrue(journalAfter.any { it.rawQuestId == brokerLead.id && it.status == "offered" })
        assertTrue(journalAfter.any { it.rawQuestId == seasonLeadQuest.id && it.status == "lead" })

        // 3. Condition 2: Active quest scrutiny on opening narration
        val openingActive = QuestEntity("q_open_act", cid, "Q10", "Escort Fuel Barge", status = "ACTIVE")
        repo.saveQuest(openingActive)
        repo.saveQuestStep(QuestStepEntity("q_open_act_S1", cid, openingActive.id, "Q10.1", 0, "Guard the fuel barge through the lock.", "Guard the fuel barge through the lock.", "ACTIVE"))
        val demotedUnpresented = repo.reconcileOpeningActiveQuest(cid, "You stand alone on a quiet docking pier watching the stars.")
        assertEquals("Unpresented opening ACTIVE quest must demote to LEAD", 1, demotedUnpresented)
        assertEquals("LEAD", repo.getQuests(cid).first { it.id == openingActive.id }.status)

        // When opening narration DOES present it, ACTIVE is preserved
        repo.saveQuest(openingActive.copy(status = "ACTIVE"))
        val demotedPresented = repo.reconcileOpeningActiveQuest(cid, "The dispatcher hands you the manifest to Escort Fuel Barge through the lock.")
        assertEquals(0, demotedPresented)
        assertEquals("ACTIVE", repo.getQuests(cid).first { it.id == openingActive.id }.status)

        // 4. Condition 3: Existing save one-time cleanup on openCampaign
        val legacyCid = "phase_a_existing_save_cleanup"
        campDao.save(CampaignEntity(legacyCid, "Void Flag", "Pirate salvage", 1L, 1L))
        repo.saveStateLocked(legacyCid, StoryStateEntity(campaignId = legacyCid, day = 2, schemaVersion = 3))
        val metNpc = NpcEntity("${legacyCid}_N1", legacyCid, "N1", "Met Giver", metState = "MET")
        val unmetNpc = NpcEntity("${legacyCid}_N2", legacyCid, "N2", "Unmet Giver", metState = "UNMET")
        repo.saveNpc(metNpc)
        repo.saveNpc(unmetNpc)

        repo.saveQuest(QuestEntity("q_phantom_unmet", legacyCid, "Q1", "Phantom Unmet Job", status = "OFFERED", giverNpcId = unmetNpc.id))
        repo.saveQuest(QuestEntity("q_phantom_nogiver", legacyCid, "Q2", "Phantom Orphan Job", status = "OFFERED", giverNpcId = ""))
        repo.saveQuest(QuestEntity("q_legit_met", legacyCid, "Q3", "Legit Met Job", status = "OFFERED", giverNpcId = metNpc.id))
        repo.saveQuest(QuestEntity("q_legit_event", legacyCid, "Q4", "Legit Event Job", status = "OFFERED", giverNpcId = unmetNpc.id))
        repo.saveEvent(StoryEventEntity("ev_legit", legacyCid, 1, 500, "QUEST_OFFERED", "Quest offered: Legit Event Job [q_legit_event]", "APP"))

        val firstOpen = repo.openCampaign(legacyCid)
        assertTrue(firstOpen.ok)
        assertEquals("Exactly 2 phantom OFFERED quests demoted", 2, firstOpen.demotedPhantomOfferedCount)
        val afterClean = repo.getQuests(legacyCid).associateBy { it.id }
        assertEquals("LEAD", afterClean["q_phantom_unmet"]!!.status)
        assertEquals("LEAD", afterClean["q_phantom_nogiver"]!!.status)
        assertEquals("OFFERED", afterClean["q_legit_met"]!!.status)
        assertEquals("OFFERED", afterClean["q_legit_event"]!!.status)

        // Second open is strictly idempotent (runs once)
        val secondOpen = repo.openCampaign(legacyCid)
        assertEquals(0, secondOpen.demotedPhantomOfferedCount)
    }

    @Test
    fun regression_backwardsOption_directionAwareStateOptions_andStripsLlmHallucinatedChoices() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val charDao = InMemoryCharacterDao()
        val repo = StoryRepository(storyDao = storyDao, kbDao = kbDao, campaignDao = campDao, characterDao = charDao)

        val cid = "phase_a_backwards_option"
        campDao.save(CampaignEntity(cid, "Chain Test", "Exploration", 1L, 1L))
        val locA = LocationEntity("${cid}_L1", cid, "L1", "Landing Pad", visited = true)
        val locB = LocationEntity("${cid}_L2", cid, "L2", "Central Concourse", pointsOfInterest = "[\"Cargo Manifest Terminal\"]", visited = false)
        val locC = LocationEntity("${cid}_L3", cid, "L3", "Reactor Bay", visited = false)
        val locIsolated = LocationEntity("${cid}_L4", cid, "L4", "Empty Airlock", visited = true)
        repo.saveLocation(locA)
        repo.saveLocation(locB)
        repo.saveLocation(locC)
        repo.saveLocation(locIsolated)
        repo.saveEdge(LocationEdgeEntity("${cid}_E1", cid, locA.id, locB.id))
        repo.saveEdge(LocationEdgeEntity("${cid}_E2", cid, locB.id, locC.id))
        repo.saveStateLocked(cid, StoryStateEntity(campaignId = cid, currentLocationId = locA.id, day = 1, schemaVersion = 3))
        repo.saveCharacterSheet(cid, CharacterSheet(name = "Hero", cls = "Scout", gold = 15))

        // Move A -> B: previousLocationId becomes A
        val movedToB = repo.movePlayerTo(cid, locB.id)
        assertTrue(movedToB)
        val snapB = repo.buildDmStateSnapshot(cid)
        assertEquals(locA.id, snapB.previousLocationId)

        val optsAtB = TurnOptionGenerator.generate(snapB)
        assertTrue("Should generate grounded options at B", optsAtB.isNotEmpty())
        assertTrue("Must never suggest entering current location B", optsAtB.none { it.contains("Central Concourse", ignoreCase = true) })
        assertTrue("Forward exit C must appear ahead of backtracking to A", optsAtB.any { it.contains("Reactor Bay") })
        assertFalse("Must not emit unlabelled forward move back to A when C is ahead", optsAtB.any { it.contains("Head toward Landing Pad") })

        // Move B -> C (dead end; only exit is back to B): must explicitly label "Return to Central Concourse"
        repo.movePlayerTo(cid, locC.id)
        val snapC = repo.buildDmStateSnapshot(cid)
        val optsAtC = TurnOptionGenerator.generate(snapC)
        assertTrue("Dead-end backtrack must be labeled 'Return to ...', got: $optsAtC", optsAtC.any { it.startsWith("Return to Central Concourse") })

        // Isolated empty room with no exits/NPCs/POIs -> options omitted cleanly
        repo.movePlayerTo(cid, locIsolated.id)
        val snapEmpty = repo.buildDmStateSnapshot(cid)
        assertTrue("Empty room with no exits/NPCs/POIs should omit options", TurnOptionGenerator.generate(snapEmpty).isEmpty())

        // TurnEngine strips bogus LLM-authored numbered choices and replaces with STATE-grounded options
        repo.movePlayerTo(cid, locA.id)
        repo.movePlayerTo(cid, locB.id)
        val engine = TurnEngine(repo)
        val turnRes = engine.executeTurn(
            campaignId = cid,
            playerInput = "Scan the concourse",
            sheet = repo.getCharacterSheet(cid)
        ) { _, _ ->
            """
            The concourse hums softly overhead.

            1. Enter Central Concourse.
            2. Buy the legendary moon crystal.
            3. Head toward Landing Pad.
            """.trimIndent()
        }
        assertFalse("LLM-hallucinated crystal choice must be stripped", turnRes.narrationText.contains("moon crystal", ignoreCase = true))
        assertFalse("LLM-hallucinated re-enter current room choice must be stripped", turnRes.narrationText.contains("Enter Central Concourse", ignoreCase = true))
        assertTrue("State-grounded forward exit C must appear", turnRes.narrationText.contains("Reactor Bay"))
    }

    @Test
    fun bothDmPathsCarryFullRoomStateBlock_andOpeningCommitsStateBeforeNarration() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val charDao = InMemoryCharacterDao()
        val settlementDao = InMemorySettlementDao()
        val shopDao = LocalInMemoryShopDao()
        val repo = StoryRepository(
            storyDao = storyDao,
            kbDao = kbDao,
            campaignDao = campDao,
            characterDao = charDao,
            settlementDao = settlementDao,
            shopDao = shopDao
        )

        // Part 1: Full Room STATE block coverage in both TurnEngine narrator & buildStoryBlock
        val cid = "phase_a_state_block"
        val skin = CampaignSkin(currencySingular = "credit", currencyPlural = "credits")
        campDao.save(CampaignEntity(cid, "Station Zero", "Orbital noir", 1L, 1L, skinJson = skin.toJson().toString()))
        val loc = LocationEntity("${cid}_L1", cid, "L1", "Lower Concourse", region = "Deck 3", baseDescription = "Flickering neon walkway.", visited = true)
        repo.saveLocation(loc)
        val npc = NpcEntity("${cid}_N1", cid, "N1", "Mira Vance", homeLocationId = loc.id, lastSeenLocationId = loc.id, role = "Dock Medic", attitude = 1, metState = "MET")
        repo.saveNpc(npc)
        repo.saveFaction(FactionEntity("${cid}_F1", cid, "F1", "Station Union", standing = 2, goals = "Hold Deck 3 water supply"))
        repo.saveCharacterSheet(cid, CharacterSheet(name = "Kira", cls = "Technician", gold = 42, inventory = listOf(ItemEntry("Hydro Wrench", 1))))
        val flags = JSONObject()
        NestedFlagsCodec.setNpcProfile(flags, npc.id, NpcCharacterProfile(publicRole = "Dock Medic", publicWant = "Needs clean coolant filters"))
        NestedFlagsCodec.addWorldFact(flags, "Deck 3 water pressure dropped overnight.")
        repo.saveStateLocked(cid, StoryStateEntity(campaignId = cid, currentLocationId = loc.id, day = 1, flags = flags.toString(), schemaVersion = 3))
        repo.saveEvent(StoryEventEntity("ev_1", cid, 1, 500, "TRADE_BUY", "Bought Med Patch for 15 credits.", "APP"))

        val storyBlock = repo.buildStoryBlock(cid)
        var turnPromptCaptured = ""
        TurnEngine(repo).executeTurn(cid, "Look around", skin = skin, sheet = repo.getCharacterSheet(cid)) { _, tp ->
            turnPromptCaptured = tp
            "Neon light hums over the wet grates."
        }

        for ((label, block) in listOf("buildStoryBlock" to storyBlock, "TurnEngine turnPrompt" to turnPromptCaptured)) {
            assertTrue("$label must include STATE header", block.contains("STATE (authoritative"))
            assertTrue("$label must include location", block.contains("Lower Concourse"))
            assertTrue("$label must include present NPC with role/attitude/want", block.contains("Mira Vance") && block.contains("Dock Medic") && block.contains("Needs clean coolant filters"))
            assertTrue("$label must include explicit Active Quest: none", block.contains("Active Quest: none"))
            assertTrue("$label must include inventory", block.contains("Hydro Wrench"))
            assertTrue("$label must include currency", block.contains("42 credits"))
            assertTrue("$label must include faction standings", block.contains("Station Union (standing 2)"))
            assertTrue("$label must include recent consequence StoryEvent", block.contains("Bought Med Patch for 15 credits."))
            assertTrue("$label must include relevant world fact", block.contains("Deck 3 water pressure dropped overnight."))
        }

        // Part 2: CampaignBuilder commits Room state BEFORE roundOpening calls the LLM
        val buildCid = "phase_a_opening_commit_order"
        val input = BuildInput(
            name = "Salt Frontier",
            idea = "Open world smugglers on a floating dock",
            genres = listOf("Sci-Fi"),
            length = "Open world"
        )
        val initState = JSONObject()
            .put("input", input.toJson())
            .put("done", JSONArray())
            .toString()
        campDao.save(CampaignEntity(buildCid, input.name, input.idea, 1L, 1L, initState))

        var roomStateCommittedBeforeOpeningLlm = false
        var openingPromptHadStateBlock = false
        var openingPromptHadActiveNone = false
        val builder = CampaignBuilder(
            dao = kbDao,
            campaignDao = campDao,
            storyRepository = repo,
            call = { sys, usr, _ ->
                when {
                    sys.contains("Classify the campaign request") -> "Archetype: open-world\nReason: sandbox"
                    sys.contains("Turn the request into a design brief") -> """
                        Title: Salt Frontier
                        Archetype: open-world
                        Genre: Sci-Fi
                        Tone: serious
                        Premise: Dock runners trying to survive rival fuel syndicates on a floating trade ring.
                        Conflict: Rationed fuel threatens the outer docks.
                        Setting: Floating docking ring
                        Main location: Pier Nine
                        Location type: town
                        Structure: sandbox
                        Naming: real-world
                        Factions: yes
                        Religions: no
                        Lore: brief
                        Places: 2
                        Cast: 2
                    """.trimIndent()
                    sys.contains("Build the setting skin") -> """
                        Currency: credit and credits
                        Species: Human, Cyborg, Spacer, Android
                        Shop types: Rigging Depot, Med Bay, Cantina
                    """.trimIndent()
                    sys.contains("World overview") || sys.contains("world overview") -> "OVERVIEW:\nSummary: Floating trade ring."
                    sys.contains("FACTION:") -> """
                        FACTION: Ring Syndicate
                        Role: Dock controllers
                        Leader: Maren Cole, Boss
                        Wants: Control fuel docks
                        Progress: 0/4
                        Threshold event: Fuel blockade
                        Methods: Tariffs
                        Rival: Free Pilots
                        DM only: Secret debt
                    """.trimIndent()
                    sys.contains("PLACE:") -> """
                        PLACE: Pier Nine
                        Description: Busy docking walkway.
                        Connected to: Fuel Bay
                        Points of interest: Signal Crane
                        DM only: Hidden hatch

                        PLACE: Fuel Bay
                        Description: Smells of ozone.
                        Connected to: Pier Nine
                        Points of interest: Tank Gauge
                        DM only: Leaking valve
                    """.trimIndent()
                    sys.contains("NPC:") -> """
                        NPC: Maren Cole
                        Role: Dock Boss
                        Found at: Pier Nine
                        Personality: Blunt
                        Voice: Raspy
                        Faction: Ring Syndicate
                        Motivation: Keep fuel flowing
                        Stats: Level 1, HP 8, AC 11
                        DM only: Owes money
                    """.trimIndent()
                    sys.contains("plotting the backbone") -> """
                        WORLD STATE:
                        Threat: Fuel shortage
                        Clock: Stage 1: Rationing; Stage 2: Shutdown
                        Current stage: Stage 1: Rationing

                        LOCAL HOOKS:
                        Missing wrench at Pier Nine.

                        THREADS:
                        If player helps Maren, fuel prices drop.

                        QUEST: Missing Cargo
                        Status: active
                        Goal: Find the missing crate at Fuel Bay.
                        Player objective: Ask around about the missing crate.
                        Giver: Maren Cole
                        Target place: Fuel Bay
                        Steps: Check Fuel Bay
                        Routes: Search; Ask
                        Reward: 50 XP and 20 credits
                        Next: Check Fuel Bay
                    """.trimIndent()
                    sys.contains("creating the player character") -> """
                        CHARACTER:
                        Name: Jace Mercer
                        Race: Human
                        Class: Rogue
                        Level: 1
                        HP: 10
                        AC: 13
                        Speed: 30
                        Saves: DEX, INT
                        Abilities: STR 10, DEX 15, CON 12, INT 13, WIS 10, CHA 8
                        Skills: Stealth +4, Perception +2
                        Attacks: Dagger +4 1d4+2
                        Spells: none
                        Spell slots: none
                        Inventory: Toolkit x1, Ration Pack x2
                        Currency: 35 credits
                        Background: Dock runner.
                        Personality: Sharp.
                        Goal: Pay off ship repairs.
                    """.trimIndent()
                    sys.contains("opening") -> {
                        val stNow = repo.getState(buildCid)
                        val sheetNow = repo.getCharacterSheet(buildCid)
                        val locsNow = repo.getLocations(buildCid)
                        val npcsNow = repo.getNpcs(buildCid)
                        val questsNow = repo.getQuests(buildCid)
                        roomStateCommittedBeforeOpeningLlm =
                            stNow != null &&
                                stNow.currentLocationId.isNotBlank() &&
                                sheetNow != null &&
                                sheetNow.gold > 0 &&
                                sheetNow.inventory.isNotEmpty() &&
                                locsNow.any { it.name == "Pier Nine" && it.visited } &&
                                npcsNow.any { it.name == "Maren Cole" && it.metState == "MET" } &&
                                questsNow.isNotEmpty() &&
                                questsNow.all { it.status == "LEAD" }
                        val firstInvName = sheetNow?.inventory?.firstOrNull()?.name.orEmpty()
                        openingPromptHadStateBlock = usr.contains("STATE (authoritative") &&
                            usr.contains("Currency: ${sheetNow?.gold}") &&
                            (firstInvName.isBlank() || usr.contains(firstInvName))
                        openingPromptHadActiveNone = usr.contains("Active Quest: none")
                        """
                        SCENE:
                        Location: Pier Nine
                        Present: Jace Mercer, Maren Cole
                        Time: Morning
                        Situation: Busy morning shift on the ring.

                        NARRATION:
                        You stand on Pier Nine with your toolkit slung over your shoulder while Maren Cole checks manifests nearby.

                        1. Enter Pier Nine.
                        2. Buy the mystic crystal.
                        """.trimIndent()
                    }
                    else -> ""
                }
            },
            onStep = { _, _ -> }
        )

        builder.run(buildCid)

        assertTrue("Room state (sheet, inventory, currency, visited loc, MET NPC, LEAD quests) MUST be committed before opening LLM runs", roomStateCommittedBeforeOpeningLlm)
        assertTrue("Opening LLM prompt must include committed Room STATE block", openingPromptHadStateBlock)
        assertTrue("Open-world opening STATE must have explicit Active Quest: none", openingPromptHadActiveNone)

        val savedCamp = campDao.getById(buildCid)!!
        val savedOpening = JSONObject(savedCamp.buildState).optString("opening")
        assertFalse("Opening must strip bogus LLM 'Enter Pier Nine' choice", savedOpening.contains("Enter Pier Nine"))
        assertFalse("Opening must strip bogus LLM 'mystic crystal' choice", savedOpening.contains("mystic crystal"))
        assertTrue("Opening must include state-grounded option for Maren Cole or Fuel Bay", savedOpening.contains("Maren Cole") || savedOpening.contains("Fuel Bay"))
    }
}
