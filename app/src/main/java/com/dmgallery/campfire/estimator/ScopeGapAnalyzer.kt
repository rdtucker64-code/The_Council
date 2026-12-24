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
                    !isReusedValveOrSupplyTaskToSuppress(item, effectiveBrief, answerEffects)
            }

            if (cleanItems.isEmpty() && phase.items.isNotEmpty()) null else phase.copy(items = cleanItems)
        }

        // 2. Deduplicate tasks within phases
        val dedupedPhases = ScopeNormalizer.dedupe(cleanedPhases)

        // 3. Sort phases in chronological order
        val sortedPhases = dedupedPhases
            .filter { it.id !in answerEffects.excludePhases }
            .sortedBy { Phases.index(it.id) }
            .mapIndexed { idx, phase -> phase.copy(order = idx + 1) }

        // 4. Deterministic post-parse filter: strip unrelated-trade gatekeeper/clarify questions on single-trade jobs
        val explicitTrades = ScopeGenerator.findExplicitTrades(effectiveBrief)
        val activeAllowedTrades = explicitTrades + answerEffects.forcePhases
        val distinctGaps = workflow.gaps
            .distinctBy { it.id }
            .filterNot { q ->
                val combined = "${q.id} ${q.prompt} ${q.help}".lowercase()
                val idLower = q.id.lowercase()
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

        return workflow.copy(
            phases = sortedPhases,
            gaps = distinctGaps
        )
    }
}
