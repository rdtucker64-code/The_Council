package com.dmgallery.campfire.coding.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dmgallery.campfire.LlmEngineManager
import com.dmgallery.campfire.ThinkingBlock
import com.dmgallery.campfire.coding.CodingApprovalDialog
import com.dmgallery.campfire.coding.CodingSuiteTab
import com.dmgallery.campfire.coding.CodingViewModel
import com.dmgallery.campfire.coding.SandboxExecutionResult

/**
 * Main entry screen for Campfire's Coding Agent Suite.
 *
 * Includes:
 * - The Coding Suite Home Landing (`CodingSuiteTab.HOME`)
 * - The Coding Agent Chat (`CodingSuiteTab.AGENT_CHAT`) powered by [LlmEngineManager]
 * - The In-App Sandbox Workspace Explorer & Editor (`CodingSuiteTab.WORKSPACE_FILES`)
 * - The Termux Sandbox Run Console (`CodingSuiteTab.TERMUX_CONSOLE`)
 * - Global [CodingApprovalDialog] for script execution & external tool permission prompts.
 */
@Composable
fun CodingHomeScreen(
    vm: CodingViewModel,
    onBack: () -> Unit
) {
    BackHandler {
        when {
            vm.currentTab == CodingSuiteTab.WORKSPACE_FILES && vm.selectedFileRelativePath != null -> {
                vm.closeWorkspaceFileEditor()
            }
            vm.currentTab != CodingSuiteTab.HOME -> {
                vm.navigateToTab(CodingSuiteTab.HOME)
            }
            else -> onBack()
        }
    }

    when (vm.currentTab) {
        CodingSuiteTab.HOME -> CodingLandingView(
            vm = vm,
            onBack = onBack
        )
        CodingSuiteTab.AGENT_CHAT -> CodingAgentChatView(
            vm = vm,
            onBackToHub = { vm.navigateToTab(CodingSuiteTab.HOME) }
        )
        CodingSuiteTab.WORKSPACE_FILES -> CodingWorkspaceView(
            vm = vm,
            onBackToHub = { vm.navigateToTab(CodingSuiteTab.HOME) }
        )
        CodingSuiteTab.TERMUX_CONSOLE -> CodingConsoleView(
            vm = vm,
            onBackToHub = { vm.navigateToTab(CodingSuiteTab.HOME) }
        )
    }

    // Mount the fail-closed approval gate dialog for Termux script execution & external searches
    CodingApprovalDialog(gate = vm.approvalGate)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodingLandingView(
    vm: CodingViewModel,
    onBack: () -> Unit
) {
    val fileCount = vm.workspaceFiles.size
    val runCount = vm.consoleHistory.size
    val modelReady = LlmEngineManager.isReady
    val modelName = LlmEngineManager.activeModelName.ifBlank { "On-Device LLM" }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "CODING AGENT",
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 2.sp
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    Surface(
                        shape = RoundedCornerShape(0.dp),
                        color = if (modelReady) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(if (modelReady) Color(0xFF4CAF50) else Color(0xFFFF9800))
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (modelReady) modelName.take(18) else "Engine Idle",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Text(
                "In-App Termux Sandbox & Autonomous Coding Suite",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(bottom = 4.dp)
            )

            CodingBigButton(
                emoji = "💻",
                text = "CODING AGENT CHAT",
                subtitle = if (vm.messages.isEmpty()) {
                    "Pair program with the AI agent to write, debug, and run full Termux scripts"
                } else {
                    "Resume active coding session (${vm.messages.count { it.fromUser }} prompt(s))"
                },
                onClick = { vm.navigateToTab(CodingSuiteTab.AGENT_CHAT) }
            )

            CodingBigButton(
                emoji = "📂",
                text = "SANDBOX WORKSPACE",
                subtitle = when (fileCount) {
                    0 -> "Isolated in-app workspace is empty — create or generate scripts"
                    1 -> "1 file inside the isolated in-app Termux workspace"
                    else -> "$fileCount files inside the isolated in-app Termux workspace"
                },
                onClick = { vm.navigateToTab(CodingSuiteTab.WORKSPACE_FILES) }
            )

            CodingBigButton(
                emoji = "🖥️",
                text = "TERMUX RUN CONSOLE",
                subtitle = when (runCount) {
                    0 -> "Inspect stdout, stderr, and exit codes from sandbox script runs"
                    1 -> "1 script execution recorded in this session"
                    else -> "$runCount script executions recorded in this session"
                },
                onClick = { vm.navigateToTab(CodingSuiteTab.TERMUX_CONSOLE) }
            )

            // Quick-start prompt cards
            Column(
                modifier = Modifier.fillMaxWidth(0.92f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "QUICK START TASKS",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                val quickPrompts = listOf(
                    "Write a Python script in scripts/prime_sieve.py that computes prime numbers up to 20,000, writes them to primes.txt, and prints the count, then run it.",
                    "Write a Python script in scripts/sys_report.py that inspects the sandbox environment, disk space, and files, and writes a summary report, then run it."
                )

                quickPrompts.forEach { samplePrompt ->
                    OutlinedButton(
                        onClick = {
                            vm.navigateToTab(CodingSuiteTab.AGENT_CHAT)
                            vm.sendCodingPrompt(samplePrompt)
                        },
                        shape = RoundedCornerShape(0.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = samplePrompt,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Start,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            Text(
                "All Termux scripts execute strictly inside Campfire's isolated in-app sandbox " +
                        "and never affect your phone's files. Script runs, web searches, and " +
                        "external file searches always require your explicit permission.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
        }
    }
}

@Composable
private fun CodingBigButton(
    emoji: String,
    text: String,
    subtitle: String,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth(0.92f)
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(0.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            2.dp,
            if (enabled) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
        )
    ) {
        Column(
            modifier = Modifier.padding(vertical = 22.dp, horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(text = emoji, fontSize = 30.sp)
            Spacer(Modifier.height(10.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 2.sp,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodingAgentChatView(
    vm: CodingViewModel,
    onBackToHub: () -> Unit
) {
    var draftPrompt by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(vm.messages.size, vm.messages.lastOrNull()?.text?.length) {
        if (vm.messages.isNotEmpty()) {
            listState.animateScrollToItem(vm.messages.lastIndex)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Coding Agent", fontWeight = FontWeight.Bold)
                        Text(
                            vm.statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBackToHub) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Coding Hub")
                    }
                },
                actions = {
                    if (vm.isBusy) {
                        TextButton(
                            onClick = { vm.stopGeneration() }
                        ) {
                            Text(
                                text = "STOP",
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                    IconButton(
                        onClick = { vm.toggleThinking() }
                    ) {
                        Icon(
                            imageVector = Icons.Default.Psychology,
                            contentDescription = if (vm.isThinkingEnabled) "Thinking Enabled" else "Thinking Disabled",
                            tint = if (vm.isThinkingEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        )
                    }
                    IconButton(
                        onClick = { vm.navigateToTab(CodingSuiteTab.WORKSPACE_FILES) }
                    ) {
                        Icon(Icons.Default.Folder, contentDescription = "Sandbox Workspace")
                    }
                    IconButton(
                        onClick = { vm.navigateToTab(CodingSuiteTab.TERMUX_CONSOLE) }
                    ) {
                        Icon(Icons.Default.Terminal, contentDescription = "Termux Console")
                    }
                    IconButton(
                        onClick = { vm.startNewCodingSession() }
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "New Coding Session")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
        ) {
            if (vm.messages.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Default.Code,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "In-App Termux Coding Agent",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Ask the agent to create scripts, edit code in the sandbox workspace, or run scripts with your permission.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(vm.messages, key = { it.id }) { msg ->
                        val isLast = msg.id == vm.messages.lastOrNull()?.id
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = if (msg.fromUser) Alignment.End else Alignment.Start
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (msg.fromUser) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                                ),
                                modifier = Modifier.fillMaxWidth(if (msg.fromUser) 0.88f else 0.96f)
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (!msg.fromUser && msg.thinking.isNotBlank()) {
                                        ThinkingBlock(
                                            thinking = msg.thinking,
                                            streaming = vm.isBusy && isLast
                                        )
                                    }

                                    if (!msg.fromUser && msg.toolActivities.isNotEmpty()) {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            msg.toolActivities.forEach { activity ->
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = MaterialTheme.colorScheme.secondaryContainer
                                                ) {
                                                    Text(
                                                        text = "⚙️ $activity",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontFamily = FontFamily.Monospace,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    if (msg.text.isNotBlank()) {
                                        SelectionContainer {
                                            Text(
                                                text = msg.text,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontFamily = if (!msg.fromUser && msg.text.contains("```")) {
                                                    FontFamily.Monospace
                                                } else {
                                                    FontFamily.Default
                                                }
                                            )
                                        }
                                    } else if (vm.isBusy && isLast) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp
                                            )
                                            Text(
                                                "Working in sandbox...",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    // Interactive Script Action Card (Run in Sandbox, Editor, Run Status)
                                    val effectiveScriptPath = msg.scriptPath
                                        ?: msg.toolActivities.firstNotNullOfOrNull { act ->
                                            Regex("(?:written|edited|saved):\\s*([a-zA-Z0-9_./-]+)", RegexOption.IGNORE_CASE).find(act)?.groupValues?.get(1)?.trim()
                                        }

                                    if (!msg.fromUser && effectiveScriptPath != null) {
                                        val latestRun = vm.consoleHistory.firstOrNull {
                                            it.scriptRelativePath == effectiveScriptPath ||
                                                    effectiveScriptPath.endsWith(it.scriptRelativePath) ||
                                                    it.scriptRelativePath.endsWith(effectiveScriptPath)
                                        }
                                        val isCurrentRunning = vm.isRunningScript && (
                                                vm.runningScriptPath == effectiveScriptPath ||
                                                        effectiveScriptPath.endsWith(vm.runningScriptPath.orEmpty())
                                                )
                                        ScriptActionCard(
                                            scriptPath = effectiveScriptPath,
                                            latestRun = latestRun,
                                            isRunning = isCurrentRunning,
                                            onRun = { vm.runScriptWithApproval(effectiveScriptPath) },
                                            onStop = { vm.stopRunningScript() },
                                            onEdit = {
                                                vm.openWorkspaceFile(effectiveScriptPath)
                                                vm.navigateToTab(CodingSuiteTab.WORKSPACE_FILES)
                                            },
                                            onViewConsole = {
                                                vm.navigateToTab(CodingSuiteTab.TERMUX_CONSOLE)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = draftPrompt,
                    onValueChange = { draftPrompt = it },
                    placeholder = { Text("Describe a script or coding task...") },
                    minLines = 1,
                    maxLines = 4,
                    modifier = Modifier.weight(1f)
                )
                if (vm.isBusy) {
                    Button(
                        onClick = {
                            draftPrompt = ""
                            vm.stopGeneration()
                        },
                        shape = RoundedCornerShape(8.dp),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    ) {
                        Text("STOP", fontWeight = FontWeight.Bold)
                    }
                } else {
                    IconButton(
                        onClick = {
                            val toSend = draftPrompt.trim()
                            if (toSend.isNotEmpty() && !vm.isBusy) {
                                draftPrompt = ""
                                vm.sendCodingPrompt(toSend)
                            }
                        },
                        enabled = draftPrompt.isNotBlank() && !vm.isBusy
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send Prompt",
                            tint = if (draftPrompt.isNotBlank() && !vm.isBusy) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outline
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodingWorkspaceView(
    vm: CodingViewModel,
    onBackToHub: () -> Unit
) {
    var showNewFileDialog by remember { mutableStateOf(false) }
    var newFilePath by remember { mutableStateOf("scripts/main.py") }

    val selectedPath = vm.selectedFileRelativePath

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = selectedPath ?: "Sandbox Workspace",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (selectedPath != null) {
                                vm.closeWorkspaceFileEditor()
                            } else {
                                onBackToHub()
                            }
                        }
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (selectedPath != null) {
                        IconButton(onClick = { vm.saveCurrentEditorFile() }) {
                            Icon(Icons.Default.Save, contentDescription = "Save File")
                        }
                        IconButton(
                            onClick = {
                                vm.saveCurrentEditorFile()
                                vm.runScriptWithApproval(selectedPath)
                            }
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "Run Script in Termux Sandbox")
                        }
                    } else {
                        IconButton(onClick = { vm.refreshWorkspaceFiles() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh Workspace")
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            if (selectedPath == null) {
                FloatingActionButton(onClick = { showNewFileDialog = true }) {
                    Icon(Icons.Default.Add, contentDescription = "New Script")
                }
            }
        }
    ) { padding ->
        if (selectedPath != null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .imePadding()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                vm.editorStatusMessage?.let { msg ->
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = vm.editorContent,
                    onValueChange = { vm.updateEditorContent(it) },
                    label = { Text("In-App Sandbox Editor ($selectedPath)") },
                    textStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = { vm.saveCurrentEditorFile() },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(0.dp)
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save")
                    }
                    Button(
                        onClick = {
                            vm.saveCurrentEditorFile()
                            vm.runScriptWithApproval(selectedPath)
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(0.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Run in Sandbox")
                    }
                }
            }
        } else {
            if (vm.workspaceFiles.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Default.Folder,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.outline
                        )
                        Text(
                            "Sandbox Workspace is Empty",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.outline
                        )
                        Text(
                            "Tap + to create a script manually, or ask the Coding Agent to generate one.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(top = 12.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(vm.workspaceFiles, key = { it.relativePath }) { item ->
                        Card(
                            onClick = { vm.openWorkspaceFile(item.relativePath) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.relativePath,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Text(
                                        text = "${item.sizeBytes} bytes • Isolated In-App Sandbox",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { vm.runScriptWithApproval(item.relativePath) }
                                ) {
                                    Icon(
                                        Icons.Default.PlayArrow,
                                        contentDescription = "Run Script",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(
                                    onClick = { vm.deleteWorkspaceFile(item.relativePath) }
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Delete File",
                                        tint = MaterialTheme.colorScheme.outline
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewFileDialog) {
        AlertDialog(
            onDismissRequest = { showNewFileDialog = false },
            title = { Text("Create Sandbox Script") },
            text = {
                OutlinedTextField(
                    value = newFilePath,
                    onValueChange = { newFilePath = it },
                    label = { Text("Relative path in workspace (e.g. scripts/run.sh)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newFilePath.isNotBlank()) {
                            vm.createNewSandboxFile(newFilePath, "")
                            showNewFileDialog = false
                        }
                    }
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewFileDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodingConsoleView(
    vm: CodingViewModel,
    onBackToHub: () -> Unit
) {
    var consoleInput by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Termux Sandbox Console", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBackToHub) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.navigateToTab(CodingSuiteTab.AGENT_CHAT) }) {
                        Icon(Icons.Default.Code, contentDescription = "Coding Agent Chat")
                    }
                    if (vm.consoleHistory.isNotEmpty()) {
                        TextButton(onClick = { vm.clearConsoleHistory() }) {
                            Text("Clear")
                        }
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 4.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    OutlinedTextField(
                        value = consoleInput,
                        onValueChange = { consoleInput = it },
                        placeholder = { Text("Command or Python... e.g. print('hello')") },
                        textStyle = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp
                        ),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    if (vm.isRunningScript) {
                        Button(
                            onClick = { vm.stopRunningScript() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = "Stop", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Stop")
                        }
                    } else {
                        IconButton(
                            onClick = {
                                if (consoleInput.isNotBlank()) {
                                    val cmd = consoleInput
                                    consoleInput = ""
                                    vm.executeConsoleCommand(cmd)
                                }
                            },
                            enabled = consoleInput.isNotBlank(),
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "Run")
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (vm.isRunningScript) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                ) {
                    Row(
                        modifier = Modifier
                            .padding(12.dp)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Running: ${vm.runningScriptPath ?: "script"}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Executing in in-app Termux sandbox...",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Button(
                            onClick = { vm.stopRunningScript() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            shape = RoundedCornerShape(6.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Stop", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            if (vm.consoleHistory.isEmpty() && !vm.isRunningScript) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Default.Terminal,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.outline
                        )
                        Text(
                            "No Script Runs Yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.outline
                        )
                        Text(
                            "Scripts executed in the in-app Termux sandbox will display their exit code, STDOUT, and STDERR here.\nUse the prompt below to run shell commands or Python code directly.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(vm.consoleHistory) { run ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "$ ${run.scriptRelativePath}",
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = if (!run.timedOut && run.exitCode == 0) {
                                            Color(0xFF2E7D32).copy(alpha = 0.2f)
                                        } else {
                                            MaterialTheme.colorScheme.errorContainer
                                        }
                                    ) {
                                        Text(
                                            text = if (run.timedOut) {
                                                "TIMEOUT (${run.durationMs}ms)"
                                            } else {
                                                "EXIT ${run.exitCode} (${run.durationMs}ms)"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (!run.timedOut && run.exitCode == 0) {
                                                Color(0xFF2E7D32)
                                            } else {
                                                MaterialTheme.colorScheme.onErrorContainer
                                            },
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }

                                SelectionContainer {
                                    Text(
                                        text = buildString {
                                            if (run.stdout.isNotBlank()) {
                                                append(run.stdout.trimEnd())
                                            }
                                            if (run.stderr.isNotBlank()) {
                                                if (isNotEmpty()) append("\n")
                                                append("[STDERR]\n")
                                                append(run.stderr.trimEnd())
                                            }
                                            if (isEmpty()) {
                                                append("(No console output)")
                                            }
                                        },
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
                                            .padding(8.dp)
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedButton(
                                        onClick = { vm.runScriptWithApproval(run.scriptRelativePath) },
                                        shape = RoundedCornerShape(6.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Re-run", style = MaterialTheme.typography.labelSmall)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            vm.openWorkspaceFile(run.scriptRelativePath)
                                            vm.navigateToTab(CodingSuiteTab.WORKSPACE_FILES)
                                        },
                                        shape = RoundedCornerShape(6.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Text("Editor", style = MaterialTheme.typography.labelSmall)
                                    }
                                    TextButton(
                                        onClick = { vm.navigateToTab(CodingSuiteTab.AGENT_CHAT) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Text("Back to Chat", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Interactive Action Card displayed directly below generated code in the Coding Agent Chat.
 *
 * Allows users to:
 * - One-tap [Run in Sandbox], which triggers the gated approval popup [CodingApprovalDialog]
 * - Stop script execution if currently running
 * - Jump directly into the in-app Workspace Editor
 * - View execution status badge (EXIT 0 / TIMEOUT) and jump into the Termux Console.
 */
@Composable
private fun ScriptActionCard(
    scriptPath: String,
    latestRun: SandboxExecutionResult?,
    isRunning: Boolean = false,
    onRun: () -> Unit,
    onStop: () -> Unit = {},
    onEdit: () -> Unit,
    onViewConsole: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Code,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = scriptPath,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (isRunning) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(10.dp),
                                strokeWidth = 1.5.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "RUNNING",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                } else if (latestRun != null) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = if (!latestRun.timedOut && latestRun.exitCode == 0) {
                            Color(0xFF2E7D32).copy(alpha = 0.2f)
                        } else {
                            MaterialTheme.colorScheme.errorContainer
                        }
                    ) {
                        Text(
                            text = if (latestRun.timedOut) {
                                "TIMEOUT (${latestRun.durationMs}ms)"
                            } else {
                                "EXIT ${latestRun.exitCode} (${latestRun.durationMs}ms)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (!latestRun.timedOut && latestRun.exitCode == 0) {
                                Color(0xFF2E7D32)
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            },
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            if (latestRun != null && !isRunning) {
                val outputSnippet = buildString {
                    if (latestRun.stdout.isNotBlank()) append(latestRun.stdout.trim())
                    if (latestRun.stderr.isNotBlank()) {
                        if (isNotEmpty()) append("\n")
                        append(latestRun.stderr.trim())
                    }
                }.lines().take(3).joinToString("\n")

                if (outputSnippet.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = outputSnippet,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(6.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isRunning) {
                    Button(
                        onClick = onStop,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        shape = RoundedCornerShape(6.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Stop",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    Button(
                        onClick = onRun,
                        shape = RoundedCornerShape(6.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (latestRun == null) "Run in Sandbox" else "Re-run",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                OutlinedButton(
                    onClick = onEdit,
                    shape = RoundedCornerShape(6.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Text(
                        text = "Editor",
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                if (latestRun != null) {
                    TextButton(
                        onClick = onViewConsole,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Text(
                            text = "View Console",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }
    }
}
