package com.dmgallery.campfire.assistant

import android.service.voice.VoiceInteractionService
import com.dmgallery.campfire.LlmEngineManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Android system service enabling Campfire to be selected as the phone's
 * Default Digital Assistant (triggered by holding the power/side button or home gesture).
 * Performs a single non-blocking preload when ready (no polling loop) and cancels on shutdown.
 */
class CampfireVoiceInteractionService : VoiceInteractionService() {

    private var serviceScope: CoroutineScope? = null

    override fun onReady() {
        super.onReady()
        serviceScope?.cancel()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        serviceScope = scope
        scope.launch {
            LlmEngineManager.preloadIfEligible(applicationContext)
        }
    }

    override fun onShutdown() {
        serviceScope?.cancel()
        serviceScope = null
        super.onShutdown()
    }
}
