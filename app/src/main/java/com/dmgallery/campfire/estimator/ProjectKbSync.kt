package com.dmgallery.campfire.estimator

import android.content.Context
import android.util.Log
import com.dmgallery.campfire.GENERAL_KB_ID
import com.dmgallery.campfire.ChatDatabase
import com.dmgallery.campfire.KbEntryEntity
import com.dmgallery.campfire.estimator.pdf.EstimatePdfGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID

object ProjectKbSync {

    private const val TAG = "ProjectKbSync"
    const val TOPIC_PROJECTS = "User Projects"

    suspend fun syncProject(
        context: Context,
        database: ChatDatabase,
        projectId: String
    ): KbEntryEntity? = withContext(Dispatchers.IO) {
        try {
            val projectDao = database.projectDao()
            val estimateDao = database.estimateDao()
            val lineDao = database.estimateLineDao()
            val feeDao = database.estimateFeeDao()
            val scopeDao = database.scopeItemDao()
            val kbEntryDao = database.kbEntryDao()

            val project = projectDao.get(projectId) ?: run {
                Log.w(TAG, "Project not found for id: $projectId")
                return@withContext null
            }

            val estimates = estimateDao.observeForProject(projectId).firstOrNull().orEmpty()
            val activeEstimate = estimates.firstOrNull { it.status == EstimateStatus.APPROVED }
                ?: estimates.firstOrNull()

            val pdfPath = resolveOrGeneratePdf(context, project, activeEstimate, lineDao, feeDao, scopeDao)

            val allNotes = kbEntryDao.getAllForKb(GENERAL_KB_ID)
            val existing = allNotes.firstOrNull { note ->
                val matchesTopic = note.topic.equals(TOPIC_PROJECTS, ignoreCase = true)
                val matchesTitle = note.title.equals(project.name.trim(), ignoreCase = true)
                if (matchesTopic && matchesTitle) return@firstOrNull true

                if (note.data.isNotBlank()) {
                    runCatching {
                        val json = JSONObject(note.data)
                        json.optString("projectId") == projectId
                    }.getOrDefault(false)
                } else false
            }

            val existingDiscussion = extractExistingDiscussion(existing?.content.orEmpty())

            val content = buildNoteContent(
                brief = project.brief,
                status = project.status,
                clientName = project.clientName,
                address = project.address,
                quotedTotal = project.quotedTotal,
                pdfPath = pdfPath,
                extraDiscussion = existingDiscussion
            )

            val dataJson = JSONObject().apply {
                put("projectId", project.id)
                if (activeEstimate != null) put("estimateId", activeEstimate.id)
                if (pdfPath.isNotBlank()) put("pdfPath", pdfPath)
            }.toString()

            val now = System.currentTimeMillis()
            val entry = KbEntryEntity(
                id = existing?.id ?: UUID.randomUUID().toString(),
                kbId = GENERAL_KB_ID,
                topic = TOPIC_PROJECTS,
                title = project.name.trim(),
                content = content,
                pinned = existing?.pinned ?: false,
                data = dataJson,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now
            )

            kbEntryDao.save(entry)
            Log.d(TAG, "Synced project '${project.name}' into Knowledge Base (id=${entry.id})")
            entry
        } catch (t: Throwable) {
            Log.e(TAG, "Error syncing project $projectId to KB: ${t.message}", t)
            null
        }
    }

    suspend fun syncAllProjects(
        context: Context,
        database: ChatDatabase
    ) = withContext(Dispatchers.IO) {
        try {
            val projects = database.projectDao().getProjectsSync()
            Log.d(TAG, "Syncing all projects to KB (${projects.size} projects)")
            for (p in projects) {
                syncProject(context, database, p.id)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Error during syncAllProjects: ${t.message}", t)
        }
    }

    suspend fun removeProjectNote(
        database: ChatDatabase,
        projectName: String
    ) = withContext(Dispatchers.IO) {
        try {
            val kbEntryDao = database.kbEntryDao()
            val allNotes = kbEntryDao.getAllForKb(GENERAL_KB_ID)
            val match = allNotes.firstOrNull {
                it.topic.equals(TOPIC_PROJECTS, ignoreCase = true) &&
                        it.title.equals(projectName.trim(), ignoreCase = true)
            }
            if (match != null) {
                kbEntryDao.delete(match.id, GENERAL_KB_ID)
                Log.d(TAG, "Deleted KB note for project '$projectName'")
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Error deleting project note '$projectName': ${t.message}", t)
        }
    }

    private suspend fun resolveOrGeneratePdf(
        context: Context,
        project: ProjectEntity,
        estimate: EstimateEntity?,
        lineDao: EstimateLineDao,
        feeDao: EstimateFeeDao,
        scopeDao: ScopeItemDao
    ): String {
        try {
            val outputDir = File(context.filesDir, "estimates")
            if (outputDir.exists()) {
                val sanitizedProject = project.name.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(20)
                val existingPdf = outputDir.listFiles { _, name ->
                    name.startsWith("Estimate_${sanitizedProject}_") && name.endsWith(".pdf")
                }?.maxByOrNull { it.lastModified() }

                if (existingPdf != null && existingPdf.exists() && existingPdf.length() > 0) {
                    return existingPdf.absolutePath
                }
            }

            if (estimate != null) {
                val lines = lineDao.getForEstimate(estimate.id)
                val fees = feeDao.getForEstimate(estimate.id)
                val scopeItems = scopeDao.getForProject(project.id)
                val generatedFile = EstimatePdfGenerator(context).generate(
                    project = project,
                    estimate = estimate,
                    lines = lines,
                    fees = fees,
                    scopeItems = scopeItems
                )
                if (generatedFile.exists()) {
                    return generatedFile.absolutePath
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not resolve/generate PDF for project '${project.name}': ${e.message}")
        }
        return ""
    }

    fun buildNoteContent(
        brief: String,
        status: String,
        clientName: String,
        address: String,
        quotedTotal: Double,
        pdfPath: String,
        extraDiscussion: String = ""
    ): String {
        val sb = StringBuilder()

        sb.append("### Project Brief\n")
        sb.append(if (brief.isNotBlank()) brief.trim() else "No brief provided.")
        sb.append("\n\n")

        sb.append("### Estimate Summary\n")
        val displayStatus = status.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        sb.append("- **Status**: ").append(displayStatus).append("\n")
        if (clientName.isNotBlank()) {
            sb.append("- **Client**: ").append(clientName.trim())
            if (address.isNotBlank()) sb.append(" (").append(address.trim()).append(")")
            sb.append("\n")
        } else if (address.isNotBlank()) {
            sb.append("- **Address**: ").append(address.trim()).append("\n")
        }
        sb.append("- **Quoted Total**: ").append(Money.fmt(quotedTotal)).append("\n")
        if (pdfPath.isNotBlank()) {
            sb.append("- **Estimate PDF**: ").append(pdfPath.trim()).append("\n")
        }

        if (extraDiscussion.isNotBlank()) {
            sb.append("\n### Discussion Notes\n")
            sb.append(extraDiscussion.trim())
            sb.append("\n")
        }

        return sb.toString().trim()
    }

    fun extractExistingDiscussion(existingContent: String): String {
        if (existingContent.isBlank()) return ""
        val discussionMarker = "### Discussion Notes"
        if (existingContent.contains(discussionMarker)) {
            return existingContent.substringAfter(discussionMarker).trim()
        }

        // Check if there are user-appended notes or lines after the Estimate Summary block
        val lines = existingContent.lines()
        val discussionLines = mutableListOf<String>()
        var foundSummary = false
        var insideDiscussion = false

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("### Estimate Summary")) {
                foundSummary = true
                continue
            }
            if (foundSummary) {
                if (trimmed.startsWith("- **") || trimmed.isBlank()) {
                    continue
                }
                // Once we hit lines that are not part of the standard summary bullets, capture them
                insideDiscussion = true
            }
            if (insideDiscussion) {
                discussionLines.add(line)
            }
        }

        return discussionLines.joinToString("\n").trim()
    }
}
