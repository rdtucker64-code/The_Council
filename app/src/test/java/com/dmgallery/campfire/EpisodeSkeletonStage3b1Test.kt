package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.NpcRoutineEngine
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/**
 * Step 2b Phase 3b-i tests:
 * - Single clue choke point, REVEAL_CLUE re-entry, stale conversation flags protection
 * - Location & roll choke points
 * - Deadline once-only & early-completion immutability
 * - Pending message queue drain semantics
 * - CLOSED_CIRCLE isolation & post-completion resume + open-world parity
 * - Integrated lazy path through StoryRepository.advanceTime with deadlock timeout
 * - Prompt safety, startMinuteOfDay == null, credibility seeding, sceneMoodLine
 * - Architecture source-scan invariants
 */
class EpisodeSkeletonStage3b1Test {

    private class InMemoryTroopDao : TroopDao {
        val troops = LinkedHashMap<String, TroopEntity>()
        override suspend fun getById(id: String): TroopEntity? = troops[id]
        override suspend fun getForTownMap(campaignId: String, townMapId: String): List<TroopEntity> =
            troops.values.filter { it.campaignId == campaignId && it.townMapId == townMapId }
        override suspend fun getAllForCampaign(campaignId: String): List<TroopEntity> =
            troops.values.filter { it.campaignId == campaignId }
        override suspend fun save(troop: TroopEntity) { troops[troop.id] = troop }
        override suspend fun saveAll(troops: List<TroopEntity>) { troops.forEach { this.troops[it.id] = it } }
        override suspend fun delete(id: String) { troops.remove(id) }
        override suspend fun deleteForCampaign(campaignId: String) {
            troops.entries.removeAll { it.value.campaignId == campaignId }
        }
    }

    private fun newRepo(): Triple<StoryRepository, InMemoryStoryDao, InMemoryCharacterDao> {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val charDao = InMemoryCharacterDao()
        val repo = StoryRepository(storyDao = storyDao, kbDao = kbDao, characterDao = charDao)
        return Triple(repo, storyDao, charDao)
    }

    private fun resolveMainJavaRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val candidate = File(dir, "app/src/main/java")
            if (candidate.isDirectory) return candidate
            val direct = File(dir, "src/main/java")
            if (direct.isDirectory && dir?.name == "app") return direct
            dir = dir?.parentFile
        }
        error("Could not locate app/src/main/java starting from ${System.getProperty("user.dir")}")
    }

    // ------------------------------------------------------------------ 1. Clue Choke Point & Dispatch Safety

    @Test
    fun markClueFoundIsSingleChokePointAndPreservesOriginalFoundDay() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "b1_clue_choke"
        storyDao.saveState(StoryStateEntity(campaignId = cid, day = 2, minuteOfDay = 600))
        EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON)

        // First call flips HIDDEN -> FOUND on day 2 and increments clues_found to 1
        val first = repo.markClueFound(cid, "clue_victim_room")
        assertNotNull(first)
        assertEquals("FOUND", first!!.status)
        assertEquals(2, first.foundDay)
        val c1 = WorldClockEngine.getWorldCounters(JSONObject(storyDao.getState(cid)!!.flags))
            .first { it.key == "clues_found" }.value
        assertEquals(1, c1)

        // Advance day to 5 and call markClueFound again -> returns null, keeps foundDay == 2, no double count
        val stNow = storyDao.getState(cid)!!
        storyDao.saveState(stNow.copy(day = 5))
        val second = repo.markClueFound(cid, "clue_victim_room")
        assertNull("Second markClueFound must return null", second)
        val stored = storyDao.getClues(cid).first { it.rosterId == "clue_victim_room" }
        assertEquals("Original foundDay must be preserved", 2, stored.foundDay)
        val c2 = WorldClockEngine.getWorldCounters(JSONObject(storyDao.getState(cid)!!.flags))
            .first { it.key == "clues_found" }.value
        assertEquals(1, c2)
    }

    @Test
    fun unlockClueGroupOrIdEmitsOncePerNewlyFlippedClueAndReturnsNonNull() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "b1_clue_group"
        val groupSkel = BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON.copy(
            rules = BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON.rules + Rule(
                ruleId = "count_clue_events",
                trigger = EpisodeTriggerKind.ON_CLUE_FOUND,
                once = false,
                effects = listOf(WorldEffectSpec(WorldEffectKind.DELTA_COUNTER, target = "clue_events", amount = 1))
            ),
            modules = BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON.modules + MechanicModuleSpec.Counter(
                counters = listOf(WorldCounterState("clue_events", value = 0, min = 0, max = 20))
            )
        )
        EpisodeRunner.startEpisode(repo, cid, groupSkel)
        val locId = storyDao.getState(cid)!!.currentLocationId

        // Add two clues sharing GROUP:LEDGER
        storyDao.saveClue(ClueEntity("${cid}_g1", cid, rosterId = "g1", title = "Ledger A", text = "Part A", locationId = locId, route = "GROUP:LEDGER", status = "HIDDEN"))
        storyDao.saveClue(ClueEntity("${cid}_g2", cid, rosterId = "g2", title = "Ledger B", text = "Part B", locationId = locId, route = "GROUP:LEDGER", status = "HIDDEN"))

        val first = NpcConversationEngine.unlockClueGroupOrId(repo, cid, "LEDGER")
        assertNotNull(first)
        val evCount1 = WorldClockEngine.getWorldCounters(JSONObject(storyDao.getState(cid)!!.flags))
            .first { it.key == "clue_events" }.value
        assertEquals("2-clue group must emit once per newly flipped clue", 2, evCount1)

        // Second call emits 0 additional events and still returns non-null
        val second = NpcConversationEngine.unlockClueGroupOrId(repo, cid, "LEDGER")
        assertNotNull("Second unlockClueGroupOrId must still return non-null", second)
        val evCount2 = WorldClockEngine.getWorldCounters(JSONObject(storyDao.getState(cid)!!.flags))
            .first { it.key == "clue_events" }.value
        assertEquals("Second call must emit 0 additional ClueFound events", 2, evCount2)
    }

    @Test
    fun revealClueEffectInsideDispatchDoesNotDeadlockAndFiresQueuedClueRule() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "b1_reveal_clue_reentry"

        val skel = EpisodeSkeleton(
            skeletonId = "reveal_clue_test",
            titleField = TextField("t", 40, TextFieldKind.DESCRIPTIVE, defaultFallback = "RevealTest"),
            hookField = TextField("h", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Hook"),
            locationSlots = listOf(LocationSlot("l1", "room", descriptionField = TextField("d1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Room"))),
            castSlots = listOf(CastSlot("c1", "guard", startLocationSlot = "l1", publicBioField = TextField("b1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Guard"))),
            modules = listOf(
                MechanicModuleSpec.ClueVerdict(
                    clues = listOf(ClueSlotSpec("c_hidden", locationSlot = "l1", textField = TextField("tc", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Hidden key"))),
                    minCluesForSuccess = 1,
                    minCluesForPartial = 1,
                    targetSlotId = "c1"
                ),
                MechanicModuleSpec.Counter(counters = listOf(WorldCounterState("clue_rule_hits", value = 0, min = 0, max = 10)))
            ),
            rules = listOf(
                Rule(
                    ruleId = "trigger_reveal",
                    trigger = EpisodeTriggerKind.ON_PLAYER_ACTION,
                    triggerFilter = "SEARCH_SECRET",
                    once = true,
                    effects = listOf(WorldEffectSpec(WorldEffectKind.REVEAL_CLUE, target = "c_hidden"))
                ),
                Rule(
                    ruleId = "react_to_clue",
                    trigger = EpisodeTriggerKind.ON_CLUE_FOUND,
                    triggerFilter = "c_hidden",
                    once = true,
                    effects = listOf(
                        WorldEffectSpec(WorldEffectKind.DELTA_COUNTER, target = "clue_rule_hits", amount = 1),
                        WorldEffectSpec(WorldEffectKind.SET_FLAG, target = "clue_reacted", value = "true")
                    )
                )
            ),
            outcomes = mapOf(
                OutcomeTier.SUCCESS to OutcomeBlock(OutcomeTier.SUCCESS, epilogueField = TextField("ew", 80, TextFieldKind.EPILOGUE, defaultFallback = "Win")),
                OutcomeTier.FAIL to OutcomeBlock(OutcomeTier.FAIL, epilogueField = TextField("ef", 80, TextFieldKind.EPILOGUE, defaultFallback = "Fail"))
            )
        )

        EpisodeRunner.startEpisode(repo, cid, skel)

        val res = withTimeout(2_000L) {
            EpisodeRunner.dispatch(repo, cid, EpisodeEvent.PlayerAction("SEARCH_SECRET"))
        }
        assertTrue("trigger_reveal" in res.firedRuleIds)
        assertTrue("Queued ClueFound rule must fire after lock release", "react_to_clue" in res.firedRuleIds)
        assertTrue(storyDao.getClues(cid).first { it.rosterId == "c_hidden" }.found)

        val flags = JSONObject(storyDao.getState(cid)!!.flags)
        assertEquals(1, WorldClockEngine.getWorldCounters(flags).first { it.key == "clues_found" }.value)
        assertEquals(1, WorldClockEngine.getWorldCounters(flags).first { it.key == "clue_rule_hits" }.value)
        assertEquals("true", NestedFlagsCodec.getActiveEpisode(flags)!!.episodeFlags["clue_reacted"])
    }

    @Test
    fun conversationClueUnlockDoesNotClobberActiveEpisodeFlags() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "b1_conv_no_clobber"
        val skel = BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON.copy(
            rules = BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON.rules + Rule(
                ruleId = "mark_staff_clue_seen",
                trigger = EpisodeTriggerKind.ON_CLUE_FOUND,
                triggerFilter = "clue_burned_scrap",
                once = true,
                effects = listOf(WorldEffectSpec(WorldEffectKind.SET_FLAG, target = "staff_clue_flagged", value = "true"))
            )
        )
        EpisodeRunner.startEpisode(repo, cid, skel)

        // Move player to service_area where staff_member starts, raise staff attitude to 1 so TRUST gate is met
        val staff = storyDao.getNpcs(cid).first { it.rosterId == "staff_member" }
        storyDao.saveNpc(staff.copy(attitude = 1))
        repo.movePlayerTo(cid, staff.homeLocationId)

        val enter = NpcConversationEngine.enterConversation(repo, cid, staff.id)
        assertTrue(enter.entered)

        // Conversation turn asking about smoke/furnace reveals f_staff_hearth -> unlocks clue_burned_scrap
        NpcConversationEngine.handleConversationTurn(
            repo = repo,
            campaignId = cid,
            playerInput = "Did you see smoke or burned papers in the furnace?",
            llmGenerate = { _, _ -> "Someone hurried in here and shoved papers into the hearth." }
        )

        val rtAfter = NestedFlagsCodec.getActiveEpisode(JSONObject(storyDao.getState(cid)!!.flags))!!
        assertTrue("mark_staff_clue_seen must remain in firedRuleIds after conversation save", "mark_staff_clue_seen" in rtAfter.firedRuleIds)
        assertEquals("true", rtAfter.episodeFlags["staff_clue_flagged"])
    }

    // ------------------------------------------------------------------ 2. Location & Roll Choke Points

    @Test
    fun movePlayerToAndResolveAndReportEmitEventsCorrectly() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "b1_loc_and_roll"

        val skel = EpisodeSkeleton(
            skeletonId = "loc_roll_test",
            titleField = TextField("t", 40, TextFieldKind.DESCRIPTIVE, defaultFallback = "LocRoll"),
            hookField = TextField("h", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Hook"),
            locationSlots = listOf(
                LocationSlot("l1", "room", connectedTo = listOf("l2"), descriptionField = TextField("d1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "R1")),
                LocationSlot("l2", "room", connectedTo = listOf("l1"), descriptionField = TextField("d2", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "R2"))
            ),
            castSlots = listOf(CastSlot("c1", "guard", startLocationSlot = "l1", publicBioField = TextField("b1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Guard"))),
            modules = listOf(
                MechanicModuleSpec.Counter(counters = listOf(WorldCounterState("entries", value = 0, min = 0, max = 10)))
            ),
            rules = listOf(
                Rule(
                    ruleId = "on_enter_l2",
                    trigger = EpisodeTriggerKind.ON_LOCATION_ENTERED,
                    triggerFilter = "l2",
                    once = false,
                    effects = listOf(WorldEffectSpec(WorldEffectKind.DELTA_COUNTER, target = "entries", amount = 1))
                ),
                Rule(
                    ruleId = "on_lockpick_pass",
                    trigger = EpisodeTriggerKind.ON_ROLL_RESOLVED,
                    triggerFilter = "pick_lock",
                    conditions = ConditionExpr.Leaf(WorldConditionSpec(WorldConditionKind.ROLL_PASSED, target = "pick_lock")),
                    once = true,
                    effects = listOf(WorldEffectSpec(WorldEffectKind.SET_FLAG, target = "lock_opened", value = "true"))
                )
            ),
            outcomes = mapOf(
                OutcomeTier.SUCCESS to OutcomeBlock(OutcomeTier.SUCCESS, epilogueField = TextField("ew", 80, TextFieldKind.EPILOGUE, defaultFallback = "Win")),
                OutcomeTier.FAIL to OutcomeBlock(OutcomeTier.FAIL, epilogueField = TextField("ef", 80, TextFieldKind.EPILOGUE, defaultFallback = "Fail"))
            )
        )

        val rt = EpisodeRunner.startEpisode(repo, cid, skel)
        val loc2Id = rt.locationBindings.getValue("l2")

        // First move to l2 -> returns true, increments entries to 1
        assertTrue(repo.movePlayerTo(cid, loc2Id))
        // Moving to same location -> returns false, emits 0
        assertFalse(repo.movePlayerTo(cid, loc2Id))
        val entries = WorldClockEngine.getWorldCounters(JSONObject(storyDao.getState(cid)!!.flags))
            .first { it.key == "entries" }.value
        assertEquals(1, entries)

        // Failed roll does NOT add passedRolls or fire rule
        val failRes = RollEngine.resolveAndReport(
            repo = repo, campaignId = cid, rollKey = "pick_lock",
            resolved = ResolvedRoll("Sleight of Hand", 0, RollSource.SHEET_SKILL),
            difficulty = Difficulty.MEDIUM, mode = RollMode.NORMAL,
            random = object : Random() { override fun nextBits(bitCount: Int): Int = 0; override fun nextInt(from: Int, until: Int): Int = 1 },
            dcOverride = 15
        )
        assertFalse(failRes.success)
        assertFalse("pick_lock" in WorldClockEngine.getPassedRolls(JSONObject(storyDao.getState(cid)!!.flags)))

        // Passed roll adds passedRolls once and fires matching rule
        val passRes = RollEngine.resolveAndReport(
            repo = repo, campaignId = cid, rollKey = "pick_lock",
            resolved = ResolvedRoll("Sleight of Hand", 5, RollSource.SHEET_SKILL),
            difficulty = Difficulty.MEDIUM, mode = RollMode.NORMAL,
            random = object : Random() { override fun nextBits(bitCount: Int): Int = 0; override fun nextInt(from: Int, until: Int): Int = 18 },
            dcOverride = 15
        )
        assertTrue(passRes.success)
        val fl = JSONObject(storyDao.getState(cid)!!.flags)
        assertTrue("pick_lock" in WorldClockEngine.getPassedRolls(fl))
        assertEquals("true", NestedFlagsCodec.getActiveEpisode(fl)!!.episodeFlags["lock_opened"])
    }

    // ------------------------------------------------------------------ 3. Deadline Once-Only, Early Completion, & Drain

    @Test
    fun earlyCompletionIsNotOverwrittenWhenAdvancingPastDeadline() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "b1_early_then_deadline"
        repo.saveCharacterSheet(cid, CharacterSheet(name = "Sleuth", gold = 10))
        EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON)

        repo.markClueFound(cid, "clue_victim_room")
        repo.markClueFound(cid, "clue_motive_record")
        repo.markClueFound(cid, "clue_broken_alibi")

        val win = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.PlayerAction("ACCUSE", targetSlot = "insider"))
        assertEquals(OutcomeTier.SUCCESS, win.resolvedOutcome)
        val drainedWin = EpisodeRunner.drainPendingMessages(repo, cid)
        assertEquals(1, drainedWin.size)

        val standingAfterWin = storyDao.getFactions(cid).first { it.rosterId == "local_authority" }.standing
        val guestStandingAfterWin = storyDao.getFactions(cid).first { it.rosterId == "guest_circle" }.standing
        val goldAfterWin = repo.getCharacterSheet(cid)!!.gold

        // Now advance 240 minutes (past the 180-min deadline)
        repo.advanceTime(cid, "wait", minutesOverride = 240, allowInterruptions = true)

        val rtFinal = NestedFlagsCodec.getActiveEpisode(JSONObject(storyDao.getState(cid)!!.flags))!!
        assertEquals("Outcome must stay SUCCESS", OutcomeTier.SUCCESS, rtFinal.resolvedOutcome)
        assertEquals("DETAINED", storyDao.getNpcs(cid).first { it.rosterId == "insider" }.status)
        assertEquals(standingAfterWin, storyDao.getFactions(cid).first { it.rosterId == "local_authority" }.standing)
        assertEquals(guestStandingAfterWin, storyDao.getFactions(cid).first { it.rosterId == "guest_circle" }.standing)
        assertEquals(goldAfterWin, repo.getCharacterSheet(cid)!!.gold)
        assertTrue("No second epilogue may be queued after completion", EpisodeRunner.drainPendingMessages(repo, cid).isEmpty())
    }

    @Test
    fun drainPendingMessagesPreservesQueueOnFailureAndDrainsCompletedEpilogueOnce() = runBlocking {
        val (repo, _, _) = newRepo()
        val cid = "b1_drain_semantics"
        EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON)
        EpisodeRunner.dispatch(repo, cid, EpisodeEvent.PlayerAction("ACCUSE", targetSlot = "sharp_guest"))

        // Failing callback must keep queue intact
        val failedDrain = EpisodeRunner.drainPendingMessages(repo, cid) { false }
        assertTrue(failedDrain.isEmpty())

        val throwingDrain = EpisodeRunner.drainPendingMessages(repo, cid) { throw IllegalStateException("db down") }
        assertTrue(throwingDrain.isEmpty())

        // Successful callback receives epilogue on completed episode and clears queue
        val captured = mutableListOf<String>()
        val okDrain = EpisodeRunner.drainPendingMessages(repo, cid) { msgs ->
            captured.addAll(msgs)
            true
        }
        assertEquals(1, okDrain.size)
        assertEquals(okDrain, captured)

        // Subsequent drain returns empty
        assertTrue(EpisodeRunner.drainPendingMessages(repo, cid).isEmpty())
    }

    // ------------------------------------------------------------------ 4. Isolation, Post-Completion Resume, & Integrated Lazy Path

    @Test
    fun closedCircleIsolationFreezesSlotNpcsTroopsRoadAndArcsUntilCompletion() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "b1_isolation"
        storyDao.saveState(StoryStateEntity(campaignId = cid, day = 1, minuteOfDay = 600))
        val rt = EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON)

        val initialNpcLocs = storyDao.getNpcs(cid).associate { it.id to it.lastSeenLocationId }

        // Seed a background arc quest with ArcMetaSpec to verify tickBackgroundArcClocks is skipped
        val arcQuestId = "${cid}_Q_ARC"
        storyDao.saveQuest(QuestEntity(arcQuestId, cid, rosterId = "Q_ARC", title = "Distant War", status = "ACTIVE"))
        repo.updateStateFlags(cid) { st, fl ->
            NestedFlagsCodec.putArcMeta(fl, ArcMetaSpec(questId = arcQuestId, discoveryState = ArcDiscoveryState.RUMORED, clockStage = 1, maxClockStage = 4, deadlineDay = 1))
            st
        }

        // Advance 170 minutes (before 180-min deadline)
        repo.advanceTime(cid, "wait", minutesOverride = 170, allowInterruptions = false)

        // Try routines, schedules, troops, and background arc tick during active CLOSED_CIRCLE
        NpcRoutineEngine.ensureAllOpenWorldNpcRoutines(repo, cid)
        val schedOut = TieredMapEngine.evaluateNpcSchedules(repo, cid, elapsedMinutesForNewTrips = 60)
        assertTrue(schedOut.isEmpty())

        val troopDao = InMemoryTroopDao()
        val repoWithTroops = StoryRepository(
            storyDao = storyDao,
            kbDao = InMemoryKbEntryDao(),
            troopDao = troopDao
        )
        val dummyTownMap = ActiveRoomMapState(
            mapId = "TOWN_TEST", campaignId = cid, locationId = rt.locationBindings.values.first(),
            locationName = "Test", grid = BattleGrid(width = 12, height = 12), playerX = 2, playerY = 2
        )
        val spawnedTroops = TroopEngine.spawnDefaultTownSkirmishTroops(cid, dummyTownMap, repoWithTroops)
        assertTrue("0 troops must spawn under CLOSED_CIRCLE", spawnedTroops.isEmpty())

        val arcNoticesDuring = NestedArcEngine.tickBackgroundArcClocks(repo, cid, newDay = 2)
        assertTrue("Background arc clocks must not tick during CLOSED_CIRCLE", arcNoticesDuring.isEmpty())
        val arcStageDuring = NestedFlagsCodec.getAllArcMeta(JSONObject(storyDao.getState(cid)!!.flags))[arcQuestId]!!.clockStage
        assertEquals(1, arcStageDuring)

        // Every slot-bound NPC remains at exact starting location
        for ((npcId, startLoc) in initialNpcLocs) {
            val nowLoc = storyDao.getNpcs(cid).first { it.id == npcId }.lastSeenLocationId
            assertEquals("Slot-bound NPC $npcId must not move during CLOSED_CIRCLE", startLoc, nowLoc)
        }

        // Complete episode -> routines & arc clocks resume!
        EpisodeRunner.dispatch(repo, cid, EpisodeEvent.PlayerAction("ACCUSE", targetSlot = "sharp_guest"))
        NpcRoutineEngine.ensureAllOpenWorldNpcRoutines(repo, cid)
        val flagsAfterComplete = JSONObject(storyDao.getState(cid)!!.flags)
        assertNotNull(
            "Routines must resume after episode completion",
            NpcRoutineEngine.getRoutineProfile(flagsAfterComplete, initialNpcLocs.keys.first())
        )
        NestedArcEngine.tickBackgroundArcClocks(repo, cid, newDay = 3)
        val arcAfter = NestedFlagsCodec.getAllArcMeta(JSONObject(storyDao.getState(cid)!!.flags))[arcQuestId]!!
        assertEquals(
            "Background arc clock must resume after episode completion",
            ArcDiscoveryState.RESOLVED,
            arcAfter.discoveryState
        )
    }

    @Test
    fun integratedLazyPathThroughAdvanceTimeHasNoDeadlockAndDeliversEpilogueOnce() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "b1_lazy_integrated"
        storyDao.saveState(StoryStateEntity(campaignId = cid, day = 1, minuteOfDay = 720))
        EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON)

        val adv = withTimeout(5_000L) {
            repo.advanceTime(cid, "wait", minutesOverride = 190, allowInterruptions = true)
        }
        assertTrue("Wait must be interrupted at 180-min deadline", adv.interrupted)
        assertEquals(180, adv.deltaMinutes)

        val rt = NestedFlagsCodec.getActiveEpisode(JSONObject(storyDao.getState(cid)!!.flags))!!
        assertTrue(rt.completed)
        assertEquals(OutcomeTier.UNCHECKED, rt.resolvedOutcome)
        assertEquals("MISSING", storyDao.getNpcs(cid).first { it.rosterId == "insider" }.status)
        assertEquals("guest_circle standing delta applied once (+1)", 1, storyDao.getFactions(cid).first { it.rosterId == "guest_circle" }.standing)

        val drained1 = EpisodeRunner.drainPendingMessages(repo, cid)
        assertEquals(1, drained1.size)
        assertTrue(drained1.first().contains("deadline", ignoreCase = true))
        assertTrue(EpisodeRunner.drainPendingMessages(repo, cid).isEmpty())
    }

    // ------------------------------------------------------------------ 5. Prompt Safety, Data Rules, & Scene Mood

    @Test
    fun promptSafetyStartMinuteCredibilityAndMoodLineInvariants() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "b1_safety_and_data"

        // 1. startMinuteOfDay == null preserves campaign's existing minuteOfDay
        val clockMod = BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON.modules
            .filterIsInstance<MechanicModuleSpec.ClockPhase>().first()
        assertNull("MURDER_MYSTERY_SKELETON ClockPhase.startMinuteOfDay must be null", clockMod.startMinuteOfDay)
        storyDao.saveState(StoryStateEntity(campaignId = cid, day = 1, minuteOfDay = 515))
        EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON)
        assertEquals("startEpisode must preserve existing minuteOfDay", 515, storyDao.getState(cid)!!.minuteOfDay)

        // 2. Built-in mystery has allowWrongAccusationRetry == false -> NO credibility counter seeded
        val initCounters = WorldClockEngine.getWorldCounters(JSONObject(storyDao.getState(cid)!!.flags))
        assertTrue(initCounters.none { it.key == "credibility" })

        // 3. Prompt safety: for every cast NPC at attitude 0, no gated fact text, no "culprit", no epilogue, no counters/episodeFlags
        val forbiddenSnippets = listOf(
            "culprit",
            "back hall right before the alarm",
            "shoved papers into the hearth",
            "going to ruin me",
            "taken into custody",
            "slip away in the chaos",
            "clues_found",
            "room_tense"
        )
        val stateNow = storyDao.getState(cid)!!
        for (npc in storyDao.getNpcs(cid)) {
            val zeroNpc = npc.copy(attitude = 0)
            storyDao.saveNpc(zeroNpc)
            val card = NpcConversationEngine.buildNpcCard(repo, cid, zeroNpc, stateNow.currentLocationId, emptyList())
            val sysPrompt = NpcConversationEngine.buildConversationSystemPrompt(card)
            val combined = (sysPrompt + "\n" + card.knows.joinToString("\n") { it.text }).lowercase()
            for (bad in forbiddenSnippets) {
                assertFalse("NPC '${npc.rosterId}' prompt/card leaked '$bad'", combined.contains(bad))
            }
        }

        // 4. sceneMoodLine returns "" for null and for completed runtime
        assertEquals("", EpisodeRunner.sceneMoodLine(null))
        EpisodeRunner.dispatch(repo, cid, EpisodeEvent.PlayerAction("ACCUSE", targetSlot = "sharp_guest"))
        val completedRt = NestedFlagsCodec.getActiveEpisode(JSONObject(storyDao.getState(cid)!!.flags))!!
        assertEquals("", EpisodeRunner.sceneMoodLine(completedRt.copy(episodeFlags = mapOf("room_tense" to "true"))))
    }

    // ------------------------------------------------------------------ 6. Architecture Source-Scan Invariants

    @Test
    fun architectureChokePointInvariantsHoldAcrossMainSources() {
        val mainJava = resolveMainJavaRoot()
        val ktFiles = mainJava.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue("Expected main Kotlin sources under $mainJava", ktFiles.size > 20)

        val badFoundWrites = mutableListOf<String>()
        val badLocWrites = mutableListOf<String>()
        val badRollCalls = mutableListOf<String>()

        val foundWriteRegex = Regex("""status\s*=\s*"FOUND"""")
        val locCopyWriteRegex = Regex("""\.copy\([^)]*currentLocationId\s*=""")
        val rollCallRegex = Regex("""\bRollEngine\.roll\(""")

        for (file in ktFiles) {
            val name = file.name
            val lines = file.readLines()
            lines.forEachIndexed { idx, line ->
                val trimmed = line.trim()
                if (trimmed.startsWith("//") || trimmed.startsWith("*")) return@forEachIndexed

                if (name != "StoryRepository.kt" && foundWriteRegex.containsMatchIn(line)) {
                    badFoundWrites.add("$name:${idx + 1}: $trimmed")
                }
                if (name != "StoryRepository.kt" && locCopyWriteRegex.containsMatchIn(line)) {
                    badLocWrites.add("$name:${idx + 1}: $trimmed")
                }
                if (name != "RollEngine.kt" && rollCallRegex.containsMatchIn(line)) {
                    badRollCalls.add("$name:${idx + 1}: $trimmed")
                }
            }
        }

        assertTrue("Direct status = \"FOUND\" writes outside StoryRepository.kt: $badFoundWrites", badFoundWrites.isEmpty())
        assertTrue("Direct StoryStateEntity.copy(currentLocationId = ...) outside StoryRepository.kt: $badLocWrites", badLocWrites.isEmpty())
        assertTrue("Direct RollEngine.roll( calls outside RollEngine.kt: $badRollCalls", badRollCalls.isEmpty())
    }
}
