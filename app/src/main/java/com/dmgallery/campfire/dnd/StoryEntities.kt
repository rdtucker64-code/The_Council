package com.dmgallery.campfire

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "story_state")
data class StoryStateEntity(
    @PrimaryKey val campaignId: String,
    val schemaVersion: Int = 1,
    val day: Int = 1,
    val minuteOfDay: Int = 480,
    val currentLocationId: String = "",
    val worldStage: String = "",
    val clockUnit: String = "none",
    val clockValue: Int = 0,
    val clockMax: Int = 0,
    val flags: String = "{}",
    val legacyMode: Boolean = false
)

@Entity(
    tableName = "location",
    indices = [Index("campaignId")]
)
data class LocationEntity(
    @PrimaryKey val id: String,
    val campaignId: String,
    val rosterId: String,
    val name: String,
    val aliases: String = "[]",
    val parentId: String = "",
    val region: String = "",
    val visited: Boolean = false,
    val firstVisitedDay: Int = 0,
    val layoutType: String = "",
    val pointsOfInterest: String = "[]",
    val kbEntryId: String = "",
    val autoCreated: Boolean = false,
    val baseDescription: String = "",
    val layoutNotes: String = "",
    val worldX: Int = 0,
    val worldY: Int = 0,
    val terrain: String = "",
    val dangerLevel: Int = 1
)

@Entity(
    tableName = "location_edge",
    indices = [Index("campaignId")]
)
data class LocationEdgeEntity(
    @PrimaryKey val id: String,
    val campaignId: String,
    val fromId: String,
    val toId: String,
    val travelMinutes: Int = 10,
    val locked: Boolean = false,
    val hidden: Boolean = false
)

@Entity(
    tableName = "npc",
    indices = [Index("campaignId")]
)
data class NpcEntity(
    @PrimaryKey val id: String,
    val campaignId: String,
    val rosterId: String,
    val name: String,
    val aliases: String = "[]",
    val kbEntryId: String = "",
    val factionId: String = "",
    val homeLocationId: String = "",
    val lastSeenLocationId: String = "",
    val lastSeenDay: Int = 0,
    val metState: String = "UNKNOWN", // UNKNOWN, HEARD_OF, MET
    val attitude: Int = 0,            // -10 to 10
    val status: String = "ALIVE",      // ALIVE, DEAD, MISSING, DETAINED
    val role: String = "",
    val settlementId: String = "",
    val personality: String = "",
    val motivation: String = ""
) {
    /**
     * True when this NPC can appear in the current scene and be spoken to (`ALIVE` or `DETAINED`).
     * Roaming, routines, ally dispatch, and companion pickers remain `ALIVE`-only.
     */
    fun isPresentAndTalkable(): Boolean =
        status.equals("ALIVE", ignoreCase = true) || status.equals("DETAINED", ignoreCase = true)
}

@Entity(
    tableName = "faction",
    indices = [Index("campaignId")]
)
data class FactionEntity(
    @PrimaryKey val id: String,
    val campaignId: String,
    val rosterId: String,
    val name: String,
    val kbEntryId: String = "",
    val standing: Int = 0,
    val ideology: String = "",
    val influence: String = "Moderate",
    val goals: String = "",
    val rivals: String = ""
)

@Entity(
    tableName = "quest",
    indices = [Index("campaignId")]
)
data class QuestEntity(
    @PrimaryKey val id: String,
    val campaignId: String,
    val rosterId: String,
    val title: String,
    val status: String = "ACTIVE", // OFFERED, ACTIVE, DONE, FAILED, HIDDEN
    val giverNpcId: String = "",
    val targetLocationId: String = "",
    val rewardXp: Int = 0,
    val rewardGold: Int = 0,
    val rewardItems: String = "[]",
    val rewardGranted: Boolean = false,
    val deadlineDay: Int? = null,
    val deadlineMinute: Int? = null,
    val sortIndex: Int = 0,
    val kbEntryId: String = ""
)

@Entity(
    tableName = "quest_step",
    indices = [Index("campaignId"), Index("questId")]
)
data class QuestStepEntity(
    @PrimaryKey val id: String,
    val campaignId: String,
    val questId: String,
    val rosterId: String,
    val idx: Int,
    val text: String,
    val status: String = "PENDING",      // PENDING, ACTIVE, DONE, SKIPPED
    val triggerType: String = "MANUAL",  // VISIT_LOCATION, MEET_NPC, HAVE_ITEM, CLUE_FOUND, FLAG, MANUAL
    val triggerRef: String = "",
    val routes: String = "[]",
    val carryItem: String? = null,
    val playerText: String = ""
)

@Entity(
    tableName = "clue",
    indices = [Index("campaignId")]
)
data class ClueEntity(
    @PrimaryKey val id: String,
    val campaignId: String,
    val rosterId: String,
    val questId: String? = null,
    val title: String,
    val text: String,
    val locationId: String = "",
    val npcId: String = "",
    val route: String = "",
    val pointsTo: String = "",
    val foundDay: Int = 0,
    val recordType: String = "CLUE",   // CLUE, ITEM
    val status: String = "HIDDEN",     // HIDDEN, FOUND, SPENT, TAMPERED (single source of truth)
    val triggerSkill: String = "",     // e.g. Investigation, Perception
    val triggerDc: Int = 0,
    val plainSight: Boolean = false,
    val active: Boolean = true,
    val anchorObjectId: String = ""
) {
    /** Derived from [status]; never stored separately in SQLite. */
    val found: Boolean
        get() = status.equals("FOUND", ignoreCase = true) || status.equals("SPENT", ignoreCase = true)
}

@Entity(
    tableName = "location_event",
    indices = [Index("campaignId"), Index("locationId")]
)
data class LocationEventEntity(
    @PrimaryKey val id: String,
    val campaignId: String,
    val locationId: String,
    val turnNumber: Int = 0,
    val day: Int = 1,
    val minute: Int = 480,
    val text: String,
    val source: String = "APP" // APP, SCRIBE
)

@Entity(
    tableName = "story_event",
    indices = [Index("campaignId")]
)
data class StoryEventEntity(
    @PrimaryKey val id: String,
    val campaignId: String,
    val day: Int,
    val minute: Int,
    val type: String,
    val payload: String,
    val source: String, // APP, SCRIBE, USER
    val applied: Boolean = true
)

@Entity(
    tableName = "proposal",
    indices = [Index("campaignId")]
)
data class ProposalEntity(
    @PrimaryKey val id: String,
    val campaignId: String,
    val kind: String, // QUEST, NPC, PLACE
    val payload: String,
    val status: String = "PENDING", // PENDING, ACCEPTED, REJECTED
    val sourceTurn: Int = 0
)

@Dao
interface StoryDao {
    // story_state
    @Query("SELECT * FROM story_state WHERE campaignId = :campaignId LIMIT 1")
    suspend fun getState(campaignId: String): StoryStateEntity?

    @Query("SELECT * FROM story_state WHERE campaignId = :campaignId LIMIT 1")
    fun observeState(campaignId: String): Flow<StoryStateEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveState(state: StoryStateEntity)

    // location
    @Query("SELECT * FROM location WHERE campaignId = :campaignId ORDER BY rosterId")
    suspend fun getLocations(campaignId: String): List<LocationEntity>

    @Query("SELECT * FROM location WHERE campaignId = :campaignId ORDER BY rosterId")
    fun observeLocations(campaignId: String): Flow<List<LocationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveLocation(location: LocationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveLocations(locations: List<LocationEntity>)

    // location_edge
    @Query("SELECT * FROM location_edge WHERE campaignId = :campaignId")
    suspend fun getEdges(campaignId: String): List<LocationEdgeEntity>

    @Query("SELECT * FROM location_edge WHERE campaignId = :campaignId")
    fun observeEdges(campaignId: String): Flow<List<LocationEdgeEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveEdge(edge: LocationEdgeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveEdges(edges: List<LocationEdgeEntity>)

    // npc
    @Query("SELECT * FROM npc WHERE campaignId = :campaignId ORDER BY rosterId")
    suspend fun getNpcs(campaignId: String): List<NpcEntity>

    @Query("SELECT * FROM npc WHERE campaignId = :campaignId ORDER BY rosterId")
    fun observeNpcs(campaignId: String): Flow<List<NpcEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveNpc(npc: NpcEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveNpcs(npcs: List<NpcEntity>)

    // faction
    @Query("SELECT * FROM faction WHERE campaignId = :campaignId ORDER BY rosterId")
    suspend fun getFactions(campaignId: String): List<FactionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveFaction(faction: FactionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveFactions(factions: List<FactionEntity>)

    // quest
    @Query("SELECT * FROM quest WHERE campaignId = :campaignId ORDER BY sortIndex, rosterId")
    suspend fun getQuests(campaignId: String): List<QuestEntity>

    @Query("SELECT * FROM quest WHERE campaignId = :campaignId ORDER BY sortIndex, rosterId")
    fun observeQuests(campaignId: String): Flow<List<QuestEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveQuest(quest: QuestEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveQuests(quests: List<QuestEntity>)

    // quest_step
    @Query("SELECT * FROM quest_step WHERE campaignId = :campaignId ORDER BY questId, idx")
    suspend fun getQuestSteps(campaignId: String): List<QuestStepEntity>

    @Query("SELECT * FROM quest_step WHERE questId = :questId ORDER BY idx")
    suspend fun getStepsForQuest(questId: String): List<QuestStepEntity>

    @Query("SELECT * FROM quest_step WHERE campaignId = :campaignId ORDER BY questId, idx")
    fun observeQuestSteps(campaignId: String): Flow<List<QuestStepEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveQuestStep(step: QuestStepEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveQuestSteps(steps: List<QuestStepEntity>)

    // clue
    @Query("SELECT * FROM clue WHERE campaignId = :campaignId ORDER BY rosterId")
    suspend fun getClues(campaignId: String): List<ClueEntity>

    @Query("SELECT * FROM clue WHERE campaignId = :campaignId ORDER BY rosterId")
    fun observeClues(campaignId: String): Flow<List<ClueEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveClue(clue: ClueEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveClues(clues: List<ClueEntity>)

    // story_event
    @Query("SELECT * FROM story_event WHERE campaignId = :campaignId ORDER BY day, minute")
    suspend fun getEvents(campaignId: String): List<StoryEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveEvent(event: StoryEventEntity)

    // location_event
    @Query("SELECT * FROM location_event WHERE campaignId = :campaignId AND locationId = :locationId ORDER BY turnNumber, day, minute")
    suspend fun getLocationEvents(campaignId: String, locationId: String): List<LocationEventEntity>

    @Query("SELECT * FROM location_event WHERE campaignId = :campaignId ORDER BY turnNumber, day, minute")
    suspend fun getAllLocationEvents(campaignId: String): List<LocationEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveLocationEvent(event: LocationEventEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveLocationEvents(events: List<LocationEventEntity>)

    // proposal
    @Query("SELECT * FROM proposal WHERE campaignId = :campaignId ORDER BY sourceTurn, id")
    suspend fun getProposals(campaignId: String): List<ProposalEntity>

    @Query("SELECT * FROM proposal WHERE campaignId = :campaignId AND status = 'PENDING' ORDER BY sourceTurn, id")
    fun observePendingProposals(campaignId: String): Flow<List<ProposalEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveProposal(proposal: ProposalEntity)

    // cleanup
    @Query("DELETE FROM story_state WHERE campaignId = :campaignId")
    suspend fun deleteStateForCampaign(campaignId: String)

    @Query("DELETE FROM location WHERE campaignId = :campaignId")
    suspend fun deleteLocationsForCampaign(campaignId: String)

    @Query("DELETE FROM location_edge WHERE campaignId = :campaignId")
    suspend fun deleteEdgesForCampaign(campaignId: String)

    @Query("DELETE FROM npc WHERE campaignId = :campaignId")
    suspend fun deleteNpcsForCampaign(campaignId: String)

    @Query("DELETE FROM faction WHERE campaignId = :campaignId")
    suspend fun deleteFactionsForCampaign(campaignId: String)

    @Query("DELETE FROM quest WHERE campaignId = :campaignId")
    suspend fun deleteQuestsForCampaign(campaignId: String)

    @Query("DELETE FROM quest_step WHERE campaignId = :campaignId")
    suspend fun deleteQuestStepsForCampaign(campaignId: String)

    @Query("DELETE FROM clue WHERE campaignId = :campaignId")
    suspend fun deleteCluesForCampaign(campaignId: String)

    @Query("DELETE FROM story_event WHERE campaignId = :campaignId")
    suspend fun deleteEventsForCampaign(campaignId: String)

    @Query("DELETE FROM location_event WHERE campaignId = :campaignId")
    suspend fun deleteLocationEventsForCampaign(campaignId: String)

    @Query("DELETE FROM proposal WHERE campaignId = :campaignId")
    suspend fun deleteProposalsForCampaign(campaignId: String)
}

val MIGRATION_20_21 = object : Migration(20, 21) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS story_state (" +
                "campaignId TEXT NOT NULL PRIMARY KEY, " +
                "schemaVersion INTEGER NOT NULL DEFAULT 1, " +
                "day INTEGER NOT NULL DEFAULT 1, " +
                "minuteOfDay INTEGER NOT NULL DEFAULT 480, " +
                "currentLocationId TEXT NOT NULL DEFAULT '', " +
                "worldStage TEXT NOT NULL DEFAULT '', " +
                "clockUnit TEXT NOT NULL DEFAULT 'none', " +
                "clockValue INTEGER NOT NULL DEFAULT 0, " +
                "clockMax INTEGER NOT NULL DEFAULT 0, " +
                "flags TEXT NOT NULL DEFAULT '{}', " +
                "legacyMode INTEGER NOT NULL DEFAULT 0)"
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS location (" +
                "id TEXT NOT NULL PRIMARY KEY, " +
                "campaignId TEXT NOT NULL, " +
                "rosterId TEXT NOT NULL, " +
                "name TEXT NOT NULL, " +
                "aliases TEXT NOT NULL DEFAULT '[]', " +
                "parentId TEXT NOT NULL DEFAULT '', " +
                "region TEXT NOT NULL DEFAULT '', " +
                "visited INTEGER NOT NULL DEFAULT 0, " +
                "firstVisitedDay INTEGER NOT NULL DEFAULT 0, " +
                "layoutType TEXT NOT NULL DEFAULT '', " +
                "pointsOfInterest TEXT NOT NULL DEFAULT '[]', " +
                "kbEntryId TEXT NOT NULL DEFAULT '', " +
                "autoCreated INTEGER NOT NULL DEFAULT 0)"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_location_campaignId ON location(campaignId)")

        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS location_edge (" +
                "id TEXT NOT NULL PRIMARY KEY, " +
                "campaignId TEXT NOT NULL, " +
                "fromId TEXT NOT NULL, " +
                "toId TEXT NOT NULL, " +
                "travelMinutes INTEGER NOT NULL DEFAULT 10, " +
                "locked INTEGER NOT NULL DEFAULT 0, " +
                "hidden INTEGER NOT NULL DEFAULT 0)"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_location_edge_campaignId ON location_edge(campaignId)")

        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS npc (" +
                "id TEXT NOT NULL PRIMARY KEY, " +
                "campaignId TEXT NOT NULL, " +
                "rosterId TEXT NOT NULL, " +
                "name TEXT NOT NULL, " +
                "aliases TEXT NOT NULL DEFAULT '[]', " +
                "kbEntryId TEXT NOT NULL DEFAULT '', " +
                "factionId TEXT NOT NULL DEFAULT '', " +
                "homeLocationId TEXT NOT NULL DEFAULT '', " +
                "lastSeenLocationId TEXT NOT NULL DEFAULT '', " +
                "lastSeenDay INTEGER NOT NULL DEFAULT 0, " +
                "metState TEXT NOT NULL DEFAULT 'UNKNOWN', " +
                "attitude INTEGER NOT NULL DEFAULT 0, " +
                "status TEXT NOT NULL DEFAULT 'ALIVE')"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_npc_campaignId ON npc(campaignId)")

        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS faction (" +
                "id TEXT NOT NULL PRIMARY KEY, " +
                "campaignId TEXT NOT NULL, " +
                "rosterId TEXT NOT NULL, " +
                "name TEXT NOT NULL, " +
                "kbEntryId TEXT NOT NULL DEFAULT '', " +
                "standing INTEGER NOT NULL DEFAULT 0)"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_faction_campaignId ON faction(campaignId)")

        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS quest (" +
                "id TEXT NOT NULL PRIMARY KEY, " +
                "campaignId TEXT NOT NULL, " +
                "rosterId TEXT NOT NULL, " +
                "title TEXT NOT NULL, " +
                "status TEXT NOT NULL DEFAULT 'ACTIVE', " +
                "giverNpcId TEXT NOT NULL DEFAULT '', " +
                "targetLocationId TEXT NOT NULL DEFAULT '', " +
                "rewardXp INTEGER NOT NULL DEFAULT 0, " +
                "rewardGold INTEGER NOT NULL DEFAULT 0, " +
                "rewardItems TEXT NOT NULL DEFAULT '[]', " +
                "rewardGranted INTEGER NOT NULL DEFAULT 0, " +
                "deadlineDay INTEGER, " +
                "deadlineMinute INTEGER, " +
                "sortIndex INTEGER NOT NULL DEFAULT 0, " +
                "kbEntryId TEXT NOT NULL DEFAULT '')"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_quest_campaignId ON quest(campaignId)")

        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS quest_step (" +
                "id TEXT NOT NULL PRIMARY KEY, " +
                "campaignId TEXT NOT NULL, " +
                "questId TEXT NOT NULL, " +
                "rosterId TEXT NOT NULL, " +
                "idx INTEGER NOT NULL, " +
                "text TEXT NOT NULL, " +
                "status TEXT NOT NULL DEFAULT 'PENDING', " +
                "triggerType TEXT NOT NULL DEFAULT 'MANUAL', " +
                "triggerRef TEXT NOT NULL DEFAULT '', " +
                "routes TEXT NOT NULL DEFAULT '[]', " +
                "carryItem TEXT)"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_quest_step_campaignId ON quest_step(campaignId)")
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_quest_step_questId ON quest_step(questId)")

        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS clue (" +
                "id TEXT NOT NULL PRIMARY KEY, " +
                "campaignId TEXT NOT NULL, " +
                "rosterId TEXT NOT NULL, " +
                "questId TEXT, " +
                "title TEXT NOT NULL, " +
                "text TEXT NOT NULL, " +
                "locationId TEXT NOT NULL DEFAULT '', " +
                "npcId TEXT NOT NULL DEFAULT '', " +
                "route TEXT NOT NULL DEFAULT '', " +
                "pointsTo TEXT NOT NULL DEFAULT '', " +
                "found INTEGER NOT NULL DEFAULT 0, " +
                "foundDay INTEGER NOT NULL DEFAULT 0)"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_clue_campaignId ON clue(campaignId)")

        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS story_event (" +
                "id TEXT NOT NULL PRIMARY KEY, " +
                "campaignId TEXT NOT NULL, " +
                "day INTEGER NOT NULL, " +
                "minute INTEGER NOT NULL, " +
                "type TEXT NOT NULL, " +
                "payload TEXT NOT NULL, " +
                "source TEXT NOT NULL, " +
                "applied INTEGER NOT NULL DEFAULT 1)"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_story_event_campaignId ON story_event(campaignId)")

        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS proposal (" +
                "id TEXT NOT NULL PRIMARY KEY, " +
                "campaignId TEXT NOT NULL, " +
                "kind TEXT NOT NULL, " +
                "payload TEXT NOT NULL, " +
                "status TEXT NOT NULL DEFAULT 'PENDING', " +
                "sourceTurn INTEGER NOT NULL DEFAULT 0)"
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS index_proposal_campaignId ON proposal(campaignId)")
    }
}
