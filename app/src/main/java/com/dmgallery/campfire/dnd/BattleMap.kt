package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject
import java.util.PriorityQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.random.Random

enum class TileType(val glyph: Char, val label: String, val moveCost: Int, val passable: Boolean, val grantsCover: Boolean) {
    FLOOR('.', "Open Ground", 1, true, false),
    WALL('#', "Obstacle / Wall", 999, false, true),
    COVER('=', "Low Cover (+2 AC)", 1, true, true),
    DIFFICULT('~', "Difficult Terrain (2x move)", 2, true, false),
    TREE('T', "Tree / Woods", 999, false, true),
    FENCE('%', "Fence / Hedge", 999, false, true),
    WATER('w', "Deep Water", 999, false, false),
    CLIFF('^', "Cliff / Drop", 999, false, true);

    companion object {
        fun fromGlyph(c: Char): TileType = values().firstOrNull { it.glyph == c } ?: FLOOR
    }
}

data class GridPos(val x: Int, val y: Int) {
    fun distanceTo(other: GridPos): Int = BattleMap.chebyshevDistance(x, y, other.x, other.y)
    fun distanceTo(ox: Int, oy: Int): Int = BattleMap.chebyshevDistance(x, y, ox, oy)
}

data class BattleGrid(
    val width: Int = BattleMap.DEFAULT_WIDTH,
    val height: Int = BattleMap.DEFAULT_HEIGHT,
    val locationName: String = "Battlefield",
    val rows: List<String> = List(height) { ".".repeat(width) },
    val feetPerSquare: Int = 5,
    val objects: List<FurnitureObject> = emptyList()
) {
    fun inBounds(x: Int, y: Int): Boolean = x in 0 until width && y in 0 until height

    fun tileAt(x: Int, y: Int): TileType {
        if (!inBounds(x, y)) return TileType.WALL
        val row = rows.getOrNull(y) ?: return TileType.FLOOR
        val c = row.getOrNull(x) ?: return TileType.FLOOR
        return TileType.fromGlyph(c)
    }

    fun objectsAt(x: Int, y: Int): List<FurnitureObject> =
        if (objects.isEmpty() || !inBounds(x, y)) emptyList()
        else objects.filter { it.occupiesSquare(x, y) }

    fun blockingObjectAt(x: Int, y: Int): FurnitureObject? =
        if (objects.isEmpty() || !inBounds(x, y)) null
        else objects.firstOrNull { it.blocksMovement && it.occupiesSquare(x, y) }

    fun climbableObjectAt(x: Int, y: Int): FurnitureObject? =
        if (objects.isEmpty() || !inBounds(x, y)) null
        else objects.firstOrNull { it.climbable && it.occupiesSquare(x, y) }

    fun interactableObjectsAt(x: Int, y: Int): List<FurnitureObject> =
        if (objects.isEmpty() || !inBounds(x, y)) emptyList()
        else objects.filter { it.interactable && it.occupiesSquare(x, y) }

    fun objectById(id: String?): FurnitureObject? =
        if (id.isNullOrBlank()) null else objects.firstOrNull { it.id == id }

    /**
     * Floor passability: small furniture (e.g. 2x2 ft chest, blocksMovement = false) leaves the square
     * passable so a character can stand on it; larger furniture (bed, desk, blocksMovement = true)
     * blocks ground movement unless climbed.
     */
    fun isPassable(x: Int, y: Int): Boolean =
        inBounds(x, y) && tileAt(x, y).passable && blockingObjectAt(x, y) == null

    /**
     * Passability when a character may already stand elevated on [elevatedObjectId].
     */
    fun isPassableForMover(x: Int, y: Int, elevatedObjectId: String = ""): Boolean {
        if (!inBounds(x, y) || !tileAt(x, y).passable) return false
        val blocker = blockingObjectAt(x, y) ?: return true
        return elevatedObjectId.isNotBlank() && blocker.id == elevatedObjectId
    }

    fun grantsFloorCoverAt(x: Int, y: Int): Boolean =
        inBounds(x, y) && (tileAt(x, y) == TileType.COVER || objectsAt(x, y).any { it.grantsCover })

    fun withUpdatedObject(updated: FurnitureObject): BattleGrid =
        copy(objects = objects.map { if (it.id == updated.id) updated else it })

    fun toJson(): JSONObject = JSONObject().apply {
        put("width", width)
        put("height", height)
        put("locationName", locationName)
        put("rows", JSONArray(rows))
        put("feetPerSquare", feetPerSquare)
        if (objects.isNotEmpty()) {
            put("objects", JSONArray(objects.map { it.toJson() }))
        }
    }

    companion object {
        fun fromJson(o: JSONObject?): BattleGrid? {
            if (o == null) return null
            val w = o.optInt("width", BattleMap.DEFAULT_WIDTH).coerceIn(3, BattleMap.MAX_GRID_DIM)
            val h = o.optInt("height", BattleMap.DEFAULT_HEIGHT).coerceIn(3, BattleMap.MAX_GRID_DIM)
            val loc = o.optString("locationName", "Battlefield")
            val arr = o.optJSONArray("rows")
            val r = if (arr != null && arr.length() == h) {
                (0 until h).map { arr.optString(it, ".".repeat(w)).padEnd(w, '.').take(w) }
            } else {
                List(h) { ".".repeat(w) }
            }
            val fps = o.optInt("feetPerSquare", 5).coerceAtLeast(5)
            val objArr = o.optJSONArray("objects")
            val parsedObjects = if (objArr != null) {
                (0 until objArr.length()).mapNotNull { FurnitureObject.fromJson(objArr.optJSONObject(it)) }
            } else {
                emptyList()
            }
            return BattleGrid(w, h, loc, r, fps, parsedObjects)
        }
    }
}

data class PathResult(
    val path: List<GridPos>, // excludes start, includes destination
    val totalCost: Int,      // in movement spaces (1 space = 5ft in rooms, 10ft on town maps)
    val reachable: Boolean
)

/**
 * Result of a single-source BFS / Dijkstra pass from (startX, startY) across the entire BattleGrid.
 * Replaces per-cell pathfinding so UI reachability overlays and multi-tile movement run in O(1) lookup
 * after a single O(V log V) pass, even on maps much larger than 15x15.
 */
class DistanceField internal constructor(
    val width: Int,
    val height: Int,
    val startX: Int,
    val startY: Int,
    private val dist: IntArray,
    private val prevX: IntArray,
    private val prevY: IntArray
) {
    fun costTo(x: Int, y: Int): Int {
        if (x !in 0 until width || y !in 0 until height) return BattleMap.UNREACHABLE_COST
        return dist[y * width + x]
    }

    fun isReachable(x: Int, y: Int, maxBudget: Int = BattleMap.UNREACHABLE_COST - 1): Boolean {
        val c = costTo(x, y)
        return c <= maxBudget && c < BattleMap.UNREACHABLE_COST
    }

    fun reconstructPathTo(destX: Int, destY: Int): PathResult {
        if (destX == startX && destY == startY) return PathResult(emptyList(), 0, true)
        val total = costTo(destX, destY)
        if (total >= BattleMap.UNREACHABLE_COST) return PathResult(emptyList(), BattleMap.UNREACHABLE_COST, false)

        val steps = ArrayList<GridPos>()
        var cx = destX
        var cy = destY
        var guard = width * height + 2
        while (!(cx == startX && cy == startY) && guard-- > 0) {
            steps.add(GridPos(cx, cy))
            val idx = cy * width + cx
            val px = prevX[idx]
            val py = prevY[idx]
            if (px < 0 || py < 0) return PathResult(emptyList(), BattleMap.UNREACHABLE_COST, false)
            cx = px
            cy = py
        }
        steps.reverse()
        return PathResult(steps, total, true)
    }
}

data class ClimbAttemptResult(
    val attempted: Boolean,
    val climbed: Boolean,
    val d20Roll: Int,
    val modifier: Int,
    val total: Int,
    val dc: Int,
    val movementSpent: Int,
    val newX: Int,
    val newY: Int,
    val elevatedObjectId: String,
    val message: String
)

data class EnemyTurnDecision(
    val enemyId: String,
    val moveToX: Int,
    val moveToY: Int,
    val action: String,       // "MELEE", "RANGED", "DASH", "DODGE", "NONE"
    val bonusAction: String   // "DISENGAGE", "HIDE", "AGGRESSIVE_MOVE", "NONE"
)

object BattleMap {
    const val DEFAULT_WIDTH = 9
    const val DEFAULT_HEIGHT = 9
    const val MAX_GRID_DIM = 64
    const val DEFAULT_PLAYER_X = 4
    const val DEFAULT_PLAYER_Y = 7
    const val UNREACHABLE_COST = 999_999

    /** Instrumentation counter so unit tests can assert single-pass BFS instead of per-cell searches. */
    internal val searchPassCounter = AtomicInteger(0)

    /** D&D 5e standard grid distance: 1 space in any direction including diagonals. */
    fun chebyshevDistance(x1: Int, y1: Int, x2: Int, y2: Int): Int =
        maxOf(abs(x1 - x2), abs(y1 - y2))

    fun distanceFeet(x1: Int, y1: Int, x2: Int, y2: Int, feetPerSquare: Int = 5): Int =
        chebyshevDistance(x1, y1, x2, y2) * feetPerSquare

    /**
     * Approved Phase 0 rule: standing on elevated furniture (bed/desk) grants +1 to attack rolls
     * against targets standing on the floor below (0 if target is also elevated or attacker is on floor).
     */
    fun elevationAttackBonus(attackerElevated: Boolean, targetElevated: Boolean): Int =
        if (attackerElevated && !targetElevated) 1 else 0

    /**
     * Hard D&D 5e wall-corner rule: a diagonal step (dx != 0 && dy != 0) from (x, y) to (x + dx, y + dy)
     * cannot cut past a solid wall (#) or unclimbed blocking obstacle on either orthogonal corner neighbor.
     */
    fun canStepDiagonal(
        grid: BattleGrid,
        fromX: Int,
        fromY: Int,
        dx: Int,
        dy: Int,
        elevatedObjectId: String = ""
    ): Boolean {
        if (dx == 0 || dy == 0) return true
        val sideA = grid.isPassableForMover(fromX + dx, fromY, elevatedObjectId)
        val sideB = grid.isPassableForMover(fromX, fromY + dy, elevatedObjectId)
        return sideA && sideB
    }

    /**
     * Attempts to climb onto an adjacent (or same-object) climbable FurnitureObject (DC 5 default).
     * Costs +1 extra movement space when climbing up from the floor. Failure leaves the mover on their
     * starting square with 0 fall damage.
     */
    fun attemptClimbFurniture(
        grid: BattleGrid,
        startX: Int,
        startY: Int,
        destX: Int,
        destY: Int,
        currentElevatedObjectId: String,
        movementLeft: Int,
        sheet: CharacterSheet,
        blocked: Set<GridPos> = emptySet(),
        random: Random = Random.Default
    ): ClimbAttemptResult {
        val targetFurniture = grid.climbableObjectAt(destX, destY)
            ?: return ClimbAttemptResult(
                attempted = false,
                climbed = false,
                d20Roll = 0,
                modifier = 0,
                total = 0,
                dc = FurnitureObject.DEFAULT_CLIMB_DC,
                movementSpent = 0,
                newX = startX,
                newY = startY,
                elevatedObjectId = currentElevatedObjectId,
                message = "Nothing climbable on ($destX, $destY)."
            )

        if (GridPos(destX, destY) in blocked) {
            return ClimbAttemptResult(
                attempted = false,
                climbed = false,
                d20Roll = 0,
                modifier = 0,
                total = 0,
                dc = targetFurniture.climbDc,
                movementSpent = 0,
                newX = startX,
                newY = startY,
                elevatedObjectId = currentElevatedObjectId,
                message = "That spot on the ${targetFurniture.name.lowercase()} is occupied."
            )
        }

        if (chebyshevDistance(startX, startY, destX, destY) > 1) {
            return ClimbAttemptResult(
                attempted = false,
                climbed = false,
                d20Roll = 0,
                modifier = 0,
                total = 0,
                dc = targetFurniture.climbDc,
                movementSpent = 0,
                newX = startX,
                newY = startY,
                elevatedObjectId = currentElevatedObjectId,
                message = "Move next to the ${targetFurniture.name.lowercase()} first before climbing onto it."
            )
        }

        val dx = destX - startX
        val dy = destY - startY
        if (dx != 0 && dy != 0) {
            // Diagonal climb cannot cut between two solid walls
            val wallA = !grid.inBounds(startX + dx, startY) || !grid.tileAt(startX + dx, startY).passable
            val wallB = !grid.inBounds(startX, startY + dy) || !grid.tileAt(startX, startY + dy).passable
            if (wallA || wallB) {
                return ClimbAttemptResult(
                    attempted = false,
                    climbed = false,
                    d20Roll = 0,
                    modifier = 0,
                    total = 0,
                    dc = targetFurniture.climbDc,
                    movementSpent = 0,
                    newX = startX,
                    newY = startY,
                    elevatedObjectId = currentElevatedObjectId,
                    message = "Wall corner blocks climbing onto the ${targetFurniture.name.lowercase()} from here."
                )
            }
        }

        // Moving across squares of the SAME furniture object already climbed costs 1 space and no re-roll.
        val alreadyOnSameObject = currentElevatedObjectId == targetFurniture.id
        val baseCost = grid.tileAt(destX, destY).moveCost.coerceAtLeast(1)
        val requiredMove = if (alreadyOnSameObject) baseCost else baseCost + 1 // +1 extra movement space to climb
        if (movementLeft < requiredMove) {
            return ClimbAttemptResult(
                attempted = false,
                climbed = false,
                d20Roll = 0,
                modifier = 0,
                total = 0,
                dc = targetFurniture.climbDc,
                movementSpent = 0,
                newX = startX,
                newY = startY,
                elevatedObjectId = currentElevatedObjectId,
                message = "Climbing onto the ${targetFurniture.name.lowercase()} requires ${requiredMove * grid.feetPerSquare} ft ($requiredMove move), only $movementLeft left."
            )
        }

        if (alreadyOnSameObject) {
            return ClimbAttemptResult(
                attempted = true,
                climbed = true,
                d20Roll = 20,
                modifier = 0,
                total = 20,
                dc = targetFurniture.climbDc,
                movementSpent = requiredMove,
                newX = destX,
                newY = destY,
                elevatedObjectId = targetFurniture.id,
                message = "You shift across the ${targetFurniture.name.lowercase()} to ($destX, $destY)."
            )
        }

        val athleticsMod = RollEngine.modifierFor(sheet, "Athletics").modifier
        val acrobaticsMod = RollEngine.modifierFor(sheet, "Acrobatics").modifier
        val climbMod = maxOf(athleticsMod, acrobaticsMod)
        val d20 = random.nextInt(1, 21)
        val total = d20 + climbMod
        val dc = targetFurniture.climbDc
        return if (total >= dc) {
            ClimbAttemptResult(
                attempted = true,
                climbed = true,
                d20Roll = d20,
                modifier = climbMod,
                total = total,
                dc = dc,
                movementSpent = requiredMove,
                newX = destX,
                newY = destY,
                elevatedObjectId = targetFurniture.id,
                message = "Climbed onto ${targetFurniture.name} (roll $d20${signed(climbMod)} = $total vs DC $dc, $requiredMove move spent)."
            )
        } else {
            // Fail: spend extra movement effort (1 space), stay where you are, zero fall damage.
            val failCost = 1.coerceAtMost(movementLeft)
            ClimbAttemptResult(
                attempted = true,
                climbed = false,
                d20Roll = d20,
                modifier = climbMod,
                total = total,
                dc = dc,
                movementSpent = failCost,
                newX = startX,
                newY = startY,
                elevatedObjectId = currentElevatedObjectId,
                message = "Failed to climb onto ${targetFurniture.name} (roll $d20${signed(climbMod)} = $total vs DC $dc) — you stay at ($startX, $startY)."
            )
        }
    }

    fun inferLayoutType(locationName: String, sceneDescription: String = ""): String {
        val text = "$locationName $sceneDescription".lowercase()
        val isIndoor = listOf(
            "tavern", "inn", "bar", "saloon", "bakery", "shop", "store", "hall", "room",
            "kitchen", "study", "library", "manor", "house", "cabin", "office", "church",
            "temple", "chapel", "warehouse", "mill", "barn", "laboratory", "cellar",
            "lobby", "corridor", "stairwell", "floor", "deck", "bridge", "bay", "hangar", "bedroom"
        ).any { text.contains(it) }
        val isDungeon = listOf(
            "dungeon", "cave", "cavern", "crypt", "tomb", "sewer", "ruin", "mine",
            "tunnel", "vault", "catacomb", "lair", "prison", "jail", "chasm"
        ).any { text.contains(it) }
        val isStreet = listOf(
            "street", "alley", "square", "market", "plaza", "dock", "pier", "wharf",
            "courtyard", "gate", "town", "village", "road", "station", "roof", "helipad", "platform"
        ).any { text.contains(it) }
        return when {
            isIndoor -> "indoor"
            isDungeon -> "dungeon"
            isStreet -> "street"
            else -> "outdoor"
        }
    }

    /**
     * Generates a deterministic two-layer battlemap tailored to the current scene's location.
     * Indoor rooms receive real-size furniture on Layer 2 (bed, corner desk, non-blocking chest, or tables)
     * rather than scattered single-glyph cover squares, while preserving passable spawns and clear paths.
     */
    fun generateForScene(
        locationName: String,
        sceneDescription: String = "",
        width: Int = DEFAULT_WIDTH,
        height: Int = DEFAULT_HEIGHT,
        layoutType: String = ""
    ): BattleGrid {
        val cleanLoc = locationName.trim().ifBlank { "Battlefield" }
        val seed = cleanLoc.lowercase().hashCode().toLong()
        val rng = Random(seed)

        val grid = Array(height) { CharArray(width) { TileType.FLOOR.glyph } }
        val objects = mutableListOf<FurnitureObject>()

        val resolvedType = layoutType.trim().lowercase().takeIf {
            it in setOf("indoor", "dungeon", "street", "outdoor")
        } ?: inferLayoutType(cleanLoc, sceneDescription)

        val lowerContext = "$cleanLoc $sceneDescription".lowercase()
        val isBedroomOrStudy = listOf("bedroom", "room", "cabin", "study", "office", "quarters", "chamber", "house", "inn").any { lowerContext.contains(it) }
        val isTavernOrHall = listOf("tavern", "bar", "saloon", "hall", "shop", "store").any { lowerContext.contains(it) }

        when (resolvedType) {
            "indoor" -> {
                // Perimeter walls with a clear doorway opening at bottom center and top/side opening
                val doorX = (width / 2).coerceIn(1, width - 2)
                for (x in 0 until width) {
                    if (x != doorX) {
                        grid[0][x] = TileType.WALL.glyph
                        grid[height - 1][x] = TileType.WALL.glyph
                    }
                }
                for (y in 0 until height) {
                    if (y != height / 2) {
                        grid[y][0] = TileType.WALL.glyph
                        grid[y][width - 1] = TileType.WALL.glyph
                    }
                }

                if (isBedroomOrStudy && width >= 7 && height >= 7) {
                    // Place a 7x4 ft bed along the upper-left wall, a 2x2 ft non-blocking chest beside it,
                    // and a 4x2.5 ft desk tucked into the upper-right corner.
                    objects.add(
                        FurnitureObject.bed(
                            id = "bed_${abs(seed.toInt() % 10000)}",
                            name = "Wooden Bed",
                            gridX = 1,
                            gridY = 1,
                            horizontal = true,
                            anchor = SubCellAnchor.NORTH_EDGE
                        )
                    )
                    objects.add(
                        FurnitureObject.chest(
                            id = "chest_${abs(seed.toInt() % 10000)}",
                            name = "Ironbound Chest",
                            gridX = 3.coerceAtMost(width - 2),
                            gridY = 1,
                            anchor = SubCellAnchor.TOP_LEFT
                        )
                    )
                    objects.add(
                        FurnitureObject.desk(
                            id = "desk_${abs(seed.toInt() % 10000)}",
                            name = "Corner Desk",
                            gridX = width - 2,
                            gridY = 1,
                            anchor = SubCellAnchor.TOP_RIGHT
                        )
                    )
                } else if (isTavernOrHall && width >= 8 && height >= 8) {
                    objects.add(
                        FurnitureObject.table(
                            id = "tbl_1_${abs(seed.toInt() % 10000)}",
                            name = "Trestle Table",
                            gridX = 2,
                            gridY = 3,
                            horizontal = true
                        )
                    )
                    objects.add(
                        FurnitureObject.desk(
                            id = "bar_1_${abs(seed.toInt() % 10000)}",
                            name = "Corner Counter",
                            gridX = width - 2,
                            gridY = 1,
                            anchor = SubCellAnchor.TOP_RIGHT
                        )
                    )
                    objects.add(
                        FurnitureObject.chest(
                            id = "chest_1_${abs(seed.toInt() % 10000)}",
                            name = "Supply Chest",
                            gridX = 1,
                            gridY = height - 2,
                            anchor = SubCellAnchor.BOTTOM_LEFT
                        )
                    )
                } else {
                    val tableCount = rng.nextInt(2, 4)
                    repeat(tableCount) { idx ->
                        val tx = rng.nextInt(2, (width - 2).coerceAtLeast(3))
                        val ty = rng.nextInt(2, (height - 2).coerceAtLeast(3))
                        grid[ty][tx] = TileType.COVER.glyph
                        if (idx == 0) {
                            objects.add(
                                FurnitureObject.chest(
                                    id = "chest_${abs(seed.toInt() % 10000)}",
                                    name = "Wooden Chest",
                                    gridX = 1,
                                    gridY = 1,
                                    anchor = SubCellAnchor.TOP_LEFT
                                )
                            )
                        }
                    }
                }
                // Ensure at least one low-cover glyph or cover furniture exists for legacy tavern checks
                if (objects.any { it.grantsCover } && grid.all { row -> row.none { it == TileType.COVER.glyph } }) {
                    val cy = (height / 2).coerceIn(1, height - 2)
                    val cx = (width - 2).coerceAtLeast(1)
                    if (objects.none { it.occupiesSquare(cx, cy) }) {
                        grid[cy][cx] = TileType.COVER.glyph
                    }
                }
            }
            "dungeon" -> {
                for (y in 0 until height) {
                    if (rng.nextBoolean()) grid[y][0] = TileType.WALL.glyph
                    if (rng.nextBoolean()) grid[y][width - 1] = TileType.WALL.glyph
                }
                repeat(rng.nextInt(3, 6)) {
                    val wx = rng.nextInt(1, width - 1)
                    val wy = rng.nextInt(2, height - 2)
                    grid[wy][wx] = TileType.WALL.glyph
                }
                repeat(rng.nextInt(3, 6)) {
                    val rx = rng.nextInt(1, width - 1)
                    val ry = rng.nextInt(1, height - 1)
                    if (grid[ry][rx] == TileType.FLOOR.glyph) {
                        grid[ry][rx] = TileType.DIFFICULT.glyph
                    }
                }
            }
            "street" -> {
                grid[0][0] = TileType.WALL.glyph
                grid[0][width - 1] = TileType.WALL.glyph
                grid[height - 1][0] = TileType.WALL.glyph
                grid[height - 1][width - 1] = TileType.WALL.glyph
                repeat(rng.nextInt(3, 6)) {
                    val cx = rng.nextInt(1, width - 1)
                    val cy = rng.nextInt(2, height - 2)
                    grid[cy][cx] = TileType.COVER.glyph
                }
                repeat(rng.nextInt(1, 3)) {
                    val wx = rng.nextInt(2, width - 2)
                    val wy = rng.nextInt(2, height - 2)
                    grid[wy][wx] = TileType.WALL.glyph
                }
            }
            else -> {
                repeat(rng.nextInt(3, 6)) {
                    val tx = rng.nextInt(1, width - 1)
                    val ty = rng.nextInt(1, height - 2)
                    grid[ty][tx] = TileType.WALL.glyph
                }
                repeat(rng.nextInt(3, 6)) {
                    val dx = rng.nextInt(1, width - 1)
                    val dy = rng.nextInt(1, height - 1)
                    grid[dy][dx] = TileType.DIFFICULT.glyph
                }
                repeat(rng.nextInt(2, 4)) {
                    val cx = rng.nextInt(1, width - 1)
                    val cy = rng.nextInt(2, height - 2)
                    grid[cy][cx] = TileType.COVER.glyph
                }
            }
        }

        // Always keep player spawn zone (bottom center) and central lane clear of walls & blocking furniture
        val px = DEFAULT_PLAYER_X.coerceIn(1, (width - 2).coerceAtLeast(1))
        val py = DEFAULT_PLAYER_Y.coerceIn(1, (height - 2).coerceAtLeast(1))
        for (dy in -1..1) {
            for (dx in -1..1) {
                val nx = px + dx
                val ny = py + dy
                if (nx in 1 until width - 1 && ny in 1 until height - 1) {
                    if (grid[ny][nx] == TileType.WALL.glyph) grid[ny][nx] = TileType.FLOOR.glyph
                }
            }
        }
        grid[py][px] = TileType.FLOOR.glyph
        for (y in 1 until height - 1) {
            if (grid[y][px] == TileType.WALL.glyph) grid[y][px] = TileType.FLOOR.glyph
        }
        objects.removeAll { obj -> obj.blocksMovement && obj.occupiesSquare(px, py) }

        val rows = grid.map { String(it) }
        return BattleGrid(width, height, cleanLoc, rows, feetPerSquare = 5, objects = objects)
    }

    /** Picks a valid unoccupied passable spawn position for a new enemy, ally, or room NPC. */
    fun pickSpawnPosition(
        grid: BattleGrid,
        index: Int,
        occupied: Set<GridPos>,
        preferAdjacentTo: GridPos? = null
    ): GridPos {
        if (preferAdjacentTo != null) {
            val adjCandidates = listOf(
                GridPos(preferAdjacentTo.x, preferAdjacentTo.y - 1),
                GridPos(preferAdjacentTo.x - 1, preferAdjacentTo.y - 1),
                GridPos(preferAdjacentTo.x + 1, preferAdjacentTo.y - 1),
                GridPos(preferAdjacentTo.x - 1, preferAdjacentTo.y),
                GridPos(preferAdjacentTo.x + 1, preferAdjacentTo.y),
                GridPos(preferAdjacentTo.x, preferAdjacentTo.y + 1)
            )
            adjCandidates.firstOrNull { grid.isPassable(it.x, it.y) && it !in occupied }?.let { return it }
        }

        val midX = (grid.width / 2).coerceIn(1, (grid.width - 2).coerceAtLeast(1))
        val topY = 2.coerceIn(1, (grid.height - 2).coerceAtLeast(1))
        val preferredSpawns = listOf(
            GridPos(midX, topY),
            GridPos((midX - 2).coerceAtLeast(1), topY),
            GridPos((midX + 2).coerceAtMost(grid.width - 2), topY),
            GridPos((midX - 1).coerceAtLeast(1), (topY - 1).coerceAtLeast(1)),
            GridPos((midX + 1).coerceAtMost(grid.width - 2), (topY - 1).coerceAtLeast(1)),
            GridPos(1, (topY + 1).coerceAtMost(grid.height - 2)),
            GridPos((grid.width - 2).coerceAtLeast(1), (topY + 1).coerceAtMost(grid.height - 2)),
            GridPos(midX, (topY + 1).coerceAtMost(grid.height - 2)),
            GridPos((midX - 2).coerceAtLeast(1), (topY + 1).coerceAtMost(grid.height - 2)),
            GridPos((midX + 2).coerceAtMost(grid.width - 2), (topY + 1).coerceAtMost(grid.height - 2)),
            GridPos((midX - 1).coerceAtLeast(1), topY),
            GridPos((midX + 1).coerceAtMost(grid.width - 2), topY)
        )
        if (index in preferredSpawns.indices) {
            val candidate = preferredSpawns[index]
            if (grid.isPassable(candidate.x, candidate.y) && candidate !in occupied) return candidate
        }
        for (cand in preferredSpawns) {
            if (grid.isPassable(cand.x, cand.y) && cand !in occupied) return cand
        }
        for (y in 1 until grid.height - 1) {
            for (x in 1 until grid.width - 1) {
                val p = GridPos(x, y)
                if (grid.isPassable(x, y) && p !in occupied) return p
            }
        }
        for (y in 0 until grid.height) {
            for (x in 0 until grid.width) {
                val p = GridPos(x, y)
                if (grid.isPassable(x, y) && p !in occupied) return p
            }
        }
        return GridPos(midX, topY)
    }

    /**
     * Single-pass priority BFS / Dijkstra from (startX, startY) across the entire grid (supports 50x50+ maps).
     * Enforces:
     * - Difficult terrain (~) costs 2 spaces, normal ground costs 1 space.
     * - Blocking furniture (bed, desk) blocks unless mover is already standing on [elevatedObjectId].
     * - Small furniture (chest, blocksMovement = false) does NOT block movement.
     * - Diagonal moves CANNOT cut through a wall (#) or unclimbed blocking corner.
     */
    fun computeDistanceField(
        grid: BattleGrid,
        startX: Int,
        startY: Int,
        blocked: Set<GridPos> = emptySet(),
        elevatedObjectId: String = "",
        stopAtDest: GridPos? = null
    ): DistanceField {
        searchPassCounter.incrementAndGet()
        val w = grid.width
        val h = grid.height
        val size = w * h
        val dist = IntArray(size) { UNREACHABLE_COST }
        val prevX = IntArray(size) { -1 }
        val prevY = IntArray(size) { -1 }

        if (!grid.inBounds(startX, startY)) {
            return DistanceField(w, h, startX, startY, dist, prevX, prevY)
        }

        // Packed (cost, index) min-heap avoids O(W*H) linear scans per step on large maps.
        val pq = PriorityQueue<Long>()
        val startIdx = startY * w + startX
        dist[startIdx] = 0
        pq.add(startIdx.toLong()) // cost 0 in upper 32 bits

        while (pq.isNotEmpty()) {
            val packed = pq.poll() ?: break
            val curD = (packed ushr 32).toInt()
            val curIdx = (packed and 0xFFFFFFFFL).toInt()
            if (curD > dist[curIdx]) continue

            val cx = curIdx % w
            val cy = curIdx / w
            if (stopAtDest != null && cx == stopAtDest.x && cy == stopAtDest.y) break

            // If standing elevated on furniture at start, stepping onto open ground drops elevation to ""
            val curElevated = if (elevatedObjectId.isNotBlank() &&
                grid.blockingObjectAt(cx, cy)?.id == elevatedObjectId
            ) elevatedObjectId else ""

            for (dy in -1..1) {
                for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = cx + dx
                    val ny = cy + dy
                    if (!grid.isPassableForMover(nx, ny, curElevated)) continue
                    if (GridPos(nx, ny) in blocked) continue
                    if (dx != 0 && dy != 0 && !canStepDiagonal(grid, cx, cy, dx, dy, curElevated)) continue

                    val stepCost = grid.tileAt(nx, ny).moveCost.coerceAtLeast(1)
                    val nd = curD + stepCost
                    val nIdx = ny * w + nx
                    if (nd < dist[nIdx]) {
                        dist[nIdx] = nd
                        prevX[nIdx] = cx
                        prevY[nIdx] = cy
                        val nextPacked = (nd.toLong() shl 32) or (nIdx.toLong() and 0xFFFFFFFFL)
                        pq.add(nextPacked)
                    }
                }
            }
        }

        return DistanceField(w, h, startX, startY, dist, prevX, prevY)
    }

    /**
     * Shortest path on the 8-directional grid (no diagonal wall-corner cutting).
     * Uses a single [computeDistanceField] pass with early stop at (destX, destY).
     */
    fun findPath(
        grid: BattleGrid,
        startX: Int,
        startY: Int,
        destX: Int,
        destY: Int,
        blocked: Set<GridPos>,
        elevatedObjectId: String = ""
    ): PathResult {
        if (startX == destX && startY == destY) return PathResult(emptyList(), 0, true)
        if (!grid.isPassableForMover(destX, destY, elevatedObjectId) || GridPos(destX, destY) in blocked) {
            return PathResult(emptyList(), 999, false)
        }
        val field = computeDistanceField(
            grid = grid,
            startX = startX,
            startY = startY,
            blocked = blocked,
            elevatedObjectId = elevatedObjectId,
            stopAtDest = GridPos(destX, destY)
        )
        val res = field.reconstructPathTo(destX, destY)
        return if (res.reachable) res else PathResult(emptyList(), 999, false)
    }

    /**
     * Computes the ordered square-by-square step list for moving from (startX, startY) toward (targetX, targetY)
     * within [maxSpaces] movement budget using ONE [computeDistanceField] pass (never teleports, never cuts wall corners).
     */
    fun moveTowardsSteps(
        grid: BattleGrid,
        startX: Int,
        startY: Int,
        targetX: Int,
        targetY: Int,
        maxSpaces: Int,
        blocked: Set<GridPos>,
        stopAdjacent: Boolean = true,
        elevatedObjectId: String = ""
    ): List<GridPos> {
        if (maxSpaces <= 0) return emptyList()
        if (stopAdjacent && chebyshevDistance(startX, startY, targetX, targetY) <= 1) {
            // Ensure an adjacent diagonal doesn't pretend melee reach across a solid wall corner
            val dx = targetX - startX
            val dy = targetY - startY
            if (dx == 0 || dy == 0 || canStepDiagonal(grid, startX, startY, dx, dy, elevatedObjectId)) {
                return emptyList()
            }
        }

        val effectiveBlocked = blocked - GridPos(startX, startY)
        val field = computeDistanceField(
            grid = grid,
            startX = startX,
            startY = startY,
            blocked = effectiveBlocked,
            elevatedObjectId = elevatedObjectId
        )

        val goals = if (stopAdjacent) {
            val adj = mutableListOf<GridPos>()
            for (dy in -1..1) {
                for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val gx = targetX + dx
                    val gy = targetY + dy
                    val p = GridPos(gx, gy)
                    if (grid.isPassableForMover(gx, gy, elevatedObjectId) && p !in effectiveBlocked) {
                        // Prefer goals that have clear corner access to target
                        if (dx == 0 || dy == 0 || canStepDiagonal(grid, gx, gy, -dx, -dy, elevatedObjectId)) {
                            adj.add(p)
                        }
                    }
                }
            }
            adj
        } else {
            val p = GridPos(targetX, targetY)
            if (grid.isPassableForMover(targetX, targetY, elevatedObjectId) && p !in effectiveBlocked) listOf(p) else emptyList()
        }

        var bestGoalPath: PathResult? = null
        for (g in goals) {
            val res = field.reconstructPathTo(g.x, g.y)
            if (res.reachable && (bestGoalPath == null || res.totalCost < bestGoalPath.totalCost)) {
                bestGoalPath = res
            }
        }

        val fullSteps: List<GridPos> = if (bestGoalPath != null && bestGoalPath.path.isNotEmpty()) {
            bestGoalPath.path
        } else {
            // Fallback: pick the reachable square within maxSpaces that gets closest to (targetX, targetY)
            var bestFallbackPos: GridPos? = null
            var bestDistToTarget = chebyshevDistance(startX, startY, targetX, targetY)
            var bestMoveCost = Int.MAX_VALUE
            for (y in 0 until grid.height) {
                for (x in 0 until grid.width) {
                    if (x == startX && y == startY) continue
                    val c = field.costTo(x, y)
                    if (c > maxSpaces || c >= UNREACHABLE_COST) continue
                    val d = chebyshevDistance(x, y, targetX, targetY)
                    if (stopAdjacent && d == 0) continue
                    if (d < bestDistToTarget || (d == bestDistToTarget && c < bestMoveCost)) {
                        bestDistToTarget = d
                        bestMoveCost = c
                        bestFallbackPos = GridPos(x, y)
                    }
                }
            }
            if (bestFallbackPos != null) field.reconstructPathTo(bestFallbackPos.x, bestFallbackPos.y).path else emptyList()
        }

        if (fullSteps.isEmpty()) return emptyList()

        val budgetedSteps = ArrayList<GridPos>()
        var spent = 0
        for (step in fullSteps) {
            val cost = grid.tileAt(step.x, step.y).moveCost.coerceAtLeast(1)
            if (spent + cost > maxSpaces) break
            spent += cost
            budgetedSteps.add(step)
        }
        return budgetedSteps
    }

    /**
     * Compatibility wrapper returning the final square reached by [moveTowardsSteps].
     */
    fun moveTowards(
        grid: BattleGrid,
        startX: Int,
        startY: Int,
        targetX: Int,
        targetY: Int,
        maxSpaces: Int,
        blocked: Set<GridPos>,
        stopAdjacent: Boolean = true
    ): GridPos {
        val steps = moveTowardsSteps(grid, startX, startY, targetX, targetY, maxSpaces, blocked, stopAdjacent)
        return steps.lastOrNull() ?: GridPos(startX, startY)
    }

    /**
     * True if the target gets +2 AC half-cover against a ranged attack.
     * Approved Phase 0 rule: an attacker elevated on furniture (bed/desk) ignores floor-level furniture
     * and floor low-cover (=) against a floor target (solid walls # still grant cover).
     */
    fun hasHalfCoverAgainstRanged(
        grid: BattleGrid,
        attackerX: Int,
        attackerY: Int,
        targetX: Int,
        targetY: Int,
        attackerElevated: Boolean = false,
        targetElevated: Boolean = false
    ): Boolean {
        if (chebyshevDistance(attackerX, attackerY, targetX, targetY) <= 1) return false
        val ignoreFloorCover = attackerElevated && !targetElevated

        if (!ignoreFloorCover && grid.grantsFloorCoverAt(targetX, targetY)) return true

        val stepX = (attackerX - targetX).coerceIn(-1, 1)
        val stepY = (attackerY - targetY).coerceIn(-1, 1)
        val adjX = targetX + stepX
        val adjY = targetY + stepY
        if (grid.tileAt(adjX, adjY) == TileType.WALL) return true
        return !ignoreFloorCover && grid.grantsFloorCoverAt(adjX, adjY)
    }

    /**
     * Builds the strict tactical prompt for the LLM (retained for backwards compatibility with unit tests;
     * live combat uses deterministic app-side decisions for 0 tactical LLM calls).
     */
    fun buildEnemyTacticalPrompt(combat: CombatState, sheet: CharacterSheet): String = buildString {
        append("You are the tactical combat AI for D&D 5e enemies on a ${combat.grid.width}x${combat.grid.height} grid (0..${combat.grid.width - 1}, 0..${combat.grid.height - 1}).\n")
        append("1 space = ${combat.grid.feetPerSquare} ft. Melee attacks require distance <= 1. Ranged attacks require distance >= 2.\n")
        append("RULES: You may ONLY choose each enemy's movement target (x, y), ACTION from their allowed list, and BONUS from their allowed list. Never invent weapons or attacks.\n\n")
        append("PLAYER: ${sheet.name} at (${combat.playerX}, ${combat.playerY}), HP ${sheet.hp}/${sheet.hpMax}, AC ${sheet.ac}\n")
        append("ENEMIES:\n")
        for (e in combat.enemies.filter { !it.isDown }) {
            val dist = chebyshevDistance(e.x, e.y, combat.playerX, combat.playerY)
            val allowedActions = mutableListOf("MELEE (${e.attackName})", "DASH", "DODGE")
            if (e.hasRangedAttack) {
                allowedActions.add(1, "RANGED (${e.rangedAttackName}, range 2..${e.rangedRangeSpaces})")
            }
            val allowedBonus = when (e.bonusActionName) {
                "Nimble Escape" -> "DISENGAGE, HIDE, or NONE"
                "Aggressive" -> "AGGRESSIVE_MOVE or NONE"
                else -> "NONE"
            }
            append("- ID: ${e.id} | Name: ${e.label} | Pos: (${e.x}, ${e.y}) | Dist to player: $dist | Speed: ${e.speedSpaces} | ")
            append("Allowed ACTION: [${allowedActions.joinToString(", ")}] | Allowed BONUS: [$allowedBonus]\n")
        }
        append("\nOutput exactly one line per enemy in this format and nothing else:\n")
        append("ENEMY: <ID> | MOVE: (<x>, <y>) | ACTION: <MELEE|RANGED|DASH|DODGE> | BONUS: <DISENGAGE|HIDE|AGGRESSIVE_MOVE|NONE>")
    }

    fun parseAndValidateEnemyDecisions(
        rawLlmOutput: String,
        combat: CombatState,
        allies: List<Enemy> = emptyList()
    ): Map<String, EnemyTurnDecision> {
        val result = LinkedHashMap<String, EnemyTurnDecision>()
        val lineRegex = Regex(
            "ENEMY:\\s*([^|]+)\\|\\s*MOVE:\\s*\\(?(\\d+)\\s*,\\s*(\\d+)\\)?\\s*\\|\\s*ACTION:\\s*([A-Za-z_]+)(?:\\s*\\|\\s*BONUS:\\s*([A-Za-z_]+))?",
            RegexOption.IGNORE_CASE
        )

        val parsedByKey = HashMap<String, EnemyTurnDecision>()
        for (line in rawLlmOutput.lines()) {
            val m = lineRegex.find(line) ?: continue
            val key = m.groupValues[1].trim()
            val mx = m.groupValues[2].toIntOrNull() ?: continue
            val my = m.groupValues[3].toIntOrNull() ?: continue
            val act = m.groupValues[4].trim().uppercase()
            val bon = m.groupValues.getOrNull(5)?.trim()?.uppercase()?.ifBlank { "NONE" } ?: "NONE"
            parsedByKey[key.lowercase()] = EnemyTurnDecision(key, mx, my, act, bon)
        }

        for (e in combat.enemies.filter { !it.isDown }) {
            val raw = parsedByKey[e.id.lowercase()]
                ?: parsedByKey[e.label.lowercase()]
                ?: defaultDecisionFor(e, combat, allies)
            result[e.id] = sanitizeDecision(e, raw, combat)
        }
        return result
    }

    /**
     * App-side simple v1 enemy AI: pick nearest conscious foe (player or ally), shoot if in ranged band,
     * otherwise close in to melee or dash. Zero LLM calls required.
     */
    fun defaultDecisionFor(
        e: Enemy,
        combat: CombatState,
        allies: List<Enemy> = emptyList(),
        playerTargetable: Boolean = true
    ): EnemyTurnDecision {
        val candidates = ArrayList<GridPos>()
        if (playerTargetable) candidates.add(GridPos(combat.playerX, combat.playerY))
        allies.filter { !it.isDown }.forEach { candidates.add(GridPos(it.x, it.y)) }
        val targetPos = candidates.minByOrNull { chebyshevDistance(e.x, e.y, it.x, it.y) }
            ?: GridPos(combat.playerX, combat.playerY)

        val dist = chebyshevDistance(e.x, e.y, targetPos.x, targetPos.y)
        if (e.hasRangedAttack && dist in 2..e.rangedRangeSpaces) {
            return EnemyTurnDecision(
                enemyId = e.id,
                moveToX = e.x,
                moveToY = e.y,
                action = "RANGED",
                bonusAction = if (e.bonusActionName == "Nimble Escape") "HIDE" else "NONE"
            )
        }
        val bonus = if (e.bonusActionName == "Aggressive" && dist > e.speedSpaces + 1) "AGGRESSIVE_MOVE" else "NONE"
        val effectiveSpeed = e.speedSpaces + (if (bonus == "AGGRESSIVE_MOVE") e.speedSpaces else 0)
        val canReachMelee = dist - 1 <= effectiveSpeed
        return EnemyTurnDecision(
            enemyId = e.id,
            moveToX = targetPos.x,
            moveToY = targetPos.y,
            action = if (canReachMelee) "MELEE" else if (e.hasRangedAttack && dist <= e.rangedRangeSpaces) "RANGED" else "DASH",
            bonusAction = bonus
        )
    }

    private fun sanitizeDecision(e: Enemy, raw: EnemyTurnDecision, combat: CombatState): EnemyTurnDecision {
        val validBonuses = when (e.bonusActionName) {
            "Nimble Escape" -> setOf("DISENGAGE", "HIDE", "NONE")
            "Aggressive" -> setOf("AGGRESSIVE_MOVE", "NONE")
            else -> setOf("NONE")
        }
        val cleanBonus = if (raw.bonusAction in validBonuses) raw.bonusAction else "NONE"

        val cleanAction = when {
            raw.action.startsWith("RANGED") -> if (e.hasRangedAttack) "RANGED" else "MELEE"
            raw.action.startsWith("MELEE") -> "MELEE"
            raw.action.startsWith("DASH") -> "DASH"
            raw.action.startsWith("DODGE") -> "DODGE"
            else -> "MELEE"
        }

        val tx = raw.moveToX.coerceIn(0, combat.grid.width - 1)
        val ty = raw.moveToY.coerceIn(0, combat.grid.height - 1)
        return EnemyTurnDecision(e.id, tx, ty, cleanAction, cleanBonus)
    }
}
