package com.dmgallery.campfire

import android.text.Html
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collect

enum class KiwixCategory { SHOP, MEDICAL }

data class KiwixBook(
    val title: String,
    val name: String,   // undated, e.g. diy.stackexchange.com_en_all
    val id: String,     // dated, e.g. diy.stackexchange.com_en_all_2026-08
    val category: KiwixCategory?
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

    // Undated book name -> category. Books not listed here are never searched.
    private val categoryByName = mapOf(
        "diy.stackexchange.com_en_all" to KiwixCategory.SHOP,
        "mechanics.stackexchange.com_en_all" to KiwixCategory.SHOP,
        "appropedia_en_all" to KiwixCategory.SHOP,
        "urban-prepper_en_all" to KiwixCategory.SHOP,
        "ifixit_en_all" to KiwixCategory.SHOP,
        "sustainability.stackexchange.com_en_all" to KiwixCategory.SHOP,

        "medicalsciences.stackexchange.com_en_all" to KiwixCategory.MEDICAL,
        "wikipedia_en_medicine" to KiwixCategory.MEDICAL,
        "wikem_en_all" to KiwixCategory.MEDICAL,
        "zimgit-medicine_en" to KiwixCategory.MEDICAL
    )

    private val entryRegex = Regex("(?s)<entry>(.*?)</entry>")
    private val titleRegex = Regex("(?s)<title>(.*?)</title>")
    private val nameRegex = Regex("(?s)<name>(.*?)</name>")
    private val contentLinkRegex =
        Regex("<link[^>]*type=\"text/html\"[^>]*href=\"/content/([^\"]+)\"")

    private val liRegex = Regex("(?s)<li>(.*?)</li>")
    private val linkRegex = Regex("(?s)<a href=\"([^\"]+)\">(.*?)</a>")
    private val citeRegex = Regex("(?s)<cite>(.*?)</cite>")
    private val bookRegex = Regex("(?s)<div class=\"book-title\">(.*?)</div>")

    @Volatile private var cachedBooks: List<KiwixBook>? = null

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

    suspend fun getBooks(forceRefresh: Boolean = false): List<KiwixBook> =
        withContext(Dispatchers.IO) {
            cachedBooks?.takeIf { !forceRefresh } ?: run {
                val xml = httpGet("$BASE/catalog/v2/entries?count=50")
                val books = entryRegex.findAll(xml).mapNotNull { m ->
                    val block = m.groupValues[1]
                    val title = titleRegex.find(block)?.groupValues?.get(1) ?: return@mapNotNull null
                    val name = nameRegex.find(block)?.groupValues?.get(1) ?: return@mapNotNull null
                    val id = contentLinkRegex.find(block)?.groupValues?.get(1) ?: return@mapNotNull null
                    KiwixBook(clean(title), name.trim(), id, categoryByName[name.trim()])
                }.toList()
                cachedBooks = books
                books
            }
        }

    suspend fun search(category: KiwixCategory, query: String, max: Int = 5): List<KiwixHit> {
        val books = getBooks().filter { it.category == category }
        if (books.isEmpty()) throw IOException("No installed books in category $category")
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
                // Skip tag listing pages: they're lists of questions, not answers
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

    // Fetches an article page and returns plain text (truncated to maxChars)
    suspend fun fetchArticleText(hit: KiwixHit, maxChars: Int = 3000): String =
        withContext(Dispatchers.IO) {
            val html = httpGet("$BASE/content/${hit.bookId}/${hit.path}")
            val raw = Html.fromHtml(
                html.replace(junkRegex, " "),
                Html.FROM_HTML_MODE_LEGACY
            ).toString()
                .replace('\uFFFC', ' ')          // placeholder char for images
                .replace(Regex("[ \\t]+"), " ")
                .replace(Regex("\\s*\\n\\s*"), "\n")
                .trim()
            // Drop menu words, but only near the top so real text is untouched
            val lines = raw.lines()
            val text = (lines.take(12).filter { it.trim() !in navWords } + lines.drop(12))
                .joinToString("\n")
            if (text.length > maxChars) text.take(maxChars) + "…" else text
        }

    // TEST ONLY: fetch the top 3 SHOP hits and show length + start of each
    suspend fun articleTest(query: String): String {
        return try {
            val hits = search(KiwixCategory.SHOP, query, max = 3)
            val sb = StringBuilder()
            for (h in hits) {
                val text = fetchArticleText(h, Int.MAX_VALUE)
                sb.append("${h.bookTitle}: ${h.title}\n${text.length} chars\n${text.take(600)}\n\n-----\n\n")
            }
            if (sb.isEmpty()) "No results" else sb.toString()
        } catch (e: Exception) {
            "ERROR: ${e::class.java.simpleName}: ${e.message}"
        }
    }
    // TEST ONLY: lists the catalog, then runs one SHOP search
    suspend fun selfTest(query: String): String {
        return try {
            val books = getBooks(forceRefresh = true)
            val sb = StringBuilder("CATALOG (${books.size} books)\n")
            books.forEach {
                sb.append("${it.category ?: "UNCATEGORIZED"} | ${it.title}\n  name=${it.name}\n")
            }
            sb.append("\nSHOP search: $query\n\n")
            val hits = search(KiwixCategory.SHOP, query)
            if (hits.isEmpty()) sb.append("No results")
            else hits.forEachIndexed { i, h ->
                sb.append("${i + 1}. ${h.title}\n[${h.bookTitle}]\n${h.snippet.take(120)}\n\n")
            }
            sb.toString()
        } catch (e: Exception) {
            "ERROR: ${e::class.java.simpleName}: ${e.message}"
        }
    }
}