package com.dmgallery.campfire

object DmHistoryStripper {
    fun stripMessage(text: String): String {
        return DmReplyParser.parse(text).narration
    }

    fun trimToSentences(text: String, count: Int): String {
        val clean = text.trim()
        if (clean.isEmpty()) return ""
        var found = 0
        val sb = StringBuilder()
        for (i in clean.indices) {
            val ch = clean[i]
            sb.append(ch)
            if (ch == '.' || ch == '!' || ch == '?') {
                found++
                if (found >= count) break
            }
        }
        return sb.toString().trim()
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
