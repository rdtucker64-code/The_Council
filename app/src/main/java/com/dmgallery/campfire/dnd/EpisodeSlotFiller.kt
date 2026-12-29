package com.dmgallery.campfire

// =========================================================================
// Step 2b (Stage 4): EpisodeSlotFiller
// Small-model (Gemma 4 E4B) text-slot filler using 3 bounded `id: text`
// batch calls. NEVER exposes hiddenAttributes, gate DCs/clues/trust, or
// internal clueIds in any prompt. Any missing, malformed, or leaking slot
// cleanly reverts to TextField.defaultFallback.
// =========================================================================

data class SlotFillResult(
    val filledTexts: Map<String, String>,
    val acceptedIds: Set<String> = emptySet(),
    val fallbackIds: Set<String> = emptySet(),
    val rejectedReasons: Map<String, String> = emptyMap(),
    val llmCallsUsed: Int = 0
)

object EpisodeSlotFiller {

    private val LINE_PREFIX_REGEX = Regex("^\\s*(?:[-*•]+\\s*|\\d+\\.\\s*)?")

    private const val SYSTEM_PROMPT =
        "You fill short tabletop RPG text slots for a single episode.\n" +
            "Return ONLY `id: text` lines, one per slot ID requested.\n" +
            "Stay strictly under each slot's character limit.\n" +
            "Do not add headers, markdown fences, or commentary."

    /**
     * Fills an [EpisodeSkeleton]'s [TextField]s in up to 3 small batch calls using [llmGenerate].
     * Never crashes on empty, partial, garbage, leaking, or throwing LLM output.
     */
    suspend fun fillSlots(
        skeleton: EpisodeSkeleton,
        worldContext: String = "",
        skin: CampaignSkin? = null,
        llmGenerate: suspend (systemPrompt: String, userPrompt: String) -> String
    ): SlotFillResult {
        val batch1 = buildList {
            add(skeleton.titleField)
            add(skeleton.hookField)
            skeleton.stageObjectives.forEach { add(it.objectiveField) }
            skeleton.locationSlots.forEach { add(it.descriptionField) }
            skeleton.itemSlots.forEach { add(it.descriptionField) }
            addAll(skeleton.extraTextFields)
        }.distinctBy { it.id }

        val batch2 = buildList {
            skeleton.castSlots.forEach { add(it.publicBioField) }
            skeleton.knowledgeFacts.forEach { add(it.textField) }
        }.distinctBy { it.id }

        val batch3 = buildList {
            skeleton.modules.filterIsInstance<MechanicModuleSpec.ClueVerdict>().forEach { mod ->
                mod.clues.forEach { add(it.textField) }
            }
            skeleton.outcomes.values.forEach { add(it.epilogueField) }
        }.distinctBy { it.id }

        val batches = listOf(
            "Framing, Locations, and Items" to batch1,
            "Character Bios and Dialogue Lines" to batch2,
            "Clues and Epilogues" to batch3
        ).filter { it.second.isNotEmpty() }

        val allFields = (batch1 + batch2 + batch3).associateBy { it.id }
        val rawParsed = LinkedHashMap<String, String>()
        var llmCalls = 0

        for ((batchName, fields) in batches) {
            val userPrompt = buildBatchPrompt(batchName, fields, worldContext, skin)
            llmCalls++
            val rawOut = runCatching { llmGenerate(SYSTEM_PROMPT, userPrompt) }.getOrDefault("")
            val parsed = parseIdTextLines(rawOut, fields.map { it.id }.toSet())
            for ((id, text) in parsed) {
                val tf = allFields[id] ?: continue
                val cleaned = cleanSlotText(text, tf.maxLength)
                if (cleaned.isNotBlank()) {
                    rawParsed[id] = cleaned
                }
            }
        }

        // Run leak & length sanitizer: any leaking field reverts to defaultFallback
        val (safeFilled, rejectedReasons) = EpisodeSkeletonValidator.sanitizeFilledTexts(skeleton, rawParsed)

        val finalTexts = LinkedHashMap<String, String>()
        val acceptedIds = LinkedHashSet<String>()
        val fallbackIds = LinkedHashSet<String>()

        for ((id, tf) in allFields) {
            val candidate = safeFilled[id]
            if (!candidate.isNullOrBlank()) {
                finalTexts[id] = candidate
                acceptedIds.add(id)
            } else {
                finalTexts[id] = tf.defaultFallback
                fallbackIds.add(id)
            }
        }

        return SlotFillResult(
            filledTexts = finalTexts,
            acceptedIds = acceptedIds,
            fallbackIds = fallbackIds,
            rejectedReasons = rejectedReasons,
            llmCallsUsed = llmCalls
        )
    }

    /**
     * Builds a compact, leak-safe prompt containing ONLY `id`, `maxLength`, `kind`, and `roleHint`.
     * Never includes `hiddenAttributes`, gate parameters (`dc`, `minAttitude`, `requiredClueId`), or `clueId`s.
     */
    const val MAX_WORLD_CONTEXT_CHARS = 480

    internal fun buildBatchPrompt(
        batchName: String,
        fields: List<TextField>,
        worldContext: String,
        skin: CampaignSkin? = null
    ): String = buildString {
        val skinLine = skin?.toCompactSkinLine().orEmpty()
        val combinedContext = listOf(skinLine, worldContext.trim()).filter { it.isNotBlank() }.joinToString(" | ")
        if (combinedContext.isNotBlank()) {
            val trimmedContext = EpisodeSkeletonValidator.trimToMaxLength(combinedContext, MAX_WORLD_CONTEXT_CHARS)
            appendLine("WORLD CONTEXT: $trimmedContext")
            appendLine()
        }
        appendLine("BATCH: $batchName")
        appendLine("Fill each slot using `id: text`:")
        for (tf in fields) {
            val hint = tf.roleHint.ifBlank { tf.defaultFallback }.trim()
            appendLine("- ${tf.id} (max ${tf.maxLength} chars, ${tf.kind.name.lowercase()}): $hint")
        }
    }.trimEnd()

    /**
     * Tolerant `id: text` line parser that ignores code fences, bullets, bold markers, and extra prose.
     */
    internal fun parseIdTextLines(rawOutput: String, expectedIds: Set<String>): Map<String, String> {
        if (rawOutput.isBlank() || expectedIds.isEmpty()) return emptyMap()
        val idLookup = expectedIds.associateBy { it.lowercase() }
        val result = LinkedHashMap<String, String>()

        for (rawLine in rawOutput.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isBlank() || trimmed.startsWith("```")) continue
            val stripped = LINE_PREFIX_REGEX.replaceFirst(trimmed, "")
            val colonIdx = stripped.indexOf(':')
            if (colonIdx <= 0) continue

            val rawKey = stripped.substring(0, colonIdx)
                .replace("*", "")
                .replace("`", "")
                .trim()
                .lowercase()
            val canonicalId = idLookup[rawKey] ?: continue
            val rawVal = stripped.substring(colonIdx + 1)
                .trim()
                .removeSurrounding("\"")
                .removeSurrounding("'")
                .trim()
            if (rawVal.isNotBlank()) {
                result[canonicalId] = rawVal
            }
        }
        return result
    }

    private fun cleanSlotText(raw: String, maxLength: Int): String {
        val singleLine = raw
            .replace(Regex("[\\r\\n]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (singleLine.isBlank()) return ""
        return EpisodeSkeletonValidator.trimToMaxLength(singleLine, maxLength)
    }
}
