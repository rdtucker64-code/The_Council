package com.dmgallery.campfire

import kotlin.math.abs

enum class ChessVariant(
    val displayName: String,
    val shortName: String,
    val emoji: String,
    val description: String,
    val uciVariantName: String? = null,
    val isScp: Boolean = false
) {
    STANDARD(
        displayName = "Standard Chess",
        shortName = "Standard",
        emoji = "♟️",
        description = "Classic FIDE rules. Full Stockfish & Maia support."
    ),
    ANTICHESS(
        displayName = "Antichess (Giveaway)",
        shortName = "Antichess",
        emoji = "🔄",
        description = "Captures are mandatory! No check or castling — first to lose all pieces or have no legal moves wins.",
        uciVariantName = "antichess"
    ),
    ATOMIC(
        displayName = "Nuclear / Atomic Chess",
        shortName = "Nuclear",
        emoji = "☢️",
        description = "Every capture detonates a 3×3 blast destroying all non-pawn pieces! Blow up the enemy King to win.",
        uciVariantName = "atomic"
    ),
    SCP_173(
        displayName = "SCP-173: The Sculpture",
        shortName = "SCP-173",
        emoji = "🗿",
        description = "Don't blink! SCP-173 freezes while any piece sees it, but teleports & snaps pieces when unobserved.",
        isScp = true
    ),
    SCP_096(
        displayName = "SCP-096: The Shy Guy",
        shortName = "SCP-096",
        emoji = "😱",
        description = "Don't look at its face! Attacking or aiming line-of-sight at SCP-096 triggers an unstoppable rampage.",
        isScp = true
    ),
    SCP_049(
        displayName = "SCP-049: Plague Doctor",
        shortName = "SCP-049",
        emoji = "🐦‍⬛",
        description = "Roams the board curing 'pestilence' — touched pieces convert into zombie thralls for the enemy side!",
        isScp = true
    ),
    SCP_106(
        displayName = "SCP-106: The Old Man",
        shortName = "SCP-106",
        emoji = "🕳️",
        description = "Leaves corrosive portals that drag pieces into his Pocket Dimension. Capture an enemy to rescue them!",
        isScp = true
    ),
    SCP_939(
        displayName = "SCP-939: With Many Voices",
        shortName = "SCP-939",
        emoji = "🐺",
        description = "Blind predator that hunts by sound. Heavy pieces and long moves make loud noise — stay quiet!",
        isScp = true
    ),
    SCP_4975(
        displayName = "SCP-4975: Time's Up",
        shortName = "SCP-4975",
        emoji = "⏳",
        description = "Tick... tick... crack! Marks a piece with a 3-turn countdown. Move it before time runs out or it shatters.",
        isScp = true
    ),
    SCP_409(
        displayName = "SCP-409: Contagious Crystal",
        shortName = "SCP-409",
        emoji = "💎",
        description = "Crystallizes pieces on contact and spreads to adjacent squares before shattering them in 2 turns.",
        isScp = true
    ),
    SCP_BREACH(
        displayName = "SCP: Containment Breach",
        shortName = "Breach",
        emoji = "🚨",
        description = "Multi-SCP chaos! Combine multiple anomalies on one board simultaneously (inspired by iwantcheckmate.com).",
        isScp = true
    );

    val defaultScpAnomalies: Set<ScpAnomalyType>
        get() = when (this) {
            SCP_173 -> setOf(ScpAnomalyType.SCP_173)
            SCP_096 -> setOf(ScpAnomalyType.SCP_096)
            SCP_049 -> setOf(ScpAnomalyType.SCP_049)
            SCP_106 -> setOf(ScpAnomalyType.SCP_106)
            SCP_939 -> setOf(ScpAnomalyType.SCP_939)
            SCP_4975 -> setOf(ScpAnomalyType.SCP_4975)
            SCP_409 -> setOf(ScpAnomalyType.SCP_409)
            SCP_BREACH -> setOf(ScpAnomalyType.SCP_173, ScpAnomalyType.SCP_096, ScpAnomalyType.SCP_049)
            else -> emptySet()
        }
}

data class VariantMoveOutcome(
    val nextBoard: BoardState,
    val explodedSquares: Set<Square> = emptySet(),
    val explosionCenter: Square? = null
)

data class VariantGameResult(
    val isGameOver: Boolean,
    val winner: ChessColor? = null, // null = draw
    val pgnResult: String = "*",
    val reason: String = ""
)

object ChessVariantRules {

    fun initialBoard(variant: ChessVariant): BoardState {
        val base = ChessRulesEngine.initialBoard()
        return when (variant) {
            ChessVariant.ANTICHESS -> base.copy(
                castlingK = false,
                castlingQ = false,
                castlingk = false,
                castlingq = false
            )
            else -> base
        }
    }

    fun allowedPromotions(variant: ChessVariant): List<PieceType> {
        return if (variant == ChessVariant.ANTICHESS) {
            listOf(PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT, PieceType.KING)
        } else {
            listOf(PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT)
        }
    }

    fun generateLegalMoves(
        state: BoardState,
        variant: ChessVariant,
        scpState: ScpBoardState? = null
    ): List<Move> {
        return when (variant) {
            ChessVariant.STANDARD -> ChessRulesEngine.generateLegalMoves(state)
            ChessVariant.ANTICHESS -> generateAntichessLegalMoves(state)
            ChessVariant.ATOMIC -> generateAtomicLegalMoves(state)
            else -> {
                if (variant.isScp && scpState != null) {
                    ScpChessEngine.generateLegalMoves(state, scpState)
                } else {
                    ChessRulesEngine.generateLegalMoves(state)
                }
            }
        }
    }

    fun applyMove(
        state: BoardState,
        move: Move,
        variant: ChessVariant
    ): VariantMoveOutcome {
        return when (variant) {
            ChessVariant.ATOMIC -> applyAtomicMove(state, move)
            ChessVariant.ANTICHESS -> VariantMoveOutcome(
                nextBoard = ChessRulesEngine.applyMove(state, move).copy(
                    castlingK = false,
                    castlingQ = false,
                    castlingk = false,
                    castlingq = false
                )
            )
            else -> VariantMoveOutcome(ChessRulesEngine.applyMove(state, move))
        }
    }

    fun isInCheck(state: BoardState, color: ChessColor, variant: ChessVariant): Boolean {
        return when (variant) {
            ChessVariant.ANTICHESS -> false // No check in Antichess
            ChessVariant.ATOMIC -> isAtomicInCheck(state, color)
            else -> ChessRulesEngine.isInCheck(state, color)
        }
    }

    fun evaluateGameResult(
        state: BoardState,
        variant: ChessVariant,
        scpState: ScpBoardState? = null
    ): VariantGameResult {
        return when (variant) {
            ChessVariant.ANTICHESS -> {
                val side = state.sideToMove
                val sidePieces = countPieces(state, side)
                val oppPieces = countPieces(state, side.opposite)
                if (sidePieces == 0) {
                    val winner = side
                    return VariantGameResult(
                        isGameOver = true,
                        winner = winner,
                        pgnResult = if (winner == ChessColor.WHITE) "1-0" else "0-1",
                        reason = "${colorName(winner)} lost all pieces and wins Antichess!"
                    )
                }
                if (oppPieces == 0) {
                    val winner = side.opposite
                    return VariantGameResult(
                        isGameOver = true,
                        winner = winner,
                        pgnResult = if (winner == ChessColor.WHITE) "1-0" else "0-1",
                        reason = "${colorName(winner)} lost all pieces and wins Antichess!"
                    )
                }
                val legals = generateAntichessLegalMoves(state)
                if (legals.isEmpty()) {
                    // In Antichess, stalemate = win for the stalemated player!
                    val winner = side
                    return VariantGameResult(
                        isGameOver = true,
                        winner = winner,
                        pgnResult = if (winner == ChessColor.WHITE) "1-0" else "0-1",
                        reason = "${colorName(winner)} has no legal moves and wins Antichess!"
                    )
                }
                VariantGameResult(false)
            }

            ChessVariant.ATOMIC -> {
                val whiteKing = findKing(state, ChessColor.WHITE)
                val blackKing = findKing(state, ChessColor.BLACK)
                if (whiteKing == null && blackKing == null) {
                    return VariantGameResult(true, null, "1/2-1/2", "Both Kings vaporized! Draw.")
                }
                if (whiteKing == null) {
                    return VariantGameResult(true, ChessColor.BLACK, "0-1", "☢️ White's King was nuked! Black wins!")
                }
                if (blackKing == null) {
                    return VariantGameResult(true, ChessColor.WHITE, "1-0", "☢️ Black's King was nuked! White wins!")
                }
                val legals = generateAtomicLegalMoves(state)
                if (legals.isEmpty()) {
                    if (isAtomicInCheck(state, state.sideToMove)) {
                        val winner = state.sideToMove.opposite
                        return VariantGameResult(
                            true, winner,
                            if (winner == ChessColor.WHITE) "1-0" else "0-1",
                            "Checkmate! ${colorName(winner)} wins!"
                        )
                    } else {
                        return VariantGameResult(true, null, "1/2-1/2", "Draw by Stalemate!")
                    }
                }
                VariantGameResult(false)
            }

            else -> {
                // Standard & SCP variants
                val whiteKing = findKing(state, ChessColor.WHITE)
                val blackKing = findKing(state, ChessColor.BLACK)
                if (whiteKing == null && blackKing == null) {
                    return VariantGameResult(true, null, "1/2-1/2", "Both Kings lost to containment breach! Draw.")
                }
                if (whiteKing == null) {
                    return VariantGameResult(true, ChessColor.BLACK, "0-1", "White's King was eliminated by an SCP! Black wins!")
                }
                if (blackKing == null) {
                    return VariantGameResult(true, ChessColor.WHITE, "1-0", "Black's King was eliminated by an SCP! White wins!")
                }

                val legals = generateLegalMoves(state, variant, scpState)
                if (legals.isEmpty()) {
                    if (ChessRulesEngine.isInCheck(state, state.sideToMove)) {
                        val winner = state.sideToMove.opposite
                        return VariantGameResult(
                            true, winner,
                            if (winner == ChessColor.WHITE) "1-0" else "0-1",
                            "Checkmate! ${colorName(winner)} wins!"
                        )
                    } else {
                        return VariantGameResult(true, null, "1/2-1/2", "Draw by Stalemate!")
                    }
                }
                VariantGameResult(false)
            }
        }
    }

    fun moveToSan(state: BoardState, move: Move, variant: ChessVariant, scpState: ScpBoardState? = null): String {
        val movingPiece = state.pieceAt(move.from) ?: return move.uci
        val isCapture = state.pieceAt(move.to) != null || move.isEnPassant
        val outcome = applyMove(state, move, variant)
        val nextState = outcome.nextBoard

        val suffix = when {
            variant == ChessVariant.ATOMIC && outcome.explodedSquares.isNotEmpty() -> {
                val res = evaluateGameResult(nextState, variant)
                if (res.isGameOver && res.winner != null) "💥#" else "💥"
            }
            variant == ChessVariant.ANTICHESS -> ""
            else -> {
                val res = evaluateGameResult(nextState, variant, scpState)
                if (res.isGameOver && res.winner != null) "#"
                else if (isInCheck(nextState, nextState.sideToMove, variant)) "+"
                else ""
            }
        }

        if (move.isCastling) {
            val castlingSan = if (move.to.file == 6) "O-O" else "O-O-O"
            return "$castlingSan$suffix"
        }

        if (movingPiece.type == PieceType.PAWN) {
            val capturePrefix = if (isCapture) "${('a' + move.from.file)}x" else ""
            val promSuffix = if (move.promotion != null) "=${move.promotion.symbolUpper}" else ""
            return "${capturePrefix}${move.to.name}${promSuffix}${suffix}"
        }

        val pieceSymbol = movingPiece.type.symbolUpper.toString()
        val legals = generateLegalMoves(state, variant, scpState).filter {
            it.from != move.from && it.to == move.to && state.pieceAt(it.from)?.type == movingPiece.type
        }
        var disambig = ""
        if (legals.isNotEmpty()) {
            val sameFile = legals.any { it.from.file == move.from.file }
            val sameRank = legals.any { it.from.rank == move.from.rank }
            disambig = when {
                !sameFile -> "${('a' + move.from.file)}"
                !sameRank -> "${move.from.rank + 1}"
                else -> move.from.name
            }
        }
        val cap = if (isCapture) "x" else ""
        return "${pieceSymbol}${disambig}${cap}${move.to.name}${suffix}"
    }

    fun uciToMove(state: BoardState, uci: String, variant: ChessVariant, scpState: ScpBoardState? = null): Move? {
        val clean = uci.trim().lowercase()
        if (clean.length < 4) return null
        val from = Square.parse(clean.substring(0, 2)) ?: return null
        val to = Square.parse(clean.substring(2, 4)) ?: return null
        val promChar = if (clean.length >= 5) clean[4] else null
        val promType = promChar?.let { Piece.fromChar(it)?.type }

        val legals = generateLegalMoves(state, variant, scpState)
        return legals.firstOrNull {
            it.from == from && it.to == to && (promType == null || it.promotion == promType)
        }
    }

    // ---- ANTICHESS ----
    private fun generateAntichessLegalMoves(state: BoardState): List<Move> {
        val noCastleState = state.copy(castlingK = false, castlingQ = false, castlingk = false, castlingq = false)
        val rawPseudo = ChessRulesEngine.generatePseudoLegalMoves(noCastleState).filter { !it.isCastling }

        // Expand promotions to also allow promoting to KING in Antichess
        val expanded = mutableListOf<Move>()
        for (m in rawPseudo) {
            expanded.add(m)
            if (m.promotion == PieceType.QUEEN) {
                expanded.add(m.copy(promotion = PieceType.KING))
            }
        }

        // Captures are mandatory in Antichess
        val captures = expanded.filter { move ->
            state.pieceAt(move.to) != null || move.isEnPassant
        }
        return if (captures.isNotEmpty()) captures else expanded
    }

    // ---- ATOMIC / NUCLEAR CHESS ----
    private fun generateAtomicLegalMoves(state: BoardState): List<Move> {
        val pseudo = ChessRulesEngine.generatePseudoLegalMoves(state)
        val side = state.sideToMove
        val legal = mutableListOf<Move>()

        for (move in pseudo) {
            val movingPiece = state.pieceAt(move.from) ?: continue
            val isCapture = state.pieceAt(move.to) != null || move.isEnPassant

            // Kings cannot capture in Atomic chess (would blow up own king)
            if (movingPiece.type == PieceType.KING && isCapture) continue

            val outcome = applyAtomicMove(state, move)
            val nextBoard = outcome.nextBoard

            // Illegal if our own king was blown up
            if (findKing(nextBoard, side) == null) continue

            // If we blew up the opponent's king, the move is immediately legal & winning!
            if (findKing(nextBoard, side.opposite) == null) {
                legal.add(move)
                continue
            }

            // Otherwise, our king must not be in check (respecting adjacent-kings immunity)
            if (!isAtomicInCheck(nextBoard, side)) {
                legal.add(move)
            }
        }
        return legal
    }

    private fun applyAtomicMove(state: BoardState, move: Move): VariantMoveOutcome {
        val isCapture = state.pieceAt(move.to) != null || move.isEnPassant
        val standardNext = ChessRulesEngine.applyMove(state, move)
        if (!isCapture) {
            return VariantMoveOutcome(standardNext)
        }

        val newBoard = standardNext.copyBoard()
        val exploded = mutableSetOf<Square>()

        // Capture square itself is completely wiped (capturer + captured)
        newBoard[move.to.file][move.to.rank] = null
        exploded.add(move.to)

        // 3x3 blast radius destroys all non-pawn pieces
        for (df in -1..1) {
            for (dr in -1..1) {
                if (df == 0 && dr == 0) continue
                val f = move.to.file + df
                val r = move.to.rank + dr
                if (f in 0..7 && r in 0..7) {
                    val p = newBoard[f][r]
                    if (p != null && p.type != PieceType.PAWN) {
                        newBoard[f][r] = null
                        exploded.add(Square(f, r))
                    }
                }
            }
        }

        // Update castling rights if rooks or kings were blasted
        val cK = standardNext.castlingK && newBoard[7][0]?.let { it.color == ChessColor.WHITE && it.type == PieceType.ROOK } == true && newBoard[4][0]?.let { it.color == ChessColor.WHITE && it.type == PieceType.KING } == true
        val cQ = standardNext.castlingQ && newBoard[0][0]?.let { it.color == ChessColor.WHITE && it.type == PieceType.ROOK } == true && newBoard[4][0]?.let { it.color == ChessColor.WHITE && it.type == PieceType.KING } == true
        val ck = standardNext.castlingk && newBoard[7][7]?.let { it.color == ChessColor.BLACK && it.type == PieceType.ROOK } == true && newBoard[4][7]?.let { it.color == ChessColor.BLACK && it.type == PieceType.KING } == true
        val cq = standardNext.castlingq && newBoard[0][7]?.let { it.color == ChessColor.BLACK && it.type == PieceType.ROOK } == true && newBoard[4][7]?.let { it.color == ChessColor.BLACK && it.type == PieceType.KING } == true

        return VariantMoveOutcome(
            nextBoard = standardNext.copy(
                board = newBoard,
                castlingK = cK,
                castlingQ = cQ,
                castlingk = ck,
                castlingq = cq
            ),
            explodedSquares = exploded,
            explosionCenter = move.to
        )
    }

    private fun isAtomicInCheck(state: BoardState, color: ChessColor): Boolean {
        val myKing = findKing(state, color) ?: return false
        val oppKing = findKing(state, color.opposite)
        // In Atomic chess, when the two kings are adjacent, neither king can be in check
        if (oppKing != null && abs(myKing.file - oppKing.file) <= 1 && abs(myKing.rank - oppKing.rank) <= 1) {
            return false
        }
        return ChessRulesEngine.isSquareAttacked(state, myKing, color.opposite)
    }

    fun findKing(state: BoardState, color: ChessColor): Square? {
        for (f in 0..7) {
            for (r in 0..7) {
                val p = state.board[f][r]
                if (p != null && p.color == color && p.type == PieceType.KING) {
                    return Square(f, r)
                }
            }
        }
        return null
    }

    fun countPieces(state: BoardState, color: ChessColor): Int {
        var count = 0
        for (f in 0..7) {
            for (r in 0..7) {
                if (state.board[f][r]?.color == color) count++
            }
        }
        return count
    }

    private fun colorName(color: ChessColor): String =
        if (color == ChessColor.WHITE) "White" else "Black"
}
