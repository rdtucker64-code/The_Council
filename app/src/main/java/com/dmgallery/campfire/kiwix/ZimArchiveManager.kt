package com.dmgallery.campfire

import android.content.Context
import android.net.Uri
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.kiwix.libzim.Archive
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import java.util.zip.InflaterInputStream

data class ZimAssetResult(
    val bytes: ByteArray,
    val mimeType: String
)

data class ZimHeaderInfo(
    val isValid: Boolean,
    val majorVersion: Int = 0,
    val minorVersion: Int = 0,
    val articleCount: Long = 0,
    val clusterCount: Long = 0,
    val urlPtrPos: Long = 0L,
    val titlePtrPos: Long = 0L,
    val clusterPtrPos: Long = 0L,
    val mimeListPos: Long = 0L,
    val mainPage: Long = 0xFFFFFFFFL,
    val layoutPage: Long = 0xFFFFFFFFL,
    val checksumPos: Long = 0L,
    val error: String? = null
)

data class ZimDirent(
    val index: Long,
    val mimeId: Int,
    val isRedirect: Boolean,
    val namespace: Char,
    val revision: Long,
    val redirectIndex: Long,
    val clusterNumber: Long,
    val blobNumber: Long,
    val url: String,
    val title: String
)

object ZimArchiveManager {
    private val ZIM_LOCK = ReentrantLock()
    private val openedArchives = ConcurrentHashMap<String, Archive>()
    private val openErrors = ConcurrentHashMap<String, String>()
    private val mimeCache = ConcurrentHashMap<String, List<String>>()

    /**
     * Runs [block] while holding [ZIM_LOCK] if acquired within [lockTimeoutMs];
     * returns null immediately if an abandoned native ZIM call is still holding the lock.
     */
    fun <T> withZimLockTry(lockTimeoutMs: Long = 300L, block: () -> T): T? {
        val acquired = try {
            ZIM_LOCK.tryLock(lockTimeoutMs.coerceAtLeast(1L), TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return null
        }
        if (!acquired) return null
        return try {
            block()
        } finally {
            ZIM_LOCK.unlock()
        }
    }

    internal fun isZimLockHeldForTest(): Boolean = ZIM_LOCK.isLocked

    @Volatile
    private var lastOpenedArchive: Archive? = null

    @Volatile
    var isNativeLoaded: Boolean = false
        private set

    @Volatile
    var nativeInitError: String? = null
        private set

    @Volatile
    private var cachedZimFiles: List<File>? = null
    @Volatile
    private var lastActiveZimPath: String? = null
    @Volatile
    private var lastScanTimeMs: Long = 0L

    init {
        try {
            initNative(null)
        } catch (_: Throwable) {}
    }

    fun initNative(context: Context? = null): Boolean {
        if (isNativeLoaded) return true
        synchronized(this) {
            if (isNativeLoaded) return true

            var lastErr: Throwable? = null

            // 1. Try loading via ReLinker if context is provided
            if (context != null) {
                try {
                    try {
                        com.getkeepsafe.relinker.ReLinker.loadLibrary(context, "c++_shared")
                    } catch (_: Throwable) {}
                    com.getkeepsafe.relinker.ReLinker.loadLibrary(context, "zim")
                    com.getkeepsafe.relinker.ReLinker.loadLibrary(context, "zim_wrapper")
                    try { com.getkeepsafe.relinker.ReLinker.loadLibrary(context, "kiwix") } catch (_: Throwable) {}
                    try { com.getkeepsafe.relinker.ReLinker.loadLibrary(context, "kiwix_wrapper") } catch (_: Throwable) {}
                    isNativeLoaded = true
                    nativeInitError = null
                    return true
                } catch (t: Throwable) {
                    lastErr = t
                    android.util.Log.w("ZimArchiveManager", "ReLinker load failed: ${t.message}, trying System.loadLibrary fallback...")
                }
            }

            // 2. Standard System.loadLibrary fallback
            try {
                try { System.loadLibrary("c++_shared") } catch (_: Throwable) {}
                System.loadLibrary("zim")
                System.loadLibrary("zim_wrapper")
                try { System.loadLibrary("kiwix") } catch (_: Throwable) {}
                try { System.loadLibrary("kiwix_wrapper") } catch (_: Throwable) {}
                isNativeLoaded = true
                nativeInitError = null
                return true
            } catch (t: Throwable) {
                val err = lastErr ?: t
                nativeInitError = "${err.javaClass.simpleName}: ${err.message}"
                android.util.Log.e("ZimArchiveManager", "Failed to load native libzim: $nativeInitError", err)
                isNativeLoaded = false
                return false
            }
        }
    }

    private fun readUInt16LE(raf: RandomAccessFile): Int {
        val b = ByteArray(2)
        raf.readFully(b)
        return (b[0].toInt() and 0xFF) or ((b[1].toInt() and 0xFF) shl 8)
    }

    private fun readUInt32LE(raf: RandomAccessFile): Long {
        val b = ByteArray(4)
        raf.readFully(b)
        return (b[0].toLong() and 0xFF) or
                ((b[1].toLong() and 0xFF) shl 8) or
                ((b[2].toLong() and 0xFF) shl 16) or
                ((b[3].toLong() and 0xFF) shl 24)
    }

    private fun readUInt64LE(raf: RandomAccessFile): Long {
        val b = ByteArray(8)
        raf.readFully(b)
        return (b[0].toLong() and 0xFF) or
                ((b[1].toLong() and 0xFF) shl 8) or
                ((b[2].toLong() and 0xFF) shl 16) or
                ((b[3].toLong() and 0xFF) shl 24) or
                ((b[4].toLong() and 0xFF) shl 32) or
                ((b[5].toLong() and 0xFF) shl 40) or
                ((b[6].toLong() and 0xFF) shl 48) or
                ((b[7].toLong() and 0xFF) shl 56)
    }

    private fun readNullTerminatedString(raf: RandomAccessFile, maxLen: Int = 4096): String {
        val baos = ByteArrayOutputStream(64)
        var count = 0
        while (count < maxLen) {
            val b = raf.read()
            if (b <= 0) break // 0 = null terminator, -1 = EOF
            baos.write(b)
            count++
        }
        return baos.toString(Charsets.UTF_8.name())
    }

    fun readZimHeader(file: File): ZimHeaderInfo {
        if (!file.exists() || file.length() < 80) {
            return ZimHeaderInfo(false, error = "File too small or does not exist")
        }
        return try {
            RandomAccessFile(file, "r").use { raf ->
                readZimHeader(raf)
            }
        } catch (e: Exception) {
            ZimHeaderInfo(false, error = "${e.javaClass.simpleName}: ${e.message}")
        }
    }

    fun readZimHeader(raf: RandomAccessFile): ZimHeaderInfo {
        if (raf.length() < 80) {
            return ZimHeaderInfo(false, error = "File too small or does not exist")
        }
        raf.seek(0)
        val magic = ByteArray(4)
        raf.readFully(magic)
        if (magic[0] != 0x5A.toByte() || magic[1] != 0x49.toByte() || magic[2] != 0x4D.toByte() || magic[3] != 0x04.toByte()) {
            val hex = magic.joinToString(" ") { "%02X".format(it) }
            return ZimHeaderInfo(false, error = "Invalid magic bytes: [$hex] (expected [5A 49 4D 04])")
        }
        val major = readUInt16LE(raf)
        val minor = readUInt16LE(raf)
        raf.skipBytes(16) // skip UUID
        val articleCount = readUInt32LE(raf)
        val clusterCount = readUInt32LE(raf)
        val urlPtrPos = readUInt64LE(raf)
        val titlePtrPos = readUInt64LE(raf)
        val clusterPtrPos = readUInt64LE(raf)
        val mimeListPos = readUInt64LE(raf)
        val mainPage = readUInt32LE(raf)
        val layoutPage = readUInt32LE(raf)
        val checksumPos = if (raf.length() >= 80) {
            try { readUInt64LE(raf) } catch (_: Throwable) { 0L }
        } else 0L

        return ZimHeaderInfo(
            isValid = true,
            majorVersion = major,
            minorVersion = minor,
            articleCount = articleCount,
            clusterCount = clusterCount,
            urlPtrPos = urlPtrPos,
            titlePtrPos = titlePtrPos,
            clusterPtrPos = clusterPtrPos,
            mimeListPos = mimeListPos,
            mainPage = mainPage,
            layoutPage = layoutPage,
            checksumPos = checksumPos
        )
    }

    fun getMimeList(file: File, header: ZimHeaderInfo): List<String> {
        mimeCache[file.absolutePath]?.let { return it }
        val list = try {
            RandomAccessFile(file, "r").use { raf ->
                if (header.mimeListPos <= 0 || header.mimeListPos >= raf.length()) {
                    emptyList()
                } else {
                    raf.seek(header.mimeListPos)
                    val mimes = mutableListOf<String>()
                    while (true) {
                        val s = readNullTerminatedString(raf, 256)
                        if (s.isEmpty()) break
                        mimes.add(s)
                    }
                    mimes
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
        mimeCache[file.absolutePath] = list
        return list
    }

    fun readDirentAtIndex(raf: RandomAccessFile, header: ZimHeaderInfo, index: Long): ZimDirent? {
        if (!header.isValid || index < 0 || index >= header.articleCount) return null
        val ptrOffset = header.urlPtrPos + index * 8L
        if (ptrOffset + 8L > raf.length()) return null

        raf.seek(ptrOffset)
        val direntOffset = readUInt64LE(raf)
        if (direntOffset <= 0 || direntOffset + 12L > raf.length()) return null

        raf.seek(direntOffset)
        val mimeId = readUInt16LE(raf)
        val paramLen = raf.read() and 0xFF
        val namespace = (raf.read() and 0xFF).toChar()
        val revision = readUInt32LE(raf)

        val isRedirect = (mimeId == 0xFFFF)
        val redirectIndex: Long
        val clusterNumber: Long
        val blobNumber: Long

        if (isRedirect) {
            redirectIndex = readUInt32LE(raf)
            clusterNumber = -1L
            blobNumber = -1L
        } else {
            redirectIndex = -1L
            clusterNumber = readUInt32LE(raf)
            blobNumber = readUInt32LE(raf)
        }

        val url = readNullTerminatedString(raf, 2048)
        val title = readNullTerminatedString(raf, 2048)

        return ZimDirent(
            index = index,
            mimeId = mimeId,
            isRedirect = isRedirect,
            namespace = namespace,
            revision = revision,
            redirectIndex = redirectIndex,
            clusterNumber = clusterNumber,
            blobNumber = blobNumber,
            url = url,
            title = if (title.isNotBlank()) title else url.replace('_', ' ')
        )
    }

    fun resolveRedirect(raf: RandomAccessFile, header: ZimHeaderInfo, entry: ZimDirent, maxHops: Int = 5): ZimDirent {
        var cur = entry
        var hops = 0
        while (cur.isRedirect && hops < maxHops) {
            val targetIdx = cur.redirectIndex
            if (targetIdx < 0 || targetIdx >= header.articleCount) break
            val target = readDirentAtIndex(raf, header, targetIdx) ?: break
            cur = target
            hops++
        }
        return cur
    }

    fun findEntryByNamespaceAndUrl(
        raf: RandomAccessFile,
        header: ZimHeaderInfo,
        targetNs: Char,
        targetUrl: String
    ): ZimDirent? {
        if (!header.isValid || header.articleCount <= 0) return null
        var low = 0L
        var high = header.articleCount - 1L

        while (low <= high) {
            val mid = (low + high) ushr 1
            val entry = readDirentAtIndex(raf, header, mid) ?: break
            val nsCmp = entry.namespace.compareTo(targetNs)
            val cmp = if (nsCmp != 0) nsCmp else entry.url.compareTo(targetUrl)

            if (cmp < 0) {
                low = mid + 1L
            } else if (cmp > 0) {
                high = mid - 1L
            } else {
                return resolveRedirect(raf, header, entry)
            }
        }
        return null
    }

    fun findLowerBound(
        raf: RandomAccessFile,
        header: ZimHeaderInfo,
        targetNs: Char,
        targetPrefix: String
    ): Long {
        var low = 0L
        var high = header.articleCount - 1L
        var ans = header.articleCount

        while (low <= high) {
            val mid = (low + high) ushr 1
            val entry = readDirentAtIndex(raf, header, mid) ?: break
            val nsCmp = entry.namespace.compareTo(targetNs)
            val cmp = if (nsCmp != 0) nsCmp else entry.url.compareTo(targetPrefix)

            if (cmp >= 0) {
                ans = mid
                high = mid - 1L
            } else {
                low = mid + 1L
            }
        }
        return ans
    }

    fun findEntry(file: File, rawPath: String): ZimDirent? {
        val header = readZimHeader(file)
        if (!header.isValid) return null
        return try {
            RandomAccessFile(file, "r").use { raf ->
                findEntry(raf, header, rawPath)
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun findEntry(raf: RandomAccessFile, header: ZimHeaderInfo, rawPath: String): ZimDirent? {
        val clean = rawPath.substringBefore('?').substringBefore('#').trim().trimStart('/')

        // Main page lookup
        if (clean.isBlank() || clean.equals("main", ignoreCase = true) || clean.equals("__main__", ignoreCase = true) || clean.equals("index.html", ignoreCase = true)) {
            if (header.mainPage in 0 until header.articleCount) {
                val mainEntry = readDirentAtIndex(raf, header, header.mainPage)
                if (mainEntry != null) return resolveRedirect(raf, header, mainEntry)
            }
            val mainCandidates = listOf(
                'C' to "wiki/Main_Page",
                'C' to "wiki/Wikipedia:Main_Page",
                'A' to "Main_Page",
                'A' to "Main_Page.html",
                'A' to "Wikipedia:Main_Page",
                'A' to "Wikipedia:Main_Page.html",
                'C' to "main", 'A' to "main",
                'C' to "index.html", 'A' to "index.html",
                'C' to "home", 'A' to "home",
                'C' to "welcome", 'A' to "welcome"
            )
            for ((ns, u) in mainCandidates) {
                findEntryByNamespaceAndUrl(raf, header, ns, u)?.let { return it }
            }
        }

        // Direct namespace prefix check, e.g. "A/..." or "C/..." or "-/..."
        if (clean.length >= 2 && clean[1] == '/') {
            val ns = clean[0]
            val sub = clean.substring(2)
            findEntryByNamespaceAndUrl(raf, header, ns, sub)?.let { return it }
            findEntryByNamespaceAndUrl(raf, header, 'C', clean)?.let { return it }
            findEntryByNamespaceAndUrl(raf, header, 'C', sub)?.let { return it }
            findEntryByNamespaceAndUrl(raf, header, 'A', sub)?.let { return it }
        }

        // Without namespace prefix
        val candidates = listOf(
            'C' to clean,
            'A' to clean,
            'C' to clean.replace(' ', '_'),
            'A' to clean.replace(' ', '_'),
            'C' to "A/$clean",
            'C' to "wiki/$clean",
            '-' to clean,
            'I' to clean,
            'M' to clean
        )
        for ((ns, u) in candidates) {
            findEntryByNamespaceAndUrl(raf, header, ns, u)?.let { return it }
        }
        return null
    }

    @Volatile
    private var lastDecompCluster: Pair<String, ByteArray>? = null

    fun readEntryData(file: File, dirent: ZimDirent, context: Context? = null): ByteArray? {
        // 1. Integer-index access via Archive if native is loaded (bypasses C++ path/transliterator lookups)
        val arc = if (isNativeLoaded || context != null) getOrOpenArchive(file.absolutePath, context) else null
        if (arc != null) {
            try {
                val entry = arc.getEntryByPath(dirent.index.toInt())
                var hops = 0
                var cur = entry
                while (cur.isRedirect && hops < 5) {
                    cur = cur.redirectEntry
                    hops++
                }
                val item = cur.getItem(false)
                val bytes = item.data.data
                if (bytes != null && bytes.isNotEmpty()) {
                    return bytes
                }
            } catch (t: Throwable) {
                android.util.Log.w("ZimArchiveManager", "Native readEntryData(${dirent.index}) failed: ${t.message}, trying pure Kotlin fallback...")
            }
        }

        // 2. Pure-Kotlin uncompressed & Deflate cluster reader fallback
        return try {
            val header = readZimHeader(file)
            if (!header.isValid || dirent.clusterNumber < 0 || dirent.clusterNumber >= header.clusterCount) return null
            RandomAccessFile(file, "r").use { raf ->
                val cPtrOffset = header.clusterPtrPos + dirent.clusterNumber * 8L
                if (cPtrOffset + 8L > raf.length()) return null
                raf.seek(cPtrOffset)
                val clusterOffset = readUInt64LE(raf)
                if (clusterOffset <= 0 || clusterOffset >= raf.length()) return null

                raf.seek(clusterOffset)
                val compType = raf.read() and 0xFF
                val isExtendedOffsets = (compType and 0x10) != 0
                val rawComp = compType and 0x0F
                val offsetSize = if (isExtendedOffsets) 8L else 4L

                if (rawComp <= 1) {
                    val blobIdx = dirent.blobNumber
                    val blobPtrPos = clusterOffset + 1L + blobIdx * offsetSize
                    raf.seek(blobPtrPos)
                    val blobStart = if (isExtendedOffsets) readUInt64LE(raf) else readUInt32LE(raf)
                    val blobEnd = if (isExtendedOffsets) readUInt64LE(raf) else readUInt32LE(raf)
                    val blobLen = (blobEnd - blobStart).toInt()
                    if (blobLen in 1..99_999_999) {
                        raf.seek(clusterOffset + 1L + blobStart)
                        val data = ByteArray(blobLen)
                        raf.readFully(data)
                        return data
                    }
                } else if (rawComp == 2 || rawComp == 3) {
                    val clusterCacheKey = "${file.absolutePath}:${dirent.clusterNumber}"
                    val cachedCluster = lastDecompCluster
                    val decompBytes = if (cachedCluster != null && cachedCluster.first == clusterCacheKey) {
                        cachedCluster.second
                    } else {
                        val nextClusterOffset = if (dirent.clusterNumber + 1 < header.clusterCount) {
                            raf.seek(header.clusterPtrPos + (dirent.clusterNumber + 1) * 8L)
                            readUInt64LE(raf)
                        } else raf.length()
                        val compLen = (nextClusterOffset - clusterOffset - 1L).toInt()
                        if (compLen !in 1..99_999_999) return null
                        val compBytes = ByteArray(compLen)
                        raf.seek(clusterOffset + 1L)
                        raf.readFully(compBytes)
                        val inflated = InflaterInputStream(ByteArrayInputStream(compBytes)).readBytes()
                        lastDecompCluster = clusterCacheKey to inflated
                        inflated
                    }
                    val blobIdx = dirent.blobNumber.toInt()
                    val step = offsetSize.toInt()
                    if (decompBytes.size >= (blobIdx + 2) * step) {
                        fun readOffset(pos: Int): Int {
                            return (decompBytes[pos].toInt() and 0xFF) or
                                    ((decompBytes[pos + 1].toInt() and 0xFF) shl 8) or
                                    ((decompBytes[pos + 2].toInt() and 0xFF) shl 16) or
                                    ((decompBytes[pos + 3].toInt() and 0xFF) shl 24)
                        }
                        val blobOffset0 = readOffset(blobIdx * step)
                        val blobOffset1 = readOffset((blobIdx + 1) * step)
                        if (blobOffset1 > blobOffset0 && blobOffset1 <= decompBytes.size) {
                            return decompBytes.copyOfRange(blobOffset0, blobOffset1)
                        }
                    }
                }
                null
            }
        } catch (t: Throwable) {
            android.util.Log.e("ZimArchiveManager", "Kotlin cluster read error: ${t.message}")
            null
        }
    }

    fun getMetadataString(file: File, key: String): String? {
        if (isNativeLoaded) {
            try {
                val arc = getOrOpenArchive(file.absolutePath)
                if (arc != null) {
                    val str = arc.getMetadata(key)
                    if (!str.isNullOrBlank()) return str.trim()
                    val lower = arc.getMetadata(key.lowercase())
                    if (!lower.isNullOrBlank()) return lower.trim()
                }
            } catch (_: Throwable) {}
        }

        val candidates = listOf(
            "M/$key",
            "M/${key.lowercase()}",
            key,
            key.lowercase()
        )
        for (cand in candidates) {
            val dirent = findEntry(file, cand)
            if (dirent != null && (dirent.namespace == 'M' || dirent.url.startsWith("M/") || dirent.namespace == 'C')) {
                val bytes = readEntryData(file, dirent)
                if (bytes != null && bytes.isNotEmpty()) {
                    val str = String(bytes, Charsets.UTF_8).trim()
                    if (str.isNotBlank()) return str
                }
            }
        }
        return null
    }

    fun searchArchive(file: File, query: String, maxHits: Int = 8): List<ZimHit> {
        ZIM_LOCK.lock()
        return try {
            searchArchiveLocked(file, query, maxHits)
        } finally {
            ZIM_LOCK.unlock()
        }
    }

    /**
     * Bounded-wait search for background search routing: returns null if [ZIM_LOCK] is currently
     * held by a slow/abandoned native ZIM call so the caller fails fast instead of blocking.
     */
    fun searchArchiveNonBlocking(
        file: File,
        query: String,
        maxHits: Int = 8,
        lockTimeoutMs: Long = 300L
    ): List<ZimHit>? = withZimLockTry(lockTimeoutMs) {
        searchArchiveLocked(file, query, maxHits)
    }

    /**
     * Item 4: Tokenizes a multi-word query into ordered ZIM search probes:
     * 1. Full phrase (Wikipedia sentence-case, Title Case, lowercase)
     * 2. Contiguous multi-word subsets (length k-1 down to 2) in sentence-case & Title Case
     * 3. Non-contiguous 2-word significant pairs (for 3..5 term queries)
     * 4. Individual significant terms as fallback pool (longest/most distinctive first)
     */
    internal fun buildMultiwordSearchTerms(query: String): List<String> {
        val cleanQuery = query.trim().replace(Regex("[\"'`]+"), "")
        if (cleanQuery.isBlank()) return emptyList()

        val stopWords = CodeBookQueryCleaner.FILLER_WORDS + setOf("timeline", "history")
        val coreWords = cleanQuery.split(Regex("[^a-zA-Z0-9]+"))
            .map { it.trim() }
            .filter { it.length >= 2 && it.lowercase(Locale.ROOT) !in stopWords }
            .distinctBy { it.lowercase(Locale.ROOT) }

        fun sentenceCase(words: List<String>, sep: String): String {
            return words.mapIndexed { idx, w ->
                val low = w.lowercase(Locale.ROOT)
                if (idx == 0) low.replaceFirstChar { it.titlecase(Locale.ROOT) } else low
            }.joinToString(sep)
        }

        fun titleCase(words: List<String>, sep: String): String {
            return words.joinToString(sep) { w ->
                w.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
            }
        }

        fun addPhraseVariants(dest: MutableList<String>, words: List<String>) {
            if (words.isEmpty()) return
            dest.add(sentenceCase(words, "_"))
            dest.add(titleCase(words, "_"))
            dest.add(words.joinToString("_") { it.lowercase(Locale.ROOT) })
            if (words.size >= 2) {
                dest.add(sentenceCase(words, " "))
            }
        }

        val terms = mutableListOf<String>()
        if (coreWords.size >= 2) {
            // 1. Full phrase variants
            addPhraseVariants(terms, coreWords)
            // 2. Contiguous multi-word subsets (e.g. "Hydraulic_ram", "Ram_pump" for "hydraulic ram pump")
            val maxSubLen = minOf(coreWords.size - 1, 3)
            for (len in maxSubLen downTo 2) {
                for (start in 0..(coreWords.size - len)) {
                    addPhraseVariants(terms, coreWords.subList(start, start + len))
                }
            }
            // 3. Non-contiguous 2-word pairs (e.g. "Hydraulic_pump")
            if (coreWords.size in 3..5) {
                for (i in coreWords.indices) {
                    for (j in (i + 2) until coreWords.size) {
                        addPhraseVariants(terms, listOf(coreWords[i], coreWords[j]))
                    }
                }
            }
        } else {
            val rawWords = cleanQuery.split(Regex("\\s+")).filter { it.isNotBlank() }
            addPhraseVariants(terms, rawWords)
        }

        // 4. Individual significant words (longest/most distinctive first so generic first words don't monopolize)
        val fallbackWords = coreWords.ifEmpty {
            cleanQuery.split(Regex("[^a-zA-Z0-9]+")).filter { it.length >= 2 }
        }.sortedByDescending { it.length }
        for (cw in fallbackWords) {
            val low = cw.lowercase(Locale.ROOT)
            terms.add(low.replaceFirstChar { it.titlecase(Locale.ROOT) })
            terms.add(low)
        }

        return terms.filter { it.isNotBlank() }.distinct()
    }

    /**
     * Item 4: Ranks candidate ZIM hits by query-term coverage rather than raw alphabetical prefix order.
     * Contiguous multi-word matches and higher query-term coverage outrank single-word prefix hits.
     */
    internal fun rankZimHitsByCoverage(
        hits: List<ZimHit>,
        query: String,
        maxHits: Int
    ): List<ZimHit> {
        if (hits.isEmpty() || maxHits <= 0) return emptyList()

        val cleanQuery = query.trim().replace(Regex("[\"'`]+"), "")
        val stopWords = CodeBookQueryCleaner.FILLER_WORDS + setOf("timeline", "history")
        val coreWords = cleanQuery.split(Regex("[^a-zA-Z0-9]+"))
            .map { it.lowercase(Locale.ROOT) }
            .filter { it.length >= 2 && it !in stopWords }
            .distinct()
        if (coreWords.isEmpty()) return hits.take(maxHits)

        val coreStems = coreWords.map { KbUtils.stemWord(it) }
        val fullPhrase = coreWords.joinToString(" ")
        val bigrams = if (coreWords.size >= 2) {
            (0 until coreWords.size - 1).map { "${coreWords[it]} ${coreWords[it + 1]}" }
        } else emptyList()

        fun scoreHit(hit: ZimHit): Double {
            val normTitle = hit.title.replace('_', ' ').lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()
            val normPath = hit.path.substringAfter('/').replace('_', ' ').lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()
            val titleTokens = normTitle.split(Regex("[^a-z0-9]+")).filter { it.length >= 2 }
            val titleStems = titleTokens.map { KbUtils.stemWord(it) }.toSet()
            val pathTokens = normPath.split(Regex("[^a-z0-9]+")).filter { it.length >= 2 }
            val pathStems = pathTokens.map { KbUtils.stemWord(it) }.toSet()

            var score = 0.0
            if (normTitle == fullPhrase || normPath == fullPhrase) {
                score += 100.0
            } else if (coreWords.size >= 2 && normTitle.contains(fullPhrase)) {
                score += 45.0
            }
            val matchedBigrams = bigrams.count { bg -> normTitle.contains(bg) || normPath.contains(bg) }
            score += matchedBigrams * 28.0

            var titleMatched = 0
            var pathOnlyMatched = 0
            for (i in coreWords.indices) {
                val w = coreWords[i]
                val st = coreStems[i]
                val inTitle = w in titleTokens || st in titleStems ||
                    titleTokens.any { it.startsWith(w) || (w.length >= 4 && it.contains(w)) }
                val inPath = w in pathTokens || st in pathStems
                if (inTitle) {
                    titleMatched++
                    score += 22.0
                } else if (inPath) {
                    pathOnlyMatched++
                    score += 10.0
                }
            }

            val totalMatched = titleMatched + pathOnlyMatched
            val coverage = totalMatched.toDouble() / coreWords.size.toDouble()
            score += coverage * 35.0

            // Penalize extra unrelated words in the title so concise matches ("Hydraulic ram")
            // beat tangential compound titles ("Electro-hydraulic water closet")
            val extraTitleWords = (titleTokens.size - titleMatched).coerceAtLeast(0)
            score -= extraTitleWords * 3.5

            if (normTitle.contains("(disambiguation)") || normTitle.startsWith("list of ")) {
                score -= 18.0
            }
            return score
        }

        return hits
            .distinctBy { it.path.lowercase(Locale.ROOT) }
            .map { it to scoreHit(it) }
            .sortedWith(compareByDescending<Pair<ZimHit, Double>> { it.second }.thenBy { it.first.title.length })
            .take(maxHits)
            .map { it.first }
    }

    /**
     * Pure-Kotlin simulation of ZIM prefix probing + multiword candidate pooling + coverage ranking
     * over a synthetic list of archive titles (used for deterministic JVM unit tests).
     */
    internal fun searchTitleListByCoverage(
        archiveTitles: List<String>,
        query: String,
        maxHits: Int = 3,
        archiveFilename: String = "wikipedia_en_test.zim"
    ): List<ZimHit> {
        val cleanQuery = query.trim().replace(Regex("[\"'`]+"), "")
        if (cleanQuery.isBlank() || archiveTitles.isEmpty()) return emptyList()

        val sorted = archiveTitles.map { title ->
            val url = title.replace(' ', '_')
            url to title
        }.sortedBy { it.first }

        val terms = buildMultiwordSearchTerms(cleanQuery)
        val poolLimit = (maxHits * 10).coerceAtLeast(30)
        val hits = mutableListOf<ZimHit>()
        val seenPaths = HashSet<String>()

        for (term in terms) {
            if (hits.size >= poolLimit) break
            val termLower = term.replace('_', ' ').lowercase(Locale.ROOT)
            val qLower = cleanQuery.lowercase(Locale.ROOT)
            val isSingleWordProbe = !term.contains('_') && !term.contains(' ')
            val perTermCap = if (isSingleWordProbe) 8 else 15
            var addedForTerm = 0

            // Emulate case-sensitive sorted lower-bound scan (identical to searchArchiveLocked)
            var lo = 0
            var hi = sorted.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (sorted[mid].first < term) lo = mid + 1 else hi = mid
            }
            val scanEnd = minOf(lo + 40, sorted.size)
            for (idx in lo until scanEnd) {
                if (hits.size >= poolLimit || addedForTerm >= perTermCap) break
                val (url, title) = sorted[idx]
                val normP = url.replace('_', ' ').lowercase(Locale.ROOT)
                val normT = title.replace('_', ' ').lowercase(Locale.ROOT)
                if (normT.contains(termLower) || normP.contains(termLower) ||
                    normT.contains(qLower) || normP.contains(qLower)
                ) {
                    val pathKey = "C/$url"
                    if (seenPaths.add(pathKey)) {
                        hits.add(
                            ZimHit(
                                title = title,
                                path = pathKey,
                                snippet = "",
                                archivePath = "/fake/$archiveFilename",
                                archiveFilename = archiveFilename
                            )
                        )
                        addedForTerm++
                    }
                }
            }
        }

        return rankZimHitsByCoverage(hits, cleanQuery, maxHits)
    }

    private fun searchArchiveLocked(file: File, query: String, maxHits: Int = 8): List<ZimHit> {
        val header = readZimHeader(file)
        if (!header.isValid || header.articleCount <= 0) return emptyList()

        val cleanQuery = query.trim().replace(Regex("[\"'`]+"), "")
        if (cleanQuery.isBlank()) return emptyList()

        val searchTerms = buildMultiwordSearchTerms(cleanQuery)
        val poolLimit = (maxHits * 10).coerceAtLeast(30)
        val hits = mutableListOf<ZimHit>()
        val seenPaths = HashSet<String>()

        try {
            RandomAccessFile(file, "r").use { raf ->
                for (term in searchTerms) {
                    if (hits.size >= poolLimit) break
                    val isSingleWordProbe = !term.contains('_') && !term.contains(' ')
                    val perTermCap = if (isSingleWordProbe) 8 else 15
                    var addedForTerm = 0
                    val targetNamespaces = charArrayOf('C', 'A')
                    for (ns in targetNamespaces) {
                        if (hits.size >= poolLimit || addedForTerm >= perTermCap) break
                        val lb = findLowerBound(raf, header, ns, term)
                        val scanEnd = minOf(lb + 40L, header.articleCount)

                        for (idx in lb until scanEnd) {
                            if (hits.size >= poolLimit || addedForTerm >= perTermCap) break
                            val rawEntry = readDirentAtIndex(raf, header, idx) ?: break
                            if (rawEntry.namespace != ns) break // Passed the namespace

                            val entry = resolveRedirect(raf, header, rawEntry)
                            if (entry.namespace != 'C' && entry.namespace != 'A') continue

                            val p = entry.url
                            val t = entry.title

                            // Exclude layout, images, and search metadata
                            if (p.startsWith("-/") || p.startsWith("I/") || p.startsWith("M/") || p.startsWith("X/")) continue
                            if (p.endsWith(".css") || p.endsWith(".js") || p.endsWith(".png") || p.endsWith(".jpg")) continue

                            val normP = p.replace('_', ' ').lowercase(Locale.ROOT)
                            val normT = t.replace('_', ' ').lowercase(Locale.ROOT)
                            val qLower = cleanQuery.lowercase(Locale.ROOT)
                            val termLower = term.replace('_', ' ').lowercase(Locale.ROOT)

                            val matches = normT.contains(termLower) || normP.contains(termLower) ||
                                    normT.contains(qLower) || normP.contains(qLower)

                            if (matches) {
                                val pathKey = "${entry.namespace}/${entry.url}"
                                if (seenPaths.add(pathKey)) {
                                    hits.add(
                                        ZimHit(
                                            title = t,
                                            path = pathKey,
                                            snippet = "",
                                            archivePath = file.absolutePath,
                                            archiveFilename = file.name
                                        )
                                    )
                                    addedForTerm++
                                }
                            }
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            android.util.Log.e("ZimArchiveManager", "searchArchive error on ${file.name}: ${t.message}", t)
        }

        return rankZimHitsByCoverage(hits, cleanQuery, maxHits)
    }

    fun readArticleHtml(archivePath: String, path: String, context: Context? = null): String? {
        ZIM_LOCK.lock()
        return try {
            readArticleHtmlLocked(archivePath, path, context)
        } finally {
            ZIM_LOCK.unlock()
        }
    }

    fun readArticleHtmlNonBlocking(
        archivePath: String,
        path: String,
        context: Context? = null,
        lockTimeoutMs: Long = 300L
    ): String? = withZimLockTry(lockTimeoutMs) {
        readArticleHtmlLocked(archivePath, path, context)
    }

    private fun readArticleHtmlLocked(archivePath: String, path: String, context: Context? = null): String? {
        val file = File(archivePath)
        if (!file.exists()) return null
        val dirent = findEntry(file, path) ?: return null
        val data = readEntryData(file, dirent, context) ?: return null
        return String(data, Charsets.UTF_8)
    }

    fun findAllZimFiles(context: Context, forceRefresh: Boolean = false): List<File> {
        val now = System.currentTimeMillis()
        val cached = cachedZimFiles
        if (!forceRefresh && cached != null && (now - lastScanTimeMs < 10_000L)) {
            return cached
        }

        val roots = mutableListOf<File>()
        // App-specific external storage (models/kiwix)
        context.getExternalFilesDir(null)?.let { ext ->
            roots.add(File(ext, "models/kiwix"))
            roots.add(ext)
        }
        // App-specific internal storage
        roots.add(File(context.filesDir, "models/kiwix"))
        roots.add(context.filesDir)

        // Standard public locations (safe checks)
        try {
            val pubKiwix = File("/storage/emulated/0/Kiwix")
            if (pubKiwix.exists()) roots.add(pubKiwix)
        } catch (_: Throwable) {}
        try {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)?.let { dl ->
                if (dl.exists()) roots.add(dl)
            }
        } catch (_: Throwable) {}

        val found = mutableListOf<File>()
        val visitedDirs = HashSet<String>()

        fun scanDir(dir: File, depth: Int) {
            if (depth > 2) return // Guard against deep directory traversal
            val dirPath = try { dir.canonicalPath } catch (_: Throwable) { dir.absolutePath }
            if (!visitedDirs.add(dirPath)) return
            val children = try { dir.listFiles() } catch (_: Throwable) { null } ?: return
            for (child in children) {
                try {
                    if (child.isDirectory && depth < 2) {
                        scanDir(child, depth + 1)
                    } else if (
                        child.isFile &&
                        child.name.endsWith(".zim", ignoreCase = true) &&
                        !child.name.endsWith(".meta4", ignoreCase = true) &&
                        !child.name.endsWith(".part", ignoreCase = true) &&
                        !child.name.contains(".tmp", ignoreCase = true) &&
                        child.length() > 80L
                    ) {
                        found.add(child)
                    }
                } catch (_: Throwable) {}
            }
        }

        for (root in roots) {
            try {
                if (root.exists()) scanDir(root, 0)
            } catch (_: Throwable) {}
        }

        val distinct = found.distinctBy {
            try { it.canonicalPath } catch (_: Throwable) { it.absolutePath }
        }
        cachedZimFiles = distinct
        lastScanTimeMs = now
        return distinct
    }

    fun getOrOpenArchive(path: String, context: Context? = null): Archive? {
        openedArchives[path]?.let { return it }

        if (!isNativeLoaded) {
            if (context != null) {
                initNative(context)
            }
            if (!isNativeLoaded) {
                val err = "Native libzim library is not loaded (${nativeInitError ?: "Unknown error"}). Cannot open archive."
                openErrors[path] = err
                android.util.Log.e("ZimArchiveManager", err)
                return null
            }
        }

        val file = File(path)
        val header = readZimHeader(file)
        if (!header.isValid) {
            val err = "File verification failed: ${header.error}"
            openErrors[path] = err
            android.util.Log.e("ZimArchiveManager", "Invalid ZIM archive $path: $err")
            return null
        }

        var mainError: Throwable? = null
        try {
            val archive = Archive(path)
            openedArchives[path] = archive
            openErrors.remove(path)
            return archive
        } catch (t: Throwable) {
            mainError = t
            android.util.Log.w("ZimArchiveManager", "Archive(path) failed for $path: ${t.message}, attempting FileDescriptor fallback...")
        }

        try {
            val pfd = android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
            if (pfd != null && pfd.fileDescriptor.valid()) {
                val archive = Archive(pfd.fileDescriptor)
                openedArchives[path] = archive
                openErrors.remove(path)
                return archive
            }
        } catch (fallbackErr: Throwable) {
            android.util.Log.e("ZimArchiveManager", "Archive(FileDescriptor) also failed for $path: ${fallbackErr.message}")
        }

        val t = mainError
        val errDetail = "Exception: ${t.javaClass.name}: ${t.message} | Header: [v${header.majorVersion}.${header.minorVersion}, articles=${header.articleCount}]"
        openErrors[path] = errDetail
        android.util.Log.e("ZimArchiveManager", "Could not open ZIM archive $path: $errDetail", t)
        return null
    }

    fun getAllArchives(context: Context): List<Archive> {
        if (!isNativeLoaded && !initNative(context)) return emptyList()
        return findAllZimFiles(context).mapNotNull { getOrOpenArchive(it.absolutePath, context) }
    }

    fun generateLibraryIndexHtml(context: Context): ZimAssetResult {
        initNative(context)

        val distinctFiles = try {
            findAllZimFiles(context, forceRefresh = true)
        } catch (t: Throwable) {
            android.util.Log.e("ZimArchiveManager", "Error scanning ZIM files: ${t.message}", t)
            emptyList()
        }

        val extDir = context.getExternalFilesDir(null)?.absolutePath ?: context.filesDir.absolutePath
        val kiwixTargetDir = File(extDir, "models/kiwix").absolutePath

        val html = buildString {
            append("""
                <!DOCTYPE html>
                <html>
                <head>
                  <meta charset="UTF-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1.0">
                  <title>Kiwix Local ZIM Library</title>
                  <style>
                    body { font-family: system-ui, -apple-system, sans-serif; padding: 20px; background-color: #121212; color: #e0e0e0; margin: 0; }
                    h1 { color: #ff9800; font-size: 22px; border-bottom: 2px solid #333; padding-bottom: 10px; margin-top: 0; }
                    .warning { background: #3e2723; border-left: 4px solid #ff9800; padding: 12px 16px; margin-bottom: 16px; border-radius: 4px; font-size: 14px; }
                    .archive-card { background: #1e1e1e; border: 1px solid #333; border-radius: 8px; padding: 16px; margin-bottom: 14px; }
                    .archive-card.error { border-color: #d32f2f; }
                    .archive-title { font-size: 18px; font-weight: bold; color: #64b5f6; text-decoration: none; display: block; margin-bottom: 6px; }
                    .archive-meta { font-size: 13px; color: #aaa; word-break: break-all; }
                    .empty-state { text-align: center; padding: 32px 16px; color: #aaa; background: #1e1e1e; border: 1px solid #333; border-radius: 8px; }
                    .empty-state code { display: block; margin-top: 10px; padding: 8px; background: #000; color: #ff9800; font-size: 12px; word-break: break-all; }
                  </style>
                </head>
                <body>
                  <h1>📚 Installed Kiwix ZIM Library (${distinctFiles.size})</h1>
            """.trimIndent())

            if (distinctFiles.isEmpty()) {
                append("""
                    <div class="empty-state">
                      <p><strong>No installed .zim archives found in app storage.</strong></p>
                      <p>If you already have .zim files from the Kiwix app, go back to <strong>Kiwix Library &amp; Categories</strong> and tap <strong>Import .ZIM File</strong>, or place your .zim files in:</p>
                      <code>$kiwixTargetDir</code>
                    </div>
                """.trimIndent())
            } else {
                for (file in distinctFiles) {
                    val filename = file.name
                    val sizeMb = String.format(Locale.US, "%.1f MB", file.length() / (1024.0 * 1024.0))
                    val sizeGb = String.format(Locale.US, "%.2f GB", file.length() / (1024.0 * 1024.0 * 1024.0))
                    val sizeStr = if (file.length() >= 1024L * 1024L * 1024L) sizeGb else sizeMb

                    val header = readZimHeader(file)
                    if (!header.isValid) {
                        append("""
                            <div class="archive-card error">
                              <div class="archive-title" style="color: #ef5350;">⚠️ $filename (Invalid ZIM Archive)</div>
                              <div class="archive-meta">Size: $sizeStr • Path: ${file.absolutePath}<br>${header.error ?: "Corrupt header"}</div>
                            </div>
                        """.trimIndent())
                        continue
                    }

                    val displayTitle = getMetadataString(file, "Title")
                        ?: file.nameWithoutExtension.replace('_', ' ')

                    val articleCountStr = header.articleCount.toString()
                    val encodedFile = Uri.encode(filename)

                    val mainPath = (if (isNativeLoaded) {
                        try {
                            val arc = getOrOpenArchive(file.absolutePath, context)
                            if (arc != null && arc.hasMainEntry()) {
                                arc.mainEntry.path.trimStart('/')
                            } else null
                        } catch (_: Throwable) { null }
                    } else null) ?: getMetadataString(file, "mainPage")?.trimStart('/') ?: "__main__"

                    val linkUrl = "https://campfire.zim/$encodedFile/$mainPath"

                    append("""
                        <div class="archive-card">
                          <a class="archive-title" href="$linkUrl">$displayTitle</a>
                          <div class="archive-meta">File: $filename • Size: $sizeStr • Articles: $articleCountStr</div>
                        </div>
                    """.trimIndent())
                }
            }

            append("""
                </body>
                </html>
            """.trimIndent())
        }

        return ZimAssetResult(html.toByteArray(Charsets.UTF_8), "text/html")
    }

    private fun generateArchiveFallbackIndexHtml(file: File, archiveFilename: String): ZimAssetResult {
        val encodedFile = Uri.encode(archiveFilename)
        val linksHtml = StringBuilder()
        var count = 0

        // 1. Try native archive integer index iteration if available
        if (isNativeLoaded) {
            try {
                val arc = getOrOpenArchive(file.absolutePath)
                if (arc != null) {
                    val total = arc.allEntryCount
                    for (i in 0 until minOf(total, 2500)) {
                        if (count >= 100) break
                        try {
                            val entry = arc.getEntryByPath(i)
                            var cur = entry
                            var hops = 0
                            while (cur.isRedirect && hops < 3) {
                                cur = cur.redirectEntry
                                hops++
                            }
                            val p = cur.path.trimStart('/')
                            if (p.startsWith("-/") || p.startsWith("I/") || p.startsWith("M/") || p.startsWith("X/") ||
                                p.endsWith(".css") || p.endsWith(".js") || p.endsWith(".png") || p.endsWith(".jpg") ||
                                p.endsWith(".svg") || p.endsWith(".woff") || p.endsWith(".woff2") || p.endsWith(".ttf") || p.endsWith(".json")) {
                                continue
                            }
                            val t = try { cur.title } catch (_: Throwable) { "" }.ifBlank { p }
                            linksHtml.append("""<li><a href="https://campfire.zim/$encodedFile/$p">$t</a></li>""")
                            count++
                        } catch (_: Throwable) {}
                    }
                }
            } catch (t: Throwable) {
                android.util.Log.w("ZimArchiveManager", "Native fallback index generation failed: ${t.message}")
            }
        }

        // 2. Pure Kotlin fallback prefix scanner
        if (count == 0) {
            val header = readZimHeader(file)
            if (header.isValid) {
                try {
                    RandomAccessFile(file, "r").use { raf ->
                        val searchPrefixes = listOf(
                            'C' to "wiki/",
                            'C' to "A/",
                            'A' to "",
                            'C' to ""
                        )
                        for ((ns, prefix) in searchPrefixes) {
                            if (count >= 100) break
                            val lb = findLowerBound(raf, header, ns, prefix)
                            if (lb >= header.articleCount) continue
                            val maxScan = minOf(lb + 1000L, header.articleCount)
                            for (idx in lb until maxScan) {
                                if (count >= 100) break
                                val raw = readDirentAtIndex(raf, header, idx) ?: break
                                if (raw.namespace != ns) break
                                val entry = resolveRedirect(raf, header, raw)
                                val u = entry.url.trimStart('/')
                                if (u.startsWith("-/") || u.startsWith("I/") || u.startsWith("M/") || u.startsWith("X/") ||
                                    u.endsWith(".css") || u.endsWith(".js") || u.endsWith(".png") || u.endsWith(".jpg") ||
                                    u.endsWith(".svg") || u.endsWith(".woff") || u.endsWith(".woff2") || u.endsWith(".ttf") || u.endsWith(".json")) {
                                    continue
                                }
                                val p = if (entry.namespace == 'C') u else "${entry.namespace}/$u"
                                val t = entry.title.ifBlank { u }
                                linksHtml.append("""<li><a href="https://campfire.zim/$encodedFile/$p">$t</a></li>""")
                                count++
                            }
                        }
                    }
                } catch (t: Throwable) {
                    android.util.Log.e("ZimArchiveManager", "Fallback index enumeration error: ${t.message}")
                }
            }
        }

        val html = """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="UTF-8">
              <meta name="viewport" content="width=device-width, initial-scale=1.0">
              <title>$archiveFilename</title>
              <style>
                body { font-family: system-ui, sans-serif; padding: 20px; background: #121212; color: #e0e0e0; }
                a { color: #64b5f6; text-decoration: none; }
                li { margin-bottom: 10px; }
                .top-nav { margin-bottom: 20px; padding-bottom: 10px; border-bottom: 1px solid #333; }
              </style>
            </head>
            <body>
              <div class="top-nav"><a href="https://campfire.zim/main">← Back to Kiwix Library</a></div>
              <h2>$archiveFilename</h2>
              <ul>
                ${if (linksHtml.isNotEmpty()) linksHtml.toString() else "<li>No main page or index entries could be listed for this archive.</li>"}
              </ul>
            </body>
            </html>
        """.trimIndent()

        return ZimAssetResult(html.toByteArray(Charsets.UTF_8), "text/html")
    }

    fun getAssetByPath(context: Context, rawPath: String): ZimAssetResult? {
        val strippedRaw = rawPath.substringBefore("?").substringBefore("#").trimStart('/')
        val decodedPath = try {
            URLDecoder.decode(strippedRaw, "UTF-8")
        } catch (_: Throwable) {
            strippedRaw
        }

        // 1. ALWAYS handle root library index first (/ , /main , /index.html)
        if (
            decodedPath.isBlank() ||
            decodedPath.equals("main", ignoreCase = true) ||
            decodedPath.equals("index.html", ignoreCase = true)
        ) {
            return generateLibraryIndexHtml(context)
        }

        val files = findAllZimFiles(context)
        if (files.isEmpty()) return null

        // 2. Check if the first path segment matches an installed .zim filename
        val firstSegment = decodedPath.substringBefore('/')
        val matchedFile = files.firstOrNull { it.name.equals(firstSegment, ignoreCase = true) }

        val internalPath: String
        val searchFiles: List<File>

        if (matchedFile != null) {
            lastActiveZimPath = matchedFile.absolutePath
            internalPath = if (decodedPath.contains('/')) decodedPath.substringAfter('/') else ""
            searchFiles = listOf(matchedFile)
        } else {
            internalPath = decodedPath
            val active = lastActiveZimPath?.let { path -> files.firstOrNull { it.absolutePath == path } }
            searchFiles = if (active != null) {
                listOf(active) + files.filter { it.absolutePath != active.absolutePath }
            } else {
                files
            }
        }

        for (file in searchFiles) {
            try {
                val header = readZimHeader(file)
                if (!header.isValid) continue

                // 3. Handle archive main page request
                val isMainRequest = internalPath.isBlank() ||
                        internalPath.equals("__main__", ignoreCase = true) ||
                        internalPath.equals("main", ignoreCase = true) ||
                        internalPath.equals("index.html", ignoreCase = true)

                if (isMainRequest) {
                    // A. Native archive hasMainEntry / mainEntry
                    if (isNativeLoaded) {
                        val arc = getOrOpenArchive(file.absolutePath, context)
                        if (arc != null) {
                            try {
                                if (arc.hasMainEntry()) {
                                    var cur = arc.mainEntry
                                    var hops = 0
                                    while (cur.isRedirect && hops < 5) {
                                        cur = cur.redirectEntry
                                        hops++
                                    }
                                    val item = cur.getItem(false)
                                    val bytes = item.data.data
                                    if (bytes != null && bytes.isNotEmpty()) {
                                        val mime = try { item.mimetype } catch (_: Throwable) { null } ?: guessMimeType(cur.path)
                                        return ZimAssetResult(bytes, mime)
                                    }
                                }
                            } catch (t: Throwable) {
                                android.util.Log.w("ZimArchiveManager", "Native hasMainEntry() failed: ${t.message}")
                            }
                        }
                    }

                    // B. Metadata mainPage lookup
                    val metaMain = getMetadataString(file, "mainPage") ?: getMetadataString(file, "MainPage")
                    if (!metaMain.isNullOrBlank()) {
                        val dirent = findEntry(file, metaMain)
                        if (dirent != null) {
                            val bytes = readEntryData(file, dirent, context)
                            if (bytes != null && bytes.isNotEmpty()) {
                                val mimes = getMimeList(file, header)
                                val mime = mimes.getOrNull(dirent.mimeId) ?: guessMimeType(dirent.url)
                                return ZimAssetResult(bytes, mime)
                            }
                        }
                    }

                    // C. Kotlin main entry lookup
                    val mainDirent = findEntry(file, "")
                    if (mainDirent != null) {
                        val bytes = readEntryData(file, mainDirent, context)
                        if (bytes != null && bytes.isNotEmpty()) {
                            val mimes = getMimeList(file, header)
                            val mime = mimes.getOrNull(mainDirent.mimeId) ?: guessMimeType(mainDirent.url)
                            return ZimAssetResult(bytes, mime)
                        }
                    }

                    if (matchedFile != null) {
                        return generateArchiveFallbackIndexHtml(file, file.name)
                    }
                }

                // 4. Try candidate paths inside the archive
                val cleanInternal = internalPath.trimStart('/')
                val rawInternal = strippedRaw.let {
                    if (matchedFile != null && it.contains('/')) it.substringAfter('/') else it
                }.trimStart('/')

                val candidates = listOf(cleanInternal, rawInternal).filter { it.isNotBlank() }.distinct()
                for (cand in candidates) {
                    val dirent = findEntry(file, cand)
                    if (dirent != null) {
                        val bytes = readEntryData(file, dirent, context)
                        if (bytes != null && bytes.isNotEmpty()) {
                            val mimes = getMimeList(file, header)
                            val mime = mimes.getOrNull(dirent.mimeId) ?: guessMimeType(cand)
                            return ZimAssetResult(bytes, mime)
                        }
                    }
                }

                if (matchedFile != null && internalPath.equals("__main__", ignoreCase = true)) {
                    return generateArchiveFallbackIndexHtml(file, file.name)
                }
            } catch (t: Throwable) {
                android.util.Log.e("ZimArchiveManager", "Error resolving '$rawPath' in ${file.name}: ${t.message}", t)
                if (matchedFile != null && internalPath.equals("__main__", ignoreCase = true)) {
                    return generateArchiveFallbackIndexHtml(file, file.name)
                }
            }
        }
        return null
    }

    fun guessMimeType(path: String): String {
        val lower = path.lowercase().substringBefore("?")
        return when {
            lower.endsWith(".css") -> "text/css"
            lower.endsWith(".js") -> "application/javascript"
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
            lower.endsWith(".gif") -> "image/gif"
            lower.endsWith(".svg") -> "image/svg+xml"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".json") -> "application/json"
            lower.endsWith(".woff") || lower.endsWith(".woff2") || lower.endsWith(".ttf") -> "font/woff2"
            lower.endsWith(".html") || lower.endsWith(".htm") -> "text/html"
            else -> "text/html"
        }
    }

    suspend fun getFilesForCategories(
        context: Context,
        categories: List<String>,
        bookDao: KiwixBookDao
    ): List<File> = withContext(Dispatchers.IO) {
        val foundFiles = findAllZimFiles(context)
        if (foundFiles.isEmpty()) return@withContext emptyList()

        val savedMap = try {
            bookDao.getAllList().associate { it.bookName to it.category }
        } catch (_: Exception) {
            emptyMap()
        }

        foundFiles.filter { file ->
            val assignedCat = savedMap[file.name].orEmpty().trim()
            categories.isEmpty() ||
                    categories.any { it.equals("All", ignoreCase = true) } ||
                    (assignedCat.isNotBlank() && categories.any { it.equals(assignedCat, ignoreCase = true) }) ||
                    (assignedCat.isBlank() && categories.any { it.equals("General", ignoreCase = true) })
        }.ifEmpty {
            foundFiles
        }
    }

    suspend fun getArchivesForCategories(
        context: Context,
        categories: List<String>,
        bookDao: KiwixBookDao
    ): List<Archive> = withContext(Dispatchers.IO) {
        val filteredFiles = getFilesForCategories(context, categories, bookDao)
        filteredFiles.mapNotNull { getOrOpenArchive(it.absolutePath, context) }
    }

    fun closeAll() {
        for ((_, archive) in openedArchives) {
            try {
                archive.dispose()
            } catch (_: Exception) {}
        }
        openedArchives.clear()
        lastOpenedArchive = null
        mimeCache.clear()
    }
}
