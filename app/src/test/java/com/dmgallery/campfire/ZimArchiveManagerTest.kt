package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ZimArchiveManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun testValidZimHeaderParsing() {
        val zimFile = tempFolder.newFile("sample.zim")
        val buffer = ByteBuffer.allocate(80).order(ByteOrder.LITTLE_ENDIAN)

        // Magic bytes 5A 49 4D 04
        buffer.put(0x5A.toByte())
        buffer.put(0x49.toByte())
        buffer.put(0x4D.toByte())
        buffer.put(0x04.toByte())

        // major = 6, minor = 1 (UInt16 LE)
        buffer.putShort(6.toShort())
        buffer.putShort(1.toShort())

        // 16 bytes UUID
        buffer.put(ByteArray(16))

        // articleCount = 4500 (UInt32 LE)
        buffer.putInt(4500)

        // clusterCount = 120 (UInt32 LE)
        buffer.putInt(120)

        // urlPtrPos (8), titlePtrPos (8), clusterPtrPos (8), mimeListPos (8)
        buffer.putLong(100L)
        buffer.putLong(200L)
        buffer.putLong(300L)
        buffer.putLong(400L)

        // mainPage = 42 (UInt32 LE)
        buffer.putInt(42)

        // layoutPage = 0xFFFFFFFF (UInt32 LE)
        buffer.putInt(-1)

        FileOutputStream(zimFile).use { fos ->
            fos.write(buffer.array())
        }

        val info = ZimArchiveManager.readZimHeader(zimFile)
        assertTrue(info.isValid)
        assertEquals(6, info.majorVersion)
        assertEquals(1, info.minorVersion)
        assertEquals(4500L, info.articleCount)
        assertEquals(120L, info.clusterCount)
        assertEquals(42L, info.mainPage)
        assertNull(info.error)
    }

    @Test
    fun testInvalidMagicBytesReturnsInvalid() {
        val corruptedFile = tempFolder.newFile("corrupt.zim")
        val buffer = ByteBuffer.allocate(80).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray())
        buffer.put(ByteArray(76))

        FileOutputStream(corruptedFile).use { fos ->
            fos.write(buffer.array())
        }

        val info = ZimArchiveManager.readZimHeader(corruptedFile)
        assertFalse(info.isValid)
        assertTrue(info.error?.contains("Invalid magic bytes") == true)
    }

    @Test
    fun testTooSmallFileReturnsInvalid() {
        val tinyFile = tempFolder.newFile("tiny.zim")
        FileOutputStream(tinyFile).use { fos ->
            fos.write(byteArrayOf(0x5A, 0x49, 0x4D))
        }

        val info = ZimArchiveManager.readZimHeader(tinyFile)
        assertFalse(info.isValid)
        assertTrue(info.error?.contains("File too small") == true)
    }

    @Test
    fun testNonExistentFileReturnsInvalid() {
        val nonExistent = File(tempFolder.root, "does_not_exist.zim")
        val info = ZimArchiveManager.readZimHeader(nonExistent)
        assertFalse(info.isValid)
    }

    @Test
    fun testMimeTypeGuessing() {
        assertEquals("text/html", ZimArchiveManager.guessMimeType("page.html"))
        assertEquals("text/html", ZimArchiveManager.guessMimeType("A/index.htm"))
        assertEquals("text/css", ZimArchiveManager.guessMimeType("-/style.css"))
        assertEquals("application/javascript", ZimArchiveManager.guessMimeType("-/script.js"))
        assertEquals("image/png", ZimArchiveManager.guessMimeType("I/photo.png"))
        assertEquals("image/jpeg", ZimArchiveManager.guessMimeType("I/picture.jpg"))
        assertEquals("image/svg+xml", ZimArchiveManager.guessMimeType("I/vector.svg"))
        assertEquals("application/json", ZimArchiveManager.guessMimeType("data.json"))
        assertEquals("font/woff2", ZimArchiveManager.guessMimeType("font.woff2"))
    }

    @Test
    fun testSyntheticZimPureKotlinBinarySearchAndContentReading() {
        val zimFile = tempFolder.newFile("wikipedia_synthetic.zim")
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
            baos.write(0) // null-terminator
        }

        // Reserve 80 bytes for header
        val headerBytes = ByteArray(80)
        baos.write(headerBytes)

        val urlPtrPos = baos.size().toLong()
        // 4 entries in urlPtrPos -> 4 * 8 bytes
        val urlPtrPlaceholder = ByteArray(4 * 8)
        baos.write(urlPtrPlaceholder)

        // Dirent 0: Redirect A/Albert_Einstein -> Index 1 (A/Einstein)
        val d0Offset = baos.size().toLong()
        writeUInt16(0xFFFF) // redirect
        baos.write(0) // paramLen
        baos.write('A'.code) // namespace
        writeUInt32(0L) // revision
        writeUInt32(1L) // redirectIndex
        writeString("Albert_Einstein")
        writeString("Albert Einstein")

        // Dirent 1: Content A/Einstein
        val d1Offset = baos.size().toLong()
        writeUInt16(0) // mimeId 0
        baos.write(0)
        baos.write('A'.code)
        writeUInt32(0L)
        writeUInt32(0L) // cluster 0
        writeUInt32(0L) // blob 0
        writeString("Einstein")
        writeString("Albert Einstein Biography")

        // Dirent 2: Content A/Quantum_mechanics
        val d2Offset = baos.size().toLong()
        writeUInt16(0) // mimeId 0
        baos.write(0)
        baos.write('A'.code)
        writeUInt32(0L)
        writeUInt32(0L) // cluster 0
        writeUInt32(1L) // blob 1
        writeString("Quantum_mechanics")
        writeString("Quantum Mechanics")

        // Dirent 3: Metadata M/Title
        val d3Offset = baos.size().toLong()
        writeUInt16(1) // mimeId 1
        baos.write(0)
        baos.write('M'.code)
        writeUInt32(0L)
        writeUInt32(1L) // cluster 1
        writeUInt32(0L) // blob 0
        writeString("Title")
        writeString("Title")

        // MIME table: "text/html\0text/plain\0\0"
        val mimeListPos = baos.size().toLong()
        writeString("text/html")
        writeString("text/plain")
        baos.write(0) // extra null to terminate list

        // Cluster 0: Uncompressed with 2 blobs
        val cluster0Offset = baos.size().toLong()
        baos.write(0) // uncompressed

        val blob0Data = "<h1>Albert Einstein</h1><p>Theoretical physicist who developed relativity.</p>".toByteArray(Charsets.UTF_8)
        val blob1Data = "<h1>Quantum Mechanics</h1><p>Physics of matter and light on atomic scales.</p>".toByteArray(Charsets.UTF_8)

        // Offsets table: 3 uint32 values (start of blob0, start of blob1, end of blob1)
        val tableSize = 3 * 4
        val off0 = tableSize.toLong()
        val off1 = off0 + blob0Data.size
        val off2 = off1 + blob1Data.size

        writeUInt32(off0)
        writeUInt32(off1)
        writeUInt32(off2)
        baos.write(blob0Data)
        baos.write(blob1Data)

        // Cluster 1: Uncompressed with 1 blob (Metadata Title)
        val cluster1Offset = baos.size().toLong()
        baos.write(0) // uncompressed

        val metaTitleData = "Wikipedia Campfire Edition".toByteArray(Charsets.UTF_8)
        val c1TableSize = 2 * 4
        val c1Off0 = c1TableSize.toLong()
        val c1Off1 = c1Off0 + metaTitleData.size

        writeUInt32(c1Off0)
        writeUInt32(c1Off1)
        baos.write(metaTitleData)

        // Cluster Pointer Table: 2 * 8 bytes
        val clusterPtrPos = baos.size().toLong()
        writeUInt64(cluster0Offset)
        writeUInt64(cluster1Offset)

        val fullBytes = baos.toByteArray()

        // Patch Header at offset 0
        val hBuf = ByteBuffer.wrap(fullBytes).order(ByteOrder.LITTLE_ENDIAN)
        hBuf.put(0x5A.toByte())
        hBuf.put(0x49.toByte())
        hBuf.put(0x4D.toByte())
        hBuf.put(0x04.toByte())
        hBuf.putShort(6.toShort()) // major
        hBuf.putShort(0.toShort()) // minor
        hBuf.position(24)
        hBuf.putInt(4) // articleCount = 4
        hBuf.putInt(2) // clusterCount = 2
        hBuf.putLong(urlPtrPos)
        hBuf.putLong(0L) // titlePtrPos
        hBuf.putLong(clusterPtrPos)
        hBuf.putLong(mimeListPos)
        hBuf.putInt(2) // mainPage = index 2 (Quantum_mechanics)
        hBuf.putInt(-1) // layoutPage

        // Patch urlPtrTable
        val uBuf = ByteBuffer.wrap(fullBytes, urlPtrPos.toInt(), 4 * 8).order(ByteOrder.LITTLE_ENDIAN)
        uBuf.putLong(d0Offset)
        uBuf.putLong(d1Offset)
        uBuf.putLong(d2Offset)
        uBuf.putLong(d3Offset)

        FileOutputStream(zimFile).use { it.write(fullBytes) }

        // Test 1: Header parsing
        val header = ZimArchiveManager.readZimHeader(zimFile)
        assertTrue(header.isValid)
        assertEquals(4L, header.articleCount)
        assertEquals(2L, header.clusterCount)
        assertEquals(2L, header.mainPage)

        // Test 2: Binary search findEntry
        val qmEntry = ZimArchiveManager.findEntry(zimFile, "Quantum_mechanics")
        assertNotNull(qmEntry)
        assertEquals("Quantum_mechanics", qmEntry!!.url)
        assertEquals("Quantum Mechanics", qmEntry.title)
        assertFalse(qmEntry.isRedirect)

        // Test 3: Redirect resolution (A/Albert_Einstein -> A/Einstein)
        val aeEntry = ZimArchiveManager.findEntry(zimFile, "Albert_Einstein")
        assertNotNull(aeEntry)
        assertEquals("Einstein", aeEntry!!.url)
        assertEquals("Albert Einstein Biography", aeEntry.title)

        // Test 4: Metadata lookup
        val titleMeta = ZimArchiveManager.getMetadataString(zimFile, "Title")
        assertEquals("Wikipedia Campfire Edition", titleMeta)

        // Test 5: Pure Kotlin search by keyword
        val searchResults = ZimArchiveManager.searchArchive(zimFile, "quantum")
        assertEquals(1, searchResults.size)
        assertEquals("Quantum Mechanics", searchResults[0].title)

        val searchEinstein = ZimArchiveManager.searchArchive(zimFile, "einstein")
        assertTrue(searchEinstein.isNotEmpty())
        assertTrue(searchEinstein.any { it.title.contains("Einstein", ignoreCase = true) })

        // Test 6: Reading article HTML
        val qmHtml = ZimArchiveManager.readArticleHtml(zimFile.absolutePath, "Quantum_mechanics")
        assertNotNull(qmHtml)
        assertTrue(qmHtml!!.contains("Quantum Mechanics"))
        assertTrue(qmHtml.contains("Physics of matter and light"))

        val einsteinHtml = ZimArchiveManager.readArticleHtml(zimFile.absolutePath, "Albert_Einstein")
        assertNotNull(einsteinHtml)
        assertTrue(einsteinHtml!!.contains("Albert Einstein"))
        assertTrue(einsteinHtml.contains("relativity"))
    }
}
