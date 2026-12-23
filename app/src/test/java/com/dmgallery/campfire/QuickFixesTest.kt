package com.dmgallery.campfire

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickFixesTest {

    // ---- Fix 1: vision only on demand ----

    @Test
    fun textOnlyPlanNeverTriesVisionForGemma() {
        val plan = LlmEngineManager.buildAttemptPlan("gemma-4-E4B-it.litertlm", enableVision = false)
        assertEquals(
            listOf(
                LlmEngineManager.EngineAttemptSpec(LlmEngineManager.BackendKind.GPU, false),
                LlmEngineManager.EngineAttemptSpec(LlmEngineManager.BackendKind.CPU, false)
            ),
            plan
        )
    }

    @Test
    fun visionPlanTriesVisionFirstThenFallsBackForGemma() {
        val plan = LlmEngineManager.buildAttemptPlan("gemma-4-E4B-it.litertlm", enableVision = true)
        assertEquals(4, plan.size)
        assertTrue(plan[0].enableVision && plan[1].enableVision)
        assertFalse(plan[2].enableVision || plan[3].enableVision)
    }

    @Test
    fun textOnlyModelsNeverTryVision() {
        val plan = LlmEngineManager.buildAttemptPlan("Qwen3-0.6B-Instruct.litertlm", enableVision = true)
        assertEquals(2, plan.size)
        assertTrue(plan.none { it.enableVision })
    }

    // ---- Fix 2: NPC prompt budgets ----

    private fun bloatedCard(): NpcConversationCard {
        val tex = (1..12).map { NpcFact("F_TEX_N1_$it", "Everyday observation number $it about the dock, the weather, the crew and the long quiet evening on deck.") }
        val gated = listOf(
            NpcFact("GF_KEY", "Captain Odell keeps the brass key in his left boot."),
            NpcFact("GF_LEDGER", "The purser hid the ledger behind the faro table.")
        )
        return NpcConversationCard(
            npcId = "n1",
            name = "Pip",
            oneLineDescription = "deckhand",
            personality = "nervous",
            want = "stay out of trouble",
            knows = tex + gated,
            voice = "quick and nervous",
            sampleLines = listOf("Don't look at me.", "I saw nothing, sir."),
            presentPeopleNames = (1..10).map { "Passenger Number$it Longname" },
            relevantTopicMemories = listOf("m1 ".repeat(30), "m2 ".repeat(30), "m3 ".repeat(30))
        )
    }

    @Test
    fun conversationSystemPromptStaysInBudgetAndKeepsGatedFacts() {
        val sys = NpcConversationEngine.buildConversationSystemPrompt(bloatedCard())
        assertTrue(sys.startsWith("You are "))
        assertTrue(sys.contains("2-4 short spoken sentences"))
        assertTrue(sys.contains("brass key"))
        assertTrue(sys.contains("faro table"))
        assertTrue(
            SentencePieceTokenEstimator.countTokens(sys) <= NpcConversationEngine.MAX_CONVERSATION_SYS_TOKENS
        )
    }

    @Test
    fun conversationTurnPromptStaysInBudgetAndKeepsCriticalParts() {
        val card = bloatedCard()
        val transcript = (1..10).map { "Speaker$it: " + "blah ".repeat(40) }
        val revealed = card.knows.map { it.id }.toSet()
        val prompt = NpcConversationEngine.buildConversationTurnPrompt(
            card = card,
            revealedFactIds = revealed,
            transcript = transcript,
            playerMessage = "Where is the key?",
            mustDeliverLines = listOf("Captain Odell keeps the brass key in his left boot")
        )
        assertTrue(prompt.contains("TURN FOCUS:"))
        assertTrue(prompt.contains("MUST DELIVER:"))
        assertTrue(prompt.contains("PLAYER: Where is the key?"))
        assertTrue(
            SentencePieceTokenEstimator.countTokens(prompt) <= NpcConversationEngine.MAX_CONVERSATION_TURN_TOKENS
        )
    }

    // ---- Fix 3: tolerant block parsing ----

    @Test
    fun parseBlocksNormalizesCaseAndKeepsBodyFields() {
        val raw = """
            Place: Oakhollow
            Description: A mill town.

            **Npc:** Tilda Marsh
            Role: baker
            Faction: Millers Guild
            Found at: Oakhollow

            Clue: Old Map
            Clue: Hidden waterfall trail
            Found at: Tilda Marsh

            Clue: Rusty Key
            Clue: Found under the mat

            Character: Hero
            Faction: Red Rock Watch

            Religion: Dawn Choir
            Scale: Small Cult
        """.trimIndent()
        val blocks = CampaignBuilder.parseBlocks(raw)
        assertEquals(listOf("PLACE", "NPC", "CLUE", "CLUE", "CHARACTER", "RELIGION"), blocks.map { it.kind })
        assertTrue(blocks[1].body.any { it.startsWith("Faction:") })
        assertTrue(blocks[2].body.any { it.startsWith("Clue: Hidden") })
        assertTrue(blocks[3].body.any { it.startsWith("Clue: Found under") })
        assertTrue(blocks[4].body.any { it.startsWith("Faction:") })
        assertEquals("Oakhollow", blocks[0].name)
    }

    @Test
    fun splitOpeningSceneIsCaseInsensitive() {
        val (scene, narration) = splitOpeningScene("Scene:\nLocation: Oakhollow\nNarration:\nRain falls on the cobbles.")
        assertTrue(scene.contains("Oakhollow"))
        assertEquals("Rain falls on the cobbles.", narration)
    }
}
