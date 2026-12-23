package com.dmgallery.campfire.estimator

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * PHASE 0 BASELINE REPRODUCTION (read-only audit, no behaviour changes)
 *
 * Reproduces current behaviour of the live estimator pipeline across three jobs:
 *  1. Framing interior walls
 *  2. Siding (both "Replace siding on one wall" and 64x28 new build)
 *  3. Trim-only (install primed baseboard, no paint, 80 lf, 1 day)
 */
class Phase0EstimatorBaselineTest {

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

    private fun stubSession(response: String) = object : LlmSession {
        override suspend fun generate(
            system: String,
            user: String,
            maxTokens: Int,
            temperature: Double,
            imagePath: String?,
            thinking: Boolean
        ): String = response
    }

    @Test
    fun baseline1_framingInteriorWalls() = runBlocking {
        val brief = "Frame two interior walls, 12 ft long, 8 ft high"
        val explicitTrades = ScopeGenerator.findExplicitTrades(brief)

        // Simulate model emitting framing + electrical gatekeeper
        val scopeResponse = """
            PHASE: framing | Interior Wall Framing
            - Frame two interior partition walls 12 ft long by 8 ft high (24 lf total) [Trade: framing] [Qty: 24] [Unit: lf]
            PHASE: cleanup | Site Cleanup
            - Sweep work area and haul off-cuts [Trade: cleanup] [Qty: 1] [Unit: lot]
            GATEKEEPER: electrical | Outlets or switches may be needed in new interior walls
        """.trimIndent()

        val workflow = ScopeGenerator.generate(
            projectId = "p0_framing",
            projectName = "Interior Wall Framing",
            brief = brief,
            photoPaths = listOf("/fake/photo1.jpg"),
            session = stubSession(scopeResponse),
            allowDeterministicFallback = false
        )

        val asksElectrical = workflow.gaps.any { it.id.contains("electrical", ignoreCase = true) || it.prompt.contains("electrical", ignoreCase = true) }

        val detResult = ScopeCostCalculator.calculate(
            projectId = "p0_framing",
            estimateId = "e0_framing_det",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            session = null
        )
        val detTotals = EstimateMath.totals(detResult.lines, EstimateMath.resolveFees(detResult.fees, EstimateMath.subtotalMaterials(detResult.lines), EstimateMath.subtotalLabor(detResult.lines)))

        val llmBreakdown = """
            DURATION_HOURS: 8.0
            PHASE_HOURS: framing | 7.0
            PHASE_HOURS: cleanup | 1.0
            CALCULATE: framing | framing_wall | 24 | lf
            NO_MATERIALS: cleanup
        """.trimIndent()
        val llmResult = ScopeCostCalculator.calculate(
            projectId = "p0_framing",
            estimateId = "e0_framing_llm",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            session = stubSession(llmBreakdown)
        )
        val llmTotals = EstimateMath.totals(llmResult.lines, EstimateMath.resolveFees(llmResult.fees, EstimateMath.subtotalMaterials(llmResult.lines), EstimateMath.subtotalLabor(llmResult.lines)))

        println("=== BASELINE 1: FRAMING INTERIOR WALLS ===")
        println("Explicit trades: $explicitTrades")
        println("Gaps (${workflow.gaps.size}): ${workflow.gaps.map { "${it.id}: ${it.prompt}" }}")
        println("Asks electrical? $asksElectrical")
        println("Phases: ${workflow.phases.map { "${it.id} (${it.name}) items=${it.items.size}" }}")
        println("Deterministic lines (${detResult.lines.size}), total=${detTotals.grandTotal} (mat=${detTotals.materials}, lab=${detTotals.labor}):")
        detResult.lines.forEach { println("  [${it.phase}] ${it.description} | qty=${it.qty} ${it.unit} | mat=${it.materialTotal} (waste=${it.wastePct}) | lab=${it.laborTotal}") }
        println("LLM lines (${llmResult.lines.size}), total=${llmTotals.grandTotal} (mat=${llmTotals.materials}, lab=${llmTotals.labor}):")
        llmResult.lines.forEach { println("  [${it.phase}] ${it.description} | qty=${it.qty} ${it.unit} | mat=${it.materialTotal} (waste=${it.wastePct}) | lab=${it.laborTotal}") }

        assertNotNull(workflow)
    }

    @Test
    fun baseline2_siding() = runBlocking {
        val briefOneWall = "Replace siding on one wall"
        val explicitOneWall = ScopeGenerator.findExplicitTrades(briefOneWall)
        val scopeResponseOneWall = """
            PHASE: siding | Siding Replacement
            - Remove damaged siding and install replacement siding on one exterior wall [Trade: siding] [Qty: 1] [Unit: lot]
            GATEKEEPER: electrical | Exterior outlets or lights may need mounting blocks
        """.trimIndent()
        val wfOneWall = ScopeGenerator.generate(
            projectId = "p0_siding_wall",
            projectName = "Siding Replacement",
            brief = briefOneWall,
            session = stubSession(scopeResponseOneWall),
            allowDeterministicFallback = false
        )

        val briefHouse = "Siding a new construction build, house is 64ft by 28ft, owner supplies all siding, I will supply fasteners."
        val explicitHouse = ScopeGenerator.findExplicitTrades(briefHouse)
        val scopeResponseHouse = """
            PHASE: siding | Siding Installation
            - Install owner-supplied siding on 64x28 new construction house [Trade: siding] [Qty: 1850] [Unit: sqft]
            PHASE: cleanup | Site Cleanup
            - Clean up job site and remove off-cuts [Trade: cleanup] [Qty: 1] [Unit: lot]
            CLARIFY: q_siding_type | What type of siding? | Affects fasteners and labor | Vinyl, Fiber cement, Wood | choice
            GATEKEEPER: electrical | Exterior outlets or lights may need blocks
        """.trimIndent()
        val wfHouse = ScopeGenerator.generate(
            projectId = "p0_siding_house",
            projectName = "New Construction Siding",
            brief = briefHouse,
            session = stubSession(scopeResponseHouse),
            allowDeterministicFallback = false
        )

        val detHouse = ScopeCostCalculator.calculate(
            projectId = "p0_siding_house",
            estimateId = "e0_siding_det",
            scope = wfHouse,
            costBookDao = EmptyCostBookDao(),
            session = null
        )
        val detHouseTotals = EstimateMath.totals(detHouse.lines, EstimateMath.resolveFees(detHouse.fees, EstimateMath.subtotalMaterials(detHouse.lines), EstimateMath.subtotalLabor(detHouse.lines)))

        println("=== BASELINE 2A: REPLACE SIDING ON ONE WALL ===")
        println("Explicit trades: $explicitOneWall")
        println("Gaps (${wfOneWall.gaps.size}): ${wfOneWall.gaps.map { "${it.id}: ${it.prompt}" }}")
        println("Asks electrical? ${wfOneWall.gaps.any { it.id.contains("electrical", ignoreCase = true) }}")

        println("=== BASELINE 2B: SIDING 64x28 NEW BUILD ===")
        println("Explicit trades: $explicitHouse")
        println("Gaps (${wfHouse.gaps.size}): ${wfHouse.gaps.map { "${it.id}: ${it.prompt}" }}")
        println("Asks electrical? ${wfHouse.gaps.any { it.id.contains("electrical", ignoreCase = true) }}")
        println("Deterministic lines (${detHouse.lines.size}), total=${detHouseTotals.grandTotal} (mat=${detHouseTotals.materials}, lab=${detHouseTotals.labor}):")
        detHouse.lines.forEach { println("  [${it.phase}] ${it.description} | qty=${it.qty} ${it.unit} | mat=${it.materialTotal} | lab=${it.laborTotal}") }

        assertNotNull(wfHouse)
    }

    @Test
    fun baseline3_trimOnlyPrimedBaseboardNoPaint() = runBlocking {
        val brief = "Install primed baseboard trim, no paint, 80 lf, 1 day"
        val explicit = ScopeGenerator.findExplicitTrades(brief)
        val scopeResponse = """
            PHASE: site_prep | Site Prep & Protection
            - Lay canvas drop cloths along work area [Trade: carpenter] [Qty: 1] [Unit: lot]
            PHASE: finish_carpentry | Baseboard Trim Installation
            - Measure, miter, and install 80 lf of pre-primed baseboard trim (no painting) [Trade: carpenter] [Qty: 80] [Unit: lf]
            PHASE: cleanup | Cleanup
            - Vacuum sawdust and remove scraps [Trade: cleanup] [Qty: 1] [Unit: lot]
        """.trimIndent()

        val workflow = ScopeGenerator.generate(
            projectId = "p0_trim",
            projectName = "Baseboard Trim Install",
            brief = brief,
            session = stubSession(scopeResponse),
            allowDeterministicFallback = false
        )

        val detResult = ScopeCostCalculator.calculate(
            projectId = "p0_trim",
            estimateId = "e0_trim_det",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            session = null
        )
        val detTotals = EstimateMath.totals(detResult.lines, EstimateMath.resolveFees(detResult.fees, EstimateMath.subtotalMaterials(detResult.lines), EstimateMath.subtotalLabor(detResult.lines)))

        val llmBreakdown = """
            DURATION_HOURS: 8.0
            PHASE_HOURS: site_prep | 1.0
            PHASE_HOURS: finish_carpentry | 6.0
            PHASE_HOURS: cleanup | 1.0
            NO_MATERIALS: site_prep
            MATERIAL: finish_carpentry | Pre-primed MDF Baseboard Trim 80 lf | 80 | lf | 2.50 | false | finish_carpentry
            NO_MATERIALS: cleanup
        """.trimIndent()
        val llmResult = ScopeCostCalculator.calculate(
            projectId = "p0_trim",
            estimateId = "e0_trim_llm",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            session = stubSession(llmBreakdown)
        )
        val llmTotals = EstimateMath.totals(llmResult.lines, EstimateMath.resolveFees(llmResult.fees, EstimateMath.subtotalMaterials(llmResult.lines), EstimateMath.subtotalLabor(llmResult.lines)))

        println("=== BASELINE 3: TRIM-ONLY (PRIMED BASEBOARD, NO PAINT, 80 LF, 1 DAY) ===")
        println("Explicit trades: $explicit")
        println("Gaps (${workflow.gaps.size}): ${workflow.gaps.map { "${it.id}: ${it.prompt}" }}")
        println("Deterministic lines (${detResult.lines.size}), total=${detTotals.grandTotal} (mat=${detTotals.materials}, lab=${detTotals.labor}):")
        detResult.lines.forEach { println("  [${it.phase}] ${it.description} | qty=${it.qty} ${it.unit} | unitMat=${it.materialUnitCost} | mat=${it.materialTotal} | lab=${it.laborTotal}") }
        println("LLM lines (${llmResult.lines.size}), total=${llmTotals.grandTotal} (mat=${llmTotals.materials}, lab=${llmTotals.labor}):")
        llmResult.lines.forEach { println("  [${it.phase}] ${it.description} | qty=${it.qty} ${it.unit} | unitMat=${it.materialUnitCost} | mat=${it.materialTotal} | lab=${it.laborTotal}") }

        assertNotNull(workflow)
    }
}
