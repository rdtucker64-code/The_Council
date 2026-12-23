package com.dmgallery.campfire.estimator

import com.dmgallery.campfire.estimator.pdf.ProjectBreakdownNarrative
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

/**
 * End-to-end integration tests verifying the Scope-First Estimator overhaul:
 *   1. Project Brief -> ScopeGenerator builds Workflow Phases & Bulletized Items
 *   2. User edits & finalizes Scope (modifying tasks, adding custom tasks)
 *   3. Scope Approval -> ScopeCostCalculator calculates all costs directly from approved scope items
 *   4. Verified that cost lines trace directly to approved scope tasks
 *   5. Narrative builder formats the PDF proposal matching approved workflow phases & bullets
 */
class ScopeFirstPipelineIntegrationTest {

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
    fun testScopeFirstEndToEndWorkflowWithUserCustomization() = runBlocking {
        val projectId = UUID.randomUUID().toString()
        val estimateId = UUID.randomUUID().toString()
        val brief = "Remove existing tub. Client is supplying a walk-in shower stall. Relocate drain 18 inches. Patch greenboard behind it and repaint bathroom."

        // ── STEP 1: Generate Scope of Work (Phases & Bullet Items) ────────────
        val generatedWorkflow = ScopeGenerator.generate(
            projectId = projectId,
            projectName = "Master Bathroom Renovation",
            brief = brief
        )

        assertNotNull(generatedWorkflow)
        assertEquals("Master Bathroom Renovation", generatedWorkflow.projectName)

        val initialPhaseIds = generatedWorkflow.phases.map { it.id }
        assertTrue("Must include Site Prep", initialPhaseIds.contains(Phases.SITEPREP))
        assertTrue("Must include Demo", initialPhaseIds.contains(Phases.DEMO))
        assertTrue("Must include Plumbing", initialPhaseIds.contains(Phases.PLUMBING))
        assertTrue("Must include Drywall", initialPhaseIds.contains(Phases.DRYWALL))
        assertTrue("Must include Fixtures", initialPhaseIds.contains(Phases.FIXTURES))
        assertTrue("Must include Paint", initialPhaseIds.contains(Phases.PAINT))
        assertTrue("Must include Cleanup", initialPhaseIds.contains(Phases.CLEANUP))

        // ── STEP 2: User Reviews, Edits, and Finalizes Scope ──────────────────
        // Simulate contractor user actions on ScopeApprovalScreen:
        // A. Add a custom task to Framing phase: "Frame custom recessed shampoo niche"
        // B. Exclude Paint phase (homeowner decided to paint themselves)
        val framingPhase = generatedWorkflow.phases.first { it.id == Phases.FRAMING }
        val updatedFraming = framingPhase.copy(
            items = framingPhase.items + ScopeTaskItem(
                phaseId = Phases.FRAMING,
                description = "Frame custom recessed shampoo niche",
                trade = "carpentry",
                qty = 1.0,
                unit = "ea",
                notes = "14x24 in."
            )
        )

        val updatedPhases = generatedWorkflow.phases.map { phase ->
            when (phase.id) {
                Phases.FRAMING -> updatedFraming
                Phases.PAINT -> phase.copy(isIncluded = false) // Excluded by user
                else -> phase
            }
        }

        val finalizedWorkflow = generatedWorkflow.copy(phases = updatedPhases)

        // ── STEP 3: Approve Scope & Calculate Costs ───────────────────────────
        val costBookDao = FakeCostBookDao()
        // Simulate contractor having an actual price for cement backer board in their cost book
        costBookDao.upsert(
            CostBookEntity(
                key = "backer_board",
                canonicalName = "1/2 in cement backer board sheets",
                unit = "sheet",
                trade = "drywall",
                lastUnitCost = 16.75
            )
        )

        val costResult = ScopeCostCalculator.calculate(
            projectId = projectId,
            estimateId = estimateId,
            scope = finalizedWorkflow,
            costBookDao = costBookDao
        )

        assertNotNull(costResult)
        assertTrue("Must generate cost lines", costResult.lines.isNotEmpty())

        // ── STEP 4: Verify Cost Traces Directly to Approved Scope ─────────────
        // 1. Excluded Paint phase MUST NOT appear in the quote
        assertFalse(
            "Excluded paint phase must not generate estimate lines",
            costResult.lines.any { it.phase == Phases.PAINT }
        )

        // 2. Custom shampoo niche task MUST generate framing labor/materials
        val nicheTaskLines = costResult.lines.filter {
            it.description.contains("niche", ignoreCase = true)
        }
        assertTrue("Custom shampoo niche must be priced in estimate lines", nicheTaskLines.isNotEmpty())

        // 3. Drain relocation task MUST generate plumbing rough-in lines
        val plumbingLines = costResult.lines.filter { it.phase == Phases.PLUMBING }
        assertTrue("Must have plumbing cost lines", plumbingLines.isNotEmpty())
        assertTrue("Plumbing must have labor", plumbingLines.any { it.unit == "HRS" })
        assertTrue("Plumbing must have drain / PVC materials", plumbingLines.any { it.unit != "HRS" && (it.description.contains("drain", ignoreCase = true) || it.description.contains("pvc", ignoreCase = true) || it.description.contains("p-trap", ignoreCase = true)) })

        // 4. Client-supplied walk-in shower stall MUST have 0 material cost
        val stallMat = costResult.lines.firstOrNull {
            it.phase == Phases.FIXTURES && it.description.contains("client supplied", ignoreCase = true)
        }
        assertNotNull("Client supplied shower stall line must exist", stallMat)
        assertEquals(0.0, stallMat!!.materialUnitCost, 0.001)

        // But installation labor for the stall must be charged
        val stallLabor = costResult.lines.firstOrNull {
            it.phase == Phases.FIXTURES && it.unit == "HRS"
        }
        assertNotNull("Shower stall installation labor must be billable", stallLabor)
        assertTrue(stallLabor!!.laborTotal > 0.0)

        // 5. Backer board line must match CostBook price of $16.75
        val backerMat = costResult.lines.firstOrNull {
            it.phase == Phases.DRYWALL && it.unit != "HRS" && it.description.contains("backer", ignoreCase = true)
        }
        assertNotNull(backerMat)
        assertEquals("Should use CostBook price", 16.75, backerMat!!.materialUnitCost, 0.001)
        assertEquals(LineSource.COST_BOOK, backerMat.source)

        // ── STEP 5: Verify PDF Narrative Reflects Approved Workflow ───────────
        val scopeEntities = finalizedWorkflow.toEntities()
        val projectEntity = ProjectEntity(
            id = projectId,
            name = finalizedWorkflow.projectName,
            brief = brief,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
        val estimateEntity = EstimateEntity(
            id = estimateId,
            projectId = projectId,
            createdAt = System.currentTimeMillis()
        )

        val narratives = ProjectBreakdownNarrative.build(
            project = projectEntity,
            estimate = estimateEntity,
            lines = costResult.lines,
            scopeItems = scopeEntities
        )

        assertNotNull(narratives)
        assertTrue("Narrative must have multiple phase sections", narratives.size >= 4)

        val narrativePhases = narratives.map { it.phaseName }
        assertTrue("Narrative includes Site Prep", narrativePhases.contains("Site Prep"))
        assertTrue("Narrative includes Demolition", narrativePhases.contains("Demo"))
        assertTrue("Narrative includes Plumbing", narrativePhases.contains("Plumbing"))
        assertFalse("Narrative must NOT include excluded Paint", narrativePhases.contains("Paint"))

        val plumbingNarrative = narratives.first { it.phaseName == "Plumbing" }
        assertTrue(
            "Plumbing narrative bullets must mention drain relocation",
            plumbingNarrative.bullets.any { it.contains("drain", ignoreCase = true) }
        )
    }

    @Test
    fun testProgressiveClarifyingQuestionsToScopeWorkflow() = runBlocking {
        val brief = "Convert tub to shower, patch backer board, and paint the bathroom."

        // ── 1. DRAFT THE SCOPE FIRST: model lists its own dynamic unresolved gaps ────
        val fakeSession = object : LlmSession {
            override suspend fun generate(
                system: String,
                user: String,
                maxTokens: Int,
                temperature: Double,
                imagePath: String?,
                thinking: Boolean
            ): String = """
                PHASE: site_prep | Site Prep & Protection
                - Protect adjacent access paths and set up dust containment [Trade: general] [Qty: 1] [Unit: lot]

                PHASE: demo | Demolition
                - Remove existing tub and haul away debris [Trade: demo] [Qty: 1] [Unit: lot]

                PHASE: drywall | Drywall & Backer Board
                - Install moisture-resistant backer board [Trade: drywall] [Qty: 60] [Unit: sqft]

                PHASE: fixtures | Fixtures
                - Install walk-in shower stall and trim [Trade: plumbing] [Qty: 1] [Unit: ea]

                PHASE: paint | Painting
                - Prime and paint bathroom walls [Trade: paint] [Qty: 180] [Unit: sqft]

                PHASE: cleanup | Final Cleanup
                - Clean up job site and remove debris [Trade: cleanup] [Qty: 1] [Unit: lot]

                CLARIFY: q_drywall_sqft | Wall area needing backer board (sq ft)? | Used to estimate backer boards and fasteners | 60 sq ft, 100 sq ft, 160 sq ft | measurement
                CLARIFY: q_paint_sqft | Area to repaint (sq ft)? | Determines primer and finish paint gallons | 80 sq ft, 180 sq ft, 350 sq ft | measurement
                CLARIFY: q_fixtures_supply | Who supplies the shower stall unit? | Determines whether fixture cost is included | Contractor supplies fixture, Client / homeowner supplies fixture | choice
                CLARIFY: q_dumpster | How is tear-out debris being hauled away? | Determines disposal fee or dumpster rental | Contractor truck haul-off, Dumpster rental on site, Client disposal | choice
            """.trimIndent()
        }

        val draftWorkflow = ScopeGenerator.generate(
            projectId = UUID.randomUUID().toString(),
            projectName = "Guest Bath Shower Remodel",
            brief = brief,
            session = fakeSession
        )
        assertNotNull(draftWorkflow)

        // The draft identifies its own unresolved gaps on this specific job
        val draftGaps = draftWorkflow.gaps
        val drywallSqftQ = draftGaps.find { it.id == "q_drywall_sqft" }
        val paintSqftQ = draftGaps.find { it.id == "q_paint_sqft" }
        val fixtureSupplyQ = draftGaps.find { it.id == "q_fixtures_supply" }
        val dumpsterQ = draftGaps.find { it.id == "q_dumpster" }

        assertNotNull("Drywall sqft gap question (q_drywall_sqft) must originate from draft scope", drywallSqftQ)
        assertNotNull("Paint sqft gap question (q_paint_sqft) must originate from draft scope", paintSqftQ)
        assertNotNull("Fixture supply gap question (q_fixtures_supply) must originate from draft scope", fixtureSupplyQ)
        assertNotNull("Dumpster gap question (q_dumpster) must originate from draft scope", dumpsterQ)

        // Scaffold is kept strictly for mandatory items (permit, contingency, duration, scope_include)
        val mandatoryQuestions = QuestionEngine.mandatoryScaffold(brief)
        val durationQ = mandatoryQuestions.find { it.id == "q_duration" }
        val permitQ = mandatoryQuestions.find { it.id == "q_permit" }
        val contingencyQ = mandatoryQuestions.find { it.id == "q_contingency" }
        val scopeIncludeQ = mandatoryQuestions.find { it.id == "q_scope_include" }

        assertNotNull("Timeline mandatory scaffold question (q_duration) must be present", durationQ)
        assertNotNull("Permit mandatory scaffold question (q_permit) must be present", permitQ)
        assertNotNull("Contingency mandatory scaffold question (q_contingency) must be present", contingencyQ)
        assertNotNull("Scope include mandatory scaffold question (q_scope_include) must be present", scopeIncludeQ)

        val combinedQuestions = (draftGaps + mandatoryQuestions).distinctBy { it.id }

        // ── 2. User answers clarifying questions in wizard ─────────────────────
        val answers = mapOf(
            "q_duration" to Answer("dur_3d"), // 3 days
            "q_drywall_sqft" to Answer("q_drywall_sqft_1"), // 100 sq ft
            "q_paint_sqft" to Answer("q_paint_sqft_2"), // 350 sq ft
            "q_fixtures_supply" to Answer("q_fixtures_supply_1"), // client supplied
            "q_dumpster" to Answer("q_dumpster_2") // client disposal
        )

        val answerEffects = QuestionEngine.apply(combinedQuestions, answers)
        assertEquals("Clarified duration is 3 days", 3.0, answerEffects.takeoff[TakeoffKeys.DURATION_DAYS] ?: 0.0, 0.01)
        assertEquals("Clarified drywall area is 100 sq ft", 100.0, answerEffects.takeoff[TakeoffKeys.DRYWALL_SQFT] ?: 0.0, 0.01)
        assertEquals("Clarified paint area is 350 sq ft", 350.0, answerEffects.takeoff[TakeoffKeys.PAINT_SQFT] ?: 0.0, 0.01)

        // ── 3. Update Draft Scope with clarified facts & measurements ──────────
        val workflow = ScopeGenerator.updateWithAnswers(draftWorkflow, answerEffects)

        assertNotNull(workflow)
        val sitePrepPhase = workflow.phases.first { it.id == Phases.SITEPREP }
        val drywallPhase = workflow.phases.first { it.id == Phases.DRYWALL }
        val paintPhase = workflow.phases.first { it.id == Phases.PAINT }
        val fixturesPhase = workflow.phases.first { it.id == Phases.FIXTURES }
        val demoPhase = workflow.phases.first { it.id == Phases.DEMO }

        // Scope items reflect clarified quantities and duration
        val drywallTask = drywallPhase.items.first { it.unit == "sqft" }
        assertEquals("Drywall task qty matches clarified 100 sq ft", 100.0, drywallTask.qty, 0.01)

        val paintTask = paintPhase.items.first { it.unit == "sqft" }
        assertEquals("Paint task qty matches clarified 350 sq ft", 350.0, paintTask.qty, 0.01)

        assertTrue("Site prep phase preserved", sitePrepPhase.items.isNotEmpty())
        assertTrue("Fixtures phase preserved", fixturesPhase.items.isNotEmpty())
        assertTrue("Demo phase preserved", demoPhase.items.isNotEmpty())

        // ── 4. Approve Scope and Calculate Accurate Cost ────────────────────────
        val costResult = ScopeCostCalculator.calculate(
            projectId = workflow.projectId,
            estimateId = UUID.randomUUID().toString(),
            scope = workflow,
            costBookDao = FakeCostBookDao(),
            answerEffects = answerEffects
        )

        // Drywall sheets: ceil(100 / 32) = 4 sheets
        val drywallMat = costResult.lines.first { it.phase == Phases.DRYWALL && it.unit == "sheet" }
        assertEquals("100 sq ft requires 4 sheets of backer board", 4.0, drywallMat.qty, 0.01)

        // Paint gallons: ceil(350 * 2 / 350) = 2 gal
        val paintMat = costResult.lines.first { it.phase == Phases.PAINT && it.unit == "gal" }
        assertEquals("350 sq ft with 2 coats requires 2 gallons", 2.0, paintMat.qty, 0.01)

        // Fixture material unit cost is $0.00 since client supplied
        val stallMat = costResult.lines.firstOrNull { it.phase == Phases.FIXTURES && it.unit == "ea" }
        assertNotNull("Fixture material line must exist in ${costResult.lines}", stallMat)
        assertEquals("Client supplied fixture has $0 material unit cost", 0.0, stallMat!!.materialUnitCost, 0.01)

        // 1. One consolidated labor line per active phase
        val laborLines = costResult.lines.filter { it.unit == "HRS" }
        val activePhases = workflow.phases.filter { it.isIncluded }
        assertEquals("Must have exactly 1 labor line per active phase", activePhases.size, laborLines.size)

        // 2. Total labor hours strictly reflects the set 3-day timeline (3 * 8 = 24.0 hrs)
        val totalLabor = laborLines.sumOf { it.qty }
        assertEquals("Total labor hours across project must strictly reflect set 3-day timeline (24 hrs)", 24.0, totalLabor, 0.5)

        // 3. Paint and Drywall labor lines are present and proportional
        val paintLabor = costResult.lines.first { it.phase == Phases.PAINT && it.unit == "HRS" }
        assertTrue("Paint labor line is present and proportional", paintLabor.qty > 5.0)

        val drywallLabor = costResult.lines.first { it.phase == Phases.DRYWALL && it.unit == "HRS" }
        assertTrue("Drywall labor line is present and proportional", drywallLabor.qty > 2.0)
    }
}
