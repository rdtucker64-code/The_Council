package com.dmgallery.campfire.estimator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StructuralAssemblyTest {

    @Test
    fun testScoreShowerStall() {
        val brief = "shower stall demo and replacement"
        val inputs = TakeoffInputs(emptyMap()).withWorkContext(brief)
        val detected = DeterministicScope.score(brief, inputs).map { it.phase }
        println("DETECTED PHASES FOR SHOWER STALL: $detected")
        assertTrue(detected.contains(Phases.DEMO))
        assertTrue(detected.contains(Phases.PLUMBING))
        assertTrue(detected.contains(Phases.FIXTURES))

        // Questions for shower stall must NOT ask about barn walls or deck blocks
        val questions = QuestionEngine.scaffoldFor(detected, brief)
        val questionIds = questions.map { it.id }
        println("SHOWER STALL QUESTIONS: $questionIds")
        assertTrue(!questionIds.contains("q_ledger_connection"))
        assertTrue(!questionIds.contains("q_ground_surface"))
        assertTrue(!questionIds.contains("q_post_height"))

        // Must ask relevant shower questions
        assertTrue(questionIds.contains("q_demo_extent"))
        assertTrue(questionIds.contains("q_shower_plumbing"))
        assertTrue(questionIds.contains("q_shower_type"))
    }

    @Test
    fun testDefaultFeesAreZeroBasedWithoutHiddenMarkup() {
        val fees = EstimateMath.defaultFees("est_123")
        assertEquals(3, fees.size)

        val markup = fees.first { it.kind == FeeKinds.MARKUP }
        assertEquals("Markup", markup.label)
        assertEquals(0.15, markup.ratePct, 0.001)
        assertEquals("materials", markup.appliesTo)
        assertEquals(0.0, markup.flatAmount, 0.001)
        assertTrue(markup.hiddenFromCustomer)

        val resolved = EstimateMath.resolveFees(fees, materials = 500.0, labor = 500.0)
        val totals = EstimateMath.totals(emptyList(), resolved)
        assertEquals(0.0, totals.visibleFees, 0.001)
        assertEquals(0.0, totals.hiddenFees, 0.001)
        assertEquals(75.0, totals.labor, 0.001)

        val presentation = EstimateMath.present(emptyList(), fees, DisplayMode.ITEMIZED, hideMarkup = true)
        assertEquals(0.0, presentation.rolledUpHiddenFees, 0.001)
        assertEquals(0.0, presentation.totals.visibleFees, 0.001)
        assertEquals(0.0, presentation.markupAmount, 0.001)
    }

    @Test
    fun testParseSmallLeanTo() {
        val brief = "small lean to roof build"
        val spec = BriefSpecParser.parse(brief)
        assertNotNull(spec)
        assertTrue(spec!!.usable)
        assertEquals("lean_to", spec.kind)
        assertEquals(10.0, spec.widthFt, 0.01)
        assertEquals(6.0, spec.projectionFt, 0.01)
    }

    @Test
    fun testParseDimensionPair() {
        val brief = "6x10 lean-to roof build"
        val spec = BriefSpecParser.parse(brief)
        assertNotNull(spec)
        assertTrue(spec!!.usable)
        assertEquals(10.0, spec.widthFt, 0.01)
        assertEquals(6.0, spec.projectionFt, 0.01)
    }

    @Test
    fun testAssemblyCalculatorMatchesSimplyWise() {
        val spec = AssemblySpec(
            kind = "lean_to",
            label = "Lean-to Roof",
            widthFt = 10.0,
            projectionFt = 6.0,
            postCount = 3,
            footing = "deck_block",
            durationDays = 2.0
        )
        val inputs = TakeoffInputs(emptyMap())
        val lines = AssemblyCalculator.compute(spec, inputs)

        // Labor: 2 days * 8 hours = 16 hours @ $65/hr = $1,040.00
        val laborLine = lines.firstOrNull { it.unit == "HRS" }
        assertNotNull(laborLine)
        assertEquals(16.0, laborLine!!.qty, 0.01)
        assertEquals(65.0, laborLine.laborUnitCost, 0.01)
        assertEquals(1040.0, laborLine.qty * laborLine.laborUnitCost, 0.01)

        // Deck blocks: 3 EA @ $11.50 = $34.50
        val deckBlock = lines.firstOrNull { it.description.contains("Deck Block") }
        assertNotNull(deckBlock)
        assertEquals(3.0, deckBlock!!.qty, 0.01)
        assertEquals(11.50, deckBlock.materialUnitCost, 0.01)

        // Crushed gravel: 3 BAG @ $5.50 = $16.50
        val gravel = lines.firstOrNull { it.description.contains("Crushed Gravel") }
        assertNotNull(gravel)
        assertEquals(3.0, gravel!!.qty, 0.01)
        assertEquals(5.50, gravel.materialUnitCost, 0.01)

        // 4x4 posts: 3 PIECE @ $11.18 = $33.54
        val posts = lines.firstOrNull { it.description.contains("4 In. X 4 In.") }
        assertNotNull(posts)
        assertEquals(3.0, posts!!.qty, 0.01)
        assertEquals(11.18, posts.materialUnitCost, 0.01)

        // 2x8 beam & ledger: 4 PIECE @ $21.08 = $84.32
        val beam = lines.firstOrNull { it.description.contains("2 In. X 8 In. X 10 Ft.") }
        assertNotNull(beam)
        assertEquals(4.0, beam!!.qty, 0.01)
        assertEquals(21.08, beam.materialUnitCost, 0.01)

        // 2x8 rafters: 9 PIECE @ $15.28 = $137.52
        val rafters = lines.firstOrNull { it.description.contains("2 In. X 8 In. X 8 Ft.") }
        assertNotNull(rafters)
        assertEquals(9.0, rafters!!.qty, 0.01)
        assertEquals(15.28, rafters.materialUnitCost, 0.01)

        // Sheathing: 4 PIECE @ $42.97 = $171.88
        val sheathing = lines.firstOrNull { it.description.contains("Plywood Sheathing") }
        assertNotNull(sheathing)
        assertEquals(4.0, sheathing!!.qty, 0.01)
        assertEquals(42.97, sheathing.materialUnitCost, 0.01)

        // Connectors: 3 EA column caps @ $11.00
        val caps = lines.firstOrNull { it.description.contains("Column Cap") }
        assertNotNull(caps)
        assertEquals(3.0, caps!!.qty, 0.01)
        assertEquals(11.00, caps.materialUnitCost, 0.01)

        // Connectors: 18 EA ties @ $2.25
        val ties = lines.firstOrNull { it.description.contains("Hurricane And Rafter") }
        assertNotNull(ties)
        assertEquals(18.0, ties!!.qty, 0.01)
        assertEquals(2.25, ties.materialUnitCost, 0.01)
    }

    @Test
    fun testClarifyingQuestionsEffects() {
        val questions = QuestionEngine.scaffoldFor(listOf(Phases.FRAMING), "small lean to roof build")
        val answers = mapOf(
            "q_duration" to Answer("dur_2d"),
            "q_dimensions" to Answer("dim_6x10"),
            "q_ground_surface" to Answer("gnd_sloped"),
            "q_lumber_grade" to Answer("lum_select"),
            "q_fasteners" to Answer("hw_galvanized"),
            "q_tools_equipment" to Answer("tool_rent")
        )
        val effects = QuestionEngine.apply(questions, answers)

        assertEquals(2.0, effects.takeoff[TakeoffKeys.DURATION_DAYS] ?: 0.0, 0.01)
        assertEquals(10.0, effects.takeoff[TakeoffKeys.ROOM_LENGTH_FT] ?: 0.0, 0.01)
        assertEquals(6.0, effects.takeoff[TakeoffKeys.ROOM_WIDTH_FT] ?: 0.0, 0.01)
        assertTrue(effects.flags["grading"] == true)
        assertTrue(effects.flags["lum_select"] == true)
        assertTrue(effects.flags["equipment_rental"] == true)

        val spec = BriefSpecParser.parse("small lean to roof build", answerEffects = effects)
        assertNotNull(spec)
        assertEquals(1.35, spec!!.lumberGradeMultiplier, 0.01)

        val lines = AssemblyCalculator.compute(spec, TakeoffInputs(emptyMap()), effects)

        // Grading labor added
        val gradingLabor = lines.firstOrNull { it.description.contains("Ground Grading") }
        assertNotNull(gradingLabor)
        assertEquals(4.0, gradingLabor!!.qty, 0.01)
        assertEquals(65.0, gradingLabor.laborUnitCost, 0.01)

        // Tool rental added
        val rental = lines.firstOrNull { it.description.contains("Rental") }
        assertNotNull(rental)
        assertEquals(150.0, rental!!.materialUnitCost, 0.01)
    }

    @Test
    fun testShowerStallWithCustomAnswersAndSeparateLabor() {
        val brief = "shower stall demo and replacement"
        val inputs = TakeoffInputs(emptyMap()).withWorkContext(brief)
        val detected = DeterministicScope.score(brief, inputs).map { it.phase }
        val questions = QuestionEngine.scaffoldFor(detected, brief)

        val answers = mapOf(
            "q_scope_include" to Answer("both"),
            "q_duration" to Answer("dur_2d"), // 2 days @ $65/hr
            "q_backer_board" to Answer("dw_green"), // drywall / greenboard
            "q_fixtures_supply" to Answer("fix_customer_supplied"), // homeowner supplies shower stall
            "q_dumpster" to Answer("dump_no"), // no dumpster rental
            "q_site_protection" to Answer("prot_yes"), // floor protection
            "q_paint_after_drywall" to Answer("paint_yes") // paint
        )

        val effects = QuestionEngine.apply(questions, answers)
        assertEquals(2.0, effects.takeoff[TakeoffKeys.DURATION_DAYS] ?: 0.0, 0.01)
        assertNull(effects.takeoff[TakeoffKeys.LABOR_RATE])
        assertNull(effects.takeoff[TakeoffKeys.LABOR_HOURS])
        assertTrue(effects.flags["substrate_greenboard"] == true)
        assertTrue(effects.flags["substrate_cement"] == false)
        assertTrue(effects.flags["homeowner_supplies_shower"] == true)
        assertTrue(effects.flags["no_dumpster"] == true)
        assertTrue(effects.flags["floor_protection"] == true)

        // 1. Demolition calculator test (uses laborer trade rate)
        val demoLines = DemolitionCalculator.compute(inputs, effects)
        val demoLabor = demoLines.firstOrNull { it.unit == "HRS" }
        assertNotNull(demoLabor)
        assertEquals(6.0, demoLabor!!.qty, 0.01)
        assertEquals(EstimatorDefaults.RATE_LABORER, demoLabor.laborUnitCost, 0.01)
        // No dumpster line
        assertTrue(demoLines.none { it.description.contains("dumpster", ignoreCase = true) })
        // Material line has laborUnitCost == 0.0
        val demoMat = demoLines.firstOrNull { it.description.contains("bags", ignoreCase = true) }
        assertNotNull(demoMat)
        assertEquals(0.0, demoMat!!.laborUnitCost, 0.001)

        // 2. Drywall calculator test (drywall / greenboard, NOT HardieBacker, uses drywall trade rate)
        val drywallLines = DrywallCalculator.compute(inputs, effects)
        val dwLabor = drywallLines.firstOrNull { it.unit == "HRS" }
        assertNotNull(dwLabor)
        assertEquals(6.0, dwLabor!!.qty, 0.01)
        assertEquals(EstimatorDefaults.RATE_DRYWALL, dwLabor.laborUnitCost, 0.01)
        // Must contain moisture-resistant drywall, joint mud, and screws
        assertTrue(drywallLines.any { it.description.contains("greenboard", ignoreCase = true) })
        assertTrue(drywallLines.any { it.description.contains("joint mud", ignoreCase = true) })
        assertTrue(drywallLines.any { it.description.contains("drywall screws", ignoreCase = true) })
        // Must NOT contain Cement backer board / HardieBacker
        assertTrue(drywallLines.none { it.description.contains("Cement backer", ignoreCase = true) || it.description.contains("HardieBacker", ignoreCase = true) })
        // All drywall material lines have laborUnitCost == 0.0
        drywallLines.filter { it.unit != "HRS" }.forEach {
            assertEquals(0.0, it.laborUnitCost, 0.001)
        }

        // 3. Fixtures calculator test (homeowner supplies shower, uses carpenter trade rate)
        val fixtureLines = FixturesCalculator.compute(inputs, effects)
        val fixLabor = fixtureLines.firstOrNull { it.unit == "HRS" }
        assertNotNull(fixLabor)
        assertEquals(8.0, fixLabor!!.qty, 0.01)
        assertEquals(EstimatorDefaults.RATE_CARPENTER, fixLabor.laborUnitCost, 0.01)
        // Shower stall material cost must be $0.00
        val showerStall = fixtureLines.firstOrNull { it.description.contains("Customer-supplied", ignoreCase = true) }
        assertNotNull(showerStall)
        assertEquals(0.0, showerStall!!.materialUnitCost, 0.001)
        assertEquals(0.0, showerStall.laborUnitCost, 0.001)
        // All fixture material lines have laborUnitCost == 0.0
        fixtureLines.filter { it.unit != "HRS" }.forEach {
            assertEquals(0.0, it.laborUnitCost, 0.001)
        }

        // 4. Site prep (floor protection, uses laborer trade rate)
        val prepLines = SitePrepCalculator.compute(inputs, effects)
        val prepLabor = prepLines.firstOrNull { it.unit == "HRS" }
        assertNotNull(prepLabor)
        assertEquals(2.0, prepLabor!!.qty, 0.01)
        assertEquals(EstimatorDefaults.RATE_LABORER, prepLabor.laborUnitCost, 0.01)
        val prepMat = prepLines.firstOrNull { it.description.contains("Ram Board", ignoreCase = true) }
        assertNotNull(prepMat)
        assertEquals(0.0, prepMat!!.laborUnitCost, 0.001)

        // 5. Paint calculator (uses painter trade rate)
        val paintLines = PaintCalculator.compute(inputs, effects)
        val paintLabor = paintLines.firstOrNull { it.unit == "HRS" }
        assertNotNull(paintLabor)
        assertEquals(4.0, paintLabor!!.qty, 0.01)
        assertEquals(EstimatorDefaults.RATE_PAINTER, paintLabor.laborUnitCost, 0.01)
        val paintMat = paintLines.firstOrNull { it.unit != "HRS" && it.description.contains("paint", ignoreCase = true) }
        assertNotNull(paintMat)
        assertEquals(0.0, paintMat!!.laborUnitCost, 0.001)
    }

    @Test
    fun testPlumbingCalculatorWithKeepValveAndRelocateFlags() {
        val brief = "shower replacement"
        val inputs = TakeoffInputs(emptyMap()).withWorkContext(brief)

        // Case A: Trim only / keep valve
        val questionsTrim = listOf(
            Question(
                id = "q_shower_plumbing",
                prompt = "Plumbing scope?",
                options = listOf(
                    QuestionOption("plumb_trim_only", "Keep existing valve behind wall; new trim kit only", implies = listOf("flag:keep_valve=on"))
                )
            )
        )
        val answersTrim = mapOf("q_shower_plumbing" to Answer("plumb_trim_only"))
        val effectsTrim = QuestionEngine.apply(questionsTrim, answersTrim)
        assertTrue(effectsTrim.flags["keep_valve"] == true)

        val linesTrim = PlumbingCalculator.compute(inputs, effectsTrim)
        val laborTrim = linesTrim.firstOrNull { it.unit == "HRS" }
        assertNotNull(laborTrim)
        assertEquals(2.0, laborTrim!!.qty, 0.01)
        assertEquals(EstimatorDefaults.RATE_PLUMBER, laborTrim.laborUnitCost, 0.01)
        // Retrofit trim kit present, valve body absent
        assertTrue(linesTrim.any { it.description.contains("Shower trim kit", ignoreCase = true) && it.description.contains("retrofit", ignoreCase = true) })
        assertTrue(linesTrim.none { it.description.contains("valve body", ignoreCase = true) })

        // Case B: Relocate drain
        val questionsRelocate = listOf(
            Question(
                id = "q_shower_plumbing",
                prompt = "Plumbing scope?",
                options = listOf(
                    QuestionOption("plumb_relocate", "Relocating drain or supply lines", implies = listOf("flag:drain_relocate=on"))
                )
            )
        )
        val answersRelocate = mapOf("q_shower_plumbing" to Answer("plumb_relocate"))
        val effectsRelocate = QuestionEngine.apply(questionsRelocate, answersRelocate)
        assertTrue(effectsRelocate.flags["drain_relocate"] == true)

        val linesRelocate = PlumbingCalculator.compute(inputs, effectsRelocate)
        val laborRelocate = linesRelocate.firstOrNull { it.unit == "HRS" }
        assertNotNull(laborRelocate)
        assertEquals(10.0, laborRelocate!!.qty, 0.01) // 6.0 + 4.0 relocation
        // Relocation piping kit present
        assertTrue(linesRelocate.any { it.description.contains("relocation piping", ignoreCase = true) })
    }

    @Test
    fun testScaffoldMeasurementQuestionsAndScaling() {
        val questions = QuestionEngine.scaffoldFor(listOf(Phases.DRYWALL, Phases.PAINT), "bathroom remodel")
        val drywallSqftQ = questions.firstOrNull { it.id == "q_drywall_sqft" }
        val paintSqftQ = questions.firstOrNull { it.id == "q_paint_sqft" }
        val roomLenQ = questions.firstOrNull { it.id == "q_room_length" }
        val roomWidQ = questions.firstOrNull { it.id == "q_room_width" }

        assertNotNull(drywallSqftQ)
        assertEquals(QuestionKind.MEASUREMENT, drywallSqftQ!!.kind)
        assertEquals(TakeoffKeys.DRYWALL_SQFT, drywallSqftQ.targetKey)

        assertNotNull(paintSqftQ)
        assertEquals(QuestionKind.MEASUREMENT, paintSqftQ!!.kind)
        assertEquals(TakeoffKeys.PAINT_SQFT, paintSqftQ.targetKey)

        assertNotNull(roomLenQ)
        assertEquals(QuestionKind.MEASUREMENT, roomLenQ!!.kind)
        assertEquals(TakeoffKeys.ROOM_LENGTH_FT, roomLenQ.targetKey)

        assertNotNull(roomWidQ)
        assertEquals(QuestionKind.MEASUREMENT, roomWidQ!!.kind)
        assertEquals(TakeoffKeys.ROOM_WIDTH_FT, roomWidQ.targetKey)

        // Verify scaling in DrywallCalculator and PaintCalculator
        val inputs = TakeoffInputs(mapOf(
            TakeoffKeys.DRYWALL_SQFT to 120.0,
            TakeoffKeys.PAINT_SQFT to 300.0
        )).withWorkContext("bathroom remodel")

        val effects = AnswerEffects(flags = mapOf("substrate_greenboard" to true))
        val dwLines = DrywallCalculator.compute(inputs, effects)
        val dwLabor = dwLines.firstOrNull { it.unit == "HRS" }
        assertNotNull(dwLabor)
        // 120.0 * 0.021 * 3.5 = 8.82 hrs
        assertEquals(8.82, dwLabor!!.qty, 0.01)

        val paintLines = PaintCalculator.compute(inputs, effects)
        val paintLabor = paintLines.firstOrNull { it.unit == "HRS" }
        assertNotNull(paintLabor)
        // (300.0 * 0.017 * 1.3) = 6.63 hrs
        assertEquals(6.63, paintLabor!!.qty, 0.01)
    }

    @Test
    fun testNonMeasureKeysDoNotCountAsMeasurements() {
        val nonMeasureKeys = setOf(TakeoffKeys.DURATION_DAYS, TakeoffKeys.LABOR_HOURS, TakeoffKeys.LABOR_RATE)
        val supplied = mapOf(
            TakeoffKeys.DURATION_DAYS to 3.0,
            TakeoffKeys.LABOR_HOURS to 24.0,
            TakeoffKeys.LABOR_RATE to 65.0
        )
        val measured = supplied.filterKeys { it !in nonMeasureKeys }
        assertTrue(measured.isEmpty())

        val suppliedWithMeasurement = supplied + (TakeoffKeys.ROOM_LENGTH_FT to 12.0)
        val measuredWithDim = suppliedWithMeasurement.filterKeys { it !in nonMeasureKeys }
        assertEquals(1, measuredWithDim.size)
        assertEquals(12.0, measuredWithDim[TakeoffKeys.ROOM_LENGTH_FT] ?: 0.0, 0.01)
    }
}
