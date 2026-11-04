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

    @Test
    fun testPlyToTrainerStateMapping() {
        // 1. Opening User-White
        val cowWhite = ChessSeedData.SEED_OPENINGS.first { it.id == "cow_white" }
        val openingWhiteState = ChessOpeningsTrainer.startOpeningDrill(cowWhite, OpeningMode.DRILL)
        val whiteBookSize = openingWhiteState.bookMoves.size
        for (ply in 0..whiteBookSize) {
            val synced = ChessOpeningsTrainer.syncToPly(openingWhiteState, ply)
            assertEquals(ply, synced.currentMoveIndex)
            assertEquals(ply >= whiteBookSize, synced.isCompleted)
            if (!synced.isCompleted) {
                assertEquals(ply % 2 == 0, synced.isUserTurn)
            }
        }

        // 2. Opening User-Black
        val cowBlack = ChessSeedData.SEED_OPENINGS.first { it.id == "cow_black" }
        val openingBlackState = ChessOpeningsTrainer.startOpeningDrill(cowBlack, OpeningMode.DRILL)
        val blackBookSize = openingBlackState.bookMoves.size
        for (ply in 0..blackBookSize) {
            val synced = ChessOpeningsTrainer.syncToPly(openingBlackState, ply)
            assertEquals(ply, synced.currentMoveIndex)
            assertEquals(ply >= blackBookSize, synced.isCompleted)
            if (!synced.isCompleted) {
                assertEquals(ply % 2 == 1, synced.isUserTurn)
            }
        }

        // 3. Puzzle Lichess setup move
        val lichessPuzzle = ChessSeedData.SEED_PUZZLES.first { it.sourceGameId == null && it.solutionMovesUci.trim().split(Regex("\\s+")).size > 1 }
        val puzzleSetupState = ChessTacticsTrainer.startPuzzle(lichessPuzzle)
        val setupSolSize = puzzleSetupState.solutionMovesUci.size
        val setupFullSize = setupSolSize + 1 // setup move is ply 1
        for (ply in 0..setupFullSize) {
            val synced = ChessTacticsTrainer.syncToPly(puzzleSetupState, ply)
            val expectedSolIndex = (ply - 1).coerceIn(0, setupSolSize)
            assertEquals(expectedSolIndex, synced.currentSolutionIndex)
            assertEquals(expectedSolIndex >= setupSolSize, synced.isSolved)
        }

        // 4. Puzzle already user to move (blunder puzzle)
        val blunderPuzzle = ChessPuzzleEntity(
            id = "blunder_test",
            fen = "6k1/5ppp/8/8/8/8/5PPP/1R4K1 w - - 0 1",
            solutionMovesUci = "b1b8",
            rating = 1200,
            themes = "My Blunders, Mate in 1",
            sourceGameId = "game_123"
        )
        val puzzleBlunderState = ChessTacticsTrainer.startPuzzle(blunderPuzzle)
        val blunderSolSize = puzzleBlunderState.solutionMovesUci.size
        for (ply in 0..blunderSolSize) {
            val synced = ChessTacticsTrainer.syncToPly(puzzleBlunderState, ply)
            val expectedSolIndex = ply.coerceIn(0, blunderSolSize)
            assertEquals(expectedSolIndex, synced.currentSolutionIndex)
            assertEquals(expectedSolIndex >= blunderSolSize, synced.isSolved)
        }
    }
}
