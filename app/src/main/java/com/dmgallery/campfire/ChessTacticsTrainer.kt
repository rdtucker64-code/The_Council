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
    val feedbackMessage: String = ""
)

object ChessTacticsTrainer {

    fun startPuzzle(puzzle: ChessPuzzleEntity): ActivePuzzleState {
        val rawMoves = puzzle.solutionMovesUci.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val isBlunder = puzzle.sourceGameId != null

        if (isBlunder) {
            // "My Blunders": FEN is already right before user's turn
            val board = ChessRulesEngine.parseFen(puzzle.fen)
            val userColor = board.sideToMove
            return ActivePuzzleState(
                puzzle = puzzle,
                boardState = board,
                currentSolutionIndex = 0,
                solutionMovesUci = rawMoves,
                isUserTurn = true,
                userColor = userColor,
                feedbackMessage = "Find the winning move for ${userColor.name.lowercase().replaceFirstChar { it.titlecase() }}!"
            )
        } else {
            // Lichess format: 1st move is opponent's blunder
            val startBoard = ChessRulesEngine.parseFen(puzzle.fen)
            val oppMoveUci = rawMoves.firstOrNull()
            val oppMove = oppMoveUci?.let { ChessRulesEngine.uciToMove(startBoard, it) }

            val boardAfterOpp = if (oppMove != null) ChessRulesEngine.applyMove(startBoard, oppMove) else startBoard
            val userColor = boardAfterOpp.sideToMove
            val solutionRemaining = if (rawMoves.size > 1) rawMoves.subList(1, rawMoves.size) else rawMoves

            return ActivePuzzleState(
                puzzle = puzzle,
                boardState = boardAfterOpp,
                currentSolutionIndex = 0,
                solutionMovesUci = solutionRemaining,
                isUserTurn = true,
                userColor = userColor,
                feedbackMessage = "Your turn — find the best move for ${userColor.name.lowercase().replaceFirstChar { it.titlecase() }}!"
            )
        }
    }

    fun handleUserMove(
        state: ActivePuzzleState,
        move: Move
    ): ActivePuzzleState {
        if (!state.isUserTurn || state.isSolved) return state

        val expectedUci = state.solutionMovesUci.getOrNull(state.currentSolutionIndex)
        val isCorrect = (move.uci == expectedUci) || (ChessRulesEngine.moveToSan(state.boardState, move) == expectedUci)

        if (isCorrect) {
            val nextBoard = ChessRulesEngine.applyMove(state.boardState, move)
            val nextIndex = state.currentSolutionIndex + 1

            if (nextIndex >= state.solutionMovesUci.size) {
                // Solved!
                return state.copy(
                    boardState = nextBoard,
                    currentSolutionIndex = nextIndex,
                    isSolved = true,
                    isUserTurn = false,
                    hintSquare = null,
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
                    isUserTurn = !isNowComplete,
                    hintSquare = null,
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

    fun parseLichessCsv(csvText: String, minRating: Int = 600, maxRating: Int = 1800): List<ChessPuzzleEntity> {
        val lines = csvText.lines()
        if (lines.isEmpty()) return emptyList()

        val list = mutableListOf<ChessPuzzleEntity>()
        for (line in lines) {
            val tokens = line.split(",")
            if (tokens.size >= 4 && tokens[0] != "PuzzleId") {
                val id = tokens[0].trim()
                val fen = tokens[1].trim()
                val moves = tokens[2].trim()
                val rating = tokens[3].trim().toIntOrNull() ?: 1200
                val themes = if (tokens.size >= 8) tokens[7].trim() else "Lichess"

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
