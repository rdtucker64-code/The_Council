package com.dmgallery.campfire

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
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
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * On-device Piper neural Text-to-Speech inference engine using ONNX Runtime.
 * Runs Piper VITS models (e.g. en_US-lessac-medium.onnx, en_US-ryan-medium.onnx)
 * directly on device CPU/NPU with real-time AudioTrack PCM streaming.
 */
class PiperOnnxEngine(private val context: Context) {

    private val tag = "PiperOnnxEngine"

    private var ortEnv: OrtEnvironment? = null
    private var currentSession: OrtSession? = null
    private var currentModelPath: String? = null
    private var currentConfig: PiperConfig? = null
    private var activeAudioTrack: AudioTrack? = null
    /**
     * Monotonic request counter. Every speak() claims a new generation and every stop()
     * bumps it, so any older in-flight request sees itself as stale and exits immediately.
     * This replaces the old shared boolean flag, which could be reset by a new request
     * while an old one was still running (causing replays to be swallowed).
     */
    private val synthesisMutex = Mutex()

    data class PiperConfig(
        val sampleRate: Int = 22050,
        val noiseScale: Float = 0.667f,
        val lengthScale: Float = 1.0f,
        val noiseW: Float = 0.8f,
        val phonemeIdMap: Map<String, LongArray> = emptyMap(),
        val numSpeakers: Int = 1
    )

    init {
        try {
            ortEnv = OrtEnvironment.getEnvironment()
            Log.i(tag, "ONNX Runtime environment initialized successfully")
        } catch (t: Throwable) {
            Log.e(tag, "Failed to initialize OrtEnvironment: ${t.message}", t)
        }
    }

    private fun loadConfig(modelFile: File, configFile: File): PiperConfig {
        if (!configFile.exists() || configFile.length() == 0L) {
            tryDownloadJson(modelFile.name, configFile)
        }

        if (!configFile.exists() || configFile.length() == 0L) {
            Log.w(tag, "Config file not found for ${modelFile.name}, using default phoneme map")
            return getDefaultPiperConfig()
        }

        return try {
            val json = JSONObject(configFile.readText())
            val audioObj = json.optJSONObject("audio")
            val sampleRate = audioObj?.optInt("sample_rate", 22050) ?: 22050

            val inferenceObj = json.optJSONObject("inference")
            val noiseScale = inferenceObj?.optDouble("noise_scale", 0.667)?.toFloat() ?: 0.667f
            val lengthScale = inferenceObj?.optDouble("length_scale", 1.0)?.toFloat() ?: 1.0f
            val noiseW = inferenceObj?.optDouble("noise_w", 0.8)?.toFloat() ?: 0.8f
            val numSpeakers = json.optInt("num_speakers", 1)

            val idMapObj = json.optJSONObject("phoneme_id_map")
            val map = mutableMapOf<String, LongArray>()
            if (idMapObj != null) {
                val keys = idMapObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val arr = idMapObj.getJSONArray(k)
                    val longs = LongArray(arr.length()) { i -> arr.getLong(i) }
                    map[k] = longs
                }
            }

            // Guarantee essential phoneme aliases for Piper neural models
            val gIpa = map["ɡ"] ?: map["g"] ?: longArrayOf(66L)
            map["g"] = gIpa
            map["ɡ"] = gIpa

            val rIpa = map["ɹ"] ?: map["r"] ?: longArrayOf(88L)
            map["ɹ"] = rIpa
            map["r"] = rIpa

            if (!map.containsKey("θ")) map["θ"] = longArrayOf(126L)
            if (!map.containsKey("ð")) map["ð"] = longArrayOf(41L)
            if (!map.containsKey("ʃ")) map["ʃ"] = longArrayOf(96L)
            if (!map.containsKey("ʒ")) map["ʒ"] = longArrayOf(108L)
            if (!map.containsKey("ŋ")) map["ŋ"] = longArrayOf(44L)
            if (!map.containsKey("ə")) map["ə"] = longArrayOf(59L)
            if (!map.containsKey("ɚ")) map["ɚ"] = longArrayOf(60L)
            if (!map.containsKey("ɜ")) map["ɜ"] = longArrayOf(62L)
            if (!map.containsKey("ɪ")) map["ɪ"] = longArrayOf(74L)
            if (!map.containsKey("ɛ")) map["ɛ"] = longArrayOf(61L)
            if (!map.containsKey("ʊ")) map["ʊ"] = longArrayOf(100L)
            if (!map.containsKey("ʌ")) map["ʌ"] = longArrayOf(102L)
            if (!map.containsKey("æ")) map["æ"] = longArrayOf(39L)
            if (!map.containsKey("ɑ")) map["ɑ"] = longArrayOf(51L)
            if (!map.containsKey("ɔ")) map["ɔ"] = longArrayOf(54L)
            if (!map.containsKey("o")) map["o"] = longArrayOf(27L)
            if (!map.containsKey("i")) map["i"] = longArrayOf(21L)
            if (!map.containsKey("u")) map["u"] = longArrayOf(33L)
            if (!map.containsKey("ː")) map["ː"] = longArrayOf(122L)
            if (!map.containsKey(":")) map[":"] = longArrayOf(122L)
            if (!map.containsKey("ˈ")) map["ˈ"] = longArrayOf(120L)
            if (!map.containsKey("ˌ")) map["ˌ"] = longArrayOf(121L)
            if (!map.containsKey("ʤ")) map["ʤ"] = longArrayOf(17L, 108L)
            if (!map.containsKey("ʧ")) map["ʧ"] = longArrayOf(32L, 96L)

            PiperConfig(
                sampleRate = sampleRate,
                noiseScale = noiseScale,
                lengthScale = lengthScale,
                noiseW = noiseW,
                phonemeIdMap = map,
                numSpeakers = numSpeakers
            )
        } catch (t: Throwable) {
            Log.e(tag, "Failed parsing config ${configFile.name}: ${t.message}", t)
            getDefaultPiperConfig()
        }
    }

    private fun tryDownloadJson(modelFileName: String, targetFile: File) {
        val baseName = modelFileName.removeSuffix(".onnx")
        val isGb = baseName.startsWith("en_GB-")
        val locale = if (isGb) "en_GB" else "en_US"
        val lang = "en"
        val quality = when {
            baseName.endsWith("-low") -> "low"
            baseName.endsWith("-high") -> "high"
            else -> "medium"
        }
        val voiceName = baseName.removePrefix("$locale-").removeSuffix("-$quality")
        var currentUrl = "https://huggingface.co/rhasspy/piper-voices/resolve/main/$lang/$locale/$voiceName/$quality/$baseName.onnx.json"
        if (targetFile.exists() && targetFile.length() == 0L) {
            targetFile.delete()
        }

        var redirects = 0
        while (redirects < 10) {
            try {
                Log.i(tag, "Downloading companion config from $currentUrl (redirect #$redirects)")
                val conn = URL(currentUrl).openConnection() as HttpURLConnection
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 10000
                conn.readTimeout = 10000
                conn.setRequestProperty("User-Agent", "CampfireVoiceEngine/1.0")
                conn.setRequestProperty("Accept", "*/*")

                val responseCode = conn.responseCode
                if (responseCode in 300..399) {
                    val location = conn.getHeaderField("Location")
                    if (location != null) {
                        currentUrl = if (location.startsWith("http://", ignoreCase = true) || location.startsWith("https://", ignoreCase = true)) {
                            location
                        } else {
                            URL(URL(currentUrl), location).toString()
                        }
                        redirects++
                        conn.disconnect()
                        continue
                    }
                }

                if (responseCode in 200..299) {
                    targetFile.parentFile?.mkdirs()
                    conn.inputStream.use { input ->
                        FileOutputStream(targetFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                    Log.i(tag, "Companion JSON config downloaded (${targetFile.length()} bytes)")
                } else {
                    Log.w(tag, "HTTP $responseCode downloading companion config from $currentUrl")
                }
                conn.disconnect()
                break
            } catch (e: Exception) {
                Log.w(tag, "Failed downloading companion config from $currentUrl: ${e.message}")
                break
            }
        }
    }

    private fun getDefaultPiperConfig(): PiperConfig {
        // Authentic Rhasspy Piper eSpeak-ng phoneme ID map
        val map = mutableMapOf<String, LongArray>()
        map["_"] = longArrayOf(0L)
        map["^"] = longArrayOf(1L)
        map["$"] = longArrayOf(2L)
        map[" "] = longArrayOf(3L)
        map["!"] = longArrayOf(4L)
        map["'"] = longArrayOf(5L)
        map["("] = longArrayOf(6L)
        map[")"] = longArrayOf(7L)
        map[","] = longArrayOf(8L)
        map["-"] = longArrayOf(9L)
        map["."] = longArrayOf(10L)
        map[":"] = longArrayOf(11L)
        map[";"] = longArrayOf(12L)
        map["?"] = longArrayOf(13L)

        // Lowercase Latin alphabet (Note: ASCII 'g' is intentionally missing in Piper; IPA 'ɡ' is 66L)
        map["a"] = longArrayOf(14L)
        map["b"] = longArrayOf(15L)
        map["c"] = longArrayOf(16L)
        map["d"] = longArrayOf(17L)
        map["e"] = longArrayOf(18L)
        map["f"] = longArrayOf(19L)
        map["h"] = longArrayOf(20L)
        map["i"] = longArrayOf(21L)
        map["j"] = longArrayOf(22L)
        map["k"] = longArrayOf(23L)
        map["l"] = longArrayOf(24L)
        map["m"] = longArrayOf(25L)
        map["n"] = longArrayOf(26L)
        map["o"] = longArrayOf(27L)
        map["p"] = longArrayOf(28L)
        map["q"] = longArrayOf(29L)
        map["r"] = longArrayOf(30L)
        map["s"] = longArrayOf(31L)
        map["t"] = longArrayOf(32L)
        map["u"] = longArrayOf(33L)
        map["v"] = longArrayOf(34L)
        map["w"] = longArrayOf(35L)
        map["x"] = longArrayOf(36L)
        map["y"] = longArrayOf(37L)
        map["z"] = longArrayOf(38L)

        // Essential IPA symbols
        map["æ"] = longArrayOf(39L)
        map["ç"] = longArrayOf(40L)
        map["ð"] = longArrayOf(41L)
        map["ø"] = longArrayOf(42L)
        map["ħ"] = longArrayOf(43L)
        map["ŋ"] = longArrayOf(44L)
        map["œ"] = longArrayOf(45L)
        map["ɐ"] = longArrayOf(50L)
        map["ɑ"] = longArrayOf(51L)
        map["ɒ"] = longArrayOf(52L)
        map["ɓ"] = longArrayOf(53L)
        map["ɔ"] = longArrayOf(54L)
        map["ɕ"] = longArrayOf(55L)
        map["ɖ"] = longArrayOf(56L)
        map["ɗ"] = longArrayOf(57L)
        map["ɘ"] = longArrayOf(58L)
        map["ə"] = longArrayOf(59L)
        map["ɚ"] = longArrayOf(60L)
        map["ɛ"] = longArrayOf(61L)
        map["ɜ"] = longArrayOf(62L)
        map["ɞ"] = longArrayOf(63L)
        map["ɟ"] = longArrayOf(64L)
        map["ɠ"] = longArrayOf(65L)
        map["ɡ"] = longArrayOf(66L) // IPA voiced velar plosive
        map["g"] = longArrayOf(66L) // Alias ASCII 'g' to IPA 'ɡ'
        map["ɢ"] = longArrayOf(67L)
        map["ɣ"] = longArrayOf(68L)
        map["ɤ"] = longArrayOf(69L)
        map["ɥ"] = longArrayOf(70L)
        map["ɦ"] = longArrayOf(71L)
        map["ɧ"] = longArrayOf(72L)
        map["ɨ"] = longArrayOf(73L)
        map["ɪ"] = longArrayOf(74L)
        map["ɫ"] = longArrayOf(75L)
        map["ɬ"] = longArrayOf(76L)
        map["ɭ"] = longArrayOf(77L)
        map["ɮ"] = longArrayOf(78L)
        map["ɯ"] = longArrayOf(79L)
        map["ɰ"] = longArrayOf(80L)
        map["ɱ"] = longArrayOf(81L)
        map["ɲ"] = longArrayOf(82L)
        map["ɳ"] = longArrayOf(83L)
        map["ɴ"] = longArrayOf(84L)
        map["ɵ"] = longArrayOf(85L)
        map["ɶ"] = longArrayOf(86L)
        map["ɸ"] = longArrayOf(87L)
        map["ɹ"] = longArrayOf(88L) // English postalveolar approximant
        map["r"] = longArrayOf(88L) // Alias ASCII 'r' to 'ɹ'
        map["ɺ"] = longArrayOf(89L)
        map["ɻ"] = longArrayOf(90L)
        map["ɽ"] = longArrayOf(91L)
        map["ɾ"] = longArrayOf(92L)
        map["ʀ"] = longArrayOf(93L)
        map["ʁ"] = longArrayOf(94L)
        map["ʂ"] = longArrayOf(95L)
        map["ʃ"] = longArrayOf(96L)
        map["ʄ"] = longArrayOf(97L)
        map["ʈ"] = longArrayOf(98L)
        map["ʉ"] = longArrayOf(99L)
        map["ʊ"] = longArrayOf(100L)
        map["ʋ"] = longArrayOf(101L)
        map["ʌ"] = longArrayOf(102L)
        map["ʍ"] = longArrayOf(103L)
        map["ʎ"] = longArrayOf(104L)
        map["ʏ"] = longArrayOf(105L)
        map["ʐ"] = longArrayOf(106L)
        map["ʑ"] = longArrayOf(107L)
        map["ʒ"] = longArrayOf(108L)
        map["ʔ"] = longArrayOf(109L)
        map["ˈ"] = longArrayOf(120L) // Primary stress
        map["ˌ"] = longArrayOf(121L) // Secondary stress
        map["ː"] = longArrayOf(122L) // Length mark (essential for long vowels: ee, oo, etc.)
        map[":"] = longArrayOf(122L) // Length mark fallback
        map["ˑ"] = longArrayOf(123L) // Half-length mark
        map["˞"] = longArrayOf(124L) // Rhotacization
        map["β"] = longArrayOf(125L)
        map["θ"] = longArrayOf(126L) // Theta 'th'
        map["χ"] = longArrayOf(127L)
        map["ᵻ"] = longArrayOf(128L)
        map["ⱱ"] = longArrayOf(129L)

        // Digits 0-9
        map["0"] = longArrayOf(130L)
        map["1"] = longArrayOf(131L)
        map["2"] = longArrayOf(132L)
        map["3"] = longArrayOf(133L)
        map["4"] = longArrayOf(134L)
        map["5"] = longArrayOf(135L)
        map["6"] = longArrayOf(136L)
        map["7"] = longArrayOf(137L)
        map["8"] = longArrayOf(138L)
        map["9"] = longArrayOf(139L)

        return PiperConfig(
            sampleRate = 22050,
            noiseScale = 0.667f,
            lengthScale = 1.0f,
            noiseW = 0.8f,
            phonemeIdMap = map,
            numSpeakers = 1
        )
    }

    fun textToTokenIds(text: String, config: PiperConfig): LongArray {
        val map = config.phonemeIdMap
        val padId = map["_"] ?: longArrayOf(0L)
        val bosId = map["^"] ?: longArrayOf(1L)
        val eosId = map["$"] ?: longArrayOf(2L)
        val spaceId = map[" "] ?: longArrayOf(3L)

        val result = mutableListOf<Long>()

        // 1. Beginning of sequence + pad
        bosId.forEach { result.add(it) }
        padId.forEach { result.add(it) }

        // Clean & normalize text into words / punctuation and phonemize with G2P
        val normalized = PiperG2P.normalizeText(text)
        val tokens = PiperG2P.tokenizeToIpa(normalized)

        for (item in tokens) {
            when {
                item == " " -> {
                    spaceId.forEach { result.add(it) }
                    padId.forEach { result.add(it) }
                }
                map.containsKey(item) -> {
                    map[item]?.forEach { result.add(it) }
                    padId.forEach { result.add(it) }
                }
                else -> {
                    var i = 0
                    while (i < item.length) {
                        var matched = false
                        for (len in 2 downTo 1) {
                            if (i + len <= item.length) {
                                val sub = item.substring(i, i + len)
                                val ids = map[sub]
                                if (ids != null && ids.isNotEmpty()) {
                                    ids.forEach { result.add(it) }
                                    padId.forEach { result.add(it) }
                                    i += len
                                    matched = true
                                    break
                                }
                            }
                        }
                        if (!matched) {
                            val ch = item[i].toString()
                            val fallbackIds = when (ch) {
                                "ɹ", "r" -> map["ɹ"] ?: map["r"] ?: longArrayOf(88L)
                                "ɡ", "g" -> map["ɡ"] ?: map["g"] ?: longArrayOf(66L)
                                "ə" -> map["ə"] ?: longArrayOf(59L)
                                "ɚ" -> map["ɚ"] ?: longArrayOf(60L)
                                "ɜ" -> map["ɜ"] ?: longArrayOf(62L)
                                "ɛ" -> map["ɛ"] ?: longArrayOf(61L)
                                "ɪ" -> map["ɪ"] ?: longArrayOf(74L)
                                "i" -> map["i"] ?: longArrayOf(21L)
                                "u" -> map["u"] ?: longArrayOf(33L)
                                "o" -> map["o"] ?: longArrayOf(27L)
                                "æ" -> map["æ"] ?: longArrayOf(39L)
                                "ɑ" -> map["ɑ"] ?: longArrayOf(51L)
                                "ɔ" -> map["ɔ"] ?: longArrayOf(54L)
                                "ʌ" -> map["ʌ"] ?: longArrayOf(102L)
                                "ʊ" -> map["ʊ"] ?: longArrayOf(100L)
                                "θ" -> map["θ"] ?: longArrayOf(126L)
                                "ð" -> map["ð"] ?: longArrayOf(41L)
                                "ʃ" -> map["ʃ"] ?: longArrayOf(96L)
                                "ʒ" -> map["ʒ"] ?: longArrayOf(108L)
                                "ŋ" -> map["ŋ"] ?: longArrayOf(44L)
                                "ʤ" -> map["ʤ"] ?: longArrayOf(17L, 108L)
                                "ʧ" -> map["ʧ"] ?: longArrayOf(32L, 96L)
                                "ː", ":" -> map["ː"] ?: map[":"] ?: longArrayOf(122L)
                                "ˈ" -> map["ˈ"] ?: longArrayOf(120L)
                                "ˌ" -> map["ˌ"] ?: longArrayOf(121L)
                                else -> map[ch] ?: map[ch.lowercase()]
                            }
                            if (fallbackIds != null && fallbackIds.isNotEmpty()) {
                                fallbackIds.forEach { result.add(it) }
                                padId.forEach { result.add(it) }
                            }
                            i++
                        }
                    }
                }
            }
        }

        // End of sequence + pad
        eosId.forEach { result.add(it) }
        padId.forEach { result.add(it) }

        return result.toLongArray()
    }

    private fun synthesizeSentence(
        tokens: LongArray,
        session: OrtSession,
        env: OrtEnvironment,
        config: PiperConfig
    ): FloatArray? {
        if (tokens.isEmpty()) return null

        // Direct LongBuffer for tokens: shape [1, tokens.size]
        val inputBuf = ByteBuffer.allocateDirect(tokens.size * 8)
            .order(ByteOrder.nativeOrder())
            .asLongBuffer()
        inputBuf.put(tokens)
        inputBuf.position(0)
        val inputTensor = OnnxTensor.createTensor(env, inputBuf, longArrayOf(1L, tokens.size.toLong()))

        // Direct LongBuffer for input_lengths: shape [1]
        val lenBuf = ByteBuffer.allocateDirect(8)
            .order(ByteOrder.nativeOrder())
            .asLongBuffer()
        lenBuf.put(tokens.size.toLong())
        lenBuf.position(0)
        val inputLengthsTensor = OnnxTensor.createTensor(env, lenBuf, longArrayOf(1L))

        // Direct FloatBuffer for scales: shape [3]
        val scales = floatArrayOf(config.noiseScale, config.lengthScale, config.noiseW)
        val scalesBuf = ByteBuffer.allocateDirect(3 * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        scalesBuf.put(scales)
        scalesBuf.position(0)
        val scalesTensor = OnnxTensor.createTensor(env, scalesBuf, longArrayOf(3L))

        // Direct LongBuffer for sid (if model has sid input): shape [1]
        val sidTensor = if (session.inputNames.contains("sid")) {
            val sidBuf = ByteBuffer.allocateDirect(8)
                .order(ByteOrder.nativeOrder())
                .asLongBuffer()
            sidBuf.put(0L)
            sidBuf.position(0)
            OnnxTensor.createTensor(env, sidBuf, longArrayOf(1L))
        } else null

        val inputMap = mutableMapOf<String, OnnxTensor>(
            "input" to inputTensor,
            "input_lengths" to inputLengthsTensor,
            "scales" to scalesTensor
        )
        if (sidTensor != null) {
            inputMap["sid"] = sidTensor
        }

        var result: OrtSession.Result? = null
        try {
            result = session.run(inputMap)
            val outputTensor = result.get(0) as? OnnxTensor
            if (outputTensor == null) {
                Log.e(tag, "Output tensor was null")
                return null
            }

            var samples: FloatArray? = null

            // Method 1: direct FloatBuffer
            try {
                val fb = outputTensor.floatBuffer
                if (fb != null && fb.remaining() > 0) {
                    val arr = FloatArray(fb.remaining())
                    fb.get(arr)
                    samples = arr
                }
            } catch (e: Exception) {
                Log.w(tag, "floatBuffer read failed: ${e.message}")
            }

            // Method 2: multidimensional value extraction fallback
            if (samples == null) {
                try {
                    when (val v = outputTensor.value) {
                        is Array<*> -> {
                            val first = v.firstOrNull()
                            when (first) {
                                is Array<*> -> samples = first.firstOrNull() as? FloatArray
                                is FloatArray -> samples = first
                            }
                        }
                        is FloatArray -> samples = v
                    }
                } catch (e: Exception) {
                    Log.e(tag, "Array read failed: ${e.message}")
                }
            }

            if (samples == null || samples.isEmpty()) {
                Log.e(tag, "Extracted samples empty")
                return null
            }

            // Volume normalization & safe float clamping
            var maxAmp = 0f
            for (s in samples) {
                val abs = Math.abs(s)
                if (abs > maxAmp) maxAmp = abs
            }
            val gain = if (maxAmp > 0f && maxAmp < 0.5f) (0.85f / maxAmp) else 1.0f

            for (idx in samples.indices) {
                samples[idx] = (samples[idx] * gain).coerceIn(-1.0f, 1.0f)
            }

            return samples
        } catch (t: Throwable) {
            Log.e(tag, "ONNX synthesis error: ${t.message}", t)
            try { currentSession?.close() } catch (_: Exception) {}
            currentSession = null
            currentModelPath = null
            throw t
        } finally {
            try { inputTensor.close() } catch (_: Exception) {}
            try { inputLengthsTensor.close() } catch (_: Exception) {}
            try { scalesTensor.close() } catch (_: Exception) {}
            try { sidTensor?.close() } catch (_: Exception) {}
            try { result?.close() } catch (_: Exception) {}
        }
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
            Log.e(tag, "AudioTrack was not initialized (state=${track.state})")
            try { track.release() } catch (_: Exception) {}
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
                    val drainMs = ((remaining.toDouble() / sampleRate) * 1000).toLong().coerceIn(30L, 350L)
                    Thread.sleep(drainMs)
                }
            }
        } catch (t: Throwable) {
            Log.e(tag, "AudioTrack playback error: ${t.message}", t)
        } finally {
            try { track.stop() } catch (_: Exception) {}
            try { track.release() } catch (_: Exception) {}
            if (activeAudioTrack == track) {
                activeAudioTrack = null
            }
        }
    }

    suspend fun speak(
        text: String,
        modelFile: File,
        configFile: File,
        speed: Float = 1.0f,
        onStart: () -> Unit,
        onDone: () -> Unit,
        onError: (String) -> Unit
    ) {
        stopActiveTrack()

        withContext(Dispatchers.IO) {
            synthesisMutex.withLock {
                coroutineContext.ensureActive()

                val env = ortEnv
                if (env == null) {
                    withContext(NonCancellable + Dispatchers.Main) {
                        onError("ONNX Runtime is not available on this device")
                    }
                    return@withLock
                }

                if (!modelFile.exists() || modelFile.length() < 100_000L) {
                    withContext(NonCancellable + Dispatchers.Main) {
                        onError("Model file ${modelFile.name} not found or incomplete")
                    }
                    return@withLock
                }

                val session: OrtSession = try {
                    if (currentModelPath == modelFile.absolutePath && currentSession != null) {
                        currentSession!!
                    } else {
                        try { currentSession?.close() } catch (_: Exception) {}
                        val opts = OrtSession.SessionOptions().apply {
                            setIntraOpNumThreads(4)
                            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
                        }
                        val newSession = env.createSession(modelFile.absolutePath, opts)
                        currentSession = newSession
                        currentModelPath = modelFile.absolutePath
                        currentConfig = loadConfig(modelFile, configFile)
                        Log.i(tag, "Loaded Piper ONNX model: ${modelFile.name}")
                        newSession
                    }
                } catch (t: Throwable) {
                    Log.e(tag, "Failed loading Piper model ${modelFile.name}: ${t.message}", t)
                    withContext(NonCancellable + Dispatchers.Main) {
                        onError("Failed loading model ${modelFile.name}: ${t.message}")
                    }
                    return@withLock
                }

                val baseConfig = currentConfig ?: loadConfig(modelFile, configFile)
                val config = baseConfig.copy(lengthScale = baseConfig.lengthScale / speed.coerceIn(0.4f, 2.0f))

                val sentences = text.split(Regex("(?<=[.!?\\n])\\s+"))
                    .map { it.trim() }
                    .filter { it.isNotBlank() }

                if (sentences.isEmpty()) {
                    withContext(NonCancellable + Dispatchers.Main) { onDone() }
                    return@withLock
                }

                withContext(NonCancellable + Dispatchers.Main) { onStart() }

                try {
                    for (sentence in sentences) {
                        coroutineContext.ensureActive()
                        val tokens = textToTokenIds(sentence, config)
                        if (tokens.isEmpty()) continue
                        val audio = synthesizeSentence(tokens, session, env, config)
                        if (audio != null) {
                            coroutineContext.ensureActive()
                            playSamples(audio, config.sampleRate)
                        }
                    }
                } catch (t: Throwable) {
                    if (t is CancellationException) {
                        Log.i(tag, "Speech synthesis cancelled or superseded")
                    } else {
                        Log.e(tag, "Speech synthesis failed: ${t.message}", t)
                        withContext(NonCancellable + Dispatchers.Main) {
                            onError(t.message ?: "Speech synthesis error")
                        }
                    }
                } finally {
                    withContext(NonCancellable + Dispatchers.Main) { onDone() }
                }
            }
        }
    }

    private fun stopActiveTrack() {
        try {
            activeAudioTrack?.let { track ->
                if (track.state == AudioTrack.STATE_INITIALIZED) {
                    track.pause()
                    track.flush()
                    track.stop()
                }
            }
        } catch (_: Exception) {}
    }

    fun stop() {
        stopActiveTrack()
    }

    fun release() {
        stop()
        try {
            currentSession?.close()
        } catch (_: Exception) {}
        currentSession = null
        currentModelPath = null
    }
}
