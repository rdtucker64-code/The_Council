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
 * End-to-end integration tests verifying the full estimator pipeline:
 *   SpecExtractor -> Clarifier -> RecursiveEstimator.generate()
 *
 * Covers 4 core briefs:
 *   A. Shower remodel with drain relocation
 *   B. Lean-to roof structural assembly
 *   C. Electrical garage outlets and subpanel
 *   D. Vague bathroom remodel
 */
class EstimatorPipelineEndToEndTest {

    // ─── Fake LLM Session ───────────────────────────────────────────────────────

    class FakeLlmSession(
        private val handler: (system: String, user: String) -> String
    ) : LlmSession {
        val calls = mutableListOf<CallRecord>()
        data class CallRecord(val system: String, val user: String, val thinking: Boolean)

        override suspend fun generate(
            system: String,
            user: String,
            maxTokens: Int,
            temperature: Double,
            imagePath: String?,
            thinking: Boolean
        ): String {
            calls.add(CallRecord(system, user, thinking))
            return handler(system, user)
        }
    }

    // ─── In-Memory Test DAOs ────────────────────────────────────────────────────

    class FakeProjectDao : ProjectDao {
        val projects = mutableMapOf<String, ProjectEntity>()
        override fun observeAll(): Flow<List<ProjectEntity>> = flowOf(projects.values.toList())
        override fun observeByStatus(status: String): Flow<List<ProjectEntity>> = flowOf(projects.values.filter { it.status == status })
        override fun observe(id: String): Flow<ProjectEntity?> = flowOf(projects[id])
        override suspend fun get(id: String): ProjectEntity? = projects[id]
        override suspend fun getProjectsSync(): List<ProjectEntity> = projects.values.toList()
        override suspend fun upsert(project: ProjectEntity) { projects[project.id] = project }
        override suspend fun setStatus(id: String, status: String, now: Long) {
            projects[id]?.let { projects[id] = it.copy(status = status, updatedAt = now) }
        }
        override suspend fun setTotals(id: String, quoted: Double, actual: Double, now: Long) {
            projects[id]?.let { projects[id] = it.copy(quotedTotal = quoted, actualMaterialCost = actual, updatedAt = now) }
        }
        override suspend fun setCompressed(id: String, compressed: Boolean) {
            projects[id]?.let { projects[id] = it.copy(compressed = compressed) }
        }
        override suspend fun delete(id: String) { projects.remove(id) }
    }

    class FakeEstimateDao : EstimateDao {
        val estimates = mutableMapOf<String, EstimateEntity>()
        override fun observeForProject(projectId: String): Flow<List<EstimateEntity>> = flowOf(estimates.values.filter { it.projectId == projectId })
        override suspend fun latestForProject(projectId: String): EstimateEntity? = estimates.values.filter { it.projectId == projectId && it.status != "superseded" }.maxByOrNull { it.revision }
        override fun observe(id: String): Flow<EstimateEntity?> = flowOf(estimates[id])
        override suspend fun get(id: String): EstimateEntity? = estimates[id]
        override suspend fun getForProject(projectId: String): List<EstimateEntity> = estimates.values.filter { it.projectId == projectId }
        override suspend fun upsert(estimate: EstimateEntity) { estimates[estimate.id] = estimate }
        override suspend fun setStatus(id: String, status: String, at: Long?) {
            estimates[id]?.let { estimates[id] = it.copy(status = status, approvedAt = at) }
        }
        override suspend fun setDisplayMode(id: String, mode: String) {
            estimates[id]?.let { estimates[id] = it.copy(displayMode = mode) }
        }
        override suspend fun setHideMarkup(id: String, hide: Boolean) {
            estimates[id]?.let { estimates[id] = it.copy(hideMarkup = hide) }
        }
        override suspend fun setTotals(id: String, mat: Double, lab: Double, fees: Double, total: Double) {
            estimates[id]?.let { estimates[id] = it.copy(subtotalMaterials = mat, subtotalLabor = lab, subtotalFees = fees, grandTotal = total) }
        }
        override suspend fun supersedeOthers(projectId: String, keepId: String) {
            estimates.values.filter { it.projectId == projectId && it.id != keepId }.forEach {
                estimates[it.id] = it.copy(status = "superseded")
            }
        }
        override suspend fun delete(id: String) { estimates.remove(id) }
    }

    class FakeEstimateLineDao : EstimateLineDao {
        val lines = mutableListOf<EstimateLineEntity>()
        override fun observeForEstimate(estimateId: String): Flow<List<EstimateLineEntity>> = flowOf(lines.filter { it.estimateId == estimateId })
        override suspend fun getForEstimate(estimateId: String): List<EstimateLineEntity> = lines.filter { it.estimateId == estimateId }
        override suspend fun upsert(line: EstimateLineEntity) {
            lines.removeAll { it.id == line.id }
            lines.add(line)
        }
        override suspend fun upsertAll(linesList: List<EstimateLineEntity>) {
            linesList.forEach { upsert(it) }
        }
        override suspend fun update(line: EstimateLineEntity) { upsert(line) }
        override suspend fun delete(id: String) { lines.removeAll { it.id == id } }
        override suspend fun deletePhase(estimateId: String, phase: String) {
            lines.removeAll { it.estimateId == estimateId && it.phase == phase }
        }
        override suspend fun deleteAllForEstimate(estimateId: String) {
            lines.removeAll { it.estimateId == estimateId }
        }
    }

    class FakeEstimateFeeDao : EstimateFeeDao {
        val fees = mutableListOf<EstimateFeeEntity>()
        override fun observeForEstimate(estimateId: String): Flow<List<EstimateFeeEntity>> = flowOf(fees.filter { it.estimateId == estimateId })
        override suspend fun getForEstimate(estimateId: String): List<EstimateFeeEntity> = fees.filter { it.estimateId == estimateId }
        override suspend fun upsert(fee: EstimateFeeEntity) {
            fees.removeAll { it.id == fee.id }
            fees.add(fee)
        }
        override suspend fun upsertAll(feesList: List<EstimateFeeEntity>) {
            feesList.forEach { upsert(it) }
        }
        override suspend fun delete(id: String) { fees.removeAll { it.id == id } }
        override suspend fun deleteAllForEstimate(estimateId: String) {
            fees.removeAll { it.estimateId == estimateId }
        }
    }

    class FakeScopeItemDao : ScopeItemDao {
        val items = mutableListOf<ScopeItemEntity>()
        override fun observeForProject(projectId: String): Flow<List<ScopeItemEntity>> = flowOf(items.filter { it.projectId == projectId })
        override suspend fun getForProject(projectId: String): List<ScopeItemEntity> = items.filter { it.projectId == projectId }
        override suspend fun upsert(item: ScopeItemEntity) {
            items.removeAll { it.id == item.id }
            items.add(item)
        }
        override suspend fun upsertAll(itemsList: List<ScopeItemEntity>) {
            itemsList.forEach { upsert(it) }
        }
        override suspend fun setDone(id: String, done: Boolean, at: Long?) {
            val idx = items.indexOfFirst { it.id == id }
            if (idx >= 0) items[idx] = items[idx].copy(done = done, doneAt = at)
        }
        override suspend fun delete(id: String) { items.removeAll { it.id == id } }
        override suspend fun deleteAllForProject(projectId: String) {
            items.removeAll { it.projectId == projectId }
        }
    }

    class FakeTakeoffInputDao : TakeoffInputDao {
        val inputs = mutableListOf<TakeoffInputEntity>()
        override suspend fun getForProject(projectId: String): List<TakeoffInputEntity> = inputs.filter { it.projectId == projectId }
        override fun observeForProject(projectId: String): Flow<List<TakeoffInputEntity>> = flowOf(inputs.filter { it.projectId == projectId })
        override suspend fun upsertAll(inputsList: List<TakeoffInputEntity>) {
            inputsList.forEach { input ->
                inputs.removeAll { it.projectId == input.projectId && it.key == input.key }
                inputs.add(input)
            }
        }
        override suspend fun deleteAllForProject(projectId: String) {
            inputs.removeAll { it.projectId == projectId }
        }
    }

    class FakeGenerationRunDao : GenerationRunDao {
        val runs = mutableListOf<GenerationRunEntity>()
        override fun observeForProject(projectId: String): Flow<List<GenerationRunEntity>> = flowOf(runs.filter { it.projectId == projectId })
        override suspend fun upsert(run: GenerationRunEntity) {
            runs.removeAll { it.id == run.id }
            runs.add(run)
        }
        override suspend fun deleteAllForProject(projectId: String) {
            runs.removeAll { it.projectId == projectId }
        }
    }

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
        override suspend fun upsertAll(entriesList: List<CostBookEntity>) {
            entriesList.forEach { entries[it.key] = it }
        }
        override suspend fun upsert(entry: CostBookEntity) {
            entries[entry.key] = entry
        }
        override suspend fun deleteAll() {
            entries.clear()
        }
    }

    class TestDaoContainer {
        val projectDao = FakeProjectDao()
        val estimateDao = FakeEstimateDao()
        val lineDao = FakeEstimateLineDao()
        val feeDao = FakeEstimateFeeDao()
        val scopeDao = FakeScopeItemDao()
        val takeoffDao = FakeTakeoffInputDao()
        val runDao = FakeGenerationRunDao()
        val costBookDao = FakeCostBookDao()

        fun createEstimator(session: LlmSession): RecursiveEstimator {
            return RecursiveEstimator(
                llm = session,
                projectDao = projectDao,
                estimateDao = estimateDao,
                lineDao = lineDao,
                feeDao = feeDao,
                scopeDao = scopeDao,
                takeoffDao = takeoffDao,
                runDao = runDao,
                costBookDao = costBookDao
            )
        }
    }

    // ─── Test A: Shower remodel with drain relocation ───────────────────────────

    @Test
    fun testBriefA_ShowerRemodelWithDrainRelocation() = runBlocking {
        val brief = "Remove the existing tub. Client is supplying a walk-in shower stall. Keep the existing mixing valve but relocate the drain 18 inches. Patch greenboard behind it and repaint the bathroom. No permit needed."

        val session = FakeLlmSession { system, user ->
            when {
                system.contains("contractor's estimating assistant") -> """
                    ITEM: Walk-in shower stall
                    Trade: fixtures
                    Action: replace
                    Supplier: client
                    Qty: 1
                    Unit: ea
                    Location: bathroom
                    Details: client is supplying a walk-in shower stall
                    Stated: Client is supplying a walk-in shower stall

                    ITEM: Shower valve
                    Trade: plumbing
                    Action: keep
                    Supplier: contractor
                    Qty: 1
                    Unit: ea
                    Location: bathroom
                    Details: keep the existing mixing valve
                    Stated: Keep the existing mixing valve

                    ITEM: Shower drain
                    Trade: plumbing
                    Action: replace
                    Supplier: contractor
                    Qty: 1
                    Unit: lot
                    Location: bathroom
                    Details: relocate the drain 18 inches
                    Stated: relocate the drain 18 inches

                    ITEM: Drywall patch
                    Trade: drywall
                    Action: repair
                    Supplier: contractor
                    Qty: 32
                    Unit: sqft
                    Location: bathroom
                    Details: patch greenboard behind it
                    Stated: Patch greenboard behind it

                    ITEM: Paint bathroom
                    Trade: paint
                    Action: new
                    Supplier: contractor
                    Qty: 120
                    Unit: sqft
                    Location: bathroom
                    Details: repaint the bathroom
                    Stated: repaint the bathroom
                """.trimIndent()
                system.contains("things a contractor would FORGET") -> "[]"
                system.contains("infer missing takeoff") -> "{}"
                system.contains("plan the trades and phases") -> """["fixtures", "plumbing", "drywall", "paint", "demo", "siteprep"]"""
                system.contains("listing every MATERIAL and every LABOR task") -> {
                    if (user.contains("drain", ignoreCase = true)) {
                        """
                        LINE: Relocate existing shower drain rough-in 18 inches
                        Qty: 1
                        Unit: EA
                        Price: 150.00
                        LINE: Plumber labor to relocate drain 18 inches
                        Qty: 4.0
                        Unit: HRS
                        Price: 0.0
                        """.trimIndent()
                    } else if (user.contains("shower", ignoreCase = true)) {
                        """
                        LINE: Walk-in shower stall (client supplied)
                        Qty: 1
                        Unit: EA
                        Price: 0.0
                        LINE: Install client-supplied shower stall labor
                        Qty: 8.0
                        Unit: HRS
                        Price: 0.0
                        """.trimIndent()
                    } else if (user.contains("drywall", ignoreCase = true) || user.contains("greenboard", ignoreCase = true)) {
                        """
                        LINE: Greenboard drywall sheets 1/2 in
                        Qty: 2
                        Unit: SHEET
                        Price: 18.50
                        LINE: Drywall repair labor
                        Qty: 3.0
                        Unit: HRS
                        Price: 0.0
                        """.trimIndent()
                    } else {
                        """
                        LINE: Bathroom paint satin finish
                        Qty: 1
                        Unit: GAL
                        Price: 45.00
                        LINE: Painter labor
                        Qty: 4.0
                        Unit: HRS
                        Price: 0.0
                        """.trimIndent()
                    }
                }
                system.contains("review ONE trade's lines") -> "NONE"
                system.contains("final gap check") -> "[]"
                else -> ""
            }
        }

        val daos = TestDaoContainer()
        val estimator = daos.createEstimator(session)

        // 1. Spec extraction
        val extractResult = SpecExtractor.extract(brief, session)
        val spec = extractResult.spec

        // Expect: spec has shower.unit supplier=CLIENT, shower.valve action=KEEP, shower.drain action=REPLACE
        val showerUnit = spec.item("shower.unit")
        assertNotNull("shower.unit should be extracted", showerUnit)
        assertEquals(Supplier.CLIENT, showerUnit!!.supplier)

        val showerValve = spec.item("shower.valve")
        assertNotNull("shower.valve should be extracted", showerValve)
        assertEquals(WorkAction.KEEP, showerValve!!.action)

        val showerDrain = spec.item("shower.drain")
        assertNotNull("shower.drain should be extracted", showerDrain)
        assertEquals(WorkAction.REPLACE, showerDrain!!.action)

        // 2. Clarifying questions
        val detected = DeterministicScope.score(brief, TakeoffInputs(emptyMap()).withWorkContext(brief)).map { it.phase }
        val qResult = Clarifier(session).questions(brief, detected, emptySet(), spec = spec)
        val questions = qResult.questions.questions

        // Expect: no question about who supplies the shower or what happens to the valve/drain
        assertTrue(
            "No question about shower supplier should be asked",
            questions.none { it.slot == "shower.supplier" || it.id.contains("supply") || it.prompt.contains("suppl", ignoreCase = true) }
        )
        assertTrue(
            "No question about shower valve should be asked",
            questions.none { it.id.contains("valve") || it.prompt.contains("valve", ignoreCase = true) }
        )
        assertTrue(
            "No question about shower drain should be asked",
            questions.none { it.id.contains("drain") || it.prompt.contains("drain", ignoreCase = true) }
        )

        // 3. Generation
        val answerEffects = QuestionEngine.apply(questions, emptyMap(), spec)
        val genResult = estimator.generate(
            projectName = "Bathroom Remodel",
            brief = brief,
            answerEffects = answerEffects,
            spec = spec
        )

        // Expect: scope sheet and quote both contain a drain relocation item
        val quoteHasDrainRelocation = genResult.lines.any {
            it.description.contains("drain", ignoreCase = true) && it.description.contains("relocat", ignoreCase = true)
        }
        assertTrue("Quote lines must contain a drain relocation item", quoteHasDrainRelocation)

        val scopeHasDrainRelocation = genResult.scopeItems.any {
            it.description.contains("drain", ignoreCase = true) && it.description.contains("relocat", ignoreCase = true)
        }
        assertTrue("Scope sheet must contain a drain relocation item", scopeHasDrainRelocation)
    }

    // ─── Test B: Lean-to roof structural assembly ───────────────────────────────

    @Test
    fun testBriefB_LeanToRoofAssembly() = runBlocking {
        val brief = "Build a new lean-to roof off the side of the barn, 10 feet wide, 6 feet out, 3 ply 2x8 beam, 2x8 rafters 16 on center, metal roofing."

        val session = FakeLlmSession { system, _ ->
            when {
                system.contains("contractor's estimating assistant") -> """
                    ITEM: Lean-to roof structure
                    Trade: framing
                    Action: new
                    Supplier: contractor
                    Qty: 1
                    Unit: lot
                    Location: side of the barn
                    Details: 10 feet wide, 6 feet out, 3 ply 2x8 beam, 2x8 rafters 16 on center, metal roofing
                    Stated: Build a new lean-to roof off the side of the barn
                """.trimIndent()
                system.contains("things a contractor would FORGET") -> "[]"
                system.contains("infer missing takeoff") -> "{}"
                system.contains("plan the trades and phases") -> """["framing", "roofing"]"""
                system.contains("review ONE trade's lines") -> "NONE"
                system.contains("final gap check") -> "[]"
                else -> ""
            }
        }

        val daos = TestDaoContainer()
        val estimator = daos.createEstimator(session)

        // 1. Spec extraction
        val extractResult = SpecExtractor.extract(brief, session)
        val spec = extractResult.spec

        // 2. Clarifying questions
        val detected = DeterministicScope.score(brief, TakeoffInputs(emptyMap()).withWorkContext(brief)).map { it.phase }
        val qResult = Clarifier(session).questions(brief, detected, emptySet(), spec = spec)
        val questions = qResult.questions.questions

        // Expect: no question containing "layers" or "damaged"
        assertTrue(
            "No question should contain 'layers'",
            questions.none { it.prompt.contains("layers", ignoreCase = true) }
        )
        assertTrue(
            "No question should contain 'damaged'",
            questions.none { it.prompt.contains("damaged", ignoreCase = true) }
        )

        val answers = mutableMapOf<String, Answer>()
        val roofCoveringQ = questions.find { it.id == "q_roof_covering" }
        if (roofCoveringQ != null) {
            answers[roofCoveringQ.id] = Answer("roof_metal")
        }
        val answerEffects = QuestionEngine.apply(questions, answers, spec)

        // Expect: assembly path
        val parsedSpec = BriefSpecParser.parse(brief, TakeoffInputs(emptyMap()), answerEffects)
        assertNotNull("BriefSpecParser should parse the lean-to spec", parsedSpec)
        assertTrue("Parsed AssemblySpec must be usable", parsedSpec!!.usable)
        assertEquals("lean_to", parsedSpec.kind)

        // 3. Generation
        val genResult = estimator.generate(
            projectName = "Barn Lean-To",
            brief = brief,
            answerEffects = answerEffects,
            spec = spec
        )

        // Expect: lines include beam, rafters, posts, hardware, ledger fasteners, roofing
        val lines = genResult.lines
        val hasBeam = lines.any {
            it.description.contains("beam", ignoreCase = true) ||
                (it.description.contains("2 In. X 8 In", ignoreCase = true) && it.description.contains("10 Ft", ignoreCase = true))
        }
        val hasRafters = lines.any {
            it.description.contains("rafter", ignoreCase = true) ||
                (it.description.contains("2 In. X 8 In", ignoreCase = true) && it.description.contains("8 Ft", ignoreCase = true))
        }
        val hasPosts = lines.any {
            it.description.contains("post", ignoreCase = true) ||
                it.description.contains("4 In. X 4 In", ignoreCase = true)
        }
        val hasHardware = lines.any {
            it.description.contains("connector", ignoreCase = true) ||
                it.description.contains("tie", ignoreCase = true) ||
                it.description.contains("hardware", ignoreCase = true) ||
                it.description.contains("column cap", ignoreCase = true)
        }
        val hasLedgerFasteners = lines.any {
            it.description.contains("lag screw", ignoreCase = true) ||
                it.description.contains("carriage bolt", ignoreCase = true) ||
                (it.description.contains("ledger", ignoreCase = true) && it.description.contains("flashing", ignoreCase = true))
        }
        val hasRoofing = lines.any {
            it.phase == Phases.ROOFING ||
                it.description.contains("metal roof", ignoreCase = true) ||
                it.description.contains("galvalume", ignoreCase = true)
        }

        assertTrue("Lines must include beam", hasBeam)
        assertTrue("Lines must include rafters", hasRafters)
        assertTrue("Lines must include posts", hasPosts)
        assertTrue("Lines must include hardware", hasHardware)
        assertTrue("Lines must include ledger fasteners", hasLedgerFasteners)
        assertTrue("Lines must include roofing", hasRoofing)
    }

    // ─── Test C: Electrical garage outlets and subpanel ─────────────────────────

    @Test
    fun testBriefC_ElectricalGarageOutletsAndSubpanel() = runBlocking {
        val brief = "Add six outlets and a 100 amp subpanel in the garage."

        val session = FakeLlmSession { system, user ->
            when {
                system.contains("contractor's estimating assistant") -> """
                    ITEM: Six garage electrical outlets
                    Trade: electrical
                    Action: new
                    Supplier: contractor
                    Qty: 6
                    Unit: ea
                    Location: garage
                    Details: Add six outlets
                    Stated: Add six outlets

                    ITEM: 100 amp subpanel
                    Trade: electrical
                    Action: new
                    Supplier: contractor
                    Qty: 1
                    Unit: ea
                    Location: garage
                    Details: 100 amp subpanel in the garage
                    Stated: 100 amp subpanel in the garage
                """.trimIndent()
                system.contains("things a contractor would FORGET") -> "[]"
                system.contains("infer missing takeoff") -> """{"outlet.count": 6.0}"""
                system.contains("plan the trades and phases") -> """["electrical"]"""
                system.contains("listing every MATERIAL and every LABOR task") -> {
                    """
                    LINE: 1-gang electrical device boxes
                    Qty: 6
                    Unit: EA
                    Price: 2.50
                    LINE: 15A duplex receptacles
                    Qty: 6
                    Unit: EA
                    Price: 3.50
                    LINE: Duplex receptacle cover plates
                    Qty: 6
                    Unit: EA
                    Price: 1.25
                    LINE: 12/2 Romex electrical wire
                    Qty: 150
                    Unit: FT
                    Price: 0.75
                    LINE: Electrician labor for outlets
                    Qty: 6.0
                    Unit: HRS
                    Price: 0.0
                    LINE: 100 amp main lug load center subpanel
                    Qty: 1
                    Unit: EA
                    Price: 165.00
                    LINE: 20A single pole circuit breakers
                    Qty: 6
                    Unit: EA
                    Price: 8.50
                    LINE: Electrician labor for subpanel
                    Qty: 4.0
                    Unit: HRS
                    Price: 0.0
                    """.trimIndent()
                }
                system.contains("review ONE trade's lines") -> "NONE"
                system.contains("final gap check") -> "[]"
                else -> ""
            }
        }

        val daos = TestDaoContainer()
        val estimator = daos.createEstimator(session)

        // 1. Spec extraction
        val extractResult = SpecExtractor.extract(brief, session)
        val spec = extractResult.spec

        // Expect: spec has electrical items
        val electricalItems = spec.items.filter { it.trade.equals("electrical", ignoreCase = true) }
        assertTrue("Spec must contain electrical items", electricalItems.isNotEmpty())

        // 2. Clarifying questions
        val detected = DeterministicScope.score(brief, TakeoffInputs(emptyMap()).withWorkContext(brief)).map { it.phase }
        val qResult = Clarifier(session).questions(brief, detected, emptySet(), spec = spec)
        val questions = qResult.questions.questions
        val answerEffects = QuestionEngine.apply(questions, emptyMap(), spec)

        // 3. Generation
        val genResult = estimator.generate(
            projectName = "Garage Electrical",
            brief = brief,
            answerEffects = answerEffects,
            spec = spec
        )

        // Expect: takeoff has outlet count 6
        val storedTakeoff = daos.takeoffDao.getForProject(genResult.projectId)
        val outletCountTakeoff = storedTakeoff.find { it.key == TakeoffKeys.OUTLET_COUNT }
        assertNotNull("Takeoff must have OUTLET_COUNT entry", outletCountTakeoff)
        assertEquals(6.0, outletCountTakeoff!!.value, 0.01)

        // Expect: lines include boxes, receptacles, cover plates, wire, breakers
        val lines = genResult.lines
        val hasBoxes = lines.any { it.description.contains("box", ignoreCase = true) }
        val hasReceptacles = lines.any { it.description.contains("receptacle", ignoreCase = true) || it.description.contains("outlet", ignoreCase = true) }
        val hasCoverPlates = lines.any { it.description.contains("cover plate", ignoreCase = true) || it.description.contains("plate", ignoreCase = true) }
        val hasWire = lines.any { it.description.contains("wire", ignoreCase = true) || it.description.contains("romex", ignoreCase = true) }
        val hasBreakers = lines.any { it.description.contains("breaker", ignoreCase = true) }

        assertTrue("Lines must include boxes", hasBoxes)
        assertTrue("Lines must include receptacles", hasReceptacles)
        assertTrue("Lines must include cover plates", hasCoverPlates)
        assertTrue("Lines must include wire", hasWire)
        assertTrue("Lines must include breakers", hasBreakers)
    }

    // ─── Test D: Vague bathroom remodel ─────────────────────────────────────────

    @Test
    fun testBriefD_VagueBathroomRemodel() = runBlocking {
        val brief = "Redo the bathroom."

        val session = FakeLlmSession { system, _ ->
            when {
                system.contains("contractor's estimating assistant") -> """
                    ITEM: Bathroom remodel
                    Trade: fixtures
                    Action: unknown
                    Supplier: unknown
                    Qty: unknown
                    Unit: lot
                    Location: bathroom
                    Details: Complete bathroom overhaul
                    Stated: Redo the bathroom
                """.trimIndent()
                system.contains("things a contractor would FORGET") -> "[]"
                system.contains("infer missing takeoff") -> "{}"
                system.contains("plan the trades and phases") -> """["roofing", "siding", "plumbing", "fixtures"]"""
                system.contains("listing every MATERIAL and every LABOR task") -> """
                    LINE: Bathroom vanity cabinet with sink
                    Qty: 1
                    Unit: EA
                    Price: 450.00
                    LINE: Plumber labor to install vanity
                    Qty: 3.0
                    Unit: HRS
                    Price: 0.0
                """.trimIndent()
                system.contains("review ONE trade's lines") -> "NONE"
                system.contains("final gap check") -> "[]"
                else -> ""
            }
        }

        val daos = TestDaoContainer()
        val estimator = daos.createEstimator(session)

        // 1. Spec extraction
        val extractResult = SpecExtractor.extract(brief, session)
        val spec = extractResult.spec

        // 2. Clarifying questions
        val detected = DeterministicScope.score(brief, TakeoffInputs(emptyMap()).withWorkContext(brief)).map { it.phase }
        val qResult = Clarifier(session).questions(brief, detected, emptySet(), spec = spec)
        val questions = qResult.questions.questions

        // Expect: gap questions cover action and supplier
        val gapQuestions = questions.filter { it.id.startsWith("gap_") || it.field != null }
        assertTrue(
            "Gap questions must cover action",
            gapQuestions.any { it.field == "action" || it.id.endsWith("_action") || it.prompt.contains("happening", ignoreCase = true) }
        )
        assertTrue(
            "Gap questions must cover supplier",
            gapQuestions.any { it.field == "supplier" || it.id.endsWith("_supplier") || it.prompt.contains("suppl", ignoreCase = true) }
        )

        // 3. Generation (Expect: no crash; no phases invented beyond what evidence supports)
        val answerEffects = QuestionEngine.apply(questions, emptyMap(), spec)
        val genResult = estimator.generate(
            projectName = "Bathroom Renovation",
            brief = brief,
            answerEffects = answerEffects,
            spec = spec
        )

        assertNotNull("Generation result must not be null", genResult)
        assertTrue("EstimateId must be present", genResult.estimateId.isNotBlank())

        // No phases invented beyond what evidence supports (e.g. no roofing, siding, foundation, framing)
        val unevidencedPhases = setOf(Phases.ROOFING, Phases.SIDING, Phases.FOUNDATION, Phases.FRAMING)
        val usedPhases = genResult.lines.map { it.phase }.toSet()
        for (phase in unevidencedPhases) {
            assertFalse("Phase $phase was invented without evidence", usedPhases.contains(phase))
        }
    }
}
