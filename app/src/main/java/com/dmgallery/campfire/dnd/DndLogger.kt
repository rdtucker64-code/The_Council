package com.dmgallery.campfire

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DndLogger {
    private var logFile: File? = null
    private val inMemoryLogs = mutableListOf<String>()

    fun init(context: Context) {
        logFile = File(context.filesDir, "dnd_debug.log")
        checkRollOver()
    }

    @Synchronized
    fun clearMemoryLogs() {
        inMemoryLogs.clear()
    }

    @Synchronized
    fun getMemoryLogs(tagFilter: String? = null): List<String> {
        return if (tagFilter == null) {
            inMemoryLogs.toList()
        } else {
            inMemoryLogs.filter { it.contains("[$tagFilter]") || it.contains(tagFilter) }
        }
    }

    @Synchronized
    fun logTag(tag: String, detail: String) {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val line = "[$time] [$tag] $detail"
        inMemoryLogs.add(line)
        if (inMemoryLogs.size > 3000) {
            inMemoryLogs.removeAt(0)
        }
        try {
            logFile?.appendText("$line\n")
        } catch (_: Throwable) {}
    }

    private fun checkRollOver() {
        val file = logFile ?: return
        if (file.exists() && file.length() > 1024 * 1024) {
            val oldFile = File(file.parentFile, "dnd_debug.old.log")
            if (oldFile.exists()) oldFile.delete()
            file.renameTo(oldFile)
        }
    }

    @Synchronized
    fun log(jobType: String, sizeValue: Int, settings: GenSettings?, initialText: String = "") {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val s = settings?.let { "T:${it.temperature} K:${it.topK} P:${it.topP} MaxTokens:${it.maxTokens}" } ?: "N/A"
        val sizeLabel = if (jobType == "DM_PLAY_START") "User turn size: $sizeValue chars" else "Prompt: $sizeValue chars"
        val msg = if (initialText.isNotBlank()) {
            "\n--- [$time] $jobType | $sizeLabel | Settings: $s ---\n$initialText\n\n"
        } else {
            "\n--- [$time] $jobType | $sizeLabel | Settings: $s ---\n"
        }
        inMemoryLogs.add(msg.trim())
        if (inMemoryLogs.size > 3000) {
            inMemoryLogs.removeAt(0)
        }
        val file = logFile ?: return
        checkRollOver()
        try {
            file.appendText(msg)
        } catch (_: Throwable) {}
    }

    @Synchronized
    fun append(text: String) {
        inMemoryLogs.add(text.trim())
        if (inMemoryLogs.size > 3000) {
            inMemoryLogs.removeAt(0)
        }
        try {
            logFile?.appendText(text)
        } catch (_: Throwable) {}
    }

    @Synchronized
    fun logEvent(event: String) {
        val line = "[EVENT: $event]"
        inMemoryLogs.add(line)
        if (inMemoryLogs.size > 3000) {
            inMemoryLogs.removeAt(0)
        }
        try {
            logFile?.appendText("\n$line\n")
        } catch (_: Throwable) {}
    }

    fun getLogFile(): File? = logFile
}
