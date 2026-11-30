package com.dmgallery.campfire

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class QnnDreamEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun testIsNpuModelDirectory_ValidSd15NpuLayout_ReturnsTrue() {
        val modelDir = tempFolder.newFolder("sd15_qnn_model")
        File(modelDir, "clip_v2.mnn").writeText("clip mnn")
        File(modelDir, "unet.bin").writeText("unet qnn")
        File(modelDir, "vae_decoder.bin").writeText("vae qnn")
        File(modelDir, "tokenizer.json").writeText("{}")
        File(modelDir, "pos_emb.bin").writeText("pos emb")
        File(modelDir, "token_emb.bin").writeText("token emb")

        val isValid = QnnDreamEngine.isNpuModelDirectory(modelDir)
        assertTrue("Expected full sd15npu directory to be valid", isValid)
    }

    @Test
    fun testIsNpuModelDirectory_ValidSdxlLayout_ReturnsTrue() {
        val modelDir = tempFolder.newFolder("cyber_realistic_v10_dmd2")
        File(modelDir, "clip.mnn").writeText("clip1")
        File(modelDir, "clip_2.mnn").writeText("clip2")
        File(modelDir, "unet.bin").writeText("unet sdxl")
        File(modelDir, "vae_decoder.bin").writeText("vae sdxl")
        File(modelDir, "tokenizer.json").writeText("{}")
        File(modelDir, "token_emb.bin").writeText("token1")
        File(modelDir, "token_emb_2.bin").writeText("token2")

        val isSdxl = QnnDreamEngine.isSdxlModelDirectory(modelDir)
        val isValid = QnnDreamEngine.isNpuModelDirectory(modelDir)
        assertTrue("Expected model to be recognized as SDXL", isSdxl)
        assertTrue("Expected full SDXL layout to be valid", isValid)
    }

    @Test
    fun testIsNpuModelDirectory_NestedSingleSubfolder_ReturnsTrue() {
        val modelDir = tempFolder.newFolder("sd15_nested_parent")
        val subDir = File(modelDir, "AbsoluteReality_qnn2.28_8gen2").apply { mkdir() }
        File(subDir, "clip_v2.mnn").writeText("clip mnn")
        File(subDir, "unet.bin").writeText("unet qnn")
        File(subDir, "vae_decoder.bin").writeText("vae qnn")
        File(subDir, "tokenizer.json").writeText("{}")
        File(subDir, "pos_emb.bin").writeText("pos emb")
        File(subDir, "token_emb.bin").writeText("token emb")

        val isValid = QnnDreamEngine.isNpuModelDirectory(modelDir)
        assertTrue("Expected nested sd15npu directory to be resolved and valid", isValid)
    }

    @Test
    fun testChipsetSuffixMapping() {
        assertEquals("8gen2", ModelCatalog.getChipsetSuffix("SM8750"))
        assertEquals("8gen2", ModelCatalog.getChipsetSuffix("SM8650"))
        assertEquals("8gen2", ModelCatalog.getChipsetSuffix("SM8550"))
        assertEquals("8gen1", ModelCatalog.getChipsetSuffix("SM8450"))
        assertEquals("8gen1", ModelCatalog.getChipsetSuffix("SM8475"))
        assertEquals("min", ModelCatalog.getChipsetSuffix("UNKNOWN_CHIP"))
    }
}
