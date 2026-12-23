package com.dmgallery.campfire

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import java.util.Locale

data class StageStat(
    val stageName: String, // "Opening", "Middlegame", "Endgame"
    val movesPlayed: Int,
    val accuracyPct: Float,
    val blunderCount: Int,
    val assessment: String
)

data class ChessPlayerProfile(
    val estimatedElo: Int,
    val puzzleRating: Int,
    val gamesAnalyzed: Int,
    val favoriteOpenings: List<String>,
    val openingsNeedingWork: List<String>,
    val stageStats: Map<String, StageStat>,
    val tacticalStrengths: List<String>,
    val tacticalBlindspots: List<String>
)

object ChessProfileAnalyzer {

    suspend fun buildProfile(
        chessDao: ChessDao,
        userPuzzleRating: Int
    ): ChessPlayerProfile = withContext(Dispatchers.IO) {
        val games = chessDao.observeAllGames().firstOrNull().orEmpty()
        val openings = chessDao.observeAllOpenings().firstOrNull().orEmpty()
        val attempts = chessDao.observeAllAttempts().firstOrNull().orEmpty()

        buildProfileFromData(games, openings, attempts, userPuzzleRating)
    }

    fun buildProfileFromData(
        games: List<ChessGameEntity>,
        openings: List<ChessOpeningEntity>,
        attempts: List<PuzzleAttemptEntity>,
        userPuzzleRating: Int
    ): ChessPlayerProfile {
        // 1. Analyze Openings
        val practicedOpenings = openings.filter { it.timesPracticed > 0 }
            .sortedByDescending { it.timesPracticed }

        val favoriteOpenings = practicedOpenings
            .filter { (it.timesPracticed - it.mistakes) >= 0 && (it.mistakes.toFloat() / it.timesPracticed.coerceAtLeast(1)) <= 0.35f }
            .map { "${it.name} (${it.timesPracticed} drills)" }
            .ifEmpty {
                practicedOpenings.take(2).map { it.name }
            }

        val openingsNeedingWork = practicedOpenings
            .filter { it.mistakes > 0 && (it.mistakes.toFloat() / it.timesPracticed.coerceAtLeast(1)) > 0.35f }
            .map { "${it.name} (${it.mistakes} mistakes)" }

        // 2. Tactical Strengths & Weaknesses from Puzzles
        val themeStats = mutableMapOf<String, Pair<Int, Int>>() // theme -> (total, passed)
        for (att in attempts) {
            val rawTokens = if (att.themes.contains(",") || att.themes.contains(";")) {
                att.themes.split(",", ";")
            } else {
                att.themes.split(Regex("\\s+"))
            }
            val themes = rawTokens.map { it.trim() }.filter { it.isNotBlank() }
            for (t in themes) {
                val normalized = normalizeTheme(t)
                val curr = themeStats.getOrDefault(normalized, Pair(0, 0))
                themeStats[normalized] = Pair(curr.first + 1, curr.second + (if (att.passed) 1 else 0))
            }
        }

        val puzzleStrengths = themeStats.filter { it.value.first >= 2 && (it.value.second.toFloat() / it.value.first) >= 0.6f }
            .map { "${it.key} (${Math.round(it.value.second.toFloat() / it.value.first * 100)}%)" }
            .take(3)

        val puzzleWeaknesses = themeStats.filter { it.value.first >= 2 && (it.value.second.toFloat() / it.value.first) < 0.6f }
            .map { "${it.key} (${Math.round(it.value.second.toFloat() / it.value.first * 100)}% solve rate)" }
            .take(3)

        // 3. Stage Performance & Game Blunders
        var openingMoves = 0
        var openingBlunders = 0
        var openingAccSum = 0f

        var middleMoves = 0
        var middleBlunders = 0
        var middleAccSum = 0f

        var endMoves = 0
        var endBlunders = 0
        var endAccSum = 0f

        val gameBlunderTags = mutableMapOf<String, Int>()
        var analyzedGamesCount = 0
        var totalPlayerAccSum = 0f
        var totalPlayerAccGames = 0

        for (g in games) {
            val isUserWhite = g.whitePlayer.equals("You", ignoreCase = true) || g.whitePlayer.equals("Player", ignoreCase = true)
            val isUserBlack = g.blackPlayer.equals("You", ignoreCase = true) || g.blackPlayer.equals("Player", ignoreCase = true)
            val userColor = if (isUserBlack) "BLACK" else "WHITE"

            if (g.whiteAccuracy > 0f || g.blackAccuracy > 0f) {
                totalPlayerAccSum += if (userColor == "WHITE") g.whiteAccuracy else g.blackAccuracy
                totalPlayerAccGames++
            }

            if (g.analysisJson.isBlank()) continue
            val analysis = FullGameAnalysis.fromJson(g.analysisJson, userColor) ?: continue
            analyzedGamesCount++

            for (ply in analysis.plyAnalysisList) {
                if (!analysis.isPlayerPly(ply.ply)) continue

                val isBlunder = ply.classification == MoveClassification.BLUNDER ||
                        ply.classification == MoveClassification.MISTAKE ||
                        ply.classification == MoveClassification.MISS

                val moveAcc = calculatePlyAccuracy(ply)

                when {
                    ply.ply <= 20 -> { // Opening (moves 1-10)
                        openingMoves++
                        openingAccSum += moveAcc
                        if (isBlunder) openingBlunders++
                    }
                    ply.ply <= 40 -> { // Middlegame (moves 11-20)
                        middleMoves++
                        middleAccSum += moveAcc
                        if (isBlunder) middleBlunders++
                    }
                    else -> { // Endgame (moves 21+)
                        endMoves++
                        endAccSum += moveAcc
                        if (isBlunder) endBlunders++
                    }
                }

                if (isBlunder) {
                    for (tag in ply.tacticalTags) {
                        val simpleTag = when {
                            tag.startsWith("HANGING_PIECE") -> "Hanging undefended pieces"
                            tag.startsWith("FORK_THREAT") -> "Vulnerable to knight forks"
                            tag.startsWith("TRAPPED_PIECE") -> "Allowing pieces to get trapped"
                            tag.startsWith("EXPOSES_KING_TO_CHECK") -> "Exposing king to check"
                            tag.startsWith("ALLOWS_MATE") -> "Missing mating threats"
                            tag.startsWith("MATERIAL_LOST") -> "Tactical material loss"
                            else -> null
                        }
                        if (simpleTag != null) {
                            gameBlunderTags[simpleTag] = gameBlunderTags.getOrDefault(simpleTag, 0) + 1
                        }
                    }
                }
            }
        }

        val openingAcc = if (openingMoves > 0) openingAccSum / openingMoves else 80f
        val middleAcc = if (middleMoves > 0) middleAccSum / middleMoves else 70f
        val endAcc = if (endMoves > 0) endAccSum / endMoves else 65f

        val stageStats = mapOf(
            "Opening" to StageStat(
                stageName = "Opening",
                movesPlayed = openingMoves,
                accuracyPct = openingAcc,
                blunderCount = openingBlunders,
                assessment = assessStage("Opening", openingAcc, openingBlunders, openingMoves)
            ),
            "Middlegame" to StageStat(
                stageName = "Middlegame",
                movesPlayed = middleMoves,
                accuracyPct = middleAcc,
                blunderCount = middleBlunders,
                assessment = assessStage("Middlegame", middleAcc, middleBlunders, middleMoves)
            ),
            "Endgame" to StageStat(
                stageName = "Endgame",
                movesPlayed = endMoves,
                accuracyPct = endAcc,
                blunderCount = endBlunders,
                assessment = assessStage("Endgame", endAcc, endBlunders, endMoves)
            )
        )

        // Combine game blunder blindspots and puzzle weaknesses
        val combinedBlindspots = mutableListOf<String>()
        val topGameBlindspots = gameBlunderTags.entries.sortedByDescending { it.value }.map { "${it.key} (${it.value} times in games)" }
        combinedBlindspots.addAll(topGameBlindspots.take(2))
        combinedBlindspots.addAll(puzzleWeaknesses)
        if (combinedBlindspots.isEmpty()) {
            if (middleAcc < 70f) combinedBlindspots.add("Middlegame tactical awareness")
            if (endAcc < 65f) combinedBlindspots.add("Endgame technique")
        }

        val combinedStrengths = mutableListOf<String>()
        combinedStrengths.addAll(puzzleStrengths)
        if (openingAcc >= 80f && openingMoves >= 5) {
            combinedStrengths.add("Opening preparation (${Math.round(openingAcc)}% accuracy)")
        }
        if (combinedStrengths.isEmpty()) {
            combinedStrengths.add("Solid opening development")
        }

        // 4. Estimate Elo
        val avgGameAcc = if (totalPlayerAccGames > 0) totalPlayerAccSum / totalPlayerAccGames else 0f
        val estimatedElo = calculateEstimatedElo(userPuzzleRating, avgGameAcc, analyzedGamesCount)

        return ChessPlayerProfile(
            estimatedElo = estimatedElo,
            puzzleRating = userPuzzleRating,
            gamesAnalyzed = analyzedGamesCount,
            favoriteOpenings = favoriteOpenings.ifEmpty { listOf("Italian Game", "Queen's Gambit") },
            openingsNeedingWork = openingsNeedingWork,
            stageStats = stageStats,
            tacticalStrengths = combinedStrengths.distinct().take(3),
            tacticalBlindspots = combinedBlindspots.distinct().take(3)
        )
    }

    private fun normalizeTheme(theme: String): String = when {
        theme.contains("fork", ignoreCase = true) -> "Fork tactics"
        theme.contains("pin", ignoreCase = true) -> "Pin tactics"
        theme.contains("skewer", ignoreCase = true) -> "Skewer tactics"
        theme.contains("discovered", ignoreCase = true) -> "Discovered attacks"
        theme.contains("mate", ignoreCase = true) -> "Checkmate patterns"
        theme.contains("hanging", ignoreCase = true) -> "Punishing hanging pieces"
        theme.contains("deflection", ignoreCase = true) -> "Deflections"
        theme.contains("endgame", ignoreCase = true) -> "Endgame conversions"
        else -> theme.replaceFirstChar { it.titlecase(Locale.US) }
    }

    private fun calculatePlyAccuracy(ply: PlyAnalysis): Float = when (ply.classification) {
        MoveClassification.BRILLIANT -> 100f
        MoveClassification.GREAT -> 98f
        MoveClassification.BEST -> 95f
        MoveClassification.EXCELLENT -> 90f
        MoveClassification.BOOK -> 95f
        MoveClassification.GOOD -> 80f
        MoveClassification.INACCURACY -> 55f
        MoveClassification.MISTAKE -> 30f
        MoveClassification.MISS -> 20f
        MoveClassification.BLUNDER -> 5f
    }

    private fun assessStage(stage: String, acc: Float, blunders: Int, moves: Int): String = when {
        moves == 0 -> "Untested"
        acc >= 82f && blunders == 0 -> "Strong"
        acc >= 75f -> "Solid"
        acc >= 65f -> "Decent"
        else -> "Blindspot (needs work)"
    }

    fun calculateEstimatedElo(puzzleRating: Int, avgGameAcc: Float, gamesCount: Int): Int {
        if (gamesCount == 0) return puzzleRating.coerceIn(600, 2800)

        // Formula blending puzzle performance and game play accuracy
        val accBasedElo = (avgGameAcc * 25.0f - 550f).coerceIn(600f, 2600f)
        val blended = (puzzleRating * 0.45f + accBasedElo * 0.55f).toInt()
        return blended.coerceIn(600, 2800)
    }

    fun getStageForPly(ply: Int): String = when {
        ply <= 20 -> "Opening"
        ply <= 40 -> "Middlegame"
        else -> "Endgame"
    }
}
