package com.dmgallery.campfire

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.xml.parsers.DocumentBuilderFactory

data class KiwixCatalogItem(
    val id: String,
    val title: String,
    val description: String,
    val sizeBytes: Long,
    val lang: String,
    val downloadUrl: String,
    val fileName: String
)

private data class LinkCandidate(
    val href: String,
    val rel: String,
    val type: String,
    val length: Long
)

object KiwixCatalogFetcher {

    suspend fun fetchCatalog(search: String = "", lang: String = "all"): List<KiwixCatalogItem> = withContext(Dispatchers.IO) {
        val results = mutableListOf<KiwixCatalogItem>()
        try {
            val queryParams = mutableListOf<String>()
            if (search.isNotBlank()) {
                queryParams.add("q=${URLEncoder.encode(search.trim(), "UTF-8")}")
            }
            if (lang.isNotBlank() && !lang.equals("all", ignoreCase = true)) {
                queryParams.add("lang=${URLEncoder.encode(lang.trim(), "UTF-8")}")
            }
            queryParams.add("count=50")

            val urlStr = "https://library.kiwix.org/catalog/v2/entries?" + queryParams.joinToString("&")

            val url = URL(urlStr)
            val connection = url.openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = 10000
            connection.readTimeout = 15000
            connection.setRequestProperty("User-Agent", "CampfireApp/1.0")
            connection.setRequestProperty("Accept", "application/atom+xml, application/xml, text/xml, */*")

            val responseCode = connection.responseCode
            if (responseCode == HttpURLConnection.HTTP_OK) {
                val responseText = connection.inputStream.bufferedReader().use { it.readText() }
                parseCatalogXml(responseText, results)
            } else {
                println("KiwixCatalog: Catalog HTTP error: $responseCode")
            }
        } catch (t: Throwable) {
            println("KiwixCatalog: Catalog fetch failed: ${t.message}")
        }
        return@withContext results
    }

    private fun parseCatalogXml(xmlText: String, outList: MutableList<KiwixCatalogItem>) {
        if (xmlText.isBlank()) return
        try {
            val dbFactory = DocumentBuilderFactory.newInstance()
            dbFactory.isNamespaceAware = false
            val dBuilder = dbFactory.newDocumentBuilder()
            val doc = dBuilder.parse(InputSource(StringReader(xmlText)))
            doc.documentElement.normalize()

            val entryList = doc.getElementsByTagName("entry")
            for (i in 0 until entryList.length) {
                val node = entryList.item(i)
                if (node.nodeType == Node.ELEMENT_NODE) {
                    val elem = node as Element
                    val item = parseDomEntry(elem)
                    if (item != null && item.downloadUrl.isNotBlank()) {
                        outList.add(item)
                    }
                }
            }
        } catch (t: Throwable) {
            println("KiwixCatalog: XML parsing error: ${t.message}")
        }
    }

    private fun parseDomEntry(elem: Element): KiwixCatalogItem? {
        val id = getTagValue(elem, "id")
        val title = getTagValue(elem, "title")
        val summary = getTagValue(elem, "summary")
        val content = getTagValue(elem, "content")
        val lang = getTagValue(elem, "dcterms:language").ifBlank {
            getTagValue(elem, "dc:language").ifBlank {
                getTagValue(elem, "language").ifBlank { "eng" }
            }
        }

        val linkNodes = elem.getElementsByTagName("link")
        val links = mutableListOf<LinkCandidate>()

        for (i in 0 until linkNodes.length) {
            val linkElem = linkNodes.item(i) as? Element ?: continue
            val rel = linkElem.getAttribute("rel")
            val type = linkElem.getAttribute("type")
            val href = linkElem.getAttribute("href")
            val lengthStr = if (linkElem.hasAttribute("length")) linkElem.getAttribute("length") else linkElem.getAttribute("size")
            val length = lengthStr.toLongOrNull() ?: 0L

            if (href.isNotBlank()) {
                links.add(LinkCandidate(href, rel, type, length))
            }
        }

        if (title.isBlank() && id.isBlank()) return null

        val acquisitionLink = links.firstOrNull { link ->
            link.type.equals("application/x-zim", ignoreCase = true) || link.type.contains("zim", ignoreCase = true)
        } ?: links.firstOrNull { link ->
            link.href.contains(".zim", ignoreCase = true) && !link.href.endsWith(".torrent", ignoreCase = true)
        } ?: links.firstOrNull { link ->
            link.rel.contains("acquisition", ignoreCase = true)
        } ?: links.firstOrNull() ?: return null

        val sizeBytes = if (acquisitionLink.length > 0L) {
            acquisitionLink.length
        } else {
            links.map { it.length }.firstOrNull { it > 0L } ?: 0L
        }

        val rawHref = acquisitionLink.href
        var cleanUrl = rawHref
            .removeSuffix(".meta4")
            .removeSuffix(".torrent")
            .removeSuffix(".md5")
            .removeSuffix(".sha256")

        if (cleanUrl.startsWith("/")) {
            cleanUrl = "https://download.kiwix.org" + cleanUrl
        }

        var rawFileName = if (cleanUrl.contains("/")) {
            cleanUrl.substringAfterLast("/").substringBefore("?")
        } else {
            "${id.ifBlank { "archive" }}.zim"
        }

        rawFileName = rawFileName
            .removeSuffix(".meta4")
            .removeSuffix(".torrent")
            .removeSuffix(".md5")
            .removeSuffix(".sha256")

        val cleanFileName = if (rawFileName.endsWith(".zim", ignoreCase = true)) rawFileName else "$rawFileName.zim"

        val displayTitle = title.ifBlank { id }
        val displayDesc = summary.ifBlank { content.ifBlank { "Offline ZIM Archive" } }
            .replace(Regex("<[^>]*>"), "")
            .trim()

        return KiwixCatalogItem(
            id = id.ifBlank { cleanFileName },
            title = displayTitle,
            description = displayDesc,
            sizeBytes = sizeBytes,
            lang = lang,
            downloadUrl = cleanUrl,
            fileName = cleanFileName
        )
    }

    private fun getTagValue(elem: Element, tagName: String): String {
        val nodeList = elem.getElementsByTagName(tagName)
        if (nodeList.length > 0) {
            val node = nodeList.item(0)
            if (node != null) {
                return node.textContent.orEmpty().trim()
            }
        }
        return ""
    }
}
