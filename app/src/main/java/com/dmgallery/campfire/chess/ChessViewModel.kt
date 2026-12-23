package com.dmgallery.campfire

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

enum class OpponentType {
    PASS_AND_PLAY, MAIA, STOCKFISH
}

enum class PlayerColorChoice {
    WHITE, BLACK, RANDOM
}

data class MaiaPreset(
    val id: String,
    val displayName: String,
    val elo: Int,
    val weightFile: String,
    val temperature: Float,
    val tempDecayMoves: Int,
    val noise: Boolean
)

object MaiaPresets {
    val ALL = listOf(
        MaiaPreset("maia_600", "Maia 600 (Beginner)", 600, "maia-1100.pb.gz", 2.6f, 0, true),
        MaiaPreset("maia_800", "Maia 800 (Casual)", 800, "maia-1100.pb.gz", 1.8f, 0, false),
        MaiaPreset("maia_950", "Maia 950 (Club Novice)", 950, "maia-1100.pb.gz", 1.1f, 0, false),
        MaiaPreset("maia_1100", "Maia 1100 (Standard)", 1100, "maia-1100.pb.gz", 0.5f, 0, false),
        MaiaPreset("maia_1300", "Maia 1300", 1300, "maia-1300.pb.gz", 0.2f, 0, false),
        MaiaPreset("maia_1500", "Maia 1500", 1500, "maia-1500.pb.gz", 0.2f, 0, false),
        MaiaPreset("maia_1700", "Maia 1700", 1700, "maia-1700.pb.gz", 0.2f, 0, false),
        MaiaPreset("maia_1900", "Maia 1900", 1900, "maia-1900.pb.gz", 0.2f, 0, false)
    )

    fun get(id: String): MaiaPreset = ALL.firstOrNull { it.id == id } ?: ALL[3]
}

data class ThemeStat(
    val theme: String,
    val totalCount: Int,
    val passedCount: Int,
    val successRate: Float
)

data class PuzzleStatsSummary(
    val totalPlayed: Int = 0,
    val totalPassed: Int = 0,
    val solvePercentage: Float = 0f,
    val themeStats: List<ThemeStat> = emptyList(),
    val strengths: List<ThemeStat> = emptyList(),
    val weaknesses: List<ThemeStat> = emptyList()
)

class ChessViewModel(app: Application) : AndroidViewModel(app) {
    private val database = DatabaseProvider.get(app)
    private val chessDao = database.chessDao()

    val savedGames: StateFlow<List<ChessGameEntity>> = chessDao.observeAllGames()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedPuzzles: StateFlow<List<ChessPuzzleEntity>> = chessDao.observeAllPuzzles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val totalPuzzleCount: StateFlow<Int> = chessDao.observePuzzleCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val savedOpenings: StateFlow<List<ChessOpeningEntity>> = chessDao.observeAllOpenings()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    var userPuzzleRating by mutableIntStateOf(1200)
        private set

    val puzzleStatsSummary: StateFlow<PuzzleStatsSummary> = chessDao.observeAllAttempts()
        .map { attempts ->
            if (attempts.isEmpty()) {
                PuzzleStatsSummary()
            } else {
                val totalPlayed = attempts.size
                val totalPassed = attempts.count { it.passed }
                val solvePercentage = (totalPassed.toFloat() / totalPlayed * 100f)

                var currentRating = 1200
                for (att in attempts) {
                    currentRating = (currentRating + att.ratingChange).coerceAtLeast(600)
                }
                userPuzzleRating = currentRating

                val themeMap = mutableMapOf<String, Pair<Int, Int>>()
                for (att in attempts) {
                    val rawTokens = if (att.themes.contains(",") || att.themes.contains(";")) {
                        att.themes.split(",", ";")
                    } else {
                        att.themes.split(Regex("\\s+"))
                    }
                    val themes = rawTokens.map { it.trim() }.filter { it.isNotBlank() }
                    for (t in themes) {
                        val normalized = when {
                            t.contains("fork", ignoreCase = true) -> "Fork"
                            t.contains("pin", ignoreCase = true) -> "Pin"
                            t.contains("skewer", ignoreCase = true) -> "Skewer"
                            t.contains("discovered", ignoreCase = true) -> "Discovered Attack"
                            t.contains("sacrifice", ignoreCase = true) -> "Sacrifice"
                            t.contains("advancedPawn", ignoreCase = true) || t.contains("promotion", ignoreCase = true) -> "Advanced Pawn"
                            t.contains("mate", ignoreCase = true) -> "Checkmate"
                            t.contains("deflection", ignoreCase = true) || t.contains("attraction", ignoreCase = true) -> "Deflection"
                            t.contains("hanging", ignoreCase = true) -> "Hanging Piece"
                            t.contains("endgame", ignoreCase = true) -> "Endgame"
                            else -> t.replaceFirstChar { c -> c.titlecase() }
                        }
                        val current = themeMap.getOrDefault(normalized, Pair(0, 0))
                        themeMap[normalized] = Pair(current.first + 1, current.second + (if (att.passed) 1 else 0))
                    }
                }

                val themeStatsList = themeMap.map { (theme, pair) ->
                    val (tot, pass) = pair
                    ThemeStat(theme, tot, pass, if (tot > 0) (pass.toFloat() / tot * 100f) else 0f)
                }.sortedByDescending { it.totalCount }

                val strengths = themeStatsList.filter { it.totalCount >= 2 && it.successRate >= 60f }.sortedByDescending { it.successRate }
                val weaknesses = themeStatsList.filter { it.totalCount >= 2 && it.successRate < 60f }.sortedBy { it.successRate }

                PuzzleStatsSummary(
                    totalPlayed = totalPlayed,
                    totalPassed = totalPassed,
                    solvePercentage = solvePercentage,
                    themeStats = themeStatsList,
                    strengths = strengths,
                    weaknesses = weaknesses
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PuzzleStatsSummary())

    var activeTab by mutableIntStateOf(0) // 0: Hub/Dashboard, 1: Play Board, 2: Review/Import, 3: Tactics, 4: Openings

    // Match Setup State
    var selectedVariant by mutableStateOf(ChessVariant.STANDARD)
    var selectedBreachAnomalies by mutableStateOf(
        setOf(ScpAnomalyType.SCP_173, ScpAnomalyType.SCP_096, ScpAnomalyType.SCP_049)
    )
    var opponentType by mutableStateOf(OpponentType.MAIA)
    var selectedMaiaPresetId by mutableStateOf("maia_1100")
    var stockfishElo by mutableIntStateOf(1000) // 400..3000
    var playerColorChoice by mutableStateOf(PlayerColorChoice.WHITE)
    var playerColor by mutableStateOf(ChessColor.WHITE)
    var reviewPlayerColor by mutableStateOf(ChessColor.WHITE)
        private set
    var showLiveEvalBar by mutableStateOf(true)
    var showCasualPlayOptions by mutableStateOf(false)
    var currentHintUci by mutableStateOf<String?>(null)
        private set

    // Variant & SCP State
    var scpState by mutableStateOf<ScpBoardState?>(null)
        private set
    private var scpHistory: List<ScpBoardState?> = emptyList()
    var lastExplodedSquares by mutableStateOf<Set<Square>>(emptySet())
        private set
    var lastExplosionCenter by mutableStateOf<Square?>(null)
        private set

    // Board & Game State
    var boardState by mutableStateOf(ChessRulesEngine.initialBoard())
        private set

    var moveHistory by mutableStateOf<List<MoveRecord>>(emptyList())
        private set

    var currentPly by mutableIntStateOf(0)
        private set

    var selectedSquare by mutableStateOf<Square?>(null)
        private set

    var legalMovesForSelected by mutableStateOf<List<Move>>(emptyList())
        private set

    var isFlipped by mutableStateOf(false)
        private set

    var pendingPromotion by mutableStateOf<Pair<Square, Square>?>(null)
        private set

    var currentGameTitle by mutableStateOf("New Game")
        private set

    var statusMessage by mutableStateOf("White to move")
        private set

    var isEngineThinking by mutableStateOf(false)
        private set

    var evalScoreCp by mutableStateOf<Int?>(null)
        private set

    var evalScore5MovesCp by mutableStateOf<Int?>(null)
        private set

    var evalMateIn by mutableStateOf<Int?>(null)
        private set

    var isGameOver by mutableStateOf(false)
        private set

    var lastSavedGameId by mutableStateOf<String?>(null)
        private set

    var loadedGameEntity by mutableStateOf<ChessGameEntity?>(null)
        private set

    // Analysis & Coach State
    var currentAnalysis by mutableStateOf<FullGameAnalysis?>(null)
        private set

    var isAnalyzingGame by mutableStateOf(false)
        private set

    var analysisProgress by mutableStateOf(0 to 0)
        private set

    var coachExplanationText by mutableStateOf("")
        private set

    var isCoachThinking by mutableStateOf(false)
        private set

    // Active Tactics & Openings Trainer States
    var activePuzzleState by mutableStateOf<ActivePuzzleState?>(null)
        private set

    var puzzleSourceFilter by mutableStateOf("ALL") // "ALL", "BLUNDERS", "LICHESS"
    var puzzleThemeFilter by mutableStateOf("ALL")  // "ALL", "Fork", "Pin", "Mate", "Hanging"
    var puzzleRatingFilter by mutableStateOf("ALL") // "ALL", "600-1000", "1000-1400"

    var activeOpeningState by mutableStateOf<ActiveOpeningState?>(null)
        private set

    private var activeEngine: UciEngine? = null
    private var persistentHintEngine: UciEngine? = null
    private var hintJob: Job? = null
    private var coachJob: Job? = null
    private var precalculatedHintUci by mutableStateOf<String?>(null)
    private var evalJob: Job? = null

    val lastMove: Move? get() = moveHistory.getOrNull(currentPly - 1)?.move

    var bundledLoadProgress by mutableIntStateOf(0)
        private set
    var bundledLoadTarget by mutableIntStateOf(100000)
        private set
    @Volatile
    private var isLoadingBundledPuzzles = false

    fun isCurrentPlyPlayerMove(): Boolean {
        if (currentPly <= 0) return false
        val isWhitePly = (currentPly % 2 != 0)
        val targetColor = currentAnalysis?.resolvedPlayerColor ?: reviewPlayerColor
        return if (targetColor == ChessColor.WHITE) isWhitePly else !isWhitePly
    }

    private fun clearCoachMessage() {
        coachJob?.cancel()
        coachJob = null
        isCoachThinking = false
        coachExplanationText = ""
    }

    fun loadBundledPuzzles(context: Context, forceReload: Boolean = false) {
        if (isLoadingBundledPuzzles) return
        isLoadingBundledPuzzles = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                // Remove old broken p_* seed puzzles and duplicate legacy blunder puzzles
                chessDao.deleteLegacySeedPuzzles()
                chessDao.deleteUnsolvedLegacyBlunderPuzzles()

                val lichessCount = chessDao.getLichessPuzzleCount()
                if (lichessCount < 90000 || forceReload) {
                    val app = context.applicationContext as Application
                    val res = app.resources
                    val rawId = res.getIdentifier("lichess_100k", "raw", app.packageName)
                        .takeIf { it != 0 }
                        ?: res.getIdentifier("lichess_puzzles", "raw", app.packageName)

                    if (rawId != 0) {
                        try {
                            withContext(Dispatchers.Main) {
                                bundledLoadTarget = 100000
                                bundledLoadProgress = 1
                            }
                            res.openRawResource(rawId).use { inputStream ->
                                val sequence = ChessTacticsTrainer.parseLichessCsvStream(inputStream)
                                var loadedCount = 0
                                sequence.chunked(2500).forEach { chunk ->
                                    chessDao.insertPuzzles(chunk)
                                    loadedCount += chunk.size
                                    withContext(Dispatchers.Main) {
                                        bundledLoadProgress = loadedCount
                                    }
                                }
                            }
                            withContext(Dispatchers.Main) {
                                bundledLoadProgress = 0
                            }
                        } catch (e: Exception) {
                            android.util.Log.e("ChessViewModel", "Error preloading lichess_100k raw resource", e)
                            withContext(Dispatchers.Main) {
                                bundledLoadProgress = 0
                            }
                            if (chessDao.getPuzzleCount() == 0) {
                                ChessSeedData.SEED_PUZZLES.forEach { chessDao.savePuzzle(it) }
                            }
                        }
                    } else if (chessDao.getPuzzleCount() == 0) {
                        ChessSeedData.SEED_PUZZLES.forEach { chessDao.savePuzzle(it) }
                    }
                }
            } finally {
                isLoadingBundledPuzzles = false
            }
        }
    }

    fun downloadMorePuzzles(context: Context) {
        loadBundledPuzzles(context, forceReload = true)
    }

    fun selectTab(tab: Int) {
        activeTab = tab
        if (tab == 3) {
            loadBundledPuzzles(getApplication())
        }
    }

    init {
        loadBundledPuzzles(getApplication())
        viewModelScope.launch(Dispatchers.IO) {
            val openings = chessDao.observeAllOpenings().first()
            if (openings.isEmpty()) {
                ChessSeedData.SEED_OPENINGS.forEach { chessDao.saveOpening(it) }
            }
        }
    }

    fun getInstalledMaiaWeightFiles(): List<String> {
        val extFiles = getApplication<Application>().getExternalFilesDir(null) ?: return emptyList()
        val dir = File(extFiles, "models/chess")
        if (!dir.exists()) return emptyList()
        return dir.listFiles { _, name -> name.startsWith("maia-") && name.endsWith(".pb.gz") }
            ?.map { it.name }?.sorted() ?: emptyList()
    }

    fun getAvailableMaiaPresets(): List<MaiaPreset> {
        val installed = getInstalledMaiaWeightFiles()
        return MaiaPresets.ALL.filter { preset ->
            installed.contains(preset.weightFile)
        }
    }

    fun toggleFlipBoard() {
        isFlipped = !isFlipped
    }

    fun startNewGame(
        choice: PlayerColorChoice = playerColorChoice,
        opponent: OpponentType = opponentType,
        maiaPresetId: String = selectedMaiaPresetId,
        sfElo: Int = stockfishElo,
        hintsEnabled: Boolean = showCasualPlayOptions,
        variant: ChessVariant = selectedVariant,
        breachAnomalies: Set<ScpAnomalyType> = selectedBreachAnomalies
    ) {
        activeTab = 1
        activePuzzleState = null
        activeOpeningState = null
        showCasualPlayOptions = hintsEnabled
        currentHintUci = null
        precalculatedHintUci = null
        selectedVariant = variant
        selectedBreachAnomalies = breachAnomalies
        playerColorChoice = choice
        val assignedColor = when (choice) {
            PlayerColorChoice.WHITE -> ChessColor.WHITE
            PlayerColorChoice.BLACK -> ChessColor.BLACK
            PlayerColorChoice.RANDOM -> if (kotlin.random.Random.nextBoolean()) ChessColor.WHITE else ChessColor.BLACK
        }
        playerColor = assignedColor
        reviewPlayerColor = assignedColor
        // Antichess & Atomic don't support standard Maia weights; auto-switch to Fairy-Stockfish if Maia was chosen
        val effectiveOpponent = if ((variant == ChessVariant.ANTICHESS || variant == ChessVariant.ATOMIC) && opponent == OpponentType.MAIA) {
            OpponentType.STOCKFISH
        } else {
            opponent
        }
        opponentType = effectiveOpponent
        selectedMaiaPresetId = maiaPresetId
        stockfishElo = sfElo
        isFlipped = (assignedColor == ChessColor.BLACK)

        val initBoard = ChessVariantRules.initialBoard(variant)
        boardState = initBoard
        moveHistory = emptyList()
        currentPly = 0
        selectedSquare = null
        legalMovesForSelected = emptyList()
        pendingPromotion = null
        isGameOver = false
        lastSavedGameId = null
        loadedGameEntity = null
        currentAnalysis = null
        lastExplodedSquares = emptySet()
        lastExplosionCenter = null
        clearCoachMessage()

        if (variant.isScp) {
            val activeAnomalies = if (variant == ChessVariant.SCP_BREACH) {
                breachAnomalies.ifEmpty { variant.defaultScpAnomalies }
            } else {
                variant.defaultScpAnomalies
            }
            val initScp = ScpChessEngine.createInitialState(activeAnomalies, initBoard)
            scpState = initScp
            scpHistory = listOf(initScp)
        } else {
            scpState = null
            scpHistory = emptyList()
        }

        val opponentName = getOpponentName()
        currentGameTitle = if (variant == ChessVariant.STANDARD) {
            "Vs $opponentName"
        } else {
            "${variant.emoji} ${variant.shortName} • $opponentName"
        }
        updateStatus(boardState)

        triggerEngineMoveIfNeeded()
        precalculateHintIfNeeded()
    }

    private fun precalculateHintIfNeeded() {
        hintJob?.cancel()
        precalculatedHintUci = null

        if (selectedVariant != ChessVariant.STANDARD) return
        if (!showCasualPlayOptions || isEngineThinking || isGameOver) return
        if (currentPly < moveHistory.size) return

        val currentBoard = boardState
        if (opponentType != OpponentType.PASS_AND_PLAY && currentBoard.sideToMove != playerColor) return

        val context = getApplication<Application>()
        val sfBin = EngineBinaryResolver.getStockfishBinary(context) ?: return

        val movesUci = moveHistory.map { it.move.uci }
        val startFen = if (moveHistory.isNotEmpty()) moveHistory.first().fenBefore else ChessRulesEngine.toFen(currentBoard)
        val currentFen = ChessRulesEngine.toFen(currentBoard)

        hintJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                var engine = persistentHintEngine
                if (engine == null || !engine.isRunning) {
                    val newEng = UciEngine()
                    if (newEng.start(sfBin)) {
                        newEng.setOption("Skill Level", "20")
                        newEng.setOption("Threads", "2")
                        newEng.setOption("Hash", "16")
                        persistentHintEngine = newEng
                        engine = newEng
                    }
                }

                if (engine != null && engine.isRunning) {
                    val result = engine.evaluateOrMove(
                        fen = currentFen,
                        movesUci = movesUci,
                        depth = 12,
                        movetimeMs = 500,
                        initialFen = startFen
                    )
                    val bestUci = result?.bestMove
                    withContext(Dispatchers.Main) {
                        precalculatedHintUci = bestUci
                    }
                }
            } catch (_: Exception) {
                // Interrupted
            }
        }
    }

    fun getGameHint() {
        if (!showCasualPlayOptions || isEngineThinking || isGameOver) return
        if (currentPly < moveHistory.size) return

        val currentBoard = boardState
        if (selectedVariant != ChessVariant.STANDARD) {
            statusMessage = "Finding variant hint..."
            val context = getApplication<Application>()
            val variant = selectedVariant
            val currentScp = scpState
            val movesUci = moveHistory.map { it.move.uci }
            val startFen = if (moveHistory.isNotEmpty()) moveHistory.first().fenBefore else ChessRulesEngine.toFen(currentBoard)
            viewModelScope.launch(Dispatchers.IO) {
                val hintMove = ChessVariantAi.chooseBestMove(
                    context = context,
                    board = currentBoard,
                    variant = variant,
                    scpState = currentScp,
                    opponentType = OpponentType.STOCKFISH,
                    maiaPresetId = selectedMaiaPresetId,
                    stockfishElo = 1800,
                    movesUci = movesUci,
                    startFen = startFen
                )
                withContext(Dispatchers.Main) {
                    if (hintMove != null) {
                        currentHintUci = hintMove.uci
                        val san = ChessVariantRules.moveToSan(currentBoard, hintMove, variant, currentScp)
                        statusMessage = "Hint: Consider $san"
                    } else {
                        statusMessage = "Hint unavailable."
                    }
                }
            }
            return
        }

        val availableHint = precalculatedHintUci

        if (availableHint != null) {
            currentHintUci = availableHint
            val move = ChessRulesEngine.uciToMove(currentBoard, availableHint)
            val san = move?.let { ChessRulesEngine.moveToSan(currentBoard, it) } ?: availableHint
            statusMessage = "Hint: Stockfish suggests $san"
        } else {
            statusMessage = "Stockfish is finding hint..."
            val context = getApplication<Application>()
            val sfBin = EngineBinaryResolver.getStockfishBinary(context)

            if (sfBin != null) {
                viewModelScope.launch(Dispatchers.IO) {
                    try {
                        val movesUci = moveHistory.map { it.move.uci }
                        val startFen = if (moveHistory.isNotEmpty()) moveHistory.first().fenBefore else ChessRulesEngine.toFen(currentBoard)
                        val currentFen = ChessRulesEngine.toFen(currentBoard)

                        var engine = persistentHintEngine
                        if (engine == null || !engine.isRunning) {
                            val newEng = UciEngine()
                            if (newEng.start(sfBin)) {
                                newEng.setOption("Skill Level", "20")
                                newEng.setOption("Threads", "2")
                                newEng.setOption("Hash", "16")
                                persistentHintEngine = newEng
                                engine = newEng
                            }
                        }

                        if (engine != null && engine.isRunning) {
                            val result = engine.evaluateOrMove(
                                fen = currentFen,
                                movesUci = movesUci,
                                depth = 10,
                                movetimeMs = 400,
                                initialFen = startFen
                            )

                            val hintUci = result?.bestMove
                            withContext(Dispatchers.Main) {
                                if (hintUci != null) {
                                    currentHintUci = hintUci
                                    val move = ChessRulesEngine.uciToMove(currentBoard, hintUci)
                                    val san = move?.let { ChessRulesEngine.moveToSan(currentBoard, it) } ?: hintUci
                                    statusMessage = "Hint: Stockfish suggests $san"
                                } else {
                                    statusMessage = "Hint unavailable."
                                }
                            }
                        }
                    } catch (t: Throwable) {
                        withContext(Dispatchers.Main) {
                            statusMessage = "Hint error: ${t.message}"
                        }
                    }
                }
            } else {
                val legals = if (activeTab == 3 && activePuzzleState != null || activeTab == 4 && activeOpeningState != null) {
            ChessRulesEngine.generateLegalMoves(currentBoard)
        } else {
            ChessVariantRules.generateLegalMoves(currentBoard, selectedVariant, scpState)
        }
                val bestMove = legals.firstOrNull() ?: return
                currentHintUci = bestMove.uci
                val san = ChessRulesEngine.moveToSan(currentBoard, bestMove)
                statusMessage = "Hint: Consider $san"
            }
        }
    }

    fun takeback() {
        if (isEngineThinking || moveHistory.isEmpty()) return
        clearContinuationPreview()
        currentHintUci = null
        precalculatedHintUci = null

        val undoCount = if (opponentType != OpponentType.PASS_AND_PLAY && moveHistory.size >= 2) 2 else 1
        val remainingMoves = moveHistory.dropLast(undoCount)
        moveHistory = remainingMoves
        currentPly = remainingMoves.size

        val newBoard = if (remainingMoves.isEmpty()) {
            ChessVariantRules.initialBoard(selectedVariant)
        } else {
            ChessRulesEngine.parseFen(remainingMoves.last().fenAfter)
        }

        if (selectedVariant.isScp && scpHistory.isNotEmpty()) {
            val trimmedScp = scpHistory.take(remainingMoves.size + 1)
            scpHistory = trimmedScp
            scpState = trimmedScp.lastOrNull()
        }
        lastExplodedSquares = emptySet()
        lastExplosionCenter = null

        boardState = newBoard
        selectedSquare = null
        legalMovesForSelected = emptyList()
        isGameOver = false
        currentAnalysis = null

        updateStatus(newBoard)
        precalculateHintIfNeeded()
    }

    fun selectSquare(square: Square) {
        // If in tactics trainer mode
        val activePuzzle = activePuzzleState
        if (activeTab == 3 && activePuzzle != null) {
            handleTacticsSquareClick(square)
            return
        }

        // If in openings trainer mode
        val activeOpening = activeOpeningState
        if (activeTab == 4 && activeOpening != null) {
            handleOpeningsSquareClick(square)
            return
        }

        // Disable moves in Game Review mode
        if (activeTab == 2) return

        // CRITICAL HISTORY MOVE LOCKING: Disable moves if viewing historical ply (< actualMoveCount)
        if (currentPly < moveHistory.size) {
            selectedSquare = null
            legalMovesForSelected = emptyList()
            statusMessage = "Viewing move $currentPly of ${moveHistory.size}. Return to present (>|) to play."
            return
        }

        if (isEngineThinking || isGameOver) return

        val sel = selectedSquare
        val currentBoard = getBoardAtPly(currentPly)

        // Prevent moving opponent's pieces when playing against an engine/bot
        if (opponentType != OpponentType.PASS_AND_PLAY && currentBoard.sideToMove != playerColor) {
            selectedSquare = null
            legalMovesForSelected = emptyList()
            return
        }

        if (sel == null) {
            val piece = currentBoard.pieceAt(square)
            if (piece != null && piece.color == currentBoard.sideToMove) {
                selectedSquare = square
                legalMovesForSelected = ChessVariantRules.generateLegalMoves(currentBoard, selectedVariant, scpState).filter { it.from == square }
            }
        } else {
            if (sel == square) {
                selectedSquare = null
                legalMovesForSelected = emptyList()
                return
            }

            val friendlyPiece = currentBoard.pieceAt(square)?.takeIf { it.color == currentBoard.sideToMove }
            if (friendlyPiece != null) {
                selectedSquare = square
                legalMovesForSelected = ChessVariantRules.generateLegalMoves(currentBoard, selectedVariant, scpState).filter { it.from == square }
                return
            }

            val matchingMoves = legalMovesForSelected.filter { it.to == square }
            if (matchingMoves.isNotEmpty()) {
                val movingPiece = currentBoard.pieceAt(sel)
                val isPawnPromotion = movingPiece?.type == PieceType.PAWN && (square.rank == 7 || square.rank == 0)

                if (isPawnPromotion) {
                    pendingPromotion = sel to square
                } else {
                    val move = matchingMoves.first()
                    executeMove(move)
                }
            } else {
                selectedSquare = null
                legalMovesForSelected = emptyList()
            }
        }
    }

    fun choosePromotion(promotionType: PieceType) {
        val pair = pendingPromotion ?: return
        val currentBoard = when {
            activeTab == 3 && activePuzzleState != null -> activePuzzleState!!.boardState
            activeTab == 4 && activeOpeningState != null -> activeOpeningState!!.boardState
            else -> getBoardAtPly(currentPly)
        }
        val legals = if (activeTab == 3 && activePuzzleState != null || activeTab == 4 && activeOpeningState != null) {
            ChessRulesEngine.generateLegalMoves(currentBoard)
        } else {
            ChessVariantRules.generateLegalMoves(currentBoard, selectedVariant, scpState)
        }
        val move = legals.firstOrNull { it.from == pair.first && it.to == pair.second && it.promotion == promotionType }
            ?: Move(pair.first, pair.second, promotion = promotionType)

        pendingPromotion = null

        if (activeTab == 3 && activePuzzleState != null) {
            playTacticsMove(move)
        } else if (activeTab == 4 && activeOpeningState != null) {
            playOpeningMove(move)
        } else {
            executeMove(move)
        }
    }

    fun cancelPromotion() {
        pendingPromotion = null
        selectedSquare = null
        legalMovesForSelected = emptyList()
    }

    private fun executeMove(move: Move) {
        // Always apply move to the latest position in moveHistory so stepping back mid-engine-turn never corrupts history
        val currentBoard = if (moveHistory.isEmpty()) boardState else ChessRulesEngine.parseFen(moveHistory.last().fenAfter)
        val currentScp = if (selectedVariant.isScp) scpHistory.lastOrNull() ?: scpState else null
        val san = ChessVariantRules.moveToSan(currentBoard, move, selectedVariant, currentScp)
        val fenBefore = ChessRulesEngine.toFen(currentBoard)
        val outcome = ChessVariantRules.applyMove(currentBoard, move, selectedVariant)
        var nextBoard = outcome.nextBoard

        var nextScp: ScpBoardState? = currentScp
        if (selectedVariant.isScp && currentScp != null) {
            val resolution = ScpChessEngine.resolveAfterMove(currentBoard, nextBoard, move, currentScp)
            nextBoard = resolution.board
            nextScp = resolution.scpState
            scpHistory = scpHistory + nextScp
        }

        val fenAfter = ChessRulesEngine.toFen(nextBoard)
        val record = MoveRecord(move, san, fenBefore, fenAfter)
        val isReviewing = currentPly < moveHistory.size
        val newHistory = moveHistory + record
        moveHistory = newHistory

        if (!isReviewing) {
            currentPly = newHistory.size
            boardState = nextBoard
            if (selectedVariant.isScp) {
                scpState = nextScp
            }
            lastExplodedSquares = outcome.explodedSquares
            lastExplosionCenter = outcome.explosionCenter
            selectedSquare = null
            legalMovesForSelected = emptyList()
            currentHintUci = null
            precalculatedHintUci = null

            isGameOver = false
            currentAnalysis = null

            updateStatus(nextBoard)
            checkEndGameAndAutoSave(nextBoard)
        } else {
            statusMessage = "Engine played $san — return to present to view."
        }

        if (!isGameOver) {
            triggerEngineMoveIfNeeded()
            precalculateHintIfNeeded()
        }
    }

    private fun triggerEngineMoveIfNeeded() {
        if (isGameOver) return
        val currentBoard = if (moveHistory.isEmpty()) boardState else ChessRulesEngine.parseFen(moveHistory.last().fenAfter)
        if (opponentType == OpponentType.PASS_AND_PLAY || currentBoard.sideToMove == playerColor) return

        isEngineThinking = true
        val context = getApplication<Application>()
        val variant = selectedVariant
        val currentScp = if (variant.isScp) scpHistory.lastOrNull() ?: scpState else null

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val movesUci = moveHistory.map { it.move.uci }
                val startFen = if (moveHistory.isNotEmpty()) moveHistory.first().fenBefore else ChessRulesEngine.toFen(currentBoard)

                if (variant != ChessVariant.STANDARD) {
                    val chosenMove = ChessVariantAi.chooseBestMove(
                        context = context,
                        board = currentBoard,
                        variant = variant,
                        scpState = currentScp,
                        opponentType = opponentType,
                        maiaPresetId = selectedMaiaPresetId,
                        stockfishElo = stockfishElo,
                        movesUci = movesUci,
                        startFen = startFen
                    )
                    withContext(Dispatchers.Main) {
                        if (chosenMove != null) {
                            executeMove(chosenMove)
                        } else {
                            statusMessage = "Engine couldn't find a legal move."
                        }
                        isEngineThinking = false
                    }
                    return@launch
                }

                val currentFen = ChessRulesEngine.toFen(currentBoard)
                var bestUciMove: String? = null

                if (opponentType == OpponentType.MAIA) {
                    val preset = MaiaPresets.get(selectedMaiaPresetId)
                    val lc0Bin = EngineBinaryResolver.getLc0Binary(context)
                    val extFiles = context.getExternalFilesDir(null)
                    val weightFile = extFiles?.let { File(it, "models/chess/${preset.weightFile}") }

                    if (lc0Bin != null && weightFile != null && weightFile.exists()) {
                        val engine = UciEngine()
                        if (engine.start(lc0Bin)) {
                            engine.setOption("WeightsFile", weightFile.absolutePath)
                            engine.setOption("Threads", "2")
                            engine.setOption("Temperature", "${preset.temperature}")
                            engine.setOption("TempDecayMoves", "${preset.tempDecayMoves}")
                            if (preset.noise) {
                                engine.setOption("Noise", "true")
                            }

                            val result = engine.evaluateOrMove(currentFen, movesUci, nodes = 1, initialFen = startFen)
                            bestUciMove = result?.bestMove
                            engine.shutdown()
                        }
                    }
                } else if (opponentType == OpponentType.STOCKFISH) {
                    val sfBin = EngineBinaryResolver.getStockfishBinary(context)
                    if (sfBin != null) {
                        val engine = UciEngine()
                        if (engine.start(sfBin)) {
                            if (stockfishElo <= 1000) {
                                engine.setOption("Threads", "2")
                                engine.setOption("Skill Level", "0")
                                val pvList = engine.evaluateOrMoveMultiPv(currentFen, movesUci, multiPvCount = 6, depth = 2, initialFen = startFen)
                                bestUciMove = selectSub1100StockfishMove(pvList, stockfishElo)
                            } else {
                                val skillLevel = ((stockfishElo - 1000) / 100).coerceIn(1, 20)
                                engine.setOption("Threads", "2")
                                engine.setOption("Hash", "32")
                                engine.setOption("Skill Level", "$skillLevel")
                                val result = engine.evaluateOrMove(currentFen, movesUci, movetimeMs = 500, initialFen = startFen)
                                bestUciMove = result?.bestMove
                            }
                            engine.shutdown()
                        }
                    }
                }

                withContext(Dispatchers.Main) {
                    val move = bestUciMove?.let { ChessRulesEngine.uciToMove(currentBoard, it) }
                        ?: run {
                            statusMessage = "Engine unavailable; playing random legal move."
                            ChessRulesEngine.generateLegalMoves(currentBoard).randomOrNull()
                        }

                    if (move != null) {
                        executeMove(move)
                    } else {
                        statusMessage = "Engine couldn't find a move."
                    }
                    isEngineThinking = false
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    statusMessage = "Engine error: ${t.message}"
                    isEngineThinking = false
                }
            }
        }
    }

    private fun selectSub1100StockfishMove(pvList: List<MultiPvInfo>, targetElo: Int): String {
        if (pvList.isEmpty()) return ""
        if (pvList.size == 1) return pvList[0].moveUci

        val safeList = pvList.filter { !(it.isMate && it.scoreCp < 0) }.ifEmpty { pvList }
        val bestCp = safeList[0].scoreCp

        val weights = safeList.map { item ->
            val cpLoss = (bestCp - item.scoreCp).coerceAtLeast(0)
            when (targetElo) {
                in 0..500 -> {
                    when {
                        cpLoss in 40..180 -> 10.0
                        cpLoss < 40 -> 3.0
                        else -> 2.0
                    }
                }
                in 501..700 -> {
                    when {
                        cpLoss in 30..120 -> 8.0
                        cpLoss < 30 -> 4.0
                        else -> 1.5
                    }
                }
                in 701..900 -> {
                    when {
                        cpLoss in 15..80 -> 8.0
                        cpLoss < 15 -> 6.0
                        else -> 1.0
                    }
                }
                else -> {
                    when {
                        cpLoss < 25 -> 10.0
                        cpLoss < 60 -> 5.0
                        else -> 1.0
                    }
                }
            }
        }

        val totalWeight = weights.sum()
        var roll = kotlin.random.Random.nextDouble() * totalWeight
        for (i in safeList.indices) {
            roll -= weights[i]
            if (roll <= 0) return safeList[i].moveUci
        }
        return safeList[0].moveUci
    }

    private fun checkEndGameAndAutoSave(board: BoardState) {
        val result = ChessVariantRules.evaluateGameResult(board, selectedVariant, scpState)

        if (result.isGameOver) {
            isGameOver = true
            statusMessage = result.reason
            val whiteName = if (playerColor == ChessColor.WHITE) "Player" else getOpponentName()
            val blackName = if (playerColor == ChessColor.BLACK) "Player" else getOpponentName()
            val variantPrefix = if (selectedVariant == ChessVariant.STANDARD) "" else "[${selectedVariant.shortName}] "

            saveGameToDb(
                title = "$variantPrefix$whiteName vs $blackName",
                whitePlayer = whiteName,
                blackPlayer = blackName,
                result = result.pgnResult
            )
        }
    }

    fun resignGame() {
        if (isGameOver) return
        isGameOver = true
        val whiteName = if (playerColor == ChessColor.WHITE) "Player" else getOpponentName()
        val blackName = if (playerColor == ChessColor.BLACK) "Player" else getOpponentName()
        val resultStr = if (playerColor == ChessColor.WHITE) "0-1 (White Resigned)" else "1-0 (Black Resigned)"

        statusMessage = "Game Over. $resultStr"
        saveGameToDb(
            title = "$whiteName vs $blackName",
            whitePlayer = whiteName,
            blackPlayer = blackName,
            result = if (playerColor == ChessColor.WHITE) "0-1" else "1-0"
        )
    }

    fun getOpponentName(): String = when (opponentType) {
        OpponentType.PASS_AND_PLAY -> "Pass & Play"
        OpponentType.MAIA -> MaiaPresets.get(selectedMaiaPresetId).displayName
        OpponentType.STOCKFISH -> {
            val engineLabel = if (selectedVariant == ChessVariant.ANTICHESS || selectedVariant == ChessVariant.ATOMIC) {
                "Fairy-Stockfish"
            } else {
                "Stockfish"
            }
            if (stockfishElo <= 1000) "$engineLabel $stockfishElo Elo" else "$engineLabel Lvl ${(stockfishElo - 1000) / 100 + 1}"
        }
    }

    private fun saveGameToDb(title: String, whitePlayer: String, blackPlayer: String, result: String) {
        val pgn = ChessRulesEngine.exportPgn(
            headers = mapOf(
                "Event" to "Campfire Offline Chess",
                "White" to whitePlayer,
                "Black" to blackPlayer,
                "PlayerColor" to playerColor.name,
                "Result" to result
            ),
            moveRecords = moveHistory
        )

        val id = UUID.randomUUID().toString()
        val latestBoard = if (moveHistory.isEmpty()) boardState else ChessRulesEngine.parseFen(moveHistory.last().fenAfter)
        val entity = ChessGameEntity(
            id = id,
            title = title,
            whitePlayer = whitePlayer,
            blackPlayer = blackPlayer,
            pgn = pgn,
            finalFen = ChessRulesEngine.toFen(latestBoard),
            result = result,
            source = "PLAYED",
            createdAt = System.currentTimeMillis()
        )
        lastSavedGameId = id
        loadedGameEntity = entity
        reviewPlayerColor = playerColor

        viewModelScope.launch(Dispatchers.IO) {
            chessDao.saveGame(entity)
            ChessProfileSync.syncToKb(database, userPuzzleRating)
        }
    }

    fun analyzeCurrentGame(context: Context) {
        val game = loadedGameEntity ?: return
        if (isAnalyzingGame) return

        isAnalyzingGame = true
        analysisProgress = 0 to moveHistory.size

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val analysis = ChessGameAnalyzer.analyzeGame(
                    context = context,
                    game = game,
                    chessDao = chessDao,
                    fallbackPlayerColor = reviewPlayerColor,
                    onProgress = { current, total ->
                        analysisProgress = current to total
                    }
                )
                withContext(Dispatchers.Main) {
                    currentAnalysis = analysis
                    if (analysis != null) {
                        reviewPlayerColor = analysis.resolvedPlayerColor
                        isFlipped = (reviewPlayerColor == ChessColor.BLACK)
                        viewModelScope.launch(Dispatchers.IO) {
                            ChessProfileSync.syncToKb(database, userPuzzleRating)
                        }
                    }
                    isAnalyzingGame = false
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    statusMessage = "Analysis failed: ${t.message}"
                    isAnalyzingGame = false
                }
            }
        }
    }

    fun explainCurrentMoveWithGemma(chatVm: ChatViewModel) {
        if (currentPly <= 0 || !isCurrentPlyPlayerMove()) return
        val analysis = currentAnalysis ?: return
        val plyIndex = currentPly - 1
        val plyAnalysis = analysis.plyAnalysisList.getOrNull(plyIndex) ?: return

        val targetPly = currentPly
        coachJob?.cancel()
        isCoachThinking = true
        coachExplanationText = ""

        coachJob = viewModelScope.launch(Dispatchers.IO) {
            var rawResponse = ""
            try {
                val profile = ChessProfileAnalyzer.buildProfile(chessDao, userPuzzleRating)
                val prompt = ChessCoachPromptBuilder.buildCoachPrompt(plyAnalysis, profile)
                chatVm.askChessCoach(
                    systemPrompt = ChessCoachPromptBuilder.SYSTEM_PROMPT,
                    userPrompt = prompt,
                    onChunk = { chunk ->
                        rawResponse += chunk
                        if (currentPly == targetPly) {
                            coachExplanationText = rawResponse
                        }
                    }
                )
                val verifiedResponse = ChessCoachPromptBuilder.verifyAndCleanResponse(rawResponse, plyAnalysis)
                withContext(Dispatchers.Main) {
                    if (currentPly == targetPly) {
                        coachExplanationText = verifiedResponse
                    }
                }
            } catch (t: Throwable) {
                if (t !is kotlinx.coroutines.CancellationException) {
                    withContext(Dispatchers.Main) {
                        if (currentPly == targetPly) {
                            coachExplanationText = ChessCoachPromptBuilder.getFallbackTemplate(plyAnalysis)
                        }
                    }
                }
            } finally {
                withContext(Dispatchers.Main) {
                    if (currentPly == targetPly) {
                        isCoachThinking = false
                    }
                }
            }
        }
    }

    fun askCoachCustomQuestion(chatVm: ChatViewModel, question: String) {
        if (question.isBlank() || isCoachThinking) return
        val analysis = currentAnalysis
        val plyIndex = (currentPly - 1).coerceAtLeast(0)
        val boardBefore = getBoardAtPly(plyIndex)
        val plyAnalysis = if (currentPly > 0) analysis?.plyAnalysisList?.getOrNull(plyIndex) else null

        val targetPly = currentPly
        coachJob?.cancel()
        isCoachThinking = true
        coachExplanationText = ""

        val prompt = if (plyAnalysis != null) {
            ChessCoachPromptBuilder.buildCustomQuestionPrompt(plyAnalysis, boardBefore, question)
        } else {
            "Position FEN: ${ChessRulesEngine.toFen(boardState)}\nUser Question: $question"
        }

        coachJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                chatVm.askChessCoach(
                    systemPrompt = ChessCoachPromptBuilder.SYSTEM_PROMPT,
                    userPrompt = prompt,
                    onChunk = { chunk ->
                        if (currentPly == targetPly) {
                            coachExplanationText += chunk
                        }
                    }
                )
            } catch (t: Throwable) {
                if (t !is kotlinx.coroutines.CancellationException) {
                    withContext(Dispatchers.Main) {
                        if (currentPly == targetPly) {
                            coachExplanationText = "Coach error: ${t.message}"
                        }
                    }
                }
            } finally {
                withContext(Dispatchers.Main) {
                    if (currentPly == targetPly) {
                        isCoachThinking = false
                    }
                }
            }
        }
    }

    var isAnimatingKeyMoment by mutableStateOf(false)
        private set

    fun jumpToNextKeyMoment() {
        val analysis = currentAnalysis ?: return
        val topPlies = analysis.topSwingPlies
        val startPly = currentPly

        val targetPly = analysis.plyAnalysisList
            .map { it.ply }
            .filter { topPlies.contains(it) }
            .firstOrNull { it > startPly }
            ?: topPlies.minOrNull()

        if (targetPly != null) {
            animateToPly(targetPly)
        }
    }

    fun animateToPly(targetPly: Int) {
        if (isAnimatingKeyMoment) return
        val clampedTarget = targetPly.coerceIn(0, moveHistory.size)
        if (clampedTarget == currentPly) return

        isAnimatingKeyMoment = true
        viewModelScope.launch {
            try {
                if (currentPly > clampedTarget) {
                    while (currentPly > clampedTarget && isAnimatingKeyMoment) {
                        jumpToPly(currentPly - 1)
                        kotlinx.coroutines.delay(120L)
                    }
                } else {
                    while (currentPly < clampedTarget && isAnimatingKeyMoment) {
                        jumpToPly(currentPly + 1)
                        kotlinx.coroutines.delay(120L)
                    }
                }
            } finally {
                isAnimatingKeyMoment = false
            }
        }
    }

    fun stopKeyMomentAnimation() {
        isAnimatingKeyMoment = false
    }

    // Tactics Trainer Methods
    fun closeActivePuzzle() {
        activePuzzleState = null
        clearCoachMessage()
    }

    fun retryActivePuzzle() {
        val current = activePuzzleState?.puzzle ?: return
        clearCoachMessage()
        startTacticsPuzzle(current)
    }

    fun playNextPuzzle(currentList: List<ChessPuzzleEntity> = emptyList()) {
        clearCoachMessage()
        val currentId = activePuzzleState?.puzzle?.id
        val targetRating = userPuzzleRating

        if (currentId != null && currentList.isNotEmpty()) {
            val currentIndex = currentList.indexOfFirst { it.id == currentId }
            if (currentIndex != -1 && currentIndex + 1 < currentList.size) {
                val nextPuzzle = currentList[currentIndex + 1]
                startTacticsPuzzle(nextPuzzle)
                return
            }
        }

        val themeQuery = when (puzzleThemeFilter) {
            "ALL" -> "ALL"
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
            else -> puzzleThemeFilter.lowercase()
        }

        viewModelScope.launch(Dispatchers.IO) {
            val dbNext = chessDao.getNextTrainingPuzzle(targetRating, themeQuery)
                ?.takeIf { it.id != currentId }
            val fallback = if (dbNext == null) {
                val allPuzzles = savedPuzzles.value
                val matching = allPuzzles.filter { p ->
                    p.id != currentId && !p.solved &&
                    (themeQuery == "ALL" || p.themes.contains(themeQuery, ignoreCase = true)) &&
                    Math.abs(p.rating - targetRating) <= 300
                }
                matching.minByOrNull { Math.abs(it.rating - targetRating) }
                    ?: allPuzzles.filter { p ->
                        p.id != currentId && !p.solved &&
                        (themeQuery == "ALL" || p.themes.contains(themeQuery, ignoreCase = true))
                    }.minByOrNull { Math.abs(it.rating - targetRating) }
                    ?: allPuzzles.firstOrNull { it.id != currentId }
            } else dbNext

            withContext(Dispatchers.Main) {
                if (fallback != null) {
                    startTacticsPuzzle(fallback)
                } else {
                    activePuzzleState = null
                }
            }
        }
    }

    fun startTacticsPuzzle(puzzle: ChessPuzzleEntity) {
        activeTab = 3
        clearCoachMessage()
        val state = ChessTacticsTrainer.startPuzzle(puzzle)
        activePuzzleState = state
        boardState = state.boardState
        selectedSquare = null
        legalMovesForSelected = emptyList()
        isFlipped = (state.userColor == ChessColor.BLACK)

        val setupMove = state.setupMove
        val history = mutableListOf<MoveRecord>()
        if (setupMove != null) {
            val baseBoard = state.initialBoardState ?: ChessRulesEngine.parseFen(puzzle.fen)
            val san = ChessRulesEngine.moveToSan(baseBoard, setupMove)
            val fenBefore = ChessRulesEngine.toFen(baseBoard)
            val fenAfter = ChessRulesEngine.toFen(state.boardState)
            history.add(MoveRecord(setupMove, san, fenBefore, fenAfter))
        }
        moveHistory = history
        currentPly = history.size
    }

    private fun handleTacticsSquareClick(square: Square) {
        val state = activePuzzleState ?: return
        if (!state.isUserTurn || state.isSolved) return
        val sel = selectedSquare
        val currentBoard = state.boardState

        if (sel == null) {
            val piece = currentBoard.pieceAt(square)
            if (piece != null && piece.color == state.userColor) {
                selectedSquare = square
                legalMovesForSelected = ChessRulesEngine.generateLegalMoves(currentBoard).filter { it.from == square }
            }
        } else {
            if (sel == square) {
                selectedSquare = null
                legalMovesForSelected = emptyList()
                return
            }

            val friendlyPiece = currentBoard.pieceAt(square)?.takeIf { it.color == state.userColor }
            if (friendlyPiece != null) {
                selectedSquare = square
                legalMovesForSelected = ChessRulesEngine.generateLegalMoves(currentBoard).filter { it.from == square }
                return
            }

            val matchingMoves = legalMovesForSelected.filter { it.to == square }
            if (matchingMoves.isNotEmpty()) {
                val movingPiece = currentBoard.pieceAt(sel)
                val isPawnPromotion = movingPiece?.type == PieceType.PAWN && (square.rank == 7 || square.rank == 0)

                if (isPawnPromotion) {
                    pendingPromotion = sel to square
                } else {
                    val move = matchingMoves.first()
                    playTacticsMove(move)
                }
            } else {
                selectedSquare = null
                legalMovesForSelected = emptyList()
            }
        }
    }

    private fun playTacticsMove(move: Move) {
        val state = activePuzzleState ?: return
        val wasAlreadyFailed = state.isFailed
        val newState = ChessTacticsTrainer.handleUserMove(state, move)
        activePuzzleState = newState
        boardState = newState.boardState
        selectedSquare = null
        legalMovesForSelected = emptyList()

        val setupMove = newState.setupMove
        val fullSequence = if (setupMove != null) listOf(setupMove.uci) + newState.solutionMovesUci else newState.solutionMovesUci
        val baseBoard = newState.initialBoardState ?: ChessRulesEngine.parseFen(newState.puzzle.fen)
        val history = mutableListOf<MoveRecord>()
        var currBoard = baseBoard
        val playedCount = if (setupMove != null) 1 + newState.currentSolutionIndex else newState.currentSolutionIndex
        val clampedCount = playedCount.coerceIn(0, fullSequence.size)
        for (i in 0 until clampedCount) {
            val uci = fullSequence[i]
            val m = ChessRulesEngine.uciToMove(currBoard, uci)
            if (m != null) {
                val san = ChessRulesEngine.moveToSan(currBoard, m)
                val fenBefore = ChessRulesEngine.toFen(currBoard)
                val nextBoard = ChessRulesEngine.applyMove(currBoard, m)
                val fenAfter = ChessRulesEngine.toFen(nextBoard)
                history.add(MoveRecord(m, san, fenBefore, fenAfter))
                currBoard = nextBoard
            }
        }
        moveHistory = history
        currentPly = history.size

        val shouldRecordSolved = newState.isSolved && !state.isSolved
        val shouldRecordFailed = newState.isFailed && !wasAlreadyFailed

        if (shouldRecordSolved || shouldRecordFailed) {
            val passed = newState.isSolved
            val ratingChange = if (passed) +15 else -12
            userPuzzleRating = (userPuzzleRating + ratingChange).coerceAtLeast(600)

            viewModelScope.launch(Dispatchers.IO) {
                chessDao.savePuzzle(newState.puzzle.copy(solved = passed))
                chessDao.insertAttempt(
                    PuzzleAttemptEntity(
                        id = UUID.randomUUID().toString(),
                        puzzleId = newState.puzzle.id,
                        themes = newState.puzzle.themes,
                        passed = passed,
                        ratingChange = ratingChange,
                        timestamp = System.currentTimeMillis()
                    )
                )
                ChessProfileSync.syncToKb(database, userPuzzleRating)
            }
        }
    }

    fun showPuzzleHint() {
        val state = activePuzzleState ?: return
        val expectedUci = state.solutionMovesUci.getOrNull(state.currentSolutionIndex) ?: return
        val fromSquare = Square.parse(expectedUci.substring(0, 2))
        activePuzzleState = state.copy(hintSquare = fromSquare, feedbackMessage = "Hint: Move piece at ${fromSquare?.name}")
    }

    fun showPuzzleSolution() {
        val state = activePuzzleState ?: return
        val fullSolution = state.solutionMovesUci.joinToString(" ")
        var currentBoard = state.boardState
        var lastSolutionMove: Move? = state.lastMove
        for (uci in state.solutionMovesUci.drop(state.currentSolutionIndex)) {
            val m = ChessRulesEngine.uciToMove(currentBoard, uci) ?: break
            currentBoard = ChessRulesEngine.applyMove(currentBoard, m)
            lastSolutionMove = m
        }
        val newState = state.copy(
            boardState = currentBoard,
            isSolved = true,
            isUserTurn = false,
            lastMove = lastSolutionMove,
            feedbackMessage = "Solution: $fullSolution"
        )
        activePuzzleState = newState
        boardState = currentBoard
    }

    fun explainPuzzleWithCoach(chatVm: ChatViewModel) {
        val state = activePuzzleState ?: return
        if (isCoachThinking) return
        isCoachThinking = true
        coachExplanationText = ""

        val prompt = "Puzzle Position (FEN): ${ChessRulesEngine.toFen(state.boardState)}\nSolution Moves (UCI): ${state.solutionMovesUci.joinToString(" ")}\nThemes: ${state.puzzle.themes}\nExplain in 2 to 3 short sentences (max 70 words) why this tactical sequence works."

        coachJob = viewModelScope.launch(Dispatchers.IO) {
            var rawResponse = ""
            try {
                chatVm.askChessCoach(
                    systemPrompt = ChessCoachPromptBuilder.PUZZLE_COACH_SYSTEM_PROMPT,
                    userPrompt = prompt,
                    onChunk = { chunk ->
                        rawResponse += chunk
                        coachExplanationText = rawResponse
                    }
                )
                val concise = ChessCoachPromptBuilder.truncateToConciseSentences(rawResponse, maxSentences = 3, maxWords = 75)
                withContext(Dispatchers.Main) {
                    if (concise.isNotBlank()) coachExplanationText = concise
                }
            } catch (t: Throwable) {
                if (t !is kotlinx.coroutines.CancellationException) {
                    withContext(Dispatchers.Main) { coachExplanationText = "Coach error: ${t.message}" }
                }
            } finally {
                withContext(Dispatchers.Main) { isCoachThinking = false }
            }
        }
    }

    fun importPuzzleUri(context: Context, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val inputStream = context.contentResolver.openInputStream(uri) ?: return@launch
                inputStream.use { stream ->
                    val sequence = ChessTacticsTrainer.parseLichessCsvStream(stream)
                    sequence.chunked(2500).forEach { chunk ->
                        chessDao.insertPuzzles(chunk)
                    }
                }
            } catch (_: Exception) {}
        }
    }

    // Openings Trainer Methods
    fun startOpeningDrill(opening: ChessOpeningEntity, mode: OpeningMode) {
        activeTab = 4
        clearCoachMessage()
        val state = ChessOpeningsTrainer.startOpeningDrill(opening, mode)
        activeOpeningState = state
        boardState = state.boardState
        moveHistory = state.moveHistory
        currentPly = state.moveHistory.size
        selectedSquare = null
        legalMovesForSelected = emptyList()
        isFlipped = (state.userColor == ChessColor.BLACK)
    }

    fun explainOpeningWithCoach(chatVm: ChatViewModel) {
        val opening = activeOpeningState?.opening ?: return
        if (isCoachThinking) return
        isCoachThinking = true
        coachExplanationText = ""

        val systemPrompt = ChessCoachPromptBuilder.OPENING_COACH_SYSTEM_PROMPT
        val userPrompt = "Opening Name: ${opening.name} (ECO: ${opening.eco}, Color: ${opening.userColor})\nMove Sequence: ${opening.pgnMoves}\nProvide a move-by-move Chessable-style strategic breakdown."

        coachJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                chatVm.askChessCoach(
                    systemPrompt = systemPrompt,
                    userPrompt = userPrompt,
                    onChunk = { chunk -> coachExplanationText += chunk }
                )
            } catch (t: Throwable) {
                if (t !is kotlinx.coroutines.CancellationException) {
                    withContext(Dispatchers.Main) { coachExplanationText = "Coach error: ${t.message}" }
                }
            } finally {
                withContext(Dispatchers.Main) { isCoachThinking = false }
            }
        }
    }

    fun importOpeningUri(context: Context, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val fileText = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                    reader.readText()
                } ?: return@launch

                val importedOpenings = if (fileText.contains("[Event ") || fileText.contains("[Opening ")) {
                    ChessOpeningsTrainer.parsePgnBook(fileText)
                } else {
                    ChessOpeningsTrainer.parseLichessTsv(fileText)
                }

                for (o in importedOpenings) {
                    chessDao.saveOpening(o)
                }
            } catch (_: Exception) {}
        }
    }

    private fun handleOpeningsSquareClick(square: Square) {
        val state = activeOpeningState ?: return
        val sel = selectedSquare
        val currentBoard = state.boardState

        if (sel == null) {
            val piece = currentBoard.pieceAt(square)
            if (piece != null && piece.color == state.userColor) {
                selectedSquare = square
                legalMovesForSelected = ChessRulesEngine.generateLegalMoves(currentBoard).filter { it.from == square }
            }
        } else {
            if (sel == square) {
                selectedSquare = null
                legalMovesForSelected = emptyList()
                return
            }

            val friendlyPiece = currentBoard.pieceAt(square)?.takeIf { it.color == state.userColor }
            if (friendlyPiece != null) {
                selectedSquare = square
                legalMovesForSelected = ChessRulesEngine.generateLegalMoves(currentBoard).filter { it.from == square }
                return
            }

            val matchingMoves = legalMovesForSelected.filter { it.to == square }
            if (matchingMoves.isNotEmpty()) {
                val movingPiece = currentBoard.pieceAt(sel)
                val isPawnPromotion = movingPiece?.type == PieceType.PAWN && (square.rank == 7 || square.rank == 0)

                if (isPawnPromotion) {
                    pendingPromotion = sel to square
                } else {
                    val move = matchingMoves.first()
                    playOpeningMove(move)
                }
            } else {
                selectedSquare = null
                legalMovesForSelected = emptyList()
            }
        }
    }

    private fun playOpeningMove(move: Move) {
        val state = activeOpeningState ?: return
        val newState = ChessOpeningsTrainer.handleUserMove(state, move)
        activeOpeningState = newState
        boardState = newState.boardState
        moveHistory = newState.moveHistory
        currentPly = newState.moveHistory.size
        selectedSquare = null
        legalMovesForSelected = emptyList()

        if (newState.isCompleted) {
            viewModelScope.launch(Dispatchers.IO) {
                chessDao.saveOpening(newState.opening.copy(timesPracticed = newState.opening.timesPracticed + 1))
                ChessProfileSync.syncToKb(database, userPuzzleRating)
            }
        }
    }

    fun continueOpeningVsMaia() {
        val state = activeOpeningState ?: return
        startNewGame(
            choice = if (state.userColor == ChessColor.WHITE) PlayerColorChoice.WHITE else PlayerColorChoice.BLACK,
            opponent = OpponentType.MAIA,
            maiaPresetId = "maia_1100"
        )

        boardState = state.boardState
        moveHistory = state.moveHistory
        currentPly = state.moveHistory.size
        activeTab = 1 // Switch to Play board
        triggerEngineMoveIfNeeded()
    }

    fun saveCustomOpening(name: String, userColor: String, pgnMoves: String) {
        viewModelScope.launch {
            val parsed = ChessRulesEngine.parsePgn(pgnMoves)
            val opening = ChessOpeningEntity(
                id = UUID.randomUUID().toString(),
                eco = "Custom",
                name = name,
                pgnMoves = pgnMoves,
                fen = ChessRulesEngine.toFen(parsed.finalState),
                userColor = userColor
            )
            chessDao.saveOpening(opening)
        }
    }

    private fun getBoardAtPly(ply: Int): BoardState {
        if (moveHistory.isEmpty()) return boardState
        if (ply <= 0) return ChessRulesEngine.parseFen(moveHistory.first().fenBefore)
        val idx = (ply - 1).coerceIn(0, moveHistory.size - 1)
        return ChessRulesEngine.parseFen(moveHistory[idx].fenAfter)
    }

    fun stepBack() {
        if (currentPly > 0) {
            jumpToPly(currentPly - 1)
        }
    }

    fun stepForward() {
        if (currentPly < moveHistory.size) {
            jumpToPly(currentPly + 1)
        }
    }

    fun jumpToStart() {
        jumpToPly(0)
    }

    fun jumpToEnd() {
        jumpToPly(moveHistory.size)
    }

    var continuationPreviewStep by mutableStateOf<Int?>(null)
        private set
    var continuationPreviewBoard by mutableStateOf<BoardState?>(null)
        private set
    var previewIsRefutation by mutableStateOf(false)
        private set

    fun previewNextContinuationStep(startBoard: BoardState, uciMoves: List<String>) {
        if (uciMoves.isEmpty()) return
        val nextStep = if (continuationPreviewStep == null) 0 else (continuationPreviewStep!! + 1).coerceAtMost(uciMoves.size - 1)
        previewContinuationStep(startBoard, uciMoves, nextStep)
    }

    fun previewPrevContinuationStep(startBoard: BoardState, uciMoves: List<String>) {
        if (uciMoves.isEmpty() || continuationPreviewStep == null) return
        val prevStep = continuationPreviewStep!! - 1
        if (prevStep < 0) {
            clearContinuationPreview()
        } else {
            previewContinuationStep(startBoard, uciMoves, prevStep)
        }
    }

    fun previewRefutationStep(startBoard: BoardState, uciMoves: List<String>, stepIndex: Int) {
        previewIsRefutation = true
        previewContinuationStepInternal(startBoard, uciMoves, stepIndex)
    }

    fun previewContinuationStep(startBoard: BoardState, uciMoves: List<String>, stepIndex: Int) {
        previewIsRefutation = false
        previewContinuationStepInternal(startBoard, uciMoves, stepIndex)
    }

    private fun previewContinuationStepInternal(startBoard: BoardState, uciMoves: List<String>, stepIndex: Int) {
        if (stepIndex < 0 || stepIndex >= uciMoves.size) {
            clearContinuationPreview()
            return
        }

        var curr = startBoard
        for (i in 0..stepIndex) {
            val uci = uciMoves[i]
            val m = ChessRulesEngine.uciToMove(curr, uci) ?: break
            curr = ChessRulesEngine.applyMove(curr, m)
        }

        continuationPreviewStep = stepIndex
        continuationPreviewBoard = curr

        val analysis = currentAnalysis
        val plyIdx = (currentPly - 1).coerceAtLeast(0)
        val item = analysis?.plyAnalysisList?.getOrNull(plyIdx)
        val previewEval = item?.pvEvals?.getOrNull(stepIndex)
        if (previewEval != null) {
            evalScoreCp = previewEval
        }
    }

    fun clearContinuationPreview() {
        continuationPreviewStep = null
        continuationPreviewBoard = null
        previewIsRefutation = false
        val analysis = currentAnalysis
        if (analysis != null) {
            if (currentPly == 0) {
                val firstItem = analysis.plyAnalysisList.firstOrNull()
                evalScoreCp = firstItem?.evalBeforeCp ?: 0
                evalScore5MovesCp = firstItem?.projectedEval5MovesCp ?: firstItem?.evalBeforeCp ?: 0
            } else {
                val plyIdx = (currentPly - 1).coerceAtLeast(0)
                val item = analysis.plyAnalysisList.getOrNull(plyIdx)
                if (item != null) {
                    evalScoreCp = item.evalAfterCp
                    evalScore5MovesCp = item.projectedEval5MovesCp
                }
            }
        }
    }

    fun jumpToPly(ply: Int) {
        currentHintUci = null
        val clamped = ply.coerceIn(0, moveHistory.size)
        if (clamped != currentPly || coachExplanationText.isNotEmpty() || isCoachThinking) {
            clearCoachMessage()
        }
        currentPly = clamped

        val activePuzzle = activePuzzleState
        if (activePuzzle != null) {
            val updatedTrainer = ChessTacticsTrainer.syncToPly(activePuzzle, clamped)
            activePuzzleState = updatedTrainer
            boardState = updatedTrainer.boardState
        } else {
            val activeOpening = activeOpeningState
            if (activeOpening != null) {
                val updatedTrainer = ChessOpeningsTrainer.syncToPly(activeOpening, clamped)
                activeOpeningState = updatedTrainer
                boardState = updatedTrainer.boardState
            } else {
                val board = getBoardAtPly(clamped)
                boardState = board
                if (selectedVariant.isScp && clamped in scpHistory.indices) {
                    scpState = scpHistory[clamped]
                }
            }
        }

        selectedSquare = null
        legalMovesForSelected = emptyList()
        updateStatus(boardState)

        // Sync eval bar scores if analysis is available
        val analysis = currentAnalysis
        if (analysis != null) {
            if (clamped == 0) {
                val firstItem = analysis.plyAnalysisList.firstOrNull()
                evalScoreCp = firstItem?.evalBeforeCp ?: 0
                evalScore5MovesCp = firstItem?.projectedEval5MovesCp ?: firstItem?.evalBeforeCp ?: 0
            } else {
                val item = analysis.plyAnalysisList.getOrNull(clamped - 1)
                if (item != null) {
                    evalScoreCp = item.evalAfterCp
                    evalScore5MovesCp = item.projectedEval5MovesCp
                }
            }
        }
        clearContinuationPreview()
    }

    private fun updateStatus(board: BoardState) {
        val result = ChessVariantRules.evaluateGameResult(board, selectedVariant, scpState)
        if (result.isGameOver) {
            statusMessage = result.reason
            return
        }
        val sideName = board.sideToMove.name.lowercase().replaceFirstChar { it.uppercase() }
        val inCheck = ChessVariantRules.isInCheck(board, board.sideToMove, selectedVariant)
        val mandatoryCapture = selectedVariant == ChessVariant.ANTICHESS &&
                ChessVariantRules.generateLegalMoves(board, ChessVariant.ANTICHESS).any {
                    board.pieceAt(it.to) != null || it.isEnPassant
                }
        val latestScpEvent = if (selectedVariant.isScp) scpState?.lastEvents?.firstOrNull() else null

        statusMessage = when {
            inCheck -> "$sideName is in Check!"
            mandatoryCapture -> "$sideName to move • Mandatory capture!"
            latestScpEvent != null -> "$sideName to move • $latestScpEvent"
            else -> "$sideName to move"
        }
    }

    fun resetGame() {
        startNewGame(playerColorChoice, opponentType, selectedMaiaPresetId, stockfishElo)
    }

    fun saveCurrentGame(whitePlayer: String = "White", blackPlayer: String = "Black", title: String = "") {
        val latestBoard = if (moveHistory.isEmpty()) boardState else ChessRulesEngine.parseFen(moveHistory.last().fenAfter)
        saveGameToDb(
            title = title.ifBlank { "Game vs Local" },
            whitePlayer = whitePlayer,
            blackPlayer = blackPlayer,
            result = when {
                ChessRulesEngine.isCheckmate(latestBoard) -> if (latestBoard.sideToMove == ChessColor.WHITE) "0-1" else "1-0"
                ChessRulesEngine.isStalemate(latestBoard) -> "1/2-1/2"
                else -> "*"
            }
        )
        statusMessage = "Game saved to library!"
    }

    fun importPgnOrFen(input: String, customTitle: String = "") {
        val trimmed = input.trim()
        if (trimmed.isBlank()) return

        val isFen = trimmed.split(Regex("\\s+")).let { it.size == 6 && it[0].contains('/') }
        viewModelScope.launch {
            try {
                if (isFen) {
                    val board = ChessRulesEngine.parseFen(trimmed)
                    boardState = board
                    moveHistory = emptyList()
                    currentPly = 0
                    currentGameTitle = customTitle.ifBlank { "Imported FEN Position" }
                    loadedGameEntity = null
                    currentAnalysis = null
                    clearCoachMessage()
                    updateStatus(board)
                } else {
                    val parsed = ChessRulesEngine.parsePgn(trimmed)
                    val gameTitle = customTitle.ifBlank {
                        val w = parsed.headers["White"] ?: "White"
                        val b = parsed.headers["Black"] ?: "Black"
                        "$w vs $b"
                    }

                    val entity = ChessGameEntity(
                        id = UUID.randomUUID().toString(),
                        title = gameTitle,
                        whitePlayer = parsed.headers["White"] ?: "White",
                        blackPlayer = parsed.headers["Black"] ?: "Black",
                        pgn = trimmed,
                        finalFen = ChessRulesEngine.toFen(parsed.finalState),
                        result = parsed.headers["Result"] ?: "*",
                        source = "IMPORTED",
                        createdAt = System.currentTimeMillis()
                    )

                    chessDao.saveGame(entity)
                    loadGameEntity(entity)
                    statusMessage = "PGN imported and saved!"
                }
            } catch (t: Throwable) {
                statusMessage = "Import failed: ${t.message}"
            }
        }
    }

    fun loadGameEntity(game: ChessGameEntity) {
        val parsed = ChessRulesEngine.parsePgn(game.pgn)
        val detectedColor = ChessGameAnalyzer.determinePlayerColor(game, parsed.headers, playerColor)
        reviewPlayerColor = detectedColor
        playerColor = detectedColor
        isFlipped = (detectedColor == ChessColor.BLACK)

        loadedGameEntity = game
        moveHistory = parsed.moves
        currentPly = 0
        boardState = if (parsed.moves.isNotEmpty()) ChessRulesEngine.parseFen(parsed.moves.first().fenBefore) else ChessRulesEngine.initialBoard()
        currentGameTitle = game.title
        selectedSquare = null
        legalMovesForSelected = emptyList()
        currentAnalysis = FullGameAnalysis.fromJson(game.analysisJson, detectedColor.name)
        clearCoachMessage()
        clearContinuationPreview()
        currentHintUci = null
        updateStatus(boardState)
    }

    fun deleteGame(id: String) {
        viewModelScope.launch {
            chessDao.deleteGame(id)
        }
    }

    override fun onCleared() {
        super.onCleared()
        evalJob?.cancel()
        hintJob?.cancel()
        coachJob?.cancel()
        val eng = activeEngine
        val hintEng = persistentHintEngine
        activeEngine = null
        persistentHintEngine = null
        try { eng?.forceKill() } catch (_: Exception) {}
        try { hintEng?.forceKill() } catch (_: Exception) {}
    }
}
