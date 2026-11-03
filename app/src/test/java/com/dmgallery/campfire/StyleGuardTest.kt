package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test

class StyleGuardTest {

    @Test
    fun testBannedPatternsFlag() {
        // Contrast construction: "not <words>, but"
        val res1 = StyleGuard.check("She looked at him, not in anger, but in respect.")
        assertTrue(res1.hits.any { it.category.contains("Contrast") })

        // Contrast construction: "not to ..., but to ..."
        val res2 = StyleGuard.check("She sought not to fight, but to negotiate.")
        assertTrue(res2.hits.any { it.category.contains("Contrast") })

        // Stammering dialogue
        val res3 = StyleGuard.check("\"They... they're coming!\" he gasped.")
        assertTrue(res3.hits.any { it.category.contains("Stammering") })

        // Banned phrases
        val res4 = StyleGuard.check("It was a look of pure terror on her face.")
        assertTrue(res4.hits.any { it.matchedText.contains("a look of pure", ignoreCase = true) })

        val res5 = StyleGuard.check("The room was devoid of furniture.")
        assertTrue(res5.hits.any { it.matchedText.contains("devoid of", ignoreCase = true) })

        val res6 = StyleGuard.check("He almost reached the ledge.")
        assertTrue(res6.hits.any { it.matchedText.contains("almost", ignoreCase = true) })

        val res7 = StyleGuard.check("It seems to be an ancient lock.")
        assertTrue(res7.hits.any { it.matchedText.contains("seems to", ignoreCase = true) })

        val res8 = StyleGuard.check("A sound like thunder echoed through the hallway.")
        assertTrue(res8.hits.any { it.matchedText.contains("a sound like", ignoreCase = true) })

        // Multiple similes
        val res9 = StyleGuard.check("He moved like a shadow and fought as if possessed.")
        assertTrue(res9.hits.any { it.category.contains("Multiple similes") })
    }

    @Test
    fun testOrdinaryProseWithSingleNotDoesNotFlag() {
        val res1 = StyleGuard.check("The room is not dark, and the door is unlocked.")
        assertEquals(0, res1.hitCount)

        val res2 = StyleGuard.check("I do not know where the captain went.")
        assertEquals(0, res2.hitCount)

        val res3 = StyleGuard.check("The guard did not move from his post.")
        assertEquals(0, res3.hitCount)
    }

    @Test
    fun testStutteringDialogueFlags() {
        val res = StyleGuard.check("\"you... you can't do this!\" he stammered.")
        assertTrue(res.hits.any { it.category.contains("Stammering") })
    }

    @Test
    fun testRetryChoosesLowerHitText() {
        val originalReply = "She looked at him, not in anger, but in respect. It was a look of pure gratitude."
        val originalCheck = StyleGuard.check(originalReply)
        assertTrue(originalCheck.hitCount >= 2)

        val retryReply = "She nodded once and stepped aside to let you pass."
        val retryCheck = StyleGuard.check(retryReply)
        assertEquals(0, retryCheck.hitCount)

        val chosenReply = if (retryCheck.hitCount < originalCheck.hitCount) retryReply else originalReply
        assertEquals(retryReply, chosenReply)
    }

    @Test
    fun test20TurnSimulationStyleGuardTripsBeforeAndAfter() {
        val sampleRepliesBefore = listOf(
            "The guard glares at you, not in anger, but in quiet suspicion. It is a look of pure disdain.",
            "You step into the tavern. It seems to be empty, almost devoid of life.",
            "\"I... I don't know anything!\" he stammers, not to deceive, but to protect himself.",
            "The door creaks open with a sound like grinding stone.",
            "You draw your weapon. The goblin moves like a shadow and strikes as if possessed.",
            "The room is quiet and well lit.",
            "The merchant nods. \"That will be five gold pieces.\"",
            "You open the chest and find 20 gold pieces.",
            "The rain falls heavily against the stone walls.",
            "You step past the threshold into the dark corridor.",
            "The innkeeper serves you a hot bowl of stew.",
            "You examine the lock carefully.",
            "The guard steps aside and lets you enter.",
            "You hear voices echoing from the cavern below.",
            "The ancient altar is covered in dust.",
            "You climb the ladder to the roof.",
            "The goblin scout runs into the forest.",
            "You search the desk and find a folded letter.",
            "The horse stands quietly near the trough.",
            "You rest by the campfire until morning."
        )

        var tripsBefore = 0
        for (reply in sampleRepliesBefore) {
            if (StyleGuard.check(reply).isFlagged) {
                tripsBefore++
            }
        }

        assertEquals(3, tripsBefore)

        val sampleRepliesAfter = listOf(
            "The guard glares at you and draws his sword. \"State your business.\"",
            "You step into the quiet, dusty tavern. The bartender wipes the counter.",
            "\"I don't know anything!\" the man says, stepping back.",
            "The door creaks open on rusty iron hinges.",
            "You draw your weapon. The goblin strikes quickly with his dagger.",
            "The room is quiet and well lit.",
            "The merchant nods. \"That will be five gold pieces.\"",
            "You open the chest and find 20 gold pieces.",
            "The rain falls heavily against the stone walls.",
            "You step past the threshold into the dark corridor.",
            "The innkeeper serves you a hot bowl of stew.",
            "You examine the lock carefully.",
            "The guard steps aside and lets you enter.",
            "You hear voices echoing from the cavern below.",
            "The ancient altar is covered in dust.",
            "You climb the ladder to the roof.",
            "The goblin scout runs into the forest.",
            "You search the desk and find a folded letter.",
            "The horse stands quietly near the trough.",
            "You rest by the campfire until morning."
        )

        var tripsAfter = 0
        for (reply in sampleRepliesAfter) {
            if (StyleGuard.check(reply).isFlagged) {
                tripsAfter++
            }
        }

        assertEquals(0, tripsAfter)
    }
}
