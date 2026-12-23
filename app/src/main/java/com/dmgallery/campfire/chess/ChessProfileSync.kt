package com.dmgallery.campfire

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID

object ChessProfileSync {

    private const val TAG = "ChessProfileSync"
    const val TOPIC_CHESS = "Chess"
    const val TITLE_CHESS_PROFILE = "Chess Profile"

    suspend fun syncToKb(
        database: ChatDatabase,
        puzzleRating: Int = 1200
    ): KbEntryEntity? = withContext(Dispatchers.IO) {
        try {
            val chessDao = database.chessDao()
            val kbEntryDao = database.kbEntryDao()

            val profile = ChessProfileAnalyzer.buildProfile(chessDao, puzzleRating)

            val allNotes = kbEntryDao.getAllForKb(GENERAL_KB_ID)
            val existing = allNotes.firstOrNull {
                it.topic.equals(TOPIC_CHESS, ignoreCase = true) &&
                        it.title.equals(TITLE_CHESS_PROFILE, ignoreCase = true)
            }

            val existingDiscussion = if (existing != null && existing.content.contains("### Discussion & Goals")) {
                existing.content.substringAfter("### Discussion & Goals").trim()
            } else ""

            val content = buildProfileContent(profile, existingDiscussion)

            val dataJson = JSONObject().apply {
                put("estimatedElo", profile.estimatedElo)
                put("puzzleRating", profile.puzzleRating)
                put("gamesAnalyzed", profile.gamesAnalyzed)
            }.toString()

            val now = System.currentTimeMillis()
            val entry = KbEntryEntity(
                id = existing?.id ?: UUID.randomUUID().toString(),
                kbId = GENERAL_KB_ID,
                topic = TOPIC_CHESS,
                title = TITLE_CHESS_PROFILE,
                content = content,
                pinned = existing?.pinned ?: false,
                data = dataJson,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now
            )

            kbEntryDao.save(entry)
            Log.d(TAG, "Synced Chess Profile to KB: Elo ${profile.estimatedElo}")
            entry
        } catch (t: Throwable) {
            Log.e(TAG, "Error syncing Chess Profile to KB: ${t.message}", t)
            null
        }
    }

    fun buildProfileContent(
        profile: ChessPlayerProfile,
        extraDiscussion: String = ""
    ): String {
        val sb = StringBuilder()
        sb.append("### Player Chess Profile\n")
        sb.append("- **Estimated Elo**: ").append(profile.estimatedElo)
        sb.append(" (Puzzle Rating: ").append(profile.puzzleRating).append(")\n")

        sb.append("- **Favorite Openings**: ")
        if (profile.favoriteOpenings.isNotEmpty()) {
            sb.append(profile.favoriteOpenings.joinToString(", "))
        } else {
            sb.append("Italian Game, Queen's Gambit")
        }
        sb.append("\n")

        if (profile.openingsNeedingWork.isNotEmpty()) {
            sb.append("- **Openings Needing Work**: ")
            sb.append(profile.openingsNeedingWork.joinToString(", "))
            sb.append("\n")
        }

        sb.append("- **Strengths**: ")
        if (profile.tacticalStrengths.isNotEmpty()) {
            sb.append(profile.tacticalStrengths.joinToString(", "))
        } else {
            sb.append("Opening preparation, Pin tactics")
        }
        sb.append("\n")

        sb.append("- **Weaknesses & Blindspots**:\n")
        if (profile.tacticalBlindspots.isNotEmpty()) {
            for (b in profile.tacticalBlindspots) {
                sb.append("  - ").append(b).append("\n")
            }
        } else {
            sb.append("  - Middlegame tactical awareness\n")
            sb.append("  - Defending against knight forks\n")
        }

        sb.append("- **Game Phase Breakdown**:\n")
        for ((_, stat) in profile.stageStats) {
            sb.append("  - **").append(stat.stageName).append("**: ")
            sb.append(stat.assessment)
            if (stat.movesPlayed > 0) {
                sb.append(" (").append(Math.round(stat.accuracyPct)).append("% accuracy")
                if (stat.blunderCount > 0) sb.append(", ").append(stat.blunderCount).append(" blunders")
                sb.append(")")
            }
            sb.append("\n")
        }

        if (extraDiscussion.isNotBlank()) {
            sb.append("\n### Discussion & Goals\n")
            sb.append(extraDiscussion.trim())
            sb.append("\n")
        }

        return sb.toString().trim()
    }
}
