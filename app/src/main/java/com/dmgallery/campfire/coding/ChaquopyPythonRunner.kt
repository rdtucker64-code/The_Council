package com.dmgallery.campfire.coding

import android.content.Context
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import org.json.JSONArray
import java.io.File

/**
 * Runs sandbox Python scripts on real CPython (Chaquopy). Blocking call: invoke from a
 * background thread (the existing tool-call path already is).
 */
object ChaquopyPythonRunner {

    @Synchronized
    private fun ensureStarted(context: Context) {
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(context.applicationContext))
        }
    }

    /**
     * Immediately signals the running Python script thread to stop by injecting a timeout exception.
     */
    fun stopActiveScript() {
        try {
            if (Python.isStarted()) {
                Python.getInstance().getModule("campfire_runner").callAttr("stop_script")
            }
        } catch (_: Throwable) {}
    }

    fun execute(
        context: Context,
        arguments: List<String>,
        workspaceDir: File,
        homeDir: File,
        tmpDir: File,
        timeoutSeconds: Int,
        scriptRelativePath: String
    ): SandboxExecutionResult {
        val start = System.currentTimeMillis()
        return try {
            ensureStarted(context)

            val appData = context.filesDir.parentFile?.canonicalPath
            // Private app data and shared storage are off-limits for reads...
            val denyRead = listOfNotNull(
                appData, "/sdcard", "/storage", "/data/media", "/mnt/sdcard"
            ).joinToString(File.pathSeparator)
            // ...except the places CPython itself needs (extracted stdlib, caches, native libraries, APK).
            val allowRead = listOfNotNull(
                File(context.filesDir, "chaquopy"),
                context.cacheDir,
                context.codeCacheDir,
                context.applicationInfo?.nativeLibraryDir?.let { File(it) },
                context.packageCodePath?.let { File(it) }
            ).joinToString(File.pathSeparator) { it.canonicalPath }

            val result = Python.getInstance()
                .getModule("campfire_runner")
                .callAttr(
                    "run_script",
                    scriptRelativePath,
                    JSONArray(arguments).toString(),
                    workspaceDir.canonicalPath,
                    homeDir.canonicalPath,
                    tmpDir.canonicalPath,
                    denyRead,
                    allowRead,
                    timeoutSeconds
                )
                .asList()

            SandboxExecutionResult(
                exitCode = result[0].toInt(),
                stdout = result[1].toString(),
                stderr = result[2].toString(),
                timedOut = result[3].toBoolean(),
                durationMs = System.currentTimeMillis() - start,
                scriptRelativePath = scriptRelativePath
            )
        } catch (t: Throwable) {
            SandboxExecutionResult(
                exitCode = 1,
                stdout = "",
                stderr = "Python runtime error: ${t.message ?: t.javaClass.simpleName}",
                timedOut = false,
                durationMs = System.currentTimeMillis() - start,
                scriptRelativePath = scriptRelativePath
            )
        }
    }

    /**
     * Static check (syntax + undefined names if pyflakes is bundled). Returns problem lines like
     * "line 9: undefined name '_prime'", or an empty list if clean / the check couldn't run.
     */
    fun check(context: Context, scriptFile: File): List<String> = try {
        ensureStarted(context)
        Python.getInstance().getModule("campfire_runner")
            .callAttr("check_script", scriptFile.canonicalPath)
            .asList().map { it.toString() }
    } catch (_: Throwable) {
        emptyList()
    }
}
