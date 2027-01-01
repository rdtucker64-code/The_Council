package com.dmgallery.campfire

import com.dmgallery.campfire.search.SearchIntentRouter
import com.dmgallery.campfire.search.SearchToolSpine
import java.util.Locale

enum class GatedTool {
    SEARCH,
    CALCULATE,
    KB_WRITE,
    DATE_TIME,
    PHONE,
    CONTACTS,
    IMAGE_GEN,
    MUSIC_GEN,
    DOCS_OCR,
    ESTIMATOR
}

/**
 * Trigger-word tool gate for general chat.
 *
 * Attached tools = (profile toggles) intersect (tools whose trigger words match the user message).
 * Defaults to emptySet() on greetings and pure device commands; attaches SEARCH on substantive
 * turns when web or offline search is enabled so the model (and its thinking step) can look up
 * specifics whenever unsure.
 *
 * Note:
 * - headerCheck is NOT exposed as a tool; the app calls it deterministically when Session Facts
 *   contain all required inputs.
 * - ChatClarificationTools is NOT attached as a tool; CLARIFY: markers in plain text still work.
 */
object ToolGate {

    // Explicit arithmetic expression (ignoring lumber/building dimensions like 2x6, 2x10, 28x64)
    private val EXPLICIT_MATH_EXPR_REGEX = Regex(
        """\b\d+(?:\.\d+)?\s*(?:\+|/|(?<!\w)-(?!\w)|\*|\^|=)\s*\d+"""
    )

    private val CALCULATE_KEYWORDS = Regex(
        """(?i)\b(calculate|calc|compute|convert|how\s+many|total\s+(?:cost|length|area|volume|feet|inches|gallons|pounds|acres)|add\s+up|sum\s+of|multiply|divide|percentage|percent\s+of|board\s*feet|boardfeet|cubic\s*yards?|cuyd|square\s*feet|sqft|pythag|sqrt|ohms?|watts?|amps?|ft[\-\s]?lb|newton[\-\s]?meters?|celsius|fahrenheit|psi\s+to\s+bar|bar\s+to\s+psi|acres?)\b"""
    )

    private val KB_READ_REGEX = Regex(
        """(?i)\b(my\s+notes?|knowledge\s+base|what\s+did\s+i\s+save|look\s+up\s+my|check\s+my\s+notes?|list\s+my\s+notes?|read\s+my\s+note|from\s+my\s+notes?)\b"""
    )

    private val KB_WRITE_REGEX = Regex(
        """(?i)\b(save\s+(?:this|that|a\s+note|note|to\s+notes?|to\s+my\s+notes?)|remember\s+this|add\s+to\s+my\s+notes?|create\s+a\s+note|rename\s+(?:the\s+)?note|update\s+(?:the\s+|my\s+)?note|edit\s+(?:the\s+|my\s+)?note|log\s+this\s+to\s+my\s+notes?)\b"""
    )

    private val DATE_TIME_REGEX = Regex(
        """(?i)\b(what\s+time|time\s+is\s+it|current\s+time|time\s*zone|exact\s+time)\b"""
    )

    private val PHONE_TOOLS_REGEX = Regex(
        """(?i)\b(remind\s+me|set\s+(?:a\s+|an\s+)?(?:reminder|alarm|timer)|add\s+(?:a\s+)?(?:reminder|calendar\s+event|event)|calendar|samsung\s+notes?|schedule\s+.+\b(?:at|on|tomorrow|next|for)\b)\b"""
    )

    private val CONTACTS_REGEX = Regex(
        """(?i)\b(send\s+(?:a\s+)?(?:text|sms|message|email)|text\s+[A-Z]?[a-z]{2,}|email\s+[A-Z]?[a-z]{2,}|compose\s+(?:an?\s+)?email|(?:read|check|show|list|get|find|view|see|open|any|last|recent|latest)\s+(?:my\s+|the\s+|any\s+)?(?:texts?|sms|text\s+messages?|messages?)|did\s+\w+\s+text|(?:texts?|sms|text\s+messages?)\s+from\b|(?:delete|remove|clear)\s+(?:that\s+|the\s+|a\s+|my\s+|last\s+|recent\s+)?(?:text|sms|text\s+message|message)\b|(?:list|show|read|view|check|search|find|get|look\s+up|open)\s+(?:my\s+|all\s+)?contacts?\b|contact\s+(?:for|info|details|number|card)\b|(?:phone|cell|mobile)\s+number\s+(?:for|of)\b|what(?:'s|\s+is)\s+[a-z]+(?:'s)?\s+(?:phone\s+|cell\s+|mobile\s+)?number\b|who\s+is\s+in\s+my\s+contacts|call\s+info\s+for\b|(?:add|create|save|new)\s+(?:a\s+|new\s+)?contact\b|(?:add|save)\s+[a-z]+\s+(?:to\s+|in\s+)?(?:my\s+)?contacts\b|(?:edit|update|change|modify|rename)\s+(?:a\s+|the\s+|my\s+)?contact\b|(?:update|change|edit)\s+[a-z]+(?:'s)?\s+(?:phone\s+|cell\s+|mobile\s+)?(?:number|contact)\b|(?:delete|remove)\s+(?:a\s+|the\s+|my\s+)?contact\b|(?:delete|remove)\s+[a-z]+\s+from\s+(?:my\s+)?contacts\b|(?:do\s+you|can\s+you|are\s+you\s+able\s+to)\s+(?:access|read|see|check|use|send|delete|edit|add|list|manage)\s+(?:my\s+)?(?:phone(?:\s+data)?|contacts?|texts?|sms|text\s+messages?|messages?)\b)"""
    )

    fun hasContactsOrSmsIntent(userMessage: String): Boolean {
        val trimmed = userMessage.trim()
        if (trimmed.isBlank()) return false
        return CONTACTS_REGEX.containsMatchIn(trimmed)
    }

    private val IMAGE_GEN_REGEX = Regex(
        """(?i)\b(draw\s+(?:me\s+)?(?:a|an|the)?|generate\s+(?:an?\s+)?(?:image|picture|photo|illustration)|create\s+(?:an?\s+)?(?:image|picture|illustration)|make\s+(?:a\s+)?picture|paint\s+(?:a\s+)?(?:picture|scene|portrait)|photorealistic\s+image)\b"""
    )

    private val MUSIC_GEN_REGEX = Regex(
        """(?i)\b(generate\s+(?:a\s+)?(?:music|song|beat|loop|track|riff)|make\s+(?:a\s+)?(?:beat|music\s+loop|chiptune|song)|compose\s+(?:a\s+)?(?:song|melody|loop)|music\s+loop)\b"""
    )

    private val EXPLICIT_SEARCH_INTENT_REGEX = Regex(
        """(?i)\b(web\s*search|look\s+up|search(?:\s+(?:online|the\s+web|for|my\s+notes?|kiwix|irc|the\s+code\s*book))?|find\s+online|check\s+(?:online|my\s+notes?|kiwix|irc|the\s+code\s*book)|deep\s+research|research|prices?\s+(?:of|for)|specs?\s+for|compare|versus|vs\.?|latest|current\s+(?:price|cost|weather|news|specs)|irc\s+(?:code|table)|building\s+code)\b"""
    )

    private val PURE_MATH_LEAD_REGEX = Regex(
        """(?i)^(?:calculate|calc|compute|convert|add\s+up|sum\s+of|multiply|divide|what(?:'s|\s+is)\s+\d)\b"""
    )

    private val ESTIMATOR_TOOL_REGEX = Regex(
        """(?i)\b(start\s+(?:an?\s+|new\s+)?(?:estimate|bid|quote|takeoff)|new\s+(?:estimate|bid|quote)|open\s+(?:my\s+|the\s+)?(?:estimate|estimator|bid|quote)|review\s+(?:my\s+|the\s+)?(?:estimate|bid|quote)|estimate\s+for|quote\s+for|bid\s+for|cost\s+estimator)\b"""
    )

    fun selectTools(
        userMessage: String,
        profile: ProfileEntity?,
        hasAttachment: Boolean = false,
        allowEstimatorTool: Boolean = false,
        searchForceRouted: Boolean = false
    ): Set<GatedTool> {
        val trimmed = userMessage.trim()
        if (trimmed.isBlank()) {
            return if (hasAttachment) setOf(GatedTool.DOCS_OCR) else emptySet()
        }

        val selected = LinkedHashSet<GatedTool>()

        // Profile capability caps (existing saved custom profiles keep their saved toggles — Amendment 5)
        val searchAllowed = SearchToolSpine.isSearchEnabledForProfile(profile)
        val contactsAllowed = profile?.contactsEnabled == true
        val phoneAllowed = profile?.phoneToolsEnabled == true
        val imageAllowed = profile?.imageGenEnabled == true
        val musicAllowed = profile?.musicGenEnabled == true

        // 1. Math / Calculate (never triggered by lumber dimensions like 2x6 / 2x10 alone)
        val withoutLumberDims = trimmed.replace(Regex("""(?i)\b\d+\s*x\s*\d+\b"""), " ")
        if (EXPLICIT_MATH_EXPR_REGEX.containsMatchIn(withoutLumberDims) ||
            CALCULATE_KEYWORDS.containsMatchIn(trimmed)
        ) {
            selected.add(GatedTool.CALCULATE)
        }

        // 2. Knowledge Base write (explicit save/edit/rename only; KB reads go through unified SEARCH)
        if (KB_WRITE_REGEX.containsMatchIn(trimmed)) {
            selected.add(GatedTool.KB_WRITE)
        }

        // 3. Date / Time (date is already in prompt; only gate on clock time / timezone)
        if (DATE_TIME_REGEX.containsMatchIn(trimmed)) {
            selected.add(GatedTool.DATE_TIME)
        }

        // 4. Phone / Reminders / Calendar (also include DATE_TIME so reminders can check current time)
        if (phoneAllowed && PHONE_TOOLS_REGEX.containsMatchIn(trimmed)) {
            selected.add(GatedTool.PHONE)
            selected.add(GatedTool.DATE_TIME)
        }

        // 5. Contacts / SMS / Gmail
        if (contactsAllowed && CONTACTS_REGEX.containsMatchIn(trimmed)) {
            selected.add(GatedTool.CONTACTS)
        }

        // 6. Image Generation
        if (imageAllowed && IMAGE_GEN_REGEX.containsMatchIn(trimmed)) {
            selected.add(GatedTool.IMAGE_GEN)
        }

        // 7. Music Generation
        if (musicAllowed && MUSIC_GEN_REGEX.containsMatchIn(trimmed)) {
            selected.add(GatedTool.MUSIC_GEN)
        }

        // 8. Attached Documents & OCR
        if (hasAttachment) {
            selected.add(GatedTool.DOCS_OCR)
        }

        // 9. Estimator launch/review tool (opt-in for phone agent overlay; off in general chat)
        if (allowEstimatorTool && ESTIMATOR_TOOL_REGEX.containsMatchIn(trimmed)) {
            selected.add(GatedTool.ESTIMATOR)
        }

        // 10. Unified Search: attach on substantive turns, explicit search/KB-read intent, AND
        //     force-routed turns (Item 2: keep GatedTool.SEARCH attached on force-routed turns so
        //     the model's tool list stays truthful; single-injection is enforced in SearchTool's
        //     pre-fetched cache guard rather than by detaching the tool).
        val hasExplicitSearchOrKbRead =
            SearchIntentRouter.extractExplicitSearch(trimmed) != null ||
                EXPLICIT_SEARCH_INTENT_REGEX.containsMatchIn(trimmed)
        val isPureSingleLocalAction = selected.isNotEmpty() && !hasExplicitSearchOrKbRead && (
            (selected == setOf(GatedTool.CALCULATE) && PURE_MATH_LEAD_REGEX.containsMatchIn(trimmed)) ||
                selected == setOf(GatedTool.KB_WRITE) ||
                selected == setOf(GatedTool.DATE_TIME) ||
                selected == setOf(GatedTool.ESTIMATOR) ||
                (selected == setOf(GatedTool.DOCS_OCR) && !trimmed.contains("?"))
            )
        if (searchAllowed && (
                searchForceRouted || (
                    !DynamicRetriever.shouldSkipRetrieval(trimmed) &&
                        !isPureDeviceOrMediaCommand(trimmed) &&
                        (selected.isEmpty() || hasExplicitSearchOrKbRead || !isPureSingleLocalAction)
                    )
                )
        ) {
            selected.add(GatedTool.SEARCH)
        }

        return selected
    }

    /**
     * Returns true when the user message is purely a phone/media action command
     * so DynamicRetriever can skip web/library search.
     */
    fun isPureDeviceOrMediaCommand(userMessage: String): Boolean {
        val trimmed = userMessage.trim()
        if (trimmed.isBlank()) return false
        val lower = trimmed.lowercase(Locale.ROOT)
        if (IMAGE_GEN_REGEX.containsMatchIn(trimmed) && !lower.contains("?")) return true
        if (MUSIC_GEN_REGEX.containsMatchIn(trimmed) && !lower.contains("?")) return true
        if (PHONE_TOOLS_REGEX.containsMatchIn(trimmed) && !lower.contains("?")) return true
        if (CONTACTS_REGEX.containsMatchIn(trimmed) && !lower.contains("?")) return true
        return false
    }
}
