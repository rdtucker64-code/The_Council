package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

object ChessCoachPromptBuilder {

    const val SYSTEM_PROMPT = """You are an expert chess coach explaining move evaluations and blunders to the player in clear, conversational English. You receive a JSON payload containing the exact facts of the position and move.
STRICT RULES:
1. Address the player directly ("You played...", "Your move...").
2. Write 2-3 concise sentences.
3. Explain why the played move was inaccurate or blundered based on the 'tactical_tags' (e.g. hanging pieces, fork threats, king exposure, or allowed mate).
4. Explain how playing 'best_move' and following the 5-move continuation ('best_continuation_5_moves') solves the issue or improves the evaluation.
5. DO NOT mention any board squares that are not explicitly provided in the JSON payload (in move_played_uci, best_move_uci, or continuation). Never invent board states."""

    private val SQUARE_REGEX = Regex("\\b[a-h][1-8]\\b")

    private fun extractSquaresFromUci(uci: String): List<String> {
        val clean = uci.trim().lowercase()
        if (clean.length < 4) return emptyList()
        val from = clean.substring(0, 2)
        val to = clean.substring(2, 4)
        return listOf(from, to)
    }

    fun buildCoachPrompt(ply: PlyAnalysis): String {
        val isWhite = (ply.ply % 2 != 0)
        val winProbLost = (if (isWhite) (ply.winPercentBefore - ply.winPercentAfter) / 100f else (ply.winPercentAfter - ply.winPercentBefore) / 100f)
            .coerceIn(0f, 1f)

        val json = JSONObject().apply {
            put("player_color", if (isWhite) "White" else "Black")
            put("move_played", ply.moveSan)
            put("move_played_uci", ply.moveUci)
            put("best_move", ply.bestMoveSan)
            put("best_move_uci", ply.bestMoveUci)
            put("win_probability_lost", String.format(Locale.US, "%.2f", winProbLost))
            put("tactical_tags", JSONArray(ply.tacticalTags))
            put("best_continuation_5_moves", ply.bestPvSan.take(5).joinToString(" "))
            put("eval_current", String.format(Locale.US, "%+.1f", ply.evalAfterCp / 100f))
            put("eval_projected_5_moves", String.format(Locale.US, "%+.1f", ply.projectedEval5MovesCp / 100f))
        }
        return json.toString()
    }

    fun buildPromptForPly(ply: PlyAnalysis, boardBefore: BoardState): String {
        return buildCoachPrompt(ply)
    }

    fun buildCustomQuestionPrompt(ply: PlyAnalysis, boardBefore: BoardState, question: String): String {
        val jsonStr = buildCoachPrompt(ply)
        return """
            $jsonStr

            === USER QUESTION ===
            "$question"

            Answer the user's question directly in 1 or 2 concise, plain English sentences based strictly on the JSON facts above.
        """.trimIndent()
    }

    fun verifyAndCleanResponse(response: String, ply: PlyAnalysis): String {
        val trimmed = response.trim()
        if (trimmed.isBlank()) return getFallbackTemplate(ply)

        val mentionedSquares = SQUARE_REGEX.findAll(trimmed.lowercase()).map { it.value }.toSet()

        val validSquares = mutableSetOf<String>()
        validSquares.addAll(extractSquaresFromUci(ply.moveUci))
        validSquares.addAll(extractSquaresFromUci(ply.bestMoveUci))
        for (uci in ply.bestPvUci.take(6)) {
            validSquares.addAll(extractSquaresFromUci(uci))
        }
        for (uci in ply.refutationPvUci.take(6)) {
            validSquares.addAll(extractSquaresFromUci(uci))
        }

        val invalidSquares = mentionedSquares.filter { it !in validSquares }
        if (invalidSquares.isNotEmpty()) {
            return getFallbackTemplate(ply)
        }

        return trimmed
    }

    fun getFallbackTemplate(ply: PlyAnalysis): String {
        val tags = ply.tacticalTags
        val best = ply.bestMoveSan
        return when {
            tags.any { it.startsWith("ALLOWS_MATE_IN_") } ->
                "That move allowed a forced checkmate sequence. Instead, $best defends your king and keeps the game alive."
            tags.contains("HANGING_PIECE") || tags.contains("MATERIAL_LOST") ->
                "That move left a piece undefended or sacrificed material. Playing $best prevents the material loss."
            tags.contains("EXPOSES_KING_TO_CHECK") ->
                "That move exposed your king to check. Playing $best keeps your king safe and maintains position."
            tags.contains("FORK_THREAT") ->
                "That move allowed a tactical fork against your pieces. Playing $best neutralizes the threat."
            else ->
                "This move caused a drop in your win probability. Playing $best preserves your advantage."
        }
    }
}
