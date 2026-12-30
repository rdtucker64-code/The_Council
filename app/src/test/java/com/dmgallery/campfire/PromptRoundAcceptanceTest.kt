package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.DndTownService
import com.dmgallery.campfire.dnd.TurnEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * D&D Prompt Round Acceptance Tests:
 * 1. Pirate premise ("Black Flag", magical pirates): epithet naming policy, maritime shop types,
 *    epithet/nautical NPC/shop names, compact skin injection in builder ctx(), open-world faction
 *    non-veto, Progress & Threshold event in factions prompt.
 * 2. Narrator prompt contains knobs tone (not hardcoded "serious") and TurnEngine preserves
 *    numbered choices.
 * 3. DM prompt contains canon digest, faction goal/progress text, and recent world facts from
 *    saved state; gates job-board steering on drive; omits guard/captain cliche; forbids markdown.
 * 4. Quest-giver NPC conversation injects setting + quest context, offers the job when asked,
 *    and never ends early while a lead is unoffered.
 * 5. Output hygiene (markdown stripping, DM-only stream redaction, opening numbered choices),
 *    currency-neutral scribe schema/parsing, and EpisodeSlotFiller skin injection.
 */
class PromptRoundAcceptanceTest {

    private class LocalInMemoryShopDao : ShopDao {
        private val map = LinkedHashMap<String, ShopEntity>()
        override suspend fun getAllForCampaign(campaignId: String): List<ShopEntity> =
            map.values.filter { it.campaignId == campaignId }
        override suspend fun getForSettlement(settlementId: String): List<ShopEntity> =
            map.values.filter { it.settlementId == settlementId }
        override fun observeForSettlement(settlementId: String): Flow<List<ShopEntity>> =
            flowOf(map.values.filter { it.settlementId == settlementId })
        override suspend fun getById(id: String): ShopEntity? = map[id]
        override suspend fun save(shop: ShopEntity) { map[shop.id] = shop }
        override suspend fun delete(id: String) { map.remove(id) }
        override suspend fun deleteForCampaign(campaignId: String) {
            map.entries.removeAll { it.value.campaignId == campaignId }
        }
    }

    @Before
    fun resetResolverBefore() {
        CampaignAliasResolver.clearActiveSkin()
    }

    @After
    fun resetResolverAfter() {
        CampaignAliasResolver.clearActiveSkin()
    }

    @Test
    fun piratePremise_skinNameStyleMentionsEpithets_andTownShopsUseMaritimeTypesAndEpithetNames() = runBlocking {
        val pirateBrief = """
            Genre: swashbuckling magical pirates on cursed high seas
            Structure: sandbox
            Tone: light
            Setting: Black Flag archipelago of storm-wracked pirate coves and cursed galleons
            Naming: epithet
            Factions: no
            Hero: deckhand seeking a stolen compass
            First scene: A lantern-lit pirate harbor pier in Port Scurvy.
        """.trimIndent()
        val briefFields = NoteFormat.parseContent(pirateBrief)

        // 1. Knobs recognize epithet naming and strong-genre themed naming
        val knobs = CampaignKnobs.parseTolerant(
            briefFields = briefFields,
            idea = "Black Flag magical pirates open world",
            isOpenWorld = true
        )
        assertEquals("epithet", knobs.naming)
        assertEquals("light", knobs.tone)

        val sciFiFields = NoteFormat.parseContent(
            """
            Genre: neon cyberpunk heist
            Setting: Rain-slicked orbital megacity
            Tone: serious
            Naming: themed
            """.trimIndent()
        )
        assertEquals("themed", CampaignKnobs.parseTolerant(briefFields = sciFiFields, idea = "cyberpunk heist").naming)

        // 2. Skin validator derives epithet policy + maritime shop types from pirate premise
        val rawSkin = """
            Currency: doubloon and doubloons
            Armor label: Coat
            Enemy names: minion=Deckhand, Smuggler; soldier=Bosun; boss=Dread Captain
            Shop types: Shipwright & Rigging, Sea-Witch Apothecary, Harbor Rumhouse
        """.trimIndent()
        val skin = SkinValidator.validate(rawSkin, briefHint = pirateBrief, namingKnob = knobs.naming).skin
        val combinedNameStyle = "${skin.nameTradition} ${skin.epithetPolicy}".lowercase()
        assertTrue(
            "Pirate skin name style must mention epithets/nicknames, got: $combinedNameStyle",
            combinedNameStyle.contains("epithet") || combinedNameStyle.contains("nickname")
        )
        assertTrue(
            "Pirate skin name style must reflect nautical/pirate style, got: $combinedNameStyle",
            combinedNameStyle.contains("pirate") || combinedNameStyle.contains("nautical") || combinedNameStyle.contains("seafaring")
        )
        assertTrue(
            "Compact skin block should carry currency and name style",
            skin.toCompactSkinBlock().contains("doubloons", ignoreCase = true) &&
                skin.toCompactSkinBlock().contains("Name style:", ignoreCase = true)
        )

        // 3. Builder makePlan enforces factions=true for open world even when brief says Factions: no,
        //    and ctx() injects the compact skin block into every builder round.
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val storyDao = InMemoryStoryDao()
        val settlementDao = InMemorySettlementDao()
        val shopDao = LocalInMemoryShopDao()
        val repo = StoryRepository(
            storyDao = storyDao,
            kbDao = kbDao,
            campaignDao = campDao,
            settlementDao = settlementDao,
            shopDao = shopDao
        )
        val builder = CampaignBuilder(
            dao = kbDao,
            campaignDao = campDao,
            storyRepository = repo,
            call = { _, _, _ -> "" },
            onStep = { _, _ -> }
        )
        val input = BuildInput(
            name = "Black Flag",
            idea = "Magical pirates raiding cursed trade routes",
            genres = listOf("Pirates", "Fantasy"),
            length = "Open world"
        )
        val plan = builder.makePlan(briefFields, input)
        assertTrue("Open-world campaign must not allow brief to veto factions", plan.factions)
        assertTrue("Plan nameStyle should mention epithets", plan.nameStyle.contains("epithet", ignoreCase = true))

        val stateJson = JSONObject()
            .put("brief", pirateBrief)
            .put("skin", skin.toJson())
        val ctxText = builder.ctx(stateJson, plan)
        assertTrue("Builder ctx() must inject SETTING SKIN block", ctxText.contains("SETTING SKIN"))
        assertTrue("Builder ctx() must include skin currency", ctxText.contains("doubloons", ignoreCase = true))

        val factionsPrompt = BuilderPrompts.factions(plan, skin)
        assertTrue("Factions prompt must include Progress field", factionsPrompt.contains("Progress:"))
        assertTrue("Factions prompt must include Threshold event field", factionsPrompt.contains("Threshold event:"))
        assertFalse("Builder style prompt must not list banned Silas/Thorne examples", factionsPrompt.contains("Silas"))

        // 4. Town shop generation uses maritime shop types & epithet/nautical proprietor names (not fixed Blacksmith/Apothecary/Tavern)
        val cid = "pirate_black_flag"
        repo.saveStateLocked(cid, StoryStateEntity(campaignId = cid, day = 1, schemaVersion = 3))
        val loc = LocationEntity(
            id = "${cid}_L1",
            campaignId = cid,
            rosterId = "L1",
            name = "Port Scurvy",
            region = "Storm Sea",
            baseDescription = "A crooked pirate harbor smelling of tar and rum."
        )
        repo.saveLocation(loc)
        val settlement = SettlementEntity(
            id = "set_port_scurvy",
            campaignId = cid,
            name = "Port Scurvy",
            type = "Port",
            region = "Storm Sea",
            controllingFaction = "Salt Guild",
            description = loc.baseDescription,
            locationId = loc.id
        )
        repo.saveSettlement(settlement)

        // Verify deterministic fallback shops use maritime types & epithet proprietor names
        val fallbackShops = DndTownService.ensureShopsForSettlement(cid, settlement, repo, skin, llmCall = null)
        assertEquals(3, fallbackShops.size)
        val shopTypes = fallbackShops.map { it.type }
        assertTrue(
            "Pirate shops should use maritime types instead of fixed Blacksmith/Tavern trio, got: $shopTypes",
            shopTypes.any { it.contains("Shipwright", ignoreCase = true) || it.contains("Rumhouse", ignoreCase = true) || it.contains("Sea-Witch", ignoreCase = true) }
        )
        assertFalse(
            "Pirate fallback shops must not hardcode Blacksmith",
            shopTypes.any { it.equals("Blacksmith", ignoreCase = true) }
        )
        val epithetRegex = Regex("(Captain|Peg-Leg|Salt-Beard|Red-Handed|Iron-Jaw|Barnacle|One-Eyed|Copper-Hook|Storm-Eye)", RegexOption.IGNORE_CASE)
        assertTrue(
            "Pirate fallback shopkeeper names should use epithet/nautical style, got: ${fallbackShops.map { it.shopkeeperName }}",
            fallbackShops.all { epithetRegex.containsMatchIn(it.shopkeeperName) }
        )

        // Verify LLM prompt path injects compact skin block and maritime shop types (not fixed trio)
        val capturedPrompts = mutableListOf<Pair<String, String>>()
        val settlement2 = settlement.copy(id = "set_cove_2", name = "Barnacle Cove")
        repo.saveSettlement(settlement2)
        DndTownService.ensureShopsForSettlement(cid, settlement2, repo, skin) { sys, usr ->
            capturedPrompts.add(sys to usr)
            """
                SHOP: The Tarred Keel | Shipwright & Rigging | Peg-Leg Mara | Gruff and proud of her oak planks. | Wants rare ironwood timber.
                SHOP: Brine & Bone | Sea-Witch Apothecary | Salt-Eye Dren | Speaks in sea riddles. | Hoards stormglass vials.
                SHOP: The Bilge Rat | Harbor Rumhouse | Captain Brass-Jaw | Boisterous and shrewd. | Keeps rival crews from brawling inside.
            """.trimIndent()
        }
        assertEquals(1, capturedPrompts.size)
        val (shopSys, shopUsr) = capturedPrompts.single()
        assertFalse("Shop prompt must not hardcode Blacksmith or Apothecary or Tavern trio", shopSys.contains("Blacksmith or Apothecary or Tavern"))
        assertTrue("Shop prompt must include maritime shop types", shopSys.contains("Shipwright & Rigging"))
        assertTrue("Shop user prompt must inject SETTING SKIN block", shopUsr.contains("SETTING SKIN"))
    }

    @Test
    fun narratorPromptContainsKnobsTone_andTurnEnginePreservesNumberedChoices() = runBlocking {
        val skin = CampaignSkin(
            currencySingular = "doubloon",
            currencyPlural = "doubloons",
            nameTradition = "seafaring pirate names",
            epithetPolicy = "use nicknames"
        )
        val lightPrompt = PromptAssembler.buildNarratorSystemPrompt("light", skin, canonHint = "Cursed archipelago.")
        assertTrue("Narrator prompt must contain 'light' tone", lightPrompt.contains("light", ignoreCase = true))
        assertFalse("Narrator prompt must not fall back to serious when tone is light", lightPrompt.contains("Tone: serious"))
        assertTrue("Narrator prompt must forbid markdown", lightPrompt.contains("no markdown", ignoreCase = true))
        assertTrue("Narrator prompt must enforce STATE-only narration", lightPrompt.contains("Never invent items, quests, or prices outside STATE"))

        // End-to-end TurnEngine check with knobs tone = "absurd"
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val charDao = InMemoryCharacterDao()
        val repo = StoryRepository(storyDao = storyDao, kbDao = kbDao, characterDao = charDao)
        val cid = "tone_turn_test"
        CampaignAliasResolver.setActiveSkin(
            campaignId = cid,
            skin = skin,
            knobs = CampaignKnobs(tone = "absurd", drive = "faction war", naming = "epithet")
        )

        val dock = LocationEntity(
            id = "${cid}_L1",
            campaignId = cid,
            rosterId = "L1",
            name = "Smuggler's Pier",
            baseDescription = "Creaking planks lined with glowing jellyfish lanterns.",
            pointsOfInterest = "Barnacled chest, Signal bell",
            visited = true
        )
        val market = LocationEntity(
            id = "${cid}_L2",
            campaignId = cid,
            rosterId = "L2",
            name = "Rum Row",
            baseDescription = "Noisy shacks along the seawall."
        )
        repo.saveLocation(dock)
        repo.saveLocation(market)
        repo.saveEdge(LocationEdgeEntity(id = "${cid}_E1", campaignId = cid, fromId = dock.id, toId = market.id))
        repo.saveNpc(
            NpcEntity(
                id = "${cid}_N1",
                campaignId = cid,
                rosterId = "N1",
                name = "Peg-Leg Nora",
                homeLocationId = dock.id,
                lastSeenLocationId = dock.id,
                role = "Dock Quartermaster",
                metState = "MET"
            )
        )
        repo.saveStateLocked(cid, StoryStateEntity(campaignId = cid, currentLocationId = dock.id, day = 1, schemaVersion = 3))

        val capturedSystemPrompts = mutableListOf<String>()
        val engine = TurnEngine(repo)
        val result = engine.executeTurn(
            campaignId = cid,
            playerInput = "Look around the pier",
            skin = skin,
            sheet = CharacterSheet(name = "Caleb", cls = "Rogue", hp = 14, hpMax = 14, gold = 20),
            llmGenerate = { sys, _ ->
                capturedSystemPrompts.add(sys)
                // Intentionally return narration with markdown and NO numbered choices to verify hygiene + choice fallback
                "The **jellyfish lanterns** bob wildly over the creaking planks while Peg-Leg Nora counts crates."
            }
        )

        assertTrue("TurnEngine must call narrator LLM", capturedSystemPrompts.isNotEmpty())
        val narratorSys = capturedSystemPrompts.first()
        assertTrue("Narrator system prompt must include knobs tone 'absurd', got: $narratorSys", narratorSys.contains("absurd", ignoreCase = true))
        assertFalse("Narrator system prompt must not hardcode 'Tone: serious'", narratorSys.contains("Tone: serious", ignoreCase = true))
        assertFalse("Final narration must strip **markdown**", result.narrationText.contains("**"))
        val choiceLines = result.narrationText.lines().filter { Regex("^\\s*\\d+\\.\\s+\\S+").containsMatchIn(it) }
        assertTrue(
            "TurnEngine narration must include numbered choices, got:\n${result.narrationText}",
            choiceLines.size >= 3
        )
    }

    @Test
    fun dmPromptContainsSavedFactionGoalsCanonAndWorldFacts_andGatesJobBoardLine() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val repo = StoryRepository(storyDao = storyDao, kbDao = kbDao, campaignDao = campDao)
        val cid = "dm_world_ctx_test"
        campDao.save(CampaignEntity(cid, "Black Flag", "Magical pirates", 1L, 1L))

        val canon = CampaignCanon(
            settingAndTone = "Swashbuckling sea-magic archipelago with rival corsair fleets in the Shattered Shoals.",
            centralTension = "Magical pirates hunting sunken storm-relics."
        )
        repo.saveCampaignCanon(cid, canon)

        val flags = JSONObject()
        NestedFlagsCodec.addWorldFact(flags, "The Coral Fleet blockaded Lantern Bay at dawn.")
        repo.saveStateLocked(cid, StoryStateEntity(campaignId = cid, day = 2, flags = flags.toString(), schemaVersion = 3))

        repo.saveFaction(
            FactionEntity(
                id = "${cid}_F1",
                campaignId = cid,
                rosterId = "F1",
                name = "Coral Fleet",
                standing = -1,
                ideology = "Rule the sea lanes by storm-magic",
                goals = "Seize the tide-lanterns of Lantern Bay | Progress: 2/4 | Threshold: Harbor falls under permanent storm-fog"
            )
        )

        val ctx = repo.buildDmWorldContext(cid)
        assertTrue("World context must contain faction goal text", ctx.factionSummary.contains("Seize the tide-lanterns of Lantern Bay"))
        assertTrue("World context must contain faction progress", ctx.factionSummary.contains("Progress: 2/4"))
        assertTrue("World context must contain canon digest", ctx.canonDigest.contains("Shattered Shoals"))
        assertTrue("World context must contain recent world fact", ctx.recentWorldFacts.any { it.contains("blockaded Lantern Bay") })

        val pirateSkin = CampaignSkin(
            currencySingular = "doubloon",
            currencyPlural = "doubloons",
            nameTradition = "nautical pirate names",
            epithetPolicy = "use sailor epithets"
        )
        val openWorldPrompt = DndConfig.dmPrompt(
            knobs = CampaignKnobs(drive = "faction war", tone = "light", naming = "epithet"),
            skin = pirateSkin,
            canonDigest = ctx.canonDigest,
            factionSummary = ctx.factionSummary,
            recentWorldFacts = ctx.recentWorldFacts
        )
        assertTrue("DM prompt must include saved faction goal text", openWorldPrompt.contains("Seize the tide-lanterns of Lantern Bay"))
        assertTrue("DM prompt must include saved canon digest", openWorldPrompt.contains("Shattered Shoals"))
        assertTrue("DM prompt must include recent world fact", openWorldPrompt.contains("blockaded Lantern Bay"))
        assertFalse("Non-job-board DM prompt must not steer players to job boards", openWorldPrompt.contains("job board", ignoreCase = true))
        assertFalse("DM prompt must not contain medieval guard/captain cliche", openWorldPrompt.contains("dispatch for the captain", ignoreCase = true))
        assertTrue("DM prompt must forbid markdown", openWorldPrompt.contains("never use markdown", ignoreCase = true))

        val jobBoardPrompt = DndConfig.dmPrompt(
            knobs = CampaignKnobs(drive = "job board", tone = "serious", naming = "real-world"),
            skin = pirateSkin,
            canonDigest = ctx.canonDigest,
            factionSummary = ctx.factionSummary,
            recentWorldFacts = ctx.recentWorldFacts
        )
        assertTrue("Job-board DM prompt should mention job boards", jobBoardPrompt.contains("job board", ignoreCase = true))
    }

    @Test
    fun questGiverConversation_offersJobWhenAsked_andDoesNotEndEarly() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val campDao = InMemoryCampaignDao()
        val repo = StoryRepository(storyDao = storyDao, kbDao = kbDao, campaignDao = campDao)
        val cid = "quest_giver_conv_test"
        campDao.save(CampaignEntity(cid, "Black Flag", "Magical pirates", 1L, 1L))

        val pirateSkin = CampaignSkin(
            currencySingular = "doubloon",
            currencyPlural = "doubloons",
            nameTradition = "pirate nicknames and nautical surnames",
            epithetPolicy = "frequent sailor epithets"
        )
        repo.saveCampaignSkin(cid, pirateSkin)
        repo.saveCampaignCanon(
            cid,
            CampaignCanon(
                settingAndTone = "Salty lantern-lit pirate ports and haunted reefs.",
                centralTension = "Magical pirates raiding cursed trade routes."
            )
        )

        val pier = LocationEntity(
            id = "${cid}_L1",
            campaignId = cid,
            rosterId = "L1",
            name = "Smuggler's Pier",
            baseDescription = "Tar-stained dock planks."
        )
        val wreck = LocationEntity(
            id = "${cid}_L2",
            campaignId = cid,
            rosterId = "L2",
            name = "Barnacle Reef",
            baseDescription = "Jagged coral reef holding a sunken frigate."
        )
        repo.saveLocation(pier)
        repo.saveLocation(wreck)

        val giver = NpcEntity(
            id = "${cid}_N1",
            campaignId = cid,
            rosterId = "N1",
            name = "Captain Brass-Hook",
            homeLocationId = pier.id,
            lastSeenLocationId = pier.id,
            role = "Harbor Broker",
            personality = "Blunt and shrewd",
            metState = "MET"
        )
        repo.saveNpc(giver)

        val quest = QuestEntity(
            id = "q_salvage_bell",
            campaignId = cid,
            rosterId = "Q1",
            title = "Salvage the Storm Bell",
            status = "OFFERED",
            giverNpcId = giver.id,
            targetLocationId = wreck.id,
            rewardXp = 120,
            rewardGold = 80
        )
        repo.saveQuest(quest)
        repo.saveQuestStep(
            QuestStepEntity(
                id = "q_salvage_bell_S1",
                campaignId = cid,
                questId = quest.id,
                rosterId = "Q1.1",
                idx = 0,
                text = "Haul the bronze storm bell from the sunken frigate at Barnacle Reef.",
                playerText = "Haul the bronze storm bell from the sunken frigate at Barnacle Reef.",
                status = "ACTIVE"
            )
        )

        // Seed an active conversation with 1 prior exchange and high noNewFactStreak so both [[END]] and stall would normally fire
        val flags = JSONObject()
        val convState = ConversationModeState(
            mode = ChatInteractionMode.CONVERSATION,
            activeNpcId = giver.id,
            activeNpcName = giver.name,
            transcript = listOf("You: Evening, Captain.", "Captain Brass-Hook: Keep your voice down."),
            revealedFacts = emptySet(),
            noNewFactStreak = 3,
            responsePairsCount = 1
        )
        NestedFlagsCodec.setConversationState(flags, convState)
        repo.saveStateLocked(cid, StoryStateEntity(campaignId = cid, currentLocationId = pier.id, day = 1, flags = flags.toString(), schemaVersion = 3))

        val card = NpcConversationEngine.buildNpcCard(repo, cid, giver, pier.id, emptyList())
        assertTrue("Quest-giver card must mark hasUnofferedLead=true", card.hasUnofferedLead)
        assertTrue("Quest-giver card must include settingContext", card.settingContext.contains("doubloons", ignoreCase = true))
        assertTrue("Quest-giver card must include questContext", card.questContext.contains("Salvage the Storm Bell"))

        val sysPrompt = NpcConversationEngine.buildConversationSystemPrompt(card)
        assertTrue("NPC system prompt must contain Setting line", sysPrompt.contains("Setting:"))
        assertTrue("NPC system prompt must contain job/quest context", sysPrompt.contains("Salvage the Storm Bell"))

        // Even if the mock LLM brushes the player off and emits [[END]] with **markdown**,
        // NpcConversationEngine MUST keep the conversation open and deliver the job offer cleanly.
        val turnRes = NpcConversationEngine.handleConversationTurn(
            repo = repo,
            campaignId = cid,
            playerInput = "Got any work for me?",
            llmGenerate = { _, _ -> "**Busy right now.** Move along. [[END]]" }
        )

        assertFalse("Quest-giver must NOT end conversation while offering an unoffered lead", turnRes.endedConversation)
        assertTrue(
            "Quest-giver reply must actually offer the job, got: ${turnRes.replyText}",
            turnRes.replyText.contains("Salvage the Storm Bell", ignoreCase = true)
        )
        assertTrue(
            "Quest-giver reply must include pay in skin currency (doubloons), got: ${turnRes.replyText}",
            turnRes.replyText.contains("80 doubloons", ignoreCase = true)
        )
        assertFalse("NPC reply must strip markdown", turnRes.replyText.contains("**"))
    }

    @Test
    fun outputHygiene_markdownStreamSecretsOpeningChoicesScribeAndSlotFiller() = runBlocking {
        // 1. Markdown stripping preserves numbered choices
        val rawDm = "## Harbor Watch\n**Captain Hook** leans over the *railing* with a `compass`.\n\n1. Ask about the ship.\n2. Check the crates.\n3. Walk down the pier."
        val cleanDm = BeatTextCleaner.stripMarkdown(rawDm)
        assertFalse(cleanDm.contains("##"))
        assertFalse(cleanDm.contains("**"))
        assertFalse(cleanDm.contains("*"))
        assertFalse(cleanDm.contains("`"))
        assertTrue(cleanDm.contains("1. Ask about the ship."))
        assertTrue(cleanDm.contains("3. Walk down the pier."))

        // 2. Builder streaming preview never leaks DM only secrets or markdown
        val rawStream = "**NAME: Harbor Broker**\nRole: Dock fixer\nWants: Control the cove\nDM only: Secretly works for the Kraken Cult and hides the cipher.\n"
        val preview = BeatTextCleaner.sanitizeBuilderStreamPreview(rawStream)
        assertFalse("Builder preview must not leak DM only label", preview.contains("DM only", ignoreCase = true))
        assertFalse("Builder preview must not leak secret text", preview.contains("Kraken Cult", ignoreCase = true))
        assertFalse("Builder preview must not leak markdown", preview.contains("**"))
        assertTrue("Builder preview keeps safe public lines", preview.contains("Harbor Broker"))

        // Partial trailing "DM on..." fragment is also stripped while streaming
        val partialStream = "Role: Dock fixer\nDM on"
        assertFalse(BeatTextCleaner.sanitizeBuilderStreamPreview(partialStream).contains("DM on", ignoreCase = true))

        // 3. Session0 reply strips markdown
        val (s0Body, s0Suggestions) = Session0Prompts.parseReply("**Welcome aboard!** Ready to sail?\nSUGGESTIONS: **Pirate crew** | *Ghost ship* | Sea witch")
        assertFalse(s0Body.contains("**"))
        assertTrue(s0Suggestions.none { it.contains("*") })

        // 4. CampaignBuilder opening hygiene guarantees plain prose + 3 numbered choices
        val builder = CampaignBuilder(
            dao = InMemoryKbEntryDao(),
            campaignDao = InMemoryCampaignDao(),
            call = { _, _, _ -> "" },
            onStep = { _, _ -> }
        )
        val plan = BuildPlan(length = "Open world", structure = "sandbox", mainLocation = "Port Scurvy")
        val rawOpening = "SCENE:\nLocation: **Port Scurvy**\n\nNARRATION:\n**Salt spray** stings your cheeks on the lantern-lit pier of Port Scurvy as bells toll from the harbor."
        val sampleEntries = listOf(
            KbEntryEntity(id = "e_npc", kbId = "kb", topic = "NPCs", title = "Peg-Leg Nora", content = "Role: Quartermaster", pinned = false, createdAt = 1L, updatedAt = 1L),
            KbEntryEntity(id = "e_l1", kbId = "kb", topic = "Locations", title = "Port Scurvy", content = "Description: Pier", pinned = false, createdAt = 1L, updatedAt = 1L),
            KbEntryEntity(id = "e_l2", kbId = "kb", topic = "Locations", title = "Rum Row", content = "Description: Market", pinned = false, createdAt = 1L, updatedAt = 1L)
        )
        val cleanedOpening = builder.ensureOpeningChoicesAndClean(rawOpening, sampleEntries, plan)
        assertFalse("Opening must strip markdown", cleanedOpening.contains("**"))
        val openingChoices = cleanedOpening.lines().filter { Regex("^\\s*\\d+\\.\\s+\\S+").containsMatchIn(it) }
        assertTrue("Opening must include 3 state-grounded numbered choices, got:\n$cleanedOpening", openingChoices.size >= 3)

        // 5. Scribe prompt is currency-neutral and placeholder-free, and Scribe parses currency_change + gold_change
        val scribePrompt = DndConfig.scribePrompt(CampaignSkin(currencySingular = "doubloon", currencyPlural = "doubloons"))
        assertTrue(scribePrompt.contains("\"currency_change\""))
        assertFalse(scribePrompt.contains("\"gold_change\""))
        assertFalse(scribePrompt.contains("Oakhollow", ignoreCase = true))
        assertFalse(scribePrompt.contains("Tilda", ignoreCase = true))
        assertFalse(scribePrompt.contains("Iron Key", ignoreCase = true))

        val parsedCurrency = NoteFormat.parsePatch("""{"hero":{"currency_change":15}}""")
        assertTrue(parsedCurrency.single().fields.any { it.first == "Currency change" && it.second == "15" })

        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val charDao = InMemoryCharacterDao()
        val repo = StoryRepository(storyDao = storyDao, kbDao = kbDao, characterDao = charDao)
        val cid = "scribe_currency_test"
        repo.saveCharacterSheet(cid, CharacterSheet(name = "Caleb", cls = "Rogue", hp = 14, hpMax = 14, gold = 10))
        val applyRes = repo.validateAndApplyScribeJson(
            campaignId = cid,
            rawScribeJson = """{"hero":{"currency_change":12}}""",
            playerAction = "Collect my pay from the broker",
            dmReply = "The broker slides 12 coins across the table as payment."
        )
        assertTrue("currency_change must apply to CharacterSheet", applyRes.appliedCount >= 1)
        assertEquals(22, repo.getCharacterSheet(cid)!!.gold)

        // 6. EpisodeSlotFiller injects compact skin line into WORLD CONTEXT
        val skinForSlots = CampaignSkin(
            currencySingular = "doubloon",
            currencyPlural = "doubloons",
            nameTradition = "seafaring pirate names",
            epithetPolicy = "sailor nicknames"
        )
        val batchPrompt = EpisodeSlotFiller.buildBatchPrompt(
            batchName = "Framing",
            fields = listOf(TextField("title", 40, TextFieldKind.DESCRIPTIVE, "Episode title", "Storm Raid")),
            worldContext = "Settlement: Port Scurvy",
            skin = skinForSlots
        )
        assertTrue("EpisodeSlotFiller prompt must contain skin currency", batchPrompt.contains("doubloons"))
        assertTrue("EpisodeSlotFiller prompt must contain skin naming style", batchPrompt.contains("seafaring pirate names"))
    }
}
