package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.CombatMoveDirection
import com.dmgallery.campfire.dnd.CombatTextActionParser
import com.dmgallery.campfire.dnd.CombatWeaponResolver
import com.dmgallery.campfire.dnd.CommerceActionResolver
import com.dmgallery.campfire.dnd.ConsequenceEngine
import com.dmgallery.campfire.dnd.DndTownService
import com.dmgallery.campfire.dnd.InputRouteClassifier
import com.dmgallery.campfire.dnd.QuestOfferRouter
import com.dmgallery.campfire.dnd.TurnEngine
import com.dmgallery.campfire.dnd.WeaponIntentKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.random.Random

/**
 * Phase B.1 — Layer-Truth Fixes regression & acceptance suite.
 *
 * Covers all 12 named regressions:
 * talk-route-swallow, dialog-accept, bare-number-option, three-names-stranger,
 * fixed-25ft, punch-becomes-dart, miss-at-a-cost, invented-agreement-summary,
 * mysterious-known-npc, merchant-search-refusal, witness-consequence, voice-capture-guard.
 *
 * Tests assert committed Room state, deltas, routing, and meaning — never exact prose
 * or fixture proper nouns as behavior.
 */
class PhaseB1LayerTruthTest {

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

    private fun newHarness(cid: String, skin: CampaignSkin = CampaignSkin.defaultFantasy(), gold: Int = 100): Harness {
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
            campDao.save(CampaignEntity(cid, "Layer Truth World", "B.1 test", 1L, 1L, skinJson = skin.toJson().toString()))
            CampaignAliasResolver.setActiveSkin(cid, skin)
            charDao.save(
                CharacterEntity(
                    cid,
                    CharacterSheet(
                        name = "Tester",
                        level = 3,
                        hpMax = 24,
                        hp = 24,
                        ac = 14,
                        gold = gold,
                        attacks = listOf(
                            Attack("Aether-Dart", bonus = 5, damage = "1d4+3 piercing"),
                            Attack("Dock Cutlass", bonus = 4, damage = "1d6+2 slashing")
                        )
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

    // 1. Named regression: talk-route-swallow
    @Test
    fun regression_talkRouteSwallow_postLeaveTravelAndWorldActionsNeverReopenDialog() = runBlocking {
        val h = newHarness("b1_talk_route_swallow")
        val dock = LocationEntity("${h.cid}_L1", h.cid, "L1", "Dockside Concourse", region = "Station", baseDescription = "Crowded dock.", visited = true, pointsOfInterest = "Cargo Crane, Notice Board")
        val lode = LocationEntity("${h.cid}_L2", h.cid, "L2", "Scavenger's Lode", region = "Station", baseDescription = "Scrap yard.", visited = false)
        h.repo.saveLocation(dock)
        h.repo.saveLocation(lode)
        h.repo.saveEdge(LocationEdgeEntity("${h.cid}_E1", h.cid, dock.id, lode.id, travelMinutes = 10))
        val npc = NpcEntity("${h.cid}_N1", h.cid, "N1", "Kestrel Marr", homeLocationId = dock.id, lastSeenLocationId = dock.id, metState = "MET", role = "Broker")
        h.repo.saveNpc(npc)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = dock.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        // Enter then Leave conversation -> writes non-blank lastConversationSummary
        val entered = NpcConversationEngine.enterConversation(h.repo, h.cid, npc.id)
        assertTrue(entered.entered)
        val summary = NpcConversationEngine.exitConversation(h.repo, h.cid, llmSummarize = null)
        assertTrue(summary.isNotBlank())

        // Immediately after Leave, "head toward the Scavenger's Lode" MUST travel, NEVER reopen dialog
        val engine = TurnEngine(h.repo)
        val res = engine.executeTurn(
            campaignId = h.cid,
            playerInput = "head toward the Scavenger's Lode",
            recentExchangeSummary = "Kestrel Marr: \"Good luck out there.\"",
            llmGenerate = { _, _ -> "You stride down the gangway toward Scavenger's Lode." }
        )
        assertEquals(ChatInteractionMode.NARRATION, res.interactionMode)
        assertNull(res.activeConversationNpcName)
        assertEquals(lode.id, h.repo.getState(h.cid)?.currentLocationId)

        // Quoted speech still opens dialog when an NPC is present
        val quotedTarget = NpcConversationEngine.detectPlayerStartConversation(
            playerInput = "\"Hey, got a moment?\"",
            presentNpcs = listOf(npc),
            npcSpokeLastTurn = false
        )
        assertEquals(npc.id, quotedTarget?.id)

        // Physical / bare-digit inputs are blocked from implicit talk capture
        assertNull(NpcConversationEngine.detectPlayerStartConversation("1", listOf(npc), npcSpokeLastTurn = true))
        assertNull(NpcConversationEngine.detectPlayerStartConversation("head toward Scavenger's Lode", listOf(npc), npcSpokeLastTurn = true))
        assertNull(NpcConversationEngine.detectPlayerStartConversation("inspect Cargo Crane", listOf(npc), npcSpokeLastTurn = true))
    }

    // 2. Named regression: dialog-accept (OFFERED accept, strict single-LEAD promote, no guess on ambiguity, badge present)
    @Test
    fun regression_dialogAccept_activatesOfferedOrDiscussedSingleLead_andDisambiguatesMultiple() = runBlocking {
        val h = newHarness("b1_dialog_accept")
        val dock = LocationEntity("${h.cid}_L1", h.cid, "L1", "Dockside Concourse", region = "Station", baseDescription = "Dock.", visited = true)
        h.repo.saveLocation(dock)
        val giver = NpcEntity("${h.cid}_N1", h.cid, "N1", "Orin Vale", homeLocationId = dock.id, lastSeenLocationId = dock.id, metState = "MET", role = "Fixer")
        h.repo.saveNpc(giver)
        val leadQuest = QuestEntity("${h.cid}_Q1", h.cid, "Q1", "Recover the Beacon Core", status = "LEAD", giverNpcId = giver.id, targetLocationId = dock.id)
        h.repo.saveQuest(leadQuest)
        h.repo.saveQuestStep(QuestStepEntity("${h.cid}_Q1_S1", h.cid, leadQuest.id, "Q1.1", 0, "Find the beacon core", status = "PENDING"))
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = dock.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        // Enter dialog: NO job/offer discussed yet -> "accept" MUST NOT secretly promote an unmentioned LEAD
        NpcConversationEngine.enterConversation(h.repo, h.cid, giver.id)
        val premature = QuestOfferRouter.route(h.repo, h.cid, "I accept", scopedNpcId = giver.id, recentTranscript = listOf("${giver.name}: Nice weather today."))
        assertFalse(premature.handled)
        assertEquals("LEAD", h.repo.getQuests(h.cid).first().status)

        // Questions and negations must never accept
        val question = QuestOfferRouter.route(h.repo, h.cid, "Should I accept the job?", scopedNpcId = giver.id, recentTranscript = listOf("${giver.name}: I have a job recovering the beacon core."))
        assertFalse(question.handled)
        val negated = QuestOfferRouter.route(h.repo, h.cid, "I won't accept the job.", scopedNpcId = giver.id, recentTranscript = listOf("${giver.name}: I have a job recovering the beacon core."))
        assertFalse(negated.handled)

        // Single eligible LEAD + explicit offer discussion in transcript -> in-dialog accept commits LEAD->OFFERED->ACTIVE with confirmation badge
        h.repo.updateStateFlags(h.cid, createIfMissing = false) { st, fl ->
            val cs = NestedFlagsCodec.getConversationState(fl)
            NestedFlagsCodec.setConversationState(fl, cs.copy(transcript = listOf("${giver.name}: I have a job for you — Recover the Beacon Core for 40 credits.")))
            st
        }
        val convRes = NpcConversationEngine.handleConversationTurn(
            repo = h.repo,
            campaignId = h.cid,
            playerInput = "Accept",
            llmGenerate = { _, _ -> "Good. Bring the core back in one piece." }
        )
        assertEquals("ACTIVE", h.repo.getQuests(h.cid).first { it.id == leadQuest.id }.status)
        assertTrue(convRes.replyText.contains("[Quest Accepted: Recover the Beacon Core", ignoreCase = true))
        assertTrue(h.repo.getEvents(h.cid).any { it.type == "QUEST_ACCEPTED" })

        // Ambiguous multiple offers inside dialog -> returns disambiguation prompt and NEVER guesses
        val q2 = QuestEntity("${h.cid}_Q2", h.cid, "Q2", "Escort the Hauler", status = "OFFERED", giverNpcId = giver.id)
        val q3 = QuestEntity("${h.cid}_Q3", h.cid, "Q3", "Clear the Vent Shafts", status = "OFFERED", giverNpcId = giver.id)
        h.repo.saveQuest(q2)
        h.repo.saveQuest(q3)
        val ambigRes = NpcConversationEngine.handleConversationTurn(
            repo = h.repo,
            campaignId = h.cid,
            playerInput = "I accept",
            llmGenerate = { _, _ -> "Should not be called on ambiguity" }
        )
        assertTrue(ambigRes.replyText.contains("Escort the Hauler"))
        assertTrue(ambigRes.replyText.contains("Clear the Vent Shafts"))
        assertEquals("OFFERED", h.repo.getQuests(h.cid).first { it.id == q2.id }.status)
        assertEquals("OFFERED", h.repo.getQuests(h.cid).first { it.id == q3.id }.status)
    }

    // 3. Named regression: bare-number-option (fresh executes, stale cleared & never opens dialog)
    @Test
    fun regression_bareNumberOption_executesFreshOption_andRejectsStaleWithoutOpeningDialog() = runBlocking {
        val h = newHarness("b1_bare_number_option")
        val dock = LocationEntity("${h.cid}_L1", h.cid, "L1", "Dock Bay", region = "Station", baseDescription = "Dock.", visited = true)
        val lounge = LocationEntity("${h.cid}_L2", h.cid, "L2", "Crew Lounge", region = "Station", baseDescription = "Lounge.", visited = false)
        h.repo.saveLocation(dock)
        h.repo.saveLocation(lounge)
        h.repo.saveEdge(LocationEdgeEntity("${h.cid}_E1", h.cid, dock.id, lounge.id, travelMinutes = 5))
        val npc = NpcEntity("${h.cid}_N1", h.cid, "N1", "Tamsin Pike", homeLocationId = dock.id, lastSeenLocationId = dock.id, metState = "MET", role = "Mechanic")
        h.repo.saveNpc(npc)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = dock.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        // Seed fresh options for current epoch & location
        h.repo.updateStateFlags(h.cid, createIfMissing = false) { st, fl ->
            val epoch = NestedFlagsCodec.getSceneEpoch(fl)
            NestedFlagsCodec.setLastGeneratedOptions(fl, epoch, dock.id, listOf("Head toward Crew Lounge."))
            st
        }

        val engine = TurnEngine(h.repo)
        val res1 = engine.executeTurn(
            campaignId = h.cid,
            playerInput = "1",
            llmGenerate = { _, _ -> "You step into the Crew Lounge." }
        )
        assertEquals(ChatInteractionMode.NARRATION, res1.interactionMode)
        assertEquals(lounge.id, h.repo.getState(h.cid)?.currentLocationId)

        // Scene epoch bump (or entering/exiting dialog) clears stored options -> bare "1" is stale & must not execute or open dialog
        h.repo.updateStateFlags(h.cid, createIfMissing = false) { st, fl ->
            NestedFlagsCodec.bumpSceneEpoch(fl)
            st
        }
        val staleRes = engine.executeTurn(
            campaignId = h.cid,
            playerInput = "1",
            llmGenerate = { _, _ -> "Should not call LLM on stale option" }
        )
        assertEquals(ChatInteractionMode.NARRATION, staleRes.interactionMode)
        assertNull(staleRes.activeConversationNpcName)
        assertTrue(staleRes.narrationText.contains("No option #1", ignoreCase = true))
    }

    // 4. Named regression: three-names-stranger (visible MET promotion, hidden/secret/detained/dead/off-screen never leak, deduped ensureCommittedSceneNpc, Enemy.sourceNpcId)
    @Test
    fun regression_threeNamesStranger_singleCommittedIdentity_noHiddenLeak_andDedupedSpawn() = runBlocking {
        val h = newHarness("b1_three_names_stranger")
        val hub = LocationEntity("${h.cid}_L1", h.cid, "L1", "Harbor Gate", region = "Port", baseDescription = "Stone archway.", visited = true)
        val other = LocationEntity("${h.cid}_L2", h.cid, "L2", "Far Pier", region = "Port", baseDescription = "Distant pier.", visited = false)
        h.repo.saveLocation(hub)
        h.repo.saveLocation(other)

        val visibleNpc = NpcEntity("${h.cid}_N1", h.cid, "N1", "Inspector Calder", homeLocationId = hub.id, lastSeenLocationId = hub.id, metState = "UNKNOWN", status = "ALIVE", role = "Port Inspector")
        val hiddenSpy = NpcEntity("${h.cid}_N2", h.cid, "N2", "Whispered Agent", homeLocationId = hub.id, lastSeenLocationId = hub.id, metState = "UNKNOWN", status = "ALIVE", role = "Hidden spy")
        val detainedNpc = NpcEntity("${h.cid}_N3", h.cid, "N3", "Cell Prisoner", homeLocationId = hub.id, lastSeenLocationId = hub.id, metState = "UNKNOWN", status = "DETAINED", role = "Smuggler")
        val deadNpc = NpcEntity("${h.cid}_N4", h.cid, "N4", "Fallen Courier", homeLocationId = hub.id, lastSeenLocationId = hub.id, metState = "UNKNOWN", status = "DEAD", role = "Courier")
        val offscreenNpc = NpcEntity("${h.cid}_N5", h.cid, "N5", "Distant Watchman", homeLocationId = other.id, lastSeenLocationId = other.id, metState = "UNKNOWN", status = "ALIVE", role = "Watchman")
        listOf(visibleNpc, hiddenSpy, detainedNpc, deadNpc, offscreenNpc).forEach { h.repo.saveNpc(it) }
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = hub.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        val promoted = h.repo.promoteVisiblyPresentNpcsAtLocation(h.cid, hub.id)
        assertEquals(1, promoted)

        val snap = h.repo.buildDmStateSnapshot(h.cid)
        val people = h.repo.getJournalPeople(h.cid)

        // Only the visibly present NPC was promoted to MET & appears under one stable name (never "a local stranger")
        assertTrue(snap.presentNpcs.any { it.id == visibleNpc.id && it.displayName == "Inspector Calder" })
        assertTrue(people.any { it.id == visibleNpc.id && it.name == "Inspector Calder" })
        assertFalse(snap.presentNpcs.any { it.displayName.contains("local stranger", ignoreCase = true) })

        // Hidden, detained, dead, and off-screen NPCs NEVER leak into STATE or Journal People
        val leakedIds = setOf(hiddenSpy.id, detainedNpc.id, deadNpc.id, offscreenNpc.id)
        assertTrue(snap.presentNpcs.none { it.id in leakedIds })
        assertTrue(people.none { it.id in leakedIds })

        // ensureCommittedSceneNpc dedupes by stable sourceKey (repeated triggers never clone)
        val c1 = h.repo.ensureCommittedSceneNpc(h.cid, name = "Gate Enforcer", role = "Enforcer", locationId = hub.id, sourceKey = "gate_ambush_1")
        val c2 = h.repo.ensureCommittedSceneNpc(h.cid, name = "Gate Enforcer", role = "Enforcer", locationId = hub.id, sourceKey = "gate_ambush_1")
        assertEquals(c1.id, c2.id)
        assertEquals(1, h.repo.getNpcs(h.cid).count { it.name == "Gate Enforcer" })

        // Combat startup with walkable map frozen (existingRoomGrid = null) maps Enemy.sourceNpcId cleanly
        val combat = CombatEngine.startOrUpdateCombat(
            currentState = CombatState.EMPTY,
            encounterPairs = listOf("Inspector Calder" to 1),
            playerDexMod = 2,
            npcStatsMap = emptyMap(),
            namedNpcList = listOf("Inspector Calder"),
            sceneLocation = hub.name,
            sceneDescription = hub.baseDescription,
            playerLevel = 3,
            enemyNpcIdByName = mapOf("Inspector Calder" to visibleNpc.id),
            preferAdjacentForFirstEnemy = true,
            random = Random(42)
        )
        assertTrue(combat.active)
        assertEquals(visibleNpc.id, combat.enemies.first().sourceNpcId)
        assertEquals(1, BattleMap.chebyshevDistance(combat.playerX, combat.playerY, combat.enemies.first().x, combat.enemies.first().y))
    }

    // 5. Named regression: fixed-25ft (movement in combat updates committed coordinates & distance)
    @Test
    fun regression_fixed25ft_moveCloserAndStepBackUpdateCommittedDistance() {
        val grid = BattleMap.generateForScene("Open Courtyard", "Clear open courtyard.")
        val foe = Enemy(
            id = "e1", baseName = "Raider", label = "Raider",
            hpMax = 20, hp = 20, ac = 13,
            attackName = "Club", attackBonus = 3, damageExpr = "1d6+1",
            initMod = 1, initiative = 8,
            x = 7, y = 4
        )
        val combat = CombatState(
            active = true, round = 1, enemies = listOf(foe),
            turnOrder = listOf("player", "e1"), turnIndex = 0,
            playerInitiative = 14, playerX = 2, playerY = 4, grid = grid
        )
        val sheet = CharacterSheet(name = "Hero", level = 3, hpMax = 24, hp = 24, speed = 30)
        val turn = TurnState(economy = TurnEconomy(movementLeft = 6, movementMax = 6))

        val distBefore = BattleMap.chebyshevDistance(combat.playerX, combat.playerY, foe.x, foe.y)
        assertEquals(5, distBefore) // 25 ft

        val parsedCloser = CombatTextActionParser.parse("move closer", combat)
        assertEquals(CombatMoveDirection.CLOSER, parsedCloser.moveDirection)
        assertFalse(parsedCloser.hasAttack)

        val dest = CombatTextActionParser.pickStepTowardTarget(combat, turn, foe)
        assertNotNull(dest)
        val moved = CombatTurns.movePlayer(combat, turn, sheet, dest!!.first, dest.second, random = Random(1))
        assertTrue(moved.ok)
        val distAfter = BattleMap.chebyshevDistance(moved.combat.playerX, moved.combat.playerY, foe.x, foe.y)
        assertTrue("Expected player to close distance from 25 ft, got ${distAfter * 5} ft", distAfter < distBefore)
        assertEquals(1, distAfter) // Now adjacent (5 ft)
        assertTrue(moved.turn.economy.movementLeft < turn.economy.movementLeft)
    }

    // 6. Named regression: punch-becomes-dart (unarmed never falls back to ranged; combined move+punch works; narration attack starts sane melee distance)
    @Test
    fun regression_punchBecomesDart_unarmedNeverResolvesToEquippedRangedWeapon() = runBlocking {
        val h = newHarness("b1_punch_becomes_dart")
        val sheet = h.repo.getCharacterSheet(h.cid)!!
        assertEquals("Aether-Dart", sheet.attacks.first().name) // Ranged weapon is first!

        // Explicit unarmed wording MUST resolve to Unarmed Strike, NEVER Aether-Dart
        val punchRes = CombatWeaponResolver.resolve("punch him in the jaw", sheet, distanceSpaces = 5)
        assertEquals(WeaponIntentKind.UNARMED, punchRes.kind)
        assertEquals("Unarmed Strike", punchRes.attack?.name)

        // Combined move + punch parses BOTH movement and attack, and weapon resolves to Unarmed Strike
        val grid = BattleMap.generateForScene("Open Deck", "Flat deck.")
        val foe = Enemy(
            id = "e1", baseName = "Corsair", label = "Corsair",
            hpMax = 20, hp = 20, ac = 12,
            attackName = "Blade", attackBonus = 3, damageExpr = "1d6+1",
            initMod = 1, initiative = 8, x = 6, y = 4
        )
        val combat = CombatState(
            active = true, round = 1, enemies = listOf(foe),
            turnOrder = listOf("player", "e1"), turnIndex = 0,
            playerInitiative = 15, playerX = 2, playerY = 4, grid = grid
        )
        val parsedCombo = CombatTextActionParser.parse("move closer and punch Corsair", combat)
        assertEquals(CombatMoveDirection.CLOSER, parsedCombo.moveDirection)
        assertTrue(parsedCombo.hasAttack)
        val comboWeapon = CombatWeaponResolver.resolve(parsedCombo.rawText, sheet, distanceSpaces = 1)
        assertEquals("Unarmed Strike", comboWeapon.attack?.name)

        // Unowned weapon mention refuses cleanly rather than substituting another weapon
        val unowned = CombatWeaponResolver.resolve("shoot him with my plasma rifle", sheet, distanceSpaces = 4)
        assertNull(unowned.attack)
        assertTrue(unowned.errorMessage.contains("don't have", ignoreCase = true))

        // Amendment 1: attack-from-narration before combatState.active commits target, flags melee start, records ledger event
        val deck = LocationEntity("${h.cid}_L1", h.cid, "L1", "Landing Deck", region = "Station", baseDescription = "Deck.", visited = true)
        h.repo.saveLocation(deck)
        val targetNpc = NpcEntity("${h.cid}_N1", h.cid, "N1", "Vex Rourke", homeLocationId = deck.id, lastSeenLocationId = deck.id, metState = "MET", role = "Dock Boss")
        h.repo.saveNpc(targetNpc)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = deck.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        val turnRes = TurnEngine(h.repo).executeTurn(
            campaignId = h.cid,
            playerInput = "I punch Vex Rourke",
            sheet = sheet,
            llmGenerate = { _, _ -> "You lunge forward with a right hook." }
        )
        assertTrue(turnRes.combatTriggered)
        assertTrue(turnRes.openingAttackIsMelee)
        assertEquals("I punch Vex Rourke", turnRes.openingAttackInput)
        assertEquals(targetNpc.id, turnRes.encounterTargetNpcIds[targetNpc.name])
        assertTrue(h.repo.getEvents(h.cid).any { it.type == "ATTACK_INNOCENT" || it.type == "ATTACK_HOSTILE" })
    }

    // 7. Named regression: miss-at-a-cost (NEAR_MISS never narrates total miss + HP loss; HP persists atomically in Room without unexplained revert)
    @Test
    fun regression_missAtACost_nearMissNotTotalMissWithHpLoss_andHpPersistsInRoom() = runBlocking {
        val h = newHarness("b1_miss_at_a_cost")
        val deck = LocationEntity("${h.cid}_L1", h.cid, "L1", "Cargo Hold", region = "Station", baseDescription = "High crates.", visited = true)
        h.repo.saveLocation(deck)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = deck.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        val startSheet = h.repo.getCharacterSheet(h.cid)!!
        assertEquals(24, startSheet.hp)

        // Force a NEAR_MISS Athletics roll (d20=10, mod=0 -> total 10 vs DC 13, diff = 3 -> NEAR_MISS)
        val fixedTenRandom = object : Random() {
            override fun nextBits(bitCount: Int): Int = 0
            override fun nextInt(from: Int, until: Int): Int = if (from == 1 && until == 21) 10 else from
        }
        var capturedTurnPrompt = ""
        TurnEngine(h.repo).executeTurn(
            campaignId = h.cid,
            playerInput = "I try to climb the high cargo stack using athletics",
            sheet = startSheet,
            rollRandom = fixedTenRandom,
            llmGenerate = { _, turnP ->
                capturedTurnPrompt = turnP
                "You scramble up the crates at the cost of a scraped boot and noisy clatter."
            }
        )
        // Must NEVER be labeled as total "Failed on Athletics check (NEAR_MISS)" and must NOT deduct unexplained HP
        assertFalse("NEAR_MISS must not report total failure", capturedTurnPrompt.contains("Failed on Athletics", ignoreCase = true))
        assertTrue("NEAR_MISS should communicate partial success", capturedTurnPrompt.contains("Partial success", ignoreCase = true))
        assertEquals(24, h.repo.getCharacterSheet(h.cid)!!.hp)

        // When real damage IS committed to Room (e.g., 24 -> 20), subsequent Room reads / turns MUST preserve 20/24 (never silently bounce back to 24/24)
        h.repo.saveCharacterSheet(h.cid, startSheet.withHpChange(-4))
        assertEquals(20, h.repo.getCharacterSheet(h.cid)!!.hp)
        TurnEngine(h.repo).executeTurn(
            campaignId = h.cid,
            playerInput = "I catch my breath and look around the hold",
            sheet = h.repo.getCharacterSheet(h.cid),
            llmGenerate = { _, _ -> "The crates tower over the dimly lit floor." }
        )
        assertEquals(20, h.repo.getCharacterSheet(h.cid)!!.hp)
    }

    // 8. Named regression: invented-agreement-summary
    @Test
    fun regression_inventedAgreementSummary_blocksUncommittedBountyAgreementAndPreservesRealEvents() = runBlocking {
        val h = newHarness("b1_invented_agreement_summary")
        val bar = LocationEntity("${h.cid}_L1", h.cid, "L1", "Harbor Cantina", region = "Port", baseDescription = "Dim bar.", visited = true)
        h.repo.saveLocation(bar)
        val npc = NpcEntity("${h.cid}_N1", h.cid, "N1", "Vora-Khan", homeLocationId = bar.id, lastSeenLocationId = bar.id, metState = "MET", role = "Salvage Broker")
        h.repo.saveNpc(npc)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = bar.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        // Enter conversation, add transcript without committing any quest acceptance or trade
        NpcConversationEngine.enterConversation(h.repo, h.cid, npc.id)
        h.repo.updateStateFlags(h.cid, createIfMissing = false) { st, fl ->
            val cs = NestedFlagsCodec.getConversationState(fl)
            NestedFlagsCodec.setConversationState(fl, cs.copy(transcript = listOf("Player: Got any bounties?", "Vora-Khan: Maybe, if you prove yourself.")))
            st
        }

        // LLM hallucinates bounty agreement -> MUST be rejected
        val sumAgreement = NpcConversationEngine.exitConversation(h.repo, h.cid) { _, _ ->
            "You agreed to take the bounty from Vora-Khan."
        }
        assertFalse("Summary must reject invented agreement: $sumAgreement", sumAgreement.contains("agreed", ignoreCase = true))
        assertTrue(sumAgreement.contains("Vora-Khan"))

        // Real committed event after bounded watermark IS surfaced honestly
        val q = QuestEntity("${h.cid}_Q1", h.cid, "Q1", "Salvage Run", status = "OFFERED", giverNpcId = npc.id)
        h.repo.saveQuest(q)
        NpcConversationEngine.enterConversation(h.repo, h.cid, npc.id)
        h.repo.acceptOfferedQuest(h.cid, q.id)
        val sumCommitted = NpcConversationEngine.exitConversation(h.repo, h.cid) { _, _ -> "Should not need LLM when committed event exists" }
        assertTrue(sumCommitted.contains("Vora-Khan"))
        assertTrue(sumCommitted.contains("Salvage Run"))
    }

    // 9. Named regression: mysterious-known-npc
    @Test
    fun regression_mysteriousKnownNpc_neverLabelsKnownNpcAsMysteriousOrStranger() = runBlocking {
        val h = newHarness("b1_mysterious_known_npc")
        val bar = LocationEntity("${h.cid}_L1", h.cid, "L1", "Harbor Cantina", region = "Port", baseDescription = "Dim bar.", visited = true)
        h.repo.saveLocation(bar)
        val npc = NpcEntity("${h.cid}_N1", h.cid, "N1", "Vora-Khan", homeLocationId = bar.id, lastSeenLocationId = bar.id, metState = "MET", role = "Salvage Broker")
        h.repo.saveNpc(npc)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = bar.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        NpcConversationEngine.enterConversation(h.repo, h.cid, npc.id)
        h.repo.updateStateFlags(h.cid, createIfMissing = false) { st, fl ->
            val cs = NestedFlagsCodec.getConversationState(fl)
            NestedFlagsCodec.setConversationState(fl, cs.copy(transcript = listOf("Player: Who runs the docks?", "Vora-Khan: Keep your head down.")))
            st
        }
        val sumMysterious = NpcConversationEngine.exitConversation(h.repo, h.cid) { _, _ ->
            "You chatted briefly with the mysterious NPC about the docks."
        }
        assertFalse("Known NPC must never be called mysterious NPC: $sumMysterious", sumMysterious.contains("mysterious", ignoreCase = true))
        assertFalse("Known NPC must never be called stranger: $sumMysterious", sumMysterious.contains("stranger", ignoreCase = true))
        assertTrue(sumMysterious.contains("Vora-Khan"))
    }

    // 10. Named regression: merchant-search-refusal (idempotent seeding, base vs effective price, buy qty-2, honest wilderness fallback)
    @Test
    fun regression_merchantSearchRefusal_idempotentSettlementMerchant_buyQty2_andHonestWildernessFallback() = runBlocking {
        val h = newHarness("b1_merchant_search", gold = 200)
        val post = LocationEntity("${h.cid}_L1", h.cid, "L1", "Driftway Trading Post", region = "Trading Post", baseDescription = "Bustling trade hub.", visited = true)
        val ruins = LocationEntity("${h.cid}_L2", h.cid, "L2", "Sunken Ruins", region = "Ruins", baseDescription = "Flooded ancient ruins.", visited = false)
        h.repo.saveLocation(post)
        h.repo.saveLocation(ruins)
        h.repo.saveEdge(LocationEdgeEntity("${h.cid}_E1", h.cid, post.id, ruins.id, travelMinutes = 20))
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = post.id, day = 1, minuteOfDay = 540, schemaVersion = 3))

        val engine = TurnEngine(h.repo)
        val firstSearch = engine.executeTurn(
            campaignId = h.cid,
            playerInput = "I look for a merchant",
            sheet = h.repo.getCharacterSheet(h.cid),
            llmGenerate = { _, _ -> "You spot the local trader's stall open for business." }
        )
        assertFalse("Must not code-refuse merchant search", firstSearch.narrationText.contains("don't know where merchant", ignoreCase = true))
        val shopsAfterFirst = h.repo.getShopsForCampaign(h.cid)
        assertTrue("Expected committed shop(s) at trading post", shopsAfterFirst.isNotEmpty())
        val npcCountAfterFirst = h.repo.getNpcs(h.cid).size

        // Idempotency check (Amendment 5): repeated search creates zero duplicate shops or keepers
        engine.executeTurn(
            campaignId = h.cid,
            playerInput = "I look for a merchant",
            sheet = h.repo.getCharacterSheet(h.cid),
            llmGenerate = { _, _ -> "The same merchant waves from behind the counter." }
        )
        assertEquals(shopsAfterFirst.size, h.repo.getShopsForCampaign(h.cid).size)
        assertEquals(npcCountAfterFirst, h.repo.getNpcs(h.cid).size)

        // Base price preserved separately from faction-adjusted effective buy price, and real buy quantity-2 succeeds exact-once
        val snap = h.repo.buildDmStateSnapshot(h.cid)
        val firstShop = snap.presentShops.first()
        val firstItem = firstShop.effectiveCatalog.first()
        assertTrue(firstItem.baseCostGp > 0)
        assertEquals(ConsequenceEngine.effectiveBuyPrice(firstItem.baseCostGp, firstShop.controllingFactionStanding), firstItem.effectiveBuyPrice)

        val beforeGold = h.repo.getCharacterSheet(h.cid)!!.gold
        val buyAttempt = CommerceActionResolver.tryResolve(
            repo = h.repo,
            campaignId = h.cid,
            playerInput = "buy 2 ${firstItem.name}",
            snapshot = snap
        )
        assertTrue(buyAttempt.handled)
        assertTrue(buyAttempt.resolved?.success == true)
        val afterSheet = h.repo.getCharacterSheet(h.cid)!!
        assertEquals(beforeGold - (firstItem.effectiveBuyPrice * 2), afterSheet.gold)
        assertEquals(2, afterSheet.inventory.firstOrNull { it.name.equals(firstItem.name, ignoreCase = true) }?.qty)

        // Non-trade wilderness/ruin location does NOT invent a merchant and honestly names nearest trade location
        h.repo.movePlayerTo(h.cid, ruins.id)
        var capturedRuinsPrompt = ""
        val ruinsSearch = engine.executeTurn(
            campaignId = h.cid,
            playerInput = "I look for a merchant",
            sheet = afterSheet,
            llmGenerate = { _, turnP ->
                capturedRuinsPrompt = turnP
                "There are no merchants in these flooded ruins; trade lies back at Driftway Trading Post."
            }
        )
        assertFalse(ruinsSearch.narrationText.contains("don't know where merchant", ignoreCase = true))
        assertTrue("Ruins should have zero shops", h.repo.getShopsForCampaign(h.cid).none { it.locationId == ruins.id })
        assertTrue("Prompt outcome should name nearest trade location", capturedRuinsPrompt.contains("Driftway Trading Post"))
    }

    // 11. Named regression: witness-consequence (Amendment 2 — attacking innocent with committed witness drops witness attitude, fires reaction, reflects in Journal/STATE)
    @Test
    fun regression_witnessConsequence_attackInnocentWithWitness_dropsAttitudeFiresReactionAndUpdatesJournalState() = runBlocking {
        val h = newHarness("b1_witness_consequence")
        val plaza = LocationEntity("${h.cid}_L1", h.cid, "L1", "Market Plaza", region = "Town", baseDescription = "Open square.", visited = true)
        val alley = LocationEntity("${h.cid}_L2", h.cid, "L2", "Back Alley", region = "Town", baseDescription = "Narrow lane.", visited = false)
        h.repo.saveLocation(plaza)
        h.repo.saveLocation(alley)
        h.repo.saveEdge(LocationEdgeEntity("${h.cid}_E1", h.cid, plaza.id, alley.id, travelMinutes = 5))

        val victim = NpcEntity("${h.cid}_N1", h.cid, "N1", "Bram Weaver", homeLocationId = plaza.id, lastSeenLocationId = plaza.id, metState = "MET", attitude = 0, role = "Clothier")
        val witness = NpcEntity("${h.cid}_N2", h.cid, "N2", "Mina Kettle", homeLocationId = plaza.id, lastSeenLocationId = plaza.id, metState = "MET", attitude = 2, role = "Baker")
        h.repo.saveNpc(victim)
        h.repo.saveNpc(witness)
        h.repo.saveStateLocked(h.cid, StoryStateEntity(h.cid, currentLocationId = plaza.id, day = 1, minuteOfDay = 600, schemaVersion = 3))

        val res = TurnEngine(h.repo).executeTurn(
            campaignId = h.cid,
            playerInput = "I punch Bram Weaver",
            sheet = h.repo.getCharacterSheet(h.cid),
            llmGenerate = { _, _ -> "You strike Bram Weaver as Mina Kettle gasps." }
        )
        assertTrue(res.combatTriggered)

        // Ledger recorded ATTACK_INNOCENT with witness included
        val attackEv = h.repo.getEvents(h.cid).firstOrNull { it.type == "ATTACK_INNOCENT" }
        assertNotNull("Expected ATTACK_INNOCENT ledger event", attackEv)
        assertTrue(attackEv!!.witnessIdsJson.contains(witness.id))

        // Witness attitude dropped in Room (not left at +2!)
        val updatedWitness = h.repo.getNpcs(h.cid).first { it.id == witness.id }
        assertTrue("Expected witness attitude < 2 after witnessing assault, got ${updatedWitness.attitude}", updatedWitness.attitude < 2)

        // Code-chosen reaction fired with real state effect (fled to alley OR avoiding OR scheduled guards)
        val flagsAfter = JSONObject(h.repo.getState(h.cid)!!.flags)
        val witnessMovedOrAvoiding = updatedWitness.lastSeenLocationId == alley.id ||
            NestedFlagsCodec.getNpcAvoidingUntilDay(flagsAfter, witness.id) > 0
        val guardsScheduled = WorldClockEngine.getScheduledEvents(flagsAfter).isNotEmpty()
        assertTrue("Expected real witness reaction state effect (flee/avoid/call-guards)", witnessMovedOrAvoiding || guardsScheduled)

        // Journal People and STATE reflect updated witness attitude & recent consequence event
        val journalWitness = h.repo.getJournalPeople(h.cid).first { it.id == witness.id }
        assertEquals(updatedWitness.attitude, journalWitness.attitudeScore)
        val stateBlock = h.repo.formatDmStateBlock(h.repo.buildDmStateSnapshot(h.cid))
        assertTrue(stateBlock.contains("Bram Weaver", ignoreCase = true))
    }

    // 12. Named regression: voice-capture-guard (early release before onReady cancels cleanly & drops ambient results)
    @Test
    fun regression_voiceCaptureGuard_earlyReleaseBeforeReadyCancelsAndDropsAmbientResults() {
        val guard = VoiceCaptureSessionGuard()

        // Scenario A: User taps/releases BEFORE onReadyForSpeech() fires -> requestStop returns false (must cancel)
        val t1 = guard.beginSession()
        assertTrue(guard.isRequested)
        assertFalse(guard.isReady)

        val shouldGracefulStop = guard.requestStop()
        assertFalse("Early release before ready must trigger cancel, not leave mic hot", shouldGracefulStop)
        assertFalse(guard.isActive)

        // Late onReadyForSpeech and onResults from Android SpeechRecognizer MUST be rejected
        assertFalse(guard.onReady(t1))
        assertFalse("Ambient result after early release must be dropped", guard.consumeResult(t1))

        // Scenario B: Intentional hold until ready -> release -> result accepted once, duplicate/late dropped
        val t2 = guard.beginSession()
        assertTrue(guard.onReady(t2))
        assertTrue(guard.isReady)
        assertTrue("Release after onReady should gracefully stop to transcribe held speech", guard.requestStop())
        assertTrue("Valid held speech result must be delivered once", guard.consumeResult(t2))
        assertFalse("Duplicate result delivery must be rejected", guard.consumeResult(t2))

        // Scenario C: Cancel (drag off / screen leave / ON_PAUSE) invalidates active session and drops results
        val t3 = guard.beginSession()
        assertTrue(guard.onReady(t3))
        guard.cancel()
        assertFalse(guard.isActive)
        assertFalse("Result after cancel/pause must be dropped", guard.consumeResult(t3))
    }
}
