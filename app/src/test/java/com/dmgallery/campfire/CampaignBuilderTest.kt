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
        assertTrue(heroPrompt.contains("practical trade"))
        assertTrue(heroPrompt.contains("modest personal want"))
        assertTrue(heroPrompt.contains("ordinary everyday starting life"))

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

    @Test
    fun testRoundOrderingAndPostWorldCharacterCreationPause() = kotlinx.coroutines.runBlocking {
        // Verify ROUNDS order: religions included, story comes before hero, hero comes before opening
        val roundIds = ROUNDS.map { it.id }
        assertTrue(roundIds.contains("religions"))
        val skinIdx = roundIds.indexOf("skin")
        val storyIdx = roundIds.indexOf("story")
        val heroIdx = roundIds.indexOf("hero")
        val openingIdx = roundIds.indexOf("opening")
        assertTrue("skin must run before story and hero", skinIdx < storyIdx)
        assertTrue("story must run before hero so world is built before character creation", storyIdx < heroIdx)
        assertTrue("hero must run before opening scene", heroIdx < openingIdx)

        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val charDao = InMemoryCharacterDao()
        val storyDao = InMemoryStoryDao()
        val repo = StoryRepository(storyDao = storyDao, kbDao = kbDao, campaignDao = campDao, characterDao = charDao)

        val campId = "camp_custom_char"
        val initInput = BuildInput(
            name = "Frontier Bounty",
            idea = "A western bounty hunt",
            genres = listOf("Western"),
            length = "Short arc",
            ownCharacter = true
        )
        val initState = org.json.JSONObject()
            .put("input", initInput.toJson())
            .put("done", org.json.JSONArray())
            .toString()
        campDao.save(CampaignEntity(campId, initInput.name, initInput.idea, 0L, 0L, initState))

        val builder = CampaignBuilder(
            dao = kbDao,
            campaignDao = campDao,
            storyRepository = repo,
            legacySaveCharacter = { charDao.save(it) },
            call = { sys, _, _ ->
                when {
                    sys.contains("Classify the campaign request") -> "Archetype: adventure\nReason: test"
                    sys.contains("Turn the request into a design brief") -> """
                        Title: Frontier Bounty
                        Archetype: adventure
                        Genre: Western
                        Setting: Red Rock Territory 1882
                        Main location: Red Rock Gulch
                        Location type: town
                        Structure: adventure
                        Scale: local area
                        Shape: graph
                        Drive: job board
                        Clock unit: days
                        Tone: serious
                        Naming: real-world
                        Factions: no
                        Lore: brief
                        Place count: 4
                        Cast size: 4
                        Conflict: Outlaws seized the stagecoach payroll.
                        Premise: Hunt down the outlaw gang in Red Rock Gulch.
                    """.trimIndent()
                    sys.contains("write the SKIN") -> """
                        Species: Frontier Settler; Outlaw Drifter; Cavalry Veteran; Rail Worker
                        Class names: Ranger=Gunslinger; Fighter=Marshal; Rogue=Gambler; Cleric=Sawbones
                        Background names: Outlander=Bounty Hunter; Criminal=Desperado; Soldier=Cavalry Scout
                        Weapon names: Light Crossbow=Peacemaker Revolver; Longbow=Winchester Rifle; Shortsword=Bowie Knife
                        Spell names: Cure Wounds=Whiskey Bandage
                        Armor names: Light=Duster Coat; Medium=Leather Vest; Heavy=Boiler Plate; Shield=Saddle Shield
                        Enemy names: minion=Road Agent; brute=Saloon Brawler; ranged=Roof Sharpshooter
                        Currency: dollar and dollars
                    """.trimIndent()
                    sys.contains("OVERVIEW:") -> "OVERVIEW: Dusty frontier town.\nLORE: History\nNotes: Founded around a silver mine."
                    sys.contains("RELIGION:") -> """
                        RELIGION: First Frontier Parish
                        Scale: Established Church
                        Deity or Focus: Providence
                        Followers: Townspeople and settlers
                        Tenets: Charity and order
                        Divine Interaction: Strictly human congregation with no supernatural manifestation
                        Leader or Shrine: Pastor Silas Vane
                        DM only: Hiding a fugitive
                    """.trimIndent()
                    sys.contains("PLACE:") -> """
                        PLACE: Red Rock Saloon
                        Description: Dusty wooden saloon.
                        Connected to: Sheriff Office
                        Points of interest: Poker table leads to a clue
                        DM only: Secret cellar
                    """.trimIndent()
                    sys.contains("NPC:") -> """
                        NPC: Sheriff Cole
                        Role: Lawman
                        Found at: Red Rock Saloon
                        Personality: Grim
                        Motivation: Catch the gang
                        Knows: Where the gang hides
                        Stats: Level 3 guard, HP 22, AC 15
                        DM only: Old wound
                    """.trimIndent()
                    sys.contains("plotting the backbone") -> """
                        ARC:
                        Hook: Stagecoach robbed
                        First act: Track the gang
                        Second act: Ambush at canyon
                        Third act: Showdown
                        Villain plan: Escape across border
                        Finale: High noon duel
                        Current beat: Question Sheriff Cole

                        SECRET: Inside Job
                        Truth: The clerk tipped off the gang
                        Revealed by: search or talk

                        CLUE: Stage Manifest
                        Clue: Signed by the clerk
                        Found at: Red Rock Saloon
                        Route: search
                        Points to: Inside Job

                        CLUE: Cole Testimony
                        Clue: Cole saw the clerk signal
                        Found at: Sheriff Cole
                        Route: talk
                        Points to: Inside Job

                        QUEST: Recover the Payroll
                        Status: active
                        Goal: Track down the gang
                        Steps: Talk to Sheriff Cole; Search Red Rock Saloon
                        Routes: Talk to Cole; Search the saloon
                        Reward: 200 XP and 100 dollars
                        Next: Speak with Sheriff Cole at Red Rock Saloon
                    """.trimIndent()
                    else -> """
                        SCENE:
                        Location: Red Rock Saloon
                        Present: Sheriff Cole
                        Time: noon
                        Situation: Sheriff Cole adjusts his badge.
                        NARRATION:
                        You step into Red Rock Saloon as Sheriff Cole looks up.
                        1. Talk to Sheriff Cole
                        2. [Perception, Easy] Inspect the poker table
                        3. Step outside
                    """.trimIndent()
                }
            },
            onStep = { _, _ -> }
        )

        // First run: should complete world + story, apply skin, and pause before hero & opening
        builder.run(campId)
        val pausedCamp = campDao.getById(campId)!!
        assertTrue("Campaign must pause awaiting character creation when ownCharacter=true", pausedCamp.awaitingCharacterCreation())
        assertTrue("Campaign must not be marked complete before character creation and opening", pausedCamp.buildIncomplete())

        // Verify skin options format with base 5e stat in parentheses: e.g. Gunslinger (Ranger)
        CampaignAliasResolver.loadFromBuildState(campId, pausedCamp.buildState)
        val skin = CampaignAliasResolver.getActiveSkin()!!
        assertEquals("Gunslinger (Ranger)", skin.classDisplayWithBase("Ranger"))
        assertEquals("Bounty Hunter (Outlander)", skin.backgroundDisplayWithBase("Outlander"))

        // Second run: user submits their custom character from the popup card (Level 5 Gunslinger / Bounty Hunter)
        val stateObj = org.json.JSONObject(pausedCamp.buildState)
        val completedInput = initInput.copy(
            charName = "Cassidy",
            charLevel = 5,
            charRace = "Frontier Settler (Human)",
            charClass = "Gunslinger (Ranger)",
            charBackground = "Bounty Hunter (Outlander)",
            charFeats = listOf("Sharpshooter")
        )
        stateObj.put("input", completedInput.toJson())
        stateObj.remove("awaitingCharacterCreation")
        campDao.save(pausedCamp.copy(buildState = stateObj.toString()))

        builder.run(campId)
        val finishedCamp = campDao.getById(campId)!!
        assertFalse("Campaign must no longer await character creation", finishedCamp.awaitingCharacterCreation())
        assertFalse("Campaign build must be complete after hero + opening", finishedCamp.buildIncomplete())

        val savedChar = charDao.getForCampaign(campId)
        assertNotNull("CharacterEntity must be saved after hero round", savedChar)
        val sheet = CharacterSheet.fromJson(savedChar!!.json)
        assertEquals("Cassidy", sheet.name)
        assertEquals(5, sheet.level)
        assertEquals("Gunslinger", sheet.cls)
        assertEquals("Frontier Settler", sheet.race)
        assertEquals("Bounty Hunter", sheet.background)
        assertTrue(sheet.feats.contains("Sharpshooter"))
        assertTrue("Level 5 Ranger HP must be scaled above level 1", sheet.hpMax > 25)
    }

    @Test
    fun testLevelRangesRandomnessAndFeatsForShortArcAndOneShot() {
        val skin = CampaignSkin(
            species = listOf("Human", "Elf", "Dwarf", "Halfling", "Half-Orc", "Tiefling"),
            classNames = DndRules.BASE_CLASSES.associateWith { "Skinned$it" },
            backgroundNames = DndRules.BASE_BACKGROUNDS.associateWith { "Bg$it" }
        )
        val shortArcPlan = BuildPlan(length = "Short arc")
        val oneShotPlan = BuildPlan(length = "One-shot")

        assertEquals(3..6, shortArcPlan.defaultLevelRange())
        assertEquals(5..10, oneShotPlan.defaultLevelRange())

        val rng = kotlin.random.Random(42)
        val shortArcSpecs = (1..30).map { CampaignBuilder.rollRandomHeroChoices(shortArcPlan, skin, rng) }
        val oneShotSpecs = (1..30).map { CampaignBuilder.rollRandomHeroChoices(oneShotPlan, skin, rng) }

        // 1. All short arc levels in 3..6, all one-shot levels in 5..10
        assertTrue(shortArcSpecs.all { it.level in 3..6 })
        assertTrue(oneShotSpecs.all { it.level in 5..10 })

        // 2. True randomness across classes, races, backgrounds, and levels (never stuck on Level 1 Ranger)
        assertTrue("Expected multiple distinct classes", oneShotSpecs.map { it.baseClass }.distinct().size >= 6)
        assertTrue("Expected multiple distinct races", oneShotSpecs.map { it.baseRace }.distinct().size >= 4)
        assertTrue("Expected multiple distinct backgrounds", oneShotSpecs.map { it.baseBackground }.distinct().size >= 4)
        assertTrue("Expected multiple distinct levels in 5..10", oneShotSpecs.map { it.level }.distinct().size >= 4)

        // 3. Characters at level >= 4 gain level-appropriate feats
        val level8PlusSpecs = oneShotSpecs.filter { it.level >= 8 }
        assertTrue(level8PlusSpecs.isNotEmpty())
        assertTrue("Level 8+ characters must have at least 2 feats", level8PlusSpecs.all { it.feats.size >= 2 })
        val level4PlusShortArc = shortArcSpecs.filter { it.level >= 4 }
        assertTrue(level4PlusShortArc.isNotEmpty())
        assertTrue("Level 4+ characters must have at least 1 feat", level4PlusShortArc.all { it.feats.isNotEmpty() })
    }

    @Test
    fun testReligionsPromptAndOneShotSkippingAndLeveledEncounters() {
        val builder = CampaignBuilder(
            dao = InMemoryKbEntryDao(),
            campaignDao = InMemoryCampaignDao(),
            legacySaveCharacter = { InMemoryCharacterDao().save(it) },
            call = { _, _, _ -> "" },
            onStep = { _, _ -> }
        )

        // 1. One-shot skips lore, factions, and religions
        val oneShotPlan = builder.makePlan(
            mapOf("factions" to "yes", "lore" to "full", "religions" to "yes"),
            BuildInput(length = "One-shot")
        )
        assertTrue(oneShotPlan.isOneShot)
        assertEquals("none", oneShotPlan.lore)
        assertFalse("One-shot must not establish factions", oneShotPlan.factions)
        assertFalse("One-shot must not establish religions", oneShotPlan.religions)

        // 2. Short arc / Long campaign establishes religions
        val shortArcPlan = builder.makePlan(
            mapOf("factions" to "yes", "lore" to "brief"),
            BuildInput(length = "Short arc", genres = listOf("High fantasy"))
        )
        assertTrue("Short arc should establish religions", shortArcPlan.religions)

        // 3. Religions prompt distinguishes real-world (no divine appearances) vs high fantasy (gods & demons can appear)
        val highFantasyRelPrompt = BuilderPrompts.religions(shortArcPlan, "Genre: High fantasy\nSetting: Kingdom of Valoria")
        assertTrue(highFantasyRelPrompt.contains("large established churches"))
        assertTrue(highFantasyRelPrompt.contains("small cult sects"))
        assertTrue(highFantasyRelPrompt.contains("can actively intervene"))

        val realWorldRelPrompt = BuilderPrompts.religions(shortArcPlan, "Genre: Western / Real-World\nSetting: Arizona 1880")
        assertTrue(realWorldRelPrompt.contains("rather than physical divine appearances"))

        // 4. One-shot story prompt features leveled combats/encounters with rewards and punishments
        val oneShotStoryPrompt = BuilderPrompts.story(oneShotPlan)
        assertTrue(oneShotStoryPrompt.contains("ENCOUNTER:"))
        assertTrue(oneShotStoryPrompt.contains("Reward:"))
        assertTrue(oneShotStoryPrompt.contains("Punishment:"))
        assertTrue(oneShotStoryPrompt.contains("Level 5 to 10"))

        // 5. CombatEngine scales enemies for higher-level one-shot characters while keeping level 1 unchanged
        val lvl1Stats = CombatEngine.parseNpcStats("", "Goblin", level = 1)
        val lvl8Stats = CombatEngine.parseNpcStats("", "Goblin", level = 8)
        assertEquals(7, lvl1Stats.hpMax)
        assertTrue("Level 8 encounter enemy HP must scale above level 1", lvl8Stats.hpMax > lvl1Stats.hpMax)
        assertTrue("Level 8 encounter enemy attack bonus must scale above level 1", lvl8Stats.attackBonus > lvl1Stats.attackBonus)
    }

    @Test
    fun testPlayerAffiliationsAndOptionalCustomCharacterFactionFaith() = kotlinx.coroutines.runBlocking {
        val plan = BuildPlan(length = "Short arc", factions = true, religions = true)
        val factions = listOf("Silver Vanguard", "Obsidian Syndicate")
        val religions = listOf("Church of the Sunward Flame", "Whispering Veil Cult")

        val rolls = (1..24).map { seed ->
            CampaignBuilder.rollRandomHeroChoices(
                plan = plan,
                skin = CampaignSkin.defaultFantasy(),
                rng = kotlin.random.Random(seed),
                factionNames = factions,
                religionNames = religions
            )
        }
        assertTrue(
            "AI character rolls should place characters into generated factions",
            rolls.any { it.faction in factions }
        )
        assertTrue(
            "AI character rolls should place characters into generated religions",
            rolls.any { it.faith in religions }
        )

        // CharacterSheet.fromFields normalizes "None (Unaffiliated)" / blank and persists chosen values
        val sheetNone = CharacterSheet.fromFields(
            "Lyra",
            mapOf(
                "level" to "4",
                "class" to "Ranger",
                "race" to "Elf",
                "background" to "Outlander",
                "faction" to "None (Unaffiliated)",
                "faith" to ""
            )
        )
        assertEquals("", sheetNone.faction)
        assertEquals("", sheetNone.faith)

        // Full CampaignBuilder.run with ownCharacter = true and factions + religions enabled:
        // 1) Declining faction & faith leaves both blank (never forced)
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val charDao = InMemoryCharacterDao()
        val storyDao = InMemoryStoryDao()
        val repo = StoryRepository(storyDao = storyDao, kbDao = kbDao, campaignDao = campDao, characterDao = charDao)
        val campId = "camp_affil_optional"
        val initInput = BuildInput(
            name = "Crown of Ashes",
            idea = "A noble rebellion in a war-torn kingdom",
            genres = listOf("High Fantasy"),
            length = "Short arc",
            ownCharacter = true
        )
        val initState = org.json.JSONObject()
            .put("input", initInput.toJson())
            .put("done", org.json.JSONArray())
            .toString()
        campDao.save(CampaignEntity(campId, initInput.name, initInput.idea, 0L, 0L, initState))

        val builder = CampaignBuilder(
            dao = kbDao,
            campaignDao = campDao,
            storyRepository = repo,
            legacySaveCharacter = { charDao.save(it) },
            call = { sys, _, _ ->
                when {
                    sys.contains("Classify the campaign request") -> "Archetype: adventure\nReason: test"
                    sys.contains("Turn the request into a design brief") -> """
                        Title: Crown of Ashes
                        Premise: Noble Houses fight for the broken sun crown while ancient chapels stir
                        Conflict: Civil war between loyalists and usurpers threatens Ashhold
                        Archetype: adventure
                        Genre: High Fantasy
                        Setting: Shattered Realm
                        Main location: Ashhold
                        Location type: city
                        Structure: adventure
                        Scale: local area
                        Shape: graph
                        Drive: quest board
                        Lore: brief
                        Factions: yes
                        Religions: yes
                        Places: 1
                        Cast: 2
                        Clock unit: days
                    """.trimIndent()
                    sys.contains("write the SKIN") -> """
                        Species: High Elf; Shield Dwarf; Sunborne; Half-Orc
                        Class names: Ranger=Wardancer; Fighter=Vanguard; Cleric=Sunpriest
                        Background names: Outlander=Border Scout; Noble=House Scion
                        Weapon names: Longbow=Sunbow; Longsword=Ashblade
                        Spell names: Cure Wounds=Solar Mending
                        Armor names: Light=Sylvan Silk; Medium=Scale Tunic; Heavy=Sunplate; Shield=Tower Ward
                        Enemy names: minion=Ash Cultist; brute=Siege Breaker; ranged=DuskMarksman
                        Currency: crown and crowns
                    """.trimIndent()
                    sys.contains("OVERVIEW:") -> "OVERVIEW: Wartorn capital.\nLORE: Crown\nNotes: The sun crown broke."
                    sys.contains("FACTION:") -> """
                        FACTION: Silver Vanguard
                        Goal: Restore the rightful heir
                        Leader: Captain Mirella
                        Methods: Disciplined patrols
                        Resources: Citadel garrisons
                        DM only: Low on silver
                    """.trimIndent()
                    sys.contains("RELIGION:") -> """
                        RELIGION: Church of the Sunward Flame
                        Scale: Established Church
                        Deity or Focus: Solarius
                        Followers: Nobles and soldiers
                        Tenets: Honor and light
                        Divine Interaction: Clerics manifest visible solar miracles in high fantasy crises
                        Leader or Shrine: High Prelate Oren
                        DM only: Harboring an exiled paladin
                    """.trimIndent()
                    sys.contains("PLACE:") -> """
                        PLACE: Sunward Plaza
                        Description: Crowded cobbled square.
                        Connected to: Citadel Gate
                        Points of interest: Statue of Solarius
                        DM only: Hidden crypt entrance
                    """.trimIndent()
                    sys.contains("NPC:") -> """
                        NPC: Captain Mirella
                        Role: Vanguard Commander
                        Found at: Sunward Plaza
                        Faction: Silver Vanguard
                        Faith: Church of the Sunward Flame
                        Personality: Steadfast
                        Motivation: Hold the wall
                        Knows: Rebel patrol routes
                        Stats: Level 4 fighter, HP 34, AC 17
                        DM only: Suspects a traitor
                    """.trimIndent()
                    sys.contains("plotting the backbone") -> """
                        ARC:
                        Hook: Rebels seize the plaza
                        First act: Rally the garrison
                        Second act: Reclaim the bridge
                        Third act: Confront the usurper
                        Villain plan: Shatter the wardstone
                        Finale: Duel beneath the sun spire
                        Current beat: Speak with Captain Mirella

                        SECRET: Usurper Spy
                        Truth: A lieutenant leaks orders
                        Revealed by: search or talk

                        CLUE: Cipher Seal
                        Clue: Dropped near the gate
                        Found at: Sunward Plaza
                        Route: search
                        Points to: Usurper Spy

                        QUEST: Hold the Plaza
                        Status: active
                        Goal: Secure Sunward Plaza
                        Steps: Meet Captain Mirella; Search Citadel Gate
                        Routes: Talk to Mirella; Inspect gate
                        Reward: 300 XP and 100 crowns
                        Next: Talk to Captain Mirella
                    """.trimIndent()
                    else -> """
                        SCENE:
                        Location: Sunward Plaza
                        Present: Captain Mirella
                        Time: dawn
                        Situation: Bells toll over Ashhold.
                        NARRATION:
                        Sunlight breaks across the cobbles of Sunward Plaza.
                        1. Speak with Captain Mirella
                        2. Inspect the Citadel Gate
                    """.trimIndent()
                }
            },
            onStep = { _, _ -> }
        )

        builder.run(campId)
        val paused = campDao.getById(campId)!!
        assertTrue(paused.awaitingCharacterCreation())

        val pausedJson = org.json.JSONObject(paused.buildState)
        val submittedNone = initInput.copy(
            charName = "Kael",
            charLevel = 4,
            charRace = "High Elf (Elf)",
            charClass = "Wardancer (Ranger)",
            charBackground = "Border Scout (Outlander)",
            charFaction = "",
            charFaith = ""
        )
        pausedJson.put("input", submittedNone.toJson())
        pausedJson.remove("awaitingCharacterCreation")
        campDao.save(paused.copy(buildState = pausedJson.toString()))

        builder.run(campId)
        val sheetWithoutAffil = CharacterSheet.fromJson(charDao.getForCampaign(campId)!!.json)
        assertEquals("Unaffiliated custom character must keep faction blank", "", sheetWithoutAffil.faction)
        assertEquals("Unaffiliated custom character must keep faith blank", "", sheetWithoutAffil.faith)

        // 2) Choosing faction & faith persists them on CharacterSheet and promptText()
        val chosenJson = org.json.JSONObject(paused.buildState)
        val submittedChosen = submittedNone.copy(
            charFaction = "Silver Vanguard",
            charFaith = "Church of the Sunward Flame"
        )
        chosenJson.put("input", submittedChosen.toJson())
        chosenJson.remove("awaitingCharacterCreation")
        val doneArr = chosenJson.optJSONArray("done") ?: org.json.JSONArray()
        val filteredDone = org.json.JSONArray()
        for (i in 0 until doneArr.length()) {
            val r = doneArr.getString(i)
            if (r != "hero" && r != "opening") filteredDone.put(r)
        }
        chosenJson.put("done", filteredDone)
        campDao.save(paused.copy(buildState = chosenJson.toString()))

        builder.run(campId)
        val sheetWithAffil = CharacterSheet.fromJson(charDao.getForCampaign(campId)!!.json)
        assertEquals("Silver Vanguard", sheetWithAffil.faction)
        assertEquals("Church of the Sunward Flame", sheetWithAffil.faith)
        assertTrue(sheetWithAffil.promptText().contains("Silver Vanguard"))
        assertTrue(sheetWithAffil.promptText().contains("Church of the Sunward Flame"))
        val roundTrip = CharacterSheet.fromJson(sheetWithAffil.toJson())
        assertEquals("Silver Vanguard", roundTrip.faction)
        assertEquals("Church of the Sunward Flame", roundTrip.faith)
    }

    @Test
    fun testOneShotCompanionsInBuildAndCombat() = kotlinx.coroutines.runBlocking {
        val oneShotPlan = BuildPlan(length = "One-shot")
        val npcsPrompt = BuilderPrompts.npcs(oneShotPlan)
        assertTrue(npcsPrompt.contains("Companion:"))
        assertTrue(npcsPrompt.contains("Combat help:"))
        assertTrue(npcsPrompt.contains("Exploration help:"))

        val storyPrompt = BuilderPrompts.story(oneShotPlan)
        assertTrue(
            "One-shot story prompt should emphasize companions/NPCs and player choices",
            storyPrompt.contains("companion", ignoreCase = true) || storyPrompt.contains("NPC", ignoreCase = true)
        )

        // Full CampaignBuilder.run on a One-shot where LLM NPC output omits Companion: yes:
        // roundNpcs must guarantee at least one Companion: yes NPC in KB "NPCs".
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val charDao = InMemoryCharacterDao()
        val storyDao = InMemoryStoryDao()
        val repo = StoryRepository(storyDao = storyDao, kbDao = kbDao, campaignDao = campDao, characterDao = charDao)
        val campId = "camp_oneshot_companion"
        val initInput = BuildInput(
            name = "Clockwork Heist",
            idea = "Break into the clockwork vault before midnight",
            genres = listOf("Steampunk"),
            length = "One-shot",
            ownCharacter = false
        )
        val initState = org.json.JSONObject()
            .put("input", initInput.toJson())
            .put("done", org.json.JSONArray())
            .toString()
        campDao.save(CampaignEntity(campId, initInput.name, initInput.idea, 0L, 0L, initState))

        val builder = CampaignBuilder(
            dao = kbDao,
            campaignDao = campDao,
            storyRepository = repo,
            legacySaveCharacter = { charDao.save(it) },
            call = { sys, _, _ ->
                when {
                    sys.contains("Classify the campaign request") -> "Archetype: adventure\nReason: heist"
                    sys.contains("Turn the request into a design brief") -> """
                        Title: Clockwork Heist
                        Premise: Crack the ticking brass vault before the midnight lock-down seals forever
                        Conflict: Beat Warden Krag's patrols and bypass the vault sentries before midnight
                        Archetype: adventure
                        Genre: Steampunk
                        Setting: Brassport
                        Main location: Brassport Vault
                        Location type: dungeon
                        Structure: adventure
                        Scale: building
                        Shape: dungeon
                        Drive: heist
                        Places: 1
                        Cast: 2
                        Clock unit: minutes
                    """.trimIndent()
                    sys.contains("write the SKIN") -> """
                        Species: Clockmaker; Tinker; Automaton; Noble
                        Class names: Rogue=Lockpick; Fighter=Enforcer; Ranger=Tracker
                        Background names: Criminal=Burglar; Artisan=Tinkerer
                        Weapon names: Shortsword=Springblade; Shortbow=Pneumatic Dartgun
                        Spell names: Magic Missile=Spark Volley
                        Armor names: Light=Coat; Medium=Brassweave; Heavy=Boilerplate; Shield=Aegis Buckler
                        Enemy names: minion=Vault Sentry; brute=Steam Golem; ranged=Clockwork Sniper
                        Currency: cog and cogs
                    """.trimIndent()
                    sys.contains("OVERVIEW:") -> "OVERVIEW: A fortified brass vault."
                    sys.contains("PLACE:") -> """
                        PLACE: Vault Vestibule
                        Description: Ticking bronze doors.
                        Connected to: Inner Chamber
                        Points of interest: Pressure plates
                        DM only: Bypass lever
                    """.trimIndent()
                    sys.contains("NPC:") -> """
                        NPC: Tessa Gearhart
                        Role: Safecracker
                        Found at: Vault Vestibule
                        Personality: Sharp-eyed
                        Motivation: Split the vault gold
                        Knows: Guard rotation
                        Stats: Level 6 rogue, HP 38, AC 15
                        DM only: Wants a rare blueprint

                        NPC: Warden Krag
                        Role: Head of Vault Security
                        Found at: Inner Chamber
                        Personality: Suspicious
                        Motivation: Stop intruders
                        Knows: Vault alarm code
                        Stats: Level 7 fighter, HP 55, AC 17
                        DM only: Carries the master key
                    """.trimIndent()
                    sys.contains("ENCOUNTER:") || sys.contains("plotting the backbone") -> """
                        ARC:
                        Hook: Midnight alarm ticks
                        First act: Infiltrate the vestibule
                        Second act: Crack the gear lock
                        Third act: Defeat Warden Krag
                        Villain plan: Flood the vault
                        Finale: Escape before lock-down
                        Current beat: Speak with Tessa Gearhart

                        ENCOUNTER: Vestibule Sentries
                        Location: Vault Vestibule
                        Threat: Two automated guards block the corridor
                        Challenge: Level 6 combat
                        Reward: Vault keycard
                        Punishment: Alarm raises guard readiness

                        SECRET: Master Key
                        Truth: Warden Krag holds the bypass key
                        Revealed by: talk or search

                        CLUE: Guard Shift Log
                        Clue: Patrol changes every ten minutes
                        Found at: Vault Vestibule
                        Route: search
                        Points to: Master Key

                        QUEST: Crack the Clockwork Vault
                        Status: active
                        Goal: Claim the ledger and escape
                        Steps: Confer with Tessa; Disable sentries
                        Routes: Stealth past sentries; Fight through
                        Reward: 500 XP and 250 cogs
                        Next: Decide a route with Tessa Gearhart
                    """.trimIndent()
                    sys.contains("Output exactly:\nCHARACTER:") -> """
                        CHARACTER:
                        Name: Corin Vane
                        Race: Clockmaker
                        Class: Lockpick
                        Level: 7
                        HP: 48
                        AC: 16
                        Speed: 30
                        Saves: DEX, INT
                        Abilities: STR 10, DEX 16, CON 14, INT 14, WIS 12, CHA 10
                        Skills: Stealth +7, Sleight of Hand +7, Perception +4
                        Attacks: Springblade +7 (1d6+4 piercing)
                        Spells: none
                        Spell slots: none
                    """.trimIndent()
                    else -> """
                        SCENE:
                        Location: Vault Vestibule
                        Present: Tessa Gearhart
                        Time: night
                        Situation: Tessa checks her lockpicks beside the brass door.
                        NARRATION:
                        Gears click behind the bronze bulkhead as Tessa Gearhart motions you closer.
                        1. Ask Tessa to scout the pressure plates
                        2. Inspect the sentry console yourself
                    """.trimIndent()
                }
            },
            onStep = { _, _ -> }
        )

        builder.run(campId)
        val finished = campDao.getById(campId)!!
        assertFalse(finished.buildIncomplete())

        assertTrue("CampaignBuilder must write zero kb_entries rows", kbDao.getAllForKb(campaignKbId(campId)).isEmpty())
        val roomNpcs = repo.getNpcs(campId)
        assertTrue("One-shot build must materialize NPCs into Room", roomNpcs.any { it.name.contains("Tessa Gearhart", ignoreCase = true) })

        // CombatTurns.addCompanion scales higher-level companions and deduplicates by name
        val turn0 = TurnState()
        val lvl1Guard = CombatTurns.addCompanion(
            turn = turn0,
            name = "Base Guard",
            template = "Guard",
            level = 1
        )
        val lvl6Turn = CombatTurns.addCompanion(
            turn = turn0,
            name = "Scout Jax",
            template = "Guard",
            level = 6
        )
        assertEquals(1, lvl6Turn.allies.size)
        val jax = lvl6Turn.allies.first()
        assertEquals("Scout Jax", jax.label)
        assertTrue(
            "Level 6 companion HP (${jax.hpMax}) should scale above level 1 (${lvl1Guard.allies.first().hpMax})",
            jax.hpMax > lvl1Guard.allies.first().hpMax
        )

        val afterDuplicate = CombatTurns.addCompanion(
            turn = lvl6Turn,
            name = "scout jax",
            template = "Guard",
            level = 6
        )
        assertEquals(1, afterDuplicate.allies.size)
    }
}
