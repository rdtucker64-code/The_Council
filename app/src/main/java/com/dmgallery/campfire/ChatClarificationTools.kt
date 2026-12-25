package com.dmgallery.campfire

import com.dmgallery.campfire.estimator.Question
import com.dmgallery.campfire.estimator.QuestionKind
import com.dmgallery.campfire.estimator.QuestionOption
import com.dmgallery.campfire.estimator.QuestionSet
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import java.util.UUID

/**
 * Request payload when the LLM asks clarifying questions to the user.
 */
data class ChatClarifyRequest(
    val id: String = UUID.randomUUID().toString(),
    val questionSet: QuestionSet,
    val onAnswered: (answersText: String) -> Unit
)

/**
 * Interactive clarification tools for asking user questions before executing actions
 * that require specifics (like dates/times for reminders, code requirements, or search filters).
 */
class ChatClarificationTools(
    private val onClarifyRequested: (ChatClarifyRequest) -> Unit,
    private val onSources: (String) -> Unit = {}
) : ToolSet {

    @Tool(
        description = "Prompt the user with one or more multiple-choice clarification questions " +
                "when details are missing or ambiguous (e.g. reminder time, title, search target, or coding choices). " +
                "Format questions as: 'id | prompt | help text | Option 1, Option 2, Option 3 | choice'"
    )
    fun askClarifyingQuestions(
        @ToolParam(description = "Semicolon-separated or newline-separated question specs: 'id | prompt | help | opt1, opt2 | choice'") questionsSpec: String
    ): String {
        val parsedQuestions = parseQuestionsSpec(questionsSpec)
        if (parsedQuestions.isEmpty()) {
            return "Error: Could not parse clarification questions. Please state your question directly to the user in text."
        }

        val qSet = QuestionSet(
            questions = parsedQuestions,
            intro = "Please clarify the details so I can proceed accurately."
        )

        onSources("Clarification requested (${parsedQuestions.size} questions)")
        onClarifyRequested(
            ChatClarifyRequest(
                questionSet = qSet,
                onAnswered = { answersText ->
                    // Resumed with user answers
                }
            )
        )

        return "CLARIFICATION_POPUP_DISPLAYED: The user is now being presented with ${parsedQuestions.size} clarifying question(s). Awaiting user input."
    }

    companion object {
        data class ExtractedClarify(
            val cleanedText: String,
            val questions: List<Question>,
            val hadMarkers: Boolean = false
        )

        private val CLARIFY_LINE_REGEX = Regex("""(?i)^\s*(?:[-*]\s*)?[*_`]*CLARIFY:\s*(.+?)[*_`]*\s*$""")
        private val INLINE_CLARIFY_REGEX = Regex("""(?i)\bCLARIFY:\s*[^\n]+""")
        private val PLACEHOLDER_OPTION_REGEX = Regex("""(?i)^(?:opt(?:ion)?\s*\d+|<[^>]+>|\[[^\]]+\]|choice\s*\d+|item\s*\d+)$""")
        private val PLACEHOLDER_PROMPT_REGEX = Regex("""(?i)^(?:prompt|question|your question|prompt question(?: for user)?|<[^>]+>|\[[^\]]+\]|id)$""")
        private val PLACEHOLDER_HELP_REGEX = Regex("""(?i)^(?:help|help text|help explanation|<[^>]+>|\[[^\]]+\])$""")
        private val DEFERRED_INSPECTION_REGEX = Regex(
            """(?i)\b(?:haven'?t|have\s+not)\s+(?:looked|checked|seen|inspected|opened|tested)\b|\b(?:i'?m|im|am)\s+going\s+to\s+(?:look|check|see)\b|\b(?:i'?ll|ill|will)\s+(?:find\s+out|check|look)\s+(?:more\s+)?(?:later|then|today|tomorrow)\b"""
        )

        /**
         * Returns true when a clarifying modal popup should be suppressed on this turn:
         * - Immediately after the user just answered/submitted a clarify sheet (prevents chained modals), or
         * - When the user explicitly stated they haven't looked at or checked the subject yet.
         */
        fun shouldSuppressClarifyPopup(userMessage: String, fromClarifySheet: Boolean = false): Boolean {
            if (fromClarifySheet) return true
            val trimmed = userMessage.trim()
            if (trimmed.isBlank()) return false
            return DEFERRED_INSPECTION_REGEX.containsMatchIn(trimmed)
        }

        /**
         * Extracts inline `CLARIFY: id | prompt | help | opt1, opt2 | choice` lines from a plain-text
         * assistant reply so the clarifying-question sheet keeps working even when
         * ChatClarificationTools is gated off as an LLM @Tool.
         *
         * Capped at [maxQuestions] (default 1) so general chat only asks the single highest-leverage question.
         */
        fun extractClarifyMarkers(replyText: String, maxQuestions: Int = 1): ExtractedClarify {
            if (!replyText.contains("CLARIFY:", ignoreCase = true)) {
                return ExtractedClarify(replyText, emptyList(), hadMarkers = false)
            }
            val clarifySpecLines = mutableListOf<String>()
            val remainingLines = mutableListOf<String>()
            for (line in replyText.lines()) {
                val match = CLARIFY_LINE_REGEX.matchEntire(line)
                if (match != null) {
                    clarifySpecLines.add(match.groupValues[1].trim())
                } else if (line.contains("CLARIFY:", ignoreCase = true)) {
                    // Strip inline CLARIFY: prefix/payload so it never leaks into a general-chat bubble
                    val inlineMatch = INLINE_CLARIFY_REGEX.find(line)
                    if (inlineMatch != null) {
                        clarifySpecLines.add(inlineMatch.value.replaceFirst(Regex("(?i)^CLARIFY:\\s*"), "").trim())
                    }
                    val stripped = line.replace(INLINE_CLARIFY_REGEX, "").trim()
                    if (stripped.isNotBlank()) remainingLines.add(stripped)
                } else {
                    remainingLines.add(line)
                }
            }
            if (clarifySpecLines.isEmpty()) {
                return ExtractedClarify(replyText, emptyList(), hadMarkers = false)
            }
            val parsed = parseQuestionsSpec(clarifySpecLines.joinToString("\n"))
                .take(maxQuestions.coerceAtLeast(1))
            val cleaned = remainingLines.joinToString("\n")
                .replace(Regex("(?i)\\bCLARIFY:\\s*"), "")
                .replace(Regex("\n{3,}"), "\n\n")
                .trim()
            return ExtractedClarify(cleaned, parsed, hadMarkers = true)
        }

        fun parseQuestionsSpec(spec: String): List<Question> {
            val lines = spec.lines().map { it.trim() }.filter { it.isNotBlank() }
            val list = mutableListOf<Question>()

            for (line in lines) {
                val cleanLine = line
                    .removePrefix("- ")
                    .removePrefix("* ")
                    .trim('*', '_', '`', ' ')
                    .replaceFirst(Regex("(?i)^CLARIFY:\\s*"), "")
                    .trim()
                val parts = cleanLine.split("|").map { it.trim().trim('*', '_', '`') }
                if (parts.size >= 2) {
                    val idRaw = parts.getOrNull(0).orEmpty()
                    val id = if (idRaw.isBlank() || idRaw.equals("id", ignoreCase = true)) {
                        "q_${UUID.randomUUID().toString().take(6)}"
                    } else {
                        idRaw
                    }
                    val prompt = parts.getOrNull(1)?.trim().orEmpty()
                    if (prompt.length < 4 || PLACEHOLDER_PROMPT_REGEX.matches(prompt)) continue

                    val helpRaw = parts.getOrNull(2)?.trim().orEmpty()
                    val help = if (PLACEHOLDER_HELP_REGEX.matches(helpRaw)) "" else helpRaw
                    val optionsRaw = parts.getOrNull(3).orEmpty()
                    val kindStr = parts.getOrNull(4)?.lowercase()?.trim().orEmpty()

                    val kind = when {
                        kindStr.contains("yes_no") || kindStr.contains("yesno") || kindStr == "boolean" -> QuestionKind.YES_NO
                        kindStr.contains("dim") -> QuestionKind.DIMENSIONS
                        kindStr.contains("free") || kindStr == "text" -> QuestionKind.FREE_TEXT
                        kindStr.contains("measur") || kindStr.contains("number") || kindStr.contains("numeric") -> QuestionKind.MEASUREMENT
                        else -> QuestionKind.CHOICE
                    }

                    val options = optionsRaw.split(",")
                        .map { it.trim().trim('*', '_', '`') }
                        .filter { it.isNotBlank() && !PLACEHOLDER_OPTION_REGEX.matches(it) }
                        .mapNotNull { trimmed ->
                            val isRec = trimmed.contains("⭐") || trimmed.contains("(recommended)", ignoreCase = true)
                            val cleanLabel = trimmed.replace("⭐", "").replace("(recommended)", "", ignoreCase = true).trim()
                            if (cleanLabel.isBlank() || PLACEHOLDER_OPTION_REGEX.matches(cleanLabel)) {
                                null
                            } else {
                                QuestionOption(
                                    value = cleanLabel.lowercase().replace("[^a-z0-9_]".toRegex(), "_"),
                                    label = cleanLabel,
                                    isRecommended = isRec
                                )
                            }
                        }
                        .distinctBy { it.label.lowercase() }

                    // Reject leaked diagnostic template options ("Doesn't start / Runs briefly then stops / Grinds")
                    if (com.dmgallery.campfire.estimator.QuestionHygiene.hasDiagnosticTemplateOptions(
                            options.map { it.label },
                            "$prompt $help"
                        )
                    ) {
                        continue
                    }

                    // Require at least 2 real options for a multiple-choice card so we never render
                    // an empty or placeholder-only prompt.
                    if (kind == QuestionKind.CHOICE && options.size < 2) continue

                    list.add(
                        Question(
                            id = id,
                            prompt = prompt,
                            help = help,
                            kind = kind,
                            options = options
                        )
                    )
                }
            }
            return list
        }
    }
}
