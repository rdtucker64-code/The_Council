package com.dmgallery.campfire

import org.json.JSONArray
import org.json.JSONObject

enum class ArcBeatType {
    INVESTIGATE,
    ACQUIRE,
    DUNGEON_CRAWL,
    TURN_IN;

    companion object {
        fun parse(raw: String?): ArcBeatType = when (raw?.trim()?.uppercase()) {
            "INVESTIGATE" -> INVESTIGATE
            "ACQUIRE" -> ACQUIRE
            "DUNGEON_CRAWL", "CRAWL" -> DUNGEON_CRAWL
            "TURN_IN", "CLIMAX" -> TURN_IN
            else -> INVESTIGATE
        }
    }
}

enum class CrawlTopology {
    EXPLORATION_ROOMS,
    LINEAR_GAUNTLET,
    SINGLE_SITE_ENCOUNTER;

    companion object {
        fun parse(raw: String?): CrawlTopology = when (raw?.trim()?.uppercase()) {
            "EXPLORATION_ROOMS", "ROOMS" -> EXPLORATION_ROOMS
            "LINEAR_GAUNTLET", "GAUNTLET" -> LINEAR_GAUNTLET
            "SINGLE_SITE_ENCOUNTER", "SINGLE_SITE", "OPEN" -> SINGLE_SITE_ENCOUNTER
            else -> LINEAR_GAUNTLET
        }

        fun inferFromSiteAndGoal(siteName: String, goalText: String): CrawlTopology {
            val text = "$siteName $goalText".lowercase()
            return when {
                text.contains("farmhouse") || text.contains("manor") || text.contains("house") ||
                    text.contains("mansion") || text.contains("inn") || text.contains("temple") ||
                    text.contains("crypt") || text.contains("ghost") || text.contains("clear ") ->
                    EXPLORATION_ROOMS
                text.contains("field") || text.contains("forest") || text.contains("road") ||
                    text.contains("square") || text.contains("crossroads") || text.contains("plaza") ||
                    text.contains("camp") || text.contains("clearing") || text.contains("ambush") ->
                    SINGLE_SITE_ENCOUNTER
                else -> LINEAR_GAUNTLET
            }
        }
    }
}

enum class AcquireApproach {
    NONE,
    PERSUADED,
    SNEAKED,
    FOUGHT,
    FAILED;

    companion object {
        fun parse(raw: String?): AcquireApproach = values().firstOrNull {
            it.name.equals(raw?.trim(), ignoreCase = true)
        } ?: NONE
    }
}

enum class CrawlEntryState {
    NORMAL,
    DISGUISED,
    CAUTIOUS_ALERT,
    HIGH_ALERT;

    companion object {
        fun parse(raw: String?): CrawlEntryState = values().firstOrNull {
            it.name.equals(raw?.trim(), ignoreCase = true)
        } ?: NORMAL
    }
}

enum class ArcDiscoveryState {
    UNDISCOVERED,
    RUMORED,
    ACTIVE,
    RESOLVED;

    companion object {
        fun parse(raw: String?): ArcDiscoveryState = values().firstOrNull {
            it.name.equals(raw?.trim(), ignoreCase = true)
        } ?: ACTIVE
    }
}

enum class EnemyLethality {
    NON_LETHAL_ELIGIBLE,
    LETHAL
}

data class WorldMutationSpec(
    val factionName: String = "",
    val factionInfluenceDelta: Int = 0, // -1 weakens, 0 unchanged, +1 strengthens
    val factionStandingDelta: Int = 0,
    val settlementName: String = "",
    val newControllingFaction: String = "",
    val unlockEdgeFrom: String = "",
    val unlockEdgeTo: String = "",
    val npcStatusUpdates: Map<String, String> = emptyMap(), // npcName -> ALIVE/DEAD/MISSING
    val worldFactText: String = "",
    val followUpHookTitle: String = "",
    val followUpHookSummary: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("factionName", factionName)
        put("factionInfluenceDelta", factionInfluenceDelta)
        put("factionStandingDelta", factionStandingDelta)
        put("settlementName", settlementName)
        put("newControllingFaction", newControllingFaction)
        put("unlockEdgeFrom", unlockEdgeFrom)
        put("unlockEdgeTo", unlockEdgeTo)
        val npcObj = JSONObject()
        for ((k, v) in npcStatusUpdates) npcObj.put(k, v)
        put("npcStatusUpdates", npcObj)
        put("worldFactText", worldFactText)
        put("followUpHookTitle", followUpHookTitle)
        put("followUpHookSummary", followUpHookSummary)
    }

    companion object {
        fun fromJson(o: JSONObject?): WorldMutationSpec {
            if (o == null) return WorldMutationSpec()
            val npcMap = LinkedHashMap<String, String>()
            o.optJSONObject("npcStatusUpdates")?.let { obj ->
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    npcMap[k] = obj.optString(k)
                }
            }
            return WorldMutationSpec(
                factionName = o.optString("factionName"),
                factionInfluenceDelta = o.optInt("factionInfluenceDelta", 0),
                factionStandingDelta = o.optInt("factionStandingDelta", 0),
                settlementName = o.optString("settlementName"),
                newControllingFaction = o.optString("newControllingFaction"),
                unlockEdgeFrom = o.optString("unlockEdgeFrom"),
                unlockEdgeTo = o.optString("unlockEdgeTo"),
                npcStatusUpdates = npcMap,
                worldFactText = o.optString("worldFactText"),
                followUpHookTitle = o.optString("followUpHookTitle"),
                followUpHookSummary = o.optString("followUpHookSummary")
            )
        }
    }
}

data class BeatMetaSpec(
    val beatType: ArcBeatType = ArcBeatType.INVESTIGATE,
    val crawlTopology: CrawlTopology = CrawlTopology.LINEAR_GAUNTLET,
    val targetRoomName: String = "",
    val requiredEntryItem: String = "",
    val rewardItem: String = "",
    val complicationOnFail: String = "",
    val isClimax: Boolean = false,
    val plainRoutes: List<String> = emptyList(),
    val failedChecksCount: Int = 0
) {
    fun toJsonString(): String = JSONObject().apply {
        put("beatType", beatType.name)
        put("crawlTopology", crawlTopology.name)
        put("targetRoomName", targetRoomName)
        put("requiredEntryItem", requiredEntryItem)
        put("rewardItem", rewardItem)
        put("complicationOnFail", complicationOnFail)
        put("isClimax", isClimax)
        put("plainRoutes", JSONArray(plainRoutes))
        put("failedChecksCount", failedChecksCount)
    }.toString()

    companion object {
        fun fromRoutesColumn(raw: String): BeatMetaSpec {
            val trimmed = raw.trim()
            if (trimmed.startsWith("{")) {
                val obj = runCatching { JSONObject(trimmed) }.getOrNull()
                if (obj != null) {
                    val routesArr = obj.optJSONArray("plainRoutes") ?: JSONArray()
                    val routes = (0 until routesArr.length()).mapNotNull {
                        routesArr.optString(it).takeIf { s -> s.isNotBlank() }
                    }
                    return BeatMetaSpec(
                        beatType = ArcBeatType.parse(obj.optString("beatType")),
                        crawlTopology = CrawlTopology.parse(obj.optString("crawlTopology")),
                        targetRoomName = obj.optString("targetRoomName"),
                        requiredEntryItem = obj.optString("requiredEntryItem"),
                        rewardItem = obj.optString("rewardItem"),
                        complicationOnFail = obj.optString("complicationOnFail"),
                        isClimax = obj.optBoolean("isClimax", false),
                        plainRoutes = routes,
                        failedChecksCount = obj.optInt("failedChecksCount", 0)
                    )
                }
            }
            // Legacy JSON array of plain route strings
            val legacyRoutes = runCatching {
                val arr = JSONArray(trimmed)
                (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
            }.getOrDefault(emptyList())
            return BeatMetaSpec(plainRoutes = legacyRoutes)
        }
    }
}

data class ArcMetaSpec(
    val questId: String,
    val arcTier: String = "SHORT_ARC", // OPEN_WORLD_HOOK, SHORT_ARC, ONE_SHOT
    val factionOrFaithName: String = "",
    val discoveryState: ArcDiscoveryState = ArcDiscoveryState.ACTIVE,
    val acquireApproach: AcquireApproach = AcquireApproach.NONE,
    val entryState: CrawlEntryState = CrawlEntryState.NORMAL,
    val complicationState: String = "",
    val rumorText: String = "",
    val deadlineDay: Int = 0,
    val clockStage: Int = 0,
    val maxClockStage: Int = 3,
    val onSuccess: WorldMutationSpec = WorldMutationSpec(),
    val onFailure: WorldMutationSpec = WorldMutationSpec(),
    val onUnchecked: WorldMutationSpec = WorldMutationSpec()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("questId", questId)
        put("arcTier", arcTier)
        put("factionOrFaithName", factionOrFaithName)
        put("discoveryState", discoveryState.name)
        put("acquireApproach", acquireApproach.name)
        put("entryState", entryState.name)
        put("complicationState", complicationState)
        put("rumorText", rumorText)
        put("deadlineDay", deadlineDay)
        put("clockStage", clockStage)
        put("maxClockStage", maxClockStage)
        put("onSuccess", onSuccess.toJson())
        put("onFailure", onFailure.toJson())
        put("onUnchecked", onUnchecked.toJson())
    }

    companion object {
        fun fromJson(questId: String, o: JSONObject?): ArcMetaSpec {
            if (o == null) return ArcMetaSpec(questId = questId)
            return ArcMetaSpec(
                questId = questId,
                arcTier = o.optString("arcTier", "SHORT_ARC"),
                factionOrFaithName = o.optString("factionOrFaithName"),
                discoveryState = ArcDiscoveryState.parse(o.optString("discoveryState")),
                acquireApproach = AcquireApproach.parse(o.optString("acquireApproach")),
                entryState = CrawlEntryState.parse(o.optString("entryState")),
                complicationState = o.optString("complicationState"),
                rumorText = o.optString("rumorText"),
                deadlineDay = o.optInt("deadlineDay", 0),
                clockStage = o.optInt("clockStage", 0),
                maxClockStage = o.optInt("maxClockStage", 3),
                onSuccess = WorldMutationSpec.fromJson(o.optJSONObject("onSuccess")),
                onFailure = WorldMutationSpec.fromJson(o.optJSONObject("onFailure")),
                onUnchecked = WorldMutationSpec.fromJson(o.optJSONObject("onUnchecked"))
            )
        }
    }
}

data class CrawlRoomSpec(
    val roomIdSuffix: String,
    val name: String,
    val description: String,
    val pointsOfInterest: List<String> = emptyList(),
    val enemyName: String = "",
    val enemyCount: Int = 0,
    val isObjectiveRoom: Boolean = false,
    val canBypassWhenDisguised: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("roomIdSuffix", roomIdSuffix)
        put("name", name)
        put("description", description)
        put("pointsOfInterest", JSONArray(pointsOfInterest))
        put("enemyName", enemyName)
        put("enemyCount", enemyCount)
        put("isObjectiveRoom", isObjectiveRoom)
        put("canBypassWhenDisguised", canBypassWhenDisguised)
    }

    companion object {
        fun fromJson(o: JSONObject): CrawlRoomSpec {
            val poiArr = o.optJSONArray("pointsOfInterest") ?: JSONArray()
            val pois = (0 until poiArr.length()).mapNotNull { poiArr.optString(it).takeIf { s -> s.isNotBlank() } }
            return CrawlRoomSpec(
                roomIdSuffix = o.optString("roomIdSuffix"),
                name = o.optString("name"),
                description = o.optString("description"),
                pointsOfInterest = pois,
                enemyName = o.optString("enemyName"),
                enemyCount = o.optInt("enemyCount", 0),
                isObjectiveRoom = o.optBoolean("isObjectiveRoom", false),
                canBypassWhenDisguised = o.optBoolean("canBypassWhenDisguised", false)
            )
        }
    }
}

data class DungeonCrawlSpec(
    val questId: String,
    val stepId: String,
    val siteLocationId: String,
    val siteName: String,
    val topology: CrawlTopology,
    val objectiveText: String,
    val targetRoomName: String,
    val rewardItem: String = "",
    val bossName: String = "",
    val isClimax: Boolean = false,
    val rooms: List<CrawlRoomSpec> = emptyList(),
    val edges: List<Pair<Int, Int>> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("questId", questId)
        put("stepId", stepId)
        put("siteLocationId", siteLocationId)
        put("siteName", siteName)
        put("topology", topology.name)
        put("objectiveText", objectiveText)
        put("targetRoomName", targetRoomName)
        put("rewardItem", rewardItem)
        put("bossName", bossName)
        put("isClimax", isClimax)
        put("rooms", JSONArray(rooms.map { it.toJson() }))
        val edgeArr = JSONArray()
        for ((a, b) in edges) edgeArr.put(JSONArray().put(a).put(b))
        put("edges", edgeArr)
    }

    companion object {
        fun fromJson(o: JSONObject?): DungeonCrawlSpec? {
            if (o == null) return null
            val roomsArr = o.optJSONArray("rooms") ?: JSONArray()
            val rooms = (0 until roomsArr.length()).mapNotNull { i ->
                roomsArr.optJSONObject(i)?.let { CrawlRoomSpec.fromJson(it) }
            }
            val edgesArr = o.optJSONArray("edges") ?: JSONArray()
            val edges = (0 until edgesArr.length()).mapNotNull { i ->
                val pair = edgesArr.optJSONArray(i)
                if (pair != null && pair.length() >= 2) pair.optInt(0) to pair.optInt(1) else null
            }
            return DungeonCrawlSpec(
                questId = o.optString("questId"),
                stepId = o.optString("stepId"),
                siteLocationId = o.optString("siteLocationId"),
                siteName = o.optString("siteName"),
                topology = CrawlTopology.parse(o.optString("topology")),
                objectiveText = o.optString("objectiveText"),
                targetRoomName = o.optString("targetRoomName"),
                rewardItem = o.optString("rewardItem"),
                bossName = o.optString("bossName"),
                isClimax = o.optBoolean("isClimax", false),
                rooms = rooms,
                edges = edges
            )
        }
    }
}

data class ActiveCrawlState(
    val questId: String,
    val stepId: String,
    val siteLocationId: String,
    val siteName: String,
    val returnLocationId: String,
    val topology: CrawlTopology,
    val objectiveText: String,
    val targetRoomId: String,
    val targetRoomName: String,
    val entryState: CrawlEntryState,
    val rewardItem: String = "",
    val bossName: String = "",
    val isClimax: Boolean = false,
    val objectiveCleared: Boolean = false,
    val roomIds: List<String> = emptyList(),
    val encounteredRoomIds: Set<String> = emptySet()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("questId", questId)
        put("stepId", stepId)
        put("siteLocationId", siteLocationId)
        put("siteName", siteName)
        put("returnLocationId", returnLocationId)
        put("topology", topology.name)
        put("objectiveText", objectiveText)
        put("targetRoomId", targetRoomId)
        put("targetRoomName", targetRoomName)
        put("entryState", entryState.name)
        put("rewardItem", rewardItem)
        put("bossName", bossName)
        put("isClimax", isClimax)
        put("objectiveCleared", objectiveCleared)
        put("roomIds", JSONArray(roomIds))
        put("encounteredRoomIds", JSONArray(encounteredRoomIds.toList()))
    }

    companion object {
        fun fromJson(o: JSONObject?): ActiveCrawlState? {
            if (o == null || o.optString("questId").isBlank()) return null
            val rArr = o.optJSONArray("roomIds") ?: JSONArray()
            val eArr = o.optJSONArray("encounteredRoomIds") ?: JSONArray()
            return ActiveCrawlState(
                questId = o.optString("questId"),
                stepId = o.optString("stepId"),
                siteLocationId = o.optString("siteLocationId"),
                siteName = o.optString("siteName"),
                returnLocationId = o.optString("returnLocationId"),
                topology = CrawlTopology.parse(o.optString("topology")),
                objectiveText = o.optString("objectiveText"),
                targetRoomId = o.optString("targetRoomId"),
                targetRoomName = o.optString("targetRoomName"),
                entryState = CrawlEntryState.parse(o.optString("entryState")),
                rewardItem = o.optString("rewardItem"),
                bossName = o.optString("bossName"),
                isClimax = o.optBoolean("isClimax", false),
                objectiveCleared = o.optBoolean("objectiveCleared", false),
                roomIds = (0 until rArr.length()).map { rArr.optString(it) }.filter { it.isNotBlank() },
                encounteredRoomIds = (0 until eArr.length()).map { eArr.optString(it) }.filter { it.isNotBlank() }.toSet()
            )
        }
    }
}

data class PendingWorldEvent(
    val questId: String,
    val mutation: WorldMutationSpec
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("questId", questId)
        put("mutation", mutation.toJson())
    }

    companion object {
        fun fromJson(o: JSONObject): PendingWorldEvent = PendingWorldEvent(
            questId = o.optString("questId"),
            mutation = WorldMutationSpec.fromJson(o.optJSONObject("mutation"))
        )
    }
}

enum class FactionInfluenceTier(val label: String) {
    WEAK("Weak"),
    MODERATE("Moderate"),
    STRONG("Strong"),
    DOMINANT("Dominant");

    companion object {
        fun parse(raw: String?): FactionInfluenceTier {
            val clean = raw?.trim().orEmpty()
            return entries.firstOrNull {
                it.label.equals(clean, ignoreCase = true) || it.name.equals(clean, ignoreCase = true)
            } ?: MODERATE
        }

        fun shift(current: String?, delta: Int): String {
            val cur = parse(current)
            val nextIdx = (cur.ordinal + delta).coerceIn(0, entries.lastIndex)
            return entries[nextIdx].label
        }
    }
}

data class DeathTombstoneState(
    val day: Int,
    val minute: Int,
    val locationId: String = "",
    val cause: String = "",
    val failedSeasonIds: List<String> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("day", day)
        put("minute", minute)
        if (locationId.isNotBlank()) put("locationId", locationId)
        if (cause.isNotBlank()) put("cause", cause)
        if (failedSeasonIds.isNotEmpty()) put("failedSeasonIds", JSONArray(failedSeasonIds))
    }

    companion object {
        fun fromJson(o: JSONObject?): DeathTombstoneState? {
            if (o == null) return null
            val arr = o.optJSONArray("failedSeasonIds")
            val failed = mutableListOf<String>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    arr.optString(i).trim().takeIf { it.isNotBlank() }?.let { failed.add(it) }
                }
            }
            return DeathTombstoneState(
                day = o.optInt("day", 1),
                minute = o.optInt("minute", 480),
                locationId = o.optString("locationId").trim(),
                cause = o.optString("cause").trim(),
                failedSeasonIds = failed
            )
        }
    }
}

enum class FactionAgendaKind {
    SEIZE_CONTROL,
    PURGE_THREAT,
    CONSOLIDATE_POWER,
    SHADOW_LEVERAGE;

    companion object {
        fun parse(raw: String?): FactionAgendaKind =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: CONSOLIDATE_POWER
    }
}

enum class SeasonStatus {
    ACTIVE,
    RESOLVED,
    ENDED_BY_DEATH;

    companion object {
        fun parse(raw: String?): SeasonStatus =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: ACTIVE
    }
}

data class PendingEpisodeEncounter(
    val enemyRole: String,
    val enemyCount: Int
)

data class FactionDealState(
    val dealId: String,
    val factionId: String,
    val objectiveTag: String = "",
    val promisedGold: Int = 0,
    val promisedItem: String = "",
    val stepIndex: Int = 0,
    val completed: Boolean = false,
    val rewardPaid: Boolean = false,
    val exposed: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("dealId", dealId)
        put("factionId", factionId)
        if (objectiveTag.isNotBlank()) put("objectiveTag", objectiveTag)
        if (promisedGold != 0) put("promisedGold", promisedGold)
        if (promisedItem.isNotBlank()) put("promisedItem", promisedItem)
        if (stepIndex != 0) put("stepIndex", stepIndex)
        if (completed) put("completed", true)
        if (rewardPaid) put("rewardPaid", true)
        if (exposed) put("exposed", true)
    }

    companion object {
        fun fromJson(o: JSONObject?): FactionDealState? {
            if (o == null) return null
            val id = o.optString("dealId").trim()
            val facId = o.optString("factionId").trim()
            if (id.isBlank() || facId.isBlank()) return null
            return FactionDealState(
                dealId = id,
                factionId = facId,
                objectiveTag = o.optString("objectiveTag").trim(),
                promisedGold = o.optInt("promisedGold", 0),
                promisedItem = o.optString("promisedItem").trim(),
                stepIndex = o.optInt("stepIndex", 0).coerceAtLeast(0),
                completed = o.optBoolean("completed", false),
                rewardPaid = o.optBoolean("rewardPaid", false),
                exposed = o.optBoolean("exposed", false)
            )
        }
    }
}

data class FactionSeasonState(
    val seasonId: String,
    val factionId: String,
    val rivalFactionId: String = "",
    val agendaKind: FactionAgendaKind = FactionAgendaKind.CONSOLIDATE_POWER,
    val targetSettlementName: String = "",
    val targetEpisodes: Int = 3,
    val currentStepIndex: Int = 0,
    val stepWins: Int = 0,
    val skeletonIds: List<String> = emptyList(),
    val status: SeasonStatus = SeasonStatus.ACTIVE,
    val leadQuestId: String = "",
    val leadLocationId: String = "",
    val leadNpcId: String = "",
    val leadDeadlineDay: Int = 0,
    val activeEpisodeId: String = "",
    val recurringNpcIds: List<String> = emptyList(),
    val deals: List<FactionDealState> = emptyList(),
    val onSuccess: WorldMutationSpec = WorldMutationSpec(),
    val onFailure: WorldMutationSpec = WorldMutationSpec(),
    val completedDay: Int = 0,
    val failureDeltaApplied: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("seasonId", seasonId)
        put("factionId", factionId)
        if (rivalFactionId.isNotBlank()) put("rivalFactionId", rivalFactionId)
        put("agendaKind", agendaKind.name)
        if (targetSettlementName.isNotBlank()) put("targetSettlementName", targetSettlementName)
        put("targetEpisodes", targetEpisodes)
        put("currentStepIndex", currentStepIndex)
        if (stepWins != 0) put("stepWins", stepWins)
        put("skeletonIds", JSONArray(skeletonIds))
        put("status", status.name)
        if (leadQuestId.isNotBlank()) put("leadQuestId", leadQuestId)
        if (leadLocationId.isNotBlank()) put("leadLocationId", leadLocationId)
        if (leadNpcId.isNotBlank()) put("leadNpcId", leadNpcId)
        if (leadDeadlineDay > 0) put("leadDeadlineDay", leadDeadlineDay)
        if (activeEpisodeId.isNotBlank()) put("activeEpisodeId", activeEpisodeId)
        if (recurringNpcIds.isNotEmpty()) put("recurringNpcIds", JSONArray(recurringNpcIds))
        if (deals.isNotEmpty()) put("deals", JSONArray(deals.map { it.toJson() }))
        put("onSuccess", onSuccess.toJson())
        put("onFailure", onFailure.toJson())
        if (completedDay > 0) put("completedDay", completedDay)
        if (failureDeltaApplied) put("failureDeltaApplied", true)
    }

    companion object {
        private fun readStringList(arr: JSONArray?): List<String> {
            if (arr == null) return emptyList()
            val out = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                arr.optString(i).trim().takeIf { it.isNotBlank() }?.let { out.add(it) }
            }
            return out
        }

        fun fromJson(o: JSONObject?): FactionSeasonState? {
            if (o == null) return null
            val id = o.optString("seasonId").trim()
            val facId = o.optString("factionId").trim()
            if (id.isBlank() || facId.isBlank()) return null
            val dealsArr = o.optJSONArray("deals")
            val deals = mutableListOf<FactionDealState>()
            if (dealsArr != null) {
                for (i in 0 until dealsArr.length()) {
                    FactionDealState.fromJson(dealsArr.optJSONObject(i))?.let { deals.add(it) }
                }
            }
            return FactionSeasonState(
                seasonId = id,
                factionId = facId,
                rivalFactionId = o.optString("rivalFactionId").trim(),
                agendaKind = FactionAgendaKind.parse(o.optString("agendaKind")),
                targetSettlementName = o.optString("targetSettlementName").trim(),
                targetEpisodes = o.optInt("targetEpisodes", 3).coerceIn(2, 4),
                currentStepIndex = o.optInt("currentStepIndex", 0).coerceAtLeast(0),
                stepWins = o.optInt("stepWins", 0).coerceAtLeast(0),
                skeletonIds = readStringList(o.optJSONArray("skeletonIds")),
                status = SeasonStatus.parse(o.optString("status")),
                leadQuestId = o.optString("leadQuestId").trim(),
                leadLocationId = o.optString("leadLocationId").trim(),
                leadNpcId = o.optString("leadNpcId").trim(),
                leadDeadlineDay = o.optInt("leadDeadlineDay", 0).coerceAtLeast(0),
                activeEpisodeId = o.optString("activeEpisodeId").trim(),
                recurringNpcIds = readStringList(o.optJSONArray("recurringNpcIds")),
                deals = deals,
                onSuccess = WorldMutationSpec.fromJson(o.optJSONObject("onSuccess")),
                onFailure = WorldMutationSpec.fromJson(o.optJSONObject("onFailure")),
                completedDay = o.optInt("completedDay", 0).coerceAtLeast(0),
                failureDeltaApplied = o.optBoolean("failureDeltaApplied", false)
            )
        }
    }
}

data class FactionEcologyLedgerEntry(
    val factionId: String,
    val dormant: Boolean = false,
    val cooldownUntilDay: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("factionId", factionId)
        if (dormant) put("dormant", true)
        if (cooldownUntilDay > 0) put("cooldownUntilDay", cooldownUntilDay)
    }

    companion object {
        fun fromJson(o: JSONObject?): FactionEcologyLedgerEntry? {
            if (o == null) return null
            val id = o.optString("factionId").trim()
            if (id.isBlank()) return null
            return FactionEcologyLedgerEntry(
                factionId = id,
                dormant = o.optBoolean("dormant", false),
                cooldownUntilDay = o.optInt("cooldownUntilDay", 0).coerceAtLeast(0)
            )
        }
    }
}

object NestedFlagsCodec {
    const val MAX_WORLD_FACTS = 40

    fun getWorldFacts(flagsObj: JSONObject): MutableList<String> {
        val arr = flagsObj.optJSONArray("worldFacts") ?: return mutableListOf()
        return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.toMutableList()
    }

    fun setWorldFacts(flagsObj: JSONObject, facts: List<String>) {
        flagsObj.put("worldFacts", JSONArray(facts.takeLast(MAX_WORLD_FACTS)))
    }

    fun addWorldFact(flagsObj: JSONObject, fact: String) {
        val clean = fact.trim()
        if (clean.isBlank()) return
        val existing = getWorldFacts(flagsObj)
        if (existing.none { it.equals(clean, ignoreCase = true) }) {
            existing.add(clean)
            setWorldFacts(flagsObj, existing.takeLast(MAX_WORLD_FACTS))
        }
    }

    fun getArcMeta(flagsObj: JSONObject, questId: String): ArcMetaSpec? {
        val all = flagsObj.optJSONObject("arcsMeta") ?: return null
        val obj = all.optJSONObject(questId) ?: return null
        return ArcMetaSpec.fromJson(questId, obj)
    }

    fun getAllArcMeta(flagsObj: JSONObject): MutableMap<String, ArcMetaSpec> {
        val map = LinkedHashMap<String, ArcMetaSpec>()
        val all = flagsObj.optJSONObject("arcsMeta") ?: return map
        val keys = all.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            all.optJSONObject(k)?.let { map[k] = ArcMetaSpec.fromJson(k, it) }
        }
        return map
    }

    fun putArcMeta(flagsObj: JSONObject, meta: ArcMetaSpec) {
        val all = flagsObj.optJSONObject("arcsMeta") ?: JSONObject()
        all.put(meta.questId, meta.toJson())
        flagsObj.put("arcsMeta", all)
    }

    fun getActiveCrawl(flagsObj: JSONObject): ActiveCrawlState? =
        ActiveCrawlState.fromJson(flagsObj.optJSONObject("activeCrawl"))

    fun setActiveCrawl(flagsObj: JSONObject, crawl: ActiveCrawlState?) {
        if (crawl == null) flagsObj.remove("activeCrawl")
        else flagsObj.put("activeCrawl", crawl.toJson())
    }

    fun getPendingWorldEvents(flagsObj: JSONObject): MutableList<PendingWorldEvent> {
        val arr = flagsObj.optJSONArray("pendingWorldEvents") ?: return mutableListOf()
        return (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { PendingWorldEvent.fromJson(it) }
        }.toMutableList()
    }

    fun setPendingWorldEvents(flagsObj: JSONObject, events: List<PendingWorldEvent>) {
        if (events.isEmpty()) flagsObj.remove("pendingWorldEvents")
        else flagsObj.put("pendingWorldEvents", JSONArray(events.map { it.toJson() }))
    }

    fun getPrefetchedCrawl(flagsObj: JSONObject, stepId: String): DungeonCrawlSpec? {
        val mapObj = flagsObj.optJSONObject("prefetchedCrawls") ?: return null
        return DungeonCrawlSpec.fromJson(mapObj.optJSONObject(stepId))
    }

    fun putPrefetchedCrawl(flagsObj: JSONObject, spec: DungeonCrawlSpec) {
        val mapObj = flagsObj.optJSONObject("prefetchedCrawls") ?: JSONObject()
        mapObj.put(spec.stepId, spec.toJson())
        flagsObj.put("prefetchedCrawls", mapObj)
    }

    fun getPinnedQuestId(flagsObj: JSONObject): String = flagsObj.optString("pinnedQuestId")

    fun setPinnedQuestId(flagsObj: JSONObject, questId: String) {
        if (questId.isBlank()) flagsObj.remove("pinnedQuestId")
        else flagsObj.put("pinnedQuestId", questId)
    }

    fun getActiveConversationNpcId(flagsObj: JSONObject): String =
        getConversationState(flagsObj).activeNpcId.orEmpty().ifBlank {
            flagsObj.optString("activeConversationNpcId").trim()
        }

    fun setActiveConversationNpcId(flagsObj: JSONObject, npcId: String?) {
        if (npcId.isNullOrBlank()) flagsObj.remove("activeConversationNpcId")
        else flagsObj.put("activeConversationNpcId", npcId.trim())
    }

    fun getConversationState(flagsObj: JSONObject): ConversationModeState {
        val obj = flagsObj.optJSONObject("conversationState") ?: return ConversationModeState()
        return ConversationModeState.fromJson(obj)
    }

    fun setConversationState(flagsObj: JSONObject, conv: ConversationModeState) {
        flagsObj.put("conversationState", conv.toJson())
        if (conv.mode == ChatInteractionMode.CONVERSATION && !conv.activeNpcId.isNullOrBlank()) {
            flagsObj.put("activeConversationNpcId", conv.activeNpcId)
        } else {
            flagsObj.remove("activeConversationNpcId")
        }
    }

    fun getNpcRevealedFacts(flagsObj: JSONObject, npcId: String): MutableSet<String> {
        val mapObj = flagsObj.optJSONObject("npcRevealedFacts") ?: return mutableSetOf()
        val arr = mapObj.optJSONArray(npcId) ?: return mutableSetOf()
        return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.toMutableSet()
    }

    fun setNpcRevealedFacts(flagsObj: JSONObject, npcId: String, factIds: Set<String>) {
        val mapObj = flagsObj.optJSONObject("npcRevealedFacts") ?: JSONObject()
        mapObj.put(npcId, JSONArray(factIds.toList()))
        flagsObj.put("npcRevealedFacts", mapObj)
    }

    fun getNpcInitiatesRule(flagsObj: JSONObject, npcId: String): String =
        flagsObj.optJSONObject("npcInitiates")?.optString(npcId)?.trim().orEmpty()

    fun setNpcInitiatesRule(flagsObj: JSONObject, npcId: String, rule: String?) {
        val mapObj = flagsObj.optJSONObject("npcInitiates") ?: JSONObject()
        if (rule.isNullOrBlank()) mapObj.remove(npcId) else mapObj.put(npcId, rule.trim())
        flagsObj.put("npcInitiates", mapObj)
    }

    fun getNpcAssignedVoice(flagsObj: JSONObject, npcId: String): String? =
        flagsObj.optJSONObject("npcVoices")?.optString(npcId)?.trim()?.takeIf { it.isNotBlank() }

    fun setNpcAssignedVoice(flagsObj: JSONObject, npcId: String, voiceId: String?) {
        val mapObj = flagsObj.optJSONObject("npcVoices") ?: JSONObject()
        if (voiceId.isNullOrBlank()) mapObj.remove(npcId) else mapObj.put(npcId, voiceId.trim())
        flagsObj.put("npcVoices", mapObj)
    }

    fun getNpcGatedFacts(flagsObj: JSONObject, npcId: String): List<NpcFact> {
        val mapObj = flagsObj.optJSONObject("npcGatedFacts") ?: return emptyList()
        val arr = mapObj.optJSONArray(npcId) ?: return emptyList()
        return (0 until arr.length()).mapNotNull { NpcFact.fromJson(arr.optJSONObject(it)) }
    }

    fun setNpcGatedFacts(flagsObj: JSONObject, npcId: String, facts: List<NpcFact>) {
        val mapObj = flagsObj.optJSONObject("npcGatedFacts") ?: JSONObject()
        if (facts.isEmpty()) {
            mapObj.remove(npcId)
        } else {
            val arr = JSONArray()
            facts.forEach { arr.put(it.toJson()) }
            mapObj.put(npcId, arr)
        }
        flagsObj.put("npcGatedFacts", mapObj)
    }

    fun getNpcProfile(flagsObj: JSONObject, npcId: String): NpcCharacterProfile? {
        val mapObj = flagsObj.optJSONObject("npcProfiles") ?: return null
        return NpcCharacterProfile.fromJson(mapObj.optJSONObject(npcId))
    }

    fun setNpcProfile(flagsObj: JSONObject, npcId: String, profile: NpcCharacterProfile) {
        val mapObj = flagsObj.optJSONObject("npcProfiles") ?: JSONObject()
        mapObj.put(npcId, profile.toJson())
        flagsObj.put("npcProfiles", mapObj)
    }

    fun getNpcMemory(flagsObj: JSONObject, npcId: String): NpcMemory {
        val mapObj = flagsObj.optJSONObject("npcMemories") ?: return NpcMemory()
        return NpcMemory.fromJson(mapObj.optJSONObject(npcId))
    }

    fun setNpcMemory(flagsObj: JSONObject, npcId: String, memory: NpcMemory) {
        val mapObj = flagsObj.optJSONObject("npcMemories") ?: JSONObject()
        if (memory.isEmpty()) mapObj.remove(npcId) else mapObj.put(npcId, memory.toJson())
        flagsObj.put("npcMemories", mapObj)
    }

    fun getNpcPassedRollGates(flagsObj: JSONObject, npcId: String): MutableSet<String> {
        val mapObj = flagsObj.optJSONObject("npcPassedRollGates") ?: return mutableSetOf()
        val arr = mapObj.optJSONArray(npcId) ?: return mutableSetOf()
        return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.toMutableSet()
    }

    fun addNpcPassedRollGate(flagsObj: JSONObject, npcId: String, factId: String) {
        if (factId.isBlank()) return
        val mapObj = flagsObj.optJSONObject("npcPassedRollGates") ?: JSONObject()
        val set = getNpcPassedRollGates(flagsObj, npcId)
        set.add(factId)
        mapObj.put(npcId, JSONArray(set.toList()))
        flagsObj.put("npcPassedRollGates", mapObj)
    }

    fun getNpcFailedRollGates(flagsObj: JSONObject, npcId: String): MutableSet<String> {
        val mapObj = flagsObj.optJSONObject("npcFailedRollGates") ?: return mutableSetOf()
        val arr = mapObj.optJSONArray(npcId) ?: return mutableSetOf()
        return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.toMutableSet()
    }

    fun addNpcFailedRollGate(flagsObj: JSONObject, npcId: String, factId: String) {
        if (factId.isBlank()) return
        val mapObj = flagsObj.optJSONObject("npcFailedRollGates") ?: JSONObject()
        val set = getNpcFailedRollGates(flagsObj, npcId)
        set.add(factId)
        mapObj.put(npcId, JSONArray(set.toList()))
        flagsObj.put("npcFailedRollGates", mapObj)
    }

    fun getNpcMood(flagsObj: JSONObject, npcId: String): String =
        flagsObj.optJSONObject("npcMoods")?.optString(npcId)?.trim().orEmpty()

    fun setNpcMood(flagsObj: JSONObject, npcId: String, mood: String) {
        val mapObj = flagsObj.optJSONObject("npcMoods") ?: JSONObject()
        if (mood.isBlank()) mapObj.remove(npcId) else mapObj.put(npcId, mood.trim())
        flagsObj.put("npcMoods", mapObj)
    }

    fun getNpcTriggeredReactions(flagsObj: JSONObject, npcId: String): MutableSet<String> {
        val mapObj = flagsObj.optJSONObject("npcTriggeredReactions") ?: return mutableSetOf()
        val arr = mapObj.optJSONArray(npcId) ?: return mutableSetOf()
        return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.toMutableSet()
    }

    fun setNpcTriggeredReactions(flagsObj: JSONObject, npcId: String, reactionIds: Set<String>) {
        val mapObj = flagsObj.optJSONObject("npcTriggeredReactions") ?: JSONObject()
        mapObj.put(npcId, JSONArray(reactionIds.toList()))
        flagsObj.put("npcTriggeredReactions", mapObj)
    }

    fun getNpcDisclosedClues(flagsObj: JSONObject, npcId: String): MutableSet<String> {
        val mapObj = flagsObj.optJSONObject("npcDisclosedClues") ?: return mutableSetOf()
        val arr = mapObj.optJSONArray(npcId) ?: return mutableSetOf()
        return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.toMutableSet()
    }

    fun setNpcDisclosedClues(flagsObj: JSONObject, npcId: String, clueGroups: Set<String>) {
        val mapObj = flagsObj.optJSONObject("npcDisclosedClues") ?: JSONObject()
        mapObj.put(npcId, JSONArray(clueGroups.toList()))
        flagsObj.put("npcDisclosedClues", mapObj)
    }

    fun getPendingTampers(flagsObj: JSONObject): List<PendingTamperSpec> {
        val arr = flagsObj.optJSONArray("pendingTampers") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { PendingTamperSpec.fromJson(arr.optJSONObject(it)) }
    }

    fun setPendingTampers(flagsObj: JSONObject, tampers: List<PendingTamperSpec>) {
        if (tampers.isEmpty()) {
            flagsObj.remove("pendingTampers")
        } else {
            val arr = JSONArray()
            tampers.forEach { arr.put(it.toJson()) }
            flagsObj.put("pendingTampers", arr)
        }
    }

    fun getPendingCrewGossip(flagsObj: JSONObject): MutableSet<String> {
        val arr = flagsObj.optJSONArray("pendingCrewGossip") ?: return mutableSetOf()
        return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.toMutableSet()
    }

    fun setPendingCrewGossip(flagsObj: JSONObject, clueGroups: Set<String>) {
        if (clueGroups.isEmpty()) {
            flagsObj.remove("pendingCrewGossip")
        } else {
            flagsObj.put("pendingCrewGossip", JSONArray(clueGroups.toList()))
        }
    }

    fun getNpcRefusalUntilTurn(flagsObj: JSONObject, npcId: String): Int =
        flagsObj.optJSONObject("npcRefusalUntilTurn")?.optInt(npcId, 0) ?: 0

    fun setNpcRefusalUntilTurn(flagsObj: JSONObject, npcId: String, untilTurn: Int) {
        val mapObj = flagsObj.optJSONObject("npcRefusalUntilTurn") ?: JSONObject()
        if (untilTurn <= 0) mapObj.remove(npcId) else mapObj.put(npcId, untilTurn)
        flagsObj.put("npcRefusalUntilTurn", mapObj)
    }

    fun getNpcHostilityWarnings(flagsObj: JSONObject, npcId: String): Int =
        flagsObj.optJSONObject("npcHostilityWarnings")?.optInt(npcId, 0) ?: 0

    fun setNpcHostilityWarnings(flagsObj: JSONObject, npcId: String, count: Int) {
        val mapObj = flagsObj.optJSONObject("npcHostilityWarnings") ?: JSONObject()
        if (count <= 0) mapObj.remove(npcId) else mapObj.put(npcId, count)
        flagsObj.put("npcHostilityWarnings", mapObj)
    }

    fun getNpcJournalNotes(flagsObj: JSONObject, npcId: String): List<String> {
        val mapObj = flagsObj.optJSONObject("npcJournalNotes") ?: return emptyList()
        val arr = mapObj.optJSONArray(npcId) ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { s -> s.isNotBlank() } }
    }

    fun addNpcJournalNote(flagsObj: JSONObject, npcId: String, note: String): Boolean {
        val clean = note.trim()
        if (npcId.isBlank() || clean.isBlank()) return false
        val mapObj = flagsObj.optJSONObject("npcJournalNotes") ?: JSONObject()
        val existing = getNpcJournalNotes(flagsObj, npcId)
        if (existing.any { it.equals(clean, ignoreCase = true) }) return false
        val updated = existing + clean
        mapObj.put(npcId, JSONArray(updated))
        flagsObj.put("npcJournalNotes", mapObj)
        return true
    }

    fun getAllNpcJournalNotes(flagsObj: JSONObject): Map<String, List<String>> {
        val mapObj = flagsObj.optJSONObject("npcJournalNotes") ?: return emptyMap()
        val result = linkedMapOf<String, List<String>>()
        val keys = mapObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val list = getNpcJournalNotes(flagsObj, k)
            if (list.isNotEmpty()) result[k] = list
        }
        return result
    }

    fun getPendingFormalAccusation(flagsObj: JSONObject): String =
        flagsObj.optString("pendingFormalAccusation").trim()

    fun setPendingFormalAccusation(flagsObj: JSONObject, targetNpcId: String) {
        if (targetNpcId.isBlank()) {
            flagsObj.remove("pendingFormalAccusation")
        } else {
            flagsObj.put("pendingFormalAccusation", targetNpcId.trim())
        }
    }

    fun getActiveEpisode(flagsObj: JSONObject): EpisodeRuntimeState? {
        val obj = flagsObj.optJSONObject("activeEpisode") ?: return null
        return EpisodeRuntimeState.fromJson(obj)
    }

    fun setActiveEpisode(flagsObj: JSONObject, state: EpisodeRuntimeState?) {
        if (state == null) {
            flagsObj.remove("activeEpisode")
        } else {
            flagsObj.put("activeEpisode", state.toJson())
        }
    }

    fun getPendingEpisodeStart(flagsObj: JSONObject): PendingEpisodeStart? {
        val obj = flagsObj.optJSONObject("pendingEpisodeStart") ?: return null
        return PendingEpisodeStart.fromJson(obj)
    }

    fun setPendingEpisodeStart(flagsObj: JSONObject, pending: PendingEpisodeStart?) {
        if (pending == null) {
            flagsObj.remove("pendingEpisodeStart")
        } else {
            flagsObj.put("pendingEpisodeStart", pending.toJson())
        }
    }

    private const val KEY_PENDING_EPISODE_ENCOUNTER = "pendingEpisodeEncounter"

    fun getPendingEpisodeEncounter(flagsObj: JSONObject): PendingEpisodeEncounter? {
        val obj = flagsObj.optJSONObject(KEY_PENDING_EPISODE_ENCOUNTER) ?: return null
        val role = obj.optString("enemyRole", "").trim()
        val count = obj.optInt("enemyCount", 0)
        return if (role.isNotBlank() && count > 0) PendingEpisodeEncounter(role, count) else null
    }

    fun setPendingEpisodeEncounter(flagsObj: JSONObject, encounter: PendingEpisodeEncounter?) {
        if (encounter == null || encounter.enemyRole.isBlank() || encounter.enemyCount <= 0) {
            flagsObj.remove(KEY_PENDING_EPISODE_ENCOUNTER)
        } else {
            flagsObj.put(
                KEY_PENDING_EPISODE_ENCOUNTER,
                JSONObject()
                    .put("enemyRole", encounter.enemyRole)
                    .put("enemyCount", encounter.enemyCount)
            )
        }
    }

    fun getDeathTombstone(flagsObj: JSONObject): DeathTombstoneState? =
        DeathTombstoneState.fromJson(flagsObj.optJSONObject("deathTombstone"))

    fun setDeathTombstone(flagsObj: JSONObject, tombstone: DeathTombstoneState?) {
        if (tombstone == null) {
            flagsObj.remove("deathTombstone")
        } else {
            flagsObj.put("deathTombstone", tombstone.toJson())
        }
    }

    // -------------------------------------------------------------------------
    // Phase B.1.2 (Defect 2): Player-observed NPC memory & mobility tier
    // NOTE: Autonomous major-NPC overland travel is deferred to Phase C.
    // Mobility tier currently anchors merchants/residents and scopes routines
    // strictly intra-town; it does not spawn autonomous cross-world commutes.
    // -------------------------------------------------------------------------

    data class ObservedNpcMemory(
        val locationId: String,
        val day: Int,
        val source: String = "OBSERVED" // OBSERVED or HEARD
    )

    enum class NpcMobilityTier {
        LOCAL_RESIDENT,
        ANCHORED_MERCHANT,
        MAJOR_TRAVELER
    }

    fun getNpcObservedMemory(flagsObj: JSONObject, npcId: String): ObservedNpcMemory? {
        if (npcId.isBlank()) return null
        val mapObj = runCatching { flagsObj.optJSONObject("npcObservedMemory") }.getOrNull() ?: return null
        val entry = runCatching { mapObj.optJSONObject(npcId) }.getOrNull() ?: return null
        val locId = entry.optString("locationId", "").trim()
        if (locId.isBlank()) return null
        val day = entry.optInt("day", 0).coerceAtLeast(0)
        val source = entry.optString("source", "OBSERVED").trim().ifBlank { "OBSERVED" }
        return ObservedNpcMemory(locationId = locId, day = day, source = source)
    }

    fun setNpcObservedMemory(
        flagsObj: JSONObject,
        npcId: String,
        locationId: String,
        day: Int,
        source: String = "OBSERVED"
    ) {
        if (npcId.isBlank() || locationId.isBlank()) return
        val mapObj = runCatching { flagsObj.optJSONObject("npcObservedMemory") }.getOrNull() ?: JSONObject()
        val entry = JSONObject()
            .put("locationId", locationId.trim())
            .put("day", day.coerceAtLeast(0))
            .put("source", source.trim().ifBlank { "OBSERVED" })
        mapObj.put(npcId, entry)
        flagsObj.put("npcObservedMemory", mapObj)
    }

    fun getNpcMobilityTier(flagsObj: JSONObject, npcId: String): NpcMobilityTier? {
        if (npcId.isBlank()) return null
        val mapObj = runCatching { flagsObj.optJSONObject("npcMobilityTier") }.getOrNull() ?: return null
        val raw = mapObj.optString(npcId, "").trim()
        if (raw.isBlank()) return null
        return runCatching { NpcMobilityTier.valueOf(raw) }.getOrNull()
    }

    fun setNpcMobilityTier(flagsObj: JSONObject, npcId: String, tier: NpcMobilityTier) {
        if (npcId.isBlank()) return
        val mapObj = runCatching { flagsObj.optJSONObject("npcMobilityTier") }.getOrNull() ?: JSONObject()
        mapObj.put(npcId, tier.name)
        flagsObj.put("npcMobilityTier", mapObj)
    }

    fun getFactionSeasons(flagsObj: JSONObject): MutableList<FactionSeasonState> {
        val arr = flagsObj.optJSONArray("factionSeasons") ?: return mutableListOf()
        val out = mutableListOf<FactionSeasonState>()
        for (i in 0 until arr.length()) {
            FactionSeasonState.fromJson(arr.optJSONObject(i))?.let { out.add(it) }
        }
        return out
    }

    fun setFactionSeasons(flagsObj: JSONObject, seasons: List<FactionSeasonState>) {
        if (seasons.isEmpty()) {
            flagsObj.remove("factionSeasons")
        } else {
            val arr = JSONArray()
            seasons.forEach { arr.put(it.toJson()) }
            flagsObj.put("factionSeasons", arr)
        }
    }

    fun getFactionEcologyLedger(flagsObj: JSONObject): MutableMap<String, FactionEcologyLedgerEntry> {
        val map = LinkedHashMap<String, FactionEcologyLedgerEntry>()
        val arr = flagsObj.optJSONArray("factionEcologyLedger") ?: return map
        for (i in 0 until arr.length()) {
            FactionEcologyLedgerEntry.fromJson(arr.optJSONObject(i))?.let { map[it.factionId] = it }
        }
        return map
    }

    fun setFactionEcologyLedger(flagsObj: JSONObject, ledger: Map<String, FactionEcologyLedgerEntry>) {
        if (ledger.isEmpty()) {
            flagsObj.remove("factionEcologyLedger")
        } else {
            val arr = JSONArray()
            ledger.values.forEach { arr.put(it.toJson()) }
            flagsObj.put("factionEcologyLedger", arr)
        }
    }

    fun getLastEcologyTickDay(flagsObj: JSONObject): Int =
        flagsObj.optInt("lastEcologyTickDay", 0).coerceAtLeast(0)

    fun setLastEcologyTickDay(flagsObj: JSONObject, day: Int) {
        if (day <= 0) flagsObj.remove("lastEcologyTickDay")
        else flagsObj.put("lastEcologyTickDay", day)
    }

    fun getOneShotResult(flagsObj: JSONObject): OneShotResult? {
        val obj = flagsObj.optJSONObject("oneShotResult") ?: return null
        return OneShotResult.fromJson(obj)
    }

    fun setOneShotResult(flagsObj: JSONObject, result: OneShotResult) {
        flagsObj.put("oneShotResult", result.toJson())
    }

    fun getOneShotBriefing(flagsObj: JSONObject): OneShotBriefing? {
        val obj = flagsObj.optJSONObject("oneShotBriefing") ?: return null
        return OneShotBriefing.fromJson(obj)
    }

    fun setOneShotBriefing(flagsObj: JSONObject, briefing: OneShotBriefing) {
        flagsObj.put("oneShotBriefing", briefing.toJson())
    }

    fun getAllyJobs(flagsObj: JSONObject): List<AllyJobSpec> {
        val arr = flagsObj.optJSONArray("allyJobs") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { AllyJobSpec.fromJson(arr.optJSONObject(it)) }
    }

    fun setAllyJobs(flagsObj: JSONObject, jobs: List<AllyJobSpec>) {
        val arr = JSONArray()
        jobs.forEach { arr.put(it.toJson()) }
        flagsObj.put("allyJobs", arr)
    }

    fun getAllyTasks(flagsObj: JSONObject): List<AllyTask> {
        val arr = flagsObj.optJSONArray("allyTasks") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { AllyTask.fromJson(arr.optJSONObject(it)) }
    }

    fun setAllyTasks(flagsObj: JSONObject, tasks: List<AllyTask>) {
        val arr = JSONArray()
        tasks.forEach { arr.put(it.toJson()) }
        flagsObj.put("allyTasks", arr)
    }

    fun getPendingAllyHelps(flagsObj: JSONObject): List<PendingAllyHelp> {
        val arr = flagsObj.optJSONArray("pendingAllyHelps") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { PendingAllyHelp.fromJson(arr.optJSONObject(it)) }
    }

    fun setPendingAllyHelps(flagsObj: JSONObject, helps: List<PendingAllyHelp>) {
        val arr = JSONArray()
        helps.forEach { arr.put(it.toJson()) }
        flagsObj.put("pendingAllyHelps", arr)
    }

    fun getLastBellAllyActions(flagsObj: JSONObject): List<String> {
        val arr = flagsObj.optJSONArray("lastBellAllyActions") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { s -> s.isNotBlank() } }
    }

    fun getActiveRoomMapId(flagsObj: JSONObject): String =
        flagsObj.optString("activeRoomMapId").trim()

    fun setActiveRoomMapId(flagsObj: JSONObject, mapId: String?) {
        val clean = mapId?.trim().orEmpty()
        if (clean.isBlank()) flagsObj.remove("activeRoomMapId") else flagsObj.put("activeRoomMapId", clean)
    }

    fun getTroopEngagement(flagsObj: JSONObject): TroopEngagementState? =
        TroopEngagementState.fromJson(flagsObj.optJSONObject("troopEngagement"))

    fun setTroopEngagement(flagsObj: JSONObject, engagement: TroopEngagementState?) {
        if (engagement == null) flagsObj.remove("troopEngagement")
        else flagsObj.put("troopEngagement", engagement.toJson())
    }

    fun setLastBellAllyActions(flagsObj: JSONObject, actions: List<String>) {
        if (actions.isEmpty()) {
            flagsObj.remove("lastBellAllyActions")
        } else {
            flagsObj.put("lastBellAllyActions", JSONArray(actions))
        }
    }

    // --- Generic Retry Helper ---

    fun getFailedCheckKeys(flagsObj: JSONObject): MutableSet<String> {
        val arr = flagsObj.optJSONArray("failedCheckKeys") ?: return mutableSetOf()
        val out = mutableSetOf<String>()
        for (i in 0 until arr.length()) {
            arr.optString(i).trim().takeIf { it.isNotBlank() }?.let { out.add(it) }
        }
        return out
    }

    fun markCheckFailed(flagsObj: JSONObject, checkKey: String) {
        if (checkKey.isBlank()) return
        val keys = getFailedCheckKeys(flagsObj)
        keys.add(checkKey)
        flagsObj.put("failedCheckKeys", JSONArray(keys.toList()))
    }

    fun hasCheckFailed(flagsObj: JSONObject, checkKey: String): Boolean {
        if (checkKey.isBlank()) return false
        return checkKey in getFailedCheckKeys(flagsObj)
    }

    /**
     * Generic retry rule (Step 0b(a)):
     * A failed retryable skill check may be retried at DC -2, once per check;
     * further retries stay at the reduced DC (never stacks further).
     */
    fun effectiveRetryDc(baseDc: Int, flagsObj: JSONObject, checkKey: String): Int {
        return if (hasCheckFailed(flagsObj, checkKey)) (baseDc - 2).coerceAtLeast(5) else baseDc
    }

    // --- Overhaul Codecs: Journal Unread Badges, World Travel, Local & World Pursuit ---

    fun getJournalLastSeen(flagsObj: JSONObject): Map<String, Int> {
        val obj = flagsObj.optJSONObject("journalLastSeen") ?: return emptyMap()
        val out = LinkedHashMap<String, Int>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            out[k] = obj.optInt(k, 0)
        }
        return out
    }

    fun setJournalLastSeen(flagsObj: JSONObject, tabKey: String, count: Int) {
        val obj = flagsObj.optJSONObject("journalLastSeen") ?: JSONObject()
        obj.put(tabKey, count.coerceAtLeast(0))
        flagsObj.put("journalLastSeen", obj)
    }

    fun getTravelProgressJson(flagsObj: JSONObject): JSONObject? =
        flagsObj.optJSONObject("travelProgress")

    fun setTravelProgressJson(flagsObj: JSONObject, progressObj: JSONObject?) {
        if (progressObj == null) flagsObj.remove("travelProgress")
        else flagsObj.put("travelProgress", progressObj)
    }

    fun getActivePursuitJson(flagsObj: JSONObject): JSONObject? =
        flagsObj.optJSONObject("activePursuit")

    fun setActivePursuitJson(flagsObj: JSONObject, pursuitObj: JSONObject?) {
        if (pursuitObj == null) flagsObj.remove("activePursuit")
        else flagsObj.put("activePursuit", pursuitObj)
    }

    fun getWorldPursuersJson(flagsObj: JSONObject): JSONArray =
        flagsObj.optJSONArray("worldPursuers") ?: JSONArray()

    fun setWorldPursuersJson(flagsObj: JSONObject, arr: JSONArray?) {
        if (arr == null || arr.length() == 0) flagsObj.remove("worldPursuers")
        else flagsObj.put("worldPursuers", arr)
    }

    // ── Phase B: Consequence Engine, Rivals, Scene Epoch & Cooldowns ─────────

    fun getRivals(flagsObj: JSONObject): MutableList<com.dmgallery.campfire.dnd.ConsequenceEngine.RivalRecord> {
        val arr = flagsObj.optJSONArray("rivals") ?: return mutableListOf()
        return (0 until arr.length()).mapNotNull { i ->
            com.dmgallery.campfire.dnd.ConsequenceEngine.RivalRecord.fromJson(arr.optJSONObject(i))
        }.toMutableList()
    }

    fun setRivals(flagsObj: JSONObject, rivals: List<com.dmgallery.campfire.dnd.ConsequenceEngine.RivalRecord>) {
        if (rivals.isEmpty()) flagsObj.remove("rivals")
        else flagsObj.put("rivals", JSONArray(rivals.map { it.toJson() }))
    }

    fun getSceneEpoch(flagsObj: JSONObject): Int = flagsObj.optInt("sceneEpoch", 0).coerceAtLeast(0)

    fun setSceneEpoch(flagsObj: JSONObject, epoch: Int) {
        flagsObj.put("sceneEpoch", epoch.coerceAtLeast(0))
    }

    fun bumpSceneEpoch(flagsObj: JSONObject): Int {
        val next = getSceneEpoch(flagsObj) + 1
        flagsObj.put("sceneEpoch", next)
        flagsObj.put("epochTurnCount", 0)
        flagsObj.remove("recentTakenActions")
        clearLastGeneratedOptions(flagsObj)
        return next
    }

    data class StoredGeneratedOptions(
        val epoch: Int = 0,
        val locationId: String = "",
        val options: List<String> = emptyList()
    )

    fun getLastGeneratedOptions(flagsObj: JSONObject): StoredGeneratedOptions? {
        val obj = flagsObj.optJSONObject("lastGeneratedOptions") ?: return null
        val arr = obj.optJSONArray("options") ?: return null
        val opts = (0 until arr.length())
            .mapNotNull { arr.optString(it).trim().takeIf { s -> s.isNotBlank() } }
            .take(3)
        if (opts.isEmpty()) return null
        return StoredGeneratedOptions(
            epoch = obj.optInt("epoch", -1),
            locationId = obj.optString("locationId", "").trim(),
            options = opts
        )
    }

    fun setLastGeneratedOptions(
        flagsObj: JSONObject,
        epoch: Int,
        locationId: String,
        options: List<String>
    ) {
        val clean = options.map { it.trim() }.filter { it.isNotBlank() }.take(3)
        if (clean.isEmpty()) {
            clearLastGeneratedOptions(flagsObj)
            return
        }
        flagsObj.put(
            "lastGeneratedOptions",
            JSONObject().apply {
                put("epoch", epoch.coerceAtLeast(0))
                put("locationId", locationId.trim())
                put("options", JSONArray(clean))
            }
        )
    }

    fun clearLastGeneratedOptions(flagsObj: JSONObject) {
        flagsObj.remove("lastGeneratedOptions")
    }

    fun getEpochTurnCount(flagsObj: JSONObject): Int = flagsObj.optInt("epochTurnCount", 0).coerceAtLeast(0)

    fun setEpochTurnCount(flagsObj: JSONObject, count: Int) {
        flagsObj.put("epochTurnCount", count.coerceAtLeast(0))
    }

    fun getRecentTakenActions(flagsObj: JSONObject, currentEpoch: Int = getSceneEpoch(flagsObj)): Set<String> {
        val arr = flagsObj.optJSONArray("recentTakenActions") ?: return emptySet()
        val prefix = "$currentEpoch|"
        return buildSet {
            for (i in 0 until arr.length()) {
                val raw = arr.optString(i).trim()
                if (raw.startsWith(prefix)) {
                    val key = raw.removePrefix(prefix).trim()
                    if (key.isNotBlank()) add(key)
                }
            }
        }
    }

    fun addRecentTakenAction(flagsObj: JSONObject, actionKey: String, currentEpoch: Int = getSceneEpoch(flagsObj)) {
        val clean = actionKey.trim().lowercase()
        if (clean.isBlank()) return
        val prefix = "$currentEpoch|"
        val existing = getRecentTakenActions(flagsObj, currentEpoch).toMutableList()
        if (clean !in existing) existing.add(clean)
        val trimmed = existing.takeLast(12).map { "$prefix$it" }
        flagsObj.put("recentTakenActions", JSONArray(trimmed))
    }

    fun getLastCommittedOutcome(flagsObj: JSONObject): String =
        flagsObj.optString("lastCommittedOutcome").trim()

    fun setLastCommittedOutcome(flagsObj: JSONObject, summary: String) {
        val clean = summary.trim().take(240)
        if (clean.isBlank()) flagsObj.remove("lastCommittedOutcome")
        else flagsObj.put("lastCommittedOutcome", clean)
    }

    fun getPendingWorldBulletins(flagsObj: JSONObject): MutableList<String> {
        val arr = flagsObj.optJSONArray("pendingWorldBulletins") ?: return mutableListOf()
        return (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { s -> s.isNotBlank() } }.toMutableList()
    }

    fun addPendingWorldBulletin(flagsObj: JSONObject, bulletin: String) {
        val clean = bulletin.trim()
        if (clean.isBlank()) return
        val list = getPendingWorldBulletins(flagsObj)
        if (list.none { it.equals(clean, ignoreCase = true) }) {
            list.add(clean)
            flagsObj.put("pendingWorldBulletins", JSONArray(list.takeLast(10)))
        }
    }

    fun drainPendingWorldBulletins(flagsObj: JSONObject): List<String> {
        val list = getPendingWorldBulletins(flagsObj)
        flagsObj.remove("pendingWorldBulletins")
        return list
    }

    data class RepGiftCapRecord(
        val lastDay: Int = 0,
        val dayGain: Int = 0,
        val lifetimeGain: Int = 0
    )

    fun getRepGiftCap(flagsObj: JSONObject, npcId: String): RepGiftCapRecord {
        val root = flagsObj.optJSONObject("repGiftCaps") ?: return RepGiftCapRecord()
        val obj = root.optJSONObject(npcId) ?: return RepGiftCapRecord()
        return RepGiftCapRecord(
            lastDay = obj.optInt("lastDay", 0),
            dayGain = obj.optInt("dayGain", 0),
            lifetimeGain = obj.optInt("lifetimeGain", 0)
        )
    }

    fun setRepGiftCap(flagsObj: JSONObject, npcId: String, record: RepGiftCapRecord) {
        if (npcId.isBlank()) return
        val root = flagsObj.optJSONObject("repGiftCaps") ?: JSONObject()
        val obj = JSONObject().apply {
            put("lastDay", record.lastDay)
            put("dayGain", record.dayGain)
            put("lifetimeGain", record.lifetimeGain)
        }
        root.put(npcId, obj)
        flagsObj.put("repGiftCaps", root)
    }

    fun getServiceRefusals(flagsObj: JSONObject): MutableSet<String> {
        val arr = flagsObj.optJSONArray("serviceRefusals") ?: return mutableSetOf()
        return (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { s -> s.isNotBlank() } }.toMutableSet()
    }

    fun addServiceRefusal(flagsObj: JSONObject, npcId: String) {
        val clean = npcId.trim()
        if (clean.isBlank()) return
        val set = getServiceRefusals(flagsObj)
        set.add(clean)
        flagsObj.put("serviceRefusals", JSONArray(set.toList()))
    }

    fun removeServiceRefusal(flagsObj: JSONObject, npcId: String) {
        val set = getServiceRefusals(flagsObj)
        if (set.remove(npcId.trim())) {
            if (set.isEmpty()) flagsObj.remove("serviceRefusals")
            else flagsObj.put("serviceRefusals", JSONArray(set.toList()))
        }
    }

    fun getFactionAmbushCooldowns(flagsObj: JSONObject): MutableMap<String, Int> {
        val obj = flagsObj.optJSONObject("factionAmbushCooldowns") ?: return mutableMapOf()
        val out = LinkedHashMap<String, Int>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.optInt(k, 0)
            if (k.isNotBlank() && v > 0) out[k] = v
        }
        return out
    }

    fun setFactionAmbushCooldown(flagsObj: JSONObject, factionId: String, untilDay: Int) {
        if (factionId.isBlank()) return
        val obj = flagsObj.optJSONObject("factionAmbushCooldowns") ?: JSONObject()
        obj.put(factionId, untilDay.coerceAtLeast(0))
        flagsObj.put("factionAmbushCooldowns", obj)
    }

    fun getQuestDeclinedUntilDay(flagsObj: JSONObject): MutableMap<String, Int> {
        val obj = flagsObj.optJSONObject("questDeclinedUntilDay") ?: return mutableMapOf()
        val out = LinkedHashMap<String, Int>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.optInt(k, 0)
            if (k.isNotBlank() && v > 0) out[k] = v
        }
        return out
    }

    fun setQuestDeclinedUntilDay(flagsObj: JSONObject, questId: String, untilDay: Int) {
        if (questId.isBlank()) return
        val obj = flagsObj.optJSONObject("questDeclinedUntilDay") ?: JSONObject()
        if (untilDay <= 0) obj.remove(questId) else obj.put(questId, untilDay)
        if (obj.length() == 0) flagsObj.remove("questDeclinedUntilDay")
        else flagsObj.put("questDeclinedUntilDay", obj)
    }

    fun getLocationHeat(flagsObj: JSONObject, locationId: String): Int {
        val obj = flagsObj.optJSONObject("locationHeat") ?: return 0
        return obj.optInt(locationId, 0).coerceAtLeast(0)
    }

    fun setLocationHeat(flagsObj: JSONObject, locationId: String, heat: Int) {
        if (locationId.isBlank()) return
        val obj = flagsObj.optJSONObject("locationHeat") ?: JSONObject()
        if (heat <= 0) obj.remove(locationId) else obj.put(locationId, heat.coerceAtMost(5))
        if (obj.length() == 0) flagsObj.remove("locationHeat")
        else flagsObj.put("locationHeat", obj)
    }

    fun getNpcAvoidingUntilDay(flagsObj: JSONObject, npcId: String): Int {
        val obj = flagsObj.optJSONObject("npcAvoidingUntilDay") ?: return 0
        return obj.optInt(npcId, 0).coerceAtLeast(0)
    }

    fun setNpcAvoidingUntilDay(flagsObj: JSONObject, npcId: String, untilDay: Int) {
        if (npcId.isBlank()) return
        val obj = flagsObj.optJSONObject("npcAvoidingUntilDay") ?: JSONObject()
        if (untilDay <= 0) obj.remove(npcId) else obj.put(npcId, untilDay)
        if (obj.length() == 0) flagsObj.remove("npcAvoidingUntilDay")
        else flagsObj.put("npcAvoidingUntilDay", obj)
    }

    fun getLastTurnLedgerNpcIds(flagsObj: JSONObject): Set<String> {
        val arr = flagsObj.optJSONArray("lastTurnLedgerNpcIds") ?: return emptySet()
        return (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { s -> s.isNotBlank() } }.toSet()
    }

    fun setLastTurnLedgerNpcIds(flagsObj: JSONObject, npcIds: Set<String>) {
        if (npcIds.isEmpty()) flagsObj.remove("lastTurnLedgerNpcIds")
        else flagsObj.put("lastTurnLedgerNpcIds", JSONArray(npcIds.toList()))
    }
}

data class OneShotResult(
    val oneShotId: String,
    val status: String, // SOLVED or FAILED
    val endingId: String,
    val summary: String,
    val discoveredClueIds: List<String> = emptyList(),
    val npcAttitudeDeltas: Map<String, Int> = emptyMap(),
    val worldFacts: List<String> = emptyList(),
    val turnsTaken: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("oneShotId", oneShotId)
        put("status", status)
        put("endingId", endingId)
        put("summary", summary)
        put("discoveredClueIds", JSONArray(discoveredClueIds))
        val attObj = JSONObject()
        npcAttitudeDeltas.forEach { (k, v) -> attObj.put(k, v) }
        put("npcAttitudeDeltas", attObj)
        put("worldFacts", JSONArray(worldFacts))
        put("turnsTaken", turnsTaken)
    }

    companion object {
        fun fromJson(o: JSONObject?): OneShotResult? {
            if (o == null) return null
            val id = o.optString("oneShotId").trim()
            val status = o.optString("status").trim()
            if (id.isBlank() || status.isBlank()) return null
            val cluesArr = o.optJSONArray("discoveredClueIds")
            val clues = if (cluesArr != null) {
                (0 until cluesArr.length()).mapNotNull { cluesArr.optString(it).takeIf { s -> s.isNotBlank() } }
            } else emptyList()
            val attObj = o.optJSONObject("npcAttitudeDeltas")
            val deltas = LinkedHashMap<String, Int>()
            if (attObj != null) {
                val keys = attObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    deltas[k] = attObj.optInt(k, 0)
                }
            }
            val factsArr = o.optJSONArray("worldFacts")
            val facts = if (factsArr != null) {
                (0 until factsArr.length()).mapNotNull { factsArr.optString(it).takeIf { s -> s.isNotBlank() } }
            } else emptyList()
            return OneShotResult(
                oneShotId = id,
                status = status,
                endingId = o.optString("endingId"),
                summary = o.optString("summary"),
                discoveredClueIds = clues,
                npcAttitudeDeltas = deltas,
                worldFacts = facts,
                turnsTaken = o.optInt("turnsTaken", 0)
            )
        }
    }
}

enum class ChatInteractionMode {
    NARRATION,
    CONVERSATION;

    companion object {
        fun parse(raw: String?): ChatInteractionMode =
            values().firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: NARRATION
    }
}

data class ConversationModeState(
    val mode: ChatInteractionMode = ChatInteractionMode.NARRATION,
    val activeNpcId: String? = null,
    val activeNpcName: String? = null,
    val transcript: List<String> = emptyList(),
    val revealedFacts: Set<String> = emptySet(),
    val noNewFactStreak: Int = 0,
    val lastConversationSummary: String = "",
    val pressedTopicCounts: Map<String, Int> = emptyMap(),
    val coveredTopics: List<String> = emptyList(),
    val responsePairsCount: Int = 0,
    val tempAttitudeDelta: Int = 0,
    val tempMoodNote: String = "",
    val startedEventCount: Int = 0,
    val startedAtDay: Int = 0,
    val startedAtMinute: Int = 0,
    val startedLastEventId: String = "",
    val startedLocationId: String = "",
    val startedPresentNpcIds: Set<String> = emptySet()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("mode", mode.name)
        put("activeNpcId", activeNpcId.orEmpty())
        put("activeNpcName", activeNpcName.orEmpty())
        put("transcript", JSONArray(transcript))
        put("revealedFacts", JSONArray(revealedFacts.toList()))
        put("noNewFactStreak", noNewFactStreak)
        put("lastConversationSummary", lastConversationSummary)
        if (pressedTopicCounts.isNotEmpty()) {
            val mapObj = JSONObject()
            pressedTopicCounts.forEach { (k, v) -> mapObj.put(k, v) }
            put("pressedTopicCounts", mapObj)
        }
        if (coveredTopics.isNotEmpty()) {
            put("coveredTopics", JSONArray(coveredTopics))
        }
        if (responsePairsCount != 0) put("responsePairsCount", responsePairsCount)
        if (tempAttitudeDelta != 0) put("tempAttitudeDelta", tempAttitudeDelta)
        if (tempMoodNote.isNotBlank()) put("tempMoodNote", tempMoodNote)
        if (startedEventCount > 0) put("startedEventCount", startedEventCount)
        if (startedAtDay > 0) put("startedAtDay", startedAtDay)
        if (startedAtMinute > 0) put("startedAtMinute", startedAtMinute)
        if (startedLastEventId.isNotBlank()) put("startedLastEventId", startedLastEventId)
        if (startedLocationId.isNotBlank()) put("startedLocationId", startedLocationId)
        if (startedPresentNpcIds.isNotEmpty()) put("startedPresentNpcIds", JSONArray(startedPresentNpcIds.toList()))
    }

    companion object {
        fun fromJson(o: JSONObject): ConversationModeState {
            val tArr = o.optJSONArray("transcript") ?: JSONArray()
            val rArr = o.optJSONArray("revealedFacts") ?: JSONArray()
            val npcId = o.optString("activeNpcId").trim().takeIf { it.isNotBlank() }
            val npcName = o.optString("activeNpcName").trim().takeIf { it.isNotBlank() }
            val pressedMap = mutableMapOf<String, Int>()
            o.optJSONObject("pressedTopicCounts")?.let { mObj ->
                val keys = mObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = mObj.optInt(k, 0)
                    if (k.isNotBlank() && v > 0) pressedMap[k] = v
                }
            }
            val cArr = o.optJSONArray("coveredTopics") ?: JSONArray()
            val covered = (0 until cArr.length()).mapNotNull { cArr.optString(it).takeIf { s -> s.isNotBlank() } }
            val pArr = o.optJSONArray("startedPresentNpcIds") ?: JSONArray()
            val startedPresent = (0 until pArr.length()).mapNotNull { pArr.optString(it).takeIf { s -> s.isNotBlank() } }.toSet()
            return ConversationModeState(
                mode = ChatInteractionMode.parse(o.optString("mode")),
                activeNpcId = npcId,
                activeNpcName = npcName,
                transcript = (0 until tArr.length()).mapNotNull { tArr.optString(it).takeIf { s -> s.isNotBlank() } },
                revealedFacts = (0 until rArr.length()).mapNotNull { rArr.optString(it).takeIf { s -> s.isNotBlank() } }.toSet(),
                noNewFactStreak = o.optInt("noNewFactStreak", 0),
                lastConversationSummary = o.optString("lastConversationSummary").trim(),
                pressedTopicCounts = pressedMap,
                coveredTopics = covered,
                responsePairsCount = o.optInt("responsePairsCount", 0),
                tempAttitudeDelta = o.optInt("tempAttitudeDelta", 0),
                tempMoodNote = o.optString("tempMoodNote").trim(),
                startedEventCount = o.optInt("startedEventCount", 0),
                startedAtDay = o.optInt("startedAtDay", 0),
                startedAtMinute = o.optInt("startedAtMinute", 0),
                startedLastEventId = o.optString("startedLastEventId").trim(),
                startedLocationId = o.optString("startedLocationId").trim(),
                startedPresentNpcIds = startedPresent
            )
        }
    }
}

data class PendingTamperSpec(
    val targetClueRosterIds: List<String>,
    val executeAtTurn: Int,
    val sourceNpcId: String,
    val eventText: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("targetClueRosterIds", JSONArray(targetClueRosterIds))
        put("executeAtTurn", executeAtTurn)
        put("sourceNpcId", sourceNpcId)
        put("eventText", eventText)
    }

    companion object {
        fun fromJson(o: JSONObject?): PendingTamperSpec? {
            if (o == null) return null
            val arr = o.optJSONArray("targetClueRosterIds") ?: JSONArray()
            val targets = (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
            if (targets.isEmpty()) return null
            return PendingTamperSpec(
                targetClueRosterIds = targets,
                executeAtTurn = o.optInt("executeAtTurn", 0),
                sourceNpcId = o.optString("sourceNpcId").trim(),
                eventText = o.optString("eventText").trim()
            )
        }
    }
}

data class BriefingCrewMember(
    val npcId: String,
    val name: String,
    val jobSummary: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("npcId", npcId)
        put("name", name)
        put("jobSummary", jobSummary)
    }

    companion object {
        fun fromJson(o: JSONObject?): BriefingCrewMember? {
            if (o == null) return null
            val name = o.optString("name").trim()
            if (name.isBlank()) return null
            return BriefingCrewMember(
                npcId = o.optString("npcId").trim(),
                name = name,
                jobSummary = o.optString("jobSummary").trim()
            )
        }
    }
}

data class BriefingPlanStep(
    val stepIndex: Int,
    val text: String,
    val completionClueGroup: String = "",
    val completionClueGroupsAny: List<String> = emptyList(),
    val completionFlag: String = "",
    val completionJobId: String = "",
    val completeOnEnding: Boolean = false,
    val completed: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("stepIndex", stepIndex)
        put("text", text)
        if (completionClueGroup.isNotBlank()) put("completionClueGroup", completionClueGroup)
        if (completionClueGroupsAny.isNotEmpty()) put("completionClueGroupsAny", JSONArray(completionClueGroupsAny))
        if (completionFlag.isNotBlank()) put("completionFlag", completionFlag)
        if (completionJobId.isNotBlank()) put("completionJobId", completionJobId)
        if (completeOnEnding) put("completeOnEnding", true)
        put("completed", completed)
    }

    companion object {
        fun fromJson(o: JSONObject?): BriefingPlanStep? {
            if (o == null) return null
            val text = o.optString("text").trim()
            if (text.isBlank()) return null
            val anyArr = o.optJSONArray("completionClueGroupsAny")
            val anyList = if (anyArr != null) {
                (0 until anyArr.length()).mapNotNull { anyArr.optString(it).trim().takeIf { s -> s.isNotBlank() } }
            } else emptyList()
            return BriefingPlanStep(
                stepIndex = o.optInt("stepIndex", 1),
                text = text,
                completionClueGroup = o.optString("completionClueGroup").trim(),
                completionClueGroupsAny = anyList,
                completionFlag = o.optString("completionFlag").trim(),
                completionJobId = o.optString("completionJobId").trim(),
                completeOnEnding = o.optBoolean("completeOnEnding", false),
                completed = o.optBoolean("completed", false)
            )
        }
    }
}

data class OneShotBriefing(
    val questId: String,
    val target: String,
    val exitOrRendezvous: String,
    val successCondition: String,
    val crew: List<BriefingCrewMember> = emptyList(),
    val planSteps: List<BriefingPlanStep> = emptyList(),
    val ruleNote: String = "",
    val evidenceCountingSet: List<String> = emptyList(),
    val evidenceTargetCount: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("questId", questId)
        put("target", target)
        put("exitOrRendezvous", exitOrRendezvous)
        put("successCondition", successCondition)
        put("crew", JSONArray().apply { crew.forEach { put(it.toJson()) } })
        put("planSteps", JSONArray().apply { planSteps.forEach { put(it.toJson()) } })
        if (ruleNote.isNotBlank()) put("ruleNote", ruleNote)
        if (evidenceCountingSet.isNotEmpty()) put("evidenceCountingSet", JSONArray(evidenceCountingSet))
        if (evidenceTargetCount > 0) put("evidenceTargetCount", evidenceTargetCount)
    }

    companion object {
        fun fromJson(o: JSONObject?): OneShotBriefing? {
            if (o == null) return null
            val questId = o.optString("questId").trim()
            if (questId.isBlank()) return null
            val crewArr = o.optJSONArray("crew") ?: JSONArray()
            val stepsArr = o.optJSONArray("planSteps") ?: JSONArray()
            val evArr = o.optJSONArray("evidenceCountingSet")
            val evSet = if (evArr != null) {
                (0 until evArr.length()).mapNotNull { evArr.optString(it).trim().takeIf { s -> s.isNotBlank() } }
            } else emptyList()
            return OneShotBriefing(
                questId = questId,
                target = o.optString("target").trim(),
                exitOrRendezvous = o.optString("exitOrRendezvous").trim(),
                successCondition = o.optString("successCondition").trim(),
                crew = (0 until crewArr.length()).mapNotNull { BriefingCrewMember.fromJson(crewArr.optJSONObject(it)) },
                planSteps = (0 until stepsArr.length()).mapNotNull { BriefingPlanStep.fromJson(stepsArr.optJSONObject(it)) }
                    .sortedBy { it.stepIndex },
                ruleNote = o.optString("ruleNote").trim(),
                evidenceCountingSet = evSet,
                evidenceTargetCount = o.optInt("evidenceTargetCount", 0)
            )
        }
    }
}

data class AllyJobSpec(
    val allyId: String,
    val jobId: String,
    val skill: String,
    val bonus: Int = 2,
    val homeTaskLocationId: String,
    val autonomous: Boolean = true,
    val requiresPresence: Boolean = true,
    val dc: Int = 12,
    val targetClueId: String = "",
    val unlockClueGroup: String = "",
    val setFlagOnSuccess: String = "",
    val partialFlagOnNearMiss: String = "",
    val description: String = "",
    val grantItemOnSuccess: String = "",
    val requiredRevealedFactId: String = "",
    val requiresClueGroup: String = "",
    val onlyOnBell: Int = 0,
    val repeatablePerBell: Boolean = false,
    val noRoll: Boolean = false,
    val alertDeltaOnSuccess: Int = 0,
    val alertOnceFlag: String = "",
    val customSuccessMessage: String = "",
    val dcOverride: Int = 0,
    val immediate: Boolean = false,
    val oncePerBell: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("allyId", allyId)
        put("jobId", jobId)
        put("skill", skill)
        put("bonus", bonus)
        put("homeTaskLocationId", homeTaskLocationId)
        put("autonomous", autonomous)
        put("requiresPresence", requiresPresence)
        put("dc", dc)
        if (targetClueId.isNotBlank()) put("targetClueId", targetClueId)
        if (unlockClueGroup.isNotBlank()) put("unlockClueGroup", unlockClueGroup)
        if (setFlagOnSuccess.isNotBlank()) put("setFlagOnSuccess", setFlagOnSuccess)
        if (partialFlagOnNearMiss.isNotBlank()) put("partialFlagOnNearMiss", partialFlagOnNearMiss)
        if (description.isNotBlank()) put("description", description)
        if (grantItemOnSuccess.isNotBlank()) put("grantItemOnSuccess", grantItemOnSuccess)
        if (requiredRevealedFactId.isNotBlank()) put("requiredRevealedFactId", requiredRevealedFactId)
        if (requiresClueGroup.isNotBlank()) put("requiresClueGroup", requiresClueGroup)
        if (onlyOnBell > 0) put("onlyOnBell", onlyOnBell)
        if (repeatablePerBell) put("repeatablePerBell", true)
        if (noRoll) put("noRoll", true)
        if (alertDeltaOnSuccess != 0) put("alertDeltaOnSuccess", alertDeltaOnSuccess)
        if (alertOnceFlag.isNotBlank()) put("alertOnceFlag", alertOnceFlag)
        if (customSuccessMessage.isNotBlank()) put("customSuccessMessage", customSuccessMessage)
        if (dcOverride > 0) put("dcOverride", dcOverride)
        if (immediate) put("immediate", true)
        if (oncePerBell) put("oncePerBell", true)
    }

    companion object {
        fun fromJson(o: JSONObject?): AllyJobSpec? {
            if (o == null) return null
            val allyId = o.optString("allyId").trim()
            val jobId = o.optString("jobId").trim()
            if (allyId.isBlank() || jobId.isBlank()) return null
            return AllyJobSpec(
                allyId = allyId,
                jobId = jobId,
                skill = o.optString("skill").trim().ifBlank { "Investigation" },
                bonus = o.optInt("bonus", 2),
                homeTaskLocationId = o.optString("homeTaskLocationId").trim(),
                autonomous = o.optBoolean("autonomous", true),
                requiresPresence = o.optBoolean("requiresPresence", true),
                dc = o.optInt("dc", 12),
                targetClueId = o.optString("targetClueId").trim(),
                unlockClueGroup = o.optString("unlockClueGroup").trim(),
                setFlagOnSuccess = o.optString("setFlagOnSuccess").trim(),
                partialFlagOnNearMiss = o.optString("partialFlagOnNearMiss").trim(),
                description = o.optString("description").trim(),
                grantItemOnSuccess = o.optString("grantItemOnSuccess").trim(),
                requiredRevealedFactId = o.optString("requiredRevealedFactId").trim(),
                requiresClueGroup = o.optString("requiresClueGroup").trim(),
                onlyOnBell = o.optInt("onlyOnBell", 0),
                repeatablePerBell = o.optBoolean("repeatablePerBell", false),
                noRoll = o.optBoolean("noRoll", false),
                alertDeltaOnSuccess = o.optInt("alertDeltaOnSuccess", 0),
                alertOnceFlag = o.optString("alertOnceFlag").trim(),
                customSuccessMessage = o.optString("customSuccessMessage").trim(),
                dcOverride = o.optInt("dcOverride", 0),
                immediate = o.optBoolean("immediate", false),
                oncePerBell = o.optBoolean("oncePerBell", false)
            )
        }
    }
}

enum class AllyTaskStatus {
    ORDERED,
    IN_PROGRESS,
    DONE,
    FAILED;

    companion object {
        fun parse(raw: String?): AllyTaskStatus =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: ORDERED
    }
}

data class AllyTask(
    val id: String,
    val allyId: String,
    val jobId: String,
    val targetClueId: String = "",
    val locationId: String = "",
    val orderedTurn: Int = 0,
    val dueBell: Int = 1,
    val status: AllyTaskStatus = AllyTaskStatus.ORDERED,
    val dcPenaltyBonus: Int = 0,
    val progressNotes: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("allyId", allyId)
        put("jobId", jobId)
        if (targetClueId.isNotBlank()) put("targetClueId", targetClueId)
        if (locationId.isNotBlank()) put("locationId", locationId)
        put("orderedTurn", orderedTurn)
        put("dueBell", dueBell)
        put("status", status.name)
        if (dcPenaltyBonus != 0) put("dcPenaltyBonus", dcPenaltyBonus)
        if (progressNotes.isNotBlank()) put("progressNotes", progressNotes)
    }

    companion object {
        fun fromJson(o: JSONObject?): AllyTask? {
            if (o == null) return null
            val allyId = o.optString("allyId").trim()
            val jobId = o.optString("jobId").trim()
            if (allyId.isBlank() || jobId.isBlank()) return null
            return AllyTask(
                id = o.optString("id").trim().ifBlank { "${allyId}_${jobId}" },
                allyId = allyId,
                jobId = jobId,
                targetClueId = o.optString("targetClueId").trim(),
                locationId = o.optString("locationId").trim(),
                orderedTurn = o.optInt("orderedTurn", 0),
                dueBell = o.optInt("dueBell", 1),
                status = AllyTaskStatus.parse(o.optString("status")),
                dcPenaltyBonus = o.optInt("dcPenaltyBonus", 0),
                progressNotes = o.optString("progressNotes").trim()
            )
        }
    }
}

data class PendingAllyHelp(
    val helpedAllyId: String,
    val jobId: String,
    val expiresBell: Int
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("helpedAllyId", helpedAllyId)
        put("jobId", jobId)
        put("expiresBell", expiresBell)
    }

    companion object {
        fun fromJson(o: JSONObject?): PendingAllyHelp? {
            if (o == null) return null
            val allyId = o.optString("helpedAllyId").trim()
            val jobId = o.optString("jobId").trim()
            if (allyId.isBlank() || jobId.isBlank()) return null
            return PendingAllyHelp(
                helpedAllyId = allyId,
                jobId = jobId,
                expiresBell = o.optInt("expiresBell", 99)
            )
        }
    }
}

data class AllyTurnOutcome(
    val allyId: String,
    val allyName: String,
    val jobId: String,
    val locationId: String,
    val rolled: Int,
    val bonus: Int,
    val total: Int,
    val dc: Int,
    val usedAdvantage: Boolean,
    val status: AllyTaskStatus,
    val summary: String
)
