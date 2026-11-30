package com.dmgallery.campfire

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class InMemoryStoryDao : StoryDao {
    private val states = LinkedHashMap<String, StoryStateEntity>()
    private val locations = LinkedHashMap<String, LocationEntity>()
    private val edges = LinkedHashMap<String, LocationEdgeEntity>()
    private val npcs = LinkedHashMap<String, NpcEntity>()
    private val factions = LinkedHashMap<String, FactionEntity>()
    private val quests = LinkedHashMap<String, QuestEntity>()
    private val steps = LinkedHashMap<String, QuestStepEntity>()
    private val clues = LinkedHashMap<String, ClueEntity>()
    private val events = LinkedHashMap<String, StoryEventEntity>()
    private val locationEvents = LinkedHashMap<String, LocationEventEntity>()
    private val proposals = LinkedHashMap<String, ProposalEntity>()

    override suspend fun getState(campaignId: String): StoryStateEntity? = states[campaignId]
    override fun observeState(campaignId: String): Flow<StoryStateEntity?> = MutableStateFlow(states[campaignId])
    override suspend fun saveState(state: StoryStateEntity) { states[state.campaignId] = state }

    override suspend fun getLocations(campaignId: String): List<LocationEntity> =
        locations.values.filter { it.campaignId == campaignId }.sortedBy { it.rosterId }
    override fun observeLocations(campaignId: String): Flow<List<LocationEntity>> =
        MutableStateFlow(locations.values.filter { it.campaignId == campaignId }.sortedBy { it.rosterId })
    override suspend fun saveLocation(location: LocationEntity) { locations[location.id] = location }
    override suspend fun saveLocations(locations: List<LocationEntity>) { locations.forEach { this.locations[it.id] = it } }

    override suspend fun getEdges(campaignId: String): List<LocationEdgeEntity> =
        edges.values.filter { it.campaignId == campaignId }
    override fun observeEdges(campaignId: String): Flow<List<LocationEdgeEntity>> =
        MutableStateFlow(edges.values.filter { it.campaignId == campaignId })
    override suspend fun saveEdge(edge: LocationEdgeEntity) { edges[edge.id] = edge }
    override suspend fun saveEdges(edges: List<LocationEdgeEntity>) { edges.forEach { this.edges[it.id] = it } }

    override suspend fun getNpcs(campaignId: String): List<NpcEntity> =
        npcs.values.filter { it.campaignId == campaignId }.sortedBy { it.rosterId }
    override fun observeNpcs(campaignId: String): Flow<List<NpcEntity>> =
        MutableStateFlow(npcs.values.filter { it.campaignId == campaignId }.sortedBy { it.rosterId })
    override suspend fun saveNpc(npc: NpcEntity) { npcs[npc.id] = npc }
    override suspend fun saveNpcs(npcs: List<NpcEntity>) { npcs.forEach { this.npcs[it.id] = it } }

    override suspend fun getFactions(campaignId: String): List<FactionEntity> =
        factions.values.filter { it.campaignId == campaignId }.sortedBy { it.rosterId }
    override suspend fun saveFaction(faction: FactionEntity) { factions[faction.id] = faction }
    override suspend fun saveFactions(factions: List<FactionEntity>) { factions.forEach { this.factions[it.id] = it } }

    override suspend fun getQuests(campaignId: String): List<QuestEntity> =
        quests.values.filter { it.campaignId == campaignId }.sortedWith(compareBy({ it.sortIndex }, { it.rosterId }))
    override fun observeQuests(campaignId: String): Flow<List<QuestEntity>> =
        MutableStateFlow(quests.values.filter { it.campaignId == campaignId })
    override suspend fun saveQuest(quest: QuestEntity) { quests[quest.id] = quest }
    override suspend fun saveQuests(quests: List<QuestEntity>) { quests.forEach { this.quests[it.id] = it } }

    override suspend fun getQuestSteps(campaignId: String): List<QuestStepEntity> =
        steps.values.filter { it.campaignId == campaignId }.sortedWith(compareBy({ it.questId }, { it.idx }))
    override suspend fun getStepsForQuest(questId: String): List<QuestStepEntity> =
        steps.values.filter { it.questId == questId }.sortedBy { it.idx }
    override fun observeQuestSteps(campaignId: String): Flow<List<QuestStepEntity>> =
        MutableStateFlow(steps.values.filter { it.campaignId == campaignId })
    override suspend fun saveQuestStep(step: QuestStepEntity) { steps[step.id] = step }
    override suspend fun saveQuestSteps(steps: List<QuestStepEntity>) { steps.forEach { this.steps[it.id] = it } }

    override suspend fun getClues(campaignId: String): List<ClueEntity> =
        clues.values.filter { it.campaignId == campaignId }.sortedBy { it.rosterId }
    override fun observeClues(campaignId: String): Flow<List<ClueEntity>> =
        MutableStateFlow(clues.values.filter { it.campaignId == campaignId })
    override suspend fun saveClue(clue: ClueEntity) { clues[clue.id] = clue }
    override suspend fun saveClues(clues: List<ClueEntity>) { clues.forEach { this.clues[it.id] = it } }

    override suspend fun getEvents(campaignId: String): List<StoryEventEntity> =
        events.values.filter { it.campaignId == campaignId }.sortedWith(compareBy({ it.day }, { it.minute }))
    override suspend fun saveEvent(event: StoryEventEntity) { events[event.id] = event }

    override suspend fun getLocationEvents(campaignId: String, locationId: String): List<LocationEventEntity> =
        locationEvents.values.filter { it.campaignId == campaignId && it.locationId == locationId }
            .sortedWith(compareBy({ it.turnNumber }, { it.day }, { it.minute }))
    override suspend fun getAllLocationEvents(campaignId: String): List<LocationEventEntity> =
        locationEvents.values.filter { it.campaignId == campaignId }
            .sortedWith(compareBy({ it.turnNumber }, { it.day }, { it.minute }))
    override suspend fun saveLocationEvent(event: LocationEventEntity) { locationEvents[event.id] = event }
    override suspend fun saveLocationEvents(events: List<LocationEventEntity>) { events.forEach { locationEvents[it.id] = it } }

    override suspend fun getProposals(campaignId: String): List<ProposalEntity> =
        proposals.values.filter { it.campaignId == campaignId }
    override fun observePendingProposals(campaignId: String): Flow<List<ProposalEntity>> =
        MutableStateFlow(proposals.values.filter { it.campaignId == campaignId && it.status == "PENDING" })
    override suspend fun saveProposal(proposal: ProposalEntity) { proposals[proposal.id] = proposal }

    override suspend fun deleteStateForCampaign(campaignId: String) { states.remove(campaignId) }
    override suspend fun deleteLocationsForCampaign(campaignId: String) { locations.keys.removeAll(locations.filterValues { it.campaignId == campaignId }.keys) }
    override suspend fun deleteEdgesForCampaign(campaignId: String) { edges.keys.removeAll(edges.filterValues { it.campaignId == campaignId }.keys) }
    override suspend fun deleteNpcsForCampaign(campaignId: String) { npcs.keys.removeAll(npcs.filterValues { it.campaignId == campaignId }.keys) }
    override suspend fun deleteFactionsForCampaign(campaignId: String) { factions.keys.removeAll(factions.filterValues { it.campaignId == campaignId }.keys) }
    override suspend fun deleteQuestsForCampaign(campaignId: String) { quests.keys.removeAll(quests.filterValues { it.campaignId == campaignId }.keys) }
    override suspend fun deleteQuestStepsForCampaign(campaignId: String) { steps.keys.removeAll(steps.filterValues { it.campaignId == campaignId }.keys) }
    override suspend fun deleteCluesForCampaign(campaignId: String) { clues.keys.removeAll(clues.filterValues { it.campaignId == campaignId }.keys) }
    override suspend fun deleteEventsForCampaign(campaignId: String) { events.keys.removeAll(events.filterValues { it.campaignId == campaignId }.keys) }
    override suspend fun deleteLocationEventsForCampaign(campaignId: String) { locationEvents.keys.removeAll(locationEvents.filterValues { it.campaignId == campaignId }.keys) }
    override suspend fun deleteProposalsForCampaign(campaignId: String) { proposals.keys.removeAll(proposals.filterValues { it.campaignId == campaignId }.keys) }
}

class Part2StoryRepositoryTest {

    @Before
    fun setUp() {
        DndLogger.clearMemoryLogs()
        CampaignAliasResolver.clearActiveSkin()
    }

    private suspend fun seedCampaignNotes(
        kbDao: InMemoryKbEntryDao,
        campaignId: String,
        kind: String
    ) {
        val kbId = DndConfig.campaignKbId(campaignId)
        var t = 100L
        fun add(topic: String, title: String, noteKind: String, fields: Map<String, Any>, pinned: Boolean = false) {
            val nd = NoteData(noteKind, title, LinkedHashMap(fields))
            val id = "${campaignId}_${t}"
            t += 10L
            runBlocking {
                KbNotes.saveFromData(kbDao, kbId, id, nd, pinned = pinned, topic = topic)
            }
        }

        when (kind) {
            "old_mystery" -> {
                add("Locations", "Manor Foyer", "LOCATION", mapOf("Description" to "Grand marble foyer", "Connected to" to "Locked Study, Dining Hall", "Visited" to "yes"))
                add("Locations", "Locked Study", "LOCATION", mapOf("Description" to "Oak-paneled study", "Connected to" to "Manor Foyer, Secret Cellar", "Visited" to "no"))
                add("Locations", "Dining Hall", "LOCATION", mapOf("Description" to "Long banquet room", "Connected to" to "Manor Foyer", "Visited" to "no"))
                add("Locations", "Secret Cellar", "LOCATION", mapOf("Description" to "Damp cellar below", "Connected to" to "Locked Study", "Visited" to "no"))

                add("NPCs", "Inspector Brandon", "NPC", mapOf("Role" to "Investigator", "Found at" to "Manor Foyer", "Attitude" to "friendly (+2)"))
                add("NPCs", "Lady Sandra", "NPC", mapOf("Role" to "Heiress", "Found at" to "Manor Foyer", "Attitude" to "wary (-2)"))
                add("NPCs", "Butler Reeve", "NPC", mapOf("Role" to "Head Butler", "Found at" to "Dining Hall", "Attitude" to "neutral (0)"))
                add("NPCs", "Lord Vane", "NPC", mapOf("Role" to "Victim", "Status" to "dead", "Found at" to "Locked Study"))

                add("Quests", "Solve Lord Vane's Murder", "QUEST", mapOf(
                    "Status" to "active",
                    "Goal" to "Uncover who killed Lord Vane in the Locked Study",
                    "Next" to "Question Lady Sandra and Inspector Brandon at Manor Foyer"
                ), pinned = true)

                add("DM Only: Story", "Clue Trail", "LORE", mapOf(
                    "DM only" to "[Broken Watch] Clue: Stopped at 9:15 PM | Found at: Locked Study | Route: search | Points to: ButlerAlibi\n" +
                        "[Torn Letter] Clue: Threatening note | Found at: Lady Sandra | Route: talk | Points to: Motive"
                ))

                add("Scene", "Current Scene", "SCENE", mapOf(
                    "Location" to "Manor Foyer",
                    "Present" to "Inspector Brandon, Lady Sandra and Player",
                    "Time" to "evening",
                    "Situation" to "Rain lashes the windows while the guests gather."
                ), pinned = true)
            }
            "old_openworld" -> {
                add("Locations", "Oakhaven Crossing", "LOCATION", mapOf("Description" to "Frontier market town", "Connected to" to "Old Barrow, Whispering Woods, River Mill", "Visited" to "yes"))
                add("Locations", "Old Barrow", "LOCATION", mapOf("Description" to "Ancient hilltop cairn", "Connected to" to "Oakhaven Crossing", "Visited" to "no"))
                add("Locations", "Whispering Woods", "LOCATION", mapOf("Description" to "Misty pine forest", "Connected to" to "Oakhaven Crossing", "Visited" to "no"))
                add("Locations", "River Mill", "LOCATION", mapOf("Description" to "Watermill by the ford", "Connected to" to "Oakhaven Crossing", "Visited" to "yes"))

                add("Factions", "Merchant Guild", "FACTION", mapOf("Goal" to "Keep trade routes open"))
                add("Factions", "Woodland Wardens", "FACTION", mapOf("Goal" to "Protect the old grove"))

                add("NPCs", "Warden Kael", "NPC", mapOf("Role" to "Ranger Scout", "Found at" to "Oakhaven Crossing", "Attitude" to "friendly (+3)", "Met" to "yes"))
                add("NPCs", "Miller Greta", "NPC", mapOf("Role" to "Mill Owner", "Found at" to "River Mill", "Attitude" to "neutral (0)", "Met" to "yes"))
                add("NPCs", "Hermit Orin", "NPC", mapOf("Role" to "Recluse", "Found at" to "Old Barrow", "Attitude" to "wary (-2)"))

                add("Quests", "Silence the Barrow Tremors", "QUEST", mapOf(
                    "Status" to "active",
                    "Goal" to "Investigate the tremors at Old Barrow",
                    "Next" to "Travel to Old Barrow"
                ), pinned = true)
                add("Quests", "Clear the Mill Sluice", "QUEST", mapOf(
                    "Status" to "offered",
                    "Goal" to "Help Miller Greta clear the jammed waterwheel",
                    "Next" to "Inspect the River Mill wheel"
                ))

                add("DM Only: Story", "World State", "LORE", mapOf(
                    "Threat" to "Restless barrow spirits",
                    "Clock" to "Stage 1: Faint tremors; Stage 2: Roads crack; Stage 3: Draugr march",
                    "Current stage" to "Stage 1: Faint tremors"
                ), pinned = true)

                add("Scene", "Current Scene", "SCENE", mapOf(
                    "Location" to "Oakhaven Crossing",
                    "Present" to "Warden Kael",
                    "Time" to "morning",
                    "Situation" to "Morning mist rises over the crossing."
                ), pinned = true)
            }
            "zombie_tower" -> {
                add("Locations", "Ground Lobby", "LOCATION", mapOf(
                    "Description" to "Shattered glass lobby with barricades",
                    "Connected to" to "Floor 2 Offices, Service Stairwell",
                    "Points of interest" to "Security desk leads to a keycard; Vending machine leads to nothing",
                    "Visited" to "yes"
                ))
                add("Locations", "Floor 2 Offices", "LOCATION", mapOf(
                    "Description" to "Overturned cubicles",
                    "Connected to" to "Ground Lobby, Mechanical Floor",
                    "Points of interest" to "Supply cabinet leads to medkit",
                    "Visited" to "no"
                ))
                add("Locations", "Service Stairwell", "LOCATION", mapOf(
                    "Description" to "Echoing concrete stairs",
                    "Connected to" to "Ground Lobby, Mechanical Floor",
                    "Points of interest" to "Fire hose cabinet leads to rope",
                    "Visited" to "no"
                ))
                add("Locations", "Mechanical Floor", "LOCATION", mapOf(
                    "Description" to "Generator room and lift winch",
                    "Connected to" to "Floor 2 Offices, Service Stairwell, Roof Helipad",
                    "Points of interest" to "Breaker panel leads to lift power",
                    "Visited" to "no"
                ))
                add("Locations", "Roof Helipad", "LOCATION", mapOf(
                    "Description" to "Wind-swept rooftop extraction pad",
                    "Connected to" to "Mechanical Floor",
                    "Points of interest" to "Signal flare crate leads to extraction",
                    "Visited" to "no"
                ))

                add("NPCs", "Mara Novak", "NPC", mapOf("Role" to "Paramedic", "Found at" to "Ground Lobby", "Attitude" to "friendly (+3)", "Met" to "yes"))
                add("NPCs", "Pavel Kolar", "NPC", mapOf("Role" to "Building Engineer", "Found at" to "Mechanical Floor", "Attitude" to "neutral (0)"))
                add("NPCs", "Sgt. Stone", "NPC", mapOf("Role" to "Pilot on Radio", "Found at" to "Roof Helipad", "Attitude" to "friendly (+2)"))

                add("Quests", "Reach the Roof Helipad", "QUEST", mapOf(
                    "Status" to "active",
                    "Goal" to "Climb Apex Tower to Roof Helipad before extraction",
                    "Steps" to "Meet Mara Novak at Ground Lobby; Restore power at Mechanical Floor; Reach Roof Helipad",
                    "Routes" to "Take the Service Stairwell; Cut through Floor 2 Offices",
                    "Reward" to "150 XP and 30 ration tokens",
                    "Deadline" to "12 turns",
                    "Next" to "Meet Mara Novak at Ground Lobby"
                ), pinned = true)

                add("DM Only: Story", "Escape State", "LORE", mapOf(
                    "Objective" to "Reach Roof Helipad",
                    "Location chain" to "Ground Lobby -> Floor 2 Offices -> Mechanical Floor -> Roof Helipad",
                    "Clock" to "Stage 1 (Turn 0): Breach; Stage 2 (Turn 3): First Wave [WAVE]; Stage 3 (Turn 6): Second Wave [WAVE]; Stage 4 (Turn 9): Roof Siege [WAVE]",
                    "Current stage" to "Stage 1 (Turn 0): Breach",
                    "Turn counter" to "0",
                    "Turns per stage" to "3",
                    "Wave enemy" to "Shambler x2"
                ), pinned = true)

                add("DM Only: Story", "Clue Trail", "LORE", mapOf(
                    "DM only" to "[Master Keycard] Clue: Opens the service stairwell door | Found at: Ground Lobby | Route: search | Points to: StairwellAccess\n" +
                        "[Winch Schematic] Clue: Shows how to bypass the lift lock | Found at: Pavel Kolar | Route: talk | Points to: StairwellAccess"
                ))

                add("Scene", "Current Scene", "SCENE", mapOf(
                    "Location" to "Ground Lobby",
                    "Present" to "Mara Novak",
                    "Time" to "08:00 AM",
                    "Situation" to "The army helicopter just radioed its ETA."
                ), pinned = true)
            }
        }
    }

    @Test
    fun testImportThreeCampaignsMirrorAndJournalWorldMapParity() = runBlocking {
        val kbDao = InMemoryKbEntryDao()
        val storyDao = InMemoryStoryDao()
        val campDao = InMemoryCampaignDao()
        val charDao = InMemoryCharacterDao()
        val repo = StoryRepository(storyDao, kbDao, campDao, charDao)

        for (campId in listOf("old_mystery", "old_openworld", "zombie_tower")) {
            seedCampaignNotes(kbDao, campId, campId)
            val kbId = DndConfig.campaignKbId(campId)
            val rawEntries = kbDao.getAllForKb(kbId)

            val noteMapBefore = WorldMap.buildLayout(rawEntries)
            val noteQuestsBefore = DndJournal.extractQuests(rawEntries)
            val notePeopleBefore = DndJournal.extractMetNpcs(rawEntries)
            val notePlacesBefore = DndJournal.extractPlaces(rawEntries)

            val importSummary = repo.ensureImported(campId)
            assertFalse("Import for $campId should not be in legacyMode", importSummary.legacyMode)
            assertTrue("Expected locations imported for $campId", importSummary.locations >= 4)
            assertTrue("Expected edges imported for $campId", importSummary.edges >= 3)
            assertTrue("Expected npcs imported for $campId", importSummary.npcs >= 3)
            assertTrue("Expected quests imported for $campId", importSummary.quests >= 1)

            // Verify notes were not deleted or rewritten during import
            val rawEntriesAfterImport = kbDao.getAllForKb(kbId)
            assertEquals("Importer must never delete notes", rawEntries.size, rawEntriesAfterImport.size)

            // Verify WorldMap & DndJournal parity
            val tableMap = repo.buildWorldMapLayout(campId)
            assertEquals("WorldMap node count parity for $campId", noteMapBefore.nodes.size, tableMap.nodes.size)
            assertEquals("WorldMap current node parity for $campId", noteMapBefore.currentNode?.name, tableMap.currentNode?.name)

            val tableQuests = repo.getJournalQuests(campId)
            assertEquals("Journal quests count parity for $campId", noteQuestsBefore.size, tableQuests.size)

            val tablePeople = repo.getJournalPeople(campId)
            assertEquals("Journal people count parity for $campId", notePeopleBefore.map { it.name }, tablePeople.map { it.name })

            val tablePlaces = repo.getJournalPlaces(campId)
            assertEquals("Journal visited places count parity for $campId", notePlacesBefore.size, tablePlaces.size)
        }

        // Verify Brandon & Sandra in old_mystery People were NOT split on "and"
        val mysteryPeople = repo.getJournalPeople("old_mystery").map { it.name }
        assertTrue("Inspector Brandon must appear intact", mysteryPeople.contains("Inspector Brandon"))
        assertTrue("Lady Sandra must appear intact", mysteryPeople.contains("Lady Sandra"))

        // Test Mirror (STORY_SYNC): update table state and confirm table wins over note on conflict
        val lobbyLocs = storyDao.getLocations("zombie_tower")
        val floor2 = lobbyLocs.first { it.name == "Floor 2 Offices" }
        storyDao.saveLocation(floor2.copy(visited = true, firstVisitedDay = 1))
        val mara = storyDao.getNpcs("zombie_tower").first { it.name == "Mara Novak" }
        storyDao.saveNpc(mara.copy(attitude = 5))

        val syncSummary = repo.syncMirror("zombie_tower")
        assertFalse(syncSummary.legacyMode)
        assertTrue("Expected tablesToNotesUpdated > 0", syncSummary.tablesToNotesUpdated > 0)

        println("=== PART 2 REPORT DATA ===")
        DndLogger.getMemoryLogs("STORY_IMPORT").forEach { println(it) }
        DndLogger.getMemoryLogs("STORY_SYNC").forEach { println(it) }
    }

    @Test
    fun testCorruptImportFailsWithCooldownAndNeverLegacyMode() = runBlocking {
        val kbDao = InMemoryKbEntryDao()
        val storyDao = InMemoryStoryDao()
        val campDao = InMemoryCampaignDao()
        val repo = StoryRepository(storyDao, kbDao, campDao, null)

        seedCampaignNotes(kbDao, "broken_camp", "old_mystery")
        // Save a corrupt buildState flag on the campaign to trigger importer error path
        campDao.save(
            CampaignEntity(
                id = "broken_camp",
                name = "Broken",
                premise = "Corrupt import test",
                createdAt = 1L,
                updatedAt = 1L,
                buildState = JSONObject().put("corrupt_story_import", true).toString()
            )
        )

        val summary = repo.ensureImported("broken_camp")
        assertFalse("A failed import must never persist legacyMode", summary.legacyMode)
        assertNotNull(summary.errorReason)

        // A failed import is cached with a cooldown instead of being retried every turn.
        val secondAttempt = repo.ensureImported("broken_camp")
        assertFalse(secondAttempt.legacyMode)
        assertTrue(
            "repeat import inside the cooldown is short-circuited",
            secondAttempt.errorReason?.contains("cooldown", ignoreCase = true) == true
        )

        // Verify readers still work without crash via note fallback in legacy mode
        val mapLayout = repo.buildWorldMapLayout("broken_camp")
        assertEquals(4, mapLayout.nodes.size)
        val quests = repo.getJournalQuests("broken_camp")
        assertEquals(1, quests.size)
        val people = repo.getJournalPeople("broken_camp")
        assertEquals(2, people.size)
    }

    @Test
    fun testDndJournalBugFixesBrandonSandraAndIsSecretValueEyes() {
        val split = DndJournal.splitPresentNpcs("Brandon, Sandra and Alexander & Cassandra; Miranda")
        assertEquals(
            listOf("Brandon", "Sandra", "Alexander", "Cassandra", "Miranda"),
            split
        )

        // "eyes" must NOT match "yes"
        assertFalse(DndJournal.isSecretValue("Blue eyes and calm demeanor"))
        assertFalse(DndJournal.isSecretValue("eyes"))
        assertFalse(DndJournal.isSecretValue("no"))
        assertTrue(DndJournal.isSecretValue("yes"))
        assertTrue(DndJournal.isSecretValue("true"))
        assertTrue(DndJournal.isSecretValue("secret"))
        assertTrue(DndJournal.isSecretValue("YES"))
    }
}
