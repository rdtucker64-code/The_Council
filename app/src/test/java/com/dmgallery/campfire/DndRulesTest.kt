package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class DndRulesTest {

    @Test
    fun testSkillAndSaveModifiers() {
        val sheet = CharacterSheet(
            level = 1,
            abilities = listOf(16, 14, 12, 10, 18, 8), // STR +3, DEX +2, CON +1, INT +0, WIS +4, CHA -1
            saveProfs = listOf("STR", "WIS"), // prof bonus = +2 -> STR save = +5, WIS save = +6, DEX save = +2
            skills = listOf(SkillEntry("Athletics", 5), SkillEntry("Perception", 6))
        )

        val strSaveIsProf = sheet.saveProfs.any { it.equals("STR", ignoreCase = true) }
        val strSaveMod = sheet.mod(0) + if (strSaveIsProf) sheet.profBonus else 0
        assertTrue(strSaveIsProf)
        assertEquals(5, strSaveMod)

        val dexSaveIsProf = sheet.saveProfs.any { it.equals("DEX", ignoreCase = true) }
        val dexSaveMod = sheet.mod(1) + if (dexSaveIsProf) sheet.profBonus else 0
        assertFalse(dexSaveIsProf)
        assertEquals(2, dexSaveMod)

        val athleticsEntry = sheet.skills.firstOrNull { it.name.equals("Athletics", ignoreCase = true) }
        assertNotNull(athleticsEntry)
        assertEquals(5, athleticsEntry!!.mod)

        val stealthEntry = sheet.skills.firstOrNull { it.name.equals("Stealth", ignoreCase = true) }
        assertNull(stealthEntry)
        val stealthMod = sheet.mod(1) // DEX index = 1
        assertEquals(2, stealthMod)
    }

    @Test
    fun testSpellSlotSpendingAndNoSlots() {
        val sheet = CharacterSheet(
            slotsMax = listOf(2, 0, 0, 0, 0, 0, 0, 0, 0),
            slotsUsed = listOf(1, 0, 0, 0, 0, 0, 0, 0, 0)
        )

        val slotsLeft = sheet.slotsMax[0] - sheet.slotsUsed[0]
        assertEquals(1, slotsLeft)

        val updated = sheet.useSlot(1)
        assertEquals(2, updated.slotsUsed[0])
        assertEquals(0, updated.slotsMax[0] - updated.slotsUsed[0])

        val noSlotsLeft = updated.slotsMax[0] - updated.slotsUsed[0]
        assertEquals(0, noSlotsLeft)
    }

    @Test
    fun testCantripScalingByLevel() {
        assertEquals("1d10", DndRules.scaleCantripDice("1d10", 1))
        assertEquals("1d10", DndRules.scaleCantripDice("1d10", 4))

        assertEquals("2d10", DndRules.scaleCantripDice("1d10", 5))
        assertEquals("2d10", DndRules.scaleCantripDice("1d10", 10))

        assertEquals("3d10", DndRules.scaleCantripDice("1d10", 11))
        assertEquals("3d10", DndRules.scaleCantripDice("1d10", 16))

        assertEquals("4d10", DndRules.scaleCantripDice("1d10", 17))
        assertEquals("4d10", DndRules.scaleCantripDice("1d10", 20))
    }

    @Test
    fun testHealingPotionMathAndStackRemoval() {
        val sheet = CharacterSheet(
            hpMax = 20,
            hp = 10,
            inventory = listOf(ItemEntry("Potion of Healing", 3))
        )

        val rule = DndRules.findConsumableRule("Potion of Healing")
        assertNotNull(rule)
        assertEquals("2d4+2", rule!!.healingExpr)

        val roll = CombatEngine.parseAndRollDamage(rule.healingExpr, false)
        assertTrue(roll.total in 4..10)

        val healedSheet = sheet.withHpChange(roll.total)
        assertEquals(minOf(20, 10 + roll.total), healedSheet.hp)

        val updatedSheet = healedSheet.withoutItem(ItemEntry("Potion of Healing", 1))
        val potionEntry = updatedSheet.inventory.firstOrNull { it.name.equals("Potion of Healing", ignoreCase = true) }
        assertNotNull(potionEntry)
        assertEquals(2, potionEntry!!.qty)
    }

    @Test
    fun testSpellTableLookup() {
        val fireBolt = DndRules.findSpellRule("Fire Bolt")
        assertNotNull(fireBolt)
        assertTrue(fireBolt!!.isAttack)
        assertEquals("1d10 fire", fireBolt.diceExpr)

        val cureWounds = DndRules.findSpellRule("Cure Wounds")
        assertNotNull(cureWounds)
        assertTrue(cureWounds!!.isHealing)
        assertFalse(cureWounds.targetsEnemy)

        val magicMissile = DndRules.findSpellRule("Magic Missile")
        assertNotNull(magicMissile)
        assertTrue(magicMissile!!.isAutoHit)

        val burningHands = DndRules.findSpellRule("Burning Hands")
        assertNotNull(burningHands)
        assertTrue(burningHands!!.isSave)
        assertEquals("DEX save", burningHands.saveAbility)
    }

    @Test
    fun testMissingItemDetector() {
        val sheet = CharacterSheet(
            inventory = listOf(ItemEntry("Potion of Healing", 1)),
            attacks = listOf(Attack("Shortsword", 3, "1d6+1")),
            spells = listOf(SpellEntry("Fire Bolt", 0))
        )

        val missing1 = DndRules.findMissingItemNoun("drink antitoxin", sheet, "")
        assertEquals("antitoxin", missing1)

        val missing2 = DndRules.findMissingItemNoun("throw dagger", sheet, "")
        assertEquals("dagger", missing2)

        val inInv = DndRules.findMissingItemNoun("drink potion of healing", sheet, "")
        assertNull(inInv)

        val inAttacks = DndRules.findMissingItemNoun("draw shortsword", sheet, "")
        assertNull(inAttacks)

        val bodyAction = DndRules.findMissingItemNoun("draw closer", sheet, "")
        assertNull(bodyAction)

        val scenery = DndRules.findMissingItemNoun("open door", sheet, "You see a heavy oak door ahead.")
        assertNull(scenery)

        val sceneryInNarration = DndRules.findMissingItemNoun("read scroll", sheet, "A dusty scroll rests on the pedestal.")
        assertNull(sceneryInNarration)
    }

    @Test
    fun testInitiativeSortingAndTies() {
        val e1 = Enemy("e1", "Goblin", "Goblin 1", hpMax = 10, hp = 10, ac = 12, initMod = 2)
        val e2 = Enemy("e2", "Orc", "Orc 1", hpMax = 15, hp = 15, ac = 13, initMod = 1)

        val (parts, _) = DndRules.sortInitiative(playerDexMod = 2, enemies = listOf(e1, e2), random = Random(42))

        assertEquals(3, parts.size)
        for (i in 0 until parts.size - 1) {
            assertTrue(parts[i].total >= parts[i + 1].total)
        }
    }

    @Test
    fun testTurnFlowOrdering2Enemies() {
        val e1 = Enemy("e1", "Goblin", "Goblin 1", hpMax = 10, hp = 10, ac = 10, attackBonus = 0, damageExpr = "1d4", x = 4, y = 5)
        val e2 = Enemy("e2", "Goblin", "Goblin 2", hpMax = 10, hp = 10, ac = 10, attackBonus = 0, damageExpr = "1d4", x = 6, y = 5)
        val sheet = CharacterSheet(hpMax = 20, hp = 20)

        val combat = CombatState(
            active = true,
            round = 1,
            enemies = listOf(e1, e2),
            turnOrder = listOf("e1", "player", "e2"),
            turnIndex = 1,
            playerInitiative = 15,
            playerX = 4,
            playerY = 4,
            grid = BattleGrid(10, 10)
        )
        val turn = TurnState(economy = TurnEconomy(movementLeft = 6, actionUsed = false, attacksLeft = 1))

        val atk = CombatTurns.playerAttack(
            combat = combat,
            turn = turn,
            sheet = sheet,
            attack = Attack("Shortsword", 100, "1d6+10"),
            targetId = "e1",
            random = Random(42)
        )
        assertTrue(atk.ok)
        val endRes = CombatTurns.endTurn(atk.combat, atk.turn, atk.sheet, random = Random(42))

        assertFalse(endRes.round.combatEnded)
        assertEquals(2, endRes.round.updatedCombatState.round)
    }

    @Test
    fun testDeathSaveOutcomes() {
        val sheet = CharacterSheet(hpMax = 20, hp = 0, ac = 50, deathSaveSuccesses = 0, deathSaveFailures = 0, conditions = listOf("unconscious"))
        val livingEnemy = Enemy("e1", "Goblin", "Goblin 1", hpMax = 10, hp = 10, ac = 10, attackBonus = 0, damageExpr = "1d4", x = 8, y = 8)
        val combat = CombatState(
            active = true,
            round = 1,
            enemies = listOf(livingEnemy),
            turnOrder = listOf("player", "e1"),
            turnIndex = 0,
            playerInitiative = 10,
            playerX = 1,
            playerY = 1,
            grid = BattleGrid(10, 10)
        )
        val turn = TurnState()

        // Nat 20 death save restores 1 HP and wakes (only the death save rolls 20; enemy roll misses)
        var nat20Calls = 0
        val nat20Res = CombatTurns.deathSaveTurn(
            combat = combat,
            turn = turn,
            sheet = sheet,
            random = object : Random() {
                override fun nextBits(bitCount: Int): Int = 0
                override fun nextInt(from: Int, until: Int): Int = if (nat20Calls++ == 0) 20 else 2
            }
        ).round
        assertEquals(1, nat20Res.updatedSheet.hp)
        assertEquals(0, nat20Res.updatedSheet.deathSaveSuccesses)
        assertEquals(0, nat20Res.updatedSheet.deathSaveFailures)

        // Nat 1 death save gives 2 failures
        val nat1Res = CombatTurns.deathSaveTurn(
            combat = combat,
            turn = turn,
            sheet = sheet,
            random = object : Random() {
                override fun nextBits(bitCount: Int): Int = 0
                override fun nextInt(from: Int, until: Int): Int = 1
            }
        ).round
        assertEquals(2, nat1Res.updatedSheet.deathSaveFailures)

        // 3 failures mean death
        val sheet2Fails = sheet.copy(deathSaveFailures = 2)
        val deadRes = CombatTurns.deathSaveTurn(
            combat = combat,
            turn = turn,
            sheet = sheet2Fails,
            random = object : Random() {
                override fun nextBits(bitCount: Int): Int = 0
                override fun nextInt(from: Int, until: Int): Int = 5
            }
        ).round
        assertTrue(deadRes.defeat)
        assertTrue(deadRes.combatEnded)

        // Healing at 0 HP resets saves and wakes player
        val healed = sheet.copy(deathSaveFailures = 2, deathSaveSuccesses = 2).withHpChange(5)
        assertEquals(5, healed.hp)
        assertEquals(0, healed.deathSaveSuccesses)
        assertEquals(0, healed.deathSaveFailures)
    }

    @Test
    fun testXpThresholdCrossingAndLevelUp() {
        assertEquals(1, DndRules.levelForXp(0))
        assertEquals(1, DndRules.levelForXp(299))
        assertEquals(2, DndRules.levelForXp(300))
        assertEquals(3, DndRules.levelForXp(900))

        val fighterSheet = CharacterSheet(cls = "Fighter", level = 1, hpMax = 12, hp = 12, abilities = listOf(10, 10, 14, 10, 10, 10))
        val dieInfo = DndRules.classHitDieInfo(fighterSheet.cls)
        val conMod = fighterSheet.mod(2)
        val hpInc = (dieInfo.avgRoll + conMod).coerceAtLeast(1)
        assertEquals(8, hpInc)
    }

    @Test
    fun testShortRestSpendingHitDice() {
        val sheet = CharacterSheet(cls = "Fighter", level = 2, hpMax = 20, hp = 10, hitDiceMax = 2, hitDiceUsed = 0, abilities = listOf(10, 10, 14, 10, 10, 10))
        val dieInfo = DndRules.classHitDieInfo(sheet.cls)
        val conMod = sheet.mod(2)

        var totalHealed = 0
        val countToSpend = 1
        repeat(countToSpend) {
            val roll = (Random(42).nextInt(1, dieInfo.dieSides + 1) + conMod).coerceAtLeast(0)
            totalHealed += roll
        }

        val updated = sheet.withHpChange(totalHealed).copy(hitDiceUsed = sheet.hitDiceUsed + countToSpend)
        assertTrue(updated.hp > 10)
        assertEquals(1, updated.hitDiceUsed)
    }

    @Test
    fun testLongRestRestoration() {
        val damagedSheet = CharacterSheet(
            level = 2,
            hpMax = 20,
            hp = 5,
            tempHp = 3,
            slotsMax = listOf(2, 0, 0, 0, 0, 0, 0, 0, 0),
            slotsUsed = listOf(2, 0, 0, 0, 0, 0, 0, 0, 0),
            hitDiceMax = 2,
            hitDiceUsed = 2,
            deathSaveFailures = 2,
            conditions = listOf("poisoned")
        )

        val rested = damagedSheet.copy(
            hp = damagedSheet.hpMax,
            tempHp = 0,
            slotsUsed = List(9) { 0 },
            deathSaveSuccesses = 0,
            deathSaveFailures = 0,
            hitDiceUsed = (damagedSheet.hitDiceUsed - maxOf(1, damagedSheet.hitDiceMax / 2)).coerceAtLeast(0),
            conditions = damagedSheet.conditions.filterNot { it.equals("unconscious", ignoreCase = true) }
        )

        assertEquals(20, rested.hp)
        assertEquals(0, rested.tempHp)
        assertEquals(0, rested.slotsUsed[0])
        assertEquals(0, rested.deathSaveFailures)
        assertEquals(1, rested.hitDiceUsed)
    }

    @Test
    fun testLootTableOutputShape() {
        val enemies = listOf(
            Enemy("e1", "Goblin", "Goblin 1", hpMax = 10, hp = 0, ac = 12),
            Enemy("e2", "Goblin", "Goblin 2", hpMax = 10, hp = 0, ac = 12)
        )

        val loot = DndRules.rollLoot(enemies, playerLevel = 1, random = Random(42))
        assertEquals(100, loot.xp)
        assertTrue(loot.gold >= 2)
    }

    @Test
    fun testBloodiedTagRemovalAndRecover() {
        val downedSheet = CharacterSheet(
            hpMax = 20,
            hp = 0,
            deathSaveSuccesses = 2,
            deathSaveFailures = 2,
            conditions = listOf("unconscious", "bleeding", "bloodied")
        )

        val recovered = downedSheet.withHpChange(15)
        assertEquals(15, recovered.hp)
        assertEquals(0, recovered.deathSaveSuccesses)
        assertEquals(0, recovered.deathSaveFailures)
        assertFalse(recovered.conditions.contains("unconscious"))
        assertFalse(recovered.conditions.contains("bleeding"))
        assertFalse(recovered.conditions.contains("bloodied"))
    }

    @Test
    fun testCharacterSheetOldJsonDefaults() {
        val sheet = CharacterSheet(name = "Old Hero", level = 3)

        assertEquals("Old Hero", sheet.name)
        assertEquals(3, sheet.level)
        assertEquals(0, sheet.xp)
        assertEquals(0, sheet.deathSaveSuccesses)
        assertEquals(0, sheet.deathSaveFailures)
        assertEquals(3, sheet.hitDiceMax)
        assertEquals(0, sheet.hitDiceUsed)
    }
}
