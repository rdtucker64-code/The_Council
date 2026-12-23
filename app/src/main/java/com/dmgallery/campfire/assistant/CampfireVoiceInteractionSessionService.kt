package com.dmgallery.campfire.assistant

import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService

/**
 * Session service that creates an active assistant session when triggered by the side button.
 */
class CampfireVoiceInteractionSessionService : VoiceInteractionSessionService() {

    override fun onNewSession(args: Bundle?): VoiceInteractionSession {
        return CampfireAssistantSession(this)
    }
}
