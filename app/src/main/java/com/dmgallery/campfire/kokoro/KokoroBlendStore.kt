package com.dmgallery.campfire.kokoro

import android.content.Context

/**
 * Android SharedPreferences persistence for saved Kokoro blends, assigned assistant blend,
 * and active TTS backend preference (Kokoro vs Piper).
 */
class KokoroBlendStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadRepository(): KokoroBlendRepository {
        val raw = prefs.getString(KEY_LIBRARY_JSON, null)
        return KokoroBlendRepository.fromJson(raw)
    }

    fun saveRepository(repo: KokoroBlendRepository) {
        prefs.edit().putString(KEY_LIBRARY_JSON, repo.toJson()).apply()
    }

    fun getAssignedBlend(): SavedKokoroBlend = loadRepository().getAssignedAssistantBlend()

    fun getPreferredBackend(): KokoroTtsBackend {
        val raw = prefs.getString(KEY_BACKEND, KokoroTtsBackend.PIPER.name)
        return runCatching { KokoroTtsBackend.valueOf(raw ?: KokoroTtsBackend.PIPER.name) }
            .getOrDefault(KokoroTtsBackend.PIPER)
    }

    fun setPreferredBackend(backend: KokoroTtsBackend) {
        prefs.edit().putString(KEY_BACKEND, backend.name).apply()
    }

    companion object {
        private const val PREFS_NAME = "kokoro_spike_prefs"
        private const val KEY_LIBRARY_JSON = "blend_library_json"
        private const val KEY_BACKEND = "tts_backend"
    }
}
