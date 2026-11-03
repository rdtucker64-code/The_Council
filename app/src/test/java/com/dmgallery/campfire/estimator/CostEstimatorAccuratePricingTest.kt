package com.dmgallery.campfire.estimator

import com.dmgallery.campfire.estimator.pdf.EstimateCsvExporter
import com.dmgallery.campfire.estimator.pdf.ProjectBreakdownNarrative
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class CostEstimatorAccuratePricingTest {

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
        override suspend fun upsertAll(entries: List<CostBookEntity>) {
            entries.forEach { this.entries[it.key] = it }
        }
        override suspend fun deleteAll() {
            entries.clear()
        }
    }

    @Test
    fun testCostBookDefaultsSeedingAndPricing() = runBlocking {
        val costBook = FakeCostBookDao()
        assertEquals(0, costBook.count())

        CostBookDefaults.seedIfEmpty(costBook)
        assertTrue("Must seed over 50 real items", costBook.count() >= 50)

        // Verify key prices matching Shannon Cope's Lean-To (EST-42e2)
        val deckBlock = costBook.findByName("Deck Block")
        assertNotNull(deckBlock)
        assertEquals(18.34, deckBlock!!.lastUnitCost, 0.001)

        val post = costBook.findByName("Timber Post")
        assertNotNull(post)
        assertEquals(31.09, post!!.lastUnitCost, 0.001)

        val osb = costBook.findByName("OSB Roof Sheathing")
        assertNotNull(osb)
        assertEquals(30.51, osb!!.lastUnitCost, 0.001)

        val ledger = costBook.findByName("Framing Lumber Ledger")
        assertNotNull(ledger)
        assertEquals(26.27, ledger!!.lastUnitCost, 0.001)

        val beam = costBook.findByName("Framing Lumber for Beam")
        assertNotNull(beam)
        assertEquals(18.24, beam!!.lastUnitCost, 0.001)

        val rafters = costBook.findByName("Framing Lumber Rafters")
        assertNotNull(rafters)
        assertEquals(9.32, rafters!!.lastUnitCost, 0.001)

        // Verify key prices matching Pete Plummer's Shower Remodel (EST-881c)
        val compound = costBook.findByName("Joint Compound")
        assertNotNull(compound)
        assertEquals(25.18, compound!!.lastUnitCost, 0.001)

        val meshTape = costBook.findByName("Fiberglass Mesh")
        assertNotNull(meshTape)
        assertEquals(18.95, meshTape!!.lastUnitCost, 0.001)

        val paint = costBook.findByName("Acrylic Latex Paint")
        assertNotNull(paint)
        assertEquals(44.18, paint!!.lastUnitCost, 0.001)

        val primer = costBook.findByName("Water-Based Primer-Sealer")
        assertNotNull(primer)
        assertEquals(30.18, primer!!.lastUnitCost, 0.001)

        val silicone = costBook.findByName("Silicone Kitchen and Bath")
        assertNotNull(silicone)
        assertEquals(14.21, silicone!!.lastUnitCost, 0.001)

        val dwv = costBook.findByName("DWV Drain Pipe")
        assertNotNull(dwv)
        assertEquals(49.20, dwv!!.lastUnitCost, 0.001)

        val fernco = costBook.findByName("Flexible Coupling")
        assertNotNull(fernco)
        assertEquals(16.60, fernco!!.lastUnitCost, 0.001)
    }

    @Test
    fun testLeanToScopeAndEstimateCsvExport() = runBlocking {
        val brief = "construct 6ft x 10ft lean-to roof attached to barn for ATV storage, install 2x8 ledger board with flashing, triple 2x8 beam on 4x4 pressure-treated posts with concrete deck blocks, 2x8 rafters at 4/12 pitch, and 5/8 in OSB sheathing"
        val projectId = UUID.randomUUID().toString()
        val estimateId = "EST-42e2"

        // 1. Generate Scope
        val workflow = ScopeGenerator.generate(
            projectId = projectId,
            projectName = "Shannon Cope",
            brief = brief
        )
        assertNotNull(workflow)

        // 2. Calculate Costs with Seeded CostBook
        val costBook = FakeCostBookDao()
        CostBookDefaults.seedIfEmpty(costBook)

        val costResult = ScopeCostCalculator.calculate(
            projectId = projectId,
            estimateId = estimateId,
            scope = workflow,
            costBookDao = costBook
        )
        assertNotNull(costResult)
        assertTrue(costResult.lines.isNotEmpty())

        // 3. Verify Project Breakdown Scope Sheet Summary
        val project = ProjectEntity(
            id = projectId,
            name = "Shannon Cope",
            brief = brief,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
        val estimate = EstimateEntity(
            id = estimateId,
            projectId = projectId,
            createdAt = System.currentTimeMillis()
        )

        val breakdownSummary = ProjectBreakdownNarrative.buildSummaryString(
            project = project,
            scopeItems = workflow.toEntities(),
            lines = costResult.lines
        )

        assertTrue("Summary must start with Lean-To Roof Structure and Sheathing",
            breakdownSummary.startsWith("Lean-To Roof Structure and Sheathing"))
        assertTrue("Summary must mention 6ft x 10ft", breakdownSummary.contains("6ft x 10ft"))
        assertTrue("Summary must mention ledger board", breakdownSummary.contains("ledger board"))
        assertTrue("Summary must mention deck blocks", breakdownSummary.contains("deck blocks"))

        // 4. Export CSV and verify exact 9-column structure
        val csv = EstimateCsvExporter.export(
            project = project,
            estimate = estimate,
            lines = costResult.lines,
            scopeItems = workflow.toEntities()
        )

        assertNotNull(csv)
        val lines = csv.lines().filter { it.isNotBlank() }
        assertEquals(
            "Estimate_ID,Client,Category,Item_Description,Quantity,Unit,Unit_Price,Total,Project_Breakdown",
            lines.first()
        )

        // Every row must have 9 CSV columns
        for (i in 1 until lines.size) {
            val row = lines[i]
            assertTrue("Row must start with EST-", row.startsWith("EST-"))
            assertTrue("Row must contain Shannon Cope", row.contains("Shannon Cope"))
            assertTrue("Row must contain breakdown text", row.contains("Lean-To Roof Structure and Sheathing"))
        }
    }

    @Test
    fun testBathroomRemodelScopeSheetStructure() = runBlocking {
        val brief = "Demolition and Site Protection, Plumbing Installation and Repairs, Structural Preparation and Fixture Installation, Electrical and Ventilation, Drywall and Ceiling Repair, Shower Door Installation, Painting and Finishing"
        val projectId = UUID.randomUUID().toString()

        val project = ProjectEntity(
            id = projectId,
            name = "Pete Plummer",
            brief = brief,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )

        val workflow = ScopeGenerator.generate(
            projectId = projectId,
            projectName = "Pete Plummer",
            brief = brief
        )

        val costBook = FakeCostBookDao()
        CostBookDefaults.seedIfEmpty(costBook)

        val costResult = ScopeCostCalculator.calculate(
            projectId = projectId,
            estimateId = "EST-0653",
            scope = workflow,
            costBookDao = costBook
        )

        val breakdownSummary = ProjectBreakdownNarrative.buildSummaryString(
            project = project,
            scopeItems = workflow.toEntities(),
            lines = costResult.lines
        )

        assertTrue(breakdownSummary.contains("Demolition and Site Protection"))
        assertTrue(breakdownSummary.contains("Plumbing Installation and Repairs"))
        assertTrue(breakdownSummary.contains("Painting and Finishing"))
    }

    @Test
    fun testCanonicalProjectBreakdownReferenceTemplates() {
        val refs = ProjectBreakdownReference.CANONICAL_REFERENCES
        assertEquals(5, refs.size)

        // 1. Pete Plummer EST-0653
        val bathRemodel = refs.first { it.estimateId == "EST-0653" }
        assertEquals("Pete Plummer", bathRemodel.client)
        assertEquals(7, bathRemodel.phases.size)
        assertTrue(bathRemodel.projectBreakdownSummary.contains("Demolition and Site Protection"))
        assertTrue(bathRemodel.projectBreakdownSummary.contains("Shower Door Installation"))

        // 2. Shannon Cope EST-42e2
        val leanTo = refs.first { it.estimateId == "EST-42e2" }
        assertEquals("Shannon Cope", leanTo.client)
        assertTrue(leanTo.projectBreakdownSummary.startsWith("Lean-To Roof Structure and Sheathing"))

        // 3. Woodfords EST-11d5
        val generalRepairs = refs.first { it.estimateId == "EST-11d5" }
        assertEquals("Woodfords Family Services", generalRepairs.client)
        assertTrue(generalRepairs.projectBreakdownSummary.startsWith("Carpentry and General Repairs"))

        // 4. Pete Plummer EST-881c
        val showerReplace = refs.first { it.estimateId == "EST-881c" }
        assertEquals("Pete Plummer", showerReplace.client)
        assertEquals(3, showerReplace.phases.size)

        // 5. Woodfords EST-b528
        val majorReframe = refs.first { it.estimateId == "EST-b528" }
        assertEquals("Woodfords Family Services", majorReframe.client)
        assertEquals(5, majorReframe.phases.size)
    }

    @Test
    fun testPdfNarrativeProjectBreakdownFormatting() {
        val brief = "construct 6ft x 10ft lean-to roof attached to barn for ATV storage, install 2x8 ledger board with flashing, triple 2x8 beam on 4x4 pressure-treated posts with concrete deck blocks, 2x8 rafters at 4/12 pitch, and 5/8 in OSB sheathing"
        val project = ProjectEntity(
            id = "proj-1",
            name = "Shannon Cope",
            brief = brief,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
        val estimate = EstimateEntity(
            id = "est-1",
            projectId = "proj-1",
            createdAt = System.currentTimeMillis()
        )

        val narratives = ProjectBreakdownNarrative.build(
            project = project,
            estimate = estimate,
            lines = emptyList(),
            scopeItems = emptyList()
        )

        assertNotNull(narratives)
        assertTrue("Must produce at least 1 phase narrative", narratives.isNotEmpty())
        val firstPhase = narratives.first()
        assertEquals("Lean-To Roof Structure and Sheathing", firstPhase.phaseName)
        assertTrue("Bullets must describe construction details", firstPhase.bullets.any { it.contains("ledger board") })
        assertTrue("Bullets must describe posts and blocks", firstPhase.bullets.any { it.contains("deck blocks") })
    }
}
