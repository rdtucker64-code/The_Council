package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class DndRollSystemTest {

    @Test
    fun testHardOptionUsesHardDc() {
        val resolved = ResolvedRoll("Athletics", 2, RollSource.SKILL_ABILITY)
        val hardRoll = RollEngine.roll(resolved, Difficulty.HARD, RollMode.NORMAL, Random(42))

        assertEquals(Difficulty.HARD, hardRoll.difficulty)
        assertEquals(16, hardRoll.dc) // Difficulty.HARD.dc() == 16
        assertEquals(Difficulty.HARD.dc(), hardRoll.dc)
    }

    @Test
    fun testDmMessageContainsAttemptedActionAndNoDigits() {
        val resolved = ResolvedRoll("Athletics", 2, RollSource.SKILL_ABILITY)
        val rollResult = RollEngine.roll(resolved, Difficulty.HARD, RollMode.NORMAL, Random(100))
        val dmMsg = RollEngine.dmMessage(rollResult, actionContext = "force the door")

        assertTrue(dmMsg.startsWith("[ROLL] Athletics, attempting \"force the door\": "))
        assertTrue(dmMsg.contains("force the door"))

        val digits = dmMsg.filter { it.isDigit() }
        assertEquals("", digits)
    }

    @Test
    fun testTargetResolutionFuzzyMatchPatMcTavish() {
        val playerText = "I attack pat"
        val presentList = "Fionn O'Malley, Pat McTavish"
        val noteTitles = listOf("Fionn O'Malley", "Pat McTavish")

        val targetName = AttackDetector.findTargetNpcName(playerText, presentList, noteTitles)
        assertEquals("Pat McTavish", targetName)
    }

    @Test
    fun testNamedNpcSingleCountInEncounter() {
        val encounterPairs = listOf("Pat McTavish" to 2)
        val namedList = listOf("Pat McTavish")

        val combat = CombatEngine.startOrUpdateCombat(CombatState.EMPTY, encounterPairs, namedNpcList = namedList)
        assertEquals(1, combat.enemies.size)
        assertEquals("Pat McTavish", combat.enemies[0].label)
    }

    @Test
    fun testGenericCreatureMultipleCountInEncounter() {
        val encounterPairs = listOf("Goblin" to 2)
        val combat = CombatEngine.startOrUpdateCombat(CombatState.EMPTY, encounterPairs)
        assertEquals(2, combat.enemies.size)
        assertEquals("Goblin 1", combat.enemies[0].label)
        assertEquals("Goblin 2", combat.enemies[1].label)
    }

    @Test
    fun testActiveCombatEncounterTagDoesNotResetHpOrRound() {
        val initialEnemy = Enemy(
            id = "e1",
            baseName = "Goblin",
            label = "Goblin 1",
            hpMax = 15,
            hp = 5,
            ac = 12,
            attackName = "Attack",
            attackBonus = 3,
            damageExpr = "1d6+1",
            initMod = 1,
            initiative = 15
        )
        val activeCombat = CombatState(
            active = true,
            round = 3,
            enemies = listOf(initialEnemy),
            turnOrder = listOf("player", "e1"),
            turnIndex = 1,
            playerInitiative = 18
        )

        val encounterPairs = listOf("Goblin" to 2)
        val updatedCombat = CombatEngine.startOrUpdateCombat(activeCombat, encounterPairs)

        assertTrue(updatedCombat.active)
        assertEquals(3, updatedCombat.round)
        assertEquals(1, updatedCombat.enemies.size)

        val goblin1 = updatedCombat.enemies.first { it.id == "e1" }
        assertEquals(5, goblin1.hp)
    }

    @Test
    fun testLongTextOverlapCheck() {
        val text1 = "The rain falls heavily against the stone walls of the tavern as the guard steps forward slowly."
        val text2 = "The rain falls heavily against the stone walls of the tavern as the guard steps forward slowly and looks around."

        assertTrue(RepetitionGuard.hasLongTextOverlap(text2, listOf(text1), minOverlapLen = 80))

        val text3 = "A completely different scenario takes place in the bright forest where birds are singing cheerfully."
        assertFalse(RepetitionGuard.hasLongTextOverlap(text3, listOf(text1), minOverlapLen = 80))
    }

    @Test
    fun testAliasAndPrefixMatching() {
        assertEquals("Sleight of Hand", SkillResolver.resolve("Lockpick"))
        assertEquals("Sleight of Hand", SkillResolver.resolve("pick lock"))
        assertEquals("Sleight of Hand", SkillResolver.resolve("thieves tools"))

        assertEquals("Athletics", SkillResolver.resolve("Athlet"))
        assertEquals("Athletics", SkillResolver.resolve("climb"))
        assertEquals("Athletics", SkillResolver.resolve("shove"))

        assertEquals("Stealth", SkillResolver.resolve("Sneak"))
        assertEquals("Persuasion", SkillResolver.resolve("persuade"))
        assertEquals("Deception", SkillResolver.resolve("bluff"))
        assertEquals("Intimidation", SkillResolver.resolve("threaten"))
        assertEquals("Intimidation", SkillResolver.resolve("Intimperson"))
        assertEquals("Perception", SkillResolver.resolve("notice"))
        assertEquals("Acrobatics", SkillResolver.resolve("tumble"))
    }

    @Test
    fun testOptionsRepeatDetection() {
        val prevOpts = listOf(
            DmOption("Sneak past the guard", "Stealth", Difficulty.MEDIUM),
            DmOption("Climb the wall", "Athletics", Difficulty.HARD),
            DmOption("Wait in shadows", null, null)
        )

        val currOptsMatch = listOf(
            DmOption("Sneak past the guard", "Stealth", Difficulty.MEDIUM),
            DmOption("Climb the wall", "Athletics", Difficulty.HARD),
            DmOption("Charge the gate", null, null)
        )
        assertTrue(DmOptionMatcher.isRepeated(currOptsMatch, prevOpts))

        val currOptsDifferent = listOf(
            DmOption("Sneak past the guard", "Stealth", Difficulty.MEDIUM),
            DmOption("Bribe the guard", "Persuasion", Difficulty.EASY),
            DmOption("Create a distraction", "Deception", Difficulty.MEDIUM)
        )
        assertFalse(DmOptionMatcher.isRepeated(currOptsDifferent, prevOpts))
    }

    @Test
    fun testAttackIntentDetection() {
        assertTrue(AttackDetector.isAttackIntent("I attack the guard"))
        assertTrue(AttackDetector.isAttackIntent("I shoot at the goblin"))
        assertTrue(AttackDetector.isAttackIntent("I slash with my dagger"))
        assertTrue(AttackDetector.isAttackIntent("I strike him with my sword"))

        assertFalse(AttackDetector.isAttackIntent("I draw my revolver on him"))
        assertFalse(AttackDetector.isAttackIntent("I threaten the innkeeper"))
        assertFalse(AttackDetector.isAttackIntent("I talk to the guard"))
        assertFalse(AttackDetector.isAttackIntent("I look around the room"))
    }
}
