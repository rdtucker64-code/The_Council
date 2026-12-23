package com.dmgallery.campfire.nudge

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

object RssFetcher {
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 10_000
    private const val MAX_BYTES = 1_024 * 1_024 // 1 MB cap

    data class FetchedFeed(
        val feedTitle: String,
        val feedUrl: String,
        val items: List<FeedItem>
    )

    suspend fun fetch(feed: BriefFeedEntity, maxItems: Int = 5): Result<FetchedFeed> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = feed.url.trim()
            require(trimmed.startsWith("https://", ignoreCase = true)) {
                "Only HTTPS feeds are supported"
            }
            val url = URL(trimmed)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Campfire-Android/1.0")
                setRequestProperty("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw java.io.IOException("HTTP $code from ${url.host}")
                }
                val bytes = conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        val allowed = minOf(n, MAX_BYTES - total)
                        if (allowed > 0) {
                            out.write(buf, 0, allowed)
                            total += allowed
                        }
                        if (total >= MAX_BYTES) break
                    }
                    out.toString(Charsets.UTF_8.name())
                }
                val parsed = RssParser.parse(bytes, maxItems = maxItems)
                FetchedFeed(
                    feedTitle = feed.title.ifBlank { url.host },
                    feedUrl = feed.url,
                    items = parsed
                )
            } finally {
                conn.disconnect()
            }
        }
    }
}
