package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test

class ChessRulesEngineTest {

    @Test
    fun testInitialBoardFenParsing() {
        val board = ChessRulesEngine.initialBoard()
        assertEquals(ChessColor.WHITE, board.sideToMove)
        assertEquals("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", ChessRulesEngine.toFen(board))

        val whiteKing = board.pieceAt(Square(4, 0))
        assertNotNull(whiteKing)
        assertEquals(PieceType.KING, whiteKing?.type)
        assertEquals(ChessColor.WHITE, whiteKing?.color)

        val blackQueen = board.pieceAt(Square(3, 7))
        assertNotNull(blackQueen)
        assertEquals(PieceType.QUEEN, blackQueen?.type)
        assertEquals(ChessColor.BLACK, blackQueen?.color)
    }

    @Test
    fun testLegalMovesInitialPosition() {
        val board = ChessRulesEngine.initialBoard()
        val legals = ChessRulesEngine.generateLegalMoves(board)
        // In starting position, White has 20 legal moves (16 pawn pushes + 4 knight moves)
        assertEquals(20, legals.size)
    }

    @Test
    fun testApplyMoveAndSanGeneration() {
        var board = ChessRulesEngine.initialBoard()
        val moveE4 = ChessRulesEngine.sanToMove(board, "e4")
        assertNotNull(moveE4)
        assertEquals("e4", ChessRulesEngine.moveToSan(board, moveE4!!))

        board = ChessRulesEngine.applyMove(board, moveE4)
        assertEquals(ChessColor.BLACK, board.sideToMove)
        assertEquals(Square(4, 2), board.enPassantTarget) // e3 for EP

        val moveE5 = ChessRulesEngine.sanToMove(board, "e5")
        assertNotNull(moveE5)
        board = ChessRulesEngine.applyMove(board, moveE5!!)

        val moveNf3 = ChessRulesEngine.sanToMove(board, "Nf3")
        assertNotNull(moveNf3)
        assertEquals("Nf3", ChessRulesEngine.moveToSan(board, moveNf3!!))
    }

    @Test
    fun testFoolMateCheckmateDetection() {
        var board = ChessRulesEngine.initialBoard()
        // 1. f3 e5 2. g4 Qh4#
        board = ChessRulesEngine.applyMove(board, ChessRulesEngine.sanToMove(board, "f3")!!)
        board = ChessRulesEngine.applyMove(board, ChessRulesEngine.sanToMove(board, "e5")!!)
        board = ChessRulesEngine.applyMove(board, ChessRulesEngine.sanToMove(board, "g4")!!)
        board = ChessRulesEngine.applyMove(board, ChessRulesEngine.sanToMove(board, "Qh4")!!)

        assertTrue(ChessRulesEngine.isInCheck(board, ChessColor.WHITE))
        assertTrue(ChessRulesEngine.isCheckmate(board))
        assertEquals(0, ChessRulesEngine.generateLegalMoves(board).size)
    }

    @Test
    fun testPgnParsingAndExport() {
        val samplePgn = """
            [Event "Test Game"]
            [Site "Local"]
            [White "Alice"]
            [Black "Bob"]
            [Result "1-0"]

            1. e4 e5 2. Nf3 Nc6 3. Bb5 a6 1-0
        """.trimIndent()

        val parsed = ChessRulesEngine.parsePgn(samplePgn)
        assertEquals("Alice", parsed.headers["White"])
        assertEquals("Bob", parsed.headers["Black"])
        assertEquals(6, parsed.moves.size)
        assertEquals("e4", parsed.moves[0].san)
        assertEquals("e5", parsed.moves[1].san)
        assertEquals("Nf3", parsed.moves[2].san)
        assertEquals("Nc6", parsed.moves[3].san)
        assertEquals("Bb5", parsed.moves[4].san)
        assertEquals("a6", parsed.moves[5].san)

        val exported = ChessRulesEngine.exportPgn(parsed.headers, parsed.moves)
        assertTrue(exported.contains("1. e4 e5 2. Nf3 Nc6 3. Bb5 a6"))
    }

    @Test
    fun testPgnParsingNagsAndNestedVariations() {
        val pgnWithNagsAndNested = """
            [Event "NAG and Nested Test"]
            1. d4 $1 d5 $14 (1... Nf6 (1... e6 2. c4) 2. c4) 2. c4 e6 3. Nc3 *
        """.trimIndent()

        val parsed = ChessRulesEngine.parsePgn(pgnWithNagsAndNested)
        assertEquals(5, parsed.moves.size)
        assertEquals("d4", parsed.moves[0].san)
        assertEquals("d5", parsed.moves[1].san)
        assertEquals("c4", parsed.moves[2].san)
        assertEquals("e6", parsed.moves[3].san)
        assertEquals("Nc3", parsed.moves[4].san)
    }
}
