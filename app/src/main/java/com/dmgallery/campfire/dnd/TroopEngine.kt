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
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.random.Random

/**
 * Unit classifications for the Phase 5 Battlefield / Town Troop layer.
 */
enum class TroopClass(
    val asciiCode: Char,
    val displayName: String,
    val baseSpeedFeet: Int
) {
    FOOT('F', "Foot", 30),
    ARCHER('A', "Archer", 30),
    CASTER('C', "Caster", 30),
    MOUNTED('M', "Mounted", 60);

    companion object {
        fun fromUnitBaseNameOrLabel(baseName: String, label: String): TroopClass {
            val upBase = baseName.trim().uppercase()
            if (upBase.startsWith("TROOP_")) {
                values().firstOrNull { upBase == "TROOP_${it.name}" }?.let { return it }
            }
            val low = "$baseName $label".lowercase()
            return when {
                low.contains("archer") || low.contains("bow") -> ARCHER
                low.contains("caster") || low.contains("mage") -> CASTER
                low.contains("mounted") || low.contains("cavalry") || low.contains("rider") -> MOUNTED
                else -> FOOT
            }
        }
    }
}

enum class TroopTerrain(val label: String) {
    OPEN_GROUND("Open Ground"),
    STREET_OR_BUILDING("Street / Buildings"),
    HIGH_GROUND_OR_WALL("High Ground / Walls")
}

enum class TroopStatus {
    ACTIVE,
    ROUTED,
    WIPED;

    companion object {
        fun fromString(raw: String?): TroopStatus =
            values().firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: ACTIVE
    }
}

/**
 * Class composition of a [TroopEntity] pool (how many Foot, Archer, Caster, Mounted remain).
 */
data class TroopMix(val counts: Map<TroopClass, Int> = emptyMap()) {

    val normalized: Map<TroopClass, Int> = TroopClass.values()
        .mapNotNull { cls -> counts[cls]?.takeIf { it > 0 }?.let { cls to it } }
        .toMap()

    val totalCount: Int get() = normalized.values.sum()

    /**
     * Class with highest count for pure ASCII map badge ([F:12], [A:20], [M:15], [C:8]).
     */
    fun displayClass(): TroopClass =
        normalized.entries
            .maxWithOrNull(compareBy<Map.Entry<TroopClass, Int>> { it.value }.thenBy { -it.key.ordinal })
            ?.key ?: TroopClass.FOOT

    /**
     * Dominant class meeting the >= 40% threshold for Phase 5 terrain bonuses; null if overly fragmented.
     */
    fun qualifiedDominantClass(): TroopClass? {
        val total = totalCount
        if (total <= 0) return null
        val top = normalized.entries
            .maxWithOrNull(compareBy<Map.Entry<TroopClass, Int>> { it.value }.thenBy { -it.key.ordinal })
            ?: return null
        return if (top.value * 10 >= total * 4) top.key else null
    }

    /**
     * Samples up to [requestedCount] units proportionally without replacement using [random],
     * returning (sampledUnits, updatedRemainingMix).
     */
    fun drawUnits(requestedCount: Int, random: Random = Random.Default): Pair<List<TroopClass>, TroopMix> {
        val total = totalCount
        if (total <= 0 || requestedCount <= 0) return emptyList<TroopClass>() to this
        val target = requestedCount.coerceAtMost(total)
        val remaining = normalized.toMutableMap()
        val picked = ArrayList<TroopClass>(target)
        var remTotal = total

        repeat(target) {
            if (remTotal <= 0) return@repeat
            val roll = random.nextInt(remTotal)
            var acc = 0
            var chosen: TroopClass = TroopClass.FOOT
            for (cls in TroopClass.values()) {
                val c = remaining[cls] ?: 0
                if (c <= 0) continue
                acc += c
                if (roll < acc) {
                    chosen = cls
                    break
                }
            }
            picked.add(chosen)
            val prev = remaining[chosen] ?: 0
            if (prev <= 1) remaining.remove(chosen) else remaining[chosen] = prev - 1
            remTotal -= 1
        }
        return picked to TroopMix(remaining)
    }

    /**
     * Returns surviving wave units back into this mix (e.g., on wave victory or flee).
     */
    fun returnUnits(units: List<TroopClass>): TroopMix {
        if (units.isEmpty()) return this
        val next = normalized.toMutableMap()
        for (cls in units) {
            next[cls] = (next[cls] ?: 0) + 1
        }
        return TroopMix(next)
    }

    /**
     * Removes [losses] casualties deterministically across the active classes proportional to headcount.
     */
    fun removeCasualties(losses: Int): TroopMix {
        val total = totalCount
        if (losses <= 0 || total <= 0) return this
        if (losses >= total) return TroopMix(emptyMap())
        val next = normalized.toMutableMap()
        var remLosses = losses
        // Deduct largest class iteratively so multi-class troops degrade smoothly & deterministically
        while (remLosses > 0) {
            val top = next.entries
                .filter { it.value > 0 }
                .maxWithOrNull(compareBy<Map.Entry<TroopClass, Int>> { it.value }.thenBy { -it.key.ordinal })
                ?: break
            if (top.value <= 1) next.remove(top.key) else next[top.key] = top.value - 1
            remLosses -= 1
        }
        return TroopMix(next)
    }

    fun formatSummary(): String {
        if (normalized.isEmpty()) return "0 units"
        return TroopClass.values().mapNotNull { cls ->
            normalized[cls]?.let { count -> "${cls.displayName}: $count" }
        }.joinToString(", ")
    }

    fun toJsonString(): String {
        val obj = JSONObject()
        for ((cls, count) in normalized) {
            if (count > 0) obj.put(cls.name, count)
        }
        return obj.toString()
    }

    companion object {
        fun of(vararg pairs: Pair<TroopClass, Int>): TroopMix = TroopMix(pairs.toMap())

        fun fromJsonString(raw: String, fallbackPool: Int = 0): TroopMix {
            val parsed = runCatching {
                val obj = JSONObject(raw)
                val map = LinkedHashMap<TroopClass, Int>()
                for (cls in TroopClass.values()) {
                    val v = obj.optInt(cls.name, 0)
                    if (v > 0) map[cls] = v
                }
                TroopMix(map)
            }.getOrNull()
            if (parsed != null && (parsed.totalCount > 0 || fallbackPool <= 0)) return parsed
            return if (fallbackPool > 0) TroopMix(mapOf(TroopClass.FOOT to fallbackPool)) else TroopMix()
        }
    }
}

@Entity(
    tableName = "troops",
    indices = [Index(value = ["campaignId", "townMapId"])]
)
data class TroopEntity(
    @PrimaryKey val id: String,
    val campaignId: String,
    val townMapId: String,
    val name: String,
    val faction: String = "",
    val isAllied: Boolean = false,
    val x: Int = 0,
    val y: Int = 0,
    val objectiveX: Int = 0,
    val objectiveY: Int = 0,
    val poolCount: Int = 0,
    val startingPoolCount: Int = 0,
    val mixJson: String = "{}",
    val status: String = "ACTIVE",
    val playerAttached: Boolean = false
) {
    fun mix(): TroopMix = TroopMix.fromJsonString(mixJson, poolCount)

    fun statusEnum(): TroopStatus = TroopStatus.fromString(status)

    fun isActive(): Boolean = statusEnum() == TroopStatus.ACTIVE && poolCount > 0

    fun footprintDim(): Int = TroopEngine.footprintDimForPool(poolCount)

    fun speedFeet(): Int {
        val m = mix()
        return if (m.qualifiedDominantClass() == TroopClass.MOUNTED || m.displayClass() == TroopClass.MOUNTED) 60 else 30
    }

    fun speedSpacesOn(feetPerSquare: Int): Int =
        TroopEngine.computeMovementSquares(speedFeet(), feetPerSquare)

    fun asciiBadge(): String = TroopEngine.asciiTokenForTroop(this)
}

@Dao
interface TroopDao {
    @Query("SELECT * FROM troops WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): TroopEntity?

    @Query("SELECT * FROM troops WHERE campaignId = :campaignId AND townMapId = :townMapId")
    suspend fun getForTownMap(campaignId: String, townMapId: String): List<TroopEntity>

    @Query("SELECT * FROM troops WHERE campaignId = :campaignId")
    suspend fun getAllForCampaign(campaignId: String): List<TroopEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(troop: TroopEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveAll(troops: List<TroopEntity>)

    @Query("DELETE FROM troops WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM troops WHERE campaignId = :campaignId")
    suspend fun deleteForCampaign(campaignId: String)
}

val MIGRATION_31_32 = object : Migration(31, 32) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `troops` (" +
                "`id` TEXT NOT NULL, " +
                "`campaignId` TEXT NOT NULL, " +
                "`townMapId` TEXT NOT NULL, " +
                "`name` TEXT NOT NULL, " +
                "`faction` TEXT NOT NULL DEFAULT '', " +
                "`isAllied` INTEGER NOT NULL DEFAULT 0, " +
                "`x` INTEGER NOT NULL DEFAULT 0, " +
                "`y` INTEGER NOT NULL DEFAULT 0, " +
                "`objectiveX` INTEGER NOT NULL DEFAULT 0, " +
                "`objectiveY` INTEGER NOT NULL DEFAULT 0, " +
                "`poolCount` INTEGER NOT NULL DEFAULT 0, " +
                "`startingPoolCount` INTEGER NOT NULL DEFAULT 0, " +
                "`mixJson` TEXT NOT NULL DEFAULT '{}', " +
                "`status` TEXT NOT NULL DEFAULT 'ACTIVE', " +
                "`playerAttached` INTEGER NOT NULL DEFAULT 0, " +
                "PRIMARY KEY(`id`))"
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_troops_campaignId_townMapId` " +
                "ON `troops` (`campaignId`, `townMapId`)"
        )
    }
}

/**
 * Tracks an active 5-ft wave zoom-in combat engagement that zoomed in from a 10-ft town/battlefield map.
 * Persisted in [StoryStateEntity.flags] so force-stopping mid-wave restores cleanly.
 */
data class TroopEngagementState(
    val townMapId: String,
    val returnX: Int,
    val returnY: Int,
    val waveMapId: String,
    val alliedTroopId: String = "",
    val enemyTroopId: String,
    val waveNumber: Int = 1,
    val savedCompanionsJson: String = "[]"
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("townMapId", townMapId)
        put("returnX", returnX)
        put("returnY", returnY)
        put("waveMapId", waveMapId)
        put("alliedTroopId", alliedTroopId)
        put("enemyTroopId", enemyTroopId)
        put("waveNumber", waveNumber)
        put("savedCompanionsJson", savedCompanionsJson)
    }

    companion object {
        fun fromJson(o: JSONObject?): TroopEngagementState? {
            if (o == null) return null
            val townMapId = o.optString("townMapId").trim()
            val enemyTroopId = o.optString("enemyTroopId").trim()
            if (townMapId.isBlank() || enemyTroopId.isBlank()) return null
            return TroopEngagementState(
                townMapId = townMapId,
                returnX = o.optInt("returnX", 0),
                returnY = o.optInt("returnY", 0),
                waveMapId = o.optString("waveMapId").trim().ifBlank { "wave_$enemyTroopId" },
                alliedTroopId = o.optString("alliedTroopId").trim(),
                enemyTroopId = enemyTroopId,
                waveNumber = o.optInt("waveNumber", 1).coerceAtLeast(1),
                savedCompanionsJson = o.optString("savedCompanionsJson", "[]")
            )
        }
    }
}

data class TroopClashEntry(
    val clashNumber: Int,
    val rollA: Int,
    val totalA: Int,
    val rollB: Int,
    val totalB: Int,
    val winnerId: String,
    val casualtiesInflicted: Int,
    val aPoolAfter: Int,
    val bPoolAfter: Int,
    val note: String
)

data class TroopAutoResolveResult(
    val updatedA: TroopEntity,
    val updatedB: TroopEntity,
    val winnerId: String,
    val clashes: List<TroopClashEntry>,
    val summary: String
)

data class WaveStartResult(
    val engagement: TroopEngagementState,
    val waveMap: ActiveRoomMapState,
    val combatState: CombatState,
    val turnState: TurnState,
    val updatedAlliedTroop: TroopEntity?,
    val updatedEnemyTroop: TroopEntity
)

data class WaveReplenishResult(
    val replenishedNextWave: Boolean,
    val engagement: TroopEngagementState?,
    val combatState: CombatState,
    val turnState: TurnState,
    val sheet: CharacterSheet,
    val restoredTownMap: ActiveRoomMapState? = null,
    val updatedAlliedTroop: TroopEntity? = null,
    val updatedEnemyTroop: TroopEntity? = null,
    val restoredCompanions: List<Enemy> = emptyList(),
    val statusMessage: String = ""
)

data class WaveFleeResult(
    val restoredTownMap: ActiveRoomMapState?,
    val updatedAlliedTroop: TroopEntity?,
    val updatedEnemyTroop: TroopEntity?,
    val restoredCompanions: List<Enemy> = emptyList(),
    val statusMessage: String = ""
)

data class TownTroopStepResult(
    val updatedTroops: List<TroopEntity>,
    val moveAnimations: List<ActorMoveAnimation>,
    val autoResolveLogs: List<String>,
    val pendingPlayerInterceptEnemyId: String? = null
)

/**
 * Pure app-side tactical & campaign troop engine (Phase 5).
 * Owns 10-ft footprints, wave zoom-in (player + up to 4 allies vs up to 7 enemies),
 * wave replenishment, flee-to-town pool restoration, and deterministic multi-clash auto-resolve.
 * Hard-skips all authored Debug #1-#4 one-shot campaigns.
 */
object TroopEngine {

    const val MAX_WAVE_ALLIES = 4
    const val MAX_WAVE_ENEMIES = 7
    const val MAX_AUTO_CLASHES = 64

    fun footprintDimForPool(poolCount: Int): Int = when {
        poolCount <= 0 -> 0
        poolCount <= 12 -> 1
        poolCount <= 30 -> 2
        else -> 3
    }

    fun computeMovementSquares(speedFeet: Int, feetPerSquare: Int, isDash: Boolean = false): Int {
        val safeScale = feetPerSquare.coerceAtLeast(5)
        val base = (speedFeet / safeScale).coerceAtLeast(1)
        return if (isDash) base * 2 else base
    }

    /**
     * Pure printable 7-bit ASCII badge for a troop token (zero emojis): e.g. `[F:12]`, `[A:20]`, `[M:15*]`.
     */
    fun asciiTokenForTroop(troop: TroopEntity): String {
        val code = troop.mix().displayClass().asciiCode
        val count = troop.poolCount.coerceAtLeast(0)
        val star = if (troop.playerAttached) "*" else ""
        return "[$code:$count$star]"
    }

    /**
     * Computes the grid squares occupied by a troop's 1x1 / 2x2 / 3x3 formation anchored at `(troop.x, troop.y)`,
     * clamping within grid bounds so wide units near a gate or wall always render cleanly inside bounds.
     */
    fun occupiedSquaresForTroop(troop: TroopEntity, gridW: Int, gridH: Int): List<GridPos> {
        val dim = troop.footprintDim()
        if (dim <= 0 || gridW <= 0 || gridH <= 0) return emptyList()
        val effDimW = dim.coerceAtMost(gridW)
        val effDimH = dim.coerceAtMost(gridH)
        val startX = troop.x.coerceIn(0, (gridW - effDimW).coerceAtLeast(0))
        val startY = troop.y.coerceIn(0, (gridH - effDimH).coerceAtLeast(0))
        val out = ArrayList<GridPos>(effDimW * effDimH)
        for (dy in 0 until effDimH) {
            for (dx in 0 until effDimW) {
                out.add(GridPos(startX + dx, startY + dy))
            }
        }
        return out
    }

    fun inferTerrainAt(grid: BattleGrid, x: Int, y: Int): TroopTerrain {
        var coverCount = 0
        var wallCount = 0
        for (dy in -1..1) {
            for (dx in -1..1) {
                val tx = (x + dx).coerceIn(0, grid.width - 1)
                val ty = (y + dy).coerceIn(0, grid.height - 1)
                when (grid.tileAt(tx, ty)) {
                    TileType.COVER -> coverCount++
                    TileType.WALL -> wallCount++
                    else -> Unit
                }
            }
        }
        return when {
            coverCount >= 1 -> TroopTerrain.HIGH_GROUND_OR_WALL
            wallCount >= 2 -> TroopTerrain.STREET_OR_BUILDING
            else -> TroopTerrain.OPEN_GROUND
        }
    }

    fun createTroop(
        id: String,
        campaignId: String,
        townMapId: String,
        name: String,
        isAllied: Boolean,
        x: Int,
        y: Int,
        objectiveX: Int,
        objectiveY: Int,
        mix: TroopMix,
        faction: String = "",
        playerAttached: Boolean = false
    ): TroopEntity {
        val total = mix.totalCount.coerceAtLeast(0)
        return TroopEntity(
            id = id,
            campaignId = campaignId,
            townMapId = townMapId,
            name = name,
            faction = faction,
            isAllied = isAllied,
            x = x,
            y = y,
            objectiveX = objectiveX,
            objectiveY = objectiveY,
            poolCount = total,
            startingPoolCount = total,
            mixJson = mix.toJsonString(),
            status = if (total > 0) TroopStatus.ACTIVE.name else TroopStatus.WIPED.name,
            playerAttached = playerAttached
        )
    }

    /**
     * Spawns a deterministic pair of opposing town skirmish troops (Militia Garrison vs Raiders)
     * on open passable tiles of a `TOWN_*` map for manual play & testing. Skips Debug #1-#4 campaigns.
     */
    suspend fun spawnDefaultTownSkirmishTroops(
        campaignId: String,
        townMap: ActiveRoomMapState,
        storyRepository: StoryRepository,
        campaignDao: CampaignDao? = null
    ): List<TroopEntity> {
        val stateFlags = runCatching { JSONObject(storyRepository.getState(campaignId)?.flags.orEmpty()) }.getOrNull() ?: JSONObject()
        if (EpisodeRunner.isClosedCircleActive(stateFlags)) return emptyList()

        val existing = storyRepository.getTroopsForTownMap(campaignId, townMap.mapId)
        if (existing.any { it.isActive() }) return existing

        val grid = townMap.grid
        fun nearestPassable(targetX: Int, targetY: Int): GridPos {
            val sx = targetX.coerceIn(1, (grid.width - 2).coerceAtLeast(1))
            val sy = targetY.coerceIn(1, (grid.height - 2).coerceAtLeast(1))
            if (grid.isPassable(sx, sy)) return GridPos(sx, sy)
            for (r in 1..6) {
                for (dy in -r..r) {
                    for (dx in -r..r) {
                        val cx = (sx + dx).coerceIn(1, grid.width - 2)
                        val cy = (sy + dy).coerceIn(1, grid.height - 2)
                        if (grid.isPassable(cx, cy)) return GridPos(cx, cy)
                    }
                }
            }
            return GridPos(townMap.playerX, townMap.playerY)
        }

        val alliedPos = nearestPassable(townMap.playerX, (townMap.playerY - 2).coerceAtLeast(1))
        val enemyPos = nearestPassable(grid.width - 5, grid.height - 4)

        val allied = createTroop(
            id = "troop_${campaignId}_garrison",
            campaignId = campaignId,
            townMapId = townMap.mapId,
            name = "Town Watch Militia",
            faction = "Town Watch",
            isAllied = true,
            x = alliedPos.x,
            y = alliedPos.y,
            objectiveX = enemyPos.x,
            objectiveY = enemyPos.y,
            mix = TroopMix.of(TroopClass.FOOT to 8, TroopClass.ARCHER to 4),
            playerAttached = false
        )
        val enemy = createTroop(
            id = "troop_${campaignId}_raiders",
            campaignId = campaignId,
            townMapId = townMap.mapId,
            name = "Ironband Raiders",
            faction = "Raiders",
            isAllied = false,
            x = enemyPos.x,
            y = enemyPos.y,
            objectiveX = alliedPos.x,
            objectiveY = alliedPos.y,
            mix = TroopMix.of(TroopClass.FOOT to 10, TroopClass.ARCHER to 4, TroopClass.CASTER to 2),
            playerAttached = false
        )
        storyRepository.saveTroops(campaignId, listOf(allied, enemy))
        return listOf(allied, enemy)
    }

    suspend fun attachOrDetachPlayer(
        campaignId: String,
        troopId: String,
        attach: Boolean,
        storyRepository: StoryRepository
    ): List<TroopEntity> {
        val target = storyRepository.getTroop(troopId) ?: return emptyList()
        val all = storyRepository.getTroopsForTownMap(campaignId, target.townMapId)
        val updated = all.map { t ->
            when {
                t.id == troopId -> t.copy(playerAttached = attach && t.isAllied && t.isActive())
                attach && t.playerAttached -> t.copy(playerAttached = false)
                else -> t
            }
        }
        storyRepository.saveTroops(campaignId, updated)
        return updated
    }

    private fun buildWaveBattleGrid(
        townMap: ActiveRoomMapState,
        centerX: Int,
        centerY: Int,
        terrain: TroopTerrain
    ): BattleGrid {
        val w = 12
        val h = 12
        val half = 5
        val rows = ArrayList<String>(h)
        for (wy in 0 until h) {
            val sb = StringBuilder(w)
            for (wx in 0 until w) {
                if (wx == 0 || wx == w - 1 || wy == 0 || wy == h - 1) {
                    sb.append(TileType.WALL.glyph)
                    continue
                }
                val gx = (centerX - half + wx).coerceIn(0, townMap.grid.width - 1)
                val gy = (centerY - half + wy).coerceIn(0, townMap.grid.height - 1)
                val townTile = townMap.grid.tileAt(gx, gy)
                val ch = when {
                    wy in 5..6 && wx in 3..8 -> TileType.FLOOR.glyph // keep central clash lane passable
                    terrain == TroopTerrain.HIGH_GROUND_OR_WALL && (wx == 2 || wx == 9) && wy in 3..8 -> TileType.COVER.glyph
                    townTile == TileType.COVER -> TileType.COVER.glyph
                    townTile == TileType.DIFFICULT -> TileType.DIFFICULT.glyph
                    else -> TileType.FLOOR.glyph
                }
                sb.append(ch)
            }
            rows.add(sb.toString())
        }
        return BattleGrid(
            width = w,
            height = h,
            locationName = "${townMap.locationName} Skirmish",
            rows = rows,
            feetPerSquare = 5,
            objects = emptyList()
        )
    }

    private fun buildCombatUnitFromClass(
        unitClass: TroopClass,
        index: Int,
        isAlly: Boolean,
        x: Int,
        y: Int,
        random: Random
    ): Enemy {
        val num = index + 1
        val prefix = if (isAlly) "Allied " else ""
        val role = unitClass.displayName
        val idPrefix = if (isAlly) "wave_ally" else "wave_foe"
        val uid = "${idPrefix}_${unitClass.name.lowercase()}_${num}_${random.nextInt(1000, 9999)}"
        return when (unitClass) {
            TroopClass.FOOT -> Enemy(
                id = uid,
                baseName = "Troop_FOOT",
                label = "${prefix}Foot $num",
                hpMax = 16,
                hp = 16,
                ac = 15,
                attackName = "Longsword",
                attackBonus = 4,
                damageExpr = "1d8+2 slashing",
                initMod = 1,
                initiative = random.nextInt(1, 21) + 1,
                x = x,
                y = y,
                speedSpaces = 6
            )
            TroopClass.ARCHER -> Enemy(
                id = uid,
                baseName = "Troop_ARCHER",
                label = "${prefix}Archer $num",
                hpMax = 12,
                hp = 12,
                ac = 13,
                attackName = "Shortsword",
                attackBonus = 4,
                damageExpr = "1d6+2 piercing",
                initMod = 2,
                initiative = random.nextInt(1, 21) + 2,
                x = x,
                y = y,
                rangedAttackName = "Longbow",
                rangedAttackBonus = 5,
                rangedDamageExpr = "1d8+2 piercing",
                rangedRangeSpaces = 16,
                speedSpaces = 6
            )
            TroopClass.CASTER -> Enemy(
                id = uid,
                baseName = "Troop_CASTER",
                label = "${prefix}Caster $num",
                hpMax = 10,
                hp = 10,
                ac = 12,
                attackName = "Quarterstaff",
                attackBonus = 2,
                damageExpr = "1d6 bludgeoning",
                initMod = 1,
                initiative = random.nextInt(1, 21) + 1,
                x = x,
                y = y,
                rangedAttackName = "Arcane Bolt",
                rangedAttackBonus = 5,
                rangedDamageExpr = "1d10+2 force",
                rangedRangeSpaces = 12,
                speedSpaces = 6
            )
            TroopClass.MOUNTED -> Enemy(
                id = uid,
                baseName = "Troop_MOUNTED",
                label = "${prefix}Mounted $num",
                hpMax = 18,
                hp = 18,
                ac = 15,
                attackName = "Cavalry Lance",
                attackBonus = 5,
                damageExpr = "1d10+3 piercing",
                initMod = 2,
                initiative = random.nextInt(1, 21) + 2,
                x = x,
                y = y,
                speedSpaces = 12
            )
        }
    }

    private fun spawnEnemyLinePositions(grid: BattleGrid, count: Int, occupied: MutableSet<GridPos>): List<GridPos> {
        val out = ArrayList<GridPos>(count)
        for (i in 0 until count) {
            val col = (2 + i).coerceIn(1, grid.width - 2)
            val row = if (i < 5) 2 else 3
            val preferred = GridPos(col, row)
            val pos = if (grid.isPassable(preferred.x, preferred.y) && preferred !in occupied) {
                preferred
            } else {
                BattleMap.pickSpawnPosition(grid, i, occupied, preferAdjacentTo = GridPos(grid.width / 2, 2))
            }
            occupied.add(pos)
            out.add(pos)
        }
        return out
    }

    private fun spawnAllyLinePositions(
        grid: BattleGrid,
        playerPos: GridPos,
        count: Int,
        occupied: MutableSet<GridPos>
    ): List<GridPos> {
        val out = ArrayList<GridPos>(count)
        for (i in 0 until count) {
            val pos = BattleMap.pickSpawnPosition(
                grid = grid,
                index = i,
                occupied = occupied,
                preferAdjacentTo = playerPos
            )
            occupied.add(pos)
            out.add(pos)
        }
        return out
    }

    /**
     * Zooms in from a 10-ft town/battlefield map into a 5-ft local slice and begins Wave 1 combat:
     * Player + up to 4 allies drawn from [alliedTroop] vs up to 7 enemies drawn from [enemyTroop].
     * Hard-skips Debug #1-#4 one-shot campaigns.
     */
    suspend fun startWaveEngagement(
        campaignId: String,
        townMap: ActiveRoomMapState,
        alliedTroop: TroopEntity?,
        enemyTroop: TroopEntity,
        sheet: CharacterSheet,
        existingCompanions: List<Enemy> = emptyList(),
        storyRepository: StoryRepository,
        campaignDao: CampaignDao? = null,
        random: Random = Random.Default
    ): WaveStartResult? {
        if (!enemyTroop.isActive()) return null

        val terrain = inferTerrainAt(townMap.grid, enemyTroop.x, enemyTroop.y)
        val waveGrid = buildWaveBattleGrid(townMap, enemyTroop.x, enemyTroop.y, terrain)
        val waveMapId = "wave_${campaignId}_${enemyTroop.id}"

        val playerStartX = (waveGrid.width / 2).coerceIn(1, waveGrid.width - 2)
        val playerStartY = (waveGrid.height - 3).coerceIn(1, waveGrid.height - 2)

        val occupied = hashSetOf(GridPos(playerStartX, playerStartY))

        // Draw up to 7 enemies from enemyTroop's pool
        val (drawnEnemyClasses, enemyMixAfter) = enemyTroop.mix().drawUnits(MAX_WAVE_ENEMIES, random)
        val enemyPositions = spawnEnemyLinePositions(waveGrid, drawnEnemyClasses.size, occupied)
        val waveEnemies = drawnEnemyClasses.mapIndexed { idx, cls ->
            val p = enemyPositions[idx]
            buildCombatUnitFromClass(cls, idx, isAlly = false, x = p.x, y = p.y, random = random)
        }
        val updatedEnemyTroop = enemyTroop.copy(
            poolCount = enemyMixAfter.totalCount,
            mixJson = enemyMixAfter.toJsonString(),
            status = if (enemyMixAfter.totalCount > 0 || waveEnemies.isNotEmpty()) TroopStatus.ACTIVE.name else TroopStatus.WIPED.name
        )

        // Draw up to 4 allies from alliedTroop's pool (if allied troop present & has units)
        var updatedAlliedTroop: TroopEntity? = alliedTroop
        val waveAllies = if (alliedTroop != null && alliedTroop.poolCount > 0) {
            val (drawnAllyClasses, allyMixAfter) = alliedTroop.mix().drawUnits(MAX_WAVE_ALLIES, random)
            val allyPositions = spawnAllyLinePositions(waveGrid, GridPos(playerStartX, playerStartY), drawnAllyClasses.size, occupied)
            updatedAlliedTroop = alliedTroop.copy(
                poolCount = allyMixAfter.totalCount,
                mixJson = allyMixAfter.toJsonString(),
                playerAttached = false
            )
            drawnAllyClasses.mapIndexed { idx, cls ->
                val p = allyPositions[idx]
                buildCombatUnitFromClass(cls, idx, isAlly = true, x = p.x, y = p.y, random = random)
            }
        } else {
            emptyList()
        }

        // Persist updated pools
        val troopsToSave = buildList {
            add(updatedEnemyTroop)
            if (updatedAlliedTroop != null) add(updatedAlliedTroop)
        }
        storyRepository.saveTroops(campaignId, troopsToSave)

        // Persist dedicated 5-ft wave battlemap (never touches the 10-ft town map!)
        val waveMap = ActiveRoomMapState(
            mapId = waveMapId,
            campaignId = campaignId,
            locationId = townMap.locationId,
            locationName = waveGrid.locationName,
            floorIndex = 0,
            roomType = "TROOP_WAVE",
            seed = townMap.seed,
            grid = waveGrid,
            playerX = playerStartX,
            playerY = playerStartY,
            playerElevatedObjectId = "",
            npcs = emptyList(),
            exits = emptyList()
        )
        storyRepository.saveRoomMap(waveMap.toEntity())

        val savedCompJson = JSONArray(existingCompanions.map { it.toJson() }).toString()
        val engagement = TroopEngagementState(
            townMapId = townMap.mapId,
            returnX = townMap.playerX,
            returnY = townMap.playerY,
            waveMapId = waveMapId,
            alliedTroopId = updatedAlliedTroop?.id.orEmpty(),
            enemyTroopId = updatedEnemyTroop.id,
            waveNumber = 1,
            savedCompanionsJson = savedCompJson
        )

        // Save activeRoomMapId + troopEngagement flags
        val st = storyRepository.getState(campaignId) ?: StoryStateEntity(campaignId = campaignId, flags = "{}")
        val fl = runCatching { JSONObject(st.flags) }.getOrDefault(JSONObject())
        NestedFlagsCodec.setActiveRoomMapId(fl, waveMapId)
        NestedFlagsCodec.setTroopEngagement(fl, engagement)
        storyRepository.saveStateLocked(campaignId, st.copy(flags = fl.toString()))

        val playerInit = random.nextInt(1, 21) + sheet.mod(1)
        val rawCombat = CombatState(
            active = true,
            round = 1,
            enemies = waveEnemies,
            turnOrder = emptyList(),
            turnIndex = 0,
            playerInitiative = playerInit,
            grid = waveGrid,
            playerX = playerStartX,
            playerY = playerStartY
        )
        val rawTurn = TurnState(allies = waveAllies).note(
            "=== WAVE 1 vs ${enemyTroop.name} === ${waveAllies.size} allies vs ${waveEnemies.size} foes (Reserve: Allied ${updatedAlliedTroop?.poolCount ?: 0}, Enemy ${updatedEnemyTroop.poolCount})",
            "You clash with ${enemyTroop.name} at close quarters!"
        )
        val opened = CombatTurns.openCombat(rawCombat, rawTurn, sheet, random)
        val finalTurn = if (opened.turn.log.none { it.contains("WAVE 1") }) {
            opened.turn.copy(log = listOf("=== WAVE 1 vs ${enemyTroop.name} ===") + opened.turn.log)
        } else {
            opened.turn
        }

        return WaveStartResult(
            engagement = engagement,
            waveMap = waveMap.copy(playerX = opened.combat.playerX, playerY = opened.combat.playerY),
            combatState = opened.combat,
            turnState = finalTurn,
            updatedAlliedTroop = updatedAlliedTroop,
            updatedEnemyTroop = updatedEnemyTroop
        )
    }

    private fun parseSavedCompanions(json: String): List<Enemy> =
        runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let { obj -> Enemy.fromJson(obj) } }
        }.getOrDefault(emptyList())

    /**
     * Resolves wave end when all wave enemies in [combat] are down.
     * - If [enemyTroop] still has reserve units in `poolCount`, replenishes allies up to 4 (or understrength
     *   if allied reserve is empty) and spawns up to 7 fresh enemies for the next wave.
     * - If `enemyTroop.poolCount == 0`, returns surviving wave allies to [alliedTroop]'s pool, marks
     *   [enemyTroop] `WIPED`, clears [TroopEngagementState], and restores the 10-ft town map at `(returnX, returnY)`.
     */
    suspend fun onWaveEnemiesDefeated(
        campaignId: String,
        engagement: TroopEngagementState,
        combat: CombatState,
        turn: TurnState,
        sheet: CharacterSheet,
        storyRepository: StoryRepository,
        random: Random = Random.Default
    ): WaveReplenishResult {
        val enemyTroop = storyRepository.getTroop(engagement.enemyTroopId)
        val alliedTroop = engagement.alliedTroopId.takeIf { it.isNotBlank() }?.let { storyRepository.getTroop(it) }
        val livingAllies = turn.allies.filter { !it.isDown }

        if (enemyTroop != null && enemyTroop.poolCount > 0) {
            val nextWave = engagement.waveNumber + 1
            val occupied = hashSetOf(GridPos(combat.playerX, combat.playerY))
            livingAllies.forEach { occupied.add(GridPos(it.x, it.y)) }

            // Draw new enemies up to 7
            val (nextEnemyClasses, enemyMixAfter) = enemyTroop.mix().drawUnits(MAX_WAVE_ENEMIES, random)
            val enemyPositions = spawnEnemyLinePositions(combat.grid, nextEnemyClasses.size, occupied)
            val newEnemies = nextEnemyClasses.mapIndexed { idx, cls ->
                val p = enemyPositions[idx]
                buildCombatUnitFromClass(cls, idx, isAlly = false, x = p.x, y = p.y, random = random)
            }
            val savedEnemy = enemyTroop.copy(
                poolCount = enemyMixAfter.totalCount,
                mixJson = enemyMixAfter.toJsonString(),
                status = TroopStatus.ACTIVE.name
            )

            // Replenish fallen allies back up to 4 (or fewer if allied pool runs dry!)
            val slotsOpen = (MAX_WAVE_ALLIES - livingAllies.size).coerceAtLeast(0)
            var savedAllied = alliedTroop
            val reinforcedAllies = if (alliedTroop != null && alliedTroop.poolCount > 0 && slotsOpen > 0) {
                val (newAllyClasses, allyMixAfter) = alliedTroop.mix().drawUnits(slotsOpen, random)
                savedAllied = alliedTroop.copy(
                    poolCount = allyMixAfter.totalCount,
                    mixJson = allyMixAfter.toJsonString()
                )
                val allyPos = spawnAllyLinePositions(
                    combat.grid,
                    GridPos(combat.playerX, combat.playerY),
                    newAllyClasses.size,
                    occupied
                )
                livingAllies + newAllyClasses.mapIndexed { idx, cls ->
                    val p = allyPos[idx]
                    buildCombatUnitFromClass(cls, livingAllies.size + idx, isAlly = true, x = p.x, y = p.y, random = random)
                }
            } else {
                livingAllies
            }

            val toSave = buildList {
                add(savedEnemy)
                if (savedAllied != null) add(savedAllied)
            }
            storyRepository.saveTroops(campaignId, toSave)

            val updatedEng = engagement.copy(waveNumber = nextWave)
            storyRepository.getState(campaignId)?.let { st ->
                val fl = runCatching { JSONObject(st.flags) }.getOrDefault(JSONObject())
                NestedFlagsCodec.setTroopEngagement(fl, updatedEng)
                storyRepository.saveStateLocked(campaignId, st.copy(flags = fl.toString()))
            }

            val refreshedCombat = CombatTurns.withOrder(
                combat.copy(
                    round = combat.round + 1,
                    enemies = newEnemies
                ),
                turn.copy(allies = reinforcedAllies),
                sheet.mod(1)
            )
            val waveTurn = turn.copy(
                allies = reinforcedAllies
            ).note(
                "=== WAVE $nextWave === ${reinforcedAllies.size} allies vs ${newEnemies.size} foes (Reserve: Allied ${savedAllied?.poolCount ?: 0}, Enemy ${savedEnemy.poolCount})",
                "Fresh ${enemyTroop.name} reinforcements surge onto the field!"
            )
            val turnStart = CombatTurns.startPlayerTurn(refreshedCombat, waveTurn, sheet)

            return WaveReplenishResult(
                replenishedNextWave = true,
                engagement = updatedEng,
                combatState = turnStart.combat,
                turnState = turnStart.turn,
                sheet = turnStart.sheet,
                updatedAlliedTroop = savedAllied,
                updatedEnemyTroop = savedEnemy,
                statusMessage = "Wave $nextWave begins! (${newEnemies.size} enemies, ${savedEnemy.poolCount} left in reserve)"
            )
        }

        // All waves defeated -> return living wave allies to pool, wipe enemy, return to 10-ft town map!
        val finalEnemy = enemyTroop?.copy(
            poolCount = 0,
            mixJson = TroopMix().toJsonString(),
            status = TroopStatus.WIPED.name
        )?.also { storyRepository.saveTroop(it) }

        val finalAllied = alliedTroop?.let { a ->
            val returnedClasses = livingAllies.map { TroopClass.fromUnitBaseNameOrLabel(it.baseName, it.label) }
            val nextMix = a.mix().returnUnits(returnedClasses)
            a.copy(
                poolCount = nextMix.totalCount,
                mixJson = nextMix.toJsonString(),
                status = if (nextMix.totalCount > 0) TroopStatus.ACTIVE.name else TroopStatus.WIPED.name
            ).also { storyRepository.saveTroop(it) }
        }

        val restoredTown = restoreTownMapFromEngagement(campaignId, engagement, storyRepository)
        val restoredCompanions = parseSavedCompanions(engagement.savedCompanionsJson)

        return WaveReplenishResult(
            replenishedNextWave = false,
            engagement = null,
            combatState = CombatState.EMPTY,
            turnState = TurnState(allies = restoredCompanions),
            sheet = sheet,
            restoredTownMap = restoredTown,
            updatedAlliedTroop = finalAllied,
            updatedEnemyTroop = finalEnemy,
            restoredCompanions = restoredCompanions,
            statusMessage = "Victory! ${enemyTroop?.name ?: "Enemy force"} defeated across ${engagement.waveNumber} wave(s). Returned to town map."
        )
    }

    /**
     * Fleeing mid-wave returns living wave allies & enemies to their respective pools, clears engagement,
     * and restores the player to the 10-ft town map at `(returnX, returnY)`.
     */
    suspend fun fleeWaveEngagement(
        campaignId: String,
        engagement: TroopEngagementState,
        combat: CombatState,
        turn: TurnState,
        storyRepository: StoryRepository
    ): WaveFleeResult {
        val livingAllies = turn.allies.filter { !it.isDown }
        val livingEnemies = combat.enemies.filter { !it.isDown }

        val updatedEnemy = storyRepository.getTroop(engagement.enemyTroopId)?.let { e ->
            val returned = livingEnemies.map { TroopClass.fromUnitBaseNameOrLabel(it.baseName, it.label) }
            val nextMix = e.mix().returnUnits(returned)
            e.copy(
                poolCount = nextMix.totalCount,
                mixJson = nextMix.toJsonString(),
                status = if (nextMix.totalCount > 0) TroopStatus.ACTIVE.name else TroopStatus.WIPED.name
            ).also { storyRepository.saveTroop(it) }
        }

        val updatedAllied = engagement.alliedTroopId.takeIf { it.isNotBlank() }?.let { id ->
            storyRepository.getTroop(id)?.let { a ->
                val returned = livingAllies.map { TroopClass.fromUnitBaseNameOrLabel(it.baseName, it.label) }
                val nextMix = a.mix().returnUnits(returned)
                a.copy(
                    poolCount = nextMix.totalCount,
                    mixJson = nextMix.toJsonString(),
                    status = if (nextMix.totalCount > 0) TroopStatus.ACTIVE.name else TroopStatus.WIPED.name
                ).also { storyRepository.saveTroop(it) }
            }
        }

        val restoredTown = restoreTownMapFromEngagement(campaignId, engagement, storyRepository)
        val restoredCompanions = parseSavedCompanions(engagement.savedCompanionsJson)

        return WaveFleeResult(
            restoredTownMap = restoredTown,
            updatedAlliedTroop = updatedAllied,
            updatedEnemyTroop = updatedEnemy,
            restoredCompanions = restoredCompanions,
            statusMessage = "Disengaged to town map at (${engagement.returnX}, ${engagement.returnY})."
        )
    }

    private suspend fun restoreTownMapFromEngagement(
        campaignId: String,
        engagement: TroopEngagementState,
        storyRepository: StoryRepository
    ): ActiveRoomMapState? {
        storyRepository.getState(campaignId)?.let { st ->
            val fl = runCatching { JSONObject(st.flags) }.getOrDefault(JSONObject())
            NestedFlagsCodec.setTroopEngagement(fl, null)
            NestedFlagsCodec.setActiveRoomMapId(fl, engagement.townMapId)
            storyRepository.saveStateLocked(campaignId, st.copy(flags = fl.toString()))
        }
        val townEntity = storyRepository.getRoomMap(engagement.townMapId) ?: return null
        val loaded = ActiveRoomMapState.fromEntity(townEntity) ?: return null
        val rx = engagement.returnX.coerceIn(0, (loaded.grid.width - 1).coerceAtLeast(0))
        val ry = engagement.returnY.coerceIn(0, (loaded.grid.height - 1).coerceAtLeast(0))
        val restored = loaded.copy(playerX = rx, playerY = ry, playerElevatedObjectId = "")
        storyRepository.saveRoomMap(restored.toEntity())
        return restored
    }

    /**
     * Approved Phase 0 numbers bonus: +1 per 5 active units, capped at +5.
     */
    fun numbersBonus(poolCount: Int): Int = (poolCount.coerceAtLeast(0) / 5).coerceIn(0, 5)

    /**
     * Approved Phase 0 terrain/class roll bonus:
     * - ARCHER on HIGH_GROUND_OR_WALL: +2
     * - MOUNTED on OPEN_GROUND: +2
     * - FOOT on STREET_OR_BUILDING: +1
     */
    fun clashRollBonus(dominantClass: TroopClass?, terrain: TroopTerrain): Int = when (dominantClass) {
        TroopClass.ARCHER -> if (terrain == TroopTerrain.HIGH_GROUND_OR_WALL) 2 else 0
        TroopClass.MOUNTED -> if (terrain == TroopTerrain.OPEN_GROUND) 2 else 0
        TroopClass.FOOT -> if (terrain == TroopTerrain.STREET_OR_BUILDING) 1 else 0
        else -> 0
    }

    /**
     * Deterministic off-screen multi-clash troop auto-resolve.
     * Repeats clash rolls (1d20 + numbersBonus + classTerrainBonus) until one side reaches 0 pool (WIPED)
     * or drops <= 20% of its starting pool and fails a DC 12 morale check (ROUTED).
     */
    fun autoResolveTroopBattle(
        troopA: TroopEntity,
        troopB: TroopEntity,
        terrainA: TroopTerrain,
        terrainB: TroopTerrain,
        seed: Long = 101L
    ): TroopAutoResolveResult {
        val rng = Random(seed)
        var mixA = troopA.mix()
        var mixB = troopB.mix()
        var statusA = TroopStatus.ACTIVE
        var statusB = TroopStatus.ACTIVE
        val startA = troopA.startingPoolCount.coerceAtLeast(mixA.totalCount).coerceAtLeast(1)
        val startB = troopB.startingPoolCount.coerceAtLeast(mixB.totalCount).coerceAtLeast(1)
        val clashes = ArrayList<TroopClashEntry>()

        for (clashNum in 1..MAX_AUTO_CLASHES) {
            val countA = mixA.totalCount
            val countB = mixB.totalCount
            if (countA <= 0) { statusA = TroopStatus.WIPED; break }
            if (countB <= 0) { statusB = TroopStatus.WIPED; break }

            val domA = mixA.qualifiedDominantClass()
            val domB = mixB.qualifiedDominantClass()

            val d20A = rng.nextInt(1, 21)
            val d20B = rng.nextInt(1, 21)
            val modA = numbersBonus(countA) + clashRollBonus(domA, terrainA)
            val modB = numbersBonus(countB) + clashRollBonus(domB, terrainB)
            val totalA = d20A + modA
            val totalB = d20B + modB

            val aWon = if (totalA != totalB) totalA > totalB else d20A >= d20B
            val margin = abs(totalA - totalB)
            val baseDmg = rng.nextInt(1, 7) + (margin / 3)

            val winnerDom = if (aWon) domA else domB
            val loserDom = if (aWon) domB else domA
            var casualties = baseDmg
            if (winnerDom == TroopClass.CASTER) casualties += 2
            if (loserDom == TroopClass.CASTER) casualties += 1
            if (loserDom == TroopClass.FOOT) casualties -= 1

            val noteTail = StringBuilder()
            if (aWon) {
                val capped = casualties.coerceIn(1, countB)
                mixB = mixB.removeCasualties(capped)
                val remB = mixB.totalCount
                if (remB <= 0) {
                    statusB = TroopStatus.WIPED
                    noteTail.append("${troopB.name} wiped")
                } else if (remB <= (startB * 0.20).toInt().coerceAtLeast(1)) {
                    val morale = rng.nextInt(1, 21)
                    if (morale < 12) {
                        statusB = TroopStatus.ROUTED
                        noteTail.append("${troopB.name} routed (morale $morale vs DC 12)")
                    }
                }
                clashes.add(
                    TroopClashEntry(
                        clashNumber = clashNum,
                        rollA = d20A, totalA = totalA,
                        rollB = d20B, totalB = totalB,
                        winnerId = troopA.id,
                        casualtiesInflicted = capped,
                        aPoolAfter = mixA.totalCount,
                        bPoolAfter = remB,
                        note = noteTail.toString()
                    )
                )
            } else {
                val capped = casualties.coerceIn(1, countA)
                mixA = mixA.removeCasualties(capped)
                val remA = mixA.totalCount
                if (remA <= 0) {
                    statusA = TroopStatus.WIPED
                    noteTail.append("${troopA.name} wiped")
                } else if (remA <= (startA * 0.20).toInt().coerceAtLeast(1)) {
                    val morale = rng.nextInt(1, 21)
                    if (morale < 12) {
                        statusA = TroopStatus.ROUTED
                        noteTail.append("${troopA.name} routed (morale $morale vs DC 12)")
                    }
                }
                clashes.add(
                    TroopClashEntry(
                        clashNumber = clashNum,
                        rollA = d20A, totalA = totalA,
                        rollB = d20B, totalB = totalB,
                        winnerId = troopB.id,
                        casualtiesInflicted = capped,
                        aPoolAfter = remA,
                        bPoolAfter = mixB.totalCount,
                        note = noteTail.toString()
                    )
                )
            }

            if (statusA != TroopStatus.ACTIVE || statusB != TroopStatus.ACTIVE) break
        }

        val finalA = troopA.copy(
            poolCount = mixA.totalCount,
            mixJson = mixA.toJsonString(),
            status = statusA.name,
            playerAttached = if (statusA != TroopStatus.ACTIVE) false else troopA.playerAttached
        )
        val finalB = troopB.copy(
            poolCount = mixB.totalCount,
            mixJson = mixB.toJsonString(),
            status = statusB.name,
            playerAttached = if (statusB != TroopStatus.ACTIVE) false else troopB.playerAttached
        )
        val winnerId = when {
            finalA.isActive() && !finalB.isActive() -> finalA.id
            finalB.isActive() && !finalA.isActive() -> finalB.id
            finalA.poolCount >= finalB.poolCount -> finalA.id
            else -> finalB.id
        }
        val winnerName = if (winnerId == finalA.id) finalA.name else finalB.name
        val summary = "Clash resolved in ${clashes.size} round(s): $winnerName prevails " +
            "(${finalA.name}: ${finalA.poolCount}/${finalA.status}, ${finalB.name}: ${finalB.poolCount}/${finalB.status})."
        return TroopAutoResolveResult(
            updatedA = finalA,
            updatedB = finalB,
            winnerId = winnerId,
            clashes = clashes,
            summary = summary
        )
    }

    /**
     * Advances unengaged troops on a 10-ft town/battlefield map strictly when the game progresses
     * (never on idle wall-clock time). Returns animated path steps, any off-screen auto-resolve logs,
     * and an optional enemy troop ID if an enemy troop intercepted a player/attached troop out of combat.
     */
    suspend fun stepBackgroundTownTroops(
        campaignId: String,
        townMap: ActiveRoomMapState,
        storyRepository: StoryRepository,
        campaignDao: CampaignDao? = null,
        rounds: Int = 1,
        engagedTroopIds: Set<String> = emptySet(),
        playerOutOfCombat: Boolean = false,
        stepSeed: Long = 0L
    ): TownTroopStepResult {
        val stateFlags = runCatching { JSONObject(storyRepository.getState(campaignId)?.flags.orEmpty()) }.getOrNull() ?: JSONObject()
        if (EpisodeRunner.isClosedCircleActive(stateFlags)) {
            return TownTroopStepResult(emptyList(), emptyList(), emptyList())
        }

        val allTroops = storyRepository.getTroopsForTownMap(campaignId, townMap.mapId).toMutableList()
        if (allTroops.isEmpty()) {
            return TownTroopStepResult(emptyList(), emptyList(), emptyList())
        }

        fun isInContactAt(mover: TroopEntity, tx: Int, ty: Int): Boolean {
            val moverDim = mover.footprintDim().coerceAtLeast(1)
            val hitsOpposingTroop = allTroops.any { other ->
                other.id != mover.id &&
                    other.isActive() &&
                    other.id !in engagedTroopIds &&
                    other.isAllied != mover.isAllied &&
                    BattleMap.chebyshevDistance(tx, ty, other.x, other.y) <= maxOf(moverDim, other.footprintDim().coerceAtLeast(1))
            }
            if (hitsOpposingTroop) return true
            if (playerOutOfCombat && !mover.isAllied) {
                if (BattleMap.chebyshevDistance(tx, ty, townMap.playerX, townMap.playerY) <= moverDim) return true
            }
            return false
        }

        val anims = ArrayList<ActorMoveAnimation>()
        val safeRounds = rounds.coerceIn(1, 5)
        for (i in allTroops.indices) {
            val t = allTroops[i]
            if (!t.isActive() || t.id in engagedTroopIds) continue
            if (t.playerAttached) continue // Moves with player on player-initiated town walks
            if (t.x == t.objectiveX && t.y == t.objectiveY) continue
            if (isInContactAt(t, t.x, t.y)) continue

            val budget = t.speedSpacesOn(townMap.grid.feetPerSquare) * safeRounds
            val rawSteps = BattleMap.moveTowardsSteps(
                grid = townMap.grid,
                startX = t.x,
                startY = t.y,
                targetX = t.objectiveX,
                targetY = t.objectiveY,
                maxSpaces = budget,
                blocked = emptySet(),
                stopAdjacent = false
            )
            val contactIdx = rawSteps.indexOfFirst { s -> isInContactAt(t, s.x, s.y) }
            val steps = if (contactIdx >= 0) rawSteps.subList(0, contactIdx + 1) else rawSteps
            if (steps.isNotEmpty()) {
                val dest = steps.last()
                allTroops[i] = t.copy(x = dest.x, y = dest.y)
                anims.add(ActorMoveAnimation(t.id, steps))
            }
        }

        // Check opposing active troop collisions
        val logs = ArrayList<String>()
        var interceptEnemyId: String? = null
        val resolvedIndices = HashSet<Int>()

        for (i in allTroops.indices) {
            val a = allTroops[i]
            if (!a.isActive() || a.id in engagedTroopIds || i in resolvedIndices) continue
            for (j in i + 1 until allTroops.size) {
                val b = allTroops[j]
                if (!b.isActive() || b.id in engagedTroopIds || j in resolvedIndices) continue
                if (a.isAllied == b.isAllied) continue
                val reach = maxOf(a.footprintDim(), b.footprintDim()).coerceAtLeast(1)
                if (BattleMap.chebyshevDistance(a.x, a.y, b.x, b.y) <= reach) {
                    val hasPlayerInvolved = a.playerAttached || b.playerAttached
                    if (hasPlayerInvolved && playerOutOfCombat) {
                        val enemyId = if (!a.isAllied) a.id else b.id
                        if (interceptEnemyId == null) interceptEnemyId = enemyId
                    } else if (!hasPlayerInvolved) {
                        val terrA = inferTerrainAt(townMap.grid, a.x, a.y)
                        val terrB = inferTerrainAt(townMap.grid, b.x, b.y)
                        val battleSeed = stepSeed xor a.id.hashCode().toLong() xor (b.id.hashCode().toLong() shl 16)
                        val res = autoResolveTroopBattle(a, b, terrA, terrB, seed = battleSeed)
                        allTroops[i] = res.updatedA
                        allTroops[j] = res.updatedB
                        resolvedIndices.add(i)
                        resolvedIndices.add(j)
                        logs.add(res.summary)
                    }
                }
            }
        }

        // Solo enemy troop touching player directly out of combat triggers intercept zoom-in
        if (playerOutOfCombat && interceptEnemyId == null) {
            val touchingEnemy = allTroops.firstOrNull { e ->
                !e.isAllied && e.isActive() && e.id !in engagedTroopIds &&
                    BattleMap.chebyshevDistance(e.x, e.y, townMap.playerX, townMap.playerY) <= e.footprintDim().coerceAtLeast(1)
            }
            if (touchingEnemy != null) {
                interceptEnemyId = touchingEnemy.id
            }
        }

        storyRepository.saveTroops(campaignId, allTroops)
        return TownTroopStepResult(
            updatedTroops = allTroops,
            moveAnimations = anims,
            autoResolveLogs = logs,
            pendingPlayerInterceptEnemyId = interceptEnemyId
        )
    }
}
