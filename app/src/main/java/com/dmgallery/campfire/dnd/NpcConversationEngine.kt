package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject

object TopicSemanticMatcher {
    private val SYNONYM_CLUSTERS: List<Set<String>> = listOf(
        setOf("murder", "murdered", "murderer", "kill", "killed", "killer", "dead", "death", "body", "victim", "crime", "culprit", "suspect", "slain", "homicide"),
        setOf("key", "keys", "lock", "locked", "bolt", "bolted", "door", "master", "latch", "keyhole", "entry"),
        setOf("book", "books", "ledger", "account", "accounts", "audit", "auditor", "money", "debt", "owe", "owed", "skim", "skimmed", "steal", "stole", "stolen", "theft", "strongbox", "baggage", "funds", "manifest", "ticket", "embezzle", "cheat"),
        setOf("alibi", "whereabouts", "midnight"),
        setOf("strange", "unusual", "odd", "suspicious"),
        setOf("stairs", "promenade", "smoke", "smoking"),
        setOf("fire", "firebox", "ash", "ashes", "boiler", "burn", "burned", "burnt", "scorch", "scorched", "handkerchief", "cloth", "rag", "pry", "bar", "crowbar", "iron", "soot"),
        setOf("note", "letter", "paper", "dismiss", "dismissed", "dismissal", "fired", "threat", "argument", "arguing", "motive", "enemy", "enemies", "trouble", "husband", "wife", "marriage", "married", "secret", "proof"),
        setOf("button", "cuff", "waistcoat", "vest", "gold", "brass", "coat", "torn", "fabric", "sleeve", "cloth")
    )

    private fun stem(word: String): String {
        val w = word.lowercase().trim()
        if (w.length <= 4) return w
        return when {
            w.endsWith("ing") && w.length >= 6 -> w.dropLast(3)
            w.endsWith("ed") && w.length >= 5 -> w.dropLast(2)
            w.endsWith("es") && w.length >= 5 -> w.dropLast(2)
            w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
            else -> w
        }
    }

    private fun tokenize(text: String): Set<String> =
        Regex("[a-z0-9]+").findAll(text.lowercase()).map { it.value }.toSet()

    fun matchesTopic(playerMessage: String, topicKeywords: List<String>): Boolean {
        if (topicKeywords.isEmpty()) return true
        val lower = playerMessage.lowercase()
        // 1. Direct substring match
        if (topicKeywords.any { kw -> kw.isNotBlank() && lower.contains(kw.lowercase()) }) return true

        val msgTokens = tokenize(lower)
        if (msgTokens.isEmpty()) return false
        val msgStems = msgTokens.map { stem(it) }.toSet()

        val kwTokens = topicKeywords.flatMap { tokenize(it) }.toSet()
        val kwStems = kwTokens.map { stem(it) }.toSet()

        // 2. Normalized stem overlap
        if (msgStems.any { it.length >= 3 && it in kwStems }) return true

        // 3. Semantic synonym cluster overlap
        val msgClusters = SYNONYM_CLUSTERS.indices.filter { idx ->
            val cluster = SYNONYM_CLUSTERS[idx]
            msgTokens.any { it in cluster } || msgStems.any { it in cluster }
        }.toSet()
        if (msgClusters.isEmpty()) return false

        val kwClusters = SYNONYM_CLUSTERS.indices.filter { idx ->
            val cluster = SYNONYM_CLUSTERS[idx]
            kwTokens.any { it in cluster } || kwStems.any { it in cluster }
        }.toSet()

        return msgClusters.any { it in kwClusters }
    }

    private val CLUSTER_LABELS: List<String> = listOf(
        "murder", "key", "accounts", "alibi", "suspicious", "deck", "fire", "note", "button"
    )

    private val TOPIC_STOPWORDS = setOf(
        "this", "that", "these", "those", "with", "from", "into", "about", "what", "where", "when",
        "which", "their", "there", "they", "them", "have", "been", "were", "your", "just", "some",
        "very", "much", "more", "most", "only", "also", "then", "than", "here", "does", "didn",
        "dont", "cant", "wont", "could", "would", "should", "please", "thanks", "thank", "sorry",
        "talk", "speak", "tell", "give", "need", "want", "show", "flash", "mind", "first", "sure",
        "okay", "yeah", "well", "good", "evening", "morning", "night", "today", "tonight", "hello",
        "again", "still", "really", "actually", "maybe", "going", "doing", "know", "said", "says",
        "badge", "inspector", "federal", "warrant", "authority"
    )

    private val CASUAL_GREETING_REGEX = Regex(
        "^(?:(?:i\\s+(?:talk|speak)\\s+(?:to|with)\\s+[a-z\\s.'-]+[:.,]?\\s*)?[\"']?)?" +
            "(?:(?:hi|hey|hello|greetings|good\\s+(?:morning|afternoon|evening|night))(?:[,\\s]+(?!(?:what|who|where|when|why|how|tell|help|about|did|do|can|could|would|is|are|was|were|any|anything|something|nothing)\\b)[a-z.'-]{2,18})?|" +
            "how\\s+(?:are\\s+you|have\\s+you\\s+been|has\\s+your\\s+(?:evening|night|day)\\s+been|is\\s+it\\s+going|goes\\s+it)|" +
            "hey\\s+bud[,!]?\\s*how\\s+have\\s+you\\s+been(?:\\s+tonight)?|" +
            "nice\\s+(?:evening|night|weather))[?!.,\"'\\s]*$",
        RegexOption.IGNORE_CASE
    )

    private val ON_TOPIC_REGEX = Regex(
        "\\b(who|what\\s+happened|where\\s+(?:is|was|were)|why\\s+did|clue|suspect|murder|kill|killer|dead|death|" +
            "key|lock|office|purser|boiler|saloon|cabin|ship|boat|happened|help\\s+me|lead|alibi|saw|heard|" +
            "motive|proof|evidence|truth|secret|money|books|ledger|note|letter|button|ash|firebox|strongbox|" +
            "code|pass|sigil|vault|stolen|missing|crime|culprit|weapon)\\b",
        RegexOption.IGNORE_CASE
    )

    private val CASUAL_OPEN_QUESTION_REGEX = Regex(
        "^(?:did\\s+you\\s+(?:see|hear|notice)\\s+anything(?:\\s+(?:tonight|last\\s+night|here|around))?|" +
            "see\\s+anything|hear\\s+anything|notice\\s+anything|anything\\s+(?:else|new)|" +
            "what\\s+do\\s+you\\s+know|got\\s+anything\\s+for\\s+me)[?!.,\"'\\s]*$",
        RegexOption.IGNORE_CASE
    )

    fun isCasualOpenQuestion(playerMessage: String): Boolean =
        CASUAL_OPEN_QUESTION_REGEX.matches(playerMessage.trim())

    fun isCasualGreeting(playerMessage: String): Boolean =
        CASUAL_GREETING_REGEX.matches(playerMessage.trim())

    fun isOnTopicQuery(playerMessage: String): Boolean {
        val trimmed = playerMessage.trim()
        if (trimmed.isBlank()) return false
        if (isCasualGreeting(trimmed)) return false
        return ON_TOPIC_REGEX.containsMatchIn(trimmed)
    }

    /**
     * Theme-agnostic canonical topic extractor: returns a semantic cluster label if matched,
     * otherwise the primary content word stem (>= 4 chars, excluding stopwords) so repeated-topic
     * escalation works for ANY topic in ANY genre or campaign.
     */
    fun extractCanonicalTopic(playerMessage: String): String? {
        val trimmed = playerMessage.trim()
        if (trimmed.isBlank() || isCasualGreeting(trimmed)) return null
        val lower = trimmed.lowercase()
        val tokens = Regex("[a-z0-9]+").findAll(lower).map { it.value }.toList()
        if (tokens.isEmpty()) return null
        val stems = tokens.map { stem(it) }

        for (idx in SYNONYM_CLUSTERS.indices) {
            val cluster = SYNONYM_CLUSTERS[idx]
            if (tokens.any { it in cluster } || stems.any { it in cluster }) {
                return CLUSTER_LABELS.getOrNull(idx) ?: cluster.first()
            }
        }
        return tokens.firstOrNull { it.length >= 4 && it !in TOPIC_STOPWORDS }?.let { stem(it) }
    }

    fun tokenJaccard(a: String, b: String): Double {
        val ta = tokenize(a)
        val tb = tokenize(b)
        if (ta.isEmpty() || tb.isEmpty()) return 0.0
        val inter = ta.intersect(tb).size.toDouble()
        val union = ta.union(tb).size.toDouble()
        return if (union == 0.0) 0.0 else inter / union
    }
}

data class RollGateSpec(
    val skill: String,
    val dc: Int
) {
    fun toJson(): JSONObject = JSONObject().put("skill", skill).put("dc", dc)

    companion object {
        fun fromJson(o: JSONObject?): RollGateSpec? {
            if (o == null) return null
            val skill = o.optString("skill").trim()
            val dc = o.optInt("dc", 0)
            return if (skill.isNotBlank() && dc > 0) RollGateSpec(skill, dc) else null
        }
    }
}

data class NpcFactRollRequest(
    val npcId: String,
    val npcName: String,
    val factId: String,
    val skill: String,
    val dc: Int,
    val originalPlayerInput: String,
    val reason: String
)

data class NpcFactRollResolution(
    val factId: String,
    val skill: String,
    val dc: Int,
    val total: Int,
    val success: Boolean
)

data class FactRevealCondition(
    val minAttitude: Int? = null,
    val requiredClueIds: List<String> = emptyList(),
    val topicKeywords: List<String> = emptyList(),
    val rollGate: RollGateSpec? = null
) {
    fun isMet(
        attitude: Int,
        foundClueIds: Set<String>,
        playerMessage: String,
        factId: String = "",
        passedRollFactIds: Set<String> = emptySet(),
        failedRollFactIds: Set<String> = emptySet()
    ): Boolean {
        if (minAttitude != null && attitude < minAttitude) return false
        if (requiredClueIds.isNotEmpty() && !requiredClueIds.all { it in foundClueIds }) return false
        if (topicKeywords.isNotEmpty()) {
            if (!TopicSemanticMatcher.matchesTopic(playerMessage, topicKeywords)) return false
        }
        if (rollGate != null) {
            if (factId.isBlank() || factId in failedRollFactIds || factId !in passedRollFactIds) return false
        }
        return true
    }

    fun isReadyForRollGate(
        attitude: Int,
        foundClueIds: Set<String>,
        playerMessage: String,
        factId: String,
        passedRollFactIds: Set<String>,
        failedRollFactIds: Set<String>
    ): Boolean {
        if (rollGate == null || factId.isBlank()) return false
        if (factId in passedRollFactIds || factId in failedRollFactIds) return false
        if (minAttitude != null && attitude < minAttitude) return false
        if (requiredClueIds.isNotEmpty() && !requiredClueIds.all { it in foundClueIds }) return false
        if (topicKeywords.isNotEmpty() && !TopicSemanticMatcher.matchesTopic(playerMessage, topicKeywords)) return false
        return true
    }

    fun isEligibleWithoutTopic(attitude: Int, foundClueIds: Set<String>): Boolean {
        if (rollGate != null) return false
        if (minAttitude != null && attitude < minAttitude) return false
        if (requiredClueIds.isNotEmpty() && !requiredClueIds.all { it in foundClueIds }) return false
        return true
    }

    fun toJson(): JSONObject = JSONObject().apply {
        if (minAttitude != null) put("minAttitude", minAttitude)
        if (requiredClueIds.isNotEmpty()) put("requiredClueIds", JSONArray(requiredClueIds))
        if (topicKeywords.isNotEmpty()) put("topicKeywords", JSONArray(topicKeywords))
        if (rollGate != null) put("rollGate", rollGate.toJson())
    }

    companion object {
        fun fromJson(o: JSONObject?): FactRevealCondition? {
            if (o == null) return null
            val minAtt = if (o.has("minAttitude") && !o.isNull("minAttitude")) o.optInt("minAttitude") else null
            val reqArr = o.optJSONArray("requiredClueIds")
            val reqClues = if (reqArr != null) {
                (0 until reqArr.length()).mapNotNull { reqArr.optString(it).takeIf { s -> s.isNotBlank() } }
            } else emptyList()
            val kwArr = o.optJSONArray("topicKeywords")
            val kws = if (kwArr != null) {
                (0 until kwArr.length()).mapNotNull { kwArr.optString(it).takeIf { s -> s.isNotBlank() } }
            } else emptyList()
            val rg = RollGateSpec.fromJson(o.optJSONObject("rollGate"))
            if (minAtt == null && reqClues.isEmpty() && kws.isEmpty() && rg == null) return null
            return FactRevealCondition(minAttitude = minAtt, requiredClueIds = reqClues, topicKeywords = kws, rollGate = rg)
        }
    }
}

data class NpcFact(
    val id: String,
    val text: String,
    val revealCondition: FactRevealCondition? = null,
    val unlocksClueId: String? = null,
    val handsOverItem: String? = null,
    val handsOverItems: List<String> = emptyList(),
    val questNextStep: String? = null,
    val journalNote: String? = null,
    val journalTargetNpcId: String? = null,
    val tradeItem: String? = null
) {
    fun allItemsToHandOver(): List<String> =
        (listOfNotNull(handsOverItem?.takeIf { it.isNotBlank() }) + handsOverItems.filter { it.isNotBlank() }).distinct()

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("text", text)
        if (revealCondition != null) put("revealCondition", revealCondition.toJson())
        if (!unlocksClueId.isNullOrBlank()) put("unlocksClueId", unlocksClueId)
        if (!handsOverItem.isNullOrBlank()) put("handsOverItem", handsOverItem)
        if (handsOverItems.isNotEmpty()) put("handsOverItems", JSONArray(handsOverItems))
        if (!questNextStep.isNullOrBlank()) put("questNextStep", questNextStep)
        if (!journalNote.isNullOrBlank()) put("journalNote", journalNote)
        if (!journalTargetNpcId.isNullOrBlank()) put("journalTargetNpcId", journalTargetNpcId)
        if (!tradeItem.isNullOrBlank()) put("tradeItem", tradeItem)
    }

    companion object {
        fun fromJson(o: JSONObject?): NpcFact? {
            if (o == null) return null
            val id = o.optString("id").trim()
            val text = o.optString("text").trim()
            if (id.isBlank() || text.isBlank()) return null
            val itemsArr = o.optJSONArray("handsOverItems")
            val extraItems = if (itemsArr != null) {
                (0 until itemsArr.length()).mapNotNull { itemsArr.optString(it).trim().takeIf { s -> s.isNotBlank() } }
            } else emptyList()
            return NpcFact(
                id = id,
                text = text,
                revealCondition = FactRevealCondition.fromJson(o.optJSONObject("revealCondition")),
                unlocksClueId = o.optString("unlocksClueId").trim().takeIf { it.isNotBlank() },
                handsOverItem = o.optString("handsOverItem").trim().takeIf { it.isNotBlank() },
                handsOverItems = extraItems,
                questNextStep = o.optString("questNextStep").trim().takeIf { it.isNotBlank() },
                journalNote = o.optString("journalNote").trim().takeIf { it.isNotBlank() },
                journalTargetNpcId = o.optString("journalTargetNpcId").trim().takeIf { it.isNotBlank() },
                tradeItem = o.optString("tradeItem").trim().takeIf { it.isNotBlank() }
            )
        }
    }
}

data class NpcReactionRule(
    val id: String,
    val triggerKeywords: List<String>,
    val attitudeDelta: Int = 0,
    val newMood: String = "",
    val reactionDirective: String,
    val stateFactAfter: String = ""
) {
    fun matches(playerMessage: String): Boolean {
        if (triggerKeywords.isEmpty()) return false
        val lower = playerMessage.lowercase()
        return triggerKeywords.any { kw -> kw.isNotBlank() && lower.contains(kw.lowercase()) }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("triggerKeywords", JSONArray(triggerKeywords))
        put("attitudeDelta", attitudeDelta)
        put("newMood", newMood)
        put("reactionDirective", reactionDirective)
        put("stateFactAfter", stateFactAfter)
    }

    companion object {
        fun fromJson(o: JSONObject?): NpcReactionRule? {
            if (o == null) return null
            val id = o.optString("id").trim()
            val dir = o.optString("reactionDirective").trim()
            if (id.isBlank() || dir.isBlank()) return null
            val kwArr = o.optJSONArray("triggerKeywords") ?: JSONArray()
            val kws = (0 until kwArr.length()).mapNotNull { kwArr.optString(it).takeIf { s -> s.isNotBlank() } }
            return NpcReactionRule(
                id = id,
                triggerKeywords = kws,
                attitudeDelta = o.optInt("attitudeDelta", 0),
                newMood = o.optString("newMood").trim(),
                reactionDirective = dir,
                stateFactAfter = o.optString("stateFactAfter").trim()
            )
        }
    }
}

enum class DisclosureBehavior {
    NONE,
    TAMPER_ROUTE,
    GOSSIP_CREW;

    companion object {
        fun parse(raw: String?): DisclosureBehavior =
            values().firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: NONE
    }
}

data class NpcDisclosureRule(
    val id: String,
    val clueGroups: List<String>,
    val behavior: DisclosureBehavior,
    val targetClueRosterIds: List<String> = emptyList(),
    val delayTurns: Int = 0,
    val attitudeDelta: Int = 0,
    val newMood: String = "",
    val reactionDirective: String = "",
    val tamperEventText: String = "",
    val triggerOnInformalAccuse: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("clueGroups", JSONArray(clueGroups))
        put("behavior", behavior.name)
        put("targetClueRosterIds", JSONArray(targetClueRosterIds))
        put("delayTurns", delayTurns)
        put("attitudeDelta", attitudeDelta)
        put("newMood", newMood)
        put("reactionDirective", reactionDirective)
        put("tamperEventText", tamperEventText)
        put("triggerOnInformalAccuse", triggerOnInformalAccuse)
    }

    companion object {
        fun fromJson(o: JSONObject?): NpcDisclosureRule? {
            if (o == null) return null
            val id = o.optString("id").trim()
            if (id.isBlank()) return null
            val cgArr = o.optJSONArray("clueGroups") ?: JSONArray()
            val tArr = o.optJSONArray("targetClueRosterIds") ?: JSONArray()
            return NpcDisclosureRule(
                id = id,
                clueGroups = (0 until cgArr.length()).mapNotNull { cgArr.optString(it).takeIf { s -> s.isNotBlank() } },
                behavior = DisclosureBehavior.parse(o.optString("behavior")),
                targetClueRosterIds = (0 until tArr.length()).mapNotNull { tArr.optString(it).takeIf { s -> s.isNotBlank() } },
                delayTurns = o.optInt("delayTurns", 0),
                attitudeDelta = o.optInt("attitudeDelta", 0),
                newMood = o.optString("newMood").trim(),
                reactionDirective = o.optString("reactionDirective").trim(),
                tamperEventText = o.optString("tamperEventText").trim(),
                triggerOnInformalAccuse = o.optBoolean("triggerOnInformalAccuse", false)
            )
        }
    }
}

data class NpcCharacterProfile(
    val wantsAndFears: String = "",
    val voice: String = "",
    val sampleLines: List<String> = emptyList(),
    val defaultMood: String = "calm",
    val textureFacts: List<String> = emptyList(),
    val reactions: List<NpcReactionRule> = emptyList(),
    val disclosureRules: List<NpcDisclosureRule> = emptyList(),
    val publicRole: String = "",
    val publicWant: String = "",
    val publicPersonality: String = "",
    val pursuitLevel: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("wantsAndFears", wantsAndFears)
        put("voice", voice)
        put("sampleLines", JSONArray(sampleLines))
        put("defaultMood", defaultMood)
        put("textureFacts", JSONArray(textureFacts))
        if (publicRole.isNotBlank()) put("publicRole", publicRole)
        if (publicWant.isNotBlank()) put("publicWant", publicWant)
        if (publicPersonality.isNotBlank()) put("publicPersonality", publicPersonality)
        if (pursuitLevel.isNotBlank()) put("pursuitLevel", pursuitLevel)
        val rArr = JSONArray()
        reactions.forEach { rArr.put(it.toJson()) }
        put("reactions", rArr)
        val dArr = JSONArray()
        disclosureRules.forEach { dArr.put(it.toJson()) }
        put("disclosureRules", dArr)
    }

    companion object {
        fun fromJson(o: JSONObject?): NpcCharacterProfile? {
            if (o == null) return null
            val sArr = o.optJSONArray("sampleLines") ?: JSONArray()
            val tArr = o.optJSONArray("textureFacts") ?: JSONArray()
            val rArr = o.optJSONArray("reactions") ?: JSONArray()
            val dArr = o.optJSONArray("disclosureRules") ?: JSONArray()
            return NpcCharacterProfile(
                wantsAndFears = o.optString("wantsAndFears").trim(),
                voice = o.optString("voice").trim(),
                sampleLines = (0 until sArr.length()).mapNotNull { sArr.optString(it).takeIf { s -> s.isNotBlank() } },
                defaultMood = o.optString("defaultMood", "calm").trim(),
                textureFacts = (0 until tArr.length()).mapNotNull { tArr.optString(it).takeIf { s -> s.isNotBlank() } },
                reactions = (0 until rArr.length()).mapNotNull { NpcReactionRule.fromJson(rArr.optJSONObject(it)) },
                disclosureRules = (0 until dArr.length()).mapNotNull { NpcDisclosureRule.fromJson(dArr.optJSONObject(it)) },
                publicRole = o.optString("publicRole").trim(),
                publicWant = o.optString("publicWant").trim(),
                publicPersonality = o.optString("publicPersonality").trim(),
                pursuitLevel = o.optString("pursuitLevel").trim()
            )
        }
    }
}

data class NpcConversationCard(
    val npcId: String,
    val name: String,
    val oneLineDescription: String,
    val personality: String,
    val want: String,
    val knows: List<NpcFact>,
    val itemsOnCard: List<String> = emptyList(),
    val relationshipScore: Int = 0,
    val wantsAndFears: String = "",
    val voice: String = "",
    val sampleLines: List<String> = emptyList(),
    val currentMood: String = "",
    val activeTurnReaction: String = "",
    val claimCheckLine: String = "",
    val presentPeopleNames: List<String> = emptyList(),
    val unrevealedVolunteerTopics: List<String> = emptyList(),
    val npcMemory: NpcMemory = NpcMemory(),
    val relevantTopicMemories: List<String> = emptyList(),
    val settingContext: String = "",
    val questContext: String = "",
    val hasUnofferedLead: Boolean = false,
    val waresLine: String = "",
    val settlementMoodLine: String = "",
    val knownRecentEvents: List<String> = emptyList()
)

data class ConversationEnterResult(
    val entered: Boolean,
    val npcId: String? = null,
    val npcName: String? = null,
    val approachNarration: String? = null,
    val npcOpeningLine: String? = null,
    val debugPrompt: String = ""
)

data class ConversationTurnResult(
    val speakerName: String?,          // Non-null for NPC replies (used as UI header + TTS voice lookup)
    val replyText: String,
    val endedConversation: Boolean = false,
    val endNotice: String? = null,     // e.g. "Barkeep Tessa ends the conversation."
    val summaryForDm: String = "",
    val newlyRevealedFactIds: List<String> = emptyList(),
    val questUpdates: List<String> = emptyList(),
    val journalUpdates: List<String> = emptyList(),
    val activeConversationNpcName: String? = null,
    val debugPrompt: String = "",
    val worldTickedMinutes: Int = 0,
    val effectiveAttitudeUsed: Int? = null,
    val pendingRollGate: NpcFactRollRequest? = null
)

object NpcConversationEngine {

    private val TALK_TAG_REGEX = Regex("\\[\\[TALK:([^\\]]+)\\]\\]", RegexOption.IGNORE_CASE)
    private val END_TAG_REGEX = Regex("\\[\\[END\\]\\]", RegexOption.IGNORE_CASE)

    internal val PLAYER_START_REGEX = Regex(
        "\\b(talk\\s+to|speak\\s+with|speak\\s+to|ask|approach|walk\\s+over\\s+to|go\\s+talk\\s+to|go\\s+to|sit\\s+(?:beside|next\\s+to|by|with)|greet|chat\\s+with)\\b",
        RegexOption.IGNORE_CASE
    )

    private val PLAYER_EXIT_REGEX = Regex(
        "\\b(goodbye|good\\s+bye|bye|farewell|i\\s+walk\\s+away|walk\\s+away|i\\s+leave|leave\\s+conversation|end\\s+conversation|step\\s+away|stop\\s+talking|excuse\\s+myself|see\\s+you\\s+later)\\b",
        RegexOption.IGNORE_CASE
    )

    private val LINGER_REGEX = Regex(
        "\\b(wait|linger|remain|stay\\s+seated|listen|overhear|sit\\s+quietly|watch\\s+the\\s+room)\\b",
        RegexOption.IGNORE_CASE
    )

    fun isPlayerExitPhrase(playerInput: String): Boolean =
        PLAYER_EXIT_REGEX.containsMatchIn(playerInput.trim())

    /**
     * Returns the NPC's real name only if the player has already met or heard of them;
     * otherwise returns a grounded stranger description (e.g. "a woman behind the bar",
     * "a nervous hooded man in the corner") so the narrator never leaks unintroduced names.
     */
    fun publicDisplayName(npc: NpcEntity): String {
        if (npc.metState == "MET" || npc.metState == "HEARD_OF") return npc.name
        val roleLower = npc.role.lowercase()
        val nameLower = npc.name.lowercase()
        return when {
            roleLower.contains("innkeeper") || roleLower.contains("barkeep") || roleLower.contains("tavern") ->
                "a woman behind the bar"
            roleLower.contains("hidden") || roleLower.contains("cultist") || roleLower.contains("spy") || nameLower.startsWith("brother ") ->
                "a nervous hooded man in the corner"
            roleLower.contains("smith") -> "a soot-stained smith"
            roleLower.contains("guard") || roleLower.contains("watch") -> "a town guard"
            roleLower.contains("mayor") -> "a stern official"
            npc.name.isNotBlank() && !roleLower.contains("secret") && !roleLower.contains("hidden") && !roleLower.contains("spy") && !roleLower.contains("cultist") -> npc.name.trim()
            npc.role.isNotBlank() &&
                !roleLower.contains("secret") &&
                !roleLower.contains("killer") &&
                !roleLower.contains("murderer") &&
                !roleLower.contains("culprit") &&
                !roleLower.contains("villain") -> npc.role.trim()
            npc.name.isNotBlank() -> npc.name.trim()
            else -> "a local resident"
        }
    }

    /**
     * Way 1 (Player-initiated): detects "talk to / ask / approach / speak with [name or stranger cue]"
     * and matches strictly to an NPC physically present in the current scene.
     */
    private val OPEN_ENDED_QUESTION_REGEX = Regex(
        "\\b(what\\s+do\\s+you\\s+know|what\\s+can\\s+you\\s+tell|tell\\s+me\\s+more|tell\\s+me\\s+everything|" +
            "anything\\s+else|what\\s+else|what\\s+happened|fill\\s+me\\s+in|catch\\s+me\\s+up|" +
            "what\\s+did\\s+you\\s+see|know\\s+anything|any\\s+leads|any\\s+idea|who\\s+else|what\\s+about\\s+tonight|" +
            "notice\\s+anything|see\\s+anything|hear\\s+anything|anything\\s+strange|anything\\s+odd|anything\\s+unusual|" +
            "help\\s+me\\s+find|help\\s+em\\s+find|figure\\s+out\\s+who|figuiring\\s+out\\s+who)\\b",
        RegexOption.IGNORE_CASE
    )

    private val BLUNT_RUDE_REGEX = Regex(
        "\\b(shut\\s+up|cut\\s+the\\s+act|spit\\s+it\\s+out|stop\\s+lying|quit\\s+lying|whatever|" +
            "don'?t\\s+care|none\\s+of\\s+your\\s+business|useless|idiot|stupid|just\\s+answer\\s+me|answer\\s+the\\s+question)\\b",
        RegexOption.IGNORE_CASE
    )

    /**
     * Strips [[END]], paired *asterisk* stage directions, unclosed trailing *stage-direction fragments,
     * and robotic "I don't know." openers when followed by real in-character speech.
     */
    private val QUEST_ASK_KEYWORDS = listOf(
        "job", "work", "contract", "bounty", "task", "mission", "quest",
        "help", "trouble", "lead", "offer", "hire", "pay", "need", "errand", "favor"
    )

    private val QUEST_ASK_REGEX = Regex(
        "\\b(job|work|contract|bounty|task|mission|quest|help|trouble|lead|offer|hire|pay|" +
            "need\\s+help|anything\\s+for\\s+me|what\\s+do\\s+you\\s+need|errand|favor|" +
            "got\\s+anything|looking\\s+for\\s+work)\\b",
        RegexOption.IGNORE_CASE
    )

    fun sanitizeNpcDialogue(raw: String): String {
        var s = END_TAG_REGEX.replace(raw, "")
        // Strip paired *action* blocks
        s = Regex("\\*[^*\\n]{1,120}\\*").replace(s, " ")
        // Strip unclosed trailing *action fragment (e.g. "*I smooth the front of my dress.")
        s = Regex("\\*[A-Za-z][^*]{1,120}$").replace(s, " ")
        s = BeatTextCleaner.stripMarkdown(BeatTextCleaner.clean(s.replace(Regex("\\s+"), " ").trim()))
        // If model opened with flat "I don't know." followed by real dialogue, drop the robotic opener
        val withoutFlatIdk = Regex("^I\\s+don'?t\\s+know(?:\\s+anything\\s+about\\s+that|\\s+where\\s+he\\s+is)?[.!]\\s+", RegexOption.IGNORE_CASE)
            .replace(s, "")
            .trim()
        if (withoutFlatIdk.length >= 12) {
            s = withoutFlatIdk
        }
        return s.trim()
    }

    private val IMPLICIT_DIALOGUE_REGEX = Regex(
        "\\b(tell\\s+me|what\\b|who\\b|why\\b|how\\b|when\\b|did\\b|do\\s+you|was\\b|were\\b|" +
            "can\\s+you|could\\s+you|really|yes|yeah|nope|sure|thanks|thank\\s+you|show\\s+me|" +
            "i'?m\\s+(?:a|an|the)\\b|i\\s+am\\s+(?:a|an|the)\\b|anything\\s+else|any\\s+idea|any\\s+leads|" +
            "hi\\b|hey\\b|hello\\b|yo\\b|excuse\\s+me|pardon\\s+me|bud\\b|buddy\\b|pal\\b|friend\\b|mate\\b|you\\s+there)\\b",
        RegexOption.IGNORE_CASE
    )

    private fun matchNpcByNameOrRole(lower: String, presentNpcs: List<NpcEntity>): NpcEntity? {
        com.dmgallery.campfire.dnd.NpcNameMatcher.findBestMatch(lower, presentNpcs)?.let { return it }

        return presentNpcs.firstOrNull { npc ->
            val desc = publicDisplayName(npc).lowercase()
            val roleLower = npc.role.lowercase()
            when {
                (desc.contains("woman") || roleLower.contains("innkeeper") || roleLower.contains("barkeep")) &&
                    Regex("\\b(woman|bar\\s*tender|batrender|bar\\s*keep|inn\\s*keeper|lady|barmaid|behind\\s+the\\s+bar)\\b").containsMatchIn(lower) -> true
                (desc.contains("man") || roleLower.contains("cultist") || npc.name.lowercase().startsWith("brother ")) &&
                    Regex("\\b(hooded\\s+man|man\\s+in\\s+the\\s+corner|nervous\\s+man|stranger\\s+in\\s+the\\s+corner|hooded\\s+figure|man)\\b").containsMatchIn(lower) -> true
                roleLower.contains("smith") && Regex("\\b(smith|black\\s*smith)\\b").containsMatchIn(lower) -> true
                roleLower.contains("mayor") && Regex("\\b(mayor|official)\\b").containsMatchIn(lower) -> true
                roleLower.split(Regex("[^a-z]+"))
                    .filter { it.length >= 4 && it !in setOf("ally", "local", "quiet", "shy", "secretly", "riverboat", "young", "sharp", "eyed") }
                    .any { tok -> Regex("\\b${Regex.escape(tok)}\\b").containsMatchIn(lower) } -> true
                else -> false
            }
        }
    }

    /**
     * Checks if the player explicitly named an NPC who is NOT in the current room.
     * Returns (absentNpc, theirLocationName) so the caller can tell the player where they are
     * instead of silently swapping to a different present NPC.
     */
    fun detectAbsentNamedNpc(
        playerInput: String,
        presentNpcs: List<NpcEntity>,
        allNpcs: List<NpcEntity>,
        locations: List<LocationEntity>,
        flagsObj: JSONObject? = null
    ): Pair<NpcEntity, String>? {
        val lower = playerInput.trim().lowercase()
        if (lower.isBlank()) return null
        val presentIds = presentNpcs.map { it.id }.toSet()
        // If input matches a present NPC by name or role, don't treat it as absent
        if (matchNpcByNameOrRole(lower, presentNpcs) != null) return null

        val absentNpcs = allNpcs.filter { it.id !in presentIds && it.isPresentAndTalkable() }
        val matchedAbsent = com.dmgallery.campfire.dnd.NpcNameMatcher.findBestMatch(playerInput, absentNpcs) ?: return null

        val obsMem = flagsObj?.let { NestedFlagsCodec.getNpcObservedMemory(it, matchedAbsent.id) }
        val npcLocName = when {
            obsMem != null -> locations.firstOrNull { it.id == obsMem.locationId }?.name.orEmpty()
            flagsObj == null -> {
                val npcLocId = matchedAbsent.lastSeenLocationId.ifBlank { matchedAbsent.homeLocationId }
                locations.firstOrNull { it.id == npcLocId }?.name.orEmpty()
            }
            matchedAbsent.metState == "MET" -> {
                val loc = locations.firstOrNull { it.id == matchedAbsent.lastSeenLocationId }
                if (loc != null && loc.visited) loc.name else ""
            }
            else -> ""
        }
        return matchedAbsent to npcLocName
    }

    fun detectPlayerStartConversation(
        playerInput: String,
        presentNpcs: List<NpcEntity>,
        npcSpokeLastTurn: Boolean = false,
        allNpcs: List<NpcEntity> = emptyList()
    ): NpcEntity? {
        val trimmed = playerInput.trim()
        val lower = trimmed.lowercase()
        if (lower.isBlank() || presentNpcs.isEmpty()) return null

        // Never silently swap to a present NPC if the player explicitly named an absent NPC
        if (allNpcs.isNotEmpty() && detectAbsentNamedNpc(trimmed, presentNpcs, allNpcs, emptyList()) != null) {
            return null
        }

        // Never swallow bare option numbers, travel, merchant searches, quest/commerce/combat/world actions into NPC dialog
        if (com.dmgallery.campfire.dnd.InputRouteClassifier.blocksImplicitNpcTalk(trimmed, presentNpcs)) {
            return null
        }

        if (PLAYER_START_REGEX.containsMatchIn(lower)) {
            return matchNpcByNameOrRole(lower, presentNpcs)
        }

        // Implicit conversation continuation:
        // Ignore environment/meta queries and physical/movement/search/combat/idle actions.
        val isEnvMetaQuery = Regex("\\b(what\\s+do\\s+i\\s+see|where\\s+am\\s+i|what\\s+is\\s+here|where\\s+can\\s+i\\s+go|what\\s+are\\s+my\\s+options)\\b").containsMatchIn(lower)
        val isPhysicalAction = Regex("\\b(search|inspect|examine|check|look|investigate|pry|open|crack|climb|steal|pick|go\\s+to|go\\s+toward|go\\s+towards|go\\s+find|go\\s+look|go\\s+see|go\\s+out|go\\s+inside|head\\s+to|head\\s+toward|head\\s+towards|head\\s+out|head\\s+for|walk\\s+to|walk\\s+toward|walk\\s+towards|walk\\s+inside|travel|move\\s+to|move\\s+toward|move\\s+towards|return\\s+to|leave|exit|depart|step\\s+out|step\\s+inside|walk\\s+out|attack|hit|strike|fight|punch|kick|shoot|accuse|confront|wait|linger|sit|stand|order|drink|eat|sleep|rest|watch|read|study|flash|use|sabotage|fortify|light|bar|cut|drive|seize|slay|accept|decline|buy|sell|pay)\\b").containsMatchIn(lower)
        if (isEnvMetaQuery || isPhysicalAction) return null

        val dialogueLike = trimmed.contains('?') || trimmed.contains('"') || IMPLICIT_DIALOGUE_REGEX.containsMatchIn(lower)
        if (!dialogueLike && !npcSpokeLastTurn) return null

        // If the player explicitly named or role-referenced a present NPC, talk to them
        matchNpcByNameOrRole(lower, presentNpcs)?.let { return it }

        // If only 1 NPC is present and the message is dialogue-like (or the NPC just spoke last turn), continue with them
        if (presentNpcs.size == 1 && (dialogueLike || npcSpokeLastTurn)) {
            return presentNpcs.single()
        }
        return null
    }

    /**
     * Way 2 (NPC-initiated, app-side): evaluates optional per-NPC "initiates" rules:
     * - "on_arrival"
     * - "after_turns:N"
     * - "on_player_action:linger"
     */
    suspend fun checkAppSideInitiation(
        repo: StoryRepository,
        campaignId: String,
        presentNpcs: List<NpcEntity>,
        playerInput: String,
        justMoved: Boolean,
        turnsInLoc: Int
    ): NpcEntity? {
        val state = repo.getState(campaignId) ?: return null
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val triggeredKey = "npcInitiated_${state.currentLocationId}"
        val alreadyTriggered = flagsObj.optJSONArray(triggeredKey)?.let { arr ->
            (0 until arr.length()).map { arr.optString(it) }.toSet()
        }.orEmpty()

        for (npc in presentNpcs) {
            if (npc.id in alreadyTriggered) continue
            val rule = NestedFlagsCodec.getNpcInitiatesRule(flagsObj, npc.id).lowercase()
            if (rule.isBlank()) continue
            val matches = when {
                rule == "on_arrival" -> justMoved
                rule.startsWith("after_turns:") -> {
                    val threshold = rule.substringAfter("after_turns:").trim().toIntOrNull() ?: 99
                    turnsInLoc >= threshold
                }
                rule == "on_player_action:linger" -> LINGER_REGEX.containsMatchIn(playerInput)
                else -> false
            }
            if (matches) {
                val updated = alreadyTriggered.toMutableList().apply { add(npc.id) }
                flagsObj.put(triggeredKey, org.json.JSONArray(updated))
                repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))
                return npc
            }
        }
        return null
    }

    /**
     * Way 3 (NPC-initiated, DM-side): parses [[TALK:npc_id]] at the end of a narration reply,
     * validates that the NPC is physically present on the current scene card, and strips the tag.
     * Ignores the tag if the NPC is NOT in the current scene.
     */
    fun parseAndStripTalkTag(
        rawNarration: String,
        presentNpcs: List<NpcEntity>
    ): Pair<String, NpcEntity?> {
        val match = TALK_TAG_REGEX.find(rawNarration) ?: return rawNarration to null
        val ref = match.groupValues[1].trim()
        val stripped = TALK_TAG_REGEX.replace(rawNarration, "").trim()
        val matchedNpc = presentNpcs.firstOrNull { npc ->
            npc.id.equals(ref, ignoreCase = true) ||
                npc.rosterId.equals(ref, ignoreCase = true) ||
                npc.name.equals(ref, ignoreCase = true)
        }
        return stripped to matchedNpc
    }

    /**
     * Builds the NPC's closed-world conversation card (masking unrevealed secrets & unacquired items).
     */
    suspend fun buildNpcCard(
        repo: StoryRepository,
        campaignId: String,
        npc: NpcEntity,
        locId: String,
        locPois: List<String>,
        sheet: CharacterSheet? = null,
        playerMessage: String = "",
        revealedFactIds: Set<String> = emptySet(),
        activeTurnReaction: String = "",
        claimCheckLine: String = "",
        recentTranscript: List<String> = emptyList()
    ): NpcConversationCard {
        val dao = repo
        val state = dao.getState(campaignId)
        val flagsObj = runCatching { JSONObject(state?.flags.orEmpty()) }.getOrDefault(JSONObject())
        val allSteps = dao.getQuestSteps(campaignId)
        val allClues = dao.getClues(campaignId)
        val allNpcs = dao.getNpcs(campaignId)
        val profile = NestedFlagsCodec.getNpcProfile(flagsObj, npc.id)
        val storedMood = NestedFlagsCodec.getNpcMood(flagsObj, npc.id)
        val triggeredReactions = NestedFlagsCodec.getNpcTriggeredReactions(flagsObj, npc.id)

        val unacquiredSecretItems = allSteps
            .filter { it.status != "DONE" }
            .mapNotNull { step ->
                val meta = BeatMetaSpec.fromRoutesColumn(step.routes)
                if (meta.beatType == ArcBeatType.ACQUIRE) {
                    meta.rewardItem.ifBlank { step.carryItem.orEmpty() }.trim().takeIf { it.isNotBlank() }
                } else null
            }
            .filter { item -> sheet?.inventory?.none { it.name.equals(item, ignoreCase = true) } != false }

        val foundClues = allClues.filter { it.found }
        val foundClueIds = buildSet {
            for (c in foundClues) {
                if (c.id.isNotBlank()) add(c.id)
                if (c.rosterId.isNotBlank()) {
                    add(c.rosterId)
                    val baseCode = c.rosterId.substringBefore("_")
                    if (baseCode.isNotBlank()) add(baseCode)
                }
                if (c.route.startsWith("GROUP:", ignoreCase = true)) {
                    val grp = c.route.removePrefix("GROUP:").trim()
                    if (grp.isNotBlank()) add(grp)
                }
            }
        }
        val safeRole = profile?.publicRole?.takeIf { it.isNotBlank() }
            ?: npc.role.takeIf { it.isNotBlank() && unacquiredSecretItems.none { s -> it.contains(s, ignoreCase = true) } }
            ?: "local resident"
        val safePersonality = profile?.publicPersonality?.takeIf { it.isNotBlank() }
            ?: npc.personality.takeIf { it.isNotBlank() && unacquiredSecretItems.none { s -> it.contains(s, ignoreCase = true) } }
            ?: "Grounded and direct."
        // Never leak raw npc.motivation (secret or DM-only motive) into conversation prompts.
        // Authored one-shot fixtures provide explicit public-safe wantsAndFears; generated NPCs use publicWant.
        val safeWant = profile?.publicWant?.takeIf { it.isNotBlank() }
            ?: profile?.wantsAndFears?.takeIf { it.isNotBlank() }
            ?: "Go about their business safely."

        val facts = mutableListOf<NpcFact>()
        val itemsToOffer = mutableListOf<String>()
        var fIdx = 1
        fun addFact(
            id: String,
            text: String,
            condition: FactRevealCondition? = null,
            unlocksClueId: String? = null,
            handsOverItem: String? = null,
            handsOverItems: List<String> = emptyList(),
            questNextStep: String? = null,
            journalNote: String? = null,
            journalTargetNpcId: String? = null
        ) {
            val clean = text.trim()
            if (clean.isNotBlank() && facts.none { it.text.equals(clean, ignoreCase = true) }) {
                val nf = NpcFact(
                    id = id,
                    text = clean,
                    revealCondition = condition,
                    unlocksClueId = unlocksClueId,
                    handsOverItem = handsOverItem,
                    handsOverItems = handsOverItems,
                    questNextStep = questNextStep,
                    journalNote = journalNote,
                    journalTargetNpcId = journalTargetNpcId
                )
                facts.add(nf)
                nf.allItemsToHandOver().forEach { itemName ->
                    if (itemName !in itemsToOffer) itemsToOffer.add(itemName)
                }
                fIdx++
            }
        }

        // Ungated everyday texture facts (observations, opinions on coworkers/evening)
        profile?.textureFacts?.forEachIndexed { idx, tf ->
            addFact("F_TEX_${npc.rosterId}_$idx", tf)
        }
        // Persistent state facts from reactions already triggered earlier (e.g. "You now know the victim is dead")
        profile?.reactions?.forEach { r ->
            if (r.id in triggeredReactions && r.stateFactAfter.isNotBlank()) {
                addFact("F_REACT_${r.id}", r.stateFactAfter)
            }
        }

        // Strict P0 gating: ONLY include clues that are ALREADY discovered (FOUND) or in plainSight,
        // and never include unacquired secret item names.
        val visibleLocClues = allClues.filter { c ->
            c.active &&
                (c.found || c.plainSight) &&
                (c.locationId == locId || c.text.contains(npc.name, ignoreCase = true)) &&
                unacquiredSecretItems.none { item -> c.text.contains(item, ignoreCase = true) }
        }
        for (c in visibleLocClues) {
            addFact("CLUE_${c.rosterId}", "${c.title}: ${c.text}")
        }

        val gatedFacts = NestedFlagsCodec.getNpcGatedFacts(flagsObj, npc.id)
        val oneShotBriefing = NestedFlagsCodec.getOneShotBriefing(flagsObj)
        val allyJobsList = NestedFlagsCodec.getAllyJobs(flagsObj)
        val isCrewOrAllyNpc = oneShotBriefing != null && (
            oneShotBriefing.crew.any { it.npcId == npc.id || it.name.equals(npc.name, ignoreCase = true) } ||
                allyJobsList.any { it.allyId == npc.id }
            )
        if (isCrewOrAllyNpc && oneShotBriefing != null) {
            addFact(
                id = "BRIEFING",
                text = AllyBriefingEngine.formatBriefingDialogue(oneShotBriefing),
                condition = null
            )
        }
        val passedRollFactIds = NestedFlagsCodec.getNpcPassedRollGates(flagsObj, npc.id)
        val failedRollFactIds = NestedFlagsCodec.getNpcFailedRollGates(flagsObj, npc.id)
        val isCasualOpen = TopicSemanticMatcher.isCasualGreeting(playerMessage) || TopicSemanticMatcher.isCasualOpenQuestion(playerMessage)
        var unlockedNewKeywordFact = false
        for (gf in gatedFacts) {
            val cond = gf.revealCondition
            val alreadyRevealed = gf.id in revealedFactIds
            val metByTopic = if (isCasualOpen && cond != null) {
                false
            } else {
                cond == null || cond.isMet(
                    attitude = npc.attitude,
                    foundClueIds = foundClueIds,
                    playerMessage = playerMessage,
                    factId = gf.id,
                    passedRollFactIds = passedRollFactIds,
                    failedRollFactIds = failedRollFactIds
                )
            }
            if (alreadyRevealed || metByTopic) {
                addFact(
                    id = gf.id,
                    text = gf.text,
                    condition = cond,
                    unlocksClueId = gf.unlocksClueId,
                    handsOverItem = gf.handsOverItem,
                    handsOverItems = gf.handsOverItems,
                    questNextStep = gf.questNextStep,
                    journalNote = gf.journalNote,
                    journalTargetNpcId = gf.journalTargetNpcId
                )
                if (!alreadyRevealed && cond != null) unlockedNewKeywordFact = true
            }
        }

        val volunteerTopics = gatedFacts
            .filter { gf ->
                gf.id !in revealedFactIds &&
                    (gf.revealCondition == null || gf.revealCondition.isEligibleWithoutTopic(npc.attitude, foundClueIds))
            }
            .mapNotNull { gf ->
                val hint = gf.questNextStep?.takeIf { it.isNotBlank() }
                    ?: gf.journalNote?.takeIf { it.isNotBlank() }
                    ?: gf.revealCondition?.topicKeywords?.take(3)?.joinToString("/")?.takeIf { it.isNotBlank() }
                hint
            }
            .distinct()
            .take(2)

        // Append up to 2 deterministic gossip secrets known by this NPC (0 LLM calls; never leaks to NPCs who don't know them)
        for (gossipFact in NpcGossipEngine.factsKnownByNpc(flagsObj, npc.id, maxFacts = 2)) {
            addFact(id = gossipFact.id, text = gossipFact.text, condition = null)
        }

        // Offered quests and active faction season leads owned by this NPC
        val activeSkin = runCatching { repo.loadCampaignSkin(campaignId) }.getOrNull()
            ?: CampaignAliasResolver.getActiveSkin()
            ?: CampaignSkin.defaultFantasy()
        val activeCanon = runCatching { repo.loadActiveCanon(campaignId) }.getOrNull()
        val settingContextLine = listOfNotNull(
            activeCanon?.settingAndTone?.trim()?.takeIf { it.isNotBlank() }?.take(140),
            activeSkin.toCompactSkinLine().takeIf { it.isNotBlank() }
        ).joinToString(" | ")

        val allQuests = dao.getQuests(campaignId)
        val allLocations = dao.getLocations(campaignId)
        val locsById = allLocations.associateBy { it.id }
        val allFactions = dao.getFactions(campaignId)
        val factionsById = allFactions.associateBy { it.id }
        val currencyPlural = activeSkin.currencyPlural.ifBlank { "gold" }

        val questContextParts = mutableListOf<String>()
        val offeredByNpc = allQuests.filter { q ->
            (q.status.equals("LEAD", ignoreCase = true) || q.status.equals("OFFERED", ignoreCase = true)) &&
                (q.giverNpcId == npc.id || (q.giverNpcId.isNotBlank() && q.giverNpcId.equals(npc.rosterId, ignoreCase = true)))
        }
        val coveredQuestIds = mutableSetOf<String>()
        for (q in offeredByNpc) {
            coveredQuestIds.add(q.id)
            val firstStep = allSteps.firstOrNull { it.questId == q.id }
            val objective = (firstStep?.playerText?.takeIf { it.isNotBlank() } ?: firstStep?.text.orEmpty()).trim()
            val targetLocName = locsById[q.targetLocationId]?.name?.trim().orEmpty()
            val rewardPart = if (q.rewardGold > 0) " Pay is ${q.rewardGold} $currencyPlural." else ""
            val placePart = if (targetLocName.isNotBlank() && !objective.contains(targetLocName, ignoreCase = true)) {
                " Location: $targetLocName."
            } else ""
            val pitch = buildString {
                append("I have a job for you: ${q.title}.")
                if (objective.isNotBlank()) append(" ${objective.trimEnd('.')}.")
                append(placePart)
                append(rewardPart)
            }.trim()
            addFact(
                id = "QUEST_LEAD_${q.id}",
                text = pitch,
                condition = FactRevealCondition(topicKeywords = QUEST_ASK_KEYWORDS)
            )
            questContextParts.add("UNOFFERED JOB TO PITCH: $pitch")
        }

        val seasonsForNpc = NestedFlagsCodec.getFactionSeasons(flagsObj).filter { s ->
            s.status == SeasonStatus.ACTIVE &&
                s.activeEpisodeId.isBlank() &&
                s.leadNpcId == npc.id &&
                (s.leadQuestId.isBlank() || s.leadQuestId !in coveredQuestIds)
        }
        for (s in seasonsForNpc) {
            val facName = factionsById[s.factionId]?.name ?: "our outfit"
            val targetName = s.targetSettlementName.ifBlank { locsById[s.leadLocationId]?.name ?: "nearby" }
            val agendaPhrase = s.agendaKind.name.lowercase().replace('_', ' ')
            val pitch = "I have work for you on behalf of $facName ($agendaPhrase at $targetName). Ask to take the job when you're ready."
            addFact(
                id = "QUEST_LEAD_SEASON_${s.seasonId}",
                text = pitch,
                condition = FactRevealCondition(topicKeywords = QUEST_ASK_KEYWORDS)
            )
            questContextParts.add("UNOFFERED FACTION LEAD TO PITCH: $pitch")
        }

        val activeByNpc = allQuests.filter { q ->
            q.status.equals("ACTIVE", ignoreCase = true) &&
                (q.giverNpcId == npc.id || (q.giverNpcId.isNotBlank() && q.giverNpcId.equals(npc.rosterId, ignoreCase = true)))
        }
        for (q in activeByNpc.take(2)) {
            val curStep = allSteps.firstOrNull { it.questId == q.id && it.status.equals("ACTIVE", ignoreCase = true) }
            val stepSummary = curStep?.playerText?.ifBlank { curStep.text }.orEmpty()
            questContextParts.add(
                if (stepSummary.isNotBlank()) "ACTIVE JOB YOU GAVE THEM: ${q.title} ($stepSummary)"
                else "ACTIVE JOB YOU GAVE THEM: ${q.title}"
            )
        }

        val hasUnofferedLead = facts.any { it.id.startsWith("QUEST_LEAD_") && it.id !in revealedFactIds }

        if (facts.isEmpty()) {
            addFact("F_DEFAULT_${npc.rosterId}", "Keeps to your own work and watches the room carefully.")
        }

        val othersHere = allNpcs.filter {
            it.id != npc.id &&
                it.isPresentAndTalkable() &&
                (it.lastSeenLocationId.ifBlank { it.homeLocationId }) == locId
        }.map { publicDisplayName(it) }

        val npcMemory = NestedFlagsCodec.getNpcMemory(flagsObj, npc.id)
        val allProfilesMap = allNpcs.mapNotNull { n ->
            NestedFlagsCodec.getNpcProfile(flagsObj, n.id)?.let { n.id to it }
        }.toMap()
        val worldCatalog = NpcMemoryEngine.buildWorldCatalog(
            npcs = allNpcs,
            locations = allLocations,
            factions = allFactions,
            kbEntries = repo.getKbEntries(campaignId),
            npcProfiles = allProfilesMap,
            unfoundClues = allClues.filter { !it.found }
        )
        val relevantTopicMemories = NpcMemoryEngine.retrieveRelevantTopicBeliefs(
            memory = npcMemory,
            npc = npc,
            playerMessage = playerMessage,
            recentTranscript = recentTranscript,
            catalog = worldCatalog
        )

        // Strict committed wares (invented-pelt regression guard)
        val allSettlements = repo.getSettlements(campaignId)
        val settlementHere = allSettlements.firstOrNull { locId.isNotBlank() && it.locationId == locId }
        val npcShop = repo.getShopsForCampaign(campaignId).firstOrNull { it.shopkeeperNpcId == npc.id }
        val shopSkin = repo.loadCampaignSkin(campaignId) ?: CampaignAliasResolver.getActiveSkin() ?: CampaignSkin.defaultFantasy()
        val shopCurrencyPlural = shopSkin.currencyPlural.ifBlank { "gold coins" }
        val serviceRefusals = NestedFlagsCodec.getServiceRefusals(flagsObj)
        val shopFactionsById = allFactions.associateBy { it.id }
        val shopFacId = npc.factionId.ifBlank {
            npcShop?.settlementId?.let { sid -> allSettlements.firstOrNull { it.id == sid }?.controllingFactionId }.orEmpty()
        }.ifBlank { settlementHere?.controllingFactionId.orEmpty() }
        val shopFacStanding = shopFactionsById[shopFacId]?.standing ?: 0
        val refusesService = (npc.id in serviceRefusals) ||
            com.dmgallery.campfire.dnd.FactionStandingPolicy.isServiceRefused(shopFacStanding)
        val shopCatalog = npcShop?.let { ShopItem.fromJson(it.inventoryJson) }.orEmpty()
        val waresLine = when {
            shopCatalog.isEmpty() ->
                "YOUR WARES & PRICES: None — nothing to sell."
            refusesService ->
                "YOUR WARES & PRICES: You refuse to sell anything to this traveler right now."
            else -> {
                val itemsStr = shopCatalog.joinToString(", ") { item ->
                    val effPrice = com.dmgallery.campfire.dnd.ConsequenceEngine.effectiveBuyPrice(item.costGp, shopFacStanding)
                    "${item.name} ($effPrice $shopCurrencyPlural)"
                }
                "YOUR WARES & PRICES (sell ONLY these): $itemsStr."
            }
        }

        val settlementMoodLine = settlementHere?.let { settle ->
            val mood = com.dmgallery.campfire.dnd.ConsequenceEngine.settlementAttitudeLabel(settle.attitude)
            "Settlement (${settle.name}) attitude toward traveler: $mood (${settle.attitude})."
        }.orEmpty()

        // Knowledge-scoped consequence memory (witnessed, target, public settlement milestone, or gossiped ONLY)
        val settlementLocIds = settlementHere?.let { s ->
            allSettlements.filter { it.id == s.id && it.locationId.isNotBlank() }.map { it.locationId }.toSet()
        } ?: emptySet()
        val gossipedIds = NpcGossipEngine.getWorldSecrets(flagsObj)
            .filter { npc.id in it.knownByNpcIds }
            .mapNotNull { it.id.takeIf { id -> id.isNotBlank() } }
            .toSet()
        val knownRecentEvents = com.dmgallery.campfire.dnd.ConsequenceEngine.filterEventsKnownToNpc(
            events = dao.getEvents(campaignId),
            npcId = npc.id,
            npcLocationId = locId,
            settlementLocationIds = settlementLocIds,
            gossipedEventIds = gossipedIds
        ).takeLast(4).mapNotNull { ev ->
            PlayerSafeView.stripInternalTokens(ev.payload).takeIf { it.isNotBlank() }
        }

        val foundClueTexts = foundClues.map { "${it.title} ${it.text}" }
        val (consistentPersonality, consistentVoice) = repo.resolveSafeNpcPersonalityAndVoice(npc, profile, foundClueTexts)

        return NpcConversationCard(
            npcId = npc.id,
            name = npc.name,
            oneLineDescription = safeRole,
            personality = consistentPersonality.ifBlank { safePersonality },
            want = safeWant,
            knows = facts,
            itemsOnCard = itemsToOffer,
            relationshipScore = npc.attitude,
            wantsAndFears = safeWant,
            voice = consistentVoice.ifBlank { profile?.voice.orEmpty() },
            sampleLines = profile?.sampleLines.orEmpty(),
            currentMood = storedMood.ifBlank { profile?.defaultMood.orEmpty() },
            activeTurnReaction = activeTurnReaction,
            claimCheckLine = claimCheckLine,
            presentPeopleNames = othersHere,
            unrevealedVolunteerTopics = volunteerTopics,
            npcMemory = npcMemory,
            relevantTopicMemories = relevantTopicMemories,
            settingContext = settingContextLine,
            questContext = questContextParts.joinToString(" | "),
            hasUnofferedLead = hasUnofferedLead,
            waresLine = waresLine,
            settlementMoodLine = settlementMoodLine,
            knownRecentEvents = knownRecentEvents
        )
    }

    /**
     * Marks a clue (and non-SPENT sibling routes sharing the same GROUP:<codeOrId>) as FOUND,
     * writes one APP location_event at the current location, and grants the ITEM to CharacterSheet if applicable.
     */
    suspend fun unlockClueGroupOrId(
        repo: StoryRepository,
        campaignId: String,
        clueCodeOrId: String,
        sheet: CharacterSheet? = null,
        sourceLabel: String = "",
        preferredClueId: String? = null
    ): ClueEntity? {
        val code = clueCodeOrId.trim()
        if (code.isBlank()) return null
        val dao = repo
        val state = dao.getState(campaignId) ?: return null
        val allClues = dao.getClues(campaignId)
        val matching = allClues.filter { c ->
            c.id == code ||
                c.rosterId.equals(code, ignoreCase = true) ||
                c.route.equals("GROUP:$code", ignoreCase = true) ||
                c.rosterId.startsWith("${code}_", ignoreCase = true)
        }
        if (matching.isEmpty()) return null

        val nonTampered = matching.filter { !it.status.equals("TAMPERED", ignoreCase = true) }
        val routesToMark = nonTampered.ifEmpty { matching }
        val primary = preferredClueId?.let { pid -> routesToMark.firstOrNull { it.id == pid } }
            ?: routesToMark.firstOrNull { it.locationId == state.currentLocationId }
            ?: routesToMark.first()
        var newlyFlippedCount = 0
        var updatedPrimary: ClueEntity? = null
        for (c in routesToMark) {
            val flipped = repo.markClueFound(campaignId, c.id)
            if (flipped != null) {
                newlyFlippedCount++
                if (flipped.id == primary.id) updatedPrimary = flipped
            }
        }
        val resultClue = updatedPrimary ?: primary
        if (newlyFlippedCount > 0) {
            val curLocId = state.currentLocationId.ifBlank { resultClue.locationId }
            val byNote = if (sourceLabel.isNotBlank()) " ($sourceLabel)" else ""
            dao.saveLocationEvent(
                LocationEventEntity(
                    id = java.util.UUID.randomUUID().toString(),
                    campaignId = campaignId,
                    locationId = curLocId,
                    turnNumber = 0,
                    day = state.day,
                    minute = state.minuteOfDay,
                    text = "Found ${resultClue.title}$byNote: ${resultClue.text}",
                    source = "APP"
                )
            )
        }
        if (resultClue.recordType.equals("ITEM", ignoreCase = true) && sheet != null) {
            val latestSheet = repo.getCharacterSheet(campaignId) ?: sheet
            if (latestSheet.inventory.none { it.name.equals(resultClue.title, ignoreCase = true) }) {
                repo.saveCharacterSheet(campaignId, latestSheet.withItemAdded(resultClue.title))
            }
        }
        return resultClue
    }

    /**
     * Returns true if the player's message is just an approach/start meta-action
     * (e.g. "i talk to mayor vance", "approach the bartender") with no actual spoken line or question.
     */
    fun isPureApproachAction(playerInput: String): Boolean {
        val trimmed = playerInput.trim()
        if (trimmed.contains('"') || trimmed.contains('\'') || trimmed.contains('?') || trimmed.contains(':')) return false
        val lower = trimmed.lowercase()
        val words = lower.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size > 6) return false
        val hasQuestionOrSpeech = Regex("\\b(what|who|where|when|why|how|about|tell|dead|found|do\\s+you|did\\s+you|have\\s+you|can\\s+you|hello|hi|hey)\\b")
            .containsMatchIn(lower)
        return !hasQuestionOrSpeech && PLAYER_START_REGEX.containsMatchIn(lower)
    }

    /**
     * Dedicated Conversation System Prompt (replaces DM prompt while mode == CONVERSATION).
     * Compressed to ~6 lines; internal fact IDs are never exposed to the model.
     */
    const val MAX_CONVERSATION_SYS_TOKENS = 480
    const val MAX_CONVERSATION_TURN_TOKENS = 500

    /**
     * Keeps the most important facts when trimming: quest leads and newly unlocked gated/reaction facts first,
     * then clue/briefing facts, and everyday texture facts last. Original order is preserved.
     */
    private fun selectPrioritizedKnows(knows: List<NpcFact>, limit: Int): List<NpcFact> {
        if (limit >= knows.size) return knows
        fun tier(f: NpcFact): Int = when {
            f.id.startsWith("QUEST_LEAD_") -> 0
            f.id.startsWith("F_TEX_") -> 3
            f.id.startsWith("CLUE_") || f.id == "BRIEFING" -> 2
            else -> 1
        }
        val keep = knows.indices
            .sortedWith(compareBy<Int> { tier(knows[it]) }.thenByDescending { it })
            .take(limit.coerceAtLeast(0))
            .sorted()
        return keep.map { knows[it] }
    }

    fun buildConversationSystemPrompt(
        card: NpcConversationCard,
        maxTokenBudget: Int = MAX_CONVERSATION_SYS_TOKENS
    ): String {
        data class Step(val knowsLimit: Int, val sampleLimit: Int, val speakingWith: Boolean, val presentLimit: Int)
        val steps = listOf(
            Step(Int.MAX_VALUE, 2, true, Int.MAX_VALUE),
            Step(8, 2, true, 6),
            Step(6, 1, true, 4),
            Step(4, 1, true, 3),
            Step(3, 1, true, 2),
            Step(3, 0, false, 2)
        )
        var last = ""
        for (s in steps) {
            last = assembleConversationSystemPrompt(card, s.knowsLimit, s.sampleLimit, s.speakingWith, s.presentLimit)
            if (SentencePieceTokenEstimator.countTokens(last) <= maxTokenBudget) return last
        }
        return last
    }

    private fun assembleConversationSystemPrompt(
        card: NpcConversationCard,
        knowsLimit: Int,
        sampleLimit: Int,
        includeSpeakingWith: Boolean,
        presentLimit: Int
    ): String {
        val knowsPicked = selectPrioritizedKnows(card.knows, knowsLimit)
        val knowsList = if (knowsPicked.isEmpty()) "Nothing beyond your own job." else {
            knowsPicked.joinToString(" ") { it.text.trimEnd('.') + "." }
        }
        val itemsLine = if (card.itemsOnCard.isEmpty()) "" else " Items you can give: ${card.itemsOnCard.joinToString(", ")}."
        val wantsLine = card.wantsAndFears.ifBlank { card.want }.trimEnd('.')
        val voiceLine = card.voice.ifBlank { card.personality }.trimEnd('.')
        val samplesLine = if (card.sampleLines.isNotEmpty() && sampleLimit > 0) {
            "\nVoice examples (match this cadence, vocabulary, and attitude in new words): " +
                card.sampleLines.take(sampleLimit).joinToString(" / ") { "\"$it\"" }
        } else ""
        val speakingWithBlock = if (includeSpeakingWith) NpcMemoryEngine.formatSpeakingWithBlock(card.npcMemory) else ""
        val playerRef = NpcMemoryEngine.playerReferenceLabel(card.npcMemory)
        val presentNames = card.presentPeopleNames.take(presentLimit.coerceAtLeast(0))
        val presentHere = if (presentNames.isEmpty()) {
            "Only you and $playerRef."
        } else {
            "You, $playerRef, and ${presentNames.joinToString(", ")}."
        }
        val settingLine = if (card.settingContext.isNotBlank()) "Setting: ${card.settingContext}\n" else ""
        val questLine = if (card.questContext.isNotBlank()) "Your job/quest context: ${card.questContext}\n" else ""
        val waresBlock = if (card.waresLine.isNotBlank()) "${card.waresLine}\n" else ""
        val settleBlock = if (card.settlementMoodLine.isNotBlank()) "${card.settlementMoodLine}\n" else ""
        val memoryEventsBlock = if (card.knownRecentEvents.isNotEmpty()) {
            "RECENT EVENTS YOU KNOW OF: ${card.knownRecentEvents.joinToString(" | ")}\n"
        } else ""
        val questRule = if (card.hasUnofferedLead) {
            " When asked about work, jobs, trouble, or how to help, pitch your unoffered job clearly with task and pay; never end the conversation or add [[END]] while you still have an unoffered job lead."
        } else ""
        return """You are ${card.name}, ${card.oneLineDescription}.
$settingLine$settleBlock$speakingWithBlock
Wants & fears: $wantsLine.
$questLine$waresBlock$memoryEventsBlock
DISTINCT VOICE (stay in it and sound like no one else): $voiceLine.$samplesLine
Present in this room: $presentHere
Knows: $knowsList$itemsLine
Rules: Reply only with the words ${card.name} says aloud, in first person, 2-4 short spoken sentences. Plain text only — no markdown, no stage directions, no narration, no labels, no lists. Never repeat or summarize their words, never mention titles or credentials, and never ask what kind of information they want. Never invent wares, items, or prices outside YOUR WARES & PRICES. When MUST DELIVER is shown, state that fact, job offer, or item handoff plainly.$questRule If Knows has nothing on the topic, react in-world with a short refusal, doubt, or concrete concern of your own. Only the people listed as present are in the room. Add [[END]] only when saying goodbye or reacting to severe hostility, after your first reply."""
    }

    /**
     * Modular turn-directive selector (mirrors gated-tool assembly): picks at most [maxDirectives]
     * active directives for the current turn in priority order so small models stay natural and focused.
     */
    internal fun assembleNpcTurnDirectives(
        card: NpcConversationCard,
        playerActionDirective: String = "",
        witnessClaimDirective: String = "",
        mustDeliverLines: List<String> = emptyList(),
        isMajorNewsReaction: Boolean = false,
        maxDirectives: Int = 2
    ): List<String> {
        val candidates = ArrayList<String>(5)
        if (mustDeliverLines.isNotEmpty()) {
            candidates.add("MUST DELIVER: ${mustDeliverLines.joinToString(" ; ")}")
        }
        if (isMajorNewsReaction && card.activeTurnReaction.isNotBlank()) {
            candidates.add("IMMEDIATE EMOTIONAL REACTION (open with shock/urgency): ${card.activeTurnReaction}")
        }
        if (card.claimCheckLine.isNotBlank()) {
            candidates.add("CLAIM CHECK: ${card.claimCheckLine}")
        }
        if (witnessClaimDirective.isNotBlank()) {
            candidates.add("WITNESS CLAIM ABOUT YOU: $witnessClaimDirective")
        }
        if (playerActionDirective.isNotBlank()) {
            candidates.add("PLAYER ACTION THIS TURN: $playerActionDirective")
        }
        if (!isMajorNewsReaction && card.activeTurnReaction.isNotBlank()) {
            candidates.add("REACTION: ${card.activeTurnReaction}")
        }
        return candidates.take(maxDirectives.coerceAtLeast(1))
    }

    /**
     * Conversation Turn Prompt — sends compact mood/relationship, gated context notes,
     * last 6 lines of transcript, at most 2 prioritized TURN FOCUS directives, and the player's latest message.
     */
    fun buildConversationTurnPrompt(
        card: NpcConversationCard,
        revealedFactIds: Set<String>,
        transcript: List<String>,
        playerMessage: String,
        coveredTopics: List<String> = emptyList(),
        playerActionDirective: String = "",
        witnessClaimDirective: String = "",
        mustDeliverLines: List<String> = emptyList(),
        isMajorNewsReaction: Boolean = false,
        maxTokenBudget: Int = MAX_CONVERSATION_TURN_TOKENS
    ): String {
        data class Step(
            val transcript: Int, val memory: Int, val volunteer: Boolean,
            val revealedLimit: Int, val revealedChars: Int, val coveredLimit: Int
        )
        val steps = listOf(
            Step(6, 3, true, Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE),
            Step(4, 2, true, 4, 90, 5),
            Step(3, 1, false, 3, 70, 3),
            Step(2, 0, false, 1, 60, 2),
            Step(1, 0, false, 0, 0, 0)
        )
        var last = ""
        for (s in steps) {
            last = assembleConversationTurnPrompt(
                card, revealedFactIds, transcript, playerMessage, coveredTopics,
                playerActionDirective, witnessClaimDirective, mustDeliverLines, isMajorNewsReaction,
                s.transcript, s.memory, s.volunteer, s.revealedLimit, s.revealedChars, s.coveredLimit
            )
            if (SentencePieceTokenEstimator.countTokens(last) <= maxTokenBudget) return last
        }
        return last
    }

    private fun compactSnippet(text: String, maxChars: Int): String {
        if (maxChars == Int.MAX_VALUE || text.length <= maxChars) return text
        val cut = text.take(maxChars)
        val sp = cut.lastIndexOf(' ')
        return (if (sp > maxChars / 2) cut.take(sp) else cut).trimEnd() + "…"
    }

    private fun assembleConversationTurnPrompt(
        card: NpcConversationCard,
        revealedFactIds: Set<String>,
        transcript: List<String>,
        playerMessage: String,
        coveredTopics: List<String>,
        playerActionDirective: String,
        witnessClaimDirective: String,
        mustDeliverLines: List<String>,
        isMajorNewsReaction: Boolean,
        transcriptLimit: Int,
        memoryLimit: Int,
        includeVolunteer: Boolean,
        revealedLimit: Int,
        revealedMaxChars: Int,
        coveredLimit: Int
    ): String {
        val revealedLines = card.knows
            .filter { it.id in revealedFactIds }
            .map { compactSnippet(it.text.trimEnd('.'), revealedMaxChars) }
            .let { if (revealedLimit == Int.MAX_VALUE) it else it.takeLast(revealedLimit) }
        val coveredPicked = if (coveredLimit == Int.MAX_VALUE) coveredTopics else coveredTopics.takeLast(coveredLimit)
        val directives = assembleNpcTurnDirectives(
            card = card,
            playerActionDirective = playerActionDirective,
            witnessClaimDirective = witnessClaimDirective,
            mustDeliverLines = mustDeliverLines,
            isMajorNewsReaction = isMajorNewsReaction
        )
        val hasHighPriorityDirective = mustDeliverLines.isNotEmpty() ||
            (isMajorNewsReaction && card.activeTurnReaction.isNotBlank()) ||
            card.claimCheckLine.isNotBlank()

        val attLabel = NoteFormat.attitudeLabel(card.relationshipScore)
        val statusLine = if (card.currentMood.isNotBlank()) {
            "MOOD: ${card.currentMood} | RELATIONSHIP: ${card.relationshipScore} ($attLabel)"
        } else {
            "RELATIONSHIP: ${card.relationshipScore} ($attLabel)"
        }
        val contextLines = buildList {
            add(statusLine)
            if (revealedLines.isNotEmpty()) {
                add("REVEALED (already told): ${revealedLines.joinToString("; ")}")
            } else if (coveredPicked.isNotEmpty()) {
                add("COVERED TOPICS (pivot or escalate): ${coveredPicked.joinToString(", ")}")
            }
            if (includeVolunteer && !hasHighPriorityDirective && card.unrevealedVolunteerTopics.isNotEmpty()) {
                add("CAN VOLUNTEER: ${card.unrevealedVolunteerTopics.joinToString(" | ")}")
            }
            val memPicked = card.relevantTopicMemories.take(memoryLimit.coerceAtLeast(0))
            if (memPicked.isNotEmpty()) {
                add("RELEVANT MEMORY:\n" + memPicked.joinToString("\n") { "- $it" })
            }
        }.joinToString("\n")

        val recentTranscript = if (transcript.isEmpty()) {
            "(Conversation just started)"
        } else {
            transcript.takeLast(transcriptLimit.coerceAtLeast(1)).joinToString("\n")
        }
        val focusBlock = if (directives.isNotEmpty()) {
            "\n\nTURN FOCUS:\n" + directives.joinToString("\n") { "- $it" }
        } else ""

        return """$contextLines
TRANSCRIPT:
$recentTranscript$focusBlock

PLAYER: $playerMessage"""
    }

    /**
     * Unified entry point for all 3 conversation-starting paths.
     */
    suspend fun enterConversation(
        repo: StoryRepository,
        campaignId: String,
        npcId: String,
        approachNarration: String? = null,
        sheet: CharacterSheet? = null,
        wokenFromSleep: Boolean = false,
        llmGenerate: (suspend (systemPrompt: String, userPrompt: String) -> String)? = null
    ): ConversationEnterResult {
        val dao = repo
        val state = dao.getState(campaignId) ?: return ConversationEnterResult(false)
        val preFlagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val npc = dao.getNpcs(campaignId).firstOrNull {
            it.id == npcId &&
                it.isPresentAndTalkable() &&
                !TieredMapEngine.isNpcInTransit(preFlagsObj, it.id) &&
                (it.lastSeenLocationId.ifBlank { it.homeLocationId }) == state.currentLocationId
        } ?: return ConversationEnterResult(false)

        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val knownRevealed = NestedFlagsCodec.getNpcRevealedFacts(flagsObj, npc.id)
        val isCompanion = npc.role.contains("companion", ignoreCase = true)
        val actuallyWoken = !isCompanion &&
            (wokenFromSleep || com.dmgallery.campfire.dnd.NpcRoutineEngine.isNpcCurrentlySleeping(flagsObj, npc, state.minuteOfDay))

        val existingEventsNow = dao.getEvents(campaignId)
        val presentIdsAtStart = dao.getNpcs(campaignId).filter {
            it.isPresentAndTalkable() &&
                (it.lastSeenLocationId.ifBlank { it.homeLocationId }) == state.currentLocationId
        }.map { it.id }.toSet()

        var convState = ConversationModeState(
            mode = ChatInteractionMode.CONVERSATION,
            activeNpcId = npc.id,
            activeNpcName = npc.name,
            transcript = emptyList(),
            revealedFacts = knownRevealed,
            noNewFactStreak = 0,
            lastConversationSummary = "",
            responsePairsCount = 0,
            tempAttitudeDelta = if (actuallyWoken) -1 else 0,
            tempMoodNote = if (actuallyWoken) "groggy and annoyed" else "",
            startedEventCount = existingEventsNow.size,
            startedAtDay = state.day,
            startedAtMinute = state.minuteOfDay,
            startedLastEventId = existingEventsNow.lastOrNull()?.id.orEmpty(),
            startedLocationId = state.currentLocationId,
            startedPresentNpcIds = presentIdsAtStart
        )

        var openingLine: String? = null
        var openingDebugPrompt = ""
        if (approachNarration != null && llmGenerate != null) {
            val curLoc = dao.getLocations(campaignId).firstOrNull { it.id == state.currentLocationId }
            val pois = ClueTracker.extractPointsOfInterest("Points of interest: ${curLoc?.pointsOfInterest.orEmpty()}")
            val cardNpc = applyTemporaryWakeToNpc(npc, convState)
            val card = buildNpcCard(
                repo = repo,
                campaignId = campaignId,
                npc = cardNpc,
                locId = state.currentLocationId,
                locPois = pois,
                sheet = sheet,
                playerMessage = "",
                revealedFactIds = knownRevealed,
                activeTurnReaction = if (actuallyWoken) "You were just woken from sleep and feel groggy and annoyed." else ""
            )
            val sysPrompt = buildConversationSystemPrompt(card)
            val turnPrompt = buildConversationTurnPrompt(
                card = card,
                revealedFactIds = knownRevealed,
                transcript = emptyList(),
                playerMessage = "(You just approached the player to start talking. Say your opening line.)"
            )
            openingDebugPrompt = "=== SYSTEM PROMPT (CONVERSATION) ===\n$sysPrompt\n\n=== TURN PROMPT ===\n$turnPrompt"
            val raw = llmGenerate(sysPrompt, turnPrompt)
            val cleaned = sanitizeNpcDialogue(raw)
            if (cleaned.isNotBlank()) {
                openingLine = cleaned
                convState = convState.copy(transcript = listOf("${npc.name}: $cleaned"))
            }
        }

        repo.updateStateFlags(campaignId, createIfMissing = false) { stNow, flNow ->
            NestedFlagsCodec.setConversationState(flNow, convState)
            NestedFlagsCodec.clearLastGeneratedOptions(flNow)
            stNow
        }
        if (npc.metState != "MET") {
            dao.saveNpc(npc.copy(metState = "MET", lastSeenDay = state.day))
        }

        return ConversationEnterResult(
            entered = true,
            npcId = npc.id,
            npcName = npc.name,
            approachNarration = approachNarration,
            npcOpeningLine = openingLine,
            debugPrompt = openingDebugPrompt
        )
    }

    private fun applyTemporaryWakeToNpc(npc: NpcEntity, convState: ConversationModeState): NpcEntity {
        if (convState.tempAttitudeDelta == 0) return npc
        return npc.copy(
            attitude = (npc.attitude + convState.tempAttitudeDelta).coerceIn(-3, 3)
        )
    }

    private fun mergeRoutineAndWakeReaction(
        flagsObj: JSONObject,
        npc: NpcEntity,
        minuteOfDay: Int,
        convState: ConversationModeState,
        existingReaction: String
    ): String {
        val parts = mutableListOf<String>()
        if (existingReaction.isNotBlank()) parts.add(existingReaction)
        val routineLine = com.dmgallery.campfire.dnd.NpcRoutineEngine.formatRoutineContextLineForNpc(flagsObj, npc, minuteOfDay)
        if (routineLine.isNotBlank()) parts.add("Current time & schedule: $routineLine.")
        if (convState.tempMoodNote.isNotBlank()) parts.add("Temporary state: You were just woken from sleep and feel ${convState.tempMoodNote}.")
        return parts.joinToString(" ")
    }

    private val LEADING_ROUTING_WRAPPER_REGEX = Regex(
        """^\s*(?:go\s+and\s+|go\s+)?(?:speak\s+(?:with|to)|talk\s+(?:with|to)|chat\s+(?:with|to)|ask|approach|address|greet)\s+[^"“”]+?["“](.+?)["”]\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val LEADING_ROUTING_UNQUOTED_REGEX = Regex(
        """^\s*(?:go\s+and\s+|go\s+)?(?:speak\s+(?:with|to)|talk\s+(?:with|to)|chat\s+(?:with|to)|ask)\s+([A-Za-zÀ-ÿ'\-\s]{2,40}?)\s*[:,]\s*(.+)$""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Strips leading routing wrappers like `speak with jakub "how much is a dagger?"`
     * down to the spoken payload `"how much is a dagger?"`.
     * Pure approach commands like `"speak with jakub"` are returned unchanged.
     */
    fun stripLeadingRoutingWrapper(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) return trimmed
        LEADING_ROUTING_WRAPPER_REGEX.find(trimmed)?.let { m ->
            val inner = m.groupValues[1].trim()
            if (inner.isNotBlank()) return inner
        }
        LEADING_ROUTING_UNQUOTED_REGEX.find(trimmed)?.let { m ->
            val inner = m.groupValues[2].trim()
            if (inner.isNotBlank()) return inner
        }
        return trimmed
    }

    private suspend fun generateGuardedNpcReply(
        repo: StoryRepository,
        campaignId: String,
        effectiveNpc: NpcEntity,
        currentLocationId: String,
        card: NpcConversationCard,
        convState: ConversationModeState,
        eligibleNewFacts: List<NpcFact>,
        mustDeliverLines: List<String>,
        sysPrompt: String,
        turnPrompt: String,
        llmGenerate: suspend (systemPrompt: String, userPrompt: String) -> String
    ): Pair<String, Triple<List<NpcEntity>, List<String>, Pair<SecretIndex, Set<String>>>> {
        var rawReply = llmGenerate(sysPrompt, turnPrompt)
        val allNpcsInCamp = repo.getNpcs(campaignId)
        val absentNames = allNpcsInCamp.filter {
            it.id != effectiveNpc.id && (it.lastSeenLocationId.ifBlank { it.homeLocationId }) != currentLocationId
        }.map { it.name }
        val priorNpcReplies = convState.transcript
            .filter { it.startsWith("${effectiveNpc.name}:") }
            .map { it.removePrefix("${effectiveNpc.name}:").trim() }
            .filter { it.isNotBlank() }

        val pointsAtAbsent = absentNames.any { absName ->
            val surname = absName.split(" ").lastOrNull().orEmpty()
            Regex("\\b(points?\\s+at|gestures?\\s+(?:at|toward)|nods?\\s+toward|looks?\\s+over\\s+at)\\s+[^.]{0,30}\\b(${Regex.escape(absName)}|${if (surname.length >= 4) Regex.escape(surname) else absName})\\b", RegexOption.IGNORE_CASE)
                .containsMatchIn(rawReply)
        }
        val sanitizedFirst = sanitizeNpcDialogue(rawReply)
        val bareIdkOrFiller = Regex(
            "^\\s*(?:I\\s+don'?t\\s+know|I\\s+can'?t\\s+say|I\\s+have\\s+no\\s+idea|Nothing\\s+else|Is\\s+there\\s+anything\\s+else|Anything\\s+else\\s+I\\s+can\\s+help\\s+with)[.!?]*\\s*$",
            RegexOption.IGNORE_CASE
        ).matches(sanitizedFirst) ||
            Regex("\\b(anything\\s+else\\s+I\\s+can\\s+help\\s+with|how\\s+else\\s+may\\s+I\\s+assist)\\b", RegexOption.IGNORE_CASE).containsMatchIn(sanitizedFirst)
        val repeatedFirst = isVerbatimOrPrefixRepeat(sanitizedFirst, priorNpcReplies)
        val missingRequiredHandoff = eligibleNewFacts.any { f ->
            f.allItemsToHandOver().isNotEmpty() && !replyMentionsFactOrItem(sanitizedFirst, f)
        }
        val secretIndex = SecretIndex(
            PlayerSafeView.secretStringsForCampaign(
                entries = repo.getKbEntries(campaignId),
                unfoundClues = repo.getClues(campaignId).filter { !it.found }
            )
        )
        val allowedConvTerms = buildSet {
            add(effectiveNpc.name.lowercase())
            add(card.oneLineDescription.lowercase())
            card.knows.forEach { add(it.text.lowercase()) }
            mustDeliverLines.forEach { add(it.lowercase()) }
        }
        val secretLeak1 = secretIndex.findLeakedSnippets(sanitizedFirst, allowedConvTerms)

        if (pointsAtAbsent || bareIdkOrFiller || repeatedFirst || missingRequiredHandoff || secretLeak1.isNotEmpty()) {
            val correctionReasons = buildList {
                if (repeatedFirst) add("Your last reply echoed earlier wording. Write a fresh 2-4 sentence reply to their latest remark in new words.")
                if (missingRequiredHandoff) add("Say plainly what you are revealing or handing over (${mustDeliverLines.joinToString("; ")}).")
                if (pointsAtAbsent) add("Gesture only toward people who are in this room.")
                if (bareIdkOrFiller) add("Answer in character with something specific to the scene.")
                if (secretLeak1.isNotEmpty()) add("Steer the conversation to what you openly know, in character.")
            }.joinToString(" ")
            rawReply = llmGenerate(
                sysPrompt,
                "$turnPrompt\n\nCORRECTION: Answer strictly in ${effectiveNpc.name}'s distinct voice (2-4 spoken sentences). $correctionReasons"
            )
        }
        return rawReply to Triple(allNpcsInCamp, priorNpcReplies, secretIndex to allowedConvTerms)
    }

    private fun applyPriceInquiryPostCheck(
        reply: String,
        priceInquiryResult: com.dmgallery.campfire.dnd.CommerceActionResolver.PriceInquiryResult
    ): String {
        return when (priceInquiryResult) {
            is com.dmgallery.campfire.dnd.CommerceActionResolver.PriceInquiryResult.ExactPriceHit -> {
                if (!com.dmgallery.campfire.dnd.CommerceActionResolver.matchesExactPricePostCheck(reply, priceInquiryResult)) {
                    "${reply.trim()} ${priceInquiryResult.itemName} is ${priceInquiryResult.formattedPrice}.".trim()
                } else reply
            }
            is com.dmgallery.campfire.dnd.CommerceActionResolver.PriceInquiryResult.NotSold -> {
                val hasRefusal = Regex("\\b(don'?t|do\\s+not|no\\s+|none|never|not\\s+(?:carry|sell|stock|have))\\b", RegexOption.IGNORE_CASE)
                    .containsMatchIn(reply)
                if (!hasRefusal) "I don't carry ${priceInquiryResult.requestedItem}." else reply
            }
            is com.dmgallery.campfire.dnd.CommerceActionResolver.PriceInquiryResult.ServiceRefused -> {
                val hasFriendlyCatalog = Regex("\\b\\d+\\s+(?:gold|gp|coin|coins|crown|crowns|silver|copper|credit|credits)\\b", RegexOption.IGNORE_CASE)
                    .containsMatchIn(reply)
                if (hasFriendlyCatalog) "I'm not selling anything to you. Take your coin elsewhere." else reply
            }
            else -> reply
        }
    }

    private data class ConvQuestCommercePrecheck(
        val disambiguationResult: ConversationTurnResult? = null,
        val guaranteedQuestPitch: String = "",
        val questConfirmationBadge: String = "",
        val questMustDeliverNote: String = "",
        val questHandled: Boolean = false,
        val commerceHandled: Boolean = false,
        val commerceMustDeliverNote: String = "",
        val commerceBadge: String = "",
        val wareCatalogMustDeliverNote: String = "",
        val wareCatalogBadge: String = "",
        val isWareInquiry: Boolean = false,
        val priceInquiryResult: com.dmgallery.campfire.dnd.CommerceActionResolver.PriceInquiryResult =
            com.dmgallery.campfire.dnd.CommerceActionResolver.PriceInquiryResult.None,
        val updatedSheet: CharacterSheet? = null
    )

    private suspend fun resolveConversationQuestAndCommerce(
        repo: StoryRepository,
        campaignId: String,
        npc: NpcEntity,
        playerInput: String,
        convState: ConversationModeState,
        workingSheet: CharacterSheet?
    ): ConvQuestCommercePrecheck {
        val questRoute = com.dmgallery.campfire.dnd.QuestOfferRouter.route(
            repo = repo,
            campaignId = campaignId,
            playerInput = playerInput,
            scopedNpcId = npc.id,
            recentTranscript = convState.transcript
        )
        if (questRoute.handled && questRoute.ambiguousCandidates.isNotEmpty()) {
            return ConvQuestCommercePrecheck(
                disambiguationResult = ConversationTurnResult(
                    speakerName = npc.name,
                    replyText = questRoute.outcomeForNarrator,
                    endedConversation = false,
                    activeConversationNpcName = npc.name,
                    debugPrompt = "=== QUEST DISAMBIGUATION (0 LLM CALLS) ===\nCandidates: ${questRoute.ambiguousCandidates.joinToString(", ")}"
                )
            )
        }
        if (questRoute.handled) {
            return ConvQuestCommercePrecheck(
                guaranteedQuestPitch = questRoute.guaranteedPitchLine,
                questConfirmationBadge = questRoute.confirmationBadge,
                questMustDeliverNote = questRoute.outcomeForNarrator,
                questHandled = true,
                updatedSheet = workingSheet
            )
        }
        val convSnapshot = repo.buildDmStateSnapshot(campaignId, sheetOverride = workingSheet)
        val commerceAttempt = com.dmgallery.campfire.dnd.CommerceActionResolver.tryResolve(
            repo = repo,
            campaignId = campaignId,
            playerInput = playerInput,
            snapshot = convSnapshot,
            scopedMerchantNpcId = npc.id,
            recentConversationLines = convState.transcript
        )
        if (commerceAttempt.handled) {
            return ConvQuestCommercePrecheck(
                commerceHandled = true,
                commerceMustDeliverNote = commerceAttempt.outcomeForNarrator,
                commerceBadge = commerceAttempt.confirmationBadge,
                updatedSheet = commerceAttempt.resolved?.updatedSheet ?: workingSheet
            )
        }
        val npcShop = convSnapshot.presentShops.firstOrNull { it.keeperNpcId == npc.id }
        val inquiry = com.dmgallery.campfire.dnd.CommerceActionResolver.resolveCatalogOrPriceInquiry(
            playerInput = playerInput,
            shop = npcShop,
            currencySingular = convSnapshot.currencySingular,
            currencyPlural = convSnapshot.currencyPlural
        )
        if (inquiry !is com.dmgallery.campfire.dnd.CommerceActionResolver.PriceInquiryResult.None) {
            return when (inquiry) {
                is com.dmgallery.campfire.dnd.CommerceActionResolver.PriceInquiryResult.GeneralCatalog -> ConvQuestCommercePrecheck(
                    wareCatalogMustDeliverNote = "Give a brief 1-2 sentence in-character intro to your wares at ${inquiry.shopName}. Do NOT list all items or prices in prose; the catalog card below displays them.",
                    wareCatalogBadge = "[Catalog — ${inquiry.shopName}: ${inquiry.listing}]",
                    isWareInquiry = true,
                    priceInquiryResult = inquiry,
                    updatedSheet = workingSheet
                )
                is com.dmgallery.campfire.dnd.CommerceActionResolver.PriceInquiryResult.ExactPriceHit -> ConvQuestCommercePrecheck(
                    wareCatalogMustDeliverNote = "State plainly in character that ${inquiry.itemName} costs ${inquiry.formattedPrice}. Do NOT list your whole catalog.",
                    wareCatalogBadge = "",
                    isWareInquiry = true,
                    priceInquiryResult = inquiry,
                    updatedSheet = workingSheet
                )
                is com.dmgallery.campfire.dnd.CommerceActionResolver.PriceInquiryResult.NotSold -> ConvQuestCommercePrecheck(
                    wareCatalogMustDeliverNote = "State plainly in character that you do not carry ${inquiry.requestedItem}. Do NOT invent a price or offer a substitute price.",
                    wareCatalogBadge = "",
                    isWareInquiry = true,
                    priceInquiryResult = inquiry,
                    updatedSheet = workingSheet
                )
                is com.dmgallery.campfire.dnd.CommerceActionResolver.PriceInquiryResult.ServiceRefused -> ConvQuestCommercePrecheck(
                    wareCatalogMustDeliverNote = "Refuse to trade or quote prices plainly because of your hostility. Do NOT list any wares or prices.",
                    wareCatalogBadge = "",
                    isWareInquiry = true,
                    priceInquiryResult = inquiry,
                    updatedSheet = workingSheet
                )
                is com.dmgallery.campfire.dnd.CommerceActionResolver.PriceInquiryResult.NotAMerchant -> ConvQuestCommercePrecheck(
                    wareCatalogMustDeliverNote = "State plainly in character that you are not a merchant and have nothing for sale.",
                    wareCatalogBadge = "",
                    isWareInquiry = true,
                    priceInquiryResult = inquiry,
                    updatedSheet = workingSheet
                )
                else -> ConvQuestCommercePrecheck(updatedSheet = workingSheet)
            }
        }
        return ConvQuestCommercePrecheck(updatedSheet = workingSheet)
    }

    /**
     * Handles a live turn while mode == CONVERSATION.
     */
    suspend fun handleConversationTurn(
        repo: StoryRepository,
        campaignId: String,
        playerInput: String,
        sheet: CharacterSheet? = null,
        rollResolution: NpcFactRollResolution? = null,
        llmGenerate: suspend (systemPrompt: String, userPrompt: String) -> String,
        llmSummarize: (suspend (systemPrompt: String, userPrompt: String) -> String)? = null
    ): ConversationTurnResult {
        val dao = repo
        val state = dao.getState(campaignId) ?: return ConversationTurnResult(null, "No active campaign.")
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val convState = NestedFlagsCodec.getConversationState(flagsObj)
        val npcId = convState.activeNpcId
            ?: return ConversationTurnResult(null, "No active conversation.")
        val npc = dao.getNpcs(campaignId).firstOrNull {
            it.id == npcId &&
                it.isPresentAndTalkable() &&
                !TieredMapEngine.isNpcInTransit(flagsObj, it.id) &&
                (it.lastSeenLocationId.ifBlank { it.homeLocationId }) == state.currentLocationId
        }
        if (npc == null) {
            val summary = exitConversation(repo, campaignId, llmSummarize)
            return ConversationTurnResult(
                speakerName = null,
                replyText = "The conversation ends.",
                endedConversation = true,
                summaryForDm = summary,
                activeConversationNpcName = null
            )
        }

        // Ending Way 2: Player goodbye / walk away phrase
        if (isPlayerExitPhrase(playerInput)) {
            val summary = exitConversation(repo, campaignId, llmSummarize)
            return ConversationTurnResult(
                speakerName = null,
                replyText = "You end the conversation with ${npc.name}.",
                endedConversation = true,
                endNotice = "You step away from ${npc.name}.",
                summaryForDm = summary,
                activeConversationNpcName = null
            )
        }

        // Active-episode deterministic keyword rule (e.g. asking this NPC for a key).
        // Conversation input bypasses TurnEngine, so evaluate it here against only the active NPC.
        val activeEpisodeNow = NestedFlagsCodec.getActiveEpisode(flagsObj)
        if (activeEpisodeNow != null && !activeEpisodeNow.completed) {
            val matchedKw = EpisodeRunner.findMatchingKeywordRule(
                repo = repo,
                campaignId = campaignId,
                rawText = playerInput,
                presentNpcs = listOf(npc),
                sheet = sheet
            )
            if (matchedKw != null) {
                val kwRes = EpisodeRunner.dispatch(
                    repo = repo,
                    campaignId = campaignId,
                    event = EpisodeEvent.PlayerAction(
                        actionTag = matchedKw.rule.triggerFilter,
                        targetSlot = matchedKw.resolvedTargetSlot,
                        rawText = playerInput,
                        matchedRuleId = matchedKw.rule.ruleId
                    ),
                    sheet = sheet
                )
                if (matchedKw.rule.ruleId in kwRes.firedRuleIds) {
                    val summary = EpisodeRunner.summarizeKeywordRuleEffects(matchedKw.rule, activeEpisodeNow)
                    val exitSummary = exitConversation(repo, campaignId, null)
                    return ConversationTurnResult(
                        speakerName = npc.name,
                        replyText = summary,
                        endedConversation = true,
                        endNotice = null,
                        summaryForDm = exitSummary.ifBlank { summary },
                        activeConversationNpcName = null,
                        debugPrompt = "=== EPISODE KEYWORD RULE (${matchedKw.rule.ruleId}, 0 LLM CALLS) ===\nNPC: ${npc.name}\nAction: $playerInput"
                    )
                }
            }
        } else {
            val matchedSeason = SeasonEngine.findMatchingSeasonLeadAtLocation(
                repo = repo,
                campaignId = campaignId,
                locationId = state.currentLocationId,
                actionText = playerInput
            )
            if (matchedSeason != null) {
                val exitSummary = exitConversation(repo, campaignId, null)
                val startOutcome = SeasonEngine.activateSeasonLead(
                    repo = repo,
                    campaignId = campaignId,
                    seasonId = matchedSeason.seasonId
                )
                if (startOutcome != null) {
                    val replyText = if (startOutcome.awaitingConfirmation) {
                        startOutcome.confirmationPrompt
                    } else {
                        val skel = startOutcome.startedRuntime?.skeletonId?.let { BuiltInEpisodeSkeletons.byId(it) }
                        startOutcome.startedRuntime?.filledTexts?.get(skel?.hookField?.id)
                            ?.takeIf { it.length >= 12 }
                            ?: "You commit to following the lead right away."
                    }
                    return ConversationTurnResult(
                        speakerName = null,
                        replyText = replyText,
                        endedConversation = true,
                        endNotice = null,
                        summaryForDm = exitSummary.ifBlank { replyText },
                        activeConversationNpcName = null,
                        debugPrompt = "=== LEAD ACTIVATION FROM CONVERSATION (0 LLM CALLS) ===\nNPC: ${npc.name}\nAction: $playerInput"
                    )
                }
            }
        }

        val playerInput = stripLeadingRoutingWrapper(playerInput)
        val isFirstReply = convState.transcript.isEmpty()
        val pureApproach = isFirstReply && isPureApproachAction(playerInput)
        val effectivePlayerMsg = if (pureApproach) {
            "(A traveler just stepped up to speak with you. Greet them briefly in character.)"
        } else {
            playerInput
        }

        // Rapport progression, stateful reaction rules, disclosure/bluff check, refusal cooldown, & crew badge bonus
        var effectiveNpc = npc
        var workingSheet = sheet
        var activeTurnReaction = ""
        var claimCheckLine = ""
        val curTurn = state.minuteOfDay

        // Folded Phase A/B.1.1 fixes: in-conversation quest offer/accept/decline routing + atomic commerce bound to active NPC
        val qcPrecheck = if (!pureApproach) {
            resolveConversationQuestAndCommerce(repo, campaignId, npc, playerInput, convState, workingSheet)
        } else {
            ConvQuestCommercePrecheck(updatedSheet = workingSheet)
        }
        qcPrecheck.disambiguationResult?.let { return it }
        workingSheet = qcPrecheck.updatedSheet ?: workingSheet
        val guaranteedQuestPitch = qcPrecheck.guaranteedQuestPitch
        val questConfirmationBadge = qcPrecheck.questConfirmationBadge
        val questMustDeliverNote = qcPrecheck.questMustDeliverNote
        val questHandledThisTurn = qcPrecheck.questHandled
        val commerceHandledThisTurn = qcPrecheck.commerceHandled
        val commerceMustDeliverNote = qcPrecheck.commerceMustDeliverNote
        val commerceBadge = qcPrecheck.commerceBadge
        val wareCatalogMustDeliverNote = qcPrecheck.wareCatalogMustDeliverNote
        val wareCatalogBadge = qcPrecheck.wareCatalogBadge
        val isWareInquiryThisTurn = qcPrecheck.isWareInquiry
        val priceInquiryResult = qcPrecheck.priceInquiryResult
        val allCluesNow = dao.getClues(campaignId)
        val claimEval = if (!pureApproach) {
            PlayerInputRouter.evaluateClueClaims(playerInput, allCluesNow)
        } else {
            ClueClaimEvaluation()
        }

        // Check active NPC refusal cooldown BEFORE making any LLM call
        val refusalUntil = NestedFlagsCodec.getNpcRefusalUntilTurn(flagsObj, npc.id)
        val isApology = Regex("\\b(sorry|apologize|apologies|forgive|pardon|my\\s+mistake|didn'?t\\s+mean)\\b", RegexOption.IGNORE_CASE)
            .containsMatchIn(playerInput)
        if (curTurn < refusalUntil) {
            if (claimEval.verifiedFoundClues.isEmpty() && !isApology) {
                val summary = exitConversation(repo, campaignId, null)
                val turnsLeft = (refusalUntil - curTurn).coerceAtLeast(1)
                val baseBrushOff = "${npc.name} turns away and refuses to speak with you right now (cooldown: $turnsLeft more exploration turn${if (turnsLeft == 1) "" else "s"}, or return with hard evidence or an apology)."
                return ConversationTurnResult(
                    speakerName = null,
                    replyText = baseBrushOff,
                    endedConversation = true,
                    endNotice = baseBrushOff,
                    summaryForDm = summary,
                    activeConversationNpcName = null,
                    debugPrompt = "=== TEMPLATE (REFUSAL COOLDOWN, 0 LLM CALLS) ===\nNPC: ${npc.name}\nCooldown until turn: $refusalUntil (current: $curTurn)"
                )
            } else {
                // Presenting a real FOUND clue or apologizing clears the refusal cooldown!
                NestedFlagsCodec.setNpcRefusalUntilTurn(flagsObj, npc.id, 0)
                if (isApology) {
                    activeTurnReaction = "The traveler apologized—reluctantly hear them out, still guarded."
                }
                repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))
            }
        }

        val profile = NestedFlagsCodec.getNpcProfile(flagsObj, npc.id)
        val triggeredReactions = NestedFlagsCodec.getNpcTriggeredReactions(flagsObj, npc.id)

        var isMajorNewsReaction = false
        var pressedTopicKey: String? = null
        var updatedPressCount = 0
        var endedByPressEscalation = false
        var playerActionDirective = ""
        var witnessClaimDirective = ""

        if (!pureApproach) {
            val lowerIn = playerInput.lowercase()
            var attDelta = 0
            val isHostile = PlayerInputRouter.isInformalFaceToFaceAccusation(lowerIn, npc)
            val isBluntRude = BLUNT_RUDE_REGEX.containsMatchIn(lowerIn)
            val respectsBluntness = npc.role.contains("Engineer", ignoreCase = true) || npc.role.contains("Sergeant", ignoreCase = true) || npc.role.contains("Warchief", ignoreCase = true)

            playerActionDirective = detectPlayerActionDirective(playerInput, sheet)
            witnessClaimDirective = buildWitnessClaimDirective(flagsObj, npc.id, playerInput)

            // 0. Bluff vs. Verified Disclosure check (engine owns truth; model never accepts unfound claims)
            if (claimEval.unbackedBluffClues.isNotEmpty()) {
                val bluffTitles = claimEval.unbackedBluffClues.joinToString(", ") { "'${it.title}'" }
                claimCheckLine = "Player claimed $bluffTitles, which is NOT FOUND (unbacked bluff or guess). Call their bluff: ask where their proof is, or brush it off."
            }
            if (claimEval.verifiedFoundClues.isNotEmpty()) {
                val discEffect = PlayerInputRouter.applyVerifiedDisclosures(
                    repo = repo,
                    campaignId = campaignId,
                    flagsObj = flagsObj,
                    npc = npc,
                    profile = profile,
                    verifiedClues = claimEval.verifiedFoundClues,
                    currentTurn = curTurn
                )
                attDelta += discEffect.attitudeDelta
                if (discEffect.reactionDirective.isNotBlank()) {
                    activeTurnReaction = discEffect.reactionDirective
                }
            }

            // 1. Evaluate authored stateful NPC reactions (e.g. breaking news of a death, or pressing sensitive keywords)
            val matchedReaction = profile?.reactions?.firstOrNull { r ->
                r.id !in triggeredReactions && r.matches(playerInput)
            }
            if (matchedReaction != null) {
                triggeredReactions.add(matchedReaction.id)
                NestedFlagsCodec.setNpcTriggeredReactions(flagsObj, npc.id, triggeredReactions)
                if (matchedReaction.newMood.isNotBlank()) {
                    NestedFlagsCodec.setNpcMood(flagsObj, npc.id, matchedReaction.newMood)
                }
                attDelta += matchedReaction.attitudeDelta
                if (activeTurnReaction.isBlank()) {
                    activeTurnReaction = matchedReaction.reactionDirective
                }
                isMajorNewsReaction = isMajorNewsReactionRule(matchedReaction, playerInput)
                repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))
            }

            // 1b. Generic Repeated-Topic Press Escalation (works for ANY NPC & ANY topic in ANY theme)
            val candidateTopic = TopicSemanticMatcher.extractCanonicalTopic(playerInput)
            if (candidateTopic != null && !isHostile) {
                pressedTopicKey = candidateTopic
                updatedPressCount = (convState.pressedTopicCounts[candidateTopic] ?: 0) + 1
                val gatedNow = NestedFlagsCodec.getNpcGatedFacts(flagsObj, npc.id)
                val foundClueIdsNow = allCluesNow.filter { it.found }.flatMap { c ->
                    listOf(c.id, c.rosterId, c.rosterId.substringBefore("_"), c.route.removePrefix("GROUP:"))
                }.filter { it.isNotBlank() }.toSet()
                val hasUnrevealedFactForTopic = gatedNow.any { gf ->
                    gf.id !in convState.revealedFacts &&
                        gf.revealCondition != null &&
                        gf.revealCondition.isMet(npc.attitude, foundClueIdsNow, playerInput)
                }
                if (!hasUnrevealedFactForTopic && updatedPressCount == 2) {
                    attDelta -= 1
                    NestedFlagsCodec.setNpcMood(flagsObj, npc.id, "annoyed and defensive")
                    val esc2 = "The traveler is pressing you a 2nd time on '$candidateTopic'. Show visible annoyance, give a sharper new angle or reason, and warn them to drop it."
                    activeTurnReaction = if (activeTurnReaction.isBlank()) esc2 else "$activeTurnReaction $esc2"
                } else if (!hasUnrevealedFactForTopic && updatedPressCount >= 3) {
                    attDelta -= 1
                    NestedFlagsCodec.setNpcMood(flagsObj, npc.id, "fed up and cutting this short")
                    val esc3 = "The traveler has pressed you 3 times on '$candidateTopic'. You have had enough—deliver a sharp, fresh final refusal and end the conversation."
                    activeTurnReaction = if (activeTurnReaction.isBlank()) esc3 else "$activeTurnReaction $esc3"
                    endedByPressEscalation = true
                }
            }

            // 2. General rapport / hostility / bluntness + Softened Hostility (warn first, then 3-turn cooldown)
            if (isHostile) {
                attDelta -= 1
                val prevWarnings = NestedFlagsCodec.getNpcHostilityWarnings(flagsObj, npc.id)
                NestedFlagsCodec.setNpcHostilityWarnings(flagsObj, npc.id, prevWarnings + 1)
                // Informal accusation to culprit/rival also triggers their tamper rule if configured
                val accEffect = PlayerInputRouter.applyInformalAccusationTamper(
                    repo = repo,
                    campaignId = campaignId,
                    flagsObj = flagsObj,
                    npc = npc,
                    profile = profile,
                    currentTurn = curTurn
                )
                if (prevWarnings == 0) {
                    val warnLine = "The traveler just pushed too hard—give them a sharp, clear in-character warning that one more hostile accusation or insult will end the conversation."
                    activeTurnReaction = if (activeTurnReaction.isBlank()) (accEffect.ifBlank { warnLine }) else "$activeTurnReaction $warnLine"
                } else {
                    if (activeTurnReaction.isBlank()) {
                        activeTurnReaction = accEffect.ifBlank {
                            "The traveler ignored your warning and accused or insulted you again—push back sharply in character and cut them off."
                        }
                    }
                    NestedFlagsCodec.setNpcRefusalUntilTurn(flagsObj, npc.id, curTurn + 3)
                }
            } else if (isBluntRude) {
                if (!respectsBluntness) {
                    attDelta -= 1
                    val prevWarnings = NestedFlagsCodec.getNpcHostilityWarnings(flagsObj, npc.id)
                    NestedFlagsCodec.setNpcHostilityWarnings(flagsObj, npc.id, prevWarnings + 1)
                    if (prevWarnings >= 1) {
                        NestedFlagsCodec.setNpcRefusalUntilTurn(flagsObj, npc.id, curTurn + 3)
                    }
                }
                if (activeTurnReaction.isBlank()) {
                    activeTurnReaction = if (respectsBluntness) {
                        "The traveler is being blunt—match their gruff directness without flinching."
                    } else if (NestedFlagsCodec.getNpcHostilityWarnings(flagsObj, npc.id) <= 1) {
                        "The traveler is speaking rudely—warn them sharply in character to watch their tone if they want your cooperation."
                    } else {
                        "The traveler kept being rude after your warning—push back with pride and cut them off."
                    }
                }
            }

            if (attDelta != 0) {
                val clamped = attDelta.coerceIn(-3, 3)
                repo.recordConsequenceEvent(
                    campaignId = campaignId,
                    spec = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceSpec(
                        type = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.SOCIAL_SHIFT,
                        summary = "Conversation with ${npc.name} shifted their attitude (${if (clamped > 0) "+$clamped" else "$clamped"}).",
                        targetNpcId = npc.id,
                        explicitTargetAttitudeDelta = clamped,
                        allowWitnesses = false,
                        countAsFriction = clamped <= -2
                    )
                )
                effectiveNpc = dao.getNpcs(campaignId).firstOrNull { it.id == npc.id } ?: npc
            }

            val updatedConvSnapshot = NestedFlagsCodec.getConversationState(flagsObj)
            val updatedWarningsSnapshot = NestedFlagsCodec.getNpcHostilityWarnings(flagsObj, effectiveNpc.id)
            repo.updateStateFlags(campaignId, createIfMissing = false) { latestSt, flNow ->
                NestedFlagsCodec.setConversationState(flNow, updatedConvSnapshot)
                NestedFlagsCodec.setNpcHostilityWarnings(flNow, effectiveNpc.id, updatedWarningsSnapshot)
                latestSt
            }
        }

        // Update ONLY this NPC's isolated subjective memory (never mutates world state or canonical KB lore)
        run {
            val allNpcsNow = dao.getNpcs(campaignId)
            val profilesNow = allNpcsNow.mapNotNull { n ->
                NestedFlagsCodec.getNpcProfile(flagsObj, n.id)?.let { n.id to it }
            }.toMap()
            val worldCatNow = NpcMemoryEngine.buildWorldCatalog(
                npcs = allNpcsNow,
                locations = dao.getLocations(campaignId),
                factions = dao.getFactions(campaignId),
                kbEntries = repo.getKbEntries(campaignId),
                npcProfiles = profilesNow,
                unfoundClues = allCluesNow.filter { !it.found }
            )
            val prevMem = NestedFlagsCodec.getNpcMemory(flagsObj, effectiveNpc.id)
            val badgeMentioned = !pureApproach && playerActionDirective.contains("badge", ignoreCase = true)
            val updatedMem = NpcMemoryEngine.observePlayerTurn(
                current = prevMem,
                npc = effectiveNpc,
                playerMessage = if (pureApproach) "" else playerInput,
                sheet = sheet,
                catalog = worldCatNow,
                badgeShown = badgeMentioned
            )
            if (updatedMem != prevMem) {
                NestedFlagsCodec.setNpcMemory(flagsObj, effectiveNpc.id, updatedMem)
                repo.updateStateFlags(campaignId, createIfMissing = false) { latestSt, flNow ->
                    NestedFlagsCodec.setNpcMemory(flNow, effectiveNpc.id, updatedMem)
                    latestSt
                }
            }
        }

        // Apply or check roll-gated facts before invoking the LLM (failed checks persist so NPC never re-offers)
        val allNpcGatedForRoll = NestedFlagsCodec.getNpcGatedFacts(flagsObj, effectiveNpc.id)
        if (rollResolution != null) {
            if (rollResolution.success) {
                NestedFlagsCodec.addNpcPassedRollGate(flagsObj, effectiveNpc.id, rollResolution.factId)
            } else {
                NestedFlagsCodec.addNpcFailedRollGate(flagsObj, effectiveNpc.id, rollResolution.factId)
                val failNote = "The player failed a ${rollResolution.skill} check (${rollResolution.total} vs DC ${rollResolution.dc}) pressing you — stay guarded and brush off the question without revealing your secret."
                activeTurnReaction = if (activeTurnReaction.isBlank()) failNote else "$activeTurnReaction $failNote"
            }
            repo.updateStateFlags(campaignId, createIfMissing = false) { latestSt, flNow ->
                if (rollResolution.success) {
                    NestedFlagsCodec.addNpcPassedRollGate(flNow, effectiveNpc.id, rollResolution.factId)
                } else {
                    NestedFlagsCodec.addNpcFailedRollGate(flNow, effectiveNpc.id, rollResolution.factId)
                }
                latestSt
            }
        } else if (!pureApproach && !TopicSemanticMatcher.isCasualGreeting(playerInput) && !TopicSemanticMatcher.isCasualOpenQuestion(playerInput)) {
            val foundClueIdsNow = buildSet {
                for (c in allCluesNow.filter { it.found }) {
                    if (c.id.isNotBlank()) add(c.id)
                    if (c.rosterId.isNotBlank()) {
                        add(c.rosterId)
                        val base = c.rosterId.substringBefore("_")
                        if (base.isNotBlank()) add(base)
                    }
                    if (c.route.startsWith("GROUP:", ignoreCase = true)) {
                        val grp = c.route.removePrefix("GROUP:").trim()
                        if (grp.isNotBlank()) add(grp)
                    }
                }
            }
            val passedRolls = NestedFlagsCodec.getNpcPassedRollGates(flagsObj, effectiveNpc.id)
            val failedRolls = NestedFlagsCodec.getNpcFailedRollGates(flagsObj, effectiveNpc.id)
            val pendingRollFact = allNpcGatedForRoll.firstOrNull { gf ->
                val cond = gf.revealCondition
                gf.id !in convState.revealedFacts &&
                    cond != null &&
                    cond.isReadyForRollGate(
                        attitude = effectiveNpc.attitude,
                        foundClueIds = foundClueIdsNow,
                        playerMessage = playerInput,
                        factId = gf.id,
                        passedRollFactIds = passedRolls,
                        failedRollFactIds = failedRolls
                    )
            }
            if (pendingRollFact?.revealCondition?.rollGate != null) {
                val rg = pendingRollFact.revealCondition.rollGate
                return ConversationTurnResult(
                    speakerName = effectiveNpc.name,
                    replyText = "",
                    activeConversationNpcName = effectiveNpc.name,
                    pendingRollGate = NpcFactRollRequest(
                        npcId = effectiveNpc.id,
                        npcName = effectiveNpc.name,
                        factId = pendingRollFact.id,
                        skill = rg.skill,
                        dc = rg.dc,
                        originalPlayerInput = playerInput,
                        reason = "Roll ${rg.skill} (DC ${rg.dc}) to press ${effectiveNpc.name}."
                    )
                )
            }
        }

        val curLoc = dao.getLocations(campaignId).firstOrNull { it.id == state.currentLocationId }
        val pois = ClueTracker.extractPointsOfInterest("Points of interest: ${curLoc?.pointsOfInterest.orEmpty()}")
        val cardNpc = applyTemporaryWakeToNpc(effectiveNpc, convState)
        val mergedTurnReaction = mergeRoutineAndWakeReaction(flagsObj, effectiveNpc, state.minuteOfDay, convState, activeTurnReaction)
        val card = buildNpcCard(
            repo = repo,
            campaignId = campaignId,
            npc = cardNpc,
            locId = state.currentLocationId,
            locPois = pois,
            sheet = workingSheet,
            playerMessage = if (pureApproach) "" else playerInput,
            revealedFactIds = convState.revealedFacts,
            activeTurnReaction = mergedTurnReaction,
            claimCheckLine = claimCheckLine,
            recentTranscript = convState.transcript
        )

        // Action intents inside conversation: trade / give / hand / use (Item 4)
        val tradeGiveRegex = Regex("\\b(trade|give|hand(?:\\s+over)?|offer|swap|slip|pass)\\b", RegexOption.IGNORE_CASE)
        val nonConvPhysicalRegex = Regex("\\b(search\\s+(?:the\\s+)?(?:room|office|desk|cabin|deck|area|around)|pry\\s+open|pick\\s+(?:the\\s+)?lock|climb\\s+(?:up|down|to)|crack\\s+(?:the\\s+)?(?:safe|dial|vault))\\b", RegexOption.IGNORE_CASE)
        if (!pureApproach && !commerceHandledThisTurn && nonConvPhysicalRegex.containsMatchIn(playerInput) && !tradeGiveRegex.containsMatchIn(playerInput)) {
            val msg = "You can't do that mid-conversation with ${effectiveNpc.name} — step away or leave the conversation first."
            return ConversationTurnResult(
                replyText = msg,
                endedConversation = false,
                activeConversationNpcName = effectiveNpc.name,
                speakerName = effectiveNpc.name
            )
        }

        val allNpcGatedFacts = NestedFlagsCodec.getNpcGatedFacts(flagsObj, effectiveNpc.id)
        var tradedGivenItemName: String? = null
        var tradedFact: NpcFact? = null
        var tradeActionNote = ""
        if (!pureApproach && !commerceHandledThisTurn && tradeGiveRegex.containsMatchIn(playerInput)) {
            val curSheet = repo.getCharacterSheet(campaignId) ?: sheet
            val lowerMsg = playerInput.lowercase()
            val offeredItem = curSheet?.inventory?.firstOrNull { inv ->
                val invLower = inv.name.lowercase()
                lowerMsg.contains(invLower) ||
                    invLower.split(Regex("[^a-z0-9]+")).any { tok -> tok.length >= 4 && Regex("\\b${Regex.escape(tok)}\\b").containsMatchIn(lowerMsg) }
            }
            val candidateTradeFact = allNpcGatedFacts.firstOrNull { gf ->
                gf.id !in convState.revealedFacts && (
                    (!gf.tradeItem.isNullOrBlank() && offeredItem != null && (
                        offeredItem.name.equals(gf.tradeItem, ignoreCase = true) ||
                            gf.tradeItem.lowercase().split(Regex("[^a-z0-9]+")).any { tok -> tok.length >= 4 && offeredItem.name.lowercase().contains(tok) }
                        )) ||
                        (gf.allItemsToHandOver().isNotEmpty() && offeredItem != null && gf.revealCondition != null &&
                            TopicSemanticMatcher.matchesTopic(offeredItem.name, gf.revealCondition.topicKeywords))
                    )
            }
            if (offeredItem != null && candidateTradeFact != null && curSheet != null) {
                val afterGive = curSheet.withoutItem(ItemEntry(offeredItem.name, 1))
                repo.saveCharacterSheet(campaignId, afterGive)
                tradedGivenItemName = offeredItem.name
                tradedFact = candidateTradeFact
                val recItems = candidateTradeFact.allItemsToHandOver().joinToString(" and ").ifBlank { "what you asked for" }
                tradeActionNote = "The traveler just handed you ${offeredItem.name} in trade. Accept it enthusiastically and hand over $recItems."
            } else if (offeredItem != null) {
                tradeActionNote = "The traveler offered ${offeredItem.name}, which you don't need — politely decline and keep the item in their hands."
            } else if (allNpcGatedFacts.any { !it.tradeItem.isNullOrBlank() && it.id !in convState.revealedFacts }) {
                val wanted = allNpcGatedFacts.first { !it.tradeItem.isNullOrBlank() && it.id !in convState.revealedFacts }.tradeItem
                tradeActionNote = "The traveler tried to trade, but they don't have $wanted on them — tell them they'll need to bring it first."
            }
        }
        val combinedActionDirective = listOf(playerActionDirective, tradeActionNote).filter { it.isNotBlank() }.joinToString(" ")

        // Identify gated facts legitimately eligible to be delivered this turn (NEVER on casual greetings or bare "did you see anything?")
        val isCasualInput = pureApproach || TopicSemanticMatcher.isCasualGreeting(playerInput) || TopicSemanticMatcher.isCasualOpenQuestion(playerInput)
        val isExplicitPress = Regex("\\b(press|insist|tell\\s+me\\s+the\\s+truth|stop\\s+hiding|out\\s+with\\s+it|i\\s+know\\s+you\\s+know|come\\s+clean)\\b", RegexOption.IGNORE_CASE).containsMatchIn(playerInput)
        val isAskingForJob = !pureApproach && card.hasUnofferedLead && (
            QUEST_ASK_REGEX.containsMatchIn(playerInput) ||
                TopicSemanticMatcher.matchesTopic(playerInput, QUEST_ASK_KEYWORDS)
            )
        val unofferedQuestFacts = if (isAskingForJob) {
            card.knows.filter { it.id.startsWith("QUEST_LEAD_") && it.id !in convState.revealedFacts }
        } else {
            emptyList()
        }
        val baseEligibleFacts = if (isCasualInput && tradedFact == null) {
            emptyList()
        } else {
            val fromCard = card.knows.filter { fact ->
                fact.id !in convState.revealedFacts &&
                    fact.revealCondition != null &&
                    (fact.revealCondition.topicKeywords.isEmpty() ||
                        TopicSemanticMatcher.matchesTopic(playerInput, fact.revealCondition.topicKeywords) ||
                        (isExplicitPress && updatedPressCount >= 1 && fact.revealCondition.isEligibleWithoutTopic(cardNpc.attitude, emptySet())))
            }
            if (tradedFact != null && fromCard.none { it.id == tradedFact.id }) {
                fromCard + tradedFact
            } else {
                fromCard
            }
        }
        val eligibleNewFacts = (baseEligibleFacts + unofferedQuestFacts).distinctBy { it.id }
        val briefingFact = card.knows.firstOrNull { it.id == "BRIEFING" }
        val isBriefingAsk = !pureApproach && briefingFact != null && Regex(
            "\\b(what'?s\\s+the\\s+plan|what\\s+is\\s+the\\s+plan|the\\s+plan\\s+again|remind\\s+me\\s+(?:of\\s+)?the\\s+plan|briefing|our\\s+plan|what\\s+are\\s+we\\s+doing|what'?s\\s+next|next\\s+step|mission\\s+brief)\\b",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(playerInput)
        val mustDeliverLines = buildList {
            if (commerceMustDeliverNote.isNotBlank()) add(commerceMustDeliverNote)
            if (wareCatalogMustDeliverNote.isNotBlank()) add(wareCatalogMustDeliverNote)
            if (guaranteedQuestPitch.isNotBlank()) add(guaranteedQuestPitch)
            else if (questMustDeliverNote.isNotBlank()) add(questMustDeliverNote)
            eligibleNewFacts.forEach { fact ->
                val items = fact.allItemsToHandOver()
                if (items.isNotEmpty()) {
                    add("${fact.text.trimEnd('.')} (Explicitly hand over ${items.joinToString(" and ")} and explain why.)")
                } else {
                    add(fact.text.trimEnd('.'))
                }
            }
            if (isBriefingAsk && briefingFact != null) add(briefingFact.text)
        }

        val sysPrompt = buildConversationSystemPrompt(card)
        val turnPrompt = buildConversationTurnPrompt(
            card = card,
            revealedFactIds = convState.revealedFacts,
            transcript = convState.transcript,
            playerMessage = effectivePlayerMsg,
            coveredTopics = convState.coveredTopics,
            playerActionDirective = combinedActionDirective,
            witnessClaimDirective = witnessClaimDirective,
            mustDeliverLines = mustDeliverLines,
            isMajorNewsReaction = isMajorNewsReaction
        )
        val fullDebugPrompt = "=== SYSTEM PROMPT (CONVERSATION) ===\n$sysPrompt\n\n=== TURN PROMPT ===\n$turnPrompt"

        val (rawReply, guardMeta) = generateGuardedNpcReply(
            repo = repo,
            campaignId = campaignId,
            effectiveNpc = effectiveNpc,
            currentLocationId = state.currentLocationId,
            card = card,
            convState = convState,
            eligibleNewFacts = eligibleNewFacts,
            mustDeliverLines = mustDeliverLines,
            sysPrompt = sysPrompt,
            turnPrompt = turnPrompt,
            llmGenerate = llmGenerate
        )
        val (allNpcsInCamp, priorNpcReplies, secretPair) = guardMeta
        val (secretIndex, allowedConvTerms) = secretPair

        // Never allow [[END]] on first reply, or while this NPC still has an unoffered job/quest lead
        val hasPendingQuestLead = card.hasUnofferedLead ||
            card.knows.any { it.id.startsWith("QUEST_LEAD_") && it.id !in convState.revealedFacts }
        val npcHasSpokenInThisConv = priorNpcReplies.isNotEmpty()
        val npcRequestedEnd = !hasPendingQuestLead && !isFirstReply && npcHasSpokenInThisConv && END_TAG_REGEX.containsMatchIn(rawReply)
        var cleanedReply = sanitizeNpcDialogue(rawReply)
            .ifBlank { "Say what's on your mind plainly—we don't have all night." }
        if (secretIndex.findLeakedSnippets(cleanedReply, allowedConvTerms).isNotEmpty()) {
            cleanedReply = "I've said all I mean to say on that matter—let's keep our minds on the work at hand."
        }

        // Deterministic anti-repeat enforcement: if retry STILL echoed earlier leading sentences or repeated verbatim, strip or escalate cleanly
        if (priorNpcReplies.isNotEmpty()) {
            val stripped = stripDuplicatedLeadingSentences(cleanedReply, priorNpcReplies)
            if (stripped != cleanedReply && stripped.length >= 16) {
                cleanedReply = stripped
            }
            if (isVerbatimOrPrefixRepeat(cleanedReply, priorNpcReplies)) {
                cleanedReply = buildNonRepeatingFallback(
                    topic = pressedTopicKey,
                    pressCount = updatedPressCount,
                    hasAction = playerActionDirective.isNotBlank(),
                    hasWitnessClaim = witnessClaimDirective.isNotBlank(),
                    isMajorNews = isMajorNewsReaction,
                    priorCount = priorNpcReplies.size
                )
            }
        }

        // Detect newly revealed facts & ensure dialogue ALWAYS matches any item handoff / quest / journal update
        val newlyRevealed = detectRevealedFacts(cleanedReply, card.knows, convState.revealedFacts).toMutableList()
        for (fact in eligibleNewFacts) {
            if (fact.id !in newlyRevealed) {
                newlyRevealed.add(fact.id)
            }
            val needsSpokenSync = (fact.id.startsWith("QUEST_LEAD_") || fact.allItemsToHandOver().isNotEmpty() || !fact.journalNote.isNullOrBlank() || !fact.questNextStep.isNullOrBlank()) &&
                !replyMentionsFactOrItem(cleanedReply, fact)
            if (needsSpokenSync) {
                val deliverySentence = fact.text.trim().trimEnd('.') + "."
                cleanedReply = "$cleanedReply $deliverySentence".trim()
            }
        }
        cleanedReply = applyPriceInquiryPostCheck(cleanedReply, priceInquiryResult)

        if (isBriefingAsk && briefingFact != null &&
            !cleanedReply.contains("journal", ignoreCase = true) &&
            !cleanedReply.contains("step", ignoreCase = true)
        ) {
            cleanedReply = "$cleanedReply ${briefingFact.text}".trim()
        }

        val questUpdates = mutableListOf<String>()
        val journalUpdates = mutableListOf<String>()
        val transferUpdates = mutableListOf<String>()
        if (tradedGivenItemName != null) {
            transferUpdates.add("Gave $tradedGivenItemName")
        }
        val activeQuests = dao.getQuests(campaignId).filter { it.status == "ACTIVE" }
        val primaryQuest = activeQuests.firstOrNull()
        val existingSteps = if (primaryQuest != null) dao.getStepsForQuest(primaryQuest.id) else emptyList()
        var nextStepIdx = (existingSteps.maxOfOrNull { it.idx } ?: 0) + 1
        var revealedGatedFact = false
        val overheardFactTexts = mutableListOf<String>()
        val pendingJournalEntries = mutableListOf<Triple<String, String, String>>() // (npcId, npcName, note)

        val knownAndTradedFacts = if (tradedFact != null && card.knows.none { it.id == tradedFact.id }) {
            card.knows + tradedFact
        } else card.knows

        for (fid in newlyRevealed) {
            if (fid.startsWith("QUEST_LEAD_") && !fid.startsWith("QUEST_LEAD_SEASON_")) {
                val offeredQuestId = fid.removePrefix("QUEST_LEAD_")
                if (offeredQuestId.isNotBlank()) {
                    repo.markQuestOffered(
                        campaignId = campaignId,
                        questId = offeredQuestId,
                        offeredByNpcId = effectiveNpc.id,
                        source = "NPC_CONVERSATION"
                    )
                }
            }
            val fact = knownAndTradedFacts.firstOrNull { it.id == fid } ?: continue
            if (fact.revealCondition != null) revealedGatedFact = true
            if (fact.revealCondition != null || !fact.unlocksClueId.isNullOrBlank()) {
                overheardFactTexts.add(fact.text)
            }
            if (!fact.unlocksClueId.isNullOrBlank()) {
                unlockClueGroupOrId(repo, campaignId, fact.unlocksClueId, sheet, effectiveNpc.name)
            }
            for (itemName in fact.allItemsToHandOver()) {
                val curSheet = repo.getCharacterSheet(campaignId) ?: sheet
                if (curSheet != null && curSheet.inventory.none { it.name.equals(itemName, ignoreCase = true) }) {
                    repo.saveCharacterSheet(campaignId, curSheet.withItemAdded(itemName))
                    transferUpdates.add("Received $itemName")
                }
            }
            if (!fact.questNextStep.isNullOrBlank() && primaryQuest != null) {
                val stepRosterId = "LEAD_${fact.id}"
                val stepId = "${primaryQuest.id}_$stepRosterId"
                if (existingSteps.none { it.rosterId == stepRosterId || it.text.equals(fact.questNextStep, ignoreCase = true) }) {
                    dao.saveQuestStep(
                        QuestStepEntity(
                            id = stepId,
                            campaignId = campaignId,
                            questId = primaryQuest.id,
                            rosterId = stepRosterId,
                            idx = nextStepIdx++,
                            text = fact.questNextStep,
                            status = "ACTIVE",
                            triggerType = "MANUAL"
                        )
                    )
                    questUpdates.add(fact.questNextStep)
                }
            }
            if (!fact.journalNote.isNullOrBlank()) {
                val targetNpc = if (!fact.journalTargetNpcId.isNullOrBlank()) {
                    allNpcsInCamp.firstOrNull {
                        it.rosterId.equals(fact.journalTargetNpcId, ignoreCase = true) ||
                            it.id.equals(fact.journalTargetNpcId, ignoreCase = true)
                    } ?: effectiveNpc
                } else effectiveNpc
                pendingJournalEntries.add(Triple(targetNpc.id, targetNpc.name, fact.journalNote))
            }
        }

        val updatedRevealed = convState.revealedFacts + newlyRevealed
        val productiveCommerceOrQuestTurn = commerceHandledThisTurn || questHandledThisTurn || isWareInquiryThisTurn
        val updatedStreak = if (newlyRevealed.isNotEmpty() || productiveCommerceOrQuestTurn) 0 else convState.noNewFactStreak + 1
        val transcriptReplyClean = cleanedReply
            .replace(Regex("\\[[^\\]]*\\]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        val newTranscriptEntries = if (pureApproach) {
            listOf("${effectiveNpc.name}: $transcriptReplyClean")
        } else {
            listOf("You: $playerInput", "${effectiveNpc.name}: $transcriptReplyClean")
        }
        val updatedTranscript = (convState.transcript + newTranscriptEntries).takeLast(24)

        val updatedPressedCounts = convState.pressedTopicCounts.toMutableMap()
        val updatedCoveredTopics = convState.coveredTopics.toMutableList()
        if (pressedTopicKey != null) {
            updatedPressedCounts[pressedTopicKey] = updatedPressCount
            if (pressedTopicKey !in updatedCoveredTopics) {
                updatedCoveredTopics.add(pressedTopicKey)
            }
        }

        val isGreetingOnly = pureApproach || TopicSemanticMatcher.isCasualGreeting(playerInput)
        val nextResponsePairs = if (isGreetingOnly) convState.responsePairsCount else convState.responsePairsCount + 1

        // Re-read fresh state/flags atomically so clue dispatch writes (activeEpisode, worldCounters) are NEVER overwritten
        var freshFlagsAfterSave = JSONObject()
        repo.updateStateFlags(campaignId, createIfMissing = false) { latest, latestFlags ->
            for ((npcIdTarget, npcNameTarget, noteText) in pendingJournalEntries) {
                if (NestedFlagsCodec.addNpcJournalNote(latestFlags, npcIdTarget, noteText)) {
                    NestedFlagsCodec.addWorldFact(latestFlags, "$npcNameTarget: $noteText")
                    journalUpdates.add("$npcNameTarget — $noteText")
                }
            }
            NestedFlagsCodec.setNpcRevealedFacts(latestFlags, effectiveNpc.id, updatedRevealed)
            NestedFlagsCodec.setConversationState(
                latestFlags,
                convState.copy(
                    transcript = updatedTranscript,
                    revealedFacts = updatedRevealed,
                    noNewFactStreak = updatedStreak,
                    pressedTopicCounts = updatedPressedCounts,
                    coveredTopics = updatedCoveredTopics.takeLast(8),
                    responsePairsCount = nextResponsePairs
                )
            )
            freshFlagsAfterSave = latestFlags
            latest
        }
        val freshFlagsForFacts = freshFlagsAfterSave

        // Deterministic room overhear: awake bystanders in the same room overhear public fact/clue reveals (0 LLM calls)
        val overheardLine = overheardFactTexts.firstOrNull()?.trim().orEmpty()
        if (overheardLine.isNotBlank() && state.currentLocationId.isNotBlank()) {
            NpcGossipEngine.recordRoomEvent(
                repo = repo,
                campaignId = campaignId,
                locationId = state.currentLocationId,
                kind = SecretKind.FACT_REVEALED,
                summary = "${effectiveNpc.name} admitted: $overheardLine",
                excludeNpcIds = setOf(effectiveNpc.id),
                subjectNpcId = effectiveNpc.id
            )
        } else if (claimEval.verifiedFoundClues.isNotEmpty() && state.currentLocationId.isNotBlank()) {
            val clueName = claimEval.verifiedFoundClues.first().title
            NpcGossipEngine.recordRoomEvent(
                repo = repo,
                campaignId = campaignId,
                locationId = state.currentLocationId,
                kind = SecretKind.CLUE_DISCUSSED,
                summary = "The traveler confronted ${effectiveNpc.name} about $clueName.",
                excludeNpcIds = setOf(effectiveNpc.id),
                subjectNpcId = effectiveNpc.id
            )
        }

        val tickedMinutes = if (!isGreetingOnly && nextResponsePairs > 0 && nextResponsePairs % 2 == 0) {
            repo.advanceTime(campaignId, "conversation_tick", minutesOverride = 1)
            1
        } else 0

        val updateSuffix = buildList {
            if (commerceBadge.isNotBlank()) add(commerceBadge)
            if (wareCatalogBadge.isNotBlank()) add(wareCatalogBadge)
            if (questConfirmationBadge.isNotBlank()) add(questConfirmationBadge)
            if (transferUpdates.isNotEmpty()) add("[${transferUpdates.joinToString("; ")}]")
            questUpdates.forEach { add("[Quest Log updated: $it]") }
            journalUpdates.forEach { add("[Journal updated: $it]") }
        }.joinToString("\n")
        val displayReply = if (updateSuffix.isNotBlank()) "$cleanedReply\n\n$updateSuffix" else cleanedReply

        // Ending Way 3 ([[END]]), Way 4 (3 unproductive turns), or 3rd repeated press on a refused topic
        // Never auto-end while the NPC still has an unoffered job/quest lead or on an active commerce/ware turn
        val endedByStall = !hasPendingQuestLead && !productiveCommerceOrQuestTurn && (updatedStreak >= 3 || endedByPressEscalation)
        val shouldEnd = npcRequestedEnd || endedByStall
        if (shouldEnd) {
            val summary = exitConversation(repo, campaignId, llmSummarize)
            val pointer = if (endedByStall) {
                buildHelpfulExitPointer(repo, campaignId, state.currentLocationId, effectiveNpc.id, freshFlagsForFacts)
            } else ""
            val notice = when {
                endedByPressEscalation && pointer.isNotBlank() ->
                    "${effectiveNpc.name} has had enough of being pressed on that and cuts the conversation short. $pointer"
                endedByPressEscalation ->
                    "${effectiveNpc.name} has had enough of being pressed on that and cuts the conversation short."
                endedByStall && pointer.isNotBlank() ->
                    "${effectiveNpc.name} has nothing more to add right now. $pointer"
                endedByStall ->
                    "${effectiveNpc.name} has nothing more to add right now."
                else -> "${effectiveNpc.name} ends the conversation."
            }
            // Never embed [notice] inside replyText — return endNotice once cleanly to avoid duplicate bracketed + plain lines!
            return ConversationTurnResult(
                speakerName = effectiveNpc.name,
                replyText = displayReply,
                endedConversation = true,
                endNotice = notice,
                summaryForDm = summary,
                newlyRevealedFactIds = newlyRevealed,
                questUpdates = questUpdates,
                journalUpdates = journalUpdates,
                activeConversationNpcName = null,
                debugPrompt = fullDebugPrompt,
                worldTickedMinutes = tickedMinutes,
                effectiveAttitudeUsed = cardNpc.attitude
            )
        }

        return ConversationTurnResult(
            speakerName = effectiveNpc.name,
            replyText = displayReply,
            endedConversation = false,
            newlyRevealedFactIds = newlyRevealed,
            questUpdates = questUpdates,
            journalUpdates = journalUpdates,
            activeConversationNpcName = effectiveNpc.name,
            debugPrompt = fullDebugPrompt,
            worldTickedMinutes = tickedMinutes,
            effectiveAttitudeUsed = cardNpc.attitude
        )
    }

    /**
     * Generic player-action detector (theme-agnostic): detects showing authority/credentials
     * or making a direct request so the NPC acknowledges the player's action FIRST.
     */
    fun detectPlayerActionDirective(playerInput: String, sheet: CharacterSheet?): String {
        val lower = playerInput.lowercase()
        val parts = mutableListOf<String>()
        val authorityRegex = Regex(
            "\\b(flash(?:es|ed|ing)?\\s+(?:my\\s+|a\\s+)?(?:badge|crest|seal|warrant|credentials)|" +
                "show(?:s|ed|ing)?\\s+(?:my\\s+|a\\s+)?(?:badge|crest|seal|warrant|credentials)|" +
                "badge|warrant|credentials|federal\\s+inspector|under\\s+authority|official\\s+business|by\\s+order\\s+of)\\b",
            RegexOption.IGNORE_CASE
        )
        if (authorityRegex.containsMatchIn(lower)) {
            val badgeNote = if (sheet?.inventory?.any { it.name.contains("badge", ignoreCase = true) } == true) {
                "They actually hold a badge/credential."
            } else {
                "They are invoking authority or flashing credentials."
            }
            parts.add("$badgeNote Acknowledge that badge/authority gesture FIRST in character before any deflection or refusal.")
        }
        val directRequestRegex = Regex(
            "\\b(give\\s+me|hand\\s+over|let\\s+me\\s+(?:see|have|borrow)|i\\s+(?:just\\s+)?need|show\\s+me|unlock|open\\s+the|pass\\s+me|lend\\s+me)\\b",
            RegexOption.IGNORE_CASE
        )
        if (directRequestRegex.containsMatchIn(lower)) {
            parts.add("They made a direct request—address that exact request directly (grant it, refuse with a concrete in-character reason, or push back) instead of ignoring it and changing the subject.")
        }
        return parts.joinToString(" ")
    }

    /**
     * Generic cross-NPC witness-claim detector: checks if the player is asking about something
     * already recorded in Journal notes under this NPC from another witness.
     */
    fun buildWitnessClaimDirective(flagsObj: JSONObject, npcId: String, playerInput: String): String {
        val notes = NestedFlagsCodec.getNpcJournalNotes(flagsObj, npcId)
        if (notes.isEmpty() || TopicSemanticMatcher.isCasualGreeting(playerInput)) return ""
        val matchedNote = notes.firstOrNull { note ->
            val keywords = Regex("[a-z0-9]{4,}").findAll(note.lowercase()).map { it.value }.toList()
            TopicSemanticMatcher.matchesTopic(playerInput, keywords)
        } ?: return ""
        return "Another witness already told the traveler: \"$matchedNote\". React directly to that claim (surprise, defensive denial with a specific reason, or asking who told them)."
    }

    private fun isMajorNewsReactionRule(rule: NpcReactionRule, playerInput: String): Boolean {
        val deathNews = Regex("\\b(dead|murder|murdered|killed|slain|died|body|betrayed|assassinated)\\b", RegexOption.IGNORE_CASE)
        val intenseMood = Regex("\\b(shaken|grief|horrified|devastated|shocked|alarmed|stricken)\\b", RegexOption.IGNORE_CASE)
        return deathNews.containsMatchIn(playerInput) || intenseMood.containsMatchIn(rule.newMood)
    }

    private fun splitIntoSentences(text: String): List<String> =
        Regex("[^.!?]+[.!?]*")
            .findAll(text.trim())
            .map { it.value.trim() }
            .filter { it.length >= 4 }
            .toList()

    /**
     * Generic anti-repeat detector: returns true if [candidate] duplicates a prior NPC reply
     * verbatim, has high token overlap (>= 0.68), or echoes the opening sentence of a prior reply.
     */
    fun isVerbatimOrPrefixRepeat(candidate: String, priorNpcReplies: List<String>): Boolean {
        if (candidate.isBlank() || priorNpcReplies.isEmpty()) return false
        val normCand = candidate.lowercase().replace(Regex("[^a-z0-9\\s]"), "").replace(Regex("\\s+"), " ").trim()
        val candSentences = splitIntoSentences(candidate)
        val firstCandSentence = candSentences.firstOrNull().orEmpty()

        for (prior in priorNpcReplies) {
            val normPrior = prior.lowercase().replace(Regex("[^a-z0-9\\s]"), "").replace(Regex("\\s+"), " ").trim()
            if (normCand == normPrior) return true
            if (TopicSemanticMatcher.tokenJaccard(normCand, normPrior) >= 0.68) return true

            val priorSentences = splitIntoSentences(prior)
            if (firstCandSentence.length >= 18 && priorSentences.any { ps ->
                    ps.length >= 18 && TopicSemanticMatcher.tokenJaccard(firstCandSentence, ps) >= 0.72
                }
            ) {
                return true
            }
            if (candSentences.size >= 2) {
                val dupCount = candSentences.count { cs ->
                    cs.length >= 16 && priorSentences.any { ps ->
                        ps.length >= 16 && TopicSemanticMatcher.tokenJaccard(cs, ps) >= 0.72
                    }
                }
                if (dupCount.toDouble() / candSentences.size >= 0.45) return true
            }
        }
        return false
    }

    /**
     * Deterministically strips leading sentences from [candidate] that echo earlier NPC replies,
     * preserving any fresh reaction sentences that follow.
     */
    fun stripDuplicatedLeadingSentences(candidate: String, priorNpcReplies: List<String>): String {
        if (candidate.isBlank() || priorNpcReplies.isEmpty()) return candidate
        val priorSentences = priorNpcReplies.flatMap { splitIntoSentences(it) }.filter { it.length >= 16 }
        if (priorSentences.isEmpty()) return candidate
        val candSentences = splitIntoSentences(candidate)
        if (candSentences.size <= 1) return candidate

        var startIdx = 0
        while (startIdx < candSentences.size) {
            val s = candSentences[startIdx]
            val isDup = s.length >= 16 && priorSentences.any { ps ->
                TopicSemanticMatcher.tokenJaccard(s, ps) >= 0.72
            }
            if (isDup) startIdx++ else break
        }
        if (startIdx == 0 || startIdx >= candSentences.size) return candidate
        return candSentences.subList(startIdx, candSentences.size).joinToString(" ").trim()
    }

    private fun replyMentionsFactOrItem(reply: String, fact: NpcFact): Boolean {
        val items = fact.allItemsToHandOver()
        if (items.isNotEmpty()) {
            val lowerReply = reply.lowercase()
            return items.all { itemName ->
                val itemWords = Regex("[a-z0-9]{4,}").findAll(itemName.lowercase()).map { it.value }.toList()
                itemWords.isNotEmpty() && itemWords.any { w -> lowerReply.contains(w) }
            }
        }
        val detected = detectRevealedFacts(reply, listOf(fact), emptySet())
        return fact.id in detected
    }

    private fun buildNonRepeatingFallback(
        topic: String?,
        pressCount: Int,
        hasAction: Boolean,
        hasWitnessClaim: Boolean,
        isMajorNews: Boolean,
        priorCount: Int
    ): String {
        val topicPhrase = topic?.takeIf { it.isNotBlank() } ?: "that"
        return when {
            isMajorNews ->
                "Wait—are you certain? Tell me plainly when and where this happened; everything changes now."
            pressCount >= 3 ->
                "You've asked me about $topicPhrase three times now, and my answer isn't changing—we're done here."
            pressCount == 2 && hasAction ->
                "I see your credentials, and I still won't be pushed around on $topicPhrase—you'll have to look elsewhere if you don't believe me."
            pressCount == 2 ->
                "I'm losing patience with you pressing me on $topicPhrase—I've told you all I'm going to say, so drop it."
            hasAction && hasWitnessClaim ->
                "Credentials or not, whoever told you that about $topicPhrase has it wrong—don't expect me to hand anything over on hearsay."
            hasAction ->
                "I see your authority, and I hear your request on $topicPhrase, but I'm not handing over anything without proper cause."
            hasWitnessClaim ->
                "Whoever told you that about $topicPhrase is jumping to conclusions—think twice before repeating rumors to my face."
            priorCount % 2 == 1 ->
                "I've already given you my piece on $topicPhrase—ask a different question or look elsewhere."
            else ->
                "We're going in circles on $topicPhrase now; I have work to finish and nothing more to add."
        }
    }

    /**
     * Suggests a concrete, spoiler-free next room or person when a conversation stalls out
     * (never mentions clue titles, clue text, or solutions).
     */
    suspend fun buildHelpfulExitPointer(
        repo: StoryRepository,
        campaignId: String,
        currentLocationId: String,
        currentNpcId: String,
        flagsObj: JSONObject
    ): String {
        val dao = repo
        val locations = dao.getLocations(campaignId).associateBy { it.id }
        val edges = dao.getEdges(campaignId).filter {
            (it.fromId == currentLocationId || it.toId == currentLocationId) && !it.locked && !it.hidden
        }
        val reachableIds = edges.map { if (it.fromId == currentLocationId) it.toId else it.fromId }.toSet()
        val clues = dao.getClues(campaignId).filter { it.active && !it.found && !it.status.equals("TAMPERED", ignoreCase = true) }
        val npcs = dao.getNpcs(campaignId).filter { it.isPresentAndTalkable() && it.id != currentNpcId }

        // 0. Active quest step target location (reachable or known) or known/same-settlement LEAD giver
        val quests = dao.getQuests(campaignId)
        val activeQuest = quests.firstOrNull { it.status.equals("ACTIVE", ignoreCase = true) }
        if (activeQuest != null && activeQuest.targetLocationId.isNotBlank() && activeQuest.targetLocationId != currentLocationId) {
            val tLoc = locations[activeQuest.targetLocationId]
            if (tLoc != null && (tLoc.id in reachableIds || tLoc.visited)) {
                return "Try heading toward ${tLoc.name} for '${activeQuest.title}'."
            }
        }
        val knownLeadGiver = quests
            .filter { it.status.equals("LEAD", ignoreCase = true) || it.status.equals("OFFERED", ignoreCase = true) }
            .mapNotNull { q -> npcs.firstOrNull { it.id == q.giverNpcId && !dao.isHiddenOrSecretSceneNpc(it) } }
            .firstOrNull { g ->
                val gLoc = g.lastSeenLocationId.ifBlank { g.homeLocationId }
                gLoc == currentLocationId || g.metState == "MET" || g.metState == "HEARD_OF"
            }
        if (knownLeadGiver != null) {
            val gLocName = locations[knownLeadGiver.lastSeenLocationId.ifBlank { knownLeadGiver.homeLocationId }]?.name
            return if (!gLocName.isNullOrBlank() && knownLeadGiver.lastSeenLocationId != currentLocationId) {
                "Try speaking with ${knownLeadGiver.name} in $gLocName."
            } else {
                "Try speaking with ${knownLeadGiver.name}."
            }
        }

        // 1. Prefer an unvisited reachable room that still has an unfound clue
        val clueLocIds = clues.map { it.locationId }.toSet()
        val unvisitedClueLoc = reachableIds
            .mapNotNull { locations[it] }
            .firstOrNull { !it.visited && it.id in clueLocIds }
        if (unvisitedClueLoc != null) {
            return "Try heading to the ${unvisitedClueLoc.name} to look around."
        }

        // 2. Otherwise any reachable room with an unfound clue
        val anyClueLoc = reachableIds
            .mapNotNull { locations[it] }
            .firstOrNull { it.id in clueLocIds }
        if (anyClueLoc != null) {
            return "Try checking the ${anyClueLoc.name} next."
        }

        // 3. Otherwise an NPC in a reachable room who still has unrevealed gated facts
        val otherNpc = npcs.firstOrNull { n ->
            val nLoc = n.lastSeenLocationId.ifBlank { n.homeLocationId }
            val revealed = NestedFlagsCodec.getNpcRevealedFacts(flagsObj, n.id)
            val gated = NestedFlagsCodec.getNpcGatedFacts(flagsObj, n.id)
            nLoc in reachableIds && gated.any { it.revealCondition != null && it.id !in revealed }
        }
        if (otherNpc != null) {
            val locName = locations[otherNpc.lastSeenLocationId.ifBlank { otherNpc.homeLocationId }]?.name
            return if (!locName.isNullOrBlank()) {
                "Try speaking with ${otherNpc.name} in the $locName."
            } else {
                "Try speaking with ${otherNpc.name}."
            }
        }

        // Do NOT spam a generic unrelated unvisited exit when no quest/lead/clue pointer applies
        return ""
    }

    /**
     * Amendment 5: Context-tied transaction/agreement detectors for conversation summaries.
     * Rejects uncommitted present- or past-tense purchases/sales/payments/agreements without
     * false-positiving on ordinary uses of "give", "order", or "buy" (e.g., "give you directions",
     * "kept order", "refused to buy your story").
     */
    internal fun claimsUncommittedTransaction(summary: String): Boolean {
        val text = summary.trim()
        if (text.isBlank()) return false
        val purchaseOrSaleRegex = Regex(
            "\\b(?:buy|buys|bought|purchase|purchases|purchased|sell|sells|sold|acquire|acquires|acquired|obtain|obtains|obtained)\\s+" +
                "(?:(?:\\d+|one|two|three|four|five|six|seven|eight|nine|ten|a|an|the|some|several)\\s+)?" +
                "(?!your\\s+(?:story|excuse|alibi|lie|claim)|into\\s+|time\\b)[a-z][a-z'\\-]{2,}",
            RegexOption.IGNORE_CASE
        )
        val paymentOrHandoverRegex = Regex(
            "\\b(?:pay|pays|paid)\\s+(?:\\d+|one|two|three|four|five|six|seven|eight|nine|ten|for\\s+(?:a|an|the|\\d+|two|three)|[a-z]+\\s+(?:gold|coin|coins|credit|credits|silver|copper|doubloon))|" +
                "\\b(?:hand(?:s|ed)?\\s+over|gave\\s+you|gives\\s+you|received)\\s+(?:\\d+|one|two|three|a\\s+|an\\s+|the\\s+)?(?:gold|coin|coins|credit|credits|ale|ales|stout|stew|potion|item|key|blade|sword|pelt|pelts|rations|goods|wares)\\b|" +
                "\\bexchang(?:e|es|ed)\\s+[^.]{0,30}\\b(?:gold|coin|coins|credit|credits|pelt|item|wares|goods)\\b|" +
                "\\border(?:s|ed)?\\s+(?:\\d+|one|two|three|four|five|a\\s+(?:mug|pint|pitcher|plate|bowl|drink|meal|room))\\b",
            RegexOption.IGNORE_CASE
        )
        return purchaseOrSaleRegex.containsMatchIn(text) || paymentOrHandoverRegex.containsMatchIn(text)
    }

    internal fun claimsUncommittedAgreement(summary: String): Boolean {
        val text = summary.trim()
        if (text.isBlank()) return false
        val agreementRegex = Regex(
            "\\b(agreed\\s+to\\s+(?:take|accept|help|do|complete|hunt|find|recover|escort|deliver|handle)|" +
                "agree(?:s)?\\s+to\\s+(?:take|accept|help|do|complete|hunt|find|recover|escort|deliver|handle)|" +
                "accepted\\s+(?:the|a|his|her|their)\\s+(?:job|bounty|quest|contract|offer|mission|task)|" +
                "accepts?\\s+(?:the|a|his|her|their)\\s+(?:job|bounty|quest|contract|offer|mission|task)|" +
                "took\\s+(?:on\\s+)?(?:the\\s+)?(?:job|bounty|quest|contract|offer|mission)|" +
                "committed\\s+to\\s+(?:the\\s+)?(?:job|bounty|quest|contract|mission)|" +
                "struck\\s+a\\s+deal|sealed\\s+the\\s+deal|hired\\s+you|signed\\s+on\\s+for|bounty\\s+agreement)\\b",
            RegexOption.IGNORE_CASE
        )
        return agreementRegex.containsMatchIn(text)
    }

    /**
     * Unified exit path for all 4 conversation endings:
     * Switches mode -> NARRATION, clears activeNpcId & transcript, generates a 1-sentence
     * summary of the conversation, and saves it into ConversationModeState.lastConversationSummary
     * for the DM's next narration beat.
     */
    suspend fun exitConversation(
        repo: StoryRepository,
        campaignId: String,
        llmSummarize: (suspend (systemPrompt: String, userPrompt: String) -> String)? = null
    ): String {
        val dao = repo
        val state = dao.getState(campaignId) ?: return ""
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val convState = NestedFlagsCodec.getConversationState(flagsObj)
        val liveNpc = convState.activeNpcId?.let { id ->
            dao.getNpcs(campaignId).firstOrNull { it.id == id }
        }
        val npcName = liveNpc?.name?.takeIf { it.isNotBlank() }
            ?: convState.activeNpcName?.takeIf { it.isNotBlank() }
            ?: "the contact"
        val isKnownNpc = liveNpc != null && (
            liveNpc.metState.equals("MET", ignoreCase = true) ||
                liveNpc.metState.equals("HEARD_OF", ignoreCase = true)
            )
        val safeRoleHint = liveNpc?.role?.trim()?.takeIf {
            it.isNotBlank() && !it.contains("secret", ignoreCase = true) && !it.contains("hidden", ignoreCase = true)
        }.orEmpty()
        val attitudeLabel = liveNpc?.let { NoteFormat.attitudeLabel(it.attitude) }.orEmpty()

        // Collect strictly committed events after bounded watermark (startedLastEventId / startedEventCount)
        val allEvents = dao.getEvents(campaignId)
        val postWatermarkEvents = run {
            val anchorIdx = if (convState.startedLastEventId.isNotBlank()) {
                allEvents.indexOfLast { it.id == convState.startedLastEventId }
            } else -1
            val slice = when {
                anchorIdx >= 0 -> allEvents.drop(anchorIdx + 1)
                convState.startedEventCount in 0..allEvents.size -> allEvents.drop(convState.startedEventCount)
                else -> allEvents.filter {
                    it.day > convState.startedAtDay ||
                        (it.day == convState.startedAtDay && it.minute >= convState.startedAtMinute)
                }
            }
            com.dmgallery.campfire.dnd.ConsequenceEngine.filterEventsForDmState(slice, limit = 6)
        }

        val transferEventTypes = setOf("TRADE_BUY", "TRADE_SELL", "PAYMENT", "ITEM_GIVEN")
        val agreementEventTypes = setOf("QUEST_ACCEPTED", "QUEST_OFFERED", "QUEST_COMPLETED")
        val hasCommittedTransfer = postWatermarkEvents.any { it.type in transferEventTypes }
        val hasCommittedAgreement = postWatermarkEvents.any { it.type in agreementEventTypes }

        val mysteriousLabelRegex = Regex(
            "\\b(mysterious\\s+(?:npc|stranger|figure|person|character|contact)|the\\s+stranger|an?\\s+unknown\\s+(?:npc|stranger|figure|character)|the\\s+character)\\b",
            RegexOption.IGNORE_CASE
        )

        val honestNoMutationFallback = "You spoke with $npcName; no deals, quests, or trades were finalized."

        val summary = when {
            postWatermarkEvents.isNotEmpty() -> {
                val committedPart = postWatermarkEvents
                    .mapNotNull { ev -> PlayerSafeView.stripInternalTokens(ev.payload).trimEnd('.').takeIf { it.isNotBlank() } }
                    .joinToString("; ")
                if (committedPart.isNotBlank()) "You spoke with $npcName. $committedPart." else "You spoke with $npcName."
            }
            convState.transcript.isEmpty() -> "You spoke briefly with $npcName."
            llmSummarize != null -> {
                val identityInfo = buildString {
                    append(npcName)
                    if (safeRoleHint.isNotBlank()) append(" ($safeRoleHint")
                    if (attitudeLabel.isNotBlank()) {
                        append(if (safeRoleHint.isNotBlank()) ", attitude: $attitudeLabel)" else " (attitude: $attitudeLabel)")
                    } else if (safeRoleHint.isNotBlank()) {
                        append(")")
                    }
                }
                val sys = "Summarize this short RPG dialogue in ONE plain sentence (max 25 words) for the Dungeon Master. " +
                    "Write in second person ('you'/'your'). Always refer to the NPC by their known name ($npcName). " +
                    "NEVER call them 'the mysterious NPC', 'the stranger', or 'the character'. " +
                    "COMMITTED OUTCOMES: NONE. NEVER claim any quest/bounty was agreed or accepted, and NEVER claim any item or currency was bought, purchased, sold, or exchanged. " +
                    "Output the sentence alone."
                val user = "KNOWN NPC: $identityInfo\nCOMMITTED OUTCOMES: NONE\nTRANSCRIPT:\n${convState.transcript.takeLast(8).joinToString("\n")}"
                val candidate = runCatching {
                    BeatTextCleaner.clean(llmSummarize(sys, user))
                        .replace(Regex("\\b(allows|lets|gives|tells|shows|hands|warns|asks)\\s+them\\b", RegexOption.IGNORE_CASE), "$1 you")
                        .replace(Regex("\\bthe\\s+player\\b", RegexOption.IGNORE_CASE), "you")
                }.getOrNull()?.takeIf { it.isNotBlank() }
                val claimsUncommittedTransfer = candidate != null && !hasCommittedTransfer && claimsUncommittedTransaction(candidate)
                val claimsUncommittedAgreement = candidate != null && !hasCommittedAgreement && claimsUncommittedAgreement(candidate)
                val usesMysteriousLabel = candidate != null && (mysteriousLabelRegex.containsMatchIn(candidate) || (isKnownNpc && !candidate.contains(npcName, ignoreCase = true)))
                if (candidate != null && !claimsUncommittedTransfer && !claimsUncommittedAgreement && !usesMysteriousLabel) {
                    candidate
                } else {
                    honestNoMutationFallback
                }
            }
            else -> honestNoMutationFallback
        }

        val presentIdsNow = dao.getNpcs(campaignId).filter {
            it.isPresentAndTalkable() &&
                (it.lastSeenLocationId.ifBlank { it.homeLocationId }) == state.currentLocationId
        }.map { it.id }.toSet()
        val sceneChangedDuringConv = (convState.startedLocationId.isNotBlank() && state.currentLocationId != convState.startedLocationId) ||
            (convState.startedPresentNpcIds.isNotEmpty() && presentIdsNow != convState.startedPresentNpcIds)

        val resetState = ConversationModeState(
            mode = ChatInteractionMode.NARRATION,
            activeNpcId = null,
            activeNpcName = null,
            transcript = emptyList(),
            revealedFacts = emptySet(),
            noNewFactStreak = 0,
            lastConversationSummary = summary
        )
        val exitedNpcId = convState.activeNpcId.orEmpty()
        val exitedWasMerchant = exitedNpcId.isNotBlank() &&
            dao.getShopsForCampaign(campaignId).any { it.shopkeeperNpcId == exitedNpcId }
        repo.updateStateFlags(campaignId, createIfMissing = false) { stNow, flNow ->
            NestedFlagsCodec.setConversationState(flNow, resetState)
            NestedFlagsCodec.clearLastGeneratedOptions(flNow)
            // Guardrail: exitConversation does NOT bump sceneEpoch unless location or present NPCs changed
            if (sceneChangedDuringConv) {
                NestedFlagsCodec.bumpSceneEpoch(flNow)
            } else if (exitedNpcId.isNotBlank()) {
                // Record spoken NPC in recentTakenActions so next turn's options stay fresh and advance past just-spoken NPCs
                val curEpoch = NestedFlagsCodec.getSceneEpoch(flNow)
                NestedFlagsCodec.addRecentTakenAction(flNow, "speak:${exitedNpcId.lowercase()}", curEpoch)
                if (exitedWasMerchant) {
                    NestedFlagsCodec.addRecentTakenAction(flNow, "browse_shop:${exitedNpcId.lowercase()}", curEpoch)
                }
            }
            stNow
        }
        return summary
    }

    private fun detectRevealedFacts(
        npcReply: String,
        knows: List<NpcFact>,
        alreadyRevealed: Set<String>
    ): List<String> {
        val lowerReply = npcReply.lowercase()
        val stopWords = setOf(
            "the", "and", "that", "this", "with", "from", "have", "here", "there", "about",
            "into", "your", "their", "they", "them", "been", "were", "what", "when", "where",
            "just", "some", "keep", "keeps", "spot", "spots", "notable", "right", "nothing"
        )
        val newlyRevealed = mutableListOf<String>()
        for (fact in knows) {
            if (fact.id in alreadyRevealed) continue
            val keywords = fact.text.lowercase()
                .split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 4 && it !in stopWords }
                .distinct()
            if (keywords.isEmpty()) continue
            val hits = keywords.count { kw -> Regex("\\b${Regex.escape(kw)}\\b").containsMatchIn(lowerReply) }
            val needed = if (keywords.size <= 2) 1 else 2
            if (hits >= needed) {
                newlyRevealed.add(fact.id)
            }
        }
        return newlyRevealed
    }
}
