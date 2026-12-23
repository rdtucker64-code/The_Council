package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class CombatEngineTest {

    @Test
    fun testDiceExpressionParsing() {
        val seed = Random(42)

        // "1d6+3 piercing"
        val res1 = CombatEngine.parseAndRollDamage("1d6+3 piercing", isCrit = false, random = seed)
        assertEquals(1, res1.diceRolls.size)
        assertEquals(3, res1.modifier)

        // "2d6 force damage"
        val res2 = CombatEngine.parseAndRollDamage("2d6 force damage", isCrit = false, random = seed)
        assertEquals(2, res2.diceRolls.size)
        assertEquals(0, res2.modifier)

        // "d8"
        val res3 = CombatEngine.parseAndRollDamage("d8", isCrit = false, random = seed)
        assertEquals(1, res3.diceRolls.size)
        assertEquals(0, res3.modifier)

        // "1d8 + 2 slashing"
        val res4 = CombatEngine.parseAndRollDamage("1d8 + 2 slashing", isCrit = false, random = seed)
        assertEquals(1, res4.diceRolls.size)
        assertEquals(2, res4.modifier)

        // "3" (bare number)
        val res5 = CombatEngine.parseAndRollDamage("3", isCrit = false, random = seed)
        assertEquals(0, res5.diceRolls.size)
        assertEquals(3, res5.total)

        // "garbage" -> fallback to 1d4
        val resBad = CombatEngine.parseAndRollDamage("garbage", isCrit = false, random = seed)
        assertEquals("1d4", resBad.rawExpr)
        assertEquals(1, resBad.diceRolls.size)
    }

    @Test
    fun testCritDoublesDiceCountNotBonus() {
        val seed = Random(42)

        // Normal "1d8+3" -> 1 die
        val normal = CombatEngine.parseAndRollDamage("1d8+3", isCrit = false, random = seed)
        assertEquals(1, normal.diceRolls.size)
        assertEquals(3, normal.modifier)

        // Crit "1d8+3" -> 2 dice, flat bonus +3 remains unchanged
        val crit = CombatEngine.parseAndRollDamage("1d8+3", isCrit = true, random = seed)
        assertEquals(2, crit.diceRolls.size)
        assertEquals(3, crit.modifier)
    }

    @Test
    fun testHitLogicNat20AndNat1() {
        // Nat 20 auto-hit even if total < AC
        val resNat20 = CombatEngine.resolveAttack(
            attackerName = "Hero",
            targetName = "Boss",
            attackBonus = -10,
            targetAc = 30,
            damageExpr = "1d6",
            targetHp = 20,
            targetHpMax = 20,
            mode = RollMode.NORMAL,
            random = object : Random() {
                override fun nextBits(bitCount: Int): Int = 0
                override fun nextInt(from: Int, until: Int): Int = 20
            }
        )
        assertTrue(resNat20.isHit)
        assertTrue(resNat20.isCrit)

        // Nat 1 auto-miss even if total >= AC
        val resNat1 = CombatEngine.resolveAttack(
            attackerName = "Hero",
            targetName = "Goblin",
            attackBonus = 50,
            targetAc = 10,
            damageExpr = "1d6",
            targetHp = 20,
            targetHpMax = 20,
            mode = RollMode.NORMAL,
            random = object : Random() {
                override fun nextBits(bitCount: Int): Int = 0
                override fun nextInt(from: Int, until: Int): Int = 1
            }
        )
        assertFalse(resNat1.isHit)
    }

    @Test
    fun testEnemyTableLookupAndNpcStatParsing() {
        // Default table stats
        val guardStats = CombatEngine.parseNpcStats("", "Guard")
        assertEquals(11, guardStats.hpMax)
        assertEquals(16, guardStats.ac)

        val thugStats = CombatEngine.parseNpcStats("", "Thug")
        assertEquals(32, thugStats.hpMax)
        assertEquals(11, thugStats.ac)

        // NPC stat line parsing
        val npcStats = CombatEngine.parseNpcStats("Level 1 commoner, HP 6, AC 10, club +2 (1d4+1)", "Villager")
        assertEquals(6, npcStats.hpMax)
        assertEquals(10, npcStats.ac)
        assertEquals(2, npcStats.attackBonus)
        assertEquals("1d4+1", npcStats.damageExpr)
    }

    @Test
    fun testDescriptorThresholds() {
        assertEquals("unhurt", CombatEngine.enemyDescriptor(20, 20))
        assertEquals("hurt", CombatEngine.enemyDescriptor(18, 20))
        assertEquals("bloodied", CombatEngine.enemyDescriptor(10, 20))
        assertEquals("nearly dead", CombatEngine.enemyDescriptor(4, 20))
        assertEquals("dead", CombatEngine.enemyDescriptor(0, 20))

        assertEquals("healthy", CombatEngine.playerDescriptor(20, 20))
        assertEquals("hurt", CombatEngine.playerDescriptor(18, 20))
        assertEquals("bloodied", CombatEngine.playerDescriptor(10, 20))
        assertEquals("unconscious", CombatEngine.playerDescriptor(0, 20))
    }

    @Test
    fun testDamageConsumesTempHpFirst() {
        val sheet = CharacterSheet(hpMax = 20, hp = 20, tempHp = 5)

        val after3 = sheet.withHpChange(-3)
        assertEquals(20, after3.hp)
        assertEquals(2, after3.tempHp)

        val after4 = after3.withHpChange(-4)
        assertEquals(18, after4.hp)
        assertEquals(0, after4.tempHp)
    }

    @Test
    fun testCombatEndsOnLastEnemyDeadAndPlayer0Hp() {
        val sheet = CharacterSheet(hpMax = 20, hp = 20)
        val enemy = Enemy("e1", "Goblin", "Goblin", hpMax = 1, hp = 1, ac = 10, attackBonus = 0, damageExpr = "1d4", x = 4, y = 5)
        val combat = CombatState(
            active = true,
            round = 1,
            enemies = listOf(enemy),
            turnOrder = listOf("player", "e1"),
            turnIndex = 0,
            playerInitiative = 15,
            playerX = 4,
            playerY = 4,
            grid = BattleGrid(10, 10)
        )
        val turn = TurnState(economy = TurnEconomy(movementLeft = 6, actionUsed = false, attacksLeft = 1))
        val playerAtk = Attack("Shortsword", 100, "1d6+10")

        val outcome = CombatTurns.playerAttack(
            combat = combat,
            turn = turn,
            sheet = sheet,
            attack = playerAtk,
            targetId = "e1",
            random = Random(42)
        )

        assertTrue(outcome.ok)
        assertTrue(outcome.combatOver)
        assertTrue(outcome.combat.enemies.all { it.isDown })
    }

    @Test
    fun testFleeCombatSuccess() {
        val sheet = CharacterSheet(
            name = "Ranger",
            level = 1,
            abilities = listOf(10, 16, 12, 10, 14, 10) // DEX +3
        )
        val enemy = Enemy(
            id = "e1",
            baseName = "Goblin",
            label = "Goblin",
            hpMax = 7,
            hp = 7,
            ac = 12,
            x = 5,
            y = 5
        )
        val combat = CombatState(
            active = true,
            round = 1,
            enemies = listOf(enemy),
            turnOrder = listOf("Ranger", "Goblin"),
            turnIndex = 0,
            playerInitiative = 15,
            playerX = 4,
            playerY = 4,
            grid = BattleGrid(10, 10)
        )
        val turn = TurnState(economy = TurnEconomy(actionUsed = false))

        // Fixed random returning 14 -> 14 + 1 = 15; + 3 DEX mod = 18 >= DC 12
        val fixedRandom = object : Random() {
            override fun nextBits(bitCount: Int): Int = 0
            override fun nextInt(until: Int): Int = 14
        }

        val outcome = CombatTurns.fleeCombat(combat, turn, sheet, fixedRandom)
        assertTrue("Combat round result should report fled = true", outcome.round.fled)
        assertTrue("Combat round result should report combatEnded = true", outcome.round.combatEnded)
        assertEquals("Updated combat state should be EMPTY", CombatState.EMPTY, outcome.round.updatedCombatState)
        assertTrue("Turn log should state successful flee", outcome.outcome.turn.log.any { it.contains("successfully flee") })
    }

    @Test
    fun testFleeCombatRequiresAction() {
        val sheet = CharacterSheet(name = "Fighter")
        val combat = CombatState(
            active = true,
            round = 1,
            enemies = emptyList(),
            turnOrder = emptyList(),
            turnIndex = 0,
            playerInitiative = null
        )
        val turn = TurnState(economy = TurnEconomy(actionUsed = true))

        val outcome = CombatTurns.fleeCombat(combat, turn, sheet)
        assertFalse("Cannot flee if action is already spent", outcome.round.fled)
        assertFalse("Combat should not end without action", outcome.round.combatEnded)
        assertTrue("Turn log should warn action needed", outcome.outcome.turn.log.any { it.contains("need an Action") })
    }

    @Test
    fun testFleeCombatFailureTriggersEnemyTurn() {
        val sheet = CharacterSheet(
            name = "Fighter",
            hp = 12,
            hpMax = 12,
            ac = 10,
            abilities = listOf(10, 10, 10, 10, 10, 10)
        )
        val enemy = Enemy(
            id = "e1",
            baseName = "Bandit",
            label = "Bandit",
            hpMax = 11,
            hp = 11,
            ac = 12,
            attackBonus = 20, // guarantee hit
            damageExpr = "4",
            x = 4,
            y = 5
        )
        val combat = CombatState(
            active = true,
            round = 1,
            enemies = listOf(enemy),
            turnOrder = listOf("Fighter", "Bandit"),
            turnIndex = 0,
            playerInitiative = 12,
            playerX = 4,
            playerY = 4,
            grid = BattleGrid(10, 10)
        )
        val turn = TurnState(economy = TurnEconomy(actionUsed = false))

        // First roll for flee -> 1 (fails DC 12), subsequent roll for enemy attack -> 19 (hits AC 10)
        var callCount = 0
        val fleeFailRandom = object : Random() {
            override fun nextBits(bitCount: Int): Int = 0
            override fun nextInt(until: Int): Int {
                callCount++
                return if (callCount == 1) 0 else 18
            }
            override fun nextInt(from: Int, until: Int): Int {
                callCount++
                return if (callCount == 1) from else (until - 2)
            }
        }

        val outcome = CombatTurns.fleeCombat(combat, turn, sheet, fleeFailRandom)
        assertFalse("Flee should fail on low roll", outcome.round.fled)
        assertFalse("Combat should remain active on failed flee", outcome.round.combatEnded)
        assertTrue("Log summary should state flee attempt failed", outcome.round.logSummary.contains("Failed to flee"))
        // Enemy should take turn and hit player
        assertTrue("Sheet HP should decrease from enemy attack", outcome.outcome.sheet.hp < 12)
    }

    @Test
    fun testFleeWithDisengageGrantsAdvantage() {
        val sheet = CharacterSheet(
            name = "Rogue",
            abilities = listOf(10, 14, 10, 10, 10, 10) // DEX +2
        )
        val enemy = Enemy(id = "e1", baseName = "Guard", label = "Guard", hpMax = 10, hp = 10, ac = 12, x = 1, y = 1)
        val combat = CombatState(
            active = true,
            round = 1,
            enemies = listOf(enemy),
            turnOrder = listOf("Rogue", "Guard"),
            turnIndex = 0,
            playerInitiative = 10,
            playerX = 1,
            playerY = 2
        )
        val turnWithDisengage = TurnState(economy = TurnEconomy(actionUsed = false, disengaged = true))

        var rollCounter = 0
        val sequenceRandom = object : Random() {
            override fun nextBits(bitCount: Int): Int = 0
            override fun nextInt(until: Int): Int {
                rollCounter++
                return if (rollCounter == 1) 2 else 17 // 3 then 18
            }
        }

        val outcome = CombatTurns.fleeCombat(combat, turnWithDisengage, sheet, sequenceRandom)
        // Disengage should pick the higher roll (18 + 2 = 20 vs DC 12)
        assertTrue(outcome.round.fled)
        assertEquals(2, rollCounter) // two dice were rolled
    }
}
