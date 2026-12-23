package com.dmgallery.campfire

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CombatRollFormatterTest {

    @Test
    fun parsesPlayerWeaponHitAndMissWithRollTotals() {
        val lines = listOf(
            "⚔️ You hit Saloon Brawler with Derrick Pistol (15 ft) for 7 (d20 (13) +5 = 18 vs AC 12) → bloodied",
            "🛡️ You missed Saloon Brawler with Brass Knuckles at 5 ft (d20 (5) +4 = 9 vs AC 12)"
        )
        val badges = CombatRollFormatter.parseLogLines(lines)
        assertEquals(2, badges.size)

        val hit = badges[0]
        assertTrue(hit.isPlayer)
        assertTrue(hit.isHit)
        assertEquals("Derrick Pistol", hit.attackName)
        assertEquals("18", hit.rollText)
        assertEquals("7 dmg", hit.outcomeText)

        val miss = badges[1]
        assertTrue(miss.isPlayer)
        assertFalse(miss.isHit)
        assertEquals("Brass Knuckles", miss.attackName)
        assertEquals("9", miss.rollText)
        assertEquals("Miss", miss.outcomeText)
    }

    @Test
    fun parsesEnemyHitMissAndOpportunityAttacks() {
        val lines = listOf(
            "💥 Mrs. Beatrice Whitlock hit you with Hatpin (5 ft) for 5 (d20 (12) +4 = 16) → 26/31 HP",
            "🛡️ Deck Tough missed you with Belaying Pin (5 ft, d20 (7) +3 = 10 vs AC 15)",
            "⚠️ Opportunity Attack! Deck Tough hits you with Belaying Pin for 4 as you move away (22/31 HP)."
        )
        val badges = CombatRollFormatter.parseLogLines(lines)
        assertEquals(3, badges.size)

        assertFalse(badges[0].isPlayer)
        assertTrue(badges[0].isHit)
        assertEquals("Mrs. Beatrice Whitlock", badges[0].actor)
        assertEquals("Hatpin", badges[0].attackName)
        assertEquals("16", badges[0].rollText)
        assertEquals("5 dmg", badges[0].outcomeText)

        assertFalse(badges[1].isPlayer)
        assertFalse(badges[1].isHit)
        assertEquals("Deck Tough", badges[1].actor)
        assertEquals("Belaying Pin", badges[1].attackName)
        assertEquals("10", badges[1].rollText)
        assertEquals("Miss", badges[1].outcomeText)

        assertFalse(badges[2].isPlayer)
        assertTrue(badges[2].isHit)
        assertEquals("Belaying Pin OA", badges[2].attackName)
        assertEquals("4 dmg", badges[2].outcomeText)
    }

    @Test
    fun parsesSpellAttackAndHealLines() {
        val lines = listOf(
            "✨ Fire Bolt hits Goblin 1 for 9 (d20 (14) +5 = 19 vs AC 13, 30 ft) → down",
            "💚 Cure Wounds heals 8 HP."
        )
        val badges = CombatRollFormatter.parseLogLines(lines)
        assertEquals(2, badges.size)
        assertEquals("Fire Bolt", badges[0].attackName)
        assertEquals("19", badges[0].rollText)
        assertEquals("9 dmg", badges[0].outcomeText)
        assertEquals("Cure Wounds", badges[1].attackName)
        assertEquals("+8 HP", badges[1].outcomeText)
    }
}
