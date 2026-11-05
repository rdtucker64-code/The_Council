package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import kotlin.random.Random

class Phase0BaselineTest {

    @Before
    fun setUp() {
        CampaignAliasResolver.clearActiveSkin()
    }

    // -------------------------------------------------------------------------
    // 1. RollEngine.roll / degreeFor / outcomeTierFor
    // -------------------------------------------------------------------------
    @Test
    fun testRollEngineLogic() {
        // Test degreeFor
        val (critSucc, critSuccDegree) = RollEngine.degreeFor(kept = 20, total = 25, dc = 15)
        assertTrue(critSucc)
        assertEquals(Degree.CRITICAL_SUCCESS, critSuccDegree)

        val (critFail, critFailDegree) = RollEngine.degreeFor(kept = 1, total = 5, dc = 10)
        assertFalse(critFail)
        assertEquals(Degree.CRITICAL_FAIL, critFailDegree)

        val (clearSucc, clearSuccDegree) = RollEngine.degreeFor(kept = 15, total = 20, dc = 15)
        assertTrue(clearSucc)
        assertEquals(Degree.SUCCESS_CLEAR, clearSuccDegree)

        val (plainSucc, plainSuccDegree) = RollEngine.degreeFor(kept = 12, total = 16, dc = 15)
        assertTrue(plainSucc)
        assertEquals(Degree.SUCCESS, plainSuccDegree)

        val (failBad, failBadDegree) = RollEngine.degreeFor(kept = 5, total = 8, dc = 15)
        assertFalse(failBad)
        assertEquals(Degree.FAIL_BADLY, failBadDegree)

        // Test outcomeTierFor
        assertEquals(RollOutcomeTier.CRIT_SUCCESS, RollEngine.outcomeTierFor(kept = 20, total = 25, dc = 15))
        assertEquals(RollOutcomeTier.NAT_1, RollEngine.outcomeTierFor(kept = 1, total = 5, dc = 10))
        assertEquals(RollOutcomeTier.SUCCESS, RollEngine.outcomeTierFor(kept = 15, total = 20, dc = 15))
        assertEquals(RollOutcomeTier.NEAR_MISS, RollEngine.outcomeTierFor(kept = 10, total = 13, dc = 15)) // missed by 2
        assertEquals(RollOutcomeTier.FAIL, RollEngine.outcomeTierFor(kept = 5, total = 8, dc = 15))

        // Test RollEngine.roll
        val resolved = ResolvedRoll(label = "Stealth", modifier = 5, source = RollSource.SHEET_SKILL)
        val fixedRandom = Random(42)
        val result = RollEngine.roll(resolved, Difficulty.MEDIUM, RollMode.NORMAL, fixedRandom)
        assertEquals(13, result.dc) // Medium DC
        assertEquals(resolved, result.resolved)
        assertTrue(result.d20.total == result.d20.kept + 5)
    }

    // -------------------------------------------------------------------------
    // 2. DiceRoller.rollD20 and rollDamage (including crit doubling)
    // -------------------------------------------------------------------------
    @Test
    fun testDiceRollerD20AndDamageCrits() {
        val seed = Random(100)

        // Normal d20 roll
        val normalD20 = DiceRoller.rollD20(mod = 3, mode = RollMode.NORMAL, random = seed)
        assertTrue(normalD20.kept in 1..20)
        assertEquals(normalD20.kept + 3, normalD20.total)
        assertNull(normalD20.raw2)

        // Advantage d20 roll
        val advD20 = DiceRoller.rollD20(mod = 2, mode = RollMode.ADVANTAGE, random = seed)
        assertNotNull(advD20.raw2)
        assertEquals(maxOf(advD20.raw1, advD20.raw2!!), advD20.kept)

        // Damage roll non-crit
        val normalDamage = DiceRoller.rollDamage("2d6+4 slashing", crit = false, random = seed)
        assertNotNull(normalDamage)
        assertEquals(2, normalDamage?.rolls?.size)
        assertEquals(4, normalDamage?.modifier)
        assertFalse(normalDamage!!.isCrit)
        assertEquals("slashing", normalDamage.damageType)

        // Damage roll crit (doubles dice from 2d6 to 4d6)
        val critDamage = DiceRoller.rollDamage("2d6+4 slashing", crit = true, random = seed)
        assertNotNull(critDamage)
        assertEquals(4, critDamage?.rolls?.size)
        assertEquals(4, critDamage?.modifier) // flat modifier is unchanged
        assertTrue(critDamage!!.isCrit)
    }

    // -------------------------------------------------------------------------
    // 3. DmReplyParser.parse (options, [ROLL:], [ENCOUNTER:], [COMBAT END], unrecognized)
    // -------------------------------------------------------------------------
    @Test
    fun testDmReplyParserAllTags() {
        // Standard reply with options
        val optionText = """
            You stand at a crossroads in the dark forest.
            1. [Perception, Easy] Search the bushes for tracks.
            2. [Athletics, Hard] Scale the cliff face.
            3. Light a torch and wait.
        """.trimIndent()
        val parsedOptions = DmReplyParser.parse(optionText)
        assertEquals("You stand at a crossroads in the dark forest.", parsedOptions.narration)
        assertEquals(3, parsedOptions.options.size)
        assertEquals("Search the bushes for tracks.", parsedOptions.options[0].text)
        assertEquals("Perception", parsedOptions.options[0].skill)
        assertEquals(Difficulty.EASY, parsedOptions.options[0].difficulty)
        assertEquals("Scale the cliff face.", parsedOptions.options[1].text)
        assertEquals("Athletics", parsedOptions.options[1].skill)
        assertEquals(Difficulty.HARD, parsedOptions.options[1].difficulty)

        // ROLL tag
        val rollText = """
            The lock is intricate and rusted.
            [ROLL: Sleight of Hand, Medium]
        """.trimIndent()
        val parsedRoll = DmReplyParser.parse(rollText)
        assertNotNull(parsedRoll.pendingRoll)
        assertEquals("Sleight of Hand", parsedRoll.pendingRoll?.first)
        assertEquals(Difficulty.MEDIUM, parsedRoll.pendingRoll?.second)

        // ENCOUNTER tag
        val encounterText = """
            Shadows leap from the canopy!
            [ENCOUNTER: Goblin Raider x2, Orc Berserker x1]
        """.trimIndent()
        val parsedEncounter = DmReplyParser.parse(encounterText)
        assertNotNull(parsedEncounter.encounter)
        assertEquals("Goblin Raider x2, Orc Berserker x1", parsedEncounter.encounter)

        // COMBAT END tag
        val combatEndText = """
            The last enemy drops. Silence fills the chamber.
            [COMBAT END]
        """.trimIndent()
        val parsedCombatEnd = DmReplyParser.parse(combatEndText)
        assertTrue(parsedCombatEnd.combatEnd)

        // Unrecognized brackets should not crash or ruin narration
        val unknownTagText = """
            You feel a strange surge of magic. [UNKNOWN_TAG: 123] What will you do next?
            1. Investigate the altar.
        """.trimIndent()
        val parsedUnknown = DmReplyParser.parse(unknownTagText)
        assertNotNull(parsedUnknown)
        assertEquals(1, parsedUnknown.options.size)
    }

    // -------------------------------------------------------------------------
    // 4. CombatEngine.parseEncounterTag and parseNpcStats
    // -------------------------------------------------------------------------
    @Test
    fun testCombatEngineEncounterAndNpcStats() {
        val encounterTag = "[ENCOUNTER: Goblin x2, Bugbear x1]"
        val parsedPairs = CombatEngine.parseEncounterTag(encounterTag)
        assertEquals(2, parsedPairs.size)
        assertEquals("Goblin", parsedPairs[0].first)
        assertEquals(2, parsedPairs[0].second)
        assertEquals("Bugbear", parsedPairs[1].first)
        assertEquals(1, parsedPairs[1].second)

        // parseNpcStats with fallback and explicit stats
        val guardStats = CombatEngine.parseNpcStats("", "Guard")
        assertTrue(guardStats.hpMax > 0)
        assertTrue(guardStats.ac > 0)

        val customStatText = "HP 45 AC 16 Greataxe +6 (2d8+3)"
        val customStats = CombatEngine.parseNpcStats(customStatText, "Custom Boss")
        assertEquals(45, customStats.hpMax)
        assertEquals(16, customStats.ac)
        assertEquals(6, customStats.attackBonus)
        assertEquals("2d8+3", customStats.damageExpr)
    }

    // -------------------------------------------------------------------------
    // 5. CampaignAliasResolver skin mapping
    // -------------------------------------------------------------------------
    @Test
    fun testCampaignAliasResolverSkinMapping() {
        val sciFiSkin = CampaignSkin(
            species = listOf("Android", "Human"),
            classNames = mapOf("Fighter" to "Enforcer", "Wizard" to "Techie"),
            weaponNames = mapOf("Shortsword" to "Laser Blade", "Longbow" to "Plasma Rifle"),
            enemyNames = mapOf(
                "minion" to listOf("Security Bot"),
                "boss" to listOf("Cyber Warlord")
            ),
            currencySingular = "credit",
            currencyPlural = "credits"
        )
        CampaignAliasResolver.setActiveSkin("test_camp_1", sciFiSkin)

        // Check alias mapping
        assertEquals("Fighter", CampaignAliasResolver.resolveClass("Enforcer"))
        assertEquals("Shortsword", CampaignAliasResolver.resolveWeapon("Laser Blade"))
        assertEquals("minion", CampaignAliasResolver.resolveEnemyRole("Security Bot"))
        assertEquals("boss", CampaignAliasResolver.resolveEnemyRole("Cyber Warlord"))

        CampaignAliasResolver.clearActiveSkin()
    }

    // -------------------------------------------------------------------------
    // 6. CombatTurns.playerAttack economy
    // -------------------------------------------------------------------------
    @Test
    fun testCombatTurnsPlayerAttackEconomy() {
        val sheet = CharacterSheet(
            name = "Thorin",
            cls = "Fighter",
            level = 1, // 1 attack per Action
            hp = 20,
            hpMax = 20,
            attacks = listOf(Attack("Battleaxe", 5, "1d8+3"))
        )
        val enemy = Enemy(id = "e1", baseName = "Goblin", label = "Goblin", hp = 10, hpMax = 10, ac = 12, x = 1, y = 0)
        val combat = CombatState(
            active = true,
            round = 1,
            enemies = listOf(enemy),
            turnOrder = listOf("player", "e1"),
            turnIndex = 0,
            playerInitiative = 15,
            playerX = 0,
            playerY = 0
        )
        val turn = TurnState(
            economy = TurnEconomy(actionUsed = false, attacksLeft = 0)
        )
        val rng = Random(42)

        // 1st attack: spends the action (actionUsed becomes true, attacksLeft becomes 0)
        val outcome1 = CombatTurns.playerAttack(
            combat, turn, sheet, sheet.attacks[0], targetId = "e1", random = rng
        )
        assertTrue(outcome1.ok)
        assertTrue(outcome1.turn.economy.actionUsed)
        assertEquals(0, outcome1.turn.economy.attacksLeft)

        // 2nd attack on same turn: no action left -> should fail (ok = false)
        val outcome2 = CombatTurns.playerAttack(
            outcome1.combat, outcome1.turn, outcome1.sheet, sheet.attacks[0], targetId = "e1", random = rng
        )
        assertFalse(outcome2.ok)
        assertTrue(outcome2.message.contains("No action left"))

        // Multiattack test: Fighter Level 5 (2 attacks per action)
        val lvl5Sheet = sheet.copy(level = 5)
        val freshTurn = TurnState(economy = TurnEconomy(actionUsed = false, attacksLeft = 0))

        val lvl5Outcome1 = CombatTurns.playerAttack(
            combat, freshTurn, lvl5Sheet, lvl5Sheet.attacks[0], targetId = "e1", random = rng
        )
        assertTrue(lvl5Outcome1.ok)
        assertTrue(lvl5Outcome1.turn.economy.actionUsed)
        assertEquals(1, lvl5Outcome1.turn.economy.attacksLeft) // 1 extra attack left in action

        // 2nd attack consumes attacksLeft
        val lvl5Outcome2 = CombatTurns.playerAttack(
            lvl5Outcome1.combat, lvl5Outcome1.turn, lvl5Outcome1.sheet, lvl5Sheet.attacks[0], targetId = "e1", random = rng
        )
        assertTrue(lvl5Outcome2.ok)
        assertEquals(0, lvl5Outcome2.turn.economy.attacksLeft)

        // 3rd attack fails
        val lvl5Outcome3 = CombatTurns.playerAttack(
            lvl5Outcome2.combat, lvl5Outcome2.turn, lvl5Outcome2.sheet, lvl5Sheet.attacks[0], targetId = "e1", random = rng
        )
        assertFalse(lvl5Outcome3.ok)
        assertTrue(lvl5Outcome3.message.contains("No action left"))
    }

    // -------------------------------------------------------------------------
    // 7. Campaign JSON Fixture compatibility check
    // -------------------------------------------------------------------------
    @Test
    fun testCampaignJsonFixtureLoading() {
        val sheetJson = JSONObject().apply {
            put("name", "Vaelen")
            put("race", "Elf")
            put("cls", "Ranger")
            put("level", 3)
            put("hpMax", 24)
            put("hp", 20)
            put("tempHp", 0)
            put("ac", 15)
            put("speed", 30)
            put("abilities", JSONArray(listOf(10, 16, 14, 12, 14, 8)))
            put("skills", JSONArray(listOf(
                JSONObject().put("n", "Stealth").put("m", 5),
                JSONObject().put("n", "Perception").put("m", 4)
            )))
            put("attacks", JSONArray(listOf(
                JSONObject().put("n", "Longbow").put("b", 7).put("d", "1d8+3 piercing")
            )))
            put("slotsMax", JSONArray(listOf(3, 0, 0, 0, 0, 0, 0, 0, 0)))
            put("slotsUsed", JSONArray(listOf(1, 0, 0, 0, 0, 0, 0, 0, 0)))
            put("spells", JSONArray(listOf(
                JSONObject().put("n", "Hunter's Mark").put("l", 1)
            )))
            put("inventory", JSONArray(listOf(
                JSONObject().put("n", "Arrow").put("q", 20),
                JSONObject().put("n", "Rations").put("q", 5)
            )))
            put("gold", 45)
            put("conditions", JSONArray(listOf("hidden")))
            put("notes", "Veteran of the Greenwood")
            put("saveProfs", JSONArray(listOf("DEX", "STR")))
            put("xp", 900)
        }

        val combatJson = JSONObject().apply {
            put("active", true)
            put("round", 2)
            put("enemies", JSONArray(listOf(
                JSONObject().apply {
                    put("id", "goblin_1")
                    put("baseName", "Goblin")
                    put("label", "Goblin Scout")
                    put("hp", 7)
                    put("hpMax", 12)
                    put("ac", 13)
                    put("x", 4)
                    put("y", 3)
                    put("initMod", 2)
                    put("attackBonus", 4)
                    put("damageExpr", "1d6+2 piercing")
                }
            )))
            put("turnOrder", JSONArray(listOf("player", "goblin_1")))
            put("turnIndex", 0)
            put("playerInitiative", 18)
            put("playerX", 2)
            put("playerY", 3)
        }

        val skinJson = JSONObject().apply {
            put("species", JSONArray(listOf("Human", "Elf", "Dwarf")))
            put("currencySingular", "gold piece")
            put("currencyPlural", "gold pieces")
            put("classNames", JSONObject().apply {
                put("Fighter", "Warrior")
                put("Ranger", "Scout")
            })
            put("weaponNames", JSONObject().apply {
                put("Longbow", "Composite Bow")
            })
            put("enemyNames", JSONObject().apply {
                put("minion", JSONArray(listOf("Goblin Scout", "Goblin Warrior")))
            })
        }

        // Deserialize
        val loadedSheet = CharacterSheet.fromJson(sheetJson)
        val loadedCombat = CombatState.fromJson(combatJson)
        val loadedSkin = CampaignSkin.fromJson(skinJson)

        // Verify CharacterSheet
        assertEquals("Vaelen", loadedSheet.name)
        assertEquals("Elf", loadedSheet.race)
        assertEquals("Ranger", loadedSheet.cls)
        assertEquals(3, loadedSheet.level)
        assertEquals(20, loadedSheet.hp)
        assertEquals(24, loadedSheet.hpMax)
        assertEquals(15, loadedSheet.ac)
        assertEquals(16, loadedSheet.abilities[1]) // DEX
        assertEquals(2, loadedSheet.skills.size)
        assertEquals("Stealth", loadedSheet.skills[0].name)
        assertEquals(5, loadedSheet.skills[0].mod)
        assertEquals(45, loadedSheet.gold)
        assertTrue(loadedSheet.conditions.contains("hidden"))
        assertTrue(loadedSheet.saveProfs.contains("DEX"))

        // Verify CombatState
        assertTrue(loadedCombat.active)
        assertEquals(2, loadedCombat.round)
        assertEquals(1, loadedCombat.enemies.size)
        assertEquals("Goblin Scout", loadedCombat.enemies[0].label)
        assertEquals(7, loadedCombat.enemies[0].hp)
        assertEquals(2, loadedCombat.playerX)
        assertEquals(3, loadedCombat.playerY)
        assertEquals(18, loadedCombat.playerInitiative)

        // Verify CampaignSkin
        assertEquals("gold piece", loadedSkin.currencySingular)
        assertEquals("gold pieces", loadedSkin.currencyPlural)
        assertEquals("Warrior", loadedSkin.classNames["Fighter"])
        assertEquals("Composite Bow", loadedSkin.weaponNames["Longbow"])
        assertEquals(listOf("Goblin Scout", "Goblin Warrior"), loadedSkin.enemyNames["minion"])
    }
}
