package com.dmgallery.campfire.estimator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CompletenessPassTest {

    @Test
    fun testTradeChecklistsContent() {
        assertTrue(TradeChecklists.items.containsKey(Phases.PLUMBING))
        assertTrue(TradeChecklists.items[Phases.PLUMBING]!!.contains("supply stops/shutoff valves"))
        assertTrue(TradeChecklists.items[Phases.PLUMBING]!!.contains("P-trap"))

        assertTrue(TradeChecklists.items.containsKey(Phases.ELECTRICAL))
        assertTrue(TradeChecklists.items[Phases.ELECTRICAL]!!.contains("GFCI/AFCI where required"))

        assertTrue(TradeChecklists.items.containsKey(Phases.FRAMING))
        assertTrue(TradeChecklists.items.containsKey(Phases.DRYWALL))
        assertTrue(TradeChecklists.items.containsKey(Phases.PAINT))
        assertTrue(TradeChecklists.items.containsKey(Phases.DEMO))
        assertTrue(TradeChecklists.items.containsKey(Phases.FIXTURES))
        assertTrue(TradeChecklists.items.containsKey(Phases.HVAC))
        assertTrue(TradeChecklists.items.containsKey(Phases.INSULATION))
        assertTrue(TradeChecklists.items.containsKey(Phases.ROOFING))
        assertTrue(TradeChecklists.items.containsKey(Phases.SIDING))
    }

    private fun normalizedTokens(s: String): Set<String> {
        return s.lowercase()
            .replace(Regex("""[^a-z\s]"""), " ")
            .split(Regex("""\s+"""))
            .filter { it.isNotBlank() }
            .toSet()
    }

    private fun jaccardOverlap(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val intersection = (a intersect b).size
        val union = (a union b).size
        return if (union == 0) 0.0 else intersection.toDouble() / union.toDouble()
    }

    @Test
    fun testJaccardOverlapDeduplication() {
        val line1 = "2 in. PVC DWV pipe, 10 ft stick"
        val line2 = "2 in. PVC DWV pipe" // shares "2" (ignored if non-letter), "in", "pvc", "dwv", "pipe"
        val line3 = "synthetic roofing underlayment roll"

        val tokens1 = normalizedTokens(line1)
        val tokens2 = normalizedTokens(line2)
        val tokens3 = normalizedTokens(line3)

        val overlap12 = jaccardOverlap(tokens1, tokens2)
        val overlap13 = jaccardOverlap(tokens1, tokens3)

        // tokens1 = {"in", "pvc", "dwv", "pipe", "ft", "stick"} (size 6)
        // tokens2 = {"in", "pvc", "dwv", "pipe"} (size 4)
        // intersection = 4, union = 6 -> 4/6 ≈ 0.667 >= 0.6
        assertTrue("Expected overlap >= 0.6, got $overlap12", overlap12 >= 0.6)
        assertTrue("Expected overlap < 0.6, got $overlap13", overlap13 < 0.6)
    }

    @Test
    fun testPipelineStateSaveAndLoad() {
        val tempDir = Files.createTempDirectory("estimator_runs_test").toFile()
        try {
            val spec = JobSpec(
                items = listOf(
                    WorkItem(
                        key = "shower.unit",
                        label = "Shower Unit",
                        action = WorkAction.REPLACE,
                        supplier = Supplier.CLIENT,
                        qty = 1.0,
                        unit = "ea",
                        trade = "plumbing"
                    )
                )
            )
            val answerEffects = AnswerEffects(
                takeoff = mapOf("room.length.ft" to 12.0),
                flags = mapOf("material_only" to false),
                forcePhases = setOf("plumbing"),
                excludePhases = setOf("roofing"),
                notes = listOf("Customer supplies shower"),
                raw = mapOf("q1" to "a1")
            )
            val lines = listOf(
                CalcLine(
                    phase = "plumbing",
                    trade = "plumbing",
                    description = "2 in. PVC DWV pipe",
                    qty = 2.0,
                    unit = "ea",
                    materialUnitCost = 9.50,
                    laborUnitCost = 0.0,
                    confidence = 0.85,
                    source = LineSource.COST_BOOK
                )
            )
            val snapshot = PipelineStateSnapshot(
                projectId = "proj_123",
                estimateId = "est_456",
                projectName = "Test Project",
                brief = "Replace shower in master bathroom",
                spec = spec,
                answerEffects = answerEffects,
                completedItemKeys = setOf("shower.unit"),
                completedTrades = setOf("plumbing"),
                lines = lines
            )

            // Save
            PipelineState.save(tempDir, snapshot)

            val latestFile = PipelineState.getLatestUnfinished(tempDir)
            assertNotNull(latestFile)
            assertEquals("proj_123.json", latestFile!!.name)

            // Load
            val loaded = PipelineState.load(latestFile)
            assertNotNull(loaded)
            assertEquals("proj_123", loaded!!.projectId)
            assertEquals("est_456", loaded.estimateId)
            assertEquals("Test Project", loaded.projectName)
            assertEquals("Replace shower in master bathroom", loaded.brief)
            assertEquals(1, loaded.spec.items.size)
            assertEquals("shower.unit", loaded.spec.items[0].key)
            assertEquals(12.0, loaded.answerEffects.takeoff["room.length.ft"]!!, 0.001)
            assertTrue(loaded.completedItemKeys.contains("shower.unit"))
            assertTrue(loaded.completedTrades.contains("plumbing"))
            assertEquals(1, loaded.lines.size)
            assertEquals("2 in. PVC DWV pipe", loaded.lines[0].description)

            // Delete
            PipelineState.delete(tempDir, "proj_123")
            assertNull(PipelineState.getLatestUnfinished(tempDir))
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
