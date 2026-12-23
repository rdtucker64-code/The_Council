package com.dmgallery.campfire.nudge

import org.jsoup.Jsoup
import org.jsoup.parser.Parser

data class FeedItem(
    val title: String,
    val link: String,
    val summaryText: String,
    val publishedAt: String = ""
)

object RssParser {
    private const val MAX_TITLE_CHARS = 180
    private const val MAX_SUMMARY_CHARS = 600

    fun parse(xml: String, maxItems: Int = 5): List<FeedItem> {
        if (xml.isBlank() || maxItems <= 0) return emptyList()
        val doc = try {
            Jsoup.parse(xml, "", Parser.xmlParser())
        } catch (_: Throwable) {
            return emptyList()
        }

        val rssItems = doc.select("item")
        if (rssItems.isNotEmpty()) {
            return rssItems.asSequence()
                .mapNotNull { el ->
                    val title = cleanPlain(el.selectFirst("title")?.text().orEmpty(), MAX_TITLE_CHARS)
                    val link = el.selectFirst("link")?.text()?.trim().orEmpty()
                    val descRaw = el.selectFirst("description")?.text()
                        ?: el.selectFirst("content|encoded, encoded")?.text()
                        ?: ""
                    val summary = cleanHtml(descRaw, MAX_SUMMARY_CHARS)
                    val pubDate = el.selectFirst("pubDate")?.text()?.trim().orEmpty()
                    if (title.isBlank() && summary.isBlank()) null
                    else FeedItem(title = title.ifBlank { link }, link = link, summaryText = summary, publishedAt = pubDate)
                }
                .take(maxItems)
                .toList()
        }

        val atomEntries = doc.select("entry")
        if (atomEntries.isNotEmpty()) {
            return atomEntries.asSequence()
                .mapNotNull { el ->
                    val title = cleanPlain(el.selectFirst("title")?.text().orEmpty(), MAX_TITLE_CHARS)
                    val linkEl = el.selectFirst("link[rel=alternate]") ?: el.selectFirst("link")
                    val link = linkEl?.attr("href")?.trim()?.ifBlank { linkEl.text().trim() }.orEmpty()
                    val descRaw = el.selectFirst("summary")?.text()
                        ?: el.selectFirst("content")?.text()
                        ?: ""
                    val summary = cleanHtml(descRaw, MAX_SUMMARY_CHARS)
                    val updated = el.selectFirst("published")?.text()
                        ?: el.selectFirst("updated")?.text()
                        ?: ""
                    if (title.isBlank() && summary.isBlank()) null
                    else FeedItem(title = title.ifBlank { link }, link = link, summaryText = summary, publishedAt = updated.trim())
                }
                .take(maxItems)
                .toList()
        }

        return emptyList()
    }

    private fun cleanHtml(raw: String, maxChars: Int): String {
        if (raw.isBlank()) return ""
        val text = Jsoup.parse(raw).text()
        return cleanPlain(text, maxChars)
    }

    private fun cleanPlain(raw: String, maxChars: Int): String {
        val collapsed = raw.trim().replace(Regex("\\s+"), " ")
        return if (collapsed.length <= maxChars) collapsed else collapsed.take(maxChars - 1).trimEnd() + "…"
    }
}
