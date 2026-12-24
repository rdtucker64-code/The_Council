package com.dmgallery.campfire.estimator

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EstimatorHandoffAcceptanceTest {

    private class EmptyCostBookDao : CostBookDao {
        override suspend fun get(key: String): CostBookEntity? = null
        override fun observeAll(): Flow<List<CostBookEntity>> = flowOf(emptyList())
        override suspend fun count(): Int = 0
        override suspend fun findByName(term: String): CostBookEntity? = null
        override suspend fun findByTrade(trade: String): CostBookEntity? = null
        override suspend fun getForTrade(trade: String): List<CostBookEntity> = emptyList()
        override suspend fun upsert(entry: CostBookEntity) {}
        override suspend fun upsertAll(entries: List<CostBookEntity>) {}
        override suspend fun deleteAll() {}
    }

    private class MockSession(val responseProvider: (String) -> String) : LlmSession {
        override suspend fun generate(system: String, user: String, maxTokens: Int, temperature: Double, imagePath: String?, thinking: Boolean): String {
            return responseProvider(user)
        }
    }

    // Test 1: Joist job, model loaded: approved scope with joists + LLM takeoff returning lines → joist hangers & nails itemized
    @Test
    fun test1_joistJobModelLoadedIncludesHangersAndNails() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p1",
            projectName = "Joist Framing",
            brief = "Install 2x10 floor joists, 16 ft span, 200 sqft",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FRAMING,
                    name = "Framing",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.FRAMING,
                            description = "Install 2x10 floor joists at 16 in. on center",
                            trade = "carpenter",
                            qty = 200.0,
                            unit = "sqft"
                        )
                    )
                )
            )
        )

        val session = MockSession {
            "TAKEOFF: framing | 2x10 16ft Lumber | 15 | ea | 2x10 lumber | major | 22.50\n" +
            "TAKEOFF: framing | Simpson Strong-Tie joist hangers | 30 | ea | joist hangers | consumable | 2.45"
        }

        val result = ScopeCostCalculator.calculate(
            projectId = "p1",
            estimateId = "e1",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            session = session
        )

        val descs = result.lines.map { it.description.lowercase() }
        assertTrue("Must contain joist hangers as itemized line: $descs", descs.any { it.contains("joist hanger") })
        assertTrue("Must contain joist hanger nails as itemized line: $descs", descs.any { it.contains("connector joist hanger nails") || it.contains("hanger nail") })
    }

    // Test 2: Drywall job: drywall + paint phase → drywall screws/tape/mud present, NO tarp/drop-cloth line
    @Test
    fun test2_drywallJobIncludesScrewsTapeMudAndNoTarpOrDropCloth() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p2",
            projectName = "Drywall and Paint",
            brief = "Hang drywall sheets and paint walls in 12x12 room",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.DRYWALL,
                    name = "Drywall",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.DRYWALL,
                            description = "Hang 12 drywall panels 1/2 in. x 4x8 ft",
                            trade = "drywall",
                            qty = 12.0,
                            unit = "sheet"
                        )
                    )
                ),
                WorkflowPhase(
                    id = Phases.PAINT,
                    name = "Paint",
                    order = 2,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.PAINT,
                            description = "Paint drywall walls",
                            trade = "painter",
                            qty = 400.0,
                            unit = "sqft"
                        )
                    )
                )
            )
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "p2",
            estimateId = "e2",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            session = null
        )

        val descs = result.lines.map { it.description.lowercase() }
        assertTrue("Must contain drywall screws", descs.any { it.contains("drywall screw") })
        assertTrue("Must contain joint tape", descs.any { it.contains("joint tape") })
        assertTrue("Must contain joint compound/mud", descs.any { it.contains("joint compound") })
        assertFalse("Must NOT contain drop cloth line: $descs", descs.any { it.contains("drop cloth") })
        assertFalse("Must NOT contain tarp line: $descs", descs.any { it.contains("tarp") })
    }

    // Test 3: Paint job: no drop-cloth line; tape/rollers handled per supplies policy without double-counting
    @Test
    fun test3_paintJobNoDropClothTapeAndRollersHandled() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p3",
            projectName = "Interior Painting",
            brief = "Repaint bedroom walls 350 sqft",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.PAINT,
                    name = "Paint",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.PAINT,
                            description = "Apply 2 coats interior latex paint 350 sqft",
                            trade = "painter",
                            qty = 350.0,
                            unit = "sqft"
                        )
                    )
                )
            )
        )

        val mockLlmSessionWithConsumables = MockSession {
            "TAKEOFF: paint | 1.5 in. Painter's Blue Masking Tape | 2 | roll | tape | consumable | 7.50\nTAKEOFF: paint | 9 in. Synthetic Roller Covers 3-pack | 1 | pack | roller | consumable | 12.00"
        }

        val result = ScopeCostCalculator.calculate(
            projectId = "p3",
            estimateId = "e3",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            session = mockLlmSessionWithConsumables
        )

        val descs = result.lines.map { it.description.lowercase() }
        assertFalse("Paint job must contain NO drop cloth line: $descs", descs.any { it.contains("drop cloth") })
        assertTrue("Paint job must contain painter's tape", descs.any { it.contains("painter's tape") || it.contains("masking tape") })
        assertTrue("Paint job must contain paint roller sleeves", descs.any { it.contains("roller") })
        assertFalse("Must NOT add 8% supplies fee on top of itemized incidentals (0 double counting)", result.fees.any { it.label.contains("Supplies", ignoreCase = true) })
    }

    // Test 4: LLM partial coverage: takeoff reply covers 1 of 3 unmatched tasks → other 2 tasks get deterministic materials; warning surfaced
    @Test
    fun test4_llmPartialCoverageFallsBackForUncoveredTasks() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p4",
            projectName = "Partial LLM Coverage",
            brief = "Install vinyl siding, replace entry door, and repair floor joists",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.SIDING,
                    name = "Siding",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.SIDING, description = "Install vinyl siding 2 squares", trade = "carpenter", qty = 2.0, unit = "sq")
                    )
                ),
                WorkflowPhase(
                    id = Phases.WINDOWS_DOORS,
                    name = "Windows & Doors",
                    order = 2,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.WINDOWS_DOORS, description = "Install pre-hung exterior door 36 in.", trade = "carpenter", qty = 1.0, unit = "ea")
                    )
                ),
                WorkflowPhase(
                    id = Phases.FRAMING,
                    name = "Framing",
                    order = 3,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.FRAMING, description = "Install floor joists 100 sqft", trade = "carpenter", qty = 100.0, unit = "sqft")
                    )
                )
            )
        )

        // LLM only returns line for siding, leaving windows_doors & framing uncovered
        val session = MockSession {
            "TAKEOFF: siding | Premium Vinyl Siding Panels | 2 | sq | vinyl siding | major | 140.00"
        }

        val result = ScopeCostCalculator.calculate(
            projectId = "p4",
            estimateId = "e4",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            session = session
        )

        val descs = result.lines.map { it.description.lowercase() }
        assertTrue("Siding from LLM must be present", descs.any { it.contains("vinyl siding") })
        assertTrue("Fallback door for uncovered task must be present", descs.any { it.contains("door") })
        assertTrue("Fallback joist fasteners for framing task must be present", descs.any { it.contains("joist") })
    }

    // Test 5: LLM absent/fails: same approved scope produces deterministic incidentals; fallback warning surfaced
    @Test
    fun test5_llmAbsentOrFailsProducesDeterministicIncidentalsAndWarning() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p5",
            projectName = "Joist Framing No LLM",
            brief = "Install 2x10 floor joists 200 sqft",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FRAMING,
                    name = "Framing",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.FRAMING,
                            description = "Install 2x10 floor joists at 16 in. on center",
                            trade = "carpenter",
                            qty = 200.0,
                            unit = "sqft"
                        )
                    )
                )
            )
        )

        val failingSession = MockSession { throw RuntimeException("LLM offline") }

        val result = ScopeCostCalculator.calculate(
            projectId = "p5",
            estimateId = "e5",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            session = failingSession
        )

        val descs = result.lines.map { it.description.lowercase() }
        assertTrue("Must contain joist hangers via deterministic fallback", descs.any { it.contains("joist hanger") })
        assertTrue("Must contain hanger nails via deterministic fallback", descs.any { it.contains("connector joist hanger nails") || it.contains("hanger nail") })
        assertTrue("Warning must be surfaced for LLM failure", result.warnings.any { it.contains("LLM takeoff") || it.contains("fallback") })
    }

    // Test 6: Unknown quantity: drywall/framing item without confirmed quantity → incidentals present at minimums, flagged needs-measurement
    @Test
    fun test6_unknownQuantityIncidentalsPresentAtMinimumsFlaggedNeedsMeasurement() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p6",
            projectName = "Unknown Qty Drywall",
            brief = "Hang drywall on damaged garage wall",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.DRYWALL,
                    name = "Drywall",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.DRYWALL,
                            description = "Hang drywall panels on wall",
                            trade = "drywall",
                            qtyKnown = false,
                            qty = 0.0,
                            unit = "sheet"
                        )
                    )
                )
            )
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "p6",
            estimateId = "e6",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            session = null
        )

        val drywallLines = result.lines.filter { it.phase == Phases.DRYWALL && !it.unit.equals("HRS", ignoreCase = true) }
        assertTrue("Drywall material lines must be present at minimum default quantities", drywallLines.isNotEmpty())
        assertTrue("Drywall material lines must have valid default quantities (> 0)", drywallLines.all { it.qty > 0.0 })
        assertTrue("Drywall material lines must carry priceUnverified flag", drywallLines.all { it.priceUnverified })
        assertTrue("Grand total must be calculated and displayed (> $0)", result.lines.sumOf { it.materialTotal } > 0.0)
    }

    // Test 7: Two drywall areas in one phase: mud/tape/screws quantities sum, not max
    @Test
    fun test7_twoDrywallAreasInOnePhaseQuantitiesSumNotMax() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p7",
            projectName = "Two Drywall Rooms",
            brief = "Hang 10 sheets in room 1 and 20 sheets in room 2",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.DRYWALL,
                    name = "Drywall",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.DRYWALL, description = "Hang 10 drywall sheets in bedroom", trade = "drywall", qty = 10.0, unit = "sheet"),
                        ScopeTaskItem(phaseId = Phases.DRYWALL, description = "Hang 20 drywall sheets in hallway", trade = "drywall", qty = 20.0, unit = "sheet")
                    )
                )
            )
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "p7",
            estimateId = "e7",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            session = null
        )

        val screwLine = result.lines.firstOrNull { it.description.contains("screw", ignoreCase = true) }
        assertNotNull("Drywall screws line must exist", screwLine)
        // 10 sheets -> ceil(10 * 0.3) = 3 lbs; 20 sheets -> ceil(20 * 0.3) = 6 lbs. Sum = 9.0 lbs exact (if max was taken, it would be 6 lbs).
        // Round Five whole-package billing: need = 3 + 6 = 9 lb (summed, NOT max) -> 2 x 5 lb box = 10 lb purchased.
        assertEquals("Drywall screw quantity must sum across tasks, then bill whole 5 lb boxes (2 x 5 = 10 lb)", 10.0, screwLine!!.qty, 0.01)
    }

    // Test 8: Homeowner supplies flooring/drywall/framing lumber: primaries $0/not charged, fasteners still charged
    @Test
    fun test8_homeownerSuppliesPrimaryMaterialsFastenersStillCharged() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p8",
            projectName = "Client Supplied Materials",
            brief = "Client supplies LVP flooring and 2x4 framing studs, contractor supplies fasteners",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FLOORING,
                    name = "Flooring",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.FLOORING, description = "Install client supplied LVP flooring 300 sqft", trade = "carpenter", qty = 300.0, unit = "sqft")
                    )
                ),
                WorkflowPhase(
                    id = Phases.FRAMING,
                    name = "Framing",
                    order = 2,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.FRAMING, description = "Build 2x4 stud partition wall client supplied 200 sqft", trade = "carpenter", qty = 200.0, unit = "sqft")
                    )
                )
            )
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "p8",
            estimateId = "e8",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            answerEffects = AnswerEffects(flags = mapOf("client_supplies_materials" to true)),
            session = null
        )

        val primaryLines = result.lines.filter { it.description.contains("Client Supplied", ignoreCase = true) || it.description.contains("LVP", ignoreCase = true) }
        assertTrue("Primary client-supplied materials must have $0 unit cost", primaryLines.all { it.materialUnitCost == 0.0 })

        val fastenerLines = result.lines.filter {
            (it.description.contains("nail", ignoreCase = true) || it.description.contains("underlayment", ignoreCase = true) || it.description.contains("transition", ignoreCase = true)) &&
            !it.unit.equals("HRS", ignoreCase = true)
        }
        val unchargedFasteners = fastenerLines.filter { it.materialUnitCost <= 0.0 }
        assertTrue("Fasteners & incidentals supplied by contractor must remain CHARGED ($ > 0), but found: $unchargedFasteners in all lines: ${result.lines}", unchargedFasteners.isEmpty())
    }

    // Test 9: Protection scope tasks: tarps/drop cloths billed $0; Ram board/runners/dust barriers survive and ARE billable
    @Test
    fun test9_protectionScopeTaskApprovedNoBilledProtectionMaterials() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p9",
            projectName = "Protection Task Test",
            brief = "Lay heavy-duty tarps and install Ram Board floor protection runner and zippered dust barrier plastic, 1 day",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.SITEPREP,
                    name = "Site Prep",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.SITEPREP, description = "Lay heavy-duty tarps along work perimeter to catch falling debris", trade = "general", qty = 1.0, unit = "lot"),
                        ScopeTaskItem(phaseId = Phases.SITEPREP, description = "Install Ram Board floor protection runner and zippered dust barrier plastic", trade = "general", qty = 1.0, unit = "lot")
                    )
                )
            )
        )

        val session = MockSession {
            "TAKEOFF: site_prep | Heavy-Duty Canvas Drop Cloth Tarp | 2 | ea | tarp | major | 25.00\nTAKEOFF: site_prep | Heavy-Duty Ram Board Floor Protection Runner Roll | 1 | roll | ram board | major | 65.00"
        }

        val result = ScopeCostCalculator.calculate(
            projectId = "p9",
            estimateId = "e9",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            session = session
        )

        val descs = result.lines.map { it.description.lowercase() }
        assertFalse("Tarps/drop cloths must NOT appear as billed material lines: $descs", descs.any { it.contains("tarp") || it.contains("drop cloth") })
        assertTrue("Ram board / floor protection runner MUST survive pricing and be billable: $descs", descs.any { it.contains("ram board") || it.contains("runner") })

        val laborHours = result.lines.filter { it.unit == "HRS" }.sumOf { it.qty }
        assertEquals("Labor hours for approved protection task must remain", 8.0, laborHours, 0.001)
    }

    // Test 11: Review always itemized: with print toggle set to phase summary, Ryan's review still shows incidental lines
    @Test
    fun test11_reviewAlwaysItemizedEvenWhenPrintToggleIsPhaseSummary() {
        val line1 = EstimateLineEntity(id = "1", estimateId = "e", phase = Phases.FRAMING, trade = "carpenter", description = "2x8 Lumber", qty = 10.0, unit = "ea", materialUnitCost = 15.0, laborUnitCost = 0.0, wastePct = 0.0, materialTotal = 150.0, laborTotal = 0.0, source = LineSource.CALCULATOR, confidence = 0.9, sortOrder = 1)
        val line2 = EstimateLineEntity(id = "2", estimateId = "e", phase = Phases.FRAMING, trade = "carpenter", description = "Simpson Strong-Tie joist hangers", qty = 20.0, unit = "ea", materialUnitCost = 2.45, laborUnitCost = 0.0, wastePct = 0.0, materialTotal = 49.0, laborTotal = 0.0, source = LineSource.CALCULATOR, confidence = 0.9, sortOrder = 2)

        val presentation = EstimateMath.present(listOf(line1, line2), emptyList(), DisplayMode.PHASE_SUMMARY, false)
        // In QuotePresentation, showItemizedLines for customer print copy is false when mode == PHASE_SUMMARY
        assertFalse(presentation.showItemizedLines)
        // But internal review model always retains all lines (size = 2) so Ryan sees joist hangers in review
        assertEquals("Internal review model must retain all itemized lines for Ryan", 2, presentation.phases.first().lines.size)
    }

    // Test 12: Customer phase-summary PDF folds incidentals into phase material totals
    @Test
    fun test12_customerPhaseSummaryPdfRowsFoldIncidentals() {
        val lines = listOf(
            EstimateLineEntity(id = "1", estimateId = "e", phase = Phases.DRYWALL, trade = "drywall", description = "1/2 in. Drywall Panel", qty = 10.0, unit = "sheet", materialUnitCost = 18.0, laborUnitCost = 0.0, wastePct = 0.0, materialTotal = 180.0, laborTotal = 0.0, source = LineSource.CALCULATOR, confidence = 0.9, sortOrder = 1),
            EstimateLineEntity(id = "2", estimateId = "e", phase = Phases.DRYWALL, trade = "drywall", description = "1-1/4 in. coarse-thread drywall screws", qty = 3.0, unit = "lbs", materialUnitCost = 4.25, laborUnitCost = 0.0, wastePct = 0.0, materialTotal = 12.75, laborTotal = 0.0, source = LineSource.CALCULATOR, confidence = 0.9, sortOrder = 2)
        )
        val summaryPres = EstimateMath.present(lines, emptyList(), DisplayMode.PHASE_SUMMARY, false)
        assertFalse("Phase summary mode hides itemized line rows from customer copy", summaryPres.showItemizedLines)
        assertEquals("Material total folds drywall panel (180.0) + screws (12.75)", 192.75, summaryPres.phases.first().materials, 0.001)
    }

    // Test 13: Customer itemized PDF shows every line item
    @Test
    fun test13_customerItemizedPdfRowsShowEveryLine() {
        val lines = listOf(
            EstimateLineEntity(id = "1", estimateId = "e", phase = Phases.DRYWALL, trade = "drywall", description = "1/2 in. Drywall Panel", qty = 10.0, unit = "sheet", materialUnitCost = 18.0, laborUnitCost = 0.0, wastePct = 0.0, materialTotal = 180.0, laborTotal = 0.0, source = LineSource.CALCULATOR, confidence = 0.9, sortOrder = 1),
            EstimateLineEntity(id = "2", estimateId = "e", phase = Phases.DRYWALL, trade = "drywall", description = "1-1/4 in. coarse-thread drywall screws", qty = 3.0, unit = "lbs", materialUnitCost = 4.25, laborUnitCost = 0.0, wastePct = 0.0, materialTotal = 12.75, laborTotal = 0.0, source = LineSource.CALCULATOR, confidence = 0.9, sortOrder = 2)
        )
        val itemizedPres = EstimateMath.present(lines, emptyList(), DisplayMode.ITEMIZED, false)
        assertTrue("Itemized mode shows itemized lines on customer copy", itemizedPres.showItemizedLines)
        assertEquals("Itemized mode retains all 2 individual line items", 2, itemizedPres.phases.first().lines.size)
    }

    // Test 14: Phase-summary and itemized formats produce identical grand totals and subtotals
    @Test
    fun test14_totalsReconcileIdenticalBetweenPhaseSummaryAndItemized() {
        val lines = listOf(
            EstimateLineEntity(id = "1", estimateId = "e", phase = Phases.DRYWALL, trade = "drywall", description = "1/2 in. Drywall Panel", qty = 10.0, unit = "sheet", materialUnitCost = 18.0, laborUnitCost = 0.0, wastePct = 0.0, materialTotal = 180.0, laborTotal = 0.0, source = LineSource.CALCULATOR, confidence = 0.9, sortOrder = 1),
            EstimateLineEntity(id = "2", estimateId = "e", phase = Phases.DRYWALL, trade = "drywall", description = "1-1/4 in. coarse-thread drywall screws", qty = 3.0, unit = "lbs", materialUnitCost = 4.25, laborUnitCost = 0.0, wastePct = 0.0, materialTotal = 12.75, laborTotal = 0.0, source = LineSource.CALCULATOR, confidence = 0.9, sortOrder = 2),
            EstimateLineEntity(id = "3", estimateId = "e", phase = Phases.DRYWALL, trade = "drywall", description = "Labor", qty = 8.0, unit = "HRS", materialUnitCost = 0.0, laborUnitCost = 65.0, wastePct = 0.0, materialTotal = 0.0, laborTotal = 520.0, source = LineSource.CALCULATOR, confidence = 0.9, sortOrder = 3)
        )

        val fees = listOf(
            EstimateFeeEntity(id = "f1", estimateId = "e", kind = FeeKinds.MARKUP, label = "Markup", ratePct = 0.15, flatAmount = 0.0, appliesTo = "subtotal", hiddenFromCustomer = false, sortOrder = 1)
        )

        val itemizedPres = EstimateMath.present(lines, fees, DisplayMode.ITEMIZED, hideMarkup = false)
        val summaryPres = EstimateMath.present(lines, fees, DisplayMode.PHASE_SUMMARY, hideMarkup = false)

        assertEquals("Grand total must be identical in itemized and summary modes", itemizedPres.totals.grandTotal, summaryPres.totals.grandTotal, 0.001)
        assertEquals("Phase materials subtotal must be identical", itemizedPres.phases.first().materials, summaryPres.phases.first().materials, 0.001)
        assertEquals("Phase labor subtotal must be identical", itemizedPres.phases.first().labor, summaryPres.phases.first().labor, 0.001)

        val hiddenItemized = EstimateMath.present(lines, fees, DisplayMode.ITEMIZED, hideMarkup = true)
        val hiddenSummary = EstimateMath.present(lines, fees, DisplayMode.PHASE_SUMMARY, hideMarkup = true)
        assertEquals("Grand total with hidden markup must be identical across formats", hiddenItemized.totals.grandTotal, hiddenSummary.totals.grandTotal, 0.001)
    }

    // Test 15: Client-supplied flooring companions: clarifying question asks who supplies underlayment/transitions
    @Test
    fun test15_clientSuppliedFlooringCompanionsFollowsClarifyingAnswer() = runBlocking {
        val brief = "Install 400 sqft LVP flooring"
        val questions = QuestionEngine.scaffoldFor(listOf(Phases.FLOORING), brief = brief)
        val companionsQ = questions.firstOrNull { it.id == "q_flooring_companions" }
        assertNotNull("q_flooring_companions question must be generated for flooring jobs", companionsQ)

        val clientEffectsFromAnswer = QuestionEngine.apply(
            questions = questions,
            answers = mapOf("q_flooring_companions" to Answer("flooring_comp_client"))
        )
        assertEquals("Answering client supplies companions sets client_supplies_underlayment flag", true, clientEffectsFromAnswer.flags["client_supplies_underlayment"])
        assertEquals("Answering client supplies companions sets client_supplies_transitions flag", true, clientEffectsFromAnswer.flags["client_supplies_transitions"])

        val workflow = ScopeWorkflow(
            projectId = "p15",
            projectName = "Flooring Companions Test",
            brief = brief,
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FLOORING,
                    name = "Flooring",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.FLOORING, description = "Install client supplied LVP flooring 400 sqft", trade = "carpenter", qty = 400.0, unit = "sqft")
                    )
                )
            )
        )

        // Case A: Answering client supplies companions
        val resultClient = ScopeCostCalculator.calculate(
            projectId = "p15",
            estimateId = "e15_client",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            answerEffects = AnswerEffects(
                flags = mapOf(
                    "client_supplies_materials" to true,
                    "client_supplies_underlayment" to true,
                    "client_supplies_transitions" to true
                )
            ),
            session = null
        )
        val lvpClient = resultClient.lines.firstOrNull { it.description.contains("LVP", ignoreCase = true) || it.description.contains("Vinyl", ignoreCase = true) }
        assertNotNull("Primary LVP line must exist in $resultClient.lines", lvpClient)
        val underlaymentClient = resultClient.lines.firstOrNull { it.description.contains("underlayment", ignoreCase = true) }
        assertEquals("Primary LVP flooring must be $0 when client supplied", 0.0, lvpClient!!.materialUnitCost, 0.001)
        assertTrue("Underlayment must be $0 or omitted when client supplied", underlaymentClient == null || underlaymentClient.materialUnitCost == 0.0)

        // Case B: Answering contractor supplies companions
        val resultContractor = ScopeCostCalculator.calculate(
            projectId = "p15",
            estimateId = "e15_contractor",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            answerEffects = AnswerEffects(
                flags = mapOf(
                    "client_supplies_materials" to true,
                    "client_supplies_underlayment" to false,
                    "client_supplies_transitions" to false
                )
            ),
            session = null
        )
        val lvpContractor = resultContractor.lines.first { it.description.contains("LVP", ignoreCase = true) }
        val underlaymentContractor = resultContractor.lines.firstOrNull { it.description.contains("underlayment", ignoreCase = true) }
        assertNotNull("Underlayment line must exist in contractor lines: ${resultContractor.lines}", underlaymentContractor)
        assertEquals("Primary LVP flooring must be $0 when client supplied", 0.0, lvpContractor.materialUnitCost, 0.001)
        assertTrue("Underlayment must be CHARGED ($ > 0) when contractor supplied", underlaymentContractor!!.materialUnitCost > 0.0)
    }

    // Regression Test 16: Reuse instructions suppress replacement shutoff valves and PEX lines
    @Test
    fun test16_reuseInstructionsSuppressReplacementValvesAndPex() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p16",
            projectName = "Shower Valve Reuse",
            brief = "Install corner shower stall, reuse mixing valve and supply lines",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.PLUMBING,
                    name = "Plumbing",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.PLUMBING, description = "Connect plumbing fixtures reuse mixing valve and supply lines", trade = "plumber", qty = 1.0, unit = "lot")
                    )
                )
            )
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "p16",
            estimateId = "e16",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            answerEffects = AnswerEffects(flags = mapOf("keep_valve" to true)),
            session = null
        )

        val descs = result.lines.map { it.description.lowercase() }
        assertFalse("Must NOT add replacement shutoff valves when reusing existing valve/lines: $descs", descs.any { it.contains("shutoff valve") })
        assertFalse("Must NOT add replacement PEX crimp rings when reusing existing valve/lines: $descs", descs.any { it.contains("pex crimp") })
    }

    // Regression Test 17: No flooring incidentals without flooring phase
    @Test
    fun test17_noFlooringIncidentalsWithoutFlooringPhase() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p17",
            projectName = "Shower Stall Job",
            brief = "Install corner shower stall unit, patch drywall",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FIXTURES,
                    name = "Fixtures",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.FIXTURES, description = "Install customer supplied corner shower stall", trade = "plumber", qty = 1.0, unit = "ea")
                    )
                ),
                WorkflowPhase(
                    id = Phases.DRYWALL,
                    name = "Drywall",
                    order = 2,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.DRYWALL, description = "Patch drywall panels around shower", trade = "drywall", qty = 40.0, unit = "sqft")
                    )
                )
            )
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "p17",
            estimateId = "e17",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            session = null
        )

        val descs = result.lines.map { it.description.lowercase() }
        assertFalse("Shower/drywall job without flooring phase must NOT contain flooring underlayment: $descs", descs.any { it.contains("underlayment") })
        assertFalse("Shower/drywall job without flooring phase must NOT contain transition molding: $descs", descs.any { it.contains("transition") })
    }

    // Regression Test 18: Labor-only tasks produce no material-gap warnings
    @Test
    fun test18_laborOnlyTasksProduceNoMaterialGapWarnings() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p18",
            projectName = "Labor Only Demo & Install",
            brief = "Tear out old tub, haul away debris, verify alignment, and install customer supplied shower stall",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.DEMO,
                    name = "Demolition",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.DEMO, description = "Remove existing tub and haul away debris", trade = "demo", qty = 1.0, unit = "lot")
                    )
                ),
                WorkflowPhase(
                    id = Phases.FIXTURES,
                    name = "Fixtures",
                    order = 2,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.FIXTURES, description = "Verify alignment and install customer supplied corner shower stall", trade = "plumber", qty = 1.0, unit = "ea")
                    )
                ),
                WorkflowPhase(
                    id = Phases.CLEANUP,
                    name = "Cleanup",
                    order = 3,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.CLEANUP, description = "Final cleanup and job site sweep", trade = "cleanup", qty = 1.0, unit = "lot")
                    )
                )
            )
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "p18",
            estimateId = "e18",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            session = null
        )

        assertTrue("Demo, cleanup, alignment, and client-supplied stall install must generate ZERO material gaps, found: ${result.gaps}", result.gaps.isEmpty())
    }

    // Regression Test 19: Conditional work gets flagged optional / needsMeasurement
    @Test
    fun test19_conditionalWorkGetsNeedsMeasurementAllowance() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p19",
            projectName = "Conditional Drain Move",
            brief = "Install shower stall, move drain if necessary",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.PLUMBING,
                    name = "Plumbing",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.PLUMBING, description = "Move 2-in. shower drain rough-in if necessary", trade = "plumber", qty = 1.0, unit = "lot")
                    )
                )
            )
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "p19",
            estimateId = "e19",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            session = null
        )

        val drainLines = result.lines.filter { it.phase == Phases.PLUMBING && !it.unit.equals("HRS", ignoreCase = true) }
        assertTrue("Conditional drain move lines must exist", drainLines.isNotEmpty())
        assertTrue("Conditional drain move lines must carry priceUnverified = true for optional allowance", drainLines.all { it.priceUnverified })
    }
}
