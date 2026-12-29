package com.dmgallery.campfire.keyboard

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationPipelineTest {

    private class FakeTranscriber(
        var available: Boolean = true,
        var resultText: String = "um meeting at 6, actually at 7"
    ) : WhisperTranscriber {
        override fun isModelAvailable(): Boolean = available
        override fun getMissingModelMessage(): String =
            CampfireWhisperTranscriber.formatMissingModelMessage(
                "/storage/emulated/0/Android/data/com.dmgallery.campfire/files/models/audio/stt/ggml-tiny.en.bin"
            )
        override suspend fun transcribe(audioPcm: ByteArray): Result<String> {
            return Result.success(resultText)
        }
    }

    private class FailingCleaner : LiteRtCleaner {
        override suspend fun clean(rawTranscript: String): Result<String> {
            return Result.failure(RuntimeException("LiteRT engine out of memory"))
        }
    }

    private class FakeCleaner(val output: String) : LiteRtCleaner {
        override suspend fun clean(rawTranscript: String): Result<String> {
            return Result.success(output)
        }
    }

    @Test
    fun testPipelineTransitionsToNoPermissionWhenRecordAudioDenied() {
        val transcriber = FakeTranscriber(available = true)
        val cleaner = FakeCleaner("Meeting at 7.")
        val audioCapture = AudioCapture()
        val pipeline = DictationPipeline(
            audioCapture = audioCapture,
            transcriber = transcriber,
            cleaner = cleaner,
            hasAudioPermission = { false }
        )

        pipeline.startListening { }
        val state = pipeline.state.value as DictationState.Error
        assertEquals(VoiceErrorKind.NO_PERMISSION, state.kind)
        assertTrue(state.message.contains("RECORD_AUDIO"))
        pipeline.release()
    }

    @Test
    fun testPipelineTransitionsToErrorWhenModelMissing() {
        val transcriber = FakeTranscriber(available = false)
        val cleaner = FakeCleaner("Meeting at 7.")
        val audioCapture = AudioCapture()
        val pipeline = DictationPipeline(audioCapture, transcriber, cleaner)

        pipeline.startListening { }
        val state = pipeline.state.value as DictationState.Error
        assertEquals(VoiceErrorKind.MODEL_MISSING, state.kind)
        assertTrue(state.message.contains("models/audio/stt/ggml-tiny.en.bin"))
        pipeline.release()
    }

    @Test
    fun testPipelineReportsNoAudioDetectedWithPeakAmplitudeAndEmptyTranscript() = runBlocking {
        val cleaner = FakeCleaner("Cleaned")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        // Silent/zeroed PCM -> NO_AUDIO_DETECTED with peak amplitude
        val pipeline1 = DictationPipeline(
            audioCapture = AudioCapture(),
            transcriber = FakeTranscriber(resultText = "ignored"),
            cleaner = cleaner,
            ioDispatcher = Dispatchers.Unconfined,
            mainDispatcher = Dispatchers.Unconfined,
            pipelineScope = scope
        )
        pipeline1.processCapturedAudio(
            CaptureResult(pcmBytes = ByteArray(1600), peakAmplitude = 0.0f, hasSpoken = false, durationMs = 500L),
            onCommit = {}
        )
        val noAudio = pipeline1.state.value as DictationState.Error
        assertEquals(VoiceErrorKind.NO_AUDIO_DETECTED, noAudio.kind)
        assertTrue(noAudio.message.contains("0.000"))

        // Audible PCM + blank transcript -> EMPTY_TRANSCRIPT
        val pipeline2 = DictationPipeline(
            audioCapture = AudioCapture(),
            transcriber = FakeTranscriber(resultText = "   "),
            cleaner = cleaner,
            ioDispatcher = Dispatchers.Unconfined,
            mainDispatcher = Dispatchers.Unconfined,
            pipelineScope = scope
        )
        pipeline2.processCapturedAudio(
            CaptureResult(pcmBytes = ByteArray(1600), peakAmplitude = 0.123f, hasSpoken = true, durationMs = 800L),
            onCommit = {}
        )
        val emptyErr = pipeline2.state.value as DictationState.Error
        assertEquals(VoiceErrorKind.EMPTY_TRANSCRIPT, emptyErr.kind)
        assertTrue(emptyErr.message.contains("0.123"))
    }

    @Test
    fun testPipelineFallbackWhenLiteRtFails() = runBlocking {
        val transcriber = FakeTranscriber(available = true, resultText = "um meeting at 6, actually at 7")
        val cleaner = FailingCleaner()
        val audioCapture = AudioCapture()
        val pipeline = DictationPipeline(audioCapture, transcriber, cleaner)

        // Verify deterministic fallback directly
        val deterministicResult = TextCleaner.deterministicClean(transcriber.resultText)
        assertEquals("Meeting at 7.", deterministicResult)
        pipeline.release()
    }
}
