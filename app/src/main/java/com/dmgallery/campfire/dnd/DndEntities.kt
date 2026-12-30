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

@Entity(tableName = "settlements")
data class SettlementEntity(
    @PrimaryKey val id: String,
    val campaignId: String,
    val name: String,
    val type: String, // "Village", "Town", "City", "Outpost"
    val region: String,
    val controllingFaction: String,
    val description: String,
    val locationId: String = "",
    val controllingFactionId: String = "",
    val attitude: Int = 0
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
    val inventoryJson: String = "[]",
    val locationId: String = "",
    val shopkeeperNpcId: String = ""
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
