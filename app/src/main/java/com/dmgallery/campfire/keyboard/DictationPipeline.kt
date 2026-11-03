package com.dmgallery.campfire.keyboard

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * State machine managing the on-device dictation flow:
 * Idle -> Listening -> Transcribing -> Cleaning -> Committed (or Error).
 * All capture, transcription, and LLM cleaning execute strictly off the main thread.
 */
class DictationPipeline(
    val audioCapture: AudioCapture,
    val transcriber: WhisperTranscriber,
    val cleaner: LiteRtCleaner
) {
    companion object {
        const val TAG = "DictationPipeline"
    }

    private val pipelineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow<DictationState>(DictationState.Idle)
    val state: StateFlow<DictationState> = _state.asStateFlow()

    val amplitude: StateFlow<Float> = audioCapture.amplitude

    fun startListening(onCommit: (String) -> Unit) {
        if (_state.value is DictationState.Listening) return

        if (!transcriber.isModelAvailable()) {
            _state.value = DictationState.Error(transcriber.getMissingModelMessage())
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
                _state.value = DictationState.Error(errMsg)
            }
        )
    }

    fun stopAndProcess(onCommit: (String) -> Unit) {
        if (_state.value !is DictationState.Listening) return

        pipelineScope.launch {
            val audioBytes = audioCapture.stop()
            if (audioBytes.isEmpty()) {
                _state.value = DictationState.Idle
                return@launch
            }

            // Phase 1: Transcribing
            _state.value = DictationState.Transcribing
            val transcribeResult = withContext(Dispatchers.IO) {
                transcriber.transcribe(audioBytes)
            }

            if (transcribeResult.isFailure) {
                val err = transcribeResult.exceptionOrNull()?.message ?: "Whisper transcription failed."
                Log.e(TAG, "Transcription error: $err")
                _state.value = DictationState.Error(err)
                return@launch
            }

            val rawTranscript = transcribeResult.getOrNull().orEmpty().trim()
            if (rawTranscript.isBlank()) {
                _state.value = DictationState.Idle
                return@launch
            }

            // Phase 2: Cleaning
            _state.value = DictationState.Cleaning
            val cleanedText = withContext(Dispatchers.IO) {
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
            withContext(Dispatchers.Main) {
                onCommit(finalText)
            }
        }
    }

    fun commitRawIfAvailable(onCommit: (String) -> Unit) {
        val curr = _state.value
        if (curr is DictationState.Error && !curr.rawTranscript.isNullOrBlank()) {
            val raw = curr.rawTranscript
            _state.value = DictationState.Committed(raw)
            pipelineScope.launch(Dispatchers.Main) {
                onCommit(raw)
            }
        }
    }

    fun cancel() {
        audioCapture.stop()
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
