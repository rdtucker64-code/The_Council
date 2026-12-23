package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.TurnEngine
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DndAuditHighMediumFixesTest {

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
    fun earlyEndEpisodePurgesScheduledEventsAndResetsRestPolicyAndTravel() = runBlocking {
        val env = newEnv()
        val cid = "audit_fix_5_6"
        val dao = env.dao

        dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 600))
        dao.saveLocation(LocationEntity("${cid}_l1", cid, "L1", "Oakhaven", visited = true))
        dao.saveLocation(LocationEntity("${cid}_l2", cid, "L2", "Millbrook", visited = false))
        dao.saveFaction(FactionEntity("${cid}_f1", cid, "F1", "Watch", standing = 0, influence = "Moderate", goals = "Hold the harbor"))
        dao.saveNpc(NpcEntity("${cid}_n1", cid, "N1", "Captain Helga", factionId = "${cid}_f1", homeLocationId = "${cid}_l1", lastSeenLocationId = "${cid}_l1", status = "ALIVE"))
        env.settlementDao.save(SettlementEntity("${cid}_s1", cid, "Oakhaven", "Town", "Coast", "Watch", "Port"))

        // Seed an open-world season so post-completion travel restores
        SeasonEngine.ensureInitialSeasons(env.repo, cid)

        // Start a CLOSED_CIRCLE episode with a deadline & disallowed long rest
        val rt = EpisodeRunner.startEpisode(env.repo, cid, BuiltInEpisodeSkeletons.MURDER_MYSTERY_SKELETON)
        val flagsWhileActive = JSONObject(dao.getState(cid)!!.flags)
        assertTrue(EpisodeRunner.isClosedCircleCampaign(flagsWhileActive))
        assertEquals(RestPolicyMode.DISALLOWED, WorldClockEngine.getRestPolicy(flagsWhileActive).longRestMode)
        assertTrue(WorldClockEngine.getScheduledEvents(flagsWhileActive).any { !it.fired && it.id.startsWith("${rt.episodeId}_") })

        // End episode early via END_EPISODE(SUCCESS)
        EpisodeRunner.applyWorldEffectsForActiveEpisode(
            env.repo,
            cid,
            listOf(WorldEffectSpec(WorldEffectKind.END_EPISODE, value = OutcomeTier.SUCCESS.name))
        )

        val flagsAfterEnd = JSONObject(dao.getState(cid)!!.flags)
        assertFalse("Open-world campaign with seasons must regain overland travel", EpisodeRunner.isClosedCircleCampaign(flagsAfterEnd))
        assertEquals(
            "RestPolicy must reset to open-world default",
            RestPolicy().longRestMode,
            WorldClockEngine.getRestPolicy(flagsAfterEnd).longRestMode
        )
        assertTrue(
            "Episode-owned scheduled events must be purged on END_EPISODE",
            WorldClockEngine.getScheduledEvents(flagsAfterEnd).none { it.id.startsWith("${rt.episodeId}_") || it.id in rt.scheduledEventIds }
        )
        assertNull(NestedFlagsCodec.getPendingEpisodeEncounter(flagsAfterEnd))
    }

    @Test
    fun clearSiteAndOutpostDefenseQueuePendingEncounterOnEnterAndWaveTick() = runBlocking {
        val env = newEnv()
        val cidClear = "audit_fix_7_clear"
        env.dao.saveState(StoryStateEntity(campaignId = cidClear, schemaVersion = 2, day = 1, minuteOfDay = 540))
        val rtClear = EpisodeRunner.startEpisode(env.repo, cidClear, BuiltInEpisodeSkeletons.CLEAR_SITE_SKELETON)
        val siteModule = BuiltInEpisodeSkeletons.CLEAR_SITE_SKELETON.modules.filterIsInstance<MechanicModuleSpec.SiteClear>().first()
        val dangerLocId = rtClear.locationBindings.getValue(siteModule.siteLocationSlot)

        val moved = env.repo.movePlayerTo(cidClear, dangerLocId)
        assertTrue(moved)
        val drainedSiteEnc = EpisodeRunner.drainPendingEncounter(env.repo, cidClear)
        assertNotNull("Entering site must queue a pending encounter", drainedSiteEnc)
        assertTrue(drainedSiteEnc!!.enemyCount >= siteModule.enemyCount)
        assertNull("Second drain must be empty", EpisodeRunner.drainPendingEncounter(env.repo, cidClear))

        val cidDef = "audit_fix_7_def"
        env.dao.saveState(StoryStateEntity(campaignId = cidDef, schemaVersion = 2, day = 1, minuteOfDay = 540))
        EpisodeRunner.startEpisode(env.repo, cidDef, BuiltInEpisodeSkeletons.OUTPOST_DEFENSE_SKELETON)
        val waveModule = BuiltInEpisodeSkeletons.OUTPOST_DEFENSE_SKELETON.modules.filterIsInstance<MechanicModuleSpec.WaveDefense>().first()
        env.repo.advanceTime(cidDef, "walk", minutesOverride = waveModule.waveIntervalMinutes + 5, allowInterruptions = true)
        val drainedWaveEnc = EpisodeRunner.drainPendingEncounter(env.repo, cidDef)
        assertNotNull("Wave timer tick must queue a pending encounter", drainedWaveEnc)
        assertTrue(drainedWaveEnc!!.enemyCount >= waveModule.baseEnemyCount)
    }

    @Test
    fun worldEcologyFirstMultiDayJumpTicksEveryIntermediateDayAndSkipsSteps() = runBlocking {
        val env = newEnv()
        val cid = "audit_fix_9"
        val dao = env.dao
        dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 540))
        dao.saveLocation(LocationEntity("${cid}_l1", cid, "L1", "Oakhaven", visited = true))
        dao.saveFaction(FactionEntity("${cid}_f1", cid, "F1", "Watch", standing = 0, influence = "Moderate", goals = "Hold the harbor"))
        dao.saveNpc(NpcEntity("${cid}_n1", cid, "N1", "Captain Helga", factionId = "${cid}_f1", homeLocationId = "${cid}_l1", lastSeenLocationId = "${cid}_l1", status = "ALIVE"))
        env.settlementDao.save(SettlementEntity("${cid}_s1", cid, "Oakhaven", "Town", "Coast", "Watch", "Port"))

        // Legacy multi-day arc that starts at stage 0 with deadlineDay = 3
        dao.saveQuest(QuestEntity(id = "q_arc", campaignId = cid, rosterId = "Q_ARC", title = "Border Raids", status = "OFFERED"))
        env.repo.updateStateFlags(cid, createIfMissing = false) { st, fl ->
            NestedFlagsCodec.putArcMeta(
                fl,
                ArcMetaSpec(
                    questId = "q_arc",
                    discoveryState = ArcDiscoveryState.RUMORED,
                    deadlineDay = 3,
                    onUnchecked = WorldMutationSpec(worldFactText = "Border raiders burned the tollhouse.")
                )
            )
            st
        }

        // Seed a season on Day 1 (leadDeadlineDay = 5)
        val seeded = SeasonEngine.ensureInitialSeasons(env.repo, cid)
        assertEquals(1, seeded.size)
        val leadQuestId = seeded.first().leadQuestId
        assertEquals(5, seeded.first().leadDeadlineDay)
        assertEquals(0, NestedFlagsCodec.getLastEcologyTickDay(JSONObject(dao.getState(cid)!!.flags)))

        // Jump straight from Day 1 to Day 6
        dao.saveState(dao.getState(cid)!!.copy(day = 6))
        WorldEcologyEngine.tickUpToDay(env.repo, cid, 6)

        val flAfter = JSONObject(dao.getState(cid)!!.flags)
        assertEquals(6, NestedFlagsCodec.getLastEcologyTickDay(flAfter))
        assertEquals("FAILED", dao.getQuests(cid).first { it.id == leadQuestId }.status)
        assertTrue(
            "Expired season lead steps must be marked SKIPPED",
            dao.getQuestSteps(cid).filter { it.questId == leadQuestId }.all { it.status == "SKIPPED" }
        )
        assertTrue(
            "Legacy arc worldFact must be applied on intermediate day tick",
            NestedFlagsCodec.getWorldFacts(flAfter).any { it.contains("tollhouse", ignoreCase = true) }
        )
    }

    @Test
    fun seasonFailsWhenMajorityUnreachableAndDoesNotPayFailedStepDealsOrOverwriteStanding() = runBlocking {
        val env = newEnv()
        val cid = "audit_fix_10"
        val dao = env.dao
        dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 540))
        dao.saveLocation(LocationEntity("${cid}_l1", cid, "L1", "Oakhaven", visited = true))
        dao.saveFaction(FactionEntity("${cid}_f1", cid, "F1", "Watch", standing = 2, influence = "Moderate", goals = "Seize Millbrook", rivals = "Syndicate"))
        dao.saveFaction(FactionEntity("${cid}_f2", cid, "F2", "Syndicate", standing = 0, influence = "Moderate", goals = "Hold Millbrook", rivals = "Watch"))
        dao.saveNpc(NpcEntity("${cid}_n1", cid, "N1", "Captain Helga", factionId = "${cid}_f1", homeLocationId = "${cid}_l1", lastSeenLocationId = "${cid}_l1", status = "ALIVE"))
        env.settlementDao.save(SettlementEntity("${cid}_s1", cid, "Millbrook", "Village", "Valley", "Syndicate", "Mill"))
        env.repo.saveCharacterSheet(cid, CharacterSheet(name = "Hero", gold = 10))

        val season = SeasonEngine.ensureInitialSeasons(env.repo, cid, targetEpisodes = 3)
            .first { it.factionId == "${cid}_f1" }

        // Register a side deal on step 0 with Watch, plus two exposed deals on Watch to verify cumulative -8 penalty
        val d0 = BetrayalEngine.registerDeal(env.repo, cid, season.seasonId, "${cid}_f1", "step0_secret", promisedGold = 50)!!
        val d1 = BetrayalEngine.registerDeal(env.repo, cid, season.seasonId, "${cid}_f1", "step0_exposed_a", promisedGold = 25)!!
        val d2 = BetrayalEngine.registerDeal(env.repo, cid, season.seasonId, "${cid}_f1", "step0_exposed_b", promisedGold = 25)!!
        env.repo.withStateLock(cid) {
            val st = dao.getState(cid)!!
            val fl = JSONObject(st.flags)
            val list = NestedFlagsCodec.getFactionSeasons(fl)
            val idx = list.indexOfFirst { it.seasonId == season.seasonId }
            list[idx] = list[idx].copy(
                deals = list[idx].deals.map {
                    if (it.dealId == d1.dealId || it.dealId == d2.dealId) it.copy(exposed = false) else it
                }
            )
            NestedFlagsCodec.setFactionSeasons(fl, list)
            // Seed a secret from rival Syndicate known by Watch NPC so both d1 and d2 get exposed
            NpcGossipEngine.setWorldSecrets(
                fl,
                listOf(
                    WorldSecret(
                        id = "sec_rival",
                        kind = SecretKind.BETRAYAL,
                        summary = "Struck a deal with Syndicate.",
                        originLocationId = "${cid}_l1",
                        createdDay = 1,
                        createdMinute = 540,
                        subjectFactionId = "${cid}_f2",
                        knownByNpcIds = setOf("${cid}_n1")
                    )
                )
            )
            dao.saveState(st.copy(flags = fl.toString()))
        }

        // Fail step 0 — should expose all 3 Watch deals? Wait: test unpaid closed deal separately by removing secret for d0 first!
        val rt0 = EpisodeRunner.startEpisode(env.repo, cid, BuiltInEpisodeSkeletons.CLEAR_SITE_SKELETON, prebound = PreboundSlots(existingQuestId = season.leadQuestId))
        SeasonEngine.linkActiveEpisodeToSeason(env.repo, cid, season.seasonId, rt0.episodeId)
        val completedFail0 = rt0.copy(completed = true, resolvedOutcome = OutcomeTier.FAIL)
        SeasonEngine.onEpisodeCompleted(env.repo, cid, completedFail0)

        // All 3 exposed Watch deals should have applied cumulative penalties (2 - 12 = -10 clamped)
        assertEquals(-10, dao.getFactions(cid).first { it.id == "${cid}_f1" }.standing)

        // Start a clean second season check for unpaid closed deal + early majority-unreachable fail
        val cid2 = "audit_fix_10b"
        dao.saveState(StoryStateEntity(campaignId = cid2, schemaVersion = 2, day = 1, minuteOfDay = 540))
        dao.saveLocation(LocationEntity("${cid2}_l1", cid2, "L1", "Oakhaven", visited = true))
        dao.saveFaction(FactionEntity("${cid2}_f1", cid2, "F1", "Watch", standing = 0, influence = "Moderate", goals = "Seize Millbrook", rivals = "Syndicate"))
        dao.saveFaction(FactionEntity("${cid2}_f2", cid2, "F2", "Syndicate", standing = 0, influence = "Moderate", goals = "Hold Millbrook", rivals = "Watch"))
        dao.saveNpc(NpcEntity("${cid2}_n1", cid2, "N1", "Captain Helga", factionId = "${cid2}_f1", homeLocationId = "${cid2}_l1", lastSeenLocationId = "${cid2}_l1", status = "ALIVE"))
        env.settlementDao.save(SettlementEntity("${cid2}_s1", cid2, "Millbrook", "Village", "Valley", "Syndicate", "Mill"))
        env.repo.saveCharacterSheet(cid2, CharacterSheet(name = "Hero", gold = 10))

        val s2 = SeasonEngine.ensureInitialSeasons(env.repo, cid2, targetEpisodes = 3).first { it.factionId == "${cid2}_f1" }
        val unpaidDeal = BetrayalEngine.registerDeal(env.repo, cid2, s2.seasonId, "${cid2}_f1", "step0_unexposed", promisedGold = 50)!!

        val step0Rt = EpisodeRunner.startEpisode(env.repo, cid2, BuiltInEpisodeSkeletons.CLEAR_SITE_SKELETON, prebound = PreboundSlots(existingQuestId = s2.leadQuestId))
        SeasonEngine.linkActiveEpisodeToSeason(env.repo, cid2, s2.seasonId, step0Rt.episodeId)
        SeasonEngine.onEpisodeCompleted(env.repo, cid2, step0Rt.copy(completed = true, resolvedOutcome = OutcomeTier.FAIL))

        val afterFail0 = NestedFlagsCodec.getFactionSeasons(JSONObject(dao.getState(cid2)!!.flags)).first { it.seasonId == s2.seasonId }
        val dealAfter0 = afterFail0.deals.first { it.dealId == unpaidDeal.dealId }
        assertTrue("Failed step deal must close immediately", dealAfter0.completed)
        assertFalse("Failed step deal must NOT pay out", dealAfter0.rewardPaid)
        assertEquals(10, env.repo.getCharacterSheet(cid2)!!.gold)
        assertEquals("Season is still winnable after 1 loss in 3", SeasonStatus.ACTIVE, afterFail0.status)

        // Fail step 1 -> 0 wins, 1 remaining < 2 required -> resolves early as FAILED!
        val step1Rt = EpisodeRunner.startEpisode(env.repo, cid2, BuiltInEpisodeSkeletons.CLEAR_SITE_SKELETON, prebound = PreboundSlots(existingQuestId = afterFail0.leadQuestId))
        SeasonEngine.linkActiveEpisodeToSeason(env.repo, cid2, s2.seasonId, step1Rt.episodeId)
        SeasonEngine.onEpisodeCompleted(env.repo, cid2, step1Rt.copy(completed = true, resolvedOutcome = OutcomeTier.FAIL))

        val afterFail1 = NestedFlagsCodec.getFactionSeasons(JSONObject(dao.getState(cid2)!!.flags)).first { it.seasonId == s2.seasonId }
        assertEquals(SeasonStatus.RESOLVED, afterFail1.status)
        assertTrue("Majority unreachable must trigger onFailure, not onSuccess", afterFail1.failureDeltaApplied)
        assertEquals(10, env.repo.getCharacterSheet(cid2)!!.gold)
    }

    @Test
    fun seasonLeadDoesNotHijackRoomInspectAndWorksAlongsideHelpAndConversation() = runBlocking {
        val env = newEnv()
        val cid = "audit_fix_11"
        val dao = env.dao
        dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 540, currentLocationId = "${cid}_l1"))
        dao.saveLocation(LocationEntity("${cid}_l1", cid, "L1", "Oakhaven", visited = true))
        dao.saveFaction(FactionEntity("${cid}_f1", cid, "F1", "Watch", standing = 0, influence = "Moderate", goals = "Hold the harbor"))
        val helga = NpcEntity("${cid}_n1", cid, "N1", "Captain Helga", factionId = "${cid}_f1", homeLocationId = "${cid}_l1", lastSeenLocationId = "${cid}_l1", status = "ALIVE")
        dao.saveNpc(helga)
        env.settlementDao.save(SettlementEntity("${cid}_s1", cid, "Oakhaven", "Town", "Coast", "Watch", "Port"))
        val season = SeasonEngine.ensureInitialSeasons(env.repo, cid).first()

        // "investigate the desk" must NOT hijack room inspection
        assertNull(SeasonEngine.findMatchingSeasonLeadAtLocation(env.repo, cid, "${cid}_l1", "I investigate the desk for dust"))

        // "help Helga" matches lead token AND is excluded from ORDER_ALLY generic help
        val matched = SeasonEngine.findMatchingSeasonLeadAtLocation(env.repo, cid, "${cid}_l1", "I want to help Helga")
        assertNotNull(matched)
        assertEquals(season.seasonId, matched!!.seasonId)

        val routed = PlayerInputRouter.routeTopOfTurn(
            repo = env.repo,
            campaignId = cid,
            actionText = "I want to help Helga",
            classified = ActionClassifier().classify(
                playerInput = "I want to help Helga",
                currentLocationExits = emptyList(),
                presentNpcs = listOf(helga.id to helga.name),
                pois = emptyList()
            ),
            locId = "${cid}_l1",
            locName = "Oakhaven",
            exits = emptyList(),
            locations = dao.getLocations(cid),
            allNpcs = listOf(helga),
            presentNpcs = listOf(helga),
            pois = emptyList(),
            sceneGoal = "",
            activeBeatType = null,
            sheet = null,
            llmSummarize = null
        )
        assertTrue(routed.bucket != InputBucket.ORDER_ALLY)
    }

    @Test
    fun betrayalExposureScopedToCompetingSeasonFactionsOnly() {
        val watchNpc = NpcEntity("n_watch", "c1", "N1", "Helga", factionId = "f_watch", status = "ALIVE")
        val seasonA = FactionSeasonState(
            seasonId = "sA",
            factionId = "f_watch",
            rivalFactionId = "f_syndicate",
            deals = listOf(FactionDealState("dA", "f_watch"))
        )
        val dealA = seasonA.deals.first()

        // Secret about unrelated third faction f_mages must NOT expose Watch's deal in Season A
        val unrelatedFlags = JSONObject()
        NpcGossipEngine.setWorldSecrets(
            unrelatedFlags,
            listOf(
                WorldSecret(
                    id = "sec_mages",
                    kind = SecretKind.FACTION_DEAL,
                    summary = "Struck a deal with Mages Guild.",
                    originLocationId = "l1",
                    createdDay = 1,
                    createdMinute = 540,
                    subjectFactionId = "f_mages",
                    knownByNpcIds = setOf("n_watch")
                )
            )
        )
        assertFalse(BetrayalEngine.isDealExposed(unrelatedFlags, listOf(watchNpc), dealA, seasonA))

        // Secret about competing rival f_syndicate MUST expose Watch's deal in Season A
        val rivalFlags = JSONObject()
        NpcGossipEngine.setWorldSecrets(
            rivalFlags,
            listOf(
                WorldSecret(
                    id = "sec_synd",
                    kind = SecretKind.FACTION_DEAL,
                    summary = "Struck a deal with Syndicate.",
                    originLocationId = "l1",
                    createdDay = 1,
                    createdMinute = 540,
                    subjectFactionId = "f_syndicate",
                    knownByNpcIds = setOf("n_watch")
                )
            )
        )
        assertTrue(BetrayalEngine.isDealExposed(rivalFlags, listOf(watchNpc), dealA, seasonA))
    }

    @Test
    fun heistVaultUnlocksViaChatActionKeywordsAndStealthRoll() = runBlocking {
        val env = newEnv()
        val cid = "audit_fix_13"
        val sheet = DndData.buildCharacterSheet(
            name = "Shade",
            baseClass = "Rogue",
            baseRace = "Human",
            level = 4,
            background = "Criminal"
        )
        env.dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 1200))
        env.repo.saveCharacterSheet(cid, sheet)
        val rt = EpisodeRunner.startEpisode(env.repo, cid, BuiltInEpisodeSkeletons.HEIST_INFILTRATION_SKELETON)

        val engine = TurnEngine(env.repo)
        val result = engine.executeTurn(
            campaignId = cid,
            playerInput = "I pick the vault lock",
            sheet = sheet,
            rollRandom = object : Random() {
                override fun nextBits(bitCount: Int): Int = 0
                override fun nextInt(from: Int, until: Int): Int = until - 1 // guaranteed nat 20
            },
            llmGenerate = { _, _ -> "unused" }
        )
        assertTrue("Expected heist vault rule to fire deterministically", result.narrationText.isNotBlank())
        val afterRt = NestedFlagsCodec.getActiveEpisode(JSONObject(env.dao.getState(cid)!!.flags))!!
        assertEquals("EXTRACT", afterRt.stage)
        val vaultId = rt.locationBindings.getValue("secure_vault")
        assertTrue(env.dao.getEdges(cid).filter { it.toId == vaultId }.all { !it.locked })
    }

    @Test
    fun worldSlotBinderNeverBindsLeadGiverToCaptiveSlotAndSyncsPreboundStatus() = runBlocking {
        val env = newEnv()
        val cid = "audit_fix_14"
        val dao = env.dao
        dao.saveState(StoryStateEntity(campaignId = cid, schemaVersion = 2, day = 1, minuteOfDay = 540))
        dao.saveLocation(LocationEntity("${cid}_l1", cid, "L1", "Oakhaven", visited = true))
        dao.saveFaction(FactionEntity("${cid}_f1", cid, "F1", "Watch", standing = 0, influence = "Moderate", goals = "Rescue captive"))
        val leadNpc = NpcEntity("${cid}_lead", cid, "N1", "Captain Helga", factionId = "${cid}_f1", homeLocationId = "${cid}_l1", lastSeenLocationId = "${cid}_l1", status = "ALIVE")
        val scoutNpc = NpcEntity("${cid}_scout", cid, "N2", "Tom Scout", factionId = "${cid}_f1", homeLocationId = "${cid}_l1", lastSeenLocationId = "${cid}_l1", status = "ALIVE")
        dao.saveNpc(leadNpc)
        dao.saveNpc(scoutNpc)

        val season = FactionSeasonState(
            seasonId = "s_rescue",
            factionId = "${cid}_f1",
            leadNpcId = leadNpc.id,
            leadLocationId = "${cid}_l1"
        )
        val skeleton = BuiltInEpisodeSkeletons.EXTRACT_RESCUE_SKELETON
        val captiveSlot = skeleton.castSlots.first { it.roleTag.equals("captive", ignoreCase = true) || !it.initialState.equals("ALIVE", ignoreCase = true) }
        val prebound = WorldSlotBinder.bindForSeasonStep(env.repo, cid, season, skeleton)
        assertTrue(
            "Lead giver must never be bound to captive/non-ALIVE slot",
            prebound.cast[captiveSlot.slotId] != leadNpc.id
        )

        // Verify startEpisode syncs prebound NPC entity status to match cast slot initialState
        val forcedPrebound = PreboundSlots(cast = mapOf(captiveSlot.slotId to scoutNpc.id))
        EpisodeRunner.startEpisode(env.repo, cid, skeleton, prebound = forcedPrebound)
        val expectedStatus = EpisodeRunner.mapNpcStateToEntityStatus(captiveSlot.initialState)
        assertEquals(expectedStatus, dao.getNpcs(cid).first { it.id == scoutNpc.id }.status)
    }
}
