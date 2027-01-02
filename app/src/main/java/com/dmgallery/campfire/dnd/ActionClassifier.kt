package com.dmgallery.campfire

data class WorldNpcLocation(
    val id: String,
    val name: String,
    val role: String,
    val locationId: String
)

data class ClassifiedAction(
    val requiresRoll: Boolean,
    val skill: String?,
    val difficulty: Difficulty,
    val isAttackIntent: Boolean,
    val isMovementIntent: Boolean,
    val targetId: String?,
    val unresolvedMovementTarget: String? = null,
    val isMerchantSearch: Boolean = false
)

class ActionClassifier(
    private val modelProvider: (suspend (String) -> String)? = null
) {
    companion object {
        private val LEADING_SOCIAL_REGEX = Regex(
            "^\\s*(?:(?:i|we)(?:'m|'ll|'d|\\s+am|\\s+will|\\s+would|\\s+want\\s+to|\\s+try\\s+to)?\\s+)?(?:ask|tell|talk|speak|say|question|grill|interrogate|press|confront|accuse|convince|persuade|beg|order|command|remind|warn|thank|greet|chat)\\b",
            RegexOption.IGNORE_CASE
        )

        private val DIRECT_TRAVEL_VERB_REGEX = Regex(
            "^\\s*(?:(?:i|we)(?:'m|'ll|'d|\\s+am|\\s+will|\\s+would|\\s+want\\s+to|\\s+need\\s+to|\\s+decide\\s+to|\\s+am\\s+going\\s+to|\\s+going\\s+to)?\\s+)?(?:(?:turn\\s+and|stand\\s+up\\s+and|excuse\\s+myself\\s+and|leave\\s+[a-z][a-z\\s'-]{1,30}\\s+and)\\s+)?(?:leave|exit|depart|go\\s+to\\s+find|go\\s+find|go\\s+look\\s+for|go\\s+see|go\\s+back\\s+to|go\\s+toward|go\\s+towards|go\\s+to|go\\s+inside|go\\s+outside|go\\s+out|head\\s+back\\s+to|head\\s+over\\s+to|head\\s+toward|head\\s+towards|head\\s+to|head\\s+out|head\\s+for|walk\\s+over\\s+to|walk\\s+toward|walk\\s+towards|walk\\s+to|walk\\s+out|walk\\s+inside|walk\\s+outside|travel\\s+toward|travel\\s+towards|travel\\s+to|move\\s+toward|move\\s+towards|move\\s+to|return\\s+to|step\\s+out|step\\s+outside|step\\s+inside|enter)\\b",
            RegexOption.IGNORE_CASE
        )

        private val DIRECT_FIND_VERB_REGEX = Regex(
            "^\\s*(?:(?:i|we)(?:'m|'ll|'d|\\s+am|\\s+will|\\s+would|\\s+want\\s+to|\\s+need\\s+to|\\s+decide\\s+to|\\s+am\\s+going\\s+to|\\s+going\\s+to)?\\s+)?(?:find|seek\\s+out|track\\s+down|look\\s+for)\\b",
            RegexOption.IGNORE_CASE
        )

        private val GENERIC_EXIT_REGEX = Regex(
            "^\\s*(?:(?:i|we)(?:'m|'ll|'d|\\s+am|\\s+will|\\s+would|\\s+want\\s+to|\\s+need\\s+to|\\s+decide\\s+to|\\s+am\\s+going\\s+to|\\s+going\\s+to)?\\s+)?(?:leave|exit|depart|walk\\s+out|step\\s+out|head\\s+out|go\\s+out|go\\s+outside|step\\s+outside|walk\\s+outside)(?:\\s+(?:of\\s+)?(?:this\\s+|the\\s+)?(?:room|area|place|chamber|hall|office|cabin|deck|house|building|here|outside))?\\s*[.!]?\\s*$",
            RegexOption.IGNORE_CASE
        )

        private val EXTRACT_FIND_TARGET_REGEX = Regex(
            "\\b(?:go\\s+to\\s+find|go\\s+find|go\\s+look\\s+for|go\\s+see|find|seek\\s+out|track\\s+down|look\\s+for)\\s+(.+)$",
            RegexOption.IGNORE_CASE
        )

        private val EXTRACT_TRAVEL_TARGET_REGEX = Regex(
            "\\b(?:go\\s+back\\s+to|go\\s+towards?|go\\s+to|head\\s+back\\s+to|head\\s+over\\s+to|head\\s+towards?|head\\s+to|head\\s+for|walk\\s+over\\s+to|walk\\s+towards?|walk\\s+to|travel\\s+towards?|travel\\s+to|move\\s+towards?|move\\s+to|return\\s+to|enter)\\s+(.+)$",
            RegexOption.IGNORE_CASE
        )

        private val SEARCH_OR_VAGUE_TARGET_REGEX = Regex(
            "\\b(clue|clues|evidence|key|keys|master\\s+key|ledger|books|strongbox|button|handkerchief|note|letter|trap|traps|door|secret|hidden|tracks|footprint|footprints|way\\s+out|something|anything|nothing|people|other\\s+people|passengers|crew|suspects|everyone|someone|anyone|room|area|around|boat|ship|riverboat|town|keep|castle|opera|basement|desk|safe|body|firebox|pipes|trunk|board|drawer|washbasin|bar|table|stage|log|wheel|tube|clock|davits|coils|rail)\\b",
            RegexOption.IGNORE_CASE
        )

        private val NAME_STOPWORDS = setOf(
            "the", "and", "mr", "mrs", "ms", "dr", "sir", "lady", "lord",
            "captain", "purser", "chief", "inspector", "sheriff", "brother",
            "sister", "father", "master", "officer", "sergeant", "lieutenant"
        )
        private val ROLE_STOPWORDS = setOf("ally", "local", "quiet", "shy", "secretly", "riverboat", "young", "sharp", "eyed", "ship", "ships", "passenger", "saloon", "main")
    }

    private fun isLeadingSocialOrQuestion(cleanInput: String, lowerInput: String): Boolean {
        if (cleanInput.startsWith("\"") || cleanInput.startsWith("'") || cleanInput.endsWith("?")) return true
        return LEADING_SOCIAL_REGEX.containsMatchIn(lowerInput)
    }

    private fun matchWorldNpc(lowerInput: String, candidates: List<WorldNpcLocation>): WorldNpcLocation? {
        val normInput = com.dmgallery.campfire.dnd.NpcNameMatcher.normalize(lowerInput)
        // 1. Match full name or significant name tokens (word-boundary, diacritic-folded)
        candidates.firstOrNull { npc ->
            val full = com.dmgallery.campfire.dnd.NpcNameMatcher.normalize(npc.name)
            if (full.isNotBlank() && normInput.contains(full)) return@firstOrNull true
            val parts = com.dmgallery.campfire.dnd.NpcNameMatcher.tokens(npc.name).filter { it !in NAME_STOPWORDS }
            parts.any { part -> Regex("\\b${Regex.escape(part)}\\b").containsMatchIn(normInput) }
        }?.let { return it }

        // 2. Match distinctive role tokens (e.g. "purser", "engineer", "gambler", "singer", "widow", "deckhand")
        return candidates.firstOrNull { npc ->
            val roleTokens = npc.role.lowercase()
                .split(Regex("[^a-z]+"))
                .filter { it.length >= 4 && it !in ROLE_STOPWORDS }
            roleTokens.any { tok -> Regex("\\b${Regex.escape(tok)}\\b").containsMatchIn(lowerInput) }
        }
    }

    private fun extractUnresolvedTarget(cleanInput: String): String? {
        val raw = EXTRACT_FIND_TARGET_REGEX.find(cleanInput)?.groupValues?.getOrNull(1)
            ?: EXTRACT_TRAVEL_TARGET_REGEX.find(cleanInput)?.groupValues?.getOrNull(1)
            ?: return null
        val cleaned = raw.trim()
            .trimEnd('.', '!', '?', ',')
            .replace(Regex("^(?:the|a|an)\\s+", RegexOption.IGNORE_CASE), "")
            .trim()
        return cleaned.takeIf { it.length >= 2 }
    }

    suspend fun classify(
        playerInput: String,
        currentLocationExits: List<Pair<String, String>>,
        presentNpcs: List<Pair<String, String>>,
        pois: List<String>,
        allWorldNpcs: List<WorldNpcLocation> = emptyList(),
        allLocations: List<Pair<String, String>> = emptyList(),
        currentLocationId: String? = null,
        suppressAccuseRoll: Boolean = false
    ): ClassifiedAction {
        val cleanInput = playerInput.trim()
        if (cleanInput.isBlank()) {
            return ClassifiedAction(
                requiresRoll = false,
                skill = null,
                difficulty = Difficulty.EASY,
                isAttackIntent = false,
                isMovementIntent = false,
                targetId = null
            )
        }

        // 1. Attack detection (TurnEngine skips skill check for isAttackIntent so combat engine owns attack rolls)
        val isAttack = AttackDetector.isAttackIntent(cleanInput)
        if (isAttack) {
            val npcName = AttackDetector.findTargetNpcName(cleanInput, presentNpcs.map { it.second }.joinToString(", "), presentNpcs.map { it.second })
            val matchedNpc = presentNpcs.firstOrNull { (_, name) ->
                (npcName != null && name.equals(npcName, ignoreCase = true)) ||
                    com.dmgallery.campfire.dnd.NpcNameMatcher.matchesText(name, cleanInput)
            }
            return ClassifiedAction(
                requiresRoll = true,
                skill = "Athletics",
                difficulty = Difficulty.MEDIUM,
                isAttackIntent = true,
                isMovementIntent = false,
                targetId = matchedNpc?.first
            )
        }

        // 2. Movement detection (prioritized BEFORE social/conversation, guarded against leading social requests)
        val lowerInput = cleanInput.lowercase()
        val inputWords = lowerInput.split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
        val isSocialOrQuestion = isLeadingSocialOrQuestion(cleanInput, lowerInput)

        if (!isSocialOrQuestion) {
            val hasDirectTravelVerb = DIRECT_TRAVEL_VERB_REGEX.containsMatchIn(lowerInput)
            val hasDirectFindVerb = DIRECT_FIND_VERB_REGEX.containsMatchIn(lowerInput)
            val hasMoveVerb = hasDirectTravelVerb ||
                lowerInput.contains("go to ") || lowerInput.contains("head to ") ||
                lowerInput.contains("travel to ") || lowerInput.contains("walk to ") ||
                lowerInput.contains("enter ") || lowerInput.contains("go inside") ||
                lowerInput.contains("step inside") || lowerInput.contains("walk inside")

            fun isWithinEditDistanceOne(a: String, b: String): Boolean {
                if (a == b) return true
                if (kotlin.math.abs(a.length - b.length) > 1) return false
                var i = 0
                var j = 0
                var edits = 0
                while (i < a.length && j < b.length) {
                    if (a[i] == b[j]) {
                        i++; j++
                    } else {
                        edits++
                        if (edits > 1) return false
                        if (a.length > b.length) i++
                        else if (b.length > a.length) j++
                        else { i++; j++ }
                    }
                }
                if (i < a.length || j < b.length) edits++
                return edits <= 1
            }

            val genericPlaceSuffixes = setOf("office", "room", "deck", "hall", "cabin", "corridor", "door", "gate", "house", "level", "chamber", "area", "floor", "wing")

            fun findExactLocationMatch(candidates: List<Pair<String, String>>): Pair<String, String>? {
                return candidates.firstOrNull { exit ->
                    lowerInput.contains(exit.second.lowercase())
                }
            }

            fun findDistinctiveLocationMatch(candidates: List<Pair<String, String>>): Pair<String, String>? {
                if (!hasMoveVerb) return null
                // Match on distinctive (non-generic) tokens first, e.g. "vault" in "Vault Office"
                candidates.firstOrNull { exit ->
                    val exitWords = exit.second.lowercase()
                        .split(Regex("[^a-z0-9]+"))
                        .filter { it.length >= 4 && it !in genericPlaceSuffixes }
                    exitWords.isNotEmpty() && exitWords.any { ew ->
                        inputWords.any { w -> w == ew || (w.length >= 4 && isWithinEditDistanceOne(w, ew)) }
                    }
                }?.let { return it }
                // Fallback to non-generic last word
                return candidates.firstOrNull { exit ->
                    val exitWords = exit.second.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }
                    val lastWord = exitWords.lastOrNull().orEmpty()
                    lastWord.length >= 3 && lastWord !in genericPlaceSuffixes && inputWords.any { w ->
                        w == lastWord || (w.length >= 3 && isWithinEditDistanceOne(w, lastWord))
                    }
                }
            }

            // 2a. Explicit exit / known location match: ALWAYS check exact match across exits + allLocations BEFORE fuzzy/token fallback
            val exitMatch = findExactLocationMatch(currentLocationExits)
                ?: (if (hasMoveVerb && allLocations.isNotEmpty()) findExactLocationMatch(allLocations) else null)
                ?: findDistinctiveLocationMatch(currentLocationExits)
                ?: (if (hasMoveVerb && allLocations.isNotEmpty()) findDistinctiveLocationMatch(allLocations) else null)
                ?: if (lowerInput == "go inside" || lowerInput == "step inside" || lowerInput == "enter" || lowerInput == "walk inside") {
                    val indoorKeywords = listOf("inn", "tavern", "smithy", "shop", "hall", "house", "farmhouse", "hideout", "temple", "keep", "tower")
                    currentLocationExits.firstOrNull { exit ->
                        val el = exit.second.lowercase()
                        indoorKeywords.any { el.contains(it) }
                    }
                } else null
            if (exitMatch != null) {
                return ClassifiedAction(
                    requiresRoll = false,
                    skill = null,
                    difficulty = Difficulty.EASY,
                    isAttackIntent = false,
                    isMovementIntent = true,
                    targetId = exitMatch.first
                )
            }

            // 2b. NPC lookup for "find [NPC]", "go find [NPC]", "i leave to go to find [NPC]", "head to [NPC]"
            if ((hasDirectTravelVerb || hasDirectFindVerb) && allWorldNpcs.isNotEmpty()) {
                val presentNpcIds = presentNpcs.map { it.first }.toSet()
                val awayNpcs = allWorldNpcs.filter { npc ->
                    npc.locationId.isNotBlank() &&
                        npc.id !in presentNpcIds &&
                        (currentLocationId == null || npc.locationId != currentLocationId)
                }
                val matchedAwayNpc = matchWorldNpc(lowerInput, awayNpcs)
                if (matchedAwayNpc != null) {
                    return ClassifiedAction(
                        requiresRoll = false,
                        skill = null,
                        difficulty = Difficulty.EASY,
                        isAttackIntent = false,
                        isMovementIntent = true,
                        targetId = matchedAwayNpc.locationId
                    )
                }
            }

            // 2c. Generic exit/leave the room ("i leave", "i leave the room", "exit", "step outside")
            if (GENERIC_EXIT_REGEX.matches(cleanInput)) {
                val adjacentExit = currentLocationExits.firstOrNull()
                return ClassifiedAction(
                    requiresRoll = false,
                    skill = null,
                    difficulty = Difficulty.EASY,
                    isAttackIntent = false,
                    isMovementIntent = true,
                    targetId = adjacentExit?.first,
                    unresolvedMovementTarget = if (adjacentExit == null) "" else null
                )
            }

            // 2c-bis. Merchant / shop discovery ("look for a merchant", "find a shop") must never become an unresolved movement refusal
            if (com.dmgallery.campfire.dnd.InputRouteClassifier.isMerchantSearchCommand(cleanInput)) {
                return ClassifiedAction(
                    requiresRoll = false,
                    skill = null,
                    difficulty = Difficulty.EASY,
                    isAttackIntent = false,
                    isMovementIntent = false,
                    targetId = null,
                    unresolvedMovementTarget = null,
                    isMerchantSearch = true
                )
            }

            // 2d. Unresolved movement/find target (e.g. "go find captain flint" when no matching NPC/location exists)
            if (hasDirectTravelVerb || hasDirectFindVerb) {
                val targetPhrase = extractUnresolvedTarget(cleanInput)
                val matchesPresentNpc = targetPhrase != null && run {
                    val tLower = targetPhrase.lowercase()
                    val targetNonTitleWords = tLower.split(Regex("[^a-z0-9]+"))
                        .filter { it.length >= 3 && it !in NAME_STOPWORDS }
                    presentNpcs.any { (_, name) ->
                        val nameLower = name.lowercase()
                        if (targetNonTitleWords.isNotEmpty()) {
                            val npcNonTitleWords = nameLower.split(Regex("[^a-z0-9]+"))
                                .filter { it.length >= 3 && it !in NAME_STOPWORDS }
                            targetNonTitleWords.any { tw -> npcNonTitleWords.any { nw -> nw == tw } }
                        } else {
                            nameLower.split(Regex("[^a-z0-9]+"))
                                .filter { it.length >= 3 }
                                .any { part -> Regex("\\b${Regex.escape(part)}\\b").containsMatchIn(tLower) }
                        }
                    }
                }
                val matchesPoi = targetPhrase != null && pois.any { poi ->
                    val tLower = targetPhrase.lowercase()
                    poi.lowercase().split(Regex("[^a-z0-9]+")).any { w -> w.length >= 4 && tLower.contains(w) }
                }
                val isSearchOrVague = targetPhrase != null && SEARCH_OR_VAGUE_TARGET_REGEX.containsMatchIn(targetPhrase.lowercase())

                if (targetPhrase != null && !matchesPresentNpc && !matchesPoi && !isSearchOrVague) {
                    return ClassifiedAction(
                        requiresRoll = false,
                        skill = null,
                        difficulty = Difficulty.EASY,
                        isAttackIntent = false,
                        isMovementIntent = true,
                        targetId = null,
                        unresolvedMovementTarget = targetPhrase
                    )
                }
            }
        }

        // 3. Skill resolution
        val resolvedSkill = SkillResolver.resolve(cleanInput)
        if (resolvedSkill != null) {
            val diff = when {
                lowerInput.contains("hard") || lowerInput.contains("carefully") -> Difficulty.HARD
                lowerInput.contains("quick") || lowerInput.contains("simple") -> Difficulty.EASY
                else -> Difficulty.MEDIUM
            }
            return ClassifiedAction(
                requiresRoll = true,
                skill = resolvedSkill,
                difficulty = diff,
                isAttackIntent = false,
                isMovementIntent = false,
                targetId = null
            )
        }

        // 4. Safe action / social interaction (talking, asking, grilling, confronting)
        val isSocial = lowerInput.contains("talk") || lowerInput.contains("ask") ||
            lowerInput.contains("speak") || lowerInput.contains("say") ||
            lowerInput.contains("grill") || lowerInput.contains("question") ||
            lowerInput.contains("interrogate") || lowerInput.contains("press") ||
            lowerInput.contains("confront") || lowerInput.contains("accuse") ||
            lowerInput.contains("chat")
        if (isSocial) {
            val npcMatch = presentNpcs.firstOrNull { (_, fullName) ->
                val fullLower = fullName.lowercase()
                lowerInput.contains(fullLower) ||
                    fullLower.split(" ").any { part -> part.length >= 3 && lowerInput.contains(part) }
            }
            val accuseTriggersRoll = !suppressAccuseRoll && lowerInput.contains("accuse")
            val needsSocialRoll = lowerInput.contains("grill") || lowerInput.contains("interrogate") ||
                lowerInput.contains("press") || lowerInput.contains("confront") ||
                accuseTriggersRoll || lowerInput.contains("convince")
            val socialSkill = if (lowerInput.contains("grill") || accuseTriggersRoll || lowerInput.contains("confront")) {
                "Intimidation"
            } else {
                "Persuasion"
            }
            return ClassifiedAction(
                requiresRoll = needsSocialRoll,
                skill = socialSkill,
                difficulty = if (needsSocialRoll) Difficulty.MEDIUM else Difficulty.EASY,
                isAttackIntent = false,
                isMovementIntent = false,
                targetId = npcMatch?.first
            )
        }

        // 5. Tiny model provider fallback if available
        if (modelProvider != null) {
            try {
                val prompt = "Classify this D&D player action into [ROLL: Skill, Difficulty] or [SAFE]: \"$cleanInput\""
                val response = modelProvider.invoke(prompt)
                if (response.contains("[ROLL:", ignoreCase = true)) {
                    val skillPart = response.substringAfter("[ROLL:").substringBefore("]").trim()
                    val parts = skillPart.split(",")
                    val sk = parts.getOrNull(0)?.trim() ?: "Perception"
                    val diffStr = parts.getOrNull(1)?.trim() ?: "Medium"
                    val diff = Difficulty.parse(diffStr)
                    return ClassifiedAction(
                        requiresRoll = true,
                        skill = SkillResolver.resolve(sk) ?: "Perception",
                        difficulty = diff,
                        isAttackIntent = false,
                        isMovementIntent = false,
                        targetId = null
                    )
                }
            } catch (t: Throwable) {
                // Fallback on exception
            }
        }

        return ClassifiedAction(
            requiresRoll = false,
            skill = null,
            difficulty = Difficulty.MEDIUM,
            isAttackIntent = false,
            isMovementIntent = false,
            targetId = null
        )
    }
}
