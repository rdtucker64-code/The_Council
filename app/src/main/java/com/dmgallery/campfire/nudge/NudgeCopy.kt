package com.dmgallery.campfire.nudge

data class NudgeMessage(
    val title: String,
    val body: String
)

/**
 * Plain, templated text for all proactive nudges.
 * Never uses Gemma, streaks, guilt, fading, or "I miss you" language.
 */
object NudgeCopy {

    fun chess(): NudgeMessage = NudgeMessage(
        title = "Chess",
        body = "Chess: a game or a puzzle whenever you want one."
    )

    fun dnd(campaignName: String): NudgeMessage {
        val clean = cleanLabel(campaignName, 40, fallback = "Your campaign")
        return NudgeMessage(
            title = "D&D Campaign",
            body = "$clean is where you left it. Open it when you're ready."
        )
    }

    fun calendarEvent(eventTitle: String): NudgeMessage {
        val clean = cleanLabel(eventTitle, 40, fallback = "your event")
        return NudgeMessage(
            title = "Today",
            body = "Good luck with $clean today."
        )
    }

    fun projectReminder(projectName: String, note: String): NudgeMessage {
        val cleanName = cleanLabel(projectName, 40, fallback = "Project")
        val cleanNote = note.trim().replace(Regex("\\s+"), " ").take(80)
        val body = if (cleanNote.isNotEmpty()) {
            "$cleanName: $cleanNote"
        } else {
            "$cleanName is scheduled for now."
        }
        return NudgeMessage(
            title = cleanName,
            body = body
        )
    }

    fun freeDay(todoText: String): NudgeMessage {
        val cleanTodo = cleanLabel(todoText, 60, fallback = "a saved task")
        return NudgeMessage(
            title = "Open day",
            body = "Nothing on the calendar today. One option: $cleanTodo."
        )
    }

    private fun cleanLabel(raw: String, maxLen: Int, fallback: String): String {
        val normalized = raw.trim().replace(Regex("\\s+"), " ")
        if (normalized.isEmpty()) return fallback
        return if (normalized.length <= maxLen) normalized else normalized.take(maxLen - 1).trimEnd() + "…"
    }
}
