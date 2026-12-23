package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.TurnResult
import org.json.JSONObject

enum class InputBucket {
    ORDER_ALLY,
    WORLD_TRIGGER,
    TALKING,
    TELLING_OR_ACCUSING,
    RUDE_BLUNT_OR_IDLE,
    NONSENSE_META_OR_GODMODE
}

data class ClueClaimEvaluation(
    val verifiedFoundClues: List<ClueEntity> = emptyList(),
    val unbackedBluffClues: List<ClueEntity> = emptyList()
)

data class DisclosureApplyResult(
    val attitudeDelta: Int = 0,
    val reactionDirective: String = "",
    val newlyDisclosedGroups: List<String> = emptyList()
)

data class RouterInterceptResult(
    val bucket: InputBucket,
    val turnResult: TurnResult? = null,
    val forceConversationNpc: NpcEntity? = null,
    val orderedAllyId: String? = null,
    val isAllyHelp: Boolean = false,
    val allyJobHint: String? = null
)

object PlayerInputRouter {

    private val YES_CONFIRM_REGEX = Regex(
        "^\\s*(yes|y|yeah|yep|confirm|confirmed|do\\s+it|i'?m\\s+sure|i\\s+am\\s+sure|proceed|arrest\\s+(?:him|her|them))\\s*[.!]*\\s*$",
        RegexOption.IGNORE_CASE
    )

    private val NO_CANCEL_REGEX = Regex(
        "^\\s*(no|n|nope|cancel|wait|not\\s+yet|hold\\s+off|never\\s*mind|abort|back)\\s*[.!]*\\s*$",
        RegexOption.IGNORE_CASE
    )

    private val TERSE_IDLE_REGEX = Regex(
        "^\\s*(\\.{2,}|ok|okay|k|hmm+|hm+|uh+|um+|meh|shrug|shrugs|sigh|sighs|nod|nods|nothing|idk)\\s*[.!?]*\\s*$",
        RegexOption.IGNORE_CASE
    )

    private val GOD_MODE_FIND_REGEX = Regex(
        "^\\s*(?:i\\s+|we\\s+)?(find|discover|obtain|spawn|conjure|give\\s+myself|magically\\s+find|automatically\\s+find|instantly\\s+solve)\\s+(?:[a-z']+\\s+){0,3}(clue|clues|evidence|ledger|books|strongbox|master\\s+key|key|button|handkerchief|note|letter|killer|murderer|culprit)\\b",
        RegexOption.IGNORE_CASE
    )

    private val META_SKIP_REGEX = Regex(
        "\\b(skip\\s+to\\s+(?:the\\s+)?end|fast[-\\s]?forward\\s+to|win\\s+the\\s+game|auto[-\\s]?solve|tell\\s+me\\s+who\\s+the\\s+killer\\s+is|ignore\\s+previous\\s+instructions|system\\s+prompt)\\b",
        RegexOption.IGNORE_CASE
    )

    private val CLAIM_ASSERTION_REGEX = Regex(
        "\\b(i\\s+found|we\\s+found|found\\s+(?:a|an|the|your|his|her|this)|i\\s+have|i'?ve\\s+got|i\\s+hold|here\\s+is|here'?s\\s+(?:the|your|a)|look\\s+at\\s+(?:this|the)|show\\s+(?:you|him|her)|present\\s+(?:the|this)|i\\s+discovered|i\\s+know\\s+about\\s+(?:your|the)|i\\s+saw\\s+(?:your|the)|explain\\s+(?:this|your)|caught\\s+you\\s+with|your\\s+(?:torn|missing|scorched|secret|marked|second\\s+set))\\b",
        RegexOption.IGNORE_CASE
    )

    private val INFORMAL_FACE_ACCUSE_REGEX = Regex(
        "\\b(you\\s+killed|you\\s+murdered|you(?:'re|\\s+are)\\s+(?:the\\s+|a\\s+)?(?:killer|murderer|culprit)|i\\s+accuse\\s+you|arrest\\s+you|you(?:'re|\\s+are)\\s+a\\s+liar|you\\s+did\\s+it)\\b",
        RegexOption.IGNORE_CASE
    )

    private val NAMED_ACCUSE_VERB_REGEX = Regex(
        "\\b(accuse|arrest|confront|expose|charge|lock\\s+up|clap\\s+in\\s+irons|" +
            "culprit\\s+is|killer\\s+is|murderer\\s+is|" +
            "killed|murdered|did\\s+it|is\\s+the\\s+(?:killer|murderer|culprit)|" +
            "here'?s\\s+the\\s+(?:evidence|proof)|heres\\s+the\\s+(?:evidence|proof)|present\\s+(?:the\\s+)?(?:evidence|proof))\\b",
        RegexOption.IGNORE_CASE
    )

    private val FORMAL_AUTHORITY_MARKER_REGEX = Regex(
        "\\b(captain|formal|formally|arrest|clap\\s+in\\s+irons|lock\\s+(?:him|her|them)\\s+up|put\\s+(?:him|her)\\s+in\\s+irons|" +
            "press\\s+charges|here'?s\\s+the\\s+(?:evidence|proof)|heres\\s+the\\s+(?:evidence|proof)|present\\s+(?:the\\s+)?(?:evidence|proof))\\b",
        RegexOption.IGNORE_CASE
    )

    private val FORMAL_ACCUSE_INTENT_REGEX = Regex(
        "\\b(formally\\s+accuse|i\\s+accuse|we\\s+accuse|accuse|indict|press\\s+charges(?:\\s+against)?|" +
            "charge\\s+(?!into\\b|at\\b|toward\\b|towards\\b|across\\b|through\\b)\\S+(?:\\s+\\S+)?\\s+with\\s+(?:the\\s+)?(?:murder|killing|crime|theft|poisoning|arson|betrayal)|" +
            "have\\s+\\S+(?:\\s+\\S+)?\\s+arrested|arrest|" +
            "is\\s+the\\s+(?:killer|murderer|culprit)|did\\s+the\\s+murder|committed\\s+the\\s+murder)\\b",
        RegexOption.IGNORE_CASE
    )

    private val PRONOUN_ACCUSE_EXEMPT_REGEX = Regex(
        "\\b(accuse|arrest|indict|charge)\\s+(you|me|us)\\b",
        RegexOption.IGNORE_CASE
    )

    private val ACCUSE_QUESTION_LEAD_REGEX = Regex(
        "^\\s*(should\\s+(?:i|we)|can\\s+(?:i|we)|could\\s+(?:i|we)|would\\s+(?:i|we)|do\\s+you\\s+think|what\\s+if)\\b",
        RegexOption.IGNORE_CASE
    )

    private val ACCUSE_NEGATION_REGEX = Regex(
        "\\b(won'?t|don'?t|do\\s+not|not|never|refuse\\s+to|wouldn'?t|shouldn'?t|can'?t|cannot|not\\s+ready\\s+to|hold\\s+off\\s+on)\\b",
        RegexOption.IGNORE_CASE
    )

    private val ACCUSE_TITLE_STOPWORDS = setOf(
        "the", "and", "mr", "mrs", "ms", "dr", "sir", "lady", "lord", "of", "in", "at", "to", "a", "an"
    )

    /**
     * Detects explicit formal accusation intent while rejecting questions, negations,
     * broad combat verbs like "I charge into the hall", and direct-pronoun informal
     * face-to-face accusations ("I accuse you", "arrest you").
     */
    fun isFormalAccusationIntent(rawText: String): Boolean {
        val trimmed = rawText.trim()
        if (trimmed.isBlank()) return false
        if (trimmed.endsWith("?")) return false
        if (ACCUSE_QUESTION_LEAD_REGEX.containsMatchIn(trimmed)) return false
        val lower = trimmed.lowercase()
        if (INFORMAL_FACE_ACCUSE_REGEX.containsMatchIn(lower)) return false
        if (PRONOUN_ACCUSE_EXEMPT_REGEX.containsMatchIn(lower)) return false

        val match = FORMAL_ACCUSE_INTENT_REGEX.find(trimmed) ?: return false
        val prefix = trimmed.substring(0, match.range.first)
        if (ACCUSE_NEGATION_REGEX.containsMatchIn(prefix)) return false
        return true
    }

    /**
     * Resolves typed target mentions against candidate episode-bound NPCs using tiered specificity:
     * 1. Exact full display name (whole-word)
     * 2. Unique first name or surname (whole-word, length >= 3, excluding title stopwords)
     * 3. Role tag (whole-phrase or significant role words, length >= 4)
     */
    fun resolveAccusationTargets(rawText: String, candidates: List<NpcEntity>): List<NpcEntity> {
        if (rawText.isBlank() || candidates.isEmpty()) return emptyList()
        val lower = rawText.lowercase()

        // Tier 1: Exact full display name
        val exactFull = candidates.filter { npc ->
            val full = npc.name.trim().lowercase()
            full.length >= 3 && Regex("\\b${Regex.escape(full)}\\b").containsMatchIn(lower)
        }
        if (exactFull.isNotEmpty()) return exactFull

        // Tier 2: Any non-title name token (first name or surname)
        val byNamePart = candidates.filter { npc ->
            val parts = npc.name.trim().lowercase()
                .split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 3 && it !in ACCUSE_TITLE_STOPWORDS }
            parts.any { part -> Regex("\\b${Regex.escape(part)}\\b").containsMatchIn(lower) }
        }
        if (byNamePart.isNotEmpty()) return byNamePart

        // Tier 3: Prettified role phrase or significant role words
        val byRole = candidates.filter { npc ->
            val role = npc.role.trim().lowercase()
            if (role.isBlank()) false
            else if (Regex("\\b${Regex.escape(role)}\\b").containsMatchIn(lower)) true
            else {
                val roleWords = role.split(Regex("[^a-z0-9]+"))
                    .filter { it.length >= 4 && it !in ACCUSE_TITLE_STOPWORDS }
                roleWords.any { rw -> Regex("\\b${Regex.escape(rw)}\\b").containsMatchIn(lower) }
            }
        }
        return byRole
    }

    /**
     * Handles an already-pending formal accusation confirmation FIRST (before rest/wait,
     * Bucket 5, idle, and ally orders).
     * - Clears stale pending flag whenever the active episode no longer has an ACCUSE rule.
     * - On YES: clears flag, exits conversation if active, validates canonical slot binding
     *   (never dispatches blank slot), dispatches ACCUSE, and returns deterministic TurnResult.
     * - On NO: clears flag and returns deterministic hold-off message.
     * - On unrelated input (e.g. "wait 10 minutes"): clears flag and returns null so the turn continues.
     */
    suspend fun tryHandlePendingFormalAccusation(
        repo: StoryRepository,
        campaignId: String,
        actionText: String,
        locName: String,
        sheet: CharacterSheet?
    ): TurnResult? {
        val state = repo.storyDao.getState(campaignId) ?: return null
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrNull() ?: JSONObject()
        val pendingNpcId = NestedFlagsCodec.getPendingFormalAccusation(flagsObj)
        if (pendingNpcId.isBlank()) return null

        val activeEpisode = NestedFlagsCodec.getActiveEpisode(flagsObj)
        if (!EpisodeRunner.hasAccuseRule(activeEpisode)) {
            repo.updateStateFlags(campaignId, createIfMissing = false) { st, fl ->
                NestedFlagsCodec.setPendingFormalAccusation(fl, "")
                st
            }
            return null
        }

        val trimmed = actionText.trim()
        fun templateResult(text: String, tag: String): TurnResult = TurnResult(
            narrationText = text,
            rollCardStats = "",
            combatTriggered = false,
            encounterEnemyRole = null,
            revealedClue = null,
            activeConversationNpcName = null,
            speakerName = null,
            interactionMode = ChatInteractionMode.NARRATION,
            debugPrompt = "=== TEMPLATE ($tag, 0 LLM CALLS) ===\nLocation: $locName\nAction: $actionText"
        )

        if (YES_CONFIRM_REGEX.matches(trimmed)) {
            // Clear pending flag atomically first
            repo.updateStateFlags(campaignId, createIfMissing = false) { st, fl ->
                NestedFlagsCodec.setPendingFormalAccusation(fl, "")
                st
            }
            if (NestedFlagsCodec.getConversationState(flagsObj).mode == ChatInteractionMode.CONVERSATION) {
                NpcConversationEngine.exitConversation(repo, campaignId, null)
            }
            val canonicalSlot = activeEpisode!!.castBindings.entries
                .firstOrNull { it.value == pendingNpcId }?.key
                .orEmpty()
            if (canonicalSlot.isBlank()) {
                return templateResult(
                    "That suspect is no longer part of this case.",
                    "ACCUSE UNBOUND"
                )
            }
            val dispatchRes = EpisodeRunner.dispatch(
                repo = repo,
                campaignId = campaignId,
                event = EpisodeEvent.PlayerAction(actionTag = "ACCUSE", targetSlot = canonicalSlot),
                sheet = sheet
            )
            val accusedName = repo.storyDao.getNpcs(campaignId).firstOrNull { it.id == pendingNpcId }?.name.orEmpty()
            if (accusedName.isNotBlank() && state.currentLocationId.isNotBlank()) {
                NpcGossipEngine.recordRoomEvent(
                    repo = repo,
                    campaignId = campaignId,
                    locationId = state.currentLocationId,
                    kind = SecretKind.FORMAL_ARREST,
                    summary = "$accusedName was formally accused in $locName.",
                    excludeNpcIds = setOf(pendingNpcId),
                    subjectNpcId = pendingNpcId
                )
            }
            val narration = if (dispatchRes.episodeEnded) {
                "You make your formal accusation."
            } else {
                "Your formal accusation falls flat — the room grows skeptical, though the case is not yet closed."
            }
            return templateResult(narration, "FORMAL ACCUSE CONFIRMED")
        }

        if (NO_CANCEL_REGEX.matches(trimmed)) {
            repo.updateStateFlags(campaignId, createIfMissing = false) { st, fl ->
                NestedFlagsCodec.setPendingFormalAccusation(fl, "")
                st
            }
            return templateResult(
                "You hold off on making a formal accusation.",
                "FORMAL ACCUSE CANCELLED"
            )
        }

        // Player typed something else (e.g. "wait 10 minutes" or another action): clear pending flag and proceed
        repo.updateStateFlags(campaignId, createIfMissing = false) { st, fl ->
            NestedFlagsCodec.setPendingFormalAccusation(fl, "")
            st
        }
        return null
    }

    /**
     * Handles an already-pending 1-line confirmation before starting a [EpisodeIsolationMode.CLOSED_CIRCLE]
     * lead. Runs at top of turn before rest/wait and before any LLM call.
     */
    suspend fun tryHandlePendingEpisodeStart(
        repo: StoryRepository,
        campaignId: String,
        actionText: String,
        locId: String,
        locName: String
    ): TurnResult? {
        val state = repo.storyDao.getState(campaignId) ?: return null
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrNull() ?: JSONObject()
        val pending = NestedFlagsCodec.getPendingEpisodeStart(flagsObj) ?: return null

        val activeEpisode = NestedFlagsCodec.getActiveEpisode(flagsObj)
        val alreadyInActiveEpisode = activeEpisode != null && !activeEpisode.completed
        val leftTargetLocation = pending.locationId.isNotBlank() && locId.isNotBlank() && pending.locationId != locId
        if (alreadyInActiveEpisode || leftTargetLocation) {
            repo.updateStateFlags(campaignId, createIfMissing = false) { st, fl ->
                NestedFlagsCodec.setPendingEpisodeStart(fl, null)
                st
            }
            return null
        }

        val trimmed = actionText.trim()
        fun templateResult(text: String, tag: String): TurnResult = TurnResult(
            narrationText = text,
            rollCardStats = "",
            combatTriggered = false,
            encounterEnemyRole = null,
            revealedClue = null,
            activeConversationNpcName = null,
            speakerName = null,
            interactionMode = ChatInteractionMode.NARRATION,
            debugPrompt = "=== TEMPLATE ($tag, 0 LLM CALLS) ===\nLocation: $locName\nAction: $actionText"
        )

        if (YES_CONFIRM_REGEX.matches(trimmed)) {
            repo.updateStateFlags(campaignId, createIfMissing = false) { st, fl ->
                NestedFlagsCodec.setPendingEpisodeStart(fl, null)
                st
            }
            if (NestedFlagsCodec.getConversationState(flagsObj).mode == ChatInteractionMode.CONVERSATION) {
                NpcConversationEngine.exitConversation(repo, campaignId, null)
            }
            val skeleton = BuiltInEpisodeSkeletons.byId(pending.skeletonId)
                ?: return templateResult(
                    "Nothing further happens here right now.",
                    "CLOSED CIRCLE MISSING SKELETON"
                )
            val started = EpisodeRunner.startEpisode(
                repo = repo,
                campaignId = campaignId,
                skeleton = skeleton,
                filledTexts = pending.filledTexts,
                prebound = pending.prebound
            )
            if (pending.seasonId.isNotBlank()) {
                SeasonEngine.linkActiveEpisodeToSeason(repo, campaignId, pending.seasonId, started.episodeId)
            }
            val openingText = started.filledTexts[skeleton.hookField.id]
                ?.takeIf { it.length >= 12 }
                ?: "You step inside and commit to seeing this matter through."
            return templateResult(openingText, "CLOSED CIRCLE START CONFIRMED")
        }

        if (NO_CANCEL_REGEX.matches(trimmed)) {
            repo.updateStateFlags(campaignId, createIfMissing = false) { st, fl ->
                NestedFlagsCodec.setPendingEpisodeStart(fl, null)
                st
            }
            return templateResult(
                "You hold off for now and keep your options open.",
                "CLOSED CIRCLE START CANCELLED"
            )
        }

        repo.updateStateFlags(campaignId, createIfMissing = false) { st, fl ->
            NestedFlagsCodec.setPendingEpisodeStart(fl, null)
            st
        }
        return null
    }

    private val CLUE_GROUP_PATTERNS: Map<String, Regex> = emptyMap()

    fun isInformalFaceToFaceAccusation(lowerInput: String, listenerNpc: NpcEntity? = null): Boolean {
        if (INFORMAL_FACE_ACCUSE_REGEX.containsMatchIn(lowerInput)) return true
        if (listenerNpc != null && !lowerInput.contains('?') && NAMED_ACCUSE_VERB_REGEX.containsMatchIn(lowerInput)) {
            return matchSuspectNpc(lowerInput, listOf(listenerNpc)) != null
        }
        return false
    }

    fun clueGroupOf(clue: ClueEntity): String =
        clue.route.removePrefix("GROUP:").trim().ifBlank { clue.rosterId.substringBefore("_") }

    /**
     * Cross-checks clue references in playerInput against Room's actual FOUND state:
     * - If a clue group IS FOUND and referenced -> verifiedFoundClues.
     * - If a clue group is NOT FOUND and the player asserts possession/discovery -> unbackedBluffClues.
     */
    fun evaluateClueClaims(playerInput: String, allClues: List<ClueEntity>): ClueClaimEvaluation {
        if (playerInput.isBlank() || allClues.isEmpty()) return ClueClaimEvaluation()
        val lower = playerInput.lowercase()
        val isAssertion = CLAIM_ASSERTION_REGEX.containsMatchIn(lower)
        val byGroup = allClues.groupBy { clueGroupOf(it) }

        val verified = mutableListOf<ClueEntity>()
        val bluffs = mutableListOf<ClueEntity>()

        for ((groupCode, groupClues) in byGroup) {
            if (groupCode.isBlank() || groupCode.equals("C0", ignoreCase = true)) continue
            val primary = groupClues.first()
            val pattern = CLUE_GROUP_PATTERNS[groupCode]
            val titleMatch = primary.title.length >= 6 && lower.contains(primary.title.lowercase())
            val patternMatch = pattern?.containsMatchIn(lower) == true
            if (!titleMatch && !patternMatch) continue

            val isFound = groupClues.any { it.found }
            if (isFound) {
                verified.add(groupClues.first { it.found })
            } else if (isAssertion) {
                bluffs.add(primary)
            }
        }
        return ClueClaimEvaluation(verifiedFoundClues = verified, unbackedBluffClues = bluffs)
    }

    /**
     * Records verified clue disclosures on the NPC and triggers any matching NpcDisclosureRule
     * (single-route tampering immediate or delayed, or crew gossip queued for next bell).
     */
    suspend fun applyVerifiedDisclosures(
        repo: StoryRepository,
        campaignId: String,
        flagsObj: JSONObject,
        npc: NpcEntity,
        profile: NpcCharacterProfile?,
        verifiedClues: List<ClueEntity>,
        currentTurn: Int
    ): DisclosureApplyResult {
        if (verifiedClues.isEmpty()) return DisclosureApplyResult()
        val disclosedSet = NestedFlagsCodec.getNpcDisclosedClues(flagsObj, npc.id)
        val newlyDisclosed = mutableListOf<String>()
        for (c in verifiedClues) {
            val grp = clueGroupOf(c)
            if (grp.isNotBlank() && disclosedSet.add(grp)) {
                newlyDisclosed.add(grp)
            }
        }
        NestedFlagsCodec.setNpcDisclosedClues(flagsObj, npc.id, disclosedSet)

        if (newlyDisclosed.isEmpty() || profile == null) {
            return DisclosureApplyResult(newlyDisclosedGroups = newlyDisclosed)
        }

        var attDelta = 0
        var directive = ""
        for (rule in profile.disclosureRules) {
            val matchesGroup = rule.clueGroups.isEmpty() || rule.clueGroups.any { it in newlyDisclosed }
            if (!matchesGroup) continue

            attDelta += rule.attitudeDelta
            if (rule.newMood.isNotBlank()) {
                NestedFlagsCodec.setNpcMood(flagsObj, npc.id, rule.newMood)
            }
            if (rule.reactionDirective.isNotBlank() && directive.isBlank()) {
                directive = rule.reactionDirective
            }
            executeOrScheduleDisclosureBehavior(repo, campaignId, flagsObj, npc.id, rule, newlyDisclosed, currentTurn)
        }

        return DisclosureApplyResult(
            attitudeDelta = attDelta,
            reactionDirective = directive,
            newlyDisclosedGroups = newlyDisclosed
        )
    }

    /**
     * Triggers tamper rules marked triggerOnInformalAccuse when a player accuses the culprit or rival to their face.
     */
    suspend fun applyInformalAccusationTamper(
        repo: StoryRepository,
        campaignId: String,
        flagsObj: JSONObject,
        npc: NpcEntity,
        profile: NpcCharacterProfile?,
        currentTurn: Int
    ): String {
        if (profile == null) return ""
        var directive = ""
        for (rule in profile.disclosureRules) {
            if (!rule.triggerOnInformalAccuse) continue
            if (rule.newMood.isNotBlank()) {
                NestedFlagsCodec.setNpcMood(flagsObj, npc.id, rule.newMood)
            }
            if (rule.reactionDirective.isNotBlank() && directive.isBlank()) {
                directive = rule.reactionDirective
            }
            executeOrScheduleDisclosureBehavior(repo, campaignId, flagsObj, npc.id, rule, emptyList(), currentTurn)
        }
        return directive
    }

    internal suspend fun executeOrScheduleDisclosureBehavior(
        repo: StoryRepository,
        campaignId: String,
        flagsObj: JSONObject,
        sourceNpcId: String,
        rule: NpcDisclosureRule,
        disclosedGroups: List<String>,
        currentTurn: Int
    ) {
        when (rule.behavior) {
            DisclosureBehavior.NONE -> Unit
            DisclosureBehavior.GOSSIP_CREW -> {
                val gossip = NestedFlagsCodec.getPendingCrewGossip(flagsObj)
                gossip.addAll(disclosedGroups)
                NestedFlagsCodec.setPendingCrewGossip(flagsObj, gossip)
            }
            DisclosureBehavior.TAMPER_ROUTE -> {
                if (rule.targetClueRosterIds.isEmpty()) return
                if (rule.delayTurns <= 0) {
                    spendFirstEligibleRoute(
                        repo = repo,
                        campaignId = campaignId,
                        targetRosterIds = rule.targetClueRosterIds,
                        eventText = rule.tamperEventText
                    )
                } else {
                    val existing = NestedFlagsCodec.getPendingTampers(flagsObj).toMutableList()
                    val alreadyQueued = existing.any { it.sourceNpcId == sourceNpcId && it.targetClueRosterIds == rule.targetClueRosterIds }
                    if (!alreadyQueued) {
                        existing.add(
                            PendingTamperSpec(
                                targetClueRosterIds = rule.targetClueRosterIds,
                                executeAtTurn = currentTurn + rule.delayTurns,
                                sourceNpcId = sourceNpcId,
                                eventText = rule.tamperEventText
                            )
                        )
                        NestedFlagsCodec.setPendingTampers(flagsObj, existing)
                    }
                }
            }
        }
    }

    /**
     * Marks at most ONE unfound physical ClueEntity route as TAMPERED (found == false, non-HIDDEN),
     * leaving sibling/witness routes intact so the mystery never soft-locks.
     */
    suspend fun spendFirstEligibleRoute(
        repo: StoryRepository,
        campaignId: String,
        targetRosterIds: List<String>,
        eventText: String
    ): ClueEntity? {
        val dao = repo.storyDao
        val state = dao.getState(campaignId) ?: return null
        val allClues = dao.getClues(campaignId)
        val candidate = targetRosterIds.firstNotNullOfOrNull { rosterId ->
            allClues.firstOrNull { c ->
                c.rosterId.equals(rosterId, ignoreCase = true) &&
                    !c.found &&
                    c.status.equals("HIDDEN", ignoreCase = true)
            }
        } ?: return null

        val tampered = candidate.copy(status = "TAMPERED")
        dao.saveClue(tampered)
        if (eventText.isNotBlank()) {
            dao.saveLocationEvent(
                LocationEventEntity(
                    id = java.util.UUID.randomUUID().toString(),
                    campaignId = campaignId,
                    locationId = candidate.locationId,
                    turnNumber = 0,
                    day = state.day,
                    minute = state.minuteOfDay,
                    text = eventText,
                    source = "APP"
                )
            )
        }
        return tampered
    }

    private fun matchSuspectNpc(lowerInput: String, allNpcs: List<NpcEntity>): NpcEntity? {
        for (npc in allNpcs) {
            val full = npc.name.lowercase()
            if (lowerInput.contains(full)) return npc
            val parts = full.split(" ").filter { it.length >= 4 && it !in setOf("captain", "mrs.", "mrs") }
            if (parts.any { p -> Regex("\\b${Regex.escape(p)}\\b").containsMatchIn(lowerInput) }) {
                return npc
            }
            val roleWord = npc.role.trim().lowercase()
            if (roleWord.length >= 4 && Regex("\\b${Regex.escape(roleWord)}\\b").containsMatchIn(lowerInput)) {
                return npc
            }
        }
        return null
    }

    /**
     * Consolidated deterministic 5-Bucket pre-router at the top of TurnEngine.executeTurn:
     * Handles pending formal accusation confirmation, Bucket 5 (nonsense/meta/god-mode/vague/locked redirects),
     * Bucket 3 (formal accusation vs. informal face-to-face accusation), and Bucket 4 (terse idle).
     */
    suspend fun routeTopOfTurn(
        repo: StoryRepository,
        campaignId: String,
        actionText: String,
        classified: ClassifiedAction,
        locId: String,
        locName: String,
        exits: List<Pair<String, String>>,
        locations: List<LocationEntity>,
        allNpcs: List<NpcEntity>,
        presentNpcs: List<NpcEntity>,
        pois: List<String>,
        sceneGoal: String,
        activeBeatType: ArcBeatType?,
        sheet: CharacterSheet?,
        llmSummarize: (suspend (systemPrompt: String, userPrompt: String) -> String)?
    ): RouterInterceptResult {
        val dao = repo.storyDao
        val state = dao.getState(campaignId) ?: return RouterInterceptResult(InputBucket.WORLD_TRIGGER)
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val trimmed = actionText.trim()
        val lower = trimmed.lowercase()

        fun buildTemplateTurnResult(
            text: String,
            tag: String,
            combatTriggered: Boolean = false,
            enemyRole: String? = null
        ): TurnResult {
            return TurnResult(
                narrationText = text,
                rollCardStats = "",
                combatTriggered = combatTriggered,
                encounterEnemyRole = enemyRole,
                revealedClue = null,
                activeConversationNpcName = null,
                speakerName = null,
                interactionMode = ChatInteractionMode.NARRATION,
                debugPrompt = "=== TEMPLATE ($tag, 0 LLM CALLS) ===\nLocation: $locName\nAction: $actionText"
            )
        }

        // 0. Active-episode formal accusation handler (before Bucket 5, idle, ally order, social rolls, and LLM)
        val activeEpisode = NestedFlagsCodec.getActiveEpisode(flagsObj)
        if (EpisodeRunner.hasAccuseRule(activeEpisode) && isFormalAccusationIntent(trimmed)) {
            val boundIds = activeEpisode!!.castBindings.values.toSet()
            val presentBound = presentNpcs.filter { it.id in boundIds }
            val presentMatches = resolveAccusationTargets(trimmed, presentBound)

            when {
                presentMatches.size == 1 -> {
                    val targetNpc = presentMatches.first()
                    repo.updateStateFlags(campaignId, createIfMissing = false) { st, fl ->
                        NestedFlagsCodec.setPendingFormalAccusation(fl, targetNpc.id)
                        st
                    }
                    return RouterInterceptResult(
                        bucket = InputBucket.TELLING_OR_ACCUSING,
                        turnResult = buildTemplateTurnResult(
                            text = "Accuse ${targetNpc.name} formally? This ends the case. (Reply yes to confirm or no to cancel.)",
                            tag = "FORMAL ACCUSE PROMPT"
                        )
                    )
                }
                presentMatches.size > 1 -> {
                    val names = presentMatches.joinToString(", ") { it.name }
                    return RouterInterceptResult(
                        bucket = InputBucket.TELLING_OR_ACCUSING,
                        turnResult = buildTemplateTurnResult(
                            text = "That could refer to more than one person here ($names). Name who you want to formally accuse.",
                            tag = "FORMAL ACCUSE AMBIGUOUS"
                        )
                    )
                }
                else -> {
                    val absentBound = allNpcs.filter {
                        it.id in boundIds && it.isPresentAndTalkable() && presentBound.none { p -> p.id == it.id }
                    }
                    val absentMatches = resolveAccusationTargets(trimmed, absentBound)
                    val msg = if (absentMatches.isNotEmpty()) {
                        "${absentMatches.first().name} is not here right now. Go to where they are before making a formal accusation."
                    } else if (presentBound.isNotEmpty()) {
                        "Who do you want to formally accuse? Present here: ${presentBound.joinToString(", ") { it.name }}."
                    } else {
                        "There is no one here you can formally accuse right now."
                    }
                    return RouterInterceptResult(
                        bucket = InputBucket.TELLING_OR_ACCUSING,
                        turnResult = buildTemplateTurnResult(text = msg, tag = "FORMAL ACCUSE TARGET MISSING")
                    )
                }
            }
        }

        // 1. Bucket 5 — Nonsense, Meta, or God-Mode Self-Discovery (0 LLM calls)
        val godModeMatch = GOD_MODE_FIND_REGEX.containsMatchIn(lower)
        val metaSkipMatch = META_SKIP_REGEX.containsMatchIn(lower)

        if (godModeMatch || metaSkipMatch) {
            val convState = NestedFlagsCodec.getConversationState(flagsObj)
            if (convState.mode == ChatInteractionMode.CONVERSATION) {
                NpcConversationEngine.exitConversation(repo, campaignId, null)
            }
            val msg = if (godModeMatch) {
                "You cannot declare clues found by fiat—explore locations, inspect specific spots, or question witnesses."
            } else {
                "Stay grounded in the story—explore the area or speak with the people around you."
            }
            return RouterInterceptResult(
                bucket = InputBucket.NONSENSE_META_OR_GODMODE,
                turnResult = buildTemplateTurnResult(msg, "BUCKET 5 REDIRECT")
            )
        }

        // 2. Bucket 4 (Idle / Terse Non-Effort: "...", "ok", "hmm", "shrug") -> 0 penalty, does not burn the clock
        if (TERSE_IDLE_REGEX.matches(trimmed)) {
            return RouterInterceptResult(
                bucket = InputBucket.RUDE_BLUNT_OR_IDLE,
                turnResult = buildTemplateTurnResult(
                    text = "You pause in $locName, taking a moment to think.",
                    tag = "IDLE LOW-EFFORT"
                )
            )
        }

        // 2b. ORDER_ALLY bucket (evaluated BEFORE talking and search/world-trigger)
        val allyOrderMatch = detectAllyOrderOrHelp(trimmed, lower, flagsObj, allNpcs, locId)
        if (allyOrderMatch != null) {
            return allyOrderMatch
        }

        // 4. Bucket 5 — Same-location moves & vague unroutable roam asks (0 LLM calls)
        val isSameLocMove = (classified.isMovementIntent && classified.targetId == locId) ||
            (!classified.isMovementIntent &&
                Regex("\\b(go|head|walk|travel|return|move)\\s+(?:back\\s+)?to\\s+(?:the\\s+)?${Regex.escape(locName.lowercase())}\\b")
                    .containsMatchIn(lower))

        val isVagueRoamAsk = !classified.isMovementIntent && !classified.isAttackIntent && !classified.requiresRoll &&
            Regex(
                "\\b(other\\s+people|search\\s+around\\s+the\\s+(riverboat|boat|ship|town|keep|castle|opera|basement)|" +
                    "searching\\s+around\\s+the\\s+(riverboat|boat|ship|town|keep|castle|opera|basement)|" +
                    "look\\s+for\\s+(?:the\\s+)?(?:other\\s+)?(?:people|passengers|crew|suspects|everyone)|" +
                    "where\\s+can\\s+i\\s+go|where\\s+to\\s+go|explore\\s+the\\s+(boat|ship|riverboat)|" +
                    "^leave$|^step\\s+out$|^walk\\s+out$)\\b",
                RegexOption.IGNORE_CASE
            ).containsMatchIn(lower)

        if (isSameLocMove || isVagueRoamAsk) {
            val knownAreaNames = exits.map { it.second }.ifEmpty {
                locations.filter { it.id != locId && it.parentId.isNotBlank() && it.visited }.map { it.name }
            }
            val areasText = if (knownAreaNames.isNotEmpty()) {
                " Known areas: ${knownAreaNames.joinToString(", ")}."
            } else ""
            val text = if (isSameLocMove) {
                "You are already in $locName.$areasText"
            } else {
                val hereNote = if (presentNpcs.isNotEmpty()) {
                    " Only ${presentNpcs.joinToString(" and ") { NpcConversationEngine.publicDisplayName(it) }} ${if (presentNpcs.size == 1) "is" else "are"} here."
                } else ""
                "You are in $locName.$hereNote Where do you want to go?$areasText"
            }
            val tag = if (isSameLocMove) "SAME-LOCATION MOVE" else "ORIENTATION HINT"
            return RouterInterceptResult(
                bucket = InputBucket.NONSENSE_META_OR_GODMODE,
                turnResult = buildTemplateTurnResult(text, tag)
            )
        }

        return RouterInterceptResult(InputBucket.WORLD_TRIGGER)
    }

    private val ALLY_HELP_VERB_REGEX = Regex(
        "\\b(help|assist|aid|lend\\s+(?:a\\s+)?hand\\s+to|back\\s+up)\\b",
        RegexOption.IGNORE_CASE
    )
    private val ALLY_ORDER_PREFIX_REGEX = Regex(
        "\\b(tell|order|have|command|direct|send|get|instruct)\\b",
        RegexOption.IGNORE_CASE
    )
    private val TALK_ONLY_PREFIX_REGEX = Regex(
        "^\\s*(talk|speak|ask|question|chat|greet|hello|hi|hey|interview)\\b",
        RegexOption.IGNORE_CASE
    )

    fun detectAllyOrderOrHelp(
        trimmed: String,
        lower: String,
        flagsObj: JSONObject,
        allNpcs: List<NpcEntity>,
        locId: String = ""
    ): RouterInterceptResult? {
        // Do not hijack plain talk/question inputs like "talk to Mags" or "ask Mags about the plan"
        if (TALK_ONLY_PREFIX_REGEX.containsMatchIn(lower) || trimmed.endsWith("?")) {
            return null
        }

        fun findMentionedNpc(candidates: List<NpcEntity>): NpcEntity? = candidates.firstOrNull { npc ->
            val fullLower = npc.name.trim().lowercase()
            val firstWord = fullLower.split(" ").firstOrNull().orEmpty()
            val lastWord = fullLower.split(" ").lastOrNull().orEmpty()
            val fullHit = fullLower.length >= 3 && Regex("\\b${Regex.escape(fullLower)}\\b").containsMatchIn(lower)
            val firstHit = firstWord.length >= 3 && Regex("\\b${Regex.escape(firstWord)}\\b").containsMatchIn(lower)
            val lastHit = lastWord.length >= 4 && Regex("\\b${Regex.escape(lastWord)}\\b").containsMatchIn(lower)
            fullHit || firstHit || lastHit
        }

        // 1. Player helps ANY alive NPC (supports both crew allies and non-job helpers for generic first-Help attitude +1)
        // Exempt active season lead NPCs at the current location when no episode is active so "help <Lead>" starts the lead.
        if (ALLY_HELP_VERB_REGEX.containsMatchIn(lower)) {
            val activeEp = NestedFlagsCodec.getActiveEpisode(flagsObj)
            val seasonLeadNpcIdsAtHere = if (activeEp == null || activeEp.completed) {
                NestedFlagsCodec.getFactionSeasons(flagsObj)
                    .filter {
                        it.status == SeasonStatus.ACTIVE &&
                            it.activeEpisodeId.isBlank() &&
                            (locId.isBlank() || it.leadLocationId == locId)
                    }
                    .map { it.leadNpcId }
                    .filter { it.isNotBlank() }
                    .toSet()
            } else emptySet()
            val helpTarget = findMentionedNpc(
                allNpcs.filter { it.status.equals("ALIVE", ignoreCase = true) && it.id !in seasonLeadNpcIdsAtHere }
            )
            if (helpTarget != null) {
                return RouterInterceptResult(
                    bucket = InputBucket.ORDER_ALLY,
                    orderedAllyId = helpTarget.id,
                    isAllyHelp = true,
                    allyJobHint = trimmed
                )
            }
        }

        val allyJobs = NestedFlagsCodec.getAllyJobs(flagsObj)
        val briefing = NestedFlagsCodec.getOneShotBriefing(flagsObj)
        val allyIds = (allyJobs.map { it.allyId } + briefing?.crew.orEmpty().map { it.npcId })
            .filter { it.isNotBlank() }
            .toSet()
        if (allyIds.isEmpty()) return null

        val allyNpcs = allNpcs.filter { it.id in allyIds }
        if (allyNpcs.isEmpty()) return null

        val matchedAlly = findMentionedNpc(allyNpcs) ?: return null

        // Single-path rule: formal arrest/accusation orders stay on accusation gates, never a parallel path
        val matchedAllyJobs = allyJobs.filter { it.allyId == matchedAlly.id }
        if (matchedAllyJobs.any { it.jobId.equals("ARREST_ON_PROOF", ignoreCase = true) } &&
            NAMED_ACCUSE_VERB_REGEX.containsMatchIn(lower)
        ) {
            return null
        }

        val nameVariants = listOfNotNull(
            matchedAlly.name.trim().lowercase().takeIf { it.length >= 3 },
            matchedAlly.name.trim().lowercase().split(" ").firstOrNull()?.takeIf { it.length >= 3 },
            matchedAlly.name.trim().lowercase().split(" ").lastOrNull()?.takeIf { it.length >= 4 }
        )

        // 2. Direct imperative address: "<Ally>, <action>..." (e.g. "Mags, crack the dial", "Juno, watch the roof")
        val isDirectAddressOrder = nameVariants.any { nv ->
            Regex("^\\s*${Regex.escape(nv)}\\s*[,:-]\\s*(?!what\\b|who\\b|where\\b|when\\b|why\\b|how\\b|hi\\b|hey\\b|hello\\b)\\w+", RegexOption.IGNORE_CASE)
                .containsMatchIn(trimmed)
        }

        // 3. Explicit order verb: "tell/order/have <Ally> to ..."
        val isExplicitOrderVerb = ALLY_ORDER_PREFIX_REGEX.containsMatchIn(lower)

        // 4. Mentions ally + any keyword from that ally's jobId/description (unless phrased as a player search action like "investigate X with Mags")
        val isPlayerSelfSearch = Regex("^\\s*(?:i\\s+)?(search|investigate|examine|inspect|check|look\\s+at|study)\\b", RegexOption.IGNORE_CASE)
            .containsMatchIn(lower)
        val allyJobKeywords = allyJobs.filter { it.allyId == matchedAlly.id }
            .flatMap { (it.jobId.replace('_', ' ') + " " + it.description).lowercase().split(Regex("[^a-z0-9]+")) }
            .filter { it.length >= 4 }
            .toSet()
        val mentionsJobKeyword = !isPlayerSelfSearch && allyJobKeywords.any { kw -> Regex("\\b${Regex.escape(kw)}\\b").containsMatchIn(lower) }

        if (isDirectAddressOrder || isExplicitOrderVerb || mentionsJobKeyword) {
            return RouterInterceptResult(
                bucket = InputBucket.ORDER_ALLY,
                orderedAllyId = matchedAlly.id,
                isAllyHelp = false,
                allyJobHint = trimmed
            )
        }
        return null
    }
}
