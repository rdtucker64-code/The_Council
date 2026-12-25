package com.dmgallery.campfire.estimator

import android.util.Log
import org.json.JSONObject

/**
 * STRUCTURED JSON TAKEOFF ENGINE
 * ─────────────────────────────────────────────────────────────────────────────
 * Stage 5 of the "Chat Scopes, Code Does Math" estimator pivot:
 *
 *   Approved Scope + Structured Facts + Exclusions -> JSON Takeoff Lines ONLY
 *
 * Contract:
 *  - Model proposes: phase, item, quantity, unit, supply, basis, confidence
 *    (and optional estimated_unit_cost strictly as an unverified placeholder).
 *  - Model NEVER supplies trusted totals: any `total`, `line_total`, `subtotal`,
 *    `grand_total`, or `phase_total` fields are explicitly ignored.
 *  - If JSON is invalid, retries ONCE with exact schema error feedback; if still
 *    invalid, returns `succeeded = false` with an explicit warning so the caller
 *    falls back visibly and never silently invents totals.
 */
object JsonTakeoffEngine {

    private const val TAG = "JsonTakeoffEngine"

    data class ProposedTakeoffLine(
        val phase: String,
        val item: String,
        val quantity: Double?,
        val unit: String,
        val supply: String = "contractor",
        val basis: String = "",
        val confidence: Double = 0.80,
        val estimatedUnitCost: Double = 0.0,
        val searchTerm: String = "",
        val malformedReason: String? = null
    )

    data class JsonTakeoffResult(
        val lines: List<ProposedTakeoffLine>,
        val succeeded: Boolean,
        val retried: Boolean = false,
        val warnings: List<String> = emptyList()
    )

    suspend fun propose(
        brief: String,
        approvedScope: ScopeWorkflow,
        facts: List<StructuredFact>,
        exclusions: List<String>,
        answerEffects: AnswerEffects,
        session: LlmSession
    ): JsonTakeoffResult {
        val activePhases = approvedScope.phases.filter { it.isIncluded && it.items.any { t -> t.isIncluded } }
        if (activePhases.isEmpty()) {
            return JsonTakeoffResult(emptyList(), succeeded = false)
        }

        val validPhaseIds = activePhases.map { it.id }
        val phaseNames = activePhases.associate { it.id to it.name }

        val systemPrompt = """
            You are a senior construction estimator producing a structured material takeoff from an APPROVED scope of work.
            Return ONLY a single valid JSON object matching this exact schema (no markdown fences, no commentary, no totals):
            {
              "lines": [
                {
                  "phase": "Wall Framing",
                  "item": "2x6 x 104-5/8 in KD framing stud",
                  "quantity": 105,
                  "unit": "ea",
                  "supply": "contractor",
                  "basis": "120 lf perimeter at 16 in OC plus corners/waste",
                  "confidence": 0.85,
                  "estimated_unit_cost": 9.50
                }
              ]
            }

            STRICT RULES:
            1. Propose material lines ONLY for tasks in the APPROVED SCOPE. Do NOT add phases or items outside approved scope.
            2. Do NOT include any item listed under EXCLUSIONS. Never bill tarps or drop cloths (ram board / dust barrier is billable only when used).
            3. Every line MUST have a numeric quantity (> 0) and an explicit unit (ea, sheet, lf, sqft, box, roll, bag, gal, pack, carton, lbs).
            4. NEVER compute or include line totals, phase subtotals, markup, or grand totals — code computes all math.
            5. Set "supply" to "customer" for client/homeowner-supplied primaries, and "contractor" for contractor-supplied items and companion fasteners/hardware.
            6. Provide a concise "basis" explaining how the quantity was derived from the structured facts/dimensions.
            7. If a task is pure labor/demo/inspection with no materials, emit no material line for it.
        """.trimIndent()

        val userPrompt = buildString {
            appendLine("PROJECT BRIEF:")
            appendLine(brief.trim())
            appendLine()
            if (facts.isNotEmpty()) {
                appendLine("STRUCTURED FACTS:")
                facts.forEach { f ->
                    val u = if (f.unit.isNotBlank()) " ${f.unit}" else ""
                    appendLine("  - ${f.key} = ${f.value}$u (${f.source})")
                }
                appendLine()
            }
            if (exclusions.isNotEmpty()) {
                appendLine("EXCLUSIONS (DO NOT INCLUDE):")
                exclusions.distinct().forEach { appendLine("  - $it") }
                appendLine()
            }
            if (answerEffects.notes.isNotEmpty()) {
                appendLine("CLARIFIED DECISIONS:")
                answerEffects.notes.forEach { appendLine("  - $it") }
                appendLine()
            }
            appendLine("APPROVED SCOPE CONTRACT:")
            for (p in activePhases) {
                appendLine("PHASE [${p.id}] ${p.name}:")
                p.items.filter { it.isIncluded }.forEach { t ->
                    val qtyStr = if (t.qtyKnown && t.qty > 0.0) "${t.qty} ${t.unit}" else "unknown"
                    appendLine("  - ${t.description} [Qty: $qtyStr] [Trade: ${t.trade}]")
                }
            }
        }

        var raw = try {
            session.generate(
                system = systemPrompt,
                user = userPrompt,
                maxTokens = 2600,
                temperature = 0.15,
                thinking = false
            )
        } catch (t: Throwable) {
            Log.w(TAG, "JSON takeoff generation failed: ${t.message}")
            return JsonTakeoffResult(
                lines = emptyList(),
                succeeded = false,
                warnings = listOf(EstimatorErrorMapper.toUserSafeMessage(t, "Model takeoff was temporarily unavailable — fell back visibly to code estimator."))
            )
        }

        var attempt = parseJson(raw, validPhaseIds, phaseNames)
        if (attempt.error == null) {
            return JsonTakeoffResult(lines = attempt.lines, succeeded = true, retried = false)
        }

        // Repair retry ONCE with exact schema error feedback
        val repairPrompt = "Your previous JSON was invalid: ${attempt.error}. " +
            "Return ONLY a single valid JSON object {\"lines\":[{\"phase\":\"...\",\"item\":\"...\",\"quantity\":1,\"unit\":\"ea\",\"supply\":\"contractor\",\"basis\":\"...\",\"confidence\":0.8}]} with no prose or markdown."
        raw = try {
            session.generate(
                system = systemPrompt,
                user = "$userPrompt\n\n$repairPrompt",
                maxTokens = 2600,
                temperature = 0.1,
                thinking = false
            )
        } catch (t: Throwable) {
            return JsonTakeoffResult(
                lines = emptyList(),
                succeeded = false,
                retried = true,
                warnings = listOf(EstimatorErrorMapper.toUserSafeMessage(t, "Model takeoff was temporarily unavailable — fell back visibly to code estimator."))
            )
        }

        attempt = parseJson(raw, validPhaseIds, phaseNames)
        if (attempt.error == null) {
            return JsonTakeoffResult(lines = attempt.lines, succeeded = true, retried = true)
        }

        return JsonTakeoffResult(
            lines = emptyList(),
            succeeded = false,
            retried = true,
            warnings = listOf("Model takeoff JSON remained invalid after 1 repair retry (${attempt.error}) — fell back visibly; verify quantities.")
        )
    }

    internal data class ParsedTakeoffAttempt(
        val lines: List<ProposedTakeoffLine> = emptyList(),
        val error: String? = null
    )

    /**
     * Pure JSON parser for takeoff lines.
     * Deliberately ignores any model-supplied total/subtotal/grand_total fields.
     * Preserves malformed line entries (missing unit or non-positive quantity) with
     * [ProposedTakeoffLine.malformedReason] so [TakeoffValidator] flags them explicitly.
     */
    internal fun parseJson(
        raw: String,
        validPhaseIds: List<String>,
        phaseNames: Map<String, String> = emptyMap()
    ): ParsedTakeoffAttempt {
        val jsonText = BriefIntakeEngine.extractJsonObject(raw)
            ?: return ParsedTakeoffAttempt(error = "No JSON object found")

        return try {
            val root = JSONObject(jsonText)
            val arr = root.optJSONArray("lines")
                ?: return ParsedTakeoffAttempt(error = "Missing required 'lines' JSON array")

            val out = mutableListOf<ProposedTakeoffLine>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val item = obj.optString("item", "")
                    .ifBlank { obj.optString("description", "") }
                    .replace("(", " ")
                    .replace(")", " ")
                    .replace(Regex("""\s+"""), " ")
                    .trim()
                if (item.isBlank()) continue

                val rawPhase = obj.optString("phase", "").trim()
                val resolvedPhase = resolvePhaseId(rawPhase, validPhaseIds, phaseNames)

                // Quantity parsing — preserve null/negative/zero/NaN so TakeoffValidator flags explicitly
                val rawQtyObj = if (obj.has("quantity")) obj.opt("quantity") else obj.opt("qty")
                val parsedQty: Double? = when (rawQtyObj) {
                    is Number -> rawQtyObj.toDouble().takeIf { it.isFinite() }
                    is String -> rawQtyObj.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
                    else -> null
                }

                val rawUnit = obj.optString("unit", "").trim()
                val supply = obj.optString("supply", "contractor").trim().lowercase().ifBlank { "contractor" }
                val basis = obj.optString("basis", "").trim()
                val confidence = obj.optDouble("confidence", 0.80).let { if (it.isFinite()) it.coerceIn(0.0, 1.0) else 0.80 }

                // Optional unit cost placeholder (NEVER read line_total / total / subtotal / grand_total)
                val estUnitCost = listOf("estimated_unit_cost", "est_unit_cost", "unit_cost")
                    .firstNotNullOfOrNull { k ->
                        if (obj.has(k)) obj.optDouble(k, Double.NaN).takeIf { it.isFinite() && it >= 0.0 } else null
                    } ?: 0.0

                val searchTerm = obj.optString("search_term", "").trim()

                val malformed = when {
                    rawUnit.isBlank() -> "missing unit"
                    parsedQty == null -> "missing or non-numeric quantity"
                    parsedQty <= 0.0 -> "non-positive quantity ($parsedQty)"
                    else -> null
                }

                out.add(
                    ProposedTakeoffLine(
                        phase = resolvedPhase,
                        item = item,
                        quantity = parsedQty,
                        unit = rawUnit,
                        supply = supply,
                        basis = basis,
                        confidence = confidence,
                        estimatedUnitCost = estUnitCost,
                        searchTerm = searchTerm,
                        malformedReason = malformed
                    )
                )
            }
            ParsedTakeoffAttempt(lines = out)
        } catch (e: Exception) {
            ParsedTakeoffAttempt(error = e.message ?: "Malformed JSON")
        }
    }

    private fun resolvePhaseId(
        rawPhase: String,
        validPhaseIds: List<String>,
        phaseNames: Map<String, String>
    ): String {
        if (validPhaseIds.isEmpty()) return rawPhase.ifBlank { Phases.FRAMING }
        val cleaned = rawPhase.trim().lowercase()
        val slug = cleaned.replace(Regex("""[\s-]+"""), "_")
        validPhaseIds.firstOrNull { it.equals(slug, ignoreCase = true) }?.let { return it }
        phaseNames.entries.firstOrNull { it.value.equals(rawPhase, ignoreCase = true) }?.let { return it.key }
        phaseNames.entries.firstOrNull {
            it.value.lowercase().contains(cleaned) || cleaned.contains(it.value.lowercase())
        }?.let { return it.key }
        validPhaseIds.firstOrNull { it.contains(slug, ignoreCase = true) || slug.contains(it, ignoreCase = true) }?.let { return it }
        // Preserve unmapped phase label so TakeoffReconciler can flag it as an orphan rather than silently attaching it
        return if (slug.isNotBlank()) slug else validPhaseIds.first()
    }
}
