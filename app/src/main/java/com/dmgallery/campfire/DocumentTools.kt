package com.dmgallery.campfire

import android.content.Context
import com.dmgallery.campfire.files.FileProcessor
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Assistant toolset allowing the LLM to read documents (PDF, DOCX, TXT, code files),
 * inspect files on the phone, and convert non-text or binary files into readable text.
 */
class DocumentTools(
    private val context: Context,
    private val turnGuard: TurnGuard? = null,
    private val onSources: (String) -> Unit = {}
) : ToolSet {

    fun readDocument(filePath: String): String = readDocument(filePath, 0)

    @Tool(description = "Read the extracted text content of a PDF, text document, source code file, or document on the device. For PDFs, pass pageNumber > 0 to read a specific page, or 0 for the entire document.")
    fun readDocument(
        @ToolParam(description = "Absolute file path of the document to read") filePath: String,
        @ToolParam(description = "1-based page number for PDFs (pass 0 to read all pages)") pageNumber: Int
    ): String {
        val file = File(filePath.trim())
        if (!file.exists()) {
            return "Error: File does not exist at path '$filePath'."
        }

        return try {
            val name = file.name
            val mime = ""
            when {
                FileProcessor.isPdfFile(name, mime) -> {
                    onSources("Read PDF: $name${if (pageNumber > 0) " (p. $pageNumber)" else ""}")
                    runBlocking {
                        if (pageNumber > 0) {
                            FileProcessor.extractSinglePdfPage(file, pageNumber)
                        } else {
                            val res = FileProcessor.extractPdfTextWithOcr(file, maxPages = 10)
                            res.text
                        }
                    }
                }

                FileProcessor.isDocxFile(name) -> {
                    onSources("Read DOCX: $name")
                    FileProcessor.extractDocxText(file)
                }

                FileProcessor.isTextOrCodeFile(name, mime) -> {
                    onSources("Read text: $name")
                    FileProcessor.readTextFile(file)
                }

                else -> {
                    onSources("Converted file to text: $name")
                    runBlocking {
                        FileProcessor.convertArbitraryFileToText(file)
                    }
                }
            }
        } catch (t: Throwable) {
            "Could not read document: ${t.message}"
        }
    }

    @Tool(description = "Search within the text of a document or multi-page PDF for specific keywords, headings, or numbers.")
    fun searchDocumentText(
        @ToolParam(description = "Absolute file path of the document") filePath: String,
        @ToolParam(description = "Keywords or phrase to search for inside the document") query: String
    ): String {
        val file = File(filePath.trim())
        if (!file.exists()) return "Error: File does not exist at path '$filePath'."

        return try {
            val name = file.name
            val q = query.trim().lowercase()
            onSources("Searched inside $name for \"$query\"")

            if (FileProcessor.isPdfFile(name, "")) {
                runBlocking {
                    val fullDoc = FileProcessor.extractPdfTextWithOcr(file, maxPages = 20)
                    val pages = fullDoc.text.split("--- Page ")
                    val matchingPages = mutableListOf<String>()

                    for (p in pages) {
                        if (p.isBlank()) continue
                        if (p.lowercase().contains(q)) {
                            val pageNum = p.substringBefore(" ").trim()
                            val pageContent = p.lines().take(8).joinToString("\n")
                            matchingPages.add("Page $pageNum match:\n$pageContent")
                        }
                    }

                    if (matchingPages.isNotEmpty()) {
                        "Found matches in ${matchingPages.size} section(s):\n\n" + matchingPages.take(4).joinToString("\n\n---\n\n")
                    } else {
                        "No matches found for \"$query\" in document $name."
                    }
                }
            } else {
                val text = FileProcessor.readTextFile(file)
                val lines = text.lines()
                val matching = lines.filter { it.lowercase().contains(q) }
                if (matching.isNotEmpty()) {
                    "Found ${matching.size} matching lines:\n" + matching.take(10).joinToString("\n")
                } else {
                    "No matches found for \"$query\" in document $name."
                }
            }
        } catch (t: Throwable) {
            "Search error: ${t.message}"
        }
    }

    @Tool(description = "Inspect any file on the device to get its type, size, MIME type, structure, and a content preview.")
    fun inspectFile(
        @ToolParam(description = "Absolute file path to inspect") filePath: String
    ): String {
        val file = File(filePath.trim())
        if (!file.exists()) {
            return "File does not exist at '$filePath'."
        }

        return try {
            val name = file.name
            val size = file.length()
            val sizeStr = when {
                size >= 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB", size / (1024f * 1024f))
                size >= 1024 -> "${size / 1024} KB"
                else -> "$size bytes"
            }

            val typeDesc = when {
                FileProcessor.isPdfFile(name, "") -> "PDF Document"
                FileProcessor.isImageFile(name, "") -> "Image"
                FileProcessor.isDocxFile(name) -> "Word Document (DOCX)"
                FileProcessor.isTextOrCodeFile(name, "") -> "Text / Source Code"
                FileProcessor.isAudioFile(name, "") -> "Audio File"
                FileProcessor.isArchiveFile(name) -> "Archive File"
                else -> "Binary / Data File"
            }

            onSources("Inspected: $name ($typeDesc)")
            "File: $name\nType: $typeDesc\nSize: $sizeStr ($size bytes)\nPath: ${file.absolutePath}"
        } catch (t: Throwable) {
            "Could not inspect file: ${t.message}"
        }
    }

    @Tool(description = "Convert a non-text or binary file (image via OCR, scan, audio metadata, ZIP archive, or binary) into a readable plaintext representation.")
    fun convertFileToText(
        @ToolParam(description = "Absolute file path of the file to convert") filePath: String
    ): String {
        val file = File(filePath.trim())
        if (!file.exists()) {
            return "File does not exist at '$filePath'."
        }

        return try {
            onSources("Convert to text: ${file.name}")
            runBlocking {
                if (FileProcessor.isImageFile(file.name, "")) {
                    val bmp = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
                    if (bmp != null) {
                        val text = FileProcessor.runOcrOnBitmap(bmp)
                        bmp.recycle()
                        if (text.isNotBlank()) "Image OCR Output:\n$text" else "No text detected in image."
                    } else "Could not decode image."
                } else {
                    FileProcessor.convertArbitraryFileToText(file)
                }
            }
        } catch (t: Throwable) {
            "Could not convert file to text: ${t.message}"
        }
    }
}
