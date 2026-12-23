package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test

class ChessVariantsTest {

    @Test
    fun testAntichessMandatoryCaptureAndKingPromotion() {
        // White pawn on e4, Black pawn on d5 -> White MUST capture exd5!
        val board = ChessRulesEngine.parseFen("rnbqkbnr/ppp1pppp/8/3p4/4P3/8/PPPP1PPP/RNBQKBNR w - - 0 2")
        val legals = ChessVariantRules.generateLegalMoves(board, ChessVariant.ANTICHESS)
        assertEquals(1, legals.size)
        assertEquals("e4d5", legals.first().uci)

        // Pawn on 7th rank can promote to King in Antichess
        val promBoard = ChessRulesEngine.parseFen("8/4P3/8/8/8/8/4p3/8 w - - 0 1")
        val promMoves = ChessVariantRules.generateLegalMoves(promBoard, ChessVariant.ANTICHESS)
        assertTrue(promMoves.any { it.promotion == PieceType.KING })
        assertEquals(5, promMoves.size)
    }

    @Test
    fun testAntichessWinWhenNoPiecesOrStalemate() {
        // White has no pieces left -> White wins!
        val noPieces = ChessRulesEngine.parseFen("4k3/8/8/8/8/8/8/8 w - - 0 1")
        val res = ChessVariantRules.evaluateGameResult(noPieces, ChessVariant.ANTICHESS)
        assertTrue(res.isGameOver)
        assertEquals(ChessColor.WHITE, res.winner)
        assertEquals("1-0", res.pgnResult)
    }

    @Test
    fun testAtomicExplosionDestroysNonPawnsButSparesPawns() {
        // White Knight on f3 captures Black Pawn on e5; Black Queen on d5, Black Pawn on f5, Black Rook on e6
        val board = ChessRulesEngine.parseFen("4k3/8/4r3/3qpp2/8/5N2/8/4K3 w - - 0 1")
        val move = ChessVariantRules.uciToMove(board, "f3e5", ChessVariant.ATOMIC)
        assertNotNull(move)

        val outcome = ChessVariantRules.applyMove(board, move!!, ChessVariant.ATOMIC)
        val next = outcome.nextBoard

        // Capture square e5 is empty (both Knight and captured Pawn destroyed)
        assertNull(next.pieceAt(Square.parse("e5")!!))
        // Adjacent Queen on d5 and Rook on e6 are destroyed by blast
        assertNull(next.pieceAt(Square.parse("d5")!!))
        assertNull(next.pieceAt(Square.parse("e6")!!))
        // Adjacent Pawn on f5 SURVIVES the blast!
        assertEquals(Piece(ChessColor.BLACK, PieceType.PAWN), next.pieceAt(Square.parse("f5")!!))
    }

    @Test
    fun testAtomicKingCannotCaptureAndCannotSelfNuke() {
        // White King on e4 next to Black Pawn on e5 -> King cannot capture e5
        val board = ChessRulesEngine.parseFen("4k3/8/8/4p3/4K3/8/8/8 w - - 0 1")
        val legals = ChessVariantRules.generateLegalMoves(board, ChessVariant.ATOMIC)
        assertFalse(legals.any { it.to == Square.parse("e5") })
    }

    @Test
    fun testAtomicBlowingUpEnemyKingWinsImmediately() {
        // White Rook on e1 captures Black Knight on e7 next to Black King on e8 -> Black King nuked!
        val board = ChessRulesEngine.parseFen("4k3/4n3/8/8/8/8/8/4R2K w - - 0 1")
        val move = ChessVariantRules.uciToMove(board, "e1e7", ChessVariant.ATOMIC)
        assertNotNull(move)
        val next = ChessVariantRules.applyMove(board, move!!, ChessVariant.ATOMIC).nextBoard
        val result = ChessVariantRules.evaluateGameResult(next, ChessVariant.ATOMIC)
        assertTrue(result.isGameOver)
        assertEquals(ChessColor.WHITE, result.winner)
    }

    @Test
    fun testScp096TriggersRageWhenLookedAt() {
        val board = ChessRulesEngine.parseFen("4k3/8/8/8/8/8/8/R3K3 w - - 0 1")
        val scp = ScpBoardState(
            activeAnomalies = setOf(ScpAnomalyType.SCP_096),
            entities = listOf(ScpEntity(ScpAnomalyType.SCP_096, Square.parse("e4")!!))
        )
        // Move White Rook a1 -> a4 (now on rank 4, directly looking at SCP-096 on e4!)
        val move = Move(Square.parse("a1")!!, Square.parse("a4")!!)
        val nextBoard = ChessRulesEngine.applyMove(board, move)
        val res = ScpChessEngine.resolveAfterMove(board, nextBoard, move, scp)

        val entity096 = res.scpState.entities.first { it.type == ScpAnomalyType.SCP_096 }
        // SCP-096 should have triggered rage and charged toward a4!
        assertTrue(res.events.any { it.contains("SCP-096") })
        assertTrue(entity096.square.file < 4)
    }

    @Test
    fun testScp173FreezesWhenObservedAndMovesWhenUnobserved() {
        // Board where White Rook on d1 looks directly at SCP-173 on d4 -> observed!
        val observedBoard = ChessRulesEngine.parseFen("4k3/8/8/8/8/8/8/3RK3 w - - 0 1")
        val scp = ScpBoardState(
            activeAnomalies = setOf(ScpAnomalyType.SCP_173),
            entities = listOf(ScpEntity(ScpAnomalyType.SCP_173, Square.parse("d4")!!, isObserved = true))
        )
        // Move King e1 -> f1 (Rook still watches d4)
        val safeMove = Move(Square.parse("e1")!!, Square.parse("f1")!!)
        val resObserved = ScpChessEngine.resolveAfterMove(
            observedBoard,
            ChessRulesEngine.applyMove(observedBoard, safeMove),
            safeMove,
            scp
        )
        assertEquals(Square.parse("d4"), resObserved.scpState.entities.first().square)

        // Now move Rook d1 -> a1 (nobody watches d4!) -> SCP-173 MUST move!
        val blinkMove = Move(Square.parse("d1")!!, Square.parse("a1")!!)
        val resBlink = ScpChessEngine.resolveAfterMove(
            observedBoard,
            ChessRulesEngine.applyMove(observedBoard, blinkMove),
            blinkMove,
            scp
        )
        assertNotEquals(Square.parse("d4"), resBlink.scpState.entities.first().square)
    }

    @Test
    fun testScp4975CracksUnmovedPieceAfterCountdown() {
        val board = ChessRulesEngine.parseFen("4k3/8/8/8/8/8/P7/4K3 w - - 0 1")
        val scp = ScpBoardState(
            activeAnomalies = setOf(ScpAnomalyType.SCP_4975),
            crackedSquare = Square.parse("a2")!!,
            crackCountdown = 1
        )
        // White moves King instead of saving the pawn on a2 -> pawn cracks!
        val move = Move(Square.parse("e1")!!, Square.parse("d1")!!)
        val res = ScpChessEngine.resolveAfterMove(board, ChessRulesEngine.applyMove(board, move), move, scp)
        assertNull(res.board.pieceAt(Square.parse("a2")!!))
        assertTrue(res.events.any { it.contains("SCP-4975") })
    }
}
