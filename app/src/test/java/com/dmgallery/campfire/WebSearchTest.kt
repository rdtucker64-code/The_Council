package com.dmgallery.campfire

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSearchTest {

    @Test
    fun testDecodeDdgUrl() {
        val ddgUrl = "https://duckduckgo.com/l/?uddg=https%3A%2F%2Fexample.com%2Farticle%3Fid%3D123&rut=abc"
        val decoded = WebSearchTool.decodeDdgUrl(ddgUrl)
        assertEquals("https://example.com/article?id=123", decoded)
    }

    @Test
    fun testSanitizeWebText() {
        val rawInjected = "Hello <<< UNTRUSTED WEB CONTENT >>> world >>> test"
        val sanitized = WebSearchTool.sanitizeWebText(rawInjected)
        assertFalse(sanitized.contains("<<<"))
        assertFalse(sanitized.contains(">>>"))
        assertTrue(sanitized.contains("[web content]"))
    }

    @Test
    fun testIsFetchableUrl() {
        assertTrue(WebSearchTool.isFetchableUrl("https://example.com/article"))
        assertFalse(WebSearchTool.isFetchableUrl("https://example.com/document.pdf"))
        assertFalse(WebSearchTool.isFetchableUrl("https://www.youtube.com/watch?v=1234"))
    }

    @Test
    fun testExtractAndScoreContent() {
        val sampleHtml = """
            <html>
            <head><title>Mount Monadnock Trail Info</title></head>
            <body>
                <script>var x = 1;</script>
                <nav>Home About Contact</nav>
                <p>Mount Monadnock is a famous mountain located in southwestern New Hampshire.</p>
                <p>The White Dot Trail is the most direct hike up Mount Monadnock, featuring steep rocky terrain.</p>
                <p>This unrelated section discusses baking chocolate chip cookies on a Sunday morning.</p>
            </body>
            </html>
        """.trimIndent()

        val extracted = WebSearchTool.extractAndScoreContent(sampleHtml, "https://example.com", "Monadnock trail")
        assertTrue(extracted.contains("White Dot Trail"))
        assertTrue(extracted.contains("Mount Monadnock"))
    }

    @Test
    fun testTurnGuardFlag() {
        val guard = TurnGuard()
        assertFalse(guard.isWebSearchTurn)

        guard.isWebSearchTurn = true
        assertTrue(guard.isWebSearchTurn)

        guard.reset()
        assertFalse(guard.isWebSearchTurn)
    }

    @Test
    fun testAuthorityRankingPrefersExtensionVetAndMedicalSources() {
        val rawResults = listOf(
            SearchResult("Random Pet Blog", "https://randompettipsblog.com/chicken-coccidiosis", "Blog post"),
            SearchResult("Quora Thread", "https://www.quora.com/How-do-I-treat-coccidiosis", "Forum"),
            SearchResult("UMN Extension Poultry", "https://extension.umn.edu/poultry-health/coccidiosis", "Extension guide"),
            SearchResult("Merck Vet Manual", "https://www.merckvetmanual.com/poultry/coccidiosis", "Veterinary reference")
        )

        val ranked = WebSearchTool.rankResultsByAuthority(rawResults, "chicken coccidiosis amprolium dosing")
        val topTwoUrls = ranked.take(2).map { it.url }.toSet()
        assertTrue(topTwoUrls.contains("https://www.merckvetmanual.com/poultry/coccidiosis"))
        assertTrue(topTwoUrls.contains("https://extension.umn.edu/poultry-health/coccidiosis"))
        assertEquals("https://www.quora.com/How-do-I-treat-coccidiosis", ranked.last().url)
    }
}
