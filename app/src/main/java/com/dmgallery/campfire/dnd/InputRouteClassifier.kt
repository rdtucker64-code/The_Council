package com.dmgallery.campfire.dnd

import com.dmgallery.campfire.AttackDetector
import com.dmgallery.campfire.NpcEntity

/**
 * Single canonical deterministic classifier separating player world/mechanical actions
 * from NPC dialogue speech and bare numbered-option selections.
 *
 * Shared by TurnEngine, NpcConversationEngine, ActionClassifier, and MainActivity
 * so DM actions are never swallowed into NPC dialog and bare option digits never
 * accidentally reopen conversations.
 */
object InputRouteClassifier {

    enum class TopLevelKind {
        BARE_OPTION_NUMBER,
        EXPLICIT_EXIT,
        EXPLICIT_TRAVEL,
        MERCHANT_SEARCH,
        QUEST_ACTION,
        COMMERCE_ACTION,
        COMBAT_ACTION,
        PHYSICAL_WORLD_ACTION,
        EXPLICIT_SPEECH,
        GENERAL_NARRATION
    }

    private val BARE_OPTION_REGEX = Regex("^\\s*([1-9])\\s*[.)]?\\s*$")

    private val EXPLICIT_EXIT_REGEX = Regex(
        "^\\s*(?:(?:i\\s+)?(?:leave|step\\s+away|walk\\s+away|back\\s+away|turn\\s+away|excuse\\s+myself|end\\s+(?:the\\s+)?conversation|stop\\s+talking|goodbye|bye|farewell|never\\s*mind|that'?s\\s+all|i'?m\\s+done)(?:\\s+(?:from\\s+)?[a-z][a-z\\s'-]{1,30})?)\\s*[.!]?\\s*$",
        RegexOption.IGNORE_CASE
    )

    private val NEGATION_PREFIX_REGEX = Regex(
        "^\\s*(?:i\\s+)?(?:don'?t|do\\s+not|won'?t|will\\s+not|refuse\\s+to|not\\s+going\\s+to|never)\\b",
        RegexOption.IGNORE_CASE
    )

    private val EXPLICIT_TRAVEL_REGEX = Regex(
        "^\\s*(?:(?:i|we)(?:'m|'ll|'d|\\s+am|\\s+will|\\s+would|\\s+want\\s+to|\\s+need\\s+to|\\s+decide\\s+to|\\s+am\\s+going\\s+to|\\s+going\\s+to)?\\s+)?" +
            "(?:(?:leave\\s+[a-z][a-z\\s'-]{1,32}\\s+and|step\\s+away\\s+and|turn\\s+and|stand\\s+up\\s+and|excuse\\s+myself\\s+and)\\s+)?" +
            "(?:go\\s+(?:back\\s+to|over\\s+to|toward|towards|to|into|inside|outside|out)|" +
            "head\\s+(?:back\\s+to|over\\s+to|toward|towards|to|for|into|out)|" +
            "walk\\s+(?:back\\s+to|over\\s+to|toward|towards|to|into|inside|outside|out)|" +
            "move\\s+(?:back\\s+to|toward|towards|to|into)|" +
            "travel\\s+(?:back\\s+to|toward|towards|to)|" +
            "return\\s+to|enter\\s+(?:the\\s+)?[a-z]|depart\\s+for)\\b",
        RegexOption.IGNORE_CASE
    )

    private val MERCHANT_SEARCH_REGEX = Regex(
        "\\b(?:(?:look|search|hunt|scout|check|ask\\s+around)\\s+for|" +
            "find|seek(?:\\s+out)?|locate|where\\s+(?:is|are|can\\s+i\\s+find)|is\\s+there)\\s+" +
            "(?:a\\s+|an\\s+|the\\s+|any\\s+|some\\s+|local\\s+|nearby\\s+)?" +
            "(?:merchant|merchants|trader|traders|vendor|vendors|shop|shops|store|stores|market|marketplace|bazaar|dealer|quartermaster|outfitter|peddler|blacksmith|apothecary|supply\\s+post|trading\\s+post)\\b|" +
            "\\bwhere\\s+can\\s+i\\s+(?:buy|sell|trade|shop)\\b",
        RegexOption.IGNORE_CASE
    )

    private val COMMERCE_COMMIT_REGEX = Regex(
        "^\\s*(?:i\\s+|i'?ll\\s+|let\\s+me\\s+)?(?:buy|purchase|sell|pay|hand\\s+over|give)\\b|" +
            "\\bi'?ll\\s+take\\s+(?:\\d+|one|two|three|four|five|a|an|the)\\b",
        RegexOption.IGNORE_CASE
    )

    private val PHYSICAL_ACTION_REGEX = Regex(
        "^\\s*(?:(?:i|we)(?:'m|'ll|'d|\\s+am|\\s+will|\\s+try\\s+to|\\s+want\\s+to)?\\s+)?" +
            "(?:search|inspect|examine|check|look\\s+around|look\\s+at|investigate|pry|open|crack|climb|steal|pickpocket|pick\\s+the\\s+lock|" +
            "rest|sleep|make\\s+camp|wait|drink|quaff|eat|use|equip|read|study|sabotage|fortify|light|bar\\s+the|cut|sneak|hide|observe|watch)\\b",
        RegexOption.IGNORE_CASE
    )

    private val EXPLICIT_SPEECH_PREFIX_REGEX = Regex(
        "^\\s*(?:(?:i|we)(?:'m|'ll|'d|\\s+am|\\s+will|\\s+want\\s+to)?\\s+)?" +
            "(?:talk\\s+to|speak\\s+(?:to|with)|chat\\s+with|ask|tell|say\\s+to|say|greet|hail|whisper\\s+to|reply\\s+to|question|address)\\b",
        RegexOption.IGNORE_CASE
    )

    private val GREETING_REGEX = Regex(
        "^\\s*(?:hi|hello|hey|greetings|good\\s+(?:morning|afternoon|evening|day)|excuse\\s+me|pardon\\s+me|yo)\\b",
        RegexOption.IGNORE_CASE
    )

    private val ENV_META_QUERY_REGEX = Regex(
        "\\b(what\\s+do\\s+i\\s+see|where\\s+am\\s+i|what\\s+is\\s+here|where\\s+can\\s+i\\s+go|what\\s+are\\s+my\\s+options)\\b",
        RegexOption.IGNORE_CASE
    )

    fun parseBareOptionNumber(input: String): Int? {
        val m = BARE_OPTION_REGEX.matchEntire(input.trim()) ?: return null
        return m.groupValues[1].toIntOrNull()
    }

    fun isQuotedSpeech(input: String): Boolean {
        val t = input.trim()
        return t.startsWith("\"") || t.startsWith("'") ||
            (t.count { it == '"' } >= 2 && !EXPLICIT_TRAVEL_REGEX.containsMatchIn(t))
    }

    fun isNegated(input: String): Boolean = NEGATION_PREFIX_REGEX.containsMatchIn(input.trim())

    fun isExplicitExitCommand(input: String): Boolean = EXPLICIT_EXIT_REGEX.matches(input.trim())

    fun isExplicitTravelCommand(input: String): Boolean {
        val t = input.trim()
        if (t.isBlank() || isQuotedSpeech(t) || t.endsWith("?") || isNegated(t)) return false
        return EXPLICIT_TRAVEL_REGEX.containsMatchIn(t)
    }

    fun isMerchantSearchCommand(input: String): Boolean {
        val t = input.trim()
        if (t.isBlank() || isQuotedSpeech(t) || isNegated(t)) return false
        return MERCHANT_SEARCH_REGEX.containsMatchIn(t)
    }

    fun isVocativeNpcAddress(input: String, presentNpcs: List<NpcEntity>): Boolean {
        val t = input.trim()
        if (t.isBlank() || presentNpcs.isEmpty()) return false
        val low = t.lowercase()
        return presentNpcs.any { npc ->
            val full = npc.name.trim().lowercase()
            val first = full.split(" ").firstOrNull().orEmpty()
            val patterns = listOfNotNull(
                full.takeIf { it.length >= 3 },
                first.takeIf { it.length >= 3 }
            )
            patterns.any { p ->
                Regex("^\\s*${Regex.escape(p)}\\s*[,:!]").containsMatchIn(low)
            }
        }
    }

    fun isExplicitSpeech(input: String, presentNpcs: List<NpcEntity> = emptyList()): Boolean {
        val t = input.trim()
        if (t.isBlank()) return false
        if (parseBareOptionNumber(t) != null) return false
        if (isQuotedSpeech(t)) return true
        if (isExplicitTravelCommand(t) || isMerchantSearchCommand(t)) return false
        if (ENV_META_QUERY_REGEX.containsMatchIn(t)) return false
        if (GREETING_REGEX.containsMatchIn(t)) return true
        if (isVocativeNpcAddress(t, presentNpcs)) return true
        if (EXPLICIT_SPEECH_PREFIX_REGEX.containsMatchIn(t)) return true
        return false
    }

    fun classifyTopLevel(
        input: String,
        presentNpcs: List<NpcEntity> = emptyList()
    ): TopLevelKind {
        val t = input.trim()
        if (t.isBlank()) return TopLevelKind.GENERAL_NARRATION
        if (parseBareOptionNumber(t) != null) return TopLevelKind.BARE_OPTION_NUMBER
        if (isQuotedSpeech(t)) return TopLevelKind.EXPLICIT_SPEECH
        if (isExplicitExitCommand(t)) return TopLevelKind.EXPLICIT_EXIT
        if (isMerchantSearchCommand(t)) return TopLevelKind.MERCHANT_SEARCH
        if (isExplicitTravelCommand(t)) return TopLevelKind.EXPLICIT_TRAVEL
        if (!isNegated(t) && AttackDetector.isAttackIntent(t)) return TopLevelKind.COMBAT_ACTION
        if (QuestOfferRouter.detectIntent(t) != QuestOfferRouter.IntentKind.NONE) return TopLevelKind.QUEST_ACTION
        if (!isNegated(t) && !t.endsWith("?") && COMMERCE_COMMIT_REGEX.containsMatchIn(t)) return TopLevelKind.COMMERCE_ACTION
        if (!isNegated(t) && !t.endsWith("?") && PHYSICAL_ACTION_REGEX.containsMatchIn(t)) return TopLevelKind.PHYSICAL_WORLD_ACTION
        if (isExplicitSpeech(t, presentNpcs)) return TopLevelKind.EXPLICIT_SPEECH
        return TopLevelKind.GENERAL_NARRATION
    }

    /**
     * True when the player input is a world/DM action that MUST NOT be swallowed into
     * implicit single-NPC dialogue in NARRATION mode.
     */
    fun blocksImplicitNpcTalk(input: String, presentNpcs: List<NpcEntity> = emptyList()): Boolean {
        return when (classifyTopLevel(input, presentNpcs)) {
            TopLevelKind.BARE_OPTION_NUMBER,
            TopLevelKind.EXPLICIT_EXIT,
            TopLevelKind.EXPLICIT_TRAVEL,
            TopLevelKind.MERCHANT_SEARCH,
            TopLevelKind.QUEST_ACTION,
            TopLevelKind.COMMERCE_ACTION,
            TopLevelKind.COMBAT_ACTION,
            TopLevelKind.PHYSICAL_WORLD_ACTION -> true
            TopLevelKind.EXPLICIT_SPEECH,
            TopLevelKind.GENERAL_NARRATION -> ENV_META_QUERY_REGEX.containsMatchIn(input.trim())
        }
    }
}
