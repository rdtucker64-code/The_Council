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
 * Takeoff Reconciliation Fix Suite (docs/ESTIMATOR_TAKEOFF_RECONCILIATION_SPEC.md).
 *
 * Covers all 7 fixes + Turnk's approval conditions across varied jobs/wordings
 * (bathroom vanity & porcelain tile swap, sunroom replacement windows, pantry/closet
 * partition with door & trim, LVP remove/replace, pedestal sink swap, mixed-supply
 * kitchen/bath work), not only LVP/partition fixtures.
 */
class EstimatorTakeoffReconciliationTest {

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

    // ── Fix 1: Brief-named primary coverage (missing primaries add named unverified allowance + block silent approval) ──

    @Test
    fun fix1_partitionBriefRequiresDoorAndTrim_roughOpeningDoesNotCount() {
        val brief = "Build a 25 lf x 7 ft basement partition wall, drywall both sides, trim, and install a 32x78 interior door."
        val scope = ScopeWorkflow(
            projectId = "rec-part",
            projectName = "Basement Partition",
            brief = brief,
            phases = listOf(
                WorkflowPhase(Phases.FRAMING, "Rough Framing", 1, items = listOf(task(Phases.FRAMING, "Frame 25 lf partition wall with 32x78 rough opening", "carpenter", 25.0, "lf"))),
                WorkflowPhase(Phases.DRYWALL, "Drywall", 2, items = listOf(task(Phases.DRYWALL, "Hang and finish drywall both sides", "drywall", 350.0, "sqft")))
            )
        )
        // Only framing studs + rough opening header/jacks + drywall — NO door unit, NO trim!
        val lines = listOf(
            EstimateLineEntity("l1", "e1", Phases.FRAMING, "carpenter", "Labor", 8.0, "HRS", 0.0, 67.5, 0.0, 0.0, 540.0, LineSource.CALCULATOR, 0.9, 0),
            EstimateLineEntity("l2", "e1", Phases.FRAMING, "carpenter", "2x4 x 8 ft KD Stud", 28.0, "ea", 4.5, 0.0, 0.0, 126.0, 0.0, LineSource.COST_BOOK, 0.9, 1),
            EstimateLineEntity("l3", "e1", Phases.FRAMING, "carpenter", "Door rough opening jack studs", 4.0, "ea", 4.5, 0.0, 0.0, 18.0, 0.0, LineSource.CALCULATOR, 0.9, 2),
            EstimateLineEntity("l4", "e1", Phases.DRYWALL, "drywall", "Labor", 12.0, "HRS", 0.0, 55.0, 0.0, 0.0, 660.0, LineSource.CALCULATOR, 0.9, 3),
            EstimateLineEntity("l5", "e1", Phases.DRYWALL, "drywall", "1/2 in Drywall Sheet 4x8", 12.0, "sheet", 15.0, 0.0, 0.0, 180.0, 0.0, LineSource.COST_BOOK, 0.9, 4)
        )

        val rec = TakeoffReconciler.reconcile(scope, lines, brief)
        assertTrue("Door must be detected as missing (rough opening does NOT count)", rec.missingPrimaries.any { it.contains("door", ignoreCase = true) })
        assertTrue("Trim must be detected as missing", rec.missingPrimaries.any { it.contains("trim", ignoreCase = true) })

        val addedDoor = rec.lines.firstOrNull { it.description.contains("32x78", ignoreCase = true) && it.description.contains("door", ignoreCase = true) }
        val addedTrim = rec.lines.firstOrNull { it.description.contains("trim", ignoreCase = true) && it.basis.contains("Missing from takeoff", ignoreCase = true) }
        assertNotNull("Must add named unverified allowance line for missing 32x78 door", addedDoor)
        assertTrue("Missing door line must be unverified and block silent approval", addedDoor!!.priceUnverified && addedDoor.needsMeasurement)
        assertTrue("Missing door basis must state 'Missing from takeoff — confirm price'", addedDoor.basis.contains("Missing from takeoff", ignoreCase = true))
        assertNotNull("Must add named unverified allowance line for missing trim", addedTrim)
        assertTrue("Must emit missing-primary gap for door", rec.gaps.any { it.contains("Missing primary", ignoreCase = true) && it.contains("door", ignoreCase = true) })
    }

    @Test
    fun fix1_variedJobsRequireNamedVanityTileAndWindowPrimaries() {
        val bathBrief = "Remodel powder room: replace bathroom vanity cabinet and install 65 sqft porcelain floor tile."
        val bathScope = ScopeWorkflow(
            projectId = "rec-bath",
            projectName = "Powder Room Refresh",
            brief = bathBrief,
            phases = listOf(
                WorkflowPhase(Phases.FIXTURES, "Fixtures", 1, items = listOf(task(Phases.FIXTURES, "Install new vanity", "plumbing"))),
                WorkflowPhase(Phases.FLOORING, "Flooring", 2, items = listOf(task(Phases.FLOORING, "Install porcelain tile", "tile", 65.0, "sqft")))
            )
        )
        val bathLines = listOf(
            EstimateLineEntity("l1", "e1", Phases.FIXTURES, "plumbing", "Labor", 4.0, "HRS", 0.0, 75.0, 0.0, 0.0, 300.0, LineSource.CALCULATOR, 0.9, 0),
            EstimateLineEntity("l2", "e1", Phases.FLOORING, "tile", "Labor", 8.0, "HRS", 0.0, 65.0, 0.0, 0.0, 520.0, LineSource.CALCULATOR, 0.9, 1)
        )
        val bathRec = TakeoffReconciler.reconcile(bathScope, bathLines, bathBrief)
        assertTrue("Missing vanity must be flagged", bathRec.missingPrimaries.any { it.contains("vanity", ignoreCase = true) })
        assertTrue("Missing porcelain tile must be flagged", bathRec.missingPrimaries.any { it.contains("tile", ignoreCase = true) })

        val winBrief = "Replace 3 vinyl double-hung windows in the sunroom."
        val winScope = ScopeWorkflow(
            projectId = "rec-win",
            projectName = "Sunroom Windows",
            brief = winBrief,
            phases = listOf(
                WorkflowPhase(Phases.WINDOWS_DOORS, "Windows", 1, items = listOf(task(Phases.WINDOWS_DOORS, "Install 3 replacement windows", "carpenter", 3.0, "ea")))
            )
        )
        val winLines = listOf(
            EstimateLineEntity("w1", "e2", Phases.WINDOWS_DOORS, "carpenter", "Labor", 8.0, "HRS", 0.0, 67.5, 0.0, 0.0, 540.0, LineSource.CALCULATOR, 0.9, 0),
            EstimateLineEntity("w2", "e2", Phases.WINDOWS_DOORS, "carpenter", "Exterior silicone caulk", 2.0, "tube", 8.0, 0.0, 0.0, 16.0, 0.0, LineSource.COST_BOOK, 0.9, 1)
        )
        val winRec = TakeoffReconciler.reconcile(winScope, winLines, winBrief)
        assertTrue("Missing replacement window primary must be flagged (caulk does not count)", winRec.missingPrimaries.any { it.contains("window", ignoreCase = true) })
        val addedWin = winRec.lines.firstOrNull { it.description.contains("window", ignoreCase = true) && !it.description.contains("caulk", ignoreCase = true) }
        assertNotNull("Must add named unverified window allowance line", addedWin)
        assertEquals("Should preserve qty 3 windows from brief", 3.0, addedWin!!.qty, 0.01)
    }

    // ── Fix 2: Cross-phase duplicate primary/lumber collapse (preserving distinct lumber sizes & merging splits) ──

    @Test
    fun fix2_duplicateLumberAcrossFramingAndDrywallCollapses_distinctSizesStaySeparate() {
        val scope = ScopeWorkflow(
            projectId = "rec-dup",
            projectName = "Workshop Partition & Loft",
            brief = "Frame a 20 lf interior wall, hang drywall both sides.",
            phases = listOf(
                WorkflowPhase(Phases.FRAMING, "Rough Framing", 1, items = listOf(task(Phases.FRAMING, "Frame 2x4 wall", "carpenter", 20.0, "lf"))),
                WorkflowPhase(Phases.DRYWALL, "Drywall", 2, items = listOf(task(Phases.DRYWALL, "Hang drywall", "drywall", 280.0, "sqft")))
            )
        )
        val lines = listOf(
            EstimateLineEntity("f1", "e1", Phases.FRAMING, "carpenter", "Labor", 6.0, "HRS", 0.0, 67.5, 0.0, 0.0, 405.0, LineSource.CALCULATOR, 0.9, 0),
            EstimateLineEntity("f2", "e1", Phases.FRAMING, "carpenter", "2x4 x 8 ft KD Framing Stud", 22.0, "ea", 4.50, 0.0, 0.0, 99.0, 0.0, LineSource.COST_BOOK, 0.9, 1),
            EstimateLineEntity("f3", "e1", Phases.FRAMING, "carpenter", "Framing materials & lumber", 1.0, "lot", 45.0, 0.0, 0.0, 45.0, 0.0, LineSource.CALCULATOR, 0.7, 2),
            EstimateLineEntity("f4", "e1", Phases.FRAMING, "carpenter", "2x8 x 12 ft Rim Joist Lumber", 4.0, "ea", 18.0, 0.0, 0.0, 72.0, 0.0, LineSource.COST_BOOK, 0.9, 3),
            EstimateLineEntity("f5", "e1", Phases.FRAMING, "carpenter", "2x12 x 8 ft PT Stair Stringer", 3.0, "ea", 26.0, 0.0, 0.0, 78.0, 0.0, LineSource.COST_BOOK, 0.9, 4),
            EstimateLineEntity("d1", "e1", Phases.DRYWALL, "drywall", "Labor", 8.0, "HRS", 0.0, 55.0, 0.0, 0.0, 440.0, LineSource.CALCULATOR, 0.9, 5),
            EstimateLineEntity("d2", "e1", Phases.DRYWALL, "drywall", "2x4 x 8 ft KD Stud", 22.0, "ea", 4.50, 0.0, 0.0, 99.0, 0.0, LineSource.MODEL, 0.8, 6),
            EstimateLineEntity("d3", "e1", Phases.DRYWALL, "drywall", "1/2 in Drywall Sheet 4x8", 10.0, "sheet", 15.0, 0.0, 0.0, 150.0, 0.0, LineSource.COST_BOOK, 0.9, 7)
        )

        val rec = TakeoffReconciler.reconcile(scope, lines, scope.brief)
        val drywallLumber = rec.lines.filter { it.phase == Phases.DRYWALL && it.description.contains("2x4", ignoreCase = true) }
        val framing2x4 = rec.lines.filter { it.description.contains("2x4", ignoreCase = true) }
        val genericLumber = rec.lines.filter { it.description.equals("Framing materials & lumber", ignoreCase = true) }
        val has2x8 = rec.lines.any { it.description.contains("2x8", ignoreCase = true) }
        val has2x12 = rec.lines.any { it.description.contains("2x12", ignoreCase = true) }

        assertTrue("Drywall phase must NOT re-bill framing 2x4 studs", drywallLumber.isEmpty())
        assertEquals("2x4 studs must appear exactly once in Framing", 1, framing2x4.size)
        assertTrue("Generic 'Framing materials & lumber' must be removed when named studs exist", genericLumber.isEmpty())
        assertTrue("Legitimate distinct 2x8 lumber must remain separate", has2x8)
        assertTrue("Legitimate distinct 2x12 stringer lumber must remain separate", has2x12)
    }

    // ── Fix 3: No generic primary lines ("Materials and supplies" renamed to LVP; >$50 generic allowance flagged) ──

    @Test
    fun fix3_genericPrimaryReplacedWithNamedLvp_andGenericOverCapFlagged() {
        val lvpBrief = "Remove and replace 450 sqft of LVP flooring in living room."
        val scope = ScopeWorkflow(
            projectId = "rec-lvp",
            projectName = "Living Room LVP",
            brief = lvpBrief,
            phases = listOf(
                WorkflowPhase(Phases.FLOORING, "Flooring", 1, items = listOf(task(Phases.FLOORING, "Install new LVP flooring", "flooring", 450.0, "sqft")))
            )
        )
        val lines = listOf(
            EstimateLineEntity("l1", "e1", Phases.FLOORING, "flooring", "Labor", 16.0, "HRS", 0.0, 65.0, 0.0, 0.0, 1040.0, LineSource.CALCULATOR, 0.9, 0),
            EstimateLineEntity("l2", "e1", Phases.FLOORING, "flooring", "Materials and supplies", 450.0, "sqft", 3.50, 0.0, 0.0, 1575.0, 0.0, LineSource.CALCULATOR, 0.8, 1)
        )

        val rec = TakeoffReconciler.reconcile(scope, lines, lvpBrief)
        assertTrue("Generic 'Materials and supplies' must be eliminated", rec.lines.none { it.description.equals("Materials and supplies", ignoreCase = true) })
        val namedLvp = rec.lines.firstOrNull { it.description.contains("LVP", ignoreCase = true) }
        assertNotNull("Primary must be named LVP flooring", namedLvp)
        assertEquals(450.0, namedLvp!!.qty, 0.01)
        assertTrue("Renamed fallback primary must be visibly unverified", namedLvp.priceUnverified)

        // Generic allowance > $50 cap with no matching named primary must emit a visible warning
        val miscScope = ScopeWorkflow(
            projectId = "rec-cap",
            projectName = "Closet Shelving",
            brief = "Install custom closet organizer shelving.",
            phases = listOf(WorkflowPhase(Phases.FINISH_CARPENTRY, "Carpentry", 1, items = listOf(task(Phases.FINISH_CARPENTRY, "Install shelving", "carpenter"))))
        )
        val capLines = listOf(
            EstimateLineEntity("c1", "e2", Phases.FINISH_CARPENTRY, "carpenter", "Labor", 6.0, "HRS", 0.0, 67.5, 0.0, 0.0, 405.0, LineSource.CALCULATOR, 0.9, 0),
            EstimateLineEntity("c2", "e2", Phases.FINISH_CARPENTRY, "carpenter", "Project materials allowance", 1.0, "lot", 240.0, 0.0, 0.0, 240.0, 0.0, LineSource.CALCULATOR, 0.7, 1)
        )
        val capRec = TakeoffReconciler.reconcile(miscScope, capLines, miscScope.brief)
        assertTrue("Generic allowance > $50 must emit a visible warning", capRec.warnings.any { it.contains("incidental cap", ignoreCase = true) })
    }

    // ── Fix 4: Reuse/supply answers bind takeoff (per-category & negation-aware) ──

    @Test
    fun fix4_reuseTrimSuppressesNewTrimKeepsCompanions_newTrimAddsBack_mixedSupplyPerCategory() = runBlocking {
        val brief = "Remove and replace 300 sqft LVP flooring and handle baseboards."
        val scope = ScopeWorkflow(
            projectId = "rec-reuse",
            projectName = "Hallway LVP & Trim",
            brief = brief,
            phases = listOf(
                WorkflowPhase(Phases.FLOORING, "Flooring", 1, items = listOf(task(Phases.FLOORING, "Install LVP flooring", "flooring", 300.0, "sqft"))),
                WorkflowPhase(Phases.FINISH_CARPENTRY, "Trim", 2, items = listOf(task(Phases.FINISH_CARPENTRY, "Install baseboard trim", "carpenter", 70.0, "lf")))
            )
        )

        // Case A: Reuse existing trim answer -> suppresses new baseboard/trim boards, keeps finish nails/caulk
        val reuseAnswers = AnswerEffects(notes = listOf("Baseboards → Reuse existing trim and reinstall"))
        val reuseRes = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "rec-reuse",
            estimateId = "est-reuse",
            scope = scope,
            costBookDao = SeededCostBookDao(),
            answerEffects = reuseAnswers,
            durationDays = 2.0
        )
        val reuseMats = reuseRes.lines.filter { !it.unit.equals("HRS", ignoreCase = true) }
        assertTrue(
            "Reuse existing trim must suppress new baseboard/trim boards",
            reuseMats.none { (it.description.contains("baseboard", ignoreCase = true) || it.description.contains("trim", ignoreCase = true)) && !it.description.contains("nail", ignoreCase = true) && !it.description.contains("caulk", ignoreCase = true) }
        )
        assertTrue("Reuse trim must NOT flag trim as a missing primary", reuseRes.gaps.none { it.contains("Missing primary", ignoreCase = true) && it.contains("trim", ignoreCase = true) })

        // Case B: New trim answer overrides reuse -> new baseboard/trim is included
        val newTrimCtx = ReuseContext.from("Reuse existing trim", AnswerEffects(notes = listOf("Trim → Install new baseboard trim")))
        assertFalse("Explicit 'new trim' answer must override earlier reuse mention", newTrimCtx.reuseTrim)

        // Case C: Mixed supply per category (customer supplies vanity cabinet only; contractor supplies tile & mortar)
        val mixedBrief = "Install homeowner-supplied bathroom vanity cabinet and contractor-supplied 50 sqft porcelain floor tile."
        val mixedScope = ScopeWorkflow(
            projectId = "rec-mixed",
            projectName = "Bath Mixed Supply",
            brief = mixedBrief,
            phases = listOf(
                WorkflowPhase(Phases.FIXTURES, "Fixtures", 1, items = listOf(task(Phases.FIXTURES, "Install vanity cabinet", "plumbing"))),
                WorkflowPhase(Phases.FLOORING, "Flooring", 2, items = listOf(task(Phases.FLOORING, "Install porcelain floor tile", "tile", 50.0, "sqft")))
            )
        )
        val proposed = listOf(
            JsonTakeoffEngine.ProposedTakeoffLine(Phases.FIXTURES, "Bathroom vanity cabinet 36 in", 1.0, "ea", "contractor", "brief", 0.9, 450.0),
            JsonTakeoffEngine.ProposedTakeoffLine(Phases.FLOORING, "Porcelain floor tile 12x24", 55.0, "sqft", "contractor", "50 sqft + 10%", 0.9, 4.50),
            JsonTakeoffEngine.ProposedTakeoffLine(Phases.FLOORING, "Modified thinset mortar 50 lb bag", 2.0, "bag", "contractor", "coverage", 0.9, 24.0)
        )
        val valRes = TakeoffValidator.validateAndPrice(proposed, "est-mixed", mixedScope, costBookEntries = emptyList())
        val vanityLine = valRes.lines.first { it.description.contains("vanity", ignoreCase = true) }
        val tileLine = valRes.lines.first { it.description.contains("tile", ignoreCase = true) }
        assertEquals("Customer-supplied vanity must be $0", 0.0, vanityLine.materialTotal, 0.001)
        assertTrue("Contractor-supplied tile must still be billed (> $0)", tileLine.materialTotal > 0.0)
    }

    // ── Fix 5: Primary install phase & labour coverage for remove-and-replace briefs ──

    @Test
    fun fix5_removeAndReplaceBriefEnsuresPrimaryInstallPhaseAndLabour() = runBlocking {
        // LVP remove/replace brief where LLM only emitted Demo + Trim (forgot Flooring install!)
        val lvpBrief = "Remove and replace 450 sqft of LVP flooring and reinstall baseboards."
        val incompleteDraft = ScopeWorkflow(
            projectId = "rec-inst-1",
            projectName = "LVP Replace",
            brief = lvpBrief,
            phases = listOf(
                WorkflowPhase(Phases.DEMO, "Demo", 1, items = listOf(task(Phases.DEMO, "Remove old flooring", "demo", 450.0, "sqft"))),
                WorkflowPhase(Phases.FINISH_CARPENTRY, "Trim", 2, items = listOf(task(Phases.FINISH_CARPENTRY, "Reinstall baseboards", "carpenter", 90.0, "lf")))
            )
        )
        val repaired = ScopeGapAnalyzer.apply(incompleteDraft, lvpBrief)
        val floorPhase = repaired.phases.firstOrNull { it.id == Phases.FLOORING }
        assertNotNull("ScopeGapAnalyzer must inject missing Flooring install phase for remove-and-replace LVP brief", floorPhase)

        val priced = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "rec-inst-1",
            estimateId = "est-inst-1",
            scope = repaired,
            costBookDao = SeededCostBookDao(),
            durationDays = 3.0
        )
        val floorLabor = priced.lines.firstOrNull { it.phase == Phases.FLOORING && it.unit.equals("HRS", ignoreCase = true) }
        assertNotNull("Flooring install phase must carry explicit install labour", floorLabor)
        assertTrue("Flooring install labour must be > $0", floorLabor!!.laborTotal > 0.0)

        // Varied fixture job: remove and replace pedestal sink where draft only had Demo
        val sinkBrief = "Remove and replace pedestal sink in half bath."
        val sinkDraft = ScopeWorkflow(
            projectId = "rec-inst-2",
            projectName = "Pedestal Sink Swap",
            brief = sinkBrief,
            phases = listOf(
                WorkflowPhase(Phases.DEMO, "Demo", 1, items = listOf(task(Phases.DEMO, "Disconnect and remove old pedestal sink", "plumbing")))
            )
        )
        val repairedSink = ScopeGapAnalyzer.apply(sinkDraft, sinkBrief)
        assertTrue("Remove-and-replace pedestal sink must include Fixtures install phase", repairedSink.phases.any { it.id == Phases.FIXTURES })
    }

    // ── Fix 6: Duration suggestion hygiene (no optimistic starred "Standard pace" on multi-phase finish/cure jobs) ──

    @Test
    fun fix6_multiPhaseFinishJobDoesNotStarOptimisticDuration_pickedDurationAuthoritative() = runBlocking {
        val multiPhaseBrief = "Frame a 25 lf x 7 ft basement partition wall, hang and finish drywall both sides, prime and paint, hang a 32x78 door, and install trim."
        val phases = listOf(
            WorkflowPhase(Phases.FRAMING, "Framing", 1, items = listOf(task(Phases.FRAMING, "Frame 25 lf partition wall", "carpenter", 25.0, "lf"))),
            WorkflowPhase(Phases.DRYWALL, "Drywall", 2, items = listOf(task(Phases.DRYWALL, "Hang, tape, mud, and sand drywall both sides", "drywall", 350.0, "sqft"))),
            WorkflowPhase(Phases.WINDOWS_DOORS, "Doors", 3, items = listOf(task(Phases.WINDOWS_DOORS, "Hang 32x78 pre-hung door", "carpenter", 1.0, "ea"))),
            WorkflowPhase(Phases.FINISH_CARPENTRY, "Trim", 4, items = listOf(task(Phases.FINISH_CARPENTRY, "Install door casing and baseboard trim", "carpenter", 60.0, "lf"))),
            WorkflowPhase(Phases.PAINT, "Paint", 5, items = listOf(task(Phases.PAINT, "Prime and apply 2 coats paint", "paint", 350.0, "sqft")))
        )

        val gaps = ScopeGenerator.buildDeterministicGaps(multiPhaseBrief, phases, TakeoffInputs(emptyMap()))
        val durQ = gaps.firstOrNull { it.id == "q_duration" }
        assertNotNull("Must ask duration when not stated in brief", durQ)
        assertTrue(
            "Multi-phase finish/cure job must NOT star/recommend an optimistic option",
            durQ!!.options.none { it.isRecommended }
        )
        assertTrue(
            "Must NOT label an optimistic option as 'Standard pace'",
            durQ.options.none { it.label.contains("Standard pace", ignoreCase = true) }
        )

        // Ryan's picked duration (7 days = 56 single-man hours) remains authoritative
        val scope = ScopeWorkflow("rec-dur", "Partition", multiPhaseBrief, phases)
        val priced = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "rec-dur",
            estimateId = "est-dur",
            scope = scope,
            costBookDao = SeededCostBookDao(),
            durationDays = 7.0
        )
        val totalHours = Money.round(priced.lines.filter { it.unit.equals("HRS", ignoreCase = true) }.sumOf { it.qty })
        assertEquals("Picked 7 days must allocate exactly 56.0 single-man hours", 56.0, totalHours, 0.01)
    }

    // ── Fix 7: Raw native/model error hiding ──

    @Test
    fun fix7_rawNativeExecutionErrorHiddenBehindUserSafeMessage() {
        val rawNative = IllegalStateException(
            "Failed to start nativeSendMessageAsync: FAILED_PRECONDITION: Execution manager is not available."
        )
        val safe = EstimatorErrorMapper.toUserSafeMessage(rawNative)
        assertFalse("Must NOT leak nativeSendMessageAsync", safe.contains("nativeSendMessageAsync", ignoreCase = true))
        assertFalse("Must NOT leak FAILED_PRECONDITION", safe.contains("FAILED_PRECONDITION", ignoreCase = true))
        assertFalse("Must NOT leak Execution manager", safe.contains("Execution manager", ignoreCase = true))
        assertTrue("Must return a clear plain-English retry/Model Manager notice", safe.contains("try again", ignoreCase = true))

        // Clean contractor message is preserved untouched
        val clean = "No AI model is loaded. Open Model Manager and load a model before generating a scope."
        assertEquals(clean, EstimatorErrorMapper.sanitizeMessage(clean))
    }
}
