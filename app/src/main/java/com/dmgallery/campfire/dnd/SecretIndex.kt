package com.dmgallery.campfire

/**
 * App-side output guard that checks narrator and NPC replies for leaked DM secrets,
 * including paraphrased or partial overlaps beyond exact clue titles.
 *
 * Operates purely on word 3-grams and rare content keywords extracted from unrevealed secrets,
 * skipping any terms explicitly allowed in the current scene.
 */
class SecretIndex(secrets: List<String>) {

    private data class SecretEntry(
        val raw: String,
        val trigrams: Set<String>,
        val rareKeywords: Set<String>
    )

    private val entries: List<SecretEntry> = secrets
        .map { it.trim() }
        .filter { it.length >= 8 }
        .map { raw ->
            val words = tokenizeContentWords(raw)
            val trigrams = if (words.size >= 3) {
                words.windowed(3).map { it.joinToString(" ") }.toSet()
            } else {
                emptySet()
            }
            val rare = words.filter { it.length >= 6 }.toSet()
            SecretEntry(raw = raw, trigrams = trigrams, rareKeywords = rare)
        }
        .filter { it.trigrams.isNotEmpty() || it.rareKeywords.size >= 2 }

    fun isEmpty(): Boolean = entries.isEmpty()

    /**
     * Returns matched leaked snippet descriptions (3-grams or keyword pairs) if [reply]
     * overlaps any unrevealed secret not already covered by [allowedTermsLower].
     */
    fun findLeakedSnippets(
        reply: String,
        allowedTermsLower: Set<String> = emptySet()
    ): List<String> {
        if (entries.isEmpty() || reply.isBlank()) return emptyList()
        val replyWords = tokenizeContentWords(reply)
        if (replyWords.isEmpty()) return emptyList()

        val replyTrigrams = if (replyWords.size >= 3) {
            replyWords.windowed(3).map { it.joinToString(" ") }.toSet()
        } else {
            emptySet()
        }
        val replyWordSet = replyWords.toSet()

        val allowedWords = allowedTermsLower
            .flatMap { tokenizeContentWords(it) }
            .toSet()

        val hits = ArrayList<String>()
        for (entry in entries) {
            val trigramHit = entry.trigrams.firstOrNull { tg ->
                tg in replyTrigrams && !tg.split(' ').all { it in allowedWords }
            }
            if (trigramHit != null) {
                hits.add(trigramHit)
                continue
            }

            val unallowedRare = entry.rareKeywords.filter { it !in allowedWords }
            if (unallowedRare.size >= 2) {
                val matchedRare = unallowedRare.filter { it in replyWordSet }
                if (matchedRare.size >= 2) {
                    hits.add(matchedRare.take(3).joinToString(" + "))
                }
            }
        }
        return hits.distinct()
    }

    fun leaks(reply: String, allowedTermsLower: Set<String> = emptySet()): Boolean =
        findLeakedSnippets(reply, allowedTermsLower).isNotEmpty()

    companion object {
        private val STOPWORDS = setOf(
            "about", "after", "again", "against", "almost", "alone", "along", "already", "also",
            "always", "among", "another", "anyone", "anything", "around", "away", "because",
            "before", "behind", "being", "below", "between", "both", "could", "doing", "down",
            "during", "each", "either", "enough", "every", "everything", "first", "found",
            "from", "further", "going", "having", "here", "herself", "himself", "into", "itself",
            "just", "know", "later", "least", "less", "like", "little", "local", "made", "make",
            "many", "maybe", "might", "more", "most", "much", "must", "myself", "near", "never",
            "next", "nothing", "often", "once", "only", "other", "others", "ought", "ourselves",
            "over", "place", "quiet", "quite", "rather", "really", "right", "room", "said",
            "same", "says", "several", "should", "since", "small", "some", "someone", "something",
            "sometimes", "soon", "still", "such", "sure", "take", "taken", "tell", "than",
            "that", "their", "them", "themselves", "then", "there", "these", "they", "thing",
            "things", "think", "this", "those", "though", "three", "through", "time", "today",
            "together", "told", "toward", "towards", "under", "until", "upon", "used", "very",
            "want", "wants", "well", "went", "were", "what", "whatever", "when", "where",
            "whether", "which", "while", "whom", "whose", "will", "with", "within", "without",
            "would", "your", "yourself"
        )

        internal fun tokenizeContentWords(text: String): List<String> =
            text.lowercase()
                .split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 4 && it !in STOPWORDS }
    }
}
