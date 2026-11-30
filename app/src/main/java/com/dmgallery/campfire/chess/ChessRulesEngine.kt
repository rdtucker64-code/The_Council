package com.dmgallery.campfire

import android.util.Log

enum class ChessColor {
    WHITE, BLACK;
    val opposite: ChessColor get() = if (this == WHITE) BLACK else WHITE
}

enum class PieceType(val symbolUpper: Char) {
    PAWN('P'),
    KNIGHT('N'),
    BISHOP('B'),
    ROOK('R'),
    QUEEN('Q'),
    KING('K')
}

data class Piece(val color: ChessColor, val type: PieceType) {
    val charValue: Char get() = if (color == ChessColor.WHITE) type.symbolUpper else type.symbolUpper.lowercaseChar()

    val unicodeSymbol: String get() = when (color) {
        ChessColor.WHITE -> when (type) {
            PieceType.KING -> "♔"
            PieceType.QUEEN -> "♕"
            PieceType.ROOK -> "♖"
            PieceType.BISHOP -> "♗"
            PieceType.KNIGHT -> "♘"
            PieceType.PAWN -> "♙"
        }
        ChessColor.BLACK -> when (type) {
            PieceType.KING -> "♚"
            PieceType.QUEEN -> "♛"
            PieceType.ROOK -> "♜"
            PieceType.BISHOP -> "♝"
            PieceType.KNIGHT -> "♞"
            PieceType.PAWN -> "♟"
        }
    }

    companion object {
        fun fromChar(c: Char): Piece? {
            val color = if (c.isUpperCase()) ChessColor.WHITE else ChessColor.BLACK
            val type = when (c.uppercaseChar()) {
                'P' -> PieceType.PAWN
                'N' -> PieceType.KNIGHT
                'B' -> PieceType.BISHOP
                'R' -> PieceType.ROOK
                'Q' -> PieceType.QUEEN
                'K' -> PieceType.KING
                else -> return null
            }
            return Piece(color, type)
        }
    }
}

data class Square(val file: Int, val rank: Int) {
    val name: String get() = "${('a' + file)}${rank + 1}"
    val isLight: Boolean get() = (file + rank) % 2 != 0

    companion object {
        fun parse(s: String): Square? {
            if (s.length < 2) return null
            val f = s[0] - 'a'
            val r = s[1] - '1'
            if (f in 0..7 && r in 0..7) return Square(f, r)
            return null
        }
    }
}

data class Move(
    val from: Square,
    val to: Square,
    val promotion: PieceType? = null,
    val isCastling: Boolean = false,
    val isEnPassant: Boolean = false
) {
    val uci: String get() = "${from.name}${to.name}${promotion?.symbolUpper?.lowercaseChar() ?: ""}"
}

data class MoveRecord(
    val move: Move,
    val san: String,
    val fenBefore: String,
    val fenAfter: String
)

data class BoardState(
    val board: Array<Array<Piece?>> = Array(8) { Array(8) { null } },
    val sideToMove: ChessColor = ChessColor.WHITE,
    val castlingK: Boolean = true,
    val castlingQ: Boolean = true,
    val castlingk: Boolean = true,
    val castlingq: Boolean = true,
    val enPassantTarget: Square? = null,
    val halfMoveClock: Int = 0,
    val fullMoveNumber: Int = 1
) {
    fun pieceAt(square: Square): Piece? = if (square.file in 0..7 && square.rank in 0..7) board[square.file][square.rank] else null

    fun copyBoard(): Array<Array<Piece?>> {
        return Array(8) { f -> Array(8) { r -> board[f][r] } }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BoardState) return false
        for (f in 0..7) {
            for (r in 0..7) {
                if (board[f][r] != other.board[f][r]) return false
            }
        }
        return sideToMove == other.sideToMove &&
                castlingK == other.castlingK && castlingQ == other.castlingQ &&
                castlingk == other.castlingk && castlingq == other.castlingq &&
                enPassantTarget == other.enPassantTarget &&
                halfMoveClock == other.halfMoveClock && fullMoveNumber == other.fullMoveNumber
    }

    override fun hashCode(): Int {
        var result = sideToMove.hashCode()
        result = 31 * result + castlingK.hashCode()
        result = 31 * result + castlingQ.hashCode()
        result = 31 * result + castlingk.hashCode()
        result = 31 * result + castlingq.hashCode()
        result = 31 * result + (enPassantTarget?.hashCode() ?: 0)
        return result
    }
}

data class ParsedPgn(
    val headers: Map<String, String>,
    val moves: List<MoveRecord>,
    val finalState: BoardState
)

object ChessRulesEngine {
    const val STARTING_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

    fun initialBoard(): BoardState = parseFen(STARTING_FEN)

    fun parseFen(fen: String): BoardState {
        val parts = fen.trim().split(Regex("\\s+"))
        if (parts.size < 1) return BoardState()

        val board = Array(8) { Array<Piece?>(8) { null } }
        val ranks = parts[0].split("/")
        if (ranks.size == 8) {
            for (r in 0..7) {
                val rankIndex = 7 - r // FEN starts at rank 8
                var fileIndex = 0
                for (char in ranks[r]) {
                    if (char.isDigit()) {
                        fileIndex += char.digitToInt()
                    } else if (fileIndex in 0..7) {
                        board[fileIndex][rankIndex] = Piece.fromChar(char)
                        fileIndex++
                    }
                }
            }
        }

        val sideToMove = if (parts.size > 1 && parts[1].equals("b", ignoreCase = true)) ChessColor.BLACK else ChessColor.WHITE

        val castling = if (parts.size > 2) parts[2] else "KQkq"
        val castlingK = castling.contains("K")
        val castlingQ = castling.contains("Q")
        val castlingk = castling.contains("k")
        val castlingq = castling.contains("q")

        val epSquare = if (parts.size > 3 && parts[3] != "-") Square.parse(parts[3]) else null
        val halfMove = if (parts.size > 4) parts[4].toIntOrNull() ?: 0 else 0
        val fullMove = if (parts.size > 5) parts[5].toIntOrNull() ?: 1 else 1

        return BoardState(
            board = board,
            sideToMove = sideToMove,
            castlingK = castlingK,
            castlingQ = castlingQ,
            castlingk = castlingk,
            castlingq = castlingq,
            enPassantTarget = epSquare,
            halfMoveClock = halfMove,
            fullMoveNumber = fullMove
        )
    }

    fun toFen(state: BoardState): String {
        val sb = StringBuilder()
        for (r in 7 downTo 0) {
            var emptyCount = 0
            for (f in 0..7) {
                val piece = state.board[f][r]
                if (piece == null) {
                    emptyCount++
                } else {
                    if (emptyCount > 0) {
                        sb.append(emptyCount)
                        emptyCount = 0
                    }
                    sb.append(piece.charValue)
                }
            }
            if (emptyCount > 0) sb.append(emptyCount)
            if (r > 0) sb.append('/')
        }

        sb.append(' ')
        sb.append(if (state.sideToMove == ChessColor.WHITE) 'w' else 'b')

        sb.append(' ')
        var castling = ""
        if (state.castlingK) castling += "K"
        if (state.castlingQ) castling += "Q"
        if (state.castlingk) castling += "k"
        if (state.castlingq) castling += "q"
        sb.append(if (castling.isEmpty()) "-" else castling)

        sb.append(' ')
        sb.append(state.enPassantTarget?.name ?: "-")

        sb.append(' ')
        sb.append(state.halfMoveClock)

        sb.append(' ')
        sb.append(state.fullMoveNumber)

        return sb.toString()
    }

    fun generateLegalMoves(state: BoardState): List<Move> {
        val pseudoMoves = generatePseudoLegalMoves(state)
        return pseudoMoves.filter { move ->
            val nextState = applyMove(state, move)
            !isInCheck(nextState, state.sideToMove)
        }
    }

    fun generatePseudoLegalMoves(state: BoardState): List<Move> {
        val moves = mutableListOf<Move>()
        val color = state.sideToMove

        for (f in 0..7) {
            for (r in 0..7) {
                val piece = state.board[f][r] ?: continue
                if (piece.color != color) continue
                val from = Square(f, r)

                when (piece.type) {
                    PieceType.PAWN -> generatePawnMoves(state, from, color, moves)
                    PieceType.KNIGHT -> generateKnightMoves(state, from, color, moves)
                    PieceType.BISHOP -> generateRayMoves(state, from, color, moves, arrayOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1))
                    PieceType.ROOK -> generateRayMoves(state, from, color, moves, arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1))
                    PieceType.QUEEN -> generateRayMoves(state, from, color, moves, arrayOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1, -1 to 0, 1 to 0, 0 to -1, 0 to 1))
                    PieceType.KING -> generateKingMoves(state, from, color, moves)
                }
            }
        }
        return moves
    }

    private fun generatePawnMoves(state: BoardState, from: Square, color: ChessColor, moves: MutableList<Move>) {
        val dir = if (color == ChessColor.WHITE) 1 else -1
        val startRank = if (color == ChessColor.WHITE) 1 else 6
        val promRank = if (color == ChessColor.WHITE) 7 else 0

        // Single push
        val oneStepRank = from.rank + dir
        if (oneStepRank in 0..7 && state.board[from.file][oneStepRank] == null) {
            val to = Square(from.file, oneStepRank)
            if (oneStepRank == promRank) {
                moves.add(Move(from, to, promotion = PieceType.QUEEN))
                moves.add(Move(from, to, promotion = PieceType.ROOK))
                moves.add(Move(from, to, promotion = PieceType.BISHOP))
                moves.add(Move(from, to, promotion = PieceType.KNIGHT))
            } else {
                moves.add(Move(from, to))

                // Double push
                val twoStepRank = from.rank + 2 * dir
                if (from.rank == startRank && state.board[from.file][twoStepRank] == null) {
                    moves.add(Move(from, Square(from.file, twoStepRank)))
                }
            }
        }

        // Captures
        for (df in arrayOf(-1, 1)) {
            val targetFile = from.file + df
            val targetRank = from.rank + dir
            if (targetFile in 0..7 && targetRank in 0..7) {
                val targetSq = Square(targetFile, targetRank)
                val targetPiece = state.board[targetFile][targetRank]

                if (targetPiece != null && targetPiece.color != color) {
                    if (targetRank == promRank) {
                        moves.add(Move(from, targetSq, promotion = PieceType.QUEEN))
                        moves.add(Move(from, targetSq, promotion = PieceType.ROOK))
                        moves.add(Move(from, targetSq, promotion = PieceType.BISHOP))
                        moves.add(Move(from, targetSq, promotion = PieceType.KNIGHT))
                    } else {
                        moves.add(Move(from, targetSq))
                    }
                } else if (targetPiece == null && state.enPassantTarget == targetSq) {
                    moves.add(Move(from, targetSq, isEnPassant = true))
                }
            }
        }
    }

    private fun generateKnightMoves(state: BoardState, from: Square, color: ChessColor, moves: MutableList<Move>) {
        val offsets = arrayOf(-2 to -1, -2 to 1, -1 to -2, -1 to 2, 1 to -2, 1 to 2, 2 to -1, 2 to 1)
        for ((df, dr) in offsets) {
            val tf = from.file + df
            val tr = from.rank + dr
            if (tf in 0..7 && tr in 0..7) {
                val destPiece = state.board[tf][tr]
                if (destPiece == null || destPiece.color != color) {
                    moves.add(Move(from, Square(tf, tr)))
                }
            }
        }
    }

    private fun generateRayMoves(state: BoardState, from: Square, color: ChessColor, moves: MutableList<Move>, directions: Array<Pair<Int, Int>>) {
        for ((df, dr) in directions) {
            var tf = from.file + df
            var tr = from.rank + dr
            while (tf in 0..7 && tr in 0..7) {
                val destPiece = state.board[tf][tr]
                if (destPiece == null) {
                    moves.add(Move(from, Square(tf, tr)))
                } else {
                    if (destPiece.color != color) {
                        moves.add(Move(from, Square(tf, tr)))
                    }
                    break
                }
                tf += df
                tr += dr
            }
        }
    }

    private fun generateKingMoves(state: BoardState, from: Square, color: ChessColor, moves: MutableList<Move>) {
        val offsets = arrayOf(-1 to -1, -1 to 0, -1 to 1, 0 to -1, 0 to 1, 1 to -1, 1 to 0, 1 to 1)
        for ((df, dr) in offsets) {
            val tf = from.file + df
            val tr = from.rank + dr
            if (tf in 0..7 && tr in 0..7) {
                val destPiece = state.board[tf][tr]
                if (destPiece == null || destPiece.color != color) {
                    moves.add(Move(from, Square(tf, tr)))
                }
            }
        }

        // Castling
        val enemyColor = color.opposite
        if (!isSquareAttacked(state, from, enemyColor)) {
            if (color == ChessColor.WHITE && from == Square(4, 0)) {
                if (state.castlingK && state.board[5][0] == null && state.board[6][0] == null) {
                    if (!isSquareAttacked(state, Square(5, 0), enemyColor) && !isSquareAttacked(state, Square(6, 0), enemyColor)) {
                        moves.add(Move(from, Square(6, 0), isCastling = true))
                    }
                }
                if (state.castlingQ && state.board[1][0] == null && state.board[2][0] == null && state.board[3][0] == null) {
                    if (!isSquareAttacked(state, Square(2, 0), enemyColor) && !isSquareAttacked(state, Square(3, 0), enemyColor)) {
                        moves.add(Move(from, Square(2, 0), isCastling = true))
                    }
                }
            } else if (color == ChessColor.BLACK && from == Square(4, 7)) {
                if (state.castlingk && state.board[5][7] == null && state.board[6][7] == null) {
                    if (!isSquareAttacked(state, Square(5, 7), enemyColor) && !isSquareAttacked(state, Square(6, 7), enemyColor)) {
                        moves.add(Move(from, Square(6, 7), isCastling = true))
                    }
                }
                if (state.castlingq && state.board[1][7] == null && state.board[2][7] == null && state.board[3][7] == null) {
                    if (!isSquareAttacked(state, Square(2, 7), enemyColor) && !isSquareAttacked(state, Square(3, 7), enemyColor)) {
                        moves.add(Move(from, Square(2, 7), isCastling = true))
                    }
                }
            }
        }
    }

    fun isSquareAttacked(state: BoardState, square: Square, byColor: ChessColor): Boolean {
        // Attacked by Pawns
        val pawnDir = if (byColor == ChessColor.WHITE) 1 else -1
        val attackerPawnRank = square.rank - pawnDir
        if (attackerPawnRank in 0..7) {
            for (df in arrayOf(-1, 1)) {
                val tf = square.file + df
                if (tf in 0..7) {
                    val p = state.board[tf][attackerPawnRank]
                    if (p != null && p.color == byColor && p.type == PieceType.PAWN) return true
                }
            }
        }

        // Attacked by Knights
        val knightOffsets = arrayOf(-2 to -1, -2 to 1, -1 to -2, -1 to 2, 1 to -2, 1 to 2, 2 to -1, 2 to 1)
        for ((df, dr) in knightOffsets) {
            val tf = square.file + df
            val tr = square.rank + dr
            if (tf in 0..7 && tr in 0..7) {
                val p = state.board[tf][tr]
                if (p != null && p.color == byColor && p.type == PieceType.KNIGHT) return true
            }
        }

        // Attacked by King
        val kingOffsets = arrayOf(-1 to -1, -1 to 0, -1 to 1, 0 to -1, 0 to 1, 1 to -1, 1 to 0, 1 to 1)
        for ((df, dr) in kingOffsets) {
            val tf = square.file + df
            val tr = square.rank + dr
            if (tf in 0..7 && tr in 0..7) {
                val p = state.board[tf][tr]
                if (p != null && p.color == byColor && p.type == PieceType.KING) return true
            }
        }

        // Attacked by Rays (Rook/Queen or Bishop/Queen)
        val straight = arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
        for ((df, dr) in straight) {
            var tf = square.file + df
            var tr = square.rank + dr
            while (tf in 0..7 && tr in 0..7) {
                val p = state.board[tf][tr]
                if (p != null) {
                    if (p.color == byColor && (p.type == PieceType.ROOK || p.type == PieceType.QUEEN)) return true
                    break
                }
                tf += df
                tr += dr
            }
        }

        val diagonal = arrayOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)
        for ((df, dr) in diagonal) {
            var tf = square.file + df
            var tr = square.rank + dr
            while (tf in 0..7 && tr in 0..7) {
                val p = state.board[tf][tr]
                if (p != null) {
                    if (p.color == byColor && (p.type == PieceType.BISHOP || p.type == PieceType.QUEEN)) return true
                    break
                }
                tf += df
                tr += dr
            }
        }

        return false
    }

    fun isInCheck(state: BoardState, color: ChessColor): Boolean {
        // Find king of color
        var kingSquare: Square? = null
        for (f in 0..7) {
            for (r in 0..7) {
                val p = state.board[f][r]
                if (p != null && p.color == color && p.type == PieceType.KING) {
                    kingSquare = Square(f, r)
                    break
                }
            }
        }
        if (kingSquare == null) return false
        return isSquareAttacked(state, kingSquare, color.opposite)
    }

    fun isCheckmate(state: BoardState): Boolean {
        return isInCheck(state, state.sideToMove) && generateLegalMoves(state).isEmpty()
    }

    fun isStalemate(state: BoardState): Boolean {
        return !isInCheck(state, state.sideToMove) && generateLegalMoves(state).isEmpty()
    }

    fun applyMove(state: BoardState, move: Move): BoardState {
        val newBoard = state.copyBoard()
        val movingPiece = newBoard[move.from.file][move.from.rank] ?: return state
        val isPawn = movingPiece.type == PieceType.PAWN
        val isCapture = newBoard[move.to.file][move.to.rank] != null || move.isEnPassant

        newBoard[move.from.file][move.from.rank] = null

        // Handle promotion
        val finalPiece = if (move.promotion != null) Piece(movingPiece.color, move.promotion) else movingPiece
        newBoard[move.to.file][move.to.rank] = finalPiece

        // Handle En Passant capture
        if (move.isEnPassant) {
            val epPawnRank = if (movingPiece.color == ChessColor.WHITE) move.to.rank - 1 else move.to.rank + 1
            newBoard[move.to.file][epPawnRank] = null
        }

        // Handle Castling rook move
        if (move.isCastling) {
            if (move.to == Square(6, 0)) { // White O-O
                newBoard[7][0] = null
                newBoard[5][0] = Piece(ChessColor.WHITE, PieceType.ROOK)
            } else if (move.to == Square(2, 0)) { // White O-O-O
                newBoard[0][0] = null
                newBoard[3][0] = Piece(ChessColor.WHITE, PieceType.ROOK)
            } else if (move.to == Square(6, 7)) { // Black O-O
                newBoard[7][7] = null
                newBoard[5][7] = Piece(ChessColor.BLACK, PieceType.ROOK)
            } else if (move.to == Square(2, 7)) { // Black O-O-O
                newBoard[0][7] = null
                newBoard[3][7] = Piece(ChessColor.BLACK, PieceType.ROOK)
            }
        }

        // En passant target for next turn
        val newEpTarget = if (isPawn && Math.abs(move.to.rank - move.from.rank) == 2) {
            Square(move.from.file, (move.from.rank + move.to.rank) / 2)
        } else null

        // Update castling rights
        var cK = state.castlingK
        var cQ = state.castlingQ
        var ck = state.castlingk
        var cq = state.castlingq

        if (movingPiece.type == PieceType.KING) {
            if (movingPiece.color == ChessColor.WHITE) { cK = false; cQ = false }
            else { ck = false; cq = false }
        }
        if (move.from == Square(7, 0) || move.to == Square(7, 0)) cK = false
        if (move.from == Square(0, 0) || move.to == Square(0, 0)) cQ = false
        if (move.from == Square(7, 7) || move.to == Square(7, 7)) ck = false
        if (move.from == Square(0, 7) || move.to == Square(0, 7)) cq = false

        val nextSide = state.sideToMove.opposite
        val halfClock = if (isPawn || isCapture) 0 else state.halfMoveClock + 1
        val fullMove = if (state.sideToMove == ChessColor.BLACK) state.fullMoveNumber + 1 else state.fullMoveNumber

        return BoardState(
            board = newBoard,
            sideToMove = nextSide,
            castlingK = cK,
            castlingQ = cQ,
            castlingk = ck,
            castlingq = cq,
            enPassantTarget = newEpTarget,
            halfMoveClock = halfClock,
            fullMoveNumber = fullMove
        )
    }

    fun moveToSan(state: BoardState, move: Move): String {
        val movingPiece = state.pieceAt(move.from) ?: return move.uci
        val isCapture = state.pieceAt(move.to) != null || move.isEnPassant

        val nextState = applyMove(state, move)
        val isCheck = isInCheck(nextState, nextState.sideToMove)
        val isMate = isCheckmate(nextState)
        val suffix = if (isMate) "#" else if (isCheck) "+" else ""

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

        // Disambiguation
        val legals = generateLegalMoves(state).filter {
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

    fun sanToMove(state: BoardState, san: String): Move? {
        val cleanSan = san.trim()
            .replace("0-0-0", "O-O-O")
            .replace("0-0", "O-O")
            .replace("+", "").replace("#", "").replace("?", "").replace("!", "")
        val legals = generateLegalMoves(state)

        for (m in legals) {
            val generatedSan = moveToSan(state, m).replace("+", "").replace("#", "")
            if (generatedSan == cleanSan) return m
        }

        // Fallback for UCI or flexible match
        for (m in legals) {
            if (m.uci == cleanSan.lowercase()) return m
        }

        return null
    }

    fun uciToMove(state: BoardState, uci: String): Move? {
        val clean = uci.trim().lowercase()
        if (clean.length < 4) return null

        val from = Square.parse(clean.substring(0, 2)) ?: return null
        val to = Square.parse(clean.substring(2, 4)) ?: return null
        val promChar = if (clean.length >= 5) clean[4] else null
        val promType = promChar?.let { Piece.fromChar(it)?.type }

        val legals = generateLegalMoves(state)
        return legals.firstOrNull {
            it.from == from && it.to == to && (promType == null || it.promotion == promType)
        }
    }

    fun parsePgn(pgnText: String): ParsedPgn {
        val headers = mutableMapOf<String, String>()
        val headerRegex = Regex("\\[(\\w+)\\s+\"([^\"]*)\"\\]")

        headerRegex.findAll(pgnText).forEach { m ->
            headers[m.groupValues[1]] = m.groupValues[2]
        }

        // Strip headers
        var moveText = pgnText.replace(headerRegex, "")
        // Strip comments {...}
        moveText = moveText.replace(Regex("\\{[^}]*\\}"), "")
        // Strip NAG tokens e.g. $1, $14
        moveText = moveText.replace(Regex("\\$\\d+"), " ")
        // Recursively strip nested variations (...)
        var prev: String
        do {
            prev = moveText
            moveText = moveText.replace(Regex("\\([^()]*\\)"), "")
        } while (moveText != prev)
        // Strip move numbers e.g. 1. 2. 1...
        moveText = moveText.replace(Regex("\\d+\\.+"), " ")

        val tokens = moveText.split(Regex("\\s+")).map { it.trim() }.filter {
            it.isNotBlank() && it != "1-0" && it != "0-1" && it != "1/2-1/2" && it != "*"
        }

        var currentState = if (headers.containsKey("FEN")) parseFen(headers["FEN"]!!) else initialBoard()
        val moveRecords = mutableListOf<MoveRecord>()

        for (token in tokens) {
            val move = sanToMove(currentState, token)
            if (move == null) {
                Log.d("CampfireChess", "Unparsable PGN token: '$token' in FEN: '${toFen(currentState)}'")
                break
            }
            val san = moveToSan(currentState, move)
            val fenBefore = toFen(currentState)
            val nextState = applyMove(currentState, move)
            val fenAfter = toFen(nextState)

            moveRecords.add(MoveRecord(move, san, fenBefore, fenAfter))
            currentState = nextState
        }

        return ParsedPgn(headers, moveRecords, currentState)
    }

    fun exportPgn(headers: Map<String, String>, moveRecords: List<MoveRecord>): String {
        val sb = StringBuilder()
        val defaultHeaders = mapOf(
            "Event" to "Campfire Offline Chess",
            "Site" to "On-Device",
            "Date" to "2026.??.??",
            "White" to "Player 1",
            "Black" to "Player 2",
            "Result" to "*"
        ) + headers

        for ((k, v) in defaultHeaders) {
            sb.append("[$k \"$v\"]\n")
        }
        sb.append("\n")

        var turn = 1
        for (i in moveRecords.indices) {
            if (i % 2 == 0) {
                sb.append("$turn. ")
            }
            sb.append(moveRecords[i].san).append(" ")
            if (i % 2 == 1) turn++
        }

        sb.append(headers["Result"] ?: "*")
        return sb.toString().trim()
    }
}
