package com.dmgallery.campfire.keyboard

import java.util.Locale

object TextCleaner {

    /**
     * System prompt used when running cleanup with the on-device LiteRT LLM.
     * Includes clear rules and few-shot examples illustrating:
     * - Filler removal (um, uh, like, you know)
     * - Self-corrections ("actually", "sorry", "I mean")
     * - Bulleted list formatting for 3+ items or explicit "list" requests
     * - Capitalization and sentence punctuation
     * - Faithful preservation of meaning without summarizing or adding facts
     */
    const val LITERT_CLEANUP_SYSTEM_PROMPT = """You are an offline dictation editor. Your task is to clean raw spoken voice-to-text transcripts into clean, natural written text while strictly preserving the speaker's original intent.

Rules:
1. Remove speech fillers: "um", "uh", "you know", and filler uses of "like".
2. Fix misspoken words and self-corrections:
   - "meeting at 6, actually at 7" -> "Meeting at 7."
   - "call Dave, sorry, call Bob" -> "Call Bob."
   - "the blue one, I mean the red one" -> "The red one."
   - If a clause or sentence is repeated with a correction, keep only the final corrected version.
3. Turn spoken lists into bulleted items ONLY if the speaker says "list" or dictates 3 or more distinct list items:
   - Format each item on its own line starting with "- ".
   - Do NOT turn ordinary narrative sentences or short 2-item mentions into bullets.
4. Fix capitalization and punctuation (commas, periods, question marks).
5. Do NOT summarize. Do NOT add new information. Do NOT rephrase beyond cleaning errors.
6. Output ONLY the cleaned text, without quotes, explanations, or meta-commentary.

Examples:
Input: "um uh meeting at 6 actually at 7"
Output: Meeting at 7.

Input: "we need milk eggs uh like butter and cheese"
Output: - Milk
- Eggs
- Butter
- Cheese

Input: "list of tasks write report email sarah and call the client"
Output: - Write report
- Email Sarah
- Call the client

Input: "sorry i mean the flight departs at five"
Output: The flight departs at 5.

Input: "let's go to the park tomorrow afternoon"
Output: Let's go to the park tomorrow afternoon."""

    /**
     * Deterministic fallback cleaner that applies rule-based corrections when
     * the LiteRT LLM is unavailable or fails. Designed to be conservative so
     * it never mangles a sentence it does not understand.
     */
    fun deterministicClean(rawInput: String): String {
        var text = rawInput.trim()
        if (text.isBlank()) return ""

        // 1. Remove speech fillers first
        text = removeFillers(text)

        // 2. Collapse duplicate/repeated sentences
        text = collapseDuplicatePhrases(text)

        // 3. Self-correction handling:
        // "meeting at 6, actually at 7" -> "meeting at 7"
        // "the party is on Friday, sorry on Saturday" -> "the party is on Saturday"
        // "call Dave, I mean call Bob" -> "call Bob"
        text = fixSelfCorrections(text)

        // 4. Clean stray commas, double spaces
        text = text.replace(Regex("\\s+,\\s*"), ", ")
            .replace(Regex(",\\s*,"), ",")
            .replace(Regex("^,\\s*"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

        if (text.isBlank()) return ""

        // 5. Handle lists (3+ items or explicit "list")
        val bulletedList = tryFormatList(text)
        if (bulletedList != null) {
            return bulletedList
        }

        // 6. Fix sentence capitalization and punctuation
        return fixCapitalizationAndPunctuation(text)
    }

    private fun removeFillers(input: String): String {
        var s = input
        // Remove standalone "um", "uh", "you know"
        s = s.replace(Regex("(?i)\\b(um|uh)\\b[,.]?"), "")
        s = s.replace(Regex("(?i)\\b(you know)\\b[,.]?"), "")

        // Remove filler "like"
        s = s.replace(Regex("(?i)(,\\s*)?\\blike\\b(\\s*,)"), " ")
        s = s.replace(Regex("(?i)\\b(and like|or like)\\b"), "and")
        s = s.replace(Regex("(?i)^like\\s+"), "")

        return s.replace(Regex("\\s+"), " ").trim()
    }

    private fun fixSelfCorrections(input: String): String {
        var s = input

        // 1. Pattern: "<verb> <noun1>,? (?:i\\s+mean|sorry)\\s+(?:call\\s+|bring\\s+|see\\s+)?<noun2>"
        // e.g. "call Dave, I mean call Bob" -> "call Bob"
        // e.g. "call Dave, sorry call Bob" -> "call Bob"
        val repeatedVerbCorrection = Regex("(?i)\\b([a-zA-Z]+)\\s+([a-zA-Z0-9_']+),?\\s+(?:i\\s+mean|sorry),?\\s+(?:\\1\\s+)?([a-zA-Z0-9_']+)")
        s = s.replace(repeatedVerbCorrection) { match ->
            val verb = match.groupValues[1]
            val correction = match.groupValues[3]
            "$verb $correction"
        }

        // 2. Pattern: "(at|in|on|to|for) <wrong>,? (?:actually|sorry|i mean)\\s+(?:(at|in|on|to|for)\\s+)?<right>"
        // e.g. "at 6, actually at 7" -> "at 7"
        // e.g. "on Friday, sorry on Saturday" -> "on Saturday"
        val prepCorrection = Regex("(?i)\\b(at|in|on|to|for|is|was|the|a)\\s+([a-zA-Z0-9_']+),?\\s+(?:actually|sorry,?(?:\\s+i\\s+mean)?|i\\s+mean),?\\s+(?:(at|in|on|to|for|is|was|the|a)\\s+)?([a-zA-Z0-9_']+)")
        s = s.replace(prepCorrection) { match ->
            val prep1 = match.groupValues[1]
            val prep2 = match.groupValues[3]
            val correction = match.groupValues[4]
            val finalPrep = if (prep2.isNotBlank()) prep2 else prep1
            "$finalPrep $correction"
        }

        // 3. Pattern: "<wrong>,? actually (at|in|on|to|for)? <right>" without leading prep
        val genericActually = Regex("(?i)\\b([a-zA-Z0-9_']+),?\\s+actually\\s+(?:(at|in|on|to|for)\\s+)?([a-zA-Z0-9_']+)")
        s = s.replace(genericActually) { match ->
            val prep = match.groupValues[2]
            val correction = match.groupValues[3]
            if (prep.isNotBlank()) "$prep $correction" else correction
        }

        // 4. Pattern: "<wrong>,? sorry (?:i mean)? <right>"
        val genericSorry = Regex("(?i)\\b([a-zA-Z0-9_']+),?\\s+sorry,?\\s*(?:i\\s+mean,?\\s*)?([a-zA-Z0-9_']+)")
        s = s.replace(genericSorry) { match ->
            match.groupValues[2]
        }

        // 5. Standalone "I mean" / "actually" hesitation markers
        s = s.replace(Regex("(?i)(?:^|[,;]\\s*)(?:i\\s+mean|actually|sorry)\\s+"), " ")

        return s.replace(Regex("\\s+"), " ").trim()
    }

    private fun collapseDuplicatePhrases(input: String): String {
        val sentences = input.split(Regex("(?<=[.!?])\\s+|\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
        if (sentences.size <= 1) return input

        val result = mutableListOf<String>()
        for (i in sentences.indices) {
            val curr = sentences[i]
            val next = sentences.getOrNull(i + 1)
            if (next != null) {
                val currWords = curr.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
                val nextWords = next.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
                val overlap = currWords.intersect(nextWords.toSet())
                val isCorrection = next.startsWith("actually", ignoreCase = true) ||
                        next.startsWith("sorry", ignoreCase = true) ||
                        next.startsWith("i mean", ignoreCase = true) ||
                        (currWords.size >= 3 && overlap.size >= (currWords.size * 0.6))
                if (isCorrection) {
                    continue
                }
            }
            result.add(curr)
        }
        return result.joinToString(" ")
    }

    private fun tryFormatList(input: String): String? {
        val lower = input.lowercase()
        val hasListPrefix = lower.startsWith("list of ") || lower.startsWith("list: ") || lower.startsWith("list ")
        var stripped = if (hasListPrefix) {
            input.replace(Regex("^(?i)list(?:\\s+of|:)?\\s*"), "")
        } else input

        // Strip common introductory phrases before listing
        stripped = stripped.replace(Regex("^(?i)(?:we\\s+need|need\\s+to\\s+buy|need\\s+to\\s+get|please\\s+get|i\\s+need|buy|get)\\s+"), "")

        // Check for common list item delimiters: commas, "and", "or", semicolons
        val delimiters = Regex(",\\s*(?:and\\s+|or\\s+)?|\\s+and\\s+|;\\s*")
        val rawItems = stripped.split(delimiters)
            .map { it.trim().trimEnd('.', '!', '?') }
            .filter { it.isNotBlank() && it.length <= 80 }

        val isClearList = hasListPrefix || rawItems.size >= 3
        if (!isClearList || rawItems.size < 2) return null

        return rawItems.joinToString("\n") { item ->
            val cleanedItem = item.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
            "- $cleanedItem"
        }
    }

    private fun fixCapitalizationAndPunctuation(input: String): String {
        val sb = StringBuilder()
        var capitalizeNext = true

        for (i in input.indices) {
            val c = input[i]
            if (capitalizeNext && c.isLetter()) {
                sb.append(c.uppercaseChar())
                capitalizeNext = false
            } else {
                sb.append(c)
                if (c == '.' || c == '!' || c == '?') {
                    capitalizeNext = true
                }
            }
        }

        var res = sb.toString().trim()
        if (res.isNotEmpty() && !res.endsWith('.') && !res.endsWith('!') && !res.endsWith('?')) {
            res += "."
        }
        return res
    }
}
