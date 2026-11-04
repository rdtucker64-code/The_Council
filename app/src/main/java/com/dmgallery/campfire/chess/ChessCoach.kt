package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

object ChessCoachPromptBuilder {

    const val SYSTEM_PROMPT = """You are an expert chess coach explaining move evaluations and blunders to the player in clear, conversational English. You receive a JSON payload containing the exact facts of the position and move.
STRICT RULES:
1. Address the player directly ("You played...", "Your move...").
2. For a BLUNDER, MISTAKE, or MISS: Write 3–5 sentences.
   - Sentence 1: State what move was played and its tactical mechanism (e.g. "You played Nc7, which loses material to a trap" or "...which allows Black a mating attack").
   - Sentence 2: Explicitly reference 'refutation_continuation_5_moves' if non-empty (e.g. "Black responds with [continuation], and your knight on a8 is trapped — its escape squares b6 and c7 are covered.").
   - Sentence 3: Explain what you should have played ('best_move') and why.
   - Sentences 4-5 (optional): Name the tactical pattern (fork, pin, trapped piece, back-rank) if present in 'tactical_tags'.
3. For GOOD, EXCELLENT, or BEST moves: Write 1–2 concise sentences praising the move and strategic idea.
4. When 'refutation_continuation_5_moves' is non-empty, cite the specific move sequence. If 'tactical_tags' contains TRAPPED_PIECE, explain why the piece has no escape squares.
5. DO NOT mention any board squares that are not explicitly provided in the JSON payload. Never invent board states."""

    const val PUZZLE_COACH_SYSTEM_PROMPT = """You are an expert chess tactics coach. Explain the key tactical motif and calculation steps of the puzzle in 3–4 concise sentences based on the FEN, user's side to move, solution line, and themes. Address the user directly in conversational English."""

    const val OPENING_COACH_SYSTEM_PROMPT = """You are an expert chess opening author and Chessable course creator. Break down the user's selected opening line move-by-move. Explain tactical and positional purposes in clear, concise bullet points."""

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
            put("refutation_continuation_5_moves", ply.refutationPvSan.take(5).joinToString(" "))
            put("refutation_uci", ply.refutationPvUci.take(5).joinToString(" "))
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

            Answer the user's question directly in 2 to 4 concise, plain English sentences based strictly on the JSON facts above.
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

        for (tag in ply.tacticalTags) {
            if (tag.startsWith("TRAPPED_PIECE:")) {
                val parts = tag.split(":")
                if (parts.size >= 3) {
                    validSquares.add(parts[2].lowercase())
                }
            } else if (tag.startsWith("TRAP_ESCAPES:")) {
                val squaresStr = tag.removePrefix("TRAP_ESCAPES:")
                val squares = squaresStr.split(",")
                for (s in squares) {
                    if (s.isNotBlank()) validSquares.add(s.trim().lowercase())
                }
            }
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
            tags.any { it.startsWith("TRAPPED_PIECE:") } -> {
                val tag = tags.first { it.startsWith("TRAPPED_PIECE:") }
                val parts = tag.split(":")
                val piece = if (parts.size >= 2) parts[1] else "piece"
                val square = if (parts.size >= 3) parts[2] else ""
                "That move trapped your $piece on $square. Playing $best maintains square control and keeps your pieces safe."
            }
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
