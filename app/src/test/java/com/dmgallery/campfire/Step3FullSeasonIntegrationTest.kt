package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.TurnEngine
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Step3FullSeasonIntegrationTest {

    private data class Env(
        val repo: StoryRepository,
        val dao: InMemoryStoryDao,
        val settlementDao: InMemorySettlementDao
    )

    private fun newEnv(): Env {
        val dao = InMemoryStoryDao()
        val settlementDao = InMemorySettlementDao()
        val repo = StoryRepository(
            storyDao = dao,
            kbDao = InMemoryKbEntryDao(),
            campaignDao = InMemoryCampaignDao(),
            characterDao = InMemoryCharacterDao(),
            relationDao = InMemoryRelationDao(),
            settlementDao = settlementDao
        )
        return Env(repo, dao, settlementDao)
    }

    private val FORBIDDEN_META_REGEX = Regex(
        "\\b(episodes?|seasons?|arcs?|acts?|agendas?)\\b",
        RegexOption.IGNORE_CASE
    )

    private suspend fun resolveCurrentEpisodeOptimistically(
        repo: StoryRepository,
        cid: String,
        rt: EpisodeRuntimeState
    ) {
        when (rt.skeletonId) {
            "clear_site" -> {
                repo.movePlayerTo(cid, rt.locationBindings.getValue("infested_site"))
                val res = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.CombatEnded(victory = true))
                assertTrue("clear_site should complete on victory", res.episodeEnded)
            }
            "extract_rescue" -> {
                repo.movePlayerTo(cid, rt.locationBindings.getValue("hazard_point"))
                val res = EpisodeRunner.dispatch(
                    repo,
                    cid,
                    EpisodeEvent.PlayerAction(actionTag = "FREE_CHAT", rawText = "I rush in and untie the captive")
                )
                assertTrue("extract_rescue should complete on untie", res.episodeEnded)
            }
            "heist_infiltration" -> {
                EpisodeRunner.dispatch(repo, cid, EpisodeEvent.RollResolved("stealth", "Stealth", 14, passed = true))
                repo.movePlayerTo(cid, rt.locationBindings.getValue("secure_vault"))
                EpisodeRunner.dispatch(
                    repo,
                    cid,
                    EpisodeEvent.PlayerAction(actionTag = "FREE_CHAT", rawText = "I take the strongbox quietly")
                )
                repo.movePlayerTo(cid, rt.locationBindings.getValue("outer_entry"))
            }
            "outpost_defense" -> {
                EpisodeRunner.dispatch(repo, cid, EpisodeEvent.CombatEnded(victory = true))
                EpisodeRunner.dispatch(repo, cid, EpisodeEvent.CombatEnded(victory = true))
                val res = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.CombatEnded(victory = true))
                assertTrue("outpost_defense should complete after 3 waves", res.episodeEnded)
            }
            "murder_mystery_closed_circle" -> {
                repo.markClueFound(cid, "clue_victim_room")
                repo.markClueFound(cid, "clue_motive_record")
                repo.markClueFound(cid, "clue_broken_alibi")
                val res = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.PlayerAction("ACCUSE", targetSlot = "insider"))
                assertTrue("murder_mystery should complete on correct accuse", res.episodeEnded)
            }
            else -> error("Unexpected skeletonId: ${rt.skeletonId}")
        }
    }

    @Test
    fun fullThreeEpisodeSeasonInGeneratedTownCarriesNpcStateGossipsSwitchesSidesAndFlipsSettlementZeroLlm() = runBlocking {
        val env = newEnv()
        val cid = "s35_full_3ep_season"
        val dao = env.dao
        val sheet = CharacterSheet(name = "Aerin", gold = 25, xp = 100)
        env.repo.saveCharacterSheet(cid, sheet)

        // Generated 2-town, 2-faction open world
        dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 600, currentLocationId = "loc_oakhaven"))
        env.settlementDao.save(SettlementEntity("set_oak", cid, "Oakhaven", "Town", "Coast", "Oakhaven Watch", "Harbor town"))
        env.settlementDao.save(SettlementEntity("set_mill", cid, "Millbrook", "Village", "Valley", "Dockside Syndicate", "Mill village"))

        dao.saveLocation(LocationEntity("loc_oakhaven", cid, "L1", "Oakhaven Square", baseDescription = "Harbor cobblestones.", visited = true, firstVisitedDay = 1))
        dao.saveLocation(LocationEntity("loc_millbrook", cid, "L2", "Millbrook Crossing", baseDescription = "Timber mill by the ford.", visited = false))
        dao.saveEdge(LocationEdgeEntity("e_oak_mill", cid, "loc_oakhaven", "loc_millbrook", travelMinutes = 120))
        dao.saveEdge(LocationEdgeEntity("e_mill_oak", cid, "loc_millbrook", "loc_oakhaven", travelMinutes = 120))

        dao.saveFaction(FactionEntity("f_watch", cid, "F1", "Oakhaven Watch", standing = 1, influence = "Moderate", goals = "Purge raiders threatening Millbrook", rivals = "Dockside Syndicate"))
        dao.saveFaction(FactionEntity("f_synd", cid, "F2", "Dockside Syndicate", standing = 0, influence = "Weak", goals = "Seize control of Oakhaven", rivals = "Oakhaven Watch"))

        dao.saveNpc(NpcEntity("npc_warden", cid, "N1", "Captain Helga", factionId = "f_watch", homeLocationId = "loc_oakhaven", lastSeenLocationId = "loc_oakhaven", metState = "MET", attitude = 1, status = "ALIVE", role = "Watch Captain"))
        dao.saveNpc(NpcEntity("npc_watch_scout", cid, "N2", "Mina", factionId = "f_watch", homeLocationId = "loc_oakhaven", lastSeenLocationId = "loc_oakhaven", metState = "MET", attitude = 0, status = "ALIVE", role = "Watch Scout"))
        dao.saveNpc(NpcEntity("npc_broker", cid, "N3", "Vesper Cole", factionId = "f_synd", homeLocationId = "loc_oakhaven", lastSeenLocationId = "loc_oakhaven", metState = "MET", attitude = 0, status = "ALIVE", role = "Harbor Broker"))

        // Seed 3-episode seasons (0 LLM calls)
        val seasons = SeasonEngine.ensureInitialSeasons(env.repo, cid, targetEpisodes = 3)
        assertEquals(2, seasons.size)
        val watchSeason = seasons.first { it.factionId == "f_watch" }
        assertEquals(listOf("clear_site", "extract_rescue", "outpost_defense"), watchSeason.skeletonIds)

        // === EPISODE 1: clear_site (OPEN_WORLD) + secret double-dealing (both patrons pay gold/items, XP once) ===
        BetrayalEngine.registerDeal(env.repo, cid, watchSeason.seasonId, "f_watch", "clear_site", promisedGold = 50, promisedItem = "Watch Lantern", isPublic = false)
        BetrayalEngine.registerDeal(env.repo, cid, watchSeason.seasonId, "f_synd", "clear_site", promisedGold = 75, promisedItem = "Smuggler Pass", isPublic = false)

        val step1Out = SeasonEngine.activateSeasonLead(env.repo, cid, watchSeason.seasonId)!!
        assertFalse(step1Out.awaitingConfirmation)
        val rt1 = step1Out.startedRuntime!!
        assertEquals("clear_site", rt1.skeletonId)
        assertTrue("No duplicate exterior town for prebound open-world town", dao.getLocations(cid).none { EpisodeTownMap.isExteriorLocation(it) })
        resolveCurrentEpisodeOptimistically(env.repo, cid, rt1)

        // Verify both secret deals paid & season advanced to step 1
        val sheetAfter1 = env.repo.getCharacterSheet(cid)!!
        assertTrue(sheetAfter1.inventory.any { it.name == "Watch Lantern" })
        assertTrue(sheetAfter1.inventory.any { it.name == "Smuggler Pass" })
        assertEquals(1, NestedFlagsCodec.getFactionSeasons(JSONObject(dao.getState(cid)!!.flags)).first { it.seasonId == watchSeason.seasonId }.currentStepIndex)

        // Advance fake clock 6 hours between adventures
        env.repo.advanceTime(cid, "wait", minutesOverride = 360, allowInterruptions = false)

        // === EPISODE 2: extract_rescue (OPEN_WORLD) + witnessed betrayal via room gossip ===
        // Return to Oakhaven Square where Watch Scout Mina is present, then publicly strike a Syndicate deal
        env.repo.movePlayerTo(cid, "loc_oakhaven")
        val watchStandingBeforeEp2 = dao.getFactions(cid).first { it.id == "f_watch" }.standing
        BetrayalEngine.registerDeal(env.repo, cid, watchSeason.seasonId, "f_watch", "extract_rescue", promisedGold = 40, promisedItem = "Watch Badge", isPublic = false)
        BetrayalEngine.registerDeal(
            repo = env.repo,
            campaignId = cid,
            seasonId = watchSeason.seasonId,
            factionId = "f_synd",
            objectiveTag = "extract_rescue",
            promisedGold = 60,
            promisedItem = "Syndicate Writ",
            locationId = "loc_oakhaven",
            isPublic = true,
            excludeNpcIds = setOf("npc_broker")
        )
        // Propagate room gossip deterministically (0 LLM calls)
        env.repo.advanceTime(cid, "wait", minutesOverride = 15, allowInterruptions = false)

        val step2Out = SeasonEngine.activateSeasonLead(env.repo, cid, watchSeason.seasonId)!!
        val rt2 = step2Out.startedRuntime!!
        assertEquals("extract_rescue", rt2.skeletonId)
        resolveCurrentEpisodeOptimistically(env.repo, cid, rt2)

        // Watch learned about the public Syndicate deal -> standing takes -4 betrayal hit (net +2 outcome - 4 betrayal = -2) & Watch Badge forfeited!
        val watchStandingAfterEp2 = dao.getFactions(cid).first { it.id == "f_watch" }.standing
        assertEquals(watchStandingBeforeEp2 + 2 + BetrayalEngine.BETRAYAL_STANDING_PENALTY, watchStandingAfterEp2)
        val sheetAfter2 = env.repo.getCharacterSheet(cid)!!
        assertFalse("Exposed Watch deal item must be forfeited", sheetAfter2.inventory.any { it.name == "Watch Badge" })
        assertTrue("Unexposed Syndicate deal item must still be paid", sheetAfter2.inventory.any { it.name == "Syndicate Writ" })
        assertEquals(2, NestedFlagsCodec.getFactionSeasons(JSONObject(dao.getState(cid)!!.flags)).first { it.seasonId == watchSeason.seasonId }.currentStepIndex)

        // === EPISODE 3 FINALE: outpost_defense (CLOSED_CIRCLE -> requires 1-line confirmation!) ===
        env.repo.movePlayerTo(cid, "loc_oakhaven")
        // Set time to 23:30 so advancing 60 minutes inside CLOSED_CIRCLE crosses into Day 2
        dao.saveState(dao.getState(cid)!!.copy(day = 1, minuteOfDay = 1410))

        val step3Req = SeasonEngine.activateSeasonLead(env.repo, cid, watchSeason.seasonId)!!
        assertTrue("CLOSED_CIRCLE finale must require 1-line confirmation", step3Req.awaitingConfirmation)
        assertFalse("Confirmation prompt must contain zero meta terms", FORBIDDEN_META_REGEX.containsMatchIn(step3Req.confirmationPrompt))

        val engine = TurnEngine(env.repo)
        var llmCalls = 0
        val confirmTurn = engine.executeTurn(cid, "yes", sheet = sheetAfter2) { _, _ ->
            llmCalls++
            "LLM must not be called"
        }
        assertEquals(0, llmCalls)
        assertTrue(confirmTurn.narrationText.length >= 10)

        val rt3 = NestedFlagsCodec.getActiveEpisode(JSONObject(dao.getState(cid)!!.flags))!!
        assertEquals("outpost_defense", rt3.skeletonId)
        assertEquals(EpisodeIsolationMode.CLOSED_CIRCLE, rt3.isolationMode)

        // Cross midnight inside CLOSED_CIRCLE -> WorldEcologyEngine pauses without advancing lastEcologyTickDay
        env.repo.advanceTime(cid, "wait", minutesOverride = 60, allowInterruptions = false)
        assertEquals(2, dao.getState(cid)!!.day)
        assertEquals(0, NestedFlagsCodec.getLastEcologyTickDay(JSONObject(dao.getState(cid)!!.flags)))

        // Clear all 3 assault waves -> Finale resolves SUCCESS!
        resolveCurrentEpisodeOptimistically(env.repo, cid, rt3)

        // === FINAL WORLD STATE ASSERTIONS ===
        val finalFlags = JSONObject(dao.getState(cid)!!.flags)
        val finalSeason = NestedFlagsCodec.getFactionSeasons(finalFlags).first { it.seasonId == watchSeason.seasonId }
        assertEquals(SeasonStatus.RESOLVED, finalSeason.status)
        assertEquals(2, finalSeason.completedDay)

        // Settlement flipped to Oakhaven Watch!
        assertEquals("Oakhaven Watch", env.settlementDao.getById("set_mill")!!.controllingFaction)

        // Oakhaven Watch strengthened (Moderate -> Strong) & on 5-day cooldown; defeated Weak Syndicate marked dormant!
        assertEquals("Strong", dao.getFactions(cid).first { it.id == "f_watch" }.influence)
        val ledger = NestedFlagsCodec.getFactionEcologyLedger(finalFlags)
        assertEquals(2 + SeasonEngine.FACTION_SEASON_COOLDOWN_DAYS, ledger["f_watch"]?.cooldownUntilDay)
        assertTrue("Defeated Weak faction with 0 settlements must be marked dormant", ledger["f_synd"]?.dormant == true)

        // WorldEcologyEngine caught up to Day 2 after CLOSED_CIRCLE ended
        assertEquals(2, NestedFlagsCodec.getLastEcologyTickDay(finalFlags))

        // Journal stays 100% meta-free and countdown-free
        val journalQuests = env.repo.getJournalQuests(cid)
        val journalPlaces = env.repo.getJournalVisitedPlaces(cid)
        val journalRumors = env.repo.getJournalWorldChangesAndRumors(cid)
        assertTrue(journalQuests.all { it.deadlineSummary.isBlank() })
        val allJournalText = buildList {
            journalQuests.forEach { add(it.title); add(it.goal); addAll(it.clues) }
            journalPlaces.forEach { add(it.name); add(it.description); addAll(it.recentNotes) }
            journalRumors.forEach { add(it.title); add(it.detail) }
        }.joinToString("\n")
        assertFalse("Journal leaked forbidden meta term:\n$allJournalText", FORBIDDEN_META_REGEX.containsMatchIn(allJournalText))
    }

    @Test
    fun variableLengthTwoAndFourEpisodeSeasonsRespectDataDrivenBoundsZeroLlm() = runBlocking {
        // 1. Bounds clamping: 1 -> 2, 9 -> 4
        run {
            val env = newEnv()
            val cid = "s35_bounds_clamp"
            env.dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 600, currentLocationId = "l1"))
            env.dao.saveLocation(LocationEntity("l1", cid, "L1", "Harbor", visited = true))
            env.dao.saveFaction(FactionEntity("f1", cid, "F1", "Watch", goals = "Purge threats"))
            val sMin = SeasonEngine.startSeasonFromHook(env.repo, cid, "Short Job", "Quick sweep", "Watch", targetEpisodes = 1)!!
            val sMax = SeasonEngine.startSeasonFromHook(env.repo, cid, "Long Campaign", "Extended war", "Watch", targetEpisodes = 9)!!
            assertEquals("targetEpisodes below 2 must clamp to 2", 2, sMin.targetEpisodes)
            assertEquals(2, sMin.skeletonIds.size)
            assertEquals("targetEpisodes above 4 must clamp to 4", 4, sMax.targetEpisodes)
            assertEquals(4, sMax.skeletonIds.size)
        }

        // 2. Full 2-episode season completes after exactly 2 episodes
        run {
            val env = newEnv()
            val cid = "s35_two_ep"
            val dao = env.dao
            env.repo.saveCharacterSheet(cid, CharacterSheet(name = "Vex"))
            dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 600, currentLocationId = "l1"))
            dao.saveLocation(LocationEntity("l1", cid, "L1", "Crossing", visited = true))
            dao.saveFaction(FactionEntity("f1", cid, "F1", "Wardens", goals = "Purge raiders"))

            val season = SeasonEngine.ensureInitialSeasons(env.repo, cid, targetEpisodes = 2).first()
            assertEquals(2, season.targetEpisodes)

            for (step in 0 until 2) {
                val out = SeasonEngine.activateSeasonLead(env.repo, cid, season.seasonId)!!
                val rt = out.startedRuntime ?: run {
                    // Confirm CLOSED_CIRCLE if selected
                    val turn = TurnEngine(env.repo).executeTurn(cid, "yes") { _, _ -> "unused" }
                    assertNotNull(turn)
                    NestedFlagsCodec.getActiveEpisode(JSONObject(dao.getState(cid)!!.flags))!!
                }
                resolveCurrentEpisodeOptimistically(env.repo, cid, rt)
                val statusNow = NestedFlagsCodec.getFactionSeasons(JSONObject(dao.getState(cid)!!.flags))
                    .first { it.seasonId == season.seasonId }.status
                if (step < 1) assertEquals(SeasonStatus.ACTIVE, statusNow)
                else assertEquals(SeasonStatus.RESOLVED, statusNow)
            }
        }

        // 3. Full 4-episode season completes after exactly 4 episodes
        run {
            val env = newEnv()
            val cid = "s35_four_ep"
            val dao = env.dao
            env.repo.saveCharacterSheet(cid, CharacterSheet(name = "Lyra"))
            dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 600, currentLocationId = "l1"))
            dao.saveLocation(LocationEntity("l1", cid, "L1", "Crossing", visited = true))
            dao.saveFaction(FactionEntity("f1", cid, "F1", "Wardens", goals = "Purge raiders"))

            val season = SeasonEngine.ensureInitialSeasons(env.repo, cid, targetEpisodes = 4).first()
            assertEquals(4, season.targetEpisodes)

            for (step in 0 until 4) {
                env.repo.movePlayerTo(cid, "l1")
                val out = SeasonEngine.activateSeasonLead(env.repo, cid, season.seasonId)!!
                val rt = out.startedRuntime ?: run {
                    TurnEngine(env.repo).executeTurn(cid, "yes") { _, _ -> "unused" }
                    NestedFlagsCodec.getActiveEpisode(JSONObject(dao.getState(cid)!!.flags))!!
                }
                resolveCurrentEpisodeOptimistically(env.repo, cid, rt)
                val statusNow = NestedFlagsCodec.getFactionSeasons(JSONObject(dao.getState(cid)!!.flags))
                    .first { it.seasonId == season.seasonId }.status
                if (step < 3) assertEquals("Must remain ACTIVE after step $step of 4", SeasonStatus.ACTIVE, statusNow)
                else assertEquals("Must be RESOLVED after step 3 of 4", SeasonStatus.RESOLVED, statusNow)
            }
        }
    }
}
