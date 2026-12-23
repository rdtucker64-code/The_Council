package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test

class RepetitionGuardTest {

    @Test
    fun testTwoWordRepetitionLoopDetected() {
        val loopingText = "I think I think I think I think I think I think I think"
        assertTrue(RepetitionGuard.hasRepetition(loopingText))
        val rep = RepetitionGuard.findRepetition(loopingText)
        assertNotNull(rep)
        assertEquals("i think", rep)
    }

    @Test
    fun testPeriodicCharacterLoopDetected() {
        val repeatingStream = "I think I think I think I think I think I think I think I think I think I think I think I think I think I think I think I think "
        assertTrue(RepetitionGuard.hasPeriodicLoop(repeatingStream))
        assertTrue(RepetitionGuard.hasRepetition(repeatingStream))

        val trimmed = RepetitionGuard.trimRunaway(repeatingStream)
        assertTrue(trimmed.length < repeatingStream.length)
    }

    @Test
    fun testNormalSentenceDoesNotTrigger() {
        val normal = "I think the council of Amandas is a great project idea. Let's start with an outline of the requirements."
        assertFalse(RepetitionGuard.hasRepetition(normal))
        assertFalse(RepetitionGuard.hasPeriodicLoop(normal))
        assertNull(RepetitionGuard.findRepetition(normal))
    }
}
