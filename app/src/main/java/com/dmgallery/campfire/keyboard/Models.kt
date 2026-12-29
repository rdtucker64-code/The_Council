package com.dmgallery.campfire.keyboard

import android.content.Context
import android.util.Log
import com.dmgallery.campfire.estimator.EngineLock
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Specific, diagnostic error categories shared across all voice input surfaces
 * (dictation keyboard, side-button assistant overlay, and general assistant chat).
 */
enum class VoiceErrorKind {
    NO_PERMISSION,
    MODEL_MISSING,
    NO_AUDIO_DETECTED,
    EMPTY_TRANSCRIPT,
    AUDIO_INIT_FAILED,
    TRANSCRIPTION_FAILED
}

/**
 * State machine states for the on-device dictation pipeline.
 */
sealed interface DictationState {
    data object Idle : DictationState
    data object Listening : DictationState
    data object Transcribing : DictationState
    data object Cleaning : DictationState
    data class Committed(val text: String) : DictationState
    data class Error(
        val message: String,
        val rawTranscript: String? = null,
        val kind: VoiceErrorKind = VoiceErrorKind.TRANSCRIPTION_FAILED,
        val peakAmplitude: Float? = null
    ) : DictationState
}

/**
 * Traced model specifications available in the existing Campfire Model Download Menu (ModelCatalog).
 */
data class WhisperModelCatalogOption(
    val id: String,
    val label: String,
    val fileName: String,
    val format: String,
    val relativePath: String,
    val sourceUrl: String,
    val expectedSize: Long
)

enum class PreferredSttModel(
    val id: String,
    val fileName: String,
    val label: String,
    val detail: String
) {
    TINY(
        id = "whisper_tiny",
        fileName = "ggml-tiny.en.bin",
        label = "Whisper Tiny",
        detail = "Faster · ~78 MB"
    ),
    BASE(
        id = "whisper_base",
        fileName = "ggml-base.en.bin",
        label = "Whisper Base",
        detail = "More accurate · ~148 MB"
    );

    companion object {
        fun fromId(raw: String?): PreferredSttModel =
            entries.firstOrNull { it.id == raw } ?: TINY
    }
}

object WhisperModelRegistry {
    const val TAG = "WhisperModelRegistry"
    const val RELATIVE_STT_DIR = "models/audio/stt"
    const val DEFAULT_MODEL_FILENAME = "ggml-tiny.en.bin"
    const val PREFS_NAME = "campfire_stt_prefs"
    const val KEY_PREFERRED_STT = "preferred_stt_model_id"

    /**
     * Exact options offered in the app's Model Manager menu (ModelCatalog.kt under ModelKind.STT).
     */
    val options = listOf(
        WhisperModelCatalogOption(
            id = "whisper_base",
            label = "Whisper Base (Speech-to-Text)",
            fileName = "ggml-base.en.bin",
            format = "GGML binary format (.bin)",
            relativePath = "models/audio/stt/ggml-base.en.bin",
            sourceUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base.en.bin",
            expectedSize = 148000000L
        ),
        WhisperModelCatalogOption(
            id = "whisper_tiny",
            label = "Whisper Tiny (Fast Mobile Speech-to-Text)",
            fileName = "ggml-tiny.en.bin",
            format = "GGML binary format (.bin)",
            relativePath = "models/audio/stt/ggml-tiny.en.bin",
            sourceUrl = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny.en.bin",
            expectedSize = 77700000L
        )
    )

    fun getPreferredModel(context: Context): PreferredSttModel {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return PreferredSttModel.fromId(prefs.getString(KEY_PREFERRED_STT, PreferredSttModel.TINY.id))
    }

    fun setPreferredModel(context: Context, model: PreferredSttModel) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PREFERRED_STT, model.id)
            .apply()
        WhisperEngineManager.unloadAsync()
    }

    fun isModelInstalled(context: Context, model: PreferredSttModel): Boolean {
        val baseDirs = listOfNotNull(
            context.getExternalFilesDir(null),
            context.filesDir
        )
        return baseDirs.any { baseDir ->
            val candidate = File(File(baseDir, RELATIVE_STT_DIR), model.fileName)
            candidate.exists() && candidate.length() > 10_000L
        }
    }

    /**
     * Returns the exact on-device path where Model Manager downloads Whisper STT models.
     */
    fun expectedDownloadPath(context: Context): String {
        val baseDir = context.getExternalFilesDir(null) ?: context.filesDir
        val preferred = getPreferredModel(context)
        return File(baseDir, "$RELATIVE_STT_DIR/${preferred.fileName}").absolutePath
    }

    /**
     * Pure directory resolution helper for deterministic JVM unit testing.
     * Checks the user's preferred Whisper model (Tiny or Base) first across all base dirs,
     * then falls back to the alternate catalog option or any installed .bin/.onnx STT file.
     */
    internal fun resolveInstalledModelFileInDirs(
        baseDirs: List<File>,
        preferred: PreferredSttModel = PreferredSttModel.TINY
    ): File? {
        val orderedFileNames = buildList {
            add(preferred.fileName)
            options.reversed().map { it.fileName }.forEach { name ->
                if (name !in this) add(name)
            }
        }
        for (fileName in orderedFileNames) {
            for (baseDir in baseDirs) {
                val candidate = File(File(baseDir, RELATIVE_STT_DIR), fileName)
                if (candidate.exists() && candidate.length() > 10_000L) {
                    return candidate
                }
            }
        }
        for (baseDir in baseDirs) {
            val sttDir = File(baseDir, RELATIVE_STT_DIR)
            if (sttDir.exists() && sttDir.isDirectory) {
                val anyModel = sttDir.listFiles { f ->
                    f.isFile && (f.name.endsWith(".bin") || f.name.endsWith(".onnx")) && f.length() > 10_000L
                }?.firstOrNull()
                if (anyModel != null) return anyModel
            }
        }
        return null
    }

    /**
     * Finds the downloaded Whisper model file on device storage using the app's existing storage layout.
     * Looks in context.getExternalFilesDir(null)/models/audio/stt and context.filesDir/models/audio/stt,
     * honoring the user's Tiny/Base preference when installed.
     */
    fun resolveInstalledModelFile(context: Context): File? {
        val baseDirs = listOfNotNull(
            context.getExternalFilesDir(null),
            context.filesDir
        )
        return resolveInstalledModelFileInDirs(baseDirs, getPreferredModel(context))
    }
}

/**
 * Interface for speech transcription using the existing Whisper model file.
 * Only this interface and LiteRtCleaner may touch the underlying model infrastructure.
 */
interface WhisperTranscriber {
    fun isModelAvailable(): Boolean
    fun getMissingModelMessage(): String
    suspend fun transcribe(audioPcm: ByteArray): Result<String>
}

/**
 * Concrete implementation of WhisperTranscriber wired directly to the model file
 * from the app's Model Manager menu (stored in models/audio/stt/).
 */
class CampfireWhisperTranscriber(private val context: Context) : WhisperTranscriber {
    companion object {
        const val TAG = "WhisperTranscriber"

        fun formatMissingModelMessage(expectedPath: String): String {
            return "Whisper model missing at $expectedPath. Download Whisper Tiny or Base in Model Manager > STT."
        }
    }

    override fun isModelAvailable(): Boolean {
        val file = WhisperModelRegistry.resolveInstalledModelFile(context)
        return file != null && file.exists() && file.length() > 10_000L
    }

    override fun getMissingModelMessage(): String {
        return formatMissingModelMessage(WhisperModelRegistry.expectedDownloadPath(context))
    }

    override suspend fun transcribe(audioPcm: ByteArray): Result<String> {
        val modelFile = WhisperModelRegistry.resolveInstalledModelFile(context)
        if (modelFile == null || !modelFile.exists() || modelFile.length() <= 10_000L) {
            return Result.failure(IllegalStateException(getMissingModelMessage()))
        }

        if (audioPcm.isEmpty()) {
            return Result.success("")
        }

        Log.i(TAG, "Transcribing ${audioPcm.size} bytes PCM with ${modelFile.name}")
        return WhisperEngineManager.transcribe(modelFile, audioPcm)
    }
}

/**
 * Interface for on-device dictation text cleanup.
 * Only this interface and WhisperTranscriber may touch the underlying model infrastructure.
 */
interface LiteRtCleaner {
    suspend fun clean(rawTranscript: String): Result<String>
}

/**
 * Concrete implementation of LiteRtCleaner wired into the app's existing LiteRT LLM.
 * Reuses the existing model file (gemma-4-E2B-it.litertlm or user-configured LLM)
 * and falls back safely to TextCleaner.deterministicClean if LiteRT is not ready or fails.
 */
class CampfireLiteRtCleaner(private val context: Context) : LiteRtCleaner {
    companion object {
        const val TAG = "LiteRtCleaner"
        const val DEFAULT_LLM_FILE = "gemma-4-E2B-it.litertlm"
    }

    private suspend fun getOrCreateEngine(): Engine? {
        return try {
            com.dmgallery.campfire.LlmEngineManager.ensureEngine(context)
        } catch (t: Throwable) {
            Log.e(TAG, "Could not obtain shared LiteRT Engine: ${t.message}")
            null
        }
    }

    override suspend fun clean(rawTranscript: String): Result<String> = withContext(Dispatchers.IO) {
        if (rawTranscript.isBlank()) return@withContext Result.success("")

        val eng = getOrCreateEngine()
        if (eng == null) {
            // Fall back to deterministic cleaner without throwing
            val deterministic = TextCleaner.deterministicClean(rawTranscript)
            return@withContext Result.success(deterministic)
        }

        EngineLock.mutex.withLock {
            var conv: Conversation? = null
            try {
                conv = eng.createConversation(
                    ConversationConfig(
                        systemInstruction = Contents.of(TextCleaner.LITERT_CLEANUP_SYSTEM_PROMPT),
                        thinkingConfig = ThinkingConfig(enableThinking = false),
                        samplerConfig = SamplerConfig(
                            topK = 20,
                            topP = 0.85,
                            temperature = 0.2
                        ),
                        maxOutputToken = 512
                    )
                )

                val message = Contents.of("Input: \"$rawTranscript\"\nOutput:")
                val sb = StringBuilder()
                conv.sendMessageStream(message).collect { chunk ->
                    sb.append(chunk.toString())
                }

                var cleaned = sb.toString().trim()
                // Strip possible wrapper quotes if LLM added them
                if (cleaned.startsWith("\"") && cleaned.endsWith("\"") && cleaned.length > 2) {
                    cleaned = cleaned.substring(1, cleaned.length - 1).trim()
                }

                if (cleaned.isNotBlank()) {
                    Result.success(cleaned)
                } else {
                    Result.success(TextCleaner.deterministicClean(rawTranscript))
                }
            } catch (t: Throwable) {
                Log.w(TAG, "LiteRT conversation error: ${t.message}, using deterministic fallback.")
                Result.success(TextCleaner.deterministicClean(rawTranscript))
            } finally {
                try { conv?.close() } catch (_: Exception) {}
            }
        }
    }

    fun close() {
        // Shared engine managed by LlmEngineManager - do not close here
    }
}
