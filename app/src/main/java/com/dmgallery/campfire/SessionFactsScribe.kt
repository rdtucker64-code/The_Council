package com.dmgallery.campfire

import java.util.Locale

/**
 * Per-chat Session Facts Scribe (generalized "Job Notes" across all domains).
 *
 * Rules:
 * 1. Reads ONLY the user's message text (never assistant replies).
 * 2. Gated by a cheap Kotlin heuristic so small talk and pure factless questions cost 0 ms.
 * 3. [OVERRIDE] tags are applied ONLY by Kotlin (from explicit user override phrases or UI long-press),
 *    never trusted from the LLM output.
 * 4. Hallucinated-number verifier: drops any bullet containing a number, dimension, or code
 *    that does not appear verbatim in the user's message.
 * 5. Merge is strictly append-only, never rewriting existing lines.
 */
object SessionFactsScribe {

    const val OVERRIDE_TAG = "[OVERRIDE]"
    const val DEFAULT_MAX_BULLETS = 25
    const val DEFAULT_MAX_CHARS = 1200

    private val NUMBER_WITH_UNIT_REGEX = Regex(
        """(?i)\b\d+(?:\.\d+)?\s*(?:['"]|ft\b|feet\b|foot\b|in\b|inch(?:es)?\b|psf\b|psi\b|kpa\b|bar\b|mph\b|v\b|volts?\b|a\b|amps?\b|w\b|watts?\b|kw\b|hp\b|rpm\b|gal(?:lons?)?\b|oz\b|lbs?\b|pounds?\b|kg\b|mm\b|cm\b|m\b|acres?\b|sqft\b|sq\s*ft\b|ohms?\b|btu\b|o\.?c\.?\b|ply\b|plies\b|ga\b|awg\b|gb\b|tb\b|mb\b|ghz\b|mhz\b)"""
    )

    private val DIMENSION_REGEX = Regex(
        """(?i)\b\d+(?:\.\d+)?\s*x\s*\d+(?:\.\d+)?(?:\s*x\s*\d+(?:\.\d+)?)?\b|\b\d+\s+\d+/\d+\b|\b\d+/\d+\b"""
    )

    // Alphanumeric model / part / error / code tokens (e.g. P0302, 4C, E21, R602.7, U305, F150, 2018)
    private val MODEL_OR_CODE_REGEX = Regex(
        """\b(?:[A-Za-z]{1,4}\d{1,5}(?:\.\d+)*(?:[A-Za-z0-9\-]*)?|\d{1,4}[A-Za-z]{1,3}\d*(?:[A-Za-z0-9\-]*)?)\b"""
    )

    private val VERSION_REGEX = Regex(
        """(?i)\b(?:v\d+(?:\.\d+)+|(?:kotlin|java|python|node|android|ios|windows|ubuntu|room|gradle|api|sdk|irc|ibc|nec)\s+\d+(?:\.\d+)*)\b"""
    )

    private val PLACE_REGEX = Regex(
        """\b(?:in|at|near|from)\s+[A-Z][a-z]{2,}(?:\s+[A-Z][a-z]{2,})?\b"""
    )

    private val FIRST_PERSON_FACT_REGEX = Regex(
        """(?i)\b(?:i\s+(?:have|had|used|went\s+with|bought|installed|built|run|own|am\s+building|am\s+fixing|am\s+using|need\s+to\s+fit)|i'm\s+(?:building|fixing|working|running|using|planting|wiring|framing)|i've\s+(?:got|used|installed|built)|we're\s+(?:building|using|running)|we\s+(?:have|used|built)|my\s+(?:house|truck|car|tractor|engine|washer|dryer|fridge|dishwasher|furnace|pc|laptop|farm|field|barn|roof|wall|door|window|headers?|studs?|joists?|code|app|inspector|client|owner|boss)|it's\s+a\s+\w+|its\s+a\s+\w+|the\s+(?:building|house|barn|shop|engine|unit|wall|roof|opening|span|door|window|soil|field)\s+is|all\s+(?:the\s+)?(?:openings|windows|doors|studs|headers|walls)\s+(?:are|were)|he\s+(?:gave|told|wants)|they\s+(?:want|told|require|gave))\b"""
    )

    private val OVERRIDE_PHRASE_REGEX = Regex(
        """(?i)\b(?:(?:the\s+|my\s+|our\s+|local\s+)?inspector\s+(?:said|told\s+me|wants|requires?|allows?|approved|okayed|okay'd|said\s+to)|they\s+told\s+me|(?:the\s+|my\s+)?engineer\s+(?:said|told\s+me|requires?|wants|specified|spec'?d)|code\s+officer\s+(?:said|told\s+me|wants|requires?)|building\s+official\s+(?:said|told\s+me|wants|requires?)|(?:the\s+|my\s+)?(?:owner|client|customer)\s+(?:wants|requires?|insists?|said)|(?:the\s+)?(?:manual|spec\s+sheet|manufacturer|truss\s+drawing)\s+(?:says|requires?|calls\s+for)|(?:my|our|the)\s+(?:town|county|city|jurisdiction)\s+(?:requires?|allows?|uses?))\b"""
    )

    // Extracts numbers, mixed fractions, dimensions, and alphanumeric codes from a candidate bullet
    private val FACT_NUMERIC_OR_CODE_TOKEN_REGEX = Regex(
        """(?i)\b\d+\s+\d+/\d+\b|\b\d+(?:\.\d+)?\s*x\s*\d+(?:\.\d+)?(?:\s*x\s*\d+(?:\.\d+)?)?\b|\b\d+/\d+\b|\b[A-Za-z]{1,4}\d{1,5}(?:\.\d+)*(?:\([0-9A-Za-z]+\))?\b|\b\d{1,4}[A-Za-z]{1,3}\b|\b\d+(?:\.\d+)?\b"""
    )

    // Common English words that look like letter+digit only if misparsed; kept safe by requiring digits in regex above
    private val UNIT_SUFFIXES = setOf(
        "ft", "in", "mm", "cm", "m", "psf", "psi", "kpa", "bar", "mph",
        "v", "a", "w", "kw", "hp", "rpm", "gal", "oz", "lb", "lbs", "kg",
        "ga", "awg", "gb", "tb", "mb", "ghz", "mhz", "ply", "oc", "st", "nd", "rd", "th", "hr", "hrs", "min", "sec"
    )

    /**
     * Cheap Kotlin heuristic gate: decides whether a user message likely contains
     * concrete working facts worth running the scribe LLM pass on.
     */
    fun shouldRun(userMessage: String): Boolean {
        val trimmed = userMessage.trim()
        if (trimmed.length < 15) return false

        if (hasOverridePhrase(trimmed)) return true
        if (NUMBER_WITH_UNIT_REGEX.containsMatchIn(trimmed)) return true
        if (DIMENSION_REGEX.containsMatchIn(trimmed)) return true
        if (VERSION_REGEX.containsMatchIn(trimmed)) return true
        if (PLACE_REGEX.containsMatchIn(trimmed)) return true
        if (FIRST_PERSON_FACT_REGEX.containsMatchIn(trimmed)) return true

        // Check alphanumeric codes (excluding bare common numbers without context)
        val codeMatch = MODEL_OR_CODE_REGEX.find(trimmed)
        if (codeMatch != null) {
            val token = codeMatch.value
            val hasLetter = token.any { it.isLetter() }
            val hasDigit = token.any { it.isDigit() }
            if (hasLetter && hasDigit) return true
        }

        return false
    }

    /**
     * Deterministic check for user-stated override authority phrases.
     */
    fun hasOverridePhrase(userMessage: String): Boolean {
        return OVERRIDE_PHRASE_REGEX.containsMatchIn(userMessage)
    }

    /**
     * Builds the compact LLM prompt using ONLY the user's message (never assistant replies)
     * plus existing facts strictly for deduplication.
     */
    fun buildExtractionPrompt(userMessage: String, existingFacts: String): String = buildString {
        append("EXISTING FACTS:\n")
        append(existingFacts.trim().ifBlank { "(none)" })
        append("\n\nUSER MESSAGE:\n")
        append(userMessage.trim())
        append("\n\nList only new concrete facts (dimensions, materials, loads, models, error codes, versions, locations, constraints, rulings) not already in EXISTING FACTS.")
    }

    const val SCRIBE_SYSTEM_PROMPT =
        "Extract 0 to 4 short factual '- <fact>' lines directly from the user's message, copying numbers, fractions, dimensions, and codes verbatim. " +
                "Output NONE if there are no new concrete facts."

    /**
     * Parses raw LLM scribe output into clean bullets, stripping any model-emitted [OVERRIDE] tags,
     * verifying all numbers/dimensions/codes appear verbatim in [userMessage], and applying
     * [OVERRIDE] deterministically if and only if [hasOverridePhrase] matches [userMessage].
     */
    fun processScribeOutput(rawOutput: String, userMessage: String): List<String> {
        val rawBullets = parseRawBullets(rawOutput)
        if (rawBullets.isEmpty()) return emptyList()

        val verified = filterHallucinatedBullets(rawBullets, userMessage)
        if (verified.isEmpty()) return emptyList()

        val isOverride = hasOverridePhrase(userMessage)
        return verified.map { body ->
            if (isOverride) "- $OVERRIDE_TAG $body" else "- $body"
        }
    }

    /**
     * Extracts bullet bodies from raw LLM output and ALWAYS strips any LLM-emitted [OVERRIDE] tags.
     */
    fun parseRawBullets(rawOutput: String): List<String> {
        val cleaned = rawOutput
            .replace(Regex("```[a-zA-Z]*"), "")
            .replace("```", "")
            .trim()
        if (cleaned.isBlank() || cleaned.equals("NONE", ignoreCase = true)) return emptyList()

        val result = mutableListOf<String>()
        for (rawLine in cleaned.lines()) {
            var line = rawLine.trim()
            if (line.isBlank()) continue
            if (line.equals("NONE", ignoreCase = true) || line.equals("- NONE", ignoreCase = true)) continue
            if (!line.startsWith("-") && !line.startsWith("*") && !line.startsWith("•")) {
                // Allow a single plain line only if there's no prose wrapper
                if (line.contains(":") && line.length <= 120 && !line.endsWith("?")) {
                    // accept concise key: value fact
                } else {
                    continue
                }
            }
            line = line.removePrefix("-").removePrefix("*").removePrefix("•").trim()
            // Strip any model-emitted override markers; Kotlin owns [OVERRIDE]
            line = stripOverrideTag(line)
            if (line.length < 3) continue
            if (line.length > 140) line = line.take(140).trimEnd()
            result.add(line)
            if (result.size >= 5) break
        }
        return result
    }

    fun stripOverrideTag(text: String): String {
        return text
            .replace(Regex("""(?i)\[\s*override\s*\]\s*:?\s*"""), "")
            .replace(Regex("""(?i)^override\s*:\s*"""), "")
            .trim()
    }

    /**
     * Drops any bullet containing a number, dimension, fraction, or alphanumeric code
     * that does NOT appear verbatim in [userMessage].
     */
    fun filterHallucinatedBullets(bullets: List<String>, userMessage: String): List<String> {
        val userLower = userMessage.lowercase(Locale.ROOT)
        // Also prepare a version with normalized whitespace around fractions/dimensions for exact checks
        return bullets.filter { bullet ->
            val tokens = extractVerifiableTokens(bullet)
            tokens.all { token -> tokenAppearsVerbatim(token, userMessage, userLower) }
        }
    }

    internal fun extractVerifiableTokens(bullet: String): List<String> {
        val tokens = mutableListOf<String>()
        for (match in FACT_NUMERIC_OR_CODE_TOKEN_REGEX.findAll(bullet)) {
            val raw = match.value.trim()
            if (raw.isEmpty()) continue
            // If it's digits + common unit suffix like "4ft" or "50psf", verify the number part if the glued form isn't verbatim
            tokens.add(raw)
        }
        return tokens
    }

    private fun tokenAppearsVerbatim(token: String, userMessage: String, userLower: String): Boolean {
        val tokenLower = token.lowercase(Locale.ROOT)
        if (containsTokenWithBoundaries(userLower, tokenLower)) return true

        // Allow glued number+unit like "4ft" vs "4 ft" ONLY if the exact digits AND unit appear together verbatim
        // (e.g. user wrote "4ft" and bullet wrote "4 ft" -> the number token is "4" which matches "4" in "4ft";
        // conversely if user wrote "4 ft" and bullet wrote "4ft", check digit+unit adjacency).
        val digitUnitMatch = Regex("""^(\d+(?:\.\d+)?)([a-z]+)$""").matchEntire(tokenLower)
        if (digitUnitMatch != null && digitUnitMatch.groupValues[2] in UNIT_SUFFIXES) {
            val num = digitUnitMatch.groupValues[1]
            val unit = digitUnitMatch.groupValues[2]
            val spacedRegex = Regex("""(?<![\d.])${Regex.escape(num)}\s*${Regex.escape(unit)}(?![a-z])""")
            if (spacedRegex.containsMatchIn(userLower)) return true
        }

        return false
    }

    private fun containsTokenWithBoundaries(haystackLower: String, needleLower: String): Boolean {
        if (needleLower.isEmpty()) return true
        val startsWithDigit = needleLower.first().isDigit()
        val endsWithDigit = needleLower.last().isDigit()
        val startsWithWord = needleLower.first().isLetterOrDigit()
        val endsWithWord = needleLower.last().isLetterOrDigit()

        val prefix = when {
            startsWithDigit -> "(?<![\\d.])"
            startsWithWord -> "(?<![a-z0-9])"
            else -> ""
        }
        val suffix = when {
            endsWithDigit -> "(?![\\d.])"
            endsWithWord -> "(?![a-z0-9])"
            else -> ""
        }
        val regex = Regex("$prefix${Regex.escape(needleLower)}$suffix")
        return regex.containsMatchIn(haystackLower)
    }

    /**
     * Strictly append-only merge: never rewrites existing lines, deduplicates by normalized text,
     * and enforces max bullet count & char budget by dropping oldest non-override lines first.
     */
    fun mergeFacts(
        existingNotes: String,
        newBullets: List<String>,
        maxBullets: Int = DEFAULT_MAX_BULLETS,
        maxChars: Int = DEFAULT_MAX_CHARS
    ): String {
        val existingLines = existingNotes.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toMutableList()

        val seenKeys = existingLines.map { normalizeKey(it) }.toMutableSet()

        for (raw in newBullets) {
            val trimmed = raw.trim()
            if (trimmed.isBlank()) continue
            val formatted = if (trimmed.startsWith("- ")) trimmed else "- ${trimmed.removePrefix("-").trim()}"
            val key = normalizeKey(formatted)
            if (key.length < 3) continue
            if (seenKeys.add(key)) {
                existingLines.add(formatted)
            }
        }

        // Enforce caps: drop oldest non-override lines first
        while (existingLines.size > maxBullets || existingLines.joinToString("\n").length > maxChars) {
            val nonOverrideIdx = existingLines.indexOfFirst { !isOverrideLine(it) }
            if (nonOverrideIdx >= 0) {
                existingLines.removeAt(nonOverrideIdx)
            } else if (existingLines.size > 1) {
                existingLines.removeAt(0)
            } else {
                break
            }
        }

        return existingLines.joinToString("\n")
    }

    fun isOverrideLine(line: String): Boolean {
        return line.contains(OVERRIDE_TAG, ignoreCase = true)
    }

    fun toggleOverrideOnLine(existingNotes: String, lineIndex: Int): String {
        val lines = existingNotes.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toMutableList()
        if (lineIndex !in lines.indices) return existingNotes

        val current = lines[lineIndex]
        val body = stripOverrideTag(current.removePrefix("-").removePrefix("*").trim())
        lines[lineIndex] = if (isOverrideLine(current)) {
            "- $body"
        } else {
            "- $OVERRIDE_TAG $body"
        }
        return lines.joinToString("\n")
    }

    fun addManualOverride(existingNotes: String, userText: String): String {
        val clean = stripOverrideTag(userText.replace(Regex("\\s+"), " ").trim()).take(140)
        if (clean.isBlank()) return existingNotes
        return mergeFacts(existingNotes, listOf("- $OVERRIDE_TAG $clean"))
    }

    fun countFacts(notes: String): Int {
        return notes.lines().count { it.trim().isNotBlank() }
    }

    private fun normalizeKey(line: String): String {
        return stripOverrideTag(line.removePrefix("-").removePrefix("*").trim())
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9/.\"']"), "")
    }
}
