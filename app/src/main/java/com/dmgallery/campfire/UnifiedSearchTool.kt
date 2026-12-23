package com.dmgallery.campfire

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import java.util.Locale

/**
 * Unified Search tool providing a single smart search interface for factual and reference queries:
 * 1. Live Web Search (if online and Web Access is enabled).
 * 2. Kiwix Offline Reference Library (if offline, web search is disabled/empty, or scope is kiwix).
 *
 * KB tools (personal notes & memories) are always available directly via kbSearch/kbList and are
 * deliberately excluded from smart search to keep personal notes separate and avoid redundant lookups.
 * Also exposes webSearch, readKiwixArticle, and searchKiwixLibrary directly to prevent "tool not found" loops.
 *
 * Note: @Tool methods intentionally avoid Kotlin default parameters because LiteRT-LM uses Java
 * reflection (Method.getParameters()), which treats all parameters on a reflected method as required.
 */
open class UnifiedSearchTool(
    private val context: Context,
    private val kiwixTools: KiwixTools?,
    private val webSearchTool: WebSearchTool?,
    private val onSources: (String) -> Unit = {},
    private val codeBookTool: CodeBookTool? = null,
    private val currentUserPrompt: () -> String = { "" }
) : ToolSet {

    open fun isOnline(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val network = cm?.activeNetwork ?: return false
            val capabilities = cm.getNetworkCapabilities(network) ?: return false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Throwable) {
            false
        }
    }

    @Tool(
        description = "Intelligently search for external facts, specifications, span tables, and reference information. " +
                "Automatically queries the live Web if connected and falls back to the Kiwix offline reference library."
    )
    fun smartSearch(
        @ToolParam(description = "Search query or topic to look up, e.g. '3-ply 2x8 Douglas Fir beam span'") query: String
    ): String = executeSearch(query, "auto")

    /**
     * Non-tool overload supporting explicit scope for programmatic callers and unit tests.
     */
    fun smartSearch(query: String, scope: String): String = executeSearch(query, scope)

    @Tool(
        description = "Search the live internet for facts, specifications, current events, product specs, or how-tos."
    )
    fun webSearch(
        @ToolParam(description = "Single plain text search query string to look up on the internet") query: String
    ): String = executeSearch(query, "auto")

    @Tool(
        description = "Run up to 4 independent search queries in parallel (for comparing options, researching multiple specs, or gathering sources quickly)."
    )
    fun multiSearch(
        @ToolParam(description = "List of 1 to 4 distinct search query strings to run concurrently") queries: List<String>
    ): String {
        val cleaned = queries
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(4)
        if (cleaned.isEmpty()) return "Please provide at least one valid search query."
        if (cleaned.size == 1) return executeSearch(cleaned[0], "auto")

        val results = runBlocking {
            coroutineScope {
                cleaned.map { q ->
                    async(Dispatchers.IO) {
                        q to executeSearch(q, "auto")
                    }
                }.awaitAll()
            }
        }
        return results.joinToString("\n\n") { (q, res) ->
            "=== Query: $q ===\n${res.take(1800)}"
        }
    }

    protected open fun executeSearch(query: String, scope: String): String {
        val q = query.trim()
        if (q.isBlank()) return "Please provide a valid search query."

        val scopeLower = scope.trim().lowercase()
        val results = StringBuilder()

        // 0. If this is a building code / IRC query and the IRC Code Book is installed, search the Code Book first
        if (codeBookTool != null &&
            (scopeLower == "code" || CodeBookTool.looksLikeCodeBookQuery(q, currentUserPrompt())) &&
            codeBookTool.hasCodeBookInstalled()
        ) {
            val codeRes = codeBookTool.searchCodeBook(q)
            if (codeRes.startsWith("=== IRC Code Book:") || codeRes.startsWith("[Span conversion:")) {
                return codeRes
            }
        }

        // 1. Live Web Search (when available, online, and not restricted to offline-only)
        val canWebSearch = webSearchTool != null && isOnline() && scopeLower != "kiwix"
        var webSuccess = false

        if (canWebSearch) {
            try {
                val webRes = webSearchTool.webSearch(q)
                if (webRes.isNotBlank() &&
                    !webRes.contains("No search results found", ignoreCase = true) &&
                    !webRes.contains("Search error", ignoreCase = true) &&
                    !webRes.contains("Web search unavailable", ignoreCase = true)
                ) {
                    onSources("Web search: \"$q\"")
                    results.append("=== Live Web Search Results (base specifics and part names on these sources; note any conflicts or gaps) ===\n")
                        .append(webRes).append("\n\n")
                    webSuccess = true
                    // In auto or web mode, if web search succeeded, return results immediately
                    if (scopeLower == "web" || scopeLower == "auto") {
                        return results.toString().trim()
                    }
                } else {
                    onSources("Web search \"$q\": no results")
                }
            } catch (t: Throwable) {
                android.util.Log.w("UnifiedSearchTool", "Web search failed: ${t.message}")
            }
        }

        // 2. Kiwix Offline Reference Library Search (as fallback or when requested)
        if (kiwixTools != null && (scopeLower == "kiwix" || !webSuccess)) {
            try {
                onSources("Kiwix offline search: \"$q\"")
                val kiwixCandidates = kiwixTools.searchKiwixLibrary(q)
                if (kiwixCandidates.startsWith("Candidate articles:", ignoreCase = true)) {
                    val firstArticle = kiwixTools.readKiwixArticle(1)
                    results.append("=== Kiwix Offline Library ===\n")
                        .append(kiwixCandidates).append("\n\n")
                        .append("Top Article Preview:\n").append(firstArticle).append("\n\n")
                } else if (!webSuccess && results.isBlank()) {
                    results.append(kiwixCandidates).append("\n")
                }
            } catch (t: Throwable) {
                android.util.Log.w("UnifiedSearchTool", "Kiwix search failed: ${t.message}")
            }
        }

        return if (results.isNotBlank()) results.toString().trim()
        else "No information found on the Web or Offline Library for \"$q\"."
    }

    @Tool(description = "Read the full text of an article from Kiwix offline reference library search results by its candidate number.")
    fun readKiwixArticle(
        @ToolParam(description = "The article number from the candidate list, for example 1") number: Int
    ): String {
        return kiwixTools?.readKiwixArticle(number) ?: "Kiwix offline library is not available."
    }

    @Tool(description = "Search the Kiwix offline reference library directly by keyword.")
    fun searchKiwixLibrary(
        @ToolParam(description = "Short search keywords, 1 to 3 words, using the core subject name") query: String
    ): String {
        if (codeBookTool != null &&
            CodeBookTool.looksLikeCodeBookQuery(query, currentUserPrompt()) &&
            codeBookTool.hasCodeBookInstalled()
        ) {
            val codeRes = codeBookTool.searchCodeBook(query)
            if (codeRes.startsWith("=== IRC Code Book:") || codeRes.startsWith("[Span conversion:")) {
                return codeRes
            }
        }
        val kiwixRes = kiwixTools?.searchKiwixLibrary(query)
        if (kiwixRes != null && kiwixRes.startsWith("Candidate articles:", ignoreCase = true)) {
            return kiwixRes
        }
        // If Kiwix had no matching articles and live Web Search is available, fall back to Web Search
        if (webSearchTool != null && isOnline()) {
            val webFallback = executeSearch(query, "web")
            if (!webFallback.startsWith("No information found", ignoreCase = true)) {
                return webFallback
            }
        }
        return kiwixRes ?: "Kiwix offline library is not available."
    }
}
