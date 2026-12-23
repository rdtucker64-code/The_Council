package com.dmgallery.campfire.estimator

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ScopeGeneratorTest {

    @Test
    fun testBathroomRemodelGeneratesChronologicalPhasesAndBulletItems() = runBlocking {
        val brief = "Remove the existing tub. Client is supplying a walk-in shower stall. Relocate the drain 18 inches. Patch greenboard behind it and repaint the bathroom."
        val workflow = ScopeGenerator.generate(
            projectName = "Master Bath Remodel",
            brief = brief
        )

        assertNotNull(workflow)
        assertEquals("Master Bath Remodel", workflow.projectName)
        assertTrue("Workflow should have multiple phases", workflow.phases.size >= 4)

        // Verify chronological phase sequence
        val phaseIds = workflow.phases.map { it.id }
        assertTrue("Must include site prep", phaseIds.contains(Phases.SITEPREP))
        assertTrue("Must include demo", phaseIds.contains(Phases.DEMO))
        assertTrue("Must include plumbing", phaseIds.contains(Phases.PLUMBING))
        assertTrue("Must include drywall", phaseIds.contains(Phases.DRYWALL))
        assertTrue("Must include fixtures", phaseIds.contains(Phases.FIXTURES))
        assertTrue("Must include paint", phaseIds.contains(Phases.PAINT))
        assertTrue("Must include cleanup", phaseIds.contains(Phases.CLEANUP))

        // Site prep must precede demo
        assertTrue(phaseIds.indexOf(Phases.SITEPREP) < phaseIds.indexOf(Phases.DEMO))
        // Demo must precede drywall
        assertTrue(phaseIds.indexOf(Phases.DEMO) < phaseIds.indexOf(Phases.DRYWALL))
        // Drywall must precede paint
        assertTrue(phaseIds.indexOf(Phases.DRYWALL) < phaseIds.indexOf(Phases.PAINT))
        // Cleanup must be last
        assertEquals(Phases.CLEANUP, phaseIds.last())

        // Verify bulletized tasks under phases
        val plumbingPhase = workflow.phases.first { it.id == Phases.PLUMBING }
        assertTrue("Plumbing phase must contain bullet items", plumbingPhase.items.isNotEmpty())
        val hasDrainTask = plumbingPhase.items.any {
            it.description.contains("drain", ignoreCase = true) && it.description.contains("relocate", ignoreCase = true)
        }
        assertTrue("Plumbing must have a drain relocation task bullet", hasDrainTask)

        val fixturesPhase = workflow.phases.first { it.id == Phases.FIXTURES }
        val hasStallTask = fixturesPhase.items.any {
            it.description.contains("shower stall", ignoreCase = true)
        }
        assertTrue("Fixtures must have shower stall task bullet", hasStallTask)
    }

    @Test
    fun testLeanToAssemblyGeneratesStructuralWorkflow() = runBlocking {
        val brief = "Build a new lean-to roof off the side of the barn, 10 feet wide, 6 feet out, 3 ply 2x8 beam, 2x8 rafters 16 on center."
        val workflow = ScopeGenerator.generate(
            projectName = "Barn Lean-To",
            brief = brief
        )

        assertNotNull(workflow)
        val phaseIds = workflow.phases.map { it.id }
        assertTrue(phaseIds.contains(Phases.SITEPREP))
        assertTrue(phaseIds.contains(Phases.FOUNDATION))
        assertTrue(phaseIds.contains(Phases.FRAMING))
        assertTrue(phaseIds.contains(Phases.CLEANUP))

        val framingPhase = workflow.phases.first { it.id == Phases.FRAMING }
        val bullets = framingPhase.items.map { it.description }
        assertTrue("Must have ledger task", bullets.any { it.contains("ledger", ignoreCase = true) })
        assertTrue("Must have beam task", bullets.any { it.contains("beam", ignoreCase = true) })
        assertTrue("Must have rafter task", bullets.any { it.contains("rafter", ignoreCase = true) })
        assertTrue("Must have sheathing task", bullets.any { it.contains("sheathing", ignoreCase = true) })
    }

    @Test
    fun testParseModelOutputStructuredFormat() {
        val raw = """
            PHASE: site_prep | Site Protection
            - Lay floor protection runners [Trade: general] [Qty: 1] [Unit: lot]
            - Erect zippered dust barrier [Trade: general] [Qty: 1] [Unit: lot]

            PHASE: plumbing | Plumbing Rough-in
            - Relocate shower drain rough-in 18 inches [Trade: plumbing] [Qty: 1] [Unit: lot] [Notes: center on new pan]
            - Test plumbing lines under pressure [Trade: plumbing] [Qty: 1] [Unit: lot]
        """.trimIndent()

        val parsed = ScopeGenerator.parseModelOutput(
            projectId = "test_proj",
            projectName = "Test Project",
            brief = "Sample brief",
            raw = raw
        )

        assertNotNull(parsed)
        assertEquals(2, parsed!!.phases.size)

        val sitePrep = parsed.phases[0]
        assertEquals(Phases.SITEPREP, sitePrep.id)
        assertTrue(sitePrep.items.isNotEmpty())
        assertEquals(2, sitePrep.items.size)
        assertEquals("Lay floor protection runners", sitePrep.items[0].description)

        val plumbing = parsed.phases[1]
        assertEquals(Phases.PLUMBING, plumbing.id)
        assertTrue(plumbing.items.isNotEmpty())
        assertEquals(2, plumbing.items.size)
        assertEquals("Relocate shower drain rough-in 18 inches", plumbing.items[0].description)
        assertEquals("center on new pan", plumbing.items[0].notes)
    }

    @Test
    fun testEntityConversionRoundTrip() {
        val brief = "Remove tub, install shower, repaint."
        val workflow = ScopeGenerator.generateDeterministic(
            projectId = "p1",
            projectName = "Project 1",
            brief = brief,
            inputs = TakeoffInputs(emptyMap()).withWorkContext(brief)
        )

        val entities = workflow.toEntities()
        assertTrue(entities.isNotEmpty())
        assertEquals(workflow.totalTaskCount, entities.size)

        val reconstructed = ScopeWorkflow.fromEntities(
            projectId = "p1",
            projectName = "Project 1",
            brief = brief,
            items = entities
        )

        assertEquals(workflow.projectId, reconstructed.projectId)
        assertEquals(workflow.phases.size, reconstructed.phases.size)
        assertEquals(workflow.totalTaskCount, reconstructed.totalTaskCount)
    }

    @Test
    fun testFlooringAndBaseboardsGeneratesDedicatedPhasesAndMeasurements() = runBlocking {
        val brief = "400sqft lvp click lock floor and pulling repainting and reinstalling baseboard"
        val workflow = ScopeGenerator.generate(
            projectName = "Living Room Flooring",
            brief = brief
        )

        assertNotNull(workflow)
        val phaseIds = workflow.phases.map { it.id }
        assertTrue("Must include flooring phase", phaseIds.contains("flooring"))
        assertTrue("Must include demo or prep", phaseIds.contains("demo"))
        assertTrue("Must include baseboard / finish carpentry", phaseIds.contains("finish_carpentry"))

        val flooringPhase = workflow.phases.first { it.id == "flooring" }
        val plankTask = flooringPhase.items.firstOrNull { it.description.contains("luxury vinyl", ignoreCase = true) || it.description.contains("lvp", ignoreCase = true) }
        assertNotNull("Must have LVP plank task", plankTask)
        assertEquals(400.0, plankTask!!.qty, 0.01)

        // Ensure NO irrelevant bathroom questions exist in gaps
        val gapPrompts = workflow.gaps.map { it.prompt.lowercase() }
        assertFalse("Must NOT ask about bathrooms", gapPrompts.any { it.contains("bathroom") || it.contains("alcove") })
        assertFalse("Must NOT ask about tub or shower", gapPrompts.any { it.contains("shower") || it.contains("tub") })
    }

    @Test
    fun testFineWoodworkingChessboardWorkflow() = runBlocking {
        val brief = "custom high end chessboard in walnut and hard maple with hand rubbed oil finish"
        val workflow = ScopeGenerator.generate(
            projectName = "Master Chessboard",
            brief = brief
        )

        assertNotNull(workflow)
        val phaseIds = workflow.phases.map { it.id }
        assertTrue("Must include milling or joinery", phaseIds.contains("material_milling") || phaseIds.contains("joinery_assembly"))
        assertTrue("Must include hand-rubbed finish", phaseIds.contains("finishing"))

        val allTasks = workflow.allActiveTasks.map { it.description.lowercase() }
        assertTrue("Must have glue-up or table saw task", allTasks.any { it.contains("rip") || it.contains("glue") || it.contains("checkerboard") })
        assertTrue("Must have fine sanding / oil finish task", allTasks.any { it.contains("tung oil") || it.contains("sand") })
    }

    @Test
    fun testLogCabinRepairWorkflow() = runBlocking {
        val brief = "log cabin rot repair, dutchman patches, and chinking sealing"
        val workflow = ScopeGenerator.generate(
            projectName = "Cabin Log Restoration",
            brief = brief
        )

        assertNotNull(workflow)
        val phaseIds = workflow.phases.map { it.id }
        assertTrue("Must include timber repair or chinking", phaseIds.contains("timber_repair") || phaseIds.contains("chinking_sealing"))

        val allTasks = workflow.allActiveTasks.map { it.description.lowercase() }
        assertTrue("Must have chinking task", allTasks.any { it.contains("chinking") })
        assertTrue("Must have dutchman or timber patch task", allTasks.any { it.contains("dutchman") || it.contains("timber") })
    }

    @Test
    fun testAutomotiveRepairWorkflow() = runBlocking {
        val brief = "brake pad and rotor replacement with fluid flush and road test for truck"
        val workflow = ScopeGenerator.generate(
            projectName = "Truck Brake Service",
            brief = brief
        )

        assertNotNull(workflow)
        val phaseIds = workflow.phases.map { it.id }
        assertTrue("Must include mechanical disassembly or installation", phaseIds.contains("mechanical_disassembly") || phaseIds.contains("component_installation"))

        val allTasks = workflow.allActiveTasks.map { it.description.lowercase() }
        assertTrue("Must have torque or replacement task", allTasks.any { it.contains("torque") || it.contains("replacement") || it.contains("component") })
    }

    @Test
    fun testDumpRunHaulingWorkflow() = runBlocking {
        val brief = "dump run and cleanout hauling construction debris to transfer station"
        val workflow = ScopeGenerator.generate(
            projectName = "Site Cleanout Haul",
            brief = brief
        )

        assertNotNull(workflow)
        val phaseIds = workflow.phases.map { it.id }
        assertTrue("Must include loading or disposal", phaseIds.contains("staging_loading") || phaseIds.contains("transport_disposal"))
    }

    @Test
    fun testPlaceholderTemplateSanitizationDiscardsAngleBracketTokens() {
        val rawWithPlaceholders = """
            CLARIFY: <id> | <Prompt question for user> | <Help explanation> | <Option 1>, <Option 2>, <Option 3> | choice
            CLARIFY: q_valid_sqft | What is the total square footage? | Used for material ordering | 200 sq ft, 400 sq ft, 600 sq ft | measurement

            PHASE: flooring | Flooring Installation
            - Install LVP click lock planks [Trade: carpenter] [Qty: 400] [Unit: sqft]
        """.trimIndent()

        val parsed = ScopeGenerator.parseModelOutput(
            projectId = "p_test",
            projectName = "Test Project",
            brief = "Sample flooring brief",
            raw = rawWithPlaceholders
        )

        assertNotNull(parsed)
        // Verify the sanitized result: the <Prompt question for user> question must NOT exist!
        val questions = parsed!!.gaps
        assertEquals(1, questions.size)
        assertEquals("q_valid_sqft", questions[0].id)
        assertEquals("What is the total square footage?", questions[0].prompt)
        assertFalse("No placeholder questions allowed", questions.any { it.prompt.contains("<") })
    }

    @Test
    fun testRoofBriefDoesNotGenerateShowerGapsOrShowerTasks() = runBlocking {
        val brief = "install a 500 sq ft asphalt shingle roof on barn with ledger board and rafters"
        val workflow = ScopeGenerator.generate(
            projectId = "p_roof_gen",
            projectName = "Roof Project",
            brief = brief
        )

        assertNotNull(workflow)
        val allTasks = workflow.phases.flatMap { it.items }
        val showerTasks = allTasks.filter {
            it.description.contains("shower", ignoreCase = true) ||
            Regex("""\bstall\b""", RegexOption.IGNORE_CASE).containsMatchIn(it.description)
        }
        assertTrue("Roof brief must NOT produce any shower tasks: found $showerTasks", showerTasks.isEmpty())

        val showerGaps = workflow.gaps.filter {
            it.prompt.contains("shower", ignoreCase = true) ||
            Regex("""\bstall\b""", RegexOption.IGNORE_CASE).containsMatchIn(it.prompt)
        }
        assertTrue("Roof brief must NOT produce shower gap questions: found $showerGaps", showerGaps.isEmpty())
    }

    @Test
    fun testFirstFloorWallsDoesNotTriggerFlooringMaterialsOrFormulas() {
        assertFalse(Phases.isFinishFlooring(Phases.FRAMING, "Frame first floor exterior walls"))
        assertFalse(Phases.isFinishFlooring("", "Framing and sheathing first floor walls"))
        assertTrue(Phases.isFinishFlooring(Phases.FLOORING, "Install plank"))
        assertTrue(Phases.isFinishFlooring("", "400sqft lvp click lock floor"))

        val incidentals = TradeRelations.findIncidentalItems(
            parentDesc = "Frame first floor exterior walls",
            parentPhase = Phases.FRAMING,
            parentQty = 400.0,
            parentUnit = "sqft"
        )
        assertFalse(
            "Framing first floor walls must NOT add flooring underlayment or transitions",
            incidentals.any {
                it.phase == Phases.FLOORING ||
                    it.description.contains("underlayment", ignoreCase = true) ||
                    it.description.contains("transition", ignoreCase = true)
            }
        )

        val formulaLines = TradeFormulas.matchAndCompute(
            description = "Frame 400 sq ft first floor exterior walls",
            phase = Phases.FRAMING,
            itemQty = 400.0,
            itemUnit = "sqft"
        )
        assertFalse(
            "Framing first floor walls must NOT trigger flooring formula",
            formulaLines?.any { it.phase == Phases.FLOORING || it.description.contains("Flooring", ignoreCase = true) } == true
        )

        val mat = ScopeCostCalculator.resolveMaterialRequirement(
            item = ScopeTaskItem(
                phaseId = Phases.FRAMING,
                description = "Frame first floor exterior walls",
                trade = "framing",
                qty = 400.0,
                unit = "sqft"
            ),
            phaseId = Phases.FRAMING
        )
        assertFalse(
            "Framing first floor walls must NOT resolve to LVP flooring cartons",
            mat.name.contains("Vinyl Plank", ignoreCase = true) || mat.name.contains("LVP", ignoreCase = true)
        )
    }

    @Test
    fun testFramingAndSheathingNewConstructionHasNoHardcodedFlooringOrUnderlaymentQuestions() = runBlocking {
        val brief = "framing and sheathing first floor and second floor walls on a new construction build"
        val workflow = ScopeGenerator.generate(
            projectId = "p_frame_new",
            projectName = "New Construction Wall Framing",
            brief = brief
        )

        assertNotNull(workflow)
        assertTrue(
            "Framing & sheathing brief must NOT inject flooring or underlayment questions: ${workflow.gaps.map { it.id }}",
            workflow.gaps.none {
                it.id == "q_floor_sqft" || it.id == "q_underlayment" ||
                    it.prompt.contains("flooring", ignoreCase = true) ||
                    it.prompt.contains("underlayment", ignoreCase = true)
            }
        )
        assertFalse(
            "Framing & sheathing brief must NOT trigger a flooring phase",
            workflow.phases.any { it.id == Phases.FLOORING }
        )
    }

    @Test
    fun testModelScopeUsesOnlyDynamicClarifyingQuestionsWithNoHardcodedInjections() = runBlocking {
        val brief = "framing and sheathing walls on a new construction build"
        val fakeSession = object : LlmSession {
            override suspend fun generate(
                system: String,
                user: String,
                maxTokens: Int,
                temperature: Double,
                imagePath: String?,
                thinking: Boolean
            ): String = """
                PHASE: framing | Wall Framing & Sheathing
                - Snap layout lines and frame exterior and interior stud walls [Trade: framing] [Qty: 180] [Unit: lf]
                - Install structural wall sheathing and nail per schedule [Trade: framing] [Qty: 1440] [Unit: sqft]

                CLARIFY: q_wall_lf | What is the total linear footage of walls to frame? | Determines stud, plate, and sheathing quantities | 120 lf, 180 lf, 250 lf | measurement
                CLARIFY: q_sheathing_type | Which wall sheathing thickness is specified? | Structural sheathing thickness affects material cost | 7/16 in. OSB, 1/2 in. OSB, 1/2 in. CDX Plywood | choice
            """.trimIndent()
        }

        val workflow = ScopeGenerator.generate(
            projectId = "p_frame_model",
            projectName = "New Construction Framing",
            brief = brief,
            session = fakeSession
        )

        assertNotNull(workflow)
        val gapIds = workflow.gaps.map { it.id }
        assertTrue(gapIds.contains("q_wall_lf"))
        assertTrue(gapIds.contains("q_sheathing_type"))
        // Deterministic clarifier adds missing duration & permit for structural framing, never irrelevant flooring/underlayment
        assertTrue(gapIds.contains("q_duration"))
        assertTrue(gapIds.contains("q_permit"))
        assertFalse(gapIds.contains("q_floor_sqft"))
        assertFalse(gapIds.contains("q_underlayment"))
    }

    @Test
    fun testRequireLlmThrowsWhenSessionIsNull() = runBlocking {
        var threw = false
        try {
            ScopeGenerator.generate(
                projectId = "p_no_llm",
                projectName = "No LLM Job",
                brief = "framing and sheathing walls on a new construction build",
                session = null,
                allowDeterministicFallback = false
            )
        } catch (e: IllegalStateException) {
            threw = true
        }
        assertTrue("Expected IllegalStateException when allowDeterministicFallback is false and session is null", threw)
    }

    @Test
    fun testParseModelOutputToleratesMarkdownDecoratedHeaders() {
        val raw = """
            ### **PHASE: framing | Exterior Wall Framing**
            - Frame 2x6 exterior stud walls 16 in. OC [Trade: framing] [Qty: 180] [Unit: lf]

            **CLARIFY: q_wall_height | What is the wall height? | Affects stud length and sheathing sheets | 8 ft, 9 ft, 10 ft | choice**
        """.trimIndent()

        val parsed = ScopeGenerator.parseModelOutput(
            projectId = "p_md",
            projectName = "Markdown Test",
            brief = "framing exterior walls",
            raw = raw
        )

        assertNotNull(parsed)
        assertEquals(1, parsed!!.phases.size)
        assertEquals("framing", parsed.phases[0].id)
        assertEquals(1, parsed.gaps.size)
        assertEquals("q_wall_height", parsed.gaps[0].id)
    }
}
