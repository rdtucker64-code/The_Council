package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class BattleMapTest {

    @Test
    fun `scene-based ASCII map generates valid grid with clear player spawn`() {
        val tavernGrid = BattleMap.generateForScene("The Rusty Anchor Tavern", "Tables and chairs are overturned in a bar brawl.")
        assertEquals(BattleMap.DEFAULT_WIDTH, tavernGrid.width)
        assertEquals(BattleMap.DEFAULT_HEIGHT, tavernGrid.height)
        assertTrue(tavernGrid.isPassable(BattleMap.DEFAULT_PLAYER_X, BattleMap.DEFAULT_PLAYER_Y))
        // Indoor tavern has walls (#) and cover/tables (=)
        val allChars = tavernGrid.rows.joinToString("")
        assertTrue(allChars.contains(TileType.WALL.glyph))
        assertTrue(allChars.contains(TileType.COVER.glyph))
    }

    @Test
    fun `distance-based attacks show melee at distance 1 and ranged at distance gt 2`() {
        val sheet = CharacterSheet(
            name = "Aelar",
            cls = "Ranger",
            level = 2,
            abilities = listOf(14, 16, 12, 10, 14, 10),
            attacks = listOf(Attack("Longsword", 4, "1d8+2 slashing")),
            inventory = listOf(
                ItemEntry("Shortbow", 1),
                ItemEntry("Potion of Healing", 2)
            ),
            spells = listOf(
                SpellEntry("Shocking Grasp", 0),
                SpellEntry("Fire Bolt", 0),
                SpellEntry("Burning Hands", 1)
            )
        )

        // Adjacent (distance == 1): should show Longsword + Unarmed Strike, NOT Shortbow
        val adjAttacks = DndRules.resolvePlayerAttacksForDistance(sheet, distanceSpaces = 1)
        val adjNames = adjAttacks.map { it.name }
        assertTrue("Expected Longsword at distance 1", adjNames.contains("Longsword"))
        assertTrue("Expected Unarmed Strike at distance 1", adjNames.contains("Unarmed Strike"))
        assertFalse("Shortbow should not be offered as melee at distance 1", adjNames.contains("Shortbow"))

        // More than 2 spaces away (distance == 4): should show Shortbow from inventory, NOT Longsword or Unarmed Strike
        val rangedAttacks = DndRules.resolvePlayerAttacksForDistance(sheet, distanceSpaces = 4)
        val rangedNames = rangedAttacks.map { it.name }
        assertTrue("Expected Shortbow from inventory at distance 4", rangedNames.contains("Shortbow"))
        assertFalse("Longsword cannot reach distance 4", rangedNames.contains("Longsword"))
        assertFalse("Unarmed Strike cannot reach distance 4", rangedNames.contains("Unarmed Strike"))

        // Spells at distance 1 vs distance 4
        val adjSpells = DndRules.spellsForEnemyAtDistance(sheet, distanceSpaces = 1).map { it.name }
        assertTrue("Shocking Grasp is a melee spell valid at distance 1", adjSpells.contains("Shocking Grasp"))

        val rangedSpells = DndRules.spellsForEnemyAtDistance(sheet, distanceSpaces = 4).map { it.name }
        assertTrue("Fire Bolt is a ranged spell valid at distance 4", rangedSpells.contains("Fire Bolt"))
        assertFalse("Shocking Grasp cannot reach distance 4", rangedSpells.contains("Shocking Grasp"))

        // AoE spells on open ground
        val aoeGround = DndRules.aoeSpellsForGround(sheet, distanceSpaces = 2).map { it.name }
        assertTrue("Burning Hands is an AoE spell castable on ground", aoeGround.contains("Burning Hands"))
    }

    @Test
    fun `enemy LLM decision sanitizer rejects hallucinated weapons and illegal actions`() {
        val zombie = Enemy(
            id = "z1",
            baseName = "Zombie",
            label = "Zombie",
            hpMax = 22,
            hp = 22,
            ac = 8,
            attackName = "Slam",
            attackBonus = 3,
            damageExpr = "1d6+1 bludgeoning",
            x = 4,
            y = 2,
            rangedAttackName = "", // Zombie has NO ranged attack
            rangedRangeSpaces = 0,
            speedSpaces = 4,
            bonusActionName = ""   // Zombie has NO bonus action
        )
        val combat = CombatState(
            active = true,
            round = 1,
            enemies = listOf(zombie),
            turnOrder = listOf("player", "z1"),
            turnIndex = 0,
            playerInitiative = 15,
            playerX = 4,
            playerY = 7
        )

        // LLM attempts to hallucinate a ranged crossbow attack and a nimble escape bonus action for a Zombie
        val fakeLlmOutput = "ENEMY: z1 | MOVE: (4, 6) | ACTION: RANGED_HEAVY_CROSSBOW | BONUS: HIDE"
        val decisions = BattleMap.parseAndValidateEnemyDecisions(fakeLlmOutput, combat)
        val zDecision = decisions["z1"]!!

        assertEquals("Zombie has no ranged weapon, so RANGED must be sanitized to MELEE", "MELEE", zDecision.action)
        assertEquals("Zombie has no bonus action, so HIDE must be sanitized to NONE", "NONE", zDecision.bonusAction)
    }

    @Test
    fun `player turn auto-ends only after movement, action, and bonus action are all used`() {
        val sheet = CharacterSheet(
            name = "Bryn",
            cls = "Fighter",
            level = 2,
            speed = 30, // 6 spaces
            hp = 20,
            hpMax = 20,
            attacks = listOf(Attack("Longsword", 5, "1d8+3 slashing"))
        )
        val goblin = Enemy(
            id = "g1",
            baseName = "Goblin",
            label = "Goblin",
            hpMax = 25,
            hp = 25,
            ac = 12,
            attackName = "Scimitar",
            attackBonus = 4,
            damageExpr = "1d6+2 slashing",
            x = 4,
            y = 1
        )
        val openGrid = BattleGrid(9, 9, "Clearing", List(9) { ".".repeat(9) })
        val initialCombat = CombatState(
            active = true,
            round = 1,
            enemies = listOf(goblin),
            turnOrder = listOf("player", "g1"),
            turnIndex = 0,
            playerInitiative = 18,
            playerX = 4,
            playerY = 7,
            grid = openGrid
        )

        val started = CombatTurns.startPlayerTurn(initialCombat, TurnState(), sheet)
        assertEquals(6, started.turn.economy.movementLeft)
        assertFalse(started.shouldAutoEndTurn)

        // 1. Spend all 6 spaces of movement to (4, 1)'s adjacent square (4, 2) -> distance 5, then 1 step to (3, 2) -> total 6 spaces
        val moved1 = CombatTurns.movePlayer(started.combat, started.turn, started.sheet, 4, 2, Random(1))
        assertTrue(moved1.ok)
        assertEquals(1, moved1.turn.economy.movementLeft)
        assertFalse(moved1.shouldAutoEndTurn)

        val moved2 = CombatTurns.movePlayer(moved1.combat, moved1.turn, moved1.sheet, 3, 2, Random(1))
        assertTrue(moved2.ok)
        assertEquals(0, moved2.turn.economy.movementLeft)
        assertFalse("Action and Bonus Action still available", moved2.shouldAutoEndTurn)

        // 2. Spend Action to melee attack adjacent Goblin at (4, 1) from (3, 2) (Chebyshev distance == 1)
        val attacked = CombatTurns.playerAttack(
            moved2.combat, moved2.turn, moved2.sheet,
            Attack("Longsword", 5, "1d8+3 slashing"), "g1", RollMode.NORMAL, Random(1)
        )
        assertTrue(attacked.ok)
        assertFalse("Bonus Action still unused", attacked.shouldAutoEndTurn)

        // 3. Spend Bonus Action (Second Wind) -> now Movement == 0, Action used, Bonus Action used!
        val bonusUsed = CombatTurns.useFeature(attacked.combat, attacked.turn, attacked.sheet, "Second Wind", random = Random(1))
        assertTrue(bonusUsed.ok)
        assertTrue("Turn should auto-end once Movement, Action, and Bonus Action are all spent", bonusUsed.shouldAutoEndTurn)
    }
}
