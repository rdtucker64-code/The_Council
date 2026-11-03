package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test

class ChessTrainersTest {

    @Test
    fun testChessSeedPuzzlesAndOpenings() {
        assertTrue(ChessSeedData.SEED_PUZZLES.isNotEmpty())
        assertTrue(ChessSeedData.SEED_OPENINGS.isNotEmpty())

        val cowWhite = ChessSeedData.SEED_OPENINGS.first { it.id == "cow_white" }
        assertEquals("The Cow Opening (White)", cowWhite.name)
        assertTrue(cowWhite.pgnMoves.contains("1. e3 e5 2. d3 d5"))

        val cowBlack = ChessSeedData.SEED_OPENINGS.first { it.id == "cow_black" }
        assertEquals("The Cow Opening (Black)", cowBlack.name)
        assertTrue(cowBlack.pgnMoves.contains("1. e4 e6 2. d4 d6"))
    }

    @Test
    fun testAllSeedLichessPuzzlesAreSolvable() {
        assertEquals(40, ChessSeedData.SEED_PUZZLES.size)
        for (puzzle in ChessSeedData.SEED_PUZZLES) {
            var state = ChessTacticsTrainer.startPuzzle(puzzle)
            assertNotNull("Puzzle ${puzzle.id} failed to start", state)
            assertTrue("Puzzle ${puzzle.id} should start on user turn", state.isUserTurn)
            assertFalse("Puzzle ${puzzle.id} should not start already solved", state.isSolved)
            val legalMoves = ChessRulesEngine.generateLegalMoves(state.boardState)
            assertTrue("Puzzle ${puzzle.id} must have legal moves at start", legalMoves.isNotEmpty())

            while (!state.isSolved) {
                val expectedUci = state.solutionMovesUci[state.currentSolutionIndex]
                val move = ChessRulesEngine.uciToMove(state.boardState, expectedUci)
                assertNotNull("Puzzle ${puzzle.id} expected move $expectedUci should be legal", move)
                state = ChessTacticsTrainer.handleUserMove(state, move!!)
                assertFalse("Puzzle ${puzzle.id} failed on expected move $expectedUci", state.isFailed)
            }
            assertTrue("Puzzle ${puzzle.id} should be solved", state.isSolved)
        }
    }

    @Test
    fun testTacticsTrainerMyBlunderPuzzle() {
        val blunderPuzzle = ChessPuzzleEntity(
            id = "blunder_1",
            fen = "6k1/5ppp/8/8/8/8/5PPP/1R4K1 w - - 0 1",
            solutionMovesUci = "b1b8",
            rating = 1200,
            themes = "My Blunders, Mate in 1",
            sourceGameId = "game_123"
        )
        val state = ChessTacticsTrainer.startPuzzle(blunderPuzzle)

        assertNotNull(state)
        assertEquals(ChessColor.WHITE, state.userColor)
        assertTrue(state.isUserTurn)

        val moveRb8 = ChessRulesEngine.uciToMove(state.boardState, "b1b8")
        assertNotNull(moveRb8)

        val solvedState = ChessTacticsTrainer.handleUserMove(state, moveRb8!!)
        assertTrue(solvedState.isSolved)
        assertTrue(solvedState.feedbackMessage.contains("Solved"))
    }

    @Test
    fun testOpeningsTrainerStartAndDrill() {
        val opening = ChessSeedData.SEED_OPENINGS.first { it.id == "cow_white" }
        val state = ChessOpeningsTrainer.startOpeningDrill(opening, OpeningMode.DRILL)

        assertNotNull(state)
        assertEquals(ChessColor.WHITE, state.userColor)
        assertTrue(state.isUserTurn)

        val moveE3 = ChessRulesEngine.uciToMove(state.boardState, "e2e3")
        assertNotNull(moveE3)

        val nextState = ChessOpeningsTrainer.handleUserMove(state, moveE3!!)
        assertFalse(nextState.isCompleted)
        assertEquals(2, nextState.currentMoveIndex)
    }
}
