package com.dmgallery.campfire

import android.content.Context
import com.dmgallery.campfire.estimator.receipts.ReceiptOcr
import com.dmgallery.campfire.files.FileProcessor
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * High-accuracy OCR tools for extracting text and structured rows from photos, receipts,
 * documents, and images on the phone.
 */
class OcrTools(
    private val context: Context,
    private val turnGuard: TurnGuard? = null,
    private val onSources: (String) -> Unit = {}
) : ToolSet {

    @Tool(
        description = "Extract text from an image or photo on the device using Google ML Kit OCR."
    )
    fun extractTextFromImage(
        @ToolParam(description = "Absolute path of the image file to run OCR on") imagePath: String
    ): String = extractTextFromImage(imagePath, true)

    fun extractTextFromImage(
        imagePath: String,
        isReceiptOrTable: Boolean
    ): String {
        val file = File(imagePath.trim())
        if (!file.exists()) {
            return "Error: Image file does not exist at '$imagePath'."
        }

        return try {
            onSources("OCR scanned: ${file.name}")
            runBlocking {
                if (isReceiptOrTable) {
                    val result = ReceiptOcr(context).recognize(file.absolutePath)
                    if (result != null && result.rows.isNotEmpty()) {
                        "Structured Text Output (${result.rows.size} rows):\n" +
                                result.rows.joinToString("\n") { it.text }
                    } else if (result != null && result.rawText.isNotBlank()) {
                        "Raw OCR Output:\n" + result.rawText
                    } else {
                        "No text detected in image."
                    }
                } else {
                    val bmp = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
                    if (bmp != null) {
                        val text = FileProcessor.runOcrOnBitmap(bmp)
                        bmp.recycle()
                        if (text.isNotBlank()) "Image OCR Output:\n$text" else "No text detected in image."
                    } else {
                        "Could not decode image bitmap from '$imagePath'."
                    }
                }
            }
        } catch (t: Throwable) {
            "OCR extraction failed: ${t.message}"
        }
    }
}
