package com.dmgallery.campfire.kokoro

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KokoroProductionTest {

    // ------------------------------------------------------------------ seeded presets & blend CRUD

    @Test
    fun seededPresets_matchExactRequestedRecipes() {
        val assistant = KokoroBlendPresets.ASSISTANT
        assertEquals("Assistant", assistant.name)
        assertEquals(2, assistant.voices.size)
        assertEquals("af_jessica", assistant.voices[0].voiceId)
        assertEquals(0.70f, assistant.voices[0].weight, 1e-5f)
        assertEquals("am_onyx", assistant.voices[1].voiceId)
        assertEquals(0.30f, assistant.voices[1].weight, 1e-5f)
        assertTrue(assistant.voices.all { it.voiceId in KokoroCatalog.ENGLISH_VOICE_IDS })

        val narrator = KokoroBlendPresets.NARRATOR
        assertEquals("Narrator", narrator.name)
        assertEquals(2, narrator.voices.size)
        assertEquals("am_santa", narrator.voices[0].voiceId)
        assertEquals(0.50f, narrator.voices[0].weight, 1e-5f)
        assertEquals("am_onyx", narrator.voices[1].voiceId)
        assertEquals(0.50f, narrator.voices[1].weight, 1e-5f)
        assertTrue(narrator.voices.all { it.voiceId in KokoroCatalog.ENGLISH_VOICE_IDS })
    }

    @Test
    fun blendNormalization_normalizesWeightsAndClampsSpeedAndPause() {
        val raw = SavedKokoroBlend(
            id = "custom",
            name = "  Warm  ",
            voices = listOf(
                KokoroVoiceWeight("af_heart", 3f),
                KokoroVoiceWeight("bm_george", 1f),
                KokoroVoiceWeight("invalid_voice", 99f),
                KokoroVoiceWeight("am_adam", -2f)
            ),
            speed = 2.0f,
            pauseScale = 0.1f
        ).normalized()

        assertEquals("Warm", raw.name)
        assertEquals(2, raw.voices.size)
        assertEquals(0.75f, raw.voices[0].weight, 1e-5f)
        assertEquals(0.25f, raw.voices[1].weight, 1e-5f)
        assertEquals(KokoroCatalog.MAX_SPEED, raw.speed, 1e-6f)
        assertEquals(KokoroSilenceTrimmer.MIN_PAUSE_SCALE, raw.pauseScale, 1e-6f)
    }

    @Test
    fun blendRepository_crudAndJsonRoundTrip() {
        val repo = KokoroBlendRepository()
        val created = repo.create(
            name = "Builder \"Pro\"",
            voices = listOf(
                KokoroVoiceWeight("af_bella", 6f),
                KokoroVoiceWeight("am_michael", 4f)
            ),
            speed = 1.12f,
            pauseScale = 0.75f,
            id = "blend_test1"
        )
        assertEquals(0.6f, created.voices[0].weight, 1e-5f)
        assertEquals(0.4f, created.voices[1].weight, 1e-5f)

        val renamed = repo.rename(created.id, "Workshop Voice")
        assertNotNull(renamed)
        assertEquals("Workshop Voice", renamed!!.name)

        val dup = repo.duplicate(created.id, newId = "blend_dup1")
        assertNotNull(dup)
        assertEquals("Workshop Voice Copy", dup!!.name)
        assertTrue(repo.setAssignedAssistantBlend(created.id))

        val restored = KokoroBlendRepository.fromJson(repo.toJson())
        assertEquals(4, restored.state.blends.size)
        assertEquals(created.id, restored.state.assignedAssistantBlendId)
        val restoredAssigned = restored.getAssignedAssistantBlend()
        assertEquals("Workshop Voice", restoredAssigned.name)
        assertEquals(1.12f, restoredAssigned.speed, 1e-5f)
        assertEquals(0.75f, restoredAssigned.pauseScale, 1e-5f)
    }

    @Test
    fun blendRepository_deleteAssignedFallsBackToNamedDefault() {
        val repo = KokoroBlendRepository()
        val custom = repo.create(
            name = "Temp Voice",
            voices = listOf(KokoroVoiceWeight("bf_emma", 1f)),
            id = "temp_1"
        )
        assertTrue(repo.setAssignedAssistantBlend(custom.id))
        assertEquals(custom.id, repo.getAssignedAssistantBlend().id)

        repo.delete(custom.id)
        assertEquals(KokoroBlendPresets.ASSISTANT_ID, repo.getAssignedAssistantBlend().id)

        // Delete Assistant too -> must fall back to remaining Narrator
        repo.delete(KokoroBlendPresets.ASSISTANT_ID)
        assertEquals(KokoroBlendPresets.NARRATOR_ID, repo.getAssignedAssistantBlend().id)

        // Delete last remaining blend -> must restore seeded Assistant, never empty
        repo.delete(KokoroBlendPresets.NARRATOR_ID)
        assertEquals(1, repo.state.blends.size)
        assertEquals(KokoroBlendPresets.ASSISTANT_ID, repo.getAssignedAssistantBlend().id)
    }

    @Test
    fun weightedBlendMath_renormalizesMultiVoiceMagnitude() {
        val v1 = floatArrayOf(4f, 0f, 0f)
        val v2 = floatArrayOf(0f, 4f, 0f)
        val v3 = floatArrayOf(0f, 0f, 4f)
        val blended = KokoroMath.blendWeightedStyleVectors(
            vectors = listOf(v1, v2, v3),
            weights = listOf(0.5f, 0.3f, 0.2f)
        )
        assertEquals(4.0, KokoroMath.l2Norm(blended), 1e-5)
    }

    // ------------------------------------------------------------------ silence-cap trimming

    @Test
    fun silenceTrimmer_capsLeadingTrailingAndInternalSilenceWithoutTouchingSpeech() {
        val sr = 1000 // 1 sample = 1 ms for crystal-clear math
        val leadSilence = FloatArray(300) { 0f }        // 300 ms leading
        val word1 = FloatArray(50) { 0.5f }             // 50 ms speech
        val midSilence = FloatArray(600) { 0.001f }     // 600 ms quiet gap (< threshold)
        val word2 = FloatArray(40) { -0.4f }            // 40 ms speech
        val trailSilence = FloatArray(700) { 0f }       // 700 ms trailing

        val input = leadSilence + word1 + midSilence + word2 + trailSilence
        val trimmed = KokoroSilenceTrimmer.trim(
            samples = input,
            sampleRate = sr,
            trailingPauseKind = KokoroSilenceTrimmer.PauseKind.SENTENCE, // 350 ms default
            pauseScale = 1.0f,
            threshold = 0.008f,
            guardMs = 25
        )

        // Expected: 25 (lead guard) + 50 (word1) + 350 (capped mid) + 40 (word2) + 350 (capped trail) = 815
        assertEquals(815, trimmed.size)

        // Speech samples untouched verbatim
        assertArrayEquals(word1, trimmed.copyOfRange(25, 75), 1e-6f)
        assertArrayEquals(word2, trimmed.copyOfRange(425, 465), 1e-6f)
    }

    @Test
    fun silenceTrimmer_scalesCeilingByPauseScaleAndKind() {
        val sr = 1000
        val speech = FloatArray(20) { 0.6f }
        val trail = FloatArray(500) { 0f }
        val input = speech + trail

        // Comma = 150 ms; at 0.5x = 75 ms
        val commaFast = KokoroSilenceTrimmer.trim(
            samples = input,
            sampleRate = sr,
            trailingPauseKind = KokoroSilenceTrimmer.PauseKind.COMMA,
            pauseScale = 0.5f,
            guardMs = 25
        )
        assertEquals(20 + 75, commaFast.size)

        // Clause = 250 ms; at 1.5x = 375 ms
        val clauseSlow = KokoroSilenceTrimmer.trim(
            samples = input,
            sampleRate = sr,
            trailingPauseKind = KokoroSilenceTrimmer.PauseKind.CLAUSE,
            pauseScale = 1.5f,
            guardMs = 25
        )
        assertEquals(20 + 375, clauseSlow.size)

        // All-silent buffer capped cleanly
        val allSilent = FloatArray(1000) { 0f }
        val cappedSilent = KokoroSilenceTrimmer.trim(
            samples = allSilent,
            sampleRate = sr,
            trailingPauseKind = KokoroSilenceTrimmer.PauseKind.SENTENCE,
            pauseScale = 1.0f
        )
        assertEquals(350, cappedSilent.size)
    }

    // ------------------------------------------------------------------ chunking abbreviations & decimals

    @Test
    fun chunker_doesNotSplitOnAbbreviationsDecimalsOrTimes() {
        val text = "Dr. Smith checked IRC section R602.7 for Kotlin 2.4 at 7:30 p.m. today. Next sentence, please!"
        val chunks = KokoroSentenceChunker.chunkWithPauses(text, maxChars = 220)
        assertEquals(2, chunks.size)
        assertEquals("Dr. Smith checked IRC section R602.7 for Kotlin 2.4 at 7:30 p.m. today.", chunks[0].text)
        assertEquals(KokoroSilenceTrimmer.PauseKind.SENTENCE, chunks[0].pauseKind)
        assertEquals("Next sentence, please!", chunks[1].text)
        assertEquals(KokoroSilenceTrimmer.PauseKind.SENTENCE, chunks[1].pauseKind)
    }

    @Test
    fun chunker_assignsCommaAndClausePauseKindsWhenSplittingLongSentence() {
        val text = "First long part of the sentence with several words, second part with even more words to force splitting; final clause here."
        val chunks = KokoroSentenceChunker.chunkWithPauses(text, maxChars = 60)
        assertTrue(chunks.size >= 3)
        assertEquals(KokoroSilenceTrimmer.PauseKind.COMMA, chunks[0].pauseKind)
        assertTrue(chunks.any { it.pauseKind == KokoroSilenceTrimmer.PauseKind.CLAUSE })
        assertEquals(KokoroSilenceTrimmer.PauseKind.SENTENCE, chunks.last().pauseKind)
    }

    // ------------------------------------------------------------------ fallback policy

    @Test
    fun fallbackPolicy_selectsKokoroOnlyWhenEnabledAndReady() {
        val ready = KokoroModelStore.Status.Ready(90_000_000L, 28_214_398L, 2_000L)
        val missing = KokoroModelStore.Status.NotDownloaded
        val corrupt = KokoroModelStore.Status.PartialOrCorrupt("truncated", 1_000L)

        val piperDecision = KokoroFallbackPolicy.decide(KokoroTtsBackend.PIPER, ready)
        assertFalse(piperDecision.useKokoro)
        assertNull(piperDecision.statusMessage)

        val kokoroReady = KokoroFallbackPolicy.decide(KokoroTtsBackend.KOKORO, ready)
        assertTrue(kokoroReady.useKokoro)
        assertNull(kokoroReady.statusMessage)

        val kokoroMissing = KokoroFallbackPolicy.decide(KokoroTtsBackend.KOKORO, missing)
        assertFalse(kokoroMissing.useKokoro)
        assertEquals("Kokoro model missing, using Piper", kokoroMissing.statusMessage)

        val kokoroCorrupt = KokoroFallbackPolicy.decide(KokoroTtsBackend.KOKORO, corrupt)
        assertFalse(kokoroCorrupt.useKokoro)
        assertEquals("Kokoro model incomplete/corrupt, using Piper", kokoroCorrupt.statusMessage)
    }
}
