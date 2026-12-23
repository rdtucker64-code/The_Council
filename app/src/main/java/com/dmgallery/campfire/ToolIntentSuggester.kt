package com.dmgallery.campfire

/**
 * Represents a tool suggestion popup bubble offering the user to execute
 * an app tool for their message.
 */
data class ToolSuggestion(
    val category: String,
    val title: String,
    val description: String,
    val actionPrompt: String,
    val iconName: String = "tool"
)

/**
 * Lightweight detector that analyzes user prompts to offer tool usage
 * when it detects potential intent for coding, web/library search, image generation,
 * reminders, or OCR inspection.
 */
object ToolIntentSuggester {

    internal val DEEP_RESEARCH_REGEX = Regex(
        """\b(deep\s+research|do\s+(?:some\s+|a\s+)?research|research\s+(?:this|that|the|how|why|what|whether|options)|in[-\s]depth\s+(?:analysis|comparison|report|look)|comprehensive\s+(?:report|comparison|analysis|guide)|dig\s+into\s+this)\b"""
    )


    fun suggestFor(prompt: String): ToolSuggestion? {
        val lower = prompt.trim().lowercase()
        if (lower.length < 4) return null

        // 1. Image Generation Intent
        if (lower.startsWith("draw ") ||
            lower.startsWith("generate an image") ||
            lower.startsWith("generate image") ||
            lower.startsWith("create an image") ||
            lower.contains("make a picture") ||
            lower.contains("photorealistic image") ||
            lower.contains("paint a picture")
        ) {
            val visualPrompt = prompt
                .replace(Regex("^(draw|generate an image of|generate image of|create an image of|make a picture of)\\s*", RegexOption.IGNORE_CASE), "")
                .trim()
            return ToolSuggestion(
                category = "Image Generation",
                title = "Generate with Local Dream?",
                description = "Create an AI image using on-device NPU/GPU Stable Diffusion.",
                actionPrompt = if (visualPrompt.isNotBlank()) "Generate an image: $visualPrompt" else prompt,
                iconName = "palette"
            )
        }

        // 2. Reminder / Alarm / Calendar Intent
        if ((lower.contains("remind me") || lower.contains("set a reminder") || lower.contains("set an alarm") || lower.contains("schedule ")) &&
            (lower.contains("tomorrow") || lower.contains("at ") || lower.contains("on ") || lower.contains("next "))
        ) {
            return ToolSuggestion(
                category = "Reminders & Calendar",
                title = "Use Phone Reminder Tool?",
                description = "Look up today's date and set an exact phone reminder or calendar event.",
                actionPrompt = "Check the date/time and set the following reminder: $prompt",
                iconName = "alarm"
            )
        }

        // 3. Coding & Script Intent
        if (lower.startsWith("run a python") ||
            lower.startsWith("write a python") ||
            lower.startsWith("write a script") ||
            lower.startsWith("create a script") ||
            lower.contains("in termux") ||
            lower.contains("sandbox script")
        ) {
            return ToolSuggestion(
                category = "Coding Sandbox",
                title = "Open Coding Sandbox?",
                description = "Create and run this script inside the isolated in-app Termux sandbox.",
                actionPrompt = "Use coding sandbox tools to write and test: $prompt",
                iconName = "code"
            )
        }

        // 3b. Deep Research Intent (never auto-run: takes minutes)
        if (DEEP_RESEARCH_REGEX.containsMatchIn(lower)) {
            return ToolSuggestion(
                category = "Deep Research",
                title = "Run Deep Research?",
                description = "Plan, search many sources, and write a cited report (takes a few minutes).",
                actionPrompt = prompt,
                iconName = "research"
            )
        }

        // 4. Web Search Intent
        if (lower.startsWith("search web for") ||
            lower.startsWith("google ") ||
            lower.contains("current stock price") ||
            lower.contains("today's news") ||
            lower.contains("weather forecast")
        ) {
            val query = prompt
                .replace(Regex("^(search web for|google|search the web for)\\s*", RegexOption.IGNORE_CASE), "")
                .trim()
            return ToolSuggestion(
                category = "Web Search",
                title = "Search the Web?",
                description = "Fetch live internet search results and web pages.",
                actionPrompt = "Search the web for: ${query.ifBlank { prompt }}",
                iconName = "search"
            )
        }

        // 5. Offline Kiwix Library Intent
        if (lower.startsWith("search kiwix") ||
            lower.startsWith("offline wiki") ||
            lower.contains("in the offline library")
        ) {
            val query = prompt
                .replace(Regex("^(search kiwix for|offline wiki for|search library for)\\s*", RegexOption.IGNORE_CASE), "")
                .trim()
            return ToolSuggestion(
                category = "Offline Library",
                title = "Search Kiwix Library?",
                description = "Look up articles in the offline ZIM reference library.",
                actionPrompt = "Search the Kiwix library for: ${query.ifBlank { prompt }}",
                iconName = "library"
            )
        }

        return null
    }
}
