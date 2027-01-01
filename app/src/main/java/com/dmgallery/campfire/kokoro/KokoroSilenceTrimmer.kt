package com.dmgallery.campfire.kokoro

import kotlin.math.abs

/**
 * Pure Kotlin silence-cap trimmer for Kokoro synthesized 24 kHz mono PCM float audio.
 *
 * Kokoro-82M emits generous leading/trailing silence at punctuation boundaries AND
 * synthesizing sentence chunks separately can stack trailing + leading silence.
 * This trimmer caps quiet stretches to configurable ceilings while preserving a
 * guard margin around every speech onset/offset so words are never clipped.
 */
object KokoroSilenceTrimmer {

    enum class PauseKind(val defaultCeilingMs: Int) {
        SENTENCE(350), // . ! ? \n
        CLAUSE(250),   // : ; —
        COMMA(150)     // ,
    }

    const val MIN_PAUSE_SCALE = 0.5f
    const val MAX_PAUSE_SCALE = 1.5f
    const val DEFAULT_PAUSE_SCALE = 1.0f
    const val DEFAULT_THRESHOLD = 0.008f // ~ -42 dBFS
    const val DEFAULT_GUARD_MS = 25

    fun clampPauseScale(value: Float): Float {
        if (value.isNaN()) return DEFAULT_PAUSE_SCALE
        return value.coerceIn(MIN_PAUSE_SCALE, MAX_PAUSE_SCALE)
    }

    fun ceilingSamples(kind: PauseKind, pauseScale: Float, sampleRate: Int): Int {
        val ms = kind.defaultCeilingMs * clampPauseScale(pauseScale)
        return ((ms * sampleRate) / 1000f).toInt().coerceAtLeast(1)
    }

    /**
     * Trims leading silence, trailing silence, and excessive internal quiet stretches
     * without modifying any sample classified as speech.
     */
    fun trim(
        samples: FloatArray,
        sampleRate: Int = KokoroCatalog.SAMPLE_RATE,
        trailingPauseKind: PauseKind = PauseKind.SENTENCE,
        pauseScale: Float = DEFAULT_PAUSE_SCALE,
        threshold: Float = DEFAULT_THRESHOLD,
        guardMs: Int = DEFAULT_GUARD_MS
    ): FloatArray {
        if (samples.isEmpty()) return samples

        val guardSamples = ((guardMs * sampleRate) / 1000).coerceAtLeast(0)
        val trailingCeiling = ceilingSamples(trailingPauseKind, pauseScale, sampleRate)
            .coerceAtLeast(guardSamples)
        val internalCeiling = ceilingSamples(trailingPauseKind, pauseScale, sampleRate)
            .coerceAtLeast(guardSamples * 2)

        // Find first and last non-silent sample
        var firstSpeech = -1
        var lastSpeech = -1
        for (i in samples.indices) {
            if (abs(samples[i]) > threshold) {
                if (firstSpeech == -1) firstSpeech = i
                lastSpeech = i
            }
        }
        // Entire buffer is quiet: cap to at most trailingCeiling
        if (firstSpeech == -1) {
            return if (samples.size <= trailingCeiling) samples else samples.copyOf(trailingCeiling)
        }

        val startIdx = (firstSpeech - guardSamples).coerceAtLeast(0)
        val endIdxInclusive = (lastSpeech + trailingCeiling).coerceAtMost(samples.lastIndex)

        // Fast pass: cap internal quiet runs strictly inside [firstSpeech..lastSpeech]
        val out = FloatArray(endIdxInclusive - startIdx + 1)
        var outPos = 0

        // Copy leading guard region [startIdx, firstSpeech)
        val leadLen = firstSpeech - startIdx
        if (leadLen > 0) {
            System.arraycopy(samples, startIdx, out, outPos, leadLen)
            outPos += leadLen
        }

        var i = firstSpeech
        while (i <= lastSpeech) {
            if (abs(samples[i]) > threshold) {
                out[outPos++] = samples[i]
                i++
            } else {
                val runStart = i
                while (i <= lastSpeech && abs(samples[i]) <= threshold) {
                    i++
                }
                val runLen = i - runStart
                if (runLen <= internalCeiling) {
                    System.arraycopy(samples, runStart, out, outPos, runLen)
                    outPos += runLen
                } else {
                    // Keep guardSamples after previous word + tail up to internalCeiling
                    val keepHead = internalCeiling / 2
                    val keepTail = internalCeiling - keepHead
                    System.arraycopy(samples, runStart, out, outPos, keepHead)
                    outPos += keepHead
                    System.arraycopy(samples, i - keepTail, out, outPos, keepTail)
                    outPos += keepTail
                }
            }
        }

        // Copy trailing silence capped to trailingCeiling
        val trailStart = lastSpeech + 1
        val trailLen = endIdxInclusive - trailStart + 1
        if (trailLen > 0) {
            System.arraycopy(samples, trailStart, out, outPos, trailLen)
            outPos += trailLen
        }

        return if (outPos == out.size) out else out.copyOf(outPos)
    }
}
