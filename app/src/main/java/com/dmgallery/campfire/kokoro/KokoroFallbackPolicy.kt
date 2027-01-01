package com.dmgallery.campfire.kokoro

/**
 * Pure JVM fallback decision logic for choosing between Kokoro and Piper.
 */
enum class KokoroTtsBackend {
    PIPER,
    KOKORO
}

data class KokoroBackendDecision(
    val useKokoro: Boolean,
    val statusMessage: String?
)

object KokoroFallbackPolicy {
    const val STATUS_MISSING = "Kokoro model missing, using Piper"
    const val STATUS_CORRUPT = "Kokoro model incomplete/corrupt, using Piper"

    fun decide(
        preferredBackend: KokoroTtsBackend,
        modelStatus: KokoroModelStore.Status
    ): KokoroBackendDecision {
        return when (preferredBackend) {
            KokoroTtsBackend.PIPER -> KokoroBackendDecision(useKokoro = false, statusMessage = null)
            KokoroTtsBackend.KOKORO -> when (modelStatus) {
                is KokoroModelStore.Status.Ready ->
                    KokoroBackendDecision(useKokoro = true, statusMessage = null)
                is KokoroModelStore.Status.NotDownloaded ->
                    KokoroBackendDecision(useKokoro = false, statusMessage = STATUS_MISSING)
                is KokoroModelStore.Status.PartialOrCorrupt ->
                    KokoroBackendDecision(useKokoro = false, statusMessage = STATUS_CORRUPT)
            }
        }
    }
}
