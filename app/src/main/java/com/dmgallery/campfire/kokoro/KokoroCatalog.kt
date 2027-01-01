package com.dmgallery.campfire.kokoro

/**
 * Verified model metadata and voice catalog for the Kokoro-82M ONNX spike.
 *
 * All model/voice/config files are downloaded at runtime into app-private storage.
 * No model binaries are bundled in assets or committed to git.
 */
object KokoroCatalog {
    const val MODEL_FILE_NAME = "kokoro-v1.0.int8.onnx"
    const val MODEL_URL =
        "https://github.com/thewh1teagle/kokoro-onnx/releases/download/model-files-v1.0/kokoro-v1.0.int8.onnx"
    // Release notes report ~114 MB; SourceForge mirror lists ~92.4 MB. Use conservative floor.
    const val MODEL_EXPECTED_MIN_BYTES = 80_000_000L
    const val MODEL_DISPLAY_SIZE = "~92–114 MB"

    const val VOICES_FILE_NAME = "voices-v1.0.bin"
    const val VOICES_URL =
        "https://github.com/thewh1teagle/kokoro-onnx/releases/download/model-files-v1.0/voices-v1.0.bin"
    const val VOICES_EXPECTED_BYTES = 28_214_398L
    const val VOICES_EXPECTED_SHA256 =
        "bca610b8308e8d99f32e6fe4197e7ec01679264efed0cac9140fe9c29f1fbf7d"
    const val VOICES_DISPLAY_SIZE = "28.2 MB"

    const val CONFIG_FILE_NAME = "config.json"
    const val CONFIG_URL =
        "https://huggingface.co/hexgrad/Kokoro-82M/resolve/main/config.json"
    const val CONFIG_EXPECTED_MIN_BYTES = 500L

    const val LICENSE_SUMMARY =
        "Kokoro-82M model/voices/config: Apache 2.0 (hexgrad). ONNX export wrapper: MIT (thewh1teagle/kokoro-onnx)."

    const val SAMPLE_RATE = 24_000
    const val STYLE_DIM = 256
    const val MAX_PHONEME_TOKENS = 510

    const val MIN_SPEED = 0.8f
    const val MAX_SPEED = 1.25f
    const val DEFAULT_SPEED = 1.0f
    const val DEFAULT_BLEND_PERCENT = 0f
    const val DEFAULT_VOICE_A = "af_heart"
    const val DEFAULT_VOICE_B = "am_michael"

    data class VoiceInfo(
        val id: String,
        val displayName: String,
        val accent: String,
        val gender: String
    ) {
        val label: String get() = "$id ($accent $gender)"
    }

    /** Complete set of 28 official Kokoro-82M v1.0 English voices. */
    val ENGLISH_VOICES: List<VoiceInfo> = listOf(
        // American Female (11)
        VoiceInfo("af_heart", "Heart", "US", "F"),
        VoiceInfo("af_alloy", "Alloy", "US", "F"),
        VoiceInfo("af_aoede", "Aoede", "US", "F"),
        VoiceInfo("af_bella", "Bella", "US", "F"),
        VoiceInfo("af_jessica", "Jessica", "US", "F"),
        VoiceInfo("af_kore", "Kore", "US", "F"),
        VoiceInfo("af_nicole", "Nicole", "US", "F"),
        VoiceInfo("af_nova", "Nova", "US", "F"),
        VoiceInfo("af_river", "River", "US", "F"),
        VoiceInfo("af_sarah", "Sarah", "US", "F"),
        VoiceInfo("af_sky", "Sky", "US", "F"),
        // American Male (9)
        VoiceInfo("am_adam", "Adam", "US", "M"),
        VoiceInfo("am_echo", "Echo", "US", "M"),
        VoiceInfo("am_eric", "Eric", "US", "M"),
        VoiceInfo("am_fenrir", "Fenrir", "US", "M"),
        VoiceInfo("am_liam", "Liam", "US", "M"),
        VoiceInfo("am_michael", "Michael", "US", "M"),
        VoiceInfo("am_onyx", "Onyx", "US", "M"),
        VoiceInfo("am_puck", "Puck", "US", "M"),
        VoiceInfo("am_santa", "Santa", "US", "M"),
        // British Female (4)
        VoiceInfo("bf_alice", "Alice", "UK", "F"),
        VoiceInfo("bf_emma", "Emma", "UK", "F"),
        VoiceInfo("bf_isabella", "Isabella", "UK", "F"),
        VoiceInfo("bf_lily", "Lily", "UK", "F"),
        // British Male (4)
        VoiceInfo("bm_daniel", "Daniel", "UK", "M"),
        VoiceInfo("bm_fable", "Fable", "UK", "M"),
        VoiceInfo("bm_george", "George", "UK", "M"),
        VoiceInfo("bm_lewis", "Lewis", "UK", "M")
    )

    val ENGLISH_VOICE_IDS: Set<String> = ENGLISH_VOICES.mapTo(LinkedHashSet()) { it.id }

    data class PresetLine(val label: String, val text: String)

    val PRESET_LINES: List<PresetLine> = listOf(
        PresetLine(
            label = "Warm greeting",
            text = "Hello! This is a quick voice audition for Campfire running completely on-device."
        ),
        PresetLine(
            label = "Hard (names, code, units)",
            text = "Ryan checked with Elena about framing 14 load-bearing 2x6 studs under IRC section R602.7, then logged `calcHeaderSpan()` in Kotlin 2.4. Can we pass inspection on Friday afternoon if the lumber arrives early, or should we reschedule the crew for Monday morning at 7:30?"
        ),
        PresetLine(
            label = "Storytelling",
            text = "The lantern sputtered against the rain as the heavy oak door creaked open, revealing a narrow stairwell winding deep beneath the old harbor."
        )
    )
}
