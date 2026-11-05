package com.dmgallery.campfire.dnd

import com.dmgallery.campfire.*
import org.json.JSONObject
import kotlin.math.abs

data class TurnResult(
    val narrationText: String,
    val options: List<StructuredAppOption>,
    val rollCardStats: String,
    val combatTriggered: Boolean,
    val encounterEnemyRole: String?,
    val revealedClue: TrackedClue?
)

class TurnEngine(
    val storyRepository: StoryRepository,
    private val clueDirector: ClueDirector = ClueDirector(),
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
        selectedOption: StructuredAppOption? = null,
        skin: CampaignSkin? = null,
        isPlayProfile: Boolean = true,
        roster: CampaignRoster? = null,
        sheet: CharacterSheet? = null,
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

        val locId = curLoc?.id ?: if (locations.isNotEmpty()) locations.first().id else "P1"
        val locName = curLoc?.name ?: "Current Area"
        val locDesc = curLoc?.region?.ifBlank { "You are at $locName." } ?: "You are at $locName."

        val connectedEdges = edges.filter { it.fromId == locId || it.toId == locId }
        val connectedLocIds = connectedEdges.map { if (it.fromId == locId) it.toId else it.fromId }
        val exits = connectedLocIds.mapNotNull { id -> locMap[id]?.let { id to it.name } }

        val presentNpcs = npcs.filter {
            it.status == "ALIVE" &&
            (it.lastSeenLocationId == locId || (it.lastSeenLocationId.isBlank() && it.homeLocationId == locId))
        }
        val presentNpcPairs = presentNpcs.map { it.id to it.name }
        val presentNpcNames = presentNpcs.map { it.name }

        // Stable voice archetype per NPC ID
        val voiceTypes = VoiceArchetype.values()
        val beatNpcs = presentNpcs.map { npc ->
            val va = voiceTypes[abs(npc.id.hashCode()) % voiceTypes.size]
            BeatNpc(
                id = npc.id,
                name = npc.name,
                voiceArchetype = va,
                sampleLine = va.getRotatedSampleLine(state.day),
                attitudeWord = NoteFormat.attitudeLabel(npc.attitude)
            )
        }

        val activeQuest = dao.getQuests(campaignId).firstOrNull { it.status == "ACTIVE" }
        val activeSteps = if (activeQuest != null) dao.getStepsForQuest(activeQuest.id) else emptyList()
        val currentStep = activeSteps.firstOrNull { it.status == "ACTIVE" || it.status == "PENDING" }
        val sceneGoal = currentStep?.text ?: "Investigate the surroundings."

        val rawPois = curLoc?.pointsOfInterest.orEmpty()
        val pois = ClueTracker.extractPointsOfInterest("Points of interest: $rawPois")

        // 1. Action Classification & Mechanical Outcome
        val classified = if (selectedOption != null) {
            when (val act = selectedOption.action) {
                is AppOptionAction.SkillCheck -> ClassifiedAction(true, act.skill, act.difficulty, false, false, null)
                is AppOptionAction.Examine -> ClassifiedAction(true, "Investigation", Difficulty.MEDIUM, false, false, null)
                is AppOptionAction.Talk -> ClassifiedAction(false, "Persuasion", Difficulty.EASY, false, false, act.npcId)
                is AppOptionAction.Move -> ClassifiedAction(false, null, Difficulty.EASY, false, true, act.targetLocationId)
                is AppOptionAction.SafeAction -> ClassifiedAction(false, null, Difficulty.EASY, false, false, null)
            }
        } else {
            actionClassifier.classify(playerInput, exits, presentNpcPairs, pois)
        }

        val actionText = selectedOption?.text ?: playerInput

        var outcomeText = "Action attempted."
        var rollStats = ""
        var isSuccess = false

        if (classified.requiresRoll && classified.skill != null) {
            val res = RollEngine.modifierFor(sheet, classified.skill)
            val rollRes = RollEngine.roll(res, classified.difficulty)
            isSuccess = rollRes.success
            rollStats = RollEngine.resultMessage(rollRes)
            outcomeText = if (rollRes.success) "Succeeded on ${classified.skill} check (${rollRes.outcomeTier.name})." else "Failed on ${classified.skill} check (${rollRes.outcomeTier.name})."
        } else if (classified.isMovementIntent && classified.targetId != null) {
            val destLoc = locMap[classified.targetId]
            dao.saveState(state.copy(currentLocationId = classified.targetId))
            outcomeText = "Moved to ${destLoc?.name ?: "new location"}."
        } else {
            outcomeText = "Completed action."
        }

        // 2. Real Clue Pacing
        val clueEntities = dao.getClues(campaignId)
        val trackedClues = clueEntities.map {
            TrackedClue(
                title = it.title,
                text = it.text,
                location = it.locationId,
                route = it.route,
                pointsTo = it.pointsTo,
                found = it.found
            )
        }

        val hasEligible = trackedClues.any { !it.found && clueDirector.matchesLocationOrPresentExact(it.location, locId, locName, presentNpcs.map { n -> n.id }, presentNpcNames) }

        val turnsInLoc = runCatching { JSONObject(state.flags).optInt("turnsIn_${locId}", 1) }.getOrDefault(1)
        val turnsSinceReveal = state.clockValue

        val clueEval = clueDirector.evaluateClueReveal(
            clues = trackedClues,
            currentLocationId = locId,
            currentLocationName = locName,
            presentNpcIds = presentNpcs.map { it.id },
            presentNpcNames = presentNpcNames,
            visitedLocationTurnCount = turnsInLoc,
            turnsSinceLastReveal = turnsSinceReveal,
            isSearchOrTalkSuccess = isSuccess
        )

        var revealLine: String? = null
        var revealedClue: TrackedClue? = null
        if (clueEval.eligibleClue != null) {
            revealedClue = clueEval.eligibleClue
            val matchingEntity = clueEntities.firstOrNull { it.title == clueEval.eligibleClue.title }
            if (matchingEntity != null) {
                dao.saveClue(matchingEntity.copy(found = true))
            }
            revealLine = clueEval.eligibleClue.clueText
        }

        // 3. Options Generation
        val newOptions = AppOptionGenerator.generateOptions(
            currentLocationExits = exits,
            unexaminedPois = pois,
            presentNpcs = presentNpcPairs,
            currentQuestStepGoal = sceneGoal,
            hasEligibleClueHere = hasEligible
        )

        // 4. Beat Assembly & Prompts
        val beat = BeatDirector.assembleBeat(
            playerAction = actionText,
            outcome = outcomeText,
            locationName = locName,
            locationDescription = locDesc,
            presentNpcs = beatNpcs,
            revealText = revealLine,
            worldClockEvent = null,
            exits = exits.map { it.second },
            pois = pois,
            sceneGoal = sceneGoal
        )

        val sysPrompt = PromptAssembler.buildNarratorSystemPrompt("serious", activeSkin)
        val turnPrompt = PromptAssembler.buildNarratorTurnPrompt(beat, newOptions)

        val rawReply = llmGenerate(sysPrompt, turnPrompt)

        // 5. Clean Narration & Name Sanitization
        val cleanedText = BeatTextCleaner.clean(rawReply)
        val finalNarrative = if (roster != null) {
            NameSanitizer.sanitize(cleanedText, roster).cleanedText
        } else {
            cleanedText
        }

        // 6. Encounter Enemy Role
        val encounterEnemyRole = if (classified.isAttackIntent) {
            val matchedNpc = presentNpcs.firstOrNull()
            if (matchedNpc != null) {
                CampaignAliasResolver.resolveEnemyRole(matchedNpc.name) ?: matchedNpc.name
            } else {
                activeSkin.defaultMinionName()
            }
        } else null

        return TurnResult(
            narrationText = finalNarrative,
            options = newOptions,
            rollCardStats = rollStats,
            combatTriggered = classified.isAttackIntent,
            encounterEnemyRole = encounterEnemyRole,
            revealedClue = revealedClue
        )
    }
}
