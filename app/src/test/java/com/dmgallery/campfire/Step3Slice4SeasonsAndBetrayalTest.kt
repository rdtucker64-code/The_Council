package com.dmgallery.campfire

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Step3Slice4SeasonsAndBetrayalTest {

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

    @Test
    fun factionGoalDeriverExtractsAgendaAndRivalFromFreeTextWithNormalizedFallbacks() {
        val watch = FactionEntity(
            id = "f_watch",
            campaignId = "c1",
            rosterId = "F1",
            name = "The Order of Oakhaven Watch",
            goals = "Purge raiders threatening the Town of Millbrook",
            rivals = "Dockside Syndicate"
        )
        val syndicate = FactionEntity(
            id = "f_synd",
            campaignId = "c1",
            rosterId = "F2",
            name = "Dockside Syndicate",
            goals = "Seize control of Oakhaven piers",
            rivals = "Oakhaven Watch" // normalized match to "The Order of Oakhaven Watch"!
        )
        val guild = FactionEntity(
            id = "f_guild",
            campaignId = "c1",
            rosterId = "F3",
            name = "Silent Brokers",
            goals = "Blackmail council clerks through smuggling leverage",
            rivals = ""
        )
        val settlements = listOf(
            SettlementEntity("s1", "c1", "Oakhaven", "Town", "Coast", "The Order of Oakhaven Watch", "Harbor town"),
            SettlementEntity("s2", "c1", "Millbrook", "Village", "Valley", "Dockside Syndicate", "Mill village")
        )
        val all = listOf(watch, syndicate, guild)

        val dWatch = FactionGoalDeriver.derive(watch, all, settlements, targetEpisodes = 3)
        assertEquals(FactionAgendaKind.PURGE_THREAT, dWatch.agendaKind)
        assertEquals("f_synd", dWatch.rivalFactionId)
        assertEquals("Millbrook", dWatch.targetSettlementName)
        assertEquals(3, dWatch.skeletonIds.size)

        val dSynd = FactionGoalDeriver.derive(syndicate, all, settlements, targetEpisodes = 2)
        assertEquals(FactionAgendaKind.SEIZE_CONTROL, dSynd.agendaKind)
        assertEquals("f_watch", dSynd.rivalFactionId)
        assertEquals("Oakhaven", dSynd.targetSettlementName)
        assertEquals(2, dSynd.skeletonIds.size)

        val dGuild = FactionGoalDeriver.derive(guild, all, settlements, targetEpisodes = 4)
        assertEquals(FactionAgendaKind.SHADOW_LEVERAGE, dGuild.agendaKind)
        assertEquals(4, dGuild.skeletonIds.size)
    }

    @Test
    fun worldEcologyTickReplacesLegacyLoopTicksLegacyArcsOnceAndCatchesUpAfterClosedCircle() = runBlocking {
        val env = newEnv()
        val cid = "s34_ecology_catchup"
        val dao = env.dao

        dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 1380))
        // Legacy ArcMetaSpec quest with deadlineDay = 1 (resolves once day crosses to Day 2)
        dao.saveQuest(QuestEntity(id = "q_legacy", campaignId = cid, rosterId = "Q_LEG", title = "Distant Siege", status = "OFFERED"))
        env.repo.updateStateFlags(cid, createIfMissing = false) { st, fl ->
            NestedFlagsCodec.putArcMeta(
                fl,
                ArcMetaSpec(
                    questId = "q_legacy",
                    discoveryState = ArcDiscoveryState.RUMORED,
                    deadlineDay = 1,
                    onUnchecked = WorldMutationSpec(worldFactText = "The distant outpost fell unchecked.")
                )
            )
            st
        }

        // Start a CLOSED_CIRCLE episode (Murder Mystery) on Day 1 23:00
        EpisodeRunner.startEpisode(env.repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON)

        // Advance 120 minutes across midnight (Day 1 23:00 -> Day 2 01:00) while CLOSED_CIRCLE is active
        env.repo.advanceTime(cid, "wait", minutesOverride = 120, allowInterruptions = false)
        assertEquals(2, dao.getState(cid)!!.day)

        val flagsDuringClosed = JSONObject(dao.getState(cid)!!.flags)
        assertEquals(
            "lastEcologyTickDay must NOT advance while CLOSED_CIRCLE is active",
            0,
            NestedFlagsCodec.getLastEcologyTickDay(flagsDuringClosed)
        )
        assertEquals(
            "Legacy arc must remain paused while CLOSED_CIRCLE is active",
            ArcDiscoveryState.RUMORED,
            NestedFlagsCodec.getArcMeta(flagsDuringClosed, "q_legacy")!!.discoveryState
        )

        // End the closed-circle episode -> post-lock catches up WorldEcologyEngine.tickUpToDay(day = 2)
        EpisodeRunner.dispatch(env.repo, cid, EpisodeEvent.PlayerAction("ACCUSE", targetSlot = "sharp_guest"))

        val flagsAfterEnd = JSONObject(dao.getState(cid)!!.flags)
        assertEquals(2, NestedFlagsCodec.getLastEcologyTickDay(flagsAfterEnd))
        assertEquals(
            "Legacy arc must catch up and resolve once after CLOSED_CIRCLE ends",
            ArcDiscoveryState.RESOLVED,
            NestedFlagsCodec.getArcMeta(flagsAfterEnd, "q_legacy")!!.discoveryState
        )
        val factCount = NestedFlagsCodec.getWorldFacts(flagsAfterEnd).count { it.contains("distant outpost fell unchecked") }
        assertEquals("Legacy arc mutation must apply strictly once", 1, factCount)

        // Calling tickUpToDay(2) again must be an idempotent no-op
        WorldEcologyEngine.tickUpToDay(env.repo, cid, 2)
        val factCountAfterRepeat = NestedFlagsCodec.getWorldFacts(JSONObject(dao.getState(cid)!!.flags))
            .count { it.contains("distant outpost fell unchecked") }
        assertEquals(1, factCountAfterRepeat)
    }

    @Test
    fun episodeQuestHasNullDeadlineDayAndNeverFailsInCheckQuestDeadlines() = runBlocking {
        val env = newEnv()
        val cid = "s34_null_deadline"
        val dao = env.dao

        dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 600, currentLocationId = "loc_town"))
        dao.saveLocation(LocationEntity("loc_town", cid, "L1", "Oakhaven", visited = true))
        dao.saveFaction(FactionEntity("f1", cid, "F1", "Oakhaven Watch", goals = "Purge raiders"))

        val seasons = SeasonEngine.ensureInitialSeasons(env.repo, cid)
        assertEquals(1, seasons.size)
        val qId = seasons.first().leadQuestId
        val leadQuest = dao.getQuests(cid).first { it.id == qId }
        assertNull("Season lead quest must have deadlineDay == null", leadQuest.deadlineDay)
        assertNull("Season lead quest must have deadlineMinute == null", leadQuest.deadlineMinute)
        assertNull(
            "Season lead quest must have NO ArcMetaSpec",
            NestedFlagsCodec.getArcMeta(JSONObject(dao.getState(cid)!!.flags), qId)
        )

        // Advance 10 days -> checkQuestDeadlines must never fail the season lead quest
        dao.saveState(dao.getState(cid)!!.copy(day = 11))
        val expired = env.repo.checkQuestDeadlines(cid)
        assertTrue("checkQuestDeadlines must not expire season lead quest", expired.none { it.id == qId })
        assertNotEquals("FAILED", dao.getQuests(cid).first { it.id == qId }.status)
    }

    private fun assertNotEquals(unexpected: String, actual: String) {
        assertFalse("Did not expect '$unexpected'", unexpected == actual)
    }

    @Test
    fun maxTwoConcurrentSeasonsFiveDayCooldownAndWeakDormantRetirementEnforced() = runBlocking {
        val env = newEnv()
        val cid = "s34_limits_cooldown"
        val dao = env.dao

        dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 600, currentLocationId = "loc_town"))
        dao.saveLocation(LocationEntity("loc_town", cid, "L1", "Oakhaven", visited = true))
        dao.saveFaction(FactionEntity("f1", cid, "F1", "Watch", influence = "Moderate", goals = "Purge threats"))
        dao.saveFaction(FactionEntity("f2", cid, "F2", "Syndicate", influence = "Weak", goals = "Seize Oakhaven"))
        dao.saveFaction(FactionEntity("f3", cid, "F3", "Merchants", influence = "Moderate", goals = "Consolidate trade"))

        // 1. Cap at MAX_CONCURRENT_SEASONS = 2 even with 3 eligible factions
        val initial = SeasonEngine.ensureInitialSeasons(env.repo, cid, targetEpisodes = 2)
        assertEquals(SeasonEngine.MAX_CONCURRENT_SEASONS, initial.size)
        val secondCall = SeasonEngine.ensureInitialSeasons(env.repo, cid, targetEpisodes = 2)
        assertTrue("Must not exceed MAX_CONCURRENT_SEASONS", secondCall.isEmpty())

        // 2. Weak faction f2 with 0 settlements loses -> marked dormant and cannot start new seasons
        SeasonEngine.markDormantIfDefeatedWeak(env.repo, cid, "f2")
        val ledgerAfterWeak = NestedFlagsCodec.getFactionEcologyLedger(JSONObject(dao.getState(cid)!!.flags))
        assertTrue("Defeated Weak faction must be marked dormant", ledgerAfterWeak["f2"]?.dormant == true)

        // 3. Put f1 on 5-day cooldown (until Day 6) and mark existing seasons resolved
        env.repo.updateStateFlags(cid, createIfMissing = false) { st, fl ->
            val list = NestedFlagsCodec.getFactionSeasons(fl).map { it.copy(status = SeasonStatus.RESOLVED) }
            NestedFlagsCodec.setFactionSeasons(fl, list)
            val ledger = NestedFlagsCodec.getFactionEcologyLedger(fl)
            ledger["f1"] = FactionEcologyLedgerEntry("f1", dormant = false, cooldownUntilDay = 6)
            NestedFlagsCodec.setFactionEcologyLedger(fl, ledger)
            st.copy(day = 3)
        }

        // On Day 3: f1 is in cooldown (< 6), f2 is dormant -> ONLY f3 is eligible
        val spawnedDay3 = SeasonEngine.ensureInitialSeasons(env.repo, cid)
        assertEquals(1, spawnedDay3.size)
        assertEquals("f3", spawnedDay3.first().factionId)

        // On Day 6: f1's 5-day cooldown expires -> f1 becomes eligible again, f2 stays dormant!
        dao.saveState(dao.getState(cid)!!.copy(day = 6))
        val spawnedDay6 = SeasonEngine.ensureInitialSeasons(env.repo, cid)
        assertEquals(1, spawnedDay6.size)
        assertEquals("f1", spawnedDay6.first().factionId)
    }

    @Test
    fun undiscoveredDoubleDealerCollectsBothPatronRewardsWithSingleXpGrant() = runBlocking {
        val env = newEnv()
        val cid = "s34_double_deal_secret"
        val dao = env.dao
        env.repo.saveCharacterSheet(cid, CharacterSheet(name = "Sly", gold = 10, xp = 100))

        dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 600, currentLocationId = "loc_town"))
        dao.saveLocation(LocationEntity("loc_town", cid, "L1", "Oakhaven", visited = true))
        dao.saveFaction(FactionEntity("f_watch", cid, "F1", "Oakhaven Watch", standing = 0, goals = "Purge raiders", rivals = "Dockside Syndicate"))
        dao.saveFaction(FactionEntity("f_synd", cid, "F2", "Dockside Syndicate", standing = 0, goals = "Seize Oakhaven", rivals = "Oakhaven Watch"))
        dao.saveNpc(NpcEntity("npc_watch", cid, "N1", "Helga", factionId = "f_watch", homeLocationId = "loc_town", lastSeenLocationId = "loc_town", status = "ALIVE"))
        dao.saveNpc(NpcEntity("npc_synd", cid, "N2", "Vesper", factionId = "f_synd", homeLocationId = "loc_town", lastSeenLocationId = "loc_town", status = "ALIVE"))

        val seasons = SeasonEngine.ensureInitialSeasons(env.repo, cid, targetEpisodes = 2)
        val watchSeason = seasons.first { it.factionId == "f_watch" }

        // Player takes secret side deals from BOTH rival factions (isPublic = false -> zero gossip!)
        BetrayalEngine.registerDeal(env.repo, cid, watchSeason.seasonId, "f_watch", "clear_site", promisedGold = 50, promisedItem = "Watch Seal", isPublic = false)
        BetrayalEngine.registerDeal(env.repo, cid, watchSeason.seasonId, "f_synd", "clear_site", promisedGold = 80, promisedItem = "Syndicate Coin", isPublic = false)

        val startOut = SeasonEngine.activateSeasonLead(env.repo, cid, watchSeason.seasonId)!!
        val rt = startOut.startedRuntime!!
        env.repo.movePlayerTo(cid, rt.locationBindings.getValue("infested_site"))

        // Win the episode -> QuestEntity grants 200 XP + 40g ONCE; Outcome grants 150 XP + 60g; BOTH deals pay 50g+Watch Seal AND 80g+Syndicate Coin!
        val res = EpisodeRunner.dispatch(env.repo, cid, EpisodeEvent.CombatEnded(victory = true))
        assertTrue(res.episodeEnded)

        val sheet = env.repo.getCharacterSheet(cid)!!
        // Gold: 10 start + 60 (outcome) + 40 (quest) + 50 (watch deal) + 80 (synd deal) = 240
        assertEquals(240, sheet.gold)
        // XP: 100 start + 150 (outcome) + 200 (quest, paid ONCE via rewardGranted) = 450
        assertEquals(450, sheet.xp)
        assertTrue(sheet.inventory.any { it.name == "Watch Seal" })
        assertTrue(sheet.inventory.any { it.name == "Syndicate Coin" })
        assertTrue(dao.getQuests(cid).first { it.id == rt.questId }.rewardGranted)
    }

    @Test
    fun gossipedOrWitnessedBetrayalDropsStandingAndForfeitsUnpaidDealReward() = runBlocking {
        val env = newEnv()
        val cid = "s34_betrayal_exposed"
        val dao = env.dao
        env.repo.saveCharacterSheet(cid, CharacterSheet(name = "DoubleAgent", gold = 0, xp = 0))

        dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 600, currentLocationId = "loc_town"))
        dao.saveLocation(LocationEntity("loc_town", cid, "L1", "Oakhaven", visited = true))
        dao.saveFaction(FactionEntity("f_watch", cid, "F1", "Oakhaven Watch", standing = 2, goals = "Purge raiders", rivals = "Dockside Syndicate"))
        dao.saveFaction(FactionEntity("f_synd", cid, "F2", "Dockside Syndicate", standing = 0, goals = "Seize Oakhaven", rivals = "Oakhaven Watch"))
        dao.saveNpc(NpcEntity("npc_watch", cid, "N1", "Helga", factionId = "f_watch", homeLocationId = "loc_town", lastSeenLocationId = "loc_town", status = "ALIVE"))
        dao.saveNpc(NpcEntity("npc_synd", cid, "N2", "Vesper", factionId = "f_synd", homeLocationId = "loc_town", lastSeenLocationId = "loc_town", status = "ALIVE"))

        val seasons = SeasonEngine.ensureInitialSeasons(env.repo, cid, targetEpisodes = 2)
        val watchSeason = seasons.first { it.factionId == "f_watch" }

        // Player takes Watch deal privately, then publicly strikes a rival Syndicate deal right in front of Watch Captain Helga!
        BetrayalEngine.registerDeal(env.repo, cid, watchSeason.seasonId, "f_watch", "clear_site", promisedGold = 50, promisedItem = "Watch Seal", isPublic = false)
        BetrayalEngine.registerDeal(
            repo = env.repo,
            campaignId = cid,
            seasonId = watchSeason.seasonId,
            factionId = "f_synd",
            objectiveTag = "clear_site",
            promisedGold = 80,
            promisedItem = "Syndicate Coin",
            locationId = "loc_town",
            isPublic = true,
            excludeNpcIds = setOf("npc_synd")
        )

        val startOut = SeasonEngine.activateSeasonLead(env.repo, cid, watchSeason.seasonId)!!
        val rt = startOut.startedRuntime!!
        env.repo.movePlayerTo(cid, rt.locationBindings.getValue("infested_site"))
        EpisodeRunner.dispatch(env.repo, cid, EpisodeEvent.CombatEnded(victory = true))

        // Watch discovered the Syndicate deal -> Watch standing drops by -4 (2 + 2 outcome - 4 betrayal = 0) AND Watch Seal + 50g forfeited!
        // Syndicate did NOT learn of the Watch deal -> Syndicate Coin + 80g still paid!
        val watchStanding = dao.getFactions(cid).first { it.id == "f_watch" }.standing
        assertEquals(0, watchStanding)
        val sheet = env.repo.getCharacterSheet(cid)!!
        assertFalse("Exposed Watch deal item must be forfeited", sheet.inventory.any { it.name == "Watch Seal" })
        assertTrue("Unexposed Syndicate deal item must be paid", sheet.inventory.any { it.name == "Syndicate Coin" })
        // Gold: 0 + 60 (outcome) + 40 (quest) + 80 (synd deal) = 180 (50g Watch deal forfeited!)
        assertEquals(180, sheet.gold)
    }

    @Test
    fun playerDeathWritesTombstoneOnceAppliesFailureDeltaOnceAndEndsSeasons() = runBlocking {
        val env = newEnv()
        val cid = "s34_death_tombstone"
        val dao = env.dao
        val deadSheet = CharacterSheet(name = "Corin", hp = 0, hpMax = 30, deathSaveFailures = 3)

        dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 3, minuteOfDay = 720, currentLocationId = "loc_town"))
        dao.saveLocation(LocationEntity("loc_town", cid, "L1", "Oakhaven", visited = true))
        dao.saveFaction(FactionEntity("f_watch", cid, "F1", "Oakhaven Watch", influence = "Moderate", goals = "Purge raiders", rivals = "Dockside Syndicate"))
        dao.saveFaction(FactionEntity("f_synd", cid, "F2", "Dockside Syndicate", influence = "Moderate", goals = "Seize Oakhaven", rivals = "Oakhaven Watch"))

        val seasons = SeasonEngine.ensureInitialSeasons(env.repo, cid, targetEpisodes = 2)
        assertEquals(2, seasons.size)

        // First death call -> writes DeathTombstoneState, ends both seasons as ENDED_BY_DEATH, applies failure deltas once
        NestedArcEngine.resolveCharacterDeath(env.repo, cid, deadSheet, activeCrawl = null)

        val flags1 = JSONObject(dao.getState(cid)!!.flags)
        val tomb = NestedFlagsCodec.getDeathTombstone(flags1)
        assertNotNull("DeathTombstoneState must be written", tomb)
        assertEquals(3, tomb!!.day)
        assertEquals("loc_town", tomb.locationId)
        assertEquals(2, tomb.failedSeasonIds.size)
        assertTrue(NestedFlagsCodec.getFactionSeasons(flags1).all { it.status == SeasonStatus.ENDED_BY_DEATH })
        val watchInf1 = dao.getFactions(cid).first { it.id == "f_watch" }.influence
        val syndInf1 = dao.getFactions(cid).first { it.id == "f_synd" }.influence

        // Second death call -> strictly idempotent, no double failure delta!
        NestedArcEngine.resolveCharacterDeath(env.repo, cid, deadSheet, activeCrawl = null)
        assertEquals(watchInf1, dao.getFactions(cid).first { it.id == "f_watch" }.influence)
        assertEquals(syndInf1, dao.getFactions(cid).first { it.id == "f_synd" }.influence)
    }

    @Test
    fun nonLethalDefeatFailsEpisodeWithoutWritingTombstoneOrEndingSeason() = runBlocking {
        val env = newEnv()
        val cid = "s34_non_lethal"
        val dao = env.dao
        val downedSheet = CharacterSheet(name = "Corin", hp = 0, hpMax = 30, gold = 50, deathSaveFailures = 0)
        env.repo.saveCharacterSheet(cid, downedSheet)

        dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 2, minuteOfDay = 600, currentLocationId = "loc_town"))
        dao.saveLocation(LocationEntity("loc_town", cid, "L1", "Oakhaven", visited = true))
        dao.saveFaction(FactionEntity("f_watch", cid, "F1", "Oakhaven Watch", goals = "Purge raiders"))

        val seasons = SeasonEngine.ensureInitialSeasons(env.repo, cid, targetEpisodes = 3)
        val season = seasons.first()
        SeasonEngine.activateSeasonLead(env.repo, cid, season.seasonId)

        // Non-lethal defeat (KO) -> wakes up 4 hours later, NO DeathTombstoneState, season stays ACTIVE!
        NestedArcEngine.resolveNonLethalDefeat(env.repo, cid, downedSheet, activeCrawl = null)
        EpisodeRunner.dispatch(env.repo, cid, EpisodeEvent.CombatEnded(victory = false, fled = false))

        val flags = JSONObject(dao.getState(cid)!!.flags)
        assertNull("Non-lethal defeat must NOT write DeathTombstoneState", NestedFlagsCodec.getDeathTombstone(flags))
        val updatedSeason = NestedFlagsCodec.getFactionSeasons(flags).first { it.seasonId == season.seasonId }
        assertEquals("Non-lethal defeat must NOT terminate the season", SeasonStatus.ACTIVE, updatedSeason.status)
    }
}
