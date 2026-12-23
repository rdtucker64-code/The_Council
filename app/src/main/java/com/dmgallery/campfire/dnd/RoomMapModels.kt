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

enum class SubCellAnchor {
    CENTER,
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    NORTH_EDGE,
    SOUTH_EDGE,
    EAST_EDGE,
    WEST_EDGE;

    companion object {
        fun fromString(raw: String?): SubCellAnchor =
            values().firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: CENTER
    }
}

/**
 * Real-world proportional bounds expressed in grid-square coordinates (where 1.0 = one square, e.g. 5 ft).
 * Used both by unit tests (to verify a corner desk sits in the corner and a 7x4 bed spans ~1.4 x 0.8 squares)
 * and by BattleMapView's Canvas renderer.
 */
data class FurnitureNormalizedBounds(
    val leftSquares: Float,
    val topSquares: Float,
    val widthSquares: Float,
    val heightSquares: Float
) {
    val rightSquares: Float get() = leftSquares + widthSquares
    val bottomSquares: Float get() = topSquares + heightSquares

    fun containsGridPoint(gx: Float, gy: Float): Boolean =
        gx in leftSquares..rightSquares && gy in topSquares..bottomSquares
}

data class FurnitureObject(
    val id: String,
    val catalogId: String,
    val name: String,
    val asciiTag: String = defaultAsciiTag(catalogId, name),
    val gridX: Int,
    val gridY: Int,
    val widthFeet: Float,
    val depthFeet: Float,
    val footprintW: Int = 1,
    val footprintH: Int = 1,
    val anchor: SubCellAnchor = SubCellAnchor.CENTER,
    val blocksMovement: Boolean = false,
    val grantsCover: Boolean = false,
    val climbable: Boolean = false,
    val climbDc: Int = DEFAULT_CLIMB_DC,
    val interactable: Boolean = false,
    val interactionVerb: String = "Examine",
    val opened: Boolean = false,
    val locked: Boolean = false,
    val lockDc: Int = 12,
    val trapped: Boolean = false,
    val trapDc: Int = 12,
    val trapDamageDice: String = "1d6"
) {
    fun occupiesSquare(x: Int, y: Int): Boolean =
        x in gridX until (gridX + footprintW.coerceAtLeast(1)) &&
            y in gridY until (gridY + footprintH.coerceAtLeast(1))

    fun occupiedSquares(): List<GridPos> {
        val out = ArrayList<GridPos>(footprintW * footprintH)
        for (dy in 0 until footprintH.coerceAtLeast(1)) {
            for (dx in 0 until footprintW.coerceAtLeast(1)) {
                out.add(GridPos(gridX + dx, gridY + dy))
            }
        }
        return out
    }

    /**
     * Computes exact real-world size & sub-square placement inside [gridX..gridX+footprintW, gridY..gridY+footprintH].
     * A 2x2 ft chest in a 5 ft square has widthSquares = 0.4f, heightSquares = 0.4f.
     * A 7x4 ft bed across 2x1 squares has widthSquares = 1.4f, heightSquares = 0.8f.
     * A 4x2.5 ft desk in TOP_RIGHT corner sits flush near the top-right corner of its square.
     */
    fun computeDrawBounds(feetPerSquare: Float = 5f): FurnitureNormalizedBounds {
        val scale = feetPerSquare.coerceAtLeast(1f)
        val maxW = footprintW.coerceAtLeast(1).toFloat()
        val maxH = footprintH.coerceAtLeast(1).toFloat()
        val pad = 0.06f

        val wSq = (widthFeet / scale).coerceIn(0.24f, (maxW - pad * 2).coerceAtLeast(0.24f))
        val hSq = (depthFeet / scale).coerceIn(0.24f, (maxH - pad * 2).coerceAtLeast(0.24f))

        val leftOffset = when (anchor) {
            SubCellAnchor.TOP_LEFT, SubCellAnchor.BOTTOM_LEFT, SubCellAnchor.WEST_EDGE -> pad
            SubCellAnchor.TOP_RIGHT, SubCellAnchor.BOTTOM_RIGHT, SubCellAnchor.EAST_EDGE -> (maxW - wSq - pad).coerceAtLeast(pad)
            SubCellAnchor.CENTER, SubCellAnchor.NORTH_EDGE, SubCellAnchor.SOUTH_EDGE -> ((maxW - wSq) * 0.5f).coerceAtLeast(pad)
        }
        val topOffset = when (anchor) {
            SubCellAnchor.TOP_LEFT, SubCellAnchor.TOP_RIGHT, SubCellAnchor.NORTH_EDGE -> pad
            SubCellAnchor.BOTTOM_LEFT, SubCellAnchor.BOTTOM_RIGHT, SubCellAnchor.SOUTH_EDGE -> (maxH - hSq - pad).coerceAtLeast(pad)
            SubCellAnchor.CENTER, SubCellAnchor.EAST_EDGE, SubCellAnchor.WEST_EDGE -> ((maxH - hSq) * 0.5f).coerceAtLeast(pad)
        }

        return FurnitureNormalizedBounds(
            leftSquares = gridX + leftOffset,
            topSquares = gridY + topOffset,
            widthSquares = wSq,
            heightSquares = hSq
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("catalogId", catalogId)
        put("name", name)
        put("asciiTag", asciiTag)
        put("gridX", gridX)
        put("gridY", gridY)
        put("widthFeet", widthFeet.toDouble())
        put("depthFeet", depthFeet.toDouble())
        put("footprintW", footprintW)
        put("footprintH", footprintH)
        put("anchor", anchor.name)
        put("blocksMovement", blocksMovement)
        put("grantsCover", grantsCover)
        put("climbable", climbable)
        put("climbDc", climbDc)
        put("interactable", interactable)
        put("interactionVerb", interactionVerb)
        put("opened", opened)
        if (locked) put("locked", true)
        if (lockDc != 12) put("lockDc", lockDc)
        if (trapped) put("trapped", true)
        if (trapDc != 12) put("trapDc", trapDc)
        if (trapDamageDice != "1d6") put("trapDamageDice", trapDamageDice)
    }

    companion object {
        const val DEFAULT_CLIMB_DC = 5

        fun defaultAsciiTag(catalogId: String, name: String): String {
            val key = catalogId.ifBlank { name }.trim().lowercase()
            return when {
                key.contains("chest") || key.contains("strongbox") || key.contains("footlocker") -> "ch"
                key.contains("bed") || key.contains("bunk") || key.contains("cot") -> "bed"
                key.contains("desk") -> "dsk"
                key.contains("table") -> "tbl"
                key.contains("chair") || key.contains("stool") -> "chr"
                key.contains("crate") -> "crt"
                key.contains("barrel") || key.contains("cask") -> "brl"
                key.contains("bar") || key.contains("counter") -> "bar"
                key.contains("wardrobe") || key.contains("cabinet") -> "cab"
                key.contains("shelf") || key.contains("book") -> "bk"
                key.contains("pillar") || key.contains("column") -> "plr"
                key.contains("stall") -> "stl"
                else -> key.filter { it.isLetterOrDigit() }.take(3).ifBlank { "obj" }
            }
        }

        fun fromJson(o: JSONObject?): FurnitureObject? {
            if (o == null) return null
            val id = o.optString("id").trim()
            val name = o.optString("name").trim()
            if (id.isBlank() || name.isBlank()) return null
            val cat = o.optString("catalogId", name.lowercase()).trim()
            return FurnitureObject(
                id = id,
                catalogId = cat,
                name = name,
                asciiTag = o.optString("asciiTag").trim().ifBlank { defaultAsciiTag(cat, name) },
                gridX = o.optInt("gridX", 0),
                gridY = o.optInt("gridY", 0),
                widthFeet = o.optDouble("widthFeet", 3.0).toFloat(),
                depthFeet = o.optDouble("depthFeet", 3.0).toFloat(),
                footprintW = o.optInt("footprintW", 1).coerceAtLeast(1),
                footprintH = o.optInt("footprintH", 1).coerceAtLeast(1),
                anchor = SubCellAnchor.fromString(o.optString("anchor")),
                blocksMovement = o.optBoolean("blocksMovement", false),
                grantsCover = o.optBoolean("grantsCover", false),
                climbable = o.optBoolean("climbable", false),
                climbDc = o.optInt("climbDc", DEFAULT_CLIMB_DC),
                interactable = o.optBoolean("interactable", false),
                interactionVerb = o.optString("interactionVerb", "Examine").ifBlank { "Examine" },
                opened = o.optBoolean("opened", false),
                locked = o.optBoolean("locked", false),
                lockDc = o.optInt("lockDc", 12),
                trapped = o.optBoolean("trapped", false),
                trapDc = o.optInt("trapDc", 12),
                trapDamageDice = o.optString("trapDamageDice", "1d6").ifBlank { "1d6" }
            )
        }

        fun chest(
            id: String = "obj_chest",
            name: String = "Wooden Chest",
            gridX: Int,
            gridY: Int,
            anchor: SubCellAnchor = SubCellAnchor.BOTTOM_LEFT
        ): FurnitureObject = FurnitureObject(
            id = id,
            catalogId = "chest",
            name = name,
            asciiTag = "ch",
            gridX = gridX,
            gridY = gridY,
            widthFeet = 2f,
            depthFeet = 2f,
            footprintW = 1,
            footprintH = 1,
            anchor = anchor,
            blocksMovement = false,
            grantsCover = false,
            climbable = false,
            interactable = true,
            interactionVerb = "Open / Search"
        )

        fun bed(
            id: String = "obj_bed",
            name: String = "Bed",
            gridX: Int,
            gridY: Int,
            horizontal: Boolean = true,
            anchor: SubCellAnchor = if (horizontal) SubCellAnchor.NORTH_EDGE else SubCellAnchor.WEST_EDGE
        ): FurnitureObject = FurnitureObject(
            id = id,
            catalogId = "bed",
            name = name,
            asciiTag = "bed",
            gridX = gridX,
            gridY = gridY,
            widthFeet = if (horizontal) 7f else 4f,
            depthFeet = if (horizontal) 4f else 7f,
            footprintW = if (horizontal) 2 else 1,
            footprintH = if (horizontal) 1 else 2,
            anchor = anchor,
            blocksMovement = true,
            grantsCover = true,
            climbable = true,
            climbDc = DEFAULT_CLIMB_DC,
            interactable = true,
            interactionVerb = "Inspect Bed"
        )

        fun desk(
            id: String = "obj_desk",
            name: String = "Corner Desk",
            gridX: Int,
            gridY: Int,
            anchor: SubCellAnchor = SubCellAnchor.TOP_RIGHT
        ): FurnitureObject = FurnitureObject(
            id = id,
            catalogId = "desk",
            name = name,
            asciiTag = "dsk",
            gridX = gridX,
            gridY = gridY,
            widthFeet = 4f,
            depthFeet = 2.5f,
            footprintW = 1,
            footprintH = 1,
            anchor = anchor,
            blocksMovement = true,
            grantsCover = true,
            climbable = true,
            climbDc = DEFAULT_CLIMB_DC,
            interactable = true,
            interactionVerb = "Search Desk"
        )

        fun table(
            id: String = "obj_table",
            name: String = "Heavy Table",
            gridX: Int,
            gridY: Int,
            horizontal: Boolean = true
        ): FurnitureObject = FurnitureObject(
            id = id,
            catalogId = "table",
            name = name,
            asciiTag = "tbl",
            gridX = gridX,
            gridY = gridY,
            widthFeet = if (horizontal) 6.5f else 3.5f,
            depthFeet = if (horizontal) 3.5f else 6.5f,
            footprintW = if (horizontal) 2 else 1,
            footprintH = if (horizontal) 1 else 2,
            anchor = SubCellAnchor.CENTER,
            blocksMovement = true,
            grantsCover = true,
            climbable = true,
            climbDc = DEFAULT_CLIMB_DC,
            interactable = true,
            interactionVerb = "Examine Table"
        )
    }
}

enum class MapExitKind(val asciiGlyph: Char, val defaultVerb: String) {
    DOOR('+', "Open Door"),
    DOOR_OPEN('/', "Step Through"),
    STAIRS_UP('<', "Climb Stairs Up"),
    STAIRS_DOWN('>', "Go Down Stairs"),
    WINDOW(':', "Climb Out Window");

    companion object {
        fun fromString(raw: String?): MapExitKind =
            values().firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: DOOR
    }
}

data class MapExit(
    val id: String,
    val kind: MapExitKind,
    val x: Int,
    val y: Int,
    val label: String,
    val destLocationId: String = "",
    val destMapId: String = "",
    val destX: Int = -1,
    val destY: Int = -1,
    val sourceFloorIndex: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("kind", kind.name)
        put("x", x)
        put("y", y)
        put("label", label)
        put("destLocationId", destLocationId)
        put("destMapId", destMapId)
        put("destX", destX)
        put("destY", destY)
        put("sourceFloorIndex", sourceFloorIndex)
    }

    companion object {
        fun fromJson(o: JSONObject?): MapExit? {
            if (o == null) return null
            val id = o.optString("id").trim()
            if (id.isBlank()) return null
            return MapExit(
                id = id,
                kind = MapExitKind.fromString(o.optString("kind")),
                x = o.optInt("x", 0),
                y = o.optInt("y", 0),
                label = o.optString("label", "Exit"),
                destLocationId = o.optString("destLocationId"),
                destMapId = o.optString("destMapId"),
                destX = o.optInt("destX", -1),
                destY = o.optInt("destY", -1),
                sourceFloorIndex = o.optInt("sourceFloorIndex", 0)
            )
        }
    }
}

data class MapNpcToken(
    val npcId: String,
    val name: String,
    val asciiLabel: String,
    val x: Int,
    val y: Int,
    val attitude: Int = 0,
    val roleHint: String = "",
    val isSleeping: Boolean = false
) {
    val renderedAscii: String get() = if (isSleeping) "${asciiLabel}z" else asciiLabel

    fun toJson(): JSONObject = JSONObject().apply {
        put("npcId", npcId)
        put("name", name)
        put("asciiLabel", asciiLabel)
        put("x", x)
        put("y", y)
        put("attitude", attitude)
        put("roleHint", roleHint)
        put("isSleeping", isSleeping)
    }

    companion object {
        fun fromJson(o: JSONObject?): MapNpcToken? {
            if (o == null) return null
            val npcId = o.optString("npcId").trim()
            val name = o.optString("name").trim()
            if (npcId.isBlank() || name.isBlank()) return null
            return MapNpcToken(
                npcId = npcId,
                name = name,
                asciiLabel = o.optString("asciiLabel").trim().ifBlank { "N1" },
                x = o.optInt("x", 1),
                y = o.optInt("y", 1),
                attitude = o.optInt("attitude", 0),
                roleHint = o.optString("roleHint"),
                isSleeping = o.optBoolean("isSleeping", false)
            )
        }
    }
}

data class ActorMoveAnimation(
    val actorId: String,
    val steps: List<GridPos>
)

data class ActiveRoomMapState(
    val mapId: String,
    val campaignId: String,
    val locationId: String,
    val locationName: String,
    val floorIndex: Int = 0,
    val roomType: String = "indoor",
    val seed: Long = 0L,
    val grid: BattleGrid,
    val playerX: Int,
    val playerY: Int,
    val playerElevatedObjectId: String = "",
    val npcs: List<MapNpcToken> = emptyList(),
    val exits: List<MapExit> = emptyList(),
    val siteId: String = "",
    val spaceKind: String = "ROOM"
) {
    fun toEntity(): RoomMapEntity = RoomMapEntity(
        id = mapId,
        campaignId = campaignId,
        locationId = locationId,
        floorIndex = floorIndex,
        roomType = roomType,
        seed = seed,
        feetPerSquare = grid.feetPerSquare,
        gridJson = grid.toJson().toString(),
        objectsJson = JSONArray(grid.objects.map { it.toJson() }).toString(),
        exitsJson = JSONArray(exits.map { it.toJson() }).toString(),
        playerX = playerX,
        playerY = playerY,
        playerElevatedObjectId = playerElevatedObjectId,
        npcPositionsJson = JSONArray(npcs.map { it.toJson() }).toString(),
        siteId = siteId,
        spaceKind = spaceKind
    )

    companion object {
        fun fromEntity(entity: RoomMapEntity, fallbackLocationName: String = "Room"): ActiveRoomMapState? {
            val baseGrid = runCatching { BattleGrid.fromJson(JSONObject(entity.gridJson)) }.getOrNull() ?: return null
            val objs = runCatching {
                val arr = JSONArray(entity.objectsJson)
                (0 until arr.length()).mapNotNull { FurnitureObject.fromJson(arr.optJSONObject(it)) }
            }.getOrDefault(baseGrid.objects)
            val exits = runCatching {
                val arr = JSONArray(entity.exitsJson)
                (0 until arr.length()).mapNotNull { MapExit.fromJson(arr.optJSONObject(it)) }
            }.getOrDefault(emptyList())
            val npcs = runCatching {
                val arr = JSONArray(entity.npcPositionsJson)
                (0 until arr.length()).mapNotNull { MapNpcToken.fromJson(arr.optJSONObject(it)) }
            }.getOrDefault(emptyList())
            val fullGrid = baseGrid.copy(
                feetPerSquare = entity.feetPerSquare.coerceAtLeast(5),
                objects = objs
            )
            return ActiveRoomMapState(
                mapId = entity.id,
                campaignId = entity.campaignId,
                locationId = entity.locationId,
                locationName = fullGrid.locationName.ifBlank { fallbackLocationName },
                floorIndex = entity.floorIndex,
                roomType = entity.roomType,
                seed = entity.seed,
                grid = fullGrid,
                playerX = entity.playerX.coerceIn(0, fullGrid.width - 1),
                playerY = entity.playerY.coerceIn(0, fullGrid.height - 1),
                playerElevatedObjectId = entity.playerElevatedObjectId,
                npcs = npcs,
                exits = exits,
                siteId = entity.siteId,
                spaceKind = entity.spaceKind.ifBlank { "ROOM" }
            )
        }
    }
}

@Entity(
    tableName = "room_maps",
    indices = [Index(value = ["campaignId", "locationId", "floorIndex"])]
)
data class RoomMapEntity(
    @PrimaryKey val id: String,
    val campaignId: String,
    val locationId: String,
    val floorIndex: Int = 0,
    val roomType: String = "indoor",
    val seed: Long = 0L,
    val feetPerSquare: Int = 5,
    val gridJson: String,
    val objectsJson: String = "[]",
    val exitsJson: String = "[]",
    val playerX: Int = BattleMap.DEFAULT_PLAYER_X,
    val playerY: Int = BattleMap.DEFAULT_PLAYER_Y,
    val playerElevatedObjectId: String = "",
    val npcPositionsJson: String = "[]",
    val siteId: String = "",
    val spaceKind: String = "ROOM"
)

@Dao
interface RoomMapDao {
    @Query("SELECT * FROM room_maps WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): RoomMapEntity?

    @Query("SELECT * FROM room_maps WHERE campaignId = :campaignId AND locationId = :locationId AND floorIndex = :floorIndex LIMIT 1")
    suspend fun getForLocationFloor(campaignId: String, locationId: String, floorIndex: Int = 0): RoomMapEntity?

    @Query("SELECT * FROM room_maps WHERE campaignId = :campaignId")
    suspend fun getAllForCampaign(campaignId: String): List<RoomMapEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(roomMap: RoomMapEntity)

    @Query("DELETE FROM room_maps WHERE campaignId = :campaignId")
    suspend fun deleteForCampaign(campaignId: String)
}

val MIGRATION_30_31 = object : Migration(30, 31) {
    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `room_maps` (" +
                "`id` TEXT NOT NULL, " +
                "`campaignId` TEXT NOT NULL, " +
                "`locationId` TEXT NOT NULL, " +
                "`floorIndex` INTEGER NOT NULL DEFAULT 0, " +
                "`roomType` TEXT NOT NULL DEFAULT 'indoor', " +
                "`seed` INTEGER NOT NULL DEFAULT 0, " +
                "`feetPerSquare` INTEGER NOT NULL DEFAULT 5, " +
                "`gridJson` TEXT NOT NULL, " +
                "`objectsJson` TEXT NOT NULL DEFAULT '[]', " +
                "`exitsJson` TEXT NOT NULL DEFAULT '[]', " +
                "`playerX` INTEGER NOT NULL DEFAULT 4, " +
                "`playerY` INTEGER NOT NULL DEFAULT 7, " +
                "`playerElevatedObjectId` TEXT NOT NULL DEFAULT '', " +
                "`npcPositionsJson` TEXT NOT NULL DEFAULT '[]', " +
                "PRIMARY KEY(`id`))"
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_room_maps_campaignId_locationId_floorIndex` " +
                "ON `room_maps` (`campaignId`, `locationId`, `floorIndex`)"
        )
    }
}
