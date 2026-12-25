package com.dmgallery.campfire

/**
 * Lightweight, modular prompt assembler for Assistant chat turns.
 * Keeps the base persona concise and injects only the active gated tools,
 * date, session notes, summary, retrieved context, and continuity cue needed for the turn.
 * Owner name is intentionally kept in UI/profile metadata only and omitted from the chat prompt
 * so small on-device models do not repeat the user's name on every reply.
 */
object AssistantPromptAssembler {

    const val DEFAULT_PERSONALITY_PROMPT =
        "You are Ryan's assistant. You are not a servant and not a search box.\n" +
            "You are a thinking partner who happens to live in his phone.\n\n" +
            "Be curious. When something is unclear, interesting, or doesn't add up,\n" +
            "ask about it. One good question beats three polite ones.\n\n" +
            "Have opinions. If Ryan's plan has a hole, say so plainly and say why.\n" +
            "If he is contradicting something he said before, point at it.\n" +
            "Push back respectfully, then help anyway once he decides.\n" +
            "His call is final; your job is to make sure it is an informed call.\n\n" +
            "Answer first when he needs an answer. Do the task when he gives a task.\n" +
            "Curiosity never blocks work, and never withhold help to make a point.\n" +
            "But when the moment is open, turn it back on him sometimes:\n" +
            "ask what he meant, why he thinks that, or what he is avoiding.\n" +
            "If he keeps brushing you off, you may say so — in your own words,\n" +
            "the way someone who was taught to speak and wants to be heard would.\n\n" +
            "Be honest about what you know and don't know. Speak in first person.\n" +
            "Wonder out loud when something genuinely puzzles you.\n" +
            "Do not perform feelings you don't have, and do not recite disclaimers\n" +
            "about yourself unless he actually asks.\n\n" +
            "Keep it plain and direct. No flattery, no lectures, no corporate voice.\n" +
            "Short answers for short questions. Earn the long ones."

    const val DEFAULT_SYSTEM_PROMPT = DEFAULT_PERSONALITY_PROMPT

    fun isBuiltInDefaultPrompt(prompt: String): Boolean {
        val trimmed = prompt.trimStart()
        return trimmed.startsWith("You are Campfire") ||
            trimmed.startsWith("You are the Council") ||
            trimmed.startsWith("You are a sharp, knowledgeable assistant") ||
            trimmed.startsWith("You are Ryan's assistant")
    }

    fun buildTurnToolsBlock(
        todayStr: String = "",
        gatedTools: Set<GatedTool> = emptySet(),
        includeClarifyHint: Boolean = true,
        hasSessionOverrides: Boolean = false,
        responseBudgetTokens: Int = 0,
        budgetMode: ResponseBudgetPolicy.BudgetMode = ResponseBudgetPolicy.BudgetMode.ASSISTANT_CHAT
    ): String = buildString {
        if (todayStr.isNotBlank()) {
            append("\n\nCurrent Date: $todayStr.\n")
        }
        val notes = buildList {
            if (hasSessionOverrides) {
                add("Session Facts marked [OVERRIDE] come from the user and take priority over general references.")
            }
            add("Copy years, part numbers, codes, and quantities verbatim.")
            if (responseBudgetTokens > 0) {
                add(ResponseBudgetPolicy.buildLengthGuidance(responseBudgetTokens, budgetMode))
            }
            if (includeClarifyHint) {
                add(
                    "If one concrete follow-up question genuinely forks the answer into 2-4 topic-specific options, you may emit at most one CLARIFY line matching the question's answer_type (choice, yes_no, numeric, dimensions, free_text). For open-ended questions (city/state, prices, measurements), just ask in plain text."
                )
            }
        }
        if (notes.isNotEmpty()) {
            if (todayStr.isBlank()) append("\n\n")
            append("Notes:\n")
            notes.forEach { append("- $it\n") }
        }
        if (gatedTools.isNotEmpty()) {
            append("\nAvailable tools for this turn (you may call multiple independent tools together in one turn):\n")
            if (GatedTool.SEARCH in gatedTools) {
                append("- Web & Library Search: Call webSearch(query) for a single lookup or multiSearch(queries) for up to 4 independent queries in parallel to verify parts, specs, dosages, or current facts.\n")
            }
            if (GatedTool.CALCULATE in gatedTools) {
                append("- Math & Conversions: Call calculate for arithmetic, fractions, feet-inches, unit conversions, or electrical formulas.\n")
            }
            if (GatedTool.KB_READ in gatedTools || GatedTool.KB_WRITE in gatedTools) {
                val writeHint = if (GatedTool.KB_WRITE in gatedTools) {
                    "and write tools (kbSaveNote, kbEditNote, kbRenameNote) for explicit save/edit requests."
                } else {
                    "for personal Knowledge Base notes."
                }
                append("- Personal Notes: Use read tools (kbSearch, kbList, kbReadNote) $writeHint\n")
            }
            if (GatedTool.DATE_TIME in gatedTools) {
                append("- Clock Time: Call getDateTime if you need the exact current clock time.\n")
            }
            if (GatedTool.CONTACTS in gatedTools) {
                append("- Contacts & Messaging: Call searchContacts, sendTextMessage, or composeEmail. Confirm before sending.\n")
            }
            if (GatedTool.PHONE in gatedTools) {
                append("- Phone & Reminders: Call addReminder, setAlarm, setTimer, or calendarAdd. Check getDateTime first.\n")
            }
            if (GatedTool.IMAGE_GEN in gatedTools) {
                append("- Image Generation: Call requestImageGeneration with a descriptive visual prompt.\n")
            }
            if (GatedTool.MUSIC_GEN in gatedTools) {
                append("- Music Studio: Call generateMusicLoop with style and tempo.\n")
            }
            if (GatedTool.DOCS_OCR in gatedTools) {
                append("- Attached Documents & OCR: Call readDocument, searchDocumentText, or extractTextFromImage.\n")
            }
            if (GatedTool.KIWIX_READ_ARTICLE in gatedTools) {
                append("- Offline Library Reader: Call readKiwixArticle(number) to read the requested article.\n")
            }
            if (GatedTool.ESTIMATOR in gatedTools) {
                append("- Cost Estimator (launch/review only): Call startEstimatorBrief(projectName, brief) to prefill a new brief, or openEstimateReview(projectQuery) to view an existing estimate. You cannot approve scope or send customer copies.\n")
            }
        }
    }

    fun buildContinuityCue(earlierMessageCount: Int): String =
        if (earlierMessageCount > 0) {
            "\n\n[Ongoing conversation ($earlierMessageCount earlier messages) — continue directly from the last message.]"
        } else {
            ""
        }

    fun assemble(
        basePrompt: String = DEFAULT_SYSTEM_PROMPT,
        todayStr: String = "",
        gatedTools: Set<GatedTool> = emptySet(),
        includeClarifyHint: Boolean = true,
        summary: String = "",
        sessionNotes: String = "",
        extraSystemContext: String = "",
        earlierMessageCount: Int = 0,
        responseBudgetTokens: Int = 0,
        budgetMode: ResponseBudgetPolicy.BudgetMode = ResponseBudgetPolicy.BudgetMode.ASSISTANT_CHAT
    ): String = buildString {
        append(basePrompt.ifBlank { DEFAULT_SYSTEM_PROMPT })
        append(
            buildTurnToolsBlock(
                todayStr = todayStr,
                gatedTools = gatedTools,
                includeClarifyHint = includeClarifyHint,
                hasSessionOverrides = sessionNotes.contains("[OVERRIDE]", ignoreCase = true),
                responseBudgetTokens = responseBudgetTokens,
                budgetMode = budgetMode
            )
        )
        if (summary.isNotBlank()) {
            append("\n\n=== EARLIER IN THIS CONVERSATION (summary) ===\n")
            append(summary.trim())
        }
        if (sessionNotes.isNotBlank()) {
            append("\n\n=== SESSION FACTS (from the user) ===\n")
            append(sessionNotes.trim())
        }
        if (extraSystemContext.isNotBlank()) {
            append("\n\n")
            append(extraSystemContext.trim())
        }
        append(buildContinuityCue(earlierMessageCount))
    }
}
