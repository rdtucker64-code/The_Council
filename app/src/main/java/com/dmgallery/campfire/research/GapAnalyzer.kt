package com.dmgallery.campfire.research

import org.json.JSONObject

object GapAnalyzer {

    const val SYSTEM_PROMPT =
        "You review research coverage. For each sub-question you get a short evidence digest. " +
            "List sub-questions that still lack concrete, specific evidence and give 1-2 NEW search queries for each " +
            "(different wording than before). If coverage is good, return an empty list. " +
            "Output ONLY JSON: {\"gaps\":[{\"id\":1,\"queries\":[\"query\"]}]}"

    const val MAX_GAPS = 3

    fun buildPrompt(plan: List<SubQuestion>, notes: List<EvidenceNote>): String = buildString {
        for (sq in plan) {
            val sqNotes = notes.filter { it.subQuestionId == sq.id }
            val srcCount = sqNotes.map { it.sourceId }.distinct().size
            val first = sqNotes.firstOrNull()?.facts?.firstOrNull()?.take(120) ?: "(no evidence)"
            append("${sq.id}. ${sq.text} — $srcCount source(s). Example: $first\n")
        }
        append("\nPreviously tried queries: ")
        append(plan.flatMap { it.queries }.joinToString("; ").take(400))
        append("\nOutput JSON.")
    }

    fun parse(raw: String?, plan: List<SubQuestion>): List<SubQuestion>? {
        val text = raw.orEmpty().replace(Regex("```(?:json)?", RegexOption.IGNORE_CASE), "").replace("```", "").trim()
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return try {
            val arr = JSONObject(text.substring(start, end + 1)).optJSONArray("gaps") ?: return null
            val out = mutableListOf<SubQuestion>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val sq = plan.firstOrNull { it.id == obj.optInt("id", -1) } ?: continue
                val qs = mutableListOf<String>()
                val qArr = obj.optJSONArray("queries")
                if (qArr != null) {
                    for (j in 0 until qArr.length()) {
                        val q = qArr.optString(j, "").trim()
                        if (q.length >= 3 && qs.none { it.equals(q, true) }) qs.add(q.take(90))
                        if (qs.size >= 2) break
                    }
                }
                if (qs.isNotEmpty() && out.none { it.id == sq.id }) out.add(sq.copy(queries = qs))
                if (out.size >= MAX_GAPS) break
            }
            out
        } catch (_: Throwable) {
            null
        }
    }

    /** Deterministic fallback: re-query any sub-question backed by fewer than 2 distinct sources. */
    fun fallback(plan: List<SubQuestion>, notes: List<EvidenceNote>): List<SubQuestion> =
        plan.filter { sq -> notes.filter { it.subQuestionId == sq.id }.map { it.sourceId }.distinct().size < 2 }
            .take(MAX_GAPS)
            .map { sq ->
                val base = sq.queries.firstOrNull() ?: sq.text
                sq.copy(queries = listOf("$base guide", "$base expert advice"))
            }
}
