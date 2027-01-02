package com.dmgallery.campfire.dnd

import com.dmgallery.campfire.*
import org.json.JSONObject
import kotlin.math.abs

data class TurnResult(
    val narrationText: String,
    val rollCardStats: String,
    val combatTriggered: Boolean,
    val encounterEnemyRole: String?,
    val revealedClue: TrackedClue?,
    val activeConversationNpcName: String? = null,
    val speakerName: String? = null,
    val interactionMode: ChatInteractionMode = ChatInteractionMode.NARRATION,
    val conversationEndNotice: String? = null,
    val npcInitiatedApproach: String? = null,
    val npcInitiatedOpeningLine: String? = null,
    val debugPrompt: String = "",
    val npcInitiatedDebugPrompt: String = "",
    val combatEnemyCount: Int = 1,
    val combatExtraEnemies: List<Pair<String, Int>> = emptyList(),
    val episodeMessages: List<String> = emptyList(),
    val encounterId: String = "",
    val encounterTargetNpcIds: Map<String, String> = emptyMap(),
    val encounterTargetRoles: Map<String, String> = emptyMap(),
    val worldBulletins: List<String> = emptyList(),
    val openingAttackInput: String? = null,
    val openingAttackIsMelee: Boolean = false
)

class TurnEngine(
    val storyRepository: StoryRepository,
    private val clueDirector: ClueDirector = ClueDirector(pityThreshold = 2),
    private val actionClassifier: ActionClassifier = ActionClassifier(),
    private val walkableExplorationEnabled: Boolean = false
) {
    /**
     * Validates a proposed entity expansion (Clarified Design gate):
     * 1. Attached: parentRef must exist (location, faction, quest step).
     * 2. Registered before use: assign new ID, save entity, then reference.
     * 3. Non-contradictory: name must not duplicate an existing entity or resurrect a dead NPC.
     * 4. No stealth main secrets / quest goals.
     */
    suspend fun validateAndRegisterExpansion(
        campaignId: String,
        type: String, // "LOCATION" or "NPC"
        name: String,
        parentRef: String,
        description: String
    ): Boolean {
        val cleanName = name.trim()
        if (cleanName.isBlank()) return false
        val dao = storyRepository

        val existingLocs = dao.getLocations(campaignId)
        val existingNpcs = dao.getNpcs(campaignId)

        // Gate 3: Check name collisions
        if (existingLocs.any { it.name.equals(cleanName, ignoreCase = true) }) return false
        if (existingNpcs.any { it.name.equals(cleanName, ignoreCase = true) }) return false

        // Gate 1: Check attachment
        val parentLoc = existingLocs.firstOrNull { it.id == parentRef || it.name.equals(parentRef, ignoreCase = true) }
        val parentLocId = parentLoc?.id ?: return false

        // Gate 2: Assign next ID & save
        return when (type.uppercase()) {
            "LOCATION" -> {
                val newRosterId = StoryRepository.nextRosterId("P", existingLocs.map { it.rosterId })
                val newEntity = LocationEntity(
                    id = "${campaignId}_$newRosterId",
                    campaignId = campaignId,
                    rosterId = newRosterId,
                    name = cleanName,
                    region = description.ifBlank { "Location attached to ${parentLoc?.name ?: "region"}" },
                    visited = false,
                    autoCreated = true
                )
                dao.saveLocation(newEntity)
                DndLogger.logTag("EXPANSION_GATE", "Registered expanded location $cleanName ($newRosterId) attached to $parentLocId")
                true
            }
            "NPC" -> {
                val newRosterId = StoryRepository.nextRosterId("N", existingNpcs.map { it.rosterId })
                val newEntity = NpcEntity(
                    id = "${campaignId}_$newRosterId",
                    campaignId = campaignId,
                    rosterId = newRosterId,
                    name = cleanName,
                    homeLocationId = parentLocId,
                    lastSeenLocationId = parentLocId,
                    status = "ALIVE",
                    attitude = 0,
                    metState = "HEARD_OF"
                )
                dao.saveNpc(newEntity)
                DndLogger.logTag("EXPANSION_GATE", "Registered expanded NPC $cleanName ($newRosterId) attached to $parentLocId")
                true
            }
            else -> false
        }
    }

    private suspend fun clearActiveRoomMapIdOnMove(dao: StoryRepository, campaignId: String) {
        storyRepository.updateStateFlags(campaignId, createIfMissing = false) { stNow, flNow ->
            NestedFlagsCodec.setActiveRoomMapId(flNow, null)
            stNow
        }
    }

    private suspend fun resolveRoomLayoutNotesForTurn(
        dao: StoryRepository,
        campaignId: String,
        locId: String,
        activeSkin: CampaignSkin,
        fallbackNotes: String
    ): String {
        if (!walkableExplorationEnabled || !dao.hasRoomMapStorage) return fallbackNotes
        val curLocEntity = dao.getLocations(campaignId).firstOrNull { it.id == locId }
        if (DndTownMapGenerator.isSettlementOrTownLocation(curLocEntity)) {
            DndTownMapGenerator.resolveOrCreateTownMaps(
                campaignId = campaignId,
                settlementLocation = curLocEntity,
                storyRepository = dao,
                skin = activeSkin
            )
        } else {
            DndRoomService.resolveOrCreateRoomMap(
                campaignId = campaignId,
                location = curLocEntity,
                floorIndex = 0,
                storyRepository = dao,
                skin = activeSkin
            )
        }
        return dao.getLocations(campaignId).firstOrNull { it.id == locId }?.layoutNotes ?: fallbackNotes
    }

    private data class TurnSkillRollOutcome(
        val isSuccess: Boolean,
        val outcomeTier: RollOutcomeTier,
        val rollStats: String,
        val outcomeText: String
    )

    private suspend fun resolveTurnSkillRoll(
        campaignId: String,
        locId: String,
        locName: String,
        effectiveRollSkill: String,
        classified: ClassifiedAction,
        matchedTriggerRecord: ClueEntity?,
        effectiveDcOverride: Int?,
        metNpcIdForBeat: String?,
        presentNpcs: List<NpcEntity>,
        alliedPersuasionAdvantage: Boolean,
        sheet: CharacterSheet?,
        rollRandom: kotlin.random.Random
    ): TurnSkillRollOutcome {
        val res = RollEngine.modifierFor(sheet, effectiveRollSkill)
        val targetNpc = metNpcIdForBeat?.let { id -> presentNpcs.firstOrNull { it.id == id } } ?: presentNpcs.firstOrNull()
        val baseRollMode = if (effectiveRollSkill.equals("Persuasion", ignoreCase = true) &&
            (NestedArcEngine.hasPersuasionAdvantage(targetNpc) || alliedPersuasionAdvantage)
        ) {
            RollMode.ADVANTAGE
        } else {
            RollMode.NORMAL
        }
        val allyHelp = AllyBriefingEngine.resolveAllyHelpForPlayer(
            repo = storyRepository,
            campaignId = campaignId,
            currentLocationId = locId,
            skill = effectiveRollSkill,
            alreadyHasAdvantage = baseRollMode == RollMode.ADVANTAGE
        )
        val rollMode = if (allyHelp.grantAdvantage) RollMode.ADVANTAGE else baseRollMode
        val finalDcOverride = if (allyHelp.dcAdjustment != 0) {
            val baseDc = effectiveDcOverride ?: classified.difficulty.dc()
            (baseDc + allyHelp.dcAdjustment).coerceAtLeast(5)
        } else {
            effectiveDcOverride
        }
        val rollKey = matchedTriggerRecord?.rosterId?.takeIf { it.isNotBlank() } ?: effectiveRollSkill.lowercase()
        val rollRes = RollEngine.resolveAndReport(
            repo = storyRepository,
            campaignId = campaignId,
            rollKey = rollKey,
            resolved = res,
            difficulty = classified.difficulty,
            mode = rollMode,
            random = rollRandom,
            dcOverride = finalDcOverride,
            sheet = sheet
        )
        val helpSuffix = if (allyHelp.helped && allyHelp.note.isNotBlank()) " (${allyHelp.note})" else ""
        val outcomeText = when {
            rollRes.success -> "Succeeded on $effectiveRollSkill check (${rollRes.outcomeTier.name}).$helpSuffix"
            rollRes.outcomeTier == RollOutcomeTier.NEAR_MISS -> {
                if (classified.isAttackIntent) {
                    "Glancing miss on $effectiveRollSkill check (${rollRes.total} vs DC ${rollRes.dc}); no damage taken.$helpSuffix"
                } else {
                    "Partial success (near miss) on $effectiveRollSkill check (${rollRes.total} vs DC ${rollRes.dc}) — you scrape through at a minor cost (time slips or tension rises; no unexplained injury).$helpSuffix"
                }
            }
            else -> {
                val lowerSkill = effectiveRollSkill.lowercase()
                if (lowerSkill.contains("stealth") || lowerSkill.contains("sleight") || lowerSkill.contains("thieves")) {
                    NpcGossipEngine.recordRoomEvent(
                        repo = storyRepository,
                        campaignId = campaignId,
                        locationId = locId,
                        kind = SecretKind.FAILED_STEALTH_OR_THEFT,
                        summary = "Someone was spotted trying to sneak or pilfer in $locName."
                    )
                }
                "Failed on $effectiveRollSkill check (${rollRes.outcomeTier.name}).$helpSuffix"
            }
        }
        return TurnSkillRollOutcome(
            isSuccess = rollRes.success,
            outcomeTier = rollRes.outcomeTier,
            rollStats = RollEngine.resultMessage(rollRes),
            outcomeText = outcomeText
        )
    }

    private fun validateNarrationAttackTarget(
        actionText: String,
        classified: ClassifiedAction,
        locName: String,
        presentNpcs: List<NpcEntity>,
        allNpcs: List<NpcEntity>,
        locations: List<LocationEntity>
    ): TurnResult? {
        if (!classified.isAttackIntent || ConsequenceEngine.isHypotheticalOrNegated(actionText)) return null
        val matchedPresentTarget = NpcNameMatcher.findBestMatch(actionText, presentNpcs)
            ?: classified.targetId?.let { tid -> presentNpcs.firstOrNull { it.id == tid } }
        if (matchedPresentTarget != null) return null

        val absentTarget = NpcConversationEngine.detectAbsentNamedNpc(actionText, presentNpcs, allNpcs, locations)
        if (absentTarget != null) {
            val (absNpc, absLoc) = absentTarget
            return TurnResult(
                narrationText = "${absNpc.name} isn't here — they're in $absLoc.",
                rollCardStats = "",
                combatTriggered = false,
                encounterEnemyRole = null,
                revealedClue = null,
                interactionMode = ChatInteractionMode.NARRATION,
                debugPrompt = "=== ATTACK TARGET ABSENT (0 LLM CALLS) ==="
            )
        }
        val deadOrDown = NpcNameMatcher.findBestMatch(
            actionText,
            allNpcs.filter { it.status.equals("DEAD", ignoreCase = true) || it.status.equals("UNCONSCIOUS", ignoreCase = true) }
        )
        if (deadOrDown != null) {
            return TurnResult(
                narrationText = "${deadOrDown.name} is already down.",
                rollCardStats = "",
                combatTriggered = false,
                encounterEnemyRole = null,
                revealedClue = null,
                interactionMode = ChatInteractionMode.NARRATION,
                debugPrompt = "=== ATTACK TARGET ALREADY DOWN (0 LLM CALLS) ==="
            )
        }
        if (presentNpcs.isEmpty()) {
            return TurnResult(
                narrationText = "There is no valid target here in $locName to attack.",
                rollCardStats = "",
                combatTriggered = false,
                encounterEnemyRole = null,
                revealedClue = null,
                interactionMode = ChatInteractionMode.NARRATION,
                debugPrompt = "=== ATTACK NO PRESENT TARGET (0 LLM CALLS) ==="
            )
        }
        return null
    }

    private fun resolveBareOptionOrStaleResult(
        playerInput: String,
        convState: ConversationModeState,
        flagsObj: JSONObject,
        locId: String
    ): Pair<String?, TurnResult?> {
        val bareOptIndex = if (convState.mode != ChatInteractionMode.CONVERSATION) {
            InputRouteClassifier.parseBareOptionNumber(playerInput)
        } else null
        if (bareOptIndex == null) return playerInput to null
        val curEpoch = NestedFlagsCodec.getSceneEpoch(flagsObj)
        val storedOpts = NestedFlagsCodec.getLastGeneratedOptions(flagsObj)
        val isFresh = storedOpts != null &&
            storedOpts.epoch == curEpoch &&
            storedOpts.locationId == locId &&
            bareOptIndex in 1..storedOpts.options.size
        return if (isFresh) {
            storedOpts.options[bareOptIndex - 1] to null
        } else {
            null to TurnResult(
                narrationText = "No option #$bareOptIndex is available right now — type what you want to do.",
                rollCardStats = "",
                combatTriggered = false,
                encounterEnemyRole = null,
                revealedClue = null,
                activeConversationNpcName = null,
                speakerName = null,
                interactionMode = ChatInteractionMode.NARRATION,
                debugPrompt = "=== BARE OPTION STALE/OUT-OF-RANGE (0 LLM CALLS) ===\nRequested: $bareOptIndex\nStoredEpoch: ${storedOpts?.epoch}\nCurrentEpoch: $curEpoch"
            )
        }
    }

    suspend fun executeTurn(
        campaignId: String,
        playerInput: String,
        skin: CampaignSkin? = null,
        isPlayProfile: Boolean = true,
        roster: CampaignRoster? = null,
        sheet: CharacterSheet? = null,
        recentExchangeSummary: String = "",
        rollRandom: kotlin.random.Random = kotlin.random.Random.Default,
        llmSummarize: (suspend (systemPrompt: String, userPrompt: String) -> String)? = null,
        llmGenerate: suspend (systemPrompt: String, userPrompt: String) -> String
    ): TurnResult {
        val result = executeTurnInternal(
            campaignId = campaignId,
            playerInput = playerInput,
            skin = skin,
            isPlayProfile = isPlayProfile,
            roster = roster,
            sheet = sheet,
            recentExchangeSummary = recentExchangeSummary,
            rollRandom = rollRandom,
            llmSummarize = llmSummarize,
            llmGenerate = llmGenerate
        )
        val drained = EpisodeRunner.drainPendingMessages(storyRepository, campaignId)
        val pendingEnc = EpisodeRunner.drainPendingEncounter(storyRepository, campaignId)
        var finalResult = if (drained.isEmpty()) result else result.copy(episodeMessages = drained)
        if (pendingEnc != null && !finalResult.combatTriggered) {
            finalResult = finalResult.copy(
                combatTriggered = true,
                encounterEnemyRole = pendingEnc.enemyRole,
                combatEnemyCount = pendingEnc.enemyCount
            )
        }
        return finalResult
    }

    private suspend fun executeTurnInternal(
        campaignId: String,
        playerInput: String,
        skin: CampaignSkin? = null,
        isPlayProfile: Boolean = true,
        roster: CampaignRoster? = null,
        sheet: CharacterSheet? = null,
        recentExchangeSummary: String = "",
        rollRandom: kotlin.random.Random = kotlin.random.Random.Default,
        llmSummarize: (suspend (systemPrompt: String, userPrompt: String) -> String)? = null,
        llmGenerate: suspend (systemPrompt: String, userPrompt: String) -> String
    ): TurnResult {

        val dao = storyRepository
        val state = dao.getState(campaignId) ?: StoryStateEntity(campaignId)
        val locations = dao.getLocations(campaignId)
        val edges = dao.getEdges(campaignId)
        var npcs = dao.getNpcs(campaignId)

        val activeSkin = skin ?: CampaignAliasResolver.getActiveSkin() ?: CampaignSkin.defaultFantasy()

        val locMap = locations.associateBy { it.id }
        val curLoc = locMap[state.currentLocationId] ?: locations.firstOrNull()

        var locId = curLoc?.id ?: if (locations.isNotEmpty()) locations.first().id else "P1"
        var locName = curLoc?.name ?: "Current Area"
        var locDesc = curLoc?.baseDescription?.ifBlank { curLoc.region }?.ifBlank { "You are at $locName." } ?: "You are at $locName."
        var locLayoutNotes = curLoc?.layoutNotes.orEmpty()

        var connectedEdges = edges.filter { !it.locked && !it.hidden && (it.fromId == locId || it.toId == locId) }
        var connectedLocIds = connectedEdges.map { if (it.fromId == locId) it.toId else it.fromId }.distinct()
        var exits = connectedLocIds.mapNotNull { id -> locMap[id]?.let { id to it.name } }

        // Promote visibly present ALIVE non-hidden/non-secret NPCs at current location to MET
        // (preserving scripted masked-stranger mystery intros until spoken to) so narration,
        // combat, Journal People, and STATE share one committed identity (Amendment 4).
        if (locId.isNotBlank()) {
            val promotedCount = dao.promoteVisiblyPresentNpcsAtLocation(
                campaignId = campaignId,
                locationId = locId,
                skipMaskedStrangerArchetypes = true
            )
            if (promotedCount > 0) {
                npcs = dao.getNpcs(campaignId)
            }
        }
        var presentNpcs = npcs.filter { dao.isVisiblyPresentAt(it, locId) }
        var presentNpcPairs = presentNpcs.map { it.id to it.name }
        var presentNpcNames = presentNpcs.map { it.name }

        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val activeCrawl = NestedFlagsCodec.getActiveCrawl(flagsObj)
        val pinnedQuestId = NestedFlagsCodec.getPinnedQuestId(flagsObj)
        val allQuests = dao.getQuests(campaignId)
        val allSteps = dao.getQuestSteps(campaignId)
        val allClueEntitiesInitial = dao.getClues(campaignId)

        // Secret terms from uncompleted ACQUIRE steps (e.g. "Cultist Robes") that must NEVER leak into the narrator prompt early
        val unacquiredSecretItems = allSteps
            .filter { it.status != "DONE" }
            .mapNotNull { step ->
                val meta = BeatMetaSpec.fromRoutesColumn(step.routes)
                if (meta.beatType == ArcBeatType.ACQUIRE) {
                    meta.rewardItem.ifBlank { step.carryItem.orEmpty() }.trim().takeIf { it.isNotBlank() }
                } else null
            }
            .filter { item -> sheet?.inventory?.none { it.name.equals(item, ignoreCase = true) } != false }
        val foundClueTexts = allClueEntitiesInitial.filter { it.found }.map { "${it.title} ${it.text}" }
        val secretMarkers = listOf("hidden", "secret", "cover", "spy", "traitor", "disguise")

        fun isNpcExposedByClue(npc: NpcEntity): Boolean =
            foundClueTexts.any { it.contains(npc.name, ignoreCase = true) }

        fun containsSecretLeak(text: String, npcExposed: Boolean): Boolean {
            if (text.isBlank()) return false
            val lower = text.lowercase()
            if (unacquiredSecretItems.any { lower.contains(it.lowercase()) }) return true
            if (!npcExposed && secretMarkers.any { lower.contains(it) }) return true
            return false
        }

        // Distinct voice archetype per NPC in the scene (round-robin fallback prevents collisions)
        val voiceTypes = VoiceArchetype.values()
        fun buildBeatNpcs(npcList: List<NpcEntity>, roomPois: List<String>): List<BeatNpc> {
            val usedVoices = mutableSetOf<VoiceArchetype>()
            return npcList.mapIndexed { idx, npc ->
                val preferred = voiceTypes[abs(npc.id.hashCode()) % voiceTypes.size]
                val va = if (usedVoices.add(preferred)) preferred else {
                    voiceTypes.firstOrNull { it !in usedVoices }?.also { usedVoices.add(it) }
                        ?: voiceTypes[(abs(npc.id.hashCode()) + idx) % voiceTypes.size]
                }
                val exposed = isNpcExposedByClue(npc)
                val publicRole = NestedFlagsCodec.getNpcProfile(flagsObj, npc.id)?.publicRole?.takeIf { it.isNotBlank() } ?: npc.role
                val safeRole = if (containsSecretLeak(publicRole, exposed)) "Guarded patron" else publicRole
                val safePersonality = if (containsSecretLeak(npc.personality, exposed)) "Watchful and quiet." else npc.personality
                val safeMotivation = if (containsSecretLeak(npc.motivation, exposed)) "" else npc.motivation

                val roleHint = safeRole.trim()

                // Keep NPC Knows strictly inside NpcConversationEngine (CONVERSATION mode) so the DM
                // never blurts out NPC secrets/clues during general NARRATION turns like ordering a drink.
                BeatNpc(
                    id = npc.id,
                    name = NpcConversationEngine.publicDisplayName(npc),
                    voiceArchetype = va,
                    sampleLine = va.getRotatedSampleLine(state.day),
                    attitudeWord = NoteFormat.attitudeLabel(npc.attitude),
                    roleHint = roleHint,
                    publicKnows = emptyList()
                )
            }
        }

        val rawPois = curLoc?.pointsOfInterest.orEmpty()
        var pois = parsePoisClean(rawPois)
        var beatNpcs = buildBeatNpcs(presentNpcs, pois)

        // Location/NPC auto-focus with Journal pin fallback
        val focusedQuest = activeCrawl?.let { c -> allQuests.firstOrNull { it.id == c.questId } }
            ?: allQuests.firstOrNull { q ->
                q.status == "ACTIVE" && allSteps.filter { it.questId == q.id }.sortedBy { it.idx }
                    .firstOrNull { it.status == "ACTIVE" || it.status == "PENDING" }
                    ?.let { s ->
                        s.triggerRef == locId || presentNpcs.any { it.id == s.triggerRef || it.name.equals(s.triggerRef, ignoreCase = true) }
                    } == true
            }
            ?: allQuests.firstOrNull { it.id == pinnedQuestId && it.status == "ACTIVE" }
            ?: allQuests.firstOrNull { it.status == "ACTIVE" }

        val activeSteps = if (focusedQuest != null) allSteps.filter { it.questId == focusedQuest.id }.sortedBy { it.idx } else emptyList()
        val currentStep = activeSteps.firstOrNull { it.status == "ACTIVE" || it.status == "PENDING" }
        val currentBeatMeta = currentStep?.let { BeatMetaSpec.fromRoutesColumn(it.routes) }
        val sceneGoal = activeCrawl?.objectiveText
            ?: currentStep?.playerText?.takeIf { it.isNotBlank() }
            ?: currentStep?.let { PlayerSafeView.sanitizeObjective(it.text, locName) }
            ?: "Explore $locName."

        val convState = NestedFlagsCodec.getConversationState(flagsObj)
        val (resolvedBareText, staleBareResult) = resolveBareOptionOrStaleResult(playerInput, convState, flagsObj, locId)
        if (staleBareResult != null) return staleBareResult
        val effectivePlayerInput = resolvedBareText ?: playerInput

        // 1. Action Classification & Mechanical Outcome
        val worldNpcLocations = npcs
            .filter { it.isPresentAndTalkable() }
            .map { npc ->
                WorldNpcLocation(
                    id = npc.id,
                    name = npc.name,
                    role = npc.role,
                    locationId = npc.lastSeenLocationId.ifBlank { npc.homeLocationId }
                )
            }
        val navigableLocations = locations
            .filter { it.id != curLoc?.parentId }
            .map { it.id to it.name }
        val activeEpisode = NestedFlagsCodec.getActiveEpisode(flagsObj)
        val classified = actionClassifier.classify(
            playerInput = effectivePlayerInput,
            currentLocationExits = exits,
            presentNpcs = presentNpcPairs,
            pois = pois,
            allWorldNpcs = worldNpcLocations,
            allLocations = navigableLocations,
            currentLocationId = locId,
            suppressAccuseRoll = EpisodeRunner.hasAccuseRule(activeEpisode)
        )

        val actionText = effectivePlayerInput

        var outcomeText = "Action attempted."
        var rollStats = ""
        var isSuccess = false
        var lastRollOutcomeTier: RollOutcomeTier? = null

        var newLocationId = locId
        val lowerAction = actionText.lowercase()
        // Never let a post-Leave lastConversationSummary cause the next DM action to reopen dialog
        val npcSpokeLastTurn = recentExchangeSummary.contains('"') &&
            convState.lastConversationSummary.isBlank() &&
            !InputRouteClassifier.blocksImplicitNpcTalk(actionText, presentNpcs)

        // Pending formal accusation confirmation runs FIRST (before rest/wait, Bucket 5, idle, and ally order)
        val pendingAccuseResult = PlayerInputRouter.tryHandlePendingFormalAccusation(
            repo = storyRepository,
            campaignId = campaignId,
            actionText = actionText,
            locName = locName,
            sheet = sheet
        )
        if (pendingAccuseResult != null) return pendingAccuseResult

        // Pending closed-circle start confirmation also runs before rest/wait and before LLM
        val pendingStartResult = PlayerInputRouter.tryHandlePendingEpisodeStart(
            repo = storyRepository,
            campaignId = campaignId,
            actionText = actionText,
            locId = locId,
            locName = locName
        )
        if (pendingStartResult != null) return pendingStartResult

        val restOrPotionResult = tryHandleRestWaitOrPotion(
            campaignId = campaignId,
            actionText = actionText,
            state = state,
            curLoc = curLoc,
            flagsObj = flagsObj,
            sheet = sheet,
            rollRandom = rollRandom
        )
        if (restOrPotionResult != null) return restOrPotionResult

        val routed = PlayerInputRouter.routeTopOfTurn(
            repo = storyRepository,
            campaignId = campaignId,
            actionText = actionText,
            classified = classified,
            locId = locId,
            locName = locName,
            exits = exits,
            locations = locations,
            allNpcs = npcs,
            presentNpcs = presentNpcs,
            pois = pois,
            sceneGoal = sceneGoal,
            activeBeatType = currentBeatMeta?.beatType,
            sheet = sheet,
            llmSummarize = llmSummarize
        )
        if (routed.turnResult != null) return routed.turnResult
        if (routed.bucket == InputBucket.ORDER_ALLY && !routed.orderedAllyId.isNullOrBlank()) {
            return handleAllyOrderTurn(
                campaignId = campaignId,
                actionText = actionText,
                locId = locId,
                locName = locName,
                routed = routed,
                sheet = sheet,
                rollRandom = rollRandom
            )
        }

        // Deterministic condition-gated Rule.actionKeywords & lock-action matching (after ORDER_ALLY, before conversation/rolls/LLM)
        val epActionResult = tryHandleEpisodeKeywordOrLockAction(
            campaignId = campaignId,
            actionText = actionText,
            locId = locId,
            locName = locName,
            presentNpcs = presentNpcs,
            convState = convState,
            activeEpisode = activeEpisode,
            sheet = sheet,
            rollRandom = rollRandom
        )
        if (epActionResult != null) return epActionResult

        // Amendment 7: Validate attack-from-narration target BEFORE entering combat or narration;
        // absent, dead, or nonexistent targets honestly refuse rather than rolling Athletics or spawning phantom foes.
        validateNarrationAttackTarget(actionText, classified, locName, presentNpcs, npcs, locations)?.let { return it }

        val bypassConvForWorldOrQuestAction = convState.mode != ChatInteractionMode.CONVERSATION &&
            (QuestOfferRouter.detectIntent(actionText) != QuestOfferRouter.IntentKind.NONE ||
                InputRouteClassifier.blocksImplicitNpcTalk(actionText, presentNpcs))
        val convFastResult = if (bypassConvForWorldOrQuestAction) {
            null
        } else {
            tryHandleConversationFastPath(
                campaignId = campaignId,
                actionText = actionText,
                lowerAction = lowerAction,
                forceConversationNpc = routed.forceConversationNpc,
                npcSpokeLastTurn = npcSpokeLastTurn,
                classified = classified,
                convState = convState,
                presentNpcs = presentNpcs,
                sheet = sheet,
                llmGenerate = llmGenerate,
                llmSummarize = llmSummarize
            )
        }
        if (convFastResult != null) return convFastResult

        var activeConvNpcId: String? = null
        var metNpcIdForBeat: String? = if (classified.targetId != null && !classified.isMovementIntent) {
            classified.targetId
        } else null

        var justMoved = false
        var previousLocationIdForHook: String? = null
        var destWasVisitedBeforeMove = false
        var roadCombatTriggered = false
        var roadEncounterEnemy: String? = null
        val activeQuestIdsNow = allQuests.filter { it.status == "ACTIVE" }.map { it.id }.toSet()

        val actionLooksLikeSearch = !classified.isMovementIntent && !classified.isAttackIntent && (
            classified.skill in listOf("Investigation", "Perception", "Insight", "Survival", "Arcana") ||
                Regex("\\b(search|inspect|examine|check|look\\s+around|look\\s+at|investigate|booth|hatch|board|clue|clues|eavesdrop|listen|overhear|study|read|pry)\\b", RegexOption.IGNORE_CASE)
                    .containsMatchIn(actionText)
            )

        // Step 3(c): Match active HIDDEN trigger-equipped records at current location BEFORE rolling so we use their exact skill & DC
        val allCluesNow = if (!classified.isMovementIntent && !classified.isAttackIntent) {
            dao.getClues(campaignId)
        } else emptyList()
        val hiddenTriggerRecordsAtLoc = allCluesNow.filter { c ->
            c.locationId == locId &&
                c.active &&
                c.status.equals("HIDDEN", ignoreCase = true) &&
                (c.questId.isNullOrBlank() || c.questId in activeQuestIdsNow) &&
                (c.plainSight || c.triggerSkill.isNotBlank() || c.triggerDc > 0)
        }

        fun skillMatchesTrigger(actionSkill: String?, triggerSkill: String): Boolean {
            if (triggerSkill.isBlank()) return actionLooksLikeSearch
            val trig = triggerSkill.trim().lowercase()
            val act = actionSkill?.trim()?.lowercase().orEmpty()
            if (act == trig) return true
            val searchSkills = setOf("investigation", "perception")
            if (trig in searchSkills && (act in searchSkills || actionLooksLikeSearch)) return true
            return false
        }

        val matchedTriggerRecord = if (actionLooksLikeSearch || classified.requiresRoll) {
            hiddenTriggerRecordsAtLoc.firstOrNull { c ->
                c.plainSight || skillMatchesTrigger(classified.skill, c.triggerSkill)
            }
        } else null
        val effectiveDcOverride: Int? = matchedTriggerRecord?.triggerDc?.takeIf { it > 0 }

        // Item 5a: If the player is inspecting an already-FOUND clue/item (in this room or carried) and no hidden clue matched,
        // describe its full text and what it proves instead of re-rolling or replaying discovery.
        if (matchedTriggerRecord == null && actionLooksLikeSearch) {
            findInspectedFoundClueResult(allCluesNow, locId, sheet, lowerAction)?.let { return it }
        }

        var activeSheet = sheet
        val commerceTransfers = mutableListOf<String>()
        val preAction = tryResolvePreRollActions(dao, campaignId, actionText, classified, sheet, activeSkin)

        val effectiveRollSkill: String? = when {
            preAction.handled -> null
            // Amendment 7: Combat engine owns attack rolls & damage — never roll a bogus Athletics DC 13 skill check on attack-from-narration
            classified.isAttackIntent -> null
            classified.requiresRoll && classified.skill != null -> classified.skill
            matchedTriggerRecord != null && !matchedTriggerRecord.plainSight ->
                matchedTriggerRecord.triggerSkill.ifBlank { "Investigation" }
            else -> null
        }

        if (preAction.handled) {
            outcomeText = preAction.outcomeForNarrator
            if (preAction.succeeded) isSuccess = true
            preAction.updatedSheet?.let { activeSheet = it }
            commerceTransfers.addAll(preAction.transfers)
        } else if (effectiveRollSkill != null) {
            val rollOut = resolveTurnSkillRoll(
                campaignId = campaignId,
                locId = locId,
                locName = locName,
                effectiveRollSkill = effectiveRollSkill,
                classified = classified,
                matchedTriggerRecord = matchedTriggerRecord,
                effectiveDcOverride = effectiveDcOverride,
                metNpcIdForBeat = metNpcIdForBeat,
                presentNpcs = presentNpcs,
                alliedPersuasionAdvantage = preAction.alliedPersuasionAdvantage,
                sheet = sheet,
                rollRandom = rollRandom
            )
            isSuccess = rollOut.isSuccess
            lastRollOutcomeTier = rollOut.outcomeTier
            rollStats = rollOut.rollStats
            outcomeText = rollOut.outcomeText
            if (classified.isAttackIntent) {
                activeConvNpcId = null
            }
        } else if (classified.isMovementIntent && classified.targetId == null) {
            val fallbackText = if (!classified.unresolvedMovementTarget.isNullOrBlank()) {
                "You don't know where ${classified.unresolvedMovementTarget} is right now."
            } else {
                "You can't leave $locName right now — the way out is blocked."
            }
            return TurnResult(
                narrationText = fallbackText,
                rollCardStats = "",
                combatTriggered = false,
                encounterEnemyRole = null,
                revealedClue = null,
                activeConversationNpcName = null,
                speakerName = null,
                interactionMode = ChatInteractionMode.NARRATION,
                debugPrompt = "=== TEMPLATE (MOVEMENT FALLBACK, 0 LLM CALLS) ===\nLocation: $locName\nAction: $actionText"
            )
        } else if (classified.isMovementIntent && classified.targetId != null) {
            val destLoc = locMap[classified.targetId]
            destWasVisitedBeforeMove = destLoc?.visited == true
            val travelRes = TieredMapEngine.travelToLocation(storyRepository, campaignId, classified.targetId, activeSkin)
            if (!travelRes.moved) {
                val destName = destLoc?.name ?: travelRes.toName.ifBlank { "there" }
                val blockedText = travelRes.message.ifBlank { "You can't reach $destName right now — the way is blocked." }
                val borderAmbush = travelRes.roadEncounter.triggered
                return TurnResult(
                    narrationText = blockedText,
                    rollCardStats = "",
                    combatTriggered = borderAmbush,
                    encounterEnemyRole = if (borderAmbush) travelRes.roadEncounter.enemyName else null,
                    combatEnemyCount = if (borderAmbush) travelRes.roadEncounter.enemyCount.coerceAtLeast(1) else 1,
                    revealedClue = null,
                    activeConversationNpcName = null,
                    speakerName = null,
                    interactionMode = ChatInteractionMode.NARRATION,
                    debugPrompt = "=== TEMPLATE (MOVEMENT BLOCKED, 0 LLM CALLS) ===\nLocation: $locName\nTarget: $destName\nReason: ${travelRes.message}"
                )
            }
            outcomeText = when {
                travelRes.roadEncounter.triggered -> "Ambushed on the road: ${travelRes.roadEncounter.description}"
                else -> "Arrived at ${destLoc?.name ?: travelRes.toName}."
            }
            if (travelRes.moved) {
                previousLocationIdForHook = locId
                newLocationId = classified.targetId
                justMoved = newLocationId != locId
                activeConvNpcId = null
                metNpcIdForBeat = null
                if (justMoved) clearActiveRoomMapIdOnMove(dao, campaignId)
                if (travelRes.roadEncounter.triggered) {
                    roadCombatTriggered = true
                    roadEncounterEnemy = travelRes.roadEncounter.enemyName
                }

                // Recompute location, exits, POIs, and present NPCs for the destination!
                val freshNpcs = dao.getNpcs(campaignId)
                locId = newLocationId
                locName = destLoc?.name ?: locName
                locDesc = destLoc?.baseDescription?.ifBlank { destLoc.region }?.ifBlank { "You are at $locName." } ?: "You are at $locName."
                locLayoutNotes = destLoc?.layoutNotes.orEmpty()
                connectedEdges = edges.filter { !it.locked && !it.hidden && (it.fromId == locId || it.toId == locId) }
                connectedLocIds = connectedEdges.map { if (it.fromId == locId) it.toId else it.fromId }.distinct()
                exits = connectedLocIds.mapNotNull { id -> locMap[id]?.let { id to it.name } }
                pois = parsePoisClean(destLoc?.pointsOfInterest.orEmpty())
                presentNpcs = freshNpcs.filter {
                    it.isPresentAndTalkable() &&
                    (it.lastSeenLocationId == locId || (it.lastSeenLocationId.isBlank() && it.homeLocationId == locId))
                }
                presentNpcPairs = presentNpcs.map { it.id to it.name }
                presentNpcNames = presentNpcs.map { it.name }
                beatNpcs = buildBeatNpcs(presentNpcs, pois)
            }
        } else {
            val activeConvNpc = activeConvNpcId?.let { id -> presentNpcs.firstOrNull { it.id == id } }
            if (activeConvNpc != null) {
                isSuccess = true
                outcomeText = "In conversation with ${activeConvNpc.name}."
            } else if (metNpcIdForBeat != null) {
                isSuccess = true
                val spokenNpc = presentNpcs.firstOrNull { it.id == metNpcIdForBeat }
                outcomeText = "Spoke directly with ${spokenNpc?.name ?: "the character"}."
            } else if (Regex("\\b(wait|pass\\s+time|linger|stay)\\b").containsMatchIn(lowerAction)) {
                outcomeText = "You wait in $locName."
            } else {
                outcomeText = "You remain in $locName."
            }
        }

        // Persist updated activeConversationNpcId into StoryStateEntity.flags
        val activeConvNpcObj = activeConvNpcId?.let { id -> presentNpcs.firstOrNull { it.id == id } }
        val activeConvNpcName = activeConvNpcObj?.name
        run {
            val curSt = dao.getState(campaignId) ?: state
            val curFlags = runCatching { JSONObject(curSt.flags) }.getOrDefault(JSONObject())
            NestedFlagsCodec.setActiveConversationNpcId(curFlags, activeConvNpcObj?.id)
            storyRepository.saveStateLocked(campaignId, curSt.copy(flags = curFlags.toString()))
        }

        // Resolve/persist saved room/town layout & sync LocationEntity.layoutNotes BEFORE narration runs
        if (walkableExplorationEnabled && dao.hasRoomMapStorage) {
            locLayoutNotes = resolveRoomLayoutNotesForTurn(dao, campaignId, locId, activeSkin, locLayoutNotes)
        }

        // 2. Discovery & Roll Handling (Step 3c)
        // Trigger-equipped clues (triggerSkill / triggerDc / plainSight) NEVER use ClueDirector pity or cooldown.
        // ClueDirector is kept ONLY for legacy clues without explicit triggers.
        val allClueEntities = dao.getClues(campaignId)
        val legacyClueEntities = allClueEntities.filter { c ->
            val isLegacy = c.active && c.status.equals("HIDDEN", ignoreCase = true) &&
                c.triggerSkill.isBlank() && c.triggerDc == 0 && !c.plainSight
            if (!isLegacy) false
            else {
                val qId = c.questId
                if (qId.isNullOrBlank()) true
                else {
                    val qSteps = allSteps.filter { it.questId == qId }.sortedBy { it.idx }
                    val activeBeatIdx = qSteps.firstOrNull { it.status == "ACTIVE" || it.status == "PENDING" }?.idx ?: 0
                    val clueBeatTag = Regex("_B(\\d+)$").find(c.rosterId)?.groupValues?.get(1)?.toIntOrNull()
                    clueBeatTag == null || clueBeatTag <= activeBeatIdx
                }
            }
        }
        val trackedClues = legacyClueEntities.map {
            TrackedClue(
                title = it.title,
                text = it.text,
                location = it.locationId,
                route = it.route,
                pointsTo = it.pointsTo,
                found = it.found
            )
        }

        val hasEligible = hiddenTriggerRecordsAtLoc.isNotEmpty() ||
            trackedClues.any { !it.found && clueDirector.matchesLocationOrPresentExact(it.location, locId, locName, presentNpcs.map { n -> n.id }, presentNpcNames) }

        val freshStateForFlags = dao.getState(campaignId) ?: state
        val flagsMutable = runCatching { JSONObject(freshStateForFlags.flags) }.getOrDefault(JSONObject())
        val turnsInLoc = flagsMutable.optInt("turnsIn_${locId}", 0) + 1
        val turnsSinceReveal = flagsMutable.optInt("turnsSinceClueReveal", 99)
        flagsMutable.put("turnsIn_${locId}", turnsInLoc)
        flagsMutable.put("turnsSinceClueReveal", turnsSinceReveal + 1)
        NestedFlagsCodec.setActiveConversationNpcId(flagsMutable, activeConvNpcObj?.id)
        storyRepository.saveStateLocked(campaignId, freshStateForFlags.copy(flags = flagsMutable.toString()))

        val isInvestigatingAction = !justMoved && actionLooksLikeSearch
        val discovery = resolveClueDiscovery(
            dao = dao,
            state = state,
            campaignId = campaignId,
            locId = locId,
            locName = locName,
            pois = pois,
            lowerAction = lowerAction,
            turnsInLoc = turnsInLoc,
            turnsSinceReveal = turnsSinceReveal,
            matchedTriggerRecord = matchedTriggerRecord,
            isSuccess = isSuccess,
            outcomeTier = lastRollOutcomeTier,
            isInvestigatingAction = isInvestigatingAction,
            effectiveRollSkill = effectiveRollSkill,
            rollStats = rollStats,
            outcomeTextIn = outcomeText,
            legacyClueEntities = legacyClueEntities,
            trackedClues = trackedClues,
            presentNpcs = presentNpcs,
            presentNpcNames = presentNpcNames,
            allLocations = locations,
            exits = exits,
            sheet = activeSheet
        )
        var revealLine = discovery.revealLine
        val revealedClue = discovery.revealedClue
        val revealedClueEntityId = discovery.revealedClueEntityId
        val triggerTransfers = discovery.triggerTransfers
        outcomeText = discovery.outcomeText

        // 2b. Deterministic Beat Progression (never depends on LLM text)
        val beatOutcome = NestedArcEngine.evaluateBeatProgression(
            repo = storyRepository,
            campaignId = campaignId,
            actionSkill = classified.skill,
            actionSuccess = isSuccess || lastRollOutcomeTier == RollOutcomeTier.NEAR_MISS,
            isAttackIntent = classified.isAttackIntent,
            visitedLocationId = newLocationId,
            metNpcId = metNpcIdForBeat,
            foundClueId = revealedClueEntityId,
            sheetIn = activeSheet
        )
        // Room 1 plain-sight pointer & helpful "nothing hidden here" next-room guidance
        if (isInvestigatingAction && matchedTriggerRecord == null && revealLine == null) {
            outcomeText = buildEmptySearchOutcome(
                dao = dao,
                campaignId = campaignId,
                locId = locId,
                locName = locName,
                curLoc = curLoc,
                pois = pois,
                lowerAction = lowerAction,
                skillLabel = classified.skill ?: "search",
                exits = exits,
                locations = locations,
                npcs = npcs,
                flagsObj = flagsObj
            )
        }

        val hookOutcome = evaluateClockAndHooks(
            campaignId = campaignId,
            actionText = actionText,
            classified = classified,
            justMoved = justMoved,
            actionLooksLikeSearch = actionLooksLikeSearch,
            outcomeTextIn = outcomeText,
            revealLineIn = revealLine
        )
        outcomeText = hookOutcome.outcomeText
        revealLine = hookOutcome.revealLine

        // Strict Step 3(b) context filtering: ONLY this location's event log and active plain-sight / already-found records
        val locationEventTexts = dao.getLocationEvents(campaignId, locId)
            .map { it.text.trim() }
            .filter { it.isNotBlank() }
        val activeQuestIds = allQuests.filter { it.status == "ACTIVE" }.map { it.id }.toSet()
        val visibleCluesAndItems = dao.getClues(campaignId)
            .filter { c ->
                c.locationId == locId &&
                    c.active &&
                    (c.questId.isNullOrBlank() || c.questId in activeQuestIds) &&
                    (c.plainSight || c.status.equals("FOUND", ignoreCase = true))
            }
            .map { c ->
                val tag = if (c.recordType.equals("ITEM", ignoreCase = true)) "ITEM" else "CLUE"
                "[$tag] ${c.title}: ${c.text}"
            }

        val recentWorldFacts = NestedFlagsCodec.getWorldFacts(flagsObj).takeLast(2)
        val parentArcSummary = ""
        val crawlStatusLine = activeCrawl?.let { c ->
            "${c.siteName} [${c.topology.name} | ${c.entryState.name}] — Target: ${c.targetRoomName}"
        }.orEmpty()

        // Compute app-verified item/gold transfers this turn (narrator is forbidden from inventing any others)
        val transfersThisTurn = (commerceTransfers + triggerTransfers).toMutableList()
        val updatedSheetAfterBeat = beatOutcome.updatedSheet
        if (updatedSheetAfterBeat != null) {
            val baseSheet = activeSheet ?: sheet
            if (baseSheet != null) {
                val prevNames = baseSheet.inventory.map { it.name.lowercase() }.toSet()
                updatedSheetAfterBeat.inventory
                    .filter { it.name.lowercase() !in prevNames }
                    .forEach { transfersThisTurn.add("Received ${it.name}") }
                val goldDiff = updatedSheetAfterBeat.gold - baseSheet.gold
                if (goldDiff > 0) transfersThisTurn.add("Received $goldDiff ${activeSkin.currencyPlural}")
                else if (goldDiff < 0) transfersThisTurn.add("Paid ${-goldDiff} ${activeSkin.currencyPlural}")
            }
            activeSheet = updatedSheetAfterBeat
        }

        // Safe scene focus: never leak an unacquired ACQUIRE item or secret goal to the 4B narrator
        val safeSceneFocus = when {
            activeCrawl != null -> "Explore ${activeCrawl.siteName}."
            currentBeatMeta?.beatType == ArcBeatType.ACQUIRE && transfersThisTurn.isEmpty() ->
                "At $locName — follow your lead without forcing any unapproved item handoff."
            containsSecretLeak(sceneGoal, npcExposed = false) -> "At $locName."
            else -> sceneGoal
        }

        // 2-turn pacing nudge when an unfound clue is present here and hasn't unlocked yet
        val pacingNudge = if (turnsInLoc >= 2 && hasEligible && revealLine == null) {
            val anchor = pois.firstOrNull() ?: presentNpcNames.firstOrNull() ?: locName
            "Draw attention naturally toward $anchor so you notice a concrete lead."
        } else null

        // Include 1-sentence summary of the just-ended conversation ONLY if not already in recentExchangeSummary
        val summaryAlreadyInRecent = convState.lastConversationSummary.isNotBlank() &&
            recentExchangeSummary.contains(convState.lastConversationSummary.take(30), ignoreCase = true)
        val mergedRecentExchange = listOfNotNull(
            convState.lastConversationSummary.takeIf { it.isNotBlank() && !summaryAlreadyInRecent }?.let { "Just happened: $it" },
            recentExchangeSummary.takeIf { it.isNotBlank() }
        ).joinToString("\n")
        if (convState.lastConversationSummary.isNotBlank()) {
            storyRepository.updateStateFlags(campaignId, createIfMissing = false) { stNow, flNow ->
                val curConv = NestedFlagsCodec.getConversationState(flNow)
                NestedFlagsCodec.setConversationState(flNow, curConv.copy(lastConversationSummary = ""))
                stNow
            }
        }

        // Only include POIs on the narration scene card when the player explicitly looks around
        val isLookingAround = Regex("\\b(look\\s+around|scan\\s+the\\s+room|survey|observe\\s+the\\s+room|what\\s+do\\s+i\\s+see)\\b", RegexOption.IGNORE_CASE)
            .containsMatchIn(actionText)

        // 4. Beat Assembly & Prompts (STATE block attached inside finalizeNarrationAndResult after all mutations commit)
        val beat = buildEnrichedBeat(
            dao = dao,
            state = state,
            campaignId = campaignId,
            npcs = npcs,
            focusedQuest = focusedQuest,
            actionText = actionText,
            outcomeText = outcomeText,
            locName = locName,
            locDesc = locDesc,
            beatNpcs = beatNpcs,
            revealLine = revealLine,
            worldClockEvent = hookOutcome.worldClockEvent,
            pois = if (isLookingAround) pois else emptyList(),
            safeSceneFocus = safeSceneFocus,
            parentArcSummary = parentArcSummary,
            crawlStatusLine = crawlStatusLine,
            recentWorldFacts = recentWorldFacts,
            mergedRecentExchange = mergedRecentExchange,
            includeLocationScenery = justMoved || (preAction.epochTurnCountBefore == 0 && mergedRecentExchange.isBlank()),
            transfersThisTurn = transfersThisTurn,
            pacingNudge = pacingNudge,
            activeConvNpcName = activeConvNpcName,
            locationLayoutNotes = if (justMoved || (preAction.epochTurnCountBefore == 0 && mergedRecentExchange.isBlank()) || isLookingAround || actionLooksLikeSearch) locLayoutNotes else "",
            locationEventTexts = locationEventTexts,
            visibleCluesAndItems = visibleCluesAndItems
        )

        return finalizeNarrationAndResult(
            dao = dao,
            state = state,
            campaignId = campaignId,
            flagsMutable = flagsMutable,
            locId = locId,
            locName = locName,
            locDesc = locDesc,
            locLayoutNotes = locLayoutNotes,
            locations = locations,
            npcs = npcs,
            presentNpcs = presentNpcs,
            actionText = actionText,
            outcomeText = outcomeText,
            revealLine = revealLine,
            revealedClue = revealedClue,
            rollStats = rollStats,
            classified = classified,
            justMoved = justMoved,
            destWasVisitedBeforeMove = destWasVisitedBeforeMove,
            roadCombatTriggered = roadCombatTriggered,
            roadEncounterEnemy = roadEncounterEnemy,
            turnsInLoc = turnsInLoc,
            transfersThisTurn = transfersThisTurn,
            beatOutcomeStatusEmpty = beatOutcome.statusMessages.isEmpty(),
            worldClockEvent = listOfNotNull(
                preAction.worldBulletins.takeIf { it.isNotEmpty() }?.joinToString(" "),
                hookOutcome.worldClockEvent?.takeIf { it.isNotBlank() }
            ).joinToString(" ").takeIf { it.isNotBlank() },
            activeSkin = activeSkin,
            roster = roster,
            sheet = activeSheet,
            beat = beat,
            mergedRecentExchange = mergedRecentExchange,
            visibleCluesAndItems = visibleCluesAndItems,
            locationEventTexts = locationEventTexts,
            activeConvNpcName = activeConvNpcName,
            preAction = preAction,
            effectiveRollSkill = effectiveRollSkill,
            rollSucceeded = isSuccess,
            llmGenerate = llmGenerate
        )
    }

    private data class PreRollActionOutcome(
        val handled: Boolean = false,
        val succeeded: Boolean = false,
        val outcomeForNarrator: String = "",
        val guaranteedQuestPitch: String = "",
        val guaranteedQuestTitle: String = "",
        val catalogBadge: String = "",
        val updatedSheet: CharacterSheet? = null,
        val transfers: List<String> = emptyList(),
        val semanticActionKey: String = "",
        val alliedPersuasionAdvantage: Boolean = false,
        val epochTurnCountBefore: Int = 0,
        val worldBulletins: List<String> = emptyList()
    )

    private suspend fun tryResolvePreRollActions(
        dao: StoryRepository,
        campaignId: String,
        actionText: String,
        classified: ClassifiedAction,
        sheet: CharacterSheet?,
        activeSkin: CampaignSkin = CampaignAliasResolver.getActiveSkin() ?: CampaignSkin.defaultFantasy()
    ): PreRollActionOutcome {
        dao.clearLastTurnLedgerNpcIds(campaignId)
        val drainedBulletins = mutableListOf<String>()
        var epochTurns = 0
        dao.updateStateFlags(campaignId, createIfMissing = false) { latest, fl ->
            drainedBulletins.addAll(NestedFlagsCodec.drainPendingWorldBulletins(fl))
            epochTurns = NestedFlagsCodec.getEpochTurnCount(fl)
            latest
        }
        val currentSheet = sheet ?: dao.getCharacterSheet(campaignId)
        val preSnapshot = dao.buildDmStateSnapshot(campaignId, sheetOverride = currentSheet)
        val alliedPersuasion = FactionStandingPolicy.grantsAlliedShelterAndAid(preSnapshot.controllingFactionStanding)

        if (classified.isAttackIntent || classified.isMovementIntent) {
            return PreRollActionOutcome(
                alliedPersuasionAdvantage = alliedPersuasion,
                epochTurnCountBefore = epochTurns,
                worldBulletins = drainedBulletins
            )
        }

        if (classified.isMerchantSearch) {
            val stNow = dao.getState(campaignId)
            val locs = dao.getLocations(campaignId)
            val curLoc = locs.firstOrNull { it.id == stNow?.currentLocationId } ?: locs.firstOrNull()
            if (curLoc != null) {
                DndTownService.ensureMerchantForLocationIfTradeCapable(
                    campaignId = campaignId,
                    location = curLoc,
                    storyRepository = dao,
                    skin = activeSkin
                )
            }
            val freshSnap = dao.buildDmStateSnapshot(campaignId, sheetOverride = currentSheet)
            val currency = activeSkin.currencyPlural.ifBlank { "gold" }
            val merchantOutcome = if (freshSnap.presentShops.isNotEmpty()) {
                val shopDescriptions = freshSnap.presentShops.joinToString(" | ") { shop ->
                    if (shop.serviceRefused) {
                        "${shop.displayName} (Proprietor: ${shop.keeperName}) — refuses service due to hostile standing"
                    } else {
                        val items = shop.effectiveCatalog.take(5).joinToString(", ") { "${it.name} (${it.effectiveBuyPrice} $currency)" }
                        "${shop.displayName} (Proprietor: ${shop.keeperName}): $items"
                    }
                }
                "Available trade here in ${freshSnap.locationName}: $shopDescriptions"
            } else {
                val nearestTrade = curLoc?.let {
                    DndTownService.findNearestTradeLocationName(campaignId, it.id, dao)
                }
                if (!nearestTrade.isNullOrBlank()) {
                    "There is no merchant or shop here in ${freshSnap.locationName}. The nearest place to trade is $nearestTrade."
                } else {
                    "There is no merchant or open shop here in ${freshSnap.locationName}."
                }
            }
            return PreRollActionOutcome(
                handled = true,
                succeeded = freshSnap.presentShops.isNotEmpty(),
                outcomeForNarrator = merchantOutcome,
                semanticActionKey = "merchant_search:${curLoc?.id.orEmpty().lowercase()}",
                alliedPersuasionAdvantage = alliedPersuasion,
                epochTurnCountBefore = epochTurns,
                worldBulletins = drainedBulletins
            )
        }

        // Defect 1: deterministic DM-mode merchant browse handler (never leaves narration generic, refuses hostile shops)
        val browseMatch = CommerceActionResolver.BROWSE_MERCHANT_REGEX.find(actionText)
        if (browseMatch != null && preSnapshot.presentShops.isNotEmpty()) {
            val targetPhrase = browseMatch.groupValues[1].lowercase().trim()
            val matchedShop = preSnapshot.presentShops.firstOrNull { shop ->
                targetPhrase.contains(shop.displayName.lowercase()) ||
                    targetPhrase.contains(shop.type.lowercase()) ||
                    (shop.keeperName.isNotBlank() && targetPhrase.contains(shop.keeperName.lowercase().substringBefore(" "))) ||
                    (targetPhrase.contains("smith") && (shop.type.contains("smith", true) || shop.displayName.contains("smith", true) || shop.displayName.contains("forge", true))) ||
                    (targetPhrase.contains("apothecary") && shop.type.contains("apothecary", true)) ||
                    (targetPhrase.contains("tavern") && shop.type.contains("tavern", true)) ||
                    (targetPhrase.contains("merchant") || targetPhrase.contains("shop") || targetPhrase.contains("stall") || targetPhrase.contains("wares"))
            }
            if (matchedShop != null) {
                if (matchedShop.serviceRefused) {
                    return PreRollActionOutcome(
                        handled = true,
                        succeeded = false,
                        outcomeForNarrator = "${matchedShop.keeperName} refuses to let you browse ${matchedShop.displayName} due to hostile standing. Do NOT list any wares or prices.",
                        semanticActionKey = "browse_shop_refused:${matchedShop.keeperNpcId.ifBlank { matchedShop.shopId }.lowercase()}",
                        alliedPersuasionAdvantage = alliedPersuasion,
                        epochTurnCountBefore = epochTurns,
                        worldBulletins = drainedBulletins
                    )
                }
                val cSing = activeSkin.currencySingular.ifBlank { "coin" }
                val cPlur = activeSkin.currencyPlural.ifBlank { "coins" }
                val listing = matchedShop.effectiveCatalog.joinToString(", ") { item ->
                    val unitWord = if (item.effectiveBuyPrice == 1) cSing else cPlur
                    "${item.name} (${item.effectiveBuyPrice} $unitWord)"
                }
                val badge = if (listing.isNotBlank()) "[Catalog — ${matchedShop.displayName}: $listing]" else ""
                return PreRollActionOutcome(
                    handled = true,
                    succeeded = true,
                    outcomeForNarrator = "You browse ${matchedShop.displayName} (run by ${matchedShop.keeperName}). Describe the shop atmosphere in 2 concise sentences without listing all items or prices — the catalog card below shows them.",
                    catalogBadge = badge,
                    semanticActionKey = "browse_shop:${matchedShop.keeperNpcId.ifBlank { matchedShop.shopId }.lowercase()}",
                    alliedPersuasionAdvantage = alliedPersuasion,
                    epochTurnCountBefore = epochTurns,
                    worldBulletins = drainedBulletins
                )
            }
        }

        val questRoute = QuestOfferRouter.route(dao, campaignId, actionText, scopedNpcId = null)
        if (questRoute.handled) {
            return PreRollActionOutcome(
                handled = true,
                succeeded = questRoute.promotedLeadToOffered || questRoute.accepted || questRoute.declined,
                outcomeForNarrator = questRoute.outcomeForNarrator,
                guaranteedQuestPitch = questRoute.guaranteedPitchLine,
                guaranteedQuestTitle = questRoute.quest?.title.orEmpty(),
                semanticActionKey = questRoute.semanticActionKey,
                alliedPersuasionAdvantage = alliedPersuasion,
                epochTurnCountBefore = epochTurns,
                worldBulletins = drainedBulletins
            )
        }

        val commerce = CommerceActionResolver.tryResolve(dao, campaignId, actionText, preSnapshot)
        if (commerce.handled) {
            return PreRollActionOutcome(
                handled = true,
                succeeded = commerce.resolved?.success == true,
                outcomeForNarrator = commerce.outcomeForNarrator,
                updatedSheet = commerce.resolved?.updatedSheet,
                transfers = commerce.resolved?.transfers.orEmpty(),
                semanticActionKey = commerce.semanticActionKey,
                alliedPersuasionAdvantage = alliedPersuasion,
                epochTurnCountBefore = epochTurns,
                worldBulletins = drainedBulletins
            )
        }

        return PreRollActionOutcome(
            alliedPersuasionAdvantage = alliedPersuasion,
            epochTurnCountBefore = epochTurns,
            worldBulletins = drainedBulletins
        )
    }

    private data class TurnConsequenceWireResult(
        val reactionText: String = "",
        val encounterId: String = "",
        val encounterTargetNpcIds: Map<String, String> = emptyMap(),
        val encounterTargetRoles: Map<String, String> = emptyMap(),
        val interveneCombatTriggered: Boolean = false,
        val interveneEnemyName: String? = null
    )

    private suspend fun recordTurnConsequencesAndAdvanceEpoch(
        dao: StoryRepository,
        state: StoryStateEntity,
        campaignId: String,
        locId: String,
        actionText: String,
        presentNpcs: List<NpcEntity>,
        classified: ClassifiedAction,
        justMoved: Boolean,
        effectiveRollSkill: String?,
        rollSucceeded: Boolean,
        preAction: PreRollActionOutcome,
        pois: List<String>
    ): TurnConsequenceWireResult {
        var reactionText = ""
        var encounterId = ""
        val targetMap = LinkedHashMap<String, String>()
        val roleMap = LinkedHashMap<String, String>()
        var interveneCombat = false
        var interveneEnemy: String? = null

        val isHypothetical = ConsequenceEngine.isHypotheticalOrNegated(actionText)
        val matchedPresentNpc = NpcNameMatcher.findBestMatch(actionText, presentNpcs)
            ?: presentNpcs.firstOrNull()

        if (classified.isAttackIntent && !isHypothetical) {
            val matchedByName = NpcNameMatcher.findBestMatch(actionText, presentNpcs)
            val extractedTargetName = AttackDetector.findTargetNpcName(
                actionText,
                presentNpcs.joinToString(", ") { it.name },
                presentNpcs.map { it.name }
            )
            val resolvedTargetNpc = matchedByName
                ?: presentNpcs.firstOrNull()
                ?: extractedTargetName?.takeIf { it.isNotBlank() }?.let { namedTarget ->
                    dao.ensureCommittedSceneNpc(
                        campaignId = campaignId,
                        name = namedTarget,
                        role = "Local combatant",
                        locationId = locId,
                        sourceKey = "attack_${locId}_${namedTarget.lowercase()}"
                    )
                }
            val targetNpc = resolvedTargetNpc
            val facStanding = targetNpc?.factionId?.takeIf { it.isNotBlank() }?.let { fid ->
                dao.getFactions(campaignId).firstOrNull { it.id == fid }?.standing
            }
            val classification = ConsequenceEngine.classifyAttackTarget(
                targetNpc = targetNpc,
                targetFactionStanding = facStanding,
                enemyInitiatedFirst = false,
                isAmbushOrRoadEncounter = false
            )
            encounterId = "enc_${state.day}_${state.minuteOfDay}_${targetNpc?.id ?: "foe"}"
            if (targetNpc != null) {
                targetMap[targetNpc.name] = targetNpc.id
                roleMap[targetNpc.name] = targetNpc.role
            }
            val evType = if (classification == ConsequenceEngine.TargetClassification.INNOCENT) {
                ConsequenceEngine.ConsequenceEventType.ATTACK_INNOCENT
            } else {
                ConsequenceEngine.ConsequenceEventType.ATTACK_HOSTILE
            }
            val res = dao.recordConsequenceEvent(
                campaignId = campaignId,
                spec = ConsequenceEngine.ConsequenceSpec(
                    type = evType,
                    summary = "You attacked ${targetNpc?.name ?: "a foe"}.",
                    targetNpcId = targetNpc?.id.orEmpty(),
                    locationId = locId,
                    idempotencyKey = "attack_$encounterId"
                )
            )
            reactionText = res.formatReactionsForNarrator()
            val intervener = res.immediateReactions.firstOrNull { it.kind == ConsequenceEngine.ImmediateReactionKind.INTERVENE }
            if (intervener != null) {
                interveneCombat = true
                interveneEnemy = intervener.npcName
                targetMap[intervener.npcName] = intervener.npcId
                presentNpcs.firstOrNull { it.id == intervener.npcId }?.let { roleMap[intervener.npcName] = it.role }
            }
        } else if (!isHypothetical && effectiveRollSkill != null) {
            val sk = effectiveRollSkill.lowercase()
            if (!rollSucceeded && (sk.contains("sleight") || sk.contains("thieves") || (sk.contains("stealth") && Regex("\\b(steal|pickpocket|pilfer|swipe|rob)\\b", RegexOption.IGNORE_CASE).containsMatchIn(actionText)))) {
                val res = dao.recordConsequenceEvent(
                    campaignId = campaignId,
                    spec = ConsequenceEngine.ConsequenceSpec(
                        type = ConsequenceEngine.ConsequenceEventType.THEFT,
                        summary = "You were caught attempting theft${matchedPresentNpc?.let { " from ${it.name}" }.orEmpty()}.",
                        targetNpcId = matchedPresentNpc?.id.orEmpty(),
                        locationId = locId
                    )
                )
                reactionText = res.formatReactionsForNarrator()
                val intervener = res.immediateReactions.firstOrNull { it.kind == ConsequenceEngine.ImmediateReactionKind.INTERVENE }
                if (intervener != null) {
                    interveneCombat = true
                    interveneEnemy = intervener.npcName
                    targetMap[intervener.npcName] = intervener.npcId
                }
            } else if (sk.contains("intimidation") && matchedPresentNpc != null) {
                val res = dao.recordConsequenceEvent(
                    campaignId = campaignId,
                    spec = ConsequenceEngine.ConsequenceSpec(
                        type = ConsequenceEngine.ConsequenceEventType.THREAT_OR_INTIMIDATION,
                        summary = "You intimidated ${matchedPresentNpc.name}.",
                        targetNpcId = matchedPresentNpc.id,
                        locationId = locId
                    )
                )
                reactionText = res.formatReactionsForNarrator()
            }
        }

        val semanticKey = preAction.semanticActionKey.ifBlank {
            val lowAct = actionText.lowercase()
            when {
                matchedPresentNpc != null && Regex("\\b(browse|shop|wares|buy)\\b").containsMatchIn(lowAct) ->
                    "browse_shop:${matchedPresentNpc.id.lowercase()}"
                matchedPresentNpc != null && Regex("\\b(speak|talk|ask|greet|chat)\\b").containsMatchIn(lowAct) ->
                    "speak:${matchedPresentNpc.id.lowercase()}"
                else -> {
                    val matchedPoi = pois.firstOrNull { poi -> poi.isNotBlank() && lowAct.contains(poi.lowercase()) }
                    if (matchedPoi != null) "inspect:${matchedPoi.lowercase()}" else ""
                }
            }
        }
        dao.updateStateFlags(campaignId, createIfMissing = false) { latest, fl ->
            val curEpoch = NestedFlagsCodec.getSceneEpoch(fl)
            if (justMoved) {
                NestedFlagsCodec.setEpochTurnCount(fl, 1)
            } else {
                NestedFlagsCodec.setEpochTurnCount(fl, NestedFlagsCodec.getEpochTurnCount(fl) + 1)
            }
            if (semanticKey.isNotBlank()) {
                NestedFlagsCodec.addRecentTakenAction(fl, semanticKey, curEpoch)
            }
            latest
        }

        return TurnConsequenceWireResult(
            reactionText = reactionText,
            encounterId = encounterId,
            encounterTargetNpcIds = targetMap,
            encounterTargetRoles = roleMap,
            interveneCombatTriggered = interveneCombat,
            interveneEnemyName = interveneEnemy
        )
    }

    private suspend fun finalizeNarrationAndResult(
        dao: StoryRepository,
        state: StoryStateEntity,
        campaignId: String,
        flagsMutable: JSONObject,
        locId: String,
        locName: String,
        locDesc: String,
        locLayoutNotes: String,
        locations: List<LocationEntity>,
        npcs: List<NpcEntity>,
        presentNpcs: List<NpcEntity>,
        actionText: String,
        outcomeText: String,
        revealLine: String?,
        revealedClue: TrackedClue?,
        rollStats: String,
        classified: ClassifiedAction,
        justMoved: Boolean,
        destWasVisitedBeforeMove: Boolean,
        roadCombatTriggered: Boolean,
        roadEncounterEnemy: String?,
        turnsInLoc: Int,
        transfersThisTurn: List<String>,
        beatOutcomeStatusEmpty: Boolean,
        worldClockEvent: String?,
        activeSkin: CampaignSkin,
        roster: CampaignRoster?,
        sheet: CharacterSheet?,
        beat: Beat,
        mergedRecentExchange: String,
        visibleCluesAndItems: List<String>,
        locationEventTexts: List<String>,
        activeConvNpcName: String?,
        preAction: PreRollActionOutcome = PreRollActionOutcome(),
        effectiveRollSkill: String? = null,
        rollSucceeded: Boolean = false,
        llmGenerate: suspend (systemPrompt: String, userPrompt: String) -> String
    ): TurnResult {
        val locPoisForSemanticKey = locations.firstOrNull { it.id == locId }?.pointsOfInterest
            ?.let { raw ->
                val trimmed = raw.trim()
                if (trimmed.startsWith("[")) parsePoisClean(trimmed)
                else trimmed.split(",", ";", "|").map { it.trim() }.filter { it.isNotBlank() }
            }.orEmpty()
        val consequenceWire = recordTurnConsequencesAndAdvanceEpoch(
            dao = dao,
            state = state,
            campaignId = campaignId,
            locId = locId,
            actionText = actionText,
            presentNpcs = presentNpcs,
            classified = classified,
            justMoved = justMoved,
            effectiveRollSkill = effectiveRollSkill,
            rollSucceeded = rollSucceeded,
            preAction = preAction,
            pois = locPoisForSemanticKey.ifEmpty { beat.pointsOfInterest }
        )
        val combinedOutcome = listOf(outcomeText, consequenceWire.reactionText)
            .filter { it.isNotBlank() }
            .joinToString(" ")

        val lastSeenEventCountForLoc = flagsMutable.optInt("lastSeenEventCount_${locId}", -1)
        val hasNewEventsSinceLastVisit = lastSeenEventCountForLoc >= 0 && locationEventTexts.size > lastSeenEventCountForLoc
        run {
            val stNow = dao.getState(campaignId) ?: state
            val flNow = runCatching { JSONObject(stNow.flags) }.getOrDefault(JSONObject())
            flNow.put("lastSeenEventCount_${locId}", locationEventTexts.size)
            storyRepository.saveStateLocked(campaignId, stNow.copy(flags = flNow.toString()))
        }

        if (locId.isNotBlank()) {
            storyRepository.promoteVisiblyPresentNpcsAtLocation(campaignId, locId, skipMaskedStrangerArchetypes = false)
        }
        val stateSnapshot = dao.buildDmStateSnapshot(campaignId, sheetOverride = sheet)
        val dmStateBlock = dao.formatDmStateBlock(
            snapshot = stateSnapshot,
            includeExitsAndPois = false,
            includeMerchantCatalog = true
        )
        val beatWithState = beat.copy(
            dmStateBlock = dmStateBlock,
            mechanicalOutcome = combinedOutcome,
            worldClockEvent = worldClockEvent ?: beat.worldClockEvent
        )

        val isRepeatQuietTravel = justMoved &&
            destWasVisitedBeforeMove &&
            !roadCombatTriggered &&
            !hasNewEventsSinceLastVisit &&
            revealLine == null &&
            transfersThisTurn.isEmpty() &&
            beatOutcomeStatusEmpty

        val fullDebugPrompt: String
        val rawReply: String
        if (isRepeatQuietTravel) {
            val baseTemplate = formatRepeatTravelTemplate(locName, presentNpcs)
            rawReply = if (!worldClockEvent.isNullOrBlank()) {
                "$baseTemplate\n\n[$worldClockEvent]"
            } else {
                baseTemplate
            }
            fullDebugPrompt = "=== TEMPLATE (REPEAT TRAVEL, 0 LLM CALLS) ===\nDestination: $locName (visited=true, newEvents=false)"
        } else {
            val activeCanon = storyRepository.loadActiveCanon(campaignId)
            val canonHint = activeCanon.toCompactDigest(220)
            val activeTone = CampaignAliasResolver.getActiveKnobs().tone.ifBlank { "serious" }
            val sysPrompt = PromptAssembler.buildNarratorSystemPrompt(activeTone, activeSkin, canonHint, includeChoices = false)
            val turnPrompt = PromptAssembler.buildNarratorTurnPrompt(beatWithState)
            fullDebugPrompt = "=== SYSTEM PROMPT (NARRATION) ===\n$sysPrompt\n\n=== TURN PROMPT ===\n$turnPrompt"
            val allCluesNow = dao.getClues(campaignId)
            val secretIndex = SecretIndex(
                PlayerSafeView.secretStringsForCampaign(
                    entries = storyRepository.getKbEntries(campaignId),
                    unfoundClues = allCluesNow.filter { !it.found }
                )
            )
            val firstReply = llmGenerate(sysPrompt, turnPrompt)
            rawReply = applyNarrationRuntimeGuard(
                firstReply = firstReply,
                sysPrompt = sysPrompt,
                turnPrompt = turnPrompt,
                locId = locId,
                locName = locName,
                locDesc = locDesc,
                locLayoutNotes = locLayoutNotes,
                locations = locations,
                npcs = npcs,
                presentNpcs = presentNpcs,
                allClues = allCluesNow,
                actionText = actionText,
                outcomeText = outcomeText,
                revealLine = revealLine,
                worldClockEvent = worldClockEvent,
                recentExchangeSummary = mergedRecentExchange,
                transfersThisTurn = transfersThisTurn,
                visibleCluesAndItems = visibleCluesAndItems,
                secretIndex = secretIndex,
                flagsObj = flagsMutable,
                llmGenerate = llmGenerate
            )
        }

        val (tagStrippedReply, dmTalkNpc) = NpcConversationEngine.parseAndStripTalkTag(rawReply, presentNpcs)
        val cleanedText = BeatTextCleaner.clean(tagStrippedReply)
        val sanitizedNarrative = if (roster != null) {
            NameSanitizer.sanitize(cleanedText, roster).cleanedText
        } else {
            cleanedText
        }

        val sanitizedWithPitch = buildString {
            append(sanitizedNarrative.trimEnd())
            if (preAction.catalogBadge.isNotBlank() && !sanitizedNarrative.contains("[Catalog —", ignoreCase = true)) {
                append("\n\n").append(preAction.catalogBadge)
            }
            if (preAction.guaranteedQuestPitch.isNotBlank() &&
                (preAction.guaranteedQuestTitle.isBlank() || !sanitizedNarrative.contains(preAction.guaranteedQuestTitle, ignoreCase = true))
            ) {
                append("\n\n").append(preAction.guaranteedQuestPitch)
            }
        }

        val effectiveCombatTriggered = classified.isAttackIntent || roadCombatTriggered || consequenceWire.interveneCombatTriggered
        val encounterEnemyRole = when {
            roadCombatTriggered -> roadEncounterEnemy ?: activeSkin.defaultMinionName()
            consequenceWire.interveneCombatTriggered && !classified.isAttackIntent ->
                consequenceWire.interveneEnemyName ?: activeSkin.defaultMinionName()
            classified.isAttackIntent -> {
                val primaryTargetName = consequenceWire.encounterTargetNpcIds.keys.firstOrNull()
                val matchedNpc = NpcNameMatcher.findBestMatch(actionText, presentNpcs)
                    ?: presentNpcs.firstOrNull()
                when {
                    !primaryTargetName.isNullOrBlank() -> primaryTargetName
                    matchedNpc != null -> matchedNpc.name
                    else -> activeSkin.defaultMinionName()
                }
            }
            else -> null
        }

        val initOut = if (!effectiveCombatTriggered) {
            tryResolveNpcInitiation(
                dao = dao,
                state = state,
                campaignId = campaignId,
                locId = locId,
                actionText = actionText,
                justMoved = justMoved,
                turnsInLoc = turnsInLoc,
                presentNpcs = presentNpcs,
                dmTalkNpc = dmTalkNpc,
                activeConvNpcName = activeConvNpcName,
                sheet = sheet,
                llmGenerate = llmGenerate
            )
        } else NpcInitOutcome(activeConvNpcName, ChatInteractionMode.NARRATION, null, null, "")

        val finalNarrative = if (!effectiveCombatTriggered && initOut.mode == ChatInteractionMode.NARRATION) {
            val generatedOptions = TurnOptionGenerator.generate(stateSnapshot)
            dao.updateStateFlags(campaignId, createIfMissing = false) { latest, fl ->
                val curEpoch = NestedFlagsCodec.getSceneEpoch(fl)
                NestedFlagsCodec.setLastGeneratedOptions(fl, curEpoch, locId, generatedOptions)
                latest
            }
            val body = TurnOptionGenerator.stripLlmNumberedChoices(sanitizedWithPitch).trim()
            if (body.isNotBlank() && generatedOptions.isNotEmpty()) {
                "$body\n\n${TurnOptionGenerator.formatBlock(generatedOptions)}"
            } else {
                body
            }
        } else {
            dao.updateStateFlags(campaignId, createIfMissing = false) { latest, fl ->
                NestedFlagsCodec.clearLastGeneratedOptions(fl)
                latest
            }
            TurnOptionGenerator.stripLlmNumberedChoices(sanitizedWithPitch)
        }

        val openingAttackIsMelee = classified.isAttackIntent && !CombatWeaponResolver.isRangedIntentWording(actionText)

        return TurnResult(
            narrationText = finalNarrative,
            rollCardStats = rollStats,
            combatTriggered = effectiveCombatTriggered,
            encounterEnemyRole = encounterEnemyRole,
            revealedClue = revealedClue,
            activeConversationNpcName = initOut.convNpcName,
            speakerName = null,
            interactionMode = initOut.mode,
            npcInitiatedApproach = initOut.approachLine,
            npcInitiatedOpeningLine = initOut.openingLine,
            debugPrompt = fullDebugPrompt,
            npcInitiatedDebugPrompt = initOut.debugPrompt,
            combatEnemyCount = 1,
            combatExtraEnemies = emptyList(),
            encounterId = consequenceWire.encounterId,
            encounterTargetNpcIds = consequenceWire.encounterTargetNpcIds,
            encounterTargetRoles = consequenceWire.encounterTargetRoles,
            worldBulletins = preAction.worldBulletins,
            openingAttackInput = if (classified.isAttackIntent) actionText else null,
            openingAttackIsMelee = openingAttackIsMelee
        )
    }

    internal fun ensureNumberedChoices(
        narrative: String,
        presentNpcs: List<NpcEntity>,
        exits: List<String>,
        pois: List<String>,
        locName: String
    ): String {
        val trimmed = narrative.trim()
        if (trimmed.isBlank()) return trimmed
        val choiceLineRegex = Regex("^\\s*\\d+[.)]\\s+\\S+")
        val existingChoices = trimmed.lines().count { choiceLineRegex.containsMatchIn(it) }
        if (existingChoices >= 2) return trimmed

        val options = mutableListOf<String>()
        val firstNpc = presentNpcs.firstOrNull()?.name?.trim().orEmpty()
        val secondNpc = presentNpcs.getOrNull(1)?.name?.trim().orEmpty()
        val firstPoi = pois.firstOrNull()?.trim().orEmpty()
        val firstExit = exits.firstOrNull()?.trim().orEmpty()

        if (firstNpc.isNotBlank()) {
            options.add("Speak with $firstNpc.")
        } else if (firstPoi.isNotBlank()) {
            options.add("Inspect $firstPoi.")
        } else {
            options.add("Look closely around ${locName.ifBlank { "the area" }}.")
        }

        if (secondNpc.isNotBlank()) {
            options.add("Approach $secondNpc.")
        } else if (firstPoi.isNotBlank() && options.none { it.contains(firstPoi, ignoreCase = true) }) {
            options.add("Examine $firstPoi.")
        } else {
            options.add("Search nearby for useful details or leads.")
        }

        if (firstExit.isNotBlank()) {
            options.add("Head toward $firstExit.")
        } else {
            options.add("Take stock of your surroundings and plan your next move.")
        }

        val block = options.take(3).mapIndexed { i, opt -> "${i + 1}. $opt" }.joinToString("\n")
        return "$trimmed\n\n$block"
    }

    private data class ClueDiscoveryOutcome(
        val revealLine: String?,
        val revealedClue: TrackedClue?,
        val revealedClueEntityId: String?,
        val triggerTransfers: List<String>,
        val outcomeText: String
    )

    private data class ClockAndHookOutcome(
        val worldClockEvent: String?,
        val outcomeText: String,
        val revealLine: String?
    )

    private fun findInspectedFoundClueResult(
        allCluesNow: List<ClueEntity>,
        locId: String,
        sheet: CharacterSheet?,
        lowerAction: String
    ): TurnResult? {
        val foundCluesAvailable = allCluesNow.filter { c ->
            c.found && (c.locationId == locId || sheet?.inventory?.any { inv -> inv.name.equals(c.title, ignoreCase = true) } == true)
        }
        val inspectStopWords = setOf("clue", "item", "note", "from", "with", "that", "this", "look", "check", "inspect", "examine", "read", "study", "search", "open")
        val inspectedFoundClue = foundCluesAvailable.firstOrNull { c ->
            val titleLower = c.title.lowercase()
            lowerAction.contains(titleLower) ||
                titleLower.split(Regex("[^a-z0-9]+"))
                    .filter { it.length >= 4 && it !in inspectStopWords }
                    .any { tok -> Regex("\\b${Regex.escape(tok)}\\b").containsMatchIn(lowerAction) }
        } ?: return null
        val provesLine = if (inspectedFoundClue.pointsTo.isNotBlank()) {
            " It points directly to ${inspectedFoundClue.pointsTo}."
        } else ""
        return TurnResult(
            narrationText = "${inspectedFoundClue.title}: ${inspectedFoundClue.text}$provesLine",
            rollCardStats = "",
            combatTriggered = false,
            encounterEnemyRole = null,
            revealedClue = null,
            interactionMode = ChatInteractionMode.NARRATION
        )
    }

    private suspend fun buildEmptySearchOutcome(
        dao: StoryRepository,
        campaignId: String,
        locId: String,
        locName: String,
        curLoc: LocationEntity?,
        pois: List<String>,
        lowerAction: String,
        skillLabel: String,
        exits: List<Pair<String, String>>,
        locations: List<LocationEntity>,
        npcs: List<NpcEntity>,
        flagsObj: JSONObject
    ): String {
        val matchedPoi = pois.firstOrNull { poi ->
            poi.lowercase().split(Regex("[^a-z0-9]+")).any { w -> w.length >= 4 && lowerAction.contains(w) }
        }
        val spot = matchedPoi ?: locName
        val nextRoomName = pickNextHelpfulRoomName(
            currentLocId = locId,
            exits = exits,
            locations = locations,
            allClues = dao.getClues(campaignId),
            allNpcs = npcs,
            flagsObj = flagsObj
        )
        val nextHint = if (!nextRoomName.isNullOrBlank()) " You might check the $nextRoomName next." else ""
        return "Search ($skillLabel) at $spot — nothing hidden here.$nextHint Narrate that nothing is hidden here and note the suggested room to try next; do NOT invent items, gold, clues, or NPC dialogue."
    }

    private suspend fun evaluateClockAndHooks(
        campaignId: String,
        actionText: String,
        classified: ClassifiedAction,
        justMoved: Boolean,
        actionLooksLikeSearch: Boolean,
        outcomeTextIn: String,
        revealLineIn: String?
    ): ClockAndHookOutcome {
        val isExplicitWaitAction = !classified.isMovementIntent && !classified.isAttackIntent &&
            Regex("^\\s*(?:i\\s+)?(?:wait|wait\\s+(?:until|for)\\s+(?:the\\s+)?(?:next\\s+)?(?:bell|act|hour|shift|patrol|round|turn)|pass\\s+(?:the\\s+)?time|bide\\s+my\\s+time)\\b", RegexOption.IGNORE_CASE)
                .containsMatchIn(actionText)
        val isExplicitTimePass = isExplicitWaitAction || Regex("\\b(wait|rest|pass\\s+time|linger|bide\\s+my\\s+time|wait\\s+for|let\\s+time\\s+pass)\\b", RegexOption.IGNORE_CASE)
            .containsMatchIn(actionText)

        if (!justMoved && (actionLooksLikeSearch || isExplicitTimePass)) {
            val advReason = if (actionLooksLikeSearch) "search" else "exploration"
            storyRepository.advanceTime(campaignId, advReason, allowInterruptions = true)
        }
        return ClockAndHookOutcome(worldClockEvent = null, outcomeText = outcomeTextIn, revealLine = revealLineIn)
    }

    private data class NpcInitOutcome(
        val convNpcName: String?,
        val mode: ChatInteractionMode,
        val approachLine: String?,
        val openingLine: String?,
        val debugPrompt: String
    )

    private suspend fun buildEnrichedBeat(
        dao: StoryRepository,
        state: StoryStateEntity,
        campaignId: String,
        npcs: List<NpcEntity>,
        focusedQuest: QuestEntity?,
        actionText: String,
        outcomeText: String,
        locName: String,
        locDesc: String,
        beatNpcs: List<BeatNpc>,
        revealLine: String?,
        worldClockEvent: String?,
        pois: List<String>,
        safeSceneFocus: String,
        parentArcSummary: String,
        crawlStatusLine: String,
        recentWorldFacts: List<String>,
        mergedRecentExchange: String,
        includeLocationScenery: Boolean,
        transfersThisTurn: List<String>,
        pacingNudge: String?,
        activeConvNpcName: String?,
        locationLayoutNotes: String,
        locationEventTexts: List<String>,
        visibleCluesAndItems: List<String>,
        dmStateBlock: String = ""
    ): Beat {
        val latestStateForBeat = dao.getState(campaignId) ?: state
        val latestFlagsForBeat = runCatching { JSONObject(latestStateForBeat.flags) }.getOrDefault(JSONObject())
        val clockTimeText = "Day ${latestStateForBeat.day}, ${WorldClockEngine.phaseDescriptor(latestStateForBeat.minuteOfDay)}"
        val allCluesForBeat = dao.getClues(campaignId)
        val foundCluesDistinct = allCluesForBeat
            .filter { it.status.equals("FOUND", ignoreCase = true) }
            .sortedByDescending { it.locationId == latestStateForBeat.currentLocationId }
            .distinctBy { it.route.removePrefix("GROUP:").ifBlank { it.title } }
        val foundClueSummaries = foundCluesDistinct.map { c ->
            val proves = c.pointsTo.trim()
            if (proves.isNotBlank()) "${c.title}: ${c.text} (Proves: $proves)" else "${c.title}: ${c.text}"
        }
        val evidenceProgress = ""
        val lockoutNotice = ""
        val presentNpcIds = beatNpcs.map { it.id }.toSet()
        val presentNpcNamesLower = beatNpcs.map { it.name.lowercase() }
        val incompleteSteps = focusedQuest?.let { fq ->
            dao.getStepsForQuest(fq.id)
                .filter { it.idx >= 0 && !it.rosterId.equals("BRIEFING", ignoreCase = true) && (it.status == "ACTIVE" || it.status == "PENDING") }
                .sortedBy { it.idx }
        }.orEmpty()
        val stepForPresentNpc = incompleteSteps.lastOrNull { step ->
            val t = step.text.lowercase()
            presentNpcNamesLower.any { nm ->
                t.contains(nm) || nm.split(" ").any { tok -> tok.length >= 4 && t.contains(tok) }
            }
        }
        val latestLeadStep = incompleteSteps.lastOrNull { it.rosterId.startsWith("LEAD_") }
        val enrichedSceneGoal = (stepForPresentNpc ?: latestLeadStep)?.let { step ->
            step.playerText.takeIf { it.isNotBlank() } ?: PlayerSafeView.sanitizeObjective(step.text, locName)
        } ?: safeSceneFocus

        // Scope KNOWN FACTS per turn (deduplicated):
        // 1) Notes for NPCs present in the current room
        // 2) Facts tied to the current quest step
        // 3) Found clues in the current room
        val allJournalMap = NestedFlagsCodec.getAllNpcJournalNotes(latestFlagsForBeat)
        val stepKeywords = enrichedSceneGoal.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 4 && it !in setOf("that", "this", "with", "from", "into", "about", "find", "check", "look", "need", "your", "have", "them", "they") }
            .toSet()
        val scopedFacts = buildList {
            val seen = LinkedHashSet<String>()
            fun addUnique(line: String) {
                val clean = line.trim()
                if (clean.isNotBlank() && seen.add(clean.lowercase())) add(clean)
            }
            for ((nId, notesList) in allJournalMap) {
                if (nId in presentNpcIds) {
                    val nName = npcs.firstOrNull { it.id == nId }?.name ?: "Note"
                    notesList.takeLast(2).forEach { addUnique("$nName: $it") }
                }
            }
            val allWorldFacts = (NestedFlagsCodec.getWorldFacts(latestFlagsForBeat) + recentWorldFacts).distinct()
            for (fact in allWorldFacts.reversed()) {
                val fl = fact.lowercase()
                val matchesPresentNpc = presentNpcNamesLower.any { nm -> fl.contains(nm) }
                val matchesStep = stepKeywords.isNotEmpty() && stepKeywords.any { kw -> fl.contains(kw) }
                if (matchesPresentNpc || matchesStep) {
                    addUnique(fact)
                }
            }
            for (c in allCluesForBeat.filter { it.status.equals("FOUND", ignoreCase = true) && it.locationId == latestStateForBeat.currentLocationId }) {
                addUnique("Found here — ${c.title}: ${c.text}")
            }
        }
        val allyBellActions = NestedFlagsCodec.getLastBellAllyActions(latestFlagsForBeat)
        if (allyBellActions.isNotEmpty()) {
            storyRepository.updateStateFlags(campaignId, createIfMissing = false) { stClear, flClear ->
                NestedFlagsCodec.setLastBellAllyActions(flClear, emptyList())
                stClear
            }
        }

        return BeatDirector.assembleBeat(
            playerAction = actionText,
            outcome = outcomeText,
            locationName = locName,
            locationDescription = locDesc,
            presentNpcs = beatNpcs,
            revealText = revealLine,
            worldClockEvent = worldClockEvent,
            exits = emptyList(),
            pois = pois,
            sceneGoal = enrichedSceneGoal,
            parentArcSummary = parentArcSummary,
            crawlStatusLine = crawlStatusLine,
            recentWorldFacts = scopedFacts,
            recentExchangeSummary = mergedRecentExchange,
            includeLocationScenery = includeLocationScenery,
            transfersThisTurn = transfersThisTurn,
            pacingNudge = pacingNudge,
            activeConversationNpcName = activeConvNpcName,
            locationLayoutNotes = locationLayoutNotes,
            locationEvents = locationEventTexts,
            visibleCluesAndItems = visibleCluesAndItems,
            clockTimeText = clockTimeText,
            foundClueSummaries = foundClueSummaries,
            evidenceProgress = evidenceProgress,
            journalNotes = emptyList(),
            lockoutNotice = lockoutNotice,
            allyBellActions = allyBellActions,
            sceneMoodLine = EpisodeRunner.sceneMoodLine(NestedFlagsCodec.getActiveEpisode(latestFlagsForBeat)),
            dmStateBlock = dmStateBlock
        )
    }

    private suspend fun handleAllyOrderTurn(
        campaignId: String,
        actionText: String,
        locId: String,
        locName: String,
        routed: RouterInterceptResult,
        sheet: CharacterSheet?,
        rollRandom: kotlin.random.Random = kotlin.random.Random.Default
    ): TurnResult {
        val allyId = routed.orderedAllyId.orEmpty()
        val orderOutcome = if (routed.isAllyHelp) {
            AllyBriefingEngine.handlePlayerHelpsAlly(
                repo = storyRepository,
                campaignId = campaignId,
                allyId = allyId,
                jobHint = routed.allyJobHint,
                currentLocationId = locId,
                currentBell = 0
            )
        } else {
            AllyBriefingEngine.handleAllyOrder(
                repo = storyRepository,
                campaignId = campaignId,
                allyId = allyId,
                jobHint = routed.allyJobHint,
                currentLocationId = locId,
                currentTurn = 0,
                currentBell = 0,
                sheet = sheet,
                random = rollRandom
            )
        }

        if (orderOutcome.costsTurn) {
            storyRepository.advanceTime(campaignId, "exploration", allowInterruptions = true)
        }

        val narration = orderOutcome.message
        val tag = if (routed.isAllyHelp) "ALLY HELP" else "ORDER ALLY"
        return TurnResult(
            narrationText = narration,
            rollCardStats = "",
            combatTriggered = false,
            encounterEnemyRole = null,
            revealedClue = null,
            activeConversationNpcName = null,
            speakerName = null,
            interactionMode = ChatInteractionMode.NARRATION,
            debugPrompt = "=== TEMPLATE ($tag, 0 LLM CALLS) ===\nLocation: $locName\nAction: $actionText\nAccepted: ${orderOutcome.accepted}"
        )
    }

    private fun pickNextHelpfulRoomName(
        currentLocId: String,
        exits: List<Pair<String, String>>,
        locations: List<LocationEntity>,
        allClues: List<ClueEntity>,
        allNpcs: List<NpcEntity>,
        flagsObj: JSONObject
    ): String? {
        val locById = locations.associateBy { it.id }
        val reachableIds = exits.map { it.first }.filter { it != currentLocId }
        val unfoundClueLocs = allClues
            .filter { it.active && !it.found && !it.status.equals("TAMPERED", ignoreCase = true) }
            .map { it.locationId }
            .toSet()

        // 1. Unvisited reachable room with an unfound clue
        reachableIds.mapNotNull { locById[it] }
            .firstOrNull { !it.visited && it.id in unfoundClueLocs }
            ?.let { return it.name }

        // 2. Any reachable room with an unfound clue
        reachableIds.mapNotNull { locById[it] }
            .firstOrNull { it.id in unfoundClueLocs }
            ?.let { return it.name }

        // 3. Reachable room with a present, talkable NPC who still has unrevealed gated facts
        val npcWithFacts = allNpcs.firstOrNull { n ->
            val nLoc = n.lastSeenLocationId.ifBlank { n.homeLocationId }
            val revealed = NestedFlagsCodec.getNpcRevealedFacts(flagsObj, n.id)
            val gated = NestedFlagsCodec.getNpcGatedFacts(flagsObj, n.id)
            n.isPresentAndTalkable() && nLoc in reachableIds && gated.any { it.revealCondition != null && it.id !in revealed }
        }
        if (npcWithFacts != null) {
            val nLoc = npcWithFacts.lastSeenLocationId.ifBlank { npcWithFacts.homeLocationId }
            locById[nLoc]?.name?.let { return it }
        }

        // 4. Any unvisited reachable room, or first reachable room
        return reachableIds.mapNotNull { locById[it] }.firstOrNull { !it.visited }?.name
            ?: exits.firstOrNull()?.second
    }

    private suspend fun resolveClueDiscovery(
        dao: StoryRepository,
        state: StoryStateEntity,
        campaignId: String,
        locId: String,
        locName: String,
        pois: List<String>,
        lowerAction: String,
        turnsInLoc: Int,
        turnsSinceReveal: Int,
        matchedTriggerRecord: ClueEntity?,
        isSuccess: Boolean,
        outcomeTier: RollOutcomeTier? = null,
        isInvestigatingAction: Boolean,
        effectiveRollSkill: String?,
        rollStats: String,
        outcomeTextIn: String,
        legacyClueEntities: List<ClueEntity>,
        trackedClues: List<TrackedClue>,
        presentNpcs: List<NpcEntity>,
        presentNpcNames: List<String>,
        allLocations: List<LocationEntity> = emptyList(),
        exits: List<Pair<String, String>> = emptyList(),
        sheet: CharacterSheet?
    ): ClueDiscoveryOutcome {
        var revealLine: String? = null
        var revealedClue: TrackedClue? = null
        var revealedClueEntityId: String? = null
        val triggerTransfers = mutableListOf<String>()
        var outcomeText = outcomeTextIn

        if (matchedTriggerRecord != null) {
            val isNearMiss = !isSuccess && outcomeTier == RollOutcomeTier.NEAR_MISS
            if (matchedTriggerRecord.plainSight || isSuccess || isNearMiss) {
                val nearMissCostNote = if (isNearMiss) {
                    val consequence = RollConsequenceMenu.pick(
                        genre = "Mystery",
                        tier = RollOutcomeTier.NEAR_MISS,
                        skill = effectiveRollSkill ?: "Investigation"
                    )
                    " (Near miss — success at a cost: ${consequence?.narrative ?: "you draw unwanted attention while uncovering the lead"})"
                } else ""
                if (matchedTriggerRecord.route.startsWith("GROUP:", ignoreCase = true)) {
                    val code = matchedTriggerRecord.route.removePrefix("GROUP:").ifBlank { matchedTriggerRecord.id }
                    val unlocked = NpcConversationEngine.unlockClueGroupOrId(
                        repo = storyRepository,
                        campaignId = campaignId,
                        clueCodeOrId = code,
                        sheet = sheet,
                        sourceLabel = locName,
                        preferredClueId = matchedTriggerRecord.id
                    ) ?: matchedTriggerRecord
                    revealedClueEntityId = unlocked.id
                    revealedClue = TrackedClue(unlocked.title, unlocked.text, unlocked.locationId, unlocked.route, unlocked.pointsTo, found = true)
                    if (unlocked.recordType.equals("ITEM", ignoreCase = true) && sheet != null &&
                        sheet.inventory.none { it.name.equals(unlocked.title, ignoreCase = true) }
                    ) {
                        triggerTransfers.add("Received ${unlocked.title}")
                    }
                    val foundSpot = pois.firstOrNull { poi ->
                        poi.lowercase().split(Regex("[^a-z0-9]+")).any { w -> w.length >= 4 && lowerAction.contains(w) }
                    } ?: pois.firstOrNull() ?: locName
                    val provesNote = if (unlocked.pointsTo.isNotBlank()) " (Proves: ${unlocked.pointsTo})" else ""
                    revealLine = "Found at $foundSpot$nearMissCostNote: ${unlocked.title} — ${unlocked.text}$provesNote"
                    if (isNearMiss) {
                        outcomeText = "Near miss on ${effectiveRollSkill ?: "search"} check ($rollStats) — you still uncover the lead at a cost$nearMissCostNote."
                    }
                } else {
                    val updatedRec = storyRepository.markClueFound(campaignId, matchedTriggerRecord.id)
                        ?: matchedTriggerRecord
                    revealedClueEntityId = updatedRec.id
                    revealedClue = TrackedClue(updatedRec.title, updatedRec.text, updatedRec.locationId, updatedRec.route, updatedRec.pointsTo, found = true)
                    dao.saveLocationEvent(
                        LocationEventEntity(
                            id = java.util.UUID.randomUUID().toString(),
                            campaignId = campaignId,
                            locationId = locId,
                            turnNumber = turnsInLoc,
                            day = state.day,
                            minute = state.minuteOfDay,
                            text = "Found ${updatedRec.title}: ${updatedRec.text}",
                            source = "APP"
                        )
                    )
                    if (updatedRec.recordType.equals("ITEM", ignoreCase = true) && sheet != null) {
                        val alreadyHas = sheet.inventory.any { it.name.equals(updatedRec.title, ignoreCase = true) }
                        if (!alreadyHas) {
                            storyRepository.saveCharacterSheet(campaignId, sheet.withItemAdded(updatedRec.title))
                            triggerTransfers.add("Received ${updatedRec.title}")
                        }
                    }
                    val foundSpot = pois.firstOrNull() ?: locName
                    val provesNote = if (updatedRec.pointsTo.isNotBlank()) " (Proves: ${updatedRec.pointsTo})" else ""
                    revealLine = "Found at $foundSpot$nearMissCostNote: ${updatedRec.title} — ${updatedRec.text}$provesNote"
                    if (isNearMiss) {
                        outcomeText = "Near miss on ${effectiveRollSkill ?: "search"} check ($rollStats) — you still uncover the lead at a cost$nearMissCostNote."
                    }
                }
            } else {
                // Plain fail where a clue exists: NEVER a dead end — give a named alternative route!
                val allCluesForAlt = dao.getClues(campaignId)
                val sibling = allCluesForAlt.firstOrNull {
                    it.id != matchedTriggerRecord.id &&
                        !it.found &&
                        it.active &&
                        it.route.isNotBlank() &&
                        it.route.equals(matchedTriggerRecord.route, ignoreCase = true)
                }
                val siblingLocName = sibling?.let { s -> allLocations.firstOrNull { it.id == s.locationId }?.name }
                val altRoute = when {
                    !siblingLocName.isNullOrBlank() && siblingLocName != locName ->
                        "Try another angle in the $siblingLocName instead."
                    presentNpcNames.isNotEmpty() ->
                        "Try questioning ${presentNpcNames.first()} or coming back with a different tool or approach."
                    exits.isNotEmpty() ->
                        "Try checking the ${exits.first().second} or questioning someone nearby for another angle."
                    else ->
                        "Try a different skill, a tool, or questioning someone nearby for an alternate route."
                }
                outcomeText = "Failed ${effectiveRollSkill ?: "search"} check ($rollStats) — your attempt fell short here, but there is another way: $altRoute"
            }
        } else if (isInvestigatingAction && trackedClues.isNotEmpty()) {
            val freshSt = dao.getState(campaignId) ?: state
            val flMut = runCatching { JSONObject(freshSt.flags) }.getOrDefault(JSONObject())
            val searchTurnsInLoc = flMut.optInt("searchTurnsIn_${locId}", 0) + 1
            flMut.put("searchTurnsIn_${locId}", searchTurnsInLoc)
            storyRepository.saveStateLocked(campaignId, freshSt.copy(flags = flMut.toString()))
            val clueEval = clueDirector.evaluateClueReveal(
                clues = trackedClues,
                currentLocationId = locId,
                currentLocationName = locName,
                presentNpcIds = presentNpcs.map { it.id },
                presentNpcNames = presentNpcNames,
                visitedLocationTurnCount = turnsInLoc,
                turnsSinceLastReveal = turnsSinceReveal,
                isSearchOrTalkSuccess = isSuccess,
                turnsWithoutRevealInLocation = searchTurnsInLoc
            )
            if (clueEval.eligibleClue != null) {
                revealedClue = clueEval.eligibleClue
                val matchingEntity = legacyClueEntities.firstOrNull { it.title == clueEval.eligibleClue.title }
                if (matchingEntity != null) {
                    val markedEntity = storyRepository.markClueFound(campaignId, matchingEntity.id) ?: matchingEntity
                    revealedClueEntityId = markedEntity.id
                    dao.saveLocationEvent(
                        LocationEventEntity(
                            id = java.util.UUID.randomUUID().toString(),
                            campaignId = campaignId,
                            locationId = locId,
                            turnNumber = turnsInLoc,
                            day = state.day,
                            minute = state.minuteOfDay,
                            text = "Found ${matchingEntity.title}: ${matchingEntity.text}",
                            source = "APP"
                        )
                    )
                }
                val latestState = dao.getState(campaignId) ?: state
                val latestFlags = runCatching { JSONObject(latestState.flags) }.getOrDefault(JSONObject())
                latestFlags.put("turnsSinceClueReveal", 0)
                storyRepository.saveStateLocked(campaignId, latestState.copy(flags = latestFlags.toString()))
                val foundSpot = pois.firstOrNull() ?: locName
                revealLine = "Found at $foundSpot: ${clueEval.eligibleClue.clueText}"
            }
        }
        return ClueDiscoveryOutcome(revealLine, revealedClue, revealedClueEntityId, triggerTransfers, outcomeText)
    }

    private suspend fun tryResolveNpcInitiation(
        dao: StoryRepository,
        state: StoryStateEntity,
        campaignId: String,
        locId: String,
        actionText: String,
        justMoved: Boolean,
        turnsInLoc: Int,
        presentNpcs: List<NpcEntity>,
        dmTalkNpc: NpcEntity?,
        activeConvNpcName: String?,
        sheet: CharacterSheet?,
        llmGenerate: suspend (systemPrompt: String, userPrompt: String) -> String
    ): NpcInitOutcome {
        val freshStForTalk = dao.getState(campaignId) ?: state
        val freshFlForTalk = runCatching { JSONObject(freshStForTalk.flags) }.getOrDefault(JSONObject())
        val talkTriggeredKey = "npcInitiated_${locId}"
        val alreadyInitiatedHere = freshFlForTalk.optJSONArray(talkTriggeredKey)?.let { arr ->
            (0 until arr.length()).map { arr.optString(it) }.toSet()
        }.orEmpty()
        val validDmTalkNpc = dmTalkNpc?.takeIf { npc ->
            npc.metState != "MET" && npc.id !in alreadyInitiatedHere
        }
        val initiatorNpc = validDmTalkNpc ?: NpcConversationEngine.checkAppSideInitiation(
            repo = storyRepository,
            campaignId = campaignId,
            presentNpcs = presentNpcs,
            playerInput = actionText,
            justMoved = justMoved,
            turnsInLoc = turnsInLoc
        )
        if (initiatorNpc != null) {
            if (validDmTalkNpc != null) {
                val updatedList = alreadyInitiatedHere.toMutableList().apply { add(initiatorNpc.id) }
                freshFlForTalk.put(talkTriggeredKey, org.json.JSONArray(updatedList))
                storyRepository.saveStateLocked(campaignId, freshStForTalk.copy(flags = freshFlForTalk.toString()))
            }
            val approach = "${initiatorNpc.name} approaches you."
            val entered = NpcConversationEngine.enterConversation(
                repo = storyRepository,
                campaignId = campaignId,
                npcId = initiatorNpc.id,
                approachNarration = approach,
                sheet = sheet,
                llmGenerate = llmGenerate
            )
            if (entered.entered) {
                return NpcInitOutcome(
                    convNpcName = entered.npcName,
                    mode = ChatInteractionMode.CONVERSATION,
                    approachLine = entered.approachNarration,
                    openingLine = entered.npcOpeningLine,
                    debugPrompt = entered.debugPrompt
                )
            }
        }
        return NpcInitOutcome(activeConvNpcName, ChatInteractionMode.NARRATION, null, null, "")
    }

    private fun parsePoisClean(raw: String): List<String> {
        val trimmed = raw.trim()
        if (trimmed.isBlank() || trimmed == "[]") return emptyList()
        if (trimmed.startsWith("[")) {
            return runCatching {
                val arr = org.json.JSONArray(trimmed)
                (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { s -> s.isNotBlank() } }
            }.getOrElse { ClueTracker.extractPointsOfInterest("Points of interest: $trimmed") }
        }
        return ClueTracker.extractPointsOfInterest("Points of interest: $trimmed")
    }

    private fun formatRepeatTravelTemplate(locName: String, presentNpcs: List<NpcEntity>): String {
        if (presentNpcs.isEmpty()) return "You return to $locName."
        val names = presentNpcs.map { NpcConversationEngine.publicDisplayName(it) }
        val joined = when (names.size) {
            1 -> names[0].replaceFirstChar { it.uppercase() } + " is here."
            2 -> "${names[0].replaceFirstChar { it.uppercase() }} and ${names[1]} are here."
            else -> names.dropLast(1).joinToString(", ").replaceFirstChar { it.uppercase() } + ", and ${names.last()} are here."
        }
        return "You return to $locName. $joined"
    }

    private suspend fun applyNarrationRuntimeGuard(
        firstReply: String,
        sysPrompt: String,
        turnPrompt: String,
        locId: String,
        locName: String,
        locDesc: String,
        locLayoutNotes: String,
        locations: List<LocationEntity>,
        npcs: List<NpcEntity>,
        presentNpcs: List<NpcEntity>,
        allClues: List<ClueEntity>,
        actionText: String,
        outcomeText: String,
        revealLine: String?,
        worldClockEvent: String?,
        recentExchangeSummary: String,
        transfersThisTurn: List<String>,
        visibleCluesAndItems: List<String>,
        secretIndex: SecretIndex? = null,
        flagsObj: JSONObject = JSONObject(),
        llmGenerate: suspend (systemPrompt: String, userPrompt: String) -> String
    ): String {
        val allowedLower = buildString {
            append(locName).append(' ')
            append(locDesc).append(' ')
            append(locLayoutNotes).append(' ')
            presentNpcs.forEach { npc ->
                val publicRole = NestedFlagsCodec.getNpcProfile(flagsObj, npc.id)
                    ?.publicRole?.takeIf { it.isNotBlank() } ?: npc.role
                append(npc.name).append(' ').append(publicRole).append(' ')
            }
            append(actionText).append(' ')
            append(outcomeText).append(' ')
            append(revealLine.orEmpty()).append(' ')
            append(worldClockEvent.orEmpty()).append(' ')
            transfersThisTurn.forEach { append(it).append(' ') }
            visibleCluesAndItems.forEach { append(it).append(' ') }
        }.lowercase()
        val allowedSet = setOf(allowedLower)

        val presentIds = presentNpcs.map { it.id }.toSet()
        val forbiddenTerms = mutableListOf<String>()
        // 1. Off-scene campaign locations
        for (loc in locations) {
            if (loc.id == locId || loc.parentId.isBlank()) continue
            val name = loc.name.trim()
            if (name.length >= 4 && !allowedLower.contains(name.lowercase())) {
                forbiddenTerms.add(name)
            }
        }
        // Common hallucinated room phrase
        if (!allowedLower.contains("captain's office")) {
            forbiddenTerms.add("captain's office")
        }
        // 2. Absent campaign NPCs
        for (npc in npcs) {
            if (npc.id in presentIds) continue
            val full = npc.name.trim()
            if (full.length >= 4 && !allowedLower.contains(full.lowercase())) {
                forbiddenTerms.add(full)
            }
            val surname = full.split(" ").lastOrNull().orEmpty()
            if (surname.length >= 5 && surname != full && !allowedLower.contains(surname.lowercase())) {
                forbiddenTerms.add(surname)
            }
        }
        // 3. Unfound hidden clue/item titles
        for (clue in allClues) {
            if (clue.found || clue.plainSight) continue
            val title = clue.title.trim()
            if (title.length >= 5 && !allowedLower.contains(title.lowercase())) {
                forbiddenTerms.add(title)
            }
        }

        fun findViolations(text: String): List<String> {
            val lower = text.lowercase()
            val termHits = forbiddenTerms.filter { term ->
                Regex("\\b${Regex.escape(term.lowercase())}\\b").containsMatchIn(lower)
            }
            val secretHits = secretIndex?.findLeakedSnippets(text, allowedSet).orEmpty()
            return (termHits + secretHits).distinct()
        }

        fun hasSpokenNpcDialogue(text: String): Boolean {
            if (presentNpcs.isEmpty()) return false
            // Detect double-quoted speech of 3+ words in narration
            return Regex("\"[^\"]{12,}\"").containsMatchIn(text) ||
                Regex("“[^”]{12,}”").containsMatchIn(text)
        }

        val v1 = findViolations(firstReply)
        val spokeForNpc1 = hasSpokenNpcDialogue(firstReply)
        if (v1.isEmpty() && !spokeForNpc1) return firstReply

        // Retry once with explicit correction
        val correctionParts = mutableListOf<String>()
        if (v1.isNotEmpty()) correctionParts.add("Stay strictly in $locName. Do NOT mention: ${v1.joinToString(", ")}.")
        if (spokeForNpc1) correctionParts.add("Do NOT write spoken dialogue or quote words for any NPC in narration — describe only actions and posture.")
        val retryPrompt = "$turnPrompt\n\nCORRECTION: ${correctionParts.joinToString(" ")}"
        val secondReply = llmGenerate(sysPrompt, retryPrompt)
        val v2 = findViolations(secondReply)
        val spokeForNpc2 = hasSpokenNpcDialogue(secondReply)
        if (v2.isEmpty() && !spokeForNpc2) return secondReply
        if (v2.isEmpty() && spokeForNpc2) {
            // Strip stray quoted NPC dialogue cleanly as a safe fallback
            val stripped = secondReply
                .replace(Regex("\"[^\"]{12,}\""), "")
                .replace(Regex("“[^”]{12,}”"), "")
                .replace(Regex("\\s{2,}"), " ")
                .trim()
            if (stripped.length >= 20) return stripped
        }

        // Fall back to clean templated line
        val npcNote = if (presentNpcs.isEmpty()) "" else {
            val names = presentNpcs.joinToString(" and ") { NpcConversationEngine.publicDisplayName(it) }
            " $names ${if (presentNpcs.size == 1) "is" else "are"} here."
        }
        val detail = listOfNotNull(
            revealLine?.takeIf { it.isNotBlank() },
            outcomeText.takeIf { it.isNotBlank() && !it.equals("You remain in $locName.", ignoreCase = true) }
        ).joinToString(" ")
        return if (detail.isNotBlank()) {
            "In $locName: $detail$npcNote"
        } else {
            "You remain in $locName.$npcNote"
        }
    }

    private suspend fun tryHandleConversationFastPath(
        campaignId: String,
        actionText: String,
        lowerAction: String,
        forceConversationNpc: NpcEntity?,
        npcSpokeLastTurn: Boolean,
        classified: ClassifiedAction,
        convState: ConversationModeState,
        presentNpcs: List<NpcEntity>,
        sheet: CharacterSheet?,
        llmGenerate: suspend (systemPrompt: String, userPrompt: String) -> String,
        llmSummarize: (suspend (systemPrompt: String, userPrompt: String) -> String)?
    ): TurnResult? {
        fun findExplicitSwitchNpc(npcsHere: List<NpcEntity>): NpcEntity? {
            val hasSwitchPrefix = Regex("\\b(walk|go|head|move|turn|sit|approach|step|talk|speak)\\s+(over\\s+to|up\\s+to|back\\s+to|back\\s+towards|towards|to|beside|next\\s+to|by|with)\\b", RegexOption.IGNORE_CASE)
                .containsMatchIn(lowerAction)
            if (!hasSwitchPrefix) return null
            return NpcNameMatcher.findBestMatch(actionText, npcsHere)
        }

        val activeConvNpc = convState.activeNpcId
            ?.takeIf { convState.mode == ChatInteractionMode.CONVERSATION }
            ?.let { id -> presentNpcs.firstOrNull { it.id == id } }

        if (activeConvNpc != null && !classified.isMovementIntent && !classified.isAttackIntent) {
            val switchedNpc = (forceConversationNpc ?: findExplicitSwitchNpc(presentNpcs))?.takeIf { it.id != activeConvNpc.id }
            if (switchedNpc != null) {
                NpcConversationEngine.exitConversation(storyRepository, campaignId, llmSummarize)
                NpcConversationEngine.enterConversation(storyRepository, campaignId, switchedNpc.id, sheet = sheet)
            }
            val convRes = NpcConversationEngine.handleConversationTurn(
                repo = storyRepository,
                campaignId = campaignId,
                playerInput = actionText,
                sheet = sheet,
                llmGenerate = llmGenerate,
                llmSummarize = llmSummarize
            )
            return TurnResult(
                narrationText = convRes.replyText,
                rollCardStats = "",
                combatTriggered = false,
                encounterEnemyRole = null,
                revealedClue = null,
                activeConversationNpcName = convRes.activeConversationNpcName,
                speakerName = convRes.speakerName,
                interactionMode = if (convRes.endedConversation) ChatInteractionMode.NARRATION else ChatInteractionMode.CONVERSATION,
                conversationEndNotice = convRes.endNotice,
                debugPrompt = convRes.debugPrompt
            )
        }

        if (!classified.isMovementIntent && !classified.isAttackIntent) {
            val allNpcsNow = storyRepository.getNpcs(campaignId)
            val allLocsNow = storyRepository.getLocations(campaignId)
            val looksLikeTalkOrAddress = forceConversationNpc == null && (
                NpcConversationEngine.PLAYER_START_REGEX.containsMatchIn(lowerAction) ||
                    actionText.contains('?') ||
                    actionText.contains('"') ||
                    Regex("\\b(hi|hey|hello|talk|speak|ask|greet|tell|hey\\s+there|excuse\\s+me)\\b", RegexOption.IGNORE_CASE).containsMatchIn(lowerAction)
                )
            if (looksLikeTalkOrAddress) {
                val curFlags = storyRepository.getState(campaignId)?.flags?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
                val absent = NpcConversationEngine.detectAbsentNamedNpc(actionText, presentNpcs, allNpcsNow, allLocsNow, curFlags)
                if (absent != null) {
                    val (absentNpc, observedLocName) = absent
                    val honestText = if (observedLocName.isNotBlank()) {
                        "${absentNpc.name} isn't here. You last saw them at $observedLocName."
                    } else {
                        "${absentNpc.name} isn't here, and you aren't sure where they are right now."
                    }
                    return TurnResult(
                        narrationText = honestText,
                        rollCardStats = "",
                        combatTriggered = false,
                        encounterEnemyRole = null,
                        revealedClue = null,
                        interactionMode = ChatInteractionMode.NARRATION
                    )
                }
            }
            val startNpc = when {
                forceConversationNpc != null -> forceConversationNpc
                else -> NpcConversationEngine.detectPlayerStartConversation(actionText, presentNpcs, npcSpokeLastTurn, allNpcsNow)
                    ?: classified.targetId?.let { tid -> presentNpcs.firstOrNull { it.id == tid } }
            }
            if (startNpc != null) {
                val entered = NpcConversationEngine.enterConversation(
                    repo = storyRepository,
                    campaignId = campaignId,
                    npcId = startNpc.id,
                    sheet = sheet
                )
                if (entered.entered) {
                    val convRes = NpcConversationEngine.handleConversationTurn(
                        repo = storyRepository,
                        campaignId = campaignId,
                        playerInput = actionText,
                        sheet = sheet,
                        llmGenerate = llmGenerate,
                        llmSummarize = llmSummarize
                    )
                    return TurnResult(
                        narrationText = convRes.replyText,
                        rollCardStats = "",
                        combatTriggered = false,
                        encounterEnemyRole = null,
                        revealedClue = null,
                        activeConversationNpcName = convRes.activeConversationNpcName,
                        speakerName = convRes.speakerName,
                        interactionMode = if (convRes.endedConversation) ChatInteractionMode.NARRATION else ChatInteractionMode.CONVERSATION,
                        conversationEndNotice = convRes.endNotice,
                        debugPrompt = convRes.debugPrompt
                    )
                }
            } else if (Regex("^\\s*(?:(?:i|we)(?:'m|'ll|'d|\\s+want\\s+to|\\s+try\\s+to)?\\s+)?(?:talk\\s+to|speak\\s+(?:to|with)|chat\\s+with|address)\\s+\\S+", RegexOption.IGNORE_CASE).containsMatchIn(lowerAction)) {
                // Explicit "talk to <target>" / "speak with <target>" matched no present NPC -> return honest 0-LLM response
                // rather than letting DM narration invent unspoken player questions!
                val unavailableMatch = NpcNameMatcher.findBestMatch(
                    actionText,
                    allNpcsNow.filter { !it.isPresentAndTalkable() }
                )
                val msg = when {
                    unavailableMatch != null ->
                        "${unavailableMatch.name} cannot speak right now (${unavailableMatch.status.lowercase()})."
                    presentNpcs.isNotEmpty() ->
                        "You don't see anyone by that name here to talk to. Present here: ${presentNpcs.joinToString(", ") { NpcConversationEngine.publicDisplayName(it) }}."
                    else ->
                        "There is no one here to talk to right now."
                }
                return TurnResult(
                    narrationText = msg,
                    rollCardStats = "",
                    combatTriggered = false,
                    encounterEnemyRole = null,
                    revealedClue = null,
                    interactionMode = ChatInteractionMode.NARRATION,
                    debugPrompt = "=== EXPLICIT TALK UNRESOLVED (0 LLM CALLS) ==="
                )
            }
        }

        if (activeConvNpc != null && (classified.isMovementIntent || classified.isAttackIntent)) {
            NpcConversationEngine.exitConversation(storyRepository, campaignId, llmSummarize)
        }
        return null
    }

    private suspend fun tryHandleRestWaitOrPotion(
        campaignId: String,
        actionText: String,
        state: StoryStateEntity,
        curLoc: LocationEntity?,
        flagsObj: JSONObject,
        sheet: CharacterSheet?,
        rollRandom: kotlin.random.Random
    ): TurnResult? {
        val restWaitCmd = WorldClockEngine.parseChatRestOrWait(actionText, state.minuteOfDay)
        if (restWaitCmd != null) {
            val policy = WorldClockEngine.getRestPolicy(flagsObj)
            when (restWaitCmd) {
                is WorldClockEngine.ParsedChatTimeAction.ShortRest,
                is WorldClockEngine.ParsedChatTimeAction.LongRest -> {
                    val isLong = restWaitCmd is WorldClockEngine.ParsedChatTimeAction.LongRest
                    val elig = WorldClockEngine.checkRestEligibility(
                        flagsObj = flagsObj,
                        day = state.day,
                        minuteOfDay = state.minuteOfDay,
                        isLongRest = isLong
                    )
                    if (!elig.allowed) {
                        return TurnResult(
                            narrationText = elig.blockReason,
                            rollCardStats = "",
                            combatTriggered = false,
                            encounterEnemyRole = null,
                            revealedClue = null,
                            interactionMode = ChatInteractionMode.NARRATION,
                            debugPrompt = "=== TEMPLATE (REST DISALLOWED, 0 LLM CALLS) ==="
                        )
                    }
                    val adv = storyRepository.advanceTime(
                        campaignId = campaignId,
                        reason = if (isLong) "long_rest" else "short_rest",
                        allowInterruptions = true,
                        checkDangerEncounter = elig.mode == RestPolicyMode.DANGER_CHECK,
                        random = rollRandom
                    )
                    if (adv.interrupted) {
                        val hasCombat = !adv.spawnedEnemyRole.isNullOrBlank()
                        val msg = "Your ${if (isLong) "long" else "short"} rest is interrupted after ${WorldClockEngine.formatDuration(adv.deltaMinutes)}! ${adv.interruptionMessage}"
                        return TurnResult(
                            narrationText = msg,
                            rollCardStats = "",
                            combatTriggered = hasCombat,
                            encounterEnemyRole = adv.spawnedEnemyRole,
                            revealedClue = null,
                            interactionMode = ChatInteractionMode.NARRATION,
                            debugPrompt = "=== TEMPLATE (REST INTERRUPTED, 0 LLM CALLS) ===",
                            combatEnemyCount = adv.spawnedEnemyCount.coerceAtLeast(1)
                        )
                    }
                    val curSheet = storyRepository.getCharacterSheet(campaignId) ?: sheet
                    val summaryText = if (curSheet != null) {
                        val summary = if (isLong) {
                            curSheet.longRestDetailed()
                        } else {
                            val autoDice = if (curSheet.hp < curSheet.hpMax && curSheet.hitDiceUsed < curSheet.level) 1 else 0
                            curSheet.shortRestDetailed(autoDice, rollRandom)
                        }
                        storyRepository.saveCharacterSheet(campaignId, summary.updatedSheet)
                        if (isLong) storyRepository.recordLongRestCompleted(campaignId)
                        summary.toDisplayString(isLongRest = isLong)
                    } else {
                        if (isLong) {
                            storyRepository.recordLongRestCompleted(campaignId)
                            "Long rest complete."
                        } else {
                            "Short rest complete."
                        }
                    }
                    val phaseLine = "It is now Day ${adv.newDay}, ${adv.phaseDescriptor}."
                    val evNote = if (adv.counterNotes.isNotEmpty()) " ${adv.counterNotes.joinToString(" ")}" else ""
                    return TurnResult(
                        narrationText = "$summaryText $phaseLine$evNote",
                        rollCardStats = summaryText,
                        combatTriggered = false,
                        encounterEnemyRole = null,
                        revealedClue = null,
                        interactionMode = ChatInteractionMode.NARRATION,
                        debugPrompt = "=== TEMPLATE (${if (isLong) "LONG" else "SHORT"} REST, 0 LLM CALLS) ==="
                    )
                }
                is WorldClockEngine.ParsedChatTimeAction.Wait -> {
                    val adv = storyRepository.advanceTime(
                        campaignId = campaignId,
                        reason = "wait",
                        minutesOverride = restWaitCmd.minutes,
                        allowInterruptions = true,
                        checkDangerEncounter = policy.shortRestMode == RestPolicyMode.DANGER_CHECK,
                        random = rollRandom
                    )
                    val durText = WorldClockEngine.formatDuration(adv.deltaMinutes)
                    if (adv.interrupted) {
                        val hasCombat = !adv.spawnedEnemyRole.isNullOrBlank()
                        return TurnResult(
                            narrationText = "After waiting $durText, you are interrupted! ${adv.interruptionMessage}",
                            rollCardStats = "",
                            combatTriggered = hasCombat,
                            encounterEnemyRole = adv.spawnedEnemyRole,
                            revealedClue = null,
                            interactionMode = ChatInteractionMode.NARRATION,
                            debugPrompt = "=== TEMPLATE (WAIT INTERRUPTED, 0 LLM CALLS) ===",
                            combatEnemyCount = adv.spawnedEnemyCount.coerceAtLeast(1)
                        )
                    }
                    val phaseLine = "It is now Day ${adv.newDay}, ${adv.phaseDescriptor}."
                    val evNote = if (adv.counterNotes.isNotEmpty()) " ${adv.counterNotes.joinToString(" ")}" else ""
                    return TurnResult(
                        narrationText = "You wait for $durText. $phaseLine$evNote",
                        rollCardStats = "",
                        combatTriggered = false,
                        encounterEnemyRole = null,
                        revealedClue = null,
                        interactionMode = ChatInteractionMode.NARRATION,
                        debugPrompt = "=== TEMPLATE (WAIT, 0 LLM CALLS) ==="
                    )
                }
            }
        }

        if (Regex("\\b(drink|use|quaff|sip|take)\\b.*\\b(healing\\s+potion|potion\\s+of\\s+healing|potion)\\b", RegexOption.IGNORE_CASE).containsMatchIn(actionText)) {
            val curSheet = storyRepository.getCharacterSheet(campaignId) ?: sheet
            val potionItem = curSheet?.inventory?.firstOrNull {
                it.name.equals("Potion of Healing", ignoreCase = true) || it.name.contains("healing potion", ignoreCase = true)
            }
            if (curSheet == null || potionItem == null || potionItem.qty <= 0) {
                return TurnResult(
                    narrationText = "You pat your pockets, but you have no healing potions left.",
                    rollCardStats = "",
                    combatTriggered = false,
                    encounterEnemyRole = null,
                    revealedClue = null,
                    interactionMode = ChatInteractionMode.NARRATION,
                    debugPrompt = "=== TEMPLATE (NO POTION LEFT, 0 LLM CALLS) ==="
                )
            }
            val healRoll = rollRandom.nextInt(1, 5) + rollRandom.nextInt(1, 5) + 2 // 2d4+2
            val beforeHp = curSheet.hp
            val updatedSheet = curSheet.withHpChange(healRoll).withItemRemoved(potionItem.name, 1)
            storyRepository.saveCharacterSheet(campaignId, updatedSheet)
            val actualHeal = updatedSheet.hp - beforeHp
            val remainingQty = updatedSheet.inventory.firstOrNull { it.name.equals(potionItem.name, ignoreCase = true) }?.qty ?: 0
            storyRepository.advanceTime(campaignId, "exploration", allowInterruptions = true)
            val fullMsg = "You drink a ${potionItem.name}, restoring $actualHeal HP (rolled 2d4+2 = $healRoll; HP ${updatedSheet.hp}/${updatedSheet.hpMax}, $remainingQty left)."
            return TurnResult(
                narrationText = fullMsg,
                rollCardStats = "Potion of Healing: 2d4+2 = $healRoll (+$actualHeal HP)",
                combatTriggered = false,
                encounterEnemyRole = null,
                revealedClue = null,
                interactionMode = ChatInteractionMode.NARRATION,
                debugPrompt = "=== TEMPLATE (HEALING POTION, 0 LLM CALLS) ==="
            )
        }
        return null
    }

    private suspend fun tryHandleEpisodeKeywordOrLockAction(
        campaignId: String,
        actionText: String,
        locId: String,
        locName: String,
        presentNpcs: List<NpcEntity>,
        convState: ConversationModeState,
        activeEpisode: EpisodeRuntimeState?,
        sheet: CharacterSheet?,
        rollRandom: kotlin.random.Random
    ): TurnResult? {
        if (activeEpisode == null || activeEpisode.completed) {
            val matchedSeason = SeasonEngine.findMatchingSeasonLeadAtLocation(
                repo = storyRepository,
                campaignId = campaignId,
                locationId = locId,
                actionText = actionText
            )
            if (matchedSeason != null) {
                if (convState.mode == ChatInteractionMode.CONVERSATION) {
                    NpcConversationEngine.exitConversation(storyRepository, campaignId, null)
                }
                val startOutcome = SeasonEngine.activateSeasonLead(
                    repo = storyRepository,
                    campaignId = campaignId,
                    seasonId = matchedSeason.seasonId
                )
                if (startOutcome != null) {
                    val replyText = if (startOutcome.awaitingConfirmation) {
                        startOutcome.confirmationPrompt
                    } else {
                        val skel = startOutcome.startedRuntime?.skeletonId?.let { BuiltInEpisodeSkeletons.byId(it) }
                        startOutcome.startedRuntime?.filledTexts?.get(skel?.hookField?.id)
                            ?.takeIf { it.length >= 12 }
                            ?: "You commit to following the lead right away."
                    }
                    return TurnResult(
                        narrationText = replyText,
                        rollCardStats = "",
                        combatTriggered = false,
                        encounterEnemyRole = null,
                        revealedClue = null,
                        activeConversationNpcName = null,
                        speakerName = null,
                        interactionMode = ChatInteractionMode.NARRATION,
                        debugPrompt = "=== LEAD ACTIVATION (0 LLM CALLS) ===\nLocation: $locName\nAction: $actionText"
                    )
                }
            }
        }
        val matchedKw = EpisodeRunner.findMatchingKeywordRule(
            repo = storyRepository,
            campaignId = campaignId,
            rawText = actionText,
            presentNpcs = presentNpcs,
            sheet = sheet
        )
        if (matchedKw != null) {
            val kwRes = EpisodeRunner.dispatch(
                repo = storyRepository,
                campaignId = campaignId,
                event = EpisodeEvent.PlayerAction(
                    actionTag = matchedKw.rule.triggerFilter,
                    targetSlot = matchedKw.resolvedTargetSlot,
                    rawText = actionText,
                    matchedRuleId = matchedKw.rule.ruleId
                ),
                sheet = sheet
            )
            if (matchedKw.rule.ruleId in kwRes.firedRuleIds) {
                if (convState.mode == ChatInteractionMode.CONVERSATION) {
                    NpcConversationEngine.exitConversation(storyRepository, campaignId, null)
                }
                val summary = EpisodeRunner.summarizeKeywordRuleEffects(matchedKw.rule, activeEpisode)
                return TurnResult(
                    narrationText = summary,
                    rollCardStats = "",
                    combatTriggered = !kwRes.spawnedEnemyRole.isNullOrBlank(),
                    encounterEnemyRole = kwRes.spawnedEnemyRole,
                    revealedClue = null,
                    activeConversationNpcName = null,
                    speakerName = null,
                    interactionMode = ChatInteractionMode.NARRATION,
                    debugPrompt = "=== EPISODE KEYWORD RULE (${matchedKw.rule.ruleId}, 0 LLM CALLS) ===\nLocation: $locName\nAction: $actionText",
                    combatEnemyCount = kwRes.spawnedEnemyCount.coerceAtLeast(1)
                )
            }
        }

        val lockAction = EpisodeRunner.findMatchingLocationLockAction(
            repo = storyRepository,
            campaignId = campaignId,
            rawText = actionText,
            currentLocationId = locId,
            sheet = sheet
        )
        if (lockAction != null) {
            val resolvedLock = RollEngine.modifierFor(sheet, lockAction.skill)
            val lockRoll = RollEngine.resolveAndReport(
                repo = storyRepository,
                campaignId = campaignId,
                rollKey = lockAction.rollKey,
                resolved = resolvedLock,
                difficulty = Difficulty.MEDIUM,
                mode = RollMode.NORMAL,
                random = rollRandom,
                dcOverride = lockAction.dc,
                sheet = sheet
            )
            val lockText = if (lockRoll.success) {
                "You pick the lock on ${lockAction.locationName}."
            } else {
                NpcGossipEngine.recordRoomEvent(
                    repo = storyRepository,
                    campaignId = campaignId,
                    locationId = locId,
                    kind = SecretKind.FAILED_STEALTH_OR_THEFT,
                    summary = "Someone was caught tampering with the lock to ${lockAction.locationName}."
                )
                "You fail to pick the lock on ${lockAction.locationName}."
            }
            return TurnResult(
                narrationText = lockText,
                rollCardStats = RollEngine.resultMessage(lockRoll),
                combatTriggered = false,
                encounterEnemyRole = null,
                revealedClue = null,
                activeConversationNpcName = null,
                speakerName = null,
                interactionMode = ChatInteractionMode.NARRATION,
                debugPrompt = "=== EPISODE LOCK CHECK (${lockAction.ruleId}, 0 LLM CALLS) ===\nLocation: $locName\nAction: $actionText\nRoll: ${lockAction.skill} ${lockRoll.total} vs DC ${lockRoll.dc}"
            )
        }
        return null
    }

    private suspend fun handleLostMovementLoop(
        campaignId: String,
        @Suppress("UNUSED_PARAMETER") actionText: String,
        @Suppress("UNUSED_PARAMETER") classified: ClassifiedAction,
        locName: String,
        @Suppress("UNUSED_PARAMETER") sheet: CharacterSheet?,
        @Suppress("UNUSED_PARAMETER") rollRandom: kotlin.random.Random
    ): TurnResult {
        storyRepository.advanceTime(campaignId, "exploration")
        return TurnResult(
            narrationText = "You're Lost — every turn loops right back to $locName! Try 'get my bearings' (Survival DC 12) or find a map or guide.",
            rollCardStats = "",
            combatTriggered = false,
            encounterEnemyRole = null,
            revealedClue = null,
            interactionMode = ChatInteractionMode.NARRATION,
            debugPrompt = "=== TEMPLATE (LOST MOVEMENT LOOP, 0 LLM CALLS) ===\nLocation: $locName"
        )
    }

}
