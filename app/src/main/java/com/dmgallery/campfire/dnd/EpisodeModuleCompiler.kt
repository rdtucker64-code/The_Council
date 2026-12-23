package com.dmgallery.campfire

/**
 * Output of compiling an [EpisodeSkeleton]'s modules + custom rules into a flat,
 * deterministic runtime bundle that reuses Step 2a's [ScheduledWorldEvent] and [WorldCounterState].
 */
data class CompiledEpisodeSpec(
    val compiledRules: List<Rule>,
    val initialScheduledEvents: List<ScheduledWorldEvent>,
    val initialCounters: List<WorldCounterState>,
    val ruleReadSets: Map<String, Set<String>> = emptyMap(),
    val referenceErrors: List<String> = emptyList(),
    val warnings: List<String> = emptyList()
)

object EpisodeModuleCompiler {

    /** Trigger filter marker indicating a compiled threshold rule checks on any state-mutating event. */
    const val ANY_TRIGGER_FILTER = "*"

    fun compile(
        skeleton: EpisodeSkeleton,
        startAbsoluteMinute: Int
    ): CompiledEpisodeSpec {
        val rulesWithOrder = mutableListOf<Pair<Int, Rule>>()
        var orderIdx = 0
        fun addRule(rule: Rule) {
            rulesWithOrder.add(orderIdx++ to rule)
        }

        val scheduledEvents = mutableListOf<ScheduledWorldEvent>()
        val countersByKey = LinkedHashMap<String, WorldCounterState>()
        fun putCounter(c: WorldCounterState) {
            countersByKey[c.key] = c.copy(lastTickAbsoluteMinute = startAbsoluteMinute)
        }

        // 1. Expand each MechanicModuleSpec into standard Rules, ScheduledWorldEvents, and WorldCounterStates
        for (mod in skeleton.modules) {
            when (mod) {
                is MechanicModuleSpec.ClockPhase -> {
                    val phases = mod.phaseCount.coerceAtLeast(1)
                    putCounter(
                        WorldCounterState(
                            key = "phase",
                            label = "Phase",
                            value = 1,
                            min = 1,
                            max = phases,
                            deltaPerInterval = 0,
                            intervalMinutes = 0,
                            lastTickAbsoluteMinute = startAbsoluteMinute
                        )
                    )
                    if (phases > 1) {
                        val stepMin = (mod.deadlineOffsetMinutes / phases).coerceAtLeast(1)
                        for (p in 2..phases) {
                            val offset = stepMin * (p - 1)
                            if (offset < mod.deadlineOffsetMinutes) {
                                scheduledEvents.add(
                                    ScheduledWorldEvent(
                                        id = "${skeleton.skeletonId}_phase_$p",
                                        triggerAbsoluteMinute = startAbsoluteMinute + offset,
                                        title = "Phase $p",
                                        description = "Time presses on.",
                                        effects = listOf(
                                            WorldEffectSpec(WorldEffectKind.SET_COUNTER, target = "phase", amount = p)
                                        ),
                                        interrupts = false
                                    )
                                )
                            }
                        }
                    }
                    // Deadline event: marks deadline flag + emits END_EPISODE(deadlineOutcome)
                    val deadlineAbs = startAbsoluteMinute + mod.deadlineOffsetMinutes.coerceAtLeast(1)
                    scheduledEvents.add(
                        ScheduledWorldEvent(
                            id = "${skeleton.skeletonId}_deadline",
                            triggerAbsoluteMinute = deadlineAbs,
                            title = "Deadline Reached",
                            description = "Time has run out.",
                            effects = listOf(
                                WorldEffectSpec(WorldEffectKind.SET_FLAG, target = "episode_deadline_reached", value = "true"),
                                WorldEffectSpec(WorldEffectKind.END_EPISODE, value = mod.deadlineOutcome.name)
                            ),
                            interrupts = true
                        )
                    )
                    // Custom module scheduled events
                    for (ev in mod.scheduledEvents) {
                        scheduledEvents.add(
                            ScheduledWorldEvent(
                                id = ev.id,
                                triggerAbsoluteMinute = startAbsoluteMinute + ev.offsetMinutes.coerceAtLeast(0),
                                title = ev.title,
                                description = ev.description,
                                effects = ev.effects,
                                interrupts = ev.interrupts
                            )
                        )
                    }
                    // Fallback rule if TimeAdvanced arrives after deadline flag is set
                    addRule(
                        Rule(
                            ruleId = "mod_clock_deadline_end",
                            trigger = EpisodeTriggerKind.ON_TIME_ADVANCE,
                            conditions = ConditionExpr.Leaf(
                                WorldConditionSpec(WorldConditionKind.FLAG_SET, target = "episode_deadline_reached")
                            ),
                            effects = listOf(
                                WorldEffectSpec(WorldEffectKind.END_EPISODE, value = mod.deadlineOutcome.name)
                            ),
                            priority = 50,
                            once = true
                        )
                    )
                }

                is MechanicModuleSpec.ClueVerdict -> {
                    putCounter(
                        WorldCounterState(
                            key = "clues_found",
                            label = "Clues Found",
                            value = 0,
                            min = 0,
                            max = mod.clues.size.coerceAtLeast(1),
                            deltaPerInterval = 0,
                            intervalMinutes = 0,
                            lastTickAbsoluteMinute = startAbsoluteMinute
                        )
                    )
                    if (mod.allowWrongAccusationRetry) {
                        putCounter(
                            WorldCounterState(
                                key = "credibility",
                                label = "Credibility",
                                value = 2,
                                min = 0,
                                max = 2,
                                deltaPerInterval = 0,
                                intervalMinutes = 0,
                                lastTickAbsoluteMinute = startAbsoluteMinute
                            )
                        )
                    }

                    // Priority 20: Correct target + enough clues -> SUCCESS
                    addRule(
                        Rule(
                            ruleId = "mod_verdict_success",
                            trigger = EpisodeTriggerKind.ON_PLAYER_ACTION,
                            triggerFilter = "ACCUSE",
                            targetSlot = mod.targetSlotId,
                            conditions = ConditionExpr.Leaf(
                                WorldConditionSpec(
                                    kind = WorldConditionKind.COUNTER_AT_LEAST,
                                    target = "clues_found",
                                    threshold = mod.minCluesForSuccess
                                )
                            ),
                            effects = listOf(
                                WorldEffectSpec(WorldEffectKind.END_EPISODE, value = OutcomeTier.SUCCESS.name)
                            ),
                            priority = 20,
                            once = true
                        )
                    )

                    // Priority 25: Correct target + partial clues -> PARTIAL
                    if (OutcomeTier.PARTIAL in skeleton.outcomes) {
                        addRule(
                            Rule(
                                ruleId = "mod_verdict_partial",
                                trigger = EpisodeTriggerKind.ON_PLAYER_ACTION,
                                triggerFilter = "ACCUSE",
                                targetSlot = mod.targetSlotId,
                                conditions = ConditionExpr.Leaf(
                                    WorldConditionSpec(
                                        kind = WorldConditionKind.COUNTER_AT_LEAST,
                                        target = "clues_found",
                                        threshold = mod.minCluesForPartial
                                    )
                                ),
                                effects = listOf(
                                    WorldEffectSpec(WorldEffectKind.END_EPISODE, value = OutcomeTier.PARTIAL.name)
                                ),
                                priority = 25,
                                once = true
                            )
                        )
                    }

                    // Priority 30: Any other ACCUSE fallback -> FAIL or credibility -1
                    if (!mod.allowWrongAccusationRetry) {
                        addRule(
                            Rule(
                                ruleId = "mod_verdict_wrong_fail",
                                trigger = EpisodeTriggerKind.ON_PLAYER_ACTION,
                                triggerFilter = "ACCUSE",
                                targetSlot = "",
                                conditions = ConditionExpr.AllOf(emptyList()),
                                effects = listOf(
                                    WorldEffectSpec(WorldEffectKind.END_EPISODE, value = OutcomeTier.FAIL.name)
                                ),
                                priority = 30,
                                once = true
                            )
                        )
                    } else {
                        addRule(
                            Rule(
                                ruleId = "mod_verdict_wrong_retry",
                                trigger = EpisodeTriggerKind.ON_PLAYER_ACTION,
                                triggerFilter = "ACCUSE",
                                targetSlot = "",
                                conditions = ConditionExpr.AllOf(emptyList()),
                                effects = listOf(
                                    WorldEffectSpec(WorldEffectKind.DELTA_COUNTER, target = "credibility", amount = -1)
                                ),
                                priority = 30,
                                once = false
                            )
                        )
                        addRule(
                            Rule(
                                ruleId = "mod_verdict_credibility_exhausted",
                                trigger = EpisodeTriggerKind.ON_PLAYER_ACTION,
                                triggerFilter = ANY_TRIGGER_FILTER,
                                conditions = ConditionExpr.Leaf(
                                    WorldConditionSpec(WorldConditionKind.COUNTER_AT_MOST, target = "credibility", threshold = 0)
                                ),
                                effects = listOf(
                                    WorldEffectSpec(WorldEffectKind.END_EPISODE, value = OutcomeTier.FAIL.name)
                                ),
                                priority = 35,
                                once = true
                            )
                        )
                    }
                }

                is MechanicModuleSpec.Counter -> {
                    for (c in mod.counters) {
                        putCounter(c)
                    }
                    for (th in mod.thresholds) {
                        val condKind = when (th.op) {
                            CounterThresholdOp.AT_LEAST -> WorldConditionKind.COUNTER_AT_LEAST
                            CounterThresholdOp.AT_MOST -> WorldConditionKind.COUNTER_AT_MOST
                        }
                        addRule(
                            Rule(
                                ruleId = "mod_counter_${th.thresholdId}",
                                trigger = EpisodeTriggerKind.ON_TIME_ADVANCE,
                                triggerFilter = ANY_TRIGGER_FILTER,
                                conditions = ConditionExpr.Leaf(
                                    WorldConditionSpec(condKind, target = th.counterKey, threshold = th.value)
                                ),
                                effects = th.effects,
                                priority = 60,
                                once = th.once
                            )
                        )
                    }
                }

                is MechanicModuleSpec.SiteClear -> {
                    val targetClears = mod.targetClears.coerceAtLeast(1)
                    putCounter(
                        WorldCounterState(
                            key = "site_clears",
                            label = "Site Clears",
                            value = 0,
                            min = 0,
                            max = targetClears,
                            deltaPerInterval = 0,
                            intervalMinutes = 0,
                            lastTickAbsoluteMinute = startAbsoluteMinute
                        )
                    )
                    addRule(
                        Rule(
                            ruleId = "mod_site_enter_spawn",
                            trigger = EpisodeTriggerKind.ON_LOCATION_ENTERED,
                            triggerFilter = mod.siteLocationSlot,
                            conditions = ConditionExpr.Leaf(
                                WorldConditionSpec(WorldConditionKind.AT_LOCATION, target = mod.siteLocationSlot)
                            ),
                            effects = listOf(
                                WorldEffectSpec(
                                    kind = WorldEffectKind.SPAWN_ENCOUNTER,
                                    target = mod.enemyRole,
                                    amount = mod.enemyCount.coerceAtLeast(1)
                                )
                            ),
                            priority = 10,
                            once = true
                        )
                    )
                    addRule(
                        Rule(
                            ruleId = "mod_site_clear_win",
                            trigger = EpisodeTriggerKind.ON_COMBAT_ENDED,
                            triggerFilter = "VICTORY",
                            conditions = ConditionExpr.Leaf(
                                WorldConditionSpec(WorldConditionKind.AT_LOCATION, target = mod.siteLocationSlot)
                            ),
                            effects = listOf(
                                WorldEffectSpec(WorldEffectKind.DELTA_COUNTER, target = "site_clears", amount = 1)
                            ),
                            priority = 15,
                            once = false
                        )
                    )
                    addRule(
                        Rule(
                            ruleId = "mod_site_clear_complete",
                            trigger = EpisodeTriggerKind.ON_COMBAT_ENDED,
                            triggerFilter = "VICTORY",
                            conditions = ConditionExpr.Leaf(
                                WorldConditionSpec(
                                    kind = WorldConditionKind.COUNTER_AT_LEAST,
                                    target = "site_clears",
                                    threshold = targetClears
                                )
                            ),
                            effects = listOf(
                                WorldEffectSpec(WorldEffectKind.END_EPISODE, value = mod.successOutcome.name)
                            ),
                            priority = 20,
                            once = true
                        )
                    )
                    addRule(
                        Rule(
                            ruleId = "mod_site_clear_defeat",
                            trigger = EpisodeTriggerKind.ON_COMBAT_ENDED,
                            triggerFilter = "DEFEAT",
                            conditions = ConditionExpr.AllOf(emptyList()),
                            effects = listOf(
                                WorldEffectSpec(WorldEffectKind.END_EPISODE, value = mod.defeatOutcome.name)
                            ),
                            priority = 25,
                            once = true
                        )
                    )
                    if (mod.fleeOutcome != null) {
                        addRule(
                            Rule(
                                ruleId = "mod_site_clear_fled",
                                trigger = EpisodeTriggerKind.ON_COMBAT_ENDED,
                                triggerFilter = "FLED",
                                conditions = ConditionExpr.AllOf(emptyList()),
                                effects = listOf(
                                    WorldEffectSpec(WorldEffectKind.END_EPISODE, value = mod.fleeOutcome.name)
                                ),
                                priority = 25,
                                once = true
                            )
                        )
                    }
                }

                is MechanicModuleSpec.WaveDefense -> {
                    val totalWaves = mod.totalWaves.coerceAtLeast(1)
                    val maxBreaches = mod.maxBreaches.coerceAtLeast(1)
                    val interval = mod.waveIntervalMinutes.coerceAtLeast(5)
                    putCounter(
                        WorldCounterState(
                            key = "waves_cleared",
                            label = "Waves Cleared",
                            value = 0,
                            min = 0,
                            max = totalWaves,
                            deltaPerInterval = 0,
                            intervalMinutes = 0,
                            lastTickAbsoluteMinute = startAbsoluteMinute
                        )
                    )
                    putCounter(
                        WorldCounterState(
                            key = "breaches",
                            label = "Breaches",
                            value = 0,
                            min = 0,
                            max = maxBreaches,
                            deltaPerInterval = 0,
                            intervalMinutes = 0,
                            lastTickAbsoluteMinute = startAbsoluteMinute
                        )
                    )
                    for (w in 1..totalWaves) {
                        scheduledEvents.add(
                            ScheduledWorldEvent(
                                id = "${skeleton.skeletonId}_wave_$w",
                                triggerAbsoluteMinute = startAbsoluteMinute + (interval * w),
                                title = "Assault Wave $w",
                                description = "${mod.enemyRole} forces press against the perimeter.",
                                effects = listOf(
                                    WorldEffectSpec(
                                        kind = WorldEffectKind.SPAWN_ENCOUNTER,
                                        target = mod.enemyRole,
                                        amount = (mod.baseEnemyCount + (w - 1)).coerceAtLeast(1)
                                    )
                                ),
                                interrupts = true
                            )
                        )
                    }
                    addRule(
                        Rule(
                            ruleId = "mod_wave_cleared",
                            trigger = EpisodeTriggerKind.ON_COMBAT_ENDED,
                            triggerFilter = "VICTORY",
                            conditions = ConditionExpr.AllOf(emptyList()),
                            effects = listOf(
                                WorldEffectSpec(WorldEffectKind.DELTA_COUNTER, target = "waves_cleared", amount = 1)
                            ),
                            priority = 15,
                            once = false
                        )
                    )
                    addRule(
                        Rule(
                            ruleId = "mod_wave_hold_win",
                            trigger = EpisodeTriggerKind.ON_COMBAT_ENDED,
                            triggerFilter = "VICTORY",
                            conditions = ConditionExpr.Leaf(
                                WorldConditionSpec(
                                    kind = WorldConditionKind.COUNTER_AT_LEAST,
                                    target = "waves_cleared",
                                    threshold = totalWaves
                                )
                            ),
                            effects = listOf(
                                WorldEffectSpec(WorldEffectKind.END_EPISODE, value = mod.holdOutcome.name)
                            ),
                            priority = 20,
                            once = true
                        )
                    )
                    addRule(
                        Rule(
                            ruleId = "mod_wave_breach_defeat",
                            trigger = EpisodeTriggerKind.ON_COMBAT_ENDED,
                            triggerFilter = "DEFEAT",
                            conditions = ConditionExpr.AllOf(emptyList()),
                            effects = listOf(
                                WorldEffectSpec(WorldEffectKind.DELTA_COUNTER, target = "breaches", amount = 1)
                            ),
                            priority = 15,
                            once = false
                        )
                    )
                    addRule(
                        Rule(
                            ruleId = "mod_wave_breach_flee",
                            trigger = EpisodeTriggerKind.ON_COMBAT_ENDED,
                            triggerFilter = "FLED",
                            conditions = ConditionExpr.AllOf(emptyList()),
                            effects = listOf(
                                WorldEffectSpec(WorldEffectKind.DELTA_COUNTER, target = "breaches", amount = 1)
                            ),
                            priority = 15,
                            once = false
                        )
                    )
                    addRule(
                        Rule(
                            ruleId = "mod_wave_breach_fail",
                            trigger = EpisodeTriggerKind.ON_COMBAT_ENDED,
                            triggerFilter = "",
                            conditions = ConditionExpr.Leaf(
                                WorldConditionSpec(
                                    kind = WorldConditionKind.COUNTER_AT_LEAST,
                                    target = "breaches",
                                    threshold = maxBreaches
                                )
                            ),
                            effects = listOf(
                                WorldEffectSpec(WorldEffectKind.END_EPISODE, value = mod.breachOutcome.name)
                            ),
                            priority = 20,
                            once = true
                        )
                    )
                }
            }
        }

        // 2. Append skeleton's custom rules
        for (r in skeleton.rules) {
            addRule(r)
        }

        // 3. Stable sort by (priority ASC, declarationIndex ASC)
        val sortedRules = rulesWithOrder
            .sortedWith(compareBy<Pair<Int, Rule>>({ it.second.priority }, { it.first }))
            .map { it.second }

        val countersList = countersByKey.values.toList()

        // 4. Validate references over the COMPILED rules + counters too
        val compiledSkeletonForCheck = skeleton.copy(
            rules = sortedRules,
            modules = skeleton.modules + listOf(
                MechanicModuleSpec.Counter(counters = countersList)
            )
        )
        val refErrors = checkSkeletonReferences(compiledSkeletonForCheck)

        // 5. Warn if two rules share identical actionKeywords under potentially overlapping conditions
        val warnings = mutableListOf<String>()
        val actionRules = sortedRules.filter { it.actionKeywords.isNotEmpty() }
        for (i in actionRules.indices) {
            for (j in (i + 1) until actionRules.size) {
                val r1 = actionRules[i]
                val r2 = actionRules[j]
                val kw1 = r1.actionKeywords.map { it.trim().lowercase() }.toSet()
                val kw2 = r2.actionKeywords.map { it.trim().lowercase() }.toSet()
                val shared = kw1.intersect(kw2)
                if (shared.isNotEmpty() && conditionsMayOverlap(r1.conditions, r2.conditions)) {
                    warnings.add(
                        "Rules '${r1.ruleId}' and '${r2.ruleId}' share actionKeywords $shared under potentially overlapping conditions."
                    )
                }
            }
        }

        val ruleReadSets = sortedRules.associate { it.ruleId to conditionReadSet(it.conditions) }

        return CompiledEpisodeSpec(
            compiledRules = sortedRules,
            initialScheduledEvents = scheduledEvents.sortedBy { it.triggerAbsoluteMinute },
            initialCounters = countersList,
            ruleReadSets = ruleReadSets,
            referenceErrors = refErrors,
            warnings = warnings
        )
    }

    /**
     * Extracts the set of canonical state keys read by [expr] so cascade passes only re-evaluate
     * rules whose conditions depend on state mutated in the previous pass.
     */
    fun conditionReadSet(expr: ConditionExpr): Set<String> = when (expr) {
        is ConditionExpr.Leaf -> {
            val s = expr.spec
            val t = s.target.trim().lowercase()
            when (s.kind) {
                WorldConditionKind.CLUE_FOUND -> if (t.isNotBlank()) setOf("clue:$t") else emptySet()
                WorldConditionKind.COUNTER_AT_LEAST,
                WorldConditionKind.COUNTER_AT_MOST -> if (t.isNotBlank()) setOf("counter:$t") else emptySet()
                WorldConditionKind.TIME_PHASE -> setOf("phase")
                WorldConditionKind.NPC_ATTITUDE_AT_LEAST,
                WorldConditionKind.NPC_ATTITUDE_AT_MOST -> if (t.isNotBlank()) setOf("npc_attitude:$t") else emptySet()
                WorldConditionKind.LOCATION_ENTERED -> if (t.isNotBlank()) setOf("location_visited:$t") else emptySet()
                WorldConditionKind.AT_LOCATION -> setOf("location_current")
                WorldConditionKind.ITEM_HELD -> if (t.isNotBlank()) setOf("item:$t") else emptySet()
                WorldConditionKind.ROLL_PASSED -> if (t.isNotBlank()) setOf("roll:$t") else emptySet()
                WorldConditionKind.STAGE_IS -> setOf("stage")
                WorldConditionKind.FLAG_SET -> if (t.isNotBlank()) setOf("flag:$t") else emptySet()
                WorldConditionKind.NPC_STATE_IS -> if (t.isNotBlank()) setOf("npc_state:$t") else emptySet()
                WorldConditionKind.NPC_AT_LOCATION -> if (t.isNotBlank()) setOf("npc_loc:$t") else emptySet()
                WorldConditionKind.UNKNOWN -> emptySet()
            }
        }
        is ConditionExpr.AllOf -> expr.children.flatMap { conditionReadSet(it) }.toSet()
        is ConditionExpr.AnyOf -> expr.children.flatMap { conditionReadSet(it) }.toSet()
    }

    /**
     * Conservative check: returns false only when two rules explicitly require mutually exclusive
     * stages (STAGE_IS A vs STAGE_IS B) or locations (AT_LOCATION A vs AT_LOCATION B).
     */
    private fun conditionsMayOverlap(a: ConditionExpr, b: ConditionExpr): Boolean {
        val stagesA = requiredSingleValues(a, WorldConditionKind.STAGE_IS)
        val stagesB = requiredSingleValues(b, WorldConditionKind.STAGE_IS)
        if (stagesA.isNotEmpty() && stagesB.isNotEmpty() && stagesA.intersect(stagesB).isEmpty()) return false

        val locsA = requiredSingleValues(a, WorldConditionKind.AT_LOCATION)
        val locsB = requiredSingleValues(b, WorldConditionKind.AT_LOCATION)
        if (locsA.isNotEmpty() && locsB.isNotEmpty() && locsA.intersect(locsB).isEmpty()) return false

        return true
    }

    private fun requiredSingleValues(expr: ConditionExpr, kind: WorldConditionKind): Set<String> = when (expr) {
        is ConditionExpr.Leaf -> {
            if (expr.spec.kind == kind && !expr.spec.negate) {
                val v = (if (kind == WorldConditionKind.STAGE_IS) expr.spec.value.ifBlank { expr.spec.target } else expr.spec.target)
                    .trim().lowercase()
                if (v.isNotBlank()) setOf(v) else emptySet()
            } else emptySet()
        }
        is ConditionExpr.AllOf -> expr.children.flatMap { requiredSingleValues(it, kind) }.toSet()
        is ConditionExpr.AnyOf -> emptySet()
    }
}
