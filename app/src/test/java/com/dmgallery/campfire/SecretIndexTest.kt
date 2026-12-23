package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test

class SecretIndexTest {

    @Test
    fun detectsParaphrasedOverlapAndTrigramLeaksWhileAllowingBenignText() {
        val index = SecretIndex(
            listOf(
                "Tilda Marsh poisoned the dockmaster's morning tea with crushed nightshade blossoms.",
                "Smugglers hide contraband crates behind the false brickwork in the cellar."
            )
        )

        // Exact trigram overlap
        assertTrue(index.leaks("Someone poisoned the dockmaster's morning tea before dawn."))

        // Paraphrased keyword-pair overlap (no exact trigram, but rare keywords from same secret)
        assertTrue(index.leaks("You suspect nightshade blossoms ended up in the harbor office."))
        assertTrue(index.leaks("The smugglers must have stashed contraband behind that wall."))

        // Benign narration must pass
        assertFalse(index.leaks("Warm steam rises from the brick ovens as customers line up for loaves."))

        // Allowed scene terms suppress false positives when player already unlocked or named the term
        assertFalse(
            index.leaks(
                "You examine the nightshade blossoms on the counter.",
                allowedTermsLower = setOf("nightshade blossoms")
            )
        )
    }
}
