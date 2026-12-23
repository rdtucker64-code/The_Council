package com.dmgallery.campfire.assistant

import android.service.voice.VoiceInteractionService

/**
 * Android system service enabling Campfire to be selected as the phone's
 * Default Digital Assistant (triggered by holding the power/side button or home gesture).
 */
class CampfireVoiceInteractionService : VoiceInteractionService() {

    override fun onReady() {
        super.onReady()
    }

    override fun onShutdown() {
        super.onShutdown()
    }
}
