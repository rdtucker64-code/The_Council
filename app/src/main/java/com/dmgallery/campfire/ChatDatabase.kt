package com.dmgallery.campfire

import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.RoomDatabase
import androidx.room3.migration.Migration
import androidx.room3.Index
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import kotlinx.coroutines.flow.Flow
import com.dmgallery.campfire.estimator.*

@Entity(tableName = "profiles")
data class ProfileEntity(
    @PrimaryKey val id: String,
    val name: String,
    val systemPrompt: String,
    val createdAt: Long,
    val thinkingEnabled: Boolean = true,
    val mtpEnabled: Boolean = true,
    val temperature: Float = 0.7f,
    val topK: Int = 40,
    val topP: Float = 0.95f,
    val maxTokens: Int = 1024,
    val contextWindowSize: Int = 4096,
    val toolsEnabled: Boolean = false,
    val webSearchEnabled: Boolean = false,
    val kiwixEnabled: Boolean = false,
    val kiwixCategories: String = "",
    val kbEnabled: Boolean = false
)

@Entity(tableName = "chats")
data class ChatEntity(
    @PrimaryKey val id: String,
    val title: String,
    val profileId: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val campaignId: String? = null,
    val summary: String = "",
    val summarizedUpTo: Long = 0
)

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey val id: String,
    val chatId: String,
    val fromUser: Boolean,
    val text: String,
    val stats: String = "",
    val createdAt: Long,
    val thinking: String = "",
    val imagePath: String = ""
)


@Dao
interface ProfileDao {
    @Query("SELECT * FROM profiles ORDER BY name")
    fun observeAll(): Flow<List<ProfileEntity>>

    @Query("SELECT * FROM profiles WHERE id = :profileId LIMIT 1")
    suspend fun getById(profileId: String): ProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(profile: ProfileEntity)

    @Query("DELETE FROM profiles WHERE id = :profileId")
    suspend fun delete(profileId: String)
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM chats ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ChatEntity>>

    @Query("SELECT * FROM chats WHERE id = :chatId LIMIT 1")
    suspend fun getById(chatId: String): ChatEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(chat: ChatEntity)

    @Query("DELETE FROM chats WHERE id = :chatId")
    suspend fun delete(chatId: String)

    @Query("DELETE FROM chats WHERE id NOT IN (SELECT DISTINCT chatId FROM messages)")
    suspend fun deleteEmptyChats()

    @Query("SELECT * FROM chats WHERE campaignId IS NULL ORDER BY updatedAt DESC")
    fun observeGeneral(): Flow<List<ChatEntity>>

    @Query("SELECT * FROM chats WHERE campaignId = :campaignId ORDER BY updatedAt DESC")
    fun observeForCampaign(campaignId: String): Flow<List<ChatEntity>>

    @Query("DELETE FROM chats WHERE campaignId = :campaignId")
    suspend fun deleteForCampaign(campaignId: String)
}

@Dao
interface MessageDao {
    @Query(
        "SELECT * FROM messages " +
                "WHERE chatId = :chatId ORDER BY createdAt ASC"
    )
    fun observeForChat(chatId: String): Flow<List<MessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(message: MessageEntity)

    @Query("DELETE FROM messages WHERE chatId = :chatId")
    suspend fun deleteForChat(chatId: String)
    @Query("DELETE FROM messages WHERE chatId IN (SELECT id FROM chats WHERE campaignId = :campaignId)")
    suspend fun deleteForCampaign(campaignId: String)
    @Query("DELETE FROM messages WHERE id = :messageId")
    suspend fun deleteById(messageId: String)
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE profiles ADD COLUMN kiwixEnabled INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE profiles ADD COLUMN kiwixCategories TEXT NOT NULL DEFAULT ''")
    }
}

@Database(
    entities = [
        ProfileEntity::class,
        ChatEntity::class,
        MessageEntity::class,
        KiwixBookEntity::class,
        KiwixCategoryEntity::class,
        KbEntryEntity::class,
        CampaignEntity::class,
        CharacterEntity::class,
        ChessGameEntity::class,
        ChessPuzzleEntity::class,
        ChessOpeningEntity::class,
        PuzzleAttemptEntity::class,
        RelationEntity::class,
        // ── estimator ──
        ProjectEntity::class,
        EstimateEntity::class,
        EstimateLineEntity::class,
        EstimateFeeEntity::class,
        ScopeItemEntity::class,
        ReceiptEntity::class,
        ReceiptItemEntity::class,
        ProjectPhotoEntity::class,
        CostBookEntity::class,
        PriceObservationEntity::class,
        TakeoffInputEntity::class,
        GenerationRunEntity::class,
        YearArchiveEntity::class,
        // ── story state (v21) ──
        StoryStateEntity::class,
        LocationEntity::class,
        LocationEdgeEntity::class,
        NpcEntity::class,
        FactionEntity::class,
        QuestEntity::class,
        QuestStepEntity::class,
        ClueEntity::class,
        StoryEventEntity::class,
        ProposalEntity::class
    ],
    version = 23
)
abstract class ChatDatabase : RoomDatabase() {
    abstract fun profileDao(): ProfileDao
    abstract fun chatDao(): ChatDao
    abstract fun messageDao(): MessageDao
    abstract fun kiwixBookDao(): KiwixBookDao
    abstract fun kiwixCategoryDao(): KiwixCategoryDao
    abstract fun kbEntryDao(): KbEntryDao
    abstract fun relationDao(): RelationDao

    abstract fun campaignDao(): CampaignDao
    abstract fun characterDao(): CharacterDao
    abstract fun chessDao(): ChessDao
    abstract fun storyDao(): StoryDao

    // ── estimator ──
    abstract fun projectDao(): ProjectDao
    abstract fun estimateDao(): EstimateDao
    abstract fun estimateLineDao(): EstimateLineDao
    abstract fun estimateFeeDao(): EstimateFeeDao
    abstract fun scopeItemDao(): ScopeItemDao
    abstract fun receiptDao(): ReceiptDao
    abstract fun receiptItemDao(): ReceiptItemDao
    abstract fun projectPhotoDao(): ProjectPhotoDao
    abstract fun costBookDao(): CostBookDao
    abstract fun priceObservationDao(): PriceObservationDao
    abstract fun takeoffInputDao(): TakeoffInputDao
    abstract fun generationRunDao(): GenerationRunDao
    abstract fun yearArchiveDao(): YearArchiveDao
}

val MIGRATION_13_14 = object : Migration(13, 14) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE messages ADD COLUMN imagePath TEXT NOT NULL DEFAULT ''")
    }
}

val MIGRATION_14_15 = object : Migration(14, 15) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE profiles ADD COLUMN toolsEnabled INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE profiles ADD COLUMN webSearchEnabled INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE profiles ADD COLUMN kbEnabled INTEGER NOT NULL DEFAULT 0")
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

val MIGRATION_15_16 = object : Migration(15, 16) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("CREATE TABLE IF NOT EXISTS kiwix_categories (name TEXT NOT NULL PRIMARY KEY)")
        connection.execSQL("INSERT OR IGNORE INTO kiwix_categories (name) VALUES ('General')")
        connection.execSQL("INSERT OR IGNORE INTO kiwix_categories (name) VALUES ('Shop')")
        connection.execSQL("INSERT OR IGNORE INTO kiwix_categories (name) VALUES ('Medical')")
    }
}

@Entity(tableName = "kiwix_categories")
data class KiwixCategoryEntity(
    @PrimaryKey val name: String
)

@Dao
interface KiwixCategoryDao {
    @Query("SELECT * FROM kiwix_categories ORDER BY name")
    fun observeAll(): Flow<List<KiwixCategoryEntity>>

    @Query("SELECT * FROM kiwix_categories ORDER BY name")
    suspend fun getAllList(): List<KiwixCategoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(entity: KiwixCategoryEntity)

    @Query("DELETE FROM kiwix_categories WHERE name = :name")
    suspend fun delete(name: String)
}
@Entity(tableName = "kiwix_book_categories")
data class KiwixBookEntity(
    @PrimaryKey val bookName: String,
    val category: String
)

@Dao
interface KiwixBookDao {
    @Query("SELECT * FROM kiwix_book_categories")
    fun observeAll(): Flow<List<KiwixBookEntity>>

    @Query("SELECT * FROM kiwix_book_categories")
    suspend fun getAllList(): List<KiwixBookEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(entity: KiwixBookEntity)

    @Query("DELETE FROM kiwix_book_categories WHERE bookName = :bookName")
    suspend fun deleteByBookName(bookName: String)
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS kiwix_book_categories (" +
                    "bookName TEXT NOT NULL PRIMARY KEY, " +
                    "category TEXT NOT NULL)"
        )
    }
}
@Entity(
    tableName = "kb_entries",
    indices = [Index("kbId")]
)
data class KbEntryEntity(
    @PrimaryKey val id: String,
    val kbId: String,
    val topic: String,
    val title: String,
    val content: String,
    val pinned: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    val data: String = ""
)

@Dao
interface KbEntryDao {
    @Query("SELECT * FROM kb_entries WHERE kbId = :kbId ORDER BY topic, title")
    fun observeForKb(kbId: String): Flow<List<KbEntryEntity>>

    @Query("SELECT * FROM kb_entries WHERE kbId = :kbId ORDER BY updatedAt DESC")
    suspend fun getAllForKb(kbId: String): List<KbEntryEntity>

    @Query("SELECT * FROM kb_entries WHERE id = :id AND kbId = :kbId LIMIT 1")
    suspend fun getById(id: String, kbId: String): KbEntryEntity?

    @Query("SELECT * FROM kb_entries WHERE kbId = :kbId AND pinned = 1")
    suspend fun getPinned(kbId: String): List<KbEntryEntity>

    @Query(
        "SELECT * FROM kb_entries WHERE kbId = :kbId AND " +
                "(title LIKE :pattern OR topic LIKE :pattern OR content LIKE :pattern) " +
                "ORDER BY updatedAt DESC LIMIT :limit"
    )
    suspend fun search(kbId: String, pattern: String, limit: Int): List<KbEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(entry: KbEntryEntity)

    @Query("DELETE FROM kb_entries WHERE id = :id AND kbId = :kbId")
    suspend fun delete(id: String, kbId: String)
    @Query("DELETE FROM kb_entries WHERE kbId = :kbId")
    suspend fun deleteAllForKb(kbId: String)
}

@Entity(
    tableName = "relations",
    indices = [Index("kbId")]
)
data class RelationEntity(
    @PrimaryKey val id: String,
    val kbId: String,
    val fromName: String,
    val rel: String,
    val toName: String,
    val secret: Boolean = false,
    val note: String = "",
    val createdAt: Long,
    val updatedAt: Long
)

@Dao
interface RelationDao {
    @Query("SELECT * FROM relations WHERE kbId = :kbId ORDER BY updatedAt DESC")
    fun observeForKb(kbId: String): Flow<List<RelationEntity>>

    @Query("SELECT * FROM relations WHERE kbId = :kbId ORDER BY updatedAt DESC")
    suspend fun getAllForKb(kbId: String): List<RelationEntity>

    @Query(
        "SELECT * FROM relations WHERE kbId = :kbId AND " +
                "(LOWER(fromName) IN (:namesLower) OR LOWER(toName) IN (:namesLower)) " +
                "ORDER BY updatedAt DESC LIMIT :limit"
    )
    suspend fun getTouching(kbId: String, namesLower: List<String>, limit: Int): List<RelationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(relation: RelationEntity)

    @Query("DELETE FROM relations WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM relations WHERE kbId = :kbId")
    suspend fun deleteAllForKb(kbId: String)
}

val MIGRATION_16_17 = object : Migration(16, 17) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE kb_entries ADD COLUMN data TEXT NOT NULL DEFAULT ''")
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS relations (" +
                    "id TEXT NOT NULL PRIMARY KEY, " +
                    "kbId TEXT NOT NULL, " +
                    "fromName TEXT NOT NULL, " +
                    "rel TEXT NOT NULL, " +
                    "toName TEXT NOT NULL, " +
                    "secret INTEGER NOT NULL DEFAULT 0, " +
                    "note TEXT NOT NULL DEFAULT '', " +
                    "createdAt INTEGER NOT NULL, " +
                    "updatedAt INTEGER NOT NULL)"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_relations_kbId ON relations(kbId)")
    }
}

val MIGRATION_6_7 = object : Migration(6, 7) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS kb_entries (" +
                    "id TEXT NOT NULL PRIMARY KEY, " +
                    "kbId TEXT NOT NULL, " +
                    "topic TEXT NOT NULL, " +
                    "title TEXT NOT NULL, " +
                    "content TEXT NOT NULL, " +
                    "pinned INTEGER NOT NULL, " +
                    "createdAt INTEGER NOT NULL, " +
                    "updatedAt INTEGER NOT NULL)"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_kb_entries_kbId ON kb_entries(kbId)")
    }
}
@Entity(tableName = "campaigns")
data class CampaignEntity(
    @PrimaryKey val id: String,
    val name: String,
    val premise: String,
    val createdAt: Long,
    val updatedAt: Long,
    val buildState: String = ""
)

@Dao
interface CampaignDao {
    @Query("SELECT * FROM campaigns ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<CampaignEntity>>

    @Query("SELECT * FROM campaigns WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): CampaignEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(campaign: CampaignEntity)

    @Query("DELETE FROM campaigns WHERE id = :id")
    suspend fun delete(id: String)
}

val MIGRATION_7_8 = object : Migration(7, 8) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS campaigns (" +
                    "id TEXT NOT NULL PRIMARY KEY, " +
                    "name TEXT NOT NULL, " +
                    "premise TEXT NOT NULL, " +
                    "createdAt INTEGER NOT NULL, " +
                    "updatedAt INTEGER NOT NULL)"
        )
        connection.execSQL("ALTER TABLE chats ADD COLUMN campaignId TEXT")
    }
}
val MIGRATION_8_9 = object : Migration(8, 9) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE chats ADD COLUMN summary TEXT NOT NULL DEFAULT ''")
        connection.execSQL("ALTER TABLE chats ADD COLUMN summarizedUpTo INTEGER NOT NULL DEFAULT 0")
    }
}
val MIGRATION_9_10 = object : Migration(9, 10) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE messages ADD COLUMN thinking TEXT NOT NULL DEFAULT ''")
    }
}
val MIGRATION_10_11 = object : Migration(10, 11) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE campaigns ADD COLUMN buildState TEXT NOT NULL DEFAULT ''")
    }
}

@Entity(tableName = "characters")
data class CharacterEntity(
    @PrimaryKey val campaignId: String,
    val json: String,
    val updatedAt: Long
)

@Dao
interface CharacterDao {
    @Query("SELECT * FROM characters WHERE campaignId = :campaignId LIMIT 1")
    suspend fun getForCampaign(campaignId: String): CharacterEntity?

    @Query("SELECT * FROM characters WHERE campaignId = :campaignId LIMIT 1")
    fun observeForCampaign(campaignId: String): Flow<CharacterEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(character: CharacterEntity)

    @Query("DELETE FROM characters WHERE campaignId = :campaignId")
    suspend fun deleteForCampaign(campaignId: String)
}

val MIGRATION_11_12 = object : Migration(11, 12) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS characters (" +
                    "campaignId TEXT NOT NULL PRIMARY KEY, " +
                    "json TEXT NOT NULL, " +
                    "updatedAt INTEGER NOT NULL)"
        )
    }
}