package com.dmgallery.campfire.nudge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RssParserTest {
    @Test
    fun parsesRss20AndStripsHtml() {
        val xml = """
            <rss version="2.0"><channel><title>Example</title>
              <item>
                <title>First Post</title>
                <link>https://example.com/1</link>
                <description>&lt;p&gt;Hello &lt;b&gt;world&lt;/b&gt;.&lt;/p&gt;</description>
                <pubDate>Sun, 15 Nov 2026 10:00:00 GMT</pubDate>
              </item>
              <item>
                <title>Second Post</title>
                <link>https://example.com/2</link>
                <description>Plain text</description>
              </item>
            </channel></rss>
        """.trimIndent()

        val items = RssParser.parse(xml, maxItems = 1)
        assertEquals(1, items.size)
        assertEquals("First Post", items[0].title)
        assertEquals("https://example.com/1", items[0].link)
        assertEquals("Hello world.", items[0].summaryText)
    }

    @Test
    fun parsesAtomAndHandlesEmpty() {
        val atom = """
            <feed xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <title>Atom Entry</title>
                <link rel="alternate" href="https://example.com/atom"/>
                <summary>Summary here</summary>
              </entry>
            </feed>
        """.trimIndent()
        val items = RssParser.parse(atom, maxItems = 5)
        assertEquals(1, items.size)
        assertEquals("Atom Entry", items[0].title)
        assertEquals("https://example.com/atom", items[0].link)
        assertEquals("Summary here", items[0].summaryText)

        assertTrue(RssParser.parse("", 5).isEmpty())
        assertTrue(RssParser.parse("not xml at all", 5).isEmpty())
    }
}
