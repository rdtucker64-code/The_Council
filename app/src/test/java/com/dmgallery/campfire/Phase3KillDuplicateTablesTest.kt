package com.dmgallery.campfire

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 3 (DND_STATE_CONSOLIDATION_SPEC) verification tests:
 * 1. MIGRATION_36_37 end-to-end stateful SQL execution against seeded player_states, jobs,
 *    proposal, settlements, shops, story_state.flags, and unrelated tables.
 * 2. DndTools reads/writes CharacterSheet, posts OFFERED quests, and ID-links invented towns/shops.
 * 3. DndTownService notice board uses OFFERED quests and shops link shopkeeperNpcId + locationId.
 * 4. Resolved settlements/shops & SeasonEngine treat linked Location/Faction/NPC as authoritative.
 * 5. updateSettlementControl resolves and persists controllingFactionId under lock.
 */
class Phase3KillDuplicateTablesTest {

    private class InMemoryShopDao : ShopDao {
        private val map = LinkedHashMap<String, ShopEntity>()
        override suspend fun getAllForCampaign(campaignId: String): List<ShopEntity> =
            map.values.filter { it.campaignId == campaignId }
        override suspend fun getForSettlement(settlementId: String): List<ShopEntity> =
            map.values.filter { it.settlementId == settlementId }
        override fun observeForSettlement(settlementId: String): Flow<List<ShopEntity>> =
            flowOf(map.values.filter { it.settlementId == settlementId })
        override suspend fun getById(id: String): ShopEntity? = map[id]
        override suspend fun save(shop: ShopEntity) { map[shop.id] = shop }
        override suspend fun delete(id: String) { map.remove(id) }
        override suspend fun deleteForCampaign(campaignId: String) {
            map.entries.removeAll { it.value.campaignId == campaignId }
        }
    }

    /**
     * Stateful in-memory SQLiteConnection harness for verifying MIGRATION_36_37's exact SQL queries,
     * parameter bindings (1-based), reads (0-based), updates, inserts, alters, and table drops.
     */
    private class Migration36TestDb : SQLiteConnection {
        val executedDdl = mutableListOf<String>()
        val droppedTables = mutableSetOf<String>()

        val locations = mutableListOf<MutableMap<String, Any?>>()
        val factions = mutableListOf<MutableMap<String, Any?>>()
        val npcs = mutableListOf<MutableMap<String, Any?>>()
        val settlements = mutableListOf<MutableMap<String, Any?>>()
        val shops = mutableListOf<MutableMap<String, Any?>>()
        val characters = mutableListOf<MutableMap<String, Any?>>()
        val playerStates = mutableListOf<MutableMap<String, Any?>>()
        val quests = mutableListOf<MutableMap<String, Any?>>()
        val questSteps = mutableListOf<MutableMap<String, Any?>>()
        val jobs = mutableListOf<MutableMap<String, Any?>>()
        val proposals = mutableListOf<MutableMap<String, Any?>>()
        val storyStates = mutableListOf<MutableMap<String, Any?>>()
        val unrelatedChats = mutableListOf("chat_1", "chat_2")

        override fun prepare(sql: String): SQLiteStatement {
            val norm = sql.trim()
            val bindings = mutableMapOf<Int, Any?>()
            var cursorIdx = -1
            var rows: List<List<Any?>>? = null

            fun executeIfNeeded() {
                if (rows != null) return
                when {
                    norm.startsWith("ALTER TABLE") -> {
                        executedDdl.add(norm)
                        if (norm.contains("`settlements` ADD COLUMN `locationId`")) {
                            settlements.forEach { it.putIfAbsent("locationId", "") }
                        } else if (norm.contains("`settlements` ADD COLUMN `controllingFactionId`")) {
                            settlements.forEach { it.putIfAbsent("controllingFactionId", "") }
                        } else if (norm.contains("`shops` ADD COLUMN `locationId`")) {
                            shops.forEach { it.putIfAbsent("locationId", "") }
                        } else if (norm.contains("`shops` ADD COLUMN `shopkeeperNpcId`")) {
                            shops.forEach { it.putIfAbsent("shopkeeperNpcId", "") }
                        }
                        rows = emptyList()
                    }
                    norm.startsWith("DROP TABLE") -> {
                        executedDdl.add(norm)
                        val tableName = norm.substringAfter("EXISTS").trim().trim('`')
                        droppedTables.add(tableName)
                        when (tableName) {
                            "player_states" -> playerStates.clear()
                            "jobs" -> jobs.clear()
                            "proposal" -> proposals.clear()
                        }
                        rows = emptyList()
                    }
                    norm == "SELECT `id`, `campaignId`, `name` FROM `location`" -> {
                        rows = locations.map { listOf(it["id"], it["campaignId"], it["name"]) }
                    }
                    norm == "SELECT `id`, `campaignId`, `name` FROM `faction`" -> {
                        rows = factions.map { listOf(it["id"], it["campaignId"], it["name"]) }
                    }
                    norm.startsWith("SELECT `id`, `campaignId`, `name`, `settlementId`") && norm.contains("FROM `npc`") -> {
                        rows = npcs.map {
                            listOf(
                                it["id"], it["campaignId"], it["name"],
                                it["settlementId"], it["homeLocationId"], it["lastSeenLocationId"]
                            )
                        }
                    }
                    norm == "SELECT `id`, `campaignId`, `name`, `controllingFaction` FROM `settlements`" -> {
                        rows = settlements.map { listOf(it["id"], it["campaignId"], it["name"], it["controllingFaction"]) }
                    }
                    norm == "UPDATE `settlements` SET `locationId` = ?, `controllingFactionId` = ? WHERE `id` = ?" -> {
                        val id = bindings[3] as String
                        settlements.firstOrNull { it["id"] == id }?.let {
                            it["locationId"] = bindings[1] as String
                            it["controllingFactionId"] = bindings[2] as String
                        }
                        rows = emptyList()
                    }
                    norm == "SELECT `id`, `campaignId`, `settlementId`, `name`, `shopkeeperName` FROM `shops`" -> {
                        rows = shops.map {
                            listOf(it["id"], it["campaignId"], it["settlementId"], it["name"], it["shopkeeperName"])
                        }
                    }
                    norm == "UPDATE `shops` SET `locationId` = ?, `shopkeeperNpcId` = ? WHERE `id` = ?" -> {
                        val id = bindings[3] as String
                        shops.firstOrNull { it["id"] == id }?.let {
                            it["locationId"] = bindings[1] as String
                            it["shopkeeperNpcId"] = bindings[2] as String
                        }
                        rows = emptyList()
                    }
                    norm == "SELECT `campaignId` FROM `characters`" -> {
                        rows = characters.map { listOf(it["campaignId"]) }
                    }
                    norm.contains("FROM `player_states`") -> {
                        rows = playerStates.map {
                            listOf(
                                it["campaignId"], it["name"], it["race"], it["className"],
                                it["level"], it["xp"], it["hpCurrent"], it["hpMax"], it["armorClass"],
                                it["str"], it["dex"], it["con"], it["intScore"], it["wis"], it["cha"],
                                it["goldGp"], it["inventoryJson"]
                            )
                        }
                    }
                    norm.startsWith("INSERT OR IGNORE INTO `characters`") -> {
                        val cid = bindings[1] as String
                        if (characters.none { it["campaignId"] == cid }) {
                            characters.add(
                                mutableMapOf(
                                    "campaignId" to cid,
                                    "json" to (bindings[2] as String),
                                    "updatedAt" to (bindings[3] as Long)
                                )
                            )
                        }
                        rows = emptyList()
                    }
                    norm == "SELECT `id`, `campaignId`, `rosterId`, `sortIndex` FROM `quest`" -> {
                        rows = quests.map { listOf(it["id"], it["campaignId"], it["rosterId"], it["sortIndex"]) }
                    }
                    norm.contains("FROM `jobs`") -> {
                        rows = jobs.map {
                            listOf(
                                it["id"], it["campaignId"], it["settlementId"], it["title"],
                                it["jobType"], it["issuer"], it["description"],
                                it["rewardGp"], it["rewardXp"], it["status"], it["expiresDay"]
                            )
                        }
                    }
                    norm.startsWith("INSERT INTO `quest`") -> {
                        quests.add(
                            mutableMapOf(
                                "id" to bindings[1],
                                "campaignId" to bindings[2],
                                "rosterId" to bindings[3],
                                "title" to bindings[4],
                                "status" to bindings[5],
                                "giverNpcId" to bindings[6],
                                "targetLocationId" to bindings[7],
                                "rewardXp" to bindings[8],
                                "rewardGold" to bindings[9],
                                "rewardGranted" to bindings[10],
                                "deadlineDay" to bindings[11],
                                "sortIndex" to bindings[12]
                            )
                        )
                        rows = emptyList()
                    }
                    norm.startsWith("INSERT OR IGNORE INTO `quest_step`") -> {
                        val stepId = bindings[1] as String
                        if (questSteps.none { it["id"] == stepId }) {
                            questSteps.add(
                                mutableMapOf(
                                    "id" to stepId,
                                    "campaignId" to bindings[2],
                                    "questId" to bindings[3],
                                    "rosterId" to bindings[4],
                                    "text" to bindings[5],
                                    "status" to bindings[6],
                                    "playerText" to bindings[7]
                                )
                            )
                        }
                        rows = emptyList()
                    }
                    norm == "SELECT `campaignId`, `flags` FROM `story_state`" -> {
                        rows = storyStates.map { listOf(it["campaignId"], it["flags"]) }
                    }
                    norm == "UPDATE `story_state` SET `flags` = ? WHERE `campaignId` = ?" -> {
                        val cid = bindings[2] as String
                        storyStates.firstOrNull { it["campaignId"] == cid }?.let {
                            it["flags"] = bindings[1] as String
                        }
                        rows = emptyList()
                    }
                    else -> error("Unexpected SQL in MIGRATION_36_37: $norm")
                }
            }

            return object : SQLiteStatement {
                override fun bindBlob(index: Int, value: ByteArray) { bindings[index] = value }
                override fun bindDouble(index: Int, value: Double) { bindings[index] = value }
                override fun bindLong(index: Int, value: Long) { bindings[index] = value }
                override fun bindText(index: Int, value: String) { bindings[index] = value }
                override fun bindNull(index: Int) { bindings[index] = null }
                override fun getBlob(index: Int): ByteArray = ByteArray(0)
                override fun getDouble(index: Int): Double = (rows!![cursorIdx][index] as Number).toDouble()
                override fun getLong(index: Int): Long = (rows!![cursorIdx][index] as Number).toLong()
                override fun getText(index: Int): String = rows!![cursorIdx][index]?.toString().orEmpty()
                override fun isNull(index: Int): Boolean = rows!![cursorIdx][index] == null
                override fun getColumnCount(): Int = rows?.firstOrNull()?.size ?: 0
                override fun getColumnName(index: Int): String = ""
                override fun getColumnType(index: Int): Int = 0
                override fun step(): Boolean {
                    executeIfNeeded()
                    cursorIdx++
                    return cursorIdx < rows!!.size
                }
                override fun reset() { cursorIdx = -1; rows = null }
                override fun clearBindings() { bindings.clear() }
                override fun close() {}
            }
        }

        override fun close() {}
    }

    @Test
    fun migration36To37_convertsPlayerStatesJobsLinksSettlementsShopsDropsTablesAndPurgesDeadFlags() = runBlocking {
        val db = Migration36TestDb()

        // Seed locations, factions, NPCs for camp_a
        db.locations.add(mutableMapOf("id" to "loc_mill", "campaignId" to "camp_a", "name" to "Millbrook"))
        db.locations.add(mutableMapOf("id" to "loc_port", "campaignId" to "camp_a", "name" to "Salt Wharf"))
        db.factions.add(mutableMapOf("id" to "fac_watch", "campaignId" to "camp_a", "name" to "River Watch"))
        db.npcs.add(
            mutableMapOf(
                "id" to "npc_mara",
                "campaignId" to "camp_a",
                "name" to "Mara Vance",
                "settlementId" to "set_mill",
                "homeLocationId" to "loc_mill",
                "lastSeenLocationId" to "loc_mill"
            )
        )
        db.npcs.add(
            mutableMapOf(
                "id" to "npc_borin_other",
                "campaignId" to "camp_a",
                "name" to "Borin",
                "settlementId" to "set_other",
                "homeLocationId" to "loc_port",
                "lastSeenLocationId" to "loc_port"
            )
        )
        db.npcs.add(
            mutableMapOf(
                "id" to "npc_borin_mill",
                "campaignId" to "camp_a",
                "name" to "Borin",
                "settlementId" to "set_mill",
                "homeLocationId" to "loc_mill",
                "lastSeenLocationId" to "loc_mill"
            )
        )

        // Seed settlements: one resolvable (normalized place + normalized faction), one unresolved
        db.settlements.add(
            mutableMapOf(
                "id" to "set_mill",
                "campaignId" to "camp_a",
                "name" to "Village of Millbrook",
                "controllingFaction" to "The River Watch"
            )
        )
        db.settlements.add(
            mutableMapOf(
                "id" to "set_unknown",
                "campaignId" to "camp_a",
                "name" to "Misty Outpost",
                "controllingFaction" to "Unlisted Clan"
            )
        )

        // Seed shops: one resolvable (disambiguates Borin by settlementId), one unresolved keeper
        db.shops.add(
            mutableMapOf(
                "id" to "shop_forge",
                "campaignId" to "camp_a",
                "settlementId" to "set_mill",
                "name" to "Millbrook Forge",
                "shopkeeperName" to "Borin"
            )
        )
        db.shops.add(
            mutableMapOf(
                "id" to "shop_wandering",
                "campaignId" to "camp_a",
                "settlementId" to "set_unknown",
                "name" to "Drifter Cart",
                "shopkeeperName" to "Ghost Peddler"
            )
        )

        // Seed player_states: camp_a has NO characters row (should convert); camp_b has BOTH (sheet wins!)
        db.playerStates.add(
            mutableMapOf(
                "campaignId" to "camp_a",
                "name" to "Rowan",
                "race" to "Elf",
                "className" to "Ranger",
                "level" to 3L,
                "xp" to 950L,
                "hpCurrent" to 22L,
                "hpMax" to 28L,
                "armorClass" to 15L,
                "str" to 12L,
                "dex" to 16L,
                "con" to 14L,
                "intScore" to 10L,
                "wis" to 14L,
                "cha" to 9L,
                "goldGp" to 77L,
                "inventoryJson" to """[{"name":"Longbow","qty":1},"Rope (2)"]"""
            )
        )
        val existingSheetB = CharacterSheet(name = "Canonical Sheet Hero", cls = "Wizard", level = 5, hp = 31, hpMax = 31, gold = 500)
        db.characters.add(
            mutableMapOf(
                "campaignId" to "camp_b",
                "json" to existingSheetB.toJson().toString(),
                "updatedAt" to 1234L
            )
        )
        db.playerStates.add(
            mutableMapOf(
                "campaignId" to "camp_b",
                "name" to "Stale PlayerState Hero",
                "race" to "Human",
                "className" to "Fighter",
                "level" to 1L,
                "xp" to 0L,
                "hpCurrent" to 10L,
                "hpMax" to 10L,
                "armorClass" to 10L,
                "str" to 10L, "dex" to 10L, "con" to 10L, "intScore" to 10L, "wis" to 10L, "cha" to 10L,
                "goldGp" to 5L,
                "inventoryJson" to "[]"
            )
        )

        // Seed existing quest + 3 jobs (AVAILABLE, ACTIVE, COMPLETED)
        db.quests.add(mutableMapOf("id" to "q_existing", "campaignId" to "camp_a", "rosterId" to "Q1", "sortIndex" to 0L))
        db.jobs.add(
            mutableMapOf(
                "id" to "job_1", "campaignId" to "camp_a", "settlementId" to "set_mill",
                "title" to "Clear the Ridge", "jobType" to "Bounty", "issuer" to "Mara Vance",
                "description" to "Drive off the raiders north of town.",
                "rewardGp" to 60L, "rewardXp" to 120L, "status" to "AVAILABLE", "expiresDay" to 7L
            )
        )
        db.jobs.add(
            mutableMapOf(
                "id" to "job_2", "campaignId" to "camp_a", "settlementId" to "set_mill",
                "title" to "Escort Grain Cart", "jobType" to "Escort", "issuer" to "Millbrook Notice Board",
                "description" to "Guard the cart to the wharf.",
                "rewardGp" to 40L, "rewardXp" to 80L, "status" to "ACTIVE", "expiresDay" to 0L
            )
        )
        db.jobs.add(
            mutableMapOf(
                "id" to "job_3", "campaignId" to "camp_a", "settlementId" to "set_mill",
                "title" to "Old Wolf Hunt", "jobType" to "Monster Hunt", "issuer" to "Mara Vance",
                "description" to "Already finished.",
                "rewardGp" to 30L, "rewardXp" to 60L, "status" to "COMPLETED", "expiresDay" to 4L
            )
        )

        // Seed pending proposal (must be discarded when table drops)
        db.proposals.add(mutableMapOf("id" to "prop_1", "campaignId" to "camp_a", "kind" to "NPC", "status" to "PENDING"))

        // Seed story_state.flags with dead keys, live keys, and unknown keys
        val seededFlags = JSONObject()
            .put("wet", true)
            .put("wetSetBell", 2)
            .put("wetClearBell", 4)
            .put("lost", true)
            .put("dcModifier", 2)
            .put("escapeActive", true)
            .put("escapeFights", 3)
            .put("dangerLevel", "HIGH")
            .put("rejectedProposals", JSONArray().put("old ghost"))
            .put("worldFacts", JSONArray().put("The bridge collapsed."))
            .put("oneShotBriefing", JSONObject().put("questId", "q1"))
            .put("unknownFutureFlag", "must_survive")
        db.storyStates.add(mutableMapOf("campaignId" to "camp_a", "flags" to seededFlags.toString()))

        // Execute MIGRATION_36_37
        MIGRATION_36_37.migrate(db)

        // 1. Verify dropped tables
        assertEquals(setOf("player_states", "jobs", "proposal"), db.droppedTables)
        assertTrue("Pending proposals discarded", db.proposals.isEmpty())

        // 2. Verify settlements & shops ID links
        val millSet = db.settlements.first { it["id"] == "set_mill" }
        assertEquals("loc_mill", millSet["locationId"])
        assertEquals("fac_watch", millSet["controllingFactionId"])
        val unknownSet = db.settlements.first { it["id"] == "set_unknown" }
        assertEquals("", unknownSet["locationId"])
        assertEquals("", unknownSet["controllingFactionId"])

        val forgeShop = db.shops.first { it["id"] == "shop_forge" }
        assertEquals("loc_mill", forgeShop["locationId"])
        assertEquals("npc_borin_mill", forgeShop["shopkeeperNpcId"])
        val driftShop = db.shops.first { it["id"] == "shop_wandering" }
        assertEquals("", driftShop["locationId"])
        assertEquals("", driftShop["shopkeeperNpcId"])

        // 3. Verify player_states -> characters conversion + sheet wins when both exist
        val charA = db.characters.firstOrNull { it["campaignId"] == "camp_a" }
        assertNotNull("camp_a player_state must convert to characters", charA)
        val sheetA = CharacterSheet.fromJson(charA!!["json"] as String)
        assertEquals("Rowan", sheetA.name)
        assertEquals("Elf", sheetA.race)
        assertEquals("Ranger", sheetA.cls)
        assertEquals(3, sheetA.level)
        assertEquals(950, sheetA.xp)
        assertEquals(22, sheetA.hp)
        assertEquals(28, sheetA.hpMax)
        assertEquals(15, sheetA.ac)
        assertEquals(listOf(12, 16, 14, 10, 14, 9), sheetA.abilities)
        assertEquals(77, sheetA.gold)
        assertEquals(2, sheetA.inventory.size)
        assertEquals("Longbow", sheetA.inventory[0].name)
        assertEquals("Rope", sheetA.inventory[1].name)
        assertEquals(2, sheetA.inventory[1].qty)

        val charB = db.characters.first { it["campaignId"] == "camp_b" }
        val sheetB = CharacterSheet.fromJson(charB["json"] as String)
        assertEquals("Existing CharacterSheet must win over player_states", "Canonical Sheet Hero", sheetB.name)
        assertEquals(500, sheetB.gold)

        // 4. Verify jobs -> quests + quest_steps conversion
        assertEquals(4, db.quests.size) // 1 existing + 3 migrated jobs
        val q1 = db.quests.first { it["id"] == "job_1" }
        assertEquals("OFFERED", q1["status"])
        assertEquals("npc_mara", q1["giverNpcId"])
        assertEquals("loc_mill", q1["targetLocationId"])
        assertEquals(60L, q1["rewardGold"])
        assertEquals(120L, q1["rewardXp"])
        assertEquals(0L, q1["rewardGranted"])
        assertEquals(7L, q1["deadlineDay"])
        assertEquals("Q2", q1["rosterId"])
        val q1Step = db.questSteps.first { it["questId"] == "job_1" }
        assertEquals("Drive off the raiders north of town.", q1Step["text"])
        assertEquals("ACTIVE", q1Step["status"])

        val q2 = db.quests.first { it["id"] == "job_2" }
        assertEquals("ACTIVE", q2["status"])
        assertEquals("", q2["giverNpcId"])
        assertNull("expiresDay=0 maps to null deadlineDay", q2["deadlineDay"])

        val q3 = db.quests.first { it["id"] == "job_3" }
        assertEquals("DONE", q3["status"])
        assertEquals(1L, q3["rewardGranted"])
        assertEquals("DONE", db.questSteps.first { it["questId"] == "job_3" }["status"])

        // 5. Verify dead flags purged, live & unknown keys preserved
        val cleanedFlags = JSONObject(db.storyStates.first { it["campaignId"] == "camp_a" }["flags"] as String)
        for (deadKey in Migration36To37.DEAD_FLAGS_KEYS) {
            assertFalse("Dead key '$deadKey' must be purged", cleanedFlags.has(deadKey))
        }
        assertTrue("Live key worldFacts must survive", cleanedFlags.has("worldFacts"))
        assertTrue("Frozen-reader key oneShotBriefing must survive", cleanedFlags.has("oneShotBriefing"))
        assertEquals("Unknown key must be preserved", "must_survive", cleanedFlags.optString("unknownFutureFlag"))

        // 6. Non-D&D tables completely untouched
        assertEquals(listOf("chat_1", "chat_2"), db.unrelatedChats)
    }

    @Test
    fun dndTools_operatesOnCharacterSheetOfferedQuestsAndIdLinkedSettlementsShops() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val charDao = InMemoryCharacterDao()
        val settlementDao = InMemorySettlementDao()
        val shopDao = InMemoryShopDao()
        val repo = StoryRepository(
            storyDao = storyDao,
            kbDao = kbDao,
            characterDao = charDao,
            settlementDao = settlementDao,
            shopDao = shopDao
        )
        val cid = "phase3_tools"
        repo.saveCharacterSheet(
            cid,
            CharacterSheet(
                name = "Bram",
                race = "Dwarf",
                cls = "Cleric",
                level = 2,
                hp = 18,
                hpMax = 18,
                ac = 16,
                abilities = listOf(14, 10, 16, 10, 16, 12),
                gold = 25
            )
        )
        repo.saveFaction(
            FactionEntity(
                id = "${cid}_F1",
                campaignId = cid,
                rosterId = "F1",
                name = "Lantern Guild"
            )
        )

        val tools = DndTools(cid, repo)

        // CharacterSheet mutations via DndTools
        val hpMsg = tools.modifyHp(-6)
        assertTrue(hpMsg.contains("12 / 18"))
        assertEquals(12, repo.getCharacterSheet(cid)!!.hp)

        val goldMsg = tools.modifyGold(30)
        assertTrue(goldMsg.contains("55 GP"))
        assertEquals(55, repo.getCharacterSheet(cid)!!.gold)

        val rollMsg = tools.rollCheck("Recall lore", "WIS", 12, false, false)
        assertTrue("WIS 16 -> +3 mod from CharacterSheet", rollMsg.contains("WIS mod +3"))

        // Invent town -> creates LocationEntity, links SettlementEntity.locationId & controllingFactionId, links ShopEntity
        tools.inventTown("Cinderford", "Town", "Ashlands", "Smoky river crossing.", "Lantern Guild")
        val locs = repo.getLocations(cid)
        assertEquals(1, locs.size)
        val set = repo.getSettlements(cid).single()
        assertEquals(locs.single().id, set.locationId)
        assertEquals("${cid}_F1", set.controllingFactionId)
        val townShops = repo.getShopsForSettlement(set.id)
        assertEquals(2, townShops.size)
        assertTrue(townShops.all { it.locationId == locs.single().id && it.shopkeeperNpcId.isNotBlank() })

        // Invent shop -> creates/links shopkeeper NPC and inherits locationId
        tools.inventShop("Cinderford", "Red Anvil", "Blacksmith", "Tova")
        val redAnvil = repo.getShopsForCampaign(cid).first { it.name == "Red Anvil" }
        assertEquals(locs.single().id, redAnvil.locationId)
        assertTrue(redAnvil.shopkeeperNpcId.isNotBlank())
        assertEquals("Tova", repo.getNpcs(cid).first { it.id == redAnvil.shopkeeperNpcId }.name)

        // Post job -> saves OFFERED QuestEntity + QuestStepEntity linked to location & giver NPC
        tools.postJob("Cinderford", "Recover Ash Bells", "Investigation", "Tova", "Search the ruined kiln.", 40)
        val offered = repo.getOfferedQuestsForLocation(cid, locs.single().id)
        assertEquals(1, offered.size)
        assertEquals("OFFERED", offered.single().status)
        assertEquals(redAnvil.shopkeeperNpcId, offered.single().giverNpcId)
        assertEquals(40, offered.single().rewardGold)
        val steps = repo.getStepsForQuest(offered.single().id)
        assertEquals("Search the ruined kiln.", steps.single().text)
    }

    @Test
    fun dndTownService_noticeBoardUsesOfferedQuestsAndShopsLinkNpcAndLocation() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val settlementDao = InMemorySettlementDao()
        val shopDao = InMemoryShopDao()
        val repo = StoryRepository(
            storyDao = storyDao,
            kbDao = kbDao,
            settlementDao = settlementDao,
            shopDao = shopDao
        )
        val cid = "phase3_town_service"
        repo.saveStateLocked(cid, StoryStateEntity(campaignId = cid, day = 3, schemaVersion = 3))
        val loc = LocationEntity(
            id = "${cid}_L1",
            campaignId = cid,
            rosterId = "L1",
            name = "Pinecrest",
            baseDescription = "Timber ridge outpost."
        )
        repo.saveLocation(loc)
        val settlement = com.dmgallery.campfire.dnd.DndTownService.resolveOrCreateSettlement(
            campaignId = cid,
            locationName = "Pinecrest",
            storyRepository = repo,
            skin = CampaignSkin.defaultFantasy()
        )
        assertEquals(loc.id, settlement.locationId)

        val shops = com.dmgallery.campfire.dnd.DndTownService.ensureShopsForSettlement(
            campaignId = cid,
            settlement = settlement,
            storyRepository = repo,
            skin = CampaignSkin.defaultFantasy()
        )
        assertTrue(shops.isNotEmpty())
        val npcsById = repo.getNpcs(cid).associateBy { it.id }
        for (shop in shops) {
            assertEquals(loc.id, shop.locationId)
            assertTrue("shopkeeperNpcId must be populated", shop.shopkeeperNpcId.isNotBlank())
            assertNotNull("shopkeeperNpcId must resolve to an NpcEntity", npcsById[shop.shopkeeperNpcId])
        }

        val firstLeads = com.dmgallery.campfire.dnd.DndTownService.ensureJobsForSettlement(
            campaignId = cid,
            settlement = settlement,
            storyRepository = repo,
            skin = CampaignSkin.defaultFantasy()
        )
        assertEquals(3, firstLeads.size)
        assertTrue(firstLeads.all { it.status == "OFFERED" && it.targetLocationId == loc.id })
        assertTrue(firstLeads.all { it.deadlineDay == 7 }) // day 3 + 4
        assertTrue(firstLeads.all { repo.getStepsForQuest(it.id).isNotEmpty() })

        // Idempotent second call returns existing OFFERED quests without duplicating
        val secondLeads = com.dmgallery.campfire.dnd.DndTownService.ensureJobsForSettlement(
            campaignId = cid,
            settlement = settlement,
            storyRepository = repo,
            skin = CampaignSkin.defaultFantasy()
        )
        assertEquals(firstLeads.map { it.id }.toSet(), secondLeads.map { it.id }.toSet())
    }

    @Test
    fun resolvedSettlementsShopsAndSeasonEngine_preferAuthoritativeLinkedEntitiesOverStaleStrings() = runBlocking {
        val storyDao = InMemoryStoryDao()
        val kbDao = InMemoryKbEntryDao()
        val settlementDao = InMemorySettlementDao()
        val shopDao = InMemoryShopDao()
        val repo = StoryRepository(
            storyDao = storyDao,
            kbDao = kbDao,
            settlementDao = settlementDao,
            shopDao = shopDao
        )
        val cid = "phase3_authoritative_links"
        repo.saveStateLocked(cid, StoryStateEntity(campaignId = cid, currentLocationId = "loc_town", schemaVersion = 3))

        // Canonical Location, Faction, NPC with UPDATED names
        repo.saveLocation(
            LocationEntity(
                id = "loc_town",
                campaignId = cid,
                rosterId = "L1",
                name = "New Harbor",
                baseDescription = "Rebuilt limestone docks.",
                visited = true
            )
        )
        repo.saveLocation(
            LocationEntity(
                id = "loc_shop_interior",
                campaignId = cid,
                rosterId = "L2",
                name = "The Gilded Sextant",
                baseDescription = "Charts and compasses."
            )
        )
        val fac = FactionEntity(
            id = "fac_1",
            campaignId = cid,
            rosterId = "F1",
            name = "Harbor Council",
            influence = "Weak"
        )
        repo.saveFaction(fac)
        repo.saveNpc(
            NpcEntity(
                id = "npc_keeper",
                campaignId = cid,
                rosterId = "N1",
                name = "Captain Mirella",
                homeLocationId = "loc_town",
                lastSeenLocationId = "loc_town"
            )
        )

        // Subordinate settlement & shop with STALE legacy name/description/faction/shopkeeper strings
        repo.saveSettlement(
            SettlementEntity(
                id = "set_1",
                campaignId = cid,
                name = "Stale Old Name",
                type = "Town",
                region = "Coast",
                controllingFaction = "Stale Old Faction",
                description = "Stale old description.",
                locationId = "loc_town",
                controllingFactionId = "fac_1"
            )
        )
        repo.saveShop(
            ShopEntity(
                id = "shop_1",
                campaignId = cid,
                settlementId = "set_1",
                name = "Stale Shop Name",
                type = "General Store",
                shopkeeperName = "Stale Keeper Name",
                locationId = "loc_shop_interior",
                shopkeeperNpcId = "npc_keeper"
            )
        )

        val resolvedSet = repo.getResolvedSettlements(cid).single()
        assertEquals("Location owns settlement name", "New Harbor", resolvedSet.displayName)
        assertEquals("Location owns settlement description", "Rebuilt limestone docks.", resolvedSet.displayDescription)
        assertEquals("Faction owns controlling faction name", "Harbor Council", resolvedSet.controllingFactionName)

        val resolvedShop = repo.getResolvedShops(cid).single()
        assertEquals("Dedicated shop Location owns shop name", "The Gilded Sextant", resolvedShop.displayName)
        assertEquals("NPC owns shopkeeper name", "Captain Mirella", resolvedShop.shopkeeperDisplayName)

        val journalPlace = repo.getJournalVisitedPlaces(cid).single()
        assertEquals("New Harbor", journalPlace.name)
        assertEquals("Harbor Council", journalPlace.controllingFaction)

        // SeasonEngine.markDormantIfDefeatedWeak recognizes control via controllingFactionId even when string is stale!
        SeasonEngine.markDormantIfDefeatedWeak(repo, cid, fac.id)
        val flagsAfter = JSONObject(repo.getState(cid)!!.flags)
        val ledger = NestedFlagsCodec.getFactionEcologyLedger(flagsAfter)
        assertFalse("Faction still controls settlement via controllingFactionId -> must NOT go dormant", ledger[fac.id]?.dormant == true)

        // updateSettlementControl by linked location name updates controllingFactionId too
        val fac2 = FactionEntity(id = "fac_2", campaignId = cid, rosterId = "F2", name = "Tide Syndicate")
        repo.saveFaction(fac2)
        repo.updateSettlementControl(cid, "New Harbor", "Tide Syndicate")
        val updatedSet = repo.getSettlementById("set_1")!!
        assertEquals("fac_2", updatedSet.controllingFactionId)
        assertEquals("Tide Syndicate", updatedSet.controllingFaction)
    }
}
