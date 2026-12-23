package com.dmgallery.campfire

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Step3Slice3NpcGossipTest {

    private fun newRepo(): Pair<StoryRepository, InMemoryStoryDao> {
        val storyDao = InMemoryStoryDao()
        val repo = StoryRepository(
            storyDao = storyDao,
            kbDao = InMemoryKbEntryDao(),
            campaignDao = InMemoryCampaignDao(),
            characterDao = InMemoryCharacterDao(),
            relationDao = InMemoryRelationDao(),
            settlementDao = InMemorySettlementDao()
        )
        return repo to storyDao
    }

    @Test
    fun publicConversationFactRevealIsOverheardByAwakeBystanderInSameRoom() = runBlocking {
        val (repo, dao) = newRepo()
        val cid = "s33_public_overhear"
        val sheet = CharacterSheet(name = "Rowan")
        repo.saveCharacterSheet(cid, sheet)

        dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 720, currentLocationId = "loc_tavern"))
        dao.saveLocation(LocationEntity(id = "loc_tavern", campaignId = cid, rosterId = "L1", name = "Harbor Tavern", visited = true))
        dao.saveLocation(LocationEntity(id = "loc_square", campaignId = cid, rosterId = "L2", name = "Market Square", visited = true))

        dao.saveNpc(NpcEntity(id = "npc_speaker", campaignId = cid, rosterId = "N1", name = "Corin", homeLocationId = "loc_tavern", lastSeenLocationId = "loc_tavern", metState = "MET", attitude = 2, status = "ALIVE", role = "Clerk"))
        dao.saveNpc(NpcEntity(id = "npc_bystander", campaignId = cid, rosterId = "N2", name = "Mina", homeLocationId = "loc_tavern", lastSeenLocationId = "loc_tavern", metState = "MET", attitude = 0, status = "ALIVE", role = "Patron"))
        dao.saveNpc(NpcEntity(id = "npc_distant", campaignId = cid, rosterId = "N3", name = "Bram", homeLocationId = "loc_square", lastSeenLocationId = "loc_square", metState = "MET", attitude = 0, status = "ALIVE", role = "Guard"))

        repo.updateStateFlags(cid, createIfMissing = false) { st, fl ->
            NestedFlagsCodec.setNpcGatedFacts(
                fl,
                "npc_speaker",
                listOf(
                    NpcFact(
                        id = "f_ledger",
                        text = "The customs ledger was doctored by the pier master.",
                        revealCondition = FactRevealCondition(minAttitude = 0, topicKeywords = listOf("ledger", "customs"))
                    )
                )
            )
            st
        }

        NpcConversationEngine.enterConversation(repo, cid, "npc_speaker", sheet = sheet)
        NpcConversationEngine.handleConversationTurn(
            repo = repo,
            campaignId = cid,
            playerInput = "Tell me about the customs ledger.",
            sheet = sheet,
            llmGenerate = { _, _ -> "Keep your voice down — the customs ledger was doctored by the pier master." }
        )

        val flags = JSONObject(dao.getState(cid)!!.flags)
        val secrets = NpcGossipEngine.getWorldSecrets(flags)
        assertEquals("One public fact reveal should be overheard", 1, secrets.size)
        val sec = secrets.first()
        assertEquals(SecretKind.FACT_REVEALED, sec.kind)
        assertTrue("Awake bystander in the same room must overhear", "npc_bystander" in sec.knownByNpcIds)
        assertFalse("Distant NPC in another location must not overhear", "npc_distant" in sec.knownByNpcIds)
    }

    @Test
    fun privateOneOnOneConversationProducesZeroOverheardSecrets() = runBlocking {
        val (repo, dao) = newRepo()
        val cid = "s33_private_talk"
        val sheet = CharacterSheet(name = "Rowan")
        repo.saveCharacterSheet(cid, sheet)

        dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 720, currentLocationId = "loc_study"))
        dao.saveLocation(LocationEntity(id = "loc_study", campaignId = cid, rosterId = "L1", name = "Private Study", visited = true))
        dao.saveLocation(LocationEntity(id = "loc_square", campaignId = cid, rosterId = "L2", name = "Market Square", visited = true))

        dao.saveNpc(NpcEntity(id = "npc_speaker", campaignId = cid, rosterId = "N1", name = "Corin", homeLocationId = "loc_study", lastSeenLocationId = "loc_study", metState = "MET", attitude = 2, status = "ALIVE", role = "Clerk"))
        dao.saveNpc(NpcEntity(id = "npc_distant", campaignId = cid, rosterId = "N2", name = "Bram", homeLocationId = "loc_square", lastSeenLocationId = "loc_square", metState = "MET", attitude = 0, status = "ALIVE", role = "Guard"))

        repo.updateStateFlags(cid, createIfMissing = false) { st, fl ->
            NestedFlagsCodec.setNpcGatedFacts(
                fl,
                "npc_speaker",
                listOf(
                    NpcFact(
                        id = "f_ledger",
                        text = "The customs ledger was doctored by the pier master.",
                        revealCondition = FactRevealCondition(minAttitude = 0, topicKeywords = listOf("ledger", "customs"))
                    )
                )
            )
            st
        }

        NpcConversationEngine.enterConversation(repo, cid, "npc_speaker", sheet = sheet)
        NpcConversationEngine.handleConversationTurn(
            repo = repo,
            campaignId = cid,
            playerInput = "Tell me about the customs ledger.",
            sheet = sheet,
            llmGenerate = { _, _ -> "The customs ledger was doctored by the pier master." }
        )

        val flags = JSONObject(dao.getState(cid)!!.flags)
        assertTrue(
            "Private 1-on-1 conversation with no bystanders must produce 0 overheard secrets",
            NpcGossipEngine.getWorldSecrets(flags).isEmpty()
        )
    }

    @Test
    fun gossipPropagatesBetweenCoLocatedNpcsInsideClosedCircleWithZeroLlmCalls() = runBlocking {
        val (repo, dao) = newRepo()
        val cid = "s33_closed_circle_gossip"
        val rt = EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON)

        val startFlags = JSONObject(dao.getState(cid)!!.flags)
        assertTrue("Episode must be active CLOSED_CIRCLE", EpisodeRunner.isClosedCircleActive(startFlags))

        val hostId = rt.castBindings.getValue("host_official")
        val insiderId = rt.castBindings.getValue("insider")
        val sharpId = rt.castBindings.getValue("sharp_guest")
        val staffId = rt.castBindings.getValue("staff_member")
        val hubId = rt.locationBindings.getValue("hub_lounge")

        // Seed a secret initially known ONLY by host_official in hub_lounge
        val seeded = NpcGossipEngine.recordRoomEvent(
            repo = repo,
            campaignId = cid,
            locationId = hubId,
            kind = SecretKind.CLUE_DISCUSSED,
            summary = "Someone spotted torn pages behind the parlor desk.",
            excludeNpcIds = setOf(hostId, insiderId, sharpId),
            extraInitialKnowers = setOf(hostId)
        )
        assertNotNull(seeded)
        assertEquals(setOf(hostId), seeded!!.knownByNpcIds)

        // Advance time by 15 minutes inside the closed circle (0 LLM calls)
        repo.advanceTime(cid, "wait", minutesOverride = 15, allowInterruptions = false)

        val afterFlags = JSONObject(dao.getState(cid)!!.flags)
        val updatedSecret = NpcGossipEngine.getWorldSecrets(afterFlags).first { it.id == seeded.id }
        assertTrue("Co-located insider in hub_lounge must learn the secret", insiderId in updatedSecret.knownByNpcIds)
        assertTrue("Co-located sharp_guest in hub_lounge must learn the secret", sharpId in updatedSecret.knownByNpcIds)
        assertFalse("staff_member in service_area must not learn hub_lounge gossip", staffId in updatedSecret.knownByNpcIds)
    }

    @Test
    fun detainedNpcOverhearsInHoldingRoomAndSharesWithRoommatesWithoutRoaming() = runBlocking {
        val (repo, dao) = newRepo()
        val cid = "s33_detained_gossip"

        dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 600, currentLocationId = "loc_holding"))
        dao.saveLocation(LocationEntity(id = "loc_holding", campaignId = cid, rosterId = "L1", name = "Watch Holding Cell", visited = true))
        dao.saveLocation(LocationEntity(id = "loc_square", campaignId = cid, rosterId = "L2", name = "Town Square", visited = true))

        dao.saveNpc(NpcEntity(id = "npc_detained", campaignId = cid, rosterId = "N1", name = "Tarin", homeLocationId = "loc_holding", lastSeenLocationId = "loc_holding", metState = "MET", status = "DETAINED", role = "Suspect"))
        dao.saveNpc(NpcEntity(id = "npc_cellmate", campaignId = cid, rosterId = "N2", name = "Oren", homeLocationId = "loc_holding", lastSeenLocationId = "loc_holding", metState = "MET", status = "ALIVE", role = "Watchman"))
        dao.saveNpc(NpcEntity(id = "npc_outsider", campaignId = cid, rosterId = "N3", name = "Sera", homeLocationId = "loc_square", lastSeenLocationId = "loc_square", metState = "MET", status = "ALIVE", role = "Merchant"))

        // Event occurs in loc_holding while npc_cellmate is excluded -> npc_detained overhears it
        val sec = NpcGossipEngine.recordRoomEvent(
            repo = repo,
            campaignId = cid,
            locationId = "loc_holding",
            kind = SecretKind.FORMAL_ARREST,
            summary = "The harbor magistrate ordered a midnight search of Pier Four.",
            excludeNpcIds = setOf("npc_cellmate")
        )
        assertNotNull(sec)
        assertEquals(setOf("npc_detained"), sec!!.knownByNpcIds)

        // Advance time -> detained NPC shares with roommate in loc_holding without leaving loc_holding
        repo.advanceTime(cid, "wait", minutesOverride = 20, allowInterruptions = false)

        val flags = JSONObject(dao.getState(cid)!!.flags)
        val updated = NpcGossipEngine.getWorldSecrets(flags).first { it.id == sec.id }
        assertTrue("Roommate in holding cell must learn gossip from detained NPC", "npc_cellmate" in updated.knownByNpcIds)
        assertFalse("Outsider in town square must not learn holding-cell gossip", "npc_outsider" in updated.knownByNpcIds)
        assertEquals(
            "DETAINED NPC must remain in holding room without roaming",
            "loc_holding",
            dao.getNpcs(cid).first { it.id == "npc_detained" }.lastSeenLocationId
        )
    }

    @Test
    fun npcCardIncludesLearnedGossipFactOnlyForNpcsWhoKnowIt() = runBlocking {
        val (repo, dao) = newRepo()
        val cid = "s33_card_gossip"

        dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 720, currentLocationId = "loc_hall"))
        dao.saveLocation(LocationEntity(id = "loc_hall", campaignId = cid, rosterId = "L1", name = "Guild Hall", visited = true))
        val knower = NpcEntity(id = "npc_knower", campaignId = cid, rosterId = "N1", name = "Dara", homeLocationId = "loc_hall", lastSeenLocationId = "loc_hall", metState = "MET", status = "ALIVE", role = "Scribe")
        val stranger = NpcEntity(id = "npc_stranger", campaignId = cid, rosterId = "N2", name = "Kel", homeLocationId = "loc_hall", lastSeenLocationId = "loc_hall", metState = "MET", status = "ALIVE", role = "Porter")
        dao.saveNpc(knower)
        dao.saveNpc(stranger)

        NpcGossipEngine.recordRoomEvent(
            repo = repo,
            campaignId = cid,
            locationId = "loc_hall",
            kind = SecretKind.WITNESSED_COMBAT,
            summary = "The traveler defeated two masked thugs near the grain barge.",
            excludeNpcIds = setOf("npc_stranger")
        )

        val knowerCard = NpcConversationEngine.buildNpcCard(repo, cid, knower, "loc_hall", emptyList())
        val strangerCard = NpcConversationEngine.buildNpcCard(repo, cid, stranger, "loc_hall", emptyList())

        assertTrue(
            "NPC who knows the secret must have it on their conversation card",
            knowerCard.knows.any { it.text.contains("grain barge") }
        )
        assertFalse(
            "NPC who does not know the secret must NOT have it on their conversation card",
            strangerCard.knows.any { it.text.contains("grain barge") }
        )
    }
}
