package com.dmgallery.campfire.assistant

import android.content.Intent
import android.os.RemoteException
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * Minimal RecognitionService stub required by Android's VoiceInteractionServiceInfo
 * so The Council / Campfire Assistant appears in Settings > Default digital assistant app.
 *
 * The assistant overlay handles its own speech input and TTS via CampfireVoiceEngine,
 * so external speech-recognition requests fail cleanly with ERROR_CLIENT.
 */
class CampfireRecognitionService : RecognitionService() {

    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        handleStartListening { errorCode ->
            try {
                listener?.error(errorCode)
            } catch (_: RemoteException) {
                // Caller disconnected before error callback could be delivered.
            }
        }
    }

    override fun onCancel(listener: Callback?) {
        // No active recognition session to cancel.
    }

    override fun onStopListening(listener: Callback?) {
        // No active recognition session to stop.
    }

    internal fun handleStartListening(onError: (Int) -> Unit) {
        onError(ERROR_CODE)
    }

    companion object {
        const val ERROR_CODE: Int = SpeechRecognizer.ERROR_CLIENT
    }
}
