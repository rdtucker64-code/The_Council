package com.dmgallery.campfire.estimator

import android.util.Log
import java.util.UUID

/**
 * SCOPE OF WORK GENERATOR
 * ─────────────────────────────────────────────────────────────────────────────
 * Builds a detailed, chronological Scope of Work (SOW) composed of project
 * workflow phases and bulletized, actionable tasks.
 *
 * Generated BEFORE any cost calculation takes place, giving the contractor
 * complete control to review, edit, add, or prune scope items first.
 */
object ScopeGenerator {

    private const val TAG = "ScopeGenerator"

    val EXPLICIT_TRADE_KEYWORDS = mapOf(
        Phases.FRAMING to listOf("frame", "framing", "stud", "wall", "partition", "header", "joist", "rafter", "beam", "sill", "post", "sheathing"),
        Phases.DRYWALL to listOf("drywall", "sheetrock", "sheet rock", "mud", "tape", "patch wall", "greenboard", "backer board", "plaster"),
        Phases.PAINT to listOf("paint", "repaint", "prime", "primer", "stain", "finish wall", "painting"),
        Phases.PLUMBING to listOf("plumb", "pipe", "drain", "faucet", "sink", "toilet", "shower", "tub", "valve", "pex", "pvc", "water line", "fixture"),
        Phases.ELECTRICAL to listOf("outlet", "switch", "light", "wire", "romex", "breaker", "panel", "electrical", "receptacle", "circuit", "wiring"),
        Phases.FLOORING to listOf("floor", "flooring", "tile", "lvp", "vinyl", "plank", "hardwood", "carpet", "subfloor", "laminate"),
        Phases.ROOFING to listOf("roof", "roofing", "shingle", "shingles", "flashing", "underlayment", "fascia", "soffit", "gutter"),
        Phases.SIDING to listOf("siding", "clapboard", "vinyl siding", "hardie", "wrap", "tyvek"),
        Phases.WINDOWS_DOORS to listOf("window", "door", "entry door", "slider", "casing", "jamb"),
        Phases.DEMO to listOf("demo", "demolish", "tear out", "remove", "gut", "strip", "replacement", "replace"),
        Phases.SITEPREP to listOf("site prep", "protection", "plastic", "containment", "runner"),
        Phases.CLEANUP to listOf("cleanup", "dumpster", "haul", "clean up", "sweep", "disposal")
    )

    fun findExplicitTrades(text: String): Set<String> {
        val lower = text.lowercase()
        val found = mutableSetOf<String>()
        EXPLICIT_TRADE_KEYWORDS.forEach { (trade, keywords) ->
            if (keywords.any { lower.contains(it) }) {
                found += trade
            }
        }
        return found
    }

    fun findExplicitDuration(text: String): Double? {
        val lower = text.lowercase()

        // 1. "half day", "half-day", "0.5 days"
        if (Regex("""\bhalf[- ]a?[- ]day\b""").containsMatchIn(lower)) {
            return 0.5
        }

        // 2. Explicit numeric days: "3 days", "3-day", "3.5 days", "1 day"
        val dayMatch = Regex("""\b(\d+(?:\.\d+)?)\s*[- ]*(?:business\s*|working\s*)?days?\b""").find(lower)
        if (dayMatch != null) {
            val d = dayMatch.groupValues[1].toDoubleOrNull()
            if (d != null && d > 0.0) return d
        }

        // 3. Word days: "one day", "two days", "three days", etc.
        val wordDays = mapOf(
            "one" to 1.0, "two" to 2.0, "three" to 3.0, "four" to 4.0, "five" to 5.0,
            "six" to 6.0, "seven" to 7.0, "eight" to 8.0, "nine" to 9.0, "ten" to 10.0
        )
        for ((word, days) in wordDays) {
            if (Regex("""\b$word\s*[- ]*(?:business\s*|working\s*)?days?\b""").containsMatchIn(lower)) {
                return days
            }
        }

        // 4. Weeks: "1 week", "2 weeks", "two weeks", "a week" (5 working days / week)
        val weekMatch = Regex("""\b(\d+(?:\.\d+)?)\s*[- ]*weeks?\b""").find(lower)
        if (weekMatch != null) {
            val w = weekMatch.groupValues[1].toDoubleOrNull()
            if (w != null && w > 0.0) return w * 5.0
        }
        for ((word, factor) in wordDays) {
            if (Regex("""\b$word\s*[- ]*weeks?\b""").containsMatchIn(lower)) {
                return factor * 5.0
            }
        }
        if (Regex("""\ba\s+week\b""").containsMatchIn(lower)) {
            return 5.0
        }

        // 5. Total hours: "16 hours", "24 hrs" -> hours / 8.0
        val hrMatch = Regex("""\b(\d+(?:\.\d+)?)\s*[- ]*(?:hours?|hrs?)\b""").find(lower)
        if (hrMatch != null) {
            val h = hrMatch.groupValues[1].toDoubleOrNull()
            if (h != null && h > 0.0) return Math.max(0.5, Money.round(h / 8.0))
        }

        return null
    }

    fun computeBaselineDays(phases: List<WorkflowPhase>): Double {
        val totalTaskHours = phases.filter { it.isIncluded }.sumOf { phase ->
            phase.items.filter { it.isIncluded }.sumOf { item ->
                ScopeCostCalculator.estimateLaborHours(item, phase.id)
            }
        }
        val rawDays = if (totalTaskHours > 0.0) totalTaskHours / 8.0 else 2.0
        return when {
            rawDays <= 0.6 -> 0.5
            rawDays <= 1.3 -> 1.0
            else -> Math.round(rawDays).toDouble().coerceAtLeast(1.0)
        }
    }

    fun makeDurationQuestion(baselineDays: Double = 2.0): Question {
        val base = Math.max(0.5, Money.round(baselineDays))
        val options = mutableListOf<QuestionOption>()

        when {
            base <= 0.5 -> {
                options.add(QuestionOption("dur_half_day", "Half day (4 single-man hours) - Standard pace", numeric = 0.5, isRecommended = true))
                options.add(QuestionOption("dur_1d", "1 day (8 single-man hours) - With contingency buffer", numeric = 1.0))
                options.add(QuestionOption("dur_2d", "2 days (16 single-man hours) - Extended/phased", numeric = 2.0))
            }
            base <= 1.0 -> {
                options.add(QuestionOption("dur_half_day", "Half day (4 single-man hours) - Fast track", numeric = 0.5))
                options.add(QuestionOption("dur_1d", "1 day (8 single-man hours) - Standard pace", numeric = 1.0, isRecommended = true))
                options.add(QuestionOption("dur_2d", "2 days (16 single-man hours) - With buffer/idle time", numeric = 2.0))
                options.add(QuestionOption("dur_3d", "3 days (24 single-man hours) - Relaxed pace", numeric = 3.0))
            }
            base <= 2.0 -> {
                options.add(QuestionOption("dur_1d", "1 day (8 single-man hours) - Fast track", numeric = 1.0))
                options.add(QuestionOption("dur_2d", "2 days (16 single-man hours) - Standard pace", numeric = 2.0, isRecommended = true))
                options.add(QuestionOption("dur_3d", "3 days (24 single-man hours) - With buffer/idle time", numeric = 3.0))
                options.add(QuestionOption("dur_4d", "4 days (32 single-man hours) - Phased/relaxed", numeric = 4.0))
            }
            base <= 3.0 -> {
                options.add(QuestionOption("dur_2d", "2 days (16 single-man hours) - Fast track", numeric = 2.0))
                options.add(QuestionOption("dur_3d", "3 days (24 single-man hours) - Standard pace", numeric = 3.0, isRecommended = true))
                options.add(QuestionOption("dur_4d", "4 days (32 single-man hours) - With buffer/idle time", numeric = 4.0))
                options.add(QuestionOption("dur_5d", "5 days / 1 week (40 single-man hours) - Phased pace", numeric = 5.0))
            }
            base <= 6.0 -> {
                val bInt = base.toInt()
                val fastTrack = Math.max(1, bInt - 1)
                val buffer = bInt + 1
                val extended = bInt + 2
                options.add(QuestionOption("dur_${fastTrack}d", "$fastTrack ${if (fastTrack == 1) "day" else "days"} (${fastTrack * 8} single-man hours) - Fast track", numeric = fastTrack.toDouble()))
                options.add(QuestionOption("dur_${bInt}d", "$bInt days (${bInt * 8} single-man hours) - Standard pace", numeric = bInt.toDouble(), isRecommended = true))
                options.add(QuestionOption("dur_${buffer}d", "$buffer days (${buffer * 8} single-man hours) - With contingency buffer", numeric = buffer.toDouble()))
                options.add(QuestionOption("dur_${extended}d", "$extended days (${extended * 8} single-man hours) - Extended/phased", numeric = extended.toDouble()))
            }
            else -> {
                val bInt = base.toInt()
                val fastTrack = Math.max(2, bInt - 2)
                val buffer = bInt + 2
                val extended = bInt + 5
                val weeksStr = if (bInt % 5 == 0) "${bInt / 5} weeks" else "~${Math.round(bInt / 5.0)} weeks"
                options.add(QuestionOption("dur_${fastTrack}d", "$fastTrack days (${fastTrack * 8} single-man hours) - Accelerated", numeric = fastTrack.toDouble()))
                options.add(QuestionOption("dur_${bInt}d", "$bInt days / $weeksStr (${bInt * 8} single-man hours) - Standard pace", numeric = bInt.toDouble(), isRecommended = true))
                options.add(QuestionOption("dur_${buffer}d", "$buffer days (${buffer * 8} single-man hours) - With buffer", numeric = buffer.toDouble()))
                options.add(QuestionOption("dur_${extended}d", "$extended days (${extended * 8} single-man hours) - Extended/relaxed", numeric = extended.toDouble()))
            }
        }

        return Question(
            id = "q_duration",
            prompt = "How long do you expect this project to take to complete, including any idle time?",
            help = "Determines single-man crew labor hours (8 hours per day) for the project.",
            kind = QuestionKind.CHOICE,
            options = options,
            emoji = "⏱️",
            important = true
        )
    }

    fun makePermitQuestion(): Question {
        return Question(
            id = "q_permit",
            prompt = "Are building or trade permits required for this work?",
            help = "A pulled permit adds an application fee and inspection coordination.",
            kind = QuestionKind.CHOICE,
            options = listOf(
                QuestionOption("permit_yes", "Yes, permit required", implies = listOf("flag:permit=on")),
                QuestionOption("permit_no", "No permit needed", implies = listOf("flag:permit_off=on")),
                QuestionOption("permit_unknown", "Not sure — include $425 allowance", implies = listOf("flag:permit=on"))
            ),
            emoji = "📜",
            important = true
        )
    }

    fun shouldCheckPermit(brief: String, phases: List<WorkflowPhase>): Boolean {
        val b = brief.lowercase()
        if (b.contains("structural") || b.contains("fram") || b.contains("elect") || b.contains("plumb") || b.contains("panel") || b.contains("rewire") || b.contains("pipe") || b.contains("load bearing") || b.contains("addition") || b.contains("permit")) {
            return true
        }
        return phases.any { p ->
            p.id == Phases.FRAMING || p.id == Phases.ELECTRICAL || p.id == Phases.PLUMBING || p.id == "structural"
        }
    }

    fun makeGatekeeperQuestion(trade: String): Question {
        val disp = Phases.display(trade)
        return Question(
            id = "gatekeeper_$trade",
            prompt = "Is there any $disp involved in this project?",
            help = "$disp was not explicitly mentioned in your description. If not needed, it will be completely excluded from this estimate.",
            kind = QuestionKind.SCOPE,
            options = listOf(
                QuestionOption("gate_${trade}_yes", "Yes, include $disp", implies = listOf("phase:$trade")),
                QuestionOption("gate_${trade}_no", "No, do not include $disp", implies = listOf("exclude:$trade"), isRecommended = true)
            ),
            emoji = "🚧",
            important = true
        )
    }

    /**
     * Generates a complete ScopeWorkflow.
     * Uses LLM if available, with an intelligent deterministic fallback.
     */
    suspend fun generate(
        projectId: String = UUID.randomUUID().toString(),
        projectName: String,
        brief: String,
        takeoff: Map<String, Double> = emptyMap(),
        photoPaths: List<String> = emptyList(),
        session: LlmSession? = null,
        answerEffects: AnswerEffects = AnswerEffects()
    ): ScopeWorkflow {
        val mergedTakeoff = takeoff.toMutableMap().apply {
            putAll(answerEffects.takeoff)
        }
        val inputs = TakeoffInputs(mergedTakeoff).withWorkContext(brief)

        // If an LLM session is available, attempt model-based generation
        if (session != null && brief.isNotBlank()) {
            try {
                val modelWorkflow = generateWithModel(projectId, projectName, brief, inputs, mergedTakeoff, session, answerEffects)
                if (modelWorkflow != null && modelWorkflow.phases.isNotEmpty() && modelWorkflow.totalTaskCount > 0) {
                    return modelWorkflow
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Model scope generation failed, falling back to deterministic: ${t.message}")
            }
        }

        // Deterministic domain-rich generator
        return generateDeterministic(projectId, projectName, brief, inputs, answerEffects)
    }

    // ─── LLM-Assisted Generation ─────────────────────────────────────────────

    private suspend fun generateWithModel(
        projectId: String,
        projectName: String,
        brief: String,
        inputs: TakeoffInputs,
        takeoff: Map<String, Double>,
        session: LlmSession,
        answerEffects: AnswerEffects = AnswerEffects()
    ): ScopeWorkflow? {
        val explicitTrades = findExplicitTrades(brief)
        val excludedTrades = answerEffects.excludePhases

        val systemPrompt = """
            You are a master general contractor, builder, craftsman, and senior project estimator.
            Generate a comprehensive, chronological Scope of Work (SOW) composed of sequential execution phases and bulletized, actionable tasks.
            You handle any project trade or discipline: residential remodeling, framing, roofing, siding, flooring, drywall, painting, electrical, plumbing, HVAC, log cabin repair, fine woodworking (e.g. custom furniture, chessboards), automotive repair, site work, dump runs & hauling.

            STRICT TRADE RELEVANCE & SCOPE DETAIL RULES:
            1. Propose job-specific phases in realistic, chronological order of operations (e.g. Demolition / Disassembly -> Structural / Prep -> Core Work -> Finishes -> Cleanup).
            2. ONLY include phases for trades that are explicitly mentioned or directly required in the brief. Do NOT assume unmentioned trades (like electrical, plumbing, or roofing) are in scope!
            3. If a trade is NOT mentioned in the description, you MUST NOT output phases or tasks for it directly.
            4. If you believe an unmentioned trade is commonly needed (e.g. electrical outlets in a finished basement), output a GATEKEEPER line instead of detailed tasks:
               GATEKEEPER: <trade_id> | <Explanation>
            5. MANDATORY BULLET COUNT: For EACH included phase, you MUST provide at least 4 to 6 detailed, bulletized, actionable work tasks required to execute that phase completely and safely. NEVER output fewer than 4 bullet points for any phase!
            6. Include specific measurements and trade info on each bullet:
               - Task description [Trade: <trade>] [Qty: <number>] [Unit: <unit>]
               Supported units: sqft, lf, ea, lot, hrs, sheet, roll, bag, gal.
            7. NO ITEMIZED MATERIALS OR PRICES IN SCOPE TASKS: Do NOT output dollar costs, prices, or itemized material counts/carton listings in scope tasks! Tasks must strictly describe craftsmanship actions, operational procedures, surface prep, installation techniques, fastening, and cleanup steps.
            8. Respect all client-stated requirements, materials, and exclusions.
            9. NEVER ask about paint sheen (flat, eggshell, satin, semi-gloss), paint color, stain color, plank color, or brand preferences unless it fundamentally changes the installation method or unit price.

            OUTPUT FORMAT:
            PHASE: <phase_id> | <Phase Title>
            - Specific task description [Trade: <trade>] [Qty: <num>] [Unit: <unit>]

            Example:
            PHASE: site_prep | Site Preparation & Protection
            - Install neoprene floor runners from exterior entry to work area [Trade: general] [Qty: 1] [Unit: lot]
            - Erect zippered poly dust containment barrier across room openings [Trade: general] [Qty: 1] [Unit: lot]
            - Move furniture and clear work area of obstructions [Trade: general] [Qty: 1] [Unit: lot]
            - High-vacuum and inspect substrate prior to work [Trade: general] [Qty: 1] [Unit: lot]

            PHASE: flooring | Flooring Preparation & Installation
            - Inspect subfloor, fill low spots with floor patch compound, and sand high joints smooth [Trade: carpenter] [Qty: 400] [Unit: sqft]
            - Roll out and lay acoustic vapor barrier underlayment with 2-inch overlapping taped seams [Trade: carpenter] [Qty: 400] [Unit: sqft]
            - Undercut door casings and jambs with oscillating multi-tool for flush slide-under [Trade: carpenter] [Qty: 400] [Unit: sqft]
            - Lay luxury vinyl click-lock flooring planks staggered across room maintaining 1/4 in. perimeter expansion gaps [Trade: carpenter] [Qty: 400] [Unit: sqft]
            - Engage click-lock joints with tapping block and dead-blow mallet for tight seams [Trade: carpenter] [Qty: 400] [Unit: sqft]

            CLARIFYING QUESTIONS (ONLY IF UNRESOLVED GAPS EXIST):
            If essential measurements or key decisions are completely missing from the brief (e.g. unknown room sq ft, unknown linear footage, or unknown client procurement), list each question at the end:
            CLARIFY: <id> | <Prompt question for user> | <Help explanation> | <Option 1>, <Option 2>, <Option 3> | <measurement or choice>
            GATEKEEPER: <trade_id> | <Reason why trade might be needed>

            IMPORTANT: Never output literal placeholder text like "<Option 1>" or "<Prompt question for user>". Provide real, project-specific questions and options only, or output NO clarify lines if all facts are known.
        """.trimIndent()

        val userPrompt = buildString {
            appendLine("PROJECT NAME: $projectName")
            appendLine("BRIEF: $brief")
            appendLine("EXPLICITLY REQUESTED TRADES: ${if (explicitTrades.isEmpty()) "None explicitly specified" else explicitTrades.joinToString(", ") { Phases.display(it) }}")
            if (excludedTrades.isNotEmpty()) {
                appendLine("EXCLUDED TRADES (DO NOT INCLUDE UNDER ANY CIRCUMSTANCES): ${excludedTrades.joinToString(", ") { Phases.display(it) }}")
            }
            if (takeoff.isNotEmpty()) {
                appendLine("MEASUREMENTS / TAKEOFF:")
                takeoff.forEach { (k, v) -> appendLine("  $k = $v") }
            }
            if (answerEffects.notes.isNotEmpty()) {
                appendLine("CLARIFIED DETAILS & SCOPE DECISIONS:")
                answerEffects.notes.forEach { appendLine("  • $it") }
            }
            if (answerEffects.flags.isNotEmpty()) {
                appendLine("SCOPE FLAGS & PREFERENCES:")
                answerEffects.flags.forEach { (k, v) -> appendLine("  $k = $v") }
            }
        }

        val raw = session.generate(
            system = systemPrompt,
            user = userPrompt,
            maxTokens = 1500,
            temperature = 0.2,
            thinking = false
        )

        val parsed = parseModelOutput(projectId, projectName, brief, raw, takeoff, answerEffects) ?: return null
        val deterministicGaps = buildDeterministicGaps(brief, parsed.phases, inputs, answerEffects)
        val detIds = deterministicGaps.map { it.id }.toSet()
        val detTargetKeys = deterministicGaps.mapNotNull { it.targetKey }.toSet()

        val filteredModelGaps = parsed.gaps.filterNot { mg ->
            mg.id in detIds || (mg.targetKey != null && mg.targetKey in detTargetKeys)
        }

        val finalGaps = (deterministicGaps + filteredModelGaps).distinctBy { it.id }
        return parsed.copy(gaps = finalGaps, phases = ensureMinimumScopeDetail(parsed.phases))
    }

    fun parseModelOutput(
        projectId: String,
        projectName: String,
        brief: String,
        raw: String,
        takeoff: Map<String, Double> = emptyMap(),
        answerEffects: AnswerEffects = AnswerEffects()
    ): ScopeWorkflow? {
        val phases = mutableListOf<WorkflowPhase>()
        val gaps = mutableListOf<Question>()
        var currentPhaseId: String? = null
        var currentPhaseName: String? = null
        var currentItems = mutableListOf<ScopeTaskItem>()
        var phaseOrder = 1

        val addOrMergePhase = { id: String, name: String, items: List<ScopeTaskItem> ->
            val existing = phases.firstOrNull { it.id == id }
            if (existing != null) {
                // If same name or generic display name, merge items into existing phase
                if (existing.name.equals(name, ignoreCase = true) || name == Phases.display(id)) {
                    val idx = phases.indexOf(existing)
                    phases[idx] = existing.copy(items = existing.items + items)
                } else {
                    // Distinct sub-phase name, assign unique ID so keys never collide
                    var uniqueId = "${id}_2"
                    var c = 2
                    while (phases.any { it.id == uniqueId }) {
                        c++
                        uniqueId = "${id}_$c"
                    }
                    phases.add(
                        WorkflowPhase(
                            id = uniqueId,
                            name = name,
                            order = phaseOrder++,
                            items = items
                        )
                    )
                }
            } else {
                phases.add(
                    WorkflowPhase(
                        id = id,
                        name = name,
                        order = phaseOrder++,
                        items = items
                    )
                )
            }
        }

        val explicitTrades = findExplicitTrades(brief)
        val activeAllowedTrades = explicitTrades + answerEffects.forcePhases
        val excludedTrades = answerEffects.excludePhases

        raw.lines().forEach { rawLine ->
            val line = rawLine.trim()

            // Gatekeeper tag emitted by model
            if (line.startsWith("GATEKEEPER:", ignoreCase = true)) {
                val tradeRaw = line.substringAfter("GATEKEEPER:").substringBefore("|").trim().lowercase().replace(" ", "_")
                val trade = when {
                    tradeRaw.contains("elec") -> Phases.ELECTRICAL
                    tradeRaw.contains("plumb") -> Phases.PLUMBING
                    tradeRaw.contains("roof") -> Phases.ROOFING
                    tradeRaw.contains("sid") -> Phases.SIDING
                    tradeRaw.contains("hvac") -> Phases.HVAC
                    else -> tradeRaw
                }
                if (trade !in excludedTrades && trade !in activeAllowedTrades) {
                    if (gaps.none { it.id == "gatekeeper_$trade" }) {
                        gaps.add(makeGatekeeperQuestion(trade))
                    }
                }
            } else if (line.startsWith("CLARIFY:", ignoreCase = true) || line.startsWith("GAP:", ignoreCase = true)) {
                val payload = if (line.startsWith("CLARIFY:", ignoreCase = true)) {
                    line.substringAfter("CLARIFY:")
                } else {
                    line.substringAfter("GAP:")
                }
                val parts = payload.split("|").map { it.trim() }
                if (parts.isNotEmpty()) {
                    val qId = parts[0].ifBlank { "q_${UUID.randomUUID().toString().take(6)}" }
                    val prompt = parts.getOrNull(1) ?: ""
                    var help = parts.getOrNull(2) ?: ""

                    // Strict anti-placeholder sanitizer: discard literal template lines
                    if (prompt.isBlank() || (prompt.contains("<") && prompt.contains(">"))) {
                        return@forEach
                    }
                    val pLower = prompt.lowercase()
                    if (pLower.contains("sheen") || pLower.contains("color") || pLower.contains("gloss") ||
                        pLower.contains("eggshell") || pLower.contains("shade") || pLower.contains("tint")
                    ) {
                        return@forEach
                    }
                    if (help.contains("<") && help.contains(">")) {
                        help = ""
                    }

                    // Check if question asks about an unmentioned trade
                    val tradeInPrompt = when {
                        pLower.contains("electr") || pLower.contains("outlet") || pLower.contains("circuit") -> Phases.ELECTRICAL
                        pLower.contains("plumb") || pLower.contains("pipe") || pLower.contains("drain") -> Phases.PLUMBING
                        pLower.contains("roof") -> Phases.ROOFING
                        pLower.contains("siding") -> Phases.SIDING
                        pLower.contains("hvac") || pLower.contains("duct") -> Phases.HVAC
                        else -> null
                    }
                    if (tradeInPrompt != null) {
                        if (tradeInPrompt in excludedTrades) {
                            return@forEach // Suppress for excluded trade
                        }
                        if (tradeInPrompt !in activeAllowedTrades) {
                            // Gatekeep instead of detailed question
                            if (gaps.none { it.id == "gatekeeper_$tradeInPrompt" }) {
                                gaps.add(makeGatekeeperQuestion(tradeInPrompt))
                            }
                            return@forEach
                        }
                    }

                    val optRaw = parts.getOrNull(3) ?: ""
                    val typeRaw = parts.getOrNull(4)?.lowercase() ?: ""

                    val isMeasurement = typeRaw.contains("measurement") ||
                        prompt.contains("sq ft", ignoreCase = true) ||
                        prompt.contains("dimensions", ignoreCase = true) ||
                        prompt.contains("how many", ignoreCase = true)

                    val optTokens = optRaw.split(",")
                        .map { it.trim() }
                        .filter { it.isNotBlank() && !(it.contains("<") && it.contains(">")) }

                    val options = optTokens.mapIndexed { idx, optText ->
                        val num = Regex("""\d+(?:\.\d+)?""").find(optText)?.value?.toDoubleOrNull()
                        QuestionOption(
                            value = "${qId}_$idx",
                            label = optText,
                            numeric = num,
                            isRecommended = idx == 0
                        )
                    }

                    // For choice questions, require at least one valid option
                    if (!isMeasurement && options.isEmpty()) {
                        return@forEach
                    }

                    gaps.add(
                        Question(
                            id = qId,
                            prompt = prompt,
                            help = help,
                            kind = if (isMeasurement) QuestionKind.MEASUREMENT else QuestionKind.CHOICE,
                            targetKey = if (isMeasurement) qId else null,
                            options = options,
                            emoji = if (isMeasurement) "📐" else "❓"
                        )
                    )
                }
            } else if (line.startsWith("PHASE:", ignoreCase = true)) {
                // Save previous phase
                if (currentPhaseId != null && currentItems.isNotEmpty()) {
                    if (currentPhaseId !in excludedTrades) {
                        addOrMergePhase(
                            currentPhaseId!!,
                            currentPhaseName ?: Phases.display(currentPhaseId!!),
                            currentItems.toList()
                        )
                    }
                    currentItems.clear()
                }

                val header = line.substringAfter("PHASE:", "").trim()
                if (header.contains("|")) {
                    currentPhaseId = header.substringBefore("|").trim().lowercase().replace(" ", "_")
                    currentPhaseName = header.substringAfter("|").trim()
                } else {
                    currentPhaseId = header.lowercase().replace(" ", "_")
                    currentPhaseName = Phases.display(currentPhaseId!!)
                }

                if (currentPhaseId in excludedTrades) {
                    currentPhaseId = null
                }
            } else if ((line.startsWith("-") || line.startsWith("*") || line.startsWith("•")) && currentPhaseId != null) {
                if (currentPhaseId !in excludedTrades) {
                    val bulletContent = line.replaceFirst(Regex("""^[-*•]\s*"""), "").trim()
                    if (bulletContent.isNotBlank()) {
                        val task = parseBulletLine(bulletContent, currentPhaseId!!)
                        currentItems.add(task)
                    }
                }
            }
        }

        if (currentPhaseId != null && currentItems.isNotEmpty() && currentPhaseId !in excludedTrades) {
            addOrMergePhase(
                currentPhaseId!!,
                currentPhaseName ?: Phases.display(currentPhaseId!!),
                currentItems.toList()
            )
        }

        if (phases.isEmpty()) return null

        // Preserve chronological sequence as proposed by the LLM
        val orderedPhases = phases.mapIndexed { idx, p ->
            p.copy(order = idx + 1)
        }

        return ScopeWorkflow(
            projectId = projectId,
            projectName = projectName,
            brief = brief,
            phases = ensureMinimumScopeDetail(orderedPhases),
            gaps = gaps
        )
    }

    private fun parseBulletLine(content: String, phaseId: String): ScopeTaskItem {
        var desc = content
        var trade = phaseId
        var qty = 1.0
        var unit = "lot"
        var notes = ""

        val tradeMatch = Regex("""\[Trade:\s*([^\]]+)\]""", RegexOption.IGNORE_CASE).find(desc)
        if (tradeMatch != null) {
            trade = tradeMatch.groupValues[1].trim().lowercase()
            desc = desc.replace(tradeMatch.value, "").trim()
        }

        val qtyMatch = Regex("""\[Qty:\s*([0-9.]+)\]""", RegexOption.IGNORE_CASE).find(desc)
        if (qtyMatch != null) {
            qty = qtyMatch.groupValues[1].toDoubleOrNull() ?: 1.0
            desc = desc.replace(qtyMatch.value, "").trim()
        }

        val unitMatch = Regex("""\[Unit:\s*([^\]]+)\]""", RegexOption.IGNORE_CASE).find(desc)
        if (unitMatch != null) {
            unit = unitMatch.groupValues[1].trim()
            desc = desc.replace(unitMatch.value, "").trim()
        }

        val notesMatch = Regex("""\[Notes?:\s*([^\]]+)\]""", RegexOption.IGNORE_CASE).find(desc)
        if (notesMatch != null) {
            notes = notesMatch.groupValues[1].trim()
            desc = desc.replace(notesMatch.value, "").trim()
        }

        return ScopeTaskItem(
            id = UUID.randomUUID().toString(),
            phaseId = phaseId,
            description = desc,
            trade = trade,
            qty = qty,
            unit = unit,
            notes = notes,
            isIncluded = true
        )
    }

    // ─── Deterministic Universal Generator ───────────────────────────────────

    fun buildDeterministicGaps(
        brief: String,
        phases: List<WorkflowPhase>,
        inputs: TakeoffInputs,
        answerEffects: AnswerEffects = AnswerEffects()
    ): List<Question> {
        val gaps = mutableListOf<Question>()
        val lowerBrief = brief.lowercase()
        val phaseIds = phases.map { it.id.lowercase() }.toSet()
        val hasPhase = { id: String -> phaseIds.any { it.contains(id) } }

        val sqftMatch = Regex("""(\d+(?:\.\d+)?)\s*(?:sq\s*ft|sqft|sf|square\s*feet)""", RegexOption.IGNORE_CASE).find(lowerBrief)
        val extractedSqft = sqftMatch?.groupValues?.get(1)?.toDoubleOrNull()

        // 1. Flooring Domain Questions
        val isFlooring = lowerBrief.contains("floor") || lowerBrief.contains("lvp") ||
            lowerBrief.contains("vinyl") || lowerBrief.contains("plank") ||
            lowerBrief.contains("laminate") || lowerBrief.contains("hardwood") || hasPhase("floor")

        if (isFlooring) {
            val floorSqft = answerEffects.takeoff[TakeoffKeys.FLOOR_SQFT]
                ?: inputs.v(TakeoffKeys.FLOOR_SQFT).takeIf { it > 0.0 }
                ?: extractedSqft

            if (floorSqft == null && answerEffects.raw["q_floor_sqft"] == null) {
                gaps.add(
                    Question(
                        id = "q_floor_sqft",
                        prompt = "What is the total floor area to cover (sq ft)?",
                        help = "Needed to calculate flooring cartons, underlayment rolls, and labor hours.",
                        kind = QuestionKind.MEASUREMENT,
                        targetKey = TakeoffKeys.FLOOR_SQFT,
                        emoji = "📐",
                        options = listOf(
                            QuestionOption("fl_250", "250 sq ft", numeric = 250.0),
                            QuestionOption("fl_400", "400 sq ft", numeric = 400.0, isRecommended = true),
                            QuestionOption("fl_600", "600 sq ft", numeric = 600.0),
                            QuestionOption("fl_1000", "1,000 sq ft", numeric = 1000.0)
                        )
                    )
                )
            }

            // Material Supplier Question
            val supplierSpecified = lowerBrief.contains("client") || lowerBrief.contains("homeowner") ||
                lowerBrief.contains("furnish") || lowerBrief.contains("contractor provide") ||
                lowerBrief.contains("supplying") || lowerBrief.contains("supplied")
            if (!supplierSpecified && answerEffects.flags["client_supplies_materials"] == null &&
                answerEffects.flags["contractor_supplies_materials"] == null && answerEffects.raw["q_material_supplier"] == null
            ) {
                gaps.add(
                    Question(
                        id = "q_material_supplier",
                        prompt = "Who supplies the primary materials (e.g. flooring, trim, lumber)?",
                        help = "Determines whether primary materials are billed or client-supplied.",
                        kind = QuestionKind.CHOICE,
                        emoji = "📦",
                        options = listOf(
                            QuestionOption("mat_contractor", "Contractor supplies primary materials", isRecommended = true, implies = listOf("flag:contractor_supplies_materials=on")),
                            QuestionOption("mat_client", "Client / Homeowner supplies primary materials", implies = listOf("flag:client_supplies_materials=on"))
                        )
                    )
                )
            }

            // Doorway Transitions Question
            if (answerEffects.flags["include_transitions"] == null && answerEffects.flags["no_transitions"] == null && answerEffects.raw["q_transitions"] == null) {
                gaps.add(
                    Question(
                        id = "q_transitions",
                        prompt = "Are doorway transition strips / threshold moldings needed?",
                        help = "Includes transition T-moldings at doorways or room thresholds.",
                        kind = QuestionKind.CHOICE,
                        emoji = "🚪",
                        options = listOf(
                            QuestionOption("trans_yes", "Yes, include doorway transition strips", isRecommended = true, implies = listOf("flag:include_transitions=on")),
                            QuestionOption("trans_no", "No transitions needed", implies = listOf("flag:no_transitions=on"))
                        )
                    )
                )
            }

            // Underlayment Question
            if (answerEffects.flags["include_underlayment"] == null && answerEffects.flags["no_underlayment"] == null && answerEffects.raw["q_underlayment"] == null) {
                gaps.add(
                    Question(
                        id = "q_underlayment",
                        prompt = "Does the flooring require a separate acoustic/vapor underlayment roll?",
                        help = "Includes separate acoustic vapor barrier rolls if needed.",
                        kind = QuestionKind.CHOICE,
                        emoji = "📜",
                        options = listOf(
                            QuestionOption("und_yes", "Yes, separate underlayment required", isRecommended = true, implies = listOf("flag:include_underlayment=on")),
                            QuestionOption("und_no", "No, pre-attached padding / not needed", implies = listOf("flag:no_underlayment=on"))
                        )
                    )
                )
            }
        }

        // 2. Demo & Disposal Questions
        val hasDemoOrRemodel = lowerBrief.contains("demo") || lowerBrief.contains("tear out") ||
            lowerBrief.contains("remove") || lowerBrief.contains("convert") || isFlooring ||
            hasPhase("demo") || hasPhase("siteprep")
        val dumpsterSpecified = lowerBrief.contains("dumpster") || lowerBrief.contains("haul") || lowerBrief.contains("myself")
        if (hasDemoOrRemodel && !dumpsterSpecified &&
            answerEffects.flags["no_dumpster"] == null && answerEffects.flags["dumpster_rental"] == null &&
            answerEffects.flags["contractor_haul_off"] == null && answerEffects.raw["q_dumpster"] == null && answerEffects.raw["q_disposal"] == null
        ) {
            gaps.add(
                Question(
                    id = "q_dumpster",
                    prompt = "How is tear-out debris being hauled away?",
                    help = "Determines disposal fee, dumpster rental, or truck haul-off.",
                    kind = QuestionKind.CHOICE,
                    emoji = "🗑️",
                    options = listOf(
                        QuestionOption("dump_haul", "Contractor truck haul-off", isRecommended = true, implies = listOf("flag:contractor_haul_off=on")),
                        QuestionOption("dump_yes", "Yes, include dumpster rental on site", implies = listOf("phase:demo", "flag:dumpster_rental=on")),
                        QuestionOption("dump_no", "Homeowner / client disposal (no dumpster)", implies = listOf("flag:no_dumpster=on"))
                    )
                )
            )
        }

        // 3. Fine Woodworking
        val isWoodworking = lowerBrief.contains("woodworking") || lowerBrief.contains("milling") ||
            lowerBrief.contains("chess") || lowerBrief.contains("furniture") || hasPhase("milling") || hasPhase("joinery")
        if (isWoodworking && answerEffects.raw["q_wood_species"] == null) {
            gaps.add(
                Question(
                    id = "q_wood_species",
                    prompt = "Which hardwood species combo should be used?",
                    help = "Determines hardwood lumber stock costs.",
                    kind = QuestionKind.CHOICE,
                    emoji = "🪵",
                    options = listOf(
                        QuestionOption("wood_wm", "Walnut & Hard Maple", isRecommended = true),
                        QuestionOption("wood_cm", "Cherry & Hard Maple"),
                        QuestionOption("wood_wo", "White Oak & Walnut")
                    )
                )
            )
        }

        // 4. Drywall
        val hasDrywall = lowerBrief.contains("drywall") || lowerBrief.contains("sheetrock") ||
            lowerBrief.contains("patch") || lowerBrief.contains("greenboard") || lowerBrief.contains("backer board") || hasPhase("drywall")
        if (hasDrywall) {
            val clarifiedDrywallSqft = answerEffects.takeoff[TakeoffKeys.DRYWALL_SQFT]
                ?: inputs.v(TakeoffKeys.DRYWALL_SQFT).takeIf { it > 0.0 }
                ?: extractedSqft
            if (clarifiedDrywallSqft == null && answerEffects.raw["q_drywall_sqft"] == null) {
                gaps.add(
                    Question(
                        id = "q_drywall_sqft",
                        prompt = "Wall area needing patch or new backer board (sq ft)?",
                        help = "Used to estimate backer boards, screws, mesh tape, and waterproofing.",
                        kind = QuestionKind.MEASUREMENT,
                        targetKey = TakeoffKeys.DRYWALL_SQFT,
                        emoji = "🧱",
                        options = listOf(
                            QuestionOption("dry_60", "60 sq ft (standard 3-wall alcove)", numeric = 60.0, isRecommended = true),
                            QuestionOption("dry_100", "100 sq ft (large enclosure)", numeric = 100.0),
                            QuestionOption("dry_160", "160 sq ft (room patch)", numeric = 160.0)
                        )
                    )
                )
            }
        }

        // 5. Fixtures
        val hasFixtures = lowerBrief.contains("fixture") || lowerBrief.contains("shower") || lowerBrief.contains("tub") ||
            lowerBrief.contains("vanity") || lowerBrief.contains("toilet") ||
            Regex("""\bshower\s*stall\b""", RegexOption.IGNORE_CASE).containsMatchIn(lowerBrief) || hasPhase("fixtures")
        if (hasFixtures) {
            val supplierSpecified = lowerBrief.contains("client") || lowerBrief.contains("homeowner") ||
                lowerBrief.contains("furnish") || lowerBrief.contains("contractor provide") ||
                lowerBrief.contains("supplying") || lowerBrief.contains("supplied")
            if (!supplierSpecified && answerEffects.flags["customer_supplied_fixtures"] == null &&
                answerEffects.flags["contractor_supplies_fixtures"] == null && answerEffects.raw["q_fixtures_supply"] == null
            ) {
                gaps.add(
                    Question(
                        id = "q_fixtures_supply",
                        prompt = "Who supplies the main fixture unit (e.g. fixtures / vanity / unit)?",
                        help = "Determines whether fixture purchase cost is included in material total.",
                        kind = QuestionKind.CHOICE,
                        emoji = "🚿",
                        options = listOf(
                            QuestionOption("fix_contractor", "Contractor supplies fixture", isRecommended = true, implies = listOf("flag:contractor_supplies_fixtures=on")),
                            QuestionOption("fix_customer_supplied", "Client / homeowner supplies fixture", implies = listOf("flag:customer_supplied_fixtures=on"))
                        )
                    )
                )
            }
        }

        // 6. Paint
        val hasPaint = lowerBrief.contains("paint") || lowerBrief.contains("repaint") || lowerBrief.contains("stain") || hasPhase("paint")
        if (hasPaint) {
            val clarifiedPaintSqft = answerEffects.takeoff[TakeoffKeys.PAINT_SQFT]
                ?: inputs.v(TakeoffKeys.PAINT_SQFT).takeIf { it > 0.0 }
                ?: extractedSqft
            if (clarifiedPaintSqft == null && answerEffects.raw["q_paint_sqft"] == null) {
                gaps.add(
                    Question(
                        id = "q_paint_sqft",
                        prompt = "Area to repaint (sq ft)?",
                        help = "Determines primer and finish coat paint gallons and labor hours.",
                        kind = QuestionKind.MEASUREMENT,
                        targetKey = TakeoffKeys.PAINT_SQFT,
                        emoji = "🎨",
                        options = listOf(
                            QuestionOption("paint_80", "80 sq ft (accent / touchup)", numeric = 80.0),
                            QuestionOption("paint_180", "180 sq ft (average bathroom walls)", numeric = 180.0, isRecommended = true),
                            QuestionOption("paint_350", "350 sq ft (large bathroom or room)", numeric = 350.0)
                        )
                    )
                )
            }
        }

        // 7. Duration & Permit
        val explicitDuration = findExplicitDuration(brief)
        val durationFromInputs = inputs.v(TakeoffKeys.DURATION_DAYS) ?: 0.0
        val effectiveDuration = if (explicitDuration != null) explicitDuration else if (durationFromInputs > 0.0) durationFromInputs else null

        if (effectiveDuration == null && TakeoffKeys.DURATION_DAYS !in answerEffects.takeoff && gaps.none { it.id == "q_duration" }) {
            val baselineDays = computeBaselineDays(phases)
            gaps.add(0, makeDurationQuestion(baselineDays))
        }
        if (shouldCheckPermit(brief, phases) && answerEffects.flags["permit"] == null && answerEffects.flags["permit_off"] == null && gaps.none { it.id == "q_permit" }) {
            val insertIdx = if (gaps.any { it.id == "q_duration" }) 1 else 0
            gaps.add(insertIdx.coerceAtMost(gaps.size), makePermitQuestion())
        }

        return gaps
    }

    fun generateDeterministic(
        projectId: String,
        projectName: String,
        brief: String,
        inputs: TakeoffInputs,
        answerEffects: AnswerEffects = AnswerEffects()
    ): ScopeWorkflow {
        val lowerBrief = brief.lowercase()
        val phases = mutableListOf<WorkflowPhase>()
        val gaps = mutableListOf<Question>()
        var phaseOrder = 1

        val assemblySpec = BriefSpecParser.parse(brief, inputs)
        if (assemblySpec != null && assemblySpec.usable && assemblySpec.kind == "lean_to") {
            return buildLeanToWorkflow(projectId, projectName, brief, assemblySpec, inputs, answerEffects)
        }

        // Extract numbers and units from brief
        val sqftMatch = Regex("""(\d+(?:\.\d+)?)\s*(?:sq\s*ft|sqft|sf|square\s*feet)""", RegexOption.IGNORE_CASE).find(lowerBrief)
        val extractedSqft = sqftMatch?.groupValues?.get(1)?.toDoubleOrNull()

        val lfMatch = Regex("""(\d+(?:\.\d+)?)\s*(?:linear\s*ft|lin\s*ft|lnft|lf)""", RegexOption.IGNORE_CASE).find(lowerBrief)
        val extractedLf = lfMatch?.groupValues?.get(1)?.toDoubleOrNull()

        // ── 1. FLOORING DOMAIN ──
        val isFlooring = lowerBrief.contains("floor") || lowerBrief.contains("lvp") ||
            lowerBrief.contains("vinyl") || lowerBrief.contains("plank") ||
            lowerBrief.contains("laminate") || lowerBrief.contains("hardwood")

        if (isFlooring) {
            val floorSqft = answerEffects.takeoff[TakeoffKeys.FLOOR_SQFT]
                ?: inputs.v(TakeoffKeys.FLOOR_SQFT).takeIf { it > 0.0 }
                ?: extractedSqft

            if (floorSqft == null) {
                gaps.add(
                    Question(
                        id = "q_floor_sqft",
                        prompt = "What is the total floor area to cover (sq ft)?",
                        help = "Needed to calculate flooring cartons, underlayment rolls, and labor hours.",
                        kind = QuestionKind.MEASUREMENT,
                        targetKey = TakeoffKeys.FLOOR_SQFT,
                        emoji = "📐",
                        options = listOf(
                            QuestionOption("fl_250", "250 sq ft", numeric = 250.0),
                            QuestionOption("fl_400", "400 sq ft", numeric = 400.0, isRecommended = true),
                            QuestionOption("fl_600", "600 sq ft", numeric = 600.0),
                            QuestionOption("fl_1000", "1,000 sq ft", numeric = 1000.0)
                        )
                    )
                )
            }
            val targetSqft = floorSqft ?: 400.0
            val hasBaseboard = lowerBrief.contains("baseboard") || lowerBrief.contains("trim")

            // Phase: Site Prep
            phases.add(
                WorkflowPhase(
                    id = "site_prep",
                    name = "Site Prep & Protection",
                    order = phaseOrder++,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "site_prep",
                            description = "Protect adjacent entryways and mask doorways against dust",
                            trade = "general",
                            qty = 1.0,
                            unit = "lot"
                        ),
                        ScopeTaskItem(
                            phaseId = "site_prep",
                            description = "Move furniture and clear entire work area",
                            trade = "general",
                            qty = 1.0,
                            unit = "lot"
                        )
                    )
                )
            )

            // Phase: Demo / Prep
            val demoItems = mutableListOf<ScopeTaskItem>()
            if (hasBaseboard) {
                demoItems.add(
                    ScopeTaskItem(
                        phaseId = "demo",
                        description = "Carefully score, pry, and remove existing baseboards and transition strips without damaging walls; pull nails and label for reinstallation",
                        trade = "carpenter",
                        qty = 1.0,
                        unit = "lot"
                    )
                )
            }
            if (lowerBrief.contains("demo") || lowerBrief.contains("remove existing") || lowerBrief.contains("tear out")) {
                demoItems.add(
                    ScopeTaskItem(
                        phaseId = "demo",
                        description = "Tear out existing flooring down to subfloor and haul debris",
                        trade = "demo",
                        qty = targetSqft,
                        unit = "sqft"
                    )
                )
            }
            demoItems.add(
                ScopeTaskItem(
                    phaseId = "demo",
                    description = "Inspect subfloor, sink high fasteners, and scrape / vacuum clean",
                    trade = "carpenter",
                    qty = targetSqft,
                    unit = "sqft"
                )
            )
            phases.add(
                WorkflowPhase(
                    id = "demo",
                    name = "Demolition & Subfloor Preparation",
                    order = phaseOrder++,
                    items = demoItems
                )
            )

            // Phase: Flooring Installation
            phases.add(
                WorkflowPhase(
                    id = "flooring",
                    name = "Flooring Installation",
                    order = phaseOrder++,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "flooring",
                            description = "Install vapor barrier acoustic underlayment with taped seams ($targetSqft sq ft)",
                            trade = "carpenter",
                            qty = targetSqft,
                            unit = "sqft"
                        ),
                        ScopeTaskItem(
                            phaseId = "flooring",
                            description = "Install luxury vinyl click-lock flooring planks staggered across room maintaining 1/4 in. perimeter expansion gaps ($targetSqft sq ft)",
                            trade = "carpenter",
                            qty = targetSqft,
                            unit = "sqft",
                            notes = "${targetSqft.toInt()} sq ft floor"
                        )
                    )
                )
            )

            // Phase: Trim & Baseboards
            if (hasBaseboard) {
                val trimItems = mutableListOf<ScopeTaskItem>()
                if (lowerBrief.contains("paint") || lowerBrief.contains("repainting")) {
                    trimItems.add(
                        ScopeTaskItem(
                            phaseId = "finish_carpentry",
                            description = "Sand, prep, and apply 2 finish coats of enamel paint to salvaged baseboard trim before reattachment",
                            trade = "painter",
                            qty = 1.0,
                            unit = "lot"
                        )
                    )
                }
                trimItems.add(
                    ScopeTaskItem(
                        phaseId = "finish_carpentry",
                        description = "Reinstall baseboards with 18-gauge brad nails into wall studs, miter corners, and caulk top seams",
                        trade = "carpenter",
                        qty = 1.0,
                        unit = "lot"
                    )
                )
                trimItems.add(
                    ScopeTaskItem(
                        phaseId = "finish_carpentry",
                        description = "Install coordinating doorway transition thresholds and shoe molding",
                        trade = "carpenter",
                        qty = 1.0,
                        unit = "lot"
                    )
                )
                phases.add(
                    WorkflowPhase(
                        id = "finish_carpentry",
                        name = "Baseboard & Trim Reinstallation",
                        order = phaseOrder++,
                        items = trimItems
                    )
                )
            }

            // Phase: Cleanup
            phases.add(
                WorkflowPhase(
                    id = "cleanup",
                    name = "Final Cleanup & Handover",
                    order = phaseOrder++,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "cleanup",
                            description = "Vacuum entire floor, detail mop with vinyl floor cleaner, and remove all off-cuts",
                            trade = "cleanup",
                            qty = 1.0,
                            unit = "lot"
                        ),
                        ScopeTaskItem(
                            phaseId = "cleanup",
                            description = "Final walkthrough inspection with property owner",
                            trade = "cleanup",
                            qty = 1.0,
                            unit = "lot"
                        )
                    )
                )
            )

            return ScopeWorkflow(
                projectId = projectId,
                projectName = projectName,
                brief = brief,
                phases = ensureMinimumScopeDetail(phases),
                gaps = gaps
            )
        }

        // ── 2. FINE WOODWORKING / FURNITURE / CHESSBOARDS ──
        val isWoodworking = lowerBrief.contains("chess") || lowerBrief.contains("furniture") ||
            lowerBrief.contains("table") || lowerBrief.contains("desk") ||
            lowerBrief.contains("chair") || lowerBrief.contains("cabinet") ||
            lowerBrief.contains("built in") || lowerBrief.contains("built-in") ||
            lowerBrief.contains("woodwork")

        if (isWoodworking) {
            val isChessboard = lowerBrief.contains("chess")
            if (isChessboard) {
                val hasSpecies = lowerBrief.contains("walnut") || lowerBrief.contains("maple") ||
                    lowerBrief.contains("cherry") || lowerBrief.contains("oak")
                if (!hasSpecies) {
                    gaps.add(
                        Question(
                            id = "q_wood_species",
                            prompt = "Which hardwood species combination for the chessboard squares?",
                            help = "Determines raw timber stock selection and milling requirements.",
                            kind = QuestionKind.CHOICE,
                            emoji = "🪵",
                            options = listOf(
                                QuestionOption("spec_walnut_maple", "Black Walnut & Hard Maple (Classic Contrast)", isRecommended = true),
                                QuestionOption("spec_cherry_maple", "American Black Cherry & Hard Maple"),
                                QuestionOption("spec_walnut_oak", "Black Walnut & White Oak")
                            )
                        )
                    )
                }

                phases.add(
                    WorkflowPhase(
                        id = "material_milling",
                        name = "Hardwood Selection & Milling",
                        order = phaseOrder++,
                        items = listOf(
                            ScopeTaskItem(
                                phaseId = "material_milling",
                                description = "Hand-select FAS kiln-dried hardwood lumber stock free of checks, grain runout, or knots",
                                trade = "carpenter",
                                qty = 1.0,
                                unit = "lot"
                            ),
                            ScopeTaskItem(
                                phaseId = "material_milling",
                                description = "Face joint, edge joint, and plane stock to precision 3/4 in. thickness",
                                trade = "carpenter",
                                qty = 1.0,
                                unit = "lot"
                            )
                        )
                    )
                )

                phases.add(
                    WorkflowPhase(
                        id = "joinery_assembly",
                        name = "Precision Joinery & Glue-Up",
                        order = phaseOrder++,
                        items = listOf(
                            ScopeTaskItem(
                                phaseId = "joinery_assembly",
                                description = "Rip alternating contrasting hardwood strips on precision table saw with dedicated glue-line rip blade",
                                trade = "carpenter",
                                qty = 1.0,
                                unit = "lot"
                            ),
                            ScopeTaskItem(
                                phaseId = "joinery_assembly",
                                description = "Edge-glue initial alternating panel with waterproof PVA adhesive under parallel clamping pressure with rigid cauls",
                                trade = "carpenter",
                                qty = 1.0,
                                unit = "lot"
                            ),
                            ScopeTaskItem(
                                phaseId = "joinery_assembly",
                                description = "Crosscut panel into alternating strips, alternate rows to create 64-square checkerboard field, and clamp final field assembly",
                                trade = "carpenter",
                                qty = 1.0,
                                unit = "lot"
                            ),
                            ScopeTaskItem(
                                phaseId = "joinery_assembly",
                                description = "Frame playing field with solid mitered hardwood border incorporating splined corner joints",
                                trade = "carpenter",
                                qty = 1.0,
                                unit = "lot"
                            )
                        )
                    )
                )

                phases.add(
                    WorkflowPhase(
                        id = "finishing",
                        name = "Detail Sanding & Hand-Rubbed Finish",
                        order = phaseOrder++,
                        items = listOf(
                            ScopeTaskItem(
                                phaseId = "finishing",
                                description = "Progressively flatten with card scrapers and sand through 120, 180, 240, and 320 grit sandpaper with water pop raise between grits",
                                trade = "carpenter",
                                qty = 1.0,
                                unit = "lot"
                            ),
                            ScopeTaskItem(
                                phaseId = "finishing",
                                description = "Apply 3 coats of hand-rubbed tung oil / hard-wax finish with micro-mesh polishing between coats",
                                trade = "carpenter",
                                qty = 1.0,
                                unit = "lot"
                            )
                        )
                    )
                )

                phases.add(
                    WorkflowPhase(
                        id = "cleanup",
                        name = "Buffing, Corner Pads & Delivery",
                        order = phaseOrder++,
                        items = listOf(
                            ScopeTaskItem(
                                phaseId = "cleanup",
                                description = "Buff board to rich satin sheen and install recessed non-marring felt corner feet",
                                trade = "carpenter",
                                qty = 1.0,
                                unit = "lot"
                            ),
                            ScopeTaskItem(
                                phaseId = "cleanup",
                                description = "Final quality control inspection and custom protective packaging",
                                trade = "carpenter",
                                qty = 1.0,
                                unit = "lot"
                            )
                        )
                    )
                )

                return ScopeWorkflow(
                    projectId = projectId,
                    projectName = projectName,
                    brief = brief,
                    phases = ensureMinimumScopeDetail(phases),
                    gaps = gaps
                )
            }
        }

        // ── 3. LOG CABIN REPAIR ──
        val isLogCabin = lowerBrief.contains("log cabin") || lowerBrief.contains("log") ||
            lowerBrief.contains("chink")

        if (isLogCabin) {
            phases.add(
                WorkflowPhase(
                    id = "inspection_prep",
                    name = "Log Course Inspection & Prep",
                    order = phaseOrder++,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "inspection_prep",
                            description = "Probe and sound all exterior log courses, sill logs, and corner notches to map decay and insect penetration",
                            trade = "carpenter",
                            qty = 1.0,
                            unit = "lot"
                        )
                    )
                )
            )

            phases.add(
                WorkflowPhase(
                    id = "timber_repair",
                    name = "Log Dutchman & Timber Restoration",
                    order = phaseOrder++,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "timber_repair",
                            description = "Chisel and cut away decayed log sections down to sound heartwood",
                            trade = "carpenter",
                            qty = 1.0,
                            unit = "lot"
                        ),
                        ScopeTaskItem(
                            phaseId = "timber_repair",
                            description = "Scribe, shape, and fit replacement timber Dutchman patches / half-logs with structural timber screws and polyurethane adhesive",
                            trade = "carpenter",
                            qty = 1.0,
                            unit = "lot"
                        )
                    )
                )
            )

            phases.add(
                WorkflowPhase(
                    id = "chinking_sealing",
                    name = "Chinking & Weather-Sealing",
                    order = phaseOrder++,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "chinking_sealing",
                            description = "Remove failed existing chinking and clean joint channels with wire wheels",
                            trade = "carpenter",
                            qty = 1.0,
                            unit = "lot"
                        ),
                        ScopeTaskItem(
                            phaseId = "chinking_sealing",
                            description = "Install closed-cell foam backer rod in log joints to provide proper two-point adhesion",
                            trade = "carpenter",
                            qty = 1.0,
                            unit = "lot"
                        ),
                        ScopeTaskItem(
                            phaseId = "chinking_sealing",
                            description = "Apply elastomeric acrylic log chinking sealant and tool smooth with foam trowels",
                            trade = "carpenter",
                            qty = 1.0,
                            unit = "lot"
                        )
                    )
                )
            )

            phases.add(
                WorkflowPhase(
                    id = "preservative_coating",
                    name = "Wood Preservative & Protective Staining",
                    order = phaseOrder++,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "preservative_coating",
                            description = "Wash and clean log surfaces; treat affected timber with borate wood preservative",
                            trade = "painter",
                            qty = 1.0,
                            unit = "lot"
                        ),
                        ScopeTaskItem(
                            phaseId = "preservative_coating",
                            description = "Apply 2 coats of premium penetrating exterior log stain with UV and mildew protection",
                            trade = "painter",
                            qty = 1.0,
                            unit = "lot"
                        )
                    )
                )
            )

            phases.add(
                WorkflowPhase(
                    id = "cleanup",
                    name = "Site Cleanup & Debris Disposal",
                    order = phaseOrder++,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "cleanup",
                            description = "Collect and dispose of all deteriorated log debris and masking materials",
                            trade = "cleanup",
                            qty = 1.0,
                            unit = "lot"
                        )
                    )
                )
            )

            return ScopeWorkflow(
                projectId = projectId,
                projectName = projectName,
                brief = brief,
                phases = ensureMinimumScopeDetail(phases),
                gaps = gaps
            )
        }

        // ── 4. AUTOMOTIVE REPAIR ──
        val isAutomotive = lowerBrief.contains("auto") || lowerBrief.contains("vehicle") ||
            lowerBrief.contains("brake") || lowerBrief.contains("engine") ||
            lowerBrief.contains("transmission") || lowerBrief.contains("mechanic") ||
            lowerBrief.contains("car ") || lowerBrief.contains("truck ")

        if (isAutomotive) {
            phases.add(
                WorkflowPhase(
                    id = "diagnostics_prep",
                    name = "Diagnostics & Rack Preparation",
                    order = phaseOrder++,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "diagnostics_prep",
                            description = "Position vehicle on lift, perform initial inspection, and disconnect 12V battery",
                            trade = "mechanic",
                            qty = 1.0,
                            unit = "lot"
                        )
                    )
                )
            )

            phases.add(
                WorkflowPhase(
                    id = "mechanical_disassembly",
                    name = "Component Disassembly & Inspection",
                    order = phaseOrder++,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "mechanical_disassembly",
                            description = "Drain fluids into environmental containment as needed, disassemble worn components, and clean mounting surfaces",
                            trade = "mechanic",
                            qty = 1.0,
                            unit = "lot"
                        )
                    )
                )
            )

            phases.add(
                WorkflowPhase(
                    id = "component_installation",
                    name = "Component Replacement & Fastening",
                    order = phaseOrder++,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "component_installation",
                            description = "Install new replacement components and torque all critical fasteners to factory specifications with calibrated torque wrench",
                            trade = "mechanic",
                            qty = 1.0,
                            unit = "lot"
                        )
                    )
                )
            )

            phases.add(
                WorkflowPhase(
                    id = "fluids_testing",
                    name = "Fluids, System Bleed & Road Test",
                    order = phaseOrder++,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "fluids_testing",
                            description = "Refill manufacturer-approved fluids, bleed lines, and inspect for leaks",
                            trade = "mechanic",
                            qty = 1.0,
                            unit = "lot"
                        ),
                        ScopeTaskItem(
                            phaseId = "fluids_testing",
                            description = "Perform diagnostic scan, reset monitors, and conduct comprehensive road test",
                            trade = "mechanic",
                            qty = 1.0,
                            unit = "lot"
                        )
                    )
                )
            )

            phases.add(
                WorkflowPhase(
                    id = "cleanup",
                    name = "Shop Cleanup & Environmental Disposal",
                    order = phaseOrder++,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "cleanup",
                            description = "Clean vehicle touchpoints and transport waste fluids / parts to certified recycling center",
                            trade = "mechanic",
                            qty = 1.0,
                            unit = "lot"
                        )
                    )
                )
            )

            return ScopeWorkflow(
                projectId = projectId,
                projectName = projectName,
                brief = brief,
                phases = ensureMinimumScopeDetail(phases),
                gaps = gaps
            )
        }

        // ── 5. DUMP RUNS & HAULING ──
        val isHauling = lowerBrief.contains("dump") || lowerBrief.contains("haul") ||
            lowerBrief.contains("cleanout") || lowerBrief.contains("junk") ||
            lowerBrief.contains("trash")

        if (isHauling) {
            phases.add(
                WorkflowPhase(
                    id = "staging_loading",
                    name = "Debris Staging & Vehicle Loading",
                    order = phaseOrder++,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "staging_loading",
                            description = "Gather, sort, and consolidate debris into recyclable and non-recyclable loads",
                            trade = "laborer",
                            qty = 1.0,
                            unit = "lot"
                        ),
                        ScopeTaskItem(
                            phaseId = "staging_loading",
                            description = "Load materials into utility trailer / truck bed, distributing weight evenly",
                            trade = "laborer",
                            qty = 1.0,
                            unit = "lot"
                        )
                    )
                )
            )

            phases.add(
                WorkflowPhase(
                    id = "transport_disposal",
                    name = "Transport & Transfer Station Disposal",
                    order = phaseOrder++,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "transport_disposal",
                            description = "Secure load with heavy-duty tarps and ratchet straps per highway safety regulations",
                            trade = "laborer",
                            qty = 1.0,
                            unit = "lot"
                        ),
                        ScopeTaskItem(
                            phaseId = "transport_disposal",
                            description = "Transport to municipal transfer station and offload materials into designated disposal bins",
                            trade = "laborer",
                            qty = 1.0,
                            unit = "lot"
                        )
                    )
                )
            )

            phases.add(
                WorkflowPhase(
                    id = "site_sweep",
                    name = "Final Site Sweep & Handover",
                    order = phaseOrder++,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = "site_sweep",
                            description = "Rake, sweep, and perform magnetic nail sweep across loading area",
                            trade = "cleanup",
                            qty = 1.0,
                            unit = "lot"
                        )
                    )
                )
            )

            return ScopeWorkflow(
                projectId = projectId,
                projectName = projectName,
                brief = brief,
                phases = ensureMinimumScopeDetail(phases),
                gaps = gaps
            )
        }

        // ── 6. GENERAL CONSTRUCTION / BUILDING DOMAIN ──
        // Site Prep
        phases.add(
            WorkflowPhase(
                id = Phases.SITEPREP,
                name = Phases.display(Phases.SITEPREP),
                order = phaseOrder++,
                items = listOf(
                    ScopeTaskItem(
                        phaseId = Phases.SITEPREP,
                        description = "Mobilize tools, materials, and install site protection",
                        trade = "general",
                        qty = 1.0,
                        unit = "lot"
                    )
                )
            )
        )

        // Demo
        if (lowerBrief.contains("demo") || lowerBrief.contains("tear out") || lowerBrief.contains("remove") || lowerBrief.contains("convert")) {
            val dumpsterSpecified = lowerBrief.contains("dumpster") || lowerBrief.contains("haul") || lowerBrief.contains("myself")
            if (!dumpsterSpecified && answerEffects.flags["no_dumpster"] == null && answerEffects.flags["dumpster_rental"] == null && answerEffects.raw["q_dumpster"] == null) {
                gaps.add(
                    Question(
                        id = "q_dumpster",
                        prompt = "Will you need a dumpster on site?",
                        help = "Adds disposal and haul-off.",
                        kind = QuestionKind.CHOICE,
                        emoji = "🗑️",
                        options = listOf(
                            QuestionOption("dump_no", "No dumpster needed — homeowner or local haul-off", isRecommended = true, implies = listOf("flag:no_dumpster=on")),
                            QuestionOption("dump_yes", "Yes, include dumpster rental", implies = listOf("phase:demo", "flag:dumpster_rental=on")),
                            QuestionOption("dump_unknown", "Not sure — allowance")
                        )
                    )
                )
            }
            phases.add(
                WorkflowPhase(
                    id = Phases.DEMO,
                    name = Phases.display(Phases.DEMO),
                    order = phaseOrder++,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.DEMO,
                            description = "Demolish designated existing structures and haul debris to disposal",
                            trade = "demo",
                            qty = 1.0,
                            unit = "lot"
                        )
                    )
                )
            )
        }

        // Framing / Structural
        if (lowerBrief.contains("frame") || lowerBrief.contains("stud") || lowerBrief.contains("wall") ||
            lowerBrief.contains("beam") || lowerBrief.contains("rafter") || lowerBrief.contains("joist") ||
            lowerBrief.contains("ledger") || lowerBrief.contains("header") ||
            (lowerBrief.contains("tub") && (lowerBrief.contains("shower") || lowerBrief.contains("convert") || lowerBrief.contains("remove")))
        ) {
            phases.add(
                WorkflowPhase(
                    id = Phases.FRAMING,
                    name = Phases.display(Phases.FRAMING),
                    order = phaseOrder++,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.FRAMING,
                            description = "Erect structural wood framing, backing blocks, and headers per plan",
                            trade = "carpentry",
                            qty = 1.0,
                            unit = "lot"
                        )
                    )
                )
            )
        }

        // Trades (Plumbing, Electrical, Drywall, Fixtures, Paint)
        if (lowerBrief.contains("plumb") || lowerBrief.contains("pipe") || lowerBrief.contains("drain") || lowerBrief.contains("valve")) {
            val plumbItems = mutableListOf<ScopeTaskItem>()
            if (lowerBrief.contains("relocate") && lowerBrief.contains("drain")) {
                plumbItems.add(
                    ScopeTaskItem(
                        phaseId = Phases.PLUMBING,
                        description = "Relocate drain rough-in to match specified layout",
                        trade = "plumbing",
                        qty = 1.0,
                        unit = "lot"
                    )
                )
            } else if (lowerBrief.contains("drain")) {
                plumbItems.add(
                    ScopeTaskItem(
                        phaseId = Phases.PLUMBING,
                        description = "Inspect and connect drain assembly",
                        trade = "plumbing",
                        qty = 1.0,
                        unit = "lot"
                    )
                )
            }
            plumbItems.add(
                ScopeTaskItem(
                    phaseId = Phases.PLUMBING,
                    description = "Rough-in supply and drainage piping and pressure test lines",
                    trade = "plumbing",
                    qty = 1.0,
                    unit = "lot"
                )
            )
            phases.add(
                WorkflowPhase(
                    id = Phases.PLUMBING,
                    name = Phases.display(Phases.PLUMBING),
                    order = phaseOrder++,
                    items = plumbItems
                )
            )
        }

        if (lowerBrief.contains("elect") || lowerBrief.contains("wire") || lowerBrief.contains("outlet") || lowerBrief.contains("light")) {
            phases.add(
                WorkflowPhase(
                    id = Phases.ELECTRICAL,
                    name = Phases.display(Phases.ELECTRICAL),
                    order = phaseOrder++,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.ELECTRICAL,
                            description = "Rough-in electrical circuits, junction boxes, and connect fixtures",
                            trade = "electrical",
                            qty = 1.0,
                            unit = "lot"
                        )
                    )
                )
            )
        }

        val hasDrywall = lowerBrief.contains("drywall") || lowerBrief.contains("sheetrock") ||
            lowerBrief.contains("patch") || lowerBrief.contains("greenboard") || lowerBrief.contains("backer board")

        if (hasDrywall) {
            val clarifiedDrywallSqft = answerEffects.takeoff[TakeoffKeys.DRYWALL_SQFT]
                ?: inputs.v(TakeoffKeys.DRYWALL_SQFT).takeIf { it > 0.0 }
                ?: extractedSqft
            if (clarifiedDrywallSqft == null && answerEffects.raw["q_drywall_sqft"] == null) {
                gaps.add(
                    Question(
                        id = "q_drywall_sqft",
                        prompt = "Wall area needing patch or new backer board (sq ft)?",
                        help = "Used to estimate backer boards, screws, mesh tape, and waterproofing.",
                        kind = QuestionKind.MEASUREMENT,
                        targetKey = TakeoffKeys.DRYWALL_SQFT,
                        emoji = "🧱",
                        options = listOf(
                            QuestionOption("dry_60", "60 sq ft (standard 3-wall alcove)", numeric = 60.0, isRecommended = true),
                            QuestionOption("dry_100", "100 sq ft (large enclosure)", numeric = 100.0),
                            QuestionOption("dry_160", "160 sq ft (room patch)", numeric = 160.0)
                        )
                    )
                )
            }
            val drywallQty = clarifiedDrywallSqft ?: 64.0
            phases.add(
                WorkflowPhase(
                    id = Phases.DRYWALL,
                    name = Phases.display(Phases.DRYWALL),
                    order = phaseOrder++,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.DRYWALL,
                            description = "Hang moisture-resistant drywall / backer board panels, tape joints, and apply joint compound ($drywallQty sq ft)",
                            trade = "drywall",
                            qty = drywallQty,
                            unit = "sqft"
                        )
                    )
                )
            )
        }

        val hasFixtures = lowerBrief.contains("fixture") || lowerBrief.contains("shower") || lowerBrief.contains("tub") ||
            lowerBrief.contains("vanity") || lowerBrief.contains("toilet") ||
            Regex("""\bshower\s*stall\b""", RegexOption.IGNORE_CASE).containsMatchIn(lowerBrief)

        if (hasFixtures) {
            val supplierSpecified = lowerBrief.contains("client") || lowerBrief.contains("homeowner") ||
                lowerBrief.contains("furnish") || lowerBrief.contains("contractor provide") ||
                lowerBrief.contains("supplying") || lowerBrief.contains("supplied")
            if (!supplierSpecified && answerEffects.flags["customer_supplied_fixtures"] == null &&
                answerEffects.flags["contractor_supplies_fixtures"] == null && answerEffects.raw["q_fixtures_supply"] == null
            ) {
                gaps.add(
                    Question(
                        id = "q_fixtures_supply",
                        prompt = "Who supplies the main fixture unit (e.g. fixtures / vanity / unit)?",
                        help = "Determines whether fixture purchase cost is included in material total.",
                        kind = QuestionKind.CHOICE,
                        emoji = "🚿",
                        options = listOf(
                            QuestionOption("fix_contractor", "Contractor supplies fixture", isRecommended = true, implies = listOf("flag:contractor_supplies_fixtures=on")),
                            QuestionOption("fix_customer_supplied", "Client / homeowner supplies fixture", implies = listOf("flag:customer_supplied_fixtures=on"))
                        )
                    )
                )
            }

            val clientSupplied = answerEffects.flags["customer_supplied_fixtures"] == true ||
                answerEffects.flags["homeowner_supplies_shower"] == true ||
                lowerBrief.contains("client is supplying") ||
                lowerBrief.contains("client supplying") || lowerBrief.contains("client-supplied") ||
                lowerBrief.contains("homeowner supply") || lowerBrief.contains("homeowner supplied")

            val fixtureItems = mutableListOf<ScopeTaskItem>()
            if (lowerBrief.contains("shower") || Regex("""\bshower\s*stall\b""", RegexOption.IGNORE_CASE).containsMatchIn(lowerBrief)) {
                val stallDesc = if (clientSupplied) {
                    "Install client-supplied walk-in shower stall enclosure and base per manufacturer specs"
                } else {
                    "Install and secure walk-in shower stall unit with structural support"
                }
                fixtureItems.add(
                    ScopeTaskItem(
                        phaseId = Phases.FIXTURES,
                        description = stallDesc,
                        trade = "fixtures",
                        qty = 1.0,
                        unit = "ea",
                        notes = if (clientSupplied) "Client supplied unit" else ""
                    )
                )
            }
            fixtureItems.add(
                ScopeTaskItem(
                    phaseId = Phases.FIXTURES,
                    description = "Install finish trim, fixtures, and seal with silicone",
                    trade = "plumbing",
                    qty = 1.0,
                    unit = "ea"
                )
            )
            phases.add(
                WorkflowPhase(
                    id = Phases.FIXTURES,
                    name = Phases.display(Phases.FIXTURES),
                    order = phaseOrder++,
                    items = fixtureItems
                )
            )
        }

        val hasPaint = lowerBrief.contains("paint") || lowerBrief.contains("repaint") || lowerBrief.contains("stain")
        if (hasPaint) {
            val clarifiedPaintSqft = answerEffects.takeoff[TakeoffKeys.PAINT_SQFT]
                ?: inputs.v(TakeoffKeys.PAINT_SQFT).takeIf { it > 0.0 }
                ?: extractedSqft
            if (clarifiedPaintSqft == null && answerEffects.raw["q_paint_sqft"] == null) {
                gaps.add(
                    Question(
                        id = "q_paint_sqft",
                        prompt = "Area to repaint (sq ft)?",
                        help = "Determines primer and finish coat paint gallons and labor hours.",
                        kind = QuestionKind.MEASUREMENT,
                        targetKey = TakeoffKeys.PAINT_SQFT,
                        emoji = "🎨",
                        options = listOf(
                            QuestionOption("paint_80", "80 sq ft (accent / touchup)", numeric = 80.0),
                            QuestionOption("paint_180", "180 sq ft (average bathroom walls)", numeric = 180.0, isRecommended = true),
                            QuestionOption("paint_350", "350 sq ft (large bathroom or room)", numeric = 350.0)
                        )
                    )
                )
            }
            val paintQty = clarifiedPaintSqft ?: 150.0
            phases.add(
                WorkflowPhase(
                    id = Phases.PAINT,
                    name = Phases.display(Phases.PAINT),
                    order = phaseOrder++,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.PAINT,
                            description = "Apply 1 coat primer and 2 finish coats of premium paint ($paintQty sq ft)",
                            trade = "paint",
                            qty = paintQty,
                            unit = "sqft"
                        )
                    )
                )
            )
        }

        // Cleanup
        phases.add(
            WorkflowPhase(
                id = Phases.CLEANUP,
                name = Phases.display(Phases.CLEANUP),
                order = phaseOrder++,
                items = listOf(
                    ScopeTaskItem(
                        phaseId = Phases.CLEANUP,
                        description = "Perform final job site cleanup, vacuuming, and walkthrough with property owner",
                        trade = "cleanup",
                        qty = 1.0,
                        unit = "lot"
                    )
                )
            )
        )

        val filteredPhases = phases.filter { it.id !in answerEffects.excludePhases }
        val deterministicGaps = buildDeterministicGaps(brief, filteredPhases, inputs, answerEffects)
        val finalGaps = (gaps + deterministicGaps).distinctBy { it.id }

        return ScopeWorkflow(
            projectId = projectId,
            projectName = projectName,
            brief = brief,
            phases = ensureMinimumScopeDetail(filteredPhases),
            gaps = finalGaps
        )
    }

    private fun buildLeanToWorkflow(
        projectId: String,
        projectName: String,
        brief: String,
        spec: AssemblySpec,
        inputs: TakeoffInputs? = null,
        answerEffects: AnswerEffects = AnswerEffects()
    ): ScopeWorkflow {
        val phases = mutableListOf<WorkflowPhase>()
        val gaps = mutableListOf<Question>()
        var order = 1

        val hasDimensions = brief.contains(Regex("""\d+\s*['xX×by]\s*\d+""")) ||
            (inputs != null && inputs.v(TakeoffKeys.FLOOR_SQFT) > 0.0) ||
            (answerEffects.takeoff[TakeoffKeys.FLOOR_SQFT] ?: 0.0) > 0.0
        if (!hasDimensions) {
            gaps.add(
                Question(
                    id = "q_dimensions",
                    prompt = "What are the dimensions (projection x length) of the lean-to or framing?",
                    help = "Distance extending out from the wall by width along the wall.",
                    emoji = "📐",
                    options = listOf(
                        QuestionOption("dim_6x10", "6 ft out × 10 ft wide (60 sq ft)", isRecommended = true, numeric = 60.0),
                        QuestionOption("dim_8x12", "8 ft out × 12 ft wide (96 sq ft)", numeric = 96.0),
                        QuestionOption("dim_10x12", "10 ft out × 12 ft wide (120 sq ft)", numeric = 120.0),
                        QuestionOption("dim_10x16", "10 ft out × 16 ft wide (160 sq ft)", numeric = 160.0),
                        QuestionOption("dim_12x16", "12 ft out × 16 ft wide (192 sq ft)", numeric = 192.0)
                    ),
                    important = true
                )
            )
        }

        // 1. Site Prep
        phases.add(
            WorkflowPhase(
                id = Phases.SITEPREP,
                name = Phases.display(Phases.SITEPREP),
                order = order++,
                items = listOf(
                    ScopeTaskItem(
                        phaseId = Phases.SITEPREP,
                        description = "Clear work area and grade sloped ground level at post footing locations",
                        trade = "carpentry",
                        qty = 1.0,
                        unit = "lot"
                    )
                )
            )
        )

        // 2. Foundation / Post Supports
        phases.add(
            WorkflowPhase(
                id = Phases.FOUNDATION,
                name = Phases.display(Phases.FOUNDATION),
                order = order++,
                items = listOf(
                    ScopeTaskItem(
                        phaseId = Phases.FOUNDATION,
                        description = "Set ${spec.postCount} precast concrete deck blocks level at outer perimeter bearing points",
                        trade = "carpentry",
                        qty = spec.postCount.toDouble(),
                        unit = "ea"
                    ),
                    ScopeTaskItem(
                        phaseId = Phases.FOUNDATION,
                        description = "Install 4x4 pressure-treated ground-contact posts secured to deck blocks with post bases",
                        trade = "carpentry",
                        qty = spec.postCount.toDouble(),
                        unit = "ea"
                    )
                )
            )
        )

        // 3. Framing & Structural Timber
        val framingItems = mutableListOf<ScopeTaskItem>()
        framingItems.add(
            ScopeTaskItem(
                phaseId = Phases.FRAMING,
                description = "Fasten 2x8 kiln-dried ledger board along barn wall using structural lag screws at code spacing",
                trade = "carpentry",
                qty = spec.widthFt,
                unit = "lf"
            )
        )
        val pliesWord = if (spec.beamPlies == 2) "double-ply" else "triple-ply"
        framingItems.add(
            ScopeTaskItem(
                phaseId = Phases.FRAMING,
                description = "Assemble and erect $pliesWord 2x8 outer support beam fastened to posts with structural post caps",
                trade = "carpentry",
                qty = spec.widthFt,
                unit = "lf"
            )
        )
        val rafterCount = Math.ceil((spec.widthFt * 12.0) / spec.rafterSpacingIn).toInt() + 1
        framingItems.add(
            ScopeTaskItem(
                phaseId = Phases.FRAMING,
                description = "Install 2x8 rafters at 16 in. on center with Simpson heavy-duty rafter hangers and ties",
                trade = "carpentry",
                qty = rafterCount.toDouble(),
                unit = "ea"
            )
        )
        framingItems.add(
            ScopeTaskItem(
                phaseId = Phases.FRAMING,
                description = "Install 5/8 in. exterior rated roof sheathing fastened with 8d ring-shank nails",
                trade = "carpentry",
                qty = spec.projectionFt * spec.widthFt,
                unit = "sqft"
            )
        )
        phases.add(
            WorkflowPhase(
                id = Phases.FRAMING,
                name = Phases.display(Phases.FRAMING),
                order = order++,
                items = framingItems
            )
        )

        // 4. Roofing (unless excluded)
        val hasRoofExclusion = spec.exclusions.contains("roofing") ||
            brief.contains("no roofing", ignoreCase = true) ||
            brief.contains("no shingle", ignoreCase = true)

        if (!hasRoofExclusion) {
            phases.add(
                WorkflowPhase(
                    id = Phases.ROOFING,
                    name = Phases.display(Phases.ROOFING),
                    order = order++,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.ROOFING,
                            description = "Install synthetic underlayment, drip edge, and metal roofing panels with gasketed fasteners",
                            trade = "roofing",
                            qty = spec.projectionFt * spec.widthFt,
                            unit = "sqft"
                        )
                    )
                )
            )
        }

        // 5. Cleanup
        phases.add(
            WorkflowPhase(
                id = Phases.CLEANUP,
                name = Phases.display(Phases.CLEANUP),
                order = order,
                items = listOf(
                    ScopeTaskItem(
                        phaseId = Phases.CLEANUP,
                        description = "Perform magnetic sweep for dropped fasteners and remove construction off-cuts",
                        trade = "cleanup",
                        qty = 1.0,
                        unit = "lot"
                    )
                )
            )
        )

        val filteredPhases = phases.filter { it.id !in answerEffects.excludePhases }

        val explicitDuration = findExplicitDuration(brief)
        val durationFromInputs = inputs?.v(TakeoffKeys.DURATION_DAYS) ?: 0.0
        val effectiveDuration = if (explicitDuration != null) explicitDuration else if (durationFromInputs > 0.0) durationFromInputs else null

        if (effectiveDuration == null &&
            TakeoffKeys.DURATION_DAYS !in answerEffects.takeoff && gaps.none { it.id == "q_duration" }) {
            val baselineDays = computeBaselineDays(filteredPhases)
            gaps.add(0, makeDurationQuestion(baselineDays))
        }
        if (shouldCheckPermit(brief, filteredPhases) && answerEffects.flags["permit"] == null && answerEffects.flags["permit_off"] == null && gaps.none { it.id == "q_permit" }) {
            val insertIdx = if (gaps.any { it.id == "q_duration" }) 1 else 0
            gaps.add(insertIdx.coerceAtMost(gaps.size), makePermitQuestion())
        }

        return ScopeWorkflow(
            projectId = projectId,
            projectName = projectName,
            brief = brief,
            phases = ensureMinimumScopeDetail(filteredPhases),
            gaps = gaps
        )
    }

    /**
     * Dynamically updates an existing drafted ScopeWorkflow with the user's clarified answers
     * (measurements, species choices, durations, procurement decisions).
     */
    fun updateWithAnswers(workflow: ScopeWorkflow, answerEffects: AnswerEffects): ScopeWorkflow {
        val durationDays = answerEffects.takeoff[TakeoffKeys.DURATION_DAYS]
            ?: answerEffects.raw["q_duration"]?.let { Regex("""\d+""").find(it)?.value?.toDoubleOrNull() }
        val clientSupplied = answerEffects.flags["customer_supplied_fixtures"] == true ||
            answerEffects.flags["homeowner_supplies_shower"] == true ||
            answerEffects.raw["q_fixtures_supply"]?.contains("customer") == true ||
            answerEffects.raw["q_fixtures_supply"]?.contains("client") == true
        val noDumpster = answerEffects.flags["no_dumpster"] == true ||
            answerEffects.raw["q_dumpster"] == "dump_no"
        val noTransitions = answerEffects.flags["no_transitions"] == true ||
            answerEffects.raw["q_transitions"] == "trans_no"
        val noUnderlayment = answerEffects.flags["no_underlayment"] == true ||
            answerEffects.raw["q_underlayment"] == "und_no"

        val updatedPhases = workflow.phases
            .filter { it.id !in answerEffects.excludePhases }
            .map { phase ->
            val updatedItems = phase.items.map { item ->
                var updatedItem = item

                // Check no transitions
                if (noTransitions && (item.description.contains("transition", ignoreCase = true) || item.description.contains("threshold", ignoreCase = true))) {
                    updatedItem = updatedItem.copy(isIncluded = false)
                }

                // Check no underlayment
                if (noUnderlayment && (item.description.contains("underlayment", ignoreCase = true) || item.description.contains("vapor barrier", ignoreCase = true))) {
                    updatedItem = updatedItem.copy(isIncluded = false)
                }

                // Check duration on site prep
                if (durationDays != null && (phase.id == Phases.SITEPREP || item.description.contains("duration", ignoreCase = true) || item.notes.contains("duration", ignoreCase = true))) {
                    updatedItem = updatedItem.copy(
                        description = "Mobilize tools and establish site staging (Estimated duration: ${durationDays.toInt()} working days)",
                        notes = "Projected duration: ${durationDays.toInt()} days"
                    )
                }

                // Check client-supplied fixture
                if (clientSupplied && phase.id == Phases.FIXTURES) {
                    if (item.description.contains("shower", ignoreCase = true) || Regex("""\bshower\s*stall\b""", RegexOption.IGNORE_CASE).containsMatchIn(item.description)) {
                        updatedItem = updatedItem.copy(
                            description = "Install client-supplied walk-in shower stall enclosure and base per manufacturer specs",
                            notes = "Client supplied unit"
                        )
                    }
                }

                // Check no dumpster on demo
                if (noDumpster && phase.id == Phases.DEMO) {
                    if (item.description.contains("haul", ignoreCase = true) || item.description.contains("dumpster", ignoreCase = true) || item.description.contains("debris", ignoreCase = true)) {
                        updatedItem = updatedItem.copy(
                            description = "Haul demo debris and offload off-site via truck (no dumpster rental required)",
                            notes = "No dumpster rental"
                        )
                    }
                }

                // Check if any answered measurement applies to this task
                for ((key, numVal) in answerEffects.takeoff) {
                    val keyLower = key.lowercase()
                    val applies = when {
                        keyLower.contains("floor") && (phase.id.contains("floor") || item.description.contains("floor", ignoreCase = true)) -> true
                        keyLower.contains("drywall") && (phase.id.contains("drywall") || item.description.contains("drywall", ignoreCase = true) || item.description.contains("backer", ignoreCase = true)) -> true
                        keyLower.contains("paint") && (phase.id.contains("paint") || item.description.contains("paint", ignoreCase = true)) -> true
                        keyLower.contains("dimension") || keyLower.contains("area") -> item.unit == "sqft"
                        else -> false
                    }

                    if (applies && numVal > 0.0) {
                        val newDesc = item.description.replace(Regex("""\(\d+(?:\.\d+)?\s*sq\s*ft\)"""), "(${numVal.toInt()} sq ft)")
                        updatedItem = updatedItem.copy(
                            qty = numVal,
                            description = if (newDesc != item.description) newDesc else "${item.description} (${numVal.toInt()} sq ft)"
                        )
                    }
                }

                // Check notes for trade or choices
                for (note in answerEffects.notes) {
                    if (note.isNotBlank() && updatedItem.notes.isBlank()) {
                        updatedItem = updatedItem.copy(notes = note)
                    }
                }

                updatedItem
            }
            phase.copy(items = updatedItems)
        }

        val answeredKeys = answerEffects.raw.keys + answerEffects.takeoff.keys
        val remainingGaps = workflow.gaps.filterNot { gap ->
            gap.id in answeredKeys || (gap.targetKey != null && gap.targetKey in answeredKeys)
        }

        return workflow.copy(
            phases = ensureMinimumScopeDetail(updatedPhases),
            gaps = remainingGaps
        )
    }

    fun ensureMinimumScopeDetail(phases: List<WorkflowPhase>): List<WorkflowPhase> {
        return phases.map { phase ->
            val sanitizedItems = phase.items.map { item ->
                val cleanDesc = item.description
                    .replace(Regex("""\$?\d+(?:\.\d+)?\s*(?:/|per)\s*\w+""", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("""\$\d+(?:\.\d+)?"""), "")
                    .replace(Regex("""\b(unit cost|material cost|material price|line total)\b.*""", RegexOption.IGNORE_CASE), "")
                    .trim()
                item.copy(description = cleanDesc)
            }.filter { it.description.isNotBlank() }.toMutableList()

            if (sanitizedItems.size < 4) {
                val trade = sanitizedItems.firstOrNull()?.trade?.ifBlank { phase.id } ?: phase.id
                val defaultBullets = generatePhaseExpansionBullets(phase.id, phase.name, trade)
                for (bullet in defaultBullets) {
                    if (sanitizedItems.size >= 4) break
                    val bulletDesc = bullet.description
                    if (sanitizedItems.none { it.description.equals(bulletDesc, ignoreCase = true) }) {
                        sanitizedItems.add(
                            ScopeTaskItem(
                                phaseId = phase.id,
                                description = bulletDesc,
                                trade = trade,
                                qty = bullet.qty,
                                unit = bullet.unit
                            )
                        )
                    }
                }
            }

            phase.copy(items = sanitizedItems)
        }
    }

    private fun generatePhaseExpansionBullets(phaseId: String, phaseName: String, trade: String): List<ScopeTaskItem> {
        val p = phaseId.lowercase()
        val list = mutableListOf<ScopeTaskItem>()

        when {
            p.contains("site") || p.contains("prep") -> {
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Install floor protection runners along access pathways", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Erect zippered dust containment barriers across room doorways", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Move furniture and clear work area of all obstructions", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "High-vacuum substrate and inspect workspace prior to construction", trade = trade, qty = 1.0, unit = "lot"))
            }
            p.contains("demo") -> {
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Score sealants and remove existing trim, baseboards, and transitional fixtures", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Pull exposed fasteners and label salvaged materials for reinstallation", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Tear out deteriorated surface materials down to structural substrate", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Scrape, vacuum, and clean substrate surface free of debris", trade = trade, qty = 1.0, unit = "lot"))
            }
            p.contains("floor") -> {
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Inspect subfloor, fill low spots with floor patch compound, and sand high joints smooth", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Roll out and lay acoustic vapor barrier underlayment with taped seams", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Undercut door casings and jambs with multi-tool for flush slide-under", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Lay main flooring courses maintaining perimeter expansion gaps", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Engage end joints with tapping block and dead-blow mallet for tight seams", trade = trade, qty = 1.0, unit = "lot"))
            }
            p.contains("finish") || p.contains("carpentry") || p.contains("trim") -> {
                list.add(ScopeTaskItem(phaseId = phaseId, description = "De-gloss, sand, prep, and apply enamel finish coat to trim moldings", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Measure, miter, and fit baseboard corners flush and tight", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Fasten trim with 18-gauge finish brad nails driven into wall studs", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Fill nail holes with wood putty and caulk top seam with acrylic painter's caulk", trade = trade, qty = 1.0, unit = "lot"))
            }
            p.contains("drywall") -> {
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Measure, cut, and hang drywall panels tight against studs and ceiling joists", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Fasten panels using coarse-thread drywall screws set slightly dimpled", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Embed paper joint tape in initial coat of all-purpose joint compound", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Apply feather-edge skim coats and detail sand smooth between dry passes", trade = trade, qty = 1.0, unit = "lot"))
            }
            p.contains("paint") -> {
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Mask off unpainted surfaces with painter's tape and protective plastic sheeting", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Spot-prime bare wood, patches, and porous drywall compounds", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Cut in edges with angled sash brush and roll 2 full finish coats", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Remove masking tape before paint cures and inspect for crisp lines", trade = trade, qty = 1.0, unit = "lot"))
            }
            p.contains("clean") -> {
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Remove containment barriers, floor protection runners, and masking tape", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "High-vacuum all surfaces, floors, baseboards, and window sills", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Detail mop and wipe down work area surfaces", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Bundle off-cuts, haul away project waste, and perform client walkthrough", trade = trade, qty = 1.0, unit = "lot"))
            }
            else -> {
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Inspect work area, establish layout lines, and verify material specs", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Prepare substrate and align structural components plumb and level", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Execute core installation and secure all mechanical fasteners per code", trade = trade, qty = 1.0, unit = "lot"))
                list.add(ScopeTaskItem(phaseId = phaseId, description = "Detail seal seams, perform quality control check, and clean job site", trade = trade, qty = 1.0, unit = "lot"))
            }
        }
        return list
    }
}
