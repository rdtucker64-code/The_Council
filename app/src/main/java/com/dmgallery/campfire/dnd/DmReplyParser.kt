package com.dmgallery.campfire

data class DmParsedReply(
    val narration: String,
    val pendingRoll: Pair<String, Difficulty>?,
    val encounter: String?,
    val combatEnd: Boolean,
    val unrecognizedBrackets: List<String> = emptyList()
)

object SkillResolver {
    private val ALIASES = mapOf(
        "lockpick" to "Sleight of Hand",
        "pick lock" to "Sleight of Hand",
        "thieves tools" to "Sleight of Hand",
        "thieves' tools" to "Sleight of Hand",
        "thievery" to "Sleight of Hand",
        "craft" to "Sleight of Hand",
        "pickpocket" to "Sleight of Hand",
        "sneak" to "Stealth",
        "climb" to "Athletics",
        "jump" to "Athletics",
        "pry" to "Athletics",
        "force" to "Athletics",
        "break" to "Athletics",
        "shove" to "Athletics",
        "persuade" to "Persuasion",
        "lie" to "Deception",
        "bluff" to "Deception",
        "threaten" to "Intimidation",
        "intimperson" to "Intimidation",
        "search" to "Investigation",
        "examine" to "Investigation",
        "spot" to "Perception",
        "listen" to "Perception",
        "notice" to "Perception",
        "track" to "Survival",
        "forage" to "Survival",
        "dodge" to "Acrobatics",
        "tumble" to "Acrobatics"
    )

    private fun editDistance(s1: String, s2: String): Int {
        val dp = Array(s1.length + 1) { IntArray(s2.length + 1) }
        for (i in 0..s1.length) dp[i][0] = i
        for (j in 0..s2.length) dp[0][j] = j
        for (i in 1..s1.length) {
            for (j in 1..s2.length) {
                val cost = if (s1[i - 1] == s2[j - 1]) 0 else 1
                dp[i][j] = minOf(
                    dp[i - 1][j] + 1,
                    dp[i][j - 1] + 1,
                    dp[i - 1][j - 1] + cost
                )
            }
        }
        return dp[s1.length][s2.length]
    }

    fun resolve(rawSkill: String): String? {
        val clean = rawSkill.trim().lowercase()
        if (clean.isEmpty()) return null

        // 1. Direct match on 18 skills
        val exact = RollEngine.SKILL_ABILITY.keys.firstOrNull { it.equals(clean, ignoreCase = true) }
        if (exact != null) return exact

        // 1b. Whole-word match on 18 skills inside a player sentence (e.g. "use insight at the faro table")
        val embeddedSkill = RollEngine.SKILL_ABILITY.keys.firstOrNull { sk ->
            Regex("\\b" + Regex.escape(sk.lowercase()) + "\\b").containsMatchIn(clean)
        }
        if (embeddedSkill != null) return embeddedSkill

        // 2. Saving throws
        if (clean.contains("save")) {
            val abbrev = ABILITY_NAMES.firstOrNull { clean.contains(it.lowercase()) }
                ?: when {
                    clean.contains("strength") -> "STR"
                    clean.contains("dexterity") -> "DEX"
                    clean.contains("constitution") -> "CON"
                    clean.contains("intelligence") -> "INT"
                    clean.contains("wisdom") -> "WIS"
                    clean.contains("charisma") -> "CHA"
                    else -> null
                }
            if (abbrev != null) return "$abbrev save"
        }

        // 3. Alias table (whole word match on alias key)
        val aliasMatch = ALIASES.entries.firstOrNull { (alias, _) ->
            val regex = Regex("\\b" + Regex.escape(alias) + "\\b", RegexOption.IGNORE_CASE)
            regex.containsMatchIn(clean)
        }?.value
        if (aliasMatch != null) return aliasMatch

        // 4. Prefix match on 18 skills and 6 saves (min 4 chars)
        if (clean.length >= 4) {
            val targets = RollEngine.SKILL_ABILITY.keys + ABILITY_NAMES.map { "$it save" }
            val prefixMatch = targets.firstOrNull { target ->
                target.lowercase().startsWith(clean) || clean.startsWith(target.lowercase())
            }
            if (prefixMatch != null) return prefixMatch
        }

        // 5. Fuzzy match edit distance <= 2 against 18 skills and 6 saves
        val targets = RollEngine.SKILL_ABILITY.keys + ABILITY_NAMES.map { "$it save" }
        val fuzzyMatch = targets.firstOrNull { target ->
            editDistance(clean, target.lowercase()) <= 2
        }
        if (fuzzyMatch != null) return fuzzyMatch

        return null
    }
}

object DmReplyParser {

    fun isOoc(reply: String): Boolean {
        val trimmed = reply.trim()
        return trimmed.startsWith("((") ||
                trimmed.startsWith("OOC:", ignoreCase = true) ||
                trimmed.startsWith("[OOC:", ignoreCase = true) ||
                trimmed.startsWith("(OOC", ignoreCase = true) ||
                trimmed.startsWith("Note:", ignoreCase = true) ||
                trimmed.startsWith("(Note:", ignoreCase = true)
    }

    fun parse(reply: String): DmParsedReply {
        var encounter: String? = null
        var combatEnd = false
        var pendingRoll: Pair<String, Difficulty>? = null
        val narrationLines = mutableListOf<String>()
        val unrecognizedBrackets = mutableListOf<String>()

        val lines = reply.lines()
        for (line in lines) {
            val trimmed = line.trim().replace(Regex("\\*\\*"), "") // strip bold
            if (trimmed.startsWith("[ENCOUNTER:", ignoreCase = true)) {
                encounter = trimmed.substringAfter(":").substringBefore("]").trim()
                continue
            }
            if (trimmed.equals("[COMBAT END]", ignoreCase = true)) {
                combatEnd = true
                continue
            }

            val rollMatch = Regex("^\\[ROLL:\\s*(.*?)(?:,\\s*(.*?))?\\]", RegexOption.IGNORE_CASE).find(trimmed)
            if (rollMatch != null) {
                val skillRaw = rollMatch.groupValues[1].trim()
                val diffStr = rollMatch.groupValues.getOrNull(2)?.trim()
                val resolved = SkillResolver.resolve(skillRaw) ?: skillRaw
                pendingRoll = resolved to Difficulty.parse(diffStr)
                continue
            }

            if (trimmed.isNotBlank() || narrationLines.isNotEmpty()) {
                narrationLines.add(line)
            }
        }

        while (narrationLines.isNotEmpty() && narrationLines.last().isBlank()) {
            narrationLines.removeAt(narrationLines.lastIndex)
        }

        return DmParsedReply(
            narrationLines.joinToString("\n").trim(),
            pendingRoll,
            encounter,
            combatEnd,
            unrecognizedBrackets
        )
    }
}
