package com.dmgallery.campfire.keyboard

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class WhisperEngineManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeWhisperNativeBridge(
        var nextHandle: Long = 100L,
        var initShouldFail: Boolean = false,
        var throwUnsatisfiedLinkOnInit: Boolean = false,
        var transcribeOutput: String? = "hello campfire",
        var transcribeDelayMs: Long = 0L
    ) : WhisperNativeBridge {
        val initCalls = AtomicInteger(0)
        val freeCalls = AtomicInteger(0)
        val transcribeCalls = AtomicInteger(0)
        val concurrentInFlight = AtomicInteger(0)
        val maxConcurrentInFlight = AtomicInteger(0)

        var lastModelPath: String? = null
        var lastFloatSamples: FloatArray? = null
        var lastThreads: Int = 0
        val freedHandles = mutableListOf<Long>()

        override fun initContext(modelPath: String): Long {
            initCalls.incrementAndGet()
            lastModelPath = modelPath
            if (throwUnsatisfiedLinkOnInit) {
                throw UnsatisfiedLinkError("libwhisper_jni.so not found")
            }
            if (initShouldFail) return 0L
            return nextHandle++
        }

        override fun freeContext(contextPtr: Long) {
            freeCalls.incrementAndGet()
            synchronized(freedHandles) {
                freedHandles.add(contextPtr)
            }
        }

        override fun transcribe(contextPtr: Long, audioData: FloatArray, numThreads: Int): String? {
            val active = concurrentInFlight.incrementAndGet()
            maxConcurrentInFlight.accumulateAndGet(active, ::maxOf)
            try {
                transcribeCalls.incrementAndGet()
                lastFloatSamples = audioData
                lastThreads = numThreads
                if (transcribeDelayMs > 0L) {
                    Thread.sleep(transcribeDelayMs)
                }
                return transcribeOutput
            } finally {
                concurrentInFlight.decrementAndGet()
            }
        }
    }

    private fun pcmForShorts(vararg values: Short): ByteArray {
        val out = ByteArray(values.size * 2)
        for (i in values.indices) {
            val v = values[i].toInt()
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun createDummyModel(name: String): File {
        return tempFolder.newFile(name).apply {
            writeBytes(ByteArray(32) { 1 })
        }
    }

    @Test
    fun pcm16LeToFloat32ConvertsSilenceExtremaOddLengthAndEmpty() {
        assertEquals(0, WhisperAudioConverter.pcm16LeToFloat32(ByteArray(0)).size)
        assertEquals(0, WhisperAudioConverter.pcm16LeToFloat32(byteArrayOf(0x7F)).size)

        val pcm = pcmForShorts(0, 16384, Short.MAX_VALUE, Short.MIN_VALUE)
        val floats = WhisperAudioConverter.pcm16LeToFloat32(pcm)
        assertEquals(4, floats.size)
        assertEquals(0.0f, floats[0], 1e-6f)
        assertEquals(0.5f, floats[1], 1e-6f)
        assertEquals(32767f / 32768f, floats[2], 1e-5f)
        assertEquals(-1.0f, floats[3], 1e-6f)

        // Odd trailing byte is safely ignored
        val oddPcm = pcm + byteArrayOf(0x55)
        val oddFloats = WhisperAudioConverter.pcm16LeToFloat32(oddPcm)
        assertEquals(4, oddFloats.size)
    }

    @Test
    fun sanitizeTranscriptStripsNonSpeechArtifactsAndNormalizesWhitespace() {
        assertEquals("", WhisperAudioConverter.sanitizeTranscript("  [BLANK_AUDIO]  "))
        assertEquals("", WhisperAudioConverter.sanitizeTranscript("(silence) [music]"))
        assertEquals(
            "Set an alarm for 7 am",
            WhisperAudioConverter.sanitizeTranscript("  [BLANK_AUDIO] Set   an alarm\n for 7 am (silence) ")
        )
    }

    @Test
    fun modelIsLoadedOnceAndCachedAcrossMultipleTranscriptions() = runBlocking {
        val bridge = FakeWhisperNativeBridge(transcribeOutput = "turn on the lights")
        val session = WhisperEngineSession(bridge = bridge, ioDispatcher = Dispatchers.Unconfined, idleTimeoutMs = 0L)
        val model = createDummyModel("ggml-tiny.en.bin")
        val pcm = pcmForShorts(1000, -1000, 2000, -2000)

        val r1 = session.transcribe(model, pcm)
        val r2 = session.transcribe(model, pcm)

        assertTrue(r1.isSuccess)
        assertTrue(r2.isSuccess)
        assertEquals("turn on the lights", r1.getOrNull())
        assertEquals(1, bridge.initCalls.get())
        assertEquals(2, bridge.transcribeCalls.get())
        assertEquals(0, bridge.freeCalls.get())
        assertEquals(WhisperEngineSession.DEFAULT_NUM_THREADS, bridge.lastThreads)
        assertEquals(4, bridge.lastFloatSamples?.size)
        assertTrue(session.isLoaded)
        session.unload()
    }

    @Test
    fun modelReloadsWhenPathOrLastModifiedChanges() = runBlocking {
        val bridge = FakeWhisperNativeBridge()
        val session = WhisperEngineSession(bridge = bridge, ioDispatcher = Dispatchers.Unconfined, idleTimeoutMs = 0L)
        val tiny = createDummyModel("ggml-tiny.en.bin")
        val base = createDummyModel("ggml-base.en.bin")
        val pcm = pcmForShorts(500, -500)

        session.transcribe(tiny, pcm)
        assertEquals(1, bridge.initCalls.get())
        assertEquals(0, bridge.freeCalls.get())

        // Switch model file -> frees old handle (100L) and loads new one (101L)
        session.transcribe(base, pcm)
        assertEquals(2, bridge.initCalls.get())
        assertEquals(1, bridge.freeCalls.get())
        assertEquals(listOf(100L), bridge.freedHandles)

        // Update lastModified on same file -> frees old handle (101L) and reloads
        assertTrue(base.setLastModified(base.lastModified() + 5000L))
        session.transcribe(base, pcm)
        assertEquals(3, bridge.initCalls.get())
        assertEquals(2, bridge.freeCalls.get())
        assertEquals(listOf(100L, 101L), bridge.freedHandles)
        session.unload()
    }

    @Test
    fun concurrentCallsAreSerializedWithZeroOverlap() = runBlocking {
        val bridge = FakeWhisperNativeBridge(transcribeDelayMs = 40L, transcribeOutput = "ok")
        val session = WhisperEngineSession(bridge = bridge, ioDispatcher = Dispatchers.IO, idleTimeoutMs = 0L)
        val model = createDummyModel("ggml-tiny.en.bin")
        val pcm = pcmForShorts(2000, -2000)

        val results = (1..4).map {
            async(Dispatchers.Default) { session.transcribe(model, pcm) }
        }.awaitAll()

        assertTrue(results.all { it.isSuccess && it.getOrNull() == "ok" })
        assertEquals(1, bridge.initCalls.get())
        assertEquals(4, bridge.transcribeCalls.get())
        assertEquals(1, bridge.maxConcurrentInFlight.get())
        session.unload()
    }

    @Test
    fun unloadFreesContextAndSubsequentTranscribeReloadsCleanly() = runBlocking {
        val bridge = FakeWhisperNativeBridge()
        val session = WhisperEngineSession(bridge = bridge, ioDispatcher = Dispatchers.Unconfined, idleTimeoutMs = 0L)
        val model = createDummyModel("ggml-tiny.en.bin")
        val pcm = pcmForShorts(1200, -1200)

        session.transcribe(model, pcm)
        assertTrue(session.isLoaded)

        session.unload()
        assertFalse(session.isLoaded)
        assertEquals(1, bridge.freeCalls.get())

        // Second unload is a safe no-op
        session.unload()
        assertEquals(1, bridge.freeCalls.get())

        // Next transcribe reloads lazily
        val r = session.transcribe(model, pcm)
        assertTrue(r.isSuccess)
        assertTrue(session.isLoaded)
        assertEquals(2, bridge.initCalls.get())
        session.unload()
    }

    @Test
    fun idleTimeoutAutomaticallyUnloadsContext() = runBlocking {
        val bridge = FakeWhisperNativeBridge()
        val session = WhisperEngineSession(
            bridge = bridge,
            ioDispatcher = Dispatchers.IO,
            idleTimeoutMs = 80L
        )
        val model = createDummyModel("ggml-tiny.en.bin")
        val pcm = pcmForShorts(1500, -1500)

        session.transcribe(model, pcm)
        assertTrue(session.isLoaded)

        delay(250L)
        assertFalse(session.isLoaded)
        assertEquals(1, bridge.freeCalls.get())
    }

    @Test
    fun nonSpeechOutputProducesEmptyStringPreservingEmptyTranscriptFlow() = runBlocking {
        val bridge = FakeWhisperNativeBridge(transcribeOutput = " [BLANK_AUDIO] ")
        val session = WhisperEngineSession(bridge = bridge, ioDispatcher = Dispatchers.Unconfined, idleTimeoutMs = 0L)
        val model = createDummyModel("ggml-tiny.en.bin")
        val pcm = pcmForShorts(4000, -4000)

        val res = session.transcribe(model, pcm)
        assertTrue(res.isSuccess)
        assertEquals("", res.getOrNull())
        session.unload()
    }

    @Test
    fun corruptModelZeroHandleAndNativeDecodeNullReturnFailure() = runBlocking {
        val model = createDummyModel("ggml-tiny.en.bin")
        val pcm = pcmForShorts(3000, -3000)

        val badModelBridge = FakeWhisperNativeBridge(initShouldFail = true)
        val session1 = WhisperEngineSession(bridge = badModelBridge, ioDispatcher = Dispatchers.Unconfined, idleTimeoutMs = 0L)
        val r1 = session1.transcribe(model, pcm)
        assertTrue(r1.isFailure)
        assertTrue(r1.exceptionOrNull()?.message?.contains("corrupt") == true)
        assertFalse(session1.isLoaded)

        val nullDecodeBridge = FakeWhisperNativeBridge(transcribeOutput = null)
        val session2 = WhisperEngineSession(bridge = nullDecodeBridge, ioDispatcher = Dispatchers.Unconfined, idleTimeoutMs = 0L)
        val r2 = session2.transcribe(model, pcm)
        assertTrue(r2.isFailure)
        assertTrue(r2.exceptionOrNull()?.message?.contains("transcription failed") == true)
        // Context remains cached and recoverable on next call
        assertTrue(session2.isLoaded)
        nullDecodeBridge.transcribeOutput = "recovered"
        val r3 = session2.transcribe(model, pcm)
        assertTrue(r3.isSuccess)
        assertEquals("recovered", r3.getOrNull())
        session2.unload()
    }

    @Test
    fun unsatisfiedLinkErrorReturnsFailureWithoutCrashing() = runBlocking {
        val bridge = FakeWhisperNativeBridge(throwUnsatisfiedLinkOnInit = true)
        val session = WhisperEngineSession(bridge = bridge, ioDispatcher = Dispatchers.Unconfined, idleTimeoutMs = 0L)
        val model = createDummyModel("ggml-tiny.en.bin")
        val pcm = pcmForShorts(2500, -2500)

        val res = session.transcribe(model, pcm)
        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull()?.message?.contains("Native Whisper library failed to load") == true)
        assertFalse(session.isLoaded)
    }
}
