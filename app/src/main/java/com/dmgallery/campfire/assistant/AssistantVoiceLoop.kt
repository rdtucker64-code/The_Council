package com.dmgallery.campfire.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.dmgallery.campfire.MainActivity
import com.dmgallery.campfire.keyboard.AudioCapture
import com.dmgallery.campfire.keyboard.CampfireWhisperTranscriber
import com.dmgallery.campfire.keyboard.CaptureResult
import com.dmgallery.campfire.keyboard.DictationPipeline
import com.dmgallery.campfire.keyboard.VoiceErrorKind
import com.dmgallery.campfire.keyboard.WhisperTranscriber
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * UI state for the assistant voice loop (shared by general chat and side-button overlay).
 */
sealed interface VoiceLoopState {
    data object Idle : VoiceLoopState
    data class Listening(val isFollowUp: Boolean = false) : VoiceLoopState
    data object Transcribing : VoiceLoopState
    data class Error(
        val kind: VoiceErrorKind,
        val message: String,
        val peakAmplitude: Float? = null
    ) : VoiceLoopState
}

/**
 * Human-readable diagnostic title for each specific voice error category.
 */
fun voiceErrorTitle(kind: VoiceErrorKind): String = when (kind) {
    VoiceErrorKind.NO_PERMISSION -> "Microphone Permission Needed"
    VoiceErrorKind.MODEL_MISSING -> "Whisper Model Missing"
    VoiceErrorKind.NO_AUDIO_DETECTED -> "No Audio Detected"
    VoiceErrorKind.EMPTY_TRANSCRIPT -> "Empty Transcript"
    VoiceErrorKind.AUDIO_INIT_FAILED -> "Microphone Error"
    VoiceErrorKind.TRANSCRIPTION_FAILED -> "Transcription Error"
}

/**
 * Auto-speak rule shared by general assistant chat and side-button overlay:
 * - If the user explicitly toggled/muted auto-speak in the session, honor that override.
 * - In voice-invoked sessions (side-button overlay) or voice-initiated turns, default ON.
 * - For typed in-app chat turns, fall back to the profile default (default OFF).
 */
object AutoSpeakPolicy {
    fun shouldAutoSpeak(
        isVoiceInitiated: Boolean,
        userToggleOverride: Boolean?,
        profileDefaultAutoSpeak: Boolean = false,
        isVoiceInvokedSession: Boolean = false
    ): Boolean {
        if (userToggleOverride != null) return userToggleOverride
        if (isVoiceInvokedSession || isVoiceInitiated) return true
        return profileDefaultAutoSpeak
    }
}

/**
 * Resolves the user's selected Piper TTS (or system) voice and speech rate from
 * the existing `campfire_persona_voices` SharedPreferences used by ChatViewModel.
 */
object AssistantVoicePreferences {
    const val PREFS_NAME = "campfire_persona_voices"
    const val DEFAULT_PROFILE_ID = "general"
    const val DISABLED_VOICE_ID = "disabled"
    const val FALLBACK_SYSTEM_VOICE_ID = "system_voice_en-us-x-tpf-local"

    data class VoiceSelection(
        val voiceId: String,
        val speed: Float = 1.0f
    )

    fun resolveVoiceSelection(
        context: Context,
        profileId: String = DEFAULT_PROFILE_ID,
        overrideVoiceId: String? = null,
        overrideSpeed: Float? = null,
        availableVoices: List<Pair<String, String>> = emptyList(),
        allowFallbackWhenDisabled: Boolean = true
    ): VoiceSelection {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedEntries = prefs.all
        val savedVoiceForProfile = prefs.getString("voice_$profileId", DISABLED_VOICE_ID) ?: DISABLED_VOICE_ID
        val savedVoiceForGeneral = prefs.getString("voice_$DEFAULT_PROFILE_ID", DISABLED_VOICE_ID) ?: DISABLED_VOICE_ID
        val savedAnyPiper = savedEntries.entries
            .asSequence()
            .filter { (k, v) -> k.startsWith("voice_") && v is String && v.startsWith("piper_") }
            .map { it.value as String }
            .firstOrNull()
        val speed = overrideSpeed ?: prefs.getFloat("speed_$profileId", prefs.getFloat("speed_$DEFAULT_PROFILE_ID", 1.0f))

        return resolveVoiceSelectionPure(
            overrideVoiceId = overrideVoiceId,
            savedProfileVoiceId = savedVoiceForProfile,
            savedGeneralVoiceId = savedVoiceForGeneral,
            savedAnyPiperVoiceId = savedAnyPiper,
            availableVoiceIds = availableVoices.map { it.first },
            speed = speed,
            allowFallbackWhenDisabled = allowFallbackWhenDisabled
        )
    }

    internal fun resolveVoiceSelectionPure(
        overrideVoiceId: String?,
        savedProfileVoiceId: String,
        savedGeneralVoiceId: String,
        savedAnyPiperVoiceId: String?,
        availableVoiceIds: List<String>,
        speed: Float = 1.0f,
        allowFallbackWhenDisabled: Boolean = true
    ): VoiceSelection {
        val validOverride = overrideVoiceId?.takeIf { it.isNotBlank() && it != DISABLED_VOICE_ID }
        if (validOverride != null) return VoiceSelection(validOverride, speed)

        if (savedProfileVoiceId.isNotBlank() && savedProfileVoiceId != DISABLED_VOICE_ID) {
            return VoiceSelection(savedProfileVoiceId, speed)
        }

        if (savedGeneralVoiceId.isNotBlank() && savedGeneralVoiceId != DISABLED_VOICE_ID) {
            return VoiceSelection(savedGeneralVoiceId, speed)
        }

        if (!allowFallbackWhenDisabled) {
            return VoiceSelection(DISABLED_VOICE_ID, speed)
        }

        if (!savedAnyPiperVoiceId.isNullOrBlank()) {
            return VoiceSelection(savedAnyPiperVoiceId, speed)
        }

        val installedPiper = availableVoiceIds.firstOrNull { it.startsWith("piper_") }
        if (installedPiper != null) {
            return VoiceSelection(installedPiper, speed)
        }

        return VoiceSelection(FALLBACK_SYSTEM_VOICE_ID, speed)
    }
}

/**
 * Permission helper shared by general assistant chat and the side-button overlay.
 */
object AssistantMicPermission {
    const val ACTION_REQUEST_RECORD_AUDIO = "request_record_audio"

    fun hasRecordAudioPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Launches MainActivity to trigger the system RECORD_AUDIO runtime permission dialog
     * from non-Activity surfaces such as VoiceInteractionSession.
     */
    fun buildRequestPermissionIntent(context: Context): Intent {
        return Intent(context, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            putExtra(EstimatorAgentTools.EXTRA_AGENT_ACTION, ACTION_REQUEST_RECORD_AUDIO)
        }
    }

    fun buildAppSettingsIntent(context: Context): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}

/**
 * Abstraction over AudioCapture so AssistantVoiceLoopController can be unit-tested
 * deterministically without opening Android's AudioRecord hardware.
 */
interface VoiceAudioCapture {
    val amplitude: StateFlow<Float>
    fun start(
        scope: CoroutineScope,
        onSilenceTimeout: () -> Unit,
        onError: (String) -> Unit,
        noSpeechTimeoutMs: Long = 0L,
        onNoSpeechTimeout: (() -> Unit)? = null
    )
    fun stopWithMetrics(): CaptureResult
    fun release()
}

class AudioCaptureAdapter(
    private val delegate: AudioCapture = AudioCapture(silenceTimeoutMs = DEFAULT_VOICE_COMMAND_SILENCE_MS)
) : VoiceAudioCapture {
    companion object {
        const val DEFAULT_VOICE_COMMAND_SILENCE_MS = 2000L
    }

    override val amplitude: StateFlow<Float> get() = delegate.amplitude

    override fun start(
        scope: CoroutineScope,
        onSilenceTimeout: () -> Unit,
        onError: (String) -> Unit,
        noSpeechTimeoutMs: Long,
        onNoSpeechTimeout: (() -> Unit)?
    ) {
        delegate.start(
            scope = scope,
            onSilenceTimeout = onSilenceTimeout,
            onError = onError,
            noSpeechTimeoutMs = noSpeechTimeoutMs,
            onNoSpeechTimeout = onNoSpeechTimeout
        )
    }

    override fun stopWithMetrics(): CaptureResult = delegate.stopWithMetrics()

    override fun release() = delegate.release()
}

/**
 * Voice loop controller shared between General Assistant Chat and the Side-Button Overlay.
 *
 * Pipeline:
 * 1. Barge-in: immediately halts any active TTS via [onStopSpeaking].
 * 2. Captures 16kHz PCM audio via existing [AudioCapture] with peak amplitude metrics.
 * 3. Validates audible audio was captured; reports NO_AUDIO_DETECTED with peak amplitude if not.
 * 4. Transcribes via existing [WhisperTranscriber] on IO dispatcher.
 * 5. Skips LLM transcript cleanup (passes Whisper's trimmed transcript straight to chat/overlay)
 *    to avoid redundant on-device LLM latency and EngineLock contention.
 */
class AssistantVoiceLoopController(
    private val audioCapture: VoiceAudioCapture,
    private val transcriber: WhisperTranscriber,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
) {
    companion object {
        /**
         * LLM transcript cleanup is intentionally skipped for voice commands so we do not
         * run a second LiteRT LLM pass before the assistant turn.
         */
        const val LLM_CLEANUP_ENABLED_FOR_VOICE_COMMANDS = false

        /**
         * Brief post-reply follow-up listening window when no speech arrives.
         */
        const val FOLLOW_UP_NO_SPEECH_TIMEOUT_MS = 4500L

        fun create(context: Context): AssistantVoiceLoopController {
            val appCtx = context.applicationContext
            return AssistantVoiceLoopController(
                audioCapture = AudioCaptureAdapter(),
                transcriber = CampfireWhisperTranscriber(appCtx)
            )
        }
    }

    private val transitionLock = Any()
    private val _state = MutableStateFlow<VoiceLoopState>(VoiceLoopState.Idle)
    val state: StateFlow<VoiceLoopState> = _state.asStateFlow()

    val amplitude: StateFlow<Float> get() = audioCapture.amplitude

    private var transcribeJob: Job? = null

    fun reportPermissionDenied() {
        synchronized(transitionLock) {
            _state.value = VoiceLoopState.Error(
                kind = VoiceErrorKind.NO_PERMISSION,
                message = DictationPipeline.NO_PERMISSION_MESSAGE
            )
        }
    }

    fun startFollowUpListening(
        onStopSpeaking: () -> Unit,
        onTranscript: (String) -> Unit,
        noSpeechTimeoutMs: Long = FOLLOW_UP_NO_SPEECH_TIMEOUT_MS
    ) {
        startListening(
            onStopSpeaking = onStopSpeaking,
            onTranscript = onTranscript,
            isFollowUp = true,
            noSpeechTimeoutMs = noSpeechTimeoutMs
        )
    }

    fun startListening(
        onStopSpeaking: () -> Unit,
        onTranscript: (String) -> Unit,
        isFollowUp: Boolean = false,
        noSpeechTimeoutMs: Long = 0L
    ) {
        // Always stop any active TTS playback immediately when the user starts talking.
        onStopSpeaking()

        synchronized(transitionLock) {
            if (_state.value is VoiceLoopState.Listening || _state.value is VoiceLoopState.Transcribing) {
                return
            }
            if (!transcriber.isModelAvailable()) {
                _state.value = VoiceLoopState.Error(
                    kind = VoiceErrorKind.MODEL_MISSING,
                    message = transcriber.getMissingModelMessage()
                )
                return
            }
            _state.value = VoiceLoopState.Listening(isFollowUp = isFollowUp)
        }

        audioCapture.start(
            scope = scope,
            onSilenceTimeout = {
                stopAndTranscribe(onTranscript)
            },
            onError = { errMsg ->
                synchronized(transitionLock) {
                    _state.value = VoiceLoopState.Error(
                        kind = VoiceErrorKind.AUDIO_INIT_FAILED,
                        message = errMsg
                    )
                }
            },
            noSpeechTimeoutMs = noSpeechTimeoutMs,
            onNoSpeechTimeout = {
                // Follow-up window expired quietly with no speech: close mic and return to Idle.
                cancel()
            }
        )
    }

    fun stopAndTranscribe(onTranscript: (String) -> Unit) {
        synchronized(transitionLock) {
            if (_state.value !is VoiceLoopState.Listening) return
            _state.value = VoiceLoopState.Transcribing
        }

        transcribeJob?.cancel()
        transcribeJob = scope.launch {
            val capture = withContext(ioDispatcher) {
                audioCapture.stopWithMetrics()
            }

            if (capture.pcmBytes.isEmpty() || capture.peakAmplitude < AudioCapture.MIN_AUDIBLE_PEAK_AMPLITUDE) {
                synchronized(transitionLock) {
                    if (_state.value is VoiceLoopState.Transcribing) {
                        _state.value = VoiceLoopState.Error(
                            kind = VoiceErrorKind.NO_AUDIO_DETECTED,
                            message = DictationPipeline.formatNoAudioMessage(capture.peakAmplitude),
                            peakAmplitude = capture.peakAmplitude
                        )
                    }
                }
                return@launch
            }

            val result = withContext(ioDispatcher) {
                try {
                    transcriber.transcribe(capture.pcmBytes)
                } catch (t: Throwable) {
                    Result.failure(t)
                }
            }

            if (result.isFailure) {
                val msg = result.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                    ?: "Whisper transcription failed."
                synchronized(transitionLock) {
                    if (_state.value is VoiceLoopState.Transcribing) {
                        _state.value = VoiceLoopState.Error(
                            kind = VoiceErrorKind.TRANSCRIPTION_FAILED,
                            message = msg,
                            peakAmplitude = capture.peakAmplitude
                        )
                    }
                }
                return@launch
            }

            val transcript = result.getOrNull().orEmpty().trim()
            if (transcript.isBlank()) {
                synchronized(transitionLock) {
                    if (_state.value is VoiceLoopState.Transcribing) {
                        _state.value = VoiceLoopState.Error(
                            kind = VoiceErrorKind.EMPTY_TRANSCRIPT,
                            message = DictationPipeline.formatEmptyTranscriptMessage(capture.peakAmplitude),
                            peakAmplitude = capture.peakAmplitude
                        )
                    }
                }
                return@launch
            }

            val shouldDeliver = synchronized(transitionLock) {
                if (_state.value is VoiceLoopState.Transcribing) {
                    _state.value = VoiceLoopState.Idle
                    true
                } else {
                    false
                }
            }

            if (shouldDeliver) {
                withContext(mainDispatcher) {
                    onTranscript(transcript)
                }
            }
        }
    }

    fun cancel() {
        transcribeJob?.cancel()
        transcribeJob = null
        synchronized(transitionLock) {
            _state.value = VoiceLoopState.Idle
        }
        try {
            audioCapture.stopWithMetrics()
        } catch (_: Exception) {
        }
    }

    fun clearError() {
        synchronized(transitionLock) {
            if (_state.value is VoiceLoopState.Error) {
                _state.value = VoiceLoopState.Idle
            }
        }
    }

    fun release() {
        cancel()
        try {
            audioCapture.release()
        } catch (_: Exception) {
        }
        scope.cancel()
    }
}
