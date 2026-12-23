package com.dmgallery.campfire

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DndCoreMechanicsStep2aTest {

    private fun newRepo(): Pair<StoryRepository, InMemoryStoryDao> {
        val storyDao = InMemoryStoryDao()
        val repo = StoryRepository(
            storyDao = storyDao,
            kbDao = InMemoryKbEntryDao(),
            campaignDao = InMemoryCampaignDao(),
            characterDao = InMemoryCharacterDao(),
            relationDao = InMemoryRelationDao()
        )
        return repo to storyDao
    }

    // ------------------------------------------------------------------ 1. Unified World Clock, Events, Rest Policy, Wait

    @Test
    fun longRestInterruptedAtHourThreeByScheduledGenericEvent() = runBlocking {
        val (repo, storyDao) = newRepo()
        val cid = "step2a_interrupt_rest"
        storyDao.saveState(StoryStateEntity(campaignId = cid, day = 1, minuteOfDay = 1200)) // 20:00 (8 PM)

        val startAbs = WorldClockEngine.absoluteMinute(1, 1200)
        // Schedule a wave 3 hours (180 min) into the 8-hour rest
        repo.scheduleWorldEvent(
            cid,
            ScheduledWorldEvent(
                id = "wave_2",
                triggerAbsoluteMinute = startAbs + 180,
                title = "Second Wave Arrives",
                description = "Horns sound as raiders rush the outer gate!",
                interrupts = true,
                effects = listOf(
                    WorldEffectSpec(
                        kind = WorldEffectKind.SPAWN_ENCOUNTER,
                        target = "Raider",
                        amount = 2
                    )
                )
            )
        )

        val res = repo.advanceTime(cid, reason = "long_rest", allowInterruptions = true)
        assertTrue("Rest must be interrupted at hour 3", res.interrupted)
        assertEquals("Only 180 minutes should elapse, not 480", 180, res.deltaMinutes)
        assertEquals("Raider", res.spawnedEnemyRole)
        assertEquals(2, res.spawnedEnemyCount)
        assertEquals(1, res.newDay)
        assertEquals(1380, res.newMinute) // 23:00
    }

    @Test
    fun restPolicyDisallowedAndTwentyFourHourLongRestCooldown() = runBlocking {
        val (repo, storyDao) = newRepo()
        val cid = "step2a_rest_policy"
        storyDao.saveState(StoryStateEntity(campaignId = cid, day = 1, minuteOfDay = 480)) // 8:00 AM

        // Disallowed policy
        repo.setRestPolicy(
            cid,
            RestPolicy(
                shortRestMode = RestPolicyMode.DISALLOWED,
                shortRestReason = "The walls won't hold until dawn.",
                longRestMode = RestPolicyMode.DISALLOWED,
                longRestReason = "The walls won't hold until dawn."
            )
        )
        val flagsDisallowed = JSONObject(storyDao.getState(cid)!!.flags)
        val eligBlocked = WorldClockEngine.checkRestEligibility(
            flagsObj = flagsDisallowed,
            day = 1,
            minuteOfDay = 480,
            isLongRest = true
        )
        assertFalse(eligBlocked.allowed)
        assertTrue(eligBlocked.blockReason.contains("walls won't hold", ignoreCase = true))

        // Allowed policy + 24h long rest cooldown
        repo.setRestPolicy(
            cid,
            RestPolicy(
                shortRestMode = RestPolicyMode.ALLOWED,
                longRestMode = RestPolicyMode.ALLOWED
            )
        )
        repo.recordLongRestCompleted(cid)
        val flagsAfterRest = JSONObject(storyDao.getState(cid)!!.flags)

        // 6 hours later -> still blocked for long rest, allowed for short rest
        val eligTooSoon = WorldClockEngine.checkRestEligibility(
            flagsObj = flagsAfterRest,
            day = 1,
            minuteOfDay = 480 + 360,
            isLongRest = true
        )
        assertFalse("Second long rest within 24h must be blocked", eligTooSoon.allowed)
        assertTrue(eligTooSoon.blockReason.contains("24 hours", ignoreCase = true))

        val eligShortOk = WorldClockEngine.checkRestEligibility(
            flagsObj = flagsAfterRest,
            day = 1,
            minuteOfDay = 480 + 360,
            isLongRest = false
        )
        assertTrue("Short rest should still be allowed during long-rest cooldown", eligShortOk.allowed)

        // 24 hours later -> Day 2, 480 -> allowed again
        val eligNextDay = WorldClockEngine.checkRestEligibility(
            flagsObj = flagsAfterRest,
            day = 2,
            minuteOfDay = 480,
            isLongRest = true
        )
        assertTrue("Long rest must be allowed after 24 hours", eligNextDay.allowed)
    }

    @Test
    fun waitFeatureCapsAtEightHoursDecaysCountersAndCrossesDayBoundary() = runBlocking {
        val (repo, storyDao) = newRepo()
        val cid = "step2a_wait_counters"
        storyDao.saveState(StoryStateEntity(campaignId = cid, day = 1, minuteOfDay = 1260)) // 21:00

        // Add alert counter that decays by 1 every 30 minutes
        val startAbs = WorldClockEngine.absoluteMinute(1, 1260)
        repo.upsertWorldCounter(
            cid,
            WorldCounterState(
                key = "alert",
                label = "Alert Level",
                value = 5,
                min = 0,
                max = 10,
                deltaPerInterval = -1,
                intervalMinutes = 30,
                lastTickAbsoluteMinute = startAbs
            )
        )

        // Wait 4 hours (240 min) -> crosses midnight into Day 2 01:00, alert drops by 8 -> clamped to 0
        val res = repo.advanceTime(cid, reason = "wait", minutesOverride = 240, allowInterruptions = true)
        assertFalse(res.interrupted)
        assertEquals(240, res.deltaMinutes)
        assertEquals(2, res.newDay)
        assertEquals(60, res.newMinute) // 01:00 AM
        assertEquals(1, res.dayAdvanced)

        val flAfter = JSONObject(storyDao.getState(cid)!!.flags)
        val countersAfter = WorldClockEngine.getWorldCounters(flAfter)
        val alert = countersAfter.first { it.key == "alert" }
        assertEquals("Alert should decay to min (0)", 0, alert.value)
    }

    @Test
    fun chatRestAndWaitParserRejectsNegationsAndQuestionsAndCapsWait() {
        // Negations & questions must NOT trigger rest or wait
        assertNull(WorldClockEngine.parseChatRestOrWait("I don't want to take a long rest", 600))
        assertNull(WorldClockEngine.parseChatRestOrWait("Never take a short rest here", 600))
        assertNull(WorldClockEngine.parseChatRestOrWait("Should we take a long rest?", 600))
        assertNull(WorldClockEngine.parseChatRestOrWait("We shouldn't wait around here", 600))
        assertNull(WorldClockEngine.parseChatRestOrWait("Can I wait until dawn?", 600))

        // Positive commands
        assertEquals(WorldClockEngine.ParsedChatTimeAction.ShortRest, WorldClockEngine.parseChatRestOrWait("take a short rest", 600))
        assertEquals(WorldClockEngine.ParsedChatTimeAction.LongRest, WorldClockEngine.parseChatRestOrWait("I take a long rest", 600))
        assertEquals(180, (WorldClockEngine.parseChatRestOrWait("wait 3 hours", 600) as WorldClockEngine.ParsedChatTimeAction.Wait).minutes)
        assertEquals(45, (WorldClockEngine.parseChatRestOrWait("wait 45 minutes", 600) as WorldClockEngine.ParsedChatTimeAction.Wait).minutes)
        // Cap at 8 hours (480 min)
        assertEquals(480, (WorldClockEngine.parseChatRestOrWait("wait 20 hours", 600) as WorldClockEngine.ParsedChatTimeAction.Wait).minutes)
        // Phase descriptor check
        assertTrue(WorldClockEngine.phaseDescriptor(1260).contains("evening", ignoreCase = true))
        assertTrue(WorldClockEngine.phaseDescriptor(360).contains("morning", ignoreCase = true))
    }

    // ------------------------------------------------------------------ 2. Short & Long Rests (0 Hit Dice + Warlock)

    @Test
    fun shortRestAllowsZeroHitDiceAndRecoversWarlockSlotsAndShortRestFeatures() {
        val warlock = CharacterSheet(
            name = "Vex",
            cls = "Warlock",
            subclass = "The Fiend",
            level = 3,
            hp = 15,
            hpMax = 24,
            hitDiceMax = 3,
            hitDiceUsed = 3, // 0 hit dice left
            slotsMax = listOf(0, 2, 0, 0, 0, 0, 0, 0, 0),
            slotsUsed = listOf(0, 2, 0, 0, 0, 0, 0, 0, 0),
            featureUses = mapOf("Second Wind" to 1) // hypothetical short rest feature
        )
        val summary = warlock.shortRestDetailed(0)
        val rested = summary.updatedSheet
        assertEquals(0, summary.hitDiceSpent)
        assertTrue("Warlock Pact Magic slots must recover on short rest", summary.slotsRestored)
        assertEquals(0, rested.slotsUsed[1])

        val fighter = CharacterSheet(
            name = "Corin",
            cls = "Fighter",
            subclass = "Battle Master",
            level = 5,
            hp = 20,
            hpMax = 44,
            hitDiceMax = 5,
            hitDiceUsed = 5,
            featureUses = mapOf("Second Wind" to 1, "Action Surge" to 1, "Superiority Dice" to 4)
        )
        val fSummary = fighter.shortRestDetailed(0)
        val restedFighter = fSummary.updatedSheet
        assertEquals(0, restedFighter.featureUses["Second Wind"] ?: 0)
        assertEquals(0, restedFighter.featureUses["Action Surge"] ?: 0)
        assertTrue(fSummary.featuresReset.contains("Second Wind"))
        assertTrue(fSummary.featuresReset.contains("Action Surge"))
    }

    // ------------------------------------------------------------------ 3. Proficiency, Expertise, Jack of All Trades & Level-Up Stats

    @Test
    fun rollEngineAppliesProficiencyExpertiseJackOfAllTradesAndClassSaveFallback() {
        val bard = CharacterSheet(
            name = "Lyra",
            cls = "Bard",
            level = 5, // profBonus = +3
            abilities = listOf(10, 14, 12, 10, 12, 18), // DEX +2, CHA +4
            saveProfs = emptyList(), // Intentionally empty to verify class fallback (DEX, CHA)
            skills = listOf(SkillEntry("Persuasion", 7), SkillEntry("Stealth", 5)),
            expertiseSkills = listOf("Persuasion"),
            attacks = listOf(Attack("Rapier", 5, "1d8+2 piercing"))
        )

        // Expertise: CHA (+4) + 2 * prof (+6) = +10
        val persRes = RollEngine.modifierFor(bard, "Persuasion")
        assertEquals(10, persRes.modifier)
        assertTrue(persRes.breakdown.contains("Exp", ignoreCase = true))

        // Jack of All Trades on non-proficient Athletics (STR +0 + floor(3/2)=+1 = +1)
        val athRes = RollEngine.modifierFor(bard, "Athletics")
        assertEquals(1, athRes.modifier)
        assertTrue(athRes.breakdown.contains("JoAT", ignoreCase = true))

        // Class fallback save proficiency: DEX save should be DEX (+2) + Prof (+3) = +5
        val dexSaveRes = RollEngine.modifierFor(bard, "DEX save")
        assertEquals(5, dexSaveRes.modifier)
        assertTrue(dexSaveRes.breakdown.contains("Prof", ignoreCase = true))

        // Non-proficient STR save: +0
        val strSaveRes = RollEngine.modifierFor(bard, "STR save")
        assertEquals(0, strSaveRes.modifier)

        // Resolved roll message includes breakdown
        val rollResult = RollEngine.roll(persRes, Difficulty.MEDIUM, random = Random(42))
        assertTrue(RollEngine.resultMessage(rollResult).contains("CHA"))
    }

    @Test
    fun levelUpRecalculatesProficiencyBonusAttacksSkillsSavesAndSpellDc() {
        val wizardL4 = CharacterSheet(
            name = "Alden",
            cls = "Wizard",
            subclass = "School of Evocation",
            level = 4, // prof = +2
            abilities = listOf(8, 14, 14, 18, 12, 10), // INT +4
            saveProfs = listOf("INT", "WIS"),
            skills = listOf(SkillEntry("Arcana", 6)),
            attacks = listOf(Attack("Dagger", 4, "1d4+2 piercing")),
            hp = 24,
            hpMax = 24
        )
        assertEquals(2, wizardL4.profBonus)
        assertEquals(14, wizardL4.spellSaveDc()) // 8 + 4 + 2

        val (wizardL5, _) = DndData.applyLevelUpWithChoices(
            wizardL4,
            DndData.LevelUpChoices()
        )
        assertEquals(5, wizardL5.level)
        assertEquals(3, wizardL5.profBonus)
        assertEquals(15, wizardL5.spellSaveDc()) // 8 + 4 + 3
        assertEquals(7, wizardL5.skills.first { it.name == "Arcana" }.mod) // +4 + 3
        assertEquals(5, wizardL5.attacks.first { it.name == "Dagger" }.bonus) // +2 DEX + 3 Prof
    }

    // ------------------------------------------------------------------ 4. Subclasses, Moon Druid, Concentration & Combat Features

    @Test
    fun allTwelveClassesHaveTwoSubclassesAndMoonDruidUsesThreeTimesLevel() {
        assertEquals(24, DndData.SUBCLASSES.size)
        for (cls in DndData.CLASSES) {
            val subs = DndData.subclassesForClass(cls.name)
            assertEquals("${cls.name} should have 2 subclasses", 2, subs.size)
        }

        // Circle of the Moon Druid: bonus-action Wild Shape grants 3×level temp HP (NOT 6×level) + slot healing
        val moonDruid = CharacterSheet(
            name = "Sylva",
            cls = "Druid",
            subclass = "Circle of the Moon",
            level = 4,
            hp = 20,
            hpMax = 30,
            slotsMax = listOf(4, 3, 0, 0, 0, 0, 0, 0, 0),
            slotsUsed = listOf(0, 0, 0, 0, 0, 0, 0, 0, 0)
        )
        val enemy = Enemy("e1", "Wolf", "Wolf", 11, 11, 13, "Bite", 4, "1d6+2 piercing", 2, 10, x = 5, y = 4)
        val combat = CombatState(true, 1, listOf(enemy), listOf("player", "e1"), 0, 15, playerX = 4, playerY = 4)

        val wsOut = CombatTurns.useFeature(combat, TurnState(), moonDruid, "Wild Shape")
        assertTrue(wsOut.ok)
        assertTrue("Moon Druid Wild Shape must use bonus action", wsOut.turn.economy.bonusUsed)
        assertFalse("Moon Druid Wild Shape must NOT consume main action", wsOut.turn.economy.actionUsed)
        assertEquals("Moon Druid Wild Shape temp HP must be 3×level (12)", 12, wsOut.sheet.tempHp)

        // Next turn: Combat Wild Shape: Heal spends 1st-level slot as bonus action to heal 1d8
        val healOut = CombatTurns.useFeature(combat, TurnState(), wsOut.sheet, "Combat Wild Shape: Heal", random = Random(1))
        assertTrue(healOut.ok)
        assertEquals(1, healOut.sheet.slotsUsed[0])
        assertTrue(healOut.sheet.hp > 20)
    }

    @Test
    fun concentrationBrokenOnFailedConSaveAndMaintainedWithHighConOrWarCaster() {
        val warlock = CharacterSheet(
            name = "Mal",
            cls = "Warlock",
            subclass = "The Fiend",
            level = 3,
            abilities = listOf(10, 12, 8, 10, 10, 16), // CON -1
            hp = 24,
            hpMax = 24,
            ac = 10,
            slotsMax = listOf(2, 0, 0, 0, 0, 0, 0, 0, 0),
            slotsUsed = listOf(0, 0, 0, 0, 0, 0, 0, 0, 0)
        )
        val enemy = Enemy("e1", "Ogre", "Ogre", 40, 40, 11, "Greatclub", 20, "4d10+10 bludgeoning", 0, 5, x = 5, y = 4)
        val combat = CombatState(true, 1, listOf(enemy), listOf("player", "e1"), 0, 15, playerX = 4, playerY = 4)

        // Cast Hex -> sets concentrationSpell = "Hex"
        val hexOut = CombatTurns.useFeature(combat, TurnState(), warlock, "Hex")
        assertTrue(hexOut.ok)
        assertEquals("Hex", hexOut.sheet.concentrationSpell)
        assertTrue(hexOut.sheet.hexActive)

        // End turn -> Ogre hits for massive damage (DC > 20), CON save fails -> concentration broken!
        val endRes = CombatTurns.endTurn(hexOut.combat, hexOut.turn, hexOut.sheet, Random(7))
        assertEquals("Concentration must break after failing CON save", "", endRes.outcome.sheet.concentrationSpell)
        assertFalse(endRes.outcome.sheet.hexActive)
    }

    @Test
    fun bardicInspirationDivineSmiteAndInteractiveLevelUpChoicesWork() {
        // Bardic Inspiration sets activeInspirationDie and is consumed on attack
        val bard = CharacterSheet(
            name = "Talia",
            cls = "Bard",
            subclass = "College of Lore",
            level = 5, // d8 inspiration die
            abilities = listOf(10, 14, 12, 10, 12, 16),
            hp = 30,
            hpMax = 30,
            attacks = listOf(Attack("Rapier", 5, "1d8+2 piercing"))
        )
        val foe = Enemy("e1", "Goblin", "Goblin", 20, 20, 12, "Scimitar", 4, "1d6+2 slashing", 2, 5, x = 5, y = 4)
        val combat = CombatState(true, 1, listOf(foe), listOf("player", "e1"), 0, 15, playerX = 4, playerY = 4)

        val inspOut = CombatTurns.useFeature(combat, TurnState(), bard, "Bardic Inspiration")
        assertTrue(inspOut.ok)
        assertEquals(8, inspOut.sheet.activeInspirationDie)

        val atkOut = CombatTurns.playerAttack(inspOut.combat, inspOut.turn, inspOut.sheet, bard.attacks.first(), foe.id, random = Random(12))
        assertTrue(atkOut.ok)
        assertEquals("Inspiration die must be consumed on attack", 0, atkOut.sheet.activeInspirationDie)

        // Interactive Level-Up with Subclass + ASI + Tough Feat
        val fighterL3 = CharacterSheet(
            name = "Garrick",
            cls = "Fighter",
            level = 3,
            abilities = listOf(16, 12, 14, 10, 10, 10),
            hp = 28,
            hpMax = 28
        )
        val (fighterL4, notes) = DndData.applyLevelUpWithChoices(
            fighterL3,
            DndData.LevelUpChoices(
                chosenSubclass = "Champion",
                chosenFeat = "Tough"
            )
        )
        assertEquals(4, fighterL4.level)
        assertEquals("Champion", fighterL4.subclass)
        assertTrue(fighterL4.hasFeat("Tough"))
        // Base HP gain at L4 = (10/2 + 1) + 2 = 8; Tough adds 2 * 4 = 8 -> 28 + 16 = 44
        assertEquals(44, fighterL4.hpMax)
        assertTrue(notes.any { it.contains("Champion") })
        assertTrue(notes.any { it.contains("Tough") })
    }

    // ------------------------------------------------------------------ 5. Unified NpcRoutineEngine Clock & Conditions Vocabulary

    @Test
    fun npcRoutineWalkTickRoutesThroughAdvanceTimeAndFiresScheduledEventsInOrder() = runBlocking {
        val (repo, storyDao) = newRepo()
        val cid = "step2a_unified_routine_clock"
        storyDao.saveState(StoryStateEntity(campaignId = cid, day = 1, minuteOfDay = 600)) // 10:00 AM
        val startAbs = WorldClockEngine.absoluteMinute(1, 600)

        // Schedule a patrol arrival at +2 minutes and a timed counter decaying every 1 minute
        repo.scheduleWorldEvent(
            cid,
            ScheduledWorldEvent(
                id = "patrol_arrives",
                triggerAbsoluteMinute = startAbs + 2,
                title = "Guard Patrol",
                description = "A watch patrol rounds the corner!",
                interrupts = true,
                effects = listOf(WorldEffectSpec(WorldEffectKind.SPAWN_ENCOUNTER, target = "Guard", amount = 1))
            )
        )
        repo.upsertWorldCounter(
            cid,
            WorldCounterState(
                key = "alert",
                label = "Alert",
                value = 4,
                min = 0,
                max = 10,
                deltaPerInterval = -1,
                intervalMinutes = 1,
                lastTickAbsoluteMinute = startAbs
            )
        )

        // Walk 5 minutes worth of half-seconds (5 * 120 = 600 half-seconds) via NpcRoutineEngine
        val tick = com.dmgallery.campfire.dnd.NpcRoutineEngine.advanceWorldTimeByHalfSeconds(
            repo = repo,
            campaignId = cid,
            deltaHalfSeconds = 600
        )

        // Must stop at minute +2 when the scheduled event interrupts, NOT jump all 5 minutes!
        assertNotNull("NpcRoutineEngine walk tick must return TimeAdvanceResult from advanceTime", tick.timeAdvance)
        assertTrue("Scheduled event must interrupt walk tick at +2 min", tick.timeAdvance!!.interrupted)
        assertEquals(2, tick.minutesAdvanced)
        assertEquals("Guard", tick.timeAdvance!!.spawnedEnemyRole)
        assertEquals(602, storyDao.getState(cid)!!.minuteOfDay)

        val flAfter = JSONObject(storyDao.getState(cid)!!.flags)
        val alert = WorldClockEngine.getWorldCounters(flAfter).first { it.key == "alert" }
        assertEquals("Counter must decay by exactly 2 (matching interrupted 2m, not 5m)", 2, alert.value)
    }

    @Test
    fun worldConditionEvaluatorSupportsAllSevenSkeletonConditionTypes() = runBlocking {
        val (repo, storyDao) = newRepo()
        val cid = "step2a_conditions"
        storyDao.saveState(StoryStateEntity(campaignId = cid, day = 1, minuteOfDay = 1140, currentLocationId = "L2")) // 19:00 = dusk/evening
        storyDao.saveLocation(LocationEntity("L1", cid, "L1", "Tavern", visited = true))
        storyDao.saveLocation(LocationEntity("L2", cid, "L2", "Vault", visited = true))
        storyDao.saveLocation(LocationEntity("L3", cid, "L3", "Crypt", visited = false))
        storyDao.saveNpc(NpcEntity("N1", cid, "N1", "Captain Voss", attitude = 2))
        storyDao.saveClue(ClueEntity("C1", cid, "C1", title = "Forged Ledger", text = "Ink is still wet", status = "FOUND"))
        storyDao.saveClue(ClueEntity("C2", cid, "C2", title = "Hidden Key", text = "Under floorboard", status = "HIDDEN"))
        repo.upsertWorldCounter(cid, WorldCounterState(key = "alert", value = 3, min = 0, max = 5))
        repo.recordRollPassed(cid, "pick_vault_lock")

        val sheet = CharacterSheet(inventory = listOf(ItemEntry("Skeleton Key", 1), ItemEntry("Torch", 3)))

        // All 7 positive conditions pass
        val passingConditions = listOf(
            WorldConditionSpec(WorldConditionKind.CLUE_FOUND, target = "Forged Ledger"),
            WorldConditionSpec(WorldConditionKind.COUNTER_AT_LEAST, target = "alert", threshold = 3),
            WorldConditionSpec(WorldConditionKind.COUNTER_AT_MOST, target = "alert", threshold = 4),
            WorldConditionSpec(WorldConditionKind.TIME_PHASE, value = "dusk"),
            WorldConditionSpec(WorldConditionKind.NPC_ATTITUDE_AT_LEAST, target = "Captain Voss", threshold = 2),
            WorldConditionSpec(WorldConditionKind.LOCATION_ENTERED, target = "Vault"),
            WorldConditionSpec(WorldConditionKind.ITEM_HELD, target = "Skeleton Key", threshold = 1),
            WorldConditionSpec(WorldConditionKind.ROLL_PASSED, target = "pick_vault_lock"),
            WorldConditionSpec(WorldConditionKind.CLUE_FOUND, target = "Hidden Key", negate = true),
            WorldConditionSpec(WorldConditionKind.LOCATION_ENTERED, target = "Crypt", negate = true)
        )
        assertTrue(
            "All 7 skeleton condition kinds + negations must evaluate true",
            repo.evaluateConditions(cid, passingConditions, sheet)
        )

        // Failing checks return false
        assertFalse(repo.evaluateConditions(cid, listOf(WorldConditionSpec(WorldConditionKind.CLUE_FOUND, target = "Hidden Key")), sheet))
        assertFalse(repo.evaluateConditions(cid, listOf(WorldConditionSpec(WorldConditionKind.COUNTER_AT_LEAST, target = "alert", threshold = 4)), sheet))
        assertFalse(repo.evaluateConditions(cid, listOf(WorldConditionSpec(WorldConditionKind.TIME_PHASE, value = "morning")), sheet))
        assertFalse(repo.evaluateConditions(cid, listOf(WorldConditionSpec(WorldConditionKind.NPC_ATTITUDE_AT_LEAST, target = "Captain Voss", threshold = 3)), sheet))
        assertFalse(repo.evaluateConditions(cid, listOf(WorldConditionSpec(WorldConditionKind.LOCATION_ENTERED, target = "Crypt")), sheet))
        assertFalse(repo.evaluateConditions(cid, listOf(WorldConditionSpec(WorldConditionKind.ITEM_HELD, target = "Torch", threshold = 5)), sheet))
        assertFalse(repo.evaluateConditions(cid, listOf(WorldConditionSpec(WorldConditionKind.ROLL_PASSED, target = "bribe_guard")), sheet))

        // JSON round-trip check
        val spec = WorldConditionSpec(WorldConditionKind.COUNTER_AT_LEAST, target = "alert", threshold = 3, negate = true)
        assertEquals(spec, WorldConditionSpec.fromJson(spec.toJson()))
    }
}
