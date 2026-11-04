package com.dmgallery.campfire

import android.util.Log
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class MoveClassification(val symbol: String, val displayName: String, val colorHex: Long) {
    BRILLIANT("!!", "Brilliant", 0xFF1B5E20),   // Dark Green / Cyan
    GREAT("!", "Great Move", 0xFF2196F3),        // Blue
    BEST("✓", "Best Move", 0xFF4CAF50),          // Green
    EXCELLENT("⭐", "Excellent", 0xFF8BC34A),    // Light Green
    GOOD("👍", "Good Move", 0xFFCDDC39),         // Lime Green
    BOOK("📖", "Book Move", 0xFF9C27B0),         // Purple
    INACCURACY("?!", "Inaccuracy", 0xFFFBC02D),   // Yellow
    MISTAKE("?", "Mistake", 0xFFFF9800),         // Orange
    MISS("❌", "Miss", 0xFFE91E63),              // Pink/Red Missed Opportunity or Missed Win
    BLUNDER("??", "Blunder", 0xFFF44336)          // Red
}

data class PlyAnalysis(
    val ply: Int,
    val moveSan: String,
    val moveUci: String,
    val fenBefore: String,
    val fenAfter: String,
    val evalBeforeCp: Int, // Always White's perspective centipawns
    val evalAfterCp: Int,  // Always White's perspective centipawns
    val winPercentBefore: Float, // Always White's win %
    val winPercentAfter: Float,  // Always White's win %
    val bestMoveUci: String,
    val bestMoveSan: String,
    val bestPvSan: List<String>,
    val bestPvUci: List<String>,
    val refutationPvSan: List<String> = emptyList(),
    val refutationPvUci: List<String> = emptyList(),
    val tacticalTags: List<String> = emptyList(),
    val classification: MoveClassification,
    val projectedEval5MovesCp: Int = evalAfterCp,
    val pvEvals: List<Int> = emptyList()
)

data class FullGameAnalysis(
    val gameId: String,
    val whiteAccuracy: Float,
    val blackAccuracy: Float,
    val plyAnalysisList: List<PlyAnalysis>,
    val playerColor: String = "WHITE"
) {
    val resolvedPlayerColor: ChessColor
        get() = if (playerColor.equals("BLACK", ignoreCase = true)) ChessColor.BLACK else ChessColor.WHITE

    fun isPlayerPly(ply: Int): Boolean {
        if (ply <= 0) return false
        val isWhiteMove = (ply % 2 != 0)
        return if (resolvedPlayerColor == ChessColor.WHITE) isWhiteMove else !isWhiteMove
    }

    val topSwingPlies: Set<Int> by lazy {
        plyAnalysisList
            .filter { isPlayerPly(it.ply) }
            .map {
                val playerLoss = if (it.ply % 2 != 0) (it.winPercentBefore - it.winPercentAfter) else (it.winPercentAfter - it.winPercentBefore)
                it to playerLoss
            }
            .filter { (it.second > 5.0f) || it.first.classification in listOf(MoveClassification.BLUNDER, MoveClassification.MISTAKE, MoveClassification.MISS) }
            .sortedByDescending { it.second }
            .take(5)
            .map { it.first.ply }
            .toSet()
    }

    fun toJson(): String {
        val arr = JSONArray()
        for (p in plyAnalysisList) {
            val obj = JSONObject().apply {
                put("ply", p.ply)
                put("moveSan", p.moveSan)
                put("moveUci", p.moveUci)
                put("fenBefore", p.fenBefore)
                put("fenAfter", p.fenAfter)
                put("evalBeforeCp", p.evalBeforeCp)
                put("evalAfterCp", p.evalAfterCp)
                put("winPercentBefore", p.winPercentBefore.toDouble())
                put("winPercentAfter", p.winPercentAfter.toDouble())
                put("bestMoveUci", p.bestMoveUci)
                put("bestMoveSan", p.bestMoveSan)
                put("bestPvSan", JSONArray(p.bestPvSan))
                put("bestPvUci", JSONArray(p.bestPvUci))
                put("refutationPvSan", JSONArray(p.refutationPvSan))
                put("refutationPvUci", JSONArray(p.refutationPvUci))
                put("tacticalTags", JSONArray(p.tacticalTags))
                put("classification", p.classification.name)
                put("projectedEval5MovesCp", p.projectedEval5MovesCp)
                put("pvEvals", JSONArray(p.pvEvals))
            }
            arr.put(obj)
        }
        val root = JSONObject().apply {
            put("gameId", gameId)
            put("whiteAccuracy", whiteAccuracy.toDouble())
            put("blackAccuracy", blackAccuracy.toDouble())
            put("playerColor", playerColor)
            put("plies", arr)
        }
        return root.toString()
    }

    companion object {
        fun fromJson(jsonStr: String, defaultPlayerColor: String = "WHITE"): FullGameAnalysis? {
            if (jsonStr.isBlank()) return null
            return try {
                val root = JSONObject(jsonStr)
                val gameId = root.optString("gameId")
                val whiteAcc = root.optDouble("whiteAccuracy", 0.0).toFloat()
                val blackAcc = root.optDouble("blackAccuracy", 0.0).toFloat()
                val playerCol = root.optString("playerColor", defaultPlayerColor).ifBlank { defaultPlayerColor }
                val pliesArr = root.optJSONArray("plies") ?: JSONArray()
                val list = mutableListOf<PlyAnalysis>()
                for (i in 0 until pliesArr.length()) {
                    val o = pliesArr.getJSONObject(i)
                    val pvSanArr = o.optJSONArray("bestPvSan") ?: JSONArray()
                    val pvSanList = (0 until pvSanArr.length()).map { pvSanArr.getString(it) }
                    val pvUciArr = o.optJSONArray("bestPvUci") ?: JSONArray()
                    val pvUciList = (0 until pvUciArr.length()).map { pvUciArr.getString(it) }

                    val refSanArr = o.optJSONArray("refutationPvSan") ?: JSONArray()
                    val refSanList = (0 until refSanArr.length()).map { refSanArr.getString(it) }
                    val refUciArr = o.optJSONArray("refutationPvUci") ?: JSONArray()
                    val refUciList = (0 until refUciArr.length()).map { refUciArr.getString(it) }

                    val tagsArr = o.optJSONArray("tacticalTags") ?: JSONArray()
                    val tagsList = (0 until tagsArr.length()).map { tagsArr.getString(it) }

                    val pvEvalsArr = o.optJSONArray("pvEvals") ?: JSONArray()
                    val pvEvalsList = (0 until pvEvalsArr.length()).map { pvEvalsArr.getInt(it) }
                    val evalAfter = o.getInt("evalAfterCp")
                    val projEval = o.optInt("projectedEval5MovesCp", evalAfter)

                    list.add(
                        PlyAnalysis(
                            ply = o.getInt("ply"),
                            moveSan = o.getString("moveSan"),
                            moveUci = o.getString("moveUci"),
                            fenBefore = o.getString("fenBefore"),
                            fenAfter = o.getString("fenAfter"),
                            evalBeforeCp = o.getInt("evalBeforeCp"),
                            evalAfterCp = evalAfter,
                            winPercentBefore = o.getDouble("winPercentBefore").toFloat(),
                            winPercentAfter = o.getDouble("winPercentAfter").toFloat(),
                            bestMoveUci = o.getString("bestMoveUci"),
                            bestMoveSan = o.getString("bestMoveSan"),
                            bestPvSan = pvSanList,
                            bestPvUci = pvUciList,
                            refutationPvSan = refSanList,
                            refutationPvUci = refUciList,
                            tacticalTags = tagsList,
                            classification = try {
                                val rawName = o.getString("classification")
                                if (rawName == "MISSED_WIN") MoveClassification.MISS else MoveClassification.valueOf(rawName)
                            } catch (_: Exception) { MoveClassification.GOOD },
                            projectedEval5MovesCp = projEval,
                            pvEvals = pvEvalsList
                        )
                    )
                }
                FullGameAnalysis(gameId, whiteAcc, blackAcc, list, playerCol)
            } catch (_: Exception) { null }
        }
    }
}

object ChessGameAnalyzer {

    private fun isHumanIdentifier(name: String): Boolean {
        val clean = name.trim().lowercase()
        return clean == "player" || clean == "you" || clean == "user" || clean == "human" || clean == "me" || clean.startsWith("player ")
    }

    private fun isEngineOrBotIdentifier(name: String): Boolean {
        val clean = name.trim().lowercase()
        return clean.contains("maia") ||
                clean.contains("stockfish") ||
                clean.contains("lc0") ||
                clean.contains("leela") ||
                clean.contains("bot") ||
                clean.contains("engine") ||
                clean.contains("computer") ||
                clean.contains("pass & play") ||
                clean.contains("local")
    }

    fun determinePlayerColor(
        game: ChessGameEntity?,
        pgnHeaders: Map<String, String> = emptyMap(),
        fallback: ChessColor = ChessColor.WHITE
    ): ChessColor {
        val headerColor = pgnHeaders["PlayerColor"]?.trim()
        if (headerColor.equals("BLACK", ignoreCase = true)) return ChessColor.BLACK
        if (headerColor.equals("WHITE", ignoreCase = true)) return ChessColor.WHITE

        val white = (game?.whitePlayer?.takeIf { it.isNotBlank() } ?: pgnHeaders["White"] ?: "").trim()
        val black = (game?.blackPlayer?.takeIf { it.isNotBlank() } ?: pgnHeaders["Black"] ?: "").trim()

        if (isHumanIdentifier(black) && !isHumanIdentifier(white)) return ChessColor.BLACK
        if (isHumanIdentifier(white) && !isHumanIdentifier(black)) return ChessColor.WHITE

        if (isEngineOrBotIdentifier(white) && !isEngineOrBotIdentifier(black)) return ChessColor.BLACK
        if (isEngineOrBotIdentifier(black) && !isEngineOrBotIdentifier(white)) return ChessColor.WHITE

        val title = game?.title?.trim() ?: ""
        if (title.contains(" vs ", ignoreCase = true)) {
            val parts = title.split(Regex("\\s+vs\\s+", RegexOption.IGNORE_CASE), limit = 2)
            if (parts.size == 2) {
                val left = parts[0]
                val right = parts[1]
                if (isHumanIdentifier(right) && !isHumanIdentifier(left)) return ChessColor.BLACK
                if (isHumanIdentifier(left) && !isHumanIdentifier(right)) return ChessColor.WHITE
                if (isEngineOrBotIdentifier(left) && !isEngineOrBotIdentifier(right)) return ChessColor.BLACK
                if (isEngineOrBotIdentifier(right) && !isEngineOrBotIdentifier(left)) return ChessColor.WHITE
            }
        }

        return fallback
    }

    // Converts centipawns (from White's perspective) to White's Win Percentage (0..100)
    fun cpToWinPercent(cp: Int): Float {
        val clampedCp = cp.coerceIn(-10000, 10000)
        val exponent = -0.00368208 * clampedCp
        val sigmoid = 2.0 / (1.0 + Math.exp(exponent)) - 1.0
        return (50.0 + 50.0 * sigmoid).toFloat().coerceIn(0f, 100f)
    }

    // Standard Lichess/Chess.com move accuracy formula from Win% loss
    fun calculateMoveAccuracy(winLoss: Float): Float {
        val loss = winLoss.toDouble().coerceAtLeast(0.0)
        val acc = 103.1668 * Math.exp(-0.04354 * loss) - 3.1669
        return acc.toFloat().coerceIn(0f, 100f)
    }

    suspend fun analyzeGame(
        context: Context,
        game: ChessGameEntity,
        chessDao: ChessDao,
        fallbackPlayerColor: ChessColor = ChessColor.WHITE,
        onProgress: (Int, Int) -> Unit
    ): FullGameAnalysis? = withContext(Dispatchers.IO) {
        val sfBin = EngineBinaryResolver.getStockfishBinary(context) ?: return@withContext null
        val parsed = ChessRulesEngine.parsePgn(game.pgn)
        val moveRecords = parsed.moves
        if (moveRecords.isEmpty()) return@withContext null

        val gamePlayerColor = determinePlayerColor(game, parsed.headers, fallbackPlayerColor)

        val engine = UciEngine()
        if (!engine.start(sfBin)) return@withContext null

        try {
            engine.setOption("Skill Level", "20")
            engine.setOption("MultiPV", "2")
            engine.setOption("Threads", "2")
            engine.setOption("Hash", "32")

            val plyAnalysisList = mutableListOf<PlyAnalysis>()
            val initialFen = parsed.headers["FEN"] ?: ChessRulesEngine.STARTING_FEN

            var currentBoard = if (headersContainFen(parsed.headers)) ChessRulesEngine.parseFen(initialFen) else ChessRulesEngine.initialBoard()
            var currentFen = ChessRulesEngine.toFen(currentBoard)

            val fullMoveHistoryUci = moveRecords.map { it.move.uci }

            for (index in moveRecords.indices) {
                val record = moveRecords[index]
                val ply = index + 1
                val movingColor = currentBoard.sideToMove
                val isWhiteMove = (movingColor == ChessColor.WHITE)

                val historyUpToBefore = fullMoveHistoryUci.take(index)

                // 1. Evaluate position BEFORE move with Stockfish MultiPV = 2
                val evalBeforeResult = engine.evaluateOrMoveMultiPv(
                    fen = currentFen,
                    movesUci = historyUpToBefore,
                    multiPvCount = 2,
                    depth = 10,
                    movetimeMs = 350,
                    initialFen = initialFen
                )

                val topPv1 = evalBeforeResult.firstOrNull()
                val topPv2 = evalBeforeResult.getOrNull(1)

                // Stockfish outputs rawCp from movingColor's perspective
                val rawCpBefore = when {
                    ChessRulesEngine.isCheckmate(currentBoard) -> -10000
                    topPv1?.isMate == true -> if (topPv1.scoreCp >= 0) 10000 else -10000
                    else -> topPv1?.scoreCp ?: 0
                }
                val whiteCpBefore = if (isWhiteMove) rawCpBefore else -rawCpBefore
                val winPercentBefore = cpToWinPercent(whiteCpBefore)

                val bestMoveUci = topPv1?.moveUci ?: record.move.uci
                val bestMoveSan = ChessRulesEngine.uciToMove(currentBoard, bestMoveUci)?.let { ChessRulesEngine.moveToSan(currentBoard, it) } ?: bestMoveUci

                var bestPvUci = topPv1?.pvList.orEmpty().ifEmpty { parsePvTokens(topPv1?.moveUci ?: "") }
                if (bestPvUci.size < 2) {
                    val deeperResult = engine.evaluateOrMoveMultiPv(
                        fen = currentFen,
                        movesUci = historyUpToBefore,
                        multiPvCount = 2,
                        depth = 14,
                        movetimeMs = 800,
                        initialFen = initialFen
                    )
                    val deeperTop = deeperResult.firstOrNull()
                    if (deeperTop != null) {
                        val deeperPv = deeperTop.pvList.ifEmpty { parsePvTokens(deeperTop.moveUci) }
                        if (deeperPv.size > bestPvUci.size) {
                            bestPvUci = deeperPv
                        }
                    }
                }
                Log.d("CampfireChess", "Ply $ply analysis PV length: ${bestPvUci.size}, moves: $bestPvUci")

                val bestPvSan = convertUciPvToSan(currentBoard, bestPvUci)

                // Apply played move
                val nextBoard = ChessRulesEngine.applyMove(currentBoard, record.move)
                val nextFen = ChessRulesEngine.toFen(nextBoard)
                val historyUpToAfter = fullMoveHistoryUci.take(index + 1)

                // 2. Evaluate position AFTER played move with Stockfish MultiPV = 2
                val evalAfterResult = engine.evaluateOrMoveMultiPv(
                    fen = nextFen,
                    movesUci = historyUpToAfter,
                    multiPvCount = 2,
                    depth = 10,
                    movetimeMs = 350,
                    initialFen = initialFen
                )

                val topAfter = evalAfterResult.firstOrNull()
                val rawCpAfter = when {
                    ChessRulesEngine.isCheckmate(nextBoard) -> -10000
                    topAfter?.isMate == true -> if (topAfter.scoreCp >= 0) 10000 else -10000
                    else -> topAfter?.scoreCp ?: 0
                }
                val refutationPvUci = topAfter?.pvList.orEmpty().ifEmpty { parsePvTokens(topAfter?.moveUci ?: "") }
                val refutationPvSan = convertUciPvToSan(nextBoard, refutationPvUci)

                // Stockfish outputs rawCpAfter from nextBoard.sideToMove's perspective (movingColor.opposite)
                val whiteCpAfter = if (nextBoard.sideToMove == ChessColor.WHITE) rawCpAfter else -rawCpAfter
                val winPercentAfter = cpToWinPercent(whiteCpAfter)

                // 3. Compute moving player's win percentage and expected points loss
                val playerWinBefore = if (isWhiteMove) winPercentBefore else (100f - winPercentBefore)
                val playerWinAfter = if (isWhiteMove) winPercentAfter else (100f - winPercentAfter)

                val expBefore = (playerWinBefore / 100.0f).coerceIn(0f, 1f)
                val expAfter = (playerWinAfter / 100.0f).coerceIn(0f, 1f)
                val expLoss = (expBefore - expAfter).coerceAtLeast(0f)

                // 4. Determine Move Classification based on Expected Points Loss & Rule-Based Positional Criteria
                val isPlayedTopMove = (record.move.uci == bestMoveUci)
                val isSacrifice = isPieceSacrifice(currentBoard, record.move)

                val classification = when {
                    // Rule-Based Special Labels
                    ply <= 6 && expLoss <= 0.02f -> MoveClassification.BOOK

                    isSacrifice && (isPlayedTopMove || expLoss <= 0.02f) && expAfter >= 0.40f && expBefore < 0.92f -> MoveClassification.BRILLIANT

                    isPlayedTopMove && (
                        (expBefore < 0.40f && expAfter >= 0.48f) || // Turns losing -> equal
                        (expBefore <= 0.55f && expAfter >= 0.70f) || // Turns equal -> winning
                        (topPv2 != null && isSharpPosition(topPv1!!, topPv2))
                    ) -> MoveClassification.GREAT

                    // Opponent blundered previously but user missed capitalizing
                    index > 0 && isOpponentPreviousBlunder(plyAnalysisList.lastOrNull()) && expLoss >= 0.15f && expAfter <= 0.55f -> MoveClassification.MISS

                    // Threshold-Based Expected Points Boundaries
                    isPlayedTopMove || expLoss == 0.00f -> MoveClassification.BEST
                    expLoss <= 0.02f -> MoveClassification.EXCELLENT
                    expLoss <= 0.05f -> MoveClassification.GOOD
                    expLoss <= 0.10f -> MoveClassification.INACCURACY
                    expLoss <= 0.20f -> MoveClassification.MISTAKE
                    else -> {
                        if (expBefore >= 0.80f && expAfter <= 0.55f) MoveClassification.MISS else MoveClassification.BLUNDER
                    }
                }

                // Detect Tactical Facts for MISTAKE, BLUNDER, or MISS
                val refutationMoves = mutableListOf<Move>()
                var currRefBoard = nextBoard
                for (uci in refutationPvUci.take(10)) {
                    val m = ChessRulesEngine.uciToMove(currRefBoard, uci) ?: break
                    refutationMoves.add(m)
                    currRefBoard = ChessRulesEngine.applyMove(currRefBoard, m)
                }
                val tacticalTags = if (classification == MoveClassification.MISTAKE || classification == MoveClassification.BLUNDER || classification == MoveClassification.MISS) {
                    ChessTacticsTagger.tagTactics(currentBoard, record.move, refutationMoves)
                } else emptyList()

                val (projectedEval5MovesCp, pvEvals) = computePvEvals(currentBoard, bestPvUci, whiteCpBefore)

                val plyAnalysis = PlyAnalysis(
                    ply = ply,
                    moveSan = record.san,
                    moveUci = record.move.uci,
                    fenBefore = currentFen,
                    fenAfter = nextFen,
                    evalBeforeCp = whiteCpBefore,
                    evalAfterCp = whiteCpAfter,
                    winPercentBefore = winPercentBefore,
                    winPercentAfter = winPercentAfter,
                    bestMoveUci = bestMoveUci,
                    bestMoveSan = bestMoveSan,
                    bestPvSan = bestPvSan,
                    bestPvUci = bestPvUci,
                    refutationPvSan = refutationPvSan,
                    refutationPvUci = refutationPvUci,
                    tacticalTags = tacticalTags,
                    classification = classification,
                    projectedEval5MovesCp = projectedEval5MovesCp,
                    pvEvals = pvEvals
                )
                plyAnalysisList.add(plyAnalysis)

                // Automatic Blunder Extraction ONLY for the player's moves
                if (movingColor == gamePlayerColor &&
                    (classification == MoveClassification.BLUNDER || classification == MoveClassification.MISTAKE || classification == MoveClassification.MISS)
                ) {
                    val puzzleId = "blunder_${game.id}_${ply}"
                    val solution = if (bestPvUci.isNotEmpty()) bestPvUci.take(4).joinToString(" ") else bestMoveUci
                    Log.d("CampfireChess", "Extracted blunder puzzle $puzzleId: solutionSize=${bestPvUci.take(4).size}, solution='$solution'")
                    val puzzle = ChessPuzzleEntity(
                        id = puzzleId,
                        fen = currentFen,
                        solutionMovesUci = solution,
                        rating = 1200,
                        themes = "My Blunders, ${classification.displayName}",
                        sourceGameId = game.id,
                        solved = false,
                        attempts = 0
                    )
                    chessDao.savePuzzle(puzzle)
                }

                currentBoard = nextBoard
                currentFen = nextFen
                onProgress(ply, moveRecords.size)
            }

            // Calculate accuracy
            val whitePlies = plyAnalysisList.filter { it.ply % 2 != 0 }
            val blackPlies = plyAnalysisList.filter { it.ply % 2 == 0 }

            val whiteAcc = calculateAccuracyForPlies(whitePlies, isWhite = true)
            val blackAcc = calculateAccuracyForPlies(blackPlies, isWhite = false)

            val fullAnalysis = FullGameAnalysis(
                gameId = game.id,
                whiteAccuracy = whiteAcc,
                blackAccuracy = blackAcc,
                plyAnalysisList = plyAnalysisList,
                playerColor = gamePlayerColor.name
            )

            // Save to DB
            val updatedGame = game.copy(
                analysisJson = fullAnalysis.toJson(),
                whiteAccuracy = whiteAcc,
                blackAccuracy = blackAcc
            )
            chessDao.saveGame(updatedGame)

            fullAnalysis
        } finally {
            engine.shutdown()
        }
    }

    fun computePvEvals(
        startBoard: BoardState,
        bestPvUci: List<String>,
        baseWhiteCp: Int
    ): Pair<Int, List<Int>> {
        val evals = mutableListOf<Int>()
        var curr = startBoard
        val initialWhiteMat = ChessTacticsTagger.calculateMaterial(startBoard, ChessColor.WHITE)
        val initialBlackMat = ChessTacticsTagger.calculateMaterial(startBoard, ChessColor.BLACK)
        val initialMaterialDiff = (initialWhiteMat - initialBlackMat) * 100

        for (i in 0 until 10) {
            if (i < bestPvUci.size) {
                val uci = bestPvUci[i]
                val move = ChessRulesEngine.uciToMove(curr, uci)
                if (move != null) {
                    curr = ChessRulesEngine.applyMove(curr, move)
                    when {
                        ChessRulesEngine.isCheckmate(curr) -> {
                            val lastEval = if (curr.sideToMove == ChessColor.WHITE) -10000 else 10000
                            evals.add(lastEval)
                            continue
                        }
                        ChessRulesEngine.isStalemate(curr) -> {
                            evals.add(0)
                            continue
                        }
                        else -> {
                            val wMat = ChessTacticsTagger.calculateMaterial(curr, ChessColor.WHITE)
                            val bMat = ChessTacticsTagger.calculateMaterial(curr, ChessColor.BLACK)
                            val currentMatDiff = (wMat - bMat) * 100
                            val matShift = currentMatDiff - initialMaterialDiff
                            evals.add(baseWhiteCp + matShift)
                            continue
                        }
                    }
                }
            }
            evals.add(evals.lastOrNull() ?: baseWhiteCp)
        }
        val projected5Moves = evals.getOrNull(4) ?: evals.lastOrNull() ?: baseWhiteCp
        return Pair(projected5Moves, evals)
    }

    private fun isPieceSacrifice(board: BoardState, move: Move): Boolean {
        val movingPiece = board.pieceAt(move.from) ?: return false
        val capturedPiece = board.pieceAt(move.to)
        val movingVal = pieceValue(movingPiece.type)
        val capturedVal = capturedPiece?.let { pieceValue(it.type) } ?: 0

        // Material sacrifice: capturing a lower value piece with a higher value piece, or moving piece to hanging square
        return movingVal >= 3 && (movingVal - capturedVal) >= 2
    }

    private fun pieceValue(type: PieceType): Int = when (type) {
        PieceType.PAWN -> 1
        PieceType.KNIGHT, PieceType.BISHOP -> 3
        PieceType.ROOK -> 5
        PieceType.QUEEN -> 9
        PieceType.KING -> 0
    }

    private fun isOpponentPreviousBlunder(prevPly: PlyAnalysis?): Boolean {
        if (prevPly == null) return false
        return prevPly.classification == MoveClassification.BLUNDER ||
               prevPly.classification == MoveClassification.MISTAKE ||
               prevPly.classification == MoveClassification.MISS
    }

    private fun calculateAccuracyForPlies(plies: List<PlyAnalysis>, isWhite: Boolean): Float {
        if (plies.isEmpty()) return 100f
        val sumAcc = plies.sumOf { p ->
            val winBefore = if (isWhite) p.winPercentBefore else (100f - p.winPercentBefore)
            val winAfter = if (isWhite) p.winPercentAfter else (100f - p.winPercentAfter)
            val winLoss = (winBefore - winAfter).coerceAtLeast(0f)
            calculateMoveAccuracy(winLoss).toDouble()
        }
        return (sumAcc / plies.size).toFloat().coerceIn(0f, 100f)
    }

    private fun headersContainFen(headers: Map<String, String>): Boolean {
        return headers.containsKey("FEN") && headers["FEN"]!!.isNotBlank()
    }

    private fun isSharpPosition(pv1: MultiPvInfo, pv2: MultiPvInfo): Boolean {
        val diff = Math.abs(pv1.scoreCp - pv2.scoreCp)
        return diff >= 150
    }

    private fun parsePvTokens(pvStr: String): List<String> {
        if (pvStr.isBlank()) return emptyList()
        return pvStr.trim().split(Regex("\\s+"))
    }

    private fun convertUciPvToSan(boardState: BoardState, uciMoves: List<String>): List<String> {
        val result = mutableListOf<String>()
        var curr = boardState
        for (uci in uciMoves.take(10)) {
            val m = ChessRulesEngine.uciToMove(curr, uci) ?: break
            val san = ChessRulesEngine.moveToSan(curr, m)
            result.add(san)
            curr = ChessRulesEngine.applyMove(curr, m)
        }
        return result
    }
}
