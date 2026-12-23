package com.dmgallery.campfire

import org.json.JSONObject

data class ArcBeatDraft(
    val idx: Int,
    val beatType: ArcBeatType,
    val text: String,
    val targetLocationName: String = "",
    val targetNpcName: String = "",
    val crawlTopology: CrawlTopology = CrawlTopology.LINEAR_GAUNTLET,
    val targetRoomName: String = "",
    val requiredEntryItem: String = "",
    val rewardItem: String = "",
    val isClimax: Boolean = false
)

data class ArcClueDraft(
    val title: String,
    val text: String,
    val locationOrNpc: String,
    val route: String = "search",
    val beatIdx: Int = 0,
    val prerequisiteClueTitle: String = ""
)

data class ShortArcSpec(
    val title: String,
    val hookSummary: String,
    val factionOrFaithName: String = "",
    val giverNpcName: String = "",
    val startLocationName: String = "",
    val beats: List<ArcBeatDraft> = emptyList(),
    val clues: List<ArcClueDraft> = emptyList(),
    val onSuccess: WorldMutationSpec = WorldMutationSpec(),
    val onFailure: WorldMutationSpec = WorldMutationSpec(),
    val onUnchecked: WorldMutationSpec = WorldMutationSpec()
)

data class ArcHookSpec(
    val title: String,
    val rumorText: String,
    val factionOrFaithName: String = "",
    val targetLocationName: String = "",
    val deadlineDays: Int = 6,
    val onSuccess: WorldMutationSpec = WorldMutationSpec(),
    val onFailure: WorldMutationSpec = WorldMutationSpec(),
    val onUnchecked: WorldMutationSpec = WorldMutationSpec()
)

object NestedArcValidator {

    fun assignNextVoiceArchetype(flagsObj: JSONObject): VoiceArchetype {
        val voices = VoiceArchetype.values()
        val counter = flagsObj.optInt("voiceCounter", 0)
        flagsObj.put("voiceCounter", counter + 1)
        return voices[counter % voices.size]
    }

    fun validateAndRepairArc(
        raw: ShortArcSpec,
        existingLocationNames: List<String>,
        existingNpcNames: List<String>,
        startingInventory: Set<String> = emptySet()
    ): ShortArcSpec {
        val defaultLoc = existingLocationNames.firstOrNull { it.isNotBlank() } ?: "Town Square"
        val defaultNpc = existingNpcNames.firstOrNull { it.isNotBlank() } ?: "Local Contact"

        val repairedBeats = raw.beats.toMutableList()

        // 1. Ensure 4..6 typed beat skeleton
        if (repairedBeats.none { it.beatType == ArcBeatType.INVESTIGATE }) {
            repairedBeats.add(
                0,
                ArcBeatDraft(
                    idx = 0,
                    beatType = ArcBeatType.INVESTIGATE,
                    text = "Investigate leads in $defaultLoc.",
                    targetLocationName = raw.startLocationName.ifBlank { defaultLoc },
                    targetNpcName = raw.giverNpcName.ifBlank { defaultNpc }
                )
            )
        } else if (repairedBeats.first().beatType != ArcBeatType.INVESTIGATE) {
            val invIdx = repairedBeats.indexOfFirst { it.beatType == ArcBeatType.INVESTIGATE }
            val inv = repairedBeats.removeAt(invIdx)
            repairedBeats.add(0, inv)
        }

        if (repairedBeats.none { it.beatType == ArcBeatType.DUNGEON_CRAWL }) {
            val siteName = "${raw.factionOrFaithName.ifBlank { "Enemy" }} Hideout"
            repairedBeats.add(
                ArcBeatDraft(
                    idx = repairedBeats.size,
                    beatType = ArcBeatType.DUNGEON_CRAWL,
                    text = "Infiltrate $siteName and secure the objective.",
                    targetLocationName = siteName,
                    crawlTopology = CrawlTopology.inferFromSiteAndGoal(siteName, raw.hookSummary),
                    targetRoomName = "Inner Sanctum",
                    rewardItem = "Sealed Evidence"
                )
            )
        }

        val firstCrawlIdx = repairedBeats.indexOfFirst { it.beatType == ArcBeatType.DUNGEON_CRAWL }
        if (repairedBeats.none { it.beatType == ArcBeatType.ACQUIRE } && firstCrawlIdx > 0) {
            repairedBeats.add(
                firstCrawlIdx,
                ArcBeatDraft(
                    idx = firstCrawlIdx,
                    beatType = ArcBeatType.ACQUIRE,
                    text = "Obtain a pass or disguise from $defaultNpc.",
                    targetLocationName = defaultLoc,
                    targetNpcName = defaultNpc,
                    rewardItem = ""
                )
            )
        }

        if (repairedBeats.last().beatType != ArcBeatType.TURN_IN) {
            repairedBeats.add(
                ArcBeatDraft(
                    idx = repairedBeats.size,
                    beatType = ArcBeatType.TURN_IN,
                    text = "Report back to ${raw.giverNpcName.ifBlank { defaultNpc }}.",
                    targetLocationName = raw.startLocationName.ifBlank { defaultLoc },
                    targetNpcName = raw.giverNpcName.ifBlank { defaultNpc },
                    isClimax = true
                )
            )
        }

        while (repairedBeats.size > 6) {
            val dropIdx = repairedBeats.indexOfFirst {
                it.beatType == ArcBeatType.INVESTIGATE && it != repairedBeats.first()
            }.takeIf { it > 0 } ?: (repairedBeats.size - 2)
            repairedBeats.removeAt(dropIdx)
        }

        // Re-index and sanitize beat locations/NPCs + Producer-Before-Consumer Item-Flow DAG
        val indexed = repairedBeats.mapIndexed { i, b ->
            val cleanLoc = b.targetLocationName.ifBlank { defaultLoc }
            val cleanNpc = b.targetNpcName.ifBlank { defaultNpc }
            val topology = if (b.beatType == ArcBeatType.DUNGEON_CRAWL) {
                if (b.crawlTopology == CrawlTopology.LINEAR_GAUNTLET &&
                    CrawlTopology.inferFromSiteAndGoal(cleanLoc, b.text) != CrawlTopology.LINEAR_GAUNTLET
                ) {
                    CrawlTopology.inferFromSiteAndGoal(cleanLoc, b.text)
                } else {
                    b.crawlTopology
                }
            } else {
                b.crawlTopology
            }
            b.copy(
                idx = i,
                targetLocationName = cleanLoc,
                targetNpcName = cleanNpc,
                crawlTopology = topology,
                isClimax = b.isClimax || i == repairedBeats.lastIndex
            )
        }.toMutableList()

        val availableItems = startingInventory.map { it.lowercase() }.toMutableSet()
        for (i in indexed.indices) {
            val b = indexed[i]
            val req = b.requiredEntryItem.trim()
            if (req.isNotBlank() && req.lowercase() !in availableItems) {
                // Find a preceding ACQUIRE or DUNGEON_CRAWL producer; if none, attach to beat i-1
                val producerIdx = (i - 1 downTo 0).firstOrNull {
                    indexed[it].beatType == ArcBeatType.ACQUIRE || indexed[it].beatType == ArcBeatType.DUNGEON_CRAWL
                } ?: (i - 1).coerceAtLeast(0)
                if (producerIdx < i) {
                    val producer = indexed[producerIdx]
                    if (producer.rewardItem.isBlank()) {
                        indexed[producerIdx] = producer.copy(rewardItem = req)
                    } else {
                        // Replace missing requirement with what producer actually outputs
                        indexed[i] = b.copy(requiredEntryItem = producer.rewardItem)
                    }
                    availableItems.add(indexed[producerIdx].rewardItem.lowercase())
                }
            }
            if (indexed[i].rewardItem.isNotBlank()) {
                availableItems.add(indexed[i].rewardItem.lowercase())
            }
        }

        // 2. Break any clue prerequisite cycles and guarantee Beat 0 has at least 1 clue
        val cluesByTitle = raw.clues.associateBy { it.title.lowercase() }
        val repairedClues = raw.clues.map { c ->
            val safeBeatIdx = c.beatIdx.coerceIn(0, indexed.lastIndex)
            val prereq = cluesByTitle[c.prerequisiteClueTitle.lowercase()]
            val validPrereq = if (prereq != null &&
                !prereq.title.equals(c.title, ignoreCase = true) &&
                prereq.beatIdx < safeBeatIdx
            ) {
                prereq.title
            } else ""
            c.copy(
                beatIdx = safeBeatIdx,
                locationOrNpc = c.locationOrNpc.ifBlank { indexed[safeBeatIdx].targetLocationName },
                prerequisiteClueTitle = validPrereq
            )
        }.toMutableList()

        if (repairedClues.none { it.beatIdx == 0 }) {
            repairedClues.add(
                0,
                ArcClueDraft(
                    title = "Initial Lead",
                    text = "A clear lead pointing toward ${indexed.getOrNull(1)?.targetNpcName ?: defaultNpc}.",
                    locationOrNpc = indexed[0].targetLocationName,
                    route = "search",
                    beatIdx = 0
                )
            )
        }

        // 3. Ensure non-empty onSuccess, onFailure, and onUnchecked WorldMutationSpec
        val faction = raw.factionOrFaithName
        val cleanSuccess = if (raw.onSuccess.worldFactText.isBlank()) {
            raw.onSuccess.copy(
                factionName = raw.onSuccess.factionName.ifBlank { faction },
                factionInfluenceDelta = if (raw.onSuccess.factionInfluenceDelta == 0) -1 else raw.onSuccess.factionInfluenceDelta,
                worldFactText = "${raw.title} was resolved in the heroes' favor."
            )
        } else raw.onSuccess

        val cleanFailure = if (raw.onFailure.worldFactText.isBlank()) {
            raw.onFailure.copy(
                factionName = raw.onFailure.factionName.ifBlank { faction },
                factionInfluenceDelta = if (raw.onFailure.factionInfluenceDelta == 0) 1 else raw.onFailure.factionInfluenceDelta,
                worldFactText = "${raw.title} ended in failure, strengthening rival forces."
            )
        } else raw.onFailure

        val cleanUnchecked = if (raw.onUnchecked.worldFactText.isBlank()) {
            raw.onUnchecked.copy(
                factionName = raw.onUnchecked.factionName.ifBlank { faction },
                factionInfluenceDelta = 1,
                worldFactText = "${raw.title} went unanswered, letting ${faction.ifBlank { "the threat" }} advance unchecked."
            )
        } else raw.onUnchecked

        return raw.copy(
            title = raw.title.ifBlank { "Unfinished Business" },
            startLocationName = raw.startLocationName.ifBlank { defaultLoc },
            giverNpcName = raw.giverNpcName.ifBlank { defaultNpc },
            beats = indexed,
            clues = repairedClues,
            onSuccess = cleanSuccess,
            onFailure = cleanFailure,
            onUnchecked = cleanUnchecked
        )
    }

    fun validateAndRepairCrawl(raw: DungeonCrawlSpec): DungeonCrawlSpec {
        val targetName = raw.targetRoomName.ifBlank { "${raw.siteName} Inner Sanctum" }
            .let { if (it.matches(Regex("^room\\s*\\d+$", RegexOption.IGNORE_CASE))) "${raw.siteName} Leader's Chamber" else it }

        val rooms = raw.rooms.toMutableList()
        when (raw.topology) {
            CrawlTopology.SINGLE_SITE_ENCOUNTER -> {
                val single = rooms.firstOrNull()?.copy(name = raw.siteName, isObjectiveRoom = true)
                    ?: CrawlRoomSpec("R1", raw.siteName, raw.objectiveText, enemyName = raw.bossName.ifBlank { "Leader" }, enemyCount = 2, isObjectiveRoom = true)
                return raw.copy(targetRoomName = single.name, rooms = listOf(single), edges = emptyList())
            }
            CrawlTopology.EXPLORATION_ROOMS -> {
                while (rooms.size < 4) {
                    val n = rooms.size + 1
                    rooms.add(CrawlRoomSpec("R$n", "${raw.siteName} Wing $n", "Dusty interior chamber.", enemyName = if (n % 2 == 0) "Guard" else "", enemyCount = if (n % 2 == 0) 1 else 0))
                }
                while (rooms.size > 6) rooms.removeAt(rooms.size - 2)
                val last = rooms.lastIndex
                rooms[last] = rooms[last].copy(name = targetName, isObjectiveRoom = true)
                val edges = (0 until last).map { it to (it + 1) }
                return raw.copy(targetRoomName = targetName, rooms = rooms, edges = edges)
            }
            CrawlTopology.LINEAR_GAUNTLET -> {
                while (rooms.size < 3) {
                    val n = rooms.size + 1
                    rooms.add(CrawlRoomSpec("R$n", "${raw.siteName} Passage $n", "Guarded corridor.", enemyName = "Guard", enemyCount = 1, canBypassWhenDisguised = n < 3))
                }
                while (rooms.size > 5) rooms.removeAt(rooms.size - 2)
                val last = rooms.lastIndex
                rooms[last] = rooms[last].copy(name = targetName, isObjectiveRoom = true)
                val edges = (0 until last).map { it to (it + 1) }
                return raw.copy(targetRoomName = targetName, rooms = rooms, edges = edges)
            }
        }
    }
}
