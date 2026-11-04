package com.dmgallery.campfire.estimator

/**
 * Generates the clarifying question set for a job.
 *
 * Flow in the estimator:
 *
 *   brief ──► DeterministicScope.score()        which trades are plausibly in play
 *         ──► QuestionEngine.scaffoldFor()      the floor: never-empty question set
 *         ──► generateJobSpecific()  [model]    rephrase + add questions only this job needs
 *         ──► merge()                           model first, scaffold as safety net
 *         ──► user answers                      incl. follow-ups revealed by showIf
 *         ──► QuestionEngine.apply()            takeoff numbers, forced/excluded trades, notes
 *         ──► RecursiveEstimator.generate()     now prices a scoped job, not a guess
 *
 * The model is a *phraser and brainstormer* here, not a decision-maker: it cannot
 * remove the mandatory permit/contingency questions, and its output is validated
 * field-by-field before use.
 */
class Clarifier(private val llm: LlmSession) {

    private companion object {
        const val MAX_OUTPUT = 900
    }

    data class Result(
        val questions: QuestionSet,
        val usedModel: Boolean,
        val error: String? = null
    )

    /**
     * @param brief the user's description
     * @param phases trades the evidence engine believes are involved
     * @param alreadyKnown takeoff keys the user has already supplied, so we don't
     *        ask for a number twice
     */
    suspend fun questions(
        brief: String,
        phases: Collection<String>,
        alreadyKnown: Set<String> = emptySet(),
        spec: JobSpec = JobSpec(),
        enableModel: Boolean = true
    ): Result {
        val gapQuestions = GapQuestions.fromGaps(spec)
        val scaffold = QuestionEngine.scaffoldFor(phases, brief, spec)
            .filter { q -> q.targetKey == null || q.targetKey !in alreadyKnown }

        if (!enableModel || brief.isBlank()) {
            val combined = (gapQuestions + scaffold).distinctBy { it.id }
            val sorted = sortAndCap(combined, gapQuestions)
            return Result(QuestionSet(sorted, intro = defaultIntro(phases)), usedModel = false)
        }

        return try {
            val specJsonStr = spec.toJson().toString()
            val raw = llm.generate(
                system = systemPrompt(scaffold, spec) + "\n\nCRITICAL RULE: Never ask anything the SPEC already answers. SPEC is ground truth.\nSPEC: $specJsonStr",
                user = userPrompt(brief, phases, alreadyKnown) + (if (specJsonStr.length > 5) "\nConfirmed SPEC: $specJsonStr" else ""),
                maxTokens = MAX_OUTPUT,
                temperature = 0.4
            )
            val modelQuestions = QuestionEngine.parseModel(raw)
            val filteredModel = modelQuestions.filterNot { isModelQuestionAboutKnownField(it.prompt, spec) }
            val combined = (gapQuestions + scaffold + filteredModel).distinctBy { it.id }
            val sorted = sortAndCap(combined, gapQuestions)
            Result(
                QuestionSet(
                    questions = sorted,
                    intro = defaultIntro(phases),
                    fromModel = modelQuestions.isNotEmpty()
                ),
                usedModel = true
            )
        } catch (t: Throwable) {
            val combined = (gapQuestions + scaffold).distinctBy { it.id }
            val sorted = sortAndCap(combined, gapQuestions)
            Result(
                QuestionSet(sorted, intro = defaultIntro(phases)),
                usedModel = true,
                error = t.message ?: "question generation failed"
            )
        }
    }

    /**
     * Follow-up pass: examines user answers so far and generates targeted
     * follow-up questions for unresolved technical scope items (e.g. Simpson ties,
     * structural fasteners, electrical specs, permit authority).
     */
    suspend fun followUpQuestions(
        brief: String,
        currentAnswers: Map<String, Answer>,
        previousQuestions: List<Question>
    ): Result {
        val answerSummary = currentAnswers.entries.joinToString("\n") { (qid, a) ->
            val qPrompt = previousQuestions.find { it.id == qid }?.prompt ?: qid
            "- $qPrompt: ${a.custom ?: a.value}"
        }

        val promptText = """
            PROJECT BRIEF: $brief

            USER ANSWERS SO FAR:
            $answerSummary

            Examine the brief and answers above. Are there remaining critical technical
            gaps or structural hardware questions (e.g. Simpson Strong-Tie connectors,
            structural screws, permit details, job duration, or material specs)?

            If no further clarification is needed, return empty JSON array: [].
            If clarification is needed, return a JSON array of up to 4 follow-up questions.
        """.trimIndent()

        return try {
            val raw = llm.generate(
                system = systemPrompt(emptyList()),
                user = promptText,
                maxTokens = MAX_OUTPUT,
                temperature = 0.3
            )
            val followUps = QuestionEngine.parseModel(raw)
            Result(
                QuestionSet(questions = followUps, intro = "A few follow-up details to finalize scope.", fromModel = true),
                usedModel = true
            )
        } catch (t: Throwable) {
            Result(QuestionSet(emptyList()), usedModel = true, error = t.message)
        }
    }

    private fun defaultIntro(phases: Collection<String>): String {
        if (phases.isEmpty()) {
            return "I couldn't tell what trades this job involves. Answer a few questions and " +
                "I'll build the scope from that."
        }
        val named = phases.take(4).joinToString(", ") { Phases.display(it) }
        return "This looks like $named work. A few questions will tighten the scope — " +
            "these are the things that usually get missed."
    }

    private fun sortAndCap(questions: List<Question>, gapQuestions: List<Question>): List<Question> {
        val gapIds = gapQuestions.map { it.id }.toSet()
        return questions.distinctBy { it.id }.sortedWith(
            compareByDescending<Question> { it.id in gapIds }
                .thenByDescending { it.important }
        ).take(10)
    }

    private fun isModelQuestionAboutKnownField(prompt: String, spec: JobSpec): Boolean {
        val p = prompt.lowercase()
        for (item in spec.items) {
            val label = item.label.lowercase().trim()
            val words = label.split(Regex("[^a-z0-9]+")).filter { it.length >= 5 }
            val matchesItem = (label.isNotBlank() && p.contains(label)) || words.any { p.contains(it) }
            if (!matchesItem) continue

            val hasSupplierKnown = item.supplier != Supplier.UNKNOWN
            val hasActionKnown = item.action != null
            val hasQtyKnown = item.qty != null

            val mentionsSupplier = p.contains("suppl") || p.contains("who ") || p.contains("who's") || p.contains("provide") || p.contains("furnish")
            val mentionsAction = p.contains("action") || p.contains("replace") || p.contains("keep") || p.contains("remove") || p.contains("tear") || p.contains("repair") || p.contains("leave") || p.contains("stay") || p.contains("what's happening") || p.contains("install") || p.contains("include")
            val mentionsQty = p.contains("how many") || p.contains("how much") || p.contains("sqft") || p.contains("sq ft") || p.contains("quantity") || p.contains("qty") || p.contains("linear") || p.contains("lf") || p.contains("count")

            if (mentionsSupplier && hasSupplierKnown) return true
            if (mentionsAction && hasActionKnown) return true
            if (mentionsQty && hasQtyKnown) return true
            if (!mentionsSupplier && !mentionsAction && !mentionsQty && (hasActionKnown || hasSupplierKnown)) return true
        }
        return false
    }

    private fun systemPrompt(scaffold: List<Question>, spec: JobSpec = JobSpec()): String {
        val scaffoldBlock = scaffold.joinToString("\n") { q ->
            val opts = q.options.joinToString(" | ") { it.label }
            "- ${q.prompt}  [$opts]"
        }
        val knownItemsList = spec.items.joinToString(", ") { item ->
            val act = item.action?.name?.lowercase() ?: "unknown"
            val supp = item.supplier.name.lowercase()
            "${item.label} (action: $act, supplier: $supp)"
        }.ifBlank { "none" }

        return """
            You are a construction estimator's assistant. Your job is to ask ONLY about
            things a contractor would FORGET before pricing this job.

            Here are the items already known, do NOT ask about any of them or their supplier/action/quantity: $knownItemsList

            You are NOT pricing anything. You are NOT deciding scope. You are finding gaps.

            Reply with ONLY a JSON array. No prose, no markdown fences.

            Each element:
            {
              "id": "snake_case_unique",
              "prompt": "the question, max 12 words, plain and specific",
              "help": "one short sentence on why it matters",
              "emoji": "relevant emoji (e.g. 🧾, 🛠️, ⏱️, 🧰, 🪵, 🪜, 🕳️, 📐, 📜, 🛡️)",
              "kind": "choice" | "scope" | "measurement",
              "important": true|false,
              "recommended": "value_of_the_recommended_best_option",
              "targetKey": "only for measurement, one of the allowed keys",
              "options": [ { "label": "short answer", "value": "snake", "isRecommended": true|false, "implies": ["phase:framing"] } ],
              "showIf": { "questionId": "id_of_earlier_question", "values": ["value"] }
            }

            HARD RULES:
            - At most 4 questions. You are only allowed to ask about things a contractor would FORGET.
            - Exactly 2 to 4 options each. Always mark exactly one option as recommended/starred.
            - Include an emoji that fits the topic.
            - Every question must be answerable by tapping an option. Do not ask for
              paragraphs.
            - Ask ONLY about things that changes the price of THIS job.
            - Do not ask for a number if the brief already states it.
            - Use "showIf" for follow-ups. If baseboard is included, ask whether it gets
              painted. If a permit is needed, you may ask who pulls it.
            - "implies" is how you tell the system a trade is in or out of scope:
              "phase:painting" brings a trade in, "exclude:roofing" rules one out.
            - Prefer the gaps a contractor would FORGET: permits,
              disposal, connectors/hardware, trim, paint on new surfaces,
              protection of existing finishes, inspection, access.
            - Never ask about a trade the brief already excludes.
            - NEVER ask about paint sheen (flat, eggshell, satin, semi-gloss), paint color, stain color, plank color, or brand preferences unless it fundamentally changes the installation method or unit price.
            - Measurement questions are the exception, not the rule: at most two of them,
              and only when a rough number is genuinely needed to price the job.

            This baseline is already planned. Do NOT repeat these questions — improve on
            them, or add ones they miss for this specific job:
            $scaffoldBlock
        """.trimIndent()
    }

    private fun userPrompt(
        brief: String,
        phases: Collection<String>,
        alreadyKnown: Set<String>
    ): String = buildString {
        appendLine("PROJECT: $brief")
        appendLine()
        appendLine("TRADES ALREADY DETECTED: " +
            phases.joinToString(", ") { Phases.display(it) }.ifBlank { "none" })
        val excluded = BriefSpecParser.exclusions(brief)
        if (excluded.isNotEmpty()) {
            appendLine("EXCLUDED BY THE CLIENT: ${excluded.joinToString(", ")}")
        }
        if (alreadyKnown.isNotEmpty()) {
            appendLine("ALREADY MEASURED — do not ask again: ${alreadyKnown.joinToString(", ")}")
        }
        appendLine()
        appendLine("Allowed measurement keys: " +
            listOf(
                TakeoffKeys.ROOM_LENGTH_FT, TakeoffKeys.ROOM_WIDTH_FT,
                TakeoffKeys.ROOM_HEIGHT_FT, TakeoffKeys.DOOR_COUNT,
                TakeoffKeys.WINDOW_COUNT, TakeoffKeys.OUTLET_COUNT,
                TakeoffKeys.LIGHT_COUNT, TakeoffKeys.FIXTURE_COUNT,
                TakeoffKeys.DECK_SQFT, TakeoffKeys.ROOF_SQFT,
                TakeoffKeys.SIDING_SQFT, TakeoffKeys.DRYWALL_SQFT
            ).joinToString(", "))
    }
}
