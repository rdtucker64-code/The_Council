package com.dmgallery.campfire

import android.util.Log
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

class KiwixTools(
    private val allowedCategories: List<String>,
    private val loadCategoryMap: suspend () -> Map<String, String>,
    private val onSources: (String, List<String>) -> Unit = { _, _ -> }
) : ToolSet {

    private var lastHits: List<KiwixHit> = emptyList()
    private fun titleScore(title: String, query: String): Int {
        val t = title.lowercase()
        val q = query.lowercase().trim()
        if (t == q) return 100
        val words = q.split(" ").filter { it.length > 1 }
        val matched = words.count { t.contains(it) }
        val starts = if (t.startsWith(q)) 30 else 0
        return matched * 10 + starts - t.length / 5
    }

    init {
        Log.d("KiwixTool", "KiwixTools created: allowed=$allowedCategories")
    }

    @Tool(description = "Search the offline reference library. Returns a numbered list of candidate articles with a short preview of each. Use readKiwixArticle to read the best ones.")
    fun searchKiwixLibrary(
        @ToolParam(description = "Short search keywords, 2 to 5 words, using the formal name of the subject") query: String
    ): String {
        Log.d("KiwixTool", "called: query=$query allowed=$allowedCategories thread=${Thread.currentThread().name}")
        if (allowedCategories.isEmpty()) return "No Kiwix categories are enabled for this profile."
        return runBlocking(Dispatchers.IO) {
            try {
                val map = loadCategoryMap()
                Log.d("KiwixTool", "categoryMap size=${map.size} categories=${map.values.distinct()}")
                val perCategory = allowedCategories.map { cat ->
                    KiwixClient.search(cat, query, map, max = 10)
                }
                val hits = (0 until 10)
                    .flatMap { i -> perCategory.mapNotNull { it.getOrNull(i) } }
                    .distinctBy { it.path }
                    .sortedByDescending { titleScore(it.title, query) }
                    .take(8)
                lastHits = hits
                Log.d("KiwixTool", "hits=${hits.size}")
                hits.forEach { Log.d("KiwixTool", "hit: ${it.title} | ${it.bookTitle}") }
                onSources(query, hits.map { "${it.title} (${it.bookTitle})" })
                if (hits.isEmpty()) return@runBlocking "No articles found for '$query'."
                val sb = StringBuilder("Candidate articles:\n")
                hits.forEachIndexed { i, hit ->
                    val preview = hit.snippet.take(200).ifBlank {
                        KiwixClient.fetchArticleText(hit, maxChars = 200).replace("\n", " ")
                    }
                    sb.append("${i + 1}. ${hit.title} (${hit.bookTitle}): $preview\n")
                }
                sb.toString()
            } catch (e: Exception) {
                Log.d("KiwixTool", "error: ${e::class.java.simpleName}: ${e.message}")
                "Kiwix search error: ${e.message}"
            }
        }
    }

    @Tool(description = "Read the full text of one article from the most recent search results, by its number in the list.")
    fun readKiwixArticle(
        @ToolParam(description = "The article number from the candidate list, for example 1") number: Int
    ): String {
        val hit = lastHits.getOrNull(number - 1)
            ?: return "No article with that number. Run searchKiwixLibrary first."
        Log.d("KiwixTool", "read: ${hit.title}")
        onSources("read", listOf("${hit.title} (${hit.bookTitle})"))
        return runBlocking(Dispatchers.IO) {
            try {
                "=== ${hit.title} (${hit.bookTitle}) ===\n" +
                        KiwixClient.fetchArticleText(hit, maxChars = 2500)
            } catch (e: Exception) {
                "Could not read the article: ${e.message}"
            }
        }
    }
}