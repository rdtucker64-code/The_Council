package com.dmgallery.campfire

object BeatTextCleaner {

    private val RUNNING_DOTS_REGEX = Regex("\\.{2,}|…+")
    private val REPEATED_PUNCTUATION_REGEX = Regex("([!?,])\\1+")
    private val STAMMER_HYPHEN_REGEX = Regex("(?i)\\b([a-z]{1,3})-\\1([a-z]*)\\b")
    private val REPEATED_WORD_DOTS_REGEX = Regex("(?i)\\b([a-z]+)\\s*(?:\\.{2,}|…)\\s*\\1\\b")
    private val ADJACENT_REPEATED_WORD_REGEX = Regex("(?i)\\b([a-z]+)\\s+\\1\\b")
    private val ADJACENT_REPEATED_BIGRAM_REGEX = Regex("(?i)\\b([a-z]+\\s+[a-z]+)\\s+\\1\\b")
    private val ALLOWED_REPEATED_WORDS = setOf(
        "had", "that", "ha", "no", "bye", "blah", "knock", "tick", "very", "so", "tut", "tsk"
    )
    private val BRACKETED_TAG_REGEX = Regex("\\[[^\\]]+\\]")
    private val SENTENCE_SPLIT_REGEX = Regex("(?<=[.!?])\\s+")
    private val THE_PLAYER_POSSESSIVE_REGEX = Regex("(?i)\\bthe player's\\b")
    private val THE_PLAYER_REGEX = Regex("(?i)\\bthe player\\b")

    fun clean(text: String): String {
        if (text.isBlank()) return ""

        var result = text

        // 1. Remove hyphenated stammers like "w-we" -> "we"
        result = STAMMER_HYPHEN_REGEX.replace(result) { match ->
            val prefix = match.groupValues[1]
            val remainder = match.groupValues[2]
            prefix + remainder
        }

        // 2. Remove repeated word stammers like "the...the" -> "the"
        result = REPEATED_WORD_DOTS_REGEX.replace(result) { match ->
            match.groupValues[1]
        }

        // 2b. Collapse accidental adjacent repeated words ("you you" -> "you") and 2-word stutters ("what you what you" -> "what you")
        result = collapseAdjacentRepeats(result)

        // 3. Collapse multiple dots / ellipses to single period with space if between words
        result = result.replace(Regex("\\.{2,}|…+"), ". ")
        result = result.replace(Regex("\\.\\s+"), ". ")
        result = result.replace(Regex("\\.\\s*\\."), ".")

        // 4. Collapse repeated punctuation like "!!" -> "!"
        result = REPEATED_PUNCTUATION_REGEX.replace(result, "$1")

        // 5. Clean spacing around punctuation & enforce second-person POV ("the player" -> "you")
        result = THE_PLAYER_POSSESSIVE_REGEX.replace(result) { m ->
            if (m.value.firstOrNull()?.isUpperCase() == true) "Your" else "your"
        }
        result = THE_PLAYER_REGEX.replace(result) { m ->
            if (m.value.firstOrNull()?.isUpperCase() == true) "You" else "you"
        }
        result = result.replace(Regex("\\s+\\."), ".").replace(Regex("\\s+,"), ",").replace(Regex("\\s+"), " ")

        // 6. Trim trailing incomplete sentence fragment if it lacks sentence-ending punctuation
        result = result.trim()
        val lastPunct = maxOf(
            result.lastIndexOf('.'),
            result.lastIndexOf('!'),
            result.lastIndexOf('?')
        )
        if (lastPunct > 0 && lastPunct < result.length - 1) {
            var cutIndex = lastPunct + 1
            while (cutIndex < result.length && (result[cutIndex] == '"' || result[cutIndex] == '\'')) {
                cutIndex++
            }
            val trailing = result.substring(cutIndex).trim()
            if (trailing.isNotBlank()) {
                result = result.substring(0, cutIndex).trim()
            }
        } else if (lastPunct == -1 && result.isNotBlank()) {
            result += "."
        }

        return result
    }

    internal fun collapseAdjacentRepeats(text: String): String {
        var out = text
        // Collapse repeated 2-word phrases first (e.g. "what you what you" -> "what you")
        repeat(2) {
            out = ADJACENT_REPEATED_BIGRAM_REGEX.replace(out) { m -> m.groupValues[1] }
        }
        // Collapse adjacent duplicate single words (e.g. "you you" -> "you"), preserving intentional pairs
        repeat(2) {
            out = ADJACENT_REPEATED_WORD_REGEX.replace(out) { m ->
                val word = m.groupValues[1]
                if (word.lowercase() in ALLOWED_REPEATED_WORDS) m.value else word
            }
        }
        return out
    }

    fun cleanCombatNarration(text: String, maxSentences: Int = 3): String {
        if (text.isBlank()) return ""

        // 1. Strip bracketed tags (e.g. [COMBAT], [ROLL], [ENCOUNTER])
        var stripped = BRACKETED_TAG_REGEX.replace(text, "").trim()

        // 2. Apply standard cleaning
        stripped = clean(stripped)
        if (stripped.isBlank()) return ""

        // 3. Split into sentences and take maxSentences (1-3)
        val sentences = stripped.split(SENTENCE_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.isNotBlank() }

        if (sentences.isEmpty()) return ""

        return sentences.take(maxSentences.coerceIn(1, 3)).joinToString(" ")
    }
}
