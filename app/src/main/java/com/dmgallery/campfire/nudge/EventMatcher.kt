package com.dmgallery.campfire.nudge

object EventMatcher {
    val DEFAULT_KEYWORDS = listOf(
        "interview",
        "exam",
        "test",
        "presentation",
        "pitch",
        "meeting",
        "appointment",
        "review",
        "recital",
        "deadline"
    )

    fun matches(
        title: String,
        keywords: List<String>,
        calendarId: Long,
        enabledCalendarIds: Set<Long>?
    ): Boolean {
        if (enabledCalendarIds != null && calendarId !in enabledCalendarIds) {
            return false
        }
        if (title.isBlank() || keywords.isEmpty()) return false
        val lower = title.lowercase()
        return keywords.any { kw ->
            val trimmed = kw.trim().lowercase()
            if (trimmed.isEmpty()) return@any false
            val regex = Regex("\\b${Regex.escape(trimmed)}\\b")
            regex.containsMatchIn(lower)
        }
    }

    fun parseKeywords(raw: String): List<String> {
        return raw.split(",", "\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }
}
