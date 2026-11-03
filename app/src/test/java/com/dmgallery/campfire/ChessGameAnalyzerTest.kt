package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test

class ChessGameAnalyzerTest {

    @Test
    fun testWinPercentFormula() {
        val equalWinPct = ChessGameAnalyzer.cpToWinPercent(0)
        assertEquals(50.0f, equalWinPct, 0.5f)

        val advantageWhiteWinPct = ChessGameAnalyzer.cpToWinPercent(100)
        assertTrue(advantageWhiteWinPct > 50.0f)

        val largeAdvantageWinPct = ChessGameAnalyzer.cpToWinPercent(500)
        assertTrue(largeAdvantageWinPct > 85.0f)

        val advantageBlackWinPct = ChessGameAnalyzer.cpToWinPercent(-100)
        assertTrue(advantageBlackWinPct < 50.0f)
    }

    @Test
    fun testCalculateMoveAccuracyFormula() {
        val perfectAcc = ChessGameAnalyzer.calculateMoveAccuracy(0f)
        assertEquals(100.0f, perfectAcc, 0.1f)

        val inaccAcc = ChessGameAnalyzer.calculateMoveAccuracy(7f)
        assertTrue(inaccAcc in 70f..80f)

        val mistakeAcc = ChessGameAnalyzer.calculateMoveAccuracy(15f)
        assertTrue(mistakeAcc in 45f..55f)

        val blunderAcc = ChessGameAnalyzer.calculateMoveAccuracy(30f)
        assertTrue(blunderAcc in 20f..30f)

        val hugeBlunderAcc = ChessGameAnalyzer.calculateMoveAccuracy(80f)
        assertEquals(0.0f, hugeBlunderAcc, 0.1f)
    }

    @Test
    fun testMoveClassificationSymbols() {
        assertEquals("✓", MoveClassification.BEST.symbol)
        assertEquals("!", MoveClassification.GREAT.symbol)
        assertEquals("!!", MoveClassification.BRILLIANT.symbol)
        assertEquals("📖", MoveClassification.BOOK.symbol)
        assertEquals("?!", MoveClassification.INACCURACY.symbol)
        assertEquals("?", MoveClassification.MISTAKE.symbol)
        assertEquals("??", MoveClassification.BLUNDER.symbol)
        assertEquals("❌", MoveClassification.MISS.symbol)
    }

    @Test
    fun testDeterminePlayerColorAndPlayerSideFiltering() {
        val blackGame = ChessGameEntity(
            id = "g1",
            title = "Stockfish vs You",
            whitePlayer = "Stockfish (1200)",
            blackPlayer = "You",
            result = "0-1",
            pgn = "[White \"Stockfish (1200)\"]\n[Black \"You\"]\n\n1. e4 e5",
            finalFen = "",
            source = "AI",
            createdAt = 0L
        )
        assertEquals(ChessColor.BLACK, ChessGameAnalyzer.determinePlayerColor(blackGame))

        val whiteGame = ChessGameEntity(
            id = "g2",
            title = "You vs Stockfish",
            whitePlayer = "You",
            blackPlayer = "Stockfish (1200)",
            result = "1-0",
            pgn = "[White \"You\"]\n[Black \"Stockfish (1200)\"]\n\n1. e4 e5",
            finalFen = "",
            source = "AI",
            createdAt = 0L
        )
        assertEquals(ChessColor.WHITE, ChessGameAnalyzer.determinePlayerColor(whiteGame))

        val plies = listOf(
            PlyAnalysis(
                ply = 1,
                moveSan = "e4",
                moveUci = "e2e4",
                fenBefore = "",
                fenAfter = "",
                evalBeforeCp = 20,
                evalAfterCp = -250,
                winPercentBefore = 52f,
                winPercentAfter = 25f,
                bestMoveUci = "d2d4",
                bestMoveSan = "d4",
                bestPvSan = emptyList(),
                bestPvUci = emptyList(),
                classification = MoveClassification.BLUNDER
            ),
            PlyAnalysis(
                ply = 2,
                moveSan = "e5",
                moveUci = "e7e5",
                fenBefore = "",
                fenAfter = "",
                evalBeforeCp = -250,
                evalAfterCp = 100,
                winPercentBefore = 25f,
                winPercentAfter = 60f,
                bestMoveUci = "c7c5",
                bestMoveSan = "c5",
                bestPvSan = emptyList(),
                bestPvUci = emptyList(),
                classification = MoveClassification.BLUNDER
            )
        )
        val blackAnalysis = FullGameAnalysis(
            gameId = "g1",
            whiteAccuracy = 20f,
            blackAccuracy = 15f,
            plyAnalysisList = plies,
            playerColor = "BLACK"
        )

        assertFalse(blackAnalysis.isPlayerPly(1))
        assertTrue(blackAnalysis.isPlayerPly(2))
        assertEquals(setOf(2), blackAnalysis.topSwingPlies)
    }
}
