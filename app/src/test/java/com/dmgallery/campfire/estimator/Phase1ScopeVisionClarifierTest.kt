package com.dmgallery.campfire.estimator

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase1ScopeVisionClarifierTest {

    @Test
    fun photosPassedToLiveScopeSessionChangeScope() = runBlocking {
        var capturedImagePath: String? = null
        var capturedUserPrompt = ""

        val visionAwareSession = object : LlmSession {
            override suspend fun generate(
                system: String,
                user: String,
                maxTokens: Int,
                temperature: Double,
                imagePath: String?,
                thinking: Boolean
            ): String {
                capturedImagePath = imagePath
                capturedUserPrompt = user
                return if (imagePath != null) {
                    """
                        PHASE: site_prep | Site Prep & Concrete Slab Protection
                        - Protect finished concrete basement slab visible in photo [Trade: general] [Qty: 1] [Unit: lot]
                        PHASE: framing | Interior Wall Framing
                        - Anchor pressure-treated bottom plate to concrete slab and frame two 12 ft interior walls [Trade: framing] [Qty: 24] [Unit: lf]
                    """.trimIndent()
                } else {
                    """
                        PHASE: framing | Interior Wall Framing
                        - Frame two 12 ft interior walls [Trade: framing] [Qty: 24] [Unit: lf]
                    """.trimIndent()
                }
            }
        }

        val withPhoto = ScopeGenerator.generate(
            projectId = "p1_vision_on",
            projectName = "Interior Framing",
            brief = "Frame two interior walls, 12 ft long, 8 ft high",
            photoPaths = listOf("/storage/emulated/0/DCIM/site_slab.jpg"),
            session = visionAwareSession,
            allowDeterministicFallback = false,
            useVision = true
        )

        assertEquals("/storage/emulated/0/DCIM/site_slab.jpg", capturedImagePath)
        assertTrue("Prompt should notify model of attached photo", capturedUserPrompt.contains("SITE PHOTO ATTACHED"))
        assertTrue(
            "Photo-informed scope must include concrete slab task",
            withPhoto.allActiveTasks.any { it.description.contains("concrete slab", ignoreCase = true) }
        )

        val withoutPhoto = ScopeGenerator.generate(
            projectId = "p1_vision_off",
            projectName = "Interior Framing",
            brief = "Frame two interior walls, 12 ft long, 8 ft high",
            photoPaths = listOf("/storage/emulated/0/DCIM/site_slab.jpg"),
            session = visionAwareSession,
            allowDeterministicFallback = false,
            useVision = false
        )

        assertNull("useVision=false must not pass imagePath", capturedImagePath)
        assertFalse(
            "Scope without vision should differ from photo-informed scope",
            withoutPhoto.allActiveTasks.any { it.description.contains("concrete slab", ignoreCase = true) }
        )
    }

    @Test
    fun jobWithNoSqftOrDaysAsksDeterministicClarifierInsteadOfInventing() = runBlocking {
        // LLM emits ZERO CLARIFY lines and marks siding qty as unknown
        val silentClarifierSession = object : LlmSession {
            override suspend fun generate(
                system: String,
                user: String,
                maxTokens: Int,
                temperature: Double,
                imagePath: String?,
                thinking: Boolean
            ): String = """
                PHASE: siding | Siding Replacement
                - Remove damaged siding and install replacement siding [Trade: siding] [Qty: unknown] [Unit: sqft]
                - Install starter strip and fasteners [Trade: siding] [Unit: lf]
            """.trimIndent()
        }

        val workflow = ScopeGenerator.generate(
            projectId = "p1_no_dims",
            projectName = "Siding Replacement",
            brief = "Replace damaged siding on exterior wall",
            takeoff = emptyMap(),
            session = silentClarifierSession,
            allowDeterministicFallback = false
        )

        // 1. Unknown quantities must be marked unknown (not invented as 1.0 lot)
        val sidingTasks = workflow.phases.first { it.id == Phases.SIDING }.items
        assertEquals(2, sidingTasks.size)
        sidingTasks.forEach { task ->
            assertFalse("Task '${task.description}' must be marked qtyKnown=false", task.qtyKnown)
            assertEquals(QtySource.UNKNOWN, task.qtySource)
            assertEquals(0.0, task.qty, 0.001)
        }

        // 2. Deterministic clarifier must fire even though LLM emitted zero CLARIFY lines
        val durQ = workflow.gaps.firstOrNull { it.id == "q_duration" }
        assertNotNull("Must ask for duration when days not supplied: ${workflow.gaps.map { it.id }}", durQ)
        assertTrue("q_duration must offer a recommended AI/scope-proposed choice", durQ!!.options.any { it.isRecommended })
        assertTrue("q_duration must allow custom user input", durQ.allowCustom)
        assertTrue(
            "Must ask for siding area when sqft/dimensions not supplied: ${workflow.gaps.map { it.id }}",
            workflow.gaps.any { it.targetKey == TakeoffKeys.SIDING_SQFT }
        )

        // 3. After answering duration + siding sqft in the clarifier, neither is re-asked
        val effects = QuestionEngine.apply(
            questions = workflow.gaps,
            answers = mapOf(
                "q_duration" to Answer("custom", "2 days"),
                "q_siding_sqft" to Answer("custom", "450")
            )
        )
        val clarified = ScopeGenerator.updateWithAnswers(workflow, effects)
        assertFalse(
            "Must NOT re-ask duration after clarifier answer",
            clarified.gaps.any { it.id == "q_duration" }
        )
        assertFalse(
            "Must NOT re-ask siding sqft after clarifier answer",
            clarified.gaps.any { it.targetKey == TakeoffKeys.SIDING_SQFT }
        )
    }
}
