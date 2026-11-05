package com.dmgallery.campfire

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackboneTemplatesTest {

    @Test
    fun testGetTemplateForEveryArchetype() {
        val archetypes = listOf("mystery", "escape_siege", "dungeon", "open-world", "adventure")
        for (arch in archetypes) {
            val template = BackboneTemplates.getTemplate(arch)
            assertNotNull("Template should exist for archetype: $arch", template)
            assertTrue("Template places must not be empty", template.places.isNotEmpty())
            assertTrue("Template NPCs must not be empty", template.npcs.isNotEmpty())
            assertTrue("Template secrets must not be empty", template.secrets.isNotEmpty())
            assertTrue("Template clues must not be empty", template.clues.isNotEmpty())
            assertTrue("Template quest steps must not be empty", template.questSteps.isNotEmpty())
        }
    }

    @Test
    fun testEverySecretHasAtLeastTwoClues() {
        val archetypes = listOf("mystery", "escape_siege", "dungeon", "open-world", "adventure")
        for (arch in archetypes) {
            val template = BackboneTemplates.getTemplate(arch)
            for (sec in template.secrets) {
                val matchingClues = template.clues.filter { it.pointsToSecretId == sec.secretId }
                assertTrue(
                    "Secret '${sec.secretId}' in archetype '$arch' must have at least 2 clues pointing to it, found ${matchingClues.size}",
                    matchingClues.size >= 2
                )
                val distinctRoutes = matchingClues.map { it.route }.distinct()
                assertTrue(
                    "Secret '${sec.secretId}' in archetype '$arch' must have clues using different routes",
                    distinctRoutes.size >= 2
                )
            }
        }
    }

    @Test
    fun testEveryQuestStepHasTwoRoutes() {
        val archetypes = listOf("mystery", "escape_siege", "dungeon", "open-world", "adventure")
        for (arch in archetypes) {
            val template = BackboneTemplates.getTemplate(arch)
            for (step in template.questSteps) {
                assertTrue(
                    "Quest step ${step.stepIdx} in '$arch' must have non-blank primary route",
                    step.primaryRoute.isNotBlank()
                )
                assertTrue(
                    "Quest step ${step.stepIdx} in '$arch' must have non-blank secondary route",
                    step.secondaryRoute.isNotBlank()
                )
                assertTrue(
                    "Quest step ${step.stepIdx} in '$arch' must have 2 distinct routes",
                    step.primaryRoute != step.secondaryRoute
                )
            }
        }
    }

    @Test
    fun testVoiceArchetypeSampleLinesRotation() {
        for (va in VoiceArchetype.values()) {
            val line1 = va.getRotatedSampleLine(0)
            val line2 = va.getRotatedSampleLine(1)
            assertNotNull(line1)
            assertNotNull(line2)
            assertTrue("Sample line 1 should not be empty", line1.isNotBlank())
            assertTrue("Sample line 2 should not be empty", line2.isNotBlank())
        }
    }
}
