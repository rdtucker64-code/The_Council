package com.dmgallery.campfire.dnd

import com.dmgallery.campfire.*
import org.json.JSONObject
import kotlin.math.ceil

enum class SleepMode {
    SLEEP,
    TRANCE,
    SLEEPLESS
}

enum class NpcActivityState {
    AWAKE,
    WORKING,
    LEISURE,
    SLEEPING,
    TRANCING,
    NIGHT_DUTY,
    GOAL_OVERRIDE
}

data class NpcRoutineProfile(
    val npcId: String,
    val species: String = "Human",
    val sleepMode: SleepMode = SleepMode.SLEEP,
    val homeLocationId: String = "",
    val workLocationId: String = "",
    val leisureLocationId: String = "",
    val nightActivity: String = "Active night watch",
    val homeMapId: String = "",
    val workMapId: String = "",
    val leisureMapId: String = "",
    val currentMapId: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("npcId", npcId)
        put("species", species)
        put("sleepMode", sleepMode.name)
        put("homeLocationId", homeLocationId)
        put("workLocationId", workLocationId)
        put("leisureLocationId", leisureLocationId)
        put("nightActivity", nightActivity)
        if (homeMapId.isNotBlank()) put("homeMapId", homeMapId)
        if (workMapId.isNotBlank()) put("workMapId", workMapId)
        if (leisureMapId.isNotBlank()) put("leisureMapId", leisureMapId)
        if (currentMapId.isNotBlank()) put("currentMapId", currentMapId)
    }

    companion object {
        fun fromJson(o: JSONObject?): NpcRoutineProfile? {
            if (o == null) return null
            val npcId = o.optString("npcId").trim()
            if (npcId.isBlank()) return null
            val modeStr = o.optString("sleepMode", SleepMode.SLEEP.name)
            val mode = SleepMode.values().firstOrNull { it.name.equals(modeStr, ignoreCase = true) } ?: SleepMode.SLEEP
            return NpcRoutineProfile(
                npcId = npcId,
                species = o.optString("species", "Human").ifBlank { "Human" },
                sleepMode = mode,
                homeLocationId = o.optString("homeLocationId"),
                workLocationId = o.optString("workLocationId"),
                leisureLocationId = o.optString("leisureLocationId"),
                nightActivity = o.optString("nightActivity", "Active night watch").ifBlank { "Active night watch" },
                homeMapId = o.optString("homeMapId"),
                workMapId = o.optString("workMapId"),
                leisureMapId = o.optString("leisureMapId"),
                currentMapId = o.optString("currentMapId")
            )
        }
    }
}

data class NpcGoalOverride(
    val npcId: String,
    val targetLocationId: String = "",
    val targetMapId: String = "",
    val targetX: Int = -1,
    val targetY: Int = -1,
    val taskLabel: String = "Following player's request",
    val arrived: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("npcId", npcId)
        put("targetLocationId", targetLocationId)
        put("targetMapId", targetMapId)
        put("targetX", targetX)
        put("targetY", targetY)
        put("taskLabel", taskLabel)
        put("arrived", arrived)
    }

    companion object {
        fun fromJson(o: JSONObject?): NpcGoalOverride? {
            if (o == null) return null
            val npcId = o.optString("npcId").trim()
            if (npcId.isBlank()) return null
            return NpcGoalOverride(
                npcId = npcId,
                targetLocationId = o.optString("targetLocationId"),
                targetMapId = o.optString("targetMapId"),
                targetX = o.optInt("targetX", -1),
                targetY = o.optInt("targetY", -1),
                taskLabel = o.optString("taskLabel", "Following player's request").ifBlank { "Following player's request" },
                arrived = o.optBoolean("arrived", false)
            )
        }
    }
}

data class NpcRoutineSnapshot(
    val npcId: String,
    val activityState: NpcActivityState,
    val activityLabel: String,
    val targetLocationId: String,
    val isSleeping: Boolean,
    val targetMapId: String = ""
)

data class WorldTickResult(
    val secondsAdded: Int,
    val minutesAdvanced: Int,
    val npcMoveAnimations: List<ActorMoveAnimation>,
    val updatedRoomMap: ActiveRoomMapState?,
    val timeAdvance: TimeAdvanceResult? = null
)

/**
 * Skyrim / Oblivion-style open-world daily routine, species sleep, routine-break override,
 * sub-minute unified movement timing, and active-map NPC tile-stepping engine.
 *
 * Strictly event-driven on explicit player actions (walks, 2-pair conversation ticks, rests, travel).
 * Real-world idle time never advances anything, and Debug #1–#4 one-shots are hard-gated off.
 */
object NpcRoutineEngine {

    const val FLAG_ROUTINE_PROFILES = "npcRoutineProfiles"
    const val FLAG_GOAL_OVERRIDES = "npcGoalOverrides"
    const val FLAG_SUB_MINUTE_SECONDS = "subMinuteSeconds"
    const val FLAG_SUB_MINUTE_HALF_SECONDS = "subMinuteHalfSeconds"
    const val ACTION_ROUND_SECONDS = 6
    const val ACTION_ROUND_HALF_SECONDS = 12

    private val SLEEPLESS_KEYWORDS = listOf(
        "warforged", "construct", "android", "synth", "automaton",
        "robot", "cyborg", "undead", "skeleton", "ghost", "vampire",
        "sleepless", "golem"
    )

    fun resolveSleepMode(speciesOrRole: String, explicitNeedsSleep: Boolean? = null): SleepMode {
        if (explicitNeedsSleep == false) return SleepMode.SLEEPLESS
        val low = speciesOrRole.lowercase()
        if (SLEEPLESS_KEYWORDS.any { low.contains(it) }) return SleepMode.SLEEPLESS
        val isHalfElf = low.contains("half-elf") || low.contains("half elf")
        if (!isHalfElf && (Regex("\\b(elf|drow|eladrin)\\b").containsMatchIn(low))) {
            return SleepMode.TRANCE
        }
        return SleepMode.SLEEP
    }

    fun needsSleep(speciesOrRole: String, explicitNeedsSleep: Boolean? = null): Boolean =
        resolveSleepMode(speciesOrRole, explicitNeedsSleep) != SleepMode.SLEEPLESS

    fun putRoutineProfile(flagsObj: JSONObject, profile: NpcRoutineProfile) {
        val all = flagsObj.optJSONObject(FLAG_ROUTINE_PROFILES) ?: JSONObject()
        all.put(profile.npcId, profile.toJson())
        flagsObj.put(FLAG_ROUTINE_PROFILES, all)
    }

    fun getRoutineProfile(flagsObj: JSONObject, npcId: String): NpcRoutineProfile? {
        val all = flagsObj.optJSONObject(FLAG_ROUTINE_PROFILES) ?: return null
        return NpcRoutineProfile.fromJson(all.optJSONObject(npcId))
    }

    fun putGoalOverride(flagsObj: JSONObject, goal: NpcGoalOverride) {
        val all = flagsObj.optJSONObject(FLAG_GOAL_OVERRIDES) ?: JSONObject()
        all.put(goal.npcId, goal.toJson())
        flagsObj.put(FLAG_GOAL_OVERRIDES, all)
    }

    fun getGoalOverride(flagsObj: JSONObject, npcId: String): NpcGoalOverride? {
        val all = flagsObj.optJSONObject(FLAG_GOAL_OVERRIDES) ?: return null
        return NpcGoalOverride.fromJson(all.optJSONObject(npcId))
    }

    fun clearGoalOverride(flagsObj: JSONObject, npcId: String) {
        val all = flagsObj.optJSONObject(FLAG_GOAL_OVERRIDES) ?: return
        all.remove(npcId)
        flagsObj.put(FLAG_GOAL_OVERRIDES, all)
    }

    /**
     * Generates and persists a 24-hour daily routine + [TieredMapEngine] schedule for [npc]
     * using species sleep/trance/sleepless rules. Hard-skips Debug #1–#4 one-shots.
     */
    suspend fun ensureNpcDailyRoutine(
        storyRepository: StoryRepository,
        campaignId: String,
        npc: NpcEntity,
        species: String = "Human",
        explicitNeedsSleep: Boolean? = null,
        workLocationId: String = "",
        leisureLocationId: String = "",
        nightActivity: String = "Active night watch",
        homeMapId: String = "",
        workMapId: String = "",
        leisureMapId: String = "",
        hasFixedJob: Boolean = true,
        currentMapId: String = ""
    ): NpcRoutineProfile? {
        val state = storyRepository.getState(campaignId) ?: StoryStateEntity(campaignId = campaignId)
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val activeEp = NestedFlagsCodec.getActiveEpisode(flagsObj)
        if (EpisodeRunner.isClosedCircleActive(flagsObj) && activeEp?.isSlotBoundNpc(npc.id) == true) {
            return null
        }
        val sleepMode = resolveSleepMode("$species ${npc.role}", explicitNeedsSleep)
        val homeLoc = npc.homeLocationId.ifBlank { npc.lastSeenLocationId }
        val workLoc = if (hasFixedJob) workLocationId.ifBlank { homeLoc } else homeLoc
        val leisureLoc = leisureLocationId.ifBlank { homeLoc }
        val resolvedWorkMap = if (hasFixedJob) workMapId.ifBlank { homeMapId } else homeMapId
        val resolvedLeisureMap = leisureMapId.ifBlank { homeMapId }
        val existingCurrentMap = getRoutineProfile(flagsObj, npc.id)?.currentMapId.orEmpty()
        val resolvedCurrentMap = currentMapId.ifBlank { existingCurrentMap }

        val profile = NpcRoutineProfile(
            npcId = npc.id,
            species = species,
            sleepMode = sleepMode,
            homeLocationId = homeLoc,
            workLocationId = workLoc,
            leisureLocationId = leisureLoc,
            nightActivity = nightActivity,
            homeMapId = homeMapId,
            workMapId = resolvedWorkMap,
            leisureMapId = resolvedLeisureMap,
            currentMapId = resolvedCurrentMap
        )
        putRoutineProfile(flagsObj, profile)

        val workLabel = if (hasFixedJob) {
            "Working (${npc.role.ifBlank { "Trade" }})"
        } else {
            "Tending errands around home"
        }
        val slots = mutableListOf<NpcScheduleSlot>().apply {
            add(NpcScheduleSlot(360, 480, homeLoc, "Morning routine at home"))
            add(NpcScheduleSlot(480, 1020, workLoc, workLabel))
            add(NpcScheduleSlot(1020, 1320, leisureLoc, "Evening leisure"))
            when (sleepMode) {
                SleepMode.SLEEP -> {
                    add(NpcScheduleSlot(1320, 360, homeLoc, "Asleep in bed"))
                }
                SleepMode.TRANCE -> {
                    add(NpcScheduleSlot(1320, 120, homeLoc, "In 4-hour elven trance"))
                    add(NpcScheduleSlot(120, 360, homeLoc, "Awake on quiet night vigil"))
                }
                SleepMode.SLEEPLESS -> {
                    add(NpcScheduleSlot(1320, 360, workLoc, nightActivity))
                }
            }
        }
        TieredMapEngine.putNpcSchedule(flagsObj, npc.id, slots)
        storyRepository.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))
        return profile
    }

    /**
     * Seeds daily routines (home, optional job, and third leisure spot) for every living NPC
     * in an open-world campaign that does not yet have a routine profile.
     */
    suspend fun ensureAllOpenWorldNpcRoutines(
        storyRepository: StoryRepository,
        campaignId: String
    ) {
        val state = storyRepository.getState(campaignId) ?: return
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val closedEp = if (EpisodeRunner.isClosedCircleActive(flagsObj)) NestedFlagsCodec.getActiveEpisode(flagsObj) else null
        val locations = storyRepository.getLocations(campaignId)
        val npcs = storyRepository.getNpcs(campaignId).filter { it.status == "ALIVE" }
        if (npcs.isEmpty()) return

        val locsById = locations.associateBy { it.id }
        val allShops = storyRepository.getShopsForCampaign(campaignId)
        val merchantNpcIds = allShops.mapNotNull { it.shopkeeperNpcId.takeIf { id -> id.isNotBlank() } }.toSet()

        for (npc in npcs) {
            if (closedEp != null && closedEp.isSlotBoundNpc(npc.id)) continue
            if (getRoutineProfile(flagsObj, npc.id) != null) continue
            val homeLoc = npc.homeLocationId.ifBlank { npc.lastSeenLocationId }.ifBlank { locations.firstOrNull()?.id.orEmpty() }
            val homeEntity = locsById[homeLoc]
            val homeParentId = homeEntity?.parentId.orEmpty().ifBlank { homeLoc }
            // Defect 2: Merchants stay anchored to their shop/town; normal NPCs only move intra-town
            // (same parent settlement / child rooms). Autonomous major-NPC overland travel is deferred to Phase C.
            val isMerchant = npc.id in merchantNpcIds ||
                npc.role.contains("merchant", ignoreCase = true) ||
                npc.role.contains("proprietor", ignoreCase = true) ||
                npc.role.contains("shopkeeper", ignoreCase = true) ||
                npc.role.contains("smith", ignoreCase = true) ||
                npc.role.contains("apothecary", ignoreCase = true)
            val peerLocs = if (isMerchant) {
                emptyList()
            } else {
                locations.filter { loc ->
                    loc.id != homeLoc && (
                        loc.parentId == homeParentId ||
                            loc.id == homeParentId ||
                            (homeEntity != null && homeEntity.parentId.isNotBlank() && loc.parentId == homeEntity.parentId)
                        )
                }
            }
            val seed = kotlin.math.abs(npc.id.hashCode())
            val hasJob = isMerchant || (seed % 4) != 0 || npc.role.isNotBlank()
            val workLoc = if (!isMerchant && hasJob && peerLocs.isNotEmpty() && (seed % 3 == 0)) {
                peerLocs[seed % peerLocs.size].id
            } else homeLoc
            val leisureLoc = if (!isMerchant && peerLocs.isNotEmpty() && (seed % 2 == 0)) {
                peerLocs[(seed + 1) % peerLocs.size].id
            } else homeLoc
            ensureNpcDailyRoutine(
                storyRepository = storyRepository,
                campaignId = campaignId,
                npc = npc,
                workLocationId = workLoc,
                leisureLocationId = leisureLoc,
                hasFixedJob = hasJob
            )
        }
    }

    /**
     * Pure app-side evaluator computing an NPC's exact routine/goal state at [minuteOfDay].
     */
    fun evaluateNpcActivityAtMinute(
        npcId: String,
        minuteOfDay: Int,
        profile: NpcRoutineProfile?,
        scheduleSlots: List<NpcScheduleSlot>,
        goalOverride: NpcGoalOverride?
    ): NpcRoutineSnapshot {
        val normMin = ((minuteOfDay % 1440) + 1440) % 1440
        if (goalOverride != null && !goalOverride.arrived) {
            return NpcRoutineSnapshot(
                npcId = npcId,
                activityState = NpcActivityState.GOAL_OVERRIDE,
                activityLabel = goalOverride.taskLabel,
                targetLocationId = goalOverride.targetLocationId,
                isSleeping = false,
                targetMapId = goalOverride.targetMapId
            )
        }

        val activeSlot = scheduleSlots.firstOrNull { it.containsMinute(normMin) }
        val sleepMode = profile?.sleepMode ?: SleepMode.SLEEP
        val isNightHours = normMin >= 1320 || normMin < 360
        val isTranceHours = normMin >= 1320 || normMin < 120

        if (sleepMode == SleepMode.SLEEPLESS && isNightHours) {
            return NpcRoutineSnapshot(
                npcId = npcId,
                activityState = NpcActivityState.NIGHT_DUTY,
                activityLabel = activeSlot?.activity?.ifBlank { profile?.nightActivity ?: "Active night watch" }
                    ?: (profile?.nightActivity ?: "Active night watch"),
                targetLocationId = activeSlot?.locationId ?: profile?.workLocationId.orEmpty(),
                isSleeping = false,
                targetMapId = profile?.workMapId?.ifBlank { profile.homeMapId }.orEmpty()
            )
        }

        if (sleepMode == SleepMode.TRANCE && isTranceHours) {
            return NpcRoutineSnapshot(
                npcId = npcId,
                activityState = NpcActivityState.TRANCING,
                activityLabel = activeSlot?.activity?.ifBlank { "In 4-hour elven trance" } ?: "In 4-hour elven trance",
                targetLocationId = activeSlot?.locationId ?: profile?.homeLocationId.orEmpty(),
                isSleeping = false,
                targetMapId = profile?.homeMapId.orEmpty()
            )
        }

        if (sleepMode == SleepMode.TRANCE && isNightHours) {
            return NpcRoutineSnapshot(
                npcId = npcId,
                activityState = NpcActivityState.NIGHT_DUTY,
                activityLabel = activeSlot?.activity?.ifBlank { "Awake on quiet night vigil" } ?: "Awake on quiet night vigil",
                targetLocationId = activeSlot?.locationId ?: profile?.homeLocationId.orEmpty(),
                isSleeping = false,
                targetMapId = profile?.homeMapId.orEmpty()
            )
        }

        val slotLower = activeSlot?.activity?.lowercase().orEmpty()
        val sleepingNow = sleepMode == SleepMode.SLEEP &&
            (slotLower.contains("asleep") || slotLower.contains("sleeping") || slotLower.contains("sleep") || isNightHours)

        val actState = when {
            sleepingNow -> NpcActivityState.SLEEPING
            normMin in 480 until 1020 -> NpcActivityState.WORKING
            normMin in 1020 until 1320 -> NpcActivityState.LEISURE
            else -> NpcActivityState.AWAKE
        }
        val defaultLabel = when (actState) {
            NpcActivityState.SLEEPING -> "Asleep in bed at home"
            NpcActivityState.WORKING -> "Working"
            NpcActivityState.LEISURE -> "Evening leisure"
            else -> "Awake"
        }
        val targetMap = when (actState) {
            NpcActivityState.WORKING -> profile?.workMapId?.ifBlank { profile.homeMapId }.orEmpty()
            NpcActivityState.LEISURE -> profile?.leisureMapId?.ifBlank { profile.homeMapId }.orEmpty()
            else -> profile?.homeMapId.orEmpty()
        }
        return NpcRoutineSnapshot(
            npcId = npcId,
            activityState = actState,
            activityLabel = activeSlot?.activity?.ifBlank { defaultLabel } ?: defaultLabel,
            targetLocationId = activeSlot?.locationId ?: when (actState) {
                NpcActivityState.WORKING -> profile?.workLocationId.orEmpty()
                NpcActivityState.LEISURE -> profile?.leisureLocationId.orEmpty()
                else -> profile?.homeLocationId.orEmpty()
            },
            isSleeping = sleepingNow,
            targetMapId = targetMap
        )
    }

    fun isNpcCurrentlySleeping(flagsObj: JSONObject, npc: NpcEntity, minuteOfDay: Int): Boolean {
        val goal = getGoalOverride(flagsObj, npc.id)
        if (goal != null && !goal.arrived) return false
        val profile = getRoutineProfile(flagsObj, npc.id)
        val slots = TieredMapEngine.getNpcSchedule(flagsObj, npc.id)
        if (profile == null && slots.isEmpty()) return false
        return evaluateNpcActivityAtMinute(npc.id, minuteOfDay, profile, slots, goal).isSleeping
    }

    fun formatTime12h(minuteOfDay: Int): String {
        val norm = ((minuteOfDay % 1440) + 1440) % 1440
        val h24 = norm / 60
        val m = norm % 60
        val amPm = if (h24 < 12) "AM" else "PM"
        val h12 = when {
            h24 == 0 -> 12
            h24 > 12 -> h24 - 12
            else -> h24
        }
        return "%d:%02d %s".format(h12, m, amPm)
    }

    fun formatRoutineContextLineForNpc(flagsObj: JSONObject, npc: NpcEntity, minuteOfDay: Int): String {
        val profile = getRoutineProfile(flagsObj, npc.id)
        val slots = TieredMapEngine.getNpcSchedule(flagsObj, npc.id)
        val goal = getGoalOverride(flagsObj, npc.id)
        if (profile == null && slots.isEmpty() && goal == null) return ""
        val snap = evaluateNpcActivityAtMinute(npc.id, minuteOfDay, profile, slots, goal)
        return "${formatTime12h(minuteOfDay)} — ${snap.activityLabel}"
    }

    /**
     * Breaks an NPC's scheduled routine with a player-ordered destination/task.
     * Triggers graph edge travel if targeting another location, and tile-by-tile BFS walking on the active map.
     */
    suspend fun assignNpcGoalOverride(
        repo: StoryRepository,
        campaignId: String,
        npcId: String,
        targetLocationId: String = "",
        targetMapId: String = "",
        targetX: Int = -1,
        targetY: Int = -1,
        taskLabel: String = "Following player's order"
    ): NpcGoalOverride? {
        val state = repo.getState(campaignId) ?: return null
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val goal = NpcGoalOverride(
            npcId = npcId,
            targetLocationId = targetLocationId,
            targetMapId = targetMapId,
            targetX = targetX,
            targetY = targetY,
            taskLabel = taskLabel,
            arrived = false
        )
        putGoalOverride(flagsObj, goal)
        repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))

        if (targetLocationId.isNotBlank()) {
            val npc = repo.getNpcs(campaignId).firstOrNull { it.id == npcId }
            val curLoc = npc?.lastSeenLocationId?.ifBlank { npc.homeLocationId }.orEmpty()
            if (curLoc != targetLocationId) {
                TieredMapEngine.requestNpcTravel(repo, campaignId, npcId, targetLocationId, elapsedMinutes = 0)
            }
        }
        return goal
    }

    /**
     * Exact half-second walk duration calculator (1 round = 6 seconds = 12 half-seconds).
     * At 30 ft speed: 30 ft normal = 12 half-seconds (6s); 60 ft Dash = 12 half-seconds (6s).
     */
    fun computeWalkElapsedHalfSeconds(distanceFeet: Int, speedFeetPerRound: Int, isDash: Boolean = false): Int {
        if (distanceFeet <= 0) return 0
        val effectiveSpeed = speedFeetPerRound.coerceAtLeast(5) * (if (isDash) 2 else 1)
        return ceil(distanceFeet * 12.0 / effectiveSpeed.toDouble()).toInt().coerceAtLeast(1)
    }

    /**
     * Unified walk duration calculator driven by [CharacterSheet.speed] (1 round = 6 seconds).
     * Halves elapsed time when [isDash] is active (free toggle, no stamina bar).
     */
    fun computeWalkElapsedSeconds(distanceFeet: Int, speedFeetPerRound: Int, isDash: Boolean = false): Int {
        if (distanceFeet <= 0) return 0
        return ceil(computeWalkElapsedHalfSeconds(distanceFeet, speedFeetPerRound, isDash) / 2.0).toInt().coerceAtLeast(1)
    }

    private fun pickAmbientWaypoint(
        token: MapNpcToken,
        roomMap: ActiveRoomMapState,
        activityState: NpcActivityState,
        tickBucket: Int
    ): Pair<GridPos, Boolean>? {
        val g = roomMap.grid
        val preferredCats = when (activityState) {
            NpcActivityState.WORKING -> setOf("bar_counter", "desk", "table", "weapon_rack", "market_stall", "bookshelf", "crate", "barrel")
            NpcActivityState.LEISURE -> setOf("table", "chair", "bar_counter", "hearth", "market_stall")
            else -> setOf("table", "chair", "hearth", "bookshelf", "desk", "market_stall", "crate")
        }
        val candidates = ArrayList<Pair<GridPos, Boolean>>()
        g.objects.filter { it.catalogId in preferredCats }.forEach { obj ->
            candidates.add(GridPos(obj.gridX, obj.gridY) to obj.blocksMovement)
        }
        // Spread deterministic open-floor waypoints across quadrants so rooms & streets feel alive
        val sampleCoords = listOf(
            GridPos((g.width / 4).coerceIn(1, (g.width - 2).coerceAtLeast(1)), (g.height / 4).coerceIn(1, (g.height - 2).coerceAtLeast(1))),
            GridPos((g.width * 3 / 4).coerceIn(1, (g.width - 2).coerceAtLeast(1)), (g.height / 4).coerceIn(1, (g.height - 2).coerceAtLeast(1))),
            GridPos((g.width / 2).coerceIn(1, (g.width - 2).coerceAtLeast(1)), (g.height / 2).coerceIn(1, (g.height - 2).coerceAtLeast(1))),
            GridPos((g.width / 4).coerceIn(1, (g.width - 2).coerceAtLeast(1)), (g.height * 3 / 4).coerceIn(1, (g.height - 2).coerceAtLeast(1))),
            GridPos((g.width * 3 / 4).coerceIn(1, (g.width - 2).coerceAtLeast(1)), (g.height * 3 / 4).coerceIn(1, (g.height - 2).coerceAtLeast(1)))
        )
        for (sp in sampleCoords) {
            if (g.isPassable(sp.x, sp.y)) {
                candidates.add(sp to false)
            }
        }
        if (candidates.isEmpty()) return null
        val baseIdx = kotlin.math.abs(token.npcId.hashCode() + tickBucket * 7) % candidates.size
        // Pick the first candidate not already right next to the NPC so they keep moving naturally
        for (offset in candidates.indices) {
            val cand = candidates[(baseIdx + offset) % candidates.size]
            val dist = BattleMap.chebyshevDistance(token.x, token.y, cand.first.x, cand.first.y)
            if (dist > 1) return cand
        }
        return candidates[baseIdx]
    }

    fun setNpcCurrentMapId(flagsObj: JSONObject, npcId: String, mapId: String) {
        val existing = getRoutineProfile(flagsObj, npcId) ?: NpcRoutineProfile(npcId = npcId)
        if (existing.currentMapId != mapId) {
            putRoutineProfile(flagsObj, existing.copy(currentMapId = mapId))
        }
    }

    /**
     * Finds the exact first-hop exit on [roomMap] along the shortest walkable exit graph
     * (`DOOR`, `DOOR_OPEN`, `STAIRS_UP`, `STAIRS_DOWN`) leading to [targetMapId].
     * Prevents NPCs from ever entering the wrong building or teleporting across rooms/floors.
     */
    suspend fun findNextHopExitTowardMap(
        campaignId: String,
        roomMap: ActiveRoomMapState,
        targetMapId: String,
        storyRepository: StoryRepository?
    ): MapExit? {
        if (targetMapId.isBlank() || targetMapId == roomMap.mapId) return null
        val walkableExits = roomMap.exits.filter {
            it.destMapId.isNotBlank() && it.kind != MapExitKind.WINDOW
        }
        walkableExits.firstOrNull { it.destMapId == targetMapId }?.let { return it }
        if (storyRepository == null || !storyRepository.hasRoomMapStorage) return null

        val allMaps = storyRepository.getRoomMapsForCampaign(campaignId)
            .mapNotNull { ActiveRoomMapState.fromEntity(it) }
            .associateBy { it.mapId }

        val visited = HashSet<String>().apply { add(roomMap.mapId) }
        val queue = ArrayDeque<Pair<String, MapExit>>()
        for (ex in walkableExits) {
            if (visited.add(ex.destMapId)) {
                queue.add(ex.destMapId to ex)
            }
        }
        while (queue.isNotEmpty()) {
            val (curId, firstHop) = queue.removeFirst()
            if (curId == targetMapId) return firstHop
            val curMap = allMaps[curId] ?: continue
            for (ex in curMap.exits) {
                if (ex.destMapId.isNotBlank() && ex.kind != MapExitKind.WINDOW && visited.add(ex.destMapId)) {
                    queue.add(ex.destMapId to firstHop)
                }
            }
        }
        return null
    }

    /**
     * Fast-forwards off-screen NPCs to their scheduled [NpcRoutineProfile] map after a large time skip
     * (e.g., short/long rest or overland travel), keeping every NPC on strictly one map at a time.
     */
    suspend fun fastForwardNpcMapLocationsOnTimeSkip(
        campaignId: String,
        storyRepository: StoryRepository
    ) {
        if (!storyRepository.hasRoomMapStorage) return
        val state = storyRepository.getState(campaignId) ?: return
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val allNpcs = storyRepository.getNpcs(campaignId).filter { it.status == "ALIVE" }
        if (allNpcs.isEmpty()) return

        val allMaps = storyRepository.getRoomMapsForCampaign(campaignId)
            .mapNotNull { ActiveRoomMapState.fromEntity(it) }
            .associateBy { it.mapId }
            .toMutableMap()
        if (allMaps.isEmpty()) return

        val activeConvNpcId = NestedFlagsCodec.getConversationState(flagsObj).activeNpcId
        val closedEp = if (EpisodeRunner.isClosedCircleActive(flagsObj)) NestedFlagsCodec.getActiveEpisode(flagsObj) else null
        val targetByNpcId = HashMap<String, Pair<String, Boolean>>()
        var flagsChanged = false
        for (npc in allNpcs) {
            if (npc.id == activeConvNpcId) continue
            if (closedEp != null && closedEp.isSlotBoundNpc(npc.id)) continue
            val prof = getRoutineProfile(flagsObj, npc.id) ?: continue
            val slots = TieredMapEngine.getNpcSchedule(flagsObj, npc.id)
            val goal = getGoalOverride(flagsObj, npc.id)
            val snap = evaluateNpcActivityAtMinute(npc.id, state.minuteOfDay, prof, slots, goal)
            val desiredMap = snap.targetMapId
            if (desiredMap.isNotBlank() && desiredMap in allMaps) {
                targetByNpcId[npc.id] = desiredMap to snap.isSleeping
                if (prof.currentMapId != desiredMap) {
                    putRoutineProfile(flagsObj, prof.copy(currentMapId = desiredMap))
                    flagsChanged = true
                }
            }
        }
        if (targetByNpcId.isEmpty()) return

        val npcById = allNpcs.associateBy { it.id }
        for ((mapId, mapState) in allMaps) {
            val kept = mapState.npcs.filter { tok ->
                val target = targetByNpcId[tok.npcId]
                target == null || target.first == mapId
            }.map { tok ->
                val target = targetByNpcId[tok.npcId]
                if (target != null) tok.copy(isSleeping = target.second) else tok
            }
            val arrivingEntities = targetByNpcId.entries
                .filter { (npcId, pair) -> pair.first == mapId && kept.none { it.npcId == npcId } }
                .mapNotNull { npcById[it.key] }
            val finalTokens = if (arrivingEntities.isNotEmpty()) {
                val combinedEntities = kept.mapNotNull { npcById[it.npcId] } + arrivingEntities
                syncNpcsOntoRoomGrid(mapState.grid, mapState.playerX, mapState.playerY, combinedEntities, kept)
                    .map { tok ->
                        val target = targetByNpcId[tok.npcId]
                        if (target != null) tok.copy(isSleeping = target.second) else tok
                    }
            } else kept

            if (finalTokens != mapState.npcs) {
                storyRepository.saveRoomMap(mapState.copy(npcs = finalTokens).toEntity())
            }
        }
        if (flagsChanged) {
            storyRepository.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))
        }
    }

    private fun pickExitTowardLocation(
        roomMap: ActiveRoomMapState,
        destLocationId: String,
        destMapId: String = ""
    ): MapExit? {
        if (destMapId.isNotBlank()) {
            roomMap.exits.firstOrNull { it.destMapId == destMapId }?.let { return it }
        }
        if (destLocationId.isNotBlank()) {
            roomMap.exits.firstOrNull { it.destLocationId == destLocationId && it.destLocationId != roomMap.locationId }?.let { return it }
        }
        return roomMap.exits.firstOrNull { it.kind == MapExitKind.DOOR || it.kind == MapExitKind.DOOR_OPEN }
            ?: roomMap.exits.firstOrNull()
    }

    /**
     * Steps non-conversation NPCs on the active room/town map along BFS paths toward their goal override,
     * scheduled building/room exit, Debug #2 heist staging post, or ambient local activity waypoint.
     * Any NPC matching [ConversationModeState.activeNpcId] stays strictly frozen.
     */
    suspend fun stepActiveMapNpcs(
        campaignId: String,
        roomMap: ActiveRoomMapState,
        storyRepository: StoryRepository,
        stepsPerNpc: Int = 3
    ): Pair<ActiveRoomMapState, List<ActorMoveAnimation>> {
        if (roomMap.npcs.isEmpty() || stepsPerNpc <= 0) return roomMap to emptyList()

        val state = storyRepository.getState(campaignId) ?: return roomMap to emptyList()
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val activeConvNpcId = NestedFlagsCodec.getConversationState(flagsObj).activeNpcId
        val closedEp = if (EpisodeRunner.isClosedCircleActive(flagsObj)) NestedFlagsCodec.getActiveEpisode(flagsObj) else null
        val npcEntitiesById = storyRepository.getNpcs(campaignId).associateBy { it.id }

        val subSecs = flagsObj.optInt(FLAG_SUB_MINUTE_SECONDS, 0)
        val tickBucket = (state.minuteOfDay * 60 + subSecs) / 12

        val occupied = HashSet<GridPos>().apply {
            add(GridPos(roomMap.playerX, roomMap.playerY))
            roomMap.npcs.forEach { add(GridPos(it.x, it.y)) }
        }
        val animations = ArrayList<ActorMoveAnimation>()
        val updatedTokens = ArrayList<MapNpcToken>(roomMap.npcs.size)
        var flagsModified = false

        for (token in roomMap.npcs) {
            if (token.npcId == activeConvNpcId || (closedEp != null && closedEp.isSlotBoundNpc(token.npcId))) {
                updatedTokens.add(token)
                continue
            }

            val entity = npcEntitiesById[token.npcId]
            val goal = getGoalOverride(flagsObj, token.npcId)
            val profile = getRoutineProfile(flagsObj, token.npcId)
            val slots = TieredMapEngine.getNpcSchedule(flagsObj, token.npcId)
            val hasGoal = goal != null && !goal.arrived && goal.targetX >= 0 && goal.targetY >= 0 &&
                (goal.targetMapId.isBlank() || goal.targetMapId == roomMap.mapId)

            val snap = evaluateNpcActivityAtMinute(token.npcId, state.minuteOfDay, profile, slots, goal)
            val blockerSet = occupied - GridPos(token.x, token.y)

            val wantsMapTransfer = snap.targetMapId.isNotBlank() && snap.targetMapId != roomMap.mapId
            val wantsLocTransfer = !wantsMapTransfer && snap.targetLocationId.isNotBlank() && snap.targetLocationId != roomMap.locationId

            var exitForTransfer: MapExit? = null
            var transferDestLocationId = ""
            var transferDestMapId = ""

            val desiredTarget: Pair<GridPos, Boolean>? = when {
                hasGoal -> GridPos(goal!!.targetX, goal.targetY) to false
                snap.isSleeping && !wantsMapTransfer && !wantsLocTransfer -> {
                    val bed = roomMap.grid.objects.firstOrNull { it.catalogId == "bed" }
                    bed?.let { GridPos(it.gridX, it.gridY) to true }
                }
                wantsMapTransfer -> {
                    val ex = findNextHopExitTowardMap(campaignId, roomMap, snap.targetMapId, storyRepository)
                    if (ex != null) {
                        exitForTransfer = ex
                        transferDestMapId = ex.destMapId
                        GridPos(ex.x, ex.y) to false
                    } else null
                }
                wantsLocTransfer -> {
                    val ex = pickExitTowardLocation(roomMap, snap.targetLocationId)
                    if (ex != null) {
                        exitForTransfer = ex
                        transferDestLocationId = snap.targetLocationId
                        GridPos(ex.x, ex.y) to false
                    } else null
                }
                else -> pickAmbientWaypoint(token, roomMap, snap.activityState, tickBucket)
            }

            if (desiredTarget == null) {
                updatedTokens.add(token.copy(isSleeping = snap.isSleeping))
                continue
            }

            val (targetPos, stopAdj) = desiredTarget
            val steps = BattleMap.moveTowardsSteps(
                grid = roomMap.grid,
                startX = token.x,
                startY = token.y,
                targetX = targetPos.x,
                targetY = targetPos.y,
                maxSpaces = stepsPerNpc,
                blocked = blockerSet,
                stopAdjacent = stopAdj
            )

            val finalPos = steps.lastOrNull() ?: GridPos(token.x, token.y)
            if (steps.isNotEmpty()) {
                occupied.remove(GridPos(token.x, token.y))
                occupied.add(finalPos)
                animations.add(ActorMoveAnimation(token.npcId, steps))
            }

            // Complete doorway transfer if NPC reached their exit door!
            if (exitForTransfer != null &&
                BattleMap.chebyshevDistance(finalPos.x, finalPos.y, exitForTransfer.x, exitForTransfer.y) <= 1
            ) {
                occupied.remove(finalPos)
                if (transferDestLocationId.isNotBlank() && entity != null) {
                    storyRepository.saveNpc(entity.copy(lastSeenLocationId = transferDestLocationId))
                }
                if (storyRepository.hasRoomMapStorage && transferDestMapId.isNotBlank()) {
                    setNpcCurrentMapId(flagsObj, token.npcId, transferDestMapId)
                    flagsModified = true
                    val destEntity = storyRepository.getRoomMap(transferDestMapId)
                    val destState = destEntity?.let { ActiveRoomMapState.fromEntity(it) }
                    if (destState != null && destState.npcs.none { it.npcId == token.npcId } && entity != null) {
                        val destOccupied = HashSet<GridPos>().apply {
                            add(GridPos(destState.playerX, destState.playerY))
                            destState.npcs.forEach { add(GridPos(it.x, it.y)) }
                        }
                        val preferredLanding = GridPos(exitForTransfer.destX, exitForTransfer.destY)
                        val spawn = if (preferredLanding.x in 0 until destState.grid.width &&
                            preferredLanding.y in 0 until destState.grid.height &&
                            destState.grid.isPassable(preferredLanding.x, preferredLanding.y) &&
                            preferredLanding !in destOccupied
                        ) {
                            preferredLanding
                        } else {
                            BattleMap.pickSpawnPosition(destState.grid, destState.npcs.size, destOccupied)
                        }
                        val sleepInDest = snap.isSleeping && transferDestMapId == snap.targetMapId
                        val movedToken = token.copy(x = spawn.x, y = spawn.y, isSleeping = sleepInDest)
                        storyRepository.saveRoomMap(destState.copy(npcs = destState.npcs + movedToken).toEntity())
                    }
                }
                continue // NPC exited this room!
            }

            if (hasGoal && finalPos == targetPos) {
                putGoalOverride(flagsObj, goal!!.copy(arrived = true))
                flagsModified = true
            }

            val nowSleeping = if (hasGoal) false else if (snap.isSleeping && !wantsMapTransfer && !wantsLocTransfer) {
                BattleMap.chebyshevDistance(finalPos.x, finalPos.y, targetPos.x, targetPos.y) <= 1 || steps.isEmpty()
            } else false

            updatedTokens.add(token.copy(x = finalPos.x, y = finalPos.y, isSleeping = nowSleeping))
        }

        if (flagsModified) {
            storyRepository.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))
        }
        return roomMap.copy(npcs = updatedTokens) to animations
    }

    /**
     * Advances world time strictly on explicit player actions using half-second precision
     * (30 ft normal = 6s = 12 half-seconds; 60 ft Dash = 6s = 12 half-seconds; 1 action = 6s).
     * Works for both open-world campaigns and Debug One-Shots.
     */
    suspend fun advanceWorldTimeByHalfSeconds(
        repo: StoryRepository,
        campaignId: String,
        deltaHalfSeconds: Int,
        activeMapId: String? = null
    ): WorldTickResult {
        if (deltaHalfSeconds <= 0) return WorldTickResult(0, 0, emptyList(), null)

        var wholeSecondsAdded = 0
        var wholeMinutes = 0

        // Atomically accumulate sub-minute half-seconds inside StoryRepository's per-campaign Mutex
        repo.updateStateFlags(campaignId) { stNow, flNow ->
            val prevHalf = if (flNow.has(FLAG_SUB_MINUTE_HALF_SECONDS)) {
                flNow.optInt(FLAG_SUB_MINUTE_HALF_SECONDS, 0).coerceAtLeast(0)
            } else {
                flNow.optInt(FLAG_SUB_MINUTE_SECONDS, 0).coerceAtLeast(0) * 2
            }
            val totalHalf = prevHalf + deltaHalfSeconds
            wholeSecondsAdded = (totalHalf / 2) - (prevHalf / 2)
            wholeMinutes = totalHalf / 120
            val remHalf = totalHalf % 120
            val remSecs = remHalf / 2

            flNow.put(FLAG_SUB_MINUTE_HALF_SECONDS, remHalf)
            flNow.put(FLAG_SUB_MINUTE_SECONDS, remSecs)
            stNow
        }

        // Single unified clock path: advance whole minutes strictly through StoryRepository.advanceTime
        // so scheduled events, timed counters, and NPC routines stay in deterministic chronological order.
        var timeAdvanceRes: TimeAdvanceResult? = null
        if (wholeMinutes > 0) {
            timeAdvanceRes = repo.advanceTime(
                campaignId = campaignId,
                reason = "walk_tick",
                minutesOverride = wholeMinutes,
                allowInterruptions = true
            )
            if (wholeMinutes >= 15 && repo.hasRoomMapStorage) {
                fastForwardNpcMapLocationsOnTimeSkip(campaignId, repo)
            }
        }

        var updatedMap: ActiveRoomMapState? = null
        var anims: List<ActorMoveAnimation> = emptyList()
        if (repo.hasRoomMapStorage && !activeMapId.isNullOrBlank()) {
            val mapEntity = repo.getRoomMap(activeMapId)
            val loaded = mapEntity?.let { ActiveRoomMapState.fromEntity(it) }
            if (loaded != null) {
                val stepsBudget = (deltaHalfSeconds / 12).coerceIn(1, 6)
                val (stepped, moveAnims) = stepActiveMapNpcs(
                    campaignId = campaignId,
                    roomMap = loaded,
                    storyRepository = repo,
                    stepsPerNpc = stepsBudget
                )
                updatedMap = stepped
                anims = moveAnims
                if (stepped != loaded) {
                    repo.saveRoomMap(stepped.toEntity())
                }
            }
        }

        return WorldTickResult(
            secondsAdded = wholeSecondsAdded,
            minutesAdvanced = timeAdvanceRes?.deltaMinutes ?: wholeMinutes,
            npcMoveAnimations = anims,
            updatedRoomMap = updatedMap,
            timeAdvance = timeAdvanceRes
        )
    }

    /**
     * Advances world time strictly on explicit player actions: accumulates sub-minute seconds,
     * ticks whole minutes onto the campaign clock (advancing TieredMapEngine transit/schedules),
     * and steps NPCs on [activeMapId] via single BFS paths.
     */
    suspend fun advanceWorldTimeBySeconds(
        repo: StoryRepository,
        campaignId: String,
        deltaSeconds: Int,
        activeMapId: String? = null
    ): WorldTickResult {
        if (deltaSeconds <= 0) return WorldTickResult(0, 0, emptyList(), null)
        return advanceWorldTimeByHalfSeconds(
            repo = repo,
            campaignId = campaignId,
            deltaHalfSeconds = deltaSeconds * 2,
            activeMapId = activeMapId
        )
    }
}
