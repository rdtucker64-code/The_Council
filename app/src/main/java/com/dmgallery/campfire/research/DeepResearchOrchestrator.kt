package com.dmgallery.campfire.research

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext

/**
 * Runs the Deep Research pipeline: plan -> parallel gather -> sequential evidence extraction ->
 * gap check (bounded rounds) -> evidence packing. The final report is written by the caller as a
 * normal streamed chat turn using [ResearchResult.packed].
 *
 * [llm] must serialize engine access itself (it takes the engine mutex per call).
 */
class DeepResearchOrchestrator(
    private val llm: suspend (system: String, prompt: String, maxTokens: Int) -> String,
    private val backend: ResearchSearchBackend,
    private val store: ResearchStore? = null,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val onProgress: (ResearchProgress) -> Unit = {}
) {

    private suspend fun safeLlm(system: String, prompt: String, maxTokens: Int): String? =
        try {
            llm(system, prompt, maxTokens)
        } catch (c: CancellationException) {
            throw c
        } catch (_: Throwable) {
            null
        }

    suspend fun run(
        ctx: ResearchContext,
        depth: ResearchDepth,
        evidenceBudgetTokens: Int,
        chatId: String = ""
    ): ResearchResult {
        val start = clock()
        val deadline = start + depth.researchBudgetMs
        var progress = ResearchProgress(phase = ResearchPhase.Planning, startedAtMs = start)
        fun emit(update: ResearchProgress.() -> ResearchProgress) {
            progress = progress.update()
            onProgress(progress)
        }
        emit { this }

        val planRaw = safeLlm(ResearchPlanner.SYSTEM_PROMPT, ResearchPlanner.buildPrompt(ctx, depth), 320)
        val plan = ResearchPlanner.parse(planRaw, ctx.question, depth)
        emit { copy(subQuestions = plan.map { it.text }) }

        val sources = mutableListOf<ResearchSource>()
        val notes = mutableListOf<EvidenceNote>()
        val seenUrls: MutableSet<String> = ConcurrentHashMap.newKeySet()
        val gatherer = SourceGatherer(backend)
        val runId = UUID.randomUUID().toString()
        var nextId = 1
        var attempted = 0
        var timedOut = false

        fun snapshot() = ResearchLedger(
            runId = runId,
            question = ctx.question,
            createdAt = start,
            plan = plan,
            sources = sources.toList(),
            notes = notes.toList(),
            uncovered = plan.filter { sq -> notes.none { it.subQuestionId == sq.id } }.map { it.text }
        )

        suspend fun extractInto(sq: SubQuestion, raw: RawSource): Boolean {
            coroutineContext.ensureActive()
            attempted++
            emit { copy(phase = ResearchPhase.Extracting(attempted, depth.maxSources)) }
            val out = safeLlm(EvidenceExtractor.SYSTEM_PROMPT, EvidenceExtractor.buildPrompt(sq, raw), 260).orEmpty()
            val facts = EvidenceExtractor.extractVerified(out, raw.text)
            if (facts.isEmpty()) return false
            val id = nextId++
            sources += ResearchSource(
                id = id,
                title = raw.title.ifBlank { raw.url },
                url = raw.url,
                domain = SourceGatherer.domainOf(raw.url),
                authority = raw.authority,
                subQuestionId = sq.id
            )
            notes += EvidenceNote(id, sq.id, facts)
            emit { copy(sourcesAccepted = sources.size) }
            return true
        }

        if (ctx.attachmentText.isNotBlank() && plan.isNotEmpty()) {
            extractInto(plan.first(), RawSource("Attached document", "", ctx.attachmentText, 10))
        }

        var targets = plan
        for (round in 1..depth.maxRounds) {
            if (clock() >= deadline) { timedOut = true; break }
            coroutineScope {
                val jobs = targets.map { sq -> sq to async { gatherer.gather(sq, ctx, seenUrls, depth.pagesPerQuery) } }
                var done = 0
                for ((sq, job) in jobs) {
                    val raws = job.await()
                    done++
                    emit { copy(phase = ResearchPhase.Gathering(done, jobs.size, round)) }
                    for (raw in raws.take(depth.pagesPerQuery + 1)) {
                        if (attempted >= depth.maxSources) break
                        if (clock() >= deadline) { timedOut = true; break }
                        extractInto(sq, raw)
                    }
                    if (timedOut || attempted >= depth.maxSources) {
                        jobs.forEach { it.second.cancel() }
                        break
                    }
                }
            }
            runCatching { if (chatId.isNotBlank()) store?.save(chatId, snapshot()) }
            if (timedOut || attempted >= depth.maxSources || round >= depth.maxRounds || clock() >= deadline) break

            emit { copy(phase = ResearchPhase.GapCheck(round)) }
            val gapRaw = safeLlm(GapAnalyzer.SYSTEM_PROMPT, GapAnalyzer.buildPrompt(plan, notes), 200)
            val gaps = GapAnalyzer.parse(gapRaw, plan) ?: GapAnalyzer.fallback(plan, notes)
            if (gaps.isEmpty()) break
            targets = gaps
        }

        emit { copy(phase = ResearchPhase.Packing) }
        val ledger = snapshot()
        val compact = EvidencePacker.compress(ledger.notes)
        val packed = EvidencePacker.pack(plan, ledger.sources, compact, evidenceBudgetTokens)
        runCatching { if (chatId.isNotBlank()) store?.save(chatId, ledger) }
        return ResearchResult(
            ledger = ledger,
            packed = packed,
            hasEvidence = ledger.notes.isNotEmpty(),
            timedOut = timedOut
        )
    }
}
