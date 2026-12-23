package com.dmgallery.campfire

object RepetitionGuard {
    fun findRepetition(text: String): String? {
        val clean = text.lowercase().replace(Regex("[^a-z0-9\\s]"), "")
        val words = clean.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size < 4) return null

        // Check single word repeating 3+ times
        var consecutiveWordCount = 1
        for (i in 1 until words.size) {
            if (words[i] == words[i - 1]) {
                consecutiveWordCount++
                if (consecutiveWordCount >= 3) return words[i]
            } else {
                consecutiveWordCount = 1
            }
        }

        // Check phrases of length 2 to 12 repeating 3 times (catches "i think i think i think", etc.)
        for (len in 2..12) {
            if (words.size < len * 3) continue
            for (i in 0..words.size - (len * 3)) {
                var isMatch = true
                for (j in 0 until len) {
                    val w1 = words[i + j]
                    val w2 = words[i + len + j]
                    val w3 = words[i + 2 * len + j]
                    if (w1 != w2 || w1 != w3) {
                        isMatch = false
                        break
                    }
                }
                if (isMatch) {
                    return words.subList(i, i + len).joinToString(" ")
                }
            }
        }
        return null
    }

    /**
     * Character-level periodic repetition detector.
     * Catches repeating sequences (like "I think I think..." or numeric streams)
     * where period p <= maxPeriod repeats across the tail window.
     */
    fun hasPeriodicLoop(text: String, window: Int = 120, maxPeriod: Int = 48): Boolean {
        if (text.length < window) return false
        val tail = text.takeLast(window)
        for (p in 1..maxPeriod) {
            var periodic = true
            for (i in p until tail.length) {
                if (tail[i] != tail[i - p]) { periodic = false; break }
            }
            if (periodic && tail.takeLast(p).any { !it.isWhitespace() }) return true
        }
        return false
    }

    fun hasRepetition(text: String): Boolean = findRepetition(text) != null || hasPeriodicLoop(text)

    private val FENCED_CODE_BLOCK_REGEX = Regex("```[\\s\\S]*?```")
    private val ALPHA_WORD_REGEX = Regex("[a-z']+")
    private val DIVIDER_LINE_REGEX = Regex("^[\\s|\\-_=*+:#`~]+$")

    /**
     * Stricter tail-focused runaway loop detector for General Assistant Chat.
     * Avoids false positives on Markdown tables, numeric lists (e.g. RGB values),
     * horizontal dividers, and fenced code blocks while still catching true generation loops.
     */
    fun hasAssistantRunawayLoop(text: String): Boolean {
        if (text.length < 80) return false
        // Do not interrupt while streaming inside an unclosed fenced code block.
        val fenceCount = Regex("```").findAll(text).count()
        if (fenceCount % 2 == 1) return false

        val prose = FENCED_CODE_BLOCK_REGEX.replace(text, "\n")
        val tail = prose.takeLast(400)
        if (tail.length < 80) return false

        val tailWithoutTables = tail.lines()
            .filterNot { line ->
                val trimmed = line.trim()
                trimmed.startsWith("|") || (trimmed.isNotEmpty() && DIVIDER_LINE_REGEX.matches(trimmed))
            }
            .joinToString("\n")

        val words = ALPHA_WORD_REGEX.findAll(tailWithoutTables.lowercase())
            .map { it.value }
            .toList()

        // Single word stuck at the very end (5 identical consecutive words, length >= 2).
        if (words.size >= 5) {
            val lastFive = words.takeLast(5)
            val w = lastFive[0]
            if (w.length >= 2 && lastFive.all { it == w }) return true
        }

        // 2-word phrase repeating 4 consecutive times near the tail, with at least one word >= 3 chars.
        if (words.size >= 8) {
            val w24 = words.takeLast(24)
            for (i in 0..w24.size - 8) {
                val a = w24[i]
                val b = w24[i + 1]
                if ((a.length >= 3 || b.length >= 3) &&
                    w24[i + 2] == a && w24[i + 3] == b &&
                    w24[i + 4] == a && w24[i + 5] == b &&
                    w24[i + 6] == a && w24[i + 7] == b
                ) {
                    return true
                }
            }
        }

        // 3..12-word phrase repeating 3 consecutive times near the tail.
        if (words.size >= 9) {
            val w48 = words.takeLast(48)
            for (len in 3..12) {
                if (w48.size < len * 3) continue
                for (i in 0..w48.size - (len * 3)) {
                    var isMatch = true
                    for (j in 0 until len) {
                        val w1 = w48[i + j]
                        if (w1 != w48[i + len + j] || w1 != w48[i + 2 * len + j]) {
                            isMatch = false
                            break
                        }
                    }
                    if (isMatch) return true
                }
            }
        }

        // Character-level periodic tail check requiring real alphabetic content in the repeating unit.
        if (tailWithoutTables.length >= 160) {
            val charTail = tailWithoutTables.takeLast(160)
            for (p in 2..48) {
                var periodic = true
                for (i in p until charTail.length) {
                    if (charTail[i] != charTail[i - p]) {
                        periodic = false
                        break
                    }
                }
                if (periodic && charTail.takeLast(p).count { it.isLetter() } >= 2) return true
            }
        }

        return false
    }

    /** Cut a runaway repetition back to before the loop started. */
    fun trimRunaway(text: String, keepUnits: Int = 1): String {
        val window = minOf(160, text.length)
        if (window < 20) return text
        val tail = text.takeLast(window)
        for (p in 1..48) {
            var periodic = true
            for (i in p until tail.length) {
                if (tail[i] != tail[i - p]) { periodic = false; break }
            }
            if (periodic) {
                var end = text.length
                var start = end - window
                while (start - 1 >= 0 && text[start - 1] == text[start - 1 + p]) start--
                return text.substring(0, (start + p * keepUnits).coerceAtMost(text.length)).trimEnd()
            }
        }
        return trimToLastSentence(text)
    }

    fun isNearIdentical(newText: String, previousText: String): Boolean {
        if (newText.length < 50 || previousText.length < 50) return false
        return newText.take(100) == previousText.take(100)
    }

    fun normalizeForRepetition(text: String): String =
        text.lowercase().replace(Regex("\\s+"), " ").trim()

    fun findLongTextOverlap(newText: String, previousDmTexts: List<String>, minOverlapLen: Int = 80): Pair<String, String>? {
        val normNew = normalizeForRepetition(newText)
        if (normNew.length < minOverlapLen) return null

        for (prev in previousDmTexts) {
            val normPrev = normalizeForRepetition(prev)
            if (normPrev.length < minOverlapLen) continue

            for (i in 0..normNew.length - minOverlapLen step 10) {
                val window = normNew.substring(i, minOf(i + minOverlapLen, normNew.length))
                if (window.length == minOverlapLen && normPrev.contains(window)) {
                    return Pair(prev, window)
                }
            }
        }
        return null
    }

    fun hasLongTextOverlap(newText: String, previousDmTexts: List<String>, minOverlapLen: Int = 80): Boolean =
        findLongTextOverlap(newText, previousDmTexts, minOverlapLen) != null

    fun trimToLastSentence(text: String): String {
        val lastPunc = maxOf(text.lastIndexOf('.'), text.lastIndexOf('!'), text.lastIndexOf('?'))
        return if (lastPunc >= 0) text.substring(0, lastPunc + 1).trim() else text.take(50).trim()
    }
}
