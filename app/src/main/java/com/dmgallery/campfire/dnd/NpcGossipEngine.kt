package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.NpcRoutineEngine
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

// =========================================================================
// Step 3 (Slice 3.3): Deterministic NPC Overhear & Gossip Simulation
// Zero LLM calls per NPC pair. Runs in both open-world play AND inside
// CLOSED_CIRCLE episodes so co-located NPCs share overheard news.
// =========================================================================

enum class SecretKind {
    CLUE_DISCUSSED,
    FACT_REVEALED,
    WITNESSED_COMBAT,
    FORMAL_ARREST,
    FAILED_STEALTH_OR_THEFT,
    FACTION_DEAL,
    BETRAYAL;

    companion object {
        fun parse(raw: String?): SecretKind =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: FACT_REVEALED
    }
}

data class WorldSecret(
    val id: String,
    val kind: SecretKind,
    val summary: String,
    val originLocationId: String,
    val createdDay: Int,
    val createdMinute: Int,
    val subjectFactionId: String = "",
    val subjectNpcId: String = "",
    val knownByNpcIds: Set<String> = emptySet(),
    val hopCount: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("kind", kind.name)
        put("summary", summary)
        put("originLocationId", originLocationId)
        put("createdDay", createdDay)
        put("createdMinute", createdMinute)
        if (subjectFactionId.isNotBlank()) put("subjectFactionId", subjectFactionId)
        if (subjectNpcId.isNotBlank()) put("subjectNpcId", subjectNpcId)
        put("knownByNpcIds", JSONArray(knownByNpcIds.sorted()))
        if (hopCount > 0) put("hopCount", hopCount)
    }

    companion object {
        fun fromJson(o: JSONObject?): WorldSecret? {
            if (o == null) return null
            val id = o.optString("id").trim()
            val summary = o.optString("summary").trim()
            if (id.isBlank() || summary.isBlank()) return null
            val knownArr = o.optJSONArray("knownByNpcIds")
            val known = LinkedHashSet<String>()
            if (knownArr != null) {
                for (i in 0 until knownArr.length()) {
                    val v = knownArr.optString(i).trim()
                    if (v.isNotBlank()) known.add(v)
                }
            }
            return WorldSecret(
                id = id,
                kind = SecretKind.parse(o.optString("kind")),
                summary = summary,
                originLocationId = o.optString("originLocationId").trim(),
                createdDay = o.optInt("createdDay", 1),
                createdMinute = o.optInt("createdMinute", 480),
                subjectFactionId = o.optString("subjectFactionId").trim(),
                subjectNpcId = o.optString("subjectNpcId").trim(),
                knownByNpcIds = known,
                hopCount = o.optInt("hopCount", 0).coerceAtLeast(0)
            )
        }
    }
}

object NpcGossipEngine {

    const val MAX_WORLD_SECRETS = 32
    const val MAX_NEW_SHARES_PER_NPC_PER_TICK = 2
    private const val FLAGS_KEY = "worldSecrets"

    fun getWorldSecrets(flagsObj: JSONObject): MutableList<WorldSecret> {
        val arr = flagsObj.optJSONArray(FLAGS_KEY) ?: return mutableListOf()
        val out = mutableListOf<WorldSecret>()
        for (i in 0 until arr.length()) {
            WorldSecret.fromJson(arr.optJSONObject(i))?.let { out.add(it) }
        }
        return out
    }

    fun setWorldSecrets(flagsObj: JSONObject, secrets: List<WorldSecret>) {
        if (secrets.isEmpty()) {
            flagsObj.remove(FLAGS_KEY)
            return
        }
        val capped = secrets.takeLast(MAX_WORLD_SECRETS)
        val arr = JSONArray()
        capped.forEach { arr.put(it.toJson()) }
        flagsObj.put(FLAGS_KEY, arr)
    }

    /**
     * Returns true when [npc] is present, talkable (`ALIVE` or `DETAINED`), and currently awake
     * so they can overhear room events and exchange gossip with co-located NPCs.
     */
    internal fun isAwakeAndListening(flagsObj: JSONObject, npc: NpcEntity, minuteOfDay: Int): Boolean {
        if (!npc.isPresentAndTalkable()) return false
        val activeEp = NestedFlagsCodec.getActiveEpisode(flagsObj)
        if (activeEp != null && !activeEp.completed &&
            activeEp.isolationMode == EpisodeIsolationMode.CLOSED_CIRCLE &&
            activeEp.isSlotBoundNpc(npc.id)
        ) {
            return true
        }
        return !NpcRoutineEngine.isNpcCurrentlySleeping(flagsObj, npc, minuteOfDay)
    }

    /**
     * Records a public action or public conversation reveal in [locationId].
     * Every awake, talkable (`ALIVE` or `DETAINED`) bystander in [locationId] not in [excludeNpcIds]
     * overhears the event and is added to [WorldSecret.knownByNpcIds].
     *
     * Returns `null` without creating a secret if nobody overheard it and [extraInitialKnowers] is empty
     * (e.g., a private 1-on-1 conversation with no bystanders).
     */
    suspend fun recordRoomEvent(
        repo: StoryRepository,
        campaignId: String,
        locationId: String,
        kind: SecretKind,
        summary: String,
        excludeNpcIds: Set<String> = emptySet(),
        subjectFactionId: String = "",
        subjectNpcId: String = "",
        extraInitialKnowers: Set<String> = emptySet()
    ): WorldSecret? {
        val cleanSummary = DndJournal.scrubPlayerMetaTerms(summary).take(180).trim()
        val loc = locationId.trim()
        if (cleanSummary.isBlank() || loc.isBlank()) return null

        var recorded: WorldSecret? = null
        repo.withStateLock(campaignId) {
            val state = repo.storyDao.getState(campaignId) ?: return@withStateLock
            val flagsObj = runCatching { JSONObject(state.flags) }.getOrNull() ?: JSONObject()
            val allNpcs = repo.storyDao.getNpcs(campaignId)
            recorded = recordRoomEventLocked(
                state = state,
                flagsObj = flagsObj,
                allNpcs = allNpcs,
                locationId = loc,
                kind = kind,
                summary = cleanSummary,
                excludeNpcIds = excludeNpcIds,
                subjectFactionId = subjectFactionId,
                subjectNpcId = subjectNpcId,
                extraInitialKnowers = extraInitialKnowers
            )
            if (recorded != null) {
                repo.storyDao.saveState(state.copy(flags = flagsObj.toString()))
            }
        }
        return recorded
    }

    internal fun recordRoomEventLocked(
        state: StoryStateEntity,
        flagsObj: JSONObject,
        allNpcs: List<NpcEntity>,
        locationId: String,
        kind: SecretKind,
        summary: String,
        excludeNpcIds: Set<String> = emptySet(),
        subjectFactionId: String = "",
        subjectNpcId: String = "",
        extraInitialKnowers: Set<String> = emptySet()
    ): WorldSecret? {
        val bystanders = allNpcs.filter { npc ->
            npc.id !in excludeNpcIds &&
                npc.lastSeenLocationId.ifBlank { npc.homeLocationId } == locationId &&
                isAwakeAndListening(flagsObj, npc, state.minuteOfDay)
        }.map { it.id }

        val initialKnowers = LinkedHashSet<String>().apply {
            addAll(bystanders)
            addAll(extraInitialKnowers.filter { it.isNotBlank() })
        }
        if (initialKnowers.isEmpty()) return null

        val secrets = getWorldSecrets(flagsObj)
        val existingIdx = secrets.indexOfFirst {
            it.kind == kind &&
                it.originLocationId == locationId &&
                it.summary.equals(summary, ignoreCase = true)
        }
        val result = if (existingIdx >= 0) {
            val merged = secrets[existingIdx].copy(
                knownByNpcIds = secrets[existingIdx].knownByNpcIds + initialKnowers
            )
            secrets[existingIdx] = merged
            merged
        } else {
            val created = WorldSecret(
                id = "sec_${UUID.randomUUID().toString().take(8)}",
                kind = kind,
                summary = summary,
                originLocationId = locationId,
                createdDay = state.day,
                createdMinute = state.minuteOfDay,
                subjectFactionId = subjectFactionId.trim(),
                subjectNpcId = subjectNpcId.trim(),
                knownByNpcIds = initialKnowers,
                hopCount = 0
            )
            secrets.add(created)
            created
        }
        setWorldSecrets(flagsObj, secrets)
        return result
    }

    /**
     * Deterministic gossip propagation step run on positive time advances in BOTH open-world play
     * and inside [EpisodeIsolationMode.CLOSED_CIRCLE] episodes (0 LLM calls).
     *
     * Awake, talkable (`ALIVE` or `DETAINED`) NPCs sharing the same room share secrets they know
     * with co-located roommates (up to [MAX_NEW_SHARES_PER_NPC_PER_TICK] new secrets learned per NPC
     * per tick). `DETAINED` NPCs stay in their holding room without roaming and still share with
     * anyone sharing that room.
     *
     * Returns the number of new `(npc, secret)` shares propagated.
     */
    suspend fun propagateGossipOnTimeAdvance(
        repo: StoryRepository,
        campaignId: String,
        deltaMinutes: Int = 10
    ): Int {
        if (deltaMinutes <= 0) return 0
        var totalShares = 0
        repo.withStateLock(campaignId) {
            val state = repo.storyDao.getState(campaignId) ?: return@withStateLock
            val flagsObj = runCatching { JSONObject(state.flags) }.getOrNull() ?: JSONObject()
            val secrets = getWorldSecrets(flagsObj)
            if (secrets.isEmpty()) return@withStateLock

            val allNpcs = repo.storyDao.getNpcs(campaignId)
            val awakeByRoom = allNpcs
                .filter { isAwakeAndListening(flagsObj, it, state.minuteOfDay) }
                .groupBy { it.lastSeenLocationId.ifBlank { it.homeLocationId } }
                .filterKeys { it.isNotBlank() }

            val learnedCountByNpc = HashMap<String, Int>()
            var changed = false

            for ((_, roomNpcs) in awakeByRoom) {
                if (roomNpcs.size < 2) continue
                val roomNpcIds = roomNpcs.map { it.id }.toSet()

                for (i in secrets.indices) {
                    val sec = secrets[i]
                    val hasTellerInRoom = sec.knownByNpcIds.any { it in roomNpcIds }
                    if (!hasTellerInRoom) continue

                    val newlyLearned = LinkedHashSet<String>()
                    for (listener in roomNpcs) {
                        if (listener.id in sec.knownByNpcIds) continue
                        val learnedSoFar = learnedCountByNpc[listener.id] ?: 0
                        if (learnedSoFar >= MAX_NEW_SHARES_PER_NPC_PER_TICK) continue
                        newlyLearned.add(listener.id)
                        learnedCountByNpc[listener.id] = learnedSoFar + 1
                    }
                    if (newlyLearned.isNotEmpty()) {
                        secrets[i] = sec.copy(
                            knownByNpcIds = sec.knownByNpcIds + newlyLearned,
                            hopCount = sec.hopCount + 1
                        )
                        totalShares += newlyLearned.size
                        changed = true
                    }
                }
            }

            if (changed) {
                setWorldSecrets(flagsObj, secrets)
                repo.storyDao.saveState(state.copy(flags = flagsObj.toString()))
            }
        }
        return totalShares
    }

    /**
     * Returns up to [maxFacts] most recent gossip secrets known by [npcId] as ungated [NpcFact]s
     * for [NpcConversationEngine.buildNpcCard]. Never returns secrets [npcId] has not learned.
     */
    fun factsKnownByNpc(
        flagsObj: JSONObject,
        npcId: String,
        maxFacts: Int = 2
    ): List<NpcFact> {
        if (npcId.isBlank() || maxFacts <= 0) return emptyList()
        val secrets = getWorldSecrets(flagsObj)
        return secrets
            .asReversed()
            .filter { npcId in it.knownByNpcIds }
            .take(maxFacts)
            .map { sec ->
                NpcFact(
                    id = "gossip_${sec.id}",
                    text = "Word you heard: ${sec.summary}",
                    revealCondition = null
                )
            }
    }
}
