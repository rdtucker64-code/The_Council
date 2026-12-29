package com.dmgallery.campfire.keyboard

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import kotlin.math.sqrt

/**
 * Snapshot returned when an AudioCapture recording session stops.
 */
data class CaptureResult(
    val pcmBytes: ByteArray,
    val peakAmplitude: Float,
    val hasSpoken: Boolean,
    val durationMs: Long
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CaptureResult) return false
        return pcmBytes.contentEquals(other.pcmBytes) &&
            peakAmplitude == other.peakAmplitude &&
            hasSpoken == other.hasSpoken &&
            durationMs == other.durationMs
    }

    override fun hashCode(): Int {
        var result = pcmBytes.contentHashCode()
        result = 31 * result + peakAmplitude.hashCode()
        result = 31 * result + hasSpoken.hashCode()
        result = 31 * result + durationMs.hashCode()
        return result
    }
}

/**
 * Captures 16 kHz, mono, PCM 16-bit audio via AudioRecord.
 * Computes RMS amplitude (0.0..1.0), tracks peak amplitude across the capture,
 * and detects user speech, trailing silence, and optional no-speech timeout.
 */
class AudioCapture(
    private val silenceThresholdRms: Float = DEFAULT_SILENCE_THRESHOLD_RMS,
    private val speechThresholdRms: Float = DEFAULT_SPEECH_THRESHOLD_RMS,
    private val silenceTimeoutMs: Long = DEFAULT_SILENCE_TIMEOUT_MS
) {
    companion object {
        const val TAG = "AudioCapture"
        const val SAMPLE_RATE = 16000
        const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT

        /**
         * Tunable default VAD thresholds (normalized against 16384.0f).
         * Calibrated so soft conversational speech reliably crosses speechThresholdRms
         * while typical room noise stays below silenceThresholdRms.
         */
        const val DEFAULT_SILENCE_THRESHOLD_RMS = 0.015f
        const val DEFAULT_SPEECH_THRESHOLD_RMS = 0.025f
        const val DEFAULT_SILENCE_TIMEOUT_MS = 5000L

        /**
         * Minimum peak normalized RMS required to consider audio actually present.
         * Catches all-zero PCM buffers (e.g. Android privacy mic switch or blocked capture).
         */
        const val MIN_AUDIBLE_PEAK_AMPLITUDE = 0.002f
    }

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private var audioRecord: AudioRecord? = null
    private var recordingJob: Job? = null
    private val audioBufferStream = ByteArrayOutputStream()

    @Volatile
    var isRecording: Boolean = false
        private set

    @Volatile
    var hasSpoken: Boolean = false
        private set

    @Volatile
    var peakAmplitude: Float = 0f
        private set

    private var silenceStartTimestamp: Long = 0L
    private var startTimestampMs: Long = 0L

    @SuppressLint("MissingPermission")
    fun start(
        scope: CoroutineScope,
        onSilenceTimeout: () -> Unit,
        onError: (String) -> Unit,
        noSpeechTimeoutMs: Long = 0L,
        onNoSpeechTimeout: (() -> Unit)? = null
    ) {
        if (isRecording) return

        val minBufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        if (minBufferSize <= 0) {
            onError("Invalid audio buffer size ($minBufferSize) for 16kHz mono PCM16 recording.")
            return
        }

        val bufferSize = (minBufferSize * 2).coerceAtLeast(3200) // ~100ms chunks
        val record = createInitializedAudioRecord(bufferSize)
        if (record == null) {
            onError("AudioRecord failed to initialize (16kHz mono PCM16, VOICE_RECOGNITION/MIC). Microphone may be unavailable or in use.")
            return
        }
        audioRecord = record

        synchronized(audioBufferStream) {
            audioBufferStream.reset()
        }
        hasSpoken = false
        peakAmplitude = 0f
        silenceStartTimestamp = 0L
        startTimestampMs = System.currentTimeMillis()
        _amplitude.value = 0f

        try {
            record.startRecording()
        } catch (e: Exception) {
            try { record.release() } catch (_: Exception) {}
            audioRecord = null
            onError("Failed to start AudioRecord: ${e.message}")
            return
        }

        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            try { record.release() } catch (_: Exception) {}
            audioRecord = null
            onError("AudioRecord did not enter RECORDSTATE_RECORDING (state=${record.recordingState}).")
            return
        }

        isRecording = true

        recordingJob = scope.launch(Dispatchers.IO) {
            val shortBuffer = ShortArray(bufferSize / 2)
            val byteBuffer = ByteArray(bufferSize)

            while (isActive && isRecording) {
                val readShorts = record.read(shortBuffer, 0, shortBuffer.size)
                if (readShorts > 0) {
                    var sumSquare = 0.0
                    for (i in 0 until readShorts) {
                        val sample = shortBuffer[i].toDouble()
                        sumSquare += sample * sample

                        val s = shortBuffer[i].toInt()
                        byteBuffer[i * 2] = (s and 0xFF).toByte()
                        byteBuffer[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
                    }

                    synchronized(audioBufferStream) {
                        audioBufferStream.write(byteBuffer, 0, readShorts * 2)
                    }

                    val meanSquare = sumSquare / readShorts
                    val rms = sqrt(meanSquare).toFloat()
                    val normalized = (rms / 16384.0f).coerceIn(0f, 1f)
                    _amplitude.value = normalized
                    if (normalized > peakAmplitude) {
                        peakAmplitude = normalized
                    }

                    val now = System.currentTimeMillis()

                    if (normalized >= speechThresholdRms) {
                        hasSpoken = true
                        silenceStartTimestamp = 0L
                    } else if (hasSpoken && normalized < silenceThresholdRms) {
                        if (silenceStartTimestamp == 0L) {
                            silenceStartTimestamp = now
                        } else if (now - silenceStartTimestamp >= silenceTimeoutMs) {
                            Log.d(TAG, "Speech detected followed by ${silenceTimeoutMs}ms silence (peak=$peakAmplitude). Auto-stopping.")
                            onSilenceTimeout()
                            break
                        }
                    } else if (hasSpoken) {
                        silenceStartTimestamp = 0L
                    } else if (noSpeechTimeoutMs > 0L && now - startTimestampMs >= noSpeechTimeoutMs) {
                        Log.d(TAG, "No speech detected within ${noSpeechTimeoutMs}ms window (peak=$peakAmplitude). Stopping follow-up.")
                        (onNoSpeechTimeout ?: onSilenceTimeout)()
                        break
                    }
                } else if (readShorts == AudioRecord.ERROR_INVALID_OPERATION ||
                    readShorts == AudioRecord.ERROR_BAD_VALUE ||
                    readShorts == AudioRecord.ERROR_DEAD_OBJECT
                ) {
                    Log.e(TAG, "AudioRecord read error: $readShorts")
                    isRecording = false
                    onError("Microphone stream interrupted (AudioRecord error $readShorts).")
                    break
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createInitializedAudioRecord(bufferSize: Int): AudioRecord? {
        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )
        for (source in sources) {
            var candidate: AudioRecord? = null
            try {
                candidate = AudioRecord(
                    source,
                    SAMPLE_RATE,
                    CHANNEL_CONFIG,
                    AUDIO_FORMAT,
                    bufferSize
                )
                if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                    Log.i(TAG, "AudioRecord initialized with source=$source bufferSize=$bufferSize")
                    return candidate
                }
                Log.w(TAG, "AudioRecord source=$source state=${candidate.state}; releasing and trying fallback.")
                candidate.release()
            } catch (e: Exception) {
                Log.w(TAG, "AudioRecord source=$source threw ${e.javaClass.simpleName}: ${e.message}")
                try { candidate?.release() } catch (_: Exception) {}
            }
        }
        return null
    }

    fun stop(): ByteArray = stopWithMetrics().pcmBytes

    fun stopWithMetrics(): CaptureResult {
        isRecording = false
        recordingJob?.cancel()
        recordingJob = null

        try {
            audioRecord?.let { rec ->
                if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    rec.stop()
                }
                rec.release()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Exception stopping AudioRecord: ${e.message}")
        } finally {
            audioRecord = null
        }

        _amplitude.value = 0f

        val bytes = synchronized(audioBufferStream) {
            val out = audioBufferStream.toByteArray()
            audioBufferStream.reset()
            out
        }
        val duration = if (startTimestampMs > 0L) (System.currentTimeMillis() - startTimestampMs).coerceAtLeast(0L) else 0L
        val peak = peakAmplitude
        val spoken = hasSpoken
        Log.i(TAG, "Capture stopped: bytes=${bytes.size}, durationMs=$duration, peak=${"%.4f".format(peak)}, hasSpoken=$spoken")
        return CaptureResult(
            pcmBytes = bytes,
            peakAmplitude = peak,
            hasSpoken = spoken,
            durationMs = duration
        )
    }

    fun release() {
        stopWithMetrics()
    }
}
