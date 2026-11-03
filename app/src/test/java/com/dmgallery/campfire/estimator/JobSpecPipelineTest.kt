package com.dmgallery.campfire.estimator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JobSpecPipelineTest {

    @Test
    fun testJobSpecPipelineAcceptanceCriteria() {
        val brief = "client is supplying new shower, mixing valve stays, plumbing includes drain relocation."

        // 1. Spec extraction via regex pass (BriefFacts)
        val spec = BriefFacts.extract(brief)
        val showerUnit = spec.item("shower.unit")
        val valve = spec.item("shower.valve")
        val drain = spec.item("shower.drain")

        assertNotNull(showerUnit)
        assertEquals(Supplier.CLIENT, showerUnit!!.supplier)

        assertNotNull(valve)
        assertEquals(WorkAction.KEEP, valve!!.action)

        assertNotNull(drain)
        assertTrue(drain!!.note.contains("relocation", ignoreCase = true))

        // 2. Pre-apply facts from spec
        val preEffects = QuestionEngine.preApplySpec(spec)
        assertTrue(preEffects.flags["homeowner_supplies_shower"] == true)
        assertTrue(preEffects.flags["keep_valve"] == true)
        assertTrue(preEffects.flags["drain_relocate"] == true)

        // 3. Propose questions with spec
        val inputs = TakeoffInputs(emptyMap()).withWorkContext(brief)
        val detected = DeterministicScope.score(brief, inputs).map { it.phase }
        val phasesInScope = (detected + setOf(Phases.PLUMBING, Phases.FIXTURES, Phases.DRYWALL, Phases.PAINT, Phases.DEMO, Phases.SITEPREP)).distinct().toSet()
        val questions = QuestionEngine.scaffoldFor(phasesInScope.toList(), brief, spec)

        // Acceptance Criteria 1: No question is asked about the shower supplier
        assertTrue(
            "Shower supplier question should not be asked when already known in JobSpec",
            questions.none { it.slot == "shower.supplier" || it.id == "q_fixtures_supply" }
        )

        // Acceptance Criteria 4 (Part 1): Patch-area and repaint-area questions appear
        val drywallQuestion = questions.firstOrNull { it.id == "q_drywall_sqft" || it.slot == "drywall.patch.sqft" }
        val paintQuestion = questions.firstOrNull { it.id == "q_paint_sqft" || it.slot == "paint.walls.sqft" }
        assertNotNull("q_drywall_sqft question should appear for shower remodel", drywallQuestion)
        assertNotNull("q_paint_sqft question should appear for shower remodel", paintQuestion)

        // Answer measurement questions
        val answers = mapOf(
            "q_drywall_sqft" to Answer("__num__", custom = "100"),
            "q_paint_sqft" to Answer("__num__", custom = "350")
        )
        val answerEffects = QuestionEngine.apply(questions, answers, spec)

        // Acceptance Criteria 4 (Part 2): Answering them scales takeoff
        assertEquals(100.0, answerEffects.takeoff[TakeoffKeys.DRYWALL_SQFT] ?: 0.0, 0.01)
        assertEquals(350.0, answerEffects.takeoff[TakeoffKeys.PAINT_SQFT] ?: 0.0, 0.01)

        // Generate lines using TaskLibrary
        val lines = TaskLibrary.computeLines(
            spec = spec,
            inputs = TakeoffInputs(answerEffects.takeoff).withWorkContext(brief),
            effects = answerEffects,
            phasesInScope = phasesInScope
        )

        // Acceptance Criteria 2: No valve-replacement or valve-cost line appears (only retrofit trim kit, $85)
        val trimKitMat = lines.firstOrNull { it.description.contains("trim kit", ignoreCase = true) && it.unit != "HRS" }
        assertNotNull("Trim kit retrofit line should appear", trimKitMat)
        assertEquals(85.0, trimKitMat!!.materialUnitCost, 0.01)
        assertTrue(
            "No new valve body or valve replacement lines should appear when valve stays",
            lines.none {
                it.description.contains("Mixing Valve Replacement", ignoreCase = true) ||
                it.description.contains("valve body", ignoreCase = true)
            }
        )

        // Acceptance Criteria 3: Drain-relocation labor task appears with hours (10.0 hrs)
        val drainLabor = lines.firstOrNull {
            it.description.contains("Relocate Shower Drain", ignoreCase = true) && it.unit == "HRS"
        }
        assertNotNull("Drain relocation labor task should appear", drainLabor)
        assertEquals(10.0, drainLabor!!.qty, 0.01)

        // Acceptance Criteria 5: CLIENT-supplied shower produces a zero-material "install only" line
        val showerStallMat = lines.firstOrNull { it.description.contains("Customer-supplied", ignoreCase = true) }
        assertNotNull("Customer-supplied shower stall material line should exist", showerStallMat)
        assertEquals(0.0, showerStallMat!!.materialUnitCost, 0.001)
        assertEquals(0.0, showerStallMat.laborUnitCost, 0.001)

        val showerLabor = lines.firstOrNull {
            it.description.contains("Install Client-Supplied Shower", ignoreCase = true) && it.unit == "HRS"
        }
        assertNotNull("Installation labor for client shower should appear", showerLabor)
        assertEquals(8.0, showerLabor!!.qty, 0.01)

        // Acceptance Criteria 6: Every plumbing line bills at plumber rate ($98), not $65
        val plumbingLaborLines = lines.filter { it.phase == Phases.PLUMBING && it.unit == "HRS" }
        assertTrue("Plumbing labor lines should be present", plumbingLaborLines.isNotEmpty())
        for (line in plumbingLaborLines) {
            assertEquals(
                "Plumbing labor '${line.description}' must bill at plumber rate ($98)",
                EstimatorDefaults.RATE_PLUMBER,
                line.laborUnitCost,
                0.01
            )
        }

        // Verify Drywall & Paint scaling from the answered 100 sqft and 350 sqft
        val greenboardMat = lines.firstOrNull { it.description.contains("greenboard", ignoreCase = true) }
        assertNotNull(greenboardMat)
        assertEquals(4.0, greenboardMat!!.qty, 0.01) // ceil(100 / 32) = 4 sheets

        val paintMat = lines.firstOrNull { it.description.contains("Mildew-resistant bathroom paint", ignoreCase = true) }
        assertNotNull(paintMat)
        assertEquals(1.0, paintMat!!.qty, 0.01) // ceil(350 / 350) = 1 gal
    }
}
