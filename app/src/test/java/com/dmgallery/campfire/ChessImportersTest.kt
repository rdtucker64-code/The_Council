package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test

class ChessImportersTest {

    @Test
    fun testParseLichessPuzzleCsv() {
        val sampleCsv = """
            PuzzleId,FEN,Moves,Rating,RatingDeviation,Popularity,NbPlays,Themes
            000a3,r1bqkb1r/pppp1ppp/2n2n2/4p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4,c4f7,650,75,90,100,Mate in 1
            000a4,6kk/5ppp/8/8/8/8/5PPP/1R4K1 w - - 0 1,b1b8,1200,80,95,200,Back Rank Mate
        """.trimIndent()

        val puzzles = ChessTacticsTrainer.parseLichessCsv(sampleCsv, minRating = 600, maxRating = 1500)
        assertEquals(2, puzzles.size)
        assertEquals("000a3", puzzles[0].id)
        assertEquals(650, puzzles[0].rating)
        assertEquals("000a4", puzzles[1].id)
        assertEquals(1200, puzzles[1].rating)
    }

    @Test
    fun testParseLichessOpeningTsv() {
        val sampleTsv = """
            A00	The Cow Opening (White)	1. e3 e5 2. d3 d5 3. Nd2 Nf6 4. Ne2 Nc6 5. Ng3 Bd6 6. Be2 O-O
            B18	Caro-Kann Defense	1. e4 c6 2. d4 d5 3. Nc3 dxe4
        """.trimIndent()

        val openings = ChessOpeningsTrainer.parseLichessTsv(sampleTsv)
        assertEquals(2, openings.size)
        assertEquals("A00", openings[0].eco)
        assertEquals("The Cow Opening (White)", openings[0].name)
        assertEquals("B18", openings[1].eco)
        assertEquals("Caro-Kann Defense", openings[1].name)
    }

    @Test
    fun testParsePgnOpeningBook() {
        val samplePgn = """
            [Event "Italian Game"]
            [Site "Local"]
            [Date "2026.01.01"]
            [Round "1"]
            [White "Author"]
            [Black "Opponent"]
            [Result "*"]
            [ECO "C50"]
            [Opening "Italian Game (Giuoco Piano)"]

            1. e4 e5 2. Nf3 Nc6 3. Bc4 Bc5 *
        """.trimIndent()

        val openings = ChessOpeningsTrainer.parsePgnBook(samplePgn)
        assertEquals(1, openings.size)
        assertEquals("C50", openings[0].eco)
        assertEquals("Italian Game (Giuoco Piano)", openings[0].name)
        assertTrue(openings[0].pgnMoves.contains("e4 e5"))
    }
}
