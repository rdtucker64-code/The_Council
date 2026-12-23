package com.dmgallery.campfire.estimator

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase2ClarifierLandingTest {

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
    fun answers3Days400SqftPaintingYesClientSuppliesFlooringChangeBothScopeAndEstimate() = runBlocking {
        val brief = "Install LVP click-lock flooring and new baseboards in living room"
        val draftSession = object : LlmSession {
            override suspend fun generate(
                system: String,
                user: String,
                maxTokens: Int,
                temperature: Double,
                imagePath: String?,
                thinking: Boolean
            ): String = """
                PHASE: flooring | Flooring Installation
                - Install LVP click-lock flooring [Trade: carpenter] [Qty: unknown] [Unit: sqft]
                PHASE: finish_carpentry | Baseboard Installation
                - Install new baseboards [Trade: carpenter] [Qty: 80] [Unit: lf]
                PHASE: cleanup | Cleanup
                - Vacuum work area and remove scraps [Trade: cleanup] [Qty: 1] [Unit: lot]
            """.trimIndent()
        }

        val draft = ScopeGenerator.generate(
            projectId = "p2_flooring",
            projectName = "Living Room Flooring",
            brief = brief,
            session = draftSession,
            allowDeterministicFallback = false
        )

        // Deterministic clarifier must ask duration, floor sqft, supplier, and painting inclusion
        assertTrue("Must ask q_duration", draft.gaps.any { it.id == "q_duration" })
        assertTrue("Must ask q_floor_sqft", draft.gaps.any { it.targetKey == TakeoffKeys.FLOOR_SQFT })
        assertTrue("Must ask q_material_supplier", draft.gaps.any { it.id == "q_material_supplier" })
        assertTrue("Must ask q_paint_included", draft.gaps.any { it.id == "q_paint_included" })

        val answers = mapOf(
            "q_duration" to Answer("dur_3d"),
            "q_floor_sqft" to Answer("fl_400"),
            "q_paint_included" to Answer("paint_yes"),
            "q_material_supplier" to Answer("mat_client")
        )

        val effects = QuestionEngine.apply(draft.gaps, answers)
        assertEquals(3.0, effects.takeoff[TakeoffKeys.DURATION_DAYS] ?: 0.0, 0.01)
        assertEquals(400.0, effects.takeoff[TakeoffKeys.FLOOR_SQFT] ?: 0.0, 0.01)
        assertTrue("Paint must be in forcePhases", Phases.PAINT in effects.forcePhases)
        assertEquals(true, effects.flags["client_supplies_materials"])

        // 1. Verify scope actually changed
        val updatedScope = ScopeGenerator.updateWithAnswers(draft, effects)
        val flooringItem = updatedScope.phases.first { it.id == Phases.FLOORING }.items.first()
        assertEquals(400.0, flooringItem.qty, 0.01)
        assertTrue("Flooring qty must now be marked known", flooringItem.qtyKnown)

        val paintPhase = updatedScope.phases.firstOrNull { it.id == Phases.PAINT }
        assertNotNull("Answering YES to painting must materialize a Paint phase in scope", paintPhase)
        assertTrue("Paint phase must be included with tasks", paintPhase!!.isIncluded && paintPhase.items.isNotEmpty())

        // 2. Verify estimate actually changed
        val costResult = ScopeCostCalculator.calculate(
            projectId = "p2_flooring",
            estimateId = "e2_flooring",
            scope = updatedScope,
            costBookDao = EmptyCostBookDao(),
            answerEffects = effects,
            session = null
        )

        val totalLaborHours = costResult.lines.filter { it.unit == "HRS" }.sumOf { it.qty }
        assertEquals("3 days must yield 24.0 single-man labor hours", 24.0, totalLaborHours, 0.05)

        val paintLines = costResult.lines.filter { it.phase == Phases.PAINT }
        assertTrue("Paint phase must have labor + material lines in estimate", paintLines.isNotEmpty())

        val primaryFlooringMat = costResult.lines.firstOrNull {
            it.phase == Phases.FLOORING && it.description.contains("Vinyl Plank", ignoreCase = true)
        }
        assertNotNull("Primary flooring line should be present", primaryFlooringMat)
        assertEquals("Client-supplied flooring must be $0.00", 0.0, primaryFlooringMat!!.materialTotal, 0.01)
    }

    @Test
    fun mixedSupplierZeroesPrimaryOnlyAndKeepsContractorFastenersBillable() = runBlocking {
        val supplierQ = Question(
            id = "q_material_supplier",
            prompt = "Who supplies the materials?",
            help = "",
            kind = QuestionKind.CHOICE,
            options = listOf(
                QuestionOption("mat_mixed", "Mixed", implies = listOf("flag:mixed_material_supply=on", "flag:client_supplies_materials=off"))
            )
        )
        val effects = QuestionEngine.apply(listOf(supplierQ), mapOf("q_material_supplier" to Answer("mat_mixed")))
        assertEquals(true, effects.flags["mixed_material_supply"])
        assertEquals(false, effects.flags["client_supplies_materials"])

        val workflow = ScopeWorkflow(
            projectId = "p2_mixed",
            projectName = "Siding Mixed Supply",
            brief = "Install siding on 64x28 house",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.SIDING,
                    name = "Siding",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.SIDING, description = "Install siding panels", trade = "siding", qty = 1850.0, unit = "sqft")
                    )
                )
            )
        )
        val llmSession = object : LlmSession {
            override suspend fun generate(
                system: String,
                user: String,
                maxTokens: Int,
                temperature: Double,
                imagePath: String?,
                thinking: Boolean
            ): String = """
                DURATION_HOURS: 80.0
                PHASE_HOURS: siding | 80.0
                MATERIAL: siding | Vinyl Siding Panels | 19 | sq | 140.00 | false | none
                MATERIAL: siding | Galvanized Siding Fasteners | 4 | box | 65.00 | false | none
            """.trimIndent()
        }

        val result = ScopeCostCalculator.calculate(
            projectId = "p2_mixed",
            estimateId = "e2_mixed",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            answerEffects = effects,
            session = llmSession
        )

        val sidingPanels = result.lines.first { it.description.contains("Siding Panels", ignoreCase = true) }
        val fasteners = result.lines.first { it.description.contains("Fasteners", ignoreCase = true) }
        assertEquals("Primary siding panels must be $0 on mixed supply", 0.0, sidingPanels.materialTotal, 0.01)
        assertTrue("Contractor-supplied fasteners must remain billable on mixed supply", fasteners.materialTotal > 0.0)
    }

    @Test
    fun permitUnsureDoesNotChargeContingencyAppliesToSubtotalAndUnparseableDurationNotDefaulted() = runBlocking {
        val permitQ = ScopeGenerator.makePermitQuestion()
        val contQ = Question(
            id = "q_contingency",
            prompt = "Include a contingency buffer?",
            help = "",
            kind = QuestionKind.CHOICE,
            options = listOf(
                QuestionOption("cont_10", "10%", numeric = 0.10)
            )
        )
        val customDurQ = Question(
            id = "q_custom_timeline",
            prompt = "How many days will this take?",
            help = "",
            kind = QuestionKind.CHOICE,
            targetKey = TakeoffKeys.DURATION_DAYS,
            options = emptyList()
        )

        // 1. Permit UNSURE + Contingency 10% + Unparseable duration
        val unsureEffects = QuestionEngine.apply(
            listOf(permitQ, contQ, customDurQ),
            mapOf(
                "q_permit" to Answer("permit_unknown"),
                "q_contingency" to Answer("cont_10"),
                "q_custom_timeline" to Answer("custom", custom = "not sure yet")
            )
        )
        assertFalse("Permit unsure must NOT set flags[permit]=true", unsureEffects.flags["permit"] == true)
        assertNull("Unparseable duration must NOT silently default to 2.0", unsureEffects.takeoff[TakeoffKeys.DURATION_DAYS])
        assertEquals(0.10, unsureEffects.takeoff[TakeoffKeys.CONTINGENCY_PCT] ?: 0.0, 0.001)

        val workflow = ScopeWorkflow(
            projectId = "p2_fees",
            projectName = "Fee Check",
            brief = "Frame interior wall",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FRAMING,
                    name = "Framing",
                    order = 1,
                    items = listOf(ScopeTaskItem(phaseId = Phases.FRAMING, description = "Frame wall", trade = "framing", qty = 20.0, unit = "lf"))
                )
            )
        )

        val unsureCost = ScopeCostCalculator.calculate(
            projectId = "p2_fees",
            estimateId = "e2_fees_unsure",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            answerEffects = unsureEffects,
            session = null
        )
        val permitFeeUnsure = unsureCost.fees.first { it.kind == FeeKinds.PERMIT }
        assertEquals("Permit unsure must charge $0", 0.0, permitFeeUnsure.flatAmount, 0.01)

        val contFee = unsureCost.fees.firstOrNull { it.kind == FeeKinds.CONTINGENCY }
        assertNotNull("10% contingency fee must be emitted", contFee)
        assertEquals(0.10, contFee!!.ratePct, 0.001)
        assertEquals(0.0, contFee.flatAmount, 0.001)
        assertEquals("subtotal", contFee.appliesTo)
        assertFalse(contFee.hiddenFromCustomer)

        val mat = EstimateMath.subtotalMaterials(unsureCost.lines)
        val lab = EstimateMath.subtotalLabor(unsureCost.lines)
        val resolved = EstimateMath.resolveFees(unsureCost.fees, mat, lab)
        val resolvedCont = resolved.first { it.kind == FeeKinds.CONTINGENCY }
        assertEquals(Money.round((mat + lab) * 0.10), resolvedCont.computedAmount, 0.01)

        // 2. Permit YES must charge $425
        val yesEffects = QuestionEngine.apply(listOf(permitQ), mapOf("q_permit" to Answer("permit_yes")))
        assertEquals(true, yesEffects.flags["permit"])
        val yesCost = ScopeCostCalculator.calculate(
            projectId = "p2_fees",
            estimateId = "e2_fees_yes",
            scope = workflow,
            costBookDao = EmptyCostBookDao(),
            answerEffects = yesEffects,
            session = null
        )
        assertEquals(425.0, yesCost.fees.first { it.kind == FeeKinds.PERMIT }.flatAmount, 0.01)
    }

    @Test
    fun projectSqftOnlyAppliesWhenUnambiguousSingleUnknownSqftTask() {
        val ambiguousWorkflow = ScopeWorkflow(
            projectId = "p2_ambig",
            projectName = "Ambiguous Sqft",
            brief = "Drywall walls and ceiling",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.DRYWALL,
                    name = "Drywall",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.DRYWALL, description = "Hang wall drywall", trade = "drywall", qty = 0.0, unit = "sqft", qtyKnown = false, qtySource = QtySource.UNKNOWN),
                        ScopeTaskItem(phaseId = Phases.DRYWALL, description = "Hang ceiling drywall", trade = "drywall", qty = 0.0, unit = "sqft", qtyKnown = false, qtySource = QtySource.UNKNOWN)
                    )
                )
            )
        )
        val updatedAmbig = ScopeGenerator.updateWithAnswers(
            ambiguousWorkflow,
            AnswerEffects(takeoff = mapOf(TakeoffKeys.PROJECT_SQFT to 500.0))
        )
        updatedAmbig.phases.first().items.forEach {
            assertFalse("Ambiguous PROJECT_SQFT must NOT guess which task gets 500 sqft", it.qtyKnown)
            assertEquals(0.0, it.qty, 0.001)
        }

        val unambiguousWorkflow = ambiguousWorkflow.copy(
            phases = listOf(
                ambiguousWorkflow.phases.first().copy(
                    items = listOf(ambiguousWorkflow.phases.first().items.first())
                )
            )
        )
        val updatedClear = ScopeGenerator.updateWithAnswers(
            unambiguousWorkflow,
            AnswerEffects(takeoff = mapOf(TakeoffKeys.PROJECT_SQFT to 500.0))
        )
        val item = updatedClear.phases.first().items.first()
        assertTrue("Single unambiguous unknown sqft task must receive PROJECT_SQFT", item.qtyKnown)
        assertEquals(500.0, item.qty, 0.01)
    }

    @Test
    fun buildStateStructuralPersistenceRoundTripsLosslessly() {
        val wf = ScopeWorkflow(
            projectId = "p2_persist",
            projectName = "Persisted Job",
            brief = "Install flooring",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FLOORING,
                    name = "Flooring",
                    order = 1,
                    items = listOf(ScopeTaskItem(phaseId = Phases.FLOORING, description = "Install LVP", trade = "carpenter", qty = 400.0, unit = "sqft"))
                )
            )
        )
        val state = EstimatorBuildState(
            projectId = "p2_persist",
            projectName = "Persisted Job",
            originalBrief = "Install flooring",
            confirmedTrades = setOf(Phases.PAINT),
            excludedTrades = setOf(Phases.ELECTRICAL),
            measurements = mapOf(
                TakeoffKeys.DURATION_DAYS to 3.0,
                TakeoffKeys.FLOOR_SQFT to 400.0,
                TakeoffKeys.CONTINGENCY_PCT to 0.10
            ),
            durationDays = 3.0,
            permitRequired = true,
            flags = mapOf("client_supplies_materials" to true, "permit" to true),
            rawAnswers = mapOf("q_duration" to "dur_3d", "q_floor_sqft" to "fl_400"),
            workflowJson = wf.toJson().toString()
        )

        val restored = EstimatorBuildState.fromJson(JSONObject(state.toJson().toString()))
        val effects = restored.toAnswerEffects()
        assertEquals(3.0, effects.takeoff[TakeoffKeys.DURATION_DAYS] ?: 0.0, 0.01)
        assertEquals(400.0, effects.takeoff[TakeoffKeys.FLOOR_SQFT] ?: 0.0, 0.01)
        assertEquals(0.10, effects.takeoff[TakeoffKeys.CONTINGENCY_PCT] ?: 0.0, 0.001)
        assertEquals(true, effects.flags["client_supplies_materials"])
        assertEquals(true, effects.flags["permit"])
        assertTrue(Phases.PAINT in effects.forcePhases)
        assertTrue(Phases.ELECTRICAL in effects.excludePhases)
        assertNotNull(restored.workflowJson)
        val restoredWf = ScopeWorkflow.fromJson(JSONObject(restored.workflowJson!!))
        assertEquals(400.0, restoredWf.phases.first().items.first().qty, 0.01)
    }
}
