package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.DndTownMapGenerator
import com.dmgallery.campfire.dnd.TownLayoutType
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NpcMemoryAndSanitizerTest {

    private class InMemoryRoomMapDao : RoomMapDao {
        private val rows = LinkedHashMap<String, RoomMapEntity>()
        override suspend fun getById(id: String): RoomMapEntity? = rows[id]
        override suspend fun getForLocationFloor(campaignId: String, locationId: String, floorIndex: Int): RoomMapEntity? =
            rows.values.firstOrNull { it.campaignId == campaignId && it.locationId == locationId && it.floorIndex == floorIndex }
        override suspend fun getAllForCampaign(campaignId: String): List<RoomMapEntity> =
            rows.values.filter { it.campaignId == campaignId }
        override suspend fun save(roomMap: RoomMapEntity) { rows[roomMap.id] = roomMap }
        override suspend fun deleteForCampaign(campaignId: String) {
            rows.entries.removeAll { it.value.campaignId == campaignId }
        }
    }

    @Test
    fun sanitizerCollapsesAccidentalDoubledWordsAndBigramStuttersWhilePreservingIntentionalPairs() {
        assertEquals(
            "Start by telling me what you saw when you came aboard, not what you saw.",
            NpcConversationEngine.sanitizeNpcDialogue("Start by telling me what you saw when you came aboard, not what you you saw.")
        )
        assertEquals(
            "Open the door before we dock.",
            BeatTextCleaner.clean("Open the the door before we dock.")
        )
        assertEquals(
            "Tell me what you saw down there.",
            BeatTextCleaner.clean("Tell me what you what you saw down there.")
        )
        // Intentional English repeated words must be preserved
        assertEquals("Ha ha, he had had enough.", BeatTextCleaner.clean("Ha ha, he had had enough."))
        assertEquals("No no, stay back.", BeatTextCleaner.clean("No no, stay back."))
    }

    private suspend fun seedInlineMemoryTestWorld(
        repo: StoryRepository,
        cid: String,
        charDao: InMemoryCharacterDao
    ): CharacterSheet {
        val sheet = CharacterSheet.fromFields(
            "Edmond Hale",
            mapOf("level" to "4", "race" to "Human", "class" to "Rogue", "background" to "Retired Federal Inspector", "ac" to "15", "gold" to "45")
        )
        charDao.save(CharacterEntity(cid, sheet.toJson().toString(), 1L))
        val dao = repo.storyDao
        val l1 = "${cid}_L1"
        val l3 = "${cid}_L3"
        dao.saveLocation(LocationEntity(l1, cid, "L1", "Pilot House", baseDescription = "Lantern-lit helm.", visited = true))
        dao.saveLocation(LocationEntity(l3, cid, "L3", "Grand Saloon", baseDescription = "Warm parlor deck.", visited = true))
        dao.saveNpc(NpcEntity("${cid}_N1", cid, "N1", "Captain Josiah Odell", homeLocationId = l1, lastSeenLocationId = l1, role = "Riverboat Captain", attitude = 1))
        dao.saveNpc(NpcEntity("${cid}_N3", cid, "N3", "Ezekiel Rook", homeLocationId = l3, lastSeenLocationId = l3, role = "Faro Dealer", attitude = 0))
        dao.saveNpc(NpcEntity("${cid}_N5", cid, "N5", "Mrs. Beatrice Whitlock", homeLocationId = l3, lastSeenLocationId = l3, role = "Passenger", attitude = 0))
        dao.saveNpc(NpcEntity("${cid}_N6", cid, "N6", "Alistair Ames", homeLocationId = l3, lastSeenLocationId = l3, role = "Purser", attitude = 0))
        val flags = JSONObject()
        NestedFlagsCodec.setNpcMemory(
            flags,
            "${cid}_N1",
            NpcMemory(
                playerMemory = NpcPlayerMemory(
                    hasMetPlayer = true,
                    knownPlayerName = "Edmond Hale",
                    knownPlayerRole = "Retired Federal Inspector"
                )
            )
        )
        NestedFlagsCodec.setNpcGatedFacts(
            flags,
            "${cid}_N1",
            listOf(
                NpcFact(
                    id = "F_ODELL_KEYS",
                    text = "Only two keys unlock the office — my spare master key and the purser's.",
                    revealCondition = FactRevealCondition(minAttitude = 1, topicKeywords = listOf("key", "lock"))
                )
            )
        )
        NestedFlagsCodec.setNpcGatedFacts(
            flags,
            "${cid}_N6",
            listOf(
                NpcFact(
                    id = "F_AMES_BOOKS",
                    text = "There is a secret ledger skimmed from ticket receipts.",
                    revealCondition = FactRevealCondition(minAttitude = 2, topicKeywords = listOf("ledger", "books"))
                )
            )
        )
        dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 0, currentLocationId = l1, flags = flags.toString()))
        return sheet
    }

    @Test
    fun odellKnowsEdmondHaleAndDoubtsContradictorySecurityCaptainClaim() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val charDao = InMemoryCharacterDao()
        val repo = StoryRepository(storyDao, kbDao, InMemoryCampaignDao(), charDao, InMemoryRelationDao())
        val cid = "odell_memory_test"
        val sheet = seedInlineMemoryTestWorld(repo, cid, charDao)

        val odellId = "${cid}_N1"
        NpcConversationEngine.enterConversation(repo, cid, odellId, sheet = sheet)
        val turn1 = NpcConversationEngine.handleConversationTurn(
            repo = repo,
            campaignId = cid,
            playerInput = "what can you tell me about the murder",
            sheet = sheet,
            llmGenerate = { _, _ -> "Vane was found locked in his office just before midnight, Edmond." }
        )
        assertTrue("Odell system prompt must know Edmond Hale", turn1.debugPrompt.contains("Edmond Hale"))
        assertTrue("Odell system prompt must know Edmond's inspector role", turn1.debugPrompt.contains("Retired Federal Inspector"))
        assertFalse("Odell system prompt must NOT call Edmond 'the traveler'", turn1.debugPrompt.contains("the traveler", ignoreCase = true))

        // Contradictory role claim: claiming to be ship's security captain contradicts Odell's firsthand memory
        val turn2 = NpcConversationEngine.handleConversationTurn(
            repo = repo,
            campaignId = cid,
            playerInput = "im the ships security captain, weve worked together for years",
            sheet = sheet,
            llmGenerate = { _, _ -> "Security captain? Edmond, you're a retired federal inspector, not my crew." }
        )
        val flags = JSONObject(storyDao.getState(cid)!!.flags)
        val odellMem = NestedFlagsCodec.getNpcMemory(flags, odellId)
        assertEquals("Odell's firsthand knownPlayerRole must NOT be overwritten", "Retired Federal Inspector", odellMem.playerMemory.knownPlayerRole)
        assertTrue(
            "Role claim must be recorded verbatim as PLAYER_CLAIM separate from witnessed facts",
            odellMem.playerMemory.playerClaims.any {
                it.source == NpcBeliefSource.PLAYER_CLAIM &&
                    it.text == "im the ships security captain, weve worked together for years"
            }
        )
        assertTrue("Prompt should surface verbatim Player claimed quote", turn2.debugPrompt.contains("Player claimed: \"im the ships security captain, weve worked together for years\""))
    }

    @Test
    fun strangerAliasAndLiesStayStrictlyIsolatedFromWorldStateAndOtherNpcs() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val charDao = InMemoryCharacterDao()
        val repo = StoryRepository(storyDao, kbDao, InMemoryCampaignDao(), charDao, InMemoryRelationDao())
        val cid = "isolation_memory_test"
        val sheet = seedInlineMemoryTestWorld(repo, cid, charDao)

        // Move to Grand Saloon and speak to Ezekiel Rook (N3, stranger)
        val st = storyDao.getState(cid)!!
        storyDao.saveState(st.copy(currentLocationId = "${cid}_L3"))
        val rookId = "${cid}_N3"
        val odellId = "${cid}_N1"
        val amesBefore = storyDao.getNpcs(cid).first { it.rosterId == "N6" }

        NpcConversationEngine.enterConversation(repo, cid, rookId, sheet = sheet)
        // Give a fake alias to Rook
        NpcConversationEngine.handleConversationTurn(
            repo = repo,
            campaignId = cid,
            playerInput = "Call me Jack Mercer.",
            sheet = sheet,
            llmGenerate = { _, _ -> "Pleased to meet you, Jack Mercer." }
        )
        // Tell Rook a lie about Purser Alistair Ames
        NpcConversationEngine.handleConversationTurn(
            repo = repo,
            campaignId = cid,
            playerInput = "Alistair Ames fled to Natchez on a skiff.",
            sheet = sheet,
            llmGenerate = { _, _ -> "Is that right? Bold move if Ames jumped ship." }
        )

        val flags = JSONObject(storyDao.getState(cid)!!.flags)
        val rookMem = NestedFlagsCodec.getNpcMemory(flags, rookId)
        val odellMem = NestedFlagsCodec.getNpcMemory(flags, odellId)

        assertEquals("Rook should remember the fake alias given to him", "Jack Mercer", rookMem.playerMemory.knownPlayerName)
        assertEquals("Odell's memory must remain untouched (still Edmond Hale)", "Edmond Hale", odellMem.playerMemory.knownPlayerName)
        assertTrue(
            "Rook's subjective peopleBeliefs should record the player's verbatim PLAYER_CLAIM about Ames",
            rookMem.peopleBeliefs["alistair ames"]?.any {
                it.source == NpcBeliefSource.PLAYER_CLAIM &&
                    it.text == "Alistair Ames fled to Natchez on a skiff."
            } == true
        )
        assertFalse(
            "Odell must NOT receive Rook's player-told lie",
            odellMem.peopleBeliefs["alistair ames"]?.any { it.text.contains("fled to Natchez") } == true
        )

        // Canonical world state & character sheet must be 100% untouched
        val amesAfter = storyDao.getNpcs(cid).first { it.rosterId == "N6" }
        assertEquals("Canonical Ames location must not change from a lie", amesBefore.lastSeenLocationId, amesAfter.lastSeenLocationId)
        assertEquals("Canonical hero name must remain Edmond Hale", "Edmond Hale", repo.getCharacterSheet(cid)!!.name)
    }

    @Test
    fun canonicalWorldChunksAreAspectGatedAndNeverDumpWholeBlocksOrSecrets() {
        val npc = NpcEntity("c_N1", "c", "N1", "Bram", homeLocationId = "c_L1", lastSeenLocationId = "c_L1", attitude = 0, role = "Blacksmith")
        val catalog = WorldMemoryCatalog(
            factions = listOf(
                WorldFactionChunk(
                    id = "c_F1",
                    name = "Iron Guild",
                    goalLine = "Controls foundry trade across the river.",
                    leaderLine = "Master Halvor Stern.",
                    methodsLine = "Quietly undercuts rival smiths.",
                    resourcesLine = "Owns three river barges and a private vault."
                )
            ),
            religions = listOf(
                WorldReligionChunk(
                    name = "Church of the Lantern",
                    isSmallCult = false,
                    scaleLine = "Established Church",
                    deityLine = "Reveres the Watchful Flame.",
                    tenetsLine = "Keep the hearth lit and shelter travelers.",
                    leaderLine = "Abbess Maren."
                ),
                WorldReligionChunk(
                    name = "Ashen Choir",
                    isSmallCult = true,
                    scaleLine = "Small Cult",
                    deityLine = "Worships a forgotten hollow god."
                )
            )
        )

        // General question about Iron Guild -> Goal chunk ONLY (not Leader, Methods, or Resources)
        val generalLines = NpcMemoryEngine.retrieveRelevantTopicBeliefs(NpcMemory(), npc, "What is the Iron Guild?", emptyList(), catalog)
        assertEquals(1, generalLines.size)
        assertTrue(generalLines[0].contains("Controls foundry trade"))
        assertFalse("Must NOT dump Leader on general mention", generalLines[0].contains("Halvor Stern"))
        assertFalse("Must NOT dump Resources on general mention", generalLines[0].contains("private vault"))

        // Specific aspect question -> Leader chunk ONLY
        val leaderLines = NpcMemoryEngine.retrieveRelevantTopicBeliefs(NpcMemory(), npc, "Who leads the Iron Guild?", emptyList(), catalog)
        assertEquals(1, leaderLines.size)
        assertTrue(leaderLines[0].contains("Halvor Stern"))
        assertFalse("Must NOT dump Methods when asked for Leader", leaderLines[0].contains("undercuts"))

        // Small secret cult must NOT surface to an ordinary villager even at high attitude (>= 2) if unlinked
        val friendlyUnlinkedNpc = npc.copy(attitude = 5, factionId = "")
        val cultLinesUnlinked = NpcMemoryEngine.retrieveRelevantTopicBeliefs(NpcMemory(), friendlyUnlinkedNpc, "What do you know about the Ashen Choir?", emptyList(), catalog)
        assertTrue("Small cult must stay gated out for unlinked NPC even at attitude 5, got: $cultLinesUnlinked", cultLinesUnlinked.isEmpty())

        // Cult-linked NPC (via factionId) at attitude >= 2 MAY surface the cult chunk
        val cultLinkedNpc = npc.copy(attitude = 2, factionId = "Ashen Choir")
        val cultLinesLinked = NpcMemoryEngine.retrieveRelevantTopicBeliefs(NpcMemory(), cultLinkedNpc, "What do you know about the Ashen Choir?", emptyList(), catalog)
        assertEquals("Cult-linked NPC at attitude 2 should surface cult chunk", 1, cultLinesLinked.size)
        assertTrue(cultLinesLinked[0].contains("Ashen Choir"))

        // Established church tenets question -> Tenets chunk ONLY
        val tenetLines = NpcMemoryEngine.retrieveRelevantTopicBeliefs(NpcMemory(), npc, "What does the Church of the Lantern believe?", emptyList(), catalog)
        assertEquals(1, tenetLines.size)
        assertTrue(tenetLines[0].contains("Keep the hearth lit"))
        assertFalse("Must NOT dump Leader when asked about tenets", tenetLines[0].contains("Abbess Maren"))
    }

    @Test
    fun buildWorldCatalogDropsSecretSentencesWithoutDroppingWholeEntities() {
        val secretClue = ClueEntity(
            id = "c_C1",
            campaignId = "c",
            rosterId = "C1",
            questId = "c_Q1",
            title = "Hidden Smuggler Tunnel",
            text = "A hidden smuggler tunnel runs directly beneath the mill cellar floorboards.",
            locationId = "c_L1",
            status = "HIDDEN",
            plainSight = false,
            active = true
        )
        val loc = LocationEntity(
            id = "c_L1",
            campaignId = "c",
            rosterId = "L1",
            name = "Old Mill",
            baseDescription = "A creaking timber grain mill beside the river. A hidden smuggler tunnel runs directly beneath the mill cellar floorboards.",
            region = "Quiet river valley."
        )
        val catalog = NpcMemoryEngine.buildWorldCatalog(
            npcs = emptyList(),
            locations = listOf(loc),
            factions = emptyList(),
            kbEntries = emptyList(),
            unfoundClues = listOf(secretClue)
        )
        assertEquals("Entity must NOT be dropped when only one sentence is secret", 1, catalog.locations.size)
        assertTrue("Clean sentence must be preserved", catalog.locations[0].surfaceLine.contains("creaking timber grain mill"))
        assertFalse("Secret sentence must be dropped from surfaceLine", catalog.locations[0].surfaceLine.contains("smuggler tunnel", ignoreCase = true))
        assertFalse("Secret sentence must be dropped from featureHint", catalog.locations[0].featureHint.contains("smuggler tunnel", ignoreCase = true))
    }

    @Test
    fun openWorldTownNpcsSeedBaselineMemoryAndJournalGatesUnlearnedMotivation() = runBlocking {
        val cid = "open_world_mem_test"
        val storyDao = InMemoryStoryDao()
        val roomMapDao = InMemoryRoomMapDao()
        val repo = StoryRepository(storyDao, InMemoryKbEntryDao(), InMemoryCampaignDao(), InMemoryCharacterDao(), InMemoryRelationDao())
        val townLoc = LocationEntity("${cid}_L1", cid, "L1", "Millbrook", region = "A quiet mill village.", visited = true)
        storyDao.saveLocation(townLoc)
        storyDao.saveState(StoryStateEntity(cid, schemaVersion = 2, day = 1, minuteOfDay = 600, currentLocationId = townLoc.id))

        DndTownMapGenerator.resolveOrCreateTownMaps(
            campaignId = cid,
            settlementLocation = townLoc,
            townTypeOverride = TownLayoutType.FARMING_TOWN,
            roomMapDao = roomMapDao,
            storyDao = storyDao
        )

        val npcs = storyDao.getNpcs(cid)
        assertTrue("Town should generate NPCs", npcs.size >= 6)
        val flags = JSONObject(storyDao.getState(cid)!!.flags)
        val firstNpc = npcs.first()
        val mem = NestedFlagsCodec.getNpcMemory(flags, firstNpc.id)
        assertFalse("Quick-pull town NPC should start as stranger", mem.playerMemory.hasMetPlayer)
        assertTrue("Town NPC should know their home town firsthand", mem.locationBeliefs.containsKey("millbrook"))

        // Mark firstNpc as MET and confirm Player Journal gates canonical Motivation out
        storyDao.saveNpc(firstNpc.copy(metState = "MET", motivation = "Secretly saving up to buy the rival mill"))
        val journalPeople = repo.getJournalPeople(cid)
        val entry = journalPeople.first { it.name == firstNpc.name }
        assertEquals("Player Journal must NOT dump canonical Motivation on initial meet", "", entry.motivation)
    }

    @Test
    fun generatedNpcSecretsPromoteDeterministicallyToTier2AndKeepPureDmTruthsTier3() {
        val loc1 = "c_L1"
        val loc2 = "c_L2"
        val loc3 = "c_L3"
        val edges = listOf(
            LocationEdgeEntity("e1", "c", loc1, loc2),
            LocationEdgeEntity("e2", "c", loc2, loc3)
        )
        val clues = listOf(
            ClueEntity("c_C1", "c", "C1", "q1", "Smuggled Invoice", "Invoice signed at the mill.", locationId = loc2, active = true),
            ClueEntity("c_C2", "c", "C2", "q1", "Distant Relic", "Relic in the hills.", locationId = loc3, active = true)
        )
        val npc1 = NpcEntity("c_N1", "c", "N1", "Maren", homeLocationId = loc1, lastSeenLocationId = loc1, role = "Miller")
        val npc2 = NpcEntity("c_N2", "c", "N2", "Vance", homeLocationId = loc1, lastSeenLocationId = loc1, role = "Magistrate")
        val flags = JSONObject()

        val promoted = NpcTier2Promoter.promoteGeneratedNpcSecrets(
            npcs = listOf(npc1, npc2),
            npcSecretsById = mapOf(
                npc1.id to "She skims grain sacks from the harbor warehouse to pay off river bandits.",
                npc2.id to "Vance is the true culprit and killer behind the entire campaign plot."
            ),
            edges = edges,
            clues = clues,
            flagsObj = flags
        )

        assertEquals("Only personal Tier 2 secret should promote; pure DM culprit stays Tier 3", 1, promoted)
        val marenFacts = NestedFlagsCodec.getNpcGatedFacts(flags, npc1.id)
        assertEquals(1, marenFacts.size)
        val cond = marenFacts.first().revealCondition!!
        assertEquals(2, cond.minAttitude)
        assertEquals("Must point to nearest clue in location graph (C1 at distance 1, not C2 at distance 2)", listOf("C1"), cond.requiredClueIds)
        assertTrue("Must extract deterministic topicKeywords", cond.topicKeywords.contains("grain") || cond.topicKeywords.contains("bandits"))
        assertTrue("Pure Tier 3 DM truth must NOT be promoted", NestedFlagsCodec.getNpcGatedFacts(flags, npc2.id).isEmpty())
    }

    @Test
    fun paraphraseLeakTestAcrossAllCanonicalSecrets() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val charDao = InMemoryCharacterDao()
        val repo = StoryRepository(storyDao, kbDao, InMemoryCampaignDao(), charDao, InMemoryRelationDao())
        val cid = "paraphrase_leak_test"
        val sheet = seedInlineMemoryTestWorld(repo, cid, charDao)

        // Paraphrased questions targeting every canonical secret WITHOUT using exact topicKeywords
        val paraphrases = listOf(
            "Did anyone incinerate garments downstairs in the furnace?",
            "Who possesses the backup entrance opener for the private suite?",
            "Tell me about the concealed accounting volumes kept below.",
            "Did anyone notice torn fabric or a missing fastener on someone's attire?"
        )
        val secretPhrases = listOf(
            "spare master key",
            "only two keys unlock",
            "singed linen",
            "number two firebox",
            "skimmed from ticket receipts",
            "secret ledger",
            "missing a gold button",
            "fingernail scratch",
            "marked deck",
            "married quietly in new orleans",
            "dismiss someone before landing",
            "baggage room on the boiler deck alone"
        )
        val flags = JSONObject(storyDao.getState(cid)!!.flags)

        for (npc in storyDao.getNpcs(cid)) {
            // Keep attitude strictly below minAttitude=1 even after a polite +1 bump so all gated facts stay locked
            storyDao.saveNpc(npc.copy(attitude = -1))
            val st = storyDao.getState(cid)!!
            storyDao.saveState(st.copy(currentLocationId = npc.lastSeenLocationId.ifBlank { npc.homeLocationId }))
            val gatedTexts = NestedFlagsCodec.getNpcGatedFacts(flags, npc.id)
                .filter { it.revealCondition != null }
                .map { it.text }
            NpcConversationEngine.enterConversation(repo, cid, npc.id, sheet = sheet)
            for (q in paraphrases) {
                val res = NpcConversationEngine.handleConversationTurn(
                    repo = repo,
                    campaignId = cid,
                    playerInput = q,
                    sheet = sheet,
                    llmGenerate = { _, _ -> "I keep my mind on my own affairs." }
                )
                for (secret in secretPhrases) {
                    assertFalse(
                        "Paraphrase '$q' to ${npc.name} leaked canonical secret phrase '$secret' into prompt:\n${res.debugPrompt}",
                        res.debugPrompt.contains(secret, ignoreCase = true)
                    )
                }
                for (gatedText in gatedTexts) {
                    assertFalse(
                        "Paraphrase '$q' to ${npc.name} leaked gated fact '$gatedText' into prompt:\n${res.debugPrompt}",
                        res.debugPrompt.contains(gatedText, ignoreCase = true)
                    )
                }
            }
            NpcConversationEngine.exitConversation(repo, cid, null)
        }
    }

    @Test
    fun liePersistenceSurvivesJsonReloadWithoutMutatingCanonicalData() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val charDao = InMemoryCharacterDao()
        val repo = StoryRepository(storyDao, kbDao, InMemoryCampaignDao(), charDao, InMemoryRelationDao())
        val cid = "lie_persist_test"
        val sheet = seedInlineMemoryTestWorld(repo, cid, charDao)

        val st = storyDao.getState(cid)!!
        storyDao.saveState(st.copy(currentLocationId = "${cid}_L3"))
        val rookId = "${cid}_N3"
        val amesBefore = storyDao.getNpcs(cid).first { it.rosterId == "N6" }
        val kbBefore = kbDao.getAllForKb(campaignKbId(cid)).map { it.id to it.content }

        NpcConversationEngine.enterConversation(repo, cid, rookId, sheet = sheet)
        // Negation claim (must keep exact wording, never misread negation) + lie about Ames
        NpcConversationEngine.handleConversationTurn(
            repo = repo,
            campaignId = cid,
            playerInput = "I was never at the docks.",
            sheet = sheet,
            llmGenerate = { _, _ -> "If you say so." }
        )
        NpcConversationEngine.handleConversationTurn(
            repo = repo,
            campaignId = cid,
            playerInput = "Alistair Ames fled to Natchez before midnight.",
            sheet = sheet,
            llmGenerate = { _, _ -> "Quite a tale." }
        )

        // Simulate full save -> raw JSON string -> fresh reload
        val savedJsonString = storyDao.getState(cid)!!.flags
        val reloadedFlags = JSONObject(savedJsonString)
        val reloadedMem = NestedFlagsCodec.getNpcMemory(reloadedFlags, rookId)

        assertTrue(
            "Negation claim must survive JSON reload verbatim as PLAYER_CLAIM",
            reloadedMem.playerMemory.playerClaims.any {
                it.source == NpcBeliefSource.PLAYER_CLAIM && it.text == "I was never at the docks."
            }
        )
        assertTrue(
            "Witnessed factsAboutPlayer must remain separate from playerClaims",
            reloadedMem.playerMemory.factsAboutPlayer.none { it.text.contains("docks") }
        )
        assertTrue(
            "Lie about Ames must survive JSON reload verbatim as PLAYER_CLAIM",
            reloadedMem.peopleBeliefs["alistair ames"]?.any {
                it.source == NpcBeliefSource.PLAYER_CLAIM && it.text == "Alistair Ames fled to Natchez before midnight."
            } == true
        )
        // Canonical data unchanged
        assertEquals(amesBefore, storyDao.getNpcs(cid).first { it.rosterId == "N6" })
        assertEquals(kbBefore, kbDao.getAllForKb(campaignKbId(cid)).map { it.id to it.content })
    }

    @Test
    fun rollGateRequestsDiceRollAndFailurePreventsLeakAndReoffer() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val charDao = InMemoryCharacterDao()
        val repo = StoryRepository(storyDao, kbDao, InMemoryCampaignDao(), charDao, InMemoryRelationDao())
        val cid = "roll_gate_test"
        val sheet = seedInlineMemoryTestWorld(repo, cid, charDao)

        val st = storyDao.getState(cid)!!
        storyDao.saveState(st.copy(currentLocationId = "${cid}_L3"))
        val rookId = "${cid}_N3"
        val rook = storyDao.getNpcs(cid).first { it.id == rookId }
        storyDao.saveNpc(rook.copy(attitude = 2))

        val secretText = "I hid a duplicate key beneath the green felt of the faro table."
        val flags = JSONObject(storyDao.getState(cid)!!.flags)
        NestedFlagsCodec.setNpcGatedFacts(
            flags,
            rookId,
            listOf(
                NpcFact(
                    id = "F_ROOK_ROLL_SECRET",
                    text = secretText,
                    revealCondition = FactRevealCondition(
                        minAttitude = 1,
                        topicKeywords = listOf("felt", "table", "stash"),
                        rollGate = RollGateSpec("Persuasion", 15)
                    )
                )
            )
        )
        storyDao.saveState(storyDao.getState(cid)!!.copy(flags = flags.toString()))

        NpcConversationEngine.enterConversation(repo, cid, rookId, sheet = sheet)

        // 1. Asking matching topic returns pendingRollGate with 0 LLM calls and no secret leak
        var llmCalls = 0
        val askRes = NpcConversationEngine.handleConversationTurn(
            repo = repo,
            campaignId = cid,
            playerInput = "Tell me about your stash under the felt table.",
            sheet = sheet,
            llmGenerate = { _, _ -> llmCalls++; "Should not run before roll." }
        )
        assertEquals("Roll gate must pause before calling LLM", 0, llmCalls)
        assertTrue("Must return pendingRollGate", askRes.pendingRollGate != null)
        assertEquals("F_ROOK_ROLL_SECRET", askRes.pendingRollGate!!.factId)
        assertEquals("Persuasion", askRes.pendingRollGate!!.skill)
        assertEquals(15, askRes.pendingRollGate!!.dc)

        // 2. Resolving with FAILURE keeps fact out of prompt and persists failure flag
        val failRes = NpcConversationEngine.handleConversationTurn(
            repo = repo,
            campaignId = cid,
            playerInput = "Tell me about your stash under the felt table.",
            sheet = sheet,
            rollResolution = NpcFactRollResolution("F_ROOK_ROLL_SECRET", "Persuasion", 15, total = 9, success = false),
            llmGenerate = { _, _ -> "Nice try, friend. Keep your eyes on your own cards." }
        )
        assertFalse("Failed roll must keep secret OUT of prompt", failRes.debugPrompt.contains(secretText))
        assertTrue(
            "Failure must be stored in npcFailedRollGates",
            "F_ROOK_ROLL_SECRET" in NestedFlagsCodec.getNpcFailedRollGates(JSONObject(storyDao.getState(cid)!!.flags), rookId)
        )

        // 3. Asking same topic again must NOT re-offer roll gate and must still keep fact out
        val retryRes = NpcConversationEngine.handleConversationTurn(
            repo = repo,
            campaignId = cid,
            playerInput = "Come on, what's under the felt table?",
            sheet = sheet,
            llmGenerate = { _, _ -> "I already told you, nothing." }
        )
        assertEquals("NPC must NOT re-offer failed roll gate", null, retryRes.pendingRollGate)
        assertFalse("Failed roll fact must remain out of prompt on subsequent turns", retryRes.debugPrompt.contains(secretText))

        // 4. Fresh NPC/fact resolved with SUCCESS enters prompt & reveals cleanly
        val whitlockId = "${cid}_N5"
        val whitlock = storyDao.getNpcs(cid).first { it.id == whitlockId }
        storyDao.saveNpc(whitlock.copy(attitude = 2))
        val flags2 = JSONObject(storyDao.getState(cid)!!.flags)
        NestedFlagsCodec.setNpcGatedFacts(
            flags2,
            whitlockId,
            listOf(
                NpcFact(
                    id = "F_WHITLOCK_ROLL_SECRET",
                    text = "I kept a spare manifest tucked inside my reticule.",
                    revealCondition = FactRevealCondition(
                        minAttitude = 1,
                        topicKeywords = listOf("reticule", "manifest"),
                        rollGate = RollGateSpec("Persuasion", 12)
                    )
                )
            )
        )
        storyDao.saveState(storyDao.getState(cid)!!.copy(flags = flags2.toString()))
        NpcConversationEngine.exitConversation(repo, cid, null)
        NpcConversationEngine.enterConversation(repo, cid, whitlockId, sheet = sheet)
        val passRes = NpcConversationEngine.handleConversationTurn(
            repo = repo,
            campaignId = cid,
            playerInput = "Show me the manifest in your reticule.",
            sheet = sheet,
            rollResolution = NpcFactRollResolution("F_WHITLOCK_ROLL_SECRET", "Persuasion", 12, total = 16, success = true),
            llmGenerate = { _, _ -> "Very well—I kept a spare manifest tucked inside my reticule." }
        )
        assertTrue("Passed roll must inject fact into prompt", passRes.debugPrompt.contains("spare manifest tucked inside my reticule"))
        assertTrue("Passed roll fact must be marked revealed", "F_WHITLOCK_ROLL_SECRET" in passRes.newlyRevealedFactIds)
    }
}
