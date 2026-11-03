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
 * Captures 16 kHz, mono, PCM 16-bit audio via AudioRecord.
 * Computes RMS amplitude (0.0..1.0) and detects user speech / trailing silence.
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
         * Tunable default thresholds.
         */
        const val DEFAULT_SILENCE_THRESHOLD_RMS = 0.035f
        const val DEFAULT_SPEECH_THRESHOLD_RMS = 0.065f
        const val DEFAULT_SILENCE_TIMEOUT_MS = 5000L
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

    private var silenceStartTimestamp: Long = 0L

    @SuppressLint("MissingPermission")
    fun start(
        scope: CoroutineScope,
        onSilenceTimeout: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (isRecording) return

        val minBufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        if (minBufferSize <= 0) {
            onError("Invalid audio buffer size for 16kHz mono PCM16 recording.")
            return
        }

        val bufferSize = (minBufferSize * 2).coerceAtLeast(3200) // ~100ms chunks
        try {
            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                bufferSize
            )
        } catch (e: Exception) {
            onError("Could not initialize AudioRecord: ${e.message}")
            return
        }

        val record = audioRecord
        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
            onError("AudioRecord failed to initialize. Microphone may be unavailable.")
            return
        }

        audioBufferStream.reset()
        hasSpoken = false
        silenceStartTimestamp = 0L
        _amplitude.value = 0f

        try {
            record.startRecording()
        } catch (e: Exception) {
            onError("Failed to start AudioRecord: ${e.message}")
            return
        }

        isRecording = true

        recordingJob = scope.launch(Dispatchers.IO) {
            val shortBuffer = ShortArray(bufferSize / 2)
            val byteBuffer = ByteArray(bufferSize)

            while (isActive && isRecording) {
                val readShorts = record.read(shortBuffer, 0, shortBuffer.size)
                if (readShorts > 0) {
                    // Compute RMS amplitude
                    var sumSquare = 0.0
                    for (i in 0 until readShorts) {
                        val sample = shortBuffer[i].toDouble()
                        sumSquare += sample * sample

                        // Convert short to little-endian bytes for PCM16 stream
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

                    // Speech and Silence detection logic:
                    val now = System.currentTimeMillis()

                    if (normalized >= speechThresholdRms) {
                        hasSpoken = true
                        silenceStartTimestamp = 0L
                    } else if (hasSpoken && normalized < silenceThresholdRms) {
                        // User has previously spoken and is currently quiet
                        if (silenceStartTimestamp == 0L) {
                            silenceStartTimestamp = now
                        } else if (now - silenceStartTimestamp >= silenceTimeoutMs) {
                            Log.d(TAG, "Speech detected followed by >5s silence. Triggering auto-stop.")
                            onSilenceTimeout()
                            break
                        }
                    } else if (hasSpoken) {
                        // In between speech threshold and silence threshold
                        silenceStartTimestamp = 0L
                    }
                    // If user has not spoken yet (hasSpoken == false), do NOT auto-stop
                } else if (readShorts == AudioRecord.ERROR_INVALID_OPERATION || readShorts == AudioRecord.ERROR_BAD_VALUE) {
                    Log.e(TAG, "AudioRecord read error: $readShorts")
                }
            }
        }
    }

    fun stop(): ByteArray {
        isRecording = false
        recordingJob?.cancel()
        recordingJob = null

        try {
            audioRecord?.stop()
            audioRecord?.release()
        } catch (e: Exception) {
            Log.w(TAG, "Exception stopping AudioRecord: ${e.message}")
        } finally {
            audioRecord = null
        }

        _amplitude.value = 0f

        return synchronized(audioBufferStream) {
            val bytes = audioBufferStream.toByteArray()
            audioBufferStream.reset()
            bytes
        }
    }

    fun release() {
        stop()
    }
}
