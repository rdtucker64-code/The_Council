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
        val enemy = Enemy("e1", "Goblin", "Goblin", hpMax = 1, hp = 1, ac = 10, attackBonus = 0, damageExpr = "1d4")
        val combat = CombatState(active = true, round = 1, enemies = listOf(enemy), turnOrder = emptyList(), turnIndex = 0, playerInitiative = null)

        val playerAtk = Attack("Shortsword", 100, "1d6+10")

        val roundRes = CombatEngine.processCombatRound(
            currentState = combat,
            playerSheet = sheet,
            playerAttack = playerAtk,
            targetEnemyId = "e1",
            random = Random(42)
        )

        assertTrue(roundRes.combatEnded)
        assertTrue(roundRes.victory)
        assertFalse(roundRes.updatedCombatState.active)
    }
}
