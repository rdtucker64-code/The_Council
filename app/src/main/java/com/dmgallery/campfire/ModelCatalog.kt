package com.dmgallery.campfire

import androidx.compose.runtime.mutableStateListOf

enum class ModelKind {
    LLM, IMAGE, CHESS, STT, TTS, ZIM
}

data class ModelFileSpec(
    val url: String,
    val fileName: String,
    /**
     * Approximate size in bytes used for initial disk space availability checks
     * before live Content-Length is retrieved from the remote server.
     */
    val expectedSize: Long = 0L
)

data class ModelCatalogEntry(
    val id: String,
    val displayName: String,
    val kind: ModelKind,
    val files: List<ModelFileSpec>,
    val unzip: Boolean = false,
    val creditText: String,
    val relativeSubDir: String = "" // relative to app files dir
)

private fun piperVoice(locale: String, name: String, quality: String = "medium"): List<ModelFileSpec> {
    val lang = locale.substringBefore("_")
    val base = "$locale-$name-$quality"
    return listOf(
        ModelFileSpec(
            url = "https://huggingface.co/rhasspy/piper-voices/resolve/main/$lang/$locale/$name/$quality/$base.onnx",
            fileName = "$base.onnx",
            expectedSize = if (quality == "low") 28000000L else 63000000L
        ),
        ModelFileSpec(
            url = "https://huggingface.co/rhasspy/piper-voices/resolve/main/$lang/$locale/$name/$quality/$base.onnx.json",
            fileName = "$base.onnx.json",
            expectedSize = 5000L
        )
    )
}

object ModelCatalog {
    fun getChipsetSuffix(soc: String = android.os.Build.SOC_MODEL): String {
        val cleanSoc = soc.uppercase().trim()
        val chipsetMap = mapOf(
            "SM8475" to "8gen1",
            "SM8450" to "8gen1",
            "SM8550" to "8gen2",
            "SM8550P" to "8gen2",
            "QCS8550" to "8gen2",
            "QCM8550" to "8gen2",
            "SM8650" to "8gen2",
            "SM8650P" to "8gen2",
            "SM8750" to "8gen2",
            "SM8750P" to "8gen2",
            "SM8850" to "8gen2",
            "SM8850P" to "8gen2",
            "SM8735" to "8gen2",
            "SM8845" to "8gen2",
            "SM8950" to "8gen2",
            "SM8975" to "8gen2",
        )
        return chipsetMap[cleanSoc] ?: if (cleanSoc.startsWith("SM8") || cleanSoc.startsWith("SM7")) "8gen2" else "min"
    }

    val entries = mutableStateListOf<ModelCatalogEntry>(
        ModelCatalogEntry(
            id = "gemma_4_e2b",
            displayName = "Gemma 4 E2B-it (Medium LLM)",
            kind = ModelKind.LLM,
            files = listOf(
                ModelFileSpec(
                    url = "https://huggingface.co/Manoj-1Kumar/gemma-4-E2B-it-litertlm/resolve/main/gemma-4-E2B-it.litertlm",
                    fileName = "gemma-4-E2B-it.litertlm",
                    expectedSize = 2500000000L
                )
            ),
            unzip = false,
            creditText = "Gemma by Google, LiteRT format for on-device inference.",
            relativeSubDir = ""
        ),
        ModelCatalogEntry(
            id = "qwen3_06b",
            displayName = "Qwen 3 0.6B-it (Small LLM)",
            kind = ModelKind.LLM,
            files = listOf(
                ModelFileSpec(
                    url = "https://huggingface.co/emmkei/Qwen3-0.6B.litertlm/resolve/main/Qwen3-0.6B.litertlm",
                    fileName = "Qwen3-0.6B-Instruct.litertlm",
                    expectedSize = 614000000L
                )
            ),
            unzip = false,
            creditText = "Qwen3 by Alibaba Cloud, LiteRT format.",
            relativeSubDir = ""
        ),
        ModelCatalogEntry(
            id = "gemma_4_e4b",
            displayName = "Gemma 4 E4B-it (Large LLM)",
            kind = ModelKind.LLM,
            files = listOf(
                ModelFileSpec(
                    url = "https://huggingface.co/chjian007/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm",
                    fileName = "gemma-4-E4B-it.litertlm",
                    expectedSize = 3600000000L
                )
            ),
            unzip = false,
            creditText = "Gemma by Google, large 4B capacity LiteRT format.",
            relativeSubDir = ""
        ),
        ModelCatalogEntry(
            id = "cyber_realistic_v10_dmd2",
            displayName = "CyberRealistic v10 DMD2 (SDXL QNN NPU)",
            kind = ModelKind.IMAGE,
            files = listOf(
                ModelFileSpec(
                    url = "https://huggingface.co/xororz/sdxl-qnn/resolve/main/cyber_realistic_v10_dmd2_qnn2.28_8gen3.zip",
                    fileName = "cyber_realistic_v10_dmd2_qnn2.28_8gen3.zip",
                    expectedSize = 4200000000L
                )
            ),
            unzip = true,
            creditText = "CyberRealistic v10 with DMD2 distillation for 1024x1024 generation on Qualcomm Hexagon NPU (Snapdragon 8 Gen 3 / 8 Elite). 4 steps ultra fast.",
            relativeSubDir = "models/image/cyber_realistic_v10_dmd2"
        ),
        ModelCatalogEntry(
            id = "cyber_realistic_v10",
            displayName = "CyberRealistic v10 (SDXL QNN NPU)",
            kind = ModelKind.IMAGE,
            files = listOf(
                ModelFileSpec(
                    url = "https://huggingface.co/xororz/sdxl-qnn/resolve/main/cyber_realistic_v10_qnn2.28_8gen3.zip",
                    fileName = "cyber_realistic_v10_qnn2.28_8gen3.zip",
                    expectedSize = 4200000000L
                )
            ),
            unzip = true,
            creditText = "CyberRealistic v10 standard SDXL on Qualcomm Hexagon NPU (1024x1024).",
            relativeSubDir = "models/image/cyber_realistic_v10"
        ),
        ModelCatalogEntry(
            id = "illustrious_v16_dmd2",
            displayName = "Illustrious v16 DMD2 (SDXL QNN NPU)",
            kind = ModelKind.IMAGE,
            files = listOf(
                ModelFileSpec(
                    url = "https://huggingface.co/xororz/sdxl-qnn/resolve/main/illustrious_v16_dmd2_qnn2.28_8gen3.zip",
                    fileName = "illustrious_v16_dmd2_qnn2.28_8gen3.zip",
                    expectedSize = 4200000000L
                )
            ),
            unzip = true,
            creditText = "Illustrious v16 anime style with DMD2 distillation for 1024x1024 generation on Qualcomm Hexagon NPU.",
            relativeSubDir = "models/image/illustrious_v16_dmd2"
        ),
        ModelCatalogEntry(
            id = "illustrious_v16",
            displayName = "Illustrious v16 (SDXL QNN NPU)",
            kind = ModelKind.IMAGE,
            files = listOf(
                ModelFileSpec(
                    url = "https://huggingface.co/xororz/sdxl-qnn/resolve/main/illustrious_v16_qnn2.28_8gen3.zip",
                    fileName = "illustrious_v16_qnn2.28_8gen3.zip",
                    expectedSize = 4200000000L
                )
            ),
            unzip = true,
            creditText = "Illustrious v16 standard SDXL on Qualcomm Hexagon NPU (1024x1024).",
            relativeSubDir = "models/image/illustrious_v16"
        ),
        ModelCatalogEntry(
            id = "absolute_reality_qnn_npu",
            displayName = "Absolute Reality v1.8.1 (Qualcomm QNN Hexagon NPU)",
            kind = ModelKind.IMAGE,
            files = listOf(
                ModelFileSpec(
                    url = "https://huggingface.co/xororz/sd-qnn/resolve/main/AbsoluteReality_qnn2.28_8gen2.zip",
                    fileName = "AbsoluteReality_qnn2.28_8gen2.zip",
                    expectedSize = 1100000000L
                )
            ),
            unzip = true,
            creditText = "Pre-compiled Qualcomm QNN HTP context binaries (UNet, VAE) + MNN CLIP text encoder for Snapdragon NPU acceleration. 10-second fast generation.",
            relativeSubDir = "models/image/absolute_reality_qnn"
        ),
        ModelCatalogEntry(
            id = "anythingv5_qnn_npu",
            displayName = "Anything V5.0 (Qualcomm QNN Hexagon NPU)",
            kind = ModelKind.IMAGE,
            files = listOf(
                ModelFileSpec(
                    url = "https://huggingface.co/xororz/sd-qnn/resolve/main/AnythingV5_qnn2.28_8gen2.zip",
                    fileName = "AnythingV5_qnn2.28_8gen2.zip",
                    expectedSize = 1100000000L
                )
            ),
            unzip = true,
            creditText = "Anime style pre-compiled Qualcomm QNN HTP context binaries for Snapdragon NPU acceleration.",
            relativeSubDir = "models/image/anythingv5_qnn"
        ),
        ModelCatalogEntry(
            id = "qteamix_qnn_npu",
            displayName = "QteaMix (Qualcomm QNN Hexagon NPU)",
            kind = ModelKind.IMAGE,
            files = listOf(
                ModelFileSpec(
                    url = "https://huggingface.co/xororz/sd-qnn/resolve/main/QteaMix_qnn2.28_8gen2.zip",
                    fileName = "QteaMix_qnn2.28_8gen2.zip",
                    expectedSize = 1100000000L
                )
            ),
            unzip = true,
            creditText = "Chibi/cute style pre-compiled Qualcomm QNN HTP context binaries for Snapdragon NPU acceleration.",
            relativeSubDir = "models/image/qteamix_qnn"
        ),
        ModelCatalogEntry(
            id = "chilloutmix_qnn_npu",
            displayName = "ChilloutMix (Qualcomm QNN Hexagon NPU)",
            kind = ModelKind.IMAGE,
            files = listOf(
                ModelFileSpec(
                    url = "https://huggingface.co/xororz/sd-qnn/resolve/main/ChilloutMix_qnn2.28_8gen2.zip",
                    fileName = "ChilloutMix_qnn2.28_8gen2.zip",
                    expectedSize = 1100000000L
                )
            ),
            unzip = true,
            creditText = "Realistic portrait pre-compiled Qualcomm QNN HTP context binaries for Snapdragon NPU acceleration.",
            relativeSubDir = "models/image/chilloutmix_qnn"
        ),
        ModelCatalogEntry(
            id = "cuteyukimix_qnn_npu",
            displayName = "CuteYukiMix (Qualcomm QNN Hexagon NPU)",
            kind = ModelKind.IMAGE,
            files = listOf(
                ModelFileSpec(
                    url = "https://huggingface.co/xororz/sd-qnn/resolve/main/CuteYukiMix_qnn2.28_8gen2.zip",
                    fileName = "CuteYukiMix_qnn2.28_8gen2.zip",
                    expectedSize = 1100000000L
                )
            ),
            unzip = true,
            creditText = "Cute anime style pre-compiled Qualcomm QNN HTP context binaries for Snapdragon NPU acceleration.",
            relativeSubDir = "models/image/cuteyukimix_qnn"
        ),
        ModelCatalogEntry(
            id = "absolute_reality",
            displayName = "Absolute Reality v1.8.1 (SD 1.5 - GPU/CPU Fallback)",
            kind = ModelKind.IMAGE,
            files = listOf(
                ModelFileSpec(
                    url = "https://huggingface.co/Lykon/AbsoluteReality/resolve/main/AbsoluteReality_1.8.1_pruned.safetensors",
                    fileName = "absolute-reality.safetensors",
                    expectedSize = 2132624354L
                )
            ),
            unzip = false,
            creditText = "Absolute Reality by Lykon. Photorealistic fine-tune of Stable Diffusion 1.5. Runs with Adreno OpenCL GPU or multi-threaded CPU fallback via ggml. Note: does not run on QNN NPU.",
            relativeSubDir = "models/image/absolute_reality"
        ),
        ModelCatalogEntry(
            id = "maia_1100",
            displayName = "Maia 1100 (Human-like Bot)",
            kind = ModelKind.CHESS,
            files = listOf(
                ModelFileSpec(
                    url = "https://github.com/CSSLab/maia-chess/raw/master/maia_weights/maia-1100.pb.gz",
                    fileName = "maia-1100.pb.gz",
                    expectedSize = 0L
                )
            ),
            unzip = false,
            creditText = "Maia Chess by CSSLab / University of Toronto. Trained on millions of human games to predict human moves at 1100 Elo.",
            relativeSubDir = "models/chess"
        ),
        ModelCatalogEntry(
            id = "maia_1300",
            displayName = "Maia 1300 (Human-like Bot)",
            kind = ModelKind.CHESS,
            files = listOf(
                ModelFileSpec(
                    url = "https://github.com/CSSLab/maia-chess/raw/master/maia_weights/maia-1300.pb.gz",
                    fileName = "maia-1300.pb.gz",
                    expectedSize = 0L
                )
            ),
            unzip = false,
            creditText = "Maia Chess by CSSLab / University of Toronto. Trained on millions of human games to predict human moves at 1300 Elo.",
            relativeSubDir = "models/chess"
        ),
        ModelCatalogEntry(
            id = "maia_1500",
            displayName = "Maia 1500 (Human-like Bot)",
            kind = ModelKind.CHESS,
            files = listOf(
                ModelFileSpec(
                    url = "https://github.com/CSSLab/maia-chess/raw/master/maia_weights/maia-1500.pb.gz",
                    fileName = "maia-1500.pb.gz",
                    expectedSize = 0L
                )
            ),
            unzip = false,
            creditText = "Maia Chess by CSSLab / University of Toronto. Trained on millions of human games to predict human moves at 1500 Elo.",
            relativeSubDir = "models/chess"
        ),
        ModelCatalogEntry(
            id = "maia_1700",
            displayName = "Maia 1700 (Human-like Bot)",
            kind = ModelKind.CHESS,
            files = listOf(
                ModelFileSpec(
                    url = "https://github.com/CSSLab/maia-chess/raw/master/maia_weights/maia-1700.pb.gz",
                    fileName = "maia-1700.pb.gz",
                    expectedSize = 0L
                )
            ),
            unzip = false,
            creditText = "Maia Chess by CSSLab / University of Toronto. Trained on millions of human games to predict human moves at 1700 Elo.",
            relativeSubDir = "models/chess"
        ),
        ModelCatalogEntry(
            id = "maia_1900",
            displayName = "Maia 1900 (Human-like Bot)",
            kind = ModelKind.CHESS,
            files = listOf(
                ModelFileSpec(
                    url = "https://github.com/CSSLab/maia-chess/raw/master/maia_weights/maia-1900.pb.gz",
                    fileName = "maia-1900.pb.gz",
                    expectedSize = 0L
                )
            ),
            unzip = false,
            creditText = "Maia Chess by CSSLab / University of Toronto. Trained on millions of human games to predict human moves at 1900 Elo.",
            relativeSubDir = "models/chess"
        ),
        ModelCatalogEntry(
            id = "fsf_antichess_nnue",
            displayName = "Fairy-Stockfish Antichess NNUE",
            kind = ModelKind.CHESS,
            files = listOf(
                ModelFileSpec(
                    url = "https://fairy-stockfish.github.io/nnue/antichess-dd3cbe53cd4e.nnue",
                    fileName = "antichess-dd3cbe53cd4e.nnue",
                    expectedSize = 0L
                )
            ),
            unzip = false,
            creditText = "Official Fairy-Stockfish NNUE evaluation network for Antichess / Giveaway chess. Optional — Fairy-Stockfish also plays Antichess using built-in evaluation.",
            relativeSubDir = "models/chess"
        ),
        ModelCatalogEntry(
            id = "fsf_atomic_nnue",
            displayName = "Fairy-Stockfish Atomic NNUE",
            kind = ModelKind.CHESS,
            files = listOf(
                ModelFileSpec(
                    url = "https://fairy-stockfish.github.io/nnue/atomic-a6a063783556.nnue",
                    fileName = "atomic-a6a063783556.nnue",
                    expectedSize = 0L
                )
            ),
            unzip = false,
            creditText = "Official Fairy-Stockfish NNUE evaluation network for Nuclear / Atomic chess. Optional — Fairy-Stockfish also plays Atomic using built-in evaluation.",
            relativeSubDir = "models/chess"
        ),
        ModelCatalogEntry(
            id = "whisper_base",
            displayName = "Whisper Base (Speech-to-Text)",
            kind = ModelKind.STT,
            files = listOf(
                ModelFileSpec(
                    url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base.en.bin",
                    fileName = "ggml-base.en.bin",
                    expectedSize = 148000000L
                )
            ),
            unzip = false,
            creditText = "Whisper by OpenAI, offline speech-to-text model for voice commands.",
            relativeSubDir = "models/audio/stt"
        ),
        ModelCatalogEntry(
            id = "whisper_tiny",
            displayName = "Whisper Tiny (Fast Mobile Speech-to-Text)",
            kind = ModelKind.STT,
            files = listOf(
                ModelFileSpec(
                    url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-tiny.en.bin",
                    fileName = "ggml-tiny.en.bin",
                    expectedSize = 77700000L
                )
            ),
            unzip = false,
            creditText = "Whisper Tiny by OpenAI, ultra-lightweight offline speech recognition.",
            relativeSubDir = "models/audio/stt"
        ),
        ModelCatalogEntry(
            id = "piper_voices_bundle",
            displayName = "Piper Neural Voices Complete Pack (All 20 Voices)",
            kind = ModelKind.TTS,
            files = piperVoice("en_US", "lessac", "medium") +
                    piperVoice("en_US", "ryan", "medium") +
                    piperVoice("en_US", "amy", "medium") +
                    piperVoice("en_US", "danny", "low") +
                    piperVoice("en_US", "bryce", "medium") +
                    piperVoice("en_US", "john", "medium") +
                    piperVoice("en_US", "kathleen", "low") +
                    piperVoice("en_US", "kristin", "medium") +
                    piperVoice("en_US", "norman", "medium") +
                    piperVoice("en_US", "joe", "medium") +
                    piperVoice("en_US", "hfc_female", "medium") +
                    piperVoice("en_US", "hfc_male", "medium") +
                    piperVoice("en_GB", "alan", "medium") +
                    piperVoice("en_GB", "alba", "medium") +
                    piperVoice("en_GB", "aru", "medium") +
                    piperVoice("en_GB", "cori", "medium") +
                    piperVoice("en_GB", "jenny_dioco", "medium") +
                    piperVoice("en_GB", "northern_english_male", "medium") +
                    piperVoice("en_GB", "semaine", "medium") +
                    piperVoice("en_GB", "southern_english_female", "medium"),
            unzip = false,
            creditText = "Complete collection of 20 Piper neural VITS voices (American and British English) by Rhasspy.",
            relativeSubDir = "models/audio/tts"
        ),
        ModelCatalogEntry(
            id = "piper_en_us",
            displayName = "Piper US English - Lessac (Female, Balanced)",
            kind = ModelKind.TTS,
            files = piperVoice("en_US", "lessac", "medium"),
            unzip = false,
            creditText = "Piper VITS Voice (Lessac) by Rhasspy, clear and balanced neural voice.",
            relativeSubDir = "models/audio/tts"
        ),
        ModelCatalogEntry(
            id = "piper_en_ryan",
            displayName = "Piper US English - Ryan (Male, Deep Narrator)",
            kind = ModelKind.TTS,
            files = piperVoice("en_US", "ryan", "medium"),
            unzip = false,
            creditText = "Piper VITS Voice (Ryan) by Rhasspy, warm narrative male voice.",
            relativeSubDir = "models/audio/tts"
        ),
        ModelCatalogEntry(
            id = "piper_en_amy",
            displayName = "Piper US English - Amy (Female, Expressive)",
            kind = ModelKind.TTS,
            files = piperVoice("en_US", "amy", "medium"),
            unzip = false,
            creditText = "Piper VITS Voice (Amy) by Rhasspy, lively expressive female voice.",
            relativeSubDir = "models/audio/tts"
        ),
        ModelCatalogEntry(
            id = "piper_en_danny",
            displayName = "Piper US English - Danny (Male, Fast Mobile)",
            kind = ModelKind.TTS,
            files = piperVoice("en_US", "danny", "low"),
            unzip = false,
            creditText = "Piper VITS Voice (Danny) by Rhasspy, lightweight low-latency voice.",
            relativeSubDir = "models/audio/tts"
        ),
        ModelCatalogEntry(
            id = "piper_en_bryce",
            displayName = "Piper US English - Bryce (Male, Conversational)",
            kind = ModelKind.TTS,
            files = piperVoice("en_US", "bryce", "medium"),
            unzip = false,
            creditText = "Piper VITS Voice (Bryce) by Rhasspy, conversational male voice.",
            relativeSubDir = "models/audio/tts"
        ),
        ModelCatalogEntry(
            id = "piper_en_john",
            displayName = "Piper US English - John (Male, Baritone)",
            kind = ModelKind.TTS,
            files = piperVoice("en_US", "john", "medium"),
            unzip = false,
            creditText = "Piper VITS Voice (John) by Rhasspy, deep baritone voice.",
            relativeSubDir = "models/audio/tts"
        ),
        ModelCatalogEntry(
            id = "piper_en_kristin",
            displayName = "Piper US English - Kristin (Female, Gentle)",
            kind = ModelKind.TTS,
            files = piperVoice("en_US", "kristin", "medium"),
            unzip = false,
            creditText = "Piper VITS Voice (Kristin) by Rhasspy, gentle storytelling voice.",
            relativeSubDir = "models/audio/tts"
        ),
        ModelCatalogEntry(
            id = "piper_gb_alan",
            displayName = "Piper British English - Alan (Male, BBC Narrator)",
            kind = ModelKind.TTS,
            files = piperVoice("en_GB", "alan", "medium"),
            unzip = false,
            creditText = "Piper VITS Voice (Alan) by Rhasspy, classic British male voice.",
            relativeSubDir = "models/audio/tts"
        ),
        ModelCatalogEntry(
            id = "piper_gb_alba",
            displayName = "Piper British English - Alba (Female, Smooth)",
            kind = ModelKind.TTS,
            files = piperVoice("en_GB", "alba", "medium"),
            unzip = false,
            creditText = "Piper VITS Voice (Alba) by Rhasspy, smooth Scottish British female voice.",
            relativeSubDir = "models/audio/tts"
        ),
        ModelCatalogEntry(
            id = "piper_gb_cori",
            displayName = "Piper British English - Cori (Female, Crisp)",
            kind = ModelKind.TTS,
            files = piperVoice("en_GB", "cori", "medium"),
            unzip = false,
            creditText = "Piper VITS Voice (Cori) by Rhasspy, crisp British female voice.",
            relativeSubDir = "models/audio/tts"
        ),
        ModelCatalogEntry(
            id = "piper_gb_jenny",
            displayName = "Piper British English - Jenny (Female, Cheerful)",
            kind = ModelKind.TTS,
            files = piperVoice("en_GB", "jenny_dioco", "medium"),
            unzip = false,
            creditText = "Piper VITS Voice (Jenny) by Rhasspy, cheerful British female voice.",
            relativeSubDir = "models/audio/tts"
        ),
        ModelCatalogEntry(
            id = "piper_en_joe",
            displayName = "Piper US English - Joe (Male, Deep Baritone)",
            kind = ModelKind.TTS,
            files = piperVoice("en_US", "joe", "medium"),
            unzip = false,
            creditText = "Piper VITS Voice (Joe) by Rhasspy, deep resonant male voice.",
            relativeSubDir = "models/audio/tts"
        ),
        ModelCatalogEntry(
            id = "piper_en_kathleen",
            displayName = "Piper US English - Kathleen (Female, Fast Mobile)",
            kind = ModelKind.TTS,
            files = piperVoice("en_US", "kathleen", "low"),
            unzip = false,
            creditText = "Piper VITS Voice (Kathleen) by Rhasspy, fast low-latency female voice.",
            relativeSubDir = "models/audio/tts"
        ),
        ModelCatalogEntry(
            id = "piper_en_norman",
            displayName = "Piper US English - Norman (Male, Warm Storyteller)",
            kind = ModelKind.TTS,
            files = piperVoice("en_US", "norman", "medium"),
            unzip = false,
            creditText = "Piper VITS Voice (Norman) by Rhasspy, warm narrative male voice.",
            relativeSubDir = "models/audio/tts"
        ),
        ModelCatalogEntry(
            id = "piper_en_hfc_female",
            displayName = "Piper US English - HFC Female (Studio Female)",
            kind = ModelKind.TTS,
            files = piperVoice("en_US", "hfc_female", "medium"),
            unzip = false,
            creditText = "Piper VITS Voice (HFC Female) by Rhasspy, clear broadcast-quality female voice.",
            relativeSubDir = "models/audio/tts"
        ),
        ModelCatalogEntry(
            id = "piper_en_hfc_male",
            displayName = "Piper US English - HFC Male (Studio Male)",
            kind = ModelKind.TTS,
            files = piperVoice("en_US", "hfc_male", "medium"),
            unzip = false,
            creditText = "Piper VITS Voice (HFC Male) by Rhasspy, broadcast-quality studio male voice.",
            relativeSubDir = "models/audio/tts"
        ),
        ModelCatalogEntry(
            id = "piper_gb_aru",
            displayName = "Piper British English - Aru (Male, Expressive)",
            kind = ModelKind.TTS,
            files = piperVoice("en_GB", "aru", "medium"),
            unzip = false,
            creditText = "Piper VITS Voice (Aru) by Rhasspy, expressive British male voice.",
            relativeSubDir = "models/audio/tts"
        ),
        ModelCatalogEntry(
            id = "piper_gb_northern",
            displayName = "Piper British English - Northern Male (Regional)",
            kind = ModelKind.TTS,
            files = piperVoice("en_GB", "northern_english_male", "medium"),
            unzip = false,
            creditText = "Piper VITS Voice (Northern English Male) by Rhasspy, regional British male voice.",
            relativeSubDir = "models/audio/tts"
        ),
        ModelCatalogEntry(
            id = "piper_gb_semaine",
            displayName = "Piper British English - Semaine (Female, Natural)",
            kind = ModelKind.TTS,
            files = piperVoice("en_GB", "semaine", "medium"),
            unzip = false,
            creditText = "Piper VITS Voice (Semaine) by Rhasspy, natural British conversational voice.",
            relativeSubDir = "models/audio/tts"
        ),
        ModelCatalogEntry(
            id = "piper_gb_southern",
            displayName = "Piper British English - Southern Female (Soft Accent)",
            kind = ModelKind.TTS,
            files = piperVoice("en_GB", "southern_english_female", "medium"),
            unzip = false,
            creditText = "Piper VITS Voice (Southern English Female) by Rhasspy, soft Southern British female voice.",
            relativeSubDir = "models/audio/tts"
        ),
        ModelCatalogEntry(
            id = "wikipedia_mini_en",
            displayName = "Wikipedia Mini (English ZIM)",
            kind = ModelKind.ZIM,
            files = listOf(
                ModelFileSpec(
                    url = "https://download.kiwix.org/zim/wikipedia/wikipedia_en_simple_all_nopic_2024-05.zim",
                    fileName = "wikipedia_en_simple_all_nopic_2024-05.zim",
                    expectedSize = 480000000L
                )
            ),
            unzip = false,
            creditText = "Wikipedia Simple English offline reference archive provided by Kiwix / Wikimedia.",
            relativeSubDir = "models/kiwix"
        ),
        ModelCatalogEntry(
            id = "wiktionary_mini_en",
            displayName = "Wiktionary Mini (English ZIM)",
            kind = ModelKind.ZIM,
            files = listOf(
                ModelFileSpec(
                    url = "https://download.kiwix.org/zim/wiktionary/wiktionary_en_all_nopic_2024-05.zim",
                    fileName = "wiktionary_en_all_nopic_2024-05.zim",
                    expectedSize = 350000000L
                )
            ),
            unzip = false,
            creditText = "Wiktionary English dictionary archive provided by Kiwix / Wikimedia.",
            relativeSubDir = "models/kiwix"
        )
    )

    fun get(id: String): ModelCatalogEntry? = entries.firstOrNull { it.id == id }

    fun addDynamicEntry(entry: ModelCatalogEntry) {
        if (entries.none { it.id == entry.id }) {
            entries.add(entry)
        }
    }
}
