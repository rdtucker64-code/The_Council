package com.dmgallery.campfire

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HelperClassesTest {

    @Test
    fun testClueDirectorPacingAndPityRule() {
        val clueDirector = ClueDirector(pityThreshold = 4)
        val clues = listOf(
            TrackedClue("C1", "Bloodstain on floor", "P1", "search", "SEC1", false),
            TrackedClue("C2", "Hidden diary", "P1", "search", "SEC2", false)
        )

        // Turn 1: Cooldown check (turnsSinceLastReveal = 0) should deny reveal
        val eval1 = clueDirector.evaluateClueReveal(
            clues = clues,
            currentLocationId = "P1",
            currentLocationName = "Hall",
            presentNpcIds = emptyList(),
            presentNpcNames = emptyList(),
            visitedLocationTurnCount = 2,
            turnsSinceLastReveal = 0,
            isSearchOrTalkSuccess = true
        )
        assertNull("Reveal should be denied during cooldown", eval1.eligibleClue)

        // Turn 2: Cooldown satisfied (turnsSinceLastReveal = 2), search success reveals clue
        val eval2 = clueDirector.evaluateClueReveal(
            clues = clues,
            currentLocationId = "P1",
            currentLocationName = "Hall",
            presentNpcIds = emptyList(),
            presentNpcNames = emptyList(),
            visitedLocationTurnCount = 2,
            turnsSinceLastReveal = 2,
            isSearchOrTalkSuccess = true
        )
        assertNotNull("Search success after cooldown should reveal clue", eval2.eligibleClue)
        assertEquals("C1", eval2.eligibleClue?.title)
        assertFalse(eval2.isPityTriggered)

        // Turn 3: Pity rule check after 4 turns without reveal
        val evalPity = clueDirector.evaluateClueReveal(
            clues = clues,
            currentLocationId = "P1",
            currentLocationName = "Hall",
            presentNpcIds = emptyList(),
            presentNpcNames = emptyList(),
            visitedLocationTurnCount = 5,
            turnsSinceLastReveal = 3,
            isSearchOrTalkSuccess = false,
            turnsWithoutRevealInLocation = 4
        )
        assertNotNull("Pity rule should reveal clue after N turns", evalPity.eligibleClue)
        assertTrue("Pity rule should set isPityTriggered = true", evalPity.isPityTriggered)
    }

    @Test
    fun testAppOptionGeneratorGatingAndRepetition() {
        val exits = listOf("P2" to "Library", "P3" to "Garden")
        val npcs = listOf("N2" to "Butler Vance")

        // Case A: No POIs and no eligible clues -> NO search roll should be offered
        val optionsNoSearch = AppOptionGenerator.generateOptions(
            currentLocationExits = exits,
            unexaminedPois = emptyList(),
            presentNpcs = npcs,
            currentQuestStepGoal = "Find the missing key",
            hasEligibleClueHere = false
        )

        assertEquals(3, optionsNoSearch.size)
        assertFalse(
            "Option list must NOT contain search roll when no POI or eligible clue exists",
            optionsNoSearch.any { it.action is AppOptionAction.Examine || (it.action is AppOptionAction.SkillCheck && (it.action as AppOptionAction.SkillCheck).intent == "search_area") }
        )

        // Case B: Has eligible clue -> Search option IS offered
        val optionsWithClue = AppOptionGenerator.generateOptions(
            currentLocationExits = exits,
            unexaminedPois = listOf("Desk Drawer"),
            presentNpcs = npcs,
            currentQuestStepGoal = "Find the missing key",
            hasEligibleClueHere = true
        )

        assertEquals(3, optionsWithClue.size)
        assertTrue(
            "Option list MUST offer search option when POI/clue exists",
            optionsWithClue.any { it.action is AppOptionAction.Examine }
        )

        // Case C: Avoid repeating previous options
        val prevOptions = optionsWithClue
        val newOptions = AppOptionGenerator.generateOptions(
            currentLocationExits = exits,
            unexaminedPois = listOf("Desk Drawer"),
            presentNpcs = npcs,
            currentQuestStepGoal = "Find the missing key",
            hasEligibleClueHere = true,
            previousTurnOptions = prevOptions
        )

        assertEquals(3, newOptions.size)
        for (newOpt in newOptions) {
            assertFalse(
                "New option text '${newOpt.text}' should not repeat previous turn option",
                prevOptions.any { it.text.equals(newOpt.text, ignoreCase = true) }
            )
        }
    }

    @Test
    fun testActionClassifierRules() = runBlocking {
        val classifier = ActionClassifier()
        val exits = listOf("P2" to "Courtyard")
        val npcs = listOf("N1" to "Guard Captain")

        // 1. Attack action
        val attackRes = classifier.classify("Attack the Guard Captain with sword", exits, npcs, emptyList())
        assertTrue("Should detect attack intent", attackRes.isAttackIntent)
        assertTrue("Attack requires a roll", attackRes.requiresRoll)

        // 2. Movement action
        val moveRes = classifier.classify("Head to the Courtyard", exits, npcs, emptyList())
        assertTrue("Should detect movement intent", moveRes.isMovementIntent)
        assertFalse("Simple movement does not require a roll", moveRes.requiresRoll)
        assertEquals("P2", moveRes.targetId)

        // 3. Skill check action
        val skillRes = classifier.classify("Lockpick the chest carefully", exits, npcs, emptyList())
        assertTrue("Lockpick action requires roll", skillRes.requiresRoll)
        assertEquals("Sleight of Hand", skillRes.skill)
        assertEquals(Difficulty.HARD, skillRes.difficulty)
    }

    @Test
    fun testBeatTextCleanerFormatting() {
        val dirty1 = "the....whispers....they're coming..for...us."
        val clean1 = BeatTextCleaner.clean(dirty1)
        assertEquals("the. whispers. they're coming. for. us.", clean1)

        val dirty2 = "w-we must t-talk immediately!!"
        val clean2 = BeatTextCleaner.clean(dirty2)
        assertEquals("we must talk immediately!", clean2)

        val dirty3 = "The guard nodded. \"Follow me.\" Then he walked away into the darkness"
        val clean3 = BeatTextCleaner.clean(dirty3)
        assertEquals("The guard nodded. \"Follow me.\"", clean3)
    }
}
