package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject
import java.util.PriorityQueue
import kotlin.random.Random

enum class MapTier {
    WORLD,
    LOCATION,
    DUNGEON
}

data class TieredMapNode(
    val id: String,
    val name: String,
    val description: String,
    val visited: Boolean,
    val current: Boolean,
    val reachableFromCurrent: Boolean,
    val travelMinutesFromCurrent: Int = 0,
    val npcNames: List<String> = emptyList(),
    val poiNames: List<String> = emptyList(),
    val hasActiveQuest: Boolean = false,
    val isObjectiveRoom: Boolean = false
)

data class TieredMapEdge(
    val fromId: String,
    val toId: String,
    val travelMinutes: Int,
    val locked: Boolean = false
)

data class TieredMapGraph(
    val tier: MapTier,
    val title: String,
    val subtitle: String = "",
    val currentLocationId: String = "",
    val nodes: List<TieredMapNode> = emptyList(),
    val edges: List<TieredMapEdge> = emptyList()
)

data class TieredMapSnapshot(
    val defaultTier: MapTier = MapTier.WORLD,
    val worldMap: TieredMapGraph = TieredMapGraph(MapTier.WORLD, "World Map"),
    val locationMap: TieredMapGraph? = null,
    val dungeonMap: TieredMapGraph? = null
)

data class RoadEncounterResult(
    val triggered: Boolean = false,
    val enemyName: String = "",
    val enemyCount: Int = 0,
    val description: String = ""
)

data class TravelOutcome(
    val moved: Boolean = false,
    val fromName: String = "",
    val toName: String = "",
    val travelMinutes: Int = 0,
    val roadEncounter: RoadEncounterResult = RoadEncounterResult(),
    val message: String = ""
)

data class TravelPath(
    val nodeIds: List<String>,
    val edgeMinutes: List<Int>,
    val totalMinutes: Int
)

data class NpcTransitState(
    val npcId: String,
    val destinationId: String,
    val remainingRoute: List<String>, // Ordered node IDs still ahead (first is next hop)
    val remainingEdgeMinutes: Int     // Minutes remaining to reach remainingRoute.first()
)

data class NpcTravelOutcome(
    val moved: Boolean = false,
    val arrived: Boolean = false,
    val inTransit: Boolean = false,
    val currentLocationId: String = "",
    val destinationId: String = "",
    val remainingMinutes: Int = 0,
    val message: String = ""
)

data class NpcScheduleSlot(
    val startMinuteOfDay: Int, // 0..1439 (e.g. 480 = 08:00)
    val endMinuteOfDay: Int,   // 0..1439; wraps midnight if end < start (e.g. 1260..300 = 21:00..05:00)
    val locationId: String,
    val activity: String = ""
) {
    fun containsMinute(minuteOfDay: Int): Boolean {
        val m = ((minuteOfDay % 1440) + 1440) % 1440
        return if (startMinuteOfDay <= endMinuteOfDay) {
            m in startMinuteOfDay until endMinuteOfDay
        } else {
            m >= startMinuteOfDay || m < endMinuteOfDay
        }
    }
}

object TieredMapEngine {

    private const val FLAG_NPC_TRANSIT = "npcTransit"
    private const val FLAG_NPC_SCHEDULES = "npcSchedules"
    private const val FLAG_NPC_PINS = "npcLocationPins"

    /**
     * Dijkstra shortest path over unlocked, non-hidden [LocationEdgeEntity] edges.
     * Both player and NPC travel MUST traverse this graph — zero teleportation.
     */
    fun findShortestUnlockedPath(
        fromId: String,
        toId: String,
        edges: List<LocationEdgeEntity>
    ): TravelPath? {
        if (fromId.isBlank() || toId.isBlank()) return null
        if (fromId == toId) return TravelPath(listOf(fromId), emptyList(), 0)

        val adj = mutableMapOf<String, MutableList<Pair<String, Int>>>()
        for (e in edges) {
            if (e.locked || e.hidden) continue
            val cost = e.travelMinutes.coerceAtLeast(1)
            adj.getOrPut(e.fromId) { mutableListOf() }.add(e.toId to cost)
            adj.getOrPut(e.toId) { mutableListOf() }.add(e.fromId to cost)
        }

        val dist = mutableMapOf<String, Int>().apply { put(fromId, 0) }
        val prevNode = mutableMapOf<String, String>()
        val prevEdgeCost = mutableMapOf<String, Int>()
        val pq = PriorityQueue<Pair<String, Int>>(compareBy { it.second })
        pq.add(fromId to 0)

        while (pq.isNotEmpty()) {
            val (u, d) = pq.poll() ?: break
            if (d > (dist[u] ?: Int.MAX_VALUE)) continue
            if (u == toId) break
            for ((v, w) in adj[u].orEmpty()) {
                val nd = d + w
                if (nd < (dist[v] ?: Int.MAX_VALUE)) {
                    dist[v] = nd
                    prevNode[v] = u
                    prevEdgeCost[v] = w
                    pq.add(v to nd)
                }
            }
        }

        val total = dist[toId] ?: return null
        val nodes = mutableListOf<String>()
        val costs = mutableListOf<Int>()
        var cur = toId
        while (cur != fromId) {
            nodes.add(cur)
            costs.add(prevEdgeCost[cur] ?: 1)
            cur = prevNode[cur] ?: return null
        }
        nodes.add(fromId)
        nodes.reverse()
        costs.reverse()
        return TravelPath(nodeIds = nodes, edgeMinutes = costs, totalMinutes = total)
    }

    fun isNpcInTransit(flagsObj: JSONObject, npcId: String): Boolean {
        if (npcId.isBlank()) return false
        return runCatching { readTransitMap(flagsObj)[npcId]?.remainingRoute?.isNotEmpty() == true }.getOrDefault(false)
    }

    private fun readTransitMap(flagsObj: JSONObject): MutableMap<String, NpcTransitState> {
        val result = mutableMapOf<String, NpcTransitState>()
        val obj = flagsObj.optJSONObject(FLAG_NPC_TRANSIT) ?: return result
        val keys = obj.keys()
        while (keys.hasNext()) {
            val npcId = keys.next()
            val entry = obj.optJSONObject(npcId) ?: continue
            val dest = entry.optString("destinationId").trim()
            val remMin = entry.optInt("remainingEdgeMinutes", 0)
            val routeArr = entry.optJSONArray("remainingRoute")
            val route = mutableListOf<String>()
            if (routeArr != null) {
                for (i in 0 until routeArr.length()) {
                    val nid = routeArr.optString(i).trim()
                    if (nid.isNotBlank()) route.add(nid)
                }
            }
            if (dest.isNotBlank() && route.isNotEmpty()) {
                result[npcId] = NpcTransitState(npcId, dest, route, remMin.coerceAtLeast(1))
            }
        }
        return result
    }

    private fun writeTransitMap(flagsObj: JSONObject, map: Map<String, NpcTransitState>) {
        if (map.isEmpty()) {
            flagsObj.remove(FLAG_NPC_TRANSIT)
            return
        }
        val obj = JSONObject()
        for ((npcId, t) in map) {
            obj.put(
                npcId,
                JSONObject()
                    .put("destinationId", t.destinationId)
                    .put("remainingRoute", JSONArray(t.remainingRoute))
                    .put("remainingEdgeMinutes", t.remainingEdgeMinutes)
            )
        }
        flagsObj.put(FLAG_NPC_TRANSIT, obj)
    }

    /**
     * App-side NPC movement validator. The LLM may propose that an NPC moves toward [destinationLocationId],
     * but the app strictly validates unlocked [LocationEdgeEntity] connectivity and enforces [elapsedMinutes].
     * - Unconnected or locked destination -> REJECTED (no teleportation).
     * - Insufficient [elapsedMinutes] -> advances along intermediate edges as far as time permits and queues
     *   the remaining journey in [StoryStateEntity.flags] so future [StoryRepository.advanceTime] calls complete it.
     */
    suspend fun requestNpcTravel(
        repo: StoryRepository,
        campaignId: String,
        npcId: String,
        destinationLocationId: String,
        elapsedMinutes: Int = 0
    ): NpcTravelOutcome {
        val dao = repo
        val state = dao.getState(campaignId) ?: return NpcTravelOutcome(message = "Campaign state missing.")
        val flagsGuard = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        if (EpisodeRunner.isClosedCircleActive(flagsGuard)) {
            val npcNow = dao.getNpcs(campaignId).firstOrNull { it.id == npcId }
            val stayLoc = npcNow?.lastSeenLocationId?.ifBlank { npcNow.homeLocationId }.orEmpty()
            return NpcTravelOutcome(currentLocationId = stayLoc, destinationId = stayLoc)
        }
        val npc = dao.getNpcs(campaignId).firstOrNull { it.id == npcId }
            ?: return NpcTravelOutcome(message = "NPC not found.")
        if (npc.status != "ALIVE") {
            return NpcTravelOutcome(
                currentLocationId = npc.lastSeenLocationId.ifBlank { npc.homeLocationId },
                destinationId = destinationLocationId,
                message = "${npc.name} cannot travel (status=${npc.status})."
            )
        }

        val originId = npc.lastSeenLocationId.ifBlank { npc.homeLocationId }
        if (originId == destinationLocationId) {
            return NpcTravelOutcome(
                moved = false,
                arrived = true,
                inTransit = false,
                currentLocationId = originId,
                destinationId = destinationLocationId,
                remainingMinutes = 0,
                message = "${npc.name} is already at destination."
            )
        }

        val edges = dao.getEdges(campaignId)
        val path = findShortestUnlockedPath(originId, destinationLocationId, edges)
            ?: return NpcTravelOutcome(
                moved = false,
                arrived = false,
                inTransit = false,
                currentLocationId = originId,
                destinationId = destinationLocationId,
                message = "Blocked: no unlocked path for ${npc.name} from $originId to $destinationLocationId."
            )

        var budget = elapsedMinutes.coerceAtLeast(0)
        var currentLoc = originId
        var hopIndex = 0
        while (hopIndex < path.edgeMinutes.size && budget >= path.edgeMinutes[hopIndex]) {
            budget -= path.edgeMinutes[hopIndex]
            currentLoc = path.nodeIds[hopIndex + 1]
            hopIndex++
        }

        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val transitMap = readTransitMap(flagsObj)

        val arrived = currentLoc == destinationLocationId
        if (arrived) {
            transitMap.remove(npcId)
        } else {
            val remainingRoute = path.nodeIds.subList(hopIndex + 1, path.nodeIds.size)
            val remainingFirstEdge = (path.edgeMinutes[hopIndex] - budget).coerceAtLeast(1)
            transitMap[npcId] = NpcTransitState(
                npcId = npcId,
                destinationId = destinationLocationId,
                remainingRoute = remainingRoute,
                remainingEdgeMinutes = remainingFirstEdge
            )
        }

        val moved = currentLoc != originId
        if (moved) {
            dao.saveNpc(npc.copy(lastSeenLocationId = currentLoc, lastSeenDay = state.day))
        }
        writeTransitMap(flagsObj, transitMap)
        repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))

        val remainingTotal = if (arrived) 0 else {
            val firstRem = (path.edgeMinutes[hopIndex] - budget).coerceAtLeast(1)
            val tail = if (hopIndex + 1 < path.edgeMinutes.size) path.edgeMinutes.subList(hopIndex + 1, path.edgeMinutes.size).sum() else 0
            firstRem + tail
        }

        return NpcTravelOutcome(
            moved = moved,
            arrived = arrived,
            inTransit = !arrived,
            currentLocationId = currentLoc,
            destinationId = destinationLocationId,
            remainingMinutes = remainingTotal,
            message = if (arrived) {
                "${npc.name} traveled to $destinationLocationId (${path.totalMinutes}m)."
            } else {
                "${npc.name} is in transit toward $destinationLocationId (${remainingTotal}m remaining)."
            }
        )
    }

    /**
     * Advances all in-transit NPCs along their queued [LocationEdgeEntity] routes by [deltaMinutes].
     * Called automatically by [StoryRepository.advanceTime].
     */
    suspend fun advanceInTransitNpcs(
        repo: StoryRepository,
        campaignId: String,
        deltaMinutes: Int
    ): List<NpcTravelOutcome> {
        if (deltaMinutes <= 0) return emptyList()
        val dao = repo
        val state = dao.getState(campaignId) ?: return emptyList()
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        if (EpisodeRunner.isClosedCircleActive(flagsObj)) return emptyList()
        val transitMap = readTransitMap(flagsObj)
        if (transitMap.isEmpty()) return emptyList()

        val npcsById = dao.getNpcs(campaignId).associateBy { it.id }
        val edges = dao.getEdges(campaignId)
        val outcomes = mutableListOf<NpcTravelOutcome>()
        val updatedMap = mutableMapOf<String, NpcTransitState>()

        for ((npcId, transit) in transitMap) {
            val npc = npcsById[npcId] ?: continue
            if (npc.status != "ALIVE") continue

            var currentLoc = npc.lastSeenLocationId.ifBlank { npc.homeLocationId }
            val startLoc = currentLoc
            var budget = deltaMinutes
            val route = transit.remainingRoute.toMutableList()
            var remOnNextHop = transit.remainingEdgeMinutes

            var blocked = false
            while (route.isNotEmpty() && budget > 0) {
                val nextNode = route.first()
                // Verify edge is still unlocked
                val edge = edges.firstOrNull {
                    !it.locked && !it.hidden &&
                        ((it.fromId == currentLoc && it.toId == nextNode) || (it.toId == currentLoc && it.fromId == nextNode))
                }
                if (edge == null) {
                    blocked = true
                    break
                }
                if (budget >= remOnNextHop) {
                    budget -= remOnNextHop
                    currentLoc = nextNode
                    route.removeAt(0)
                    if (route.isNotEmpty()) {
                        val following = route.first()
                        val nextEdge = edges.firstOrNull {
                            !it.locked && !it.hidden &&
                                ((it.fromId == currentLoc && it.toId == following) || (it.toId == currentLoc && it.fromId == following))
                        }
                        if (nextEdge == null) {
                            blocked = true
                            break
                        }
                        remOnNextHop = nextEdge.travelMinutes.coerceAtLeast(1)
                    } else {
                        remOnNextHop = 0
                    }
                } else {
                    remOnNextHop -= budget
                    budget = 0
                }
            }

            val moved = currentLoc != startLoc
            if (moved) {
                dao.saveNpc(npc.copy(lastSeenLocationId = currentLoc, lastSeenDay = state.day))
            }

            val arrived = !blocked && route.isEmpty() && currentLoc == transit.destinationId
            if (!arrived && !blocked && route.isNotEmpty()) {
                updatedMap[npcId] = transit.copy(
                    remainingRoute = route,
                    remainingEdgeMinutes = remOnNextHop.coerceAtLeast(1)
                )
            }

            outcomes.add(
                NpcTravelOutcome(
                    moved = moved,
                    arrived = arrived,
                    inTransit = !arrived && !blocked && route.isNotEmpty(),
                    currentLocationId = currentLoc,
                    destinationId = transit.destinationId,
                    remainingMinutes = if (arrived || blocked) 0 else remOnNextHop,
                    message = when {
                        arrived -> "${npc.name} arrived at ${transit.destinationId}."
                        blocked -> "${npc.name}'s route was blocked at $currentLoc."
                        else -> "${npc.name} continues toward ${transit.destinationId}."
                    }
                )
            )
        }

        writeTransitMap(flagsObj, updatedMap)
        val freshState = dao.getState(campaignId) ?: state
        repo.saveStateLocked(campaignId, freshState.copy(flags = flagsObj.toString()))
        return outcomes
    }

    /**
     * Saves an open-world daily routine for [npcId] into [flagsObj] (no schema change).
     * NPCs with a schedule will automatically travel along unlocked [LocationEdgeEntity] edges
     * as in-game time advances, unless pinned or currently in conversation with the player.
     */
    fun putNpcSchedule(flagsObj: JSONObject, npcId: String, slots: List<NpcScheduleSlot>) {
        val all = flagsObj.optJSONObject(FLAG_NPC_SCHEDULES) ?: JSONObject()
        val arr = JSONArray()
        for (s in slots) {
            arr.put(
                JSONObject()
                    .put("start", s.startMinuteOfDay)
                    .put("end", s.endMinuteOfDay)
                    .put("locationId", s.locationId)
                    .put("activity", s.activity)
            )
        }
        all.put(npcId, arr)
        flagsObj.put(FLAG_NPC_SCHEDULES, all)
    }

    fun getNpcSchedule(flagsObj: JSONObject, npcId: String): List<NpcScheduleSlot> {
        val all = flagsObj.optJSONObject(FLAG_NPC_SCHEDULES) ?: return emptyList()
        val arr = all.optJSONArray(npcId) ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val loc = o.optString("locationId").trim()
            if (loc.isBlank()) null
            else NpcScheduleSlot(
                startMinuteOfDay = o.optInt("start", 0),
                endMinuteOfDay = o.optInt("end", 1440),
                locationId = loc,
                activity = o.optString("activity").trim()
            )
        }
    }

    /**
     * Temporarily pins [npcId] to their current location (e.g. while studying, guarding, or overseeing a task)
     * until [unpinNpc] is called.
     */
    suspend fun pinNpcToCurrentLocation(repo: StoryRepository, campaignId: String, npcId: String, reason: String = "") {
        val dao = repo
        val state = dao.getState(campaignId) ?: return
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val pins = flagsObj.optJSONObject(FLAG_NPC_PINS) ?: JSONObject()
        pins.put(npcId, reason.ifBlank { "pinned" })
        flagsObj.put(FLAG_NPC_PINS, pins)
        repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))
    }

    suspend fun unpinNpc(repo: StoryRepository, campaignId: String, npcId: String) {
        val dao = repo
        val state = dao.getState(campaignId) ?: return
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val pins = flagsObj.optJSONObject(FLAG_NPC_PINS) ?: return
        pins.remove(npcId)
        flagsObj.put(FLAG_NPC_PINS, pins)
        repo.saveStateLocked(campaignId, state.copy(flags = flagsObj.toString()))
    }

    /**
     * Evaluates open-world NPC schedules at the current [StoryStateEntity.minuteOfDay].
     * Any unpinned living NPC not in active conversation with the player whose scheduled destination
     * differs from their current location begins traveling along unlocked graph edges via [requestNpcTravel].
     */
    suspend fun evaluateNpcSchedules(
        repo: StoryRepository,
        campaignId: String,
        elapsedMinutesForNewTrips: Int = 0
    ): List<NpcTravelOutcome> {
        val dao = repo
        val state = dao.getState(campaignId) ?: return emptyList()
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        if (EpisodeRunner.isClosedCircleActive(flagsObj)) return emptyList()
        val schedObj = flagsObj.optJSONObject(FLAG_NPC_SCHEDULES) ?: return emptyList()
        val pinsObj = flagsObj.optJSONObject(FLAG_NPC_PINS) ?: JSONObject()
        val transitMap = readTransitMap(flagsObj)
        val activeConvNpcId = NestedFlagsCodec.getConversationState(flagsObj).activeNpcId

        val livingNpcs = dao.getNpcs(campaignId).filter { it.status == "ALIVE" }
        val outcomes = mutableListOf<NpcTravelOutcome>()

        for (npc in livingNpcs) {
            if (!schedObj.has(npc.id)) continue
            if (pinsObj.has(npc.id)) continue
            if (npc.id == activeConvNpcId) continue

            val slots = getNpcSchedule(flagsObj, npc.id)
            val targetSlot = slots.firstOrNull { it.containsMinute(state.minuteOfDay) } ?: continue
            val currentLoc = npc.lastSeenLocationId.ifBlank { npc.homeLocationId }
            if (currentLoc == targetSlot.locationId) continue
            if (transitMap[npc.id]?.destinationId == targetSlot.locationId) continue

            // Start edge-by-edge travel (never teleports; consumes elapsedMinutesForNewTrips along real edges)
            val outcome = requestNpcTravel(
                repo = repo,
                campaignId = campaignId,
                npcId = npc.id,
                destinationLocationId = targetSlot.locationId,
                elapsedMinutes = elapsedMinutesForNewTrips
            )
            outcomes.add(outcome)
        }
        return outcomes
    }

    suspend fun buildSnapshot(campaignId: String, dao: StoryRepository): TieredMapSnapshot {
        val state = dao.getState(campaignId) ?: return TieredMapSnapshot()
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val activeCrawl = NestedFlagsCodec.getActiveCrawl(flagsObj)
        val locations = dao.getLocations(campaignId)
        val edges = dao.getEdges(campaignId)
        val npcs = dao.getNpcs(campaignId).filter { it.status == "ALIVE" }
        val activeQuests = dao.getQuests(campaignId).filter { it.status == "ACTIVE" }
        val allSteps = dao.getQuestSteps(campaignId)

        val questTargetLocIds = activeQuests.mapNotNull { q ->
            val activeStep = allSteps.filter { it.questId == q.id }.sortedBy { it.idx }
                .firstOrNull { it.status == "ACTIVE" || it.status == "PENDING" }
            activeStep?.triggerRef?.takeIf { ref -> locations.any { it.id == ref } }
                ?: q.targetLocationId.takeIf { it.isNotBlank() }
        }.toSet()

        val curLocId = state.currentLocationId
        val curLoc = locations.firstOrNull { it.id == curLocId } ?: locations.firstOrNull()

        val directTravelMinutes = mutableMapOf<String, Int>()
        for (e in edges) {
            if (e.locked || e.hidden) continue
            if (e.fromId == curLocId) directTravelMinutes[e.toId] = e.travelMinutes
            if (e.toId == curLocId) directTravelMinutes[e.fromId] = e.travelMinutes
        }

        // 1. Tier 3: World Map (top-level locations with parentId == "")
        val worldLocs = locations.filter { it.parentId.isBlank() }
        val worldLocIds = worldLocs.map { it.id }.toSet()
        val activeSettlementId = when {
            activeCrawl != null -> activeCrawl.returnLocationId.let { retId ->
                locations.firstOrNull { it.id == retId }?.parentId?.ifBlank { retId } ?: retId
            }
            curLoc != null && curLoc.parentId.isNotBlank() -> curLoc.parentId
            curLoc != null && locations.any { it.parentId == curLoc.id } -> curLoc.id
            else -> ""
        }

        val worldNodes = worldLocs.map { loc ->
            val childIds = locations.filter { it.parentId == loc.id }.map { it.id }.toSet()
            val isHere = loc.id == curLocId || curLocId in childIds
            val reachable = !isHere && (loc.id in directTravelMinutes || (curLoc?.parentId?.isNotBlank() == true && loc.id in directTravelMinutes))
            val locNpcs = npcs.filter { it.lastSeenLocationId == loc.id || it.lastSeenLocationId in childIds }.map { it.name }
            TieredMapNode(
                id = loc.id,
                name = loc.name,
                description = loc.region,
                visited = loc.visited || isHere,
                current = isHere,
                reachableFromCurrent = reachable || (curLoc?.parentId == loc.id && !isHere),
                travelMinutesFromCurrent = directTravelMinutes[loc.id] ?: 45,
                npcNames = locNpcs,
                hasActiveQuest = loc.id in questTargetLocIds || childIds.any { it in questTargetLocIds }
            )
        }
        val worldEdges = edges.filter { it.fromId in worldLocIds && it.toId in worldLocIds && !it.hidden }
            .distinctBy { listOf(it.fromId, it.toId).sorted().joinToString("|") }
            .map { TieredMapEdge(it.fromId, it.toId, it.travelMinutes, it.locked) }
        val worldGraph = TieredMapGraph(
            tier = MapTier.WORLD,
            title = "World Map",
            subtitle = "Overland roads carry encounter risk",
            currentLocationId = curLocId,
            nodes = worldNodes,
            edges = worldEdges
        )

        // 2. Tier 2: Location / Settlement Map (children of activeSettlementId)
        val settlementLoc = locations.firstOrNull { it.id == activeSettlementId }
        val childLocs = if (activeSettlementId.isNotBlank()) {
            locations.filter { it.parentId == activeSettlementId && (activeCrawl == null || it.id !in activeCrawl.roomIds) }
        } else emptyList()

        val locationGraph = if (settlementLoc != null && childLocs.isNotEmpty()) {
            val childIdSet = childLocs.map { it.id }.toSet()
            val locNodes = childLocs.map { loc ->
                val isHere = loc.id == curLocId
                val nodeNpcs = npcs.filter { it.lastSeenLocationId == loc.id || (it.lastSeenLocationId.isBlank() && it.homeLocationId == loc.id) }
                    .map { it.name }
                val pois = ClueTracker.extractPointsOfInterest("Points of interest: ${loc.pointsOfInterest}")
                val pathToLoc = findShortestUnlockedPath(curLocId, loc.id, edges)
                TieredMapNode(
                    id = loc.id,
                    name = loc.name,
                    description = loc.region,
                    visited = loc.visited || isHere,
                    current = isHere,
                    reachableFromCurrent = !isHere && pathToLoc != null,
                    travelMinutesFromCurrent = pathToLoc?.totalMinutes ?: directTravelMinutes[loc.id] ?: 0,
                    npcNames = nodeNpcs,
                    poiNames = pois,
                    hasActiveQuest = loc.id in questTargetLocIds
                )
            }
            val locEdges = edges.filter { it.fromId in childIdSet && it.toId in childIdSet && !it.hidden }
                .distinctBy { listOf(it.fromId, it.toId).sorted().joinToString("|") }
                .map { TieredMapEdge(it.fromId, it.toId, it.travelMinutes, it.locked) }
            TieredMapGraph(
                tier = MapTier.LOCATION,
                title = "${settlementLoc.name} Map",
                subtitle = "Safe settlement — 5–10m walk, no road encounters",
                currentLocationId = curLocId,
                nodes = locNodes,
                edges = locEdges
            )
        } else null

        // 3. Tier 1: Dungeon Crawl Fog-of-War Floorplan
        val dungeonGraph = if (activeCrawl != null) {
            val roomSet = activeCrawl.roomIds.toSet()
            val roomLocs = activeCrawl.roomIds.mapNotNull { id -> locations.firstOrNull { it.id == id } }
            val dungeonNodes = roomLocs.map { room ->
                val isHere = room.id == curLocId
                val isVisited = room.visited || isHere
                val isAdjacent = room.id in directTravelMinutes
                val displayName = if (isVisited || isAdjacent) room.name else "Unexplored Room (?)"
                val displayDesc = if (isVisited) room.region else if (isAdjacent) "Adjacent passage ahead." else "Fog of war — unexplored."
                val roomNpcs = if (isVisited) {
                    npcs.filter { (it.lastSeenLocationId.ifBlank { it.homeLocationId }) == room.id }.map { it.name }
                } else emptyList()
                TieredMapNode(
                    id = room.id,
                    name = displayName,
                    description = displayDesc,
                    visited = isVisited,
                    current = isHere,
                    reachableFromCurrent = !isHere && isAdjacent,
                    travelMinutesFromCurrent = directTravelMinutes[room.id] ?: 10,
                    npcNames = roomNpcs,
                    isObjectiveRoom = isVisited && (room.id == activeCrawl.targetRoomId)
                )
            }
            val dungeonEdges = edges.filter { it.fromId in roomSet && it.toId in roomSet && !it.hidden }
                .distinctBy { listOf(it.fromId, it.toId).sorted().joinToString("|") }
                .map { TieredMapEdge(it.fromId, it.toId, it.travelMinutes, it.locked) }
            TieredMapGraph(
                tier = MapTier.DUNGEON,
                title = activeCrawl.siteName,
                subtitle = "${activeCrawl.topology.name.replace('_', ' ')} • ${activeCrawl.entryState.name.replace('_', ' ')}",
                currentLocationId = curLocId,
                nodes = dungeonNodes,
                edges = dungeonEdges
            )
        } else null

        val defaultTier = when {
            dungeonGraph != null -> MapTier.DUNGEON
            locationGraph != null -> MapTier.LOCATION
            else -> MapTier.WORLD
        }

        return TieredMapSnapshot(
            defaultTier = defaultTier,
            worldMap = worldGraph,
            locationMap = locationGraph,
            dungeonMap = dungeonGraph
        )
    }

    fun rollRoadEncounter(
        fromLoc: LocationEntity?,
        toLoc: LocationEntity,
        travelMinutes: Int,
        skin: CampaignSkin,
        random: Random = Random.Default
    ): RoadEncounterResult {
        // Safe intra-settlement travel never triggers random road encounters
        val sameSettlement = fromLoc != null && fromLoc.parentId.isNotBlank() && fromLoc.parentId == toLoc.parentId
        val enteringOwnChild = fromLoc != null && (fromLoc.id == toLoc.parentId || toLoc.id == fromLoc.parentId)
        if (sameSettlement || enteringOwnChild || travelMinutes < 30) {
            return RoadEncounterResult(triggered = false)
        }

        val chance = when {
            travelMinutes >= 240 -> 0.40
            travelMinutes >= 60 -> 0.30
            else -> 0.20
        }
        if (random.nextDouble() >= chance) {
            return RoadEncounterResult(triggered = false)
        }

        val enemyPool = listOf(
            skin.defaultMinionName(),
            "Bandit",
            "Wolf"
        ).filter { it.isNotBlank() }
        val chosen = enemyPool[random.nextInt(enemyPool.size)]
        val count = if (travelMinutes >= 120) 2 else 1
        return RoadEncounterResult(
            triggered = true,
            enemyName = chosen,
            enemyCount = count,
            description = "Ambush on the road between ${fromLoc?.name ?: "town"} and ${toLoc.name}: $count x $chosen!"
        )
    }

    suspend fun travelToLocation(
        repo: StoryRepository,
        campaignId: String,
        targetLocationId: String,
        skin: CampaignSkin,
        random: Random = Random.Default
    ): TravelOutcome {
        val dao = repo
        val state = dao.getState(campaignId) ?: return TravelOutcome(false, message = "Campaign state missing.")
        val locations = dao.getLocations(campaignId)
        val edges = dao.getEdges(campaignId)
        val fromLoc = locations.firstOrNull { it.id == state.currentLocationId }
        val toLoc = locations.firstOrNull { it.id == targetLocationId }
            ?: return TravelOutcome(false, message = "Destination not found.")

        if (fromLoc?.id == toLoc.id) {
            return TravelOutcome(false, fromLoc.name, toLoc.name, 0, message = "Already at ${toLoc.name}.")
        }

        val path = fromLoc?.let { findShortestUnlockedPath(it.id, toLoc.id, edges) }
            ?: return TravelOutcome(
                moved = false,
                fromName = fromLoc?.name.orEmpty(),
                toName = toLoc.name,
                travelMinutes = 0,
                message = "No unlocked path from ${fromLoc?.name ?: "here"} to ${toLoc.name}."
            )
        val travelMinutes = path.totalMinutes

        // Hostile faction territory enforcement:
        // Block ENTRY ONLY into hostile-controlled settlements (standing <= -4).
        // NEVER trap the player inside: leaving a hostile settlement is always allowed!
        val flagsBefore = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val isClosedCircle = EpisodeRunner.isClosedCircleActive(flagsBefore)
        val allSettlements = repo.getSettlements(campaignId)
        val allFactions = repo.getFactions(campaignId).associateBy { it.id }
        val fromSettlement = fromLoc?.let { fl -> allSettlements.firstOrNull { it.locationId == fl.id } }
        val toSettlement = allSettlements.firstOrNull { it.locationId == toLoc.id }
        val toFaction = toSettlement?.controllingFactionId?.takeIf { it.isNotBlank() }?.let { allFactions[it] }
        val alreadyInsideSameHostileTerritory = fromSettlement != null &&
            toSettlement != null &&
            fromSettlement.controllingFactionId.isNotBlank() &&
            fromSettlement.controllingFactionId == toSettlement.controllingFactionId

        if (toFaction != null &&
            com.dmgallery.campfire.dnd.FactionStandingPolicy.isEntryBlocked(toFaction.standing) &&
            !alreadyInsideSameHostileTerritory
        ) {
            val cooldowns = NestedFlagsCodec.getFactionAmbushCooldowns(flagsBefore)
            val coolUntil = cooldowns[toFaction.id] ?: 0
            val triggerBorderAmbush = !isClosedCircle && state.day >= coolUntil
            val borderEnc = if (triggerBorderAmbush) {
                repo.updateStateFlags(campaignId, createIfMissing = false) { latest, fl ->
                    NestedFlagsCodec.setFactionAmbushCooldown(
                        fl,
                        toFaction.id,
                        latest.day + com.dmgallery.campfire.dnd.ConsequenceEngine.FACTION_AMBUSH_COOLDOWN_DAYS
                    )
                    latest
                }
                val enemyName = skin.defaultMinionName()
                RoadEncounterResult(
                    triggered = true,
                    enemyName = enemyName,
                    enemyCount = 2,
                    description = "${toFaction.name} guards bar the gates of ${toLoc.name} and move in to confront you (2 x $enemyName)!"
                )
            } else {
                RoadEncounterResult(triggered = false)
            }
            val blockedMsg = if (borderEnc.triggered) {
                "${toFaction.name} bars you from entering ${toLoc.name}. ${borderEnc.description}"
            } else {
                "${toFaction.name} bars you from entering ${toLoc.name} (hostile standing)."
            }
            return TravelOutcome(
                moved = false,
                fromName = fromLoc?.name.orEmpty(),
                toName = toLoc.name,
                travelMinutes = 0,
                roadEncounter = borderEnc,
                message = blockedMsg
            )
        }

        // Mark destination visited & move currentLocationId
        dao.saveLocation(toLoc.copy(visited = true, firstVisitedDay = if (toLoc.firstVisitedDay == 0) state.day else toLoc.firstVisitedDay))
        val hasDirectEdge = fromLoc != null && edges.any { it.fromId == fromLoc.id && it.toId == toLoc.id && !it.locked && !it.hidden }
        if (hasDirectEdge && fromLoc != null) {
            repo.advanceTime(campaignId, "travel", fromLocationId = fromLoc.id, toLocationId = toLoc.id)
        } else {
            repo.movePlayerTo(campaignId, toLoc.id)
            repo.advanceTime(campaignId, "travel", minutesOverride = travelMinutes)
        }
        // Promote visibly present NPCs (never hidden/secret/detained/dead/off-screen; preserve masked mystery intros until spoken to)
        repo.promoteVisiblyPresentNpcsAtLocation(campaignId, toLoc.id, skipMaskedStrangerArchetypes = true)
        // Idempotently ensure a merchant + catalog if arriving at a trade-capable settlement/trading post
        com.dmgallery.campfire.dnd.DndTownService.ensureMerchantForLocationIfTradeCapable(
            campaignId = campaignId,
            location = toLoc,
            storyRepository = repo,
            skin = skin
        )

        val flagsNow = runCatching { JSONObject(dao.getState(campaignId)?.flags.orEmpty()) }.getOrDefault(JSONObject())
        val stateAfter = dao.getState(campaignId) ?: state
        var roadEnc = if (EpisodeRunner.isClosedCircleActive(flagsNow)) {
            RoadEncounterResult(triggered = false)
        } else {
            rollRoadEncounter(fromLoc, toLoc, travelMinutes, skin, random)
        }
        // Overland/border ambush when traveling adjacent to a hostile faction's territory (respecting 2-day cooldown)
        if (!roadEnc.triggered && !EpisodeRunner.isClosedCircleActive(flagsNow)) {
            val adjLocIds = buildSet {
                add(toLoc.id)
                if (fromLoc != null) add(fromLoc.id)
                edges.filter { !it.hidden && (it.fromId == toLoc.id || it.toId == toLoc.id) }
                    .forEach { add(it.fromId); add(it.toId) }
            }
            val hostileAdjFaction = allSettlements
                .filter { it.locationId in adjLocIds && it.controllingFactionId.isNotBlank() }
                .mapNotNull { allFactions[it.controllingFactionId] }
                .firstOrNull { com.dmgallery.campfire.dnd.FactionStandingPolicy.isEntryBlocked(it.standing) }
            if (hostileAdjFaction != null) {
                val cooldownsNow = NestedFlagsCodec.getFactionAmbushCooldowns(flagsNow)
                val coolUntil = cooldownsNow[hostileAdjFaction.id] ?: 0
                if (stateAfter.day >= coolUntil && random.nextInt(100) < 35) {
                    repo.updateStateFlags(campaignId, createIfMissing = false) { latest, fl ->
                        NestedFlagsCodec.setFactionAmbushCooldown(
                            fl,
                            hostileAdjFaction.id,
                            latest.day + com.dmgallery.campfire.dnd.ConsequenceEngine.FACTION_AMBUSH_COOLDOWN_DAYS
                        )
                        latest
                    }
                    val enemyName = skin.defaultMinionName()
                    roadEnc = RoadEncounterResult(
                        triggered = true,
                        enemyName = enemyName,
                        enemyCount = 2,
                        description = "A ${hostileAdjFaction.name} ambush strikes along the route near ${toLoc.name} (2 x $enemyName)!"
                    )
                }
            }
        }
        val msg = if (roadEnc.triggered) {
            "Traveled ${travelMinutes}m toward ${toLoc.name}. ${roadEnc.description}"
        } else {
            "Traveled ${travelMinutes}m to ${toLoc.name}."
        }
        return TravelOutcome(
            moved = true,
            fromName = fromLoc?.name.orEmpty(),
            toName = toLoc.name,
            travelMinutes = travelMinutes,
            roadEncounter = roadEnc,
            message = msg
        )
    }

    /**
     * Deterministically assigns normalized `(worldX, worldY)` coordinates in `[0.12, 0.88]`
     * to top-level world locations that have not yet been positioned (`0f, 0f`).
     */
    fun ensureWorldCoordinates(
        locations: List<LocationEntity>,
        edges: List<LocationEdgeEntity>
    ): List<LocationEntity> {
        val topLevel = locations.filter { it.parentId.isBlank() }
        val targetNodes = if (topLevel.size <= 1 && locations.any { it.parentId.isNotBlank() }) {
            locations.filter { it.parentId.isNotBlank() }
        } else {
            topLevel
        }
        if (targetNodes.isEmpty()) return locations
        val updatedById = LinkedHashMap<String, LocationEntity>()

        // Respect any already-placed nodes, and arrange unpositioned nodes cleanly on a deterministic ring (0..1000 scale)
        val unplaced = targetNodes.filter { it.worldX <= 0 && it.worldY <= 0 }
        if (unplaced.isEmpty()) {
            targetNodes.forEach { updatedById[it.id] = it }
        } else if (targetNodes.size == 1) {
            updatedById[targetNodes.first().id] = targetNodes.first().copy(worldX = 500, worldY = 500)
        } else {
            // Order deterministically by degree (hub closest to center, rest around ellipse) then id
            val degree = targetNodes.associate { loc ->
                loc.id to edges.count { !it.hidden && (it.fromId == loc.id || it.toId == loc.id) }
            }
            val sorted = targetNodes.sortedWith(compareByDescending<LocationEntity> { degree[it.id] ?: 0 }.thenBy { it.id })
            val hub = sorted.first()
            if (hub.worldX <= 0 && hub.worldY <= 0 && sorted.size >= 4) {
                updatedById[hub.id] = hub.copy(worldX = 500, worldY = 500)
                val ring = sorted.drop(1)
                ring.forEachIndexed { idx, loc ->
                    if (loc.worldX > 0 || loc.worldY > 0) {
                        updatedById[loc.id] = loc
                    } else {
                        val angle = (2.0 * kotlin.math.PI * idx / ring.size) - (kotlin.math.PI / 2.0)
                        val jitter = (((loc.id.hashCode() and 0xFF) / 255.0) - 0.5) * 0.08
                        val rx = 0.34 + jitter
                        val ry = 0.30 + jitter * 0.5
                        val x = kotlin.math.round((0.5 + kotlin.math.cos(angle) * rx) * 1000.0).toInt().coerceIn(120, 880)
                        val y = kotlin.math.round((0.5 + kotlin.math.sin(angle) * ry) * 1000.0).toInt().coerceIn(140, 860)
                        updatedById[loc.id] = loc.copy(worldX = x, worldY = y)
                    }
                }
            } else {
                sorted.forEachIndexed { idx, loc ->
                    if (loc.worldX > 0 || loc.worldY > 0) {
                        updatedById[loc.id] = loc
                    } else {
                        val angle = (2.0 * kotlin.math.PI * idx / sorted.size) - (kotlin.math.PI / 2.0)
                        val x = kotlin.math.round((0.5 + kotlin.math.cos(angle) * 0.34) * 1000.0).toInt().coerceIn(120, 880)
                        val y = kotlin.math.round((0.5 + kotlin.math.sin(angle) * 0.30) * 1000.0).toInt().coerceIn(140, 860)
                        updatedById[loc.id] = loc.copy(worldX = x, worldY = y)
                    }
                }
            }
        }

        return locations.map { loc ->
            updatedById[loc.id]
                ?: if (loc.parentId.isNotBlank() && loc.worldX <= 0 && loc.worldY <= 0) {
                    val parent = updatedById[loc.parentId]
                    if (parent != null) loc.copy(worldX = parent.worldX, worldY = parent.worldY) else loc
                } else {
                    loc
                }
        }
    }

    fun terrainMultiplier(terrain: String): Double = when (terrain.trim().lowercase()) {
        "road", "plains", "meadow", "town", "settlement" -> 1.00
        "forest", "woods", "hills", "ridge" -> 1.10
        "swamp", "marsh", "mountain", "crag", "canyon" -> 1.18
        else -> 1.05
    }

    /**
     * Plans a [RouteKind.ROAD] (shortest unlocked graph path) or [RouteKind.OFF_ROAD] (direct diagonal
     * to ANY known destination node with deterministic terrain-scaled fractional time from the
     * shortest-path sum across in-between locations).
     */
    fun planTravel(
        fromId: String,
        toId: String,
        locations: List<LocationEntity>,
        edges: List<LocationEdgeEntity>,
        routeKind: RouteKind
    ): TravelPlan? {
        if (fromId.isBlank() || toId.isBlank() || fromId == toId) return null
        val positioned = ensureWorldCoordinates(locations, edges)
        val byId = positioned.associateBy { it.id }
        val origin = byId[fromId] ?: return null
        val dest = byId[toId] ?: return null
        val path = findShortestUnlockedPath(fromId, toId, edges)

        if (routeKind == RouteKind.ROAD) {
            if (path == null || path.nodeIds.size < 2) return null
            val legs = ArrayList<TravelLeg>(path.nodeIds.size - 1)
            for (i in 0 until path.nodeIds.size - 1) {
                val uId = path.nodeIds[i]
                val vId = path.nodeIds[i + 1]
                val u = byId[uId] ?: continue
                val v = byId[vId] ?: continue
                val mins = path.edgeMinutes.getOrElse(i) { 45 }.coerceAtLeast(5)
                legs.add(
                    TravelLeg(
                        fromId = u.id,
                        toId = v.id,
                        fromX = u.worldX / 1000f,
                        fromY = u.worldY / 1000f,
                        toX = v.worldX / 1000f,
                        toY = v.worldY / 1000f,
                        minutes = mins,
                        terrain = v.terrain.ifBlank { "road" },
                        dangerLevel = v.dangerLevel.coerceIn(1, 5),
                        isOffRoad = false,
                        isSubLeg = false
                    )
                )
            }
            if (legs.isEmpty()) return null
            val total = legs.sumOf { it.minutes }
            val maxDanger = legs.maxOf { it.dangerLevel }
            return TravelPlan(
                originId = origin.id,
                destId = dest.id,
                routeKind = RouteKind.ROAD,
                legs = legs,
                totalMinutes = total,
                bypassedIds = emptyList(),
                encounterRiskLabel = if (maxDanger >= 3) "Moderate" else "Low"
            )
        }

        // Direct diagonal OFF_ROAD travel to any known node
        val ox = origin.worldX / 1000f
        val oy = origin.worldY / 1000f
        val dx = dest.worldX / 1000f
        val dy = dest.worldY / 1000f
        val graphSumMinutes = path?.totalMinutes ?: run {
            val medianEdge = edges.filter { !it.hidden && it.travelMinutes > 0 }
                .map { it.travelMinutes }
                .sorted()
                .let { if (it.isEmpty()) 45 else it[it.size / 2] }
            val dist = kotlin.math.hypot(
                (dx - ox).toDouble(),
                (dy - oy).toDouble()
            ).coerceAtLeast(0.15)
            kotlin.math.round((dist / 0.35) * medianEdge).toInt().coerceAtLeast(30)
        }
        val bypassed = if (path != null && path.nodeIds.size > 2) {
            path.nodeIds.subList(1, path.nodeIds.size - 1)
        } else {
            emptyList()
        }

        val frac = (0.78 * terrainMultiplier(dest.terrain)).coerceIn(0.65, 0.95)
        val directTotal = kotlin.math.round(graphSumMinutes * frac).toInt().coerceAtLeast(15)
        val subCount = ((directTotal + 179) / 180).coerceAtLeast(1)
        val baseSubMin = directTotal / subCount
        val remMin = directTotal % subCount

        val legs = ArrayList<TravelLeg>(subCount)
        val destDanger = (dest.dangerLevel + 1).coerceIn(2, 5)
        for (i in 0 until subCount) {
            val t0 = i.toFloat() / subCount
            val t1 = (i + 1).toFloat() / subCount
            val fx = ox + (dx - ox) * t0
            val fy = oy + (dy - oy) * t0
            val tx = ox + (dx - ox) * t1
            val ty = oy + (dy - oy) * t1
            val legMins = baseSubMin + if (i < remMin) 1 else 0
            legs.add(
                TravelLeg(
                    fromId = if (i == 0) origin.id else "${origin.id}_sub_$i",
                    toId = if (i == subCount - 1) dest.id else "${origin.id}_sub_${i + 1}",
                    fromX = fx,
                    fromY = fy,
                    toX = tx,
                    toY = ty,
                    minutes = legMins.coerceAtLeast(1),
                    terrain = dest.terrain.ifBlank { "wilderness" },
                    dangerLevel = destDanger,
                    isOffRoad = true,
                    isSubLeg = subCount > 1
                )
            )
        }

        return TravelPlan(
            originId = origin.id,
            destId = dest.id,
            routeKind = RouteKind.OFF_ROAD,
            legs = legs,
            totalMinutes = legs.sumOf { it.minutes },
            bypassedIds = bypassed,
            encounterRiskLabel = if (destDanger >= 4) "High" else "Elevated"
        )
    }

    /**
     * Completes open-world travel at [destId]: updates current location, marks ONLY [destId] visited
     * (never bypassed nodes), and clears persisted travel progress.
     */
    suspend fun completeTravel(
        storyRepo: StoryRepository,
        campaignId: String,
        destId: String
    ) {
        val dao = storyRepo
        val destLoc = dao.getLocations(campaignId).firstOrNull { it.id == destId }
        if (destLoc != null && !destLoc.visited) {
            dao.saveLocation(destLoc.copy(visited = true))
        }
        storyRepo.movePlayerTo(campaignId, destId) { st, flagsObj ->
            NestedFlagsCodec.setTravelProgressJson(flagsObj, null)
            st
        }
        storyRepo.promoteVisiblyPresentNpcsAtLocation(campaignId, destId, skipMaskedStrangerArchetypes = false)
    }

    /**
     * Advances open-world travel by one leg, ticking campaign time and rolling the encounter table.
     */
    suspend fun advanceTravelLeg(
        storyRepo: StoryRepository,
        campaignId: String,
        progress: TravelProgress,
        rng: kotlin.random.Random = kotlin.random.Random.Default
    ): TravelStepOutcome {
        val leg = progress.plan.legs.getOrNull(progress.currentLegIndex)
        if (leg == null) {
            completeTravel(storyRepo, campaignId, progress.plan.destId)
            val done = progress.copy(legProgressFraction = 1f, pausedForEncounter = false)
            return TravelStepOutcome(done, arrived = true, message = "Arrived at destination.")
        }

        storyRepo.advanceTime(campaignId, "travel", minutesOverride = leg.minutes)
        val updatedState = storyRepo.getState(campaignId)
        val updatedFlags = runCatching { JSONObject(updatedState?.flags.orEmpty()) }.getOrDefault(JSONObject())
        val newElapsed = progress.elapsedMinutes + leg.minutes

        val closedCircle = EpisodeRunner.isClosedCircleActive(updatedFlags)

        // Check hidden RELENTLESS world pursuers without ever surfacing a pre-ambush tracker
        val trackedPursuers = if (closedCircle) emptyList() else Pursuit.worldPursuersFromJson(NestedFlagsCodec.getWorldPursuersJson(updatedFlags))
        if (trackedPursuers.isNotEmpty()) {
            val (remainingPursuers, ambusher) = Pursuit.tickWorldPursuers(
                worldPursuers = trackedPursuers,
                elapsedMinutes = leg.minutes,
                playerLocationId = progress.plan.destId
            )
            if (ambusher != null) {
                val ambushProg = progress.copy(
                    elapsedMinutes = newElapsed,
                    legProgressFraction = 0.5f,
                    pausedForEncounter = true,
                    pendingEncounterTitle = "Surprise Ambush!",
                    pendingEncounterText = "${ambusher.name} tracked you relentlessly and lunges from cover!",
                    pendingEncounterKind = EncKind.COMBAT.name,
                    pendingEncounterEnemies = listOf(ambusher.name)
                )
                storyRepo.updateStateFlags(campaignId, createIfMissing = true) { st, flagsObj ->
                    NestedFlagsCodec.setWorldPursuersJson(flagsObj, Pursuit.worldPursuersToJson(remainingPursuers))
                    NestedFlagsCodec.setTravelProgressJson(flagsObj, ambushProg.toJson())
                    st
                }
                return TravelStepOutcome(
                    progress = ambushProg,
                    arrived = false,
                    surprisePursuerName = ambusher.name,
                    message = ambushProg.pendingEncounterText
                )
            } else {
                storyRepo.updateStateFlags(campaignId, createIfMissing = true) { st, flagsObj ->
                    NestedFlagsCodec.setWorldPursuersJson(flagsObj, Pursuit.worldPursuersToJson(remainingPursuers))
                    st
                }
            }
        }

        val band = TimeBand.fromMinuteOfDay(updatedState?.minuteOfDay ?: 480)
        val enc = if (closedCircle) null else EncounterTables.roll(
            terrain = leg.terrain,
            dangerLevel = leg.dangerLevel,
            isOffRoad = leg.isOffRoad,
            timeBand = band,
            rng = rng
        )

        if (enc != null && enc.triggered && enc.entry != null) {
            val paused = progress.copy(
                elapsedMinutes = newElapsed,
                legProgressFraction = 0.5f,
                pausedForEncounter = true,
                pendingEncounterTitle = enc.entry.title,
                pendingEncounterText = enc.summary,
                pendingEncounterKind = enc.entry.kind.name,
                pendingEncounterEnemies = enc.entry.enemyTemplates
            )
            storyRepo.updateStateFlags(campaignId, createIfMissing = true) { st, flagsObj ->
                NestedFlagsCodec.setTravelProgressJson(flagsObj, paused.toJson())
                st
            }
            return TravelStepOutcome(
                progress = paused,
                arrived = false,
                encounter = enc,
                message = enc.summary
            )
        }

        val nextIdx = progress.currentLegIndex + 1
        if (nextIdx >= progress.plan.legs.size) {
            completeTravel(storyRepo, campaignId, progress.plan.destId)
            val destName = storyRepo.getLocations(campaignId)
                .firstOrNull { it.id == progress.plan.destId }?.name ?: "destination"
            val done = progress.copy(
                currentLegIndex = nextIdx,
                legProgressFraction = 1f,
                elapsedMinutes = newElapsed,
                pausedForEncounter = false
            )
            return TravelStepOutcome(done, arrived = true, message = "Arrived at $destName.")
        }

        val advanced = progress.copy(
            currentLegIndex = nextIdx,
            legProgressFraction = 0f,
            elapsedMinutes = newElapsed,
            pausedForEncounter = false,
            pendingEncounterTitle = "",
            pendingEncounterText = "",
            pendingEncounterKind = "",
            pendingEncounterEnemies = emptyList()
        )
        storyRepo.updateStateFlags(campaignId, createIfMissing = true) { st, flagsObj ->
            NestedFlagsCodec.setTravelProgressJson(flagsObj, advanced.toJson())
            st
        }
        return TravelStepOutcome(
            progress = advanced,
            arrived = false,
            message = "Traveled ${leg.minutes}m across ${leg.terrain}."
        )
    }
}

enum class RouteKind {
    ROAD,
    OFF_ROAD
}

data class TravelLeg(
    val fromId: String,
    val toId: String,
    val fromX: Float,
    val fromY: Float,
    val toX: Float,
    val toY: Float,
    val minutes: Int,
    val terrain: String,
    val dangerLevel: Int,
    val isOffRoad: Boolean,
    val isSubLeg: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("fromId", fromId)
        put("toId", toId)
        put("fromX", fromX.toDouble())
        put("fromY", fromY.toDouble())
        put("toX", toX.toDouble())
        put("toY", toY.toDouble())
        put("minutes", minutes)
        put("terrain", terrain)
        put("dangerLevel", dangerLevel)
        put("isOffRoad", isOffRoad)
        put("isSubLeg", isSubLeg)
    }

    companion object {
        fun fromJson(o: JSONObject?): TravelLeg? {
            if (o == null) return null
            val fromId = o.optString("fromId")
            val toId = o.optString("toId")
            if (fromId.isBlank() || toId.isBlank()) return null
            return TravelLeg(
                fromId = fromId,
                toId = toId,
                fromX = o.optDouble("fromX", 0.5).toFloat(),
                fromY = o.optDouble("fromY", 0.5).toFloat(),
                toX = o.optDouble("toX", 0.5).toFloat(),
                toY = o.optDouble("toY", 0.5).toFloat(),
                minutes = o.optInt("minutes", 30).coerceAtLeast(1),
                terrain = o.optString("terrain", "road"),
                dangerLevel = o.optInt("dangerLevel", 1),
                isOffRoad = o.optBoolean("isOffRoad", false),
                isSubLeg = o.optBoolean("isSubLeg", false)
            )
        }
    }
}

data class TravelPlan(
    val originId: String,
    val destId: String,
    val routeKind: RouteKind,
    val legs: List<TravelLeg>,
    val totalMinutes: Int,
    val bypassedIds: List<String>,
    val encounterRiskLabel: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("originId", originId)
        put("destId", destId)
        put("routeKind", routeKind.name)
        put("totalMinutes", totalMinutes)
        put("encounterRiskLabel", encounterRiskLabel)
        put("bypassedIds", org.json.JSONArray(bypassedIds))
        put("legs", org.json.JSONArray(legs.map { it.toJson() }))
    }

    companion object {
        fun fromJson(o: JSONObject?): TravelPlan? {
            if (o == null) return null
            val originId = o.optString("originId")
            val destId = o.optString("destId")
            if (originId.isBlank() || destId.isBlank()) return null
            val kind = runCatching { RouteKind.valueOf(o.optString("routeKind", "ROAD")) }.getOrDefault(RouteKind.ROAD)
            val legsArr = o.optJSONArray("legs")
            val legs = if (legsArr != null) {
                (0 until legsArr.length()).mapNotNull { TravelLeg.fromJson(legsArr.optJSONObject(it)) }
            } else emptyList()
            val byArr = o.optJSONArray("bypassedIds")
            val bypassed = if (byArr != null) {
                (0 until byArr.length()).mapNotNull { byArr.optString(it).takeIf { s -> s.isNotBlank() } }
            } else emptyList()
            return TravelPlan(
                originId = originId,
                destId = destId,
                routeKind = kind,
                legs = legs,
                totalMinutes = o.optInt("totalMinutes", legs.sumOf { it.minutes }),
                bypassedIds = bypassed,
                encounterRiskLabel = o.optString("encounterRiskLabel", "Moderate")
            )
        }
    }
}

data class TravelProgress(
    val plan: TravelPlan,
    val currentLegIndex: Int = 0,
    val legProgressFraction: Float = 0f,
    val elapsedMinutes: Int = 0,
    val pausedForEncounter: Boolean = false,
    val pendingEncounterTitle: String = "",
    val pendingEncounterText: String = "",
    val pendingEncounterKind: String = "",
    val pendingEncounterEnemies: List<String> = emptyList(),
    val turnedBack: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("plan", plan.toJson())
        put("currentLegIndex", currentLegIndex)
        put("legProgressFraction", legProgressFraction.toDouble())
        put("elapsedMinutes", elapsedMinutes)
        put("pausedForEncounter", pausedForEncounter)
        put("pendingEncounterTitle", pendingEncounterTitle)
        put("pendingEncounterText", pendingEncounterText)
        put("pendingEncounterKind", pendingEncounterKind)
        put("pendingEncounterEnemies", org.json.JSONArray(pendingEncounterEnemies))
        put("turnedBack", turnedBack)
    }

    companion object {
        fun fromJson(o: JSONObject?): TravelProgress? {
            if (o == null) return null
            val plan = TravelPlan.fromJson(o.optJSONObject("plan")) ?: return null
            val enemiesArr = o.optJSONArray("pendingEncounterEnemies")
            val enemies = if (enemiesArr != null) {
                (0 until enemiesArr.length()).mapNotNull { enemiesArr.optString(it).takeIf { s -> s.isNotBlank() } }
            } else emptyList()
            return TravelProgress(
                plan = plan,
                currentLegIndex = o.optInt("currentLegIndex", 0),
                legProgressFraction = o.optDouble("legProgressFraction", 0.0).toFloat(),
                elapsedMinutes = o.optInt("elapsedMinutes", 0),
                pausedForEncounter = o.optBoolean("pausedForEncounter", false),
                pendingEncounterTitle = o.optString("pendingEncounterTitle"),
                pendingEncounterText = o.optString("pendingEncounterText"),
                pendingEncounterKind = o.optString("pendingEncounterKind"),
                pendingEncounterEnemies = enemies,
                turnedBack = o.optBoolean("turnedBack", false)
            )
        }
    }
}

data class TravelStepOutcome(
    val progress: TravelProgress,
    val arrived: Boolean,
    val encounter: TravelEncounterOutcome? = null,
    val surprisePursuerName: String = "",
    val message: String = ""
)
