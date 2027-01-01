package com.dmgallery.campfire.kokoro

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile

/**
 * Pure JVM parser for kokoro-onnx's `voices-v1.0.bin` file.
 *
 * Despite the `.bin` extension, `voices-v1.0.bin` is a standard NumPy `.npz` archive
 * (ZIP) containing one `<voice_id>.npy` float32 array per voice with shape (510, 1, 256).
 */
object KokoroVoicesParser {

    data class NpyFloatArray(
        val shape: IntArray,
        val data: FloatArray
    ) {
        fun styleVectorForTokenCount(tokenCount: Int, styleDim: Int = KokoroCatalog.STYLE_DIM): FloatArray {
            require(shape.isNotEmpty()) { "Voice array has empty shape" }
            val actualDim = shape.last()
            require(actualDim == styleDim) {
                "Expected style dim $styleDim, got $actualDim"
            }
            val rowCount = data.size / actualDim
            require(rowCount > 0) { "Voice array has zero rows" }
            // Clamp token count into [0, rowCount - 1]
            val idx = tokenCount.coerceIn(0, rowCount - 1)
            val start = idx * actualDim
            return data.copyOfRange(start, start + actualDim)
        }
    }

    private val NPY_MAGIC = byteArrayOf(0x93.toByte(), 'N'.code.toByte(), 'U'.code.toByte(), 'M'.code.toByte(), 'P'.code.toByte(), 'Y'.code.toByte())
    private val DESCR_RX = Regex("'descr'\\s*:\\s*'([^']+)'")
    private val SHAPE_RX = Regex("'shape'\\s*:\\s*\\(([^)]*)\\)")
    private val FORTRAN_RX = Regex("'fortran_order'\\s*:\\s*(True|False)")

    fun listVoiceNames(voicesFile: File): List<String> {
        ZipFile(voicesFile).use { zip ->
            val names = ArrayList<String>()
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (!entry.isDirectory && entry.name.endsWith(".npy")) {
                    names.add(entry.name.removeSuffix(".npy"))
                }
            }
            names.sort()
            return names
        }
    }

    fun loadVoiceArray(voicesFile: File, voiceId: String): NpyFloatArray {
        val entryName = "$voiceId.npy"
        ZipFile(voicesFile).use { zip ->
            val entry = zip.getEntry(entryName)
                ?: throw IllegalArgumentException("Voice '$voiceId' not found in ${voicesFile.name}")
            val bytes = zip.getInputStream(entry).use { it.readBytes() }
            return parseNpyFloat32(bytes)
        }
    }

    fun loadVoiceStyle(
        voicesFile: File,
        voiceId: String,
        tokenCount: Int
    ): FloatArray {
        return loadVoiceArray(voicesFile, voiceId).styleVectorForTokenCount(tokenCount)
    }

    /**
     * Parses a NumPy `.npy` v1.0/v2.0/v3.0 byte array containing C-order float32 values.
     */
    fun parseNpyFloat32(bytes: ByteArray): NpyFloatArray {
        require(bytes.size >= 10) { "NPY buffer too short (${bytes.size} bytes)" }
        for (i in NPY_MAGIC.indices) {
            require(bytes[i] == NPY_MAGIC[i]) { "Invalid NPY magic header" }
        }
        val major = bytes[6].toInt() and 0xFF
        val headerLen: Int
        val headerOffset: Int
        when (major) {
            1 -> {
                headerLen = (bytes[8].toInt() and 0xFF) or ((bytes[9].toInt() and 0xFF) shl 8)
                headerOffset = 10
            }
            2, 3 -> {
                require(bytes.size >= 12) { "NPY v$major header truncated" }
                headerLen = ByteBuffer.wrap(bytes, 8, 4).order(ByteOrder.LITTLE_ENDIAN).int
                headerOffset = 12
            }
            else -> throw IllegalArgumentException("Unsupported NPY version: $major")
        }

        val dataOffset = headerOffset + headerLen
        require(dataOffset <= bytes.size) { "NPY header extends past EOF" }

        val charset = if (major >= 3) Charsets.UTF_8 else Charsets.US_ASCII
        val header = String(bytes, headerOffset, headerLen, charset)

        val descr = DESCR_RX.find(header)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("Missing 'descr' in NPY header: $header")
        val byteOrder = when (descr) {
            "<f4", "=f4", "f4" -> ByteOrder.LITTLE_ENDIAN
            ">f4" -> ByteOrder.BIG_ENDIAN
            else -> throw IllegalArgumentException("Unsupported NPY dtype '$descr' (expected float32)")
        }

        val fortran = FORTRAN_RX.find(header)?.groupValues?.get(1) == "True"
        require(!fortran) { "Fortran-order NPY arrays are not supported" }

        val shapeStr = SHAPE_RX.find(header)?.groupValues?.get(1)
            ?: throw IllegalArgumentException("Missing 'shape' in NPY header: $header")
        val shape = shapeStr.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { it.toInt() }
            .toIntArray()
        require(shape.isNotEmpty()) { "NPY array shape is empty" }

        var elementCount = 1L
        for (dim in shape) {
            require(dim >= 0) { "Negative dimension in NPY shape" }
            elementCount *= dim.toLong()
        }
        val expectedBytes = elementCount * 4L
        val availableBytes = (bytes.size - dataOffset).toLong()
        require(availableBytes >= expectedBytes) {
            "NPY payload truncated: expected $expectedBytes bytes, found $availableBytes"
        }

        val floatCount = elementCount.toInt()
        val data = FloatArray(floatCount)
        ByteBuffer.wrap(bytes, dataOffset, expectedBytes.toInt())
            .order(byteOrder)
            .asFloatBuffer()
            .get(data)

        return NpyFloatArray(shape, data)
    }
}
