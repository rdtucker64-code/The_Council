package com.dmgallery.campfire

object ChessTacticsTagger {

    fun tagTactics(
        boardBefore: BoardState,
        movePlayed: Move,
        refutationPv: List<Move>
    ): List<String> {
        val tags = mutableListOf<String>()

        val moverColor = boardBefore.sideToMove
        val opponentColor = moverColor.opposite

        // 1. Board after player's move
        val boardAfterPlayed = ChessRulesEngine.applyMove(boardBefore, movePlayed)

        // Simulate refutation sequence
        var currBoard = boardAfterPlayed
        val boardSequence = mutableListOf<BoardState>()
        boardSequence.add(currBoard)

        for (m in refutationPv) {
            currBoard = ChessRulesEngine.applyMove(currBoard, m)
            boardSequence.add(currBoard)
        }

        // Detector A: Mate Detection
        var matePly = -1
        for (i in 1 until boardSequence.size) {
            if (ChessRulesEngine.isCheckmate(boardSequence[i])) {
                matePly = i
                break
            }
        }
        if (matePly > 0) {
            val mateMoveCount = (matePly + 1) / 2
            tags.add("ALLOWS_MATE_IN_$mateMoveCount")
        }

        // Detector B: Check / Exposed King & Hanging Piece / Fork Threat on First Refutation Move
        val firstRefutationMove = refutationPv.firstOrNull()
        if (firstRefutationMove != null) {
            val boardAfterFirstRefutation = ChessRulesEngine.applyMove(boardAfterPlayed, firstRefutationMove)

            // Exposed King Check
            if (ChessRulesEngine.isInCheck(boardAfterFirstRefutation, moverColor)) {
                tags.add("EXPOSES_KING_TO_CHECK")
            }

            // Hanging Piece Detector
            val capturedPiece = boardAfterPlayed.pieceAt(firstRefutationMove.to)
            if (capturedPiece != null && capturedPiece.color == moverColor) {
                val wasDefended = ChessRulesEngine.isSquareAttacked(boardAfterPlayed, firstRefutationMove.to, moverColor)
                if (!wasDefended) {
                    tags.add("HANGING_PIECE")
                }
            }

            // Fork Threat Detector
            val attackedPlayerPieces = countAttackedPlayerPieces(boardAfterFirstRefutation, firstRefutationMove.to, moverColor)
            if (attackedPlayerPieces >= 2) {
                tags.add("FORK_THREAT")
            }
        } else if (ChessRulesEngine.isInCheck(boardAfterPlayed, moverColor)) {
            tags.add("EXPOSES_KING_TO_CHECK")
        }

        // Detector C: Material Loss
        val initialMoverMaterial = calculateMaterial(boardBefore, moverColor)
        val initialOpponentMaterial = calculateMaterial(boardBefore, opponentColor)
        val initialBalance = initialMoverMaterial - initialOpponentMaterial

        val worstBalance = boardSequence.minOfOrNull {
            calculateMaterial(it, moverColor) - calculateMaterial(it, opponentColor)
        } ?: initialBalance

        val materialLoss = initialBalance - worstBalance
        if (materialLoss > 0) {
            tags.add("MATERIAL_LOST")
            tags.add("LOST_VALUE_$materialLoss")
        }

        // Detector D: Trapped Piece Detector
        for (i in refutationPv.indices) {
            val m = refutationPv[i]
            val boardBeforeCapture = boardSequence[i]
            val targetPiece = boardBeforeCapture.pieceAt(m.to)
            if (targetPiece != null && targetPiece.color == moverColor && targetPiece.type != PieceType.KING) {
                if (i > 0) {
                    val pieceName = targetPiece.type.name.lowercase()
                    val squareName = m.to.name
                    tags.add("TRAPPED_PIECE:$pieceName:$squareName")

                    val candidateSquares = mutableListOf<String>()
                    val escapeSquares = mutableListOf<String>()
                    for (f in 0..7) {
                        for (r in 0..7) {
                            val candidateSquare = Square(f, r)
                            if (isPieceAttackingSquare(boardBeforeCapture, m.to, targetPiece, candidateSquare)) {
                                val destPiece = boardBeforeCapture.pieceAt(candidateSquare)
                                if (destPiece?.color != moverColor) {
                                    candidateSquares.add(candidateSquare.name)
                                    val isAttacked = ChessRulesEngine.isSquareAttacked(boardBeforeCapture, candidateSquare, opponentColor)
                                    if (!isAttacked) {
                                        escapeSquares.add(candidateSquare.name)
                                    }
                                }
                            }
                        }
                    }
                    if (escapeSquares.size <= 1 && candidateSquares.isNotEmpty()) {
                        tags.add("TRAP_ESCAPES:${candidateSquares.joinToString(",")}")
                    }
                    break
                }
            }
        }

        return tags
    }

    fun calculateMaterial(board: BoardState, color: ChessColor): Int {
        var total = 0
        for (f in 0..7) {
            for (r in 0..7) {
                val p = board.board[f][r] ?: continue
                if (p.color == color) {
                    total += when (p.type) {
                        PieceType.QUEEN -> 9
                        PieceType.ROOK -> 5
                        PieceType.BISHOP -> 3
                        PieceType.KNIGHT -> 3
                        PieceType.PAWN -> 1
                        PieceType.KING -> 0
                    }
                }
            }
        }
        return total
    }

    private fun countAttackedPlayerPieces(board: BoardState, attackerSquare: Square, targetColor: ChessColor): Int {
        val attackerPiece = board.pieceAt(attackerSquare) ?: return 0
        var count = 0

        for (f in 0..7) {
            for (r in 0..7) {
                val targetSquare = Square(f, r)
                val targetPiece = board.pieceAt(targetSquare) ?: continue
                if (targetPiece.color == targetColor) {
                    if (isPieceAttackingSquare(board, attackerSquare, attackerPiece, targetSquare)) {
                        count++
                    }
                }
            }
        }
        return count
    }

    private fun isPieceAttackingSquare(board: BoardState, attackerSquare: Square, piece: Piece, targetSquare: Square): Boolean {
        if (attackerSquare == targetSquare) return false
        val df = targetSquare.file - attackerSquare.file
        val dr = targetSquare.rank - attackerSquare.rank

        return when (piece.type) {
            PieceType.PAWN -> {
                val dir = if (piece.color == ChessColor.WHITE) 1 else -1
                dr == dir && (df == 1 || df == -1)
            }
            PieceType.KNIGHT -> {
                (Math.abs(df) == 1 && Math.abs(dr) == 2) || (Math.abs(df) == 2 && Math.abs(dr) == 1)
            }
            PieceType.KING -> {
                Math.abs(df) <= 1 && Math.abs(dr) <= 1
            }
            PieceType.BISHOP -> {
                Math.abs(df) == Math.abs(dr) && isRayClear(board, attackerSquare, targetSquare)
            }
            PieceType.ROOK -> {
                (df == 0 || dr == 0) && isRayClear(board, attackerSquare, targetSquare)
            }
            PieceType.QUEEN -> {
                (Math.abs(df) == Math.abs(dr) || df == 0 || dr == 0) && isRayClear(board, attackerSquare, targetSquare)
            }
        }
    }

    private fun isRayClear(board: BoardState, from: Square, to: Square): Boolean {
        val stepF = (to.file - from.file).coerceIn(-1, 1)
        val stepR = (to.rank - from.rank).coerceIn(-1, 1)

        var currF = from.file + stepF
        var currR = from.rank + stepR

        while (currF != to.file || currR != to.rank) {
            if (currF !in 0..7 || currR !in 0..7) return false
            if (board.board[currF][currR] != null) return false
            currF += stepF
            currR += stepR
        }
        return true
    }
}
