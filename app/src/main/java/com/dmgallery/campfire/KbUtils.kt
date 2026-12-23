package com.dmgallery.campfire

object KbUtils {

    val VALID_CATEGORIES = listOf(
        "User Info",
        "User Projects",
        "User Vehicles",
        "User Home",
        "User Tools",
        "User Preferences",
        "Chess",
        "To Do",
        "People",
        "Decisions"
    )

    val STOP_WORDS = setOf(
        "the", "a", "an", "my", "your", "and", "or", "is", "to", "in", "at",
        "of", "for", "on", "it", "with", "this", "that", "me", "i", "we",
        "you", "they", "was", "be", "by", "as", "are", "do", "does", "did",
        "have", "has", "had", "can", "could", "would", "should", "will", "what",
        "how", "where", "when", "why", "who"
    )

    fun mapCategory(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return "User Info"

        // 1. Direct match against VALID_CATEGORIES
        VALID_CATEGORIES.firstOrNull { it.equals(trimmed, ignoreCase = true) }?.let { return it }

        val strippedRaw = if (trimmed.startsWith("User ", ignoreCase = true)) {
            trimmed.substring(5).trim()
        } else {
            trimmed
        }

        // 2. Check match where "User " is stripped from VALID_CATEGORIES
        VALID_CATEGORIES.firstOrNull { cat ->
            val strippedCat = if (cat.startsWith("User ", ignoreCase = true)) cat.substring(5).trim() else cat
            strippedCat.equals(strippedRaw, ignoreCase = true)
        }?.let { return it }

        // 3. Partial check only if raw string has at least 3 characters
        if (strippedRaw.length >= 3) {
            VALID_CATEGORIES.firstOrNull { cat ->
                val strippedCat = if (cat.startsWith("User ", ignoreCase = true)) cat.substring(5).trim() else cat
                strippedCat.contains(strippedRaw, ignoreCase = true) || strippedRaw.contains(strippedCat, ignoreCase = true)
            }?.let { return it }
        }

        return "User Info"
    }

    val PROJECT_SECTIONS = listOf(
        "Overview",
        "Progress",
        "Specs & Decisions",
        "Next Steps",
        "Open Questions"
    )

    data class SectionPatch(
        val section: String,
        val op: String = "add",
        val lines: List<String> = emptyList()
    )

    fun canonicalSectionName(raw: String, category: String = "User Projects"): String {
        val clean = raw.trim().lowercase()
        return when {
            clean in listOf("overview", "summary", "project", "client", "info", "about") -> "Overview"
            clean in listOf("progress", "updates", "update", "log", "completed", "done") -> "Progress"
            clean in listOf("specs", "decisions", "specs & decisions", "specs and decisions", "materials", "measurements", "details") -> "Specs & Decisions"
            clean in listOf("next steps", "next", "todo", "to do", "checklist", "plan", "upcoming") -> "Next Steps"
            clean in listOf("open questions", "questions", "unknowns", "tbd") -> "Open Questions"
            category.equals("User Projects", ignoreCase = true) -> "Progress"
            else -> raw.trim().ifBlank { "Notes" }
        }
    }

    private fun normalizeBulletLine(rawLine: String, section: String): String {
        val trimmed = rawLine.trim()
        if (trimmed.isBlank()) return ""
        val isChecklist = section.equals("Next Steps", ignoreCase = true)
        return when {
            trimmed.startsWith("- [ ] ") || trimmed.startsWith("- [x] ", ignoreCase = true) -> trimmed
            trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                val body = trimmed.substring(2).trim()
                if (isChecklist) "- [ ] $body" else "- $body"
            }
            else -> if (isChecklist) "- [ ] $trimmed" else "- $trimmed"
        }
    }

    private fun parseSections(content: String, category: String): LinkedHashMap<String, MutableList<String>> {
        val map = LinkedHashMap<String, MutableList<String>>()
        var currentSection = if (category.equals("User Projects", ignoreCase = true)) "Overview" else "Notes"
        for (rawLine in content.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.startsWith("## ")) {
                currentSection = canonicalSectionName(trimmed.removePrefix("## ").trim(), category)
                map.getOrPut(currentSection) { mutableListOf() }
            } else if (trimmed.startsWith("# ") && !trimmed.startsWith("## ")) {
                // Skip top-level H1 title if present
                continue
            } else if (trimmed.isNotBlank()) {
                val list = map.getOrPut(currentSection) { mutableListOf() }
                list.add(trimmed)
            }
        }
        return map
    }

    fun applySectionPatches(
        existingContent: String,
        patches: List<SectionPatch>,
        category: String = "User Projects",
        maxChars: Int = 3600
    ): String {
        val sections = if (existingContent.isBlank()) {
            LinkedHashMap()
        } else {
            parseSections(existingContent, category)
        }

        for (patch in patches) {
            val secName = canonicalSectionName(patch.section, category)
            val normalizedNew = patch.lines
                .map { normalizeBulletLine(it, secName) }
                .filter { it.isNotBlank() }

            when (patch.op.lowercase().trim()) {
                "replace" -> {
                    if (normalizedNew.isEmpty()) {
                        sections.remove(secName)
                    } else {
                        sections[secName] = normalizedNew.distinctBy { it.lowercase() }.toMutableList()
                    }
                }
                "remove" -> {
                    val existing = sections[secName] ?: continue
                    val needles = patch.lines.map { it.trim().removePrefix("- ").removePrefix("* ").lowercase() }.filter { it.isNotBlank() }
                    existing.removeAll { line ->
                        val cleanLine = line.lowercase()
                        needles.any { needle -> cleanLine.contains(needle) }
                    }
                    if (existing.isEmpty()) sections.remove(secName)
                }
                else -> { // "add"
                    if (normalizedNew.isEmpty()) continue
                    val existing = sections.getOrPut(secName) { mutableListOf() }
                    for (line in normalizedNew) {
                        val core = line.removePrefix("- [ ] ").removePrefix("- [x] ").removePrefix("- ").removePrefix("* ").trim().lowercase()
                        val alreadyHas = existing.any {
                            val exCore = it.removePrefix("- [ ] ").removePrefix("- [x] ").removePrefix("- ").removePrefix("* ").trim().lowercase()
                            exCore == core || exCore.contains(core)
                        }
                        if (!alreadyHas) {
                            existing.add(line)
                        }
                    }
                }
            }
        }

        fun render(): String {
            val orderedKeys = buildList {
                if (category.equals("User Projects", ignoreCase = true)) {
                    for (s in PROJECT_SECTIONS) {
                        if (sections[s]?.isNotEmpty() == true) add(s)
                    }
                }
                for (k in sections.keys) {
                    if (k !in this && sections[k]?.isNotEmpty() == true) add(k)
                }
            }
            return orderedKeys.joinToString("\n\n") { key ->
                val body = sections[key].orEmpty().joinToString("\n")
                "## $key\n$body"
            }.trim()
        }

        var rendered = render()
        // Trim oldest Progress bullets first so Overview and Specs & Decisions are preserved
        while (rendered.length > maxChars) {
            val progress = sections["Progress"]
            if (progress != null && progress.size > 1) {
                progress.removeAt(0)
                rendered = render()
                continue
            }
            val largestOther = sections.entries
                .filter { it.key != "Overview" && it.key != "Specs & Decisions" && it.value.size > 1 }
                .maxByOrNull { it.value.size }
            if (largestOther != null) {
                largestOther.value.removeAt(0)
                rendered = render()
                continue
            }
            rendered = rendered.take(maxChars).trimEnd()
            break
        }
        return rendered
    }

    fun isGenericTitle(title: String): Boolean {
        val clean = title.trim().lowercase()
        if (clean.isBlank()) return true
        if (clean in setOf("new chat", "new project", "project", "progress", "notes")) return true
        val tokens = clean.split(Regex("[\\s\\-_/,()]+")).filter { it.isNotBlank() }
        val specificTokens = tokens.filter { it !in STOP_WORDS && it !in GENERIC_PROJECT_TITLE_WORDS && it != "progress" && it != "update" && it != "front" && it != "back" && it != "side" }
        return specificTokens.isEmpty()
    }

    private val NOTE_COMMAND_REGEX = Regex(
        "\\b(change|rename|edit|update|delete|remove)\\s+(the\\s+)?(note\\s+)?(title|name|note|category)\\b",
        RegexOption.IGNORE_CASE
    )

    private val GREETING_ONLY_REGEX = Regex(
        "^(hi|hello|hey(?:\\s+there)?|yo|sup|thanks|thank you|thx|ty|ok|okay|k|got it|sounds good|cool|nice|great|awesome|perfect|sure|yes|yeah|yep|no|nope|bye|goodbye)[!.,\\s]*$",
        RegexOption.IGNORE_CASE
    )

    private val QUESTION_START_REGEX = Regex(
        "^(how|what|why|when|where|who|which|can|could|would|should|do|does|did|is|are|will|have|has)\\b",
        RegexOption.IGNORE_CASE
    )

    private val PERSONAL_OR_DURABLE_CUE_REGEX = Regex(
        """(?i)\b(?:i'?m|im|i\s+am|i'?ve|ive|i\s+have|i'?ll|ill|we'?re|we\s+are|we'?ve|we\s+have|my|mine|our|ours|prefer|prefers|preferred|always|usually|never|decided|decide|going\s+with|going\s+to|working\s+on|planning\s+to|building|built|framed|fixing|repair|repairing|remodel|remodeling|estimate|estimating|bid|bidding|client|customer|bought|installed|planted|raising|growing|own|owns|switched\s+to|moved\s+to|diagnosed|allergic|taking|save|remember|actually|instead|correction)\b"""
    )

    /**
     * Permissive pre-gate for the post-reply KB extraction pass.
     * Skips only empty messages, pure greetings/acknowledgments, explicit note-rename commands,
     * and standalone single-turn impersonal trivia questions. Multi-turn conversations pass through
     * so facts/projects/decisions that firm up over several messages can be extracted.
     */
    fun shouldRunNoteCurator(
        message: String,
        hasImageAttachment: Boolean = false,
        recentUserMessages: List<String> = emptyList()
    ): Boolean {
        val trimmed = message.trim()
        if (trimmed.isBlank()) return hasImageAttachment
        if (GREETING_ONLY_REGEX.matches(trimmed)) return false
        if (NOTE_COMMAND_REGEX.containsMatchIn(trimmed)) return false
        if (hasImageAttachment) return true

        // In an ongoing multi-turn chat, allow even short follow-ups (e.g. "Wood", "Going with oak")
        if (recentUserMessages.any { it.isNotBlank() && !GREETING_ONLY_REGEX.matches(it.trim()) }) {
            return true
        }

        val words = trimmed.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size < 3) return false

        // Single-turn standalone question with no personal/project/preference cue -> skip
        val hasQuestionMark = trimmed.endsWith("?")
        val startsLikeQuestion = QUESTION_START_REGEX.containsMatchIn(trimmed)
        if ((hasQuestionMark || startsLikeQuestion) && !trimmed.contains(". ") && !trimmed.contains("! ")) {
            if (!PERSONAL_OR_DURABLE_CUE_REGEX.containsMatchIn(trimmed)) {
                return false
            }
        }
        return true
    }

    private val LEADING_GREETING_REGEX = Regex(
        "^((?:hello|hi|hey(?:\\s+there)?|greetings|good\\s+(?:morning|afternoon|evening))(?:\\s+[A-Z][a-z]{1,20})?[!,.]+\\s+)",
        RegexOption.IGNORE_CASE
    )

    fun stripLeadingGreeting(reply: String, isOngoingConversation: Boolean): String {
        if (!isOngoingConversation) return reply
        val trimmed = reply.trimStart()
        val match = LEADING_GREETING_REGEX.find(trimmed) ?: return reply
        val remainder = trimmed.substring(match.range.last + 1).trimStart()
        return if (remainder.length >= 10) remainder else reply
    }

    fun findExistingNote(notes: List<KbEntryEntity>, title: String): KbEntryEntity? {
        val clean = title.trim()
        if (clean.isBlank()) return null
        return notes.firstOrNull { it.title.equals(clean, ignoreCase = true) }
    }

    private val USER_INFO_ALIASES = setOf(
        "user info", "user profile", "user background", "personal info", "about user", "about me", "background"
    )
    private val USER_PREFS_ALIASES = setOf(
        "user preferences", "preferences", "my preferences", "stated preferences"
    )

    private fun specificTitleStems(title: String): Set<String> {
        val tokens = tokenizeForRecall(title).map { stemWord(it) }.filter { it.length >= 2 }
        val specific = tokens.filter { it !in LOW_SPECIFICITY_WORDS }.toSet()
        return if (specific.isNotEmpty()) specific else tokens.toSet()
    }

    /**
     * Searches existing KB entries to find the best match for deduplication before saving,
     * checking exact title, singleton profile/preference notes, and fuzzy title-stem overlap.
     */
    fun findBestMatchingNote(
        notes: List<KbEntryEntity>,
        rawTitle: String,
        category: String = ""
    ): KbEntryEntity? {
        val cleanTitle = rawTitle.trim()
        if (cleanTitle.isBlank() || notes.isEmpty()) return null

        // 1. Exact case-insensitive title match
        findExistingNote(notes, cleanTitle)?.let { return it }

        val mappedCat = if (category.isNotBlank()) mapCategory(category) else ""
        val lowerTitle = cleanTitle.lowercase()

        // 2. Singleton User Info / User Preferences matching
        if (mappedCat.equals("User Info", ignoreCase = true) && lowerTitle in USER_INFO_ALIASES) {
            notes.firstOrNull {
                it.topic.equals("User Info", ignoreCase = true) && it.title.lowercase() in USER_INFO_ALIASES
            }?.let { return it }
        }
        if (mappedCat.equals("User Preferences", ignoreCase = true) && lowerTitle in USER_PREFS_ALIASES) {
            notes.firstOrNull {
                it.topic.equals("User Preferences", ignoreCase = true) && it.title.lowercase() in USER_PREFS_ALIASES
            }?.let { return it }
        }

        // 3. Fuzzy stem similarity across existing titles
        val targetStems = specificTitleStems(cleanTitle)
        if (targetStems.isEmpty()) return null

        var bestNote: KbEntryEntity? = null
        var bestScore = 0.0

        for (candidate in notes) {
            if (isNoteDone(candidate)) continue
            val sameCat = mappedCat.isBlank() || candidate.topic.equals(mappedCat, ignoreCase = true)
            val candStems = specificTitleStems(candidate.title)
            if (candStems.isEmpty()) continue

            val intersection = targetStems.intersect(candStems).size
            if (intersection == 0) continue
            val union = targetStems.union(candStems).size
            val jaccard = intersection.toDouble() / union.toDouble()

            val qualifies = if (sameCat) {
                (jaccard >= 0.5 && intersection >= 2) ||
                        (jaccard >= 0.5 && intersection == 1 && (candStems.size == 1 || targetStems.size == 1) && union <= 2)
            } else {
                jaccard >= 0.75 && intersection >= 2
            }

            if (qualifies) {
                val weighted = jaccard + (if (sameCat) 0.1 else 0.0)
                if (weighted > bestScore) {
                    bestScore = weighted
                    bestNote = candidate
                }
            }
        }
        return bestNote
    }

    /**
     * Retrieves top candidate existing notes (with content previews) to show the KB extractor
     * before saving, enabling update-in-place and duplicate/contradiction avoidance.
     */
    fun findCandidateNotes(
        notes: List<KbEntryEntity>,
        contextText: String,
        currentChatId: String = "",
        maxCandidates: Int = 6
    ): List<KbEntryEntity> {
        val valid = notes.filterNot { isNoteDone(it) }
        if (valid.isEmpty()) return emptyList()

        val picked = LinkedHashMap<String, KbEntryEntity>()

        // 1. Active project note tied to this chat
        if (currentChatId.isNotBlank()) {
            valid.firstOrNull {
                it.topic.equals("User Projects", ignoreCase = true) && it.data.contains(currentChatId)
            }?.let { picked[it.id] = it }
        }

        // 2. Canonical User Info & User Preferences notes (for profile & preference dedupe)
        valid.firstOrNull {
            it.topic.equals("User Info", ignoreCase = true) || it.title.equals("User Info", ignoreCase = true)
        }?.let { picked.putIfAbsent(it.id, it) }

        valid.firstOrNull {
            it.topic.equals("User Preferences", ignoreCase = true) || it.title.equals("User Preferences", ignoreCase = true)
        }?.let { picked.putIfAbsent(it.id, it) }

        // 3. Keyword-matched notes from recent conversation context
        val queryTokens = tokenizeForRecall(contextText)
        if (queryTokens.isNotEmpty()) {
            val matched = valid
                .filter { it.id !in picked }
                .map { it to scoreNote(it, queryTokens) }
                .filter { it.second >= 2 }
                .sortedByDescending { it.second }
                .map { it.first }
            for (note in matched) {
                if (picked.size >= maxCandidates) break
                picked[note.id] = note
            }
        }

        return picked.values.take(maxCandidates)
    }

    /**
     * Removes lines matching [replacesText] from [existingContent] (preserving Markdown headings)
     * when the user corrects a previously saved fact.
     */
    fun removeReplacedLines(existingContent: String, replacesText: String): String {
        val cleanNeedle = replacesText.trim()
            .removePrefix("- [ ] ").removePrefix("- [x] ").removePrefix("- ").removePrefix("* ")
            .trim()
        if (cleanNeedle.length < 3 || existingContent.isBlank()) return existingContent

        val needleLower = cleanNeedle.lowercase()
        val needleTokens = tokenizeForRecall(cleanNeedle).map { stemWord(it) }.filter { it.length >= 3 }.toSet()

        val filtered = existingContent.lines().filterNot { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isBlank() || trimmed.startsWith("#")) {
                false
            } else {
                val lineLower = trimmed.lowercase()
                if (lineLower.contains(needleLower)) {
                    true
                } else if (needleTokens.size >= 2) {
                    val (_, lineStems) = extractTokenAndStemSets(trimmed)
                    needleTokens.all { it in lineStems }
                } else {
                    false
                }
            }
        }
        return filtered.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()
    }

    fun isMarkdown(text: String): Boolean {
        val trimmed = text.trim()
        return trimmed.startsWith("#") || trimmed.contains("\n#") ||
                trimmed.lines().any { it.trimStart().startsWith("- ") || it.trimStart().startsWith("* ") }
    }

    fun mergeMarkdownContent(old: String, new: String, cap: Int = 4000): String {
        val cleanOld = old.trim()
        val cleanNew = new.trim()
        if (cleanOld.isBlank()) return cleanNew
        if (cleanNew.isBlank()) return cleanOld
        if (cleanOld.contains(cleanNew, ignoreCase = true)) return cleanOld

        // Filter out individual bullet lines in cleanNew that are already present in cleanOld
        val newLines = cleanNew.lines()
        val filteredNew = if (newLines.all { it.trimStart().startsWith("- ") || it.trimStart().startsWith("* ") || it.isBlank() }) {
            val uniqueBullets = newLines.filter { line ->
                val t = line.trim()
                t.isNotBlank() && !cleanOld.contains(t, ignoreCase = true)
            }
            if (uniqueBullets.isEmpty()) return cleanOld
            uniqueBullets.joinToString("\n")
        } else {
            cleanNew
        }

        val combined = if (filteredNew.startsWith("-") || filteredNew.startsWith("*")) {
            "$cleanOld\n$filteredNew"
        } else {
            "$cleanOld\n\n$filteredNew"
        }
        return if (combined.length > cap) combined.takeLast(cap).trim() else combined
    }

    /**
     * Converts raw note lines or Key: value lines into clean Markdown bullet points
     * for structured project/progress notes so updates accumulate rather than overwrite.
     */
    fun formatProjectFactsAsMarkdown(facts: String): String {
        val trimmed = facts.trim()
        if (trimmed.isBlank()) return ""
        if (isMarkdown(trimmed)) return trimmed

        return trimmed.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .map { line ->
                val cleaned = line.removePrefix("- ").removePrefix("* ").trim()
                when {
                    cleaned.startsWith("Notes:", ignoreCase = true) ->
                        "- ${cleaned.substringAfter(":").trim()}"
                    cleaned.startsWith("Note:", ignoreCase = true) ->
                        "- ${cleaned.substringAfter(":").trim()}"
                    cleaned.contains(":") && cleaned.substringBefore(":").length in 2..24 -> {
                        val k = cleaned.substringBefore(":").trim()
                        val v = cleaned.substringAfter(":").trim()
                        if (v.isNotBlank()) "- **$k**: $v" else "- $cleaned"
                    }
                    else -> "- $cleaned"
                }
            }
            .joinToString("\n")
    }

    private val GENERIC_PROJECT_TITLE_WORDS = setOf(
        "project", "projects", "build", "building", "job", "jobsite", "site",
        "work", "wall", "walls", "floor", "framing", "frame", "new", "my", "the"
    )

    private val PROJECT_INTENT_KEYWORDS = setOf(
        "sheathed", "sheathing", "basement", "decking", "subfloor", "framing", "frame",
        "framed", "joist", "joists", "stud", "studs", "rafter", "rafters", "foundation",
        "drywall", "siding", "roof", "roofing", "concrete", "footing", "footings",
        "insulation", "rough-in", "plumbing", "electrical", "remodel", "renovation",
        "jobsite", "job site", "project", "cabin", "addition", "deck", "shed", "garage",
        "exterior walls", "interior walls", "ledger", "truss", "trusses", "plywood", "osb"
    )

    fun hasProjectIntent(message: String, hasImageAttachment: Boolean = false): Boolean {
        val lower = message.trim().lowercase()
        if (lower.isBlank()) return false
        val matchesKeyword = PROJECT_INTENT_KEYWORDS.any { kw -> lower.contains(kw) }
        if (matchesKeyword) return true
        if (hasImageAttachment && lower.split(Regex("\\s+")).size >= 4) {
            return lower.contains("we ") || lower.contains("i ") || lower.contains("today") ||
                    lower.contains("tomorrow") || lower.contains("next") || lower.contains("working") ||
                    lower.contains("built") || lower.contains("installed") || lower.contains("put ") ||
                    lower.contains("threw ") || lower.contains("laid ")
        }
        return false
    }

    /**
     * Prevents the background scribe from hijacking an unrelated existing project note
     * (such as "Lean-to Roof") when the user is talking about a different project in a new chat.
     */
    fun canReuseExistingProjectNote(
        existingTitle: String,
        existingData: String,
        currentChatId: String,
        contextText: String
    ): Boolean {
        if (currentChatId.isNotBlank() && existingData.contains(currentChatId)) {
            return true
        }
        val lowerContext = contextText.lowercase()
        val cleanTitle = existingTitle.trim().lowercase()
        if (cleanTitle.isNotBlank() && lowerContext.contains(cleanTitle)) {
            return true
        }
        val titleWords = cleanTitle
            .split(Regex("[\\s\\-_/,()]+"))
            .map { it.trim() }
            .filter { it.length >= 3 && it !in STOP_WORDS && it !in GENERIC_PROJECT_TITLE_WORDS }

        if (titleWords.isEmpty()) return false
        return titleWords.any { w -> lowerContext.contains(w) }
    }

    fun mergeContent(old: String, new: String, cap: Int = 3000): String {
        if (isMarkdown(old) || isMarkdown(new)) {
            return mergeMarkdownContent(old, new, cap)
        }
        val oldMap = NoteFormat.parseContent(old)
        val newMap = NoteFormat.parseContent(new)
        if (oldMap.isEmpty() && newMap.isEmpty()) {
            return mergeMarkdownContent(old, new, cap)
        }
        val merged = LinkedHashMap<String, String>()
        for ((k, v) in oldMap) {
            merged[k] = v
        }
        for ((k, v) in newMap) {
            merged.remove(k)
            merged[k] = v
        }
        var rendered = NoteFormat.render(merged)
        if (rendered.length > cap) {
            val lines = rendered.lines().toMutableList()
            while (lines.size > 1 && lines.joinToString("\n").length > cap) {
                lines.removeAt(0)
            }
            rendered = lines.joinToString("\n")
            if (rendered.length > cap) {
                rendered = rendered.takeLast(cap).trim()
            }
        }
        return rendered
    }

    val RECALL_MIN_SCORE = 4

    val RECALL_STOP_WORDS: Set<String> = STOP_WORDS + setOf(
        "im", "ive", "id", "ill", "youre", "weve", "were", "theyre", "its", "thats", "whats",
        "dont", "doesnt", "didnt", "wont", "cant", "couldnt", "wouldnt", "shouldnt", "havent", "hasnt", "isnt", "arent",
        "going", "go", "goes", "went", "gone", "look", "looking", "looked", "looks",
        "later", "today", "tomorrow", "yesterday", "now", "then", "than", "soon", "already", "yet", "still",
        "start", "started", "starting", "know", "knows", "knew", "need", "needs", "needed",
        "want", "wants", "wanted", "make", "makes", "made", "making", "get", "gets", "got", "getting",
        "good", "well", "better", "best", "bad", "worse", "worst", "right", "wrong",
        "think", "thinking", "thought", "find", "finding", "found", "see", "seeing", "saw", "seen",
        "more", "most", "much", "many", "some", "any", "all", "both", "each", "few", "other", "another",
        "even", "just", "also", "only", "really", "very", "pretty", "quite", "too", "so", "up", "down", "out", "off",
        "about", "around", "before", "after", "over", "under", "into", "from", "through", "between", "within", "without",
        "there", "here", "these", "those", "such", "same", "different",
        "thing", "things", "stuff", "something", "anything", "everything", "nothing",
        "way", "ways", "kind", "sort", "type", "types", "part", "parts",
        "issue", "issues", "problem", "problems", "question", "questions", "answer", "answers",
        "operate", "operating", "smoothly", "correctly", "properly", "honest", "honestly",
        "help", "please", "thanks", "thank", "okay", "ok", "sure", "yes", "yeah", "no", "nope", "maybe", "probably",
        "year", "years", "old", "time", "times", "day", "days", "week", "weeks", "month", "months",
        "first", "last", "next", "back", "new", "one", "two", "three", "four", "five",
        "use", "used", "using", "try", "trying", "tried", "work", "works", "working", "worked",
        "say", "says", "said", "tell", "told", "ask", "asked", "let", "lets", "give", "gave", "take", "took", "put"
    )

    private val LOW_SPECIFICITY_WORDS = setOf(
        "house", "home", "room", "project", "projects", "build", "building", "job", "jobs",
        "system", "setup", "plan", "plans", "idea", "ideas", "list", "note", "notes",
        "update", "repair", "repairs", "fix", "fixing", "check", "checking"
    )

    fun stemWord(word: String): String {
        val w = word.lowercase().trim()
        if (w.length < 4) return w
        return when {
            w.endsWith("ies") && w.length >= 5 -> w.dropLast(3) + "y"
            w.endsWith("ing") && w.length >= 6 -> w.dropLast(3)
            w.endsWith("ed") && w.length >= 5 -> w.dropLast(2)
            w.endsWith("es") && w.length >= 5 && (w.endsWith("ches") || w.endsWith("shes") || w.endsWith("xes") || w.endsWith("sses") || w.endsWith("zes")) -> w.dropLast(2)
            w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us") && !w.endsWith("is") && w.length >= 4 -> w.dropLast(1)
            else -> w
        }
    }

    fun tokenizeForRecall(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        return text.lowercase()
            .replace("’", "'")
            .split(Regex("[^a-z0-9']+"))
            .map { it.trim('\'').replace("'s", "").replace("'", "") }
            .filter { token ->
                token.length >= 2 &&
                        token !in RECALL_STOP_WORDS &&
                        !(token.all { ch -> ch.isDigit() } && token.length <= 2)
            }
            .distinct()
    }

    private fun extractTokenAndStemSets(text: String): Pair<Set<String>, Set<String>> {
        val rawTokens = text.lowercase()
            .replace("’", "'")
            .split(Regex("[^a-z0-9']+"))
            .map { it.trim('\'').replace("'s", "").replace("'", "") }
            .filter { it.length >= 2 }
            .toSet()
        val stems = rawTokens.map { stemWord(it) }.filter { it.length >= 3 }.toSet()
        return rawTokens to stems
    }

    private fun tokenMatchesWholeWord(queryToken: String, targetTokens: Set<String>, targetStems: Set<String>): Boolean {
        if (queryToken in targetTokens) return true
        val qStem = stemWord(queryToken)
        return qStem.length >= 3 && (qStem in targetTokens || qStem in targetStems)
    }

    fun scoreNote(entry: KbEntryEntity, words: List<String>): Int {
        val queryWords = words
            .map { it.lowercase().replace("’", "'").trim('\'').replace("'s", "").replace("'", "") }
            .filter { it.length >= 2 && it !in RECALL_STOP_WORDS }
            .distinct()
        if (queryWords.isEmpty()) return 0

        val (titleTokens, titleStems) = extractTokenAndStemSets(entry.title)
        val (bodyTokens, bodyStems) = extractTokenAndStemSets(entry.content)
        val hasSpecificTitleWords = titleTokens.any { it !in RECALL_STOP_WORDS && it !in LOW_SPECIFICITY_WORDS }

        var score = 0
        for (w in queryWords) {
            val qStem = stemWord(w)
            val isLowSpec = w in LOW_SPECIFICITY_WORDS || qStem in LOW_SPECIFICITY_WORDS
            val inTitle = tokenMatchesWholeWord(w, titleTokens, titleStems)
            val inBody = tokenMatchesWholeWord(w, bodyTokens, bodyStems)
            when {
                inTitle -> {
                    score += if (isLowSpec && hasSpecificTitleWords) 2 else 4
                }
                inBody -> {
                    score += if (isLowSpec) 1 else 2
                }
            }
        }
        return score
    }

    fun isNoteDone(entry: KbEntryEntity): Boolean {
        return entry.content.contains(Regex("status:\\s*done", RegexOption.IGNORE_CASE))
    }

    fun shouldRunBackupScribe(message: String): Boolean {
        val words = message.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size < 4) return false
        val trimmed = message.trim()
        if (trimmed.endsWith("?") && !trimmed.contains(".") && !trimmed.contains("!") && !trimmed.contains("? ")) {
            return false
        }
        return true
    }

    fun buildInjectionBlock(
        notes: List<KbEntryEntity>,
        promptText: String,
        recentContextText: String = "",
        maxTotalChars: Int = 1000
    ): String {
        val validNotes = notes.filterNot { isNoteDone(it) }
        if (validNotes.isEmpty()) return ""

        val sections = mutableListOf<String>()

        // 1. User Info & User Preferences (always injected; prioritize exact/alias title over topic fallback)
        val userInfo = validNotes.firstOrNull { it.title.equals("User Info", ignoreCase = true) }
            ?: validNotes.firstOrNull { it.title.lowercase() in USER_INFO_ALIASES }
            ?: validNotes.firstOrNull { it.topic.equals("User Info", ignoreCase = true) }
        if (userInfo != null && userInfo.content.isNotBlank()) {
            val preview = userInfo.content.take(400).trim().replace("\n", " ")
            sections.add("User Profile (match expertise & role to this): $preview")
        }

        val userPrefs = validNotes.firstOrNull {
            it.id != userInfo?.id && it.title.equals("User Preferences", ignoreCase = true)
        } ?: validNotes.firstOrNull {
            it.id != userInfo?.id && it.title.lowercase() in USER_PREFS_ALIASES
        } ?: validNotes.firstOrNull {
            it.id != userInfo?.id && it.topic.equals("User Preferences", ignoreCase = true)
        }
        if (userPrefs != null && userPrefs.content.isNotBlank()) {
            val preview = userPrefs.content.take(200).trim().replace("\n", " ")
            sections.add("User Preferences: $preview")
        }

        // 2. Top 2-3 genuinely relevant notes (whole-word/stem scored >= RECALL_MIN_SCORE; NO unconditional titles index)
        val otherNotes = validNotes
            .filter { it.id != userInfo?.id && it.id != userPrefs?.id }
            .sortedByDescending { it.updatedAt }

        val combinedQuery = if (recentContextText.isNotBlank()) {
            "$promptText\n$recentContextText"
        } else {
            promptText
        }
        val queryTokens = tokenizeForRecall(combinedQuery)

        if (queryTokens.isNotEmpty() && otherNotes.isNotEmpty()) {
            val currentTokens = tokenizeForRecall(promptText)
            val scoredNotes = otherNotes
                .map { note ->
                    val fullScore = scoreNote(note, queryTokens)
                    val currentBonus = if (currentTokens.isNotEmpty() && scoreNote(note, currentTokens) >= 2) 1 else 0
                    note to (fullScore + if (fullScore >= RECALL_MIN_SCORE) currentBonus else 0)
                }
                .filter { it.second >= RECALL_MIN_SCORE }
                .sortedByDescending { it.second }
                .map { it.first }
                .take(3)

            if (scoredNotes.isNotEmpty()) {
                val scoredSb = StringBuilder()
                val relevantBudget = 500
                for (note in scoredNotes) {
                    val entryText = "- [${note.topic}] ${note.title}: ${note.content.replace("\n", " ").trim()}\n"
                    if (scoredSb.length + entryText.length <= relevantBudget) {
                        scoredSb.append(entryText)
                    } else {
                        val remaining = relevantBudget - scoredSb.length
                        if (remaining > 30) {
                            scoredSb.append(entryText.take(remaining).trimEnd()).append("...\n")
                        }
                        break
                    }
                }
                if (scoredSb.isNotEmpty()) {
                    sections.add("Relevant notes:\n${scoredSb.toString().trimEnd()}")
                }
            }
        }

        if (sections.isEmpty()) return ""

        val header = "[Background context from the user's saved notes — use quietly to tailor your answer and match their situation; do not mention saved notes unless directly relevant.]"
        val result = "$header\n${sections.joinToString("\n")}".trim()
        return if (result.length > maxTotalChars) result.take(maxTotalChars).trimEnd() else result
    }
}
