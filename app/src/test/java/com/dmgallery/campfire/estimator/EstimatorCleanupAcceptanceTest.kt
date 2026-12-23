package com.dmgallery.campfire.estimator

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class EstimatorCleanupAcceptanceTest {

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
        override suspend fun upsert(entry: CostBookEntity) {
            entries[entry.key] = entry
        }
        override suspend fun upsertAll(entriesList: List<CostBookEntity>) {
            entriesList.forEach { entries[it.key] = it }
        }
        override suspend fun deleteAll() {
            entries.clear()
        }
    }

    private val fakeCostBookDao = FakeCostBookDao()

    // ─────────────────────────────────────────────────────────────────────────
    // BUG 1: Deduplication, Mobilize tools, Poly dust barrier, Crushed stone
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun testDurationAnswerDoesNotDuplicateMobilizeToolsOrOverwritePrepTasks() {
        val prepPhase = WorkflowPhase(
            id = Phases.SITEPREP,
            name = "Site Preparation",
            order = 1,
            items = listOf(
                ScopeTaskItem(phaseId = Phases.SITEPREP, description = "Clear work footprint and grade sloped ground level", qty = 1.0, unit = "lot"),
                ScopeTaskItem(phaseId = Phases.SITEPREP, description = "Lay heavy-duty tarps along work perimeter to catch debris", qty = 1.0, unit = "lot")
            )
        )
        val initialWorkflow = ScopeWorkflow(
            projectId = "test-proj",
            projectName = "Lean-to Project",
            brief = "Build a 60 sqft lean-to roof off barn",
            phases = listOf(prepPhase)
        )

        val answerEffects = AnswerEffects(
            raw = mapOf("q_duration" to "3 days"),
            takeoff = mapOf(TakeoffKeys.DURATION_DAYS to 3.0)
        )

        val updated = ScopeGenerator.updateWithAnswers(initialWorkflow, answerEffects)
        val sitePrepItems = updated.phases.first { it.id == Phases.SITEPREP }.items

        // Must not duplicate into 4 identical "Mobilize tools" tasks
        val mobilizeCount = sitePrepItems.count { it.description.contains("mobilize", ignoreCase = true) }
        assertTrue("Should not duplicate mobilize items (found $mobilizeCount)", mobilizeCount <= 1)

        // Real craftsmanship tasks must not be wiped out
        assertTrue("Grading task must be preserved", sitePrepItems.any { it.description.contains("grade", ignoreCase = true) })
        assertTrue("Tarp task must be preserved", sitePrepItems.any { it.description.contains("tarp", ignoreCase = true) })
    }

    @Test
    fun testExteriorJobDoesNotIncludePolyDustBarrier() = runBlocking {
        val brief = "Build a 10x6 lean-to roof off the side of the barn with deck blocks"
        val inputs = TakeoffInputs(mapOf(TakeoffKeys.FLOOR_SQFT to 60.0)).withWorkContext(brief)
        val workflow = ScopeGenerator.generateDeterministic(
            projectId = "ext-lean-to",
            projectName = "Exterior Lean-To",
            brief = brief,
            inputs = inputs
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "ext-lean-to",
            estimateId = "est-1",
            scope = workflow,
            costBookDao = fakeCostBookDao
        )

        // Exterior job must NEVER have poly dust barrier or zipper kit
        val dustBarrier = result.lines.find {
            it.description.contains("dust barrier", ignoreCase = true) || it.description.contains("zipper", ignoreCase = true)
        }
        assertNull("Exterior job must not include poly dust barrier & zipper kit", dustBarrier)
    }

    @Test
    fun testCrushedStoneIsNotDuplicatedInEstimateLines() = runBlocking {
        val brief = "10 feet wide, 6 feet out lean to with 2 deck blocks and 1 bag gravel per block"
        val inputs = TakeoffInputs(mapOf(TakeoffKeys.FLOOR_SQFT to 60.0)).withWorkContext(brief)
        val workflow = ScopeGenerator.generateDeterministic(
            projectId = "gravel-test",
            projectName = "Gravel Test",
            brief = brief,
            inputs = inputs
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "gravel-test",
            estimateId = "est-2",
            scope = workflow,
            costBookDao = fakeCostBookDao
        )

        val gravelLines = result.lines.filter {
            it.description.contains("crushed stone", ignoreCase = true) ||
                it.description.contains("gravel", ignoreCase = true) ||
                it.description.contains("paver base", ignoreCase = true)
        }

        // Must not duplicate crushed stone into 2 separate line items
        assertEquals("Must have exactly 1 crushed stone line item", 1, gravelLines.size)
        // Quantity should equal the post/deck block count (2 bags), not doubled (4 bags)
        assertEquals(2.0, gravelLines[0].qty, 0.01)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // BUG 2: Ply Parsing & Multiple Boards Calculation
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun testPlyParserRecognizesAllVariations() {
        assertEquals(2, PlyParser.pliesFor("2 ply 2x8 beam"))
        assertEquals(2, PlyParser.pliesFor("2-ply 2x8 beam"))
        assertEquals(2, PlyParser.pliesFor("two ply 2x8 beam"))
        assertEquals(2, PlyParser.pliesFor("double ply 2x8 beam"))
        assertEquals(2, PlyParser.pliesFor("doubled up 2x8 beam"))
        assertEquals(2, PlyParser.pliesFor("double 2x8 beam"))

        assertEquals(3, PlyParser.pliesFor("3 ply 2x8 beam"))
        assertEquals(3, PlyParser.pliesFor("3-ply 2x8 beam"))
        assertEquals(3, PlyParser.pliesFor("three ply 2x8 beam"))
        assertEquals(3, PlyParser.pliesFor("triple ply 2x8 beam"))
        assertEquals(3, PlyParser.pliesFor("tripled up 2x8 beam"))
        assertEquals(3, PlyParser.pliesFor("triple 2x8 beam"))

        assertEquals(4, PlyParser.pliesFor("4 ply 2x8 beam"))
        assertEquals(4, PlyParser.pliesFor("quad ply 2x8 beam"))
    }

    @Test
    fun testBeamPlyCalculatesMultipleBoards() {
        val beamTask2Ply = ScopeTaskItem(
            phaseId = Phases.FRAMING,
            description = "Assemble and erect double-ply 2x8 outer support beam",
            qty = 10.0,
            unit = "lf"
        )
        val spec2Ply = ScopeCostCalculator.resolveMaterialRequirement(
            item = beamTask2Ply,
            phaseId = Phases.FRAMING,
            contextBrief = "10 feet wide, 2 ply 2x8 beam"
        )
        // 10 LF beam with 2-ply requires 2 10ft boards
        assertEquals(2.0, spec2Ply.qty, 0.01)

        val beamTask3Ply = ScopeTaskItem(
            phaseId = Phases.FRAMING,
            description = "Assemble and erect triple-ply 2x8 outer support beam",
            qty = 10.0,
            unit = "lf"
        )
        val spec3Ply = ScopeCostCalculator.resolveMaterialRequirement(
            item = beamTask3Ply,
            phaseId = Phases.FRAMING,
            contextBrief = "10 feet wide, 3 ply 2x8 beam"
        )
        // 10 LF beam with 3-ply requires 3 10ft boards
        assertEquals(3.0, spec3Ply.qty, 0.01)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // BUG 3: Lumber Lumping (same nominal & length lumped, different sizes kept separate)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun testExactLumberLumpingAndSeparation() = runBlocking {
        // Framing phase containing:
        // - 2x8 10ft lumber for beam (2 boards for 2-ply)
        // - 2x8 10ft lumber for ledger (1 board)
        // - 2x8 8ft lumber for rafters (8 boards)
        // - 2x4 8ft prime stud (6 boards)
        val framingPhase = WorkflowPhase(
            id = Phases.FRAMING,
            name = "Framing",
            order = 3,
            items = listOf(
                ScopeTaskItem(phaseId = Phases.FRAMING, description = "Fasten 2x8 kiln-dried ledger board", qty = 10.0, unit = "lf"),
                ScopeTaskItem(phaseId = Phases.FRAMING, description = "Assemble double-ply 2x8 beam", qty = 10.0, unit = "lf"),
                ScopeTaskItem(phaseId = Phases.FRAMING, description = "Install 2x8 rafters 8ft long", qty = 8.0, unit = "ea"),
                ScopeTaskItem(phaseId = Phases.FRAMING, description = "Install 2x4 studs 8ft long", qty = 6.0, unit = "ea")
            )
        )
        val workflow = ScopeWorkflow(
            projectId = "lumber-lump-test",
            projectName = "Lumber Lump Test",
            brief = "10 feet wide, 6 feet out lean to, 2 ply 2x8 beam, 2x8 rafters, 2x4 framing",
            phases = listOf(framingPhase)
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "lumber-lump-test",
            estimateId = "est-3",
            scope = workflow,
            costBookDao = fakeCostBookDao
        )

        val lumberLines = result.lines.filter { it.unit == "ea" || it.description.contains("lumber", ignoreCase = true) || it.description.contains("stud", ignoreCase = true) }

        // 1. The 2x8 10ft beam (2 boards) and ledger (1 board) must be lumped together into one line
        val beamLedgerLumped = lumberLines.filter { it.description.contains("2x8 10ft", ignoreCase = true) }
        assertEquals("Beam and ledger of same size (2x8 10ft) must lump into 1 line", 1, beamLedgerLumped.size)
        assertEquals("Combined 2x8 10ft quantity must sum (2 beam + 1 ledger = 3)", 3.0, beamLedgerLumped[0].qty, 0.01)

        // 2. The 2x8 8ft rafters must stay separate from the 10ft lumber
        val raftersSeparate = lumberLines.filter { it.description.contains("2x8 8ft", ignoreCase = true) }
        assertEquals("2x8 8ft rafters must remain a separate line from 10ft", 1, raftersSeparate.size)
        assertEquals(8.0, raftersSeparate[0].qty, 0.01)

        // 3. The 2x4 8ft studs must stay separate from 2x8s
        val studsSeparate = lumberLines.filter { it.description.contains("2x4", ignoreCase = true) }
        assertEquals("2x4 lumber must remain separate from 2x8s", 1, studsSeparate.size)
        assertEquals(6.0, studsSeparate[0].qty, 0.01)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // BUG 4: Remove all parentheses in line items
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun testNoParenthesesInEstimateLines() = runBlocking {
        val brief = "10 feet wide, 6 feet out lean to roof off the barn, 2 ply 2x8 beam, 2x8 rafters, 5/8 OSB sheathing, deck blocks"
        val inputs = TakeoffInputs(mapOf(TakeoffKeys.FLOOR_SQFT to 60.0)).withWorkContext(brief)
        val workflow = ScopeGenerator.generateDeterministic(
            projectId = "paren-test",
            projectName = "Clean Names Test",
            brief = brief,
            inputs = inputs
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "paren-test",
            estimateId = "est-4",
            scope = workflow,
            costBookDao = fakeCostBookDao
        )

        assertTrue("Must generate estimate lines", result.lines.isNotEmpty())

        for (line in result.lines) {
            assertFalse(
                "Line item description must not contain parentheses: '${line.description}'",
                line.description.contains("(") || line.description.contains(")")
            )
            assertFalse(
                "Line item description must not contain square brackets: '${line.description}'",
                line.description.contains("[") || line.description.contains("]")
            )
        }

        // Labor line must be cleanly named "Labor" (or explicitly labeled when days are not set, with no parentheses)
        val laborLines = result.lines.filter { it.unit == "HRS" }
        assertTrue("Must have labor lines", laborLines.isNotEmpty())
        for (ll in laborLines) {
            assertTrue("Labor line description should start with 'Labor': ${ll.description}", ll.description.startsWith("Labor"))
        }
    }
}
