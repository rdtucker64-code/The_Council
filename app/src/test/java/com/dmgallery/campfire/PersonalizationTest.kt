package com.dmgallery.campfire

import com.dmgallery.campfire.estimator.ProjectKbSync
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PersonalizationTest {

    @Test
    fun testKbCategoriesMapping() {
        assertTrue(KbTools.VALID_CATEGORIES.contains("Chess"))
        assertTrue(KbTools.VALID_CATEGORIES.contains("User Projects"))

        assertEquals("Chess", KbUtils.mapCategory("Chess"))
        assertEquals("Chess", KbUtils.mapCategory("chess"))
        assertEquals("User Projects", KbUtils.mapCategory("Projects"))
        assertEquals("User Projects", KbUtils.mapCategory("User Projects"))
    }

    @Test
    fun testProjectKbSyncNoteContentAndDiscussionPreservation() {
        val brief = "Remodel the master bathroom with walk-in tile shower and dual vanity."
        val status = "active"
        val client = "Alice Smith"
        val address = "45 Elm St"
        val total = 14850.0
        val pdfPath = "/data/user/0/com.dmgallery.campfire/files/estimates/Estimate_Bathroom_20261111.pdf"
        val discussion = "- Discussed quartz countertops\n- Client picked matte black fixtures"

        val content = ProjectKbSync.buildNoteContent(
            brief = brief,
            status = status,
            clientName = client,
            address = address,
            quotedTotal = total,
            pdfPath = pdfPath,
            extraDiscussion = discussion
        )

        assertTrue(content.contains("### Project Brief"))
        assertTrue(content.contains(brief))
        assertTrue(content.contains("### Estimate Summary"))
        assertTrue(content.contains("- **Status**: Active"))
        assertTrue(content.contains("- **Client**: Alice Smith (45 Elm St)"))
        assertTrue(content.contains("- **Quoted Total**: $14,850.00"))
        assertTrue(content.contains("- **Estimate PDF**: $pdfPath"))
        assertTrue(content.contains("### Discussion Notes"))
        assertTrue(content.contains("Client picked matte black fixtures"))

        // Verify extractExistingDiscussion extracts discussion properly
        val extractedDiscussion = ProjectKbSync.extractExistingDiscussion(content)
        assertTrue(extractedDiscussion.contains("Discussed quartz countertops"))
        assertTrue(extractedDiscussion.contains("Client picked matte black fixtures"))
    }

    @Test
    fun testChessProfileAnalyzerFromData() {
        val openings = listOf(
            ChessOpeningEntity(
                id = "o1",
                eco = "C50",
                name = "Italian Game",
                pgnMoves = "1. e4 e5 2. Nf3 Nc6 3. Bc4",
                fen = "",
                userColor = "WHITE",
                timesPracticed = 12,
                mistakes = 1
            ),
            ChessOpeningEntity(
                id = "o2",
                eco = "B10",
                name = "Caro-Kann Defense",
                pgnMoves = "1. e4 c6",
                fen = "",
                userColor = "BLACK",
                timesPracticed = 8,
                mistakes = 5
            )
        )

        val attempts = listOf(
            PuzzleAttemptEntity("p1", "puz1", "fork", true, +15, 1000L),
            PuzzleAttemptEntity("p2", "puz2", "fork", true, +15, 2000L),
            PuzzleAttemptEntity("p3", "puz3", "pin", false, -12, 3000L),
            PuzzleAttemptEntity("p4", "puz4", "pin", false, -12, 4000L)
        )

        val profile = ChessProfileAnalyzer.buildProfileFromData(
            games = emptyList(),
            openings = openings,
            attempts = attempts,
            userPuzzleRating = 1250
        )

        assertEquals(1250, profile.puzzleRating)
        assertEquals(1250, profile.estimatedElo)

        // Favorite openings should include Italian Game (12 practices, 1 mistake)
        assertTrue(profile.favoriteOpenings.any { it.contains("Italian Game") })

        // Openings needing work should include Caro-Kann (5 mistakes out of 8 drills)
        assertTrue(profile.openingsNeedingWork.any { it.contains("Caro-Kann") })

        // Fork tactics passed 2/2 -> tactical strength
        assertTrue(profile.tacticalStrengths.any { it.contains("Fork") })

        // Pin tactics failed 2/2 -> tactical blindspot
        assertTrue(profile.tacticalBlindspots.any { it.contains("Pin") })

        // Check stage breakdown
        assertTrue(profile.stageStats.containsKey("Opening"))
        assertTrue(profile.stageStats.containsKey("Middlegame"))
        assertTrue(profile.stageStats.containsKey("Endgame"))
    }

    @Test
    fun testChessProfileSyncContentGeneration() {
        val profile = ChessPlayerProfile(
            estimatedElo = 1350,
            puzzleRating = 1380,
            gamesAnalyzed = 5,
            favoriteOpenings = listOf("Italian Game (15 drills)", "Scotch Game"),
            openingsNeedingWork = listOf("Sicilian Defense (6 mistakes)"),
            stageStats = mapOf(
                "Opening" to StageStat("Opening", 15, 88f, 0, "Strong"),
                "Middlegame" to StageStat("Middlegame", 20, 68f, 3, "Blindspot (needs work)"),
                "Endgame" to StageStat("Endgame", 10, 72f, 1, "Solid")
            ),
            tacticalStrengths = listOf("Fork tactics (100%)", "Checkmate patterns"),
            tacticalBlindspots = listOf("Pin tactics (25% solve rate)", "Hanging undefended pieces")
        )

        val noteContent = ChessProfileSync.buildProfileContent(profile, "Goal: Reach 1400 Elo by end of month.")
        assertTrue(noteContent.contains("### Player Chess Profile"))
        assertTrue(noteContent.contains("- **Estimated Elo**: 1350 (Puzzle Rating: 1380)"))
        assertTrue(noteContent.contains("Italian Game"))
        assertTrue(noteContent.contains("Fork tactics"))
        assertTrue(noteContent.contains("Pin tactics"))
        assertTrue(noteContent.contains("**Opening**: Strong (88% accuracy)"))
        assertTrue(noteContent.contains("**Middlegame**: Blindspot (needs work) (68% accuracy, 3 blunders)"))
        assertTrue(noteContent.contains("### Discussion & Goals"))
        assertTrue(noteContent.contains("Reach 1400 Elo by end of month."))
    }

    @Test
    fun testFlavorfulCoachPromptAndFallbacks() {
        val ply = PlyAnalysis(
            ply = 15,
            moveSan = "Nf3",
            moveUci = "g1f3",
            fenBefore = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
            fenAfter = "rnbqkbnr/pppppppp/8/8/8/5N2/PPPPPPPP/RNBQKB1R b KQkq - 1 1",
            evalBeforeCp = 30,
            evalAfterCp = -120,
            winPercentBefore = 53f,
            winPercentAfter = 35f,
            bestMoveUci = "e2e4",
            bestMoveSan = "e4",
            bestPvSan = listOf("e4", "e5"),
            bestPvUci = listOf("e2e4", "e7e5"),
            refutationPvSan = listOf("e5", "Nc3"),
            refutationPvUci = listOf("e7e5", "b1c3"),
            tacticalTags = listOf("HANGING_PIECE"),
            classification = MoveClassification.BLUNDER
        )

        val profile = ChessPlayerProfile(
            estimatedElo = 1200,
            puzzleRating = 1220,
            gamesAnalyzed = 2,
            favoriteOpenings = listOf("Italian Game"),
            openingsNeedingWork = emptyList(),
            stageStats = mapOf(
                "Opening" to StageStat("Opening", 10, 85f, 0, "Strong")
            ),
            tacticalStrengths = listOf("Pin tactics"),
            tacticalBlindspots = listOf("Hanging pieces in middlegame")
        )

        val promptStr = ChessCoachPromptBuilder.buildCoachPrompt(ply, profile)
        val json = JSONObject(promptStr)

        assertEquals("White", json.getString("player_color"))
        assertEquals("Nf3", json.getString("move_played"))
        assertEquals("e4", json.getString("best_move"))

        val profObj = json.getJSONObject("player_profile")
        assertEquals(1200, profObj.getInt("estimated_elo"))
        assertTrue(profObj.getJSONArray("favorite_openings").toString().contains("Italian Game"))
        assertTrue(profObj.getJSONArray("blindspots").toString().contains("Hanging pieces in middlegame"))

        // Verify coaching fallback behavior (mentions played move, undefended material, and best move)
        val fallback = ChessCoachPromptBuilder.getFallbackTemplate(ply)
        assertTrue(fallback.contains("Nf3"))
        assertTrue(fallback.contains("undefended", ignoreCase = true))
        assertTrue(fallback.contains("e4"))

        // Test inaccuracy fallback (mentions played move and best move)
        val boringPly = ply.copy(tacticalTags = emptyList(), classification = MoveClassification.INACCURACY)
        val boringFallback = ChessCoachPromptBuilder.getFallbackTemplate(boringPly)
        assertTrue(boringFallback.contains("Nf3"))
        assertTrue(boringFallback.contains("e4"))
    }
}
