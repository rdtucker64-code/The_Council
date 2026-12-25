package com.dmgallery.campfire.estimator

/**
 * SCOPE GAP ANALYZER & NORMALIZER
 * ─────────────────────────────────────────────────────────────────────────────
 * Validates, normalizes, and chronologically arranges generated ScopeWorkflows.
 *
 * Ensures:
 *  - No hardcoded items or questions are injected: the LLM model determines
 *    all scope tasks, prerequisites, and dynamic clarifying questions.
 *  - Tasks within phases are deduplicated.
 *  - Parentheses and formatting artifacts are sanitized.
 *  - Phases are sorted in chronological order of operations.
 */
object ScopeGapAnalyzer {

    const val TAG_FORGOTTEN = "Added: commonly forgotten"

    private val REUSE_VALVE_SUPPLY_REGEX = Regex(
        """\b(?:reuse|reusing|keep(?:ing)?|retain(?:ing)?|leave|existing)\b[^.\n]{0,45}\b(?:mixing\s+valve|shower\s+valve|valve|supply\s+lines?|water\s+lines?|plumbing\s+lines?)\b|\b(?:mixing\s+valve|shower\s+valve|supply\s+lines?)\b[^.\n]{0,35}\b(?:reused?|stay(?:s|ing)?|kept|existing|unchanged|untouched)\b""",
        RegexOption.IGNORE_CASE
    )

    fun isReusedValveOrSupplyTaskToSuppress(
        item: ScopeTaskItem,
        effectiveBrief: String,
        answerEffects: AnswerEffects = AnswerEffects()
    ): Boolean {
        val reused = answerEffects.flags["keep_valve"] == true ||
            answerEffects.flags["reuse_supply_lines"] == true ||
            REUSE_VALVE_SUPPLY_REGEX.containsMatchIn(effectiveBrief) ||
            answerEffects.notes.any { REUSE_VALVE_SUPPLY_REGEX.containsMatchIn(it) }
        if (!reused) return false

        val d = item.description.lowercase()
        // Never suppress drain relocation/connection tasks
        val isDrainMove = (d.contains("relocate") || d.contains("move") || d.contains("tie in") || d.contains("connect")) &&
            d.contains("drain") && !d.contains("disconnect") && !d.contains("cap") && !d.contains("supply")
        if (isDrainMove) return false

        val mentionsValveOrSupply = d.contains("supply") || d.contains("valve") || d.contains("water line")
        if (!mentionsValveOrSupply) return false

        return d.contains("disconnect") || d.contains("safely cap") || d.contains("cap existing") ||
            d.contains("shut off") || d.contains("reconnect") || d.contains("re-connect") ||
            ((d.contains("replace") || d.contains("install new") || d.contains("rough-in")) && !d.contains("drain"))
    }

    private val NEW_JOIST_TASK_REGEX = Regex(
        """\b(?:install|replace|frame|build|add)\s+(?:new\s+|replacement\s+)?(?:2x\d+\s+)?(?:deck\s+|floor\s+)?joists?\b""",
        RegexOption.IGNORE_CASE
    )
    private val NEW_LEDGER_TASK_REGEX = Regex(
        """\b(?:install|replace|attach|fasten|mount)\s+(?:a\s+|new\s+|replacement\s+)?(?:2x\d+\s+)?ledger(?:\s+board)?\b|\bledger\s+(?:board\s+)?flashing\b""",
        RegexOption.IGNORE_CASE
    )
    private val EXPLICIT_REPLACE_JOISTS_REGEX = Regex(
        """\b(?:replace\s+(?:all\s+)?joists?|new\s+(?:deck\s+)?joists?|frame\s+new\s+joists?)\b""",
        RegexOption.IGNORE_CASE
    )

    fun hasNoNewJoistsConstraint(brief: String, answerEffects: AnswerEffects = AnswerEffects()): Boolean {
        if (answerEffects.flags["replace_joists"] == true) return false
        if (answerEffects.flags["no_new_joists"] == true || answerEffects.flags["reuse_existing_joists"] == true) return true
        val allText = (brief + " " + answerEffects.notes.joinToString(" ") + " " + answerEffects.raw.values.joinToString(" ")).lowercase()
        if (Regex("""\bno\s+new\s+(?:deck\s+)?joists?\b|\bexisting\s+joists?\s+reused\b|\breuse\s+(?:existing\s+)?joists?\b|\bjust\s+adding\s+hardware\b""").containsMatchIn(allText)) {
            return true
        }
        return ScopeGenerator.isExistingDeckOrRedeck(brief) && !EXPLICIT_REPLACE_JOISTS_REGEX.containsMatchIn(allText)
    }

    fun hasNoNewLedgerConstraint(brief: String, answerEffects: AnswerEffects = AnswerEffects()): Boolean {
        if (answerEffects.flags["deck_attached"] == true && answerEffects.flags["no_new_ledger"] != true) return false
        if (answerEffects.flags["deck_freestanding"] == true || answerEffects.flags["no_new_ledger"] == true) return true
        val allText = (brief + " " + answerEffects.notes.joinToString(" ") + " " + answerEffects.raw.values.joinToString(" ")).lowercase()
        return Regex("""\bfree[\s-]?standing\b|\bold\s+ledger\s+reused\b|\bno\s+(?:new\s+)?ledger\b|\breuse\s+(?:old\s+)?ledger\b""").containsMatchIn(allText)
    }

    fun isSuppressedByDeckConstraints(
        item: ScopeTaskItem,
        effectiveBrief: String,
        answerEffects: AnswerEffects = AnswerEffects()
    ): Boolean {
        val d = item.description.lowercase()
        if (hasNoNewJoistsConstraint(effectiveBrief, answerEffects)) {
            // Never suppress adding joist hangers or inspecting/cutting back existing joists
            val isHangerOrExistingWork = d.contains("hanger") || d.contains("cut back") ||
                d.contains("inspect") || d.contains("existing joist") || d.contains("reuse")
            if (!isHangerOrExistingWork && NEW_JOIST_TASK_REGEX.containsMatchIn(d)) {
                return true
            }
        }
        if (hasNoNewLedgerConstraint(effectiveBrief, answerEffects)) {
            val isReuseAsRim = d.contains("reuse") || d.contains("existing ledger") || d.contains("old ledger")
            if (!isReuseAsRim && NEW_LEDGER_TASK_REGEX.containsMatchIn(d)) {
                return true
            }
        }
        return false
    }

    fun apply(
        workflow: ScopeWorkflow,
        brief: String = "",
        answerEffects: AnswerEffects = AnswerEffects()
    ): ScopeWorkflow {
        val effectiveBrief = brief.ifBlank { workflow.brief }

        // 1. Sanitize and clean task descriptions, suppress reused valve/supply disconnect/cap/reconnect noise,
        //    and mark non-dimensional tasks as qtyKnown so "Needs measurement" never tags them.
        val cleanedPhases = workflow.phases.mapNotNull { phase ->
            val cleanItems = phase.items.map { item ->
                val cleanDesc = item.description
                    .replace(Regex("""\$?\d+(?:\.\d+)?\s*(?:/|per)\s*\w+""", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("""\$\d+(?:\.\d+)?"""), "")
                    .replace(Regex("""\b(unit cost|material cost|material price|line total)\b.*""", RegexOption.IGNORE_CASE), "")
                    .replace("(", " ")
                    .replace(")", " ")
                    .replace(Regex("""\s+"""), " ")
                    .trim()
                val cleaned = item.copy(description = cleanDesc)
                if (!cleaned.qtyKnown && !ScopeCostCalculator.taskNeedsDimension(cleaned, phase.id)) {
                    cleaned.copy(
                        qty = if (cleaned.qty > 0.0) cleaned.qty else 1.0,
                        qtyKnown = true,
                        qtySource = QtySource.DEFAULT
                    )
                } else {
                    cleaned
                }
            }.filter { item ->
                item.description.isNotBlank() &&
                    !isReusedValveOrSupplyTaskToSuppress(item, effectiveBrief, answerEffects) &&
                    !isSuppressedByDeckConstraints(item, effectiveBrief, answerEffects)
            }

            if (cleanItems.isEmpty() && phase.items.isNotEmpty()) null else phase.copy(items = cleanItems)
        }

        // 2. Deduplicate tasks within phases
        val dedupedPhases = ScopeNormalizer.dedupe(cleanedPhases)

        // 2.5. Conservative primary install phase check: only when brief clearly states remove/replace/install
        //      and drafted scope omitted the install phase/task for that primary.
        val withInstallPhases = ensurePrimaryInstallPhase(dedupedPhases, effectiveBrief, answerEffects)

        // 3. Sort phases in chronological order
        val sortedPhases = withInstallPhases
            .filter { it.id !in answerEffects.excludePhases }
            .sortedBy { Phases.index(it.id) }
            .mapIndexed { idx, phase -> phase.copy(order = idx + 1) }

        // 4. Deterministic post-parse filter: strip unrelated-trade gatekeeper/clarify questions on single-trade jobs
        //    and nonsensical existing-deck questions (new-joist spacing when no new joists; threshold height when raise target stated).
        val explicitTrades = ScopeGenerator.findExplicitTrades(effectiveBrief)
        val activeAllowedTrades = explicitTrades + answerEffects.forcePhases
        val suppressNewJoistQ = hasNoNewJoistsConstraint(effectiveBrief, answerEffects)
        val briefHasRaiseTarget = Regex("""\braise\b[^.\n]{0,35}\b(?:\d+\s*(?:in|inch)|threshold|door)\b|\bjack\b[^.\n]{0,35}\b(?:\d+\s*(?:in|inch)|threshold)\b""", RegexOption.IGNORE_CASE).containsMatchIn(effectiveBrief)

        val distinctGaps = workflow.gaps
            .distinctBy { it.id }
            .filterNot { q ->
                val combined = "${q.id} ${q.prompt} ${q.help}".lowercase()
                val idLower = q.id.lowercase()
                if (suppressNewJoistQ && combined.contains("joist") && (combined.contains("spacing") || combined.contains("on center") || Regex("""\boc\b""").containsMatchIn(combined))) {
                    return@filterNot true
                }
                if (briefHasRaiseTarget && idLower != "q_deck_height" && combined.contains("threshold") && (combined.contains("height") || combined.contains("relative"))) {
                    return@filterNot true
                }
                val mentionedTrade = when {
                    idLower == "gatekeeper_electrical" || combined.contains("electr") || combined.contains("outlet") || combined.contains("circuit") -> Phases.ELECTRICAL
                    idLower == "gatekeeper_plumbing" || combined.contains("plumb") || combined.contains("water line") || combined.contains("hose bib") -> Phases.PLUMBING
                    idLower == "gatekeeper_hvac" || combined.contains("hvac") || combined.contains("duct") -> Phases.HVAC
                    idLower == "gatekeeper_drywall" || (idLower.contains("drywall") && Phases.DRYWALL !in activeAllowedTrades) -> Phases.DRYWALL
                    idLower == "gatekeeper_roofing" -> Phases.ROOFING
                    idLower == "gatekeeper_siding" -> Phases.SIDING
                    else -> null
                }
                if (mentionedTrade == null) {
                    false
                } else if (mentionedTrade in answerEffects.excludePhases) {
                    true
                } else if (mentionedTrade !in activeAllowedTrades) {
                    !ScopeGenerator.isTradePlausibleGatekeeper(effectiveBrief, explicitTrades, mentionedTrade)
                } else {
                    false
                }
            }

        val cleanGaps = QuestionHygiene.deduplicateAndFilter(
            questions = distinctGaps,
            facts = BriefIntakeEngine.extractDeterministic(effectiveBrief, answerEffects.takeoff).facts,
            brief = effectiveBrief,
            answerEffects = answerEffects
        )

        return workflow.copy(
            phases = sortedPhases,
            gaps = cleanGaps
        )
    }

    /**
     * Conservative install phase injection: ONLY adds a missing install phase/task when the brief
     * explicitly specifies removing & replacing (or installing) a primary (e.g. LVP flooring,
     * shower stall, vanity, door) and the drafted phases omitted any non-demo install task for it.
     */
    internal fun ensurePrimaryInstallPhase(
        phases: List<WorkflowPhase>,
        brief: String,
        answerEffects: AnswerEffects = AnswerEffects()
    ): List<WorkflowPhase> {
        if (phases.isEmpty() || brief.isBlank()) return phases
        val required = TakeoffReconciler.extractRequiredPrimaries(brief, null, answerEffects)
            .filter { it.isRemoveAndReplace && !it.isExcluded && !it.isReused }
        if (required.isEmpty()) return phases

        val mutable = phases.toMutableList()
        for (req in required) {
            if (req.expectedPhase in answerEffects.excludePhases) continue
            val hasInstallTask = mutable.any { p ->
                val pLower = p.id.lowercase()
                val isNonDemoPhase = !pLower.contains("demo") && !pLower.contains("clean") && !pLower.contains("site_prep")
                isNonDemoPhase && (
                    p.id.equals(req.expectedPhase, ignoreCase = true) ||
                        p.items.any { it.isIncluded && isInstallTaskForPrimary(it.description, req.category) }
                    )
            }
            if (!hasInstallTask) {
                val trade = when (req.expectedPhase) {
                    Phases.FLOORING -> "flooring"
                    Phases.FIXTURES, Phases.PLUMBING -> "plumbing"
                    Phases.WINDOWS_DOORS, Phases.FINISH_CARPENTRY -> "carpenter"
                    else -> req.expectedPhase
                }
                val installTask = ScopeTaskItem(
                    phaseId = req.expectedPhase,
                    description = "Install new ${req.displayName}",
                    trade = trade,
                    qty = if (req.qtyKnown && req.qty > 0.0) req.qty else 1.0,
                    unit = req.unit,
                    qtyKnown = req.qtyKnown,
                    qtySource = if (req.qtyKnown) QtySource.MEASURED else QtySource.UNKNOWN,
                    isIncluded = true
                )
                mutable.add(
                    WorkflowPhase(
                        id = req.expectedPhase,
                        name = "${Phases.display(req.expectedPhase)} Installation",
                        order = mutable.size + 1,
                        isIncluded = true,
                        items = listOf(installTask)
                    )
                )
            }
        }
        return mutable
    }

    private fun isInstallTaskForPrimary(desc: String, category: String): Boolean {
        val d = desc.lowercase()
        val isInstallVerb = d.contains("install") || d.contains("lay ") || d.contains("set ") || d.contains("hang ") || d.contains("mount")
        if (!isInstallVerb || d.contains("remove") || d.contains("demo") || d.contains("tear out")) return false
        return when (category) {
            "flooring" -> d.contains("lvp") || d.contains("vinyl") || d.contains("flooring") || d.contains("tile") || d.contains("hardwood") || d.contains("plank")
            "door" -> d.contains("door") && !d.contains("rough opening")
            "window" -> d.contains("window")
            "vanity" -> d.contains("vanity")
            "sink" -> d.contains("sink")
            "shower" -> d.contains("shower")
            "toilet" -> d.contains("toilet")
            "trim" -> d.contains("trim") || d.contains("baseboard") || d.contains("casing")
            else -> d.contains(category)
        }
    }
}
