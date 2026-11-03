package com.dmgallery.campfire

object RepetitionGuard {
    fun hasRepetition(text: String): Boolean {
        val clean = text.lowercase().replace(Regex("[^a-z0-9\\s]"), "")
        val words = clean.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size < 4) return false

        // Check single word repeating 4 times
        var consecutiveWordCount = 1
        for (i in 1 until words.size) {
            if (words[i] == words[i - 1]) consecutiveWordCount++ else consecutiveWordCount = 1
            if (consecutiveWordCount >= 4) return true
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
                if (isMatch) return true
            }
        }
        return false
    }

    fun isNearIdentical(newText: String, previousText: String): Boolean {
        if (newText.length < 50 || previousText.length < 50) return false
        return newText.take(100) == previousText.take(100)
    }

    fun trimToLastSentence(text: String): String {
        val lastPunc = maxOf(text.lastIndexOf('.'), text.lastIndexOf('!'), text.lastIndexOf('?'))
        return if (lastPunc >= 0) text.substring(0, lastPunc + 1).trim() else text.take(50).trim()
    }
}
