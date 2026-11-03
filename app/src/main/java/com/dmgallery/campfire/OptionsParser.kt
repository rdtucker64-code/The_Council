package com.dmgallery.campfire

data class ParsedOptions(
    val body: String,
    val options: List<String>
)

object OptionsParser {
    // Matches option lines with numeric or letter markers (1-12, A-Z, a-z)
    // Supports prefixes like "-", "*", "Option " and bold markers like "**1.**", "**1)**"
    // Accepts delimiters '.', ')', ':', and ' - '
    private val OPTION_REGEX = Regex(
        "^(?:[-*]\\s+)?(?i:\\*\\*)?(?:Option\\s+)?([1-9]|1[0-2]|[A-Za-z])(?i:\\*\\*)?(?:\\s*-\\s*|[.:)])\\s*(.*)$",
        RegexOption.IGNORE_CASE
    )

    fun parse(text: String): ParsedOptions? {
        val trimmedText = text.trimEnd()
        if (trimmedText.isBlank()) return null

        val lines = trimmedText.lines()
        val lastLineIndex = lines.indexOfLast { it.isNotBlank() }
        if (lastLineIndex < 0) return null

        val candidateLines = mutableListOf<Pair<Int, String>>()
        var curr = lastLineIndex
        var blankCount = 0

        while (curr >= 0) {
            val line = lines[curr]
            if (line.isBlank()) {
                blankCount++
                if (blankCount > 1) {
                    // More than one blank line between items -> stop collecting
                    break
                }
                curr--
                continue
            }

            val trimmedLine = line.trim()
            val match = OPTION_REGEX.find(trimmedLine)
            if (match == null) {
                // Non-option line reached
                break
            }

            candidateLines.add(0, curr to trimmedLine)
            blankCount = 0
            curr--
        }

        if (candidateLines.size !in 2..5) return null

        val parsedItems = mutableListOf<Pair<Int, String>>()
        var markerType: MarkerType? = null

        for ((_, lineText) in candidateLines) {
            val parsed = parseSingleOptionLine(lineText) ?: return null

            if (markerType == null) {
                markerType = parsed.type
            } else if (markerType != parsed.type) {
                // Mixed marker types -> invalid
                return null
            }

            if (parsed.text.isEmpty() || parsed.text.length > 160) return null

            parsedItems.add(parsed.seq to parsed.text)
        }

        // Verify sequential starting from 1/A
        for (i in parsedItems.indices) {
            val expectedSeq = i + 1
            if (parsedItems[i].first != expectedSeq) {
                return null
            }
        }

        val firstOptionLineIndex = candidateLines.first().first
        val bodyLines = lines.subList(0, firstOptionLineIndex)
        val body = bodyLines.joinToString("\n").trimEnd()
        val options = parsedItems.map { it.second }

        return ParsedOptions(body = body, options = options)
    }

    private enum class MarkerType { NUMBER, UPPER_LETTER, LOWER_LETTER }

    private data class SingleParsedOption(val type: MarkerType, val seq: Int, val text: String)

    private fun parseSingleOptionLine(line: String): SingleParsedOption? {
        val match = OPTION_REGEX.find(line.trim()) ?: return null

        val markerRaw = match.groupValues[1]
        val rawContent = match.groupValues[2]

        val cleanContent = rawContent
            .replace("**", "")
            .replace("*", "")
            .replace("_", "")
            .trim()

        val (type, seq) = when {
            markerRaw.toIntOrNull() != null -> {
                MarkerType.NUMBER to markerRaw.toInt()
            }
            markerRaw.length == 1 && markerRaw[0] in 'A'..'Z' -> {
                MarkerType.UPPER_LETTER to (markerRaw[0] - 'A' + 1)
            }
            markerRaw.length == 1 && markerRaw[0] in 'a'..'z' -> {
                MarkerType.LOWER_LETTER to (markerRaw[0] - 'a' + 1)
            }
            else -> return null
        }

        return SingleParsedOption(type, seq, cleanContent)
    }
}
