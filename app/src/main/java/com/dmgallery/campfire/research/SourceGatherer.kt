package com.dmgallery.campfire.research

import com.dmgallery.campfire.ParallelToolRunner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.URI
import java.util.Locale

/** Search channels used by Deep Research; implemented in ChatViewModel, faked in tests. */
interface ResearchSearchBackend {
    suspend fun web(query: String, seenUrls: MutableSet<String>, maxPages: Int, contextHint: String): List<RawSource>
    suspend fun kiwix(query: String): List<RawSource>
    suspend fun codeBook(query: String): List<RawSource>
}

class SourceGatherer(
    private val backend: ResearchSearchBackend,
    maxConcurrent: Int = 3
) {
    private val semaphore = Semaphore(maxConcurrent)

    suspend fun gather(
        sub: SubQuestion,
        ctx: ResearchContext,
        seenUrls: MutableSet<String>,
        pagesPerQuery: Int
    ): List<RawSource> {
        val perQuery = ParallelToolRunner.executeBatchParallel(sub.queries) { q ->
            semaphore.withPermit {
                val found = mutableListOf<RawSource>()
                if (ctx.codeBookEnabled) found += safe { backend.codeBook(q) }
                if (ctx.webEnabled) found += safe { backend.web(q, seenUrls, pagesPerQuery, ctx.question) }
                if (ctx.kiwixEnabled && (!ctx.webEnabled || found.isEmpty())) found += safe { backend.kiwix(q) }
                found
            }
        }
        val seen = HashSet<String>()
        return perQuery.flatten()
            .filter { it.text.isNotBlank() }
            .filter { seen.add(dedupKey(it)) }
            .sortedByDescending { it.authority }
    }

    private suspend fun safe(block: suspend () -> List<RawSource>): List<RawSource> =
        try {
            block()
        } catch (c: CancellationException) {
            throw c
        } catch (_: Throwable) {
            emptyList()
        }

    companion object {
        fun canonicalUrl(url: String): String {
            val u = url.trim().lowercase(Locale.ROOT)
            if (u.isBlank()) return ""
            return try {
                val uri = URI(u)
                val host = (uri.host ?: return u).removePrefix("www.")
                host + (uri.path ?: "").trimEnd('/')
            } catch (_: Throwable) {
                u.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')
            }
        }

        fun domainOf(url: String): String =
            try {
                URI(url.trim()).host?.removePrefix("www.").orEmpty()
            } catch (_: Throwable) {
                ""
            }

        private fun dedupKey(s: RawSource): String =
            canonicalUrl(s.url).ifBlank { "title:" + s.title.lowercase(Locale.ROOT) }
    }
}
