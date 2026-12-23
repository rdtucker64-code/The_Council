package com.dmgallery.campfire.research

import com.dmgallery.campfire.DynamicRetriever
import org.json.JSONObject

object ResearchPlanner {

    const val SYSTEM_PROMPT =
        "You plan web research for an on-device assistant. Break the user's question into distinct, " +
            "answerable sub-questions that together cover it, and write 1-2 specific keyword search queries for each. " +
            "Include real part names, models, standards, or species when known. " +
            "Output ONLY valid JSON: {\"subQuestions\":[{\"q\":\"sub-question\",\"queries\":[\"query 1\",\"query 2\"]}]}"

    fun buildPrompt(ctx: ResearchContext, depth: ResearchDepth): String = buildString {
        if (ctx.sessionNotes.isNotBlank()) {
            append("SESSION FACTS:\n").append(ctx.sessionNotes.trim().take(500)).append("\n\n")
        }
        if (ctx.recentContext.isNotBlank()) {
            append("RECENT CONVERSATION:\n").append(ctx.recentContext.trim().take(500)).append("\n\n")
        }
        append("QUESTION:\n").append(ctx.question.trim().take(700))
        append("\n\nWrite at most ${depth.subQuestions} sub-questions. Output JSON.")
    }

    fun parse(raw: String?, question: String, depth: ResearchDepth): List<SubQuestion> {
        val text = raw.orEmpty()
            .replace(Regex("```(?:json)?", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .trim()
        val out = mutableListOf<SubQuestion>()
        try {
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            if (start >= 0 && end > start) {
                val arr = JSONObject(text.substring(start, end + 1)).optJSONArray("subQuestions")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val q = obj.optString("q", "").trim()
                        if (q.length < 4) continue
                        val qs = mutableListOf<String>()
                        val qArr = obj.optJSONArray("queries")
                        if (qArr != null) {
                            for (j in 0 until qArr.length()) {
                                val s = qArr.optString(j, "").trim()
                                if (s.length >= 3 && qs.none { it.equals(s, true) }) qs.add(s.take(90))
                                if (qs.size >= 2) break
                            }
                        }
                        if (qs.isEmpty()) qs.add(DynamicRetriever.extractFallbackQuery(q).ifBlank { q.take(90) })
                        if (out.none { it.text.equals(q, true) }) out.add(SubQuestion(out.size + 1, q.take(160), qs))
                        if (out.size >= depth.subQuestions) break
                    }
                }
            }
        } catch (_: Throwable) {
            // fall through to deterministic fallback
        }
        return out.ifEmpty { fallback(question, depth) }
    }

    /** Deterministic plan used when the model output is unusable. */
    fun fallback(question: String, depth: ResearchDepth): List<SubQuestion> {
        val base = DynamicRetriever.extractFallbackQuery(question).ifBlank { question.trim().take(80) }
        val variants = listOf(
            question.trim().take(160) to listOf(base),
            "Specifications and key facts: $base" to listOf("$base specifications"),
            "Common problems, pitfalls or alternatives: $base" to listOf("$base problems", "$base alternatives"),
            "Costs, standards or requirements: $base" to listOf("$base cost", "$base requirements"),
            "Best practices and expert guidance: $base" to listOf("$base best practices"),
            "Recent changes or current status: $base" to listOf("$base latest")
        )
        return variants.take(depth.subQuestions).mapIndexed { i, (q, qs) -> SubQuestion(i + 1, q, qs) }
    }
}
