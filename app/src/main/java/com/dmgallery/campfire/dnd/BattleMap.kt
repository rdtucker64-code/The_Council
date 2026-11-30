package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.random.Random

enum class TileType(val glyph: Char, val label: String, val moveCost: Int, val passable: Boolean, val grantsCover: Boolean) {
    FLOOR('.', "Open Ground", 1, true, false),
    WALL('#', "Obstacle / Wall", 999, false, true),
    COVER('=', "Low Cover (+2 AC)", 1, true, true),
    DIFFICULT('~', "Difficult Terrain (2x move)", 2, true, false);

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
    val rows: List<String> = List(height) { ".".repeat(width) }
) {
    fun inBounds(x: Int, y: Int): Boolean = x in 0 until width && y in 0 until height

    fun tileAt(x: Int, y: Int): TileType {
        if (!inBounds(x, y)) return TileType.WALL
        val row = rows.getOrNull(y) ?: return TileType.FLOOR
        val c = row.getOrNull(x) ?: return TileType.FLOOR
        return TileType.fromGlyph(c)
    }

    fun isPassable(x: Int, y: Int): Boolean = inBounds(x, y) && tileAt(x, y).passable

    fun toJson(): JSONObject = JSONObject().apply {
        put("width", width)
        put("height", height)
        put("locationName", locationName)
        put("rows", JSONArray(rows))
    }

    companion object {
        fun fromJson(o: JSONObject?): BattleGrid? {
            if (o == null) return null
            val w = o.optInt("width", BattleMap.DEFAULT_WIDTH).coerceIn(5, 15)
            val h = o.optInt("height", BattleMap.DEFAULT_HEIGHT).coerceIn(5, 15)
            val loc = o.optString("locationName", "Battlefield")
            val arr = o.optJSONArray("rows")
            val r = if (arr != null && arr.length() == h) {
                (0 until h).map { arr.optString(it, ".".repeat(w)).padEnd(w, '.').take(w) }
            } else {
                List(h) { ".".repeat(w) }
            }
            return BattleGrid(w, h, loc, r)
        }
    }
}

data class PathResult(
    val path: List<GridPos>, // excludes start, includes destination
    val totalCost: Int,      // in movement spaces (1 space = 5ft)
    val reachable: Boolean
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
    const val DEFAULT_PLAYER_X = 4
    const val DEFAULT_PLAYER_Y = 7

    /** D&D 5e standard 5-ft grid distance: 1 space = 5 ft in any direction including diagonals. */
    fun chebyshevDistance(x1: Int, y1: Int, x2: Int, y2: Int): Int =
        maxOf(abs(x1 - x2), abs(y1 - y2))

    fun distanceFeet(x1: Int, y1: Int, x2: Int, y2: Int): Int =
        chebyshevDistance(x1, y1, x2, y2) * 5

    fun inferLayoutType(locationName: String, sceneDescription: String = ""): String {
        val text = "$locationName $sceneDescription".lowercase()
        val isIndoor = listOf(
            "tavern", "inn", "bar", "saloon", "bakery", "shop", "store", "hall", "room",
            "kitchen", "study", "library", "manor", "house", "cabin", "office", "church",
            "temple", "chapel", "warehouse", "mill", "barn", "laboratory", "cellar",
            "lobby", "corridor", "stairwell", "floor", "deck", "bridge", "bay", "hangar"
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
     * Generates a deterministic ASCII tactical battlemap tailored to the current scene note's
     * location and situation description. Checks [layoutType] first, falling back to keyword matching.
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

        val resolvedType = layoutType.trim().lowercase().takeIf {
            it in setOf("indoor", "dungeon", "street", "outdoor")
        } ?: inferLayoutType(cleanLoc, sceneDescription)

        val isIndoor = resolvedType == "indoor"
        val isDungeon = resolvedType == "dungeon"
        val isStreet = resolvedType == "street"

        when {
            isIndoor -> {
                // Side walls and pillars, plus tables/crates as low cover
                for (y in 0 until height) {
                    if (y != height / 2) {
                        grid[y][0] = TileType.WALL.glyph
                        grid[y][width - 1] = TileType.WALL.glyph
                    }
                }
                // Place 3 to 5 tables / furniture pieces
                val tableCount = rng.nextInt(3, 6)
                repeat(tableCount) {
                    val tx = rng.nextInt(2, width - 2)
                    val ty = rng.nextInt(2, height - 2)
                    grid[ty][tx] = TileType.COVER.glyph
                }
                // 1 or 2 interior pillars
                repeat(rng.nextInt(1, 3)) {
                    val px = rng.nextInt(2, width - 2)
                    val py = rng.nextInt(2, height - 3)
                    grid[py][px] = TileType.WALL.glyph
                }
            }
            isDungeon -> {
                // Jagged rock walls, pillars, and rubble patches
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
            isStreet -> {
                // Building corners on edges, market stalls/crates in middle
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
                // Wilderness / Forest / Outdoors: trees (#), brush/water (~), fallen logs (=)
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

        // Always keep player spawn zone (bottom center) and enemy spawn zone (top/mid) clear
        val px = DEFAULT_PLAYER_X.coerceIn(0, width - 1)
        val py = DEFAULT_PLAYER_Y.coerceIn(0, height - 1)
        for (dy in -1..1) {
            for (dx in -1..1) {
                val nx = px + dx
                val ny = py + dy
                if (nx in 1 until width - 1 && ny in 1 until height) {
                    if (grid[ny][nx] == TileType.WALL.glyph) grid[ny][nx] = TileType.FLOOR.glyph
                }
            }
        }
        grid[py][px] = TileType.FLOOR.glyph
        // Ensure a clear central lane so nobody is ever walled off
        for (y in 1 until height - 1) {
            if (grid[y][px] == TileType.WALL.glyph) grid[y][px] = TileType.FLOOR.glyph
        }

        val rows = grid.map { String(it) }
        return BattleGrid(width, height, cleanLoc, rows)
    }

    /** Picks a valid unoccupied passable spawn position for a new enemy or ally. */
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
                GridPos(preferAdjacentTo.x + 1, preferAdjacentTo.y)
            )
            adjCandidates.firstOrNull { grid.isPassable(it.x, it.y) && it !in occupied }?.let { return it }
        }

        val preferredSpawns = listOf(
            GridPos(4, 2), GridPos(2, 2), GridPos(6, 2),
            GridPos(3, 1), GridPos(5, 1), GridPos(1, 3),
            GridPos(7, 3), GridPos(4, 3), GridPos(2, 3),
            GridPos(6, 3), GridPos(3, 2), GridPos(5, 2)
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
        return GridPos(4, 2)
    }

    /**
     * Dijkstra shortest path on the 8-directional grid.
     * Normal tiles cost 1 space (5 ft); difficult terrain (~) costs 2 spaces (10 ft).
     */
    fun findPath(
        grid: BattleGrid,
        startX: Int,
        startY: Int,
        destX: Int,
        destY: Int,
        blocked: Set<GridPos>
    ): PathResult {
        if (startX == destX && startY == destY) return PathResult(emptyList(), 0, true)
        if (!grid.isPassable(destX, destY) || GridPos(destX, destY) in blocked) {
            return PathResult(emptyList(), 999, false)
        }

        val dist = Array(grid.height) { IntArray(grid.width) { 999 } }
        val prev = Array(grid.height) { arrayOfNulls<GridPos>(grid.width) }
        val visited = Array(grid.height) { BooleanArray(grid.width) }

        dist[startY][startX] = 0

        while (true) {
            var bestX = -1
            var bestY = -1
            var bestD = 999
            for (y in 0 until grid.height) {
                for (x in 0 until grid.width) {
                    if (!visited[y][x] && dist[y][x] < bestD) {
                        bestD = dist[y][x]
                        bestX = x
                        bestY = y
                    }
                }
            }
            if (bestX == -1 || (bestX == destX && bestY == destY)) break
            visited[bestY][bestX] = true

            for (dy in -1..1) {
                for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = bestX + dx
                    val ny = bestY + dy
                    if (!grid.isPassable(nx, ny)) continue
                    if (GridPos(nx, ny) in blocked) continue
                    val stepCost = grid.tileAt(nx, ny).moveCost
                    val nd = bestD + stepCost
                    if (nd < dist[ny][nx]) {
                        dist[ny][nx] = nd
                        prev[ny][nx] = GridPos(bestX, bestY)
                    }
                }
            }
        }

        val total = dist[destY][destX]
        if (total >= 999) return PathResult(emptyList(), 999, false)

        val path = ArrayList<GridPos>()
        var curr: GridPos? = GridPos(destX, destY)
        while (curr != null && !(curr.x == startX && curr.y == startY)) {
            path.add(curr)
            curr = prev[curr.y][curr.x]
        }
        path.reverse()
        return PathResult(path, total, true)
    }

    /**
     * Finds the best unoccupied tile adjacent to (targetX, targetY) that is reachable from (startX, startY),
     * or moves as close as possible up to [maxSpaces] movement budget.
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
        if (maxSpaces <= 0) return GridPos(startX, startY)
        if (stopAdjacent && chebyshevDistance(startX, startY, targetX, targetY) <= 1) {
            return GridPos(startX, startY)
        }

        val goals = if (stopAdjacent) {
            val adj = mutableListOf<GridPos>()
            for (dy in -1..1) {
                for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val gx = targetX + dx
                    val gy = targetY + dy
                    val p = GridPos(gx, gy)
                    if (grid.isPassable(gx, gy) && (p !in blocked || (gx == startX && gy == startY))) {
                        adj.add(p)
                    }
                }
            }
            adj
        } else {
            listOf(GridPos(targetX, targetY))
        }

        var bestPath: PathResult? = null
        for (g in goals) {
            val res = findPath(grid, startX, startY, g.x, g.y, blocked - GridPos(startX, startY))
            if (res.reachable && (bestPath == null || res.totalCost < bestPath.totalCost)) {
                bestPath = res
            }
        }

        if (bestPath != null && bestPath.path.isNotEmpty()) {
            var spent = 0
            var last = GridPos(startX, startY)
            for (step in bestPath.path) {
                val cost = grid.tileAt(step.x, step.y).moveCost
                if (spent + cost > maxSpaces) break
                spent += cost
                last = step
            }
            return last
        }

        // Fallback: greedy step closer within maxSpaces
        var cx = startX
        var cy = startY
        var rem = maxSpaces
        while (rem > 0) {
            val currDist = chebyshevDistance(cx, cy, targetX, targetY)
            if (stopAdjacent && currDist <= 1) break
            var nextStep: GridPos? = null
            var bestDist = currDist
            for (dy in -1..1) {
                for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val nx = cx + dx
                    val ny = cy + dy
                    val np = GridPos(nx, ny)
                    if (!grid.isPassable(nx, ny) || np in blocked) continue
                    val cost = grid.tileAt(nx, ny).moveCost
                    if (cost > rem) continue
                    val d = chebyshevDistance(nx, ny, targetX, targetY)
                    if (d < bestDist && (!stopAdjacent || d >= 1)) {
                        bestDist = d
                        nextStep = np
                    }
                }
            }
            if (nextStep == null) break
            rem -= grid.tileAt(nextStep.x, nextStep.y).moveCost
            cx = nextStep.x
            cy = nextStep.y
        }
        return GridPos(cx, cy)
    }

    /** True if the target stands on a COVER tile or has a COVER/WALL tile directly adjacent between attacker and target. */
    fun hasHalfCoverAgainstRanged(grid: BattleGrid, attackerX: Int, attackerY: Int, targetX: Int, targetY: Int): Boolean {
        if (chebyshevDistance(attackerX, attackerY, targetX, targetY) <= 1) return false
        if (grid.tileAt(targetX, targetY).grantsCover) return true
        val stepX = (attackerX - targetX).coerceIn(-1, 1)
        val stepY = (attackerY - targetY).coerceIn(-1, 1)
        return grid.tileAt(targetX + stepX, targetY + stepY).grantsCover
    }

    /**
     * Builds the strict tactical prompt for the LLM to decide enemy movement, action, and bonus action.
     * The LLM can ONLY choose from the enemy's actual listed weapons and abilities.
     */
    fun buildEnemyTacticalPrompt(combat: CombatState, sheet: CharacterSheet): String = buildString {
        append("You are the tactical combat AI for D&D 5e enemies on a ${combat.grid.width}x${combat.grid.height} grid (0..${combat.grid.width - 1}, 0..${combat.grid.height - 1}).\n")
        append("1 space = 5 ft. Melee attacks require distance <= 1. Ranged attacks require distance >= 2.\n")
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

    /**
     * Parses the LLM's tactical output (or falls back to tactical heuristics) and validates every
     * move, action, and bonus action against the enemy's actual speed, grid obstacles, and real weapons.
     */
    fun parseAndValidateEnemyDecisions(
        rawLlmOutput: String,
        combat: CombatState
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
                ?: defaultDecisionFor(e, combat)
            result[e.id] = sanitizeDecision(e, raw, combat)
        }
        return result
    }

    fun defaultDecisionFor(e: Enemy, combat: CombatState): EnemyTurnDecision {
        val dist = chebyshevDistance(e.x, e.y, combat.playerX, combat.playerY)
        // If enemy has a ranged attack and is already at good range (2..rangedRangeSpaces), stay at range and shoot!
        if (e.hasRangedAttack && dist in 2..e.rangedRangeSpaces) {
            return EnemyTurnDecision(
                enemyId = e.id,
                moveToX = e.x,
                moveToY = e.y,
                action = "RANGED",
                bonusAction = if (e.bonusActionName == "Nimble Escape") "HIDE" else "NONE"
            )
        }
        // Otherwise close in toward the player for melee
        val bonus = if (e.bonusActionName == "Aggressive" && dist > e.speedSpaces + 1) "AGGRESSIVE_MOVE" else "NONE"
        val effectiveSpeed = e.speedSpaces + (if (bonus == "AGGRESSIVE_MOVE") e.speedSpaces else 0)
        val canReachMelee = dist - 1 <= effectiveSpeed
        return EnemyTurnDecision(
            enemyId = e.id,
            moveToX = combat.playerX,
            moveToY = combat.playerY,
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

        var cleanAction = when {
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
