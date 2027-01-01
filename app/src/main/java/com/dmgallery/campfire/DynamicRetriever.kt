package com.dmgallery.campfire

import java.util.Locale

/**
 * Pure text-filtering and truncation utilities retained after replacing pre-turn dynamic
 * web/Kiwix/IRC retrieval with [com.dmgallery.campfire.search.UnifiedSearchRouter].
 *
 * Pre-turn web, Kiwix, and IRC retrieval no longer live here — all assistant search flows
 * through the single unified search router.
 */
object DynamicRetriever {

    const val WEB_KIWIX_MAX_CHARS = 2000

    private val GREETING_OR_ACK_REGEX = Regex(
        """(?i)^(?:hi|hello|hey|yo|sup|howdy|good\s+(?:morning|afternoon|evening)|thanks|thank\s+you|thx|ty|ok|okay|k|cool|nice|got\s+it|sounds\s+good|makes\s+sense|sure|yes|yeah|yep|nope|no|alright|great|awesome|perfect|bye|goodbye|see\s+ya)[!.,?\s]*$"""
    )

    private val CREATIVE_OR_CHAT_REGEX = Regex(
        """(?i)^(?:tell\s+me\s+a\s+joke|write\s+(?:a\s+)?(?:poem|story|haiku|song|limerick|rap|dialogue)|pretend\s+you|roleplay|act\s+as\s+a\s+pirate|brainstorm\s+names)\b"""
    )

    private val HEADER_QUESTION_REGEX = Regex(
        """(?i)\b(?:header|headers|lintel|jack\s+stud|king\s+stud|2x6|2x8|2x10|2x12|snow\s+load|bearing\s+wall|opening\s+span)\b"""
    )

    private val PUSHBACK_META_WORDS = setOf(
        "still", "basic", "basics", "specific", "specifics", "generic", "vague", "more",
        "detail", "details", "detailed", "technical", "deeper", "dig", "actual", "exact", "real",
        "homeowner", "beginner", "wrong", "sure", "double", "search", "websearch", "online", "google",
        "look", "guessing", "answer", "didnt", "didn't", "thats", "that's", "youre", "you're",
        "topic", "skip"
    )

    private val FALLBACK_STOPWORDS = setOf(
        "a", "an", "the", "and", "or", "but", "if", "in", "on", "at", "to", "for", "of", "with", "by",
        "from", "as", "into", "about", "like", "over", "under", "between", "through", "before", "after",
        "i", "me", "my", "mine", "we", "us", "our", "you", "your", "he", "him", "his", "she", "her", "hers",
        "it", "its", "they", "them", "their", "this", "that", "these", "those", "there", "here",
        "is", "are", "was", "were", "be", "been", "being", "am", "do", "does", "did", "have", "has", "had",
        "can", "could", "should", "would", "will", "shall", "may", "might", "must",
        "what", "whats", "which", "who", "where", "when", "why", "how",
        "just", "really", "very", "some", "any", "all", "get", "got", "go", "going", "went",
        "please", "help", "tell", "explain", "know", "think", "want", "need", "use", "using", "used",
        "guy", "thing", "stuff", "something", "anything", "everything"
    )

    fun shouldSkipRetrieval(userMessage: String): Boolean {
        val trimmed = userMessage.trim()
        if (trimmed.length < 4) return true
        if (GREETING_OR_ACK_REGEX.matches(trimmed)) return true
        if (CREATIVE_OR_CHAT_REGEX.containsMatchIn(trimmed)) return true
        if (ToolGate.isPureDeviceOrMediaCommand(trimmed)) return true
        return false
    }

    /**
     * Deterministic local header-check helper: runs ONLY when the CURRENT user message itself
     * asks about headers/framing (never triggered solely by stale sessionNotes on unrelated turns).
     */
    fun computeHeaderCheckIfRelevant(userMessage: String, sessionNotes: String): String? {
        if (!HEADER_QUESTION_REGEX.containsMatchIn(userMessage)) return null
        val params = HeaderCheckCalculator.extractFromFacts(sessionNotes, userMessage) ?: return null
        return HeaderCheckCalculator.check(params)
    }

    fun extractPushbackFallbackQuery(
        userMessage: String,
        recentContext: String,
        sessionNotes: String = ""
    ): String {
        val combined = listOf(recentContext, sessionNotes, userMessage)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val tokens = combined
            .replace(Regex("""[^A-Za-z0-9.\-/'"]"""), " ")
            .split(Regex("\\s+"))
            .map { it.trim('.', ',', '?', '!', ':', ';', '\'', '"') }
            .filter { token ->
                val lower = token.lowercase(Locale.ROOT)
                token.length >= 2 && lower !in FALLBACK_STOPWORDS && lower !in PUSHBACK_META_WORDS
            }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(8)
        return tokens.joinToString(" ").trim()
    }

    fun extractFallbackQuery(userMessage: String): String {
        val tokens = userMessage
            .replace(Regex("""[^A-Za-z0-9.\-/'"]"""), " ")
            .split(Regex("\\s+"))
            .map { it.trim('.', ',', '?', '!', ':', ';', '\'', '"') }
            .filter { token ->
                val lower = token.lowercase(Locale.ROOT)
                token.length >= 2 && lower !in FALLBACK_STOPWORDS
            }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(7)
        return tokens.joinToString(" ").trim()
    }

    /**
     * Truncates prose text on paragraph/line boundaries within [maxChars].
     */
    fun truncateParagraphSafe(text: String, maxChars: Int = WEB_KIWIX_MAX_CHARS): String {
        val trimmed = text.trim()
        if (trimmed.length <= maxChars) return trimmed
        if (maxChars <= 0) return ""

        val paragraphs = trimmed.split(Regex("\n\\s*\n"))
        val sb = StringBuilder()
        for (p in paragraphs) {
            val cleanP = p.trim()
            if (cleanP.isEmpty()) continue
            val sep = if (sb.isEmpty()) 0 else 2
            if (sb.length + sep + cleanP.length <= maxChars) {
                if (sb.isNotEmpty()) sb.append("\n\n")
                sb.append(cleanP)
            } else {
                if (sb.isEmpty()) {
                    val cut = cleanP.lastIndexOf('\n', maxChars).takeIf { it > maxChars / 2 }
                        ?: cleanP.lastIndexOf(". ", maxChars).takeIf { it > maxChars / 2 }?.plus(1)
                        ?: cleanP.lastIndexOf(' ', maxChars).takeIf { it > maxChars / 2 }
                        ?: maxChars
                    sb.append(cleanP.take(cut).trimEnd())
                }
                break
            }
        }
        return sb.toString().trimEnd()
    }
}
