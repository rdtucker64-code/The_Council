package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test

class UciEngineTest {

    @Test
    fun testParseUciInfoLineCentipawns() {
        val line = "info depth 12 score cp 45 nodes 15200 nps 500000 pv e2e4 e7e5 g1f3"
        val info = UciEngine.parseUciInfoLine(line)

        assertEquals(12, info.depth)
        assertEquals(45, info.scoreCp)
        assertNull(info.scoreMate)
        assertEquals(15200L, info.nodes)
        assertEquals(500000L, info.nps)
        assertEquals(listOf("e2e4", "e7e5", "g1f3"), info.pv)
    }

    @Test
    fun testParseUciInfoLineMate() {
        val line = "info depth 8 score mate 2 nodes 500 nps 250000 pv h4h7"
        val info = UciEngine.parseUciInfoLine(line)

        assertEquals(8, info.depth)
        assertNull(info.scoreCp)
        assertEquals(2, info.scoreMate)
        assertEquals(500L, info.nodes)
        assertEquals(listOf("h4h7"), info.pv)
    }

    @Test
    fun testParseUciInfoLineWdl() {
        val line = "info depth 20 score cp -15 wdl 100 800 100 nodes 90000 pv d2d4 d7d5"
        val info = UciEngine.parseUciInfoLine(line)

        assertEquals(20, info.depth)
        assertEquals(-15, info.scoreCp)
        assertEquals("100/800/100", info.wdl)
        assertEquals(listOf("d2d4", "d7d5"), info.pv)
    }

    @Test
    fun testMaiaPresetsLookup() {
        val p600 = MaiaPresets.get("maia_600")
        assertEquals("Maia 600 (Beginner)", p600.displayName)
        assertEquals("maia-1100.pb.gz", p600.weightFile)
        assertEquals(2.6f, p600.temperature, 0.01f)
        assertTrue(p600.noise)

        val p1100 = MaiaPresets.get("maia_1100")
        assertEquals("Maia 1100 (Standard)", p1100.displayName)
        assertEquals("maia-1100.pb.gz", p1100.weightFile)
        assertEquals(0.5f, p1100.temperature, 0.01f)
        assertFalse(p1100.noise)
    }

    @Test
    fun testBuildPositionCommand() {
        val cmdStartpos = UciEngine.buildPositionCommand(ChessRulesEngine.STARTING_FEN, listOf("e2e4", "e7e5"))
        assertEquals("position startpos moves e2e4 e7e5", cmdStartpos)

        val cmdStartposNoMoves = UciEngine.buildPositionCommand(null, emptyList())
        assertEquals("position startpos", cmdStartposNoMoves)

        val customFen = "r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq - 2 3"
        val cmdCustom = UciEngine.buildPositionCommand(customFen, listOf("f1b5"))
        assertEquals("position fen $customFen moves f1b5", cmdCustom)
    }
}
