package com.dmgallery.campfire.estimator

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase6ClientSuppliedWasteAndFeesTest {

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

    @Test
    fun clientSuppliesFlooringZeroesPrimaryAndHonorsCompanionFlags() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p6_floor",
            projectName = "Client Supplied Flooring",
            brief = "Install 400 sqft LVP flooring, 2 days",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FLOORING,
                    name = "Flooring",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.FLOORING,
                            description = "Install 400 sqft LVP flooring",
                            trade = "carpenter",
                            qty = 400.0,
                            unit = "sqft"
                        )
                    )
                )
            )
        )

        // Case A: Client supplies flooring AND underlayment/transitions -> primary $0, companions $0, labor charged
        val resultA = ScopeCostCalculator.calculate(
            projectId = "p6_floor",
            estimateId = "e6_floor_a",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            answerEffects = AnswerEffects(
                takeoff = mapOf(TakeoffKeys.DURATION_DAYS to 2.0),
                flags = mapOf(
                    "client_supplies_materials" to true,
                    "client_supplies_underlayment" to true,
                    "client_supplies_transitions" to true
                )
            ),
            session = null
        )

        val primaryLineA = resultA.lines.first { it.description.contains("LVP", ignoreCase = true) }
        assertEquals("Primary flooring must be $0 when client supplied", 0.0, primaryLineA.materialTotal, 0.001)
        assertEquals("Labor for 2 days must still be billed (16 hrs)", 16.0, resultA.lines.filter { it.unit == "HRS" }.sumOf { it.qty }, 0.001)

        // Case B: Client supplies flooring, contractor supplies underlayment/transitions -> primary $0, underlayment charged ($ > 0)
        val resultB = ScopeCostCalculator.calculate(
            projectId = "p6_floor",
            estimateId = "e6_floor_b",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            answerEffects = AnswerEffects(
                takeoff = mapOf(TakeoffKeys.DURATION_DAYS to 2.0),
                flags = mapOf(
                    "client_supplies_materials" to true,
                    "client_supplies_underlayment" to false,
                    "client_supplies_transitions" to false
                )
            ),
            session = null
        )

        val primaryLineB = resultB.lines.first { it.description.contains("LVP", ignoreCase = true) }
        val underlaymentLineB = resultB.lines.first { it.description.contains("underlayment", ignoreCase = true) }
        assertEquals("Primary flooring must be $0 when client supplied", 0.0, primaryLineB.materialTotal, 0.001)
        assertTrue("Contractor-supplied underlayment must be charged ($ > 0)", underlaymentLineB.materialUnitCost > 0.0)
    }

    @Test
    fun wasteIsSingleStatedOverageAcrossFramingDrywallAndFlooring() {
        // 1. Drywall: 320 sqft -> ceil(320/32 * 1.10) = 11 sheets, wastePct = 0.0 (no extra 5%)
        val drywall = TradeFormulas.computeDrywall(320.0)
        val drywallSheet = drywall.first { it.unit == "sheet" }
        assertEquals(11.0, drywallSheet.qty, 0.001)
        assertEquals("Drywall sheet qty already includes 10% overage; wastePct must be 0.0", 0.0, drywallSheet.wastePct, 0.0001)

        // 2. Framing: studs already inflated x1.15 -> wastePct = 0.0; plates raw lf -> single 10% wastePct
        val framing = TradeFormulas.computeFramingWall(24.0)
        val studs = framing.first { it.unit == "ea" && it.description.contains("Stud", ignoreCase = true) }
        val plates = framing.first { it.unit == "lf" && it.description.contains("plate", ignoreCase = true) }
        assertEquals("Studs already include 15% overage; wastePct must be 0.0", 0.0, studs.wastePct, 0.0001)
        assertEquals("Plates use raw lf so single 10% wastePct applies", 0.10, plates.wastePct, 0.0001)

        // 3. Flooring: cartons already inflated x1.10 -> wastePct = 0.0; underlayment already inflated x1.05 -> wastePct = 0.0
        val flooring = TradeFormulas.computeFlooring(400.0)
        val cartons = flooring.first { it.unit == "carton" }
        val underlayment = flooring.first { it.unit == "roll" }
        assertEquals(22.0, cartons.qty, 0.001)
        assertEquals("Flooring cartons already include 10% overage; wastePct must be 0.0", 0.0, cartons.wastePct, 0.0001)
        assertEquals("Underlayment rolls already include 5% overage; wastePct must be 0.0", 0.0, underlayment.wastePct, 0.0001)
    }

    @Test
    fun unknownZeroPriceMaterialLineIsFlaggedAndMarkupTaxContingencyApply() = runBlocking {
        // Use a custom CostBookDao returning $0.00 to simulate an unknown-price material lookup
        val zeroCostBookDao = object : CostBookDao {
            override suspend fun get(key: String): CostBookEntity? = null
            override fun observeAll(): Flow<List<CostBookEntity>> = flowOf(emptyList())
            override suspend fun count(): Int = 0
            override suspend fun findByName(term: String): CostBookEntity? = CostBookEntity(
                key = "unknown.item",
                canonicalName = term,
                unit = "ea",
                trade = "carpenter",
                lastUnitCost = 0.0,
                medianUnitCost = 0.0
            )
            override suspend fun findByTrade(trade: String): CostBookEntity? = null
            override suspend fun getForTrade(trade: String): List<CostBookEntity> = emptyList()
            override suspend fun upsert(entry: CostBookEntity) {}
            override suspend fun upsertAll(entries: List<CostBookEntity>) {}
            override suspend fun deleteAll() {}
        }

        val workflow = ScopeWorkflow(
            projectId = "p6_fees",
            projectName = "Custom Trim & Fees",
            brief = "Install custom trim, 1 day",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FINISH_CARPENTRY,
                    name = "Finish Carpentry",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.FINISH_CARPENTRY, description = "Install 80 lf primed baseboard trim, no paint", trade = "carpenter", qty = 80.0, unit = "lf")
                    )
                )
            )
        )

        // 1. Unknown $0 price material line must be flagged with confidence=0.2 and "Price needed"
        val rawUnknownLine = EstimateLineEntity(
            id = "u1",
            estimateId = "e6_zero",
            phase = Phases.FINISH_CARPENTRY,
            trade = "carpenter",
            description = "Custom Milled Crown Profile",
            qty = 40.0,
            unit = "lf",
            materialUnitCost = 0.0,
            materialTotal = 0.0,
            confidence = 0.80
        )
        val flagged = PhaseBreakdownEngine.flagUnknownZeroPriceLine(rawUnknownLine)
        assertTrue("Unknown $0 line must be flagged with 'Price needed': ${flagged.description}", flagged.description.contains("Price needed", ignoreCase = true))
        assertTrue("Unknown $0 line must have low confidence <= 0.25: ${flagged.confidence}", flagged.confidence <= 0.25)

        // Client-supplied $0 line must NOT be falsely flagged as "Price needed"
        val clientLine = rawUnknownLine.copy(description = "Custom Milled Crown Profile - Client Supplied")
        val unflagged = PhaseBreakdownEngine.flagUnknownZeroPriceLine(clientLine)
        assertEquals(clientLine.description, unflagged.description)

        // 2. Markup (15%), Sales Tax (5.5%), and Contingency (10%) all wire through and apply to total
        val feeResult = ScopeCostCalculator.calculate(
            projectId = "p6_fees",
            estimateId = "e6_fees",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            answerEffects = AnswerEffects(
                takeoff = mapOf(
                    TakeoffKeys.DURATION_DAYS to 1.0,
                    TakeoffKeys.MARKUP_PCT to 0.15,
                    TakeoffKeys.TAX_PCT to 0.055,
                    TakeoffKeys.CONTINGENCY_PCT to 0.10
                )
            ),
            session = null
        )
        val mat = EstimateMath.subtotalMaterials(feeResult.lines)
        val lab = EstimateMath.subtotalLabor(feeResult.lines)
        val resolved = EstimateMath.resolveFees(feeResult.fees, mat, lab)
        val markup = resolved.first { it.kind == FeeKinds.MARKUP }
        val tax = resolved.first { it.kind == FeeKinds.TAX }
        val cont = resolved.first { it.kind == FeeKinds.CONTINGENCY }

        assertEquals(Money.round((mat + lab) * 0.15), markup.computedAmount, 0.01)
        assertEquals(Money.round(mat * 0.055), tax.computedAmount, 0.01)
        assertEquals(Money.round((mat + lab) * 0.10), cont.computedAmount, 0.01)
        val summary = EstimateMath.summarize(feeResult.lines, feeResult.fees)
        assertEquals(Money.round(mat + lab + markup.computedAmount + tax.computedAmount + cont.computedAmount), summary.grandTotal, 0.02)
    }
}
