package com.dmgallery.campfire

import kotlin.random.Random

enum class Difficulty {
    EASY, MEDIUM, HARD, VERY_HARD;

    fun dc(): Int = when (this) {
        EASY -> DndConfig.DC_EASY
        MEDIUM -> DndConfig.DC_MEDIUM
        HARD -> DndConfig.DC_HARD
        VERY_HARD -> DndConfig.DC_VERY_HARD
    }

    companion object {
        fun parse(text: String?): Difficulty {
            if (text.isNullOrBlank()) return MEDIUM
            val clean = text.lowercase().trim()

            if (clean.contains("very hard") || clean.contains("very_hard")) return VERY_HARD
            if (clean.contains("easy")) return EASY
            if (clean.contains("medium") || clean.contains("moderate")) return MEDIUM
            if (clean.contains("hard")) return HARD

            val cleanWithoutDice = clean.replace(Regex("d\\d+"), "")
            val number = Regex("\\d+").find(cleanWithoutDice)?.value?.toIntOrNull()
            if (number != null) {
                return when {
                    number <= 11 -> EASY
                    number in 12..14 -> MEDIUM
                    number in 15..17 -> HARD
                    else -> VERY_HARD
                }
            }

            return MEDIUM
        }
    }
}

enum class RollSource {
    SAVE,
    SHEET_SKILL,
    SKILL_ABILITY,
    INITIATIVE,
    ABILITY,
    ATTACK,
    NONE
}

data class ResolvedRoll(
    val label: String,
    val modifier: Int,
    val source: RollSource,
    val breakdown: String = ""
)

enum class Degree {
    CRITICAL_SUCCESS,
    SUCCESS_CLEAR,
    SUCCESS,
    FAIL,
    FAIL_BADLY,
    CRITICAL_FAIL
}

enum class RollOutcomeTier {
    CRIT_SUCCESS,
    SUCCESS,
    NEAR_MISS,
    FAIL,
    NAT_1
}

data class RollResult(
    val resolved: ResolvedRoll,
    val d20: D20Result,
    val difficulty: Difficulty,
    val dc: Int,
    val success: Boolean,
    val degree: Degree,
    val outcomeTier: RollOutcomeTier = RollEngine.outcomeTierFor(d20.kept, d20.kept + resolved.modifier, dc)
) {
    val total: Int get() = d20.kept + resolved.modifier
}

data class RollConsequence(
    val genre: String,
    val label: String,
    val narrative: String,
    val hpDelta: Int = 0,
    val clockTicks: Int = 0,
    val timeAdvance: String? = null,
    val attitudeDelta: Int = 0,
    val lostSupply: Boolean = false,
    val triggersWaveCheck: Boolean = false
) {
    val narrativeCost: String get() = narrative
}

object RollConsequenceMenu {

    fun pick(
        genre: String,
        tier: RollOutcomeTier,
        skill: String,
        minionName: String
    ): RollConsequence? = pick(
        genre = genre,
        tier = tier,
        skill = skill,
        random = Random.Default,
        minionNameOverride = minionName
    )

    fun pick(
        genre: String,
        tier: RollOutcomeTier,
        skill: String = "",
        random: Random = Random.Default,
        minionNameOverride: String? = null
    ): RollConsequence? {
        if (tier == RollOutcomeTier.CRIT_SUCCESS || tier == RollOutcomeTier.SUCCESS) return null

        val normDrive = genre.lowercase().trim()
        val isThreatClock = normDrive.contains("threat clock") || normDrive.contains("threat_clock") ||
                normDrive.contains("escape") || normDrive.contains("siege") || normDrive.contains("defense")
        val isHiddenAnswer = normDrive.contains("hidden answer") || normDrive.contains("hidden_answer") ||
                normDrive.contains("mystery") || normDrive.contains("investigation")
        val isSocial = skill.equals("Persuasion", ignoreCase = true) ||
                skill.equals("Deception", ignoreCase = true) ||
                skill.equals("Intimidation", ignoreCase = true) ||
                skill.equals("Insight", ignoreCase = true) ||
                skill.equals("Performance", ignoreCase = true)

        val isKnowledgeOrPerception = skill.equals("Investigation", ignoreCase = true) ||
                skill.equals("Perception", ignoreCase = true) ||
                skill.equals("Arcana", ignoreCase = true) ||
                skill.equals("History", ignoreCase = true) ||
                skill.equals("Nature", ignoreCase = true) ||
                skill.equals("Religion", ignoreCase = true) ||
                skill.equals("Medicine", ignoreCase = true) ||
                skill.equals("Survival", ignoreCase = true)

        val minionName = minionNameOverride?.takeIf { it.isNotBlank() }
            ?: CampaignAliasResolver.defaultMinionName()

        // 1. Social skills: NEVER damage HP, NEVER advance threat clock, NEVER trigger wave checks
        if (isSocial) {
            return when (tier) {
                RollOutcomeTier.NEAR_MISS -> {
                    val menu = listOf(
                        RollConsequence(
                            genre = "social",
                            label = "Suspect turns guarded",
                            narrative = "Your pointed approach makes the person turn guarded (Attitude -1).",
                            attitudeDelta = -1
                        ),
                        RollConsequence(
                            genre = "social",
                            label = "Hesitation costs time",
                            narrative = "The conversation hesitates uncomfortably, costing valuable time.",
                            timeAdvance = "later"
                        )
                    )
                    menu[random.nextInt(menu.size)]
                }
                RollOutcomeTier.NAT_1 -> {
                    RollConsequence(
                        genre = "social",
                        label = "Offense taken & discussions stall",
                        narrative = "Your words cause clear offense: the person turns sharply hostile (Attitude -2) and shuts down this line of conversation.",
                        attitudeDelta = -2,
                        timeAdvance = "later"
                    )
                }
                else -> { // RollOutcomeTier.FAIL
                    val menu = listOf(
                        RollConsequence(
                            genre = "social",
                            label = "Request declined",
                            narrative = "The request is firmly declined and the person grows guarded against this approach (Attitude -1).",
                            attitudeDelta = -1
                        ),
                        RollConsequence(
                            genre = "social",
                            label = "Suspect grows wary",
                            narrative = "Your pitch falls flat; the person grows wary and uncooperative (Attitude -1).",
                            attitudeDelta = -1
                        ),
                        RollConsequence(
                            genre = "social",
                            label = "Conversation stalls",
                            narrative = "The negotiation stalls without progress while time slips away.",
                            timeAdvance = "later"
                        )
                    )
                    menu[random.nextInt(menu.size)]
                }
            }
        }

        // 2. Knowledge / Perception skills: NEVER damage HP, focus on time or obscured traces
        if (isKnowledgeOrPerception) {
            return when (tier) {
                RollOutcomeTier.NEAR_MISS -> {
                    RollConsequence(
                        genre = "knowledge",
                        label = "Time passes",
                        narrative = "Uncovering the detail takes longer than expected and time advances.",
                        timeAdvance = "later"
                    )
                }
                RollOutcomeTier.NAT_1 -> {
                    RollConsequence(
                        genre = "knowledge",
                        label = "Search delayed & evidence disturbed",
                        narrative = "A clumsy inspection yields no answers, disturbs surface traces, and costs significant time.",
                        timeAdvance = "much later"
                    )
                }
                else -> { // RollOutcomeTier.FAIL
                    val menu = listOf(
                        RollConsequence(
                            genre = "knowledge",
                            label = "Time passes",
                            narrative = "Time slips by while this angle yields nothing concrete.",
                            timeAdvance = "later"
                        ),
                        RollConsequence(
                            genre = "knowledge",
                            label = "Traces obscured",
                            narrative = "The surface trace is smudged or inconclusive, closing off this specific check.",
                            timeAdvance = "later"
                        )
                    )
                    menu[random.nextInt(menu.size)]
                }
            }
        }

        // 3. Physical, stealth, and hazard skills
        if (tier == RollOutcomeTier.NEAR_MISS) {
            return when {
                isThreatClock -> {
                    val menu = listOf(
                        RollConsequence(
                            genre = "threat clock",
                            label = "Noise draws $minionName closer",
                            narrative = "Noise draws $minionName closer (Clock advances 1 turn).",
                            clockTicks = 1,
                            triggersWaveCheck = true
                        ),
                        RollConsequence(
                            genre = "threat clock",
                            label = "Lost supply",
                            narrative = "You expend a supply item to force the success.",
                            lostSupply = true
                        ),
                        RollConsequence(
                            genre = "threat clock",
                            label = "Minor scrape",
                            narrative = "You suffer 1 damage while forcing the success.",
                            hpDelta = -1
                        )
                    )
                    menu[random.nextInt(menu.size)]
                }
                isHiddenAnswer -> {
                    val menu = listOf(
                        RollConsequence(
                            genre = "hidden answer",
                            label = "Time passes",
                            narrative = "Uncovering the detail takes longer than expected and time advances.",
                            clockTicks = 1,
                            timeAdvance = "later"
                        ),
                        RollConsequence(
                            genre = "hidden answer",
                            label = "Lost supply",
                            narrative = "You use up a piece of gear or supply to force the attempt.",
                            lostSupply = true
                        )
                    )
                    menu[random.nextInt(menu.size)]
                }
                else -> {
                    val menu = listOf(
                        RollConsequence(
                            genre = genre.ifBlank { "adventure" },
                            label = "Minor strain",
                            narrative = "You succeed at the cost of 1 minor damage from the effort.",
                            hpDelta = -1
                        ),
                        RollConsequence(
                            genre = genre.ifBlank { "adventure" },
                            label = "Lost supply",
                            narrative = "You use up a piece of supply or gear to pull it off.",
                            lostSupply = true
                        ),
                        RollConsequence(
                            genre = genre.ifBlank { "adventure" },
                            label = "Time passes",
                            narrative = "Pulling it off costs valuable time.",
                            timeAdvance = "later"
                        )
                    )
                    menu[random.nextInt(menu.size)]
                }
            }
        }

        if (tier == RollOutcomeTier.NAT_1) {
            return when {
                isThreatClock -> RollConsequence(
                    genre = "threat clock",
                    label = "Noise draws $minionName closer and injures you",
                    narrative = "A loud commotion echoes out: noise draws $minionName closer (Clock advances 2 turns) and you take 3 damage.",
                    hpDelta = -3,
                    clockTicks = 2,
                    triggersWaveCheck = true
                )
                isHiddenAnswer -> RollConsequence(
                    genre = "hidden answer",
                    label = "Heavy setback & evidence damaged",
                    narrative = "The attempt backfires, disturbing vital clues and advancing time.",
                    clockTicks = 1,
                    timeAdvance = "much later"
                )
                else -> RollConsequence(
                    genre = genre.ifBlank { "adventure" },
                    label = "Heavy setback",
                    narrative = "The attempt backfires painfully, dealing 3 damage and alerting nearby $minionName as time advances.",
                    hpDelta = -3,
                    clockTicks = 1,
                    timeAdvance = "much later"
                )
            }
        }

        // RollOutcomeTier.FAIL
        return when {
            isThreatClock -> {
                val menu = listOf(
                    RollConsequence(
                        genre = "threat clock",
                        label = "Noise draws $minionName closer",
                        narrative = "Noise draws $minionName closer (Clock advances 1 turn).",
                        clockTicks = 1,
                        triggersWaveCheck = true
                    ),
                    RollConsequence(
                        genre = "threat clock",
                        label = "Lost supply",
                        narrative = "You lose or ruin a supply item during the failed attempt.",
                        lostSupply = true
                    ),
                    RollConsequence(
                        genre = "threat clock",
                        label = "Minor damage",
                        narrative = "You take 2 damage during the failed attempt.",
                        hpDelta = -2
                    )
                )
                menu[random.nextInt(menu.size)]
            }
            isHiddenAnswer -> {
                val menu = listOf(
                    RollConsequence(
                        genre = "hidden answer",
                        label = "Time passes",
                        narrative = "Time slips by while this angle yields nothing.",
                        clockTicks = 1,
                        timeAdvance = "later"
                    ),
                    RollConsequence(
                        genre = "hidden answer",
                        label = "Evidence damaged",
                        narrative = "The surface trace is smudged or disturbed, closing off this specific check.",
                        timeAdvance = "later"
                    )
                )
                menu[random.nextInt(menu.size)]
            }
            else -> {
                val menu = listOf(
                    RollConsequence(
                        genre = genre.ifBlank { "adventure" },
                        label = "Minor damage",
                        narrative = "You take 2 damage when the attempt fails.",
                        hpDelta = -2
                    ),
                    RollConsequence(
                        genre = genre.ifBlank { "adventure" },
                        label = "Lost supply",
                        narrative = "A supply item is lost in the failed attempt.",
                        lostSupply = true
                    ),
                    RollConsequence(
                        genre = genre.ifBlank { "adventure" },
                        label = "Valuable time lost",
                        narrative = "The physical effort fails and valuable time slips away.",
                        timeAdvance = "later"
                    )
                )
                menu[random.nextInt(menu.size)]
            }
        }
    }
}

data class TrackedClue(
    val title: String,
    val text: String,
    val location: String,
    val route: String,
    val pointsTo: String,
    val found: Boolean = false
) {
    val clueText: String get() = text
    val foundAt: String get() = location
}

object ClueTracker {
    val VALID_ROUTES = setOf("search", "talk", "skill", "item")

    private val INVESTIGATIVE_SKILLS = setOf(
        "Investigation", "Perception", "Insight", "Arcana", "History", "Nature", "Religion", "Medicine", "Survival"
    )

    private val SEARCH_EXAMINE_KEYWORDS = Regex(
        "\\b(search|examine|inspect|investigate|look closely|look for clues|check for|scour|study|scan|rummage|sift)\\b",
        RegexOption.IGNORE_CASE
    )

    fun normalizeRoute(raw: String, locationHint: String = "", textHint: String = ""): String {
        val clean = raw.trim().lowercase()
        if (clean in VALID_ROUTES) return clean
        if (clean.contains("talk") || clean.contains("ask") || clean.contains("question") || clean.contains("persua") || clean.contains("social")) return "talk"
        if (clean.contains("item") || clean.contains("key") || clean.contains("tool") || clean.contains("use")) return "item"
        if (clean.contains("skill") || clean.contains("lock") || clean.contains("climb") || clean.contains("hack") || clean.contains("repair") || clean.contains("force")) return "skill"
        if (clean.contains("search") || clean.contains("examine") || clean.contains("investigat") || clean.contains("spot")) return "search"

        val hintLower = "$locationHint $textHint".lowercase()
        return when {
            hintLower.contains("talk") || hintLower.contains("ask") || hintLower.contains("admits") || hintLower.contains("tells") -> "talk"
            hintLower.contains("key") || hintLower.contains("badge") || hintLower.contains("token") || hintLower.contains("tool") || hintLower.contains("gear") -> "item"
            hintLower.contains("lock") || hintLower.contains("mechanism") || hintLower.contains("bypass") || hintLower.contains("climb") -> "skill"
            else -> "search"
        }
    }

    fun extractPointsOfInterest(locationNoteContent: String): List<String> {
        if (locationNoteContent.isBlank()) return emptyList()
        val parsed = NoteFormat.parseContent(locationNoteContent)
        val rawPoi = parsed["Points of interest"]
            ?: parsed["points of interest"]
            ?: parsed["DM only"]?.lines()?.firstOrNull { it.trim().startsWith("Points of interest:", ignoreCase = true) }
                ?.substringAfter(":")?.trim()
            ?: ""
        if (rawPoi.isBlank()) return emptyList()
        return rawPoi.split(";")
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.equals("none", ignoreCase = true) }
    }

    fun buildDmClueStatusLine(
        clues: List<TrackedClue>,
        currentLocation: String,
        presentNpcs: List<String>,
        connectedLocations: List<String>,
        pointsOfInterest: List<String> = emptyList()
    ): String {
        val locLabel = currentLocation.ifBlank { "current location" }
        val poiSuffix = if (pointsOfInterest.isNotEmpty()) {
            " Points of interest here: ${pointsOfInterest.joinToString("; ")}. Only offer a search or examine option for something listed in Points of interest."
        } else ""

        if (clues.isEmpty() && pointsOfInterest.isEmpty()) return ""

        val unrevealedHere = unrevealedCluesAt(clues, currentLocation, presentNpcs)
        val progressText = if (clues.isNotEmpty()) renderClueProgress(clues) else "No tracked clues"
        val actionablePois = pointsOfInterest.filter { !it.lowercase().endsWith("nothing") && !it.lowercase().contains("leads to: nothing") && !it.lowercase().contains("leads to nothing") }

        return if (unrevealedHere.isNotEmpty() || actionablePois.isNotEmpty()) {
            val routesHere = unrevealedHere.map { it.route }.distinct().joinToString(", ").ifBlank { "search" }
            "[Clue Progress: $progressText]\n[Location Clue Status for $locLabel: ${unrevealedHere.size} unrevealed clue(s) available here via routes ($routesHere).$poiSuffix]"
        } else {
            val nextLocHint = if (connectedLocations.isNotEmpty()) " Connected locations: ${connectedLocations.joinToString(", ")}." else ""
            "[Clue Progress: $progressText]\n[Location Clue Status for $locLabel: NOTHING IS HIDDEN HERE (0 unrevealed clues at this location).$poiSuffix Do NOT offer any search, examine, Investigation, or Perception rolls in this location — describe things plainly with no roll and offer options to act or move on.$nextLocHint]"
        }
    }

    fun formatClueLine(c: TrackedClue): String {
        val marker = if (c.found) "[FOUND]" else "[UNFOUND]"
        val cleanTitle = c.title.replace("|", "/").replace("\n", " ").trim().ifBlank { "Clue" }
        val cleanLoc = c.location.replace("|", "/").replace("\n", " ").trim().ifBlank { "Any" }
        val cleanRoute = normalizeRoute(c.route, cleanLoc, c.text)
        val cleanPoints = c.pointsTo.replace("|", "/").replace("\n", " ").trim().ifBlank { "Story" }
        val cleanText = c.text.replace("|", "/").replace("\n", " ").trim()
        return "$marker $cleanTitle | location: $cleanLoc | route: $cleanRoute | pointsTo: $cleanPoints | text: $cleanText"
    }

    fun parseClueLine(line: String): TrackedClue? {
        val trimmed = line.trim().removePrefix("DM only:").trim()
        if (trimmed.isBlank()) return null

        // Bracketed title without FOUND/UNFOUND prefix: [Title] Clue: ... | Found at: ... | Route: ... | Points to: ...
        val plainBracketMatch = Regex("^\\[(?!FOUND\\b|UNFOUND\\b)([^\\]]+)\\]\\s*(.+)$", RegexOption.IGNORE_CASE).find(trimmed)
        if (plainBracketMatch != null) {
            val title = plainBracketMatch.groupValues[1].trim()
            val rest = plainBracketMatch.groupValues[2]
            val parts = rest.split("|").map { it.trim() }
            var location = "Any"
            var route = "search"
            var pointsTo = "Story"
            var text = ""
            for (p in parts) {
                val k = p.substringBefore(':').trim().lowercase()
                val v = p.substringAfter(':', "").trim()
                when (k) {
                    "location", "found at" -> location = v
                    "route" -> route = v
                    "pointsto", "points to" -> pointsTo = v
                    "text", "clue" -> text = v
                }
            }
            if (text.isBlank()) text = title
            return TrackedClue(
                title = title,
                text = text,
                location = location,
                route = normalizeRoute(route, location, text),
                pointsTo = pointsTo,
                found = false
            )
        }

        // Structured format: [UNFOUND] Title | location: X | route: Y | pointsTo: Z | text: W
        val markerMatch = Regex("^\\[(FOUND|UNFOUND)\\]\\s*(.+)$", RegexOption.IGNORE_CASE).find(trimmed)
        if (markerMatch != null) {
            val isFound = markerMatch.groupValues[1].equals("FOUND", ignoreCase = true)
            val rest = markerMatch.groupValues[2]
            val parts = rest.split("|").map { it.trim() }
            if (parts.isNotEmpty()) {
                val title = parts[0].trim()
                var location = "Any"
                var route = "search"
                var pointsTo = "Story"
                var text = ""
                for (i in 1 until parts.size) {
                    val p = parts[i]
                    val k = p.substringBefore(':').trim().lowercase()
                    val v = p.substringAfter(':', "").trim()
                    when (k) {
                        "location", "found at" -> location = v
                        "route" -> route = v
                        "pointsto", "points to" -> pointsTo = v
                        "text", "clue" -> text = v
                    }
                }
                if (text.isBlank() && parts.size == 1) text = title
                return TrackedClue(
                    title = title,
                    text = text,
                    location = location,
                    route = normalizeRoute(route, location, text),
                    pointsTo = pointsTo,
                    found = isFound
                )
            }
        }

        // Legacy format: Title: clue text (found at: X; points to: Y)
        val legacyMatch = Regex("^(.*?):\\s*(.*?)\\s*\\(found at:\\s*(.*?);\\s*points to:\\s*(.*?)\\)\\s*$", RegexOption.IGNORE_CASE).find(trimmed)
        if (legacyMatch != null) {
            val title = legacyMatch.groupValues[1].trim()
            val text = legacyMatch.groupValues[2].trim()
            val loc = legacyMatch.groupValues[3].trim()
            val pts = legacyMatch.groupValues[4].trim()
            return TrackedClue(
                title = title,
                text = text,
                location = loc,
                route = normalizeRoute("", loc, text),
                pointsTo = pts,
                found = false
            )
        }

        return null
    }

    fun parseClues(trailContent: String, progressContent: String? = null): List<TrackedClue> {
        val base = parseClueTrail(trailContent)
        if (progressContent.isNullOrBlank()) return base
        val progLower = progressContent.lowercase()
        return base.map { c ->
            if (c.found || progLower.contains("- ${c.title.lowercase()}")) c.copy(found = true) else c
        }
    }

    fun parseClueTrail(content: String): List<TrackedClue> {
        val raw = content.lines()
            .flatMap { line ->
                // NoteFormat.parseContent joins multiple "DM only" lines with "; " if re-parsed, or keeps "\n"
                if (line.contains("[UNFOUND]") || line.contains("[FOUND]")) {
                    line.split(Regex("(?=\\[(?:FOUND|UNFOUND)\\])")).map { it.trim().trimEnd(';') }
                } else {
                    listOf(line)
                }
            }
        return raw.mapNotNull { parseClueLine(it) }
    }

    fun renderClueTrail(clues: List<TrackedClue>): String =
        clues.joinToString("\n") { formatClueLine(it) }

    fun renderClueProgress(clues: List<TrackedClue>): String {
        val found = clues.filter { it.found }
        if (found.isEmpty()) return "Revealed clues: none yet."
        return "Revealed clues:\n" + found.joinToString("\n") {
            "- ${it.title} (found at ${it.location} via ${it.route}): ${it.text} [points to: ${it.pointsTo}]"
        }
    }

    fun matchesLocationOrPresent(clueLocation: String, currentLocation: String, presentNpcs: List<String>): Boolean {
        val cLoc = clueLocation.trim().lowercase()
        if (cLoc.isBlank() || cLoc == "?" || cLoc == "any" || cLoc == "anywhere") return true

        val curLoc = currentLocation.trim().lowercase()
        if (curLoc.isNotBlank()) {
            if (curLoc.contains(cLoc) || cLoc.contains(curLoc)) return true
            val cWords = cLoc.split(Regex("[^a-z0-9]+")).filter { it.length >= 4 }
            val curWords = curLoc.split(Regex("[^a-z0-9]+")).filter { it.length >= 4 }
            if (cWords.isNotEmpty() && cWords.any { it in curWords }) return true
        }

        for (npc in presentNpcs) {
            val nLower = npc.trim().lowercase()
            if (nLower.isBlank()) continue
            if (nLower.contains(cLoc) || cLoc.contains(nLower)) return true
            val nWords = nLower.split(Regex("[^a-z0-9]+")).filter { it.length >= 4 }
            val cWords = cLoc.split(Regex("[^a-z0-9]+")).filter { it.length >= 4 }
            if (nWords.isNotEmpty() && nWords.any { it in cWords }) return true
        }

        return false
    }

    fun unrevealedCluesAt(
        clues: List<TrackedClue>,
        currentLocation: String,
        presentNpcs: List<String>
    ): List<TrackedClue> {
        return clues.filter { !it.found && matchesLocationOrPresent(it.location, currentLocation, presentNpcs) }
    }

    fun hasUnrevealedClueAt(
        clues: List<TrackedClue>,
        currentLocation: String,
        presentNpcs: List<String>
    ): Boolean {
        if (clues.isEmpty()) return false
        return unrevealedCluesAt(clues, currentLocation, presentNpcs).isNotEmpty()
    }

    fun isInvestigativeCheck(skill: String, actionContext: String): Boolean {
        val cleanSkill = skill.trim()
        if (INVESTIGATIVE_SKILLS.any { it.equals(cleanSkill, ignoreCase = true) }) return true
        return SEARCH_EXAMINE_KEYWORDS.containsMatchIn(actionContext)
    }

    fun preferredRouteForSkill(skill: String, actionContext: String): String {
        val s = skill.lowercase()
        val a = actionContext.lowercase()
        return when {
            s in setOf("persuasion", "deception", "intimidation", "insight", "performance") ||
                a.contains("talk") || a.contains("ask") || a.contains("question") -> "talk"
            s in setOf("investigation", "perception") || SEARCH_EXAMINE_KEYWORDS.containsMatchIn(actionContext) -> "search"
            a.contains("use ") || a.contains("item") || a.contains("key") || a.contains("medkit") -> "item"
            else -> "skill"
        }
    }

    fun pickNextUnrevealedClue(
        clues: List<TrackedClue>,
        currentLocation: String,
        presentNpcs: List<String>,
        skill: String = "",
        actionContext: String = ""
    ): TrackedClue? {
        val localUnfound = unrevealedCluesAt(clues, currentLocation, presentNpcs)
        if (localUnfound.isEmpty()) return null
        val targetLower = actionContext.lowercase()
        if (targetLower.isNotBlank()) {
            val poiMatch = localUnfound.firstOrNull { c ->
                val titleLow = c.title.lowercase()
                val textLow = c.text.lowercase()
                val ptsLow = c.pointsTo.lowercase()
                targetLower.contains(titleLow) || targetLower.contains(textLow) || targetLower.contains(ptsLow)
            }
            if (poiMatch != null) return poiMatch
        }
        val prefRoute = preferredRouteForSkill(skill, actionContext)
        return localUnfound.firstOrNull { it.route.equals(prefRoute, ignoreCase = true) } ?: localUnfound.first()
    }

    fun markClueFound(clues: List<TrackedClue>, targetClue: TrackedClue): List<TrackedClue> {
        var marked = false
        return clues.map { c ->
            if (!marked && !c.found && c.title.equals(targetClue.title, ignoreCase = true) && c.text == targetClue.text) {
                marked = true
                c.copy(found = true)
            } else {
                c
            }
        }
    }

    fun chooseAlternativeRoute(
        targetClue: TrackedClue?,
        failedSkill: String,
        currentLocation: String,
        presentNpcs: List<String>,
        connectedLocations: List<String>,
        allClues: List<TrackedClue> = emptyList()
    ): String {
        if (targetClue != null) {
            val sibling = allClues.firstOrNull {
                !it.found &&
                it.title != targetClue.title &&
                it.pointsTo.equals(targetClue.pointsTo, ignoreCase = true)
            }
            if (sibling != null) {
                return "Use the '${sibling.route}' route at ${sibling.location} (${sibling.title})"
            }
        }

        val failedRoute = preferredRouteForSkill(failedSkill, "")
        val npc = presentNpcs.firstOrNull { !it.equals("Player", ignoreCase = true) }
        val nextLoc = connectedLocations.firstOrNull()
        val locName = currentLocation.ifBlank { "this area" }

        return when (failedRoute) {
            "talk" -> {
                if (nextLoc != null) {
                    "Search $locName for a physical bypass/item, or advance directly to $nextLoc"
                } else {
                    "Search $locName for physical controls/tools or use an item instead of relying on persuasion"
                }
            }
            "search" -> {
                if (npc != null) {
                    "Talk to $npc about what they know, or use a practical tool/skill${if (nextLoc != null) " to move toward $nextLoc" else ""}"
                } else if (nextLoc != null) {
                    "Stop searching here and advance to $nextLoc or use an item/tool"
                } else {
                    "Switch to a hands-on skill or item route instead of searching"
                }
            }
            else -> {
                if (npc != null) {
                    "Coordinate with $npc for an alternate approach or use an item in $locName"
                } else if (nextLoc != null) {
                    "Take the alternate route leading to $nextLoc"
                } else {
                    "Use an item or examine another angle in $locName"
                }
            }
        }
    }
}

object EscapeClockManager {

    fun parseStages(clockRaw: String): List<String> =
        clockRaw.split(";").map { it.trim() }.filter { it.isNotEmpty() }
}

object RollEngine {

    val SKILL_ABILITY: Map<String, Int> = mapOf(
        "Athletics" to 0,
        "Acrobatics" to 1,
        "Sleight of Hand" to 1,
        "Stealth" to 1,
        "Arcana" to 3,
        "History" to 3,
        "Investigation" to 3,
        "Nature" to 3,
        "Religion" to 3,
        "Animal Handling" to 4,
        "Insight" to 4,
        "Medicine" to 4,
        "Perception" to 4,
        "Survival" to 4,
        "Deception" to 5,
        "Intimidation" to 5,
        "Performance" to 5,
        "Persuasion" to 5
    )

    private val ABILITY_FULL_MAP = mapOf(
        "str" to 0, "strength" to 0,
        "dex" to 1, "dexterity" to 1,
        "con" to 2, "constitution" to 2,
        "int" to 3, "intelligence" to 3,
        "wis" to 4, "wisdom" to 4,
        "cha" to 5, "charisma" to 5
    )

    fun modifierFor(sheet: CharacterSheet?, request: String): ResolvedRoll {
        val trimmedReq = request.trim()
        if (sheet == null || trimmedReq.isBlank()) {
            return ResolvedRoll(trimmedReq.ifBlank { "Roll" }, 0, RollSource.NONE)
        }

        val reqLower = trimmedReq.lowercase()
        val words = reqLower.split(Regex("[^a-z0-9_]+")).filter { it.isNotEmpty() }

        // a) Saving throw check (uses effectiveSaveProfs with class fallback)
        if (reqLower.contains("save") || reqLower.contains("saving throw")) {
            for ((abbrev, idx) in ABILITY_FULL_MAP) {
                if (words.contains(abbrev)) {
                    val canonicalAbbrev = ABILITY_NAMES[idx]
                    val abMod = sheet.mod(idx)
                    val isProficient = sheet.isSaveProficient(idx)
                    val mod = abMod + if (isProficient) sheet.profBonus else 0
                    val bd = if (isProficient) "$canonicalAbbrev ${signed(abMod)}, Prof +${sheet.profBonus}" else "$canonicalAbbrev ${signed(abMod)}"
                    return ResolvedRoll("$canonicalAbbrev save", mod, RollSource.SAVE, bd)
                }
            }
        }

        // b) Initiative (DEX + Jack of All Trades + Gloom Stalker WIS + Alert +5)
        if (words.contains("initiative")) {
            val dexMod = sheet.mod(1)
            var total = dexMod
            val parts = mutableListOf("DEX ${signed(dexMod)}")
            if (sheet.hasJackOfAllTrades()) {
                val joat = sheet.profBonus / 2
                total += joat
                parts.add("JoAT +$joat")
            }
            if (sheet.subclass.equals("Gloom Stalker", ignoreCase = true) && sheet.level >= 3) {
                val wis = sheet.mod(4)
                total += wis
                parts.add("WIS ${signed(wis)}")
            }
            if (sheet.feats.any { it.equals("Alert", ignoreCase = true) }) {
                total += 5
                parts.add("Alert +5")
            }
            return ResolvedRoll("Initiative", total, RollSource.INITIATIVE, parts.joinToString(", "))
        }

        fun matchesPhrase(text: String, phrase: String): Boolean {
            val pattern = Regex("\\b" + Regex.escape(phrase.trim()) + "\\b", RegexOption.IGNORE_CASE)
            return pattern.containsMatchIn(text)
        }

        // c) Listed skill in sheet.skills (dynamically adds profBonus / 2x Expertise)
        val listedSkills = sheet.skills.filter { skill ->
            matchesPhrase(trimmedReq, skill.name)
        }.sortedByDescending { it.name.length }

        if (listedSkills.isNotEmpty()) {
            val bestSkill = listedSkills.first()
            val abIdx = SKILL_ABILITY.entries.firstOrNull { it.key.equals(bestSkill.name.trim(), ignoreCase = true) }?.value
            if (abIdx != null) {
                val abMod = sheet.mod(abIdx)
                val isExp = sheet.hasExpertise(bestSkill.name)
                val computed = abMod + sheet.profBonus * (if (isExp) 2 else 1)
                val finalMod = maxOf(computed, bestSkill.mod)
                val bd = if (isExp) "${ABILITY_NAMES[abIdx]} ${signed(abMod)}, Exp +${sheet.profBonus * 2}"
                else "${ABILITY_NAMES[abIdx]} ${signed(abMod)}, Prof +${sheet.profBonus}"
                return ResolvedRoll(bestSkill.name, finalMod, RollSource.SHEET_SKILL, bd)
            }
            return ResolvedRoll(bestSkill.name, bestSkill.mod, RollSource.SHEET_SKILL)
        }

        // d) Skill from SKILL_ABILITY (unlisted skills — includes Bard Jack of All Trades)
        val unlistedSkills = SKILL_ABILITY.keys.filter { skillName ->
            matchesPhrase(trimmedReq, skillName)
        }.sortedByDescending { it.length }

        if (unlistedSkills.isNotEmpty()) {
            val bestSkillName = unlistedSkills.first()
            val abilityIdx = SKILL_ABILITY[bestSkillName] ?: 0
            val abMod = sheet.mod(abilityIdx)
            val joat = if (sheet.hasJackOfAllTrades()) sheet.profBonus / 2 else 0
            val bd = if (joat > 0) "${ABILITY_NAMES[abilityIdx]} ${signed(abMod)}, JoAT +$joat" else "${ABILITY_NAMES[abilityIdx]} ${signed(abMod)}"
            return ResolvedRoll(bestSkillName, abMod + joat, RollSource.SKILL_ABILITY, bd)
        }

        // e) Bare ability name or abbreviation as a whole word
        for ((abbrev, idx) in ABILITY_FULL_MAP) {
            if (words.contains(abbrev)) {
                val canonicalAbbrev = ABILITY_NAMES[idx]
                val abMod = sheet.mod(idx)
                val joat = if (sheet.hasJackOfAllTrades()) sheet.profBonus / 2 else 0
                val bd = if (joat > 0) "$canonicalAbbrev ${signed(abMod)}, JoAT +$joat" else "$canonicalAbbrev ${signed(abMod)}"
                return ResolvedRoll(canonicalAbbrev, abMod + joat, RollSource.ABILITY, bd)
            }
        }

        // f) Attack in sheet.attacks (dynamically ensures profBonus is applied)
        val matchedAttacks = sheet.attacks.filter { attack ->
            matchesPhrase(trimmedReq, attack.name)
        }.sortedByDescending { it.name.length }

        if (matchedAttacks.isNotEmpty()) {
            val bestAttack = matchedAttacks.first()
            val wInfo = DndRules.findWeaponInfo(bestAttack.name)
            if (wInfo != null) {
                val abIdx = when {
                    wInfo.isRanged -> 1
                    wInfo.isFinesse -> if (sheet.mod(1) >= sheet.mod(0)) 1 else 0
                    else -> 0
                }
                val abMod = sheet.mod(abIdx)
                val computed = abMod + sheet.profBonus
                val finalBonus = maxOf(computed, bestAttack.bonus)
                return ResolvedRoll(bestAttack.name, finalBonus, RollSource.ATTACK, "${ABILITY_NAMES[abIdx]} ${signed(abMod)}, Prof +${sheet.profBonus}")
            }
            return ResolvedRoll(bestAttack.name, bestAttack.bonus, RollSource.ATTACK)
        }

        // g) Otherwise
        return ResolvedRoll(trimmedReq, 0, RollSource.NONE)
    }

    data class RollEval(
        val success: Boolean,
        val degree: Degree,
        val tier: RollOutcomeTier
    )

    /**
     * Single source of truth for d20 roll outcome evaluation:
     * - Nat 20 = automatic success / critical success, regardless of modifier vs DC.
     * - Nat 1 = automatic failure, regardless of modifier vs DC.
     * - Otherwise success iff total >= DC; "clear success" iff total - DC >= 5; "near miss" iff missed by 1-3; otherwise plain failure.
     */
    fun evaluateRoll(kept: Int, total: Int, dc: Int): RollEval {
        if (kept == 20) {
            return RollEval(
                success = true,
                degree = Degree.CRITICAL_SUCCESS,
                tier = RollOutcomeTier.CRIT_SUCCESS
            )
        }
        if (kept == 1) {
            return RollEval(
                success = false,
                degree = Degree.CRITICAL_FAIL,
                tier = RollOutcomeTier.NAT_1
            )
        }
        val success = total >= dc
        return if (success) {
            val clear = (total - dc) >= 5
            RollEval(
                success = true,
                degree = if (clear) Degree.SUCCESS_CLEAR else Degree.SUCCESS,
                tier = RollOutcomeTier.SUCCESS
            )
        } else {
            val diff = dc - total
            val nearMiss = diff in 1..3
            val badly = diff >= 5
            RollEval(
                success = false,
                degree = if (badly) Degree.FAIL_BADLY else Degree.FAIL,
                tier = if (nearMiss) RollOutcomeTier.NEAR_MISS else RollOutcomeTier.FAIL
            )
        }
    }

    fun degreeFor(kept: Int, total: Int, dc: Int): Pair<Boolean, Degree> {
        val eval = evaluateRoll(kept, total, dc)
        return eval.success to eval.degree
    }

    fun outcomeTierFor(kept: Int, total: Int, dc: Int): RollOutcomeTier {
        return evaluateRoll(kept, total, dc).tier
    }

    fun roll(
        resolved: ResolvedRoll,
        difficulty: Difficulty = Difficulty.MEDIUM,
        mode: RollMode = RollMode.NORMAL,
        random: Random = Random.Default,
        dcOverride: Int? = null
    ): RollResult {
        val d20 = DiceRoller.rollD20(resolved.modifier, mode, random)
        val dc = dcOverride ?: difficulty.dc()
        val total = d20.kept + resolved.modifier
        val eval = evaluateRoll(d20.kept, total, dc)
        return RollResult(resolved, d20, difficulty, dc, eval.success, eval.degree, eval.tier)
    }

    /**
     * Synchronous wrapper for non-campaign combat checks (e.g. [RulesEngine.attemptHide])
     * so all production roll calls route through [RollEngine].
     */
    fun resolveSync(
        resolved: ResolvedRoll,
        difficulty: Difficulty = Difficulty.MEDIUM,
        mode: RollMode = RollMode.NORMAL,
        random: Random = Random.Default,
        dcOverride: Int? = null
    ): RollResult = roll(resolved, difficulty, mode, random, dcOverride)

    /**
     * Single canonical choke point for campaign skill/ability rolls.
     * Rolls the d20, records `passedRolls` (once, via [EpisodeRunner.dispatch] when an episode is
     * active or via [StoryRepository.recordRollPassed] in open-world play), and dispatches
     * [EpisodeEvent.RollResolved] outside any state lock.
     */
    suspend fun resolveAndReport(
        repo: StoryRepository?,
        campaignId: String,
        rollKey: String,
        resolved: ResolvedRoll,
        difficulty: Difficulty = Difficulty.MEDIUM,
        mode: RollMode = RollMode.NORMAL,
        random: Random = Random.Default,
        dcOverride: Int? = null,
        sheet: CharacterSheet? = null
    ): RollResult {
        val result = roll(resolved, difficulty, mode, random, dcOverride)
        val cleanKey = rollKey.trim()
        if (repo != null && campaignId.isNotBlank() && cleanKey.isNotBlank()) {
            val state = repo.storyDao.getState(campaignId)
            val flags = runCatching { org.json.JSONObject(state?.flags.orEmpty()) }.getOrNull() ?: org.json.JSONObject()
            val activeEp = NestedFlagsCodec.getActiveEpisode(flags)
            if (activeEp != null && !activeEp.completed) {
                EpisodeRunner.dispatch(
                    repo = repo,
                    campaignId = campaignId,
                    event = EpisodeEvent.RollResolved(
                        rollKey = cleanKey,
                        skill = resolved.label,
                        dc = result.dc,
                        passed = result.success
                    ),
                    sheet = sheet
                )
            } else if (result.success) {
                repo.recordRollPassed(campaignId, cleanKey)
            }
        }
        return result
    }

    fun dmMessage(r: RollResult, actionContext: String = ""): String {
        val degreeText = when (r.degree) {
            Degree.CRITICAL_SUCCESS -> "CRITICAL SUCCESS"
            Degree.SUCCESS_CLEAR -> "SUCCESS (clear)"
            Degree.SUCCESS -> "SUCCESS"
            Degree.FAIL -> if (r.outcomeTier == RollOutcomeTier.NEAR_MISS) "NEAR MISS" else "FAILURE"
            Degree.FAIL_BADLY -> "FAILURE (bad)"
            Degree.CRITICAL_FAIL -> "CRITICAL FAILURE"
        }
        val cleanContext = actionContext.trim().trim('"', '\'').take(80)
        return if (cleanContext.isNotBlank()) {
            "[ROLL] ${r.resolved.label}, attempting \"$cleanContext\": $degreeText"
        } else {
            "[ROLL] ${r.resolved.label}: $degreeText"
        }
    }

    /**
     * Builds the full [ROLL] message with the outcome tier and app-decided fail-forward instruction.
     * - Crit success: the clue plus a bonus.
     * - Success: the clue.
     * - Near miss (miss by <= 3): the clue, at the app's chosen cost.
     * - Fail: no clue now, the app's chosen consequence, and a named alternative route.
     * - Nat 1: a bigger consequence, and still a named alternative route.
     * - Investigative check with no unrevealed clue at location: note saying nothing is hidden here.
     */
    fun buildRollMessageWithDirective(
        r: RollResult,
        actionContext: String = "",
        clue: TrackedClue? = null,
        nothingHiddenHere: Boolean = false,
        consequence: RollConsequence? = null,
        alternativeRoute: String? = null,
        mechanicalSummary: List<String> = emptyList(),
        waveTriggeredNote: String? = null
    ): String {
        val base = dmMessage(r, actionContext)
        val mechLine = if (mechanicalSummary.isNotEmpty()) {
            " Applied by app: ${mechanicalSummary.joinToString(", ")}."
        } else ""
        val waveLine = if (!waveTriggeredNote.isNullOrBlank()) "\n$waveTriggeredNote" else ""

        if (nothingHiddenHere) {
            return "$base\n[ROLL DIRECTIVE — NOTHING HIDDEN HERE: No unrevealed clue or hidden item exists at this location. " +
                    "Tell the player plainly that nothing is hidden here, do NOT invent a mystery or empty lead, and do NOT offer any further search, examine, Investigation, or Perception options in this location.]$waveLine"
        }

        val directive = when (r.outcomeTier) {
            RollOutcomeTier.CRIT_SUCCESS -> {
                if (clue != null) {
                    "[ROLL DIRECTIVE — OUTCOME TIER: CRITICAL SUCCESS. Reveal this clue in full: \"${clue.title}: ${clue.text}\" (points to: ${clue.pointsTo}), PLUS give the player a bonus tactical advantage or extra useful detail. Narrate it directly and never repeat the same check.]"
                } else {
                    "[ROLL DIRECTIVE — OUTCOME TIER: CRITICAL SUCCESS. The action succeeds completely plus a bonus advantage for the player. Narrate it directly, move the story forward, and never repeat the same check.]"
                }
            }
            RollOutcomeTier.SUCCESS -> {
                if (clue != null) {
                    "[ROLL DIRECTIVE — OUTCOME TIER: SUCCESS. Reveal this clue: \"${clue.title}: ${clue.text}\" (points to: ${clue.pointsTo}). Narrate it directly, move the story forward, and never repeat the same check.]"
                } else {
                    "[ROLL DIRECTIVE — OUTCOME TIER: SUCCESS. The action succeeds cleanly. Narrate it directly, move the story forward, and never repeat the same check.]"
                }
            }
            RollOutcomeTier.NEAR_MISS -> {
                val costText = consequence?.narrative ?: "Progress comes at a minor immediate cost."
                if (clue != null) {
                    "[ROLL DIRECTIVE — OUTCOME TIER: NEAR MISS (missed by 3 or less — SUCCESS AT A COST). Reveal this clue: \"${clue.title}: ${clue.text}\" (points to: ${clue.pointsTo}), AND narrate this cost: $costText$mechLine Do NOT block progress and never repeat the same check.]"
                } else {
                    "[ROLL DIRECTIVE — OUTCOME TIER: NEAR MISS (missed by 3 or less — SUCCESS AT A COST). The player succeeds at the step, BUT narrate this cost: $costText$mechLine Do NOT block progress and never repeat the same check.]"
                }
            }
            RollOutcomeTier.FAIL -> {
                val consText = consequence?.narrative ?: "The attempt fails with an immediate complication."
                val routeText = alternativeRoute?.ifBlank { null } ?: "Switch to a different route (talk to an ally, use an item, or take another path)."
                "[ROLL DIRECTIVE — OUTCOME TIER: FAILURE (FAIL FORWARD). Do not reveal the clue from this check right now. Narrate this consequence: $consText$mechLine A failed roll NEVER ends the lead — immediately open this alternative route in your narration and options: $routeText. Never repeat the same check.]"
            }
            RollOutcomeTier.NAT_1 -> {
                val consText = consequence?.narrative ?: "The attempt goes badly wrong with a serious complication."
                val routeText = alternativeRoute?.ifBlank { null } ?: "Switch to a different route (talk to an ally, use an item, or take another path)."
                "[ROLL DIRECTIVE — OUTCOME TIER: CRITICAL FAILURE (NAT 1 — FAIL FORWARD). Do not reveal the clue from this check right now. Narrate this major consequence: $consText$mechLine Even on a Nat 1, the storyline is NEVER cut off — immediately open this alternative route in your narration and options: $routeText. Never repeat the same check.]"
            }
        }

        return "$base\n$directive$waveLine"
    }

    fun resultMessage(r: RollResult): String {
        val modStr = signed(r.resolved.modifier)
        val d20Text = when (r.d20.mode) {
            RollMode.NORMAL -> "d20 ${r.d20.raw1}"
            RollMode.ADVANTAGE -> "d20 ${r.d20.raw1} and ${r.d20.raw2} (advantage, kept ${r.d20.kept})"
            RollMode.DISADVANTAGE -> "d20 ${r.d20.raw1} and ${r.d20.raw2} (disadvantage, kept ${r.d20.kept})"
        }
        val total = r.d20.kept + r.resolved.modifier
        val degreeText = when (r.degree) {
            Degree.CRITICAL_SUCCESS -> "CRITICAL SUCCESS"
            Degree.SUCCESS_CLEAR -> "SUCCESS (clear)"
            Degree.SUCCESS -> "SUCCESS"
            Degree.FAIL -> if (r.outcomeTier == RollOutcomeTier.NEAR_MISS) "NEAR MISS (SUCCESS AT A COST)" else "FAILURE"
            Degree.FAIL_BADLY -> "FAILURE (bad)"
            Degree.CRITICAL_FAIL -> "CRITICAL FAILURE"
        }
        val modDetail = if (r.resolved.breakdown.isNotBlank()) "$modStr; ${r.resolved.breakdown}" else modStr
        return "[ROLL] ${r.resolved.label} ($modDetail): $d20Text, total $total vs DC ${r.dc}: $degreeText"
    }
}

object AttackDetector {
    private val ATTACK_VERBS = Regex("\\b(attack|shoot|stab|strike|hit|fire at|slash|punch|bash)\\b", RegexOption.IGNORE_CASE)
    private val NEGATIVE_VERBS = Regex("\\b(threaten|draw on|draws on|threatens)\\b", RegexOption.IGNORE_CASE)
    private val ENVIRONMENTAL_TARGETS = Regex("\\b(door|lock|chest|gate|rope|wall|crate|barrel|box|window|barricade|chain|fence|rock|boulder)\\b", RegexOption.IGNORE_CASE)
    private val NON_COMBAT_IDIOMS = Regex(
        "\\b(strike a deal|strike a bargain|strike up|strike a pose|hit the road|hit the trail|hit the sack|hit the books|" +
            "hit the deck|hit the lights|hit the hay|hit it off|shoot the breeze|shoot hoops|fire at will|attack the problem|" +
            "attack the issue|attack this task|attack the question)\\b",
        RegexOption.IGNORE_CASE
    )
    private val STOP_WORDS = setOf("the", "and", "a", "an", "of", "in", "to", "for", "with", "on", "at", "by", "from")

    val GENERIC_CREATURE_TYPES = setOf(
        "guard", "goblin", "wolf", "bear", "thug", "bandit", "beast", "cultist", "orc", "skeleton", "commoner"
    )

    fun isAttackIntent(actionText: String): Boolean {
        if (actionText.isBlank()) return false
        if (NON_COMBAT_IDIOMS.containsMatchIn(actionText)) return false
        val hasAttack = ATTACK_VERBS.containsMatchIn(actionText)
        val hasNegative = NEGATIVE_VERBS.containsMatchIn(actionText)
        val isEnvironment = ENVIRONMENTAL_TARGETS.containsMatchIn(actionText)
        return hasAttack && !hasNegative && !isEnvironment
    }

    fun isGenericCreature(name: String): Boolean {
        val clean = name.trim().lowercase()
        val allTypes = GENERIC_CREATURE_TYPES + CampaignAliasResolver.allEnemyKeywords()
        return allTypes.any { clean.contains(it) }
    }

    fun findTargetNpcName(playerText: String, presentListText: String, noteTitles: List<String>): String? {
        val candidates = mutableListOf<String>()
        // 1. Present NPCs in active scene
        presentListText.split(",", ";", " and ", "&")
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.equals("Player", ignoreCase = true) }
            .forEach { candidates.add(it) }

        // 2. Active skin enemy display names
        CampaignAliasResolver.getActiveSkin()?.allEnemyDisplayNames()?.forEach { candidates.add(it) }

        // Only NPCs in the active scene or the active skin's enemy names can be a target;
        // a creature type merely named by the player is never a target by itself.

        val distinctCandidates = candidates.distinct().filter { it.isNotBlank() }

        return distinctCandidates.filter { candidate ->
            val candLower = candidate.lowercase().trim()
            if (candLower.isBlank()) return@filter false

            // Full candidate exact word-boundary match
            val fullMatch = Regex("\\b${Regex.escape(candLower)}\\b", RegexOption.IGNORE_CASE).containsMatchIn(playerText)
            if (fullMatch) return@filter true

            // Sub-word matching excluding stop words with word boundaries
            val words = candLower.split(" ")
                .map { it.trim() }
                .filter { it.length >= 3 && it !in STOP_WORDS }
            words.any { word ->
                Regex("\\b${Regex.escape(word)}\\b", RegexOption.IGNORE_CASE).containsMatchIn(playerText)
            }
        }.maxByOrNull { it.length }
    }

    fun defaultEnemyStats(targetName: String, playerLevel: Int = 1): Pair<Int, Int> {
        val skinRole = CampaignAliasResolver.resolveEnemyRole(targetName)
        if (skinRole != null) {
            val tpl = EnemyTemplates.templateForRole(skinRole)
            return tpl.hp to tpl.ac
        }
        val t = targetName.lowercase()
        return when {
            t.contains("commoner") -> 6 to 10
            t.contains("guard") -> 11 to 16
            t.contains("thug") -> 32 to 11
            t.contains("bandit") -> 11 to 12
            t.contains("beast") || t.contains("wolf") || t.contains("bear") -> 13 to 12
            t.contains("cultist") -> 9 to 12
            t.contains("goblin") -> 7 to 15
            t.contains("orc") -> 15 to 13
            t.contains("skeleton") -> 13 to 8
            else -> (10 + playerLevel * 3) to (11 + playerLevel / 2)
        }
    }
}
