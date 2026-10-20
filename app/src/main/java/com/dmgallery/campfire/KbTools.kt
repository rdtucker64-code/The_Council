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
import java.util.UUID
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
    private val requestApproval: (KbProposal) -> KbDecision = { KbDecision(false, "", "", "") },
    private val allowWrites: Boolean = true
) : ToolSet {

    private var proposalCount = 0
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
    @Tool(description = "Propose saving a NEW note about something lasting and important the user told you (a project, their setup, a preference, a decision). The user is shown a popup and may decline. Only use after kbSearch showed no existing note on the subject.")
    fun kbWrite(
        @ToolParam(description = "A short category, for example 'Preferences', 'Home', or 'Project: Woodshed'") topic: String,
        @ToolParam(description = "A short title, 2 to 6 words") title: String,
        @ToolParam(description = "The note: 1 to 5 plain sentences of facts the user stated") content: String
    ): String {
        Log.d("KbTool", "kbWrite called: title=$title")
        if (!allowWrites) return "Notes are saved automatically by the scribe. Do not save notes yourself."
        if (proposalCount >= 2) return "You already proposed notes this reply. Do not propose more."
        if (title.isBlank() || content.isBlank()) return "A title and content are required."
        if (content.length > 1500) return "That note is too long. Shorten it to under 1500 characters and try again."
        proposalCount++
        return try {
            val decision = requestApproval(
                KbProposal(false, topic.trim().ifBlank { "General" }, title.trim(), content.trim())
            )
            if (!decision.approved) {
                onSources("write", listOf("declined: ${title.trim()}"))
                return "NOT SAVED. The user declined, so nothing was written. Tell the user plainly that you did not save it. Do not propose it again."
            }
            runBlocking(Dispatchers.IO) {
                val now = System.currentTimeMillis()
                dao.save(
                    KbEntryEntity(
                        id = UUID.randomUUID().toString(),
                        kbId = kbId,
                        topic = decision.topic.trim().ifBlank { "General" },
                        title = decision.title.trim(),
                        content = decision.content.trim(),
                        pinned = false,
                        createdAt = now,
                        updatedAt = now
                    )
                )
            }
            onSources("write", listOf("saved: ${decision.title.trim()}"))
            "Saved the note '${decision.title.trim()}'. Tell the user briefly that you saved it."
        } catch (t: Throwable) {
            Log.d("KbTool", "kbWrite error: ${t::class.java.simpleName}: ${t.message}")
            "Could not save the note: ${t.message}"
        }
    }

    @Tool(description = "Propose updating an EXISTING note, by its number in the most recent kbSearch results. Give the full updated text of the note, keeping the old facts that are still true. The user is shown a popup and may decline.")
    fun kbEdit(
        @ToolParam(description = "The note number from the kbSearch list, for example 1") number: Int,
        @ToolParam(description = "The complete new text of the note, 1 to 5 plain sentences") newContent: String
    ): String {
        Log.d("KbTool", "kbEdit called: number=$number")
        if (!allowWrites) return "Notes are saved automatically by the scribe. Do not save notes yourself."
        if (proposalCount >= 2) return "You already proposed notes this reply. Do not propose more."
        val entry = lastResults.getOrNull(number - 1)
            ?: return "No note with that number. Run kbSearch first."
        if (newContent.isBlank()) return "The new text cannot be empty."
        if (newContent.length > 1500) return "That note is too long. Shorten it to under 1500 characters and try again."
        proposalCount++
        return try {
            val decision = requestApproval(
                KbProposal(true, entry.topic, entry.title, newContent.trim(), entry.content)
            )
            if (!decision.approved) {
                onSources("write", listOf("declined edit: ${entry.title}"))
                return "NOT CHANGED. The user declined, so the note was not updated. Tell the user plainly that you did not change it. Do not propose it again."
            }
            runBlocking(Dispatchers.IO) {
                val current = dao.getById(entry.id, kbId)
                    ?: return@runBlocking "That note no longer exists."
                dao.save(
                    current.copy(
                        topic = decision.topic.trim().ifBlank { current.topic },
                        title = decision.title.trim().ifBlank { current.title },
                        content = decision.content.trim(),
                        updatedAt = System.currentTimeMillis()
                    )
                )
                onSources("write", listOf("updated: ${decision.title.trim()}"))
                "Updated the note '${decision.title.trim()}'. Tell the user briefly that you updated it."
            }
        } catch (t: Throwable) {
            Log.d("KbTool", "kbEdit error: ${t::class.java.simpleName}: ${t.message}")
            "Could not update the note: ${t.message}"
        }
    }
}