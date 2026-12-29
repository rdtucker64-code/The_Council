package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject

data class Session0Message(
    val fromUser: Boolean,
    val text: String,
    val suggestions: List<String> = emptyList(),
    val timestamp: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("fromUser", fromUser)
        put("text", text)
        put("suggestions", JSONArray(suggestions))
        put("timestamp", timestamp)
    }

    companion object {
        fun fromJson(o: JSONObject): Session0Message {
            val sugArr = o.optJSONArray("suggestions")
            val sugs = mutableListOf<String>()
            if (sugArr != null) {
                for (i in 0 until sugArr.length()) {
                    val s = sugArr.optString(i).trim()
                    if (s.isNotBlank()) sugs.add(s)
                }
            }
            return Session0Message(
                fromUser = o.optBoolean("fromUser", false),
                text = o.optString("text", ""),
                suggestions = sugs,
                timestamp = o.optLong("timestamp", System.currentTimeMillis())
            )
        }

        fun listToJson(messages: List<Session0Message>): JSONArray =
            JSONArray().apply { messages.forEach { put(it.toJson()) } }

        fun listFromJson(arr: JSONArray?): List<Session0Message> {
            if (arr == null) return emptyList()
            val out = mutableListOf<Session0Message>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                out.add(fromJson(obj))
            }
            return out
        }
    }
}

data class CampaignCanon(
    val settingAndTone: String = "",
    val coreThemes: String = "",
    val centralTension: String = "",
    val factionsAndGoals: String = "",
    val worldLoreAndRules: String = "",
    val keyPlacesAndNpcs: String = "",
    val playerCharacterTieIn: String = "",
    val avoid: String = ""
) {
    fun isEmpty(): Boolean =
        settingAndTone.isBlank() &&
            coreThemes.isBlank() &&
            centralTension.isBlank() &&
            factionsAndGoals.isBlank() &&
            worldLoreAndRules.isBlank() &&
            keyPlacesAndNpcs.isBlank() &&
            playerCharacterTieIn.isBlank() &&
            avoid.isBlank()

    fun hasContent(): Boolean = !isEmpty()

    fun toJson(): JSONObject = JSONObject().apply {
        put("settingAndTone", settingAndTone.trim())
        put("coreThemes", coreThemes.trim())
        put("centralTension", centralTension.trim())
        put("factionsAndGoals", factionsAndGoals.trim())
        put("worldLoreAndRules", worldLoreAndRules.trim())
        put("keyPlacesAndNpcs", keyPlacesAndNpcs.trim())
        put("playerCharacterTieIn", playerCharacterTieIn.trim())
        put("avoid", avoid.trim())
    }

    /**
     * Full canon block injected into CampaignBuilder rounds so locked facts are honored verbatim
     * while any omitted/open sections can be invented to fit the agreed themes.
     */
    fun toBuilderPromptBlock(): String {
        if (isEmpty()) return ""
        return buildString {
            append("CAMPAIGN CANON (DECIDED IN SESSION 0 — TREAT AS GROUND TRUTH):\n")
            append("Rules: Honor every locked fact below verbatim. Do NOT contradict or replace agreed names, faction goals, themes, or lore. Anything not listed below is OPEN and may be invented to fit these themes.\n")
            if (settingAndTone.isNotBlank()) append("- Setting & Tone: ${settingAndTone.trim()}\n")
            if (coreThemes.isNotBlank()) append("- Core Themes: ${coreThemes.trim()}\n")
            if (centralTension.isNotBlank()) append("- Central Tension: ${centralTension.trim()}\n")
            if (factionsAndGoals.isNotBlank()) append("- Factions & Goals: ${factionsAndGoals.trim()}\n")
            if (worldLoreAndRules.isNotBlank()) append("- World Lore & Rules: ${worldLoreAndRules.trim()}\n")
            if (keyPlacesAndNpcs.isNotBlank()) append("- Key Places & NPCs: ${keyPlacesAndNpcs.trim()}\n")
            if (playerCharacterTieIn.isNotBlank()) append("- Player Character / Tie-In: ${playerCharacterTieIn.trim()}\n")
            if (avoid.isNotBlank()) append("- Avoid / Non-Negotiables: ${avoid.trim()}\n")
        }.trimEnd()
    }

    /**
     * Compact digest for live-play generators (NestedArcGenerator, DndTownService, PromptAssembler)
     * that stays tightly within on-device token budgets.
     */
    fun toCompactDigest(maxChars: Int = 420): String {
        if (isEmpty()) return ""
        val parts = mutableListOf<String>()
        if (settingAndTone.isNotBlank()) parts.add("Setting: ${settingAndTone.trim()}")
        if (coreThemes.isNotBlank()) parts.add("Themes: ${coreThemes.trim()}")
        if (centralTension.isNotBlank()) parts.add("Tension: ${centralTension.trim()}")
        if (factionsAndGoals.isNotBlank()) parts.add("Factions: ${factionsAndGoals.trim()}")
        if (worldLoreAndRules.isNotBlank()) parts.add("Lore: ${worldLoreAndRules.trim()}")
        if (avoid.isNotBlank()) parts.add("Avoid: ${avoid.trim()}")
        val joined = parts.joinToString(" | ")
        return if (joined.length <= maxChars) joined else joined.take(maxChars - 1).trimEnd() + "…"
    }

    fun toKbNoteFields(): LinkedHashMap<String, String> = LinkedHashMap<String, String>().apply {
        put("Setting & Tone", settingAndTone.trim().ifBlank { OPEN_MARKER })
        put("Core Themes", coreThemes.trim().ifBlank { OPEN_MARKER })
        put("Central Tension", centralTension.trim().ifBlank { OPEN_MARKER })
        put("Factions & Goals", factionsAndGoals.trim().ifBlank { OPEN_MARKER })
        put("World Lore & Rules", worldLoreAndRules.trim().ifBlank { OPEN_MARKER })
        put("Key Places & NPCs", keyPlacesAndNpcs.trim().ifBlank { OPEN_MARKER })
        put("Player Character / Tie-In", playerCharacterTieIn.trim().ifBlank { OPEN_MARKER })
        put("Avoid", avoid.trim().ifBlank { OPEN_MARKER })
    }

    fun extractSuggestedHeroNotes(): String = playerCharacterTieIn.trim()

    companion object {
        const val KB_TITLE = "World Canon"
        const val KB_TOPIC = "World"
        const val OPEN_MARKER = "Open (Gemma decides)"

        fun cleanField(raw: String?): String {
            val s = raw.orEmpty().trim()
            if (s.isBlank()) return ""
            val low = s.lowercase()
            if (low == "open" ||
                low == "none" ||
                low == "n/a" ||
                low == "tbd" ||
                low == "not discussed" ||
                low == "undecided" ||
                low.startsWith("open (") ||
                low.startsWith("open —") ||
                low.startsWith("open -")
            ) {
                return ""
            }
            return s
        }

        fun fromJson(o: JSONObject?): CampaignCanon {
            if (o == null) return CampaignCanon()
            return CampaignCanon(
                settingAndTone = cleanField(o.optString("settingAndTone")),
                coreThemes = cleanField(o.optString("coreThemes")),
                centralTension = cleanField(o.optString("centralTension")),
                factionsAndGoals = cleanField(o.optString("factionsAndGoals")),
                worldLoreAndRules = cleanField(o.optString("worldLoreAndRules")),
                keyPlacesAndNpcs = cleanField(o.optString("keyPlacesAndNpcs")),
                playerCharacterTieIn = cleanField(o.optString("playerCharacterTieIn")),
                avoid = cleanField(o.optString("avoid"))
            )
        }

        fun fromKbNoteFields(fields: Map<String, String>): CampaignCanon {
            val lf = fields.mapKeys { it.key.lowercase().trim() }
            fun pick(vararg keys: String): String {
                for (k in keys) {
                    val v = cleanField(lf[k])
                    if (v.isNotBlank()) return v
                }
                return ""
            }
            return CampaignCanon(
                settingAndTone = pick("setting & tone", "setting and tone", "setting", "tone"),
                coreThemes = pick("core themes", "themes", "campaign themes"),
                centralTension = pick("central tension", "central tension / threat", "threat", "conflict"),
                factionsAndGoals = pick("factions & goals", "factions and goals", "factions"),
                worldLoreAndRules = pick("world lore & rules", "world lore and rules", "lore", "world rules"),
                keyPlacesAndNpcs = pick("key places & npcs", "key places and npcs", "places & npcs", "anchors"),
                playerCharacterTieIn = pick("player character / tie-in", "player character", "character tie-in", "hero"),
                avoid = pick("avoid", "avoid / non-negotiables", "non-negotiables")
            )
        }

        fun fromBuildState(buildState: String): CampaignCanon {
            if (buildState.isBlank()) return CampaignCanon()
            return try {
                val root = JSONObject(buildState)
                fromJson(root.optJSONObject("canon"))
            } catch (_: Throwable) {
                CampaignCanon()
            }
        }

        fun parseLabeledLines(raw: String): LinkedHashMap<String, String> {
            val out = LinkedHashMap<String, String>()
            var currentKey: String? = null
            for (line in raw.lines()) {
                val trimmed = line.trim().removePrefix("-").removePrefix("•").trim()
                if (trimmed.isBlank()) continue
                val colonIdx = trimmed.indexOf(':')
                if (colonIdx in 1..40) {
                    val key = trimmed.substring(0, colonIdx).replace("*", "").trim()
                    val value = trimmed.substring(colonIdx + 1).replace("*", "").trim()
                    if (key.isNotBlank()) {
                        currentKey = key
                        out[key] = value
                        continue
                    }
                }
                if (currentKey != null) {
                    val prev = out[currentKey].orEmpty()
                    out[currentKey!!] = if (prev.isBlank()) trimmed else "$prev $trimmed"
                }
            }
            return out
        }

        /**
         * Reads the live Campaign Canon from the pinned World Canon KB note first (so player edits
         * in the Journal immediately take effect), falling back to buildState JSON.
         */
        suspend fun loadActive(
            campaignId: String,
            kbDao: KbEntryDao,
            campaignDao: CampaignDao? = null
        ): CampaignCanon {
            val kbNote = runCatching {
                kbDao.getAllForKb(campaignKbId(campaignId))
                    .firstOrNull { it.title.equals(KB_TITLE, ignoreCase = true) }
            }.getOrNull()
            if (kbNote != null) {
                val parsed = fromKbNoteFields(parseLabeledLines(kbNote.content))
                if (parsed.hasContent()) return parsed
            }
            val camp = runCatching { campaignDao?.getById(campaignId) }.getOrNull()
            return if (camp != null) fromBuildState(camp.buildState) else CampaignCanon()
        }
    }
}

fun CampaignEntity.inSession0Draft(): Boolean {
    if (buildState.isBlank()) return false
    return try {
        val root = JSONObject(buildState)
        root.optBoolean("session0Active", false) && !root.optBoolean("complete", false)
    } catch (_: Throwable) {
        false
    }
}

object Session0Prompts {
    const val SYSTEM_PROMPT =
        "You are a collaborative tabletop RPG co-designer running a Session 0 brainstorm for an Open World campaign.\n" +
        "Your job is to help the player shape the big-picture themes, tone, faction motivations, grounded world lore, and optional character tie-in BEFORE the world is generated.\n" +
        "GUIDING PILLARS (move through naturally, skipping anything the player wants left open):\n" +
        "1. Setting, atmosphere & core themes\n" +
        "2. Central regional tension & world rules (magic, tech, faiths, everyday life)\n" +
        "3. Major factions & what they genuinely want\n" +
        "4. Grounded cultures, NPCs, or starting region vibe\n" +
        "5. Optional player character concept or tie-in to the world\n\n" +
        "RULES:\n" +
        "- Keep replies concise (3 to 5 short sentences or brief bullets). Never write a wall of text.\n" +
        "- Write plain text only — never use markdown (**bold**, *italics*, or # headers).\n" +
        "- Acknowledge what the player just decided, then pitch 2 or 3 concrete, evocative options for the next open pillar.\n" +
        "- Never force the player to decide every detail; remind them anything left open will be generated to fit their themes.\n" +
        "- At the very end of EVERY reply, output a single line starting with SUGGESTIONS: followed by 3 short tappable reply options separated by ' | ' (each under 8 words). Include a 'Leave open, next topic' style option when moving between pillars.\n" +
        "Example ending:\n" +
        "SUGGESTIONS: Frontier guild rivalry | Dying empire power vacuum | Leave open, next topic"

    const val DISTILL_SYSTEM_PROMPT =
        "You are a precise campaign archivist. Read the Session 0 brainstorming conversation and extract ONLY what the player and designer actually agreed on as canon.\n" +
        "Rules:\n" +
        "- Do NOT invent new details that were not agreed upon.\n" +
        "- If a topic was not discussed or the player chose to leave it open, write exactly: OPEN\n" +
        "- Keep each filled field concise and concrete (1 to 3 sentences).\n" +
        "Output EXACTLY these 8 labeled lines and nothing else:\n" +
        "Setting & Tone: <world premise, era/tech/magic level, mood, or OPEN>\n" +
        "Core Themes: <2 to 4 overarching campaign themes, or OPEN>\n" +
        "Central Tension: <regional threat, conflict, or driving pressure, or OPEN>\n" +
        "Factions & Goals: <agreed factions, ideologies, and concrete goals, or OPEN>\n" +
        "World Lore & Rules: <agreed history, cultures, religions, magic/tech rules, NPC worldview, or OPEN>\n" +
        "Key Places & NPCs: <any named starting town, landmarks, or NPCs agreed on, or OPEN>\n" +
        "Player Character / Tie-In: <any agreed PC concept, role, faction/faith tie, or personal goal, or OPEN>\n" +
        "Avoid: <anything the player explicitly ruled out or wants avoided, or OPEN>"

    fun openingUserPrompt(input: BuildInput): String = buildString {
        append("Start the Session 0 open-world brainstorm.\n")
        if (input.name.isNotBlank()) append("Working title: ${input.name}\n")
        if (input.genres.isNotEmpty()) append("Genre hints: ${input.genres.joinToString(", ")}\n")
        if (input.idea.isNotBlank()) {
            append("Player's initial seed idea: ${input.idea}\n")
            append("React enthusiastically to this seed, reflect back the core vibe you hear, and pitch 2 or 3 concrete angles to sharpen the setting & core themes.")
        } else {
            append("The player left the idea blank and wants inspiration.\n")
            append("Pitch 3 distinct, grounded open-world campaign concepts with strong themes and ask which direction sparks interest (or if they want to blend them).")
        }
    }

    fun conversationTurnPrompt(
        input: BuildInput,
        history: List<Session0Message>,
        latestUserMessage: String
    ): String = buildString {
        if (input.name.isNotBlank() || input.genres.isNotEmpty() || input.idea.isNotBlank()) {
            append("INITIAL SEEDS:\n")
            if (input.name.isNotBlank()) append("- Title: ${input.name}\n")
            if (input.genres.isNotEmpty()) append("- Genres: ${input.genres.joinToString(", ")}\n")
            if (input.idea.isNotBlank()) append("- Idea: ${input.idea}\n")
            append("\n")
        }
        append("CONVERSATION SO FAR:\n")
        // Keep the most recent turns within a tight budget for fast on-device inference
        val recent = history.takeLast(12)
        for (msg in recent) {
            val speaker = if (msg.fromUser) "Player" else "Designer"
            append("$speaker: ${msg.text.trim()}\n")
        }
        append("Player: ${latestUserMessage.trim()}\n\n")
        append("Respond as Designer. Confirm what's now canon if the player chose something, pitch 2-3 concrete ideas for the next open pillar, and end with SUGGESTIONS: opt1 | opt2 | opt3")
    }

    fun distillUserPrompt(input: BuildInput, history: List<Session0Message>): String = buildString {
        if (input.name.isNotBlank()) append("Working title: ${input.name}\n")
        if (input.genres.isNotEmpty()) append("Genre hints: ${input.genres.joinToString(", ")}\n")
        if (input.idea.isNotBlank()) append("Initial seed: ${input.idea}\n")
        append("\nSESSION 0 TRANSCRIPT:\n")
        for (msg in history.takeLast(24)) {
            val speaker = if (msg.fromUser) "Player" else "Designer"
            append("$speaker: ${msg.text.trim()}\n")
        }
        append("\nExtract the agreed Campaign Canon into the 8 labeled fields.")
    }

    fun parseReply(raw: String): Pair<String, List<String>> {
        val clean = raw.trim()
        if (clean.isBlank()) {
            return "Let's shape your open world together. What kind of tone or central conflict sounds fun?" to
                listOf("Gritty frontier politics", "Ancient ruins & rival guilds", "Leave open, next topic")
        }
        val markerRegex = Regex("(?im)^\\s*SUGGESTIONS\\s*:\\s*(.+)$")
        val match = markerRegex.find(clean)
        if (match != null) {
            val body = BeatTextCleaner.stripMarkdown(clean.substring(0, match.range.first))
            val sugLine = match.groupValues[1].trim()
            val sugs = sugLine.split("|", ";")
                .map { BeatTextCleaner.stripMarkdown(it).trim().trim('"', '\'', '-', '•') }
                .filter { it.isNotBlank() }
                .distinct()
                .take(4)
            return body.ifBlank { BeatTextCleaner.stripMarkdown(clean) } to (sugs.ifEmpty { defaultSuggestions() })
        }
        return BeatTextCleaner.stripMarkdown(clean) to defaultSuggestions()
        return clean to defaultSuggestions()
    }

    private fun defaultSuggestions(): List<String> = listOf(
        "Build on this direction",
        "Show me another angle",
        "Leave open, next topic"
    )

    fun parseDistilledCanon(raw: String): CampaignCanon {
        val fields = CampaignCanon.parseLabeledLines(raw)
        return CampaignCanon.fromKbNoteFields(fields)
    }
}
