package com.dmgallery.campfire.coding

import java.io.File

/**
 * Turns raw failures into small, targeted hints so the model edits one spot instead of
 * re-reading and rewriting the whole file.
 */
object CodingFeedback {

    // Matches the LAST   File "scripts/x.py", line 12   in a Python traceback
    private val TRACE_LINE = Regex("""File "([^"]+)", line (\d+)""")

    /** Numbered lines around the failing line, or null if the traceback has no workspace frame. */
    fun errorSnippet(sandbox: TermuxSandbox, stderr: String, radius: Int = 4): String? {
        val hit = TRACE_LINE.findAll(stderr).lastOrNull { m ->
            runCatching { sandbox.resolveWorkspacePath(m.groupValues[1]).isFile }.getOrDefault(false)
        } ?: return null
        val rel = hit.groupValues[1]
        val lineNo = hit.groupValues[2].toInt()
        return snippet(sandbox.resolveWorkspacePath(rel), rel, lineNo, radius)
    }

    fun snippet(file: File, rel: String, lineNo: Int, radius: Int = 4): String {
        val lines = file.readLines()
        val from = (lineNo - radius).coerceAtLeast(1)
        val to = (lineNo + radius).coerceAtMost(lines.size)
        return buildString {
            appendLine("Code around the error ($rel):")
            for (n in from..to) {
                appendLine("${if (n == lineNo) ">>" else "  "} $n | ${lines[n - 1]}")
            }
            append("Fix ONLY this spot with edit_sandbox_file(file_path, target_text, replacement_text). " +
                    "Do NOT rewrite or re-print the whole file.")
        }
    }

    /** Format static-check findings for the write tool's result. */
    fun staticCheckReport(rel: String, problems: List<String>): String =
        if (problems.isEmpty()) "" else
            "\n\nSTATIC CHECK FOUND PROBLEMS in $rel (fix before running):\n" +
                    problems.joinToString("\n") { "- $it" } +
                    "\nUse read_sandbox_file with a small line range, then edit_sandbox_file on just those lines."
}
