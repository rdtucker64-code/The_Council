package com.dmgallery.campfire

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeSkeletonStage3aTest {

    private fun newRepo(): Triple<StoryRepository, InMemoryStoryDao, InMemoryCharacterDao> {
        val storyDao = InMemoryStoryDao()
        val charDao = InMemoryCharacterDao()
        val repo = StoryRepository(
            storyDao = storyDao,
            kbDao = InMemoryKbEntryDao(),
            campaignDao = InMemoryCampaignDao(),
            characterDao = charDao,
            relationDao = InMemoryRelationDao()
        )
        return Triple(repo, storyDao, charDao)
    }

    private suspend fun markClueFoundDirectly(storyDao: InMemoryStoryDao, campaignId: String, clueSlotId: String) {
        val clue = storyDao.getClues(campaignId).first { it.rosterId == clueSlotId }
        storyDao.saveClue(clue.copy(status = "FOUND"))
    }

    // ------------------------------------------------------------------ 1. Murder Mystery: Ideal, Partial, Wrong, Lazy, Rest Policy

    @Test
    fun murderMysteryIdealPathSucceedsWithExactStandingAndZeroHiddenLeakage() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "mm_ideal"
        val sheet = CharacterSheet(name = "Detective", gold = 10)
        repo.saveCharacterSheet(cid, sheet)

        val rt = EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON, seed = 42L)
        assertEquals(EpisodeIsolationMode.CLOSED_CIRCLE, rt.isolationMode)

        // Verify unique generated NPC names & ZERO hiddenAttributes in any NpcEntity field
        val npcs = storyDao.getNpcs(cid)
        assertEquals(4, npcs.size)
        assertEquals(4, npcs.map { it.name }.toSet().size)
        for (npc in npcs) {
            assertFalse("hiddenAttribute 'culprit' must never appear in NpcEntity.role", npc.role.contains("culprit", ignoreCase = true))
            assertFalse("hiddenAttribute 'culprit' must never appear in NpcEntity.personality", npc.personality.contains("culprit", ignoreCase = true))
            assertFalse("hiddenAttribute 'culprit' must never appear in NpcEntity.motivation", npc.motivation.contains("culprit", ignoreCase = true))
            assertFalse("hiddenAttribute 'culprit' must never appear in NpcEntity.name", npc.name.contains("culprit", ignoreCase = true))
        }

        // Long rest must be blocked with exact RestPolicy.DISALLOWED reason
        val stStart = storyDao.getState(cid)!!
        val flStart = JSONObject(stStart.flags)
        val elig = WorldClockEngine.checkRestEligibility(flStart, stStart.day, stStart.minuteOfDay, isLongRest = true)
        assertFalse(elig.allowed)
        assertEquals("The killer will escape before dawn if you stop for an 8-hour rest.", elig.blockReason)

        // Request office access -> gives office_key & unlocks locked_office
        val unlockRes = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.PlayerAction("REQUEST_ACCESS"), sheet)
        assertTrue("unlock_office_via_official" in unlockRes.firedRuleIds)
        val officeEdges = storyDao.getEdges(cid).filter { it.toId == rt.locationBindings["locked_office"] }
        assertTrue("locked_office edges must now be unlocked", officeEdges.all { !it.locked })
        assertTrue(unlockRes.updatedSheet!!.inventory.any { it.name.equals("Office Key", ignoreCase = true) })

        // Find 3 clues + verify idempotency (calling ClueFound twice for same clue does NOT double count!)
        markClueFoundDirectly(storyDao, cid, "clue_victim_room")
        EpisodeRunner.dispatch(repo, cid, EpisodeEvent.ClueFound("clue_victim_room"))
        EpisodeRunner.dispatch(repo, cid, EpisodeEvent.ClueFound("clue_victim_room"))
        val afterDup = WorldClockEngine.getWorldCounters(JSONObject(storyDao.getState(cid)!!.flags))
            .first { it.key == "clues_found" }.value
        assertEquals("clues_found must be idempotent (1, not 2)", 1, afterDup)

        markClueFoundDirectly(storyDao, cid, "clue_motive_record")
        EpisodeRunner.dispatch(repo, cid, EpisodeEvent.ClueFound("clue_motive_record"))
        markClueFoundDirectly(storyDao, cid, "clue_broken_alibi")
        EpisodeRunner.dispatch(repo, cid, EpisodeEvent.ClueFound("clue_broken_alibi"))

        // Formal accusation of insider -> SUCCESS
        val verdict = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.PlayerAction("ACCUSE", targetSlot = "insider"))
        assertTrue(verdict.episodeEnded)
        assertEquals(OutcomeTier.SUCCESS, verdict.resolvedOutcome)

        // Check NPC state mapping: ARRESTED in runtime.npcStates, DETAINED in NpcEntity.status, excluded from ALIVE filter
        val finalRt = NestedFlagsCodec.getActiveEpisode(JSONObject(storyDao.getState(cid)!!.flags))!!
        assertEquals("ARRESTED", finalRt.npcStates["insider"])
        val insiderNpc = storyDao.getNpcs(cid).first { it.rosterId == "insider" }
        assertEquals("ARRESTED must map to NpcEntity.status == DETAINED", "DETAINED", insiderNpc.status)
        assertTrue(
            "ALIVE-only NPC filter must exclude DETAINED insider",
            storyDao.getNpcs(cid).filter { it.status == "ALIVE" }.none { it.rosterId == "insider" }
        )

        // Outcome delta gives EXACT +2 standing (gainingFactionSlots is narration metadata only, NOT +3/+4)
        val authorityFaction = storyDao.getFactions(cid).first { it.rosterId == "local_authority" }
        assertEquals("Standing must be exact +2", 2, authorityFaction.standing)

        // +75 gold applied on top of 10 -> 85
        assertEquals(85, repo.getCharacterSheet(cid)!!.gold)
        // Epilogue queued in pendingMessages & quest marked DONE
        assertTrue(finalRt.pendingMessages.any { it.contains("custody", ignoreCase = true) })
        assertEquals("DONE", storyDao.getQuests(cid).first { it.id == rt.questId }.status)
    }

    @Test
    fun murderMysteryPartialWrongAndLazyPathsResolveCorrectly() = runBlocking {
        // 1. PARTIAL (2 clues, accuse insider -> FLED -> NpcEntity.status == MISSING)
        run {
            val (repo, storyDao, _) = newRepo()
            val cid = "mm_partial"
            EpisodeRunner.startEpisode(
            repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON,
            filledTexts = mapOf(
                "npc_name_host_official" to "Tomas Reed",
                "npc_name_insider" to "Maren Vance",
                "npc_name_sharp_guest" to "Clara Pike",
                "npc_name_staff_member" to "Bram Cole"
            )
        )
            markClueFoundDirectly(storyDao, cid, "clue_victim_room")
            markClueFoundDirectly(storyDao, cid, "clue_broken_alibi")
            EpisodeRunner.dispatch(repo, cid, EpisodeEvent.ClueFound("clue_broken_alibi"))

            val res = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.PlayerAction("ACCUSE", targetSlot = "insider"))
            assertTrue(res.episodeEnded)
            assertEquals(OutcomeTier.PARTIAL, res.resolvedOutcome)
            val rt = NestedFlagsCodec.getActiveEpisode(JSONObject(storyDao.getState(cid)!!.flags))!!
            assertEquals("FLED", rt.npcStates["insider"])
            assertEquals("FLED must map to NpcEntity.status == MISSING", "MISSING",
                storyDao.getNpcs(cid).first { it.rosterId == "insider" }.status)
            assertEquals(1, storyDao.getFactions(cid).first { it.rosterId == "local_authority" }.standing)
        }

        // 2. WRONG ACCUSATION (accuse sharp_guest -> FAIL, standing -2)
        run {
            val (repo, storyDao, _) = newRepo()
            val cid = "mm_wrong"
            EpisodeRunner.startEpisode(
            repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON,
            filledTexts = mapOf(
                "npc_name_host_official" to "Tomas Reed",
                "npc_name_insider" to "Maren Vance",
                "npc_name_sharp_guest" to "Clara Pike",
                "npc_name_staff_member" to "Bram Cole"
            )
        )
            markClueFoundDirectly(storyDao, cid, "clue_victim_room")
            markClueFoundDirectly(storyDao, cid, "clue_broken_alibi")
            markClueFoundDirectly(storyDao, cid, "clue_motive_record")
            EpisodeRunner.dispatch(repo, cid, EpisodeEvent.ClueFound("clue_motive_record"))

            val res = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.PlayerAction("ACCUSE", targetSlot = "sharp_guest"))
            assertTrue(res.episodeEnded)
            assertEquals(OutcomeTier.FAIL, res.resolvedOutcome)
            assertEquals(-2, storyDao.getFactions(cid).first { it.rosterId == "local_authority" }.standing)
        }

        // 3. LAZY PATH (deadline flag set + TimeAdvanced dispatched -> UNCHECKED)
        run {
            val (repo, storyDao, _) = newRepo()
            val cid = "mm_lazy"
            EpisodeRunner.startEpisode(
            repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON,
            filledTexts = mapOf(
                "npc_name_host_official" to "Tomas Reed",
                "npc_name_insider" to "Maren Vance",
                "npc_name_sharp_guest" to "Clara Pike",
                "npc_name_staff_member" to "Bram Cole"
            )
        )
            repo.updateStateFlags(cid) { st, fl ->
                val rt = NestedFlagsCodec.getActiveEpisode(fl)!!
                NestedFlagsCodec.setActiveEpisode(fl, rt.copy(episodeFlags = rt.episodeFlags + ("episode_deadline_reached" to "true")))
                st
            }
            val dummyAdv = TimeAdvanceResult(1, 1200, 1, 1380, 180, "wait", "Day 1, 11:00 PM")
            val res = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.TimeAdvanced(dummyAdv))
            assertTrue(res.episodeEnded)
            assertEquals(OutcomeTier.UNCHECKED, res.resolvedOutcome)
            assertEquals("MISSING", storyDao.getNpcs(cid).first { it.rosterId == "insider" }.status)
            assertEquals(1, storyDao.getFactions(cid).first { it.rosterId == "guest_circle" }.standing)
            assertEquals("FAILED", storyDao.getQuests(cid).single().status)
        }
    }

    // ------------------------------------------------------------------ 2. Once-Rules, Cascade Cap, Unknown Resilience, Optional Start Time, ITEM Rejection

    @Test
    fun onceRulesCascadeCapUnknownTypesOptionalStartTimeAndItemGateRejection() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "ep_mechanics"
        // Pre-seed minuteOfDay = 555 and use ClockPhase(startMinuteOfDay = null) -> must preserve 555!
        storyDao.saveState(StoryStateEntity(campaignId = cid, day = 1, minuteOfDay = 555))

        val loopSkeleton = EpisodeSkeleton(
            skeletonId = "loop_and_once",
            titleField = TextField("t", 40, TextFieldKind.DESCRIPTIVE, defaultFallback = "Test"),
            hookField = TextField("h", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Hook"),
            locationSlots = listOf(LocationSlot("l1", "room", descriptionField = TextField("d1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Room"))),
            castSlots = listOf(CastSlot("c1", "guard", startLocationSlot = "l1", publicBioField = TextField("b1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Guard"))),
            modules = listOf(
                MechanicModuleSpec.ClockPhase(startMinuteOfDay = null, deadlineOffsetMinutes = 60, phaseCount = 2, deadlineOutcome = OutcomeTier.FAIL),
                MechanicModuleSpec.Counter(counters = listOf(WorldCounterState("ticks", value = 0, min = 0, max = 50)))
            ),
            rules = listOf(
                Rule("once_rule", EpisodeTriggerKind.ON_PLAYER_ACTION, triggerFilter = "PING", once = true,
                    effects = listOf(WorldEffectSpec(WorldEffectKind.DELTA_COUNTER, target = "ticks", amount = 1))),
                // Self-triggering cascade rule (once = false, wildcard) -> MUST stop at MAX_CASCADE_DEPTH = 4!
                Rule("cascade_loop", EpisodeTriggerKind.ON_TIME_ADVANCE, triggerFilter = EpisodeModuleCompiler.ANY_TRIGGER_FILTER, once = false,
                    conditions = ConditionExpr.Leaf(WorldConditionSpec(WorldConditionKind.COUNTER_AT_LEAST, target = "ticks", threshold = 1)),
                    effects = listOf(WorldEffectSpec(WorldEffectKind.DELTA_COUNTER, target = "ticks", amount = 1))),
                // Unknown effect & condition never crash
                Rule("unknown_safe", EpisodeTriggerKind.ON_PLAYER_ACTION, triggerFilter = "PING", once = false,
                    conditions = ConditionExpr.Leaf(WorldConditionSpec(WorldConditionKind.UNKNOWN, negate = true)),
                    effects = listOf(WorldEffectSpec(WorldEffectKind.UNKNOWN)))
            ),
            outcomes = mapOf(
                OutcomeTier.SUCCESS to OutcomeBlock(OutcomeTier.SUCCESS, epilogueField = TextField("ew", 80, TextFieldKind.EPILOGUE, defaultFallback = "Win")),
                OutcomeTier.FAIL to OutcomeBlock(OutcomeTier.FAIL, epilogueField = TextField("ef", 80, TextFieldKind.EPILOGUE, defaultFallback = "Fail"))
            )
        )

        EpisodeRunner.startEpisode(repo, cid, loopSkeleton)
        assertEquals("Null ClockPhase.startMinuteOfDay must preserve existing minuteOfDay", 555, storyDao.getState(cid)!!.minuteOfDay)

        val d1 = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.PlayerAction("PING"))
        assertEquals("Cascade loop must terminate cleanly at MAX_CASCADE_DEPTH", EpisodeRunner.MAX_CASCADE_DEPTH, d1.cascadePasses)
        assertTrue("once_rule" in d1.firedRuleIds)

        // Dispatch PING again -> once_rule must NOT fire a second time
        val d2 = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.PlayerAction("PING"))
        assertFalse("once_rule must fire strictly once", "once_rule" in d2.firedRuleIds)

        // ITEM-gated KnowledgeFact must be rejected cleanly
        val itemGatedSkeleton = loopSkeleton.copy(
            itemSlots = listOf(ItemSlot("badge", descriptionField = TextField("ib", 40, TextFieldKind.DESCRIPTIVE, defaultFallback = "Badge"))),
            knowledgeFacts = listOf(
                KnowledgeFact("f_item", "c1", GateTemplate(GateKind.ITEM, requiredItemSlot = "badge"),
                    textField = TextField("tf", 80, TextFieldKind.SPOKEN, defaultFallback = "Secret"))
            )
        )
        var rejectedMsg = ""
        try {
            EpisodeRunner.startEpisode(repo, "ep_item_reject", itemGatedSkeleton)
        } catch (e: IllegalArgumentException) {
            rejectedMsg = e.message.orEmpty()
        }
        assertTrue("Expected clear ITEM gate rejection message, got: '$rejectedMsg'", rejectedMsg.contains("ITEM gate"))
    }

    // ------------------------------------------------------------------ 3. Every Condition Kind + Every Effect Kind (Zero No-Ops)

    @Test
    fun everyConditionKindAndEveryEffectKindWorksThroughProductionContext() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "ep_all_kinds"
        repo.saveCharacterSheet(cid, CharacterSheet(name = "Hero", gold = 20))

        val skel = EpisodeSkeleton(
            skeletonId = "all_kinds",
            titleField = TextField("t", 40, TextFieldKind.DESCRIPTIVE, defaultFallback = "All Kinds"),
            hookField = TextField("h", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Hook"),
            initialStage = "STAGE_A",
            stageObjectives = listOf(
                StageObjectiveSpec("STAGE_A", TextField("oa", 80, TextFieldKind.OBJECTIVE, defaultFallback = "Obj A")),
                StageObjectiveSpec("STAGE_B", TextField("ob", 80, TextFieldKind.OBJECTIVE, defaultFallback = "Obj B"))
            ),
            factionSlots = listOf(FactionSlot("fac1")),
            locationSlots = listOf(
                LocationSlot("loc1", "room", connectedTo = listOf("loc2"), descriptionField = TextField("dl1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "L1")),
                LocationSlot("loc2", "room", connectedTo = listOf("loc1"), initiallyLocked = true, descriptionField = TextField("dl2", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "L2"))
            ),
            castSlots = listOf(
                CastSlot("npc1", "guard", startLocationSlot = "loc1", factionSlot = "fac1", initialAttitude = 1,
                    publicBioField = TextField("bn1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Guard"))
            ),
            itemSlots = listOf(ItemSlot("key1", descriptionField = TextField("ik1", 40, TextFieldKind.DESCRIPTIVE, defaultFallback = "Key"))),
            modules = listOf(
                MechanicModuleSpec.ClueVerdict(
                    clues = listOf(ClueSlotSpec("clue1", locationSlot = "loc1", textField = TextField("tc1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Clue"))),
                    minCluesForSuccess = 1,
                    minCluesForPartial = 1,
                    targetSlotId = "npc1"
                ),
                MechanicModuleSpec.Counter(counters = listOf(WorldCounterState("score", value = 1, min = 0, max = 10)))
            ),
            rules = listOf(
                Rule("apply_all", EpisodeTriggerKind.ON_PLAYER_ACTION, triggerFilter = "RUN_ALL", effects = listOf(
                    WorldEffectSpec(WorldEffectKind.SPAWN_ENCOUNTER, target = "Bandit", amount = 2),
                    WorldEffectSpec(WorldEffectKind.SET_COUNTER, target = "score", amount = 5),
                    WorldEffectSpec(WorldEffectKind.DELTA_COUNTER, target = "score", amount = 2), // -> 7
                    WorldEffectSpec(WorldEffectKind.UNLOCK_LOCATION, target = "loc2"),
                    WorldEffectSpec(WorldEffectKind.REVEAL_FACT, value = "The secret door opened."),
                    WorldEffectSpec(WorldEffectKind.SET_NPC_STATE, target = "npc1", value = "DEAD"),
                    WorldEffectSpec(WorldEffectKind.DELTA_NPC_ATTITUDE, target = "npc1", amount = 2), // 1 -> 3
                    WorldEffectSpec(WorldEffectKind.GIVE_ITEM, target = "key1", amount = 2),
                    WorldEffectSpec(WorldEffectKind.SPEND_ITEM, target = "key1", amount = 1), // -> 1 left
                    WorldEffectSpec(WorldEffectKind.DELTA_GOLD, amount = 30), // 20 -> 50
                    WorldEffectSpec(WorldEffectKind.SET_FLAG, target = "door_open", value = "true"),
                    WorldEffectSpec(WorldEffectKind.SET_STAGE, value = "STAGE_B"),
                    WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "fac1", value = "standing", amount = 3)
                )),
                Rule("relock", EpisodeTriggerKind.ON_PLAYER_ACTION, triggerFilter = "RELOCK", effects = listOf(
                    WorldEffectSpec(WorldEffectKind.LOCK_LOCATION, target = "loc2")
                ))
            ),
            outcomes = mapOf(
                OutcomeTier.SUCCESS to OutcomeBlock(OutcomeTier.SUCCESS, epilogueField = TextField("ew", 80, TextFieldKind.EPILOGUE, defaultFallback = "Win")),
                OutcomeTier.FAIL to OutcomeBlock(OutcomeTier.FAIL, epilogueField = TextField("ef", 80, TextFieldKind.EPILOGUE, defaultFallback = "Fail"))
            )
        )

        val rt = EpisodeRunner.startEpisode(repo, cid, skel)
        val res = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.PlayerAction("RUN_ALL"))
        assertEquals("Bandit", res.spawnedEnemyRole)
        assertEquals(2, res.spawnedEnemyCount)

        // Verify EVERY effect mutated real state!
        val stNow = storyDao.getState(cid)!!
        val flNow = JSONObject(stNow.flags)
        assertEquals(7, WorldClockEngine.getWorldCounters(flNow).first { it.key == "score" }.value)
        assertTrue(storyDao.getEdges(cid).filter { it.toId == rt.locationBindings["loc2"] }.all { !it.locked })
        assertTrue(NestedFlagsCodec.getWorldFacts(flNow).any { it.contains("secret door opened") })
        assertEquals("DEAD", storyDao.getNpcs(cid).first { it.rosterId == "npc1" }.status)
        assertEquals(3, storyDao.getNpcs(cid).first { it.rosterId == "npc1" }.attitude)
        assertEquals(1, repo.getCharacterSheet(cid)!!.inventory.first { it.name == "Key1" }.qty)
        assertEquals(50, repo.getCharacterSheet(cid)!!.gold)
        assertEquals("STAGE_B", NestedFlagsCodec.getActiveEpisode(flNow)!!.stage)
        assertEquals("Obj B", storyDao.getQuestSteps(cid).first { it.questId == rt.questId }.text)
        assertEquals(3, storyDao.getFactions(cid).first { it.rosterId == "fac1" }.standing)

        // Test LOCK_LOCATION too
        EpisodeRunner.dispatch(repo, cid, EpisodeEvent.PlayerAction("RELOCK"))
        assertTrue(storyDao.getEdges(cid).filter { it.toId == rt.locationBindings["loc2"] }.all { it.locked })

        // Test EVERY WorldConditionKind through production EpisodeRunner.buildConditionContext
        markClueFoundDirectly(storyDao, cid, "clue1")
        repo.recordRollPassed(cid, "lockpick_check")
        val stCtx = storyDao.getState(cid)!!
        val flCtx = JSONObject(stCtx.flags)
        val rtCtx = NestedFlagsCodec.getActiveEpisode(flCtx)!!
        val ctx = EpisodeRunner.buildConditionContext(repo, cid, stCtx, flCtx, rtCtx, repo.getCharacterSheet(cid))

        assertTrue(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.CLUE_FOUND, target = "clue1"), ctx))
        assertTrue(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.COUNTER_AT_LEAST, target = "score", threshold = 7), ctx))
        assertTrue(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.COUNTER_AT_MOST, target = "score", threshold = 7), ctx))
        assertTrue(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.TIME_PHASE, value = "morning"), ctx))
        assertTrue(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.NPC_ATTITUDE_AT_LEAST, target = "npc1", threshold = 3), ctx))
        assertTrue(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.NPC_ATTITUDE_AT_MOST, target = "npc1", threshold = 3), ctx))
        assertTrue(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.LOCATION_ENTERED, target = "loc1"), ctx))
        assertTrue(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.AT_LOCATION, target = "loc1"), ctx))
        assertFalse(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.AT_LOCATION, target = "loc2"), ctx))
        assertTrue(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.ITEM_HELD, target = "key1", threshold = 1), ctx))
        assertTrue(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.ROLL_PASSED, target = "lockpick_check"), ctx))
        assertTrue(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.STAGE_IS, value = "STAGE_B"), ctx))
        assertTrue(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.FLAG_SET, target = "door_open"), ctx))
        assertTrue(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.NPC_STATE_IS, target = "npc1", value = "DEAD"), ctx))
        assertTrue(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.NPC_AT_LOCATION, target = "npc1", value = "loc1"), ctx))
    }

    @Test
    fun wrongAccusationRetrySeedsAndConsumesCredibilityUntilZero() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "ep_retry_credibility"
        val retrySkel = BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON.copy(
            modules = BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON.modules.map { mod ->
                if (mod is MechanicModuleSpec.ClueVerdict) mod.copy(allowWrongAccusationRetry = true) else mod
            }
        )
        EpisodeRunner.startEpisode(repo, cid, retrySkel)

        // Credibility must be seeded to 2
        val initCounters = WorldClockEngine.getWorldCounters(JSONObject(storyDao.getState(cid)!!.flags))
        assertEquals(2, initCounters.first { it.key == "credibility" }.value)

        // First wrong accusation: decrements credibility by EXACTLY 1 (2 -> 1), episode stays active
        val r1 = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.PlayerAction("ACCUSE", targetSlot = "sharp_guest"))
        assertNull(r1.resolvedOutcome)
        assertEquals(1, r1.firedRuleIds.count { it == "mod_verdict_wrong_retry" })
        val c1 = WorldClockEngine.getWorldCounters(JSONObject(storyDao.getState(cid)!!.flags))
        assertEquals(1, c1.first { it.key == "credibility" }.value)

        // Second wrong accusation: credibility hits 0 -> cascade triggers FAIL
        val r2 = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.PlayerAction("ACCUSE", targetSlot = "staff_member"))
        assertEquals(OutcomeTier.FAIL, r2.resolvedOutcome)
    }

    // ------------------------------------------------------------------ 4. Phase 3a Fixes: Read-Set Cascade, Tension Mood, Matching & DETAINED

    @Test
    fun readSetCascadeWildcardFiresOnceAndSameDispatchSeesEarlierFlag() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "ep_readset_cascade"

        val skel = EpisodeSkeleton(
            skeletonId = "readset_test",
            titleField = TextField("t", 40, TextFieldKind.DESCRIPTIVE, defaultFallback = "ReadSet"),
            hookField = TextField("h", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Hook"),
            locationSlots = listOf(LocationSlot("l1", "room", descriptionField = TextField("d1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Room"))),
            castSlots = listOf(CastSlot("c1", "guard", startLocationSlot = "l1", publicBioField = TextField("b1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Guard"))),
            modules = listOf(
                MechanicModuleSpec.Counter(counters = listOf(WorldCounterState("ticks", value = 1, min = 0, max = 50)))
            ),
            rules = listOf(
                // Wildcard rule (once = false) whose effect sets a flag NOT in its condition read-set -> must fire ONLY once!
                Rule(
                    ruleId = "wildcard_non_overlapping",
                    trigger = EpisodeTriggerKind.ON_TIME_ADVANCE,
                    triggerFilter = EpisodeModuleCompiler.ANY_TRIGGER_FILTER,
                    once = false,
                    priority = 10,
                    conditions = ConditionExpr.Leaf(WorldConditionSpec(WorldConditionKind.COUNTER_AT_LEAST, target = "ticks", threshold = 1)),
                    effects = listOf(WorldEffectSpec(WorldEffectKind.SET_FLAG, target = "noted", value = "true"))
                ),
                // Later rule in same dispatch that reads the flag set by wildcard_non_overlapping
                Rule(
                    ruleId = "sees_earlier_flag",
                    trigger = EpisodeTriggerKind.ON_PLAYER_ACTION,
                    triggerFilter = "PING",
                    once = true,
                    priority = 20,
                    conditions = ConditionExpr.Leaf(WorldConditionSpec(WorldConditionKind.FLAG_SET, target = "noted")),
                    effects = listOf(WorldEffectSpec(WorldEffectKind.SET_FLAG, target = "chained_ok", value = "true"))
                )
            ),
            outcomes = mapOf(
                OutcomeTier.SUCCESS to OutcomeBlock(OutcomeTier.SUCCESS, epilogueField = TextField("ew", 80, TextFieldKind.EPILOGUE, defaultFallback = "Win")),
                OutcomeTier.FAIL to OutcomeBlock(OutcomeTier.FAIL, epilogueField = TextField("ef", 80, TextFieldKind.EPILOGUE, defaultFallback = "Fail"))
            )
        )

        EpisodeRunner.startEpisode(repo, cid, skel)
        val res = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.PlayerAction("PING"))
        assertEquals(
            "Wildcard rule whose effects do not touch its condition read-set must fire once",
            1,
            res.firedRuleIds.count { it == "wildcard_non_overlapping" }
        )
        assertTrue("Later rule must see earlier rule's SET_FLAG in same dispatch", "sees_earlier_flag" in res.firedRuleIds)
        val rt = NestedFlagsCodec.getActiveEpisode(JSONObject(storyDao.getState(cid)!!.flags))!!
        assertEquals("true", rt.episodeFlags["chained_ok"])
    }

    @Test
    fun murderMysteryTensionThresholdAt130MinutesSetsRoomTenseAndMoodLineOnce() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "mm_tension_130"
        EpisodeRunner.startEpisode(
            repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON,
            filledTexts = mapOf(
                "npc_name_host_official" to "Tomas Reed",
                "npc_name_insider" to "Maren Vance",
                "npc_name_sharp_guest" to "Clara Pike",
                "npc_name_staff_member" to "Bram Cole"
            )
        )

        val initialAttitude = storyDao.getNpcs(cid).first { it.rosterId == "sharp_guest" }.attitude
        val st0 = storyDao.getState(cid)!!
        val startAbs = WorldClockEngine.absoluteMinute(st0.day, st0.minuteOfDay)

        // Advance 130 minutes: tension ticks +1 per 60 min -> value 2 -> threshold fires!
        val t1Abs = startAbs + 130
        val fl1 = JSONObject(st0.flags)
        val (ticked1, _) = WorldClockEngine.advanceTimedCounters(WorldClockEngine.getWorldCounters(fl1), t1Abs)
        WorldClockEngine.setWorldCounters(fl1, ticked1)
        val st1Saved = st0.copy(day = t1Abs / 1440 + 1, minuteOfDay = t1Abs % 1440, flags = fl1.toString())
        storyDao.saveState(st1Saved)

        val d1 = EpisodeRunner.dispatch(
            repo, cid,
            EpisodeEvent.TimeAdvanced(
                TimeAdvanceResult(
                    previousDay = st0.day, previousMinute = st0.minuteOfDay,
                    newDay = st1Saved.day, newMinute = st1Saved.minuteOfDay,
                    deltaMinutes = 130,
                    reason = "wait",
                    formattedTime = "Day ${st1Saved.day}"
                )
            )
        )
        assertTrue("tension_boiling_over must fire at tension == 2", "mod_counter_tension_boiling_over" in d1.firedRuleIds)

        val rt1 = NestedFlagsCodec.getActiveEpisode(JSONObject(storyDao.getState(cid)!!.flags))!!
        assertEquals("true", rt1.episodeFlags["room_tense"])
        assertEquals(initialAttitude - 1, storyDao.getNpcs(cid).first { it.rosterId == "sharp_guest" }.attitude)

        // Scene card mood line reads room_tense and renders in PromptAssembler
        val mood = EpisodeRunner.sceneMoodLine(rt1)
        assertTrue("Scene mood line must reflect room_tense", mood.contains("tense", ignoreCase = true))
        val beat = BeatDirector.assembleBeat(
            playerAction = "look around",
            outcome = "",
            locationName = "Hub Lounge",
            locationDescription = "Main hall",
            presentNpcs = emptyList(),
            revealText = null,
            worldClockEvent = null,
            exits = emptyList(),
            pois = emptyList(),
            sceneGoal = "Investigate",
            sceneMoodLine = mood
        )
        val prompt = PromptAssembler.buildNarratorTurnPrompt(beat)
        assertTrue("Scene card prompt must include Mood line", prompt.contains("Mood: $mood"))

        // Second advance (+70 min -> tension == 3): must NOT drop sharp_guest attitude again (once = true)
        val t2Abs = t1Abs + 70
        val st1 = storyDao.getState(cid)!!
        val fl2 = JSONObject(st1.flags)
        val (ticked2, _) = WorldClockEngine.advanceTimedCounters(WorldClockEngine.getWorldCounters(fl2), t2Abs)
        WorldClockEngine.setWorldCounters(fl2, ticked2)
        val st2Saved = st1.copy(day = t2Abs / 1440 + 1, minuteOfDay = t2Abs % 1440, flags = fl2.toString())
        storyDao.saveState(st2Saved)

        val d2 = EpisodeRunner.dispatch(
            repo, cid,
            EpisodeEvent.TimeAdvanced(
                TimeAdvanceResult(
                    previousDay = st1.day, previousMinute = st1.minuteOfDay,
                    newDay = st2Saved.day, newMinute = st2Saved.minuteOfDay,
                    deltaMinutes = 70,
                    reason = "wait",
                    formattedTime = "Day ${st2Saved.day}"
                )
            )
        )
        assertFalse("once = true tension rule must not fire twice", "mod_counter_tension_boiling_over" in d2.firedRuleIds)
        assertEquals(initialAttitude - 1, storyDao.getNpcs(cid).first { it.rosterId == "sharp_guest" }.attitude)
    }

    @Test
    fun ruleMatchingSupportsActionTagKeywordsNegationGuardAndCanonicalTargetResolution() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "ep_match_rules"

        val skel = EpisodeSkeleton(
            skeletonId = "match_test",
            titleField = TextField("t", 40, TextFieldKind.DESCRIPTIVE, defaultFallback = "Match"),
            hookField = TextField("h", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Hook"),
            locationSlots = listOf(LocationSlot("l1", "room", descriptionField = TextField("d1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Room"))),
            castSlots = listOf(
                CastSlot("captive", "hostage", startLocationSlot = "l1", publicBioField = TextField("b1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Captive"))
            ),
            rules = listOf(
                Rule(
                    ruleId = "release_rule",
                    trigger = EpisodeTriggerKind.ON_PLAYER_ACTION,
                    triggerFilter = "RELEASE_CAPTIVE",
                    actionKeywords = listOf("release", "untie her"),
                    targetSlot = "captive",
                    once = false,
                    effects = listOf(WorldEffectSpec(WorldEffectKind.SET_FLAG, target = "released", value = "true"))
                )
            ),
            outcomes = mapOf(
                OutcomeTier.SUCCESS to OutcomeBlock(OutcomeTier.SUCCESS, epilogueField = TextField("ew", 80, TextFieldKind.EPILOGUE, defaultFallback = "Win")),
                OutcomeTier.FAIL to OutcomeBlock(OutcomeTier.FAIL, epilogueField = TextField("ef", 80, TextFieldKind.EPILOGUE, defaultFallback = "Fail"))
            )
        )

        val rt = EpisodeRunner.startEpisode(repo, cid, skel)
        val captiveName = storyDao.getNpcs(cid).first { it.rosterId == "captive" }.name

        // 1. Negated typed phrase ("I won't release her") MUST NOT fire
        val negRes = EpisodeRunner.dispatch(
            repo, cid,
            EpisodeEvent.PlayerAction(actionTag = "FREE_CHAT", targetSlot = "captive", rawText = "I won't release her")
        )
        assertFalse("Negated phrase must not fire keyword rule", "release_rule" in negRes.firedRuleIds)

        // 2. Unresolved target name MUST NEVER match targeted rule
        val unresRes = EpisodeRunner.dispatch(
            repo, cid,
            EpisodeEvent.PlayerAction(actionTag = "RELEASE_CAPTIVE", targetSlot = "Nonexistent Stranger")
        )
        assertFalse("Unresolved target name must never match targeted rule", "release_rule" in unresRes.firedRuleIds)

        // 3. Generated NPC display name resolves to canonical slot ID via slotBindings + actionTag match
        val nameRes = EpisodeRunner.dispatch(
            repo, cid,
            EpisodeEvent.PlayerAction(actionTag = "RELEASE_CAPTIVE", targetSlot = captiveName)
        )
        assertTrue("Display name must resolve to canonical slot ID", "release_rule" in nameRes.firedRuleIds)

        // 4. Whole-word / phrase keyword match on typed rawText
        val kwRes = EpisodeRunner.dispatch(
            repo, cid,
            EpisodeEvent.PlayerAction(actionTag = "FREE_CHAT", targetSlot = rt.castBindings["captive"].orEmpty(), rawText = "I rush forward to untie her right now")
        )
        assertTrue("Keyword match on typed text must fire", "release_rule" in kwRes.firedRuleIds)

        // 5. ACCUSE compiled rules carry NO actionKeywords
        val mmCompiled = EpisodeModuleCompiler.compile(BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON, 1200)
        assertTrue(
            "ACCUSE rules must carry no actionKeywords",
            mmCompiled.compiledRules.filter { it.triggerFilter == "ACCUSE" }.all { it.actionKeywords.isEmpty() }
        )

        // 6. Verify mapNpcStateToEntityStatus covers all 4 canonical statuses
        assertEquals("DEAD", EpisodeRunner.mapNpcStateToEntityStatus("DEAD"))
        assertEquals("MISSING", EpisodeRunner.mapNpcStateToEntityStatus("FLED"))
        assertEquals("DETAINED", EpisodeRunner.mapNpcStateToEntityStatus("ARRESTED"))
        assertEquals("ALIVE", EpisodeRunner.mapNpcStateToEntityStatus("RESCUED"))
    }

    @Test
    fun detainedNpcRemainsPresentAndTalkable() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "ep_detained_talkable"
        EpisodeRunner.startEpisode(
            repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON,
            filledTexts = mapOf(
                "npc_name_host_official" to "Tomas Reed",
                "npc_name_insider" to "Maren Vance",
                "npc_name_sharp_guest" to "Clara Pike",
                "npc_name_staff_member" to "Bram Cole"
            )
        )

        val curLocId = storyDao.getState(cid)!!.currentLocationId
        val insider = storyDao.getNpcs(cid).first { it.rosterId == "insider" }
        val detainedInsider = insider.copy(status = "DETAINED", lastSeenLocationId = curLocId)
        storyDao.saveNpc(detainedInsider)

        // 1. Appears in present NPCs at current location
        val presentPairs = repo.getPresentNpcsAtCurrentLocation(cid)
        assertTrue(
            "DETAINED NPC must appear in present NPCs",
            presentPairs.any { it.first == detainedInsider.id }
        )

        // 2. detectPlayerStartConversation accepts DETAINED NPC
        val allNpcs = storyDao.getNpcs(cid)
        val presentEntities = allNpcs.filter {
            it.isPresentAndTalkable() && (it.lastSeenLocationId.ifBlank { it.homeLocationId }) == curLocId
        }
        val detected = NpcConversationEngine.detectPlayerStartConversation(
            playerInput = "talk to ${detainedInsider.name}",
            presentNpcs = presentEntities,
            allNpcs = allNpcs
        )
        assertEquals(detainedInsider.id, detected?.id)

        // 3. enterConversation accepts DETAINED NPC
        val enterRes = NpcConversationEngine.enterConversation(repo, cid, detainedInsider.id)
        assertTrue("enterConversation must accept DETAINED NPC", enterRes.entered)

        // 4. ALIVE-only filter (roaming/routines/ally) still excludes DETAINED NPC
        assertTrue(allNpcs.filter { it.status == "ALIVE" }.none { it.id == detainedInsider.id })
    }

    @Test
    fun cascadePassStillMatchesEventAndBlocksUnrelatedPingDuringTimeAdvance() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "ep_cascade_event_match"

        val skel = EpisodeSkeleton(
            skeletonId = "cascade_event_guard",
            titleField = TextField("t", 40, TextFieldKind.DESCRIPTIVE, defaultFallback = "Guard"),
            hookField = TextField("h", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Hook"),
            locationSlots = listOf(LocationSlot("l1", "room", descriptionField = TextField("d1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Room"))),
            castSlots = listOf(CastSlot("c1", "guard", startLocationSlot = "l1", publicBioField = TextField("b1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Guard"))),
            modules = listOf(
                MechanicModuleSpec.Counter(counters = listOf(WorldCounterState("ticks", value = 0, min = 0, max = 10)))
            ),
            rules = listOf(
                // TimeAdvanced mutates ticks 0 -> 1
                Rule(
                    ruleId = "time_bumps_ticks",
                    trigger = EpisodeTriggerKind.ON_TIME_ADVANCE,
                    once = false,
                    priority = 10,
                    effects = listOf(WorldEffectSpec(WorldEffectKind.DELTA_COUNTER, target = "ticks", amount = 1))
                ),
                // Non-once PING rule reading ticks: MUST NOT fire during TimeAdvanced cascade!
                Rule(
                    ruleId = "ping_reads_ticks",
                    trigger = EpisodeTriggerKind.ON_PLAYER_ACTION,
                    triggerFilter = "PING",
                    once = false,
                    priority = 20,
                    conditions = ConditionExpr.Leaf(WorldConditionSpec(WorldConditionKind.COUNTER_AT_LEAST, target = "ticks", threshold = 1)),
                    effects = listOf(WorldEffectSpec(WorldEffectKind.SET_FLAG, target = "ping_fired", value = "true"))
                )
            ),
            outcomes = mapOf(
                OutcomeTier.SUCCESS to OutcomeBlock(OutcomeTier.SUCCESS, epilogueField = TextField("ew", 80, TextFieldKind.EPILOGUE, defaultFallback = "Win")),
                OutcomeTier.FAIL to OutcomeBlock(OutcomeTier.FAIL, epilogueField = TextField("ef", 80, TextFieldKind.EPILOGUE, defaultFallback = "Fail"))
            )
        )

        EpisodeRunner.startEpisode(repo, cid, skel)
        val st = storyDao.getState(cid)!!
        val res = EpisodeRunner.dispatch(
            repo, cid,
            EpisodeEvent.TimeAdvanced(
                TimeAdvanceResult(
                    previousDay = st.day, previousMinute = st.minuteOfDay,
                    newDay = st.day, newMinute = st.minuteOfDay + 10,
                    deltaMinutes = 10, reason = "wait", formattedTime = "Day ${st.day}"
                )
            )
        )
        assertTrue("time_bumps_ticks" in res.firedRuleIds)
        assertFalse(
            "Non-once PING rule reading ticks must NOT fire during TimeAdvanced cascade",
            "ping_reads_ticks" in res.firedRuleIds
        )
        val rt = NestedFlagsCodec.getActiveEpisode(JSONObject(storyDao.getState(cid)!!.flags))!!
        assertNull(rt.episodeFlags["ping_fired"])
    }

    @Test
    fun actionKeywordsAllowBeforeWeAndRejectLocalNegation() = runBlocking {
        val (repo, _, _) = newRepo()
        val cid = "ep_kw_negation_guard"

        val skel = EpisodeSkeleton(
            skeletonId = "kw_guard_test",
            titleField = TextField("t", 40, TextFieldKind.DESCRIPTIVE, defaultFallback = "KwGuard"),
            hookField = TextField("h", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Hook"),
            locationSlots = listOf(LocationSlot("l1", "room", descriptionField = TextField("d1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Room"))),
            castSlots = listOf(CastSlot("c1", "guard", startLocationSlot = "l1", publicBioField = TextField("b1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Guard"))),
            rules = listOf(
                Rule(
                    ruleId = "unlock_office_kw",
                    trigger = EpisodeTriggerKind.ON_PLAYER_ACTION,
                    triggerFilter = "UNLOCK_OFFICE",
                    actionKeywords = listOf("unlock the office"),
                    once = false,
                    effects = listOf(WorldEffectSpec(WorldEffectKind.SET_FLAG, target = "unlocked", value = "true"))
                )
            ),
            outcomes = mapOf(
                OutcomeTier.SUCCESS to OutcomeBlock(OutcomeTier.SUCCESS, epilogueField = TextField("ew", 80, TextFieldKind.EPILOGUE, defaultFallback = "Win")),
                OutcomeTier.FAIL to OutcomeBlock(OutcomeTier.FAIL, epilogueField = TextField("ef", 80, TextFieldKind.EPILOGUE, defaultFallback = "Fail"))
            )
        )

        EpisodeRunner.startEpisode(repo, cid, skel)

        // "I unlock the office before we leave" MUST fire
        val pos = EpisodeRunner.dispatch(
            repo, cid,
            EpisodeEvent.PlayerAction(actionTag = "FREE_CHAT", rawText = "I unlock the office before we leave")
        )
        assertTrue("'I unlock the office before we leave' must fire", "unlock_office_kw" in pos.firedRuleIds)

        // Negated & question forms MUST NOT fire
        for (blocked in listOf(
            "I won't unlock the office",
            "I don't unlock the office",
            "I do not unlock the office",
            "I never unlock the office",
            "I refuse to unlock the office",
            "Should I unlock the office?"
        )) {
            val res = EpisodeRunner.dispatch(
                repo, cid,
                EpisodeEvent.PlayerAction(actionTag = "FREE_CHAT", rawText = blocked)
            )
            assertFalse("'$blocked' must NOT fire", "unlock_office_kw" in res.firedRuleIds)
        }
    }
}
