package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class BeatProgressionOutcome(
    val beatCompleted: Boolean = false,
    val beatFailedWithComplication: Boolean = false,
    val arcResolved: Boolean = false,
    val arcOutcome: String = "", // "DONE", "FAILED"
    val crawlStarted: ActiveCrawlState? = null,
    val crawlCompleted: Boolean = false,
    val crawlFailed: Boolean = false,
    val worldFactsAdded: List<String> = emptyList(),
    val statusMessages: List<String> = emptyList(),
    val updatedSheet: CharacterSheet? = null
)

object EnemyLethalityClassifier {
    private val MONSTER_KEYWORDS = listOf(
        "wolf", "spider", "rat", "ghoul", "zombie", "skeleton", "ogre",
        "bugbear", "orc", "goblin", "kobold", "gnoll", "hobgoblin",
        "golem", "automaton", "assassin", "beast", "monster", "undead", "demon", "ghost"
    )

    fun canSparePlayer(
        enemies: List<Enemy>,
        isClimax: Boolean,
        entryState: CrawlEntryState,
        factions: List<FactionEntity>
    ): Boolean {
        if (isClimax) return false
        val living = enemies.filter { !it.isDown }
        if (living.isEmpty()) return false
        if (factions.any { it.standing <= -6 }) return false

        for (foe in living) {
            val lower = "${foe.label} ${foe.baseName}".lowercase()
            if (MONSTER_KEYWORDS.any { lower.contains(it) }) return false
            if (entryState == CrawlEntryState.HIGH_ALERT && lower.contains("cultist")) return false
        }
        return true
    }
}

object NestedArcEngine {

    private val PERSUASION_SKILLS = setOf("persuasion", "deception", "intimidation", "insight")
    private val STEALTH_SKILLS = setOf("stealth", "sleight of hand", "investigation", "perception", "thievery")

    fun hasPersuasionAdvantage(npc: NpcEntity?): Boolean = npc != null && npc.attitude >= 3

    suspend fun evaluateBeatProgression(
        repo: StoryRepository,
        campaignId: String,
        actionSkill: String? = null,
        actionSuccess: Boolean = false,
        isAttackIntent: Boolean = false,
        combatResult: CombatRoundResult? = null,
        visitedLocationId: String? = null,
        metNpcId: String? = null,
        foundClueId: String? = null,
        sheetIn: CharacterSheet? = null
    ): BeatProgressionOutcome {
        val dao = repo
        val state = dao.getState(campaignId) ?: return BeatProgressionOutcome()
        if (state.legacyMode) return BeatProgressionOutcome()

        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        var currentSheet = sheetIn ?: repo.getCharacterSheet(campaignId)
        val quests = dao.getQuests(campaignId)
        val allSteps = dao.getQuestSteps(campaignId)
        val locations = dao.getLocations(campaignId)
        val npcs = dao.getNpcs(campaignId)
        val clues = dao.getClues(campaignId)

        val locId = visitedLocationId ?: state.currentLocationId
        val activeCrawl = NestedFlagsCodec.getActiveCrawl(flagsObj)

        val messages = mutableListOf<String>()
        val factsAdded = mutableListOf<String>()
        var anyBeatDone = false
        var anyComplication = false
        var anyArcResolved = false
        var arcOutcomeStr = ""
        var startedCrawl: ActiveCrawlState? = null
        var crawlDone = false
        var crawlFail = false

        // 1. Check active Dungeon Crawl completion first if player is inside one
        if (activeCrawl != null && combatResult?.combatEnded == true) {
            val q = quests.firstOrNull { it.id == activeCrawl.questId }
            val step = allSteps.firstOrNull { it.id == activeCrawl.stepId }
            if (q != null && step != null) {
                if (combatResult.fled) {
                    exitCrawlToOverworld(repo, campaignId, activeCrawl)
                    val compOutcome = handleMidCrawlFailure(repo, campaignId, q, step, activeCrawl, currentSheet, "Fled from ${activeCrawl.siteName}")
                    return compOutcome.copy(crawlFailed = true)
                }
                if (combatResult.victory && locId == activeCrawl.targetRoomId) {
                    val completedCrawl = activeCrawl.copy(objectiveCleared = true)
                    NestedFlagsCodec.setActiveCrawl(flagsObj, completedCrawl)
                    repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))

                    if (activeCrawl.rewardItem.isNotBlank() && currentSheet != null &&
                        currentSheet.inventory.none { it.name.equals(activeCrawl.rewardItem, ignoreCase = true) }
                    ) {
                        currentSheet = currentSheet.withItemAdded(activeCrawl.rewardItem, 1)
                        repo.saveCharacterSheet(campaignId, currentSheet)
                        messages.add("Obtained ${activeCrawl.rewardItem} in ${activeCrawl.targetRoomName}.")
                    }

                    exitCrawlToOverworld(repo, campaignId, completedCrawl)
                    advanceToNextBeat(repo, campaignId, q, step, messages)
                    crawlDone = true
                    anyBeatDone = true
                    repo.checkpoint(campaignId, "BEAT_DONE", step.id)
                    flushPendingWorldEvents(repo, campaignId, factsAdded, messages)
                    return BeatProgressionOutcome(
                        beatCompleted = true,
                        crawlCompleted = true,
                        worldFactsAdded = factsAdded,
                        statusMessages = messages,
                        updatedSheet = currentSheet
                    )
                }
            }
        }

        // 2. Evaluate active Short Arcs
        for (q in quests) {
            if (q.status != "ACTIVE") continue
            val qSteps = allSteps.filter { it.questId == q.id }.sortedBy { it.idx }
            val activeStep = qSteps.firstOrNull { it.status == "ACTIVE" || it.status == "PENDING" } ?: continue
            val beatMeta = BeatMetaSpec.fromRoutesColumn(activeStep.routes)
            val arcMeta = NestedFlagsCodec.getArcMeta(flagsObj, q.id) ?: ArcMetaSpec(questId = q.id)

            when (beatMeta.beatType) {
                ArcBeatType.INVESTIGATE -> {
                    val beatClues = clues.filter { it.questId == q.id && (it.rosterId.endsWith("_B${activeStep.idx}") || true) }
                    val justFoundClue = foundClueId != null && beatClues.any { it.id == foundClueId && it.found }
                    val allStepCluesFound = beatClues.isNotEmpty() && beatClues.all { it.found }
                    val refLocMatch = activeStep.triggerType == "VISIT_LOCATION" && matchesLoc(activeStep.triggerRef, locId, locations)
                    val refNpcMatch = activeStep.triggerType == "MEET_NPC" && matchesNpc(activeStep.triggerRef, metNpcId, npcs)

                    if (justFoundClue || allStepCluesFound || refLocMatch || refNpcMatch) {
                        advanceToNextBeat(repo, campaignId, q, activeStep, messages)
                        anyBeatDone = true
                        repo.checkpoint(campaignId, "BEAT_DONE", activeStep.id)
                    }
                }

                ArcBeatType.ACQUIRE -> {
                    val targetItem = beatMeta.rewardItem.ifBlank { activeStep.carryItem.orEmpty() }.ifBlank { activeStep.triggerRef }
                    val alreadyHasItem = targetItem.isNotBlank() && currentSheet?.inventory?.any {
                        it.name.equals(targetItem, ignoreCase = true)
                    } == true
                    val targetNpc = npcs.firstOrNull { matchesNpc(activeStep.triggerRef, it.id, listOf(it)) }
                    val targetNpcActualLoc = targetNpc?.let { it.lastSeenLocationId.ifBlank { it.homeLocationId } }.orEmpty()
                    val atTargetNpc = targetNpc != null &&
                        targetNpcActualLoc == locId &&
                        (metNpcId == null || metNpcId == targetNpc.id)

                    var approach: AcquireApproach? = null
                    var grantItem = false

                    if (alreadyHasItem) {
                        approach = if (arcMeta.acquireApproach != AcquireApproach.NONE) arcMeta.acquireApproach else AcquireApproach.SNEAKED
                    } else if (combatResult?.combatEnded == true && atTargetNpc) {
                        if (combatResult.victory) {
                            approach = AcquireApproach.FOUGHT
                            grantItem = true
                            if (targetNpc != null) {
                                dao.saveNpc(targetNpc.copy(status = "DEAD"))
                            }
                        } else if (combatResult.fled) {
                            approach = AcquireApproach.FAILED
                        }
                    } else if (atTargetNpc && actionSkill != null && !isAttackIntent) {
                        val sk = actionSkill.trim().lowercase()
                        if (actionSuccess) {
                            when {
                                sk in PERSUASION_SKILLS -> {
                                    approach = AcquireApproach.PERSUADED
                                    grantItem = true
                                    if (targetNpc != null) {
                                        if (targetNpc.metState != "MET") {
                                            dao.saveNpc(targetNpc.copy(metState = "MET"))
                                        }
                                        repo.recordConsequenceEvent(
                                            campaignId = campaignId,
                                            spec = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceSpec(
                                                type = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.SOCIAL_SHIFT,
                                                summary = "Persuaded ${targetNpc.name} to cooperate.",
                                                targetNpcId = targetNpc.id,
                                                explicitTargetAttitudeDelta = 2,
                                                allowWitnesses = false,
                                                countAsFriction = false
                                            )
                                        )
                                        if (arcMeta.factionOrFaithName.isNotBlank()) {
                                            repo.recordRelation(campaignId, targetNpc.name, "betrayed", arcMeta.factionOrFaithName, secret = true)
                                        }
                                    }
                                }
                                sk in STEALTH_SKILLS -> {
                                    approach = AcquireApproach.SNEAKED
                                    grantItem = true
                                }
                            }
                        } else if (sk in PERSUASION_SKILLS || sk in STEALTH_SKILLS) {
                            val newFails = beatMeta.failedChecksCount + 1
                            if (newFails >= 2) {
                                approach = AcquireApproach.FAILED
                            } else {
                                dao.saveQuestStep(activeStep.copy(routes = beatMeta.copy(failedChecksCount = newFails).toJsonString()))
                            }
                        }
                    }

                    if (approach != null) {
                        val entryState = when (approach) {
                            AcquireApproach.PERSUADED, AcquireApproach.SNEAKED -> CrawlEntryState.DISGUISED
                            AcquireApproach.FOUGHT -> CrawlEntryState.CAUTIOUS_ALERT
                            AcquireApproach.FAILED -> CrawlEntryState.HIGH_ALERT
                            AcquireApproach.NONE -> CrawlEntryState.NORMAL
                        }
                        if (grantItem && targetItem.isNotBlank() && currentSheet != null &&
                            currentSheet.inventory.none { it.name.equals(targetItem, ignoreCase = true) }
                        ) {
                            currentSheet = currentSheet.withItemAdded(targetItem, 1)
                            repo.saveCharacterSheet(campaignId, currentSheet)
                            messages.add("Acquired $targetItem ($approach).")
                        } else if (approach == AcquireApproach.FAILED) {
                            anyComplication = true
                            messages.add("Failed to secure $targetItem; enemy compound is now on High Alert.")
                        }

                        val freshState = dao.getState(campaignId) ?: state
                        val freshFlags = runCatching { JSONObject(freshState.flags) }.getOrDefault(JSONObject())
                        NestedFlagsCodec.putArcMeta(
                            freshFlags,
                            arcMeta.copy(
                                acquireApproach = approach,
                                entryState = entryState,
                                complicationState = if (approach == AcquireApproach.FAILED) "HIGH_ALERT" else arcMeta.complicationState
                            )
                        )
                        repo.saveStateLocked(campaignId, freshState.copy(flags = freshFlags.toString()))

                        advanceToNextBeat(repo, campaignId, q, activeStep, messages)
                        anyBeatDone = true
                        repo.checkpoint(campaignId, "BEAT_DONE", activeStep.id)
                    }
                }

                ArcBeatType.DUNGEON_CRAWL -> {
                    val siteLoc = locations.firstOrNull { matchesLoc(activeStep.triggerRef, it.id, listOf(it)) }
                    if (activeCrawl == null && siteLoc != null && locId == siteLoc.id) {
                        val crawlSpec = NestedFlagsCodec.getPrefetchedCrawl(flagsObj, activeStep.id)
                            ?: buildFallbackCrawlSpec(q, activeStep, beatMeta, siteLoc)
                        val spawned = instantiateCrawlFromSpec(
                            repo = repo,
                            campaignId = campaignId,
                            spec = crawlSpec,
                            entryState = arcMeta.entryState,
                            returnLocationId = state.currentLocationId.takeIf { it != siteLoc.id } ?: locations.firstOrNull { it.parentId.isBlank() && it.id != siteLoc.id }?.id.orEmpty()
                        )
                        startedCrawl = spawned
                        messages.add("Entered ${spawned.siteName} (${spawned.entryState.name}). Objective: ${spawned.objectiveText}")
                    } else if (activeCrawl != null && activeCrawl.stepId == activeStep.id && locId == activeCrawl.targetRoomId && activeCrawl.objectiveCleared) {
                        exitCrawlToOverworld(repo, campaignId, activeCrawl)
                        advanceToNextBeat(repo, campaignId, q, activeStep, messages)
                        crawlDone = true
                        anyBeatDone = true
                        repo.checkpoint(campaignId, "BEAT_DONE", activeStep.id)
                        flushPendingWorldEvents(repo, campaignId, factsAdded, messages)
                    }
                }

                ArcBeatType.TURN_IN -> {
                    val requiredItem = beatMeta.requiredEntryItem.ifBlank { activeStep.carryItem.orEmpty() }
                    val hasRequired = requiredItem.isBlank() || (currentSheet?.inventory?.any { it.name.equals(requiredItem, ignoreCase = true) } == true)
                    val atLoc = activeStep.triggerRef.isBlank() || matchesLoc(q.targetLocationId, locId, locations) || matchesLoc(activeStep.triggerRef, locId, locations)
                    val talkedToTarget = metNpcId != null && (matchesNpc(activeStep.triggerRef, metNpcId, npcs) || matchesNpc(q.giverNpcId, metNpcId, npcs))
                    val wonClimax = beatMeta.isClimax && combatResult?.combatEnded == true && combatResult.victory

                    if ((hasRequired && (talkedToTarget || (atLoc && activeStep.triggerType == "VISIT_LOCATION"))) || wonClimax) {
                        if (requiredItem.isNotBlank() && currentSheet != null) {
                            currentSheet = currentSheet.withoutItem(ItemEntry(requiredItem, 1))
                            repo.saveCharacterSheet(campaignId, currentSheet)
                        }
                        dao.saveQuestStep(activeStep.copy(status = "DONE"))
                        dao.saveQuest(q.copy(status = "DONE"))
                        anyBeatDone = true
                        anyArcResolved = true
                        arcOutcomeStr = "DONE"
                        val fact = applyWorldMutation(repo, campaignId, q.id, arcMeta.onSuccess)
                        if (fact.isNotBlank()) factsAdded.add(fact)
                        val freshState = dao.getState(campaignId) ?: state
                        val freshFlags = runCatching { JSONObject(freshState.flags) }.getOrDefault(JSONObject())
                        NestedFlagsCodec.putArcMeta(freshFlags, arcMeta.copy(discoveryState = ArcDiscoveryState.RESOLVED))
                        repo.saveStateLocked(campaignId, freshState.copy(flags = freshFlags.toString()))
                        repo.checkpoint(campaignId, "ARC_DONE", q.id)
                    }
                }
            }
        }

        return BeatProgressionOutcome(
            beatCompleted = anyBeatDone,
            beatFailedWithComplication = anyComplication,
            arcResolved = anyArcResolved,
            arcOutcome = arcOutcomeStr,
            crawlStarted = startedCrawl,
            crawlCompleted = crawlDone,
            crawlFailed = crawlFail,
            worldFactsAdded = factsAdded,
            statusMessages = messages,
            updatedSheet = currentSheet
        )
    }

    suspend fun instantiateCrawlFromSpec(
        repo: StoryRepository,
        campaignId: String,
        spec: DungeonCrawlSpec,
        entryState: CrawlEntryState,
        returnLocationId: String
    ): ActiveCrawlState {
        val dao = repo
        val existingLocs = dao.getLocations(campaignId).toMutableList()
        val roomSpecs = spec.rooms.ifEmpty {
            listOf(
                CrawlRoomSpec("R1", "${spec.siteName} Entrance", "Entry threshold into ${spec.siteName}."),
                CrawlRoomSpec("R2", "Inner Passage", "Guarded interior corridor.", enemyName = "Guard", enemyCount = 1, canBypassWhenDisguised = true),
                CrawlRoomSpec("R3", spec.targetRoomName.ifBlank { "Inner Sanctum" }, "Objective room: ${spec.objectiveText}", enemyName = spec.bossName.ifBlank { "Leader" }, enemyCount = 1, isObjectiveRoom = true)
            )
        }

        val createdRoomIds = mutableListOf<String>()
        var targetRoomId = ""

        for ((idx, r) in roomSpecs.withIndex()) {
            val roomId = "${campaignId}_crawl_${spec.stepId}_${r.roomIdSuffix.ifBlank { "R${idx + 1}" }}"
            val existing = existingLocs.firstOrNull { it.id == roomId }
            val locEntity = existing ?: LocationEntity(
                id = roomId,
                campaignId = campaignId,
                rosterId = StoryRepository.nextRosterId("CR", existingLocs.map { it.rosterId }),
                name = r.name,
                parentId = spec.siteLocationId,
                region = r.description,
                visited = idx == 0,
                layoutType = spec.topology.name,
                pointsOfInterest = JSONArray(r.pointsOfInterest).toString(),
                autoCreated = true
            )
            dao.saveLocation(locEntity)
            if (existing == null) existingLocs.add(locEntity)
            createdRoomIds.add(roomId)
            if (r.isObjectiveRoom || r.name.equals(spec.targetRoomName, ignoreCase = true) || idx == roomSpecs.lastIndex) {
                targetRoomId = roomId
            }
        }

        val edgePairs = if (spec.edges.isNotEmpty()) {
            spec.edges
        } else {
            (0 until createdRoomIds.lastIndex).map { it to (it + 1) }
        }

        for ((aIdx, bIdx) in edgePairs) {
            val fromId = createdRoomIds.getOrNull(aIdx) ?: continue
            val toId = createdRoomIds.getOrNull(bIdx) ?: continue
            dao.saveEdge(LocationEdgeEntity("${fromId}_to_${toId}", campaignId, fromId, toId, travelMinutes = 10))
            dao.saveEdge(LocationEdgeEntity("${toId}_to_${fromId}", campaignId, toId, fromId, travelMinutes = 10))
        }

        // Pin the crawl's boss NPC strictly to targetRoomId (Room -> Site -> World)
        if (spec.bossName.isNotBlank() && targetRoomId.isNotBlank()) {
            val existingNpcs = dao.getNpcs(campaignId)
            val bossId = "${campaignId}_boss_${spec.stepId}"
            val existingBoss = existingNpcs.firstOrNull {
                it.id == bossId || it.name.equals(spec.bossName, ignoreCase = true)
            }
            if (existingBoss == null) {
                dao.saveNpc(
                    NpcEntity(
                        id = bossId,
                        campaignId = campaignId,
                        rosterId = StoryRepository.nextRosterId("NB", existingNpcs.map { it.rosterId }),
                        name = spec.bossName.trim(),
                        homeLocationId = targetRoomId,
                        lastSeenLocationId = targetRoomId,
                        metState = "UNKNOWN",
                        attitude = -5,
                        status = "ALIVE",
                        role = "Site Boss (${spec.siteName})",
                        personality = "Commanding and hostile to intruders.",
                        motivation = "Guard ${spec.targetRoomName.ifBlank { "the sanctum" }}."
                    )
                )
            }
        }

        val activeCrawl = ActiveCrawlState(
            questId = spec.questId,
            stepId = spec.stepId,
            siteLocationId = spec.siteLocationId,
            siteName = spec.siteName,
            returnLocationId = returnLocationId.ifBlank { spec.siteLocationId },
            topology = spec.topology,
            objectiveText = spec.objectiveText,
            targetRoomId = targetRoomId,
            targetRoomName = spec.targetRoomName.ifBlank { roomSpecs.last().name },
            entryState = entryState,
            rewardItem = spec.rewardItem,
            bossName = spec.bossName,
            isClimax = spec.isClimax,
            objectiveCleared = false,
            roomIds = createdRoomIds
        )

        repo.movePlayerTo(campaignId, createdRoomIds.first()) { st, fl ->
            NestedFlagsCodec.setActiveCrawl(fl, activeCrawl)
            st
        }
        return activeCrawl
    }

    suspend fun resolveCombatEnd(
        repo: StoryRepository,
        campaignId: String,
        combatResult: CombatRoundResult,
        enemiesInFight: List<Enemy> = emptyList(),
        isYieldingAtZeroHp: Boolean = false,
        actionSkill: String? = null
    ): BeatProgressionOutcome {
        val dao = repo
        val state = dao.getState(campaignId) ?: return BeatProgressionOutcome()
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val activeCrawl = NestedFlagsCodec.getActiveCrawl(flagsObj)
        val sheet = combatResult.updatedSheet

        // 1. Character Death (3 failed death saves)
        if (sheet.deathSaveFailures >= 3 || (combatResult.defeat && !isYieldingAtZeroHp && sheet.deathSaveFailures >= 3)) {
            return resolveCharacterDeath(repo, campaignId, sheet, activeCrawl)
        }

        // 2. Non-Lethal Fail-Forward (Yielded at 0 HP or stabilized against spare-capable foes)
        if (isYieldingAtZeroHp || (combatResult.defeat && activeCrawl != null)) {
            val factions = dao.getFactions(campaignId)
            val isClimax = activeCrawl?.isClimax == true
            val entryState = activeCrawl?.entryState ?: CrawlEntryState.NORMAL
            val spareable = isYieldingAtZeroHp || EnemyLethalityClassifier.canSparePlayer(enemiesInFight, isClimax, entryState, factions)
            if (spareable) {
                return resolveNonLethalDefeat(repo, campaignId, sheet, activeCrawl)
            }
            return resolveCharacterDeath(repo, campaignId, sheet, activeCrawl)
        }

        // 3. Normal victory or flee
        return evaluateBeatProgression(
            repo = repo,
            campaignId = campaignId,
            actionSkill = actionSkill,
            actionSuccess = combatResult.victory,
            isAttackIntent = true,
            combatResult = combatResult,
            sheetIn = sheet
        )
    }

    suspend fun resolveCharacterDeath(
        repo: StoryRepository,
        campaignId: String,
        deadSheet: CharacterSheet,
        activeCrawl: ActiveCrawlState?
    ): BeatProgressionOutcome = repo.runAtomicTransaction(campaignId) {
        val dao = repo
        val state = dao.getState(campaignId) ?: StoryStateEntity(campaignId)
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())

        // Idempotent guard: once DeathTombstoneState is recorded, never re-apply failure deltas
        val existingTombstone = NestedFlagsCodec.getDeathTombstone(flagsObj)
        if (existingTombstone != null) {
            return@runAtomicTransaction BeatProgressionOutcome(
                arcResolved = true,
                arcOutcome = "FAILED",
                statusMessages = listOf("${deadSheet.name} has already fallen."),
                updatedSheet = deadSheet
            )
        }

        val quests = dao.getQuests(campaignId)
        val allSteps = dao.getQuestSteps(campaignId)
        val activeQuest = activeCrawl?.let { c -> quests.firstOrNull { it.id == c.questId } }
            ?: quests.firstOrNull { it.status == "ACTIVE" }

        val addedFacts = mutableListOf<String>()
        var arcResolved = false
        var arcOutcome = ""

        // 1. Mark any active, non-completed episode as completed (FAIL) without re-applying deltas if already completed
        val activeEp = NestedFlagsCodec.getActiveEpisode(flagsObj)
        val epAlreadyEnded = activeEp?.completed == true
        if (activeEp != null && !activeEp.completed) {
            NestedFlagsCodec.setActiveEpisode(
                flagsObj,
                activeEp.copy(completed = true, resolvedOutcome = OutcomeTier.FAIL)
            )
            NestedFlagsCodec.setPendingFormalAccusation(flagsObj, "")
            NestedFlagsCodec.setPendingEpisodeStart(flagsObj, null)
            if (activeEp.questId.isNotBlank()) {
                quests.firstOrNull { it.id == activeEp.questId && it.status != "DONE" }?.let {
                    dao.saveQuest(it.copy(status = "FAILED"))
                }
            }
        }

        // 2. End all active FactionSeasonState threads as ENDED_BY_DEATH (applying onFailure at most once!)
        val seasons = NestedFlagsCodec.getFactionSeasons(flagsObj)
        val failedSeasonIds = mutableListOf<String>()
        val pendingSeasonFailureMutations = mutableListOf<Pair<String, WorldMutationSpec>>()
        for (i in seasons.indices) {
            val s = seasons[i]
            if (s.status == SeasonStatus.ACTIVE) {
                failedSeasonIds.add(s.seasonId)
                if (s.leadQuestId.isNotBlank()) {
                    quests.firstOrNull { it.id == s.leadQuestId && it.status != "DONE" }?.let {
                        dao.saveQuest(it.copy(status = "FAILED"))
                    }
                }
                val alreadyAppliedViaEpisode = s.failureDeltaApplied ||
                    (epAlreadyEnded && s.activeEpisodeId.isNotBlank() && s.activeEpisodeId == activeEp?.episodeId)
                if (!alreadyAppliedViaEpisode) {
                    pendingSeasonFailureMutations.add(s.leadQuestId to s.onFailure)
                }
                seasons[i] = s.copy(
                    status = SeasonStatus.ENDED_BY_DEATH,
                    activeEpisodeId = "",
                    completedDay = state.day,
                    failureDeltaApplied = true
                )
            }
        }
        if (failedSeasonIds.isNotEmpty()) {
            NestedFlagsCodec.setFactionSeasons(flagsObj, seasons)
            arcResolved = true
            arcOutcome = "FAILED"
        }

        // 3. Record DeathTombstoneState before saving state
        val tombstone = DeathTombstoneState(
            day = state.day,
            minute = state.minuteOfDay,
            locationId = state.currentLocationId,
            cause = "3 failed death saves",
            failedSeasonIds = failedSeasonIds
        )
        NestedFlagsCodec.setDeathTombstone(flagsObj, tombstone)
        NestedFlagsCodec.setActiveCrawl(flagsObj, null)

        val facts = NestedFlagsCodec.getWorldFacts(flagsObj)
        val isLegacyArcClimax = activeQuest != null && run {
            val qSteps = allSteps.filter { it.questId == activeQuest.id }.sortedBy { it.idx }
            val activeStep = qSteps.firstOrNull { it.status == "ACTIVE" || it.status == "PENDING" }
            val beatMeta = activeStep?.let { BeatMetaSpec.fromRoutesColumn(it.routes) }
            activeCrawl?.isClimax == true || beatMeta?.isClimax == true
        }

        if (activeQuest != null && isLegacyArcClimax) {
            dao.saveQuest(activeQuest.copy(status = "FAILED"))
            val arcMeta = NestedFlagsCodec.getArcMeta(flagsObj, activeQuest.id) ?: ArcMetaSpec(activeQuest.id)
            NestedFlagsCodec.putArcMeta(flagsObj, arcMeta.copy(discoveryState = ArcDiscoveryState.RESOLVED))
            repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))
            val mutFact = applyWorldMutation(repo, campaignId, activeQuest.id, arcMeta.onFailure)
            val deathFact = "[Day ${state.day}] ${deadSheet.name} fell at the climax of '${activeQuest.title}'."
            addedFacts.add(if (mutFact.isNotBlank()) mutFact else deathFact)
            arcResolved = true
            arcOutcome = "FAILED"
            repo.checkpoint(campaignId, "CHARACTER_DEATH_CLIMAX", activeQuest.id)
        } else {
            val deathFact = if (activeQuest != null) {
                "[Day ${state.day}] ${deadSheet.name} was slain while pursuing '${activeQuest.title}'."
            } else {
                "[Day ${state.day}] ${deadSheet.name} perished."
            }
            facts.add(deathFact)
            NestedFlagsCodec.setWorldFacts(flagsObj, facts.takeLast(NestedFlagsCodec.MAX_WORLD_FACTS))
            repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))
            addedFacts.add(deathFact)
            repo.checkpoint(campaignId, "CHARACTER_DEATH", activeQuest?.id.orEmpty())
        }

        // 4. Apply any once-only season failure mutations after tombstone is persisted
        for ((qId, mutSpec) in pendingSeasonFailureMutations) {
            val fact = applyWorldMutation(repo, campaignId, qId, mutSpec)
            if (fact.isNotBlank()) addedFacts.add(fact)
        }

        return@runAtomicTransaction BeatProgressionOutcome(
            arcResolved = arcResolved,
            arcOutcome = arcOutcome,
            worldFactsAdded = addedFacts,
            statusMessages = listOf("${deadSheet.name} has died (3 failed death saves)."),
            updatedSheet = deadSheet
        )
    }

    suspend fun resolveNonLethalDefeat(
        repo: StoryRepository,
        campaignId: String,
        downedSheet: CharacterSheet,
        activeCrawl: ActiveCrawlState?
    ): BeatProgressionOutcome {
        val dao = repo
        val recoveredHp = (downedSheet.hpMax / 2).coerceAtLeast(1)
        val goldLoss = (downedSheet.gold * 0.2).toInt()
        val recoveredSheet = downedSheet.copy(
            hp = recoveredHp,
            tempHp = 0,
            gold = (downedSheet.gold - goldLoss).coerceAtLeast(0),
            deathSaveSuccesses = 0,
            deathSaveFailures = 0,
            conditions = downedSheet.conditions.filterNot { it.equals("unconscious", ignoreCase = true) }
        )
        repo.saveCharacterSheet(campaignId, recoveredSheet)
        repo.advanceTime(campaignId, "defeat_recovery", minutesOverride = 240)

        if (activeCrawl != null) {
            exitCrawlToOverworld(repo, campaignId, activeCrawl)
            val q = dao.getQuests(campaignId).firstOrNull { it.id == activeCrawl.questId }
            val step = dao.getQuestSteps(campaignId).firstOrNull { it.id == activeCrawl.stepId }
            if (q != null && step != null) {
                val res = handleMidCrawlFailure(repo, campaignId, q, step, activeCrawl, recoveredSheet, "Knocked out and thrown out of ${activeCrawl.siteName}")
                return res.copy(updatedSheet = recoveredSheet, crawlFailed = true)
            }
        }

        val state = dao.getState(campaignId) ?: StoryStateEntity(campaignId)
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val activeQuest = dao.getQuests(campaignId).firstOrNull { it.status == "ACTIVE" }
        val activeStep = activeQuest?.let { q -> dao.getQuestSteps(campaignId).filter { it.questId == q.id }.sortedBy { it.idx }.firstOrNull { it.status == "ACTIVE" || it.status == "PENDING" } }
        if (activeQuest != null && activeStep != null) {
            val beatMeta = BeatMetaSpec.fromRoutesColumn(activeStep.routes)
            if (beatMeta.beatType == ArcBeatType.ACQUIRE) {
                val arcMeta = NestedFlagsCodec.getArcMeta(flagsObj, activeQuest.id) ?: ArcMetaSpec(activeQuest.id)
                NestedFlagsCodec.putArcMeta(
                    flagsObj,
                    arcMeta.copy(
                        acquireApproach = AcquireApproach.FAILED,
                        entryState = CrawlEntryState.HIGH_ALERT,
                        complicationState = "HIGH_ALERT"
                    )
                )
                repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))
                val msgs = mutableListOf("Knocked out and robbed ($goldLoss gold lost). Enemies are now on High Alert.")
                advanceToNextBeat(repo, campaignId, activeQuest, activeStep, msgs)
                repo.checkpoint(campaignId, "BEAT_DONE", activeStep.id)
                return BeatProgressionOutcome(
                    beatCompleted = true,
                    beatFailedWithComplication = true,
                    statusMessages = msgs,
                    updatedSheet = recoveredSheet
                )
            }
        }

        return BeatProgressionOutcome(
            beatFailedWithComplication = true,
            statusMessages = listOf("Woke up 4 hours later with $recoveredHp HP ($goldLoss gold lost)."),
            updatedSheet = recoveredSheet
        )
    }

    suspend fun applyWorldMutation(
        repo: StoryRepository,
        campaignId: String,
        questId: String,
        mutation: WorldMutationSpec
    ): String = repo.runAtomicTransaction(campaignId) {
        val dao = repo
        val state = dao.getState(campaignId) ?: StoryStateEntity(campaignId)
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())

        if (mutation.factionName.isNotBlank()) {
            val factions = dao.getFactions(campaignId)
            val faction = factions.firstOrNull { it.name.equals(mutation.factionName, ignoreCase = true) }
            if (faction != null) {
                val newInfluence = FactionInfluenceTier.shift(faction.influence, mutation.factionInfluenceDelta)
                if (newInfluence != faction.influence) {
                    dao.saveFaction(faction.copy(influence = newInfluence))
                }
                if (mutation.factionStandingDelta != 0) {
                    repo.recordConsequenceEvent(
                        campaignId = campaignId,
                        spec = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceSpec(
                            type = if (mutation.factionStandingDelta > 0) {
                                com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.HELP_NPC
                            } else {
                                com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.HARM_SETTLEMENT
                            },
                            summary = "${faction.name} standing shifted (${if (mutation.factionStandingDelta > 0) "+${mutation.factionStandingDelta}" else "${mutation.factionStandingDelta}"}).",
                            targetFactionId = faction.id,
                            explicitTargetAttitudeDelta = 0,
                            explicitFactionDelta = mutation.factionStandingDelta,
                            explicitSettlementDelta = 0,
                            allowWitnesses = false,
                            countAsFriction = false
                        )
                    )
                }
            }
        }

        if (mutation.settlementName.isNotBlank() && mutation.newControllingFaction.isNotBlank()) {
            repo.updateSettlementControl(campaignId, mutation.settlementName, mutation.newControllingFaction)
        }

        if (mutation.unlockEdgeFrom.isNotBlank() && mutation.unlockEdgeTo.isNotBlank()) {
            val edges = dao.getEdges(campaignId)
            val locs = dao.getLocations(campaignId)
            val fromLoc = locs.firstOrNull { it.name.equals(mutation.unlockEdgeFrom, ignoreCase = true) || it.id == mutation.unlockEdgeFrom }
            val toLoc = locs.firstOrNull { it.name.equals(mutation.unlockEdgeTo, ignoreCase = true) || it.id == mutation.unlockEdgeTo }
            if (fromLoc != null && toLoc != null) {
                edges.filter {
                    (it.fromId == fromLoc.id && it.toId == toLoc.id) || (it.fromId == toLoc.id && it.toId == fromLoc.id)
                }.forEach { edge ->
                    dao.saveEdge(edge.copy(locked = false, hidden = false))
                }
            }
        }

        if (mutation.npcStatusUpdates.isNotEmpty()) {
            val npcs = dao.getNpcs(campaignId)
            for ((npcName, newStatus) in mutation.npcStatusUpdates) {
                val npc = npcs.firstOrNull { it.name.equals(npcName, ignoreCase = true) } ?: continue
                dao.saveNpc(npc.copy(status = newStatus.uppercase()))
            }
        }

        val refreshedState = dao.getState(campaignId) ?: state
        val refreshedFlags = runCatching { JSONObject(refreshedState.flags) }.getOrDefault(flagsObj)

        val factText = mutation.worldFactText.trim().let { raw ->
            if (raw.isBlank()) "" else if (raw.startsWith("[Day ")) raw else "[Day ${refreshedState.day}] $raw"
        }
        if (factText.isNotBlank()) {
            val facts = NestedFlagsCodec.getWorldFacts(refreshedFlags)
            if (facts.none { it.equals(factText, ignoreCase = true) }) {
                facts.add(factText)
                NestedFlagsCodec.setWorldFacts(refreshedFlags, facts.takeLast(NestedFlagsCodec.MAX_WORLD_FACTS))
            }
            dao.saveEvent(
                StoryEventEntity(
                    id = UUID.randomUUID().toString(),
                    campaignId = campaignId,
                    day = refreshedState.day,
                    minute = refreshedState.minuteOfDay,
                    type = "WORLD_FACT",
                    payload = factText,
                    source = "APP",
                    applied = true
                )
            )
        }

        if (mutation.followUpHookTitle.isNotBlank()) {
            val existingQuests = dao.getQuests(campaignId)
            if (existingQuests.none { it.title.equals(mutation.followUpHookTitle, ignoreCase = true) }) {
                val nextRoster = StoryRepository.nextRosterId("Q", existingQuests.map { it.rosterId })
                val newQuestId = "${campaignId}_FU_$nextRoster"
                dao.saveQuest(
                    QuestEntity(
                        id = newQuestId,
                        campaignId = campaignId,
                        rosterId = nextRoster,
                        title = mutation.followUpHookTitle,
                        status = "OFFERED",
                        sortIndex = existingQuests.size
                    )
                )
                NestedFlagsCodec.putArcMeta(
                    refreshedFlags,
                    ArcMetaSpec(
                        questId = newQuestId,
                        arcTier = "OPEN_WORLD_HOOK",
                        discoveryState = ArcDiscoveryState.RUMORED,
                        rumorText = mutation.followUpHookSummary.ifBlank { mutation.followUpHookTitle },
                        deadlineDay = refreshedState.day + 5
                    )
                )
            }
        }

        repo.saveStateLocked(campaignId, refreshedState.copy(flags = refreshedFlags.toString()))
        factText
    }

    suspend fun tickBackgroundArcClocks(
        repo: StoryRepository,
        campaignId: String,
        newDay: Int
    ): List<String> {
        val dao = repo
        val state = dao.getState(campaignId) ?: return emptyList()
        if (state.legacyMode) return emptyList()

        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        if (EpisodeRunner.isClosedCircleActive(flagsObj)) return emptyList()
        val activeCrawl = NestedFlagsCodec.getActiveCrawl(flagsObj)
        val allMeta = NestedFlagsCodec.getAllArcMeta(flagsObj)
        val quests = dao.getQuests(campaignId)
        val notifications = mutableListOf<String>()

        for ((questId, meta) in allMeta) {
            if (meta.discoveryState == ArcDiscoveryState.RESOLVED) continue
            val quest = quests.firstOrNull { it.id == questId } ?: continue

            // Undiscovered hook cap: cannot expire before becoming RUMORED with >= 3 days buffer
            if (meta.discoveryState == ArcDiscoveryState.UNDISCOVERED) {
                val penultimate = (meta.maxClockStage - 1).coerceAtLeast(1)
                if (meta.deadlineDay in 1..newDay || meta.clockStage + 1 >= penultimate) {
                    val bufferedDeadline = maxOf(meta.deadlineDay, newDay + 3)
                    NestedFlagsCodec.putArcMeta(
                        flagsObj,
                        meta.copy(
                            discoveryState = ArcDiscoveryState.RUMORED,
                            clockStage = penultimate,
                            deadlineDay = bufferedDeadline
                        )
                    )
                    val rumor = meta.rumorText.ifBlank { "Rumors spread about ${quest.title}." }
                    flagsObj.put("activeRumor", rumor)
                    notifications.add(rumor)
                } else {
                    NestedFlagsCodec.putArcMeta(flagsObj, meta.copy(clockStage = meta.clockStage + 1))
                }
                continue
            }

            // Mid-crawl grace lock for active crawl's parent arc
            if (activeCrawl != null && activeCrawl.questId == questId) {
                continue
            }

            if (meta.deadlineDay in 1 until newDay && (quest.status == "OFFERED" || quest.status == "ACTIVE")) {
                if (activeCrawl != null) {
                    // Queue external background world events until player exits crawl
                    val pending = NestedFlagsCodec.getPendingWorldEvents(flagsObj)
                    if (pending.none { it.questId == questId }) {
                        pending.add(PendingWorldEvent(questId, meta.onUnchecked))
                        NestedFlagsCodec.setPendingWorldEvents(flagsObj, pending)
                    }
                    dao.saveQuest(quest.copy(status = "FAILED"))
                    NestedFlagsCodec.putArcMeta(flagsObj, meta.copy(discoveryState = ArcDiscoveryState.RESOLVED))
                } else {
                    dao.saveQuest(quest.copy(status = "FAILED"))
                    NestedFlagsCodec.putArcMeta(flagsObj, meta.copy(discoveryState = ArcDiscoveryState.RESOLVED))
                    repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))
                    val fact = applyWorldMutation(repo, campaignId, questId, meta.onUnchecked)
                    if (fact.isNotBlank()) notifications.add(fact)
                    // Sync worldFacts and arcsMeta written by applyWorldMutation into local flagsObj so the final save never clobbers them
                    dao.getState(campaignId)?.let { postMut ->
                        val postMutFlags = runCatching { JSONObject(postMut.flags) }.getOrNull()
                        if (postMutFlags != null) {
                            NestedFlagsCodec.setWorldFacts(flagsObj, NestedFlagsCodec.getWorldFacts(postMutFlags))
                            postMutFlags.optJSONObject("arcsMeta")?.let { freshArcs ->
                                flagsObj.put("arcsMeta", JSONObject(freshArcs.toString()))
                            }
                        }
                    }
                    repo.checkpoint(campaignId, "ARC_UNCHECKED", questId)
                }
            }
        }

        val freshState = dao.getState(campaignId) ?: state
        repo.saveStateLocked(campaignId, freshState.copy(flags = flagsObj.toString()))
        return notifications
    }

    suspend fun flushPendingWorldEvents(
        repo: StoryRepository,
        campaignId: String,
        factsAdded: MutableList<String>,
        messages: MutableList<String>
    ) {
        val dao = repo
        val state = dao.getState(campaignId) ?: return
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val pending = NestedFlagsCodec.getPendingWorldEvents(flagsObj)
        if (pending.isEmpty()) return
        NestedFlagsCodec.setPendingWorldEvents(flagsObj, emptyList())
        repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))
        for (evt in pending) {
            val fact = applyWorldMutation(repo, campaignId, evt.questId, evt.mutation)
            if (fact.isNotBlank()) {
                factsAdded.add(fact)
                messages.add("While you were away: $fact")
            }
            repo.checkpoint(campaignId, "ARC_UNCHECKED", evt.questId)
        }
    }

    private suspend fun advanceToNextBeat(
        repo: StoryRepository,
        campaignId: String,
        quest: QuestEntity,
        doneStep: QuestStepEntity,
        messages: MutableList<String>
    ) {
        val dao = repo
        dao.saveQuestStep(doneStep.copy(status = "DONE"))
        val qSteps = dao.getQuestSteps(campaignId).filter { it.questId == quest.id }.sortedBy { it.idx }
        val next = qSteps.firstOrNull { it.status == "PENDING" }
        if (next != null) {
            dao.saveQuestStep(next.copy(status = "ACTIVE"))
            messages.add("Next objective: ${next.text}")
        }
    }

    private suspend fun exitCrawlToOverworld(
        repo: StoryRepository,
        campaignId: String,
        crawl: ActiveCrawlState
    ) {
        val currentLoc = repo.getState(campaignId)?.currentLocationId.orEmpty()
        val returnLoc = crawl.returnLocationId.ifBlank { currentLoc }
        repo.movePlayerTo(campaignId, returnLoc) { st, fl ->
            NestedFlagsCodec.setActiveCrawl(fl, null)
            st
        }
    }

    private suspend fun handleMidCrawlFailure(
        repo: StoryRepository,
        campaignId: String,
        quest: QuestEntity,
        step: QuestStepEntity,
        crawl: ActiveCrawlState,
        sheet: CharacterSheet?,
        reason: String
    ): BeatProgressionOutcome {
        val dao = repo
        val state = dao.getState(campaignId) ?: StoryStateEntity(campaignId)
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val arcMeta = NestedFlagsCodec.getArcMeta(flagsObj, quest.id) ?: ArcMetaSpec(quest.id)

        if (crawl.isClimax) {
            dao.saveQuest(quest.copy(status = "FAILED"))
            NestedFlagsCodec.putArcMeta(flagsObj, arcMeta.copy(discoveryState = ArcDiscoveryState.RESOLVED))
            repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))
            val fact = applyWorldMutation(repo, campaignId, quest.id, arcMeta.onFailure)
            repo.checkpoint(campaignId, "ARC_FAILED", quest.id)
            return BeatProgressionOutcome(
                arcResolved = true,
                arcOutcome = "FAILED",
                worldFactsAdded = listOfNotNull(fact.takeIf { it.isNotBlank() }),
                statusMessages = listOf("$reason. Arc failed: ${quest.title}"),
                updatedSheet = sheet
            )
        } else {
            NestedFlagsCodec.putArcMeta(flagsObj, arcMeta.copy(complicationState = "CRAWL_FAILED", entryState = CrawlEntryState.HIGH_ALERT))
            repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))
            val msgs = mutableListOf("$reason. Moving forward under complication.")
            advanceToNextBeat(repo, campaignId, quest, step, msgs)
            repo.checkpoint(campaignId, "BEAT_DONE", step.id)
            return BeatProgressionOutcome(
                beatCompleted = true,
                beatFailedWithComplication = true,
                statusMessages = msgs,
                updatedSheet = sheet
            )
        }
    }

    private fun buildFallbackCrawlSpec(
        quest: QuestEntity,
        step: QuestStepEntity,
        beatMeta: BeatMetaSpec,
        siteLoc: LocationEntity
    ): DungeonCrawlSpec {
        val topology = beatMeta.crawlTopology
        val targetRoom = beatMeta.targetRoomName.ifBlank { "${siteLoc.name} Sanctum" }
        val rooms = when (topology) {
            CrawlTopology.SINGLE_SITE_ENCOUNTER -> listOf(
                CrawlRoomSpec("R1", siteLoc.name, siteLoc.region, enemyName = "Guard", enemyCount = 2, isObjectiveRoom = true)
            )
            CrawlTopology.EXPLORATION_ROOMS -> listOf(
                CrawlRoomSpec("R1", "${siteLoc.name} Entry", "Threshold of ${siteLoc.name}."),
                CrawlRoomSpec("R2", "West Wing", "Dusty side hall.", enemyName = "Guard", enemyCount = 1),
                CrawlRoomSpec("R3", "Central Hall", "Main chamber.", enemyName = "Guard", enemyCount = 1),
                CrawlRoomSpec("R4", targetRoom, step.text, enemyName = "Leader", enemyCount = 1, isObjectiveRoom = true)
            )
            CrawlTopology.LINEAR_GAUNTLET -> listOf(
                CrawlRoomSpec("R1", "${siteLoc.name} Gate", "Outer entry.", enemyName = "Guard", enemyCount = 1, canBypassWhenDisguised = true),
                CrawlRoomSpec("R2", "Inner Corridor", "Guarded passage.", enemyName = "Guard", enemyCount = 1, canBypassWhenDisguised = true),
                CrawlRoomSpec("R3", targetRoom, step.text, enemyName = "Leader", enemyCount = 1, isObjectiveRoom = true)
            )
        }
        return DungeonCrawlSpec(
            questId = quest.id,
            stepId = step.id,
            siteLocationId = siteLoc.id,
            siteName = siteLoc.name,
            topology = topology,
            objectiveText = step.text,
            targetRoomName = targetRoom,
            rewardItem = beatMeta.rewardItem.ifBlank { step.carryItem.orEmpty() },
            isClimax = beatMeta.isClimax,
            rooms = rooms
        )
    }

    private fun shiftInfluence(current: String, delta: Int): String =
        FactionInfluenceTier.shift(current, delta)

    private fun matchesLoc(ref: String, currentLocId: String, locations: List<LocationEntity>): Boolean {
        val r = ref.trim()
        if (r.isBlank()) return false
        val target = locations.firstOrNull { it.id == r || it.rosterId.equals(r, ignoreCase = true) || it.name.equals(r, ignoreCase = true) }
        return r == currentLocId || target?.id == currentLocId
    }

    private fun matchesNpc(ref: String, currentNpcId: String?, npcs: List<NpcEntity>): Boolean {
        val r = ref.trim()
        if (r.isBlank() || currentNpcId.isNullOrBlank()) return false
        val target = npcs.firstOrNull { it.id == r || it.rosterId.equals(r, ignoreCase = true) || it.name.equals(r, ignoreCase = true) }
        return r == currentNpcId || target?.id == currentNpcId
    }
}
