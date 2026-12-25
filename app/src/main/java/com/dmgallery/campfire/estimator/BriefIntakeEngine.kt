package com.dmgallery.campfire.estimator

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * STRUCTURED BRIEF INTAKE & QUESTION HYGIENE ENGINE
 * ─────────────────────────────────────────────────────────────────────────────
 * Stage 1 of the "Chat Scopes, Code Does Math" estimator pivot:
 *
 *   brief/photos -> structured JSON { facts, exclusions, unknowns, questions }
 *
 * Responsibilities:
 *  - Extract typed facts (with key, value, unit, source, confidence), exclusions,
 *    and material unknowns from the user's brief (LLM JSON pass with 1 repair
 *    retry + deterministic non-fixture brief fact extraction).
 *  - Never ask what the brief or prior answers already established.
 *  - Deduplicate questions by binds_to/targetKey, id, and semantic topic so the
 *    same question (e.g. stud spacing) is never asked twice.
 *  - Validate answer_type (choice, free_text, numeric, yes_no, dimensions) and
 *    reject leaked diagnostic/placeholder template options.
 */

data class StructuredFact(
    val key: String,
    val value: String,
    val unit: String = "",
    val source: String = "brief",
    val confidence: Double = 0.9
) {
    fun numericValue(): Double? = value.toDoubleOrNull()

    fun toJson(): JSONObject = JSONObject().apply {
        put("key", key)
        put("value", value)
        if (unit.isNotBlank()) put("unit", unit)
        put("source", source)
        put("confidence", confidence)
    }

    companion object {
        fun fromJson(o: JSONObject): StructuredFact? {
            val key = o.optString("key", "").trim()
            if (key.isBlank()) return null
            val rawVal = o.opt("value") ?: return null
            val valStr = rawVal.toString().trim()
            if (valStr.isBlank() || valStr.equals("null", ignoreCase = true)) return null
            return StructuredFact(
                key = key,
                value = valStr,
                unit = o.optString("unit", "").trim(),
                source = o.optString("source", "brief").trim().ifBlank { "brief" },
                confidence = o.optDouble("confidence", 0.85).coerceIn(0.0, 1.0)
            )
        }
    }
}

data class StructuredUnknown(
    val key: String,
    val why: String = "",
    val materiality: String = "medium"
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("key", key)
        if (why.isNotBlank()) put("why", why)
        put("materiality", materiality)
    }

    companion object {
        fun fromJson(o: JSONObject): StructuredUnknown? {
            val key = o.optString("key", "").trim()
            if (key.isBlank()) return null
            return StructuredUnknown(
                key = key,
                why = o.optString("why", "").trim(),
                materiality = o.optString("materiality", "medium").trim().lowercase()
            )
        }
    }
}

data class IntakeQuestion(
    val id: String,
    val text: String,
    val answerType: String = "choice",
    val options: List<String> = emptyList(),
    val bindsTo: String = "",
    val help: String = ""
) {
    fun toQuestion(): Question {
        val normType = answerType.trim().lowercase().replace('-', '_')
        val kind = when (normType) {
            "yes_no", "yesno", "boolean", "bool" -> QuestionKind.YES_NO
            "numeric", "number", "measurement", "qty", "quantity" -> QuestionKind.NUMERIC
            "dimensions", "dimension", "dims" -> QuestionKind.DIMENSIONS
            "free_text", "freetext", "text", "open" -> QuestionKind.FREE_TEXT
            else -> if (options.isEmpty()) QuestionKind.FREE_TEXT else QuestionKind.CHOICE
        }

        val mappedOptions = when (kind) {
            QuestionKind.YES_NO -> {
                if (options.size >= 2) {
                    options.take(3).map { opt ->
                        val v = opt.lowercase().replace(Regex("""[^a-z0-9]+"""), "_").trim('_')
                        QuestionOption(value = v.ifBlank { "opt" }, label = opt)
                    }
                } else {
                    listOf(
                        QuestionOption("yes", "Yes"),
                        QuestionOption("no", "No")
                    )
                }
            }
            QuestionKind.FREE_TEXT, QuestionKind.DIMENSIONS -> emptyList()
            else -> options.filter { it.isNotBlank() && !it.equals("other", ignoreCase = true) }.map { opt ->
                val v = opt.lowercase().replace(Regex("""[^a-z0-9]+"""), "_").trim('_')
                val num = Regex("""\d+(?:\.\d+)?""").find(opt)?.value?.toDoubleOrNull()
                QuestionOption(
                    value = v.ifBlank { "opt" },
                    label = opt,
                    numeric = if (kind == QuestionKind.NUMERIC || kind == QuestionKind.MEASUREMENT) num else null
                )
            }
        }

        val targetKey = bindsTo.takeIf { it.isNotBlank() }?.let { BriefIntakeEngine.canonicalTakeoffKey(it) }
        return Question(
            id = id.ifBlank { "q_${bindsTo.ifBlank { text.take(18) }.lowercase().replace(Regex("""[^a-z0-9]+"""), "_").trim('_')}" },
            prompt = text.trim(),
            help = help.trim(),
            kind = kind,
            options = mappedOptions,
            allowCustom = kind == QuestionKind.CHOICE || kind == QuestionKind.FREE_TEXT || kind == QuestionKind.NUMERIC || kind == QuestionKind.DIMENSIONS,
            targetKey = targetKey,
            bindsTo = bindsTo.takeIf { it.isNotBlank() },
            important = true,
            fromModel = true
        )
    }
}

data class BriefIntakeResult(
    val facts: List<StructuredFact> = emptyList(),
    val exclusions: List<String> = emptyList(),
    val unknowns: List<StructuredUnknown> = emptyList(),
    val questions: List<Question> = emptyList(),
    val usedModel: Boolean = false,
    val parseWarnings: List<String> = emptyList()
) {
    fun toTakeoffMap(): Map<String, Double> {
        val out = linkedMapOf<String, Double>()
        for (f in facts) {
            val num = f.numericValue() ?: continue
            if (!num.isFinite() || num <= 0.0) continue
            out[f.key] = num
            val mapped = BriefIntakeEngine.canonicalTakeoffKey(f.key)
            if (mapped != null && mapped !in out) {
                out[mapped] = num
            }
        }
        return out
    }
}

object QuestionHygiene {

    private val DIAGNOSTIC_TEMPLATE_OPTIONS = listOf(
        "doesn't start",
        "doesnt start",
        "runs briefly then stops",
        "runs briefly",
        "grinds",
        "won't turn over",
        "makes grinding noise"
    )

    private val PLACEHOLDER_OPTION_RE = Regex(
        """(?i)^(?:opt(?:ion)?\s*\d+|<[^>]+>|\[[^\]]+\]|choice\s*\d+|item\s*\d+|placeholder)$"""
    )

    private val ENGINE_OR_APPLIANCE_CONTEXT_RE = Regex(
        """(?i)\b(?:engine|motor|mower|snowblower|chainsaw|generator|car|truck|starter|disposal|washer|dryer|pump|compressor|appliance)\b"""
    )

    /**
     * True when options contain leaked diagnostic template choices (e.g. "Doesn't start",
     * "Runs briefly then stops", "Grinds") for a question/context unrelated to engines/appliances.
     */
    fun hasDiagnosticTemplateOptions(options: List<String>, contextText: String = ""): Boolean {
        if (options.isEmpty()) return false
        val lowerOpts = options.map { it.trim().lowercase() }
        val hits = lowerOpts.count { opt -> DIAGNOSTIC_TEMPLATE_OPTIONS.any { tpl -> opt == tpl || opt.contains(tpl) } }
        if (hits == 0) return false
        if (hits >= 2 && !ENGINE_OR_APPLIANCE_CONTEXT_RE.containsMatchIn(contextText)) return true
        if (lowerOpts.any { it.contains("runs briefly then stops") } && !ENGINE_OR_APPLIANCE_CONTEXT_RE.containsMatchIn(contextText)) return true
        return false
    }

    /**
     * Normalizes a question to a canonical semantic topic key so duplicates collapse even when
     * they have different IDs or phrasing (e.g. "q_stud_spacing" vs "stud_oc" vs "What stud spacing?").
     */
    fun semanticTopic(q: Question): String? {
        val bind = q.bindsTo?.lowercase()?.trim().orEmpty()
        val tk = q.targetKey?.lowercase()?.trim().orEmpty()
        val id = q.id.lowercase().trim()
        val text = "${q.prompt} ${q.help}".lowercase()

        return when {
            bind.contains("stud_spacing") || tk.contains("stud_spacing") || id.contains("stud_spacing") ||
                (text.contains("stud") && (text.contains("spacing") || text.contains("on center") || text.contains("oc"))) -> "wall.stud_spacing_in"
            bind.contains("joist_spacing") || tk.contains("joist_spacing") || id.contains("joist_spacing") ||
                (text.contains("joist") && (text.contains("spacing") || text.contains("on center") || text.contains("oc"))) -> "deck.joist_spacing_in"
            bind == "wall.height_ft" || tk == "wall.height_ft" || id == "q_wall_height" ||
                (text.contains("wall") && text.contains("height")) -> "wall.height_ft"
            bind == "job.duration_days" || tk == TakeoffKeys.DURATION_DAYS || id == "q_duration" ||
                text.contains("how long") || text.contains("how many days") || text.contains("timeline") -> TakeoffKeys.DURATION_DAYS
            bind == "admin.permit" || id == "q_permit" || text.contains("permit") -> "admin.permit"
            bind == "job.disposal" || id == "q_dumpster" || id == "q_disposal" ||
                text.contains("dumpster") || text.contains("haul") || text.contains("debris") -> "job.disposal"
            bind == "deck.height_ft" || tk == "deck.height_ft" || id == "q_deck_height" -> "deck.height_ft"
            id == "q_deck_attachment" || (text.contains("attached") && text.contains("freestanding")) -> "deck.attachment"
            id == "q_deck_framing" || (text.contains("existing") && text.contains("joist") && text.contains("rim")) -> "deck.framing"
            id == "q_deck_posts" || (text.contains("post") && (text.contains("footing") || text.contains("block"))) -> "deck.posts"
            id == "q_deck_supply" -> "deck.supply"
            id == "q_deck_fasteners" || (text.contains("fastener") && text.contains("deck")) -> "deck.fasteners"
            id == "q_deck_stairs" || (text.contains("stair") && text.contains("ramp")) -> "deck.stairs"
            id == "q_fixtures_supply" -> "supply.fixtures"
            id == "q_material_supplier" || id == "q_flooring_supplier" -> "supply.primary"
            id == "q_underlayment" || text.contains("underlayment") -> "flooring.underlayment"
            id == "q_transitions" || text.contains("transition strip") -> "flooring.transitions"
            tk.isNotBlank() -> tk
            bind.isNotBlank() -> bind
            else -> null
        }
    }

    /**
     * Checks whether a question is already answered by structured facts, the brief, or prior answers.
     */
    fun isAnsweredByFacts(
        q: Question,
        facts: List<StructuredFact>,
        brief: String,
        answerEffects: AnswerEffects = AnswerEffects()
    ): Boolean {
        val factKeys = facts.map { it.key.lowercase() }.toSet()
        val bind = q.bindsTo?.lowercase()?.trim()
        val tk = q.targetKey?.lowercase()?.trim()
        val topic = semanticTopic(q)

        if (q.id in answerEffects.raw.keys) return true
        if (bind != null && (bind in factKeys || bind in answerEffects.takeoff.keys)) return true
        if (tk != null && (tk in factKeys || tk in answerEffects.takeoff.keys)) return true
        if (topic != null && (topic in factKeys || topic in answerEffects.takeoff.keys)) return true

        val lowerBrief = brief.lowercase()
        return when (topic) {
            "wall.stud_spacing_in" -> Regex("""\b(12|16|24)\s*(?:in\.?|\")?\s*(?:o\.?c\.?|on\s+center)\b""").containsMatchIn(lowerBrief)
            "wall.height_ft" -> Regex("""\b(8|9|10|12)\s*(?:ft|'|feet|-ft|-foot)\s*(?:tall\s+|high\s+)?(?:2x[46]\s+)?(?:exterior\s+|interior\s+)?walls?\b|\bwalls?\s+(?:are\s+)?(8|9|10|12)\s*(?:ft|'|feet)\b|\b(8|9|10|12)\s*(?:ft|'|feet)\s+(?:high|tall|wall\s+height|ceilings?)\b""").containsMatchIn(lowerBrief)
            TakeoffKeys.DURATION_DAYS -> ScopeGenerator.findExplicitDuration(brief) != null
            "deck.joist_spacing_in" -> ScopeGapAnalyzer.hasNoNewJoistsConstraint(brief, answerEffects) ||
                Regex("""\b(12|16|24)\s*(?:in\.?|\")?\s*(?:o\.?c\.?|on\s+center)\b""").containsMatchIn(lowerBrief)
            else -> false
        }
    }

    /**
     * Cleans, validates answer types, removes diagnostic-template/placeholder options,
     * suppresses already-answered questions, and collapses duplicates by id, bindsTo/targetKey,
     * and semantic topic.
     */
    fun deduplicateAndFilter(
        questions: List<Question>,
        facts: List<StructuredFact> = emptyList(),
        brief: String = "",
        answerEffects: AnswerEffects = AnswerEffects()
    ): List<Question> {
        val out = mutableListOf<Question>()
        val seenIds = mutableSetOf<String>()
        val seenKeys = mutableSetOf<String>()
        val seenTopics = mutableSetOf<String>()
        val seenPrompts = mutableSetOf<String>()

        for (rawQ in questions) {
            val promptClean = rawQ.prompt.trim()
            if (promptClean.length < 4) continue

            val optLabels = rawQ.options.map { it.label }
            if (hasDiagnosticTemplateOptions(optLabels, "$brief $promptClean")) continue

            val cleanOptions = rawQ.options.filterNot { PLACEHOLDER_OPTION_RE.matches(it.label.trim()) }
            val normalizedKind = when {
                rawQ.kind == QuestionKind.CHOICE && cleanOptions.isEmpty() -> QuestionKind.FREE_TEXT
                rawQ.kind == QuestionKind.CHOICE && isOpenEndedPrompt(promptClean) && cleanOptions.size < 2 -> QuestionKind.FREE_TEXT
                else -> rawQ.kind
            }
            val q = rawQ.copy(prompt = promptClean, kind = normalizedKind, options = cleanOptions)

            if (isAnsweredByFacts(q, facts, brief, answerEffects)) continue

            val idKey = q.id.lowercase().trim()
            if (idKey in seenIds) continue

            val bindKey = q.bindsTo?.lowercase()?.trim()?.takeIf { it.isNotBlank() }
            val targetKey = q.targetKey?.lowercase()?.trim()?.takeIf { it.isNotBlank() }
            if (bindKey != null && bindKey in seenKeys) continue
            if (targetKey != null && targetKey in seenKeys) continue

            val topic = semanticTopic(q)
            if (topic != null && topic in seenTopics) continue

            val normPrompt = promptClean.lowercase().replace(Regex("""[^a-z0-9]+"""), " ").trim()
            if (normPrompt in seenPrompts) continue

            seenIds.add(idKey)
            if (bindKey != null) seenKeys.add(bindKey)
            if (targetKey != null) seenKeys.add(targetKey)
            if (topic != null) seenTopics.add(topic)
            seenPrompts.add(normPrompt)
            out.add(q)
        }
        return out
    }

    private fun isOpenEndedPrompt(prompt: String): Boolean {
        val p = prompt.lowercase()
        return p.contains("city") || p.contains("state") || p.contains("address") ||
            p.contains("zip") || p.contains("location") || p.contains("what price") ||
            p.contains("unit price") || p.contains("how much are you paying")
    }
}

object BriefIntakeEngine {

    private const val TAG = "BriefIntakeEngine"

    fun canonicalTakeoffKey(rawKey: String): String? {
        val k = rawKey.trim().lowercase()
        return when (k) {
            "wall.perimeter_ft", "walls.perimeter_ft", "walls.linear_ft", "wall.linear_ft", "wall.length_ft" -> TakeoffKeys.WALL_LINEAR_FT
            "wall.height_ft", "walls.height_ft" -> "wall.height_ft"
            "wall.stud_spacing_in", "stud.spacing_in", "framing.stud_spacing_in" -> "wall.stud_spacing_in"
            "job.duration_days", "duration_days", "duration" -> TakeoffKeys.DURATION_DAYS
            "deck.height_ft", "deck.height_above_grade_ft" -> "deck.height_ft"
            "deck.stair_width_ft", "stairs.width_ft" -> "deck.stair_width_ft"
            "deck.posts", "posts.count" -> TakeoffKeys.POST_COUNT
            "deck.sqft", "deck.area_sqft" -> TakeoffKeys.DECK_SQFT
            "drywall.sqft", "drywall.area_sqft" -> TakeoffKeys.DRYWALL_SQFT
            "paint.sqft", "paint.area_sqft" -> TakeoffKeys.PAINT_SQFT
            "floor.sqft", "flooring.sqft" -> TakeoffKeys.FLOOR_SQFT
            "siding.sqft" -> TakeoffKeys.SIDING_SQFT
            "roof.sqft" -> TakeoffKeys.ROOF_SQFT
            "project.sqft", "project.area_sqft" -> TakeoffKeys.PROJECT_SQFT
            else -> k.takeIf { it.contains(".") }
        }
    }

    /**
     * Extracts structured facts, explicit exclusions, and customer-supplied items from any
     * contractor brief without relying on hardcoded fixture names.
     */
    fun extractDeterministic(
        brief: String,
        manualTakeoff: Map<String, Double> = emptyMap()
    ): BriefIntakeResult {
        val facts = mutableListOf<StructuredFact>()
        val exclusions = mutableListOf<String>()
        val lower = brief.lowercase()

        fun addFact(key: String, value: String, unit: String = "", source: String = "brief", confidence: Double = 0.95) {
            if (facts.none { it.key.equals(key, ignoreCase = true) }) {
                facts.add(StructuredFact(key, value, unit, source, confidence))
            }
        }

        // 1. Manual takeoff values passed from the UI
        manualTakeoff.forEach { (k, v) ->
            if (v.isFinite() && v > 0.0) {
                addFact(k, if (v % 1.0 == 0.0) v.toInt().toString() else v.toString(), source = "user", confidence = 1.0)
            }
        }

        // 2. Rectangular footprint / room dimensions (e.g. 28x32, 20x24, 18x10) — ignoring lumber sizes like 2x6 or 4x8
        val dimMatches = Regex("""\b(\d+(?:\.\d+)?)\s*(?:ft|'|feet)?\s*[xX×]\s*(\d+(?:\.\d+)?)\s*(?:ft|'|feet)?\b""").findAll(lower)
        for (m in dimMatches) {
            val a = m.groupValues[1].toDoubleOrNull() ?: continue
            val b = m.groupValues[2].toDoubleOrNull() ?: continue
            if (a >= 6.0 && b >= 6.0) {
                addFact("footprint.length_ft", formatNum(a), "ft", "brief", 0.95)
                addFact("footprint.width_ft", formatNum(b), "ft", "brief", 0.95)
                val area = Money.round(a * b)
                val perimeter = Money.round(2.0 * (a + b))
                addFact("project.area_sqft", formatNum(area), "sqft", "brief", 0.90)
                addFact("wall.perimeter_ft", formatNum(perimeter), "ft", "brief", 0.90)
                break
            }
        }

        // 3. Explicit linear footage
        Regex("""\b(\d+(?:\.\d+)?)\s*(?:lf|lnft|linear\s*(?:ft|feet))\b""").find(lower)?.let { m ->
            m.groupValues[1].toDoubleOrNull()?.takeIf { it > 0.0 }?.let { lf ->
                addFact(TakeoffKeys.WALL_LINEAR_FT, formatNum(lf), "lf", "brief", 0.95)
            }
        }

        // 4. Wall height (e.g. "9 ft walls", "10 ft 2x6 exterior walls", "walls are 9 ft")
        val heightMatch = Regex(
            """\b(8|9|10|12)\s*(?:ft|'|feet|-ft|-foot)\s*(?:tall\s+|high\s+)?(?:2x[46]\s+)?(?:exterior\s+|interior\s+)?walls?\b|\bwalls?\s+(?:are\s+)?(8|9|10|12)\s*(?:ft|'|feet)\b|\b(8|9|10|12)\s*(?:ft|'|feet)\s+(?:high|tall|wall\s+height|ceilings?)\b"""
        ).find(lower)
        heightMatch?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }?.toDoubleOrNull()?.let { h ->
            addFact("wall.height_ft", formatNum(h), "ft", "brief", 0.95)
        }

        // 5. Stud spacing (e.g. "16 in OC", "24\" on center")
        Regex("""\b(12|16|24)\s*(?:in\.?|\")?\s*(?:o\.?c\.?|on\s+center)\b""").find(lower)?.let { m ->
            m.groupValues[1].toDoubleOrNull()?.let { oc ->
                addFact("wall.stud_spacing_in", formatNum(oc), "in", "brief", 0.95)
            }
        }

        // 6. Explicit duration
        ScopeGenerator.findExplicitDuration(brief)?.let { d ->
            addFact(TakeoffKeys.DURATION_DAYS, formatNum(d), "days", "brief", 0.95)
        }

        // 7. Explicit exclusions
        val exclusionPatterns = listOf(
            Regex("""\bheader(?:s|\s+material)?\s+(?:excluded|omitted|not\s+included|by\s+others)\b|\bno\s+header(?:s|\s+material)?\b|\bexclude\s+header\w*\b""") to "header material",
            Regex("""\bno\s+(?:pt|pressure[\s-]?treated)\s+(?:sill|bottom\s+plate)\b|\bkd\s+bottom\s+plate\b""") to "pressure-treated sill plate",
            Regex("""\bno\s+interior\s+walls?\b|\bexterior\s+walls?\s+only\b|\bexterior\s+only\b""") to "interior walls",
            Regex("""\bno\s+paint(?:ing)?\b|\bexclude\s+paint(?:ing)?\b""") to "painting",
            Regex("""\bno\s+electrical\b|\bexclude\s+electrical\b""") to "electrical",
            Regex("""\bno\s+plumbing\b|\bexclude\s+plumbing\b""") to "plumbing",
            Regex("""\bno\s+new\s+joists?\b|\breuse\s+(?:existing\s+)?joists?\b""") to "new joists"
        )
        for ((re, label) in exclusionPatterns) {
            if (re.containsMatchIn(lower) && label !in exclusions) {
                exclusions.add(label)
            }
        }

        // 8. Customer-supplied primaries
        val custSupplyRe = Regex(
            """\b(?:customer|client|homeowner|owner)[\s-]*(?:supplied|provided|furnished)\s+([a-z0-9\s,&/-]{3,40}?)(?=[.,;\n]|$)"""
        )
        custSupplyRe.findAll(lower).forEach { m ->
            val item = m.groupValues[1].trim()
            if (item.isNotBlank()) {
                val slug = item.split(Regex("""\s+""")).take(2).joinToString("_").replace(Regex("""[^a-z0-9_]"""), "")
                if (slug.isNotBlank()) {
                    addFact("supply.$slug", "customer", source = "brief", confidence = 0.90)
                }
            }
        }

        return BriefIntakeResult(
            facts = facts,
            exclusions = exclusions,
            unknowns = emptyList(),
            questions = emptyList(),
            usedModel = false
        )
    }

    /**
     * Runs structured JSON intake via the loaded [session] (with 1 repair retry on invalid JSON)
     * and merges with deterministic brief facts so stated facts are never lost or re-asked.
     */
    suspend fun extract(
        brief: String,
        manualTakeoff: Map<String, Double> = emptyMap(),
        session: LlmSession? = null,
        photoPaths: List<String> = emptyList(),
        useVision: Boolean = false
    ): BriefIntakeResult {
        val det = extractDeterministic(brief, manualTakeoff)
        if (session == null || brief.isBlank()) return det

        val systemPrompt = """
            You are a senior construction estimator performing brief intake.
            Extract known facts, exclusions, material unknowns, and ONLY high-value contractor clarifying questions as strict JSON.

            RULES:
            1. Return ONLY a single valid JSON object matching this exact schema (no prose, no markdown fences):
               {
                 "facts": [{"key":"wall.length_ft","value":32,"unit":"ft","source":"brief","confidence":0.95}],
                 "exclusions": ["header material"],
                 "unknowns": [{"key":"wall.stud_spacing_in","why":"changes stud count","materiality":"high"}],
                 "questions": [
                   {
                     "id":"q_stud_spacing",
                     "text":"What stud spacing are you framing at?",
                     "answer_type":"choice",
                     "options":["16 in OC","24 in OC","Other"],
                     "binds_to":"wall.stud_spacing_in"
                   }
                 ]
               }
            2. NEVER ask a question whose answer is already stated in the brief or facts.
            3. NEVER ask more than 5 questions; ask ONLY unknowns that materially change scope, takeoff, or price (existing condition / reuse vs repair, missing dimensions, access, supply split, finish level, stairs/ramp, permits/debris, duration).
            4. answer_type must be one of: choice, yes_no, numeric, dimensions, free_text.
            5. NEVER emit generic diagnostic options or unrelated trade questions.
            6. Questions must sound like a contractor scoping a real job, never test-fixture wording.
        """.trimIndent()

        val userPrompt = buildString {
            appendLine("PROJECT BRIEF:")
            appendLine(brief.trim())
            if (manualTakeoff.isNotEmpty()) {
                appendLine()
                appendLine("USER-SUPPLIED MEASUREMENTS:")
                manualTakeoff.forEach { (k, v) -> appendLine("- $k = $v") }
            }
        }

        val primaryPhoto = if (useVision) photoPaths.firstOrNull { it.isNotBlank() } else null
        var raw = try {
            session.generate(
                system = systemPrompt,
                user = userPrompt,
                maxTokens = 1000,
                temperature = 0.15,
                imagePath = primaryPhoto,
                thinking = false
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Brief intake model call failed: ${t.message}")
            return det.copy(parseWarnings = listOf(EstimatorErrorMapper.toUserSafeMessage(t, "Brief intake fell back to local extraction — review questions carefully.")))
        }

        var parsed = parseIntakeJson(raw)
        if (parsed.error != null) {
            // 1 repair retry with exact schema error feedback
            val retryPrompt = "Your previous response was not valid JSON (${parsed.error}). " +
                "Return ONLY a single valid JSON object with keys: facts, exclusions, unknowns, questions."
            raw = try {
                session.generate(
                    system = systemPrompt,
                    user = "$userPrompt\n\n$retryPrompt",
                    maxTokens = 1000,
                    temperature = 0.1,
                    thinking = false
                )
            } catch (t: Throwable) {
                return det.copy(parseWarnings = listOf(EstimatorErrorMapper.toUserSafeMessage(t, "Brief intake fell back to local extraction — review questions carefully.")))
            }
            parsed = parseIntakeJson(raw)
        }

        if (parsed.error != null) {
            return det.copy(parseWarnings = listOf("Brief intake JSON invalid after retry: ${parsed.error}"))
        }

        // Merge deterministic facts + model facts (deterministic brief facts win on key collision)
        val mergedFacts = det.facts.toMutableList()
        for (mf in parsed.facts) {
            if (mergedFacts.none { it.key.equals(mf.key, ignoreCase = true) }) {
                mergedFacts.add(mf)
            }
        }
        val mergedExclusions = (det.exclusions + parsed.exclusions)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }

        val cleanQuestions = QuestionHygiene.deduplicateAndFilter(
            questions = parsed.questions.map { it.toQuestion() },
            facts = mergedFacts,
            brief = brief
        )

        return BriefIntakeResult(
            facts = mergedFacts,
            exclusions = mergedExclusions,
            unknowns = parsed.unknowns,
            questions = cleanQuestions,
            usedModel = true
        )
    }

    internal data class ParsedIntakeJson(
        val facts: List<StructuredFact> = emptyList(),
        val exclusions: List<String> = emptyList(),
        val unknowns: List<StructuredUnknown> = emptyList(),
        val questions: List<IntakeQuestion> = emptyList(),
        val error: String? = null
    )

    internal fun parseIntakeJson(raw: String): ParsedIntakeJson {
        val jsonText = extractJsonObject(raw)
            ?: return ParsedIntakeJson(error = "No JSON object found in response")
        return try {
            val root = JSONObject(jsonText)
            val facts = mutableListOf<StructuredFact>()
            root.optJSONArray("facts")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { StructuredFact.fromJson(it) }?.let { facts.add(it) }
                }
            }
            val exclusions = mutableListOf<String>()
            root.optJSONArray("exclusions")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i, "").trim()
                    if (s.isNotBlank()) exclusions.add(s)
                }
            }
            val unknowns = mutableListOf<StructuredUnknown>()
            root.optJSONArray("unknowns")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { StructuredUnknown.fromJson(it) }?.let { unknowns.add(it) }
                }
            }
            val questions = mutableListOf<IntakeQuestion>()
            root.optJSONArray("questions")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val qObj = arr.optJSONObject(i) ?: continue
                    val text = qObj.optString("text", "").ifBlank { qObj.optString("prompt", "") }.trim()
                    if (text.isBlank()) continue
                    val opts = mutableListOf<String>()
                    qObj.optJSONArray("options")?.let { oArr ->
                        for (j in 0 until oArr.length()) {
                            val opt = oArr.optString(j, "").trim()
                            if (opt.isNotBlank()) opts.add(opt)
                        }
                    }
                    questions.add(
                        IntakeQuestion(
                            id = qObj.optString("id", "").trim(),
                            text = text,
                            answerType = qObj.optString("answer_type", "choice").trim(),
                            options = opts,
                            bindsTo = qObj.optString("binds_to", "").trim(),
                            help = qObj.optString("help", "").trim()
                        )
                    )
                }
            }
            ParsedIntakeJson(facts = facts, exclusions = exclusions, unknowns = unknowns, questions = questions)
        } catch (e: Exception) {
            ParsedIntakeJson(error = e.message ?: "Malformed JSON")
        }
    }

    internal fun extractJsonObject(raw: String): String? {
        val trimmed = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return trimmed.substring(start, end + 1)
    }

    private fun formatNum(v: Double): String =
        if (v % 1.0 == 0.0) v.toInt().toString() else Money.round(v).toString()
}
