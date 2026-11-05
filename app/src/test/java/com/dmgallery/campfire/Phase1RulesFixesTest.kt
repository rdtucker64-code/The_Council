package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class Phase1RulesFixesTest {

    // -------------------------------------------------------------------------
    // Phase 1a: Nat 20 / Nat 1 / Crit consistency
    // -------------------------------------------------------------------------
    @Test
    fun testPhase1aNat20Nat1Consistency() {
        // Nat 20 with small modifier vs high DC (20 + 0 = 20 vs DC 25)
        val evalNat20 = RollEngine.evaluateRoll(kept = 20, total = 20, dc = 25)
        assertTrue("Nat 20 must be auto-success even if total < DC", evalNat20.success)
        assertEquals(Degree.CRITICAL_SUCCESS, evalNat20.degree)
        assertEquals(RollOutcomeTier.CRIT_SUCCESS, evalNat20.tier)

        // Nat 1 with high modifier vs low DC (1 + 15 = 16 vs DC 10)
        val evalNat1 = RollEngine.evaluateRoll(kept = 1, total = 16, dc = 10)
        assertFalse("Nat 1 must be auto-failure even if total >= DC", evalNat1.success)
        assertEquals(Degree.CRITICAL_FAIL, evalNat1.degree)
        assertEquals(RollOutcomeTier.NAT_1, evalNat1.tier)

        // Clear Success: total - DC >= 5 (kept 15, total 20, dc 15)
        val evalClear = RollEngine.evaluateRoll(kept = 15, total = 20, dc = 15)
        assertTrue(evalClear.success)
        assertEquals(Degree.SUCCESS_CLEAR, evalClear.degree)
        assertEquals(RollOutcomeTier.SUCCESS, evalClear.tier)

        // Near Miss: missed by 1..3 (kept 10, total 13, dc 15 -> missed by 2)
        val evalNearMiss = RollEngine.evaluateRoll(kept = 10, total = 13, dc = 15)
        assertFalse(evalNearMiss.success)
        assertEquals(Degree.FAIL, evalNearMiss.degree)
        assertEquals(RollOutcomeTier.NEAR_MISS, evalNearMiss.tier)

        // Plain Failure: missed by >= 5 (kept 5, total 8, dc 15)
        val evalFail = RollEngine.evaluateRoll(kept = 5, total = 8, dc = 15)
        assertFalse(evalFail.success)
        assertEquals(Degree.FAIL_BADLY, evalFail.degree)
        assertEquals(RollOutcomeTier.FAIL, evalFail.tier)

        // Directive text uses evaluation tier
        val resolved = ResolvedRoll("Stealth", 0, RollSource.SHEET_SKILL)
        val rollResNat1 = RollResult(resolved, D20Result(1, null, 1, 0, 1, true, false, RollMode.NORMAL), Difficulty.EASY, 10, false, Degree.CRITICAL_FAIL, RollOutcomeTier.NAT_1)
        val directiveNat1 = RollEngine.buildRollMessageWithDirective(rollResNat1)
        assertTrue(directiveNat1.contains("CRITICAL FAILURE (NAT 1"))
    }

    // -------------------------------------------------------------------------
    // Phase 1b: Auto-crit for paralyzed / unconscious targets
    // -------------------------------------------------------------------------
    @Test
    fun testPhase1bAutoCritParalyzedUnconscious() {
        val paralyzedCond = listOf(ActiveCondition("paralyzed"))

        // Fixed random returning non-20 d20 roll (kept = 15)
        val rng = object : Random() {
            override fun nextBits(bitCount: Int): Int = 0
            override fun nextInt(from: Int, until: Int): Int = 15
        }

        // Melee attack vs paralyzed target -> auto-crit
        val meleeRes = CombatEngine.resolveAttack(
            attackerName = "Hero",
            targetName = "Goblin",
            attackBonus = 5,
            targetAc = 12,
            damageExpr = "1d8+3",
            targetHp = 20,
            targetHpMax = 20,
            mode = RollMode.NORMAL,
            random = rng,
            targetConditions = paralyzedCond,
            isMelee = true
        )
        assertTrue("Melee hit on paralyzed target must be hit", meleeRes.isHit)
        assertTrue("Melee hit on paralyzed target must be auto-crit", meleeRes.isCrit)
        assertEquals("Crit damage doubles dice count (2d8)", 2, meleeRes.damageResult?.diceRolls?.size)

        // Ranged attack vs paralyzed target -> NOT auto-crit
        val rangedRes = CombatEngine.resolveAttack(
            attackerName = "Hero",
            targetName = "Goblin",
            attackBonus = 5,
            targetAc = 12,
            damageExpr = "1d8+3",
            targetHp = 20,
            targetHpMax = 20,
            mode = RollMode.NORMAL,
            random = rng,
            targetConditions = paralyzedCond,
            isMelee = false
        )
        assertTrue("Ranged attack hits", rangedRes.isHit)
        assertFalse("Ranged attack on paralyzed target is not auto-crit", rangedRes.isCrit)
        assertEquals("Normal damage has 1 die (1d8)", 1, rangedRes.damageResult?.diceRolls?.size)
    }

    // -------------------------------------------------------------------------
    // Phase 1c: Sneak Attack ally rule
    // -------------------------------------------------------------------------
    @Test
    fun testPhase1cSneakAttackAllyRule() {
        val rogueSheet = CharacterSheet(name = "Rogue", cls = "Rogue", level = 3)
        val rng = Random(42)

        // 1. Advantage without ally -> triggers
        val sneakAdv = RulesEngine.calculateSneakAttack(
            sheet = rogueSheet, weaponName = "Dagger", mode = RollMode.ADVANTAGE,
            isCrit = false, hasDisadvantageSources = false, hasAllyAdjacent = false, random = rng
        )
        assertNotNull("Sneak Attack fires on advantage", sneakAdv)

        // 2. No advantage, but ally adjacent -> triggers
        val sneakAlly = RulesEngine.calculateSneakAttack(
            sheet = rogueSheet, weaponName = "Dagger", mode = RollMode.NORMAL,
            isCrit = false, hasDisadvantageSources = false, hasAllyAdjacent = true, random = rng
        )
        assertNotNull("Sneak Attack fires when ally is adjacent to target", sneakAlly)

        // 3. Disadvantage source -> blocked even if ally is adjacent
        val sneakDis = RulesEngine.calculateSneakAttack(
            sheet = rogueSheet, weaponName = "Dagger", mode = RollMode.DISADVANTAGE,
            isCrit = false, hasDisadvantageSources = true, hasAllyAdjacent = true, random = rng
        )
        assertNull("Disadvantage blocks Sneak Attack despite adjacent ally", sneakDis)
    }

    // -------------------------------------------------------------------------
    // Phase 1d: Hide vs real passive Perception
    // -------------------------------------------------------------------------
    @Test
    fun testPhase1dHideVsRealPassivePerception() {
        val rogueSheet = CharacterSheet(
            name = "Lira",
            skills = listOf(SkillEntry("Stealth", 5))
        )

        // Enemy with high PP = 18 and initMod = 0
        val highPpEnemy = Enemy(
            id = "e1", baseName = "Watchman", label = "Keen Watchman",
            hpMax = 20, hp = 20, ac = 14, initMod = 0, passivePerception = 18
        )

        // Fixed random returning d20 = 10 + stealth mod 5 = 15 total
        val rng15 = object : Random() {
            override fun nextBits(bitCount: Int): Int = 0
            override fun nextInt(from: Int, until: Int): Int = 10
        }

        val hideVsHighPp = RulesEngine.attemptHide(rogueSheet, listOf(highPpEnemy), rng15)
        assertFalse("Stealth 15 should fail against Passive Perception 18", hideVsHighPp.first)

        // Enemy with low PP = 8 and initMod = 5
        val lowPpEnemy = Enemy(
            id = "e2", baseName = "Goblin", label = "Oblivious Goblin",
            hpMax = 10, hp = 10, ac = 12, initMod = 5, passivePerception = 8
        )

        // Fixed random returning d20 = 5 + stealth mod 5 = 10 total
        val rng10 = object : Random() {
            override fun nextBits(bitCount: Int): Int = 0
            override fun nextInt(from: Int, until: Int): Int = 5
        }

        val hideVsLowPp = RulesEngine.attemptHide(rogueSheet, listOf(lowPpEnemy), rng10)
        assertTrue("Stealth 10 should pass against Passive Perception 8", hideVsLowPp.first)
    }

    // -------------------------------------------------------------------------
    // Phase 1e: Condition coverage
    // -------------------------------------------------------------------------
    @Test
    fun testPhase1eConditionCoverage() {
        // Grappled
        val grappledRule = DndRules.findConditionRule("grappled")
        assertNotNull(grappledRule)
        assertTrue(grappledRule!!.blocksMovement)
        assertFalse("Grappled does not grant advantage to attackers by itself", grappledRule.grantsAdvantageToAttacksVsTarget)

        // Charmed
        val charmedRule = DndRules.findConditionRule("charmed")
        assertNotNull(charmedRule)

        // Deafened
        val deafenedRule = DndRules.findConditionRule("deafened")
        assertNotNull(deafenedRule)
        assertTrue(deafenedRule!!.causesDisadvantageOnHearingChecks)

        // Petrified
        val petrifiedRule = DndRules.findConditionRule("petrified")
        assertNotNull(petrifiedRule)
        assertTrue(petrifiedRule!!.cannotAct)
        assertTrue(petrifiedRule.autoFailsStrDexSaves)
        assertTrue(petrifiedRule.grantsAdvantageToAttacksVsTarget)

        // RulesEngine uses condition rule flags
        assertTrue(RulesEngine.cannotAct(listOf(ActiveCondition("petrified"))))
        assertTrue(RulesEngine.autoFailsSave(listOf(ActiveCondition("petrified")), "DEX save"))
    }
}
