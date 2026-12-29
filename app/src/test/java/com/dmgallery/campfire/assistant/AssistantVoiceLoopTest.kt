package com.dmgallery.campfire.assistant

import com.dmgallery.campfire.keyboard.AudioCapture
import com.dmgallery.campfire.keyboard.CampfireWhisperTranscriber
import com.dmgallery.campfire.keyboard.CaptureResult
import com.dmgallery.campfire.keyboard.VoiceErrorKind
import com.dmgallery.campfire.keyboard.WhisperTranscriber
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class AssistantVoiceLoopTest {

    private class FakeVoiceAudioCapture(
        var pcmToReturn: ByteArray = byteArrayOf(1, 2, 3, 4),
        var peakToReturn: Float = 0.125f,
        var hasSpokenToReturn: Boolean = true
    ) : VoiceAudioCapture {
        private val _amplitude = MutableStateFlow(0f)
        override val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

        var startCount = 0
        var stopCount = 0
        var releaseCount = 0
        var lastNoSpeechTimeoutMs: Long = -1L
        var lastOnSilenceTimeout: (() -> Unit)? = null
        var lastOnNoSpeechTimeout: (() -> Unit)? = null
        var lastOnError: ((String) -> Unit)? = null

        override fun start(
            scope: CoroutineScope,
            onSilenceTimeout: () -> Unit,
            onError: (String) -> Unit,
            noSpeechTimeoutMs: Long,
            onNoSpeechTimeout: (() -> Unit)?
        ) {
            startCount++
            lastNoSpeechTimeoutMs = noSpeechTimeoutMs
            lastOnSilenceTimeout = onSilenceTimeout
            lastOnNoSpeechTimeout = onNoSpeechTimeout
            lastOnError = onError
        }

        override fun stopWithMetrics(): CaptureResult {
            stopCount++
            return CaptureResult(
                pcmBytes = pcmToReturn,
                peakAmplitude = peakToReturn,
                hasSpoken = hasSpokenToReturn,
                durationMs = 1200L
            )
        }

        override fun release() {
            releaseCount++
        }
    }

    private class FakeWhisperTranscriber(
        var available: Boolean = true,
        var missingMessage: String = CampfireWhisperTranscriber.formatMissingModelMessage(
            "/storage/emulated/0/Android/data/com.dmgallery.campfire/files/models/audio/stt/ggml-tiny.en.bin"
        ),
        var result: Result<String> = Result.success("set an alarm for 7 am")
    ) : WhisperTranscriber {
        val transcribeCalls = AtomicInteger(0)
        var lastAudioPcm: ByteArray? = null

        override fun isModelAvailable(): Boolean = available
        override fun getMissingModelMessage(): String = missingMessage
        override suspend fun transcribe(audioPcm: ByteArray): Result<String> {
            transcribeCalls.incrementAndGet()
            lastAudioPcm = audioPcm
            return result
        }
    }

    private fun newController(
        capture: FakeVoiceAudioCapture,
        transcriber: FakeWhisperTranscriber
    ): AssistantVoiceLoopController {
        return AssistantVoiceLoopController(
            audioCapture = capture,
            transcriber = transcriber,
            ioDispatcher = Dispatchers.Unconfined,
            mainDispatcher = Dispatchers.Unconfined,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        )
    }

    @Test
    fun autoSpeakDefaultsOnForVoiceInvokedSessionsAndVoiceTurnsAndOffForTypedChat() {
        // Side-button / voice-invoked session defaults ON even before first turn or if typed inside overlay
        assertTrue(
            AutoSpeakPolicy.shouldAutoSpeak(
                isVoiceInitiated = false,
                userToggleOverride = null,
                profileDefaultAutoSpeak = false,
                isVoiceInvokedSession = true
            )
        )
        // Session mute speaker icon silences the voice-invoked session
        assertFalse(
            AutoSpeakPolicy.shouldAutoSpeak(
                isVoiceInitiated = true,
                userToggleOverride = false,
                profileDefaultAutoSpeak = true,
                isVoiceInvokedSession = true
            )
        )
        // In-app chat voice-initiated turn defaults ON
        assertTrue(
            AutoSpeakPolicy.shouldAutoSpeak(
                isVoiceInitiated = true,
                userToggleOverride = null,
                profileDefaultAutoSpeak = false,
                isVoiceInvokedSession = false
            )
        )
        // Typed in-app chat unchanged: defaults OFF unless profile auto-speak is enabled
        assertFalse(
            AutoSpeakPolicy.shouldAutoSpeak(
                isVoiceInitiated = false,
                userToggleOverride = null,
                profileDefaultAutoSpeak = false,
                isVoiceInvokedSession = false
            )
        )
        assertTrue(
            AutoSpeakPolicy.shouldAutoSpeak(
                isVoiceInitiated = false,
                userToggleOverride = null,
                profileDefaultAutoSpeak = true,
                isVoiceInvokedSession = false
            )
        )
    }

    @Test
    fun autoSpeakExplicitToggleOverridesDefaults() {
        assertFalse(
            AutoSpeakPolicy.shouldAutoSpeak(
                isVoiceInitiated = true,
                userToggleOverride = false,
                profileDefaultAutoSpeak = true
            )
        )
        assertTrue(
            AutoSpeakPolicy.shouldAutoSpeak(
                isVoiceInitiated = false,
                userToggleOverride = true,
                profileDefaultAutoSpeak = false
            )
        )
    }

    @Test
    fun voiceSelectionPrefersOverrideThenProfileThenGeneralThenPiperThenFallback() {
        val overrideSel = AssistantVoicePreferences.resolveVoiceSelectionPure(
            overrideVoiceId = "piper_en_US-ryan-medium.onnx",
            savedProfileVoiceId = "piper_en_US-lessac-medium.onnx",
            savedGeneralVoiceId = "piper_en_US-amy-medium.onnx",
            savedAnyPiperVoiceId = null,
            availableVoiceIds = emptyList(),
            speed = 1.15f
        )
        assertEquals("piper_en_US-ryan-medium.onnx", overrideSel.voiceId)
        assertEquals(1.15f, overrideSel.speed, 0.001f)

        val profileSel = AssistantVoicePreferences.resolveVoiceSelectionPure(
            overrideVoiceId = null,
            savedProfileVoiceId = "piper_en_US-lessac-medium.onnx",
            savedGeneralVoiceId = "disabled",
            savedAnyPiperVoiceId = null,
            availableVoiceIds = emptyList(),
            speed = 0.95f
        )
        assertEquals("piper_en_US-lessac-medium.onnx", profileSel.voiceId)
        assertEquals(0.95f, profileSel.speed, 0.001f)

        val generalSel = AssistantVoicePreferences.resolveVoiceSelectionPure(
            overrideVoiceId = null,
            savedProfileVoiceId = "disabled",
            savedGeneralVoiceId = "piper_en_US-amy-medium.onnx",
            savedAnyPiperVoiceId = null,
            availableVoiceIds = emptyList()
        )
        assertEquals("piper_en_US-amy-medium.onnx", generalSel.voiceId)

        val installedPiperFallback = AssistantVoicePreferences.resolveVoiceSelectionPure(
            overrideVoiceId = null,
            savedProfileVoiceId = "disabled",
            savedGeneralVoiceId = "disabled",
            savedAnyPiperVoiceId = null,
            availableVoiceIds = listOf("disabled", "piper_en_US-danny-low.onnx", "system_voice_tpf"),
            allowFallbackWhenDisabled = true
        )
        assertEquals("piper_en_US-danny-low.onnx", installedPiperFallback.voiceId)

        val systemFallback = AssistantVoicePreferences.resolveVoiceSelectionPure(
            overrideVoiceId = null,
            savedProfileVoiceId = "disabled",
            savedGeneralVoiceId = "disabled",
            savedAnyPiperVoiceId = null,
            availableVoiceIds = listOf("disabled"),
            allowFallbackWhenDisabled = true
        )
        assertEquals(AssistantVoicePreferences.FALLBACK_SYSTEM_VOICE_ID, systemFallback.voiceId)

        val staysDisabledWhenFallbackOff = AssistantVoicePreferences.resolveVoiceSelectionPure(
            overrideVoiceId = null,
            savedProfileVoiceId = "disabled",
            savedGeneralVoiceId = "disabled",
            savedAnyPiperVoiceId = "piper_en_US-ryan-medium.onnx",
            availableVoiceIds = listOf("piper_en_US-ryan-medium.onnx"),
            allowFallbackWhenDisabled = false
        )
        assertEquals(AssistantVoicePreferences.DISABLED_VOICE_ID, staysDisabledWhenFallbackOff.voiceId)
    }

    @Test
    fun startListeningStopsSpeakingImmediatelyAndReportsModelMissingWithPath() {
        val capture = FakeVoiceAudioCapture()
        val transcriber = FakeWhisperTranscriber(available = false)
        val controller = newController(capture, transcriber)

        var stopSpeakingCalls = 0
        controller.startListening(
            onStopSpeaking = { stopSpeakingCalls++ },
            onTranscript = {}
        )

        assertEquals(1, stopSpeakingCalls)
        assertEquals(0, capture.startCount)
        val state = controller.state.value as VoiceLoopState.Error
        assertEquals(VoiceErrorKind.MODEL_MISSING, state.kind)
        assertTrue(state.message.contains("models/audio/stt/ggml-tiny.en.bin"))
        controller.release()
    }

    @Test
    fun tapToTalkCapturesTranscribesAndSkipsLlmCleanup() = runBlocking {
        assertFalse(AssistantVoiceLoopController.LLM_CLEANUP_ENABLED_FOR_VOICE_COMMANDS)

        val pcm = byteArrayOf(10, 20, 30, 40)
        val capture = FakeVoiceAudioCapture(pcmToReturn = pcm, peakToReturn = 0.18f)
        val rawSpoken = "  um set an alarm for 6 actually 7  "
        val transcriber = FakeWhisperTranscriber(result = Result.success(rawSpoken))
        val controller = newController(capture, transcriber)

        var stopSpeakingCalls = 0
        var deliveredTranscript: String? = null
        val latch = CountDownLatch(1)

        controller.startListening(
            onStopSpeaking = { stopSpeakingCalls++ },
            onTranscript = {
                deliveredTranscript = it
                latch.countDown()
            }
        )

        assertEquals(1, stopSpeakingCalls)
        assertEquals(1, capture.startCount)
        assertEquals(VoiceLoopState.Listening(isFollowUp = false), controller.state.value)

        controller.stopAndTranscribe {
            deliveredTranscript = it
            latch.countDown()
        }

        assertTrue(latch.await(2, TimeUnit.SECONDS))
        assertEquals("um set an alarm for 6 actually 7", deliveredTranscript)
        assertArrayEquals(pcm, transcriber.lastAudioPcm)
        assertEquals(1, transcriber.transcribeCalls.get())
        assertEquals(VoiceLoopState.Idle, controller.state.value)
        controller.release()
    }

    @Test
    fun followUpListeningOpensWithTimeoutAndClosesQuietlyOnNoSpeech() {
        val capture = FakeVoiceAudioCapture()
        val transcriber = FakeWhisperTranscriber()
        val controller = newController(capture, transcriber)

        var delivered = 0
        controller.startFollowUpListening(
            onStopSpeaking = {},
            onTranscript = { delivered++ }
        )

        assertEquals(VoiceLoopState.Listening(isFollowUp = true), controller.state.value)
        assertEquals(AssistantVoiceLoopController.FOLLOW_UP_NO_SPEECH_TIMEOUT_MS, capture.lastNoSpeechTimeoutMs)

        // Quiet expiry returns to Idle with no error and no transcription call.
        capture.lastOnNoSpeechTimeout?.invoke()
        assertEquals(VoiceLoopState.Idle, controller.state.value)
        assertEquals(0, transcriber.transcribeCalls.get())
        assertEquals(0, delivered)
        controller.release()
    }

    @Test
    fun silenceTimeoutAutoStopsAndOnlyTranscribesOnce() {
        val capture = FakeVoiceAudioCapture(peakToReturn = 0.22f)
        val transcriber = FakeWhisperTranscriber(result = Result.success("what is on my calendar"))
        val controller = newController(capture, transcriber)

        var deliveredCount = 0
        controller.startListening(
            onStopSpeaking = {},
            onTranscript = { deliveredCount++ }
        )

        capture.lastOnSilenceTimeout?.invoke()
        controller.stopAndTranscribe { deliveredCount++ }

        assertEquals(1, transcriber.transcribeCalls.get())
        assertEquals(1, deliveredCount)
        assertEquals(VoiceLoopState.Idle, controller.state.value)
        controller.release()
    }

    @Test
    fun specificErrorStatesCoverNoPermissionNoAudioWithPeakEmptyTranscriptAndDecoderFailure() {
        val capture = FakeVoiceAudioCapture()
        val transcriber = FakeWhisperTranscriber()
        val controller0 = newController(capture, transcriber)
        controller0.reportPermissionDenied()
        val permErr = controller0.state.value as VoiceLoopState.Error
        assertEquals(VoiceErrorKind.NO_PERMISSION, permErr.kind)
        assertEquals("Microphone Permission Needed", voiceErrorTitle(permErr.kind))
        controller0.release()

        // Zeroed/inaudible PCM (below MIN_AUDIBLE_PEAK_AMPLITUDE) -> NO_AUDIO_DETECTED with peak amplitude
        val silentCapture = FakeVoiceAudioCapture(
            pcmToReturn = ByteArray(3200),
            peakToReturn = 0.0005f,
            hasSpokenToReturn = false
        )
        val controller1 = newController(silentCapture, transcriber)
        var sentCount = 0
        controller1.startListening(onStopSpeaking = {}, onTranscript = { sentCount++ })
        controller1.stopAndTranscribe { sentCount++ }
        assertEquals(0, sentCount)
        assertEquals(0, transcriber.transcribeCalls.get())
        val noAudioErr = controller1.state.value as VoiceLoopState.Error
        assertEquals(VoiceErrorKind.NO_AUDIO_DETECTED, noAudioErr.kind)
        assertTrue(noAudioErr.message.contains("0.001") || noAudioErr.message.contains("0.000"))
        assertEquals(0.0005f, noAudioErr.peakAmplitude!!, 0.0001f)
        controller1.release()

        // Audible PCM + blank Whisper output -> EMPTY_TRANSCRIPT (includes peak)
        val audibleCapture = FakeVoiceAudioCapture(pcmToReturn = ByteArray(3200), peakToReturn = 0.142f)
        val blankTranscriber = FakeWhisperTranscriber(result = Result.success("   "))
        val controller2 = newController(audibleCapture, blankTranscriber)
        controller2.startListening(onStopSpeaking = {}, onTranscript = { sentCount++ })
        controller2.stopAndTranscribe { sentCount++ }
        assertEquals(0, sentCount)
        val emptyErr = controller2.state.value as VoiceLoopState.Error
        assertEquals(VoiceErrorKind.EMPTY_TRANSCRIPT, emptyErr.kind)
        assertTrue(emptyErr.message.contains("0.142"))
        controller2.release()

        // Whisper failure (e.g. WhisperDecoderUnavailableException) -> TRANSCRIPTION_FAILED
        val failTranscriber = FakeWhisperTranscriber(
            result = Result.failure(IllegalStateException("native whisper.cpp decoding is not bundled"))
        )
        val controller3 = newController(audibleCapture, failTranscriber)
        controller3.startListening(onStopSpeaking = {}, onTranscript = { sentCount++ })
        controller3.stopAndTranscribe { sentCount++ }
        assertEquals(0, sentCount)
        val failErr = controller3.state.value as VoiceLoopState.Error
        assertEquals(VoiceErrorKind.TRANSCRIPTION_FAILED, failErr.kind)
        assertTrue(failErr.message.contains("whisper.cpp"))
        controller3.release()
    }

    @Test
    fun cancelStopsCaptureWithoutTranscribingAndAudioErrorSetsAudioInitFailed() {
        val capture = FakeVoiceAudioCapture()
        val transcriber = FakeWhisperTranscriber()
        val controller = newController(capture, transcriber)

        controller.startListening(onStopSpeaking = {}, onTranscript = {})
        assertEquals(VoiceLoopState.Listening(isFollowUp = false), controller.state.value)

        controller.cancel()
        assertEquals(VoiceLoopState.Idle, controller.state.value)
        assertEquals(1, capture.stopCount)
        assertEquals(0, transcriber.transcribeCalls.get())

        controller.startListening(onStopSpeaking = {}, onTranscript = {})
        capture.lastOnError?.invoke("Microphone unavailable")
        val err = controller.state.value as VoiceLoopState.Error
        assertEquals(VoiceErrorKind.AUDIO_INIT_FAILED, err.kind)
        assertEquals("Microphone unavailable", err.message)

        controller.clearError()
        assertEquals(VoiceLoopState.Idle, controller.state.value)
        controller.release()

        // Sanity check tuned VAD thresholds
        assertTrue(AudioCapture.DEFAULT_SPEECH_THRESHOLD_RMS > AudioCapture.DEFAULT_SILENCE_THRESHOLD_RMS)
        assertTrue(AudioCapture.DEFAULT_SPEECH_THRESHOLD_RMS <= 0.03f)
    }
}
