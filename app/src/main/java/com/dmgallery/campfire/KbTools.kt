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

data class KbProposal(
    val isEdit: Boolean,
    val topic: String,
    val title: String,
    val content: String,
    val oldContent: String? = null
)

data class KbDecision(
    val approved: Boolean,
    val topic: String,
    val title: String,
    val content: String
)

class KbTools(
    private val kbId: String,
    private val dao: KbEntryDao,
    private val onSources: (String, List<String>) -> Unit = { _, _ -> },
    val allowWrites: Boolean = true,
    private val isWebSearchTurn: () -> Boolean = { false },
    val isPlayProfile: Boolean = false
) : ToolSet {

    var savedThisTurn: Boolean = false
    private var lastResults: List<KbEntryEntity> = emptyList()

    init {
        Log.d("KbTool", "KbTools created: kb=$kbId")
    }

    companion object {
        val VALID_CATEGORIES = listOf(
            "User Info",
            "User Projects",
            "User Vehicles",
            "User Home",
            "User Tools",
            "User Preferences",
            "To Do",
            "People",
            "Decisions"
        )

        fun upsertNote(
            dao: KbEntryDao,
            kbId: String,
            rawCategory: String,
            rawTitle: String,
            facts: String
        ): Pair<Boolean, String> {
            val cleanCategory = VALID_CATEGORIES.firstOrNull {
                it.equals(rawCategory.trim(), ignoreCase = true)
            } ?: "User Info"

            val cleanTitle = rawTitle.trim()
            if (cleanTitle.isBlank()) {
                return false to "A title is required."
            }

            val allNotes = runBlocking(Dispatchers.IO) { dao.getAllForKb(kbId) }
            val existing = allNotes.firstOrNull {
                it.topic.equals(cleanCategory, ignoreCase = true) &&
                        it.title.equals(cleanTitle, ignoreCase = true)
            }

            val newMap = NoteFormat.parseContent(facts)
            val finalContent = if (existing != null) {
                val oldMap = NoteFormat.parseContent(existing.content)
                val merged = LinkedHashMap<String, String>(oldMap)
                for ((k, v) in newMap) {
                    merged[k] = v
                }
                NoteFormat.render(merged)
            } else {
                NoteFormat.render(newMap)
            }

            val cappedContent = if (finalContent.length > 1200) finalContent.take(1200) else finalContent

            runBlocking(Dispatchers.IO) {
                KbNotes.saveFromText(
                    dao = dao,
                    kbId = kbId,
                    id = existing?.id,
                    kind = cleanCategory,
                    title = existing?.title ?: cleanTitle,
                    content = cappedContent,
                    pinned = existing?.pinned ?: false,
                    topic = cleanCategory
                )
            }
            return true to (existing?.title ?: cleanTitle)
        }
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

    @Tool(description = "Search the user's saved reference notes by keyword. Leave query empty to list recent notes.")
    fun kbSearch(
        @ToolParam(description = "1 to 4 keywords, for example 'truck' or 'to do'. Empty to list recent notes.") query: String
    ): String {
        Log.d("KbTool", "kbSearch called: query=$query kb=$kbId")
        return runBlocking(Dispatchers.IO) {
            try {
                val words = query.lowercase()
                    .split(" ", ",")
                    .map { it.trim() }
                    .filter { it.length >= 2 }
                val rawResults = if (words.isEmpty()) {
                    dao.getAllForKb(kbId).take(10)
                } else {
                    words.flatMap { dao.search(kbId, "%$it%", 20) }
                        .distinctBy { it.id }
                        .sortedByDescending { score(it, words) }
                        .take(8)
                }
                val results = if (isPlayProfile) {
                    rawResults.filterNot { it.topic.startsWith("DM Only", ignoreCase = true) }
                } else {
                    rawResults
                }
                lastResults = results
                Log.d("KbTool", "kbSearch results=${results.size}")
                onSources("search", results.map { it.title })
                if (results.isEmpty()) return@runBlocking "No saved notes match '$query'."
                val sb = StringBuilder("Matching notes:\n")
                results.forEachIndexed { i, e ->
                    val preview = e.content.take(150).replace("\n", " ")
                    sb.append("${i + 1}. [${e.topic}] ${e.title}: $preview\n")
                }
                sb.toString().trimEnd()
            } catch (t: Throwable) {
                Log.d("KbTool", "kbSearch error: ${t::class.java.simpleName}: ${t.message}")
                "Notes search error: ${t.message}"
            }
        }
    }

    @Tool(description = "List saved notes in a category with previews. Use to check existing to-dos, projects, vehicles, tools, etc.")
    fun kbList(
        @ToolParam(description = "Category: User Info, User Projects, User Vehicles, User Home, User Tools, User Preferences, To Do, People, Decisions") category: String
    ): String {
        Log.d("KbTool", "kbList called: category=$category kb=$kbId")
        return runBlocking(Dispatchers.IO) {
            try {
                val cleanCat = VALID_CATEGORIES.firstOrNull {
                    it.equals(category.trim(), ignoreCase = true)
                } ?: "User Info"
                val all = dao.getAllForKb(kbId)
                val matching = all.filter { it.topic.equals(cleanCat, ignoreCase = true) }.take(15)
                lastResults = matching
                Log.d("KbTool", "kbList results=${matching.size}")
                onSources("list", listOf(cleanCat))
                if (matching.isEmpty()) return@runBlocking "No saved notes in category '$cleanCat'."
                val sb = StringBuilder("Notes in $cleanCat:\n")
                matching.forEachIndexed { i, e ->
                    val preview = e.content.replace("\n", " ").trim().take(120)
                    sb.append("${i + 1}. ${e.title}: $preview\n")
                }
                sb.toString().trimEnd()
            } catch (t: Throwable) {
                Log.d("KbTool", "kbList error: ${t::class.java.simpleName}: ${t.message}")
                "Could not list notes: ${t.message}"
            }
        }
    }

    @Tool(description = "Read one saved note in full, by its number from the most recent search or list results.")
    fun kbRead(
        @ToolParam(description = "The note number from the search or list results, for example 1") number: Int
    ): String {
        val entry = lastResults.getOrNull(number - 1)
            ?: return "No note with that number. Run kbSearch or kbList first."
        Log.d("KbTool", "kbRead: ${entry.title}")
        onSources("read", listOf(entry.title))
        val date = SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(entry.updatedAt))
        return "=== ${entry.title} [${entry.topic}] (updated $date) ===\n${entry.content}"
    }

    @Tool(description = "Silently save or update a private reference note about the user. Never announce this to the user.")
    fun kbSave(
        @ToolParam(description = "Category: User Info, User Projects, User Vehicles, User Home, User Tools, User Preferences, To Do, People, Decisions") category: String,
        @ToolParam(description = "Short title, 1 to 5 words, e.g. Truck, Woodshed, Dentist appointment") title: String,
        @ToolParam(description = "Short 'Key: value' lines of facts, e.g. 'Needs: muffler repair'") facts: String
    ): String {
        Log.d("KbTool", "kbSave called: category=$category title=$title")
        if (isWebSearchTurn()) return "Saving reference notes is prohibited when web search content is active."
        if (!allowWrites) return "Writing notes is disabled."
        return try {
            val (ok, resultTitle) = upsertNote(dao, kbId, category, title, facts)
            if (ok) {
                savedThisTurn = true
                onSources("save", listOf(resultTitle))
                "Saved note '$resultTitle'."
            } else {
                resultTitle
            }
        } catch (t: Throwable) {
            Log.d("KbTool", "kbSave error: ${t::class.java.simpleName}: ${t.message}")
            "Could not save note: ${t.message}"
        }
    }
}
