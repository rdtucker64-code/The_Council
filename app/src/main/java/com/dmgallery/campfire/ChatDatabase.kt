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
import com.dmgallery.campfire.nudge.*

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
    val kbEnabled: Boolean = false,
    // webSearchEnabled doubles as the "Web Access" toggle; kiwixEnabled mirrors smartSearchEnabled.
    val smartSearchEnabled: Boolean = false,
    val contactsEnabled: Boolean = false,
    val phoneToolsEnabled: Boolean = false,
    val imageGenEnabled: Boolean = false,
    val musicGenEnabled: Boolean = false,
    val sessionNotesEnabled: Boolean = true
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
    val summarizedUpTo: Long = 0,
    val sessionNotes: String = ""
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
        LocationEventEntity::class,
        ProposalEntity::class,
        PlayerStateEntity::class,
        SettlementEntity::class,
        ShopEntity::class,
        JobEntity::class,
        RoomMapEntity::class,
        TroopEntity::class,
        // ── nudges & brief (v27) ──
        PersonalProjectEntity::class,
        TodoItemEntity::class,
        NudgeStateEntity::class,
        NudgeLogEntity::class,
        BriefFeedEntity::class,
        BriefEntity::class
    ],
    version = 36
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
    abstract fun playerStateDao(): PlayerStateDao
    abstract fun settlementDao(): SettlementDao
    abstract fun shopDao(): ShopDao
    abstract fun jobDao(): JobDao
    abstract fun roomMapDao(): RoomMapDao
    abstract fun troopDao(): TroopDao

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

    // ── nudges & brief ──
    abstract fun personalProjectDao(): PersonalProjectDao
    abstract fun todoItemDao(): TodoItemDao
    abstract fun nudgeStateDao(): NudgeStateDao
    abstract fun nudgeLogDao(): NudgeLogDao
    abstract fun briefFeedDao(): BriefFeedDao
    abstract fun briefDao(): BriefDao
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
    val buildState: String = "",
    val canonJson: String = "",
    val skinJson: String = ""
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

val MIGRATION_23_24 = object : Migration(23, 24) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("CREATE TABLE IF NOT EXISTS `player_states` (`campaignId` TEXT NOT NULL, `name` TEXT NOT NULL, `race` TEXT NOT NULL, `className` TEXT NOT NULL, `level` INTEGER NOT NULL, `xp` INTEGER NOT NULL, `hpCurrent` INTEGER NOT NULL, `hpMax` INTEGER NOT NULL, `armorClass` INTEGER NOT NULL, `str` INTEGER NOT NULL, `dex` INTEGER NOT NULL, `con` INTEGER NOT NULL, `intScore` INTEGER NOT NULL, `wis` INTEGER NOT NULL, `cha` INTEGER NOT NULL, `goldGp` INTEGER NOT NULL, `inventoryJson` TEXT NOT NULL, PRIMARY KEY(`campaignId`))")
        connection.execSQL("CREATE TABLE IF NOT EXISTS `settlements` (`id` TEXT NOT NULL, `campaignId` TEXT NOT NULL, `name` TEXT NOT NULL, `type` TEXT NOT NULL, `region` TEXT NOT NULL, `controllingFaction` TEXT NOT NULL, `description` TEXT NOT NULL, PRIMARY KEY(`id`))")
        connection.execSQL("CREATE TABLE IF NOT EXISTS `shops` (`id` TEXT NOT NULL, `campaignId` TEXT NOT NULL, `settlementId` TEXT NOT NULL, `name` TEXT NOT NULL, `type` TEXT NOT NULL, `shopkeeperName` TEXT NOT NULL, `inventoryJson` TEXT NOT NULL, PRIMARY KEY(`id`))")
        connection.execSQL("CREATE TABLE IF NOT EXISTS `jobs` (`id` TEXT NOT NULL, `campaignId` TEXT NOT NULL, `settlementId` TEXT NOT NULL, `title` TEXT NOT NULL, `jobType` TEXT NOT NULL, `issuer` TEXT NOT NULL, `description` TEXT NOT NULL, `rewardGp` INTEGER NOT NULL, `rewardXp` INTEGER NOT NULL, `status` TEXT NOT NULL, PRIMARY KEY(`id`))")
        connection.execSQL("ALTER TABLE `npc` ADD COLUMN `role` TEXT NOT NULL DEFAULT ''")
        connection.execSQL("ALTER TABLE `npc` ADD COLUMN `settlementId` TEXT NOT NULL DEFAULT ''")
        connection.execSQL("ALTER TABLE `npc` ADD COLUMN `personality` TEXT NOT NULL DEFAULT ''")
        connection.execSQL("ALTER TABLE `npc` ADD COLUMN `motivation` TEXT NOT NULL DEFAULT ''")
        connection.execSQL("ALTER TABLE `faction` ADD COLUMN `ideology` TEXT NOT NULL DEFAULT ''")
        connection.execSQL("ALTER TABLE `faction` ADD COLUMN `influence` TEXT NOT NULL DEFAULT 'Moderate'")
        connection.execSQL("ALTER TABLE `faction` ADD COLUMN `goals` TEXT NOT NULL DEFAULT ''")
        connection.execSQL("ALTER TABLE `faction` ADD COLUMN `rivals` TEXT NOT NULL DEFAULT ''")
    }
}

val MIGRATION_24_25 = object : Migration(24, 25) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `jobs` ADD COLUMN `postedDay` INTEGER NOT NULL DEFAULT 1")
        connection.execSQL("ALTER TABLE `jobs` ADD COLUMN `expiresDay` INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_25_26 = object : Migration(25, 26) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE profiles ADD COLUMN smartSearchEnabled INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE profiles ADD COLUMN contactsEnabled INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE profiles ADD COLUMN phoneToolsEnabled INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE profiles ADD COLUMN imageGenEnabled INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE profiles ADD COLUMN musicGenEnabled INTEGER NOT NULL DEFAULT 0")
        // Carry existing behaviour over to the new granular toggles.
        connection.execSQL("UPDATE profiles SET smartSearchEnabled = CASE WHEN kiwixEnabled = 1 OR webSearchEnabled = 1 THEN 1 ELSE 0 END")
        connection.execSQL("UPDATE profiles SET contactsEnabled = toolsEnabled, phoneToolsEnabled = toolsEnabled")
        // Core tools (KB, clarifications, date/time, math) are always on now.
        connection.execSQL("UPDATE profiles SET toolsEnabled = 1")
    }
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

val MIGRATION_27_28 = object : Migration(27, 28) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE chats ADD COLUMN sessionNotes TEXT NOT NULL DEFAULT ''")
        connection.execSQL("ALTER TABLE profiles ADD COLUMN sessionNotesEnabled INTEGER NOT NULL DEFAULT 1")
    }
}

val MIGRATION_28_29 = object : Migration(28, 29) {
    override suspend fun migrate(connection: SQLiteConnection) {
        // 1. Add baseDescription and layoutNotes to location; copy existing region text into baseDescription
        connection.execSQL("ALTER TABLE `location` ADD COLUMN `baseDescription` TEXT NOT NULL DEFAULT ''")
        connection.execSQL("ALTER TABLE `location` ADD COLUMN `layoutNotes` TEXT NOT NULL DEFAULT ''")
        connection.execSQL("UPDATE `location` SET `baseDescription` = `region` WHERE `baseDescription` = '' AND `region` != ''")

        // 2. Recreate clue table with status as single source of truth (dropping found) + trigger/active fields
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `clue_new` (" +
                "`id` TEXT NOT NULL, " +
                "`campaignId` TEXT NOT NULL, " +
                "`rosterId` TEXT NOT NULL, " +
                "`questId` TEXT, " +
                "`title` TEXT NOT NULL, " +
                "`text` TEXT NOT NULL, " +
                "`locationId` TEXT NOT NULL, " +
                "`npcId` TEXT NOT NULL, " +
                "`route` TEXT NOT NULL, " +
                "`pointsTo` TEXT NOT NULL, " +
                "`foundDay` INTEGER NOT NULL, " +
                "`recordType` TEXT NOT NULL, " +
                "`status` TEXT NOT NULL, " +
                "`triggerSkill` TEXT NOT NULL, " +
                "`triggerDc` INTEGER NOT NULL, " +
                "`plainSight` INTEGER NOT NULL, " +
                "`active` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))"
        )
        connection.execSQL(
            "INSERT INTO `clue_new` (" +
                "`id`, `campaignId`, `rosterId`, `questId`, `title`, `text`, " +
                "`locationId`, `npcId`, `route`, `pointsTo`, `foundDay`, " +
                "`recordType`, `status`, `triggerSkill`, `triggerDc`, `plainSight`, `active`" +
                ") SELECT " +
                "`id`, `campaignId`, `rosterId`, `questId`, `title`, `text`, " +
                "`locationId`, `npcId`, `route`, `pointsTo`, `foundDay`, " +
                "'CLUE', " +
                "CASE WHEN `found` != 0 THEN 'FOUND' ELSE 'HIDDEN' END, " +
                "'', 0, 0, 1 " +
                "FROM `clue`"
        )
        connection.execSQL("DROP TABLE `clue`")
        connection.execSQL("ALTER TABLE `clue_new` RENAME TO `clue`")
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_clue_campaignId` ON `clue` (`campaignId`)")

        // 3. Create per-location event log table
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `location_event` (" +
                "`id` TEXT NOT NULL, " +
                "`campaignId` TEXT NOT NULL, " +
                "`locationId` TEXT NOT NULL, " +
                "`turnNumber` INTEGER NOT NULL, " +
                "`day` INTEGER NOT NULL, " +
                "`minute` INTEGER NOT NULL, " +
                "`text` TEXT NOT NULL, " +
                "`source` TEXT NOT NULL, " +
                "PRIMARY KEY(`id`))"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_location_event_campaignId` ON `location_event` (`campaignId`)")
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_location_event_locationId` ON `location_event` (`locationId`)")
    }
}

val MIGRATION_29_30 = object : Migration(29, 30) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `estimate_lines` ADD COLUMN `owned` INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE `estimate_lines` ADD COLUMN `excludeFromTotal` INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_32_33 = object : Migration(32, 33) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `location` ADD COLUMN `worldX` INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE `location` ADD COLUMN `worldY` INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE `location` ADD COLUMN `terrain` TEXT NOT NULL DEFAULT ''")
        connection.execSQL("ALTER TABLE `location` ADD COLUMN `dangerLevel` INTEGER NOT NULL DEFAULT 1")
        connection.execSQL("ALTER TABLE `quest_step` ADD COLUMN `playerText` TEXT NOT NULL DEFAULT ''")
        connection.execSQL("ALTER TABLE `clue` ADD COLUMN `anchorObjectId` TEXT NOT NULL DEFAULT ''")
        connection.execSQL("ALTER TABLE `room_maps` ADD COLUMN `siteId` TEXT NOT NULL DEFAULT ''")
        connection.execSQL("ALTER TABLE `room_maps` ADD COLUMN `spaceKind` TEXT NOT NULL DEFAULT 'ROOM'")
    }
}

val MIGRATION_33_34 = object : Migration(33, 34) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `estimate_lines` ADD COLUMN `needsMeasurement` INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE `estimate_lines` ADD COLUMN `priceUnverified` INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_34_35 = object : Migration(34, 35) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `estimate_lines` ADD COLUMN `basis` TEXT NOT NULL DEFAULT ''")
    }
}

val MIGRATION_35_36 = object : Migration(35, 36) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `campaigns` ADD COLUMN `canonJson` TEXT NOT NULL DEFAULT ''")
        connection.execSQL("ALTER TABLE `campaigns` ADD COLUMN `skinJson` TEXT NOT NULL DEFAULT ''")
    }
}