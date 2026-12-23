package com.dmgallery.campfire

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FirstPage
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.LastPage
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.NavigateBefore
import androidx.compose.material.icons.filled.NavigateNext
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ChessSubScreen {
    HUB, GAME, REVIEW_LIST, GAME_REVIEW, TACTICS, OPENINGS
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChessHubScreen(
    vm: ChessViewModel,
    chatVm: ChatViewModel,
    onNavigateHome: () -> Unit
) {
    val context = LocalContext.current
    var subScreen by rememberSaveable { mutableStateOf(ChessSubScreen.HUB) }

    var showImportDialog by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var showMatchSetupDialog by remember { mutableStateOf(false) }
    var matchSetupInitialVariant by remember { mutableStateOf<ChessVariant?>(null) }
    var showAddCustomOpeningDialog by remember { mutableStateOf(false) }

    var importInput by rememberSaveable { mutableStateOf("") }
    var importTitle by rememberSaveable { mutableStateOf("") }
    var saveWhite by rememberSaveable { mutableStateOf("Player") }
    var saveBlack by rememberSaveable { mutableStateOf("Opponent") }
    var saveTitle by rememberSaveable { mutableStateOf("Game vs Local") }

    val savedGames by vm.savedGames.collectAsState()
    val savedPuzzles by vm.savedPuzzles.collectAsState()
    val totalPuzzleCount by vm.totalPuzzleCount.collectAsState()
    val savedOpenings by vm.savedOpenings.collectAsState()

    val openSaveDialog = {
        val wName = if (vm.playerColor == ChessColor.WHITE) "Player" else vm.getOpponentName()
        val bName = if (vm.playerColor == ChessColor.BLACK) "Player" else vm.getOpponentName()
        saveWhite = wName
        saveBlack = bName
        saveTitle = "$wName vs $bName"
        showSaveDialog = true
    }

    LaunchedEffect(subScreen) {
        vm.activeTab = when (subScreen) {
            ChessSubScreen.HUB -> 0
            ChessSubScreen.GAME -> 1
            ChessSubScreen.REVIEW_LIST, ChessSubScreen.GAME_REVIEW -> 2
            ChessSubScreen.TACTICS -> 3
            ChessSubScreen.OPENINGS -> 4
        }
        if (subScreen == ChessSubScreen.TACTICS) {
            vm.loadBundledPuzzles(context)
        }
    }

    BackHandler(enabled = subScreen != ChessSubScreen.HUB) {
        subScreen = if (subScreen == ChessSubScreen.GAME_REVIEW) ChessSubScreen.REVIEW_LIST else ChessSubScreen.HUB
    }

    if (showMatchSetupDialog) {
        MatchSetupDialog(
            vm = vm,
            initialVariant = matchSetupInitialVariant,
            onDismiss = {
                showMatchSetupDialog = false
                matchSetupInitialVariant = null
            },
            onStartMatch = { choice, opponent, maiaPresetId, sfElo, hints, variant, breachAnomalies ->
                vm.startNewGame(choice, opponent, maiaPresetId, sfElo, hints, variant, breachAnomalies)
                showMatchSetupDialog = false
                matchSetupInitialVariant = null
                subScreen = ChessSubScreen.GAME
            }
        )
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Paste / Import PGN or FEN", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Paste a standard PGN game or a FEN position below to import it into Campfire Chess.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = importTitle,
                        onValueChange = { importTitle = it },
                        label = { Text("Game / Position Title (optional)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(0.dp)
                    )
                    OutlinedTextField(
                        value = importInput,
                        onValueChange = { importInput = it },
                        label = { Text("PGN Move Text or FEN String") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 4,
                        maxLines = 8,
                        shape = RoundedCornerShape(0.dp)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (importInput.isNotBlank()) {
                            vm.importPgnOrFen(importInput, importTitle)
                            showImportDialog = false
                            importInput = ""
                            importTitle = ""
                        }
                    },
                    enabled = importInput.isNotBlank(),
                    shape = RoundedCornerShape(0.dp)
                ) {
                    Text("Import & Load")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("Cancel") }
            },
            shape = RoundedCornerShape(0.dp)
        )
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Save Current Game", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = saveTitle,
                        onValueChange = { saveTitle = it },
                        label = { Text("Title") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(0.dp)
                    )
                    OutlinedTextField(
                        value = saveWhite,
                        onValueChange = { saveWhite = it },
                        label = { Text("White Player") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(0.dp)
                    )
                    OutlinedTextField(
                        value = saveBlack,
                        onValueChange = { saveBlack = it },
                        label = { Text("Black Player") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(0.dp)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.saveCurrentGame(whitePlayer = saveWhite, blackPlayer = saveBlack, title = saveTitle)
                        showSaveDialog = false
                    },
                    shape = RoundedCornerShape(0.dp)
                ) { Text("Save Game") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("Cancel") }
            },
            shape = RoundedCornerShape(0.dp)
        )
    }

    val topBarTitle = when (subScreen) {
        ChessSubScreen.HUB -> "Campfire Chess"
        ChessSubScreen.GAME -> vm.currentGameTitle
        ChessSubScreen.REVIEW_LIST -> "Saved Games & PGN Reviews"
        ChessSubScreen.GAME_REVIEW -> "Stockfish Game Review"
        ChessSubScreen.TACTICS -> "Tactics & Blunders Trainer"
        ChessSubScreen.OPENINGS -> "Openings Repertoire Trainer"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(topBarTitle, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            when (subScreen) {
                                ChessSubScreen.HUB -> onNavigateHome()
                                ChessSubScreen.GAME_REVIEW -> subScreen = ChessSubScreen.REVIEW_LIST
                                else -> subScreen = ChessSubScreen.HUB
                            }
                        }
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    when (subScreen) {
                        ChessSubScreen.GAME -> {
                            IconButton(onClick = { vm.toggleFlipBoard() }) {
                                Icon(Icons.Default.SwapVert, contentDescription = "Flip Board")
                            }
                            IconButton(onClick = openSaveDialog) {
                                Icon(Icons.Default.Download, contentDescription = "Save Game")
                            }
                        }
                        ChessSubScreen.REVIEW_LIST -> {
                            IconButton(onClick = { showImportDialog = true }) {
                                Icon(Icons.Default.Download, contentDescription = "Import PGN")
                            }
                        }
                        ChessSubScreen.OPENINGS -> {
                            IconButton(onClick = { showAddCustomOpeningDialog = true }) {
                                Icon(Icons.Default.Add, contentDescription = "Add Opening Line")
                            }
                        }
                        else -> {}
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (subScreen) {
                ChessSubScreen.HUB -> ChessDashboardContent(
                    vm = vm,
                    totalPuzzleCount = totalPuzzleCount,
                    onContinueGame = {
                        vm.activeTab = 1
                        subScreen = ChessSubScreen.GAME
                    },
                    onNewGame = {
                        matchSetupInitialVariant = ChessVariant.STANDARD
                        showMatchSetupDialog = true
                    },
                    onPlayVariants = {
                        matchSetupInitialVariant = if (vm.selectedVariant != ChessVariant.STANDARD) vm.selectedVariant else ChessVariant.SCP_173
                        showMatchSetupDialog = true
                    },
                    onReviewGames = {
                        vm.activeTab = 2
                        subScreen = ChessSubScreen.REVIEW_LIST
                    },
                    onTactics = {
                        vm.selectTab(3)
                        vm.loadBundledPuzzles(context)
                        subScreen = ChessSubScreen.TACTICS
                    },
                    onOpenings = {
                        vm.activeTab = 4
                        subScreen = ChessSubScreen.OPENINGS
                    }
                )

                ChessSubScreen.GAME -> ActiveGameScreen(
                    vm = vm,
                    onSaveClick = openSaveDialog,
                    onSetupMatchClick = { showMatchSetupDialog = true },
                    onReviewClicked = {
                        vm.activeTab = 2
                        subScreen = ChessSubScreen.GAME_REVIEW
                    }
                )

                ChessSubScreen.REVIEW_LIST -> ReviewAndImportTabContent(
                    vm = vm,
                    savedGames = savedGames,
                    onImportClick = { showImportDialog = true },
                    onGameSelected = { game ->
                        vm.loadGameEntity(game)
                        vm.activeTab = 2
                        subScreen = ChessSubScreen.GAME_REVIEW
                    }
                )

                ChessSubScreen.GAME_REVIEW -> StandaloneGameReviewScreen(
                    vm = vm,
                    chatVm = chatVm,
                    context = context
                )

                ChessSubScreen.TACTICS -> TacticsTabContent(
                    vm = vm,
                    chatVm = chatVm,
                    puzzles = savedPuzzles,
                    totalPuzzleCount = totalPuzzleCount
                )

                ChessSubScreen.OPENINGS -> OpeningsTabContent(
                    vm = vm,
                    chatVm = chatVm,
                    openings = savedOpenings,
                    showAddDialog = showAddCustomOpeningDialog,
                    onOpenAddDialog = { showAddCustomOpeningDialog = true },
                    onDismissAddDialog = { showAddCustomOpeningDialog = false },
                    onStartVsMaia = { subScreen = ChessSubScreen.GAME }
                )
            }
        }
    }
}

@Composable
fun ChessDashboardContent(
    vm: ChessViewModel,
    totalPuzzleCount: Int,
    onContinueGame: () -> Unit,
    onNewGame: () -> Unit,
    onPlayVariants: () -> Unit,
    onReviewGames: () -> Unit,
    onTactics: () -> Unit,
    onOpenings: () -> Unit
) {
    val hasActiveGame = remember(vm.moveHistory.size, vm.isGameOver) {
        vm.moveHistory.isNotEmpty() && !vm.isGameOver
    }

    val puzzleCountLabel = if (totalPuzzleCount > 0) String.format(Locale.US, "%,d", totalPuzzleCount) else "15,000"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            "Campfire Chess Suite",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        Text(
            "Offline human-like Maia bots, Stockfish analysis, and Gemma LLM game review.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // 1. CONTINUE CURRENT GAME
        ChessDashboardCard(
            title = "Continue Current Game",
            subtitle = if (hasActiveGame) "${vm.currentGameTitle} • ${vm.statusMessage}" else "No active game in progress",
            icon = Icons.Default.PlayArrow,
            enabled = hasActiveGame,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            onClick = onContinueGame
        )

        // 2. NEW GAME
        ChessDashboardCard(
            title = "New Game",
            subtitle = "Start a match vs Maia, Stockfish, or Pass & Play",
            icon = Icons.Default.Add,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            onClick = onNewGame
        )

        // 2b. CHESS VARIANTS & SCP CONTAINMENT BREACH
        ChessDashboardCard(
            title = "Chess Variants & SCP Breach",
            subtitle = "Antichess, Nuclear/Atomic (Fairy-Stockfish), & SCP-173 / 096 / 049 / 106 / 939 / 4975 / 409",
            icon = Icons.Default.AutoAwesome,
            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f),
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            onClick = onPlayVariants
        )

        // 3. REVIEW GAMES & PGN
        ChessDashboardCard(
            title = "Review Games & PGN Import",
            subtitle = "Browse saved games, import PGNs, and run Stockfish reviews",
            icon = Icons.Default.Psychology,
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            onClick = onReviewGames
        )

        // 4. TACTICS TRAINER
        ChessDashboardCard(
            title = "Tactics & Blunders Trainer",
            subtitle = "Practice personal blunders & $puzzleCountLabel Lichess tactical puzzles",
            icon = Icons.Default.Lightbulb,
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            onClick = onTactics
        )

        // 5. OPENINGS TRAINER
        ChessDashboardCard(
            title = "Openings Repertoire Trainer",
            subtitle = "Practice The Cow, Italian, London, Caro-Kann, & custom lines",
            icon = Icons.Default.Settings,
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            onClick = onOpenings
        )
    }
}

@Composable
fun ChessDashboardCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    enabled: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(0.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (enabled) containerColor else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            contentColor = if (enabled) contentColor else MaterialTheme.colorScheme.outline
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = if (enabled) 0.4f else 0.2f))
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(48.dp),
                shape = CircleShape,
                color = if (enabled) contentColor.copy(alpha = 0.12f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.1f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        icon,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = if (enabled) contentColor else MaterialTheme.colorScheme.outline
                    )
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (enabled) contentColor.copy(alpha = 0.8f) else MaterialTheme.colorScheme.outline
                )
            }
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = if (enabled) contentColor.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MatchSetupDialog(
    vm: ChessViewModel,
    initialVariant: ChessVariant? = null,
    onDismiss: () -> Unit,
    onStartMatch: (PlayerColorChoice, OpponentType, String, Int, Boolean, ChessVariant, Set<ScpAnomalyType>) -> Unit
) {
    val context = LocalContext.current
    var selectedVariant by remember { mutableStateOf(initialVariant ?: vm.selectedVariant) }
    var breachAnomalies by remember { mutableStateOf(vm.selectedBreachAnomalies) }
    var selectedColorChoice by remember { mutableStateOf(vm.playerColorChoice) }
    var selectedOpponent by remember { mutableStateOf(vm.opponentType) }
    var maiaPresetId by remember { mutableStateOf(vm.selectedMaiaPresetId) }
    var sfElo by remember { mutableIntStateOf(vm.stockfishElo) }
    var hintsEnabled by remember { mutableStateOf(vm.showCasualPlayOptions) }

    val isFairyVariant = selectedVariant == ChessVariant.ANTICHESS || selectedVariant == ChessVariant.ATOMIC
    LaunchedEffect(selectedVariant) {
        if (isFairyVariant && selectedOpponent == OpponentType.MAIA) {
            selectedOpponent = OpponentType.STOCKFISH
        }
    }

    val availablePresets = remember { vm.getAvailableMaiaPresets() }
    val hasFairyNnue = remember(selectedVariant) {
        val uciName = selectedVariant.uciVariantName
        uciName != null && EngineBinaryResolver.getVariantNnueFile(context, uciName) != null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Chess Match Setup", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Variant Selector
                Text("Game Variant:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(ChessVariant.STANDARD, ChessVariant.ANTICHESS, ChessVariant.ATOMIC).forEach { v ->
                        FilterChip(
                            selected = selectedVariant == v,
                            onClick = { selectedVariant = v },
                            label = { Text("${v.emoji} ${v.shortName}", style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }

                Text("SCP Anomalies (iwantcheckmate):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ChessVariant.entries.filter { it.isScp }.forEach { v ->
                        FilterChip(
                            selected = selectedVariant == v,
                            onClick = { selectedVariant = v },
                            label = { Text("${v.emoji} ${v.shortName}", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                // Selected variant description card
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(0.dp),
                    color = if (selectedVariant.isScp) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                    else MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "${selectedVariant.emoji} ${selectedVariant.displayName}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            selectedVariant.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (isFairyVariant) {
                            Text(
                                if (hasFairyNnue) "✓ Fairy-Stockfish + Variant NNUE weights ready"
                                else "✓ Fairy-Stockfish engine ready (optional NNUE in Model Manager)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // Multi-SCP toggles for Containment Breach mode
                if (selectedVariant == ChessVariant.SCP_BREACH) {
                    Text("Active Breach Anomalies (${breachAnomalies.size}):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ScpAnomalyType.entries.forEach { anomaly ->
                            val active = anomaly in breachAnomalies
                            FilterChip(
                                selected = active,
                                onClick = {
                                    breachAnomalies = if (active && breachAnomalies.size > 1) {
                                        breachAnomalies - anomaly
                                    } else {
                                        breachAnomalies + anomaly
                                    }
                                },
                                label = { Text("${anomaly.emoji} ${anomaly.code}", style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }

                HorizontalDivider()

                // Play as
                Text("Play as:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedColorChoice == PlayerColorChoice.WHITE,
                        onClick = { selectedColorChoice = PlayerColorChoice.WHITE },
                        label = { Text("White ♔") },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = selectedColorChoice == PlayerColorChoice.RANDOM,
                        onClick = { selectedColorChoice = PlayerColorChoice.RANDOM },
                        label = { Text("Random 🎲") },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = selectedColorChoice == PlayerColorChoice.BLACK,
                        onClick = { selectedColorChoice = PlayerColorChoice.BLACK },
                        label = { Text("Black ♚") },
                        modifier = Modifier.weight(1f)
                    )
                }

                HorizontalDivider()

                // Opponent Type
                Text("Opponent Type:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!isFairyVariant) {
                        FilterChip(
                            selected = selectedOpponent == OpponentType.MAIA,
                            onClick = { selectedOpponent = OpponentType.MAIA },
                            label = { Text(if (selectedVariant.isScp) "Maia (Human-like + SCP Aware)" else "Maia (Human-like Bot)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    FilterChip(
                        selected = selectedOpponent == OpponentType.STOCKFISH,
                        onClick = { selectedOpponent = OpponentType.STOCKFISH },
                        label = {
                            Text(
                                when {
                                    isFairyVariant -> "Fairy-Stockfish Engine"
                                    selectedVariant.isScp -> "Stockfish (SCP-Aware)"
                                    else -> "Stockfish Engine"
                                }
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    FilterChip(
                        selected = selectedOpponent == OpponentType.PASS_AND_PLAY,
                        onClick = { selectedOpponent = OpponentType.PASS_AND_PLAY },
                        label = { Text("Pass & Play (2-Player Local)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Options for Maia
                if (selectedOpponent == OpponentType.MAIA) {
                    Text("Maia Personality & Level:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                    if (availablePresets.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(0.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "No Maia weight files found on device.",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    "Please download maia-1100.pb.gz or other Maia weights in Model Manager -> Chess Models tab.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    } else {
                        availablePresets.forEach { preset ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { maiaPresetId = preset.id }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = maiaPresetId == preset.id,
                                    onClick = { maiaPresetId = preset.id }
                                )
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(
                                        preset.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        "Uses ${preset.weightFile} (Temp: ${preset.temperature})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.outline
                                    )
                                }
                            }
                        }
                    }
                }

                // Options for Stockfish
                if (selectedOpponent == OpponentType.STOCKFISH) {
                    val eloText = if (sfElo <= 1000) "$sfElo Elo (Human-like Sampling)" else "$sfElo Elo (Level ${(sfElo - 1000) / 100 + 1})"
                    Text("Stockfish Target Strength: $eloText", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Slider(
                        value = sfElo.toFloat(),
                        onValueChange = { sfElo = (it / 100).toInt() * 100 },
                        valueRange = 400f..3000f,
                        steps = 25
                    )
                }

                HorizontalDivider()

                // Casual Play toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Casual Play Options", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                        Text("Enables in-game hints, takebacks, and optional eval bar", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = hintsEnabled,
                        onCheckedChange = { hintsEnabled = it }
                    )
                }

                // Live Eval bar toggle (ONLY present when Casual Play is toggled ON)
                if (hintsEnabled) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Show Live Evaluation Bar", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Switch(
                            checked = vm.showLiveEvalBar,
                            onCheckedChange = { vm.showLiveEvalBar = it }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onStartMatch(
                        selectedColorChoice,
                        selectedOpponent,
                        maiaPresetId,
                        sfElo,
                        hintsEnabled,
                        selectedVariant,
                        breachAnomalies
                    )
                },
                shape = RoundedCornerShape(0.dp)
            ) { Text("Start Match") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
        shape = RoundedCornerShape(0.dp)
    )
}

@Composable
fun ActiveGameScreen(
    vm: ChessViewModel,
    onSaveClick: () -> Unit,
    onSetupMatchClick: () -> Unit,
    onReviewClicked: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Game Over Banner
        if (vm.isGameOver) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(0.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Game Completed", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(vm.statusMessage, style = MaterialTheme.typography.bodySmall)
                    }
                    if (vm.selectedVariant == ChessVariant.STANDARD) {
                        Button(
                            onClick = {
                                vm.jumpToStart()
                                vm.analyzeCurrentGame(context)
                                onReviewClicked()
                            },
                            shape = RoundedCornerShape(0.dp)
                        ) {
                            Text("Review Game")
                        }
                    } else {
                        Button(
                            onClick = { vm.resetGame() },
                            shape = RoundedCornerShape(0.dp)
                        ) {
                            Text("Rematch")
                        }
                    }
                }
            }
        }

        // Engine Thinking Indicator
        AnimatedVisibility(visible = vm.isEngineThinking) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(0.dp),
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "🤖 ${if (vm.opponentType == OpponentType.MAIA) "Maia" else if (vm.selectedVariant == ChessVariant.ANTICHESS || vm.selectedVariant == ChessVariant.ATOMIC) "Fairy-Stockfish" else "Stockfish"} is thinking...",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Status pill
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(0.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
        ) {
            Text(
                text = vm.statusMessage,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Interactive Chessboard with Evaluation Bar (Eval bar ONLY shown in casual play)
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val showEval = vm.showCasualPlayOptions && vm.showLiveEvalBar
            val evalBarWidth = if (showEval) 22.dp else 0.dp
            val spacing = if (showEval) 10.dp else 0.dp
            val boardSize = (maxWidth - evalBarWidth - spacing).coerceAtMost(380.dp)

            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showEval) {
                    LiveEvaluationBar(
                        evalScoreCp = vm.evalScoreCp,
                        evalMateIn = vm.evalMateIn,
                        isFlipped = vm.isFlipped,
                        modifier = Modifier
                            .width(evalBarWidth)
                            .height(boardSize)
                    )
                    Spacer(Modifier.width(spacing))
                }

                ChessBoardComposable(
                    vm = vm,
                    modifier = Modifier.size(boardSize)
                )
            }
        }

        // Transport Controls & Move List Strip
        ChessTransportControls(vm)

        // Variant Info / SCP Containment HUD
        if (vm.selectedVariant.isScp && vm.scpState != null) {
            ScpContainmentHud(scpState = vm.scpState!!)
        } else if (vm.selectedVariant != ChessVariant.STANDARD) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(0.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            ) {
                Text(
                    text = "${vm.selectedVariant.emoji} ${vm.selectedVariant.displayName}: ${vm.selectedVariant.description}",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(10.dp),
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }

        // Clean Bottom Control Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!vm.isGameOver) {
                OutlinedButton(
                    onClick = { vm.resignGame() },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(0.dp)
                ) {
                    Icon(Icons.Default.Flag, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Resign")
                }
            }

            if (vm.showCasualPlayOptions) {
                OutlinedButton(
                    onClick = { vm.takeback() },
                    enabled = vm.moveHistory.isNotEmpty() && !vm.isEngineThinking,
                    shape = RoundedCornerShape(0.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Takeback")
                }

                if (!vm.isGameOver) {
                    OutlinedButton(
                        onClick = { vm.getGameHint() },
                        enabled = !vm.isEngineThinking,
                        shape = RoundedCornerShape(0.dp)
                    ) {
                        Icon(Icons.Default.Lightbulb, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Hint")
                    }
                }
            }
        }
    }
}

@Composable
fun StandaloneGameReviewScreen(
    vm: ChessViewModel,
    chatVm: ChatViewModel,
    context: Context
) {
    val analysis = vm.currentAnalysis
    val currentPlyAnalysis = remember(analysis, vm.currentPly) {
        if (vm.currentPly <= 0) null else analysis?.plyAnalysisList?.getOrNull(vm.currentPly - 1)
    }

    val isPlayerPly = remember(analysis, vm.currentPly, vm.reviewPlayerColor) {
        vm.isCurrentPlyPlayerMove()
    }

    val isTopCriticalSwing = remember(analysis, vm.currentPly, isPlayerPly) {
        isPlayerPly && analysis != null && analysis.topSwingPlies.contains(vm.currentPly)
    }

    // Automatically evaluate game with Stockfish immediately upon entering Review
    LaunchedEffect(vm.loadedGameEntity?.id) {
        if (vm.currentAnalysis == null && !vm.isAnalyzingGame && vm.moveHistory.isNotEmpty()) {
            vm.analyzeCurrentGame(context)
        }
    }

    // Auto-explain in-line at bottom ONLY on the player's top critical swings
    LaunchedEffect(vm.currentPly, currentPlyAnalysis?.ply, vm.isAnimatingKeyMoment) {
        if (!vm.isAnimatingKeyMoment && currentPlyAnalysis != null && isPlayerPly && isTopCriticalSwing) {
            vm.explainCurrentMoveWithGemma(chatVm)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Analyzing progress indicator
        if (vm.isAnalyzingGame) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(0.dp),
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Stockfish is analyzing game... (${vm.analysisProgress.first}/${vm.analysisProgress.second} moves)",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    LinearProgressIndicator(
                        progress = { if (vm.analysisProgress.second > 0) vm.analysisProgress.first.toFloat() / vm.analysisProgress.second.toFloat() else 0f },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Game Review Summary Card (Collapsible)
        if (analysis != null) {
            GameReviewSummaryCard(analysis = analysis)
        } else if (vm.moveHistory.isNotEmpty()) {
            OutlinedButton(
                onClick = { vm.analyzeCurrentGame(context) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(0.dp)
            ) {
                Icon(Icons.Default.Psychology, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Run Stockfish Full Game Review")
            }
        }

        // Chess Council Coach Bubble at the top of Game Review
        val reviewMood = currentPlyAnalysis?.classification.toCoachMood()
        val bubbleHeadline = if (currentPlyAnalysis != null) {
            val moveNum = (currentPlyAnalysis.ply + 1) / 2
            val dots = if (currentPlyAnalysis.ply % 2 != 0) "." else "..."
            val evalStr = String.format(Locale.US, "%+.2f", currentPlyAnalysis.evalAfterCp / 100.0f)
            "${currentPlyAnalysis.classification.symbol} $moveNum$dots ${currentPlyAnalysis.moveSan} is ${currentPlyAnalysis.classification.displayName.lowercase()}, $evalStr"
        } else {
            "Step through your moves or jump to a key moment."
        }
        val bubbleBody = when {
            vm.coachExplanationText.isNotBlank() -> vm.coachExplanationText
            currentPlyAnalysis != null && isPlayerPly -> "Tap Explain to hear Chess Council's breakdown of this move."
            currentPlyAnalysis != null -> "Opponent's move. Step forward to review your response."
            else -> "Ready to review when you are."
        }
        ChessCouncilBubble(
            mood = reviewMood,
            headline = bubbleHeadline,
            bodyText = bubbleBody,
            isThinking = vm.isCoachThinking,
            classification = currentPlyAnalysis?.classification,
            footer = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (vm.currentAnalysis != null) {
                        OutlinedButton(
                            onClick = { vm.jumpToNextKeyMoment() },
                            shape = RoundedCornerShape(0.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("Next Key Moment", style = MaterialTheme.typography.labelSmall)
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }

                    if (currentPlyAnalysis != null && isPlayerPly) {
                        Button(
                            onClick = { vm.explainCurrentMoveWithGemma(chatVm) },
                            enabled = !vm.isCoachThinking,
                            shape = RoundedCornerShape(0.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            if (vm.isCoachThinking) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            } else {
                                Text("Explain Move", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        )

        // Interactive Chessboard with Evaluation Bar
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val evalBarWidth = 24.dp
            val spacing = 10.dp
            val boardSize = (maxWidth - evalBarWidth - spacing).coerceAtMost(380.dp)

            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiveEvaluationBar(
                    evalScoreCp = if (vm.continuationPreviewStep != null) vm.evalScoreCp else (currentPlyAnalysis?.evalAfterCp ?: vm.evalScoreCp),
                    evalMateIn = null,
                    projectedEvalCp = currentPlyAnalysis?.projectedEval5MovesCp ?: vm.evalScore5MovesCp,
                    isFlipped = vm.isFlipped,
                    modifier = Modifier
                        .width(evalBarWidth)
                        .height(boardSize)
                )
                Spacer(Modifier.width(spacing))

                ChessBoardComposable(
                    vm = vm,
                    modifier = Modifier.size(boardSize)
                )
            }
        }

        // Transport Controls & Move List Strip
        ChessTransportControls(vm)

        // Engine Continuation Card ONLY for the player's own moves
        if (currentPlyAnalysis != null && isPlayerPly) {
            EngineContinuationCard(
                vm = vm,
                plyAnalysis = currentPlyAnalysis
            )
        }
    }
}

@Composable
fun EngineContinuationCard(
    vm: ChessViewModel,
    plyAnalysis: PlyAnalysis
) {
    if (plyAnalysis.classification == MoveClassification.BEST ||
        plyAnalysis.classification == MoveClassification.BOOK ||
        plyAnalysis.classification == MoveClassification.GOOD) return

    val badgeColor = Color(plyAnalysis.classification.colorHex)
    val startBoardBefore = remember(plyAnalysis) { ChessRulesEngine.parseFen(plyAnalysis.fenBefore) }
    val startBoardAfter = remember(plyAnalysis) { ChessRulesEngine.parseFen(plyAnalysis.fenAfter) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(0.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(0.dp),
                        color = badgeColor
                    ) {
                        Text(
                            text = "${plyAnalysis.classification.displayName} ${plyAnalysis.classification.symbol}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.Black,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Move played: ${plyAnalysis.moveSan}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                }

                Text(
                    text = String.format(Locale.US, "Eval: %+.1f", plyAnalysis.evalAfterCp / 100.0f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }

            HorizontalDivider()

            // Best Move Continuation Line (What the user SHOULD have done)
            if (plyAnalysis.bestPvSan.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "⭐ Stockfish Best Line (${plyAnalysis.bestMoveSan}):",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF4CAF50)
                        )

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { vm.previewPrevContinuationStep(startBoardBefore, plyAnalysis.bestPvUci) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.NavigateBefore, contentDescription = "Prev Move")
                            }
                            IconButton(
                                onClick = { vm.previewNextContinuationStep(startBoardBefore, plyAnalysis.bestPvUci) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.NavigateNext, contentDescription = "Next Move")
                            }
                        }
                    }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        items(plyAnalysis.bestPvSan.take(10).indices.toList()) { index ->
                            val san = plyAnalysis.bestPvSan[index]
                            val isSelected = !vm.previewIsRefutation && (vm.continuationPreviewStep == index)
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    vm.previewContinuationStep(startBoardBefore, plyAnalysis.bestPvUci, index)
                                },
                                label = { Text(san, style = MaterialTheme.typography.labelSmall) },
                                shape = RoundedCornerShape(0.dp)
                            )
                        }
                    }
                }
            }

            // Opponent Refutation / Punishment Line (What happens after the blunder)
            if (plyAnalysis.refutationPvSan.isNotEmpty()) {
                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "⚠️ Punishment Line (Opponent's Refutation):",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.error
                    )

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        items(plyAnalysis.refutationPvSan.take(10).indices.toList()) { index ->
                            val san = plyAnalysis.refutationPvSan[index]
                            val isSelected = vm.previewIsRefutation && (vm.continuationPreviewStep == index)
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    vm.previewRefutationStep(startBoardAfter, plyAnalysis.refutationPvUci, index)
                                },
                                label = { Text(san, style = MaterialTheme.typography.labelSmall) },
                                shape = RoundedCornerShape(0.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GameReviewSummaryCard(
    analysis: FullGameAnalysis
) {
    var expanded by remember { mutableStateOf(false) }
    val playerSide = analysis.resolvedPlayerColor
    val playerLabel = if (playerSide == ChessColor.WHITE) "White" else "Black"
    val playerAcc = if (playerSide == ChessColor.WHITE) analysis.whiteAccuracy else analysis.blackAccuracy
    val playerPlies = remember(analysis, playerSide) {
        analysis.plyAnalysisList.filter { analysis.isPlayerPly(it.ply) }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded },
        shape = RoundedCornerShape(0.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Compact Header Row (Always Visible)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = String.format(Locale.US, "Game Review (%s) | Accuracy: %.1f%%", playerLabel, playerAcc),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = MaterialTheme.colorScheme.outline
                )
            }

            // Collapsible Stats Details (Focused on Player's Side)
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HorizontalDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Your Side ($playerLabel)", style = MaterialTheme.typography.labelMedium)
                            Text(
                                String.format(Locale.US, "%.1f%%", playerAcc),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF4CAF50)
                            )
                        }
                        ClassificationCountColumn("Your Moves ($playerLabel)", playerPlies)
                    }
                }
            }
        }
    }
}

@Composable
fun ClassificationCountColumn(label: String, plies: List<PlyAnalysis>) {
    val brilliantCount = plies.count { it.classification == MoveClassification.BRILLIANT }
    val greatCount = plies.count { it.classification == MoveClassification.GREAT }
    val bestCount = plies.count { it.classification == MoveClassification.BEST }
    val excellentCount = plies.count { it.classification == MoveClassification.EXCELLENT || it.classification == MoveClassification.GOOD }
    val inaccCount = plies.count { it.classification == MoveClassification.INACCURACY }
    val mistakeCount = plies.count { it.classification == MoveClassification.MISTAKE }
    val missCount = plies.count { it.classification == MoveClassification.MISS }
    val blunderCount = plies.count { it.classification == MoveClassification.BLUNDER }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
        if (brilliantCount > 0) Text("!! Brilliant: $brilliantCount", style = MaterialTheme.typography.labelSmall, color = Color(0xFF1B5E20))
        if (greatCount > 0) Text("! Great: $greatCount", style = MaterialTheme.typography.labelSmall, color = Color(0xFF2196F3))
        Text("✓ Best: $bestCount", style = MaterialTheme.typography.labelSmall, color = Color(0xFF4CAF50))
        Text("⭐ Excellent/Good: $excellentCount", style = MaterialTheme.typography.labelSmall, color = Color(0xFF8BC34A))
        Text("?! Inaccuracies: $inaccCount", style = MaterialTheme.typography.labelSmall, color = Color(0xFFFBC02D))
        Text("? Mistakes: $mistakeCount", style = MaterialTheme.typography.labelSmall, color = Color(0xFFFF9800))
        if (missCount > 0) Text("❌ Misses: $missCount", style = MaterialTheme.typography.labelSmall, color = Color(0xFFE91E63))
        Text("?? Blunders: $blunderCount", style = MaterialTheme.typography.labelSmall, color = Color(0xFFF44336))
    }
}

enum class CoachMood {
    GRAVE,      // Blunders
    PATIENT,    // Inaccuracies, Mistakes, Misses, Hint nudges
    SURPRISED,  // Great / Brilliant moves
    PROUD       // Best, Excellent, Good, Book, Neutral
}

fun MoveClassification?.toCoachMood(): CoachMood = when (this) {
    MoveClassification.BLUNDER -> CoachMood.GRAVE
    MoveClassification.INACCURACY, MoveClassification.MISTAKE, MoveClassification.MISS -> CoachMood.PATIENT
    MoveClassification.BRILLIANT, MoveClassification.GREAT -> CoachMood.SURPRISED
    MoveClassification.BEST, MoveClassification.EXCELLENT, MoveClassification.GOOD, MoveClassification.BOOK, null -> CoachMood.PROUD
}

@Composable
fun ChessCouncilAvatar(
    mood: CoachMood,
    modifier: Modifier = Modifier
) {
    val drawableRes = when (mood) {
        CoachMood.GRAVE -> R.drawable.coach_council_grave
        CoachMood.PATIENT -> R.drawable.coach_council_patient
        CoachMood.SURPRISED -> R.drawable.coach_council_surprised
        CoachMood.PROUD -> R.drawable.coach_council_proud
    }
    val borderColor = when (mood) {
        CoachMood.GRAVE -> Color(0xFFF44336)
        CoachMood.PATIENT -> Color(0xFFFF9800)
        CoachMood.SURPRISED -> Color(0xFF4CAF50)
        CoachMood.PROUD -> MaterialTheme.colorScheme.primary
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = Color(0xFF141522),
        border = BorderStroke(1.5.dp, borderColor.copy(alpha = 0.85f))
    ) {
        androidx.compose.foundation.Image(
            painter = androidx.compose.ui.res.painterResource(id = drawableRes),
            contentDescription = "Chess Council ($mood)",
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
fun ChessCouncilBubble(
    mood: CoachMood,
    headline: String,
    bodyText: String,
    isThinking: Boolean = false,
    classification: MoveClassification? = null,
    modifier: Modifier = Modifier,
    footer: (@Composable () -> Unit)? = null
) {
    val accentColor = classification?.let { Color(it.colorHex) } ?: MaterialTheme.colorScheme.primary
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ChessCouncilAvatar(
            mood = mood,
            modifier = Modifier.size(64.dp)
        )

        Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(4.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f))
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "CHESS COUNCIL",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (classification != null) {
                        Surface(
                            shape = RoundedCornerShape(2.dp),
                            color = accentColor
                        ) {
                            Text(
                                text = "${classification.symbol} ${classification.displayName}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.Black,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }

                if (headline.isNotBlank()) {
                    Text(
                        text = headline,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                if (isThinking && bodyText.isBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Chess Council is thinking...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else if (bodyText.isNotBlank()) {
                    Text(
                        text = bodyText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                if (footer != null) {
                    Spacer(Modifier.height(2.dp))
                    footer()
                }
            }
        }
    }
}

@Composable
fun CoachExplanationCard(
    vm: ChessViewModel,
    chatVm: ChatViewModel,
    showExplainButton: Boolean = true
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(0.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Action controls row (Next Key Moment + Explain Move)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (vm.currentAnalysis != null) {
                    OutlinedButton(
                        onClick = { vm.jumpToNextKeyMoment() },
                        shape = RoundedCornerShape(0.dp)
                    ) {
                        Text("Next Key Moment")
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }

                if (showExplainButton) {
                    Button(
                        onClick = { vm.explainCurrentMoveWithGemma(chatVm) },
                        enabled = !vm.isCoachThinking,
                        shape = RoundedCornerShape(0.dp)
                    ) {
                        if (vm.isCoachThinking) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Text("Explain Move")
                        }
                    }
                }
            }

            // In-line Streaming Explanation
            if (vm.isCoachThinking || vm.coachExplanationText.isNotBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(0.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (vm.isCoachThinking && vm.coachExplanationText.isBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Coach is analyzing move...", style = MaterialTheme.typography.bodySmall)
                            }
                        } else {
                            Text(
                                vm.coachExplanationText,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LiveEvaluationBar(
    evalScoreCp: Int?,
    evalMateIn: Int?,
    modifier: Modifier = Modifier,
    projectedEvalCp: Int? = null,
    isFlipped: Boolean = false
) {
    val whiteRatio = when {
        evalMateIn != null -> if (evalMateIn > 0) 1.0f else 0.0f
        evalScoreCp != null -> {
            val cp = evalScoreCp.coerceIn(-1000, 1000)
            (0.5f + (cp / 2000.0f)).coerceIn(0.05f, 0.95f)
        }
        else -> 0.5f
    }

    val scoreText = when {
        evalMateIn != null -> "M$evalMateIn"
        evalScoreCp != null -> String.format(Locale.US, "%+.1f", evalScoreCp / 100.0f)
        else -> "0.0"
    }

    val topIsWhite = isFlipped
    val topRatio = if (topIsWhite) whiteRatio else (1.0f - whiteRatio)
    val bottomRatio = 1.0f - topRatio

    val topColor = if (topIsWhite) Color.White else Color.DarkGray
    val bottomColor = if (topIsWhite) Color.DarkGray else Color.White

    val scoreOnTop = topRatio >= bottomRatio
    val topTextColor = if (topIsWhite) Color.Black else Color.White
    val bottomTextColor = if (topIsWhite) Color.White else Color.Black

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(0.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(topRatio.coerceAtLeast(0.01f))
                    .background(topColor),
                contentAlignment = Alignment.Center
            ) {
                if (scoreOnTop) {
                    Text(scoreText, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = topTextColor)
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(bottomRatio.coerceAtLeast(0.01f))
                    .background(bottomColor),
                contentAlignment = Alignment.Center
            ) {
                if (!scoreOnTop) {
                    Text(scoreText, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = bottomTextColor)
                }
            }
        }
    }
}

@Composable
fun getPieceDrawableRes(piece: Piece): Int {
    return when (piece.color) {
        ChessColor.WHITE -> when (piece.type) {
            PieceType.PAWN -> R.drawable.ic_chess_wp
            PieceType.KNIGHT -> R.drawable.ic_chess_wn
            PieceType.BISHOP -> R.drawable.ic_chess_wb
            PieceType.ROOK -> R.drawable.ic_chess_wr
            PieceType.QUEEN -> R.drawable.ic_chess_wq
            PieceType.KING -> R.drawable.ic_chess_wk
        }
        ChessColor.BLACK -> when (piece.type) {
            PieceType.PAWN -> R.drawable.ic_chess_bp
            PieceType.KNIGHT -> R.drawable.ic_chess_bn
            PieceType.BISHOP -> R.drawable.ic_chess_bb
            PieceType.ROOK -> R.drawable.ic_chess_br
            PieceType.QUEEN -> R.drawable.ic_chess_bq
            PieceType.KING -> R.drawable.ic_chess_bk
        }
    }
}

@Composable
fun ChessBoardComposable(
    vm: ChessViewModel,
    modifier: Modifier = Modifier
) {
    val activePuzzle = vm.activePuzzleState
    val activeOpening = vm.activeOpeningState

    val board = when {
        vm.activeTab == 3 && activePuzzle != null -> activePuzzle.boardState
        vm.activeTab == 4 && activeOpening != null -> activeOpening.boardState
        vm.continuationPreviewBoard != null -> vm.continuationPreviewBoard!!
        else -> vm.boardState
    }

    val lastMove = when {
        vm.activeTab == 3 && activePuzzle != null -> activePuzzle.lastMove
        vm.activeTab == 4 && activeOpening != null -> activeOpening.moveHistory.lastOrNull()?.move
        else -> vm.lastMove
    }

    val isFlipped = vm.isFlipped
    val selected = vm.selectedSquare
    val legals = vm.legalMovesForSelected
    val analysis = vm.currentAnalysis
    val plyAnalysis = remember(analysis, vm.currentPly, vm.activeTab) {
        if (vm.activeTab != 2 || vm.currentPly <= 0) null else analysis?.plyAnalysisList?.getOrNull(vm.currentPly - 1)
    }
    val isPlayerReviewMove = remember(analysis, vm.currentPly, vm.reviewPlayerColor) {
        vm.isCurrentPlyPlayerMove()
    }

    val hintUci = vm.currentHintUci
    val hintFrom = hintUci?.let { Square.parse(it.take(2)) }
    val hintTo = hintUci?.let { Square.parse(it.drop(2).take(2)) }

    val kingInCheck = remember(board, vm.selectedVariant) {
        if (ChessVariantRules.isInCheck(board, board.sideToMove, vm.selectedVariant)) {
            ChessVariantRules.findKing(board, board.sideToMove)
        } else null
    }
    val activeScpState = if (vm.activeTab == 1 && vm.selectedVariant.isScp) vm.scpState else null
    val atomicExploded = if (vm.activeTab == 1 && vm.selectedVariant == ChessVariant.ATOMIC) vm.lastExplodedSquares else emptySet()
    val atomicCenter = if (vm.activeTab == 1 && vm.selectedVariant == ChessVariant.ATOMIC) vm.lastExplosionCenter else null

    // Pawn Promotion Dialog
    val pendingProm = vm.pendingPromotion
    if (pendingProm != null) {
        AlertDialog(
            onDismissRequest = { vm.cancelPromotion() },
            title = { Text("Choose Promotion Piece", fontWeight = FontWeight.Bold) },
            text = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    val sideColor = board.sideToMove
                    val promTypes = if (vm.activeTab == 1) ChessVariantRules.allowedPromotions(vm.selectedVariant)
                        else listOf(PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT)
                    promTypes.forEach { type ->
                        val p = Piece(sideColor, type)
                        Surface(
                            modifier = Modifier
                                .size(50.dp)
                                .clickable { vm.choosePromotion(type) },
                            shape = RoundedCornerShape(0.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                androidx.compose.foundation.Image(
                                    painter = androidx.compose.ui.res.painterResource(id = getPieceDrawableRes(p)),
                                    contentDescription = "${p.color} ${p.type}",
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            shape = RoundedCornerShape(0.dp)
        )
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(0.dp),
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                for (displayRank in 7 downTo 0) {
                    val rank = if (isFlipped) 7 - displayRank else displayRank
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        for (displayFile in 0..7) {
                            val file = if (isFlipped) 7 - displayFile else displayFile
                            val square = Square(file, rank)
                            val piece = board.pieceAt(square)
                            val isSelected = (selected == square)
                            val isLegalDest = legals.any { it.to == square }
                            val isLastMoveFrom = (lastMove?.from == square)
                            val isLastMoveTo = (lastMove?.to == square)
                            val isKingInCheck = (kingInCheck == square)
                            val isHintSquare = (activePuzzle?.hintSquare == square || hintFrom == square || hintTo == square)

                            val darkSquareColor = Color(0xFFB58863)
                            val lightSquareColor = Color(0xFFF0D9B5)
                            val baseColor = if (square.isLight) lightSquareColor else darkSquareColor

                            val scpEntity = activeScpState?.entityAt(square)
                            val isCorroded = activeScpState?.corrodedSquares?.contains(square) == true
                            val isCrystalHazard = activeScpState?.crystalHazardSquares?.containsKey(square) == true
                            val crystalTurns = activeScpState?.crystalInfected?.get(square)
                            val isCrackedTarget = activeScpState?.crackedSquare == square
                            val isZombie = activeScpState?.zombieSquares?.contains(square) == true
                            val isExploded = square in atomicExploded

                            val squareBg = when {
                                scpEntity != null -> when {
                                    scpEntity.isEnraged -> Color(0xFFB71C1C)
                                    scpEntity.type == ScpAnomalyType.SCP_173 && scpEntity.isObserved -> Color(0xFF2E5C3B)
                                    scpEntity.type == ScpAnomalyType.SCP_173 && !scpEntity.isObserved -> Color(0xFF8E2424)
                                    else -> Color(0xFF26262E)
                                }
                                isExploded -> Color(0xFFFF6D00).copy(alpha = 0.72f)
                                isKingInCheck -> Color(0xFFE57373)
                                isCorroded -> Color(0xFF4A148C).copy(alpha = 0.72f)
                                isCrystalHazard -> Color(0xFF00ACC1).copy(alpha = 0.65f)
                                isHintSquare -> Color(0xFFFF9800)
                                isSelected -> Color(0xFFFBC02D)
                                isLastMoveFrom || isLastMoveTo -> Color(0xFFCDDC39).copy(alpha = 0.7f)
                                else -> baseColor
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .background(squareBg)
                                    .clickable { vm.selectSquare(square) },
                                contentAlignment = Alignment.Center
                            ) {
                                if (displayFile == 0) {
                                    Text(
                                        text = "${rank + 1}",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (square.isLight) darkSquareColor else lightSquareColor,
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(2.dp)
                                    )
                                }
                                if (displayRank == 0) {
                                    Text(
                                        text = "${('a' + file)}",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (square.isLight) darkSquareColor else lightSquareColor,
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(2.dp)
                                    )
                                }

                                if (scpEntity != null) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Text(
                                            text = scpEntity.type.emoji,
                                            fontSize = 18.sp,
                                            lineHeight = 18.sp
                                        )
                                        Text(
                                            text = scpEntity.type.code.removePrefix("SCP-"),
                                            fontSize = 8.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = Color.White,
                                            lineHeight = 9.sp
                                        )
                                    }
                                } else if (piece != null) {
                                    androidx.compose.foundation.Image(
                                        painter = androidx.compose.ui.res.painterResource(id = getPieceDrawableRes(piece)),
                                        contentDescription = "${piece.color} ${piece.type}",
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(3.dp)
                                    )
                                } else if (atomicCenter == square) {
                                    Text("💥", fontSize = 18.sp)
                                } else if (isCrystalHazard) {
                                    Text("💎", fontSize = 15.sp)
                                } else if (isCorroded) {
                                    Text("🕳️", fontSize = 14.sp)
                                }

                                // Status badges on affected pieces
                                if (isCrackedTarget && activeScpState != null) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .background(Color(0xFFD50000))
                                            .padding(horizontal = 2.dp)
                                    ) {
                                        Text(
                                            "⏳${activeScpState.crackCountdown}",
                                            fontSize = 8.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                    }
                                }
                                if (crystalTurns != null) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .background(Color(0xFF00838F))
                                            .padding(horizontal = 2.dp)
                                    ) {
                                        Text(
                                            "💎$crystalTurns",
                                            fontSize = 8.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                    }
                                }
                                if (isZombie) {
                                    Text(
                                        "☣️",
                                        fontSize = 10.sp,
                                        modifier = Modifier.align(Alignment.BottomStart).padding(1.dp)
                                    )
                                }

                                if (isLegalDest) {
                                    if (piece == null) {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(Color(0x80000000))
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(2.dp)
                                                .clip(RoundedCornerShape(0.dp))
                                                .background(Color(0x55FF0000))
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Arrow Canvas for Best Move (Green) & Player Move (White) on the player's moves in Game Review
            if (plyAnalysis != null && isPlayerReviewMove) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val bestFrom = Square.parse(plyAnalysis.bestMoveUci.take(2))
                    val bestTo = Square.parse(plyAnalysis.bestMoveUci.drop(2).take(2))

                    val playedFrom = Square.parse(plyAnalysis.moveUci.take(2))
                    val playedTo = Square.parse(plyAnalysis.moveUci.drop(2).take(2))

                    // Draw player's move in WHITE
                    if (playedFrom != null && playedTo != null) {
                        drawArrow(playedFrom, playedTo, Color(0xDDFFFFFF), isFlipped)
                    }

                    // Draw Stockfish's best move in GREEN
                    if (bestFrom != null && bestTo != null) {
                        drawArrow(bestFrom, bestTo, Color(0xCC4CAF50), isFlipped)
                    }
                }
            } else if (hintFrom != null && hintTo != null) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawArrow(hintFrom, hintTo, Color(0xCC4CAF50), isFlipped)
                }
            } else if (activeOpening != null && activeOpening.mode == OpeningMode.LEARN && !activeOpening.isCompleted) {
                val bookMove = activeOpening.bookMoves.getOrNull(activeOpening.currentMoveIndex)
                if (bookMove != null) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawArrow(bookMove.from, bookMove.to, Color(0xCC4CAF50), isFlipped)
                    }
                }
            }
        }
    }
}

fun DrawScope.drawArrow(
    from: Square,
    to: Square,
    color: Color,
    isFlipped: Boolean
) {
    val cellSize = size.width / 8f

    val f1 = if (isFlipped) 7 - from.file else from.file
    val r1 = if (isFlipped) from.rank else 7 - from.rank

    val f2 = if (isFlipped) 7 - to.file else to.file
    val r2 = if (isFlipped) to.rank else 7 - to.rank

    val startX = f1 * cellSize + cellSize / 2f
    val startY = r1 * cellSize + cellSize / 2f
    val endX = f2 * cellSize + cellSize / 2f
    val endY = r2 * cellSize + cellSize / 2f

    val strokeWidth = cellSize * 0.12f

    drawLine(
        color = color,
        start = Offset(startX, startY),
        end = Offset(endX, endY),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round
    )

    val angle = Math.atan2((endY - startY).toDouble(), (endX - startX).toDouble())
    val arrowHeadSize = cellSize * 0.25f
    val arrowAngle = Math.PI / 6

    val x1 = endX - arrowHeadSize * Math.cos(angle - arrowAngle).toFloat()
    val y1 = endY - arrowHeadSize * Math.sin(angle - arrowAngle).toFloat()
    val x2 = endX - arrowHeadSize * Math.cos(angle + arrowAngle).toFloat()
    val y2 = endY - arrowHeadSize * Math.sin(angle + arrowAngle).toFloat()

    val path = Path().apply {
        moveTo(endX, endY)
        lineTo(x1, y1)
        lineTo(x2, y2)
        close()
    }
    drawPath(path, color)
}

@Composable
fun ChessTransportControls(vm: ChessViewModel) {
    val listState = rememberLazyListState()

    LaunchedEffect(vm.currentPly) {
        if (vm.moveHistory.isNotEmpty()) {
            val targetIndex = (vm.currentPly - 1).coerceIn(0, vm.moveHistory.size - 1)
            listState.animateScrollToItem(targetIndex)
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (vm.moveHistory.isNotEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(0.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            ) {
                LazyRow(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(vm.moveHistory.indices.toList()) { index ->
                        val moveRecord = vm.moveHistory[index]
                        val ply = index + 1
                        val isSelected = (ply == vm.currentPly)
                        val moveNum = (index / 2) + 1
                        val isWhiteMove = (index % 2 == 0)

                        val analysis = vm.currentAnalysis
                        val reviewColor = analysis?.resolvedPlayerColor ?: vm.reviewPlayerColor
                        val isPlayerMove = (isWhiteMove == (reviewColor == ChessColor.WHITE))
                        val plyItem = analysis?.plyAnalysisList?.getOrNull(index)
                        val classif = if (isPlayerMove) plyItem?.classification else null

                        val badgeText = classif?.symbol ?: ""
                        val labelText = if (isWhiteMove) "$moveNum. ${moveRecord.san} $badgeText" else "${moveRecord.san} $badgeText"

                        val badgeBg = classif?.let { Color(it.colorHex) } ?: (if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)

                        Surface(
                            modifier = Modifier.clickable { vm.jumpToPly(ply) },
                            shape = RoundedCornerShape(0.dp),
                            color = if (classif != null) badgeBg.copy(alpha = 0.85f) else badgeBg,
                            border = BorderStroke(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                            )
                        ) {
                            Text(
                                text = labelText.trim(),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (classif != null) Color.Black else (if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { vm.jumpToStart() }) {
                Icon(Icons.Default.FirstPage, contentDescription = "Jump to Start")
            }
            IconButton(onClick = { vm.stepBack() }) {
                Icon(Icons.Default.NavigateBefore, contentDescription = "Step Back")
            }
            IconButton(onClick = { vm.stepForward() }) {
                Icon(Icons.Default.NavigateNext, contentDescription = "Step Forward")
            }
            IconButton(onClick = { vm.jumpToEnd() }) {
                Icon(Icons.Default.LastPage, contentDescription = "Jump to End")
            }
            IconButton(onClick = { vm.toggleFlipBoard() }) {
                Icon(Icons.Default.SwapVert, contentDescription = "Flip Board")
            }
        }
    }
}

@Composable
fun ReviewAndImportTabContent(
    vm: ChessViewModel,
    savedGames: List<ChessGameEntity>,
    onImportClick: () -> Unit,
    onGameSelected: (ChessGameEntity) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Saved Games & PGN Reviews", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Button(onClick = onImportClick, shape = RoundedCornerShape(0.dp)) {
                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Import PGN")
            }
        }

        if (savedGames.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(0.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "No saved chess games yet. Play a game or import a PGN!",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(savedGames) { game ->
                    ChessGameRowItem(
                        game = game,
                        onLoad = {
                            onGameSelected(game)
                        },
                        onDelete = { vm.deleteGame(game.id) }
                    )
                }
            }
        }
    }
}

@Composable
fun ChessGameRowItem(
    game: ChessGameEntity,
    onLoad: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onLoad() },
        shape = RoundedCornerShape(0.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        game.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(0.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            game.result,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "${game.whitePlayer} vs ${game.blackPlayer} • ${formatDate(game.createdAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }

            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Delete Game", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
fun TacticsTabContent(
    vm: ChessViewModel,
    chatVm: ChatViewModel,
    puzzles: List<ChessPuzzleEntity>,
    totalPuzzleCount: Int
) {
    val activeState = vm.activePuzzleState

    val categories = listOf("All", "Fork", "Pin", "Skewer", "Discovered Attack", "Sacrifice", "Advanced Pawn", "Checkmate", "Deflection", "Hanging Piece", "Endgame")

    val filteredPuzzles = remember(puzzles, vm.puzzleThemeFilter) {
        if (vm.puzzleThemeFilter == "ALL") {
            puzzles
        } else {
            val query = when (vm.puzzleThemeFilter) {
                "Fork" -> "fork"
                "Pin" -> "pin"
                "Skewer" -> "skewer"
                "Discovered Attack" -> "discovered"
                "Sacrifice" -> "sacrifice"
                "Advanced Pawn" -> "advancedPawn"
                "Checkmate" -> "mate"
                "Deflection" -> "deflection"
                "Hanging Piece" -> "hanging"
                "Endgame" -> "endgame"
                else -> vm.puzzleThemeFilter.lowercase()
            }
            puzzles.filter { it.themes.contains(query, ignoreCase = true) }
        }
    }

    if (activeState != null) {
        // ACTIVE PUZZLE VIEW: clean screen with ONLY active puzzle, board, hint & solution buttons
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Rating ${activeState.puzzle.rating}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Find the winning move for ${activeState.userColor.name.lowercase().replaceFirstChar { it.titlecase() }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = { vm.closeActivePuzzle() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Exit Puzzle")
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(0.dp),
                color = if (activeState.isSolved) Color(0xFF4CAF50).copy(alpha = 0.15f) else if (activeState.isFailed) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f) else MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, if (activeState.isSolved) Color(0xFF4CAF50) else if (activeState.isFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            ) {
                Text(
                    text = activeState.feedbackMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(12.dp),
                    color = if (activeState.isSolved) Color(0xFF2E7D32) else if (activeState.isFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                )
            }

            BoxWithConstraints(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                val boardSize = maxWidth.coerceAtMost(380.dp)
                ChessBoardComposable(
                    vm = vm,
                    modifier = Modifier.size(boardSize)
                )
            }

            // Transport Controls & Move List Strip
            ChessTransportControls(vm)

            // ONLY Hint and Solution buttons on bottom
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { vm.showPuzzleHint() },
                    shape = RoundedCornerShape(0.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Lightbulb, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Hint")
                }

                OutlinedButton(
                    onClick = { vm.showPuzzleSolution() },
                    shape = RoundedCornerShape(0.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Solution")
                }
            }

            AnimatedVisibility(visible = activeState.isSolved || activeState.isFailed) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { vm.retryActivePuzzle() },
                        shape = RoundedCornerShape(0.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Retry")
                    }

                    Button(
                        onClick = { vm.playNextPuzzle(filteredPuzzles) },
                        shape = RoundedCornerShape(0.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Next Puzzle")
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Default.NavigateNext, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    } else {
        // TACTICS DASHBOARD VIEW
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                "Tactics Trainer",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            // Category filter chips
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Select Motif Category:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(categories) { cat ->
                        val isSelected = (vm.puzzleThemeFilter.equals(cat, ignoreCase = true) || (cat == "All" && vm.puzzleThemeFilter == "ALL"))
                        FilterChip(
                            selected = isSelected,
                            onClick = { vm.puzzleThemeFilter = if (cat == "All") "ALL" else cat },
                            label = { Text(cat) },
                            shape = RoundedCornerShape(0.dp)
                        )
                    }
                }
            }

            // Stats Header, Radar Chart, and Strengths
            PuzzleDashboard(vm = vm, puzzles = filteredPuzzles)

            // Available Puzzles Header
            val displayCount = maxOf(totalPuzzleCount, filteredPuzzles.size)
            Text(
                "Browse ${if (vm.puzzleThemeFilter == "ALL") "All" else vm.puzzleThemeFilter} Puzzles (${String.format(Locale.US, "%,d", displayCount)} available)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )

            if (filteredPuzzles.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(0.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                ) {
                    Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text("No puzzles match this category.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline)
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    filteredPuzzles.take(25).forEach { puzzle ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { vm.startTacticsPuzzle(puzzle) },
                            shape = RoundedCornerShape(0.dp),
                            colors = CardDefaults.cardColors(containerColor = if (puzzle.solved) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Rating ${puzzle.rating} • ${puzzle.themes.take(45)}", fontWeight = FontWeight.Bold)
                                    Text(if (puzzle.sourceGameId != null) "Personal Blunder" else "Tactics Pack", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                                }
                                if (puzzle.solved) {
                                    Surface(shape = RoundedCornerShape(0.dp), color = Color(0xFF4CAF50)) {
                                        Text("Solved ✓", style = MaterialTheme.typography.labelSmall, color = Color.White, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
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

@Composable
fun ThemeRadarChart(
    stats: PuzzleStatsSummary,
    modifier: Modifier = Modifier
) {
    val themes = listOf("Fork", "Pin", "Skewer", "Discovered Attack", "Sacrifice", "Advanced Pawn", "Checkmate", "Deflection")
    val textMeasurer = rememberTextMeasurer()
    val primaryColor = MaterialTheme.colorScheme.primary
    val gridColor = Color.DarkGray.copy(alpha = 0.5f)
    val labelColor = MaterialTheme.colorScheme.onSurface

    val labelStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 8.5.sp,
        fontWeight = FontWeight.Bold,
        color = labelColor
    )

    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = minOf(size.width, size.height) / 2f - 38.dp.toPx()
        val numSides = themes.size

        // 1. Draw 3 Concentric Web Grid Rings
        val steps = 3
        for (step in 1..steps) {
            val r = radius * (step.toFloat() / steps)
            val gridPath = Path()
            for (i in 0 until numSides) {
                val angle = (i * 2 * Math.PI / numSides) - (Math.PI / 2)
                val x = center.x + r * Math.cos(angle).toFloat()
                val y = center.y + r * Math.sin(angle).toFloat()
                if (i == 0) gridPath.moveTo(x, y) else gridPath.lineTo(x, y)
            }
            gridPath.close()
            drawPath(gridPath, color = gridColor, style = Stroke(width = 1.dp.toPx()))
        }

        // 2. Draw Web Spokes & Labels with Scores
        for (i in 0 until numSides) {
            val angle = (i * 2 * Math.PI / numSides) - (Math.PI / 2)
            val cosA = Math.cos(angle).toFloat()
            val sinA = Math.sin(angle).toFloat()

            val outerX = center.x + radius * cosA
            val outerY = center.y + radius * sinA
            drawLine(start = center, end = Offset(outerX, outerY), color = gridColor, strokeWidth = 1.dp.toPx())

            // Label Position
            val labelRadius = radius + 20.dp.toPx()
            val lx = center.x + labelRadius * cosA
            val ly = center.y + labelRadius * sinA

            val themeName = themes[i]
            val stat = stats.themeStats.firstOrNull { it.theme.contains(themeName, ignoreCase = true) }
            val scoreText = if (stat != null && stat.totalCount > 0) "${stat.successRate.toInt()}%" else "--"
            val displayLabel = "$themeName\n$scoreText"

            val layoutResult = textMeasurer.measure(
                AnnotatedString(displayLabel),
                labelStyle.copy(textAlign = TextAlign.Center)
            )
            val tx = lx - (layoutResult.size.width / 2f)
            val ty = ly - (layoutResult.size.height / 2f)
            drawText(textLayoutResult = layoutResult, topLeft = Offset(tx, ty))
        }

        // 3. Map User Success Rates to Vertices
        val dataPath = Path()
        val dataPoints = mutableListOf<Offset>()

        for (i in 0 until numSides) {
            val themeName = themes[i]
            val stat = stats.themeStats.firstOrNull { it.theme.contains(themeName, ignoreCase = true) }
            val rate = if (stat != null && stat.totalCount > 0) (stat.successRate / 100f).coerceIn(0.15f, 1.0f) else 0.5f

            val angle = (i * 2 * Math.PI / numSides) - (Math.PI / 2)
            val r = radius * rate
            val x = center.x + r * Math.cos(angle).toFloat()
            val y = center.y + r * Math.sin(angle).toFloat()
            val point = Offset(x, y)
            dataPoints.add(point)

            if (i == 0) dataPath.moveTo(x, y) else dataPath.lineTo(x, y)
        }
        dataPath.close()

        // Draw Translucent Primary Fill & Outline
        drawPath(dataPath, color = primaryColor.copy(alpha = 0.35f))
        drawPath(dataPath, color = primaryColor, style = Stroke(width = 2.dp.toPx()))

        // Draw Vertex Points
        dataPoints.forEach { pt ->
            drawCircle(color = primaryColor, radius = 4.dp.toPx(), center = pt)
            drawCircle(color = Color.White, radius = 2.dp.toPx(), center = pt)
        }
    }
}

@Composable
fun PuzzleDashboard(
    vm: ChessViewModel,
    puzzles: List<ChessPuzzleEntity>
) {
    val stats by vm.puzzleStatsSummary.collectAsState()
    val improvementAreas = stats.themeStats.filter { it.totalCount >= 1 && it.successRate < 50f }.sortedBy { it.successRate }
    val strengths = stats.themeStats.filter { it.totalCount >= 1 && it.successRate >= 50f }.sortedByDescending { it.successRate }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Stats Header Row
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(0.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Performance", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
                    Text("${vm.userPuzzleRating}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Played", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
                    Text("${stats.totalPlayed}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Solved %", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
                    Text(
                        String.format(Locale.US, "%.1f%%", stats.solvePercentage),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF4CAF50)
                    )
                }
            }
        }

        // 2. Start Training Button
        Button(
            onClick = {
                vm.playNextPuzzle(puzzles)
            },
            shape = RoundedCornerShape(0.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth().height(50.dp)
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            val targetLabel = if (vm.puzzleThemeFilter == "ALL") "Training" else "${vm.puzzleThemeFilter} Training"
            Text(
                "Start $targetLabel (${vm.userPuzzleRating} Target)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        // 3. Spider / Radar Chart
        Text("Theme Mastery Radar", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        ThemeRadarChart(
            stats = stats,
            modifier = Modifier.fillMaxWidth().height(230.dp)
        )

        // 4. Strengths & Weaknesses
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(0.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("⚠️ Improvement", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                    if (improvementAreas.isEmpty()) {
                        Text("No weak areas yet!", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                    } else {
                        improvementAreas.take(3).forEach { item ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(item.theme, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                Text(String.format(Locale.US, "%.0f%%", item.successRate), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }

            Card(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(0.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                border = BorderStroke(1.dp, Color(0xFF4CAF50).copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("⭐ Strengths", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = Color(0xFF4CAF50))
                    if (strengths.isEmpty()) {
                        Text("Solve more puzzles to reveal!", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                    } else {
                        strengths.take(3).forEach { item ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(item.theme, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                Text(String.format(Locale.US, "%.0f%%", item.successRate), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = Color(0xFF4CAF50))
                            }
                        }
                    }
                }
            }
        }
    }
}
@Composable
fun OpeningsTabContent(
    vm: ChessViewModel,
    chatVm: ChatViewModel,
    openings: List<ChessOpeningEntity>,
    showAddDialog: Boolean,
    onOpenAddDialog: () -> Unit,
    onDismissAddDialog: () -> Unit,
    onStartVsMaia: () -> Unit
) {
    val context = LocalContext.current
    var customName by rememberSaveable { mutableStateOf("") }
    var customColor by remember { mutableStateOf("WHITE") }
    var customPgn by rememberSaveable { mutableStateOf("") }

    val activeState = vm.activeOpeningState

    val importOpeningLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let { vm.importOpeningUri(context, it) }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = onDismissAddDialog,
            title = { Text("Add Custom Opening Line", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = customName,
                        onValueChange = { customName = it },
                        label = { Text("Opening Name") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(0.dp)
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = customColor == "WHITE",
                            onClick = { customColor = "WHITE" },
                            label = { Text("White Line") },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = customColor == "BLACK",
                            onClick = { customColor = "BLACK" },
                            label = { Text("Black Line") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = customPgn,
                        onValueChange = { customPgn = it },
                        label = { Text("PGN Moves e.g. 1. e4 e5 2. Nf3 Nc6") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        shape = RoundedCornerShape(0.dp)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (customName.isNotBlank() && customPgn.isNotBlank()) {
                            vm.saveCustomOpening(customName, customColor, customPgn)
                            onDismissAddDialog()
                            customName = ""
                            customPgn = ""
                        }
                    },
                    enabled = customName.isNotBlank() && customPgn.isNotBlank(),
                    shape = RoundedCornerShape(0.dp)
                ) { Text("Save Opening") }
            },
            dismissButton = { TextButton(onClick = onDismissAddDialog) { Text("Cancel") } },
            shape = RoundedCornerShape(0.dp)
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Openings Repertoire Trainer",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = { importOpeningLauncher.launch("*/*") },
                    shape = RoundedCornerShape(0.dp)
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Import")
                }
                Button(onClick = onOpenAddDialog, shape = RoundedCornerShape(0.dp)) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add Line")
                }
            }
        }

        // Active Opening Player
        if (activeState != null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(0.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
            ) {
                Column(
                    modifier = Modifier
                        .padding(16.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(activeState.opening.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Surface(shape = RoundedCornerShape(0.dp), color = MaterialTheme.colorScheme.primary) {
                            Text(
                                if (activeState.mode == OpeningMode.LEARN) "Learn Mode" else "Drill Mode",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Text(
                        text = activeState.feedbackMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (activeState.isCompleted) Color(0xFF4CAF50) else MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Board
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        val bSize = maxWidth.coerceAtMost(380.dp)
                        ChessBoardComposable(
                            vm = vm,
                            modifier = Modifier.size(bSize)
                        )
                    }

                    // Chessable Explanation Button
                    Button(
                        onClick = { vm.explainOpeningWithCoach(chatVm) },
                        enabled = !vm.isCoachThinking,
                        shape = RoundedCornerShape(0.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("📖 Explain Opening Strategy (Chessable Style)")
                    }

                    if (vm.coachExplanationText.isNotBlank()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(0.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                        ) {
                            Text(
                                vm.coachExplanationText,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    if (activeState.isCompleted) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            OutlinedButton(
                                onClick = { vm.startOpeningDrill(activeState.opening, activeState.mode) },
                                shape = RoundedCornerShape(0.dp)
                            ) { Text("Drill Again") }

                            Button(
                                onClick = {
                                    vm.continueOpeningVsMaia()
                                    onStartVsMaia()
                                },
                                shape = RoundedCornerShape(0.dp)
                            ) { Text("Continue vs Maia") }
                        }
                    }
                }
            }
        }

        // Repertoire List
        Text("Repertoire (${openings.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

        if (openings.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(0.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            ) {
                Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text("No opening repertoires saved yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(openings) { opening ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(0.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("${opening.eco} - ${opening.name}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                Surface(shape = RoundedCornerShape(0.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                                    Text(
                                        opening.userColor,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }

                            Text("Moves: ${opening.pgnMoves}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                            Text("Practiced ${opening.timesPracticed} times", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = { vm.startOpeningDrill(opening, OpeningMode.LEARN) },
                                    shape = RoundedCornerShape(0.dp)
                                ) { Text("Learn") }

                                Spacer(Modifier.width(8.dp))

                                Button(
                                    onClick = { vm.startOpeningDrill(opening, OpeningMode.DRILL) },
                                    shape = RoundedCornerShape(0.dp)
                                ) { Text("Drill") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScpContainmentHud(scpState: ScpBoardState) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(0.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "🚨 SCP Containment Monitor",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.error
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                scpState.entities.forEach { entity ->
                    val statusText = when (entity.type) {
                        ScpAnomalyType.SCP_173 -> if (entity.isObserved) "👁 Watched (${entity.square.name})" else "⚠️ UNOBSERVED (${entity.square.name})"
                        ScpAnomalyType.SCP_096 -> if (entity.isEnraged) "🔥 RAGING (${entity.rageTurnsLeft}t)" else "Docile (${entity.square.name})"
                        ScpAnomalyType.SCP_939 -> "Noise ${scpState.lastNoiseLevel} (${entity.square.name})"
                        else -> entity.square.name
                    }
                    val chipBg = when {
                        entity.isEnraged || (entity.type == ScpAnomalyType.SCP_173 && !entity.isObserved) ->
                            MaterialTheme.colorScheme.errorContainer
                        else -> MaterialTheme.colorScheme.surface
                    }
                    Surface(
                        shape = RoundedCornerShape(0.dp),
                        color = chipBg,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                    ) {
                        Text(
                            "${entity.type.emoji} ${entity.type.code}: $statusText",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                if (ScpAnomalyType.SCP_4975 in scpState.activeAnomalies && scpState.crackedSquare != null) {
                    Surface(
                        shape = RoundedCornerShape(0.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)
                    ) {
                        Text(
                            "⏳ 4975 Target: ${scpState.crackedSquare.name} (${scpState.crackCountdown}t)",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Pocket Dimension Tray (SCP-106)
            if (scpState.pocketDimension.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(0.dp),
                    color = Color(0xFF311B92).copy(alpha = 0.25f),
                    border = BorderStroke(1.dp, Color(0xFF7E57C2))
                ) {
                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "🕳️ Pocket Dimension (Capture an enemy to rescue!)",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            scpState.pocketDimension.forEach { item ->
                                Text(
                                    "${item.piece.unicodeSymbol} (${item.turnsRemaining}t)",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // Recent Anomaly Events
            if (scpState.eventLog.isNotEmpty()) {
                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    scpState.eventLog.take(3).forEach { ev ->
                        Text(
                            ev,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

fun formatDate(timestamp: Long): String {
    return SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(timestamp))
}
