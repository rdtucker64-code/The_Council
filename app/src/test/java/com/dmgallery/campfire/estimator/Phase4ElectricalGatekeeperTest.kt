package com.dmgallery.campfire.estimator

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase4ElectricalGatekeeperTest {

    @Test
    fun framingInteriorWallsAsksNoElectricalInRepeatedRunsAndNeverAddsElectricalPhase() = runBlocking {
        val brief = "Frame two interior walls, 12 ft long, 8 ft high"

        val noisySession = object : LlmSession {
            override suspend fun generate(
                system: String,
                user: String,
                maxTokens: Int,
                temperature: Double,
                imagePath: String?,
                thinking: Boolean
            ): String = """
                PHASE: framing | Interior Wall Framing
                - Frame two interior walls 12 ft long by 8 ft high [Trade: framing] [Qty: 24] [Unit: lf]
                PHASE: cleanup | Site Cleanup
                - Sweep work area and haul off-cuts [Trade: cleanup] [Qty: 1] [Unit: lot]
                GATEKEEPER: electrical | Outlets or switches may be needed in new interior walls
                CLARIFY: q_elec_outlets | How many electrical outlets should be wired into the walls? | Standard code spacing | 2 outlets, 4 outlets | choice
                GATEKEEPER: plumbing | Plumbing lines may run through walls
                GATEKEEPER: hvac | Ductwork may be needed
            """.trimIndent()
        }

        // Repeated runs (5x) to confirm deterministic post-parse enforcement
        repeat(5) { runIdx ->
            val wf = ScopeGenerator.generate(
                projectId = "p4_framing_$runIdx",
                projectName = "Interior Wall Framing",
                brief = brief,
                session = noisySession,
                allowDeterministicFallback = false
            )
            val gapIds = wf.gaps.map { it.id.lowercase() }
            val gapPrompts = wf.gaps.map { it.prompt.lowercase() }
            assertFalse("Run $runIdx: must NOT ask electrical gatekeeper: $gapIds", gapIds.any { it.contains("electr") })
            assertFalse("Run $runIdx: must NOT ask electrical clarify: $gapPrompts", gapPrompts.any { it.contains("electr") || it.contains("outlet") })
            assertFalse("Run $runIdx: must NOT ask plumbing/hvac: $gapIds", gapIds.any { it.contains("plumb") || it.contains("hvac") })
            assertFalse("Run $runIdx: must NOT contain electrical phase", wf.phases.any { it.id == Phases.ELECTRICAL })
        }

        // Deterministic paths must also never add an electrical phase
        val detWf = ScopeGenerator.generate(
            projectId = "p4_framing_det",
            projectName = "Interior Wall Framing",
            brief = brief,
            session = null,
            allowDeterministicFallback = true
        )
        assertFalse("Deterministic scope must NOT add electrical phase", detWf.phases.any { it.id == Phases.ELECTRICAL })
        val detScore = DeterministicScope.score(brief, TakeoffInputs(emptyMap()).withWorkContext(brief))
        assertFalse("DeterministicScope.score must NOT include electrical", detScore.any { it.phase == Phases.ELECTRICAL })
    }

    @Test
    fun sidingJobsAskNoElectricalInRepeatedRunsAndNeverFalseMatchFraming() = runBlocking {
        val briefs = listOf(
            "Replace siding on one wall",
            "Siding a new construction build, house is 64ft by 28ft, owner supplies all siding, I will supply fasteners."
        )

        val noisySession = object : LlmSession {
            override suspend fun generate(
                system: String,
                user: String,
                maxTokens: Int,
                temperature: Double,
                imagePath: String?,
                thinking: Boolean
            ): String = """
                PHASE: siding | Exterior Siding
                - Install exterior siding panels [Trade: siding] [Qty: unknown] [Unit: sqft]
                CLARIFY: q_siding_type | What type of siding is being installed? | Affects labor and fasteners | Vinyl, Fiber cement, Wood | choice
                GATEKEEPER: electrical | Exterior outlets or porch lights may need mounting blocks
                CLARIFY: q_plumbing_hose | Are exterior hose bibs being moved? | Plumbing work | Yes, No | choice
                GATEKEEPER: drywall | Interior drywall check
            """.trimIndent()
        }

        for (brief in briefs) {
            val explicit = ScopeGenerator.findExplicitTrades(brief)
            assertTrue("Siding must be detected for '$brief'", Phases.SIDING in explicit)
            assertFalse("'$brief' must NOT falsely match FRAMING: $explicit", Phases.FRAMING in explicit)

            repeat(5) { runIdx ->
                val wf = ScopeGenerator.generate(
                    projectId = "p4_siding_$runIdx",
                    projectName = "Siding Job",
                    brief = brief,
                    session = noisySession,
                    allowDeterministicFallback = false
                )
                val gapIds = wf.gaps.map { it.id.lowercase() }
                val gapPrompts = wf.gaps.map { it.prompt.lowercase() }
                assertFalse("Run $runIdx ('$brief'): must NOT ask electrical: $gapIds", gapIds.any { it.contains("electr") } || gapPrompts.any { it.contains("electr") || it.contains("outlet") })
                assertFalse("Run $runIdx ('$brief'): must NOT ask plumbing: $gapIds", gapIds.any { it.contains("plumb") } || gapPrompts.any { it.contains("plumb") })
                assertFalse("Run $runIdx ('$brief'): must NOT ask drywall: $gapIds", gapIds.any { it.contains("drywall") })
                assertTrue("Run $runIdx ('$brief'): must keep relevant siding type question", "q_siding_type" in gapIds)
            }

            val detWf = ScopeGenerator.generate(
                projectId = "p4_siding_det",
                projectName = "Siding Job",
                brief = brief,
                session = null,
                allowDeterministicFallback = true
            )
            assertFalse("Deterministic scope must NOT add electrical on '$brief'", detWf.phases.any { it.id == Phases.ELECTRICAL })
        }
    }

    @Test
    fun negatedPaintOnPrimedTrimDoesNotFalseMatchPaintTrade() {
        val explicit = ScopeGenerator.findExplicitTrades("Install primed baseboard trim, no paint, 80 lf, 1 day")
        assertTrue("Trim/baseboard must match FINISH_CARPENTRY", Phases.FINISH_CARPENTRY in explicit)
        assertFalse("'primed ... no paint' must NOT match PAINT: $explicit", Phases.PAINT in explicit)
    }
}
