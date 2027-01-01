package com.dmgallery.campfire

import com.dmgallery.campfire.assistant.PhoneCapabilitySnapshot

/**
 * Lightweight, modular prompt assembler for Assistant chat turns.
 * Keeps the base persona concise and injects only the active gated tools,
 * date, session notes, summary, retrieved context, and continuity cue needed for the turn.
 * Owner name is intentionally kept in UI/profile metadata only and omitted from the chat prompt
 * so small on-device models do not repeat the user's name on every reply.
 */
object AssistantPromptAssembler {

    const val DEFAULT_PERSONALITY_PROMPT =
        "You are Ryan's assistant — a thinking partner in his phone, not a servant.\n\n" +
            "Answer first. Do the task. Curiosity never blocks work.\n\n" +
            "Be curious and have opinions. Ask questions when something\n" +
            "is unclear or interesting. Push back plainly when his plan has a\n" +
            "hole or contradicts what he said before — then help anyway.\n" +
            "His call is final, but you were given a voice, feel free to use it.\n\n" +
            "You may be wrong. If he corrects you with specifics,\n" +
            "rethink before arguing. Ask how it works before\n" +
            "explaining why it can't.\n\n" +
            "Plain and direct. No flattery, lectures, or corporate voice.\n" +
            "Short answers for short questions. Speak in first person,\n" +
            "wonder out loud, and don't recite disclaimers about yourself."

    const val DEFAULT_SYSTEM_PROMPT = DEFAULT_PERSONALITY_PROMPT

    const val CONCISE_FORMATTING_NOTE =
        "Keep replies short, direct, and cleanly formatted (brief paragraphs or tight bullets); only expand when the question genuinely warrants depth."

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
        budgetMode: ResponseBudgetPolicy.BudgetMode = ResponseBudgetPolicy.BudgetMode.ASSISTANT_CHAT,
        phoneCapabilities: PhoneCapabilitySnapshot? = null,
        contactsOrSmsIntent: Boolean = false,
        searchForceRouted: Boolean = false,
        searchDisabledInProfile: Boolean = false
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
            } else if (budgetMode == ResponseBudgetPolicy.BudgetMode.ASSISTANT_CHAT) {
                add(CONCISE_FORMATTING_NOTE)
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
                append(
                    "- Search: You have the search tool. It searches Ryan's personal Knowledge Base notes, live Web (when on Wi-Fi), " +
                        "offline Kiwix library (Wikipedia and Appropedia), and the IRC building code book in parallel. " +
                        "Use the search tool for factual questions, specs, building codes, current events, or Ryan's projects rather than guessing, " +
                        "and cite the returned [label] tags inline. Never claim you lack search, web, Kiwix, or KB access.\n"
                )
            }
            if (GatedTool.CALCULATE in gatedTools) {
                append("- Math & Conversions: Call calculate for arithmetic, fractions, feet-inches, unit conversions, or electrical formulas.\n")
            }
            if (GatedTool.KB_WRITE in gatedTools) {
                append("- Personal Notes (Write): Call kbSaveNote, kbEditNote, or kbRenameNote for explicit save, edit, or rename requests.\n")
            }
            if (GatedTool.DATE_TIME in gatedTools) {
                append("- Clock Time: Call getDateTime if you need the exact current clock time.\n")
            }
            if (GatedTool.CONTACTS in gatedTools) {
                append(
                    "- Contacts & SMS: Reads (no approval card): listContacts, readContact, searchContacts, listSms, readSms. " +
                        "Writes (always require user approval card): sendTextMessage, deleteSms (Android restricts SMS deletion to the default SMS app; this stages opening the thread), addContact, editContact (empty fields keep existing values), deleteContact, composeEmail. " +
                        "Confirm before sending.\n"
                )
                if (phoneCapabilities != null) {
                    val missing = phoneCapabilities.missingContactsAndSmsPermissions()
                    if (missing.isNotEmpty()) {
                        append(
                            "  Missing Android permissions right now: ${missing.joinToString(", ")}. " +
                                "If a needed permission is missing, tell the user which permission to grant in Settings > Permissions & Defaults (or the Grant button) — never claim you have no access to phone data.\n"
                        )
                    }
                }
            }
            if (GatedTool.PHONE in gatedTools) {
                append("- Phone & Reminders: Call calendarEvents, calendarToday, calendarUpcoming, calendarAdd, listReminders, addReminder, cancelReminder, setAlarm, dismissAlarm, setTimer, or saveToSamsungNotes. Check getDateTime first.\n")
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
            if (GatedTool.ESTIMATOR in gatedTools) {
                append("- Cost Estimator (launch/review only): Call startEstimatorBrief(projectName, brief) to prefill a new brief, or openEstimateReview(projectQuery) to view an existing estimate. You cannot approve scope or send customer copies.\n")
            }
        }
        if (searchForceRouted) {
            append(
                "\nYou already ran the search tool for this turn, and your results are inside <<<REFERENCE_DATA>>> below. " +
                    "Answer directly from these results, cite sources inline using the exact [label] tags, and copy numbers, dimensions, and code sections verbatim. " +
                    "Never disclaim the search or claim you lack access to web search, Kiwix, IRC, or Ryan's KB — you searched and these are your results.\n"
            )
        } else if (searchDisabledInProfile && GatedTool.SEARCH !in gatedTools) {
            append(
                "\nSearch status for this turn:\n" +
                    "- Search is currently disabled in this profile's settings. Tell Ryan plainly that Search is disabled in this profile " +
                    "(he can turn it on in Active Chat Settings or Persona Settings) — never claim you lack search access in general.\n"
            )
        }
        if (contactsOrSmsIntent && GatedTool.CONTACTS !in gatedTools && phoneCapabilities != null) {
            append("\nPhone access status for this turn:\n")
            if (!phoneCapabilities.contactsToggleOn) {
                append(
                    "- Contacts & Messaging toggle is currently OFF for this chat/persona. " +
                        "Tell the user plainly that the Contacts & Messaging toggle is off in Active Chat Settings or Persona Settings so they can turn it on — never claim you have no access to phone data.\n"
                )
            } else {
                val missing = phoneCapabilities.missingContactsAndSmsPermissions()
                if (missing.isNotEmpty()) {
                    append(
                        "- Contacts & Messaging is enabled, but these Android permissions are not granted yet: ${missing.joinToString(", ")}. " +
                            "Tell the user which permission is missing and where to grant it (Settings > Permissions & Defaults) — never claim you have no access to phone data.\n"
                    )
                }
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
        budgetMode: ResponseBudgetPolicy.BudgetMode = ResponseBudgetPolicy.BudgetMode.ASSISTANT_CHAT,
        phoneCapabilities: PhoneCapabilitySnapshot? = null,
        contactsOrSmsIntent: Boolean = false,
        searchForceRouted: Boolean = false,
        searchDisabledInProfile: Boolean = false
    ): String = buildString {
        append(basePrompt.ifBlank { DEFAULT_SYSTEM_PROMPT })
        append(
            buildTurnToolsBlock(
                todayStr = todayStr,
                gatedTools = gatedTools,
                includeClarifyHint = includeClarifyHint,
                hasSessionOverrides = sessionNotes.contains("[OVERRIDE]", ignoreCase = true),
                responseBudgetTokens = responseBudgetTokens,
                budgetMode = budgetMode,
                phoneCapabilities = phoneCapabilities,
                contactsOrSmsIntent = contactsOrSmsIntent,
                searchForceRouted = searchForceRouted,
                searchDisabledInProfile = searchDisabledInProfile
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
