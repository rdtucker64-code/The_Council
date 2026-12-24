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
 * Round Five regression suite. Uses Ryan's ACTUAL retest task wording (verbatim from his
 * screenshots) — none of the tasks say "customer-supplied"; only the brief does.
 */
class EstimatorRoundFiveRegressionTest {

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

    private class StubLlmSession(private val reply: String) : LlmSession {
        override suspend fun generate(
            system: String,
            user: String,
            maxTokens: Int,
            temperature: Double,
            imagePath: String?,
            thinking: Boolean
        ): String = reply
    }

    private val retestBrief =
        "Remove and replace customer-supplied corner shower stall. Reuse mixing valve and supply lines. " +
            "Move drain if necessary. Patch drywall around corner shower stall. Paint affected walls."

    private fun task(phase: String, desc: String, trade: String, qty: Double, unit: String) =
        ScopeTaskItem(phaseId = phase, description = desc, trade = trade, qty = qty, unit = unit, qtyKnown = true)

    /** Ryan's retest scope, verbatim task wording and phases. */
    private fun retestScope(brief: String = retestBrief) = ScopeWorkflow(
        projectId = "r5-retest",
        projectName = "Corner Shower Retest",
        brief = brief,
        phases = listOf(
            WorkflowPhase(
                id = "plumbing", name = "Plumbing", order = 1,
                items = listOf(
                    task("plumbing", "Install new shower pan/base as per manufacturer specifications", "plumber", 1.0, "ea"),
                    task("plumbing", "Move shower drain connection as necessary to align with new shower pan/base", "plumber", 1.0, "ea")
                )
            ),
            WorkflowPhase(
                id = "general_labor", name = "General Labor", order = 2,
                items = listOf(
                    task("general_labor", "Install new corner shower stall enclosure components, ensuring proper leveling and alignment", "labor", 1.0, "ea"),
                    task("general_labor", "Secure shower enclosure to wall framing and shower pan using appropriate fasteners", "labor", 1.0, "ea"),
                    task("general_labor", "Install necessary hardware, including shower door hinges and handles", "labor", 1.0, "ea"),
                    task("general_labor", "Install shower curtain rod and curtain", "labor", 1.0, "ea"),
                    task("general_labor", "Remove all protective coverings and clean the work area", "labor", 1.0, "hrs")
                )
            ),
            WorkflowPhase(
                id = "drywall", name = "Drywall", order = 3,
                items = listOf(
                    task("drywall", "Patch drywall around the area where the shower stall was removed, ensuring smooth transitions", "drywall", 8.0, "sqft"),
                    task("drywall", "Apply joint compound and sand patched areas to match existing wall finish", "drywall", 1.0, "hrs"),
                    task("drywall", "Apply primer to all patched and repaired wall surfaces", "drywall", 80.0, "sqft")
                )
            ),
            WorkflowPhase(
                id = "painting", name = "Painting", order = 4,
                items = listOf(
                    task("painting", "Apply finish coat of paint to all patched and repaired wall surfaces", "painter", 80.0, "sqft")
                )
            )
        )
    )

    private suspend fun price(
        scope: ScopeWorkflow,
        effects: AnswerEffects = AnswerEffects(takeoff = mapOf(TakeoffKeys.DURATION_DAYS to 5.0)),
        session: LlmSession? = null
    ) = PhaseBreakdownEngine.breakdownAndPrice(
        projectId = scope.projectId,
        estimateId = "est-${scope.projectId}",
        scope = scope,
        costBookDao = SeededCostBookDao(),
        session = session,
        answerEffects = effects,
        durationDays = effects.takeoff[TakeoffKeys.DURATION_DAYS]
    )

    private fun materialLines(lines: List<EstimateLineEntity>) =
        lines.filter { !it.unit.equals("HRS", ignoreCase = true) && it.laborTotal == 0.0 }

    // ── Fix 1: Customer-supplied survives scope handoff regardless of task wording ──

    @Test
    fun fix1_showerPanTaskWithoutCustomerWording_zeroAndLabelledCustomerSupplied() = runBlocking {
        val llmReply = """
            TAKEOFF: plumbing | Fiberglass shower pan | 1 | ea | shower pan | major | 350.00
            TAKEOFF: general_labor | Corner shower stall enclosure kit | 1 | ea | shower enclosure | major | 450.00
        """.trimIndent()

        val result = price(
            scope = retestScope(),
            effects = AnswerEffects(takeoff = mapOf(TakeoffKeys.DURATION_DAYS to 5.0)),
            session = StubLlmSession(llmReply)
        )
        val mats = materialLines(result.lines)

        val pan = mats.firstOrNull { it.description.contains("shower pan", ignoreCase = true) }
        assertNotNull("Expected shower pan line in: ${mats.map { it.description }}", pan)
        assertEquals("Customer-supplied pan must be $0.00", 0.0, pan!!.materialUnitCost, 0.001)
        assertEquals("Customer-supplied pan total must be $0.00", 0.0, pan.materialTotal, 0.001)
        assertTrue("Pan must be labelled Customer supplied: ${pan.description}", LineNamer.isCustomerSupplied(pan.description))
        assertFalse("Pan must not say Price needed: ${pan.description}", pan.description.contains("price needed", ignoreCase = true))
        assertFalse("Pan must not be priceUnverified", pan.priceUnverified)

        val enclosure = mats.firstOrNull {
            it.description.contains("enclosure", ignoreCase = true) &&
                !it.description.contains("fastener", ignoreCase = true)
        }
        assertNotNull("Expected shower enclosure line in: ${mats.map { it.description }}", enclosure)
        assertEquals("Customer-supplied enclosure must be $0.00", 0.0, enclosure!!.materialUnitCost, 0.001)
        assertEquals("Customer-supplied enclosure total must be $0.00", 0.0, enclosure.materialTotal, 0.001)
        assertTrue("Enclosure must be labelled Customer supplied: ${enclosure.description}", LineNamer.isCustomerSupplied(enclosure.description))
        assertFalse("Enclosure must not say Price needed", enclosure.description.contains("price needed", ignoreCase = true))
    }

    @Test
    fun fix1_enclosureOfflineWithoutCustomerWording_zeroAndFastenersStillCharged() = runBlocking {
        val result = price(retestScope(), AnswerEffects(takeoff = mapOf(TakeoffKeys.DURATION_DAYS to 5.0)), session = null)
        val mats = materialLines(result.lines)

        val pan = mats.firstOrNull { it.description.contains("shower pan", ignoreCase = true) }
        val enclosure = mats.firstOrNull { it.description.contains("shower stall enclosure", ignoreCase = true) }
        assertNotNull("Expected shower pan line", pan)
        assertNotNull("Expected shower enclosure line", enclosure)
        assertEquals(0.0, pan!!.materialTotal, 0.001)
        assertEquals(0.0, enclosure!!.materialTotal, 0.001)
        assertTrue(LineNamer.isCustomerSupplied(pan.description))
        assertTrue(LineNamer.isCustomerSupplied(enclosure.description))

        // Ryan's ruling: fasteners & hardware are still charged
        val fasteners = mats.firstOrNull { it.description.contains("fasteners", ignoreCase = true) }
        assertNotNull("Fasteners line must still be present", fasteners)
        assertTrue("Fasteners must still be charged (> $0)", fasteners!!.materialTotal > 0.0)
    }

    @Test
    fun fix1_briefLevelSupplyWinsForFlooringAndAppliances() = runBlocking {
        val floorScope = ScopeWorkflow(
            projectId = "r5-floor",
            projectName = "Flooring Brief Supply",
            brief = "Install customer-supplied LVP flooring in living room.",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FLOORING, name = "Flooring", order = 1,
                    items = listOf(task(Phases.FLOORING, "Install vinyl plank flooring per manufacturer specs", "carpenter", 200.0, "sqft"))
                )
            )
        )
        val floorResult = price(floorScope, AnswerEffects(takeoff = mapOf(TakeoffKeys.DURATION_DAYS to 2.0)))
        val lvp = materialLines(floorResult.lines).firstOrNull { it.description.contains("LVP", ignoreCase = true) || it.description.contains("vinyl plank", ignoreCase = true) }
        assertNotNull("Expected LVP line", lvp)
        assertEquals("Brief-level customer-supplied flooring must be $0", 0.0, lvp!!.materialTotal, 0.001)
        assertTrue("LVP must be labelled Customer supplied: ${lvp.description}", LineNamer.isCustomerSupplied(lvp.description))

        val applianceScope = ScopeWorkflow(
            projectId = "r5-app",
            projectName = "Appliance Brief Supply",
            brief = "Install homeowner-supplied dishwasher in kitchen.",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FIXTURES, name = "Appliances", order = 1,
                    items = listOf(task(Phases.FIXTURES, "Install dishwasher and connect water and drain", "plumber", 1.0, "ea"))
                )
            )
        )
        val appResult = price(
            applianceScope,
            AnswerEffects(takeoff = mapOf(TakeoffKeys.DURATION_DAYS to 1.0)),
            session = StubLlmSession("TAKEOFF: fixtures | Built-in Dishwasher | 1 | ea | dishwasher | major | 650.00")
        )
        val dishwasher = materialLines(appResult.lines).firstOrNull { it.description.contains("dishwasher", ignoreCase = true) }
        assertNotNull("Expected dishwasher line", dishwasher)
        assertEquals("Brief-level homeowner-supplied dishwasher must be $0", 0.0, dishwasher!!.materialTotal, 0.001)
        assertTrue("Dishwasher must be labelled Customer supplied: ${dishwasher.description}", LineNamer.isCustomerSupplied(dishwasher.description))
    }

    @Test
    fun fix1_negative_contractorSuppliedBriefNeverZeroesPrimaries() = runBlocking {
        val contractorBrief =
            "Contractor supplies new corner shower stall and paint. Remove and replace corner shower stall. Paint affected walls."
        val result = price(
            scope = retestScope(brief = contractorBrief),
            effects = AnswerEffects(takeoff = mapOf(TakeoffKeys.DURATION_DAYS to 5.0)),
            session = StubLlmSession("TAKEOFF: plumbing | Fiberglass shower pan | 1 | ea | shower pan | major | 350.00")
        )
        val mats = materialLines(result.lines)

        val pan = mats.firstOrNull { it.description.contains("shower pan", ignoreCase = true) }
        assertNotNull("Expected shower pan line", pan)
        assertTrue("Contractor-supplied shower pan must be billed (> $0), got ${pan!!.materialTotal}", pan.materialTotal > 0.0)
        assertFalse("Contractor-supplied shower pan must not be labelled customer supplied", LineNamer.isCustomerSupplied(pan.description))

        val paint = mats.firstOrNull { it.description.contains("latex paint", ignoreCase = true) }
        assertNotNull("Expected finish paint line", paint)
        assertTrue("Contractor-supplied paint must be billed (> $0)", paint!!.materialTotal > 0.0)
    }

    @Test
    fun fix1_negative_customerSuppliedFixtureClauseDoesNotZeroDrywallOrPaint() = runBlocking {
        val result = price(retestScope(), AnswerEffects(takeoff = mapOf(TakeoffKeys.DURATION_DAYS to 5.0)))
        val mats = materialLines(result.lines)

        val drywallSheet = mats.firstOrNull { it.unit == "sheet" }
        val primer = mats.firstOrNull { it.description.contains("primer", ignoreCase = true) && !it.description.contains("pvc", ignoreCase = true) }
        val paint = mats.firstOrNull { it.description.contains("latex paint", ignoreCase = true) }

        assertNotNull("Drywall sheet must exist", drywallSheet)
        assertNotNull("Primer must exist", primer)
        assertNotNull("Finish paint must exist", paint)
        assertTrue("Drywall sheet must be billed (> $0), got ${drywallSheet!!.materialTotal}", drywallSheet.materialTotal > 0.0)
        assertTrue("Primer must be billed (> $0), got ${primer!!.materialTotal}", primer.materialTotal > 0.0)
        assertTrue("Finish paint must be billed (> $0), got ${paint!!.materialTotal}", paint.materialTotal > 0.0)
        assertFalse(LineNamer.isCustomerSupplied(drywallSheet.description))
        assertFalse(LineNamer.isCustomerSupplied(primer.description))
        assertFalse(LineNamer.isCustomerSupplied(paint.description))
    }

    // ── Fix 2: Package quantities — smallest sensible whole package ─────────

    @Test
    fun fix2_retestPatchAndPaint_smallestSensibleWholePackages() = runBlocking {
        val result = price(retestScope(), AnswerEffects(takeoff = mapOf(TakeoffKeys.DURATION_DAYS to 5.0)))
        val mats = materialLines(result.lines)

        val sheets = mats.filter { it.unit == "sheet" }
        assertEquals("8 sq ft patch must bill exactly 1 drywall sheet, got: ${sheets.map { "${it.description}=${it.qty}" }}", 1.0, sheets.sumOf { it.qty }, 0.01)

        val compounds = mats.filter { LineNamer.canonicalIncidentalKey(it.description) == "incidental_joint_compound" }
        assertEquals("Expected 1 compound line, got: ${compounds.map { it.description }}", 1, compounds.size)
        assertEquals("8 sq ft patch must bill 1 small tub of compound", 1.0, compounds.first().qty, 0.01)
        assertTrue("8 sq ft patch should use 1 qt tub, not 4.5 gal bucket: ${compounds.first().description}", compounds.first().description.contains("1 qt", ignoreCase = true))

        val tapes = mats.filter { LineNamer.canonicalIncidentalKey(it.description) == "incidental_joint_tape" }
        assertEquals("8 sq ft patch must bill 1 joint tape roll", 1.0, tapes.sumOf { it.qty }, 0.01)

        val screws = mats.filter { LineNamer.canonicalIncidentalKey(it.description) == "incidental_drywall_screws" }
        assertEquals("8 sq ft patch must bill 1 lb drywall screws", 1.0, screws.sumOf { it.qty }, 0.01)
        assertTrue("Screw line must name 1 lb box: ${screws.first().description}", screws.first().description.contains("1 lb box", ignoreCase = true))

        val sponges = mats.filter { LineNamer.canonicalIncidentalKey(it.description) == "incidental_sanding" }
        assertEquals("8 sq ft patch must bill 1 sanding sponge", 1.0, sponges.sumOf { it.qty }, 0.01)

        val primers = mats.filter { LineNamer.canonicalIncidentalKey(it.description) == "incidental_primer" }
        assertEquals("80 sq ft paint must bill max 1 gal primer, got: ${primers.map { "${it.phase}:${it.qty}" }}", 1.0, primers.sumOf { it.qty }, 0.01)

        val brushes = mats.filter { LineNamer.canonicalIncidentalKey(it.description) == "incidental_paint_brushes" }
        assertEquals("80 sq ft paint must bill 1 brush", 1.0, brushes.sumOf { it.qty }, 0.01)

        val rollers = mats.filter { LineNamer.canonicalIncidentalKey(it.description) == "incidental_paint_rollers" }
        assertEquals("80 sq ft paint must bill 1 roller-cover pack", 1.0, rollers.sumOf { it.qty }, 0.01)

        val maskingTapes = mats.filter { LineNamer.canonicalIncidentalKey(it.description) == "incidental_painters_tape" }
        assertEquals("80 sq ft paint must bill 1 masking tape roll", 1.0, maskingTapes.sumOf { it.qty }, 0.01)

        // Ensure "where the shower stall was removed" did not inject trash bags into Drywall
        assertTrue(
            "Drywall patch must not emit contractor trash bags: ${mats.filter { it.phase == "drywall" }.map { it.description }}",
            mats.none { it.phase == "drywall" && it.description.contains("trash bag", ignoreCase = true) }
        )
    }

    @Test
    fun fix2_nailLineNamesStateItemAndRetailBoxSize() = runBlocking {
        // Small blocking task -> 1 lb box, never "30 lb box or bulk"
        val blockingScope = ScopeWorkflow(
            projectId = "r5-nails",
            projectName = "Blocking Nails",
            brief = "Add framing blocking between studs",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FRAMING, name = "Framing", order = 1,
                    items = listOf(task(Phases.FRAMING, "Add wood blocking between studs", "carpenter", 1.0, "lot"))
                )
            )
        )
        val blockingResult = price(blockingScope, AnswerEffects(takeoff = mapOf(TakeoffKeys.DURATION_DAYS to 1.0)))
        val blockingNails = materialLines(blockingResult.lines).firstOrNull { LineNamer.canonicalIncidentalKey(it.description) == "incidental_framing_nails" }
        assertNotNull("Expected 16d framing nails line", blockingNails)
        assertEquals(1.0, blockingNails!!.qty, 0.01)
        assertTrue("Small blocking nails must state 1 lb box: ${blockingNails.description}", blockingNails.description.contains("1 lb box", ignoreCase = true))
        assertFalse("Must never say '30 lb box or bulk' on a 1 lb line: ${blockingNails.description}", blockingNails.description.contains("30 lb", ignoreCase = true))
        assertEquals("Whole package must have 0% waste surcharge", 0.0, blockingNails.wastePct, 0.0001)

        // Large wall framing (100 lf -> 25 lb need -> 30 lb box)
        val wallScope = ScopeWorkflow(
            projectId = "r5-wall",
            projectName = "100 lf Wall Framing",
            brief = "Frame 100 linear ft interior wall",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FRAMING, name = "Framing", order = 1,
                    items = listOf(task(Phases.FRAMING, "Frame 100 lf partition wall", "carpenter", 100.0, "lf"))
                )
            )
        )
        val wallResult = price(wallScope, AnswerEffects(takeoff = mapOf(TakeoffKeys.DURATION_DAYS to 2.0)))
        val wallNails = materialLines(wallResult.lines).firstOrNull { LineNamer.canonicalIncidentalKey(it.description) == "incidental_framing_nails" }
        assertNotNull("Expected 16d framing nails line for 100 lf wall", wallNails)
        assertEquals("25 lb need -> 30 lb retail box", 30.0, wallNails!!.qty, 0.01)
        assertTrue("Large framing nails must state 30 lb box: ${wallNails.description}", wallNails.description.contains("30 lb box", ignoreCase = true))
    }

    @Test
    fun fix2_largeDrywallJob_scalesToMultipleSheetsAndPackages() = runBlocking {
        val largeScope = ScopeWorkflow(
            projectId = "r5-large-dw",
            projectName = "Large Drywall Room",
            brief = "Hang and finish 400 sq ft drywall",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.DRYWALL, name = "Drywall", order = 1,
                    items = listOf(task(Phases.DRYWALL, "Hang and finish 400 sq ft drywall on walls", "drywall", 400.0, "sqft"))
                )
            )
        )
        val result = price(largeScope, AnswerEffects(takeoff = mapOf(TakeoffKeys.DURATION_DAYS to 2.0)))
        val mats = materialLines(result.lines)

        val sheets = mats.firstOrNull { it.unit == "sheet" }
        assertNotNull(sheets)
        assertEquals("400 sq ft drywall -> 14 sheets", 14.0, sheets!!.qty, 0.01)

        val screws = mats.firstOrNull { LineNamer.canonicalIncidentalKey(it.description) == "incidental_drywall_screws" }
        assertNotNull(screws)
        assertEquals("14 sheets * 0.3 = 4.2 lb (+5% = 4.41 lb) -> 5 lb box", 5.0, screws!!.qty, 0.01)
        assertTrue("Expected 5 lb box label: ${screws.description}", screws.description.contains("5 lb box", ignoreCase = true))

        val compound = mats.firstOrNull { LineNamer.canonicalIncidentalKey(it.description) == "incidental_joint_compound" }
        assertNotNull(compound)
        assertTrue("400 sq ft drywall must scale up to 4.5 gal bucket(s): ${compound!!.description}", compound.description.contains("4.5 gal", ignoreCase = true))
        assertTrue("400 sq ft drywall needs >= 2 buckets (14 * 0.375 = 5.25 gal)", compound.qty >= 2.0)

        val tape = mats.firstOrNull { LineNamer.canonicalIncidentalKey(it.description) == "incidental_joint_tape" }
        assertNotNull(tape)
        assertEquals("14 sheets -> 2 rolls of tape", 2.0, tape!!.qty, 0.01)
    }

    @Test
    fun fix2_wastePushesToNextPackageOnlyWhenConsumptionExceedsOnePackage() {
        // 0.5 lb + 5% waste = 0.525 lb -> still fits in 1 lb box (qty 1.0, never 2)
        val under = PackageSizing.finalize(
            CalcLine(
                phase = Phases.DRYWALL, trade = "drywall",
                description = "1-1/4 in. coarse-thread drywall screws",
                qty = 0.5, unit = "lbs", materialUnitCost = 4.25, wastePct = 0.05, packageKind = "screws_lbs"
            )
        )
        assertEquals(1.0, under.qty, 0.01)
        assertTrue(under.description.contains("1 lb box", ignoreCase = true))
        assertEquals(0.0, under.wastePct, 0.0001)

        // 1.0 lb + 5% waste = 1.05 lb -> genuinely exceeds 1 lb box -> 2 x 1 lb box (2.0 lbs)
        val over = PackageSizing.finalize(
            CalcLine(
                phase = Phases.DRYWALL, trade = "drywall",
                description = "1-1/4 in. coarse-thread drywall screws",
                qty = 1.0, unit = "lbs", materialUnitCost = 4.25, wastePct = 0.05, packageKind = "screws_lbs"
            )
        )
        assertEquals(2.0, over.qty, 0.01)
        assertEquals(0.0, over.wastePct, 0.0001)
    }

    // ── Full Shower Retest Acceptance (Ryan's verbatim tasks + brief + 5 days) ──

    @Test
    fun acceptance_fullShowerRetestVerbatimTasksAndBrief() = runBlocking {
        val llmReply = """
            TAKEOFF: plumbing | Fiberglass shower pan | 1 | ea | shower pan | major | 350.00
            TAKEOFF: general_labor | Corner shower stall enclosure kit | 1 | ea | shower enclosure | major | 450.00
        """.trimIndent()
        val result = price(
            scope = retestScope(),
            effects = AnswerEffects(
                takeoff = mapOf(TakeoffKeys.DURATION_DAYS to 5.0),
                flags = mapOf("drain_relocate" to true, "keep_valve" to true, "reuse_supply_lines" to true)
            ),
            session = StubLlmSession(llmReply)
        )

        val mats = materialLines(result.lines)
        val labor = result.lines.filter { it.unit.equals("HRS", ignoreCase = true) }

        // 1. Customer-supplied pan & enclosure are $0 and labelled Customer supplied
        val pan = mats.firstOrNull { it.description.contains("shower pan", ignoreCase = true) }
        val enclosure = mats.firstOrNull { it.description.contains("enclosure", ignoreCase = true) && !it.description.contains("fastener", ignoreCase = true) }
        assertNotNull(pan)
        assertNotNull(enclosure)
        assertEquals(0.0, pan!!.materialTotal, 0.001)
        assertEquals(0.0, enclosure!!.materialTotal, 0.001)
        assertTrue(LineNamer.isCustomerSupplied(pan.description))
        assertTrue(LineNamer.isCustomerSupplied(enclosure.description))

        // 2. Materials subtotal materially below Ryan's $888.70 retest (expect roughly $250-$550 without dump fee)
        val matSubtotal = EstimateMath.subtotalMaterials(result.lines)
        assertTrue("Materials total must be materially below $888.70 (and > $100), got $$matSubtotal", matSubtotal in 100.0..600.0)

        // 3. Labour = 40 hrs (5 days), no phase > 50%
        assertEquals(40.0, Money.round(labor.sumOf { it.qty }), 0.01)
        assertTrue("No phase may exceed 20 hrs (50%)", labor.all { it.qty <= 20.0 })

        // 4. Customer copy itemized vs phase summary identical grand total
        val itemized = EstimateMath.present(result.lines, result.fees, DisplayMode.ITEMIZED, hideMarkup = false)
        val summary = EstimateMath.present(result.lines, result.fees, DisplayMode.PHASE_SUMMARY, hideMarkup = false)
        assertEquals(itemized.totals.grandTotal, summary.totals.grandTotal, 0.001)
    }
}
