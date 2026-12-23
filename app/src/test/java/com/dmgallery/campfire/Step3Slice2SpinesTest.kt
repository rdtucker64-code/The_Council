package com.dmgallery.campfire

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Step3Slice2SpinesTest {

    private fun newRepo(): Triple<StoryRepository, InMemoryStoryDao, InMemoryCharacterDao> {
        val storyDao = InMemoryStoryDao()
        val charDao = InMemoryCharacterDao()
        val repo = StoryRepository(
            storyDao = storyDao,
            kbDao = InMemoryKbEntryDao(),
            campaignDao = InMemoryCampaignDao(),
            characterDao = charDao,
            relationDao = InMemoryRelationDao(),
            settlementDao = InMemorySettlementDao()
        )
        return Triple(repo, storyDao, charDao)
    }

    private val FORBIDDEN_META_REGEX = Regex(
        "\\b(episodes?|seasons?|arcs?|acts?|agendas?)\\b",
        RegexOption.IGNORE_CASE
    )

    @Test
    fun allFiveBuiltInSkeletonsPassValidatorSolvabilityAndFallbackLeakChecks() {
        assertEquals(5, BuiltInEpisodeSkeletons.ALL.size)
        assertEquals(
            listOf(
                "murder_mystery_closed_circle",
                "clear_site",
                "extract_rescue",
                "heist_infiltration",
                "outpost_defense"
            ),
            BuiltInEpisodeSkeletons.ALL.map { it.skeletonId }
        )

        for (skeleton in BuiltInEpisodeSkeletons.ALL) {
            val validation = EpisodeSkeletonValidator.validate(skeleton)
            assertTrue(
                "Skeleton '${skeleton.skeletonId}' failed validation: ${validation.errors}",
                validation.valid
            )
            assertTrue(
                "Skeleton '${skeleton.skeletonId}' must have a non-empty witness trace",
                validation.witnessTrace.isNotEmpty()
            )

            // Every ClockPhase must preserve world clock (startMinuteOfDay == null)
            skeleton.modules.filterIsInstance<MechanicModuleSpec.ClockPhase>().forEach { cp ->
                assertEquals(
                    "Skeleton '${skeleton.skeletonId}' ClockPhase must keep startMinuteOfDay == null",
                    null,
                    cp.startMinuteOfDay
                )
            }

            // Round-trip JSON codec check (covers SiteClear, WaveDefense, GRANT_XP)
            val roundTripped = EpisodeSkeleton.fromJson(skeleton.toJson())
            assertNotNull("Skeleton '${skeleton.skeletonId}' must round-trip via JSON", roundTripped)
            val rtValidation = EpisodeSkeletonValidator.validate(roundTripped!!)
            assertTrue(
                "Round-tripped '${skeleton.skeletonId}' failed validation: ${rtValidation.errors}",
                rtValidation.valid
            )

            // Fallback texts must never contain forbidden meta terms
            for (tf in skeleton.allTextFields()) {
                assertFalse(
                    "Fallback for '${skeleton.skeletonId}.${tf.id}' leaked meta term: ${tf.defaultFallback}",
                    FORBIDDEN_META_REGEX.containsMatchIn(tf.defaultFallback)
                )
            }
        }
    }

    @Test
    fun clearSiteSkeletonIdealAndDefeatPathsZeroLlm() = runBlocking {
        // 1. Ideal path: move to infested_site -> combat victory -> SUCCESS (+2 standing, +60g, +150 XP)
        run {
            val (repo, storyDao, _) = newRepo()
            val cid = "s32_clear_ideal"
            repo.saveCharacterSheet(cid, CharacterSheet(name = "Vanguard", gold = 10, xp = 50))
            val rt = EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.CLEAR_SITE_SKELETON)

            val siteLocId = rt.locationBindings.getValue("infested_site")
            assertTrue(repo.movePlayerTo(cid, siteLocId))

            val combatRes = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.CombatEnded(victory = true))
            assertTrue(combatRes.episodeEnded)
            assertEquals(OutcomeTier.SUCCESS, combatRes.resolvedOutcome)

            val patron = storyDao.getFactions(cid).first { it.id == rt.factionBindings.getValue("patron_faction") }
            assertEquals(2, patron.standing)
            val sheet = repo.getCharacterSheet(cid)!!
            assertEquals(70, sheet.gold)
            assertEquals(200, sheet.xp)
        }

        // 2. Defeat path: combat defeat -> FAIL (-1 patron, +1 rival)
        run {
            val (repo, storyDao, _) = newRepo()
            val cid = "s32_clear_defeat"
            val rt = EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.CLEAR_SITE_SKELETON)
            repo.movePlayerTo(cid, rt.locationBindings.getValue("infested_site"))

            val combatRes = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.CombatEnded(victory = false, fled = false))
            assertTrue(combatRes.episodeEnded)
            assertEquals(OutcomeTier.FAIL, combatRes.resolvedOutcome)

            assertEquals(-1, storyDao.getFactions(cid).first { it.id == rt.factionBindings.getValue("patron_faction") }.standing)
            assertEquals(1, storyDao.getFactions(cid).first { it.id == rt.factionBindings.getValue("rival_faction") }.standing)
        }
    }

    @Test
    fun extractRescueSkeletonUntieSuccessAndDeadlineTimeoutPathsZeroLlm() = runBlocking {
        // 1. Untie success path via keyword rule at hazard_point
        run {
            val (repo, storyDao, _) = newRepo()
            val cid = "s32_rescue_win"
            repo.saveCharacterSheet(cid, CharacterSheet(name = "Scout", gold = 5, xp = 100))
            val rt = EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.EXTRACT_RESCUE_SKELETON)

            val hazardLocId = rt.locationBindings.getValue("hazard_point")
            repo.movePlayerTo(cid, hazardLocId)

            val untieRes = EpisodeRunner.dispatch(
                repo,
                cid,
                EpisodeEvent.PlayerAction(actionTag = "FREE_CHAT", rawText = "I rush up and untie the captive right now")
            )
            assertTrue("free_captive" in untieRes.firedRuleIds)
            assertTrue(untieRes.episodeEnded)
            assertEquals(OutcomeTier.SUCCESS, untieRes.resolvedOutcome)

            val finalRt = NestedFlagsCodec.getActiveEpisode(JSONObject(storyDao.getState(cid)!!.flags))!!
            assertEquals("RESCUED", finalRt.npcStates["captive"])
            assertEquals(2, storyDao.getFactions(cid).first { it.id == rt.factionBindings.getValue("ally_faction") }.standing)
            val sheet = repo.getCharacterSheet(cid)!!
            assertEquals(75, sheet.gold)
            assertEquals(275, sheet.xp)
        }

        // 2. Deadline timeout path via real advanceTime
        run {
            val (repo, storyDao, _) = newRepo()
            val cid = "s32_rescue_timeout"
            val rt = EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.EXTRACT_RESCUE_SKELETON)

            val timeRes = repo.advanceTime(cid, "wait", minutesOverride = 130, allowInterruptions = true)
            assertTrue(timeRes.interrupted)
            assertEquals(120, timeRes.deltaMinutes)

            val finalRt = NestedFlagsCodec.getActiveEpisode(JSONObject(storyDao.getState(cid)!!.flags))!!
            assertTrue(finalRt.completed)
            assertEquals(OutcomeTier.UNCHECKED, finalRt.resolvedOutcome)
            assertEquals("DEAD", finalRt.npcStates["captive"])
            assertEquals("DEAD", storyDao.getNpcs(cid).first { it.id == rt.castBindings.getValue("captive") }.status)
            assertEquals(-1, storyDao.getFactions(cid).first { it.id == rt.factionBindings.getValue("ally_faction") }.standing)
            assertEquals(1, storyDao.getFactions(cid).first { it.id == rt.factionBindings.getValue("captor_faction") }.standing)
        }
    }

    @Test
    fun heistInfiltrationSkeletonStealthAndHighAlertPathsZeroLlm() = runBlocking {
        // 1. Stealth success path: pass stealth -> vault unlocks -> enter vault -> take strongbox -> return to outer_entry -> SUCCESS
        run {
            val (repo, storyDao, _) = newRepo()
            val cid = "s32_heist_win"
            repo.saveCharacterSheet(cid, CharacterSheet(name = "Shadow", gold = 20, xp = 100))
            val rt = EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.HEIST_INFILTRATION_SKELETON)

            val vaultId = rt.locationBindings.getValue("secure_vault")
            val entryId = rt.locationBindings.getValue("outer_entry")
            assertTrue("Vault must start locked", storyDao.getEdges(cid).filter { it.toId == vaultId }.all { it.locked })

            val stealthRes = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.RollResolved("stealth", "Stealth", 14, passed = true))
            assertTrue("heist_unlock_vault" in stealthRes.firedRuleIds)
            assertTrue("Vault must unlock after stealth pass", storyDao.getEdges(cid).filter { it.toId == vaultId }.all { !it.locked })

            repo.movePlayerTo(cid, vaultId)
            val grabRes = EpisodeRunner.dispatch(
                repo,
                cid,
                EpisodeEvent.PlayerAction(actionTag = "FREE_CHAT", rawText = "I quietly take the strongbox from the shelf")
            )
            assertTrue("heist_take_prize" in grabRes.firedRuleIds)
            assertTrue(repo.getCharacterSheet(cid)!!.inventory.any { it.name.equals("Vault Prize", ignoreCase = true) })

            assertTrue(repo.movePlayerTo(cid, entryId))
            val finalRt = NestedFlagsCodec.getActiveEpisode(JSONObject(storyDao.getState(cid)!!.flags))!!
            assertTrue(finalRt.completed)
            assertEquals(OutcomeTier.SUCCESS, finalRt.resolvedOutcome)
            assertEquals(2, storyDao.getFactions(cid).first { it.id == rt.factionBindings.getValue("client_faction") }.standing)
            assertEquals(-1, storyDao.getFactions(cid).first { it.id == rt.factionBindings.getValue("target_faction") }.standing)
            val sheet = repo.getCharacterSheet(cid)!!
            assertEquals(120, sheet.gold)
            assertEquals(300, sheet.xp)
        }

        // 2. High-alert fail path: two failed stealth rolls push alert to 3 -> alarm threshold ends in FAIL
        run {
            val (repo, storyDao, _) = newRepo()
            val cid = "s32_heist_alarm"
            val rt = EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.HEIST_INFILTRATION_SKELETON)

            val fail1 = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.RollResolved("stealth", "Stealth", 14, passed = false))
            assertFalse(fail1.episodeEnded)
            val fail2 = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.RollResolved("stealth", "Stealth", 14, passed = false))
            assertTrue(fail2.episodeEnded)
            assertEquals(OutcomeTier.FAIL, fail2.resolvedOutcome)

            val finalRt = NestedFlagsCodec.getActiveEpisode(JSONObject(storyDao.getState(cid)!!.flags))!!
            assertEquals("true", finalRt.episodeFlags["alarm_raised"])
            assertEquals(-2, storyDao.getFactions(cid).first { it.id == rt.factionBindings.getValue("target_faction") }.standing)
        }
    }

    @Test
    fun outpostDefenseSkeletonHoldUntilDawnAndBreachFailPathsZeroLlm() = runBlocking {
        // 1. Hold path: CLOSED_CIRCLE, long rest blocked, fortify gate, clear all 3 waves -> SUCCESS
        run {
            val (repo, storyDao, _) = newRepo()
            val cid = "s32_outpost_win"
            repo.saveCharacterSheet(cid, CharacterSheet(name = "Warden", gold = 10, xp = 100))
            val rt = EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.OUTPOST_DEFENSE_SKELETON)
            assertEquals(EpisodeIsolationMode.CLOSED_CIRCLE, rt.isolationMode)

            val st = storyDao.getState(cid)!!
            val elig = WorldClockEngine.checkRestEligibility(JSONObject(st.flags), st.day, st.minuteOfDay, isLongRest = true)
            assertFalse(elig.allowed)

            val fortRes = EpisodeRunner.dispatch(
                repo,
                cid,
                EpisodeEvent.PlayerAction(actionTag = "FREE_CHAT", rawText = "I barricade the gate with timber beams")
            )
            assertTrue("fortify_outer_gate" in fortRes.firedRuleIds)

            assertFalse(EpisodeRunner.dispatch(repo, cid, EpisodeEvent.CombatEnded(victory = true)).episodeEnded)
            assertFalse(EpisodeRunner.dispatch(repo, cid, EpisodeEvent.CombatEnded(victory = true)).episodeEnded)
            val wave3 = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.CombatEnded(victory = true))
            assertTrue(wave3.episodeEnded)
            assertEquals(OutcomeTier.SUCCESS, wave3.resolvedOutcome)

            assertEquals(2, storyDao.getFactions(cid).first { it.id == rt.factionBindings.getValue("garrison_faction") }.standing)
            assertEquals(-1, storyDao.getFactions(cid).first { it.id == rt.factionBindings.getValue("raider_faction") }.standing)
            val sheet = repo.getCharacterSheet(cid)!!
            assertEquals(100, sheet.gold)
            assertEquals(325, sheet.xp)
        }

        // 2. Breach fail path: 2 combat defeats reach maxBreaches (2) -> FAIL
        run {
            val (repo, storyDao, _) = newRepo()
            val cid = "s32_outpost_breach"
            val rt = EpisodeRunner.startEpisode(repo, cid, BuiltInEpisodeSkeletons.OUTPOST_DEFENSE_SKELETON)

            assertFalse(EpisodeRunner.dispatch(repo, cid, EpisodeEvent.CombatEnded(victory = false, fled = false)).episodeEnded)
            val breach2 = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.CombatEnded(victory = false, fled = false))
            assertTrue(breach2.episodeEnded)
            assertEquals(OutcomeTier.FAIL, breach2.resolvedOutcome)
            assertEquals(-2, storyDao.getFactions(cid).first { it.id == rt.factionBindings.getValue("garrison_faction") }.standing)
            assertEquals(1, storyDao.getFactions(cid).first { it.id == rt.factionBindings.getValue("raider_faction") }.standing)
        }
    }

    @Test
    fun endEpisodeGrantsQuestXpAndGoldStrictlyOnceViaRewardGrantedGuard() = runBlocking {
        val (repo, storyDao, _) = newRepo()
        val cid = "s32_reward_once"
        repo.saveCharacterSheet(cid, CharacterSheet(name = "Hero", gold = 10, xp = 100))

        storyDao.saveQuest(
            QuestEntity(
                id = "q_bounty",
                campaignId = cid,
                rosterId = "Q1",
                title = "Clear the Mill",
                status = "OFFERED",
                rewardXp = 300,
                rewardGold = 50,
                rewardItems = "[\"Silver Badge\"]",
                rewardGranted = false
            )
        )

        val rt = EpisodeRunner.startEpisode(
            repo = repo,
            campaignId = cid,
            skeleton = BuiltInEpisodeSkeletons.CLEAR_SITE_SKELETON,
            prebound = PreboundSlots(existingQuestId = "q_bounty")
        )
        repo.movePlayerTo(cid, rt.locationBindings.getValue("infested_site"))
        val res = EpisodeRunner.dispatch(repo, cid, EpisodeEvent.CombatEnded(victory = true))
        assertTrue(res.episodeEnded)

        // Outcome gives +60g & +150 XP; Quest gives +50g, +300 XP, and Silver Badge
        val sheetAfterWin = repo.getCharacterSheet(cid)!!
        assertEquals(120, sheetAfterWin.gold)
        assertEquals(550, sheetAfterWin.xp)
        assertEquals(1, sheetAfterWin.inventory.firstOrNull { it.name == "Silver Badge" }?.qty)
        val questAfterWin = storyDao.getQuests(cid).first { it.id == "q_bounty" }
        assertTrue("Quest rewardGranted must flip to true", questAfterWin.rewardGranted)
        assertEquals("DONE", questAfterWin.status)

        // Attempt a duplicate END_EPISODE call on the completed episode -> must be a strict no-op
        EpisodeRunner.applyWorldEffectsForActiveEpisode(
            repo,
            cid,
            listOf(WorldEffectSpec(WorldEffectKind.END_EPISODE, value = OutcomeTier.SUCCESS.name))
        )
        val sheetAfterDup = repo.getCharacterSheet(cid)!!
        assertEquals(120, sheetAfterDup.gold)
        assertEquals(550, sheetAfterDup.xp)
        assertEquals(1, sheetAfterDup.inventory.firstOrNull { it.name == "Silver Badge" }?.qty)
    }

    @Test
    fun episodeSlotFillerPreservesUpTo480CharsOfWorldContextOnWordBoundary() {
        val mediumContext = buildString {
            append("Oakhaven is a rain-slicked harbor town ruled by the Oakhaven Watch. ")
            append("The Dockside Syndicate has been bribing customs clerks and seizing warehouses along the north pier. ")
            append("Merchants fear open street fights after dusk, while fishermen whisper that the beacon tower ")
            append("was darkened on purpose three nights ago to let unmarked barges slip past the breakwater.")
        }
        assertTrue("Test context must exceed old 280-char cap", mediumContext.length in 320..470)

        val promptMedium = EpisodeSlotFiller.buildBatchPrompt(
            batchName = "Test",
            fields = listOf(BuiltInEpisodeSkeletons.CLEAR_SITE_SKELETON.titleField),
            worldContext = mediumContext
        )
        assertTrue(
            "480-char worldContext cap must preserve full 350+ char context without truncating at 280",
            promptMedium.contains(mediumContext)
        )

        val longContext = (1..45).joinToString(" ") { "Harborword$it" }
        assertTrue(longContext.length > 520)
        val promptLong = EpisodeSlotFiller.buildBatchPrompt(
            batchName = "Test",
            fields = listOf(BuiltInEpisodeSkeletons.CLEAR_SITE_SKELETON.titleField),
            worldContext = longContext
        )
        val ctxLine = promptLong.lines().first { it.startsWith("WORLD CONTEXT: ") }.removePrefix("WORLD CONTEXT: ")
        assertTrue("Trimmed context must be <= 480 chars (was ${ctxLine.length})", ctxLine.length <= 480)
        assertTrue("Trimmed context must exceed old 280-char cap (was ${ctxLine.length})", ctxLine.length > 400)
        // Word-boundary check: the final token must be a complete "HarborwordN" token, never a cut fragment
        val lastToken = ctxLine.trim().substringAfterLast(' ')
        assertTrue(
            "Must trim cleanly on word boundary without cutting mid-word (got '$lastToken')",
            Regex("^Harborword\\d+$").matches(lastToken)
        )
    }
}
