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
}
