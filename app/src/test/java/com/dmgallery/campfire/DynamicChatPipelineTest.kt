package com.dmgallery.campfire

import com.google.ai.edge.litertlm.Tool
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DynamicChatPipelineTest {

    // ── Phase 1A: ChatReplyGuard ──

    @Test
    fun guardFlagsStructuralSignalsFirst() {
        // 1. Thrown exception
        val vEx = ChatReplyGuard.evaluate(
            rawReply = "",
            cleanReply = "",
            thrownException = RuntimeException("Failed to parse tool calls"),
            toolsWereAttached = true
        )
        assertTrue(vEx.shouldRetry)
        assertTrue(vEx.structural)

        // 2. Malformed tool call artifacts left in raw reply
        val vMal = ChatReplyGuard.evaluate(
            rawReply = "Let me check <|tool_call>call:smartSearch{query:header}<|>",
            cleanReply = "Let me check",
            toolsWereAttached = true
        )
        assertTrue(vMal.shouldRetry)
        assertTrue(vMal.structural)

        // 3. EMPTY tool outcome flags structurally
        val vEmpty = ChatReplyGuard.evaluate(
            rawReply = "I couldn't find anything.",
            cleanReply = "I couldn't find anything.",
            toolOutcomes = listOf(ToolOutcome("kb", ToolCallStatus.EMPTY, "no notes found")),
            toolsWereAttached = true
        )
        assertTrue(vEmpty.shouldRetry)
        assertTrue(vEmpty.structural)
        assertEquals("kb", vEmpty.failedToolName)

        // 4. ERROR tool outcome flags structurally
        val vErr = ChatReplyGuard.evaluate(
            rawReply = "Error calculating.",
            cleanReply = "Error calculating.",
            toolOutcomes = listOf(ToolOutcome("calculate", ToolCallStatus.ERROR, "Invalid expression")),
            toolsWereAttached = true
        )
        assertTrue(vErr.shouldRetry)
        assertTrue(vErr.structural)
        assertEquals("calculate", vErr.failedToolName)
    }

    @Test
    fun guardFlagsShortApologyButNeverLongSubstantiveAnswerWithWordTool() {
        val screenshotApology = "I'm sorry, I'm having a little trouble with that tool right now. " +
                "Can I help you with this using the building codebook to look up the requirements for headers?"
        val vApology = ChatReplyGuard.evaluate(
            rawReply = screenshotApology,
            cleanReply = screenshotApology,
            toolsWereAttached = false
        )
        assertTrue("Short tool apology must trigger retry", vApology.shouldRetry)
        assertFalse("String match is secondary (non-structural)", vApology.structural)

        val longAnswer = buildString {
            append("A 3-ply 2x6 header for a 38 1/2 inch door opening under a truss-only roof on a 28 ft wide house ")
            append("is generally adequate at 50 psf ground snow load (my estimate, verify against IRC Table R602.7(1)). ")
            append("Make sure you use a good framing tool to check plumb and keep a 1/2 inch spacer inside a 2x6 wall ")
            append("so the 4 1/2 inch built-up header sits flush with sheathing. ")
            append("Also check jack stud count with your local building inspector before closing the wall.")
        }
        assertTrue(longAnswer.length >= ChatReplyGuard.SHORT_REPLY_THRESHOLD)
        val vLong = ChatReplyGuard.evaluate(
            rawReply = longAnswer,
            cleanReply = longAnswer,
            toolsWereAttached = false
        )
        assertFalse("Long substantive answer mentioning 'tool' must NOT trigger retry", vLong.shouldRetry)
    }

    // ── Phase 1B: ToolGate ──

    @Test
    fun toolGateDefaultsToEmptyAndOnlyAttachesMatchingTriggers() {
        val fullProfile = ProfileEntity(
            id = "general",
            name = "Chat",
            systemPrompt = SYSTEM_PROMPT,
            createdAt = 0L,
            toolsEnabled = true,
            webSearchEnabled = true,
            kiwixEnabled = true,
            smartSearchEnabled = true,
            contactsEnabled = true,
            phoneToolsEnabled = true,
            imageGenEnabled = true,
            musicGenEnabled = true,
            sessionNotesEnabled = true
        )

        val noSearchProfile = fullProfile.copy(
            webSearchEnabled = false,
            kiwixEnabled = false,
            smartSearchEnabled = false
        )

        assertTrue("Greeting must get zero tools", ToolGate.selectTools("hi", fullProfile).isEmpty())
        assertEquals(
            "Substantive technical question must attach SEARCH when search is enabled",
            setOf(GatedTool.SEARCH),
            ToolGate.selectTools("should I have gone with the 2x10", fullProfile)
        )
        assertTrue(
            "Substantive question must get zero tools when search is disabled on profile",
            ToolGate.selectTools("should I have gone with the 2x10", noSearchProfile).isEmpty()
        )
        assertEquals(
            "Pocket door troubleshooting prompt must attach SEARCH so the model can look up specifics",
            setOf(GatedTool.SEARCH),
            ToolGate.selectTools(
                "whats some stuff that could go wrong with pocket doors",
                fullProfile
            )
        )

        assertEquals(
            setOf(GatedTool.CALCULATE),
            ToolGate.selectTools("calculate 5' 3 1/2\" + 2' 9 3/4\"", fullProfile)
        )
        assertEquals(
            setOf(GatedTool.KB_READ),
            ToolGate.selectTools("what did I save in my notes about the barn?", fullProfile)
        )
        assertEquals(
            setOf(GatedTool.KB_READ, GatedTool.KB_WRITE),
            ToolGate.selectTools("save this to my notes", fullProfile)
        )
        assertEquals(
            setOf(GatedTool.KB_WRITE),
            ToolGate.selectTools("remember this", fullProfile)
        )
        assertEquals(
            setOf(GatedTool.KIWIX_READ_ARTICLE),
            ToolGate.selectTools("read article 2", fullProfile)
        )
        assertTrue(
            "Attachment triggers DOCS_OCR",
            GatedTool.DOCS_OCR in ToolGate.selectTools("summarize this pdf", fullProfile, hasAttachment = true)
        )
    }

    @Test
    fun clarifyMarkerExtractionWorksWithoutClarificationTool() {
        val modelReply = """
            For openings under 4 ft, 3-ply 2x6 often works for roof-only loads, depending on building width and snow load.
            CLARIFY: snow_zone | What is your town's ground snow load? | Needed for IRC Table R602.7(1) | 30 psf, 50 psf, 70 psf | choice
        """.trimIndent()

        val extracted = ChatClarificationTools.extractClarifyMarkers(modelReply)
        assertEquals(1, extracted.questions.size)
        assertEquals("snow_zone", extracted.questions[0].id)
        assertEquals(3, extracted.questions[0].options.size)
        assertFalse("Raw CLARIFY line must be stripped from visible reply", extracted.cleanedText.contains("CLARIFY:"))
        assertTrue("Main answer text must remain intact", extracted.cleanedText.contains("3-ply 2x6"))
    }

    @Test
    fun clarifyMarkerExtractionRejectsLiteralPlaceholdersAndStripsBoldMarkers() {
        val modelReply = """
            Check the water line connection and the ice mold first.
            **CLARIFY: id | prompt | help | Opt 1, Opt 2 | choice**
        """.trimIndent()

        val extracted = ChatClarificationTools.extractClarifyMarkers(modelReply)
        assertTrue("Placeholder marker should still be detected and stripped", extracted.hadMarkers)
        assertTrue("Placeholder question must not open a popup", extracted.questions.isEmpty())
        assertFalse("Bolded CLARIFY line must be stripped from visible reply", extracted.cleanedText.contains("CLARIFY:"))
        assertTrue("Helpful answer text must remain intact", extracted.cleanedText.contains("water line connection"))
    }

    // ── Phase 2: RowSafeTruncator & DynamicRetriever ──

    @Test
    fun rowSafeTruncatorPreservesHeaderSpanRowAndNeverSplitsMidRow() {
        val sb = StringBuilder()
        sb.append("SECTION R602.7.5 SUPPORTS FOR HEADERS\n")
        sb.append("TABLE R602.7(1) GIRDER SPANS AND HEADER SPANS FOR EXTERIOR BEARING WALLS\n")
        sb.append("Supporting | Header Size | Building Width 20ft | Building Width 28ft | Building Width 36ft | NJ\n")
        for (i in 1..60) {
            val spanLabel = if (i == 45) "4-0" else "${i + 4}-6"
            sb.append("Roof and ceiling row $i | 2-2x6 SPF #2 | $spanLabel | $spanLabel | $spanLabel | 2\n")
        }
        val hugeTable = sb.toString()
        assertTrue(hugeTable.length > RowSafeTruncator.DEFAULT_CODE_BOOK_BUDGET)

        val truncated = RowSafeTruncator.truncate(
            body = hugeTable,
            maxChars = RowSafeTruncator.DEFAULT_CODE_BOOK_BUDGET,
            spanHint = "[Span conversion: 41 inches = 3.42 ft (3' 5\"). Round up to (4 ft).]",
            keywords = listOf("2x6", "28ft"),
            tableRefHint = "Table R602.7(1)"
        )

        assertTrue("Output length ${truncated.length} must be <= 2400", truncated.length <= 2400)
        assertTrue("Table header row must be preserved", truncated.contains("Supporting | Header Size |"))
        assertTrue("Span-hint matching 4-0 row must be prioritized and kept", truncated.contains("Roof and ceiling row 45 | 2-2x6 SPF #2 | 4-0 | 4-0 | 4-0 | 2"))
        assertTrue("Must include truncation notice", truncated.contains("[table truncated"))

        // Verify NO pipe-delimited row was cut mid-row (every pipe line must have all 5 pipes = 6 cells)
        val pipeLines = truncated.lines().filter { it.contains("|") }
        assertTrue(pipeLines.isNotEmpty())
        for (line in pipeLines) {
            assertEquals("Pipe row must remain intact: $line", 5, line.count { it == '|' })
        }
    }

    @Test
    fun dynamicRetrieverUsesCodeBookOnlyWhenHitsFoundAndNeverCallsRewriterOrWeb() = runBlocking {
        var rewriterCalled = false
        var webCalled = false
        var codeBookCalled = false

        val screenshotMsg = "im building a house for a guy and he only gave me 2x6 and 2x10 for headers for his load bearing walls. " +
                "all the openings were under 4ft so i decided to go with 3 ply 2x6 headers for everything. should i have gone woth the 2x10"

        val res = DynamicRetriever.retrieve(
            userMessage = screenshotMsg,
            sessionNotes = "",
            smartSearchEnabled = true,
            webAccessEnabled = true,
            isOnline = true,
            hasCodeBookInstalled = true,
            codeBookSearch = {
                codeBookCalled = true
                CodeBookLookupOutcome(
                    formattedText = "=== IRC Code Book: Table R602.7(1) ===\nRoof and ceiling | 2-2x6 | 3-2 | 2",
                    hitCount = 1,
                    sourceLabel = "IRC Code Book: Table R602.7(1)"
                )
            },
            rewriteWithLlm = {
                rewriterCalled = true
                """{"search":true,"queries":["header span"]}"""
            },
            webSearch = {
                webCalled = true
                "web results"
            },
            kiwixSearch = { null }
        )

        assertTrue("CodeBook search must run", codeBookCalled)
        assertTrue(res.usedCodeBook)
        assertFalse("CodeBook queries must NEVER call LLM rewriter when hits found", rewriterCalled)
        assertFalse("CodeBook queries must stay code-book ONLY when hits found", webCalled)
        assertFalse("headerCheck must NOT run when building width & snow load are missing", res.ranHeaderCheck)
        assertTrue(res.contextBlock.contains("Table R602.7(1)"))
    }

    @Test
    fun dynamicRetrieverFallsBackToWebOnlyOnZeroCodeBookHitsAndHandlesBadRewriterJson() = runBlocking {
        var rewriterCalled = false
        var webQueries = mutableListOf<String>()

        val res = DynamicRetriever.retrieve(
            userMessage = "IRC Table R602.7 header span for 3-ply 2x6 at 70 psf snow",
            sessionNotes = "",
            smartSearchEnabled = true,
            webAccessEnabled = true,
            isOnline = true,
            hasCodeBookInstalled = true,
            codeBookSearch = { CodeBookLookupOutcome("", 0, "") },
            rewriteWithLlm = {
                rewriterCalled = true
                "NOT VALID JSON AT ALL sorry"
            },
            webSearch = { q ->
                webQueries.add(q)
                "Published span table excerpt for 2x6 headers under 70 psf snow load in residential framing."
            },
            kiwixSearch = { null }
        )

        assertTrue("Zero-hit code book must fall back to rewriter/web", rewriterCalled)
        assertTrue("Fallback keyword query must still execute web search", webQueries.isNotEmpty())
        assertTrue(res.usedWeb)
        assertTrue(res.contextBlock.contains("Published span table"))
    }

    @Test
    fun dynamicRetrieverInjectsHeaderCheckOnlyWhenAllFourFactsPresent() = runBlocking {
        // Missing ground snow load -> must NOT run headerCheck
        val incomplete = DynamicRetriever.retrieve(
            userMessage = "building is 28x64, openings are 38 1/2 inches, using 3-ply 2x6 headers",
            sessionNotes = "",
            smartSearchEnabled = false,
            webAccessEnabled = false,
            isOnline = false,
            hasCodeBookInstalled = false,
            codeBookSearch = { null },
            rewriteWithLlm = { null },
            webSearch = { null },
            kiwixSearch = { null }
        )
        assertFalse("Must NOT run headerCheck without ground snow load", incomplete.ranHeaderCheck)

        // All four present in Session Facts -> MUST run headerCheck & inject
        val completeFacts = """
            - 3-ply 2x6 headers on load bearing walls
            - 28x64 ft house
            - 38 1/2 inch door opening span
            - 50 psf ground snow load
        """.trimIndent()
        val complete = DynamicRetriever.retrieve(
            userMessage = "does my front door header pass?",
            sessionNotes = completeFacts,
            smartSearchEnabled = false,
            webAccessEnabled = false,
            isOnline = false,
            hasCodeBookInstalled = false,
            codeBookSearch = { null },
            rewriteWithLlm = { null },
            webSearch = { null },
            kiwixSearch = { null }
        )
        assertTrue("headerCheck must run when all 4 facts exist", complete.ranHeaderCheck)
        assertTrue(complete.contextBlock.contains(HeaderCheckCalculator.DISCLAIMER))
        assertTrue(complete.contextBlock.contains("0.7 x 50.0 psf ground = 35.0 psf"))
        assertTrue(complete.contextBlock.contains("C_r = 1.0"))
    }

    // ── Phase 3: SessionFactsScribe ──

    @Test
    fun scribeGateSkipsFactlessQuestionsAndPassesConcreteFacts() {
        assertFalse(SessionFactsScribe.shouldRun("what do you think?"))
        assertFalse(SessionFactsScribe.shouldRun("ok thanks"))
        assertFalse(SessionFactsScribe.shouldRun("why does that happen?"))
        assertTrue(SessionFactsScribe.shouldRun("the building is 28x64ft with 50 psf snow"))
        assertTrue(SessionFactsScribe.shouldRun("my 2016 F150 threw code P0302"))
        assertTrue(SessionFactsScribe.shouldRun("the building inspector told me 2 jack studs if its over 5 feet"))
    }

    @Test
    fun scribeStripsModelOverrideTagsAndOnlyAppliesOverrideDeterministically() {
        // User message without override phrase -> model's [OVERRIDE] must be stripped
        val noOverrideMsg = "the building is 28x64ft in Maine"
        val outNoOverride = SessionFactsScribe.processScribeOutput(
            rawOutput = "- [OVERRIDE] Building is 28x64ft in Maine",
            userMessage = noOverrideMsg
        )
        assertEquals(listOf("- Building is 28x64ft in Maine"), outNoOverride)

        // User message with override phrase -> Kotlin tags [OVERRIDE]
        val overrideMsg = "the building inspector told me 2 jack studs if its over 5 feet"
        val outOverride = SessionFactsScribe.processScribeOutput(
            rawOutput = "- Inspector requires 2 jack studs over 5 feet",
            userMessage = overrideMsg
        )
        assertEquals(listOf("- [OVERRIDE] Inspector requires 2 jack studs over 5 feet"), outOverride)
    }

    @Test
    fun scribeDropsBulletsWithHallucinatedNumbersDimensionsOrCodes() {
        val userMsg = "my biggest span is 38 1/2 inches on a 28x64 house with code P0302"
        val rawBullets = """
            - Biggest span is 38 1/2 inches
            - House footprint is 28x64
            - Engine error code P0302
            - Span is 38.5 inches (converted)
            - Snow load is 50 psf
            - Error code P0301
            - Wall height 100 1/2 inches
        """.trimIndent()

        val processed = SessionFactsScribe.processScribeOutput(rawBullets, userMsg)
        assertEquals(3, processed.size)
        assertTrue(processed.any { it.contains("38 1/2") })
        assertTrue(processed.any { it.contains("28x64") })
        assertTrue(processed.any { it.contains("P0302") })
        assertFalse("Converted 38.5 not verbatim in user msg must be dropped", processed.any { it.contains("38.5") })
        assertFalse("Hallucinated 50 psf must be dropped", processed.any { it.contains("50") })
        assertFalse("Hallucinated P0301 must be dropped", processed.any { it.contains("P0301") })
        assertFalse("Hallucinated 100 1/2 must be dropped", processed.any { it.contains("100 1/2") })
    }

    @Test
    fun scribeMergeIsAppendOnlyAndToggleOverrideWorks() {
        val initial = "- 28x64 house\n- Truss roof only"
        val merged = SessionFactsScribe.mergeFacts(
            existingNotes = initial,
            newBullets = listOf("- 28x64 house", "- [OVERRIDE] Inspector: 1 jack stud up to 5 ft")
        )
        val lines = merged.lines()
        assertEquals(3, lines.size)
        assertEquals("- 28x64 house", lines[0])
        assertEquals("- Truss roof only", lines[1])
        assertEquals("- [OVERRIDE] Inspector: 1 jack stud up to 5 ft", lines[2])

        val toggled = SessionFactsScribe.toggleOverrideOnLine(merged, 0)
        assertEquals("- [OVERRIDE] 28x64 house", toggled.lines()[0])
        val toggledBack = SessionFactsScribe.toggleOverrideOnLine(toggled, 0)
        assertEquals("- 28x64 house", toggledBack.lines()[0])
    }

    // ── Phase 4: HeaderCheckCalculator & CalculateTools ──

    @Test
    fun headerCheckIsNotExposedAsLlmToolAndComputesHandVerifiedResults() {
        // Verify NO @Tool annotations exist on HeaderCheckCalculator
        val annotated = HeaderCheckCalculator::class.java.declaredMethods.filter {
            it.isAnnotationPresent(Tool::class.java)
        }
        assertTrue("headerCheck must NOT be exposed as an LLM @Tool", annotated.isEmpty())

        // Hand-verified case: 3-ply 2x6 SPF #2, 38.5" span, 28 ft building width, 50 psf ground snow
        // Roof snow = 0.7 * 50 = 35 psf; dead = 15 psf -> total = 50 psf
        // Default trib = 28/2 + 2 = 16 ft -> w = 800 plf = 66.67 lb/in
        // M = 66.67 * 38.5^2 / 8 = 12,352 lb-in; S = 4.5 * 5.5^2 / 6 = 22.6875 -> fb = 544.4 psi
        // Fb' = 875 * 1.15 * 1.3 * 1.0 = 1308.1 psi -> 41.6% PASS
        val pass50 = HeaderCheckCalculator.headerCheck(
            spanIn = 38.5,
            depthIn = 6.0,
            plies = 3,
            speciesGrade = "", // blank -> defaults to SPF #2
            buildingWidthFt = 28.0,
            groundSnowPsf = 50.0
        )
        assertTrue(pass50.contains("SPF #2"))
        assertTrue(pass50.contains("0.7 x 50.0 psf ground = 35.0 psf"))
        assertTrue(pass50.contains("assumed 28.0/2 + 2.0 ft overhang"))
        assertTrue(pass50.contains("C_r = 1.0"))
        assertTrue(pass50.contains("Result: PASS"))
        assertTrue(pass50.contains(HeaderCheckCalculator.DISCLAIMER))

        // 70 psf ground snow at 72" span on 3-ply 2x6 -> MUST FAIL bending
        val fail70Long = HeaderCheckCalculator.headerCheck(
            spanIn = 72.0,
            depthIn = 6.0,
            plies = 3,
            speciesGrade = "SPF #2",
            buildingWidthFt = 28.0,
            groundSnowPsf = 70.0
        )
        assertTrue(fail70Long.contains("0.7 x 70.0 psf ground = 49.0 psf"))
        assertTrue(fail70Long.contains("Result: FAIL"))
        assertTrue(fail70Long.contains(HeaderCheckCalculator.DISCLAIMER))

        // Unknown species returns clear error listing supported grades
        val unknown = HeaderCheckCalculator.headerCheck(
            spanIn = 38.5,
            depthIn = 6.0,
            plies = 3,
            speciesGrade = "Southern Pine #1",
            buildingWidthFt = 28.0,
            groundSnowPsf = 50.0
        )
        assertTrue(unknown.contains("unsupported species/grade"))
        assertTrue(unknown.contains("SPF #2"))
        assertTrue(unknown.contains(HeaderCheckCalculator.DISCLAIMER))
    }

    @Test
    fun calculateToolsNewUnitAndElectricalHelpers() {
        assertEquals("212", CalculateTools.evaluateExpression("c_to_f(100)"))
        assertEquals("0", CalculateTools.evaluateExpression("f_to_c(32)"))
        assertEquals("15", CalculateTools.evaluateExpression("amps(1800, 120)"))
        assertEquals("2400", CalculateTools.evaluateExpression("watts(240, 10)"))
        assertEquals("4", CalculateTools.evaluateExpression("ohms(12, 3)"))
        assertEquals("1", CalculateTools.evaluateExpression("acres(43560)"))
    }

    @Test
    fun clarifyMarkerCapsAtSingleQuestionAndSuppressesChainedOrDeferredPopups() {
        val multiClarify = """
            Check the overhead rollers and track alignment first.
            CLARIFY: symptom | What happens when you slide the door? | Pinpoints roller vs track binding | Rubs on jamb, Drops off track, Stops halfway | choice
            CLARIFY: material | What material is the door? | Background detail | Wood, Hollow core, Glass | choice
        """.trimIndent()

        val extracted = ChatClarificationTools.extractClarifyMarkers(multiClarify)
        assertEquals("Must cap inline CLARIFY markers to 1 question", 1, extracted.questions.size)
        assertEquals("symptom", extracted.questions[0].id)
        assertFalse(extracted.cleanedText.contains("CLARIFY:"))

        assertTrue(
            "Must suppress popup immediately after user submits clarify sheet",
            ChatClarificationTools.shouldSuppressClarifyPopup("What material are the doors made of?: Wood", fromClarifySheet = true)
        )
        assertTrue(
            "Must suppress popup when user says they haven't looked yet / going later",
            ChatClarificationTools.shouldSuppressClarifyPopup("house is ~ 20 to 30 years old, im going to look at them later today for an estimate so ill find out more then")
        )
        assertTrue(
            ChatClarificationTools.shouldSuppressClarifyPopup("i havent looked at them yet")
        )
        assertFalse(
            ChatClarificationTools.shouldSuppressClarifyPopup("My dishwasher stops mid-cycle and flashes an error light")
        )
    }

    @Test
    fun rewriterParsesUpToThreeQueriesSkipsVagueFallbackAndInjectsGroundingRule() = runBlocking {
        val threeQueryJson = """{"search":true,"queries":["Johnson 1500 pocket door hanger adjustment","pocket door roller jump track fix","Johnson 1125 ball bearing roller replacement"]}"""
        val parsed = DynamicRetriever.parseRewriterJson(threeQueryJson, "pocket door hardware")
        assertTrue(parsed.shouldSearch)
        assertEquals(3, parsed.queries.size)

        // Malformed rewriter output on pure opinion/brainstorming must NOT fire fallback search
        val opinionFallback = DynamicRetriever.parseRewriterJson(
            "not json",
            "what do you think makes a good weekend hobby"
        )
        assertFalse("Pure opinion/brainstorming without lookup signals must not fallback-search", opinionFallback.shouldSearch)

        // Malformed rewriter output on physical repair / diagnostic / inspection questions MUST fallback-search
        assertTrue(
            "Symptom diagnostic must pass lookup signal gate",
            DynamicRetriever.parseRewriterJson(
                "not json",
                "theyre hard to pull out of the pocket all the hardware on the doorside seems fine"
            ).shouldSearch
        )
        assertTrue(
            "Inspection how-to must pass lookup signal gate",
            DynamicRetriever.parseRewriterJson(
                "not json",
                "how can i check the hardware when i go there tonight"
            ).shouldSearch
        )
        assertTrue(
            "Failure-mode question on physical assembly must pass lookup signal gate",
            DynamicRetriever.parseRewriterJson(
                "not json",
                "what could go wrong with pocket doors"
            ).shouldSearch
        )

        // Grounding instruction must be injected whenever web/library context is retrieved
        val res = DynamicRetriever.retrieve(
            userMessage = "ivermectin pour-on cattle dose ml per kg",
            sessionNotes = "",
            smartSearchEnabled = true,
            webAccessEnabled = true,
            isOnline = true,
            hasCodeBookInstalled = false,
            codeBookSearch = { null },
            rewriteWithLlm = { """{"search":true,"queries":["ivermectin topical cattle dosage mg kg merck vet manual","cattle pour on dewormer withdrawal time extension"]}""" },
            webSearch = { q -> "[Source: Merck Vet Manual — https://www.merckvetmanual.com/cattle] Topical ivermectin is administered at 500 mcg/kg (1 mL per 10 kg body weight) for '$q'." },
            kiwixSearch = { null }
        )
        assertTrue(res.usedWeb)
        assertEquals(2, res.sources.count { it.startsWith("Web search:") })
        assertTrue("Context block must include grounding and conflict-noting instruction", res.contextBlock.contains("Reference data below"))
        assertTrue(res.contextBlock.contains("conflicts or gaps"))
    }

    @Test
    fun pushbackTriggersForcedSearchUsingRecentConversationTopic() = runBlocking {
        assertTrue(DynamicRetriever.isPushbackOrSpecificityDemand("still basics"))
        assertTrue(DynamicRetriever.isPushbackOrSpecificityDemand("be more specific"))
        assertTrue(DynamicRetriever.isPushbackOrSpecificityDemand("that's too generic, give me actual parts"))
        assertTrue(DynamicRetriever.isPushbackOrSpecificityDemand("can you look it up"))
        assertFalse(DynamicRetriever.isPushbackOrSpecificityDemand("thanks, that makes sense"))
        assertFalse(DynamicRetriever.isPushbackOrSpecificityDemand("what causes a pocket door to bind"))

        val executedQueries = mutableListOf<String>()
        val res = DynamicRetriever.retrieve(
            userMessage = "still basics, be more specific",
            sessionNotes = "",
            smartSearchEnabled = true,
            webAccessEnabled = true,
            isOnline = true,
            hasCodeBookInstalled = false,
            codeBookSearch = { null },
            // Even if rewriter wrongly says search=false, forceSearch MUST override using recentContext
            rewriteWithLlm = { """{"search":false,"queries":[]}""" },
            webSearch = { q ->
                executedQueries.add(q)
                "[Source: Fine Homebuilding] Check pocket door split jamb nails, hanger apron adjustment wrench, and floor guide clearance."
            },
            kiwixSearch = { null },
            recentContext = "Topic: Pocket Door Troubleshoot\ntheyre hard to pull out of the pocket",
            enableLlmRewriter = true,
            forceSearch = true
        )

        assertTrue("Pushback turn must force web search", res.usedWeb)
        assertEquals(1, executedQueries.size)
        val qLower = executedQueries[0].lowercase()
        assertTrue("Forced query must target recent topic, got: $qLower", qLower.contains("pocket") && qLower.contains("door"))
        assertFalse("Forced query must strip pushback meta-words, got: $qLower", qLower.contains("basics") || qLower.contains("specific"))
        assertTrue(res.contextBlock.contains("Reference data below"))
    }
}
