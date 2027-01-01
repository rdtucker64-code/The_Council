package com.dmgallery.campfire

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

data class ZimHit(
    val title: String,
    val path: String,
    val snippet: String,
    val archivePath: String,
    val archiveFilename: String
)

object HtmlStripper {
    fun stripHtml(rawHtml: String): String {
        if (rawHtml.isBlank()) return ""
        return CodeBookHtmlFormatter.formatHtmlToPlainText(rawHtml)
    }
}

/**
 * Internal Kiwix archive helper retained behind UnifiedSearchRouter and Deep Research.
 * Not a model-facing ToolSet (all model search flows through SearchTool.search).
 */
class KiwixTools(
    private val context: Context,
    private val allowedCategories: List<String>,
    private val bookDao: KiwixBookDao,
    private val onSources: (String, List<String>) -> Unit = { _, _ -> }
) {

    @Volatile
    private var lastHits: List<ZimHit> = emptyList()

    init {
        Log.d("KiwixTool", "KiwixTools created: allowed=$allowedCategories")
    }

    fun searchKiwixLibrary(query: String): String {
        Log.d("KiwixTool", "called: query=$query allowed=$allowedCategories")
        return runBlocking(Dispatchers.IO) {
            try {
                ZimArchiveManager.initNative(context)
                val allCategoryFiles = ZimArchiveManager.getFilesForCategories(context, allowedCategories, bookDao)
                    .ifEmpty { ZimArchiveManager.findAllZimFiles(context) }

                // Separate general Kiwix reference lookup from the dedicated IRC Code Book search
                val files = allCategoryFiles.filterNot { CodeBookIndex.isCodeBookZim(it) }
                    .ifEmpty { allCategoryFiles }

                if (files.isEmpty()) return@runBlocking "No ZIM archives available on device."

                val hits = mutableListOf<ZimHit>()
                for (file in files) {
                    val fileHits = ZimArchiveManager.searchArchive(file, query, maxHits = 6)
                    for (h in fileHits) {
                        if (hits.none { it.path == h.path && it.archivePath == h.archivePath }) {
                            hits.add(h)
                        }
                    }
                }

                val distinctHits = hits.take(8)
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
                Log.e("KiwixTool", "search error: ${e.message}", e)
                "Kiwix search error: ${e.message}"
            }
        }
    }

    fun readKiwixArticle(number: Int): String {
        val hit = lastHits.getOrNull(number - 1)
            ?: return "No article with that number. Run searchKiwixLibrary first."
        Log.d("KiwixTool", "read: ${hit.title}")
        onSources("read", listOf("${hit.title} (${hit.archiveFilename})"))
        return runBlocking(Dispatchers.IO) {
            try {
                val rawHtml = ZimArchiveManager.readArticleHtml(hit.archivePath, hit.path, context)
                if (rawHtml.isNullOrBlank()) {
                    return@runBlocking "Could not read article '${hit.title}' from ${hit.archiveFilename}."
                }
                val cleanText = HtmlStripper.stripHtml(rawHtml).take(2500)
                "=== ${hit.title} (${hit.archiveFilename}) ===\n$cleanText"
            } catch (t: Throwable) {
                Log.e("KiwixTool", "read error: ${t.message}", t)
                "Could not read article: ${t.message}"
            }
        }
    }
}
