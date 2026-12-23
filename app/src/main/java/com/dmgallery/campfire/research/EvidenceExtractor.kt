package com.dmgallery.campfire.research

import com.dmgallery.campfire.SessionFactsScribe

object EvidenceExtractor {

    const val SYSTEM_PROMPT =
        "You extract evidence from one source for a research report. List only facts from the SOURCE that help answer the SUB-QUESTION, " +
            "as at most 6 terse bullets starting with '- '. Copy numbers, units, part names, model names and codes exactly as written. " +
            "Do not add anything that is not in the SOURCE. If the source is irrelevant, output NONE."

    const val MAX_SOURCE_CHARS = 2500

    fun buildPrompt(subQuestion: SubQuestion, source: RawSource): String = buildString {
        append("SUB-QUESTION: ").append(subQuestion.text).append("\n\n")
        append("SOURCE (").append(source.title.take(100)).append("):\n")
        append(source.text.take(MAX_SOURCE_CHARS))
        append("\n\nBullets:")
    }

    fun parseBullets(raw: String): List<String> {
        val cleaned = raw.replace(Regex("```[a-zA-Z]*"), "").replace("```", "").trim()
        if (cleaned.isBlank() || cleaned.equals("NONE", ignoreCase = true)) return emptyList()
        val out = mutableListOf<String>()
        for (line in cleaned.lines()) {
            val t = line.trim()
            if (t.isBlank() || t.equals("NONE", true) || t.equals("- NONE", true)) continue
            val body = when {
                t.startsWith("- ") || t.startsWith("* ") || t.startsWith("• ") -> t.substring(2).trim()
                t.startsWith("-") || t.startsWith("*") || t.startsWith("•") -> t.substring(1).trim()
                Regex("""^\d+[.)]\s+""").containsMatchIn(t) -> t.replace(Regex("""^\d+[.)]\s+"""), "")
                else -> continue
            }
            if (body.length < 5) continue
            out.add(body.take(240))
            if (out.size >= 6) break
        }
        return out
    }

    /** Drops bullets whose numbers/codes do not appear verbatim in the source text. */
    fun verify(bullets: List<String>, sourceText: String): List<String> =
        SessionFactsScribe.filterHallucinatedBullets(bullets, sourceText)

    fun extractVerified(raw: String, sourceText: String): List<String> = verify(parseBullets(raw), sourceText)
}
