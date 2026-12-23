package com.dmgallery.campfire.estimator

/**
 * Generic scope normalization and deduplication.
 * Ensures phases do not contain duplicate or near-identical tasks.
 */
object ScopeNormalizer {

    fun dedupe(phases: List<WorkflowPhase>): List<WorkflowPhase> {
        return phases.map { phase ->
            val seen = mutableSetOf<String>()
            val distinctItems = mutableListOf<ScopeTaskItem>()

            for (item in phase.items) {
                val key = normalizeTaskText(item.description)
                if (key.isNotBlank() && seen.add(key)) {
                    distinctItems.add(item)
                }
            }

            phase.copy(items = distinctItems)
        }
    }

    private fun normalizeTaskText(text: String): String {
        return text.lowercase()
            .replace(Regex("""\([^)]*\)"""), " ")
            .replace(Regex("""\[[^\]]*\]"""), " ")
            .replace(Regex("""[^a-z0-9]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }
}
