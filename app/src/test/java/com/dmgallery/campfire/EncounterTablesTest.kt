package com.dmgallery.campfire

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class EncounterTablesTest {

    @Test
    fun encounterTableCoversAllSixKindsAndTerrains() {
        assertTrue(EncounterTables.ENTRIES.size >= 18)
        val kinds = EncounterTables.ENTRIES.map { it.kind }.toSet()
        assertEquals(EncKind.entries.toSet(), kinds)
    }

    @Test
    fun offRoadAndNightHaveHigherTriggerProbabilityAndHigherEmpiricalRate() {
        val dayRoadProb = EncounterTables.triggerProbability(dangerLevel = 2, isOffRoad = false, timeBand = TimeBand.DAY)
        val offRoadNightProb = EncounterTables.triggerProbability(dangerLevel = 2, isOffRoad = true, timeBand = TimeBand.NIGHT)
        assertTrue("Off-road night ($offRoadNightProb) must exceed day road ($dayRoadProb)", offRoadNightProb > dayRoadProb)

        val roadRng = Random(77L)
        val offRoadRng = Random(77L)
        var roadTriggers = 0
        var offRoadTriggers = 0
        repeat(400) {
            if (EncounterTables.roll("road", dangerLevel = 2, isOffRoad = false, timeBand = TimeBand.DAY, rng = roadRng).triggered) {
                roadTriggers++
            }
            if (EncounterTables.roll("forest", dangerLevel = 2, isOffRoad = true, timeBand = TimeBand.NIGHT, rng = offRoadRng).triggered) {
                offRoadTriggers++
            }
        }
        assertTrue("Expected off-road night ($offRoadTriggers) > day road ($roadTriggers)", offRoadTriggers > roadTriggers)
    }

    @Test
    fun fixedSeedRollIsDeterministicAcrossTerrains() {
        for (terrain in listOf("road", "forest", "swamp", "mountain", "coastal", "hills")) {
            val a = EncounterTables.roll(terrain, dangerLevel = 3, isOffRoad = true, timeBand = TimeBand.DUSK, rng = Random(42L))
            val b = EncounterTables.roll(terrain, dangerLevel = 3, isOffRoad = true, timeBand = TimeBand.DUSK, rng = Random(42L))
            assertEquals(a, b)
        }
    }
}
