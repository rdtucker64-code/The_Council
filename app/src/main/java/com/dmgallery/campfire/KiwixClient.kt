package com.dmgallery.campfire

import android.text.Html
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class KiwixBook(
    val title: String,
    val name: String,   // undated, e.g. diy.stackexchange.com_en_all
    val id: String,     // dated, e.g. diy.stackexchange.com_en_all_2026-08
    val category: String?
)

data class KiwixHit(
    val title: String,
    val snippet: String,
    val bookId: String,
    val bookTitle: String,
    val path: String
)

object KiwixClient {
    private const val BASE = "http://127.0.0.1:8888"

    private val entryRegex = Regex("(?s)<entry>(.*?)</entry>")
    private val titleRegex = Regex("(?s)<title>(.*?)</title>")
    private val nameRegex = Regex("(?s)<name>(.*?)</name>")
    private val contentLinkRegex =
        Regex("<link[^>]*type=\"text/html\"[^>]*href=\"/content/([^\"]+)\"")

    private val liRegex = Regex("(?s)<li>(.*?)</li>")
    private val linkRegex = Regex("(?s)<a href=\"([^\"]+)\">(.*?)</a>")
    private val citeRegex = Regex("(?s)<cite>(.*?)</cite>")
    private val bookRegex = Regex("(?s)<div class=\"book-title\">(.*?)</div>")

    private data class RawBook(val title: String, val name: String, val id: String)

    @Volatile private var cachedRaw: List<RawBook>? = null

    private fun clean(html: String): String =
        Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY).toString()
            .replace(Regex("\\s+"), " ").trim()

    private fun httpGet(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 3000
            conn.readTimeout = 10000
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun getBooks(
        categoryMap: Map<String, String> = emptyMap(),
        forceRefresh: Boolean = false
    ): List<KiwixBook> {
        val raw = withContext(Dispatchers.IO) {
            cachedRaw?.takeIf { !forceRefresh } ?: run {
                val xml = httpGet("$BASE/catalog/v2/entries?count=50")
                val parsed = entryRegex.findAll(xml).mapNotNull { m ->
                    val block = m.groupValues[1]
                    val title =
                        titleRegex.find(block)?.groupValues?.get(1) ?: return@mapNotNull null
                    val name = nameRegex.find(block)?.groupValues?.get(1) ?: return@mapNotNull null
                    val id =
                        contentLinkRegex.find(block)?.groupValues?.get(1) ?: return@mapNotNull null
                    RawBook(clean(title), name.trim(), id)
                }.toList()
                cachedRaw = parsed
                parsed
            }
        }
        return raw.map {
            KiwixBook(
                it.title,
                it.name,
                it.id,
                categoryMap[it.name]?.takeIf { c -> c.isNotBlank() })
        }
    }


    suspend fun search(category: String, query: String, categoryMap: Map<String, String>, max: Int = 5): List<KiwixHit> {
        val books = getBooks(categoryMap).filter { it.category.equals(category, ignoreCase = true) }
        if (books.isEmpty()) return emptyList()
        return withContext(Dispatchers.IO) {
            val q = URLEncoder.encode(query, "UTF-8")
            val bookParams = books.joinToString("") {
                "&books.name=" + URLEncoder.encode(it.id, "UTF-8")
            }
            val html = httpGet("$BASE/search?pattern=$q$bookParams")
            liRegex.findAll(html).mapNotNull { m ->
                val block = m.groupValues[1]
                val link = linkRegex.find(block) ?: return@mapNotNull null
                val href = link.groupValues[1]
                if (!href.startsWith("/content/")) return@mapNotNull null
                val parts = href.removePrefix("/content/").split("/", limit = 2)
                if (parts.size < 2) return@mapNotNull null
                if (parts[1].contains("/tagged/") || parts[1].startsWith("tagged/"))
                    return@mapNotNull null
                KiwixHit(
                    title = clean(link.groupValues[2]),
                    snippet = clean(citeRegex.find(block)?.groupValues?.get(1) ?: ""),
                    bookId = parts[0],
                    bookTitle = clean(bookRegex.find(block)?.groupValues?.get(1) ?: "")
                        .removePrefix("from ").trim(),
                    path = parts[1]
                )
            }.take(max).toList()
        }
    }

    private val junkRegex = Regex("(?is)<(script|style|head)\\b.*?</\\1>")
    private val navWords = setOf("Questions", "Tags", "Users", "About", "Home")

    suspend fun fetchArticleText(hit: KiwixHit, maxChars: Int = 3000): String =
        withContext(Dispatchers.IO) {
            val html = httpGet("$BASE/content/${hit.bookId}/${hit.path}")
            val raw = Html.fromHtml(
                html.replace(junkRegex, " "),
                Html.FROM_HTML_MODE_LEGACY
            ).toString()
                .replace('\uFFFC', ' ')
                .replace(Regex("[ \\t]+"), " ")
                .replace(Regex("\\s*\\n\\s*"), "\n")
                .trim()
            val lines = raw.lines()
            val text = (lines.take(12).filter { it.trim() !in navWords } + lines.drop(12))
                .joinToString("\n")
            if (text.length > maxChars) text.take(maxChars) + "…" else text
        }
}

suspend fun retrieveKiwixContext(
    engine: Any?,
    userQuery: String,
    categories: List<String>,
    categoryMap: Map<String, String> = emptyMap(),
    maxArticles: Int = 2
): String {
    if (categories.isEmpty()) return ""
    val fetchedContexts = mutableListOf<String>()

    for (category in categories) {
        val hits = KiwixClient.search(category.trim(), userQuery, categoryMap, max = maxArticles)
        for (hit in hits) {
            val articleText = KiwixClient.fetchArticleText(hit, maxChars = 2500)
            if (articleText.isNotBlank()) {
                fetchedContexts.add("--- Reference Article: ${hit.title} ---\n$articleText")
            }
            if (fetchedContexts.size >= maxArticles) break
        }
        if (fetchedContexts.size >= maxArticles) break
    }

    if (fetchedContexts.isEmpty()) return ""
    return "\n\n[Kiwix Offline Knowledge Reference]:\n" + fetchedContexts.joinToString("\n\n")
}