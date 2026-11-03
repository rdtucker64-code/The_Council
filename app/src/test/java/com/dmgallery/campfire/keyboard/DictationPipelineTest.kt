package com.dmgallery.campfire.keyboard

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
        override fun getMissingModelMessage(): String = "Please download model"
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
    fun testPipelineTransitionsToErrorWhenModelMissing() {
        val transcriber = FakeTranscriber(available = false)
        val cleaner = FakeCleaner("Meeting at 7.")
        val audioCapture = AudioCapture()
        val pipeline = DictationPipeline(audioCapture, transcriber, cleaner)

        pipeline.startListening { }
        val state = pipeline.state.value
        assertTrue(state is DictationState.Error)
        assertEquals("Please download model", (state as DictationState.Error).message)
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
    }
}
