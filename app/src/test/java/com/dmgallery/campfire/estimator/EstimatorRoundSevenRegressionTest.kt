package com.dmgallery.campfire.estimator

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Round Seven regression suite covering:
 *  - Fix 1: Existing-deck / re-deck clarifying questions (including UI-native mixed supply) + suppression of nonsensical LLM questions + binding custom answers
 *  - Fix 2: Reuse/freestanding deck constraints suppressing invented new joists & new ledger while keeping joist hangers + reconciliation contradiction checks
 *  - Fix 3: Granular customer-supplied cedar decking & railings (zeroing primaries & railing posts while keeping structural 4x4 posts, framing, hangers, lags, stainless screws billed) + negative tests
 *  - Fix 4: Deterministic deck takeoff (joist hangers with orientation check, short vs full post stock logic, blocks, 5" lags, stainless/hidden/coated fasteners uncapped & visibly unverified, stairs, consolidated 2x8 rim)
 *  - Acceptance: Ryan's verbatim 24x12 cedar re-deck ground-truth fixture + prior shower fixture unchanged
 */
class EstimatorRoundSevenRegressionTest {

    private class SeededCostBookDao(
        private val entries: List<CostBookEntity> = CostBookDefaults.ENTRIES
    ) : CostBookDao {
        override suspend fun get(key: String): CostBookEntity? = entries.firstOrNull { it.key == key }
        override suspend fun getForTrade(trade: String): List<CostBookEntity> =
            entries.filter { it.trade.equals(trade, ignoreCase = true) }
        override fun observeAll(): Flow<List<CostBookEntity>> = flowOf(entries)
        override suspend fun count(): Int = entries.size
        override suspend fun findByName(term: String): CostBookEntity? =
            entries.filter { it.canonicalName.contains(term, ignoreCase = true) }.maxByOrNull { it.sampleCount }
        override suspend fun findByTrade(trade: String): CostBookEntity? =
            entries.filter { it.trade.equals(trade, ignoreCase = true) && it.sampleCount > 0 }.maxByOrNull { it.sampleCount }
        override suspend fun upsertAll(entries: List<CostBookEntity>) {}
        override suspend fun upsert(entry: CostBookEntity) {}
        override suspend fun deleteAll() {}
    }

    private fun task(phase: String, desc: String, trade: String, qty: Double = 1.0, unit: String = "ea") =
        ScopeTaskItem(phaseId = phase, description = desc, trade = trade, qty = qty, unit = unit, qtyKnown = true)

    private val ryanDeckBrief =
        "Remove old deck boards and railing on an existing 24x12 deck. Jack up the deck and raise it 2 inches to the door threshold. " +
            "Install new posts and footings, cut back joists and double the front rim, add blocking and joist hangers, " +
            "install new customer-supplied cedar decking and railings, build new set of stairs."

    // ── Fix 1: Focused Existing-Deck Clarifying Questions & Binding Custom Answers ──

    @Test
    fun fix1_existingRedeckAsksRelevantQuestionsAndSuppressesNewJoistAndThresholdQuestions() {
        assertTrue(ScopeGenerator.isExistingDeckOrRedeck(ryanDeckBrief))

        val gaps = ScopeGenerator.buildDeterministicGaps(ryanDeckBrief, emptyList(), TakeoffInputs(emptyMap()))
        val ids = gaps.map { it.id }.toSet()

        assertTrue("Must ask deck attachment question", "q_deck_attachment" in ids)
        assertTrue("Must ask deck framing question", "q_deck_framing" in ids)
        assertTrue("Must ask deck posts question", "q_deck_posts" in ids)
        assertTrue("Must ask deck supply question", "q_deck_supply" in ids)
        assertTrue("Must ask deck fasteners question", "q_deck_fasteners" in ids)
        assertTrue("Must ask deck stairs question", "q_deck_stairs" in ids)
        assertFalse("Should not duplicate generic material supplier question on existing deck", "q_material_supplier" in ids)

        // Condition 1: q_deck_supply must natively represent mixed supply in UI options
        val supplyQ = gaps.first { it.id == "q_deck_supply" }
        val hasMixedOption = supplyQ.options.any { opt ->
            opt.label.contains("Customer supplies decking", ignoreCase = true) &&
                opt.label.contains("framing", ignoreCase = true)
        }
        assertTrue("q_deck_supply must include a UI-native mixed-supply option", hasMixedOption)

        // Nonsensical LLM questions must be stripped by ScopeGapAnalyzer
        val badLlmQuestions = listOf(
            Question(
                id = "q_llm_joist_spacing",
                prompt = "What is the spacing between new joists?",
                kind = QuestionKind.CHOICE,
                options = listOf(QuestionOption("16", "16\" OC"), QuestionOption("12", "12\" OC"))
            ),
            Question(
                id = "q_llm_threshold_height",
                prompt = "What is the deck height relative to the door threshold?",
                kind = QuestionKind.CHOICE,
                options = listOf(QuestionOption("flush", "Flush"), QuestionOption("2in", "2 in. below"))
            ),
            Question(
                id = "q_deck_attachment",
                prompt = "How is the deck attached to the house?",
                kind = QuestionKind.CHOICE,
                options = listOf(QuestionOption("freestanding", "Freestanding"), QuestionOption("ledger", "Ledger attached"))
            )
        )
        val wf = ScopeWorkflow(
            projectId = "r7-q",
            projectName = "Cedar Redeck",
            brief = ryanDeckBrief,
            phases = listOf(
                WorkflowPhase(Phases.FRAMING, "Framing", 1, items = listOf(task(Phases.FRAMING, "Add joist hangers", "carpenter")))
            ),
            gaps = badLlmQuestions
        )
        val analyzed = ScopeGapAnalyzer.apply(wf, ryanDeckBrief)
        val remainingIds = analyzed.gaps.map { it.id }.toSet()
        assertFalse("Must suppress 'spacing between new joists' on existing re-deck", "q_llm_joist_spacing" in remainingIds)
        assertFalse("Must suppress 'height relative to threshold' when brief already states 'raise it 2 inches to the door threshold'", "q_llm_threshold_height" in remainingIds)
        assertTrue("Must retain relevant deck attachment question", "q_deck_attachment" in remainingIds)
    }

    @Test
    fun fix1_customAnswersActAsBindingConstraints() {
        val questions = ScopeGenerator.buildDeterministicGaps(ryanDeckBrief, emptyList(), TakeoffInputs(emptyMap()))
        val answers = mapOf(
            "q_deck_attachment" to Answer("custom", "Freestanding (no ledger board; old ledger reused as rim)"),
            "q_deck_framing" to Answer("custom", "No new deck joists. Just adding hardware (joist hangers), doubling front rim, and blocking"),
            "q_deck_posts" to Answer("custom", "8 posts under 3 ft on 8 deck blocks"),
            "q_deck_supply" to Answer("deck_sup_mixed"),
            "q_deck_fasteners" to Answer("fast_stainless"),
            "q_deck_stairs" to Answer("stairs_new")
        )

        val effects = QuestionEngine.apply(questions, answers)

        assertEquals(true, effects.flags["deck_freestanding"])
        assertEquals(true, effects.flags["no_new_ledger"])
        assertEquals(true, effects.flags["no_new_joists"])
        assertEquals(true, effects.flags["reuse_existing_joists"])
        assertEquals(true, effects.flags["deck_joist_hangers"])
        assertEquals(2.5, effects.takeoff["deck.post_height_ft"] ?: 0.0, 0.01)
        assertEquals(true, effects.flags["deck_blocks"])
        assertEquals(8.0, effects.takeoff[TakeoffKeys.POST_COUNT] ?: 0.0, 0.01)
        assertEquals(8.0, effects.takeoff["deck.blocks"] ?: 0.0, 0.01)
        assertEquals(true, effects.flags["client_supplies_decking"])
        assertEquals(true, effects.flags["client_supplies_railings"])
        assertEquals(true, effects.flags["contractor_supplies_framing"])
        assertEquals(true, effects.flags["fastener_stainless"])
        assertEquals(true, effects.flags["deck_stairs_new"])
    }

    // ── Fix 2: Reuse/Freestanding Suppression & Reconciliation Contradiction Checks ──

    @Test
    fun fix2_reuseAndFreestandingSuppressNewJoistsAndLedgerWhileKeepingHangers() {
        val effects = AnswerEffects(
            flags = mapOf(
                "no_new_joists" to true,
                "deck_freestanding" to true,
                "no_new_ledger" to true,
                "add_joist_hangers" to true
            )
        )
        val rawWorkflow = ScopeWorkflow(
            projectId = "r7-suppress",
            projectName = "Cedar Redeck",
            brief = ryanDeckBrief,
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FRAMING,
                    name = "Framing",
                    order = 1,
                    items = listOf(
                        task(Phases.FRAMING, "Install new 2x8 deck joists at 16 in OC", "carpenter", 288.0, "sqft"),
                        task(Phases.FRAMING, "Install new ledger board and ledger flashing to house", "carpenter", 24.0, "lf"),
                        task(Phases.FRAMING, "Cut back existing joists and double the front rim", "carpenter", 24.0, "lf"),
                        task(Phases.FRAMING, "Install Simpson joist hangers on existing joists", "carpenter", 38.0, "ea")
                    )
                )
            )
        )

        val cleaned = ScopeGapAnalyzer.apply(rawWorkflow, ryanDeckBrief, effects)
        val descs = cleaned.phases.flatMap { it.items }.map { it.description.lowercase() }

        assertFalse("Must suppress invented 'install new deck joists' task", descs.any { it.contains("install new 2x8 deck joists") })
        assertFalse("Must suppress invented 'install new ledger board' task", descs.any { it.contains("ledger") })
        assertTrue("Must keep cutting back existing joists & doubling front rim", descs.any { it.contains("cut back existing joists") })
        assertTrue("Must keep installing joist hangers", descs.any { it.contains("joist hanger") })
    }

    @Test
    fun fix2_reconciliationFlagsContradictions() {
        val effects = AnswerEffects(
            flags = mapOf(
                "no_new_joists" to true,
                "add_joist_hangers" to true,
                "client_supplies_decking" to true
            )
        )
        val supplyCtx = SupplyContext.from(ryanDeckBrief, effects)
        val conflictingLines = listOf(
            EstimateLineEntity(
                id = "l1",
                estimateId = "e1",
                phase = Phases.FRAMING,
                trade = "carpenter",
                description = "2x8x12 PT Deck Joists",
                qty = 19.0,
                unit = "ea",
                materialUnitCost = 22.50,
                materialTotal = 427.50,
                source = LineSource.MODEL
            ),
            EstimateLineEntity(
                id = "l2",
                estimateId = "e1",
                phase = Phases.FRAMING,
                trade = "carpenter",
                description = "5/4x6x12 Cedar Decking Boards",
                qty = 50.0,
                unit = "ea",
                materialUnitCost = 28.00,
                materialTotal = 1400.00,
                source = LineSource.MODEL
            )
        )

        val (warnings, _) = PhaseBreakdownEngine.reconcileWarningsAndGaps(
            activePhases = listOf(WorkflowPhase(Phases.FRAMING, "Framing", 1, items = emptyList())),
            lines = conflictingLines,
            llmTakeoffResult = LlmTakeoffEngine.TakeoffResult(emptyMap(), succeeded = true, droppedConsumableCount = 0),
            session = null,
            brief = ryanDeckBrief,
            answerEffects = effects,
            supplyContext = supplyCtx
        )

        assertTrue("Must warn when no-new-joists contradicts priced joist line", warnings.any { it.contains("no new joists", ignoreCase = true) })
        assertTrue("Must warn when customer-supplied decking contradicts priced cedar line", warnings.any { it.contains("customer supplies decking", ignoreCase = true) })
        assertTrue("Must warn when hangers stated in scope/answers but missing from material lines", warnings.any { it.contains("joist hangers", ignoreCase = true) })
    }

    // ── Fix 3: Granular Customer-Supplied Decking & Railings + Negative Tests ──

    @Test
    fun fix3_customerSuppliedCedarDeckingAndRailingsZeroPrimariesOnly() {
        val effects = AnswerEffects(
            flags = mapOf(
                "client_supplies_decking" to true,
                "client_supplies_railings" to true,
                "contractor_supplies_framing" to true
            )
        )
        val ctx = SupplyContext.from(ryanDeckBrief, effects)

        assertTrue("Customer must supply DECKING_RAILING", ctx.supplies(SupplyContext.Category.DECKING_RAILING))
        assertFalse("Customer must NOT supply FRAMING", ctx.supplies(SupplyContext.Category.FRAMING))

        // Primaries that MUST be zeroed ($0 Customer supplied)
        assertTrue("Cedar decking boards must be customer-supplied", ctx.suppliesLine("5/4x6 Cedar Decking Boards"))
        assertTrue("Cedar top/bottom railing must be customer-supplied", ctx.suppliesLine("Cedar Railing Top and Bottom Rail"))
        assertTrue("Deck balusters must be customer-supplied", ctx.suppliesLine("Cedar Balusters"))
        assertTrue("Railing posts must be customer-supplied", ctx.suppliesLine("Cedar Railing Posts"))

        // Structural framing, support posts, and deck hardware MUST remain contractor-billed
        assertFalse("4x4 support posts must stay billed", ctx.suppliesLine("4x4x8 Pressure-Treated Support Post"))
        assertFalse("Concrete deck blocks must stay billed", ctx.suppliesLine("Concrete Deck Block 10 in. x 10 in. x 8 in."))
        assertFalse("Joist hangers must stay billed", ctx.suppliesLine("Simpson Strong-Tie 2x8 Joist Hanger"))
        assertFalse("316 stainless deck screws must stay billed", ctx.suppliesLine("316 Stainless Steel Deck Screws (350-ct box)"))
        assertFalse("5-inch structural lags must stay billed", ctx.suppliesLine("5/16 in. x 5 in. Exterior Structural Wood Screws"))
        assertFalse("2x8 front rim lumber must stay billed", ctx.suppliesLine("2x8x12 Pressure-Treated Framing / Rim Lumber"))
        assertFalse("Stair stringer lumber must stay billed", ctx.suppliesLine("2x12x12 Pressure-Treated Stair Stringer Lumber"))
    }

    @Test
    fun fix3_negative_customerDeckingDoesNotZeroPostsFramingFasteners_andContractorDeckingStillBilled() {
        // Negative 1: Brief with customer-supplied cedar decking + contractor-supplied framing
        val mixedBrief = "Re-deck 24x12 deck with customer-supplied cedar decking and railings. Contractor supplies 4x4 posts, deck blocks, hangers, and stainless screws."
        val mixedCtx = SupplyContext.from(mixedBrief, AnswerEffects())
        assertTrue(mixedCtx.suppliesLine("Cedar Deck Boards"))
        assertFalse(mixedCtx.suppliesLine("4x4x8 Pressure-Treated Post"))
        assertFalse(mixedCtx.suppliesLine("2x8x12 Pressure-Treated Framing / Rim Lumber"))
        assertFalse(mixedCtx.suppliesLine("316 Stainless Steel Deck Screws (350-ct box)"))

        // Negative 2: Contractor supplies ALL decking & railings -> NOTHING is zeroed
        val contractorBrief = "Re-deck 24x12 deck. Contractor supplies all cedar decking, railings, framing, posts, and stainless fasteners."
        val contractorEffects = AnswerEffects(
            flags = mapOf(
                "contractor_supplies_decking" to true,
                "contractor_supplies_railings" to true,
                "contractor_supplies_framing" to true
            )
        )
        val contractorCtx = SupplyContext.from(contractorBrief, contractorEffects)
        assertFalse("Contractor-supplied cedar decking must remain billed", contractorCtx.suppliesLine("5/4x6 Cedar Decking Boards"))
        assertFalse("Contractor-supplied cedar railings must remain billed", contractorCtx.suppliesLine("Cedar Railing Kit"))
        assertFalse("Contractor-supplied 4x4 posts must remain billed", contractorCtx.suppliesLine("4x4x8 Pressure-Treated Post"))
    }

    // ── Fix 4: Deterministic Deck Takeoff (Hangers, Posts, Blocks, Lags, Stainless Screws, Stairs) ──

    @Test
    fun fix4_joistHangersDerivedFrom24FtAt16InOc_38HangersPlusNails() {
        val activePhases = listOf(
            WorkflowPhase(Phases.FRAMING, "Framing", 1, items = listOf(task(Phases.FRAMING, "Add joist hangers", "carpenter")))
        )

        // Case A: Explicit rim length (24 ft) and 16 in OC -> 19 joists -> 38 hangers, NO orientation warning
        val confirmedEffects = AnswerEffects(
            flags = mapOf("add_joist_hangers" to true),
            takeoff = mapOf("deck.rim_length_ft" to 24.0, "deck.joist_spacing_in" to 16.0)
        )
        val confirmed = DeckTakeoff.compute(ryanDeckBrief, activePhases, confirmedEffects)
        val hangerLineA = confirmed.lines.firstOrNull { it.description.contains("Joist Hanger", ignoreCase = true) }
        val nailLineA = confirmed.lines.firstOrNull { it.description.contains("Joist Hanger Nails", ignoreCase = true) }
        assertNotNull("Must generate joist hanger line", hangerLineA)
        assertNotNull("Must generate hanger nails line", nailLineA)
        assertEquals(38.0, hangerLineA!!.qty, 0.01)
        assertTrue("Must NOT emit orientation warning when rim length is explicitly known", confirmed.warnings.none { it.contains("orientation", ignoreCase = true) })

        // Case B: Unconfirmed orientation (only "24x12" in brief, no explicit JOIST_COUNT or rim_length_ft) -> 38 provisional hangers + orientation warning
        val unconfirmedEffects = AnswerEffects(flags = mapOf("add_joist_hangers" to true))
        val unconfirmed = DeckTakeoff.compute(ryanDeckBrief, activePhases, unconfirmedEffects)
        val hangerLineB = unconfirmed.lines.firstOrNull { it.description.contains("Joist Hanger", ignoreCase = true) }
        assertNotNull(hangerLineB)
        assertEquals(38.0, hangerLineB!!.qty, 0.01)
        assertTrue("Must emit orientation warning when joist count/orientation is not confirmed", unconfirmed.warnings.any { it.contains("orientation", ignoreCase = true) })

        // Case C: Explicit JOIST_COUNT overrides dimension derivation
        val explicitCountEffects = AnswerEffects(
            flags = mapOf("add_joist_hangers" to true),
            takeoff = mapOf("deck.joist_count" to 15.0)
        )
        val explicitCount = DeckTakeoff.compute(ryanDeckBrief, activePhases, explicitCountEffects)
        val hangerLineC = explicitCount.lines.first { it.description.contains("Joist Hanger", ignoreCase = true) }
        assertEquals(30.0, hangerLineC.qty, 0.01)
        assertTrue(explicitCount.warnings.none { it.contains("orientation", ignoreCase = true) })
    }

    @Test
    fun fix4_postsBlocksLagsStainlessFastenersAndStairsTakeoff() = runBlocking {
        val framingPhase = WorkflowPhase(
            id = Phases.FRAMING,
            name = "Framing",
            order = 1,
            items = listOf(
                task(Phases.FRAMING, "Install 8 new 4x4 support posts on concrete deck blocks", "carpenter", 8.0, "ea"),
                task(Phases.FRAMING, "Cut back joists, double front rim, add blocking and joist hangers", "carpenter", 24.0, "lf"),
                task(Phases.FRAMING, "Install customer-supplied cedar decking and railings with stainless screws", "carpenter", 288.0, "sqft"),
                task(Phases.FRAMING, "Build new set of deck stairs", "carpenter", 1.0, "ea")
            )
        )
        val scope = ScopeWorkflow(
            projectId = "r7-takeoff",
            projectName = "Deck Takeoff",
            brief = ryanDeckBrief,
            phases = listOf(framingPhase)
        )

        // Condition 3A: Short posts under 3 ft stated -> 8 short posts cut from 4 purchased 8-ft 4x4 posts
        val shortPostEffects = AnswerEffects(
            flags = mapOf(
                "no_new_joists" to true,
                "deck_freestanding" to true,
                "deck_joist_hangers" to true,
                "deck_blocks" to true,
                "client_supplies_decking" to true,
                "client_supplies_railings" to true,
                "contractor_supplies_framing" to true,
                "fastener_stainless" to true,
                "deck_stairs_new" to true
            ),
            takeoff = mapOf(
                TakeoffKeys.POST_COUNT to 8.0,
                "deck.post_height_ft" to 2.5,
                "deck.blocks" to 8.0,
                "deck.rim_length_ft" to 24.0,
                "deck.joist_spacing_in" to 16.0
            )
        )

        val resultShort = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "r7-takeoff",
            estimateId = "est-r7-short",
            scope = scope,
            costBookDao = SeededCostBookDao(),
            answerEffects = shortPostEffects,
            durationDays = 10.0
        )

        val postLineShort = resultShort.lines.firstOrNull { (it.description.contains("4 in. x 4 in.", ignoreCase = true) || it.description.contains("4x4", ignoreCase = true)) && it.description.contains("Post", ignoreCase = true) }
        val blockLine = resultShort.lines.firstOrNull { it.description.contains("Deck Block", ignoreCase = true) }
        val lagLine = resultShort.lines.firstOrNull { it.description.contains("Structural Wood Screws", ignoreCase = true) }
        val stainlessLine = resultShort.lines.firstOrNull { it.description.contains("Stainless Steel Deck Screws", ignoreCase = true) }
        val stairLine = resultShort.lines.firstOrNull { it.description.contains("stair", ignoreCase = true) }
        val genericFramingLine = resultShort.lines.firstOrNull { it.description.equals("Framing materials & lumber", ignoreCase = true) }

        assertNotNull("Must include 4x4 PT post line", postLineShort)
        assertEquals("8 short posts under 3 ft -> 4 purchased 8-ft posts", 4.0, postLineShort!!.qty, 0.01)
        assertNotNull("Must include concrete deck blocks", blockLine)
        assertEquals(8.0, blockLine!!.qty, 0.01)
        assertNotNull("Must include 5-inch structural lags", lagLine)
        assertTrue("5-inch lags must not be capped to $35", lagLine!!.materialUnitCost > 35.0)
        assertNotNull("Must include 316 stainless deck screws", stainlessLine)
        assertTrue("Stainless screws must not be capped to $35", stainlessLine!!.materialUnitCost > 35.0)
        assertTrue("Stainless screw placeholder seed must remain visibly unverified", stainlessLine.priceUnverified)
        assertNotNull("Must include stair materials line", stairLine)
        assertTrue("Stair allowance must not be capped to $75", stairLine!!.materialTotal > 75.0)
        assertEquals("Must NOT emit duplicate generic 'Framing materials & lumber'", null, genericFramingLine)

        // Condition 3B: Standard posts WITHOUT short height stated -> bills full 8 posts directly
        val fullPostEffects = shortPostEffects.copy(
            takeoff = shortPostEffects.takeoff - "deck.post_height_ft"
        )
        val fullTakeoff = DeckTakeoff.compute(ryanDeckBrief, listOf(framingPhase), fullPostEffects)
        val postLineFull = fullTakeoff.lines.first { (it.description.contains("4 in. x 4 in.", ignoreCase = true) || it.description.contains("4x4", ignoreCase = true)) && it.description.contains("Post", ignoreCase = true) }
        assertEquals("Without short height/cutting stated, must bill full answered post count (8)", 8.0, postLineFull.qty, 0.01)
    }

    // ── Acceptance Tests ──────────────────────────────────────────────────────

    @Test
    fun acceptance_ryan24x12CedarRedeckGroundTruthFixture() = runBlocking {
        // Ryan's exact ground-truth re-deck job:
        // 24x12 existing deck, freestanding (old ledger reused as rim), no new joists, 19 joists @ 16" OC -> 38 hangers,
        // 8 short posts (<3 ft) cut from 4x 8-ft 4x4 PT posts on 8 deck blocks + 5" lags,
        // double front rim + blocking, customer-supplied cedar decking & railings ($0),
        // 316 stainless deck screws (uncapped & visibly unverified), new stairs, 10 days (80 hrs).
        val questions = ScopeGenerator.buildDeterministicGaps(ryanDeckBrief, emptyList(), TakeoffInputs(emptyMap()))
        val answers = mapOf(
            "q_deck_attachment" to Answer("custom", "Freestanding (no ledger board; old ledger reused as rim)"),
            "q_deck_framing" to Answer("custom", "No new deck joists. Just adding joist hangers, doubling front rim, and blocking"),
            "q_deck_posts" to Answer("custom", "8 posts under 3 ft on 8 deck blocks"),
            "q_deck_supply" to Answer("deck_sup_mixed"),
            "q_deck_fasteners" to Answer("fast_stainless"),
            "q_deck_stairs" to Answer("stairs_new")
        )
        val baseEffects = QuestionEngine.apply(questions, answers)
        val effects = baseEffects.copy(
            takeoff = baseEffects.takeoff + mapOf(
                "deck.rim_length_ft" to 24.0,
                "deck.joist_spacing_in" to 16.0
            )
        )

        val rawScope = ScopeWorkflow(
            projectId = "ryan-deck-gt",
            projectName = "24x12 Cedar Redeck",
            brief = ryanDeckBrief,
            phases = listOf(
                WorkflowPhase(
                    id = Phases.DEMO,
                    name = "Demo",
                    order = 1,
                    items = listOf(
                        task(Phases.DEMO, "Remove old deck boards and railing on 24x12 deck", "demo", 288.0, "sqft")
                    )
                ),
                WorkflowPhase(
                    id = Phases.FRAMING,
                    name = "Framing",
                    order = 2,
                    items = listOf(
                        // Invented LLM items that Round Seven must suppress:
                        task(Phases.FRAMING, "Install new 2x8 deck joists at 16 in OC", "carpenter", 288.0, "sqft"),
                        task(Phases.FRAMING, "Install new ledger board and flashing", "carpenter", 24.0, "lf"),
                        // Real ground-truth tasks:
                        task(Phases.FRAMING, "Jack up existing deck and raise 2 inches to door threshold", "carpenter", 1.0, "ea"),
                        task(Phases.FRAMING, "Install 8 new 4x4 support posts on concrete deck blocks", "carpenter", 8.0, "ea"),
                        task(Phases.FRAMING, "Cut back joists, double front rim, add blocking and joist hangers", "carpenter", 24.0, "lf"),
                        task(Phases.FRAMING, "Install customer-supplied cedar decking boards", "carpenter", 288.0, "sqft"),
                        task(Phases.FRAMING, "Install customer-supplied cedar railings", "carpenter", 48.0, "lf"),
                        task(Phases.FRAMING, "Build new set of deck stairs", "carpenter", 1.0, "ea")
                    )
                )
            )
        )

        val cleanedScope = ScopeGapAnalyzer.apply(rawScope, ryanDeckBrief, effects)
        val result = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "ryan-deck-gt",
            estimateId = "est-ryan-deck-gt",
            scope = cleanedScope,
            costBookDao = SeededCostBookDao(),
            answerEffects = effects,
            durationDays = 10.0
        )

        val laborLines = result.lines.filter { it.unit.equals("HRS", ignoreCase = true) }
        val materialLines = result.lines.filter { !it.unit.equals("HRS", ignoreCase = true) }

        // 1. Labour hours = 80 hrs (10 days), carpentry-heavy ($67.50/hr framing + $55/hr demo)
        val totalHours = laborLines.sumOf { it.qty }
        assertEquals(80.0, totalHours, 0.1)
        val framingLabor = laborLines.first { it.phase == Phases.FRAMING }
        assertEquals(67.50, framingLabor.laborUnitCost, 0.01)

        // 2. Default 15% materials markup present
        val pres = EstimateMath.present(result.lines, result.fees, DisplayMode.PHASE_SUMMARY, hideMarkup = true)
        val expectedMarkup = Money.round(pres.totals.materials * 0.15)
        assertEquals("Default markup must be 15% of materials only", expectedMarkup, pres.markupAmount, 0.01)

        // 3. No priced new joists or ledger board
        assertFalse(
            "Must NOT price new deck joists",
            materialLines.any { it.description.contains("joist", ignoreCase = true) && !it.description.contains("hanger", ignoreCase = true) && it.materialTotal > 0.0 }
        )
        assertFalse(
            "Must NOT price a new ledger board",
            materialLines.any { it.description.contains("ledger", ignoreCase = true) && it.materialTotal > 0.0 }
        )

        // 4. Customer-supplied cedar decking & railings are $0 (if emitted)
        val cedarLines = materialLines.filter { it.description.contains("cedar", ignoreCase = true) }
        assertTrue("Any cedar decking/railing line must be $0 customer supplied", cedarLines.all { it.materialTotal == 0.0 })

        // 5. Required contractor-supplied takeoff lines present with exact quantities
        val hangers = materialLines.firstOrNull { it.description.contains("Joist Hanger", ignoreCase = true) && !it.description.contains("nail", ignoreCase = true) }
        val hangerNails = materialLines.firstOrNull { it.description.contains("Joist Hanger Nails", ignoreCase = true) }
        val posts = materialLines.firstOrNull { (it.description.contains("4 in. x 4 in.", ignoreCase = true) || it.description.contains("4x4", ignoreCase = true)) && it.description.contains("Post", ignoreCase = true) }
        val blocks = materialLines.firstOrNull { it.description.contains("Deck Block", ignoreCase = true) }
        val lags = materialLines.firstOrNull { it.description.contains("Structural Wood Screws", ignoreCase = true) }
        val rim = materialLines.firstOrNull { it.description.contains("2x8", ignoreCase = true) && it.description.contains("Rim", ignoreCase = true) }
        val stainless = materialLines.firstOrNull { it.description.contains("Stainless Steel Deck Screws", ignoreCase = true) }
        val stairs = materialLines.firstOrNull { it.description.contains("stair", ignoreCase = true) }

        assertNotNull("38 joist hangers required", hangers)
        assertEquals(38.0, hangers!!.qty, 0.01)
        assertNotNull("Joist hanger nails required", hangerNails)
        assertNotNull("4x 8-ft 4x4 PT posts required", posts)
        assertEquals(4.0, posts!!.qty, 0.01)
        assertNotNull("8 concrete deck blocks required", blocks)
        assertEquals(8.0, blocks!!.qty, 0.01)
        assertNotNull("5-inch structural lags required", lags)
        assertNotNull("2x8 front rim / blocking lumber required", rim)
        assertTrue("2x8 rim placeholder seed must remain visibly unverified", rim!!.priceUnverified)
        assertNotNull("316 stainless deck screws required", stainless)
        assertTrue("Stainless screws must be uncapped (> $35/box)", stainless!!.materialUnitCost > 35.0)
        assertTrue("Stainless screws placeholder seed must remain visibly unverified", stainless.priceUnverified)
        assertNotNull("Stair materials required", stairs)

        // 6. No duplicate generic "Framing materials & lumber"
        assertFalse(
            "Must NOT include duplicate generic 'Framing materials & lumber'",
            materialLines.any { it.description.equals("Framing materials & lumber", ignoreCase = true) }
        )

        // 7. Totals in realistic range (labour ~$5,000-$5,400, materials ~$1,000-$1,800)
        val totalLabor = laborLines.sumOf { it.laborTotal }
        val totalMaterials = materialLines.sumOf { it.materialTotal }
        assertTrue("Labour total ($totalLabor) should be carpentry-heavy around $4,800-$5,500", totalLabor in 4800.0..5500.0)
        assertTrue("Materials total ($totalMaterials) should be realistic ($700-$2,000)", totalMaterials in 700.0..2000.0)
    }

    @Test
    fun acceptance_priorShowerFixtureUnchanged() = runBlocking {
        val showerBrief =
            "Remove and replace customer-supplied corner shower stall. Reuse mixing valve and supply lines. " +
                "Move drain if necessary. Patch drywall around corner shower stall. Paint affected walls."
        val scope = ScopeWorkflow(
            projectId = "r7-shower-check",
            projectName = "Corner Shower Replacement",
            brief = showerBrief,
            phases = listOf(
                WorkflowPhase(
                    id = Phases.PLUMBING,
                    name = "Plumbing",
                    order = 1,
                    items = listOf(
                        task(Phases.PLUMBING, "Install new shower pan/base as per manufacturer specifications", "plumber", 1.0, "ea"),
                        task(Phases.PLUMBING, "Move shower drain connection as necessary to align with new shower pan/base", "plumber", 1.0, "ea")
                    )
                ),
                WorkflowPhase(
                    id = "general_labor",
                    name = "General Labor",
                    order = 2,
                    items = listOf(
                        task("general_labor", "Install new corner shower stall enclosure components, ensuring proper leveling and alignment", "labor", 1.0, "ea")
                    )
                ),
                WorkflowPhase(
                    id = Phases.DRYWALL,
                    name = "Drywall",
                    order = 3,
                    items = listOf(
                        task(Phases.DRYWALL, "Patch drywall around the area where the shower stall was removed", "drywall", 8.0, "sqft")
                    )
                ),
                WorkflowPhase(
                    id = Phases.PAINT,
                    name = "Paint",
                    order = 4,
                    items = listOf(
                        task(Phases.PAINT, "Apply finish coat of paint to all patched and repaired wall surfaces", "painter", 80.0, "sqft")
                    )
                )
            )
        )

        val result = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "r7-shower-check",
            estimateId = "est-r7-shower",
            scope = scope,
            costBookDao = SeededCostBookDao(),
            durationDays = 5.0
        )

        val laborByPhase = result.lines.filter { it.unit.equals("HRS", ignoreCase = true) }.associateBy { it.phase }
        assertEquals(75.0, laborByPhase[Phases.PLUMBING]!!.laborUnitCost, 0.01)
        assertEquals(67.50, laborByPhase["general_labor"]!!.laborUnitCost, 0.01)
        assertEquals(55.0, laborByPhase[Phases.DRYWALL]!!.laborUnitCost, 0.01)
        assertEquals(55.0, laborByPhase[Phases.PAINT]!!.laborUnitCost, 0.01)

        // Customer-supplied shower pan/enclosure stays $0
        val showerPrimaryLines = result.lines.filter {
            !it.unit.equals("HRS", ignoreCase = true) &&
                (it.description.contains("shower pan", ignoreCase = true) || it.description.contains("shower stall", ignoreCase = true) || it.description.contains("enclosure", ignoreCase = true))
        }
        assertTrue("Customer-supplied shower pan/enclosure must remain $0", showerPrimaryLines.all { it.materialTotal == 0.0 })

        // Default 15% materials markup unchanged
        val pres = EstimateMath.present(result.lines, result.fees, DisplayMode.PHASE_SUMMARY, hideMarkup = true)
        val expectedMarkup = Money.round(pres.totals.materials * 0.15)
        assertEquals("Default markup must be 15% of materials only", expectedMarkup, pres.markupAmount, 0.01)
    }
}
