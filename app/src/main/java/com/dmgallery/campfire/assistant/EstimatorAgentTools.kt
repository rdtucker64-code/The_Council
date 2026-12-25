package com.dmgallery.campfire.assistant

import android.content.Context
import android.content.Intent
import com.dmgallery.campfire.DatabaseProvider
import com.dmgallery.campfire.MainActivity
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.runBlocking

/**
 * First real phone-agent tool: strictly read/launch access to the Cost Estimator.
 *
 * Boundary (by design):
 * - CAN open New Estimate with a prefilled brief for Ryan to inspect and run.
 * - CAN open an existing estimate/project for Ryan to review.
 * - CANNOT approve scope, commit cost calculations, export PDFs, or send customer copies.
 */
class EstimatorAgentTools(
    private val context: Context,
    private val onSources: (String) -> Unit = {},
    private val findProjectId: (query: String) -> Pair<String, String>? = { query ->
        defaultFindProject(context, query)
    },
    private val launchMainActivity: (action: String, extras: Map<String, String>) -> Unit = { action, extras ->
        val intent = Intent(context, MainActivity::class.java).apply {
            putExtra(EXTRA_AGENT_ACTION, action)
            extras.forEach { (k, v) -> putExtra(k, v) }
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        context.startActivity(intent)
    }
) : ToolSet {

    @Tool(
        description = "Open the Cost Estimator New Estimate screen with a prefilled job brief for the user to review and run. " +
            "Does NOT approve scope or send anything to a customer."
    )
    fun startEstimatorBrief(
        @ToolParam(description = "Short project title or label, e.g. 'Back porch redeck'") projectName: String,
        @ToolParam(description = "Plain-English job description/brief to prefill") brief: String
    ): String {
        val cleanBrief = brief.trim()
        val cleanName = projectName.trim()
        if (cleanBrief.isBlank()) {
            return "Need a short job description before I can start an estimate brief."
        }
        val combinedBrief = if (cleanName.isNotBlank() && !cleanBrief.contains(cleanName, ignoreCase = true)) {
            "$cleanName: $cleanBrief"
        } else {
            cleanBrief
        }
        return try {
            launchMainActivity(
                ACTION_ESTIMATOR_NEW_BRIEF,
                mapOf(
                    EXTRA_ESTIMATOR_BRIEF to combinedBrief,
                    EXTRA_ESTIMATOR_PROJECT_NAME to cleanName
                )
            )
            onSources("Estimator: opened new brief")
            "Opened the Cost Estimator with your draft brief prefilled. Nothing is approved or sent — review it and tap Generate when ready."
        } catch (t: Throwable) {
            AssistantErrorMapper.toUserSafeMessage(t, "Could not open the Cost Estimator right now.")
        }
    }

    @Tool(
        description = "Open an existing estimate/project in the Cost Estimator for user review. " +
            "Does NOT approve scope, modify totals, or send anything to a customer."
    )
    fun openEstimateReview(
        @ToolParam(description = "Project name or keyword to find, or empty to open the Estimator home screen") projectQuery: String
    ): String {
        val query = projectQuery.trim()
        return try {
            val match = if (query.isNotBlank()) findProjectId(query) else null
            if (match != null) {
                val (id, name) = match
                launchMainActivity(
                    ACTION_ESTIMATOR_OPEN_REVIEW,
                    mapOf(EXTRA_PROJECT_ID to id)
                )
                onSources("Estimator: opened '$name'")
                "Opened estimate '$name' for review. Nothing has been approved or sent."
            } else {
                launchMainActivity(ACTION_ESTIMATOR_OPEN_REVIEW, emptyMap())
                onSources("Estimator: opened projects")
                if (query.isNotBlank()) {
                    "I didn't find an estimate matching '$query', so I opened the Cost Estimator for you to pick one."
                } else {
                    "Opened the Cost Estimator for review."
                }
            }
        } catch (t: Throwable) {
            AssistantErrorMapper.toUserSafeMessage(t, "Could not open the Cost Estimator right now.")
        }
    }

    companion object {
        const val EXTRA_AGENT_ACTION = "com.dmgallery.campfire.EXTRA_AGENT_ACTION"
        const val ACTION_ESTIMATOR_NEW_BRIEF = "estimator_new_brief"
        const val ACTION_ESTIMATOR_OPEN_REVIEW = "estimator_open_review"
        const val EXTRA_ESTIMATOR_BRIEF = "com.dmgallery.campfire.EXTRA_ESTIMATOR_BRIEF"
        const val EXTRA_ESTIMATOR_PROJECT_NAME = "com.dmgallery.campfire.EXTRA_ESTIMATOR_PROJECT_NAME"
        const val EXTRA_PROJECT_ID = "com.dmgallery.campfire.EXTRA_PROJECT_ID"

        private fun defaultFindProject(context: Context, query: String): Pair<String, String>? {
            return runBlocking {
                val projects = DatabaseProvider.get(context).projectDao().observeAll().firstOrNull().orEmpty()
                val match = projects.firstOrNull { it.name.contains(query, ignoreCase = true) }
                    ?: projects.firstOrNull { it.clientName.contains(query, ignoreCase = true) }
                match?.let { it.id to it.name }
            }
        }
    }
}
