package com.dmgallery.campfire

import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import org.json.JSONArray
import org.json.JSONObject

/**
 * Phase 3 (DND_STATE_CONSOLIDATION_SPEC): Migration 36 -> 37.
 *
 * 1. Adds ID-link columns to `settlements` (`locationId`, `controllingFactionId`) and
 *    `shops` (`locationId`, `shopkeeperNpcId`), backfilling them from `location`, `faction`,
 *    and `npc` rows within each campaign (unresolved links remain empty string `""`).
 * 2. Migrates any `player_states` rows whose campaign has no `characters` row into a valid
 *    [CharacterSheet] JSON row in `characters`. If both exist, the existing `characters` row wins.
 *    Then drops `player_states`.
 * 3. Migrates `jobs` rows into `quest` (+ `quest_step` for description):
 *    - `AVAILABLE` / `OPEN` -> `OFFERED`
 *    - `ACTIVE` -> `ACTIVE`
 *    - `COMPLETED` / `DONE` -> `DONE` (with `rewardGranted = 1`)
 *    Resolves `issuer` -> `giverNpcId` and `settlementId` -> settlement's `locationId` where possible.
 *    Then drops `jobs`.
 * 4. Drops `proposal` table. Pending proposals are not canon and are discarded.
 * 5. Purges proven-dead `story_state.flags` keys (`wet`, `wetSetBell`, `wetClearBell`, `lost`,
 *    `dcModifier`, `escapeActive`, `escapeFights`, `dangerLevel`, `rejectedProposals`), preserving
 *    all live and unknown keys intact.
 */
object Migration36To37 {

    /**
     * Exact set of `story_state.flags` top-level keys proven by codebase grep to have zero
     * remaining readers after Phase 3. Unknown keys and keys still read by frozen/live engines
     * are preserved untouched.
     */
    val DEAD_FLAGS_KEYS: Set<String> = setOf(
        "wet",
        "wetSetBell",
        "wetClearBell",
        "lost",
        "dcModifier",
        "escapeActive",
        "escapeFights",
        "dangerLevel",
        "rejectedProposals"
    )

    internal fun normalizePlaceName(raw: String): String =
        raw.trim().lowercase()
            .replace(Regex("^(?:the\\s+)?(?:town|city|village|settlement|outpost|fort|hold|port)\\s+of\\s+"), "")
            .replace(Regex("^the\\s+"), "")
            .replace(Regex("\\s+(?:town|city|village|settlement|outpost)$"), "")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()

    internal fun normalizeFactionName(raw: String): String =
        raw.trim().lowercase()
            .replace(Regex("^(?:the\\s+)?(?:order|guild|house|clan|brotherhood|syndicate|watch|guard)\\s+of\\s+"), "")
            .replace(Regex("^the\\s+"), "")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()

    internal fun resolveLocationId(
        settlementId: String,
        settlementName: String,
        locations: List<Pair<String, String>>
    ): String {
        if (locations.isEmpty()) return ""
        locations.firstOrNull { (id, _) -> id == settlementId }?.let { return it.first }
        if (settlementName.isBlank()) return ""
        locations.firstOrNull { (_, name) -> name.equals(settlementName, ignoreCase = true) }
            ?.let { return it.first }
        val normTarget = normalizePlaceName(settlementName)
        if (normTarget.isNotBlank()) {
            locations.firstOrNull { (_, name) -> normalizePlaceName(name) == normTarget }
                ?.let { return it.first }
        }
        return ""
    }

    internal fun resolveFactionId(
        controllingFaction: String,
        factions: List<Pair<String, String>>
    ): String {
        val raw = controllingFaction.trim()
        if (raw.isBlank() || factions.isEmpty()) return ""
        factions.firstOrNull { (id, _) -> id == raw }?.let { return it.first }
        factions.firstOrNull { (_, name) -> name.equals(raw, ignoreCase = true) }
            ?.let { return it.first }
        val normRaw = normalizeFactionName(raw)
        if (normRaw.isNotBlank()) {
            factions.firstOrNull { (_, name) -> normalizeFactionName(name) == normRaw }
                ?.let { return it.first }
            if (normRaw.length >= 4) {
                factions.firstOrNull { (_, name) ->
                    val nf = normalizeFactionName(name)
                    nf.length >= 4 && (normRaw.contains(nf) || nf.contains(normRaw))
                }?.let { return it.first }
            }
        }
        return ""
    }

    internal data class NpcRowRef(
        val id: String,
        val name: String,
        val settlementId: String,
        val homeLocationId: String,
        val lastSeenLocationId: String
    )

    internal fun resolveShopkeeperNpcId(
        shopkeeperName: String,
        settlementId: String,
        shopLocationId: String,
        npcs: List<NpcRowRef>
    ): String {
        val clean = shopkeeperName.trim()
        if (clean.isBlank() || npcs.isEmpty()) return ""
        val exact = npcs.filter { it.name.equals(clean, ignoreCase = true) }
        if (exact.isEmpty()) return ""
        if (exact.size == 1) return exact.first().id
        return exact.firstOrNull { npc ->
            (settlementId.isNotBlank() && npc.settlementId == settlementId) ||
                (shopLocationId.isNotBlank() && (npc.homeLocationId == shopLocationId || npc.lastSeenLocationId == shopLocationId))
        }?.id ?: exact.first().id
    }

    internal fun mapJobStatusToQuestStatus(rawStatus: String): String =
        when (rawStatus.trim().uppercase()) {
            "AVAILABLE", "OPEN", "OFFERED" -> "OFFERED"
            "ACTIVE", "IN_PROGRESS" -> "ACTIVE"
            "COMPLETED", "DONE" -> "DONE"
            "FAILED", "EXPIRED" -> "FAILED"
            else -> "OFFERED"
        }

    internal fun convertPlayerStateToSheetJson(
        name: String,
        race: String,
        className: String,
        level: Int,
        xp: Int,
        hpCurrent: Int,
        hpMax: Int,
        armorClass: Int,
        str: Int,
        dex: Int,
        con: Int,
        intScore: Int,
        wis: Int,
        cha: Int,
        goldGp: Int,
        inventoryJson: String
    ): String {
        val items = mutableListOf<ItemEntry>()
        runCatching {
            val arr = JSONArray(inventoryJson.ifBlank { "[]" })
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i)
                if (obj != null) {
                    val itemName = obj.optString("name").ifBlank { obj.optString("n") }.trim()
                    val qty = obj.optInt("qty", obj.optInt("q", 1)).coerceAtLeast(1)
                    if (itemName.isNotBlank()) items.add(ItemEntry(itemName, qty))
                } else {
                    val strItem = arr.optString(i).trim()
                    if (strItem.isNotBlank()) {
                        CharacterSheet.parseItem(strItem)?.let { items.add(it) }
                    }
                }
            }
        }
        val safeLevel = level.coerceAtLeast(1)
        val safeHpMax = hpMax.coerceAtLeast(1)
        val safeHp = hpCurrent.coerceIn(0, safeHpMax)
        val sheet = CharacterSheet(
            name = name.trim().ifBlank { "Adventurer" },
            race = race.trim(),
            cls = className.trim(),
            level = safeLevel,
            hpMax = safeHpMax,
            hp = safeHp,
            ac = armorClass.coerceAtLeast(1),
            abilities = listOf(str, dex, con, intScore, wis, cha),
            inventory = items,
            gold = goldGp.coerceAtLeast(0),
            xp = xp.coerceAtLeast(0),
            hitDiceMax = safeLevel
        )
        return sheet.toJson().toString()
    }

    /**
     * Removes only keys in [DEAD_FLAGS_KEYS] from a `story_state.flags` JSON string.
     * Returns `null` if no dead keys were present (or if JSON could not be parsed), so the caller
     * skips unnecessary UPDATE writes and never corrupts unknown/non-standard payloads.
     */
    internal fun purgeDeadFlagsJson(rawFlags: String): String? {
        if (rawFlags.isBlank()) return null
        val obj = runCatching { JSONObject(rawFlags) }.getOrNull() ?: return null
        var changed = false
        for (deadKey in DEAD_FLAGS_KEYS) {
            if (obj.has(deadKey)) {
                obj.remove(deadKey)
                changed = true
            }
        }
        return if (changed) obj.toString() else null
    }
}

val MIGRATION_36_37 = object : Migration(36, 37) {
    override suspend fun migrate(connection: SQLiteConnection) {
        // 1. Add ID-link columns to settlements and shops
        connection.execSQL("ALTER TABLE `settlements` ADD COLUMN `locationId` TEXT NOT NULL DEFAULT ''")
        connection.execSQL("ALTER TABLE `settlements` ADD COLUMN `controllingFactionId` TEXT NOT NULL DEFAULT ''")
        connection.execSQL("ALTER TABLE `shops` ADD COLUMN `locationId` TEXT NOT NULL DEFAULT ''")
        connection.execSQL("ALTER TABLE `shops` ADD COLUMN `shopkeeperNpcId` TEXT NOT NULL DEFAULT ''")

        // Load lookup tables grouped by campaignId
        val locationsByCampaign = LinkedHashMap<String, MutableList<Pair<String, String>>>()
        connection.prepare("SELECT `id`, `campaignId`, `name` FROM `location`").use { stmt ->
            while (stmt.step()) {
                val id = stmt.getText(0)
                val cid = stmt.getText(1)
                val name = stmt.getText(2)
                locationsByCampaign.getOrPut(cid) { mutableListOf() }.add(id to name)
            }
        }

        val factionsByCampaign = LinkedHashMap<String, MutableList<Pair<String, String>>>()
        connection.prepare("SELECT `id`, `campaignId`, `name` FROM `faction`").use { stmt ->
            while (stmt.step()) {
                val id = stmt.getText(0)
                val cid = stmt.getText(1)
                val name = stmt.getText(2)
                factionsByCampaign.getOrPut(cid) { mutableListOf() }.add(id to name)
            }
        }

        val npcsByCampaign = LinkedHashMap<String, MutableList<Migration36To37.NpcRowRef>>()
        connection.prepare(
            "SELECT `id`, `campaignId`, `name`, `settlementId`, `homeLocationId`, `lastSeenLocationId` FROM `npc`"
        ).use { stmt ->
            while (stmt.step()) {
                val npc = Migration36To37.NpcRowRef(
                    id = stmt.getText(0),
                    name = stmt.getText(2),
                    settlementId = stmt.getText(3),
                    homeLocationId = stmt.getText(4),
                    lastSeenLocationId = stmt.getText(5)
                )
                val cid = stmt.getText(1)
                npcsByCampaign.getOrPut(cid) { mutableListOf() }.add(npc)
            }
        }

        // 2. Backfill settlements.locationId and settlements.controllingFactionId
        data class SettlementMigrationRow(
            val id: String,
            val campaignId: String,
            val name: String,
            val controllingFaction: String
        )
        val settlements = mutableListOf<SettlementMigrationRow>()
        connection.prepare("SELECT `id`, `campaignId`, `name`, `controllingFaction` FROM `settlements`").use { stmt ->
            while (stmt.step()) {
                settlements.add(
                    SettlementMigrationRow(
                        id = stmt.getText(0),
                        campaignId = stmt.getText(1),
                        name = stmt.getText(2),
                        controllingFaction = stmt.getText(3)
                    )
                )
            }
        }
        val settlementLocationById = LinkedHashMap<String, String>()
        for (s in settlements) {
            val locId = Migration36To37.resolveLocationId(
                settlementId = s.id,
                settlementName = s.name,
                locations = locationsByCampaign[s.campaignId].orEmpty()
            )
            val facId = Migration36To37.resolveFactionId(
                controllingFaction = s.controllingFaction,
                factions = factionsByCampaign[s.campaignId].orEmpty()
            )
            settlementLocationById[s.id] = locId
            if (locId.isNotBlank() || facId.isNotBlank()) {
                connection.prepare(
                    "UPDATE `settlements` SET `locationId` = ?, `controllingFactionId` = ? WHERE `id` = ?"
                ).use { upd ->
                    upd.bindText(1, locId)
                    upd.bindText(2, facId)
                    upd.bindText(3, s.id)
                    upd.step()
                }
            }
        }

        // 3. Backfill shops.locationId and shops.shopkeeperNpcId
        data class ShopMigrationRow(
            val id: String,
            val campaignId: String,
            val settlementId: String,
            val name: String,
            val shopkeeperName: String
        )
        val shops = mutableListOf<ShopMigrationRow>()
        connection.prepare("SELECT `id`, `campaignId`, `settlementId`, `name`, `shopkeeperName` FROM `shops`").use { stmt ->
            while (stmt.step()) {
                shops.add(
                    ShopMigrationRow(
                        id = stmt.getText(0),
                        campaignId = stmt.getText(1),
                        settlementId = stmt.getText(2),
                        name = stmt.getText(3),
                        shopkeeperName = stmt.getText(4)
                    )
                )
            }
        }
        for (shop in shops) {
            val campLocs = locationsByCampaign[shop.campaignId].orEmpty()
            val locId = settlementLocationById[shop.settlementId]?.takeIf { it.isNotBlank() }
                ?: campLocs.firstOrNull { (id, _) -> id == shop.settlementId }?.first
                ?: campLocs.firstOrNull { (_, name) -> name.equals(shop.name, ignoreCase = true) }?.first
                ?: ""
            val keeperNpcId = Migration36To37.resolveShopkeeperNpcId(
                shopkeeperName = shop.shopkeeperName,
                settlementId = shop.settlementId,
                shopLocationId = locId,
                npcs = npcsByCampaign[shop.campaignId].orEmpty()
            )
            if (locId.isNotBlank() || keeperNpcId.isNotBlank()) {
                connection.prepare(
                    "UPDATE `shops` SET `locationId` = ?, `shopkeeperNpcId` = ? WHERE `id` = ?"
                ).use { upd ->
                    upd.bindText(1, locId)
                    upd.bindText(2, keeperNpcId)
                    upd.bindText(3, shop.id)
                    upd.step()
                }
            }
        }

        // 4. Convert player_states -> characters (sheet wins if both exist), then drop player_states
        val existingCharCampaigns = HashSet<String>()
        connection.prepare("SELECT `campaignId` FROM `characters`").use { stmt ->
            while (stmt.step()) {
                existingCharCampaigns.add(stmt.getText(0))
            }
        }
        data class PlayerStateMigrationRow(
            val campaignId: String,
            val name: String,
            val race: String,
            val className: String,
            val level: Int,
            val xp: Int,
            val hpCurrent: Int,
            val hpMax: Int,
            val armorClass: Int,
            val str: Int,
            val dex: Int,
            val con: Int,
            val intScore: Int,
            val wis: Int,
            val cha: Int,
            val goldGp: Int,
            val inventoryJson: String
        )
        val playerRows = mutableListOf<PlayerStateMigrationRow>()
        connection.prepare(
            "SELECT `campaignId`, `name`, `race`, `className`, `level`, `xp`, `hpCurrent`, `hpMax`, " +
                "`armorClass`, `str`, `dex`, `con`, `intScore`, `wis`, `cha`, `goldGp`, `inventoryJson` FROM `player_states`"
        ).use { stmt ->
            while (stmt.step()) {
                playerRows.add(
                    PlayerStateMigrationRow(
                        campaignId = stmt.getText(0),
                        name = stmt.getText(1),
                        race = stmt.getText(2),
                        className = stmt.getText(3),
                        level = stmt.getLong(4).toInt(),
                        xp = stmt.getLong(5).toInt(),
                        hpCurrent = stmt.getLong(6).toInt(),
                        hpMax = stmt.getLong(7).toInt(),
                        armorClass = stmt.getLong(8).toInt(),
                        str = stmt.getLong(9).toInt(),
                        dex = stmt.getLong(10).toInt(),
                        con = stmt.getLong(11).toInt(),
                        intScore = stmt.getLong(12).toInt(),
                        wis = stmt.getLong(13).toInt(),
                        cha = stmt.getLong(14).toInt(),
                        goldGp = stmt.getLong(15).toInt(),
                        inventoryJson = stmt.getText(16)
                    )
                )
            }
        }
        val nowMs = System.currentTimeMillis()
        for (ps in playerRows) {
            if (ps.campaignId in existingCharCampaigns) continue // CharacterSheet wins if both exist
            val sheetJson = Migration36To37.convertPlayerStateToSheetJson(
                name = ps.name,
                race = ps.race,
                className = ps.className,
                level = ps.level,
                xp = ps.xp,
                hpCurrent = ps.hpCurrent,
                hpMax = ps.hpMax,
                armorClass = ps.armorClass,
                str = ps.str,
                dex = ps.dex,
                con = ps.con,
                intScore = ps.intScore,
                wis = ps.wis,
                cha = ps.cha,
                goldGp = ps.goldGp,
                inventoryJson = ps.inventoryJson
            )
            connection.prepare(
                "INSERT OR IGNORE INTO `characters` (`campaignId`, `json`, `updatedAt`) VALUES (?, ?, ?)"
            ).use { ins ->
                ins.bindText(1, ps.campaignId)
                ins.bindText(2, sheetJson)
                ins.bindLong(3, nowMs)
                ins.step()
            }
            existingCharCampaigns.add(ps.campaignId)
        }
        connection.execSQL("DROP TABLE IF EXISTS `player_states`")

        // 5. Convert jobs -> quest (+ quest_step for description), then drop jobs
        val existingQuestIds = HashSet<String>()
        val questRostersByCampaign = LinkedHashMap<String, MutableList<String>>()
        val maxSortByCampaign = LinkedHashMap<String, Int>()
        connection.prepare("SELECT `id`, `campaignId`, `rosterId`, `sortIndex` FROM `quest`").use { stmt ->
            while (stmt.step()) {
                val id = stmt.getText(0)
                val cid = stmt.getText(1)
                val rid = stmt.getText(2)
                val sortIdx = stmt.getLong(3).toInt()
                existingQuestIds.add(id)
                questRostersByCampaign.getOrPut(cid) { mutableListOf() }.add(rid)
                val prev = maxSortByCampaign[cid] ?: -1
                if (sortIdx > prev) maxSortByCampaign[cid] = sortIdx
            }
        }
        data class JobMigrationRow(
            val id: String,
            val campaignId: String,
            val settlementId: String,
            val title: String,
            val jobType: String,
            val issuer: String,
            val description: String,
            val rewardGp: Int,
            val rewardXp: Int,
            val status: String,
            val expiresDay: Int
        )
        val jobs = mutableListOf<JobMigrationRow>()
        connection.prepare(
            "SELECT `id`, `campaignId`, `settlementId`, `title`, `jobType`, `issuer`, `description`, " +
                "`rewardGp`, `rewardXp`, `status`, `expiresDay` FROM `jobs`"
        ).use { stmt ->
            while (stmt.step()) {
                jobs.add(
                    JobMigrationRow(
                        id = stmt.getText(0),
                        campaignId = stmt.getText(1),
                        settlementId = stmt.getText(2),
                        title = stmt.getText(3),
                        jobType = stmt.getText(4),
                        issuer = stmt.getText(5),
                        description = stmt.getText(6),
                        rewardGp = stmt.getLong(7).toInt(),
                        rewardXp = stmt.getLong(8).toInt(),
                        status = stmt.getText(9),
                        expiresDay = stmt.getLong(10).toInt()
                    )
                )
            }
        }
        for (job in jobs) {
            val mappedStatus = Migration36To37.mapJobStatusToQuestStatus(job.status)
            val campNpcs = npcsByCampaign[job.campaignId].orEmpty()
            val giverNpcId = campNpcs.firstOrNull { it.name.equals(job.issuer.trim(), ignoreCase = true) }?.id.orEmpty()
            val campLocs = locationsByCampaign[job.campaignId].orEmpty()
            val targetLocationId = settlementLocationById[job.settlementId]?.takeIf { it.isNotBlank() }
                ?: campLocs.firstOrNull { (id, _) -> id == job.settlementId }?.first
                ?: job.settlementId

            val baseQuestId = if (job.id.startsWith("job_")) job.id else "job_${job.id}"
            var questId = baseQuestId
            var suffix = 1
            while (questId in existingQuestIds) {
                questId = "${baseQuestId}_$suffix"
                suffix++
            }
            existingQuestIds.add(questId)

            val campRosters = questRostersByCampaign.getOrPut(job.campaignId) { mutableListOf() }
            val rosterId = StoryRepository.nextRosterId("Q", campRosters)
            campRosters.add(rosterId)
            val nextSort = (maxSortByCampaign[job.campaignId] ?: -1) + 1
            maxSortByCampaign[job.campaignId] = nextSort

            val rewardGranted = if (mappedStatus == "DONE") 1L else 0L
            connection.prepare(
                "INSERT INTO `quest` (`id`, `campaignId`, `rosterId`, `title`, `status`, `giverNpcId`, " +
                    "`targetLocationId`, `rewardXp`, `rewardGold`, `rewardItems`, `rewardGranted`, " +
                    "`deadlineDay`, `deadlineMinute`, `sortIndex`, `kbEntryId`) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, '[]', ?, ?, NULL, ?, '')"
            ).use { ins ->
                ins.bindText(1, questId)
                ins.bindText(2, job.campaignId)
                ins.bindText(3, rosterId)
                ins.bindText(4, job.title.trim().ifBlank { job.jobType.ifBlank { "Notice Board Contract" } })
                ins.bindText(5, mappedStatus)
                ins.bindText(6, giverNpcId)
                ins.bindText(7, targetLocationId)
                ins.bindLong(8, job.rewardXp.coerceAtLeast(0).toLong())
                ins.bindLong(9, job.rewardGp.coerceAtLeast(0).toLong())
                ins.bindLong(10, rewardGranted)
                if (job.expiresDay > 0) ins.bindLong(11, job.expiresDay.toLong()) else ins.bindNull(11)
                ins.bindLong(12, nextSort.toLong())
                ins.step()
            }

            val stepText = job.description.trim()
            if (stepText.isNotBlank()) {
                val stepStatus = if (mappedStatus == "DONE") "DONE" else "ACTIVE"
                connection.prepare(
                    "INSERT OR IGNORE INTO `quest_step` (`id`, `campaignId`, `questId`, `rosterId`, `idx`, " +
                        "`text`, `status`, `triggerType`, `triggerRef`, `routes`, `carryItem`, `playerText`) " +
                        "VALUES (?, ?, ?, ?, 0, ?, ?, 'MANUAL', '', '[]', NULL, ?)"
                ).use { insStep ->
                    insStep.bindText(1, "${questId}_S1")
                    insStep.bindText(2, job.campaignId)
                    insStep.bindText(3, questId)
                    insStep.bindText(4, "${rosterId}.1")
                    insStep.bindText(5, stepText)
                    insStep.bindText(6, stepStatus)
                    insStep.bindText(7, stepText)
                    insStep.step()
                }
            }
        }
        connection.execSQL("DROP TABLE IF EXISTS `jobs`")

        // 6. Drop proposal table (pending proposals are not canon and are discarded)
        connection.execSQL("DROP TABLE IF EXISTS `proposal`")

        // 7. Purge proven-dead story_state.flags keys (preserving all live and unknown keys)
        val statesToClean = mutableListOf<Pair<String, String>>()
        connection.prepare("SELECT `campaignId`, `flags` FROM `story_state`").use { stmt ->
            while (stmt.step()) {
                statesToClean.add(stmt.getText(0) to stmt.getText(1))
            }
        }
        for ((cid, rawFlags) in statesToClean) {
            val cleaned = Migration36To37.purgeDeadFlagsJson(rawFlags) ?: continue
            connection.prepare("UPDATE `story_state` SET `flags` = ? WHERE `campaignId` = ?").use { upd ->
                upd.bindText(1, cleaned)
                upd.bindText(2, cid)
                upd.step()
            }
        }
    }
}
