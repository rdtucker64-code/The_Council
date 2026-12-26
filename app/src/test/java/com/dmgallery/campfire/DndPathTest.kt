package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test

class DndPathTest {

    @Test
    fun testHistoryStripping() {
        val msg1 = MessageEntity("1", "chat1", false, "The tavern is quiet.\n1. [Stealth, Easy] Creep out.\n2. [ENCOUNTER: Goblin x1]", "stats", 100)
        val msg2 = MessageEntity("2", "chat1", true, "I creep out.", "stats", 101)
        val msg3 = MessageEntity("3", "chat1", false, "You step into the hallway.\n1. Look around.", "stats", 102)

        val prepared = DmHistoryStripper.prepareHistory(listOf(msg1, msg2, msg3), forSummarizer = false)

        assertEquals(3, prepared.size)
        // Older DM turn msg1 should have options and tags stripped
        assertEquals("The tavern is quiet.", prepared[0].text)
        assertEquals("I creep out.", prepared[1].text)
        // Unanswered latest DM turn msg3 keeps options
        assertEquals("You step into the hallway.\n1. Look around.", prepared[2].text)

        // For summarizer, all DM turns are stripped
        val forSummary = DmHistoryStripper.prepareHistory(listOf(msg1, msg2, msg3), forSummarizer = true)
        assertEquals("You step into the hallway.", forSummary[2].text)

        // [REINFORCEMENTS: ...] tags are also stripped from older DM turns
        val reinfMsg = MessageEntity("4", "chat1", false, "Footsteps thunder down the hall.\n[REINFORCEMENTS: Bandit x2]", "stats", 103)
        val playerFollow = MessageEntity("5", "chat1", true, "I raise my shield.", "stats", 104)
        val reinfPrepared = DmHistoryStripper.prepareHistory(listOf(reinfMsg, playerFollow), forSummarizer = false)
        assertEquals("Footsteps thunder down the hall.", reinfPrepared[0].text)
    }

    @Test
    fun testHistoryTruncationLast3DmRepliesFull() {
        val msgs = mutableListOf<MessageEntity>()
        // Create 4 DM turns with 4 sentences each, interspersed with player turns
        val dmLongText = "Sentence one is here. Sentence two is here. Sentence three is here. Sentence four is here."

        msgs.add(MessageEntity("dm1", "chat1", false, dmLongText, "", 100))
        msgs.add(MessageEntity("p1", "chat1", true, "I move forward.", "", 101))
        msgs.add(MessageEntity("dm2", "chat1", false, dmLongText, "", 102))
        msgs.add(MessageEntity("p2", "chat1", true, "I look around.", "", 103))
        msgs.add(MessageEntity("dm3", "chat1", false, dmLongText, "", 104))
        msgs.add(MessageEntity("p3", "chat1", true, "I open the chest.", "", 105))
        msgs.add(MessageEntity("dm4", "chat1", false, dmLongText, "", 106))
        msgs.add(MessageEntity("p4", "chat1", true, "I inspect the loot.", "", 107))

        val prepared = DmHistoryStripper.prepareHistory(msgs, forSummarizer = false)

        // dm1 is older than the last 3 DM replies (which are dm2, dm3, dm4), so dm1 is cut to 2 sentences
        assertEquals("Sentence one is here. Sentence two is here.", prepared[0].text)
        // dm2, dm3, dm4 are within the last 3 DM replies, so they remain in full
        assertEquals(dmLongText, prepared[2].text)
        assertEquals(dmLongText, prepared[4].text)
        assertEquals(dmLongText, prepared[6].text)
        // All player turns are kept in full
        assertEquals("I move forward.", prepared[1].text)
        assertEquals("I look around.", prepared[3].text)
        assertEquals("I open the chest.", prepared[5].text)
        assertEquals("I inspect the loot.", prepared[7].text)
    }

    @Test
    fun testRepetitionDetectorSingleWord() {
        assertTrue(RepetitionGuard.hasRepetition("the the the the"))
        assertFalse(RepetitionGuard.hasRepetition("he he laughed quietly at the joke"))
    }

    @Test
    fun testRepetitionDetectorPhrase() {
        assertTrue(RepetitionGuard.hasRepetition("into the cave into the cave into the cave"))
        assertFalse(RepetitionGuard.hasRepetition("into the cave and then out of the cave"))
    }

    @Test
    fun testTrimmingToLastSentence() {
        val text = "You see a dragon. It breathes fire. The flames engulf the room and the"
        val trimmed = RepetitionGuard.trimToLastSentence(text)
        assertEquals("You see a dragon. It breathes fire.", trimmed)
    }

    @Test
    fun testNearIdenticalCheck() {
        val reply1 = "You step into the tavern and look around. The bartender glances up from wiping the counter."
        val reply2 = "You step into the tavern and look around. The bartender glances up from wiping the counter."
        assertTrue(RepetitionGuard.isNearIdentical(reply1, reply2))
    }

    @Test
    fun test20TurnSimulationGuardTrips() {
        val turns = mutableListOf<String>()
        var guardTrips = 0

        for (i in 1..20) {
            val replyText = when (i) {
                16 -> "into the cave into the cave into the cave and deeper inside"
                17 -> "The rain falls heavily against the stone walls of the ancient tavern as the guard steps forward slowly."
                18 -> "The rain falls heavily against the stone walls of the ancient tavern as the guard steps forward slowly and looks at you."
                else -> "Unique turn $i: The party explores area $i and encounters interesting challenges."
            }

            val hasRep = RepetitionGuard.hasRepetition(replyText)
            val prevDm = turns.lastOrNull().orEmpty()
            val isNearIdent = RepetitionGuard.isNearIdentical(replyText, prevDm)
            val hasOverlap = RepetitionGuard.hasLongTextOverlap(replyText, turns, 80)

            if (hasRep || isNearIdent || hasOverlap) {
                guardTrips++
                turns.add("Fixed turn $i: The party carefully proceeds into section $i.")
            } else {
                turns.add(replyText)
            }
        }

        // Over 20 turns, turns 16 (phrase repetition) and 18 (long text overlap with turn 17) trip the guard = 2 trips.
        assertEquals(2, guardTrips)
    }
}
