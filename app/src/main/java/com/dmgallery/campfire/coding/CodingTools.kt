package com.dmgallery.campfire.coding

import android.content.Context
import android.os.Environment
import com.dmgallery.campfire.TurnGuard
import com.dmgallery.campfire.WebSearchTool
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * LiteRT-LM ToolSet for Campfire's Coding Agent Suite.
 *
 * Security & Isolation Guarantees:
 * 1. All workspace file operations (`createOrWriteScript`, `editSandboxFile`, `readSandboxFile`,
 *    `listSandboxFiles`, `searchSandboxCode`, `deleteSandboxFile`) are strictly jailed inside
 *    [TermuxSandbox.workspaceDir] (`filesDir/coding_sandbox/workspace`) and cannot affect phone files.
 * 2. Executing a Termux script (`runTermuxScript`) requires explicit user approval via
 *    [CodingApprovalGate] and executes strictly in-app inside the sandbox environment.
 * 3. Any operation that reaches outside the in-app sandbox (`codingWebSearch`,
 *    `searchInternalPhoneFiles`, `copyPhoneFileToSandbox`) requires explicit user approval via
 *    [CodingApprovalGate] before anything is run, and phone storage access is strictly read-only.
 * 4. Per-turn circuit breakers prevent small on-device models from getting stuck in infinite
 *    rewrite/re-run tool loops.
 */
class CodingTools(
    private val sandbox: TermuxSandbox,
    private val approvalGate: CodingApprovalGate,
    private val externalPhoneRootProvider: () -> File? = { defaultPhoneStorageRoot() },
    private val webSearchRunner: (String) -> String = { q ->
        WebSearchTool().webSearch(q)
    },
    private val turnGuard: TurnGuard? = null,
    private val onActivityLog: (String) -> Unit = {},
    private val onExecutionResult: (SandboxExecutionResult) -> Unit = {}
) : ToolSet {

    constructor(
        context: Context,
        approvalGate: CodingApprovalGate,
        turnGuard: TurnGuard? = null,
        onActivityLog: (String) -> Unit = {},
        onExecutionResult: (SandboxExecutionResult) -> Unit = {}
    ) : this(
        sandbox = TermuxSandbox(context),
        approvalGate = approvalGate,
        externalPhoneRootProvider = {
            Environment.getExternalStorageDirectory() ?: context.getExternalFilesDir(null)
        },
        webSearchRunner = { query ->
            WebSearchTool(
                turnGuard = turnGuard,
                onSources = onActivityLog
            ).webSearch(query)
        },
        turnGuard = turnGuard,
        onActivityLog = onActivityLog,
        onExecutionResult = onExecutionResult
    )

    private val scriptWritesInTurn = AtomicInteger(0)
    private val scriptRunsInTurn = AtomicInteger(0)
    private val lastWrittenContentHash = AtomicInteger(0)

    fun resetTurnCounters() {
        scriptWritesInTurn.set(0)
        scriptRunsInTurn.set(0)
        lastWrittenContentHash.set(0)
    }

    // =========================================================================
    // 1. In-App Sandbox Workspace Tools (Strictly isolated inside workspace/)
    // =========================================================================

    @Tool(
        description = "Create or overwrite a complete script or source code file inside the isolated in-app Termux sandbox workspace. " +
                "All files created here stay inside the app sandbox and never affect the user's phone files."
    )
    fun create_or_write_script(
        @ToolParam(description = "Relative file path inside the sandbox workspace, e.g. 'scripts/analyze.sh'") script_path: String,
        @ToolParam(description = "Full script or file contents. Use '#!/system/bin/sh' on line 1 for shell scripts.") content: String
    ): String = createOrWriteScript(scriptPath = script_path, content = content)

    fun createOrWriteScript(
        scriptPath: String,
        content: String
    ): String {
        return try {
            if (scriptWritesInTurn.get() >= MAX_SCRIPT_WRITES_PER_TURN) {
                onActivityLog("Circuit breaker: stopped excessive script rewrites")
                return "CIRCUIT BREAKER: Maximum script write limit ($MAX_SCRIPT_WRITES_PER_TURN) reached for this turn. " +
                        "STOP calling tools immediately and explain the current status to the user."
            }

            val sanitized = sandbox.sanitizeScriptContent(content)
            if (sanitized.isBlank()) {
                return "Cannot write an empty script file to '$scriptPath'. Provide the complete, valid script code in the content parameter."
            }
            val contentHash = (scriptPath.trim() + "::" + sanitized.trim()).hashCode()
            if (scriptWritesInTurn.get() > 0 && contentHash == lastWrittenContentHash.get()) {
                return "CIRCUIT BREAKER: You just wrote the exact same content to '$scriptPath'. " +
                        "Do not repeat identical tool calls; either run the script or respond to the user."
            }

            val safety = sandbox.validateScriptSafety(sanitized)
            if (!safety.isSafe) {
                return safety.violationReason
            }

            scriptWritesInTurn.incrementAndGet()
            lastWrittenContentHash.set(contentHash)

            val writtenFile = sandbox.writeWorkspaceFile(
                relativePath = scriptPath,
                content = sanitized,
                makeExecutable = true
            )
            val relPath = sandbox.toWorkspaceRelativePath(writtenFile)
            val lineCount = sanitized.lines().size
            val syntaxIssue = sandbox.checkShellSyntaxAndCompatibility(writtenFile)

            if (syntaxIssue != null) {
                onActivityLog("Syntax warning in $relPath")
                return "Saved '$relPath' ($lineCount lines), automatic syntax check found an issue:\n$syntaxIssue\n" +
                        "Fix this syntax issue once before calling runTermuxScript."
            }

            val pyCheckReport = if (writtenFile.extension.equals("py", ignoreCase = true)) {
                val problems = sandbox.checkPythonScript(writtenFile)
                if (problems.isNotEmpty()) {
                    onActivityLog("Static check warning in $relPath (${problems.size} issue(s))")
                }
                CodingFeedback.staticCheckReport(relPath, problems)
            } else {
                ""
            }

            onActivityLog("Sandbox file written: $relPath ($lineCount lines)")
            "Saved '$relPath' in the in-app Termux sandbox workspace ($lineCount lines, ${writtenFile.length()} bytes). " +
                    "Call run_termux_script('$relPath') when ready to request user permission to run it." +
                    pyCheckReport
        } catch (e: SecurityException) {
            e.message ?: "Sandbox security violation."
        } catch (t: Throwable) {
            "Could not write sandbox file '$scriptPath': ${t.message}"
        }
    }

    @Tool(
        description = "Edit an existing file inside the in-app Termux sandbox workspace by replacing an exact target block of text with replacement text."
    )
    fun edit_sandbox_file(
        @ToolParam(description = "Relative file path inside the sandbox workspace, e.g. 'scripts/analyze.sh'") file_path: String,
        @ToolParam(description = "Exact existing text block to find and replace (including indentation)") target_text: String,
        @ToolParam(description = "New text block to replace targetText with") replacement_text: String
    ): String = editSandboxFile(filePath = file_path, targetText = target_text, replacementText = replacement_text)

    fun editSandboxFile(
        filePath: String,
        targetText: String,
        replacementText: String
    ): String {
        if (targetText.isEmpty()) {
            return "targetText cannot be empty. Provide the exact lines to replace."
        }
        return try {
            if (scriptWritesInTurn.get() >= MAX_SCRIPT_WRITES_PER_TURN) {
                onActivityLog("Circuit breaker: stopped excessive file edits")
                return "CIRCUIT BREAKER: Maximum file write/edit limit ($MAX_SCRIPT_WRITES_PER_TURN) reached for this turn. " +
                        "STOP calling tools immediately and summarize the current state for the user."
            }

            val file = sandbox.resolveWorkspacePath(filePath, allowWorkspaceRoot = false)
            if (!file.exists() || !file.isFile) {
                return "File '$filePath' does not exist in the sandbox workspace."
            }

            val currentContent = file.readText(Charsets.UTF_8).replace("\r\n", "\n")
            val cleanTarget = CodingToolFallback.stripCodeDelimiters(targetText).let {
                if (!targetText.endsWith("\n") && it.endsWith("\n")) it.dropLast(1) else it
            }
            val cleanReplacement = CodingToolFallback.stripCodeDelimiters(replacementText).let {
                if (!replacementText.endsWith("\n") && it.endsWith("\n")) it.dropLast(1) else it
            }
            val rawTarget = targetText.replace("\r\n", "\n")
            val normalizedTarget = if (currentContent.contains(rawTarget)) rawTarget else cleanTarget.replace("\r\n", "\n")
            val normalizedReplacement = cleanReplacement.replace("\r\n", "\n")

            if (!currentContent.contains(normalizedTarget)) {
                return "Could not find the exact targetText in '$filePath'. Call read_sandbox_file('$filePath') first to verify exact contents."
            }

            val updatedContent = currentContent.replace(normalizedTarget, normalizedReplacement)
            val safety = sandbox.validateScriptSafety(updatedContent)
            if (!safety.isSafe) {
                return safety.violationReason
            }

            scriptWritesInTurn.incrementAndGet()
            file.writeText(updatedContent, Charsets.UTF_8)
            val relPath = sandbox.toWorkspaceRelativePath(file)
            val syntaxIssue = sandbox.checkShellSyntaxAndCompatibility(file)
            if (syntaxIssue != null) {
                onActivityLog("Syntax warning in $relPath")
                return "Updated '$relPath', but shell syntax check reported:\n$syntaxIssue"
            }

            val pyCheckReport = if (file.extension.equals("py", ignoreCase = true)) {
                val problems = sandbox.checkPythonScript(file)
                if (problems.isNotEmpty()) {
                    onActivityLog("Static check warning in $relPath (${problems.size} issue(s))")
                }
                CodingFeedback.staticCheckReport(relPath, problems)
            } else {
                ""
            }

            onActivityLog("Sandbox file edited: $relPath")
            "Updated '$relPath' in the in-app sandbox workspace." + pyCheckReport
        } catch (e: SecurityException) {
            e.message ?: "Sandbox security violation."
        } catch (t: Throwable) {
            "Could not edit sandbox file '$filePath': ${t.message}"
        }
    }

    @Tool(
        description = "Read lines from a file inside the in-app Termux sandbox workspace with line numbers."
    )
    fun read_sandbox_file(
        @ToolParam(description = "Relative file path inside the sandbox workspace, e.g. 'scripts/analyze.sh'") file_path: String,
        @ToolParam(description = "1-based start line number (default 1)") start_line: Int = 1,
        @ToolParam(description = "1-based inclusive end line number (default 200)") end_line: Int = 200
    ): String = readSandboxFile(filePath = file_path, startLine = start_line, endLine = end_line)

    fun readSandboxFile(
        filePath: String,
        startLine: Int = 1,
        endLine: Int = 200
    ): String {
        return try {
            val file = sandbox.resolveWorkspacePath(filePath, allowWorkspaceRoot = false)
            if (!file.exists() || !file.isFile) {
                return "File '$filePath' does not exist in the sandbox workspace."
            }

            val allLines = file.readLines(Charsets.UTF_8)
            if (allLines.isEmpty()) {
                return "File '${sandbox.toWorkspaceRelativePath(file)}' is empty (0 lines)."
            }

            val total = allLines.size
            val start = startLine.coerceIn(1, total)
            val end = endLine.coerceAtLeast(start).coerceAtMost(minOf(total, start + 299))

            val sb = StringBuilder()
            val relPath = sandbox.toWorkspaceRelativePath(file)
            sb.appendLine("=== $relPath (lines $start..$end of $total) ===")
            for (lineNum in start..end) {
                sb.appendLine("$lineNum: ${allLines[lineNum - 1]}")
            }
            onActivityLog("Sandbox file read: $relPath ($start..$end)")
            sb.toString().trimEnd()
        } catch (e: SecurityException) {
            e.message ?: "Sandbox security violation."
        } catch (t: Throwable) {
            "Could not read sandbox file '$filePath': ${t.message}"
        }
    }

    @Tool(
        description = "List files and directories inside the in-app Termux sandbox workspace."
    )
    fun list_sandbox_files(
        @ToolParam(description = "Optional relative subdirectory inside the sandbox workspace (leave empty for workspace root)") sub_directory: String = ""
    ): String = listSandboxFiles(subDirectory = sub_directory)

    fun listSandboxFiles(
        subDirectory: String = ""
    ): String {
        return try {
            val targetDir = sandbox.resolveWorkspacePath(subDirectory, allowWorkspaceRoot = true)
            if (!targetDir.exists()) {
                return "Directory '$subDirectory' does not exist in the sandbox workspace."
            }
            if (!targetDir.isDirectory) {
                return "'$subDirectory' is a file, not a directory."
            }

            val entries = targetDir.walkTopDown()
                .maxDepth(4)
                .filter { it != targetDir }
                .sortedBy { sandbox.toWorkspaceRelativePath(it) }
                .take(100)
                .toList()

            val relDir = sandbox.toWorkspaceRelativePath(targetDir)
            onActivityLog("Listed sandbox directory: $relDir (${entries.size} item(s))")

            if (entries.isEmpty()) {
                return "Sandbox workspace directory '$relDir' is empty."
            }

            buildString {
                appendLine("=== In-App Sandbox Workspace ($relDir) ===")
                for (entry in entries) {
                    val rel = sandbox.toWorkspaceRelativePath(entry)
                    if (entry.isDirectory) {
                        appendLine("[DIR]  $rel/")
                    } else {
                        appendLine("[FILE] $rel (${entry.length()} bytes)")
                    }
                }
            }.trimEnd()
        } catch (e: SecurityException) {
            e.message ?: "Sandbox security violation."
        } catch (t: Throwable) {
            "Could not list sandbox files: ${t.message}"
        }
    }

    @Tool(
        description = "Search for text or code patterns across files inside the in-app Termux sandbox workspace."
    )
    fun search_sandbox_code(
        @ToolParam(description = "Text or keyword to search for inside sandbox files") query: String,
        @ToolParam(description = "Optional file extension filter, e.g. 'py' or 'sh' (leave empty for all files)") file_extension_filter: String = ""
    ): String = searchSandboxCode(query = query, fileExtensionFilter = file_extension_filter)

    fun searchSandboxCode(
        query: String,
        fileExtensionFilter: String = ""
    ): String {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return "Search query cannot be empty."

        return try {
            val extFilter = fileExtensionFilter.trim().trimStart('.').lowercase(Locale.ROOT)
            val root = sandbox.resolveWorkspacePath("", allowWorkspaceRoot = true)
            val matches = mutableListOf<String>()

            root.walkTopDown()
                .filter { it.isFile && it.length() <= 512 * 1024 }
                .filter { extFilter.isEmpty() || it.extension.lowercase(Locale.ROOT) == extFilter }
                .forEach { file ->
                    if (matches.size >= 40) return@forEach
                    val rel = sandbox.toWorkspaceRelativePath(file)
                    try {
                        file.useLines(Charsets.UTF_8) { lines ->
                            lines.forEachIndexed { idx, line ->
                                if (matches.size < 40 && line.contains(cleanQuery, ignoreCase = true)) {
                                    matches.add("$rel:${idx + 1}: ${line.trim().take(160)}")
                                }
                            }
                        }
                    } catch (_: Exception) {
                        // Skip non-UTF8 binary files
                    }
                }

            onActivityLog("Sandbox code search '$cleanQuery': ${matches.size} match(es)")
            if (matches.isEmpty()) {
                "No matches found for '$cleanQuery' in the sandbox workspace."
            } else {
                "Matches in sandbox workspace:\n" + matches.joinToString("\n")
            }
        } catch (t: Throwable) {
            "Could not search sandbox workspace: ${t.message}"
        }
    }

    @Tool(
        description = "Delete a file inside the in-app Termux sandbox workspace."
    )
    fun delete_sandbox_file(
        @ToolParam(description = "Relative file path inside the sandbox workspace to delete") file_path: String
    ): String = deleteSandboxFile(filePath = file_path)

    fun deleteSandboxFile(
        filePath: String
    ): String {
        return try {
            val file = sandbox.resolveWorkspacePath(filePath, allowWorkspaceRoot = false)
            if (!file.exists()) {
                return "File '$filePath' does not exist in the sandbox workspace."
            }
            val relPath = sandbox.toWorkspaceRelativePath(file)
            val deleted = if (file.isDirectory) file.deleteRecursively() else file.delete()
            if (deleted) {
                onActivityLog("Deleted sandbox path: $relPath")
                "Deleted '$relPath' from the sandbox workspace."
            } else {
                "Failed to delete '$relPath'."
            }
        } catch (e: SecurityException) {
            e.message ?: "Sandbox security violation."
        } catch (t: Throwable) {
            "Could not delete '$filePath': ${t.message}"
        }
    }

    // =========================================================================
    // 2. Gated In-App Termux Script Execution (Requires User Permission)
    // =========================================================================

    @Tool(
        description = "Execute a script inside the isolated in-app Termux sandbox. " +
                "Always prompts the user for permission before running. " +
                "Runs strictly in-app and cannot affect the phone's external files."
    )
    fun run_termux_script(
        @ToolParam(description = "Relative path to the script inside the sandbox workspace, e.g. 'scripts/build.sh'") script_path: String,
        @ToolParam(description = "Optional space-separated command line arguments to pass to the script") arguments: String = "",
        @ToolParam(description = "Maximum execution timeout in seconds (1 to 120, default 30)") timeout_seconds: Int = 30
    ): String = runTermuxScript(scriptPath = script_path, arguments = arguments, timeoutSeconds = timeout_seconds)

    fun runTermuxScript(
        scriptPath: String,
        arguments: String = "",
        timeoutSeconds: Int = 30
    ): String {
        return try {
            if (scriptRunsInTurn.get() >= MAX_SCRIPT_RUNS_PER_TURN) {
                onActivityLog("Circuit breaker: max script runs ($MAX_SCRIPT_RUNS_PER_TURN) reached")
                return "CIRCUIT BREAKER: Maximum script execution limit ($MAX_SCRIPT_RUNS_PER_TURN runs per turn) reached. " +
                        "STOP calling tools immediately and explain the current script output or error to the user."
            }

            val scriptFile = sandbox.resolveWorkspacePath(scriptPath, allowWorkspaceRoot = false)
            if (!scriptFile.exists() || !scriptFile.isFile) {
                return "Script '$scriptPath' not found in the sandbox workspace. Call create_or_write_script first."
            }

            val relPath = sandbox.toWorkspaceRelativePath(scriptFile)
            val scriptContent = scriptFile.readText(Charsets.UTF_8)
            val argList = parseCommandArguments(arguments)

            // Static sandbox safety verification before prompting user
            val safety = sandbox.validateScriptSafety(scriptContent, argList)
            if (!safety.isSafe) {
                onActivityLog("Blocked unsafe script '$relPath'")
                return safety.violationReason
            }

            val argSummary = if (argList.isEmpty()) "(no arguments)" else argList.joinToString(" ")
            val decision = approvalGate.requestApprovalBlocking(
                CodingApprovalRequest(
                    type = CodingApprovalType.RUN_TERMUX_SCRIPT,
                    title = "Run Termux Script in Sandbox?",
                    summary = "Script: $relPath\nArguments: $argSummary\nTimeout: ${timeoutSeconds.coerceIn(1, 120)}s",
                    payloadPreview = scriptContent,
                    payloadLabel = "Script Content ($relPath)",
                    isPayloadEditable = true
                )
            )

            if (!decision.approved) {
                onActivityLog("User denied Termux script execution: $relPath")
                return "Refused: The user denied permission to run script '$relPath'. " +
                        "Do not retry running this script automatically; ask the user how they would like to proceed."
            }

            val finalScriptContent = decision.editedPayload?.takeIf { it.isNotBlank() } ?: scriptContent
            val postEditSafety = sandbox.validateScriptSafety(finalScriptContent, argList)
            if (!postEditSafety.isSafe) {
                return postEditSafety.violationReason
            }

            val runCount = scriptRunsInTurn.incrementAndGet()
            val result = sandbox.executeScript(
                scriptRelativePath = relPath,
                arguments = argList,
                timeoutSeconds = timeoutSeconds,
                overrideScriptContent = finalScriptContent
            )
            onExecutionResult(result)
            onActivityLog("Executed Termux script '$relPath' (exit=${result.exitCode}, ${result.durationMs}ms)")

            val baseReport = buildString {
                append(result.toToolReport())
                if (result.exitCode != 0) {
                    CodingFeedback.errorSnippet(sandbox, result.stderr)?.let { snippet ->
                        append("\n\n")
                        append(snippet)
                    }
                }
            }
            if (result.exitCode != 0 && runCount >= MAX_SCRIPT_RUNS_PER_TURN) {
                "$baseReport\n\n[CIRCUIT BREAKER: This was attempt $runCount of $MAX_SCRIPT_RUNS_PER_TURN in this turn. " +
                        "Do NOT rewrite or re-run the script again automatically. STOP calling tools and explain the error to the user.]"
            } else {
                baseReport
            }
        } catch (e: SecurityException) {
            e.message ?: "Sandbox security violation."
        } catch (t: Throwable) {
            "Failed to execute Termux script '$scriptPath': ${t.message}"
        }
    }

    // =========================================================================
    // 3. Gated Outside-App Actions (Require Explicit User Approval First)
    // =========================================================================

    @Tool(
        description = "Search the web for programming documentation, API specifications, or error messages. " +
                "Because this accesses the internet outside the app sandbox, it requires explicit user approval before running."
    )
    fun coding_web_search(
        @ToolParam(description = "Plain text search query, e.g. 'Kotlin coroutines Flow stateIn documentation'") query: String
    ): String = codingWebSearch(query = query)

    fun codingWebSearch(
        query: String
    ): String {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return "Search query cannot be empty."

        val decision = approvalGate.requestApprovalBlocking(
            CodingApprovalRequest(
                type = CodingApprovalType.WEB_SEARCH,
                title = "Allow Coding Agent Web Search?",
                summary = "The Coding Agent wants to search the internet outside the sandbox.",
                payloadPreview = cleanQuery,
                payloadLabel = "Search Query",
                isPayloadEditable = true
            )
        )

        if (!decision.approved) {
            onActivityLog("User denied coding web search: \"$cleanQuery\"")
            return "Refused: The user denied permission to run web search for '$cleanQuery'. " +
                    "Continue using your internal knowledge or ask the user for guidance."
        }

        val finalQuery = decision.editedPayload?.trim()?.takeIf { it.isNotBlank() } ?: cleanQuery
        turnGuard?.isWebSearchTurn = true
        onActivityLog("Approved coding web search: \"$finalQuery\"")
        return webSearchRunner(finalQuery)
    }

    @Tool(
        description = "Search internal phone files outside the coding sandbox by filename or text content (strictly read-only). " +
                "Requires explicit user approval before any file search is run."
    )
    fun search_internal_phone_files(
        @ToolParam(description = "Filename or text keyword to search for, e.g. 'config.json' or 'TODO'") name_or_text_query: String,
        @ToolParam(description = "Optional relative subfolder inside phone storage, e.g. 'Download' or 'Documents' (leave empty for root)") subfolder_hint: String = ""
    ): String = searchInternalPhoneFiles(nameOrTextQuery = name_or_text_query, subfolderHint = subfolder_hint)

    fun searchInternalPhoneFiles(
        nameOrTextQuery: String,
        subfolderHint: String = ""
    ): String {
        val cleanQuery = nameOrTextQuery.trim()
        if (cleanQuery.isBlank()) return "Search query cannot be empty."

        val phoneRoot = externalPhoneRootProvider()
            ?: return "Internal phone storage is unavailable."

        val targetDir = try {
            resolveReadOnlyPhonePath(phoneRoot, subfolderHint, allowRoot = true)
        } catch (e: SecurityException) {
            return e.message ?: "Invalid subfolder path."
        }

        val scopeDisplay = if (subfolderHint.isBlank()) {
            phoneRoot.absolutePath
        } else {
            "${phoneRoot.absolutePath}/${subfolderHint.trim().trimStart('/')}"
        }

        val decision = approvalGate.requestApprovalBlocking(
            CodingApprovalRequest(
                type = CodingApprovalType.INTERNAL_FILE_SEARCH,
                title = "Allow Internal Phone File Search?",
                summary = "The Coding Agent is requesting read-only permission to search files on your phone outside the sandbox.\nDirectory Scope: $scopeDisplay",
                payloadPreview = cleanQuery,
                payloadLabel = "Filename / Content Query",
                isPayloadEditable = true
            )
        )

        if (!decision.approved) {
            onActivityLog("User denied internal phone file search: \"$cleanQuery\"")
            return "Refused: The user denied permission to search internal phone files for '$cleanQuery'. " +
                    "Do not retry without explicit user instruction."
        }

        val finalQuery = decision.editedPayload?.trim()?.takeIf { it.isNotBlank() } ?: cleanQuery
        if (!targetDir.exists() || !targetDir.isDirectory) {
            return "Directory '$subfolderHint' does not exist or is not accessible."
        }

        return try {
            val matches = mutableListOf<String>()
            val rootCanonical = phoneRoot.canonicalFile.path
            val prefix = if (rootCanonical.endsWith(File.separator)) rootCanonical else rootCanonical + File.separator

            targetDir.walkTopDown()
                .maxDepth(5)
                .onEnter { dir -> !dir.name.startsWith(".") && !dir.name.equals("Android", ignoreCase = true) }
                .filter { it.isFile && !it.name.startsWith(".") }
                .forEach { file ->
                    if (matches.size >= 25) return@forEach
                    val relPath = file.canonicalFile.path.removePrefix(prefix).replace('\\', '/')
                    if (file.name.contains(finalQuery, ignoreCase = true)) {
                        matches.add("[FILE MATCH] $relPath (${file.length()} bytes)")
                    } else if (file.length() <= 256 * 1024 && isLikelyTextFile(file)) {
                        try {
                            file.useLines(Charsets.UTF_8) { lines ->
                                lines.forEachIndexed { idx, line ->
                                    if (matches.size < 25 && line.contains(finalQuery, ignoreCase = true)) {
                                        matches.add("[CONTENT MATCH] $relPath:${idx + 1}: ${line.trim().take(120)}")
                                    }
                                }
                            }
                        } catch (_: Exception) {}
                    }
                }

            onActivityLog("Approved internal file search '$finalQuery': ${matches.size} match(es)")
            if (matches.isEmpty()) {
                "No matching files found for '$finalQuery' in '$scopeDisplay'."
            } else {
                "Read-only phone file search results:\n" + matches.joinToString("\n")
            }
        } catch (t: Throwable) {
            "Could not search phone files: ${t.message}"
        }
    }

    @Tool(
        description = "Copy a file from internal phone storage into the isolated in-app Termux sandbox workspace so you can read or modify the sandbox copy without affecting the original phone file. Requires explicit user approval."
    )
    fun copy_phone_file_to_sandbox(
        @ToolParam(description = "Relative file path on phone storage, e.g. 'Download/sample.py'") phone_file_relative_path: String,
        @ToolParam(description = "Destination relative path inside the in-app sandbox workspace, e.g. 'imported/sample.py'") sandbox_destination_path: String
    ): String = copyPhoneFileToSandbox(phoneFileRelativePath = phone_file_relative_path, sandboxDestinationPath = sandbox_destination_path)

    fun copyPhoneFileToSandbox(
        phoneFileRelativePath: String,
        sandboxDestinationPath: String
    ): String {
        val phoneRoot = externalPhoneRootProvider()
            ?: return "Internal phone storage is unavailable."

        return try {
            val sourceFile = resolveReadOnlyPhonePath(phoneRoot, phoneFileRelativePath, allowRoot = false)
            val destFile = sandbox.resolveWorkspacePath(sandboxDestinationPath, allowWorkspaceRoot = false)
            val destRel = sandbox.toWorkspaceRelativePath(destFile)

            val decision = approvalGate.requestApprovalBlocking(
                CodingApprovalRequest(
                    type = CodingApprovalType.INTERNAL_FILE_IMPORT,
                    title = "Allow Copying Phone File to Sandbox?",
                    summary = "The Coding Agent wants to copy a file from your phone into the isolated in-app sandbox (original file on your phone will NOT be modified).",
                    payloadPreview = "From Phone: ${sourceFile.absolutePath}\nTo Sandbox: $destRel",
                    payloadLabel = "File Copy Details",
                    isPayloadEditable = false
                )
            )

            if (!decision.approved) {
                onActivityLog("User denied phone file import: $phoneFileRelativePath")
                return "Refused: The user denied permission to copy '$phoneFileRelativePath' into the sandbox."
            }

            if (!sourceFile.exists() || !sourceFile.isFile) {
                return "Source file '$phoneFileRelativePath' does not exist."
            }
            if (sourceFile.length() > MAX_IMPORT_FILE_BYTES) {
                return "Source file exceeds maximum import size (${MAX_IMPORT_FILE_BYTES / (1024 * 1024)} MB)."
            }

            destFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
            sourceFile.copyTo(destFile, overwrite = true)
            onActivityLog("Imported phone file to sandbox: $destRel (${destFile.length()} bytes)")
            "Copied '$phoneFileRelativePath' into sandbox workspace at '$destRel' (${destFile.length()} bytes). Original phone file remains untouched."
        } catch (e: SecurityException) {
            e.message ?: "Security violation."
        } catch (t: Throwable) {
            "Could not copy phone file to sandbox: ${t.message}"
        }
    }

    companion object {
        const val MAX_SCRIPT_WRITES_PER_TURN = 3
        const val MAX_SCRIPT_RUNS_PER_TURN = 2
        private const val MAX_IMPORT_FILE_BYTES = 2L * 1024L * 1024L // 2 MB

        private val TEXT_EXTENSIONS = setOf(
            "txt", "md", "json", "xml", "yaml", "yml", "toml", "ini", "cfg", "conf",
            "sh", "bash", "py", "js", "ts", "kt", "kts", "java", "c", "cpp", "h", "hpp",
            "rs", "go", "rb", "php", "html", "css", "sql", "csv", "gradle", "properties"
        )

        private fun isLikelyTextFile(file: File): Boolean {
            val ext = file.extension.lowercase(Locale.ROOT)
            return ext in TEXT_EXTENSIONS
        }

        private fun defaultPhoneStorageRoot(): File? {
            return try {
                Environment.getExternalStorageDirectory()
            } catch (_: Throwable) {
                null
            }
        }

        internal fun resolveReadOnlyPhonePath(
            phoneRoot: File,
            rawRelative: String,
            allowRoot: Boolean
        ): File {
            val trimmed = rawRelative.trim().trimStart('/', '\\')
            if (trimmed.contains('\u0000')) {
                throw SecurityException("Null byte in path.")
            }
            if (trimmed.isEmpty()) {
                if (allowRoot) return phoneRoot.canonicalFile
                throw SecurityException("A file path is required.")
            }
            val rootCanonical = phoneRoot.canonicalFile
            val candidate = File(rootCanonical, trimmed).canonicalFile
            val rootPath = rootCanonical.path
            val prefix = if (rootPath.endsWith(File.separator)) rootPath else rootPath + File.separator
            val isInside = (allowRoot && candidate.path == rootPath) || candidate.path.startsWith(prefix)
            if (!isInside) {
                throw SecurityException("Path '$rawRelative' escapes the allowed phone storage root.")
            }
            return candidate
        }

        internal fun parseCommandArguments(rawArgs: String): List<String> {
            val trimmed = rawArgs.trim()
            if (trimmed.isEmpty()) return emptyList()
            val args = mutableListOf<String>()
            val current = StringBuilder()
            var inSingleQuote = false
            var inDoubleQuote = false
            var escaped = false

            for (ch in trimmed) {
                when {
                    escaped -> {
                        current.append(ch)
                        escaped = false
                    }
                    ch == '\\' && !inSingleQuote -> {
                        escaped = true
                    }
                    ch == '\'' && !inDoubleQuote -> {
                        inSingleQuote = !inSingleQuote
                    }
                    ch == '"' && !inSingleQuote -> {
                        inDoubleQuote = !inDoubleQuote
                    }
                    ch.isWhitespace() && !inSingleQuote && !inDoubleQuote -> {
                        if (current.isNotEmpty()) {
                            args.add(current.toString())
                            current.clear()
                        }
                    }
                    else -> current.append(ch)
                }
            }
            if (current.isNotEmpty()) {
                args.add(current.toString())
            }
            return args
        }
    }
}
