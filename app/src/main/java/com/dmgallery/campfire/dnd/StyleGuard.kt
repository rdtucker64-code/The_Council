package com.dmgallery.campfire

data class StyleHit(
    val category: String,
    val matchedText: String
)

data class StyleCheckResult(
    val hits: List<StyleHit>
) {
    val hitCount: Int get() = hits.size
    val isFlagged: Boolean get() = hitCount >= 2
}

object StyleGuard {

    private val BANNED_PHRASES = listOf(
        "something they shouldn't",
        "something he shouldn't",
        "something she shouldn't",
        "something I shouldn't",
        "something you shouldn't",
        "something we shouldn't",
        "a look of pure",
        "devoid of",
        "almost",
        "seems to",
        "a sound like"
    )

    private val SIMILE_MARKERS = listOf(
        Regex("(?i)\\blike\\s+a\\b"),
        Regex("(?i)\\bas\\s+if\\b"),
        Regex("(?i)\\bas\\s+though\\b")
    )

    private val CONTRAST_REGEX_1 = Regex("(?i)\\bnot\\s+(?:\\w+\\s+){0,5}\\w+,\\s*but\\b")
    private val CONTRAST_REGEX_2 = Regex("(?i)\\bnot\\s+to\\b.*?\\b,\\s*but\\s+to\\b")

    private val STAMMER_REGEX = Regex("(?i)\\b([a-z]+)(?:\\.\\.\\.|…|,)\\s*\\1[a-z']*\\b")

    fun check(text: String): StyleCheckResult {
        if (text.isBlank()) return StyleCheckResult(emptyList())

        val hits = mutableListOf<StyleHit>()

        // 1. Contrast constructions
        val contrast1Matches = CONTRAST_REGEX_1.findAll(text)
        for (m in contrast1Matches) {
            hits.add(StyleHit("Contrast construction", m.value))
        }

        val contrast2Matches = CONTRAST_REGEX_2.findAll(text)
        for (m in contrast2Matches) {
            if (hits.none { it.matchedText == m.value }) {
                hits.add(StyleHit("Contrast construction (not to... but to...)", m.value))
            }
        }

        // 2. Stammering / repeated words in dialogue
        val dialogueMatches = Regex("\"([^\"]*)\"").findAll(text)
        var foundStammerInDialogue = false
        for (d in dialogueMatches) {
            val dialogueContent = d.groupValues[1]
            val stammers = STAMMER_REGEX.findAll(dialogueContent)
            for (st in stammers) {
                hits.add(StyleHit("Stammering dialogue", st.value))
                foundStammerInDialogue = true
            }
        }
        if (!foundStammerInDialogue && dialogueMatches.count() == 0) {
            val stammers = STAMMER_REGEX.findAll(text)
            for (st in stammers) {
                hits.add(StyleHit("Stammering dialogue", st.value))
            }
        }

        // 3. Banned phrases
        for (phrase in BANNED_PHRASES) {
            val regex = Regex("(?i)\\b" + Regex.escape(phrase) + "\\b")
            val matches = regex.findAll(text)
            for (m in matches) {
                hits.add(StyleHit("Banned phrase", m.value))
            }
        }

        // 4. Similes (> 1 simile marker)
        val simileMatches = mutableListOf<String>()
        for (simRegex in SIMILE_MARKERS) {
            val matches = simRegex.findAll(text)
            for (m in matches) {
                simileMatches.add(m.value)
            }
        }

        if (simileMatches.size > 1) {
            hits.add(StyleHit("Multiple similes", simileMatches.joinToString("; ")))
        }

        return StyleCheckResult(hits)
    }
}
