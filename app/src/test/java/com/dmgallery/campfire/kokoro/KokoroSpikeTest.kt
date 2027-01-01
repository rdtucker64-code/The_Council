package com.dmgallery.campfire.kokoro

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs

class KokoroSpikeTest {

    // ------------------------------------------------------------------ blend math

    @Test
    fun blend_zeroPercent_returnsPureA() {
        val a = floatArrayOf(1f, 2f, 3f, 4f)
        val b = floatArrayOf(5f, -1f, 2f, -3f)
        val out = KokoroMath.blendStyleVectors(a, b, 0f)
        assertArrayEquals(a, out, 1e-6f)
        // Mutating output must not mutate input
        out[0] = 999f
        assertEquals(1f, a[0], 1e-6f)
    }

    @Test
    fun blend_hundredPercent_returnsPureB() {
        val a = floatArrayOf(1f, 2f, 3f, 4f)
        val b = floatArrayOf(5f, -1f, 2f, -3f)
        val out = KokoroMath.blendStyleVectors(a, b, 100f)
        assertArrayEquals(b, out, 1e-6f)
    }

    @Test
    fun blend_fiftyFifty_preservesRenormalizedMagnitude() {
        // Orthogonal unit-scaled vectors: unnormalized 50/50 shrinks norm by sqrt(0.5) ~= 0.707
        val a = floatArrayOf(3f, 0f, 0f, 4f) // norm = 5.0
        val b = floatArrayOf(0f, 4f, -3f, 0f) // norm = 5.0
        val out = KokoroMath.blendStyleVectors(a, b, 50f)

        val norm = KokoroMath.l2Norm(out)
        assertEquals(5.0, norm, 1e-5)
        // Direction should match equal average of a and b
        assertTrue(abs(out[0] - out[3] * 0.75f) < 1e-4f)
        assertTrue(abs(out[1] + out[2] * (4f / 3f)) < 1e-4f)
    }

    @Test
    fun blend_clampsOutOfRangeAndNaN() {
        val a = floatArrayOf(2f, 0f)
        val b = floatArrayOf(0f, 2f)
        assertArrayEquals(a, KokoroMath.blendStyleVectors(a, b, -25f), 1e-6f)
        assertArrayEquals(b, KokoroMath.blendStyleVectors(a, b, 150f), 1e-6f)
        assertArrayEquals(a, KokoroMath.blendStyleVectors(a, b, Float.NaN), 1e-6f)
    }

    @Test
    fun clampSpeed_and_clampBlend_boundaries() {
        assertEquals(0f, KokoroMath.clampBlendPercent(-10f), 1e-6f)
        assertEquals(100f, KokoroMath.clampBlendPercent(120f), 1e-6f)
        assertEquals(0f, KokoroMath.clampBlendPercent(Float.NaN), 1e-6f)
        assertEquals(37.5f, KokoroMath.clampBlendPercent(37.5f), 1e-6f)

        assertEquals(KokoroCatalog.MIN_SPEED, KokoroMath.clampSpeed(0.5f), 1e-6f)
        assertEquals(KokoroCatalog.MAX_SPEED, KokoroMath.clampSpeed(2.0f), 1e-6f)
        assertEquals(KokoroCatalog.DEFAULT_SPEED, KokoroMath.clampSpeed(Float.NaN), 1e-6f)
        assertEquals(1.1f, KokoroMath.clampSpeed(1.1f), 1e-6f)
    }

    // ------------------------------------------------------------------ voices catalog & parser

    @Test
    fun catalog_has28EnglishVoices() {
        assertEquals(28, KokoroCatalog.ENGLISH_VOICES.size)
        assertEquals(28, KokoroCatalog.ENGLISH_VOICE_IDS.size)
        assertTrue("af_heart" in KokoroCatalog.ENGLISH_VOICE_IDS)
        assertTrue("am_michael" in KokoroCatalog.ENGLISH_VOICE_IDS)
        assertTrue("bm_george" in KokoroCatalog.ENGLISH_VOICE_IDS)
    }

    @Test
    fun voicesParser_parsesSyntheticNpzFixture() {
        val styleDim = KokoroCatalog.STYLE_DIM
        val rows = 3
        val dataA = FloatArray(rows * styleDim) { idx -> (idx / styleDim) + (idx % styleDim) * 0.001f }
        val dataB = FloatArray(rows * styleDim) { idx -> -((idx / styleDim) + 10f) }

        val tempFile = File.createTempFile("kokoro_voices_test", ".bin")
        try {
            ZipOutputStream(tempFile.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("af_heart.npy"))
                zos.write(buildNpyV1Float32(intArrayOf(rows, 1, styleDim), dataA))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("bm_george.npy"))
                zos.write(buildNpyV1Float32(intArrayOf(rows, 1, styleDim), dataB))
                zos.closeEntry()
            }

            val names = KokoroVoicesParser.listVoiceNames(tempFile)
            assertEquals(listOf("af_heart", "bm_george"), names)

            val row1 = KokoroVoicesParser.loadVoiceStyle(tempFile, "af_heart", tokenCount = 1)
            assertEquals(styleDim, row1.size)
            assertEquals(1.0f, row1[0], 1e-6f)
            assertEquals(1.005f, row1[5], 1e-5f)

            // Out-of-range tokenCount clamps safely to last row
            val clampedHigh = KokoroVoicesParser.loadVoiceStyle(tempFile, "bm_george", tokenCount = 999)
            assertEquals(-12.0f, clampedHigh[0], 1e-6f)

            val clampedLow = KokoroVoicesParser.loadVoiceStyle(tempFile, "bm_george", tokenCount = -5)
            assertEquals(-10.0f, clampedLow[0], 1e-6f)
        } finally {
            tempFile.delete()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun voicesParser_rejectsInvalidMagic() {
        KokoroVoicesParser.parseNpyFloat32(byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9))
    }

    private fun buildNpyV1Float32(shape: IntArray, data: FloatArray): ByteArray {
        val shapeStr = shape.joinToString(", ") + if (shape.size == 1) "," else ""
        val rawHeader = "{'descr': '<f4', 'fortran_order': False, 'shape': ($shapeStr), }"
        // Pad header + 10-byte preamble to multiple of 16 bytes ending with '\n'
        val padNeeded = (16 - ((10 + rawHeader.length + 1) % 16)) % 16
        val header = rawHeader + " ".repeat(padNeeded) + "\n"
        val headerBytes = header.toByteArray(Charsets.US_ASCII)

        val baos = ByteArrayOutputStream()
        baos.write(byteArrayOf(0x93.toByte(), 'N'.code.toByte(), 'U'.code.toByte(), 'M'.code.toByte(), 'P'.code.toByte(), 'Y'.code.toByte()))
        baos.write(1) // major
        baos.write(0) // minor
        baos.write(headerBytes.size and 0xFF)
        baos.write((headerBytes.size shr 8) and 0xFF)
        baos.write(headerBytes)

        val dataBuf = ByteBuffer.allocate(data.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (f in data) dataBuf.putFloat(f)
        baos.write(dataBuf.array())
        return baos.toByteArray()
    }

    // ------------------------------------------------------------------ recipe persistence

    @Test
    fun recipe_serializeDeserializeRoundTrip() {
        val original = KokoroRecipe(
            voiceA = "bf_emma",
            voiceB = "am_fenrir",
            blendPercent = 62.5f,
            speed = 1.15f
        )
        val restored = KokoroRecipe.deserialize(original.serialize())
        assertEquals(original, restored)
    }

    @Test
    fun recipe_deserializeClampsAndReplacesInvalidVoices() {
        val restored = KokoroRecipe.deserialize("not_a_voice|also_bad|180.0|0.2")
        assertEquals(KokoroCatalog.DEFAULT_VOICE_A, restored.voiceA)
        assertEquals(KokoroCatalog.DEFAULT_VOICE_B, restored.voiceB)
        assertEquals(100f, restored.blendPercent, 1e-6f)
        assertEquals(KokoroCatalog.MIN_SPEED, restored.speed, 1e-6f)

        val fallback = KokoroRecipe.deserialize("corrupt")
        assertEquals(KokoroRecipe(), fallback)
    }

    // ------------------------------------------------------------------ sentence chunking

    @Test
    fun chunker_splitsSentencesAndRespectsMaxChars() {
        val text = "First short sentence. Second sentence is here! Is this a question? Yes, it is."
        val chunks = KokoroSentenceChunker.chunk(text, maxChars = 60)
        assertEquals(4, chunks.size)
        assertEquals("First short sentence.", chunks[0])
        assertEquals("Second sentence is here!", chunks[1])
        assertEquals("Is this a question?", chunks[2])
        assertEquals("Yes, it is.", chunks[3])
    }

    @Test
    fun chunker_splitsOverlongSentenceAtClauseOrWordBoundary() {
        val longText = "Alpha beta gamma delta epsilon, zeta eta theta iota kappa lambda, mu nu xi omicron pi rho sigma tau."
        val chunks = KokoroSentenceChunker.chunk(longText, maxChars = 40)
        assertTrue(chunks.size >= 3)
        assertTrue(chunks.all { it.length <= 40 })
        // Blank input yields empty list
        assertTrue(KokoroSentenceChunker.chunk("   \n  ").isEmpty())
    }

    // ------------------------------------------------------------------ G2P pre-normalization & mapping

    @Test
    fun g2p_preNormalizeHandlesDimensionsCodeSectionsAndIdentifiers() {
        val input = "Framing 2x6 studs under section R602.7 with `calcHeaderSpan()` and my_var"
        val normalized = KokoroG2P.preNormalize(input)
        assertTrue("Expected '2 by 6' in: $normalized", normalized.contains("2 by 6"))
        assertTrue("Expected 'are six zero two point seven' in: $normalized", normalized.contains("are six zero two point seven"))
        assertTrue("Expected split camelCase in: $normalized", normalized.contains("calc Header Span"))
        assertTrue("Expected split snake_case in: $normalized", normalized.contains("my var"))
    }

    @Test
    fun g2p_ipaTokensToIdsWrapsWithBosEosAndRespectsMaxTokens() {
        val vocab = mapOf(
            "h" to 1, "ə" to 2, "l" to 3, "o" to 4, "ʊ" to 5, " " to 6, "." to 7
        )
        val res = KokoroG2P.ipaTokensToIds(listOf("həloʊ", " ", "."), vocab)
        assertArrayEquals(longArrayOf(0L, 1L, 2L, 3L, 4L, 5L, 6L, 7L, 0L), res.tokenIds)

        val capped = KokoroG2P.ipaTokensToIds(listOf("həloʊ"), vocab, maxTokens = 3)
        assertEquals(5, capped.tokenIds.size) // BOS + 3 tokens + EOS
        assertEquals(0L, capped.tokenIds.first())
        assertEquals(0L, capped.tokenIds.last())
    }
}
