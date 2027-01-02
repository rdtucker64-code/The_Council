package com.dmgallery.campfire

/**
 * Single allow-listed view over campaign KB entries, quest steps, and NPC profiles.
 * Prompt builders (TurnEngine, PromptAssembler, StoryRepository.buildStoryBlock,
 * NpcConversationEngine, buildCampaignTurnPrompt) MUST read campaign notes exclusively
 * through [PlayerSafeView] so DM-only fields, hidden motives, stats, and unfound clues
 * never enter LLM context.
 */
object PlayerSafeView {

    private val SECRET_FIELDS = setOf(
        "dm only",
        "dm-only",
        "dm_only",
        "secret",
        "secrets",
        "dm secret",
        "truth",
        "alibi",
        "revealed by",
        "stats",
        "motivation",
        "motive",
        "motives"
    )

    private val SECRET_TOPIC_PREFIXES = listOf("DM Only")

    private val OBJECTIVE_SPOILER_TAIL_REGEX = Regex(
        """(?i)\s*\((?:routes?|secret|truth|culprit|answer)\s*:[^)]*\)"""
    )

    fun isSecretTopic(topic: String): Boolean =
        SECRET_TOPIC_PREFIXES.any { topic.trim().startsWith(it, ignoreCase = true) }

    fun isSecretFieldKey(key: String): Boolean =
        key.trim().lowercase() in SECRET_FIELDS

    /**
     * Returns ONLY player-safe fields from [note]. Secret topics return an empty map.
     */
    fun fields(note: KbEntryEntity): Map<String, String> {
        if (isSecretTopic(note.topic)) return emptyMap()
        val data = KbNotes.getOrUpgradeData(note)
        val out = LinkedHashMap<String, String>()
        for ((k, v) in data.fields) {
            if (isSecretFieldKey(k)) continue
            val text = v.toString().trim()
            if (text.isNotBlank()) {
                out[k] = text
            }
        }
        return out
    }

    /**
     * Inverse of [fields]: returns secret values for app-side [SecretIndex] and leak tests ONLY.
     * NEVER inject the return value into any LLM prompt.
     */
    fun secretFields(note: KbEntryEntity): Map<String, String> {
        val data = KbNotes.getOrUpgradeData(note)
        val out = LinkedHashMap<String, String>()
        val wholeNoteIsSecret = isSecretTopic(note.topic)
        for ((k, v) in data.fields) {
            if (!wholeNoteIsSecret && !isSecretFieldKey(k)) continue
            val text = v.toString().trim()
            if (text.isNotBlank()) {
                out[k] = text
            }
        }
        if (wholeNoteIsSecret && out.isEmpty() && note.content.isNotBlank()) {
            out["content"] = note.content.trim()
        }
        return out
    }

    /**
     * Collects all secret strings across campaign KB notes and unfound non-plain-sight clues
     * for [SecretIndex] leak checking and prompt-safety tests.
     */
    fun secretStringsForCampaign(
        entries: List<KbEntryEntity>,
        unfoundClues: List<ClueEntity>
    ): List<String> {
        val out = ArrayList<String>()
        for (entry in entries) {
            for ((k, v) in secretFields(entry)) {
                // Skip mechanical stat lines (HP/AC) which aren't narrative secrets
                if (k.equals("Stats", ignoreCase = true)) continue
                if (v.length >= 8) out.add(v)
            }
        }
        for (clue in unfoundClues) {
            if (clue.found || clue.plainSight) continue
            if (clue.text.trim().length >= 8) out.add(clue.text.trim())
        }
        return out.distinct()
    }

    /**
     * Produces a spoiler-free player-facing objective string when [QuestStepEntity.playerText]
     * is empty (e.g. for legacy/debug fixtures or builder fallback).
     */
    fun sanitizeObjective(rawStepText: String, locationName: String): String {
        val clean = OBJECTIVE_SPOILER_TAIL_REGEX.replace(rawStepText, "")
            .replace(Regex("""(?i)\b(?:dm only|secret|truth)\s*:.*$"""), "")
            .trim()
        if (clean.isBlank()) {
            return if (locationName.isNotBlank()) "Investigate $locationName." else "Explore and advance the story."
        }
        return clean
    }

    private val INTERNAL_BRACKET_ID_REGEX = Regex(
        """\s*\[(?:(?:sea|job|ev|q|shop|npc|loc|fac|clue|ep|arc|hp|cbt)_[A-Za-z0-9_.\-]+|[A-Za-z0-9]+_(?:L|N|Q|F|E|C|S)\d+[A-Za-z0-9_.\-]*)\]""",
        RegexOption.IGNORE_CASE
    )
    private val RAW_SOURCE_PAREN_REGEX = Regex(
        """\s*\((?:NOTICE_BOARD|NPC_CONVERSATION|NPC|APP|SCRIBE|DM_LLM|PLAYER)\)""",
        RegexOption.IGNORE_CASE
    )
    private val DAY_PREFIX_REGEX = Regex("""^\s*\[Day\s+\d+\]\s*""", RegexOption.IGNORE_CASE)

    /**
     * Strips internal entity/quest IDs, raw event source tags, and bracketed machine prefixes
     * from player-facing summaries, journal lines, and prompt memory snippets.
     */
    fun stripInternalTokens(raw: String): String {
        if (raw.isBlank()) return raw
        return raw
            .replace(DAY_PREFIX_REGEX, "")
            .replace(INTERNAL_BRACKET_ID_REGEX, "")
            .replace(RAW_SOURCE_PAREN_REGEX, "")
            .replace(Regex("""\s+([.,;:!?])"""), "$1")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
    }
}
