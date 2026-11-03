package com.dmgallery.campfire

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DndLogger {
    private var logFile: File? = null

    fun init(context: Context) {
        logFile = File(context.filesDir, "dnd_debug.log")
        checkRollOver()
    }

    private fun checkRollOver() {
        val file = logFile ?: return
        if (file.exists() && file.length() > 1024 * 1024) {
            val oldFile = File(file.parentFile, "dnd_debug.old.log")
            if (oldFile.exists()) oldFile.delete()
            file.renameTo(oldFile)
        }
    }

    fun log(jobType: String, promptSize: Int, settings: GenSettings?, initialText: String = "") {
        val file = logFile ?: return
        checkRollOver()
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val s = settings?.let { "T:${it.temperature} K:${it.topK} P:${it.topP} MaxTokens:${it.maxTokens}" } ?: "N/A"
        val msg = "\n--- [$time] $jobType | Prompt: $promptSize chars | Settings: $s ---\n$initialText"
        file.appendText(msg)
    }

    fun append(text: String) {
        logFile?.appendText(text)
    }

    fun logEvent(event: String) {
        logFile?.appendText("\n[EVENT: $event]\n")
    }

    fun getLogFile(): File? = logFile
}
