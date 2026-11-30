package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test

class DmReplyParserTest {

    @Test
    fun testPlainNarrationReply() {
        val reply = "You enter the dark cavern. Water drips from the ceiling."
        val parsed = DmReplyParser.parse(reply)
        assertEquals("You enter the dark cavern. Water drips from the ceiling.", parsed.narration)
        assertNull(parsed.pendingRoll)
        assertNull(parsed.encounter)
        assertFalse(parsed.combatEnd)
    }

    @Test
    fun testRollTagPresent() {
        val reply = """
            You try to decipher the ancient runes.
            [ROLL: Arcana, Hard]
        """.trimIndent()

        val parsed = DmReplyParser.parse(reply)
        assertEquals("You try to decipher the ancient runes.", parsed.narration)
        assertNotNull(parsed.pendingRoll)
        assertEquals("Arcana", parsed.pendingRoll!!.first)
        assertEquals(Difficulty.HARD, parsed.pendingRoll!!.second)
    }

    @Test
    fun testEncounterTag() {
        val reply = """
            They attack!
            [ENCOUNTER: Goblin x3]
        """.trimIndent()

        val parsed = DmReplyParser.parse(reply)
        assertEquals("They attack!", parsed.narration)
        assertEquals("Goblin x3", parsed.encounter)
    }

    @Test
    fun testEmptyReply() {
        val parsed = DmReplyParser.parse("")
        assertEquals("", parsed.narration)
        assertNull(parsed.pendingRoll)
        assertNull(parsed.encounter)
        assertFalse(parsed.combatEnd)
    }

    @Test
    fun testIsOoc() {
        assertTrue(DmReplyParser.isOoc("(( Note: player has 10 hp remaining ))"))
        assertTrue(DmReplyParser.isOoc("OOC: As the DM, I recommend checking your spells."))
        assertTrue(DmReplyParser.isOoc("[OOC: Remember to roll for initiative]"))
        assertTrue(DmReplyParser.isOoc("Note: This is a meta comment."))
        assertFalse(DmReplyParser.isOoc("The goblin glares at you."))
    }
}
