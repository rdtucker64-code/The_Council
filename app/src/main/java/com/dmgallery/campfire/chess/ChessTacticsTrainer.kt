package com.dmgallery.campfire

data class ActivePuzzleState(
    val puzzle: ChessPuzzleEntity,
    val boardState: BoardState,
    val currentSolutionIndex: Int = 0,
    val solutionMovesUci: List<String> = emptyList(),
    val isUserTurn: Boolean = true,
    val userColor: ChessColor = ChessColor.WHITE,
    val isSolved: Boolean = false,
    val isFailed: Boolean = false,
    val hintSquare: Square? = null,
    val lastMove: Move? = null,
    val feedbackMessage: String = "",
    val initialBoardState: BoardState? = null,
    val setupMove: Move? = null
)

object ChessTacticsTrainer {

    fun syncToPly(state: ActivePuzzleState, ply: Int): ActivePuzzleState {
        val setupMove = state.setupMove
        val startPlyOffset = if (setupMove != null) 1 else 0
        val fullSequence = if (setupMove != null) listOf(setupMove.uci) + state.solutionMovesUci else state.solutionMovesUci
        val baseBoard = state.initialBoardState ?: ChessRulesEngine.parseFen(state.puzzle.fen)

        val clampedPly = ply.coerceIn(0, fullSequence.size)
        var currBoard = baseBoard
        var lastAppliedMove: Move? = null
        for (i in 0 until clampedPly) {
            val uci = fullSequence[i]
            val m = ChessRulesEngine.uciToMove(currBoard, uci)
            if (m != null) {
                currBoard = ChessRulesEngine.applyMove(currBoard, m)
                lastAppliedMove = m
            }
        }

        val solIndex = (clampedPly - startPlyOffset).coerceIn(0, state.solutionMovesUci.size)
        val isSolved = solIndex >= state.solutionMovesUci.size
        val isUserTurn = if (isSolved) false else if (clampedPly < startPlyOffset) false else ((clampedPly - startPlyOffset) % 2 == 0)

        val msg = when {
            isSolved -> "🎉 Correct! Puzzle Solved!"
            clampedPly == 0 && startPlyOffset > 0 -> "Opponent's move..."
            else -> "Your turn — find the best move for ${state.userColor.name.lowercase().replaceFirstChar { it.titlecase() }}!"
        }

        return state.copy(
            boardState = currBoard,
            currentSolutionIndex = solIndex,
            isSolved = isSolved,
            isFailed = if (isSolved) false else state.isFailed,
            isUserTurn = isUserTurn,
            lastMove = lastAppliedMove ?: setupMove,
            feedbackMessage = msg
        )
    }

    fun startPuzzle(puzzle: ChessPuzzleEntity): ActivePuzzleState {
        val rawMoves = puzzle.solutionMovesUci.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val isBlunder = puzzle.sourceGameId != null
        val startBoard = ChessRulesEngine.parseFen(puzzle.fen)

        if (isBlunder || rawMoves.size <= 1) {
            // "My Blunders" or 1-move puzzle: FEN is already right before user's turn
            val userColor = startBoard.sideToMove
            return ActivePuzzleState(
                puzzle = puzzle,
                boardState = startBoard,
                currentSolutionIndex = 0,
                solutionMovesUci = rawMoves,
                isUserTurn = true,
                userColor = userColor,
                lastMove = null,
                feedbackMessage = "Find the winning move for ${userColor.name.lowercase().replaceFirstChar { it.titlecase() }}!",
                initialBoardState = startBoard,
                setupMove = null
            )
        } else {
            // Lichess format: 1st move is opponent's blunder
            val oppMoveUci = rawMoves.firstOrNull()
            val oppMove = oppMoveUci?.let { ChessRulesEngine.uciToMove(startBoard, it) }
            val boardAfterOpp = oppMove?.let { ChessRulesEngine.applyMove(startBoard, it) }

            return if (
                boardAfterOpp != null &&
                !ChessRulesEngine.isCheckmate(boardAfterOpp) &&
                ChessRulesEngine.generateLegalMoves(boardAfterOpp).isNotEmpty()
            ) {
                val userColor = boardAfterOpp.sideToMove
                val solutionRemaining = rawMoves.subList(1, rawMoves.size)
                ActivePuzzleState(
                    puzzle = puzzle,
                    boardState = boardAfterOpp,
                    currentSolutionIndex = 0,
                    solutionMovesUci = solutionRemaining,
                    isUserTurn = true,
                    userColor = userColor,
                    lastMove = oppMove,
                    feedbackMessage = "Your turn — find the best move for ${userColor.name.lowercase().replaceFirstChar { it.titlecase() }}!",
                    initialBoardState = startBoard,
                    setupMove = oppMove
                )
            } else {
                // Fallback if puzzle FEN is already user-to-move
                val userColor = startBoard.sideToMove
                ActivePuzzleState(
                    puzzle = puzzle,
                    boardState = startBoard,
                    currentSolutionIndex = 0,
                    solutionMovesUci = rawMoves,
                    isUserTurn = true,
                    userColor = userColor,
                    lastMove = null,
                    feedbackMessage = "Your turn — find the best move for ${userColor.name.lowercase().replaceFirstChar { it.titlecase() }}!",
                    initialBoardState = startBoard,
                    setupMove = null
                )
            }
        }
    }

    fun handleUserMove(
        state: ActivePuzzleState,
        move: Move
    ): ActivePuzzleState {
        if (!state.isUserTurn || state.isSolved) return state

        val expectedUci = state.solutionMovesUci.getOrNull(state.currentSolutionIndex)
        val nextBoard = ChessRulesEngine.applyMove(state.boardState, move)
        val isCorrect = (move.uci == expectedUci) ||
                (ChessRulesEngine.moveToSan(state.boardState, move) == expectedUci) ||
                ChessRulesEngine.isCheckmate(nextBoard)

        if (isCorrect) {
            val nextIndex = state.currentSolutionIndex + 1

            if (nextIndex >= state.solutionMovesUci.size || ChessRulesEngine.isCheckmate(nextBoard)) {
                // Solved!
                return state.copy(
                    boardState = nextBoard,
                    currentSolutionIndex = state.solutionMovesUci.size,
                    isSolved = true,
                    isFailed = false,
                    isUserTurn = false,
                    hintSquare = null,
                    lastMove = move,
                    feedbackMessage = "🎉 Correct! Puzzle Solved!"
                )
            } else {
                // Opponent's turn response
                val oppMoveUci = state.solutionMovesUci[nextIndex]
                val oppMove = ChessRulesEngine.uciToMove(nextBoard, oppMoveUci)
                val boardAfterOpp = if (oppMove != null) ChessRulesEngine.applyMove(nextBoard, oppMove) else nextBoard
                val nextNextIndex = nextIndex + 1

                val isNowComplete = nextNextIndex >= state.solutionMovesUci.size

                return state.copy(
                    boardState = boardAfterOpp,
                    currentSolutionIndex = nextNextIndex,
                    isSolved = isNowComplete,
                    isFailed = false,
                    isUserTurn = !isNowComplete,
                    hintSquare = null,
                    lastMove = oppMove ?: move,
                    feedbackMessage = if (isNowComplete) "🎉 Correct! Puzzle Solved!" else "Good move! Keep going..."
                )
            }
        } else {
            return state.copy(
                isFailed = true,
                feedbackMessage = "❌ Incorrect move. Try again or use Hint."
            )
        }
    }

    fun parseLichessCsvStream(
        inputStream: java.io.InputStream,
        minRating: Int = 500,
        maxRating: Int = 2500
    ): Sequence<ChessPuzzleEntity> {
        val reader = inputStream.bufferedReader()
        return reader.lineSequence()
            .drop(1)
            .mapNotNull { line ->
                if (line.isBlank()) return@mapNotNull null
                val tokens = line.split(",")
                if (tokens.size >= 4 && tokens[0] != "PuzzleId") {
                    val id = tokens[0].trim()
                    val fen = tokens[1].trim()
                    val moves = tokens[2].trim()
                    val rating = tokens[3].trim().toIntOrNull() ?: 1200
                    val themes = if (tokens.size >= 8 && tokens[7].isNotBlank()) tokens[7].trim() else "Lichess"

                    if (rating in minRating..maxRating && fen.isNotBlank() && moves.isNotBlank()) {
                        ChessPuzzleEntity(
                            id = id,
                            fen = fen,
                            solutionMovesUci = moves,
                            rating = rating,
                            themes = themes,
                            sourceGameId = null
                        )
                    } else null
                } else null
            }
    }

    fun parseLichessCsv(csvText: String, minRating: Int = 500, maxRating: Int = 2500): List<ChessPuzzleEntity> {
        val lines = csvText.lines()
        if (lines.isEmpty()) return emptyList()

        val list = mutableListOf<ChessPuzzleEntity>()
        for (line in lines) {
            val tokens = line.split(",")
            if (tokens.size >= 4 && tokens[0].trim() != "PuzzleId") {
                val id = tokens[0].trim()
                val fen = tokens[1].trim()
                val moves = tokens[2].trim()
                val rating = tokens[3].trim().toIntOrNull() ?: 1200
                val themes = if (tokens.size >= 8 && tokens[7].isNotBlank()) tokens[7].trim() else "Lichess"

                if (rating in minRating..maxRating && fen.isNotBlank() && moves.isNotBlank()) {
                    list.add(
                        ChessPuzzleEntity(
                            id = id,
                            fen = fen,
                            solutionMovesUci = moves,
                            rating = rating,
                            themes = themes,
                            sourceGameId = null
                        )
                    )
                }
            }
        }
        return list
    }
}
