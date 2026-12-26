package com.dmgallery.campfire

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 1 (DND_STATE_CONSOLIDATION_SPEC) verification tests:
 * 1. Concurrent flag updates through StoryRepository.updateStateFlags do not clobber each other.
 * 2. Nested withStateLock / updateStateFlags calls on the same campaign do not deadlock.
 * 3. Save/reload round-trip preserves quest, faction, season, active episode, and character sheet state.
 * 4. Standalone spatial combat starts cleanly without walkable room-map state.
 */
class Phase1SingleDoorTest {

    @Test
    fun concurrentFlagUpdates_doNotClobberDisjointKeys() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val charDao = InMemoryCharacterDao()
        val repo = StoryRepository(
            storyDao = storyDao,
            kbDao = kbDao,
            characterDao = charDao
        )
        val cid = "phase1_concurrent"
        repo.saveStateLocked(cid, StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 480))

        val workerCount = 24
        (1..workerCount).map { idx ->
            async(Dispatchers.Default) {
                repo.updateStateFlags(cid) { st, flags ->
                    flags.put("worker_key_$idx", "value_$idx")
                    st
                }
            }
        }.awaitAll()

        val finalState = repo.getState(cid)
        assertNotNull(finalState)
        val finalFlags = JSONObject(finalState!!.flags)
        for (idx in 1..workerCount) {
            assertEquals(
                "Missing or overwritten key worker_key_$idx",
                "value_$idx",
                finalFlags.optString("worker_key_$idx")
            )
        }
    }

    @Test
    fun nestedWithStateLockAndUpdateStateFlags_doesNotDeadlock() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val repo = StoryRepository(storyDao = storyDao, kbDao = kbDao)
        val cid = "phase1_reentrant"
        repo.saveStateLocked(cid, StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 540))

        val result = withTimeout(2_000L) {
            repo.runAtomicTransaction(cid) {
                repo.withStateLock(cid) {
                    repo.updateStateFlags(cid) { st, flags ->
                        flags.put("outer", true)
                        st
                    }
                    repo.updateStateFlags(cid) { st, flags ->
                        flags.put("inner", 42)
                        st.copy(day = 2)
                    }
                }
                "ok"
            }
        }

        assertEquals("ok", result)
        val reloaded = repo.getState(cid)
        assertNotNull(reloaded)
        assertEquals(2, reloaded!!.day)
        val flags = JSONObject(reloaded.flags)
        assertTrue(flags.optBoolean("outer", false))
        assertEquals(42, flags.optInt("inner", -1))
    }

    @Test
    fun saveAndReloadRoundTrip_preservesQuestFactionSeasonEpisodeAndSheet() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val charDao = InMemoryCharacterDao()
        val cid = "phase1_roundtrip"

        val writerRepo = StoryRepository(
            storyDao = storyDao,
            kbDao = kbDao,
            characterDao = charDao
        )

        val initialSheet = CharacterSheet(
            name = "Tamsin",
            race = "Human",
            cls = "Rogue",
            level = 3,
            hp = 21,
            hpMax = 24,
            ac = 15,
            gold = 77,
            xp = 950
        )
        val loc = LocationEntity(
            id = "${cid}_loc_1",
            campaignId = cid,
            rosterId = "P1",
            name = "Crossroads Keep",
            region = "Borderlands",
            visited = true
        )
        val faction = FactionEntity(
            id = "${cid}_fac_1",
            campaignId = cid,
            rosterId = "F1",
            name = "Watch Guild",
            standing = 3,
            influence = "Strong",
            goals = "Hold the bridge"
        )
        val npc = NpcEntity(
            id = "${cid}_npc_1",
            campaignId = cid,
            rosterId = "N1",
            name = "Sera Cole",
            homeLocationId = loc.id,
            lastSeenLocationId = loc.id,
            factionId = faction.id,
            attitude = 2
        )
        val quest = QuestEntity(
            id = "${cid}_q_1",
            campaignId = cid,
            rosterId = "Q1",
            title = "Guard the Crossing",
            status = "ACTIVE",
            rewardXp = 250,
            rewardGold = 40
        )
        val step = QuestStepEntity(
            id = "${cid}_q_1_s0",
            questId = quest.id,
            campaignId = cid,
            rosterId = "Q1_S0",
            idx = 0,
            text = "Speak with the watch captain",
            status = "ACTIVE"
        )

        val flags = JSONObject()
        val season = FactionSeasonState(
            seasonId = "season_watch_1",
            factionId = faction.id,
            agendaKind = FactionAgendaKind.PURGE_THREAT,
            targetSettlementName = "Crossroads Keep",
            targetEpisodes = 3,
            currentStepIndex = 1,
            status = SeasonStatus.ACTIVE,
            leadQuestId = quest.id,
            leadDeadlineDay = 5
        )
        NestedFlagsCodec.setFactionSeasons(flags, listOf(season))
        val episode = EpisodeRuntimeState(
            episodeId = "ep_roundtrip_1",
            skeletonId = "clear_site_generic",
            stage = "investigate",
            isolationMode = EpisodeIsolationMode.OPEN_WORLD,
            questId = quest.id,
            castBindings = mapOf("lead" to npc.id),
            locationBindings = mapOf("hub" to loc.id),
            factionBindings = mapOf("patron" to faction.id)
        )
        NestedFlagsCodec.setActiveEpisode(flags, episode)

        writerRepo.createCampaignWorld(
            campaignId = cid,
            initialState = StoryStateEntity(
                campaignId = cid,
                schemaVersion = 2,
                day = 3,
                minuteOfDay = 915,
                currentLocationId = loc.id,
                flags = flags.toString()
            ),
            sheet = initialSheet,
            locations = listOf(loc),
            factions = listOf(faction),
            npcs = listOf(npc)
        )
        writerRepo.saveQuest(quest)
        writerRepo.saveQuestStep(step)

        // Simulate app restart: construct a brand-new StoryRepository over the same backing DAOs
        val reloadedRepo = StoryRepository(
            storyDao = storyDao,
            kbDao = kbDao,
            characterDao = charDao
        )

        val st = reloadedRepo.getState(cid)
        assertNotNull(st)
        assertEquals(3, st!!.day)
        assertEquals(915, st.minuteOfDay)
        assertEquals(loc.id, st.currentLocationId)

        val reloadedSheet = reloadedRepo.getCharacterSheet(cid)
        assertNotNull(reloadedSheet)
        assertEquals("Tamsin", reloadedSheet!!.name)
        assertEquals(21, reloadedSheet.hp)
        assertEquals(77, reloadedSheet.gold)
        assertEquals(950, reloadedSheet.xp)

        assertEquals(1, reloadedRepo.getQuests(cid).size)
        assertEquals("Guard the Crossing", reloadedRepo.getQuests(cid).first().title)
        assertEquals(1, reloadedRepo.getQuestSteps(cid).size)
        assertEquals(1, reloadedRepo.getFactions(cid).size)
        assertEquals(3, reloadedRepo.getFactions(cid).first().standing)
        assertEquals("Strong", reloadedRepo.getFactions(cid).first().influence)

        val reloadedFlags = JSONObject(st.flags)
        val reloadedSeasons = NestedFlagsCodec.getFactionSeasons(reloadedFlags)
        assertEquals(1, reloadedSeasons.size)
        assertEquals("season_watch_1", reloadedSeasons.first().seasonId)
        assertEquals(1, reloadedSeasons.first().currentStepIndex)

        val reloadedEp = NestedFlagsCodec.getActiveEpisode(reloadedFlags)
        assertNotNull(reloadedEp)
        assertEquals("ep_roundtrip_1", reloadedEp!!.episodeId)
        assertEquals(npc.id, reloadedEp.castBindings["lead"])
    }

    @Test
    fun spatialCombat_startsStandaloneWithoutWalkableRoomGrid() {
        val started = CombatEngine.startOrUpdateCombat(
            currentState = CombatState.EMPTY,
            encounterPairs = listOf("Bandit" to 2),
            sceneLocation = "Narrow Ridge",
            sceneDescription = "A rocky mountain trail",
            playerLevel = 3,
            existingRoomGrid = null
        )

        assertTrue(started.active)
        assertEquals(2, started.enemies.size)
        assertTrue(started.grid.width >= 7 && started.grid.height >= 7)
        assertTrue(started.grid.isPassable(started.playerX, started.playerY))
        started.enemies.forEach { foe ->
            assertTrue("Enemy ${foe.label} should spawn on passable tile", started.grid.isPassable(foe.x, foe.y))
        }
    }
}
