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
    val status: String, // "active", "completed", "failed", "offered"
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
    val learnedNotes: List<String> = emptyList()
)

data class PlaceJournalItem(
    val id: String,
    val name: String,
    val description: String,
    val peopleLastSeen: List<String>,
    val lockedReason: String = ""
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

    fun extractQuests(entries: List<KbEntryEntity>): List<QuestJournalItem> {
        val questEntries = entries.filter {
            val data = KbNotes.getOrUpgradeData(it)
            data.kind == "QUEST" || it.topic.equals("Quests", ignoreCase = true) || it.topic.equals("QUEST", ignoreCase = true)
        }

        val items = questEntries.map { entry ->
            val data = KbNotes.getOrUpgradeData(entry)
            val statusRaw = data.fields["Status"]?.toString()?.trim()?.lowercase().orEmpty()
            val status = when {
                statusRaw.contains("complete") || statusRaw.contains("done") -> "completed"
                statusRaw.contains("fail") || statusRaw.contains("lost") -> "failed"
                else -> "active"
            }
            val goal = data.fields["Goal"]?.toString()?.trim().orEmpty()
            val nextStep = data.fields["Next"]?.toString()?.trim().orEmpty()

            val rawFound = data.fields["Found"]
            val clues = when (rawFound) {
                is List<*> -> rawFound.mapNotNull { it?.toString()?.trim() }.filter { it.isNotBlank() }
                is String -> rawFound.split("; ").map { it.trim() }.filter { it.isNotBlank() }
                else -> emptyList()
            }

            QuestJournalItem(
                id = entry.id,
                title = entry.title,
                status = status,
                goal = goal,
                nextStep = nextStep,
                clues = clues
            )
        }

        return items.sortedWith(compareBy<QuestJournalItem> {
            when (it.status) {
                "active" -> 0
                "completed" -> 1
                else -> 2
            }
        }.thenBy { it.title })
    }

    fun extractMetNpcs(entries: List<KbEntryEntity>): List<NpcJournalItem> {
        val allSceneDataList = entries.filter {
            val data = KbNotes.getOrUpgradeData(it)
            data.kind == "SCENE" || it.topic.equals("Scene", ignoreCase = true) || it.topic.equals("SCENE", ignoreCase = true)
        }.sortedByDescending { it.updatedAt }.map { KbNotes.getOrUpgradeData(it) }.toMutableList()

        val openingNote = entries.firstOrNull {
            it.topic.equals("DM Only: Story", ignoreCase = true) && it.title.equals("Opening Scene", ignoreCase = true)
        }
        if (openingNote != null) {
            val parsedOpening = NoteFormat.parseContent(openingNote.content)
            val sceneContent = parsedOpening["Notes"] ?: openingNote.content
            if (sceneContent.contains("SCENE:", ignoreCase = true)) {
                val sceneBlock = sceneContent.substringAfter("SCENE:").substringBefore("NARRATION:").trim()
                val parsedScene = NoteFormat.parseContent(sceneBlock)
                if (parsedScene.isNotEmpty()) {
                    val opData = NoteData("SCENE", "Opening Scene")
                    opData.fields.putAll(parsedScene)
                    allSceneDataList.add(opData)
                }
            }
        }

        val lastSeenMap = mutableMapOf<String, String>()
        for (sceneData in allSceneDataList) {
            val loc = sceneData.fields["Location"]?.toString()?.trim().orEmpty()
            val presentStr = sceneData.fields["Present"]?.toString()?.trim().orEmpty()
            if (presentStr.isNotBlank() && loc.isNotBlank()) {
                val names = splitPresentNpcs(presentStr)
                for (rawName in names) {
                    val clean = rawName.split("(", " - ", " – ", ":").first().trim().lowercase()
                    if (clean.isNotBlank() && !lastSeenMap.containsKey(clean)) {
                        lastSeenMap[clean] = loc
                    }
                    val firstName = clean.split(" ").firstOrNull()?.trim()
                    if (!firstName.isNullOrBlank() && firstName.length >= 3 && !lastSeenMap.containsKey(firstName)) {
                        lastSeenMap[firstName] = loc
                    }
                }
            }
        }

        val linkEntries = entries.filter {
            val data = KbNotes.getOrUpgradeData(it)
            data.kind == "LINK" || it.topic.equals("Factions", ignoreCase = true) || it.topic.equals("LINK", ignoreCase = true)
        }

        val nonSecretLinks = mutableListOf<Triple<String, String, String>>()
        for (link in linkEntries) {
            val data = KbNotes.getOrUpgradeData(link)
            val secretVal = data.fields["Secret"] ?: data.fields["DM only"]
            if (isSecretValue(secretVal)) continue

            val from = data.fields["From"]?.toString()?.trim().orEmpty()
            val relation = data.fields["Relation"]?.toString()?.trim().orEmpty()
            val to = data.fields["To"]?.toString()?.trim().orEmpty()
            val ended = data.fields["Ended"]?.toString()?.trim()?.lowercase()
            val isEnded = ended == "yes" || ended == "true"

            if (from.isNotBlank() && to.isNotBlank()) {
                nonSecretLinks.add(Triple(from, if (isEnded) "$relation (ended)" else relation, to))
            }
        }

        val playerEntry = entries.firstOrNull { it.topic.equals("Player", ignoreCase = true) }
        val heroName = playerEntry?.title?.trim().orEmpty()
        val heroNameClean = heroName.lowercase()
        val playerData = playerEntry?.let { KbNotes.getOrUpgradeData(it) }
        val playerText = (
            (playerData?.fields?.get("Background")?.toString() ?: "") + " " +
            (playerData?.fields?.get("Goal")?.toString() ?: "") + " " +
            (playerData?.fields?.get("History")?.toString() ?: "") + " " +
            (playerData?.fields?.get("Notes")?.toString() ?: "")
        ).lowercase()

        val npcEntries = entries.filter {
            val data = KbNotes.getOrUpgradeData(it)
            data.kind == "NPC" || it.topic.equals("NPCs", ignoreCase = true) || it.topic.equals("NPC", ignoreCase = true)
        }

        val metNpcs = mutableListOf<NpcJournalItem>()

        for (entry in npcEntries) {
            val data = KbNotes.getOrUpgradeData(entry)

            val rawRecent = data.fields["Recent"]
            val recentList = when (rawRecent) {
                is List<*> -> rawRecent.mapNotNull { it?.toString()?.trim() }.filter { it.isNotBlank() }
                is String -> rawRecent.split(" | ").map { it.trim() }.filter { it.isNotBlank() }
                else -> emptyList()
            }

            val npcTitleClean = entry.title.trim().lowercase()
            val npcFirstName = npcTitleClean.split(" ").firstOrNull()?.trim().orEmpty()

            val appearsInScene = lastSeenMap.containsKey(npcTitleClean) ||
                (npcFirstName.length >= 3 && lastSeenMap.containsKey(npcFirstName)) ||
                allSceneDataList.any { scData ->
                    val present = scData.fields["Present"]?.toString()?.trim()?.lowercase().orEmpty()
                    val regexFull = Regex("\\b" + Regex.escape(npcTitleClean) + "\\b", RegexOption.IGNORE_CASE)
                    val regexFirst = if (npcFirstName.length >= 3) Regex("\\b" + Regex.escape(npcFirstName) + "\\b", RegexOption.IGNORE_CASE) else null
                    regexFull.containsMatchIn(present) || (regexFirst != null && regexFirst.containsMatchIn(present))
                }

            val explicitMet = isYes(data.fields["Met"]) || isYes(data.fields["Known"]) || isYes(data.fields["Introduced"])

            val hasLinkWithPlayer = nonSecretLinks.any { (from, _, to) ->
                val f = from.trim().lowercase()
                val t = to.trim().lowercase()
                val isPlayerFrom = f == "player" || f == "you" || (heroNameClean.isNotBlank() && f == heroNameClean)
                val isPlayerTo = t == "player" || t == "you" || (heroNameClean.isNotBlank() && t == heroNameClean)

                (isPlayerFrom && (t == npcTitleClean || (npcFirstName.length >= 3 && t == npcFirstName))) ||
                (isPlayerTo && (f == npcTitleClean || (npcFirstName.length >= 3 && f == npcFirstName)))
            }

            val inPlayerBackstory = playerText.isNotBlank() && (
                playerText.contains(npcTitleClean) ||
                (npcFirstName.length >= 3 && Regex("\\b" + Regex.escape(npcFirstName) + "\\b").containsMatchIn(playerText))
            )

            val roleStr = data.fields["Role"]?.toString()?.trim()?.lowercase().orEmpty()
            val historyStr = data.fields["History"]?.toString()?.trim()?.lowercase().orEmpty()
            val personalityStr = data.fields["Personality"]?.toString()?.trim()?.lowercase().orEmpty()
            val motivationStr = data.fields["Motivation"]?.toString()?.trim()?.lowercase().orEmpty()
            val allNpcBio = "$roleStr $historyStr $personalityStr $motivationStr"

            val mentionsPlayer = allNpcBio.contains("player") ||
                allNpcBio.contains("hero") ||
                (heroNameClean.isNotBlank() && allNpcBio.contains(heroNameClean))

            val relationshipWords = listOf(
                "friend", "childhood friend", "sister", "brother", "mother", "father",
                "daughter", "son", "cousin", "uncle", "aunt", "spouse", "wife", "husband",
                "partner", "mentor", "apprentice", "companion", "family", "guardian"
            )
            val isPersonalRelation = relationshipWords.any { roleStr.contains(it) } &&
                (mentionsPlayer || !roleStr.contains("of ") || roleStr.contains("player") || (heroNameClean.isNotBlank() && roleStr.contains(heroNameClean)))

            val knownFromBackstory = inPlayerBackstory || hasLinkWithPlayer || isPersonalRelation

            val met = recentList.isNotEmpty() || appearsInScene || explicitMet || knownFromBackstory
            if (!met) continue

            val role = data.fields["Role"]?.toString()?.trim().orEmpty()
            val attVal = data.fields["Attitude"]
            val attScore = when (attVal) {
                is Int -> attVal
                is String -> NoteFormat.attitudeScore(attVal)
                else -> 0
            }
            val attitudeWord = NoteFormat.attitudeLabel(attScore)

            val lastInteraction = recentList.lastOrNull()
                ?: data.fields["History"]?.toString()?.trim()
                ?: if (knownFromBackstory && recentList.isEmpty() && !appearsInScene) "Known before campaign" else "Met in campaign"

            val foundAt = data.fields["Found at"]?.toString()?.trim()
            val lastSeen = lastSeenMap[npcTitleClean]
                ?: (if (npcFirstName.length >= 3) lastSeenMap[npcFirstName] else null)
                ?: (if (!foundAt.isNullOrBlank()) foundAt else "Unknown")

            val links = mutableListOf<NpcLink>()
            for ((from, rel, to) in nonSecretLinks) {
                if (from.equals(entry.title, ignoreCase = true)) {
                    links.add(NpcLink(to, rel, rel.contains("(ended)")))
                } else if (to.equals(entry.title, ignoreCase = true)) {
                    links.add(NpcLink(from, rel, rel.contains("(ended)")))
                }
            }

            val personality = data.fields["Personality"]?.toString()?.trim().orEmpty()
            val motivation = data.fields["Motivation"]?.toString()?.trim().orEmpty()

            metNpcs.add(
                NpcJournalItem(
                    id = entry.id,
                    name = entry.title,
                    role = role,
                    attitudeWord = attitudeWord,
                    attitudeScore = attScore,
                    lastInteraction = lastInteraction,
                    lastSeenLocation = lastSeen,
                    links = links,
                    personality = personality,
                    motivation = motivation
                )
            )
        }

        return metNpcs.sortedBy { it.name }
    }

    fun extractPlaces(entries: List<KbEntryEntity>): List<PlaceJournalItem> {
        val sceneEntries = entries.filter {
            val data = KbNotes.getOrUpgradeData(it)
            data.kind == "SCENE" || it.topic.equals("Scene", ignoreCase = true) || it.topic.equals("SCENE", ignoreCase = true)
        }.sortedByDescending { it.updatedAt }

        val locationEntries = entries.filter {
            val data = KbNotes.getOrUpgradeData(it)
            data.kind == "LOCATION" || it.topic.equals("Locations", ignoreCase = true) || it.topic.equals("LOCATION", ignoreCase = true)
        }

        val placesMap = LinkedHashMap<String, PlaceJournalItem>()

        for (scene in sceneEntries) {
            val data = KbNotes.getOrUpgradeData(scene)
            val locName = data.fields["Location"]?.toString()?.trim().orEmpty()
            if (locName.isBlank()) continue

            val locKey = locName.lowercase()
            if (!placesMap.containsKey(locKey)) {
                val situation = data.fields["Situation"]?.toString()?.trim().orEmpty()
                val presentStr = data.fields["Present"]?.toString()?.trim().orEmpty()
                val presentList = splitPresentNpcs(presentStr)

                placesMap[locKey] = PlaceJournalItem(
                    id = scene.id,
                    name = locName,
                    description = situation,
                    peopleLastSeen = presentList
                )
            }
        }

        for (loc in locationEntries) {
            val data = KbNotes.getOrUpgradeData(loc)
            val locKey = loc.title.trim().lowercase()
            val visited = data.fields[WorldMap.VISITED]?.toString()?.trim()?.lowercase().orEmpty().let { it.startsWith("yes") || it == "true" }
            if (!placesMap.containsKey(locKey) && loc.title.isNotBlank() && visited) {
                val notes = data.fields["Description"]?.toString()?.trim()
                    ?: data.fields["Notes"]?.toString()?.trim()
                    ?: data.fields["Situation"]?.toString()?.trim().orEmpty()

                placesMap[locKey] = PlaceJournalItem(
                    id = loc.id,
                    name = loc.title,
                    description = notes,
                    peopleLastSeen = emptyList()
                )
            }
        }

        return placesMap.values.toList()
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
