package com.dmgallery.campfire

import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet

/**
 * Tool allowing the on-device LLM to queue an image generation request without running
 * heavy Stable Diffusion inference during the LLM conversation lock (preventing RAM OOM crashes).
 */
class ImageGenTool(
    private val onImageRequested: (prompt: String, negativePrompt: String) -> Unit,
    private val onSources: (String) -> Unit = {}
) : ToolSet {

    @Tool(
        description = "Generate an image or illustration from a descriptive visual prompt. " +
                "The image will be generated natively by the device image generator after this response."
    )
    fun requestImageGeneration(
        @ToolParam(description = "Detailed visual prompt describing the scene, subjects, lighting, and style") prompt: String
    ): String = requestImageGeneration(prompt, "")

    fun requestImageGeneration(prompt: String, negativePrompt: String): String {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isBlank()) {
            return "Error: Image prompt cannot be empty."
        }
        onSources("Image generation queued: \"$cleanPrompt\"")
        onImageRequested(cleanPrompt, negativePrompt.trim())
        return "Image generation scheduled for prompt: \"$cleanPrompt\". The system will safely generate the image now."
    }
}
