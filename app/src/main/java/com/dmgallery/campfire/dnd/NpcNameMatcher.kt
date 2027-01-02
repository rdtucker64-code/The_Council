package com.dmgallery.campfire.dnd

import com.dmgallery.campfire.NpcEntity

/**
 * Single punctuation- and hyphen-normalized NPC name matcher shared across
 * NpcConversationEngine, InputRouteClassifier, TurnEngine, QuestOfferRouter,
 * and PlayerInputRouter.
 *
 * Ensures hyphenated names ("River-Vein", "Vora-Khan") match space-separated
 * player input ("talk to river vein", "punch river vein") while preferring exact
 * full-name matches over shared-surname collisions ("Brenna Lund" vs "Solveig Lund").
 */
object NpcNameMatcher {

    private val TITLE_STOPWORDS = setOf(
        "the", "and", "mr", "mrs", "ms", "dr", "sir", "lady", "lord",
        "captain", "purser", "chief", "inspector", "sheriff", "brother",
        "sister", "father", "master", "officer", "sergeant", "lieutenant",
        "barkeep", "innkeeper", "merchant", "guard"
    )

    fun normalize(raw: String): String {
        val decomposed = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFD)
        val stripped = decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        return stripped
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
    }

    fun tokens(raw: String): List<String> = normalize(raw)
        .split(" ")
        .filter { it.length >= 3 && it !in TITLE_STOPWORDS }

    fun matchesText(npcName: String, rawText: String): Boolean {
        val normName = normalize(npcName)
        if (normName.isBlank()) return false
        val normText = normalize(rawText)
        if (normText.isBlank()) return false
        if (Regex("\\b${Regex.escape(normName)}\\b").containsMatchIn(normText)) return true
        val parts = tokens(npcName)
        return parts.any { part ->
            Regex("\\b${Regex.escape(part)}\\b").containsMatchIn(normText)
        }
    }

    /**
     * Picks the best matching NPC from [candidates] for [rawText]:
     * 1. Exact normalized full name match ("river vein" -> "River-Vein", "brenna lund" -> "Brenna Lund").
     * 2. Multi-token match (most distinct name tokens matched — resolves shared surnames cleanly).
     * 3. Single distinctive token match (only if unique across candidates, or first distinctive given-name token).
     */
    fun findBestMatch(rawText: String, candidates: List<NpcEntity>): NpcEntity? {
        if (candidates.isEmpty()) return null
        val normText = normalize(rawText)
        if (normText.isBlank()) return null

        // 1. Exact normalized full name match (handles hyphens & apostrophes seamlessly)
        candidates.firstOrNull { npc ->
            val normName = normalize(npc.name)
            normName.length >= 3 && Regex("\\b${Regex.escape(normName)}\\b").containsMatchIn(normText)
        }?.let { return it }

        // 2. Score by matched distinctive tokens (favoring unique/given-name tokens over shared surnames)
        val tokenFreq = HashMap<String, Int>()
        candidates.forEach { npc ->
            tokens(npc.name).distinct().forEach { tok ->
                tokenFreq[tok] = (tokenFreq[tok] ?: 0) + 1
            }
        }

        var bestNpc: NpcEntity? = null
        var bestScore = 0
        for (npc in candidates) {
            val npcTokens = tokens(npc.name)
            if (npcTokens.isEmpty()) continue
            var score = 0
            npcTokens.forEachIndexed { idx, tok ->
                if (Regex("\\b${Regex.escape(tok)}\\b").containsMatchIn(normText)) {
                    val isUnique = (tokenFreq[tok] ?: 0) == 1
                    score += when {
                        isUnique && idx == 0 -> 10
                        isUnique -> 7
                        idx == 0 -> 4
                        else -> 2
                    }
                }
            }
            if (score > bestScore) {
                bestScore = score
                bestNpc = npc
            }
        }
        return bestNpc
    }

    fun isVocativeAddress(rawText: String, candidates: List<NpcEntity>): Boolean {
        val trimmed = rawText.trim()
        if (trimmed.isBlank() || candidates.isEmpty()) return false
        val low = trimmed.lowercase()
        val beforePunct = low.substringBefore(',').substringBefore(':').substringBefore('!')
        if (beforePunct.length == low.length) return false
        val normPrefix = normalize(beforePunct)
        if (normPrefix.isBlank()) return false
        return candidates.any { npc ->
            val normName = normalize(npc.name)
            val firstTok = tokens(npc.name).firstOrNull().orEmpty()
            normPrefix == normName || (firstTok.length >= 3 && normPrefix == firstTok)
        }
    }
}
