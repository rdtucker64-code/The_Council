package com.dmgallery.campfire.estimator

import com.dmgallery.campfire.estimator.pdf.EstimateCsvExporter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Round Six regression suite covering:
 *  - Fix 1: Ryan's central labour rate table, keyword collision ordering, mixed-trade blended phase rate, overrides
 *  - Fix 2: Editable markup (default 15% on materials, 3 modes + $0), proportional phase-labour folding, exact cent rounding, clean internal audit
 *  - Fix 3: Summary vs Itemized presentation & CSV identical totals, zero markup row on customer copies
 *  - Acceptance: Round Five shower fixture sanity with Round Six rules
 */
class EstimatorRoundSixRegressionTest {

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

    // ── Fix 1: Ryan's Central Labour Rate Table ──────────────────────────────

    @Test
    fun fix1_centralRateTableDefaultsMatchRyanRates() {
        // Low-skill: $55/hr (demo, drywall, painting)
        assertEquals(55.0, TaskLibrary.rateForTask(task(Phases.DEMO, "Remove old shower stall", "demo"), Phases.DEMO), 0.001)
        assertEquals(55.0, TaskLibrary.rateForTask(task(Phases.DRYWALL, "Patch drywall around shower", "drywall"), Phases.DRYWALL), 0.001)
        assertEquals(55.0, TaskLibrary.rateForTask(task(Phases.PAINT, "Paint bathroom walls", "painter"), Phases.PAINT), 0.001)

        // Carpentry: $67.50/hr (carpentry, framing, enclosure install)
        assertEquals(67.50, TaskLibrary.rateForTask(task(Phases.FRAMING, "Frame interior wall", "carpenter"), Phases.FRAMING), 0.001)
        assertEquals(67.50, TaskLibrary.rateForTask(task("general_labor", "Install new corner shower stall enclosure components", "labor"), "general_labor"), 0.001)

        // Plumbing, electrical, fussy (cabinet refinishing): $75/hr
        assertEquals(75.0, TaskLibrary.rateForTask(task(Phases.PLUMBING, "Relocate shower drain", "plumber"), Phases.PLUMBING), 0.001)
        assertEquals(75.0, TaskLibrary.rateForTask(task(Phases.ELECTRICAL, "Install GFCI outlet", "electrician"), Phases.ELECTRICAL), 0.001)
        assertEquals(75.0, TaskLibrary.rateForTask(task(Phases.FINISH_CARPENTRY, "Cabinet refinishing and fine finish", "carpenter"), Phases.FINISH_CARPENTRY), 0.001)

        // General / unknown: $65/hr
        assertEquals(65.0, TaskLibrary.rateForTask(task("misc_phase", "Coordinate site access", "general"), "misc_phase"), 0.001)
        assertEquals(65.0, TaskLibrary.rateForTrade("unknown_trade"), 0.001)
    }

    @Test
    fun fix1_keywordCollisionOrdering() {
        // 1. Cabinet refinishing is fussy ($75) BEFORE generic cabinet/carpentry ($67.50)
        val refinishTask = task("kitchen", "Cabinet refinishing on kitchen uppers and lowers", "general")
        val cabinetInstallTask = task("kitchen", "Install new base cabinets and trim", "general")
        assertEquals(75.0, TaskLibrary.rateForTask(refinishTask, "kitchen"), 0.001)
        assertEquals(67.50, TaskLibrary.rateForTask(cabinetInstallTask, "kitchen"), 0.001)

        // 2. Plumbing/electrical terms must NOT be overridden by carpentry words in the same task
        val plumbWithFraming = task("rough_in", "Move shower drain and PEX supply through wall framing studs", "general")
        val elecWithFraming = task("rough_in", "Run electrical wiring and GFCI outlet box in stud framing", "general")
        assertEquals(75.0, TaskLibrary.rateForTask(plumbWithFraming, "rough_in"), 0.001)
        assertEquals(75.0, TaskLibrary.rateForTask(elecWithFraming, "rough_in"), 0.001)

        // 3. Demo/paint/drywall terms must NOT override an explicit plumbing/electrical trade
        val demoPlumb = task("rough_in", "Demo old drain pipe and clean debris", "plumber")
        val patchElec = task("rough_in", "Remove old breaker panel and patch drywall opening", "electrician")
        assertEquals(75.0, TaskLibrary.rateForTask(demoPlumb, "rough_in"), 0.001)
        assertEquals(75.0, TaskLibrary.rateForTask(patchElec, "rough_in"), 0.001)
    }

    @Test
    fun fix1_mixedTradePhaseComputesBlendedEffectiveRate() = runBlocking {
        // A single "rough_in" phase containing equal-hour tasks: 4 hrs plumbing ($75) + 4 hrs drywall ($55)
        // Expected blended labour: 4*75 + 4*55 = $520.00, effective rate = $65.00/hr
        val scope = ScopeWorkflow(
            projectId = "r6-mixed",
            projectName = "Mixed Rough-In",
            brief = "Mixed rough-in phase, 1 day",
            phases = listOf(
                WorkflowPhase(
                    id = "rough_in",
                    name = "Rough In",
                    order = 1,
                    items = listOf(
                        task("rough_in", "Relocate drain line", "plumber", 4.0, "hrs"),
                        task("rough_in", "Patch drywall opening", "drywall", 4.0, "hrs")
                    )
                )
            )
        )

        val result = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "r6-mixed",
            estimateId = "est-r6-mixed",
            scope = scope,
            costBookDao = SeededCostBookDao(),
            durationDays = 1.0
        )

        val laborLine = result.lines.first { it.unit.equals("HRS", ignoreCase = true) }
        assertEquals(8.0, laborLine.qty, 0.01)
        assertEquals(520.0, laborLine.laborTotal, 0.02)
        assertEquals(65.0, laborLine.laborUnitCost, 0.02)
        assertTrue("Blended rate must lie strictly between $55 and $75", laborLine.laborUnitCost in 55.01..74.99)
    }

    @Test
    fun fix1_rateOverridesAndExplicitZeroMarkupFeedNewEstimatesWithoutRewritingSavedLines() = runBlocking {
        val scope = ScopeWorkflow(
            projectId = "r6-override",
            projectName = "Override Test",
            brief = "Paint bathroom walls 80 sqft, 1 day",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.PAINT,
                    name = "Painting",
                    order = 1,
                    items = listOf(task(Phases.PAINT, "Paint bathroom walls", "painter", 80.0, "sqft"))
                )
            )
        )

        // Saved estimate priced at Ryan's defaults ($55/hr painter, 15% materials markup)
        val saved = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "r6-override",
            estimateId = "est-saved",
            scope = scope,
            costBookDao = SeededCostBookDao(),
            durationDays = 1.0
        )
        val savedLabor = saved.lines.first { it.unit == "HRS" }
        assertEquals(55.0, savedLabor.laborUnitCost, 0.01)
        assertEquals(0.15, saved.fees.first { it.kind == FeeKinds.MARKUP }.ratePct, 0.001)

        // New estimate with Ryan's edited profile rate ($62/hr painter) and explicit 0% default markup
        val newEst = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "r6-override",
            estimateId = "est-new",
            scope = scope,
            costBookDao = SeededCostBookDao(),
            answerEffects = AnswerEffects(
                takeoff = mapOf(
                    "${TakeoffKeys.LABOR_RATE}.painter" to 62.0,
                    TakeoffKeys.MARKUP_PCT to 0.0
                )
            ),
            durationDays = 1.0
        )
        val newLabor = newEst.lines.first { it.unit == "HRS" }
        assertEquals("New estimate must use overridden painter rate", 62.0, newLabor.laborUnitCost, 0.01)
        assertEquals("Explicit 0% markup must be honored on new estimate", 0.0, newEst.fees.first { it.kind == FeeKinds.MARKUP }.ratePct, 0.001)

        // Saved estimate's already-stored lines & fees remain untouched
        assertEquals(55.0, savedLabor.laborUnitCost, 0.01)
        assertEquals(0.15, saved.fees.first { it.kind == FeeKinds.MARKUP }.ratePct, 0.001)
    }

    // ── Fix 2: Editable Markup, Default 15% on Materials, Folded Into Phase Labour ──

    @Test
    fun fix2_defaultMarkup15PctOnMaterialsOnly_457_53Produces68_63() {
        val lines = listOf(
            EstimateLineEntity(id = "l1", estimateId = "e1", phase = Phases.PLUMBING, trade = "plumber", description = "Labor", qty = 10.0, unit = "HRS", laborUnitCost = 75.0, laborTotal = 750.0, sortOrder = 0),
            EstimateLineEntity(id = "m1", estimateId = "e1", phase = Phases.PLUMBING, trade = "plumber", description = "PVC Drain Pipe", qty = 1.0, unit = "lot", materialUnitCost = 200.0, materialTotal = 200.0, sortOrder = 1),
            EstimateLineEntity(id = "l2", estimateId = "e1", phase = Phases.PAINT, trade = "painter", description = "Labor", qty = 10.0, unit = "HRS", laborUnitCost = 55.0, laborTotal = 550.0, sortOrder = 2),
            EstimateLineEntity(id = "m2", estimateId = "e1", phase = Phases.PAINT, trade = "painter", description = "Paint & Sundries", qty = 1.0, unit = "lot", materialUnitCost = 257.53, materialTotal = 257.53, sortOrder = 3)
        )
        val fees = EstimateMath.defaultFees("e1")

        val pres = EstimateMath.present(lines, fees, DisplayMode.PHASE_SUMMARY, hideMarkup = true)
        assertEquals("Materials must stay $457.53", 457.53, pres.totals.materials, 0.001)
        assertEquals("Pre-markup labour must stay $1,300.00", 1300.0, pres.preMarkupLabor, 0.001)
        assertEquals("15% of $457.53 materials = $68.63 exact", 68.63, pres.markupAmount, 0.001)
        assertEquals("Total labour includes folded markup ($1,368.63)", 1368.63, pres.totals.labor, 0.001)
        assertEquals("Sum of phase markup shares must equal $68.63 exact", 68.63, Money.round(pres.phases.sumOf { it.markupShare }), 0.001)
        assertEquals("Sum of phase labours must equal $1,368.63 exact", 1368.63, Money.round(pres.phases.sumOf { it.labor }), 0.001)
        assertEquals("Grand total must count markup exactly once", 1826.16, pres.totals.grandTotal, 0.001)

        // Customer copies must have ZERO markup line and ZERO rolledUpHiddenFees for markup
        assertTrue("Customer feesAsShown must contain no Markup row", pres.feesAsShown.none { it.label.contains("markup", ignoreCase = true) })
        assertEquals("Customer rolledUpHiddenFees must be $0.00 for markup", 0.0, pres.rolledUpHiddenFees, 0.001)
    }

    @Test
    fun fix2_allThreeMarkupModesAndZeroMarkup() {
        val lines = listOf(
            EstimateLineEntity(id = "l1", estimateId = "e2", phase = Phases.FRAMING, trade = "carpenter", description = "Labor", qty = 10.0, unit = "HRS", laborUnitCost = 67.50, laborTotal = 675.0, sortOrder = 0),
            EstimateLineEntity(id = "m1", estimateId = "e2", phase = Phases.FRAMING, trade = "carpenter", description = "Lumber", qty = 10.0, unit = "ea", materialUnitCost = 20.0, materialTotal = 200.0, sortOrder = 1)
        )

        // Mode 1: % of materials (15% of $200 = $30)
        val m1 = listOf(EstimateFeeEntity(id = "f1", estimateId = "e2", kind = FeeKinds.MARKUP, label = "Markup", ratePct = 0.15, flatAmount = 0.0, appliesTo = "materials", hiddenFromCustomer = true))
        val p1 = EstimateMath.present(lines, m1, DisplayMode.ITEMIZED, hideMarkup = true)
        assertEquals(30.0, p1.markupAmount, 0.001)
        assertEquals(905.0, p1.totals.grandTotal, 0.001)

        // Mode 2: % of materials + labour (10% of $875 = $87.50)
        val m2 = listOf(EstimateFeeEntity(id = "f1", estimateId = "e2", kind = FeeKinds.MARKUP, label = "Markup", ratePct = 0.10, flatAmount = 0.0, appliesTo = "subtotal", hiddenFromCustomer = true))
        val p2 = EstimateMath.present(lines, m2, DisplayMode.ITEMIZED, hideMarkup = true)
        assertEquals(87.50, p2.markupAmount, 0.001)
        assertEquals(962.50, p2.totals.grandTotal, 0.001)

        // Mode 3: Flat dollar amount ($125.00)
        val m3 = listOf(EstimateFeeEntity(id = "f1", estimateId = "e2", kind = FeeKinds.MARKUP, label = "Markup", ratePct = 0.0, flatAmount = 125.0, appliesTo = "subtotal", hiddenFromCustomer = true))
        val p3 = EstimateMath.present(lines, m3, DisplayMode.ITEMIZED, hideMarkup = true)
        assertEquals(125.0, p3.markupAmount, 0.001)
        assertEquals(1000.0, p3.totals.grandTotal, 0.001)

        // Zero markup leaves totals unchanged
        val m0 = listOf(EstimateFeeEntity(id = "f1", estimateId = "e2", kind = FeeKinds.MARKUP, label = "Markup", ratePct = 0.0, flatAmount = 0.0, appliesTo = "materials", hiddenFromCustomer = true))
        val p0 = EstimateMath.present(lines, m0, DisplayMode.ITEMIZED, hideMarkup = true)
        assertEquals(0.0, p0.markupAmount, 0.001)
        assertEquals(875.0, p0.totals.grandTotal, 0.001)

        // Changing markup never mutates material prices or labour hours
        assertEquals(200.0, p3.totals.materials, 0.001)
        assertEquals(10.0, p3.phases.first().lines.first { it.unit == "HRS" }.qty, 0.001)
    }

    @Test
    fun fix2_markupDistributionRoundingSumsExactlyAcrossPhases() {
        // $100.00 flat markup split across 3 equal phases -> 33.33 + 33.33 + 33.34 = 100.00 exact
        val shares = EstimateMath.distributeMarkupToPhases(
            listOf(Phases.DEMO to 500.0, Phases.DRYWALL to 500.0, Phases.PAINT to 500.0),
            100.0
        )
        assertEquals(100.0, Money.round(shares.values.sum()), 0.0001)
        assertEquals(3, shares.size)
        assertTrue(shares.values.all { it == 33.33 || it == 33.34 })
    }

    @Test
    fun fix2_internalLabourAuditKeepsPreMarkupLabourSeparateFromMarkup() {
        val lines = listOf(
            EstimateLineEntity(id = "l1", estimateId = "e3", phase = Phases.PLUMBING, trade = "plumber", description = "Labor", qty = 4.0, unit = "HRS", laborUnitCost = 75.0, laborTotal = 300.0, sortOrder = 0),
            EstimateLineEntity(id = "m1", estimateId = "e3", phase = Phases.PLUMBING, trade = "plumber", description = "Drain kit", qty = 1.0, unit = "lot", materialUnitCost = 100.0, materialTotal = 100.0, sortOrder = 1)
        )
        val fees = EstimateMath.defaultFees("e3") // 15% of $100 = $15.00
        val pres = EstimateMath.present(lines, fees, DisplayMode.ITEMIZED, hideMarkup = true)

        // Internal review reads pre-markup labour from raw lines / preMarkupLabor ($300 @ $75/hr)
        assertEquals(300.0, pres.preMarkupLabor, 0.001)
        assertEquals(15.0, pres.markupAmount, 0.001)
        assertEquals(300.0, pres.phases.first().preMarkupLabor, 0.001)
        assertEquals(315.0, pres.phases.first().labor, 0.001)
        // Raw labor line inside phase.lines stays pre-markup ($300 @ $75/hr) for Ryan's audit
        val rawLaborLine = pres.phases.first().lines.first { it.unit == "HRS" }
        assertEquals(75.0, rawLaborLine.laborUnitCost, 0.001)
        assertEquals(300.0, rawLaborLine.laborTotal, 0.001)
    }

    // ── Fix 3: Summary vs Itemized Identical Totals (Presentation & CSV) ─────

    @Test
    fun fix3_summaryVsItemizedPresentationAndCsvHaveIdenticalTotals() {
        val lines = listOf(
            EstimateLineEntity(id = "l1", estimateId = "e4", phase = Phases.DRYWALL, trade = "drywall", description = "Labor", qty = 6.0, unit = "HRS", laborUnitCost = 55.0, laborTotal = 330.0, sortOrder = 0),
            EstimateLineEntity(id = "m1", estimateId = "e4", phase = Phases.DRYWALL, trade = "drywall", description = "Drywall Panel", qty = 1.0, unit = "sheet", materialUnitCost = 18.50, materialTotal = 18.50, sortOrder = 1),
            EstimateLineEntity(id = "m2", estimateId = "e4", phase = Phases.DRYWALL, trade = "drywall", description = "Joint Compound", qty = 1.0, unit = "ea", materialUnitCost = 9.00, materialTotal = 9.00, sortOrder = 2),
            EstimateLineEntity(id = "l2", estimateId = "e4", phase = Phases.PAINT, trade = "painter", description = "Labor", qty = 4.0, unit = "HRS", laborUnitCost = 55.0, laborTotal = 220.0, sortOrder = 3),
            EstimateLineEntity(id = "m3", estimateId = "e4", phase = Phases.PAINT, trade = "painter", description = "Paint", qty = 1.0, unit = "gal", materialUnitCost = 44.18, materialTotal = 44.18, sortOrder = 4)
        )
        val fees = listOf(
            EstimateFeeEntity(id = "f1", estimateId = "e4", kind = FeeKinds.MARKUP, label = "Markup", ratePct = 0.15, appliesTo = "materials", hiddenFromCustomer = true),
            EstimateFeeEntity(id = "f2", estimateId = "e4", kind = FeeKinds.TAX, label = "Sales Tax", ratePct = 0.055, appliesTo = "materials", hiddenFromCustomer = false)
        )

        val summaryPres = EstimateMath.present(lines, fees, DisplayMode.PHASE_SUMMARY, hideMarkup = true)
        val itemizedPres = EstimateMath.present(lines, fees, DisplayMode.ITEMIZED, hideMarkup = true)

        assertEquals(summaryPres.totals.materials, itemizedPres.totals.materials, 0.001)
        assertEquals(summaryPres.totals.labor, itemizedPres.totals.labor, 0.001)
        assertEquals(summaryPres.totals.visibleFees, itemizedPres.totals.visibleFees, 0.001)
        assertEquals(summaryPres.totals.grandTotal, itemizedPres.totals.grandTotal, 0.001)
        for (i in summaryPres.phases.indices) {
            assertEquals(summaryPres.phases[i].materials, itemizedPres.phases[i].materials, 0.001)
            assertEquals(summaryPres.phases[i].labor, itemizedPres.phases[i].labor, 0.001)
        }

        // CSV summary and itemized totals must match each other and include markup inside phase labour
        val project = ProjectEntity(id = "p4", name = "Test Client", createdAt = 0L, updatedAt = 0L)
        val est = EstimateEntity(id = "e4", projectId = "p4", createdAt = 0L)
        val csvSummary = EstimateCsvExporter.export(project, est, lines, fees = fees, displayMode = DisplayMode.PHASE_SUMMARY)
        val csvItemized = EstimateCsvExporter.export(project, est, lines, fees = fees, displayMode = DisplayMode.ITEMIZED)

        fun sumCsvTotals(csv: String): Double = csv.lines().drop(1).filter { it.isNotBlank() }.sumOf { row ->
            // Column 7 (0-indexed) is Total (before Project_Breakdown which may be quoted)
            val cols = row.split(",")
            cols[7].toDouble()
        }
        val expectedPhaseSum = Money.round(summaryPres.totals.materials + summaryPres.totals.labor)
        assertEquals("Summary CSV must include markup and match phase totals", expectedPhaseSum, Money.round(sumCsvTotals(csvSummary)), 0.01)
        assertEquals("Itemized CSV must match Summary CSV total", expectedPhaseSum, Money.round(sumCsvTotals(csvItemized)), 0.01)
        assertFalse("Summary CSV must not contain a separate Markup row", csvSummary.contains(",Markup,", ignoreCase = true))
        assertFalse("Itemized CSV must not contain a separate Markup row", csvItemized.contains(",Markup,", ignoreCase = true))
    }

    // ── Acceptance: Round Five Shower Fixture Sanity under Round Six Rules ───

    @Test
    fun acceptance_roundSixShowerFixtureSanity() = runBlocking {
        val brief =
            "Remove and replace customer-supplied corner shower stall. Reuse mixing valve and supply lines. " +
                "Move drain if necessary. Patch drywall around corner shower stall. Paint affected walls."
        val scope = ScopeWorkflow(
            projectId = "r6-shower",
            projectName = "Corner Shower Round Six",
            brief = brief,
            phases = listOf(
                WorkflowPhase(
                    id = Phases.PLUMBING, name = "Plumbing", order = 1,
                    items = listOf(
                        task(Phases.PLUMBING, "Install new shower pan/base as per manufacturer specifications", "plumber", 1.0, "ea"),
                        task(Phases.PLUMBING, "Move shower drain connection as necessary to align with new shower pan/base", "plumber", 1.0, "ea")
                    )
                ),
                WorkflowPhase(
                    id = "general_labor", name = "General Labor", order = 2,
                    items = listOf(
                        task("general_labor", "Install new corner shower stall enclosure components, ensuring proper leveling and alignment", "labor", 1.0, "ea"),
                        task("general_labor", "Secure shower enclosure to wall framing and shower pan using appropriate fasteners", "labor", 1.0, "ea"),
                        task("general_labor", "Install necessary hardware, including shower door hinges and handles", "labor", 1.0, "ea"),
                        task("general_labor", "Remove all protective coverings and clean the work area", "labor", 1.0, "hrs")
                    )
                ),
                WorkflowPhase(
                    id = Phases.DRYWALL, name = "Drywall", order = 3,
                    items = listOf(
                        task(Phases.DRYWALL, "Patch drywall around the area where the shower stall was removed, ensuring smooth transitions", "drywall", 8.0, "sqft"),
                        task(Phases.DRYWALL, "Apply joint compound and sand patched areas to match existing wall finish", "drywall", 1.0, "hrs"),
                        task(Phases.DRYWALL, "Apply primer to all patched and repaired wall surfaces", "drywall", 80.0, "sqft")
                    )
                ),
                WorkflowPhase(
                    id = Phases.PAINT, name = "Painting", order = 4,
                    items = listOf(
                        task(Phases.PAINT, "Apply finish coat of paint to all patched and repaired wall surfaces", "painter", 80.0, "sqft")
                    )
                )
            )
        )

        val result = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "r6-shower",
            estimateId = "est-r6-shower",
            scope = scope,
            costBookDao = SeededCostBookDao(),
            answerEffects = AnswerEffects(
                takeoff = mapOf(TakeoffKeys.DURATION_DAYS to 5.0),
                flags = mapOf("drain_relocate" to true, "keep_valve" to true, "reuse_supply_lines" to true)
            ),
            durationDays = 5.0
        )

        val mats = result.lines.filter { !it.unit.equals("HRS", ignoreCase = true) && it.laborTotal == 0.0 }
        val pan = mats.firstOrNull { it.description.contains("shower pan", ignoreCase = true) }
        val enclosure = mats.firstOrNull { it.description.contains("enclosure", ignoreCase = true) && !it.description.contains("fastener", ignoreCase = true) }
        assertNotNull(pan)
        assertNotNull(enclosure)
        assertEquals(0.0, pan!!.materialTotal, 0.001)
        assertEquals(0.0, enclosure!!.materialTotal, 0.001)
        assertTrue(LineNamer.isCustomerSupplied(pan.description))
        assertTrue(LineNamer.isCustomerSupplied(enclosure.description))

        // Default markup is 15% of materials only
        val pres = EstimateMath.present(result.lines, result.fees, DisplayMode.PHASE_SUMMARY, hideMarkup = true)
        val expectedMarkup = Money.round(pres.totals.materials * 0.15)
        assertEquals("Default markup must be 15% of materials only", expectedMarkup, pres.markupAmount, 0.01)

        // Ryan's rates applied: Plumbing $75, Drywall $55, Paint $55
        val plumbLabor = result.lines.first { it.phase == Phases.PLUMBING && it.unit == "HRS" }
        val drywallLabor = result.lines.first { it.phase == Phases.DRYWALL && it.unit == "HRS" }
        val paintLabor = result.lines.first { it.phase == Phases.PAINT && it.unit == "HRS" }
        assertEquals(75.0, plumbLabor.laborUnitCost, 0.01)
        assertEquals(55.0, drywallLabor.laborUnitCost, 0.01)
        assertEquals(55.0, paintLabor.laborUnitCost, 0.01)
    }

    companion object {
        private const val CARPENTRY_FALLBACK = Phases.FRAMING
    }
}
