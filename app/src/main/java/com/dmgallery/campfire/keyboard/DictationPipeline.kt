package com.dmgallery.campfire.keyboard

import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * State machine managing the on-device dictation flow:
 * Idle -> Listening -> Transcribing -> Cleaning -> Committed (or specific Error).
 * All capture, transcription, and LLM cleaning execute strictly off the main thread.
 */
class DictationPipeline(
    val audioCapture: AudioCapture,
    val transcriber: WhisperTranscriber,
    val cleaner: LiteRtCleaner,
    private val hasAudioPermission: () -> Boolean = { true },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
    private val pipelineScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
) {
    companion object {
        const val TAG = "DictationPipeline"
        const val NO_PERMISSION_MESSAGE =
            "Microphone permission (RECORD_AUDIO) is not granted. Open The Council or Android App Settings to allow microphone access."

        fun formatNoAudioMessage(peakAmplitude: Float): String {
            return String.format(
                Locale.US,
                "No audio detected (peak amplitude: %.3f). Check microphone permission, mute switch, or speak closer.",
                peakAmplitude
            )
        }

        fun formatEmptyTranscriptMessage(peakAmplitude: Float): String {
            return String.format(
                Locale.US,
                "Empty transcript — Whisper returned no text (peak amplitude: %.3f). Try speaking more clearly.",
                peakAmplitude
            )
        }
    }

    private val _state = MutableStateFlow<DictationState>(DictationState.Idle)
    val state: StateFlow<DictationState> = _state.asStateFlow()

    val amplitude: StateFlow<Float> = audioCapture.amplitude

    fun startListening(onCommit: (String) -> Unit) {
        if (_state.value is DictationState.Listening) return

        if (!hasAudioPermission()) {
            _state.value = DictationState.Error(
                message = NO_PERMISSION_MESSAGE,
                kind = VoiceErrorKind.NO_PERMISSION
            )
            return
        }

        if (!transcriber.isModelAvailable()) {
            _state.value = DictationState.Error(
                message = transcriber.getMissingModelMessage(),
                kind = VoiceErrorKind.MODEL_MISSING
            )
            return
        }

        _state.value = DictationState.Listening

        audioCapture.start(
            scope = pipelineScope,
            onSilenceTimeout = {
                pipelineScope.launch {
                    stopAndProcess(onCommit)
                }
            },
            onError = { errMsg ->
                _state.value = DictationState.Error(
                    message = errMsg,
                    kind = VoiceErrorKind.AUDIO_INIT_FAILED
                )
            }
        )
    }

    fun stopAndProcess(onCommit: (String) -> Unit) {
        if (_state.value !is DictationState.Listening) return

        pipelineScope.launch {
            val capture = audioCapture.stopWithMetrics()
            processCapturedAudio(capture, onCommit)
        }
    }

    internal suspend fun processCapturedAudio(
        capture: CaptureResult,
        onCommit: (String) -> Unit
    ) {
        if (capture.pcmBytes.isEmpty() || capture.peakAmplitude < AudioCapture.MIN_AUDIBLE_PEAK_AMPLITUDE) {
            _state.value = DictationState.Error(
                message = formatNoAudioMessage(capture.peakAmplitude),
                kind = VoiceErrorKind.NO_AUDIO_DETECTED,
                peakAmplitude = capture.peakAmplitude
            )
            return
        }

        // Phase 1: Transcribing
        _state.value = DictationState.Transcribing
        val transcribeResult = withContext(ioDispatcher) {
            try {
                transcriber.transcribe(capture.pcmBytes)
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

        if (transcribeResult.isFailure) {
            val err = transcribeResult.exceptionOrNull()?.message ?: "Whisper transcription failed."
            Log.e(TAG, "Transcription error: $err")
            _state.value = DictationState.Error(
                message = err,
                kind = VoiceErrorKind.TRANSCRIPTION_FAILED,
                peakAmplitude = capture.peakAmplitude
            )
            return
        }

        val rawTranscript = transcribeResult.getOrNull().orEmpty().trim()
        if (rawTranscript.isBlank()) {
            _state.value = DictationState.Error(
                message = formatEmptyTranscriptMessage(capture.peakAmplitude),
                kind = VoiceErrorKind.EMPTY_TRANSCRIPT,
                peakAmplitude = capture.peakAmplitude
            )
            return
        }

        // Phase 2: Cleaning
        _state.value = DictationState.Cleaning
        val cleanedText = withContext(ioDispatcher) {
            try {
                val cleanResult = cleaner.clean(rawTranscript)
                if (cleanResult.isSuccess && cleanResult.getOrNull()?.isNotBlank() == true) {
                    cleanResult.getOrNull()!!
                } else {
                    Log.w(TAG, "LiteRT cleanup returned empty or error, falling back to deterministic cleaner.")
                    TextCleaner.deterministicClean(rawTranscript)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "LiteRT cleanup threw exception: ${t.message}. Falling back to deterministic cleaner.")
                TextCleaner.deterministicClean(rawTranscript)
            }
        }

        val finalText = cleanedText.ifBlank { rawTranscript }

        // Phase 3: Committed
        _state.value = DictationState.Committed(finalText)
        withContext(mainDispatcher) {
            onCommit(finalText)
        }
    }

    fun commitRawIfAvailable(onCommit: (String) -> Unit) {
        val curr = _state.value
        if (curr is DictationState.Error && !curr.rawTranscript.isNullOrBlank()) {
            val raw = curr.rawTranscript
            _state.value = DictationState.Committed(raw)
            pipelineScope.launch(mainDispatcher) {
                onCommit(raw)
            }
        }
    }

    fun cancel() {
        audioCapture.stopWithMetrics()
        _state.value = DictationState.Idle
    }

    fun reset() {
        _state.value = DictationState.Idle
    }

    fun release() {
        audioCapture.release()
        pipelineScope.cancel()
    }
}
