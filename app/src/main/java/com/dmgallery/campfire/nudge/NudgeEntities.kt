package com.dmgallery.campfire.nudge

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Upsert
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "personal_projects")
data class PersonalProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val note: String = "",
    val scheduleDow: Int? = null,
    val scheduleMinute: Int? = null,
    val repeats: Boolean = true,
    val scheduleEnabled: Boolean = false,
    val muted: Boolean = false,
    val snoozedUntil: Long = 0L,
    val archived: Boolean = false,
    val createdAt: Long
)

@Entity(tableName = "todo_items")
data class TodoItemEntity(
    @PrimaryKey val id: String,
    val text: String,
    val done: Boolean = false,
    val snoozedUntil: Long = 0L,
    val lastSuggestedAt: Long = 0L,
    val createdAt: Long
)

@Entity(tableName = "nudge_state")
data class NudgeStateEntity(
    @PrimaryKey val key: String,
    val ignoredCount: Int = 0,
    val lastSentAt: Long = 0L,
    val snoozedUntil: Long = 0L,
    val muted: Boolean = false
)

@Entity(tableName = "nudge_log")
data class NudgeLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val type: String,
    val key: String,
    val at: Long,
    val outcome: String,
    val countsTowardCap: Boolean = true
)

@Entity(tableName = "brief_feeds")
data class BriefFeedEntity(
    @PrimaryKey val url: String,
    val title: String,
    val enabled: Boolean = true
)

@Entity(tableName = "briefs")
data class BriefEntity(
    @PrimaryKey val day: String,
    val itemsJson: String,
    val createdAt: Long,
    val backend: String
)

@Dao
interface PersonalProjectDao {
    @Query("SELECT * FROM personal_projects WHERE archived = 0 ORDER BY createdAt DESC")
    fun observeActive(): Flow<List<PersonalProjectEntity>>

    @Query("SELECT * FROM personal_projects WHERE archived = 0")
    suspend fun getAllActive(): List<PersonalProjectEntity>

    @Query("SELECT * FROM personal_projects WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PersonalProjectEntity?

    @Upsert
    suspend fun upsert(project: PersonalProjectEntity)

    @Query("UPDATE personal_projects SET muted = :muted WHERE id = :id")
    suspend fun setMuted(id: String, muted: Boolean)

    @Query("UPDATE personal_projects SET snoozedUntil = :until WHERE id = :id")
    suspend fun setSnoozedUntil(id: String, until: Long)

    @Query("DELETE FROM personal_projects WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface TodoItemDao {
    @Query("SELECT * FROM todo_items ORDER BY done ASC, createdAt ASC")
    fun observeAll(): Flow<List<TodoItemEntity>>

    @Query("SELECT * FROM todo_items WHERE done = 0 AND snoozedUntil <= :now ORDER BY lastSuggestedAt ASC, createdAt ASC LIMIT 1")
    suspend fun pickNextCandidate(now: Long): TodoItemEntity?

    @Query("SELECT * FROM todo_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): TodoItemEntity?

    @Upsert
    suspend fun upsert(item: TodoItemEntity)

    @Query("UPDATE todo_items SET done = :done WHERE id = :id")
    suspend fun setDone(id: String, done: Boolean)

    @Query("UPDATE todo_items SET snoozedUntil = :until WHERE id = :id")
    suspend fun setSnoozedUntil(id: String, until: Long)

    @Query("UPDATE todo_items SET lastSuggestedAt = :at WHERE id = :id")
    suspend fun markSuggested(id: String, at: Long)

    @Query("DELETE FROM todo_items WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface NudgeStateDao {
    @Query("SELECT * FROM nudge_state WHERE `key` = :key LIMIT 1")
    suspend fun get(key: String): NudgeStateEntity?

    @Query("SELECT * FROM nudge_state")
    fun observeAll(): Flow<List<NudgeStateEntity>>

    @Upsert
    suspend fun upsert(state: NudgeStateEntity)

    @Query("DELETE FROM nudge_state WHERE `key` = :key")
    suspend fun delete(key: String)
}

@Dao
interface NudgeLogDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: NudgeLogEntity)

    @Query("SELECT COUNT(*) FROM nudge_log WHERE outcome = 'sent' AND countsTowardCap = 1 AND at >= :sinceMillis")
    suspend fun countSentCapSince(sinceMillis: Long): Int

    @Query("SELECT * FROM nudge_log ORDER BY at DESC LIMIT :limit")
    fun observeRecent(limit: Int = 50): Flow<List<NudgeLogEntity>>

    @Query("SELECT * FROM nudge_log ORDER BY at DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 50): List<NudgeLogEntity>

    @Query("DELETE FROM nudge_log WHERE at < :beforeMillis")
    suspend fun pruneBefore(beforeMillis: Long)
}

@Dao
interface BriefFeedDao {
    @Query("SELECT * FROM brief_feeds ORDER BY title ASC")
    fun observeAll(): Flow<List<BriefFeedEntity>>

    @Query("SELECT * FROM brief_feeds WHERE enabled = 1 ORDER BY title ASC")
    suspend fun getEnabled(): List<BriefFeedEntity>

    @Upsert
    suspend fun upsert(feed: BriefFeedEntity)

    @Query("UPDATE brief_feeds SET enabled = :enabled WHERE url = :url")
    suspend fun setEnabled(url: String, enabled: Boolean)

    @Query("DELETE FROM brief_feeds WHERE url = :url")
    suspend fun delete(url: String)
}

@Dao
interface BriefDao {
    @Query("SELECT * FROM briefs WHERE day = :day LIMIT 1")
    fun observeForDay(day: String): Flow<BriefEntity?>

    @Query("SELECT * FROM briefs WHERE day = :day LIMIT 1")
    suspend fun getForDay(day: String): BriefEntity?

    @Upsert
    suspend fun upsert(brief: BriefEntity)

    @Query("DELETE FROM briefs WHERE day < :beforeDay")
    suspend fun pruneBefore(beforeDay: String)
}

val MIGRATION_26_27 = object : Migration(26, 27) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `personal_projects` (" +
                "`id` TEXT NOT NULL, `name` TEXT NOT NULL, `note` TEXT NOT NULL, " +
                "`scheduleDow` INTEGER, `scheduleMinute` INTEGER, `repeats` INTEGER NOT NULL, " +
                "`scheduleEnabled` INTEGER NOT NULL, `muted` INTEGER NOT NULL, " +
                "`snoozedUntil` INTEGER NOT NULL, `archived` INTEGER NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `todo_items` (" +
                "`id` TEXT NOT NULL, `text` TEXT NOT NULL, `done` INTEGER NOT NULL, " +
                "`snoozedUntil` INTEGER NOT NULL, `lastSuggestedAt` INTEGER NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `nudge_state` (" +
                "`key` TEXT NOT NULL, `ignoredCount` INTEGER NOT NULL, `lastSentAt` INTEGER NOT NULL, " +
                "`snoozedUntil` INTEGER NOT NULL, `muted` INTEGER NOT NULL, PRIMARY KEY(`key`))"
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `nudge_log` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, " +
                "`key` TEXT NOT NULL, `at` INTEGER NOT NULL, `outcome` TEXT NOT NULL, " +
                "`countsTowardCap` INTEGER NOT NULL)"
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `brief_feeds` (" +
                "`url` TEXT NOT NULL, `title` TEXT NOT NULL, `enabled` INTEGER NOT NULL, PRIMARY KEY(`url`))"
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `briefs` (" +
                "`day` TEXT NOT NULL, `itemsJson` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                "`backend` TEXT NOT NULL, PRIMARY KEY(`day`))"
        )
    }
}
