package com.dmgallery.campfire.research

import com.dmgallery.campfire.ResponseBudgetPolicy

object ReportComposer {

    const val SYNTHESIS_RULES =
        "You are writing a research report. Use ONLY the RESEARCH EVIDENCE provided; each evidence line starts with its source number in [brackets]. " +
            "Cite claims inline as [n]. Organize with short headings, lead with the direct answer, give concrete specifics (numbers, part names, standards) " +
            "copied exactly from the evidence, state conflicts between sources and gaps plainly, and finish with a brief conclusion or recommendation. " +
            "Do not invent sources, URLs or figures, and do not write a Sources list (the app adds it)."

    fun buildEvidenceContext(
        packed: PackedEvidence,
        uncovered: List<String>,
        reportTokens: Int
    ): String = buildString {
        append("=== RESEARCH EVIDENCE ===\n")
        append(SYNTHESIS_RULES).append("\n")
        append(ResponseBudgetPolicy.buildLengthGuidance(reportTokens, ResponseBudgetPolicy.BudgetMode.DEEP_RESEARCH_SYNTHESIS)).append("\n\n")
        append(packed.block)
        if (uncovered.isNotEmpty()) {
            append("\n\nTopics with little or no evidence found (say so in the report): ")
            append(uncovered.joinToString("; "))
        }
        append("\n=== END RESEARCH EVIDENCE ===")
    }

    fun synthesisUserPrompt(question: String): String =
        "Write the research report answering this question using the research evidence above:\n${question.trim()}"

    private val CITATION_REGEX = Regex("""\[(\d{1,3})]""")
    private val MODEL_SOURCES_SECTION = Regex("""(?is)\n+\s*(?:#{1,4}\s*)?\**\s*(?:sources|references)\s*\**\s*:?\s*\n.*$""")

    fun stripInvalidCitations(text: String, validIds: Set<Int>): String =
        CITATION_REGEX.replace(text) { m ->
            val id = m.groupValues[1].toIntOrNull()
            if (id != null && id in validIds) m.value else ""
        }.replace(Regex("""[ \t]{2,}"""), " ").replace(Regex(""" +([.,;:])"""), "$1")

    fun citedIds(text: String, validIds: Set<Int>): Set<Int> =
        CITATION_REGEX.findAll(text).mapNotNull { it.groupValues[1].toIntOrNull() }.filter { it in validIds }.toSet()

    /** Validates citations, removes any model-written Sources list, and appends a deterministic one. */
    fun finalizeReport(
        text: String,
        sources: List<ResearchSource>,
        usedSourceIds: Set<Int>
    ): String {
        val valid = sources.filter { it.id in usedSourceIds }
        val validIds = valid.map { it.id }.toSet()
        val body = stripInvalidCitations(text.replace(MODEL_SOURCES_SECTION, "").trim(), validIds)
        val cited = citedIds(body, validIds)
        val listed = valid.filter { cited.isEmpty() || it.id in cited }
        if (listed.isEmpty()) return body
        return buildString {
            append(body)
            append("\n\n**Sources**\n")
            listed.forEach { s ->
                val dom = s.domain.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()
                append("[${s.id}] ${s.title.take(90)}$dom")
                if (s.url.isNotBlank()) append(" (${s.url})")
                append('\n')
            }
        }.trimEnd()
    }

    /** One-line summary kept in the message stats field. */
    fun statsLine(sources: Int, elapsedMs: Long, timedOut: Boolean): String =
        "Deep research • $sources source(s) • ${elapsedMs / 1000}s" + if (timedOut) " • time budget reached" else ""
}
