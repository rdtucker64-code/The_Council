package com.dmgallery.campfire.kokoro

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Direct ONNX Runtime engine for the Kokoro-82M spike.
 *
 * Reuses the app's existing `com.microsoft.onnxruntime:onnxruntime-android:1.18.0` dependency
 * and passes blended 256-dim style vectors directly as the model's `style` input tensor.
 * Completely independent from `PiperOnnxEngine` — Piper remains untouched as the assistant TTS.
 */
class KokoroOnnxEngine(private val context: Context) {

    private val tag = "KokoroOnnxEngine"
    private val synthesisMutex = Mutex()

    private var ortEnv: OrtEnvironment? = null
    private var session: OrtSession? = null
    private var loadedModelPath: String? = null
    private var vocab: Map<String, Int> = emptyMap()
    private var activeAudioTrack: AudioTrack? = null

    data class Timings(
        val modelLoadMs: Long,
        val modelWasCached: Boolean,
        val g2pMs: Long,
        val synthesisMs: Long,
        val audioDurationMs: Long,
        val rtf: Float,
        val chunkCount: Int,
        val ipaPreview: String,
        val activeInputsSummary: String
    )

    init {
        KokoroG2P.init(context)
        try {
            ortEnv = OrtEnvironment.getEnvironment()
            Log.i(tag, "ONNX Runtime environment initialized")
        } catch (t: Throwable) {
            Log.e(tag, "Failed to initialize OrtEnvironment: ${t.message}", t)
        }
    }

    suspend fun speak(
        text: String,
        recipe: KokoroRecipe,
        modelFile: File,
        voicesFile: File,
        configFile: File,
        onStart: () -> Unit,
        onTimings: (Timings) -> Unit,
        onDone: () -> Unit,
        onError: (String) -> Unit
    ) {
        stopActiveTrack()
        val normalizedRecipe = recipe.normalized()

        withContext(Dispatchers.IO) {
            synthesisMutex.withLock {
                coroutineContext.ensureActive()

                val env = ortEnv
                if (env == null) {
                    withContext(NonCancellable + Dispatchers.Main) {
                        onError("ONNX Runtime is not available on this device.")
                    }
                    return@withLock
                }
                if (!modelFile.exists() || !voicesFile.exists() || !configFile.exists()) {
                    withContext(NonCancellable + Dispatchers.Main) {
                        onError("Kokoro model files are not downloaded yet.")
                    }
                    return@withLock
                }

                val chunks = KokoroSentenceChunker.chunk(text)
                if (chunks.isEmpty()) {
                    withContext(NonCancellable + Dispatchers.Main) { onDone() }
                    return@withLock
                }

                withContext(NonCancellable + Dispatchers.Main) { onStart() }

                val loadStart = SystemClock.elapsedRealtime()
                val wasCached = loadedModelPath == modelFile.absolutePath && session != null
                val activeSession: OrtSession = try {
                    if (wasCached) {
                        session!!
                    } else {
                        try { session?.close() } catch (_: Exception) {}
                        val opts = OrtSession.SessionOptions().apply {
                            setIntraOpNumThreads(4)
                            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
                        }
                        val created = env.createSession(modelFile.absolutePath, opts)
                        val loadedVocab = loadVocab(created, configFile)
                        if (loadedVocab.isEmpty()) {
                            created.close()
                            throw IllegalStateException("Kokoro vocab dictionary is empty.")
                        }
                        session = created
                        loadedModelPath = modelFile.absolutePath
                        vocab = loadedVocab
                        Log.i(tag, "Loaded Kokoro model: inputs=${created.inputNames}, outputs=${created.outputNames}, vocab=${loadedVocab.size}")
                        created
                    }
                } catch (t: Throwable) {
                    Log.e(tag, "Failed loading Kokoro model: ${t.message}", t)
                    withContext(NonCancellable + Dispatchers.Main) {
                        onError("Model load failed: ${t.message}")
                        onDone()
                    }
                    return@withLock
                }
                val modelLoadMs = SystemClock.elapsedRealtime() - loadStart

                val inputsSummary = activeSession.inputNames.joinToString(", ")

                var totalG2pMs = 0L
                var totalSynthMs = 0L
                var totalAudioSamples = 0L
                val ipaParts = ArrayList<String>(chunks.size)

                try {
                    // Load voice arrays once per speak call (not per chunk)
                    val voiceAArray = KokoroVoicesParser.loadVoiceArray(voicesFile, normalizedRecipe.voiceA)
                    val voiceBArray = if (normalizedRecipe.blendPercent > 0f) {
                        KokoroVoicesParser.loadVoiceArray(voicesFile, normalizedRecipe.voiceB)
                    } else {
                        null
                    }

                    for (chunk in chunks) {
                        coroutineContext.ensureActive()

                        val g2pStart = SystemClock.elapsedRealtime()
                        val g2p = KokoroG2P.textToTokenIds(chunk, vocab)
                        totalG2pMs += SystemClock.elapsedRealtime() - g2pStart
                        ipaParts.add(g2p.ipaPreview)

                        val tokens = g2p.tokenIds
                        if (tokens.size <= 2) continue // BOS + EOS only

                        // Style index corresponds to phoneme count (excluding BOS/EOS)
                        val phonemeLen = (tokens.size - 2).coerceAtLeast(0)
                        val styleA = voiceAArray.styleVectorForTokenCount(phonemeLen)
                        val blendedStyle = if (voiceBArray != null) {
                            val styleB = voiceBArray.styleVectorForTokenCount(phonemeLen)
                            KokoroMath.blendStyleVectors(styleA, styleB, normalizedRecipe.blendPercent)
                        } else {
                            styleA
                        }

                        val synthStart = SystemClock.elapsedRealtime()
                        val audio = runInference(
                            env = env,
                            session = activeSession,
                            tokens = tokens,
                            styleVector = blendedStyle,
                            speed = normalizedRecipe.speed
                        )
                        totalSynthMs += SystemClock.elapsedRealtime() - synthStart

                        if (audio != null && audio.isNotEmpty()) {
                            totalAudioSamples += audio.size.toLong()
                            val audioDurationMs = ((totalAudioSamples * 1000L) / KokoroCatalog.SAMPLE_RATE).coerceAtLeast(1L)
                            val timings = Timings(
                                modelLoadMs = modelLoadMs,
                                modelWasCached = wasCached,
                                g2pMs = totalG2pMs,
                                synthesisMs = totalSynthMs,
                                audioDurationMs = audioDurationMs,
                                rtf = totalSynthMs.toFloat() / audioDurationMs.toFloat(),
                                chunkCount = chunks.size,
                                ipaPreview = ipaParts.joinToString(" | "),
                                activeInputsSummary = inputsSummary
                            )
                            withContext(NonCancellable + Dispatchers.Main) { onTimings(timings) }
                            coroutineContext.ensureActive()
                            playSamples(audio, KokoroCatalog.SAMPLE_RATE)
                        }
                    }

                    val finalDurationMs = (totalAudioSamples * 1000L) / KokoroCatalog.SAMPLE_RATE
                    val finalTimings = Timings(
                        modelLoadMs = modelLoadMs,
                        modelWasCached = wasCached,
                        g2pMs = totalG2pMs,
                        synthesisMs = totalSynthMs,
                        audioDurationMs = finalDurationMs,
                        rtf = if (finalDurationMs > 0L) totalSynthMs.toFloat() / finalDurationMs.toFloat() else 0f,
                        chunkCount = chunks.size,
                        ipaPreview = ipaParts.joinToString(" | "),
                        activeInputsSummary = inputsSummary
                    )
                    withContext(NonCancellable + Dispatchers.Main) { onTimings(finalTimings) }
                } catch (t: Throwable) {
                    if (t is CancellationException) {
                        Log.i(tag, "Kokoro speech cancelled")
                    } else {
                        Log.e(tag, "Kokoro synthesis error: ${t.message}", t)
                        withContext(NonCancellable + Dispatchers.Main) {
                            onError(t.message ?: "Synthesis error")
                        }
                    }
                } finally {
                    withContext(NonCancellable + Dispatchers.Main) { onDone() }
                }
            }
        }
    }

    private fun loadVocab(session: OrtSession, configFile: File): Map<String, Int> {
        // 1. Prefer embedded ONNX graph metadata if present
        val embedded = runCatching { session.metadata.customMetadata["vocab"] }.getOrNull()
        if (!embedded.isNullOrBlank()) {
            val parsed = parseVocabJson(embedded)
            if (parsed.isNotEmpty()) return parsed
        }
        // 2. Fall back to downloaded hexgrad/Kokoro-82M config.json
        val configText = configFile.readText(Charsets.UTF_8)
        val root = JSONObject(configText)
        val vocabObj = root.optJSONObject("vocab") ?: return emptyMap()
        return parseVocabObject(vocabObj)
    }

    private fun parseVocabJson(json: String): Map<String, Int> = runCatching {
        parseVocabObject(JSONObject(json))
    }.getOrDefault(emptyMap())

    private fun parseVocabObject(obj: JSONObject): Map<String, Int> {
        val map = HashMap<String, Int>(obj.length() * 2)
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            map[k] = obj.getInt(k)
        }
        return map
    }

    private fun runInference(
        env: OrtEnvironment,
        session: OrtSession,
        tokens: LongArray,
        styleVector: FloatArray,
        speed: Float
    ): FloatArray? {
        val inputNames = session.inputNames
        val tokenInputName = when {
            "input_ids" in inputNames -> "input_ids"
            "tokens" in inputNames -> "tokens"
            else -> throw IllegalStateException("Kokoro model missing token input (found: $inputNames)")
        }
        val styleInputName = when {
            "style" in inputNames -> "style"
            "ref_s" in inputNames -> "ref_s"
            else -> throw IllegalStateException("Kokoro model missing style input (found: $inputNames)")
        }
        val speedInputName = if ("speed" in inputNames) "speed" else null

        val inputMap = HashMap<String, OnnxTensor>(3)
        var result: OrtSession.Result? = null
        try {
            // 1. Tokens: [1, N] int64
            val tokBuf = ByteBuffer.allocateDirect(tokens.size * 8)
                .order(ByteOrder.nativeOrder())
                .asLongBuffer()
            tokBuf.put(tokens)
            tokBuf.position(0)
            inputMap[tokenInputName] = OnnxTensor.createTensor(env, tokBuf, longArrayOf(1L, tokens.size.toLong()))

            // 2. Style: match model's expected rank ([1, 256] or [256])
            val styleInfo = session.inputInfo[styleInputName]?.info as? TensorInfo
            val styleRank = styleInfo?.shape?.size ?: 2
            val styleShape = if (styleRank == 1) longArrayOf(styleVector.size.toLong()) else longArrayOf(1L, styleVector.size.toLong())
            val styleBuf = ByteBuffer.allocateDirect(styleVector.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
            styleBuf.put(styleVector)
            styleBuf.position(0)
            inputMap[styleInputName] = OnnxTensor.createTensor(env, styleBuf, styleShape)

            // 3. Speed: match model's expected type (float32 or int32/int64)
            if (speedInputName != null) {
                val speedInfo = session.inputInfo[speedInputName]?.info as? TensorInfo
                val speedType = speedInfo?.type ?: OnnxJavaType.FLOAT
                val speedRank = speedInfo?.shape?.size ?: 1
                val speedShape = if (speedRank == 0) longArrayOf() else longArrayOf(1L)
                inputMap[speedInputName] = when (speedType) {
                    OnnxJavaType.INT32 -> {
                        val b = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).asIntBuffer()
                        b.put(speed.toInt().coerceAtLeast(1))
                        b.position(0)
                        OnnxTensor.createTensor(env, b, speedShape)
                    }
                    OnnxJavaType.INT64 -> {
                        val b = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder()).asLongBuffer()
                        b.put(speed.toLong().coerceAtLeast(1L))
                        b.position(0)
                        OnnxTensor.createTensor(env, b, speedShape)
                    }
                    else -> {
                        val b = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).asFloatBuffer()
                        b.put(speed)
                        b.position(0)
                        OnnxTensor.createTensor(env, b, speedShape)
                    }
                }
            }

            result = session.run(inputMap)
            val audioTensor = result.get(0) as? OnnxTensor ?: return null
            val samples = extractFloatSamples(audioTensor) ?: return null
            if (samples.isEmpty()) return null

            // Safe peak clamp / mild gain guard
            var maxAmp = 0f
            for (s in samples) {
                val a = abs(s)
                if (a > maxAmp) maxAmp = a
            }
            val gain = if (maxAmp > 1.0f) (0.95f / maxAmp) else 1.0f
            if (gain != 1.0f) {
                for (i in samples.indices) {
                    samples[i] = (samples[i] * gain).coerceIn(-1f, 1f)
                }
            }
            return samples
        } finally {
            inputMap.values.forEach { runCatching { it.close() } }
            runCatching { result?.close() }
        }
    }

    private fun extractFloatSamples(tensor: OnnxTensor): FloatArray? {
        runCatching {
            val fb = tensor.floatBuffer
            if (fb != null && fb.remaining() > 0) {
                val arr = FloatArray(fb.remaining())
                fb.get(arr)
                return arr
            }
        }
        return runCatching {
            when (val v = tensor.value) {
                is FloatArray -> v
                is Array<*> -> {
                    val first = v.firstOrNull()
                    when (first) {
                        is FloatArray -> first
                        is Array<*> -> first.firstOrNull() as? FloatArray
                        else -> null
                    }
                }
                else -> null
            }
        }.getOrNull()
    }

    private fun playSamples(samples: FloatArray, sampleRate: Int) {
        if (samples.isEmpty()) return
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_FLOAT
        )
        val bufSize = if (minBuf > 0) minBuf * 4 else 16384
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (t: Throwable) {
            Log.e(tag, "Failed building AudioTrack: ${t.message}", t)
            return
        }
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            return
        }
        activeAudioTrack = track
        try {
            track.play()
            var offset = 0
            val chunkSize = 2048
            while (offset < samples.size) {
                if (track.playState != AudioTrack.PLAYSTATE_PLAYING) break
                val toWrite = minOf(chunkSize, samples.size - offset)
                val written = track.write(samples, offset, toWrite, AudioTrack.WRITE_BLOCKING)
                if (written <= 0) break
                offset += written
            }
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                val remaining = samples.size - track.playbackHeadPosition
                if (remaining > 0) {
                    val drainMs = ((remaining.toDouble() / sampleRate) * 1000).toLong().coerceIn(30L, 400L)
                    Thread.sleep(drainMs)
                }
            }
        } catch (_: InterruptedException) {
            // Stopped cleanly
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
            if (activeAudioTrack == track) activeAudioTrack = null
        }
    }

    private fun stopActiveTrack() {
        runCatching {
            activeAudioTrack?.let { track ->
                if (track.state == AudioTrack.STATE_INITIALIZED) {
                    track.pause()
                    track.flush()
                    track.stop()
                }
            }
        }
    }

    fun stop() {
        stopActiveTrack()
    }

    fun unload() {
        stopActiveTrack()
        runCatching { session?.close() }
        session = null
        loadedModelPath = null
        vocab = emptyMap()
    }

    fun release() {
        unload()
    }
}
