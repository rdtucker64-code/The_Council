package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max

enum class PursuitLevel(
    val maxSpaces: Int,
    val tracksAcrossWorld: Boolean
) {
    NONE(0, false),
    SHORT(1, false),
    PERSISTENT(3, false),
    RELENTLESS(Int.MAX_VALUE, true);

    companion object {
        fun fromString(raw: String?): PursuitLevel =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: PERSISTENT
    }
}

data class PursuerState(
    val npcId: String,
    val name: String,
    val enemyJson: String,
    val level: PursuitLevel,
    val spacesFollowed: Int,
    val arrivalDelayTurns: Int,
    val originLocationId: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("npcId", npcId)
        put("name", name)
        put("enemyJson", enemyJson)
        put("level", level.name)
        put("spacesFollowed", spacesFollowed)
        put("arrivalDelayTurns", arrivalDelayTurns)
        put("originLocationId", originLocationId)
    }

    companion object {
        fun fromJson(o: JSONObject?): PursuerState? {
            if (o == null) return null
            val npcId = o.optString("npcId")
            val name = o.optString("name")
            val enemyJson = o.optString("enemyJson")
            if (npcId.isBlank() || name.isBlank() || enemyJson.isBlank()) return null
            return PursuerState(
                npcId = npcId,
                name = name,
                enemyJson = enemyJson,
                level = PursuitLevel.fromString(o.optString("level")),
                spacesFollowed = o.optInt("spacesFollowed", 1).coerceAtLeast(1),
                arrivalDelayTurns = o.optInt("arrivalDelayTurns", 1).coerceAtLeast(0),
                originLocationId = o.optString("originLocationId")
            )
        }
    }
}

data class ActivePursuit(
    val pursuers: List<PursuerState> = emptyList(),
    val lastExitId: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("lastExitId", lastExitId)
        put("pursuers", JSONArray(pursuers.map { it.toJson() }))
    }

    companion object {
        fun fromJson(o: JSONObject?): ActivePursuit {
            if (o == null) return ActivePursuit()
            val arr = o.optJSONArray("pursuers") ?: JSONArray()
            val list = (0 until arr.length()).mapNotNull { PursuerState.fromJson(arr.optJSONObject(it)) }
            return ActivePursuit(
                pursuers = list,
                lastExitId = o.optString("lastExitId")
            )
        }
    }
}

/**
 * Hidden world-level tracker for RELENTLESS nemeses. Never exposed in HUD or UI trackers
 * so their return on open roads or later towns remains a genuine surprise.
 */
data class WorldPursuer(
    val npcId: String,
    val name: String,
    val enemyJson: String,
    val originLocationId: String,
    val targetLocationId: String,
    val etaMinutes: Int
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("npcId", npcId)
        put("name", name)
        put("enemyJson", enemyJson)
        put("originLocationId", originLocationId)
        put("targetLocationId", targetLocationId)
        put("etaMinutes", etaMinutes)
    }

    companion object {
        fun fromJson(o: JSONObject?): WorldPursuer? {
            if (o == null) return null
            val npcId = o.optString("npcId")
            val name = o.optString("name")
            val enemyJson = o.optString("enemyJson")
            if (npcId.isBlank() || name.isBlank() || enemyJson.isBlank()) return null
            return WorldPursuer(
                npcId = npcId,
                name = name,
                enemyJson = enemyJson,
                originLocationId = o.optString("originLocationId"),
                targetLocationId = o.optString("targetLocationId"),
                etaMinutes = o.optInt("etaMinutes", 120)
            )
        }
    }
}

data class ExitPursuitResult(
    val activePursuit: ActivePursuit,
    val newWorldPursuers: List<WorldPursuer>,
    val gaveUpNpcIds: List<String>,
    val localSummary: String
)

object Pursuit {

    fun derivePursuitLevel(
        name: String,
        role: String = "",
        attitude: Int = 0,
        isBoss: Boolean = false,
        isNemesis: Boolean = false
    ): PursuitLevel {
        if (isNemesis || isBoss || attitude <= -3) return PursuitLevel.RELENTLESS
        val text = "$name $role".lowercase()
        val relentlessHints = listOf("assassin", "bounty", "hunter", "nemesis", "boss", "warlord", "captain", "lord", "necromancer", "inquisitor")
        val noneHints = listOf(
            "coward", "villager", "peasant", "merchant", "clerk", "servant", "child", "scribe", "scholar", "baker",
            "smith", "blacksmith", "apothecary", "antiquarian", "innkeeper", "barkeep", "shopkeeper", "trader"
        )
        val shortHints = listOf("guard", "watch", "constable", "patrol", "sentry", "bouncer", "militia", "warden")
        return when {
            relentlessHints.any { text.contains(it) } -> PursuitLevel.RELENTLESS
            noneHints.any { text.contains(it) } -> PursuitLevel.NONE
            shortHints.any { text.contains(it) } -> PursuitLevel.SHORT
            else -> PursuitLevel.PERSISTENT
        }
    }

    fun computeExitPursuit(
        livingEnemies: List<Enemy>,
        exitPos: GridPos,
        exitId: String = "",
        existingPursuit: ActivePursuit = ActivePursuit(),
        currentLocationId: String,
        leavingSite: Boolean,
        npcMeta: Map<String, NpcEntity> = emptyMap()
    ): ExitPursuitResult {
        val stillActive = ArrayList<PursuerState>()
        val newWorld = ArrayList<WorldPursuer>()
        val gaveUp = ArrayList<String>()
        val handledIds = HashSet<String>()

        fun processCandidate(
            id: String,
            name: String,
            enemyJson: String,
            level: PursuitLevel,
            priorSpaces: Int,
            distToExit: Int
        ) {
            if (!handledIds.add(id)) return
            if (level == PursuitLevel.NONE) {
                gaveUp.add(id)
                return
            }
            val nextSpaces = priorSpaces + 1
            if (leavingSite && level.tracksAcrossWorld) {
                newWorld.add(
                    WorldPursuer(
                        npcId = id,
                        name = name,
                        enemyJson = enemyJson,
                        originLocationId = currentLocationId,
                        targetLocationId = "",
                        etaMinutes = 120
                    )
                )
            } else if (nextSpaces <= level.maxSpaces) {
                val delay = (distToExit / 3).coerceIn(1, 2)
                stillActive.add(
                    PursuerState(
                        npcId = id,
                        name = name,
                        enemyJson = enemyJson,
                        level = level,
                        spacesFollowed = nextSpaces,
                        arrivalDelayTurns = delay,
                        originLocationId = currentLocationId
                    )
                )
            } else {
                gaveUp.add(id)
            }
        }

        val priorByNameOrId = HashMap<String, PursuerState>()
        for (p in existingPursuit.pursuers) {
            priorByNameOrId[p.npcId] = p
            priorByNameOrId[p.name.lowercase()] = p
        }

        for (enemy in livingEnemies) {
            if (enemy.isDown) continue
            val npc = npcMeta[enemy.baseName.lowercase()] ?: npcMeta[enemy.label.lowercase()]
            val npcId = npc?.id ?: enemy.id
            val prior = priorByNameOrId[npcId] ?: priorByNameOrId[enemy.baseName.lowercase()]
            val level = prior?.level ?: derivePursuitLevel(
                name = enemy.baseName,
                role = npc?.role.orEmpty(),
                attitude = npc?.attitude ?: 0
            )
            val dist = max(abs(enemy.x - exitPos.x), abs(enemy.y - exitPos.y))
            processCandidate(
                id = npcId,
                name = enemy.label.ifBlank { enemy.baseName },
                enemyJson = enemy.toJson().toString(),
                level = level,
                priorSpaces = prior?.spacesFollowed ?: 0,
                distToExit = dist
            )
        }

        // Also advance any still-delayed pursuers from the previous space who haven't entered yet
        for (p in existingPursuit.pursuers) {
            if (p.npcId in handledIds) continue
            processCandidate(
                id = p.npcId,
                name = p.name,
                enemyJson = p.enemyJson,
                level = p.level,
                priorSpaces = p.spacesFollowed,
                distToExit = 3
            )
        }

        val summary = when (stillActive.size) {
            0 -> ""
            1 -> "${stillActive.first().name} is right behind you!"
            else -> "${stillActive.size} pursuers closing in behind you!"
        }
        return ExitPursuitResult(
            activePursuit = ActivePursuit(pursuers = stillActive, lastExitId = exitId),
            newWorldPursuers = newWorld,
            gaveUpNpcIds = gaveUp,
            localSummary = summary
        )
    }

    fun resolvePursuitRound(activePursuit: ActivePursuit): Pair<ActivePursuit, List<PursuerState>> {
        if (activePursuit.pursuers.isEmpty()) return activePursuit to emptyList()
        val arriving = ArrayList<PursuerState>()
        val remaining = ArrayList<PursuerState>()
        for (p in activePursuit.pursuers) {
            val nextDelay = p.arrivalDelayTurns - 1
            if (nextDelay <= 0) {
                arriving.add(p.copy(arrivalDelayTurns = 0))
            } else {
                remaining.add(p.copy(arrivalDelayTurns = nextDelay))
            }
        }
        return activePursuit.copy(pursuers = remaining) to arriving
    }

    fun tickWorldPursuers(
        worldPursuers: List<WorldPursuer>,
        elapsedMinutes: Int,
        playerLocationId: String
    ): Pair<List<WorldPursuer>, WorldPursuer?> {
        if (worldPursuers.isEmpty()) return emptyList<WorldPursuer>() to null
        val step = elapsedMinutes.coerceAtLeast(0)
        var ambusher: WorldPursuer? = null
        val remaining = ArrayList<WorldPursuer>()
        for (wp in worldPursuers) {
            val nextEta = wp.etaMinutes - step
            val updated = wp.copy(targetLocationId = playerLocationId, etaMinutes = nextEta)
            if (nextEta <= 0 && ambusher == null) {
                ambusher = updated
            } else {
                remaining.add(updated)
            }
        }
        return remaining to ambusher
    }

    fun worldPursuersToJson(list: List<WorldPursuer>): JSONArray =
        JSONArray(list.map { it.toJson() })

    fun worldPursuersFromJson(arr: JSONArray?): List<WorldPursuer> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { WorldPursuer.fromJson(arr.optJSONObject(it)) }
    }
}
