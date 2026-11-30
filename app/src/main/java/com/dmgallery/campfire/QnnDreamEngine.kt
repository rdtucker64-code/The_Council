/*
 * Qualcomm QNN NPU & GPU Image Generation Engine
 *
 * Adapted from LocalDream (https://github.com/xororz/local-dream)
 * Licensed under Creative Commons Attribution-NonCommercial 4.0 International (CC BY-NC 4.0)
 * https://github.com/xororz/local-dream/blob/master/LICENSE
 * Copyright (c) 2024 xororz
 */

package com.dmgallery.campfire

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

object QnnDreamEngine {
    private const val TAG = "QnnDreamEngine"
    private const val DEFAULT_PORT = 8081
    private const val EXECUTABLE_NAME = "libstable_diffusion_core.so"

    @Volatile
    private var nativeProcess: Process? = null

    @Volatile
    private var currentModelPath: String? = null

    /**
     * Checks if current device hardware is supported by Qualcomm QNN HTP (Snapdragon 8 Elite / Hexagon V79).
     */
    fun isDeviceSupported(): Boolean {
        val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.lowercase(Locale.ROOT)
        } else {
            ""
        }
        val hardware = Build.HARDWARE.lowercase(Locale.ROOT)
        val board = Build.BOARD.lowercase(Locale.ROOT)

        Log.d(TAG, "[Device] SoC: '$socModel', Hardware: '$hardware', Board: '$board'")

        return socModel.contains("sm8750") ||
               socModel.contains("sm8650") ||
               socModel.contains("sm8550") ||
               socModel.contains("qcom") ||
               socModel.contains("snapdragon") ||
               hardware.contains("qcom") ||
               board.contains("sm8750") ||
               board.contains("sun") ||
               hardware.contains("sm8750") ||
               Build.MANUFACTURER.equals("qualcomm", ignoreCase = true)
    }

    /**
     * Prepares runtime directory (filesDir/runtime_libs) copying companion DSP skels and QNN libs.
     */
    fun prepareRuntimeDir(context: Context): File {
        val runtimeDir = File(context.filesDir, "runtime_libs")
        if (!runtimeDir.exists()) {
            runtimeDir.mkdirs()
        }
        val nativeLibDir = File(context.applicationInfo.nativeLibraryDir)
        val libFiles = nativeLibDir.listFiles { _, name -> name.startsWith("libQnn") && name.endsWith(".so") }
        libFiles?.forEach { source ->
            val target = File(runtimeDir, source.name)
            if (!target.exists() || target.length() != source.length()) {
                try {
                    source.inputStream().use { input ->
                        FileOutputStream(target).use { output ->
                            input.copyTo(output)
                        }
                    }
                    target.setReadable(true, false)
                    target.setExecutable(true, false)
                    Log.d(TAG, "[RuntimeLibs] Staged ${source.name} to runtime_libs")
                } catch (e: Exception) {
                    Log.w(TAG, "[RuntimeLibs] Could not stage ${source.name}: ${e.message}")
                }
            }
        }
        runtimeDir.setReadable(true, false)
        runtimeDir.setExecutable(true, false)
        return runtimeDir
    }

    /**
     * Verifies QNN HTP NPU runtime libraries in nativeLibraryDir.
     */

    /**
     * Verifies if Qualcomm QNN GPU runtime libraries are present in nativeLibraryDir.
     */
    fun areQnnGpuLibsPresent(context: Context): Boolean {
        val nativeLibDir = File(context.applicationInfo.nativeLibraryDir)
        val gpuFile = File(nativeLibDir, "libQnnGpu.so")
        val sysFile = File(nativeLibDir, "libQnnSystem.so")
        return gpuFile.exists() && gpuFile.length() > 0L && sysFile.exists() && sysFile.length() > 0L
    }
    fun areQnnLibsPresent(context: Context): Boolean {
        val nativeLibDir = File(context.applicationInfo.nativeLibraryDir)
        val requiredHtpLibs = listOf(
            "libQnnHtp.so",
            "libQnnSystem.so"
        )
        for (libName in requiredHtpLibs) {
            val file = File(nativeLibDir, libName)
            if (!file.exists() || file.length() == 0L) {
                return false
            }
        }
        return true
    }

    /**
     * Resolves the actual model directory containing required files, supporting single-level subfolders.
     */
    fun resolveModelDirectory(dir: File): File {
        if (!dir.exists() || !dir.isDirectory) return dir
        if (File(dir, "unet.bin").exists()) return dir
        val subDirs = dir.listFiles { f -> f.isDirectory }
        if (subDirs != null && subDirs.size == 1 && File(subDirs[0], "unet.bin").exists()) {
            return subDirs[0]
        }
        return dir
    }

    /**
     * Determines whether the resolved model directory is SDXL or SD 1.5.
     */
    fun isSdxlModelDirectory(dir: File): Boolean {
        val resolved = resolveModelDirectory(dir)
        return File(resolved, "clip_2.mnn").exists() || File(resolved, "token_emb_2.bin").exists()
    }

    /**
     * Validates if a directory contains a complete LocalDream sd15npu or sdxl model layout.
     */
    fun isNpuModelDirectory(dir: File): Boolean {
        if (!dir.exists() || !dir.isDirectory) return false
        val resolved = resolveModelDirectory(dir)
        val files = resolved.listFiles() ?: return false
        val fileNames = files.filter { it.isFile && it.length() > 0L }.map { it.name }.toSet()

        val hasUnet = fileNames.contains("unet.bin")
        val hasVae = fileNames.contains("vae_decoder.bin")
        val hasTokenizer = fileNames.contains("tokenizer.json")

        if (isSdxlModelDirectory(resolved)) {
            val hasClip1 = fileNames.contains("clip.mnn") || fileNames.contains("clip_v2.mnn")
            val hasClip2 = fileNames.contains("clip_2.mnn")
            val hasTokenEmb1 = fileNames.contains("token_emb.bin")
            val hasTokenEmb2 = fileNames.contains("token_emb_2.bin")
            val validSdxl = hasUnet && hasVae && hasTokenizer && hasClip1 && hasClip2 && hasTokenEmb1 && hasTokenEmb2
            Log.d(TAG, "[ModelDir] Check SDXL ${dir.name} -> valid: $validSdxl")
            return validSdxl
        } else {
            val hasClip = fileNames.contains("clip_v2.mnn") || fileNames.contains("clip.mnn")
            val hasPosEmb = fileNames.contains("pos_emb.bin")
            val hasTokenEmb = fileNames.contains("token_emb.bin")
            val validSd15 = hasUnet && hasVae && hasClip && hasTokenizer && hasPosEmb && hasTokenEmb
            Log.d(TAG, "[ModelDir] Check SD15 ${dir.name} -> valid: $validSd15")
            return validSd15
        }
    }

    /**
     * Checks server health over HTTP GET /health.
     */
    private suspend fun checkServerHealth(port: Int = DEFAULT_PORT): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        try {
            val url = URL("http://127.0.0.1:$port/health")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 1000
                readTimeout = 1000
                requestMethod = "GET"
            }
            val responseCode = conn.responseCode
            val responseBody = if (responseCode == 200) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
            }
            conn.disconnect()
            Pair(responseCode == 200, responseBody)
        } catch (_: Exception) {
            Pair(false, "Connection failed")
        }
    }

    /**
     * Spawns native QNN process in nativeLibraryDir matching LocalDream's exact CLI arguments.
     */
    private suspend fun ensureNativeProcessRunning(context: Context, modelDir: File, port: Int = DEFAULT_PORT) = withContext(Dispatchers.IO) {
        val resolvedModelDir = resolveModelDirectory(modelDir)
        val (alreadyRunning, statusText) = checkServerHealth(port)
        if (alreadyRunning) {
            if (currentModelPath == resolvedModelDir.absolutePath) {
                Log.i(TAG, "[Process] QNN native server already active for model on port $port: $statusText")
                return@withContext
            } else {
                Log.i(TAG, "[Process] Model changed ($currentModelPath -> ${resolvedModelDir.absolutePath}), restarting server")
                stopNativeProcess()
            }
        }

        val nativeLibDir = File(context.applicationInfo.nativeLibraryDir)
        val executableFile = File(nativeLibDir, EXECUTABLE_NAME)

        Log.i(TAG, "[Process] Checking executable: ${executableFile.absolutePath}")
        if (!executableFile.exists()) {
            throw IllegalStateException("Executable binary missing at ${executableFile.absolutePath}. Ensure APK packaging includes lib/arm64-v8a/$EXECUTABLE_NAME.")
        }

        val runtimeDir = prepareRuntimeDir(context)

        val dspPath = listOf(
            runtimeDir.absolutePath,
            nativeLibDir.absolutePath,
            "/vendor/lib/rfsa/adsp",
            "/vendor/dsp/cdsp",
            "/system/lib/rfsa/adsp",
            "/dsp"
        ).joinToString(";")

        val ldPath = listOf(
            runtimeDir.absolutePath,
            nativeLibDir.absolutePath,
            "/system/lib64",
            "/vendor/lib64",
            "/vendor/lib64/egl"
        ).joinToString(":")

        val backendType = if (isSdxlModelDirectory(resolvedModelDir)) "sdxl" else "sd15npu"

        val command = mutableListOf(
            executableFile.absolutePath,
            "--type", backendType,
            "--model_dir", resolvedModelDir.absolutePath,
            "--lib_dir", runtimeDir.absolutePath,
            "--port", port.toString(),
            "--no_img2img"
        )
        if (File(resolvedModelDir, "V_PRED").exists()) {
            command.add("--use_v_pred")
        }

        Log.i(TAG, "[Process Spawn] Command: ${command.joinToString(" ")}")
        Log.i(TAG, "[Process Spawn] Directory: ${nativeLibDir.absolutePath}")
        Log.i(TAG, "[Process Spawn] LD_LIBRARY_PATH: $ldPath")
        Log.i(TAG, "[Process Spawn] DSP_LIBRARY_PATH: $dspPath")

        val pb = ProcessBuilder(command).apply {
            directory(nativeLibDir)
            environment()["LD_LIBRARY_PATH"] = ldPath
            environment()["DSP_LIBRARY_PATH"] = dspPath
            environment()["ADSP_LIBRARY_PATH"] = dspPath
            environment()["CDSP_LIBRARY_PATH"] = dspPath
            redirectErrorStream(true)
        }

        val proc = pb.start()
        nativeProcess = proc
        currentModelPath = resolvedModelDir.absolutePath

        Thread({
            try {
                BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        Log.i(TAG, "[Native Log] $line")
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "[Native Log Stream Error] ${e.message}")
            }
        }, "QNN-NativeLogReader").start()

        // Wait up to 60 seconds for SDXL / SD15 cold-start QNN context deserialization + server listen
        var attempts = 0
        while (attempts < 600) {
            val (reachable, body) = checkServerHealth(port)
            if (reachable) {
                Log.i(TAG, "[Process Spawn] Server online and healthy on port $port: $body")
                return@withContext
            }
            if (!proc.isAlive) {
                break
            }
            delay(100)
            attempts++
        }

        if (proc.isAlive) {
            Log.w(TAG, "[Process Spawn] Server process running; continuing after health check window")
        } else {
            val exitCode = proc.exitValue()
            currentModelPath = null
            Log.e(TAG, "[Process Spawn Error] Process terminated prematurely with exit code $exitCode")
            throw IllegalStateException("QNN native process exited with code $exitCode. Verify QNN context binaries match Hexagon HTP.")
        }
    }

    /**
     * Stop and cleanup the native QNN process.
     */
    fun stopNativeProcess() {
        nativeProcess?.let { proc ->
            if (proc.isAlive) {
                Log.i(TAG, "[Process Cleanup] Destroying QNN native server process...")
                try {
                    proc.destroyForcibly()
                    proc.waitFor(1500, java.util.concurrent.TimeUnit.MILLISECONDS)
                } catch (_: Throwable) {
                    try { proc.destroy() } catch (_: Throwable) {}
                }
            }
        }
        nativeProcess = null
        currentModelPath = null
    }

    /**
     * Converts packed RGB 3-channel byte array to ARGB_8888 pixels.
     */
    private fun rgbBytesToPixels(rgb: ByteArray, pixels: IntArray) {
        val count = minOf(pixels.size, rgb.size / 3)
        for (i in 0 until count) {
            val index = i * 3
            val r = rgb[index].toInt() and 0xFF
            val g = rgb[index + 1].toInt() and 0xFF
            val b = rgb[index + 2].toInt() and 0xFF
            pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    /**
     * Generates an image using QNN NPU via Server-Sent Events (SSE) streaming protocol.
     * Automatically adapts generation size and steps for SDXL (1024x1024, DMD2 4 steps) vs SD 1.5 (512x512, 15-20 steps).
     */
    suspend fun generate(
        context: Context,
        modelDir: File,
        prompt: String,
        negativePrompt: String? = null,
        steps: Int? = null,
        cfg: Float? = null,
        scheduler: String? = null,
        onProgress: ((step: Int, totalSteps: Int, timeSec: Float) -> Unit)? = null
    ): Bitmap = withContext(Dispatchers.IO) {
        val resolvedModelDir = resolveModelDirectory(modelDir)
        val isSdxl = isSdxlModelDirectory(resolvedModelDir)
        val modelDefaults = ModelConfig.resolveDefaults(resolvedModelDir)

        val isDmd2 = resolvedModelDir.name.contains("dmd2", ignoreCase = true) ||
                     modelDir.name.contains("dmd2", ignoreCase = true) ||
                     (modelDefaults.steps ?: 20) <= 4

        // SDXL uses 1024x1024 canvas; SD 1.5 uses 512x512
        val canvasSize = if (isSdxl) 1024 else 512

        // Distilled DMD2 models are trained strictly for 4 steps. Running > 8 steps causes severe
        // latent over-denoising that manifests as dotted grain / halftone stippling.
        val effectiveSteps = when {
            isDmd2 && (steps == null || steps > 8) -> {
                Log.i(TAG, "[Safety Clamp] DMD2 distilled model requested with ${steps ?: "default"} steps. Clamping to 4 steps.")
                modelDefaults.steps ?: 4
            }
            steps != null -> steps
            else -> modelDefaults.steps ?: 20
        }

        // DMD2 models are distilled for CFG 1.0 - 1.5. A high CFG (> 2.0) violently amplifies guidance error,
        // producing heavy halftone checkerboard artifacts. CFG 1.0 also enables skip_uncond in the native
        // pipeline, doubling generation speed (~10s instead of ~20s+).
        val effectiveCfg = when {
            isDmd2 -> (cfg ?: modelDefaults.cfg ?: 1.0f).coerceIn(1.0f, 2.0f)
            cfg != null -> cfg
            else -> modelDefaults.cfg ?: 7.0f
        }

        val effectiveScheduler = scheduler ?: modelDefaults.scheduler ?: if (isDmd2) "euler" else "dpm"
        val effectiveNegativePrompt = if (!negativePrompt.isNullOrBlank()) {
            negativePrompt
        } else {
            modelDefaults.negativePrompt ?: "blurry, low quality, artifacts"
        }

        Log.i(TAG, "[Generate Start] ModelDir: ${resolvedModelDir.absolutePath}, SDXL: $isSdxl, DMD2: $isDmd2, Size: ${canvasSize}x$canvasSize, Steps: $effectiveSteps, CFG: $effectiveCfg, Scheduler: $effectiveScheduler")

        if (!isNpuModelDirectory(modelDir)) {
            Log.e(TAG, "[Generate Error] Invalid NPU model directory format")
            throw IllegalArgumentException("Invalid NPU model directory format at ${modelDir.absolutePath}.")
        }

        if (!areQnnLibsPresent(context)) {
            Log.e(TAG, "[Generate Error] QNN libraries missing in nativeLibraryDir")
            throw IllegalStateException("Qualcomm QNN runtime libraries missing in nativeLibraryDir. See docs/QNN_SETUP.md.")
        }

        ensureNativeProcessRunning(context, modelDir, DEFAULT_PORT)

        val startTime = System.currentTimeMillis()
        val url = URL("http://127.0.0.1:$DEFAULT_PORT/generate")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 10000
            readTimeout = 180000
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "text/event-stream")
        }

        val jsonPayload = JSONObject().apply {
            put("prompt", prompt)
            put("negative_prompt", effectiveNegativePrompt)
            put("steps", effectiveSteps)
            put("cfg", effectiveCfg)
            put("seed", (System.currentTimeMillis() and 0x7FFFFFFF).toLong())
            put("width", canvasSize)
            put("height", canvasSize)
            put("scheduler", effectiveScheduler)
            put("use_opencl", false)
            put("output_format", "raw")
        }

        Log.i(TAG, "[Generate HTTP Request] POST /generate -> $jsonPayload")
        OutputStreamWriter(conn.outputStream).use { writer ->
            writer.write(jsonPayload.toString())
            writer.flush()
        }

        val responseCode = conn.responseCode
        Log.i(TAG, "[Generate HTTP Response] Status Code: $responseCode")

        if (responseCode != 200) {
            val errText = conn.errorStream?.bufferedReader()?.use { it.readText() } ?: "HTTP $responseCode"
            conn.disconnect()
            Log.e(TAG, "[Generate HTTP Error] $errText")
            throw IllegalStateException("QNN NPU Generation HTTP Error ($responseCode): $errText")
        }

        var completedBitmap: Bitmap? = null
        var lastStepTime = startTime

        try {
            BufferedReader(InputStreamReader(conn.inputStream)).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val trimmed = line?.trim() ?: continue
                    if (trimmed.startsWith("data: ")) {
                        val jsonStr = trimmed.substring(6)
                        try {
                            val eventObj = JSONObject(jsonStr)
                            val type = eventObj.optString("type")
                            when (type) {
                                "progress" -> {
                                    val currentStep = eventObj.optInt("step", 0)
                                    val totalSteps = eventObj.optInt("total_steps", effectiveSteps)
                                    val now = System.currentTimeMillis()
                                    val stepDurationSec = (now - lastStepTime) / 1000.0f
                                    lastStepTime = now
                                    Log.d(TAG, "[SSE Progress] Step $currentStep / $totalSteps (${String.format(Locale.US, "%.2fs", stepDurationSec)})")
                                    onProgress?.invoke(currentStep, totalSteps, stepDurationSec)
                                }
                                "complete" -> {
                                    val imageB64 = eventObj.getString("image")
                                    val format = eventObj.optString("format", "raw")
                                    val imageBytes = Base64.decode(imageB64, Base64.DEFAULT)
                                    val width = eventObj.optInt("width", canvasSize)
                                    val height = eventObj.optInt("height", canvasSize)
                                    val channels = eventObj.optInt("channels", 3)

                                    if (format == "raw") {
                                        val pixels = IntArray(width * height)
                                        rgbBytesToPixels(imageBytes, pixels)
                                        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                                        bmp.setPixels(pixels, 0, width, 0, 0, width, height)
                                        completedBitmap = bmp
                                    } else {
                                        completedBitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
                                    }
                                }
                                "error" -> {
                                    val errorMsg = eventObj.optString("message", "Unknown generation error")
                                    throw IllegalStateException("Server generation error: $errorMsg")
                                }
                            }
                        } catch (e: Exception) {
                            if (e is IllegalStateException) throw e
                            Log.w(TAG, "[SSE Parse Warning] Could not parse event line: $jsonStr - ${e.message}")
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }

        val totalTimeSec = (System.currentTimeMillis() - startTime) / 1000.0f
        Log.i(TAG, "[Generate Complete] Finished $effectiveSteps steps in ${String.format(Locale.US, "%.2fs", totalTimeSec)}")

        return@withContext completedBitmap
            ?: throw IllegalStateException("Failed to decode NPU output into Bitmap from SSE complete event.")
    }
}
