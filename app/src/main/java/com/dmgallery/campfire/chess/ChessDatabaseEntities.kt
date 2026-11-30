package com.dmgallery.campfire

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "chess_games")
data class ChessGameEntity(
    @PrimaryKey val id: String,
    val title: String,
    val whitePlayer: String,
    val blackPlayer: String,
    val pgn: String,
    val finalFen: String,
    val result: String,
    val source: String, // "PLAYED" or "IMPORTED"
    val analysisJson: String = "",
    val whiteAccuracy: Float = 0f,
    val blackAccuracy: Float = 0f,
    val createdAt: Long
)

@Entity(tableName = "chess_puzzles")
data class ChessPuzzleEntity(
    @PrimaryKey val id: String,
    val fen: String,
    val solutionMovesUci: String, // space-separated UCI moves
    val rating: Int,
    val themes: String,
    val sourceGameId: String? = null,
    val solved: Boolean = false,
    val attempts: Int = 0
)

@Entity(tableName = "chess_openings")
data class ChessOpeningEntity(
    @PrimaryKey val id: String,
    val eco: String,
    val name: String,
    val pgnMoves: String,
    val fen: String,
    val userColor: String, // "WHITE" or "BLACK"
    val timesPracticed: Int = 0,
    val mistakes: Int = 0
)

@Entity(tableName = "puzzle_attempts")
data class PuzzleAttemptEntity(
    @PrimaryKey val id: String,
    val puzzleId: String,
    val themes: String,
    val passed: Boolean,
    val ratingChange: Int,
    val timestamp: Long
)

@Dao
interface ChessDao {
    // Games
    @Query("SELECT * FROM chess_games ORDER BY createdAt DESC")
    fun observeAllGames(): Flow<List<ChessGameEntity>>

    @Query("SELECT MAX(createdAt) FROM chess_games")
    suspend fun getLatestGameTimestamp(): Long?

    @Query("SELECT * FROM chess_games WHERE id = :id LIMIT 1")
    suspend fun getGameById(id: String): ChessGameEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveGame(game: ChessGameEntity)

    @Query("DELETE FROM chess_games WHERE id = :id")
    suspend fun deleteGame(id: String)

    // Puzzles
    @Query("SELECT COUNT(*) FROM chess_puzzles")
    suspend fun getPuzzleCount(): Int

    @Query("SELECT COUNT(*) FROM chess_puzzles")
    fun observePuzzleCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM chess_puzzles WHERE sourceGameId IS NULL AND id NOT LIKE 'p_%'")
    suspend fun getLichessPuzzleCount(): Int

    @Query("DELETE FROM chess_puzzles WHERE id LIKE 'p_%'")
    suspend fun deleteLegacySeedPuzzles()

    @Query("DELETE FROM chess_puzzles WHERE sourceGameId IS NOT NULL AND id NOT LIKE 'blunder_%' AND id NOT IN (SELECT puzzleId FROM puzzle_attempts)")
    suspend fun deleteUnsolvedLegacyBlunderPuzzles()

    @Query("SELECT * FROM chess_puzzles ORDER BY CASE WHEN sourceGameId IS NOT NULL THEN 0 ELSE 1 END, solved ASC, rating ASC LIMIT 400")
    fun observeAllPuzzles(): Flow<List<ChessPuzzleEntity>>

    @Query("SELECT * FROM chess_puzzles WHERE solved = 0 ORDER BY rating ASC LIMIT 400")
    fun observeUnsolvedPuzzles(): Flow<List<ChessPuzzleEntity>>

    @Query(
        "SELECT * FROM chess_puzzles WHERE solved = 0 " +
        "AND (:themeFilter = 'ALL' OR themes LIKE '%' || :themeFilter || '%') " +
        "ORDER BY ABS(rating - :targetRating) ASC, RANDOM() LIMIT 1"
    )
    suspend fun getNextTrainingPuzzle(targetRating: Int, themeFilter: String = "ALL"): ChessPuzzleEntity?

    @Query("SELECT * FROM chess_puzzles WHERE id = :id LIMIT 1")
    suspend fun getPuzzleById(id: String): ChessPuzzleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun savePuzzle(puzzle: ChessPuzzleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPuzzles(puzzles: List<ChessPuzzleEntity>)

    @Query("DELETE FROM chess_puzzles WHERE id = :id")
    suspend fun deletePuzzle(id: String)

    // Openings
    @Query("SELECT * FROM chess_openings ORDER BY eco ASC, name ASC")
    fun observeAllOpenings(): Flow<List<ChessOpeningEntity>>

    @Query("SELECT * FROM chess_openings WHERE id = :id LIMIT 1")
    suspend fun getOpeningById(id: String): ChessOpeningEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveOpening(opening: ChessOpeningEntity)

    @Query("DELETE FROM chess_openings WHERE id = :id")
    suspend fun deleteOpening(id: String)

    // Attempts
    @Insert
    suspend fun insertAttempt(attempt: PuzzleAttemptEntity)

    @Query("SELECT * FROM puzzle_attempts ORDER BY timestamp ASC")
    fun observeAllAttempts(): Flow<List<PuzzleAttemptEntity>>
}

val MIGRATION_12_13 = object : Migration(12, 13) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS chess_games (" +
                    "id TEXT NOT NULL PRIMARY KEY, " +
                    "title TEXT NOT NULL, " +
                    "whitePlayer TEXT NOT NULL, " +
                    "blackPlayer TEXT NOT NULL, " +
                    "pgn TEXT NOT NULL, " +
                    "finalFen TEXT NOT NULL, " +
                    "result TEXT NOT NULL, " +
                    "source TEXT NOT NULL, " +
                    "analysisJson TEXT NOT NULL DEFAULT '', " +
                    "whiteAccuracy REAL NOT NULL DEFAULT 0.0, " +
                    "blackAccuracy REAL NOT NULL DEFAULT 0.0, " +
                    "createdAt INTEGER NOT NULL)"
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS chess_puzzles (" +
                    "id TEXT NOT NULL PRIMARY KEY, " +
                    "fen TEXT NOT NULL, " +
                    "solutionMovesUci TEXT NOT NULL, " +
                    "rating INTEGER NOT NULL, " +
                    "themes TEXT NOT NULL, " +
                    "sourceGameId TEXT, " +
                    "solved INTEGER NOT NULL DEFAULT 0, " +
                    "attempts INTEGER NOT NULL DEFAULT 0)"
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS chess_openings (" +
                    "id TEXT NOT NULL PRIMARY KEY, " +
                    "eco TEXT NOT NULL, " +
                    "name TEXT NOT NULL, " +
                    "pgnMoves TEXT NOT NULL, " +
                    "fen TEXT NOT NULL, " +
                    "userColor TEXT NOT NULL, " +
                    "timesPracticed INTEGER NOT NULL DEFAULT 0, " +
                    "mistakes INTEGER NOT NULL DEFAULT 0)"
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS puzzle_attempts (" +
                    "id TEXT NOT NULL PRIMARY KEY, " +
                    "puzzleId TEXT NOT NULL, " +
                    "themes TEXT NOT NULL, " +
                    "passed INTEGER NOT NULL, " +
                    "ratingChange INTEGER NOT NULL, " +
                    "timestamp INTEGER NOT NULL)"
        )
    }
}
