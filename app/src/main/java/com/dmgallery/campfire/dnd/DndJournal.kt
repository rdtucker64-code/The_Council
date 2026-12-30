package com.dmgallery.campfire

data class QuestStepJournalItem(
    val rosterId: String,
    val idx: Int,
    val text: String,
    val status: String, // "PENDING", "ACTIVE", "DONE", "SKIPPED"
    val routes: List<String> = emptyList()
)

data class QuestJournalItem(
    val id: String,
    val title: String,
    val status: String, // "active", "offered", "lead", "completed", "failed"
    val goal: String,
    val nextStep: String,
    val clues: List<String>,
    val rosterId: String = "",
    val steps: List<QuestStepJournalItem> = emptyList(),
    val currentStepText: String = "",
    val giverName: String = "",
    val targetPlaceName: String = "",
    val rewardSummary: String = "",
    val deadlineSummary: String = "",
    val rawQuestId: String = "",
    val isPinned: Boolean = false,
    val currentBeatType: String = "",
    val entryOrComplicationBadge: String = "",
    val activeCrawlTitle: String? = null,
    val activeCrawlObjective: String? = null,
    val worldOutcomeSummary: String? = null,
    val briefing: OneShotBriefing? = null,
    val evidenceCount: Int = 0,
    val evidenceTargetCount: Int = 0,
    val liveRuleSummary: String = ""
)

data class WorldChangeAndRumorItem(
    val title: String,
    val detail: String,
    val kind: String // "RUMOR" or "WORLD_CHANGE"
)

data class NpcLink(
    val otherName: String,
    val relation: String,
    val isEnded: Boolean
)

data class NpcJournalItem(
    val id: String,
    val name: String,
    val role: String,
    val attitudeWord: String,
    val attitudeScore: Int,
    val lastInteraction: String,
    val lastSeenLocation: String,
    val links: List<NpcLink>,
    val personality: String = "",
    val motivation: String = "",
    val learnedNotes: List<String> = emptyList(),
    val voice: String = "",
    val shopName: String = "",
    val shopWares: List<String> = emptyList(),
    val isRival: Boolean = false
)

data class PlaceJournalItem(
    val id: String,
    val name: String,
    val description: String,
    val peopleLastSeen: List<String>,
    val lockedReason: String = "",
    val settlementAttitudeWord: String = "",
    val shopSummaries: List<String> = emptyList()
)

data class UnattachedClueJournalItem(
    val id: String,
    val title: String,
    val text: String,
    val locationName: String = ""
)

data class VisitedPlaceJournalItem(
    val id: String,
    val name: String,
    val description: String,
    val controllingFaction: String = "",
    val peopleLastSeen: List<String> = emptyList(),
    val recentNotes: List<String> = emptyList()
)

object DndJournal {

    private val RUMOR_TAG_SUFFIX_REGEX = Regex(
        "\\s*\\((?:urgent\\s+rumor|developing\\s+rumor|rumor)\\)\\s*$",
        RegexOption.IGNORE_CASE
    )
    private val META_EPISODE_REGEX = Regex("\\bepisodes\\b", RegexOption.IGNORE_CASE)
    private val META_EPISODE_SINGULAR_REGEX = Regex("\\bepisode\\b", RegexOption.IGNORE_CASE)
    private val META_SEASON_REGEX = Regex("\\bseasons\\b", RegexOption.IGNORE_CASE)
    private val META_SEASON_SINGULAR_REGEX = Regex("\\bseason\\b", RegexOption.IGNORE_CASE)
    private val META_ARC_REGEX = Regex("\\barcs\\b", RegexOption.IGNORE_CASE)
    private val META_ARC_SINGULAR_REGEX = Regex("\\barc\\b", RegexOption.IGNORE_CASE)
    private val META_ACT_REGEX = Regex("\\bacts\\b", RegexOption.IGNORE_CASE)
    private val META_ACT_SINGULAR_REGEX = Regex("\\bact\\b", RegexOption.IGNORE_CASE)
    private val META_AGENDA_REGEX = Regex("\\bagendas\\b", RegexOption.IGNORE_CASE)
    private val META_AGENDA_SINGULAR_REGEX = Regex("\\bagenda\\b", RegexOption.IGNORE_CASE)

    /**
     * Strips meta terminology (`episode`, `season`, `arc`, `act`, `agenda`) and urgency-countdown tags
     * from player-facing journal text so the journal reads strictly like an adventurer's own notes.
     */
    fun scrubPlayerMetaTerms(raw: String): String {
        if (raw.isBlank()) return ""
        return raw
            .replace(RUMOR_TAG_SUFFIX_REGEX, "")
            .replace(META_EPISODE_REGEX, "ventures")
            .replace(META_EPISODE_SINGULAR_REGEX, "venture")
            .replace(META_SEASON_REGEX, "campaigns")
            .replace(META_SEASON_SINGULAR_REGEX, "campaign")
            .replace(META_ARC_REGEX, "leads")
            .replace(META_ARC_SINGULAR_REGEX, "lead")
            .replace(META_ACT_REGEX, "deeds")
            .replace(META_ACT_SINGULAR_REGEX, "move")
            .replace(META_AGENDA_REGEX, "plans")
            .replace(META_AGENDA_SINGULAR_REGEX, "plan")
            .trim()
    }

    private val PRESENT_SPLIT_REGEX = Regex("[,;&]|\\s+and\\s+", RegexOption.IGNORE_CASE)

    fun splitPresentNpcs(presentStr: String): List<String> {
        if (presentStr.isBlank()) return emptyList()
        return presentStr.split(PRESENT_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.isNotBlank() }
    }

    fun filterSpoilers(fields: Map<String, Any>): Map<String, Any> {
        val clean = LinkedHashMap<String, Any>()
        for ((k, v) in fields) {
            if (k.equals("DM only", ignoreCase = true) ||
                k.equals("DM-only", ignoreCase = true) ||
                k.equals("Knows", ignoreCase = true) ||
                k.equals("Secret", ignoreCase = true)
            ) {
                continue
            }
            clean[k] = v
        }
        return clean
    }

    private fun isYes(value: Any?): Boolean {
        if (value == null) return false
        val str = value.toString().trim().lowercase()
        return str.startsWith("yes") || str == "true"
    }

    fun isSecretValue(value: Any?): Boolean {
        if (value == null) return false
        return when (value) {
            is List<*> -> value.any {
                val item = it?.toString()?.trim()?.lowercase().orEmpty()
                item == "yes" || item == "true" || item == "secret"
            }
            else -> {
                val str = value.toString().trim().lowercase()
                str == "yes" || str == "true" || str == "secret"
            }
        }
    }
}
