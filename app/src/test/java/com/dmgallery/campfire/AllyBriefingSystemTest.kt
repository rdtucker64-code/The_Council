package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.TurnEngine
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/**
 * Theme-agnostic unit tests for the generic Ally + Briefing System.
 * Uses a standalone sci-fi stub (Orbital Station Helios-9, Engineer Sora Lin)
 * with zero Debug One-Shot #1 data.
 */
class AllyBriefingSystemTest {

    private fun setupRepo(): Triple<StoryRepository, InMemoryKbEntryDao, InMemoryCharacterDao> {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val charDao = InMemoryCharacterDao()
        val relDao = InMemoryRelationDao()
        return Triple(StoryRepository(storyDao, kbDao, campDao, charDao, relDao), kbDao, charDao)
    }

    private suspend fun seedSciFiStub(
        repo: StoryRepository,
        campaignId: String,
        soraLocationSuffix: String = "L1",
        turnsPerBell: Int = 4
    ): CharacterSheet {
        val dao = repo
        val l1Id = "${campaignId}_L1"
        val l2Id = "${campaignId}_L2"
        val q1Id = "${campaignId}_Q1"
        val soraId = "${campaignId}_N1"
        val docId = "${campaignId}_N2"
        val clueId = "${campaignId}_C1"

        val flags = JSONObject()
        NestedFlagsCodec.setAllyJobs(
            flags,
            listOf(
                AllyJobSpec(
                    allyId = soraId,
                    jobId = "BYPASS_BULKHEAD",
                    skill = "Sleight of Hand",
                    bonus = 3,
                    homeTaskLocationId = l1Id,
                    autonomous = false,
                    requiresPresence = true,
                    dc = 12,
                    targetClueId = clueId,
                    unlockClueGroup = "AIRLOCK",
                    setFlagOnSuccess = "bulkhead_open",
                    partialFlagOnNearMiss = "bulkhead_half_wired",
                    description = "bypass the airlock bulkhead"
                )
            )
        )

        dao.saveStateLocked(
            campaignId,
            StoryStateEntity(
                campaignId = campaignId,
                day = 1,
                minuteOfDay = 480,
                currentLocationId = l1Id,
                worldStage = "Orbital Lockdown",
                clockUnit = "turns",
                clockValue = 0,
                clockMax = 16,
                flags = flags.toString(),
                legacyMode = false
            )
        )
        dao.saveLocations(
            campaignId,
            listOf(
                LocationEntity(
                    id = l1Id,
                    campaignId = campaignId,
                    rosterId = "L1",
                    name = "Docking Bay",
                    region = "Helios-9",
                    baseDescription = "A pressurized steel bay facing the sealed airlock bulkhead.",
                    pointsOfInterest = "Airlock Bulkhead, Telemetry Console",
                    visited = true
                ),
                LocationEntity(
                    id = l2Id,
                    campaignId = campaignId,
                    rosterId = "L2",
                    name = "Reactor Bay",
                    region = "Helios-9",
                    baseDescription = "Humming coolant conduits and auxiliary relays.",
                    pointsOfInterest = "Coolant Manifold",
                    visited = true
                )
            )
        )
        dao.saveEdge(
            LocationEdgeEntity(
                id = "${campaignId}_E1",
                campaignId = campaignId,
                fromId = l1Id,
                toId = l2Id,
                travelMinutes = 10
            )
        )
        dao.saveNpcs(
            campaignId,
            listOf(
                NpcEntity(
                    id = soraId,
                    campaignId = campaignId,
                    rosterId = "N1",
                    name = "Sora Lin",
                    role = "Chief Engineer",
                    homeLocationId = "${campaignId}_$soraLocationSuffix",
                    lastSeenLocationId = "${campaignId}_$soraLocationSuffix",
                    metState = "MET",
                    attitude = 0,
                    status = "ALIVE"
                ),
                NpcEntity(
                    id = docId,
                    campaignId = campaignId,
                    rosterId = "N2",
                    name = "Dr. Kell",
                    role = "Station Medic",
                    homeLocationId = l1Id,
                    lastSeenLocationId = l1Id,
                    metState = "MET",
                    attitude = 0,
                    status = "ALIVE"
                )
            )
        )
        dao.saveQuest(
            QuestEntity(
                id = q1Id,
                campaignId = campaignId,
                rosterId = "Q1",
                title = "Escape Helios-9",
                status = "ACTIVE"
            )
        )
        // Existing step 0 (Q1.1) — briefing must NOT collide with this!
        dao.saveQuestStep(
            QuestStepEntity(
                id = "${q1Id}_S0",
                campaignId = campaignId,
                questId = q1Id,
                rosterId = "Q1.1",
                idx = 0,
                text = "Restore power to the shuttle bay",
                status = "ACTIVE"
            )
        )
        dao.saveClue(
            ClueEntity(
                id = clueId,
                campaignId = campaignId,
                questId = q1Id,
                rosterId = "C1",
                title = "Bulkhead Override",
                text = "The airlock bulkhead locks hiss open, clearing the way to the shuttle.",
                locationId = l1Id,
                route = "GROUP:AIRLOCK",
                status = "HIDDEN",
                triggerSkill = "Sleight of Hand",
                triggerDc = 14,
                plainSight = false,
                active = true
            )
        )

        AllyBriefingEngine.seedBriefing(
            repo = repo,
            campaignId = campaignId,
            briefing = OneShotBriefing(
                questId = q1Id,
                target = "Shuttle Pod 4 beyond the airlock bulkhead",
                exitOrRendezvous = "Docking Bay launch cradle",
                successCondition = "Bypass the bulkhead and launch before orbit decays",
                crew = listOf(
                    BriefingCrewMember(soraId, "Sora Lin", "Bypass the airlock bulkhead")
                ),
                planSteps = listOf(
                    BriefingPlanStep(1, "Have Sora Lin bypass the airlock bulkhead", completionClueGroup = "AIRLOCK", completionJobId = "BYPASS_BULKHEAD"),
                    BriefingPlanStep(2, "Board Shuttle Pod 4 and launch", completionFlag = "shuttle_launched")
                )
            )
        )

        val sheet = CharacterSheet(name = "Commander Rae", cls = "Rogue", level = 3)
        repo.saveCharacterSheet(campaignId, sheet)
        return sheet
    }

    @Test
    fun briefing_DoesNotCollideWithStep0_VisibleInJournal_AndAlwaysEligibleInConversation() = runBlocking {
        val (repo, kbDao, _) = setupRepo()
        val cid = "stub_briefing"
        val sheet = seedSciFiStub(repo, cid)

        // 1. Briefing step is seeded at distinct idx = -1 / BRIEFING without overwriting Q1.1 at idx = 0
        val steps = repo.getStepsForQuest("${cid}_Q1").sortedBy { it.idx }
        assertTrue("Expected BRIEFING step at idx -1", steps.any { it.rosterId == AllyBriefingEngine.BRIEFING_STEP_ROSTER_ID && it.idx == -1 && it.status == "DONE" })
        assertTrue("Expected original Q1.1 step at idx 0 intact", steps.any { it.rosterId == "Q1.1" && it.idx == 0 })

        // 2. Journal exposes briefing record and nextStep = plan step 1
        val quests = repo.getJournalQuests(cid)
        assertEquals(1, quests.size)
        val q = quests.first()
        assertNotNull("Briefing must be attached to QuestJournalItem", q.briefing)
        assertEquals("Have Sora Lin bypass the airlock bulkhead", q.nextStep)

        // 3. Persisted in Room StoryStateEntity.flags (KB mirror deleted in Phase 2)
        val flagsObj = JSONObject(repo.getState(cid)!!.flags)
        assertNotNull("Expected OneShotBriefing in StoryStateEntity.flags", NestedFlagsCodec.getOneShotBriefing(flagsObj))

        // 4. Even at hostile attitude (-2), asking "What's the plan again?" returns briefing + journal pointer
        val sora = repo.getNpcs(cid).first { it.rosterId == "N1" }
        val hostileSora = sora.copy(attitude = -2)
        repo.saveNpc(hostileSora)
        NpcConversationEngine.enterConversation(repo, cid, hostileSora.id)
        val convRes = NpcConversationEngine.handleConversationTurn(
            repo = repo,
            campaignId = cid,
            playerInput = "What's the plan again?",
            sheet = sheet,
            llmGenerate = { _, _ -> "Keep your visor down and move." }
        )
        assertTrue(
            "Expected briefing next step in reply, got: ${convRes.replyText}",
            convRes.replyText.contains("bypass the airlock bulkhead", ignoreCase = true)
        )
        assertTrue(
            "Expected journal pointer in reply, got: ${convRes.replyText}",
            convRes.replyText.contains("Journal", ignoreCase = true)
        )
    }

    @Test
    fun presenceRule_AbsentAllyRedirect_NeverSilentlySwaps() = runBlocking {
        val (repo, _, _) = setupRepo()
        val cid = "stub_presence"
        val sheet = seedSciFiStub(repo, cid, soraLocationSuffix = "L2") // Sora is in Reactor Bay, player in Docking Bay
        val engine = TurnEngine(repo)

        val res = engine.executeTurn(
            campaignId = cid,
            playerInput = "Sora, bypass the bulkhead",
            sheet = sheet
        ) { _, _ -> "Unused" }

        assertTrue(
            "Expected absent-ally redirect naming both rooms, got: ${res.narrationText}",
            res.narrationText.contains("Sora Lin isn't in Docking Bay — they're in Reactor Bay", ignoreCase = true)
        )
        val flags = JSONObject(repo.getState(cid)!!.flags)
        assertTrue("No task should be created when ally is absent", NestedFlagsCodec.getAllyTasks(flags).isEmpty())
    }

    @Test
    fun orderHelpAndSharedBellHook_UnlocksClueAdvancesBriefingAndEmitsNarratorLine() = runBlocking {
        val (repo, _, _) = setupRepo()
        val cid = "stub_order_bell"
        val sheet = seedSciFiStub(repo, cid, soraLocationSuffix = "L1", turnsPerBell = 2)
        val engine = TurnEngine(repo)

        // 1. Order Sora via TurnEngine (routes to ORDER_ALLY, creates task, costs 1 turn)
        val orderRes = engine.executeTurn(
            campaignId = cid,
            playerInput = "Sora, bypass the bulkhead",
            sheet = sheet
        ) { _, _ -> "Unused" }
        assertTrue("Order should be accepted: ${orderRes.narrationText}", orderRes.narrationText.contains("Sora Lin", ignoreCase = true))

        val flagsAfterOrder = JSONObject(repo.getState(cid)!!.flags)
        val tasks = NestedFlagsCodec.getAllyTasks(flagsAfterOrder)
        assertEquals(1, tasks.size)
        assertEquals(AllyTaskStatus.ORDERED, tasks.first().status)
        assertEquals(1, tasks.first().dueBell)

        // 2. Player Helps Sora (expires at dueBell = 1, not a fixed +6 turns)
        val helpRes = engine.executeTurn(
            campaignId = cid,
            playerInput = "Help Sora bypass the bulkhead",
            sheet = sheet
        ) { _, _ -> "Unused" }
        assertTrue("Help should be accepted: ${helpRes.narrationText}", helpRes.narrationText.contains("advantage", ignoreCase = true))

        // Trigger ally task resolution on the next phase tick (Bell 1)
        AllyBriefingEngine.runAllyTurns(repo, cid, newBell = 1, sheet = sheet)
        val flagsAfterBell = JSONObject(repo.getState(cid)!!.flags)
        val tasksAfterBell = NestedFlagsCodec.getAllyTasks(flagsAfterBell)
        assertTrue("Task should have been evaluated on Bell 1", tasksAfterBell.first().status != AllyTaskStatus.ORDERED)

        // Verify LocationEvent and world fact (ALLY_ACTION) were written
        val locEvents = repo.getLocationEvents(cid, "${cid}_L1")
        assertTrue("Expected LocationEvent for ally action", locEvents.any { it.text.contains("Sora Lin") })
        val worldEvents = repo.getEvents(cid)
        assertTrue("Expected ALLY_ACTION world fact", worldEvents.any { it.type == "ALLY_ACTION" && it.payload.contains("Sora Lin") })

        // Verify narrator prompt includes ALLY ACTIONS THIS BELL line
        val beat = BeatDirector.assembleBeat(
            playerAction = "wait",
            outcome = "You wait.",
            locationName = "Docking Bay",
            locationDescription = "Steel bay.",
            presentNpcs = emptyList(),
            revealText = null,
            worldClockEvent = null,
            exits = emptyList(),
            pois = emptyList(),
            sceneGoal = "Escape",
            allyBellActions = NestedFlagsCodec.getLastBellAllyActions(flagsAfterBell)
        )
        val prompt = PromptAssembler.buildNarratorTurnPrompt(beat)
        assertTrue("Narrator prompt must contain ALLY ACTIONS THIS BELL line:\n$prompt", prompt.contains("ALLY ACTIONS THIS BELL:"))
    }

    @Test
    fun failForwardNearMissAndSuccess_WithDeterministicRandom() = runBlocking {
        val (repo, _, _) = setupRepo()
        val cid = "stub_fail_forward"
        val sheet = seedSciFiStub(repo, cid, soraLocationSuffix = "L1", turnsPerBell = 4)

        // Order Sora directly
        val ordered = AllyBriefingEngine.handleAllyOrder(repo, cid, "${cid}_N1", "bypass", "${cid}_L1", 0, 0)
        assertTrue(ordered.accepted)

        // Clue triggerDc = 14, Sora bonus = +3 -> roll of 9 gives total 12 (miss by 2 = fail-forward partial progress)
        val nearMissRandom = object : Random() {
            override fun nextBits(bitCount: Int): Int = 0
            override fun nextInt(from: Int, until: Int): Int = 9
        }
        val nearMissOut = AllyBriefingEngine.runAllyTurns(repo, cid, newBell = 1, sheet = sheet, random = nearMissRandom)
        assertEquals(1, nearMissOut.size)
        assertEquals(AllyTaskStatus.IN_PROGRESS, nearMissOut.first().status)
        val flagsMid = JSONObject(repo.getState(cid)!!.flags)
        assertTrue("Near-miss partial flag should be set", flagsMid.optBoolean("bulkhead_half_wired", false))

        // Next bell: DC reduced by 2 (14 -> 12), roll of 10 + 3 = 13 >= 12 -> DONE!
        val successRandom = object : Random() {
            override fun nextBits(bitCount: Int): Int = 0
            override fun nextInt(from: Int, until: Int): Int = 10
        }
        val winOut = AllyBriefingEngine.runAllyTurns(repo, cid, newBell = 2, sheet = sheet, random = successRandom)
        assertEquals(1, winOut.size)
        assertEquals(AllyTaskStatus.DONE, winOut.first().status)

        val clueAfter = repo.getClues(cid).first { it.rosterId == "C1" }
        assertTrue("Bulkhead clue must be unlocked on ally success", clueAfter.found)
        val questsAfter = repo.getJournalQuests(cid)
        assertEquals("Briefing nextStep must advance to plan step 2", "Board Shuttle Pod 4 and launch", questsAfter.first().nextStep)
    }

    @Test
    fun allyHelpsPlayer_AndCombatHelpAppliesAdvantageOnceWithoutStacking() = runBlocking {
        val (repo, _, _) = setupRepo()
        val cid = "stub_help_both"
        seedSciFiStub(repo, cid, soraLocationSuffix = "L1")

        // 1. Ally helps player (present, non-busy, matching skill) -> advantage; if already advantaged -> DC -4
        val helpNorm = AllyBriefingEngine.resolveAllyHelpForPlayer(repo, cid, "${cid}_L1", "Sleight of Hand", alreadyHasAdvantage = false)
        assertTrue(helpNorm.helped)
        assertTrue(helpNorm.grantAdvantage)
        assertEquals(0, helpNorm.dcAdjustment)

        val helpAdv = AllyBriefingEngine.resolveAllyHelpForPlayer(repo, cid, "${cid}_L1", "Sleight of Hand", alreadyHasAdvantage = true)
        assertTrue(helpAdv.helped)
        assertFalse(helpAdv.grantAdvantage)
        assertEquals(-4, helpAdv.dcAdjustment)

        // 2. CombatTurns Help: sets helpedAllyId matching turn.allies.id, no stacking, applies RollMode.ADVANTAGE once in allyTurn()
        val sheet = CharacterSheet(name = "Commander Rae", cls = "Fighter", level = 3, hp = 24, hpMax = 24)
        val foe = Enemy(id = "foe_1", baseName = "Drone", label = "Security Drone", hpMax = 20, hp = 20, ac = 12, attackName = "Laser", attackBonus = 3, damageExpr = "1d4", x = 3, y = 2)
        val combat = CombatState(
            active = true,
            round = 1,
            enemies = listOf(foe),
            turnOrder = listOf("player", foe.id),
            turnIndex = 0,
            playerInitiative = 15,
            playerX = 2,
            playerY = 2
        )
        val turnWithAlly = CombatTurns.addCompanion(TurnState(), name = "Sora Lin", template = "Guard")
        val allyId = turnWithAlly.allies.first().id

        val afterHelp = CombatTurns.takeAction(combat, turnWithAlly, sheet, "Help")
        assertTrue(afterHelp.ok)
        assertEquals("helpedAllyId must match the ally Enemy.id in turn.allies", allyId, afterHelp.turn.helpedAllyId)

        // Stacking check: second Help in same round (using extraActions) does not duplicate
        val withExtra = afterHelp.turn.copy(economy = afterHelp.turn.economy.copy(extraActions = 1))
        val secondHelp = CombatTurns.takeAction(combat, withExtra, sheet, "Help")
        assertTrue(secondHelp.turn.log.last().contains("no stacking", ignoreCase = true))

        // End turn -> allyTurn consumes helpedAllyId (rolls two d20s and keeps higher) and clears it
        var rollsCalled = 0
        val seqRandom = object : Random() {
            private val seq = intArrayOf(3, 18, 4, 4, 4, 4, 4, 4)
            override fun nextBits(bitCount: Int): Int = 0
            override fun nextInt(from: Int, until: Int): Int {
                val idx = rollsCalled++
                return if (until == 21 && from == 1) seq.getOrElse(idx) { 10 } else from
            }
        }
        val endOut = CombatTurns.endTurn(combat, afterHelp.turn, sheet, random = seqRandom)
        assertEquals("helpedAllyId must be cleared after round", "", endOut.outcome.turn.helpedAllyId)
        assertTrue("Ally should have hit using the advantage roll (18)", endOut.round.logSummary.contains("Sora Lin hit"))
    }

    @Test
    fun advanceTime_SurfacesNpcTravelOutcomeMessages() = runBlocking {
        val (repo, _, _) = setupRepo()
        val cid = "stub_travel_msg"
        seedSciFiStub(repo, cid, soraLocationSuffix = "L2") // Sora in Reactor Bay

        // Put Sora in transit to Docking Bay (edge is 10m; advance 0m to queue transit)
        val queued = TieredMapEngine.requestNpcTravel(repo, cid, "${cid}_N1", "${cid}_L1", elapsedMinutes = 0)
        assertTrue(queued.inTransit)

        // Advance time by 10 minutes -> Sora arrives and advanceTime surfaces NpcTravelOutcome.message
        val adv = repo.advanceTime(cid, reason = "search", minutesOverride = 10)
        assertTrue(
            "Expected npcTravelMessages to surface Sora Lin arrival, got: ${adv.npcTravelMessages}",
            adv.npcTravelMessages.any { it.contains("Sora Lin") && it.contains("arrived", ignoreCase = true) }
        )
    }
}
