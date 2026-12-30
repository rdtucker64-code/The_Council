package com.dmgallery.campfire

import org.json.JSONObject
import java.util.UUID

// =========================================================================
// Step 3 (Slice 3.4): SeasonEngine
// Open-world faction goals, deterministic slot binding, free side-switching,
// double-dealing & betrayal discovery, and multi-venture progression.
// Zero branches on skeletonId, episodeId, or fixture names.
// =========================================================================

data class DerivedFactionGoal(
    val agendaKind: FactionAgendaKind,
    val rivalFactionId: String,
    val targetSettlementName: String,
    val skeletonIds: List<String>
)

object FactionGoalDeriver {

    private fun normalizeName(raw: String): String =
        raw.trim().lowercase()
            .replace(Regex("^(?:the\\s+)?(?:town|city|village|settlement|outpost|order|guild|house)\\s+of\\s+"), "")
            .replace(Regex("^the\\s+"), "")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()

    fun derive(
        faction: FactionEntity,
        allFactions: List<FactionEntity>,
        settlements: List<SettlementEntity>,
        targetEpisodes: Int = SeasonEngine.DEFAULT_SEASON_EPISODES
    ): DerivedFactionGoal {
        val count = targetEpisodes.coerceIn(SeasonEngine.MIN_SEASON_EPISODES, SeasonEngine.MAX_SEASON_EPISODES)
        val combinedText = "${faction.goals} ${faction.ideology} ${faction.rivals}".lowercase()

        val agendaKind = when {
            Regex("\\b(seize|take|conquer|capture|control|claim|expand|overthrow|annex)\\b").containsMatchIn(combinedText) ->
                FactionAgendaKind.SEIZE_CONTROL
            Regex("\\b(purge|cleanse|drive\\s+out|destroy|hunt|clear|rid|exterminate|defend)\\b").containsMatchIn(combinedText) ->
                FactionAgendaKind.PURGE_THREAT
            Regex("\\b(smuggl|blackmail|spy|shadow|steal|heist|bribe|infiltrat|secret|scheme|syndicate)\\b").containsMatchIn(combinedText) ->
                FactionAgendaKind.SHADOW_LEVERAGE
            else -> FactionAgendaKind.CONSOLIDATE_POWER
        }

        // Match rival from FactionEntity.rivals free text with normalized fallback
        val otherFactions = allFactions.filter { it.id != faction.id }
        val rivalsText = faction.rivals.trim()
        val normRivals = normalizeName(rivalsText)
        val matchedRival = if (rivalsText.isNotBlank()) {
            otherFactions.firstOrNull { f ->
                rivalsText.contains(f.name, ignoreCase = true) ||
                    f.name.equals(rivalsText, ignoreCase = true)
            } ?: otherFactions.firstOrNull { f ->
                val nf = normalizeName(f.name)
                nf.length >= 3 && (normRivals.contains(nf) || nf.contains(normRivals))
            }
        } else null
        val rivalFaction = matchedRival ?: otherFactions.firstOrNull()

        // Match target settlement from goals text or pick a rival/uncontrolled settlement
        // Prefer ID links (controllingFactionId) before falling back to legacy name strings.
        val normGoals = normalizeName(faction.goals)
        val matchedSettlement = settlements.firstOrNull { s ->
            faction.goals.contains(s.name, ignoreCase = true) ||
                (normalizeName(s.name).let { ns -> ns.length >= 3 && normGoals.contains(ns) })
        } ?: settlements.firstOrNull { s ->
            rivalFaction != null && (
                (s.controllingFactionId.isNotBlank() && s.controllingFactionId == rivalFaction.id) ||
                    (s.controllingFactionId.isBlank() && s.controllingFaction.equals(rivalFaction.name, ignoreCase = true))
                )
        } ?: settlements.firstOrNull { s ->
            if (s.controllingFactionId.isNotBlank()) s.controllingFactionId != faction.id
            else !s.controllingFaction.equals(faction.name, ignoreCase = true)
        } ?: settlements.firstOrNull()

        val basePool = when (agendaKind) {
            FactionAgendaKind.SEIZE_CONTROL -> listOf("clear_site", "heist_infiltration", "outpost_defense", "extract_rescue")
            FactionAgendaKind.PURGE_THREAT -> listOf("clear_site", "extract_rescue", "outpost_defense", "heist_infiltration")
            FactionAgendaKind.SHADOW_LEVERAGE -> listOf("murder_mystery_closed_circle", "heist_infiltration", "extract_rescue", "clear_site")
            FactionAgendaKind.CONSOLIDATE_POWER -> listOf("extract_rescue", "clear_site", "outpost_defense", "heist_infiltration")
        }
        val availableIds = BuiltInEpisodeSkeletons.ALL.map { it.skeletonId }.toSet()
        val validPool = basePool.filter { it in availableIds }.ifEmpty { availableIds.toList() }
        val chosen = (0 until count).map { idx -> validPool[idx % validPool.size] }

        return DerivedFactionGoal(
            agendaKind = agendaKind,
            rivalFactionId = rivalFaction?.id.orEmpty(),
            targetSettlementName = matchedSettlement?.name.orEmpty(),
            skeletonIds = chosen
        )
    }
}

object WorldSlotBinder {

    suspend fun bindForSeasonStep(
        repo: StoryRepository,
        campaignId: String,
        season: FactionSeasonState,
        skeleton: EpisodeSkeleton
    ): PreboundSlots {
        val dao = repo
        val allLocs = dao.getLocations(campaignId)
        val allFactions = dao.getFactions(campaignId)
        val allNpcs = dao.getNpcs(campaignId)

        val locMap = LinkedHashMap<String, String>()
        val firstLocSlot = skeleton.locationSlots.firstOrNull()?.slotId.orEmpty()
        val leadLoc = allLocs.firstOrNull { it.id == season.leadLocationId }
            ?: allLocs.firstOrNull { !EpisodeTownMap.isExteriorLocation(it) }
        if (firstLocSlot.isNotBlank() && leadLoc != null) {
            locMap[firstLocSlot] = leadLoc.id
        }

        val facMap = LinkedHashMap<String, String>()
        val patronExists = allFactions.any { it.id == season.factionId }
        val rivalExists = season.rivalFactionId.isNotBlank() && allFactions.any { it.id == season.rivalFactionId }
        skeleton.factionSlots.getOrNull(0)?.let { slot ->
            if (patronExists) facMap[slot.slotId] = season.factionId
        }
        skeleton.factionSlots.getOrNull(1)?.let { slot ->
            if (rivalExists) facMap[slot.slotId] = season.rivalFactionId
        }

        // Bind eligible ALIVE open-world NPCs (preferring recurringNpcIds and faction members; never DEAD/MISSING)
        val castMap = LinkedHashMap<String, String>()
        val usedNpcIds = HashSet<String>()
        val aliveNpcs = allNpcs.filter { it.status.equals("ALIVE", ignoreCase = true) }

        val preferredLeadNpc = aliveNpcs.firstOrNull { it.id == season.leadNpcId }
        val recurringAlive = season.recurringNpcIds.mapNotNull { id -> aliveNpcs.firstOrNull { it.id == id } }
        val patronNpcs = aliveNpcs.filter { it.factionId == season.factionId }
        val rivalNpcs = if (season.rivalFactionId.isNotBlank()) aliveNpcs.filter { it.factionId == season.rivalFactionId } else emptyList()

        for (slot in skeleton.castSlots) {
            if (slot.significance == SignificanceTier.BACKGROUND && slot.hiddenAttributes.isNotEmpty()) continue
            val boundFactionId = facMap[slot.factionSlot].orEmpty()
            val canHoldLeadGiver = slot.initialState.equals("ALIVE", ignoreCase = true) &&
                !slot.roleTag.equals("captive", ignoreCase = true)
            val candidate = when {
                canHoldLeadGiver && boundFactionId == season.factionId &&
                    preferredLeadNpc != null && preferredLeadNpc.id !in usedNpcIds ->
                    preferredLeadNpc
                boundFactionId == season.factionId ->
                    (recurringAlive + patronNpcs).firstOrNull {
                        it.id !in usedNpcIds &&
                            it.factionId == season.factionId &&
                            (canHoldLeadGiver || it.id != season.leadNpcId)
                    }
                boundFactionId == season.rivalFactionId && season.rivalFactionId.isNotBlank() ->
                    (recurringAlive + rivalNpcs).firstOrNull { it.id !in usedNpcIds && it.factionId == season.rivalFactionId }
                else -> null
            }
            if (candidate != null) {
                castMap[slot.slotId] = candidate.id
                usedNpcIds.add(candidate.id)
            }
        }

        return PreboundSlots(
            locations = locMap,
            factions = facMap,
            cast = castMap,
            existingQuestId = season.leadQuestId
        )
    }
}

object BetrayalEngine {

    const val BETRAYAL_STANDING_PENALTY = -4

    /**
     * Registers a patron or rival side-deal on [seasonId]. If [isPublic] is true or awake bystanders
     * share [locationId], records a [SecretKind.FACTION_DEAL] secret via [NpcGossipEngine.recordRoomEvent]
     * so gossip can expose double-dealing later.
     */
    suspend fun registerDeal(
        repo: StoryRepository,
        campaignId: String,
        seasonId: String,
        factionId: String,
        objectiveTag: String,
        promisedGold: Int,
        promisedItem: String = "",
        locationId: String = "",
        isPublic: Boolean = false,
        excludeNpcIds: Set<String> = emptySet()
    ): FactionDealState? {
        if (seasonId.isBlank() || factionId.isBlank()) return null
        val deal = FactionDealState(
            dealId = "deal_${UUID.randomUUID().toString().take(8)}",
            factionId = factionId.trim(),
            objectiveTag = objectiveTag.trim(),
            promisedGold = promisedGold.coerceAtLeast(0),
            promisedItem = promisedItem.trim(),
            completed = false,
            rewardPaid = false,
            exposed = false
        )
        var savedDeal: FactionDealState? = null
        repo.withStateLock(campaignId) {
            val state = repo.getState(campaignId) ?: return@withStateLock
            val flagsObj = runCatching { JSONObject(state.flags) }.getOrNull() ?: JSONObject()
            val seasons = NestedFlagsCodec.getFactionSeasons(flagsObj)
            val idx = seasons.indexOfFirst { it.seasonId == seasonId }
            if (idx < 0) return@withStateLock
            val cur = seasons[idx]
            val stamped = deal.copy(stepIndex = cur.currentStepIndex)
            seasons[idx] = cur.copy(deals = cur.deals + stamped)
            NestedFlagsCodec.setFactionSeasons(flagsObj, seasons)
            repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))
            savedDeal = stamped
        }
        if (savedDeal == null) return null

        val facName = repo.getFactions(campaignId).firstOrNull { it.id == factionId }?.name ?: "a local faction"
        if (locationId.isNotBlank() && isPublic) {
            NpcGossipEngine.recordRoomEvent(
                repo = repo,
                campaignId = campaignId,
                locationId = locationId,
                kind = SecretKind.FACTION_DEAL,
                summary = "The traveler struck a private deal with $facName.",
                excludeNpcIds = excludeNpcIds,
                subjectFactionId = factionId
            )
        }
        return savedDeal
    }

    /**
     * Deterministically checks whether [deal.factionId] has discovered that the player dealt with or
     * betrayed them for another faction, via either:
     * 1. Any NPC belonging to [deal.factionId] knowing a [SecretKind.FACTION_DEAL] or [SecretKind.BETRAYAL]
     *    secret whose [WorldSecret.subjectFactionId] is a DIFFERENT faction, OR
     * 2. [deal.exposed] already flagged (e.g. failed deception/stealth directly in front of them).
     */
    fun isDealExposed(
        flagsObj: JSONObject,
        allNpcs: List<NpcEntity>,
        deal: FactionDealState,
        season: FactionSeasonState? = null
    ): Boolean {
        if (deal.exposed) return true
        val factionNpcIds = allNpcs
            .filter { it.factionId == deal.factionId && it.isPresentAndTalkable() }
            .map { it.id }
            .toSet()
        if (factionNpcIds.isEmpty()) return false
        val competingFactions: Set<String>? = season?.let { s ->
            (listOf(s.factionId, s.rivalFactionId) + s.deals.map { d -> d.factionId })
                .filter { id -> id.isNotBlank() && id != deal.factionId }
                .toSet()
        }
        val secrets = NpcGossipEngine.getWorldSecrets(flagsObj)
        return secrets.any { sec ->
            (sec.kind == SecretKind.FACTION_DEAL || sec.kind == SecretKind.BETRAYAL) &&
                sec.subjectFactionId.isNotBlank() &&
                sec.subjectFactionId != deal.factionId &&
                (competingFactions == null || sec.subjectFactionId in competingFactions) &&
                sec.knownByNpcIds.any { it in factionNpcIds }
        }
    }
}

object SeasonEngine {

    const val MAX_CONCURRENT_SEASONS = 2
    const val FACTION_SEASON_COOLDOWN_DAYS = 5
    const val DEFAULT_SEASON_EPISODES = 3
    const val MIN_SEASON_EPISODES = 2
    const val MAX_SEASON_EPISODES = 4
    const val DEFAULT_INTERLUDE_DAYS = 4

    /**
     * Seeds up to [MAX_CONCURRENT_SEASONS] active faction goals from the campaign's non-dormant
     * factions whose cooldown has expired. Creates plain-language `OFFERED` lead quests with
     * `deadlineDay = null` and NO `ArcMetaSpec`.
     */
    suspend fun ensureInitialSeasons(
        repo: StoryRepository,
        campaignId: String,
        targetEpisodes: Int = DEFAULT_SEASON_EPISODES,
        currentDayOverride: Int? = null
    ): List<FactionSeasonState> {
        val dao = repo
        val state = dao.getState(campaignId) ?: return emptyList()
        val effectiveDay = currentDayOverride ?: state.day
        val effectiveState = if (state.day == effectiveDay) state else state.copy(day = effectiveDay)
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrNull() ?: JSONObject()
        val existingSeasons = NestedFlagsCodec.getFactionSeasons(flagsObj)
        val activeCount = existingSeasons.count { it.status == SeasonStatus.ACTIVE }
        if (activeCount >= MAX_CONCURRENT_SEASONS) return emptyList()

        val factions = dao.getFactions(campaignId)
        if (factions.isEmpty()) return emptyList()
        val settlements = repo.getSettlements(campaignId)
        val locations = dao.getLocations(campaignId).filter { !EpisodeTownMap.isExteriorLocation(it) }
        val npcs = dao.getNpcs(campaignId).filter { it.status.equals("ALIVE", ignoreCase = true) }
        val ledger = NestedFlagsCodec.getFactionEcologyLedger(flagsObj)
        val activeFactionIds = existingSeasons.filter { it.status == SeasonStatus.ACTIVE }.map { it.factionId }.toSet()

        val eligibleFactions = factions.filter { f ->
            val entry = ledger[f.id]
            f.id !in activeFactionIds &&
                entry?.dormant != true &&
                (entry == null || effectiveDay >= entry.cooldownUntilDay)
        }
        val needed = (MAX_CONCURRENT_SEASONS - activeCount).coerceAtLeast(0)
        if (needed == 0 || eligibleFactions.isEmpty()) return emptyList()

        val created = mutableListOf<FactionSeasonState>()
        for (faction in eligibleFactions.take(needed)) {
            val season = createSeasonForFaction(
                repo = repo,
                campaignId = campaignId,
                state = effectiveState,
                faction = faction,
                allFactions = factions,
                settlements = settlements,
                locations = locations,
                npcs = npcs,
                targetEpisodes = targetEpisodes,
                customLeadTitle = "",
                customLeadLocationId = ""
            )
            created.add(season)
        }

        val accepted = mutableListOf<FactionSeasonState>()
        val skippedQuestIds = mutableListOf<String>()
        if (created.isNotEmpty()) {
            repo.withStateLock(campaignId) {
                val latest = dao.getState(campaignId) ?: return@withStateLock
                val latestFlags = runCatching { JSONObject(latest.flags) }.getOrNull() ?: JSONObject()
                val cur = NestedFlagsCodec.getFactionSeasons(latestFlags)
                var curActiveCount = cur.count { it.status == SeasonStatus.ACTIVE }
                val curActiveFactions = cur.filter { it.status == SeasonStatus.ACTIVE }.map { it.factionId }.toMutableSet()
                for (candidate in created) {
                    if (curActiveCount < MAX_CONCURRENT_SEASONS && candidate.factionId !in curActiveFactions) {
                        cur.add(candidate)
                        curActiveCount++
                        curActiveFactions.add(candidate.factionId)
                        accepted.add(candidate)
                    } else if (candidate.leadQuestId.isNotBlank()) {
                        skippedQuestIds.add(candidate.leadQuestId)
                    }
                }
                if (accepted.isNotEmpty()) {
                    NestedFlagsCodec.setFactionSeasons(latestFlags, cur)
                    repo.saveStateLocked(campaignId, latest.copy(flags = latestFlags.toString()))
                }
            }
            for (qId in skippedQuestIds) {
                dao.getQuests(campaignId).firstOrNull {
                    it.id == qId && (it.status == "LEAD" || it.status == "OFFERED")
                }?.let {
                    dao.saveQuest(it.copy(status = "HIDDEN"))
                }
            }
        }
        return accepted
    }

    /**
     * Starts a new faction-driven campaign thread from a player hook (replaces legacy short-arc expansion).
     */
    suspend fun startSeasonFromHook(
        repo: StoryRepository,
        campaignId: String,
        hookTitle: String,
        hookSummary: String,
        factionName: String = "",
        locationId: String = "",
        targetEpisodes: Int = DEFAULT_SEASON_EPISODES
    ): FactionSeasonState? {
        val dao = repo
        val state = dao.getState(campaignId) ?: StoryStateEntity(campaignId = campaignId, schemaVersion = 2)
        val factions = dao.getFactions(campaignId)
        val matchedFaction = factions.firstOrNull { it.name.equals(factionName.trim(), ignoreCase = true) }
            ?: factions.firstOrNull()
            ?: run {
                val fallbackFac = FactionEntity(
                    id = "${campaignId}_fac_${UUID.randomUUID().toString().take(6)}",
                    campaignId = campaignId,
                    rosterId = "F_HOOK",
                    name = factionName.ifBlank { "Local Interest" },
                    goals = hookSummary.ifBlank { hookTitle }
                )
                dao.saveFaction(fallbackFac)
                fallbackFac
            }
        val settlements = repo.getSettlements(campaignId)
        val locations = dao.getLocations(campaignId).filter { !EpisodeTownMap.isExteriorLocation(it) }
        val npcs = dao.getNpcs(campaignId).filter { it.status.equals("ALIVE", ignoreCase = true) }

        val season = createSeasonForFaction(
            repo = repo,
            campaignId = campaignId,
            state = state,
            faction = matchedFaction,
            allFactions = dao.getFactions(campaignId),
            settlements = settlements,
            locations = locations,
            npcs = npcs,
            targetEpisodes = targetEpisodes,
            customLeadTitle = DndJournal.scrubPlayerMetaTerms(hookTitle),
            customLeadLocationId = locationId
        )

        repo.withStateLock(campaignId) {
            val latest = dao.getState(campaignId) ?: state
            val flagsObj = runCatching { JSONObject(latest.flags) }.getOrNull() ?: JSONObject()
            val cur = NestedFlagsCodec.getFactionSeasons(flagsObj)
            cur.add(season)
            NestedFlagsCodec.setFactionSeasons(flagsObj, cur)
            repo.saveStateLocked(campaignId, latest.copy(flags = flagsObj.toString()))
        }
        return season
    }

    private suspend fun createSeasonForFaction(
        repo: StoryRepository,
        campaignId: String,
        state: StoryStateEntity,
        faction: FactionEntity,
        allFactions: List<FactionEntity>,
        settlements: List<SettlementEntity>,
        locations: List<LocationEntity>,
        npcs: List<NpcEntity>,
        targetEpisodes: Int,
        customLeadTitle: String,
        customLeadLocationId: String
    ): FactionSeasonState {
        val dao = repo
        val derived = FactionGoalDeriver.derive(faction, allFactions, settlements, targetEpisodes)
        val rivalFaction = allFactions.firstOrNull { it.id == derived.rivalFactionId }

        val leadNpc = npcs.firstOrNull { it.factionId == faction.id } ?: npcs.firstOrNull()
        val targetSettlementLocId = settlements
            .firstOrNull { it.name.equals(derived.targetSettlementName, ignoreCase = true) }
            ?.locationId
            .orEmpty()
        val leadLoc = locations.firstOrNull { it.id == customLeadLocationId }
            ?: leadNpc?.let { n -> locations.firstOrNull { it.id == n.lastSeenLocationId.ifBlank { n.homeLocationId } } }
            ?: targetSettlementLocId.takeIf { it.isNotBlank() }?.let { tid -> locations.firstOrNull { it.id == tid } }
            ?: locations.firstOrNull { it.name.equals(derived.targetSettlementName, ignoreCase = true) }
            ?: locations.firstOrNull()

        val seasonId = "sea_${UUID.randomUUID().toString().take(8)}"
        val leadQuestId = "${seasonId}_lead_0"
        val firstSkel = BuiltInEpisodeSkeletons.byId(derived.skeletonIds.firstOrNull().orEmpty())
        val leadTitle = customLeadTitle.ifBlank {
            val placePart = leadLoc?.name?.takeIf { it.isNotBlank() }?.let { " at $it" }.orEmpty()
            DndJournal.scrubPlayerMetaTerms("${faction.name}: Trouble$placePart")
        }
        val leadText = DndJournal.scrubPlayerMetaTerms(
            firstSkel?.hookField?.defaultFallback
                ?: "Word is spreading about ${faction.name}'s latest move."
        )

        // Season lead quests ALWAYS have deadlineDay = null and NO ArcMetaSpec!
        dao.saveQuest(
            QuestEntity(
                id = leadQuestId,
                campaignId = campaignId,
                rosterId = "Q_${seasonId.takeLast(6)}_0",
                title = leadTitle,
                status = "LEAD",
                giverNpcId = leadNpc?.id.orEmpty(),
                targetLocationId = leadLoc?.id.orEmpty(),
                rewardXp = 200,
                rewardGold = 40,
                rewardGranted = false,
                deadlineDay = null,
                deadlineMinute = null
            )
        )
        dao.saveQuestStep(
            QuestStepEntity(
                id = "${leadQuestId}_S1",
                campaignId = campaignId,
                questId = leadQuestId,
                rosterId = "${leadQuestId}_S1",
                idx = 0,
                text = leadText,
                playerText = leadText,
                status = "ACTIVE",
                triggerType = "MANUAL"
            )
        )

        val onSuccess = WorldMutationSpec(
            factionName = faction.name,
            factionInfluenceDelta = 1,
            factionStandingDelta = 2,
            settlementName = derived.targetSettlementName,
            newControllingFaction = if (derived.targetSettlementName.isNotBlank()) faction.name else "",
            worldFactText = "${faction.name} secured their hold${if (derived.targetSettlementName.isNotBlank()) " over ${derived.targetSettlementName}" else ""}."
        )
        val onFailure = WorldMutationSpec(
            factionName = rivalFaction?.name ?: faction.name,
            factionInfluenceDelta = if (rivalFaction != null) 1 else -1,
            factionStandingDelta = if (rivalFaction != null) 0 else -1,
            settlementName = derived.targetSettlementName,
            newControllingFaction = if (derived.targetSettlementName.isNotBlank() && rivalFaction != null) rivalFaction.name else "",
            worldFactText = if (rivalFaction != null) {
                "${rivalFaction.name} gained the upper hand over ${faction.name}${if (derived.targetSettlementName.isNotBlank()) " in ${derived.targetSettlementName}" else ""}."
            } else {
                "${faction.name} suffered a major setback."
            }
        )

        val recurring = listOfNotNull(leadNpc?.id)
        return FactionSeasonState(
            seasonId = seasonId,
            factionId = faction.id,
            rivalFactionId = derived.rivalFactionId,
            agendaKind = derived.agendaKind,
            targetSettlementName = derived.targetSettlementName,
            targetEpisodes = derived.skeletonIds.size.coerceIn(MIN_SEASON_EPISODES, MAX_SEASON_EPISODES),
            currentStepIndex = 0,
            skeletonIds = derived.skeletonIds,
            status = SeasonStatus.ACTIVE,
            leadQuestId = leadQuestId,
            leadLocationId = leadLoc?.id.orEmpty(),
            leadNpcId = leadNpc?.id.orEmpty(),
            leadDeadlineDay = state.day + DEFAULT_INTERLUDE_DAYS,
            activeEpisodeId = "",
            recurringNpcIds = recurring,
            deals = emptyList(),
            onSuccess = onSuccess,
            onFailure = onFailure
        )
    }

    /**
     * Activates the current lead of [seasonId]: binds open-world slots via [WorldSlotBinder],
     * optionally fills text slots with [llmGenerate], and calls [EpisodeRunner.requestEpisodeStartOrConfirm].
     * For `CLOSED_CIRCLE` leads, stages a 1-line confirmation; for `OPEN_WORLD`, starts immediately
     * and links `activeEpisodeId` onto the season.
     */
    suspend fun activateSeasonLead(
        repo: StoryRepository,
        campaignId: String,
        seasonId: String,
        llmGenerate: (suspend (String, String) -> String)? = null
    ): EpisodeRunner.EpisodeStartRequestOutcome? {
        val dao = repo
        val state = dao.getState(campaignId) ?: return null
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrNull() ?: JSONObject()
        val activeEp = NestedFlagsCodec.getActiveEpisode(flagsObj)
        if (activeEp != null && !activeEp.completed) return null

        val seasons = NestedFlagsCodec.getFactionSeasons(flagsObj)
        val season = seasons.firstOrNull { it.seasonId == seasonId && it.status == SeasonStatus.ACTIVE }
            ?: return null
        val skelId = season.skeletonIds.getOrNull(season.currentStepIndex)
            ?: season.skeletonIds.lastOrNull()
            ?: return null
        val skeleton = BuiltInEpisodeSkeletons.byId(skelId) ?: return null

        val prebound = WorldSlotBinder.bindForSeasonStep(repo, campaignId, season, skeleton)
        val filledTexts = if (llmGenerate != null) {
            val facName = dao.getFactions(campaignId).firstOrNull { it.id == season.factionId }?.name.orEmpty()
            val activeSkin = repo.loadCampaignSkin(campaignId) ?: CampaignAliasResolver.getActiveSkin()
            val worldCtx = buildString {
                if (facName.isNotBlank()) append("Faction: $facName. ")
                if (season.targetSettlementName.isNotBlank()) append("Settlement: ${season.targetSettlementName}. ")
            }
            EpisodeSlotFiller.fillSlots(skeleton, worldCtx, skin = activeSkin, llmGenerate = llmGenerate).filledTexts
        } else {
            emptyMap()
        }

        val outcome = EpisodeRunner.requestEpisodeStartOrConfirm(
            repo = repo,
            campaignId = campaignId,
            skeleton = skeleton,
            filledTexts = filledTexts,
            prebound = prebound,
            seasonId = season.seasonId,
            locationId = season.leadLocationId
        )

        if (outcome.startedRuntime != null) {
            linkActiveEpisodeToSeason(repo, campaignId, season.seasonId, outcome.startedRuntime.episodeId)
        }
        return outcome
    }

    internal suspend fun linkActiveEpisodeToSeason(
        repo: StoryRepository,
        campaignId: String,
        seasonId: String,
        episodeId: String
    ) {
        if (seasonId.isBlank() || episodeId.isBlank()) return
        repo.withStateLock(campaignId) {
            val st = repo.getState(campaignId) ?: return@withStateLock
            val fl = runCatching { JSONObject(st.flags) }.getOrNull() ?: JSONObject()
            val list = NestedFlagsCodec.getFactionSeasons(fl)
            val idx = list.indexOfFirst { it.seasonId == seasonId }
            if (idx >= 0) {
                list[idx] = list[idx].copy(activeEpisodeId = episodeId)
                NestedFlagsCodec.setFactionSeasons(fl, list)
                repo.saveStateLocked(campaignId, st.copy(flags = fl.toString()))
            }
        }
    }

    /**
     * Checks if the player's action at [locationId] triggers an available season lead (when no episode is active).
     */
    suspend fun findMatchingSeasonLeadAtLocation(
        repo: StoryRepository,
        campaignId: String,
        locationId: String,
        actionText: String
    ): FactionSeasonState? {
        if (locationId.isBlank() || actionText.isBlank()) return null
        val dao = repo
        val state = dao.getState(campaignId) ?: return null
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrNull() ?: JSONObject()
        val activeEp = NestedFlagsCodec.getActiveEpisode(flagsObj)
        if (activeEp != null && !activeEp.completed) return null

        val lower = actionText.lowercase()
        val seasons = NestedFlagsCodec.getFactionSeasons(flagsObj)
            .filter { it.status == SeasonStatus.ACTIVE && it.activeEpisodeId.isBlank() && it.leadLocationId == locationId }
        if (seasons.isEmpty()) return null

        val questsById = dao.getQuests(campaignId).associateBy { it.id }
        val npcsById = dao.getNpcs(campaignId).associateBy { it.id }
        val explicitLeadCue = Regex(
            "\\b(take\\s+the\\s+job|accept\\s+the\\s+job|check\\s+out\\s+the\\s+trouble|help\\s+with\\s+the\\s+(?:trouble|case|matter|lead)|(?:investigate|look\\s+into)\\s+(?:the\\s+)?(?:trouble|rumor|rumour|lead|case|matter|job))\\b",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(lower)
        val broadHelpOrInvestigate = Regex(
            "\\b(investigate|look\\s+into|help|ask\\s+about\\s+work|take\\s+on)\\b",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(lower)

        for (season in seasons) {
            val qTitle = questsById[season.leadQuestId]?.title?.lowercase().orEmpty()
            val npcFull = npcsById[season.leadNpcId]?.name?.trim()?.lowercase().orEmpty()
            val npcTokens = npcFull.split(Regex("\\s+")).filter { it.length >= 3 }
            val mentionsNpc = (npcFull.length >= 3 && lower.contains(npcFull)) ||
                npcTokens.any { tok -> Regex("\\b${Regex.escape(tok)}\\b").containsMatchIn(lower) }
            val mentionsLead = qTitle.length >= 4 && lower.contains(qTitle)
            if (mentionsLead || (broadHelpOrInvestigate && mentionsNpc) || (explicitLeadCue && (mentionsNpc || seasons.size == 1))) {
                return season
            }
        }
        return null
    }

    /**
     * Called post-lock when an episode transitions to `completed == true`.
     * Evaluates betrayal/double-dealing deals, pays unexposed deal gold/items (never duplicating XP),
     * advances the season to its next lead or resolves the finale + cooldown + weak-faction dormancy.
     */
    suspend fun onEpisodeCompleted(
        repo: StoryRepository,
        campaignId: String,
        completedRuntime: EpisodeRuntimeState
    ) = repo.runAtomicTransaction(campaignId) {
        val dao = repo
        val state = dao.getState(campaignId) ?: return@runAtomicTransaction
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrNull() ?: JSONObject()
        val seasons = NestedFlagsCodec.getFactionSeasons(flagsObj)
        val idx = seasons.indexOfFirst {
            it.status == SeasonStatus.ACTIVE && (
                (it.activeEpisodeId.isNotBlank() && it.activeEpisodeId == completedRuntime.episodeId) ||
                    (it.leadQuestId.isNotBlank() && it.leadQuestId == completedRuntime.questId)
                )
        }
        if (idx < 0) return@runAtomicTransaction

        val season = seasons[idx]
        val allNpcs = dao.getNpcs(campaignId)
        val allFactions = dao.getFactions(campaignId)
        val outcome = completedRuntime.resolvedOutcome ?: OutcomeTier.FAIL
        val isWinOrPartial = outcome == OutcomeTier.SUCCESS || outcome == OutcomeTier.PARTIAL

        // 1. Evaluate side-deals & betrayal discovery
        var curSheet = repo.getCharacterSheet(campaignId)
        val factionsById = allFactions.associateBy { it.id }.toMutableMap()
        val updatedDeals = season.deals.map { deal ->
            if (deal.completed) return@map deal
            val nowExposed = BetrayalEngine.isDealExposed(flagsObj, allNpcs, deal, season)
            if (nowExposed) {
                if (!deal.exposed) {
                    val fac = factionsById[deal.factionId]
                    if (fac != null) {
                        repo.recordConsequenceEvent(
                            campaignId = campaignId,
                            spec = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceSpec(
                                type = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.BETRAYAL,
                                summary = "${fac.name} uncovered your double-dealing.",
                                targetFactionId = fac.id,
                                explicitFactionDelta = BetrayalEngine.BETRAYAL_STANDING_PENALTY,
                                idempotencyKey = "betrayal_${season.seasonId}_${deal.dealId}",
                                allowWitnesses = false
                            )
                        )
                        dao.getFactions(campaignId).firstOrNull { it.id == deal.factionId }?.let {
                            factionsById[deal.factionId] = it
                        }
                    }
                }
                deal.copy(exposed = true, completed = true)
            } else if (deal.stepIndex <= season.currentStepIndex) {
                if (isWinOrPartial && !deal.rewardPaid) {
                    if (deal.promisedGold > 0 || deal.promisedItem.isNotBlank()) {
                        var nextSheet = curSheet ?: CharacterSheet()
                        if (deal.promisedGold > 0) nextSheet = nextSheet.withGoldChange(deal.promisedGold)
                        if (deal.promisedItem.isNotBlank()) nextSheet = nextSheet.withItem(ItemEntry(deal.promisedItem, 1))
                        repo.saveCharacterSheet(campaignId, nextSheet)
                        curSheet = nextSheet
                    }
                    deal.copy(completed = true, rewardPaid = true)
                } else {
                    deal.copy(completed = true, rewardPaid = false)
                }
            } else {
                deal
            }
        }

        // Track recurring surviving bound NPCs
        val updatedRecurring = (season.recurringNpcIds + completedRuntime.castBindings.values).distinct()
        val nextWins = season.stepWins + if (isWinOrPartial) 1 else 0
        val nextStepIdx = season.currentStepIndex + 1
        val remainingSteps = (season.targetEpisodes - nextStepIdx).coerceAtLeast(0)
        val requiredWins = (season.targetEpisodes + 1) / 2
        val canStillWinSeason = (nextWins + remainingSteps) >= requiredWins

        // Refresh leadNpcId if previous leadNpcId is no longer ALIVE
        val latestNpcs = dao.getNpcs(campaignId)
        val aliveLeadNpcId = latestNpcs.firstOrNull {
            it.id == season.leadNpcId && it.status.equals("ALIVE", ignoreCase = true)
        }?.id ?: latestNpcs.firstOrNull {
            it.factionId == season.factionId && it.status.equals("ALIVE", ignoreCase = true)
        }?.id ?: season.leadNpcId

        if (nextStepIdx < season.targetEpisodes && canStillWinSeason) {
            // Schedule next interlude lead
            val nextQuestId = "${season.seasonId}_lead_$nextStepIdx"
            val nextSkel = BuiltInEpisodeSkeletons.byId(season.skeletonIds.getOrNull(nextStepIdx).orEmpty())
            val facName = factionsById[season.factionId]?.name ?: "Local Faction"
            val leadTitle = DndJournal.scrubPlayerMetaTerms(
                "$facName: ${nextSkel?.titleField?.defaultFallback ?: "Next Move"}"
            )
            val leadHook = DndJournal.scrubPlayerMetaTerms(
                nextSkel?.hookField?.defaultFallback ?: "New word arrives from $facName."
            )
            dao.saveQuest(
                QuestEntity(
                    id = nextQuestId,
                    campaignId = campaignId,
                    rosterId = "Q_${season.seasonId.takeLast(6)}_$nextStepIdx",
                    title = leadTitle,
                    status = "LEAD",
                    giverNpcId = aliveLeadNpcId,
                    targetLocationId = season.leadLocationId,
                    rewardXp = 225,
                    rewardGold = 50,
                    rewardGranted = false,
                    deadlineDay = null,
                    deadlineMinute = null
                )
            )
            dao.saveQuestStep(
                QuestStepEntity(
                    id = "${nextQuestId}_S1",
                    campaignId = campaignId,
                    questId = nextQuestId,
                    rosterId = "${nextQuestId}_S1",
                    idx = 0,
                    text = leadHook,
                    playerText = leadHook,
                    status = "ACTIVE",
                    triggerType = "MANUAL"
                )
            )

            repo.withStateLock(campaignId) {
                val latest = dao.getState(campaignId) ?: return@withStateLock
                val fl = runCatching { JSONObject(latest.flags) }.getOrNull() ?: JSONObject()
                val cur = NestedFlagsCodec.getFactionSeasons(fl)
                val curIdx = cur.indexOfFirst { it.seasonId == season.seasonId }
                if (curIdx >= 0) {
                    cur[curIdx] = cur[curIdx].copy(
                        currentStepIndex = nextStepIdx,
                        stepWins = nextWins,
                        leadNpcId = aliveLeadNpcId,
                        leadQuestId = nextQuestId,
                        leadDeadlineDay = latest.day + DEFAULT_INTERLUDE_DAYS,
                        activeEpisodeId = "",
                        recurringNpcIds = updatedRecurring,
                        deals = updatedDeals
                    )
                    NestedFlagsCodec.setFactionSeasons(fl, cur)
                    repo.saveStateLocked(campaignId, latest.copy(flags = fl.toString()))
                }
            }
        } else {
            // Season finale resolved (or resolved early when majority is unreachable)!
            val seasonSucceeded = nextWins >= requiredWins
            val mutationToApply = if (seasonSucceeded) season.onSuccess else season.onFailure
            val losingFactionId = if (seasonSucceeded) season.rivalFactionId else season.factionId

            repo.withStateLock(campaignId) {
                val latest = dao.getState(campaignId) ?: return@withStateLock
                val fl = runCatching { JSONObject(latest.flags) }.getOrNull() ?: JSONObject()
                val cur = NestedFlagsCodec.getFactionSeasons(fl)
                val curIdx = cur.indexOfFirst { it.seasonId == season.seasonId }
                if (curIdx >= 0) {
                    cur[curIdx] = cur[curIdx].copy(
                        status = SeasonStatus.RESOLVED,
                        stepWins = nextWins,
                        leadNpcId = aliveLeadNpcId,
                        activeEpisodeId = "",
                        recurringNpcIds = updatedRecurring,
                        deals = updatedDeals,
                        completedDay = latest.day,
                        failureDeltaApplied = !seasonSucceeded
                    )
                    NestedFlagsCodec.setFactionSeasons(fl, cur)
                }
                val ledger = NestedFlagsCodec.getFactionEcologyLedger(fl)
                val prevEntry = ledger[season.factionId] ?: FactionEcologyLedgerEntry(season.factionId)
                ledger[season.factionId] = prevEntry.copy(cooldownUntilDay = latest.day + FACTION_SEASON_COOLDOWN_DAYS)
                NestedFlagsCodec.setFactionEcologyLedger(fl, ledger)
                repo.saveStateLocked(campaignId, latest.copy(flags = fl.toString()))
            }

            // Apply finale world mutation (post-lock!)
            NestedArcEngine.applyWorldMutation(repo, campaignId, season.leadQuestId, mutationToApply)

            // Mark losing faction dormant if already Weak (or lost its last settlement)
            if (losingFactionId.isNotBlank()) {
                markDormantIfDefeatedWeak(repo, campaignId, losingFactionId)
            }
        }
    }

    internal suspend fun markDormantIfDefeatedWeak(
        repo: StoryRepository,
        campaignId: String,
        factionId: String
    ) {
        val dao = repo
        val fac = dao.getFactions(campaignId).firstOrNull { it.id == factionId } ?: return
        val isWeak = FactionInfluenceTier.parse(fac.influence) == FactionInfluenceTier.WEAK
        val settlements = repo.getSettlements(campaignId)
        val controlsAny = settlements.any {
            (it.controllingFactionId.isNotBlank() && it.controllingFactionId == fac.id) ||
                (it.controllingFactionId.isBlank() && it.controllingFaction.equals(fac.name, ignoreCase = true))
        }
        if (isWeak && !controlsAny) {
            repo.withStateLock(campaignId) {
                val latest = dao.getState(campaignId) ?: return@withStateLock
                val fl = runCatching { JSONObject(latest.flags) }.getOrNull() ?: JSONObject()
                val ledger = NestedFlagsCodec.getFactionEcologyLedger(fl)
                val prev = ledger[factionId] ?: FactionEcologyLedgerEntry(factionId)
                ledger[factionId] = prev.copy(dormant = true)
                NestedFlagsCodec.setFactionEcologyLedger(fl, ledger)
                repo.saveStateLocked(campaignId, latest.copy(flags = fl.toString()))
            }
        }
    }
}
