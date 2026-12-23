package com.dmgallery.campfire

import com.google.ai.edge.litertlm.Tool
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class CodeBookToolTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun buildSyntheticZim(
        fileName: String,
        metaTitle: String,
        articles: List<Triple<String, String, String>> // (url, title, html)
    ): File {
        val zimFile = tempFolder.newFile(fileName)
        val baos = ByteArrayOutputStream()

        fun writeUInt16(v: Int) {
            baos.write(v and 0xFF)
            baos.write((v ushr 8) and 0xFF)
        }

        fun writeUInt32(v: Long) {
            baos.write((v and 0xFF).toInt())
            baos.write(((v ushr 8) and 0xFF).toInt())
            baos.write(((v ushr 16) and 0xFF).toInt())
            baos.write(((v ushr 24) and 0xFF).toInt())
        }

        fun writeUInt64(v: Long) {
            for (i in 0 until 8) {
                baos.write(((v ushr (i * 8)) and 0xFF).toInt())
            }
        }

        fun writeString(s: String) {
            baos.write(s.toByteArray(Charsets.UTF_8))
            baos.write(0)
        }

        val sortedArticles = articles.sortedBy { it.first }
        val totalEntries = sortedArticles.size + 1 // +1 for M/Title

        // Reserve 80 bytes for ZIM header
        baos.write(ByteArray(80))

        val urlPtrPos = baos.size().toLong()
        baos.write(ByteArray(totalEntries * 8))

        val direntOffsets = LongArray(totalEntries)

        // Content entries in 'C' namespace (sorted by URL)
        for (i in sortedArticles.indices) {
            direntOffsets[i] = baos.size().toLong()
            writeUInt16(0) // mimeId 0 = text/html
            baos.write(0) // paramLen
            baos.write('C'.code) // namespace
            writeUInt32(0L) // revision
            writeUInt32(0L) // cluster 0
            writeUInt32(i.toLong()) // blob i
            writeString(sortedArticles[i].first)
            writeString(sortedArticles[i].second)
        }

        // Metadata entry M/Title
        val metaIdx = sortedArticles.size
        direntOffsets[metaIdx] = baos.size().toLong()
        writeUInt16(1) // mimeId 1 = text/plain
        baos.write(0)
        baos.write('M'.code)
        writeUInt32(0L)
        writeUInt32(1L) // cluster 1
        writeUInt32(0L) // blob 0
        writeString("Title")
        writeString("Title")

        val mimeListPos = baos.size().toLong()
        writeString("text/html")
        writeString("text/plain")
        baos.write(0)

        // Cluster 0: Uncompressed HTML blobs
        val cluster0Offset = baos.size().toLong()
        baos.write(0) // uncompressed
        val blobs = sortedArticles.map { it.third.toByteArray(Charsets.UTF_8) }
        val offsetCount = blobs.size + 1
        var runningOffset = (offsetCount * 4).toLong()
        writeUInt32(runningOffset)
        for (b in blobs) {
            runningOffset += b.size
            writeUInt32(runningOffset)
        }
        for (b in blobs) {
            baos.write(b)
        }

        // Cluster 1: Metadata Title
        val cluster1Offset = baos.size().toLong()
        baos.write(0)
        val metaBytes = metaTitle.toByteArray(Charsets.UTF_8)
        writeUInt32(8L)
        writeUInt32(8L + metaBytes.size)
        baos.write(metaBytes)

        val clusterPtrPos = baos.size().toLong()
        writeUInt64(cluster0Offset)
        writeUInt64(cluster1Offset)

        val fullBytes = baos.toByteArray()

        // Patch Header
        val hBuf = ByteBuffer.wrap(fullBytes).order(ByteOrder.LITTLE_ENDIAN)
        hBuf.put(0x5A.toByte()).put(0x49.toByte()).put(0x4D.toByte()).put(0x04.toByte())
        hBuf.putShort(6.toShort()).putShort(1.toShort())
        hBuf.position(24)
        hBuf.putInt(totalEntries)
        hBuf.putInt(2)
        hBuf.putLong(urlPtrPos)
        hBuf.putLong(0L)
        hBuf.putLong(clusterPtrPos)
        hBuf.putLong(mimeListPos)
        hBuf.putInt(0)
        hBuf.putInt(-1)

        val uBuf = ByteBuffer.wrap(fullBytes, urlPtrPos.toInt(), totalEntries * 8).order(ByteOrder.LITTLE_ENDIAN)
        for (off in direntOffsets) {
            uBuf.putLong(off)
        }

        FileOutputStream(zimFile).use { it.write(fullBytes) }
        return zimFile
    }

    @Test
    fun testQueryCleanerStripsFillerWordsAndMangledDimensions() {
        // User's original question
        val c1 = CodeBookQueryCleaner.clean("how many jack studs for a 41 inch header")
        assertNull(c1.sectionRef)
        assertEquals(listOf("jack", "studs", "header"), c1.keywords)
        assertEquals("jack studs header", c1.cleanedQueryString)
        assertNotNull(c1.spanHint)
        assertTrue(c1.spanHint?.contains("3.42 ft") == true)
        assertTrue(c1.spanHint?.contains("4 ft") == true)

        // Gemma's mangled query ("how many jack studs for 4x header") with fallbackUserPrompt
        val c2 = CodeBookQueryCleaner.clean(
            rawQuery = "how many jack studs for 4x header",
            fallbackUserPrompt = "how many jack studs for a 41 inch header"
        )
        assertEquals(listOf("jack", "studs", "header"), c2.keywords)
        assertEquals("jack studs header", c2.cleanedQueryString)
        assertNotNull(c2.spanHint)
        assertTrue(c2.spanHint?.contains("4 ft") == true)
    }

    @Test
    fun testQueryCleanerDetectsSectionAndTableReferences() {
        val s1 = CodeBookQueryCleaner.clean("what is in section R602.7.5?")
        assertEquals("R602.7.5", s1.sectionRef)
        assertFalse(s1.isTableRef)

        val s2 = CodeBookQueryCleaner.clean("lookup Table R602.7(1)")
        assertEquals("R602.7(1)", s2.sectionRef)
        assertTrue(s2.isTableRef)

        val s3 = CodeBookQueryCleaner.clean("R602.7")
        assertEquals("R602.7", s3.sectionRef)
    }

    @Test
    fun testHtmlFormatterRendersTablesAsSimpleRowsInsteadOfStrippingThem() {
        val r60275Html = """
            <html>
            <body>
              <nav>Top Navigation Menu</nav>
              <h3>R602.7.5 Supports for headers</h3>
              <p>Headers shall be supported on each end with one or more jack studs or with approved framing anchors in accordance with Table R602.7(1) or R602.7(2). The full-height stud adjacent to each end of the header shall be in accordance with Table R602.7.5.</p>
              <table>
                <caption>TABLE R602.7.5 MINIMUM NUMBER OF FULL-HEIGHT STUDS AT EACH END OF HEADERS IN EXTERIOR WALLS<sup>a, b</sup></caption>
                <thead>
                  <tr>
                    <th rowspan="2">MAXIMUM HEADER SPAN (feet)</th>
                    <th colspan="2">ULTIMATE DESIGN WIND SPEED AND EXPOSURE CATEGORY</th>
                  </tr>
                  <tr>
                    <th>&lt;140 mph, Exposure B or &lt;130 mph, Exposure C</th>
                    <th>&le;115 mph, Exposure B</th>
                  </tr>
                </thead>
                <tbody>
                  <tr><td>4</td><td>1</td><td>1</td></tr>
                  <tr><td>6</td><td>2</td><td>1</td></tr>
                  <tr><td>8</td><td>2</td><td>1</td></tr>
                  <tr><td>10</td><td>3</td><td>2</td></tr>
                </tbody>
              </table>
            </body>
            </html>
        """.trimIndent()

        val plain = HtmlStripper.stripHtml(r60275Html)
        assertFalse("Navigation should be stripped", plain.contains("Top Navigation Menu"))
        assertTrue("Section heading should be preserved", plain.contains("R602.7.5 Supports for headers"))
        assertTrue("Table caption should be preserved", plain.contains("TABLE R602.7.5"))
        assertTrue("Table rows should be formatted with pipe separators", plain.contains("4 | 1 | 1"))
        assertTrue("Table rows should include 6 ft row", plain.contains("6 | 2 | 1"))
        assertTrue("Table headers should be merged and preserved", plain.contains("MAXIMUM HEADER SPAN (feet)"))
    }

    @Test
    fun testBm25RanksR602_7_5AndR603_7FirstForJackStudsHeader() {
        val ircZim = buildSyntheticZim(
            fileName = "icc_irc_2021.zim",
            metaTitle = "2021 International Residential Code (IRC)",
            articles = listOf(
                Triple(
                    "R202.html",
                    "SECTION R202 DEFINITIONS",
                    "<p><b>WALL, STUD.</b> A vertical framing member in walls. Includes cripple stud, jack stud, and king stud used in light-frame construction.</p><p>" +
                            "Additional general definitions text. ".repeat(40) + "</p>"
                ),
                Triple(
                    "R602.7.5.html",
                    "R602.7.5 Supports for headers",
                    """
                    <h3>R602.7.5 Supports for headers.</h3>
                    <p>Headers shall be supported on each end with one or more jack studs or with approved framing anchors in accordance with Table R602.7(1) or R602.7(2). The full-height stud adjacent to each end of the header shall be in accordance with Table R602.7.5.</p>
                    <table>
                      <caption>TABLE R602.7.5 MINIMUM NUMBER OF FULL-HEIGHT STUDS AT EACH END OF HEADERS IN EXTERIOR WALLS</caption>
                      <thead>
                        <tr><th>MAXIMUM HEADER SPAN (feet)</th><th>&lt;140 mph, Exposure B or &lt;130 mph, Exposure C</th><th>&le;115 mph, Exposure B</th></tr>
                      </thead>
                      <tbody>
                        <tr><td>4</td><td>1</td><td>1</td></tr>
                        <tr><td>6</td><td>2</td><td>1</td></tr>
                        <tr><td>8</td><td>2</td><td>1</td></tr>
                        <tr><td>10</td><td>3</td><td>2</td></tr>
                      </tbody>
                    </table>
                    """.trimIndent()
                ),
                Triple(
                    "R603.7.html",
                    "R603.7 Jack and king studs",
                    """
                    <h3>R603.7 Jack and king studs.</h3>
                    <p>Cold-formed steel headers shall be supported by jack studs and king studs at each end of the header opening in accordance with Table R603.7(1).</p>
                    """.trimIndent()
                ),
                Triple(
                    "R602.7.1.html",
                    "Table R602.7(1) Girder Spans and Header Spans for Exterior Bearing Walls",
                    """
                    <h3>TABLE R602.7(1) GIRDER SPANS AND HEADER SPANS FOR EXTERIOR BEARING WALLS</h3>
                    <p>Maximum spans for headers and number of jack studs (NJ) required to support header ends.</p>
                    <table>
                      <tr><th>Supporting</th><th>Size</th><th>Span</th><th>NJ</th></tr>
                      <tr><td>Roof and ceiling</td><td>2-2x4</td><td>4-0</td><td>1</td></tr>
                      <tr><td>Roof and ceiling</td><td>2-2x6</td><td>6-1</td><td>1</td></tr>
                      <tr><td>Roof and ceiling</td><td>2-2x8</td><td>7-9</td><td>1</td></tr>
                    </table>
                    """.trimIndent()
                ),
                Triple(
                    "R602.10.html",
                    "R602.10 Wall bracing",
                    "<p>Braced wall panels shall be constructed with full-height studs. Where a header is adjacent to a braced panel, a jack stud and king stud assembly may border the panel.</p><p>" +
                            "Bracing method requirements and wind provisions. ".repeat(35) + "</p>"
                ),
                Triple(
                    "AW103.html",
                    "Appendix AW Strawbale Construction",
                    "<p>Window openings in load-bearing walls shall have a box header supported on jack studs or posts at each jamb.</p><p>" +
                            "Plaster and moisture barrier details for bales. ".repeat(30) + "</p>"
                )
            )
        )

        val wikiZim = buildSyntheticZim(
            fileName = "wikipedia_en_simple_all_nopic_2024-05.zim",
            metaTitle = "Wikipedia Simple English",
            articles = listOf(
                Triple("Michael_Jackson", "Michael Jackson", "<p>Michael Joseph Jackson was an American singer, songwriter, and dancer.</p>"),
                Triple("Chess", "Chess", "<p>Chess is a board game for two players.</p>")
            )
        )

        assertTrue(CodeBookIndex.isCodeBookZim(ircZim))
        assertFalse(CodeBookIndex.isCodeBookZim(wikiZim))

        // Search using Gemma's mangled query "how many jack studs for 4x header" + original user prompt
        val (cleaned, results) = CodeBookIndex.search(
            zimFiles = listOf(ircZim),
            rawQuery = "how many jack studs for 4x header",
            fallbackUserPrompt = "how many jack studs for a 41 inch header"
        )

        assertEquals("jack studs header", cleaned.cleanedQueryString)
        assertTrue("Expected at least 2 matching sections", results.size >= 2)
        assertTrue("First result should be R602.7.5, got: ${results[0].title}", results[0].title.contains("R602.7.5"))
        assertTrue("Second result should be R603.7, got: ${results[1].title}", results[1].title.contains("R603.7"))
        assertTrue("Top result body must contain formatted table rows", results[0].body.contains("4 | 1 | 1"))

        // Direct section jump to R602.7.5
        val (_, directSec) = CodeBookIndex.search(
            zimFiles = listOf(ircZim),
            rawQuery = "R602.7.5"
        )
        assertTrue(directSec.isNotEmpty())
        assertTrue(directSec[0].title.contains("R602.7.5"))

        // Direct table jump to Table R602.7(1)
        val (_, directTable) = CodeBookIndex.search(
            zimFiles = listOf(ircZim),
            rawQuery = "Table R602.7(1)"
        )
        assertTrue(directTable.isNotEmpty())
        assertTrue(directTable[0].title.contains("R602.7(1)"))
        assertTrue(directTable[0].body.contains("Roof and ceiling | 2-2x6 | 6-1 | 1"))
    }

    @Test
    fun testLooksLikeCodeBookQueryAndFormatting() {
        assertTrue(CodeBookQueryCleaner.looksLikeCodeBookQuery("how many jack studs for 4x header"))
        assertTrue(CodeBookQueryCleaner.looksLikeCodeBookQuery("how many jack studs for a 41 inch header"))
        assertTrue(CodeBookQueryCleaner.looksLikeCodeBookQuery("R602.7.5"))
        assertTrue(CodeBookQueryCleaner.looksLikeCodeBookQuery("Table R602.7(1)"))
        assertFalse(CodeBookQueryCleaner.looksLikeCodeBookQuery("who was Michael Jackson"))
        assertFalse(CodeBookQueryCleaner.looksLikeCodeBookQuery("rules of chess castling"))
    }

    @Test
    fun testCodeBookToolMethodsTakeSingleParameterForLiteRtReflection() {
        try {
            val toolMethods = CodeBookTool::class.java.declaredMethods.filter {
                it.isAnnotationPresent(Tool::class.java)
            }
            assertTrue("Expected at least 1 @Tool method on CodeBookTool", toolMethods.isNotEmpty())
            for (method in toolMethods) {
                assertEquals(
                    "@Tool method '${method.name}' must take 1 parameter for LiteRT-LM reflection",
                    1,
                    method.parameterCount
                )
            }
        } catch (_: UnsupportedClassVersionError) {
            // When Gradle daemon runs on JDK 17 while litertlm-android is class version 65 (JDK 21),
            // verify the compiled CodeBookTool.class bytecode directly.
            val classStream = javaClass.classLoader?.getResourceAsStream("com/dmgallery/campfire/CodeBookTool.class")
            assertNotNull("CodeBookTool.class resource must exist", classStream)
            val bytes = classStream!!.use { it.readBytes() }
            val ascii = String(bytes, Charsets.ISO_8859_1)
            assertTrue("searchCodeBook method must exist in bytecode", ascii.contains("searchCodeBook"))
            assertTrue("searchCodeBook must take single String parameter", ascii.contains("(Ljava/lang/String;)Ljava/lang/String;"))
        }
    }
}
