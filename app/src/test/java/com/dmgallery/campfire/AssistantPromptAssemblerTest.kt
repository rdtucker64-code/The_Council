package com.dmgallery.campfire

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantPromptAssemblerTest {

    @Test
    fun assistantPromptStaysLightAndOnlyInjectsGatedTools() {
        val assembled = AssistantPromptAssembler.assemble(
            todayStr = "Saturday, December 12, 2026",
            gatedTools = setOf(GatedTool.CALCULATE),
            includeClarifyHint = true,
            sessionNotes = "- 12V battery bank",
            earlierMessageCount = 4
        )
        assertTrue("Should include light default prompt", assembled.contains("capable friend: warm, direct, and practical"))
        assertTrue("Should include gated calculate tool", assembled.contains("Math & Conversions: Call calculate"))
        assertFalse("Must NOT include ungated webSearch tool", assembled.contains("webSearch"))
        assertFalse("Must NOT include [OVERRIDE] rule when session notes have no overrides", assembled.contains("[OVERRIDE]"))
        assertFalse("Must NOT include negative greeting prohibition", assembled.contains("Do NOT greet"))
        assertTrue("Should include positive continuity cue", assembled.contains("Ongoing conversation (4 earlier messages)"))
        assertFalse("Must NOT mention owner name in assistant prompt", assembled.contains("personal council of alternate-self advisors"))

        val withOverride = AssistantPromptAssembler.assemble(
            sessionNotes = "- [OVERRIDE] Use 24V system",
            gatedTools = emptySet()
        )
        assertTrue("Should include [OVERRIDE] rule when session notes contain [OVERRIDE]", withOverride.contains("Session Facts marked [OVERRIDE]"))
        assertFalse("Should omit Available tools header when no tools are gated", withOverride.contains("Available tools for this turn:"))
    }

    @Test
    fun dmNarratorUsesUpdatedSamplingAndThreeToFiveSentences() {
        assertEquals(0.8f, DndConfig.DM_PLAY.temperature, 0.001f)
        assertEquals(260, DndConfig.DM_PLAY.maxTokens)
        val sys = PromptAssembler.buildNarratorSystemPrompt("noir mystery", CampaignSkin.defaultFantasy())
        assertTrue("Narrator prompt should ask for 3-5 concise sentences", sys.contains("3-5 concise sentences"))
        assertTrue("Narrator prompt should guide room entry description", sys.contains("On room entry"))
        assertTrue("Narrator prompt should guide action attempt & outcome", sys.contains("attempt and result"))
    }

    @Test
    fun npcTurnDirectiveAssemblerCapsStackedDirectivesToTopTwoAndGatesVolunteers() {
        val card = NpcConversationCard(
            npcId = "npc_1",
            name = "Bram",
            oneLineDescription = "village blacksmith",
            want = "keep the forge lit",
            personality = "blunt",
            knows = emptyList(),
            currentMood = "tense",
            relationshipScore = 0,
            activeTurnReaction = "Drops his tongs in shock.",
            claimCheckLine = "Claimed ledger NOT FOUND.",
            unrevealedVolunteerTopics = listOf("heard strange carts at midnight")
        )

        val directives = NpcConversationEngine.assembleNpcTurnDirectives(
            card = card,
            playerActionDirective = "Player flashed a brass badge.",
            witnessClaimDirective = "Guard says Bram was at the docks.",
            mustDeliverLines = listOf("Hand over the iron key."),
            isMajorNewsReaction = true
        )
        assertEquals("Should cap stacked directives to top 2 by priority", 2, directives.size)
        assertTrue("Priority 1 must be MUST DELIVER", directives[0].startsWith("MUST DELIVER:"))
        assertTrue("Priority 2 must be IMMEDIATE EMOTIONAL REACTION", directives[1].startsWith("IMMEDIATE EMOTIONAL REACTION"))

        val highPriorityPrompt = NpcConversationEngine.buildConversationTurnPrompt(
            card = card,
            revealedFactIds = emptySet(),
            transcript = emptyList(),
            playerMessage = "Hand over the key!",
            mustDeliverLines = listOf("Hand over the iron key.")
        )
        assertTrue("Should include TURN FOCUS block", highPriorityPrompt.contains("TURN FOCUS:"))
        assertFalse("Should gate out CAN VOLUNTEER when MUST DELIVER is active", highPriorityPrompt.contains("CAN VOLUNTEER:"))

        val idleCard = card.copy(activeTurnReaction = "", claimCheckLine = "")
        val idlePrompt = NpcConversationEngine.buildConversationTurnPrompt(
            card = idleCard,
            revealedFactIds = emptySet(),
            transcript = emptyList(),
            playerMessage = "Anything unusual lately?"
        )
        assertTrue("Should include CAN VOLUNTEER when no high-priority directive fires", idlePrompt.contains("CAN VOLUNTEER:"))
    }
}
