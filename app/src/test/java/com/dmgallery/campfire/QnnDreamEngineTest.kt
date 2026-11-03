package com.dmgallery.campfire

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
    fun testIsNpuModelDirectory_ValidLayout_ReturnsTrue() {
        val modelDir = tempFolder.newFolder("sd15_qnn_model")
        File(modelDir, "model_config.json").writeText("{}")
        File(modelDir, "clip.bin").writeText("clip binary data")
        File(modelDir, "unet_v79.bin").writeText("unet binary data")
        File(modelDir, "vae_decoder.bin").writeText("vae binary data")
        File(modelDir, "tokenizer.json").writeText("{}")

        val isValid = QnnDreamEngine.isNpuModelDirectory(modelDir)
        assertTrue("Expected model directory with unet_v79.bin, clip.bin, vae_decoder.bin to be valid", isValid)
    }

    @Test
    fun testIsNpuModelDirectory_MissingUnet_ReturnsFalse() {
        val modelDir = tempFolder.newFolder("incomplete_qnn_model")
        File(modelDir, "model_config.json").writeText("{}")
        File(modelDir, "clip.bin").writeText("clip binary data")
        File(modelDir, "vae_decoder.bin").writeText("vae binary data")

        val isValid = QnnDreamEngine.isNpuModelDirectory(modelDir)
        assertFalse("Expected incomplete model directory missing unet.bin to return false", isValid)
    }

    @Test
    fun testIsNpuModelDirectory_SingleFile_ReturnsFalse() {
        val singleFile = tempFolder.newFile("model.safetensors")
        singleFile.writeText("safetensors content")

        val isValid = QnnDreamEngine.isNpuModelDirectory(singleFile)
        assertFalse("Expected single file to return false for NPU directory check", isValid)
    }
}
