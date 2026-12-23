package com.dmgallery.campfire.estimator

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EstimatorClarifierAndRatesRefinementTest {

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
    fun newEstimateBriefAndPhotosOnlyAsksDaysAndPerTradeMeasurements() = runBlocking {
        val workflow = ScopeGenerator.generate(
            projectId = "ref_1",
            projectName = "Living Room Flooring",
            brief = "Install LVP flooring in living room and repaint walls",
            takeoff = emptyMap(),
            photoPaths = listOf("/storage/emulated/0/DCIM/living_room.jpg"),
            session = null
        )

        val durQ = workflow.gaps.firstOrNull { it.id == "q_duration" }
        assertNotNull("Brief + photos only must ask q_duration in clarifier", durQ)
        assertTrue("q_duration must allow custom user input", durQ!!.allowCustom)
        assertTrue("q_duration must mark an AI/scope-proposed recommendation", durQ.options.any { it.isRecommended })

        assertTrue(
            "Must ask for floor area under FLOOR_SQFT: ${workflow.gaps.map { it.id to it.targetKey }}",
            workflow.gaps.any { it.targetKey == TakeoffKeys.FLOOR_SQFT }
        )
        assertTrue(
            "Must ask for paint area separately under PAINT_SQFT: ${workflow.gaps.map { it.id to it.targetKey }}",
            workflow.gaps.any { it.targetKey == TakeoffKeys.PAINT_SQFT }
        )
    }

    @Test
    fun durationProposedFromScopeAndPickingOrTypingCustomDrivesExactLaborHours() = runBlocking {
        val largeScope = ScopeWorkflow(
            projectId = "ref_dur",
            projectName = "Drywall & Paint",
            brief = "Hang drywall and paint entire room",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.DRYWALL,
                    name = "Drywall",
                    order = 1,
                    items = listOf(ScopeTaskItem(phaseId = Phases.DRYWALL, description = "Hang 600 sqft drywall", trade = "drywall", qty = 600.0, unit = "sqft"))
                ),
                WorkflowPhase(
                    id = Phases.PAINT,
                    name = "Paint",
                    order = 2,
                    items = listOf(ScopeTaskItem(phaseId = Phases.PAINT, description = "Paint 600 sqft walls", trade = "painter", qty = 600.0, unit = "sqft"))
                )
            )
        )

        val baselineDays = ScopeGenerator.computeBaselineDays(largeScope.phases)
        assertTrue("Baseline days must be derived from scope tasks (> 0)", baselineDays > 0.0)
        val qDur = ScopeGenerator.makeDurationQuestion(baselineDays)
        val recommended = qDur.options.firstOrNull { it.isRecommended }
        assertNotNull("q_duration must offer a recommended option matching AI/scope baseline", recommended)
        assertEquals(baselineDays, recommended!!.numeric!!, 0.001)
        assertTrue("q_duration must allow custom days entry", qDur.allowCustom)

        // Picking 3 days -> exactly 24.0 labor hours
        val picked3Effects = QuestionEngine.apply(
            questions = listOf(qDur),
            answers = mapOf("q_duration" to Answer("dur_3d"))
        )
        assertEquals(3.0, picked3Effects.takeoff[TakeoffKeys.DURATION_DAYS]!!, 0.001)
        val picked3Cost = ScopeCostCalculator.calculate(
            projectId = "ref_dur",
            estimateId = "e_3d",
            scope = largeScope,
            costBookDao = EmptyCostBookDao(),
            answerEffects = picked3Effects,
            session = null
        )
        assertEquals(24.0, picked3Cost.lines.filter { it.unit == "HRS" }.sumOf { it.qty }, 0.001)

        // Typing custom 4 days -> exactly 32.0 labor hours
        val custom4Effects = QuestionEngine.apply(
            questions = listOf(qDur),
            answers = mapOf("q_duration" to Answer("custom", "4 days"))
        )
        assertEquals(4.0, custom4Effects.takeoff[TakeoffKeys.DURATION_DAYS]!!, 0.001)
        val custom4Cost = ScopeCostCalculator.calculate(
            projectId = "ref_dur",
            estimateId = "e_4d",
            scope = largeScope,
            costBookDao = EmptyCostBookDao(),
            answerEffects = custom4Effects,
            session = null
        )
        assertEquals(32.0, custom4Cost.lines.filter { it.unit == "HRS" }.sumOf { it.qty }, 0.001)

        // Unparseable answer -> DURATION_DAYS remains unset (no silent ?: 2.0 fallback)
        val unparseable = QuestionEngine.apply(
            questions = listOf(qDur),
            answers = mapOf("q_duration" to Answer("custom", "not sure yet"))
        )
        assertNull("Unparseable duration must leave DURATION_DAYS unset", unparseable.takeoff[TakeoffKeys.DURATION_DAYS])
    }

    @Test
    fun electricalAndDemoUseRespectiveTradeRatesAndPainterOverrideOnlyAffectsPainter() = runBlocking {
        val elecDemoScope = ScopeWorkflow(
            projectId = "ref_rates",
            projectName = "Demo & Electrical",
            brief = "Demo old partition wall and run new electrical circuits, 2 days",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.DEMO,
                    name = "Demolition",
                    order = 1,
                    items = listOf(ScopeTaskItem(phaseId = Phases.DEMO, description = "Demolish partition wall and haul debris", trade = "demo", qty = 1.0, unit = "lot"))
                ),
                WorkflowPhase(
                    id = Phases.ELECTRICAL,
                    name = "Electrical",
                    order = 2,
                    items = listOf(ScopeTaskItem(phaseId = Phases.ELECTRICAL, description = "Rough-in new 20A circuits and outlets", trade = "electrical", qty = 4.0, unit = "ea"))
                )
            )
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "ref_rates",
            estimateId = "e_elec_demo",
            scope = elecDemoScope,
            costBookDao = EmptyCostBookDao(),
            answerEffects = AnswerEffects(takeoff = mapOf(TakeoffKeys.DURATION_DAYS to 2.0)),
            session = null
        )

        val demoLabor = result.lines.first { it.phase == Phases.DEMO && it.unit == "HRS" }
        val elecLabor = result.lines.first { it.phase == Phases.ELECTRICAL && it.unit == "HRS" }
        assertEquals("Demo must be priced at laborer rate", EstimatorDefaults.RATE_LABORER, demoLabor.laborUnitCost, 0.01)
        assertEquals("Electrical must be priced at electrician rate", EstimatorDefaults.RATE_ELECTRICIAN, elecLabor.laborUnitCost, 0.01)
        assertTrue("Electrician rate must exceed laborer rate", elecLabor.laborUnitCost > demoLabor.laborUnitCost)

        // Painter override changes painter lines only
        val paintAndDemoScope = elecDemoScope.copy(
            phases = elecDemoScope.phases + WorkflowPhase(
                id = Phases.PAINT,
                name = "Paint",
                order = 3,
                items = listOf(ScopeTaskItem(phaseId = Phases.PAINT, description = "Paint wall", trade = "painter", qty = 150.0, unit = "sqft"))
            )
        )
        val overridden = ScopeCostCalculator.calculate(
            projectId = "ref_rates",
            estimateId = "e_painter_ov",
            scope = paintAndDemoScope,
            costBookDao = EmptyCostBookDao(),
            answerEffects = AnswerEffects(
                takeoff = mapOf(
                    TakeoffKeys.DURATION_DAYS to 2.0,
                    "${TakeoffKeys.LABOR_RATE}.painter" to 88.0
                )
            ),
            session = null
        )
        assertEquals(88.0, overridden.lines.first { it.phase == Phases.PAINT && it.unit == "HRS" }.laborUnitCost, 0.01)
        assertEquals(EstimatorDefaults.RATE_ELECTRICIAN, overridden.lines.first { it.phase == Phases.ELECTRICAL && it.unit == "HRS" }.laborUnitCost, 0.01)
        assertEquals(EstimatorDefaults.RATE_LABORER, overridden.lines.first { it.phase == Phases.DEMO && it.unit == "HRS" }.laborUnitCost, 0.01)
    }

    @Test
    fun drywallAndPaintMeasurementsStaySeparateAndNeverOverwriteEachOther() = runBlocking {
        // Brief specifies 10 sqft of drywall, but wants the entire wall repainted (area not yet given)
        val initial = ScopeGenerator.generate(
            projectId = "ref_meas",
            projectName = "Drywall Patch & Full Wall Repaint",
            brief = "Replace 10 sqft of drywall in a wall and repaint the entire wall",
            takeoff = emptyMap(),
            session = null
        )

        // Drywall should pick up 10 sqft; paint must NOT inherit 10 sqft and must ask q_paint_sqft!
        val initialDrywall = initial.phases.first { it.id == Phases.DRYWALL }.items.first()
        val initialPaint = initial.phases.first { it.id == Phases.PAINT }.items.first()
        assertEquals("Drywall task must pick up 10 sqft from brief", 10.0, initialDrywall.qty, 0.001)
        assertTrue("Drywall qty must be known", initialDrywall.qtyKnown)
        assertTrue(
            "Paint area must NOT be overwritten by drywall's 10 sqft; clarifier must ask q_paint_sqft: ${initial.gaps.map { it.id }}",
            initial.gaps.any { it.id == "q_paint_sqft" && it.targetKey == TakeoffKeys.PAINT_SQFT }
        )
        assertTrue("Paint qty must remain unknown until answered", !initialPaint.qtyKnown)

        // Answer paint = 120 sqft (and confirm drywall = 10 sqft)
        val effects = AnswerEffects(
            takeoff = mapOf(
                TakeoffKeys.DRYWALL_SQFT to 10.0,
                TakeoffKeys.PAINT_SQFT to 120.0
            )
        )
        val updated = ScopeGenerator.updateWithAnswers(initial, effects)
        val updatedDrywall = updated.phases.first { it.id == Phases.DRYWALL }.items.first()
        val updatedPaint = updated.phases.first { it.id == Phases.PAINT }.items.first()

        assertEquals("Drywall task qty must be 10.0", 10.0, updatedDrywall.qty, 0.001)
        assertEquals(QtySource.MEASURED, updatedDrywall.qtySource)
        assertEquals("Paint task qty must be 120.0", 120.0, updatedPaint.qty, 0.001)
        assertEquals(QtySource.MEASURED, updatedPaint.qtySource)
    }
}
