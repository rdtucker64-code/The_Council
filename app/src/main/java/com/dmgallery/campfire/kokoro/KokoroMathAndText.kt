package com.dmgallery.campfire.kokoro

import kotlin.math.sqrt

/**
 * Pure math, recipe serialization, and sentence-chunking helpers for the Kokoro spike.
 * Kept Android-free so every behavior is unit-testable on the JVM.
 */
object KokoroMath {

    fun clampBlendPercent(value: Float): Float {
        if (value.isNaN()) return 0f
        return value.coerceIn(0f, 100f)
    }

    fun clampSpeed(value: Float): Float {
        if (value.isNaN()) return KokoroCatalog.DEFAULT_SPEED
        return value.coerceIn(KokoroCatalog.MIN_SPEED, KokoroCatalog.MAX_SPEED)
    }

    fun l2Norm(vec: FloatArray): Double {
        var sum = 0.0
        for (v in vec) {
            sum += v.toDouble() * v.toDouble()
        }
        return sqrt(sum)
    }

    /**
     * Blends two voice style embeddings by weighted average and renormalizes so the
     * output magnitude matches the interpolated magnitude of the inputs.
     *
     * Unnormalized linear blending shrinks L2 norm when vectors are not collinear,
     * which noticeably degrades Kokoro prosody and vocal timbre.
     */
    fun blendStyleVectors(
        vecA: FloatArray,
        vecB: FloatArray,
        blendPercent: Float
    ): FloatArray {
        require(vecA.size == vecB.size) {
            "Style vectors must have equal length (got ${vecA.size} and ${vecB.size})"
        }
        val clamped = clampBlendPercent(blendPercent)
        if (clamped == 0f) return vecA.copyOf()
        if (clamped == 100f) return vecB.copyOf()

        val alpha = clamped / 100.0
        val oneMinus = 1.0 - alpha

        val out = FloatArray(vecA.size)
        var rawNormSq = 0.0
        for (i in vecA.indices) {
            val blended = oneMinus * vecA[i].toDouble() + alpha * vecB[i].toDouble()
            out[i] = blended.toFloat()
            rawNormSq += blended * blended
        }

        val rawNorm = sqrt(rawNormSq)
        val targetNorm = oneMinus * l2Norm(vecA) + alpha * l2Norm(vecB)
        if (rawNorm > 1e-12 && targetNorm > 1e-12) {
            val scale = targetNorm / rawNorm
            for (i in out.indices) {
                out[i] = (out[i].toDouble() * scale).toFloat()
            }
        }
        return out
    }

    /**
     * Weighted blend of 1..N voice style vectors with L2 renormalization matching
     * the weighted average of input vector norms.
     */
    fun blendWeightedStyleVectors(
        vectors: List<FloatArray>,
        weights: List<Float>
    ): FloatArray {
        require(vectors.isNotEmpty() && vectors.size == weights.size) {
            "vectors and weights must be non-empty and equal length"
        }
        if (vectors.size == 1) return vectors[0].copyOf()
        val dim = vectors[0].size
        require(vectors.all { it.size == dim }) { "All style vectors must have equal length" }

        val totalW = weights.sumOf { it.toDouble().coerceAtLeast(0.0) }
        if (totalW <= 1e-12) return vectors[0].copyOf()

        val out = FloatArray(dim)
        var targetNorm = 0.0
        for (vIdx in vectors.indices) {
            val w = weights[vIdx].toDouble().coerceAtLeast(0.0) / totalW
            if (w <= 0.0) continue
            val vec = vectors[vIdx]
            targetNorm += w * l2Norm(vec)
            for (i in 0 until dim) {
                out[i] = (out[i].toDouble() + w * vec[i].toDouble()).toFloat()
            }
        }

        val rawNorm = l2Norm(out)
        if (rawNorm > 1e-12 && targetNorm > 1e-12) {
            val scale = targetNorm / rawNorm
            for (i in out.indices) {
                out[i] = (out[i].toDouble() * scale).toFloat()
            }
        }
        return out
    }
}

/**
 * Saved audition recipe (persisted across restarts in SharedPreferences).
 */
data class KokoroRecipe(
    val voiceA: String = KokoroCatalog.DEFAULT_VOICE_A,
    val voiceB: String = KokoroCatalog.DEFAULT_VOICE_B,
    val blendPercent: Float = KokoroCatalog.DEFAULT_BLEND_PERCENT,
    val speed: Float = KokoroCatalog.DEFAULT_SPEED
) {
    fun normalized(): KokoroRecipe {
        val validA = if (voiceA in KokoroCatalog.ENGLISH_VOICE_IDS) voiceA else KokoroCatalog.DEFAULT_VOICE_A
        val validB = if (voiceB in KokoroCatalog.ENGLISH_VOICE_IDS) voiceB else KokoroCatalog.DEFAULT_VOICE_B
        return KokoroRecipe(
            voiceA = validA,
            voiceB = validB,
            blendPercent = KokoroMath.clampBlendPercent(blendPercent),
            speed = KokoroMath.clampSpeed(speed)
        )
    }

    fun serialize(): String {
        val n = normalized()
        return "${n.voiceA}|${n.voiceB}|${n.blendPercent}|${n.speed}"
    }

    companion object {
        fun deserialize(raw: String?): KokoroRecipe {
            if (raw.isNullOrBlank()) return KokoroRecipe()
            val parts = raw.split('|')
            if (parts.size != 4) return KokoroRecipe()
            val voiceA = parts[0]
            val voiceB = parts[1]
            val blend = parts[2].toFloatOrNull() ?: KokoroCatalog.DEFAULT_BLEND_PERCENT
            val speed = parts[3].toFloatOrNull() ?: KokoroCatalog.DEFAULT_SPEED
            return KokoroRecipe(voiceA, voiceB, blend, speed).normalized()
        }
    }
}

/**
 * Splits long text into sentence-sized chunks so each chunk stays safely inside
 * Kokoro's 510-phoneme-token window while preserving natural sentence cadence.
 *
 * Does NOT split inside abbreviations (Dr., Mr., vs., etc., e.g., i.e.) or
 * decimals/code references/times (R602.7, 2.4, 7:30).
 */
object KokoroSentenceChunker {
    const val DEFAULT_MAX_CHARS = 220

    data class KokoroChunk(
        val text: String,
        val pauseKind: KokoroSilenceTrimmer.PauseKind
    )

    private val ABBREVIATIONS = setOf(
        "mr", "mrs", "ms", "dr", "prof", "sr", "jr", "st", "ave", "blvd",
        "vs", "etc", "fig", "no", "sec", "ch", "pt", "approx", "min", "max",
        "e.g", "i.e", "a.m", "p.m", "u.s", "u.k"
    )

    private val CLAUSE_SPLIT_RX = Regex("(?<=[,;:\\u2014])\\s+")

    fun chunk(text: String, maxChars: Int = DEFAULT_MAX_CHARS): List<String> {
        return chunkWithPauses(text, maxChars).map { it.text }
    }

    fun chunkWithPauses(
        text: String,
        maxChars: Int = DEFAULT_MAX_CHARS
    ): List<KokoroChunk> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()
        val limit = maxChars.coerceAtLeast(20)

        val sentences = splitSentencesSafely(trimmed)
        val out = ArrayList<KokoroChunk>()
        for (sentence in sentences) {
            if (sentence.length <= limit) {
                out.add(KokoroChunk(sentence, trailingPauseKind(sentence)))
            } else {
                val pieces = ArrayList<String>()
                splitOverlongSentence(sentence, limit, pieces)
                pieces.forEach { piece ->
                    out.add(KokoroChunk(piece, trailingPauseKind(piece)))
                }
            }
        }
        return out
    }

    private fun trailingPauseKind(piece: String): KokoroSilenceTrimmer.PauseKind {
        val last = piece.trimEnd().lastOrNull() ?: return KokoroSilenceTrimmer.PauseKind.SENTENCE
        return when (last) {
            ',' -> KokoroSilenceTrimmer.PauseKind.COMMA
            ';', ':', '\u2014' -> KokoroSilenceTrimmer.PauseKind.CLAUSE
            else -> KokoroSilenceTrimmer.PauseKind.SENTENCE
        }
    }

    private fun splitSentencesSafely(text: String): List<String> {
        val out = ArrayList<String>()
        val start = intArrayOf(0)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\n') {
                val part = text.substring(start[0], i).trim()
                if (part.isNotEmpty()) out.add(part)
                start[0] = i + 1
                i++
                continue
            }
            if (c == '.' || c == '!' || c == '?') {
                val nextIsSpaceOrEnd = (i + 1 >= text.length) || text[i + 1].isWhitespace()
                if (!nextIsSpaceOrEnd) {
                    // Decimal (2.4, R602.7), URL, filename, e.g., etc.
                    i++
                    continue
                }
                if (c == '.' && isAbbreviationBefore(text, i)) {
                    i++
                    continue
                }
                // Consume consecutive punctuation (e.g., "?!", "...")
                var end = i
                while (end + 1 < text.length && (text[end + 1] == '.' || text[end + 1] == '!' || text[end + 1] == '?')) {
                    end++
                }
                val part = text.substring(start[0], end + 1).trim()
                if (part.isNotEmpty()) out.add(part)
                var nextStart = end + 1
                while (nextStart < text.length && text[nextStart].isWhitespace() && text[nextStart] != '\n') {
                    nextStart++
                }
                start[0] = nextStart
                i = nextStart
                continue
            }
            i++
        }
        if (start[0] < text.length) {
            val tail = text.substring(start[0]).trim()
            if (tail.isNotEmpty()) out.add(tail)
        }
        return out
    }

    private fun isAbbreviationBefore(text: String, dotIndex: Int): Boolean {
        var j = dotIndex - 1
        while (j >= 0 && (text[j].isLetter() || text[j] == '.')) {
            j--
        }
        val token = text.substring(j + 1, dotIndex).lowercase()
        if (token in ABBREVIATIONS) return true
        // Single uppercase initial (e.g. "J. Smith")
        if (token.length == 1 && text[dotIndex - 1].isUpperCase()) return true
        return false
    }

    private fun splitOverlongSentence(sentence: String, limit: Int, out: MutableList<String>) {
        // Avoid splitting times like 7:30 on colon
        val clauses = sentence.split(CLAUSE_SPLIT_RX)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val current = StringBuilder()
        for (clause in clauses) {
            if (clause.length > limit) {
                if (current.isNotEmpty()) {
                    out.add(current.toString())
                    current.setLength(0)
                }
                splitByWords(clause, limit, out)
            } else if (current.isEmpty()) {
                current.append(clause)
            } else if (current.length + 1 + clause.length <= limit) {
                current.append(' ').append(clause)
            } else {
                out.add(current.toString())
                current.setLength(0)
                current.append(clause)
            }
        }
        if (current.isNotEmpty()) {
            out.add(current.toString())
        }
    }

    private fun splitByWords(text: String, limit: Int, out: MutableList<String>) {
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val current = StringBuilder()
        for (word in words) {
            if (current.isEmpty()) {
                current.append(word)
            } else if (current.length + 1 + word.length <= limit) {
                current.append(' ').append(word)
            } else {
                out.add(current.toString())
                current.setLength(0)
                current.append(word)
            }
        }
        if (current.isNotEmpty()) {
            out.add(current.toString())
        }
    }
}
