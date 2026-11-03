package com.dmgallery.campfire

object RepetitionGuard {
    fun findRepetition(text: String): String? {
        val clean = text.lowercase().replace(Regex("[^a-z0-9\\s]"), "")
        val words = clean.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size < 4) return null

        // Check single word repeating 4 times
        var consecutiveWordCount = 1
        for (i in 1 until words.size) {
            if (words[i] == words[i - 1]) {
                consecutiveWordCount++
                if (consecutiveWordCount >= 4) return words[i]
            } else {
                consecutiveWordCount = 1
            }
        }

        // Check phrases of length 3 to 12 repeating 3 times
        for (len in 3..12) {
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

    fun hasRepetition(text: String): Boolean = findRepetition(text) != null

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
