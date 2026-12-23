package com.dmgallery.campfire.estimator

/**
 * Parses lumber member ply multipliers from text descriptions and project briefs.
 * Recognizes terms such as:
 *  - "2 ply", "2-ply", "two ply", "two-ply" -> 2
 *  - "double ply", "double-ply", "double up", "doubled up", "doubled", "twin" -> 2
 *  - "3 ply", "3-ply", "three ply", "three-ply" -> 3
 *  - "triple ply", "triple-ply", "tripled up", "tripled", "triple" -> 3
 *  - "4 ply", "4-ply", "four ply", "quad ply", "quadruple" -> 4
 */
object PlyParser {

    private val WORD_TO_INT = mapOf(
        "one" to 1, "single" to 1,
        "two" to 2, "double" to 2, "doubled" to 2, "twin" to 2,
        "three" to 3, "triple" to 3, "tripled" to 3,
        "four" to 4, "quad" to 4, "quadruple" to 4
    )

    /**
     * Finds the ply multiplier for a structural member (e.g. beam, header, girder, ledger)
     * anywhere in [text]. Returns null if no ply specification is present.
     */
    fun pliesFor(text: String, memberWord: String = "beam"): Int? {
        val lower = text.lowercase()

        // 1. Numeric or word "ply": e.g. "2 ply", "2-ply", "3ply", "two ply", "double ply", "triple ply"
        val plyRegex = Regex("""\b(\d+|one|two|three|four|single|double|triple|quad)\s*[-]?\s*ply\b""")
        val plyMatch = plyRegex.find(lower)
        if (plyMatch != null) {
            val token = plyMatch.groupValues[1]
            token.toIntOrNull()?.let { return it.coerceIn(1, 8) }
            WORD_TO_INT[token]?.let { return it }
        }

        // 2. Phrasings with member context: e.g. "doubled up", "double up", "tripled up", "tripled", "doubled"
        if (lower.contains("doubled up") || lower.contains("double up") || lower.contains("doubled")) {
            return 2
        }
        if (lower.contains("tripled up") || lower.contains("triple up") || lower.contains("tripled")) {
            return 3
        }

        // 3. Phrasings directly preceding dimensions: e.g. "double 2x8", "triple 2x8"
        val prefixRegex = Regex("""\b(double|triple|quad|two|three|four)\s+(\d+\s*[xX×]\s*\d+)""")
        val prefixMatch = prefixRegex.find(lower)
        if (prefixMatch != null) {
            val word = prefixMatch.groupValues[1]
            WORD_TO_INT[word]?.let { return it }
        }

        return null
    }

    /**
     * Returns the ply multiplier, defaulting to 1 if none is explicitly specified.
     */
    fun pliesOrDefault(text: String, memberWord: String = "beam", default: Int = 1): Int {
        return pliesFor(text, memberWord) ?: default
    }
}
