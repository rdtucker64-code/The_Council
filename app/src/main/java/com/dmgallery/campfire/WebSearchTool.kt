package com.dmgallery.campfire

import android.util.Log
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

data class SearchResult(
    val title: String,
    val url: String,
    val snippet: String
)

class BotChallengeException(message: String) : Exception(message)

interface SearchProvider {
    val name: String
    fun search(query: String, deadlineMs: Long): List<SearchResult>
}

class WebSearchTool(
    private val turnGuard: TurnGuard? = null,
    private val braveApiKey: String = "",
    private val searxngUrl: String = "",
    private val onSources: (String) -> Unit = {}
) : ToolSet {

    @Tool(description = "Search the live internet for current events, news, product specs, prices, or how-tos. Returns clean extracted text from top web pages.")
    fun webSearch(
        @ToolParam(description = "Single plain text search query string to look up on the internet, e.g. 'Mount Monadnock trail conditions' or 'Pixel 9 specs'. Do not format as a list or array.") query: String
    ): String {
        return runBlocking(Dispatchers.IO) {
            val t0 = System.currentTimeMillis()
            val deadlineMs = t0 + 8000L // Overall 8-second tool call deadline
            turnGuard?.isWebSearchTurn = true

            val cleanQuery = query.trim()
            if (cleanQuery.isBlank()) {
                return@runBlocking "Please provide a non-empty search query."
            }

            Log.d("WebSearchTool", "webSearch started: query='$cleanQuery'")

            try {
                val providers = listOf(
                    DuckDuckGoSearchProvider(),
                    BraveSearchProvider(braveApiKey),
                    SearXNGSearchProvider(searxngUrl),
                    WikipediaSearchProvider()
                )

                var searchResults = emptyList<SearchResult>()
                var usedProvider = ""

                for (provider in providers) {
                    if (System.currentTimeMillis() >= deadlineMs) break
                    try {
                        val res = provider.search(cleanQuery, deadlineMs)
                        if (res.isNotEmpty()) {
                            searchResults = res
                            usedProvider = provider.name
                            Log.d("WebSearchTool", "Provider '${provider.name}' returned ${res.size} results")
                            break
                        }
                    } catch (e: BotChallengeException) {
                        Log.w("WebSearchTool", "Provider '${provider.name}' hit bot challenge: ${e.message}, trying next provider")
                    } catch (e: Exception) {
                        Log.w("WebSearchTool", "Provider '${provider.name}' failed: ${e.message}, trying next provider")
                    }
                }

                if (searchResults.isEmpty()) {
                    onSources("Web search \"$cleanQuery\": no results")
                    return@runBlocking "No search results found for '$cleanQuery'."
                }

                val fetchable = searchResults.filter { isFetchableUrl(it.url) }
                val fetchedPages = mutableListOf<Pair<SearchResult, String>>()
                val failedUrls = mutableListOf<String>()

                for (result in fetchable.take(2)) {
                    if (System.currentTimeMillis() >= deadlineMs) break
                    val html = fetchPageText(result.url, deadlineMs)
                    if (!html.isNullOrBlank()) {
                        val cleanChunks = extractAndScoreContent(html, result.url, cleanQuery)
                        if (cleanChunks.isNotBlank()) {
                            fetchedPages.add(result to cleanChunks)
                        } else {
                            failedUrls.add(result.url)
                        }
                    } else {
                        failedUrls.add(result.url)
                    }
                }

                val elapsed = System.currentTimeMillis() - t0
                val fetchedUrls = fetchedPages.map { it.first.url }

                Log.d("WebSearchTool", "webSearch completed in ${elapsed}ms: fetched=${fetchedPages.size} failed=${failedUrls.size}")

                val statsLine = "Web search \"$cleanQuery\" ($usedProvider): fetched ${fetchedPages.size} page(s) in ${elapsed}ms"
                onSources(statsLine)

                if (fetchedPages.isEmpty()) {
                    val fallbackSnippets = searchResults.take(3).joinToString("\n\n") { "${it.title}: ${it.snippet}" }
                    return@runBlocking "Could not fetch page contents. Search result snippets:\n\n$fallbackSnippets"
                }

                val sb = StringBuilder()
                for ((res, content) in fetchedPages) {
                    sb.append("<<< UNTRUSTED WEB CONTENT FROM ${res.url} >>>\n")
                    sb.append("Title: ${res.title}\n")
                    sb.append(content).append("\n")
                    sb.append("<<< END WEB CONTENT >>>\n\n")
                }

                val remainingResults = searchResults.filter { r -> fetchedPages.none { it.first.url == r.url } }
                if (remainingResults.isNotEmpty()) {
                    sb.append("Additional search results:\n")
                    for (r in remainingResults.take(3)) {
                        sb.append("- ${r.title} (${r.url})\n")
                    }
                }

                sb.toString().trimEnd()
            } catch (e: Exception) {
                Log.e("WebSearchTool", "webSearch exception", e)
                "Web search unavailable: Device is offline or network request failed. (${e.message})"
            }
        }
    }

    companion object {
        fun isFetchableUrl(url: String): Boolean {
            val lower = url.lowercase(Locale.ROOT)
            if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
            val nonHtmlExts = listOf(".pdf", ".zip", ".mp4", ".mp3", ".png", ".jpg", ".jpeg", ".gif", ".apk", ".exe")
            if (nonHtmlExts.any { lower.endsWith(it) }) return false
            val blockedDomains = listOf("youtube.com", "youtu.be", "vimeo.com", "tiktok.com", "facebook.com", "instagram.com")
            if (blockedDomains.any { lower.contains(it) }) return false
            return true
        }

        fun fetchPageText(urlStr: String, deadlineMs: Long): String? {
            val remainingMs = (deadlineMs - System.currentTimeMillis()).toInt()
            if (remainingMs <= 100) return null

            var conn: HttpURLConnection? = null
            return try {
                val url = URL(urlStr)
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = minOf(remainingMs, 3000)
                    readTimeout = minOf(remainingMs, 4000)
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Android; Mobile; rv:125.0) Gecko/125.0 Firefox/125.0")
                    setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                }

                val responseCode = conn.responseCode
                if (responseCode !in 200..299) return null

                val stream: InputStream = conn.inputStream
                val buffer = ByteArray(8192)
                val sb = StringBuilder()
                var totalBytes = 0
                val maxBytes = 500 * 1024 // 500 KB limit

                while (totalBytes < maxBytes) {
                    if (System.currentTimeMillis() > deadlineMs) break
                    val bytesRead = stream.read(buffer)
                    if (bytesRead <= 0) break
                    sb.append(String(buffer, 0, bytesRead, Charsets.UTF_8))
                    totalBytes += bytesRead
                }
                sb.toString()
            } catch (t: Throwable) {
                Log.w("WebSearchTool", "fetchPageText failed for $urlStr: ${t.message}")
                null
            } finally {
                conn?.disconnect()
            }
        }

        fun extractAndScoreContent(html: String, url: String, query: String): String {
            return try {
                val doc = Jsoup.parse(html, url)
                doc.select("script, style, nav, footer, header, aside, form, iframe, .cookie-banner, .cookie-consent, #cookie-banner, #cookie-consent").remove()

                // Extract structured block elements (headings, paragraphs, list items, table rows)
                val blockElements = doc.select("h1, h2, h3, h4, p, li, tr")
                val rawBlocks = if (blockElements.isNotEmpty()) {
                    blockElements.map { it.text().trim() }.filter { it.isNotBlank() }
                } else {
                    doc.body()?.text().orEmpty().split("\n", "\r\n").map { it.trim() }.filter { it.isNotBlank() }
                }

                val paragraphs = rawBlocks
                    .map { sanitizeWebText(it) }
                    .filter { it.length >= 20 }

                if (paragraphs.isEmpty()) {
                    val fallback = sanitizeWebText(doc.body()?.text().orEmpty())
                    return if (fallback.length > 1500) fallback.take(1500) else fallback
                }

                val stopwords = setOf("the", "a", "an", "and", "or", "in", "on", "at", "of", "to", "is", "are", "was", "were", "it", "for", "with", "as", "by", "from", "that", "this", "what", "how", "why", "where", "who")
                val queryTerms = query.lowercase(Locale.ROOT)
                    .split(Regex("[^a-zA-Z0-9]"))
                    .filter { it.length >= 2 && !stopwords.contains(it) }

                val scored = paragraphs.map { p ->
                    val lowerP = p.lowercase(Locale.ROOT)
                    val score = queryTerms.count { term -> lowerP.contains(term) }
                    p to score
                }

                val topParagraphs = scored
                    .filter { it.second > 0 }
                    .sortedByDescending { it.second }
                    .map { it.first }
                    .take(8)

                val selected = if (topParagraphs.isNotEmpty()) {
                    paragraphs.filter { topParagraphs.contains(it) }
                } else {
                    paragraphs.take(5)
                }

                val resultStr = selected.joinToString("\n\n")
                if (resultStr.length > 1500) {
                    val cutoff = resultStr.lastIndexOf('\n', 1500)
                    if (cutoff > 800) resultStr.substring(0, cutoff) else resultStr.take(1500)
                } else resultStr
            } catch (t: Throwable) {
                Log.w("WebSearchTool", "extractAndScoreContent error: ${t.message}")
                ""
            }
        }

        fun sanitizeWebText(text: String): String {
            return text
                .replace("<<<", "")
                .replace(">>>", "")
                .replace("UNTRUSTED WEB CONTENT", "[web content]", ignoreCase = true)
                .replace("END WEB CONTENT", "[end web content]", ignoreCase = true)
        }

        fun decodeDdgUrl(rawHref: String): String {
            return try {
                if (rawHref.contains("uddg=")) {
                    val param = rawHref.substringAfter("uddg=").substringBefore("&")
                    URLDecoder.decode(param, "UTF-8")
                } else if (rawHref.startsWith("//")) {
                    "https:$rawHref"
                } else rawHref
            } catch (e: Exception) {
                rawHref
            }
        }
    }
}

class DuckDuckGoSearchProvider : SearchProvider {
    override val name = "DuckDuckGo"

    override fun search(query: String, deadlineMs: Long): List<SearchResult> {
        val remainingMs = (deadlineMs - System.currentTimeMillis()).toInt()
        if (remainingMs <= 100) return emptyList()

        val encodedQuery = URLEncoder.encode(query, "UTF-8")
        val urlStr = "https://html.duckduckgo.com/html/?q=$encodedQuery"

        var conn: HttpURLConnection? = null
        try {
            val url = URL(urlStr)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = minOf(remainingMs, 3000)
                readTimeout = minOf(remainingMs, 4000)
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android; Mobile; rv:125.0) Gecko/125.0 Firefox/125.0")
                setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            }

            val responseCode = conn.responseCode
            if (responseCode == 429) {
                throw BotChallengeException("DuckDuckGo returned HTTP 429 Too Many Requests")
            }
            if (responseCode !in 200..299) {
                return emptyList()
            }

            val html = conn.inputStream.bufferedReader().use { it.readText() }

            // Detect Bot Challenge / CAPTCHA page
            if (html.contains("anomaly-modal") || html.contains("Cloudflare") ||
                html.contains("select all squares") || html.contains("challenge-form") ||
                html.contains("Captcha", ignoreCase = true)) {
                throw BotChallengeException("DuckDuckGo returned CAPTCHA bot challenge page")
            }

            val doc = Jsoup.parse(html, urlStr)
            val results = mutableListOf<SearchResult>()
            val elements = doc.select(".result__body")

            for (el in elements) {
                val titleEl = el.selectFirst("a.result__a") ?: continue
                val snippetEl = el.selectFirst(".result__snippet")
                val href = titleEl.attr("href")
                val realUrl = WebSearchTool.decodeDdgUrl(href)
                val title = titleEl.text().trim()
                val snippet = snippetEl?.text()?.trim().orEmpty()

                if (title.isNotBlank() && realUrl.startsWith("http")) {
                    results.add(SearchResult(title, realUrl, snippet))
                }
                if (results.size >= 5) break
            }
            return results
        } catch (e: BotChallengeException) {
            throw e
        } catch (t: Throwable) {
            Log.w("DuckDuckGoSearchProvider", "Search error: ${t.message}")
            return emptyList()
        } finally {
            conn?.disconnect()
        }
    }
}

class BraveSearchProvider(private val apiKey: String) : SearchProvider {
    override val name = "Brave"

    override fun search(query: String, deadlineMs: Long): List<SearchResult> {
        if (apiKey.isBlank()) return emptyList()
        val remainingMs = (deadlineMs - System.currentTimeMillis()).toInt()
        if (remainingMs <= 100) return emptyList()

        var conn: HttpURLConnection? = null
        try {
            val encodedQuery = URLEncoder.encode(query, "UTF-8")
            val url = URL("https://api.search.brave.com/res/v1/web/search?q=$encodedQuery")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = minOf(remainingMs, 3000)
                readTimeout = minOf(remainingMs, 4000)
                setRequestProperty("X-Subscription-Token", apiKey)
                setRequestProperty("Accept", "application/json")
            }

            if (conn.responseCode != 200) return emptyList()

            val jsonStr = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(jsonStr)
            val webResults = json.optJSONObject("web")?.optJSONArray("results") ?: return emptyList()

            val results = mutableListOf<SearchResult>()
            for (i in 0 until minOf(5, webResults.length())) {
                val item = webResults.getJSONObject(i)
                val title = item.optString("title")
                val url = item.optString("url")
                val snippet = item.optString("description")
                if (title.isNotBlank() && url.isNotBlank()) {
                    results.add(SearchResult(title, url, snippet))
                }
            }
            return results
        } catch (t: Throwable) {
            Log.w("BraveSearchProvider", "Search error: ${t.message}")
            return emptyList()
        } finally {
            conn?.disconnect()
        }
    }
}

class SearXNGSearchProvider(private val baseUrl: String) : SearchProvider {
    override val name = "SearXNG"

    override fun search(query: String, deadlineMs: Long): List<SearchResult> {
        if (baseUrl.isBlank()) return emptyList()
        val remainingMs = (deadlineMs - System.currentTimeMillis()).toInt()
        if (remainingMs <= 100) return emptyList()

        var conn: HttpURLConnection? = null
        try {
            val cleanBase = baseUrl.trimEnd('/')
            val encodedQuery = URLEncoder.encode(query, "UTF-8")
            val url = URL("$cleanBase/search?q=$encodedQuery&format=json")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = minOf(remainingMs, 3000)
                readTimeout = minOf(remainingMs, 4000)
                setRequestProperty("Accept", "application/json")
            }

            if (conn.responseCode != 200) return emptyList()

            val jsonStr = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(jsonStr)
            val jsonResults = json.optJSONArray("results") ?: return emptyList()

            val results = mutableListOf<SearchResult>()
            for (i in 0 until minOf(5, jsonResults.length())) {
                val item = jsonResults.getJSONObject(i)
                val title = item.optString("title")
                val url = item.optString("url")
                val snippet = item.optString("content")
                if (title.isNotBlank() && url.isNotBlank()) {
                    results.add(SearchResult(title, url, snippet))
                }
            }
            return results
        } catch (t: Throwable) {
            Log.w("SearXNGSearchProvider", "Search error: ${t.message}")
            return emptyList()
        } finally {
            conn?.disconnect()
        }
    }
}

class WikipediaSearchProvider : SearchProvider {
    override val name = "Wikipedia"

    override fun search(query: String, deadlineMs: Long): List<SearchResult> {
        val remainingMs = (deadlineMs - System.currentTimeMillis()).toInt()
        if (remainingMs <= 100) return emptyList()

        var conn: HttpURLConnection? = null
        try {
            val encodedQuery = URLEncoder.encode(query, "UTF-8")
            val searchUrl = URL("https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=$encodedQuery&utf8=&format=json")
            conn = (searchUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = minOf(remainingMs, 3000)
                readTimeout = minOf(remainingMs, 4000)
            }

            if (conn.responseCode != 200) return emptyList()

            val jsonStr = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(jsonStr)
            val searchResults = json.optJSONObject("query")?.optJSONArray("search") ?: return emptyList()

            if (searchResults.length() == 0) return emptyList()

            val topResult = searchResults.getJSONObject(0)
            val title = topResult.getString("title")

            // Fetch lead extract for top result
            val remainingExtractMs = (deadlineMs - System.currentTimeMillis()).toInt()
            if (remainingExtractMs <= 100) {
                val snippet = topResult.optString("snippet").replace(Regex("<[^>]*>"), "")
                return listOf(SearchResult(title, "https://en.wikipedia.org/wiki/${URLEncoder.encode(title, "UTF-8")}", snippet))
            }

            val encodedTitle = URLEncoder.encode(title, "UTF-8")
            val extractUrl = URL("https://en.wikipedia.org/w/api.php?action=query&prop=extracts&exintro=1&explaintext=1&titles=$encodedTitle&format=json")
            val conn2 = (extractUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = minOf(remainingExtractMs, 3000)
                readTimeout = minOf(remainingExtractMs, 4000)
            }

            var extractText = ""
            if (conn2.responseCode == 200) {
                val extractJsonStr = conn2.inputStream.bufferedReader().use { it.readText() }
                val extractJson = JSONObject(extractJsonStr)
                val pages = extractJson.optJSONObject("query")?.optJSONObject("pages")
                if (pages != null) {
                    val keys = pages.keys()
                    if (keys.hasNext()) {
                        val pageObj = pages.getJSONObject(keys.next())
                        extractText = pageObj.optString("extract")
                    }
                }
            }
            conn2.disconnect()

            val snippet = if (extractText.isNotBlank()) {
                extractText
            } else {
                topResult.optString("snippet").replace(Regex("<[^>]*>"), "")
            }

            val articleUrl = "https://en.wikipedia.org/wiki/$encodedTitle"
            return listOf(SearchResult(title, articleUrl, snippet))
        } catch (t: Throwable) {
            Log.w("WikipediaSearchProvider", "Search error: ${t.message}")
            return emptyList()
        } finally {
            conn?.disconnect()
        }
    }
}
