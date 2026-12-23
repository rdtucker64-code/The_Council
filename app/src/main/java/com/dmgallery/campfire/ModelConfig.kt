package com.dmgallery.campfire

import android.util.Log
import org.json.JSONObject
import java.io.File
import kotlin.math.roundToInt

/**
 * Generation defaults and model-specific configuration.
 *
 * Reads config.json inside the model directory (matching LocalDream's ModelConfig)
 * and resolves appropriate steps, CFG scale, scheduler, and negative prompts for
 * SDXL DMD2 distilled models vs SD 1.5 base models.
 */
data class ModelConfig(
    val prompt: String? = null,
    val negativePrompt: String? = null,
    val steps: Int? = null,
    val cfg: Float? = null,
    val scheduler: String? = null
) {
    companion object {
        private const val TAG = "ModelConfig"
        private const val FILE_NAME = "config.json"

        private val VALID_SCHEDULERS = setOf(
            "dpm", "dpm_karras",
            "dpm_sde", "dpm_sde_karras",
            "euler", "euler_karras",
            "euler_a", "euler_a_karras",
            "lcm"
        )

        /**
         * Reads config.json from the given model directory if present.
         */
        fun read(modelDir: File): ModelConfig? {
            val resolved = QnnDreamEngine.resolveModelDirectory(modelDir)
            val file = File(resolved, FILE_NAME)
            if (!file.isFile) return null

            return try {
                val json = JSONObject(file.readText())
                ModelConfig(
                    prompt = json.optStringOrNull("default_prompt"),
                    negativePrompt = json.optStringOrNull("default_negative_prompt"),
                    steps = json.optDoubleOrNull("default_steps")?.roundToInt()?.coerceIn(1, 50),
                    cfg = json.optDoubleOrNull("default_cfg")?.toFloat()?.coerceIn(1.0f, 30.0f),
                    scheduler = json.optStringOrNull("default_scheduler")?.let { s ->
                        if (s in VALID_SCHEDULERS) s else {
                            Log.w(TAG, "Ignoring unknown scheduler '$s' in ${file.path}")
                            null
                        }
                    }
                )
            } catch (e: Exception) {
                Log.w(TAG, "Failed to parse ${file.path}: ${e.message}")
                null
            }
        }

        /**
         * Resolves complete defaults for a model:
         * 1. config.json in model directory (highest priority)
         * 2. Known model family defaults (DMD2 / Turbo vs SDXL vs SD 1.5)
         * 3. Global fallbacks
         */
        fun resolveDefaults(modelDir: File): ModelConfig {
            val fromDisk = read(modelDir)
            val resolved = QnnDreamEngine.resolveModelDirectory(modelDir)
            val name = resolved.name.lowercase()
            val parentName = modelDir.name.lowercase()

            val isDmd2 = name.contains("dmd2") || parentName.contains("dmd2") ||
                         (fromDisk?.steps != null && fromDisk.steps <= 4)
            val isTurbo = name.contains("turbo") || parentName.contains("turbo") ||
                          (fromDisk?.steps != null && fromDisk.steps in 5..8)
            val isSdxl = QnnDreamEngine.isSdxlModelDirectory(resolved) || isDmd2

            val fallbackSteps = when {
                isDmd2 -> 4
                isTurbo -> 8
                else -> 20
            }

            val fallbackCfg = when {
                isDmd2 -> 1.0f
                isTurbo -> 1.5f
                else -> 7.0f
            }

            val fallbackScheduler = when {
                isDmd2 || isTurbo -> "euler"
                else -> "dpm"
            }

            val fallbackNegative = when {
                isSdxl || isDmd2 -> "lowres, bad anatomy, bad hands, text, error, missing fingers, extra digit, fewer digits, cropped, worst quality, low quality, normal quality, jpeg artifacts, signature, watermark, username, blurry,"
                else -> "worst quality, low quality, normal quality, poorly drawn, lowres, low resolution, signature, watermarks, ugly, out of focus, error, blurry, unclear photo, bad photo, unrealistic, semi realistic, pixelated, cartoon, anime, cgi, drawing, 2d, 3d, censored, duplicate,"
            }

            return ModelConfig(
                prompt = fromDisk?.prompt,
                negativePrompt = fromDisk?.negativePrompt ?: fallbackNegative,
                steps = fromDisk?.steps ?: fallbackSteps,
                cfg = fromDisk?.cfg ?: fallbackCfg,
                scheduler = fromDisk?.scheduler ?: fallbackScheduler
            )
        }

        private fun JSONObject.optStringOrNull(key: String): String? =
            if (has(key) && !isNull(key)) optString(key).takeIf { it.isNotBlank() } else null

        private fun JSONObject.optDoubleOrNull(key: String): Double? {
            if (!has(key) || isNull(key)) return null
            val value = optDouble(key)
            return if (value.isNaN()) null else value
        }
    }
}
