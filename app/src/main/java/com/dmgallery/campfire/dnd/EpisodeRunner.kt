package com.dmgallery.campfire

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.random.Random

sealed class EpisodeEvent(val triggerKind: EpisodeTriggerKind) {
    data class PlayerAction(
        val actionTag: String,
        val targetSlot: String = "",
        val rawText: String = "",
        val matchedRuleId: String = ""
    ) : EpisodeEvent(EpisodeTriggerKind.ON_PLAYER_ACTION)

    data class TimeAdvanced(
        val result: TimeAdvanceResult
    ) : EpisodeEvent(EpisodeTriggerKind.ON_TIME_ADVANCE)

    data class ClueFound(
        val clueId: String
    ) : EpisodeEvent(EpisodeTriggerKind.ON_CLUE_FOUND)

    data class RollResolved(
        val rollKey: String,
        val skill: String = "",
        val dc: Int = 0,
        val passed: Boolean = true
    ) : EpisodeEvent(EpisodeTriggerKind.ON_ROLL_RESOLVED)

    data class LocationEntered(
        val locationId: String
    ) : EpisodeEvent(EpisodeTriggerKind.ON_LOCATION_ENTERED)

    data class NpcStateChanged(
        val npcId: String,
        val newState: String
    ) : EpisodeEvent(EpisodeTriggerKind.ON_NPC_STATE_CHANGED)

    data class CombatEnded(
        val victory: Boolean,
        val fled: Boolean = false,
        val defeatedEnemyIds: List<String> = emptyList()
    ) : EpisodeEvent(EpisodeTriggerKind.ON_COMBAT_ENDED)
}

data class EpisodeDispatchResult(
    val firedRuleIds: List<String> = emptyList(),
    val messages: List<String> = emptyList(),
    val episodeEnded: Boolean = false,
    val resolvedOutcome: OutcomeTier? = null,
    val spawnedEnemyRole: String? = null,
    val spawnedEnemyCount: Int = 0,
    val updatedSheet: CharacterSheet? = null,
    val cascadePasses: Int = 0
)

/**
 * Pending world mutation collected while holding the per-campaign Mutex, executed
 * cleanly after the lock is released so [NestedArcEngine.applyWorldMutation] never races
 * on [StoryStateEntity.flags].
 */
internal data class QueuedWorldMutation(
    val questId: String,
    val spec: WorldMutationSpec
)

/**
 * Coroutine-scoped re-entry marker active while [EpisodeRunner] holds the per-campaign state lock.
 * Allows [StoryRepository.markClueFound] to avoid re-acquiring the non-reentrant Mutex and instead
 * enqueue follow-up [EpisodeEvent]s to run cleanly after the lock releases.
 */
internal class EpisodeDispatchContext(
    val campaignId: String,
    val queuedEvents: MutableList<EpisodeEvent>,
    var needsMirrorSync: Boolean = false
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<EpisodeDispatchContext>
}

object EpisodeRunner {

    const val MAX_CASCADE_DEPTH = 4
    const val MAX_QUEUED_EVENTS = 8

    /** True when the current coroutine already holds [EpisodeRunner]'s state lock for [campaignId]. */
    internal suspend fun isInDispatchFor(campaignId: String): Boolean {
        val ctx = currentCoroutineContext()[EpisodeDispatchContext]
        return ctx != null && ctx.campaignId == campaignId
    }

    /**
     * If the current coroutine is inside an active [EpisodeRunner] locked section for [campaignId],
     * queues [event] to be dispatched after the lock releases and returns `true`.
     */
    internal suspend fun enqueueEventIfInDispatch(
        campaignId: String,
        event: EpisodeEvent,
        markMirrorDirty: Boolean = false
    ): Boolean {
        val ctx = currentCoroutineContext()[EpisodeDispatchContext] ?: return false
        if (ctx.campaignId != campaignId) return false
        ctx.queuedEvents.add(event)
        if (markMirrorDirty) ctx.needsMirrorSync = true
        return true
    }

    /**
     * Returns true iff an active, non-completed episode is running in [EpisodeIsolationMode.CLOSED_CIRCLE].
     * Engines check ONLY this setting — never skeletonId, episodeId, or fixture names.
     */
    fun isClosedCircleActive(flagsObj: JSONObject): Boolean {
        val ep = NestedFlagsCodec.getActiveEpisode(flagsObj) ?: return false
        return !ep.completed && ep.isolationMode == EpisodeIsolationMode.CLOSED_CIRCLE
    }

    /**
     * True when the campaign's active episode uses CLOSED_CIRCLE isolation.
     * After completion, open-world campaigns with faction seasons regain overland travel;
     * standalone closed-circle one-shots remain local.
     */
    fun isClosedCircleCampaign(flagsObj: JSONObject): Boolean {
        val ep = NestedFlagsCodec.getActiveEpisode(flagsObj) ?: return false
        if (ep.isolationMode != EpisodeIsolationMode.CLOSED_CIRCLE) return false
        if (!ep.completed) return true
        return NestedFlagsCodec.getFactionSeasons(flagsObj).isEmpty()
    }

    /** True when [locationId] is a bound location slot of the active, non-completed episode. */
    fun isActiveEpisodeLocation(flagsObj: JSONObject, locationId: String): Boolean {
        if (locationId.isBlank()) return false
        val ep = NestedFlagsCodec.getActiveEpisode(flagsObj) ?: return false
        return !ep.completed && ep.locationBindings.values.any { it == locationId }
    }

    /**
     * Returns true iff [runtime] is active, non-completed, and has at least one compiled
     * `ON_PLAYER_ACTION` rule with `triggerFilter == "ACCUSE"`.
     */
    fun hasAccuseRule(runtime: EpisodeRuntimeState?): Boolean =
        runtime != null && !runtime.completed &&
            runtime.compiledRules.any {
                it.trigger == EpisodeTriggerKind.ON_PLAYER_ACTION &&
                    it.triggerFilter.equals("ACCUSE", ignoreCase = true)
            }

    data class MatchedKeywordAction(
        val rule: Rule,
        val resolvedTargetSlot: String
    )

    /**
     * Read-only lookup for deterministic `Rule.actionKeywords` matching against typed player chat.
     * Requires:
     * 1. Whole-word/phrase keyword match with local negation/question guard ([matchesActionKeywords]).
     * 2. Not already spent (`once` guard).
     * 3. Every NPC referenced in `rule.conditions` is physically in the player's current location.
     * 4. If `rule.targetSlot` is non-blank, that target slot is present in [presentNpcs] (or bound).
     * 5. `rule.conditions` currently evaluates to `true` against the production [WorldConditionContext].
     */
    suspend fun findMatchingKeywordRule(
        repo: StoryRepository,
        campaignId: String,
        rawText: String,
        presentNpcs: List<NpcEntity>,
        sheet: CharacterSheet? = null
    ): MatchedKeywordAction? {
        if (rawText.isBlank()) return null
        val state = repo.getState(campaignId) ?: return null
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrNull() ?: JSONObject()
        val runtime = NestedFlagsCodec.getActiveEpisode(flagsObj) ?: return null
        if (runtime.completed) return null

        val candidates = runtime.compiledRules.filter { rule ->
            rule.trigger == EpisodeTriggerKind.ON_PLAYER_ACTION &&
                rule.actionKeywords.isNotEmpty() &&
                !(rule.once && rule.ruleId in runtime.firedRuleIds) &&
                matchesActionKeywords(rule.actionKeywords, rawText)
        }
        if (candidates.isEmpty()) return null

        val ctx = buildConditionContext(repo, campaignId, state, flagsObj, runtime, sheet)
        val presentIds = presentNpcs.map { it.id }.toSet()

        for (rule in candidates) {
            // Require any NPC referenced in rule conditions to be in the player's current room
            val condNpcSlots = referencedNpcSlots(rule.conditions)
            val allCondNpcsHere = condNpcSlots.all { slot ->
                val npcLoc = ctx.npcLocations[slot].orEmpty()
                npcLoc.isNotBlank() && npcLoc.equals(ctx.currentLocationId, ignoreCase = true)
            }
            if (!allCondNpcsHere) continue

            // If rule targets a specific cast slot, require that NPC to be present in the current room
            val resolvedTarget = if (rule.targetSlot.isNotBlank()) {
                val boundNpcId = runtime.castBindings[rule.targetSlot]
                if (boundNpcId != null && boundNpcId !in presentIds) continue
                rule.targetSlot
            } else ""

            if (WorldClockEngine.evaluateExpr(rule.conditions, ctx)) {
                return MatchedKeywordAction(rule = rule, resolvedTargetSlot = resolvedTarget)
            }
        }
        return null
    }

    private fun referencedNpcSlots(expr: ConditionExpr): Set<String> = when (expr) {
        is ConditionExpr.Leaf -> {
            val s = expr.spec
            when (s.kind) {
                WorldConditionKind.NPC_ATTITUDE_AT_LEAST,
                WorldConditionKind.NPC_ATTITUDE_AT_MOST,
                WorldConditionKind.NPC_STATE_IS,
                WorldConditionKind.NPC_AT_LOCATION ->
                    s.target.trim().takeIf { it.isNotBlank() }?.let { setOf(it) } ?: emptySet()
                else -> emptySet()
            }
        }
        is ConditionExpr.AllOf -> expr.children.flatMap { referencedNpcSlots(it) }.toSet()
        is ConditionExpr.AnyOf -> expr.children.flatMap { referencedNpcSlots(it) }.toSet()
    }

    data class LocationLockCheck(
        val ruleId: String,
        val rollKey: String,
        val skill: String,
        val dc: Int,
        val locationName: String
    )

    private fun extractRollPassedTarget(expr: ConditionExpr): String = when (expr) {
        is ConditionExpr.Leaf -> {
            if (expr.spec.kind == WorldConditionKind.ROLL_PASSED) expr.spec.target.trim() else ""
        }
        is ConditionExpr.AllOf -> expr.children.firstNotNullOfOrNull { extractRollPassedTarget(it).takeIf { t -> t.isNotBlank() } }.orEmpty()
        is ConditionExpr.AnyOf -> expr.children.firstNotNullOfOrNull { extractRollPassedTarget(it).takeIf { t -> t.isNotBlank() } }.orEmpty()
    }

    /**
     * Finds the active episode's roll rule whose UNLOCK_LOCATION effect targets [targetLocationEntityId]
     * and returns the check details for a locked door interaction. Purely data-driven.
     */
    suspend fun findLocationUnlockCheck(
        repo: StoryRepository,
        campaignId: String,
        targetLocationEntityId: String
    ): LocationLockCheck? {
        val state = repo.getState(campaignId) ?: return null
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val runtime = NestedFlagsCodec.getActiveEpisode(flagsObj) ?: return null
        if (runtime.completed) return null
        val targetSlot = runtime.locationBindings.entries.firstOrNull { it.value == targetLocationEntityId }?.key
            ?: return null
        val locName = repo.getLocations(campaignId)
            .firstOrNull { it.id == targetLocationEntityId }?.name?.takeIf { it.isNotBlank() }
            ?: prettifySlotName(targetSlot)
        for (rule in runtime.compiledRules) {
            if (rule.trigger != EpisodeTriggerKind.ON_ROLL_RESOLVED) continue
            if (rule.once && rule.ruleId in runtime.firedRuleIds) continue
            val unlocks = rule.effects.any { eff ->
                eff.kind == WorldEffectKind.UNLOCK_LOCATION && (
                    eff.target.equals(targetSlot, ignoreCase = true) ||
                        runtime.locationBindings[eff.target] == targetLocationEntityId ||
                        eff.target.equals(targetLocationEntityId, ignoreCase = true)
                    )
            }
            if (!unlocks) continue
            val rollKey = extractRollPassedTarget(rule.conditions).ifBlank { rule.triggerFilter }
            if (rollKey.isBlank()) continue
            return LocationLockCheck(
                ruleId = rule.ruleId,
                rollKey = rollKey,
                skill = rule.rollSkill.ifBlank { "Sleight of Hand" },
                dc = rule.rollDc.takeIf { it > 0 } ?: 12,
                locationName = locName
            )
        }
        return null
    }

    /**
     * Matches a typed player action (e.g. "pick the lock") against an active episode's
     * keyword-tagged roll rule that unlocks a locked adjacent location.
     */
    suspend fun findMatchingLocationLockAction(
        repo: StoryRepository,
        campaignId: String,
        rawText: String,
        currentLocationId: String,
        sheet: CharacterSheet? = null
    ): LocationLockCheck? {
        if (rawText.isBlank()) return null
        val state = repo.getState(campaignId) ?: return null
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val runtime = NestedFlagsCodec.getActiveEpisode(flagsObj) ?: return null
        if (runtime.completed) return null
        val edges = repo.getEdges(campaignId)
        val lockedNeighborEdges = edges.filter {
            !it.hidden && it.locked && (it.fromId == currentLocationId || it.toId == currentLocationId)
        }
        if (lockedNeighborEdges.isEmpty()) return null
        val locations = repo.getLocations(campaignId)
        for (rule in runtime.compiledRules) {
            if (rule.trigger != EpisodeTriggerKind.ON_ROLL_RESOLVED) continue
            if (rule.actionKeywords.isEmpty()) continue
            if (rule.once && rule.ruleId in runtime.firedRuleIds) continue
            if (!matchesActionKeywords(rule.actionKeywords, rawText)) continue
            val unlockSlot = rule.effects.firstOrNull { it.kind == WorldEffectKind.UNLOCK_LOCATION }?.target
                ?.trim().orEmpty()
            if (unlockSlot.isBlank()) continue
            val targetLocId = runtime.locationBindings[unlockSlot]
                ?: locations.firstOrNull {
                    it.rosterId.equals(unlockSlot, ignoreCase = true) || it.name.equals(unlockSlot, ignoreCase = true)
                }?.id
                ?: continue
            val hasLockedEdge = lockedNeighborEdges.any {
                (it.fromId == currentLocationId && it.toId == targetLocId) ||
                    (it.toId == currentLocationId && it.fromId == targetLocId)
            }
            if (!hasLockedEdge) continue
            val rollKey = extractRollPassedTarget(rule.conditions).ifBlank { rule.triggerFilter }
            if (rollKey.isBlank()) continue
            val locName = locations.firstOrNull { it.id == targetLocId }?.name ?: prettifySlotName(unlockSlot)
            return LocationLockCheck(
                ruleId = rule.ruleId,
                rollKey = rollKey,
                skill = rule.rollSkill.ifBlank { "Sleight of Hand" },
                dc = rule.rollDc.takeIf { it > 0 } ?: 12,
                locationName = locName
            )
        }
        return null
    }

    /**
     * Human-readable summary for a fired keyword rule, resolving item and location slot names.
     */
    fun summarizeKeywordRuleEffects(rule: Rule, runtime: EpisodeRuntimeState? = null): String {
        val kinds = rule.effects.map { it.kind }.toSet()
        val itemNames = rule.effects.filter { it.kind == WorldEffectKind.GIVE_ITEM }
            .map { runtime?.itemBindings?.get(it.target) ?: prettifySlotName(it.target) }
            .filter { it.isNotBlank() }
        val locNames = rule.effects.filter { it.kind == WorldEffectKind.UNLOCK_LOCATION }
            .map { prettifySlotName(it.target) }
            .filter { it.isNotBlank() }
        return when {
            WorldEffectKind.UNLOCK_LOCATION in kinds && WorldEffectKind.GIVE_ITEM in kinds -> {
                val itemPart = itemNames.joinToString().ifBlank { "what you asked for" }
                val locPart = locNames.joinToString().ifBlank { "way forward" }
                "You receive the $itemPart and unlock the $locPart."
            }
            WorldEffectKind.UNLOCK_LOCATION in kinds ->
                "You unlock the ${locNames.joinToString().ifBlank { "way forward" }}."
            WorldEffectKind.GIVE_ITEM in kinds ->
                "You receive the ${itemNames.joinToString().ifBlank { "item" }}."
            WorldEffectKind.END_EPISODE in kinds ->
                "Your decisive action brings the matter to a close."
            else ->
                "You carry out the action decisively."
        }
    }

    /**
     * Source-of-truth mapping from [EpisodeRuntimeState.npcStates] to [NpcEntity.status].
     * [EpisodeRuntimeState.npcStates] remains the canonical source of truth for episode rules;
     * [NpcEntity.status] mirrors it for core engine queries (`ALIVE`, `DEAD`, `MISSING`, `DETAINED`):
     * - DEAD -> DEAD
     * - FLED -> MISSING
     * - ARRESTED -> DETAINED
     * - everything else (ALIVE, BOUND, RESCUED, HOSTILE, etc.) -> ALIVE
     */
    fun mapNpcStateToEntityStatus(npcState: String): String = when (npcState.trim().uppercase()) {
        "DEAD" -> "DEAD"
        "FLED" -> "MISSING"
        "ARRESTED" -> "DETAINED"
        else -> "ALIVE"
    }

    /**
     * Derives an optional plain-language scene mood line from active episode flags
     * (never exposing numeric counters or hidden attributes).
     */
    fun sceneMoodLine(runtime: EpisodeRuntimeState?): String {
        if (runtime == null || runtime.completed) return ""
        if (runtime.episodeFlags["room_tense"].equals("true", ignoreCase = true)) {
            return "The room feels tense and on edge; voices drop whenever you draw near."
        }
        return ""
    }

    data class EpisodeStartRequestOutcome(
        val startedRuntime: EpisodeRuntimeState? = null,
        val awaitingConfirmation: Boolean = false,
        val confirmationPrompt: String = ""
    )

    /**
     * Stages a 1-line player confirmation when [skeleton] uses [EpisodeIsolationMode.CLOSED_CIRCLE]
     * (never auto-starting a closed circle on arrival), or starts immediately for [EpisodeIsolationMode.OPEN_WORLD].
     */
    suspend fun requestEpisodeStartOrConfirm(
        repo: StoryRepository,
        campaignId: String,
        skeleton: EpisodeSkeleton,
        filledTexts: Map<String, String> = emptyMap(),
        prebound: PreboundSlots = PreboundSlots.EMPTY,
        seasonId: String = "",
        locationId: String = "",
        promptOverride: String = ""
    ): EpisodeStartRequestOutcome {
        if (skeleton.isolationMode == EpisodeIsolationMode.CLOSED_CIRCLE) {
            val dao = repo
            val firstSlot = skeleton.locationSlots.firstOrNull()?.slotId.orEmpty()
            val boundLocId = locationId.ifBlank { prebound.locations[firstSlot].orEmpty() }
            val placeName = if (boundLocId.isNotBlank()) {
                dao.getLocations(campaignId).firstOrNull { it.id == boundLocId }?.name.orEmpty()
            } else {
                filledTexts["loc_name_$firstSlot"].orEmpty()
            }
            val prompt = promptOverride.trim().ifBlank {
                val targetPhrase = if (placeName.isNotBlank()) "step inside $placeName and see this through" else "step inside and see this through"
                "Commit to $targetPhrase? Once you begin, you won't be able to leave until the matter is settled. (yes / no)"
            }
            val pending = PendingEpisodeStart(
                skeletonId = skeleton.skeletonId,
                promptText = prompt,
                seasonId = seasonId,
                questId = prebound.existingQuestId,
                locationId = boundLocId,
                prebound = prebound,
                filledTexts = filledTexts
            )
            repo.updateStateFlags(campaignId, createIfMissing = true) { st, fl ->
                NestedFlagsCodec.setPendingEpisodeStart(fl, pending)
                st
            }
            return EpisodeStartRequestOutcome(
                startedRuntime = null,
                awaitingConfirmation = true,
                confirmationPrompt = prompt
            )
        }
        val started = startEpisode(
            repo = repo,
            campaignId = campaignId,
            skeleton = skeleton,
            filledTexts = filledTexts,
            prebound = prebound
        )
        return EpisodeStartRequestOutcome(startedRuntime = started, awaitingConfirmation = false)
    }

    /**
     * Starts an [EpisodeSkeleton] on [campaignId], validating all references, rejecting unsupported
     * ITEM-gated facts, preserving any prebound open-world entities in [prebound], materializing
     * unbound entities with episode-scoped IDs and unique names (never writing [CastSlot.hiddenAttributes]
     * to any LLM-visible field), and seeding clock/counters/runtime atomically inside [StoryRepository.updateStateFlags].
     */
    suspend fun startEpisode(
        repo: StoryRepository,
        campaignId: String,
        skeleton: EpisodeSkeleton,
        filledTexts: Map<String, String> = emptyMap(),
        seed: Long = campaignId.hashCode().toLong(),
        validateSolvability: Boolean = false,
        prebound: PreboundSlots = PreboundSlots.EMPTY
    ): EpisodeRuntimeState {
        // 1. Fail-fast reference & gate checks
        val refErrors = checkSkeletonReferences(skeleton)
        require(refErrors.isEmpty()) {
            "Skeleton '${skeleton.skeletonId}' failed reference check:\n${refErrors.joinToString("\n")}"
        }
        val itemGated = skeleton.knowledgeFacts.firstOrNull { it.gate.kind == GateKind.ITEM }
        require(itemGated == null) {
            "KnowledgeFact '${itemGated!!.factId}' uses ITEM gate, which is not yet supported by FactRevealCondition."
        }

        val dao = repo
        return repo.runAtomicTransaction(campaignId) {
        val existingState = dao.getState(campaignId) ?: StoryStateEntity(campaignId = campaignId, schemaVersion = 2)
        val clockModule = skeleton.modules.filterIsInstance<MechanicModuleSpec.ClockPhase>().firstOrNull()
        val effectiveStartMinute = clockModule?.startMinuteOfDay ?: existingState.minuteOfDay
        val startAbs = WorldClockEngine.absoluteMinute(existingState.day, effectiveStartMinute)

        val compiled = EpisodeModuleCompiler.compile(skeleton, startAbs)
        require(compiled.referenceErrors.isEmpty()) {
            "Compiled skeleton '${skeleton.skeletonId}' failed reference check:\n${compiled.referenceErrors.joinToString("\n")}"
        }

        // Sanitize filledTexts against gate/leak rules (any leaking SPOKEN/bio entry reverts to defaultFallback)
        val (safeFilledTexts, _) = EpisodeSkeletonValidator.sanitizeFilledTexts(skeleton, filledTexts)
        val resolvedTexts = LinkedHashMap<String, String>()
        for (tf in skeleton.allTextFields()) {
            val raw = safeFilledTexts[tf.id]?.trim().takeIf { !it.isNullOrBlank() } ?: tf.defaultFallback
            resolvedTexts[tf.id] = EpisodeSkeletonValidator.trimToMaxLength(raw, tf.maxLength)
        }

        if (validateSolvability) {
            val validation = EpisodeSkeletonValidator.validate(skeleton, resolvedTexts)
            require(validation.valid) {
                "Skeleton '${skeleton.skeletonId}' failed validation:\n${validation.errors.joinToString("\n")}"
            }
        }

        val epId = "ep_${skeleton.skeletonId}_${UUID.randomUUID().toString().take(8)}"
        val locBindings = LinkedHashMap<String, String>()
        val facBindings = LinkedHashMap<String, String>()
        val castBindings = LinkedHashMap<String, String>()
        val castProfiles = LinkedHashMap<String, NpcCharacterProfile>()
        val itemBindings = LinkedHashMap<String, String>()
        val initialNpcStates = LinkedHashMap<String, String>()

        val existingLocsById = dao.getLocations(campaignId).associateBy { it.id }
        val existingEdges = dao.getEdges(campaignId)
        val existingFactionsById = dao.getFactions(campaignId).associateBy { it.id }
        val existingNpcs = dao.getNpcs(campaignId)
        val existingNpcsById = existingNpcs.associateBy { it.id }

        // 2. Materialize Locations + Edges (skipping prebound real locations and preserving real-world edges)
        val boundLocSlotIds = LinkedHashSet<String>()
        for ((idx, loc) in skeleton.locationSlots.withIndex()) {
            val preboundLocId = prebound.locations[loc.slotId]?.takeIf { it in existingLocsById }
            if (preboundLocId != null) {
                locBindings[loc.slotId] = preboundLocId
                boundLocSlotIds.add(loc.slotId)
                continue
            }
            val locId = "${epId}_${loc.slotId}"
            locBindings[loc.slotId] = locId
            val displayName = filledTexts["loc_name_${loc.slotId}"]?.takeIf { it.isNotBlank() }
                ?: prettifySlotName(loc.slotId)
            val desc = resolvedTexts[loc.descriptionField.id].orEmpty()
            dao.saveLocation(
                LocationEntity(
                    id = locId,
                    campaignId = campaignId,
                    rosterId = loc.slotId,
                    name = displayName,
                    region = desc,
                    baseDescription = desc,
                    visited = idx == 0,
                    firstVisitedDay = if (idx == 0) existingState.day else 0,
                    layoutType = loc.layoutTag,
                    dangerLevel = loc.dangerLevel
                )
            )
        }
        val firstLocSlot = skeleton.locationSlots.firstOrNull()?.slotId.orEmpty()
        val firstLocId = locBindings[firstLocSlot].orEmpty()
        val lockedLocSlots = skeleton.locationSlots.filter { it.initiallyLocked }.map { it.slotId }.toSet()
        for (loc in skeleton.locationSlots) {
            val fromId = locBindings[loc.slotId] ?: continue
            val fromPrebound = loc.slotId in boundLocSlotIds
            for (destSlot in loc.connectedTo) {
                val toId = locBindings[destSlot] ?: continue
                val toPrebound = destSlot in boundLocSlotIds
                val alreadyConnected = existingEdges.any { it.fromId == fromId && it.toId == toId }
                if (fromPrebound && toPrebound && alreadyConnected) {
                    continue
                }
                val edgeId = "${epId}_edge_${loc.slotId}_$destSlot"
                val isLocked = destSlot in lockedLocSlots || loc.slotId in lockedLocSlots
                dao.saveEdge(
                    LocationEdgeEntity(
                        id = edgeId,
                        campaignId = campaignId,
                        fromId = fromId,
                        toId = toId,
                        travelMinutes = 5,
                        locked = isLocked,
                        hidden = false
                    )
                )
            }
        }

        // 2b. Closed-circle episodes: add one exterior town ONLY for standalone episodes (never duplicate a bound real town)
        if (skeleton.isolationMode == EpisodeIsolationMode.CLOSED_CIRCLE &&
            firstLocId.isNotBlank() &&
            firstLocSlot !in boundLocSlotIds
        ) {
            EpisodeTownMap.ensureForClosedCircleEpisode(
                dao = dao,
                campaignId = campaignId,
                hubLocationId = firstLocId,
                episodeLocationIds = locBindings.values.toSet()
            )
        }

        // 3. Materialize Factions (skipping prebound real factions)
        for (fac in skeleton.factionSlots) {
            val preboundFacId = prebound.factions[fac.slotId]?.takeIf { it in existingFactionsById }
            if (preboundFacId != null) {
                facBindings[fac.slotId] = preboundFacId
                continue
            }
            val facId = "${epId}_${fac.slotId}"
            facBindings[fac.slotId] = facId
            val facName = filledTexts["fac_name_${fac.slotId}"]?.takeIf { it.isNotBlank() }
                ?: prettifySlotName(fac.slotId)
            dao.saveFaction(
                FactionEntity(
                    id = facId,
                    campaignId = campaignId,
                    rosterId = fac.slotId,
                    name = facName,
                    standing = 0,
                    ideology = fac.archetypeTag,
                    influence = "Moderate"
                )
            )
        }

        // 4. Materialize Cast NPCs with unique seeded names (preserving prebound real NPCs; NEVER writing hiddenAttributes!)
        val rand = java.util.Random(seed)
        val tradition = NameGenerator.selectTradition("", rand)
        val usedNames = HashSet<String>()
        existingNpcs.forEach { existing ->
            val clean = existing.name.trim().lowercase()
            if (clean.isNotBlank()) usedNames.add(clean)
        }
        fun nextUniqueNpcName(slotId: String): String {
            filledTexts["npc_name_$slotId"]?.trim()?.takeIf { it.isNotBlank() }?.let {
                usedNames.add(it.lowercase())
                return it
            }
            repeat(30) {
                val first = tradition.firstNames[rand.nextInt(tradition.firstNames.size)]
                val last = tradition.surnames[rand.nextInt(tradition.surnames.size)]
                val candidate = "$first $last"
                if (usedNames.add(candidate.lowercase())) return candidate
            }
            val fallback = "${tradition.firstNames.first()} ${tradition.surnames.last()} ${usedNames.size + 1}"
            usedNames.add(fallback.lowercase())
            return fallback
        }

        val voiceArchetypes = VoiceArchetype.values()
        val usedVoiceIdx = HashSet<Int>()
        for (cast in skeleton.castSlots) {
            val startLocId = locBindings[cast.startLocationSlot] ?: firstLocId
            val preboundNpc = prebound.cast[cast.slotId]?.let { existingNpcsById[it] }
            if (preboundNpc != null) {
                castBindings[cast.slotId] = preboundNpc.id
                initialNpcStates[cast.slotId] = cast.initialState
                val desiredStatus = mapNpcStateToEntityStatus(cast.initialState)
                val updatedPrebound = preboundNpc.copy(
                    lastSeenLocationId = startLocId.ifBlank { preboundNpc.lastSeenLocationId },
                    status = desiredStatus
                )
                if (updatedPrebound != preboundNpc) {
                    dao.saveNpc(updatedPrebound)
                }
                continue
            }
            val npcId = "${epId}_${cast.slotId}"
            castBindings[cast.slotId] = npcId
            initialNpcStates[cast.slotId] = cast.initialState
            val facId = if (cast.factionSlot.isNotBlank()) facBindings[cast.factionSlot].orEmpty() else ""
            val bioText = resolvedTexts[cast.publicBioField.id].orEmpty()
            val npcName = nextUniqueNpcName(cast.slotId)
            val preferredVoice = (((campaignId + epId + cast.slotId).hashCode() % voiceArchetypes.size) + voiceArchetypes.size) % voiceArchetypes.size
            val voiceIdx = if (usedVoiceIdx.add(preferredVoice)) preferredVoice else {
                voiceArchetypes.indices.firstOrNull { usedVoiceIdx.add(it) } ?: preferredVoice
            }
            val voiceTag = voiceArchetypes[voiceIdx].label
            castProfiles[npcId] = NpcCharacterProfile(
                voice = "$voiceTag tone; $bioText",
                publicRole = prettifySlotName(cast.roleTag),
                publicPersonality = bioText
            )
            dao.saveNpc(
                NpcEntity(
                    id = npcId,
                    campaignId = campaignId,
                    rosterId = cast.slotId,
                    name = npcName,
                    factionId = facId,
                    homeLocationId = startLocId,
                    lastSeenLocationId = startLocId,
                    lastSeenDay = existingState.day,
                    metState = "UNKNOWN",
                    attitude = cast.initialAttitude,
                    status = mapNpcStateToEntityStatus(cast.initialState),
                    role = prettifySlotName(cast.roleTag),
                    personality = bioText,
                    motivation = "" // Strictly public; hiddenAttributes NEVER written here
                )
            )
        }

        // 5. Bind Item display names
        for (item in skeleton.itemSlots) {
            val itemName = filledTexts["item_name_${item.slotId}"]?.takeIf { it.isNotBlank() }
                ?: prettifySlotName(item.slotId)
            itemBindings[item.slotId] = itemName
        }

        // 6. Materialize or Reuse Quest & Stage Objective (no numeric counts; deadlineDay = null so checkQuestDeadlines never fails it)
        val existingLeadQuest = prebound.existingQuestId.takeIf { it.isNotBlank() }
            ?.let { qId -> dao.getQuests(campaignId).firstOrNull { it.id == qId } }
        val questId = existingLeadQuest?.id
            ?: prebound.existingQuestId.takeIf { it.isNotBlank() }
            ?: "${epId}_Q"
        val epTitle = resolvedTexts[skeleton.titleField.id].orEmpty().ifBlank { prettifySlotName(skeleton.skeletonId) }
        val stageObjMap = LinkedHashMap<String, String>()
        for (so in skeleton.stageObjectives) {
            stageObjMap[so.stageId] = resolvedTexts[so.objectiveField.id].orEmpty()
        }
        val initialObjective = stageObjMap[skeleton.initialStage].orEmpty()
            .ifBlank { resolvedTexts[skeleton.hookField.id].orEmpty() }
        if (existingLeadQuest != null) {
            dao.saveQuest(
                existingLeadQuest.copy(
                    status = "ACTIVE",
                    targetLocationId = firstLocId.ifBlank { existingLeadQuest.targetLocationId },
                    deadlineDay = null,
                    deadlineMinute = null
                )
            )
        } else {
            dao.saveQuest(
                QuestEntity(
                    id = questId,
                    campaignId = campaignId,
                    rosterId = skeleton.skeletonId,
                    title = epTitle,
                    status = "ACTIVE",
                    targetLocationId = firstLocId,
                    deadlineDay = null,
                    deadlineMinute = null,
                    sortIndex = 0
                )
            )
        }
        dao.saveQuestStep(
            QuestStepEntity(
                id = "${questId}_S1",
                campaignId = campaignId,
                questId = questId,
                rosterId = "${epId}_S1",
                idx = 0,
                text = initialObjective,
                playerText = initialObjective,
                status = "ACTIVE",
                triggerType = "MANUAL"
            )
        )

        // 7. Materialize Clues from ClueVerdict module(s) with episode-scoped entity IDs
        val materializedClueIds = mutableListOf<String>()
        val clueSlotToEntityId = LinkedHashMap<String, String>()
        for (mod in skeleton.modules.filterIsInstance<MechanicModuleSpec.ClueVerdict>()) {
            for (clue in mod.clues) {
                val clueEntityId = "${epId}_${clue.clueId}"
                materializedClueIds.add(clueEntityId)
                clueSlotToEntityId[clue.clueId] = clueEntityId
                val locId = locBindings[clue.locationSlot] ?: firstLocId
                val clueText = resolvedTexts[clue.textField.id].orEmpty()
                dao.saveClue(
                    ClueEntity(
                        id = clueEntityId,
                        campaignId = campaignId,
                        rosterId = clue.clueId,
                        questId = questId,
                        title = prettifySlotName(clue.clueId),
                        text = clueText,
                        locationId = locId,
                        route = if (clue.viaKnowledgeFactId.isNotBlank()) "talk" else "search",
                        recordType = "CLUE",
                        status = "HIDDEN",
                        triggerSkill = clue.skill,
                        triggerDc = if (clue.skill.isNotBlank()) clue.dc else 0,
                        plainSight = clue.plainSight,
                        active = true
                    )
                )
            }
        }

        // 8. Build EpisodeRuntimeState + persist RestPolicy, ScheduledWorldEvents, WorldCounters, NpcFacts atomically
        val scopedScheduledEvents = compiled.initialScheduledEvents.map { ev ->
            val scopedId = if (ev.id.startsWith("${epId}_")) ev.id else "${epId}_${ev.id}"
            ev.copy(id = scopedId)
        }
        val scopedEventIds = scopedScheduledEvents.map { it.id }

        val runtime = EpisodeRuntimeState(
            episodeId = epId,
            skeletonId = skeleton.skeletonId,
            stage = skeleton.initialStage,
            isolationMode = skeleton.isolationMode,
            completed = false,
            resolvedOutcome = null,
            questId = questId,
            castBindings = castBindings,
            locationBindings = locBindings,
            itemBindings = itemBindings,
            factionBindings = facBindings,
            clueIds = materializedClueIds,
            filledTexts = resolvedTexts,
            stageObjectives = stageObjMap,
            firedRuleIds = emptySet(),
            episodeFlags = emptyMap(),
            npcStates = initialNpcStates,
            pendingMessages = emptyList(),
            scheduledEventIds = scopedEventIds,
            compiledRules = compiled.compiledRules,
            outcomes = skeleton.outcomes
        )

        repo.updateStateFlags(campaignId, createIfMissing = true) { latest, flagsObj ->
            WorldClockEngine.setRestPolicy(flagsObj, skeleton.restPolicy)
            val existingEvents = WorldClockEngine.getScheduledEvents(flagsObj)
            val newIds = scopedEventIds.toSet()
            existingEvents.removeAll { it.id in newIds }
            existingEvents.addAll(scopedScheduledEvents)
            existingEvents.sortBy { it.triggerAbsoluteMinute }
            WorldClockEngine.setScheduledEvents(flagsObj, existingEvents)

            val existingCounters = WorldClockEngine.getWorldCounters(flagsObj)
            for (c in compiled.initialCounters) {
                val idx = existingCounters.indexOfFirst { it.key.equals(c.key, ignoreCase = true) }
                if (idx >= 0) existingCounters[idx] = c else existingCounters.add(c)
            }
            WorldClockEngine.setWorldCounters(flagsObj, existingCounters)

            // Seed gated NpcFacts per holder NPC (merging onto prebound NPCs without wiping prior facts)
            val factsByHolder = skeleton.knowledgeFacts.groupBy { it.holderSlot }
            for ((holderSlot, facts) in factsByHolder) {
                val npcId = castBindings[holderSlot] ?: continue
                val npcFacts = facts.map { kf ->
                    val reqClueEntityId = kf.gate.requiredClueId.takeIf { it.isNotBlank() }?.let { raw ->
                        clueSlotToEntityId[raw] ?: raw
                    }
                    val revealCond = when (kf.gate.kind) {
                        GateKind.FREE -> FactRevealCondition(
                            minAttitude = -10,
                            topicKeywords = kf.topicKeywords
                        )
                        GateKind.TRUST -> FactRevealCondition(
                            minAttitude = kf.gate.minAttitude,
                            topicKeywords = kf.topicKeywords
                        )
                        GateKind.CLUE -> FactRevealCondition(
                            minAttitude = -10,
                            requiredClueIds = listOfNotNull(reqClueEntityId),
                            topicKeywords = kf.topicKeywords
                        )
                        GateKind.ROLL -> FactRevealCondition(
                            minAttitude = -10,
                            rollGate = RollGateSpec(skill = kf.gate.skill, dc = kf.gate.dc),
                            topicKeywords = kf.topicKeywords
                        )
                        GateKind.ITEM -> error("ITEM gate rejected earlier")
                    }
                    val unlockEntityId = kf.revealsClueId.takeIf { it.isNotBlank() }?.let { raw ->
                        clueSlotToEntityId[raw] ?: raw
                    }
                    NpcFact(
                        id = "${epId}_${kf.factId}",
                        text = resolvedTexts[kf.textField.id].orEmpty(),
                        revealCondition = revealCond,
                        unlocksClueId = unlockEntityId
                    )
                }
                val priorFacts = NestedFlagsCodec.getNpcGatedFacts(flagsObj, npcId)
                val newFactIds = npcFacts.map { it.id }.toSet()
                val mergedFacts = priorFacts.filter { it.id !in newFactIds } + npcFacts
                NestedFlagsCodec.setNpcGatedFacts(flagsObj, npcId, mergedFacts)
            }

            for ((npcId, profile) in castProfiles) {
                NestedFlagsCodec.setNpcProfile(flagsObj, npcId, profile)
            }

            NestedFlagsCodec.setActiveEpisode(flagsObj, runtime)

            val nextMinute = clockModule?.startMinuteOfDay ?: latest.minuteOfDay
            val nextLoc = firstLocId.ifBlank { latest.currentLocationId }
            StoryRepository.withInitialLocation(
                latest.copy(
                    schemaVersion = maxOf(latest.schemaVersion, 2),
                    minuteOfDay = nextMinute
                ),
                nextLoc
            )
        }

        return@runAtomicTransaction runtime
        }
    }

    /**
     * Public entry point for dispatching an [EpisodeEvent] outside an active [StoryRepository.updateStateFlags] lock.
     * True no-op (zero saves) when no active episode exists.
     * Acquires the per-campaign Mutex once, executes [dispatchLocked] under [EpisodeDispatchContext],
     * and runs any queued [NestedArcEngine.applyWorldMutation] calls and queued follow-up events
     * cleanly after releasing the lock.
     */
    suspend fun dispatch(
        repo: StoryRepository,
        campaignId: String,
        event: EpisodeEvent,
        sheet: CharacterSheet? = null
    ): EpisodeDispatchResult {
        // Fast-path unlocked check: true no-op with zero saves when no active episode exists
        val peekState = repo.getState(campaignId) ?: return EpisodeDispatchResult()
        val peekFlags = runCatching { JSONObject(peekState.flags) }.getOrNull() ?: JSONObject()
        val peekEpisode = NestedFlagsCodec.getActiveEpisode(peekFlags)
            ?: return EpisodeDispatchResult()
        if (peekEpisode.completed) {
            return EpisodeDispatchResult(
                episodeEnded = true,
                resolvedOutcome = peekEpisode.resolvedOutcome
            )
        }

        var result = EpisodeDispatchResult()
        val queuedMutations = mutableListOf<QueuedWorldMutation>()
        val queuedEvents = mutableListOf<EpisodeEvent>()
        val dispatchCtx = EpisodeDispatchContext(campaignId, queuedEvents)
        var justCompletedRuntime: EpisodeRuntimeState? = null
        var completedDay = peekState.day

        repo.withStateLock(campaignId) {
            val latest = repo.getState(campaignId) ?: return@withStateLock
            val flagsObj = runCatching { JSONObject(latest.flags) }.getOrNull() ?: JSONObject()
            val active = NestedFlagsCodec.getActiveEpisode(flagsObj) ?: return@withStateLock
            if (active.completed) {
                result = EpisodeDispatchResult(
                    episodeEnded = true,
                    resolvedOutcome = active.resolvedOutcome
                )
                return@withStateLock
            }
            val (res, updatedState) = withContext(dispatchCtx) {
                dispatchLocked(
                    repo = repo,
                    campaignId = campaignId,
                    state = latest,
                    flagsObj = flagsObj,
                    event = event,
                    sheet = sheet,
                    queuedMutations = queuedMutations
                )
            }
            result = res
            val postEp = NestedFlagsCodec.getActiveEpisode(flagsObj)
            if (postEp != null && postEp.completed) {
                justCompletedRuntime = postEp
                completedDay = updatedState.day
            }
            repo.saveStateLocked(campaignId, updatedState.copy(flags = flagsObj.toString()))
        }

        // Apply world mutations after releasing per-campaign Mutex so flags cannot race
        for (qm in queuedMutations) {
            NestedArcEngine.applyWorldMutation(repo, campaignId, qm.questId, qm.spec)
        }
        // Notify SeasonEngine & catch up paused WorldEcologyEngine days post-lock when episode just completed
        justCompletedRuntime?.let { completedRt ->
            SeasonEngine.onEpisodeCompleted(repo, campaignId, completedRt)
            WorldEcologyEngine.tickUpToDay(repo, campaignId, completedDay)
        }

        // Drain any follow-up events queued during this dispatch (e.g. REVEAL_CLUE -> ClueFound)
        if (queuedEvents.isNotEmpty() && !result.episodeEnded) {
            val mergedFired = result.firedRuleIds.toMutableList()
            val mergedMessages = result.messages.toMutableList()
            var mergedEnded = result.episodeEnded
            var mergedOutcome = result.resolvedOutcome
            var mergedSpawnRole = result.spawnedEnemyRole
            var mergedSpawnCount = result.spawnedEnemyCount
            var mergedSheet = result.updatedSheet
            val pendingQueue = ArrayDeque(queuedEvents)
            var processed = 0
            while (pendingQueue.isNotEmpty() && processed < MAX_QUEUED_EVENTS && !mergedEnded) {
                val nextEv = pendingQueue.removeFirst()
                processed++
                val sub = dispatch(repo, campaignId, nextEv, mergedSheet)
                mergedFired.addAll(sub.firedRuleIds)
                mergedMessages.addAll(sub.messages)
                if (sub.episodeEnded) {
                    mergedEnded = true
                    mergedOutcome = sub.resolvedOutcome
                }
                if (!sub.spawnedEnemyRole.isNullOrBlank()) {
                    mergedSpawnRole = sub.spawnedEnemyRole
                    mergedSpawnCount = sub.spawnedEnemyCount
                }
                if (sub.updatedSheet != null) mergedSheet = sub.updatedSheet
            }
            result = result.copy(
                firedRuleIds = mergedFired,
                messages = mergedMessages,
                episodeEnded = mergedEnded,
                resolvedOutcome = mergedOutcome,
                spawnedEnemyRole = mergedSpawnRole,
                spawnedEnemyCount = mergedSpawnCount,
                updatedSheet = mergedSheet
            )
        }
        return result
    }

    /**
     * Applies episode-level [WorldEffectSpec]s from [StoryRepository.applyWorldEffects] inside one
     * per-campaign lock when an active, non-completed episode exists. Runs queued world mutations
     * and queued follow-up events cleanly after lock release.
     */
    suspend fun applyWorldEffectsForActiveEpisode(
        repo: StoryRepository,
        campaignId: String,
        effects: List<WorldEffectSpec>,
        sheet: CharacterSheet? = null
    ): Pair<String?, Int> {
        if (effects.isEmpty()) return null to 0
        val queuedMutations = mutableListOf<QueuedWorldMutation>()
        val queuedEvents = mutableListOf<EpisodeEvent>()
        val dispatchCtx = EpisodeDispatchContext(campaignId, queuedEvents)
        var spawnedRole: String? = null
        var spawnedCount = 0
        var justCompletedRuntime: EpisodeRuntimeState? = null
        var completedDay = 1

        repo.withStateLock(campaignId) {
            val latest = repo.getState(campaignId) ?: return@withStateLock
            val flagsObj = runCatching { JSONObject(latest.flags) }.getOrNull() ?: JSONObject()
            var rt = NestedFlagsCodec.getActiveEpisode(flagsObj) ?: return@withStateLock
            if (rt.completed) return@withStateLock

            var curSheet = sheet ?: repo.getCharacterSheet(campaignId)
            withContext(dispatchCtx) {
                for (eff in effects) {
                    if (rt.completed) break
                    val out = applyEffectLocked(
                        repo = repo,
                        campaignId = campaignId,
                        state = latest,
                        flagsObj = flagsObj,
                        runtime = rt,
                        effect = eff,
                        sheet = curSheet,
                        queuedMutations = queuedMutations
                    )
                    rt = out.runtime
                    curSheet = out.sheet
                    if (!out.spawnedEnemyRole.isNullOrBlank()) {
                        spawnedRole = out.spawnedEnemyRole
                        spawnedCount = out.spawnedEnemyCount
                    }
                }
            }
            if (rt.completed) {
                justCompletedRuntime = rt
                completedDay = latest.day
            }
            NestedFlagsCodec.setActiveEpisode(flagsObj, rt)
            repo.saveStateLocked(campaignId, latest.copy(flags = flagsObj.toString()))
        }

        for (qm in queuedMutations) {
            NestedArcEngine.applyWorldMutation(repo, campaignId, qm.questId, qm.spec)
        }
        justCompletedRuntime?.let { completedRt ->
            SeasonEngine.onEpisodeCompleted(repo, campaignId, completedRt)
            WorldEcologyEngine.tickUpToDay(repo, campaignId, completedDay)
        }
        var processed = 0
        for (ev in queuedEvents) {
            if (processed >= MAX_QUEUED_EVENTS) break
            processed++
            dispatch(repo, campaignId, ev, sheet)
        }
        return spawnedRole to spawnedCount
    }

    /**
     * Atomically drains [EpisodeRuntimeState.pendingMessages] under the per-campaign lock.
     * Works for both active AND completed episodes (so deadline/verdict epilogues are delivered).
     * If [onDrain] is provided, it runs before clearing; if it returns `false` or throws, the queue
     * is preserved untouched.
     */
    /**
     * Atomically reads and clears any queued [PendingEpisodeEncounter] written by `SPAWN_ENCOUNTER`
     * during movement, rule evaluation, or scheduled wave ticks.
     */
    suspend fun drainPendingEncounter(
        repo: StoryRepository,
        campaignId: String
    ): PendingEpisodeEncounter? {
        var drained: PendingEpisodeEncounter? = null
        repo.withStateLock(campaignId) {
            val st = repo.getState(campaignId) ?: return@withStateLock
            val fl = runCatching { JSONObject(st.flags) }.getOrNull() ?: return@withStateLock
            val pending = NestedFlagsCodec.getPendingEpisodeEncounter(fl) ?: return@withStateLock
            drained = pending
            NestedFlagsCodec.setPendingEpisodeEncounter(fl, null)
            repo.saveStateLocked(campaignId, st.copy(flags = fl.toString()))
        }
        return drained
    }

    suspend fun drainPendingMessages(
        repo: StoryRepository,
        campaignId: String,
        onDrain: (suspend (List<String>) -> Boolean)? = null
    ): List<String> {
        return repo.withStateLock(campaignId) {
            val latest = repo.getState(campaignId) ?: return@withStateLock emptyList()
            val flagsObj = runCatching { JSONObject(latest.flags) }.getOrNull() ?: JSONObject()
            val rt = NestedFlagsCodec.getActiveEpisode(flagsObj) ?: return@withStateLock emptyList()
            if (rt.pendingMessages.isEmpty()) return@withStateLock emptyList()

            val messages = rt.pendingMessages.toList()
            if (onDrain != null) {
                val ok = runCatching { onDrain(messages) }.getOrDefault(false)
                if (!ok) return@withStateLock emptyList()
            }
            val cleared = rt.copy(pendingMessages = emptyList())
            NestedFlagsCodec.setActiveEpisode(flagsObj, cleared)
            repo.saveStateLocked(campaignId, latest.copy(flags = flagsObj.toString()))
            messages
        }
    }

    /**
     * Mutex-safe internal dispatch that NEVER re-acquires [StoryRepository.updateStateFlags].
     * Mutates [flagsObj] in place and returns `(EpisodeDispatchResult, updatedStoryStateEntity)`.
     */
    internal suspend fun dispatchLocked(
        repo: StoryRepository,
        campaignId: String,
        state: StoryStateEntity,
        flagsObj: JSONObject,
        event: EpisodeEvent,
        sheet: CharacterSheet? = null,
        queuedMutations: MutableList<QueuedWorldMutation>
    ): Pair<EpisodeDispatchResult, StoryStateEntity> {
        var runtime = NestedFlagsCodec.getActiveEpisode(flagsObj)
            ?: return EpisodeDispatchResult() to state
        if (runtime.completed) {
            return EpisodeDispatchResult(
                episodeEnded = true,
                resolvedOutcome = runtime.resolvedOutcome
            ) to state
        }

        // Idempotent clues_found sync: always recompute from actual FOUND episode clues
        syncCluesFoundCounterLocked(repo, campaignId, flagsObj, runtime)

        // If RollResolved passed, record in passedRolls
        if (event is EpisodeEvent.RollResolved && event.passed && event.rollKey.isNotBlank()) {
            WorldClockEngine.addPassedRoll(flagsObj, event.rollKey)
        }

        // If NpcStateChanged arrived externally, mirror into runtime.npcStates
        if (event is EpisodeEvent.NpcStateChanged && event.npcId.isNotBlank()) {
            val slot = resolveCastSlot(runtime, event.npcId) ?: event.npcId
            runtime = runtime.copy(npcStates = runtime.npcStates + (slot to event.newState.uppercase()))
        }

        // Resolve event.targetSlot ONCE at dispatch entry to a canonical slot ID (unresolved -> "")
        val canonicalTargetSlot = if (event is EpisodeEvent.PlayerAction && event.targetSlot.isNotBlank()) {
            resolveCanonicalTargetSlot(repo, campaignId, runtime, event.targetSlot)
        } else ""

        // Compiled condition read-sets per rule for dirty-tracked cascade passes
        val ruleReadSets = runtime.compiledRules.associate { rule ->
            rule.ruleId to EpisodeModuleCompiler.conditionReadSet(rule.conditions)
        }

        var workingSheet = sheet ?: repo.getCharacterSheet(campaignId)
        val firedIds = mutableListOf<String>()
        val messages = mutableListOf<String>()
        var spawnedRole: String? = null
        var spawnedCount = 0
        var passes = 0

        var ctx = buildConditionContext(repo, campaignId, state, flagsObj, runtime, workingSheet)
        var ctxDirty = false
        var prevPassChangedKeys = emptySet<String>()

        for (pass in 0 until MAX_CASCADE_DEPTH) {
            passes = pass + 1
            var anyFiredThisPass = false
            var stageChangedThisPass = false
            val passChangedKeys = LinkedHashSet<String>()

            for (rule in runtime.compiledRules) {
                if (runtime.completed) break
                if (rule.once && rule.ruleId in runtime.firedRuleIds) continue

                if (!ruleMatchesEvent(rule, event, runtime, canonicalTargetSlot)) continue
                if (pass > 0) {
                    val readSet = ruleReadSets[rule.ruleId].orEmpty()
                    if (readSet.isEmpty() || readSet.none { it in prevPassChangedKeys }) continue
                }

                if (ctxDirty) {
                    ctx = buildConditionContext(repo, campaignId, state, flagsObj, runtime, workingSheet)
                    ctxDirty = false
                }
                if (!WorldClockEngine.evaluateExpr(rule.conditions, ctx)) continue

                // Rule fires!
                anyFiredThisPass = true
                firedIds.add(rule.ruleId)
                if (rule.once) {
                    runtime = runtime.copy(firedRuleIds = runtime.firedRuleIds + rule.ruleId)
                }

                if (rule.narrationFieldId.isNotBlank()) {
                    runtime.filledTexts[rule.narrationFieldId]?.takeIf { it.isNotBlank() }?.let { nar ->
                        messages.add(nar)
                        runtime = runtime.copy(pendingMessages = runtime.pendingMessages + nar)
                    }
                }

                var appliedAnyEffect = false
                for (eff in rule.effects) {
                    if (runtime.completed) break
                    if (eff.kind == WorldEffectKind.SET_STAGE && stageChangedThisPass) {
                        continue // SET_STAGE exclusivity: max 1 stage transition per cascade pass
                    }
                    val effOut = applyEffectLocked(
                        repo = repo,
                        campaignId = campaignId,
                        state = state,
                        flagsObj = flagsObj,
                        runtime = runtime,
                        effect = eff,
                        sheet = workingSheet,
                        queuedMutations = queuedMutations
                    )
                    runtime = effOut.runtime
                    workingSheet = effOut.sheet
                    appliedAnyEffect = true
                    passChangedKeys.addAll(effOut.changedKeys)
                    if (eff.kind == WorldEffectKind.SET_STAGE) stageChangedThisPass = true
                    if (!effOut.spawnedEnemyRole.isNullOrBlank()) {
                        spawnedRole = effOut.spawnedEnemyRole
                        spawnedCount = effOut.spawnedEnemyCount
                    }
                    effOut.message?.takeIf { it.isNotBlank() }?.let { messages.add(it) }
                }

                // Recompute clues_found in case effects mutated state
                if (syncCluesFoundCounterLocked(repo, campaignId, flagsObj, runtime)) {
                    passChangedKeys.add("counter:clues_found")
                    appliedAnyEffect = true
                }
                if (appliedAnyEffect) {
                    ctxDirty = true
                }
                if (runtime.completed) break
            }

            if (runtime.completed || !anyFiredThisPass || passChangedKeys.isEmpty()) break
            prevPassChangedKeys = passChangedKeys
        }

        NestedFlagsCodec.setActiveEpisode(flagsObj, runtime)
        return EpisodeDispatchResult(
            firedRuleIds = firedIds,
            messages = messages,
            episodeEnded = runtime.completed,
            resolvedOutcome = runtime.resolvedOutcome,
            spawnedEnemyRole = spawnedRole,
            spawnedEnemyCount = spawnedCount,
            updatedSheet = workingSheet,
            cascadePasses = passes
        ) to state
    }

    /**
     * Builds the FULL production [DefaultWorldConditionContext] covering every [WorldConditionKind]
     * and mapping both slot IDs and materialized entity IDs via [EpisodeRuntimeState] bindings.
     */
    suspend fun buildConditionContext(
        repo: StoryRepository,
        campaignId: String,
        state: StoryStateEntity,
        flagsObj: JSONObject,
        runtime: EpisodeRuntimeState,
        sheet: CharacterSheet? = null
    ): DefaultWorldConditionContext {
        val dao = repo

        // Clues: scope rosterId/title lookups to active episode clues (plus unattached clues) so prior completed episodes never bleed over
        val activeEpClueSet = runtime.clueIds.toSet()
        val foundClues = LinkedHashSet<String>()
        for (c in dao.getClues(campaignId)) {
            if (c.found) {
                if (c.id.isNotBlank()) foundClues.add(c.id)
                val belongsToThisEpisodeOrWorld = activeEpClueSet.isEmpty() || c.id in activeEpClueSet || c.questId.isNullOrBlank()
                if (belongsToThisEpisodeOrWorld) {
                    if (c.rosterId.isNotBlank()) foundClues.add(c.rosterId)
                    if (c.title.isNotBlank()) foundClues.add(c.title)
                }
            }
        }

        // Locations: currentLocationId resolved to slotId if bound + visitedLocations with both slotId & entityId
        val locEntityToSlot = runtime.locationBindings.entries.associate { (k, v) -> v to k }
        val resolvedCurrentLoc = locEntityToSlot[state.currentLocationId] ?: state.currentLocationId
        val visitedLocs = LinkedHashSet<String>()
        for (loc in dao.getLocations(campaignId)) {
            if (loc.visited || loc.id == state.currentLocationId) {
                visitedLocs.add(loc.id)
                if (loc.rosterId.isNotBlank()) visitedLocs.add(loc.rosterId)
                if (loc.name.isNotBlank()) visitedLocs.add(loc.name)
                locEntityToSlot[loc.id]?.let { visitedLocs.add(it) }
            }
        }

        // NPCs: attitudes, states (from runtime.npcStates as source of truth!), and locations mapped by both slotId & entityId
        val castEntityToSlot = runtime.castBindings.entries.associate { (k, v) -> v to k }
        val npcAttitudes = LinkedHashMap<String, Int>()
        val npcStates = LinkedHashMap<String, String>()
        val npcLocations = LinkedHashMap<String, String>()
        for ((slotId, stVal) in runtime.npcStates) {
            npcStates[slotId] = stVal
            runtime.castBindings[slotId]?.let { npcStates[it] = stVal }
        }
        for (npc in dao.getNpcs(campaignId)) {
            val slotId = castEntityToSlot[npc.id] ?: npc.rosterId
            npcAttitudes[npc.id] = npc.attitude
            if (slotId.isNotBlank()) npcAttitudes[slotId] = npc.attitude
            if (npc.name.isNotBlank()) npcAttitudes[npc.name] = npc.attitude

            val resolvedState = runtime.npcStates[slotId] ?: npc.status
            npcStates[npc.id] = resolvedState
            if (slotId.isNotBlank()) npcStates[slotId] = resolvedState
            if (npc.name.isNotBlank()) npcStates[npc.name] = resolvedState

            val rawLoc = npc.lastSeenLocationId.ifBlank { npc.homeLocationId }
            val resolvedLocSlot = locEntityToSlot[rawLoc] ?: rawLoc
            npcLocations[npc.id] = resolvedLocSlot
            if (slotId.isNotBlank()) npcLocations[slotId] = resolvedLocSlot
            if (npc.name.isNotBlank()) npcLocations[npc.name] = resolvedLocSlot
        }

        // Held items: map by both display name AND itemSlotId via runtime.itemBindings
        val itemNameToSlot = runtime.itemBindings.entries.associate { (k, v) -> v.lowercase() to k }
        val heldItems = LinkedHashMap<String, Int>()
        val resolvedSheet = sheet ?: repo.getCharacterSheet(campaignId)
        resolvedSheet?.inventory?.forEach { item ->
            if (item.qty > 0) {
                heldItems[item.name] = (heldItems[item.name] ?: 0) + item.qty
                itemNameToSlot[item.name.lowercase()]?.let { slotId ->
                    heldItems[slotId] = (heldItems[slotId] ?: 0) + item.qty
                }
            }
        }

        return DefaultWorldConditionContext(
            minuteOfDay = state.minuteOfDay,
            currentLocationId = resolvedCurrentLoc,
            stage = runtime.stage,
            counters = WorldClockEngine.getWorldCounters(flagsObj),
            foundClues = foundClues,
            npcAttitudes = npcAttitudes,
            npcStates = npcStates,
            npcLocations = npcLocations,
            visitedLocations = visitedLocs,
            heldItems = heldItems,
            passedRolls = WorldClockEngine.getPassedRolls(flagsObj),
            flags = runtime.episodeFlags
        )
    }

    internal data class EffectApplyOutcome(
        val runtime: EpisodeRuntimeState,
        val sheet: CharacterSheet?,
        val spawnedEnemyRole: String? = null,
        val spawnedEnemyCount: Int = 0,
        val message: String? = null,
        val changedKeys: Set<String> = emptySet()
    )

    internal suspend fun applyEffectLocked(
        repo: StoryRepository,
        campaignId: String,
        state: StoryStateEntity,
        flagsObj: JSONObject,
        runtime: EpisodeRuntimeState,
        effect: WorldEffectSpec,
        sheet: CharacterSheet?,
        queuedMutations: MutableList<QueuedWorldMutation>
    ): EffectApplyOutcome {
        val dao = repo
        var rt = runtime
        var curSheet = sheet

        when (effect.kind) {
            WorldEffectKind.SPAWN_ENCOUNTER -> {
                val role = effect.target.ifBlank { effect.value }.ifBlank { "Bandit" }
                val count = effect.amount.coerceAtLeast(1)
                val prev = NestedFlagsCodec.getPendingEpisodeEncounter(flagsObj)
                val merged = if (prev != null && prev.enemyRole.equals(role, ignoreCase = true)) {
                    PendingEpisodeEncounter(prev.enemyRole, prev.enemyCount + count)
                } else {
                    PendingEpisodeEncounter(role, count)
                }
                NestedFlagsCodec.setPendingEpisodeEncounter(flagsObj, merged)
                return EffectApplyOutcome(rt, curSheet, spawnedEnemyRole = role, spawnedEnemyCount = count)
            }
            WorldEffectKind.SET_COUNTER, WorldEffectKind.DELTA_COUNTER -> {
                val changed = mutableSetOf<String>()
                if (effect.target.isNotBlank()) {
                    val counters = WorldClockEngine.getWorldCounters(flagsObj)
                    val idx = counters.indexOfFirst { it.key.equals(effect.target, ignoreCase = true) }
                    val nowAbs = WorldClockEngine.absoluteMinute(state.day, state.minuteOfDay)
                    if (idx >= 0) {
                        val c = counters[idx]
                        val nextVal = if (effect.kind == WorldEffectKind.SET_COUNTER) {
                            effect.amount.coerceIn(c.min, c.max)
                        } else {
                            (c.value + effect.amount).coerceIn(c.min, c.max)
                        }
                        if (nextVal != c.value) {
                            changed.add("counter:${c.key.lowercase()}")
                        }
                        counters[idx] = c.copy(value = nextVal, lastTickAbsoluteMinute = nowAbs)
                    } else {
                        counters.add(
                            WorldCounterState(
                                key = effect.target,
                                label = effect.target,
                                value = effect.amount,
                                min = minOf(0, effect.amount),
                                max = maxOf(100, effect.amount),
                                lastTickAbsoluteMinute = nowAbs
                            )
                        )
                        changed.add("counter:${effect.target.lowercase()}")
                    }
                    WorldClockEngine.setWorldCounters(flagsObj, counters)
                }
                return EffectApplyOutcome(rt, curSheet, changedKeys = changed)
            }
            WorldEffectKind.UNLOCK_LOCATION, WorldEffectKind.LOCK_LOCATION -> {
                val locked = effect.kind == WorldEffectKind.LOCK_LOCATION
                val locEntityId = rt.locationBindings[effect.target] ?: effect.target
                val locs = dao.getLocations(campaignId)
                val targetLoc = locs.firstOrNull {
                    it.id == locEntityId || it.rosterId.equals(effect.target, ignoreCase = true) ||
                        it.name.equals(effect.target, ignoreCase = true)
                }
                if (targetLoc != null) {
                    dao.getEdges(campaignId)
                        .filter { it.toId == targetLoc.id || (!locked && it.fromId == targetLoc.id) }
                        .forEach { edge ->
                            dao.saveEdge(edge.copy(locked = locked, hidden = if (!locked) false else edge.hidden))
                        }
                }
                return EffectApplyOutcome(rt, curSheet)
            }
            WorldEffectKind.REVEAL_FACT -> {
                val factText = effect.value.ifBlank { effect.target }.trim()
                if (factText.isNotBlank()) {
                    val facts = NestedFlagsCodec.getWorldFacts(flagsObj)
                    if (facts.none { it.equals(factText, ignoreCase = true) }) {
                        facts.add(factText)
                        NestedFlagsCodec.setWorldFacts(flagsObj, facts)
                    }
                }
                return EffectApplyOutcome(rt, curSheet)
            }
            WorldEffectKind.SET_NPC_STATE -> {
                val slotId = resolveCastSlot(rt, effect.target) ?: effect.target
                val newState = effect.value.trim().uppercase().ifBlank { "ALIVE" }
                val prevState = rt.npcStates[slotId]
                rt = rt.copy(npcStates = rt.npcStates + (slotId to newState))
                val entityId = rt.castBindings[slotId] ?: effect.target
                val npc = dao.getNpcs(campaignId).firstOrNull {
                    it.id == entityId || it.rosterId.equals(slotId, ignoreCase = true)
                }
                if (npc != null) {
                    val mappedStatus = mapNpcStateToEntityStatus(newState)
                    if (npc.status != mappedStatus) {
                        dao.saveNpc(npc.copy(status = mappedStatus))
                    }
                }
                val changed = if (prevState != newState && slotId.isNotBlank()) setOf("npc_state:${slotId.lowercase()}") else emptySet()
                return EffectApplyOutcome(rt, curSheet, changedKeys = changed)
            }
            WorldEffectKind.DELTA_NPC_ATTITUDE -> {
                val slotId = resolveCastSlot(rt, effect.target) ?: effect.target
                val entityId = rt.castBindings[slotId] ?: effect.target
                val npc = dao.getNpcs(campaignId).firstOrNull {
                    it.id == entityId || it.rosterId.equals(slotId, ignoreCase = true)
                }
                val changed = mutableSetOf<String>()
                if (npc != null && effect.amount != 0) {
                    val prevAtt = npc.attitude
                    repo.recordConsequenceEvent(
                        campaignId = campaignId,
                        spec = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceSpec(
                            type = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.SOCIAL_SHIFT,
                            summary = "${npc.name}'s attitude shifted (${if (effect.amount > 0) "+${effect.amount}" else "${effect.amount}"}).",
                            targetNpcId = npc.id,
                            explicitTargetAttitudeDelta = effect.amount,
                            allowWitnesses = false,
                            countAsFriction = effect.amount <= -2
                        )
                    )
                    val afterAtt = dao.getNpcs(campaignId).firstOrNull { it.id == npc.id }?.attitude ?: prevAtt
                    if (afterAtt != prevAtt && slotId.isNotBlank()) {
                        changed.add("npc_attitude:${slotId.lowercase()}")
                    }
                }
                return EffectApplyOutcome(rt, curSheet, changedKeys = changed)
            }
            WorldEffectKind.GIVE_ITEM -> {
                val itemName = rt.itemBindings[effect.target] ?: effect.target
                val qty = effect.amount.coerceAtLeast(1)
                val changed = mutableSetOf<String>()
                if (itemName.isNotBlank()) {
                    val base = curSheet ?: repo.getCharacterSheet(campaignId) ?: CharacterSheet()
                    val updated = base.withItem(ItemEntry(itemName, qty))
                    repo.saveCharacterSheet(campaignId, updated)
                    curSheet = updated
                    if (effect.target.isNotBlank()) changed.add("item:${effect.target.lowercase()}")
                    changed.add("item:${itemName.lowercase()}")
                }
                return EffectApplyOutcome(rt, curSheet, changedKeys = changed)
            }
            WorldEffectKind.SPEND_ITEM -> {
                val itemName = rt.itemBindings[effect.target] ?: effect.target
                val qty = effect.amount.coerceAtLeast(1)
                val changed = mutableSetOf<String>()
                if (itemName.isNotBlank()) {
                    val base = curSheet ?: repo.getCharacterSheet(campaignId)
                    if (base != null) {
                        val updated = base.withoutItem(ItemEntry(itemName, qty))
                        repo.saveCharacterSheet(campaignId, updated)
                        curSheet = updated
                        if (effect.target.isNotBlank()) changed.add("item:${effect.target.lowercase()}")
                        changed.add("item:${itemName.lowercase()}")
                    }
                }
                return EffectApplyOutcome(rt, curSheet, changedKeys = changed)
            }
            WorldEffectKind.DELTA_GOLD -> {
                if (effect.amount != 0) {
                    val base = curSheet ?: repo.getCharacterSheet(campaignId) ?: CharacterSheet()
                    val updated = base.withGoldChange(effect.amount)
                    repo.saveCharacterSheet(campaignId, updated)
                    curSheet = updated
                }
                return EffectApplyOutcome(rt, curSheet)
            }
            WorldEffectKind.GRANT_XP -> {
                val xpGain = effect.amount.coerceAtLeast(0)
                if (xpGain > 0) {
                    val base = curSheet ?: repo.getCharacterSheet(campaignId) ?: CharacterSheet()
                    val updated = base.copy(xp = base.xp + xpGain)
                    repo.saveCharacterSheet(campaignId, updated)
                    curSheet = updated
                }
                return EffectApplyOutcome(rt, curSheet)
            }
            WorldEffectKind.SET_FLAG -> {
                val changed = mutableSetOf<String>()
                if (effect.target.isNotBlank()) {
                    val v = effect.value.ifBlank { "true" }
                    if (rt.episodeFlags[effect.target] != v) {
                        changed.add("flag:${effect.target.lowercase()}")
                    }
                    rt = rt.copy(episodeFlags = rt.episodeFlags + (effect.target to v))
                }
                return EffectApplyOutcome(rt, curSheet, changedKeys = changed)
            }
            WorldEffectKind.SET_STAGE -> {
                val nextStage = effect.value.ifBlank { effect.target }.trim()
                val changed = mutableSetOf<String>()
                if (nextStage.isNotBlank()) {
                    if (rt.stage != nextStage) changed.add("stage")
                    rt = rt.copy(stage = nextStage)
                    val newObjective = rt.stageObjectives[nextStage]
                    if (!newObjective.isNullOrBlank() && rt.questId.isNotBlank()) {
                        val step = dao.getQuestSteps(campaignId)
                            .firstOrNull { it.questId == rt.questId && it.status == "ACTIVE" }
                        if (step != null) {
                            dao.saveQuestStep(step.copy(text = newObjective, playerText = newObjective))
                        }
                    }
                }
                return EffectApplyOutcome(rt, curSheet, changedKeys = changed)
            }
            WorldEffectKind.APPLY_WORLD_MUTATION -> {
                val facEntityId = rt.factionBindings[effect.target] ?: effect.target
                val faction = dao.getFactions(campaignId).firstOrNull {
                    it.id == facEntityId || it.rosterId.equals(effect.target, ignoreCase = true) ||
                        it.name.equals(effect.target, ignoreCase = true)
                }
                if (faction != null) {
                    val prop = effect.value.trim().lowercase()
                    val standingDelta = if (prop == "influence") 0 else effect.amount
                    val influenceDelta = if (prop == "influence") effect.amount else 0
                    queuedMutations.add(
                        QueuedWorldMutation(
                            questId = rt.questId,
                            spec = WorldMutationSpec(
                                factionName = faction.name,
                                factionStandingDelta = standingDelta,
                                factionInfluenceDelta = influenceDelta
                            )
                        )
                    )
                } else if (effect.value.isNotBlank()) {
                    queuedMutations.add(
                        QueuedWorldMutation(
                            questId = rt.questId,
                            spec = WorldMutationSpec(worldFactText = effect.value)
                        )
                    )
                }
                return EffectApplyOutcome(rt, curSheet)
            }
            WorldEffectKind.REVEAL_CLUE -> {
                val target = effect.target.ifBlank { effect.value }.trim()
                val changed = mutableSetOf<String>()
                if (target.isNotBlank()) {
                    val flipped = repo.markClueFound(campaignId, target)
                    if (flipped != null) {
                        val key = flipped.rosterId.ifBlank { flipped.id }.lowercase()
                        changed.add("clue:$key")
                        if (syncCluesFoundCounterLocked(dao, campaignId, flagsObj, rt)) {
                            changed.add("counter:clues_found")
                        }
                    }
                }
                return EffectApplyOutcome(rt, curSheet, changedKeys = changed)
            }
            WorldEffectKind.END_EPISODE -> {
                if (rt.completed) {
                    return EffectApplyOutcome(rt, curSheet)
                }
                NestedFlagsCodec.setPendingFormalAccusation(flagsObj, "")
                NestedFlagsCodec.setPendingEpisodeStart(flagsObj, null)
                NestedFlagsCodec.setPendingEpisodeEncounter(flagsObj, null)
                WorldClockEngine.setRestPolicy(flagsObj, RestPolicy())
                val remainingEvents = WorldClockEngine.getScheduledEvents(flagsObj).filterNot { ev ->
                    ev.id in rt.scheduledEventIds || ev.id.startsWith("${rt.episodeId}_")
                }
                WorldClockEngine.setScheduledEvents(flagsObj, remainingEvents)
                val tier = OutcomeTier.parse(effect.value)
                rt = rt.copy(completed = true, resolvedOutcome = tier)

                val outcomeBlock = rt.outcomes[tier]
                // Apply ONLY OutcomeBlock.deltas (gainingFactionSlots/losingFactionSlots are narration metadata only!)
                if (outcomeBlock != null) {
                    for (delta in outcomeBlock.deltas) {
                        val sub = applyEffectLocked(
                            repo = repo,
                            campaignId = campaignId,
                            state = state,
                            flagsObj = flagsObj,
                            runtime = rt,
                            effect = delta.effect,
                            sheet = curSheet,
                            queuedMutations = queuedMutations
                        )
                        rt = sub.runtime
                        curSheet = sub.sheet
                    }
                }

                // Update Quest status + once-only QuestEntity reward payout (guarded by !quest.rewardGranted)
                if (rt.questId.isNotBlank()) {
                    val quest = dao.getQuests(campaignId).firstOrNull { it.id == rt.questId }
                    if (quest != null) {
                        val isWinOrPartial = tier == OutcomeTier.SUCCESS || tier == OutcomeTier.PARTIAL
                        val qStatus = if (isWinOrPartial) "DONE" else "FAILED"
                        var grantedNow = quest.rewardGranted
                        if (isWinOrPartial && !quest.rewardGranted) {
                            val rewardItemsList = runCatching {
                                val arr = JSONArray(quest.rewardItems)
                                (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { s -> s.isNotBlank() } }
                            }.getOrDefault(emptyList())
                            val hasAnyReward = quest.rewardXp > 0 || quest.rewardGold > 0 || rewardItemsList.isNotEmpty()
                            if (hasAnyReward) {
                                var updatedSheet = curSheet ?: repo.getCharacterSheet(campaignId) ?: CharacterSheet()
                                if (quest.rewardXp > 0) {
                                    updatedSheet = updatedSheet.copy(xp = updatedSheet.xp + quest.rewardXp)
                                }
                                if (quest.rewardGold > 0) {
                                    updatedSheet = updatedSheet.withGoldChange(quest.rewardGold)
                                }
                                val skin = repo.loadCampaignSkin(campaignId) ?: CampaignAliasResolver.getActiveSkin()
                                for (itemName in rewardItemsList) {
                                    if (StoryRepository.isCurrencyLikeItem(itemName, skin)) continue
                                    updatedSheet = updatedSheet.withItem(ItemEntry(itemName, 1))
                                }
                                repo.saveCharacterSheet(campaignId, updatedSheet)
                                curSheet = updatedSheet
                            }
                            grantedNow = true
                        }
                        dao.saveQuest(quest.copy(status = qStatus, rewardGranted = grantedNow))
                    }
                    dao.getQuestSteps(campaignId)
                        .filter { it.questId == rt.questId && it.status != "DONE" }
                        .forEach { step ->
                            val sStatus = if (tier == OutcomeTier.SUCCESS || tier == OutcomeTier.PARTIAL) "DONE" else "SKIPPED"
                            dao.saveQuestStep(step.copy(status = sStatus))
                        }
                }

                // Epilogue -> pendingMessages queue + journal LocationEvent (never using meta terms)
                val epilogueText = outcomeBlock?.let { rt.filledTexts[it.epilogueField.id] }
                    ?.takeIf { it.isNotBlank() }
                    ?: "The matter comes to a close."
                rt = rt.copy(pendingMessages = rt.pendingMessages + epilogueText)

                dao.saveLocationEvent(
                    LocationEventEntity(
                        id = "${campaignId}_ep_end_${UUID.randomUUID().toString().take(8)}",
                        campaignId = campaignId,
                        locationId = state.currentLocationId.ifBlank { rt.locationBindings.values.firstOrNull().orEmpty() },
                        day = state.day,
                        minute = state.minuteOfDay,
                        text = epilogueText,
                        source = "APP"
                    )
                )
                return EffectApplyOutcome(rt, curSheet, message = epilogueText)
            }
            WorldEffectKind.UNKNOWN -> {
                return EffectApplyOutcome(rt, curSheet)
            }
        }
    }

    private suspend fun syncCluesFoundCounterLocked(
        dao: StoryRepository,
        campaignId: String,
        flagsObj: JSONObject,
        runtime: EpisodeRuntimeState
    ): Boolean {
        if (runtime.clueIds.isEmpty()) return false
        val counters = WorldClockEngine.getWorldCounters(flagsObj)
        val idx = counters.indexOfFirst { it.key.equals("clues_found", ignoreCase = true) }
        if (idx < 0) return false
        val episodeClueSet = runtime.clueIds.toSet()
        val actualFound = dao.getClues(campaignId).count { it.id in episodeClueSet && it.found }
        val c = counters[idx]
        val clamped = actualFound.coerceIn(c.min, c.max)
        if (c.value != clamped) {
            counters[idx] = c.copy(value = clamped)
            WorldClockEngine.setWorldCounters(flagsObj, counters)
            return true
        }
        return false
    }

    /**
     * Resolves an incoming event's raw target string ONCE at dispatch entry via [EpisodeRuntimeState]
     * bindings (exact slot ID, bound entity ID, or exact display name) to a canonical slot ID.
     * Returns `""` if unresolved so no targeted rule can accidentally match.
     */
    private suspend fun resolveCanonicalTargetSlot(
        dao: StoryRepository,
        campaignId: String,
        runtime: EpisodeRuntimeState,
        rawTarget: String
    ): String {
        val needle = rawTarget.trim()
        if (needle.isBlank()) return ""

        // 1. Exact slot ID match across bindings
        runtime.castBindings.keys.firstOrNull { it.equals(needle, ignoreCase = true) }?.let { return it }
        runtime.locationBindings.keys.firstOrNull { it.equals(needle, ignoreCase = true) }?.let { return it }
        runtime.itemBindings.keys.firstOrNull { it.equals(needle, ignoreCase = true) }?.let { return it }
        runtime.factionBindings.keys.firstOrNull { it.equals(needle, ignoreCase = true) }?.let { return it }

        // 2. Exact bound entity ID match
        runtime.castBindings.entries.firstOrNull { it.value.equals(needle, ignoreCase = true) }?.let { return it.key }
        runtime.locationBindings.entries.firstOrNull { it.value.equals(needle, ignoreCase = true) }?.let { return it.key }
        runtime.itemBindings.entries.firstOrNull { it.value.equals(needle, ignoreCase = true) }?.let { return it.key }
        runtime.factionBindings.entries.firstOrNull { it.value.equals(needle, ignoreCase = true) }?.let { return it.key }

        // 3. Exact display name match against materialized bound entities
        val castEntityToSlot = runtime.castBindings.entries.associate { (k, v) -> v to k }
        dao.getNpcs(campaignId).firstOrNull {
            it.id in castEntityToSlot && it.name.equals(needle, ignoreCase = true)
        }?.let { return castEntityToSlot.getValue(it.id) }

        val locEntityToSlot = runtime.locationBindings.entries.associate { (k, v) -> v to k }
        dao.getLocations(campaignId).firstOrNull {
            it.id in locEntityToSlot && it.name.equals(needle, ignoreCase = true)
        }?.let { return locEntityToSlot.getValue(it.id) }

        val facEntityToSlot = runtime.factionBindings.entries.associate { (k, v) -> v to k }
        dao.getFactions(campaignId).firstOrNull {
            it.id in facEntityToSlot && it.name.equals(needle, ignoreCase = true)
        }?.let { return facEntityToSlot.getValue(it.id) }

        return ""
    }

    private val ACTION_WORD_REGEX = Regex("[a-z']+", RegexOption.IGNORE_CASE)
    private val SINGLE_NEGATION_WORDS = setOf("won't", "don't", "not", "never")

    /**
     * Matches whole-word / whole-phrase [keywords] against typed [rawText].
     * Uses a dedicated lightweight guard (distinct from [WorldClockEngine.isNegatedOrQuestion]):
     * rejects only questions ending in `?`, or a negation (`won't`, `don't`, `do not`, `not`,
     * `never`, `refuse to`) within 2 words immediately before the matched keyword.
     */
    private val REQUEST_QUESTION_REGEX = Regex(
        "^(?:can|could|would|will|may|might)\\s+(?:i|we|you|he|she|they)\\b|\\b(?:give|hand|pass|show|let)\\s+me\\b|\\bplease\\b",
        RegexOption.IGNORE_CASE
    )

    internal fun matchesActionKeywords(keywords: List<String>, rawText: String): Boolean {
        val trimmed = rawText.trim()
        if (keywords.isEmpty() || trimmed.isBlank()) return false
        if (trimmed.endsWith("?") && !REQUEST_QUESTION_REGEX.containsMatchIn(trimmed)) return false

        for (kw in keywords) {
            val clean = kw.trim()
            if (clean.isBlank()) continue
            val regex = Regex("\\b${Regex.escape(clean)}\\b", RegexOption.IGNORE_CASE)
            for (match in regex.findAll(trimmed)) {
                val prefix = trimmed.substring(0, match.range.first)
                val priorWords = ACTION_WORD_REGEX.findAll(prefix.lowercase()).map { it.value }.toList()
                val lastTwo = priorWords.takeLast(2)
                val lastThree = priorWords.takeLast(3)
                val hasSingleNegation = lastTwo.any { it in SINGLE_NEGATION_WORDS }
                val hasTwoWordNegation = (lastThree.size >= 2 && lastThree.takeLast(2) == listOf("do", "not")) ||
                    (lastThree.size >= 2 && lastThree.takeLast(2) == listOf("refuse", "to")) ||
                    (lastThree.size == 3 && lastThree.take(2) == listOf("do", "not")) ||
                    (lastThree.size == 3 && lastThree.take(2) == listOf("refuse", "to"))
                if (!hasSingleNegation && !hasTwoWordNegation) {
                    return true
                }
            }
        }
        return false
    }

    private fun ruleMatchesEvent(
        rule: Rule,
        event: EpisodeEvent,
        runtime: EpisodeRuntimeState,
        canonicalTargetSlot: String
    ): Boolean {
        if (rule.triggerFilter == EpisodeModuleCompiler.ANY_TRIGGER_FILTER) {
            return true
        }
        if (rule.trigger != event.triggerKind) return false

        return when (event) {
            is EpisodeEvent.PlayerAction -> {
                if (event.matchedRuleId.isNotBlank()) {
                    return rule.ruleId == event.matchedRuleId
                }
                val filterOk = when {
                    rule.triggerFilter.isNotBlank() -> rule.triggerFilter.equals(event.actionTag, ignoreCase = true)
                    rule.actionKeywords.isEmpty() -> true
                    else -> false
                }
                val keywordOk = event.rawText.isNotBlank() && matchesActionKeywords(rule.actionKeywords, event.rawText)
                val targetOk = rule.targetSlot.isBlank() ||
                    (canonicalTargetSlot.isNotBlank() && rule.targetSlot.equals(canonicalTargetSlot, ignoreCase = true))
                (filterOk || keywordOk) && targetOk
            }
            is EpisodeEvent.ClueFound -> {
                rule.triggerFilter.isBlank() ||
                    rule.triggerFilter.equals(event.clueId, ignoreCase = true)
            }
            is EpisodeEvent.RollResolved -> {
                rule.triggerFilter.isBlank() ||
                    rule.triggerFilter.equals(event.rollKey, ignoreCase = true)
            }
            is EpisodeEvent.LocationEntered -> {
                val slot = resolveLocationSlot(runtime, event.locationId) ?: event.locationId
                rule.triggerFilter.isBlank() ||
                    rule.triggerFilter.equals(slot, ignoreCase = true) ||
                    rule.triggerFilter.equals(event.locationId, ignoreCase = true)
            }
            is EpisodeEvent.NpcStateChanged -> {
                val slot = resolveCastSlot(runtime, event.npcId) ?: event.npcId
                rule.triggerFilter.isBlank() ||
                    rule.triggerFilter.equals(slot, ignoreCase = true) ||
                    rule.triggerFilter.equals(event.npcId, ignoreCase = true)
            }
            is EpisodeEvent.CombatEnded -> {
                val tag = when {
                    event.victory -> "VICTORY"
                    event.fled -> "FLED"
                    else -> "DEFEAT"
                }
                rule.triggerFilter.isBlank() || rule.triggerFilter.equals(tag, ignoreCase = true)
            }
            is EpisodeEvent.TimeAdvanced -> true
        }
    }

    private fun resolveCastSlot(runtime: EpisodeRuntimeState, idOrSlot: String): String? {
        if (idOrSlot.isBlank()) return null
        if (idOrSlot in runtime.castBindings) return idOrSlot
        return runtime.castBindings.entries.firstOrNull { it.value == idOrSlot }?.key
    }

    private fun resolveLocationSlot(runtime: EpisodeRuntimeState, idOrSlot: String): String? {
        if (idOrSlot.isBlank()) return null
        if (idOrSlot in runtime.locationBindings) return idOrSlot
        return runtime.locationBindings.entries.firstOrNull { it.value == idOrSlot }?.key
    }

    /**
     * True only when running a debuggable build (`ApplicationInfo.FLAG_DEBUGGABLE`).
     * Used to gate dev-only launcher & episode state inspector UI out of release builds.
     */
    fun isDebugBuild(context: android.content.Context): Boolean =
        (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0

    /**
     * Read-only diagnostic snapshot of an active (or completed) episode for the dev-only inspector screen.
     */
    data class EpisodeDebugSnapshot(
        val hasActiveEpisode: Boolean,
        val episodeId: String = "",
        val skeletonId: String = "",
        val isolationMode: String = "",
        val stage: String = "",
        val completed: Boolean = false,
        val resolvedOutcome: String = "",
        val currentDay: Int = 1,
        val currentMinuteOfDay: Int = 0,
        val formattedClock: String = "",
        val firedRuleIds: List<String> = emptyList(),
        val counters: List<WorldCounterState> = emptyList(),
        val castBindings: List<String> = emptyList(),
        val locationBindings: List<String> = emptyList(),
        val itemBindings: List<String> = emptyList(),
        val factionBindings: List<String> = emptyList(),
        val episodeFlags: Map<String, String> = emptyMap(),
        val scheduledEvents: List<ScheduledWorldEvent> = emptyList(),
        val pendingMessages: List<String> = emptyList(),
        val activeSeasonsCount: Int = 0,
        val worldSecretsCount: Int = 0
    ) {
        fun formatForDisplay(): String {
            if (!hasActiveEpisode) {
                return "No active episode on this campaign.\nClock: $formattedClock"
            }
            return buildString {
                appendLine("=== EPISODE ===")
                appendLine("Episode ID: $episodeId")
                appendLine("Skeleton:   $skeletonId")
                appendLine("Isolation:  $isolationMode")
                appendLine("Stage:      $stage")
                appendLine("Completed:  $completed${if (resolvedOutcome.isNotBlank()) " ($resolvedOutcome)" else ""}")
                appendLine("Clock:      $formattedClock (Day $currentDay, min $currentMinuteOfDay)")
                appendLine()
                appendLine("=== FIRED RULES (${firedRuleIds.size}) ===")
                if (firedRuleIds.isEmpty()) appendLine("(none)") else firedRuleIds.forEach { appendLine("- $it") }
                appendLine()
                appendLine("=== COUNTERS (${counters.size}) ===")
                if (counters.isEmpty()) appendLine("(none)") else counters.forEach { c ->
                    val rate = if (c.intervalMinutes > 0 && c.deltaPerInterval != 0) " [${if (c.deltaPerInterval > 0) "+" else ""}${c.deltaPerInterval}/${c.intervalMinutes}m]" else ""
                    appendLine("- ${c.key} = ${c.value} (${c.min}..${c.max})$rate")
                }
                appendLine()
                appendLine("=== SLOT BINDINGS ===")
                appendLine("Cast:")
                if (castBindings.isEmpty()) appendLine("  (none)") else castBindings.forEach { appendLine("  - $it") }
                appendLine("Locations:")
                if (locationBindings.isEmpty()) appendLine("  (none)") else locationBindings.forEach { appendLine("  - $it") }
                appendLine("Items:")
                if (itemBindings.isEmpty()) appendLine("  (none)") else itemBindings.forEach { appendLine("  - $it") }
                appendLine("Factions:")
                if (factionBindings.isEmpty()) appendLine("  (none)") else factionBindings.forEach { appendLine("  - $it") }
                appendLine()
                appendLine("=== EPISODE FLAGS (${episodeFlags.size}) ===")
                if (episodeFlags.isEmpty()) appendLine("(none)") else episodeFlags.forEach { (k, v) -> appendLine("- $k = $v") }
                appendLine()
                val upcoming = scheduledEvents.filter { !it.fired }
                appendLine("=== UPCOMING SCHEDULED EVENTS (${upcoming.size}/${scheduledEvents.size}) ===")
                if (scheduledEvents.isEmpty()) appendLine("(none)") else scheduledEvents.forEach { ev ->
                    val (d, m) = WorldClockEngine.dayAndMinuteFromAbsolute(ev.triggerAbsoluteMinute)
                    val st = if (ev.fired) "FIRED" else "PENDING"
                    appendLine("- [$st] ${ev.title} @ Day $d ${StoryRepository.formatClockTime(m)} (interrupts=${ev.interrupts})")
                }
                appendLine()
                appendLine("=== PENDING EPISODE MESSAGES (${pendingMessages.size}) ===")
                if (pendingMessages.isEmpty()) appendLine("(none)") else pendingMessages.forEach { appendLine("- $it") }
                appendLine()
                appendLine("=== WORLD ECOLOGY (DEV READ-ONLY) ===")
                appendLine("Active Faction Threads: $activeSeasonsCount | Known Room Secrets: $worldSecretsCount")
            }.trimEnd()
        }
    }

    /**
     * Strictly read-only diagnostic snapshot for the dev-only Episode State inspector.
     */
    suspend fun buildDebugSnapshot(
        repo: StoryRepository,
        campaignId: String
    ): EpisodeDebugSnapshot {
        val dao = repo
        val state = dao.getState(campaignId)
            ?: return EpisodeDebugSnapshot(hasActiveEpisode = false)
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrNull() ?: JSONObject()
        val formattedClock = "Day ${state.day}, ${StoryRepository.formatClockTime(state.minuteOfDay)}"
        val activeSeasonsCount = NestedFlagsCodec.getFactionSeasons(flagsObj).count { it.status == SeasonStatus.ACTIVE }
        val worldSecretsCount = NpcGossipEngine.getWorldSecrets(flagsObj).size
        val rt = NestedFlagsCodec.getActiveEpisode(flagsObj)
            ?: return EpisodeDebugSnapshot(
                hasActiveEpisode = false,
                currentDay = state.day,
                currentMinuteOfDay = state.minuteOfDay,
                formattedClock = formattedClock,
                activeSeasonsCount = activeSeasonsCount,
                worldSecretsCount = worldSecretsCount
            )

        val npcsById = dao.getNpcs(campaignId).associateBy { it.id }
        val locsById = dao.getLocations(campaignId).associateBy { it.id }
        val facsById = dao.getFactions(campaignId).associateBy { it.id }

        val castLines = rt.castBindings.entries.map { (slot, entityId) ->
            val npc = npcsById[entityId]
            val rtState = rt.npcStates[slot] ?: "ALIVE"
            val name = npc?.name ?: entityId
            val status = npc?.status ?: "?"
            val att = npc?.attitude ?: 0
            "$slot -> $name (state=$rtState, status=$status, att=$att)"
        }
        val locLines = rt.locationBindings.entries.map { (slot, entityId) ->
            val loc = locsById[entityId]
            val marker = if (entityId == state.currentLocationId) " [HERE]" else ""
            "$slot -> ${loc?.name ?: entityId}$marker"
        }
        val itemLines = rt.itemBindings.entries.map { (slot, name) -> "$slot -> $name" }
        val facLines = rt.factionBindings.entries.map { (slot, entityId) ->
            val fac = facsById[entityId]
            "$slot -> ${fac?.name ?: entityId} (standing=${fac?.standing ?: 0})"
        }

        return EpisodeDebugSnapshot(
            hasActiveEpisode = true,
            episodeId = rt.episodeId,
            skeletonId = rt.skeletonId,
            isolationMode = rt.isolationMode.name,
            stage = rt.stage,
            completed = rt.completed,
            resolvedOutcome = rt.resolvedOutcome?.name.orEmpty(),
            currentDay = state.day,
            currentMinuteOfDay = state.minuteOfDay,
            formattedClock = formattedClock,
            firedRuleIds = rt.firedRuleIds.sorted(),
            counters = WorldClockEngine.getWorldCounters(flagsObj),
            castBindings = castLines,
            locationBindings = locLines,
            itemBindings = itemLines,
            factionBindings = facLines,
            episodeFlags = rt.episodeFlags.toSortedMap(),
            scheduledEvents = WorldClockEngine.getScheduledEvents(flagsObj).sortedBy { it.triggerAbsoluteMinute },
            pendingMessages = rt.pendingMessages.toList(),
            activeSeasonsCount = activeSeasonsCount,
            worldSecretsCount = worldSecretsCount
        )
    }

    private fun prettifySlotName(slotId: String): String =
        slotId.split('_')
            .filter { it.isNotBlank() }
            .joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } }
}
