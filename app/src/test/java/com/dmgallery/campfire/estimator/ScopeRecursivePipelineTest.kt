package com.dmgallery.campfire.estimator

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class ScopeRecursivePipelineTest {

    class FakeCostBookDao : CostBookDao {
        val entries = mutableMapOf<String, CostBookEntity>()
        override suspend fun get(key: String): CostBookEntity? = entries[key]
        override suspend fun getForTrade(trade: String): List<CostBookEntity> = entries.values.filter { it.trade == trade }
        override fun observeAll(): Flow<List<CostBookEntity>> = flowOf(entries.values.toList())
        override suspend fun count(): Int = entries.size
        override suspend fun findByName(term: String): CostBookEntity? {
            val t = term.lowercase()
            return entries.values.firstOrNull { it.canonicalName.lowercase().contains(t) }
        }
        override suspend fun findByTrade(trade: String): CostBookEntity? {
            return entries.values.firstOrNull { it.trade.equals(trade, ignoreCase = true) }
        }
        override suspend fun upsert(entry: CostBookEntity) { entries[entry.key] = entry }
        override suspend fun upsertAll(entriesList: List<CostBookEntity>) {
            entriesList.forEach { entries[it.key] = it }
        }
        override suspend fun deleteAll() {
            entries.clear()
        }
    }

    @Test
    fun testGatekeeperQuestionForUnmentionedTrade() = runBlocking {
        // Brief mentions framing and drywall, but NOT electrical or plumbing
        val brief = "Frame partition walls in basement and hang drywall."

        val explicitTrades = ScopeGenerator.findExplicitTrades(brief)
        assertTrue("Framing is explicit", explicitTrades.contains(Phases.FRAMING))
        assertTrue("Drywall is explicit", explicitTrades.contains(Phases.DRYWALL))
        assertFalse("Electrical is not explicit", explicitTrades.contains(Phases.ELECTRICAL))
        assertFalse("Plumbing is not explicit", explicitTrades.contains(Phases.PLUMBING))

        // When generating with model, if model mentions electrical, it must gatekeep
        val mockModelOutput = """
            PHASE: framing | Wall Framing
            - Frame 60 linear ft interior partition walls [Trade: carpenter] [Qty: 60] [Unit: lf]
            
            PHASE: drywall | Drywall Installation
            - Hang 1/2 in. drywall sheets on walls [Trade: drywall] [Qty: 400] [Unit: sqft]
            
            GATEKEEPER: electrical | Outlets may be needed in finished basement walls
            CLARIFY: q_drywall_thickness | What drywall thickness? | Standard residential code. | 1/2 in., 5/8 in. | choice
            CLARIFY: q_duration | How many days will this project take? | Single-man crew timeline | 1 day, 2 days, 3 days | choice
            CLARIFY: q_permit | Is a building permit required? | Local building codes | Yes, No | choice
        """.trimIndent()

        val parsed = ScopeGenerator.parseModelOutput(
            projectId = "p1",
            projectName = "Basement Wall Project",
            brief = brief,
            raw = mockModelOutput
        )

        assertNotNull(parsed)
        val gaps = parsed!!.gaps

        // Must have gatekeeper question for electrical
        val gatekeeperQ = gaps.find { it.id == "gatekeeper_electrical" }
        assertNotNull("Must generate gatekeeper question for electrical", gatekeeperQ)
        assertTrue(gatekeeperQ!!.prompt.contains("Electrical", ignoreCase = true))

        // Must have mandatory duration question
        val durationQ = gaps.find { it.id == "q_duration" }
        assertNotNull("Must include mandatory duration question", durationQ)

        // Must have mandatory permit question
        val permitQ = gaps.find { it.id == "q_permit" }
        assertNotNull("Must include mandatory permit question", permitQ)
    }

    @Test
    fun testGatekeeperNoExcludesTradeCompletely() = runBlocking {
        val brief = "Frame partition walls in basement and hang drywall."
        val mockModelOutput = """
            PHASE: framing | Wall Framing
            - Frame 60 linear ft interior partition walls [Trade: carpenter] [Qty: 60] [Unit: lf]
            
            GATEKEEPER: electrical | Electrical outlets
        """.trimIndent()

        // User answers NO to electrical gatekeeper
        val answerEffects = AnswerEffects(
            excludePhases = setOf(Phases.ELECTRICAL),
            takeoff = mapOf(TakeoffKeys.DURATION_DAYS to 3.0),
            flags = mapOf("permit" to true)
        )

        val parsed = ScopeGenerator.parseModelOutput(
            projectId = "p1",
            projectName = "Basement Project",
            brief = brief,
            raw = mockModelOutput,
            answerEffects = answerEffects
        )

        assertNotNull(parsed)
        // Electrical should not be asked again
        assertFalse("Electrical gatekeeper should not be asked when excluded", parsed!!.gaps.any { it.id == "gatekeeper_electrical" })
        // Electrical phase must not be added
        assertFalse("Electrical phase must not be added when excluded", parsed.phases.any { it.id == Phases.ELECTRICAL })
    }

    @Test
    fun testSingleManLaborHourAllocationAcrossPhases() = runBlocking {
        // Project duration confirmed as 3 days = 24 single-man hours (3 * 8)
        val durationDays = 3.0
        val totalExpectedLaborHours = durationDays * 8.0 // 24 hours

        val workflow = ScopeWorkflow(
            projectId = "p1",
            projectName = "Basement Remodel",
            brief = "Frame walls and hang drywall.",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FRAMING,
                    name = "Framing",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.FRAMING,
                            description = "Frame 60 linear ft interior partition walls",
                            trade = "carpenter",
                            qty = 60.0,
                            unit = "lf"
                        )
                    )
                ),
                WorkflowPhase(
                    id = Phases.DRYWALL,
                    name = "Drywall",
                    order = 2,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.DRYWALL,
                            description = "Hang 1/2 in. drywall sheets",
                            trade = "drywall",
                            qty = 400.0,
                            unit = "sqft"
                        )
                    )
                )
            )
        )

        val costBookDao = FakeCostBookDao()
        val result = PhaseBreakdownEngine.breakdownAndPrice(
            projectId = "p1",
            estimateId = "est1",
            scope = workflow,
            costBookDao = costBookDao,
            durationDays = durationDays
        )

        val laborLines = result.lines.filter { it.unit == "HRS" }
        assertEquals("Must have 1 labor line per active phase", 2, laborLines.size)

        val totalLaborHours = laborLines.sumOf { it.qty }
        assertEquals("Total labor hours must equal 24 hours (3 days * 8 hrs single-man)", totalExpectedLaborHours, totalLaborHours, 0.5)

        // Verify that materials include fasteners and consumables
        val materialLines = result.lines.filter { it.unit != "HRS" }
        assertTrue("Must include framing nails", materialLines.any { it.description.contains("16d", ignoreCase = true) })
        assertTrue("Must include drywall screws", materialLines.any { it.description.contains("drywall screws", ignoreCase = true) })
        assertTrue("Must include joint compound", materialLines.any { it.description.contains("compound", ignoreCase = true) })
        assertTrue("Must include joint tape", materialLines.any { it.description.contains("tape", ignoreCase = true) })
    }

    @Test
    fun testEstimatorBuildStatePersistence() {
        val initial = EstimatorBuildState(
            projectId = "p1",
            projectName = "Deck Build",
            originalBrief = "Build 12x16 pressure treated deck with 1 railing.",
            explicitTrades = setOf(Phases.FRAMING)
        )

        val questions = listOf(
            Question(
                id = "q_duration",
                prompt = "How long do you expect this project to take?",
                kind = QuestionKind.CHOICE,
                options = listOf(
                    QuestionOption("dur_3d", "3 days", numeric = 3.0)
                )
            ),
            Question(
                id = "gatekeeper_electrical",
                prompt = "Is there any Electrical involved in this project?",
                kind = QuestionKind.SCOPE,
                options = listOf(
                    QuestionOption("gate_elec_no", "No electrical", implies = listOf("exclude:electrical"))
                )
            )
        )

        val answers = mapOf(
            "q_duration" to Answer("dur_3d"),
            "gatekeeper_electrical" to Answer("gate_elec_no")
        )

        val effects = QuestionEngine.apply(questions, answers)
        val updated = initial.withAnswerEffects(effects, questions, answers)

        assertEquals(3.0, updated.durationDays, 0.01)
        assertTrue(updated.excludedTrades.contains(Phases.ELECTRICAL))
        assertEquals(2, updated.roundNumber)
        assertTrue(updated.notes.any { it.contains("3 days") })

        // Check serialization / deserialization roundtrip
        val json = updated.toJson()
        val restored = EstimatorBuildState.fromJson(json)

        assertEquals(updated.projectId, restored.projectId)
        assertEquals(updated.durationDays, restored.durationDays, 0.01)
        assertEquals(updated.excludedTrades, restored.excludedTrades)
        assertEquals(updated.notes.size, restored.notes.size)
    }

    @Test
    fun testExplicitDurationInPromptBypassesQuestionAndEnforcesLaborHours() = runBlocking {
        // Brief explicitly states "4 days"
        val brief = "Build 12x16 pressure-treated deck in 4 days with railing."

        val explicitDuration = ScopeGenerator.findExplicitDuration(brief)
        assertEquals("Should extract 4 days from prompt", 4.0, explicitDuration!!, 0.01)

        val workflow = ScopeGenerator.generate(
            projectId = "p_deck",
            projectName = "Deck Project",
            brief = brief
        )

        // q_duration question should be bypassed since timeline was given in prompt
        assertFalse("Duration question must NOT be asked when duration is in prompt", workflow.gaps.any { it.id == "q_duration" })

        // When priced, total labor must strictly equal 4 days * 8 hrs = 32.0 single-man hours
        val costBookDao = FakeCostBookDao()
        val costResult = ScopeCostCalculator.calculate(
            projectId = workflow.projectId,
            estimateId = "est_deck",
            scope = workflow,
            costBookDao = costBookDao
        )

        val laborLines = costResult.lines.filter { it.unit == "HRS" }
        val activePhases = workflow.phases.filter { it.isIncluded }
        assertEquals("Must have exactly 1 labor line per active phase", activePhases.size, laborLines.size)

        val totalLaborHours = laborLines.sumOf { it.qty }
        assertEquals("Total labor hours must reflect 4 days (32 single-man hours)", 32.0, totalLaborHours, 0.5)
    }

    @Test
    fun testDynamicDurationOptionsTailoredToProjectScope() {
        // 1. Small task (faucet replacement ~2 hrs) -> baseline <= 0.5 days
        val smallPhase = listOf(
            WorkflowPhase(
                id = Phases.PLUMBING,
                name = "Plumbing",
                order = 1,
                items = listOf(ScopeTaskItem(phaseId = Phases.PLUMBING, description = "Replace faucet", trade = "plumber", qty = 1.0, unit = "ea"))
            )
        )
        val smallBaseline = ScopeGenerator.computeBaselineDays(smallPhase)
        assertEquals(0.5, smallBaseline, 0.01)
        val smallQ = ScopeGenerator.makeDurationQuestion(smallBaseline)
        assertTrue("Small job options include half day as recommended", smallQ.options.any { it.value == "dur_half_day" && it.isRecommended })

        // 2. Medium task (~24 hrs) -> baseline 3 days
        val medQ = ScopeGenerator.makeDurationQuestion(3.0)
        assertTrue("Medium job options include 3 days as recommended", medQ.options.any { it.value == "dur_3d" && it.isRecommended })
        assertTrue("Medium job includes fast track", medQ.options.any { it.value == "dur_2d" })
        assertTrue("Medium job includes buffer", medQ.options.any { it.value == "dur_4d" })

        // 3. Multi-week task (10 days = 2 weeks = 80 hrs)
        val largeQ = ScopeGenerator.makeDurationQuestion(10.0)
        assertTrue("Large job options include 10 days / 2 weeks as recommended", largeQ.options.any { it.value == "dur_10d" && it.isRecommended })
        assertTrue("Large job includes accelerated pace", largeQ.options.any { it.value == "dur_8d" })
        assertTrue("Large job includes buffer pace", largeQ.options.any { it.value == "dur_12d" })
    }

    @Test
    fun testCostBookResetToDefaultsCleansTestingArtifacts() = runBlocking {
        val costBookDao = FakeCostBookDao()
        // Corrupt cost book with wonky prices from testing
        costBookDao.upsert(CostBookEntity(key = "wonky_lumber", canonicalName = "2x4x8", unit = "ea", trade = "framing", lastUnitCost = 999.0))
        costBookDao.upsert(CostBookEntity(key = "wonky_pipe", canonicalName = "PVC Pipe", unit = "lf", trade = "plumbing", lastUnitCost = 0.01))
        assertEquals(2, costBookDao.count())

        CostBookDefaults.resetToDefaults(costBookDao)

        // Must wipe wonky entries and restore verified defaults
        assertTrue("Must seed verified entries", costBookDao.count() >= 50)
        val lumber = costBookDao.findByName("2 in. x 4 in. x 8 ft")
        assertNotNull(lumber)
        assertEquals("Lumber price restored to verified default", 7.31, lumber!!.lastUnitCost, 0.01)
    }

    @Test
    fun testDuplicatePhaseIdsHandledGracefullyWithoutCrashing() {
        val brief = "Install new laminate flooring and replace all baseboard and door casing trim."
        // Model emits duplicate PHASE: flooring and duplicate PHASE: trim
        val mockModelOutput = """
            PHASE: flooring | Flooring Preparation
            - Inspect and level subfloor [Trade: carpenter] [Qty: 300] [Unit: sqft]
            
            PHASE: flooring | Flooring Installation
            - Lay luxury vinyl click-lock flooring planks [Trade: carpenter] [Qty: 300] [Unit: sqft]
            
            PHASE: trim | Baseboard Trim
            - Install 3-1/4 in primed baseboards [Trade: carpenter] [Qty: 80] [Unit: lf]
            
            PHASE: trim | Door Casing Trim
            - Install door casing on 2 interior doors [Trade: carpenter] [Qty: 2] [Unit: ea]
        """.trimIndent()

        val parsed = ScopeGenerator.parseModelOutput(
            projectId = "p_trim",
            projectName = "Flooring and Trim",
            brief = brief,
            raw = mockModelOutput
        )

        assertNotNull(parsed)
        val phaseIds = parsed!!.phases.map { it.id }
        // All phase IDs must be strictly unique
        assertEquals("All phase IDs must be unique to avoid Compose LazyColumn crash", phaseIds.distinct().size, phaseIds.size)

        // Verify distinct LazyColumn keys
        val lazyColumnKeys = parsed.phases.mapIndexed { index, p -> "${p.id}_$index" }
        assertEquals("LazyColumn keys must be unique", lazyColumnKeys.distinct().size, lazyColumnKeys.size)
    }
}
