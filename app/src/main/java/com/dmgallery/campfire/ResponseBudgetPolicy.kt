package com.dmgallery.campfire

/**
 * Shared token budget and response-length guidance policy for Assistant Chat
 * and future Deep Research synthesis turns.
 *
 * LiteRT-LM's ConversationConfig.maxOutputToken caps TOTAL decoded tokens
 * (thinking channel + visible answer). By allocating a separate thinkingTokenBudget
 * inside ThinkingConfig and passing (reservedResponseTokens + thinkingTokenBudget)
 * to maxOutputToken, reasoning tokens do not eat into the user's visible response budget.
 */
object ResponseBudgetPolicy {

    /** Max visible output token budget used for Assistant Chat so replies are never token-starved. */
    const val ASSISTANT_MAX_RESPONSE_TOKENS = 4096

    enum class BudgetMode {
        ASSISTANT_CHAT,
        DEEP_RESEARCH_SYNTHESIS
    }

    data class ResolvedTurnBudgets(
        val requestedResponseTokens: Int,
        val reservedResponseTokens: Int,
        val thinkingEnabled: Boolean,
        val thinkingTokenBudget: Int,
        val liteRtMaxOutputToken: Int,
        val effectiveContextWindow: Int,
        val historyBudgetChars: Int
    )

    fun snapContextWindow(raw: Float): Int =
        ((Math.round(raw / 1024f) * 1024)).coerceIn(1024, 16384)

    fun snapResponseTokens(raw: Float): Int =
        ((Math.round(raw / 256f) * 256)).coerceIn(256, 4096)

    fun approxWordLimit(responseTokens: Int): Int =
        (((responseTokens.coerceAtLeast(128) * 0.68).toInt() + 12) / 25) * 25

    fun describeLengthTier(responseTokens: Int): String {
        val words = approxWordLimit(responseTokens)
        val label = when {
            responseTokens <= 448 -> "Brief"
            responseTokens <= 896 -> "Focused"
            responseTokens <= 1664 -> "Standard"
            responseTokens <= 2816 -> "Detailed"
            else -> "Long-form"
        }
        return "~$words words • $label"
    }

    fun desiredThinkingBudget(
        responseTokens: Int,
        thinkingEnabled: Boolean,
        mode: BudgetMode = BudgetMode.ASSISTANT_CHAT
    ): Int {
        if (!thinkingEnabled) return 0
        return when (mode) {
            BudgetMode.DEEP_RESEARCH_SYNTHESIS ->
                maxOf(2048, (responseTokens * 3) / 4).coerceIn(2048, 4096)
            BudgetMode.ASSISTANT_CHAT ->
                responseTokens.coerceIn(1024, 2048)
        }
    }

    fun computeHistoryBudgetChars(
        requestedContextWindow: Int,
        loadedEngineContextWindow: Int,
        requestedResponseTokens: Int,
        thinkingEnabled: Boolean,
        systemPromptTokens: Int,
        incomingTurnTokens: Int = 0,
        mode: BudgetMode = BudgetMode.ASSISTANT_CHAT
    ): Int {
        val cleanRequested = requestedContextWindow.coerceAtLeast(1024)
        val effectiveCtx = minOf(
            cleanRequested,
            loadedEngineContextWindow.takeIf { it > 0 } ?: cleanRequested
        ).coerceAtLeast(1024)
        val desiredThink = desiredThinkingBudget(requestedResponseTokens, thinkingEnabled, mode)
        val decodeReserve = minOf(requestedResponseTokens + desiredThink + 200, (effectiveCtx * 70) / 100)
        val availHistoryTokens = (effectiveCtx - decodeReserve - systemPromptTokens - incomingTurnTokens - 128)
            .coerceAtLeast(256)
        return (availHistoryTokens * 3.5).toInt().coerceAtLeast(800)
    }

    fun resolve(
        requestedResponseTokens: Int,
        requestedContextWindow: Int,
        loadedEngineContextWindow: Int,
        thinkingEnabled: Boolean,
        systemPromptTokens: Int,
        historyTokens: Int,
        incomingTurnTokens: Int = 0,
        mode: BudgetMode = BudgetMode.ASSISTANT_CHAT
    ): ResolvedTurnBudgets {
        val cleanRequestedCtx = requestedContextWindow.coerceAtLeast(1024)
        val effectiveCtx = minOf(
            cleanRequestedCtx,
            loadedEngineContextWindow.takeIf { it > 0 } ?: cleanRequestedCtx
        ).coerceAtLeast(1024)
        val cleanResponseReq = requestedResponseTokens.coerceIn(128, 8192)
        val totalInputTokens = systemPromptTokens + historyTokens + incomingTurnTokens
        val remainingDecodeCapacity = (effectiveCtx - totalInputTokens - 128).coerceAtLeast(256)

        val reservedResponse: Int
        val thinkingBudget: Int
        val totalMaxOut: Int

        if (!thinkingEnabled) {
            reservedResponse = minOf(cleanResponseReq, remainingDecodeCapacity).coerceAtLeast(128)
            thinkingBudget = 0
            totalMaxOut = reservedResponse
        } else {
            val desiredThink = desiredThinkingBudget(cleanResponseReq, true, mode)
            // Protect visible response tokens first before assigning remaining headroom to thinking.
            val minThinkingFloor = minOf(256, remainingDecodeCapacity / 3)
            reservedResponse = minOf(cleanResponseReq, (remainingDecodeCapacity - minThinkingFloor).coerceAtLeast(128))
            val roomForThinking = (remainingDecodeCapacity - reservedResponse).coerceAtLeast(minThinkingFloor)
            thinkingBudget = minOf(desiredThink, roomForThinking)
            totalMaxOut = reservedResponse + thinkingBudget
        }

        val historyBudgetChars = computeHistoryBudgetChars(
            requestedContextWindow = cleanRequestedCtx,
            loadedEngineContextWindow = loadedEngineContextWindow,
            requestedResponseTokens = cleanResponseReq,
            thinkingEnabled = thinkingEnabled,
            systemPromptTokens = systemPromptTokens,
            incomingTurnTokens = incomingTurnTokens,
            mode = mode
        )

        return ResolvedTurnBudgets(
            requestedResponseTokens = cleanResponseReq,
            reservedResponseTokens = reservedResponse,
            thinkingEnabled = thinkingEnabled,
            thinkingTokenBudget = thinkingBudget,
            liteRtMaxOutputToken = totalMaxOut,
            effectiveContextWindow = effectiveCtx,
            historyBudgetChars = historyBudgetChars
        )
    }

    fun buildLengthGuidance(
        responseTokens: Int,
        mode: BudgetMode = BudgetMode.ASSISTANT_CHAT
    ): String {
        if (responseTokens <= 0) return ""
        val words = approxWordLimit(responseTokens)
        if (mode == BudgetMode.DEEP_RESEARCH_SYNTHESIS) {
            return "Response length budget: ~$responseTokens visible tokens (up to ~$words words). Synthesize findings into a structured, comprehensive report with clear headings, concrete evidence, and a complete conclusion within this budget."
        }
        return when {
            responseTokens <= 448 ->
                "Response length budget: brief (~$responseTokens visible tokens, max ~$words words — 1–2 short paragraphs or up to 5 tight bullets). Lead with the answer and finish completely within this limit without starting extra sections."
            responseTokens <= 896 ->
                "Response length budget: focused (~$responseTokens visible tokens, up to ~$words words — 2–4 concise paragraphs). Cover the key specifics directly and conclude cleanly within budget."
            responseTokens <= 1664 ->
                "Response length budget: standard (~$responseTokens visible tokens, up to ~$words words). Keep simple answers brief; for complex questions give a complete, well-paced explanation that wraps up cleanly within budget."
            responseTokens <= 2816 ->
                "Response length budget: detailed (~$responseTokens visible tokens, up to ~$words words). Keep trivial one-fact answers concise, but for substantive or technical questions provide thorough explanations, concrete examples/steps, and complete coverage, pacing sections to finish cleanly within budget."
            else ->
                "Response length budget: comprehensive (~$responseTokens visible tokens, up to ~$words words). Keep trivial asks concise, but when depth is warranted provide an in-depth, well-structured breakdown covering specifics, edge cases, and step-by-step detail, pacing sections so the response finishes with a complete conclusion within budget."
        }
    }
}
