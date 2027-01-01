package com.dmgallery.campfire.search

import android.content.Context
import android.util.Log
import com.dmgallery.campfire.ChatDatabase
import com.dmgallery.campfire.GENERAL_KB_ID
import com.dmgallery.campfire.KbEntryDao
import com.dmgallery.campfire.KiwixBookDao
import com.dmgallery.campfire.ProfileEntity
import com.dmgallery.campfire.TurnGuard
import com.dmgallery.campfire.WebSearchTool
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolProvider
import com.google.ai.edge.litertlm.ToolSet
import com.google.ai.edge.litertlm.tool
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * The SINGLE model-facing search tool exposed across ALL assistant surfaces (main chat,
 * side-button overlay, and side chats/profiles).
 *
 * Exposes exactly ONE @Tool method: search(query: String).
 * All concrete providers (KB, Web on Wi-Fi, Kiwix Wikipedia+Appropedia, IRC Code Book) stay
 * behind [UnifiedSearchRouter].
 *
 * Never throws into the conversation turn. Enforces single-injection dedupe against any
 * pre-turn KB recall IDs and repeat queries within the same turn.
 */
class SearchTool(
    private val router: UnifiedSearchRouter,
    private val excludeNoteIds: Set<String> = emptySet(),
    private val onRoutingStatus: (String) -> Unit = {},
    private val onResult: (UnifiedSearchResult) -> Unit = {},
    preFetchedResult: UnifiedSearchResult? = null
) : ToolSet {

    private val executedOnce = AtomicBoolean(preFetchedResult != null)
    private val lastResult = AtomicReference<UnifiedSearchResult?>(preFetchedResult)

    @Tool(
        description = "Search Ryan's personal Knowledge Base notes, live Web (when on Wi-Fi), " +
            "offline Kiwix library (Wikipedia and Appropedia), and the IRC building code book " +
            "in parallel. Call this for factual questions, specs, building codes, current events, " +
            "or Ryan's projects."
    )
    fun search(
        @ToolParam(description = "Concise search query for the fact, spec, code section, or project")
        query: String
    ): String {
        val clean = query.trim()
        if (clean.isBlank()) {
            return SearchResultFormatter.format("", emptyList())
        }

        // Enforce at most one search injection per turn; return cached fenced result on repeat call.
        val previous = lastResult.get()
        if (previous != null && executedOnce.get()) {
            return previous.fencedBlock
        }

        return try {
            val scope = SearchIntentRouter.detectScope(clean)
            val result = router.searchBlocking(
                query = clean,
                scope = scope,
                excludeNoteIds = excludeNoteIds
            )
            executedOnce.set(true)
            lastResult.set(result)
            onRoutingStatus(result.routingStatusLine)
            onResult(result)
            result.fencedBlock
        } catch (t: Throwable) {
            try {
                Log.w("SearchTool", "Unexpected search failure isolated: ${t.message}")
            } catch (_: Throwable) {}
            val fallbackStatus = "Search · unavailable (nothing found)"
            onRoutingStatus(fallbackStatus)
            SearchResultFormatter.format(clean, emptyList())
        }
    }
}

/**
 * Result of guarded conversation creation with tools (Amendment 6).
 * Never silently falls back to tools = emptyList().
 */
data class ToolRegistrationResult<T>(
    val conversation: T?,
    val errorMessage: String? = null
)

/**
 * Single shared factory for unified search across Main Chat, Side-Button Overlay, and Side Chats.
 * Mirrors PhoneToolsSpine so every assistant surface gets identical single-tool exposure,
 * Wi-Fi-only web gating, failure isolation, and routing status reporting.
 */
object SearchToolSpine {

    const val SEARCH_DISABLED_STATUS = "Search: disabled in this profile"
    const val TOOL_REGISTRATION_USER_ERROR =
        "Search and tools couldn't be attached for this turn — please try again."

    /**
     * Returns true when a profile allows unified search.
     * Existing saved custom profiles with all search toggles explicitly false stay disabled
     * (Amendment 5); null profile defaults to enabled.
     */
    fun isSearchEnabledForProfile(profile: ProfileEntity?): Boolean {
        return profile == null ||
            profile.webSearchEnabled ||
            profile.smartSearchEnabled ||
            profile.kiwixEnabled
    }

    fun isWebAllowedForProfile(profile: ProfileEntity?): Boolean {
        return profile == null || profile.webSearchEnabled
    }

    fun buildRouter(
        context: Context,
        kbDao: KbEntryDao,
        bookDao: KiwixBookDao?,
        profile: ProfileEntity?,
        turnGuard: TurnGuard?,
        wifiChecker: WifiConnectivityChecker = AndroidWifiConnectivityChecker(context),
        kbId: String = GENERAL_KB_ID
    ): UnifiedSearchRouter {
        val allowedCategories = profile?.kiwixCategories.orEmpty()
            .split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }

        return UnifiedSearchRouter(
            kbProvider = KbSearchProvider(kbDao = kbDao, kbId = kbId),
            webProvider = WebSearchProvider(
                webSearchTool = WebSearchTool(turnGuard = turnGuard),
                turnGuard = turnGuard
            ),
            kiwixProvider = KiwixSearchProvider(
                context = context,
                bookDao = bookDao,
                allowedCategories = allowedCategories
            ),
            ircProvider = IrcCodeBookProvider(
                context = context,
                bookDao = bookDao
            ),
            wifiChecker = wifiChecker,
            webEnabled = isWebAllowedForProfile(profile)
        )
    }

    fun buildRouterFromDatabase(
        context: Context,
        database: ChatDatabase,
        profile: ProfileEntity?,
        turnGuard: TurnGuard?,
        wifiChecker: WifiConnectivityChecker = AndroidWifiConnectivityChecker(context)
    ): UnifiedSearchRouter = buildRouter(
        context = context,
        kbDao = database.kbEntryDao(),
        bookDao = database.kiwixBookDao(),
        profile = profile,
        turnGuard = turnGuard,
        wifiChecker = wifiChecker
    )

    fun buildSearchToolSet(
        router: UnifiedSearchRouter,
        excludeNoteIds: Set<String> = emptySet(),
        onRoutingStatus: (String) -> Unit = {},
        onResult: (UnifiedSearchResult) -> Unit = {},
        preFetchedResult: UnifiedSearchResult? = null
    ): SearchTool = SearchTool(
        router = router,
        excludeNoteIds = excludeNoteIds,
        onRoutingStatus = onRoutingStatus,
        onResult = onResult,
        preFetchedResult = preFetchedResult
    )

    fun buildSearchToolProvider(
        router: UnifiedSearchRouter,
        excludeNoteIds: Set<String> = emptySet(),
        onRoutingStatus: (String) -> Unit = {},
        onResult: (UnifiedSearchResult) -> Unit = {},
        preFetchedResult: UnifiedSearchResult? = null
    ): ToolProvider? = try {
        tool(
            buildSearchToolSet(
                router = router,
                excludeNoteIds = excludeNoteIds,
                onRoutingStatus = onRoutingStatus,
                onResult = onResult,
                preFetchedResult = preFetchedResult
            )
        )
    } catch (t: Throwable) {
        try {
            Log.e("SearchToolSpine", "Failed to build SearchTool provider: ${t.message}", t)
        } catch (_: Throwable) {}
        null
    }

    /**
     * Amendment 6: Guarded conversation creation when tools are attached.
     * Logs the failure and returns a plain-language user error instead of silently retrying
     * with tools = emptyList().
     */
    inline fun <T> createConversationOrSurfaceToolError(
        hasTools: Boolean,
        onStatus: (String) -> Unit = {},
        create: () -> T
    ): ToolRegistrationResult<T> {
        return try {
            ToolRegistrationResult(conversation = create())
        } catch (t: Throwable) {
            try {
                Log.e("SearchToolSpine", "Conversation creation with tools failed (hasTools=$hasTools): ${t.message}", t)
            } catch (_: Throwable) {}
            val msg = if (hasTools) {
                TOOL_REGISTRATION_USER_ERROR
            } else {
                "Could not start the model turn — please try again."
            }
            onStatus(msg)
            ToolRegistrationResult(conversation = null, errorMessage = msg)
        }
    }
}

/**
 * Item 1b: Deterministic plain-text pseudo-tool-call interceptor shared by Main Chat and Overlay.
 *
 * When a small on-device model writes literal `search(query="...")` as plain reply text instead
 * of emitting a native tool call, this interceptor:
 * 1. Detects the pseudo-call (tolerating quote/spacing/positional variants) while strictly
 *    ignoring fenced (```...```) and inline (`...`) code blocks.
 * 2. Strips the fake syntax from displayed text.
 * 3. Drives at most ONE intercepted search + second model pass per turn. If pass 2 still emits
 *    a pseudo-call, it strips the syntax and falls back to an honest no-results reply — never
 *    looping and never displaying raw pseudo-call text.
 */
data class PseudoSearchCall(
    val query: String,
    val rawMatch: String
)

data class InterceptedTurnResult(
    val finalReply: String,
    val searchResult: UnifiedSearchResult? = null,
    val intercepted: Boolean = false,
    val secondPassHadPseudoCall: Boolean = false
)

object PseudoToolCallInterceptor {

    const val HONEST_NO_RESULTS_REPLY =
        "I couldn't find verified results for that right now."

    // Matches fenced code blocks (```...```) or inline code spans (`...`) so code quotes are ignored.
    private val CODE_SEGMENT_REGEX = Regex("""```[\s\S]*?(?:```|$)|`[^`\n]*`""")

    // Matches plain-text search pseudo-calls:
    //   search(query="...") / search(query='...') / search( query = "..." ) / search("...") / search('...') / search(q="...")
    private val PSEUDO_CALL_REGEX = Regex(
        """(?i)(?<![A-Za-z0-9_])search\s*\(\s*(?:(?:query|q)\s*=\s*)?(?:"((?:[^"\\]|\\.)*)"|'((?:[^'\\]|\\.)*)')\s*\)\s*;?"""
    )

    // Matches a trailing partial pseudo-call while tokens are still streaming in.
    private val TRAILING_PARTIAL_PSEUDO_CALL_REGEX = Regex(
        """(?i)(?<![A-Za-z0-9_])search\s*\(\s*(?:(?:query|q)\s*=\s*)?(?:["'][^"'\n]*)?$"""
    )

    private data class TextSegment(val text: String, val isCode: Boolean)

    private fun splitCodeSegments(input: String): List<TextSegment> {
        if (input.isEmpty()) return emptyList()
        val segments = mutableListOf<TextSegment>()
        var cursor = 0
        for (m in CODE_SEGMENT_REGEX.findAll(input)) {
            if (m.range.first > cursor) {
                segments.add(TextSegment(input.substring(cursor, m.range.first), isCode = false))
            }
            segments.add(TextSegment(m.value, isCode = true))
            cursor = m.range.last + 1
        }
        if (cursor < input.length) {
            segments.add(TextSegment(input.substring(cursor), isCode = false))
        }
        return segments
    }

    /**
     * Returns the first plain-text `search(...)` pseudo-call outside fenced/inline code blocks,
     * or null if none is present.
     */
    fun detect(reply: String): PseudoSearchCall? {
        if (reply.isBlank() || !reply.contains("search", ignoreCase = true)) return null
        for (seg in splitCodeSegments(reply)) {
            if (seg.isCode) continue
            val m = PSEUDO_CALL_REGEX.find(seg.text) ?: continue
            val rawQuery = (m.groupValues[1].ifEmpty { m.groupValues[2] })
                .replace("\\\"", "\"")
                .replace("\\'", "'")
                .trim()
            if (rawQuery.isNotBlank()) {
                return PseudoSearchCall(query = rawQuery, rawMatch = m.value)
            }
        }
        return null
    }

    /**
     * Strips all plain-text `search(...)` pseudo-calls outside code blocks while preserving
     * fenced/inline code examples verbatim.
     */
    fun stripFromDisplay(reply: String): String {
        if (reply.isBlank() || !reply.contains("search", ignoreCase = true)) return reply.trim()
        val rebuilt = buildString {
            for (seg in splitCodeSegments(reply)) {
                if (seg.isCode) {
                    append(seg.text)
                } else {
                    append(PSEUDO_CALL_REGEX.replace(seg.text, ""))
                }
            }
        }
        return rebuilt
            .replace(Regex("""[ \t]{2,}"""), " ")
            .replace(Regex("""(?m)^[ \t]+$"""), "")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()
    }

    /**
     * Strips complete and trailing partial plain-text pseudo-calls while streaming so fake
     * syntax never flashes in the live reply bubble.
     */
    fun stripStreamingPreview(partialReply: String): String {
        val withoutComplete = stripFromDisplay(partialReply)
        if (withoutComplete.isBlank() || !withoutComplete.contains("search", ignoreCase = true)) {
            return withoutComplete
        }
        val segments = splitCodeSegments(withoutComplete)
        if (segments.isEmpty() || segments.last().isCode) return withoutComplete
        val updatedLast = TRAILING_PARTIAL_PSEUDO_CALL_REGEX.replace(segments.last().text, "")
        return buildString {
            for (i in 0 until segments.lastIndex) append(segments[i].text)
            append(updatedLast)
        }.trim()
    }

    /**
     * Executes at most ONE intercepted search + second model pass when [pass1Reply] contains
     * a plain-text `search(...)` pseudo-call. If [pass2Generator] still emits a pseudo-call,
     * it strips the syntax and returns an honest no-results reply without looping.
     */
    suspend fun resolveWithSingleIntercept(
        pass1Reply: String,
        allowSearch: Boolean,
        alreadyForceRouted: Boolean,
        router: UnifiedSearchRouter?,
        excludeNoteIds: Set<String> = emptySet(),
        onRoutingStatus: (String) -> Unit = {},
        pass2Generator: suspend (UnifiedSearchResult) -> String
    ): InterceptedTurnResult {
        val detected = detect(pass1Reply)
            ?: return InterceptedTurnResult(finalReply = pass1Reply.trim(), intercepted = false)

        if (!allowSearch || alreadyForceRouted || router == null) {
            val stripped = stripFromDisplay(pass1Reply)
            return InterceptedTurnResult(
                finalReply = stripped.ifBlank { HONEST_NO_RESULTS_REPLY },
                intercepted = false
            )
        }

        val scope = SearchIntentRouter.detectScope(detected.query)
        val searchRes = router.search(
            query = detected.query,
            scope = scope,
            excludeNoteIds = excludeNoteIds
        )
        onRoutingStatus(searchRes.routingStatusLine)

        val pass2Raw = pass2Generator(searchRes)
        val pass2Pseudo = detect(pass2Raw)
        if (pass2Pseudo != null) {
            // Never loop: strip raw syntax and answer honestly without results if empty.
            val stripped2 = stripFromDisplay(pass2Raw)
            return InterceptedTurnResult(
                finalReply = stripped2.ifBlank { HONEST_NO_RESULTS_REPLY },
                searchResult = searchRes,
                intercepted = true,
                secondPassHadPseudoCall = true
            )
        }

        val clean2 = pass2Raw.trim()
        return InterceptedTurnResult(
            finalReply = clean2.ifBlank { HONEST_NO_RESULTS_REPLY },
            searchResult = searchRes,
            intercepted = true,
            secondPassHadPseudoCall = false
        )
    }
}
