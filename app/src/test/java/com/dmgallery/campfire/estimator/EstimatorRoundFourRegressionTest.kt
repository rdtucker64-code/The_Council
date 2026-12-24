package com.dmgallery.campfire.estimator

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Round Four regression suite reproducing Ryan's shower-job retest findings
 * from docs/ESTIMATOR_ROUND_FOUR_SPEC.md (Fixes 1–8 + full end-to-end acceptance).
 */
class EstimatorRoundFourRegressionTest {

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

    // ── Fix 1: Flooring junk leak in Site Prep And Demolition ────────────────

    @Test
    fun fix1_showerDemoBathroomFloorProtection_emitsZeroFlooringMaterials() = runBlocking {
        assertFalse(Phases.isFinishFlooring("site_prep_and_demolition", "Protect bathroom floor and surrounding areas"))
        assertFalse(Phases.isFinishFlooring(Phases.DEMO, "Remove old shower stall down to bathroom floor"))
        assertTrue(Phases.isFinishFlooring(Phases.FLOORING, "Install vinyl plank flooring"))

        val scope = ScopeWorkflow(
            projectId = "r4-fix1",
            projectName = "Corner Shower Replacement",
            brief = "Remove existing fiberglass corner shower stall and install customer-supplied corner shower enclosure. Protect bathroom floor.",
            phases = listOf(
                WorkflowPhase(
                    id = "site_prep_and_demolition",
                    name = "Site Prep And Demolition",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "site_prep_and_demolition",
                            description = "Protect bathroom floor and surrounding areas",
                            trade = "labor",
                            qty = 1.0,
                            unit = "lot",
                            qtyKnown = true
                        ),
                        ScopeTaskItem(
                            phaseId = "site_prep_and_demolition",
                            description = "Remove existing shower stall and haul debris",
                            trade = "demo",
                            qty = 1.0,
                            unit = "lot",
                            qtyKnown = true
                        )
                    )
                )
            )
        )

        val result = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "r4-fix1",
            estimateId = "est-r4-fix1",
            scope = scope,
            costBookDao = SeededCostBookDao(),
            durationDays = 1.0
        )

        val flooringJunk = result.lines.filter {
            it.description.contains("underlayment", ignoreCase = true) ||
                it.description.contains("transition", ignoreCase = true) ||
                it.description.contains("vapor barrier", ignoreCase = true) ||
                it.description.contains("t-molding", ignoreCase = true)
        }
        assertTrue(
            "Expected zero flooring underlayment/transition lines on shower demo, found: ${flooringJunk.map { it.description }}",
            flooringJunk.isEmpty()
        )
    }

    // ── Fix 2: Whole-door match ($285 pre-hung door) on hardware task ────────

    @Test
    fun fix2_doorHingesAndHandlesTask_neverBillsWholePreHungDoor() = runBlocking {
        val hardwareTask = ScopeTaskItem(
            phaseId = "shower_enclosure_installation",
            description = "Install necessary hardware, including door hinges and handles",
            trade = "fixtures",
            qty = 1.0,
            unit = "lot",
            qtyKnown = true
        )

        assertTrue(ScopeCostCalculator.isHardwareOrAccessoryOnlyTask(hardwareTask.description))

        // CostBookMatcher must not match a whole pre-hung door entry for a hardware-only query
        val doorEntry = CostBookEntity(
            key = "door.prehung.interior",
            canonicalName = "Pre-Hung Interior Door Unit",
            unit = "ea",
            trade = Phases.WINDOWS_DOORS,
            lastUnitCost = 285.0,
            medianUnitCost = 285.0,
            sampleCount = 2,
            updatedAt = 0L
        )
        val match = CostBookMatcher.match(
            searchTerm = "door hinges and handles",
            itemDescription = hardwareTask.description,
            requestedQty = 1.0,
            requestedUnit = "lot",
            entries = listOf(doorEntry)
        )
        assertNull("Hardware-only query must never match a whole door unit entry", match)

        val scope = ScopeWorkflow(
            projectId = "r4-fix2",
            projectName = "Shower Enclosure Hardware",
            brief = "Install customer-supplied corner shower enclosure and hardware",
            phases = listOf(
                WorkflowPhase(
                    id = "shower_enclosure_installation",
                    name = "Shower Enclosure Installation",
                    order = 1,
                    items = listOf(hardwareTask)
                )
            )
        )

        val result = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "r4-fix2",
            estimateId = "est-r4-fix2",
            scope = scope,
            costBookDao = SeededCostBookDao(CostBookDefaults.ENTRIES + doorEntry),
            durationDays = 1.0
        )

        val matLines = result.lines.filter { it.laborTotal == 0.0 && !it.unit.equals("HRS", ignoreCase = true) }
        assertTrue(
            "Hardware task must never emit a Pre-Hung Door line: ${matLines.map { it.description }}",
            matLines.none { ScopeCostCalculator.isDoorOrWindowUnitDescription(it.description) }
        )
        assertTrue(
            "Hardware task allowance must be capped <= ${ScopeCostCalculator.HARDWARE_ALLOWANCE_CAP}: ${matLines.map { it.materialUnitCost }}",
            matLines.all { it.materialUnitCost <= ScopeCostCalculator.HARDWARE_ALLOWANCE_CAP }
        )
    }

    // ── Fix 3: Absurd fastener quantities & cross-phase incidental dedup ─────

    @Test
    fun fix3_blockingAndDrywallIncidentals_stayRepairScaleAndDedupeAcrossPhases() = runBlocking {
        val scope = ScopeWorkflow(
            projectId = "r4-fix3",
            projectName = "Shower Framing Blocking & Drywall Patch",
            brief = "Install blocking in shower wall framing, patch 5 sq ft drywall around new enclosure",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.PLUMBING,
                    name = "Plumbing Rough-In",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.PLUMBING,
                            description = "Relocate shower drain and patch small drywall access opening",
                            trade = "plumbing",
                            qty = 1.0,
                            unit = "lot",
                            qtyKnown = true
                        ),
                        ScopeTaskItem(
                            phaseId = Phases.PLUMBING,
                            description = "Add wood blocking between studs for shower enclosure",
                            trade = "carpentry",
                            qty = 1.0,
                            unit = "lot",
                            qtyKnown = true
                        )
                    )
                ),
                WorkflowPhase(
                    id = Phases.DRYWALL,
                    name = "Drywall & Wall Prep",
                    order = 2,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.DRYWALL,
                            description = "Patch drywall around shower perimeter",
                            trade = "drywall",
                            qty = 5.0,
                            unit = "sqft",
                            qtyKnown = true
                        ),
                        ScopeTaskItem(
                            phaseId = Phases.DRYWALL,
                            description = "Tape, mud, and sand drywall seams",
                            trade = "drywall",
                            qty = 1.0,
                            unit = "lot",
                            qtyKnown = true
                        )
                    )
                ),
                WorkflowPhase(
                    id = "shower_enclosure_installation",
                    name = "Shower Enclosure Installation",
                    order = 3,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "shower_enclosure_installation",
                            description = "Secure shower enclosure wall panels to studs",
                            trade = "fixtures",
                            qty = 1.0,
                            unit = "lot",
                            qtyKnown = true
                        )
                    )
                )
            )
        )

        val result = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "r4-fix3",
            estimateId = "est-r4-fix3",
            scope = scope,
            costBookDao = SeededCostBookDao(),
            durationDays = 2.0
        )

        val nailLines = result.lines.filter { LineNamer.canonicalIncidentalKey(it.description) == "incidental_framing_nails" }
        val totalNailLbs = nailLines.sumOf { it.qty }
        assertTrue(
            "16d nails for small blocking must stay repair-scale (<= 5 lbs), got $totalNailLbs lbs across ${nailLines.map { "${it.phase}:${it.qty}" }}",
            totalNailLbs <= 5.0
        )

        val mudLines = result.lines.filter { LineNamer.canonicalIncidentalKey(it.description) == "incidental_joint_compound" }
        assertTrue(
            "Joint compound must deduplicate across Rough-In and Drywall to <= 1 line, got ${mudLines.map { "${it.phase}:${it.qty}" }}",
            mudLines.size <= 1
        )
        assertTrue(
            "Joint compound qty for 5 sq ft patch must be <= 1 bucket, got ${mudLines.sumOf { it.qty }}",
            mudLines.sumOf { it.qty } <= 1.0
        )
    }

    // ── Fix 4: Customer-supplied labelling (never "Price needed" on $0 unit) ─

    @Test
    fun fix4_customerSuppliedShowerPanAndEnclosure_labelledCustomerSuppliedAtZero() = runBlocking {
        val scope = ScopeWorkflow(
            projectId = "r4-fix4",
            projectName = "Customer Supplied Corner Shower",
            brief = "Install customer-supplied corner shower pan and glass enclosure.",
            phases = listOf(
                WorkflowPhase(
                    id = "shower_enclosure_installation",
                    name = "Shower Enclosure Installation",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "shower_enclosure_installation",
                            description = "Set and level customer-supplied corner shower pan",
                            trade = "fixtures",
                            qty = 1.0,
                            unit = "ea",
                            qtyKnown = true
                        ),
                        ScopeTaskItem(
                            phaseId = "shower_enclosure_installation",
                            description = "Install customer-supplied shower enclosure walls and glass door",
                            trade = "fixtures",
                            qty = 1.0,
                            unit = "ea",
                            qtyKnown = true
                        )
                    )
                )
            )
        )

        val effects = AnswerEffects(flags = mapOf("customer_supplied_fixtures" to true))
        val result = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "r4-fix4",
            estimateId = "est-r4-fix4",
            scope = scope,
            costBookDao = SeededCostBookDao(),
            answerEffects = effects,
            durationDays = 2.0
        )

        val showerLines = result.lines.filter {
            it.laborTotal == 0.0 && (it.description.contains("shower", ignoreCase = true) || it.description.contains("enclosure", ignoreCase = true))
        }
        assertTrue("Expected at least one customer-supplied shower material line", showerLines.isNotEmpty())
        for (line in showerLines) {
            assertEquals("Customer-supplied unit must be $0.00", 0.0, line.materialUnitCost, 0.001)
            assertEquals("Customer-supplied total must be $0.00", 0.0, line.materialTotal, 0.001)
            assertTrue("Expected Customer supplied label on '${line.description}'", LineNamer.isCustomerSupplied(line.description))
            assertFalse("Must never show 'Price needed' on customer-supplied line '${line.description}'", line.description.contains("price needed", ignoreCase = true))
            assertFalse("Customer-supplied line must not be flagged priceUnverified", line.priceUnverified)
            assertFalse("Customer-supplied line must not be flagged needsMeasurement", line.needsMeasurement)
        }

        val presentation = EstimateMath.present(result.lines, result.fees, DisplayMode.ITEMIZED, hideMarkup = false)
        assertFalse("Customer-supplied $0 line must not block quote approval", presentation.hasUnmeasuredLines)
    }

    // ── Fix 5: Labour distribution & duration repricing ──────────────────────

    @Test
    fun fix5_paintTakeoffNeverCorruptsCleanupHours_andPhaseShareStaysBalanced() = runBlocking {
        val rawScope = ScopeWorkflow(
            projectId = "r4-fix5",
            projectName = "Shower Replacement Labour Balance",
            brief = "Replace shower stall with customer-supplied enclosure, patch 5 sq ft drywall, paint 80 sq ft bathroom walls, 5 days",
            phases = listOf(
                WorkflowPhase(
                    id = "site_prep_and_demolition",
                    name = "Site Prep And Demolition",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(phaseId = "site_prep_and_demolition", description = "Remove old shower stall", trade = "demo", qty = 1.0, unit = "lot", qtyKnown = true)
                    )
                ),
                WorkflowPhase(
                    id = Phases.PLUMBING,
                    name = "Plumbing Rough-In",
                    order = 2,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.PLUMBING, description = "Relocate shower drain to match new pan", trade = "plumbing", qty = 1.0, unit = "lot", qtyKnown = true)
                    )
                ),
                WorkflowPhase(
                    id = Phases.DRYWALL,
                    name = "Drywall Patch",
                    order = 3,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.DRYWALL, description = "Patch drywall around shower", trade = "drywall", qty = 0.0, unit = "sqft", qtyKnown = false)
                    )
                ),
                WorkflowPhase(
                    id = "shower_enclosure_installation",
                    name = "Shower Enclosure Installation",
                    order = 4,
                    items = listOf(
                        ScopeTaskItem(phaseId = "shower_enclosure_installation", description = "Install customer-supplied corner shower pan", trade = "fixtures", qty = 1.0, unit = "ea", qtyKnown = true),
                        ScopeTaskItem(phaseId = "shower_enclosure_installation", description = "Install shower enclosure walls and glass panels", trade = "fixtures", qty = 1.0, unit = "ea", qtyKnown = true)
                    )
                ),
                WorkflowPhase(
                    id = "finishing_and_painting",
                    name = "Finishing And Painting",
                    order = 5,
                    items = listOf(
                        ScopeTaskItem(phaseId = "finishing_and_painting", description = "Prime and paint bathroom walls", trade = "paint", qty = 0.0, unit = "lot", qtyKnown = false),
                        ScopeTaskItem(phaseId = "finishing_and_painting", description = "Final cleanup and walkthrough", trade = "paint", qty = 0.0, unit = "hrs", qtyKnown = false)
                    )
                )
            )
        )

        val effects = AnswerEffects(
            takeoff = mapOf(
                TakeoffKeys.DRYWALL_SQFT to 5.0,
                TakeoffKeys.PAINT_SQFT to 80.0,
                TakeoffKeys.DURATION_DAYS to 5.0
            ),
            flags = mapOf("customer_supplied_fixtures" to true)
        )
        val updatedScope = ScopeGenerator.updateWithAnswers(rawScope, effects)

        // Verify Final cleanup was NOT turned into 80 hrs!
        val paintPhase = updatedScope.phases.first { it.id == "finishing_and_painting" }
        val cleanupItem = paintPhase.items.first { it.description.contains("cleanup", ignoreCase = true) }
        assertTrue(
            "Final cleanup must NEVER receive PAINT_SQFT (80) as hrs; got ${cleanupItem.qty} ${cleanupItem.unit}",
            cleanupItem.qty <= 4.0
        )

        val result = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "r4-fix5",
            estimateId = "est-r4-fix5",
            scope = updatedScope,
            costBookDao = SeededCostBookDao(),
            answerEffects = effects,
            durationDays = 5.0
        )

        val laborLines = result.lines.filter { it.unit.equals("HRS", ignoreCase = true) }
        assertEquals("Total labour hours must equal 5 days * 8 hrs = 40 hrs", 40.0, Money.round(laborLines.sumOf { it.qty }), 0.01)

        val paintLabor = laborLines.first { it.phase == "finishing_and_painting" }
        val enclosureLabor = laborLines.first { it.phase == "shower_enclosure_installation" }
        assertTrue("No single phase may exceed 50% (20 hrs) of 40 hrs; paint got ${paintLabor.qty}", paintLabor.qty <= 20.0)
        assertTrue("Enclosure install must get substantial hours (more than paint), got enclosure=${enclosureLabor.qty} vs paint=${paintLabor.qty}", enclosureLabor.qty > paintLabor.qty)

        // Verify editable duration repricing (e.g. Ryan adjusts 5 days -> 4 days = 32 hrs)
        val repriced = EstimateMath.repriceLaborForDurationDays(result.lines, 4.0)
        assertEquals("Repriced labour must sum to 32.0 hrs", 32.0, Money.round(repriced.sumOf { it.qty }), 0.01)
        assertTrue("Repriced labour lines should be confirmed ('Labor')", repriced.all { it.description == "Labor" })
    }

    // ── Fix 6: Scope noise (reused valve/supply suppression & Needs measurement) ──

    @Test
    fun fix6_reusedValveAndNonDimensionalTasks_suppressedAndNotFlaggedNeedsMeasurement() {
        val rawScope = ScopeWorkflow(
            projectId = "r4-fix6",
            projectName = "Shower Reuse Plumbing",
            brief = "Replace shower stall, reuse existing mixing valve and supply lines, relocate drain if needed.",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.PLUMBING,
                    name = "Plumbing Rough-In",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.PLUMBING, description = "Disconnect and safely cap existing shower drain and supply lines", trade = "plumbing", qty = 0.0, unit = "lot", qtyKnown = false),
                        ScopeTaskItem(phaseId = Phases.PLUMBING, description = "Relocate shower drain if needed for new corner pan", trade = "plumbing", qty = 0.0, unit = "lot", qtyKnown = false),
                        ScopeTaskItem(phaseId = Phases.PLUMBING, description = "Reconnect and test mixing valve and supply lines", trade = "plumbing", qty = 0.0, unit = "lot", qtyKnown = false),
                        ScopeTaskItem(phaseId = Phases.PLUMBING, description = "Inspect framing and verify drain alignment", trade = "plumbing", qty = 0.0, unit = "lot", qtyKnown = false)
                    )
                ),
                WorkflowPhase(
                    id = Phases.DEMO,
                    name = "Demolition",
                    order = 2,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.DEMO, description = "Dispose of old shower components", trade = "demo", qty = 0.0, unit = "lot", qtyKnown = false)
                    )
                ),
                WorkflowPhase(
                    id = Phases.DRYWALL,
                    name = "Drywall",
                    order = 3,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.DRYWALL, description = "Patch drywall around shower", trade = "drywall", qty = 0.0, unit = "sqft", qtyKnown = false)
                    )
                )
            )
        )

        val cleaned = ScopeGapAnalyzer.apply(
            workflow = rawScope,
            brief = rawScope.brief,
            answerEffects = AnswerEffects(flags = mapOf("keep_valve" to true, "reuse_supply_lines" to true))
        )

        val plumbingTasks = cleaned.phases.first { it.id == Phases.PLUMBING }.items
        assertTrue(
            "Disconnect/cap supply line task must be suppressed when valve/supply reused: ${plumbingTasks.map { it.description }}",
            plumbingTasks.none { it.description.contains("disconnect", ignoreCase = true) }
        )
        assertTrue(
            "Reconnect mixing valve/supply task must be suppressed when valve/supply reused: ${plumbingTasks.map { it.description }}",
            plumbingTasks.none { it.description.contains("reconnect", ignoreCase = true) }
        )
        assertTrue(
            "Drain relocation task must remain in scope: ${plumbingTasks.map { it.description }}",
            plumbingTasks.any { it.description.contains("relocate", ignoreCase = true) && it.description.contains("drain", ignoreCase = true) }
        )

        // Inspect/verify, dispose, and conditional drain move must NOT need measurement
        for (task in plumbingTasks) {
            assertFalse("Non-dimensional plumbing task '${task.description}' must not need measurement", ScopeCostCalculator.taskNeedsDimension(task, Phases.PLUMBING))
        }
        val demoTask = cleaned.phases.first { it.id == Phases.DEMO }.items.first()
        assertFalse("Dispose task must not need measurement", ScopeCostCalculator.taskNeedsDimension(demoTask, Phases.DEMO))

        // Unmeasured dimensional drywall task MUST still need measurement
        val drywallTask = cleaned.phases.first { it.id == Phases.DRYWALL }.items.first()
        assertTrue("Unmeasured sqft drywall task must still need measurement", ScopeCostCalculator.taskNeedsDimension(drywallTask, Phases.DRYWALL))
    }

    // ── Fix 7 & Ryan's Ruling #5: Phase review ordering & LineSource label ───

    @Test
    fun fix7_phaseLinesOrderedLaborFirstThenMaterialsHighToLow_andSourceLabelsPresent() = runBlocking {
        val lines = listOf(
            EstimateLineEntity(id = "m1", estimateId = "e1", phase = Phases.DRYWALL, trade = "drywall", description = "Tape", qty = 1.0, unit = "roll", materialUnitCost = 5.0, materialTotal = 5.0, source = LineSource.COST_BOOK, sortOrder = 0),
            EstimateLineEntity(id = "m2", estimateId = "e1", phase = Phases.DRYWALL, trade = "drywall", description = "Drywall Panel", qty = 2.0, unit = "sheet", materialUnitCost = 22.0, materialTotal = 44.0, source = LineSource.CALCULATOR, sortOrder = 1),
            EstimateLineEntity(id = "l1", estimateId = "e1", phase = Phases.DRYWALL, trade = "drywall", description = "Labor", qty = 4.0, unit = "HRS", laborUnitCost = 55.0, laborTotal = 220.0, source = LineSource.CALCULATOR, sortOrder = 2)
        )

        val presented = EstimateMath.present(lines, emptyList(), DisplayMode.ITEMIZED, hideMarkup = false)
        val drywallLines = presented.phases.first { it.phase == Phases.DRYWALL }.lines
        assertEquals("Labour must be first in phase", "l1", drywallLines[0].id)
        assertEquals("Highest-priced material must come next", "m2", drywallLines[1].id)
        assertEquals("Lower-priced material must follow", "m1", drywallLines[2].id)

        assertEquals("Cost book", LineSource.displayLabel(LineSource.COST_BOOK))
        assertEquals("Formula", LineSource.displayLabel(LineSource.CALCULATOR))
        assertEquals("Model estimate", LineSource.displayLabel(LineSource.MODEL))
        assertEquals("Manual", LineSource.displayLabel(LineSource.MANUAL))
    }

    // ── Fix 8: Installed-rate price sanity detector & seed audit verification ─

    @Test
    fun fix8_priceSanityFlagsInstalledRateDrywallAndDrain_andCostBookSeedsAreMaterialOnly() {
        val drywallWarn = PriceSanity.installedRateWarning("Drywall patch", "sqft", 45.0)
        assertNotNull("Drywall patch at $45/sqft must trigger installed-rate sanity warning", drywallWarn)

        val drainWarn = PriceSanity.installedRateWarning("Shower drain assembly", "ea", 150.0)
        assertNotNull("Drain assembly at $150/ea must trigger installed-rate sanity warning", drainWarn)

        val normalDrywall = PriceSanity.installedRateWarning("1/2 in. Drywall Panel", "sheet", 18.50)
        assertNull("Normal $18.50/sheet drywall must not trigger warning", normalDrywall)

        val normalPvc = PriceSanity.installedRateWarning("2 in. PVC DWV Drain Pipe and Fittings Assortment", "lot", 49.20)
        assertNull("Normal $49.20 PVC drain assortment must not trigger warning", normalPvc)

        // Verify CostBookDefaults contains no installed-rate drywall ($45/sqft) or $150 drain seeds
        for (entry in CostBookDefaults.ENTRIES) {
            val seedWarn = PriceSanity.installedRateWarning(entry.canonicalName, entry.unit, entry.lastUnitCost)
            assertNull("CostBookDefaults seed '${entry.key}' (${entry.canonicalName} @ ${entry.lastUnitCost}/${entry.unit}) failed sanity check: $seedWarn", seedWarn)
        }
    }

    // ── End-to-End Shower Job Retest Acceptance Fixture ──────────────────────

    @Test
    fun acceptance_fullShowerRetestEndToEnd() = runBlocking {
        val rawScope = ScopeWorkflow(
            projectId = "r4-shower-e2e",
            projectName = "Corner Shower Stall Replacement",
            brief = "Remove existing fiberglass corner shower stall, protect bathroom floor, reuse existing mixing valve and supply lines, relocate drain if needed, install customer-supplied corner shower pan and enclosure, patch 5 sq ft drywall, paint 80 sq ft bathroom walls. 5 days.",
            phases = listOf(
                WorkflowPhase(
                    id = "site_prep_and_demolition",
                    name = "Site Prep And Demolition",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(phaseId = "site_prep_and_demolition", description = "Protect bathroom floor and surrounding areas", trade = "labor", qty = 0.0, unit = "lot", qtyKnown = false),
                        ScopeTaskItem(phaseId = "site_prep_and_demolition", description = "Remove existing fiberglass corner shower stall", trade = "demo", qty = 0.0, unit = "lot", qtyKnown = false),
                        ScopeTaskItem(phaseId = "site_prep_and_demolition", description = "Dispose of old shower components", trade = "demo", qty = 0.0, unit = "lot", qtyKnown = false)
                    )
                ),
                WorkflowPhase(
                    id = Phases.PLUMBING,
                    name = "Plumbing Rough-In",
                    order = 2,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.PLUMBING, description = "Disconnect and safely cap existing shower drain and supply lines", trade = "plumbing", qty = 0.0, unit = "lot", qtyKnown = false),
                        ScopeTaskItem(phaseId = Phases.PLUMBING, description = "Relocate shower drain if needed for new corner pan", trade = "plumbing", qty = 0.0, unit = "lot", qtyKnown = false),
                        ScopeTaskItem(phaseId = Phases.PLUMBING, description = "Reconnect and test mixing valve and supply lines", trade = "plumbing", qty = 0.0, unit = "lot", qtyKnown = false)
                    )
                ),
                WorkflowPhase(
                    id = Phases.DRYWALL,
                    name = "Drywall Patch",
                    order = 3,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.DRYWALL, description = "Patch drywall around shower opening", trade = "drywall", qty = 0.0, unit = "sqft", qtyKnown = false),
                        ScopeTaskItem(phaseId = Phases.DRYWALL, description = "Tape, mud, and sand drywall patch", trade = "drywall", qty = 0.0, unit = "lot", qtyKnown = false)
                    )
                ),
                WorkflowPhase(
                    id = "shower_enclosure_installation",
                    name = "Shower Enclosure Installation",
                    order = 4,
                    items = listOf(
                        ScopeTaskItem(phaseId = "shower_enclosure_installation", description = "Set and level customer-supplied corner shower pan", trade = "fixtures", qty = 1.0, unit = "ea", qtyKnown = true),
                        ScopeTaskItem(phaseId = "shower_enclosure_installation", description = "Install customer-supplied corner shower wall panels and glass enclosure", trade = "fixtures", qty = 1.0, unit = "ea", qtyKnown = true),
                        ScopeTaskItem(phaseId = "shower_enclosure_installation", description = "Install necessary hardware, including door hinges and handles", trade = "fixtures", qty = 1.0, unit = "lot", qtyKnown = true),
                        ScopeTaskItem(phaseId = "shower_enclosure_installation", description = "Apply silicone sealant along seams", trade = "fixtures", qty = 1.0, unit = "lot", qtyKnown = true)
                    )
                ),
                WorkflowPhase(
                    id = "finishing_and_painting",
                    name = "Finishing And Painting",
                    order = 5,
                    items = listOf(
                        ScopeTaskItem(phaseId = "finishing_and_painting", description = "Prime and paint bathroom walls", trade = "paint", qty = 0.0, unit = "lot", qtyKnown = false),
                        ScopeTaskItem(phaseId = "finishing_and_painting", description = "Final cleanup and walkthrough", trade = "paint", qty = 0.0, unit = "hrs", qtyKnown = false)
                    )
                )
            )
        )

        val effects = AnswerEffects(
            takeoff = mapOf(
                TakeoffKeys.DRYWALL_SQFT to 5.0,
                TakeoffKeys.PAINT_SQFT to 80.0,
                TakeoffKeys.DURATION_DAYS to 5.0
            ),
            flags = mapOf(
                "customer_supplied_fixtures" to true,
                "keep_valve" to true,
                "reuse_supply_lines" to true
            )
        )

        val approvedScope = ScopeGenerator.updateWithAnswers(rawScope, effects)
        val result = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "r4-shower-e2e",
            estimateId = "est-r4-shower-e2e",
            scope = approvedScope,
            costBookDao = SeededCostBookDao(),
            answerEffects = effects,
            durationDays = 5.0
        )

        val matLines = result.lines.filter { it.laborTotal == 0.0 && !it.unit.equals("HRS", ignoreCase = true) }
        val laborLines = result.lines.filter { it.unit.equals("HRS", ignoreCase = true) }

        // 1. Zero flooring underlayment / transition lines
        assertTrue(
            "Zero flooring materials expected, found: ${matLines.filter { PhaseBreakdownEngine.isFlooringMaterialLine(it.description) }}",
            matLines.none { PhaseBreakdownEngine.isFlooringMaterialLine(it.description) }
        )

        // 2. Zero whole pre-hung door lines
        assertTrue(
            "Zero whole door units expected, found: ${matLines.filter { ScopeCostCalculator.isDoorOrWindowUnitDescription(it.description) }}",
            matLines.none { ScopeCostCalculator.isDoorOrWindowUnitDescription(it.description) }
        )

        // 3. No 60-lb nail blowup and no duplicate joint compound
        val totalNails = matLines.filter { LineNamer.canonicalIncidentalKey(it.description) == "incidental_framing_nails" }.sumOf { it.qty }
        assertTrue("16d nails must be <= 5 lbs, got $totalNails", totalNails <= 5.0)
        val mudLines = matLines.filter { LineNamer.canonicalIncidentalKey(it.description) == "incidental_joint_compound" }
        assertTrue("Joint compound must not duplicate across phases, got ${mudLines.size}", mudLines.size <= 1)

        // 4. Customer-supplied shower unit is $0 and not "Price needed"
        val showerUnitLines = matLines.filter { it.phase == "shower_enclosure_installation" && it.description.contains("shower", ignoreCase = true) }
        assertTrue("Expected customer-supplied shower line", showerUnitLines.isNotEmpty())
        assertTrue(showerUnitLines.all { it.materialTotal == 0.0 && LineNamer.isCustomerSupplied(it.description) && !it.description.contains("price needed", ignoreCase = true) })

        // 5. Labour sums to 40 hrs (5 days) with no phase > 50%
        assertEquals(40.0, Money.round(laborLines.sumOf { it.qty }), 0.01)
        assertTrue("No phase may exceed 20 hrs (50%), got: ${laborLines.map { "${it.phase}=${it.qty}" }}", laborLines.all { it.qty <= 20.0 })

        // 6. Materials total materially below the broken $950 retest figure
        val totalMaterials = EstimateMath.subtotalMaterials(result.lines)
        assertTrue("Materials subtotal should be materially below $950, got $$totalMaterials", totalMaterials < 500.0)

        // 7. Customer copy phase-summary and itemized modes have identical grand totals
        val itemized = EstimateMath.present(result.lines, result.fees, DisplayMode.ITEMIZED, hideMarkup = false)
        val summary = EstimateMath.present(result.lines, result.fees, DisplayMode.PHASE_SUMMARY, hideMarkup = false)
        assertEquals(itemized.totals.grandTotal, summary.totals.grandTotal, 0.001)
        assertFalse("Quote must not be blocked by false unmeasured lines", itemized.hasUnmeasuredLines)
    }
}
