package com.dmgallery.campfire

import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class WebSearchTool : ToolSet {
    @Tool(description = "Search the internet for current events, facts, or live information. Returns a list of search result snippets.")
    fun webSearch(
        @ToolParam(description = "The single plain text search query string to look up on the internet, for example 'Mount Monadnock'. Do not wrap in an array or list.") query: String
    ): String {
        return runBlocking(Dispatchers.IO) {
            searchDuckDuckGo(query)
        }
    }

    suspend fun searchDuckDuckGo(query: String): String = withContext(Dispatchers.IO) {
        try {
            val lowerQuery = query.lowercase()

            // 1. Intercept Weather Queries
            if (lowerQuery.contains("weather")) {
                // Extract just the location (e.g., "hiram maine")
                val location = lowerQuery
                    .replace(Regex("what'?s the weather|weather in|right now|current weather|for|like in"), "")
                    .trim()
                    .replace(" ", "+")

                // %l = location, %C = condition, %t = temp, %w = wind
                val url = URL("https://wttr.in/$location?format=%l:+%C,+%t,+%w")
                val connection = url.openConnection() as HttpURLConnection
                // wttr.in expects a curl User-Agent to return clean text instead of HTML
                connection.setRequestProperty("User-Agent", "curl/7.68.0")
                connection.connectTimeout = 5000
                connection.readTimeout = 5000

                val weatherData = connection.inputStream.bufferedReader().use { it.readText() }.trim()
                if (weatherData.isNotBlank() && !weatherData.contains("ERROR") && !weatherData.contains("Unknown location")) {
                    return@withContext "Weather data: $weatherData"
                }
            }

            // 2. Fallback to DuckDuckGo Scraper for General Knowledge
            val encodedQuery = URLEncoder.encode(query, "UTF-8")
            val url = URL("https://html.duckduckgo.com/html/?q=$encodedQuery")
            val connection = url.openConnection() as HttpURLConnection
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
            connection.connectTimeout = 5000
            connection.readTimeout = 5000

            val html = connection.inputStream.bufferedReader().use { it.readText() }

            val regex = Regex("class=\"result-snippet[^>]*>(.*?)</td>", RegexOption.DOT_MATCHES_ALL)
            var matches = regex.findAll(html).take(3).toList()

            if (matches.isEmpty()) {
                val fallbackRegex = Regex("<a class=\"result__snippet[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL)
                matches = fallbackRegex.findAll(html).take(3).toList()
            }

            if (matches.isEmpty()) return@withContext "Search failed: DuckDuckGo returned no readable snippets."

            val results = matches.joinToString("\n- ") { 
                it.groupValues[1].replace(Regex("<[^>]*>"), "").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&").trim() 
            }
            return@withContext "- $results"

        } catch (e: Exception) {
            return@withContext "Search failed: ${e.message}"
        }
    }
}
