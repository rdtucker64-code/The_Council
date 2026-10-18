package com.dmgallery.campfire

import android.util.Log
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

class KbTools(
    private val kbId: String,
    private val dao: KbEntryDao,
    private val onSources: (String, List<String>) -> Unit = { _, _ -> }
) : ToolSet {

    private var lastResults: List<KbEntryEntity> = emptyList()

    init {
        Log.d("KbTool", "KbTools created: kb=$kbId")
    }

    private fun score(e: KbEntryEntity, words: List<String>): Int {
        val title = e.title.lowercase()
        val topic = e.topic.lowercase()
        val body = e.content.lowercase()
        return words.sumOf { w ->
            (if (title.contains(w)) 3 else 0) +
                    (if (topic.contains(w)) 2 else 0) +
                    (if (body.contains(w)) 1 else 0)
        }
    }

    @Tool(description = "Search the user's saved notes for things they told you before: their projects, preferences, setup, and personal notes. Returns a numbered list of matching notes with a short preview. Use kbRead to read one in full. Leave the query empty to list the most recent notes.")
    fun kbSearch(
        @ToolParam(description = "1 to 4 keywords, for example 'woodshed roof'. Empty to list recent notes.") query: String
    ): String {
        Log.d("KbTool", "kbSearch called: query=$query kb=$kbId")
        return runBlocking(Dispatchers.IO) {
            try {
                val words = query.lowercase()
                    .split(" ", ",")
                    .map { it.trim() }
                    .filter { it.length > 2 }
                val results = if (words.isEmpty()) {
                    dao.getAllForKb(kbId).take(10)
                } else {
                    words.flatMap { dao.search(kbId, "%$it%", 20) }
                        .distinctBy { it.id }
                        .sortedByDescending { score(it, words) }
                        .take(8)
                }
                lastResults = results
                Log.d("KbTool", "kbSearch results=${results.size}")
                onSources(query, results.map { it.title })
                if (results.isEmpty()) return@runBlocking "No saved notes match '$query'."
                val sb = StringBuilder("Matching notes:\n")
                results.forEachIndexed { i, e ->
                    val preview = e.content.take(150).replace("\n", " ")
                    sb.append("${i + 1}. [${e.topic}] ${e.title}: $preview\n")
                }
                sb.toString()
            } catch (t: Throwable) {
                Log.d("KbTool", "kbSearch error: ${t::class.java.simpleName}: ${t.message}")
                "Notes search error: ${t.message}"
            }
        }
    }

    @Tool(description = "Read one saved note in full, by its number in the most recent kbSearch results.")
    fun kbRead(
        @ToolParam(description = "The note number from the kbSearch list, for example 1") number: Int
    ): String {
        val entry = lastResults.getOrNull(number - 1)
            ?: return "No note with that number. Run kbSearch first."
        Log.d("KbTool", "kbRead: ${entry.title}")
        onSources("read", listOf(entry.title))
        val date = SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(entry.updatedAt))
        return "=== ${entry.title} [${entry.topic}] (updated $date) ===\n${entry.content}"
    }
}