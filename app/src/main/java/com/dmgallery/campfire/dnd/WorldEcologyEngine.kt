package com.dmgallery.campfire

import org.json.JSONObject

// =========================================================================
// Step 3 (Slice 3.4): WorldEcologyEngine
// Single daily world-tick entry point replacing advanceTime's legacy
// tickBackgroundArcClocks loop. Pauses cleanly during CLOSED_CIRCLE without
// advancing lastEcologyTickDay, catches up crossed days once open-world play
// resumes, ticks legacy ArcMetaSpec arcs once per day, and advances ignored
// faction leads & cooldowns.
// =========================================================================

object WorldEcologyEngine {

    suspend fun tickUpToDay(
        repo: StoryRepository,
        campaignId: String,
        newDay: Int
    ): List<String> {
        val initialState = repo.getState(campaignId) ?: return emptyList()
        val initialFlags = runCatching { JSONObject(initialState.flags) }.getOrNull() ?: JSONObject()

        // Pause world ecology during CLOSED_CIRCLE without advancing lastEcologyTickDay
        if (EpisodeRunner.isClosedCircleActive(initialFlags)) {
            return emptyList()
        }

        val storedLastDay = NestedFlagsCodec.getLastEcologyTickDay(initialFlags)
        val startFromDay = if (storedLastDay > 0) storedLastDay else 1
        if (newDay <= startFromDay) {
            return emptyList()
        }

        val notes = mutableListOf<String>()
        for (day in (startFromDay + 1)..newDay) {
            // 0. Decay non-permanent minor consequence events (at most +1 per NPC per daily tick)
            repo.applyEventDecayForDay(campaignId, day)

            // 1. Tick legacy ArcMetaSpec background clocks exactly once per crossed day
            val legacyNotes = NestedArcEngine.tickBackgroundArcClocks(repo, campaignId, day)
            notes.addAll(legacyNotes)

            // 2. Check active FactionSeasonState interlude deadlines (ignored leads advance unopposed)
            val dayState = repo.getState(campaignId) ?: continue
            val dayFlags = runCatching { JSONObject(dayState.flags) }.getOrNull() ?: JSONObject()
            val seasons = NestedFlagsCodec.getFactionSeasons(dayFlags)
            val expiredSeasons = seasons.filter {
                it.status == SeasonStatus.ACTIVE &&
                    it.activeEpisodeId.isBlank() &&
                    it.leadDeadlineDay in 1..day
            }

            for (season in expiredSeasons) {
                // Unchecked lead: fail the ignored lead quest and advance faction unopposed atomically
                repo.runAtomicTransaction(campaignId) {
                    if (season.leadQuestId.isNotBlank()) {
                        repo.getQuests(campaignId)
                            .firstOrNull { it.id == season.leadQuestId && it.status != "DONE" }
                            ?.let { repo.saveQuest(it.copy(status = "FAILED")) }
                        repo.getQuestSteps(campaignId)
                            .filter { it.questId == season.leadQuestId && it.status != "DONE" }
                            .forEach { repo.saveQuestStep(it.copy(status = "SKIPPED")) }
                    }
                    val latest = repo.getState(campaignId) ?: return@runAtomicTransaction
                    val fl = runCatching { JSONObject(latest.flags) }.getOrNull() ?: JSONObject()
                    val list = NestedFlagsCodec.getFactionSeasons(fl)
                    val idx = list.indexOfFirst { it.seasonId == season.seasonId }
                    if (idx >= 0) {
                        list[idx] = list[idx].copy(
                            status = SeasonStatus.RESOLVED,
                            completedDay = day,
                            failureDeltaApplied = true
                        )
                        NestedFlagsCodec.setFactionSeasons(fl, list)
                    }
                    val ledger = NestedFlagsCodec.getFactionEcologyLedger(fl)
                    val prev = ledger[season.factionId] ?: FactionEcologyLedgerEntry(season.factionId)
                    ledger[season.factionId] = prev.copy(cooldownUntilDay = day + SeasonEngine.FACTION_SEASON_COOLDOWN_DAYS)
                    NestedFlagsCodec.setFactionEcologyLedger(fl, ledger)
                    repo.saveStateLocked(campaignId, latest.copy(flags = fl.toString()))
                }
                val fact = NestedArcEngine.applyWorldMutation(repo, campaignId, season.leadQuestId, season.onFailure)
                if (fact.isNotBlank()) notes.add(fact)
                if (season.factionId.isNotBlank()) {
                    SeasonEngine.markDormantIfDefeatedWeak(repo, campaignId, season.factionId)
                }
            }

            // 3. Replenish up to MAX_CONCURRENT_SEASONS for eligible non-dormant factions past cooldown
            SeasonEngine.ensureInitialSeasons(repo, campaignId, currentDayOverride = day)
        }

        // Persist lastEcologyTickDay only after a real (non-skipped) tick
        repo.withStateLock(campaignId) {
            val latest = repo.getState(campaignId) ?: return@withStateLock
            val fl = runCatching { JSONObject(latest.flags) }.getOrNull() ?: JSONObject()
            if (!EpisodeRunner.isClosedCircleActive(fl)) {
                NestedFlagsCodec.setLastEcologyTickDay(fl, newDay)
                repo.saveStateLocked(campaignId, latest.copy(flags = fl.toString()))
            }
        }
        return notes
    }
}
