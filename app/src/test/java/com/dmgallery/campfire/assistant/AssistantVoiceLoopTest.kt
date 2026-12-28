package com.dmgallery.campfire.assistant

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
        var pcmToReturn: ByteArray = byteArrayOf(1, 2, 3, 4)
    ) : VoiceAudioCapture {
        private val _amplitude = MutableStateFlow(0f)
        override val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

        var startCount = 0
        var stopCount = 0
        var releaseCount = 0
        var lastOnSilenceTimeout: (() -> Unit)? = null
        var lastOnError: ((String) -> Unit)? = null

        override fun start(
            scope: CoroutineScope,
            onSilenceTimeout: () -> Unit,
            onError: (String) -> Unit
        ) {
            startCount++
            lastOnSilenceTimeout = onSilenceTimeout
            lastOnError = onError
        }

        override fun stop(): ByteArray {
            stopCount++
            return pcmToReturn
        }

        override fun release() {
            releaseCount++
        }
    }

    private class FakeWhisperTranscriber(
        var available: Boolean = true,
        var missingMessage: String = "Download Whisper in Model Manager",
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
    fun autoSpeakDefaultsOnForVoiceTurnsAndOffForTypedTurns() {
        assertTrue(
            AutoSpeakPolicy.shouldAutoSpeak(
                isVoiceInitiated = true,
                userToggleOverride = null,
                profileDefaultAutoSpeak = false
            )
        )
        assertFalse(
            AutoSpeakPolicy.shouldAutoSpeak(
                isVoiceInitiated = false,
                userToggleOverride = null,
                profileDefaultAutoSpeak = false
            )
        )
        assertTrue(
            AutoSpeakPolicy.shouldAutoSpeak(
                isVoiceInitiated = false,
                userToggleOverride = null,
                profileDefaultAutoSpeak = true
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
    fun startListeningStopsSpeakingImmediatelyEvenIfModelMissing() {
        val capture = FakeVoiceAudioCapture()
        val transcriber = FakeWhisperTranscriber(available = false, missingMessage = "Whisper missing")
        val controller = newController(capture, transcriber)

        var stopSpeakingCalls = 0
        controller.startListening(
            onStopSpeaking = { stopSpeakingCalls++ },
            onTranscript = {}
        )

        assertEquals(1, stopSpeakingCalls)
        assertEquals(0, capture.startCount)
        val state = controller.state.value
        assertTrue(state is VoiceLoopState.Error)
        assertEquals("Whisper missing", (state as VoiceLoopState.Error).message)
        controller.release()
    }

    @Test
    fun tapToTalkCapturesTranscribesAndSkipsLlmCleanup() = runBlocking {
        assertFalse(AssistantVoiceLoopController.LLM_CLEANUP_ENABLED_FOR_VOICE_COMMANDS)

        val pcm = byteArrayOf(10, 20, 30, 40)
        val capture = FakeVoiceAudioCapture(pcmToReturn = pcm)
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
        assertEquals(VoiceLoopState.Listening, controller.state.value)

        controller.stopAndTranscribe {
            deliveredTranscript = it
            latch.countDown()
        }

        assertTrue(latch.await(2, TimeUnit.SECONDS))
        // Raw trimmed Whisper output delivered directly without LLM rewrite/cleanup.
        assertEquals("um set an alarm for 6 actually 7", deliveredTranscript)
        assertArrayEquals(pcm, transcriber.lastAudioPcm)
        assertEquals(1, transcriber.transcribeCalls.get())
        assertEquals(VoiceLoopState.Idle, controller.state.value)
        controller.release()
    }

    @Test
    fun silenceTimeoutAutoStopsAndOnlyTranscribesOnce() {
        val capture = FakeVoiceAudioCapture()
        val transcriber = FakeWhisperTranscriber(result = Result.success("what is on my calendar"))
        val controller = newController(capture, transcriber)

        var deliveredCount = 0
        controller.startListening(
            onStopSpeaking = {},
            onTranscript = { deliveredCount++ }
        )

        capture.lastOnSilenceTimeout?.invoke()
        // A second manual stop right after timeout must be a safe no-op.
        controller.stopAndTranscribe { deliveredCount++ }

        assertEquals(1, transcriber.transcribeCalls.get())
        assertEquals(1, deliveredCount)
        assertEquals(VoiceLoopState.Idle, controller.state.value)
        controller.release()
    }

    @Test
    fun emptyAudioBlankTranscriptAndFailureReportErrorsWithoutSending() {
        val emptyCapture = FakeVoiceAudioCapture(pcmToReturn = ByteArray(0))
        val transcriber = FakeWhisperTranscriber(result = Result.success("ignored"))
        val controller1 = newController(emptyCapture, transcriber)
        var sentCount = 0

        controller1.startListening(onStopSpeaking = {}, onTranscript = { sentCount++ })
        controller1.stopAndTranscribe { sentCount++ }
        assertEquals(0, sentCount)
        assertEquals(0, transcriber.transcribeCalls.get())
        assertEquals(
            VoiceLoopState.Error(AssistantVoiceLoopController.EMPTY_AUDIO_MESSAGE),
            controller1.state.value
        )
        controller1.release()

        val blankCapture = FakeVoiceAudioCapture()
        val blankTranscriber = FakeWhisperTranscriber(result = Result.success("   "))
        val controller2 = newController(blankCapture, blankTranscriber)
        controller2.startListening(onStopSpeaking = {}, onTranscript = { sentCount++ })
        controller2.stopAndTranscribe { sentCount++ }
        assertEquals(0, sentCount)
        assertEquals(
            VoiceLoopState.Error(AssistantVoiceLoopController.EMPTY_TRANSCRIPT_MESSAGE),
            controller2.state.value
        )
        controller2.release()

        val failCapture = FakeVoiceAudioCapture()
        val failTranscriber = FakeWhisperTranscriber(result = Result.failure(IllegalStateException("decoder error")))
        val controller3 = newController(failCapture, failTranscriber)
        controller3.startListening(onStopSpeaking = {}, onTranscript = { sentCount++ })
        controller3.stopAndTranscribe { sentCount++ }
        assertEquals(0, sentCount)
        assertEquals(VoiceLoopState.Error("decoder error"), controller3.state.value)
        controller3.release()
    }

    @Test
    fun cancelStopsCaptureWithoutTranscribingAndAudioErrorSetsErrorState() {
        val capture = FakeVoiceAudioCapture()
        val transcriber = FakeWhisperTranscriber()
        val controller = newController(capture, transcriber)

        controller.startListening(onStopSpeaking = {}, onTranscript = {})
        assertEquals(VoiceLoopState.Listening, controller.state.value)

        controller.cancel()
        assertEquals(VoiceLoopState.Idle, controller.state.value)
        assertEquals(1, capture.stopCount)
        assertEquals(0, transcriber.transcribeCalls.get())

        controller.startListening(onStopSpeaking = {}, onTranscript = {})
        capture.lastOnError?.invoke("Microphone unavailable")
        assertEquals(VoiceLoopState.Error("Microphone unavailable"), controller.state.value)

        controller.clearError()
        assertEquals(VoiceLoopState.Idle, controller.state.value)
        controller.release()
    }
}
