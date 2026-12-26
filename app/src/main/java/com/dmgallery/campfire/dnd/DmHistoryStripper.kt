package com.dmgallery.campfire

object DmHistoryStripper {
    private val SENTENCE_BOUNDARY_REGEX = Regex("(?<=[.!?])\\s+(?=[A-Z\"'])")

    private val NUMBERED_CHOICE_LINE_REGEX = Regex("^\\s*\\d+[.)]\\s+.*")

    fun stripMessage(text: String): String {
        val parsed = DmReplyParser.parse(text).narration
        return parsed.lines()
            .filterNot { NUMBERED_CHOICE_LINE_REGEX.matches(it) }
            .joinToString("\n")
            .trim()
    }

    fun trimToSentences(text: String, count: Int): String {
        val clean = text.trim()
        if (clean.isEmpty() || count <= 0) return ""
        val parts = clean.split(SENTENCE_BOUNDARY_REGEX)
        if (parts.size <= count) return clean
        return parts.take(count).joinToString(" ").trim()
    }

    fun prepareHistory(messages: List<MessageEntity>, forSummarizer: Boolean = false): List<MessageEntity> {
        val result = mutableListOf<MessageEntity>()
        val lastIdx = messages.lastIndex
        val isLastDm = messages.isNotEmpty() && !messages.last().fromUser

        val systemRolls = messages.filter { it.text.startsWith("[ROLL]") || it.text.startsWith("[COMBAT]") }
        val recentRollIds = systemRolls.takeLast(4).map { it.id }.toSet()

        var hasMergedOldRolls = false

        val dmMessages = messages.filter { !it.fromUser && !it.text.startsWith("[ROLL]") && !it.text.startsWith("[COMBAT]") }
        val recentDmIds = dmMessages.takeLast(DndConfig.FULL_HISTORY_DM_TURNS).map { it.id }.toSet()

        for (i in messages.indices) {
            val msg = messages[i]
            val isSystemRoll = msg.text.startsWith("[ROLL]") || msg.text.startsWith("[COMBAT]")

            if (isSystemRoll && !recentRollIds.contains(msg.id)) {
                if (!hasMergedOldRolls && !forSummarizer) {
                    result.add(msg.copy(text = "[Earlier rolls & combat in scene resolved]"))
                    hasMergedOldRolls = true
                }
                continue
            }

            if (msg.fromUser) {
                result.add(msg)
            } else {
                val isUnansweredDm = (i == lastIdx) && isLastDm && !forSummarizer
                if (isUnansweredDm) {
                    result.add(msg)
                } else {
                    val strippedText = stripMessage(msg.text)
                    val isRecentDm = recentDmIds.contains(msg.id)
                    val finalText = if (isRecentDm || forSummarizer) {
                        strippedText
                    } else {
                        trimToSentences(strippedText, 2)
                    }
                    result.add(msg.copy(text = finalText))
                }
            }
        }
        return result
    }
}
