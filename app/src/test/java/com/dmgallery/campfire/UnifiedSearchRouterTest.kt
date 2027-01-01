package com.dmgallery.campfire

import android.content.ContextWrapper
import com.dmgallery.campfire.assistant.OverlayAgentController
import com.dmgallery.campfire.assistant.PhoneActionGate
import com.dmgallery.campfire.search.ProviderOutcome
import com.dmgallery.campfire.search.PseudoToolCallInterceptor
import com.dmgallery.campfire.search.SearchCandidate
import com.dmgallery.campfire.search.SearchIntentRouter
import com.dmgallery.campfire.search.SearchProvider
import com.dmgallery.campfire.search.SearchResultFormatter
import com.dmgallery.campfire.search.SearchResultMerger
import com.dmgallery.campfire.search.SearchScope
import com.dmgallery.campfire.search.SearchSourceKind
import com.dmgallery.campfire.search.SearchTool
import com.dmgallery.campfire.search.SearchToolSpine
import com.dmgallery.campfire.search.UnifiedSearchRouter
import com.dmgallery.campfire.search.WifiConnectivityChecker
import com.google.ai.edge.litertlm.Tool
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock

class UnifiedSearchRouterTest {

    private class FakeProvider(
        override val sourceName: String,
        override val timeoutMs: Long = 2_000L,
        override val usesNativeZim: Boolean = false,
        private val block: (query: String, excludeNoteIds: Set<String>) -> ProviderOutcome
    ) : SearchProvider {
        val calls = AtomicInteger(0)
        override fun search(query: String, excludeNoteIds: Set<String>): ProviderOutcome {
            calls.incrementAndGet()
            return block(query, excludeNoteIds)
        }
    }

    private class FakeWifi(var wifi: Boolean) : WifiConnectivityChecker {
        override fun isWifiConnected(): Boolean = wifi
    }

    private class FakeKbDao(initial: List<KbEntryEntity> = emptyList()) : KbEntryDao {
        val entries = initial.toMutableList()
        val saveCalls = AtomicInteger(0)
        override fun observeForKb(kbId: String): Flow<List<KbEntryEntity>> = flowOf(entries.filter { it.kbId == kbId })
        override suspend fun getAllForKb(kbId: String): List<KbEntryEntity> = entries.filter { it.kbId == kbId }
        override suspend fun getById(id: String, kbId: String): KbEntryEntity? = entries.firstOrNull { it.id == id && it.kbId == kbId }
        override suspend fun getPinned(kbId: String): List<KbEntryEntity> = entries.filter { it.kbId == kbId && it.pinned }
        override suspend fun search(kbId: String, pattern: String, limit: Int): List<KbEntryEntity> =
            entries.filter { it.kbId == kbId }.take(limit)
        override suspend fun save(entry: KbEntryEntity) {
            saveCalls.incrementAndGet()
            entries.removeAll { it.id == entry.id }
            entries.add(entry)
        }
        override suspend fun delete(id: String, kbId: String) {
            entries.removeAll { it.id == id && it.kbId == kbId }
        }
        override suspend fun deleteAllForKb(kbId: String) {
            entries.removeAll { it.kbId == kbId }
        }
    }

    private fun fullProfile(
        web: Boolean = true,
        smart: Boolean = true,
        kiwix: Boolean = true
    ) = ProfileEntity(
        id = "general",
        name = "Chat",
        systemPrompt = AssistantPromptAssembler.DEFAULT_PERSONALITY_PROMPT,
        createdAt = 1L,
        toolsEnabled = true,
        webSearchEnabled = web,
        kiwixEnabled = kiwix,
        smartSearchEnabled = smart,
        contactsEnabled = true,
        phoneToolsEnabled = true
    )

    // 1. Parallel fan-out & no early stop
    @Test
    fun parallelFanOutRunsConcurrentlyAcrossAllSourcesWithNoEarlyStop() = runBlocking {
        val kb = FakeProvider("KB") { q, _ ->
            Thread.sleep(150)
            ProviderOutcome.Hits(
                "KB",
                listOf(SearchCandidate(SearchSourceKind.KB, "[KB: Barn Build]", "Barn Build", "Barn roof uses 2x8 rafters for $q.", noteId = "n1"))
            )
        }
        val web = FakeProvider("Web") { q, _ ->
            Thread.sleep(150)
            ProviderOutcome.Hits(
                "Web",
                listOf(SearchCandidate(SearchSourceKind.WEB, "[Web: finehomebuilding.com]", "Rafter Guide", "2x8 rafter framing specs for $q.", url = "https://www.finehomebuilding.com/rafter")),
                "page"
            )
        }
        val kiwix = FakeProvider("Kiwix", usesNativeZim = true) { q, _ ->
            Thread.sleep(120)
            ProviderOutcome.Hits(
                "Kiwix",
                listOf(
                    SearchCandidate(SearchSourceKind.WIKIPEDIA, "[Wikipedia]", "Rafter", "A rafter is one of a series of sloped structural members for $q."),
                    SearchCandidate(SearchSourceKind.APPROPEDIA, "[Appropedia]", "Timber Roof Framing", "Practical timber roof framing spans for $q.")
                )
            )
        }
        val irc = FakeProvider("IRC", usesNativeZim = true) { q, _ ->
            Thread.sleep(120)
            ProviderOutcome.Hits(
                "IRC",
                listOf(SearchCandidate(SearchSourceKind.IRC, "[IRC R802.4]", "R802.4 Rafters", "IRC R802.4 rafter spans for $q.", sectionId = "R802.4")),
                "section"
            )
        }

        val router = UnifiedSearchRouter(kb, web, kiwix, irc, FakeWifi(true), zimGate = ReentrantLock())
        val start = System.currentTimeMillis()
        val res = router.search("barn roof rafter framing")
        val elapsed = System.currentTimeMillis() - start

        assertEquals("KB must run", 1, kb.calls.get())
        assertEquals("Web must run", 1, web.calls.get())
        assertEquals("Kiwix must run even after Web/IRC hit (no early stop)", 1, kiwix.calls.get())
        assertEquals("IRC must run", 1, irc.calls.get())
        // KB(150) || Web(150) || ZIM-lane(Kiwix 120 + IRC 120 = 240) -> ~250ms, well below 540ms sequential sum
        assertTrue("Expected parallel execution (<480ms), took ${elapsed}ms", elapsed < 480L)
        assertTrue(res.hasHits)
        assertTrue(res.fencedBlock.contains("[KB: Barn Build]"))
        assertTrue(res.fencedBlock.contains("[Web: finehomebuilding.com]"))
        assertTrue(res.fencedBlock.contains("[Wikipedia]"))
        assertTrue(res.fencedBlock.contains("[IRC R802.4]"))
    }

    // 2. Wi-Fi-only gating (mobile data does not count)
    @Test
    fun wifiOnlyGatingSkipsWebWhenNotOnWifiWhileOtherSourcesAnswer() = runBlocking {
        val kb = FakeProvider("KB") { _, _ ->
            ProviderOutcome.Hits("KB", listOf(SearchCandidate(SearchSourceKind.KB, "[KB: Well Pump]", "Well Pump", "Hydraulic ram pump planned for creek feed.", noteId = "kb_pump")))
        }
        val web = FakeProvider("Web") { _, _ ->
            ProviderOutcome.Hits("Web", listOf(SearchCandidate(SearchSourceKind.WEB, "[Web: example.com]", "Ram Pump", "Web result", url = "https://example.com/ram")))
        }
        val kiwix = FakeProvider("Kiwix") { _, _ ->
            ProviderOutcome.Hits("Kiwix", listOf(SearchCandidate(SearchSourceKind.APPROPEDIA, "[Appropedia]", "Hydraulic ram pump", "A hydraulic ram pump uses water hammer pressure to lift water.")))
        }
        val irc = FakeProvider("IRC") { _, _ -> ProviderOutcome.Empty("IRC") }

        val wifi = FakeWifi(false)
        val router = UnifiedSearchRouter(kb, web, kiwix, irc, wifi, zimGate = ReentrantLock())
        val offlineRes = router.search("hydraulic ram pump")

        assertEquals("Web provider must NOT be called when Wi-Fi is off", 0, web.calls.get())
        assertFalse(offlineRes.webWasQueried)
        assertTrue(offlineRes.routingStatusLine.contains("Web: skipped, no Wi-Fi"))
        assertTrue(offlineRes.fencedBlock.contains("[KB: Well Pump]"))
        assertTrue(offlineRes.fencedBlock.contains("[Appropedia]"))

        wifi.wifi = true
        val onlineRes = router.search("hydraulic ram pump")
        assertEquals("Web provider must run when Wi-Fi is on", 1, web.calls.get())
        assertTrue(onlineRes.webWasQueried)
        assertTrue(onlineRes.fencedBlock.contains("[Web: example.com]"))
    }

    // 3. Merge, dedupe, relevance ranking & relevance floor
    @Test
    fun mergeDedupeRelevanceRankAndFloorDropsIncidentalNoise() {
        val candidates = listOf(
            // Duplicate URL (with/without www & trailing slash)
            SearchCandidate(SearchSourceKind.WEB, "[Web: merckvetmanual.com]", "Cattle Deworming", "Ivermectin cattle dosing is 500 mcg/kg topical pour-on.", url = "https://www.merckvetmanual.com/cattle/", authority = 9),
            SearchCandidate(SearchSourceKind.WEB, "[Web: merckvetmanual.com]", "Cattle Deworming Dup", "Ivermectin cattle dosing is 500 mcg/kg topical pour-on.", url = "https://merckvetmanual.com/cattle", authority = 5),
            // Same title across Web Wikipedia fallback & Offline Wikipedia ZIM -> deduped to 1
            SearchCandidate(SearchSourceKind.WEB, "[Web: en.wikipedia.org]", "Ivermectin", "Ivermectin is an antiparasitic medication used for cattle and livestock.", url = "https://en.wikipedia.org/wiki/Ivermectin", authority = 2),
            SearchCandidate(SearchSourceKind.WIKIPEDIA, "[Wikipedia]", "Ivermectin", "Ivermectin is an antiparasitic medication used for cattle and livestock.", authority = 3),
            // Low-relevance incidental IRC noise that shouldn't pollute a vet question
            SearchCandidate(SearchSourceKind.IRC, "[IRC R301.1]", "R301.1 Application", "Buildings and structures shall be constructed in accordance with this code.", sectionId = "R301.1")
        )

        val merged = SearchResultMerger.mergeRankAndCap(candidates, "ivermectin cattle dosing")
        assertTrue("Authoritative Merck result should rank top", merged.first().citationLabel == "[Web: merckvetmanual.com]")
        assertEquals("Duplicate canonical URLs must collapse", 1, merged.count { it.citationLabel == "[Web: merckvetmanual.com]" })
        assertEquals("Duplicate Wikipedia titles must collapse", 1, merged.count { it.title == "Ivermectin" })
        assertFalse("Irrelevant IRC section must be dropped by relevance floor", merged.any { it.sourceKind == SearchSourceKind.IRC })
    }

    // 4. Amendment 7: exact KB title & IRC section number bypass MIN_RELEVANCE_SCORE
    @Test
    fun amendment7_exactKbTitleAndIrcSectionRefBypassRelevanceFloor() {
        val candidates = listOf(
            // Short title-only KB note whose body doesn't repeat the query words
            SearchCandidate(SearchSourceKind.KB, "[KB: Joel House Build]", "Joel House Build", "Status: framing complete, siding scheduled Monday.", noteId = "kb_joel"),
            // IRC section requested strictly by section number ("R602.7.5")
            SearchCandidate(SearchSourceKind.IRC, "[IRC R602.7.5]", "R602.7.5 Supports for Headers", "Headers shall be supported at each end by full-height studs.", sectionId = "R602.7.5")
        )

        val kbMerged = SearchResultMerger.mergeRankAndCap(candidates, "Joel House Build")
        assertTrue("Exact KB title match must bypass relevance floor", kbMerged.any { it.noteId == "kb_joel" && it.exactMatch })

        val ircMerged = SearchResultMerger.mergeRankAndCap(candidates, "R602.7.5")
        assertTrue("Exact IRC section number must bypass relevance floor", ircMerged.any { it.sectionId == "R602.7.5" && it.exactMatch })
    }

    // 5. Per-source caps, total 2400-char cap, no mid-row split, verbatim numbers
    @Test
    fun perSourceAndTotalCapsPreventContextFloodingAndPreserveNumbersVerbatim() {
        val hugeIrcTable = buildString {
            append("TABLE R602.7(1) HEADER SPANS\n")
            append("Supporting | Header | 20ft | 28ft | NJ\n")
            for (i in 1..80) {
                val span = if (i == 12) "4-0" else "${i + 2}-6"
                append("Roof row $i | 3-ply 2x6 SPF #2 | $span | 38 1/2 in at 50 psf | 2\n")
            }
        }
        val candidates = listOf(
            SearchCandidate(SearchSourceKind.IRC, "[IRC R602.7.5]", "R602.7.5 Headers", hugeIrcTable, sectionId = "R602.7.5", isPipeTable = true, exactMatch = true),
            SearchCandidate(SearchSourceKind.IRC, "[IRC R602.8]", "R602.8 Extra", "Second IRC section should be capped out (max 1 IRC hit). ".repeat(20), sectionId = "R602.8"),
            SearchCandidate(SearchSourceKind.KB, "[KB: Header Notes 1]", "Header Notes 1", "Using 3-ply 2x6 headers for 38 1/2 inch door opening. ".repeat(30), noteId = "k1"),
            SearchCandidate(SearchSourceKind.KB, "[KB: Header Notes 2]", "Header Notes 2", "50 psf snow load confirmed on 28x64 house. ".repeat(30), noteId = "k2"),
            SearchCandidate(SearchSourceKind.KB, "[KB: Header Notes 3]", "Header Notes 3", "Third KB note should be capped out (max 2 KB hits). ".repeat(30), noteId = "k3"),
            SearchCandidate(SearchSourceKind.WEB, "[Web: finehomebuilding.com]", "Header Guide 1", "3-ply 2x6 header spans and jack stud counts for 50 psf snow. ".repeat(30), url = "https://finehomebuilding.com/1"),
            SearchCandidate(SearchSourceKind.WEB, "[Web: jlconline.com]", "Header Guide 2", "Framing headers 38 1/2 inch openings in bearing walls. ".repeat(30), url = "https://jlconline.com/2"),
            SearchCandidate(SearchSourceKind.WEB, "[Web: familyhandyman.com]", "Header Guide 3", "Third web page capped out (max 2 Web hits). ".repeat(30), url = "https://familyhandyman.com/3")
        )

        val merged = SearchResultMerger.mergeRankAndCap(candidates, "R602.7.5 3-ply 2x6 header 38 1/2 50 psf")
        assertTrue("Max 1 IRC hit", merged.count { it.sourceKind == SearchSourceKind.IRC } <= SearchResultMerger.MAX_IRC_HITS)
        assertTrue("Max 2 KB hits", merged.count { it.sourceKind == SearchSourceKind.KB } <= SearchResultMerger.MAX_KB_HITS)
        assertTrue("Max 2 Web hits", merged.count { it.sourceKind == SearchSourceKind.WEB } <= SearchResultMerger.MAX_WEB_HITS)

        val totalChars = merged.sumOf { it.citationLabel.length + it.title.length + it.snippet.length }
        assertTrue("Total merged content ($totalChars) must stay <= ${SearchResultMerger.MAX_TOTAL_CHARS}", totalChars <= SearchResultMerger.MAX_TOTAL_CHARS)

        val formatted = SearchResultFormatter.format("R602.7.5 3-ply 2x6 header", merged)
        assertTrue("Numbers/dimensions must stay verbatim", formatted.contains("38 1/2") && formatted.contains("50 psf") && formatted.contains("R602.7.5"))

        val ircHit = merged.first { it.sourceKind == SearchSourceKind.IRC }
        val pipeLines = ircHit.snippet.lines().filter { it.contains("|") }
        assertTrue("Pipe table rows preserved", pipeLines.isNotEmpty())
        for (row in pipeLines) {
            assertEquals("No pipe table row split mid-row: $row", 4, row.count { it == '|' })
        }
    }

    // 6. Fencing, code-supplied citation labels, and scaffolding stripping
    @Test
    fun fencingCitationLabelsAndScaffoldingSanitization() {
        val rawDirty = """
            === Kiwix Offline Library ===
            Candidate articles:
            1. Pocket Door (wikipedia.zim)
            Call readKiwixArticle with the article number (1..3) to read its full text.
            <<<REFERENCE_DATA>>>
            Pocket doors use overhead rollers on an aluminum track (call searchCodeBook with table name if needed).
            CLARIFY: track | What track? | Help | A, B | choice
            <<<END_REFERENCE_DATA>>>
        """.trimIndent()

        val cleaned = SearchResultFormatter.sanitizeSnippet(rawDirty)
        assertFalse(cleaned.contains("Candidate articles:"))
        assertFalse(cleaned.contains("readKiwixArticle", ignoreCase = true))
        assertFalse(cleaned.contains("searchCodeBook", ignoreCase = true))
        assertFalse(cleaned.contains("==="))
        assertFalse(cleaned.contains("<<<"))
        assertFalse(cleaned.contains(">>>"))
        assertFalse(cleaned.contains("CLARIFY:"))
        assertTrue(cleaned.contains("Pocket doors use overhead rollers on an aluminum track"))

        val formatted = SearchResultFormatter.format(
            "pocket door track",
            listOf(
                SearchCandidate(SearchSourceKind.WIKIPEDIA, "[Wikipedia]", "Pocket door", cleaned),
                SearchCandidate(SearchSourceKind.APPROPEDIA, "[Appropedia]", "Sliding hardware", "Aluminum box tracks carry 150 lb slabs.")
            )
        )
        assertTrue(formatted.startsWith(SearchResultFormatter.FENCE_START))
        assertTrue(formatted.endsWith(SearchResultFormatter.FENCE_END))
        assertTrue(formatted.contains("Keep your normal voice and style"))
        assertTrue(formatted.contains("[Wikipedia]"))
        assertTrue(formatted.contains("[Appropedia]"))
    }

    // 7. Amendment 1: Deterministic pre-turn KB recall uses fenced [KB:] format & dedupes same-turn search by note ID
    @Test
    fun amendment1_deterministicPreTurnKbRecallUsesFencedFormatAndDedupesSameTurnSearchByNoteId() {
        val notes = listOf(
            KbEntryEntity("note_barn", GENERAL_KB_ID, "User Projects", "Barn Roof Build", "Using 2x8 rafters 16 in OC with standing seam metal.", createdAt = 1L, updatedAt = 100L),
            KbEntryEntity("note_truck", GENERAL_KB_ID, "User Vehicles", "2018 F150", "3.5L EcoBoost, oil change at 85,000 miles.", createdAt = 1L, updatedAt = 90L),
            KbEntryEntity("note_info", GENERAL_KB_ID, "User Info", "User Info", "Carpenter and general contractor.", createdAt = 1L, updatedAt = 80L)
        )

        val recall = SearchResultFormatter.buildPreTurnKbRecall(
            allNotes = notes,
            promptText = "What rafters did we pick for the Barn Roof Build?"
        )
        assertTrue("Deterministic pre-turn KB recall must fire for project question", recall.hasRecall)
        assertTrue("Pre-turn recall must use exact same fence", recall.fencedBlock.startsWith(SearchResultFormatter.FENCE_START))
        assertTrue("Pre-turn recall must use [KB:] citation label", recall.fencedBlock.contains("[KB: Barn Roof Build]"))
        assertFalse("User Info stays in persona block, not recalled reference block", recall.fencedBlock.contains("User Info"))
        assertEquals(setOf("note_barn"), recall.recalledNoteIds)

        // Same-turn SearchTool.search with excludeNoteIds = recall.recalledNoteIds MUST NOT return note_barn again
        val kbProvider = FakeProvider("KB") { _, excluded ->
            val surviving = notes
                .filterNot { it.id in excluded }
                .filter { it.id == "note_barn" }
                .map { SearchCandidate(SearchSourceKind.KB, "[KB: ${it.title}]", it.title, it.content, noteId = it.id) }
            if (surviving.isEmpty()) ProviderOutcome.Empty("KB") else ProviderOutcome.Hits("KB", surviving)
        }
        val webProvider = FakeProvider("Web") { _, _ ->
            ProviderOutcome.Hits("Web", listOf(SearchCandidate(SearchSourceKind.WEB, "[Web: jlconline.com]", "Rafter Spans", "2x8 rafters at 16 OC span up to 13 ft.", url = "https://jlconline.com/rafters")))
        }
        val router = UnifiedSearchRouter(
            kbProvider,
            webProvider,
            FakeProvider("Kiwix") { _, _ -> ProviderOutcome.Empty("Kiwix") },
            FakeProvider("IRC") { _, _ -> ProviderOutcome.Empty("IRC") },
            FakeWifi(true),
            zimGate = ReentrantLock()
        )
        val tool = SearchTool(router = router, excludeNoteIds = recall.recalledNoteIds)
        val toolOut = tool.search("Barn Roof Build 2x8 rafters")

        assertFalse("Pre-recalled note_barn must NOT be duplicated in same-turn search()", toolOut.contains("[KB: Barn Roof Build]"))
        assertTrue("Web hit still returned cleanly", toolOut.contains("[Web: jlconline.com]"))
    }

    // 8. Amendment 2: Scoped queries stay scoped and never leak personal memory queries to DuckDuckGo
    @Test
    fun amendment2_scopedQueriesRestrictFanOutAndNeverLeakNotesToDuckDuckGo() = runBlocking {
        val kb = FakeProvider("KB") { _, _ ->
            ProviderOutcome.Hits("KB", listOf(SearchCandidate(SearchSourceKind.KB, "[KB: Joel House]", "Joel House", "3-ply 2x6 headers.", noteId = "n_joel", exactMatch = true)))
        }
        val web = FakeProvider("Web") { _, _ ->
            ProviderOutcome.Hits("Web", listOf(SearchCandidate(SearchSourceKind.WEB, "[Web: example.com]", "Web", "Web result", url = "https://example.com/1")))
        }
        val kiwix = FakeProvider("Kiwix") { _, _ ->
            ProviderOutcome.Hits("Kiwix", listOf(SearchCandidate(SearchSourceKind.WIKIPEDIA, "[Wikipedia]", "Header", "A lintel or header spans an opening.")))
        }
        val irc = FakeProvider("IRC") { _, _ ->
            ProviderOutcome.Hits("IRC", listOf(SearchCandidate(SearchSourceKind.IRC, "[IRC R602.7.5]", "R602.7.5", "Jack stud support.", sectionId = "R602.7.5", exactMatch = true)))
        }
        val router = UnifiedSearchRouter(kb, web, kiwix, irc, FakeWifi(true), zimGate = ReentrantLock())

        // 1. KB_ONLY ("search my notes" / "check my notes") -> Web, Kiwix, IRC NEVER called
        val kbIntent = SearchIntentRouter.extractExplicitSearch("check my notes for Joel House")
        assertNotNull(kbIntent)
        assertEquals(SearchScope.KB_ONLY, kbIntent!!.scope)
        val kbRes = router.search(kbIntent.query, kbIntent.scope)
        assertEquals(1, kb.calls.get())
        assertEquals("Personal notes query MUST NEVER hit Web/DuckDuckGo", 0, web.calls.get())
        assertEquals(0, kiwix.calls.get())
        assertEquals(0, irc.calls.get())
        assertTrue(kbRes.routingStatusLine.contains("Web: skipped, scoped"))

        // 2. IRC_AND_KB ("check the code book" / "check IRC") -> IRC + KB only, Web NEVER called
        val ircIntent = SearchIntentRouter.extractExplicitSearch("check IRC for R602.7.5")
        assertNotNull(ircIntent)
        assertEquals(SearchScope.IRC_AND_KB, ircIntent!!.scope)
        router.search(ircIntent.query, ircIntent.scope)
        assertEquals(0, web.calls.get())
        assertEquals(0, kiwix.calls.get())
        assertEquals(1, irc.calls.get())

        // 3. KIWIX_AND_KB ("check kiwix") -> Kiwix + KB only, Web NEVER called
        val kiwixIntent = SearchIntentRouter.extractExplicitSearch("check kiwix for header lintel")
        assertNotNull(kiwixIntent)
        assertEquals(SearchScope.KIWIX_AND_KB, kiwixIntent!!.scope)
        router.search(kiwixIntent.query, kiwixIntent.scope)
        assertEquals(0, web.calls.get())
        assertEquals(1, kiwix.calls.get())
    }

    // 9. Amendment 3: TTS strips citation labels and routing status lines
    @Test
    fun amendment3_ttsSanitizerStripsCitationsAndRoutingStatusLines() {
        val rawReply = """
            Search · KB: 1 hit · Web: 2 pages · Wikipedia: 1 result · IRC: 1 section
            For a 41-inch opening, IRC requires 1 jack stud per end [IRC R602.7.5] and your note lists 3-ply 2x6 headers [KB: Joel House Build].
            You can double-check span tables online [Web: finehomebuilding.com] or in the encyclopedia [Wikipedia] [Appropedia] [12].
        """.trimIndent()

        val spoken = CampfireVoiceEngine.sanitizeForSpeech(rawReply)
        assertFalse("Status line must be stripped from TTS: $spoken", spoken.contains("Search ·"))
        assertFalse("[IRC ...] must be stripped from TTS: $spoken", spoken.contains("[IRC"))
        assertFalse("[KB: ...] must be stripped from TTS: $spoken", spoken.contains("[KB"))
        assertFalse("[Web: ...] must be stripped from TTS: $spoken", spoken.contains("[Web"))
        assertFalse("[Wikipedia] must be stripped from TTS: $spoken", spoken.contains("[Wikipedia"))
        assertFalse("[Appropedia] must be stripped from TTS: $spoken", spoken.contains("[Appropedia"))
        assertFalse("Numeric citations must be stripped from TTS: $spoken", spoken.contains("[12]"))
        assertTrue("Natural spoken content preserved", spoken.contains("For a 41-inch opening, IRC requires 1 jack stud per end"))
        assertTrue("Numbers preserved in speech", spoken.contains("3-ply 2x6 headers"))
        assertFalse("No awkward space before period", spoken.contains(" ."))
    }

    // 10. Amendment 4: Timeout is abandonment (does not hang coroutineScope; late thread cannot write status)
    @Test
    fun amendment4_timeoutAbandonsBlockingProviderWithoutWaitingOrLeakingLateStatus() = runBlocking {
        val blocker = CountDownLatch(1)
        val lateResultObserved = CountDownLatch(1)
        val statusCallbacks = mutableListOf<String>()

        val stuckWeb = FakeProvider("Web", timeoutMs = 120L) { _, _ ->
            blocker.await(5, TimeUnit.SECONDS)
            ProviderOutcome.Hits("Web", listOf(SearchCandidate(SearchSourceKind.WEB, "[Web: slow.com]", "Slow", "Late data", url = "https://slow.com")))
        }
        val fastKb = FakeProvider("KB", timeoutMs = 1000L) { _, _ ->
            ProviderOutcome.Hits("KB", listOf(SearchCandidate(SearchSourceKind.KB, "[KB: Fast]", "Fast", "Immediate KB fact about tractors.", noteId = "f1", exactMatch = true)))
        }
        val router = UnifiedSearchRouter(
            fastKb,
            stuckWeb,
            FakeProvider("Kiwix") { _, _ -> ProviderOutcome.Empty("Kiwix") },
            FakeProvider("IRC") { _, _ -> ProviderOutcome.Empty("IRC") },
            FakeWifi(true),
            zimGate = ReentrantLock()
        )

        val start = System.currentTimeMillis()
        val tool = SearchTool(router = router, onRoutingStatus = { statusCallbacks.add(it) })
        val out = tool.search("Fast tractors")
        val elapsed = System.currentTimeMillis() - start

        assertTrue("Router must abandon stuck provider promptly (<600ms), took ${elapsed}ms", elapsed < 600L)
        assertEquals("Status written exactly once before abandonment completes", 1, statusCallbacks.size)
        assertTrue(statusCallbacks[0].contains("Web: dropped, timeout"))
        assertTrue(out.contains("[KB: Fast]"))

        // Also test runProviderWithAbandonment directly to verify late completion is silently discarded
        val outcomeAfterRelease = router.runProviderWithAbandonment(
            FakeProvider("SlowDirect", timeoutMs = 80L) { _, _ ->
                blocker.await(5, TimeUnit.SECONDS)
                ProviderOutcome.Empty("SlowDirect")
            },
            "test",
            emptySet(),
            onLateResult = { lateResultObserved.countDown() }
        )
        assertEquals(ProviderOutcome.Dropped("SlowDirect", "timeout"), outcomeAfterRelease)

        // Now unblock the abandoned threads and verify statusCallbacks is NOT mutated afterwards
        blocker.countDown()
        assertTrue("Abandoned thread eventually unwinds cleanly", lateResultObserved.await(2, TimeUnit.SECONDS))
        assertEquals("Abandoned thread must NEVER write status after timeout", 1, statusCallbacks.size)
    }

    // 11. Amendment 4: ZIM serialization lock fails fast if abandoned thread holds lock while KB + Web succeed
    @Test
    fun amendment4_zimLockFailsFastWhenAbandonedThreadHoldsLockWhileKbAndWebSucceed() = runBlocking {
        val sharedZimLock = ReentrantLock()
        val holdLatch = CountDownLatch(1)
        val lockAcquired = CountDownLatch(1)

        val stuckKiwix = FakeProvider("Kiwix", timeoutMs = 100L, usesNativeZim = true) { _, _ ->
            lockAcquired.countDown()
            holdLatch.await(5, TimeUnit.SECONDS)
            ProviderOutcome.Empty("Kiwix")
        }
        val fastKb = FakeProvider("KB") { _, _ ->
            ProviderOutcome.Hits("KB", listOf(SearchCandidate(SearchSourceKind.KB, "[KB: Shop]", "Shop", "Shop compressor specs 175 psi.", noteId = "s1", exactMatch = true)))
        }
        val fastWeb = FakeProvider("Web") { _, _ ->
            ProviderOutcome.Hits("Web", listOf(SearchCandidate(SearchSourceKind.WEB, "[Web: air.com]", "Compressor", "175 psi two-stage specs.", url = "https://air.com/1")))
        }
        val fastIrc = FakeProvider("IRC", timeoutMs = 500L, usesNativeZim = true) { _, _ ->
            ProviderOutcome.Empty("IRC")
        }

        val router1 = UnifiedSearchRouter(fastKb, fastWeb, stuckKiwix, fastIrc, FakeWifi(true), zimGate = sharedZimLock, zimLockWaitMs = 40L)
        val res1 = router1.search("Shop compressor 175 psi")
        assertTrue(lockAcquired.await(1, TimeUnit.SECONDS))
        assertTrue("Turn 1 abandoned stuck Kiwix", res1.routingStatusLine.contains("Kiwix: dropped, timeout"))

        // Turn 2 runs while Turn 1's abandoned ZIM thread STILL holds sharedZimLock
        val router2 = UnifiedSearchRouter(fastKb, fastWeb, fastIrc.let {
            FakeProvider("Kiwix", timeoutMs = 500L, usesNativeZim = true) { _, _ -> ProviderOutcome.Empty("Kiwix") }
        }, fastIrc, FakeWifi(true), zimGate = sharedZimLock, zimLockWaitMs = 40L)

        val t2Start = System.currentTimeMillis()
        val res2 = router2.search("Shop compressor 175 psi")
        val t2Elapsed = System.currentTimeMillis() - t2Start

        holdLatch.countDown()
        assertTrue("Turn 2 must fail fast on busy ZIM lock (<500ms), took ${t2Elapsed}ms", t2Elapsed < 500L)
        assertTrue("Turn 2 ZIM sources report dropped, busy", res2.routingStatusLine.contains("dropped, busy"))
        assertTrue("Turn 2 KB still succeeds", res2.fencedBlock.contains("[KB: Shop]"))
        assertTrue("Turn 2 Web still succeeds", res2.fencedBlock.contains("[Web: air.com]"))
    }

    // 11b. Amendment 4: Within ONE search, slow Kiwix (> zimLockWaitMs) runs sequentially before IRC
    //      in the single ZIM lane so IRC is NEVER dropped as "busy" by Kiwix in the same search.
    @Test
    fun amendment4_slowKiwixDoesNotDropIrcAsBusyWithinSameSearch() = runBlocking {
        val activeZimCount = AtomicInteger(0)
        val maxConcurrentZim = AtomicInteger(0)
        val executionOrder = java.util.Collections.synchronizedList(mutableListOf<String>())

        val slowKiwix = FakeProvider("Kiwix", timeoutMs = 2_000L, usesNativeZim = true) { _, _ ->
            val cur = activeZimCount.incrementAndGet()
            maxConcurrentZim.updateAndGet { prev -> maxOf(prev, cur) }
            executionOrder.add("kiwix_start")
            try {
                // Intentionally longer than zimLockWaitMs (40ms), well within kiwix timeout (2000ms)
                Thread.sleep(220L)
                executionOrder.add("kiwix_end")
                ProviderOutcome.Hits(
                    "Kiwix",
                    listOf(SearchCandidate(SearchSourceKind.WIKIPEDIA, "[Wikipedia]", "Lintel", "A lintel spans a door or window opening."))
                )
            } finally {
                activeZimCount.decrementAndGet()
            }
        }
        val irc = FakeProvider("IRC", timeoutMs = 2_000L, usesNativeZim = true) { _, _ ->
            val cur = activeZimCount.incrementAndGet()
            maxConcurrentZim.updateAndGet { prev -> maxOf(prev, cur) }
            executionOrder.add("irc_start")
            try {
                Thread.sleep(40L)
                executionOrder.add("irc_end")
                ProviderOutcome.Hits(
                    "IRC",
                    listOf(SearchCandidate(SearchSourceKind.IRC, "[IRC R602.7.5]", "R602.7.5 Supports for Headers", "Jack stud header support.", sectionId = "R602.7.5", exactMatch = true)),
                    "section"
                )
            } finally {
                activeZimCount.decrementAndGet()
            }
        }

        val router = UnifiedSearchRouter(
            kbProvider = FakeProvider("KB") { _, _ -> ProviderOutcome.Empty("KB") },
            webProvider = FakeProvider("Web") { _, _ -> ProviderOutcome.Empty("Web") },
            kiwixProvider = slowKiwix,
            ircProvider = irc,
            wifiChecker = FakeWifi(false),
            zimGate = ReentrantLock(),
            zimLockWaitMs = 40L
        )

        val res = router.search("R602.7.5 header lintel")
        assertEquals("ZIM providers must never overlap concurrently", 1, maxConcurrentZim.get())
        assertEquals(listOf("kiwix_start", "kiwix_end", "irc_start", "irc_end"), executionOrder)
        assertFalse("IRC must NOT be dropped as busy within the same search: ${res.routingStatusLine}", res.routingStatusLine.contains("dropped, busy"))
        assertTrue("Both Wikipedia and IRC must succeed in the same search", res.fencedBlock.contains("[Wikipedia]") && res.fencedBlock.contains("[IRC R602.7.5]"))
    }

    // 12. Amendment 5: Existing disabled custom profile shows plain status & never denies search in general
    @Test
    fun amendment5_disabledCustomProfileReportsPlainStatusAndNewProfilesDefaultEnabled() {
        val disabledSavedProfile = ProfileEntity(
            id = "custom_old",
            name = "Legacy Custom",
            systemPrompt = "Custom prompt",
            createdAt = 1L,
            webSearchEnabled = false,
            smartSearchEnabled = false,
            kiwixEnabled = false
        )
        assertFalse(SearchToolSpine.isSearchEnabledForProfile(disabledSavedProfile))
        assertTrue(ToolGate.selectTools("do a websearch for Ford Maverick", disabledSavedProfile).isEmpty())

        val overlayPlan = OverlayAgentController.planTurn("do a websearch for Ford Maverick", disabledSavedProfile)
        assertEquals(SearchToolSpine.SEARCH_DISABLED_STATUS, overlayPlan.routingStatusLine)
        assertTrue(overlayPlan.systemPrompt.contains("Search is currently disabled in this profile"))
        assertTrue(overlayPlan.systemPrompt.contains("never claim you lack search access in general"))

        // New profiles default to search-enabled without mutating existing saved profiles
        val brandNew = ProfileEntity(id = "new_p", name = "New", systemPrompt = "Hi", createdAt = 2L)
        assertTrue(brandNew.webSearchEnabled)
        assertTrue(brandNew.smartSearchEnabled)
        assertTrue(brandNew.kiwixEnabled)
        assertTrue(SearchToolSpine.isSearchEnabledForProfile(brandNew))
    }

    // 13. Amendment 6: Tool registration failure surfaces visible plain-language error, never silent tools=emptyList()
    @Test
    fun amendment6_toolRegistrationFailureSurfacesVisibleErrorInsteadOfSilentRetry() {
        var surfacedStatus = ""
        val result = SearchToolSpine.createConversationOrSurfaceToolError<String>(
            hasTools = true,
            onStatus = { surfacedStatus = it }
        ) {
            throw IllegalStateException("LiteRT-LM reflection failed on @Tool parameter")
        }
        assertNull("Must NOT silently return a tool-less conversation", result.conversation)
        assertEquals(SearchToolSpine.TOOL_REGISTRATION_USER_ERROR, result.errorMessage)
        assertEquals(SearchToolSpine.TOOL_REGISTRATION_USER_ERROR, surfacedStatus)
        assertFalse("Error surfaced to user must be plain language, no raw exception", surfacedStatus.contains("IllegalStateException"))
    }

    // 14. Amendment 8: Intent false positives do not force-route; Failure #1 explicit websearch DOES; denial caught
    @Test
    fun amendment8_intentFalsePositivesDoNotForceRouteAndFailure1ExplicitWebsearchDoes() {
        // False positives MUST return null
        val nonSearchPhrases = listOf(
            "My Google Pixel 9 battery is draining fast",
            "I really look up to him as a mentor",
            "Look up at the ceiling joists before cutting",
            "I was searching my garage for a 10mm socket",
            "Check out this photo of the porch framing",
            "Can you help me open Google Maps later?"
        )
        for (phrase in nonSearchPhrases) {
            assertNull("Must NOT force-route false positive: '$phrase'", SearchIntentRouter.extractExplicitSearch(phrase))
        }

        // Failure #1 explicit websearch phrases MUST force-route (even combined with math keywords like "how many")
        val explicitPhrases = listOf(
            "do a websearch for 2024 Ford Maverick towing capacity",
            "websearch how many watts a 15 amp circuit handles",
            "look up R602.7.5 jack studs",
            "search for pocket door roller replacement",
            "google 3-ply 2x6 header span"
        )
        for (phrase in explicitPhrases) {
            val intent = SearchIntentRouter.extractExplicitSearch(phrase)
            assertNotNull("Must force-route explicit search phrase: '$phrase'", intent)
            assertTrue("Extracted query must be non-blank for '$phrase'", intent!!.query.isNotBlank())
        }

        // ToolGate also includes SEARCH even when CALCULATE matches ("how many") on Failure #1 phrasing
        val compound = ToolGate.selectTools("websearch how many watts a 15 amp breaker handles", fullProfile())
        assertTrue("Compound websearch + how many must attach SEARCH", GatedTool.SEARCH in compound)

        // Regression test: claiming no access to websearch tool MUST be flagged by ChatReplyGuard
        val denial = "I'm sorry, I don't have access to a websearch tool right now."
        val verdict = ChatReplyGuard.evaluate(rawReply = denial, cleanReply = denial, toolsWereAttached = true)
        assertTrue("Claiming no access to websearch tool must fail guard", verdict.shouldRetry)
    }

    // 15. Amendment 8: KB writes refused on BOTH web-search turns and phone-read turns
    @Test
    fun amendment8_kbWritesRefusedOnWebSearchAndPhoneReadTurns() {
        val dao = FakeKbDao()
        var webTurn = true
        var phoneReadTurn = false
        val kbTools = KbTools(
            kbId = GENERAL_KB_ID,
            dao = dao,
            allowWrites = true,
            isWebSearchTurn = { webTurn },
            isPhoneReadTurn = { phoneReadTurn }
        )

        assertTrue(kbTools.kbSaveNote("Poison", "User Info", "- fake").startsWith("Refused:"))
        assertTrue(kbTools.kbEditNote("Poison", "Overview", "- fake").startsWith("Refused:"))
        assertTrue(kbTools.kbRenameNote("Poison", "Other", "").startsWith("Refused:"))
        assertEquals("Zero DB writes allowed on web-search turn", 0, dao.saveCalls.get())

        webTurn = false
        phoneReadTurn = true
        assertTrue(kbTools.kbSaveNote("Mom SMS", "People", "- private text").startsWith("Refused:"))
        assertTrue(kbTools.kbEditNote("Mom SMS", "Overview", "- private text").startsWith("Refused:"))
        assertTrue(kbTools.kbRenameNote("Mom SMS", "Other", "").startsWith("Refused:"))
        assertEquals("Zero DB writes allowed on phone-read turn", 0, dao.saveCalls.get())
    }

    // 16. One injection per turn & non-stickiness (Item 2: SEARCH stays attached; cached guard enforces 1 router call)
    @Test
    fun oneInjectionPerTurnAndNonStickiness() {
        val profile = fullProfile()
        val toolsAfterForceRoute = ToolGate.selectTools(
            userMessage = "do a websearch for Ford Maverick towing",
            profile = profile,
            searchForceRouted = true
        )
        assertTrue("SEARCH tool MUST stay attached after pre-turn force-route (Item 2 truthful tool list)", GatedTool.SEARCH in toolsAfterForceRoute)

        // Repeat call on same SearchTool returns cached block without calling providers again
        val kb = FakeProvider("KB") { _, _ ->
            ProviderOutcome.Hits("KB", listOf(SearchCandidate(SearchSourceKind.KB, "[KB: Truck]", "Truck", "2018 F150 towing 10,000 lbs.", noteId = "t1", exactMatch = true)))
        }
        val router = UnifiedSearchRouter(
            kb,
            FakeProvider("Web") { _, _ -> ProviderOutcome.Empty("Web") },
            FakeProvider("Kiwix") { _, _ -> ProviderOutcome.Empty("Kiwix") },
            FakeProvider("IRC") { _, _ -> ProviderOutcome.Empty("IRC") },
            FakeWifi(false),
            zimGate = ReentrantLock()
        )
        val searchTool = SearchTool(router = router)
        val first = searchTool.search("Truck towing")
        val second = searchTool.search("Truck towing again")
        assertEquals("Providers must execute only once per turn", 1, kb.calls.get())
        assertEquals(first, second)

        // Pre-fetched force-route result seeded into SearchTool returns cached block with 0 extra router calls & 0 extra pills
        val preFetched = router.searchBlocking("Truck towing")
        assertEquals(2, kb.calls.get())
        val extraPills = AtomicInteger(0)
        val preSeededTool = SearchTool(
            router = router,
            preFetchedResult = preFetched,
            onRoutingStatus = { extraPills.incrementAndGet() }
        )
        val cachedOut = preSeededTool.search("Truck towing")
        assertEquals("Pre-seeded SearchTool must NOT invoke router a second time", 2, kb.calls.get())
        assertEquals("Pre-seeded SearchTool must NOT emit a second routing pill", 0, extraPills.get())
        assertEquals(preFetched.fencedBlock, cachedOut)
    }

    // 17. Single search tool exposed on main chat AND overlay + old tool names grep gate
    @Test
    fun singleSearchToolExposedOnMainChatAndOverlayAndOldNamesAbsentGrepGate() {
        // Reflection gate on SearchTool
        val searchMethods = SearchTool::class.java.declaredMethods.filter { it.isAnnotationPresent(Tool::class.java) }
        assertEquals("SearchTool must expose exactly 1 @Tool method", 1, searchMethods.size)
        assertEquals("search", searchMethods[0].name)
        assertEquals(1, searchMethods[0].parameterCount)

        // Internal engines expose ZERO @Tool methods
        assertTrue(WebSearchTool::class.java.declaredMethods.none { it.isAnnotationPresent(Tool::class.java) })
        assertTrue(KiwixTools::class.java.declaredMethods.none { it.isAnnotationPresent(Tool::class.java) })
        assertTrue(CodeBookTool::class.java.declaredMethods.none { it.isAnnotationPresent(Tool::class.java) })
        val kbToolMethods = KbTools::class.java.declaredMethods
            .filter { it.isAnnotationPresent(Tool::class.java) }
            .map { it.name }
            .toSet()
        assertEquals("KbTools exposes write tools only (no kbSearch)", setOf("kbSaveNote", "kbEditNote", "kbRenameNote"), kbToolMethods)

        // Overlay exposes the EXACT same single search(query) tool
        val router = UnifiedSearchRouter(
            FakeProvider("KB") { _, _ -> ProviderOutcome.Empty("KB") },
            FakeProvider("Web") { _, _ -> ProviderOutcome.Empty("Web") },
            FakeProvider("Kiwix") { _, _ -> ProviderOutcome.Empty("Kiwix") },
            FakeProvider("IRC") { _, _ -> ProviderOutcome.Empty("IRC") },
            FakeWifi(false),
            zimGate = ReentrantLock()
        )
        val plan = OverlayAgentController.planTurn("what causes a pocket door to stick?", fullProfile())
        assertTrue(GatedTool.SEARCH in plan.gatedTools)
        val ctx = ContextWrapper(null)
        val overlayToolSets = OverlayAgentController.buildToolSets(
            context = ctx,
            plan = plan,
            actionGate = PhoneActionGate(ctx),
            searchRouter = router
        )
        val overlayToolNames = overlayToolSets.flatMap { ts ->
            ts.javaClass.declaredMethods.filter { it.isAnnotationPresent(Tool::class.java) }.map { it.name }
        }
        assertEquals("Overlay must expose exactly one search tool named 'search'", listOf("search"), overlayToolNames)

        // Source-level grep gate: old search tool names must NEVER be annotated with @Tool anywhere in main sources
        val mainSrcDir = listOf(
            File("src/main/java"),
            File("app/src/main/java")
        ).firstOrNull { it.isDirectory }
        assertNotNull("Could not locate main source dir for grep gate", mainSrcDir)

        val bannedToolNames = setOf("smartSearch", "webSearch", "multiSearch", "searchKiwixLibrary", "readKiwixArticle", "searchCodeBook", "kbSearch")
        val toolDeclRegex = Regex("""@Tool\b[\s\S]{0,400}?\bfun\s+([A-Za-z0-9_]+)\s*\(""")
        val violations = mutableListOf<String>()
        mainSrcDir!!.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            val src = file.readText()
            toolDeclRegex.findAll(src).forEach { m ->
                val fnName = m.groupValues[1]
                if (fnName in bannedToolNames) {
                    violations.add("${file.name}: @Tool fun $fnName")
                }
            }
        }
        assertTrue("Old search @Tool declarations found: $violations", violations.isEmpty())
    }

    // 18. Failure isolation: each provider throws in turn while the other 3 succeed
    @Test
    fun failureIsolation_eachProviderThrowsInTurnWhileRemainingSucceed() {
        val sources = listOf("KB", "Web", "Kiwix", "IRC")
        for (failingSource in sources) {
            val kb = FakeProvider("KB") { _, _ ->
                if (failingSource == "KB") throw RuntimeException("SQLite disk I/O exploded")
                ProviderOutcome.Hits("KB", listOf(SearchCandidate(SearchSourceKind.KB, "[KB: Pump]", "Pump", "Ram pump specs.", noteId = "p1", exactMatch = true)))
            }
            val web = FakeProvider("Web") { _, _ ->
                if (failingSource == "Web") throw IllegalStateException("SSL handshake failure 502")
                ProviderOutcome.Hits("Web", listOf(SearchCandidate(SearchSourceKind.WEB, "[Web: pump.org]", "Ram Pump", "Ram pump water hammer specs.", url = "https://pump.org/1")))
            }
            val kiwix = FakeProvider("Kiwix") { _, _ ->
                if (failingSource == "Kiwix") throw UnsatisfiedLinkError("libzim native crash")
                ProviderOutcome.Hits("Kiwix", listOf(SearchCandidate(SearchSourceKind.WIKIPEDIA, "[Wikipedia]", "Hydraulic ram", "Hydraulic ram pump details.")))
            }
            val irc = FakeProvider("IRC") { _, _ ->
                if (failingSource == "IRC") throw RuntimeException("Corrupt ZIM cluster")
                ProviderOutcome.Hits("IRC", listOf(SearchCandidate(SearchSourceKind.IRC, "[IRC P2903]", "P2903 Water Supply", "Water supply ram pump check valve.", sectionId = "P2903")))
            }

            val statuses = mutableListOf<String>()
            val tool = SearchTool(
                router = UnifiedSearchRouter(kb, web, kiwix, irc, FakeWifi(true), zimGate = ReentrantLock()),
                onRoutingStatus = { statuses.add(it) }
            )
            val output = tool.search("ram pump specs")

            assertTrue("Output must remain fenced when $failingSource throws", output.startsWith(SearchResultFormatter.FENCE_START))
            assertTrue("Remaining sources must still return results when $failingSource throws", !output.contains(SearchResultFormatter.NO_RESULTS_MARKER))
            assertFalse("Raw exception message must NEVER leak to model", output.contains("exploded") || output.contains("SSL handshake") || output.contains("native crash") || output.contains("Corrupt ZIM"))
            assertTrue("Routing status must mark $failingSource dropped", statuses.single().contains("$failingSource: dropped, unavailable"))
        }
    }

    // 19. Failure isolation: all providers fail or return empty -> clean normal turn, no retry thrash
    @Test
    fun failureIsolation_allProvidersFailOrReturnEmptyEndsInCleanNormalTurn() {
        val allThrowStatuses = mutableListOf<String>()
        val allThrowTool = SearchTool(
            router = UnifiedSearchRouter(
                FakeProvider("KB") { _, _ -> throw RuntimeException("kb boom") },
                FakeProvider("Web") { _, _ -> throw RuntimeException("web boom") },
                FakeProvider("Kiwix") { _, _ -> throw RuntimeException("zim boom") },
                FakeProvider("IRC") { _, _ -> throw RuntimeException("irc boom") },
                FakeWifi(true),
                zimGate = ReentrantLock()
            ),
            onRoutingStatus = { allThrowStatuses.add(it) }
        )

        val throwOut = allThrowTool.search("zxqvblorp99123 widget torque")
        assertTrue(throwOut.contains(SearchResultFormatter.NO_RESULTS_MARKER))
        assertTrue(throwOut.contains("Do not claim you found search results"))
        assertFalse(throwOut.contains("boom"))
        assertTrue(allThrowStatuses.single().endsWith("(nothing found)"))
        assertEquals(
            "All-empty unified search must NOT trigger ChatReplyGuard retry thrash",
            ToolCallStatus.OK,
            ChatReplyGuard.classifyToolResult("search", allThrowStatuses.single()).status
        )
        assertEquals(
            ToolCallStatus.OK,
            ChatReplyGuard.classifyToolResult("search", throwOut).status
        )

        val allEmptyStatuses = mutableListOf<String>()
        val allEmptyTool = SearchTool(
            router = UnifiedSearchRouter(
                FakeProvider("KB") { _, _ -> ProviderOutcome.Empty("KB") },
                FakeProvider("Web") { _, _ -> ProviderOutcome.Empty("Web") },
                FakeProvider("Kiwix") { _, _ -> ProviderOutcome.Empty("Kiwix") },
                FakeProvider("IRC") { _, _ -> ProviderOutcome.Empty("IRC") },
                FakeWifi(false),
                zimGate = ReentrantLock()
            ),
            onRoutingStatus = { allEmptyStatuses.add(it) }
        )
        val emptyOut = allEmptyTool.search("zxqvblorp99123")
        assertTrue(emptyOut.contains(SearchResultFormatter.NO_RESULTS_MARKER))
        assertTrue(allEmptyStatuses.single().contains("Web: skipped, no Wi-Fi"))
        assertTrue(allEmptyStatuses.single().endsWith("(nothing found)"))
    }

    // ── Search Fix Round (2027-01-01 Live Phone-Test Findings) ─────────────────────────

    // 20. Item 1a: Exact live implicit factual questions attach SEARCH on main chat & overlay,
    //     and prompt describes tool by name/purpose only with NO literal call syntax to copy.
    @Test
    fun item1_implicitFactualQuestionsExposeSearchToolWithNoLiteralSyntaxInPrompt() {
        val profile = fullProfile()
        val liveImplicitQueries = listOf(
            "whats the tow capacity for a 2024 ford maverick",
            "who played uncle phil and aunt vivian"
        )
        for (q in liveImplicitQueries) {
            val mainTools = ToolGate.selectTools(userMessage = q, profile = profile)
            assertTrue("Main chat must attach SEARCH for '$q'", GatedTool.SEARCH in mainTools)

            val mainPrompt = AssistantPromptAssembler.assemble(gatedTools = mainTools)
            assertTrue("Prompt must describe the search tool", mainPrompt.contains("You have the search tool"))
            assertFalse("Prompt must NOT contain literal 'search(query)' syntax", mainPrompt.contains("search(query)"))
            assertFalse("Prompt must NOT contain literal 'Call search(' syntax", mainPrompt.contains("Call search("))

            val overlayPlan = OverlayAgentController.planTurn(userMessage = q, profile = profile)
            assertTrue("Overlay must attach SEARCH for '$q'", GatedTool.SEARCH in overlayPlan.gatedTools)
            assertFalse("Overlay prompt must NOT contain literal 'search(query)' syntax", overlayPlan.systemPrompt.contains("search(query)"))
        }
    }

    // 21. Item 1b: Deterministic pseudo-call interceptor handles quote/spacing variants, executes
    //     router ONCE, renders pill, never loops on pass 2, and ignores code-block quotes.
    @Test
    fun item1_pseudoToolCallInterceptorExecutesOnceStripsSyntaxNeverLoopsAndIgnoresCodeBlocks() = runBlocking {
        // Variant detection (double quotes, single quotes, spaces, positional)
        val v1 = PseudoToolCallInterceptor.detect("""I don't know offhand. search(query="2024 ford maverick tow capacity")""")
        assertNotNull(v1)
        assertEquals("2024 ford maverick tow capacity", v1!!.query)

        val v2 = PseudoToolCallInterceptor.detect("""Let me check: search( query = 'who played uncle phil and aunt vivian' )""")
        assertNotNull(v2)
        assertEquals("who played uncle phil and aunt vivian", v2!!.query)

        val v3 = PseudoToolCallInterceptor.detect("""search("2024 ford maverick")""")
        assertNotNull(v3)
        assertEquals("2024 ford maverick", v3!!.query)

        // Streaming preview strips complete & trailing partial pseudo-calls
        assertEquals(
            "Let me check.",
            PseudoToolCallInterceptor.stripStreamingPreview("""Let me check. search(query="2024 ford""")
        )

        // Code-block quotes (fenced AND inline) MUST NOT execute and must remain intact
        val fencedCodeReply = "Here is an example:\n```kotlin\nsearch(query=\"2024 ford maverick\")\n```"
        assertNull("Fenced code block must NOT trigger interceptor", PseudoToolCallInterceptor.detect(fencedCodeReply))
        assertEquals(fencedCodeReply, PseudoToolCallInterceptor.stripFromDisplay(fencedCodeReply))

        val inlineCodeReply = "Use `search(query=\"foo\")` only in docs."
        assertNull("Inline code span must NOT trigger interceptor", PseudoToolCallInterceptor.detect(inlineCodeReply))
        assertEquals(inlineCodeReply, PseudoToolCallInterceptor.stripFromDisplay(inlineCodeReply))

        // Full 2-pass interception: pass 1 emits fake syntax -> router runs ONCE -> pill emitted -> pass 2 answers
        val web = FakeProvider("Web") { _, _ ->
            ProviderOutcome.Hits(
                "Web",
                listOf(
                    SearchCandidate(
                        SearchSourceKind.WEB,
                        "[Web: ford.com]",
                        "2024 Ford Maverick Towing",
                        "2024 Ford Maverick standard towing capacity is 2,000 lbs, or 4,000 lbs with the 4K Tow Package.",
                        url = "https://www.ford.com/trucks/maverick/towing"
                    )
                ),
                "page"
            )
        }
        val router = UnifiedSearchRouter(
            kbProvider = FakeProvider("KB") { _, _ -> ProviderOutcome.Empty("KB") },
            webProvider = web,
            kiwixProvider = FakeProvider("Kiwix") { _, _ -> ProviderOutcome.Empty("Kiwix") },
            ircProvider = FakeProvider("IRC") { _, _ -> ProviderOutcome.Empty("IRC") },
            wifiChecker = FakeWifi(true),
            zimGate = ReentrantLock()
        )
        val pills = mutableListOf<String>()
        var pass2Runs = 0
        val intercepted = PseudoToolCallInterceptor.resolveWithSingleIntercept(
            pass1Reply = """search(query="2024 ford maverick tow capacity")""",
            allowSearch = true,
            alreadyForceRouted = false,
            router = router,
            onRoutingStatus = { pills.add(it) },
            pass2Generator = { res ->
                pass2Runs++
                assertTrue("Pass 2 receives fenced results", res.fencedBlock.contains("[Web: ford.com]"))
                "The 2024 Ford Maverick tows 2,000 lbs standard or 4,000 lbs with the 4K Tow Package [Web: ford.com]."
            }
        )
        assertTrue(intercepted.intercepted)
        assertFalse(intercepted.secondPassHadPseudoCall)
        assertEquals("Router must execute exactly once", 1, web.calls.get())
        assertEquals("Pass 2 must run exactly once", 1, pass2Runs)
        assertEquals("Routing pill must render once", 1, pills.size)
        assertTrue(pills.single().contains("Web: 1 page"))
        assertTrue(intercepted.finalReply.contains("4,000 lbs"))
        assertFalse(intercepted.finalReply.contains("search("))

        // Second-pass pseudo-call MUST NOT loop: strips raw syntax and returns honest no-results reply
        var pass2LoopCount = 0
        val noLoop = PseudoToolCallInterceptor.resolveWithSingleIntercept(
            pass1Reply = """search(query="who played uncle phil and aunt vivian")""",
            allowSearch = true,
            alreadyForceRouted = false,
            router = router,
            pass2Generator = {
                pass2LoopCount++
                """search(query="who played uncle phil and aunt vivian")"""
            }
        )
        assertTrue(noLoop.intercepted)
        assertTrue(noLoop.secondPassHadPseudoCall)
        assertEquals("Second pass must NEVER loop", 1, pass2LoopCount)
        assertEquals("Router must execute only once for the turn", 2, web.calls.get())
        assertFalse("Raw pseudo-call syntax must never show to user", noLoop.finalReply.contains("search("))
        assertEquals(PseudoToolCallInterceptor.HONEST_NO_RESULTS_REPLY, noLoop.finalReply)
    }

    // 22. Item 2: Force-routed turns keep SEARCH attached with cached guard, updated prompt,
    //     and ChatReplyGuard catches ALL exact live disclaimer phrases (short and long).
    @Test
    fun item2_forceRoutedTurnKeepsSearchAttachedWithCachedGuardAndCatchesLiveDisclaimers() {
        val profile = fullProfile()
        val web = FakeProvider("Web") { _, _ ->
            ProviderOutcome.Hits(
                "Web",
                listOf(SearchCandidate(SearchSourceKind.WEB, "[Web: ford.com]", "2024 Ford Maverick", "Tows 2,000 lbs standard, 4,000 lbs 4K Tow.", url = "https://ford.com/maverick")),
                "page"
            )
        }
        val router = UnifiedSearchRouter(
            kbProvider = FakeProvider("KB") { _, _ -> ProviderOutcome.Empty("KB") },
            webProvider = web,
            kiwixProvider = FakeProvider("Kiwix") { _, _ -> ProviderOutcome.Empty("Kiwix") },
            ircProvider = FakeProvider("IRC") { _, _ -> ProviderOutcome.Empty("IRC") },
            wifiChecker = FakeWifi(true),
            zimGate = ReentrantLock()
        )

        val overlayPlan = OverlayAgentController.planTurn(
            userMessage = "do a websearch for 2024 Ford Maverick tow capacity",
            profile = profile,
            searchRouter = router
        )
        assertTrue(overlayPlan.searchForceRouted)
        assertEquals("Force-route invokes router once", 1, web.calls.get())
        assertTrue("GatedTool.SEARCH stays attached on force-routed turn", GatedTool.SEARCH in overlayPlan.gatedTools)
        assertTrue("Prompt states you already ran the search tool", overlayPlan.systemPrompt.contains("You already ran the search tool for this turn"))
        assertTrue("Prompt forbids disclaiming Kiwix/web/KB access", overlayPlan.systemPrompt.contains("Never disclaim the search"))

        val ctx = ContextWrapper(null)
        val extraPills = AtomicInteger(0)
        val toolSets = OverlayAgentController.buildToolSets(
            context = ctx,
            plan = overlayPlan,
            actionGate = PhoneActionGate(ctx),
            searchRouter = router,
            onSources = { extraPills.incrementAndGet() }
        )
        val attachedSearchTool = toolSets.filterIsInstance<SearchTool>().single()
        val modelRepeatOut = attachedSearchTool.search("2024 Ford Maverick tow capacity")
        assertEquals("Calling search on force-routed turn keeps router count at 1", 1, web.calls.get())
        assertEquals("Calling search on force-routed turn emits 0 extra pills", 0, extraPills.get())
        assertEquals(overlayPlan.preTurnReferenceBlock, modelRepeatOut)

        // Exact live 2027-01-01 disclaimer phrases MUST fail ChatReplyGuard
        val liveDisclaimers = listOf(
            "I can't perform a web search directly, I only have access to the provided reference data.",
            "I don't have access to Kiwix, so I can't check offline articles for you.",
            "I can't do a web search because no search tool or specific endpoint was provided.",
            // Longer (>300 char) force-routed reply opening with the exact live disclaimer
            "I can't perform a web search directly — I only have access to the provided reference data for this turn. " +
                "Based on the provided snippet, the 2024 Ford Maverick has a base towing capacity of 2,000 pounds " +
                "and can tow up to 4,000 pounds when equipped with the optional 4K Tow Package on AWD EcoBoost models. " +
                "Always check the door jamb sticker for your specific payload and hitch tongue weight limits."
        )
        for (phrase in liveDisclaimers) {
            val verdict = ChatReplyGuard.evaluate(
                rawReply = phrase,
                cleanReply = phrase,
                toolsWereAttached = true
            )
            assertTrue("Exact live disclaimer must be caught by ChatReplyGuard: '$phrase'", verdict.shouldRetry)
        }
    }

    // 23. Item 3: Follow-up and scoped force-route queries merge the previous user question
    //     (never sessionNotes), while self-contained scoped asks stay unpolluted.
    @Test
    fun item3_forceRouteQueryContextMergesPreviousUserQuestionWithoutSessionNotes() {
        val prevQuestion = "how many jack studs for a 41 inch header"
        val followUp = "standard exterior bearing wall, 2x6 studs. Check the code book"

        val intent = SearchIntentRouter.extractExplicitSearch(
            userMessage = followUp,
            recentUserContext = prevQuestion
        )
        assertNotNull("Follow-up scoped query must force-route", intent)
        assertEquals(SearchScope.IRC_AND_KB, intent!!.scope)
        val qLower = intent.query.lowercase()
        assertTrue("Merged query must retain 'jack': ${intent.query}", qLower.contains("jack"))
        assertTrue("Merged query must retain 'studs': ${intent.query}", qLower.contains("stud"))
        assertTrue("Merged query must retain '41': ${intent.query}", qLower.contains("41"))
        assertTrue("Merged query must retain 'header': ${intent.query}", qLower.contains("header"))
        assertTrue("Merged query must include follow-up 'exterior bearing wall': ${intent.query}", qLower.contains("exterior") && qLower.contains("bearing"))
        assertTrue("Merged query must include follow-up '2x6': ${intent.query}", qLower.contains("2x6"))
        assertFalse("Trailing 'Check the code book' directive must be stripped: ${intent.query}", qLower.contains("code book"))

        // Self-contained scoped query after unrelated turn must NOT pull in unrelated old context
        val selfContained = SearchIntentRouter.extractExplicitSearch(
            userMessage = "Check the code book for IRC R602.7 jack studs",
            recentUserContext = "what is the weather forecast in Columbus Ohio"
        )
        assertNotNull(selfContained)
        assertEquals(SearchScope.IRC_AND_KB, selfContained!!.scope)
        assertTrue(selfContained.query.contains("R602.7", ignoreCase = true))
        assertFalse("Unrelated prior turn must NOT pollute self-contained query: ${selfContained.query}", selfContained.query.contains("Ohio", ignoreCase = true))
        assertFalse("Unrelated prior turn must NOT pollute self-contained query: ${selfContained.query}", selfContained.query.contains("weather", ignoreCase = true))
    }

    // 24. Item 4: Kiwix multiword matching ranks multi-term coverage above single-word prefix hits
    @Test
    fun item4_kiwixMultiwordMatchingRanksTermCoverageAboveSingleWordPrefixHits() {
        val fakeArchiveTitles = listOf(
            "Electro-hydraulic water closet",
            "Hydraulic brake",
            "Hydraulic cylinder",
            "Hydraulic fluid",
            "Hydraulic press",
            "Hydraulic ram",
            "Hydraulic ram pump",
            "Hydraulics",
            "Pump",
            "Ram (disambiguation)"
        )

        val hitsWithBoth = ZimArchiveManager.searchTitleListByCoverage(
            archiveTitles = fakeArchiveTitles,
            query = "hydraulic ram pump",
            maxHits = 3
        )
        assertTrue("Expected hits for 'hydraulic ram pump'", hitsWithBoth.size >= 2)
        assertEquals("Exact 3-word match must rank #1", "Hydraulic ram pump", hitsWithBoth[0].title)
        assertEquals("2-word subset 'Hydraulic ram' must rank #2", "Hydraulic ram", hitsWithBoth[1].title)

        // Wikipedia-like archive where article is titled "Hydraulic ram" (no "pump" in title)
        val wikiLikeTitles = fakeArchiveTitles.filterNot { it == "Hydraulic ram pump" }
        val wikiHits = ZimArchiveManager.searchTitleListByCoverage(
            archiveTitles = wikiLikeTitles,
            query = "hydraulic ram pump",
            maxHits = 3
        )
        assertTrue(wikiHits.isNotEmpty())
        assertEquals(
            "'Hydraulic ram' (2/3 terms) MUST outrank 'Hydraulics' & 'Electro-hydraulic water closet': ${wikiHits.map { it.title }}",
            "Hydraulic ram",
            wikiHits.first().title
        )
    }

    // 25. Item 5: Relevance floor drops nonsense/single-word noise & routing pill counts ONLY packed sources
    @Test
    fun item5_relevanceFloorDropsNonsenseAndSingleWordNoiseAndPillCountsOnlyPackedSources() = runBlocking {
        // Fixture A: Live nonsense query "zxqvblorp99123 widget torque spec"
        val nonsenseRouter = UnifiedSearchRouter(
            kbProvider = FakeProvider("KB") { _, _ ->
                ProviderOutcome.Hits("KB", listOf(SearchCandidate(SearchSourceKind.KB, "[KB: Shop Torque]", "Shop Torque", "Lug nut torque spec is 150 ft-lb.", noteId = "k_t")))
            },
            webProvider = FakeProvider("Web") { _, _ ->
                ProviderOutcome.Hits("Web", listOf(SearchCandidate(SearchSourceKind.WEB, "[Web: bolts.com]", "Widget Torque Spec Chart", "Standard bolt torque spec values for widgets.", url = "https://bolts.com/torque", authority = 6)), "page")
            },
            kiwixProvider = FakeProvider("Kiwix") { _, _ ->
                ProviderOutcome.Hits("Kiwix", listOf(SearchCandidate(SearchSourceKind.WIKIPEDIA, "[Wikipedia]", "Torque", "Torque is the rotational equivalent of linear force.")))
            },
            ircProvider = FakeProvider("IRC") { _, _ ->
                ProviderOutcome.Hits("IRC", listOf(SearchCandidate(SearchSourceKind.IRC, "[IRC R602.3]", "R602.3 Fastener Spec", "Fastener torque and spacing requirements.", sectionId = "R602.3")), "section")
            },
            wifiChecker = FakeWifi(true),
            zimGate = ReentrantLock()
        )
        val nonsenseRes = nonsenseRouter.search("zxqvblorp99123 widget torque spec")
        assertFalse("Nonsense query with unmatched rare token must produce 0 packed hits", nonsenseRes.hasHits)
        assertTrue("Selected hits must be empty", nonsenseRes.selectedHits.isEmpty())
        assertTrue("Pill must report no hit and nothing found: ${nonsenseRes.routingStatusLine}", nonsenseRes.routingStatusLine.endsWith("(nothing found)"))
        assertFalse("Pill must NOT falsely report hits when 0 packed: ${nonsenseRes.routingStatusLine}", nonsenseRes.routingStatusLine.contains("1 hit") || nonsenseRes.routingStatusLine.contains("1 page") || nonsenseRes.routingStatusLine.contains("1 section"))

        // Fixture B: Live query "pocket door rollers" must drop "Pocket" & "Pocket mask ventilation"
        val pocketCandidates = listOf(
            SearchCandidate(SearchSourceKind.WIKIPEDIA, "[Wikipedia]", "Pocket", "A pocket is a bag- or envelope-like receptacle fastened to clothing."),
            SearchCandidate(SearchSourceKind.WIKIPEDIA, "[Wikipedia]", "Pocket mask", "A pocket mask is used for emergency rescue ventilation."),
            SearchCandidate(SearchSourceKind.APPROPEDIA, "[Appropedia]", "Pocket door", "Pocket door rollers ride inside an overhead aluminum box track.")
        )
        val pocketMerged = SearchResultMerger.mergeRankAndCap(pocketCandidates, "pocket door rollers")
        assertEquals("Only the actual pocket door hit should survive", 1, pocketMerged.size)
        assertEquals("Pocket door", pocketMerged.single().title)

        // Fixture C (Pill honesty): Towing query where Web hits and IRC returns 2 irrelevant sections
        // -> IRC sections are dropped by relevance floor AND pill honestly says "IRC: no hit"
        val towRouter = UnifiedSearchRouter(
            kbProvider = FakeProvider("KB") { _, _ -> ProviderOutcome.Empty("KB") },
            webProvider = FakeProvider("Web") { _, _ ->
                ProviderOutcome.Hits(
                    "Web",
                    listOf(SearchCandidate(SearchSourceKind.WEB, "[Web: ford.com]", "2024 Ford Maverick Tow Capacity", "The 2024 Ford Maverick tow capacity is 2,000 lbs standard and 4,000 lbs with the 4K Tow Package.", url = "https://ford.com/maverick-tow", authority = 8)),
                    "page"
                )
            },
            kiwixProvider = FakeProvider("Kiwix") { _, _ -> ProviderOutcome.Empty("Kiwix") },
            ircProvider = FakeProvider("IRC") { _, _ ->
                ProviderOutcome.Hits(
                    "IRC",
                    listOf(
                        SearchCandidate(SearchSourceKind.IRC, "[IRC R301.1]", "R301.1 2024 Design Capacity", "Structural capacity of buildings under the 2024 code.", sectionId = "R301.1"),
                        SearchCandidate(SearchSourceKind.IRC, "[IRC R502.3]", "R502.3 Floor Load Capacity", "Live load capacity tables for wood joists.", sectionId = "R502.3")
                    ),
                    "sections"
                )
            },
            wifiChecker = FakeWifi(true),
            zimGate = ReentrantLock()
        )
        val towRes = towRouter.search("2024 ford maverick tow capacity")
        assertTrue(towRes.hasHits)
        assertFalse("Irrelevant IRC sections must be dropped from packed hits", towRes.selectedHits.any { it.sourceKind == SearchSourceKind.IRC })
        assertTrue("Pill must report Web: 1 page: ${towRes.routingStatusLine}", towRes.routingStatusLine.contains("Web: 1 page"))
        assertTrue("Pill must honestly report IRC: no hit when 0 IRC sections packed: ${towRes.routingStatusLine}", towRes.routingStatusLine.contains("IRC: no hit"))
        assertFalse("Pill must NEVER report IRC: 2 sections when 0 were packed: ${towRes.routingStatusLine}", towRes.routingStatusLine.contains("IRC: 2"))
    }

    // 26. Item 6: Verify TTS sanitizer strips ALL exact live overlay citation shapes + status line
    @Test
    fun item6_ttsSanitizerStripsExactLiveOverlayCitationShapesAndStatusLine() {
        val liveOverlayReply = """
            Search · KB: no hit · Web: skipped, no Wi-Fi · Wikipedia: 1 result · Appropedia: 1 result · IRC: 1 section
            Exterior egress doors must have a clear width of at least 32 inches [IRC R311.2] [1].
            A hydraulic ram lifts water using water hammer pressure [Wikipedia] ([Appropedia]) [1, 2].
            Your shop note matches [KB: Shop Door] and online specs confirm [Web: finehomebuilding.com].
        """.trimIndent()

        val spoken = CampfireVoiceEngine.sanitizeForSpeech(liveOverlayReply)
        assertFalse("Routing status line must be stripped: $spoken", spoken.contains("Search ·"))
        assertFalse("[IRC R311.2] must be stripped: $spoken", spoken.contains("IRC") || spoken.contains("R311.2"))
        assertFalse("[Wikipedia] must be stripped: $spoken", spoken.contains("Wikipedia"))
        assertFalse("[Appropedia] must be stripped: $spoken", spoken.contains("Appropedia"))
        assertFalse("Numeric [1] / [1, 2] must be stripped: $spoken", spoken.contains("[1") || spoken.contains("]"))
        assertFalse("Empty parens left after stripping ([Appropedia]) must be cleaned: $spoken", spoken.contains("()"))
        assertFalse("[KB: ...] and [Web: ...] must be stripped: $spoken", spoken.contains("KB:") || spoken.contains("Web:"))
        assertTrue("Actual spoken answer and measurements preserved: $spoken", spoken.contains("clear width of at least 32 inches."))
        assertTrue("Second sentence preserved cleanly: $spoken", spoken.contains("A hydraulic ram lifts water using water hammer pressure."))
    }
}
