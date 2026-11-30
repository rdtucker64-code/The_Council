package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class RollEngineTest {

    private val testSheet = CharacterSheet(
        name = "Kaelen",
        level = 1,
        abilities = listOf(10, 14, 12, 8, 16, 10), // STR 10 (+0), DEX 14 (+2), CON 12 (+1), INT 8 (-1), WIS 16 (+3), CHA 10 (+0)
        skills = listOf(SkillEntry("Stealth", 5)),
        attacks = listOf(Attack("Shortsword", 4, "1d6+2"), Attack("Bow", 5, "1d6+2")),
        saveProfs = listOf("DEX")
    )

    @Test
    fun testModifierForResolution() {
        // Unlisted Perception check uses WIS mod (+3)
        val perception = RollEngine.modifierFor(testSheet, "Roll Perception check")
        assertEquals(3, perception.modifier)
        assertEquals("Perception", perception.label)
        assertEquals(RollSource.SKILL_ABILITY, perception.source)

        // Listed Stealth uses sheet skill mod (+5)
        val stealth = RollEngine.modifierFor(testSheet, "Roll Stealth")
        assertEquals(5, stealth.modifier)
        assertEquals("Stealth", stealth.label)
        assertEquals(RollSource.SHEET_SKILL, stealth.source)

        // DEX save uses DEX mod (+2) + profBonus (+2) = +4
        val dexSave = RollEngine.modifierFor(testSheet, "DEX saving throw")
        assertEquals(4, dexSave.modifier)
        assertEquals("DEX save", dexSave.label)
        assertEquals(RollSource.SAVE, dexSave.source)

        // Strength save uses STR mod (+0), not in saveProfs
        val strSave = RollEngine.modifierFor(testSheet, "Strength save")
        assertEquals(0, strSave.modifier)
        assertEquals("STR save", strSave.label)
        assertEquals(RollSource.SAVE, strSave.source)

        // Wisdom save uses WIS mod (+3), not in saveProfs
        val wisSave = RollEngine.modifierFor(testSheet, "Wisdom save")
        assertEquals(3, wisSave.modifier)
        assertEquals("WIS save", wisSave.label)
        assertEquals(RollSource.SAVE, wisSave.source)

        // Initiative uses DEX mod (+2)
        val initiative = RollEngine.modifierFor(testSheet, "Initiative")
        assertEquals(2, initiative.modifier)
        assertEquals("Initiative", initiative.label)
        assertEquals(RollSource.INITIATIVE, initiative.source)

        // "strike the dummy" does not match "str" because "str" is part of "strike"
        val strike = RollEngine.modifierFor(testSheet, "strike the dummy")
        assertEquals(0, strike.modifier)
        assertEquals("strike the dummy", strike.label)
        assertEquals(RollSource.NONE, strike.source)

        // Athletics uses unlisted STR mod (+0)
        val athletics = RollEngine.modifierFor(testSheet, "Athletics")
        assertEquals(0, athletics.modifier)
        assertEquals("Athletics", athletics.label)
        assertEquals(RollSource.SKILL_ABILITY, athletics.source)

        // Shortsword attack uses attack bonus (+4)
        val shortsword = RollEngine.modifierFor(testSheet, "Shortsword attack")
        assertEquals(4, shortsword.modifier)
        assertEquals("Shortsword", shortsword.label)
        assertEquals(RollSource.ATTACK, shortsword.source)

        // Null sheet returns modifier 0 with NONE source
        val nullRes = RollEngine.modifierFor(null, "Perception")
        assertEquals(0, nullRes.modifier)
        assertEquals("Perception", nullRes.label)
        assertEquals(RollSource.NONE, nullRes.source)
    }

    @Test
    fun testPerceptionUnlistedVsListed() {
        // Unlisted Perception on testSheet (WIS 16 -> +3)
        val unlisted = RollEngine.modifierFor(testSheet, "Perception")
        assertEquals(3, unlisted.modifier)
        assertEquals(RollSource.SKILL_ABILITY, unlisted.source)

        // Listed Perception on a sheet that specifies Perception +7
        val listedSheet = testSheet.copy(skills = testSheet.skills + SkillEntry("Perception", 7))
        val listed = RollEngine.modifierFor(listedSheet, "Perception")
        assertEquals(7, listed.modifier)
        assertEquals(RollSource.SHEET_SKILL, listed.source)
    }

    @Test
    fun testWisSaveWithAndWithoutProficiencyAtLevel5() {
        // Level 5 gives profBonus +3 (2 + (5-1)/4 = 3)
        // WIS 16 mod +3. Without prof = +3. With prof = +6.
        val sheetNoProf = CharacterSheet(level = 5, abilities = listOf(10, 10, 10, 10, 16, 10), saveProfs = emptyList())
        val sheetWithProf = CharacterSheet(level = 5, abilities = listOf(10, 10, 10, 10, 16, 10), saveProfs = listOf("WIS"))

        val saveNoProf = RollEngine.modifierFor(sheetNoProf, "Wisdom save")
        assertEquals(3, saveNoProf.modifier)

        val saveWithProf = RollEngine.modifierFor(sheetWithProf, "Wisdom save")
        assertEquals(6, saveWithProf.modifier)
    }

    @Test
    fun testDexSaveVsDexterityStealth() {
        val dexSave = RollEngine.modifierFor(testSheet, "Dex save")
        assertEquals(RollSource.SAVE, dexSave.source)
        assertEquals("DEX save", dexSave.label)

        val dexStealth = RollEngine.modifierFor(testSheet, "Dexterity (Stealth)")
        assertEquals(RollSource.SHEET_SKILL, dexStealth.source)
        assertEquals("Stealth", dexStealth.label)
        assertEquals(5, dexStealth.modifier)
    }

    @Test
    fun testWordBoundaryMatchingBowVsElbow() {
        val elbow = RollEngine.modifierFor(testSheet, "elbow attack")
        assertEquals(0, elbow.modifier)
        assertEquals(RollSource.NONE, elbow.source)

        val bow = RollEngine.modifierFor(testSheet, "Shoot the Bow")
        assertEquals(5, bow.modifier)
        assertEquals(RollSource.ATTACK, bow.source)
    }

    @Test
    fun testDegreeForExactBoundaries() {
        val dc = 15

        // total = dc - 5 (10) -> FAIL_BADLY
        val d1 = RollEngine.degreeFor(kept = 10, total = 10, dc = dc)
        assertFalse(d1.first)
        assertEquals(Degree.FAIL_BADLY, d1.second)

        // total = dc - 4 (11) -> FAIL
        val d2 = RollEngine.degreeFor(kept = 10, total = 11, dc = dc)
        assertFalse(d2.first)
        assertEquals(Degree.FAIL, d2.second)

        // total = dc + 4 (19) -> SUCCESS
        val d3 = RollEngine.degreeFor(kept = 10, total = 19, dc = dc)
        assertTrue(d3.first)
        assertEquals(Degree.SUCCESS, d3.second)

        // total = dc + 5 (20) -> SUCCESS_CLEAR
        val d4 = RollEngine.degreeFor(kept = 10, total = 20, dc = dc)
        assertTrue(d4.first)
        assertEquals(Degree.SUCCESS_CLEAR, d4.second)
    }

    @Test
    fun testOutcomeTiersAndFailForwardDirectives() {
        val dc = 15
        assertEquals(RollOutcomeTier.CRIT_SUCCESS, RollEngine.outcomeTierFor(kept = 20, total = 22, dc = dc))
        assertEquals(RollOutcomeTier.SUCCESS, RollEngine.outcomeTierFor(kept = 14, total = 15, dc = dc))
        assertEquals(RollOutcomeTier.NEAR_MISS, RollEngine.outcomeTierFor(kept = 11, total = 12, dc = dc)) // missed by 3
        assertEquals(RollOutcomeTier.NEAR_MISS, RollEngine.outcomeTierFor(kept = 13, total = 14, dc = dc)) // missed by 1
        assertEquals(RollOutcomeTier.FAIL, RollEngine.outcomeTierFor(kept = 10, total = 11, dc = dc))      // missed by 4
        assertEquals(RollOutcomeTier.NAT_1, RollEngine.outcomeTierFor(kept = 1, total = 3, dc = dc))       // nat 1

        val clue = TrackedClue(
            title = "Cut Elevator Cable",
            text = "The elevator control wire was cleanly severed with wire cutters.",
            location = "Lobby",
            route = "search",
            pointsTo = "Sabotaged Generator",
            found = false
        )

        // Near miss carries clue + cost
        val nearMissResult = RollResult(
            resolved = ResolvedRoll("Investigation", 1, RollSource.SKILL_ABILITY),
            d20 = D20Result(11, null, 11, 1, 12, isNat20 = false, isNat1 = false, mode = RollMode.NORMAL),
            difficulty = Difficulty.MEDIUM,
            dc = 13,
            success = false,
            degree = Degree.FAIL
        )
        assertEquals(RollOutcomeTier.NEAR_MISS, nearMissResult.outcomeTier)
        val siegeCost = RollConsequenceMenu.pick("escape_siege", RollOutcomeTier.NEAR_MISS, "Investigation", Random(1))
        assertNotNull(siegeCost)
        val nearMissMsg = RollEngine.buildRollMessageWithDirective(
            r = nearMissResult,
            actionContext = "inspect the control box",
            clue = clue,
            consequence = siegeCost
        )
        assertTrue(nearMissMsg.contains("NEAR MISS"))
        assertTrue(nearMissMsg.contains(clue.text))
        assertTrue(nearMissMsg.contains(siegeCost!!.narrative))

        // Fail carries consequence + named alternative route
        val failResult = RollResult(
            resolved = ResolvedRoll("Investigation", 1, RollSource.SKILL_ABILITY),
            d20 = D20Result(6, null, 6, 1, 7, isNat20 = false, isNat1 = false, mode = RollMode.NORMAL),
            difficulty = Difficulty.MEDIUM,
            dc = 13,
            success = false,
            degree = Degree.FAIL_BADLY
        )
        assertEquals(RollOutcomeTier.FAIL, failResult.outcomeTier)
        val siegeFailCons = RollConsequenceMenu.pick("escape_siege", RollOutcomeTier.FAIL, "Investigation", Random(2))
        val altRoute = ClueTracker.chooseAlternativeRoute(clue, "Investigation", "Lobby", listOf("Pavel"), listOf("Stairwell"))
        val failMsg = RollEngine.buildRollMessageWithDirective(
            r = failResult,
            actionContext = "search the panel",
            consequence = siegeFailCons,
            alternativeRoute = altRoute
        )
        assertTrue(failMsg.contains("FAIL FORWARD"))
        assertTrue(failMsg.contains(altRoute))
        assertTrue(failMsg.contains("Never repeat the same check"))

        // Nothing hidden here directive
        val emptyMsg = RollEngine.buildRollMessageWithDirective(
            r = nearMissResult,
            actionContext = "search the scratch on the wall",
            nothingHiddenHere = true
        )
        assertTrue(emptyMsg.contains("NOTHING HIDDEN HERE"))
        assertTrue(emptyMsg.contains("do NOT offer any further search"))
    }

    @Test
    fun testClueTrackerAndOptionFilteringAndEscapeClock() {
        val rawClues = listOf(
            TrackedClue("Fuse Key", "A brass maintenance key in the drawer", "Lobby", "search", "Elevator", false),
            TrackedClue("Pavel's Log", "Pavel saw sparks on Floor 2", "Pavel", "talk", "Elevator", false)
        )
        val rendered = ClueTracker.renderClueTrail(rawClues)
        val parsed = ClueTracker.parseClueTrail(rendered)
        assertEquals(2, parsed.size)
        assertTrue(ClueTracker.hasUnrevealedClueAt(parsed, "Lobby", emptyList()))
        assertFalse(ClueTracker.hasUnrevealedClueAt(parsed, "Rooftop", emptyList()))

        val next = ClueTracker.pickNextUnrevealedClue(parsed, "Lobby", emptyList(), "Investigation", "search drawer")
        assertNotNull(next)
        assertEquals("Fuse Key", next!!.title)

        val afterFound = ClueTracker.markClueFound(parsed, next)
        assertFalse("Lobby clue is now found", ClueTracker.hasUnrevealedClueAt(afterFound, "Lobby", emptyList()))
        val progress = ClueTracker.renderClueProgress(afterFound)
        assertTrue(progress.contains("Fuse Key"))

        // Escape clock counts turns and triggers wave on stage change
        val initialFields = mapOf(
            "Clock" to "Stage 1 (Turn 0): Breach; Stage 2 (Turn 3): Wave 1 [WAVE]; Stage 3 (Turn 6): Wave 2 [WAVE]",
            "Current stage" to "Stage 1 (Turn 0): Breach",
            "Turn counter" to "2",
            "Turns per stage" to "3",
            "Wave enemy" to "Zombie x2"
        )
        val tickUpdate = EscapeClockManager.advanceTurns(initialFields, ticks = 1)
        assertNotNull(tickUpdate)
        assertEquals(3, tickUpdate!!.turnCounter)
        assertTrue("Moving from turn 2 to turn 3 with 3 turns/stage must advance stage and trigger wave", tickUpdate.stageAdvanced)
        assertEquals("Stage 2 (Turn 3): Wave 1 [WAVE]", tickUpdate.currentStageText)
        assertEquals("Zombie x2", tickUpdate.waveEnemy)
    }

    @Test
    fun testNatural20BelowDcAndNatural1AboveDc() {
        // Nat 20 is automatic critical success regardless of modifier vs DC
        val nat20BelowDc = RollEngine.degreeFor(kept = 20, total = 12, dc = 15)
        assertTrue(nat20BelowDc.first)
        assertEquals(Degree.CRITICAL_SUCCESS, nat20BelowDc.second)

        // Nat 1 is automatic critical failure regardless of modifier vs DC
        val nat1AboveDc = RollEngine.degreeFor(kept = 1, total = 15, dc = 15)
        assertFalse(nat1AboveDc.first)
        assertEquals(Degree.CRITICAL_FAIL, nat1AboveDc.second)
    }

    @Test
    fun testDifficultyParseExtended() {
        assertEquals(Difficulty.VERY_HARD, Difficulty.parse("very hard"))
        assertEquals(Difficulty.VERY_HARD, Difficulty.parse("very_hard"))
        assertEquals(Difficulty.HARD, Difficulty.parse("DC 17"))
        assertEquals(Difficulty.MEDIUM, Difficulty.parse(""))
        assertEquals(Difficulty.MEDIUM, Difficulty.parse(null))
        assertEquals(Difficulty.MEDIUM, Difficulty.parse("roll d20"))
    }

    @Test
    fun testAdvantageAndDisadvantageRolls() {
        val seedRandom = Random(12345)

        val resAdv = DiceRoller.rollD20(mod = 0, mode = RollMode.ADVANTAGE, random = seedRandom)
        assertEquals(maxOf(resAdv.raw1, resAdv.raw2!!), resAdv.kept)

        val resDis = DiceRoller.rollD20(mod = 0, mode = RollMode.DISADVANTAGE, random = seedRandom)
        assertEquals(minOf(resDis.raw1, resDis.raw2!!), resDis.kept)
    }

    @Test
    fun testFromFieldsRogueDefaultSaves() {
        val rogueSheet = CharacterSheet.fromFields("Shadow", mapOf("class" to "Rogue"))
        assertEquals(listOf("DEX", "INT"), rogueSheet.saveProfs)
    }

    @Test
    fun testResultMessage() {
        val resolved = ResolvedRoll("Stealth", 4, RollSource.SHEET_SKILL)
        val rollResult = RollEngine.roll(resolved, Difficulty.MEDIUM, RollMode.NORMAL, Random(999))
        val msg = RollEngine.resultMessage(rollResult)

        assertTrue(msg.startsWith("[ROLL] Stealth (+4): d20"))
        assertTrue(msg.contains("vs DC 13:"))
    }

    @Test
    fun testSocialRollFailuresNeverDealDamageOrTriggerWaves() {
        val socialSkills = listOf("Persuasion", "Deception", "Intimidation", "Insight", "Performance")
        val themes = listOf("escape_siege", "stealth_infiltration", "investigation_heist", "standard")

        for (skill in socialSkills) {
            for (theme in themes) {
                for (seed in 1..20) {
                    val rnd = Random(seed)
                    val consequence = RollConsequenceMenu.pick(theme, RollOutcomeTier.FAIL, skill, rnd)
                    assertNotNull(consequence)
                    assertEquals("Social skill $skill must never deal HP damage", 0, consequence!!.hpDelta)
                    assertEquals("Social skill $skill must never advance threat clock", 0, consequence.clockTicks)
                    assertFalse("Social skill $skill must never trigger wave breach check", consequence.triggersWaveCheck)
                    assertTrue("Social skill $skill should produce social/narrative consequence", consequence.narrative.isNotBlank())
                }
            }
        }
    }

    @Test
    fun testKnowledgeRollFailuresNeverDealHpDamage() {
        val knowledgeSkills = listOf("Investigation", "Arcana", "History", "Nature", "Religion")
        val themes = listOf("escape_siege", "investigation_heist", "standard")

        for (skill in knowledgeSkills) {
            for (theme in themes) {
                for (seed in 1..10) {
                    val rnd = Random(seed)
                    val consequence = RollConsequenceMenu.pick(theme, RollOutcomeTier.FAIL, skill, rnd)
                    assertNotNull(consequence)
                    assertEquals("Knowledge skill $skill must never deal HP damage", 0, consequence!!.hpDelta)
                }
            }
        }
    }

    @Test
    fun testPhysicalCheckCanInflictMinorScrapesOnFailure() {
        val rnd = Random(1)
        val consequence = RollConsequenceMenu.pick("escape_siege", RollOutcomeTier.FAIL, "Athletics", rnd)
        assertNotNull(consequence)
        assertTrue(consequence!!.hpDelta in -2..0)
    }

    @Test
    fun testJobEntityDefaultsAndDayTracking() {
        val job = JobEntity(
            id = "job-1",
            campaignId = "camp-1",
            settlementId = "settle-1",
            title = "Caravan Guard",
            jobType = "Escort",
            issuer = "Trader Hal",
            description = "Protect shipment through Scorchlands",
            rewardGp = 50,
            rewardXp = 100,
            status = "AVAILABLE",
            postedDay = 3,
            expiresDay = 8
        )
        assertEquals("camp-1", job.campaignId)
        assertEquals("AVAILABLE", job.status)
        assertEquals(3, job.postedDay)
        assertEquals(8, job.expiresDay)
    }
}
