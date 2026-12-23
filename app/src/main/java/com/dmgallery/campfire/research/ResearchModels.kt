package com.dmgallery.campfire.research

enum class ResearchDepth(
    val label: String,
    val subQuestions: Int,
    val maxRounds: Int,
    val maxSources: Int,
    val pagesPerQuery: Int,
    val reportTokens: Int,
    val timeBudgetMs: Long
) {
    QUICK("Quick", 3, 1, 6, 2, 1536, 120_000L),
    STANDARD("Standard", 4, 2, 12, 2, 2560, 300_000L),
    DEEP("Deep", 6, 3, 20, 3, 4096, 600_000L);

    /** Share of the time budget available to planning/gathering/extraction (the rest is for writing). */
    val researchBudgetMs: Long get() = (timeBudgetMs * 7) / 10
}

data class SubQuestion(val id: Int, val text: String, val queries: List<String>)

/** A source as returned by a search backend, before it is accepted into the ledger. */
data class RawSource(val title: String, val url: String, val text: String, val authority: Int = 0)

data class ResearchSource(
    val id: Int,
    val title: String,
    val url: String,
    val domain: String,
    val authority: Int,
    val subQuestionId: Int
)

data class EvidenceNote(val sourceId: Int, val subQuestionId: Int, val facts: List<String>)

data class ResearchLedger(
    val runId: String,
    val question: String,
    val createdAt: Long,
    val plan: List<SubQuestion>,
    val sources: List<ResearchSource>,
    val notes: List<EvidenceNote>,
    val uncovered: List<String> = emptyList()
)

data class ResearchContext(
    val question: String,
    val sessionNotes: String = "",
    val recentContext: String = "",
    val webEnabled: Boolean = false,
    val kiwixEnabled: Boolean = false,
    val codeBookEnabled: Boolean = false,
    val attachmentText: String = ""
) {
    val canSearch: Boolean get() = webEnabled || kiwixEnabled || codeBookEnabled
}

sealed interface ResearchPhase {
    data object Planning : ResearchPhase
    data class Gathering(val subQuestionsDone: Int, val subQuestionsTotal: Int, val round: Int) : ResearchPhase
    data class Extracting(val done: Int, val total: Int) : ResearchPhase
    data class GapCheck(val round: Int) : ResearchPhase
    data object Packing : ResearchPhase
    data object Writing : ResearchPhase
    data object Done : ResearchPhase
    data class Failed(val reason: String) : ResearchPhase
}

/** Live progress snapshot rendered by the chat UI. */
data class ResearchProgress(
    val phase: ResearchPhase = ResearchPhase.Planning,
    val subQuestions: List<String> = emptyList(),
    val sourcesAccepted: Int = 0,
    val startedAtMs: Long = System.currentTimeMillis()
) {
    fun describe(): String = when (val p = phase) {
        ResearchPhase.Planning -> "Planning research…"
        is ResearchPhase.Gathering -> "Searching (round ${p.round}): ${p.subQuestionsDone}/${p.subQuestionsTotal} topics"
        is ResearchPhase.Extracting -> "Reading sources ${p.done}/${p.total}"
        is ResearchPhase.GapCheck -> "Checking for gaps (round ${p.round})"
        ResearchPhase.Packing -> "Organizing evidence…"
        ResearchPhase.Writing -> "Writing report…"
        ResearchPhase.Done -> "Done"
        is ResearchPhase.Failed -> "Research failed: ${p.reason}"
    }
}

data class PackedEvidence(
    val block: String,
    val usedSourceIds: Set<Int>,
    val trimmed: Boolean
)

data class ResearchResult(
    val ledger: ResearchLedger,
    val packed: PackedEvidence,
    val hasEvidence: Boolean,
    val timedOut: Boolean
)
