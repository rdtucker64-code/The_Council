package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class Phase3OneCombatSystemTest {

    @Test
    fun testCombatTurnsRoutingAndSingleRoundAdvance() {
        val sheet = CharacterSheet(
            name = "Hero",
            cls = "Fighter",
            level = 1,
            hp = 20,
            hpMax = 20,
            ac = 15,
            attacks = listOf(Attack("Longsword", 5, "1d8+3"))
        )

        val goblin = Enemy(
            id = "g1", baseName = "Goblin", label = "Goblin Scout",
            hpMax = 12, hp = 12, ac = 13, attackBonus = 4, damageExpr = "1d6+2",
            x = 1, y = 0
        )

        val initialCombat = CombatState(
            active = true,
            round = 1,
            enemies = listOf(goblin),
            turnOrder = listOf("player", "g1"),
            turnIndex = 0,
            playerInitiative = 18,
            playerX = 0,
            playerY = 0
        )

        val initialTurn = TurnState(
            economy = TurnEconomy(actionUsed = false, attacksLeft = 0)
        )

        val rng = Random(42)

        // Step 1: Player attack
        val attackOutcome = CombatTurns.playerAttack(
            combat = initialCombat,
            turn = initialTurn,
            sheet = sheet,
            attack = sheet.attacks[0],
            targetId = "g1",
            random = rng
        )

        assertTrue("Player attack adjacent to goblin must succeed", attackOutcome.ok)
        assertTrue("Action must be marked used", attackOutcome.turn.economy.actionUsed)
        assertEquals("Round remains 1 during player turn", 1, attackOutcome.combat.round)

        // Step 2: End player turn -> runs enemy turns in initiative order once
        val endTurnOutcome = CombatTurns.endTurn(
            combat = attackOutcome.combat,
            turn = attackOutcome.turn,
            sheet = attackOutcome.sheet,
            random = rng
        )

        assertEquals("Round counter must advance exactly once to round 2", 2, endTurnOutcome.outcome.combat.round)
        assertTrue("Turn economy resets for round 2", endTurnOutcome.outcome.turn.economy.canStartAction)
    }

    @Test
    fun testGridDistanceAndCoverEnforcement() {
        val sheet = CharacterSheet(
            name = "Archer",
            cls = "Ranger",
            level = 1,
            attacks = listOf(
                Attack("Shortsword", 4, "1d6+2"),
                Attack("Shortbow", 5, "1d6+2")
            )
        )

        val enemyDist4 = Enemy(
            id = "e1", baseName = "Orc", label = "Orc Brute",
            hpMax = 15, hp = 15, ac = 13, x = 4, y = 0
        )

        val combat = CombatState(
            active = true, round = 1, enemies = listOf(enemyDist4),
            turnOrder = listOf("player", "e1"), turnIndex = 0,
            playerInitiative = 15,
            playerX = 0, playerY = 0
        )

        val turn = TurnState()
        val rng = Random(42)

        // Attempting melee Shortsword against target 4 spaces away must fail
        val meleeOutcome = CombatTurns.playerAttack(
            combat, turn, sheet, sheet.attacks[0], targetId = "e1", random = rng
        )
        assertFalse("Melee attack at distance 4 spaces (20 ft) must fail", meleeOutcome.ok)
        assertTrue(meleeOutcome.message.contains("cannot reach"))

        // Ranged Shortbow against target 4 spaces away succeeds
        val rangedOutcome = CombatTurns.playerAttack(
            combat, turn, sheet, sheet.attacks[1], targetId = "e1", random = rng
        )
        assertTrue("Ranged attack at distance 4 spaces must succeed", rangedOutcome.ok)
    }
}
