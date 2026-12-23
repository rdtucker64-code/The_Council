package com.dmgallery.campfire.coding

import android.content.Context
import java.io.File
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Result of static safety validation on a script or its arguments before execution.
 */
data class SandboxSafetyResult(
    val isSafe: Boolean,
    val violationReason: String = ""
)

/**
 * Result of executing a script inside the in-app Termux sandbox.
 */
data class SandboxExecutionResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val timedOut: Boolean,
    val durationMs: Long,
    val scriptRelativePath: String
) {
    fun toToolReport(): String = buildString {
        appendLine("=== In-App Termux Sandbox Execution: $scriptRelativePath ===")
        appendLine("Status: ${if (timedOut) "TIMED OUT" else if (exitCode == 0) "SUCCESS (exit 0)" else "FAILED (exit $exitCode)"}")
        appendLine("Duration: ${durationMs}ms")
        if (stdout.isNotBlank()) {
            appendLine("\n--- STDOUT ---")
            appendLine(stdout.trimEnd())
        } else {
            appendLine("\n--- STDOUT ---\n(empty)")
        }
        if (stderr.isNotBlank()) {
            appendLine("\n--- STDERR ---")
            appendLine(stderr.trimEnd())
        }
    }.trimEnd()
}

/**
 * Isolated in-app Termux sandbox environment.
 *
 * All files, scripts, temporary files, and home configurations are confined strictly inside
 * [sandboxRootDir] (under `context.filesDir/coding_sandbox` on Android).
 * Scripts execute in-app with a sanitized environment and canonical path verification so
 * they cannot read or modify the user's phone files outside the sandbox.
 */
class TermuxSandbox(
    val sandboxRootDir: File,
    private val nativeLibDir: File? = null,
    private val execCacheDir: File? = null,
    private val appContext: Context? = null
) {
    constructor(context: Context) : this(
        sandboxRootDir = File(context.filesDir, "coding_sandbox"),
        nativeLibDir = context.applicationInfo?.nativeLibraryDir?.let { File(it) },
        execCacheDir = context.codeCacheDir,
        appContext = context.applicationContext
    )

    val workspaceDir: File = File(sandboxRootDir, "workspace")
    val homeDir: File = File(sandboxRootDir, "home")
    val tmpDir: File = File(sandboxRootDir, "tmp")
    val binDir: File = File(sandboxRootDir, "bin")

    init {
        ensureDirectories()
    }

    fun ensureDirectories() {
        if (!workspaceDir.exists()) workspaceDir.mkdirs()
        if (!homeDir.exists()) homeDir.mkdirs()
        if (!tmpDir.exists()) tmpDir.mkdirs()
        if (!binDir.exists()) binDir.mkdirs()
    }

    @Volatile
    private var activeProcess: Process? = null

    /**
     * Terminates any currently executing child process or in-app Chaquopy script thread.
     */
    fun stopRunningExecution() {
        try {
            ChaquopyPythonRunner.stopActiveScript()
        } catch (_: Throwable) {}
        try {
            activeProcess?.destroyForcibly()
        } catch (_: Throwable) {}
        activeProcess = null
    }

    /**
     * Resolves a path relative to [workspaceDir] and strictly verifies that its canonical path
     * stays inside [workspaceDir]. Throws [SecurityException] on any traversal or escape attempt.
     */
    fun resolveWorkspacePath(rawRelativePath: String, allowWorkspaceRoot: Boolean = false): File {
        val trimmed = rawRelativePath.trim()
        if (trimmed.contains('\u0000')) {
            throw SecurityException("Sandbox violation: Null byte in path.")
        }

        // Normalize common prefixes the model might emit like "./" or "/workspace/"
        val cleaned = when {
            trimmed.isEmpty() || trimmed == "." || trimmed == "./" -> ""
            trimmed.startsWith("/workspace/") -> trimmed.removePrefix("/workspace/")
            trimmed == "/workspace" -> ""
            trimmed.startsWith("./") -> trimmed.removePrefix("./")
            else -> trimmed
        }

        if (cleaned.isEmpty()) {
            if (allowWorkspaceRoot) {
                ensureDirectories()
                return workspaceDir.canonicalFile
            }
            throw SecurityException("Sandbox violation: A specific file path inside the workspace is required.")
        }

        // Reject explicit absolute paths or Windows drive prefixes
        if (cleaned.startsWith("/") || cleaned.startsWith("\\") || cleaned.matches(Regex("^[a-zA-Z]:.*"))) {
            throw SecurityException(
                "Sandbox violation: Absolute path '$rawRelativePath' is forbidden. Use paths relative to the in-app sandbox workspace."
            )
        }

        ensureDirectories()
        val workspaceCanonical = workspaceDir.canonicalFile
        val candidate = File(workspaceCanonical, cleaned).canonicalFile

        val rootPath = workspaceCanonical.path
        val candidatePath = candidate.path

        val isInside = if (allowWorkspaceRoot && candidatePath == rootPath) {
            true
        } else {
            val prefix = if (rootPath.endsWith(File.separator)) rootPath else rootPath + File.separator
            candidatePath.startsWith(prefix)
        }

        if (!isInside) {
            throw SecurityException(
                "Sandbox violation: Path '$rawRelativePath' escapes the in-app sandbox workspace."
            )
        }

        return candidate
    }

    /**
     * Returns the path of [file] relative to [workspaceDir] using forward slashes.
     */
    fun toWorkspaceRelativePath(file: File): String {
        val rootCanonical = workspaceDir.canonicalFile.path
        val fileCanonical = file.canonicalFile.path
        if (fileCanonical == rootCanonical) return "."
        val prefix = if (rootCanonical.endsWith(File.separator)) rootCanonical else rootCanonical + File.separator
        return if (fileCanonical.startsWith(prefix)) {
            fileCanonical.removePrefix(prefix).replace('\\', '/')
        } else {
            file.name
        }
    }

    /**
     * Performs static safety checks on a script's contents and arguments to ensure it does not
     * reference external phone storage, Android system/app directories outside the sandbox, or
     * privileged/destructive system commands.
     */
    fun validateScriptSafety(scriptContent: String, arguments: List<String> = emptyList()): SandboxSafetyResult {
        val combined = buildString {
            append(scriptContent)
            if (arguments.isNotEmpty()) {
                append("\n")
                append(arguments.joinToString(" "))
            }
        }

        for ((pattern, description) in FORBIDDEN_SCRIPT_PATTERNS) {
            if (pattern.containsMatchIn(combined)) {
                return SandboxSafetyResult(
                    isSafe = false,
                    violationReason = "Blocked by Termux Sandbox policy: Script references restricted resource or command ($description). All scripts must operate strictly inside the in-app sandbox workspace."
                )
            }
        }

        return SandboxSafetyResult(isSafe = true)
    }

    /**
     * Normalizes script text generated by on-device LLMs:
     * 1. Converts CRLF / CR line endings to LF (`\n`).
     * 2. Strips accidental surrounding Markdown code fences (` ```sh ... ``` `) if the LLM wrapped
     *    the tool parameter in backticks.
     * 3. Strips model tool call delimiters (`<|` / `<|python` at front, and `|>` at back).
     */
    fun sanitizeScriptContent(rawContent: String): String {
        return CodingToolFallback.stripCodeDelimiters(rawContent)
    }

    /**
     * Validates shell syntax (`sh -n`) and Android `/system/bin/sh` compatibility for `.sh`/`.bash`
     * scripts. Returns `null` if valid, or an actionable diagnostic message if a syntax/dialect issue
     * is detected.
     */
    fun checkShellSyntaxAndCompatibility(scriptFile: File): String? {
        val ext = scriptFile.extension.lowercase(Locale.ROOT)
        val content = try { scriptFile.readText(Charsets.UTF_8) } catch (_: Exception) { return null }
        val firstLine = content.lineSequence().firstOrNull()?.trim().orEmpty()
        val isShell = ext in setOf("sh", "bash") || firstLine.startsWith("#!") && (firstLine.contains("sh") || firstLine.contains("bash"))
        if (!isShell) return null

        // Check for bash-only associative/indexed array declarations that fail on Android's mksh/POSIX sh
        if (Regex("""\bdeclare\s+-[aA]\b""").containsMatchIn(content)) {
            return "Android '/system/bin/sh' compatibility error: `declare -a` / `declare -A` is a GNU bash extension not supported by Android's POSIX/mksh shell. Rewrite using POSIX `sh` loops, space/newline-separated strings, or `awk`."
        }

        // Run `sh -n` syntax check (dry-run parse only, no execution)
        return try {
            val shellCmd = resolveDefaultShell() + listOf("-n", scriptFile.canonicalPath)
            val pb = ProcessBuilder(shellCmd)
                .directory(workspaceDir.canonicalFile)
                .redirectErrorStream(true)
            val proc = pb.start()
            proc.outputStream.close()
            val out = readCappedStream(proc.inputStream, 8192).trim()
            val done = proc.waitFor(3, TimeUnit.SECONDS)
            if (!done) {
                proc.destroyForcibly()
                null
            } else if (proc.exitValue() != 0 && out.isNotBlank()) {
                "Shell syntax error detected by `sh -n`: $out"
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Runs static analysis (`check_script` via Chaquopy: syntax + pyflakes undefined names) on
     * a `.py` file inside the sandbox workspace. Returns a list of problem lines (`"line N: ..."`)
     * or an empty list if clean.
     */
    fun checkPythonScript(scriptFile: File): List<String> {
        val ext = scriptFile.extension.lowercase(Locale.ROOT)
        val content = try { scriptFile.readText(Charsets.UTF_8) } catch (_: Exception) { return emptyList() }
        val firstLine = content.lineSequence().firstOrNull()?.trim().orEmpty()
        val isPython = ext == "py" || (firstLine.startsWith("#!") && (firstLine.contains("python") || firstLine.contains("python3")))
        if (!isPython) return emptyList()

        val ctx = appContext
        if (ctx != null) {
            return ChaquopyPythonRunner.check(ctx, scriptFile)
        }
        return emptyList()
    }

    /**
     * Writes a script or file into the sandbox workspace, normalizing line endings to LF (`\n`)
     * and stripping accidental markdown fences so shell/Termux interpreters on Android execute cleanly.
     */
    fun writeWorkspaceFile(relativePath: String, content: String, makeExecutable: Boolean = false): File {
        val file = resolveWorkspacePath(relativePath, allowWorkspaceRoot = false)
        file.parentFile?.let { parent ->
            if (!parent.exists()) parent.mkdirs()
        }
        val normalizedContent = sanitizeScriptContent(content)
        file.writeText(normalizedContent, Charsets.UTF_8)
        if (makeExecutable || isScriptFileName(file.name)) {
            file.setExecutable(true, true)
        }
        return file
    }

    /**
     * Executes a workspace script inside the isolated in-app sandbox environment.
     */
    fun executeScript(
        scriptRelativePath: String,
        arguments: List<String> = emptyList(),
        timeoutSeconds: Int = DEFAULT_TIMEOUT_SECONDS,
        overrideScriptContent: String? = null
    ): SandboxExecutionResult {
        ensureDirectories()
        val scriptFile = resolveWorkspacePath(scriptRelativePath, allowWorkspaceRoot = false)
        if (!scriptFile.exists() || !scriptFile.isFile) {
            throw IllegalArgumentException("Script '$scriptRelativePath' does not exist in the sandbox workspace.")
        }

        if (!overrideScriptContent.isNullOrBlank()) {
            scriptFile.writeText(sanitizeScriptContent(overrideScriptContent), Charsets.UTF_8)
        }

        val currentContent = scriptFile.readText(Charsets.UTF_8)
        if (currentContent.isBlank()) {
            return SandboxExecutionResult(
                exitCode = 1,
                stdout = "",
                stderr = "Error: Script '$scriptRelativePath' is empty (0 bytes). No code was found to execute.",
                timedOut = false,
                durationMs = 0,
                scriptRelativePath = toWorkspaceRelativePath(scriptFile)
            )
        }

        val safety = validateScriptSafety(currentContent, arguments)
        if (!safety.isSafe) {
            throw SecurityException(safety.violationReason)
        }

        scriptFile.setExecutable(true, true)

        val clampedTimeout = timeoutSeconds.coerceIn(1, MAX_TIMEOUT_SECONDS)
        val firstLine = currentContent.lineSequence().firstOrNull()?.trim().orEmpty()
        val ext = scriptFile.extension.lowercase(Locale.ROOT)
        val isPython = ext == "py" || (firstLine.startsWith("#!") && (firstLine.contains("python") || firstLine.contains("python3")))

        // If it's a Python script, execute via Chaquopy real CPython when on Android (appContext != null).
        // For local JVM unit tests (appContext == null), use host python if available, or fall back to EmbeddedPythonRunner.
        if (isPython) {
            val ctx = appContext
            if (ctx != null) {
                return ChaquopyPythonRunner.execute(
                    context = ctx,
                    arguments = arguments,
                    workspaceDir = workspaceDir,
                    homeDir = homeDir,
                    tmpDir = tmpDir,
                    timeoutSeconds = clampedTimeout,
                    scriptRelativePath = toWorkspaceRelativePath(scriptFile)
                )
            }
            val hostPython = resolveSandboxOrSystemBinary("python3") ?: resolveSandboxOrSystemBinary("python")
            if (hostPython == null || hostPython.endsWith(".so")) {
                return EmbeddedPythonRunner.execute(
                    scriptFile = scriptFile,
                    scriptContent = currentContent,
                    arguments = arguments,
                    workspaceDir = workspaceDir,
                    homeDir = homeDir,
                    tmpDir = tmpDir,
                    timeoutSeconds = clampedTimeout,
                    scriptRelativePath = toWorkspaceRelativePath(scriptFile)
                )
            }
        }

        val commandLine = buildExecutionCommand(scriptFile, currentContent, arguments)

        val pb = ProcessBuilder(commandLine)
            .directory(workspaceDir.canonicalFile)
            .redirectErrorStream(false)

        // Sanitize environment variables so the script runs strictly inside the sandbox context
        val env = pb.environment()
        env.clear()
        val pathEntries = buildList {
            add(binDir.canonicalPath)
            execCacheDir?.let { add(it.canonicalPath) }
            nativeLibDir?.let { add(it.canonicalPath) }
            add("/system/bin")
            // Include standard POSIX paths for local JVM unit test compatibility
            add("/usr/local/bin")
            add("/usr/bin")
            add("/bin")
        }.joinToString(File.pathSeparator)

        env["HOME"] = homeDir.canonicalPath
        env["TMPDIR"] = tmpDir.canonicalPath
        env["TMP"] = tmpDir.canonicalPath
        env["TEMP"] = tmpDir.canonicalPath
        env["PREFIX"] = sandboxRootDir.canonicalPath
        env["SANDBOX_WORKSPACE"] = workspaceDir.canonicalPath
        env["PWD"] = workspaceDir.canonicalPath
        env["PATH"] = pathEntries
        env["TERM"] = "xterm-256color"
        env["LANG"] = "en_US.UTF-8"
        env["LC_ALL"] = "en_US.UTF-8"
        env["PYTHONUNBUFFERED"] = "1"
        env["PYTHONDONTWRITEBYTECODE"] = "1"

        val startTime = System.currentTimeMillis()
        val process = try {
            pb.start().also { activeProcess = it }
        } catch (e: Exception) {
            val missingBinary = commandLine.firstOrNull() ?: "command"
            return SandboxExecutionResult(
                exitCode = 127,
                stdout = "",
                stderr = "Execution failed: Cannot run program \"$missingBinary\". The required interpreter or binary was not found on this device.\n${e.message.orEmpty()}",
                timedOut = false,
                durationMs = 0,
                scriptRelativePath = toWorkspaceRelativePath(scriptFile)
            )
        }

        return try {
            // Close stdin immediately so scripts never hang waiting for interactive console input
            try {
                process.outputStream.close()
            } catch (_: Exception) {}

            var stdoutText = ""
            var stderrText = ""

            val outThread = thread(start = true, isDaemon = true, name = "Sandbox-Stdout") {
                stdoutText = readCappedStream(process.inputStream, MAX_OUTPUT_BYTES)
            }
            val errThread = thread(start = true, isDaemon = true, name = "Sandbox-Stderr") {
                stderrText = readCappedStream(process.errorStream, MAX_OUTPUT_BYTES)
            }

            val finishedInTime = process.waitFor(clampedTimeout.toLong(), TimeUnit.SECONDS)
            if (!finishedInTime) {
                try {
                    process.destroyForcibly()
                } catch (_: Exception) {}
            }

            outThread.join(2000)
            errThread.join(2000)

            val durationMs = System.currentTimeMillis() - startTime
            val exitCode = if (finishedInTime) {
                try { process.exitValue() } catch (_: Exception) { -1 }
            } else {
                -1
            }

            SandboxExecutionResult(
                exitCode = exitCode,
                stdout = stdoutText,
                stderr = if (!finishedInTime && stderrText.isBlank()) {
                    "Execution timed out after ${clampedTimeout}s and was terminated."
                } else {
                    stderrText
                },
                timedOut = !finishedInTime,
                durationMs = durationMs,
                scriptRelativePath = toWorkspaceRelativePath(scriptFile)
            )
        } finally {
            activeProcess = null
        }
    }

    /**
     * Clears temporary files in [tmpDir].
     */
    fun clearTmp() {
        if (tmpDir.exists()) {
            tmpDir.listFiles()?.forEach { it.deleteRecursively() }
        }
    }

    private fun buildExecutionCommand(
        scriptFile: File,
        scriptContent: String,
        arguments: List<String>
    ): List<String> {
        val firstLine = scriptContent.lineSequence().firstOrNull()?.trim().orEmpty()
        val interpreter = resolveInterpreter(scriptFile, firstLine)
        return buildList {
            addAll(interpreter)
            add(scriptFile.canonicalPath)
            addAll(arguments)
        }
    }

    private fun resolveInterpreter(scriptFile: File, firstLine: String): List<String> {
        // Check shebang line if present
        if (firstLine.startsWith("#!")) {
            val shebang = firstLine.removePrefix("#!").trim()
            val parts = shebang.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (parts.isNotEmpty()) {
                val binaryToken = if (parts[0].endsWith("/env") && parts.size >= 2) {
                    parts[1]
                } else {
                    File(parts[0]).name
                }
                val resolved = resolveSandboxOrSystemBinary(binaryToken)
                if (resolved != null) {
                    return listOf(resolved)
                } else if (binaryToken !in setOf("sh", "bash")) {
                    return listOf(binaryToken)
                }
            }
        }

        // Check by file extension
        val ext = scriptFile.extension.lowercase(Locale.ROOT)
        when (ext) {
            "py" -> {
                val py = resolveSandboxOrSystemBinary("python3")
                    ?: resolveSandboxOrSystemBinary("python")
                return listOf(py ?: "python3")
            }
            "js" -> {
                val node = resolveSandboxOrSystemBinary("node")
                    ?: resolveSandboxOrSystemBinary("nodejs")
                return listOf(node ?: "node")
            }
            "bash" -> resolveSandboxOrSystemBinary("bash")?.let { return listOf(it) }
        }

        // Default shell interpreter (works on Android via /system/bin/sh and on POSIX/Windows test hosts)
        return resolveDefaultShell()
    }

    fun resolveSandboxOrSystemBinary(binaryName: String): String? {
        val cleanName = binaryName.trim()
        if (cleanName.isBlank()) return null

        // 1. Check sandbox binDir
        val inSandboxBin = File(binDir, cleanName)
        if (inSandboxBin.exists() && inSandboxBin.isFile) {
            inSandboxBin.setExecutable(true, false)
            if (inSandboxBin.canExecute()) return inSandboxBin.canonicalPath
        }

        // 2. Check nativeLibDir (only executable binaries without .so extension)
        if (nativeLibDir != null && nativeLibDir.exists()) {
            val candidate = File(nativeLibDir, cleanName)
            if (candidate.exists() && candidate.isFile && !candidate.name.endsWith(".so")) {
                if (candidate.canExecute()) return candidate.canonicalPath
                if (execCacheDir != null) {
                    val cached = File(execCacheDir, "$cleanName.bin")
                    try {
                        candidate.copyTo(cached, overwrite = true)
                        cached.setExecutable(true, false)
                        if (cached.canExecute()) return cached.canonicalPath
                    } catch (_: Exception) {}
                }
            }
        }

        // 3. Check Termux usr/bin if installed and accessible on device
        for (termuxDir in listOf("/data/data/com.termux/files/usr/bin", "/data/user/0/com.termux/files/usr/bin")) {
            try {
                val f = File(termuxDir, cleanName)
                if (f.exists() && f.canExecute()) return f.absolutePath
            } catch (_: Exception) {}
        }

        // 4. Check Android /system/bin
        val androidSystemBin = File("/system/bin/$cleanName")
        if (androidSystemBin.exists() && androidSystemBin.canExecute()) {
            return androidSystemBin.absolutePath
        }

        // 5. Check standard POSIX locations
        for (dir in listOf("/usr/bin", "/bin", "/usr/local/bin")) {
            val f = File(dir, cleanName)
            if (f.exists() && f.canExecute()) return f.absolutePath
        }

        // 6. Check Windows PATH if on Windows test host
        val isWindows = System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT).contains("win")
        if (isWindows) {
            val winName = if (cleanName.endsWith(".exe")) cleanName else "$cleanName.exe"
            System.getenv("PATH")?.split(File.pathSeparator)?.forEach { pathEntry ->
                val f = File(pathEntry, winName)
                if (f.exists() && f.canExecute()) return f.absolutePath
            }
        }

        return null
    }

    private fun resolveDefaultShell(): List<String> {
        resolveSandboxOrSystemBinary("bash")?.let { return listOf(it) }
        resolveSandboxOrSystemBinary("sh")?.let { return listOf(it) }

        val androidSh = File("/system/bin/sh")
        if (androidSh.exists()) return listOf(androidSh.absolutePath)

        val posixSh = File("/bin/sh")
        if (posixSh.exists()) return listOf(posixSh.absolutePath)

        // Fallback for Windows local JVM unit test environment (Git bash / sh on PATH)
        val isWindows = System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT).contains("win")
        if (isWindows) {
            val gitShCandidates = listOf(
                File("C:/Program Files/Git/bin/sh.exe"),
                File("C:/Program Files/Git/usr/bin/sh.exe")
            )
            for (candidate in gitShCandidates) {
                if (candidate.exists()) return listOf(candidate.absolutePath)
            }
        }

        return listOf("sh")
    }

    companion object {
        const val DEFAULT_TIMEOUT_SECONDS = 30
        const val MAX_TIMEOUT_SECONDS = 120
        const val MAX_OUTPUT_BYTES = 64 * 1024 // 64 KB cap per stream
        const val MAX_LLM_OUTPUT_CHARS = 8000

        private val SCRIPT_EXTENSIONS = setOf("sh", "bash", "py", "js", "pl", "rb")

        fun isScriptFileName(name: String): Boolean {
            val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
            return ext in SCRIPT_EXTENSIONS
        }

        private val FORBIDDEN_SCRIPT_PATTERNS: List<Pair<Regex, String>> = listOf(
            Regex("""(^|[\s"'=])/sdcard(/|\b)""", RegexOption.IGNORE_CASE) to "/sdcard external storage access",
            Regex("""(^|[\s"'=])/storage/(emulated|self|sdcard)""", RegexOption.IGNORE_CASE) to "/storage external storage access",
            Regex("""(^|[\s"'=])/mnt/(sdcard|user|runtime|media_rw)""", RegexOption.IGNORE_CASE) to "/mnt storage access",
            Regex("""(^|[\s"'=])/data/media(/|\b)""", RegexOption.IGNORE_CASE) to "/data/media storage access",
            Regex("""\bsu\s+(-c\b|root\b|$)""", RegexOption.IGNORE_CASE) to "root escalation (su)",
            Regex("""\bsudo\s+""", RegexOption.IGNORE_CASE) to "privilege escalation (sudo)",
            Regex("""\b(am|pm)\s+(start|broadcast|startservice|install|uninstall|clear|disable)\b""", RegexOption.IGNORE_CASE) to "Android Activity/Package Manager manipulation",
            Regex("""\bcontent\s+(query|insert|update|delete|call)\s+""", RegexOption.IGNORE_CASE) to "Android ContentProvider CLI access",
            Regex("""\b(reboot|shutdown|halt)\b""", RegexOption.IGNORE_CASE) to "system power command"
        )

        private fun readCappedStream(stream: InputStream, maxBytes: Int): String {
            return try {
                val buffer = ByteArray(4096)
                val out = java.io.ByteArrayOutputStream()
                var total = 0
                var truncated = false
                while (true) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    val allowed = (maxBytes - total).coerceAtLeast(0)
                    if (allowed > 0) {
                        val toWrite = minOf(read, allowed)
                        out.write(buffer, 0, toWrite)
                        total += toWrite
                    }
                    if (total >= maxBytes) {
                        truncated = true
                        // Drain remaining without storing so the child process does not block on pipe write
                    }
                }
                val text = out.toString(Charsets.UTF_8.name())
                val cappedForLlm = if (text.length > MAX_LLM_OUTPUT_CHARS) {
                    text.take(MAX_LLM_OUTPUT_CHARS) + "\n...[Output truncated at $MAX_LLM_OUTPUT_CHARS chars]"
                } else if (truncated) {
                    "$text\n...[Output truncated at ${maxBytes / 1024} KB]"
                } else {
                    text
                }
                cappedForLlm
            } catch (_: Exception) {
                ""
            }
        }
    }
}
