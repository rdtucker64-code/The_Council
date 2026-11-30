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
    val npcInitiatedDebugPrompt: String = ""
)

class TurnEngine(
    val storyRepository: StoryRepository,
    private val clueDirector: ClueDirector = ClueDirector(pityThreshold = 2),
    private val actionClassifier: ActionClassifier = ActionClassifier()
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
        val dao = storyRepository.storyDao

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
                val newRosterId = "P${existingLocs.size + 1}"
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
                val newRosterId = "N${existingNpcs.size + 1}"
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

        storyRepository.ensureImported(campaignId)
        val dao = storyRepository.storyDao
        val state = dao.getState(campaignId) ?: StoryStateEntity(campaignId)
        val locations = dao.getLocations(campaignId)
        val edges = dao.getEdges(campaignId)
        val npcs = dao.getNpcs(campaignId)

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

        var presentNpcs = npcs.filter {
            it.status == "ALIVE" &&
            (it.lastSeenLocationId == locId || (it.lastSeenLocationId.isBlank() && it.homeLocationId == locId))
        }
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
                val safeRole = if (containsSecretLeak(npc.role, exposed)) "Guarded patron" else npc.role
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
        val sceneGoal = activeCrawl?.objectiveText ?: currentStep?.text ?: "Explore $locName."

        // 1. Action Classification & Mechanical Outcome
        val worldNpcLocations = npcs
            .filter { it.status == "ALIVE" }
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
        val classified = actionClassifier.classify(
            playerInput = playerInput,
            currentLocationExits = exits,
            presentNpcs = presentNpcPairs,
            pois = pois,
            allWorldNpcs = worldNpcLocations,
            allLocations = navigableLocations,
            currentLocationId = locId
        )

        val actionText = playerInput

        var outcomeText = "Action attempted."
        var rollStats = ""
        var isSuccess = false
        var lastRollOutcomeTier: RollOutcomeTier? = null

        var newLocationId = locId
        val convState = NestedFlagsCodec.getConversationState(flagsObj)
        val lowerAction = actionText.lowercase()
        val oneShotClock = NestedFlagsCodec.getOneShotClock(flagsObj)
        val oneShotActive = oneShotClock != null
        val npcSpokeLastTurn = recentExchangeSummary.contains('"') ||
            convState.lastConversationSummary.isNotBlank() ||
            (oneShotActive && oneShotClock?.turnsElapsed == 0)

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
                oneShotClock = oneShotClock,
                sheet = sheet
            )
        }

        val convFastResult = tryHandleConversationFastPath(
            campaignId = campaignId,
            actionText = actionText,
            lowerAction = lowerAction,
            oneShotActive = oneShotActive,
            oneShotId = oneShotClock?.oneShotId.orEmpty(),
            forceConversationNpc = routed.forceConversationNpc,
            npcSpokeLastTurn = npcSpokeLastTurn,
            classified = classified,
            convState = convState,
            presentNpcs = presentNpcs,
            sheet = sheet,
            llmGenerate = llmGenerate,
            llmSummarize = llmSummarize
        )
        if (convFastResult != null) return convFastResult

        var activeConvNpcId: String? = null
        var metNpcIdForBeat: String? = if (classified.targetId != null && !classified.isMovementIntent) {
            classified.targetId
        } else null

        var justMoved = false
        var destWasVisitedBeforeMove = false
        var roadCombatTriggered = false
        var roadEncounterEnemy: String? = null
        val activeQuestIdsNow = allQuests.filter { it.status == "ACTIVE" }.map { it.id }.toSet()

        val passiveObservation = oneShotActive && OneShotEngine.isPassiveObservationOrWait(actionText)
        val actionLooksLikeSearch = !classified.isMovementIntent && !classified.isAttackIntent && !passiveObservation && (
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

        val (matchedTriggerRecord, oneShotDcOverride) = if (oneShotActive) {
            OneShotEngine.selectMatchedTriggerRecord(
                actionText = actionText,
                classifiedSkill = classified.skill,
                actionLooksLikeSearch = actionLooksLikeSearch,
                classifiedRequiresRoll = classified.requiresRoll,
                candidates = hiddenTriggerRecordsAtLoc,
                pois = pois,
                oneShotActive = true,
                sheet = sheet,
                flagsObj = flagsObj,
                allClues = allCluesNow
            )
        } else {
            val rec = if (actionLooksLikeSearch || classified.requiresRoll) {
                hiddenTriggerRecordsAtLoc.firstOrNull { c ->
                    c.plainSight || skillMatchesTrigger(classified.skill, c.triggerSkill)
                }
            } else null
            rec to rec?.triggerDc?.takeIf { it > 0 }
        }

        val isSteamHazardAction = oneShotActive && curLoc?.rosterId == "L7" &&
            matchedTriggerRecord == null &&
            !classified.isMovementIntent && !classified.isAttackIntent &&
            Regex("\\b(steam|pipes|pipe|valve)\\b").containsMatchIn(lowerAction)

        val effectiveRollSkill: String? = when {
            isSteamHazardAction -> "Acrobatics"
            classified.requiresRoll && classified.skill != null -> classified.skill
            matchedTriggerRecord != null && !matchedTriggerRecord.plainSight ->
                matchedTriggerRecord.triggerSkill.ifBlank { "Investigation" }
            else -> null
        }
        val effectiveDcOverride: Int? = if (isSteamHazardAction) 12 else oneShotDcOverride

        if (effectiveRollSkill != null) {
            val res = RollEngine.modifierFor(sheet, effectiveRollSkill)
            val targetNpc = metNpcIdForBeat?.let { id -> presentNpcs.firstOrNull { it.id == id } } ?: presentNpcs.firstOrNull()
            val baseRollMode = if (effectiveRollSkill.equals("Persuasion", ignoreCase = true) && NestedArcEngine.hasPersuasionAdvantage(targetNpc)) {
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
            val rollRes = RollEngine.roll(res, classified.difficulty, rollMode, random = rollRandom, dcOverride = finalDcOverride)
            isSuccess = rollRes.success
            lastRollOutcomeTier = rollRes.outcomeTier
            rollStats = RollEngine.resultMessage(rollRes)
            val helpSuffix = if (allyHelp.helped && allyHelp.note.isNotBlank()) " (${allyHelp.note})" else ""
            outcomeText = if (rollRes.success) {
                "Succeeded on $effectiveRollSkill check (${rollRes.outcomeTier.name}).$helpSuffix"
            } else {
                "Failed on $effectiveRollSkill check (${rollRes.outcomeTier.name}).$helpSuffix"
            }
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
            val enteredArr = flagsObj.optJSONArray("enteredLocIds")
            destWasVisitedBeforeMove = if (oneShotActive && enteredArr != null) {
                (0 until enteredArr.length()).any { enteredArr.optString(it) == classified.targetId }
            } else {
                destLoc?.visited == true
            }
            val travelRes = TieredMapEngine.travelToLocation(storyRepository, campaignId, classified.targetId, activeSkin)
            if (!travelRes.moved) {
                val destName = destLoc?.name ?: travelRes.toName.ifBlank { "there" }
                val blockedText = "You can't reach $destName right now — the way is blocked."
                return TurnResult(
                    narrationText = blockedText,
                    rollCardStats = "",
                    combatTriggered = false,
                    encounterEnemyRole = null,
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
                newLocationId = classified.targetId
                justMoved = newLocationId != locId
                activeConvNpcId = null
                metNpcIdForBeat = null
                if (oneShotActive && enteredArr != null && !destWasVisitedBeforeMove) {
                    val stNow = dao.getState(campaignId) ?: state
                    val flNow = runCatching { JSONObject(stNow.flags) }.getOrDefault(JSONObject())
                    val arrNow = flNow.optJSONArray("enteredLocIds") ?: org.json.JSONArray()
                    arrNow.put(newLocationId)
                    flNow.put("enteredLocIds", arrNow)
                    dao.saveState(stNow.copy(flags = flNow.toString()))
                }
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
                    it.status == "ALIVE" &&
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
            dao.saveState(curSt.copy(flags = curFlags.toString()))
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
        dao.saveState(freshStateForFlags.copy(flags = flagsMutable.toString()))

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
            oneShotActive = oneShotActive,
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
            sheet = sheet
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
            sheetIn = sheet
        )
        // Room 1 plain-sight pointer & helpful "nothing hidden here" next-room guidance
        if (isInvestigatingAction && matchedTriggerRecord == null && revealLine == null) {
            val matchedPoi = pois.firstOrNull { poi ->
                poi.lowercase().split(Regex("[^a-z0-9]+")).any { w -> w.length >= 4 && lowerAction.contains(w) }
            }
            val spot = matchedPoi ?: locName
            val skillLabel = classified.skill ?: "search"
            val nextRoomName = pickNextHelpfulRoomName(
                currentLocId = locId,
                exits = exits,
                locations = locations,
                allClues = dao.getClues(campaignId),
                allNpcs = npcs,
                flagsObj = flagsObj
            )
            if (oneShotActive && oneShotClock?.oneShotId == DebugOneShotId.GILDED_PADDLEWHEEL.name && curLoc?.rosterId == "L1") {
                val ownersOfficeAvailable = exits.any { it.second.equals("Owner's Office", ignoreCase = true) }
                val targetRoom = if (ownersOfficeAvailable) "Owner's Office" else (nextRoomName ?: "Owner's Office")
                outcomeText = "Plain-sight pointer at $spot: nothing hidden in the Pilot House itself, but the ship's deck log and speaking-tube chart point straight down to the $targetRoom (where Cornelius Vane's body was found) and the crew decks below. Narrate this lead clearly without inventing items or NPC dialogue."
            } else {
                val nextHint = if (!nextRoomName.isNullOrBlank()) {
                    " You might check the $nextRoomName next."
                } else ""
                outcomeText = "Search ($skillLabel) at $spot — nothing hidden here.$nextHint Narrate that nothing is hidden here and note the suggested room to try next; do NOT invent items, gold, clues, or NPC dialogue."
            }
        }

        val isExplicitTimePass = Regex("\\b(wait|rest|pass\\s+time|linger|bide\\s+my\\s+time|wait\\s+for|let\\s+time\\s+pass)\\b", RegexOption.IGNORE_CASE)
            .containsMatchIn(actionText)
        val shouldTickOneShotClock = justMoved || actionLooksLikeSearch || isExplicitTimePass
        // Non-OneShot single time advance for non-movement search/wait (movement already advanced time inside TieredMapEngine.travelToLocation)
        if (!oneShotActive && !justMoved && (actionLooksLikeSearch || isExplicitTimePass)) {
            val advReason = if (actionLooksLikeSearch) "search" else "exploration"
            storyRepository.advanceTime(campaignId, advReason)
        }

        val oneShotHook = if (oneShotActive) {
            OneShotEngine.evaluateTurnHooks(
                repo = storyRepository,
                campaignId = campaignId,
                actionText = actionText,
                classified = classified,
                rollSkill = effectiveRollSkill,
                isSuccess = isSuccess,
                didUnlockClueThisTurn = revealedClueEntityId != null,
                sheet = sheet,
                tickClock = shouldTickOneShotClock
            )
        } else OneShotTurnHookResult()

        if (!oneShotHook.outcomeOverride.isNullOrBlank()) {
            outcomeText = oneShotHook.outcomeOverride
        } else if (oneShotHook.outcomeNotes.isNotEmpty()) {
            outcomeText = "$outcomeText ${oneShotHook.outcomeNotes.joinToString(" ")}"
        }
        if (!oneShotHook.revealOverride.isNullOrBlank() && revealLine == null) {
            revealLine = oneShotHook.revealOverride
        }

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
        val transfersThisTurn = triggerTransfers.toMutableList()
        val updatedSheetAfterBeat = beatOutcome.updatedSheet
        if (sheet != null && updatedSheetAfterBeat != null) {
            val prevNames = sheet.inventory.map { it.name.lowercase() }.toSet()
            updatedSheetAfterBeat.inventory
                .filter { it.name.lowercase() !in prevNames }
                .forEach { transfersThisTurn.add("Received ${it.name}") }
            val goldDiff = updatedSheetAfterBeat.gold - sheet.gold
            if (goldDiff > 0) transfersThisTurn.add("Received $goldDiff ${activeSkin.currencyPlural}")
            else if (goldDiff < 0) transfersThisTurn.add("Paid ${-goldDiff} ${activeSkin.currencyPlural}")
        }

        // Safe scene focus: never leak an unacquired ACQUIRE item or secret goal to the 4B narrator
        val safeSceneFocus = when {
            activeCrawl != null -> "Explore ${activeCrawl.siteName}."
            currentBeatMeta?.beatType == ArcBeatType.ACQUIRE && transfersThisTurn.isEmpty() ->
                "At $locName — follow your lead without forcing any unapproved item handoff."
            containsSecretLeak(sceneGoal, npcExposed = false) -> "At $locName."
            else -> sceneGoal
        }

        // 2-turn pacing nudge when an unfound clue is present here and hasn't unlocked yet (disabled in One-Shot mode; bell nudges handle pacing)
        val pacingNudge = if (!oneShotActive && turnsInLoc >= 2 && hasEligible && revealLine == null) {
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
            val stNow = dao.getState(campaignId) ?: state
            val flNow = runCatching { JSONObject(stNow.flags) }.getOrDefault(JSONObject())
            NestedFlagsCodec.setConversationState(flNow, convState.copy(lastConversationSummary = ""))
            dao.saveState(stNow.copy(flags = flNow.toString()))
        }

        // Only include POIs on the narration scene card when the player explicitly looks around
        val isLookingAround = Regex("\\b(look\\s+around|scan\\s+the\\s+room|survey|observe\\s+the\\s+room|what\\s+do\\s+i\\s+see)\\b", RegexOption.IGNORE_CASE)
            .containsMatchIn(actionText)

        // 4. Beat Assembly & Prompts (enrich with found clues, evidence count, current quest step, journal notes, lockout — NEVER unfound clues or solution)
        val beat = buildEnrichedBeat(
            dao = dao,
            state = state,
            campaignId = campaignId,
            oneShotActive = oneShotActive,
            npcs = npcs,
            focusedQuest = focusedQuest,
            actionText = actionText,
            outcomeText = outcomeText,
            locName = locName,
            locDesc = locDesc,
            beatNpcs = beatNpcs,
            revealLine = revealLine,
            worldClockEvent = oneShotHook.worldClockEvent,
            pois = if (isLookingAround) pois else emptyList(),
            safeSceneFocus = safeSceneFocus,
            parentArcSummary = parentArcSummary,
            crawlStatusLine = crawlStatusLine,
            recentWorldFacts = recentWorldFacts,
            mergedRecentExchange = mergedRecentExchange,
            includeLocationScenery = justMoved || mergedRecentExchange.isBlank(),
            transfersThisTurn = transfersThisTurn,
            pacingNudge = pacingNudge,
            activeConvNpcName = activeConvNpcName,
            locationLayoutNotes = if (justMoved || mergedRecentExchange.isBlank() || isLookingAround || actionLooksLikeSearch) locLayoutNotes else "",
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
            oneShotHook = oneShotHook,
            activeSkin = activeSkin,
            roster = roster,
            sheet = sheet,
            beat = beat,
            mergedRecentExchange = mergedRecentExchange,
            visibleCluesAndItems = visibleCluesAndItems,
            locationEventTexts = locationEventTexts,
            activeConvNpcName = activeConvNpcName,
            llmGenerate = llmGenerate
        )
    }

    private suspend fun finalizeNarrationAndResult(
        dao: StoryDao,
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
        oneShotHook: OneShotTurnHookResult,
        activeSkin: CampaignSkin,
        roster: CampaignRoster?,
        sheet: CharacterSheet?,
        beat: Beat,
        mergedRecentExchange: String,
        visibleCluesAndItems: List<String>,
        locationEventTexts: List<String>,
        activeConvNpcName: String?,
        llmGenerate: suspend (systemPrompt: String, userPrompt: String) -> String
    ): TurnResult {
        val lastSeenEventCountForLoc = flagsMutable.optInt("lastSeenEventCount_${locId}", -1)
        val hasNewEventsSinceLastVisit = lastSeenEventCountForLoc >= 0 && locationEventTexts.size > lastSeenEventCountForLoc
        run {
            val stNow = dao.getState(campaignId) ?: state
            val flNow = runCatching { JSONObject(stNow.flags) }.getOrDefault(JSONObject())
            flNow.put("lastSeenEventCount_${locId}", locationEventTexts.size)
            dao.saveState(stNow.copy(flags = flNow.toString()))
        }

        val isRepeatQuietTravel = justMoved &&
            destWasVisitedBeforeMove &&
            !roadCombatTriggered &&
            !hasNewEventsSinceLastVisit &&
            revealLine == null &&
            transfersThisTurn.isEmpty() &&
            beatOutcomeStatusEmpty &&
            oneShotHook.outcomeOverride.isNullOrBlank()

        val fullDebugPrompt: String
        val rawReply: String
        if (isRepeatQuietTravel) {
            val baseTemplate = formatRepeatTravelTemplate(locName, presentNpcs)
            rawReply = if (!oneShotHook.worldClockEvent.isNullOrBlank()) {
                "$baseTemplate\n\n[${oneShotHook.worldClockEvent}]"
            } else {
                baseTemplate
            }
            fullDebugPrompt = "=== TEMPLATE (REPEAT TRAVEL, 0 LLM CALLS) ===\nDestination: $locName (visited=true, newEvents=false)"
        } else {
            val activeCanon = storyRepository.loadActiveCanon(campaignId)
            val canonHint = activeCanon.toCompactDigest(220)
            val sysPrompt = PromptAssembler.buildNarratorSystemPrompt("serious", activeSkin, canonHint)
            val turnPrompt = PromptAssembler.buildNarratorTurnPrompt(beat)
            fullDebugPrompt = "=== SYSTEM PROMPT (NARRATION) ===\n$sysPrompt\n\n=== TURN PROMPT ===\n$turnPrompt"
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
                allClues = dao.getClues(campaignId),
                actionText = actionText,
                outcomeText = outcomeText,
                revealLine = revealLine,
                worldClockEvent = oneShotHook.worldClockEvent,
                recentExchangeSummary = mergedRecentExchange,
                transfersThisTurn = transfersThisTurn,
                visibleCluesAndItems = visibleCluesAndItems,
                llmGenerate = llmGenerate
            )
        }

        val (tagStrippedReply, dmTalkNpc) = NpcConversationEngine.parseAndStripTalkTag(rawReply, presentNpcs)
        val cleanedText = BeatTextCleaner.clean(tagStrippedReply)
        val finalNarrative = if (roster != null) {
            NameSanitizer.sanitize(cleanedText, roster).cleanedText
        } else {
            cleanedText
        }

        val effectiveCombatTriggered = classified.isAttackIntent || roadCombatTriggered || oneShotHook.triggerCombat
        val encounterEnemyRole = when {
            roadCombatTriggered -> roadEncounterEnemy ?: activeSkin.defaultMinionName()
            oneShotHook.triggerCombat && !oneShotHook.combatEnemyRole.isNullOrBlank() -> oneShotHook.combatEnemyRole
            classified.isAttackIntent -> {
                val matchedNpc = presentNpcs.firstOrNull()
                if (matchedNpc != null) {
                    CampaignAliasResolver.resolveEnemyRole(matchedNpc.name) ?: matchedNpc.name
                } else {
                    activeSkin.defaultMinionName()
                }
            }
            else -> null
        }

        val initOut = if (!effectiveCombatTriggered && oneShotHook.oneShotResult == null) {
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
            npcInitiatedDebugPrompt = initOut.debugPrompt
        )
    }

    private data class ClueDiscoveryOutcome(
        val revealLine: String?,
        val revealedClue: TrackedClue?,
        val revealedClueEntityId: String?,
        val triggerTransfers: List<String>,
        val outcomeText: String
    )

    private data class NpcInitOutcome(
        val convNpcName: String?,
        val mode: ChatInteractionMode,
        val approachLine: String?,
        val openingLine: String?,
        val debugPrompt: String
    )

    private suspend fun buildEnrichedBeat(
        dao: StoryDao,
        state: StoryStateEntity,
        campaignId: String,
        oneShotActive: Boolean,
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
        visibleCluesAndItems: List<String>
    ): Beat {
        val latestFlagsForBeat = runCatching { JSONObject((dao.getState(campaignId) ?: state).flags) }.getOrDefault(JSONObject())
        val latestClockForTime = NestedFlagsCodec.getOneShotClock(latestFlagsForBeat)
        val clockTimeText = OneShotEngine.formatClockTimeText(latestClockForTime)
        val allCluesForBeat = dao.getClues(campaignId)
        val foundCluesDistinct = allCluesForBeat
            .filter { it.found }
            .distinctBy { it.route.removePrefix("GROUP:").ifBlank { it.title } }
        val foundClueSummaries = foundCluesDistinct.map { "${it.title} (${it.text.take(80)})" }
        val evidenceProgress = if (oneShotActive && latestClockForTime?.oneShotId == DebugOneShotId.GILDED_PADDLEWHEEL.name) {
            val hardCount = foundCluesDistinct
                .map { it.route.removePrefix("GROUP:").ifBlank { it.rosterId.substringBefore("_") } }
                .toSet()
                .count { it in setOf("C2", "C3", "C4", "C5", "C7") }
            "$hardCount of 3 hard evidence pieces gathered (2 minimum to press charges)"
        } else ""
        val allJournalNotes = NestedFlagsCodec.getAllNpcJournalNotes(latestFlagsForBeat).flatMap { (nId, notesList) ->
            val nName = npcs.firstOrNull { it.id == nId }?.name ?: "Note"
            notesList.map { "$nName: $it" }
        }
        val lockoutNotice = if (NestedFlagsCodec.isAuthorityAccessLocked(latestFlagsForBeat)) {
            "Owner's Office and Purser's Office are locked by Captain Odell — apologize or show him real evidence in the Pilot House to lift the lockout."
        } else ""
        val latestLeadStep = focusedQuest?.let { fq ->
            dao.getStepsForQuest(fq.id).lastOrNull { it.status == "ACTIVE" && it.rosterId.startsWith("LEAD_") }?.text
        }
        val enrichedSceneGoal = latestLeadStep ?: safeSceneFocus
        val allyBellActions = NestedFlagsCodec.getLastBellAllyActions(latestFlagsForBeat)
        if (allyBellActions.isNotEmpty()) {
            val stClear = dao.getState(campaignId) ?: state
            val flClear = runCatching { JSONObject(stClear.flags) }.getOrDefault(JSONObject())
            NestedFlagsCodec.setLastBellAllyActions(flClear, emptyList())
            dao.saveState(stClear.copy(flags = flClear.toString()))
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
            recentWorldFacts = recentWorldFacts,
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
            journalNotes = allJournalNotes,
            lockoutNotice = lockoutNotice,
            allyBellActions = allyBellActions
        )
    }

    private suspend fun handleAllyOrderTurn(
        campaignId: String,
        actionText: String,
        locId: String,
        locName: String,
        routed: RouterInterceptResult,
        oneShotClock: OneShotClockState?,
        sheet: CharacterSheet?
    ): TurnResult {
        val allyId = routed.orderedAllyId.orEmpty()
        val currentTurn = oneShotClock?.turnsElapsed ?: 0
        val currentBell = oneShotClock?.lastBellAnnounced ?: 0
        val orderOutcome = if (routed.isAllyHelp) {
            AllyBriefingEngine.handlePlayerHelpsAlly(
                repo = storyRepository,
                campaignId = campaignId,
                allyId = allyId,
                jobHint = routed.allyJobHint,
                currentLocationId = locId,
                currentBell = currentBell
            )
        } else {
            AllyBriefingEngine.handleAllyOrder(
                repo = storyRepository,
                campaignId = campaignId,
                allyId = allyId,
                jobHint = routed.allyJobHint,
                currentLocationId = locId,
                currentTurn = currentTurn,
                currentBell = currentBell
            )
        }

        var clockEventText: String? = null
        if (orderOutcome.costsTurn) {
            if (oneShotClock != null) {
                val hook = OneShotEngine.evaluateTurnHooks(
                    repo = storyRepository,
                    campaignId = campaignId,
                    actionText = actionText,
                    classified = ClassifiedAction(
                        requiresRoll = false,
                        skill = null,
                        difficulty = Difficulty.MEDIUM,
                        isAttackIntent = false,
                        isMovementIntent = false,
                        targetId = null
                    ),
                    rollSkill = null,
                    isSuccess = orderOutcome.accepted,
                    didUnlockClueThisTurn = false,
                    sheet = sheet,
                    tickClock = true
                )
                clockEventText = hook.worldClockEvent
            } else {
                storyRepository.advanceTime(campaignId, "exploration")
            }
        }

        val narration = if (!clockEventText.isNullOrBlank()) {
            "${orderOutcome.message}\n\n[$clockEventText]"
        } else {
            orderOutcome.message
        }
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

        // 3. Reachable room with an NPC who still has unrevealed gated facts
        val npcWithFacts = allNpcs.firstOrNull { n ->
            val nLoc = n.lastSeenLocationId.ifBlank { n.homeLocationId }
            val revealed = NestedFlagsCodec.getNpcRevealedFacts(flagsObj, n.id)
            val gated = NestedFlagsCodec.getNpcGatedFacts(flagsObj, n.id)
            nLoc in reachableIds && gated.any { it.revealCondition != null && it.id !in revealed }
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
        dao: StoryDao,
        state: StoryStateEntity,
        campaignId: String,
        locId: String,
        locName: String,
        pois: List<String>,
        lowerAction: String,
        turnsInLoc: Int,
        turnsSinceReveal: Int,
        oneShotActive: Boolean,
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
                if (oneShotActive || matchedTriggerRecord.route.startsWith("GROUP:", ignoreCase = true)) {
                    val code = matchedTriggerRecord.route.removePrefix("GROUP:").ifBlank { matchedTriggerRecord.id }
                    val unlocked = NpcConversationEngine.unlockClueGroupOrId(storyRepository, campaignId, code, sheet, locName)
                        ?: matchedTriggerRecord.copy(status = "FOUND", foundDay = state.day)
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
                    revealLine = "Found at $foundSpot$nearMissCostNote: ${unlocked.title} — ${unlocked.text}"
                    if (isNearMiss) {
                        outcomeText = "Near miss on ${effectiveRollSkill ?: "search"} check ($rollStats) — you still uncover the lead at a cost$nearMissCostNote."
                    }
                } else {
                    val updatedRec = matchedTriggerRecord.copy(status = "FOUND", foundDay = state.day)
                    dao.saveClue(updatedRec)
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
                    revealLine = "Found at $foundSpot$nearMissCostNote: ${updatedRec.title} — ${updatedRec.text}"
                    if (isNearMiss) {
                        outcomeText = "Near miss on ${effectiveRollSkill ?: "search"} check ($rollStats) — you still uncover the lead at a cost$nearMissCostNote."
                    }
                }
            } else {
                if (oneShotActive) {
                    val stFail = dao.getState(campaignId) ?: state
                    val flFail = runCatching { JSONObject(stFail.flags) }.getOrDefault(JSONObject())
                    val key = "failedSearch_${matchedTriggerRecord.id}"
                    flFail.put(key, flFail.optInt(key, 0) + 1)
                    dao.saveState(stFail.copy(flags = flFail.toString()))
                }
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
                        "Try checking the ${exits.first().second} or questioning someone aboard for another angle."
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
            dao.saveState(freshSt.copy(flags = flMut.toString()))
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
                    dao.saveClue(matchingEntity.copy(status = "FOUND", foundDay = state.day))
                    revealedClueEntityId = matchingEntity.id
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
                dao.saveState(latestState.copy(flags = latestFlags.toString()))
                val foundSpot = pois.firstOrNull() ?: locName
                revealLine = "Found at $foundSpot: ${clueEval.eligibleClue.clueText}"
            }
        }
        return ClueDiscoveryOutcome(revealLine, revealedClue, revealedClueEntityId, triggerTransfers, outcomeText)
    }

    private suspend fun tryResolveNpcInitiation(
        dao: StoryDao,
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
                dao.saveState(freshStForTalk.copy(flags = freshFlForTalk.toString()))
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
        llmGenerate: suspend (systemPrompt: String, userPrompt: String) -> String
    ): String {
        val allowedLower = buildString {
            append(locName).append(' ')
            append(locDesc).append(' ')
            append(locLayoutNotes).append(' ')
            presentNpcs.forEach { append(it.name).append(' ').append(it.role).append(' ') }
            append(actionText).append(' ')
            append(outcomeText).append(' ')
            append(revealLine.orEmpty()).append(' ')
            append(worldClockEvent.orEmpty()).append(' ')
            append(recentExchangeSummary).append(' ')
            transfersThisTurn.forEach { append(it).append(' ') }
            visibleCluesAndItems.forEach { append(it).append(' ') }
        }.lowercase()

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
            return forbiddenTerms.filter { term ->
                Regex("\\b${Regex.escape(term.lowercase())}\\b").containsMatchIn(lower)
            }.distinct()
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
        oneShotActive: Boolean,
        oneShotId: String,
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
            for (npc in npcsHere) {
                val parts = listOf(npc.name.lowercase()) + npc.name.lowercase().split(" ").filter { it.length >= 3 }
                for (p in parts) {
                    val esc = Regex.escape(p)
                    val switchPattern = Regex("\\b(walk|go|head|move|turn|sit|approach|step|talk|speak)\\s+(over\\s+to|up\\s+to|back\\s+to|back\\s+towards|towards|to|beside|next\\s+to|by|with)\\s+(?:[a-z]+\\s+){0,3}$esc\\b")
                    if (switchPattern.containsMatchIn(lowerAction)) return npc
                }
            }
            return null
        }

        val activeConvNpc = convState.activeNpcId
            ?.takeIf { convState.mode == ChatInteractionMode.CONVERSATION }
            ?.let { id -> presentNpcs.firstOrNull { it.id == id } }

        // In Batch 1 One-Shots (#2-#5), climax actions resolve in narration mode (#1 formal/informal split is handled by PlayerInputRouter)
        if (oneShotActive && oneShotId != DebugOneShotId.GILDED_PADDLEWHEEL.name && OneShotEngine.isAccusationAction(actionText)) {
            if (activeConvNpc != null) {
                NpcConversationEngine.exitConversation(storyRepository, campaignId, llmSummarize)
            }
            return null
        }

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
            val startNpc = when {
                forceConversationNpc != null -> forceConversationNpc
                else -> NpcConversationEngine.detectPlayerStartConversation(actionText, presentNpcs, npcSpokeLastTurn)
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
            }
        }

        if (activeConvNpc != null && (classified.isMovementIntent || classified.isAttackIntent)) {
            NpcConversationEngine.exitConversation(storyRepository, campaignId, llmSummarize)
        }
        return null
    }
}
