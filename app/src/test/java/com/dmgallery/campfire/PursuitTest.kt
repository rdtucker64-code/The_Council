package com.dmgallery.campfire

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PursuitTest {

    @Test
    fun derivePursuitLevelClassifiesByRoleAndAttitude() {
        assertEquals(PursuitLevel.NONE, Pursuit.derivePursuitLevel("Hanna", role = "Town Merchant"))
        assertEquals(PursuitLevel.NONE, Pursuit.derivePursuitLevel("Timid Villager", role = "Peasant"))
        assertEquals(PursuitLevel.SHORT, Pursuit.derivePursuitLevel("Gate Guard", role = "City Watch"))
        assertEquals(PursuitLevel.PERSISTENT, Pursuit.derivePursuitLevel("Redfang Bandit", role = "Raider"))
        assertEquals(PursuitLevel.RELENTLESS, Pursuit.derivePursuitLevel("Varek", role = "Bounty Hunter"))
        assertEquals(PursuitLevel.RELENTLESS, Pursuit.derivePursuitLevel("Kael", role = "Rival", attitude = -3))
        assertEquals(PursuitLevel.RELENTLESS, Pursuit.derivePursuitLevel("Orc Brute", role = "Warrior", isBoss = true))
    }

    @Test
    fun shortGivesUpAfterOneSpaceAndPersistentAfterThree() {
        val guard = Enemy(id = "e_guard", baseName = "Town Guard", label = "Guard", hpMax = 14, hp = 14, ac = 14, x = 2, y = 2)
        val bandit = Enemy(id = "e_bandit", baseName = "Bandit", label = "Bandit", hpMax = 12, hp = 12, ac = 12, x = 2, y = 3)
        val npcMeta = mapOf(
            "town guard" to NpcEntity(id = "npc_guard", campaignId = "c1", rosterId = "N1", name = "Town Guard", role = "City Watch"),
            "bandit" to NpcEntity(id = "npc_bandit", campaignId = "c1", rosterId = "N2", name = "Bandit", role = "Highwayman")
        )

        // Space 1 exit: both follow (guard max=1, bandit max=3)
        val step1 = Pursuit.computeExitPursuit(
            livingEnemies = listOf(guard, bandit),
            exitPos = GridPos(4, 4),
            currentLocationId = "loc_1",
            leavingSite = false,
            npcMeta = npcMeta
        )
        assertEquals(2, step1.activePursuit.pursuers.size)
        assertTrue(step1.gaveUpNpcIds.isEmpty())

        // Space 2 exit: guard exceeds maxSpaces=1 and gives up; bandit continues (spacesFollowed=2)
        val step2 = Pursuit.computeExitPursuit(
            livingEnemies = listOf(guard, bandit),
            exitPos = GridPos(5, 5),
            existingPursuit = step1.activePursuit,
            currentLocationId = "loc_1",
            leavingSite = false,
            npcMeta = npcMeta
        )
        assertEquals(listOf("npc_guard"), step2.gaveUpNpcIds)
        assertEquals(1, step2.activePursuit.pursuers.size)
        assertEquals("npc_bandit", step2.activePursuit.pursuers.first().npcId)

        // Space 3 -> Space 4: bandit exceeds maxSpaces=3
        val step3 = Pursuit.computeExitPursuit(listOf(bandit), GridPos(5, 5), existingPursuit = step2.activePursuit, currentLocationId = "loc_1", leavingSite = false, npcMeta = npcMeta)
        assertEquals(1, step3.activePursuit.pursuers.size)
        val step4 = Pursuit.computeExitPursuit(listOf(bandit), GridPos(5, 5), existingPursuit = step3.activePursuit, currentLocationId = "loc_1", leavingSite = false, npcMeta = npcMeta)
        assertTrue(step4.activePursuit.pursuers.isEmpty())
        assertEquals(listOf("npc_bandit"), step4.gaveUpNpcIds)
    }

    @Test
    fun relentlessPromotesToHiddenWorldPursuerWithoutLeakingLocalSummary() {
        val assassin = Enemy(id = "e_nem", baseName = "Vex the Crow", label = "Vex the Crow", hpMax = 35, hp = 35, ac = 16, x = 2, y = 2)
        val npcMeta = mapOf(
            "vex the crow" to NpcEntity(id = "npc_vex", campaignId = "c1", rosterId = "N9", name = "Vex the Crow", role = "Guild Assassin", attitude = -4)
        )
        val exitRes = Pursuit.computeExitPursuit(
            livingEnemies = listOf(assassin),
            exitPos = GridPos(4, 4),
            currentLocationId = "loc_town",
            leavingSite = true,
            npcMeta = npcMeta
        )
        assertTrue(exitRes.activePursuit.pursuers.isEmpty())
        assertEquals(1, exitRes.newWorldPursuers.size)
        assertEquals("npc_vex", exitRes.newWorldPursuers.first().npcId)
        assertEquals("", exitRes.localSummary)
    }

    @Test
    fun resolvePursuitRoundAndWorldPursuerTickDeliverOnExactTurnAndEta() {
        val enemy = Enemy(id = "e1", baseName = "Bandit", label = "Bandit", hpMax = 12, hp = 12, ac = 12)
        val p1 = PursuerState("npc_1", "Bandit", enemy.toJson().toString(), PursuitLevel.PERSISTENT, 1, arrivalDelayTurns = 1, originLocationId = "loc1")
        val p2 = PursuerState("npc_2", "Thug", enemy.copy(id = "e2").toJson().toString(), PursuitLevel.PERSISTENT, 1, arrivalDelayTurns = 2, originLocationId = "loc1")
        val initial = ActivePursuit(listOf(p1, p2), "exit_1")

        val (after1, arriving1) = Pursuit.resolvePursuitRound(initial)
        assertEquals(1, arriving1.size)
        assertEquals("npc_1", arriving1.first().npcId)
        assertEquals(1, after1.pursuers.size)

        val (after2, arriving2) = Pursuit.resolvePursuitRound(after1)
        assertEquals(1, arriving2.size)
        assertEquals("npc_2", arriving2.first().npcId)
        assertTrue(after2.pursuers.isEmpty())

        // World pursuer remains silent until etaMinutes <= 0
        val wp = WorldPursuer("npc_vex", "Vex", enemy.toJson().toString(), "loc_a", "", etaMinutes = 100)
        val (rem1, amb1) = Pursuit.tickWorldPursuers(listOf(wp), elapsedMinutes = 60, playerLocationId = "loc_b")
        assertNull(amb1)
        assertEquals(40, rem1.first().etaMinutes)

        val (rem2, amb2) = Pursuit.tickWorldPursuers(rem1, elapsedMinutes = 45, playerLocationId = "loc_c")
        assertTrue(rem2.isEmpty())
        assertEquals("npc_vex", amb2?.npcId)
        assertEquals("loc_c", amb2?.targetLocationId)
    }
}
