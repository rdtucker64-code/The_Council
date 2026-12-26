package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.TurnEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InMemorySettlementDao : SettlementDao {
    private val map = LinkedHashMap<String, SettlementEntity>()
    private val flow = MutableStateFlow<List<SettlementEntity>>(emptyList())

    override suspend fun getAllForCampaign(campaignId: String): List<SettlementEntity> =
        map.values.filter { it.campaignId == campaignId }.sortedBy { it.name }

    override fun observeForCampaign(campaignId: String): Flow<List<SettlementEntity>> =
        flow.map { list -> list.filter { it.campaignId == campaignId }.sortedBy { it.name } }

    override suspend fun getById(id: String): SettlementEntity? = map[id]

    override suspend fun save(settlement: SettlementEntity) {
        map[settlement.id] = settlement
        flow.value = map.values.toList()
    }

    override suspend fun delete(id: String) {
        map.remove(id)
        flow.value = map.values.toList()
    }

    override suspend fun deleteForCampaign(campaignId: String) {
        val toRemove = map.values.filter { it.campaignId == campaignId }.map { it.id }
        toRemove.forEach { map.remove(it) }
        flow.value = map.values.toList()
    }
}

class Step3Slice1BindAndJournalTest {

    private data class TestEnv(
        val repo: StoryRepository,
        val storyDao: InMemoryStoryDao,
        val charDao: InMemoryCharacterDao,
        val settlementDao: InMemorySettlementDao
    )

    private fun newEnv(): TestEnv {
        val storyDao = InMemoryStoryDao()
        val charDao = InMemoryCharacterDao()
        val settlementDao = InMemorySettlementDao()
        val repo = StoryRepository(
            storyDao = storyDao,
            kbDao = InMemoryKbEntryDao(),
            campaignDao = InMemoryCampaignDao(),
            characterDao = charDao,
            relationDao = InMemoryRelationDao(),
            settlementDao = settlementDao
        )
        return TestEnv(repo, storyDao, charDao, settlementDao)
    }

    private val FORBIDDEN_META_REGEX = Regex(
        "\\b(episodes?|seasons?|arcs?|acts?|agendas?)\\b",
        RegexOption.IGNORE_CASE
    )

    @Test
    fun startEpisodeWithPreboundTownAndNpcsPreservesRealEntitiesAndSkipsDuplicateExteriorTown() = runBlocking {
        val env = newEnv()
        val cid = "s3_prebound_town"
        val dao = env.storyDao

        dao.saveState(
            StoryStateEntity(
                campaignId = cid,
                schemaVersion = 2,
                day = 4,
                minuteOfDay = 615,
                currentLocationId = "loc_oakhaven_square"
            )
        )

        // Real town square + harbor manor inside town + existing open-world edge
        dao.saveLocation(
            LocationEntity(
                id = "loc_oakhaven_square",
                campaignId = cid,
                rosterId = "L1",
                name = "Oakhaven Square",
                baseDescription = "Cobblestone market square by the docks.",
                visited = true,
                firstVisitedDay = 1
            )
        )
        dao.saveLocation(
            LocationEntity(
                id = "loc_harbor_manor",
                campaignId = cid,
                rosterId = "L2",
                name = "Harbor Manor",
                parentId = "loc_oakhaven_square",
                baseDescription = "Stone manor overlooking Oakhaven harbor.",
                visited = true,
                firstVisitedDay = 2
            )
        )
        dao.saveEdge(
            LocationEdgeEntity(
                id = "edge_square_manor",
                campaignId = cid,
                fromId = "loc_oakhaven_square",
                toId = "loc_harbor_manor",
                travelMinutes = 12,
                locked = false
            )
        )
        dao.saveEdge(
            LocationEdgeEntity(
                id = "edge_manor_square",
                campaignId = cid,
                fromId = "loc_harbor_manor",
                toId = "loc_oakhaven_square",
                travelMinutes = 12,
                locked = false
            )
        )

        // Real factions with non-default standing, influence, goals, and rivals
        dao.saveFaction(
            FactionEntity(
                id = "fac_watch",
                campaignId = cid,
                rosterId = "F1",
                name = "Oakhaven Watch",
                standing = 4,
                ideology = "Civic order",
                influence = "Strong",
                goals = "Secure the harbor district",
                rivals = "Dockside Syndicate"
            )
        )
        dao.saveFaction(
            FactionEntity(
                id = "fac_syndicate",
                campaignId = cid,
                rosterId = "F2",
                name = "Dockside Syndicate",
                standing = -2,
                ideology = "Smuggling profit",
                influence = "Moderate",
                goals = "Control the piers",
                rivals = "Oakhaven Watch"
            )
        )

        // Real recurring NPC with custom attitude, metState, bio, memory, and prior fact
        dao.saveNpc(
            NpcEntity(
                id = "npc_warden",
                campaignId = cid,
                rosterId = "N1",
                name = "Warden Helga",
                factionId = "fac_watch",
                homeLocationId = "loc_oakhaven_square",
                lastSeenLocationId = "loc_oakhaven_square",
                lastSeenDay = 4,
                metState = "MET",
                attitude = 5,
                status = "ALIVE",
                role = "Harbor Warden",
                personality = "Blunt veteran who trusts hard evidence.",
                motivation = "Keep smugglers out of the magistrate's hall."
            )
        )
        env.repo.updateStateFlags(cid, createIfMissing = true) { st, fl ->
            NestedFlagsCodec.setNpcMemory(
                fl,
                "npc_warden",
                NpcMemory(playerMemory = NpcPlayerMemory(knownPlayerRole = "Harbor Investigator"))
            )
            NestedFlagsCodec.setNpcGatedFacts(
                fl,
                "npc_warden",
                listOf(NpcFact(id = "prior_harbor_fact", text = "Smuggler skiffs dock after midnight."))
            )
            st
        }

        // Existing lead quest with a legacy deadlineDay that must be cleared on activation
        dao.saveQuest(
            QuestEntity(
                id = "q_harbor_lead",
                campaignId = cid,
                rosterId = "Q1",
                title = "Trouble at Harbor Manor",
                status = "OFFERED",
                giverNpcId = "npc_warden",
                targetLocationId = "loc_harbor_manor",
                rewardXp = 250,
                rewardGold = 60,
                deadlineDay = 9
            )
        )

        val prebound = PreboundSlots(
            locations = mapOf("hub_lounge" to "loc_harbor_manor"),
            factions = mapOf(
                "local_authority" to "fac_watch",
                "guest_circle" to "fac_syndicate"
            ),
            cast = mapOf("host_official" to "npc_warden"),
            existingQuestId = "q_harbor_lead"
        )

        val rt = EpisodeRunner.startEpisode(
            repo = env.repo,
            campaignId = cid,
            skeleton = BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON,
            prebound = prebound
        )

        // 1. Prebound location preserved & NO duplicate exterior town created
        assertEquals("loc_harbor_manor", rt.locationBindings["hub_lounge"])
        val allLocs = dao.getLocations(cid)
        assertTrue("Must not create duplicate episode_exterior_town", allLocs.none { EpisodeTownMap.isExteriorLocation(it) })
        assertNull(
            "Direct EpisodeTownMap call on bound location must also return null",
            EpisodeTownMap.ensureForClosedCircleEpisode(env.repo, cid, "loc_harbor_manor")
        )
        val manor = allLocs.first { it.id == "loc_harbor_manor" }
        assertEquals("Harbor Manor", manor.name)
        assertEquals("loc_oakhaven_square", manor.parentId)
        assertEquals(2, manor.firstVisitedDay)
        assertEquals(12, dao.getEdges(cid).first { it.id == "edge_square_manor" }.travelMinutes)

        // 2. Prebound factions preserved
        val watch = dao.getFactions(cid).first { it.id == "fac_watch" }
        assertEquals("Oakhaven Watch", watch.name)
        assertEquals(4, watch.standing)
        assertEquals("Strong", watch.influence)
        assertEquals("Secure the harbor district", watch.goals)
        assertEquals("Dockside Syndicate", watch.rivals)

        // 3. Prebound NPC preserved, moved into hub_lounge, memory & prior fact retained
        val warden = dao.getNpcs(cid).first { it.id == "npc_warden" }
        assertEquals("Warden Helga", warden.name)
        assertEquals(5, warden.attitude)
        assertEquals("MET", warden.metState)
        assertEquals("loc_oakhaven_square", warden.homeLocationId)
        assertEquals("loc_harbor_manor", warden.lastSeenLocationId)
        assertEquals("Blunt veteran who trusts hard evidence.", warden.personality)
        assertEquals("Keep smugglers out of the magistrate's hall.", warden.motivation)

        val flagsAfter = JSONObject(dao.getState(cid)!!.flags)
        assertEquals(
            "Harbor Investigator",
            NestedFlagsCodec.getNpcMemory(flagsAfter, "npc_warden").playerMemory.knownPlayerRole
        )
        val wardenFacts = NestedFlagsCodec.getNpcGatedFacts(flagsAfter, "npc_warden")
        assertTrue("Prior open-world fact must be preserved", wardenFacts.any { it.id == "prior_harbor_fact" })
        assertTrue("Episode host_official facts must be merged", wardenFacts.size >= 2)

        // Unbound NPCs must have unique names that do not collide with "Warden Helga"
        val allNpcs = dao.getNpcs(cid)
        assertEquals(4, allNpcs.size)
        assertEquals(4, allNpcs.map { it.name.lowercase() }.toSet().size)

        // 4. Existing quest reused with deadlineDay cleared to null
        assertEquals("q_harbor_lead", rt.questId)
        val activeQuest = dao.getQuests(cid).first { it.id == "q_harbor_lead" }
        assertEquals("ACTIVE", activeQuest.status)
        assertEquals("Trouble at Harbor Manor", activeQuest.title)
        assertNull("Episode quest deadlineDay must be null", activeQuest.deadlineDay)
        assertNull("Episode quest deadlineMinute must be null", activeQuest.deadlineMinute)
    }

    @Test
    fun twoEpisodesOfSameSkeletonInOneCampaignDoNotCollideOnEntityEdgeOrClueIds() = runBlocking {
        val env = newEnv()
        val cid = "s3_two_episodes"
        val dao = env.storyDao
        env.repo.saveCharacterSheet(cid, CharacterSheet(name = "Wanderer", gold = 20))

        // Run Episode 1: find 1 clue, then fail via wrong accusation (leaving 2 clues unfound on Episode 1)
        val rt1 = EpisodeRunner.startEpisode(env.repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON)
        val ep1Flipped = env.repo.markClueFound(cid, "clue_victim_room")
        assertNotNull(ep1Flipped)
        assertTrue(ep1Flipped!!.id in rt1.clueIds)

        val end1 = EpisodeRunner.dispatch(env.repo, cid, EpisodeEvent.PlayerAction("ACCUSE", targetSlot = "sharp_guest"))
        assertTrue(end1.episodeEnded)
        assertEquals(OutcomeTier.FAIL, end1.resolvedOutcome)

        // Start Episode 2 of the exact same skeleton in the same campaign (same default seed!)
        val rt2 = EpisodeRunner.startEpisode(env.repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON)
        assertNotEquals(rt1.episodeId, rt2.episodeId)
        assertNotEquals(rt1.questId, rt2.questId)
        assertTrue(rt1.locationBindings.values.intersect(rt2.locationBindings.values.toSet()).isEmpty())
        assertTrue(rt1.castBindings.values.intersect(rt2.castBindings.values.toSet()).isEmpty())
        assertTrue(rt1.clueIds.intersect(rt2.clueIds.toSet()).isEmpty())

        // All 8 generated NPCs across both episodes must exist and have distinct names
        val npcs = dao.getNpcs(cid)
        assertEquals(8, npcs.size)
        assertEquals(8, npcs.map { it.name.lowercase() }.toSet().size)

        // Episode 2 must start with clues_found == 0 (Episode 1's found clue must not bleed over)
        val countersStart2 = WorldClockEngine.getWorldCounters(JSONObject(dao.getState(cid)!!.flags))
        assertEquals(0, countersStart2.first { it.key == "clues_found" }.value)

        // Finding clue_motive_record during Episode 2 must flip Episode 2's clue (not Episode 1's unfound row)
        val ep2Flipped = env.repo.markClueFound(cid, "clue_motive_record")
        assertNotNull(ep2Flipped)
        assertTrue("Must flip Episode 2's clue entity", ep2Flipped!!.id in rt2.clueIds)
        assertFalse("Must not flip Episode 1's leftover clue entity", dao.getClues(cid).first { it.id in rt1.clueIds && it.rosterId == "clue_motive_record" }.found)

        val countersAfter = WorldClockEngine.getWorldCounters(JSONObject(dao.getState(cid)!!.flags))
        assertEquals(1, countersAfter.first { it.key == "clues_found" }.value)
    }

    @Test
    fun closedCircleLeadRequiresOneLineConfirmationAndDoesNotAutoStartOnArrival() = runBlocking {
        val env = newEnv()
        val cid = "s3_closed_circle_confirm"
        val dao = env.storyDao
        val sheet = CharacterSheet(name = "Explorer", gold = 15)
        env.repo.saveCharacterSheet(cid, sheet)

        dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 540, currentLocationId = "loc_road"))
        dao.saveLocation(LocationEntity(id = "loc_road", campaignId = cid, rosterId = "L1", name = "King's Road", visited = true))
        dao.saveLocation(LocationEntity(id = "loc_inn", campaignId = cid, rosterId = "L2", name = "Crossroads Inn", visited = false))
        dao.saveEdge(LocationEdgeEntity(id = "e1", campaignId = cid, fromId = "loc_road", toId = "loc_inn", travelMinutes = 10))

        // Arrival alone never auto-starts an episode
        env.repo.movePlayerTo(cid, "loc_inn")
        val afterArrivalFlags = JSONObject(dao.getState(cid)!!.flags)
        assertNull(NestedFlagsCodec.getActiveEpisode(afterArrivalFlags))
        assertNull(NestedFlagsCodec.getPendingEpisodeStart(afterArrivalFlags))

        // Requesting start of a CLOSED_CIRCLE lead stages PendingEpisodeStart without starting
        val prebound = PreboundSlots(locations = mapOf("hub_lounge" to "loc_inn"))
        val req1 = EpisodeRunner.requestEpisodeStartOrConfirm(
            repo = env.repo,
            campaignId = cid,
            skeleton = BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON,
            prebound = prebound,
            locationId = "loc_inn"
        )
        assertTrue(req1.awaitingConfirmation)
        assertNull(req1.startedRuntime)
        assertFalse("Confirmation line must contain zero meta words", FORBIDDEN_META_REGEX.containsMatchIn(req1.confirmationPrompt))
        assertFalse("Confirmation line must be single-line", req1.confirmationPrompt.contains('\n'))

        val engine = TurnEngine(env.repo)
        var llmCalls = 0

        // Declining ("no") clears pending state and does not start the episode
        val declineTurn = engine.executeTurn(cid, "no", sheet = sheet) { _, _ ->
            llmCalls++
            "unexpected"
        }
        assertEquals(0, llmCalls)
        assertTrue(declineTurn.narrationText.length >= 10)
        val afterDeclineFlags = JSONObject(dao.getState(cid)!!.flags)
        assertNull(NestedFlagsCodec.getPendingEpisodeStart(afterDeclineFlags))
        assertNull(NestedFlagsCodec.getActiveEpisode(afterDeclineFlags))

        // Re-request and confirm ("yes") -> starts episode bound to Crossroads Inn with 0 LLM calls
        EpisodeRunner.requestEpisodeStartOrConfirm(
            repo = env.repo,
            campaignId = cid,
            skeleton = BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON,
            prebound = prebound,
            locationId = "loc_inn"
        )
        val confirmTurn = engine.executeTurn(cid, "yes", sheet = sheet) { _, _ ->
            llmCalls++
            "unexpected"
        }
        assertEquals(0, llmCalls)
        assertTrue(confirmTurn.narrationText.length >= 10)
        val afterConfirmFlags = JSONObject(dao.getState(cid)!!.flags)
        assertNull(NestedFlagsCodec.getPendingEpisodeStart(afterConfirmFlags))
        val activeEp = NestedFlagsCodec.getActiveEpisode(afterConfirmFlags)
        assertNotNull(activeEp)
        assertEquals("loc_inn", activeEp!!.locationBindings["hub_lounge"])
    }

    @Test
    fun fourTierFactionInfluenceParsesUnknownToModerateAndMatchesExistingShifts() = runBlocking {
        assertEquals(FactionInfluenceTier.MODERATE, FactionInfluenceTier.parse(null))
        assertEquals(FactionInfluenceTier.MODERATE, FactionInfluenceTier.parse(""))
        assertEquals(FactionInfluenceTier.MODERATE, FactionInfluenceTier.parse("UnknownCustomValue"))
        assertEquals(FactionInfluenceTier.WEAK, FactionInfluenceTier.parse("weak"))
        assertEquals(FactionInfluenceTier.STRONG, FactionInfluenceTier.parse("STRONG"))
        assertEquals(FactionInfluenceTier.DOMINANT, FactionInfluenceTier.parse("Dominant"))

        // Preserve NestedArcEngineFixtureTest expectation: Moderate - 1 == Weak
        assertEquals("Weak", FactionInfluenceTier.shift("Moderate", -1))
        assertEquals("Weak", FactionInfluenceTier.shift("Weak", -1))
        assertEquals("Strong", FactionInfluenceTier.shift("Weak", 2))
        assertEquals("Dominant", FactionInfluenceTier.shift("Strong", 5))
        assertEquals("Moderate", FactionInfluenceTier.shift("unknown", 0))

        // Normalized settlement name-match fallback in StoryRepository.updateSettlementControl
        val env = newEnv()
        val cid = "s3_settlement_norm"
        env.settlementDao.save(
            SettlementEntity(
                id = "set_oakhaven",
                campaignId = cid,
                name = "Oakhaven",
                type = "Town",
                region = "Coast",
                controllingFaction = "Oakhaven Watch",
                description = "Harbor town"
            )
        )
        env.repo.updateSettlementControl(cid, "The Town of Oakhaven", "Dockside Syndicate")
        assertEquals("Dockside Syndicate", env.settlementDao.getById("set_oakhaven")!!.controllingFaction)
    }

    @Test
    fun applyWorldMutationCapsWorldFactsAtFortyWhileKeepingLatestChronicle() = runBlocking {
        val env = newEnv()
        val cid = "s3_world_facts_cap"
        env.storyDao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 2, minuteOfDay = 600))

        for (i in 1..48) {
            NestedArcEngine.applyWorldMutation(
                repo = env.repo,
                campaignId = cid,
                questId = "q_any",
                mutation = WorldMutationSpec(worldFactText = "Harbor chronicle entry #$i")
            )
        }

        val flagsObj = JSONObject(env.storyDao.getState(cid)!!.flags)
        val storedFacts = NestedFlagsCodec.getWorldFacts(flagsObj)
        assertEquals(40, storedFacts.size)
        assertTrue("Oldest entries 1..8 must be evicted from flags JSON", storedFacts.none { it.endsWith("#1") || it.endsWith("#8") })
        assertTrue("Entry #9 must be the oldest retained in flags", storedFacts.first().endsWith("#9"))
        assertTrue("Latest entry #48 must be retained", storedFacts.last().endsWith("#48"))

        val allEventRows = env.storyDao.getEvents(cid).filter { it.type == "WORLD_FACT" }
        assertEquals("Full SQLite story_event chronicle must retain all 48 entries", 48, allEventRows.size)
    }

    @Test
    fun journalNotesAndPlacesShowFullClueTextAndVisitedLocationsWithoutDeadlinesOrMetaTerms() = runBlocking {
        val env = newEnv()
        val cid = "s3_journal_notes"
        val dao = env.storyDao

        dao.saveState(
            StoryStateEntity(
                campaignId = cid,
                schemaVersion = 2,
                day = 3,
                minuteOfDay = 720,
                currentLocationId = "loc_mill"
            )
        )
        env.settlementDao.save(
            SettlementEntity(
                id = "set_millbrook",
                campaignId = cid,
                name = "Millbrook",
                type = "Village",
                region = "River Valley",
                controllingFaction = "River Wardens",
                description = "Quiet farming village."
            )
        )

        dao.saveLocation(
            LocationEntity(
                id = "loc_mill",
                campaignId = cid,
                rosterId = "L1",
                name = "Village of Millbrook",
                baseDescription = "Timber cottages clustered around an old watermill.",
                visited = true,
                firstVisitedDay = 1
            )
        )
        dao.saveLocation(
            LocationEntity(
                id = "loc_hidden_cave",
                campaignId = cid,
                rosterId = "L2",
                name = "Unvisited Hollow",
                baseDescription = "A dark limestone cave.",
                visited = false
            )
        )
        dao.saveLocation(
            LocationEntity(
                id = "loc_ep_town",
                campaignId = cid,
                rosterId = EpisodeTownMap.LOCATION_ROSTER_ID,
                name = EpisodeTownMap.LOCATION_NAME,
                layoutType = EpisodeTownMap.LAYOUT_TYPE,
                visited = true
            )
        )

        dao.saveNpc(
            NpcEntity(
                id = "npc_miller",
                campaignId = cid,
                rosterId = "N1",
                name = "Bram Miller",
                homeLocationId = "loc_mill",
                lastSeenLocationId = "loc_mill",
                metState = "MET",
                attitude = 2,
                status = "ALIVE",
                role = "Grain Miller"
            )
        )
        dao.saveLocationEvent(
            LocationEventEntity(
                id = "ev_1",
                campaignId = cid,
                locationId = "loc_mill",
                day = 3,
                minute = 700,
                text = "Found bootprints near the sluice gate."
            )
        )

        // Active lead with deadlineDay + beat route metadata + attached found clue
        dao.saveQuest(
            QuestEntity(
                id = "q_lead",
                campaignId = cid,
                rosterId = "Q1",
                title = "Missing Grain Shipment",
                status = "ACTIVE",
                giverNpcId = "npc_miller",
                targetLocationId = "loc_mill",
                deadlineDay = 5
            )
        )
        dao.saveQuestStep(
            QuestStepEntity(
                id = "q_lead_s1",
                campaignId = cid,
                questId = "q_lead",
                rosterId = "S1",
                idx = 0,
                text = "Search the mill wheelhouse for tracks.",
                status = "ACTIVE",
                routes = BeatMetaSpec(beatType = ArcBeatType.INVESTIGATE).toJsonString()
            )
        )
        dao.saveClue(
            ClueEntity(
                id = "c_attached",
                campaignId = cid,
                rosterId = "C1",
                questId = "q_lead",
                title = "Broken Padlock",
                text = "Filed cleanly through with a brass-toothed saw.",
                locationId = "loc_mill",
                status = "FOUND",
                foundDay = 3
            )
        )
        dao.saveClue(
            ClueEntity(
                id = "c_unattached",
                campaignId = cid,
                rosterId = "C2",
                questId = null,
                title = "Smuggler Signet",
                text = "A copper ring stamped with a heron crest.",
                locationId = "loc_mill",
                status = "FOUND",
                foundDay = 3
            )
        )

        // Rumored hook with deadlineDay (must NOT render Urgent/Developing rumor tag or meta terms)
        dao.saveQuest(
            QuestEntity(
                id = "q_rumor",
                campaignId = cid,
                rosterId = "Q2",
                title = "Trouble on the North Ford",
                status = "OFFERED",
                deadlineDay = 4
            )
        )
        env.repo.updateStateFlags(cid, createIfMissing = false) { st, fl ->
            NestedFlagsCodec.putArcMeta(
                fl,
                ArcMetaSpec(
                    questId = "q_rumor",
                    arcTier = "SHORT_ARC",
                    discoveryState = ArcDiscoveryState.RUMORED,
                    rumorText = "Wagons have gone missing along the north river crossing.",
                    deadlineDay = 4
                )
            )
            NestedFlagsCodec.addWorldFact(fl, "[Day 2] River Wardens doubled patrols at the bridge.")
            st
        }

        val quests = env.repo.getJournalQuests(cid)
        val unattached = env.repo.getJournalUnattachedFoundClues(cid)
        val rumors = env.repo.getJournalWorldChangesAndRumors(cid)
        val places = env.repo.getJournalVisitedPlaces(cid)

        // 1. Lead shows full attached clue text, zero deadline countdown, zero beat chips, zero evidence counters
        val lead = quests.first { it.rawQuestId == "q_lead" }
        assertEquals("", lead.deadlineSummary)
        assertEquals("", lead.currentBeatType)
        assertEquals("", lead.entryOrComplicationBadge)
        assertEquals("", lead.liveRuleSummary)
        assertEquals(listOf("Broken Padlock: Filed cleanly through with a brass-toothed saw."), lead.clues)

        // 2. Unattached clue appears in getJournalUnattachedFoundClues with full text and location name
        assertEquals(1, unattached.size)
        assertEquals("Smuggler Signet", unattached.first().title)
        assertEquals("A copper ring stamped with a heron crest.", unattached.first().text)
        assertEquals("Village of Millbrook", unattached.first().locationName)

        // 3. Rumors have no "(Urgent rumor)" or "(Developing rumor)" countdown suffix
        assertTrue(rumors.any { it.title == "Trouble on the North Ford" })
        assertTrue(rumors.none { it.title.contains("Urgent rumor", ignoreCase = true) || it.title.contains("Developing rumor", ignoreCase = true) })

        // 4. Visited places include Village of Millbrook (with normalized controllingFaction, met NPC, and note) and exclude unvisited & synthetic exterior town
        assertEquals(1, places.size)
        val millPlace = places.first()
        assertEquals("Village of Millbrook", millPlace.name)
        assertEquals("River Wardens", millPlace.controllingFaction)
        assertEquals(listOf("Bram Miller"), millPlace.peopleLastSeen)
        assertTrue(millPlace.recentNotes.any { it.contains("sluice gate") })

        // 5. Zero forbidden meta words anywhere across all player-facing journal outputs
        val allJournalStrings = buildList {
            quests.forEach { q ->
                add(q.title); add(q.goal); add(q.nextStep); add(q.deadlineSummary)
                addAll(q.clues); q.steps.forEach { add(it.text) }
            }
            unattached.forEach { add(it.title); add(it.text); add(it.locationName) }
            rumors.forEach { add(it.title); add(it.detail) }
            places.forEach { add(it.name); add(it.description); addAll(it.recentNotes) }
        }.joinToString("\n")
        assertFalse("Journal output leaked forbidden meta term:\n$allJournalStrings", FORBIDDEN_META_REGEX.containsMatchIn(allJournalStrings))
    }
}
