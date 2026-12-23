package com.dmgallery.campfire.nudge

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.dmgallery.campfire.LlmEngineManager
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant

/**
 * Debug-only Phase 0 spike worker to verify whether Backend.GPU() initializes and
 * generates tokens inside a WorkManager background job without crashing.
 */
class GpuProbeWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val logFile = File(applicationContext.filesDir, "gpu_probe.log")
        val modelFile = LlmEngineManager.resolveModelFile(applicationContext)
        if (!modelFile.exists() || modelFile.length() == 0L) {
            logFile.appendText("${Instant.now()} | SKIP | No model file found\n")
            return@withContext Result.success()
        }

        val gpuLine = probeBackend(modelFile.absolutePath, Backend.GPU(), "GPU")
        logFile.appendText(gpuLine + "\n")
        val cpuLine = probeBackend(modelFile.absolutePath, Backend.CPU(), "CPU")
        logFile.appendText(cpuLine + "\n")
        Result.success()
    }

    private fun probeBackend(modelPath: String, backend: Backend, label: String): String {
        val t0 = System.currentTimeMillis()
        var eng: com.google.ai.edge.litertlm.Engine? = null
        var conv: Conversation? = null
        return try {
            eng = LlmEngineManager.tryCreateEngineWithBackend(applicationContext, modelPath, backend, ctxSize = 1024)
            if (eng == null) {
                return "${Instant.now()} | $label | INIT_FAILED | ${System.currentTimeMillis() - t0}ms"
            }
            val initMs = System.currentTimeMillis() - t0
            conv = eng.createConversation(
                ConversationConfig(
                    thinkingConfig = ThinkingConfig(enableThinking = false),
                    samplerConfig = SamplerConfig(topK = 10, topP = 0.8, temperature = 0.2),
                    maxOutputToken = 64
                )
            )
            val tGen0 = System.currentTimeMillis()
            val sb = StringBuilder()
            kotlinx.coroutines.runBlocking {
                conv.sendMessageStream(Contents.of("Reply with one short sentence about rain.")).collect {
                    sb.append(it.toString())
                }
            }
            val genMs = System.currentTimeMillis() - tGen0
            "${Instant.now()} | $label | OK | init=${initMs}ms | gen=${genMs}ms | chars=${sb.length}"
        } catch (t: Throwable) {
            "${Instant.now()} | $label | ERROR | ${t.javaClass.simpleName}: ${t.message}"
        } finally {
            try { conv?.close() } catch (_: Throwable) {}
            try { eng?.close() } catch (_: Throwable) {}
        }
    }
}
