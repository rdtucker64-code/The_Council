package com.dmgallery.campfire.research

import com.dmgallery.campfire.ToolIntentSuggester
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class DeepResearchTest {

    private val twoSubQuestionPlan =
        """{"subQuestions":[{"q":"What header size works for a 6 ft opening?","queries":["3-ply 2x8 header span","LVL header 6 ft"]},{"q":"What does it cost?","queries":["header lumber cost"]}]}"""

    private class FakeBackend(
        val webDelayMs: Long = 0L,
        val failQueriesContaining: String? = null
    ) : ResearchSearchBackend {
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)
        val webCalls = AtomicInteger(0)

        override suspend fun web(query: String, seenUrls: MutableSet<String>, maxPages: Int, contextHint: String): List<RawSource> {
            webCalls.incrementAndGet()
            val now = active.incrementAndGet()
            maxActive.updateAndGet { maxOf(it, now) }
            try {
                if (webDelayMs > 0) delay(webDelayMs)
                if (failQueriesContaining != null && query.contains(failQueriesContaining)) throw RuntimeException("boom")
                return (1..2).map { i ->
                    RawSource(
                        title = "Page $i for $query",
                        url = "https://site$i.example.gov/${query.replace(' ', '-')}",
                        text = "A 3-ply 2x8 header spans 6 ft in this guide for $query. Lumber costs 40 dollars.",
                        authority = 4 - i
                    )
                }
            } finally {
                active.decrementAndGet()
            }
        }

        override suspend fun kiwix(query: String): List<RawSource> = emptyList()
        override suspend fun codeBook(query: String): List<RawSource> = emptyList()
    }

    private fun fakeLlm(gapsJson: String = """{"gaps":[]}""", planCalls: AtomicInteger? = null, gapCalls: AtomicInteger? = null):
        suspend (String, String, Int) -> String = { system, _, _ ->
        when {
            system == ResearchPlanner.SYSTEM_PROMPT -> { planCalls?.incrementAndGet(); twoSubQuestionPlan }
            system == GapAnalyzer.SYSTEM_PROMPT -> { gapCalls?.incrementAndGet(); gapsJson }
            else -> "- 3-ply 2x8 header spans 6 ft\n- invented 99 psf rating"
        }
    }

    private val ctx = ResearchContext("header for a 6 ft opening", webEnabled = true)

    @Test
    fun plannerParsesCapsAndFallsBack() {
        val parsed = ResearchPlanner.parse(twoSubQuestionPlan, "q", ResearchDepth.QUICK)
        assertEquals(2, parsed.size)
        assertEquals(listOf("3-ply 2x8 header span", "LVL header 6 ft"), parsed[0].queries)
        val five = """{"subQuestions":[""" + (1..5).joinToString(",") { """{"q":"Sub question number $it","queries":["query $it"]}""" } + "]}"
        assertEquals(ResearchDepth.QUICK.subQuestions, ResearchPlanner.parse(five, "q", ResearchDepth.QUICK).size)
        val fb = ResearchPlanner.parse("not json", "pocket door hardware bind", ResearchDepth.STANDARD)
        assertEquals(ResearchDepth.STANDARD.subQuestions, fb.size)
        assertTrue(fb.all { it.queries.isNotEmpty() })
    }


    @Test
    fun extractorDropsBulletsWithNumbersNotInSource() {
        val source = "A 3-ply 2x8 header spans 6 ft."
        val facts = EvidenceExtractor.extractVerified("- 3-ply 2x8 header spans 6 ft\n- rated 99 psf\nNONE", source)
        assertEquals(listOf("3-ply 2x8 header spans 6 ft"), facts)
        assertTrue(EvidenceExtractor.extractVerified("NONE", source).isEmpty())
    }

    @Test
    fun packerNeverExceedsBudgetAndKeepsEverySubQuestionRepresented() {
        val plan = listOf(SubQuestion(1, "Topic one", listOf("a")), SubQuestion(2, "Topic two", listOf("b")))
        val sources = (1..20).map { ResearchSource(it, "t$it", "https://x$it.com", "x$it.com", it % 5, if (it <= 10) 1 else 2) }
        val notes = sources.map { EvidenceNote(it.id, it.subQuestionId, listOf("fact number ${it.id} with detail ".repeat(4).trim())) }
        val budget = 220
        val packed = EvidencePacker.pack(plan, sources, notes, budget)
        assertTrue("block tokens=${EvidencePacker.approxTokens(packed.block)}", EvidencePacker.approxTokens(packed.block) <= budget)
        assertTrue(packed.trimmed)
        assertTrue(packed.block.contains("## Topic one"))
        assertTrue(packed.block.contains("## Topic two"))
        assertTrue(packed.usedSourceIds.isNotEmpty())
    }

    @Test
    fun compressDropsDuplicateFactsAcrossSources() {
        val notes = listOf(
            EvidenceNote(1, 1, listOf("Header spans 6 ft", "Use 3 plies")),
            EvidenceNote(2, 1, listOf("header spans 6 ft!", "Different fact"))
        )
        val out = EvidencePacker.compress(notes)
        assertEquals(listOf("Different fact"), out[1].facts)
    }

    @Test
    fun finalizeReportStripsUnknownCitationsAndModelSourcesAndAppendsDeterministicList() {
        val sources = listOf(
            ResearchSource(1, "IRC Guide", "https://a.gov/g", "a.gov", 4, 1),
            ResearchSource(2, "Other", "https://b.com/o", "b.com", 0, 1)
        )
        val raw = "Use a 3-ply 2x8 [1]. Some claim [7].\n\n## Sources\n[1] Made up https://fake.example"
        val out = ReportComposer.finalizeReport(raw, sources, setOf(1, 2))
        assertTrue(out.contains("3-ply 2x8 [1]"))
        assertFalse(out.contains("[7]"))
        assertFalse(out.contains("fake.example"))
        assertTrue(out.contains("**Sources**"))
        assertTrue(out.contains("[1] IRC Guide — a.gov (https://a.gov/g)"))
        assertFalse("uncited source must not be listed", out.contains("[2] Other"))
    }

    @Test
    fun gathererDedupesAcrossQueriesAndCapsConcurrency() = runBlocking {
        val backend = FakeBackend(webDelayMs = 60)
        val gatherer = SourceGatherer(backend, maxConcurrent = 2)
        val sub = SubQuestion(1, "q", listOf("one query", "two query", "three query"))
        val res = gatherer.gather(sub, ctx, java.util.concurrent.ConcurrentHashMap.newKeySet(), 2)
        assertEquals(6, res.size)
        assertTrue("max concurrent=${backend.maxActive.get()}", backend.maxActive.get() <= 2)
        assertEquals(res.size, res.map { SourceGatherer.canonicalUrl(it.url) }.distinct().size)
    }

    @Test
    fun orchestratorProducesVerifiedEvidenceAndRespectsSourceCap() = runBlocking {
        val result = DeepResearchOrchestrator(fakeLlm(), FakeBackend()).run(ctx, ResearchDepth.QUICK, 2000)
        assertTrue(result.hasEvidence)
        assertTrue(result.ledger.sources.size in 1..ResearchDepth.QUICK.maxSources)
        assertFalse("hallucinated bullet must be dropped", result.packed.block.contains("99 psf"))
        assertTrue(result.packed.block.contains("[1]"))
        assertEquals(2, result.ledger.plan.size)
    }

    @Test
    fun orchestratorStopsAtRoundCapEvenWhenGapsKeepComing() = runBlocking {
        val plans = AtomicInteger(0)
        val gaps = AtomicInteger(0)
        val llm = fakeLlm(gapsJson = """{"gaps":[{"id":1,"queries":["new angle query"]}]}""", planCalls = plans, gapCalls = gaps)
        val depth = ResearchDepth.STANDARD
        DeepResearchOrchestrator(llm, FakeBackend()).run(ctx, depth, 2000)
        assertEquals(1, plans.get())
        assertTrue("gap checks=${gaps.get()}", gaps.get() <= depth.maxRounds - 1)
    }

    @Test
    fun orchestratorReportsTimeoutAndStillReturnsPartialResult() = runBlocking {
        var now = 0L
        val llm: suspend (String, String, Int) -> String = { system, p, t ->
            now += 200_000L // each LLM call burns 200 s of simulated time
            fakeLlm()(system, p, t)
        }
        val result = DeepResearchOrchestrator(llm, FakeBackend(), clock = { now }).run(ctx, ResearchDepth.QUICK, 2000)
        assertTrue(result.timedOut)
    }

    @Test
    fun orchestratorSurvivesFailingSearchQueries() = runBlocking {
        val backend = FakeBackend(failQueriesContaining = "LVL")
        val result = DeepResearchOrchestrator(fakeLlm(), backend).run(ctx, ResearchDepth.QUICK, 2000)
        assertTrue(result.hasEvidence)
    }

    @Test
    fun orchestratorIsCancellable() = runBlocking {
        val llm: suspend (String, String, Int) -> String = { _, _, _ -> delay(60_000); "" }
        val job = launch { DeepResearchOrchestrator(llm, FakeBackend()).run(ctx, ResearchDepth.QUICK, 2000) }
        delay(100)
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
    }

    @Test
    fun storeRoundTripsLedger() {
        val dir = java.nio.file.Files.createTempDirectory("research_store").toFile()
        try {
            val store = ResearchStore(dir)
            val ledger = ResearchLedger(
                "run1", "q?", 1L,
                listOf(SubQuestion(1, "sub", listOf("a", "b"))),
                listOf(ResearchSource(1, "T", "https://x.com", "x.com", 3, 1)),
                listOf(EvidenceNote(1, 1, listOf("fact 6 ft"))),
                listOf("gap")
            )
            store.save("chat-1", ledger)
            store.save("chat-1", ledger.copy(question = "q2?")) // overwrite must work on Windows too
            val loaded = store.loadLatest("chat-1")
            assertNotNull(loaded)
            assertEquals("q2?", loaded!!.question)
            assertEquals(listOf("fact 6 ft"), loaded.notes[0].facts)
            assertNull(store.loadLatest("missing-chat"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun deepResearchIntentIsSuggestedButPlainQuestionsAreNot() {
        assertEquals("Deep Research", ToolIntentSuggester.suggestFor("do some research on LVL vs glulam headers")?.category)
        assertEquals("Deep Research", ToolIntentSuggester.suggestFor("give me an in-depth comparison of heat pumps")?.category)
        assertNull(ToolIntentSuggester.suggestFor("what is the capital of France"))
    }

    @Test
    fun partialCancellationExceptionIsNotSwallowedByGatherer() = runBlocking {
        val backend = object : ResearchSearchBackend {
            override suspend fun web(query: String, seenUrls: MutableSet<String>, maxPages: Int, contextHint: String): List<RawSource> =
                throw CancellationException("cancelled")
            override suspend fun kiwix(query: String): List<RawSource> = emptyList()
            override suspend fun codeBook(query: String): List<RawSource> = emptyList()
        }
        var cancelled = false
        try {
            SourceGatherer(backend).gather(SubQuestion(1, "q", listOf("a")), ctx, java.util.concurrent.ConcurrentHashMap.newKeySet(), 1)
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
    }
}
