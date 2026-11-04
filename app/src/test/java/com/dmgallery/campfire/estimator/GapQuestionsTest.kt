package com.dmgallery.campfire.estimator

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GapQuestionsTest {

    @Test
    fun testZeroGapQuestionsForKnownSupplierAndValve() {
        val spec = JobSpec(
            items = listOf(
                WorkItem(
                    key = "shower.unit",
                    label = "shower unit",
                    action = WorkAction.NEW,
                    supplier = Supplier.CLIENT
                ),
                WorkItem(
                    key = "shower.valve",
                    label = "shower mixing valve",
                    action = WorkAction.KEEP,
                    supplier = Supplier.UNKNOWN
                ),
                WorkItem(
                    key = "shower.drain",
                    label = "shower drain",
                    action = WorkAction.REPLACE,
                    supplier = Supplier.CONTRACTOR,
                    note = "relocate"
                )
            )
        )

        val questions = GapQuestions.fromGaps(spec)

        // Must produce zero gap questions about supplier or valve
        val supplierQuestions = questions.filter {
            it.field == "supplier" || it.id.contains("supplier") || it.prompt.contains("suppl", ignoreCase = true)
        }
        val valveQuestions = questions.filter {
            it.itemKey == "shower.valve" || it.id.contains("valve") || it.prompt.contains("valve", ignoreCase = true)
        }

        assertTrue("Expected 0 supplier gap questions, found: ${supplierQuestions.map { it.prompt }}", supplierQuestions.isEmpty())
        assertTrue("Expected 0 valve gap questions, found: ${valveQuestions.map { it.prompt }}", valveQuestions.isEmpty())
    }

    @Test
    fun testLeanToBriefProducesNoLayersOrDamagedSheathingQuestions() {
        val brief = "build an 8x12 lean-to roof off the back of the house with metal panels"
        val spec = JobSpec(raw = brief)
        val phases = listOf(Phases.FRAMING, Phases.ROOFING)

        val questions = QuestionEngine.scaffoldFor(phases, brief, spec)

        val hasLayersOrDamagedSheathing = questions.any { q ->
            val textToInspect = buildString {
                append(q.prompt).append(" ")
                append(q.help).append(" ")
                q.options.forEach { opt ->
                    append(opt.label).append(" ").append(opt.value).append(" ")
                }
            }.lowercase()

            textToInspect.contains("layers") || textToInspect.contains("sheathing is damaged")
        }

        assertFalse(
            "Lean-to brief must not produce questions containing 'layers' or 'sheathing is damaged'",
            hasLayersOrDamagedSheathing
        )
    }

    @Test
    fun testFlooringAndRemodelingBriefGeneratesSupplierTransitionsUnderlaymentDisposalQuestions() {
        val brief = "Tear out LVP flooring and install new vinyl plank flooring"
        val inputs = TakeoffInputs(emptyMap())
        val phases = listOf(
            WorkflowPhase(id = "demo", name = "Demolition", order = 1, items = emptyList()),
            WorkflowPhase(id = "flooring", name = "Flooring", order = 2, items = emptyList())
        )

        val generator = ScopeGenerator
        val gaps = generator.buildDeterministicGaps(brief, phases, inputs)

        val gapIds = gaps.map { it.id }
        assertTrue("Must generate floor sqft gap question", gapIds.contains("q_floor_sqft"))
        assertTrue("Must generate material supplier question", gapIds.contains("q_material_supplier"))
        assertTrue("Must generate transitions question", gapIds.contains("q_transitions"))
        assertTrue("Must generate underlayment question", gapIds.contains("q_underlayment"))
        assertTrue("Must generate disposal/dumpster question", gapIds.contains("q_dumpster"))
    }

    @Test
    fun testCosmeticQuestionsFilteredFromModelOutput() {
        val jsonModelOutput = """
            [
              { "id": "q_sheen", "prompt": "What paint sheen do you prefer (flat, eggshell, satin)?", "options": [{"label": "Flat"}] },
              { "id": "q_color", "prompt": "What stain color do you prefer?", "options": [{"label": "Oak"}] },
              { "id": "q_plank_color", "prompt": "What plank shade/tint do you like?", "options": [{"label": "Dark"}] },
              { "id": "q_real_gap", "prompt": "What is the total floor area to cover (sq ft)?", "options": [{"label": "400 sq ft"}] }
            ]
        """.trimIndent()

        val parsedGaps = QuestionEngine.parseModel(jsonModelOutput)
        val parsedIds = parsedGaps.map { it.id }

        assertFalse("Must filter paint sheen questions", parsedIds.contains("q_sheen"))
        assertFalse("Must filter paint color questions", parsedIds.contains("q_color"))
        assertFalse("Must filter plank color questions", parsedIds.contains("q_plank_color"))
        assertTrue("Must keep valid technical gap questions", parsedIds.contains("q_real_gap"))
    }
}
