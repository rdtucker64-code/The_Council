package com.dmgallery.campfire

import android.content.Context
import android.content.ContextWrapper
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.dmgallery.campfire.dnd.CommerceActionResolver
import com.dmgallery.campfire.dnd.ConsequenceEngine
import com.dmgallery.campfire.dnd.FactionStandingPolicy
import com.dmgallery.campfire.dnd.QuestOfferRouter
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.random.Random

/**
 * Phase B — Consequence Engine + Folded Phase A Live-Test Fixes acceptance & regression suite.
 *
 * Tests assert committed Room state, ledger deltas, prompt contracts, and meaning — never exact
 * prose narration or fixture proper nouns as behavior.
 */
class PhaseBConsequenceEngineTest {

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

    private data class Harness(
        val cid: String,
        val repo: StoryRepository,
        val storyDao: InMemoryStoryDao,
        val kbDao: InMemoryKbEntryDao,
        val campDao: InMemoryCampaignDao,
        val charDao: InMemoryCharacterDao,
        val settlementDao: InMemorySettlementDao,
        val shopDao: LocalInMemoryShopDao
    )

    private fun newHarness(cid: String, skin: CampaignSkin = CampaignSkin.defaultFantasy()): Harness {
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
        runBlocking {
            campDao.save(CampaignEntity(cid, "Test World", "Consequence test", 1L, 1L, skinJson = skin.toJson().toString()))
            CampaignAliasResolver.setActiveSkin(cid, skin)
            charDao.save(CharacterEntity(cid, CharacterSheet(name = "Hero", gold = 100).toJson().toString(), 1L))
        }
        return Harness(cid, repo, storyDao, kbDao, campDao, charDao, settlementDao, shopDao)
    }

    @Before
    fun setUp() {
        CampaignAliasResolver.clearActiveSkin()
    }

    @After
    fun tearDown() {
        CampaignAliasResolver.clearActiveSkin()
    }

    // 1. Named regression: old-lady-witness (attacking innocent with witness drops bystander attitude,
    //    applies FLEE/CALL_GUARDS state effects, and suppresses Scribe double-counting)
    @Test
    fun regression_oldLadyWitness_dropsWitnessAttitude_triggersReactions_andSuppressesScribeDoubleCount() = runBlocking {
        val h = newHarness("phase_b_old_lady_witness")
        val square = LocationEntity("${h.cid}_L1", h.cid, "L1", "Market Square", "Town", "Busy square.", visited = true)
        val alley = LocationEntity("${h.cid}_L2", h.cid, "L2", "Side Alley", "Town", "Quiet lane.", visited = false)
        h.repo.saveLocation(square)
        h.repo.saveLocation(alley)
        h.repo.saveEdge(LocationEdgeEntity("${h.cid}_E1", h.cid, square.id, alley.id, travelMinutes = 5))

        val fac = FactionEntity("${h.cid}_F1", h.cid, "F1", "Civic Watch", standing = 0)
        h.repo.saveFaction(fac)
        h.settlementDao.save(
            SettlementEntity(
                id = "${h.cid}_S1",
                campaignId = h.cid,
                name = "Market Square",
                type = "Town",
                region = "Town",
                controllingFaction = fac.name,
                description = "Bustling town square.",
                locationId = square.id,
                controllingFactionId = fac.id,
                attitude = 0
            )
        )
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = square.id, day = 1, minuteOfDay = 600, schemaVersion = 3))

        val victim = NpcEntity("${h.cid}_N1", h.cid, "N1", "Elder Mara", role = "local elder", homeLocationId = square.id, lastSeenLocationId = square.id, attitude = 0, metState = "MET")
        val witness = NpcEntity("${h.cid}_N2", h.cid, "N2", "Baker Len", role = "baker", homeLocationId = square.id, lastSeenLocationId = square.id, attitude = 1, metState = "MET")
        h.repo.saveNpc(victim)
        h.repo.saveNpc(witness)

        val res = h.repo.recordConsequenceEvent(
            campaignId = h.cid,
            spec = ConsequenceEngine.ConsequenceSpec(
                type = ConsequenceEngine.ConsequenceEventType.ATTACK_INNOCENT,
                summary = "Attacked Elder Mara in broad daylight.",
                targetNpcId = victim.id,
                locationId = square.id,
                idempotencyKey = "attack_enc_01"
            )
        )

        assertTrue("Event must be recorded", res.recorded)
        val victimAfter = h.repo.getNpcs(h.cid).first { it.id == victim.id }
        val witnessAfter = h.repo.getNpcs(h.cid).first { it.id == witness.id }
        assertEquals("Victim attitude should drop by -4", -4, victimAfter.attitude)
        assertEquals("Witness attitude must NOT stay neutral or +2; drops from +1 to -2 (hostile)", -2, witnessAfter.attitude)
        assertEquals("hostile", NoteFormat.attitudeLabel(witnessAfter.attitude))

        // Immediate reactions must have real state effects: witness flees to adjacent location + guard scheduled
        assertTrue(res.immediateReactions.any { it.kind == ConsequenceEngine.ImmediateReactionKind.FLEE })
        assertTrue(res.immediateReactions.any { it.kind == ConsequenceEngine.ImmediateReactionKind.CALL_GUARDS })
        assertEquals("Fleeing witness should move to adjacent exit", alley.id, witnessAfter.lastSeenLocationId)

        val stAfter = h.repo.getState(h.cid)!!
        val flAfter = JSONObject(stAfter.flags)
        assertTrue("Location heat must rise after CALL_GUARDS", NestedFlagsCodec.getLocationHeat(flAfter, square.id) >= 1)
        assertTrue("Guard response must be scheduled in WorldClockEngine", WorldClockEngine.getScheduledEvents(flAfter).any { it.id.startsWith("guard_resp_") })
        assertTrue("Fleeing witness should avoid player", NestedFlagsCodec.getNpcAvoidingUntilDay(flAfter, witness.id) > 1)

        // Faction & settlement standing dropped
        assertEquals(-2, h.repo.getFactions(h.cid).first { it.id == fac.id }.standing)
        assertEquals(-2, h.settlementDao.getById("${h.cid}_S1")!!.attitude)

        // Scribe double-count suppression: Scribe trying to apply -2 attitude on the same turn must be suppressed!
        val scribeJson = """{"notes":[{"kind":"NPC","id":"N2","name":"Baker Len","attitude":-2}]}"""
        h.repo.validateAndApplyScribeJson(h.cid, scribeJson, playerAction = "attack", dmReply = "Baker Len flees.")
        val witnessPostScribe = h.repo.getNpcs(h.cid).first { it.id == witness.id }
        assertEquals("Scribe must NOT double-count ledger-touched witness attitude", -2, witnessPostScribe.attitude)
    }

    // 2. Deterministic classification, false-positive guards, and attack->kill incremental idempotency
    @Test
    fun classification_falsePositives_andIncrementalKillIdempotency() = runBlocking {
        val h = newHarness("phase_b_classification")
        val loc = LocationEntity("${h.cid}_L1", h.cid, "L1", "Crossroads", "Road", "Open road.", visited = true)
        h.repo.saveLocation(loc)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = loc.id, day = 1, minuteOfDay = 600, schemaVersion = 3))

        val neutralCitizen = NpcEntity("${h.cid}_N1", h.cid, "N1", "Tomas", role = "merchant", homeLocationId = loc.id, lastSeenLocationId = loc.id, attitude = 0, metState = "MET")
        val detainedCaptive = neutralCitizen.copy(id = "${h.cid}_N2", status = "DETAINED", attitude = -5)
        val hostileBandit = NpcEntity("${h.cid}_N3", h.cid, "N3", "Raider", role = "bandit", homeLocationId = loc.id, lastSeenLocationId = loc.id, attitude = -3, metState = "MET")
        val witness = NpcEntity("${h.cid}_N4", h.cid, "N4", "Sera", role = "traveler", homeLocationId = loc.id, lastSeenLocationId = loc.id, attitude = 0, metState = "MET")
        h.repo.saveNpc(neutralCitizen)
        h.repo.saveNpc(witness)

        assertEquals(ConsequenceEngine.TargetClassification.INNOCENT, ConsequenceEngine.classifyAttackTarget(neutralCitizen))
        assertEquals(ConsequenceEngine.TargetClassification.INNOCENT, ConsequenceEngine.classifyAttackTarget(detainedCaptive))
        assertEquals(ConsequenceEngine.TargetClassification.HOSTILE_OR_SELF_DEFENSE, ConsequenceEngine.classifyAttackTarget(hostileBandit))
        assertEquals(ConsequenceEngine.TargetClassification.HOSTILE_OR_SELF_DEFENSE, ConsequenceEngine.classifyAttackTarget(null))
        assertEquals(ConsequenceEngine.TargetClassification.HOSTILE_OR_SELF_DEFENSE, ConsequenceEngine.classifyAttackTarget(neutralCitizen, enemyInitiatedFirst = true))

        // False-positive guard checks
        assertTrue(ConsequenceEngine.isHypotheticalOrNegated("What if I attack the guard?"))
        assertTrue(ConsequenceEngine.isHypotheticalOrNegated("I refuse to steal from him."))
        assertTrue(ConsequenceEngine.isHypotheticalOrNegated("He threatened the baker yesterday."))
        assertFalse(ConsequenceEngine.isHypotheticalOrNegated("I punch the merchant in the jaw."))

        // Idempotency: duplicate attack key deduplicates cleanly
        val atk1 = h.repo.recordConsequenceEvent(
            h.cid,
            ConsequenceEngine.ConsequenceSpec(
                type = ConsequenceEngine.ConsequenceEventType.ATTACK_INNOCENT,
                summary = "Attacked Tomas.",
                targetNpcId = neutralCitizen.id,
                locationId = loc.id,
                idempotencyKey = "attack_enc42"
            )
        )
        val atkDup = h.repo.recordConsequenceEvent(
            h.cid,
            ConsequenceEngine.ConsequenceSpec(
                type = ConsequenceEngine.ConsequenceEventType.ATTACK_INNOCENT,
                summary = "Attacked Tomas again.",
                targetNpcId = neutralCitizen.id,
                locationId = loc.id,
                idempotencyKey = "attack_enc42"
            )
        )
        assertTrue(atk1.recorded)
        assertTrue(atkDup.deduplicated)
        assertEquals(-3, h.repo.getNpcs(h.cid).first { it.id == witness.id }.attitude)

        // Incremental kill on same encounterId applies ONLY incremental witness delta (-5 - (-3) = -2 -> total -5, NOT -8!)
        val killRes = h.repo.recordConsequenceEvent(
            h.cid,
            ConsequenceEngine.ConsequenceSpec(
                type = ConsequenceEngine.ConsequenceEventType.KILL_INNOCENT,
                summary = "Killed Tomas.",
                targetNpcId = neutralCitizen.id,
                locationId = loc.id,
                explicitWitnessIds = listOf(witness.id),
                idempotencyKey = "kill_enc42"
            )
        )
        assertTrue(killRes.recorded)
        assertEquals("DEAD", h.repo.getNpcs(h.cid).first { it.id == neutralCitizen.id }.status)
        assertEquals("Kill after attack on same encounter must apply incremental witness delta (-5 total, not -8)", -5, h.repo.getNpcs(h.cid).first { it.id == witness.id }.attitude)
    }

    // 3. Faction thresholds: hostile pricing/quest withdrawal/entry-only block (never traps inside),
    //    recovery at >= -1, allied discount/shelter, and sell-price anti-arbitrage
    @Test
    fun factionThresholds_pricingAntiArbitrage_questWithdrawalProtection_andHostileDoorsNeverTrapInside() = runBlocking {
        val h = newHarness("phase_b_faction_thresholds")
        val wilds = LocationEntity("${h.cid}_L0", h.cid, "L0", "Outer Road", "Border", "Dusty trail.", visited = true, dangerLevel = 0)
        val fort = LocationEntity("${h.cid}_L1", h.cid, "L1", "Iron Bastion", "Border", "Walled fort.", visited = true, dangerLevel = 3)
        h.repo.saveLocation(wilds)
        h.repo.saveLocation(fort)
        h.repo.saveEdge(LocationEdgeEntity("${h.cid}_E1", h.cid, wilds.id, fort.id, travelMinutes = 15))
        h.repo.saveEdge(LocationEdgeEntity("${h.cid}_E2", h.cid, fort.id, wilds.id, travelMinutes = 15))

        val fac = FactionEntity("${h.cid}_F1", h.cid, "F1", "Iron Guild", standing = -2)
        h.repo.saveFaction(fac)
        h.settlementDao.save(
            SettlementEntity("${h.cid}_S1", h.cid, "Iron Bastion", "Town", "Border", fac.name, "Fort town.", locationId = fort.id, controllingFactionId = fac.id)
        )
        val keeper = NpcEntity("${h.cid}_N1", h.cid, "N1", "Quartermaster", role = "merchant", factionId = fac.id, homeLocationId = fort.id, lastSeenLocationId = fort.id, metState = "MET")
        h.repo.saveNpc(keeper)
        val itemsJson = JSONArray().put(JSONObject().put("name", "Field Kit").put("costGp", 20).put("category", "Gear")).toString()
        h.shopDao.save(ShopEntity("${h.cid}_SH1", h.cid, "${h.cid}_S1", "Guild Depot", "Supply", keeper.name, itemsJson, locationId = fort.id, shopkeeperNpcId = keeper.id))

        val leadQ = QuestEntity("${h.cid}_Q1", h.cid, "Q1", "Escort Convoy", status = "LEAD", giverNpcId = keeper.id, targetLocationId = fort.id)
        val activeQ = QuestEntity("${h.cid}_Q2", h.cid, "Q2", "Active Delivery", status = "ACTIVE", giverNpcId = keeper.id, targetLocationId = fort.id)
        h.repo.saveQuest(leadQ)
        h.repo.saveQuest(activeQ)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = fort.id, day = 1, minuteOfDay = 600, schemaVersion = 3))

        // Drop faction standing to -4 (HOSTILE)
        val dropRes = h.repo.recordConsequenceEvent(
            h.cid,
            ConsequenceEngine.ConsequenceSpec(
                type = ConsequenceEngine.ConsequenceEventType.HARM_SETTLEMENT,
                summary = "Sabotaged guild depot.",
                targetFactionId = fac.id,
                targetSettlementId = "${h.cid}_S1",
                locationId = fort.id,
                allowWitnesses = false
            )
        )
        assertEquals(-4, h.repo.getFactions(h.cid).first { it.id == fac.id }.standing)
        assertEquals("LEAD quest must be withdrawn at hostile standing", "WITHDRAWN", h.repo.getQuests(h.cid).first { it.id == leadQ.id }.status)
        assertEquals("ACTIVE quest must remain protected at hostile standing", "ACTIVE", h.repo.getQuests(h.cid).first { it.id == activeQ.id }.status)
        assertTrue(dropRes.withdrawnQuestTitles.contains("Escort Convoy"))
        assertTrue("WITHDRAWN quest must be excluded from journal", h.repo.getJournalQuests(h.cid).none { it.rawQuestId == leadQ.id })

        // Hostile pricing: 20 * 1.50 = 30; Sell stays strictly floor(20 * 0.5) = 10 (no arbitrage!)
        val hostileSnap = h.repo.buildDmStateSnapshot(h.cid)
        val kitHostile = hostileSnap.presentShops.first().effectiveCatalog.first()
        assertEquals(20, kitHostile.baseCostGp)
        assertEquals(30, kitHostile.effectiveBuyPrice)
        assertEquals(10, CommerceActionResolver.computeDeterministicSellPrice("Field Kit", hostileSnap.presentShops))

        // Leaving hostile settlement MUST succeed (never trap player inside!)
        val leaveRes = TieredMapEngine.travelToLocation(h.repo, h.cid, wilds.id, CampaignSkin.defaultFantasy(), Random(1))
        assertTrue("Player inside hostile settlement must ALWAYS be allowed to exit", leaveRes.moved)
        assertEquals(wilds.id, h.repo.getState(h.cid)!!.currentLocationId)

        // Re-entering hostile settlement from outside MUST be blocked (and trigger border ambush off cooldown)
        val reenterRes = TieredMapEngine.travelToLocation(h.repo, h.cid, fort.id, CampaignSkin.defaultFantasy(), Random(1))
        assertFalse("Hostile faction must block entry from outside", reenterRes.moved)
        assertTrue("First blocked entry off cooldown should trigger border confrontation", reenterRes.roadEncounter.triggered)

        // Second immediate re-entry attempt is still blocked, but ambush respects 2-day cooldown
        val reenterCooldownRes = TieredMapEngine.travelToLocation(h.repo, h.cid, fort.id, CampaignSkin.defaultFantasy(), Random(1))
        assertFalse(reenterCooldownRes.moved)
        assertFalse("Border ambush must respect 2-day cooldown", reenterCooldownRes.roadEncounter.triggered)

        // Recover faction standing to +4 (ALLIED) -> withdrawn quest restores to LEAD, buy price drops to 15 (0.75x), sell stays 10!
        h.repo.recordConsequenceEvent(
            h.cid,
            ConsequenceEngine.ConsequenceSpec(
                type = ConsequenceEngine.ConsequenceEventType.SAVE_SETTLEMENT,
                summary = "Saved Iron Bastion from siege.",
                targetFactionId = fac.id,
                targetSettlementId = "${h.cid}_S1",
                locationId = fort.id,
                explicitFactionDelta = 8,
                allowWitnesses = false
            )
        )
        assertEquals(4, h.repo.getFactions(h.cid).first { it.id == fac.id }.standing)
        assertEquals("WITHDRAWN quest must restore to LEAD upon recovery", "LEAD", h.repo.getQuests(h.cid).first { it.id == leadQ.id }.status)
        h.repo.movePlayerTo(h.cid, fort.id)
        val alliedSnap = h.repo.buildDmStateSnapshot(h.cid)
        assertEquals(15, alliedSnap.presentShops.first().effectiveCatalog.first().effectiveBuyPrice)
        assertEquals(10, CommerceActionResolver.computeDeterministicSellPrice("Field Kit", alliedSnap.presentShops))
        assertTrue("Sell price (10) must stay strictly below allied buy price (15) to prevent arbitrage", 10 < 15)

        // Allied shelter: resting in high-danger allied settlement suppresses danger interruption
        val restRes = h.repo.advanceTime(h.cid, "long_rest", checkDangerEncounter = true, random = Random(0))
        assertFalse("Allied settlement must shelter player from random danger rest interruptions", restRes.interrupted)
    }

    // 4. Settlement memory: saving/harming writes worldFact & settlement attitude referenced in DM STATE and NPC prompts
    @Test
    fun settlementMemory_writesWorldFactAndAttitude_andSurfacesInDmAndNpcPrompts() = runBlocking {
        val h = newHarness("phase_b_settlement_memory")
        val harbor = LocationEntity("${h.cid}_L1", h.cid, "L1", "Salt Harbor", "Coast", "Timber docks.", visited = true)
        h.repo.saveLocation(harbor)
        h.settlementDao.save(SettlementEntity("${h.cid}_S1", h.cid, "Salt Harbor", "Town", "Coast", "", "Port town.", locationId = harbor.id, attitude = 0))
        val npc = NpcEntity("${h.cid}_N1", h.cid, "N1", "Dockhand Kira", role = "dockworker", homeLocationId = harbor.id, lastSeenLocationId = harbor.id, metState = "MET")
        h.repo.saveNpc(npc)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = harbor.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        h.repo.recordConsequenceEvent(
            h.cid,
            ConsequenceEngine.ConsequenceSpec(
                type = ConsequenceEngine.ConsequenceEventType.SAVE_SETTLEMENT,
                summary = "Extinguished the harbor fire before it reached the granary.",
                targetSettlementId = "${h.cid}_S1",
                locationId = harbor.id
            )
        )

        val settle = h.settlementDao.getById("${h.cid}_S1")!!
        assertEquals(3, settle.attitude)
        val snap = h.repo.buildDmStateSnapshot(h.cid)
        assertEquals("welcoming", snap.settlementAttitudeWord)
        assertTrue(snap.relevantWorldFacts.any { it.contains("harbor fire", ignoreCase = true) })
        assertTrue(h.repo.formatDmStateBlock(snap).contains("settlement mood: welcoming"))

        val card = NpcConversationEngine.buildNpcCard(h.repo, h.cid, npc, harbor.id, emptyList())
        val npcSys = NpcConversationEngine.buildConversationSystemPrompt(card)
        assertTrue("NPC conversation prompt must reference settlement mood", npcSys.contains("welcoming", ignoreCase = true))
        assertTrue("NPC conversation prompt must recall public settlement milestone", npcSys.contains("harbor fire", ignoreCase = true))
    }

    // 5. Rivalry: requires >= 2 distinct friction events (not 1 mag-3 event alone), schedules real ScheduledWorldEvent,
    //    surfaces fired outcome via pendingWorldBulletins, and cancels when rival dies or reconciles
    @Test
    fun rivalry_requiresRepeatedDistinctFriction_schedulesRealEvent_surfacesAndCancelsOnDeath() = runBlocking {
        val h = newHarness("phase_b_rivalry")
        val dock = LocationEntity("${h.cid}_L1", h.cid, "L1", "Drydock", "Port", "Repair slips.", visited = true)
        h.repo.saveLocation(dock)
        val npc = NpcEntity("${h.cid}_N1", h.cid, "N1", "Bosun Vex", role = "foreman", homeLocationId = dock.id, lastSeenLocationId = dock.id, attitude = -1, metState = "MET")
        h.repo.saveNpc(npc)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = dock.id, day = 1, minuteOfDay = 480, schemaVersion = 3))

        // Event 1 alone (even magnitude 3 BETRAYAL) MUST NOT promote rival!
        val ev1 = h.repo.recordConsequenceEvent(
            h.cid,
            ConsequenceEngine.ConsequenceSpec(
                type = ConsequenceEngine.ConsequenceEventType.BETRAYAL,
                summary = "Broke contract with Bosun Vex.",
                targetNpcId = npc.id,
                locationId = dock.id,
                idempotencyKey = "fric_1",
                allowWitnesses = false
            )
        )
        assertNull("Single event must NOT promote rival alone", ev1.newlyPromotedRival)

        // Event 2 (distinct friction event) promotes rival and schedules a real ScheduledWorldEvent!
        val ev2 = h.repo.recordConsequenceEvent(
            h.cid,
            ConsequenceEngine.ConsequenceSpec(
                type = ConsequenceEngine.ConsequenceEventType.THEFT,
                summary = "Caught stealing tools from Bosun Vex.",
                targetNpcId = npc.id,
                locationId = dock.id,
                idempotencyKey = "fric_2",
                allowWitnesses = false
            )
        )
        assertNotNull("Second distinct friction event must promote rival", ev2.newlyPromotedRival)
        val flPromoted = JSONObject(h.repo.getState(h.cid)!!.flags)
        val scheduled = WorldClockEngine.getScheduledEvents(flPromoted)
        assertTrue("Rival action must use real WorldClockEngine ScheduledWorldEvent", scheduled.any { it.id.startsWith("rival_act_${npc.id}_") })

        // Advance time 3 days -> rival ScheduledWorldEvent fires, writes RIVAL_ACTION, and queues pendingWorldBulletin
        val adv = h.repo.advanceTime(h.cid, "travel", minutesOverride = 3 * 1440, allowInterruptions = false)
        assertTrue("Fired rival event must be reported in TimeAdvanceResult", adv.rivalEventsFired.isNotEmpty())
        assertTrue("Committed RIVAL_ACTION event must exist", h.repo.getEvents(h.cid).any { it.type == ConsequenceEngine.ConsequenceEventType.RIVAL_ACTION.name })
        val flAfterFire = JSONObject(h.repo.getState(h.cid)!!.flags)
        assertTrue("Pending world bulletin must surface rival action to player", NestedFlagsCodec.getPendingWorldBulletins(flAfterFire).isNotEmpty())

        // Kill rival -> next scheduled rival event must cancel cleanly instead of firing!
        h.repo.saveNpc(h.repo.getNpcs(h.cid).first { it.id == npc.id }.copy(status = "DEAD"))
        val advDead = h.repo.advanceTime(h.cid, "travel", minutesOverride = 4 * 1440, allowInterruptions = false)
        assertTrue("Dead rival must NOT fire scheduled events", advDead.rivalEventsFired.isEmpty())
    }

    // 6. Decay & anti-farming: mag-1 decays after 3d reversing only actual applied delta (+1/day max, never >0);
    //    permanent/faction/settlement/rivals never decay; gift anti-farming cap works; trade gives 0 rep
    @Test
    fun decay_reversesOnlyAppliedDeltaAtMostOncePerDay_permanentNeverDecays_andAntiFarmingCapsGifts() = runBlocking {
        val h = newHarness("phase_b_decay")
        val loc = LocationEntity("${h.cid}_L1", h.cid, "L1", "Courtyard", "Town", "Stone yard.", visited = true)
        h.repo.saveLocation(loc)
        val fac = FactionEntity("${h.cid}_F1", h.cid, "F1", "Masons", standing = 0)
        h.repo.saveFaction(fac)
        h.settlementDao.save(SettlementEntity("${h.cid}_S1", h.cid, "Courtyard", "Town", "Town", fac.name, "Yard.", locationId = loc.id, controllingFactionId = fac.id, attitude = 0))
        val npc = NpcEntity("${h.cid}_N1", h.cid, "N1", "Clerk Otto", role = "clerk", factionId = fac.id, homeLocationId = loc.id, lastSeenLocationId = loc.id, attitude = 0, metState = "MET")
        h.repo.saveNpc(npc)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = loc.id, day = 1, minuteOfDay = 480, schemaVersion = 3))

        // Record mag-1 THREAT (-2 target attitude)
        h.repo.recordConsequenceEvent(
            h.cid,
            ConsequenceEngine.ConsequenceSpec(
                type = ConsequenceEngine.ConsequenceEventType.THREAT_OR_INTIMIDATION,
                summary = "Threatened Clerk Otto.",
                targetNpcId = npc.id,
                locationId = loc.id,
                allowWitnesses = false
            )
        )
        assertEquals(-2, h.repo.getNpcs(h.cid).first { it.id == npc.id }.attitude)

        // Day 4 (3 days later): +1 recovery only (from -2 -> -1)
        h.repo.applyEventDecayForDay(h.cid, currentDay = 4)
        assertEquals("Decay must relax at most +1 per NPC per daily tick", -1, h.repo.getNpcs(h.cid).first { it.id == npc.id }.attitude)

        // Day 5: +1 recovery (-1 -> 0, event now marked decayed)
        h.repo.applyEventDecayForDay(h.cid, currentDay = 5)
        assertEquals(0, h.repo.getNpcs(h.cid).first { it.id == npc.id }.attitude)
        assertTrue(h.repo.getEvents(h.cid).first { it.type == ConsequenceEngine.ConsequenceEventType.THREAT_OR_INTIMIDATION.name }.decayed)

        // Day 6: never crosses 0!
        h.repo.applyEventDecayForDay(h.cid, currentDay = 6)
        assertEquals(0, h.repo.getNpcs(h.cid).first { it.id == npc.id }.attitude)

        // Permanent HARM_SETTLEMENT drops faction & settlement; 20 days later neither decays!
        h.repo.recordConsequenceEvent(
            h.cid,
            ConsequenceEngine.ConsequenceSpec(
                type = ConsequenceEngine.ConsequenceEventType.HARM_SETTLEMENT,
                summary = "Burned town ledger house.",
                targetFactionId = fac.id,
                targetSettlementId = "${h.cid}_S1",
                locationId = loc.id,
                allowWitnesses = false
            )
        )
        h.repo.applyEventDecayForDay(h.cid, currentDay = 25)
        assertEquals("Faction standing never decays", -2, h.repo.getFactions(h.cid).first { it.id == fac.id }.standing)
        assertEquals("Settlement attitude never decays", -3, h.settlementDao.getById("${h.cid}_S1")!!.attitude)

        // Anti-farming: 3 payments in same day yield at most +1 attitude (and zero double HELP_NPC!)
        val giftNpc = NpcEntity("${h.cid}_N2", h.cid, "N2", "Porter Hal", role = "porter", homeLocationId = loc.id, lastSeenLocationId = loc.id, attitude = 0, metState = "MET")
        h.repo.saveNpc(giftNpc)
        repeat(3) {
            h.repo.resolveCurrencyPayment(h.cid, amount = 1, recipientNpcId = giftNpc.id, recipientName = giftNpc.name, locationId = loc.id)
        }
        assertEquals("Daily gift anti-farming cap must limit attitude gain to +1/day", 1, h.repo.getNpcs(h.cid).first { it.id == giftNpc.id }.attitude)
        assertEquals("PAYMENT must never double-fire HELP_NPC", 0, h.repo.getEvents(h.cid).count { it.type == ConsequenceEngine.ConsequenceEventType.HELP_NPC.name })
    }

    // 7. Knowledge-scoped NPC memory & DM STATE event filtering
    @Test
    fun npcMemoryRespectsKnowledge_andDmStateFiltersNoiseEvents() = runBlocking {
        val h = newHarness("phase_b_knowledge_scope")
        val tavern = LocationEntity("${h.cid}_L1", h.cid, "L1", "Tavern", "Town", "Warm room.", visited = true)
        val temple = LocationEntity("${h.cid}_L2", h.cid, "L2", "Temple", "Town", "Quiet hall.", visited = true)
        h.repo.saveLocation(tavern)
        h.repo.saveLocation(temple)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = tavern.id, day = 1, minuteOfDay = 600, schemaVersion = 3))

        val target = NpcEntity("${h.cid}_N1", h.cid, "N1", "Patron A", role = "patron", homeLocationId = tavern.id, lastSeenLocationId = tavern.id, metState = "MET")
        val witness = NpcEntity("${h.cid}_N2", h.cid, "N2", "Patron B", role = "patron", homeLocationId = tavern.id, lastSeenLocationId = tavern.id, metState = "MET")
        val absent = NpcEntity("${h.cid}_N3", h.cid, "N3", "Monk C", role = "monk", homeLocationId = temple.id, lastSeenLocationId = temple.id, metState = "MET")
        h.repo.saveNpc(target)
        h.repo.saveNpc(witness)
        h.repo.saveNpc(absent)

        h.repo.recordConsequenceEvent(
            h.cid,
            ConsequenceEngine.ConsequenceSpec(
                type = ConsequenceEngine.ConsequenceEventType.THEFT,
                summary = "Swiped silver locket from Patron A.",
                targetNpcId = target.id,
                locationId = tavern.id
            )
        )
        // Also write noise events (TIME_ADVANCE + decayed event)
        h.repo.saveEvent(StoryEventEntity("ev_noise_time", h.cid, 1, 605, "TIME_ADVANCE", "explore (+5m)", "APP", applied = true))
        h.repo.saveEvent(StoryEventEntity("ev_noise_decayed", h.cid, 1, 606, "THREAT_OR_INTIMIDATION", "Old forgotten squabble.", "APP", applied = true, decayed = true))

        val witnessCard = NpcConversationEngine.buildNpcCard(h.repo, h.cid, witness, tavern.id, emptyList())
        val absentCard = NpcConversationEngine.buildNpcCard(h.repo, h.cid, absent, temple.id, emptyList())
        assertTrue("Witness must know about witnessed theft", witnessCard.knownRecentEvents.any { it.contains("locket", ignoreCase = true) })
        assertTrue("Absent un-gossiped NPC must NOT know private theft in another room", absentCard.knownRecentEvents.none { it.contains("locket", ignoreCase = true) })

        val snap = h.repo.buildDmStateSnapshot(h.cid)
        assertTrue("DM STATE recent events must include live consequence event", snap.recentConsequenceEvents.any { it.contains("locket", ignoreCase = true) })
        assertTrue("DM STATE must filter TIME_ADVANCE", snap.recentConsequenceEvents.none { it.contains("explore (+5m)") })
        assertTrue("DM STATE must filter decayed events", snap.recentConsequenceEvents.none { it.contains("Old forgotten squabble") })
    }

    // 8. Named regression: invented-pelt (conversation commerce bound to active NPC, no-shop refusal,
    //    shorthand "I'll take 1", bounded watermark summary never claims uncommitted transfer,
    //    and exitConversation does NOT bump sceneEpoch if location & present NPCs unchanged)
    @Test
    fun regression_inventedPelt_conversationCommerceAndBoundedSummaryWatermark() = runBlocking {
        val h = newHarness("phase_b_invented_pelt")
        val camp = LocationEntity("${h.cid}_L1", h.cid, "L1", "Trading Post", "Frontier", "Log cabin.", visited = true)
        h.repo.saveLocation(camp)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = camp.id, day = 1, minuteOfDay = 600, schemaVersion = 3))

        val nonMerchant = NpcEntity("${h.cid}_N1", h.cid, "N1", "Scout Bram", role = "scout", homeLocationId = camp.id, lastSeenLocationId = camp.id, metState = "MET")
        val merchant = NpcEntity("${h.cid}_N2", h.cid, "N2", "Trader Nola", role = "outfitter", homeLocationId = camp.id, lastSeenLocationId = camp.id, metState = "MET")
        h.repo.saveNpc(nonMerchant)
        h.repo.saveNpc(merchant)
        val catalogJson = JSONArray().put(JSONObject().put("name", "Lantern Oil").put("costGp", 6).put("category", "Supplies")).toString()
        h.shopDao.save(ShopEntity("${h.cid}_SH1", h.cid, "", "Nola's Outpost", "Outfitter", merchant.name, catalogJson, locationId = camp.id, shopkeeperNpcId = merchant.id))

        // Non-merchant conversation card explicitly declares nothing to sell
        val nonMerchCard = NpcConversationEngine.buildNpcCard(h.repo, h.cid, nonMerchant, camp.id, emptyList())
        val nonMerchPrompt = NpcConversationEngine.buildConversationSystemPrompt(nonMerchCard)
        assertTrue(nonMerchPrompt.contains("YOUR WARES & PRICES: None", ignoreCase = true))

        // Enter conversation with non-merchant & attempt to buy an invented pelt -> rejected, 0 gold spent!
        NpcConversationEngine.enterConversation(h.repo, h.cid, nonMerchant.id)
        val epochBeforeConv = NestedFlagsCodec.getSceneEpoch(JSONObject(h.repo.getState(h.cid)!!.flags))
        NpcConversationEngine.handleConversationTurn(
            repo = h.repo,
            campaignId = h.cid,
            playerInput = "I buy 1 wolf pelt",
            sheet = h.repo.getCharacterSheet(h.cid),
            llmGenerate = { _, _ -> "I am a scout, not a trader — I have nothing to sell." }
        )
        assertEquals("Currency must remain unchanged when buying from non-merchant", 100, h.repo.getCharacterSheet(h.cid)!!.gold)

        // Exit conversation when LLM tries to hallucinate a pelt purchase -> summary MUST reject uncommitted transfer claim AND NOT bump sceneEpoch!
        val exitSummary = NpcConversationEngine.exitConversation(h.repo, h.cid) { _, _ ->
            "You bought a wolf pelt from Scout Bram for 10 gold."
        }
        assertFalse("Summary must NEVER claim an uncommitted transfer", exitSummary.contains("wolf pelt", ignoreCase = true))
        val flagsAfterExit = JSONObject(h.repo.getState(h.cid)!!.flags)
        assertEquals("exitConversation must NOT bump sceneEpoch when location and present NPCs did not change", epochBeforeConv, NestedFlagsCodec.getSceneEpoch(flagsAfterExit))

        // Now talk to real merchant and use shorthand "I'll take 2" -> resolves atomically through CommerceActionResolver!
        NpcConversationEngine.enterConversation(h.repo, h.cid, merchant.id)
        NpcConversationEngine.handleConversationTurn(
            repo = h.repo,
            campaignId = h.cid,
            playerInput = "I'll take 2",
            sheet = h.repo.getCharacterSheet(h.cid),
            llmGenerate = { _, _ -> "Two flasks of lantern oil, packed and ready!" }
        )
        val sheetAfterBuy = h.repo.getCharacterSheet(h.cid)!!
        assertEquals("2 x 6 gold = 12 gold spent -> 88 remaining", 88, sheetAfterBuy.gold)
        assertEquals(2, sheetAfterBuy.inventory.first { it.name == "Lantern Oil" }.qty)
        val merchExitSummary = NpcConversationEngine.exitConversation(h.repo, h.cid)
        assertTrue("Summary must reflect real committed purchase after watermark", merchExitSummary.contains("Lantern Oil", ignoreCase = true))
    }

    // 9. Named regression: scene-reopen-loop (Turn 2 in same sceneEpoch omits scenery & adds CONTINUING SCENE;
    //    options exclude just-taken action and change when state changes)
    @Test
    fun regression_sceneReopenLoop_advancesSceneAndChangesOptions() = runBlocking {
        val h = newHarness("phase_b_scene_reopen")
        val dock = LocationEntity("${h.cid}_L1", h.cid, "L1", "Harbor Pier", "Port", "Creaking timbers.", pointsOfInterest = "Cargo Crane, Harbor Ledger", visited = true)
        val inn = LocationEntity("${h.cid}_L2", h.cid, "L2", "Anchor Inn", "Port", "Smoky tavern.", visited = false)
        h.repo.saveLocation(dock)
        h.repo.saveLocation(inn)
        h.repo.saveEdge(LocationEdgeEntity("${h.cid}_E1", h.cid, dock.id, inn.id, travelMinutes = 5))
        val npc = NpcEntity("${h.cid}_N1", h.cid, "N1", "Captain Roe", role = "harbor captain", homeLocationId = dock.id, lastSeenLocationId = dock.id, metState = "MET")
        h.repo.saveNpc(npc)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = dock.id, day = 1, minuteOfDay = 600, schemaVersion = 3))

        val engine = TurnEngine(h.repo)
        val capturedPrompts = mutableListOf<String>()
        val t1 = engine.executeTurn(h.cid, "Inspect Cargo Crane", sheet = h.repo.getCharacterSheet(h.cid)) { _, userPrompt ->
            capturedPrompts.add(userPrompt)
            "You examine the iron crane hooks along the pier."
        }
        val t2 = engine.executeTurn(h.cid, "Inspect Harbor Ledger", sheet = h.repo.getCharacterSheet(h.cid)) { _, userPrompt ->
            capturedPrompts.add(userPrompt)
            "You flip through the weathered shipping manifest."
        }

        assertEquals(2, capturedPrompts.size)
        assertTrue("Turn 2 in same sceneEpoch must carry CONTINUING SCENE anti-reopen cue", capturedPrompts[1].contains("CONTINUING SCENE"))
        assertFalse("Turn 1 options must exclude just-inspected Cargo Crane", t1.narrationText.contains("Inspect Cargo Crane."))
        assertFalse("Turn 2 options must exclude just-inspected Harbor Ledger", t2.narrationText.contains("Inspect Harbor Ledger."))
        assertNotEquals("Changed state / taken actions must produce changed options", t1.narrationText.substringAfterLast("\n\n"), t2.narrationText.substringAfterLast("\n\n"))
    }

    // 10. Named regression: phantom-offer-routing (DM-chat ask about work promotes LEAD->OFFERED with
    //     guaranteed pitch, accept promotes OFFERED->ACTIVE, decline sets 2-day cooldown, ambiguity handled)
    @Test
    fun regression_phantomOfferRouting_dmChatPromotesAcceptsDeclinesAndHandlesAmbiguity() = runBlocking {
        val h = newHarness("phase_b_offer_routing")
        val hall = LocationEntity("${h.cid}_L1", h.cid, "L1", "Guild Hall", "City", "Vaulted hall.", visited = true)
        h.repo.saveLocation(hall)
        val giver1 = NpcEntity("${h.cid}_N1", h.cid, "N1", "Steward Pell", role = "steward", homeLocationId = hall.id, lastSeenLocationId = hall.id, metState = "MET")
        val giver2 = NpcEntity("${h.cid}_N2", h.cid, "N2", "Warden Kess", role = "warden", homeLocationId = hall.id, lastSeenLocationId = hall.id, metState = "MET")
        h.repo.saveNpc(giver1)
        h.repo.saveNpc(giver2)

        val q1 = QuestEntity("${h.cid}_Q1", h.cid, "Q1", "Recover the Beacon", status = "LEAD", giverNpcId = giver1.id, targetLocationId = hall.id)
        val q2 = QuestEntity("${h.cid}_Q2", h.cid, "Q2", "Clear the Cistern", status = "LEAD", giverNpcId = giver2.id, targetLocationId = hall.id)
        h.repo.saveQuest(q1)
        h.repo.saveQuest(q2)
        h.repo.saveQuestStep(QuestStepEntity("${h.cid}_Q1_S1", h.cid, q1.id, "Q1.1", 0, "Retrieve the signal lens from the shoals.", playerText = "Retrieve the signal lens from the shoals.", status = "PENDING"))
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = hall.id, day = 1, minuteOfDay = 600, schemaVersion = 3))

        // Ambiguity check: two present NPCs have leads and player didn't name either -> zero mutation!
        val ambig = QuestOfferRouter.route(h.repo, h.cid, "Ask about available work")
        assertTrue(ambig.handled)
        assertEquals(2, ambig.ambiguousCandidates.size)
        assertEquals("LEAD", h.repo.getQuests(h.cid).first { it.id == q1.id }.status)

        // DM-chat naming Steward Pell promotes LEAD -> OFFERED & delivers guaranteed pitch even if LLM omits it
        val engine = TurnEngine(h.repo)
        val offerTurn = engine.executeTurn(h.cid, "Ask Steward Pell about available work", sheet = h.repo.getCharacterSheet(h.cid)) { _, _ ->
            "Steward Pell glances up from his ledger."
        }
        assertEquals("OFFERED", h.repo.getQuests(h.cid).first { it.id == q1.id }.status)
        assertTrue("Guaranteed pitch must appear in DM turn output", offerTurn.narrationText.contains("Recover the Beacon"))
        assertTrue("Options must offer Accept/Decline for offered quest", offerTurn.narrationText.contains("Accept Recover the Beacon."))

        // Decline -> OFFERED returns to LEAD with 2-day cooldown
        val dec = QuestOfferRouter.route(h.repo, h.cid, "Decline Recover the Beacon")
        assertTrue(dec.declined)
        assertEquals("LEAD", h.repo.getQuests(h.cid).first { it.id == q1.id }.status)
        val coolDay = NestedFlagsCodec.getQuestDeclinedUntilDay(JSONObject(h.repo.getState(h.cid)!!.flags))[q1.id] ?: 0
        assertEquals(3, coolDay)

        // Explicit re-offer by quest title overrides cooldown, then Accept promotes OFFERED -> ACTIVE
        val reoffer = QuestOfferRouter.route(h.repo, h.cid, "Ask Steward Pell about work on Recover the Beacon")
        assertTrue(reoffer.promotedLeadToOffered)
        val acc = QuestOfferRouter.route(h.repo, h.cid, "Accept Recover the Beacon")
        assertTrue(acc.accepted)
        assertEquals("ACTIVE", h.repo.getQuests(h.cid).first { it.id == q1.id }.status)
        assertEquals("ACTIVE", h.repo.getQuestSteps(h.cid).first { it.id == "${h.cid}_Q1_S1" }.status)
        assertEquals("Accept must NOT double-fire HELP_NPC", 0, h.repo.getEvents(h.cid).count { it.type == ConsequenceEngine.ConsequenceEventType.HELP_NPC.name })
    }

    // 11. NPC personality/voice secret masking and Journal == STATE consistency + merchant catalog in UI model
    @Test
    fun npcPersonalityVoiceAndShopCatalogMatchBetweenStateAndJournal_withSecretMasking() = runBlocking {
        val h = newHarness("phase_b_personality_consistency")
        val bazaar = LocationEntity("${h.cid}_L1", h.cid, "L1", "Sun Bazaar", "Port", "Canvas stalls.", visited = true)
        h.repo.saveLocation(bazaar)

        val salesman = NpcEntity(
            id = "${h.cid}_N1",
            campaignId = h.cid,
            rosterId = "N1",
            name = "Jory",
            role = "curio merchant",
            personality = "Boisterous, theatrical salesman who laughs loudly",
            homeLocationId = bazaar.id,
            lastSeenLocationId = bazaar.id,
            metState = "MET"
        )
        val spy = NpcEntity(
            id = "${h.cid}_N2",
            campaignId = h.cid,
            rosterId = "N2",
            name = "Vela",
            role = "secret spy for the syndicate",
            personality = "Hidden traitor plotting an ambush",
            homeLocationId = bazaar.id,
            lastSeenLocationId = bazaar.id,
            metState = "MET"
        )
        h.repo.saveNpc(salesman)
        h.repo.saveNpc(spy)
        val waresJson = JSONArray().put(JSONObject().put("name", "Brass Compass").put("costGp", 12).put("category", "Gear")).toString()
        h.shopDao.save(ShopEntity("${h.cid}_SH1", h.cid, "", "Jory's Curios", "Curios", salesman.name, waresJson, locationId = bazaar.id, shopkeeperNpcId = salesman.id))
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = bazaar.id, day = 1, minuteOfDay = 600, schemaVersion = 3))

        val snap = h.repo.buildDmStateSnapshot(h.cid)
        val stateBlock = h.repo.formatDmStateBlock(snap)
        val journalPeople = h.repo.getJournalPeople(h.cid)

        val joryState = snap.presentNpcs.first { it.id == salesman.id }
        val joryJournal = journalPeople.first { it.id == salesman.id }
        assertEquals("STATE and Journal personality must match identically", joryJournal.personality, joryState.personality)
        assertTrue(stateBlock.contains("Boisterous", ignoreCase = true))
        assertTrue("Merchant wares must be visible in Journal UI model", joryJournal.shopWares.any { it.contains("Brass Compass") })
        assertTrue("Merchant wares must be visible in STATE block", stateBlock.contains("Brass Compass"))

        // Secret masking must hide unexposed secret markers identically in BOTH STATE and Journal
        val velaState = snap.presentNpcs.first { it.id == spy.id }
        val velaJournal = journalPeople.first { it.id == spy.id }
        assertEquals(velaJournal.personality, velaState.personality)
        assertFalse("Unexposed secret role/personality must NOT leak into STATE", stateBlock.contains("traitor", ignoreCase = true))
        assertFalse("Unexposed secret role/personality must NOT leak into Journal", velaJournal.personality.contains("traitor", ignoreCase = true))
    }

    // 12. Real Room-open 37 -> 38 migration + identity-hash verification via BundledSQLiteDriver
    @Test
    fun migration37To38_realRoomOpenIdentityHashAndDataPreservation() = runBlocking {
        val schema37File = listOf(
            File("schemas/com.dmgallery.campfire.ChatDatabase/37.json"),
            File("app/schemas/com.dmgallery.campfire.ChatDatabase/37.json")
        ).firstOrNull { it.exists() }
        assertNotNull("37.json schema export must exist", schema37File)

        val schema38File = listOf(
            File("schemas/com.dmgallery.campfire.ChatDatabase/38.json"),
            File("app/schemas/com.dmgallery.campfire.ChatDatabase/38.json")
        ).firstOrNull { it.exists() }
        assertNotNull("38.json schema export must be generated by Room KSP", schema38File)

        val schema37Root = JSONObject(schema37File!!.readText()).getJSONObject("database")
        val schema38Root = JSONObject(schema38File!!.readText()).getJSONObject("database")
        assertEquals(37, schema37Root.getInt("version"))
        assertEquals(38, schema38Root.getInt("version"))
        val expectedV38IdentityHash = schema38Root.getString("identityHash")

        val dbFile = File.createTempFile("campfire_room_mig_37_38_", ".db")
        try {
            val driver = BundledSQLiteDriver()
            // 1. Build a genuine v37 SQLite database directly from 37.json
            driver.open(dbFile.absolutePath).use { conn ->
                val entities = schema37Root.getJSONArray("entities")
                for (i in 0 until entities.length()) {
                    val ent = entities.getJSONObject(i)
                    val tableName = ent.getString("tableName")
                    val createSql = ent.getString("createSql").replace("\${TABLE_NAME}", tableName)
                    conn.execSQL(createSql)
                    val indices = ent.optJSONArray("indices")
                    if (indices != null) {
                        for (j in 0 until indices.length()) {
                            val idxSql = indices.getJSONObject(j).getString("createSql")
                                .replace("\${TABLE_NAME}", tableName)
                            conn.execSQL(idxSql)
                        }
                    }
                }
                val setupQueries = schema37Root.getJSONArray("setupQueries")
                for (i in 0 until setupQueries.length()) {
                    conn.execSQL(setupQueries.getString(i))
                }
                conn.execSQL("PRAGMA user_version = 37")

                // Seed pre-existing v37 rows in story_event and settlements
                conn.execSQL(
                    "INSERT INTO `story_event` (`id`,`campaignId`,`day`,`minute`,`type`,`payload`,`source`,`applied`) " +
                        "VALUES ('ev_legacy_1','camp_mig',2,540,'QUEST_OFFERED','Legacy offer','APP',1)"
                )
                conn.execSQL(
                    "INSERT INTO `settlements` (`id`,`campaignId`,`name`,`type`,`region`,`controllingFaction`,`description`,`locationId`,`controllingFactionId`) " +
                        "VALUES ('settle_legacy_1','camp_mig','Old Port','Town','Coast','Guild','Harbor town','loc_1','fac_1')"
                )
            }

            // 2. Open with REAL Room ChatDatabase at v38 via MIGRATION_37_38 (no destructive fallback!)
            val testContext: Context = object : ContextWrapper(null) {
                override fun getApplicationContext(): Context = this
                override fun getDatabasePath(name: String): File = dbFile
            }
            val db = Room.databaseBuilder(
                context = testContext,
                klass = ChatDatabase::class.java,
                name = dbFile.name
            )
                .setDriver(driver)
                .addMigrations(MIGRATION_37_38)
                .build()

            try {
                // Force full Room open + migration + schema validation + DAO read-back
                val legacyEvents = db.storyDao().getEvents("camp_mig")
                assertEquals(1, legacyEvents.size)
                val ev = legacyEvents.first()
                assertEquals("ev_legacy_1", ev.id)
                assertEquals("", ev.actorId)
                assertEquals("", ev.targetId)
                assertEquals("[]", ev.witnessIdsJson)
                assertEquals("", ev.locationId)
                assertEquals(1, ev.magnitude)
                assertFalse(ev.permanent)
                assertFalse(ev.decayed)
                assertEquals("{}", ev.appliedDeltasJson)

                val legacySettles = db.settlementDao().getAllForCampaign("camp_mig")
                assertEquals(1, legacySettles.size)
                assertEquals(0, legacySettles.first().attitude)

                // Write and read back structured v38 rows via real Room DAOs
                val newEvent = StoryEventEntity(
                    id = "ev_v38_1",
                    campaignId = "camp_mig",
                    day = 3,
                    minute = 600,
                    type = "ATTACK_INNOCENT",
                    payload = "Structured event",
                    source = "APP",
                    applied = true,
                    actorId = "PLAYER",
                    targetId = "npc_1",
                    witnessIdsJson = "[\"npc_2\"]",
                    locationId = "loc_1",
                    magnitude = 2,
                    permanent = false,
                    decayed = false,
                    appliedDeltasJson = "{\"npc\":{\"npc_1\":-4,\"npc_2\":-3}}"
                )
                db.storyDao().saveEvent(newEvent)
                db.settlementDao().save(legacySettles.first().copy(attitude = 3))

                val readBackEvent = db.storyDao().getEvents("camp_mig").first { it.id == "ev_v38_1" }
                assertEquals("npc_1", readBackEvent.targetId)
                assertEquals("[\"npc_2\"]", readBackEvent.witnessIdsJson)
                assertEquals(2, readBackEvent.magnitude)
                assertEquals(3, db.settlementDao().getById("settle_legacy_1")!!.attitude)
            } finally {
                db.close()
            }

            // 3. Verify Room stamped exact v38 user_version and identity_hash matching 38.json
            driver.open(dbFile.absolutePath).use { conn ->
                var userVersion = 0
                conn.prepare("PRAGMA user_version").use { stmt ->
                    if (stmt.step()) userVersion = stmt.getInt(0)
                }
                assertEquals(38, userVersion)

                var actualHash = ""
                conn.prepare("SELECT identity_hash FROM room_master_table WHERE id = 42").use { stmt ->
                    if (stmt.step()) actualHash = stmt.getText(0)
                }
                assertEquals("Room master table identity hash must match KSP-exported 38.json", expectedV38IdentityHash, actualHash)
            }
        } finally {
            dbFile.delete()
            File("${dbFile.absolutePath}-wal").delete()
            File("${dbFile.absolutePath}-shm").delete()
        }
    }
}
