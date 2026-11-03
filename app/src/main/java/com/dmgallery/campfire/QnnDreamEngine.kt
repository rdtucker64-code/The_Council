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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Qualcomm QNN (Qualcomm AI Engine Direct) NPU Image Generation Engine.
 *
 * Manages NPU-accelerated generation via QNN Hexagon HTP backend (Hexagon V79 / Snapdragon 8 Elite).
 * Interacts with the native QNN runtime executable / server over localhost HTTP.
 */
object QnnDreamEngine {
    private const val TAG = "QnnDreamEngine"
    private const val DEFAULT_PORT = 8081
    private const val RUNTIME_DIR_NAME = "runtime_libs"

    @Volatile
    private var nativeProcess: Process? = null

    /**
     * Checks whether the current device hardware is supported by Qualcomm QNN HTP (Snapdragon 8 Elite / Hexagon V79).
     */
    fun isDeviceSupported(): Boolean {
        val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.lowercase(Locale.ROOT)
        } else {
            ""
        }
        val hardware = Build.HARDWARE.lowercase(Locale.ROOT)
        val board = Build.BOARD.lowercase(Locale.ROOT)

        Log.d(TAG, "Device SoC: '$socModel', Hardware: '$hardware', Board: '$board'")

        return socModel.contains("sm8750") || 
               socModel.contains("qcom") || 
               hardware.contains("qcom") || 
               board.contains("sm8750") ||
               hardware.contains("sm8750") ||
               Build.MANUFACTURER.equals("qualcomm", ignoreCase = true)
    }

    /**
     * Prepares and returns the runtime library directory containing QNN .so binaries.
     */
    fun prepareRuntimeDir(context: Context): File {
        val runtimeDir = File(context.filesDir, RUNTIME_DIR_NAME)
        if (!runtimeDir.exists()) {
            runtimeDir.mkdirs()
        }

        // Copy QNN libraries from assets if packaged
        try {
            val assetManager = context.assets
            val qnnAssets = assetManager.list("qnnlibs") ?: emptyArray()
            for (filename in qnnAssets) {
                val destFile = File(runtimeDir, filename)
                if (!destFile.exists() || destFile.length() == 0L) {
                    assetManager.open("qnnlibs/$filename").use { input ->
                        destFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                    Log.i(TAG, "Extracted QNN runtime lib: $filename")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "No QNN libraries found in assets/qnnlibs or extraction failed", e)
        }

        return runtimeDir
    }

    /**
     * Validates whether QNN runtime libraries exist in the app's runtime dir or native lib dir.
     */
    fun areQnnLibsPresent(context: Context): Boolean {
        val runtimeDir = prepareRuntimeDir(context)
        val nativeLibDir = File(context.applicationInfo.nativeLibraryDir)

        val requiredLibs = listOf("libQnnHtp.so", "libQnnSystem.so")
        val foundInRuntime = requiredLibs.all { File(runtimeDir, it).exists() }
        val foundInNative = requiredLibs.all { File(nativeLibDir, it).exists() }

        return foundInRuntime || foundInNative
    }

    /**
     * Checks if a directory contains a valid QNN NPU quantized model layout (512x512).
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

        return hasRequiredFiles && hasUnet
    }

    /**
     * Performs a health check on the localhost HTTP native QNN server.
     */
    private suspend fun checkServerHealth(port: Int = DEFAULT_PORT): Boolean = withContext(Dispatchers.IO) {
        return@withContext try {
            val url = URL("http://127.0.0.1:$port/status")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 1000
                readTimeout = 1000
                requestMethod = "GET"
            }
            val responseCode = connection.responseCode
            connection.disconnect()
            responseCode == 200
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Launches the native QNN core process if not already running.
     */
    private suspend fun ensureNativeProcessRunning(context: Context, modelDir: File, port: Int = DEFAULT_PORT) = withContext(Dispatchers.IO) {
        if (checkServerHealth(port)) {
            Log.i(TAG, "QNN native server is already running and responsive on port $port")
            return@withContext
        }

        val nativeLibDir = File(context.applicationInfo.nativeLibraryDir)
        val runtimeDir = prepareRuntimeDir(context)

        val execName = "libstable_diffusion_core.so"
        var execFile = File(nativeLibDir, execName)
        if (!execFile.exists()) {
            execFile = File(runtimeDir, execName)
        }

        if (!execFile.exists()) {
            throw IllegalStateException("Native core binary ($execName) not found in ${nativeLibDir.absolutePath} or ${runtimeDir.absolutePath}. See docs/QNN_SETUP.md.")
        }

        val ldPath = "${nativeLibDir.absolutePath}:${runtimeDir.absolutePath}"

        val pb = ProcessBuilder(
            execFile.absolutePath,
            "--port", port.toString(),
            "--model_dir", modelDir.absolutePath,
            "--backend", "qnn"
        ).apply {
            directory(runtimeDir)
            environment()["LD_LIBRARY_PATH"] = ldPath
            environment()["ADSP_LIBRARY_PATH"] = ldPath
            redirectErrorStream(true)
        }

        Log.i(TAG, "Launching QNN native process: ${execFile.absolutePath} --model_dir ${modelDir.absolutePath}")
        val proc = pb.start()
        nativeProcess = proc

        // Wait up to 5 seconds for health check to pass
        var attempts = 0
        while (attempts < 50) {
            if (checkServerHealth(port)) {
                Log.i(TAG, "QNN native server started successfully on port $port")
                return@withContext
            }
            delay(100)
            attempts++
        }

        if (proc.isAlive) {
            Log.w(TAG, "QNN native server launched but health check did not respond within 5s")
        } else {
            val exitCode = proc.exitValue()
            throw IllegalStateException("QNN native process exited immediately with code $exitCode. Check logcat and QNN library installation.")
        }
    }

    /**
     * Stop and cleanup the native QNN server process.
     */
    fun stopNativeProcess() {
        nativeProcess?.let { proc ->
            if (proc.isAlive) {
                Log.i(TAG, "Stopping QNN native server process...")
                proc.destroy()
            }
        }
        nativeProcess = null
    }

    /**
     * Generates a 512x512 image using the QNN NPU backend via localhost HTTP request.
     */
    suspend fun generate(
        context: Context,
        modelDir: File,
        prompt: String,
        negativePrompt: String = "blurry, low quality, artifacts",
        steps: Int = 15,
        onProgress: ((step: Int, totalSteps: Int, timeSec: Float) -> Unit)? = null
    ): Bitmap = withContext(Dispatchers.IO) {
        if (!isNpuModelDirectory(modelDir)) {
            throw IllegalArgumentException("Invalid NPU model directory format at ${modelDir.absolutePath}. Expected model_config.json, clip.bin, unet*.bin, vae_decoder.bin.")
        }

        if (!areQnnLibsPresent(context)) {
            throw IllegalStateException("Qualcomm QNN runtime libraries (.so) are missing. Please follow docs/QNN_SETUP.md to prepare QNN SDK binaries.")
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

        OutputStreamWriter(conn.outputStream).use { writer ->
            writer.write(jsonPayload.toString())
            writer.flush()
        }

        val responseCode = conn.responseCode
        if (responseCode != 200) {
            val errText = conn.errorStream?.bufferedReader()?.use { it.readText() } ?: "HTTP $responseCode"
            conn.disconnect()
            throw IllegalStateException("QNN NPU Generation failed ($responseCode): $errText")
        }

        val bytes = conn.inputStream.use { readAllBytes(it) }
        conn.disconnect()

        val elapsedTimeSec = (System.currentTimeMillis() - startTime) / 1000.0f
        onProgress?.invoke(steps, steps, elapsedTimeSec / steps)

        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: throw IllegalStateException("Failed to decode NPU generated image output into Bitmap.")

        Log.i(TAG, "QNN NPU Generation completed successfully in ${String.format(Locale.US, "%.2fs", elapsedTimeSec)}")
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
