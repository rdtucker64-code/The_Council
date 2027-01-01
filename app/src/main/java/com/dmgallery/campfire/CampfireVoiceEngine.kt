package com.dmgallery.campfire

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Pure JVM-testable state guard for hold-to-speak SpeechRecognizer sessions.
 * Prevents the async hot-mic race where releasing before onReadyForSpeech() left
 * the mic open and dumped ambient room/TV audio into the composer.
 */
class VoiceCaptureSessionGuard {
    private val counter = AtomicLong(0L)
    @Volatile
    private var activeToken: Long = 0L
    @Volatile
    private var readyToken: Long = 0L
    @Volatile
    private var stopRequestedForToken: Long = 0L

    val isRequested: Boolean
        get() = activeToken != 0L && stopRequestedForToken != activeToken

    val isReady: Boolean
        get() = activeToken != 0L && readyToken == activeToken

    val isActive: Boolean
        get() = activeToken != 0L

    @Synchronized
    fun beginSession(): Long {
        val token = counter.incrementAndGet()
        activeToken = token
        readyToken = 0L
        stopRequestedForToken = 0L
        return token
    }

    /**
     * Called when SpeechRecognizer fires onReadyForSpeech().
     * Returns false if this session was already cancelled or released before ready,
     * signaling the caller to immediately destroy the recognizer.
     */
    @Synchronized
    fun onReady(token: Long): Boolean {
        if (token != activeToken || stopRequestedForToken == token) {
            return false
        }
        readyToken = token
        return true
    }

    /**
     * Called when the user releases the hold-to-speak button.
     * Returns true ONLY if onReadyForSpeech() already fired (so SpeechRecognizer.stopListening()
     * should finalize speech); returns false if released before ready (caller MUST cancel/destroy
     * immediately so the mic never opens hot after release).
     */
    @Synchronized
    fun requestStop(): Boolean {
        val cur = activeToken
        if (cur == 0L) return false
        stopRequestedForToken = cur
        return if (readyToken == cur) {
            true
        } else {
            activeToken = 0L
            readyToken = 0L
            false
        }
    }

    @Synchronized
    fun cancel() {
        counter.incrementAndGet()
        activeToken = 0L
        readyToken = 0L
        stopRequestedForToken = 0L
    }

    @Synchronized
    fun isActiveToken(token: Long): Boolean = token != 0L && token == activeToken

    @Synchronized
    fun consumeResult(token: Long): Boolean {
        if (token == 0L || token != activeToken || readyToken != token) {
            return false
        }
        activeToken = 0L
        readyToken = 0L
        stopRequestedForToken = 0L
        return true
    }

    @Synchronized
    fun onTerminal(token: Long): Boolean {
        if (token == 0L || token != activeToken) return false
        activeToken = 0L
        readyToken = 0L
        stopRequestedForToken = 0L
        return true
    }
}

class CampfireVoiceEngine(private val context: Context) : TextToSpeech.OnInitListener {

    private val tag = "CampfireVoiceEngine"

    private var tts: TextToSpeech? = null
    private var speechRecognizer: SpeechRecognizer? = null
    val piperEngine = PiperOnnxEngine(context)
    val kokoroEngine = com.dmgallery.campfire.kokoro.KokoroOnnxEngine(context)
    val kokoroStore = com.dmgallery.campfire.kokoro.KokoroModelStore(context)
    val kokoroBlendStore = com.dmgallery.campfire.kokoro.KokoroBlendStore(context)
    private val coroutineScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var activeJob: kotlinx.coroutines.Job? = null
    @Volatile
    private var speakGeneration: Long = 0L
    @Volatile
    private var pendingOnFinished: (() -> Unit)? = null

    var isTtsReady by mutableStateOf(false)
        private set
    var isSpeaking by mutableStateOf(false)
        private set
    var currentlySpeakingText by mutableStateOf("")
        private set
    var isListening by mutableStateOf(false)
        private set
    var listeningRequested by mutableStateOf(false)
        private set
    val isCaptureActive: Boolean
        get() = listeningRequested || isListening
    internal val captureGuard = VoiceCaptureSessionGuard()
    var speechError by mutableStateOf<String?>(null)
        private set
    var ttsStatusMessage by mutableStateOf<String?>(null)
        private set
    var installedDeviceVoices by mutableStateOf<List<Voice>>(emptyList())
        private set

    init {
        tts = TextToSpeech(context.applicationContext, this)
        PiperG2P.init(context.applicationContext)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.US
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    isSpeaking = true
                }

                override fun onDone(utteranceId: String?) {
                    isSpeaking = false
                    currentlySpeakingText = ""
                    val expectedId = "campfire_tts_$speakGeneration"
                    if (utteranceId == expectedId) {
                        val cb = pendingOnFinished
                        pendingOnFinished = null
                        if (cb != null) {
                            coroutineScope.launch(Dispatchers.Main) { cb() }
                        }
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    isSpeaking = false
                    currentlySpeakingText = ""
                    pendingOnFinished = null
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    isSpeaking = false
                    currentlySpeakingText = ""
                    pendingOnFinished = null
                }
            })

            // Query and cache all on-device voices installed by the OS / TTS provider
            try {
                val voices = tts?.voices?.toList() ?: emptyList()
                val enVoices = voices.filter {
                    it.locale.language == Locale.getDefault().language || it.locale.language == "en"
                }.sortedBy { it.name }
                installedDeviceVoices = enVoices
                Log.i(tag, "TTS initialized. Found ${enVoices.size} local system voices.")
            } catch (e: Exception) {
                Log.w(tag, "Could not load tts.voices onInit: ${e.message}")
            }

            isTtsReady = true
        } else {
            isTtsReady = false
            Log.e(tag, "TextToSpeech onInit failed with status $status")
        }
    }

    /**
     * Lists all available voices, including custom Piper neural voices downloaded
     * into models/audio/tts, specialized tuning presets, and installed device voices.
     */
    fun getAvailableVoices(): List<Pair<String, String>> {
        val list = mutableListOf<Pair<String, String>>()
        list.add("disabled" to "None (Text Only)")

        // 1. Scan installed Piper neural voices in /models/audio/tts
        val ttsDir = File(context.getExternalFilesDir(null), "models/audio/tts")
        if (ttsDir.exists()) {
            val installed = ttsDir.listFiles { f ->
                f.isFile && f.name.endsWith(".onnx") && f.length() > 100_000L
            }?.sortedBy { it.name } ?: emptyList()

            for (file in installed) {
                val isBritish = file.name.startsWith("en_GB-")
                val cleanName = file.name
                    .removeSuffix(".onnx")
                    .replace("en_US-", "")
                    .replace("en_GB-", "")
                    .replace("-medium", "")
                    .replace("-high", "")
                    .replace("-low", "")
                    .replace("_", " ")
                    .replaceFirstChar { it.uppercase() }
                val title = if (isBritish) "Piper Neural: $cleanName (UK)" else "Piper Neural: $cleanName"
                list.add("piper_${file.name}" to title)
            }
        }

        // 2. Only the two selected system default voices (Female & Male)
        val voices = if (installedDeviceVoices.isNotEmpty()) installedDeviceVoices else (tts?.voices?.toList() ?: emptyList())
        val tpfVoice = voices.firstOrNull { it.name.contains("tpf", ignoreCase = true) }
        val tpdVoice = voices.firstOrNull { it.name.contains("tpd", ignoreCase = true) }

        val tpfId = if (tpfVoice != null) "system_voice_${tpfVoice.name}" else "system_voice_en-us-x-tpf-local"
        val tpdId = if (tpdVoice != null) "system_voice_${tpdVoice.name}" else "system_voice_en-us-x-tpd-local"

        list.add(tpfId to "System Default (Female) - en-us-x-tpf-local")
        list.add(tpdId to "System Default (Male) - en-us-x-tpd-local")

        return list
    }

    fun getVoiceLabel(voiceId: String): String {
        return when {
            voiceId == "disabled" -> "None (Text Only)"
            voiceId.contains("tpf", ignoreCase = true) || voiceId == "system_warm" || voiceId == "system_default" ->
                "System Default (Female) - en-us-x-tpf-local"
            voiceId.contains("tpd", ignoreCase = true) || voiceId == "system_narrator" ->
                "System Default (Male) - en-us-x-tpd-local"
            else -> getAvailableVoices().firstOrNull { it.first == voiceId }?.second ?: "None (Text Only)"
        }
    }

    /**
     * Cleans markdown, formatting artifacts, search citation labels, routing status lines,
     * and code blocks to produce natural speech (Amendment 3).
     */
    fun cleanTextForSpeech(raw: String): String = sanitizeForSpeech(raw)

    companion object {
        private val ROUTING_STATUS_LINE_REGEX = Regex(
            """(?im)^\s*Search\s*(?:·|:).*$"""
        )
        private val SEARCH_CITATION_LABEL_REGEX = Regex(
            """\[(?:Web|KB|Wikipedia|Appropedia|Kiwix|IRC)(?:\s*[: /,-][^\]]*)?\]""",
            RegexOption.IGNORE_CASE
        )
        private val NUMERIC_CITATION_REGEX = Regex("""\[\d{1,3}(?:\s*[,;\-–]\s*\d{1,3})*\]""")
        private val REFERENCE_FENCE_REGEX = Regex("""<<<(?:END_)?REFERENCE_DATA>>>""", RegexOption.IGNORE_CASE)

        fun sanitizeForSpeech(raw: String): String {
            var clean = raw
            clean = clean.replace(Regex("<think>[\\s\\S]*?</think>"), "")
            clean = clean.replace(ROUTING_STATUS_LINE_REGEX, "")
            clean = clean.replace(REFERENCE_FENCE_REGEX, "")
            clean = clean.replace(Regex("```[\\s\\S]*?```"), "Code block omitted.")
            clean = clean.replace(Regex("`[^`]*`"), "")
            clean = clean.replace(Regex("\\[([^\\]]+)\\]\\([^)]+\\)"), "$1")
            clean = clean.replace(Regex("!\\[[^\\]]*\\]\\([^)]+\\)"), "")
            clean = clean.replace(SEARCH_CITATION_LABEL_REGEX, "")
            clean = clean.replace(NUMERIC_CITATION_REGEX, "")
            clean = clean.replace(Regex("\\(\\s*\\)"), "")
            clean = clean.replace(Regex("[#*_~>]+"), " ")
            clean = clean.replace(
                Regex(
                    "\\[(?:ROLL|Purchased|Sold|No sale|Paid|Gave|Catalog|Quest Accepted|Quest Declined|Quest Log updated|Journal updated|Received)[^\\]]*\\]",
                    RegexOption.IGNORE_CASE
                ),
                ""
            )
            clean = clean.replace(Regex("\\s+([.,;:!?])"), "$1")
            clean = clean.replace(Regex("\\s+"), " ").trim()
            return clean
        }
    }

    /**
     * Dynamically finds and applies the chosen system voice (Female en-us-x-tpf-local or Male en-us-x-tpd-local).
     */
    private fun applySystemVoice(voiceId: String) {
        val engine = tts ?: return
        val voices = if (installedDeviceVoices.isNotEmpty()) installedDeviceVoices else (engine.voices?.toList() ?: emptyList())

        val isMale = voiceId.contains("tpd", ignoreCase = true) || voiceId == "system_narrator"
        val target = if (isMale) {
            voices.firstOrNull { it.name.contains("tpd", ignoreCase = true) }
                ?: voices.firstOrNull { it.name.contains("male", ignoreCase = true) && !it.name.contains("female", ignoreCase = true) }
        } else {
            voices.firstOrNull { it.name.contains("tpf", ignoreCase = true) }
                ?: voices.firstOrNull { it.name.contains("female", ignoreCase = true) }
        }

        if (target != null) {
            engine.voice = target
            engine.setPitch(1.0f)
            engine.setSpeechRate(1.0f)
            Log.i(tag, "Applied system voice: ${target.name}")
        } else {
            engine.voice = engine.defaultVoice
            if (isMale) {
                engine.setPitch(0.85f)
                engine.setSpeechRate(0.95f)
            } else {
                engine.setPitch(1.05f)
                engine.setSpeechRate(1.0f)
            }
        }
    }

    /**
     * Speaks text aloud with the given voice configuration.
     * Routes Piper voices to PiperOnnxEngine for neural VITS synthesis,
     * and routes system profiles to TextToSpeech with distinct voice/pitch mapping.
     */
    fun speak(
        text: String,
        voiceId: String,
        speed: Float = 1.0f,
        onFinished: (() -> Unit)? = null
    ) {
        if (voiceId == "disabled" || text.isBlank()) return

        stopSpeaking()

        val textToSpeak = cleanTextForSpeech(text)
        if (textToSpeak.isBlank()) return

        val gen = ++speakGeneration
        pendingOnFinished = onFinished

        // Check Kokoro backend preference & honest fallback policy
        val preferredBackend = kokoroBlendStore.getPreferredBackend()
        val kokoroDecision = com.dmgallery.campfire.kokoro.KokoroFallbackPolicy.decide(
            preferredBackend = preferredBackend,
            modelStatus = kokoroStore.inspectStatus()
        )
        ttsStatusMessage = kokoroDecision.statusMessage
        if (kokoroDecision.useKokoro) {
            val assignedBlend = kokoroBlendStore.getAssignedBlend()
            currentlySpeakingText = textToSpeak
            isSpeaking = true
            activeJob = coroutineScope.launch {
                var hadError = false
                try {
                    kokoroEngine.speakBlend(
                        text = textToSpeak,
                        blend = assignedBlend,
                        modelFile = kokoroStore.modelFile,
                        voicesFile = kokoroStore.voicesFile,
                        configFile = kokoroStore.configFile,
                        onStart = {
                            if (gen == speakGeneration) isSpeaking = true
                        },
                        onDone = {
                            if (gen == speakGeneration) {
                                isSpeaking = false
                                currentlySpeakingText = ""
                                if (!hadError) {
                                    val cb = pendingOnFinished
                                    pendingOnFinished = null
                                    cb?.invoke()
                                }
                            }
                        },
                        onError = { err ->
                            hadError = true
                            Log.e(tag, "Kokoro synthesis error: $err")
                            if (gen == speakGeneration) {
                                ttsStatusMessage = "Kokoro failed ($err), using Piper"
                                isSpeaking = false
                                currentlySpeakingText = ""
                                // Fall back immediately to Piper if available so reply is never unspoken
                                speakWithPiperOrSystem(textToSpeak, voiceId, speed, gen, onFinished)
                            }
                        }
                    )
                } finally {
                    if (gen == speakGeneration && !hadError) {
                        isSpeaking = false
                        currentlySpeakingText = ""
                    }
                }
            }
            return
        }

        speakWithPiperOrSystem(textToSpeak, voiceId, speed, gen, onFinished)
    }

    /**
     * Preloads Kokoro ONNX session in background (non-blocking) when assistant overlay opens.
     */
    fun warmUpKokoro() {
        val preferred = kokoroBlendStore.getPreferredBackend()
        if (preferred != com.dmgallery.campfire.kokoro.KokoroTtsBackend.KOKORO) return
        val status = kokoroStore.inspectStatus()
        if (status !is com.dmgallery.campfire.kokoro.KokoroModelStore.Status.Ready) {
            ttsStatusMessage = com.dmgallery.campfire.kokoro.KokoroFallbackPolicy.decide(preferred, status).statusMessage
            return
        }
        coroutineScope.launch(Dispatchers.IO) {
            kokoroEngine.warmUp(kokoroStore.modelFile, kokoroStore.configFile)
        }
    }

    private fun speakWithPiperOrSystem(
        textToSpeak: String,
        voiceId: String,
        speed: Float,
        gen: Long,
        onFinished: (() -> Unit)?
    ) {
        pendingOnFinished = onFinished
        if (voiceId.startsWith("piper_")) {
            val modelName = voiceId.removePrefix("piper_")
            val ttsDir = File(context.getExternalFilesDir(null), "models/audio/tts")
            val modelFile = File(ttsDir, modelName)
            val configFile = File(ttsDir, "${modelName.removeSuffix(".onnx")}.onnx.json").takeIf { it.exists() && it.length() > 0L }
                ?: File(ttsDir, "$modelName.json").takeIf { it.exists() && it.length() > 0L }
                ?: File(ttsDir, "${modelName.removeSuffix(".onnx")}.json").takeIf { it.exists() && it.length() > 0L }
                ?: File(ttsDir, "${modelName.removeSuffix(".onnx")}.onnx.json")

            if (modelFile.exists() && modelFile.length() > 100_000L) {
                currentlySpeakingText = textToSpeak
                isSpeaking = true

                activeJob = coroutineScope.launch {
                    var hadError = false
                    try {
                        piperEngine.speak(
                            text = textToSpeak,
                            modelFile = modelFile,
                            configFile = configFile,
                            speed = speed,
                            onStart = {
                                isSpeaking = true
                            },
                            onDone = {
                                isSpeaking = false
                                currentlySpeakingText = ""
                                if (!hadError && gen == speakGeneration) {
                                    val cb = pendingOnFinished
                                    pendingOnFinished = null
                                    cb?.invoke()
                                }
                            },
                            onError = { err: String ->
                                hadError = true
                                Log.e(tag, "Piper synthesis error: $err")
                                isSpeaking = false
                                currentlySpeakingText = ""
                                if (gen == speakGeneration) {
                                    pendingOnFinished = null
                                }
                            }
                        )
                    } finally {
                        isSpeaking = false
                        currentlySpeakingText = ""
                    }
                }
                return
            } else {
                Log.w(tag, "Piper model $modelName not ready on disk (size=${modelFile.length()})")
                isSpeaking = false
                currentlySpeakingText = ""
                pendingOnFinished = null
                return
            }
        }

        // System voice path
        if (!isTtsReady) {
            pendingOnFinished = null
            return
        }
        val engine = tts ?: run {
            pendingOnFinished = null
            return
        }
        applySystemVoice(voiceId)
        engine.setSpeechRate(speed)

        currentlySpeakingText = textToSpeak
        isSpeaking = true
        val params = Bundle()
        engine.speak(textToSpeak, TextToSpeech.QUEUE_FLUSH, params, "campfire_tts_$gen")
    }

    fun stopSpeaking() {
        speakGeneration++
        pendingOnFinished = null
        activeJob?.cancel()
        activeJob = null
        kokoroEngine.stop()
        piperEngine.stop()
        tts?.stop()
        isSpeaking = false
        currentlySpeakingText = ""
    }

    /**
     * Speech-to-Text: Listens via on-device SpeechRecognizer and streams back transcribed words.
     */
    fun startListening(
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError("Speech recognition is not available on this device.")
            return
        }

        cancelListening()
        speechError = null
        val sessionToken = captureGuard.beginSession()
        listeningRequested = true

        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (!captureGuard.onReady(sessionToken)) {
                        // Released or cancelled before mic opened — kill immediately so mic never stays hot
                        cancelListening()
                        return
                    }
                    isListening = true
                }

                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    if (captureGuard.isActiveToken(sessionToken)) {
                        isListening = false
                    }
                }

                override fun onError(error: Int) {
                    val wasActive = captureGuard.onTerminal(sessionToken)
                    if (!wasActive) {
                        return
                    }
                    isListening = false
                    listeningRequested = false
                    val errorMsg = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                        SpeechRecognizer.ERROR_CLIENT -> "Client error"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
                        SpeechRecognizer.ERROR_NETWORK -> "Network required for cloud recognition"
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network timeout"
                        SpeechRecognizer.ERROR_NO_MATCH -> "No speech detected"
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Recognition engine busy"
                        SpeechRecognizer.ERROR_SERVER -> "Server error"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech heard"
                        else -> "Speech recognition error ($error)"
                    }
                    speechError = errorMsg
                    onError(errorMsg)
                    try { speechRecognizer?.destroy() } catch (_: Exception) {}
                    speechRecognizer = null
                }

                override fun onResults(results: Bundle?) {
                    val accepted = captureGuard.consumeResult(sessionToken)
                    isListening = false
                    listeningRequested = false
                    if (accepted) {
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val text = matches?.firstOrNull()?.trim().orEmpty()
                        if (text.isNotBlank()) {
                            onResult(text)
                        }
                    }
                    try { speechRecognizer?.destroy() } catch (_: Exception) {}
                    speechRecognizer = null
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    // Ignored to prevent duplicate text commits during speech recognition
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

        try {
            speechRecognizer?.startListening(intent)
        } catch (e: Exception) {
            captureGuard.cancel()
            isListening = false
            listeningRequested = false
            onError("Could not start speech recognition: ${e.message}")
        }
    }

    fun stopListening() {
        listeningRequested = false
        val shouldStopGracefully = captureGuard.requestStop()
        if (!shouldStopGracefully) {
            cancelListening()
            return
        }
        try {
            speechRecognizer?.stopListening()
        } catch (_: Exception) {}
        isListening = false
    }

    fun cancelListening() {
        captureGuard.cancel()
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {}
        speechRecognizer = null
        isListening = false
        listeningRequested = false
    }

    fun release() {
        stopSpeaking()
        cancelListening()
        coroutineScope.cancel()
        kokoroEngine.release()
        piperEngine.release()
        try {
            tts?.shutdown()
        } catch (_: Exception) {}
        tts = null
    }
}
