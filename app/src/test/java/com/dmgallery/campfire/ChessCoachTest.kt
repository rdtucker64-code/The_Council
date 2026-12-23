package com.dmgallery.campfire

import org.junit.Assert.*
import org.junit.Test

class ChessCoachTest {

    private fun samplePly(
        moveSan: String = "Nxb5",
        moveUci: String = "c3b5",
        bestMoveSan: String = "d4",
        bestMoveUci: String = "d2d4",
        classification: MoveClassification = MoveClassification.INACCURACY,
        tags: List<String> = emptyList()
    ) = PlyAnalysis(
        ply = 11,
        moveSan = moveSan,
        moveUci = moveUci,
        fenBefore = ChessRulesEngine.STARTING_FEN,
        fenAfter = ChessRulesEngine.STARTING_FEN,
        evalBeforeCp = 80,
        evalAfterCp = 10,
        winPercentBefore = 54f,
        winPercentAfter = 50.5f,
        bestMoveUci = bestMoveUci,
        bestMoveSan = bestMoveSan,
        bestPvSan = listOf("d4", "exd4"),
        bestPvUci = listOf("d2d4", "e5d4"),
        refutationPvSan = listOf("a6", "Nc3"),
        refutationPvUci = listOf("a7a6", "b5c3"),
        tacticalTags = tags,
        classification = classification
    )

    @Test
    fun testTruncatesLongResponseToThreeSentencesCleanly() {
        val longResponse =
            "You played 6. Nxb5 which trades too early. " +
            "It lets Black kick your knight with a6 and gain tempo. " +
            "Playing d4 would have claimed the center instead. " +
            "Furthermore, your dark-squared bishop remains passive for the next five moves. " +
            "In the endgame this structure could become weak. " +
            "Always remember to develop before grabbing pawns."

        val cleaned = ChessCoachPromptBuilder.verifyAndCleanResponse(longResponse, samplePly())
        assertTrue(cleaned.contains("6. Nxb5"))
        assertTrue(cleaned.contains("Playing d4 would have claimed the center instead."))
        assertFalse(cleaned.contains("Furthermore"))
        assertFalse(cleaned.contains("Always remember"))
    }

    @Test
    fun testHallucinatedSquareFallsBackToShortTeacherTemplate() {
        val hallucinated = "You played Nxb5, leaving your rook on h8 hanging. Playing d4 is better."
        val cleaned = ChessCoachPromptBuilder.verifyAndCleanResponse(hallucinated, samplePly())
        assertFalse(cleaned.contains("h8"))
        assertTrue(cleaned.contains("d4"))
    }

    @Test
    fun testPromptsAndFallbacksHaveNoBannedHipPhrasesAndCapLength() {
        assertTrue(ChessCoachPromptBuilder.SYSTEM_PROMPT.contains("70 words"))
        assertTrue(ChessCoachPromptBuilder.SYSTEM_PROMPT.contains("Chess Council"))
        assertTrue(ChessCoachPromptBuilder.PUZZLE_COACH_SYSTEM_PROMPT.contains("70 words"))
        assertTrue(ChessCoachPromptBuilder.PUZZLE_COACH_SYSTEM_PROMPT.contains("3 short sentences"))

        val banned = listOf("chef's kiss", "venomous", "hot move", "cool it down", "i guess you don't care", "no roof over his head")
        for (phrase in banned) {
            assertFalse("SYSTEM_PROMPT contains banned phrase: $phrase", ChessCoachPromptBuilder.SYSTEM_PROMPT.lowercase().contains(phrase))
        }

        // Verify every fallback branch is concise and clean
        for (cls in MoveClassification.entries) {
            val fb = ChessCoachPromptBuilder.getFallbackTemplate(
                samplePly(classification = cls, tags = listOf("HANGING_PIECE"))
            )
            val wordCount = fb.split(Regex("\\s+")).count { it.isNotBlank() }
            assertTrue("Fallback too long ($wordCount words) for $cls", wordCount <= 40)
            for (phrase in banned) {
                assertFalse("Fallback contains banned phrase: $phrase", fb.lowercase().contains(phrase))
            }
        }
    }
}
