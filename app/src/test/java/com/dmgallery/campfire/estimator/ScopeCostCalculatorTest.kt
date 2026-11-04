package com.dmgallery.campfire.estimator

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ScopeCostCalculatorTest {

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

    @Test
    fun testCostDerivedDirectlyFromScopeItems() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p1",
            projectName = "Bathroom Remodel",
            brief = "Relocate drain and patch backer board.",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.PLUMBING,
                    name = "Plumbing",
                    order = 1,
                    isIncluded = true,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.PLUMBING,
                            description = "Relocate 2-in. shower drain rough-in to center of new shower base",
                            trade = "plumbing",
                            qty = 1.0,
                            unit = "lot"
                        )
                    )
                ),
                WorkflowPhase(
                    id = Phases.DRYWALL,
                    name = "Drywall",
                    order = 2,
                    isIncluded = true,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.DRYWALL,
                            description = "Install 1/2 in. cement backer board sheets",
                            trade = "drywall",
                            qty = 64.0,
                            unit = "sqft"
                        )
                    )
                )
            )
        )

        val costBookDao = FakeCostBookDao()
        val result = ScopeCostCalculator.calculate(
            projectId = "p1",
            estimateId = "est1",
            scope = workflow,
            costBookDao = costBookDao
        )

        assertNotNull(result)
        assertTrue("Must generate cost lines", result.lines.isNotEmpty())

        // Verify plumbing lines
        val plumbingLines = result.lines.filter { it.phase == Phases.PLUMBING }
        assertTrue("Must have plumbing lines", plumbingLines.isNotEmpty())
        val plumbingLabor = plumbingLines.firstOrNull { it.unit == "HRS" }
        assertNotNull("Must have plumbing labor line", plumbingLabor)
        assertTrue(plumbingLabor!!.laborTotal > 0.0)

        val plumbingMaterial = plumbingLines.firstOrNull { it.unit != "HRS" }
        assertNotNull("Must have drain plumbing material line", plumbingMaterial)
        assertTrue(plumbingMaterial!!.materialTotal > 0.0)

        // Verify drywall lines
        val drywallLines = result.lines.filter { it.phase == Phases.DRYWALL }
        assertTrue("Must have drywall lines", drywallLines.isNotEmpty())
        val drywallLabor = drywallLines.firstOrNull { it.unit == "HRS" }
        assertNotNull("Must have drywall labor line", drywallLabor)
        val drywallMaterial = drywallLines.firstOrNull { it.unit != "HRS" }
        assertNotNull("Must have cement backer material line", drywallMaterial)
        assertTrue(drywallMaterial!!.materialTotal > 0.0)
    }

    @Test
    fun testClientSuppliedFixtureHasZeroMaterialPrice() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p1",
            projectName = "Shower Project",
            brief = "Install client-supplied walk-in shower stall.",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FIXTURES,
                    name = "Fixtures",
                    order = 1,
                    isIncluded = true,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.FIXTURES,
                            description = "Install client-supplied walk-in shower stall enclosure",
                            trade = "fixtures",
                            qty = 1.0,
                            unit = "ea",
                            notes = "Client supplied"
                        )
                    )
                )
            )
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "p1",
            estimateId = "est1",
            scope = workflow,
            costBookDao = FakeCostBookDao()
        )

        val fixtureMat = result.lines.firstOrNull { it.phase == Phases.FIXTURES && it.unit != "HRS" }
        assertNotNull(fixtureMat)
        assertEquals("Client supplied fixture must have 0 material cost", 0.0, fixtureMat!!.materialUnitCost, 0.001)
        assertEquals(0.0, fixtureMat.materialTotal, 0.001)

        val fixtureLabor = result.lines.firstOrNull { it.phase == Phases.FIXTURES && it.unit == "HRS" }
        assertNotNull("Labor to install client-supplied unit must be billable", fixtureLabor)
        assertTrue("Labor hours must be charged", fixtureLabor!!.qty > 0.0)
        assertTrue("Labor total must be charged", fixtureLabor.laborTotal > 0.0)
    }

    @Test
    fun testExcludedPhaseProducesNoCostLines() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p1",
            projectName = "Excluded Phase Test",
            brief = "Demo only",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.DEMO,
                    name = "Demo",
                    order = 1,
                    isIncluded = true,
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.DEMO, description = "Tear out fixture", qty = 1.0)
                    )
                ),
                WorkflowPhase(
                    id = Phases.ROOFING,
                    name = "Roofing",
                    order = 2,
                    isIncluded = false, // EXCLUDED
                    items = listOf(
                        ScopeTaskItem(phaseId = Phases.ROOFING, description = "Install shingles", qty = 500.0)
                    )
                )
            )
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "p1",
            estimateId = "est1",
            scope = workflow,
            costBookDao = FakeCostBookDao()
        )

        assertTrue(result.lines.any { it.phase == Phases.DEMO })
        assertFalse("Excluded roofing phase must NOT produce cost lines", result.lines.any { it.phase == Phases.ROOFING })
    }

    @Test
    fun testFlooringAndBaseboardsCostCalculation() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p_floor",
            projectName = "Flooring Job",
            brief = "400sqft lvp click lock floor and baseboard",
            phases = listOf(
                WorkflowPhase(
                    id = "flooring",
                    name = "Flooring Installation",
                    order = 1,
                    isIncluded = true,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "flooring",
                            description = "Install luxury vinyl click-lock flooring planks (400 sq ft)",
                            trade = "carpenter",
                            qty = 400.0,
                            unit = "sqft"
                        )
                    )
                ),
                WorkflowPhase(
                    id = "finish_carpentry",
                    name = "Baseboard Reinstallation",
                    order = 2,
                    isIncluded = true,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "finish_carpentry",
                            description = "Reinstall primed baseboards",
                            trade = "carpenter",
                            qty = 80.0,
                            unit = "lf"
                        )
                    )
                )
            )
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "p_floor",
            estimateId = "est_floor",
            scope = workflow,
            costBookDao = FakeCostBookDao()
        )

        val flooringLines = result.lines.filter { it.phase == "flooring" }
        assertTrue("Must have flooring lines", flooringLines.isNotEmpty())

        val laborLine = flooringLines.firstOrNull { it.unit == "HRS" }
        assertNotNull("Must have flooring labor line", laborLine)
        assertTrue("Labor for 400 sqft must be proportional (at least 15 hours), was ${laborLine!!.qty}", laborLine.qty >= 15.0)

        val materialLine = flooringLines.firstOrNull { it.unit != "HRS" }
        assertNotNull("Must have flooring material line", materialLine)
        assertTrue("Flooring material must NOT default to screws", materialLine!!.description.contains("vinyl", ignoreCase = true) || materialLine.description.contains("lvp", ignoreCase = true) || materialLine.description.contains("flooring", ignoreCase = true))

        val trimLines = result.lines.filter { it.phase == "finish_carpentry" }
        assertTrue("Must have trim lines", trimLines.isNotEmpty())
    }

    @Test
    fun testAutomotiveServiceCostCalculation() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p_auto",
            projectName = "Auto Service",
            brief = "Brake replacement",
            phases = listOf(
                WorkflowPhase(
                    id = "component_installation",
                    name = "Component Replacement",
                    order = 1,
                    isIncluded = true,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "component_installation",
                            description = "Install replacement brake pads and rotors",
                            trade = "mechanic",
                            qty = 1.0,
                            unit = "lot"
                        )
                    )
                )
            )
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "p_auto",
            estimateId = "est_auto",
            scope = workflow,
            costBookDao = FakeCostBookDao()
        )

        val laborLine = result.lines.firstOrNull { it.unit == "HRS" }
        assertNotNull("Must have labor line", laborLine)
        assertEquals("Mechanic labor rate should be $85/hr", EstimatorDefaults.RATE_MECHANIC, laborLine!!.laborUnitCost, 0.01)

        val materialLine = result.lines.firstOrNull { it.unit != "HRS" }
        assertNotNull("Must have parts/material line", materialLine)
        assertTrue("Parts material should not be screws", !materialLine!!.description.contains("screws", ignoreCase = true))
    }

    @Test
    fun testRoofFramingDoesNotProduceShowerStallMaterials() = runBlocking {
        // Reproduces the exact user scenario: roof project with "Framing Structure" phase and "install" tasks
        val workflow = ScopeWorkflow(
            projectId = "p_roof",
            projectName = "roof",
            brief = "roof",
            phases = listOf(
                WorkflowPhase(
                    id = "framing_structure",
                    name = "Framing Structure",
                    order = 1,
                    isIncluded = true,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "framing_structure",
                            description = "Cut and install 2x8 ledger board to attach to the existing barn wall",
                            trade = "carpenter",
                            qty = 10.0,
                            unit = "lf"
                        ),
                        ScopeTaskItem(
                            phaseId = "framing_structure",
                            description = "Install two 2x8 beams spanning between the ledger board and the 4x4 posts",
                            trade = "carpenter",
                            qty = 20.0,
                            unit = "lf"
                        ),
                        ScopeTaskItem(
                            phaseId = "framing_structure",
                            description = "Cut and install 2x8 rafters at 16' on center (OC) from the ledger board to the posts",
                            trade = "carpenter",
                            qty = 10.0,
                            unit = "ea"
                        ),
                        ScopeTaskItem(
                            phaseId = "framing_structure",
                            description = "Install 5/8\" OSB sheathing onto the rafters and ledger board assembly",
                            trade = "carpenter",
                            qty = 128.0,
                            unit = "sqft"
                        )
                    )
                )
            )
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "p_roof",
            estimateId = "est_roof",
            scope = workflow,
            costBookDao = FakeCostBookDao()
        )

        // Verify ZERO shower stall or shower items are produced
        val showerLines = result.lines.filter {
            it.description.contains("shower", ignoreCase = true) ||
            Regex("""\b(shower\s*stall|stall)\b""", RegexOption.IGNORE_CASE).containsMatchIn(it.description)
        }
        assertTrue("Roof estimate must NOT contain any shower lines: found $showerLines", showerLines.isEmpty())

        // Verify correct structural materials were generated
        assertTrue("Must generate OSB sheathing", result.lines.any { it.description.contains("OSB", ignoreCase = true) || it.description.contains("sheathing", ignoreCase = true) })
        assertTrue("Must generate ledger board", result.lines.any { it.description.contains("ledger", ignoreCase = true) })
        assertTrue("Must generate beam", result.lines.any { it.description.contains("beam", ignoreCase = true) })
        assertTrue("Must generate rafters", result.lines.any { it.description.contains("rafter", ignoreCase = true) })
    }

    @Test
    fun testMultiStepFlooringConsolidatesPrimaryMaterialAndAddsIncidentals() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p_floor",
            projectName = "Floor Remodel",
            brief = "Install 400 sqft click lock lvp flooring",
            phases = listOf(
                WorkflowPhase(
                    id = "flooring",
                    name = "Flooring Installation",
                    order = 1,
                    isIncluded = true,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "flooring",
                            description = "Inspect subfloor, fill low spots with floor patch compound, and sand high joints smooth",
                            trade = "carpenter",
                            qty = 400.0,
                            unit = "sqft"
                        ),
                        ScopeTaskItem(
                            phaseId = "flooring",
                            description = "Roll out and lay acoustic vapor barrier underlayment with taped seams",
                            trade = "carpenter",
                            qty = 400.0,
                            unit = "sqft"
                        ),
                        ScopeTaskItem(
                            phaseId = "flooring",
                            description = "Lay luxury vinyl click-lock flooring planks staggered across room maintaining expansion gaps",
                            trade = "carpenter",
                            qty = 400.0,
                            unit = "sqft"
                        ),
                        ScopeTaskItem(
                            phaseId = "flooring",
                            description = "Engage click-lock end joints with tapping block and dead-blow mallet for tight seams",
                            trade = "carpenter",
                            qty = 400.0,
                            unit = "sqft"
                        )
                    )
                )
            )
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "p_floor",
            estimateId = "est_floor",
            scope = workflow,
            costBookDao = FakeCostBookDao()
        )

        // Verify primary LVP flooring material line is consolidated EXACTLY ONCE
        val flooringBulkLines = result.lines.filter {
            it.description.contains("Luxury Vinyl Plank", ignoreCase = true) ||
            it.description.contains("LVP", ignoreCase = true)
        }
        assertEquals("Must consolidate primary LVP flooring material to exactly 1 line", 1, flooringBulkLines.size)
        assertEquals(400.0, flooringBulkLines[0].qty, 0.01)

        // Verify incidentals like underlayment and floor patch were generated
        assertTrue("Must generate underlayment", result.lines.any { it.description.contains("underlayment", ignoreCase = true) })
        assertTrue("Must generate floor patch", result.lines.any { it.description.contains("patch", ignoreCase = true) })
    }

    @Test
    fun testBaseboardTrimGeneratesNailsCaulkAndTrimPaint() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p_trim",
            projectName = "Trim Work",
            brief = "Remove, repaint and reinstall baseboards",
            phases = listOf(
                WorkflowPhase(
                    id = "finish_carpentry",
                    name = "Baseboard & Trim Reinstallation",
                    order = 1,
                    isIncluded = true,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "finish_carpentry",
                            description = "Score caulk and remove existing baseboards",
                            trade = "carpenter",
                            qty = 80.0,
                            unit = "lf"
                        ),
                        ScopeTaskItem(
                            phaseId = "finish_carpentry",
                            description = "De-gloss, sand, prep, and apply 2 coats finish paint to baseboards",
                            trade = "painter",
                            qty = 80.0,
                            unit = "lf"
                        ),
                        ScopeTaskItem(
                            phaseId = "finish_carpentry",
                            description = "Reinstall baseboards with finish brad nails and caulk top seam",
                            trade = "carpenter",
                            qty = 80.0,
                            unit = "lf"
                        )
                    )
                )
            )
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "p_trim",
            estimateId = "est_trim",
            scope = workflow,
            costBookDao = FakeCostBookDao()
        )

        // Verify brad nails, painter's caulk, and trim paint are generated
        assertTrue("Must generate finish brad nails", result.lines.any { it.description.contains("brad nails", ignoreCase = true) || it.description.contains("finish", ignoreCase = true) })
        assertTrue("Must generate painter's caulk", result.lines.any { it.description.contains("caulk", ignoreCase = true) })
        assertTrue("Must generate trim paint", result.lines.any { it.description.contains("paint", ignoreCase = true) || it.description.contains("enamel", ignoreCase = true) })
    }

    @Test
    fun testDemoPhaseDoesNotBillNewLvpOrBaseboards() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p_demo",
            projectName = "Demo Job",
            brief = "Tear out 400 sqft lvp flooring and remove existing baseboards",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.DEMO,
                    name = "Demolition",
                    order = 1,
                    isIncluded = true,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.DEMO,
                            description = "Tear out 400 sqft LVP flooring and remove baseboard trim",
                            trade = "demo",
                            qty = 400.0,
                            unit = "sqft"
                        )
                    )
                )
            )
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "p_demo",
            estimateId = "est_demo",
            scope = workflow,
            costBookDao = FakeCostBookDao()
        )

        val hasNewLvpCartons = result.lines.any { it.description.contains("Cartons", ignoreCase = true) || it.description.contains("Plank", ignoreCase = true) }
        val hasNewMdfBaseboard = result.lines.any { it.description.contains("Primed MDF Baseboard", ignoreCase = true) }

        assertFalse("Demo phase must NOT bill new LVP flooring cartons", hasNewLvpCartons)
        assertFalse("Demo phase must NOT bill new MDF baseboard molding", hasNewMdfBaseboard)
    }

    @Test
    fun testPhaseWideSalvagedBaseboardDoesNotBillNewMdfStockAndPreservesIncidentals() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p_salvage",
            projectName = "Salvage Trim",
            brief = "Reinstall baseboards in living room",
            phases = listOf(
                WorkflowPhase(
                    id = Phases.FINISH_CARPENTRY,
                    name = "Finish Carpentry",
                    order = 1,
                    isIncluded = true,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.FINISH_CARPENTRY,
                            description = "Measure, miter, and fit baseboard trim",
                            trade = "carpenter",
                            qty = 80.0,
                            unit = "lf"
                        ),
                        ScopeTaskItem(
                            phaseId = Phases.FINISH_CARPENTRY,
                            description = "Reinstall baseboards with finish nails",
                            trade = "carpenter",
                            qty = 80.0,
                            unit = "lf"
                        )
                    )
                )
            )
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "p_salvage",
            estimateId = "est_salvage",
            scope = workflow,
            costBookDao = FakeCostBookDao()
        )

        val hasNewMdfBaseboard = result.lines.any { it.description.contains("Primed MDF Baseboard Trim Molding", ignoreCase = true) }
        val hasPlaceholderLine = result.lines.any { it.description.contains("Fasteners & refinishing supplies for salvaged item", ignoreCase = true) }

        assertFalse("Salvaged baseboards must NOT bill new MDF baseboard stock", hasNewMdfBaseboard)
        assertFalse("Salvaged baseboards must NOT emit a redundant $0.00 placeholder line", hasPlaceholderLine)

        val bradNails = result.lines.firstOrNull { it.description.contains("brad nails", ignoreCase = true) }
        val caulk = result.lines.firstOrNull { it.description.contains("caulk", ignoreCase = true) }

        assertNotNull("Must generate finish brad nails scaled to lf", bradNails)
        assertNotNull("Must generate caulk scaled to lf", caulk)
        assertTrue("Brad nails must be billable (> $0)", bradNails!!.materialTotal > 0.0)
    }

    @Test
    fun testClientSuppliesMaterialsZeroesPrimaryBulkOnlyAndKeepsIncidentals() = runBlocking {
        val workflow = ScopeWorkflow(
            projectId = "p_client_mat",
            projectName = "Client Supplied LVP",
            brief = "Install LVP flooring",
            phases = listOf(
                WorkflowPhase(
                    id = "flooring",
                    name = "Flooring",
                    order = 1,
                    isIncluded = true,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "flooring",
                            description = "Install luxury vinyl click-lock flooring planks (400 sq ft)",
                            trade = "carpenter",
                            qty = 400.0,
                            unit = "sqft"
                        )
                    )
                )
            )
        )

        val answerEffects = AnswerEffects(
            flags = mapOf("client_supplies_materials" to true)
        )

        val result = ScopeCostCalculator.calculate(
            projectId = "p_client_mat",
            estimateId = "est_client_mat",
            scope = workflow,
            costBookDao = FakeCostBookDao(),
            answerEffects = answerEffects
        )

        val primaryBulk = result.lines.firstOrNull { it.unit != "HRS" && (it.description.contains("Flooring Cartons", ignoreCase = true) || it.description.contains("Luxury Vinyl", ignoreCase = true)) }
        val underlayment = result.lines.firstOrNull { it.description.contains("underlayment", ignoreCase = true) }

        assertNotNull("Primary LVP line must exist", primaryBulk)
        assertEquals("Primary bulk material unit cost must be $0 when client supplied", 0.0, primaryBulk!!.materialUnitCost, 0.001)
        assertTrue("Primary bulk line description must note client supplied", primaryBulk.description.contains("client supplied", ignoreCase = true))

        assertNotNull("Contractor underlayment/incidental line must exist", underlayment)
        assertTrue("Contractor underlayment/incidental must remain priced (> $0)", underlayment!!.materialUnitCost > 0.0)
    }

    @Test
    fun testCostBookLookupRequiresMatchingUnitAndSkipsZeroPriceItems() = runBlocking {
        val dao = FakeCostBookDao()
        dao.upsert(
            CostBookEntity(
                key = "cb_lvp_carton",
                canonicalName = "Luxury Vinyl Plank Flooring Cartons",
                unit = "carton",
                trade = "carpenter",
                lastUnitCost = 58.00
            )
        )

        val sqftMatch = ScopeCostCalculator.lookupCostBookPrice("Luxury Vinyl Plank Flooring", "sqft", dao)
        val cartonMatch = ScopeCostCalculator.lookupCostBookPrice("Luxury Vinyl Plank Flooring", "carton", dao)
        val zeroPriceSkip = ScopeCostCalculator.lookupCostBookPrice("Luxury Vinyl Plank Flooring (client supplied)", "carton", dao, materialUnitCost = 0.0)

        assertNull("Cost book lookup must NOT match when unit basis differs (sqft vs carton)", sqftMatch)
        assertEquals("Cost book lookup MUST match when unit matches (carton vs carton)", 58.00, cartonMatch!!, 0.001)
        assertNull("Cost book lookup MUST skip zero-unitCost or client-supplied items", zeroPriceSkip)
    }

    @Test
    fun testUpdateWithAnswersDisablesTransitionsAndUnderlaymentWhenRequested() {
        val workflow = ScopeWorkflow(
            projectId = "p_opt",
            projectName = "Opt-Out Test",
            brief = "Install LVP flooring",
            phases = listOf(
                WorkflowPhase(
                    id = "flooring",
                    name = "Flooring",
                    order = 1,
                    items = listOf(
                        ScopeTaskItem(phaseId = "flooring", description = "Lay LVP flooring planks", qty = 400.0, unit = "sqft"),
                        ScopeTaskItem(phaseId = "flooring", description = "Install underlayment roll", qty = 400.0, unit = "sqft"),
                        ScopeTaskItem(phaseId = "flooring", description = "Install doorway transition strips", qty = 2.0, unit = "ea")
                    )
                )
            )
        )

        val answerEffects = AnswerEffects(
            flags = mapOf(
                "no_transitions" to true,
                "no_underlayment" to true
            )
        )

        val updated = ScopeGenerator.updateWithAnswers(workflow, answerEffects)
        val items = updated.phases[0].items

        val mainPlank = items.first { it.description.contains("planks", ignoreCase = true) }
        val underlaymentTask = items.first { it.description.contains("underlayment", ignoreCase = true) }
        val transitionTask = items.first { it.description.contains("transition", ignoreCase = true) }

        assertTrue("Main flooring task must remain included", mainPlank.isIncluded)
        assertFalse("Underlayment task must be unchecked when no_underlayment is set", underlaymentTask.isIncluded)
        assertFalse("Transition task must be unchecked when no_transitions is set", transitionTask.isIncluded)
    }
}
