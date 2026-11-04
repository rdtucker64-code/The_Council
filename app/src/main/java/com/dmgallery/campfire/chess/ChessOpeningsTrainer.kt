package com.dmgallery.campfire

import java.util.UUID

enum class OpeningMode { LEARN, DRILL }

data class ActiveOpeningState(
    val opening: ChessOpeningEntity,
    val boardState: BoardState,
    val moveHistory: List<MoveRecord> = emptyList(),
    val bookMoves: List<Move> = emptyList(),
    val currentMoveIndex: Int = 0,
    val mode: OpeningMode = OpeningMode.DRILL,
    val isUserTurn: Boolean = true,
    val userColor: ChessColor = ChessColor.WHITE,
    val isCompleted: Boolean = false,
    val mistakesInCurrenSession: Int = 0,
    val feedbackMessage: String = "",
    val showHintArrow: Boolean = false
)

object ChessOpeningsTrainer {

    fun syncToPly(state: ActiveOpeningState, ply: Int): ActiveOpeningState {
        val clampedPly = ply.coerceIn(0, state.bookMoves.size)
        var currBoard = ChessRulesEngine.initialBoard()
        val history = mutableListOf<MoveRecord>()

        for (i in 0 until clampedPly) {
            val m = state.bookMoves[i]
            val san = ChessRulesEngine.moveToSan(currBoard, m)
            val fenBefore = ChessRulesEngine.toFen(currBoard)
            val nextBoard = ChessRulesEngine.applyMove(currBoard, m)
            val fenAfter = ChessRulesEngine.toFen(nextBoard)
            history.add(MoveRecord(m, san, fenBefore, fenAfter))
            currBoard = nextBoard
        }

        val isCompleted = clampedPly >= state.bookMoves.size
        val isUserTurn = if (isCompleted) false else {
            if (state.userColor == ChessColor.WHITE) (clampedPly % 2 == 0) else (clampedPly % 2 == 1)
        }

        val msg = when {
            isCompleted -> "🎉 Opening Complete! Great job!"
            else -> if (isUserTurn) "Your turn!" else "Opponent's turn..."
        }

        return state.copy(
            boardState = currBoard,
            moveHistory = history,
            currentMoveIndex = clampedPly,
            isCompleted = isCompleted,
            isUserTurn = isUserTurn,
            feedbackMessage = msg
        )
    }

    fun startOpeningDrill(opening: ChessOpeningEntity, mode: OpeningMode): ActiveOpeningState {
        val parsed = ChessRulesEngine.parsePgn(opening.pgnMoves)
        val bookMoves = parsed.moves.map { it.move }
        val userColor = if (opening.userColor.equals("WHITE", ignoreCase = true)) ChessColor.WHITE else ChessColor.BLACK

        val startBoard = ChessRulesEngine.initialBoard()
        val isUserFirst = (userColor == ChessColor.WHITE)

        if (isUserFirst) {
            return ActiveOpeningState(
                opening = opening,
                boardState = startBoard,
                moveHistory = emptyList(),
                bookMoves = bookMoves,
                currentMoveIndex = 0,
                mode = mode,
                isUserTurn = true,
                userColor = userColor,
                feedbackMessage = if (mode == OpeningMode.LEARN) "Learn Mode: Follow the green arrow." else "Drill Mode: Play the book move for White."
            )
        } else {
            // White plays first (opponent's move)
            val oppMove = bookMoves.firstOrNull()
            val boardAfterOpp = if (oppMove != null) ChessRulesEngine.applyMove(startBoard, oppMove) else startBoard
            val san = if (oppMove != null) ChessRulesEngine.moveToSan(startBoard, oppMove) else ""
            val fenBefore = ChessRulesEngine.toFen(startBoard)
            val fenAfter = ChessRulesEngine.toFen(boardAfterOpp)
            val rec = oppMove?.let { MoveRecord(it, san, fenBefore, fenAfter) }

            return ActiveOpeningState(
                opening = opening,
                boardState = boardAfterOpp,
                moveHistory = listOfNotNull(rec),
                bookMoves = bookMoves,
                currentMoveIndex = 1,
                mode = mode,
                isUserTurn = true,
                userColor = userColor,
                feedbackMessage = if (mode == OpeningMode.LEARN) "Learn Mode: Follow the green arrow." else "Opponent played ${san}. Find your book move for Black."
            )
        }
    }

    fun handleUserMove(
        state: ActiveOpeningState,
        move: Move
    ): ActiveOpeningState {
        if (!state.isUserTurn || state.isCompleted) return state

        val expectedMove = state.bookMoves.getOrNull(state.currentMoveIndex) ?: return state
        val isCorrect = (move.from == expectedMove.from && move.to == expectedMove.to)

        if (isCorrect) {
            val san = ChessRulesEngine.moveToSan(state.boardState, move)
            val fenBefore = ChessRulesEngine.toFen(state.boardState)
            val nextBoard = ChessRulesEngine.applyMove(state.boardState, move)
            val fenAfter = ChessRulesEngine.toFen(nextBoard)
            val rec = MoveRecord(move, san, fenBefore, fenAfter)

            val updatedHistory = state.moveHistory + rec
            val nextIndex = state.currentMoveIndex + 1

            if (nextIndex >= state.bookMoves.size) {
                // Opening complete!
                return state.copy(
                    boardState = nextBoard,
                    moveHistory = updatedHistory,
                    currentMoveIndex = nextIndex,
                    isCompleted = true,
                    isUserTurn = false,
                    feedbackMessage = "🎉 Opening Complete! Great job!"
                )
            } else {
                // Opponent's turn next
                val oppMove = state.bookMoves[nextIndex]
                val oppSan = ChessRulesEngine.moveToSan(nextBoard, oppMove)
                val oppFenBefore = ChessRulesEngine.toFen(nextBoard)
                val boardAfterOpp = ChessRulesEngine.applyMove(nextBoard, oppMove)
                val oppFenAfter = ChessRulesEngine.toFen(boardAfterOpp)
                val oppRec = MoveRecord(oppMove, oppSan, oppFenBefore, oppFenAfter)

                val historyWithOpp = updatedHistory + oppRec
                val nextNextIndex = nextIndex + 1
                val isNowComplete = (nextNextIndex >= state.bookMoves.size)

                return state.copy(
                    boardState = boardAfterOpp,
                    moveHistory = historyWithOpp,
                    currentMoveIndex = nextNextIndex,
                    isCompleted = isNowComplete,
                    isUserTurn = !isNowComplete,
                    feedbackMessage = if (isNowComplete) "🎉 Opening Complete! Great job!" else "Opponent played $oppSan. Your turn!"
                )
            }
        } else {
            val expectedSan = ChessRulesEngine.moveToSan(state.boardState, expectedMove)
            return state.copy(
                mistakesInCurrenSession = state.mistakesInCurrenSession + 1,
                feedbackMessage = "❌ Non-book move. Book move was $expectedSan."
            )
        }
    }

    fun parseLichessTsv(tsvText: String): List<ChessOpeningEntity> {
        val lines = tsvText.lines()
        if (lines.isEmpty()) return emptyList()

        val list = mutableListOf<ChessOpeningEntity>()
        for (line in lines) {
            val tokens = line.split(Regex("[\\t,]"))
            if (tokens.size >= 3) {
                val eco = tokens[0].trim()
                val name = tokens[1].trim()
                val moves = tokens[2].trim()

                if (eco.isNotBlank() && name.isNotBlank() && moves.isNotBlank()) {
                    try {
                        val parsed = ChessRulesEngine.parsePgn(moves)
                        val finalFen = ChessRulesEngine.toFen(parsed.finalState)
                        val userColor = if (parsed.moves.size % 2 != 0) "WHITE" else "BLACK"

                        list.add(
                            ChessOpeningEntity(
                                id = UUID.randomUUID().toString(),
                                eco = eco,
                                name = name,
                                pgnMoves = moves,
                                fen = finalFen,
                                userColor = userColor
                            )
                        )
                    } catch (_: Exception) {}
                }
            }
        }
        return list
    }

    fun parsePgnBook(pgnText: String): List<ChessOpeningEntity> {
        val games = pgnText.split(Regex("(?=\\[Event )"))
        if (games.isEmpty()) return emptyList()

        val list = mutableListOf<ChessOpeningEntity>()
        for (g in games) {
            val trimmed = g.trim()
            if (trimmed.isBlank()) continue
            try {
                val parsed = ChessRulesEngine.parsePgn(trimmed)
                val name = parsed.headers["Opening"] ?: parsed.headers["Event"] ?: "Imported Opening"
                val eco = parsed.headers["ECO"] ?: "B00"
                val movesText = parsed.moves.joinToString(" ") { it.san }
                val finalFen = ChessRulesEngine.toFen(parsed.finalState)
                val userColor = if (parsed.moves.size % 2 != 0) "WHITE" else "BLACK"

                if (movesText.isNotBlank()) {
                    list.add(
                        ChessOpeningEntity(
                            id = UUID.randomUUID().toString(),
                            eco = eco,
                            name = name,
                            pgnMoves = movesText,
                            fen = finalFen,
                            userColor = userColor
                        )
                    )
                }
            } catch (_: Exception) {}
        }
        return list
    }
}
