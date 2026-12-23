package com.dmgallery.campfire.research

object EvidencePacker {

    fun approxTokens(s: String): Int = (s.length / 3.5).toInt() + 1

    /** Tokens available for the evidence block inside the synthesis prompt. */
    fun evidenceBudgetTokens(
        contextWindow: Int,
        systemPromptTokens: Int,
        reportTokens: Int,
        thinkingBudget: Int,
        questionTokens: Int
    ): Int = (contextWindow - systemPromptTokens - reportTokens - thinkingBudget - questionTokens - 256).coerceAtLeast(600)

    /**
     * Deterministic reduce step: drops facts duplicated across sources (keeping the first, usually the
     * highest-ranked) and keeps at most 4 facts per source so the packer has more sources to choose from.
     */
    fun compress(notes: List<EvidenceNote>): List<EvidenceNote> {
        val seen = HashSet<String>()
        return notes.mapNotNull { n ->
            val facts = n.facts.filter { seen.add(it.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()) }.take(4)
            if (facts.isEmpty()) null else n.copy(facts = facts)
        }
    }

    fun totalNoteTokens(notes: List<EvidenceNote>): Int =
        notes.sumOf { n -> n.facts.sumOf { approxTokens(it) + 2 } + 8 }

    private fun noteLine(note: EvidenceNote, sources: Map<Int, ResearchSource>): String {
        val src = sources[note.sourceId]
        val dom = src?.domain?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        return "[${note.sourceId}]$dom " + note.facts.joinToString(" • ")
    }

    /**
     * Greedy round-robin across sub-questions so each topic gets coverage; within a sub-question,
     * higher-authority sources come first. The returned block never exceeds [budgetTokens].
     */
    fun pack(
        plan: List<SubQuestion>,
        sources: List<ResearchSource>,
        notes: List<EvidenceNote>,
        budgetTokens: Int
    ): PackedEvidence {
        val byId = sources.associateBy { it.id }
        val queues = plan.associate { sq ->
            sq.id to ArrayDeque(
                notes.filter { it.subQuestionId == sq.id && it.facts.isNotEmpty() }
                    .sortedByDescending { byId[it.sourceId]?.authority ?: 0 }
            )
        }
        val chosen = plan.associate { it.id to mutableListOf<String>() }
        val used = LinkedHashSet<Int>()
        var spent = plan.sumOf { approxTokens(it.text) + 8 }
        var trimmed = false
        var progressed = true
        while (progressed) {
            progressed = false
            for (sq in plan) {
                val next = queues[sq.id]?.firstOrNull() ?: continue
                val line = noteLine(next, byId)
                val cost = approxTokens(line) + 2
                if (spent + cost > budgetTokens) {
                    queues[sq.id]?.removeFirst()
                    trimmed = true
                    progressed = true
                    continue
                }
                queues[sq.id]?.removeFirst()
                chosen[sq.id]?.add(line)
                used.add(next.sourceId)
                spent += cost
                progressed = true
            }
        }
        val block = buildString {
            for (sq in plan) {
                val lines = chosen[sq.id].orEmpty()
                if (lines.isEmpty()) continue
                append("## ").append(sq.text).append('\n')
                lines.forEach { append(it).append('\n') }
                append('\n')
            }
        }.trimEnd()
        return PackedEvidence(block = block, usedSourceIds = used, trimmed = trimmed)
    }
}
