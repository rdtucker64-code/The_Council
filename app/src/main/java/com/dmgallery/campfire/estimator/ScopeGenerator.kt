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
        Phases.FRAMING to listOf("frame", "framing", "stud", "studs", "partition", "header", "joist", "rafter", "beam", "sill", "post", "sheathing", "sheath"),
        Phases.DRYWALL to listOf("drywall", "sheetrock", "sheet rock", "mud", "tape", "patch wall", "greenboard", "backer board", "plaster"),
        Phases.PAINT to listOf("paint", "repaint", "prime", "primer", "stain", "finish wall", "painting"),
        Phases.PLUMBING to listOf("plumb", "plumbing", "pipe", "drain", "faucet", "sink", "toilet", "shower", "tub", "valve", "pex", "pvc", "water line", "fixture"),
        Phases.ELECTRICAL to listOf("outlet", "outlets", "switch", "switches", "light fixture", "lighting", "romex", "breaker", "panel", "electrical", "electric", "receptacle", "circuit", "wiring", "rewire"),
        Phases.FLOORING to listOf("flooring", "tile", "lvp", "vinyl plank", "vinyl floor", "vinyl flooring", "sheet vinyl", "plank", "hardwood", "carpet", "laminate"),
        Phases.ROOFING to listOf("roof", "roofing", "shingle", "shingles", "flashing", "underlayment", "fascia", "soffit", "gutter"),
        Phases.SIDING to listOf("siding", "clapboard", "vinyl siding", "hardie", "housewrap", "tyvek"),
        Phases.WINDOWS_DOORS to listOf("window", "door", "entry door", "slider", "casing", "jamb"),
        Phases.FINISH_CARPENTRY to listOf("baseboard", "baseboards", "molding", "moulding", "crown", "trim", "wainscoting"),
        Phases.DEMO to listOf("demo", "demolish", "tear out", "remove", "gut", "strip", "replacement", "replace"),
        Phases.FOUNDATION to listOf("foundation", "deck block", "deck blocks", "pier block", "pier", "footing", "footings", "slab", "piers", "sonotube", "grading", "grade"),
        Phases.SITEPREP to listOf("site prep", "protection", "plastic", "containment", "runner", "drop cloth", "drop cloths", "tarp", "tarps", "protect"),
        Phases.CLEANUP to listOf("cleanup", "dumpster", "haul", "clean up", "sweep", "disposal")
    )

    fun findExplicitTrades(text: String): Set<String> {
        val lower = text.lowercase()
        val found = mutableSetOf<String>()
        EXPLICIT_TRADE_KEYWORDS.forEach { (trade, keywords) ->
            val matched = keywords.any { kw ->
                val wordRe = Regex("""\b${Regex.escape(kw)}\b""")
                if (!wordRe.containsMatchIn(lower)) return@any false
                // Ignore explicitly negated trade mentions like "no paint" / "without electrical"
                val negatedRe = Regex("""\b(?:no|without|exclude|excluding|skip)\s+(?:\w+\s+)?${Regex.escape(kw)}\b""")
                if (negatedRe.containsMatchIn(lower)) return@any false
                true
            }
            if (matched) {
                found += trade
            }
        }
        return found
    }

    /**
     * Deterministic gatekeeper filter: on single-trade jobs (framing-only, siding-only, roofing,
     * painting, flooring, trim-only, decks, fencing), unrelated trades (electrical, plumbing, HVAC,
     * drywall, etc.) must NEVER be asked as gatekeeper or clarify questions.
     * Allowed only on multi-trade builds/remodels (2+ core trades or whole-room remodel context).
     */
    fun isTradePlausibleGatekeeper(
        brief: String,
        explicit: Set<String>,
        candidateTrade: String
    ): Boolean {
        val bLower = brief.lowercase()
        val explicitCoreTrades = explicit - setOf(Phases.DEMO, Phases.SITEPREP, Phases.CLEANUP)
        val multiTradeRemodelKeywords = listOf(
            "basement", "kitchen", "bathroom", "bath ", "remodel", "renovat",
            "addition", "gut", "adu", "in-law", "in law", "suite"
        )
        val isMultiTradeContext = explicitCoreTrades.size >= 2 ||
            multiTradeRemodelKeywords.any { bLower.contains(it) }

        val unrelatedTrades = setOf(
            Phases.ELECTRICAL, Phases.PLUMBING, Phases.HVAC,
            Phases.DRYWALL, Phases.FLOORING, Phases.ROOFING, Phases.SIDING, Phases.PAINT
        )
        if (candidateTrade in unrelatedTrades && !isMultiTradeContext) {
            return false
        }
        return true
    }

    fun findExplicitDuration(text: String): Double? {
        val lower = text.lowercase()

        // 1. "half day", "half-day", "half a day", "0.5 days"
        if (Regex("""\bhalf(?:[- ]a)?[- ]day\b""").containsMatchIn(lower)) {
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

    /**
     * Extracts a square-footage measurement tied specifically to one trade's keywords
     * (e.g. "10 sqft of drywall" or "paint 120 sq ft"). Only falls back to a bare,
     * untagged sqft number in the brief when [allowBareFallback] is true (at most one
     * area-bearing trade in scope), so drywall's area never leaks into paint or vice versa.
     */
    internal fun extractTradeSqft(
        lowerBrief: String,
        tradeKeywords: List<String>,
        allowBareFallback: Boolean,
        bareSqft: Double?
    ): Double? {
        val kwAlt = tradeKeywords.joinToString("|") { Regex.escape(it) }
        val numUnit = """(\d+(?:\.\d+)?)\s*(?:sq\s*ft|sqft|sf|square\s*feet)"""
        // Pattern A: "10 sqft of drywall", "120 sq ft interior paint"
        val afterRegex = Regex("""$numUnit\s+(?:of\s+)?(?:[\w-]+\s+){0,2}(?:$kwAlt)\b""", RegexOption.IGNORE_CASE)
        afterRegex.find(lowerBrief)?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it > 0.0 }?.let { return it }
        // Pattern B: "drywall patch 10 sqft", "repaint wall 120 sqft"
        val beforeRegex = Regex("""\b(?:$kwAlt)\w*\s+(?:[\w-]+\s+){0,3}$numUnit""", RegexOption.IGNORE_CASE)
        beforeRegex.find(lowerBrief)?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it > 0.0 }?.let { return it }
        return if (allowBareFallback) bareSqft else null
    }

    fun hasCureOrMultiPhaseComplexity(phases: List<WorkflowPhase>, brief: String = ""): Boolean {
        val activePhases = phases.filter { it.isIncluded && it.items.any { t -> t.isIncluded } }
        val coreCount = activePhases.count { p ->
            val id = p.id.lowercase()
            !id.contains("site_prep") && !id.contains("demo") && !id.contains("clean")
        }
        return coreCount >= 3
    }

    fun computeBaselineDays(phases: List<WorkflowPhase>, brief: String = ""): Double {
        val activePhases = phases.filter { it.isIncluded && it.items.any { t -> t.isIncluded } }
        val totalTaskHours = activePhases.sumOf { phase ->
            phase.items.filter { it.isIncluded }.sumOf { item ->
                ScopeCostCalculator.estimateLaborHours(item, phase.id)
            }
        }
        val corePhases = activePhases.count { p ->
            val id = p.id.lowercase()
            !id.contains("site_prep") && !id.contains("demo") && !id.contains("clean")
        }
        val combined = (brief + " " + activePhases.joinToString(" ") { it.name }).lowercase()
        // Account for solo-crew mobilization/phase transitions + drying/cure time on finish work
        val transitionDays = if (corePhases >= 2) (corePhases - 1) * 0.35 else 0.0
        val cureDays = (if (combined.contains("drywall") || combined.contains("sheetrock")) 1.0 else 0.0) +
            (if (combined.contains("paint") || combined.contains("prime")) 0.5 else 0.0) +
            (if (combined.contains("tile") || combined.contains("grout")) 0.5 else 0.0)

        val rawDays = (if (totalTaskHours > 0.0) totalTaskHours / 8.0 else 1.0) + transitionDays + cureDays
        return when {
            rawDays <= 0.6 -> 0.5
            rawDays <= 1.3 -> 1.0
            else -> Math.ceil(rawDays).coerceAtLeast(1.0)
        }
    }

    fun makeDurationQuestion(baselineDays: Double = 2.0, neutralNoRecommendation: Boolean = false): Question {
        val base = Math.max(0.5, Money.round(baselineDays))
        val options = mutableListOf<QuestionOption>()
        val rec = !neutralNoRecommendation

        when {
            base <= 0.5 -> {
                options.add(QuestionOption("dur_half_day", "Half day (4 single-man hours)", numeric = 0.5, isRecommended = rec))
                options.add(QuestionOption("dur_1d", "1 day (8 single-man hours)", numeric = 1.0))
                options.add(QuestionOption("dur_2d", "2 days (16 single-man hours)", numeric = 2.0))
            }
            base <= 1.0 -> {
                options.add(QuestionOption("dur_half_day", "Half day (4 single-man hours)", numeric = 0.5))
                options.add(QuestionOption("dur_1d", "1 day (8 single-man hours)", numeric = 1.0, isRecommended = rec))
                options.add(QuestionOption("dur_2d", "2 days (16 single-man hours)", numeric = 2.0))
                options.add(QuestionOption("dur_3d", "3 days (24 single-man hours)", numeric = 3.0))
            }
            base <= 2.0 -> {
                options.add(QuestionOption("dur_1d", "1 day (8 single-man hours)", numeric = 1.0))
                options.add(QuestionOption("dur_2d", "2 days (16 single-man hours)", numeric = 2.0, isRecommended = rec))
                options.add(QuestionOption("dur_3d", "3 days (24 single-man hours)", numeric = 3.0))
                options.add(QuestionOption("dur_4d", "4 days (32 single-man hours)", numeric = 4.0))
            }
            base <= 3.0 -> {
                options.add(QuestionOption("dur_2d", "2 days (16 single-man hours)", numeric = 2.0))
                options.add(QuestionOption("dur_3d", "3 days (24 single-man hours)", numeric = 3.0, isRecommended = rec))
                options.add(QuestionOption("dur_4d", "4 days (32 single-man hours)", numeric = 4.0))
                options.add(QuestionOption("dur_5d", "5 days / 1 week (40 single-man hours)", numeric = 5.0))
            }
            base <= 6.0 -> {
                val bInt = base.toInt()
                val fastTrack = Math.max(1, bInt - 1)
                val buffer = bInt + 1
                val extended = bInt + 2
                options.add(QuestionOption("dur_${fastTrack}d", "$fastTrack ${if (fastTrack == 1) "day" else "days"} (${fastTrack * 8} single-man hours)", numeric = fastTrack.toDouble()))
                options.add(QuestionOption("dur_${bInt}d", "$bInt days (${bInt * 8} single-man hours)", numeric = bInt.toDouble(), isRecommended = rec))
                options.add(QuestionOption("dur_${buffer}d", "$buffer days (${buffer * 8} single-man hours)", numeric = buffer.toDouble()))
                options.add(QuestionOption("dur_${extended}d", "$extended days (${extended * 8} single-man hours)", numeric = extended.toDouble()))
            }
            else -> {
                val bInt = base.toInt()
                val fastTrack = Math.max(2, bInt - 2)
                val buffer = bInt + 2
                val extended = bInt + 5
                val weeksStr = if (bInt % 5 == 0) "${bInt / 5} weeks" else "~${Math.round(bInt / 5.0)} weeks"
                options.add(QuestionOption("dur_${fastTrack}d", "$fastTrack days (${fastTrack * 8} single-man hours)", numeric = fastTrack.toDouble()))
                options.add(QuestionOption("dur_${bInt}d", "$bInt days / $weeksStr (${bInt * 8} single-man hours)", numeric = bInt.toDouble(), isRecommended = rec))
                options.add(QuestionOption("dur_${buffer}d", "$buffer days (${buffer * 8} single-man hours)", numeric = buffer.toDouble()))
                options.add(QuestionOption("dur_${extended}d", "$extended days (${extended * 8} single-man hours)", numeric = extended.toDouble()))
            }
        }

        return Question(
            id = "q_duration",
            prompt = "How long do you expect this project to take to complete, including drying/cure and setup time?",
            help = "Your picked duration sets single-man crew labour hours (8 hours per day).",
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
                QuestionOption("permit_no", "No permit needed", implies = listOf("flag:permit=off", "flag:permit_off=on")),
                QuestionOption("permit_unknown", "Not sure — decide later (no fee added yet)", implies = listOf("flag:permit_unknown=on"))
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

    suspend fun generateProjectName(session: LlmSession?, brief: String): String {
        if (session != null && brief.isNotBlank()) {
            try {
                val res = session.generate(
                    system = "Generate a concise 3-5 word professional title for this construction/remodeling project. Output ONLY the title text, nothing else.",
                    user = brief.take(400),
                    maxTokens = 20,
                    temperature = 0.2,
                    thinking = false
                )
                val clean = res.lines().firstOrNull { it.isNotBlank() }?.trim() ?: ""
                if (clean.isNotBlank() && clean.length in 3..80) {
                    return clean
                }
            } catch (_: Throwable) {}
        }
        return fallbackProjectName(brief)
    }

    fun fallbackProjectName(brief: String): String {
        val clean = brief.trim().lines().firstOrNull { it.isNotBlank() } ?: ""
        val words = clean.split(Regex("""\s+""")).filter { it.isNotBlank() }
        if (words.isEmpty()) return "New Project"
        return words.take(5).joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
    }

    /**
     * Generates a complete ScopeWorkflow.
     *
     * When [allowDeterministicFallback] is false (the default for the live app), an active LLM
     * [session] is required and failures propagate as exceptions rather than silently substituting
     * hardcoded scenario templates.
     */
    suspend fun generate(
        projectId: String = UUID.randomUUID().toString(),
        projectName: String,
        brief: String,
        takeoff: Map<String, Double> = emptyMap(),
        photoPaths: List<String> = emptyList(),
        session: LlmSession? = null,
        answerEffects: AnswerEffects = AnswerEffects(),
        allowDeterministicFallback: Boolean = true,
        useVision: Boolean = true
    ): ScopeWorkflow {
        val mergedTakeoff = takeoff.toMutableMap().apply {
            putAll(answerEffects.takeoff)
        }
        val inputs = TakeoffInputs(mergedTakeoff).withWorkContext(brief)

        if (!allowDeterministicFallback) {
            val activeSession = session
                ?: throw IllegalStateException("No AI model is loaded. Load a model in Model Manager first.")
            if (brief.isBlank()) {
                throw IllegalArgumentException("Project description cannot be empty.")
            }
            val modelWorkflow = generateWithModel(projectId, projectName, brief, inputs, mergedTakeoff, photoPaths, useVision, activeSession, answerEffects)
            if (modelWorkflow == null || modelWorkflow.phases.isEmpty() || modelWorkflow.totalTaskCount == 0) {
                throw IllegalStateException("The AI model did not return a valid Scope of Work. Please retry or add more job details.")
            }
            return ScopeGapAnalyzer.apply(modelWorkflow, brief, answerEffects)
        }

        // If an LLM session is available, attempt model-based generation
        if (session != null && brief.isNotBlank()) {
            try {
                val modelWorkflow = generateWithModel(projectId, projectName, brief, inputs, mergedTakeoff, photoPaths, useVision, session, answerEffects)
                if (modelWorkflow != null && modelWorkflow.phases.isNotEmpty() && modelWorkflow.totalTaskCount > 0) {
                    return ScopeGapAnalyzer.apply(modelWorkflow, brief, answerEffects)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Model scope generation failed, falling back to deterministic: ${t.message}")
            }
        }

        // Deterministic domain-rich generator (used only when allowDeterministicFallback = true)
        val deterministic = generateDeterministic(projectId, projectName, brief, inputs, answerEffects)
        val detGaps = buildDeterministicGaps(brief, deterministic.phases, inputs, answerEffects)
        val mergedDet = deterministic.copy(gaps = mergeClarifyingGaps(detGaps, deterministic.gaps))
        return ScopeGapAnalyzer.apply(mergedDet, brief, answerEffects)
    }

    // ─── LLM-Assisted Generation ─────────────────────────────────────────────

    private suspend fun generateWithModel(
        projectId: String,
        projectName: String,
        brief: String,
        inputs: TakeoffInputs,
        takeoff: Map<String, Double>,
        photoPaths: List<String> = emptyList(),
        useVision: Boolean = true,
        session: LlmSession,
        answerEffects: AnswerEffects = AnswerEffects()
    ): ScopeWorkflow? {
        val explicitTrades = findExplicitTrades(brief)
        val excludedTrades = answerEffects.excludePhases
        val primaryPhoto = if (useVision) photoPaths.firstOrNull { it.isNotBlank() } else null

        val systemPrompt = """
            You are a master general contractor, builder, craftsman, and senior project estimator.
            Generate a comprehensive, chronological Scope of Work (SOW) composed of sequential execution phases and bulletized, actionable tasks.
            You handle any project trade or discipline: residential remodeling, framing, roofing, siding, flooring, drywall, painting, electrical, plumbing, HVAC, log cabin repair, fine woodworking (e.g. custom furniture, chessboards), automotive repair, site work, dump runs & hauling.

            STRICT TRADE RELEVANCE & SCOPE DETAIL RULES:
            1. Propose job-specific phases in realistic, chronological order of operations (e.g. Site Prep & Protection -> Core Trade Work -> Finishes -> Cleanup).
            2. Always include required physical prerequisite phases when relevant. Do NOT assume unrelated trades (like electrical, plumbing, HVAC, roofing, or drywall) are in scope!
            3. If an unrelated trade is NOT mentioned in the description, you MUST NOT output phases or tasks for it directly.
            4. GATEKEEPER RULE: For single-trade jobs (such as siding, roofing, painting, flooring, fencing, decks, or framing-only), NEVER emit GATEKEEPER or CLARIFY questions about unrelated trades like electrical, plumbing, HVAC, or drywall. Only emit GATEKEEPER on multi-trade interior remodels (e.g., full kitchen, bathroom, or basement renovations) where an unmentioned trade is genuinely ambiguous:
               GATEKEEPER: <trade_id> | <Explanation>
            5. TASK DETAIL: Provide actionable craftsmanship work tasks required to execute that phase completely and safely. Describe operational procedures, surface prep, installation techniques, fastening, and cleanup steps. Avoid redundant filler tasks.
            6. Include specific measurements and trade info on each bullet:
               - Task description [Trade: <trade>] [Qty: <number|unknown>] [Unit: <unit>]
               Supported units: sqft, lf, ea, lot, hrs, sheet, roll, bag, gal.
               NEVER invent or guess a measurement (sq ft, linear ft, count) that was not supplied in the brief, takeoff, or photo — write [Qty: unknown] instead.
            7. NO ITEMIZED MATERIALS OR PRICES IN SCOPE TASKS: Do NOT output dollar costs, prices, or itemized material counts/carton listings in scope tasks! Tasks must strictly describe craftsmanship actions, operational procedures, surface prep, installation techniques, fastening, and cleanup steps.
            8. Respect all client-stated requirements, owner-supplied materials, and exclusions.
            9. NEVER ask about paint sheen (flat, eggshell, satin, semi-gloss), paint color, stain color, plank color, or brand preferences unless it fundamentally changes the installation method or unit price.

            OUTPUT FORMAT (follow this exact plain-text structure, no markdown bold or headings):
            PHASE: <semantic_phase_id> | <Phase Title>
            (Use short descriptive lowercase snake_case phase_ids like site_prep, siding, exterior_trim, cleanup — NEVER use numbers like 1, 2, 3 as phase_id.)
            - Specific task description [Trade: <trade>] [Qty: <num|unknown>] [Unit: <unit>]
            - Another task description [Trade: <trade>] [Qty: <num|unknown>] [Unit: <unit>]

            CLARIFYING QUESTIONS (ONLY IF UNRESOLVED GAPS EXIST):
            If essential measurements, specs, or key decisions needed to price THIS specific job are missing from the brief (e.g., siding material type, number of stories / wall height, wall linear footage/height, stud spacing, sheathing type/thickness, timeline/duration, or client procurement), generate dynamic, job-appropriate questions at the end:
            CLARIFY: <id> | <Prompt question for user> | <Help explanation> | <Option 1>, <Option 2>, <Option 3> | <measurement or choice>
            GATEKEEPER: <trade_id> | <Reason why trade might be needed>

            CRITICAL QUESTION RULES:
            - Ask ONLY questions that are directly relevant to the job being prompted. Never ask about unrelated trades or finishes (e.g. never ask about electrical, plumbing, flooring, underlayment, tile, or paint on an exterior siding or wall framing job).
            - Never output literal placeholder text like "<Option 1>" or "<Prompt question for user>". Provide real, project-specific questions and options only, or output NO clarify lines if all facts are known.
        """.trimIndent()

        val intake = BriefIntakeEngine.extract(
            brief = brief,
            manualTakeoff = takeoff,
            session = session,
            photoPaths = photoPaths,
            useVision = useVision
        )
        val mergedTakeoffWithIntake = takeoff.toMutableMap().apply {
            intake.toTakeoffMap().forEach { (k, v) -> if (k !in this) put(k, v) }
        }
        val effectiveInputs = TakeoffInputs(mergedTakeoffWithIntake).withWorkContext(brief)

        val userPrompt = buildString {
            appendLine("PROJECT NAME: $projectName")
            appendLine("BRIEF: $brief")
            if (intake.facts.isNotEmpty()) {
                appendLine("STRUCTURED FACTS ALREADY KNOWN (DO NOT RE-ASK):")
                intake.facts.forEach { f ->
                    val u = if (f.unit.isNotBlank()) " ${f.unit}" else ""
                    appendLine("  - ${f.key} = ${f.value}$u (${f.source})")
                }
            }
            if (intake.exclusions.isNotEmpty()) {
                appendLine("EXPLICIT EXCLUSIONS (DO NOT INCLUDE):")
                intake.exclusions.forEach { ex -> appendLine("  - $ex") }
            }
            if (primaryPhoto != null) {
                val extraNote = if (photoPaths.size > 1) " (${photoPaths.size} photos attached; primary photo sent for visual inspection)" else ""
                appendLine("SITE PHOTO ATTACHED: Inspect the attached job-site photo for existing conditions, substrates, access/staging needs, and scope details.$extraNote")
            }
            if (excludedTrades.isNotEmpty()) {
                appendLine("EXCLUDED TRADES (DO NOT INCLUDE UNDER ANY CIRCUMSTANCES): ${excludedTrades.joinToString(", ") { Phases.display(it) }}")
            }
            if (mergedTakeoffWithIntake.isNotEmpty()) {
                appendLine("MEASUREMENTS / TAKEOFF:")
                mergedTakeoffWithIntake.forEach { (k, v) -> appendLine("  $k = $v") }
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
            imagePath = primaryPhoto,
            thinking = false
        )

        val parsed = parseModelOutput(projectId, projectName, brief, raw, mergedTakeoffWithIntake, answerEffects) ?: return null
        val normalizedPhases = ensureMinimumScopeDetail(parsed.phases)
        val deterministicGaps = buildDeterministicGaps(brief, normalizedPhases, effectiveInputs, answerEffects)
        val combinedModelGaps = intake.questions + parsed.gaps
        val mergedGaps = QuestionHygiene.deduplicateAndFilter(
            questions = mergeClarifyingGaps(deterministicGaps, combinedModelGaps),
            facts = intake.facts,
            brief = brief,
            answerEffects = answerEffects
        )

        return parsed.copy(
            gaps = mergedGaps,
            phases = normalizedPhases
        )
    }

    /**
     * Merges deterministic floor questions (duration, missing measurements, permits, supplier)
     * with model-generated job-specific questions without duplicating the same topic.
     */
    private fun mergeClarifyingGaps(
        deterministic: List<Question>,
        fromModel: List<Question>
    ): List<Question> {
        val result = mutableListOf<Question>()
        val seenIds = mutableSetOf<String>()
        val seenTargetKeys = mutableSetOf<String>()
        val detById = deterministic.associateBy { it.id }

        // Model-phrased questions first (preserving canonical targetKey from deterministic when IDs match)
        for (q in fromModel) {
            if (q.id in seenIds) continue
            val detMatch = detById[q.id]
            val merged = if (detMatch != null && detMatch.targetKey != null && q.targetKey != detMatch.targetKey) {
                q.copy(targetKey = detMatch.targetKey)
            } else {
                q
            }
            seenIds.add(merged.id)
            merged.targetKey?.let { seenTargetKeys.add(it) }
            result.add(merged)
        }

        // Deterministic floor safety net for anything the model omitted
        val modelHasDuration = result.any {
            it.id == "q_duration" || it.targetKey == TakeoffKeys.DURATION_DAYS ||
                it.prompt.lowercase().let { p -> p.contains("how long") || p.contains("how many days") }
        }
        val modelHasPermit = result.any {
            it.id == "q_permit" || it.prompt.contains("permit", ignoreCase = true)
        }

        for (q in deterministic) {
            if (q.id in seenIds) continue
            if (q.targetKey != null && q.targetKey in seenTargetKeys) continue
            if (q.id == "q_duration" && modelHasDuration) continue
            if (q.id == "q_permit" && modelHasPermit) continue
            seenIds.add(q.id)
            q.targetKey?.let { seenTargetKeys.add(it) }
            result.add(q)
        }
        return result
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

        fun slugifyPhaseName(name: String): String {
            return name.lowercase()
                .replace(Regex("""[^a-z0-9]+"""), "_")
                .trim('_')
        }

        fun normalizePhaseId(rawId: String, phaseName: String): String {
            val cleaned = rawId.trim().lowercase().replace(Regex("""[\s-]+"""), "_").trim('_')
            val isNumericOrGeneric = cleaned.isBlank() ||
                Regex("""^(?:(?:phase|step|stage|section)[_-]?)?\d+$""").matches(cleaned)
            if (!isNumericOrGeneric) return cleaned

            val n = phaseName.lowercase()
            return when {
                n.contains("clean") || n.contains("debris") || n.contains("disposal") || n.contains("haul") || n.contains("walkthrough") -> Phases.CLEANUP
                n.contains("site prep") || n.contains("site_prep") || n.contains("protection") || n.contains("mobiliz") || n.contains("staging") || n.contains("prep") -> Phases.SITEPREP
                n.contains("demo") || n.contains("tear out") || n.contains("tear-out") || n.contains("removal") -> Phases.DEMO
                n.contains("siding") || n.contains("cladding") || n.contains("clapboard") || n.contains("hardie") || n.contains("housewrap") || n.contains("weather barrier") -> Phases.SIDING
                n.contains("roof") || n.contains("shingle") -> Phases.ROOFING
                n.contains("foundation") || n.contains("footing") || n.contains("pier") || n.contains("slab") || n.contains("concrete") -> Phases.FOUNDATION
                n.contains("fram") || n.contains("sheathing") || n.contains("structural") -> Phases.FRAMING
                n.contains("window") || n.contains("door") -> Phases.WINDOWS_DOORS
                n.contains("electr") -> Phases.ELECTRICAL
                n.contains("plumb") -> Phases.PLUMBING
                n.contains("hvac") || n.contains("duct") -> Phases.HVAC
                n.contains("insul") -> Phases.INSULATION
                n.contains("drywall") || n.contains("sheetrock") -> Phases.DRYWALL
                n.contains("floor") || n.contains("tile") || n.contains("lvp") || n.contains("hardwood") -> Phases.FLOORING
                n.contains("paint") || n.contains("stain") || n.contains("prime") -> Phases.PAINT
                n.contains("fixture") -> Phases.FIXTURES
                n.contains("fascia") || n.contains("soffit") || n.contains("exterior trim") || n.contains("corner trim") || n.contains("j-channel") || n.contains("j channel") -> "exterior_trim"
                n.contains("finish carpentry") || n.contains("baseboard") || n.contains("molding") || n.contains("casing") || n.contains("trim") -> {
                    val bLower = brief.lowercase()
                    if (bLower.contains("siding") || bLower.contains("exterior")) "exterior_trim" else Phases.FINISH_CARPENTRY
                }
                else -> slugifyPhaseName(phaseName).ifBlank { cleaned.ifBlank { "general" } }
            }
        }

        val addOrMergePhase = { id: String, name: String, items: List<ScopeTaskItem> ->
            val displayName = Phases.display(id, name)
            val existing = phases.firstOrNull { it.id == id }
            if (existing != null) {
                // If same name or generic display name, merge items into existing phase
                if (existing.name.equals(displayName, ignoreCase = true) || displayName == Phases.display(id)) {
                    val idx = phases.indexOf(existing)
                    phases[idx] = existing.copy(items = existing.items + items)
                } else {
                    // Distinct sub-phase name: prefer semantic slug of name over opaque "_2"
                    val nameSlug = slugifyPhaseName(displayName)
                    var uniqueId = if (nameSlug.isNotBlank() && phases.none { it.id == nameSlug }) nameSlug else "${id}_2"
                    var c = 2
                    while (phases.any { it.id == uniqueId }) {
                        c++
                        uniqueId = "${nameSlug.ifBlank { id }}_$c"
                    }
                    phases.add(
                        WorkflowPhase(
                            id = uniqueId,
                            name = displayName,
                            order = phaseOrder++,
                            items = items
                        )
                    )
                }
            } else {
                phases.add(
                    WorkflowPhase(
                        id = id,
                        name = displayName,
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
            val tagLine = line.replace(Regex("""^[#*_`\s]+"""), "").replace(Regex("""[*_`]+$"""), "").trim()

            // Gatekeeper tag emitted by model
            if (tagLine.startsWith("GATEKEEPER:", ignoreCase = true)) {
                val tradeRaw = tagLine.substringAfter(":", "").substringBefore("|").trim().lowercase().replace(" ", "_")
                val trade = when {
                    tradeRaw.contains("elec") -> Phases.ELECTRICAL
                    tradeRaw.contains("plumb") -> Phases.PLUMBING
                    tradeRaw.contains("roof") -> Phases.ROOFING
                    tradeRaw.contains("sid") -> Phases.SIDING
                    tradeRaw.contains("hvac") -> Phases.HVAC
                    else -> tradeRaw
                }
                if (trade !in excludedTrades && trade !in activeAllowedTrades && isTradePlausibleGatekeeper(brief, explicitTrades, trade)) {
                    if (gaps.none { it.id == "gatekeeper_$trade" }) {
                        gaps.add(makeGatekeeperQuestion(trade))
                    }
                }
            } else if (tagLine.startsWith("CLARIFY:", ignoreCase = true) || tagLine.startsWith("GAP:", ignoreCase = true)) {
                val payload = tagLine.substringAfter(":", "")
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
                            if (isTradePlausibleGatekeeper(brief, explicitTrades, tradeInPrompt)) {
                                // Gatekeep instead of detailed question
                                if (gaps.none { it.id == "gatekeeper_$tradeInPrompt" }) {
                                    gaps.add(makeGatekeeperQuestion(tradeInPrompt))
                                }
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

                    val optTokens = optRaw.split(Regex(""",(?!\d{3}\b)"""))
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

                    val canonicalTargetKey = resolveCanonicalTargetKey(qId, prompt, isMeasurement)
                    gaps.add(
                        Question(
                            id = qId,
                            prompt = prompt,
                            help = help,
                            kind = if (isMeasurement) QuestionKind.MEASUREMENT else QuestionKind.CHOICE,
                            targetKey = canonicalTargetKey,
                            options = options,
                            emoji = if (isMeasurement) "📐" else "❓"
                        )
                    )
                }
            } else if (tagLine.startsWith("PHASE:", ignoreCase = true)) {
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

                val header = tagLine.substringAfter(":", "").trim()
                if (header.contains("|")) {
                    val rawId = header.substringBefore("|").trim()
                    val rawName = header.substringAfter("|").trim()
                    currentPhaseId = normalizePhaseId(rawId, rawName)
                    currentPhaseName = rawName.ifBlank { Phases.display(currentPhaseId!!) }
                } else {
                    currentPhaseId = normalizePhaseId(header, header)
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

    fun resolveCanonicalTargetKey(qId: String, prompt: String, isMeasurement: Boolean): String? {
        val combined = "$qId $prompt".lowercase()
        return when {
            combined.contains("duration") || combined.contains("how many days") || combined.contains("how long") -> TakeoffKeys.DURATION_DAYS
            combined.contains("contingency") -> TakeoffKeys.CONTINGENCY_PCT
            combined.contains("floor") && (isMeasurement || combined.contains("sq ft") || combined.contains("sqft")) -> TakeoffKeys.FLOOR_SQFT
            (combined.contains("drywall") || combined.contains("sheetrock") || combined.contains("backer")) && isMeasurement -> TakeoffKeys.DRYWALL_SQFT
            combined.contains("paint") && isMeasurement -> TakeoffKeys.PAINT_SQFT
            combined.contains("siding") && isMeasurement -> TakeoffKeys.SIDING_SQFT
            combined.contains("roof") && isMeasurement -> TakeoffKeys.ROOF_SQFT
            (combined.contains("wall") || combined.contains("linear")) && (combined.contains("lf") || combined.contains("linear")) -> TakeoffKeys.WALL_LINEAR_FT
            isMeasurement -> TakeoffKeys.PROJECT_SQFT
            else -> null
        }
    }

    private fun parseBulletLine(content: String, phaseId: String): ScopeTaskItem {
        var desc = content
        var trade = phaseId
        var qty = 0.0
        var qtyKnown = false
        var qtySource = QtySource.UNKNOWN
        var unit = "lot"
        var notes = ""

        val tradeMatch = Regex("""\[Trade:\s*([^\]]+)\]""", RegexOption.IGNORE_CASE).find(desc)
        if (tradeMatch != null) {
            trade = tradeMatch.groupValues[1].trim().lowercase()
            desc = desc.replace(tradeMatch.value, "").trim()
        }

        val qtyMatch = Regex("""\[Qty:\s*([^\]]+)\]""", RegexOption.IGNORE_CASE).find(desc)
        if (qtyMatch != null) {
            val rawQty = qtyMatch.groupValues[1].trim().lowercase()
            val parsedNum = rawQty.toDoubleOrNull()
            if (parsedNum != null && parsedNum > 0.0) {
                qty = parsedNum
                qtyKnown = true
                qtySource = QtySource.MEASURED
            } else {
                qty = 0.0
                qtyKnown = false
                qtySource = QtySource.UNKNOWN
            }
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

        val rawItem = ScopeTaskItem(
            id = UUID.randomUUID().toString(),
            phaseId = phaseId,
            description = desc,
            trade = trade,
            qty = qty,
            unit = unit,
            notes = notes,
            isIncluded = true,
            qtyKnown = qtyKnown,
            qtySource = qtySource
        )
        return if (!rawItem.qtyKnown && !ScopeCostCalculator.taskNeedsDimension(rawItem, phaseId)) {
            rawItem.copy(
                qty = if (rawItem.qty > 0.0) rawItem.qty else 1.0,
                qtyKnown = true,
                qtySource = QtySource.DEFAULT
            )
        } else {
            rawItem
        }
    }

    // ─── Deterministic Universal Generator ───────────────────────────────────

    /** True when the brief describes work on an existing deck (redeck, partial reframe, jack/raise, replace decking/railings). */
    fun isExistingDeckOrRedeck(brief: String): Boolean {
        val b = brief.lowercase()
        val mentionsDeck = b.contains("deck") || b.contains("redeck") || b.contains("re-deck")
        if (!mentionsDeck) return false
        val existingSignals = listOf(
            "existing", "redeck", "re-deck", "partial reframe", "reframe",
            "raise", "jack", "tear off", "old trex", "old decking",
            "replace decking", "replace with", "under deck framing", "existing framing"
        )
        return existingSignals.any { b.contains(it) }
    }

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
        val dimMatch = Regex("""(\d+(?:\.\d+)?)\s*(?:ft|'|feet)?\s*(?:x|by)\s*(\d+(?:\.\d+)?)\s*(?:ft|'|feet)?""", RegexOption.IGNORE_CASE).find(lowerBrief)
        val dimArea = dimMatch?.let { m ->
            val a = m.groupValues[1].toDoubleOrNull()
            val b = m.groupValues[2].toDoubleOrNull()
            if (a != null && b != null && a > 0.0 && b > 0.0) a * b else null
        }
        val projectSqft = answerEffects.takeoff[TakeoffKeys.PROJECT_SQFT]
            ?: inputs.v(TakeoffKeys.PROJECT_SQFT).takeIf { it > 0.0 }
            ?: (inputs.v(TakeoffKeys.ROOM_LENGTH_FT).takeIf { it > 0.0 }?.let { l ->
                inputs.v(TakeoffKeys.ROOM_WIDTH_FT).takeIf { it > 0.0 }?.let { w -> l * w }
            })
        val extractedSqft = sqftMatch?.groupValues?.get(1)?.toDoubleOrNull() ?: projectSqft ?: dimArea

        // Pre-detect all area-bearing trades so bare sqft never leaks across trades on multi-trade jobs
        val isFlooring = Phases.isFinishFlooring(if (hasPhase("flooring")) Phases.FLOORING else "", brief)
        val hasDrywall = lowerBrief.contains("drywall") || lowerBrief.contains("sheetrock") ||
            lowerBrief.contains("patch") || lowerBrief.contains("greenboard") || lowerBrief.contains("backer board") || hasPhase("drywall")
        val hasPaint = lowerBrief.contains("paint") || lowerBrief.contains("repaint") || lowerBrief.contains("stain") || hasPhase("paint")
        val hasSiding = hasPhase(Phases.SIDING) || lowerBrief.contains("siding")
        val hasRoofing = hasPhase(Phases.ROOFING) || lowerBrief.contains("roof")
        val allowBareSqftFallback = listOf(isFlooring, hasDrywall, hasPaint, hasSiding, hasRoofing).count { it } <= 1

        // 1. Flooring Domain Questions
        if (isFlooring) {
            val floorSqft = answerEffects.takeoff[TakeoffKeys.FLOOR_SQFT]
                ?: inputs.v(TakeoffKeys.FLOOR_SQFT).takeIf { it > 0.0 }
                ?: extractTradeSqft(
                    lowerBrief,
                    listOf("floor", "flooring", "lvp", "vinyl", "plank", "laminate", "hardwood", "carpet", "tile"),
                    allowBareSqftFallback,
                    extractedSqft
                )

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

            // Material Supplier Question (handled generically in section 6C below)
            val _floorSupplierHandledGenerically = true
            if (!_floorSupplierHandledGenerically) {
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
        if (hasDrywall) {
            val clarifiedDrywallSqft = answerEffects.takeoff[TakeoffKeys.DRYWALL_SQFT]
                ?: inputs.v(TakeoffKeys.DRYWALL_SQFT).takeIf { it > 0.0 }
                ?: extractTradeSqft(
                    lowerBrief,
                    listOf("drywall", "sheetrock", "patch", "greenboard", "backer"),
                    allowBareSqftFallback,
                    extractedSqft
                )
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
        if (hasPaint) {
            val clarifiedPaintSqft = answerEffects.takeoff[TakeoffKeys.PAINT_SQFT]
                ?: inputs.v(TakeoffKeys.PAINT_SQFT).takeIf { it > 0.0 }
                ?: extractTradeSqft(
                    lowerBrief,
                    listOf("paint", "repaint", "stain", "primer"),
                    allowBareSqftFallback,
                    extractedSqft
                )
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

        // 6B. Siding / Roofing / Unknown-Quantity Area Question (per-trade, never one shared Area box)
        val lfMentioned = Regex("""\d+(?:\.\d+)?\s*(?:linear\s*ft|lin\s*ft|lnft|lf|ft\s+long)\b""", RegexOption.IGNORE_CASE).containsMatchIn(lowerBrief)
        if (hasSiding) {
            val sidingSqft = answerEffects.takeoff[TakeoffKeys.SIDING_SQFT]
                ?: inputs.v(TakeoffKeys.SIDING_SQFT).takeIf { it > 0.0 }
                ?: extractTradeSqft(lowerBrief, listOf("siding", "cladding", "clapboard", "hardie"), allowBareSqftFallback, extractedSqft)
            if (sidingSqft == null && !lfMentioned && answerEffects.raw["q_siding_sqft"] == null) {
                gaps.add(
                    Question(
                        id = "q_siding_sqft",
                        prompt = "What is the approximate siding area (sq ft) or wall dimensions?",
                        help = "Used to calculate siding panels, fasteners, and labor instead of guessing.",
                        kind = QuestionKind.MEASUREMENT,
                        targetKey = TakeoffKeys.SIDING_SQFT,
                        emoji = "📐",
                        options = listOf(
                            QuestionOption("area_200", "200 sq ft", numeric = 200.0),
                            QuestionOption("area_500", "500 sq ft", numeric = 500.0, isRecommended = true),
                            QuestionOption("area_1000", "1,000 sq ft", numeric = 1000.0),
                            QuestionOption("area_2000", "2,000 sq ft", numeric = 2000.0)
                        )
                    )
                )
            }
        }
        if (hasRoofing) {
            val roofSqft = answerEffects.takeoff[TakeoffKeys.ROOF_SQFT]
                ?: inputs.v(TakeoffKeys.ROOF_SQFT).takeIf { it > 0.0 }
                ?: extractTradeSqft(lowerBrief, listOf("roof", "roofing", "shingle"), allowBareSqftFallback, extractedSqft)
            if (roofSqft == null && !lfMentioned && answerEffects.raw["q_roof_sqft"] == null) {
                gaps.add(
                    Question(
                        id = "q_roof_sqft",
                        prompt = "What is the approximate roof area (sq ft)?",
                        help = "Used to calculate roofing materials and labor instead of guessing.",
                        kind = QuestionKind.MEASUREMENT,
                        targetKey = TakeoffKeys.ROOF_SQFT,
                        emoji = "📐",
                        options = listOf(
                            QuestionOption("roof_200", "200 sq ft", numeric = 200.0),
                            QuestionOption("roof_500", "500 sq ft", numeric = 500.0, isRecommended = true),
                            QuestionOption("roof_1000", "1,000 sq ft", numeric = 1000.0),
                            QuestionOption("roof_2000", "2,000 sq ft", numeric = 2000.0)
                        )
                    )
                )
            }
        }
        val hasUnknownAreaTask = phases.any { p ->
            p.items.any { item ->
                !item.qtyKnown && item.unit.lowercase() in setOf("sqft", "sf", "sq", "lf")
            }
        }
        val hasAnySqftQuestion = gaps.any {
            it.targetKey in setOf(
                TakeoffKeys.FLOOR_SQFT, TakeoffKeys.DRYWALL_SQFT, TakeoffKeys.PAINT_SQFT,
                TakeoffKeys.SIDING_SQFT, TakeoffKeys.ROOF_SQFT, TakeoffKeys.PROJECT_SQFT
            )
        }
        if (!hasAnySqftQuestion && !hasSiding && !hasRoofing && extractedSqft == null && !lfMentioned && hasUnknownAreaTask) {
            val alreadyHaveTarget = answerEffects.takeoff[TakeoffKeys.PROJECT_SQFT] != null || inputs.v(TakeoffKeys.PROJECT_SQFT) > 0.0
            if (!alreadyHaveTarget && answerEffects.raw["q_project_sqft"] == null) {
                gaps.add(
                    Question(
                        id = "q_project_sqft",
                        prompt = "What is the approximate work area (sq ft) for this job?",
                        help = "Used to calculate material quantities and labor instead of guessing.",
                        kind = QuestionKind.MEASUREMENT,
                        targetKey = TakeoffKeys.PROJECT_SQFT,
                        emoji = "📐",
                        options = listOf(
                            QuestionOption("area_200", "200 sq ft", numeric = 200.0),
                            QuestionOption("area_500", "500 sq ft", numeric = 500.0, isRecommended = true),
                            QuestionOption("area_1000", "1,000 sq ft", numeric = 1000.0),
                            QuestionOption("area_2000", "2,000 sq ft", numeric = 2000.0)
                        )
                    )
                )
            }
        }

        // 6B-Deck. Existing Deck / Redeck Focused Questions (Round Seven Fix 1)
        val isExistingDeck = isExistingDeckOrRedeck(brief)
        if (isExistingDeck) {
            // 1. Attached vs freestanding
            val attachmentKnown = lowerBrief.contains("freestanding") || lowerBrief.contains("free-standing") ||
                lowerBrief.contains("free standing") || lowerBrief.contains("attached to house") ||
                answerEffects.flags["deck_freestanding"] != null || answerEffects.flags["deck_attached"] != null ||
                answerEffects.raw["q_deck_attachment"] != null
            if (!attachmentKnown) {
                gaps.add(
                    Question(
                        id = "q_deck_attachment",
                        prompt = "Is the deck attached to the house or freestanding?",
                        help = "Determines whether ledger board and house flashing apply.",
                        kind = QuestionKind.CHOICE,
                        emoji = "🏠",
                        options = listOf(
                            QuestionOption("deck_freestanding", "Freestanding (no house ledger)", implies = listOf("flag:deck_freestanding=on", "flag:no_new_ledger=on")),
                            QuestionOption("deck_attached", "Attached to house (ledger board)", implies = listOf("flag:deck_attached=on"))
                        )
                    )
                )
            }

            // 2. Existing framing reuse vs repair vs replace (contractor terms, no fixture-noun options)
            val framingKnown = answerEffects.flags["no_new_joists"] != null ||
                answerEffects.flags["reuse_existing_joists"] != null ||
                answerEffects.flags["replace_joists"] != null ||
                answerEffects.raw["q_deck_framing"] != null
            if (!framingKnown) {
                gaps.add(
                    Question(
                        id = "q_deck_framing",
                        prompt = "Are you reusing the existing deck framing or replacing joists?",
                        help = "Determines whether framing scope is hardware/repairs only or full joist replacement. Use custom answer for specific repair details.",
                        kind = QuestionKind.CHOICE,
                        emoji = "🪵",
                        bindsTo = "deck.framing_scope",
                        options = listOf(
                            QuestionOption("deck_frame_reuse", "Reuse existing framing as-is (hangers/hardware only)", implies = listOf("flag:no_new_joists=on", "flag:reuse_existing_joists=on", "flag:deck_joist_hangers=on")),
                            QuestionOption("deck_frame_repair", "Reuse existing joists; repair or reinforce framing as needed", isRecommended = true, implies = listOf("flag:no_new_joists=on", "flag:reuse_existing_joists=on", "flag:deck_partial_reframe=on", "flag:deck_blocking=on", "flag:deck_joist_hangers=on")),
                            QuestionOption("deck_frame_replace", "Replace deck joists & framing", implies = listOf("flag:replace_joists=on", "flag:no_new_joists=off"))
                        )
                    )
                )
            }

            // 3. Posts & footings/blocks
            val postsKnown = answerEffects.takeoff[TakeoffKeys.POST_COUNT]?.let { it > 0.0 } == true ||
                answerEffects.raw["q_deck_posts"] != null ||
                answerEffects.flags["reuse_existing_posts"] == true
            if (!postsKnown) {
                gaps.add(
                    Question(
                        id = "q_deck_posts",
                        prompt = "What is the scope for support posts and footings/deck blocks?",
                        help = "Use custom answer for exact post count, finished height, or block count (e.g. '8 posts under 3 ft on 8 deck blocks').",
                        kind = QuestionKind.CHOICE,
                        emoji = "🧱",
                        options = listOf(
                            QuestionOption("deck_posts_blocks", "Replace posts on deck blocks (specify count in custom)", isRecommended = true, implies = listOf("flag:deck_blocks=on", "flag:deck_replace_posts=on")),
                            QuestionOption("deck_posts_footings", "Replace posts on concrete footings", implies = listOf("flag:deck_concrete_footings=on", "flag:deck_replace_posts=on")),
                            QuestionOption("deck_posts_reuse", "Reuse existing posts and footings", implies = listOf("flag:reuse_existing_posts=on"))
                        )
                    )
                )
            }

            // 4. Separate supply for decking/railings vs framing/posts/stairs/fasteners (UI-native mixed supply!)
            val deckSupplyAnswered = answerEffects.raw["q_deck_supply"] != null ||
                (answerEffects.flags["contractor_supplies_fasteners"] != null &&
                    (answerEffects.flags["client_supplies_decking"] != null || answerEffects.flags["contractor_supplies_decking"] != null))
            if (!deckSupplyAnswered) {
                val briefSaysCustDeck = LineNamer.isCustomerSupplied(brief)
                gaps.add(
                    Question(
                        id = "q_deck_supply",
                        prompt = "Who supplies decking/railings vs framing, posts, stairs, and fasteners?",
                        help = "Customer-supplied decking/railings never assumes customer-supplied screws, hangers, posts, or framing.",
                        kind = QuestionKind.CHOICE,
                        emoji = "📦",
                        options = listOf(
                            QuestionOption(
                                "deck_sup_mixed",
                                "Customer supplies decking & railings; contractor supplies framing, posts, stairs & fasteners",
                                isRecommended = briefSaysCustDeck,
                                implies = listOf(
                                    "flag:client_supplies_decking=on",
                                    "flag:client_supplies_railings=on",
                                    "flag:contractor_supplies_framing=on",
                                    "flag:contractor_supplies_posts=on",
                                    "flag:contractor_supplies_stairs=on",
                                    "flag:contractor_supplies_fasteners=on"
                                )
                            ),
                            QuestionOption(
                                "deck_sup_contractor",
                                "Contractor supplies all deck materials and fasteners",
                                isRecommended = !briefSaysCustDeck,
                                implies = listOf(
                                    "flag:contractor_supplies_decking=on",
                                    "flag:contractor_supplies_railings=on",
                                    "flag:contractor_supplies_framing=on",
                                    "flag:contractor_supplies_fasteners=on"
                                )
                            ),
                            QuestionOption(
                                "deck_sup_cust_all_primary",
                                "Customer supplies decking, railings & lumber; contractor supplies fasteners & hardware only",
                                implies = listOf(
                                    "flag:client_supplies_decking=on",
                                    "flag:client_supplies_railings=on",
                                    "flag:client_supplies_framing=on",
                                    "flag:contractor_supplies_fasteners=on"
                                )
                            )
                        )
                    )
                )
            }

            // 5. Decking/railing fastener type
            val fastenerKnown = lowerBrief.contains("stainless") || lowerBrief.contains("hidden fastener") ||
                answerEffects.flags["fastener_stainless"] != null || answerEffects.flags["fastener_coated"] != null ||
                answerEffects.flags["fastener_hidden"] != null || answerEffects.raw["q_deck_fasteners"] != null
            if (!fastenerKnown) {
                gaps.add(
                    Question(
                        id = "q_deck_fasteners",
                        prompt = "What fastener type is used for the decking and railings?",
                        help = "Stainless steel and hidden fasteners cost significantly more than standard coated screws.",
                        kind = QuestionKind.CHOICE,
                        emoji = "🔩",
                        options = listOf(
                            QuestionOption("fast_stainless", "Stainless-steel deck screws (recommended for cedar)", isRecommended = lowerBrief.contains("cedar"), implies = listOf("flag:fastener_stainless=on")),
                            QuestionOption("fast_coated", "Standard exterior coated deck screws", isRecommended = !lowerBrief.contains("cedar"), implies = listOf("flag:fastener_coated=on")),
                            QuestionOption("fast_hidden", "Hidden deck fasteners / clips", implies = listOf("flag:fastener_hidden=on"))
                        )
                    )
                )
            }

            // 6. Stairs / ramp scope
            val stairsKnown = answerEffects.flags["deck_stairs_new"] != null || answerEffects.flags["deck_stairs_none"] != null ||
                answerEffects.flags["deck_stairs_reuse"] != null || answerEffects.raw["q_deck_stairs"] != null
            if (!stairsKnown) {
                gaps.add(
                    Question(
                        id = "q_deck_stairs",
                        prompt = "Are stairs or a ramp included in scope?",
                        help = "Use custom answer for approximate rise/steps and stair width if building new stairs.",
                        kind = QuestionKind.CHOICE,
                        emoji = "🪜",
                        options = listOf(
                            QuestionOption("stairs_none", "No stairs / ramp in scope", implies = listOf("flag:deck_stairs_none=on")),
                            QuestionOption("stairs_reuse", "Reuse existing stairs as-is", implies = listOf("flag:deck_stairs_reuse=on")),
                            QuestionOption("stairs_repair", "Repair / re-tread existing stairs", implies = listOf("flag:deck_stairs_repair=on")),
                            QuestionOption("stairs_new", "Build new stairs (contractor supplies stair materials)", implies = listOf("flag:deck_stairs_new=on", "flag:contractor_supplies_stairs=on"))
                        )
                    )
                )
            }

            // 7. Finished deck height above grade / stair rise (for support posts and stair stringers — Round Eight Fix 1)
            val heightRelevant = lowerBrief.contains("stair") || lowerBrief.contains("post") ||
                lowerBrief.contains("footing") || lowerBrief.contains("reframe") ||
                lowerBrief.contains("jack") || lowerBrief.contains("rim") ||
                answerEffects.flags["deck_stairs_new"] == true || answerEffects.flags["deck_replace_posts"] == true
            val heightKnown = answerEffects.takeoff["deck.height_ft"]?.let { it > 0.0 } == true ||
                answerEffects.takeoff["deck.post_height_ft"]?.let { it > 0.0 } == true ||
                answerEffects.raw["q_deck_height"] != null
            if (heightRelevant && !heightKnown) {
                gaps.add(
                    Question(
                        id = "q_deck_height",
                        prompt = "What is the finished deck height above grade (for support posts and stair rise)?",
                        help = "Used to size 4x4 post stock and named 2x12 stair stringer lumber. Use custom answer for exact height, steps, or stair width (e.g. '28 inches, 4 ft wide stairs').",
                        kind = QuestionKind.CHOICE,
                        emoji = "📏",
                        targetKey = "deck.height_ft",
                        options = listOf(
                            QuestionOption("deck_h_low", "Low deck: 1–2.5 ft above grade (2–4 steps, short posts cut from 8-ft 4x4s)", numeric = 2.0, isRecommended = true, implies = listOf("flag:deck_short_posts=on")),
                            QuestionOption("deck_h_mid", "Mid-height deck: 3–4 ft above grade (5–6 steps)", numeric = 3.5),
                            QuestionOption("deck_h_high", "Elevated deck: 5–8 ft above grade (7+ steps)", numeric = 6.0)
                        )
                    )
                )
            }
        }

        // 6B-Wall. Exterior Wall Framing Stud Spacing (Round Eight Fix 6 — never fires on decks or non-wall jobs)
        if (!isExistingDeck && ExteriorWallTakeoff.isExteriorWallFramingJob(brief, phases)) {
            val spacingInBrief = Regex("""\b(12|16|24)\s*(?:in\.?|\")?\s*(?:o\.?c\.?|on\s+center)\b""", RegexOption.IGNORE_CASE).containsMatchIn(lowerBrief)
            val spacingKnown = spacingInBrief ||
                answerEffects.takeoff["wall.stud_spacing_in"]?.let { it > 0.0 } == true ||
                answerEffects.raw["q_wall_stud_spacing"] != null
            if (!spacingKnown) {
                gaps.add(
                    Question(
                        id = "q_wall_stud_spacing",
                        prompt = "What is the stud spacing for the exterior walls?",
                        help = "Determines exact stud count along the wall perimeter.",
                        kind = QuestionKind.CHOICE,
                        emoji = "📐",
                        targetKey = "wall.stud_spacing_in",
                        options = listOf(
                            QuestionOption("stud_16oc", "16 in. OC (standard residential)", numeric = 16.0, isRecommended = true),
                            QuestionOption("stud_24oc", "24 in. OC (advanced framing)", numeric = 24.0)
                        )
                    )
                )
            }
        }

        // 6C. Generic Material Supplier Question (for any material-bearing trade, skipped when q_deck_supply handles it)
        val hasMaterialTrade = phaseIds.any { pid ->
            pid in setOf(
                Phases.FLOORING, Phases.SIDING, Phases.ROOFING, Phases.DRYWALL,
                Phases.PAINT, Phases.FRAMING, Phases.FINISH_CARPENTRY, Phases.WINDOWS_DOORS
            )
        }
        val supplierSpecifiedInBrief = lowerBrief.contains("client") || lowerBrief.contains("homeowner") ||
            lowerBrief.contains("owner supplies") || lowerBrief.contains("i supply") ||
            lowerBrief.contains("furnish") || lowerBrief.contains("contractor provide") ||
            lowerBrief.contains("supplying") || lowerBrief.contains("supplied")
        val supplierAlreadyAnswered = answerEffects.flags["client_supplies_materials"] != null ||
            answerEffects.flags["contractor_supplies_materials"] != null ||
            answerEffects.flags["mixed_material_supply"] != null ||
            answerEffects.raw["q_material_supplier"] != null ||
            isExistingDeck
        if (hasMaterialTrade && !supplierSpecifiedInBrief && !supplierAlreadyAnswered && gaps.none { it.id == "q_material_supplier" }) {
            gaps.add(
                Question(
                    id = "q_material_supplier",
                    prompt = "Who supplies the materials for this job?",
                    help = "Determines whether primary materials are billed, client-supplied, or mixed (client supplies main material, contractor supplies fasteners/consumables).",
                    kind = QuestionKind.CHOICE,
                    emoji = "📦",
                    options = listOf(
                        QuestionOption(
                            "mat_contractor",
                            "Contractor supplies all materials",
                            isRecommended = true,
                            implies = listOf("flag:contractor_supplies_materials=on", "flag:client_supplies_materials=off", "flag:mixed_material_supply=off")
                        ),
                        QuestionOption(
                            "mat_client",
                            "Client / homeowner supplies all materials",
                            implies = listOf("flag:client_supplies_materials=on", "flag:mixed_material_supply=off")
                        ),
                        QuestionOption(
                            "mat_mixed",
                            "Mixed (client supplies primary material, contractor supplies fasteners/consumables)",
                            implies = listOf("flag:mixed_material_supply=on", "flag:client_supplies_materials=off")
                        )
                    )
                )
            )
        }

        // 6D. Painting Inclusion Question (when drywall, trim, or interior finish work is in scope without explicit paint decision)
        val explicitlyNoPaint = Regex("""\bno\s+paint(?:ing)?\b""").containsMatchIn(lowerBrief) ||
            Phases.PAINT in answerEffects.excludePhases
        val paintingAlreadyDecided = hasPhase(Phases.PAINT) ||
            Phases.PAINT in answerEffects.forcePhases ||
            explicitlyNoPaint ||
            answerEffects.raw["q_paint_included"] != null ||
            answerEffects.raw["q_paint_after_drywall"] != null ||
            answerEffects.raw["q_paint"] != null
        val tradesOftenNeedPaint = hasPhase(Phases.DRYWALL) || hasPhase(Phases.FINISH_CARPENTRY) ||
            (hasPhase(Phases.FLOORING) && (lowerBrief.contains("baseboard") || lowerBrief.contains("trim")))
        if (tradesOftenNeedPaint && !paintingAlreadyDecided && gaps.none { it.id == "q_paint_included" }) {
            gaps.add(
                Question(
                    id = "q_paint_included",
                    prompt = "Is painting included in this job?",
                    help = "If yes, a Painting phase (primer + finish coats) will be added to the scope.",
                    kind = QuestionKind.CHOICE,
                    emoji = "🎨",
                    options = listOf(
                        QuestionOption("paint_yes", "Yes, include painting", implies = listOf("phase:paint")),
                        QuestionOption("paint_no", "No, painting is excluded", isRecommended = true, implies = listOf("exclude:paint"))
                    )
                )
            )
        }

        // 7. Duration & Permit
        val explicitDuration = findExplicitDuration(brief)
        val durationFromInputs = inputs.v(TakeoffKeys.DURATION_DAYS) ?: 0.0
        val effectiveDuration = if (explicitDuration != null) explicitDuration else if (durationFromInputs > 0.0) durationFromInputs else null

        if (effectiveDuration == null && TakeoffKeys.DURATION_DAYS !in answerEffects.takeoff && gaps.none { it.id == "q_duration" }) {
            val baselineDays = computeBaselineDays(phases, brief)
            val isComplex = hasCureOrMultiPhaseComplexity(phases, brief)
            gaps.add(0, makeDurationQuestion(baselineDays, neutralNoRecommendation = isComplex))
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
        val isFlooring = lowerBrief.contains("flooring") || lowerBrief.contains("lvp") ||
            lowerBrief.contains("vinyl") || lowerBrief.contains("plank") ||
            lowerBrief.contains("laminate") || lowerBrief.contains("hardwood") ||
            lowerBrief.contains("carpet") ||
            Regex("""\b(?:click[- ]lock|wood|tile)\s+floor\b""").containsMatchIn(lowerBrief)

        if (isFlooring) {
            val floorSqft = answerEffects.takeoff[TakeoffKeys.FLOOR_SQFT]
                ?: inputs.v(TakeoffKeys.FLOOR_SQFT).takeIf { it > 0.0 }
                ?: extractedSqft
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

        if (Regex("""\b(?:electr\w*|wiring|rewir\w*|outlets?|receptacles?|light\s+fixture|lighting|circuits?|breakers?)\b""").containsMatchIn(lowerBrief)) {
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
        val hasPaint = lowerBrief.contains("paint") || lowerBrief.contains("repaint") || lowerBrief.contains("stain")
        val allowBareGeneralSqft = listOf(hasDrywall, hasPaint).count { it } <= 1

        if (hasDrywall) {
            val clarifiedDrywallSqft = answerEffects.takeoff[TakeoffKeys.DRYWALL_SQFT]
                ?: inputs.v(TakeoffKeys.DRYWALL_SQFT).takeIf { it > 0.0 }
                ?: extractTradeSqft(
                    lowerBrief,
                    listOf("drywall", "sheetrock", "patch", "greenboard", "backer"),
                    allowBareGeneralSqft,
                    extractedSqft
                )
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
            val drywallKnown = clarifiedDrywallSqft != null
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
                            unit = "sqft",
                            qtyKnown = drywallKnown,
                            qtySource = if (drywallKnown) QtySource.MEASURED else QtySource.DEFAULT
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

        if (hasPaint) {
            val clarifiedPaintSqft = answerEffects.takeoff[TakeoffKeys.PAINT_SQFT]
                ?: inputs.v(TakeoffKeys.PAINT_SQFT).takeIf { it > 0.0 }
                ?: extractTradeSqft(
                    lowerBrief,
                    listOf("paint", "repaint", "stain", "primer"),
                    allowBareGeneralSqft,
                    extractedSqft
                )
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
            val paintKnown = clarifiedPaintSqft != null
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
                            unit = "sqft",
                            qtyKnown = paintKnown,
                            qtySource = if (paintKnown) QtySource.MEASURED else QtySource.DEFAULT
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

        return ScopeWorkflow(
            projectId = projectId,
            projectName = projectName,
            brief = brief,
            phases = ensureMinimumScopeDetail(filteredPhases),
            gaps = emptyList()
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
        var order = 1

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
                    ),
                    ScopeTaskItem(
                        phaseId = Phases.SITEPREP,
                        description = "Lay heavy-duty tarps along work perimeter to catch falling debris and protect landscaping",
                        trade = "general",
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
                        description = "Place 1 bag of crushed gravel base per deck block for drainage and level foundation bearing",
                        trade = "carpentry",
                        qty = spec.postCount.toDouble(),
                        unit = "bag"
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
        val pliesWord = when (spec.beamPlies) {
            1 -> "single-ply"
            2 -> "double-ply"
            3 -> "triple-ply"
            4 -> "4-ply"
            else -> "${spec.beamPlies}-ply"
        }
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

        val wf = ScopeWorkflow(
            projectId = projectId,
            projectName = projectName,
            brief = brief,
            phases = ensureMinimumScopeDetail(filteredPhases),
            gaps = emptyList()
        )
        return ScopeGapAnalyzer.apply(wf, brief, answerEffects)
    }

    /**
     * Dynamically updates an existing drafted ScopeWorkflow with the user's clarified answers
     * (measurements, species choices, durations, procurement decisions).
     */
    fun updateWithAnswers(workflow: ScopeWorkflow, answerEffects: AnswerEffects): ScopeWorkflow {
        val durationDays = answerEffects.takeoff[TakeoffKeys.DURATION_DAYS]
            ?: answerEffects.raw["q_duration"]?.let { Regex("""\d+(?:\.\d+)?""").find(it)?.value?.toDoubleOrNull() }
        val clientSupplied = answerEffects.flags["client_supplies_materials"] == true ||
            answerEffects.flags["mixed_material_supply"] == true ||
            answerEffects.flags["customer_supplied_fixtures"] == true ||
            answerEffects.flags["homeowner_supplies_shower"] == true ||
            answerEffects.raw["q_fixtures_supply"]?.contains("customer") == true ||
            answerEffects.raw["q_fixtures_supply"]?.contains("client") == true ||
            answerEffects.notes.any {
                val n = it.lowercase()
                (n.contains("client") || n.contains("homeowner") || n.contains("customer")) &&
                    (n.contains("suppl") || n.contains("provid") || n.contains("furnish"))
            }
        val noDumpster = answerEffects.flags["no_dumpster"] == true ||
            answerEffects.raw["q_dumpster"] == "dump_no"
        val noTransitions = answerEffects.flags["no_transitions"] == true ||
            answerEffects.raw["q_transitions"] == "trans_no"
        val noUnderlayment = answerEffects.flags["no_underlayment"] == true ||
            answerEffects.raw["q_underlayment"] == "und_no"

        // Determine primary trade phase (first non-prep/non-demo/non-cleanup included phase) for strict PROJECT_SQFT matching
        val primaryTradePhaseId = workflow.phases
            .firstOrNull { p ->
                p.isIncluded && p.id !in answerEffects.excludePhases &&
                    p.id !in setOf(Phases.SITEPREP, Phases.DEMO, Phases.CLEANUP)
            }?.id

        // 1. Update existing phases & items (and re-include any phase explicitly forced on)
        val updatedPhasesMutable = workflow.phases
            .filter { it.id !in answerEffects.excludePhases }
            .map { phase ->
                val phaseIncluded = if (phase.id in answerEffects.forcePhases) true else phase.isIncluded

                // Strict PROJECT_SQFT eligibility: ONLY when there is exactly ONE sqft-unit, qty-unknown task in the primary trade phase
                val unknownSqftIndices = if (phase.id == primaryTradePhaseId) {
                    phase.items.mapIndexedNotNull { idx, it ->
                        if (!it.qtyKnown && it.unit.equals("sqft", ignoreCase = true)) idx else null
                    }
                } else emptyList()
                val singleUnambiguousProjectSqftIdx = if (unknownSqftIndices.size == 1) unknownSqftIndices.first() else null

                val updatedItems = phase.items.mapIndexed { itemIdx, item ->
                    var updatedItem = item

                    // Check no transitions
                    if (noTransitions && (item.description.contains("transition", ignoreCase = true) || item.description.contains("threshold", ignoreCase = true))) {
                        updatedItem = updatedItem.copy(isIncluded = false)
                    }

                    // Check no underlayment
                    if (noUnderlayment && (item.description.contains("underlayment", ignoreCase = true) || item.description.contains("vapor barrier", ignoreCase = true))) {
                        updatedItem = updatedItem.copy(isIncluded = false)
                    }

                    // Check duration on site prep notes only if explicit duration task exists
                    if (durationDays != null && (item.description.contains("duration", ignoreCase = true) || item.notes.contains("duration", ignoreCase = true))) {
                        updatedItem = updatedItem.copy(
                            notes = "Projected duration: ${if (durationDays % 1.0 == 0.0) durationDays.toInt() else durationDays} days"
                        )
                    }

                    // Check customer/client-supplied fixture
                    val isShowerOrFixturePhase = phase.id == Phases.FIXTURES ||
                        phase.id.contains("fixture", ignoreCase = true) ||
                        phase.id.contains("shower", ignoreCase = true) ||
                        phase.id.contains("enclosure", ignoreCase = true)
                    if (clientSupplied && isShowerOrFixturePhase) {
                        val useCustomerTerm = answerEffects.flags["customer_supplied_fixtures"] == true ||
                            answerEffects.flags["homeowner_supplies_shower"] == true ||
                            answerEffects.raw["q_fixtures_supply"]?.contains("customer", ignoreCase = true) == true ||
                            LineNamer.prefersCustomerSuppliedLabel(workflow.brief)
                        if (item.description.contains("shower", ignoreCase = true) ||
                            item.description.contains("enclosure", ignoreCase = true) ||
                            item.description.contains("pan", ignoreCase = true)
                        ) {
                            if (phase.id == Phases.FIXTURES && !useCustomerTerm &&
                                Regex("""\bshower\s*stall\b""", RegexOption.IGNORE_CASE).containsMatchIn(item.description)
                            ) {
                                updatedItem = updatedItem.copy(
                                    description = "Install client-supplied walk-in shower stall enclosure and base per manufacturer specs",
                                    notes = "Client supplied unit"
                                )
                            } else if (!LineNamer.isCustomerSupplied(updatedItem.notes) && !LineNamer.isCustomerSupplied(updatedItem.description)) {
                                val noteLabel = if (useCustomerTerm) "Customer supplied unit" else "Client supplied unit"
                                updatedItem = updatedItem.copy(
                                    notes = if (updatedItem.notes.isBlank()) noteLabel else "${updatedItem.notes}; $noteLabel"
                                )
                            }
                        }
                    }

                    // Annotate client-supplied primary material on the primary trade phase
                    if (clientSupplied && phase.id == primaryTradePhaseId &&
                        phase.id != Phases.FIXTURES &&
                        !updatedItem.notes.contains("client", ignoreCase = true)
                    ) {
                        val supplyNote = if (answerEffects.flags["mixed_material_supply"] == true) {
                            "Primary material client supplied (contractor supplies fasteners/consumables)"
                        } else {
                            "Client supplied materials"
                        }
                        updatedItem = updatedItem.copy(
                            notes = if (updatedItem.notes.isBlank()) supplyNote else "${updatedItem.notes}; $supplyNote"
                        )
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

                    // Apply canonical measurements to matching dimensional tasks and mark qtyKnown = true.
                    // Never write area/linear takeoff values into hour-unit, cleanup, inspection, or hardware tasks.
                    val itemUnitLower = updatedItem.unit.lowercase().trim()
                    val isTimeUnit = itemUnitLower in setOf("hrs", "hours", "hr", "day", "days")
                    val isNonAreaTask = !ScopeCostCalculator.isMaterialRequired(updatedItem, phase.id) ||
                        updatedItem.description.contains("cleanup", ignoreCase = true) ||
                        updatedItem.description.contains("clean up", ignoreCase = true) ||
                        updatedItem.description.contains("walkthrough", ignoreCase = true) ||
                        updatedItem.description.contains("inspect", ignoreCase = true) ||
                        updatedItem.description.contains("verify", ignoreCase = true) ||
                        updatedItem.description.contains("protect", ignoreCase = true) ||
                        updatedItem.description.contains("silicone", ignoreCase = true) ||
                        updatedItem.description.contains("caulk", ignoreCase = true) ||
                        ScopeCostCalculator.isHardwareOrAccessoryOnlyTask(updatedItem.description)

                    if (!isTimeUnit && !isNonAreaTask) {
                        for ((key, numVal) in answerEffects.takeoff) {
                            if (numVal <= 0.0) continue
                            val keyLower = key.lowercase()
                            val applies = when {
                                key == TakeoffKeys.FLOOR_SQFT || keyLower.contains("floor") ->
                                    Phases.isFinishFlooring(phase.id, updatedItem.description) &&
                                        (updatedItem.unit.equals("sqft", ignoreCase = true) || !updatedItem.qtyKnown)
                                key == TakeoffKeys.DRYWALL_SQFT || keyLower.contains("drywall") ->
                                    (updatedItem.description.contains("drywall", ignoreCase = true) ||
                                        updatedItem.description.contains("patch", ignoreCase = true) ||
                                        updatedItem.description.contains("sheetrock", ignoreCase = true) ||
                                        updatedItem.description.contains("backer", ignoreCase = true) ||
                                        (phase.id.contains("drywall", ignoreCase = true) && updatedItem.unit.equals("sqft", ignoreCase = true))) &&
                                        (updatedItem.unit.equals("sqft", ignoreCase = true) || !updatedItem.qtyKnown)
                                key == TakeoffKeys.PAINT_SQFT || keyLower.contains("paint") ->
                                    (updatedItem.description.contains("paint", ignoreCase = true) ||
                                        updatedItem.description.contains("prime", ignoreCase = true) ||
                                        updatedItem.description.contains("coat", ignoreCase = true) ||
                                        (phase.id.contains("paint", ignoreCase = true) && updatedItem.unit.equals("sqft", ignoreCase = true))) &&
                                        (updatedItem.unit.equals("sqft", ignoreCase = true) || !updatedItem.qtyKnown)
                                key == TakeoffKeys.SIDING_SQFT || keyLower.contains("siding") ->
                                    (phase.id.contains("siding", ignoreCase = true) || updatedItem.description.contains("siding", ignoreCase = true)) &&
                                        (updatedItem.unit.equals("sqft", ignoreCase = true) || !updatedItem.qtyKnown)
                                key == TakeoffKeys.ROOF_SQFT || keyLower.contains("roof") ->
                                    (phase.id.contains("roof", ignoreCase = true) || updatedItem.description.contains("roof", ignoreCase = true) || updatedItem.description.contains("shingle", ignoreCase = true)) &&
                                        (updatedItem.unit.equals("sqft", ignoreCase = true) || !updatedItem.qtyKnown)
                                key == TakeoffKeys.WALL_LINEAR_FT ->
                                    (phase.id.contains("fram", ignoreCase = true) || updatedItem.description.contains("wall", ignoreCase = true)) &&
                                        updatedItem.unit.equals("lf", ignoreCase = true)
                                key == TakeoffKeys.PROJECT_SQFT ->
                                    singleUnambiguousProjectSqftIdx != null && itemIdx == singleUnambiguousProjectSqftIdx
                                else -> false
                            }

                            if (applies) {
                                val cleanDesc = updatedItem.description
                                    .replace(Regex("""\(?\d+(?:\.\d+)?\s*sq\s*ft\)?""", RegexOption.IGNORE_CASE), "")
                                    .replace(Regex("""\s+"""), " ")
                                    .trim()
                                val resolvedUnit = if (key == TakeoffKeys.WALL_LINEAR_FT) "lf" else "sqft"
                                updatedItem = updatedItem.copy(
                                    qty = numVal,
                                    unit = resolvedUnit,
                                    qtyKnown = true,
                                    qtySource = QtySource.MEASURED,
                                    description = cleanDesc
                                )
                            }
                        }
                    }

                    updatedItem
                }
                phase.copy(isIncluded = phaseIncluded, items = updatedItems)
            }
            .toMutableList()

        // 2. Materialize newly forced phases (fixes Yes/No asymmetry where "yes" was previously dropped!)
        val existingIds = updatedPhasesMutable.map { it.id }.toSet()
        for (forcedId in answerEffects.forcePhases) {
            if (forcedId in answerEffects.excludePhases || forcedId in existingIds) continue
            val newPhase = materializeForcedPhase(forcedId, updatedPhasesMutable.size + 1, answerEffects)
            if (newPhase != null) {
                updatedPhasesMutable.add(newPhase)
            }
        }

        val updatedPhases = updatedPhasesMutable.toList()

        val answeredKeys = answerEffects.raw.keys + answerEffects.takeoff.keys
        val remainingGaps = workflow.gaps.filterNot { gap ->
            gap.id in answeredKeys || (gap.targetKey != null && gap.targetKey in answeredKeys)
        }

        val updatedWorkflow = workflow.copy(
            phases = ensureMinimumScopeDetail(updatedPhases),
            gaps = remainingGaps
        )
        return ScopeGapAnalyzer.apply(updatedWorkflow, workflow.brief, answerEffects)
    }

    private fun materializeForcedPhase(
        phaseId: String,
        order: Int,
        answerEffects: AnswerEffects
    ): WorkflowPhase? {
        return when (phaseId) {
            Phases.PAINT -> {
                val paintSqft = answerEffects.takeoff[TakeoffKeys.PAINT_SQFT]
                val hasArea = paintSqft != null && paintSqft > 0.0
                WorkflowPhase(
                    id = Phases.PAINT,
                    name = Phases.display(Phases.PAINT),
                    order = order,
                    isIncluded = true,
                    items = listOf(
                        ScopeTaskItem(
                            phaseId = Phases.PAINT,
                            description = "Mask adjacent surfaces, spot-prime, and apply 2 finish coats of interior paint",
                            trade = "painter",
                            qty = if (hasArea) paintSqft!! else 0.0,
                            unit = "sqft",
                            qtyKnown = hasArea,
                            qtySource = if (hasArea) QtySource.MEASURED else QtySource.UNKNOWN
                        )
                    )
                )
            }
            Phases.SITEPREP -> WorkflowPhase(
                id = Phases.SITEPREP,
                name = Phases.display(Phases.SITEPREP),
                order = order,
                isIncluded = true,
                items = listOf(
                    ScopeTaskItem(
                        phaseId = Phases.SITEPREP,
                        description = "Protect adjacent surfaces and establish job-site containment",
                        trade = "general",
                        qty = 1.0,
                        unit = "lot"
                    )
                )
            )
            Phases.DEMO -> WorkflowPhase(
                id = Phases.DEMO,
                name = Phases.display(Phases.DEMO),
                order = order,
                isIncluded = true,
                items = listOf(
                    ScopeTaskItem(
                        phaseId = Phases.DEMO,
                        description = "Demolish and remove existing finishes and haul debris",
                        trade = "demo",
                        qty = 1.0,
                        unit = "lot"
                    )
                )
            )
            else -> WorkflowPhase(
                id = phaseId,
                name = Phases.display(phaseId),
                order = order,
                isIncluded = true,
                items = listOf(
                    ScopeTaskItem(
                        phaseId = phaseId,
                        description = "Complete ${Phases.display(phaseId).lowercase()} scope per project specifications",
                        trade = phaseId,
                        qty = 0.0,
                        unit = "lot",
                        qtyKnown = false,
                        qtySource = QtySource.UNKNOWN
                    )
                )
            )
        }
    }

    fun ensureMinimumScopeDetail(phases: List<WorkflowPhase>): List<WorkflowPhase> {
        val cleaned = phases.map { phase ->
            val sanitizedItems = phase.items.map { item ->
                val cleanDesc = item.description
                    .replace(Regex("""\$?\d+(?:\.\d+)?\s*(?:/|per)\s*\w+""", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("""\$\d+(?:\.\d+)?"""), "")
                    .replace(Regex("""\b(unit cost|material cost|material price|line total)\b.*""", RegexOption.IGNORE_CASE), "")
                    .replace("(", " ")
                    .replace(")", " ")
                    .replace(Regex("""\s+"""), " ")
                    .trim()
                item.copy(description = cleanDesc)
            }.filter { it.description.isNotBlank() }

            phase.copy(items = sanitizedItems)
        }
        return ScopeNormalizer.dedupe(cleaned)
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
