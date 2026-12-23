package com.dmgallery.campfire.estimator

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase3SinglePricingEngineTest {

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

    private fun fakeWildLlmSession() = object : LlmSession {
        override suspend fun generate(
            system: String,
            user: String,
            maxTokens: Int,
            temperature: Double,
            imagePath: String?,
            thinking: Boolean
        ): String = """
            DURATION_HOURS: 99.0
            PHASE_HOURS: framing | 99.0
            MATERIAL: framing | Invented Gold Plated Studs | 100 | ea | 500.00 | false | none
        """.trimIndent()
    }

    @Test
    fun sameScopePricedWithSessionLoadedVsUnloadedGivesIdenticalTotal() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p3_same",
            projectName = "Interior Wall Framing",
            brief = "Frame two interior walls, 24 lf total, 1 day",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FRAMING,
                    name = "Framing",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.FRAMING, description = "Frame 24 lf interior partition walls", trade = "framing", qty = 24.0, unit = "lf")
                    )
                ),
                WorkflowPhase(
                    id = Phases.CLEANUP,
                    name = "Cleanup",
                    order = 2,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.CLEANUP, description = "Sweep work area and haul off-cuts", trade = "cleanup", qty = 1.0, unit = "lot")
                    )
                )
            )
        )

        val unloaded = ScopeCostCalculator.calculate(
            projectId = "p3_same",
            estimateId = "e3_unloaded",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            session = null
        )
        val loaded = ScopeCostCalculator.calculate(
            projectId = "p3_same",
            estimateId = "e3_loaded",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            session = fakeWildLlmSession()
        )

        val unloadedTotal = EstimateMath.summarize(unloaded.lines, unloaded.fees).grandTotal
        val loadedTotal = EstimateMath.summarize(loaded.lines, loaded.fees).grandTotal
        assertEquals("Grand total must be identical whether LLM session is loaded or null", unloadedTotal, loadedTotal, 0.001)
        assertEquals("Line count must be identical", unloaded.lines.size, loaded.lines.size)
        assertEquals("Descriptions must be identical", unloaded.lines.map { it.description }, loaded.lines.map { it.description })
    }

    @Test
    fun durationDaysIsLaborTruthAndUnknownDaysIsExplicitlyLabeled() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p3_days",
            projectName = "Multi-Phase Job",
            brief = "Hang drywall and paint room",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.DRYWALL,
                    name = "Drywall",
                    order = 1,
                    items = listOf(ScopeTaskItem(phaseId = Phases.DRYWALL, description = "Hang 320 sqft drywall", trade = "drywall", qty = 320.0, unit = "sqft"))
                ),
                WorkflowPhase(
                    id = Phases.PAINT,
                    name = "Paint",
                    order = 2,
                    items = listOf(ScopeTaskItem(phaseId = Phases.PAINT, description = "Paint 320 sqft walls", trade = "painter", qty = 320.0, unit = "sqft"))
                ),
                WorkflowPhase(
                    id = Phases.CLEANUP,
                    name = "Cleanup",
                    order = 3,
                    items = listOf(ScopeTaskItem(phaseId = Phases.CLEANUP, description = "Clean up work area", trade = "cleanup", qty = 1.0, unit = "lot"))
                )
            )
        )

        // 3 days -> exactly 24.0 labor hours
        val threeDay = ScopeCostCalculator.calculate(
            projectId = "p3_days",
            estimateId = "e3_3d",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            answerEffects = AnswerEffects(takeoff = mapOf(TakeoffKeys.DURATION_DAYS to 3.0)),
            session = null
        )
        assertEquals(24.0, threeDay.lines.filter { it.unit == "HRS" }.sumOf { it.qty }, 0.001)
        assertTrue(threeDay.lines.filter { it.unit == "HRS" }.all { it.description == "Labor" })

        // 1 day -> exactly 8.0 labor hours
        val oneDay = ScopeCostCalculator.calculate(
            projectId = "p3_days",
            estimateId = "e3_1d",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            answerEffects = AnswerEffects(takeoff = mapOf(TakeoffKeys.DURATION_DAYS to 1.0)),
            session = null
        )
        assertEquals(8.0, oneDay.lines.filter { it.unit == "HRS" }.sumOf { it.qty }, 0.001)

        // Unknown days -> explicitly labeled "Labor (est. from tasks — days not set)" and identical loaded vs unloaded
        val unknownUnloaded = ScopeCostCalculator.calculate(
            projectId = "p3_days",
            estimateId = "e3_unk_u",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            session = null
        )
        val unknownLoaded = ScopeCostCalculator.calculate(
            projectId = "p3_days",
            estimateId = "e3_unk_l",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            session = fakeWildLlmSession()
        )
        val laborLines = unknownUnloaded.lines.filter { it.unit == "HRS" }
        assertTrue(
            "Unknown-days labor lines must be explicitly labeled: ${laborLines.map { it.description }}",
            laborLines.all { it.description.contains("est. from tasks", ignoreCase = true) }
        )
        assertEquals(
            EstimateMath.summarize(unknownUnloaded.lines, unknownUnloaded.fees).grandTotal,
            EstimateMath.summarize(unknownLoaded.lines, unknownLoaded.fees).grandTotal,
            0.001
        )
    }

    @Test
    fun perTradeLaborRatesAndPerTradeOverrideWorkWithoutJobWideRate() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p3_rate",
            projectName = "Carpentry & Paint",
            brief = "Install trim and paint room, 1 day",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FINISH_CARPENTRY,
                    name = "Finish Carpentry",
                    order = 1,
                    items = listOf(ScopeTaskItem(phaseId = Phases.FINISH_CARPENTRY, description = "Install baseboard", trade = "finish_carpentry", qty = 80.0, unit = "lf"))
                ),
                WorkflowPhase(
                    id = Phases.PAINT,
                    name = "Paint",
                    order = 2,
                    items = listOf(ScopeTaskItem(phaseId = Phases.PAINT, description = "Paint walls", trade = "painter", qty = 200.0, unit = "sqft"))
                )
            )
        )

        // 1. Built-in per-trade rates apply by default (even if a legacy job.labor_rate key were passed, it is ignored)
        val builtInResult = ScopeCostCalculator.calculate(
            projectId = "p3_rate",
            estimateId = "e3_builtin",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            answerEffects = AnswerEffects(takeoff = mapOf(TakeoffKeys.DURATION_DAYS to 1.0, TakeoffKeys.LABOR_RATE to 85.0)),
            session = null
        )
        val builtInTrim = builtInResult.lines.first { it.phase == Phases.FINISH_CARPENTRY && it.unit == "HRS" }
        val builtInPaint = builtInResult.lines.first { it.phase == Phases.PAINT && it.unit == "HRS" }
        assertEquals("finish_carpentry must use built-in carpenter rate", EstimatorDefaults.RATE_CARPENTER, builtInTrim.laborUnitCost, 0.01)
        assertEquals("painter must use built-in painter rate", EstimatorDefaults.RATE_PAINTER, builtInPaint.laborUnitCost, 0.01)

        // 2. Per-trade painter override ($90/hr) changes painter lines ONLY,
        //    while finish_carpentry maps to carpenter ($65/hr, NOT painter!)
        val overrideResult = ScopeCostCalculator.calculate(
            projectId = "p3_rate",
            estimateId = "e3_override",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            answerEffects = AnswerEffects(
                takeoff = mapOf(
                    TakeoffKeys.DURATION_DAYS to 1.0,
                    "${TakeoffKeys.LABOR_RATE}.painter" to 90.0
                )
            ),
            session = null
        )
        val trimLabor = overrideResult.lines.first { it.phase == Phases.FINISH_CARPENTRY && it.unit == "HRS" }
        val paintLabor = overrideResult.lines.first { it.phase == Phases.PAINT && it.unit == "HRS" }
        assertEquals("finish_carpentry must use built-in carpenter rate ($65), not painter", EstimatorDefaults.RATE_CARPENTER, trimLabor.laborUnitCost, 0.01)
        assertEquals("painter must use per-trade override ($90)", 90.0, paintLabor.laborUnitCost, 0.01)
    }

    @Test
    fun sidingResolvesPanelsAndFastenersAndCoreTradesNeverFallThroughToGeneric() = runBlocking {
        // 1. Siding panels + galvanized siding fasteners (and mixed supply zeroes panels only)
        val sidingWf = ScopeWorkflow(
            projectId = "p3_siding",
            projectName = "Siding Build",
            brief = "Install siding on 64ft by 28ft new build",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.SIDING,
                    name = "Siding",
                    order = 1,
                    items = listOf(ScopeTaskItem(phaseId = Phases.SIDING, description = "Install exterior siding panels", trade = "siding", qty = 1850.0, unit = "sqft"))
                )
            )
        )
        val sidingResult = ScopeCostCalculator.calculate(
            projectId = "p3_siding",
            estimateId = "e3_siding",
            scope = sidingWf,
            costBookDao = EmptyCostBookDao(),
            answerEffects = AnswerEffects(flags = mapOf("mixed_material_supply" to true)),
            session = null
        )
        val panels = sidingResult.lines.firstOrNull { it.description.contains("Siding Panels", ignoreCase = true) }
        val fasteners = sidingResult.lines.firstOrNull { it.description.contains("Siding Fasteners", ignoreCase = true) }
        assertNotNull("Must emit Exterior Siding Panels", panels)
        assertNotNull("Must emit Galvanized Siding Fasteners", fasteners)
        assertEquals("Mixed supply must zero primary siding panels", 0.0, panels!!.materialTotal, 0.01)
        assertTrue("Mixed supply must keep contractor fasteners billable", fasteners!!.materialTotal > 0.0)
        assertFalse(
            "Must NOT fall through to generic 'Materials and supplies'",
            sidingResult.lines.any { it.description.equals("Materials and supplies", ignoreCase = true) }
        )

        // 2. Framing / Drywall / Paint / Flooring / Siding deterministic check: zero generic fallbacks
        val coreTradesWf = ScopeWorkflow(
            projectId = "p3_core",
            projectName = "Core Trades",
            brief = "Frame walls, hang drywall, paint walls, install LVP flooring, install siding",
            phases = listOf(
                WorkflowPhase(Phases.FRAMING, "Framing", 1, true, listOf(ScopeTaskItem(phaseId = Phases.FRAMING, description = "Frame 40 lf walls", trade = "framing", qty = 40.0, unit = "lf"))),
                WorkflowPhase(Phases.DRYWALL, "Drywall", 2, true, listOf(ScopeTaskItem(phaseId = Phases.DRYWALL, description = "Hang 320 sqft drywall", trade = "drywall", qty = 320.0, unit = "sqft"))),
                WorkflowPhase(Phases.PAINT, "Paint", 3, true, listOf(ScopeTaskItem(phaseId = Phases.PAINT, description = "Paint 320 sqft walls", trade = "painter", qty = 320.0, unit = "sqft"))),
                WorkflowPhase(Phases.FLOORING, "Flooring", 4, true, listOf(ScopeTaskItem(phaseId = Phases.FLOORING, description = "Install 300 sqft LVP flooring", trade = "carpenter", qty = 300.0, unit = "sqft"))),
                WorkflowPhase(Phases.SIDING, "Siding", 5, true, listOf(ScopeTaskItem(phaseId = Phases.SIDING, description = "Install 500 sqft siding", trade = "siding", qty = 500.0, unit = "sqft")))
            )
        )
        val coreResult = ScopeCostCalculator.calculate(
            projectId = "p3_core",
            estimateId = "e3_core",
            scope = coreTradesWf,
            costBookDao = EmptyCostBookDao(),
            session = null
        )
        assertFalse(
            "None of framing/drywall/paint/flooring/siding may fall through to generic 'Materials and supplies': ${coreResult.lines.map { it.description }}",
            coreResult.lines.any { it.description.contains("Materials and supplies", ignoreCase = true) }
        )
    }

    @Test
    fun removedItemsAreRespectedDeterministically() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p3_removed",
            projectName = "Siding No Trim",
            brief = "Install siding on house",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.SIDING,
                    name = "Siding",
                    order = 1,
                    isIncluded = true,
                    items = listOf(ScopeTaskItem(phaseId = Phases.SIDING, description = "Install exterior siding panels", trade = "siding", qty = 1000.0, unit = "sqft"))
                ),
                WorkflowPhase(
                    id = "exterior_trim",
                    name = "Corner Trim",
                    order = 2,
                    isIncluded = false,
                    items = listOf(ScopeTaskItem(phaseId = "exterior_trim", description = "Install corner trim and J-channel", trade = "siding", qty = 100.0, unit = "lf", isIncluded = false))
                )
            ),
            removedItems = listOf("Install corner trim and window jambs", "Install housewrap")
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "p3_removed",
            estimateId = "e3_removed",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            session = null
        )
        val descs = result.lines.map { it.description.lowercase() }
        assertFalse("Removed trim must NOT appear in deterministic estimate: $descs", descs.any { it.contains("trim") || it.contains("jamb") || it.contains("housewrap") })
        assertTrue("Active siding panels must still appear", descs.any { it.contains("siding panel") })
    }
}
