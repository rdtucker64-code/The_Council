package com.dmgallery.campfire

import java.util.Locale

enum class ToolCallStatus {
    OK,
    EMPTY,
    ERROR
}

data class ToolOutcome(
    val toolName: String,
    val status: ToolCallStatus,
    val summary: String = ""
)

data class GuardVerdict(
    val shouldRetry: Boolean,
    val reason: String,
    val structural: Boolean,
    val failedToolName: String? = null
)

/**
 * Evaluates a general-chat assistant turn for tool failures or apology deflections.
 *
 * Detection order:
 * 1. Structural signals first (thrown exception, malformed tool call tokens left in raw output,
 *    EMPTY/ERROR tool outcomes, or blank reply after tool execution).
 * 2. String-based apology/deflection check second, ONLY when no structural signal fired
 *    and the reply is short (< 300 chars). A long substantive answer is never flagged by strings.
 */
object ChatReplyGuard {

    const val SHORT_REPLY_THRESHOLD = 300

    private val MALFORMED_TOOL_PATTERNS = listOf(
        Regex("""<\|tool_call>""", RegexOption.IGNORE_CASE),
        Regex("""<\|observation>""", RegexOption.IGNORE_CASE),
        Regex("""<\|>"""),
        Regex("""^\s*\{\s*"(?:name|tool|function)"\s*:""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)),
        Regex("""\bcall:[a-zA-Z0-9_]+\s*\{""", RegexOption.IGNORE_CASE)
    )

    private val APOLOGY_DEFLECTION_PATTERNS = listOf(
        Regex("""\btrouble\s+with\s+(?:that|this|the)\s+tool\b""", RegexOption.IGNORE_CASE),
        Regex("""\btool\s+right\s+now\b""", RegexOption.IGNORE_CASE),
        Regex("""\bunable\s+to\s+access\s+(?:that|this|the)?\s*tool\b""", RegexOption.IGNORE_CASE),
        Regex("""\bhaving\s+(?:a\s+little\s+)?trouble\s+(?:using|accessing|calling|running)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bfailed\s+to\s+parse\s+tool\b""", RegexOption.IGNORE_CASE),
        Regex("""\btool\s+(?:call\s+)?failed\b""", RegexOption.IGNORE_CASE),
        Regex("""\bcould(?:n't|\s+not)\s+(?:run|execute|use|call)\s+(?:that|this|the)\s+tool\b""", RegexOption.IGNORE_CASE),
        Regex("""\bcan\s+i\s+help\s+you\s+with\s+this\s+using\b""", RegexOption.IGNORE_CASE),
        Regex("""\bwould\s+you\s+like\s+me\s+to\s+(?:look\s+up|search|check|use)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bi(?:'m|\s+am)\s+sorry[,.]?\s+i(?:'m|\s+am)\s+(?:having|unable|not\s+able)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bno\s+access\s+to\s+(?:a\s+|the\s+)?(?:web\s*search|search(?:\s+tool)?|internet|live\s+web)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bdon'?t\s+have\s+(?:access\s+to\s+)?(?:a\s+|the\s+)?(?:web\s*search|search\s+tool|internet\s+access|live\s+web)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bcannot\s+(?:access|search)\s+the\s+(?:web|internet)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bcan'?t\s+(?:access|search)\s+the\s+(?:web|internet)\b""", RegexOption.IGNORE_CASE)
    )

    // Item 2: Live search disclaimers observed on force-routed turns — checked in the opening
    // 400 characters of ANY reply (even if the reply continues past SHORT_REPLY_THRESHOLD).
    private val SEARCH_DISCLAIMER_PATTERNS = listOf(
        Regex("""\bcan(?:'t|not)\s+(?:perform|do|run)\s+a\s+web\s*search(?:\s+directly)?\b""", RegexOption.IGNORE_CASE),
        Regex("""\bonly\s+have\s+access\s+to\s+(?:the\s+)?provided\s+reference\s+data\b""", RegexOption.IGNORE_CASE),
        Regex("""\bdon'?t\s+have\s+access\s+to\s+(?:a\s+|the\s+)?(?:kiwix|web\s*search|search\s+tool|internet|live\s+web)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bno\s+search\s+tool(?:\s+or\s+specific\s+endpoint)?\s+was\s+provided\b""", RegexOption.IGNORE_CASE),
        Regex("""\bno\s+access\s+to\s+(?:a\s+|the\s+)?(?:kiwix|web\s*search|search(?:\s+tool)?|internet|live\s+web)\b""", RegexOption.IGNORE_CASE)
    )

    fun classifyToolResult(toolName: String, result: String): ToolOutcome {
        val trimmed = result.trim()
        if (trimmed.isBlank()) {
            return ToolOutcome(toolName, ToolCallStatus.EMPTY, "")
        }
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower.startsWith("awaiting_user_approval:") ||
            lower.startsWith("permission_required:") ||
            lower.startsWith("android_limitation:") ||
            lower.startsWith("approval gate unavailable:") ||
            lower.startsWith("duplicate phone number:") ||
            lower.startsWith("search · ") ||
            lower.startsWith("search: disabled") ||
            lower.startsWith("<<<reference_data>>>") ||
            lower.contains("no matching results were found across available sources")
        ) {
            return ToolOutcome(toolName, ToolCallStatus.OK, trimmed.take(400))
        }
        val isError = lower.startsWith("error:") ||
                lower.contains(" search error:") ||
                lower.startsWith("could not ") ||
                lower.startsWith("web search unavailable") ||
                lower.startsWith("kiwix search error:") ||
                lower.startsWith("code book search error:") ||
                lower.contains("failed:") ||
                lower.contains("invalid expression")
        if (isError) {
            return ToolOutcome(toolName, ToolCallStatus.ERROR, trimmed.take(160))
        }
        val isEmpty = lower.startsWith("no search results found") ||
                lower.startsWith("no articles found") ||
                lower.startsWith("no irc code sections found") ||
                lower.startsWith("no information found") ||
                lower.startsWith("no zim archives available") ||
                lower.startsWith("no irc / building code zim") ||
                lower.startsWith("no notes found") ||
                lower.startsWith("no contacts found") ||
                lower.startsWith("no matching ") ||
                lower.startsWith("no article with that number") ||
                lower.contains("is not available.")
        if (isEmpty) {
            return ToolOutcome(toolName, ToolCallStatus.EMPTY, trimmed.take(160))
        }
        return ToolOutcome(toolName, ToolCallStatus.OK, trimmed.take(400))
    }

    fun hasMalformedToolArtifacts(rawReply: String): Boolean {
        if (rawReply.isBlank()) return false
        return MALFORMED_TOOL_PATTERNS.any { it.containsMatchIn(rawReply) }
    }

    fun matchesSearchDisclaimer(cleanReply: String): Boolean {
        val opening = cleanReply.trim().take(400)
        if (opening.isEmpty()) return false
        return SEARCH_DISCLAIMER_PATTERNS.any { it.containsMatchIn(opening) }
    }

    fun matchesApologyOrDeflection(cleanReply: String): Boolean {
        val trimmed = cleanReply.trim()
        if (trimmed.isEmpty()) return false
        if (matchesSearchDisclaimer(trimmed)) return true
        if (trimmed.length >= SHORT_REPLY_THRESHOLD) return false
        return APOLOGY_DEFLECTION_PATTERNS.any { it.containsMatchIn(trimmed) }
    }

    fun evaluate(
        rawReply: String,
        cleanReply: String,
        thrownException: Throwable? = null,
        toolOutcomes: List<ToolOutcome> = emptyList(),
        toolsWereAttached: Boolean = false
    ): GuardVerdict {
        // 1. Structural: exception during generation or tool parsing
        if (thrownException != null) {
            val msg = thrownException.message.orEmpty()
            val isToolError = msg.contains("tool", ignoreCase = true) ||
                    msg.contains("parse", ignoreCase = true) ||
                    msg.contains("function", ignoreCase = true)
            val failedTool = toolOutcomes.lastOrNull { it.status != ToolCallStatus.OK }?.toolName ?: "tool_parse"
            return GuardVerdict(
                shouldRetry = true,
                reason = if (isToolError) "Tool call exception: ${msg.take(80)}" else "Generation exception: ${msg.take(80)}",
                structural = true,
                failedToolName = failedTool
            )
        }

        // 2. Structural: malformed tool call tokens left in raw reply
        if (hasMalformedToolArtifacts(rawReply)) {
            val failedTool = toolOutcomes.lastOrNull { it.status != ToolCallStatus.OK }?.toolName ?: "tool_format"
            return GuardVerdict(
                shouldRetry = true,
                reason = "Malformed tool call artifact in output",
                structural = true,
                failedToolName = failedTool
            )
        }

        // 3. Structural: tool ERROR/EMPTY — in parallel batches, allow partial success if at least one tool succeeded and reply is non-blank
        val failedOutcome = toolOutcomes.firstOrNull {
            it.status == ToolCallStatus.ERROR || it.status == ToolCallStatus.EMPTY
        }
        val hasAnyOk = toolOutcomes.any { it.status == ToolCallStatus.OK }
        if (failedOutcome != null && (!hasAnyOk || cleanReply.isBlank())) {
            return GuardVerdict(
                shouldRetry = true,
                reason = "Tool '${failedOutcome.toolName}' returned ${failedOutcome.status.name}",
                structural = true,
                failedToolName = failedOutcome.toolName
            )
        }

        // 4. Structural: blank visible reply (e.g. model called tool or emitted only thought then stopped)
        if (cleanReply.isBlank() && (toolOutcomes.isNotEmpty() || toolsWereAttached)) {
            val lastTool = toolOutcomes.lastOrNull()?.toolName ?: "empty_reply"
            return GuardVerdict(
                shouldRetry = true,
                reason = "Empty reply after turn",
                structural = true,
                failedToolName = lastTool
            )
        }

        // 5. Secondary (string-based): short apology / tool deflection only
        if (matchesApologyOrDeflection(cleanReply)) {
            val failedTool = toolOutcomes.lastOrNull()?.toolName ?: "tool_apology"
            return GuardVerdict(
                shouldRetry = true,
                reason = "Short apology or deflection detected",
                structural = false,
                failedToolName = failedTool
            )
        }

        return GuardVerdict(shouldRetry = false, reason = "ok", structural = false)
    }

    fun buildRecoveryDirective(okOutcomes: List<ToolOutcome>): String = buildString {
        if (okOutcomes.isNotEmpty()) {
            append("\n\n=== COMPLETED TOOL RESULTS ===\n")
            okOutcomes.forEach { out ->
                append("- ${out.toolName}: ${out.summary}\n")
            }
        }
        append("\n\nAnswer naturally using the reference context and what you already know. ")
        append("If a figure is uncertain, just say so in plain words.")
    }
}
