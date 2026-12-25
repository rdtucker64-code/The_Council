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
 * Round Eight regression suite covering all 6 fixes from docs/ESTIMATOR_ROUND_EIGHT_SPEC.md:
 *  - Fix 1: Deck height above grade & rim/blocking questions + binding custom answers + guaranteed 2x8 rim lumber
 *  - Fix 2: Named stair lumber (e.g. 3 x 2x12x8 PT stringers + tread boards) when height/steps known; flagged allowance only when unknown
 *  - Fix 3: Deck labour distribution sanity (general rules, decking/railings largest, demo < 29.71 hrs, reframing > demo, cleanup small) & chronological phase order
 *  - Fix 4: Markup display never leaks as standalone "Other / Markup" section in customer presentation; markup included once in phase labour
 *  - Fix 5: Shower drain model-estimate guard (no stacked $150 drain assemblies; normalized material-only + unverified/warning) & no deck-question contamination on shower jobs
 *  - Fix 6: Deterministic exterior wall framing takeoff from perimeter/height/spacing/sheathing, respecting KD bottom plate, header exclusion, and exterior-only constraints
 */
class EstimatorRoundEightRegressionTest {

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

    private val ryanWallBrief =
        "Frame, sheath, and stand exterior walls only on a 28x32 house. 9 ft 2x6 walls at 16 in OC, OSB sheathing, " +
            "double top plate, KD bottom plate, no PT sill. Header material excluded. 4 days."

    private val showerBrief =
        "Remove and replace customer-supplied corner shower stall. Reuse mixing valve and supply lines. " +
            "Move drain if necessary. Patch drywall around corner shower stall. Paint affected walls."

    // ── Fix 1: Deck Height & Rim/Blocking Questions + Guaranteed 2x8 Rim Lumber ──

    @Test
    fun fix1_existingDeckAsksHeightAndRimQuestions_andBindsCustomAnswers() {
        val gaps = ScopeGenerator.buildDeterministicGaps(ryanDeckBrief, emptyList(), TakeoffInputs(emptyMap()))
        val ids = gaps.map { it.id }.toSet()

        assertTrue("Must ask finished deck height above grade", "q_deck_height" in ids)
        assertTrue("Must ask deck framing & rim joist scope", "q_deck_framing" in ids)

        val heightQ = gaps.first { it.id == "q_deck_height" }
        assertTrue("q_deck_height must ask height above grade/stair rise, not threshold", heightQ.prompt.contains("above grade", ignoreCase = true))
        assertFalse("q_deck_height must NOT ask height relative to threshold", heightQ.prompt.contains("threshold", ignoreCase = true))

        val framingQ = gaps.first { it.id == "q_deck_framing" }
        assertTrue(
            "q_deck_framing must offer contractor-language reuse/repair/replace options",
            framingQ.options.any { it.label.contains("reuse", ignoreCase = true) && it.label.contains("repair", ignoreCase = true) } &&
                framingQ.options.any { it.label.contains("replace", ignoreCase = true) }
        )
        assertFalse(
            "q_deck_framing must NOT hardcode fixture-derived 'double front rim' option",
            framingQ.options.any { it.label.contains("double front rim", ignoreCase = true) }
        )

        // ScopeGapAnalyzer must preserve q_deck_height even when brief states "raise it 2 inches to the door threshold"
        val wf = ScopeWorkflow(
            projectId = "r8-h",
            projectName = "Deck Height",
            brief = ryanDeckBrief,
            phases = listOf(WorkflowPhase(Phases.FRAMING, "Framing", 1, items = listOf(task(Phases.FRAMING, "Add joist hangers", "carpenter")))),
            gaps = gaps
        )
        val analyzed = ScopeGapAnalyzer.apply(wf, ryanDeckBrief)
        assertTrue("ScopeGapAnalyzer must NOT suppress q_deck_height", analyzed.gaps.any { it.id == "q_deck_height" })

        // Binding custom answers
        val effects = QuestionEngine.apply(
            gaps,
            mapOf(
                "q_deck_height" to Answer("custom", "28 inches, 4 ft wide stairs"),
                "q_deck_framing" to Answer("custom", "Reuse old ledger as rim, double front rim with new 2x8 and blocking, no new joists")
            )
        )
        assertEquals(28.0 / 12.0, effects.takeoff["deck.height_ft"] ?: 0.0, 0.05)
        assertEquals(4.0, effects.takeoff["deck.stair_width_ft"] ?: 0.0, 0.01)
        assertEquals(true, effects.flags["deck_short_posts"])
        assertEquals(true, effects.flags["deck_rim_double"])
        assertEquals(true, effects.flags["deck_blocking"])
        assertEquals(true, effects.flags["no_new_joists"])
        assertEquals(true, effects.flags["no_new_ledger"])
    }

    @Test
    fun fix1_rimDoublingAndBlockingPricedEvenWhenScopeTextOmitsIt() = runBlocking {
        // Scope task text omits mentioning rim doubling/blocking, but clarifying answers state it
        val briefWithoutRim = "Remove old deck boards and railing on an existing 24x12 deck. Install new posts and customer-supplied cedar decking and railings."
        val questions = ScopeGenerator.buildDeterministicGaps(briefWithoutRim, emptyList(), TakeoffInputs(emptyMap()))
        val effects = QuestionEngine.apply(
            questions,
            mapOf(
                "q_deck_attachment" to Answer("deck_freestanding"),
                "q_deck_framing" to Answer("custom", "Reuse joists; reuse old ledger as rim, double front rim with new 2x8 & add blocking"),
                "q_deck_posts" to Answer("custom", "8 posts under 3 ft on 8 deck blocks"),
                "q_deck_supply" to Answer("deck_sup_mixed"),
                "q_deck_fasteners" to Answer("fast_stainless")
            )
        )
        val scope = ScopeWorkflow(
            projectId = "r8-rim",
            projectName = "Rim Guarantee",
            brief = briefWithoutRim,
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FRAMING,
                    name = "Structural Reframing",
                    order = 1,
                    items = listOf(
                        task(Phases.FRAMING, "Install 8 new 4x4 support posts on deck blocks", "carpenter", 8.0, "ea"),
                        task(Phases.FRAMING, "Install joist hangers on existing joists", "carpenter", 38.0, "ea")
                    )
                )
            )
        )

        val result = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "r8-rim",
            estimateId = "est-r8-rim",
            scope = scope,
            costBookDao = SeededCostBookDao(),
            answerEffects = effects,
            durationDays = 5.0
        )

        val mats = result.lines.filter { !it.unit.equals("HRS", ignoreCase = true) }
        val rimLine = mats.firstOrNull { it.description.contains("2x8", ignoreCase = true) && it.description.contains("Rim", ignoreCase = true) }
        val postLine = mats.firstOrNull { it.description.contains("4 in. x 4 in.", ignoreCase = true) && it.description.contains("Post", ignoreCase = true) }
        val genericFraming = mats.firstOrNull { it.description.equals("Framing materials & lumber", ignoreCase = true) }

        assertNotNull("Named 2x8 rim/blocking lumber must be priced even if scope text omitted it", rimLine)
        assertTrue("2x8 rim/blocking must have qty >= 4 boards (2 rim + 2 blocking) and total > $0", rimLine!!.qty >= 4.0 && rimLine.materialTotal > 0.0)
        assertTrue("2x8 rim placeholder seed must remain visibly unverified", rimLine.priceUnverified)
        assertNotNull("4x4 support posts must remain separate and NOT collapse with 2x8 rim", postLine)
        assertEquals("Must NOT emit duplicate generic 'Framing materials & lumber'", null, genericFraming)
    }

    // ── Fix 2: Named Stair Lumber When Dimensions Known; Allowance Only When Unknown ──

    @Test
    fun fix2_stairsNamedAsLumberWhenHeightOrStepsKnown_andAllowanceOnlyWhenUnknown() = runBlocking {
        val framingPhase = WorkflowPhase(
            id = Phases.FRAMING,
            name = "Framing",
            order = 1,
            items = listOf(task(Phases.FRAMING, "Build new set of deck stairs", "carpenter", 1.0, "ea"))
        )
        val scope = ScopeWorkflow("r8-stairs", "Deck Stairs", ryanDeckBrief, listOf(framingPhase))

        // Case A: Finished height known (~2 ft -> 3 steps, 4 ft wide) -> named 3 x 2x12x8 PT stringers + tread boards, NO vague allowance
        val knownEffects = AnswerEffects(
            flags = mapOf("deck_stairs_new" to true, "contractor_supplies_stairs" to true),
            takeoff = mapOf("deck.height_ft" to 2.0, "deck.stair_width_ft" to 4.0)
        )
        val resKnown = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "r8-stairs",
            estimateId = "est-r8-stairs-known",
            scope = scope,
            costBookDao = SeededCostBookDao(),
            answerEffects = knownEffects,
            durationDays = 2.0
        )
        val matsKnown = resKnown.lines.filter { !it.unit.equals("HRS", ignoreCase = true) }
        val stringerLine = matsKnown.firstOrNull { it.description.contains("2x12x8", ignoreCase = true) && it.description.contains("Stringer", ignoreCase = true) }
        val treadLine = matsKnown.firstOrNull { it.description.contains("Tread", ignoreCase = true) }
        val allowanceLine = matsKnown.firstOrNull { it.description.contains("allowance", ignoreCase = true) }

        assertNotNull("Must emit named 2x12x8 PT stair stringer lumber when deck height is known", stringerLine)
        assertEquals("Ryan-scale 4 ft wide stairs -> 3 stringers", 3.0, stringerLine!!.qty, 0.01)
        assertTrue("2x12x8 stringer placeholder seed must remain visibly unverified", stringerLine.priceUnverified)
        assertNotNull("Must emit named stair tread boards", treadLine)
        assertTrue("Stair tread placeholder seed must remain visibly unverified", treadLine!!.priceUnverified)
        assertEquals("Must NOT emit vague stair allowance when height/rise is known", null, allowanceLine)

        // Case B: Height & steps truly unknown -> flagged allowance with stated basis, NOT capped by $75 generic cap
        val unknownEffects = AnswerEffects(flags = mapOf("deck_stairs_new" to true, "contractor_supplies_stairs" to true))
        val resUnknown = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "r8-stairs",
            estimateId = "est-r8-stairs-unknown",
            scope = scope,
            costBookDao = SeededCostBookDao(),
            answerEffects = unknownEffects,
            durationDays = 2.0
        )
        val matsUnknown = resUnknown.lines.filter { !it.unit.equals("HRS", ignoreCase = true) }
        val fallbackAllowance = matsUnknown.firstOrNull { it.description.contains("stair", ignoreCase = true) && it.description.contains("allowance", ignoreCase = true) }
        assertNotNull("Must emit flagged stair allowance when height & steps are unknown", fallbackAllowance)
        assertTrue("Stair allowance must NOT be capped to $75", fallbackAllowance!!.materialTotal > 75.0)
        assertTrue("Must emit warning explaining missing stair dimensions", resUnknown.warnings.any { it.contains("stair", ignoreCase = true) })
    }

    // ── Fix 3: Deck Labour Distribution & Chronological Phase Order ──

    @Test
    fun fix3_deckLabourDistributionMatchesWorkScope_andChronologicalPhaseOrder() = runBlocking {
        // Deliberately supply LLM-style semantic phase IDs in scrambled order (Cleanup FIRST!)
        val scrambledScope = ScopeWorkflow(
            projectId = "r8-labor",
            projectName = "24x12 Cedar Redeck",
            brief = ryanDeckBrief,
            phases = listOf(
                WorkflowPhase(
                    id = "final_cleanup",
                    name = "Final Cleanup",
                    order = 1,
                    items = listOf(
                        task("final_cleanup", "Final job site cleanup and magnetic nail sweep", "labor", 1.0, "lot")
                    )
                ),
                WorkflowPhase(
                    id = "decking_and_railings",
                    name = "Decking and Railings",
                    order = 2,
                    items = listOf(
                        task("decking_and_railings", "Install customer-supplied cedar decking boards", "carpenter", 288.0, "sqft"),
                        task("decking_and_railings", "Install customer-supplied cedar railings and balusters", "carpenter", 48.0, "lf"),
                        task("decking_and_railings", "Build new set of deck stairs", "carpenter", 1.0, "ea")
                    )
                ),
                WorkflowPhase(
                    id = "structural_reframing",
                    name = "Structural Reframing",
                    order = 3,
                    items = listOf(
                        task("structural_reframing", "Jack up existing deck and raise 2 inches to door threshold", "carpenter", 1.0, "ea"),
                        task("structural_reframing", "Install 8 new 4x4 support posts on concrete deck blocks", "carpenter", 8.0, "ea"),
                        task("structural_reframing", "Cut back joists, double front rim, and add blocking", "carpenter", 24.0, "lf"),
                        task("structural_reframing", "Install 38 joist hangers on existing joists", "carpenter", 38.0, "ea")
                    )
                ),
                WorkflowPhase(
                    id = "deck_demolition",
                    name = "Deck Demolition",
                    order = 4,
                    items = listOf(
                        task("deck_demolition", "Remove old deck boards and railing on 24x12 deck", "demo", 288.0, "sqft")
                    )
                )
            )
        )

        val result = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "r8-labor",
            estimateId = "est-r8-labor",
            scope = scrambledScope,
            costBookDao = SeededCostBookDao(),
            durationDays = 10.0
        )

        val laborLines = result.lines.filter { it.unit.equals("HRS", ignoreCase = true) }
        assertEquals("Confirmed total hours must stay fixed at 80.0", 80.0, laborLines.sumOf { it.qty }, 0.05)

        // Chronological phase order: Demo -> Structural Reframing -> Decking & Railings -> Cleanup (NEVER Cleanup first!)
        val orderedPhaseIds = laborLines.map { it.phase }
        assertEquals(
            listOf("deck_demolition", "structural_reframing", "decking_and_railings", "final_cleanup"),
            orderedPhaseIds
        )

        val hrsByPhase = laborLines.associate { it.phase to it.qty }
        val demoHrs = hrsByPhase["deck_demolition"]!!
        val reframeHrs = hrsByPhase["structural_reframing"]!!
        val deckingHrs = hrsByPhase["decking_and_railings"]!!
        val cleanupHrs = hrsByPhase["final_cleanup"]!!

        assertTrue("Decking/railings ($deckingHrs hrs) must be the largest phase (>= 32 hrs)", deckingHrs >= 32.0 && deckingHrs >= reframeHrs)
        assertTrue("Demo ($demoHrs hrs) must be materially below 29.71 hrs (< 16 hrs)", demoHrs < 16.0)
        assertTrue("Reframing ($reframeHrs hrs) must exceed demo ($demoHrs hrs) and exceed 18.29 hrs", reframeHrs > demoHrs && reframeHrs > 18.29)
        assertTrue("Cleanup ($cleanupHrs hrs) must be small (<= 6.4 hrs)", cleanupHrs <= 6.4)
    }

    // ── Fix 4: Markup Display Must Not Leak as Standalone Section ──

    @Test
    fun fix4_markupNeverLeaksAsStandaloneSectionOrFeeRowInCustomerPresentation() = runBlocking {
        val scope = ScopeWorkflow(
            projectId = "r8-markup",
            projectName = "Markup Presentation",
            brief = ryanDeckBrief,
            phases = listOf(
                WorkflowPhase(Phases.DEMO, "Demo", 1, items = listOf(task(Phases.DEMO, "Remove old deck boards", "demo", 288.0, "sqft"))),
                WorkflowPhase(Phases.FRAMING, "Framing", 2, items = listOf(task(Phases.FRAMING, "Install 8 posts on deck blocks and add joist hangers", "carpenter", 8.0, "ea")))
            )
        )
        val result = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "r8-markup",
            estimateId = "est-r8-markup",
            scope = scope,
            costBookDao = SeededCostBookDao(),
            durationDays = 5.0
        )

        val summaryPres = EstimateMath.present(result.lines, result.fees, DisplayMode.PHASE_SUMMARY, hideMarkup = true)
        val itemizedPres = EstimateMath.present(result.lines, result.fees, DisplayMode.ITEMIZED, hideMarkup = true)

        assertTrue("Markup must be positive (15% of materials)", summaryPres.markupAmount > 0.0)
        assertEquals("Summary and Itemized totals must be identical", summaryPres.totals.grandTotal, itemizedPres.totals.grandTotal, 0.01)

        // No standalone markup or "Other" section/fee row on customer presentation
        for (pres in listOf(summaryPres, itemizedPres)) {
            assertTrue("No standalone markup fee row in feesAsShown", pres.feesAsShown.none { it.label.contains("markup", ignoreCase = true) })
            assertEquals("No rolled-up hidden 'Other fees' from markup", 0.0, pres.rolledUpHiddenFees, 0.001)
            assertTrue("No standalone Other/Markup phase", pres.phases.none { it.phase.equals("other", ignoreCase = true) || it.label.contains("markup", ignoreCase = true) })
            // Markup included exactly once in phase labour
            val sumPhaseLabor = Money.round(pres.phases.sumOf { it.labor })
            val expectedLaborWithMarkup = Money.round(pres.preMarkupLabor + pres.markupAmount)
            assertEquals("Phase labour sum must include markup exactly once", expectedLaborWithMarkup, sumPhaseLabor, 0.01)
            assertEquals(
                "Grand total must equal materials + phase labour (with markup once)",
                Money.round(pres.totals.materials + sumPhaseLabor),
                pres.totals.grandTotal,
                0.01
            )
        }
    }

    // ── Fix 5: Shower Drain Model-Estimate Guard & No Deck-Question Contamination ──

    @Test
    fun fix5_showerDrainModelEstimatesDoNotStackAt150AndNormalizeToMaterialOnly() = runBlocking {
        // Simulate an LLM session returning TWO $150 drain-assembly model estimates in Plumbing
        val fakeLlmSession = object : LlmSession {
            override suspend fun generate(
                system: String,
                user: String,
                maxTokens: Int,
                temperature: Double,
                imagePath: String?,
                thinking: Boolean
            ): String = """
                TAKEOFF: plumbing | Shower drain assembly | 1 | ea | shower drain assembly | MAJOR | 150.00
                TAKEOFF: plumbing | Drain relocation kit | 1 | lot | drain relocation kit | MAJOR | 150.00
            """.trimIndent()
        }
        val scope = ScopeWorkflow(
            projectId = "r8-drain",
            projectName = "Corner Shower",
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
                )
            )
        )

        val result = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "r8-drain",
            estimateId = "est-r8-drain",
            scope = scope,
            costBookDao = SeededCostBookDao(),
            session = fakeLlmSession,
            answerEffects = AnswerEffects(flags = mapOf("drain_relocate" to true, "keep_valve" to true, "reuse_supply_lines" to true)),
            durationDays = 2.0
        )

        val mats = result.lines.filter { !it.unit.equals("HRS", ignoreCase = true) }
        val drainLines = mats.filter {
            val d = it.description.lowercase()
            (d.contains("drain") || d.contains("p-trap") || d.contains("pvc dwv")) && !d.contains("cement") && !d.contains("primer")
        }
        assertEquals("Stacked $150 drain assemblies must consolidate into ONE drain/DWV line (got mats=${mats.map { "${it.description}=$${it.materialTotal}" }})", 1, drainLines.size)
        assertTrue("Consolidated drain line must be material-only (< $100, not $150 or $300)", drainLines.first().materialTotal < 100.0)
        assertTrue("No plumbing material line may remain inflated at >= $100", mats.none { it.materialTotal >= 100.0 })

        // Customer-supplied shower pan stays $0
        val panLines = mats.filter { it.description.contains("shower pan", ignoreCase = true) }
        assertTrue("Customer-supplied shower pan must remain $0", panLines.all { it.materialTotal == 0.0 })

        // PriceSanity also catches drain relocation & PVC drain >= $100
        assertNotNull(PriceSanity.installedRateWarning("Drain relocation kit", "lot", 150.0))
        assertNotNull(PriceSanity.installedRateWarning("Shower drain assembly", "ea", 150.0))
    }

    @Test
    fun fix5_noDeckQuestionContaminationOnShowerJob_andElectricalGatekeeperPreserved() {
        assertFalse("Shower brief must NOT trigger existing-deck detection", ScopeGenerator.isExistingDeckOrRedeck(showerBrief))
        assertFalse("Shower brief must NOT trigger exterior-wall detection", ExteriorWallTakeoff.isExteriorWallFramingJob(showerBrief))

        val gaps = ScopeGenerator.buildDeterministicGaps(showerBrief, emptyList(), TakeoffInputs(emptyMap()))
        val ids = gaps.map { it.id }.toSet()
        val forbiddenDeckIds = setOf("q_deck_attachment", "q_deck_framing", "q_deck_posts", "q_deck_height", "q_deck_supply", "q_deck_fasteners", "q_deck_stairs", "q_wall_stud_spacing")
        assertTrue("Shower job must have ZERO deck/wall questions, found: ${ids.intersect(forbiddenDeckIds)}", ids.intersect(forbiddenDeckIds).isEmpty())

        // Electrical gatekeeper on a bathroom/shower job must remain allowed
        val explicitTrades = ScopeGenerator.findExplicitTrades(showerBrief)
        val wfWithElecGatekeeper = ScopeWorkflow(
            projectId = "r8-shower-elec",
            projectName = "Corner Shower",
            brief = showerBrief,
            phases = listOf(WorkflowPhase(Phases.PLUMBING, "Plumbing", 1, items = listOf(task(Phases.PLUMBING, "Move shower drain", "plumber")))),
            gaps = listOf(
                Question(
                    id = "gatekeeper_electrical",
                    prompt = "Is any electrical work (exhaust fan, lighting, GFCI) included?",
                    kind = QuestionKind.SCOPE,
                    options = listOf(QuestionOption("yes", "Yes"), QuestionOption("no", "No"))
                )
            )
        )
        val analyzed = ScopeGapAnalyzer.apply(wfWithElecGatekeeper, showerBrief)
        assertTrue(
            "Electrical trade-inclusion question on a bathroom/shower remodel must be preserved",
            analyzed.gaps.any { it.id == "gatekeeper_electrical" } || ScopeGenerator.isTradePlausibleGatekeeper(showerBrief, explicitTrades, Phases.ELECTRICAL)
        )
    }

    // ── Fix 6: Deterministic Exterior Wall Framing Takeoff ──

    @Test
    fun fix6_exteriorWallTakeoffFromPerimeterAndHeight_respectsKdPlateAndExclusions() = runBlocking {
        // Ryan's exterior wall phone test: 28x32 house, 9 ft 2x6 walls, 16 in OC, OSB, double top plate,
        // KD bottom plate (no PT sill), exterior walls only framed/sheathed/stood, headers excluded, 4 days.
        // Deliberately use singular task quantities (1 ea / 1 sheet / 1 lf) to prove they NEVER cap whole-assembly takeoff!
        val scope = ScopeWorkflow(
            projectId = "r8-walls",
            projectName = "28x32 Exterior Walls",
            brief = ryanWallBrief,
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FRAMING,
                    name = "Exterior Wall Framing",
                    order = 1,
                    items = listOf(
                        task(Phases.FRAMING, "Frame 9 ft 2x6 exterior walls with KD bottom plate and double top plate", "carpenter", 1.0, "ea"),
                        task(Phases.FRAMING, "Install OSB wall sheathing on exterior walls", "carpenter", 1.0, "sheet"),
                        task(Phases.FRAMING, "Stand and brace exterior walls", "carpenter", 1.0, "lot")
                    )
                )
            )
        )

        val result = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "r8-walls",
            estimateId = "est-r8-walls",
            scope = scope,
            costBookDao = SeededCostBookDao(),
            durationDays = 4.0
        )

        val laborLines = result.lines.filter { it.unit.equals("HRS", ignoreCase = true) }
        val mats = result.lines.filter { !it.unit.equals("HRS", ignoreCase = true) }

        // 4 days = 32 hrs carpentry @ $67.50/hr = $2,160
        assertEquals(32.0, laborLines.sumOf { it.qty }, 0.05)
        assertEquals(67.50, laborLines.first().laborUnitCost, 0.01)

        // Perimeter = 2*(28+32) = 120 lf; 9 ft walls -> 1080 sqft
        val studLines = mats.filter { it.description.contains("Stud", ignoreCase = true) && it.description.contains("2x6", ignoreCase = true) }
        val bottomPlateLines = mats.filter { it.description.contains("Bottom Plate", ignoreCase = true) }
        val topPlateLines = mats.filter { it.description.contains("Top Plate", ignoreCase = true) }
        val osbLines = mats.filter { it.description.contains("OSB", ignoreCase = true) || it.description.contains("Sheathing", ignoreCase = true) && !it.description.contains("nail", ignoreCase = true) }
        val framingNails = mats.filter { it.description.contains("16d", ignoreCase = true) }
        val sheathingNails = mats.filter { it.description.contains("8d", ignoreCase = true) }

        // No double counting with fallback lines
        assertEquals("Exactly 1 named 2x6 stud line", 1, studLines.size)
        assertEquals("Exactly 1 named KD bottom plate line", 1, bottomPlateLines.size)
        assertEquals("Exactly 1 named KD double top plate line", 1, topPlateLines.size)
        assertEquals("Exactly 1 named OSB sheathing line", 1, osbLines.size)
        assertEquals("Exactly 1 16d framing nail line", 1, framingNails.size)
        assertEquals("Exactly 1 8d sheathing nail line", 1, sheathingNails.size)

        // Perimeter-scale quantities (NOT 1 stud or 2 OSB sheets!)
        assertTrue("120 lf @ 16\" OC + 15% corners -> ~105 studs (got ${studLines.first().qty})", studLines.first().qty in 95.0..120.0)
        assertTrue("120 lf KD bottom plate -> ~11x 12-ft boards (got ${bottomPlateLines.first().qty})", bottomPlateLines.first().qty in 10.0..14.0)
        assertTrue("240 lf double top plate -> ~22x 12-ft boards (got ${topPlateLines.first().qty})", topPlateLines.first().qty in 20.0..26.0)
        assertTrue("1,080 sqft OSB wall sheathing -> ~34-40 sheets (got ${osbLines.first().qty})", osbLines.first().qty in 32.0..42.0)

        // Placeholder seeds remain visibly unverified
        assertTrue("9-ft precut 2x6 stud seed must remain visibly unverified", studLines.first().priceUnverified)
        assertTrue("2x6x12 KD plate seed must remain visibly unverified", bottomPlateLines.first().priceUnverified)
        assertTrue("7/16 OSB wall sheathing seed must remain visibly unverified", osbLines.first().priceUnverified)

        // Exclusions strictly respected
        assertFalse("Must NOT include PT sill plate", mats.any { it.description.contains("pressure-treated", ignoreCase = true) && it.description.contains("sill", ignoreCase = true) })
        assertFalse("Must NOT include wedge anchors or Tapcons when KD bottom plate", mats.any { it.description.contains("anchor", ignoreCase = true) || it.description.contains("tapcon", ignoreCase = true) })
        assertFalse("Must NOT include header material when excluded", mats.any { it.description.contains("header", ignoreCase = true) })
        assertFalse("Must NOT include stray 2x4 interior studs when exterior-only", mats.any { it.description.contains("2x4", ignoreCase = true) || it.description.contains("2 in. x 4 in.", ignoreCase = true) })
        assertFalse("Must NOT emit generic 'Framing materials & lumber'", mats.any { it.description.equals("Framing materials & lumber", ignoreCase = true) })

        // Materials materially above $221.55 and total in broad realistic range (driven by rules, not hardcoded)
        val pres = EstimateMath.present(result.lines, result.fees, DisplayMode.PHASE_SUMMARY, hideMarkup = true)
        assertTrue("Materials (${pres.totals.materials}) must be materially above $221.55", pres.totals.materials > 1200.0)
        assertTrue("Grand total (${pres.totals.grandTotal}) should be in realistic range ($3,400-$5,000)", pres.totals.grandTotal in 3400.0..5000.0)
    }

    @Test
    fun fix6_exteriorWallAsksSpacingWhenUnknownAndWarnsIfUnconfirmed() {
        val briefNoSpacing = "Frame, sheath, and stand exterior walls only on a 28x32 house. 9 ft 2x6 walls, OSB sheathing, double top plate, KD bottom plate."
        val gaps = ScopeGenerator.buildDeterministicGaps(briefNoSpacing, emptyList(), TakeoffInputs(emptyMap()))
        val spacingQ = gaps.firstOrNull { it.id == "q_wall_stud_spacing" }
        assertNotNull("Must ask stud spacing when unknown on exterior wall job", spacingQ)

        val phases = listOf(WorkflowPhase(Phases.FRAMING, "Framing", 1, items = listOf(task(Phases.FRAMING, "Frame 9 ft 2x6 exterior walls", "carpenter"))))

        // Unanswered -> provisional 16 in OC with visible warning
        val unconfirmed = ExteriorWallTakeoff.compute(briefNoSpacing, phases, AnswerEffects())
        assertTrue("Must warn when stud spacing is provisionally assumed", unconfirmed.warnings.any { it.contains("spacing", ignoreCase = true) })
        val studs16 = unconfirmed.lines.first { it.description.contains("Stud", ignoreCase = true) }.qty

        // Answered with 24 in OC via QuestionEngine -> feeds ExteriorWallTakeoff with fewer studs and NO spacing warning
        val effects24 = QuestionEngine.apply(gaps, mapOf("q_wall_stud_spacing" to Answer("stud_24oc")))
        assertEquals(24.0, effects24.takeoff["wall.stud_spacing_in"] ?: 0.0, 0.01)
        val confirmed24 = ExteriorWallTakeoff.compute(briefNoSpacing, phases, effects24)
        assertTrue("Must NOT emit spacing warning when answered", confirmed24.warnings.none { it.contains("spacing", ignoreCase = true) })
        val studs24 = confirmed24.lines.first { it.description.contains("Stud", ignoreCase = true) }.qty
        assertTrue("24 in OC ($studs24 studs) must produce materially fewer studs than 16 in OC ($studs16 studs)", studs24 < studs16 - 20.0)
    }

    // ── Acceptance: Deck & Shower Fixtures Combined Sanity ──

    @Test
    fun acceptance_ryanDeckAndShowerFixturesSanity() = runBlocking {
        // Ryan's 24x12 deck fixture with Round Eight height (2 ft) & rim/blocking answers
        val deckQs = ScopeGenerator.buildDeterministicGaps(ryanDeckBrief, emptyList(), TakeoffInputs(emptyMap()))
        val deckEffects = QuestionEngine.apply(
            deckQs,
            mapOf(
                "q_deck_attachment" to Answer("deck_freestanding"),
                "q_deck_framing" to Answer("custom", "Reuse joists; reuse old ledger as rim, double front rim with new 2x8 & add blocking"),
                "q_deck_posts" to Answer("custom", "8 posts under 3 ft on 8 deck blocks"),
                "q_deck_height" to Answer("deck_h_low"),
                "q_deck_supply" to Answer("deck_sup_mixed"),
                "q_deck_fasteners" to Answer("fast_stainless"),
                "q_deck_stairs" to Answer("stairs_new")
            )
        ).let { it.copy(takeoff = it.takeoff + mapOf("deck.rim_length_ft" to 24.0, "deck.joist_spacing_in" to 16.0)) }

        val deckScope = ScopeGapAnalyzer.apply(
            ScopeWorkflow(
                projectId = "r8-deck-acc",
                projectName = "24x12 Cedar Redeck",
                brief = ryanDeckBrief,
                phases = listOf(
                    WorkflowPhase(Phases.DEMO, "Demo", 1, items = listOf(task(Phases.DEMO, "Remove old deck boards and railing on 24x12 deck", "demo", 288.0, "sqft"))),
                    WorkflowPhase(
                        Phases.FRAMING, "Structural Reframing", 2,
                        items = listOf(
                            task(Phases.FRAMING, "Install new 2x8 deck joists at 16 in OC", "carpenter", 288.0, "sqft"),
                            task(Phases.FRAMING, "Install new ledger board and flashing", "carpenter", 24.0, "lf"),
                            task(Phases.FRAMING, "Jack up deck and raise 2 inches", "carpenter", 1.0, "ea"),
                            task(Phases.FRAMING, "Install 8 new 4x4 support posts on concrete deck blocks", "carpenter", 8.0, "ea"),
                            task(Phases.FRAMING, "Cut back joists, double front rim, add blocking and joist hangers", "carpenter", 24.0, "lf"),
                            task(Phases.FRAMING, "Install customer-supplied cedar decking boards", "carpenter", 288.0, "sqft"),
                            task(Phases.FRAMING, "Install customer-supplied cedar railings", "carpenter", 48.0, "lf"),
                            task(Phases.FRAMING, "Build new set of deck stairs", "carpenter", 1.0, "ea")
                        )
                    )
                )
            ),
            ryanDeckBrief,
            deckEffects
        )

        val deckRes = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "r8-deck-acc",
            estimateId = "est-r8-deck-acc",
            scope = deckScope,
            costBookDao = SeededCostBookDao(),
            answerEffects = deckEffects,
            durationDays = 10.0
        )
        val deckMats = deckRes.lines.filter { !it.unit.equals("HRS", ignoreCase = true) }
        assertTrue("Customer cedar decking/railings stay $0", deckMats.filter { it.description.contains("cedar", ignoreCase = true) }.all { it.materialTotal == 0.0 })
        assertEquals(38.0, deckMats.first { it.description.contains("Joist Hanger", ignoreCase = true) && !it.description.contains("nail", ignoreCase = true) }.qty, 0.01)
        assertEquals(4.0, deckMats.first { it.description.contains("4 in. x 4 in.", ignoreCase = true) && it.description.contains("Post", ignoreCase = true) }.qty, 0.01)
        assertEquals(8.0, deckMats.first { it.description.contains("Deck Block", ignoreCase = true) }.qty, 0.01)
        assertNotNull("2x8 rim/blocking lumber present", deckMats.firstOrNull { it.description.contains("2x8", ignoreCase = true) && it.description.contains("Rim", ignoreCase = true) })
        assertEquals("Named 3 x 2x12x8 PT stair stringers present", 3.0, deckMats.first { it.description.contains("2x12x8", ignoreCase = true) && it.description.contains("Stringer", ignoreCase = true) }.qty, 0.01)
        assertFalse("No priced new joists", deckMats.any { it.description.contains("joist", ignoreCase = true) && !it.description.contains("hanger", ignoreCase = true) && it.materialTotal > 0.0 })
        assertFalse("No priced new ledger", deckMats.any { it.description.contains("ledger", ignoreCase = true) && it.materialTotal > 0.0 })
    }
}
