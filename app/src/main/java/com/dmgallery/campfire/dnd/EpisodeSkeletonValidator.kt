package com.dmgallery.campfire

// =========================================================================
// Step 2b (Stage 4): EpisodeSkeletonValidator
// Pure Kotlin validator — zero Room, Android, or LLM dependencies.
// (a) Bounded optimistic BFS solvability walk (MAX_VISITED_STATES = 4096)
// (b) Gate & leak rules scoped strictly to SPOKEN fields & seeded beliefs
// =========================================================================

data class SkeletonValidationResult(
    val valid: Boolean,
    val errors: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
    val witnessTrace: List<String> = emptyList(),
    val statesExplored: Int = 0
)

data class LeakViolation(
    val fieldId: String,
    val reason: String
)

object EpisodeSkeletonValidator {

    const val MAX_VISITED_STATES = 4096

    private val CONTENT_STOPWORDS = setOf(
        "the", "and", "for", "that", "this", "with", "from", "into", "about", "have", "has", "had",
        "was", "were", "are", "been", "being", "will", "would", "could", "should", "they", "them",
        "their", "there", "here", "what", "when", "where", "which", "while", "your", "you", "our",
        "out", "off", "over", "under", "just", "very", "more", "some", "only", "also", "than", "then",
        "who", "whom", "whose", "but", "not", "all", "any", "can", "did", "does", "his", "her", "she",
        "him", "its", "one", "two", "now", "before", "after", "until", "near", "right"
    )

    private val WORD_REGEX = Regex("[a-z0-9]+", RegexOption.IGNORE_CASE)

    /**
     * Full validation: structural references + solvability walk + gate/leak rules.
     */
    fun validate(
        skeleton: EpisodeSkeleton,
        filledTexts: Map<String, String> = emptyMap()
    ): SkeletonValidationResult {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        // 1. Structural & reference checks
        errors.addAll(checkSkeletonReferences(skeleton))
        val compiled = EpisodeModuleCompiler.compile(skeleton, startAbsoluteMinute = 0)
        errors.addAll(compiled.referenceErrors)
        warnings.addAll(compiled.warnings)

        if (OutcomeTier.SUCCESS !in skeleton.outcomes) {
            errors.add("Skeleton '${skeleton.skeletonId}' must declare an OutcomeTier.SUCCESS outcome block.")
        }
        for (kf in skeleton.knowledgeFacts) {
            if (kf.gate.kind == GateKind.ITEM) {
                errors.add("KnowledgeFact '${kf.factId}' uses ITEM gate which is not yet supported by FactRevealCondition.")
            }
        }

        // 2. Gate & leak rules (scoped to SPOKEN fields, seeded beliefs, and hidden-attribute metadata)
        val leakViolations = validateGateAndLeakRules(skeleton, filledTexts)
        errors.addAll(leakViolations.map { "[${it.fieldId}] ${it.reason}" })

        // 3. Solvability walk (bounded optimistic BFS)
        val solvability = checkSolvability(skeleton, compiled)
        errors.addAll(solvability.errors)
        warnings.addAll(solvability.warnings)

        return SkeletonValidationResult(
            valid = errors.isEmpty(),
            errors = errors.distinct(),
            warnings = warnings.distinct(),
            witnessTrace = solvability.witnessTrace,
            statesExplored = solvability.statesExplored
        )
    }

    // ------------------------------------------------------------------ (a) Solvability BFS

    private data class AbstractState(
        val stage: String,
        val currentLocation: String,
        val visitedLocations: Set<String>,
        val unlockedLocations: Set<String>,
        val foundClues: Set<String>,
        val heldItems: Set<String>,
        val passedRolls: Set<String>,
        val flags: Map<String, String>,
        val npcStates: Map<String, String>,
        val npcAttitudes: Map<String, Int>,
        val counters: Map<String, Int>,
        val firedOnceRules: Set<String>,
        val helpedNpcs: Set<String>,
        val firedScheduledEvents: Set<String>
    )

    private data class QueueNode(
        val state: AbstractState,
        val trace: List<String>
    )

    /**
     * Bounded optimistic BFS from episode start to any rule emitting `END_EPISODE(SUCCESS)`.
     *
     * Explicit limits:
     * - Optimistic on dice & combat (assumes ROLL gates and COMBAT_ENDED(VICTORY) can be won).
     * - Bounded to [MAX_VISITED_STATES] (4096) abstract states to guarantee fast termination.
     * - Proves structural reachability, not difficulty balance or prose quality.
     */
    fun checkSolvability(
        skeleton: EpisodeSkeleton,
        compiled: CompiledEpisodeSpec = EpisodeModuleCompiler.compile(skeleton, startAbsoluteMinute = 0)
    ): SkeletonValidationResult {
        val rules = compiled.compiledRules
        val hasSuccessRule = rules.any { r ->
            r.effects.any { it.kind == WorldEffectKind.END_EPISODE && OutcomeTier.parse(it.value) == OutcomeTier.SUCCESS }
        }
        if (!hasSuccessRule) {
            return SkeletonValidationResult(
                valid = false,
                errors = listOf("Unsolvable: no compiled rule can emit END_EPISODE(SUCCESS)."),
                statesExplored = 0
            )
        }

        val initialUnlocked = skeleton.locationSlots.filter { !it.initiallyLocked }.map { it.slotId }.toSet()
        val startLoc = skeleton.locationSlots.firstOrNull { !it.initiallyLocked }?.slotId
            ?: skeleton.locationSlots.firstOrNull()?.slotId.orEmpty()
        if (startLoc.isBlank()) {
            return SkeletonValidationResult(
                valid = false,
                errors = listOf("Unsolvable: skeleton has no locationSlots."),
                statesExplored = 0
            )
        }

        // Adjacency map (undirected graph over connectedTo)
        val adjacency = HashMap<String, MutableSet<String>>()
        for (loc in skeleton.locationSlots) {
            val set = adjacency.getOrPut(loc.slotId) { LinkedHashSet() }
            for (nbr in loc.connectedTo) {
                set.add(nbr)
                adjacency.getOrPut(nbr) { LinkedHashSet() }.add(loc.slotId)
            }
        }

        val counterSpecs = compiled.initialCounters.associateBy { it.key }
        val startState = AbstractState(
            stage = skeleton.initialStage,
            currentLocation = startLoc,
            visitedLocations = setOf(startLoc),
            unlockedLocations = initialUnlocked,
            foundClues = emptySet(),
            heldItems = emptySet(),
            passedRolls = emptySet(),
            flags = emptyMap(),
            npcStates = skeleton.castSlots.associate { it.slotId to it.initialState.uppercase() },
            npcAttitudes = skeleton.castSlots.associate { it.slotId to it.initialAttitude.coerceIn(-2, 3) },
            counters = compiled.initialCounters.associate { it.key to it.value },
            firedOnceRules = emptySet(),
            helpedNpcs = emptySet(),
            firedScheduledEvents = emptySet()
        )

        val clueModules = skeleton.modules.filterIsInstance<MechanicModuleSpec.ClueVerdict>()
        val siteClearModules = skeleton.modules.filterIsInstance<MechanicModuleSpec.SiteClear>()
        val waveDefenseModules = skeleton.modules.filterIsInstance<MechanicModuleSpec.WaveDefense>()
        val allClueSpecs = clueModules.flatMap { it.clues }
        val npcLocs = skeleton.castSlots.associate { it.slotId to it.startLocationSlot }
        val combatantSlots = skeleton.castSlots.filter { it.canBeCombatant }.map { it.slotId to it.startLocationSlot }

        fun toConditionContext(st: AbstractState): DefaultWorldConditionContext {
            val worldCounters = st.counters.map { (k, v) ->
                val spec = counterSpecs[k]
                WorldCounterState(key = k, label = spec?.label ?: k, value = v, min = spec?.min ?: 0, max = spec?.max ?: 100)
            }
            return DefaultWorldConditionContext(
                minuteOfDay = 1200,
                currentLocationId = st.currentLocation,
                stage = st.stage,
                counters = worldCounters,
                foundClues = st.foundClues,
                npcAttitudes = st.npcAttitudes,
                npcStates = st.npcStates,
                npcLocations = npcLocs,
                visitedLocations = st.visitedLocations,
                heldItems = st.heldItems.associateWith { 1 },
                passedRolls = st.passedRolls,
                flags = st.flags
            )
        }

        /** Applies a single rule's effects to [st], returning `(nextState, reachedSuccess, endedNonSuccess)`. */
        fun applyRuleEffects(st: AbstractState, rule: Rule): Triple<AbstractState, Boolean, Boolean> {
            var cur = if (rule.once) st.copy(firedOnceRules = st.firedOnceRules + rule.ruleId) else st
            for (eff in rule.effects) {
                when (eff.kind) {
                    WorldEffectKind.END_EPISODE -> {
                        val tier = OutcomeTier.parse(eff.value)
                        return Triple(cur, tier == OutcomeTier.SUCCESS, tier != OutcomeTier.SUCCESS)
                    }
                    WorldEffectKind.UNLOCK_LOCATION -> {
                        if (eff.target.isNotBlank()) {
                            cur = cur.copy(unlockedLocations = cur.unlockedLocations + eff.target)
                        }
                    }
                    WorldEffectKind.LOCK_LOCATION -> {
                        if (eff.target.isNotBlank()) {
                            cur = cur.copy(unlockedLocations = cur.unlockedLocations - eff.target)
                        }
                    }
                    WorldEffectKind.SET_COUNTER, WorldEffectKind.DELTA_COUNTER -> {
                        if (eff.target.isNotBlank()) {
                            val spec = counterSpecs[eff.target]
                            val min = spec?.min ?: 0
                            val max = spec?.max ?: 100
                            val prev = cur.counters[eff.target] ?: 0
                            val nextVal = if (eff.kind == WorldEffectKind.SET_COUNTER) {
                                eff.amount.coerceIn(min, max)
                            } else {
                                (prev + eff.amount).coerceIn(min, max)
                            }
                            cur = cur.copy(counters = cur.counters + (eff.target to nextVal))
                        }
                    }
                    WorldEffectKind.SET_FLAG -> {
                        if (eff.target.isNotBlank()) {
                            cur = cur.copy(flags = cur.flags + (eff.target to eff.value.ifBlank { "true" }))
                        }
                    }
                    WorldEffectKind.SET_STAGE -> {
                        val nextStage = eff.value.ifBlank { eff.target }.trim()
                        if (nextStage.isNotBlank()) cur = cur.copy(stage = nextStage)
                    }
                    WorldEffectKind.GIVE_ITEM -> {
                        if (eff.target.isNotBlank()) cur = cur.copy(heldItems = cur.heldItems + eff.target)
                    }
                    WorldEffectKind.SPEND_ITEM -> {
                        if (eff.target.isNotBlank()) cur = cur.copy(heldItems = cur.heldItems - eff.target)
                    }
                    WorldEffectKind.SET_NPC_STATE -> {
                        if (eff.target.isNotBlank()) {
                            cur = cur.copy(npcStates = cur.npcStates + (eff.target to eff.value.uppercase().ifBlank { "ALIVE" }))
                        }
                    }
                    WorldEffectKind.DELTA_NPC_ATTITUDE -> {
                        if (eff.target.isNotBlank()) {
                            val prev = cur.npcAttitudes[eff.target] ?: 0
                            cur = cur.copy(npcAttitudes = cur.npcAttitudes + (eff.target to (prev + eff.amount).coerceIn(-2, 3)))
                        }
                    }
                    WorldEffectKind.REVEAL_CLUE -> {
                        val target = eff.target.ifBlank { eff.value }.trim()
                        if (target.isNotBlank()) {
                            val nextClues = cur.foundClues + target
                            val nextCounters = if ("clues_found" in cur.counters) {
                                cur.counters + ("clues_found" to nextClues.size)
                            } else cur.counters
                            cur = cur.copy(foundClues = nextClues, counters = nextCounters)
                        }
                    }
                    else -> Unit
                }
            }
            return Triple(cur, false, false)
        }

        fun syncCluesCounter(st: AbstractState): AbstractState {
            if ("clues_found" !in st.counters) return st
            val count = st.foundClues.size.coerceAtMost(counterSpecs["clues_found"]?.max ?: 99)
            return if (st.counters["clues_found"] == count) st else st.copy(counters = st.counters + ("clues_found" to count))
        }

        val visited = HashSet<AbstractState>()
        val queue = ArrayDeque<QueueNode>()
        visited.add(startState)
        queue.addLast(QueueNode(startState, emptyList()))

        val allReachableLocs = LinkedHashSet<String>().apply { add(startLoc) }
        val allReachableClues = LinkedHashSet<String>()

        while (queue.isNotEmpty() && visited.size < MAX_VISITED_STATES) {
            val node = queue.removeFirst()
            val cur = node.state
            val ctx = toConditionContext(cur)

            fun enqueue(next: AbstractState, stepLabel: String) {
                val synced = syncCluesCounter(next)
                allReachableLocs.addAll(synced.visitedLocations)
                allReachableClues.addAll(synced.foundClues)
                if (visited.size < MAX_VISITED_STATES && visited.add(synced)) {
                    queue.addLast(QueueNode(synced, node.trace + stepLabel))
                }
            }

            // 1. Try any ON_PLAYER_ACTION rule whose conditions currently hold
            for (rule in rules) {
                if (rule.trigger != EpisodeTriggerKind.ON_PLAYER_ACTION) continue
                if (rule.once && rule.ruleId in cur.firedOnceRules) continue
                if (!WorldClockEngine.evaluateExpr(rule.conditions, ctx)) continue
                val (next, won, endedOther) = applyRuleEffects(cur, rule)
                val step = "ACTION:${rule.triggerFilter.ifBlank { rule.ruleId }}${if (rule.targetSlot.isNotBlank()) "(${rule.targetSlot})" else ""}"
                if (won) {
                    return SkeletonValidationResult(
                        valid = true,
                        witnessTrace = node.trace + step,
                        statesExplored = visited.size
                    )
                }
                if (!endedOther) enqueue(next, step)
            }

            // 2. Move to any unlocked connected location
            val reachableNeighbors = cur.visitedLocations
                .flatMap { adjacency[it].orEmpty() }
                .filter { it in cur.unlockedLocations && it != cur.currentLocation }
                .distinct()
            for (dest in reachableNeighbors) {
                var next = cur.copy(currentLocation = dest, visitedLocations = cur.visitedLocations + dest)
                val moveCtx = toConditionContext(next)
                for (rule in rules) {
                    if (rule.trigger != EpisodeTriggerKind.ON_LOCATION_ENTERED) continue
                    if (rule.once && rule.ruleId in next.firedOnceRules) continue
                    if (rule.triggerFilter.isNotBlank() && !rule.triggerFilter.equals(dest, ignoreCase = true)) continue
                    if (!WorldClockEngine.evaluateExpr(rule.conditions, moveCtx)) continue
                    val (after, won, endedOther) = applyRuleEffects(next, rule)
                    if (won) {
                        return SkeletonValidationResult(
                            valid = true,
                            witnessTrace = node.trace + "MOVE:$dest",
                            statesExplored = visited.size
                        )
                    }
                    if (!endedOther) next = after
                }
                enqueue(next, "MOVE:$dest")
            }

            // 3. Search / inspect physical clues in visited locations
            for (clue in allClueSpecs) {
                if (clue.clueId in cur.foundClues) continue
                if (clue.viaKnowledgeFactId.isNotBlank()) continue
                if (clue.locationSlot !in cur.visitedLocations) continue
                var next = syncCluesCounter(cur.copy(foundClues = cur.foundClues + clue.clueId))
                val clueCtx = toConditionContext(next)
                for (rule in rules) {
                    if (rule.trigger != EpisodeTriggerKind.ON_CLUE_FOUND) continue
                    if (rule.once && rule.ruleId in next.firedOnceRules) continue
                    if (rule.triggerFilter.isNotBlank() && !rule.triggerFilter.equals(clue.clueId, ignoreCase = true)) continue
                    if (!WorldClockEngine.evaluateExpr(rule.conditions, clueCtx)) continue
                    val (after, won, endedOther) = applyRuleEffects(next, rule)
                    if (won) {
                        return SkeletonValidationResult(
                            valid = true,
                            witnessTrace = node.trace + "SEARCH_CLUE:${clue.clueId}",
                            statesExplored = visited.size
                        )
                    }
                    if (!endedOther) next = after
                }
                enqueue(next, "SEARCH_CLUE:${clue.clueId}")
            }

            // 4. Optimistic Help (+1 attitude up to 1) for NPCs in visited locations
            for (cast in skeleton.castSlots) {
                if (cast.startLocationSlot !in cur.visitedLocations) continue
                if (cast.slotId in cur.helpedNpcs) continue
                val att = cur.npcAttitudes[cast.slotId] ?: 0
                if (att < 1) {
                    enqueue(
                        cur.copy(
                            npcAttitudes = cur.npcAttitudes + (cast.slotId to (att + 1)),
                            helpedNpcs = cur.helpedNpcs + cast.slotId
                        ),
                        "HELP:${cast.slotId}"
                    )
                }
            }

            // 5. Talk / unlock KnowledgeFacts from NPCs in visited locations
            for (kf in skeleton.knowledgeFacts) {
                val revealId = kf.revealsClueId
                if (revealId.isNullOrBlank() || revealId in cur.foundClues) continue
                val holderLoc = npcLocs[kf.holderSlot] ?: continue
                if (holderLoc !in cur.visitedLocations) continue
                val gateOpen = when (kf.gate.kind) {
                    GateKind.FREE -> true
                    GateKind.TRUST -> (cur.npcAttitudes[kf.holderSlot] ?: 0) >= kf.gate.minAttitude
                    GateKind.CLUE -> kf.gate.requiredClueId in cur.foundClues
                    GateKind.ROLL -> true // Optimistic roll pass
                    GateKind.ITEM -> kf.gate.requiredItemSlot in cur.heldItems
                }
                if (!gateOpen) continue
                var next = syncCluesCounter(cur.copy(foundClues = cur.foundClues + revealId))
                val factCtx = toConditionContext(next)
                for (rule in rules) {
                    if (rule.trigger != EpisodeTriggerKind.ON_CLUE_FOUND) continue
                    if (rule.once && rule.ruleId in next.firedOnceRules) continue
                    if (rule.triggerFilter.isNotBlank() && !rule.triggerFilter.equals(revealId, ignoreCase = true)) continue
                    if (!WorldClockEngine.evaluateExpr(rule.conditions, factCtx)) continue
                    val (after, won, endedOther) = applyRuleEffects(next, rule)
                    if (won) {
                        return SkeletonValidationResult(
                            valid = true,
                            witnessTrace = node.trace + "TALK:${kf.holderSlot}->${kf.factId}",
                            statesExplored = visited.size
                        )
                    }
                    if (!endedOther) next = after
                }
                enqueue(next, "TALK:${kf.holderSlot}->${kf.factId}")
            }

            // 6. Optimistic ON_ROLL_RESOLVED transitions (e.g., lockpick rules)
            for (rule in rules) {
                if (rule.trigger != EpisodeTriggerKind.ON_ROLL_RESOLVED) continue
                if (rule.once && rule.ruleId in cur.firedOnceRules) continue
                val rollKey = rule.triggerFilter.trim()
                if (rollKey.isBlank() || rollKey in cur.passedRolls) continue
                val rolledState = cur.copy(passedRolls = cur.passedRolls + rollKey)
                if (!WorldClockEngine.evaluateExpr(rule.conditions, toConditionContext(rolledState))) continue
                val (next, won, endedOther) = applyRuleEffects(rolledState, rule)
                if (won) {
                    return SkeletonValidationResult(
                        valid = true,
                        witnessTrace = node.trace + "ROLL:$rollKey",
                        statesExplored = visited.size
                    )
                }
                if (!endedOther) enqueue(next, "ROLL:$rollKey")
            }

            // 7. Optimistic ON_COMBAT_ENDED(VICTORY) if combatant, SiteClear site, or WaveDefense outpost is reachable
            val combatAvailable = combatantSlots.any { (_, loc) -> loc in cur.visitedLocations } ||
                siteClearModules.any { it.siteLocationSlot == cur.currentLocation } ||
                waveDefenseModules.any { it.defenseLocationSlot == cur.currentLocation }
            if (combatAvailable) {
                var afterCombat = cur
                var firedAnyCombatRule = false
                var endedNonSuccess = false
                for (rule in rules) {
                    if (rule.trigger != EpisodeTriggerKind.ON_COMBAT_ENDED) continue
                    if (rule.once && rule.ruleId in afterCombat.firedOnceRules) continue
                    if (rule.triggerFilter.isNotBlank() && !rule.triggerFilter.equals("VICTORY", ignoreCase = true)) continue
                    if (!WorldClockEngine.evaluateExpr(rule.conditions, toConditionContext(afterCombat))) continue
                    val (next, won, endedOther) = applyRuleEffects(afterCombat, rule)
                    firedAnyCombatRule = true
                    if (won) {
                        return SkeletonValidationResult(
                            valid = true,
                            witnessTrace = node.trace + "COMBAT:VICTORY",
                            statesExplored = visited.size
                        )
                    }
                    if (endedOther) {
                        endedNonSuccess = true
                        break
                    }
                    afterCombat = next
                }
                if (firedAnyCombatRule && !endedNonSuccess && afterCombat != cur) {
                    enqueue(afterCombat, "COMBAT:VICTORY")
                }
            }

            // 8. Optimistic non-terminal ScheduledWorldEvent transitions (e.g. phase progression, wave spawns)
            for (ev in compiled.initialScheduledEvents) {
                if (ev.id in cur.firedScheduledEvents) continue
                val endsNonSuccess = ev.effects.any {
                    it.kind == WorldEffectKind.END_EPISODE && OutcomeTier.parse(it.value) != OutcomeTier.SUCCESS
                }
                if (endsNonSuccess) continue
                val pseudoRule = Rule(
                    ruleId = "sched_${ev.id}",
                    trigger = EpisodeTriggerKind.ON_TIME_ADVANCE,
                    effects = ev.effects,
                    once = false
                )
                val (afterEv, won, endedOther) = applyRuleEffects(
                    cur.copy(firedScheduledEvents = cur.firedScheduledEvents + ev.id),
                    pseudoRule
                )
                if (won) {
                    return SkeletonValidationResult(
                        valid = true,
                        witnessTrace = node.trace + "SCHEDULED:${ev.id}",
                        statesExplored = visited.size
                    )
                }
                if (!endedOther && afterEv != cur) {
                    enqueue(afterEv, "SCHEDULED:${ev.id}")
                }
            }
        }

        // Unsolvable -> build actionable diagnostics
        val diag = mutableListOf<String>()
        if (visited.size >= MAX_VISITED_STATES) {
            diag.add("Unsolvable within $MAX_VISITED_STATES-state BFS budget (no path reached OutcomeTier.SUCCESS).")
        } else {
            diag.add("Unsolvable: exhausted all ${visited.size} reachable states without reaching OutcomeTier.SUCCESS.")
        }
        for (loc in skeleton.locationSlots) {
            if (loc.initiallyLocked && loc.slotId !in allReachableLocs) {
                diag.add("Locked location '${loc.slotId}' was never unlocked by any reachable rule.")
            }
        }
        for (mod in clueModules) {
            if (allReachableClues.size < mod.minCluesForSuccess) {
                diag.add("Only ${allReachableClues.size} of ${mod.minCluesForSuccess} required clues are reachable.")
            }
        }
        return SkeletonValidationResult(
            valid = false,
            errors = diag,
            statesExplored = visited.size
        )
    }

    // ------------------------------------------------------------------ (b) Gate & Leak Rules Validator

    /**
     * Checks gate/leak invariants scoped strictly to [TextFieldKind.SPOKEN] fields,
     * [CastSlot.publicBioField], and hidden-attribute metadata (never false-positiving on
     * DESCRIPTIVE room text or EPILOGUE text).
     */
    fun validateGateAndLeakRules(
        skeleton: EpisodeSkeleton,
        filledTexts: Map<String, String> = emptyMap()
    ): List<LeakViolation> {
        val violations = mutableListOf<LeakViolation>()

        fun resolvedText(tf: TextField): String =
            filledTexts[tf.id]?.trim()?.takeIf { it.isNotBlank() } ?: tf.defaultFallback.trim()

        val hiddenTokens = skeleton.castSlots
            .flatMap { it.hiddenAttributes }
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }
            .toSet()

        // 1. Hidden attributes must NEVER appear in slotId, TextField.id, TextField.roleHint, or publicBioField
        for (cast in skeleton.castSlots) {
            for (tok in hiddenTokens) {
                if (containsWholeWord(cast.slotId, tok)) {
                    violations.add(LeakViolation(cast.slotId, "CastSlot.slotId exposes hidden attribute '$tok'."))
                }
                if (containsWholeWord(cast.publicBioField.id, tok)) {
                    violations.add(LeakViolation(cast.publicBioField.id, "publicBioField.id exposes hidden attribute '$tok'."))
                }
                if (containsWholeWord(cast.publicBioField.roleHint, tok)) {
                    violations.add(LeakViolation(cast.publicBioField.id, "publicBioField.roleHint exposes hidden attribute '$tok'."))
                }
                val bioText = resolvedText(cast.publicBioField)
                if (containsWholeWord(bioText, tok)) {
                    violations.add(LeakViolation(cast.publicBioField.id, "publicBioField text exposes hidden attribute '$tok'."))
                }
            }
        }
        for (tf in collectAllTextFields(skeleton)) {
            for (tok in hiddenTokens) {
                if (containsWholeWord(tf.id, tok)) {
                    violations.add(LeakViolation(tf.id, "TextField.id exposes hidden attribute '$tok'."))
                }
                if (containsWholeWord(tf.roleHint, tok)) {
                    violations.add(LeakViolation(tf.id, "TextField.roleHint exposes hidden attribute '$tok'."))
                }
            }
            val txt = resolvedText(tf)
            if (txt.length > tf.maxLength) {
                violations.add(LeakViolation(tf.id, "Text length (${txt.length}) exceeds maxLength (${tf.maxLength})."))
            }
        }

        // 2. Collect all clueIds & gated fact keywords/content
        val allClueIds = skeleton.modules
            .filterIsInstance<MechanicModuleSpec.ClueVerdict>()
            .flatMap { it.clues.map { c -> c.clueId.trim().lowercase() } }
            .filter { it.isNotBlank() }
            .toSet()

        val gatedFacts = skeleton.knowledgeFacts.filter { it.gate.kind != GateKind.FREE }
        val gatedKeywords = gatedFacts
            .flatMap { it.topicKeywords }
            .map { it.trim().lowercase() }
            .filter { it.length >= 3 }
            .toSet()

        val gatedTrigramsByHolder: Map<String, Set<String>> = gatedFacts
            .groupBy { it.holderSlot }
            .mapValues { (_, facts) ->
                facts.flatMap { contentTrigrams(resolvedText(it.textField)) }.toSet()
            }

        // 3. Check EVERY FREE KnowledgeFact (SPOKEN scope only!)
        for (kf in skeleton.knowledgeFacts) {
            if (kf.gate.kind != GateKind.FREE) continue
            if (kf.textField.kind != TextFieldKind.SPOKEN) continue
            val text = resolvedText(kf.textField)
            val lower = text.lowercase()

            // (i) Must not contain any clueId
            for (clueId in allClueIds) {
                if (lower.contains(clueId)) {
                    violations.add(LeakViolation(kf.textField.id, "Ungated FREE fact '${kf.factId}' leaks clueId '$clueId'."))
                }
            }

            // (ii) Must not contain any gated fact's topicKeywords (whole-word)
            for (kw in gatedKeywords) {
                if (containsWholeWord(text, kw)) {
                    violations.add(LeakViolation(kf.textField.id, "Ungated FREE fact '${kf.factId}' leaks gated keyword '$kw'."))
                }
            }

            // (iii) Must not share 3+ consecutive content words with any gated fact held by the same CastSlot
            val holderTrigrams = gatedTrigramsByHolder[kf.holderSlot].orEmpty()
            if (holderTrigrams.isNotEmpty()) {
                val overlap = contentTrigrams(text).intersect(holderTrigrams)
                if (overlap.isNotEmpty()) {
                    violations.add(
                        LeakViolation(
                            kf.textField.id,
                            "Ungated FREE fact '${kf.factId}' shares 3+ consecutive content words (${overlap.first()}) with a gated secret on '${kf.holderSlot}'."
                        )
                    )
                }
            }

            // (iv) Must not contain any hiddenAttributes token
            for (tok in hiddenTokens) {
                if (containsWholeWord(text, tok)) {
                    violations.add(LeakViolation(kf.textField.id, "Ungated FREE fact '${kf.factId}' exposes hidden attribute '$tok'."))
                }
            }
        }

        return violations
    }

    /**
     * Validates that initial seeded beliefs for an NPC (at attitude 0) contain ONLY text allowed
     * at attitude 0 (`FREE` facts + `publicBioField`), rejecting any gated fact text or hidden attributes.
     */
    fun validateSeededBeliefs(
        skeleton: EpisodeSkeleton,
        seededBeliefsBySlot: Map<String, List<String>>,
        filledTexts: Map<String, String> = emptyMap()
    ): List<LeakViolation> {
        val violations = mutableListOf<LeakViolation>()
        fun resolved(tf: TextField): String =
            filledTexts[tf.id]?.trim()?.takeIf { it.isNotBlank() } ?: tf.defaultFallback.trim()

        val hiddenTokens = skeleton.castSlots.flatMap { it.hiddenAttributes }.map { it.lowercase() }.toSet()
        val gatedFacts = skeleton.knowledgeFacts.filter { it.gate.kind != GateKind.FREE }

        for ((slotId, beliefs) in seededBeliefsBySlot) {
            for (belief in beliefs) {
                val clean = belief.trim()
                if (clean.isBlank()) continue
                for (tok in hiddenTokens) {
                    if (containsWholeWord(clean, tok)) {
                        violations.add(LeakViolation("belief_$slotId", "Seeded belief for '$slotId' exposes hidden attribute '$tok'."))
                    }
                }
                for (gf in gatedFacts) {
                    val gatedText = resolved(gf.textField)
                    if (gatedText.length >= 12 && clean.contains(gatedText, ignoreCase = true)) {
                        violations.add(LeakViolation("belief_$slotId", "Seeded belief for '$slotId' leaks gated fact '${gf.factId}'."))
                    }
                    val overlap = contentTrigrams(clean).intersect(contentTrigrams(gatedText))
                    if (overlap.isNotEmpty()) {
                        violations.add(LeakViolation("belief_$slotId", "Seeded belief for '$slotId' overlaps gated fact '${gf.factId}' (${overlap.first()})."))
                    }
                }
            }
        }
        return violations
    }

    /**
     * Sanitizes [filledTexts] against [validateGateAndLeakRules]: any individual field that
     * violates a leak or length rule is reverted to its `defaultFallback`, returning the safe map
     * plus a map of `fieldId -> rejectionReason`.
     */
    fun sanitizeFilledTexts(
        skeleton: EpisodeSkeleton,
        filledTexts: Map<String, String>
    ): Pair<Map<String, String>, Map<String, String>> {
        if (filledTexts.isEmpty()) return emptyMap<String, String>() to emptyMap()
        val fieldsById = collectAllTextFields(skeleton).associateBy { it.id }
        val working = filledTexts.toMutableMap()
        val rejected = LinkedHashMap<String, String>()

        // Trim/check length first, then check leak rules
        for ((id, raw) in filledTexts) {
            val tf = fieldsById[id] ?: continue
            val clean = raw.trim()
            if (clean.isBlank()) {
                working.remove(id)
                rejected[id] = "Empty text; reverted to fallback."
            } else if (clean.length > tf.maxLength) {
                working[id] = trimToMaxLength(clean, tf.maxLength)
            }
        }

        val violations = validateGateAndLeakRules(skeleton, working)
        for (v in violations) {
            if (v.fieldId in working) {
                working.remove(v.fieldId)
                rejected[v.fieldId] = v.reason
            }
        }
        return working to rejected
    }

    internal fun collectAllTextFields(skeleton: EpisodeSkeleton): List<TextField> = buildList {
        add(skeleton.titleField)
        add(skeleton.hookField)
        skeleton.stageObjectives.forEach { add(it.objectiveField) }
        skeleton.locationSlots.forEach { add(it.descriptionField) }
        skeleton.castSlots.forEach { add(it.publicBioField) }
        skeleton.itemSlots.forEach { add(it.descriptionField) }
        skeleton.knowledgeFacts.forEach { add(it.textField) }
        skeleton.modules.filterIsInstance<MechanicModuleSpec.ClueVerdict>().forEach { mod ->
            mod.clues.forEach { add(it.textField) }
        }
        skeleton.outcomes.values.forEach { add(it.epilogueField) }
        addAll(skeleton.extraTextFields)
    }

    internal fun trimToMaxLength(text: String, maxLength: Int): String {
        val clean = text.trim()
        if (clean.length <= maxLength) return clean
        val cut = clean.take(maxLength)
        val lastSpace = cut.lastIndexOf(' ')
        return if (lastSpace >= maxLength / 2) cut.substring(0, lastSpace).trimEnd(',', ';', ':', '-') else cut.trim()
    }

    private fun containsWholeWord(text: String, token: String): Boolean {
        if (text.isBlank() || token.isBlank()) return false
        return Regex("\\b${Regex.escape(token.trim())}\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
    }

    private fun contentTrigrams(text: String): Set<String> {
        val words = WORD_REGEX.findAll(text.lowercase())
            .map { it.value }
            .filter { it.length >= 3 && it !in CONTENT_STOPWORDS }
            .toList()
        if (words.size < 3) return emptySet()
        val out = LinkedHashSet<String>()
        for (i in 0..(words.size - 3)) {
            out.add("${words[i]} ${words[i + 1]} ${words[i + 2]}")
        }
        return out
    }
}
