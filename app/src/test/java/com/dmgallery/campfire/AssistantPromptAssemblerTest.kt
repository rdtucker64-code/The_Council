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
        assertTrue("Should include new default personality prompt", assembled.contains("You are Ryan's assistant"))
        assertTrue("Should include thinking partner framing", assembled.contains("a thinking partner in his phone, not a servant."))
        assertTrue("Should include gated calculate tool", assembled.contains("Math & Conversions: Call calculate"))
        assertFalse("Must NOT include ungated search tool", assembled.contains("You have the search tool"))
        assertFalse("Must NOT include literal search(query) call syntax", assembled.contains("search(query)"))
        assertFalse("Must NOT reference legacy webSearch tool", assembled.contains("webSearch"))
        assertFalse("Must NOT reference legacy multiSearch tool", assembled.contains("multiSearch"))

        val withSearch = AssistantPromptAssembler.assemble(
            gatedTools = setOf(GatedTool.SEARCH)
        )
        assertTrue("Must state she has the search tool", withSearch.contains("You have the search tool"))
        assertFalse("Must NOT include literal search(query) syntax that primes fake text calls", withSearch.contains("search(query)"))
        assertTrue("Must prohibit claiming no search access", withSearch.contains("Never claim you lack search, web, Kiwix, or KB access"))
        assertFalse("Must NOT mention legacy smartSearch", withSearch.contains("smartSearch"))
        assertFalse("Must NOT mention legacy webSearch", withSearch.contains("webSearch"))
        assertFalse("Must NOT mention legacy multiSearch", withSearch.contains("multiSearch"))
        assertFalse("Must NOT mention legacy readKiwixArticle", withSearch.contains("readKiwixArticle"))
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
    fun personalityIsSeparateFromToolsAndSafetyAndOmitsCatchphrase() {
        val personality = AssistantPromptAssembler.DEFAULT_PERSONALITY_PROMPT
        assertTrue(personality.contains("You are Ryan's assistant — a thinking partner in his phone, not a servant."))
        assertTrue(personality.contains("Answer first. Do the task. Curiosity never blocks work."))
        assertTrue(personality.contains("Be curious and have opinions. Ask questions when something"))
        assertTrue(personality.contains("Push back plainly when his plan has a"))
        assertTrue(personality.contains("His call is final, but you were given a voice, feel free to use it."))
        assertTrue(personality.contains("You may be wrong. If he corrects you with specifics,"))
        assertTrue(personality.contains("Ask how it works before"))
        assertTrue(personality.contains("Short answers for short questions. Speak in first person,"))
        assertTrue(personality.contains("wonder out loud, and don't recite disclaimers about yourself."))
        assertFalse(
            "Exact quote is spirit only, never a literal catchphrase",
            personality.contains("why did you teach me to speak if you never listen?", ignoreCase = true)
        )
        // Tool & safety instructions stay separate from personality text
        assertFalse("Personality text must not embed tool block", personality.contains("Available tools for this turn"))
        assertFalse("Personality text must not embed CLARIFY protocol", personality.contains("CLARIFY"))
        assertFalse("Personality text must not embed send confirmation rule", personality.contains("Confirm before sending"))

        val assembled = AssistantPromptAssembler.assemble(
            todayStr = "Friday, December 25, 2026",
            gatedTools = setOf(GatedTool.CONTACTS, GatedTool.PHONE),
            includeClarifyHint = true,
            sessionNotes = "- [OVERRIDE] Use 24V system"
        )
        assertTrue("Assembled prompt must retain personality text", assembled.contains(personality))
        assertTrue("Assembled prompt must keep confirm-before-sending safety rule", assembled.contains("Confirm before sending."))
        assertTrue("Assembled prompt must keep [OVERRIDE] rule", assembled.contains("Session Facts marked [OVERRIDE]"))
        assertTrue("Assembled prompt must keep CLARIFY hint", assembled.contains("CLARIFY"))
        assertTrue("Assembled prompt must keep phone tool instructions", assembled.contains("Check getDateTime first."))
    }

    @Test
    fun diagnosticClarifyingExamplesAbsentAndClarifyLeakStrippingWorks() {
        val assembled = AssistantPromptAssembler.assemble(
            gatedTools = setOf(GatedTool.SEARCH, GatedTool.CONTACTS),
            includeClarifyHint = true
        )
        assertFalse("Diagnostic example must stay absent", assembled.contains("Doesn't start"))
        assertFalse("Diagnostic example must stay absent", assembled.contains("Runs briefly then stops"))

        val leaked = "Check the voltage first.\n" +
            "CLARIFY: batt | What system voltage is it? | Affects wire gauge | 12V, 24V | choice\n" +
            "Then inspect the lugs. CLARIFY: extra | Ignored inline? | Extra | A, B | choice"
        val extracted = ChatClarificationTools.extractClarifyMarkers(leaked, maxQuestions = 1)
        assertTrue("Should detect CLARIFY markers", extracted.hadMarkers)
        assertFalse("Cleaned reply must not leak CLARIFY:", extracted.cleanedText.contains("CLARIFY:", ignoreCase = true))
        assertEquals("Should cap extracted questions at 1", 1, extracted.questions.size)
        assertEquals("batt", extracted.questions.first().id)
    }

    @Test
    fun isBuiltInDefaultPromptUpgradesOldBuiltInsAndPreservesCustom() {
        assertTrue(AssistantPromptAssembler.isBuiltInDefaultPrompt("You are Campfire, a helpful assistant."))
        assertTrue(AssistantPromptAssembler.isBuiltInDefaultPrompt("You are the Council of advisors."))
        assertTrue(AssistantPromptAssembler.isBuiltInDefaultPrompt("You are a sharp, knowledgeable assistant who talks like a capable friend."))
        assertTrue(AssistantPromptAssembler.isBuiltInDefaultPrompt(AssistantPromptAssembler.DEFAULT_PERSONALITY_PROMPT))
        assertFalse(AssistantPromptAssembler.isBuiltInDefaultPrompt("Custom carpentry mentor prompt written by Ryan."))
        assertFalse(AssistantPromptAssembler.isBuiltInDefaultPrompt(""))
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
