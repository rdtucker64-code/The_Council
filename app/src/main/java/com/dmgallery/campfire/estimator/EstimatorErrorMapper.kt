package com.dmgallery.campfire.estimator

import android.util.Log

/**
 * USER-SAFE ESTIMATOR ERROR MAPPER
 * ─────────────────────────────────────────────────────────────────────────────
 * Ensures raw native, LiteRT, JNI, execution-manager, or stack-trace exception
 * text NEVER leaks into estimator UI banners, progress messages, or review
 * warnings. Full technical detail is logged internally for diagnostics.
 */
object EstimatorErrorMapper {

    private const val TAG = "EstimatorError"

    private val TECHNICAL_ERROR_PATTERNS = listOf(
        "nativeSendMessageAsync",
        "FAILED_PRECONDITION",
        "Execution manager",
        "LiteRt",
        "litertlm",
        "JNI",
        "IllegalStateException",
        "NullPointerException",
        "JSONException",
        "RuntimeException",
        "CancellationException",
        "OutOfMemoryError",
        "java.lang.",
        "kotlin.",
        "android.",
        "com.google.ai.",
        "at com.",
        "stacktrace"
    )

    fun isRawTechnicalMessage(msg: String?): Boolean {
        if (msg.isNullOrBlank()) return true
        return TECHNICAL_ERROR_PATTERNS.any { msg.contains(it, ignoreCase = true) }
    }

    /**
     * Logs the full throwable internally and returns a plain-English user-safe
     * retry/fallback message suitable for estimator UI banners or progress bars.
     */
    fun toUserSafeMessage(
        t: Throwable?,
        fallback: String = "The AI model is temporarily busy. Please try again in a moment."
    ): String {
        val raw = t?.message?.trim()
        if (t != null) {
            Log.w(TAG, "Estimator error intercepted: ${t::class.java.simpleName}: $raw")
        }
        return sanitizeMessage(raw, fallback)
    }

    /**
     * Sanitizes any error string before it reaches UI banners or review warnings.
     * Preserves already clean, plain-English contractor guidance (like "No AI model
     * is loaded..."), while mapping native/execution errors to friendly retry text.
     */
    fun sanitizeMessage(
        raw: String?,
        fallback: String = "The AI model is temporarily busy. Please try again in a moment."
    ): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return fallback

        val lower = trimmed.lowercase()
        return when {
            lower.contains("no ai model is loaded") || lower.contains("model manager") -> trimmed
            lower.contains("project description cannot be empty") -> trimmed
            lower.contains("did not return a valid scope") -> trimmed
            lower.contains("execution manager") || lower.contains("nativesendmessageasync") ||
                lower.contains("failed_precondition") || lower.contains("litert") ->
                "The AI model is temporarily unavailable or busy. Please wait a moment and try again, or reload the model in Model Manager."
            lower.contains("outofmemory") || lower.contains("oom") ->
                "The device ran low on memory while running the model. Close other apps or reload the model and try again."
            lower.contains("timeout") || lower.contains("timed out") ->
                "The model took too long to respond. Please try again."
            isRawTechnicalMessage(trimmed) -> fallback
            else -> trimmed
        }
    }
}
