package com.dmgallery.campfire

import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.io.File

data class ZimHit(
    val title: String,
    val path: String,
    val snippet: String,
    val archivePath: String,
    val archiveFilename: String
)

object HtmlStripper {
    private val STYLE_REGEX = Regex("(?i)<style.*?>.*?</style>", RegexOption.DOT_MATCHES_ALL)
    private val SCRIPT_REGEX = Regex("(?i)<script.*?>.*?</script>", RegexOption.DOT_MATCHES_ALL)
    private val NAV_REGEX = Regex("(?i)<(nav|header|footer|table|form).*?>.*?</(nav|header|footer|table|form)>", RegexOption.DOT_MATCHES_ALL)
    private val TAG_REGEX = Regex("<[^>]*>")

    fun stripHtml(rawHtml: String): String {
        if (rawHtml.isBlank()) return ""

        var clean = rawHtml
        clean = STYLE_REGEX.replace(clean, "")
        clean = SCRIPT_REGEX.replace(clean, "")
        clean = NAV_REGEX.replace(clean, "")

        val plainText = try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                android.text.Html.fromHtml(clean, android.text.Html.FROM_HTML_MODE_LEGACY).toString()
            } else {
                @Suppress("DEPRECATION")
                android.text.Html.fromHtml(clean).toString()
            }
        } catch (_: Exception) {
            TAG_REGEX.replace(clean, "")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&nbsp;", " ")
        }

        return plainText
            .lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .joinToString("\n")
    }
}

class KiwixTools(
    private val context: Context,
    private val allowedCategories: List<String>,
    private val bookDao: KiwixBookDao,
    private val onSources: (String, List<String>) -> Unit = { _, _ -> }
) : ToolSet {

    private var lastHits: List<ZimHit> = emptyList()

    init {
        Log.d("KiwixTool", "KiwixTools created: allowed=$allowedCategories")
    }

    @Tool(description = "Search the offline reference library by keywords. Returns a numbered list of candidate articles. Use readKiwixArticle to read the best ones.")
    fun searchKiwixLibrary(
        @ToolParam(description = "Short search keywords, 1 to 3 words, using the core subject name") query: String
    ): String {
        Log.d("KiwixTool", "called: query=$query allowed=$allowedCategories")
        return runBlocking(Dispatchers.IO) {
            try {
                val archives = ZimArchiveManager.getArchivesForCategories(context, allowedCategories, bookDao)
                    .ifEmpty { ZimArchiveManager.getAllArchives(context) }

                if (archives.isEmpty()) return@runBlocking "No ZIM archives available on device."

                val hits = mutableListOf<ZimHit>()
                val cleanQuery = query.trim().replace(Regex("[\"'`]+"), "")

                // 1. Try exact query first
                val searchTerms = mutableListOf(cleanQuery)

                // 2. Add keyword fallbacks (strip stop words)
                val stopWords = setOf("the", "of", "and", "to", "a", "in", "for", "on", "with", "as", "by", "timeline", "history")
                val coreWords = cleanQuery.split(Regex("\\s+")).filter { it.lowercase() !in stopWords && it.length > 2 }
                if (coreWords.isNotEmpty()) {
                    searchTerms.add(coreWords.joinToString(" "))
                    searchTerms.addAll(coreWords)
                }

                for (archive in archives) {
                    try {
                        var foundForArchive = 0
                        for (term in searchTerms.distinct()) {
                            if (foundForArchive >= 5 || term.isBlank()) continue
                            val iter = archive.findByTitle(term)
                            var count = 0
                            while (iter.hasNext() && count < 5 && foundForArchive < 5) {
                                val entry = iter.next()
                                val title = entry.title
                                val path = entry.path
                                if (title.isNotBlank() && path.isNotBlank()) {
                                    val hit = ZimHit(title, path, "", archive.filename, File(archive.filename).name)
                                    if (hits.none { it.path == path && it.archivePath == hit.archivePath }) {
                                        hits.add(hit)
                                        foundForArchive++
                                        count++
                                    }
                                }
                            }
                        }
                    } catch (t: Throwable) {
                        Log.e("KiwixTool", "Error searching archive ${archive.filename}:${t.message}")
                    }
                }

                val distinctHits = hits.distinctBy { "${it.archivePath}:${it.path}" }.take(8)
                lastHits = distinctHits

                onSources(query, distinctHits.map { "${it.title} (${it.archiveFilename})" })
                if (distinctHits.isEmpty()) return@runBlocking "No articles found for '$query'."

                val sb = StringBuilder("Candidate articles:\n")
                distinctHits.forEachIndexed { i, hit ->
                    sb.append("${i + 1}. ${hit.title} (${hit.archiveFilename})\n")
                }
                sb.append("\nCall readKiwixArticle with the article number (1..${distinctHits.size}) to read its full text.")
                sb.toString()
            } catch (e: Exception) {
                Log.e("KiwixTool", "search error: ${e.message}")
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
        onSources("read", listOf("${hit.title} (${hit.archiveFilename})"))
        return runBlocking(Dispatchers.IO) {
            try {
                val archive = ZimArchiveManager.getOrOpenArchive(hit.archivePath)
                    ?: return@runBlocking "Could not open ZIM archive."
                var entry = archive.getEntryByPath(hit.path)
                var hops = 0
                while (entry.isRedirect && hops < 5) {
                    entry = entry.redirectEntry
                    hops++
                }
                val rawHtml = try {
                    val item = entry.getItem(true)
                    val rawBytes = item.data.data
                    String(rawBytes, Charsets.UTF_8)
                } catch (t: Throwable) {
                    return@runBlocking "Could not read article: ${t.message}"
                }
                val cleanText = HtmlStripper.stripHtml(rawHtml).take(2500)

                "=== ${hit.title} (${hit.archiveFilename}) ===\n$cleanText"
            } catch (t: Throwable) {
                "Could not read article: ${t.message}"
            }
        }
    }
}
