package com.dmgallery.campfire

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CombatNarrationCleanerTest {

    @Test
    fun testCombatNarrationCappingToThreeSentences() {
        val longProse = "[COMBAT] The goblin swings his rusty scimitar in a wide arc. You dodge backward just in time to avoid the blade. The goblin snarls in frustration. He readies his shield for another strike. The surrounding shadows seem to deepen. A owl hoots in the distance."

        val cleaned = BeatTextCleaner.cleanCombatNarration(longProse, maxSentences = 3)

        assertFalse("Cleaned narration must not contain [COMBAT] tag", cleaned.contains("[COMBAT]"))
        assertTrue("Cleaned narration must start with 'The goblin swings'", cleaned.startsWith("The goblin swings"))

        // Count sentences
        val sentenceCount = cleaned.split(Regex("(?<=[.!?])\\s+")).size
        assertTrue("Sentence count must be <= 3, found $sentenceCount", sentenceCount <= 3)
        assertEquals("The goblin swings his rusty scimitar in a wide arc. You dodge backward just in time to avoid the blade. The goblin snarls in frustration.", cleaned)
    }

    @Test
    fun testCombatNarrationShortInputIntact() {
        val shortProse = "You strike the Orc Brute with your longsword for 8 damage. The Orc staggers back."
        val cleaned = BeatTextCleaner.cleanCombatNarration(shortProse, maxSentences = 3)

        assertEquals("You strike the Orc Brute with your longsword for 8 damage. The Orc staggers back.", cleaned)
    }
}
