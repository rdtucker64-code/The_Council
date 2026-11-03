package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test

class DmReplyParserTest {

    @Test
    fun testWellFormedReply() {
        val reply = """
            You enter the dark cavern. Water drips from the ceiling.
            
            1. [Stealth, Medium] Sneak past the sleeping goblin.
            2. [Athletics, Hard] Climb the slippery wall.
            3. Attack the goblin!
        """.trimIndent()

        val parsed = DmReplyParser.parse(reply)
        assertEquals("You enter the dark cavern. Water drips from the ceiling.", parsed.narration)
        assertNull(parsed.pendingRoll)
        assertEquals(3, parsed.options.size)

        assertEquals("Sneak past the sleeping goblin.", parsed.options[0].text)
        assertEquals("Stealth", parsed.options[0].skill)
        assertEquals(Difficulty.MEDIUM, parsed.options[0].difficulty)

        assertEquals("Climb the slippery wall.", parsed.options[1].text)
        assertEquals("Athletics", parsed.options[1].skill)
        assertEquals(Difficulty.HARD, parsed.options[1].difficulty)

        assertEquals("Attack the goblin!", parsed.options[2].text)
        assertNull(parsed.options[2].skill)
    }

    @Test
    fun testNoBrackets() {
        val reply = """
            What do you do?
            1) Go left
            2. Go right
        """.trimIndent()

        val parsed = DmReplyParser.parse(reply)
        assertEquals(2, parsed.options.size)
        assertEquals("Go left", parsed.options[0].text)
        assertNull(parsed.options[0].skill)
        assertEquals("Go right", parsed.options[1].text)
        assertNull(parsed.options[1].skill)
    }

    @Test
    fun testUnknownSkillAndMissingDifficulty() {
        val reply = """
            1. [Jumping] Jump over the pit.
            2. [Perception] Look around.
        """.trimIndent()

        val parsed = DmReplyParser.parse(reply)
        assertEquals(2, parsed.options.size)
        
        // "Jumping" is unknown, should strip bracket and fall back to no-roll option text
        assertEquals("Jump over the pit.", parsed.options[0].text)
        assertNull(parsed.options[0].skill)

        // "Perception" is known, missing difficulty defaults to MEDIUM
        assertEquals("Look around.", parsed.options[1].text)
        assertEquals("Perception", parsed.options[1].skill)
        assertEquals(Difficulty.MEDIUM, parsed.options[1].difficulty)
    }

    @Test
    fun testRollTagWithOptionsPresent() {
        val reply = """
            You try to decipher the ancient runes.
            [ROLL: Arcana, Hard]
            1. Stop reading.
            2. Keep trying.
        """.trimIndent()

        val parsed = DmReplyParser.parse(reply)
        assertEquals("You try to decipher the ancient runes.", parsed.narration)
        
        // Options should be dropped in favor of the pending roll
        assertEquals(0, parsed.options.size)
        
        assertNotNull(parsed.pendingRoll)
        assertEquals("Arcana", parsed.pendingRoll!!.first)
        assertEquals(Difficulty.HARD, parsed.pendingRoll!!.second)
    }

    @Test
    fun testEncounterAfterOptionsAndBoldMarkers() {
        val reply = """
            They attack!
            **1.** [STR save, easy] Brace yourself.
            [ENCOUNTER: Goblin x3]
        """.trimIndent()

        val parsed = DmReplyParser.parse(reply)
        assertEquals("They attack!", parsed.narration)
        
        assertEquals(1, parsed.options.size)
        assertEquals("STR save", parsed.options[0].skill)
        assertEquals(Difficulty.EASY, parsed.options[0].difficulty)

        assertEquals("Goblin x3", parsed.encounter)
    }

    @Test
    fun testEmptyReply() {
        val parsed = DmReplyParser.parse("")
        assertEquals("", parsed.narration)
        assertEquals(0, parsed.options.size)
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
