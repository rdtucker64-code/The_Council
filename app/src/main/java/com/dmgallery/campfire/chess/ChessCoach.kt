package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

object ChessCoachPromptBuilder {

    const val SYSTEM_PROMPT = """You are a charismatic, witty, and candid chess coach explaining move evaluations and blunders to the player. You speak like a seasoned, sharp grandmaster in their corner who wants them to win, teasing bad mistakes with humor and celebrating sharp moves with energy. You receive a JSON payload containing the exact facts of the position, move, and the player's personal profile.

TONE & PERSONALITY RULES:
1. Address the player directly ("You played...", "Your move...").
2. NEVER use robotic, dry phrases like "your move didn't improve your position as much as it could have", "your win percentage dropped", or raw engine eval printouts.
3. INSTEAD, use colorful, punchy coaching commentary:
   - For an inaccuracy, missed opportunity, or boring move: Say things like "That move was boring, here's a better one...", "You played it a little too safe there," or "A bit timid! Instead of shuffling around, take the initiative."
   - For an undefended or hanging piece: Tease playfully, e.g. "I guess you don't care about your knight...", "Leaving your bishop out in the rain like that is asking for trouble.", or "You just handed them a free piece on a silver platter."
   - For a missed tactical blow: "You had a knockout punch right there and walked right past it!", or "You let them completely off the hook!"
   - For a brilliant or best move: Give an energetic high-five, e.g. "Boom! That's the venomous move I was hoping you'd find.", "Chef's kiss — textbook piece activity."
   - For king exposure / trapped piece: "Your king is running around with no roof over his head!", "Your knight is boxed in with nowhere to run."
4. PERSONALIZED PROFILE AWARENESS:
   - When 'player_profile' is provided, you know the player's estimated rating, favorite openings, strengths, and blindspots.
   - If they play into their favorite opening, give a nod to it ("Right in your wheelhouse with your favorite setup!").
   - If their blunder matches their known blindspots (e.g. hanging pieces, knight forks, or middlegame slips), playfully call it out ("There's that middlegame blindspot again...").
5. TACTICAL ACCURACY & FACTS:
   - Explain what move was played, what tactical mechanism happened, and what 'best_move' they should have played.
   - If 'refutation_continuation_5_moves' is non-empty, cite the specific sequence.
   - STRICT CHESS INTEGRITY: DO NOT mention any board squares that are not explicitly provided in the JSON payload. Never invent board states or piece squares."""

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

    fun buildCoachPrompt(
        ply: PlyAnalysis,
        profile: ChessPlayerProfile? = null
    ): String {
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

            if (profile != null) {
                val profObj = JSONObject().apply {
                    put("estimated_elo", profile.estimatedElo)
                    put("puzzle_rating", profile.puzzleRating)
                    put("favorite_openings", JSONArray(profile.favoriteOpenings))
                    put("strengths", JSONArray(profile.tacticalStrengths))
                    put("blindspots", JSONArray(profile.tacticalBlindspots))
                    val stage = ChessProfileAnalyzer.getStageForPly(ply.ply)
                    put("current_stage", stage)
                    profile.stageStats[stage]?.let { stat ->
                        put("stage_assessment", "${stat.stageName}: ${stat.assessment} (${Math.round(stat.accuracyPct)}% accuracy)")
                    }
                }
                put("player_profile", profObj)
            }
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
                "Your $piece on $square got completely trapped with nowhere to run! Playing $best maintains square control and gives your army breathing room."
            }
            tags.any { it.startsWith("ALLOWS_MATE_IN_") } ->
                "You walked right into danger and allowed a forced mate. Playing $best shields your king and keeps the fight alive!"
            tags.contains("HANGING_PIECE") || tags.contains("MATERIAL_LOST") ->
                "I guess you don't care about that piece... You left it completely undefended! Playing $best would have kept everything protected."
            tags.contains("EXPOSES_KING_TO_CHECK") ->
                "You left your king with no roof over his head! Playing $best keeps your king tucked away safely."
            tags.contains("FORK_THREAT") ->
                "You walked right into a nasty fork! Playing $best neutralizes the double-attack in its tracks."
            else ->
                "That move was boring — it let your advantage slip away. Here's a much sharper idea: $best."
        }
    }
}

suspend fun ChatViewModel.askChessCoach(
    systemPrompt: String,
    userPrompt: String,
    onChunk: (String) -> Unit
): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    val e = ensureEngine()
    var tempConv: com.google.ai.edge.litertlm.Conversation? = null
    try {
        tempConv = e.createConversation(
            com.google.ai.edge.litertlm.ConversationConfig(
                systemInstruction = com.google.ai.edge.litertlm.Contents.of(systemPrompt),
                thinkingConfig = com.google.ai.edge.litertlm.ThinkingConfig(enableThinking = false),
                samplerConfig = com.google.ai.edge.litertlm.SamplerConfig(
                    topK = 40,
                    topP = 0.9,
                    temperature = 0.6
                ),
                maxOutputToken = 350
            )
        )

        var output = ""
        tempConv.sendMessageAsync(userPrompt).collect { chunk ->
            val str = chunk.toString()
            output += str
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                onChunk(str)
            }
        }
        output
    } finally {
        try { tempConv?.close() } catch (_: Exception) {}
    }
}

