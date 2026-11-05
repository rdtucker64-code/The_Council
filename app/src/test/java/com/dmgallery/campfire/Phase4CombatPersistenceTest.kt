package com.dmgallery.campfire

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Phase4CombatPersistenceTest {

    @Test
    fun testMidFightCombatAndTurnStateRoundTrip() {
        val goblin = Enemy(
            id = "g1", baseName = "Goblin", label = "Goblin Raider",
            hpMax = 12, hp = 5, ac = 13, x = 3, y = 2,
            activeConditions = listOf(ActiveCondition("poisoned")),
            passivePerception = 11
        )

        val companionAlly = Enemy(
            id = "a1", baseName = "Wolf", label = "Pet Wolf",
            hpMax = 11, hp = 11, ac = 13, x = 1, y = 1,
            passivePerception = 13
        )

        val combat = CombatState(
            active = true,
            round = 3,
            enemies = listOf(goblin),
            turnOrder = listOf("player", "g1"),
            turnIndex = 0,
            playerInitiative = 17,
            playerX = 1,
            playerY = 0
        )

        val turn = TurnState(
            economy = TurnEconomy(
                actionUsed = true,
                bonusUsed = false,
                attacksLeft = 0,
                movementLeft = 2,
                sneakUsed = true
            ),
            allies = listOf(companionAlly),
            log = listOf("🥾 Moved 2 spaces", "🗡️ Attacked Goblin for 7 dmg"),
            dmPieces = listOf("You strike the goblin with your dagger.")
        )

        // Serialize to flags JSON
        val flagsJson = JSONObject().apply {
            put("combatState", combat.toJson())
            put("turnState", turn.toJson())
        }

        val flagsString = flagsJson.toString()

        // Deserialize
        val restoredFlags = JSONObject(flagsString)
        val restoredCombat = CombatState.fromJson(restoredFlags.optJSONObject("combatState"))
        val restoredTurn = TurnState.fromJson(restoredFlags.optJSONObject("turnState"))

        // Assert CombatState fields
        assertTrue("Combat state must remain active", restoredCombat.active)
        assertEquals(3, restoredCombat.round)
        assertEquals(1, restoredCombat.playerX)
        assertEquals(0, restoredCombat.playerY)
        assertEquals(17, restoredCombat.playerInitiative)
        assertEquals(1, restoredCombat.enemies.size)

        val restoredGoblin = restoredCombat.enemies[0]
        assertEquals("g1", restoredGoblin.id)
        assertEquals("Goblin Raider", restoredGoblin.label)
        assertEquals(5, restoredGoblin.hp)
        assertEquals(12, restoredGoblin.hpMax)
        assertEquals(11, restoredGoblin.passivePerception)
        assertEquals(1, restoredGoblin.activeConditions.size)
        assertEquals("poisoned", restoredGoblin.activeConditions[0].name)

        // Assert TurnState & TurnEconomy fields
        assertTrue("actionUsed must be true", restoredTurn.economy.actionUsed)
        assertEquals(2, restoredTurn.economy.movementLeft)
        assertTrue("sneakUsed must be true", restoredTurn.economy.sneakUsed)
        assertEquals(1, restoredTurn.allies.size)
        assertEquals("Pet Wolf", restoredTurn.allies[0].label)
        assertEquals(2, restoredTurn.log.size)
        assertEquals(1, restoredTurn.dmPieces.size)
    }

    @Test
    fun testOldSaveMigrationDefaults() {
        // Null or empty JSON produces sane defaults without crashing
        val emptyCombat = CombatState.fromJson(null)
        assertFalse("Null combat JSON defaults to inactive", emptyCombat.active)

        val emptyTurn = TurnState.fromJson(null)
        assertFalse("Null turn JSON defaults to fresh economy (action unused)", emptyTurn.economy.actionUsed)
        assertTrue("Null turn JSON defaults to empty allies", emptyTurn.allies.isEmpty())
        assertTrue("Null turn JSON defaults to empty log", emptyTurn.log.isEmpty())
    }
}
