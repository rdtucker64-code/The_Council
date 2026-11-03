package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class DiceRollerTest {

    @Test
    fun testParseDice() {
        val p1 = DiceRoller.parseDice("1d8+3 slashing")
        assertNotNull(p1)
        assertEquals(1, p1?.terms?.size)
        assertEquals(1, p1?.terms?.get(0)?.count)
        assertEquals(8, p1?.terms?.get(0)?.sides)
        assertEquals(3, p1?.flatModifier)
        assertEquals("slashing", p1?.damageType)

        val p2 = DiceRoller.parseDice("2d6")
        assertNotNull(p2)
        assertEquals(1, p2?.terms?.size)
        assertEquals(2, p2?.terms?.get(0)?.count)
        assertEquals(6, p2?.terms?.get(0)?.sides)
        assertEquals(0, p2?.flatModifier)

        val p3 = DiceRoller.parseDice("d20-1")
        assertNotNull(p3)
        assertEquals(1, p3?.terms?.size)
        assertEquals(1, p3?.terms?.get(0)?.count)
        assertEquals(20, p3?.terms?.get(0)?.sides)
        assertEquals(-1, p3?.flatModifier)
    }

    @Test
    fun testRollD20() {
        val fixedRandom = Random(42)
        val resNormal = DiceRoller.rollD20(3, RollMode.NORMAL, fixedRandom)
        assertTrue(resNormal.kept in 1..20)
        assertEquals(resNormal.kept + 3, resNormal.total)

        val resAdv = DiceRoller.rollD20(5, RollMode.ADVANTAGE, fixedRandom)
        assertNotNull(resAdv.raw2)
        assertEquals(maxOf(resAdv.raw1, resAdv.raw2!!), resAdv.kept)

        val resDis = DiceRoller.rollD20(2, RollMode.DISADVANTAGE, fixedRandom)
        assertNotNull(resDis.raw2)
        assertEquals(minOf(resDis.raw1, resDis.raw2!!), resDis.kept)
    }

    @Test
    fun testRollDamageCrit() {
        val fixedRandom = Random(123)
        val normalDmg = DiceRoller.rollDamage("1d8+3 piercing", false, fixedRandom)
        assertNotNull(normalDmg)
        assertEquals(1, normalDmg?.rolls?.size)
        assertEquals(3, normalDmg?.modifier)
        assertEquals("piercing", normalDmg?.damageType)

        val critDmg = DiceRoller.rollDamage("1d8+3 piercing", true, fixedRandom)
        assertNotNull(critDmg)
        assertEquals(2, critDmg?.rolls?.size)
        assertEquals(3, critDmg?.modifier)
        assertTrue(critDmg?.isCrit == true)
    }
}
