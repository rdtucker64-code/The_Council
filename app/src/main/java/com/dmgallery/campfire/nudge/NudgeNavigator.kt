package com.dmgallery.campfire.nudge

import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

sealed interface NudgeDestination {
    data object Chess : NudgeDestination
    data class DndCampaign(val campaignId: String) : NudgeDestination
    data class Project(val projectId: String) : NudgeDestination
    data object Todos : NudgeDestination
    data object Brief : NudgeDestination

    companion object {
        const val EXTRA_DEST = "com.dmgallery.campfire.EXTRA_NUDGE_DEST"
        const val EXTRA_SOURCE_KEY = "com.dmgallery.campfire.EXTRA_NUDGE_SOURCE_KEY"
        const val EXTRA_NUDGE_TYPE = "com.dmgallery.campfire.EXTRA_NUDGE_TYPE"

        fun encode(dest: NudgeDestination): String = when (dest) {
            Chess -> "CHESS"
            is DndCampaign -> "DND_CAMPAIGN:${dest.campaignId}"
            is Project -> "PROJECT:${dest.projectId}"
            Todos -> "TODO"
            Brief -> "BRIEF"
        }

        fun decode(raw: String?): NudgeDestination? {
            if (raw.isNullOrBlank()) return null
            return when {
                raw == "CHESS" -> Chess
                raw == "TODO" -> Todos
                raw == "BRIEF" -> Brief
                raw.startsWith("DND_CAMPAIGN:") -> {
                    val id = raw.removePrefix("DND_CAMPAIGN:")
                    if (id.isNotBlank()) DndCampaign(id) else null
                }
                raw.startsWith("PROJECT:") -> {
                    val id = raw.removePrefix("PROJECT:")
                    if (id.isNotBlank()) Project(id) else null
                }
                else -> null
            }
        }
    }
}

object NudgeNavigator {
    var pending by mutableStateOf<NudgeDestination?>(null)
        private set

    fun handleIntent(intent: Intent?): Pair<String?, String?> {
        if (intent == null) return null to null
        val destRaw = intent.getStringExtra(NudgeDestination.EXTRA_DEST)
        val decoded = NudgeDestination.decode(destRaw)
        if (decoded != null) {
            pending = decoded
        }
        val key = intent.getStringExtra(NudgeDestination.EXTRA_SOURCE_KEY)
        val type = intent.getStringExtra(NudgeDestination.EXTRA_NUDGE_TYPE)
        intent.removeExtra(NudgeDestination.EXTRA_DEST)
        intent.removeExtra(NudgeDestination.EXTRA_SOURCE_KEY)
        intent.removeExtra(NudgeDestination.EXTRA_NUDGE_TYPE)
        return key to type
    }

    fun consume(): NudgeDestination? {
        val current = pending
        pending = null
        return current
    }
}
