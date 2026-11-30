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
