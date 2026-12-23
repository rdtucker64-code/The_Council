package com.dmgallery.campfire

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeSkeletonStage2Test {

    // Fake WorldConditionContext implementation to test pure interface evaluation
    private class FakeConditionContext(
        override val minuteOfDay: Int = 600,
        override val currentLocationId: String = "loc_hall",
        override val stage: String = "INVESTIGATION",
        override val counters: List<WorldCounterState> = listOf(WorldCounterState("clues_found", value = 2, min = 0, max = 4)),
        override val foundClues: Set<String> = setOf("clue_a"),
        override val npcAttitudes: Map<String, Int> = mapOf("host_official" to 1, "insider" to 0),
        override val npcStates: Map<String, String> = mapOf("protectee" to "BOUND", "insider" to "ALIVE"),
        override val npcLocations: Map<String, String> = mapOf("protectee" to "loc_tracks", "host_official" to "loc_hall"),
        override val visitedLocations: Set<String> = setOf("loc_hall", "loc_cellar"),
        override val heldItems: Map<String, Int> = mapOf("office_key" to 1),
        override val passedRolls: Set<String> = setOf("pick_lock"),
        override val flags: Map<String, String> = mapOf("alarm_tripped" to "true", "disarmed" to "false")
    ) : WorldConditionContext

    private fun buildValidSampleSkeleton(): EpisodeSkeleton = EpisodeSkeleton(
        skeletonId = "sample_valid",
        titleField = TextField("ep_title", 48, TextFieldKind.DESCRIPTIVE, "Episode title", "Sample Title"),
        hookField = TextField("ep_hook", 220, TextFieldKind.DESCRIPTIVE, "Opening hook", "Sample Hook"),
        initialStage = "INVESTIGATION",
        stageObjectives = listOf(
            StageObjectiveSpec("INVESTIGATION", TextField("obj_inv", 120, TextFieldKind.OBJECTIVE, "Quest objective", "Investigate the hall."))
        ),
        restPolicy = RestPolicy(RestPolicyMode.ALLOWED, "", RestPolicyMode.DISALLOWED, "No time for 8h sleep."),
        factionSlots = listOf(
            FactionSlot("local_authority", SignificanceTier.CONNECTED, "law"),
            FactionSlot("guest_circle", SignificanceTier.BACKGROUND, "elite")
        ),
        locationSlots = listOf(
            LocationSlot("hub_lounge", "tavern", SignificanceTier.CONNECTED, listOf("locked_office"), false, 0,
                TextField("loc_hub", 160, TextFieldKind.DESCRIPTIVE, "Main lounge", "A dim lounge.")),
            LocationSlot("locked_office", "study", SignificanceTier.BACKGROUND, listOf("hub_lounge"), true, 0,
                TextField("loc_office", 160, TextFieldKind.DESCRIPTIVE, "Locked study", "A locked office."))
        ),
        castSlots = listOf(
            CastSlot("host_official", "official", SignificanceTier.CONNECTED, "hub_lounge", "local_authority", 1,
                publicBioField = TextField("bio_official", 120, TextFieldKind.DESCRIPTIVE, "Official bio", "An anxious official.")),
            CastSlot("insider", "aide", SignificanceTier.CONNECTED, "hub_lounge", "guest_circle", 0,
                canBeCombatant = true, enemyTemplate = "Spy", hiddenAttributes = setOf("culprit"),
                publicBioField = TextField("bio_insider", 120, TextFieldKind.DESCRIPTIVE, "Insider bio", "Composed aide."))
        ),
        itemSlots = listOf(
            ItemSlot("office_key", holderCastSlot = "host_official",
                descriptionField = TextField("item_key", 80, TextFieldKind.DESCRIPTIVE, "Brass key", "A brass key."))
        ),
        knowledgeFacts = listOf(
            KnowledgeFact("f_alibi", "insider", GateTemplate(GateKind.FREE), listOf("alibi"),
                textField = TextField("txt_alibi", 160, TextFieldKind.SPOKEN, "Routine alibi", "I stayed in the hall.")),
            KnowledgeFact("f_pressure", "insider", GateTemplate(GateKind.CLUE, requiredClueId = "clue_record"), listOf("records"),
                revealsClueId = "clue_slip",
                textField = TextField("txt_pressure", 160, TextFieldKind.SPOKEN, "Defensive response", "Leave those records alone!"))
        ),
        modules = listOf(
            MechanicModuleSpec.ClockPhase(
                startMinuteOfDay = 1200,
                deadlineOffsetMinutes = 180,
                phaseCount = 3,
                deadlineOutcome = OutcomeTier.UNCHECKED,
                scheduledEvents = listOf(
                    ScheduledEventTemplate("ev_mid", 90, "Midpoint", "Tension rises.",
                        listOf(WorldEffectSpec(WorldEffectKind.DELTA_COUNTER, target = "tension", amount = 1)), interrupts = false)
                )
            ),
            MechanicModuleSpec.ClueVerdict(
                clues = listOf(
                    ClueSlotSpec("clue_record", locationSlot = "locked_office", skill = "Investigation", dc = 12,
                        textField = TextField("txt_c1", 140, TextFieldKind.DESCRIPTIVE, "Office record", "Altered books.")),
                    ClueSlotSpec("clue_slip", locationSlot = "hub_lounge", viaKnowledgeFactId = "f_pressure",
                        textField = TextField("txt_c2", 140, TextFieldKind.DESCRIPTIVE, "Slip of tongue", "Defensive slip."))
                ),
                minCluesForSuccess = 2,
                minCluesForPartial = 1,
                targetSlotId = "insider",
                authoritySlotId = "host_official"
            ),
            MechanicModuleSpec.Counter(
                counters = listOf(WorldCounterState("tension", "Tension", 0, 0, 5, 1, 60)),
                thresholds = listOf(
                    CounterThresholdSpec("th_max", "tension", CounterThresholdOp.AT_LEAST, 5,
                        listOf(WorldEffectSpec(WorldEffectKind.SET_FLAG, target = "high_tension", value = "true")))
                )
            )
        ),
        rules = listOf(
            Rule(
                ruleId = "unlock_office",
                trigger = EpisodeTriggerKind.ON_PLAYER_ACTION,
                triggerFilter = "REQUEST_ACCESS",
                actionKeywords = listOf("office key", "unlock office"),
                conditions = ConditionExpr.AllOf(
                    listOf(
                        ConditionExpr.Leaf(WorldConditionSpec(WorldConditionKind.AT_LOCATION, target = "hub_lounge")),
                        ConditionExpr.Leaf(WorldConditionSpec(WorldConditionKind.NPC_ATTITUDE_AT_LEAST, target = "host_official", threshold = 1))
                    )
                ),
                effects = listOf(
                    WorldEffectSpec(WorldEffectKind.GIVE_ITEM, target = "office_key", amount = 1),
                    WorldEffectSpec(WorldEffectKind.UNLOCK_LOCATION, target = "locked_office")
                ),
                priority = 40,
                once = true,
                narrationFieldId = "nar_unlock"
            )
        ),
        outcomes = mapOf(
            OutcomeTier.SUCCESS to OutcomeBlock(
                tier = OutcomeTier.SUCCESS,
                deltas = listOf(
                    WorldDelta(WorldEffectSpec(WorldEffectKind.SET_NPC_STATE, target = "insider", value = "ARRESTED")),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.APPLY_WORLD_MUTATION, target = "local_authority", value = "standing", amount = 2)),
                    WorldDelta(WorldEffectSpec(WorldEffectKind.DELTA_GOLD, amount = 75))
                ),
                gainingFactionSlots = listOf("local_authority"),
                losingFactionSlots = listOf("guest_circle"),
                epilogueField = TextField("epi_win", 180, TextFieldKind.EPILOGUE, "Win epilogue", "Case solved.")
            ),
            OutcomeTier.UNCHECKED to OutcomeBlock(
                tier = OutcomeTier.UNCHECKED,
                deltas = listOf(WorldDelta(WorldEffectSpec(WorldEffectKind.SET_NPC_STATE, target = "insider", value = "FLED"))),
                losingFactionSlots = listOf("local_authority"),
                epilogueField = TextField("epi_timeout", 180, TextFieldKind.EPILOGUE, "Timeout epilogue", "Time ran out.")
            )
        ),
        extraTextFields = listOf(
            TextField("nar_unlock", 140, TextFieldKind.DESCRIPTIVE, "Unlock narration", "The official hands you the brass key.")
        )
    )

    // ------------------------------------------------------------------ 1. Legacy Save Tolerance (Stage 1 Follow-up #4)

    @Test
    fun legacySaveContainingOldOneShotClockKeyLoadsWithoutCrashing() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val repo = StoryRepository(
            storyDao = storyDao,
            kbDao = InMemoryKbEntryDao(),
            campaignDao = InMemoryCampaignDao(),
            characterDao = InMemoryCharacterDao(),
            relationDao = InMemoryRelationDao()
        )
        val cid = "legacy_oneshot_save"
        val legacyFlags = """{"oneShotClock":{"oneShotId":"debug_1_steamboat","turnsElapsed":7,"maxBells":6},"noRest":false}"""
        storyDao.saveState(StoryStateEntity(campaignId = cid, day = 1, minuteOfDay = 720, flags = legacyFlags))

        val loaded = storyDao.getState(cid)
        assertNotNull(loaded)
        val fl = JSONObject(loaded!!.flags)
        assertEquals(RestPolicyMode.DANGER_CHECK, WorldClockEngine.getRestPolicy(fl).longRestMode)
        val adv = repo.advanceTime(cid, "exploration", minutesOverride = 15)
        assertEquals(735, adv.newMinute)
    }

    // ------------------------------------------------------------------ 2. New Condition Kinds, AT_LOCATION vs LOCATION_ENTERED, ConditionExpr

    @Test
    fun conditionExprEvaluatesEmptyAllOfAnyOfNegateAndNewConditionKinds() {
        val ctx = FakeConditionContext()

        // Empty AllOf == true, empty AnyOf == false
        assertTrue(WorldClockEngine.evaluateExpr(ConditionExpr.AllOf(emptyList()), ctx))
        assertFalse(WorldClockEngine.evaluateExpr(ConditionExpr.AnyOf(emptyList()), ctx))

        // AT_LOCATION (strictly currentLocationId) vs LOCATION_ENTERED (visited)
        assertTrue(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.LOCATION_ENTERED, target = "loc_cellar"), ctx))
        assertFalse(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.AT_LOCATION, target = "loc_cellar"), ctx))
        assertTrue(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.AT_LOCATION, target = "loc_hall"), ctx))

        // STAGE_IS, FLAG_SET, NPC_STATE_IS, NPC_AT_LOCATION
        assertTrue(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.STAGE_IS, value = "INVESTIGATION"), ctx))
        assertFalse(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.STAGE_IS, value = "SHOWDOWN"), ctx))
        assertTrue(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.FLAG_SET, target = "alarm_tripped"), ctx))
        assertFalse(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.FLAG_SET, target = "disarmed"), ctx))
        assertTrue(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.FLAG_SET, target = "disarmed", value = "false"), ctx))
        assertTrue(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.NPC_STATE_IS, target = "protectee", value = "BOUND"), ctx))
        assertTrue(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.NPC_AT_LOCATION, target = "protectee", value = "loc_tracks"), ctx))

        // Negate + nested AllOf / AnyOf
        val nested = ConditionExpr.AllOf(
            listOf(
                ConditionExpr.Leaf(WorldConditionSpec(WorldConditionKind.STAGE_IS, value = "INVESTIGATION")),
                ConditionExpr.AnyOf(
                    listOf(
                        ConditionExpr.Leaf(WorldConditionSpec(WorldConditionKind.CLUE_FOUND, target = "missing_clue")),
                        ConditionExpr.Leaf(WorldConditionSpec(WorldConditionKind.NPC_STATE_IS, target = "protectee", value = "DEAD", negate = true))
                    )
                )
            )
        )
        assertTrue(WorldClockEngine.evaluateExpr(nested, ctx))

        // UNKNOWN condition evaluates to false safely (and true when negated)
        assertFalse(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.UNKNOWN), ctx))
        assertTrue(WorldClockEngine.evaluateCondition(WorldConditionSpec(WorldConditionKind.UNKNOWN, negate = true), ctx))
    }

    // ------------------------------------------------------------------ 3. JSON Codecs Round-Trip & Resilience

    @Test
    fun jsonCodecsRoundTripAllSkeletonTypesAndTolerateUnknownOrMissingKeys() {
        val original = buildValidSampleSkeleton()
        val json = original.toJson()
        val decoded = EpisodeSkeleton.fromJson(json)
        assertNotNull(decoded)
        assertEquals(original, decoded)

        // EpisodeRuntimeState round-trip
        val runtime = EpisodeRuntimeState(
            episodeId = "ep_1",
            skeletonId = original.skeletonId,
            stage = "INVESTIGATION",
            completed = false,
            castBindings = mapOf("insider" to "npc_2"),
            locationBindings = mapOf("hub_lounge" to "loc_1"),
            filledTexts = mapOf("ep_title" to "Shadows on the River"),
            stageObjectives = mapOf("INVESTIGATION" to "Find the truth."),
            firedRuleIds = setOf("r1"),
            episodeFlags = mapOf("unlocked" to "true"),
            npcStates = mapOf("insider" to "ALIVE"),
            compiledRules = original.rules,
            outcomes = original.outcomes
        )
        assertEquals(runtime, EpisodeRuntimeState.fromJson(runtime.toJson()))

        // Unknown / missing keys and unknown effect/condition/module kinds never crash
        val unknownEffect = WorldEffectSpec.fromJson(JSONObject("""{"kind":"TELEPORT_TO_MARS","target":"x","extraGarbage":123}"""))
        assertNotNull(unknownEffect)
        assertEquals(WorldEffectKind.UNKNOWN, unknownEffect!!.kind)

        val unknownCond = WorldConditionSpec.fromJson(JSONObject("""{"kind":"WEATHER_IS_FROG_RAIN","extraKey":true}"""))
        assertNotNull(unknownCond)
        assertEquals(WorldConditionKind.UNKNOWN, unknownCond!!.kind)

        val unknownExpr = ConditionExpr.fromJson(JSONObject("""{"op":"LEAF","spec":{"kind":"NONEXISTENT"}}"""))
        assertFalse(WorldClockEngine.evaluateExpr(unknownExpr, FakeConditionContext()))

        val partialSkeleton = EpisodeSkeleton.fromJson(
            JSONObject("""{"skeletonId":"minimal","unknownTopLevelField":42,"modules":[{"moduleType":"FUTURE_MODULE_V9"}]}""")
        )
        assertNotNull(partialSkeleton)
        assertEquals("minimal", partialSkeleton!!.skeletonId)
        assertEquals("START", partialSkeleton.initialStage)
        assertTrue(partialSkeleton.modules.isEmpty()) // unknown module skipped cleanly
    }

    // ------------------------------------------------------------------ 4. Pure Reference Checker

    @Test
    fun checkSkeletonReferencesPassesGoodSkeletonAndCatchesEveryBrokenReference() {
        val valid = buildValidSampleSkeleton()
        assertEquals(emptyList<String>(), checkSkeletonReferences(valid))

        // Deliberately break references across cast, locations, items, facts, modules, rules, and outcomes
        val broken = valid.copy(
            castSlots = valid.castSlots + CastSlot(
                slotId = "bad_npc",
                roleTag = "patron",
                startLocationSlot = "ghost_room",
                factionSlot = "missing_faction",
                publicBioField = TextField("bio_bad", 100, TextFieldKind.DESCRIPTIVE)
            ),
            locationSlots = valid.locationSlots + LocationSlot(
                slotId = "dead_end",
                layoutTag = "room",
                connectedTo = listOf("nowhere_room"),
                descriptionField = TextField("loc_dead", 100, TextFieldKind.DESCRIPTIVE)
            ),
            itemSlots = valid.itemSlots + ItemSlot(
                slotId = "bad_item",
                locationSlot = "missing_loc",
                holderCastSlot = "missing_cast",
                descriptionField = TextField("item_bad", 80, TextFieldKind.DESCRIPTIVE)
            ),
            knowledgeFacts = valid.knowledgeFacts + KnowledgeFact(
                factId = "bad_fact",
                holderSlot = "missing_holder",
                gate = GateTemplate(GateKind.ITEM, requiredItemSlot = "missing_item"),
                revealsClueId = "missing_clue",
                textField = TextField("txt_bad_fact", 120, TextFieldKind.SPOKEN)
            ),
            rules = valid.rules + Rule(
                ruleId = "bad_rule",
                trigger = EpisodeTriggerKind.ON_PLAYER_ACTION,
                conditions = ConditionExpr.Leaf(WorldConditionSpec(WorldConditionKind.COUNTER_AT_LEAST, target = "missing_counter", threshold = 1)),
                effects = listOf(WorldEffectSpec(WorldEffectKind.END_EPISODE, value = "FAIL")), // FAIL not in outcomes
                narrationFieldId = "missing_narration_field"
            ),
            outcomes = valid.outcomes + (
                OutcomeTier.PARTIAL to OutcomeBlock(
                    tier = OutcomeTier.PARTIAL,
                    gainingFactionSlots = listOf("missing_winner_faction"),
                    epilogueField = TextField("epi_part", 120, TextFieldKind.EPILOGUE)
                )
            )
        )

        val problems = checkSkeletonReferences(broken)
        assertTrue("Expected multiple reference errors, got: $problems", problems.size >= 10)
        assertTrue(problems.any { it.contains("ghost_room") })
        assertTrue(problems.any { it.contains("missing_faction") })
        assertTrue(problems.any { it.contains("nowhere_room") })
        assertTrue(problems.any { it.contains("missing_loc") })
        assertTrue(problems.any { it.contains("missing_cast") })
        assertTrue(problems.any { it.contains("missing_holder") })
        assertTrue(problems.any { it.contains("missing_item") })
        assertTrue(problems.any { it.contains("missing_clue") })
        assertTrue(problems.any { it.contains("missing_counter") })
        assertTrue(problems.any { it.contains("missing_narration_field") })
        assertTrue(problems.any { it.contains("missing_winner_faction") })
    }
}
