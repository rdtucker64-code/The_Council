package com.dmgallery.campfire.estimator.receipts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Canvas
import android.graphics.Matrix
import android.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OcrPoint(val x: Int, val y: Int)

data class OcrFragment(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val cornerPoints: List<OcrPoint>? = null
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val centerX: Double get() = (left + right) / 2.0
    val centerY: Double get() = (top + bottom) / 2.0
}

data class OcrRow(
    val text: String,
    val y: Int,
    val minX: Int,
    val maxX: Int
)

data class OcrResult(
    val rawText: String,
    val lines: List<String>,
    val blocks: List<List<String>>,
    val rows: List<OcrRow> = emptyList(),
    val enhanced: Boolean = false
)

fun medianOf(list: List<Double>): Double {
    if (list.isEmpty()) return 0.0
    val sorted = list.sorted()
    return if (sorted.size % 2 == 1) sorted[sorted.size / 2]
    else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
}

object GeometricRowReconstructor {

    val BACKGROUND_NOISE_REGEX = Regex("""^[EBFRIl1|!.\-_\s]{6,}$""", RegexOption.IGNORE_CASE)

    private data class RotatedFragment(
        val fragment: OcrFragment,
        val rotX: Double,
        val rotY: Double
    )

    fun estimatePageSkewDegrees(fragments: List<OcrFragment>): Double {
        val angles = mutableListOf<Double>()
        for (f in fragments) {
            val corners = f.cornerPoints
            if (corners != null && corners.size >= 2) {
                if (f.width > 3 * f.height && f.width >= 30) {
                    val p0 = corners[0]
                    val p1 = corners[1]
                    val dx = (p1.x - p0.x).toDouble()
                    val dy = (p1.y - p0.y).toDouble()
                    if (dx > 0) {
                        val angleDeg = Math.toDegrees(kotlin.math.atan2(dy, dx))
                        if (kotlin.math.abs(angleDeg) <= 30.0) {
                            angles.add(angleDeg)
                        }
                    }
                }
            }
        }
        if (angles.isEmpty()) return 0.0
        val median = medianOf(angles)
        return if (kotlin.math.abs(median) > 15.0) 0.0 else median
    }

    fun buildRows(fragments: List<OcrFragment>): List<OcrRow> {
        val validFragments = fragments.filter {
            it.text.trim().isNotEmpty() && !BACKGROUND_NOISE_REGEX.matches(it.text.trim())
        }
        if (validFragments.isEmpty()) return emptyList()

        val skewDeg = estimatePageSkewDegrees(validFragments)
        val skewRad = Math.toRadians(-skewDeg)
        val cosS = kotlin.math.cos(skewRad)
        val sinS = kotlin.math.sin(skewRad)

        val rotatedList = validFragments.map { f ->
            val cx = f.centerX
            val cy = f.centerY
            val rx = cx * cosS - cy * sinS
            val ry = cx * sinS + cy * cosS
            RotatedFragment(f, rx, ry)
        }

        val sortedByY = rotatedList.sortedBy { it.rotY }

        val heights = validFragments.map { it.height.toDouble() }.filter { it >= 6.0 }
        val medianHeight = if (heights.isNotEmpty()) medianOf(heights) else 14.0

        val rowThreshold = 0.5 * maxOf(10.0, medianHeight)

        val clusters = mutableListOf<MutableList<RotatedFragment>>()

        for (item in sortedByY) {
            var added = false
            for (cluster in clusters) {
                val clusterMeanY = cluster.map { it.rotY }.average()
                if (kotlin.math.abs(item.rotY - clusterMeanY) <= rowThreshold) {
                    cluster.add(item)
                    added = true
                    break
                }
            }
            if (!added) {
                clusters.add(mutableListOf(item))
            }
        }

        return clusters.map { cluster ->
            val sortedByX = cluster.sortedBy { it.rotX }
            val joinedText = sortedByX.map { it.fragment.text.trim() }.joinToString("  ")
            val avgY = cluster.map { it.fragment.centerY }.average().toInt()
            val minX = cluster.minOf { it.fragment.left }
            val maxX = cluster.maxOf { it.fragment.right }
            OcrRow(text = joinedText, y = avgY, minX = minX, maxX = maxX)
        }.sortedBy { it.y }
    }
}

class ReceiptOcr(private val context: Context) {

    private companion object {
        const val MAX_DIMENSION = 3200
        const val CONTRAST = 1.35f
        val MONEY_TOKEN_REGEX = Regex("""(?:-|\()?\$?\s?\d{1,5}[.,]\d{2}\)?""")
    }

    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private fun countMoneyTokens(res: OcrResult?): Int {
        if (res == null) return 0
        return res.lines.sumOf { line -> MONEY_TOKEN_REGEX.findAll(line).count() }
    }

    suspend fun recognize(imagePath: String): OcrResult? = withContext(Dispatchers.IO) {
        val file = File(imagePath)
        if (!file.exists() || file.length() == 0L) return@withContext null

        suspend fun runPasses(rotation: Float): OcrResult? {
            val enhanced = try { recogniseBitmap(file, enhance = true, extraRotation = rotation) } catch (_: Throwable) { null }
            val raw = try { recogniseBitmap(file, enhance = false, extraRotation = rotation) } catch (_: Throwable) { null }

            val enhancedCount = countMoneyTokens(enhanced)
            val rawCount = countMoneyTokens(raw)

            return when {
                enhanced != null && raw != null -> if (enhancedCount >= rawCount) enhanced else raw
                enhanced != null -> enhanced
                raw != null -> raw
                else -> null
            }
        }

        var bestResult = runPasses(0f)

        val fragments = bestResult?.rows?.map { row ->
            OcrFragment(text = row.text, left = row.minX, top = row.y, right = row.maxX, bottom = row.y + 20)
        } ?: emptyList()

        val medianW = medianOf(fragments.map { it.width.toDouble() })
        val medianH = medianOf(fragments.map { it.height.toDouble() })

        if (fragments.isNotEmpty() && (medianH > medianW || countMoneyTokens(bestResult) == 0)) {
            val res90 = runPasses(90f)
            if (countMoneyTokens(res90) > countMoneyTokens(bestResult)) {
                bestResult = res90
            } else {
                val res270 = runPasses(270f)
                if (countMoneyTokens(res270) > countMoneyTokens(bestResult)) {
                    bestResult = res270
                }
            }
        }

        bestResult
    }

    private suspend fun recogniseBitmap(
        file: File,
        enhance: Boolean,
        extraRotation: Float = 0f
    ): OcrResult? {
        val bitmap = loadScaled(file, enhance, extraRotation) ?: return null
        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val text = suspendCancellableCoroutine { cont ->
                recognizer.process(image)
                    .addOnSuccessListener { result -> cont.resume(result) }
                    .addOnFailureListener { e -> cont.resumeWithException(e) }
            }

            val blocks = text.textBlocks.map { block ->
                block.lines.map { it.text.trim() }.filter { it.isNotEmpty() }
            }.filter { it.isNotEmpty() }

            val fragments = extractFragments(text)
            val rows = GeometricRowReconstructor.buildRows(fragments)
            val skew = GeometricRowReconstructor.estimatePageSkewDegrees(fragments)

            val medianW = medianOf(fragments.map { it.width.toDouble() })
            val medianH = medianOf(fragments.map { it.height.toDouble() })

            val lines = if (rows.isNotEmpty()) rows.map { it.text } else blocks.flatten()

            writeDebugDump(
                file.absolutePath,
                fragments,
                rows,
                skew,
                extraRotation.toInt(),
                medianW,
                medianH
            )

            OcrResult(
                rawText = lines.joinToString("\n"),
                lines = lines,
                blocks = blocks,
                rows = rows,
                enhanced = enhance
            )
        } catch (t: Throwable) {
            android.util.Log.w("ReceiptOcr", "OCR failed (enhance=$enhance) for ${file.name}", t)
            null
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun extractFragments(text: com.google.mlkit.vision.text.Text): List<OcrFragment> {
        val fragments = mutableListOf<OcrFragment>()
        for (block in text.textBlocks) {
            for (line in block.lines) {
                val box = line.boundingBox ?: continue
                val corners = line.cornerPoints?.map { OcrPoint(it.x, it.y) }
                fragments.add(
                    OcrFragment(
                        text = line.text.trim(),
                        left = box.left,
                        top = box.top,
                        right = box.right,
                        bottom = box.bottom,
                        cornerPoints = corners
                    )
                )
            }
        }
        return fragments
    }

    private fun writeDebugDump(
        imagePath: String,
        fragments: List<OcrFragment>,
        rows: List<OcrRow>,
        skew: Double,
        rotationApplied: Int,
        medianWidth: Double,
        medianHeight: Double
    ) {
        runCatching {
            val dumpFile = File("$imagePath.ocr.json")
            val json = JSONObject().apply {
                put("imagePath", imagePath)
                put("skewDeg", skew)
                put("rotationApplied", rotationApplied)
                put("medianFragmentWidth", medianWidth)
                put("medianFragmentHeight", medianHeight)
                put("fragmentCount", fragments.size)
                put("rowCount", rows.size)
                put("fragments", JSONArray().apply {
                    fragments.forEach { f ->
                        put(JSONObject().apply {
                            put("text", f.text)
                            put("left", f.left)
                            put("top", f.top)
                            put("right", f.right)
                            put("bottom", f.bottom)
                            f.cornerPoints?.let { corners ->
                                put("cornerPoints", JSONArray().apply {
                                    corners.forEach { c ->
                                        put(JSONObject().apply {
                                            put("x", c.x)
                                            put("y", c.y)
                                        })
                                    }
                                })
                            }
                        })
                    }
                })
                put("rows", JSONArray().apply {
                    rows.forEach { r ->
                        put(JSONObject().apply {
                            put("text", r.text)
                            put("y", r.y)
                            put("minX", r.minX)
                            put("maxX", r.maxX)
                        })
                    }
                })
            }
            dumpFile.writeText(json.toString(2))
        }
    }

    /**
     * Decodes with inSampleSize so a huge photo never fully materialises,
     * reads EXIF orientation and applies rotation matrix, then applies contrast matrix.
     */
    private fun loadScaled(file: File, enhance: Boolean, extraRotationDegrees: Float = 0f): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while ((bounds.outWidth / sample) > MAX_DIMENSION || (bounds.outHeight / sample) > MAX_DIMENSION) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var raw = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null

        // Read EXIF orientation
        val exif = runCatching { ExifInterface(file.absolutePath) }.getOrNull()
        val orientation = exif?.getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        ) ?: ExifInterface.ORIENTATION_NORMAL

        val exifDegrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }

        val totalDegrees = (exifDegrees + extraRotationDegrees) % 360f
        if (totalDegrees != 0f) {
            val matrix = Matrix().apply { postRotate(totalDegrees) }
            val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            if (rotated != raw) {
                raw.recycle()
                raw = rotated
            }
        }

        if (!enhance) raw
        else {
            val matrix = ColorMatrix().apply {
                setSaturation(0f)                    // greyscale: removes colour casts
                postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            CONTRAST, 0f, 0f, 0f, -128f * (CONTRAST - 1f),
                            0f, CONTRAST, 0f, 0f, -128f * (CONTRAST - 1f),
                            0f, 0f, CONTRAST, 0f, -128f * (CONTRAST - 1f),
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            val out = Bitmap.createBitmap(raw.width, raw.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) }
            canvas.drawBitmap(raw, 0f, 0f, paint)
            raw.recycle()
            out
        }
    } catch (t: Throwable) {
        android.util.Log.w("ReceiptOcr", "Preprocess failed for ${file.name}", t)
        null
    }

    fun close() {
        runCatching { recognizer.close() }
    }
}