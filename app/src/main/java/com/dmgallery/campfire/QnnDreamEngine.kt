/*
 * Qualcomm QNN NPU Image Generation Engine
 *
 * Adapted from LocalDream (https://github.com/xororz/local-dream)
 * Licensed under Creative Commons Attribution-NonCommercial 4.0 International (CC BY-NC 4.0)
 * https://github.com/xororz/local-dream/blob/master/LICENSE
 * Copyright (c) 2024 xororz
 *
 * Modifications:
 * - Adapted QNN process management, environment variable configuration, and HTTP API client into Kotlin.
 * - Added structured logcat logging (tag QnnDreamEngine) at all stages of native execution.
 * - Configured native binary execution strictly from applicationInfo.nativeLibraryDir for Android 10+ W^X security compliance.
 */

package com.dmgallery.campfire

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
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
               socModel.contains("qcom") || 
               hardware.contains("qcom") || 
               board.contains("sm8750") ||
               hardware.contains("sm8750") ||
               Build.MANUFACTURER.equals("qualcomm", ignoreCase = true)
    }

    /**
     * Verifies QNN runtime libraries in nativeLibraryDir (Android 10+ executable directory).
     */
    fun areQnnLibsPresent(context: Context): Boolean {
        val nativeLibDir = File(context.applicationInfo.nativeLibraryDir)
        val requiredLibs = listOf(
            "libQnnHtp.so",
            "libQnnSystem.so",
            "libQnnHtpV79Stub.so"
        )

        Log.i(TAG, "[Libs] Checking nativeLibraryDir: ${nativeLibDir.absolutePath}")
        var allPresent = true
        for (libName in requiredLibs) {
            val file = File(nativeLibDir, libName)
            val exists = file.exists() && file.length() > 0
            Log.i(TAG, "[Libs] $libName -> exists: $exists (${file.length()} bytes)")
            if (!exists) allPresent = false
        }
        return allPresent
    }

    /**
     * Validates if a directory contains a complete NPU model layout.
     */
    fun isNpuModelDirectory(dir: File): Boolean {
        if (!dir.exists() || !dir.isDirectory) return false

        val requiredFiles = listOf(
            "model_config.json",
            "clip.bin",
            "vae_decoder.bin"
        )

        val hasRequiredFiles = requiredFiles.all { fileName ->
            File(dir, fileName).let { file -> file.exists() && file.length() > 0L }
        }

        val hasUnet = File(dir, "unet.bin").exists() || 
                      File(dir, "unet_v79.bin").exists() ||
                      dir.listFiles()?.any { it.name.startsWith("unet") && it.name.endsWith(".bin") } == true

        val valid = hasRequiredFiles && hasUnet
        Log.d(TAG, "[ModelDir] Check ${dir.name} -> valid NPU layout: $valid")
        return valid
    }

    /**
     * Checks server health over HTTP GET /status.
     */
    private suspend fun checkServerHealth(port: Int = DEFAULT_PORT): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        return@withContext try {
            val url = URL("http://127.0.0.1:$port/status")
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
            val reachable = (responseCode == 200)
            Log.d(TAG, "[HTTP Status] Reachable: $reachable (HTTP $responseCode) -> $responseBody")
            Pair(reachable, responseBody)
        } catch (e: Exception) {
            Log.d(TAG, "[HTTP Status] Connection attempt failed: ${e.message}")
            Pair(false, e.message ?: "Connection failed")
        }
    }

    /**
     * Spawns native QNN process in nativeLibraryDir with structured logging.
     */
    private suspend fun ensureNativeProcessRunning(context: Context, modelDir: File, port: Int = DEFAULT_PORT) = withContext(Dispatchers.IO) {
        val (alreadyRunning, statusText) = checkServerHealth(port)
        if (alreadyRunning) {
            Log.i(TAG, "[Process] QNN native server already active on port $port: $statusText")
            return@withContext
        }

        val nativeLibDir = File(context.applicationInfo.nativeLibraryDir)
        val executableFile = File(nativeLibDir, EXECUTABLE_NAME)

        Log.i(TAG, "[Process] Checking executable: ${executableFile.absolutePath}")
        val exists = executableFile.exists()
        val canExec = executableFile.canExecute()
        Log.i(TAG, "[Process] Executable exists: $exists, canExecute: $canExec, size: ${executableFile.length()} bytes")

        if (!exists) {
            throw IllegalStateException("Executable binary missing at ${executableFile.absolutePath}. Ensure APK packaging includes lib/arm64-v8a/$EXECUTABLE_NAME.")
        }

        val dspPath = listOf(
            nativeLibDir.absolutePath,
            "/vendor/lib/rfsa/adsp",
            "/vendor/dsp/cdsp",
            "/dsp"
        ).joinToString(";")

        val ldPath = listOf(
            nativeLibDir.absolutePath,
            "/system/lib64",
            "/vendor/lib64",
            "/vendor/lib64/egl"
        ).joinToString(":")

        val command = listOf(
            executableFile.absolutePath,
            "--type", "sd15npu",
            "--model_dir", modelDir.absolutePath,
            "--lib_dir", nativeLibDir.absolutePath,
            "--port", port.toString()
        )

        Log.i(TAG, "[Process Spawn] Command: ${command.joinToString(" ")}")
        Log.i(TAG, "[Process Spawn] Directory: ${nativeLibDir.absolutePath}")
        Log.i(TAG, "[Process Spawn] LD_LIBRARY_PATH: $ldPath")
        Log.i(TAG, "[Process Spawn] ADSP_LIBRARY_PATH: $dspPath")

        val pb = ProcessBuilder(command).apply {
            directory(nativeLibDir)
            environment()["LD_LIBRARY_PATH"] = ldPath
            environment()["ADSP_LIBRARY_PATH"] = dspPath
            environment()["DSP_LIBRARY_PATH"] = nativeLibDir.absolutePath
            redirectErrorStream(true)
        }

        val proc = pb.start()
        nativeProcess = proc

        // Log stdout/stderr stream in background thread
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

        // Wait up to 5 seconds for health check to pass
        var attempts = 0
        while (attempts < 50) {
            val (reachable, body) = checkServerHealth(port)
            if (reachable) {
                Log.i(TAG, "[Process Spawn] Server online and healthy on port $port: $body")
                return@withContext
            }
            delay(100)
            attempts++
        }

        if (proc.isAlive) {
            Log.w(TAG, "[Process Spawn] Server process running but /status health check timed out after 5s")
        } else {
            val exitCode = proc.exitValue()
            Log.e(TAG, "[Process Spawn Error] Process terminated prematurely with exit code $exitCode")
            throw IllegalStateException("QNN native process exited with code $exitCode. See logcat for native stdout/stderr.")
        }
    }

    /**
     * Stop and cleanup the native QNN process.
     */
    fun stopNativeProcess() {
        nativeProcess?.let { proc ->
            if (proc.isAlive) {
                Log.i(TAG, "[Process Cleanup] Destroying QNN native server process...")
                proc.destroy()
            }
        }
        nativeProcess = null
    }

    /**
     * Generates a 512x512 image using QNN NPU via localhost HTTP with structured logging.
     */
    suspend fun generate(
        context: Context,
        modelDir: File,
        prompt: String,
        negativePrompt: String = "blurry, low quality, artifacts",
        steps: Int = 15,
        onProgress: ((step: Int, totalSteps: Int, timeSec: Float) -> Unit)? = null
    ): Bitmap = withContext(Dispatchers.IO) {
        Log.i(TAG, "[Generate Start] ModelDir: ${modelDir.absolutePath}, Prompt: '$prompt', Steps: $steps")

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
            readTimeout = 120000
            setRequestProperty("Content-Type", "application/json")
        }

        val jsonPayload = JSONObject().apply {
            put("prompt", prompt)
            put("negative_prompt", negativePrompt)
            put("steps", steps)
            put("width", 512)
            put("height", 512)
            put("seed", (System.currentTimeMillis() % 1000000).toInt())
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

        val bytes = conn.inputStream.use { readAllBytes(it) }
        conn.disconnect()

        val elapsedTimeSec = (System.currentTimeMillis() - startTime) / 1000.0f
        val secPerStep = elapsedTimeSec / steps
        Log.i(TAG, "[Generate Complete] Finished $steps steps in ${String.format(Locale.US, "%.2fs", elapsedTimeSec)} (${String.format(Locale.US, "%.2fs", secPerStep)}/step)")

        onProgress?.invoke(steps, steps, secPerStep)

        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: throw IllegalStateException("Failed to decode NPU output into Bitmap.")

        return@withContext bitmap
    }

    private fun readAllBytes(inputStream: InputStream): ByteArray {
        val buffer = ByteArray(8192)
        val baos = ByteArrayOutputStream()
        var bytesRead: Int
        while (inputStream.read(buffer).also { bytesRead = it } != -1) {
            baos.write(buffer, 0, bytesRead)
        }
        return baos.toByteArray()
    }
}
