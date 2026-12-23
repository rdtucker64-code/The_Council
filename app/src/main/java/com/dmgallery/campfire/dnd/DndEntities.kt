package com.dmgallery.campfire

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

@Entity(tableName = "player_states")
data class PlayerStateEntity(
    @PrimaryKey val campaignId: String,
    val name: String,
    val race: String,
    val className: String,
    val level: Int = 1,
    val xp: Int = 0,
    val hpCurrent: Int,
    val hpMax: Int,
    val armorClass: Int,
    val str: Int = 10,
    val dex: Int = 10,
    val con: Int = 10,
    val intScore: Int = 10,
    val wis: Int = 10,
    val cha: Int = 10,
    val goldGp: Int = 10,
    val inventoryJson: String = "[]"
)

@Dao
interface PlayerStateDao {
    @Query("SELECT * FROM player_states WHERE campaignId = :campaignId LIMIT 1")
    suspend fun getForCampaign(campaignId: String): PlayerStateEntity?

    @Query("SELECT * FROM player_states WHERE campaignId = :campaignId LIMIT 1")
    fun observeForCampaign(campaignId: String): Flow<PlayerStateEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(state: PlayerStateEntity)

    @Query("DELETE FROM player_states WHERE campaignId = :campaignId")
    suspend fun deleteForCampaign(campaignId: String)
}

@Entity(tableName = "settlements")
data class SettlementEntity(
    @PrimaryKey val id: String,
    val campaignId: String,
    val name: String,
    val type: String, // "Village", "Town", "City", "Outpost"
    val region: String,
    val controllingFaction: String,
    val description: String
)

@Dao
interface SettlementDao {
    @Query("SELECT * FROM settlements WHERE campaignId = :campaignId ORDER BY name")
    suspend fun getAllForCampaign(campaignId: String): List<SettlementEntity>

    @Query("SELECT * FROM settlements WHERE campaignId = :campaignId ORDER BY name")
    fun observeForCampaign(campaignId: String): Flow<List<SettlementEntity>>

    @Query("SELECT * FROM settlements WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): SettlementEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(settlement: SettlementEntity)

    @Query("DELETE FROM settlements WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM settlements WHERE campaignId = :campaignId")
    suspend fun deleteForCampaign(campaignId: String)
}

data class ShopItem(
    val name: String,
    val costGp: Int,
    val category: String,
    val description: String = ""
) {
    companion object {
        fun fromJson(jsonStr: String): List<ShopItem> {
            val list = mutableListOf<ShopItem>()
            try {
                val arr = JSONArray(jsonStr)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    list.add(
                        ShopItem(
                            name = obj.getString("name"),
                            costGp = obj.optInt("costGp", obj.optInt("cost", 1)),
                            category = obj.optString("category", "General"),
                            description = obj.optString("description", "")
                        )
                    )
                }
            } catch (t: Throwable) { }
            return list
        }

        fun toJson(items: List<ShopItem>): String {
            val arr = JSONArray()
            for (item in items) {
                val obj = JSONObject()
                obj.put("name", item.name)
                obj.put("costGp", item.costGp)
                obj.put("category", item.category)
                obj.put("description", item.description)
                arr.put(obj)
            }
            return arr.toString()
        }
    }
}

@Entity(tableName = "shops")
data class ShopEntity(
    @PrimaryKey val id: String,
    val campaignId: String,
    val settlementId: String,
    val name: String,
    val type: String, // "Blacksmith", "Apothecary", "General Store", "Tavern", "Magic Curios"
    val shopkeeperName: String,
    val inventoryJson: String = "[]"
)

@Dao
interface ShopDao {
    @Query("SELECT * FROM shops WHERE campaignId = :campaignId")
    suspend fun getAllForCampaign(campaignId: String): List<ShopEntity>

    @Query("SELECT * FROM shops WHERE settlementId = :settlementId")
    suspend fun getForSettlement(settlementId: String): List<ShopEntity>

    @Query("SELECT * FROM shops WHERE settlementId = :settlementId")
    fun observeForSettlement(settlementId: String): Flow<List<ShopEntity>>

    @Query("SELECT * FROM shops WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ShopEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(shop: ShopEntity)

    @Query("DELETE FROM shops WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM shops WHERE campaignId = :campaignId")
    suspend fun deleteForCampaign(campaignId: String)
}

@Entity(tableName = "jobs")
data class JobEntity(
    @PrimaryKey val id: String,
    val campaignId: String,
    val settlementId: String,
    val title: String,
    val jobType: String, // "Bounty", "Escort", "Gathering", "Investigation", "Monster Hunt"
    val issuer: String,
    val description: String,
    val rewardGp: Int,
    val rewardXp: Int,
    val status: String = "AVAILABLE", // "AVAILABLE", "ACTIVE", "COMPLETED"
    val postedDay: Int = 1,
    val expiresDay: Int = 0
)

@Dao
interface JobDao {
    @Query("SELECT * FROM jobs WHERE campaignId = :campaignId")
    suspend fun getAllForCampaign(campaignId: String): List<JobEntity>

    @Query("SELECT * FROM jobs WHERE campaignId = :campaignId")
    fun observeForCampaign(campaignId: String): Flow<List<JobEntity>>

    @Query("SELECT * FROM jobs WHERE settlementId = :settlementId")
    suspend fun getForSettlement(settlementId: String): List<JobEntity>

    @Query("SELECT * FROM jobs WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): JobEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(job: JobEntity)

    @Query("UPDATE jobs SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: String)

    @Query("DELETE FROM jobs WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM jobs WHERE campaignId = :campaignId")
    suspend fun deleteForCampaign(campaignId: String)
}
