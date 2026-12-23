package com.dmgallery.campfire.estimator

import android.util.Log

/**
 * GENERAL LLM MATERIAL TAKEOFF ENGINE (NON-FORMULA TASKS)
 * ─────────────────────────────────────────────────────────────────────────────
 * Invoked ONLY for approved scope tasks that do not match one of the 4 exact
 * deterministic [TradeFormulas] (framing wall, drywall, painting, flooring).
 *
 * Avoids hardcoding trade-specific material catalogs (which cause unrelated
 * drop-cloth/nail junk). Instead, sends the approved unmatched tasks, original
 * brief, and clarifier answers in a single batched LLM call and parses
 * structured `TAKEOFF:` rows:
 *
 *   TAKEOFF: <phase_id> | <item> | <qty|unknown> | <unit> | <search_term> | <major|consumable> | <est_unit_cost>
 *
 * - `major` items become billable material lines matched against [CostBookMatcher].
 * - `consumable` items (fasteners, caulk, tape, adhesives, shims, rags) are
 *   dropped from the itemized list and covered by an editable Supplies &
 *   Consumables percentage fee on materials.
 */
object LlmTakeoffEngine {

    private const val TAG = "LlmTakeoffEngine"

    /** Default percentage of materials when consumables are rolled into a Supplies & Consumables fee. */
    const val DEFAULT_SUPPLIES_PCT = 0.08

    data class TakeoffItem(
        val phaseId: String,
        val description: String,
        val qty: Double,
        val unit: String,
        val searchTerm: String,
        val isConsumable: Boolean,
        val estimatedUnitCost: Double,
        val needsMeasurement: Boolean
    )

    data class TakeoffResult(
        val majorByPhase: Map<String, List<TakeoffItem>>,
        val droppedConsumableCount: Int,
        val succeeded: Boolean
    )

    suspend fun extract(
        brief: String,
        unmatchedTasksByPhase: Map<String, List<ScopeTaskItem>>,
        phaseNames: Map<String, String>,
        answerEffects: AnswerEffects,
        excludedDescriptions: List<String>,
        session: LlmSession
    ): TakeoffResult {
        if (unmatchedTasksByPhase.isEmpty()) {
            return TakeoffResult(emptyMap(), 0, succeeded = false)
        }

        val validPhaseIds = unmatchedTasksByPhase.keys.toList()
        val systemPrompt = """
            You are a senior construction estimator performing a bill-of-materials takeoff.
            Convert ONLY the listed APPROVED TASKS into structured material line items.

            RULES:
            1. List ONLY genuine materials required by the APPROVED TASKS and PROJECT BRIEF. Never invent unrelated trades, drop cloths, trash bags, or items listed under EXCLUDED.
            2. Do NOT use parentheses ( ) in item descriptions.
            3. Tag each material as either:
               - major: primary structural, architectural, finish, or fixture materials (e.g. windows, doors, lumber, decking, railings, balusters, posts, trim, siding, roofing, cabinetry, fixtures).
               - consumable: fasteners, nails, screws, caulk, sealant, flashing tape, adhesive, sandpaper, shims, rags, blades. Consumables are automatically folded into a supplies percentage.
            4. Provide a short 2 to 4 word plain search_term for matching the contractor's receipt price book (e.g. 36x60 window, pt deck railing, turned baluster, 4x4 pt post).
            5. For quantities:
               - Use exact quantities from the tasks or brief (e.g. 4x 36x60 windows = 4 ea, 1x 28x45 window = 1 ea, 32 lf deck railing, 28 lf stair railing).
               - When a quantity can be derived by standard trade math from given dimensions (e.g. balusters at 4 in. max spacing = ~3 per lf; support posts at corners/stairs/ends), compute it explicitly.
               - If a quantity is genuinely unknown and cannot be derived from the brief or tasks, write unknown for qty.
            6. Provide a realistic contractor unit cost estimate in USD as est_unit_cost (used only as an unverified placeholder if no receipt matches).
            7. If a task is pure labor/demo/inspection with no materials, emit nothing for it.
            8. Output ONLY plain TAKEOFF lines in the exact pipe-delimited format below (no markdown, no commentary):

            TAKEOFF: <phase_id> | <item_description> | <qty_or_unknown> | <unit> | <short_search_term> | <major|consumable> | <est_unit_cost>
        """.trimIndent()

        val userPrompt = buildString {
            appendLine("PROJECT BRIEF:")
            appendLine(brief.trim())
            appendLine()
            if (answerEffects.notes.isNotEmpty() || answerEffects.takeoff.isNotEmpty() || answerEffects.flags.isNotEmpty()) {
                appendLine("CLARIFIER ANSWERS & FACTS:")
                answerEffects.takeoff.forEach { (k, v) -> appendLine("  - $k = $v") }
                answerEffects.notes.forEach { appendLine("  - $it") }
                answerEffects.flags.filterValues { it }.keys.forEach { appendLine("  - flag:$it = true") }
                appendLine()
            }
            if (excludedDescriptions.isNotEmpty()) {
                appendLine("EXCLUDED (DO NOT INCLUDE):")
                excludedDescriptions.distinct().take(15).forEach { appendLine("  - $it") }
                appendLine()
            }
            appendLine("APPROVED TASKS NEEDING MATERIAL TAKEOFF:")
            for ((phaseId, tasks) in unmatchedTasksByPhase) {
                val pName = phaseNames[phaseId] ?: Phases.display(phaseId)
                appendLine("PHASE_ID: $phaseId ($pName)")
                for (t in tasks) {
                    val qtyLabel = if (!t.qtyKnown || t.qty <= 0.0) "unknown" else "${t.qty} ${t.unit}"
                    appendLine("  - ${t.description} [Qty: $qtyLabel] [Trade: ${t.trade}]")
                }
            }
        }

        val raw = try {
            session.generate(
                system = systemPrompt,
                user = userPrompt,
                maxTokens = 3000,
                temperature = 0.15,
                thinking = false
            )
        } catch (t: Throwable) {
            Log.w(TAG, "LLM takeoff failed: ${t.message}")
            return TakeoffResult(emptyMap(), 0, succeeded = false)
        }

        return parseOutput(raw, validPhaseIds)
    }

    internal fun parseOutput(raw: String, validPhaseIds: List<String>): TakeoffResult {
        if (raw.isBlank() || validPhaseIds.isEmpty()) {
            return TakeoffResult(emptyMap(), 0, succeeded = false)
        }

        val defaultPhase = validPhaseIds.first()
        val majorByPhase = linkedMapOf<String, MutableList<TakeoffItem>>()
        var droppedConsumables = 0
        var parsedAnyTakeoffLine = false

        fun resolvePhase(rawPhase: String): String {
            val cleaned = rawPhase.trim().lowercase().replace(Regex("""[\s-]+"""), "_")
            validPhaseIds.firstOrNull { it.equals(cleaned, ignoreCase = true) }?.let { return it }
            validPhaseIds.firstOrNull { it.contains(cleaned, ignoreCase = true) || cleaned.contains(it, ignoreCase = true) }?.let { return it }
            return defaultPhase
        }

        raw.lines().forEach { line ->
            val trimmed = line.trim()
                .replace(Regex("""^[#*_`>\-\s]+"""), "")
                .replace(Regex("""[*_`]+$"""), "")
                .trim()
            if (!trimmed.startsWith("TAKEOFF:", ignoreCase = true)) return@forEach

            val parts = trimmed.substringAfter(":").split("|").map { it.trim() }
            if (parts.size < 6) return@forEach

            val phaseId = resolvePhase(parts[0])
            val rawDesc = parts[1].replace("(", " ").replace(")", " ").replace(Regex("""\s+"""), " ").trim()
            if (rawDesc.isBlank() || rawDesc.equals("none", ignoreCase = true)) return@forEach

            val qtyRaw = parts[2].lowercase()
            val isUnknownQty = qtyRaw.contains("unknown") || qtyRaw.contains("tbd") || qtyRaw.contains("needed")
            val parsedQty = if (isUnknownQty) 0.0 else (Regex("""\d+(?:\.\d+)?""").find(qtyRaw)?.value?.toDoubleOrNull() ?: 0.0)
            val needsMeasurement = isUnknownQty || parsedQty <= 0.0

            val unit = CostBookMatcher.canonicalUnit(parts[3].ifBlank { "ea" })
            val searchTerm = parts[4].ifBlank { rawDesc }
            val category = parts[5].lowercase()
            val isConsumable = category.contains("consumable") || category.contains("incidental") || category.contains("supply")
            val estPrice = parts.getOrNull(6)?.let {
                Regex("""\d+(?:\.\d+)?""").find(it)?.value?.toDoubleOrNull()
            } ?: 0.0

            parsedAnyTakeoffLine = true

            if (isConsumable) {
                droppedConsumables++
            } else {
                majorByPhase.getOrPut(phaseId) { mutableListOf() }.add(
                    TakeoffItem(
                        phaseId = phaseId,
                        description = rawDesc,
                        qty = parsedQty,
                        unit = unit,
                        searchTerm = searchTerm,
                        isConsumable = false,
                        estimatedUnitCost = estPrice.coerceAtLeast(0.0),
                        needsMeasurement = needsMeasurement
                    )
                )
            }
        }

        return TakeoffResult(
            majorByPhase = majorByPhase,
            droppedConsumableCount = droppedConsumables,
            succeeded = parsedAnyTakeoffLine
        )
    }
}
