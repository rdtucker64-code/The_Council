package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class PropInteractionTest {

    @Test
    fun anchorsCluesDeterministicallyToMatchingProps() {
        val grid = BattleGrid(
            width = 9,
            height = 9,
            locationName = "Harbor Office",
            objects = listOf(
                FurnitureObject.desk(id = "dsk_1", name = "Harbor Desk", gridX = 2, gridY = 1),
                FurnitureObject.chest(id = "ch_1", name = "Iron Chest", gridX = 6, gridY = 1)
            )
        )
        val clues = listOf(
            ClueEntity(
                id = "c1",
                campaignId = "camp",
                rosterId = "C1",
                title = "Smuggler Ledger",
                text = "Columns of forged customs receipts.",
                locationId = "loc1"
            ),
            ClueEntity(
                id = "c2",
                campaignId = "camp",
                rosterId = "C2",
                title = "Brass Strongbox Key",
                text = "Stamped with the dock seal.",
                locationId = "loc1"
            )
        )

        val anchoredA = PropInteraction.anchorCluesToProps(clues, "loc1", grid, seed = 42L)
        val anchoredB = PropInteraction.anchorCluesToProps(clues, "loc1", grid, seed = 42L)
        assertEquals(anchoredA, anchoredB)
        assertEquals("dsk_1", anchoredA[0].anchorObjectId)
        assertEquals("ch_1", anchoredA[1].anchorObjectId)
    }

    @Test
    fun resolvesTrapsLocksAndCluesWithRolls() {
        val skin = CampaignSkin.defaultFantasy()
        val sheet = CharacterSheet.fromFields("Kael", mapOf("level" to "3", "class" to "Rogue"))
        val chest = FurnitureObject.chest(id = "ch_locked", name = "Locked Chest", gridX = 3, gridY = 3).copy(
            locked = true,
            lockDc = 14,
            trapped = true,
            trapDc = 13,
            trapDamageDice = "1d6"
        )
        val clue = ClueEntity(
            id = "c1",
            campaignId = "camp",
            rosterId = "C1",
            title = "Secret Order",
            text = "Orders signed by the captain.",
            locationId = "loc1",
            anchorObjectId = chest.id,
            triggerSkill = "Investigation",
            triggerDc = 12
        )

        // 1. Trapped -> asks for DEX save first
        val step1 = PropInteraction.resolve(chest, clue, sheet, Random(7), skin)
        assertEquals(PropRollKind.TRAP_SAVE, step1.needsRoll?.kind)
        assertEquals("DEX save", step1.needsRoll?.skill)

        // 2. Failed trap save triggers damage, then asks for lockpick
        val step2 = PropInteraction.resolve(
            chest, clue, sheet, Random(7), skin,
            rollSuccess = false, rollKind = PropRollKind.TRAP_SAVE
        )
        assertTrue(step2.trapTriggered)
        assertTrue(step2.trapDamage in 1..6)
        assertEquals(PropRollKind.LOCKPICK, step2.needsRoll?.kind)

        // 3. Lockpick failed -> stays locked, no clue unlocked
        val step3Fail = PropInteraction.resolve(
            chest, clue, sheet, Random(7), skin,
            rollSuccess = false, rollKind = PropRollKind.LOCKPICK
        )
        assertNull(step3Fail.needsRoll)
        assertNull(step3Fail.unlockedClue)
        assertTrue(step3Fail.mechanicalSummary.contains("stays shut"))

        // 4. Lockpick succeeded -> requests clue Investigation check
        val step3Pass = PropInteraction.resolve(
            chest, clue, sheet, Random(7), skin,
            rollSuccess = true, rollKind = PropRollKind.LOCKPICK
        )
        assertTrue(step3Pass.unlockedNow)
        assertEquals(PropRollKind.CLUE_CHECK, step3Pass.needsRoll?.kind)

        // 5. Clue check succeeded -> clue + deterministic loot
        val step4A = PropInteraction.resolve(
            chest, clue, sheet, Random(99), skin,
            rollSuccess = true, rollKind = PropRollKind.CLUE_CHECK
        )
        val step4B = PropInteraction.resolve(
            chest, clue, sheet, Random(99), skin,
            rollSuccess = true, rollKind = PropRollKind.CLUE_CHECK
        )
        assertEquals(clue.id, step4A.unlockedClue?.id)
        assertTrue(step4A.goldFound > 0)
        assertEquals(step4A.goldFound, step4B.goldFound)
        assertEquals(step4A.lootItems, step4B.lootItems)
    }
}
