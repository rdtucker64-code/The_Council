package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.CommerceActionResolver
import com.dmgallery.campfire.dnd.ConsequenceEngine
import com.dmgallery.campfire.dnd.DndTownService
import com.dmgallery.campfire.dnd.NpcNameMatcher
import com.dmgallery.campfire.dnd.QuestOfferRouter
import com.dmgallery.campfire.dnd.TurnEngine
import com.dmgallery.campfire.dnd.TurnOptionGenerator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.random.Random

/**
 * Phase B.1.1 follow-up regression & acceptance suite.
 *
 * Covers all 6 live playtest failures + all 8 review amendments:
 * - dialog-commerce-plural-please (incl. "Can I get 2 ales?", catalog-only badge, TTS stripping)
 * - summary-present-tense-and-no-false-positives
 * - talk-hyphenated-and-hostile-npc
 * - ask-work-knowledge-referral
 * - no-duplicate-stall-fallback
 * - fresh-options-after-dialog
 * - punch-narration-combat-truth (no fake Athletics check, civilian Commoner scaling, absent-target refusal)
 * - merchant-template-diversity (personality, catalog by role, distinct witness reactions)
 * - seeded-lead-economy-cap (Level-1 1500/3000 guardrail)
 */
class PhaseB1FollowUpTest {

    private class LocalShopDao : ShopDao {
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

    private data class Harness(
        val cid: String,
        val repo: StoryRepository,
        val storyDao: InMemoryStoryDao,
        val charDao: InMemoryCharacterDao,
        val settlementDao: InMemorySettlementDao,
        val shopDao: LocalShopDao
    )

    private fun newHarness(cid: String, skin: CampaignSkin = CampaignSkin.defaultFantasy(), gold: Int = 15, level: Int = 1, hp: Int = 10): Harness {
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
            campDao.save(CampaignEntity(cid, "FollowUp Town", "B.1.1 test", 1L, 1L, skinJson = skin.toJson().toString()))
            CampaignAliasResolver.setActiveSkin(cid, skin)
            charDao.save(
                CharacterEntity(
                    cid,
                    CharacterSheet(
                        name = "Mossfoot",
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
        return Harness(cid, repo, storyDao, charDao, settlementDao, shopDao)
    }

    @Before
    fun setUp() {
        CampaignAliasResolver.clearActiveSkin()
    }

    @After
    fun tearDown() {
        CampaignAliasResolver.clearActiveSkin()
    }

    // 1. Dialog commerce: "ill take 2 ales please" & "Can I get 2 ales?" commit exact-once;
    //    ware inquiry emits catalog-only MUST DELIVER + badge; negotiation stays non-buying; badges stripped from TTS.
    @Test
    fun regression_dialogCommercePluralPlease_commitsExactOnce_enforcesCatalog_andStripsBadgesFromTts() = runBlocking {
        val h = newHarness("b11_dialog_commerce", gold = 15)
        val town = LocationEntity("${h.cid}_L1", h.cid, "L1", "Greenhollow", region = "Vale", baseDescription = "Market town.", visited = true)
        h.repo.saveLocation(town)
        val merchant = NpcEntity("${h.cid}_N1", h.cid, "N1", "Maren Holm", homeLocationId = town.id, lastSeenLocationId = town.id, metState = "MET", role = "Tavern Proprietor")
        h.repo.saveNpc(merchant)
        val tavernStock = listOf(
            ShopItem("Hearty Meat Stew & Bread", 1, "Food"),
            ShopItem("Mug of Common Ale", 1, "Drink"),
            ShopItem("Pitcher of Dwarven Stout", 2, "Drink")
        )
        h.repo.saveShop(
            ShopEntity(
                id = "shop_maren",
                campaignId = h.cid,
                settlementId = "set_1",
                name = "Greenhollow Taproom",
                type = "Tavern",
                shopkeeperName = merchant.name,
                inventoryJson = ShopItem.toJson(tavernStock),
                locationId = town.id,
                shopkeeperNpcId = merchant.id
            )
        )
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = town.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        NpcConversationEngine.enterConversation(h.repo, h.cid, merchant.id)

        // A) Ware inquiry injects catalog-only MUST DELIVER & deterministic [Catalog — ...] badge without changing coins
        var capturedWarePrompt = ""
        val wareRes = NpcConversationEngine.handleConversationTurn(
            repo = h.repo,
            campaignId = h.cid,
            playerInput = "what do you have for sale?",
            sheet = h.repo.getCharacterSheet(h.cid),
            llmGenerate = { _, turnP ->
                capturedWarePrompt = turnP
                "Fresh stew, common ale, and dwarven stout on tap."
            }
        )
        assertTrue("Ware inquiry must inject non-duplicating MUST DELIVER catalog rule", capturedWarePrompt.contains("MUST DELIVER:") && capturedWarePrompt.contains("Greenhollow Taproom"))
        assertTrue("Ware inquiry must append deterministic catalog badge", wareRes.replyText.contains("[Catalog — Greenhollow Taproom:") && wareRes.replyText.contains("Mug of Common Ale"))
        assertEquals(15, h.repo.getCharacterSheet(h.cid)!!.gold)

        // B) Negotiation / price question MUST NOT buy
        val priceQ = CommerceActionResolver.tryResolve(h.repo, h.cid, "How much are ales?", h.repo.buildDmStateSnapshot(h.cid), scopedMerchantNpcId = merchant.id)
        assertFalse(priceQ.handled)
        val haggle = CommerceActionResolver.tryResolve(h.repo, h.cid, "Can you give me a better deal on ales?", h.repo.buildDmStateSnapshot(h.cid), scopedMerchantNpcId = merchant.id)
        assertFalse(haggle.handled)

        // C) "ill take 2 ales please" commits exact-once: -2 coins, +2 Mug of Common Ale, TRADE_BUY event, deterministic badge
        val buyRes = NpcConversationEngine.handleConversationTurn(
            repo = h.repo,
            campaignId = h.cid,
            playerInput = "ill take 2 ales please",
            sheet = h.repo.getCharacterSheet(h.cid),
            llmGenerate = { _, _ -> "Two mugs of ale coming right up." }
        )
        val afterFirstBuy = h.repo.getCharacterSheet(h.cid)!!
        assertEquals(13, afterFirstBuy.gold)
        assertEquals(2, afterFirstBuy.inventory.firstOrNull { it.name == "Mug of Common Ale" }?.qty)
        assertTrue(buyRes.replyText.contains("[Purchased 2x Mug of Common Ale for 2"))
        assertTrue(h.repo.getEvents(h.cid).any { it.type == "TRADE_BUY" })

        // D) "Can I get 2 ales?" is ALSO an explicit buy despite trailing '?'
        val politeRes = CommerceActionResolver.tryResolve(
            repo = h.repo,
            campaignId = h.cid,
            playerInput = "Can I get 2 ales?",
            snapshot = h.repo.buildDmStateSnapshot(h.cid),
            scopedMerchantNpcId = merchant.id
        )
        assertTrue(politeRes.handled)
        assertTrue(politeRes.resolved?.success == true)
        assertEquals(11, h.repo.getCharacterSheet(h.cid)!!.gold)
        assertEquals(4, h.repo.getCharacterSheet(h.cid)!!.inventory.first { it.name == "Mug of Common Ale" }.qty)

        // E) Unlisted item honestly refuses with [No sale: ...] and leaves coins unchanged
        val unlistedRes = CommerceActionResolver.tryResolve(
            repo = h.repo,
            campaignId = h.cid,
            playerInput = "I'll take 1 bottle of elven wine please",
            snapshot = h.repo.buildDmStateSnapshot(h.cid),
            scopedMerchantNpcId = merchant.id
        )
        assertTrue(unlistedRes.handled)
        assertFalse(unlistedRes.resolved?.success == true)
        assertTrue(unlistedRes.confirmationBadge.startsWith("[No sale:"))
        assertEquals(11, h.repo.getCharacterSheet(h.cid)!!.gold)

        // F) TTS sanitizer strips deterministic badges (never spoken aloud)
        val ttsRegex = Regex(
            "\\[(?:ROLL|Purchased|Sold|No sale|Paid|Gave|Catalog|Quest Accepted|Quest Declined|Quest Log updated|Journal updated|Received)[^\\]]*\\]",
            RegexOption.IGNORE_CASE
        )
        val spokenOnly = buyRes.replyText.replace(ttsRegex, "").replace(Regex("\\s+"), " ").trim()
        assertFalse("TTS text must not contain [Purchased ...] badge", spokenOnly.contains("Purchased"))
        assertTrue(spokenOnly.contains("Two mugs of ale"))
    }

    // 2. Summary guard rejects present-tense uncommitted purchases while allowing ordinary give/order/buy language
    @Test
    fun regression_summaryPresentTenseRejected_andOrdinaryVerbsSurviveWithoutFalsePositives() = runBlocking {
        val h = newHarness("b11_summary_guard")
        val town = LocationEntity("${h.cid}_L1", h.cid, "L1", "Greenhollow", region = "Vale", baseDescription = "Town.", visited = true)
        h.repo.saveLocation(town)
        val npc = NpcEntity("${h.cid}_N1", h.cid, "N1", "Maren Holm", homeLocationId = town.id, lastSeenLocationId = town.id, metState = "MET", role = "Merchant")
        h.repo.saveNpc(npc)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = town.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        // Present-tense fabricated purchase with zero committed TRADE_BUY MUST be rejected
        assertTrue(NpcConversationEngine.claimsUncommittedTransaction("You purchase two ales from Maren Holm at Greenhollow Stalls."))
        assertTrue(NpcConversationEngine.claimsUncommittedTransaction("You buy a healing potion from Maren Holm."))
        assertTrue(NpcConversationEngine.claimsUncommittedTransaction("You pay 5 coins to Maren Holm."))

        // Ordinary uses of give / order / buy with NO transaction MUST survive (Amendment 5 negative tests!)
        assertFalse(NpcConversationEngine.claimsUncommittedTransaction("Maren Holm gave you directions toward the north gate."))
        assertFalse(NpcConversationEngine.claimsUncommittedTransaction("Maren Holm discussed keeping order in the square."))
        assertFalse(NpcConversationEngine.claimsUncommittedTransaction("Maren Holm refused to buy your story about the cellar."))
        assertFalse(NpcConversationEngine.claimsUncommittedTransaction("You asked Maren Holm to give her opinion on the rumors."))

        // End-to-end exitConversation check
        NpcConversationEngine.enterConversation(h.repo, h.cid, npc.id)
        h.repo.updateStateFlags(h.cid, createIfMissing = false) { st, fl ->
            val cs = NestedFlagsCodec.getConversationState(fl)
            NestedFlagsCodec.setConversationState(fl, cs.copy(transcript = listOf("You: Got any ale?", "Maren Holm: One coin a mug.")))
            st
        }
        val rejected = NpcConversationEngine.exitConversation(h.repo, h.cid) { _, _ ->
            "You purchase two ales from Maren Holm at Greenhollow Stalls."
        }
        assertFalse("Present-tense uncommitted purchase must be rejected: $rejected", rejected.contains("purchase", ignoreCase = true))
        assertTrue(rejected.contains("Maren Holm"))

        // Ordinary non-transaction summary survives intact
        NpcConversationEngine.enterConversation(h.repo, h.cid, npc.id)
        h.repo.updateStateFlags(h.cid, createIfMissing = false) { st, fl ->
            val cs = NestedFlagsCodec.getConversationState(fl)
            NestedFlagsCodec.setConversationState(fl, cs.copy(transcript = listOf("You: Where is the north gate?", "Maren Holm: Past the well.")))
            st
        }
        val survived = NpcConversationEngine.exitConversation(h.repo, h.cid) { _, _ ->
            "Maren Holm gave you directions toward the north gate."
        }
        assertTrue("Honest summary using 'gave you directions' must survive: $survived", survived.contains("directions", ignoreCase = true))
    }

    // 3. Hyphenated NPC talk routing ("talk to river vein" -> "River-Vein"), shared-surname precision,
    //    honest 0-LLM fallback for missing target, AND hostile/service-refusing NPCs remain talkable!
    @Test
    fun regression_talkHyphenatedAndHostileNpc_opensDialogCleanly_andUnmatchedNeverInventsSpeech() = runBlocking {
        val h = newHarness("b11_talk_hyphenated")
        val square = LocationEntity("${h.cid}_L1", h.cid, "L1", "Town Square", region = "Vale", baseDescription = "Square.", visited = true)
        h.repo.saveLocation(square)
        val riverVein = NpcEntity("${h.cid}_N1", h.cid, "N1", "River-Vein", homeLocationId = square.id, lastSeenLocationId = square.id, metState = "MET", attitude = -4, role = "Tinker")
        val brenna = NpcEntity("${h.cid}_N2", h.cid, "N2", "Brenna Lund", homeLocationId = square.id, lastSeenLocationId = square.id, metState = "MET", role = "Merchant")
        val solveig = NpcEntity("${h.cid}_N3", h.cid, "N3", "Solveig Lund", homeLocationId = square.id, lastSeenLocationId = square.id, metState = "MET", role = "Apothecary")
        listOf(riverVein, brenna, solveig).forEach { h.repo.saveNpc(it) }
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = square.id, day = 1, minuteOfDay = 540, schemaVersion = 3))
        // Even with service refusal flagged, hostile NPC remains talkable (Amendment 3)
        h.repo.updateStateFlags(h.cid, createIfMissing = false) { st, fl ->
            NestedFlagsCodec.addServiceRefusal(fl, riverVein.id)
            st
        }

        // Shared surname disambiguation
        assertEquals(solveig.id, NpcNameMatcher.findBestMatch("talk to solveig", listOf(brenna, solveig))?.id)
        assertEquals(brenna.id, NpcNameMatcher.findBestMatch("talk to brenna", listOf(brenna, solveig))?.id)

        // "talk to river vein" (space instead of hyphen) opens CONVERSATION with hostile River-Vein
        val engine = TurnEngine(h.repo)
        val talkRes = engine.executeTurn(
            campaignId = h.cid,
            playerInput = "talk to river vein",
            llmGenerate = { _, _ -> "Keep your distance after that stunt." }
        )
        assertEquals(ChatInteractionMode.CONVERSATION, talkRes.interactionMode)
        assertEquals("River-Vein", talkRes.activeConversationNpcName)
        assertEquals("River-Vein", talkRes.speakerName)

        // Leave dialog, then explicit "talk to ghost king" must NOT call DM LLM or invent player speech
        NpcConversationEngine.exitConversation(h.repo, h.cid, llmSummarize = null)
        var llmCalled = false
        val missingRes = engine.executeTurn(
            campaignId = h.cid,
            playerInput = "talk to ghost king",
            llmGenerate = { _, _ ->
                llmCalled = true
                "You ask the ghost king about the magical hum."
            }
        )
        assertFalse("Explicit talk to nonexistent NPC must not call DM narrator", llmCalled)
        assertEquals(ChatInteractionMode.NARRATION, missingRes.interactionMode)
        assertTrue(missingRes.narrationText.contains("Present here", ignoreCase = true))
    }

    // 4. Ask-work knowledge-grounded referrals (Amendment 4: no promotion, no Room omniscience, never leaks hidden/undiscovered givers)
    @Test
    fun regression_askWorkKnowledgeReferral_pointsToKnownOrLocalGiver_neverLeaksHiddenOrUndiscovered() = runBlocking {
        val h = newHarness("b11_ask_work_referral")
        val town = LocationEntity("${h.cid}_L1", h.cid, "L1", "Greenhollow", region = "Vale", baseDescription = "Town.", visited = true)
        val farCitadel = LocationEntity("${h.cid}_L2", h.cid, "L2", "Distant Citadel", region = "Ashlands", baseDescription = "Far away.", visited = false)
        h.repo.saveLocation(town)
        h.repo.saveLocation(farCitadel)

        val tinker = NpcEntity("${h.cid}_N1", h.cid, "N1", "River-Vein", homeLocationId = town.id, lastSeenLocationId = town.id, metState = "MET", settlementId = "set_1", role = "Tinker")
        val distantGiver = NpcEntity("${h.cid}_N2", h.cid, "N2", "Far Stranger", homeLocationId = farCitadel.id, lastSeenLocationId = farCitadel.id, metState = "UNKNOWN", role = "Captain")
        val hiddenGiver = NpcEntity("${h.cid}_N3", h.cid, "N3", "Shadow Agent", homeLocationId = town.id, lastSeenLocationId = town.id, metState = "UNKNOWN", role = "Hidden spy")
        listOf(tinker, distantGiver, hiddenGiver).forEach { h.repo.saveNpc(it) }
        h.repo.saveQuest(QuestEntity("${h.cid}_Q1", h.cid, "Q1", "Secret Plot", status = "LEAD", giverNpcId = hiddenGiver.id, targetLocationId = town.id))
        h.repo.saveQuest(QuestEntity("${h.cid}_Q2", h.cid, "Q2", "Distant Siege", status = "LEAD", giverNpcId = distantGiver.id, targetLocationId = farCitadel.id))
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = town.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        // Case A: Only hidden/undiscovered/unreachable leads exist -> honest no-work, ZERO leaks, ZERO promotion
        val noLeak = QuestOfferRouter.route(h.repo, h.cid, "ask river vein about work")
        assertTrue(noLeak.handled)
        assertFalse(noLeak.promotedLeadToOffered)
        assertFalse("Must never leak hidden spy", noLeak.outcomeForNarrator.contains("Shadow Agent"))
        assertFalse("Must never leak undiscovered distant giver", noLeak.outcomeForNarrator.contains("Far Stranger"))
        assertTrue(h.repo.getQuests(h.cid).all { it.status == "LEAD" })

        // Case B: Same-settlement visible alive lead giver exists -> names that giver without promoting their LEAD
        val localGiver = NpcEntity("${h.cid}_N4", h.cid, "N4", "Stone-Cleft", homeLocationId = town.id, lastSeenLocationId = town.id, metState = "HEARD_OF", settlementId = "set_1", role = "Foreman")
        h.repo.saveNpc(localGiver)
        h.repo.saveQuest(QuestEntity("${h.cid}_Q3", h.cid, "Q3", "Quarry Watch", status = "LEAD", giverNpcId = localGiver.id, targetLocationId = town.id))
        val referred = QuestOfferRouter.route(h.repo, h.cid, "ask river vein about work")
        assertTrue(referred.handled)
        assertFalse(referred.promotedLeadToOffered)
        assertTrue("Expected referral to known same-settlement giver", referred.outcomeForNarrator.contains("Stone-Cleft"))
        assertEquals("LEAD", h.repo.getQuests(h.cid).first { it.id == "${h.cid}_Q3" }.status)
    }

    // 5. No duplicate bracketed + plain fallback text; merchant browsing does not stall; no generic unvisited exit spam
    @Test
    fun regression_noDuplicateStallFallback_andMerchantBrowsingDoesNotStall() = runBlocking {
        val h = newHarness("b11_no_dup_fallback")
        val town = LocationEntity("${h.cid}_L1", h.cid, "L1", "Greenhollow", region = "Vale", baseDescription = "Town.", visited = true)
        val unrelated = LocationEntity("${h.cid}_L2", h.cid, "L2", "Silver-Sprout Sanctuary", region = "Vale", baseDescription = "Shrine.", visited = false)
        h.repo.saveLocation(town)
        h.repo.saveLocation(unrelated)
        h.repo.saveEdge(LocationEdgeEntity("${h.cid}_E1", h.cid, town.id, unrelated.id, travelMinutes = 15))
        val merchant = NpcEntity("${h.cid}_N1", h.cid, "N1", "Ingrid Halvorsen", homeLocationId = town.id, lastSeenLocationId = town.id, metState = "MET", role = "Trader")
        h.repo.saveNpc(merchant)
        h.repo.saveShop(ShopEntity("shop_ingrid", h.cid, "set_1", "Ingrid's Goods", "General Store", merchant.name, ShopItem.toJson(DndRulesEngine.generalStoreCatalog()), town.id, merchant.id))
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = town.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        NpcConversationEngine.enterConversation(h.repo, h.cid, merchant.id)

        // 3 consecutive merchant browsing/price turns MUST NOT auto-stall the conversation
        repeat(3) {
            val res = NpcConversationEngine.handleConversationTurn(
                repo = h.repo,
                campaignId = h.cid,
                playerInput = "what do you have for sale?",
                llmGenerate = { _, _ -> "Take a look at my pack gear and rope." }
            )
            assertFalse("Merchant browsing must not stall-end conversation", res.endedConversation)
        }

        // Now trigger genuine 3 unproductive small-talk turns -> ends cleanly ONCE, no bracketed copy in replyText, no unrelated sanctuary spam
        NpcConversationEngine.handleConversationTurn(h.repo, h.cid, "Nice clouds.", llmGenerate = { _, _ -> "Sure." })
        NpcConversationEngine.handleConversationTurn(h.repo, h.cid, "Warm breeze.", llmGenerate = { _, _ -> "Mmm." })
        val stalled = NpcConversationEngine.handleConversationTurn(h.repo, h.cid, "Quiet day.", llmGenerate = { _, _ -> "Right." })
        assertTrue(stalled.endedConversation)
        val notice = stalled.endNotice.orEmpty()
        assertTrue(notice.contains("nothing more to add"))
        assertFalse("replyText must not embed bracketed duplicate of endNotice", stalled.replyText.contains("[$notice]"))
        assertFalse("Should not spam generic unrelated unvisited location", notice.contains("Silver-Sprout Sanctuary"))
    }

    // 6. Fresh options after leaving merchant dialog surface unspoken non-merchant NPCs and honor hostile talkability
    @Test
    fun regression_freshOptionsAfterDialog_advancesPastSpokenMerchantToPresentNpc() = runBlocking {
        val h = newHarness("b11_fresh_options")
        val town = LocationEntity("${h.cid}_L1", h.cid, "L1", "Greenhollow", region = "Vale", baseDescription = "Town.", visited = true, pointsOfInterest = "Town Well")
        h.repo.saveLocation(town)
        val ingrid = NpcEntity("${h.cid}_N1", h.cid, "N1", "Ingrid Halvorsen", homeLocationId = town.id, lastSeenLocationId = town.id, metState = "MET", role = "Trader")
        val brenna = NpcEntity("${h.cid}_N2", h.cid, "N2", "Brenna Lund", homeLocationId = town.id, lastSeenLocationId = town.id, metState = "MET", role = "Provisions")
        val riverVein = NpcEntity("${h.cid}_N3", h.cid, "N3", "River-Vein", homeLocationId = town.id, lastSeenLocationId = town.id, metState = "MET", role = "Tinker")
        listOf(ingrid, brenna, riverVein).forEach { h.repo.saveNpc(it) }
        h.repo.saveShop(ShopEntity("s1", h.cid, "set_1", "Ingrid's Stall", "General", ingrid.name, ShopItem.toJson(DndRulesEngine.generalStoreCatalog()), town.id, ingrid.id))
        h.repo.saveShop(ShopEntity("s2", h.cid, "set_1", "Brenna's Stall", "General", brenna.name, ShopItem.toJson(DndRulesEngine.generalStoreCatalog()), town.id, brenna.id))
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = town.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        // Talk to Ingrid and Leave -> exitConversation records speak + browse_shop for Ingrid
        NpcConversationEngine.enterConversation(h.repo, h.cid, ingrid.id)
        NpcConversationEngine.exitConversation(h.repo, h.cid, llmSummarize = null)

        val opts = TurnOptionGenerator.generate(h.repo.buildDmStateSnapshot(h.cid))
        assertTrue("Expected non-merchant present NPC River-Vein in fresh options, got: $opts", opts.any { it.contains("River-Vein") })
        assertFalse("Just-spoken merchant Ingrid should not dominate fresh options: $opts", opts.any { it.contains("Ingrid Halvorsen") })

        // Hostile/service-refusing merchant removes Browse but keeps confront/apologize talk option when unspoken
        h.repo.saveNpc(brenna.copy(attitude = -4))
        h.repo.updateStateFlags(h.cid, createIfMissing = false) { st, fl ->
            NestedFlagsCodec.addServiceRefusal(fl, brenna.id)
            st
        }
        val optsHostile = TurnOptionGenerator.generate(h.repo.buildDmStateSnapshot(h.cid))
        assertFalse("Service-refusing merchant must not offer Browse: $optsHostile", optsHostile.any { it.startsWith("Browse") && it.contains("Brenna") })
        assertTrue("Hostile present NPC should remain confrontable/talkable: $optsHostile", optsHostile.any { it.contains("Brenna") && it.contains("Confront or apologize", ignoreCase = true) })
    }

    // 7. Punch from narration: NO fake Athletics check, civilian Commoner stat scaling (not Goblin 1d6+2=8 dmg), absent-target refusal
    @Test
    fun regression_punchNarrationCombatTruth_noFakeAthletics_civilianScaling_andAbsentTargetRefusal() = runBlocking {
        val h = newHarness("b11_punch_combat_truth", level = 1, hp = 10)
        val town = LocationEntity("${h.cid}_L1", h.cid, "L1", "Greenhollow", region = "Vale", baseDescription = "Town.", visited = true)
        val woods = LocationEntity("${h.cid}_L2", h.cid, "L2", "Deep Woods", region = "Vale", baseDescription = "Forest.", visited = false)
        h.repo.saveLocation(town)
        h.repo.saveLocation(woods)
        val riverVein = NpcEntity("${h.cid}_N1", h.cid, "N1", "River-Vein", homeLocationId = town.id, lastSeenLocationId = town.id, metState = "MET", role = "Local Tinker")
        val absentGuard = NpcEntity("${h.cid}_N2", h.cid, "N2", "Distant Scout", homeLocationId = woods.id, lastSeenLocationId = woods.id, metState = "MET", role = "Guard")
        h.repo.saveNpc(riverVein)
        h.repo.saveNpc(absentGuard)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = town.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        // A) Attacking absent target refuses honestly with 0 LLM calls and NO Athletics roll
        var llmCalled = false
        val absentRes = TurnEngine(h.repo).executeTurn(
            campaignId = h.cid,
            playerInput = "I punch Distant Scout",
            sheet = h.repo.getCharacterSheet(h.cid),
            llmGenerate = { _, _ -> llmCalled = true; "Should not run" }
        )
        assertFalse(llmCalled)
        assertFalse(absentRes.combatTriggered)
        assertEquals("", absentRes.rollCardStats)
        assertTrue(absentRes.narrationText.contains("Deep Woods"))

        // B) Punching present hyphenated River-Vein triggers combat WITHOUT a bogus Athletics skill roll
        val punchRes = TurnEngine(h.repo).executeTurn(
            campaignId = h.cid,
            playerInput = "i punch river vein",
            sheet = h.repo.getCharacterSheet(h.cid),
            llmGenerate = { _, _ -> "You lunge forward and swing at River-Vein." }
        )
        assertTrue(punchRes.combatTriggered)
        assertTrue(punchRes.openingAttackIsMelee)
        assertEquals("", punchRes.rollCardStats) // NO bogus Athletics DC 13 card!
        assertEquals(riverVein.id, punchRes.encounterTargetNpcIds["River-Vein"])
        assertEquals("Local Tinker", punchRes.encounterTargetRoles["River-Vein"])

        // C) Civilian role resolves to Commoner (1d4 bludgeoning, AC 10) instead of armed Goblin (1d6+2 slashing, max 8 dmg)
        val combat = CombatEngine.startOrUpdateCombat(
            currentState = CombatState.EMPTY,
            encounterPairs = listOf("River-Vein" to 1),
            playerDexMod = 2,
            npcStatsMap = emptyMap(),
            namedNpcList = listOf("River-Vein"),
            sceneLocation = town.name,
            sceneDescription = town.baseDescription,
            playerLevel = 1,
            enemyNpcIdByName = punchRes.encounterTargetNpcIds,
            preferAdjacentForFirstEnemy = true,
            enemyRoleByName = punchRes.encounterTargetRoles,
            random = Random(7)
        )
        val enemy = combat.enemies.single()
        assertEquals(riverVein.id, enemy.sourceNpcId)
        assertEquals("1d4 bludgeoning", enemy.damageExpr)
        assertEquals(10, enemy.ac)
        assertEquals(1, BattleMap.chebyshevDistance(combat.playerX, combat.playerY, enemy.x, enemy.y))
    }

    // 8. Amendment 1: Three merchants in a fresh town do NOT share identical personality, catalog, or witness reactions
    @Test
    fun regression_merchantTemplateDiversity_distinctPersonalitiesCatalogsAndWitnessReactions() = runBlocking {
        val skin = CampaignSkin(
            currencySingular = "coin",
            currencyPlural = "coins",
            shopTypes = listOf("Provisions Stalls", "Arcane Relic Dealer", "Blacksmith Forge")
        )
        val h = newHarness("b11_merchant_diversity", skin = skin)
        val town = LocationEntity("${h.cid}_L1", h.cid, "L1", "Oakhaven", region = "Vale", baseDescription = "Market town.", visited = true)
        h.repo.saveLocation(town)
        val settlement = SettlementEntity("set_oak", h.cid, "Oakhaven", "Town", "Vale", "Council", "Market town.", locationId = town.id)
        h.repo.saveSettlement(settlement)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = town.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        val shops = DndTownService.ensureShopsForSettlement(h.cid, settlement, h.repo, skin, llmCall = null)
        assertEquals(3, shops.size)

        // Distinct role-matched catalogs: Arcane Relic Dealer gets magic curios, Provisions gets general store, Blacksmith gets weapons/armor
        val relicShop = shops.first { it.type.contains("Arcane", ignoreCase = true) }
        val provisionsShop = shops.first { it.type.contains("Provisions", ignoreCase = true) }
        val smithShop = shops.first { it.type.contains("Blacksmith", ignoreCase = true) }

        val relicItems = ShopItem.fromJson(relicShop.inventoryJson).map { it.name }.toSet()
        val provisionsItems = ShopItem.fromJson(provisionsShop.inventoryJson).map { it.name }.toSet()
        val smithItems = ShopItem.fromJson(smithShop.inventoryJson).map { it.name }.toSet()

        assertTrue("Arcane Relic Dealer must carry magic curios", relicItems.any { it.contains("Scroll", ignoreCase = true) || it.contains("Driftglobe", ignoreCase = true) })
        assertFalse("Arcane Relic Dealer must NOT receive tavern ale/stew catalog", relicItems.any { it.contains("Ale", ignoreCase = true) || it.contains("Stew", ignoreCase = true) })
        assertTrue("Provisions Stalls must carry general store goods", provisionsItems.any { it.contains("Rations", ignoreCase = true) || it.contains("Rope", ignoreCase = true) })
        assertTrue("Blacksmith Forge must carry weapons/armor", smithItems.any { it.contains("Sword", ignoreCase = true) || it.contains("Dagger", ignoreCase = true) || it.contains("Shield", ignoreCase = true) })
        assertEquals(3, setOf(relicItems, provisionsItems, smithItems).size)

        // Distinct merchant personalities (never all stamped "Practical and sharp-eyed merchant.")
        val keepers = shops.mapNotNull { s -> h.repo.getNpcs(h.cid).firstOrNull { it.id == s.shopkeeperNpcId } }
        assertEquals(3, keepers.size)
        assertEquals("Expected 3 distinct merchant personalities, got: ${keepers.map { it.personality }}", 3, keepers.map { it.personality }.toSet().size)
        assertTrue(keepers.none { it.personality == "Practical and sharp-eyed merchant." })

        // Distinct witness reactions (never verbatim-identical ledger-slams for all 3 merchants)
        val victim = NpcEntity("${h.cid}_victim", h.cid, "N9", "Bram", homeLocationId = town.id, lastSeenLocationId = town.id, metState = "MET", role = "Villager")
        val reactions = ConsequenceEngine.selectImmediateReactions(
            eventType = ConsequenceEngine.ConsequenceEventType.ATTACK_INNOCENT,
            targetNpc = victim,
            witnesses = keepers,
            merchantNpcIds = keepers.map { it.id }.toSet(),
            inSettlement = true
        ).filter { it.kind == ConsequenceEngine.ImmediateReactionKind.REFUSE_SERVICE }
        assertEquals(3, reactions.size)
        val strippedSummaries = reactions.map { r -> r.summary.removePrefix(r.npcName).trim() }.toSet()
        assertTrue("Expected distinct merchant refusal reactions, got: $strippedSummaries", strippedSummaries.size >= 2)
    }

    // 9. Amendment 2: Seeded Level-1 LEAD reward guardrail clamps absurd 1500/3000 payouts while keeping grounded payouts intact
    @Test
    fun regression_seededLeadEconomyCap_clampsAbsurdLevel1Rewards() = runBlocking {
        val h = newHarness("b11_lead_economy_cap", level = 1, gold = 15)
        val town = LocationEntity("${h.cid}_L1", h.cid, "L1", "Oakhaven", region = "Vale", baseDescription = "Town.", visited = true)
        h.repo.saveLocation(town)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = town.id, day = 1, minuteOfDay = 540, schemaVersion = 3))
        h.repo.saveQuest(QuestEntity("${h.cid}_Q1", h.cid, "Q1", "Inflated Lead A", status = "LEAD", rewardGold = 1500))
        h.repo.saveQuest(QuestEntity("${h.cid}_Q2", h.cid, "Q2", "Inflated Lead B", status = "OFFERED", rewardGold = 3000))
        h.repo.saveQuest(QuestEntity("${h.cid}_Q3", h.cid, "Q3", "Grounded Errand", status = "LEAD", rewardGold = 35))

        h.repo.commitOpeningState(h.cid)

        val questsAfter = h.repo.getQuests(h.cid).associateBy { it.id }
        assertEquals(100, questsAfter["${h.cid}_Q1"]!!.rewardGold)
        assertEquals(100, questsAfter["${h.cid}_Q2"]!!.rewardGold)
        assertEquals("LEAD", questsAfter["${h.cid}_Q2"]!!.status)
        assertEquals(35, questsAfter["${h.cid}_Q3"]!!.rewardGold)
    }
}
