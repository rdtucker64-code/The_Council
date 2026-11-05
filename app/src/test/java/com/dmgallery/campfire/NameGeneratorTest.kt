package com.dmgallery.campfire

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NameGeneratorTest {

    @Test
    fun testGenerateRosterUniquenessAndNoBlacklist() {
        val archetypes = listOf("mystery", "escape_siege", "dungeon", "open-world", "adventure")
        val skin = CampaignSkin.defaultFantasy()

        for (arch in archetypes) {
            val template = BackboneTemplates.getTemplate(arch)
            for (seed in 0..9) {
                val roster = NameGenerator.generateRoster("real-world", null, skin, template, seed.toLong())

                assertNotNull("Roster tradition should not be null", roster.tradition)
                assertTrue("Roster tradition should not be empty", roster.tradition.isNotBlank())

                val firstNames = roster.allNpcFirstNames()
                val fullNames = roster.allNpcFullNames()

                // Check no blacklisted name appears
                for (bName in NameGenerator.BLACKLISTED_NAMES) {
                    assertFalse(
                        "Blacklisted name '$bName' should not appear in NPC first names for $arch seed $seed",
                        firstNames.any { it.equals(bName, ignoreCase = true) }
                    )
                }

                // Check uniqueness of first names
                assertEquals(
                    "First names must be completely unique for $arch seed $seed",
                    firstNames.size,
                    firstNames.distinct().size
                )

                // Check uniqueness of surnames
                val surnames = roster.npcNamesBySlot.values.map { it.second }
                assertEquals(
                    "Surnames must be completely unique for $arch seed $seed",
                    surnames.size,
                    surnames.distinct().size
                )
            }
        }
    }

    @Test
    fun testNameSanitizerReplacesBlacklistAndFlagsUnknowns() {
        val template = BackboneTemplates.getTemplate("mystery")
        val roster = NameGenerator.generateRoster("Welsh", "HeroBryn", CampaignSkin.defaultFantasy(), template, 42L)

        val dirtyText = "Elara walked into the room where Silas and Kael were whispering about Lord Malakor."
        val sanRes = NameSanitizer.sanitize(dirtyText, roster)

        assertFalse("Cleaned text should not contain 'Elara'", sanRes.cleanedText.contains("Elara"))
        assertFalse("Cleaned text should not contain 'Silas'", sanRes.cleanedText.contains("Silas"))
        assertFalse("Cleaned text should not contain 'Kael'", sanRes.cleanedText.contains("Kael"))

        assertTrue("Should record replaced blacklisted names", sanRes.replacedBlacklistedNames.isNotEmpty())
        assertTrue("Should flag unknown capitalized name 'Malakor'", sanRes.flaggedUnknownNames.contains("Malakor"))
    }
}
