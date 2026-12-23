package com.dmgallery.campfire

import android.content.Context
import android.util.Log
import java.io.File
import kotlin.math.abs
import kotlin.math.max

/**
 * Unified AI router for Chess Variants:
 * - Antichess & Nuclear/Atomic: Uses Fairy-Stockfish (`libfairystockfish.so`) with UCI_Variant
 *   and optional variant NNUE weights, with a fast built-in Alpha-Beta fallback.
 * - SCP Variants: Uses Stockfish (MultiPV) or Maia (Lc0) filtered and re-ranked with SCP hazard awareness
 *   so the engine actually respects SCP-173, SCP-096, SCP-4975, SCP-106, SCP-939, SCP-049, and SCP-409!
 */
object ChessVariantAi {

    suspend fun chooseBestMove(
        context: Context,
        board: BoardState,
        variant: ChessVariant,
        scpState: ScpBoardState?,
        opponentType: OpponentType,
        maiaPresetId: String,
        stockfishElo: Int,
        movesUci: List<String>,
        startFen: String
    ): Move? {
        val legalMoves = ChessVariantRules.generateLegalMoves(board, variant, scpState)
        if (legalMoves.isEmpty()) return null
        if (legalMoves.size == 1) return legalMoves.first()

        // 1. Antichess & Atomic -> Fairy-Stockfish first, then built-in Alpha-Beta fallback
        if (variant == ChessVariant.ANTICHESS || variant == ChessVariant.ATOMIC) {
            val fsfMove = queryFairyStockfish(
                context = context,
                board = board,
                variant = variant,
                stockfishElo = stockfishElo,
                movesUci = movesUci,
                startFen = startFen
            )
            if (fsfMove != null) return fsfMove

            // Fallback to built-in variant alpha-beta engine
            val depth = when {
                stockfishElo <= 800 -> 2
                stockfishElo <= 1500 -> 3
                else -> 4
            }
            return searchVariantAlphaBeta(board, variant, depth) ?: legalMoves.randomOrNull()
        }

        // 2. SCP Variants -> Use Maia or Stockfish candidate moves + SCP hazard re-ranking
        if (variant.isScp && scpState != null) {
            return chooseScpAwareMove(
                context = context,
                board = board,
                variant = variant,
                scpState = scpState,
                legalMoves = legalMoves,
                opponentType = opponentType,
                maiaPresetId = maiaPresetId,
                stockfishElo = stockfishElo
            )
        }

        return legalMoves.randomOrNull()
    }

    private suspend fun queryFairyStockfish(
        context: Context,
        board: BoardState,
        variant: ChessVariant,
        stockfishElo: Int,
        movesUci: List<String>,
        startFen: String
    ): Move? {
        val uciVariant = variant.uciVariantName ?: return null
        val fsfBin = EngineBinaryResolver.getFairyStockfishBinary(context) ?: return null
        val currentFen = ChessRulesEngine.toFen(board)

        val engine = UciEngine()
        return try {
            if (!engine.start(fsfBin)) return null
            engine.setOption("UCI_Variant", uciVariant)
            engine.setOption("Threads", "2")
            engine.setOption("Hash", "32")

            // Auto-load variant NNUE weights if downloaded in Model Manager
            val nnueFile = EngineBinaryResolver.getVariantNnueFile(context, uciVariant)
            if (nnueFile != null && nnueFile.exists()) {
                engine.setOption("EvalFile", nnueFile.absolutePath)
                engine.setOption("Use NNUE", "true")
            }

            val skillLevel = ((stockfishElo - 400) / 130).coerceIn(0, 20)
            engine.setOption("Skill Level", "$skillLevel")

            val result = engine.evaluateOrMove(
                fen = currentFen,
                movesUci = movesUci,
                movetimeMs = if (stockfishElo <= 1000) 250 else 500,
                initialFen = startFen
            )
            val bestUci = result?.bestMove ?: return null
            ChessVariantRules.uciToMove(board, bestUci, variant)
        } catch (t: Throwable) {
            Log.e("ChessVariantAi", "Fairy-Stockfish query failed: ${t.message}", t)
            null
        } finally {
            try { engine.shutdown() } catch (_: Exception) {}
        }
    }

    private suspend fun chooseScpAwareMove(
        context: Context,
        board: BoardState,
        variant: ChessVariant,
        scpState: ScpBoardState,
        legalMoves: List<Move>,
        opponentType: OpponentType,
        maiaPresetId: String,
        stockfishElo: Int
    ): Move {
        val currentFen = ChessRulesEngine.toFen(board)
        val candidates = mutableListOf<Pair<Move, Int>>() // Move -> base chess score (cp)

        // Try getting candidate moves from Maia or Stockfish using current FEN
        try {
            if (opponentType == OpponentType.MAIA) {
                val preset = MaiaPresets.get(maiaPresetId)
                val lc0Bin = EngineBinaryResolver.getLc0Binary(context)
                val extFiles = context.getExternalFilesDir(null)
                val weightFile = extFiles?.let { File(it, "models/chess/${preset.weightFile}") }
                if (lc0Bin != null && weightFile != null && weightFile.exists()) {
                    val engine = UciEngine()
                    if (engine.start(lc0Bin)) {
                        engine.setOption("WeightsFile", weightFile.absolutePath)
                        engine.setOption("Threads", "2")
                        engine.setOption("Temperature", "${preset.temperature}")
                        val res = engine.evaluateOrMove(currentFen, emptyList(), nodes = 1, initialFen = currentFen)
                        engine.shutdown()
                        val m = res?.bestMove?.let { ChessVariantRules.uciToMove(board, it, variant, scpState) }
                        if (m != null) {
                            candidates.add(m to 120)
                        }
                    }
                }
            }

            // Also get Stockfish MultiPV candidates (especially for Stockfish opponent or if Maia picked a deadly SCP blunder)
            val sfBin = EngineBinaryResolver.getStockfishBinary(context)
            if (sfBin != null && (opponentType == OpponentType.STOCKFISH || candidates.isEmpty())) {
                val engine = UciEngine()
                if (engine.start(sfBin)) {
                    val skill = ((stockfishElo - 400) / 130).coerceIn(0, 20)
                    engine.setOption("Threads", "2")
                    engine.setOption("Skill Level", "$skill")
                    val pvs = engine.evaluateOrMoveMultiPv(
                        fen = currentFen,
                        movesUci = emptyList(),
                        multiPvCount = 6,
                        depth = if (stockfishElo <= 1000) 4 else 8,
                        movetimeMs = 350,
                        initialFen = currentFen
                    )
                    engine.shutdown()
                    for (pv in pvs) {
                        val m = ChessVariantRules.uciToMove(board, pv.moveUci, variant, scpState)
                        if (m != null && candidates.none { it.first == m }) {
                            candidates.add(m to pv.scoreCp)
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w("ChessVariantAi", "SCP engine candidate fetch fell back to heuristic: ${t.message}")
        }

        // Ensure we have a diverse set of legal moves to consider if engine returned few/none
        if (candidates.size < 4) {
            for (m in legalMoves.shuffled().take(12)) {
                if (candidates.none { it.first == m }) {
                    val captureBonus = board.pieceAt(m.to)?.let { pieceValue(it.type) } ?: 0
                    candidates.add(m to captureBonus)
                }
            }
        }

        // Re-rank every candidate with SCP hazard awareness!
        return candidates.maxByOrNull { (move, baseCp) ->
            baseCp + evaluateScpMoveSafety(board, move, scpState)
        }?.first ?: legalMoves.first()
    }

    private fun evaluateScpMoveSafety(board: BoardState, move: Move, scpState: ScpBoardState): Int {
        var score = 0
        val movingPiece = board.pieceAt(move.from) ?: return 0
        val nextBoard = ChessRulesEngine.applyMove(board, move)
        val scpObstacles = scpState.occupiedScpSquares()

        // 1. SCP-096: HUGE penalty for looking at SCP-096!
        val e096 = scpState.entities.firstOrNull { it.type == ScpAnomalyType.SCP_096 }
        if (e096 != null && !e096.isEnraged) {
            if (ScpChessEngine.doesPieceSeeSquare(nextBoard, move.to, e096.square, scpObstacles - e096.square)) {
                score -= 900
            }
        }

        // 2. SCP-173: Bonus for keeping it observed; penalty if leaving it unobserved near our pieces
        val e173 = scpState.entities.firstOrNull { it.type == ScpAnomalyType.SCP_173 }
        if (e173 != null) {
            val observedAfter = ScpChessEngine.isSquareObservedByAny(nextBoard, e173.square, scpObstacles - e173.square)
            if (observedAfter) score += 120 else score -= 220
        }

        // 3. SCP-4975: Huge bonus for moving our piece that is about to crack!
        if (scpState.crackedSquare == move.from) {
            score += if (scpState.crackCountdown <= 1) 700 else 250
        }

        // 4. SCP-106: Avoid stepping on corroded portals
        if (move.to in scpState.corrodedSquares && movingPiece.type != PieceType.KING) {
            score -= pieceValue(movingPiece.type) + 150
        }

        // 5. SCP-409: Avoid stepping adjacent to crystal hazards
        val nearCrystal = scpState.crystalHazardSquares.keys.any { h ->
            abs(h.file - move.to.file) <= 1 && abs(h.rank - move.to.rank) <= 1
        }
        if (nearCrystal && movingPiece.type != PieceType.KING) {
            score -= 220
        }

        // 6. SCP-049: Avoid staying/landing adjacent to Plague Doctor
        val e049 = scpState.entities.firstOrNull { it.type == ScpAnomalyType.SCP_049 }
        if (e049 != null && movingPiece.type != PieceType.KING) {
            val distAfter = max(abs(e049.square.file - move.to.file), abs(e049.square.rank - move.to.rank))
            if (distAfter <= 1) score -= 280
        }

        // 7. SCP-939: Penalize loud heavy moves when 939 is close
        val e939 = scpState.entities.firstOrNull { it.type == ScpAnomalyType.SCP_939 }
        if (e939 != null) {
            val distMove = max(abs(move.to.file - move.from.file), abs(move.to.rank - move.from.rank))
            val distTo939 = abs(e939.square.file - move.to.file) + abs(e939.square.rank - move.to.rank)
            if (movingPiece.type in setOf(PieceType.ROOK, PieceType.QUEEN) && distMove >= 3 && distTo939 <= 3) {
                score -= 240
            }
        }

        return score
    }

    // ---- Built-in Alpha-Beta Negamax Fallback for Antichess & Atomic ----
    private fun searchVariantAlphaBeta(board: BoardState, variant: ChessVariant, maxDepth: Int): Move? {
        val legals = ChessVariantRules.generateLegalMoves(board, variant)
        if (legals.isEmpty()) return null
        if (legals.size == 1) return legals.first()

        var bestMove = legals.first()
        var bestScore = Int.MIN_VALUE + 1
        var alpha = -100000
        val beta = 100000

        // Move ordering: captures first
        val ordered = legals.sortedByDescending { m ->
            if (board.pieceAt(m.to) != null || m.isEnPassant) 10 else 0
        }

        for (move in ordered) {
            val next = ChessVariantRules.applyMove(board, move, variant).nextBoard
            val score = -negamax(next, variant, maxDepth - 1, -beta, -alpha)
            if (score > bestScore) {
                bestScore = score
                bestMove = move
            }
            if (score > alpha) alpha = score
        }
        return bestMove
    }

    private fun negamax(board: BoardState, variant: ChessVariant, depth: Int, alphaInit: Int, beta: Int): Int {
        val gameResult = ChessVariantRules.evaluateGameResult(board, variant)
        if (gameResult.isGameOver) {
            return when (gameResult.winner) {
                null -> 0
                board.sideToMove -> 50000 + depth * 100
                else -> -50000 - depth * 100
            }
        }
        if (depth <= 0) {
            return evaluateStatic(board, variant)
        }

        var alpha = alphaInit
        val legals = ChessVariantRules.generateLegalMoves(board, variant)
        var best = -100000
        for (move in legals) {
            val next = ChessVariantRules.applyMove(board, move, variant).nextBoard
            val score = -negamax(next, variant, depth - 1, -beta, -alpha)
            if (score > best) best = score
            if (best > alpha) alpha = best
            if (alpha >= beta) break
        }
        return best
    }

    private fun evaluateStatic(board: BoardState, variant: ChessVariant): Int {
        val side = board.sideToMove
        var myMaterial = 0
        var oppMaterial = 0
        var myCount = 0
        var oppCount = 0

        for (f in 0..7) {
            for (r in 0..7) {
                val p = board.board[f][r] ?: continue
                val v = pieceValue(p.type)
                if (p.color == side) {
                    myMaterial += v
                    myCount++
                } else {
                    oppMaterial += v
                    oppCount++
                }
            }
        }

        return when (variant) {
            ChessVariant.ANTICHESS -> {
                // Fewer pieces and less material is BETTER in Antichess!
                (oppCount - myCount) * 180 + (oppMaterial - myMaterial) / 3
            }
            ChessVariant.ATOMIC -> {
                var score = myMaterial - oppMaterial
                // Bonus for having pieces close to the enemy king (threatens explosion!)
                val oppKing = ChessVariantRules.findKing(board, side.opposite)
                if (oppKing != null) {
                    for (f in 0..7) {
                        for (r in 0..7) {
                            val p = board.board[f][r] ?: continue
                            if (p.color == side && p.type != PieceType.KING) {
                                val dist = abs(f - oppKing.file) + abs(r - oppKing.rank)
                                if (dist <= 3) score += (4 - dist) * 25
                            }
                        }
                    }
                }
                score
            }
            else -> myMaterial - oppMaterial
        }
    }

    private fun pieceValue(type: PieceType): Int = when (type) {
        PieceType.PAWN -> 100
        PieceType.KNIGHT -> 320
        PieceType.BISHOP -> 330
        PieceType.ROOK -> 500
        PieceType.QUEEN -> 900
        PieceType.KING -> 400
    }
}
