package com.dmgallery.campfire

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Step 2b Stage 4 tests:
 * - EpisodeSkeletonValidator: solvability BFS (solvable + 4 unsolvable variants)
 * - EpisodeSkeletonValidator: gate & leak rules scoped strictly to SPOKEN fields & seeded beliefs
 * - EpisodeSlotFiller: stubbed-Gemma tests for good, partial, garbage/throwing, and leaking output
 * - Zero hidden-attribute / gate DC / clueId exposure in any Gemma slot-fill prompt
 */
class EpisodeSkeletonStage4Test {

    private fun newRepo(): Pair<StoryRepository, InMemoryStoryDao> {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val charDao = InMemoryCharacterDao()
        return StoryRepository(storyDao = storyDao, kbDao = kbDao, characterDao = charDao) to storyDao
    }

    // ------------------------------------------------------------------ 1. Solvability Validator Tests

    @Test
    fun murderMysterySkeletonPassesFullValidationWithWitnessTrace() {
        val res = EpisodeSkeletonValidator.validate(BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON)
        assertTrue("Expected MURDER_MYSTERY_SKELETON to be valid, errors: ${res.errors}", res.valid)
        assertTrue("Expected non-empty witness trace reaching SUCCESS", res.witnessTrace.isNotEmpty())
        assertTrue(res.witnessTrace.last().contains("ACCUSE(insider)"))
        assertTrue(res.statesExplored in 1..EpisodeSkeletonValidator.MAX_VISITED_STATES)
    }

    @Test
    fun unsolvableVariantsAreRejectedWithDiagnostics() {
        val base = BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON

        // Variant A: minCluesForSuccess exceeds total clues (9 > 5)
        val tooManyClues = base.copy(
            modules = base.modules.map { mod ->
                if (mod is MechanicModuleSpec.ClueVerdict) mod.copy(minCluesForSuccess = 9) else mod
            }
        )
        val resA = EpisodeSkeletonValidator.validate(tooManyClues)
        assertFalse(resA.valid)
        assertTrue(resA.errors.any { it.contains("required clues", ignoreCase = true) || it.contains("Unsolvable", ignoreCase = true) })

        // Variant B: locked_office has no UNLOCK_LOCATION rule and all 3 required clues live inside locked_office
        val trapped = base.copy(
            rules = emptyList(),
            knowledgeFacts = base.knowledgeFacts.map { it.copy(revealsClueId = "") },
            modules = base.modules.map { mod ->
                if (mod is MechanicModuleSpec.ClueVerdict) {
                    mod.copy(
                        clues = mod.clues.take(3).map { c ->
                            c.copy(locationSlot = "locked_office", viaKnowledgeFactId = "")
                        },
                        minCluesForSuccess = 3
                    )
                } else mod
            }
        )
        val resB = EpisodeSkeletonValidator.validate(trapped)
        assertFalse(resB.valid)
        assertTrue(resB.errors.any { it.contains("locked_office", ignoreCase = true) })

        // Variant C: no rule can emit END_EPISODE(SUCCESS)
        val noWinRule = EpisodeSkeleton(
            skeletonId = "no_win_rule",
            titleField = TextField("t", 40, TextFieldKind.DESCRIPTIVE, defaultFallback = "No Win"),
            hookField = TextField("h", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Hook"),
            locationSlots = listOf(LocationSlot("l1", "room", descriptionField = TextField("d1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Room"))),
            castSlots = listOf(CastSlot("c1", "guard", startLocationSlot = "l1", publicBioField = TextField("b1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Guard"))),
            outcomes = mapOf(
                OutcomeTier.SUCCESS to OutcomeBlock(OutcomeTier.SUCCESS, epilogueField = TextField("ew", 80, TextFieldKind.EPILOGUE, defaultFallback = "Win")),
                OutcomeTier.FAIL to OutcomeBlock(OutcomeTier.FAIL, epilogueField = TextField("ef", 80, TextFieldKind.EPILOGUE, defaultFallback = "Fail"))
            )
        )
        val resC = EpisodeSkeletonValidator.validate(noWinRule)
        assertFalse(resC.valid)
        assertTrue(resC.errors.any { it.contains("END_EPISODE(SUCCESS)", ignoreCase = true) })

        // Variant D: circular CLUE gate (f_a needs clue_b, f_b needs clue_a)
        val circular = EpisodeSkeleton(
            skeletonId = "circular_clues",
            titleField = TextField("t", 40, TextFieldKind.DESCRIPTIVE, defaultFallback = "Circular"),
            hookField = TextField("h", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Hook"),
            locationSlots = listOf(LocationSlot("l1", "room", descriptionField = TextField("d1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Room"))),
            castSlots = listOf(CastSlot("c1", "guard", startLocationSlot = "l1", publicBioField = TextField("b1", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Guard"))),
            knowledgeFacts = listOf(
                KnowledgeFact("f_a", "c1", GateTemplate(GateKind.CLUE, requiredClueId = "clue_b"), listOf("alpha"), "clue_a",
                    TextField("ta", 80, TextFieldKind.SPOKEN, defaultFallback = "First secret.")),
                KnowledgeFact("f_b", "c1", GateTemplate(GateKind.CLUE, requiredClueId = "clue_a"), listOf("beta"), "clue_b",
                    TextField("tb", 80, TextFieldKind.SPOKEN, defaultFallback = "Second secret."))
            ),
            modules = listOf(
                MechanicModuleSpec.ClueVerdict(
                    clues = listOf(
                        ClueSlotSpec("clue_a", "l1", viaKnowledgeFactId = "f_a", textField = TextField("ca", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Clue A")),
                        ClueSlotSpec("clue_b", "l1", viaKnowledgeFactId = "f_b", textField = TextField("cb", 80, TextFieldKind.DESCRIPTIVE, defaultFallback = "Clue B"))
                    ),
                    minCluesForSuccess = 2,
                    minCluesForPartial = 1,
                    targetSlotId = "c1"
                )
            ),
            outcomes = mapOf(
                OutcomeTier.SUCCESS to OutcomeBlock(OutcomeTier.SUCCESS, epilogueField = TextField("ew", 80, TextFieldKind.EPILOGUE, defaultFallback = "Win")),
                OutcomeTier.FAIL to OutcomeBlock(OutcomeTier.FAIL, epilogueField = TextField("ef", 80, TextFieldKind.EPILOGUE, defaultFallback = "Fail"))
            )
        )
        val resD = EpisodeSkeletonValidator.validate(circular)
        assertFalse("Circular CLUE gates must be detected as unsolvable", resD.valid)
    }

    // ------------------------------------------------------------------ 2. Gate & Leak Rules (SPOKEN & Seeded Beliefs Scope)

    @Test
    fun gateAndLeakValidatorCatchesSpokenLeaksHiddenAttributesAndSeededBeliefsOnly() {
        val base = BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON

        // 1. FREE SPOKEN fact containing a clueId -> rejected
        val vClueId = EpisodeSkeletonValidator.validateGateAndLeakRules(
            base, mapOf("txt_official_free" to "Check clue_motive_record when you can.")
        )
        assertTrue(vClueId.any { it.fieldId == "txt_official_free" && it.reason.contains("clueId") })

        // 2. FREE SPOKEN fact containing a gated fact's topicKeyword ("furnace") -> rejected
        val vKeyword = EpisodeSkeletonValidator.validateGateAndLeakRules(
            base, mapOf("txt_official_free" to "Stay away from the furnace tonight.")
        )
        assertTrue(vKeyword.any { it.fieldId == "txt_official_free" && it.reason.contains("furnace") })

        // 3. FREE SPOKEN fact sharing 3+ consecutive content words with same NPC's gated secret -> rejected
        val vOverlap = EpisodeSkeletonValidator.validateGateAndLeakRules(
            base, mapOf("txt_insider_alibi" to "Nobody can touch those records ever.")
        )
        assertTrue(vOverlap.any { it.fieldId == "txt_insider_alibi" })

        // 4. Hidden attribute ("culprit") in CastSlot.slotId or roleHint -> rejected
        val leakyMeta = base.copy(
            castSlots = base.castSlots.map { c ->
                if (c.slotId == "insider") c.copy(publicBioField = c.publicBioField.copy(roleHint = "The culprit acts polite")) else c
            }
        )
        val vHidden = EpisodeSkeletonValidator.validateGateAndLeakRules(leakyMeta)
        assertTrue(vHidden.any { it.reason.contains("culprit") })

        // 5. DESCRIPTIVE room description mentioning a gated keyword ("records") -> ALLOWED (scope is SPOKEN only!)
        val vDescOk = EpisodeSkeletonValidator.validateGateAndLeakRules(
            base, mapOf("loc_office" to "A locked office lined with ledgers, records, and cabinets.")
        )
        assertTrue("DESCRIPTIVE fields must not trigger SPOKEN leak rules: $vDescOk", vDescOk.isEmpty())

        // 6. Seeded belief constraint: FREE + publicBio OK, gated fact rejected
        val okBeliefs = EpisodeSkeletonValidator.validateSeededBeliefs(
            base,
            mapOf("insider" to listOf("I spent the evening in the main hall speaking with guests."))
        )
        assertTrue(okBeliefs.isEmpty())

        val badBeliefs = EpisodeSkeletonValidator.validateSeededBeliefs(
            base,
            mapOf("insider" to listOf("You have no right to touch those records—they were going to ruin me!"))
        )
        assertTrue(badBeliefs.any { it.reason.contains("f_insider_pressure") })
    }

    // ------------------------------------------------------------------ 3. Stubbed-Gemma Slot Fill Tests

    @Test
    fun stubbedGemmaGoodOutputFillsAllSlotsPassesValidationAndNeverSeesHiddenData() = runBlocking {
        val base = BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON
        val capturedPrompts = mutableListOf<Pair<String, String>>()

        val fillResult = EpisodeSlotFiller.fillSlots(
            skeleton = base,
            worldContext = "A rain-lashed mountain lodge during an autumn storm."
        ) { sys, user ->
            capturedPrompts.add(sys to user)
            when {
                user.contains("Framing, Locations, and Items") -> """
                    ep_title: Murder at Blackpine Lodge
                    ep_hook: The lodge owner is found dead as a landslide seals the mountain pass.
                    obj_inv: Question the stormbound guests and uncover who is responsible before the road clears.
                    loc_hub: A timber great room warmed by a roaring hearth.
                    loc_victim: A quiet upstairs suite with an overturned writing desk.
                    loc_service: A narrow boiler pantry smelling of wet pine and coal.
                    loc_office: A locked study stacked with guest registers and strongboxes.
                    item_key: A heavy iron study key.
                """.trimIndent()
                user.contains("Character Bios and Dialogue Lines") -> """
                    bio_official: A weary lodge warden trying to keep order during the storm.
                    bio_insider: A calm bookkeeper who knows every room in the lodge.
                    bio_guest: A keen-eyed traveler impatient to get down the mountain.
                    bio_staff: A shy porter who avoids the wealthier guests.
                    txt_official_free: The owner was found dead before supper. Nobody leaves until we know the truth.
                    txt_insider_alibi: I stayed by the hearth in the great room all evening.
                    txt_guest_sighting: I saw them slip out of the upper corridor minutes before the scream.
                    txt_staff_hearth: Someone rushed into the pantry and tossed papers into the boiler.
                    txt_insider_pressure: Put those registers down—they would have destroyed everything I built!
                """.trimIndent()
                else -> """
                    txt_clue_1: A snapped silver lapel pin wedged beneath the overturned desk.
                    txt_clue_2: Guest testimony places the bookkeeper in the upper corridor.
                    txt_clue_3: A scorched receipt stamped with the lodge seal.
                    txt_clue_4: Forged registers concealing years of skimming.
                    txt_clue_5: A panicked outburst over the forged registers.
                    epi_win: Faced with ironclad proof, the bookkeeper is bound until the pass reopens.
                    epi_partial: Your accusation exposes the bookkeeper, who bolts into the storm.
                    epi_fail: The wrong guest is held while the true killer vanishes in the rain.
                    epi_timeout: Dawn clears the landslide and the killer slips away unproven.
                """.trimIndent()
            }
        }

        assertEquals(3, fillResult.llmCallsUsed)
        assertTrue("All fields should be accepted; fallbacks=${fillResult.fallbackIds}, rejected=${fillResult.rejectedReasons}", fillResult.fallbackIds.isEmpty())
        assertTrue(fillResult.rejectedReasons.isEmpty())
        assertEquals("Murder at Blackpine Lodge", fillResult.filledTexts["ep_title"])

        // Validate filled skeleton end-to-end AND startEpisode with validateSolvability = true
        val validation = EpisodeSkeletonValidator.validate(base, fillResult.filledTexts)
        assertTrue("Gemma-filled skeleton must pass full validation: ${validation.errors}", validation.valid)

        val (repo, storyDao) = newRepo()
        val rt = EpisodeRunner.startEpisode(repo, "s4_good_fill", base, filledTexts = fillResult.filledTexts, validateSolvability = true)
        assertEquals("Murder at Blackpine Lodge", storyDao.getQuests("s4_good_fill").first { it.id == rt.questId }.title)

        // Prompt exposure check: NEVER expose "culprit", gate DCs, requiredClueId, minAttitude, or clueIds
        val allPromptText = capturedPrompts.joinToString("\n") { "${it.first}\n${it.second}" }.lowercase()
        for (forbidden in listOf("culprit", "clue_motive_record", "clue_broken_alibi", "clue_burned_scrap", "minattitude", "dc 12", "dc: 12")) {
            assertFalse("Slot-fill prompt must NEVER contain '$forbidden'", allPromptText.contains(forbidden))
        }
    }

    @Test
    fun stubbedGemmaPartialGarbageThrowingAndLeakingOutputSafelyFallsBack() = runBlocking {
        val base = BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON

        // 1. Partial output: fills only 2 IDs, omits the rest
        val partial = EpisodeSlotFiller.fillSlots(base) { _, user ->
            if (user.contains("Framing")) "- **ep_title**: \"Storm at Ravenhall\"\n- loc_hub: A grand hall lit by tallow candles."
            else ""
        }
        assertEquals("Storm at Ravenhall", partial.filledTexts["ep_title"])
        assertEquals("A grand hall lit by tallow candles.", partial.filledTexts["loc_hub"])
        assertEquals(base.hookField.defaultFallback, partial.filledTexts["ep_hook"])
        assertTrue("ep_title" in partial.acceptedIds && "ep_hook" in partial.fallbackIds)

        // 2. Garbage & throwing output: zero crashes, 100% clean fallback
        var callNum = 0
        val garbage = EpisodeSlotFiller.fillSlots(base) { _, _ ->
            callNum++
            when (callNum) {
                1 -> "Sure! Here are some ideas without any colons at all\n```json\n{\"bad\": true}\n```"
                2 -> throw IllegalStateException("Gemma OOM")
                else -> "   "
            }
        }
        assertTrue(garbage.acceptedIds.isEmpty())
        assertEquals(base.titleField.defaultFallback, garbage.filledTexts["ep_title"])
        assertEquals(base.outcomes[OutcomeTier.SUCCESS]!!.epilogueField.defaultFallback, garbage.filledTexts["epi_win"])

        // 3. Leaking Gemma output: injects "culprit" & gated keyword into FREE spoken line -> ONLY leaking fields rejected
        val leaking = EpisodeSlotFiller.fillSlots(base) { _, user ->
            if (user.contains("Character Bios")) {
                """
                    txt_official_free: I suspect the culprit burned papers in the furnace!
                    txt_insider_alibi: I spent the whole night by the parlor windows.
                """.trimIndent()
            } else ""
        }
        assertTrue("Leaking txt_official_free must be rejected", "txt_official_free" in leaking.rejectedReasons)
        assertEquals("Leaking field must revert to defaultFallback", base.knowledgeFacts.first { it.factId == "f_official_free" }.textField.defaultFallback, leaking.filledTexts["txt_official_free"])
        assertEquals("Clean sibling field must still be accepted", "I spent the whole night by the parlor windows.", leaking.filledTexts["txt_insider_alibi"])
        assertTrue("Final sanitized output must pass validator", EpisodeSkeletonValidator.validate(base, leaking.filledTexts).valid)
    }
}
