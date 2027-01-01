package com.dmgallery.campfire.kokoro

import java.util.UUID

/**
 * A weighted voice component inside a saved Kokoro blend recipe.
 */
data class KokoroVoiceWeight(
    val voiceId: String,
    val weight: Float
)

/**
 * Named saved Kokoro voice blend recipe with normalized weights, speed, and pause ceiling scale.
 */
data class SavedKokoroBlend(
    val id: String,
    val name: String,
    val voices: List<KokoroVoiceWeight>,
    val speed: Float = KokoroCatalog.DEFAULT_SPEED,
    val pauseScale: Float = KokoroSilenceTrimmer.DEFAULT_PAUSE_SCALE
) {
    fun normalized(): SavedKokoroBlend {
        val valid = voices
            .filter { it.voiceId in KokoroCatalog.ENGLISH_VOICE_IDS && it.weight > 0f && !it.weight.isNaN() }
        val base = if (valid.isNotEmpty()) valid else listOf(
            KokoroVoiceWeight("af_jessica", 0.7f),
            KokoroVoiceWeight("am_onyx", 0.3f)
        )
        val sum = base.sumOf { it.weight.toDouble() }.toFloat()
        val normalizedVoices = if (sum > 0f) {
            base.map { KokoroVoiceWeight(it.voiceId, it.weight / sum) }
        } else {
            listOf(KokoroVoiceWeight("af_jessica", 0.7f), KokoroVoiceWeight("am_onyx", 0.3f))
        }
        return copy(
            name = name.trim().ifBlank { "Untitled Blend" },
            voices = normalizedVoices,
            speed = KokoroMath.clampSpeed(speed),
            pauseScale = KokoroSilenceTrimmer.clampPauseScale(pauseScale)
        )
    }

    val primaryVoiceA: String get() = voices.firstOrNull()?.voiceId ?: KokoroCatalog.DEFAULT_VOICE_A
    val primaryVoiceB: String get() = voices.getOrNull(1)?.voiceId ?: primaryVoiceA
    val blendPercentForUi: Float
        get() = if (voices.size < 2) 0f else ((voices[1].weight / (voices[0].weight + voices[1].weight)) * 100f).coerceIn(0f, 100f)

    fun summaryLabel(): String {
        return voices.joinToString(" + ") { vw ->
            "${(vw.weight * 100f).toInt()}% ${vw.voiceId}"
        }
    }
}

/**
 * Persisted collection of saved blends + the currently assigned assistant blend ID.
 */
data class KokoroBlendLibraryState(
    val blends: List<SavedKokoroBlend>,
    val assignedAssistantBlendId: String
) {
    fun normalized(): KokoroBlendLibraryState {
        val normBlends = if (blends.isEmpty()) {
            KokoroBlendPresets.SEEDED
        } else {
            blends.map { it.normalized() }
        }
        val assigned = if (normBlends.any { it.id == assignedAssistantBlendId }) {
            assignedAssistantBlendId
        } else {
            KokoroBlendPresets.fallbackAssignedId(normBlends)
        }
        return KokoroBlendLibraryState(normBlends, assigned)
    }

    fun assignedBlend(): SavedKokoroBlend {
        val n = normalized()
        return n.blends.firstOrNull { it.id == n.assignedAssistantBlendId } ?: n.blends.first()
    }
}

object KokoroBlendPresets {
    const val ASSISTANT_ID = "preset_assistant"
    const val NARRATOR_ID = "preset_narrator"

    /**
     * Exact seeded recipes requested by Ryan:
     *  - Assistant: 70% af_jessica + 30% am_onyx (default assistant voice when Kokoro is enabled)
     *  - Narrator:  50% am_santa   + 50% am_onyx
     */
    val ASSISTANT = SavedKokoroBlend(
        id = ASSISTANT_ID,
        name = "Assistant",
        voices = listOf(
            KokoroVoiceWeight("af_jessica", 0.70f),
            KokoroVoiceWeight("am_onyx", 0.30f)
        ),
        speed = 1.0f,
        pauseScale = 1.0f
    )

    val NARRATOR = SavedKokoroBlend(
        id = NARRATOR_ID,
        name = "Narrator",
        voices = listOf(
            KokoroVoiceWeight("am_santa", 0.50f),
            KokoroVoiceWeight("am_onyx", 0.50f)
        ),
        speed = 1.0f,
        pauseScale = 1.0f
    )

    val SEEDED: List<SavedKokoroBlend> = listOf(ASSISTANT, NARRATOR)

    fun fallbackAssignedId(blends: List<SavedKokoroBlend>): String {
        return blends.firstOrNull { it.id == ASSISTANT_ID }?.id
            ?: blends.firstOrNull { it.name.equals("Assistant", ignoreCase = true) }?.id
            ?: blends.first().id
    }
}

/**
 * Pure Kotlin CRUD repository for saved Kokoro blends with JSON serialization
 * (zero Android/org.json dependency so it is 100% JVM-testable).
 */
class KokoroBlendRepository(
    initialState: KokoroBlendLibraryState = KokoroBlendLibraryState(
        blends = KokoroBlendPresets.SEEDED,
        assignedAssistantBlendId = KokoroBlendPresets.ASSISTANT_ID
    )
) {
    var state: KokoroBlendLibraryState = initialState.normalized()
        private set

    fun create(
        name: String,
        voices: List<KokoroVoiceWeight>,
        speed: Float = KokoroCatalog.DEFAULT_SPEED,
        pauseScale: Float = KokoroSilenceTrimmer.DEFAULT_PAUSE_SCALE,
        id: String = "blend_${UUID.randomUUID().toString().take(8)}"
    ): SavedKokoroBlend {
        val blend = SavedKokoroBlend(id, name, voices, speed, pauseScale).normalized()
        state = state.copy(blends = state.blends + blend).normalized()
        return blend
    }

    fun update(blend: SavedKokoroBlend): SavedKokoroBlend {
        val norm = blend.normalized()
        val updated = state.blends.map { if (it.id == norm.id) norm else it }
        state = state.copy(blends = updated).normalized()
        return norm
    }

    fun rename(id: String, newName: String): SavedKokoroBlend? {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return null
        val target = state.blends.firstOrNull { it.id == id } ?: return null
        return update(target.copy(name = trimmed))
    }

    fun duplicate(id: String, newId: String = "blend_${UUID.randomUUID().toString().take(8)}"): SavedKokoroBlend? {
        val target = state.blends.firstOrNull { it.id == id } ?: return null
        val copyName = "${target.name} Copy"
        return create(copyName, target.voices, target.speed, target.pauseScale, newId)
    }

    /**
     * Deletes a blend by ID. If it is the currently assigned assistant blend,
     * automatically falls back to "Assistant" (or first remaining blend).
     * Deleting the very last remaining blend resets to the seeded default.
     */
    fun delete(id: String): KokoroBlendLibraryState {
        val remaining = state.blends.filterNot { it.id == id }
        state = if (remaining.isEmpty()) {
            KokoroBlendLibraryState(
                blends = listOf(KokoroBlendPresets.ASSISTANT),
                assignedAssistantBlendId = KokoroBlendPresets.ASSISTANT_ID
            )
        } else {
            val nextAssigned = if (state.assignedAssistantBlendId == id) {
                KokoroBlendPresets.fallbackAssignedId(remaining)
            } else {
                state.assignedAssistantBlendId
            }
            KokoroBlendLibraryState(remaining, nextAssigned).normalized()
        }
        return state
    }

    fun setAssignedAssistantBlend(id: String): Boolean {
        if (state.blends.none { it.id == id }) return false
        state = state.copy(assignedAssistantBlendId = id).normalized()
        return true
    }

    fun getAssignedAssistantBlend(): SavedKokoroBlend = state.assignedBlend()

    fun toJson(): String = KokoroBlendJson.encode(state)

    companion object {
        fun fromJson(raw: String?): KokoroBlendRepository {
            val decoded = KokoroBlendJson.decode(raw)
            return KokoroBlendRepository(decoded)
        }
    }
}

/**
 * Minimal, strict JSON encoder/decoder for `KokoroBlendLibraryState`.
 * Self-contained so unit tests never depend on Android stubbed `org.json`.
 */
object KokoroBlendJson {

    fun encode(state: KokoroBlendLibraryState): String {
        val n = state.normalized()
        val sb = StringBuilder()
        sb.append("{\"assigned\":")
        appendJsonString(sb, n.assignedAssistantBlendId)
        sb.append(",\"blends\":[")
        n.blends.forEachIndexed { idx, blend ->
            if (idx > 0) sb.append(',')
            sb.append("{\"id\":")
            appendJsonString(sb, blend.id)
            sb.append(",\"name\":")
            appendJsonString(sb, blend.name)
            sb.append(",\"speed\":").append(blend.speed)
            sb.append(",\"pauseScale\":").append(blend.pauseScale)
            sb.append(",\"voices\":[")
            blend.voices.forEachIndexed { vIdx, vw ->
                if (vIdx > 0) sb.append(',')
                sb.append("{\"voiceId\":")
                appendJsonString(sb, vw.voiceId)
                sb.append(",\"weight\":").append(vw.weight)
                sb.append('}')
            }
            sb.append("]}")
        }
        sb.append("]}")
        return sb.toString()
    }

    fun decode(raw: String?): KokoroBlendLibraryState {
        val fallback = KokoroBlendLibraryState(
            blends = KokoroBlendPresets.SEEDED,
            assignedAssistantBlendId = KokoroBlendPresets.ASSISTANT_ID
        )
        if (raw.isNullOrBlank()) return fallback
        return runCatching {
            val assigned = Regex(""""assigned"\s*:\s*"((?:\\.|[^"\\])*)"""")
                .find(raw)?.groupValues?.get(1)?.let(::unescapeJson)
                ?: KokoroBlendPresets.ASSISTANT_ID

            val blendsArrStart = raw.indexOf("\"blends\"")
            if (blendsArrStart < 0) return fallback
            val arrOpen = raw.indexOf('[', blendsArrStart)
            if (arrOpen < 0) return fallback
            val arrClose = findMatchingBracket(raw, arrOpen, '[', ']')
            if (arrClose < 0) return fallback
            val arrBody = raw.substring(arrOpen + 1, arrClose)

            val blendObjects = splitTopLevelObjects(arrBody)
            val parsedBlends = blendObjects.mapNotNull { obj ->
                val id = extractString(obj, "id") ?: return@mapNotNull null
                val name = extractString(obj, "name") ?: "Blend"
                val speed = extractFloat(obj, "speed") ?: KokoroCatalog.DEFAULT_SPEED
                val pauseScale = extractFloat(obj, "pauseScale") ?: KokoroSilenceTrimmer.DEFAULT_PAUSE_SCALE
                val voicesIdx = obj.indexOf("\"voices\"")
                val voices = if (voicesIdx >= 0) {
                    val vOpen = obj.indexOf('[', voicesIdx)
                    val vClose = if (vOpen >= 0) findMatchingBracket(obj, vOpen, '[', ']') else -1
                    if (vOpen >= 0 && vClose >= 0) {
                        splitTopLevelObjects(obj.substring(vOpen + 1, vClose)).mapNotNull { vObj ->
                            val vid = extractString(vObj, "voiceId") ?: return@mapNotNull null
                            val w = extractFloat(vObj, "weight") ?: return@mapNotNull null
                            KokoroVoiceWeight(vid, w)
                        }
                    } else emptyList()
                } else emptyList()
                SavedKokoroBlend(id, name, voices, speed, pauseScale).normalized()
            }
            if (parsedBlends.isEmpty()) fallback
            else KokoroBlendLibraryState(parsedBlends, assigned).normalized()
        }.getOrDefault(fallback)
    }

    private fun extractString(obj: String, key: String): String? {
        return Regex(""""$key"\s*:\s*"((?:\\.|[^"\\])*)"""")
            .find(obj)?.groupValues?.get(1)?.let(::unescapeJson)
    }

    private fun extractFloat(obj: String, key: String): Float? {
        return Regex(""""$key"\s*:\s*(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)""")
            .find(obj)?.groupValues?.get(1)?.toFloatOrNull()
    }

    private fun findMatchingBracket(s: String, openIdx: Int, open: Char, close: Char): Int {
        var depth = 0
        var inStr = false
        var escape = false
        for (i in openIdx until s.length) {
            val c = s[i]
            if (inStr) {
                if (escape) escape = false
                else if (c == '\\') escape = true
                else if (c == '"') inStr = false
            } else {
                when (c) {
                    '"' -> inStr = true
                    open -> depth++
                    close -> {
                        depth--
                        if (depth == 0) return i
                    }
                }
            }
        }
        return -1
    }

    private fun splitTopLevelObjects(body: String): List<String> {
        val out = ArrayList<String>()
        var depth = 0
        var start = -1
        var inStr = false
        var escape = false
        for (i in body.indices) {
            val c = body[i]
            if (inStr) {
                if (escape) escape = false
                else if (c == '\\') escape = true
                else if (c == '"') inStr = false
            } else {
                when (c) {
                    '"' -> inStr = true
                    '{' -> {
                        if (depth == 0) start = i
                        depth++
                    }
                    '}' -> {
                        depth--
                        if (depth == 0 && start >= 0) {
                            out.add(body.substring(start, i + 1))
                            start = -1
                        }
                    }
                }
            }
        }
        return out
    }

    private fun appendJsonString(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) {
            when (c) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(c)
            }
        }
        sb.append('"')
    }

    private fun unescapeJson(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (val next = s[i + 1]) {
                    '\\' -> sb.append('\\')
                    '"' -> sb.append('"')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    else -> sb.append(next)
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }
}
