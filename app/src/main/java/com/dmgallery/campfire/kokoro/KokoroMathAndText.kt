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
 */
object KokoroSentenceChunker {
    const val DEFAULT_MAX_CHARS = 220

    private val SENTENCE_SPLIT_RX = Regex("(?<=[.!?\\n])\\s+")
    private val CLAUSE_SPLIT_RX = Regex("(?<=[,;:\\u2014])\\s+")

    fun chunk(text: String, maxChars: Int = DEFAULT_MAX_CHARS): List<String> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()
        val limit = maxChars.coerceAtLeast(20)

        val sentences = trimmed.split(SENTENCE_SPLIT_RX)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val out = ArrayList<String>()
        for (sentence in sentences) {
            if (sentence.length <= limit) {
                out.add(sentence)
            } else {
                splitOverlongSentence(sentence, limit, out)
            }
        }
        return out
    }

    private fun splitOverlongSentence(sentence: String, limit: Int, out: MutableList<String>) {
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
