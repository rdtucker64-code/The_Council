package com.dmgallery.campfire.estimator

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase5IncidentalsAndOwnedToolsTest {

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
    fun trimOnlyPrimedBaseboardNoPaintAddsNoSandingBlockNoTarpNoDropCloth() = runBlocking {
        val brief = "Install primed baseboard trim, no paint, 80 lf, 1 day"
        val workflow = ScopeWorkflow(
            projectId = "p5_trim",
            projectName = "Baseboard Trim Install",
            brief = brief,
            phases = listOf(
                WorkflowPhase(
                    id = Phases.SITEPREP,
                    name = "Site Prep",
                    order = 1,
                    items = listOf(ScopeTaskItem(phaseId = Phases.SITEPREP, description = "Lay canvas drop cloths along work area", trade = "carpenter", qty = 1.0, unit = "lot"))
                ),
                WorkflowPhase(
                    id = Phases.FINISH_CARPENTRY,
                    name = "Finish Carpentry",
                    order = 2,
                    items = listOf(ScopeTaskItem(phaseId = Phases.FINISH_CARPENTRY, description = "Measure, miter, and install 80 lf of pre-primed baseboard trim (no painting)", trade = "carpenter", qty = 80.0, unit = "lf"))
                ),
                WorkflowPhase(
                    id = Phases.CLEANUP,
                    name = "Cleanup",
                    order = 3,
                    items = listOf(ScopeTaskItem(phaseId = Phases.CLEANUP, description = "Vacuum sawdust and remove scraps", trade = "cleanup", qty = 1.0, unit = "lot"))
                )
            )
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "p5_trim",
            estimateId = "e5_trim",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            session = null
        )

        val descs = result.lines.map { it.description.lowercase() }
        assertFalse("Must NOT add sanding block on primed no-paint trim: $descs", descs.any { it.contains("sanding") })
        assertFalse("Must NOT add wood filler/putty on primed no-paint trim: $descs", descs.any { it.contains("putty") || it.contains("wood filler") })
        assertFalse("Must NOT add drop cloth on trim-only job: $descs", descs.any { it.contains("drop cloth") })
        assertFalse("Must NOT add tarp on trim-only job: $descs", descs.any { it.contains("tarp") })
        assertTrue("Must still include finish brad nails for installing baseboard: $descs", descs.any { it.contains("brad nail") })
        assertEquals("1 day must bill exactly 8.0 labor hours", 8.0, result.lines.filter { it.unit == "HRS" }.sumOf { it.qty }, 0.001)
    }

    @Test
    fun paintJobContainsNoDropClothLinesAndHandlesTapeAndRollers() = runBlocking {
        val brief = "Paint a room, 400 sqft, 2 days"
        val workflow = ScopeWorkflow(
            projectId = "p5_paint",
            projectName = "Room Painting",
            brief = brief,
            phases = listOf(
                WorkflowPhase(
                    id = Phases.SITEPREP,
                    name = "Site Prep",
                    order = 1,
                    items = listOf(ScopeTaskItem(phaseId = Phases.SITEPREP, description = "Lay drop cloths over floor", trade = "painter", qty = 1.0, unit = "lot"))
                ),
                WorkflowPhase(
                    id = Phases.PAINT,
                    name = "Paint",
                    order = 2,
                    items = listOf(ScopeTaskItem(phaseId = Phases.PAINT, description = "Prime and paint 400 sqft interior walls", trade = "painter", qty = 400.0, unit = "sqft"))
                )
            )
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "p5_paint",
            estimateId = "e5_paint",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            session = null
        )
        val descs = result.lines.map { it.description.lowercase() }
        assertFalse("Paint job must NOT contain any drop cloth or tarp material line", descs.any { it.contains("drop cloth") || it.contains("tarp") })
        assertTrue("Paint job must contain painter's tape", descs.any { it.contains("tape") })
        assertTrue("Paint job must contain paint roller cover sleeves", descs.any { it.contains("roller") })

        val totals = EstimateMath.summarize(result.lines, result.fees)
        val presentation = EstimateMath.present(result.lines, result.fees, DisplayMode.ITEMIZED, false)
        assertEquals(totals.grandTotal, presentation.totals.grandTotal, 0.001)
    }

    @Test
    fun unfinishedSandedTrimStillGetsSandingBlockAndBareTrimKeywordAloneDoesNotTriggerBundle() {
        val unfinished = TradeRelations.findIncidentalItems("Sand and stain unfinished oak baseboard trim", Phases.FINISH_CARPENTRY, 80.0, "lf")
        assertTrue("Unfinished sanded trim must include sanding block", unfinished.any { it.description.contains("sanding block", ignoreCase = true) })
        assertTrue("Unfinished sanded trim must include wood filler", unfinished.any { it.description.contains("wood filler", ignoreCase = true) })

        val bareMention = TradeRelations.findIncidentalItems("Inspect existing trim alignment", "inspection", 1.0, "lot")
        assertTrue("Bare 'trim' mention without install/finish signal must NOT trigger finish carpentry bundle: $bareMention", bareMention.isEmpty())
    }
}
