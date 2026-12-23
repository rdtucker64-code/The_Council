package com.dmgallery.campfire.coding

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dmgallery.campfire.LlmEngineManager
import com.dmgallery.campfire.RepetitionGuard
import com.dmgallery.campfire.TurnGuard
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import com.google.ai.edge.litertlm.ToolProvider
import com.google.ai.edge.litertlm.tool
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

/**
 * Navigation tabs within the Coding Agent Suite.
 */
enum class CodingSuiteTab {
    HOME,
    AGENT_CHAT,
    WORKSPACE_FILES,
    TERMUX_CONSOLE
}

/**
 * Single message turn inside the Coding Agent chat session.
 */
data class CodingChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val fromUser: Boolean,
    val text: String,
    val thinking: String = "",
    val toolActivities: List<String> = emptyList(),
    val scriptPath: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Entry in the Sandbox Workspace file list.
 */
data class WorkspaceFileItem(
    val relativePath: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val isScript: Boolean
)

/**
 * ViewModel for Campfire's Coding Agent Suite.
 *
 * Connects the isolated in-app [TermuxSandbox], [CodingApprovalGate], [CodingTools], and
 * [CodingPrompt] directly to the shared [LlmEngineManager].
 */
class CodingViewModel(app: Application) : AndroidViewModel(app) {

    val sandbox = TermuxSandbox(app)
    val approvalGate = CodingApprovalGate()
    private val turnGuard = TurnGuard()

    var currentTab by mutableStateOf(CodingSuiteTab.HOME)
        private set

    val messages = mutableStateListOf<CodingChatMessage>()
    val workspaceFiles = mutableStateListOf<WorkspaceFileItem>()
    val consoleHistory = mutableStateListOf<SandboxExecutionResult>()
    val liveToolPills = mutableStateListOf<String>()

    var isBusy by mutableStateOf(false)
        private set

    var isRunningScript by mutableStateOf(false)
        private set

    var runningScriptPath by mutableStateOf<String?>(null)
        private set

    private var runningScriptJob: Job? = null

    var statusText by mutableStateOf("Ready")
        private set

    var isThinkingEnabled by mutableStateOf(CodingPrompt.DEFAULT_THINKING_ENABLED)
        private set

    fun toggleThinking() {
        isThinkingEnabled = !isThinkingEnabled
    }

    var selectedFileRelativePath by mutableStateOf<String?>(null)
        private set

    var editorContent by mutableStateOf("")
        private set

    var editorStatusMessage by mutableStateOf<String?>(null)
        private set

    private var activeGenerationJob: Job? = null
    @Volatile
    private var activeConversation: Conversation? = null

    init {
        refreshWorkspaceFiles()
    }

    fun navigateToTab(tab: CodingSuiteTab) {
        if (tab == CodingSuiteTab.WORKSPACE_FILES || tab == CodingSuiteTab.HOME) {
            refreshWorkspaceFiles()
        }
        currentTab = tab
    }

    /**
     * Immediately stops an active Coding Agent generation or tool loop.
     */
    fun stopGeneration() {
        try {
            approvalGate.resolve(CodingApprovalDecision(approved = false))
        } catch (_: Throwable) {}
        try {
            activeConversation?.cancelProcess()
        } catch (_: Throwable) {}
        activeConversation = null
        activeGenerationJob?.cancel(CancellationException("Stopped by user"))
        activeGenerationJob = null
        isBusy = false
        statusText = "Stopped by user"
    }

    fun refreshWorkspaceFiles() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val root = sandbox.resolveWorkspacePath("", allowWorkspaceRoot = true)
                val items = root.walkTopDown()
                    .maxDepth(5)
                    .filter { it.isFile }
                    .map { file ->
                        val rel = sandbox.toWorkspaceRelativePath(file)
                        WorkspaceFileItem(
                            relativePath = rel,
                            sizeBytes = file.length(),
                            lastModified = file.lastModified(),
                            isScript = TermuxSandbox.isScriptFileName(file.name)
                        )
                    }
                    .sortedBy { it.relativePath }
                    .toList()

                withContext(Dispatchers.Main) {
                    workspaceFiles.clear()
                    workspaceFiles.addAll(items)
                    if (selectedFileRelativePath != null && items.none { it.relativePath == selectedFileRelativePath }) {
                        selectedFileRelativePath = null
                        editorContent = ""
                    }
                }
            } catch (_: Throwable) {}
        }
    }

    fun openWorkspaceFile(relativePath: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val file = sandbox.resolveWorkspacePath(relativePath, allowWorkspaceRoot = false)
                if (file.exists() && file.isFile) {
                    val text = file.readText(Charsets.UTF_8)
                    withContext(Dispatchers.Main) {
                        selectedFileRelativePath = sandbox.toWorkspaceRelativePath(file)
                        editorContent = text
                        editorStatusMessage = null
                    }
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    editorStatusMessage = "Could not open file: ${t.message}"
                }
            }
        }
    }

    fun updateEditorContent(newText: String) {
        editorContent = newText
        editorStatusMessage = null
    }

    fun closeWorkspaceFileEditor() {
        selectedFileRelativePath = null
        editorContent = ""
        editorStatusMessage = null
    }

    fun saveCurrentEditorFile() {
        val path = selectedFileRelativePath ?: return
        val contentToSave = editorContent
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val safety = sandbox.validateScriptSafety(contentToSave)
                if (!safety.isSafe) {
                    withContext(Dispatchers.Main) {
                        editorStatusMessage = safety.violationReason
                    }
                    return@launch
                }
                val file = sandbox.writeWorkspaceFile(path, contentToSave, makeExecutable = true)
                val syntaxMsg = sandbox.checkShellSyntaxAndCompatibility(file)
                withContext(Dispatchers.Main) {
                    editorStatusMessage = if (syntaxMsg != null) {
                        "Saved (${file.length()} bytes) — Warning: $syntaxMsg"
                    } else {
                        "Saved ${sandbox.toWorkspaceRelativePath(file)} (${file.length()} bytes)"
                    }
                }
                refreshWorkspaceFiles()
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    editorStatusMessage = "Failed to save: ${t.message}"
                }
            }
        }
    }

    fun createNewSandboxFile(relativePath: String, initialContent: String) {
        val cleanPath = relativePath.trim()
        if (cleanPath.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val defaultBody = initialContent.ifBlank {
                    if (cleanPath.endsWith(".py")) {
                        "#!/usr/bin/env python3\n\ndef main():\n    print(\"Hello from Campfire Python Sandbox!\")\n\nif __name__ == \"__main__\":\n    main()\n"
                    } else {
                        "#!/system/bin/sh\n\necho \"Hello from Campfire Termux Sandbox!\"\n"
                    }
                }
                val safety = sandbox.validateScriptSafety(defaultBody)
                if (!safety.isSafe) {
                    withContext(Dispatchers.Main) {
                        editorStatusMessage = safety.violationReason
                    }
                    return@launch
                }
                val file = sandbox.writeWorkspaceFile(cleanPath, defaultBody, makeExecutable = true)
                val rel = sandbox.toWorkspaceRelativePath(file)
                refreshWorkspaceFiles()
                withContext(Dispatchers.Main) {
                    selectedFileRelativePath = rel
                    editorContent = defaultBody
                    editorStatusMessage = "Created $rel"
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    editorStatusMessage = "Could not create file: ${t.message}"
                }
            }
        }
    }

    fun deleteWorkspaceFile(relativePath: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val file = sandbox.resolveWorkspacePath(relativePath, allowWorkspaceRoot = false)
                if (file.exists()) {
                    file.delete()
                }
                refreshWorkspaceFiles()
            } catch (_: Throwable) {}
        }
    }

    /**
     * Immediately stops any currently running sandbox script (both process and Chaquopy thread).
     */
    fun stopRunningScript() {
        val target = runningScriptPath ?: "script"
        sandbox.stopRunningExecution()
        runningScriptJob?.cancel(CancellationException("Stopped by user"))
        runningScriptJob = null
        isRunningScript = false
        runningScriptPath = null
        statusText = "Stopped $target"
        val stoppedResult = SandboxExecutionResult(
            exitCode = 137,
            stdout = "",
            stderr = "[Execution stopped by user]",
            timedOut = false,
            durationMs = 0,
            scriptRelativePath = target
        )
        consoleHistory.add(0, stoppedResult)
    }

    /**
     * Executes an interactive shell command or Python snippet directly from the Termux Sandbox Console.
     */
    fun executeConsoleCommand(rawCommand: String) {
        val trimmed = rawCommand.trim()
        if (trimmed.isBlank() || isRunningScript) return

        runningScriptJob?.cancel()
        val job = viewModelScope.launch(Dispatchers.IO) {
            val displayTag = if (trimmed.length > 28) trimmed.take(28) + "..." else trimmed
            try {
                withContext(Dispatchers.Main) {
                    isRunningScript = true
                    runningScriptPath = displayTag
                    statusText = "Running console command..."
                }

                val result = if (trimmed.startsWith("python ") || trimmed.startsWith("python3 ")) {
                    val parts = trimmed.split(Regex("\\s+"), limit = 2)
                    val rest = if (parts.size > 1) parts[1].trim() else ""
                    if (rest.startsWith("-c ") || rest.startsWith("-c\"") || rest.startsWith("-c'")) {
                        val pyCode = rest.removePrefix("-c").trim().trim('"', '\'')
                        val f = sandbox.writeWorkspaceFile("_console_cmd.py", pyCode)
                        sandbox.executeScript(sandbox.toWorkspaceRelativePath(f))
                    } else {
                        val scriptTarget = rest.substringBefore(' ').trim()
                        val scriptArgs = rest.substringAfter(' ', "").trim()
                        val argsList = if (scriptArgs.isNotBlank()) scriptArgs.split(Regex("\\s+")) else emptyList()
                        sandbox.executeScript(scriptTarget, argsList)
                    }
                } else if (trimmed.contains('\n') || trimmed.startsWith("print(") || trimmed.startsWith("import ") ||
                    trimmed.startsWith("def ") || trimmed.startsWith("class ") || trimmed.endsWith(".py")
                ) {
                    // Python code executed via Chaquopy CPython
                    val f = sandbox.writeWorkspaceFile("_console_cmd.py", trimmed)
                    sandbox.executeScript(sandbox.toWorkspaceRelativePath(f))
                } else {
                    // Shell command (e.g. ls, pwd, cat, echo, sh, etc.)
                    val shellContent = "#!/system/bin/sh\n$trimmed\n"
                    val f = sandbox.writeWorkspaceFile("_console_cmd.sh", shellContent, makeExecutable = true)
                    sandbox.executeScript(sandbox.toWorkspaceRelativePath(f))
                }

                withContext(Dispatchers.Main) {
                    consoleHistory.add(0, result)
                    statusText = "Console (EXIT ${result.exitCode})"
                }
                refreshWorkspaceFiles()
            } catch (_: CancellationException) {
                withContext(Dispatchers.Main) {
                    statusText = "Command cancelled"
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    val errResult = SandboxExecutionResult(
                        exitCode = 1,
                        stdout = "",
                        stderr = "Console execution error: ${t.localizedMessage ?: t.message}",
                        timedOut = false,
                        durationMs = 0,
                        scriptRelativePath = displayTag
                    )
                    consoleHistory.add(0, errResult)
                    statusText = "Error running command"
                }
            } finally {
                withContext(Dispatchers.Main) {
                    isRunningScript = false
                    runningScriptPath = null
                    runningScriptJob = null
                }
            }
        }
        runningScriptJob = job
    }

    /**
     * Runs a script in the in-app Termux sandbox after requesting user approval via [approvalGate].
     */
    fun runScriptWithApproval(relativePath: String, rawArguments: String = "") {
        runningScriptJob?.cancel()
        val job = viewModelScope.launch(Dispatchers.IO) {
            try {
                val scriptFile = sandbox.resolveWorkspacePath(relativePath, allowWorkspaceRoot = false)
                if (!scriptFile.exists() || !scriptFile.isFile) {
                    withContext(Dispatchers.Main) {
                        editorStatusMessage = "Script '$relativePath' not found."
                    }
                    return@launch
                }

                val relPath = sandbox.toWorkspaceRelativePath(scriptFile)
                val content = scriptFile.readText(Charsets.UTF_8)
                if (content.isBlank()) {
                    withContext(Dispatchers.Main) {
                        editorStatusMessage = "Script '$relPath' is empty (0 bytes). Add code before running."
                        statusText = "Error: Script '$relPath' is empty"
                    }
                    return@launch
                }

                val args = CodingTools.parseCommandArguments(rawArguments)

                val safety = sandbox.validateScriptSafety(content, args)
                if (!safety.isSafe) {
                    withContext(Dispatchers.Main) {
                        editorStatusMessage = safety.violationReason
                    }
                    return@launch
                }

                val decision = approvalGate.requestApprovalSuspend(
                    CodingApprovalRequest(
                        type = CodingApprovalType.RUN_TERMUX_SCRIPT,
                        title = "Run Termux Script in Sandbox?",
                        summary = "Script: $relPath\nArguments: ${if (args.isEmpty()) "(none)" else args.joinToString(" ")}",
                        payloadPreview = content,
                        payloadLabel = "Script Content ($relPath)",
                        isPayloadEditable = true
                    )
                )

                if (!decision.approved) {
                    withContext(Dispatchers.Main) {
                        editorStatusMessage = "Execution cancelled by user."
                    }
                    return@launch
                }

                val finalContent = decision.editedPayload?.takeIf { it.isNotBlank() } ?: content
                if (finalContent.isBlank()) {
                    withContext(Dispatchers.Main) {
                        editorStatusMessage = "Script content is empty. Add code before running."
                    }
                    return@launch
                }

                val postEditSafety = sandbox.validateScriptSafety(finalContent, args)
                if (!postEditSafety.isSafe) {
                    withContext(Dispatchers.Main) {
                        editorStatusMessage = postEditSafety.violationReason
                    }
                    return@launch
                }

                withContext(Dispatchers.Main) {
                    isRunningScript = true
                    runningScriptPath = relPath
                    statusText = "Running $relPath..."
                }

                val result = sandbox.executeScript(
                    scriptRelativePath = relPath,
                    arguments = args,
                    timeoutSeconds = TermuxSandbox.DEFAULT_TIMEOUT_SECONDS,
                    overrideScriptContent = finalContent
                )

                withContext(Dispatchers.Main) {
                    consoleHistory.add(0, result)
                    statusText = "Ran $relPath (EXIT ${result.exitCode})"
                    currentTab = CodingSuiteTab.TERMUX_CONSOLE
                    val lastModelIdx = messages.indexOfLast { !it.fromUser }
                    if (lastModelIdx in messages.indices) {
                        val existing = messages[lastModelIdx]
                        val updatedActs = existing.toolActivities + "Ran $relPath (exit ${result.exitCode}, ${result.durationMs}ms)"
                        messages[lastModelIdx] = existing.copy(
                            toolActivities = updatedActs,
                            scriptPath = existing.scriptPath ?: relPath
                        )
                    }
                }
                refreshWorkspaceFiles()
            } catch (_: CancellationException) {
                withContext(Dispatchers.Main) {
                    statusText = "Script stopped by user"
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    statusText = "Execution error: ${t.message}"
                    editorStatusMessage = "Execution error: ${t.message}"
                }
            } finally {
                withContext(Dispatchers.Main) {
                    isRunningScript = false
                    runningScriptPath = null
                    runningScriptJob = null
                }
            }
        }
        runningScriptJob = job
    }

    /**
     * Finds the target script path inside the workspace to execute when the user submits
     * a run command like "run it" or "execute scripts/prime_sieve.py".
     */
    fun findTargetScriptForRun(prompt: String): String? {
        // 1. Explicit file path or filename in prompt
        val fileMatch = Regex("(?:run|execute|exec|test)\\s+([a-zA-Z0-9_./-]+\\.(?:py|sh|bash|js))", RegexOption.IGNORE_CASE).find(prompt)
        if (fileMatch != null) {
            val targetName = fileMatch.groupValues[1].trim()
            val found = workspaceFiles.firstOrNull {
                it.relativePath == targetName || it.relativePath.endsWith("/$targetName")
            }
            if (found != null) return found.relativePath
            return targetName
        }

        // 2. Most recent script mentioned in chat messages
        val fromMsg = messages.asReversed().firstNotNullOfOrNull { it.scriptPath }
        if (fromMsg != null) return fromMsg

        // 3. Most recently modified script in workspace
        return workspaceFiles.filter { it.isScript }.maxByOrNull { it.lastModified }?.relativePath
    }

    fun clearConsoleHistory() {
        consoleHistory.clear()
        viewModelScope.launch(Dispatchers.IO) {
            sandbox.clearTmp()
        }
    }

    fun startNewCodingSession() {
        if (isBusy) {
            stopGeneration()
        }
        messages.clear()
        liveToolPills.clear()
        turnGuard.reset()
        statusText = "Ready"
    }

    /**
     * Sends a prompt to the Coding Agent using the resident [LlmEngineManager] engine,
     * [CodingPrompt], and [CodingTools].
     */
    fun sendCodingPrompt(userPrompt: String) {
        val cleanPrompt = userPrompt.trim()
        if (cleanPrompt.isEmpty()) return

        if (cleanPrompt.lowercase(Locale.ROOT) in setOf("stop", "cancel", "abort") && isBusy) {
            stopGeneration()
            return
        }
        if (isBusy) return

        // Direct run interception: if the prompt is asking to run an existing script, trigger approval immediately
        if (isDirectRunCommand(cleanPrompt)) {
            val targetScript = findTargetScriptForRun(cleanPrompt)
            if (targetScript != null) {
                messages.add(
                    CodingChatMessage(
                        fromUser = true,
                        text = cleanPrompt
                    )
                )
                messages.add(
                    CodingChatMessage(
                        fromUser = false,
                        text = "Requesting approval to run `$targetScript` in the Termux sandbox...",
                        scriptPath = targetScript,
                        toolActivities = listOf("Initiating Termux run for $targetScript")
                    )
                )
                runScriptWithApproval(targetScript)
                return
            }
        }

        isBusy = true
        statusText = "Loading engine..."
        turnGuard.reset()
        liveToolPills.clear()

        // Capture prior conversation history before adding the new turn
        val historySnapshot = messages.toList()

        messages.add(
            CodingChatMessage(
                fromUser = true,
                text = cleanPrompt
            )
        )
        messages.add(
            CodingChatMessage(
                fromUser = false,
                text = "",
                thinking = ""
            )
        )
        val replyIndex = messages.lastIndex

        activeGenerationJob = viewModelScope.launch(Dispatchers.IO) {
            var conversation: Conversation? = null
            val turnActivities = mutableListOf<String>()
            var lastWrittenSandboxPath: String? = null

            try {
                val appContext = getApplication<Application>()
                val engine = LlmEngineManager.ensureEngine(
                    context = appContext,
                    ctxSize = CodingPrompt.DEFAULT_CONTEXT_WINDOW
                )

                val codingToolSet = CodingTools(
                    context = appContext,
                    approvalGate = approvalGate,
                    turnGuard = turnGuard,
                    onActivityLog = { logLine ->
                        synchronized(turnActivities) {
                            turnActivities.add(logLine)
                        }
                        val writtenMatch = Regex("(?:written|edited):\\s*([a-zA-Z0-9_./-]+)", RegexOption.IGNORE_CASE).find(logLine)
                        if (writtenMatch != null) {
                            lastWrittenSandboxPath = writtenMatch.groupValues[1].trim()
                        }
                        viewModelScope.launch(Dispatchers.Main) {
                            liveToolPills.add(logLine)
                            if (replyIndex in messages.indices) {
                                messages[replyIndex] = messages[replyIndex].copy(
                                    toolActivities = synchronized(turnActivities) { turnActivities.toList() }
                                )
                            }
                        }
                        refreshWorkspaceFiles()
                    },
                    onExecutionResult = { execResult ->
                        viewModelScope.launch(Dispatchers.Main) {
                            consoleHistory.add(0, execResult)
                        }
                    }
                )

                val toolProviders = mutableListOf<ToolProvider>()
                try {
                    toolProviders.add(tool(codingToolSet))
                } catch (_: Throwable) {}

                val systemPrompt = CodingPrompt.buildSystemPrompt(sandbox = sandbox)

                // Trim history to fit context window budget safely
                val trimmedHistory = trimHistoryToBudget(historySnapshot, maxChars = 10000)
                val initialMsgs = trimmedHistory.map { msg ->
                    if (msg.fromUser) Message.user(msg.text) else Message.model(msg.text)
                }

                val config = ConversationConfig(
                    systemInstruction = Contents.of(systemPrompt),
                    initialMessages = initialMsgs,
                    thinkingConfig = ThinkingConfig(enableThinking = isThinkingEnabled),
                    samplerConfig = SamplerConfig(
                        topK = CodingPrompt.DEFAULT_TOP_K,
                        topP = CodingPrompt.DEFAULT_TOP_P.toDouble(),
                        temperature = CodingPrompt.DEFAULT_TEMPERATURE.toDouble()
                    ),
                    maxOutputToken = CodingPrompt.DEFAULT_MAX_OUTPUT_TOKENS,
                    tools = toolProviders
                )

                withContext(Dispatchers.Main) {
                    statusText = "Coding Agent working..."
                }

                LlmEngineManager.engineMutex.withLock {
                    var currentConfig = config
                    var conv = try {
                        engine.createConversation(currentConfig)
                    } catch (_: Throwable) {
                        // Fallback to conversation without tool definitions if engine or device fails tool initialization
                        val fallbackConfig = currentConfig.copy(tools = emptyList())
                        currentConfig = fallbackConfig
                        engine.createConversation(fallbackConfig)
                    }
                    conversation = conv
                    activeConversation = conv

                    var replyText = ""
                    var thoughtText = ""
                    var retriedWithoutThinking = false

                    while (true) {
                        var retryWithoutThinkingRequested = false
                        try {
                            conv.sendMessageStream(cleanPrompt).collect { chunk ->
                                replyText += chunk.toString()
                                val thoughtChunk = chunk.channels["thought"].orEmpty()
                                if (thoughtChunk.isNotEmpty()) {
                                    thoughtText = if (thoughtText.isNotEmpty() && thoughtChunk.startsWith(thoughtText)) {
                                        thoughtChunk
                                    } else {
                                        thoughtText + thoughtChunk
                                    }
                                }

                                val cleanedReply = stripRawToolTags(replyText)

                                // Check both replyText and thoughtText for infinite repetition loops
                                val thoughtLoop = detectRepeatedBlock(thoughtText)
                                    ?: if (LoopGuard.runawayTail(thoughtText) || thoughtText.length > LoopGuard.MAX_THOUGHT_CHARS)
                                           LoopGuard.trimRunaway(thoughtText).take(LoopGuard.MAX_THOUGHT_CHARS) else null
                                val replyLoop = detectRepeatedBlock(cleanedReply)
                                    ?: if (LoopGuard.runawayTail(cleanedReply)) LoopGuard.trimRunaway(cleanedReply) else null

                                if (thoughtLoop != null && !retriedWithoutThinking && isThinkingEnabled) {
                                    thoughtText = thoughtLoop
                                    synchronized(turnActivities) {
                                        turnActivities.add("Thinking looped, retried without it")
                                    }
                                    viewModelScope.launch(Dispatchers.Main) {
                                        liveToolPills.add("Thinking looped, retried without it")
                                        if (replyIndex in messages.indices) {
                                            messages[replyIndex] = messages[replyIndex].copy(
                                                text = "",
                                                thinking = thoughtText,
                                                toolActivities = synchronized(turnActivities) { turnActivities.toList() }
                                            )
                                        }
                                    }
                                    retryWithoutThinkingRequested = true
                                    throw CancellationException("Thinking loop guard tripped")
                                }

                                if (replyLoop != null || thoughtLoop != null) {
                                    if (replyLoop != null) {
                                        replyText = replyLoop
                                    }
                                    if (thoughtLoop != null) {
                                        thoughtText = thoughtLoop
                                    }
                                    synchronized(turnActivities) {
                                        turnActivities.add("Loop guard: stopped repetitive model output")
                                    }
                                    throw CancellationException("Repetition loop guard tripped")
                                }

                                val currentReply = cleanedReply
                                val currentThought = thoughtText
                                withContext(Dispatchers.Main) {
                                    statusText = "Coding Agent responding..."
                                    if (replyIndex in messages.indices) {
                                        messages[replyIndex] = messages[replyIndex].copy(
                                            text = currentReply,
                                            thinking = currentThought,
                                            toolActivities = synchronized(turnActivities) { turnActivities.toList() }
                                        )
                                    }
                                }
                            }
                        } catch (cancelEx: CancellationException) {
                            if (retryWithoutThinkingRequested && coroutineContext.isActive) {
                                retriedWithoutThinking = true
                                replyText = ""
                                withContext(Dispatchers.Main) {
                                    statusText = "Thinking looped, retrying without thinking..."
                                }
                                try { conv.close() } catch (_: Throwable) {}
                                val noThinkingConfig = currentConfig.copy(
                                    thinkingConfig = ThinkingConfig(enableThinking = false)
                                )
                                currentConfig = noThinkingConfig
                                conv = try {
                                    engine.createConversation(noThinkingConfig)
                                } catch (_: Throwable) {
                                    val noThinkingNoTools = noThinkingConfig.copy(tools = emptyList())
                                    currentConfig = noThinkingNoTools
                                    engine.createConversation(noThinkingNoTools)
                                }
                                conversation = conv
                                activeConversation = conv
                                continue
                            }
                            if (cancelEx.message?.contains("Repetition loop") != true) {
                                throw cancelEx
                            }
                        } catch (fcEx: Throwable) {
                            // Catch LiteRT-LM native Function Calling parsing errors (e.g. Status Code: 3. Message: Failed to parse tool calls)
                            val errMessage = fcEx.message.orEmpty()
                            val isFcParseError = errMessage.contains("Failed to parse", ignoreCase = true) ||
                                    errMessage.contains("tool call", ignoreCase = true) ||
                                    errMessage.contains("Status Code: 3", ignoreCase = true)

                            if (isFcParseError) {
                                val combinedText = buildString {
                                    if (replyText.isNotBlank()) appendLine(replyText)
                                    appendLine(errMessage)
                                }
                                val parsedCall = CodingToolFallback.extractToolCall(combinedText)
                                if (parsedCall != null) {
                                    try {
                                        CodingToolFallback.executeFallback(parsedCall, codingToolSet, cleanPrompt)
                                        val path = parsedCall.arguments["script_path"] ?: parsedCall.arguments["scriptPath"]
                                            ?: parsedCall.arguments["file_path"] ?: parsedCall.arguments["filePath"]
                                            ?: CodingToolFallback.deriveFilePathForCode(CodeBlock("python", parsedCall.arguments["content"].orEmpty()), cleanPrompt)
                                        lastWrittenSandboxPath = path
                                        synchronized(turnActivities) {
                                            turnActivities.add("Executed ${parsedCall.toolName} (recovered)")
                                        }
                                        viewModelScope.launch(Dispatchers.Main) {
                                            liveToolPills.add("Saved ${path.substringAfterLast('/')}")
                                        }
                                    } catch (_: Throwable) {}
                                } else {
                                    val codeBlocks = CodingToolFallback.extractCodeBlocks(combinedText)
                                    if (codeBlocks.isNotEmpty()) {
                                        val primary = codeBlocks.first()
                                        val targetPath = CodingToolFallback.deriveFilePathForCode(primary, cleanPrompt)
                                        codingToolSet.createOrWriteScript(targetPath, primary.content)
                                        lastWrittenSandboxPath = targetPath
                                        synchronized(turnActivities) {
                                            turnActivities.add("Saved $targetPath (recovered)")
                                        }
                                        viewModelScope.launch(Dispatchers.Main) {
                                            liveToolPills.add("Saved ${targetPath.substringAfterLast('/')}")
                                        }
                                    } else {
                                        // Retry cleanly without native tool definitions if extraction could not recover code
                                        try {
                                            val fallbackConv = engine.createConversation(currentConfig.copy(tools = emptyList()))
                                            var retryReply = ""
                                            fallbackConv.sendMessageStream(cleanPrompt).collect { chunk ->
                                                retryReply += chunk.toString()
                                                val cleaned = stripRawToolTags(retryReply)
                                                withContext(Dispatchers.Main) {
                                                    if (replyIndex in messages.indices) {
                                                        messages[replyIndex] = messages[replyIndex].copy(text = cleaned)
                                                    }
                                                }
                                            }
                                            replyText = retryReply
                                            fallbackConv.close()
                                        } catch (_: Throwable) {
                                            throw fcEx
                                        }
                                    }
                                }
                            } else {
                                throw fcEx
                            }
                        }
                        break
                    }

                    // 1. Fallback unexecuted tool call handling: if no tool activity was recorded,
                    // check if the model emitted raw tool calls that the runtime did not intercept.
                    if (synchronized(turnActivities) { turnActivities.isEmpty() }) {
                        val parsedCall = CodingToolFallback.extractToolCall(replyText)
                        if (parsedCall != null) {
                            try {
                                CodingToolFallback.executeFallback(parsedCall, codingToolSet, cleanPrompt)
                                val path = parsedCall.arguments["script_path"] ?: parsedCall.arguments["scriptPath"]
                                    ?: parsedCall.arguments["file_path"] ?: parsedCall.arguments["filePath"]
                                    ?: CodingToolFallback.deriveFilePathForCode(CodeBlock("python", parsedCall.arguments["content"].orEmpty()), cleanPrompt)
                                if (path.isNotBlank()) {
                                    lastWrittenSandboxPath = path
                                }
                                synchronized(turnActivities) {
                                    turnActivities.add("Executed ${parsedCall.toolName}")
                                }
                                viewModelScope.launch(Dispatchers.Main) {
                                    liveToolPills.add("Executed ${parsedCall.toolName}")
                                }
                            } catch (_: Throwable) {}
                        }
                    }

                    // 2. Code auto-save: if the model produced code blocks directly in chat without invoking tools,
                    // persist the primary script into the sandbox workspace for user inspection and execution.
                    if (synchronized(turnActivities) { turnActivities.isEmpty() }) {
                        val codeBlocks = CodingToolFallback.extractCodeBlocks(replyText)
                        if (codeBlocks.isNotEmpty()) {
                            try {
                                val primary = codeBlocks.first()
                                val targetPath = CodingToolFallback.deriveFilePathForCode(primary, cleanPrompt)
                                codingToolSet.createOrWriteScript(targetPath, primary.content)
                                lastWrittenSandboxPath = targetPath
                                synchronized(turnActivities) {
                                    turnActivities.add("Saved $targetPath to sandbox workspace")
                                }
                                viewModelScope.launch(Dispatchers.Main) {
                                    liveToolPills.add("Saved $targetPath")
                                }
                            } catch (_: Throwable) {}
                        }
                    }

                    // 3. Response code enrichment: ensure the response in chat displays complete code in markdown
                    // code blocks for new scripts, while keeping targeted edit turns concise.
                    val wasTargetedEdit = synchronized(turnActivities) {
                        turnActivities.any { it.contains("edited:", ignoreCase = true) || it.contains("edit_sandbox_file", ignoreCase = true) } &&
                                turnActivities.none { it.contains("written:", ignoreCase = true) || it.contains("create_or_write_script", ignoreCase = true) }
                    }
                    val finalReply = CodingToolFallback.enrichReplyWithCode(
                        replyText = replyText,
                        lastWrittenFilePath = lastWrittenSandboxPath,
                        sandbox = sandbox,
                        wasTargetedEdit = wasTargetedEdit
                    )

                    val resolvedScriptPath = lastWrittenSandboxPath
                        ?: CodingToolFallback.extractCodeBlocks(finalReply).firstOrNull()?.let {
                            CodingToolFallback.deriveFilePathForCode(it, cleanPrompt)
                        }

                    withContext(Dispatchers.Main) {
                        if (replyIndex in messages.indices) {
                            messages[replyIndex] = messages[replyIndex].copy(
                                text = finalReply,
                                thinking = thoughtText.trim(),
                                toolActivities = synchronized(turnActivities) { turnActivities.toList() },
                                scriptPath = resolvedScriptPath
                            )
                        }
                    }

                    // Auto-execute script if the prompt requested execution and the turn didn't already run it
                    val alreadyRan = synchronized(turnActivities) {
                        turnActivities.any { it.contains("Executed Termux script", ignoreCase = true) || it.contains("Executed run_termux_script", ignoreCase = true) }
                    }
                    if (resolvedScriptPath != null && !alreadyRan && hasRunIntent(cleanPrompt)) {
                        viewModelScope.launch {
                            runScriptWithApproval(resolvedScriptPath)
                        }
                    }
                }
            } catch (cancelEx: CancellationException) {
                withContext(Dispatchers.Main) {
                    if (replyIndex in messages.indices) {
                        val existing = stripRawToolTags(messages[replyIndex].text).trim()
                        val stoppedNote = if (existing.isEmpty()) "[Stopped by user]" else "$existing\n\n[Stopped by user]"
                        messages[replyIndex] = messages[replyIndex].copy(text = stoppedNote)
                    }
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    if (replyIndex in messages.indices) {
                        val existing = stripRawToolTags(messages[replyIndex].text).trim()
                        val errText = if (existing.isBlank()) {
                            "Coding Agent error: ${t.localizedMessage ?: t.message}"
                        } else {
                            "$existing\n\n[Error: ${t.localizedMessage ?: t.message}]"
                        }
                        messages[replyIndex] = messages[replyIndex].copy(text = errText)
                    }
                }
            } finally {
                activeConversation = null
                try { conversation?.close() } catch (_: Throwable) {}
                refreshWorkspaceFiles()
                withContext(Dispatchers.Main) {
                    isBusy = false
                    if (statusText != "Stopped by user") {
                        statusText = "Ready"
                    }
                }
            }
        }
    }

    private fun stripRawToolTags(raw: String): String = CodingToolFallback.stripRawToolTags(raw)

    /**
     * Detects when an LLM enters a sentence/paragraph repetition loop (e.g., repeating
     * "I will rewrite the script again..." multiple times) and returns the truncated prefix
     * before the repetition started, or `null` if no repetition loop is present.
     */
    internal fun detectRepeatedBlock(text: String): String? {
        if (text.length < 140) return null

        // 1. Check for repeated non-trivial paragraphs/lines (>= 28 chars appearing 3+ times in recent tail)
        val recentWindow = text.takeLast(900)
        val nonBlankLines = recentWindow.lines()
            .map { it.trim() }
            .filter { it.length >= 28 }

        if (nonBlankLines.size >= 3) {
            val counts = HashMap<String, Int>()
            for (line in nonBlankLines) {
                val norm = line.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
                val c = (counts[norm] ?: 0) + 1
                counts[norm] = c
                if (c >= 3) {
                    val firstIdx = text.indexOf(line)
                    val secondIdx = if (firstIdx >= 0) text.indexOf(line, firstIdx + line.length) else -1
                    return if (secondIdx > 0) text.substring(0, secondIdx).trimEnd() else text.take(300).trimEnd()
                }
            }
        }

        // 2. Check phrase-level n-gram repetition on the tail
        val tail = text.takeLast(450)
        if (tail.length >= 160 && RepetitionGuard.hasRepetition(tail)) {
            return RepetitionGuard.trimToLastSentence(text.dropLast(120))
        }

        return null
    }

    internal fun trimHistoryToBudget(
        history: List<CodingChatMessage>,
        maxChars: Int = 6000
    ): List<CodingChatMessage> {
        var used = 0
        val kept = ArrayList<CodingChatMessage>()
        for (m in history.asReversed()) {
            if (m.text.isBlank()) continue
            val compactedText = if (m.fromUser) m.text else compactHistoryMessage(m.text)
            val compactedMsg = m.copy(text = compactedText)
            used += compactedText.length + 24
            if (used > maxChars && kept.isNotEmpty()) break
            kept.add(compactedMsg)
        }
        kept.reverse()
        while (kept.isNotEmpty() && !kept.first().fromUser) {
            kept.removeAt(0)
        }
        return kept
    }

    companion object {
        private val HISTORY_CODE_BLOCK_REGEX = Regex("```[a-zA-Z0-9_+-]*\\s*\\n[\\s\\S]*?```")
        private val HISTORY_FILE_DUMP_REGEX = Regex("=== [^=\\n]+ \\(lines \\d+\\.\\.\\d+ of \\d+\\) ===\\n(?:\\d+: .*\\n?)+")

        /**
         * Replaces old full-file dumps and markdown code blocks in conversation history with a
         * short stub so repeated copies of scripts do not crowd out the 8K context window.
         */
        fun compactHistoryMessage(text: String): String {
            var compacted = HISTORY_CODE_BLOCK_REGEX.replace(text, "(file contents omitted; re-read if needed)")
            compacted = HISTORY_FILE_DUMP_REGEX.replace(compacted, "(file contents omitted; re-read if needed)")
            return compacted.trim()
        }

        fun hasRunIntent(prompt: String): Boolean {
            val clean = prompt.lowercase(Locale.ROOT)
            return Regex(
                "\\b(run|execute|exec|test|benchmark|launch|eval|evaluate)\\b",
                RegexOption.IGNORE_CASE
            ).containsMatchIn(clean)
        }

        fun isDirectRunCommand(prompt: String): Boolean {
            val p = prompt.trim().lowercase(Locale.ROOT)
            if (p in setOf(
                "run", "run it", "run script", "run the script", "run code",
                "execute", "execute it", "execute script", "execute the script",
                "test", "test it", "launch", "launch it"
            )) return true
            return Regex("^(?:please\\s+)?(?:run|execute|test)\\s+[a-zA-Z0-9_./-]+\\.(?:py|sh|bash|js)$", RegexOption.IGNORE_CASE).matches(prompt.trim())
        }
    }
}
