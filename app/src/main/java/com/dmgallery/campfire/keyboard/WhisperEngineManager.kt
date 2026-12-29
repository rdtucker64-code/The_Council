package com.dmgallery.campfire.keyboard

import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Pure audio & transcript conversion helpers for whisper.cpp.
 */
object WhisperAudioConverter {
    private val NON_SPEECH_TOKEN_REGEX = Regex(
        """(?i)(?:\[\s*(?:blank_audio|silence|music|applause|laughter|inaudible|no\s+speech|noise)\s*\]|\(\s*(?:blank\s+audio|silence|music|applause|laughter|inaudible|no\s+speech|noise)\s*\))"""
    )

    /**
     * Converts 16 kHz mono signed 16-bit little-endian PCM bytes (AudioCapture format)
     * into normalized float32 samples in [-1.0f, 1.0f] as required by whisper_full().
     * Any trailing odd byte is ignored safely.
     */
    fun pcm16LeToFloat32(pcm: ByteArray): FloatArray {
        val sampleCount = pcm.size / 2
        if (sampleCount <= 0) return FloatArray(0)
        val out = FloatArray(sampleCount)
        for (i in 0 until sampleCount) {
            val lo = pcm[i * 2].toInt() and 0xFF
            val hi = pcm[i * 2 + 1].toInt()
            val sample16 = ((hi shl 8) or lo).toShort()
            out[i] = (sample16.toFloat() / 32768.0f).coerceIn(-1.0f, 1.0f)
        }
        return out
    }

    /**
     * Strips Whisper non-speech bracket/paren artifacts (e.g. [BLANK_AUDIO], (silence))
     * and normalizes whitespace. Pure non-speech output becomes "" so upstream pipelines
     * surface VoiceErrorKind.EMPTY_TRANSCRIPT.
     */
    fun sanitizeTranscript(raw: String): String {
        val stripped = NON_SPEECH_TOKEN_REGEX.replace(raw, " ")
        return stripped.replace(Regex("\\s+"), " ").trim()
    }
}

/**
 * JNI declarations backed by isolated arm64-v8a libwhisper_jni.so.
 * Exported symbols are restricted by app/src/main/cpp/whisper_jni.map.
 */
object WhisperNative {
    @Volatile
    private var loadAttempted = false

    @Volatile
    private var loadError: Throwable? = null

    fun ensureLoaded() {
        if (!loadAttempted) {
            synchronized(this) {
                if (!loadAttempted) {
                    try {
                        System.loadLibrary("whisper_jni")
                        loadError = null
                    } catch (t: Throwable) {
                        loadError = t
                    } finally {
                        loadAttempted = true
                    }
                }
            }
        }
        loadError?.let { throw it }
    }

    @JvmStatic
    external fun initContext(modelPath: String): Long

    @JvmStatic
    external fun freeContext(contextPtr: Long)

    @JvmStatic
    external fun transcribe(contextPtr: Long, audioData: FloatArray, numThreads: Int): String?
}

/**
 * Native bridge abstraction allowing deterministic JVM unit testing without loading .so binaries.
 */
interface WhisperNativeBridge {
    fun initContext(modelPath: String): Long
    fun freeContext(contextPtr: Long)
    fun transcribe(contextPtr: Long, audioData: FloatArray, numThreads: Int): String?
}

class JniWhisperNativeBridge : WhisperNativeBridge {
    override fun initContext(modelPath: String): Long {
        WhisperNative.ensureLoaded()
        return WhisperNative.initContext(modelPath)
    }

    override fun freeContext(contextPtr: Long) {
        if (contextPtr == 0L) return
        WhisperNative.ensureLoaded()
        WhisperNative.freeContext(contextPtr)
    }

    override fun transcribe(contextPtr: Long, audioData: FloatArray, numThreads: Int): String? {
        WhisperNative.ensureLoaded()
        return WhisperNative.transcribe(contextPtr, audioData, numThreads)
    }
}

/**
 * Thread-safe cached native Whisper context manager.
 * - Loads model weights once and reuses the context until model changes, idle timeout,
 *   OS memory pressure, or Image Gen pre-allocation requests unload.
 * - Serializes all native calls via a single Mutex (whisper_context is not thread-safe).
 */
class WhisperEngineSession(
    private val bridge: WhisperNativeBridge,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val idleTimeoutMs: Long = DEFAULT_IDLE_TIMEOUT_MS,
    private val numThreads: Int = DEFAULT_NUM_THREADS,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
) {
    companion object {
        const val TAG = "WhisperEngineManager"
        const val DEFAULT_NUM_THREADS = 4
        const val DEFAULT_IDLE_TIMEOUT_MS = 120_000L
    }

    private val mutex = Mutex()
    private var contextPtr: Long = 0L
    private var loadedModelPath: String? = null
    private var loadedModelLastModified: Long = -1L
    private var idleUnloadJob: Job? = null

    val isLoaded: Boolean
        get() = contextPtr != 0L

    val activeModelPath: String?
        get() = loadedModelPath

    suspend fun transcribe(modelFile: File, audioPcm: ByteArray): Result<String> {
        if (audioPcm.isEmpty()) return Result.success("")
        val floatSamples = WhisperAudioConverter.pcm16LeToFloat32(audioPcm)
        if (floatSamples.isEmpty()) return Result.success("")

        return withContext(ioDispatcher) {
            mutex.withLock {
                idleUnloadJob?.cancel()
                idleUnloadJob = null

                val path = modelFile.absolutePath
                val lastMod = modelFile.lastModified()

                val ptr = try {
                    ensureContextLocked(path, lastMod, modelFile.name)
                } catch (e: UnsatisfiedLinkError) {
                    Log.e(TAG, "Failed to load native whisper_jni library: ${e.message}", e)
                    return@withLock Result.failure(
                        IllegalStateException("Native Whisper library failed to load: ${e.message}", e)
                    )
                } catch (t: Throwable) {
                    Log.e(TAG, "Failed to initialize Whisper model ${modelFile.name}: ${t.message}", t)
                    return@withLock Result.failure(
                        IllegalStateException(
                            t.message ?: "Could not load Whisper model ${modelFile.name}.",
                            t
                        )
                    )
                }

                val rawText = try {
                    bridge.transcribe(ptr, floatSamples, numThreads)
                } catch (e: UnsatisfiedLinkError) {
                    Log.e(TAG, "Native whisper_jni link error during transcribe: ${e.message}", e)
                    return@withLock Result.failure(
                        IllegalStateException("Native Whisper library failed to execute: ${e.message}", e)
                    )
                } catch (t: Throwable) {
                    Log.e(TAG, "Whisper transcription threw exception: ${t.message}", t)
                    return@withLock Result.failure(
                        IllegalStateException("Whisper transcription error: ${t.message}", t)
                    )
                } finally {
                    scheduleIdleUnloadLocked()
                }

                if (rawText == null) {
                    return@withLock Result.failure(
                        IllegalStateException("Whisper native transcription failed for ${modelFile.name}.")
                    )
                }

                val clean = WhisperAudioConverter.sanitizeTranscript(rawText)
                Result.success(clean)
            }
        }
    }

    private fun ensureContextLocked(path: String, lastMod: Long, displayName: String): Long {
        if (contextPtr != 0L && loadedModelPath == path && loadedModelLastModified == lastMod) {
            return contextPtr
        }
        if (contextPtr != 0L) {
            try {
                bridge.freeContext(contextPtr)
            } catch (t: Throwable) {
                Log.w(TAG, "Error freeing previous Whisper context: ${t.message}")
            }
            contextPtr = 0L
            loadedModelPath = null
            loadedModelLastModified = -1L
        }

        val handle = bridge.initContext(path)
        if (handle == 0L) {
            throw IllegalStateException(
                "Could not load Whisper model $displayName — file may be corrupt; re-download in Model Manager > STT."
            )
        }
        contextPtr = handle
        loadedModelPath = path
        loadedModelLastModified = lastMod
        Log.i(TAG, "Loaded Whisper context for $displayName")
        return handle
    }

    private fun scheduleIdleUnloadLocked() {
        idleUnloadJob?.cancel()
        if (idleTimeoutMs <= 0L || contextPtr == 0L) return
        idleUnloadJob = scope.launch(ioDispatcher) {
            delay(idleTimeoutMs)
            unload()
        }
    }

    suspend fun unload() {
        withContext(ioDispatcher) {
            mutex.withLock {
                idleUnloadJob?.cancel()
                idleUnloadJob = null
                val ptr = contextPtr
                if (ptr != 0L) {
                    try {
                        bridge.freeContext(ptr)
                    } catch (t: Throwable) {
                        Log.w(TAG, "Error freeing Whisper context on unload: ${t.message}")
                    }
                    contextPtr = 0L
                    loadedModelPath = null
                    loadedModelLastModified = -1L
                    Log.i(TAG, "Unloaded Whisper context to reclaim memory")
                }
            }
        }
    }

    fun unloadAsync() {
        scope.launch(ioDispatcher) {
            unload()
        }
    }
}

/**
 * Process-wide singleton managing the cached native Whisper context across
 * overlay, general assistant chat, and dictation keyboard.
 */
object WhisperEngineManager {
    private val defaultSession = WhisperEngineSession(bridge = JniWhisperNativeBridge())

    val isLoaded: Boolean
        get() = defaultSession.isLoaded

    suspend fun transcribe(modelFile: File, audioPcm: ByteArray): Result<String> {
        return defaultSession.transcribe(modelFile, audioPcm)
    }

    suspend fun unload() {
        defaultSession.unload()
    }

    fun unloadAsync() {
        defaultSession.unloadAsync()
    }
}
