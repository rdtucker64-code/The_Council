package com.dmgallery.campfire

import android.util.Log
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import java.text.SimpleDateFormat
import java.util.Collections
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
    val isPlayProfile: Boolean = false,
    private val onNoteModified: (String) -> Unit = {},
    private val currentChatId: String = "",
    private val currentAttachmentPath: () -> String = { "" },
    private val relationDao: RelationDao? = null,
    private val onNoteRenamed: (String, String) -> Unit = { _, _ -> }
) : ToolSet {

    @Volatile
    private var lastResults: List<KbEntryEntity> = emptyList()
    val turnModifiedNotes: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

    fun clearTurnModifiedNotes() {
        turnModifiedNotes.clear()
    }

    init {
        Log.d("KbTool", "KbTools created: kb=$kbId")
    }

    companion object {
        private val writeLock = Any()
        val VALID_CATEGORIES = KbUtils.VALID_CATEGORIES

        fun upsertNote(
            dao: KbEntryDao,
            kbId: String,
            rawCategory: String,
            rawTitle: String,
            facts: String,
            extraData: Map<String, String> = emptyMap(),
            replacesText: String = ""
        ): Pair<Boolean, String> = synchronized(writeLock) {
            val cleanTitle = rawTitle.trim()
            if (cleanTitle.isBlank()) {
                return@synchronized false to "A title is required."
            }

            val cleanCategory = KbUtils.mapCategory(rawCategory)

            val allNotes = runBlocking(Dispatchers.IO) { dao.getAllForKb(kbId) }
            val existing = KbUtils.findBestMatchingNote(allNotes, cleanTitle, cleanCategory)

            // When a title matches an existing note in another category, keep the existing category
            val finalCategory = existing?.topic ?: cleanCategory

            val isProjectNote = finalCategory.equals("User Projects", ignoreCase = true)
            val rawOldBody = if (isProjectNote && existing != null && !KbUtils.isMarkdown(existing.content)) {
                KbUtils.formatProjectFactsAsMarkdown(existing.content)
            } else {
                existing?.content.orEmpty()
            }
            val oldBody = if (replacesText.isNotBlank() && rawOldBody.isNotBlank()) {
                KbUtils.removeReplacedLines(rawOldBody, replacesText)
            } else {
                rawOldBody
            }
            val newBody = if (isProjectNote) {
                KbUtils.formatProjectFactsAsMarkdown(facts)
            } else {
                facts
            }

            val cappedContent = KbUtils.mergeContent(oldBody, newBody, if (isProjectNote) 2400 else 1200)

            runBlocking(Dispatchers.IO) {
                KbNotes.saveFromText(
                    dao = dao,
                    kbId = kbId,
                    id = existing?.id,
                    kind = finalCategory,
                    title = existing?.title ?: cleanTitle,
                    content = cappedContent,
                    pinned = existing?.pinned ?: false,
                    topic = finalCategory,
                    extraData = extraData
                )
            }
            true to (existing?.title ?: cleanTitle)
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
                    .filter { it.length >= 2 && it !in KbUtils.STOP_WORDS }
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
                    if (i < 3) {
                        sb.append("${i + 1}. [${e.topic}] ${e.title}:\n${e.content.trim()}\n")
                    } else {
                        val preview = e.content.take(150).replace("\n", " ")
                        sb.append("${i + 1}. [${e.topic}] ${e.title}: $preview\n")
                    }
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
        @ToolParam(description = "Category: User Info, User Projects, User Vehicles, User Home, User Tools, User Preferences, Chess, To Do, People, Decisions") category: String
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

    @Tool(description = "Read a saved note in full by its title. Use when the user asks about a specific project, goal, or topic.")
    fun kbReadNote(
        @ToolParam(description = "Exact or partial title of the note to read, for example 'Project Campfire' or 'User Info'") title: String
    ): String {
        val clean = title.trim()
        if (clean.isBlank()) return "Note title cannot be blank."
        Log.d("KbTool", "kbReadNote called: title=$clean kb=$kbId")
        return runBlocking(Dispatchers.IO) {
            try {
                val all = dao.getAllForKb(kbId)
                val entry = KbUtils.findExistingNote(all, clean)
                    ?: all.firstOrNull { it.title.contains(clean, ignoreCase = true) }
                    ?: return@runBlocking "No note found matching '$clean'. Use kbSearch to find notes by keyword."

                if (isPlayProfile && entry.topic.startsWith("DM Only", ignoreCase = true)) {
                    return@runBlocking "Note not accessible."
                }
                onSources("read", listOf(entry.title))
                val date = SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(entry.updatedAt))
                "=== ${entry.title} [${entry.topic}] (updated $date) ===\n${entry.content}"
            } catch (t: Throwable) {
                Log.d("KbTool", "kbReadNote error: ${t.message}")
                "Could not read note: ${t.message}"
            }
        }
    }

    @Tool(description = "Create or replace a reference note, project document, or goal tracker in Markdown format when the user asks to save a note.")
    fun kbSaveNote(
        @ToolParam(description = "Descriptive title for the note, for example 'Joel House Build' or 'Kitchen Remodel'") title: String,
        @ToolParam(description = "Category: User Info, User Projects, User Vehicles, User Home, User Tools, User Preferences, Chess, To Do, People, Decisions") category: String,
        @ToolParam(description = "Full note content formatted in Markdown (using headings ##, bullet points -, checklists - [ ], etc.)") content: String
    ): String {
        if (!allowWrites) return "Note creation is disabled in this profile."
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) return "A title is required to save a note."
        val cleanCategory = KbUtils.mapCategory(category)
        Log.d("KbTool", "kbSaveNote: title=$cleanTitle category=$cleanCategory kb=$kbId")
        return runBlocking(Dispatchers.IO) {
            try {
                val all = dao.getAllForKb(kbId)
                val existing = KbUtils.findExistingNote(all, cleanTitle)
                val finalCategory = existing?.topic ?: cleanCategory
                val finalTitle = existing?.title ?: cleanTitle
                val normalizedContent = if (finalCategory.equals("User Projects", ignoreCase = true) && !KbUtils.isMarkdown(content)) {
                    KbUtils.applySectionPatches(
                        existingContent = "",
                        patches = listOf(KbUtils.SectionPatch("Overview", "add", content.lines())),
                        category = finalCategory
                    )
                } else {
                    content.trim()
                }
                val finalContent = if (existing != null) {
                    if (finalCategory.equals("User Projects", ignoreCase = true) || existing.content.contains("## ")) {
                        KbUtils.applySectionPatches(
                            existingContent = existing.content,
                            patches = listOf(KbUtils.SectionPatch("Progress", "add", normalizedContent.lines())),
                            category = finalCategory
                        )
                    } else {
                        KbUtils.mergeMarkdownContent(existing.content, normalizedContent)
                    }
                } else {
                    normalizedContent
                }
                val extra = buildMap {
                    if (currentChatId.isNotBlank()) put("chatId", currentChatId)
                    val img = currentAttachmentPath()
                    if (img.isNotBlank()) put("imagePath", img)
                    if (existing == null) put("titleSource", "user")
                }

                KbNotes.saveFromText(
                    dao = dao,
                    kbId = kbId,
                    id = existing?.id,
                    kind = finalCategory,
                    title = finalTitle,
                    content = finalContent,
                    pinned = existing?.pinned ?: false,
                    topic = finalCategory,
                    extraData = extra
                )
                turnModifiedNotes.add(finalTitle)
                onNoteModified(finalTitle)
                onSources("save", listOf(finalTitle))
                "Saved note '$finalTitle' under [$finalCategory]."
            } catch (t: Throwable) {
                Log.d("KbTool", "kbSaveNote error: ${t.message}")
                "Could not save note: ${t.message}"
            }
        }
    }

    @Tool(description = "Add or update details in a specific section of an existing note when the user asks to update a note or save specific project information.")
    fun kbEditNote(
        @ToolParam(description = "Title of the existing note to update") title: String,
        @ToolParam(description = "Section name: 'Overview', 'Progress', 'Specs & Decisions', 'Next Steps', or 'Open Questions'") section: String,
        @ToolParam(description = "Bullet lines or details to add to that section") contentToAppendOrUpdate: String
    ): String {
        if (!allowWrites) return "Note editing is disabled in this profile."
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) return "A title is required to edit a note."
        Log.d("KbTool", "kbEditNote: title=$cleanTitle section=$section kb=$kbId")
        return runBlocking(Dispatchers.IO) {
            try {
                val all = dao.getAllForKb(kbId)
                val existing = KbUtils.findExistingNote(all, cleanTitle)
                    ?: all.firstOrNull { it.title.contains(cleanTitle, ignoreCase = true) }
                if (existing == null) {
                    val structured = KbUtils.applySectionPatches(
                        existingContent = "",
                        patches = listOf(KbUtils.SectionPatch(section.ifBlank { "Overview" }, "add", contentToAppendOrUpdate.lines())),
                        category = "User Projects"
                    )
                    return@runBlocking kbSaveNote(cleanTitle, "User Projects", structured)
                }

                val merged = if (existing.topic.equals("User Projects", ignoreCase = true) || existing.content.contains("## ")) {
                    KbUtils.applySectionPatches(
                        existingContent = existing.content,
                        patches = listOf(KbUtils.SectionPatch(section.ifBlank { "Progress" }, "add", contentToAppendOrUpdate.lines())),
                        category = existing.topic
                    )
                } else {
                    KbUtils.mergeMarkdownContent(existing.content, contentToAppendOrUpdate.trim())
                }
                val extra = buildMap {
                    if (currentChatId.isNotBlank()) put("chatId", currentChatId)
                    val img = currentAttachmentPath()
                    if (img.isNotBlank()) put("imagePath", img)
                }
                KbNotes.saveFromText(
                    dao = dao,
                    kbId = kbId,
                    id = existing.id,
                    kind = existing.topic,
                    title = existing.title,
                    content = merged,
                    pinned = existing.pinned,
                    topic = existing.topic,
                    extraData = extra
                )
                turnModifiedNotes.add(existing.title)
                onNoteModified(existing.title)
                onSources("save", listOf(existing.title))
                "Updated note '${existing.title}' [${existing.topic}]."
            } catch (t: Throwable) {
                Log.d("KbTool", "kbEditNote error: ${t.message}")
                "Could not edit note: ${t.message}"
            }
        }
    }

    @Tool(description = "Rename an existing note's title and optionally change its category when the user asks to change or rename a note.")
    fun kbRenameNote(
        @ToolParam(description = "Current title of the note to rename") currentTitle: String,
        @ToolParam(description = "New descriptive title for the note") newTitle: String,
        @ToolParam(description = "Optional category (leave empty to keep current category)") category: String
    ): String {
        if (!allowWrites) return "Note renaming is disabled in this profile."
        val cleanCurrent = currentTitle.trim()
        val cleanNew = newTitle.trim()
        if (cleanCurrent.isBlank() || cleanNew.isBlank()) return "Both currentTitle and newTitle are required."
        Log.d("KbTool", "kbRenameNote: '$cleanCurrent' -> '$cleanNew' category='$category'")
        return runBlocking(Dispatchers.IO) {
            try {
                val all = dao.getAllForKb(kbId)
                val existing = KbUtils.findExistingNote(all, cleanCurrent)
                    ?: all.firstOrNull { it.title.contains(cleanCurrent, ignoreCase = true) }
                    ?: return@runBlocking "No note found matching '$cleanCurrent'."

                val targetCat = if (category.isNotBlank()) KbUtils.mapCategory(category) else existing.topic
                val updated = KbNotes.renameEntry(
                    dao = dao,
                    relationDao = relationDao,
                    kbId = kbId,
                    entry = existing,
                    newTitle = cleanNew,
                    newTopic = targetCat,
                    titleSource = "user"
                )
                turnModifiedNotes.add(updated.title)
                onNoteRenamed(existing.title, updated.title)
                onNoteModified(updated.title)
                onSources("save", listOf(updated.title))
                "Renamed note '${existing.title}' to '${updated.title}' [${updated.topic}]."
            } catch (t: Throwable) {
                Log.d("KbTool", "kbRenameNote error: ${t.message}")
                "Could not rename note: ${t.message}"
            }
        }
    }
}
