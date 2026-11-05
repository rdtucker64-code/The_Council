package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test

class CampaignBuilderTest {

    @Test
    fun testStoryPromptSelectionByLengthAndStructure() {
        // Long campaign + sandbox structure -> isOpenWorld == true
        val planLongSandbox = BuildPlan(length = "Long campaign", structure = "sandbox")
        assertTrue(planLongSandbox.isOpenWorld)
        val promptLongSandbox = BuilderPrompts.story(planLongSandbox)
        assertTrue(promptLongSandbox.contains("WORLD STATE:"))
        assertTrue(promptLongSandbox.contains("LOCAL HOOKS:"))
        assertTrue(promptLongSandbox.contains("THREADS:"))
        assertFalse(promptLongSandbox.contains("Villain plan:"))

        // Long campaign + journey structure -> isOpenWorld == true
        val planLongJourney = BuildPlan(length = "Long campaign", structure = "journey")
        assertTrue(planLongJourney.isOpenWorld)
        val promptLongJourney = BuilderPrompts.story(planLongJourney)
        assertTrue(promptLongJourney.contains("WORLD STATE:"))

        // Long campaign + political intrigue structure -> isOpenWorld == true
        val planLongIntrigue = BuildPlan(length = "Long campaign", structure = "political intrigue")
        assertTrue(planLongIntrigue.isOpenWorld)
        val promptLongIntrigue = BuilderPrompts.story(planLongIntrigue)
        assertTrue(promptLongIntrigue.contains("WORLD STATE:"))

        // Short arc + sandbox structure -> isOpenWorld == true
        val planShortSandbox = BuildPlan(length = "Short arc", structure = "sandbox")
        assertTrue(planShortSandbox.isOpenWorld)

        // Short arc + adventure structure -> isOpenWorld == false
        val planShortAdventure = BuildPlan(length = "Short arc", structure = "adventure")
        assertFalse(planShortAdventure.isOpenWorld)
        val promptShortAdventure = BuilderPrompts.story(planShortAdventure)
        assertTrue(promptShortAdventure.contains("ARC:"))
        assertTrue(promptShortAdventure.contains("Villain plan:"))

        // One-shot + sandbox -> isOpenWorld == false (One-shots keep arc/mystery prompts)
        val planOneShotSandbox = BuildPlan(length = "One-shot", structure = "sandbox")
        assertFalse(planOneShotSandbox.isOpenWorld)
        val promptOneShotSandbox = BuilderPrompts.story(planOneShotSandbox)
        assertTrue(promptOneShotSandbox.contains("ARC:"))

        // Mystery genre -> isMystery == true (Mystery keeps murder mystery prompt)
        val planMystery = BuildPlan(length = "Long campaign", structure = "closed mystery")
        assertTrue(planMystery.isMystery)
        assertFalse(planMystery.isOpenWorld)
        val promptMystery = BuilderPrompts.story(planMystery)
        assertTrue(promptMystery.contains("This is a murder mystery."))
    }

    @Test
    fun testPremiseClassifierAndEscapeSiegeTemplate() {
        val zombiePremise = "Me and the last few survivors of a zombie apocalypse have been holed into a skyscraper " +
                "for the past few months, supplies are low, the army is sending a helicopter to our location, " +
                "defenses have been broken through and we must fight off the invading hordes and make it to the roof."
        val classified = CampaignBuilder.classifyPremise(zombiePremise)
        assertEquals("escape_siege", classified)

        val mysteryPremise = "A wealthy lord is found murdered in his locked study during a thunderstorm."
        assertEquals("mystery", CampaignBuilder.classifyPremise(mysteryPremise))

        val dungeonPremise = "Delve into the ancient subterranean crypt of the sunken labyrinth."
        assertEquals("dungeon", CampaignBuilder.classifyPremise(dungeonPremise))

        val openWorldPremise = "An open-world sandbox where I roam the frontier taking odd jobs."
        assertEquals("open-world", CampaignBuilder.classifyPremise(openWorldPremise))

        val escapePlan = BuildPlan(length = "Short arc", structure = "escape_siege", archetype = "escape_siege", mainLocation = "Apex Tower")
        assertTrue(escapePlan.isEscapeOrSiege)
        assertFalse(escapePlan.isMystery)
        assertFalse(escapePlan.isOpenWorld)

        val escapePlacesPrompt = BuilderPrompts.places(escapePlan)
        assertTrue(escapePlacesPrompt.contains("linear location chain"))

        val escapeNpcsPrompt = BuilderPrompts.npcs(escapePlan)
        assertTrue(escapeNpcsPrompt.contains("Survivors cooperate by default"))

        val escapeStoryPrompt = BuilderPrompts.story(escapePlan)
        assertTrue(escapeStoryPrompt.contains("ESCAPE STATE:"))
        assertTrue(escapeStoryPrompt.contains("Location chain:"))
        assertTrue(escapeStoryPrompt.contains("counted in turns"))
        assertTrue(escapeStoryPrompt.contains("Wave enemy:"))
    }

    @Test
    fun testStructureValidationAndGateStrippingAndClueRepair() {
        val flawedBlocks = listOf(
            RawBlock(
                "ESCAPE STATE",
                "",
                listOf(
                    "Objective: Reach the roof before extraction",
                    "Clock: Stage 1 (Turn 0): Breach; Stage 2 (Turn 3): Wave 1 [WAVE]",
                    "Routes: Pavel demands safe passage to reveal how the elevator works"
                )
            ),
            RawBlock("SECRET", "Sabotaged Generator", listOf("Truth: Someone cut the backup line", "Revealed by: Only if the player passes a Hard Persuasion check")),
            RawBlock("SECRET", "Infected Stash", listOf("Truth: A bite kit is hidden in the vents", "Revealed by: Must pass a check to spot")),
            RawBlock("SECRET", "Roof Beacon Code", listOf("Truth: The army frequency is 142.8", "Revealed by: Search or talk")),
            RawBlock("SECRET", "Fourth Extra Secret", listOf("Truth: Too many secrets", "Revealed by: Search")),
            RawBlock(
                "CLUE",
                "Clipped Wire",
                listOf(
                    "Clue: Freshly cut cable near the elevator panel",
                    "Found at: Lobby",
                    "Route: search",
                    "Points to: Sabotaged Generator"
                )
            ),
            RawBlock(
                "QUEST",
                "Reach the Roof",
                listOf(
                    "Status: active",
                    "Goal: Get to the rooftop helipad",
                    "Next: Player must pass a check with Pavel to use the lift"
                )
            )
        )

        val escapePlan = BuildPlan(structure = "escape_siege", archetype = "escape_siege")
        val validation = CampaignBuilder.validateStoryStructure(flawedBlocks, escapePlan)
        assertFalse("Flawed blocks with gates, 4 secrets, and <2 clues per secret must fail validation", validation.isValid)
        assertTrue(validation.violations.any { it.contains("Forbidden gate pattern") })
        assertTrue(validation.violations.any { it.contains("Too many secrets") })
        assertTrue(validation.violations.any { it.contains("Sabotaged Generator") })

        val repaired = CampaignBuilder.stripAndRepairStoryBlocks(
            flawedBlocks,
            placeNames = listOf("Lobby", "Mezzanine", "Stairwell", "Rooftop"),
            npcNames = listOf("Pavel Novak", "Marta Lindqvist")
        )

        val postValidation = CampaignBuilder.validateStoryStructure(repaired, escapePlan)
        // Repair removes gates and caps secrets, but it never invents clues: when the model
        // returns too few legitimate clues that violation remains for the single retry pass.
        assertFalse(
            "gate violations must be gone after repair",
            postValidation.violations.any { it.contains("Forbidden gate pattern") }
        )
        assertFalse(
            "secret count must be capped after repair",
            postValidation.violations.any { it.contains("Too many secrets") }
        )

        val keptSecrets = repaired.filter { it.kind == "SECRET" }
        assertEquals(3, keptSecrets.size)

        val keptClues = repaired.filter { it.kind == "CLUE" }
        assertTrue("the legitimate clue must survive repair", keptClues.any { it.name == "Clipped Wire" })
        assertTrue(
            "repair must never synthesize hollow filler clues",
            keptClues.none { c -> c.body.any { line -> line.contains("Observable trace", ignoreCase = true) } }
        )
    }

    @Test
    fun testOpenWorldHeroPromptContainsNoDestinyHooks() {
        val openWorldPlan = BuildPlan(length = "Long campaign", structure = "sandbox")
        val heroPrompt = BuilderPrompts.hero(openWorldPlan)

        assertTrue(heroPrompt.contains("an ordinary level 1 person"))
        assertTrue(heroPrompt.contains("NO tragic backstory"))
        assertTrue(heroPrompt.contains("NO secret heritage"))
        assertTrue(heroPrompt.contains("NO destiny"))
        assertTrue(heroPrompt.contains("not special or chosen"))

        // Standard non-open-world hero prompt uses default HERO string
        val standardPlan = BuildPlan(length = "Short arc", structure = "adventure")
        val standardHeroPrompt = BuilderPrompts.hero(standardPlan)
        assertEquals(BuilderPrompts.HERO, standardHeroPrompt)
    }

    @Test
    fun testOutputParserAcceptsNewBlocksWithoutBreakingOldArcParser() {
        val openWorldPatch = """
            WORLD STATE: Region Tension
            Threat: Goblin warband encroaching on the border
            Clock: Stage 1 - Rumors in town; Stage 2 - Bridge burned
            Current stage: Stage 1 - Rumors in town

            LOCAL HOOKS: Missing Cattle
            Problem: Farmer Bob's cow went missing

            THREADS: Iron Ore Deal
            Thread: If player investigates the mine, the smith becomes an ally

            SECRET: Hidden Vault
            Truth: The vault under the inn contains 100 gold
            Revealed by: Searching the cellar

            CLUE: Old Map
            Clue: Shows a path behind the waterfall
            Found at: Innkeeper
            Route: talk
            Points to: Hidden Vault

            QUEST: Find the Stray Cow
            Status: active
            Goal: Search the northern pasture
            Next: Talk to Farmer Bob at the barn
        """.trimIndent()

        val parsedOpenWorld = CampaignBuilder.parseBlocks(openWorldPatch)
        assertTrue(parsedOpenWorld.any { it.kind == "WORLD STATE" })
        assertTrue(parsedOpenWorld.any { it.kind == "LOCAL HOOKS" })
        assertTrue(parsedOpenWorld.any { it.kind == "THREADS" })
        assertTrue(parsedOpenWorld.any { it.kind == "SECRET" })
        assertTrue(parsedOpenWorld.any { it.kind == "CLUE" })
        assertTrue(parsedOpenWorld.any { it.kind == "QUEST" })

        val escapePatch = """
            ESCAPE STATE: Tower Siege
            Objective: Reach the rooftop helipad
            Location chain: Lobby -> Stairwell -> Roof
            Clock: Stage 1 (Turn 0): Breach; Stage 2 (Turn 3): Wave 1 [WAVE]
            Current stage: Stage 1 (Turn 0): Breach
            Turn counter: 0
            Turns per stage: 3
            Wave enemy: Zombie x2
        """.trimIndent()
        val parsedEscape = CampaignBuilder.parseBlocks(escapePatch)
        assertTrue(parsedEscape.any { it.kind == "ESCAPE STATE" })

        val arcPatch = """
            ARC: Story Backbone
            Hook: Caravan attacked
            First act: Investigate the trail
            Second act: Assault the hideout
            Third act: Defeat the chief
            Villain plan: Destroy the village
            Twist: The vizier was funding them
            Finale: Confront the vizier
            Current beat: Talk to the survivor

            SECRET: Dark Pact
            Truth: The vizier made a deal
            Revealed by: Deciphering the scroll

            QUEST: Stop the Bandits
            Status: active
            Goal: Track the bandits
            Next: Speak with Captain Hale
        """.trimIndent()

        val parsedArc = CampaignBuilder.parseBlocks(arcPatch)
        assertTrue(parsedArc.any { it.kind == "ARC" })
        assertTrue(parsedArc.any { it.kind == "SECRET" })
        assertTrue(parsedArc.any { it.kind == "QUEST" })
    }

    @Test
    fun testDeduplicateSurnamesUnrelatedVsRelated() {
        val existingNames = listOf("Arda Kaya")
        val blocks = listOf(
            RawBlock("NPC", "Emir Kaya", listOf("Role: Victim", "Found at: Library")),
            RawBlock("NPC", "Aras Kaya", listOf("Role: Suspect", "Found at: Tavern")),
            RawBlock("NPC", "Leyla Kaya", listOf("Role: Sister of Arda Kaya", "Found at: Home"))
        )

        val processed = CampaignBuilder.deduplicateSurnames(blocks, existingNames)

        val emirName = processed.first { it.body.any { line -> line.contains("Victim") } }.name
        val arasName = processed.first { it.body.any { line -> line.contains("Suspect") } }.name
        val leylaName = processed.first { it.body.any { line -> line.contains("Sister") } }.name

        // Leyla is explicitly related ("Sister of Arda Kaya"), so keeps surname Kaya
        assertEquals("Leyla Kaya", leylaName)

        // Emir and Aras are unrelated, so their surnames must be changed to distinct surnames
        assertNotEquals("Emir Kaya", emirName)
        assertNotEquals("Aras Kaya", arasName)
        assertNotEquals(emirName, arasName)

        val emirSurname = CampaignBuilder.extractSurname(emirName)
        val arasSurname = CampaignBuilder.extractSurname(arasName)
        assertNotEquals("Kaya", emirSurname)
        assertNotEquals("Kaya", arasSurname)
        assertNotEquals(emirSurname, arasSurname)
    }

    @Test
    fun testSanitizeHeroBlockBySettingGenre() {
        val westernBrief = "Genre: Western / Real-World\nSetting: Texas 1881"
        val rawWesternBlock = RawBlock(
            "CHARACTER", "Wyatt Earp", listOf(
                "Race: Elf",
                "Class: Wizard",
                "Attacks: Light Crossbow +5 (1d8+3 piercing); Shortsword +5 (1d6+3 piercing)",
                "Spells: Cure Wounds (1), Fire Bolt (0)"
            )
        )

        val sanitizedWestern = CampaignBuilder.sanitizeHeroBlock(rawWesternBlock, westernBrief)
        val raceLine = sanitizedWestern.body.first { it.startsWith("Race:") }
        val classLine = sanitizedWestern.body.first { it.startsWith("Class:") }
        val attacksLine = sanitizedWestern.body.first { it.startsWith("Attacks:") }
        val spellsLine = sanitizedWestern.body.first { it.startsWith("Spells:") }

        assertEquals("Race: Human", raceLine)
        assertEquals("Class: Specialist", classLine)
        assertTrue(attacksLine.contains("Colt Revolver"))
        assertTrue(attacksLine.contains("Bowie Knife"))
        assertTrue(spellsLine.contains("First Aid Kit"))
        assertTrue(spellsLine.contains("Flare Shot"))

        val sciFiBrief = "Genre: Sci-Fi / Space Opera\nSetting: Outer Rim Station"
        val rawSciFiBlock = RawBlock(
            "CHARACTER", "Unit-7", listOf(
                "Race: Android",
                "Class: Bounty Hunter",
                "Attacks: Blaster Rifle +5 (1d10+3 energy)",
                "Spells: Personal Shield (1)"
            )
        )

        val sanitizedSciFi = CampaignBuilder.sanitizeHeroBlock(rawSciFiBlock, sciFiBrief)
        assertEquals(rawSciFiBlock, sanitizedSciFi)
    }
}
