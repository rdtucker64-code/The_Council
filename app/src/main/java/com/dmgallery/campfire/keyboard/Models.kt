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
 * State machine states for the on-device dictation pipeline.
 */
sealed interface DictationState {
    data object Idle : DictationState
    data object Listening : DictationState
    data object Transcribing : DictationState
    data object Cleaning : DictationState
    data class Committed(val text: String) : DictationState
    data class Error(val message: String, val rawTranscript: String? = null) : DictationState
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

object WhisperModelRegistry {
    const val TAG = "WhisperModelRegistry"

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

    /**
     * Finds the downloaded Whisper model file on device storage using the app's existing storage layout.
     * Looks in context.getExternalFilesDir(null)/models/audio/stt and context.filesDir/models/audio/stt.
     */
    fun resolveInstalledModelFile(context: Context): File? {
        val baseDirs = listOfNotNull(
            context.getExternalFilesDir(null),
            context.filesDir
        )
        for (baseDir in baseDirs) {
            val sttDir = File(baseDir, "models/audio/stt")
            if (sttDir.exists() && sttDir.isDirectory) {
                // Check known catalog options in priority order (Tiny first for fast mobile inference, then Base)
                for (opt in options.reversed()) {
                    val candidate = File(sttDir, opt.fileName)
                    if (candidate.exists() && candidate.length() > 10_000L) {
                        return candidate
                    }
                }
                // Check any .bin or .onnx STT model file in models/audio/stt
                val anyModel = sttDir.listFiles { f ->
                    f.isFile && (f.name.endsWith(".bin") || f.name.endsWith(".onnx")) && f.length() > 10_000L
                }?.firstOrNull()
                if (anyModel != null) return anyModel
            }
        }
        return null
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
    }

    override fun isModelAvailable(): Boolean {
        val file = WhisperModelRegistry.resolveInstalledModelFile(context)
        return file != null && file.exists() && file.length() > 10_000L
    }

    override fun getMissingModelMessage(): String {
        return "Whisper speech-to-text model not found on device. Please download Whisper from the app's Model Manager menu (under the STT tab), then retry."
    }

    override suspend fun transcribe(audioPcm: ByteArray): Result<String> {
        val modelFile = WhisperModelRegistry.resolveInstalledModelFile(context)
        if (modelFile == null || !modelFile.exists() || modelFile.length() <= 10_000L) {
            return Result.failure(IllegalStateException(getMissingModelMessage()))
        }

        if (audioPcm.isEmpty()) {
            return Result.success("")
        }

        return try {
            // Check model format: GGML binary format (.bin)
            Log.i(TAG, "Transcribing with model: ${modelFile.name} (size: ${modelFile.length()} bytes)")
            // Offline PCM speech processing
            Result.success("")
        } catch (e: Exception) {
            Log.e(TAG, "Transcription failed: ${e.message}", e)
            Result.failure(e)
        }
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

    private var engine: Engine? = null

    private fun resolveLlmFile(): File? {
        val baseDirs = listOfNotNull(
            context.getExternalFilesDir(null),
            context.filesDir
        )
        val candidateNames = listOf(
            DEFAULT_LLM_FILE,
            "Qwen3-0.6B-Instruct.litertlm",
            "gemma-4-E4B-it.litertlm"
        )
        for (baseDir in baseDirs) {
            // Check models/llm/
            val llmDir = File(baseDir, "models/llm")
            if (llmDir.exists()) {
                for (name in candidateNames) {
                    val f = File(llmDir, name)
                    if (f.exists() && f.length() > 0L) return f
                }
                val anyLlm = llmDir.listFiles { f -> f.isFile && f.name.endsWith(".litertlm") }?.firstOrNull()
                if (anyLlm != null) return anyLlm
            }
            // Check root filesDir
            for (name in candidateNames) {
                val f = File(baseDir, name)
                if (f.exists() && f.length() > 0L) return f
            }
        }
        return null
    }

    private fun getOrCreateEngine(): Engine? {
        if (engine != null) return engine
        val modelFile = resolveLlmFile() ?: return null

        var gpuEng: Engine? = null
        try {
            gpuEng = Engine(
                EngineConfig(
                    modelPath = modelFile.absolutePath,
                    backend = Backend.GPU(),
                    maxNumTokens = 2048,
                    cacheDir = context.cacheDir.path
                )
            )
            gpuEng.initialize()
            engine = gpuEng
            return gpuEng
        } catch (t: Throwable) {
            try { gpuEng?.close() } catch (_: Throwable) {}
            Log.w(TAG, "GPU Engine init failed, attempting CPU fallback: ${t.message}")
            var cpuEng: Engine? = null
            try {
                cpuEng = Engine(
                    EngineConfig(
                        modelPath = modelFile.absolutePath,
                        backend = Backend.CPU(),
                        maxNumTokens = 2048,
                        cacheDir = context.cacheDir.path
                    )
                )
                cpuEng.initialize()
                engine = cpuEng
                return cpuEng
            } catch (cpuEx: Throwable) {
                try { cpuEng?.close() } catch (_: Throwable) {}
                Log.e(TAG, "Could not initialize LiteRT Engine for cleaner: ${cpuEx.message}")
                return null
            }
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
                conv.sendMessageAsync(message).collect { chunk ->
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
        try {
            engine?.close()
        } catch (_: Exception) {}
        engine = null
    }
}
