package com.dmgallery.campfire

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantBudgetAndSlidersTest {

    @Test
    fun thinkingTokensAreExcludedFromResponseBudget() {
        val resolved = ResponseBudgetPolicy.resolve(
            requestedResponseTokens = 1024,
            requestedContextWindow = 8192,
            loadedEngineContextWindow = 8192,
            thinkingEnabled = true,
            systemPromptTokens = 500,
            historyTokens = 800,
            incomingTurnTokens = 200
        )

        assertEquals(1024, resolved.reservedResponseTokens)
        assertTrue(resolved.thinkingTokenBudget >= 1024)
        assertEquals(
            resolved.reservedResponseTokens + resolved.thinkingTokenBudget,
            resolved.liteRtMaxOutputToken
        )

        val noThink = ResponseBudgetPolicy.resolve(
            requestedResponseTokens = 1024,
            requestedContextWindow = 8192,
            loadedEngineContextWindow = 8192,
            thinkingEnabled = false,
            systemPromptTokens = 500,
            historyTokens = 800,
            incomingTurnTokens = 200
        )
        assertEquals(1024, noThink.reservedResponseTokens)
        assertEquals(0, noThink.thinkingTokenBudget)
        assertEquals(1024, noThink.liteRtMaxOutputToken)
    }

    @Test
    fun responseBudgetIsPrioritizedUnderTightContext() {
        val systemTokens = 600
        val historyTokens = 1400
        val incomingTokens = 200
        val totalInput = systemTokens + historyTokens + incomingTokens // 2200

        val resolved = ResponseBudgetPolicy.resolve(
            requestedResponseTokens = 1280,
            requestedContextWindow = 4096,
            loadedEngineContextWindow = 4096,
            thinkingEnabled = true,
            systemPromptTokens = systemTokens,
            historyTokens = historyTokens,
            incomingTurnTokens = incomingTokens
        )

        assertEquals(1280, resolved.reservedResponseTokens)
        assertTrue("Thinking budget should remain positive", resolved.thinkingTokenBudget > 0)
        assertTrue(
            "Total input + max output must fit inside context window",
            totalInput + resolved.liteRtMaxOutputToken <= 4096
        )
    }

    @Test
    fun contextWindowSliderScalesHistoryBudget() {
        val small = ResponseBudgetPolicy.computeHistoryBudgetChars(
            requestedContextWindow = 2048,
            loadedEngineContextWindow = 8192,
            requestedResponseTokens = 512,
            thinkingEnabled = false,
            systemPromptTokens = 300
        )
        val medium = ResponseBudgetPolicy.computeHistoryBudgetChars(
            requestedContextWindow = 8192,
            loadedEngineContextWindow = 8192,
            requestedResponseTokens = 512,
            thinkingEnabled = false,
            systemPromptTokens = 300
        )
        val large = ResponseBudgetPolicy.computeHistoryBudgetChars(
            requestedContextWindow = 16384,
            loadedEngineContextWindow = 16384,
            requestedResponseTokens = 512,
            thinkingEnabled = false,
            systemPromptTokens = 300
        )

        assertTrue("2048 context should tighten history vs 8192", small < medium)
        assertTrue("16384 context should expand history vs 8192", large > medium)

        val resolvedSmall = ResponseBudgetPolicy.resolve(
            requestedResponseTokens = 512,
            requestedContextWindow = 2048,
            loadedEngineContextWindow = 8192,
            thinkingEnabled = false,
            systemPromptTokens = 300,
            historyTokens = 200
        )
        assertEquals(2048, resolvedSmall.effectiveContextWindow)
    }

    @Test
    fun willReloadForContextOnlyWhenRequestedExceedsLoaded() {
        assertFalse(LlmEngineManager.willReloadForContext(requestedCtxSize = 4096, currentLoadedCtx = 8192))
        assertFalse(LlmEngineManager.willReloadForContext(requestedCtxSize = 8192, currentLoadedCtx = 8192))
        assertTrue(LlmEngineManager.willReloadForContext(requestedCtxSize = 16384, currentLoadedCtx = 8192))
        assertFalse(LlmEngineManager.willReloadForContext(requestedCtxSize = 16384, currentLoadedCtx = 0))
    }

    @Test
    fun promptLengthGuidanceScalesWithSliderAndSupportsDeepResearch() {
        val brief = AssistantPromptAssembler.buildTurnToolsBlock(responseBudgetTokens = 256)
        val focused = AssistantPromptAssembler.buildTurnToolsBlock(responseBudgetTokens = 768)
        val standard = AssistantPromptAssembler.buildTurnToolsBlock(responseBudgetTokens = 1024)
        val detailed = AssistantPromptAssembler.buildTurnToolsBlock(responseBudgetTokens = 2048)
        val comprehensive = AssistantPromptAssembler.buildTurnToolsBlock(responseBudgetTokens = 4096)
        val deepResearch = AssistantPromptAssembler.assemble(
            responseBudgetTokens = 3072,
            budgetMode = ResponseBudgetPolicy.BudgetMode.DEEP_RESEARCH_SYNTHESIS
        )

        assertTrue(brief.contains("brief", ignoreCase = true) && brief.contains("256"))
        assertTrue(focused.contains("focused", ignoreCase = true) && focused.contains("768"))
        assertTrue(standard.contains("standard", ignoreCase = true) && standard.contains("1024"))
        assertTrue(detailed.contains("detailed", ignoreCase = true) && detailed.contains("2048"))
        assertTrue(comprehensive.contains("comprehensive", ignoreCase = true) && comprehensive.contains("4096"))
        assertTrue(deepResearch.contains("structured, comprehensive report", ignoreCase = true))
        assertNotEquals(brief, detailed)
    }

    @Test
    fun sliderSnappingProducesExactMultiples() {
        assertEquals(1024, ResponseBudgetPolicy.snapContextWindow(0f))
        assertEquals(2048, ResponseBudgetPolicy.snapContextWindow(2420f))
        assertEquals(4096, ResponseBudgetPolicy.snapContextWindow(3816f))
        assertEquals(16384, ResponseBudgetPolicy.snapContextWindow(20000f))

        assertEquals(256, ResponseBudgetPolicy.snapResponseTokens(100f))
        assertEquals(1024, ResponseBudgetPolicy.snapResponseTokens(1020f))
        assertEquals(2048, ResponseBudgetPolicy.snapResponseTokens(2100f))
        assertEquals(4096, ResponseBudgetPolicy.snapResponseTokens(5000f))
    }

    @Test
    fun assistantRunawayLoopAvoidsFalsePositivesAndCatchesRealLoops() {
        val markdownTable = """
            Here is the comparison summary for the framing options you asked about:
            | Feature | Option A | Option B | Option C |
            |---|---|---|---|
            | Status | N/A | N/A | N/A |
            | Value | 0 | 0 | 0 |
            | Notes | Standard | Standard | Standard |
            Choose Option B when wind uplift exceeds the base rating.
        """.trimIndent()
        assertFalse(RepetitionGuard.hasAssistantRunawayLoop(markdownTable))

        val rgbAndDividers = """
            Color configuration values for the indicator badge:
            Primary tint is 255, 255, 255, 255 with alpha scaling.
            ${"-".repeat(140)}
            ${"|---".repeat(40)}
            Adjust the opacity smoothly when transitioning between states.
        """.trimIndent()
        assertFalse(RepetitionGuard.hasAssistantRunawayLoop(rgbAndDividers))

        val codeBlock = """
            Example initialization snippet:
            ```kotlin
            val a = listOf(foo, foo, foo, foo, foo, foo, foo)
            val b = listOf(bar, bar, bar, bar, bar, bar, bar)
            ```
            That covers the setup cleanly for both lists.
        """.trimIndent()
        assertFalse(RepetitionGuard.hasAssistantRunawayLoop(codeBlock))

        val singleWordLoop =
            "Check the pressure gauge first and then verify the valve seal carefully before starting the the the the the"
        assertTrue(RepetitionGuard.hasAssistantRunawayLoop(singleWordLoop))

        val twoWordLoop =
            "Let us review the circuit carefully before testing the board so we know i think i think i think i think"
        assertTrue(RepetitionGuard.hasAssistantRunawayLoop(twoWordLoop))

        val phraseLoop =
            "First shut off the breaker and then check the fuel pump and filter check the fuel pump and filter check the fuel pump and filter"
        assertTrue(RepetitionGuard.hasAssistantRunawayLoop(phraseLoop))
    }

    @Test
    fun visionHeuristicRecognizesGemma4Qwen4AndVlModelsOnly() {
        assertTrue(LlmEngineManager.isLikelyVisionModelByName("gemma-4-E2B-it.litertlm"))
        assertTrue(LlmEngineManager.isLikelyVisionModelByName("gemma-4-E4B-it.litertlm"))
        assertTrue(LlmEngineManager.isLikelyVisionModelByName("qwen4-vl-it.litertlm"))
        assertTrue(LlmEngineManager.isLikelyVisionModelByName("Qwen-4-7B.litertlm"))
        assertTrue(LlmEngineManager.isLikelyVisionModelByName("Qwen2.5-VL-3B_vl.litertlm"))
        assertTrue(LlmEngineManager.isLikelyVisionModelByName("paligemma-3b.litertlm"))

        assertFalse(LlmEngineManager.isLikelyVisionModelByName("Qwen3-0.6B-Instruct.litertlm"))
        assertFalse(LlmEngineManager.isLikelyVisionModelByName("Llama-3.2-3B.litertlm"))
        assertFalse(LlmEngineManager.isLikelyVisionModelByName("bonsai-gemma-4.litertlm"))

        val fallback = LlmEngineManager.inspectModelCapabilities("nonexistent_qwen4-it.litertlm")
        assertTrue(fallback.supportsVision)
        assertFalse(fallback.fromNativeMetadata)
    }

    @Test
    fun clampContextToModelRespectsNativeMetadataCeiling() {
        val capped = LlmEngineManager.ModelCapabilities(
            supportsVision = false,
            maxContextTokens = 8192,
            fromNativeMetadata = true
        )
        assertEquals(8192, LlmEngineManager.clampContextToModel(16384, capped))
        assertEquals(4096, LlmEngineManager.clampContextToModel(4096, capped))

        val unverified = LlmEngineManager.ModelCapabilities(
            supportsVision = false,
            maxContextTokens = 8192,
            fromNativeMetadata = false
        )
        assertEquals(16384, LlmEngineManager.clampContextToModel(16384, unverified))

        val huge = LlmEngineManager.ModelCapabilities(
            supportsVision = true,
            maxContextTokens = 32768,
            fromNativeMetadata = true
        )
        assertEquals(16384, LlmEngineManager.clampContextToModel(16384, huge))

        val zeroCap = LlmEngineManager.ModelCapabilities(
            supportsVision = false,
            maxContextTokens = 0,
            fromNativeMetadata = true
        )
        assertEquals(16384, LlmEngineManager.clampContextToModel(16384, zeroCap))
    }
}
