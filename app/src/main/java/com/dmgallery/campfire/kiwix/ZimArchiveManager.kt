package com.dmgallery.campfire

import android.content.Context
import android.net.Uri
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.kiwix.libzim.Archive
import java.io.File
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class ZimAssetResult(
    val bytes: ByteArray,
    val mimeType: String
)

object ZimArchiveManager {
    private val openedArchives = ConcurrentHashMap<String, Archive>()
    private val openErrors = ConcurrentHashMap<String, String>()
    @Volatile
    private var lastOpenedArchive: Archive? = null

    private var nativeInitError: String? = null

    init {
        try {
            try { System.loadLibrary("c++_shared") } catch (_: Throwable) {}
            try { System.loadLibrary("zim") } catch (_: Throwable) {}
            try { System.loadLibrary("zim_wrapper") } catch (_: Throwable) {}
            try { System.loadLibrary("kiwix") } catch (_: Throwable) {}
            try { System.loadLibrary("kiwix_wrapper") } catch (_: Throwable) {}
        } catch (t: Throwable) {
            nativeInitError = "${t.javaClass.name}:${t.message}"
            android.util.Log.e("ZimArchiveManager", "Failed to load native libzim: $nativeInitError", t)
        }
    }

    fun findAllZimFiles(context: Context): List<File> {
        val roots = mutableListOf<File>()
        context.getExternalFilesDir(null)?.let { roots.add(it) }
        roots.add(context.filesDir)
        try {
            context.externalMediaDirs?.filterNotNull()?.forEach { roots.add(it) }
        } catch (_: Throwable) {}

        val publicCandidates = listOfNotNull(
            try { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) } catch (_: Throwable) { null },
            try { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS) } catch (_: Throwable) { null },
            File("/storage/emulated/0/Download"),
            File("/storage/emulated/0/Kiwix"),
            File("/storage/emulated/0/Android/media/org.kiwix.kiwixmobile"),
            File("/storage/emulated/0/Android/data/org.kiwix.kiwixmobile/files")
        )
        roots.addAll(publicCandidates)

        val found = mutableListOf<File>()
        val visitedDirs = HashSet<String>()

        fun scanDir(dir: File, depth: Int) {
            if (depth > 6) return
            val dirPath = try { dir.canonicalPath } catch (_: Throwable) { dir.absolutePath }
            if (!visitedDirs.add(dirPath)) return
            val children = try { dir.listFiles() } catch (_: Throwable) { null } ?: return
            for (child in children) {
                try {
                    if (child.isDirectory) {
                        scanDir(child, depth + 1)
                    } else if (
                        child.isFile &&
                        child.name.endsWith(".zim", ignoreCase = true) &&
                        !child.name.endsWith(".meta4", ignoreCase = true) &&
                        !child.name.endsWith(".part", ignoreCase = true) &&
                        !child.name.contains(".tmp", ignoreCase = true) &&
                        child.length() > 1024L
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

        return found.distinctBy {
            try { it.canonicalPath } catch (_: Throwable) { it.absolutePath }
        }
    }

    fun getOrOpenArchive(path: String): Archive? {
        openedArchives[path]?.let { return it }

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
            val pfd = android.os.ParcelFileDescriptor.open(File(path), android.os.ParcelFileDescriptor.MODE_READ_ONLY)
            if (pfd != null && pfd.fileDescriptor.valid()) {
                val archive = Archive(pfd.fileDescriptor)
                openedArchives[path] = archive
                openErrors.remove(path)
                return archive
            }
        } catch (fallbackErr: Throwable) {
            android.util.Log.e("ZimArchiveManager", "Archive(FileDescriptor) also failed for $path: ${fallbackErr.message}")
        }

        val t = mainError ?: IllegalStateException("Could not open archive")
        val magicHex = try {
            File(path).inputStream().use { ins ->
                val buf = ByteArray(4)
                val read = ins.read(buf)
                buf.take(read.coerceAtLeast(0)).joinToString(" ") { "%02X".format(it) }
            }
        } catch (e: Throwable) {
            "unreadable (${e.message})"
        }
        val errDetail = "Exception: ${t.javaClass.name}:${t.message} | MagicBytes: [$magicHex] (Expected: [5A 49 4D 04]) | NativeInit:${nativeInitError ?: "OK"}"
        openErrors[path] = errDetail
        android.util.Log.e("ZimArchiveManager", "Could not open ZIM archive $path: $errDetail", t)
        return null
    }

    fun getAllArchives(context: Context): List<Archive> {
        return findAllZimFiles(context).mapNotNull { getOrOpenArchive(it.absolutePath) }
    }

    fun generateLibraryIndexHtml(context: Context): ZimAssetResult {
        val distinctFiles = try {
            findAllZimFiles(context)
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

                    val archive = getOrOpenArchive(file.absolutePath)
                    if (archive == null) {
                        val openErrorStr = openErrors[file.absolutePath] ?: "Unknown error"
                        append("""
                            <div class="archive-card error">
                              <div class="archive-title" style="color: #ef5350;">⚠️ $filename (Unreadable ZIM)</div>
                              <div class="archive-meta">Size: $sizeStr • Path: ${file.absolutePath}<br>$openErrorStr</div>
                            </div>
                        """.trimIndent())
                        continue
                    }

                    val displayTitle = try {
                        val titleMeta = archive.getMetadata("Title")
                        if (!titleMeta.isNullOrBlank()) titleMeta else filename
                    } catch (_: Throwable) {
                        filename
                    }

                    val articleCountStr = try {
                        archive.articleCount.toString()
                    } catch (_: Throwable) {
                        "Unknown"
                    }

                    val encodedFile = Uri.encode(filename)
                    val linkUrl = "https://campfire.zim/$encodedFile/__main__"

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

    private fun generateArchiveFallbackIndexHtml(archive: Archive, archiveFilename: String): ZimAssetResult {
        val encodedFile = Uri.encode(archiveFilename)
        val linksHtml = StringBuilder()
        var count = 0

        try {
            val iter = try {
                archive.findByTitle("")
            } catch (_: Throwable) {
                archive.findByPath("")
            }
            while (iter.hasNext() && count < 100) {
                var entry = iter.next()
                var hops = 0
                while (entry.isRedirect && hops < 5) {
                    entry = entry.redirectEntry
                    hops++
                }
                val p = entry.path.trimStart('/')
                if (p.startsWith("-/") || p.startsWith("I/") || p.startsWith("M/")) continue
                val t = entry.title.ifBlank { p }
                linksHtml.append("""<li><a href="https://campfire.zim/$encodedFile/$p">$t</a></li>""")
                count++
            }
        } catch (t: Throwable) {
            android.util.Log.e("ZimArchiveManager", "Fallback index enumeration error: ${t.message}")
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

        val archives = getAllArchives(context)
        if (archives.isEmpty()) return null

        // 2. Check if the first path segment matches an installed .zim filename
        val firstSegment = decodedPath.substringBefore('/')
        val matchedArchive = archives.firstOrNull {
            File(it.filename).name.equals(firstSegment, ignoreCase = true)
        }

        val internalPath: String
        val searchList: List<Archive>

        if (matchedArchive != null) {
            lastOpenedArchive = matchedArchive
            internalPath = if (decodedPath.contains('/')) decodedPath.substringAfter('/') else ""
            searchList = listOf(matchedArchive)
        } else {
            internalPath = decodedPath
            val recent = lastOpenedArchive
            searchList = if (recent != null) {
                (listOf(recent) + archives).distinctBy { it.filename }
            } else {
                archives
            }
        }

        for (archive in searchList) {
            try {
                // 3. Handle archive main page request
                if (
                    internalPath.isBlank() ||
                    internalPath.equals("__main__", ignoreCase = true) ||
                    internalPath.equals("main", ignoreCase = true) ||
                    internalPath.equals("index.html", ignoreCase = true)
                ) {
                    if (archive.hasMainEntry()) {
                        var mainEntry = archive.mainEntry
                        var hops = 0
                        while (mainEntry.isRedirect && hops < 5) {
                            mainEntry = mainEntry.redirectEntry
                            hops++
                        }
                        val item = mainEntry.getItem(true)
                        val mime = item.mimetype.ifBlank { "text/html" }
                        return ZimAssetResult(item.data.data, mime)
                    } else if (matchedArchive != null) {
                        return generateArchiveFallbackIndexHtml(archive, File(archive.filename).name)
                    }
                }

                // 4. Try candidate paths inside the archive
                val cleanInternal = internalPath.trimStart('/')
                val rawInternal = strippedRaw.let {
                    if (matchedArchive != null && it.contains('/')) it.substringAfter('/') else it
                }.trimStart('/')

                val baseVariants = listOf(cleanInternal, rawInternal).filter { it.isNotBlank() }.distinct()
                val candidatePaths = mutableListOf<String>()
                for (v in baseVariants) {
                    candidatePaths.add(v)
                    candidatePaths.add("A/$v")
                    candidatePaths.add("C/$v")
                    candidatePaths.add("I/$v")
                    candidatePaths.add("-/$v")
                    candidatePaths.add("M/$v")
                }

                for (cand in candidatePaths.distinct()) {
                    if (archive.hasEntryByPath(cand)) {
                        var entry = archive.getEntryByPath(cand)
                        var hops = 0
                        while (entry.isRedirect && hops < 5) {
                            entry = entry.redirectEntry
                            hops++
                        }
                        val item = entry.getItem(true)
                        val mime = item.mimetype.ifBlank { guessMimeType(cand) }
                        return ZimAssetResult(item.data.data, mime)
                    }
                }

                if (matchedArchive != null && internalPath.equals("__main__", ignoreCase = true)) {
                    return generateArchiveFallbackIndexHtml(archive, File(archive.filename).name)
                }
            } catch (t: Throwable) {
                android.util.Log.e("ZimArchiveManager", "Error resolving '$rawPath' in ${archive.filename}:${t.message}", t)
                if (matchedArchive != null && internalPath.equals("__main__", ignoreCase = true)) {
                    return generateArchiveFallbackIndexHtml(archive, File(archive.filename).name)
                }
            }
        }
        return null
    }

    private fun guessMimeType(path: String): String {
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

    suspend fun getArchivesForCategories(
        context: Context,
        categories: List<String>,
        bookDao: KiwixBookDao
    ): List<Archive> = withContext(Dispatchers.IO) {
        val foundFiles = findAllZimFiles(context)
        if (foundFiles.isEmpty()) return@withContext emptyList()

        val savedMap = try {
            bookDao.getAllList().associate { it.bookName to it.category }
        } catch (_: Exception) {
            emptyMap()
        }

        val filteredFiles = foundFiles.filter { file ->
            val assignedCat = savedMap[file.name].orEmpty().trim()
            categories.isEmpty() ||
            categories.any { it.equals("All", ignoreCase = true) } ||
            (assignedCat.isNotBlank() && categories.any { it.equals(assignedCat, ignoreCase = true) }) ||
            (assignedCat.isBlank() && categories.any { it.equals("General", ignoreCase = true) })
        }.ifEmpty {
            foundFiles
        }

        filteredFiles.mapNotNull { getOrOpenArchive(it.absolutePath) }
    }

    fun closeAll() {
        for ((_, archive) in openedArchives) {
            try {
                archive.dispose()
            } catch (_: Exception) {}
        }
        openedArchives.clear()
        lastOpenedArchive = null
    }
}
