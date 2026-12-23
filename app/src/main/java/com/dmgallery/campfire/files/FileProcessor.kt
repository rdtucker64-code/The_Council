package com.dmgallery.campfire.files

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Log
import android.util.Xml
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class AttachedFileInfo(
    val path: String,
    val originalName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val isImage: Boolean,
    val extractedText: String = "",
    val structuredOverview: String = "",
    val pageCount: Int = 0,
    val summary: String = ""
)

object FileProcessor {
    private const val TAG = "FileProcessor"
    private const val MAX_IMAGE_DIMENSION = 1024
    private const val MAX_PDF_PAGES = 10
    private const val MAX_TEXT_CHARS = 30_000

    private val TEXT_EXTENSIONS = setOf(
        "txt", "md", "markdown", "json", "csv", "tsv", "xml", "html", "htm",
        "yaml", "yml", "ini", "conf", "log", "properties", "gradle", "kts",
        "kt", "java", "py", "c", "cpp", "h", "hpp", "js", "ts", "sh", "bat",
        "ps1", "sql", "css", "scss", "r", "rs", "go", "swift", "php"
    )

    private val IMAGE_EXTENSIONS = setOf(
        "jpg", "jpeg", "png", "webp", "bmp", "gif", "heic"
    )

    private val AUDIO_EXTENSIONS = setOf(
        "mp3", "m4a", "wav", "ogg", "flac", "aac"
    )

    private val ARCHIVE_EXTENSIONS = setOf(
        "zip", "jar", "apk", "aar"
    )

    fun isImageFile(name: String, mime: String): Boolean {
        if (mime.startsWith("image/", ignoreCase = true)) return true
        val ext = name.substringAfterLast('.', "").lowercase()
        return IMAGE_EXTENSIONS.contains(ext)
    }

    fun isPdfFile(name: String, mime: String): Boolean {
        if (mime.contains("pdf", ignoreCase = true)) return true
        return name.endsWith(".pdf", ignoreCase = true)
    }

    fun isTextOrCodeFile(name: String, mime: String): Boolean {
        if (mime.startsWith("text/", ignoreCase = true) ||
            mime.contains("json", ignoreCase = true) ||
            mime.contains("xml", ignoreCase = true) ||
            mime.contains("csv", ignoreCase = true)) return true
        val ext = name.substringAfterLast('.', "").lowercase()
        return TEXT_EXTENSIONS.contains(ext)
    }

    fun isDocxFile(name: String): Boolean {
        return name.endsWith(".docx", ignoreCase = true)
    }

    fun isAudioFile(name: String, mime: String): Boolean {
        if (mime.startsWith("audio/", ignoreCase = true)) return true
        val ext = name.substringAfterLast('.', "").lowercase()
        return AUDIO_EXTENSIONS.contains(ext)
    }

    fun isArchiveFile(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ARCHIVE_EXTENSIONS.contains(ext)
    }

    /**
     * Ingests any attached URI from the file picker or camera, saves a local cached copy in
     * chat_attachments, and extracts readable text and metadata.
     */
    suspend fun processAttachment(context: Context, uri: Uri): AttachedFileInfo = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val contentResolver = appContext.contentResolver

        var originalName = "attachment_${System.currentTimeMillis()}"
        var sizeBytes = 0L

        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (cursor.moveToFirst()) {
                if (nameIndex >= 0) originalName = cursor.getString(nameIndex) ?: originalName
                if (sizeIndex >= 0) sizeBytes = cursor.getLong(sizeIndex)
            }
        }

        val mimeType = contentResolver.getType(uri) ?: "application/octet-stream"
        val attachDir = File(appContext.filesDir, "chat_attachments").apply { if (!exists()) mkdirs() }
        val ext = originalName.substringAfterLast('.', "").let { if (it.isNotBlank()) ".$it" else "" }
        val safeBaseName = originalName.substringBeforeLast('.').take(30).replace("[^a-zA-Z0-9_]".toRegex(), "_")
        val savedFile = File(attachDir, "att_${UUID.randomUUID().toString().take(8)}_${safeBaseName}$ext")

        contentResolver.openInputStream(uri)?.use { input ->
            savedFile.outputStream().use { output ->
                input.copyTo(output)
            }
        } ?: throw java.io.IOException("Could not open input stream for $uri")

        if (sizeBytes <= 0L) {
            sizeBytes = savedFile.length()
        }

        val isImg = isImageFile(originalName, mimeType)
        val isPdf = isPdfFile(originalName, mimeType)
        val isText = isTextOrCodeFile(originalName, mimeType)
        val isDocx = isDocxFile(originalName)

        when {
            isImg -> {
                // Resize image, preserve orientation, and optionally OCR
                val optimizedImageFile = optimizeImage(savedFile, attachDir)
                val ocrText = try {
                    val bmp = BitmapFactory.decodeFile(optimizedImageFile.absolutePath)
                    if (bmp != null) {
                        val text = runOcrOnBitmap(bmp)
                        bmp.recycle()
                        text
                    } else ""
                } catch (t: Throwable) {
                    Log.w(TAG, "OCR on image failed: ${t.message}")
                    ""
                }

                AttachedFileInfo(
                    path = optimizedImageFile.absolutePath,
                    originalName = originalName,
                    mimeType = "image/jpeg",
                    sizeBytes = optimizedImageFile.length(),
                    isImage = true,
                    extractedText = ocrText,
                    pageCount = 1,
                    summary = if (ocrText.isNotBlank()) "Image with ${ocrText.lines().size} lines of text" else "Image attachment"
                )
            }

            isPdf -> {
                val pdfExtraction = extractPdfTextWithOcr(savedFile, MAX_PDF_PAGES)
                val firstPagePreview = pdfExtraction.text.lines().take(15).joinToString("\n").take(600)
                val overview = "PDF File: $originalName (${pdfExtraction.pageCount} pages, ${sizeBytes / 1024} KB)\n" +
                        "Path: ${savedFile.absolutePath}\n" +
                        "--- Page 1 Preview ---\n$firstPagePreview\n" +
                        "... [Full PDF has ${pdfExtraction.pageCount} pages. Use readDocument(filePath, pageNumber) or searchDocumentText(filePath, query) to inspect specific pages without consuming context.]"

                AttachedFileInfo(
                    path = savedFile.absolutePath,
                    originalName = originalName,
                    mimeType = "application/pdf",
                    sizeBytes = sizeBytes,
                    isImage = false,
                    extractedText = pdfExtraction.text,
                    structuredOverview = overview,
                    pageCount = pdfExtraction.pageCount,
                    summary = "PDF Document (${pdfExtraction.pageCount} pages)"
                )
            }

            isText -> {
                val text = readTextFile(savedFile, MAX_TEXT_CHARS)
                AttachedFileInfo(
                    path = savedFile.absolutePath,
                    originalName = originalName,
                    mimeType = mimeType,
                    sizeBytes = sizeBytes,
                    isImage = false,
                    extractedText = text,
                    pageCount = 1,
                    summary = "Text Document (${text.lines().size} lines)"
                )
            }

            isDocx -> {
                val docxText = extractDocxText(savedFile, MAX_TEXT_CHARS)
                AttachedFileInfo(
                    path = savedFile.absolutePath,
                    originalName = originalName,
                    mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    sizeBytes = sizeBytes,
                    isImage = false,
                    extractedText = docxText,
                    pageCount = 1,
                    summary = "Word Document (${docxText.lines().size} lines)"
                )
            }

            else -> {
                // Non-text binary or other file: convert to text representation
                val converted = convertArbitraryFileToText(savedFile)
                AttachedFileInfo(
                    path = savedFile.absolutePath,
                    originalName = originalName,
                    mimeType = mimeType,
                    sizeBytes = sizeBytes,
                    isImage = false,
                    extractedText = converted,
                    pageCount = 1,
                    summary = "File converted to text summary (${sizeBytes / 1024} KB)"
                )
            }
        }
    }

    private fun optimizeImage(sourceFile: File, outputDir: File): File {
        var orientation = ExifInterface.ORIENTATION_UNDEFINED
        try {
            val exif = ExifInterface(sourceFile.absolutePath)
            orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED)
        } catch (_: Exception) {}

        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(sourceFile.absolutePath, options)

        var sampleSize = 1
        var w = options.outWidth
        var h = options.outHeight
        while (w > MAX_IMAGE_DIMENSION * 2 || h > MAX_IMAGE_DIMENSION * 2) {
            w /= 2
            h /= 2
            sampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val rawBitmap = BitmapFactory.decodeFile(sourceFile.absolutePath, decodeOptions) ?: return sourceFile

        val longestEdge = maxOf(rawBitmap.width, rawBitmap.height)
        val scale = if (longestEdge > MAX_IMAGE_DIMENSION) MAX_IMAGE_DIMENSION.toFloat() / longestEdge else 1.0f

        val matrix = Matrix()
        if (scale < 1.0f) matrix.postScale(scale, scale)

        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        }

        val finalBitmap = if (!matrix.isIdentity) {
            val transformed = Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
            if (transformed != rawBitmap) rawBitmap.recycle()
            transformed
        } else rawBitmap

        val optFile = File(outputDir, "img_${UUID.randomUUID().toString().take(8)}.jpg")
        optFile.outputStream().use { fos ->
            finalBitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos)
        }
        finalBitmap.recycle()
        return optFile
    }

    data class PdfResult(val text: String, val pageCount: Int)

    /**
     * Extracts text from a PDF file using PdfRenderer + Google ML Kit OCR.
     * Works on both scanned documents and digital PDFs.
     */
    suspend fun extractPdfTextWithOcr(file: File, maxPages: Int = MAX_PDF_PAGES): PdfResult = withContext(Dispatchers.IO) {
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = PdfRenderer(pfd)
        val totalPages = renderer.pageCount
        val pagesToProcess = minOf(totalPages, maxPages)
        val sb = StringBuilder()

        try {
            for (i in 0 until pagesToProcess) {
                val page = renderer.openPage(i)
                val width = page.width * 2
                val height = page.height * 2
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(bitmap)
                canvas.drawColor(android.graphics.Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                page.close()

                val pageText = try {
                    runOcrOnBitmap(bitmap)
                } catch (t: Throwable) {
                    Log.w(TAG, "OCR failed on PDF page ${i + 1}: ${t.message}")
                    ""
                } finally {
                    bitmap.recycle()
                }

                sb.append("--- Page ${i + 1} of $totalPages ---\n")
                if (pageText.isNotBlank()) {
                    sb.append(pageText.trim()).append("\n\n")
                } else {
                    sb.append("[No text detected on page ${i + 1}]\n\n")
                }
            }

            if (totalPages > maxPages) {
                sb.append("... [Showing first $maxPages of $totalPages pages. Use readDocument to query further pages.]\n")
            }
        } finally {
            renderer.close()
            pfd.close()
        }

        PdfResult(text = sb.toString().trim(), pageCount = totalPages)
    }

    /**
     * Extracts text from a specific 1-based page number of a PDF file.
     */
    suspend fun extractSinglePdfPage(file: File, pageNumber: Int): String = withContext(Dispatchers.IO) {
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = PdfRenderer(pfd)
        try {
            val totalPages = renderer.pageCount
            val pageIndex = pageNumber - 1
            if (pageIndex !in 0 until totalPages) {
                return@withContext "Error: Invalid page $pageNumber. Document has $totalPages pages (1-$totalPages)."
            }

            val page = renderer.openPage(pageIndex)
            val width = page.width * 2
            val height = page.height * 2
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            canvas.drawColor(android.graphics.Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            page.close()

            val text = runOcrOnBitmap(bitmap)
            bitmap.recycle()
            "--- Page $pageNumber of $totalPages ---\n$text"
        } finally {
            renderer.close()
            pfd.close()
        }
    }

    /**
     * Runs ML Kit Text Recognition on a bitmap.
     */
    suspend fun runOcrOnBitmap(bitmap: Bitmap): String = suspendCancellableCoroutine { cont ->
        val image = InputImage.fromBitmap(bitmap, 0)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        recognizer.process(image)
            .addOnSuccessListener { visionText ->
                cont.resume(visionText.text)
            }
            .addOnFailureListener { e ->
                cont.resumeWithException(e)
            }
    }

    /**
     * Reads a plain text or code file up to maxChars.
     */
    fun readTextFile(file: File, maxChars: Int = MAX_TEXT_CHARS): String {
        return try {
            val reader = BufferedReader(InputStreamReader(file.inputStream(), Charsets.UTF_8))
            val sb = StringBuilder()
            val buf = CharArray(4096)
            var read: Int
            while (reader.read(buf).also { read = it } != -1) {
                sb.append(buf, 0, read)
                if (sb.length >= maxChars) {
                    sb.setLength(maxChars)
                    sb.append("\n... [Truncated at $maxChars characters]")
                    break
                }
            }
            reader.close()
            sb.toString()
        } catch (t: Throwable) {
            "Could not read text file: ${t.message}"
        }
    }

    /**
     * Extracts text paragraphs from word/document.xml inside a .docx archive.
     */
    fun extractDocxText(file: File, maxChars: Int = MAX_TEXT_CHARS): String {
        return try {
            val zis = ZipInputStream(file.inputStream())
            var entry = zis.nextEntry
            var docXmlStream: InputStream? = null

            while (entry != null) {
                if (entry.name == "word/document.xml") {
                    docXmlStream = zis
                    break
                }
                entry = zis.nextEntry
            }

            if (docXmlStream == null) {
                return "Could not locate word/document.xml inside DOCX archive."
            }

            val parser = Xml.newPullParser()
            parser.setInput(docXmlStream, "UTF-8")

            val sb = StringBuilder()
            var eventType = parser.eventType
            var inParagraph = false

            while (eventType != XmlPullParser.END_DOCUMENT && sb.length < maxChars) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        if (parser.name.equals("p", ignoreCase = true)) {
                            inParagraph = true
                        } else if (parser.name.equals("t", ignoreCase = true)) {
                            val text = parser.nextText()
                            if (text.isNotBlank()) sb.append(text)
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name.equals("p", ignoreCase = true)) {
                            sb.append("\n")
                            inParagraph = false
                        }
                    }
                }
                eventType = parser.next()
            }
            zis.close()

            val res = sb.toString().trim()
            if (res.isBlank()) "Empty Word document." else res
        } catch (t: Throwable) {
            "Could not parse DOCX: ${t.message}"
        }
    }

    /**
     * Converts an arbitrary non-text or binary file into a readable plaintext summary.
     */
    suspend fun convertArbitraryFileToText(file: File): String = withContext(Dispatchers.IO) {
        val name = file.name
        val length = file.length()

        when {
            isAudioFile(name, "") -> {
                val metadata = extractAudioMetadata(file)
                "Audio File: $name ($length bytes)\n$metadata"
            }

            isArchiveFile(name) -> {
                val contents = listZipContents(file)
                "Archive File: $name ($length bytes)\nArchive Contents:\n$contents"
            }

            else -> {
                // Extract printable strings from binary
                val strings = extractPrintableStrings(file, maxChars = 6000)
                "Binary File: $name ($length bytes)\nExtracted Strings:\n$strings"
            }
        }
    }

    private fun extractAudioMetadata(file: File): String {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: file.nameWithoutExtension
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: "Unknown Artist"
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE) ?: "Unknown bitrate"
            val sec = (durationMs / 1000) % 60
            val min = (durationMs / 1000) / 60
            "Title: $title\nArtist: $artist\nDuration: ${min}m ${sec}s\nBitrate: $bitrate"
        } catch (t: Throwable) {
            "Could not extract audio metadata: ${t.message}"
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }

    private fun listZipContents(file: File): String {
        return try {
            val zis = ZipInputStream(file.inputStream())
            val sb = StringBuilder()
            var entry = zis.nextEntry
            var count = 0
            while (entry != null && count < 50) {
                sb.append(" - ").append(entry.name)
                if (entry.size > 0) sb.append(" (${entry.size} bytes)")
                sb.append("\n")
                count++
                entry = zis.nextEntry
            }
            zis.close()
            if (count == 0) "Empty archive." else sb.toString().trimEnd()
        } catch (t: Throwable) {
            "Could not read archive: ${t.message}"
        }
    }

    private fun extractPrintableStrings(file: File, minLength: Int = 4, maxChars: Int = 6000): String {
        return try {
            val bytes = file.inputStream().use { it.readBytes() }
            val sb = StringBuilder()
            val currentWord = StringBuilder()

            for (b in bytes) {
                val c = b.toInt().toChar()
                if (c in ' '..'~' || c == '\n' || c == '\t') {
                    currentWord.append(c)
                } else {
                    if (currentWord.length >= minLength) {
                        sb.append(currentWord).append("\n")
                        if (sb.length >= maxChars) break
                    }
                    currentWord.setLength(0)
                }
            }
            if (currentWord.length >= minLength && sb.length < maxChars) {
                sb.append(currentWord)
            }

            val result = sb.toString().trim()
            if (result.isBlank()) "[No printable string sequences found in binary data]" else result
        } catch (t: Throwable) {
            "Could not extract strings: ${t.message}"
        }
    }
}
