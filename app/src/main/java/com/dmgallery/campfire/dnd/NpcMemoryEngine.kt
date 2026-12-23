package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject

enum class NpcBeliefSource {
    FIRSTHAND,
    COMMON_KNOWLEDGE,
    PLAYER_CLAIM,
    TOLD_BY_PLAYER,
    RUMOR
}

enum class NpcBeliefTrust {
    BELIEVED,
    SKEPTICAL,
    DOUBTED
}

data class NpcBeliefEntry(
    val text: String,
    val source: NpcBeliefSource = NpcBeliefSource.FIRSTHAND,
    val trust: NpcBeliefTrust = NpcBeliefTrust.BELIEVED
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("text", text)
        put("source", source.name)
        put("trust", trust.name)
    }

    companion object {
        fun fromJson(o: JSONObject?): NpcBeliefEntry? {
            if (o == null) return null
            val t = o.optString("text").trim()
            if (t.isBlank()) return null
            val src = runCatching { NpcBeliefSource.valueOf(o.optString("source", "FIRSTHAND")) }
                .getOrDefault(NpcBeliefSource.FIRSTHAND)
            val tr = runCatching { NpcBeliefTrust.valueOf(o.optString("trust", "BELIEVED")) }
                .getOrDefault(NpcBeliefTrust.BELIEVED)
            return NpcBeliefEntry(text = t, source = src, trust = tr)
        }
    }
}

data class NpcPlayerMemory(
    val hasMetPlayer: Boolean = false,
    val knownPlayerName: String = "",
    val knownPlayerRole: String = "",
    val sharedHistory: String = "",
    val factsAboutPlayer: List<NpcBeliefEntry> = emptyList(),
    val playerClaims: List<NpcBeliefEntry> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("hasMetPlayer", hasMetPlayer)
        if (knownPlayerName.isNotBlank()) put("knownPlayerName", knownPlayerName)
        if (knownPlayerRole.isNotBlank()) put("knownPlayerRole", knownPlayerRole)
        if (sharedHistory.isNotBlank()) put("sharedHistory", sharedHistory)
        if (factsAboutPlayer.isNotEmpty()) {
            val arr = JSONArray()
            factsAboutPlayer.takeLast(NpcMemoryEngine.MAX_PLAYER_FACTS).forEach { arr.put(it.toJson()) }
            put("factsAboutPlayer", arr)
        }
        if (playerClaims.isNotEmpty()) {
            val arr = JSONArray()
            playerClaims.takeLast(NpcMemoryEngine.MAX_PLAYER_FACTS).forEach { arr.put(it.toJson()) }
            put("claims", arr)
        }
    }

    companion object {
        fun fromJson(o: JSONObject?): NpcPlayerMemory {
            if (o == null) return NpcPlayerMemory()
            val arr = o.optJSONArray("factsAboutPlayer") ?: JSONArray()
            val facts = (0 until arr.length()).mapNotNull { NpcBeliefEntry.fromJson(arr.optJSONObject(it)) }
            val claimsArr = o.optJSONArray("claims") ?: JSONArray()
            val claims = (0 until claimsArr.length()).mapNotNull { NpcBeliefEntry.fromJson(claimsArr.optJSONObject(it)) }
            return NpcPlayerMemory(
                hasMetPlayer = o.optBoolean("hasMetPlayer", false),
                knownPlayerName = o.optString("knownPlayerName").trim(),
                knownPlayerRole = o.optString("knownPlayerRole").trim(),
                sharedHistory = o.optString("sharedHistory").trim(),
                factsAboutPlayer = facts,
                playerClaims = claims
            )
        }
    }
}

/**
 * Strictly isolated per-NPC subjective memory across 6 separate buckets:
 * player, people, locations, factions, religions, and lore.
 * Updating an NPC's subjective memory NEVER mutates canonical world state or KB lore.
 */
data class NpcMemory(
    val playerMemory: NpcPlayerMemory = NpcPlayerMemory(),
    val peopleBeliefs: Map<String, List<NpcBeliefEntry>> = emptyMap(),
    val locationBeliefs: Map<String, List<NpcBeliefEntry>> = emptyMap(),
    val factionBeliefs: Map<String, List<NpcBeliefEntry>> = emptyMap(),
    val religionBeliefs: Map<String, List<NpcBeliefEntry>> = emptyMap(),
    val loreBeliefs: Map<String, List<NpcBeliefEntry>> = emptyMap()
) {
    fun isEmpty(): Boolean =
        !playerMemory.hasMetPlayer &&
            playerMemory.knownPlayerName.isBlank() &&
            playerMemory.knownPlayerRole.isBlank() &&
            playerMemory.sharedHistory.isBlank() &&
            playerMemory.factsAboutPlayer.isEmpty() &&
            playerMemory.playerClaims.isEmpty() &&
            peopleBeliefs.isEmpty() &&
            locationBeliefs.isEmpty() &&
            factionBeliefs.isEmpty() &&
            religionBeliefs.isEmpty() &&
            loreBeliefs.isEmpty()

    fun toJson(): JSONObject = JSONObject().apply {
        put("player", playerMemory.toJson())
        if (peopleBeliefs.isNotEmpty()) put("people", encodeBucket(peopleBeliefs, NpcMemoryEngine.MAX_PEOPLE_KEYS))
        if (locationBeliefs.isNotEmpty()) put("locations", encodeBucket(locationBeliefs, NpcMemoryEngine.MAX_LOCATION_KEYS))
        if (factionBeliefs.isNotEmpty()) put("factions", encodeBucket(factionBeliefs, NpcMemoryEngine.MAX_FACTION_KEYS))
        if (religionBeliefs.isNotEmpty()) put("religions", encodeBucket(religionBeliefs, NpcMemoryEngine.MAX_RELIGION_KEYS))
        if (loreBeliefs.isNotEmpty()) put("lore", encodeBucket(loreBeliefs, NpcMemoryEngine.MAX_LORE_KEYS))
    }

    companion object {
        private fun encodeBucket(map: Map<String, List<NpcBeliefEntry>>, maxKeys: Int): JSONObject {
            val out = JSONObject()
            map.entries.toList().takeLast(maxKeys).forEach { (k, list) ->
                val arr = JSONArray()
                list.takeLast(NpcMemoryEngine.MAX_BELIEFS_PER_SUBJECT).forEach { arr.put(it.toJson()) }
                if (arr.length() > 0) out.put(k, arr)
            }
            return out
        }

        private fun decodeBucket(o: JSONObject?): Map<String, List<NpcBeliefEntry>> {
            if (o == null) return emptyMap()
            val out = LinkedHashMap<String, List<NpcBeliefEntry>>()
            val keys = o.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val arr = o.optJSONArray(k) ?: continue
                val entries = (0 until arr.length()).mapNotNull { NpcBeliefEntry.fromJson(arr.optJSONObject(it)) }
                if (entries.isNotEmpty()) out[k] = entries
            }
            return out
        }

        fun fromJson(o: JSONObject?): NpcMemory {
            if (o == null) return NpcMemory()
            return NpcMemory(
                playerMemory = NpcPlayerMemory.fromJson(o.optJSONObject("player")),
                peopleBeliefs = decodeBucket(o.optJSONObject("people")),
                locationBeliefs = decodeBucket(o.optJSONObject("locations")),
                factionBeliefs = decodeBucket(o.optJSONObject("factions")),
                religionBeliefs = decodeBucket(o.optJSONObject("religions")),
                loreBeliefs = decodeBucket(o.optJSONObject("lore"))
            )
        }
    }
}

/**
 * Read-only, PlayerSafeView-filtered granular chunks of canonical world truth.
 * Never includes DM-only secrets, hidden motives, alibis, or unfound clues.
 */
data class WorldPersonChunk(
    val id: String,
    val name: String,
    val publicRole: String,
    val locationId: String = "",
    val factionId: String = ""
)

data class WorldLocationChunk(
    val id: String,
    val name: String,
    val surfaceLine: String,
    val featureHint: String = ""
)

data class WorldFactionChunk(
    val id: String,
    val name: String,
    val goalLine: String = "",
    val leaderLine: String = "",
    val methodsLine: String = "",
    val resourcesLine: String = ""
)

data class WorldReligionChunk(
    val id: String = "",
    val name: String,
    val isSmallCult: Boolean = false,
    val scaleLine: String = "",
    val deityLine: String = "",
    val tenetsLine: String = "",
    val leaderLine: String = "",
    val followersLine: String = ""
)

data class WorldLoreChunk(
    val title: String,
    val headlineLine: String,
    val detailLine: String = ""
)

data class WorldMemoryCatalog(
    val people: List<WorldPersonChunk> = emptyList(),
    val locations: List<WorldLocationChunk> = emptyList(),
    val factions: List<WorldFactionChunk> = emptyList(),
    val religions: List<WorldReligionChunk> = emptyList(),
    val lore: List<WorldLoreChunk> = emptyList()
)

object NpcMemoryEngine {

    const val MAX_PLAYER_FACTS = 4
    const val MAX_PEOPLE_KEYS = 6
    const val MAX_LOCATION_KEYS = 5
    const val MAX_FACTION_KEYS = 4
    const val MAX_RELIGION_KEYS = 4
    const val MAX_LORE_KEYS = 4
    const val MAX_BELIEFS_PER_SUBJECT = 2

    private val NON_NAME_WORDS = setOf(
        "a", "an", "the", "here", "there", "looking", "trying", "asking", "sorry", "glad",
        "fine", "good", "well", "not", "just", "only", "still", "very", "really", "sure",
        "your", "my", "our", "their", "this", "that", "new", "old", "local", "ready",
        "investigating", "working", "helping", "leaving", "coming", "going", "back", "done",
        "captain", "inspector", "guard", "detective", "security", "officer", "marshal", "mayor",
        "sheriff", "doctor", "priest", "merchant", "smith", "blacksmith", "traveler", "stranger",
        "friend", "ally", "partner", "boss", "chief", "leader", "agent", "king", "queen", "lord"
    )

    private val SELF_INTRO_NAME_REGEX = Regex(
        """(?i)\b(?:my\s+name\s+is|call\s+me|name'?s|i'?m|i\s+am)\s+([A-Z][a-z]{2,16}(?:\s+[A-Z][a-z]{2,16})?)\b"""
    )

    private val SELF_INTRO_LOWER_NAME_REGEX = Regex(
        """(?i)\b(?:my\s+name\s+is|call\s+me|name'?s)\s+([a-z]{3,16}(?:\s+[a-z]{3,16})?)\b"""
    )

    private val ROLE_CLAIM_REGEX = Regex(
        """(?i)\b(?:i'?m|i\s+am)\s+(?:the|a|an)\s+([a-z][a-z'\-\s]{2,42}?)(?:[.,!?;]|(?:\s+(?:here|aboard|on|of|for|and|who|we|we'?ve|with)\b)|$)"""
    )

    private val PURE_QUESTION_START_REGEX = Regex(
        """(?i)^\s*(?:what|who|where|when|why|how|did|do|does|can|could|would|will|is|are|was|were|have|has|any|seen|heard|know|tell\s+me|what's|who's|where's)\b"""
    )

    fun normalizeSubjectKey(raw: String): String =
        raw.trim().lowercase().replace(Regex("\\s+"), " ")

    private fun firstSentence(text: String, maxChars: Int = 140): String {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        if (clean.isBlank()) return ""
        val idx = clean.indexOfFirst { it == '.' || it == '!' || it == '?' }
        val cut = if (idx in 8 until clean.length) clean.substring(0, idx + 1) else clean
        return if (cut.length > maxChars) cut.take(maxChars - 1).trimEnd() + "…" else cut
    }

    private fun secondSentence(text: String, maxChars: Int = 140): String {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        val idx = clean.indexOfFirst { it == '.' || it == '!' || it == '?' }
        if (idx < 0 || idx >= clean.length - 4) return ""
        val rest = clean.substring(idx + 1).trim()
        return firstSentence(rest, maxChars)
    }

    private fun stripSecretSentences(
        raw: String,
        entityId: String,
        secretIndex: SecretIndex
    ): String {
        val clean = raw.trim().replace(Regex("\\s+"), " ")
        if (clean.isBlank()) return ""
        val sentences = clean.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.isNotBlank() }
        val kept = ArrayList<String>(sentences.size)
        for (sentence in sentences) {
            val leaked = secretIndex.findLeakedSnippets(sentence).isNotEmpty() || containsSecretRoleMarker(sentence)
            if (leaked) {
                runCatching {
                    android.util.Log.w("NpcMemoryEngine", "Dropped secret sentence for entity=$entityId: ${sentence.take(120)}")
                }
            } else {
                kept.add(sentence)
            }
        }
        return kept.joinToString(" ")
    }

    /**
     * Builds a strictly read-only, PlayerSafeView-filtered granular catalog of canonical world entities.
     * Drops any individual sentence matching [SecretIndex] or secret markers without dropping whole entities.
     */
    fun buildWorldCatalog(
        npcs: List<NpcEntity>,
        locations: List<LocationEntity>,
        factions: List<FactionEntity>,
        kbEntries: List<KbEntryEntity>,
        npcProfiles: Map<String, NpcCharacterProfile> = emptyMap(),
        unfoundClues: List<ClueEntity> = emptyList()
    ): WorldMemoryCatalog {
        val secretIndex = SecretIndex(PlayerSafeView.secretStringsForCampaign(kbEntries, unfoundClues))

        val safePeople = npcs.map { npc ->
            val prof = npcProfiles[npc.id]
            val role = prof?.publicRole?.takeIf { it.isNotBlank() }
                ?: npc.role.takeIf { it.isNotBlank() && !containsSecretRoleMarker(it) }
                ?: "local resident"
            WorldPersonChunk(
                id = npc.id,
                name = npc.name,
                publicRole = role,
                locationId = npc.lastSeenLocationId.ifBlank { npc.homeLocationId },
                factionId = npc.factionId
            )
        }

        val safeLocations = locations.map { loc ->
            val cleanBase = stripSecretSentences(loc.baseDescription, loc.id, secretIndex)
            val cleanRegion = stripSecretSentences(loc.region, loc.id, secretIndex)
            val desc = cleanBase.ifBlank { cleanRegion }
            val surface = firstSentence(desc).ifBlank { loc.name }
            val feature = secondSentence(desc).ifBlank {
                if (cleanRegion.isNotBlank() && cleanBase.isNotBlank()) firstSentence(cleanRegion) else ""
            }
            WorldLocationChunk(
                id = loc.id,
                name = loc.name,
                surfaceLine = surface,
                featureHint = feature
            )
        }

        val factionKbByTitle = kbEntries
            .filter { it.topic.equals("Factions", ignoreCase = true) }
            .associateBy { normalizeSubjectKey(it.title) }
        val seenFactions = LinkedHashSet<String>()
        val safeFactions = buildList {
            for (f in factions) {
                val key = normalizeSubjectKey(f.name)
                if (key.isBlank() || !seenFactions.add(key)) continue
                val kbFields = factionKbByTitle[key]?.let { PlayerSafeView.fields(it) }.orEmpty()
                val rawGoal = kbFields["Goal"].orEmpty().ifBlank { f.goals.ifBlank { f.ideology } }
                add(
                    WorldFactionChunk(
                        id = f.id,
                        name = f.name,
                        goalLine = firstSentence(stripSecretSentences(rawGoal, f.id, secretIndex)),
                        leaderLine = firstSentence(stripSecretSentences(kbFields["Leader"].orEmpty(), f.id, secretIndex)),
                        methodsLine = firstSentence(stripSecretSentences(kbFields["Methods"].orEmpty(), f.id, secretIndex)),
                        resourcesLine = firstSentence(stripSecretSentences(kbFields["Resources"].orEmpty(), f.id, secretIndex))
                    )
                )
            }
            for ((key, entry) in factionKbByTitle) {
                if (!seenFactions.add(key)) continue
                val kbFields = PlayerSafeView.fields(entry)
                if (kbFields.isEmpty()) continue
                add(
                    WorldFactionChunk(
                        id = entry.id,
                        name = entry.title,
                        goalLine = firstSentence(stripSecretSentences(kbFields["Goal"].orEmpty(), entry.id, secretIndex)),
                        leaderLine = firstSentence(stripSecretSentences(kbFields["Leader"].orEmpty(), entry.id, secretIndex)),
                        methodsLine = firstSentence(stripSecretSentences(kbFields["Methods"].orEmpty(), entry.id, secretIndex)),
                        resourcesLine = firstSentence(stripSecretSentences(kbFields["Resources"].orEmpty(), entry.id, secretIndex))
                    )
                )
            }
        }

        val safeReligions = kbEntries
            .filter { it.topic.equals("Religions", ignoreCase = true) || it.topic.equals("Religion", ignoreCase = true) }
            .mapNotNull { entry ->
                val fields = PlayerSafeView.fields(entry)
                if (fields.isEmpty()) return@mapNotNull null
                val scale = fields["Scale"].orEmpty()
                val isCult = scale.contains("cult", ignoreCase = true) ||
                    scale.contains("sect", ignoreCase = true) ||
                    scale.contains("forgotten", ignoreCase = true)
                WorldReligionChunk(
                    id = entry.id,
                    name = entry.title,
                    isSmallCult = isCult,
                    scaleLine = firstSentence(stripSecretSentences(scale, entry.id, secretIndex)),
                    deityLine = firstSentence(stripSecretSentences(fields["Deity or Focus"].orEmpty(), entry.id, secretIndex)),
                    tenetsLine = firstSentence(stripSecretSentences(fields["Tenets"].orEmpty(), entry.id, secretIndex)),
                    leaderLine = firstSentence(stripSecretSentences(fields["Leader or Shrine"].orEmpty(), entry.id, secretIndex)),
                    followersLine = firstSentence(stripSecretSentences(fields["Followers"].orEmpty(), entry.id, secretIndex))
                )
            }

        val safeLore = kbEntries
            .filter {
                (it.topic.equals("Lore", ignoreCase = true) || it.topic.equals("World", ignoreCase = true)) &&
                    !PlayerSafeView.isSecretTopic(it.topic) &&
                    !it.title.equals(CampaignCanon.KB_TITLE, ignoreCase = true)
            }
            .mapNotNull { entry ->
                val fields = PlayerSafeView.fields(entry)
                val rawBody = fields["Notes"].orEmpty().ifBlank { fields.values.firstOrNull().orEmpty() }
                val cleanBody = stripSecretSentences(rawBody, entry.id, secretIndex)
                if (cleanBody.isBlank()) return@mapNotNull null
                WorldLoreChunk(
                    title = entry.title,
                    headlineLine = firstSentence(cleanBody),
                    detailLine = secondSentence(cleanBody)
                )
            }

        return WorldMemoryCatalog(
            people = safePeople,
            locations = safeLocations,
            factions = safeFactions,
            religions = safeReligions,
            lore = safeLore
        )
    }

    private fun containsSecretRoleMarker(text: String): Boolean {
        val lower = text.lowercase()
        return listOf("secret", "hidden", "spy", "traitor", "cultist", "disguise", "saboteur", "killer")
            .any { lower.contains(it) }
    }

    /**
     * Returns how this NPC refers to the player in the system prompt (replaces hardcoded "the traveler").
     */
    fun playerReferenceLabel(memory: NpcMemory): String =
        memory.playerMemory.knownPlayerName.ifBlank { "the person speaking to you" }

    /**
     * Formats the dedicated SPEAKING WITH block for the NPC system prompt — strictly separate from general Knows:.
     */
    fun formatSpeakingWithBlock(memory: NpcMemory): String {
        val pm = memory.playerMemory
        val identityLine = when {
            pm.knownPlayerName.isNotBlank() -> buildString {
                append(pm.knownPlayerName)
                val details = listOf(pm.knownPlayerRole, pm.sharedHistory).filter { it.isNotBlank() }
                if (details.isNotEmpty()) {
                    append(" (${details.joinToString(" — ")})")
                }
            }
            pm.hasMetPlayer && pm.knownPlayerRole.isNotBlank() ->
                "a familiar ${pm.knownPlayerRole} you've spoken with before (name unknown)"
            pm.hasMetPlayer ->
                "a familiar face you've spoken with earlier (name unknown)"
            pm.knownPlayerRole.isNotBlank() ->
                "a ${pm.knownPlayerRole} you haven't met formally yet (name unknown)"
            else ->
                "a stranger you haven't met yet (name unknown)"
        }
        val witnessedLines = pm.factsAboutPlayer.takeLast(3).map { formatBeliefEntry(it) }
        val claimLines = pm.playerClaims.takeLast(3).map { formatBeliefEntry(it) }
        return buildString {
            append("Speaking with: $identityLine.")
            if (witnessedLines.isNotEmpty()) {
                append("\nWhat you witnessed about them: ${witnessedLines.joinToString("; ")}.")
            }
            if (claimLines.isNotEmpty()) {
                append("\nWhat they claimed to you: ${claimLines.joinToString("; ")}.")
            }
        }
    }

    private fun formatBeliefEntry(entry: NpcBeliefEntry): String {
        val clean = entry.text.trim()
        if (entry.source == NpcBeliefSource.PLAYER_CLAIM) {
            return "Player claimed: \"$clean\""
        }
        val noDot = clean.trimEnd('.')
        return when (entry.trust) {
            NpcBeliefTrust.DOUBTED -> "$noDot (you doubt this)"
            NpcBeliefTrust.SKEPTICAL -> "$noDot (you're skeptical)"
            NpcBeliefTrust.BELIEVED -> if (entry.source == NpcBeliefSource.TOLD_BY_PLAYER) {
                "$noDot (they told you this)"
            } else {
                noDot
            }
        }
    }

    /**
     * On-demand topic-gated retriever: returns at most [maxLines] relevant lines across
     * people, locations, factions, religions, and lore ONLY when referenced by the player's turn.
     * Subjective NPC beliefs always take precedence over read-only canonical common knowledge.
     */
    fun retrieveRelevantTopicBeliefs(
        memory: NpcMemory,
        npc: NpcEntity,
        playerMessage: String,
        recentTranscript: List<String>,
        catalog: WorldMemoryCatalog,
        maxLines: Int = 3
    ): List<String> {
        val queryRaw = playerMessage.trim()
        if (queryRaw.isBlank()) return emptyList()
        val isShortFollowUp = queryRaw.length <= 42 &&
            Regex("(?i)\\b(them|they|him|her|it|there|more|else|lead|leader|believe|worship|about\\s+that)\\b")
                .containsMatchIn(queryRaw)
        val searchText = if (isShortFollowUp && recentTranscript.isNotEmpty()) {
            "$queryRaw ${recentTranscript.takeLast(2).joinToString(" ")}"
        } else {
            queryRaw
        }
        val lower = searchText.lowercase()
        val npcLocId = npc.lastSeenLocationId.ifBlank { npc.homeLocationId }

        val asksLeader = Regex("(?i)\\b(leads?|leader|boss|head|chief|shrine|who\\s+runs|in\\s+charge)\\b").containsMatchIn(lower)
        val asksBeliefs = Regex("(?i)\\b(believes?|tenets?|worships?|gods?|deit(?:y|ies)|rituals?|faith|creed|pray)\\b").containsMatchIn(lower)
        val asksMethods = Regex("(?i)\\b(methods?|how\\s+do\\s+they|operate|tactics?|deal\\s+with)\\b").containsMatchIn(lower)
        val asksResources = Regex("(?i)\\b(resources?|wealth|money|suppl(?:y|ies)|army|strength|power)\\b").containsMatchIn(lower)
        val asksFollowers = Regex("(?i)\\b(followers?|members?|who\\s+follows|how\\s+many|popular)\\b").containsMatchIn(lower)
        val asksDetails = Regex("(?i)\\b(details?|history|more|inside|special|rumors?|story|happened|secret)\\b").containsMatchIn(lower)

        val out = LinkedHashSet<String>()

        fun addBucketMatches(
            bucketLabel: String,
            bucket: Map<String, List<NpcBeliefEntry>>
        ): Set<String> {
            val matchedKeys = LinkedHashSet<String>()
            for ((key, entries) in bucket) {
                if (out.size >= maxLines) break
                if (matchesEntityName(lower, key)) {
                    matchedKeys.add(key)
                    val summary = entries.takeLast(MAX_BELIEFS_PER_SUBJECT).joinToString("; ") { formatBeliefEntry(it) }
                    out.add("$bucketLabel [${displayTitle(key)}]: $summary.")
                }
            }
            return matchedKeys
        }

        // Priority 1: NPC's own subjective beliefs across all 5 world buckets
        val matchedPeople = addBucketMatches("Person", memory.peopleBeliefs)
        val matchedLocations = addBucketMatches("Place", memory.locationBeliefs)
        val matchedFactions = addBucketMatches("Faction", memory.factionBeliefs)
        val matchedReligions = addBucketMatches("Religion", memory.religionBeliefs)
        val matchedLore = addBucketMatches("Lore", memory.loreBeliefs)

        if (out.size >= maxLines) return out.take(maxLines)

        // Priority 2: Granular, aspect-gated read-only canonical fallback (never whole-block dumps!)
        for (person in catalog.people) {
            if (out.size >= maxLines) break
            if (person.id == npc.id) continue
            val key = normalizeSubjectKey(person.name)
            if (key in matchedPeople) continue
            if (matchesEntityName(lower, person.name)) {
                val sameArea = person.locationId.isNotBlank() && person.locationId == npcLocId
                val sameFaction = person.factionId.isNotBlank() && person.factionId == npc.factionId
                if (sameArea || sameFaction || npc.attitude >= 0) {
                    out.add("Person [${person.name}]: ${person.publicRole} (common knowledge).")
                }
            }
        }

        for (loc in catalog.locations) {
            if (out.size >= maxLines) break
            val key = normalizeSubjectKey(loc.name)
            if (key in matchedLocations) continue
            if (matchesEntityName(lower, loc.name)) {
                val chunk = if (asksDetails && loc.featureHint.isNotBlank() && (loc.id == npcLocId || npc.attitude >= 0)) {
                    loc.featureHint
                } else {
                    loc.surfaceLine
                }
                if (chunk.isNotBlank()) {
                    out.add("Place [${loc.name}]: $chunk")
                }
            }
        }

        for (fac in catalog.factions) {
            if (out.size >= maxLines) break
            val key = normalizeSubjectKey(fac.name)
            if (key in matchedFactions) continue
            if (matchesEntityName(lower, fac.name)) {
                val sameFaction = npc.factionId.isNotBlank() &&
                    (npc.factionId == fac.id || npc.factionId.equals(fac.name, ignoreCase = true))
                val chunk = when {
                    asksLeader && fac.leaderLine.isNotBlank() -> "Led by ${fac.leaderLine}"
                    asksMethods && fac.methodsLine.isNotBlank() && (sameFaction || npc.attitude >= 1) -> fac.methodsLine
                    asksResources && fac.resourcesLine.isNotBlank() && sameFaction && npc.attitude >= 1 -> fac.resourcesLine
                    fac.goalLine.isNotBlank() -> fac.goalLine
                    else -> ""
                }
                if (chunk.isNotBlank()) {
                    out.add("Faction [${fac.name}]: $chunk")
                }
            }
        }

        for (rel in catalog.religions) {
            if (out.size >= maxLines) break
            val key = normalizeSubjectKey(rel.name)
            if (key in matchedReligions) continue
            if (matchesEntityName(lower, rel.name) || (rel.deityLine.isNotBlank() && matchesEntityName(lower, rel.deityLine))) {
                // Small/forgotten cults require BOTH trust (attitude >= 2) AND an explicit link (religionBeliefs or cult faction)
                if (rel.isSmallCult) {
                    val hasCultLink = (rel.id.isNotBlank() && memory.religionBeliefs.containsKey(normalizeSubjectKey(rel.id))) ||
                        memory.religionBeliefs.containsKey(key) ||
                        (npc.factionId.isNotBlank() && (
                            npc.factionId.equals(rel.id, ignoreCase = true) ||
                                npc.factionId.equals(rel.name, ignoreCase = true) ||
                                catalog.factions.any { f ->
                                    (f.id == npc.factionId || f.name.equals(npc.factionId, ignoreCase = true)) &&
                                        matchesEntityName(f.name.lowercase(), rel.name)
                                }
                            ))
                    if (npc.attitude < 2 || !hasCultLink) continue
                }
                val chunk = when {
                    asksBeliefs && rel.tenetsLine.isNotBlank() -> rel.tenetsLine
                    asksLeader && rel.leaderLine.isNotBlank() -> "Leader/Shrine: ${rel.leaderLine}"
                    asksFollowers && rel.followersLine.isNotBlank() && (!rel.isSmallCult || npc.attitude >= 1) -> rel.followersLine
                    rel.deityLine.isNotBlank() -> listOf(rel.scaleLine, rel.deityLine).filter { it.isNotBlank() }.joinToString(" — ")
                    else -> rel.scaleLine
                }
                if (chunk.isNotBlank()) {
                    out.add("Religion [${rel.name}]: $chunk")
                }
            }
        }

        for (lore in catalog.lore) {
            if (out.size >= maxLines) break
            val key = normalizeSubjectKey(lore.title)
            if (key in matchedLore) continue
            if (matchesEntityName(lower, lore.title)) {
                val chunk = if (asksDetails && lore.detailLine.isNotBlank() && npc.attitude >= 0) {
                    lore.detailLine
                } else {
                    lore.headlineLine
                }
                if (chunk.isNotBlank()) {
                    out.add("Lore [${lore.title}]: $chunk")
                }
            }
        }

        return out.take(maxLines)
    }

    /**
     * Observes the player's latest turn and updates ONLY this NPC's subjective [NpcMemory].
     * Never writes to StoryDao, KbEntryDao, CharacterSheet, or any other NPC.
     */
    fun observePlayerTurn(
        current: NpcMemory,
        npc: NpcEntity,
        playerMessage: String,
        sheet: CharacterSheet?,
        catalog: WorldMemoryCatalog,
        badgeShown: Boolean = false
    ): NpcMemory {
        val trimmed = playerMessage.trim()
        var pm = current.playerMemory.copy(hasMetPlayer = true)
        var people = current.peopleBeliefs.toMutableMap()
        var locations = current.locationBeliefs.toMutableMap()
        var factions = current.factionBeliefs.toMutableMap()
        var religions = current.religionBeliefs.toMutableMap()
        var lore = current.loreBeliefs.toMutableMap()

        if (trimmed.isBlank()) {
            return current.copy(playerMemory = pm)
        }

        val playerFacts = pm.factsAboutPlayer.toMutableList()
        val playerClaims = pm.playerClaims.toMutableList()
        fun addPlayerFact(entry: NpcBeliefEntry) {
            val idx = playerFacts.indexOfFirst { it.text.equals(entry.text, ignoreCase = true) }
            if (idx >= 0) {
                playerFacts[idx] = entry
            } else {
                playerFacts.add(entry)
                while (playerFacts.size > MAX_PLAYER_FACTS) playerFacts.removeAt(0)
            }
        }
        fun addPlayerClaim(verbatimText: String) {
            val clean = verbatimText.trim().take(140)
            if (clean.isBlank()) return
            val entry = NpcBeliefEntry(
                text = clean,
                source = NpcBeliefSource.PLAYER_CLAIM,
                trust = if (npc.attitude >= 1) NpcBeliefTrust.BELIEVED else NpcBeliefTrust.SKEPTICAL
            )
            val idx = playerClaims.indexOfFirst { it.text.equals(entry.text, ignoreCase = true) }
            if (idx >= 0) {
                playerClaims[idx] = entry
            } else {
                playerClaims.add(entry)
                while (playerClaims.size > MAX_PLAYER_FACTS) playerClaims.removeAt(0)
            }
        }

        // 1. Witnessed credential / badge proof (FIRSTHAND — separate from PLAYER_CLAIM)
        if (badgeShown || Regex("(?i)\\b(flash|show|present|hold\\s+up)\\b[^.]{0,25}\\b(badge|warrant|credentials|seal|papers)\\b").containsMatchIn(trimmed)) {
            addPlayerFact(NpcBeliefEntry("Showed official credentials", NpcBeliefSource.FIRSTHAND, NpcBeliefTrust.BELIEVED))
        }

        // 2. Player self-introduction (real name or alias; never overwrites firsthand knownPlayerName)
        val introMatch = SELF_INTRO_NAME_REGEX.find(trimmed) ?: SELF_INTRO_LOWER_NAME_REGEX.find(trimmed)
        if (introMatch != null) {
            val candidateName = introMatch.groupValues[1].trim()
            val words = candidateName.split(Regex("\\s+")).filter { it.isNotBlank() }
            val validName = words.isNotEmpty() && words.none { it.lowercase() in NON_NAME_WORDS }
            if (validName) {
                val formatted = words.joinToString(" ") { w ->
                    w.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
                }
                if (pm.knownPlayerName.isBlank()) {
                    pm = pm.copy(knownPlayerName = formatted)
                }
                addPlayerClaim(trimmed)
            }
        }

        // 3. Player role / identity claim (stored verbatim as PLAYER_CLAIM; never overwrites firsthand role)
        val roleMatch = ROLE_CLAIM_REGEX.find(trimmed)
        if (roleMatch != null) {
            val rawClaim = roleMatch.groupValues[1].trim().trimEnd(',', '.', '!', '?')
            val claimWords = rawClaim.split(Regex("\\s+")).filter { it.isNotBlank() }
            val isRealRoleClaim = rawClaim.length >= 4 &&
                claimWords.any { it.lowercase() !in setOf("little", "bit", "lot", "friend", "person", "man", "woman", "guy") }
            if (isRealRoleClaim) {
                val matchesSheet = sheet != null && (
                    hasSignificantTokenOverlap(rawClaim, sheet.cls) ||
                        hasSignificantTokenOverlap(rawClaim, sheet.background)
                    )
                if (pm.knownPlayerRole.isBlank() && (badgeShown || matchesSheet || npc.attitude >= 1)) {
                    pm = pm.copy(knownPlayerRole = rawClaim)
                }
                addPlayerClaim(trimmed)
            }
        }

        // 4. Declarative player statements / lies / negations (stored verbatim as PLAYER_CLAIM — no heuristic contradiction guessing)
        val isPureQuestion = trimmed.endsWith("?") || PURE_QUESTION_START_REGEX.containsMatchIn(trimmed)
        if (!isPureQuestion && trimmed.length >= 14) {
            val lower = trimmed.lowercase()
            val verbatim = trimmed.take(140)
            val claimTrust = if (npc.attitude >= 1) NpcBeliefTrust.BELIEVED else NpcBeliefTrust.SKEPTICAL

            fun recordSubjectiveClaim(
                bucket: MutableMap<String, List<NpcBeliefEntry>>,
                subjectName: String,
                maxKeys: Int
            ): Boolean {
                val key = normalizeSubjectKey(subjectName)
                val existing = bucket[key].orEmpty().toMutableList()
                val entry = NpcBeliefEntry(verbatim, NpcBeliefSource.PLAYER_CLAIM, claimTrust)
                if (existing.none { it.text.equals(entry.text, ignoreCase = true) }) {
                    existing.add(entry)
                    while (existing.size > MAX_BELIEFS_PER_SUBJECT) {
                        val dropIdx = existing.indexOfFirst { it.source != NpcBeliefSource.FIRSTHAND }.takeIf { it >= 0 } ?: 0
                        existing.removeAt(dropIdx)
                    }
                    bucket[key] = existing
                    while (bucket.size > maxKeys) {
                        val oldestKey = bucket.keys.first()
                        bucket.remove(oldestKey)
                    }
                }
                return true
            }

            var recorded = false
            for (person in catalog.people) {
                if (person.id == npc.id) continue
                if (matchesEntityName(lower, person.name)) {
                    recorded = recordSubjectiveClaim(people, person.name, MAX_PEOPLE_KEYS)
                    break
                }
            }
            if (!recorded) {
                for (fac in catalog.factions) {
                    if (matchesEntityName(lower, fac.name)) {
                        recorded = recordSubjectiveClaim(factions, fac.name, MAX_FACTION_KEYS)
                        break
                    }
                }
            }
            if (!recorded) {
                for (rel in catalog.religions) {
                    if (matchesEntityName(lower, rel.name)) {
                        recorded = recordSubjectiveClaim(religions, rel.name, MAX_RELIGION_KEYS)
                        break
                    }
                }
            }
            if (!recorded) {
                for (loc in catalog.locations) {
                    if (matchesEntityName(lower, loc.name)) {
                        recorded = recordSubjectiveClaim(locations, loc.name, MAX_LOCATION_KEYS)
                        break
                    }
                }
            }
            if (!recorded) {
                for (l in catalog.lore) {
                    if (matchesEntityName(lower, l.title)) {
                        recorded = recordSubjectiveClaim(lore, l.title, MAX_LORE_KEYS)
                        break
                    }
                }
            }
            // If declarative statement doesn't match a specific catalog entity (e.g. "I was never at the docks."),
            // keep the player's exact original wording in playerClaims without misreading negations.
            if (!recorded) {
                addPlayerClaim(verbatim)
            }
        }

        pm = pm.copy(factsAboutPlayer = playerFacts, playerClaims = playerClaims)
        return NpcMemory(
            playerMemory = pm,
            peopleBeliefs = people,
            locationBeliefs = locations,
            factionBeliefs = factions,
            religionBeliefs = religions,
            loreBeliefs = lore
        )
    }

    /**
     * Seeds baseline subjective [NpcMemory] for a newly generated open-world or campaign NPC.
     * Pre-acquaints companions/starting allies while leaving all other NPCs as strangers.
     */
    fun buildBaselineMemoryForNpc(
        npc: NpcEntity,
        homeLocationName: String = "",
        homeLocationImpression: String = "",
        factionName: String = "",
        factionSummary: String = "",
        religionName: String = "",
        religionSummary: String = "",
        coworkerSummaries: List<Pair<String, String>> = emptyList(),
        knowsPlayerAtStart: Boolean = false,
        heroName: String = "",
        heroRole: String = "",
        sharedHistory: String = ""
    ): NpcMemory {
        val pm = if (knowsPlayerAtStart && heroName.isNotBlank()) {
            NpcPlayerMemory(
                hasMetPlayer = true,
                knownPlayerName = heroName.trim(),
                knownPlayerRole = heroRole.trim(),
                sharedHistory = sharedHistory.trim()
            )
        } else {
            NpcPlayerMemory(hasMetPlayer = false)
        }

        val locMap = LinkedHashMap<String, List<NpcBeliefEntry>>()
        if (homeLocationName.isNotBlank()) {
            val desc = firstSentence(homeLocationImpression).ifBlank { "Where you live and work." }
            locMap[normalizeSubjectKey(homeLocationName)] = listOf(
                NpcBeliefEntry(desc, NpcBeliefSource.FIRSTHAND, NpcBeliefTrust.BELIEVED)
            )
        }

        val facMap = LinkedHashMap<String, List<NpcBeliefEntry>>()
        if (factionName.isNotBlank()) {
            val desc = firstSentence(factionSummary).ifBlank { "Your own group." }
            facMap[normalizeSubjectKey(factionName)] = listOf(
                NpcBeliefEntry(desc, NpcBeliefSource.FIRSTHAND, NpcBeliefTrust.BELIEVED)
            )
        }

        val relMap = LinkedHashMap<String, List<NpcBeliefEntry>>()
        if (religionName.isNotBlank()) {
            val desc = firstSentence(religionSummary).ifBlank { "The faith you follow." }
            relMap[normalizeSubjectKey(religionName)] = listOf(
                NpcBeliefEntry(desc, NpcBeliefSource.FIRSTHAND, NpcBeliefTrust.BELIEVED)
            )
        }

        val peopleMap = LinkedHashMap<String, List<NpcBeliefEntry>>()
        coworkerSummaries.take(3).forEach { (name, summary) ->
            if (name.isNotBlank() && !name.equals(npc.name, ignoreCase = true)) {
                peopleMap[normalizeSubjectKey(name)] = listOf(
                    NpcBeliefEntry(firstSentence(summary), NpcBeliefSource.FIRSTHAND, NpcBeliefTrust.BELIEVED)
                )
            }
        }

        return NpcMemory(
            playerMemory = pm,
            peopleBeliefs = peopleMap,
            locationBeliefs = locMap,
            factionBeliefs = facMap,
            religionBeliefs = relMap
        )
    }

    private fun matchesEntityName(lowerText: String, rawEntityName: String): Boolean {
        val clean = normalizeSubjectKey(rawEntityName)
        if (clean.length < 3) return false
        if (lowerText.contains(clean)) return true
        val tokens = clean.split(Regex("[^a-z0-9]+"))
            .filter {
                it.length >= 4 && it !in setOf(
                    "the", "and", "from", "with", "that", "this", "captain", "doctor", "lady",
                    "lord", "sir", "mrs", "mr", "miss", "brother", "sister", "father", "mother",
                    "purser", "house", "room", "hall", "deck", "office", "town", "village", "guild",
                    "order", "church", "temple", "cult", "grand", "great", "old", "new"
                )
            }
        return tokens.any { tok -> Regex("\\b${Regex.escape(tok)}\\b").containsMatchIn(lowerText) }
    }

    private fun hasSignificantTokenOverlap(a: String, b: String): Boolean {
        val stop = setOf("the", "and", "for", "with", "that", "this", "from", "you", "your", "ship", "ships", "local")
        val ta = a.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 4 && it !in stop }.toSet()
        val tb = b.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 4 && it !in stop }.toSet()
        return ta.any { it in tb }
    }

    private fun displayTitle(normalizedKey: String): String =
        normalizedKey.split(" ").joinToString(" ") { w ->
            w.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
}
