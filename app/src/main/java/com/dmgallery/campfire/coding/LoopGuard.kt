package com.dmgallery.campfire.coding

/**
 * Character-level runaway detector. The existing detectRepeatedBlock() looks for repeated
 * LINES and repeated WORD phrases, so a digit stream like "20,00000000,00000000,00000000..."
 * (one endless line, no spaces) slips past both. This catches any short unit repeating.
 */
object LoopGuard {

    /** True if the last [window] chars are one short unit (<= [maxPeriod] chars) repeated. */
    fun runawayTail(text: String, window: Int = 160, maxPeriod: Int = 48): Boolean {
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

    /** Cut a runaway back to just before the repetition started. */
    fun trimRunaway(text: String, keepUnits: Int = 1): String {
        val tail = text.takeLast(160)
        for (p in 1..48) {
            var periodic = true
            for (i in p until tail.length) if (tail[i] != tail[i - p]) { periodic = false; break }
            if (periodic) {
                // walk back while the period still holds
                var end = text.length
                var start = end - 160
                while (start - 1 >= 0 && text[start - 1] == text[start - 1 + p]) start--
                return text.substring(0, (start + p * keepUnits).coerceAtMost(text.length)).trimEnd()
            }
        }
        return text
    }

    /** Thinking that has run this long without finishing is treated as stuck (~2k tokens). */
    const val MAX_THOUGHT_CHARS = 8000
}
