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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Direct ONNX Runtime engine for Kokoro-82M.
 *
 * Features:
 *  - Multi-voice L2-renormalized style blending via the model's `style` input tensor.
 *  - Producer-consumer streaming: chunk N+1 synthesizes while chunk N plays on a single
 *    continuous AudioTrack (eliminating inter-chunk stop/recreate/drain gaps).
 *  - Punctuation silence-cap trimming via `KokoroSilenceTrimmer`.
 *  - Non-blocking `warmUp()` for overlay startup.
 */
class KokoroOnnxEngine(private val context: Context) {

    private val tag = "KokoroOnnxEngine"
    private val synthesisMutex = Mutex()
    private val loadMutex = Mutex()

    private var ortEnv: OrtEnvironment? = null
    private var session: OrtSession? = null
    private var loadedModelPath: String? = null
    private var vocab: Map<String, Int> = emptyMap()
    @Volatile
    private var activeAudioTrack: AudioTrack? = null

    data class Timings(
        val modelLoadMs: Long,
        val modelWasCached: Boolean,
        val firstAudioLatencyMs: Long,
        val g2pMs: Long,
        val synthesisMs: Long,
        val audioDurationMs: Long,
        val rtf: Float,
        val chunkCount: Int,
        val ipaPreview: String,
        val activeInputsSummary: String
    )

    private data class SynthesizedChunk(
        val samples: FloatArray,
        val totalG2pMs: Long,
        val totalSynthMs: Long,
        val totalSamples: Long,
        val ipaSoFar: String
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

    /**
     * Preloads the ONNX session and vocab on Dispatchers.IO without blocking UI or mic capture.
     */
    suspend fun warmUp(modelFile: File, configFile: File) = withContext(Dispatchers.IO) {
        if (!modelFile.exists() || !configFile.exists()) return@withContext
        val env = ortEnv ?: return@withContext
        runCatching {
            ensureSessionLoaded(env, modelFile, configFile)
        }.onFailure { err ->
            Log.w(tag, "Kokoro warm-up skipped/failed: ${err.message}")
        }
    }

    private suspend fun ensureSessionLoaded(
        env: OrtEnvironment,
        modelFile: File,
        configFile: File
    ): Triple<OrtSession, Long, Boolean> = loadMutex.withLock {
        val start = SystemClock.elapsedRealtime()
        val cached = loadedModelPath == modelFile.absolutePath && session != null
        if (cached) {
            return@withLock Triple(session!!, 0L, true)
        }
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
        val elapsed = SystemClock.elapsedRealtime() - start
        Log.i(tag, "Loaded Kokoro model in ${elapsed}ms: inputs=${created.inputNames}, vocab=${loadedVocab.size}")
        Triple(created, elapsed, false)
    }

    suspend fun speak(
        text: String,
        recipe: KokoroRecipe,
        modelFile: File,
        voicesFile: File,
        configFile: File,
        pauseScale: Float = KokoroSilenceTrimmer.DEFAULT_PAUSE_SCALE,
        onStart: () -> Unit = {},
        onTimings: (Timings) -> Unit = {},
        onDone: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val n = recipe.normalized()
        val alpha = n.blendPercent / 100f
        val voices = if (alpha <= 0f) {
            listOf(KokoroVoiceWeight(n.voiceA, 1f))
        } else if (alpha >= 1f) {
            listOf(KokoroVoiceWeight(n.voiceB, 1f))
        } else {
            listOf(
                KokoroVoiceWeight(n.voiceA, 1f - alpha),
                KokoroVoiceWeight(n.voiceB, alpha)
            )
        }
        speakBlend(
            text = text,
            blend = SavedKokoroBlend(
                id = "adhoc",
                name = "Audition",
                voices = voices,
                speed = n.speed,
                pauseScale = pauseScale
            ),
            modelFile = modelFile,
            voicesFile = voicesFile,
            configFile = configFile,
            onStart = onStart,
            onTimings = onTimings,
            onDone = onDone,
            onError = onError
        )
    }

    suspend fun speakBlend(
        text: String,
        blend: SavedKokoroBlend,
        modelFile: File,
        voicesFile: File,
        configFile: File,
        onStart: () -> Unit = {},
        onTimings: (Timings) -> Unit = {},
        onDone: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        stopActiveTrack()
        val normalizedBlend = blend.normalized()
        val requestStartMs = SystemClock.elapsedRealtime()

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

                val chunks = KokoroSentenceChunker.chunkWithPauses(text)
                if (chunks.isEmpty()) {
                    withContext(NonCancellable + Dispatchers.Main) { onDone() }
                    return@withLock
                }

                withContext(NonCancellable + Dispatchers.Main) { onStart() }

                val (activeSession, modelLoadMs, wasCached) = try {
                    ensureSessionLoaded(env, modelFile, configFile)
                } catch (t: Throwable) {
                    Log.e(tag, "Failed loading Kokoro model: ${t.message}", t)
                    withContext(NonCancellable + Dispatchers.Main) {
                        onError("Model load failed: ${t.message}")
                        onDone()
                    }
                    return@withLock
                }
                val inputsSummary = activeSession.inputNames.joinToString(", ")

                var firstAudioLatencyMs = -1L
                var lastTimings: Timings? = null
                val track = buildAudioTrack(KokoroCatalog.SAMPLE_RATE)
                if (track == null) {
                    withContext(NonCancellable + Dispatchers.Main) {
                        onError("AudioTrack failed to initialize.")
                        onDone()
                    }
                    return@withLock
                }
                activeAudioTrack = track

                try {
                    // Load voice arrays once per speak call
                    val loadedVoices = normalizedBlend.voices.map { vw ->
                        vw.weight to KokoroVoicesParser.loadVoiceArray(voicesFile, vw.voiceId)
                    }

                    val pcmChannel = Channel<SynthesizedChunk>(capacity = 2)

                    coroutineScope {
                        // Producer: synthesize chunk N+1 while consumer plays chunk N
                        val producer = launch(Dispatchers.IO) {
                            var totalG2pMs = 0L
                            var totalSynthMs = 0L
                            var totalSamples = 0L
                            val ipaParts = ArrayList<String>(chunks.size)
                            try {
                                for (chunk in chunks) {
                                    ensureActive()

                                    val g2pStart = SystemClock.elapsedRealtime()
                                    val g2p = KokoroG2P.textToTokenIds(chunk.text, vocab)
                                    totalG2pMs += SystemClock.elapsedRealtime() - g2pStart
                                    ipaParts.add(g2p.ipaPreview)

                                    val tokens = g2p.tokenIds
                                    if (tokens.size <= 2) continue

                                    val phonemeLen = (tokens.size - 2).coerceAtLeast(0)
                                    val styleVectors = loadedVoices.map { (_, arr) ->
                                        arr.styleVectorForTokenCount(phonemeLen)
                                    }
                                    val weights = loadedVoices.map { (w, _) -> w }
                                    val blendedStyle = KokoroMath.blendWeightedStyleVectors(styleVectors, weights)

                                    val synthStart = SystemClock.elapsedRealtime()
                                    val rawAudio = runInference(
                                        env = env,
                                        session = activeSession,
                                        tokens = tokens,
                                        styleVector = blendedStyle,
                                        speed = normalizedBlend.speed
                                    )
                                    totalSynthMs += SystemClock.elapsedRealtime() - synthStart

                                    if (rawAudio != null && rawAudio.isNotEmpty()) {
                                        val trimmed = KokoroSilenceTrimmer.trim(
                                            samples = rawAudio,
                                            sampleRate = KokoroCatalog.SAMPLE_RATE,
                                            trailingPauseKind = chunk.pauseKind,
                                            pauseScale = normalizedBlend.pauseScale
                                        )
                                        totalSamples += trimmed.size.toLong()
                                        pcmChannel.send(
                                            SynthesizedChunk(
                                                samples = trimmed,
                                                totalG2pMs = totalG2pMs,
                                                totalSynthMs = totalSynthMs,
                                                totalSamples = totalSamples,
                                                ipaSoFar = ipaParts.joinToString(" | ")
                                            )
                                        )
                                    }
                                }
                            } finally {
                                pcmChannel.close()
                            }
                        }

                        // Consumer: write chunks immediately to one continuous AudioTrack
                        var startedTrack = false
                        var writtenTotal = 0L
                        try {
                            for (item in pcmChannel) {
                                ensureActive()
                                if (!startedTrack) {
                                    track.play()
                                    startedTrack = true
                                    firstAudioLatencyMs = SystemClock.elapsedRealtime() - requestStartMs
                                    Log.i(tag, "First audio latency: ${firstAudioLatencyMs}ms (cached=$wasCached)")
                                }
                                writeSamplesStreaming(track, item.samples)
                                writtenTotal += item.samples.size.toLong()

                                val audioDurationMs = ((item.totalSamples * 1000L) / KokoroCatalog.SAMPLE_RATE).coerceAtLeast(1L)
                                val t = Timings(
                                    modelLoadMs = modelLoadMs,
                                    modelWasCached = wasCached,
                                    firstAudioLatencyMs = firstAudioLatencyMs.coerceAtLeast(0L),
                                    g2pMs = item.totalG2pMs,
                                    synthesisMs = item.totalSynthMs,
                                    audioDurationMs = audioDurationMs,
                                    rtf = item.totalSynthMs.toFloat() / audioDurationMs.toFloat(),
                                    chunkCount = chunks.size,
                                    ipaPreview = item.ipaSoFar,
                                    activeInputsSummary = inputsSummary
                                )
                                lastTimings = t
                                withContext(NonCancellable + Dispatchers.Main) { onTimings(t) }
                            }

                            if (startedTrack && track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                                val remaining = writtenTotal - track.playbackHeadPosition.toLong()
                                if (remaining > 0L) {
                                    val drainMs = ((remaining.toDouble() / KokoroCatalog.SAMPLE_RATE) * 1000.0)
                                        .toLong()
                                        .coerceIn(20L, 450L)
                                    Thread.sleep(drainMs)
                                }
                            }
                        } finally {
                            producer.cancel()
                        }
                    }

                    lastTimings?.let { t ->
                        withContext(NonCancellable + Dispatchers.Main) { onTimings(t) }
                    }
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
                    runCatching { track.stop() }
                    runCatching { track.release() }
                    if (activeAudioTrack == track) activeAudioTrack = null
                    withContext(NonCancellable + Dispatchers.Main) { onDone() }
                }
            }
        }
    }

    private fun loadVocab(session: OrtSession, configFile: File): Map<String, Int> {
        val embedded = runCatching { session.metadata.customMetadata["vocab"] }.getOrNull()
        if (!embedded.isNullOrBlank()) {
            val parsed = parseVocabJson(embedded)
            if (parsed.isNotEmpty()) return parsed
        }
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
            val tokBuf = ByteBuffer.allocateDirect(tokens.size * 8)
                .order(ByteOrder.nativeOrder())
                .asLongBuffer()
            tokBuf.put(tokens)
            tokBuf.position(0)
            inputMap[tokenInputName] = OnnxTensor.createTensor(env, tokBuf, longArrayOf(1L, tokens.size.toLong()))

            val styleInfo = session.inputInfo[styleInputName]?.info as? TensorInfo
            val styleRank = styleInfo?.shape?.size ?: 2
            val styleShape = if (styleRank == 1) longArrayOf(styleVector.size.toLong()) else longArrayOf(1L, styleVector.size.toLong())
            val styleBuf = ByteBuffer.allocateDirect(styleVector.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
            styleBuf.put(styleVector)
            styleBuf.position(0)
            inputMap[styleInputName] = OnnxTensor.createTensor(env, styleBuf, styleShape)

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

    private fun buildAudioTrack(sampleRate: Int): AudioTrack? {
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
            return null
        }
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            return null
        }
        return track
    }

    private fun writeSamplesStreaming(track: AudioTrack, samples: FloatArray) {
        var offset = 0
        val chunkSize = 2048
        while (offset < samples.size) {
            if (track.playState != AudioTrack.PLAYSTATE_PLAYING) break
            val toWrite = minOf(chunkSize, samples.size - offset)
            val written = track.write(samples, offset, toWrite, AudioTrack.WRITE_BLOCKING)
            if (written <= 0) break
            offset += written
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
