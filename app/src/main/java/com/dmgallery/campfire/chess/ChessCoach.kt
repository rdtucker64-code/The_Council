package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

object ChessCoachPromptBuilder {

    const val SYSTEM_PROMPT = """You are Chess Council, a proud, patient chess teacher coaching your student. You receive a JSON payload with the exact facts of the move and position.

BREVITY (STRICT):
- Write 2 to 3 short sentences, 70 words maximum. Never write more than 3 sentences. Never write multiple paragraphs or bullet lists.
- Structure: (1) state what was played, (2) explain the one key tactical or positional idea it achieved or missed, (3) state the better move (when applicable) — then stop.

VOICE:
- Proud when your student finds a strong move, patient and clear when correcting a mistake, always encouraging progress.
- Light, dry teacherly ribbing on a clear blunder is fine (e.g., "You knew better than that one."), but never mean.
- Plain, direct English ONLY. No hip slang, no forced puns or wordplay, no trying-to-be-clever lines, no robotic win-percentage or raw engine printouts.

CHESS INTEGRITY:
- Address the student directly ("You played...", "Your move...").
- ONLY mention board squares explicitly present in the JSON payload. Never invent squares or pieces."""

    const val PUZZLE_COACH_SYSTEM_PROMPT = """You are Chess Council, a proud, patient chess teacher explaining a tactics puzzle.
BREVITY (STRICT): Write 2 to 3 short sentences, 70 words maximum. Never exceed 3 sentences or write multiple paragraphs.
VOICE: Plain, encouraging teacherly English. No hip slang, no forced puns. State the key tactical motif and the winning idea directly based only on the provided FEN, solution, and themes."""

    const val OPENING_COACH_SYSTEM_PROMPT = """You are Chess Council, a clear chess teacher breaking down an opening line. Explain the tactical and positional purpose of the line concisely in plain English."""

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
            put("classification", ply.classification.displayName)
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
        return "${json}\n\nRespond in 2 to 3 short sentences (max 70 words). Say what was played, the one idea it achieved or missed, and the better move — then stop."
    }

    fun buildPromptForPly(ply: PlyAnalysis, boardBefore: BoardState): String {
        return buildCoachPrompt(ply)
    }

    fun buildCustomQuestionPrompt(ply: PlyAnalysis, boardBefore: BoardState, question: String): String {
        val jsonStr = buildCoachPrompt(ply)
        return """
            $jsonStr

            === STUDENT QUESTION ===
            "$question"

            Answer directly in 2 to 3 concise, plain English sentences (max 70 words) based strictly on the JSON facts above.
        """.trimIndent()
    }

    /**
     * Truncates a coach response to at most [maxSentences] complete sentences (and [maxWords] soft word ceiling)
     * without cutting mid-sentence and without breaking on chess move numbers like "6. Nxb5" or "7... Nd2".
     */
    fun truncateToConciseSentences(
        text: String,
        maxSentences: Int = 3,
        maxWords: Int = 75
    ): String {
        val normalized = text.trim().replace(Regex("\\s+"), " ")
        if (normalized.isBlank()) return ""

        val sentences = mutableListOf<String>()
        var start = 0
        var i = 0
        while (i < normalized.length) {
            val c = normalized[i]
            if (c == '.' || c == '!' || c == '?') {
                // Consume consecutive punctuation (e.g., "...", "?!", "!!")
                var endIdx = i
                while (endIdx + 1 < normalized.length && normalized[endIdx + 1] in charArrayOf('.', '!', '?')) {
                    endIdx++
                }
                val isMoveNumber = c == '.' && i > 0 && normalized[i - 1].isDigit()
                val nextIsSpaceOrEnd = (endIdx + 1 >= normalized.length) || normalized[endIdx + 1].isWhitespace()
                // Avoid splitting on chess annotation symbols like "6. Nxb5 ?!" when followed by a lowercase word
                val nextNonSpace = normalized.drop(endIdx + 1).trimStart().firstOrNull()
                val isAnnotationMidSentence = (c == '?' || c == '!') && nextNonSpace != null && nextNonSpace.isLowerCase()

                if (!isMoveNumber && !isAnnotationMidSentence && nextIsSpaceOrEnd) {
                    val sentence = normalized.substring(start, endIdx + 1).trim()
                    if (sentence.isNotEmpty()) {
                        sentences.add(sentence)
                    }
                    start = endIdx + 1
                    while (start < normalized.length && normalized[start].isWhitespace()) start++
                    i = start
                    continue
                }
                i = endIdx + 1
                continue
            }
            i++
        }
        if (start < normalized.length) {
            val tail = normalized.substring(start).trim()
            if (tail.isNotEmpty()) sentences.add(tail)
        }

        if (sentences.isEmpty()) return normalized

        val kept = mutableListOf<String>()
        var wordCount = 0
        for (s in sentences) {
            if (kept.size >= maxSentences) break
            val wordsInSentence = s.split(Regex("\\s+")).count { it.isNotBlank() }
            if (kept.isNotEmpty() && wordCount + wordsInSentence > maxWords) break
            kept.add(s)
            wordCount += wordsInSentence
        }
        return kept.joinToString(" ").trim()
    }

    fun verifyAndCleanResponse(response: String, ply: PlyAnalysis): String {
        val trimmed = response.trim()
        if (trimmed.isBlank()) return getFallbackTemplate(ply)

        val concise = truncateToConciseSentences(trimmed, maxSentences = 3, maxWords = 75)
        if (concise.isBlank()) return getFallbackTemplate(ply)

        val mentionedSquares = SQUARE_REGEX.findAll(concise.lowercase()).map { it.value }.toSet()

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

        return concise
    }

    fun getFallbackTemplate(ply: PlyAnalysis): String {
        val tags = ply.tacticalTags
        val played = ply.moveSan
        val best = ply.bestMoveSan
        return when (ply.classification) {
            MoveClassification.BRILLIANT, MoveClassification.GREAT ->
                "Well found with $played. That is the exact sharp continuation the position demanded — keep trusting your calculation."
            MoveClassification.BEST, MoveClassification.EXCELLENT, MoveClassification.GOOD, MoveClassification.BOOK ->
                "Solid move with $played. You kept your pieces coordinated and maintained control of the position."
            else -> when {
                tags.any { it.startsWith("TRAPPED_PIECE:") } -> {
                    val tag = tags.first { it.startsWith("TRAPPED_PIECE:") }
                    val parts = tag.split(":")
                    val piece = if (parts.size >= 2) parts[1] else "piece"
                    val square = if (parts.size >= 3) parts[2] else ""
                    "You played $played, which leaves your $piece on $square trapped with no safe retreat. Playing $best keeps your pieces active and avoids the loss."
                }
                tags.any { it.startsWith("ALLOWS_MATE_IN_") } ->
                    "You played $played, which allows a forced checkmate against your king. Playing $best defends the key threat and keeps you in the game."
                tags.contains("HANGING_PIECE") || tags.contains("MATERIAL_LOST") ->
                    "You knew better than $played — it leaves material undefended. Playing $best keeps your pieces protected and holds the position together."
                tags.contains("EXPOSES_KING_TO_CHECK") ->
                    "You played $played, which weakens your king's shelter and invites checks. Playing $best keeps your king safe while staying active."
                tags.contains("FORK_THREAT") ->
                    "You played $played and walked into a double attack. Playing $best prevents the fork and keeps your position solid."
                ply.classification == MoveClassification.MISS ->
                    "You played $played, walking right past a stronger chance. Playing $best would have seized the advantage immediately."
                else ->
                    "You played $played, which gives up some of your edge. Playing $best is much more accurate and keeps the initiative."
            }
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
                    temperature = 0.55
                ),
                maxOutputToken = 120
            )
        )

        var output = ""
        tempConv.sendMessageStream(userPrompt).collect { chunk ->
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
