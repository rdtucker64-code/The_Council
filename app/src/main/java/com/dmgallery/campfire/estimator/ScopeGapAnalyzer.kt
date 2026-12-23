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

    fun apply(
        workflow: ScopeWorkflow,
        brief: String = "",
        answerEffects: AnswerEffects = AnswerEffects()
    ): ScopeWorkflow {
        // 1. Sanitize and clean task descriptions
        val cleanedPhases = workflow.phases.map { phase ->
            val cleanItems = phase.items.map { item ->
                val cleanDesc = item.description
                    .replace(Regex("""\$?\d+(?:\.\d+)?\s*(?:/|per)\s*\w+""", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("""\$\d+(?:\.\d+)?"""), "")
                    .replace(Regex("""\b(unit cost|material cost|material price|line total)\b.*""", RegexOption.IGNORE_CASE), "")
                    .replace("(", " ")
                    .replace(")", " ")
                    .replace(Regex("""\s+"""), " ")
                    .trim()
                item.copy(description = cleanDesc)
            }.filter { it.description.isNotBlank() }

            phase.copy(items = cleanItems)
        }

        // 2. Deduplicate tasks within phases
        val dedupedPhases = ScopeNormalizer.dedupe(cleanedPhases)

        // 3. Sort phases in chronological order
        val sortedPhases = dedupedPhases
            .filter { it.id !in answerEffects.excludePhases }
            .sortedBy { Phases.index(it.id) }
            .mapIndexed { idx, phase -> phase.copy(order = idx + 1) }

        // 4. Deterministic post-parse filter: strip unrelated-trade gatekeeper/clarify questions on single-trade jobs
        val effectiveBrief = brief.ifBlank { workflow.brief }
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
