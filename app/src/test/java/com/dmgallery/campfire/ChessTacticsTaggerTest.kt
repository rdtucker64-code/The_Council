package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test

class ChessTacticsTaggerTest {

    @Test
    fun testMaterialLossDetector() {
        val board = ChessRulesEngine.initialBoard()
        val movePlayed = Move(Square.parse("e2")!!, Square.parse("e4")!!)
        val refutationPv = listOf(
            Move(Square.parse("d7")!!, Square.parse("d5")!!),
            Move(Square.parse("d5")!!, Square.parse("e4")!!)
        )

        val tags = ChessTacticsTagger.tagTactics(board, movePlayed, refutationPv)
        assertTrue(tags.contains("MATERIAL_LOST"))
        assertTrue(tags.contains("LOST_VALUE_1"))
    }

    @Test
    fun testExposedKingDetector() {
        val fen = "rnbqkbnr/pppp1ppp/8/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R b KQkq - 1 2"
        val board = ChessRulesEngine.parseFen(fen)
        val movePlayed = Move(Square.parse("f7")!!, Square.parse("f6")!!)
        val refutationPv = listOf(
            Move(Square.parse("d1")!!, Square.parse("h5")!!)
        )

        val tags = ChessTacticsTagger.tagTactics(board, movePlayed, refutationPv)
        assertTrue(tags.contains("EXPOSES_KING_TO_CHECK"))
    }

    @Test
    fun testMateDetector() {
        val fen = "r5k1/5ppp/8/8/8/8/5PPP/1R4K1 b - - 0 1"
        val board = ChessRulesEngine.parseFen(fen)
        val movePlayed = Move(Square.parse("a8")!!, Square.parse("a1")!!)
        val refutationPv = listOf(
            Move(Square.parse("b1")!!, Square.parse("b8")!!)
        )

        val tags = ChessTacticsTagger.tagTactics(board, movePlayed, refutationPv)
        assertTrue(tags.any { it.startsWith("ALLOWS_MATE_IN_") })
    }

    @Test
    fun testHangingPieceDetector() {
        val fen = "rnbqkbnr/pppp1ppp/8/3p4/4N3/8/PPPPPPPP/RNBQKB1R w KQkq - 0 3"
        val board = ChessRulesEngine.parseFen(fen)
        val movePlayed = Move(Square.parse("a2")!!, Square.parse("a3")!!)
        val refutationPv = listOf(
            Move(Square.parse("d5")!!, Square.parse("e4")!!)
        )

        val tags = ChessTacticsTagger.tagTactics(board, movePlayed, refutationPv)
        assertTrue(tags.contains("HANGING_PIECE"))
    }

    @Test
    fun testTrappedPieceDetector() {
        // Position where Knight moves to a8, opponent plays b2b4 then captures on a8
        val fen = "N1bk4/8/8/8/8/8/8/4K3 w - - 0 1"
        val board = ChessRulesEngine.parseFen(fen)
        val movePlayed = Move(Square.parse("a8")!!, Square.parse("b6")!!)
        val refutationPv = listOf(
            Move(Square.parse("c8")!!, Square.parse("b7")!!), // opp blocks/prepares capture
            Move(Square.parse("b7")!!, Square.parse("b6")!!)  // delayed capture of knight on b6
        )

        val tags = ChessTacticsTagger.tagTactics(board, movePlayed, refutationPv)
        assertTrue(tags.any { it.startsWith("TRAPPED_PIECE:knight:") })
    }
}
