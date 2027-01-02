package com.dmgallery.campfire

import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import com.dmgallery.campfire.dnd.ConsequenceEngine
import com.dmgallery.campfire.dnd.FactionStandingPolicy
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

data class StoryImportSummary(
    val campaignId: String,
    val legacyMode: Boolean,
    val locations: Int = 0,
    val edges: Int = 0,
    val npcs: Int = 0,
    val factions: Int = 0,
    val quests: Int = 0,
    val questSteps: Int = 0,
    val clues: Int = 0,
    val errorReason: String? = null
)

data class StorySyncSummary(
    val campaignId: String,
    val legacyMode: Boolean,
    val tablesToNotesUpdated: Int = 0,
    val notesToTablesAdded: Int = 0
)

data class TimeAdvanceResult(
    val previousDay: Int,
    val previousMinute: Int,
    val newDay: Int,
    val newMinute: Int,
    val deltaMinutes: Int,
    val reason: String,
    val formattedTime: String,
    val dayAdvanced: Int = (newDay - previousDay).coerceAtLeast(0),
    val clockStageAdvanced: Boolean = false,
    val triggeredStageText: String? = null,
    val waveEnemies: String? = null,
    val npcTravelMessages: List<String> = emptyList(),
    val interrupted: Boolean = false,
    val interruptedByEvent: ScheduledWorldEvent? = null,
    val interruptionMessage: String = "",
    val triggeredEffects: List<WorldEffectSpec> = emptyList(),
    val counterNotes: List<String> = emptyList(),
    val spawnedEnemyRole: String? = null,
    val spawnedEnemyCount: Int = 0,
    val phaseDescriptor: String = WorldClockEngine.phaseDescriptor(newMinute),
    val ecologyNotes: List<String> = emptyList(),
    val rivalEventsFired: List<String> = emptyList()
)

data class QuestTriggerOutcome(
    val completedSteps: List<QuestStepEntity> = emptyList(),
    val completedQuests: List<QuestEntity> = emptyList(),
    val expiredQuests: List<QuestEntity> = emptyList(),
    val rewardChatLines: List<String> = emptyList(),
    val totalXpGranted: Int = 0,
    val totalGoldGranted: Int = 0,
    val itemsGranted: List<ItemEntry> = emptyList()
)

data class ScribeValidationOutcome(
    val appliedCount: Int = 0,
    val rejectedReasons: List<String> = emptyList(),
    val newlyVisitedLocation: LocationEntity? = null,
    val newlyMetNpcs: List<NpcEntity> = emptyList(),
    val triggerOutcome: QuestTriggerOutcome = QuestTriggerOutcome(),
    val updatedSheet: CharacterSheet? = null
)

data class ResolvedSettlement(
    val settlement: SettlementEntity,
    val displayName: String,
    val displayDescription: String,
    val controllingFactionName: String
)

data class ResolvedShop(
    val shop: ShopEntity,
    val displayName: String,
    val shopkeeperDisplayName: String
)

data class DmStateExit(
    val locationId: String,
    val name: String,
    val travelMinutes: Int = 10,
    val visited: Boolean = false,
    val locked: Boolean = false,
    val isPreviousLocation: Boolean = false
)

data class EffectiveShopItem(
    val name: String,
    val baseCostGp: Int,
    val effectiveBuyPrice: Int,
    val category: String = "General",
    val description: String = ""
)

data class DmStateShop(
    val shopId: String,
    val displayName: String,
    val type: String,
    val keeperNpcId: String,
    val keeperName: String,
    val catalog: List<ShopItem>,
    val controllingFactionId: String = "",
    val controllingFactionStanding: Int = 0,
    val serviceRefused: Boolean = false,
    val effectiveCatalog: List<EffectiveShopItem> = catalog.map {
        EffectiveShopItem(it.name, it.costGp, it.costGp, it.category, it.description)
    }
)

data class DmStateNpc(
    val id: String,
    val displayName: String,
    val role: String,
    val attitudeWord: String,
    val attitudeScore: Int,
    val publicWant: String = "",
    val shopName: String = "",
    val shopCatalog: List<ShopItem> = emptyList(),
    val hasQuestLead: Boolean = false,
    val personality: String = "",
    val voice: String = "",
    val isRival: Boolean = false,
    val refusesService: Boolean = false,
    val effectiveShopCatalog: List<EffectiveShopItem> = shopCatalog.map {
        EffectiveShopItem(it.name, it.costGp, it.costGp, it.category, it.description)
    }
)

data class DmStateFaction(
    val id: String,
    val name: String,
    val standing: Int,
    val goalSummary: String = ""
)

data class DmStateSnapshot(
    val campaignId: String,
    val day: Int = 1,
    val minuteOfDay: Int = 480,
    val locationId: String = "",
    val locationName: String = "Unknown",
    val locationRegion: String = "",
    val locationDescription: String = "",
    val previousLocationId: String = "",
    val exits: List<DmStateExit> = emptyList(),
    val pois: List<String> = emptyList(),
    val presentNpcs: List<DmStateNpc> = emptyList(),
    val presentShops: List<DmStateShop> = emptyList(),
    val activeQuestTitle: String = "",
    val activeQuestStep: String = "",
    val offeredQuestTitles: List<String> = emptyList(),
    val inventory: List<ItemEntry> = emptyList(),
    val currencyAmount: Int = 0,
    val currencySingular: String = "gold coin",
    val currencyPlural: String = "gold coins",
    val factions: List<DmStateFaction> = emptyList(),
    val recentConsequenceEvents: List<String> = emptyList(),
    val relevantWorldFacts: List<String> = emptyList(),
    val settlementId: String = "",
    val settlementName: String = "",
    val settlementAttitude: Int = 0,
    val settlementAttitudeWord: String = "neutral",
    val controllingFactionId: String = "",
    val controllingFactionStanding: Int = 0,
    val sceneEpoch: Int = 0,
    val epochTurnCount: Int = 0,
    val recentTakenActions: Set<String> = emptySet(),
    val questDeclinedUntilDay: Map<String, Int> = emptyMap(),
    val offeredQuestsHere: List<Pair<String, String>> = emptyList(),
    val lastCommittedOutcome: String = ""
)

data class TradeResolutionResult(
    val success: Boolean,
    val summary: String,
    val failureReason: String = "",
    val updatedSheet: CharacterSheet? = null,
    val transfers: List<String> = emptyList(),
    val eventRecorded: Boolean = false
)

private class HeldCampaignStateLocks(
    val heldIds: Set<String>
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<HeldCampaignStateLocks>
}

class StoryRepository(
    private val storyDao: StoryDao,
    private val kbDao: KbEntryDao,
    private val campaignDao: CampaignDao? = null,
    private val characterDao: CharacterDao? = null,
    private val relationDao: RelationDao? = null,
    private val settlementDao: SettlementDao? = null,
    private val shopDao: ShopDao? = null,
    private val roomMapDao: RoomMapDao? = null,
    private val troopDao: TroopDao? = null,
    private val database: ChatDatabase? = null
) {

    suspend fun loadActiveCanon(campaignId: String): CampaignCanon {
        val camp = campaignDao?.getById(campaignId) ?: return CampaignCanon()
        if (camp.canonJson.isNotBlank()) {
            val parsed = runCatching { CampaignCanon.fromJson(JSONObject(camp.canonJson)) }.getOrNull()
            if (parsed != null && parsed.hasContent()) return parsed
        }
        if (camp.buildState.isNotBlank()) {
            val fromBuild = runCatching {
                CampaignCanon.fromJson(JSONObject(camp.buildState).optJSONObject("canon"))
            }.getOrNull()
            if (fromBuild != null && fromBuild.hasContent()) return fromBuild
        }
        return CampaignCanon()
    }

    suspend fun saveCampaignCanon(campaignId: String, canon: CampaignCanon) {
        val camp = campaignDao?.getById(campaignId) ?: return
        val json = if (canon.hasContent()) canon.toJson().toString() else ""
        campaignDao.save(camp.copy(canonJson = json, updatedAt = System.currentTimeMillis()))
    }

    suspend fun loadCampaignSkin(campaignId: String): CampaignSkin? {
        val camp = campaignDao?.getById(campaignId) ?: return null
        if (camp.skinJson.isNotBlank()) {
            val parsed = runCatching { CampaignSkin.fromJson(JSONObject(camp.skinJson)) }.getOrNull()
            if (parsed != null) return parsed
        }
        if (camp.buildState.isNotBlank()) {
            return runCatching {
                val root = JSONObject(camp.buildState)
                val skinObj = root.optJSONObject("skin") ?: root.optJSONObject("plan")?.optJSONObject("skin")
                if (skinObj != null) CampaignSkin.fromJson(skinObj) else null
            }.getOrNull()
        }
        return null
    }

    suspend fun saveCampaignSkin(campaignId: String, skin: CampaignSkin) {
        val camp = campaignDao?.getById(campaignId) ?: return
        campaignDao.save(camp.copy(skinJson = skin.toJson().toString(), updatedAt = System.currentTimeMillis()))
    }

    suspend fun getKbEntries(campaignId: String): List<KbEntryEntity> =
        resolveKbIdAndEntries(campaignId).second

    private suspend fun resolveKbIdAndEntries(campaignId: String): Pair<String, List<KbEntryEntity>> {
        val primaryKbId = DndConfig.campaignKbId(campaignId)
        val primaryEntries = kbDao.getAllForKb(primaryKbId)
        if (primaryEntries.isNotEmpty()) {
            return primaryKbId to primaryEntries
        }
        val directEntries = kbDao.getAllForKb(campaignId)
        if (directEntries.isNotEmpty()) {
            return campaignId to directEntries
        }
        return primaryKbId to emptyList()
    }

    private val importedCampaignIds = java.util.concurrent.ConcurrentHashMap<String, StoryImportSummary>()
    private val importFailureCooldowns = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val IMPORT_COOLDOWN_MS = 3 * 60 * 1000L
    private val stateFlagMutexes = java.util.concurrent.ConcurrentHashMap<String, Mutex>()

    private fun stateMutexFor(campaignId: String): Mutex =
        stateFlagMutexes.computeIfAbsent(campaignId) { Mutex() }

    /**
     * Runs a suspending [block] under the per-campaign state mutex.
     * Reentrant within the same coroutine context so nested repository calls cannot deadlock.
     */
    suspend fun <T> withStateLock(campaignId: String, block: suspend () -> T): T {
        val held = currentCoroutineContext()[HeldCampaignStateLocks]?.heldIds.orEmpty()
        if (campaignId in held) {
            return block()
        }
        return stateMutexFor(campaignId).withLock {
            withContext(HeldCampaignStateLocks(held + campaignId)) {
                block()
            }
        }
    }

    /**
     * Runs a multi-row mutation atomically under the per-campaign state lock and (when backed by
     * a real Room [ChatDatabase]) inside an immediate SQLite write transaction.
     */
    suspend fun <T> runAtomicTransaction(campaignId: String, block: suspend () -> T): T =
        withStateLock(campaignId) {
            val db = database
            if (db != null) {
                db.useWriterConnection { transactor ->
                    transactor.immediateTransaction {
                        block()
                    }
                }
            } else {
                block()
            }
        }

    /**
     * Atomically reads [StoryStateEntity] and its `flags` JSON, applies [transform], and persists the result
     * under the reentrant per-campaign mutex so concurrent coroutines cannot clobber each other's flag keys.
     */
    suspend fun updateStateFlags(
        campaignId: String,
        createIfMissing: Boolean = false,
        transform: (StoryStateEntity, JSONObject) -> StoryStateEntity
    ): StoryStateEntity? = withStateLock(campaignId) {
        val current = storyDao.getState(campaignId)
            ?: if (createIfMissing) StoryStateEntity(campaignId = campaignId) else return@withStateLock null
        val flagsObj = runCatching { JSONObject(current.flags) }.getOrNull() ?: JSONObject()
        val updated = transform(current, flagsObj)
        val finalState = if (updated.flags == current.flags) {
            updated.copy(flags = flagsObj.toString())
        } else {
            updated
        }
        storyDao.saveState(finalState)
        finalState
    }

    // =========================================================================
    // SINGLE-DOOR ACCESSORS (Phase 1: all D&D reads/writes route through here)
    // =========================================================================

    suspend fun getState(campaignId: String): StoryStateEntity? = storyDao.getState(campaignId)

    suspend fun saveStateLocked(campaignId: String, state: StoryStateEntity) {
        withStateLock(campaignId) {
            storyDao.saveState(state)
        }
    }

    suspend fun getLocations(campaignId: String): List<LocationEntity> = storyDao.getLocations(campaignId)

    suspend fun saveLocation(location: LocationEntity) {
        withStateLock(location.campaignId) { storyDao.saveLocation(location) }
    }

    suspend fun saveLocations(campaignId: String, locations: List<LocationEntity>) {
        if (locations.isEmpty()) return
        withStateLock(campaignId) { storyDao.saveLocations(locations) }
    }

    suspend fun getEdges(campaignId: String): List<LocationEdgeEntity> = storyDao.getEdges(campaignId)

    suspend fun saveEdge(edge: LocationEdgeEntity) {
        withStateLock(edge.campaignId) { storyDao.saveEdge(edge) }
    }

    suspend fun saveEdges(campaignId: String, edges: List<LocationEdgeEntity>) {
        if (edges.isEmpty()) return
        withStateLock(campaignId) { storyDao.saveEdges(edges) }
    }

    suspend fun getNpcs(campaignId: String): List<NpcEntity> = storyDao.getNpcs(campaignId)

    suspend fun saveNpc(npc: NpcEntity) {
        withStateLock(npc.campaignId) { storyDao.saveNpc(npc) }
    }

    suspend fun saveNpcs(campaignId: String, npcs: List<NpcEntity>) {
        if (npcs.isEmpty()) return
        withStateLock(campaignId) { storyDao.saveNpcs(npcs) }
    }

    suspend fun getFactions(campaignId: String): List<FactionEntity> = storyDao.getFactions(campaignId)

    suspend fun saveFaction(faction: FactionEntity) {
        withStateLock(faction.campaignId) { storyDao.saveFaction(faction) }
    }

    suspend fun saveFactions(campaignId: String, factions: List<FactionEntity>) {
        if (factions.isEmpty()) return
        withStateLock(campaignId) { storyDao.saveFactions(factions) }
    }

    suspend fun getQuests(campaignId: String): List<QuestEntity> = storyDao.getQuests(campaignId)

    suspend fun saveQuest(quest: QuestEntity) {
        withStateLock(quest.campaignId) { storyDao.saveQuest(quest) }
    }

    suspend fun saveQuests(campaignId: String, quests: List<QuestEntity>) {
        if (quests.isEmpty()) return
        withStateLock(campaignId) { storyDao.saveQuests(quests) }
    }

    suspend fun getQuestSteps(campaignId: String): List<QuestStepEntity> = storyDao.getQuestSteps(campaignId)

    suspend fun getStepsForQuest(questId: String): List<QuestStepEntity> = storyDao.getStepsForQuest(questId)

    suspend fun saveQuestStep(step: QuestStepEntity) {
        withStateLock(step.campaignId) { storyDao.saveQuestStep(step) }
    }

    suspend fun saveQuestSteps(campaignId: String, steps: List<QuestStepEntity>) {
        if (steps.isEmpty()) return
        withStateLock(campaignId) { storyDao.saveQuestSteps(steps) }
    }

    suspend fun getClues(campaignId: String): List<ClueEntity> = storyDao.getClues(campaignId)

    suspend fun saveClue(clue: ClueEntity) {
        withStateLock(clue.campaignId) { storyDao.saveClue(clue) }
    }

    suspend fun saveClues(campaignId: String, clues: List<ClueEntity>) {
        if (clues.isEmpty()) return
        withStateLock(campaignId) { storyDao.saveClues(clues) }
    }

    suspend fun getEvents(campaignId: String): List<StoryEventEntity> = storyDao.getEvents(campaignId)

    suspend fun saveEvent(event: StoryEventEntity) {
        withStateLock(event.campaignId) { storyDao.saveEvent(event) }
    }

    suspend fun getLocationEvents(campaignId: String, locationId: String): List<LocationEventEntity> =
        storyDao.getLocationEvents(campaignId, locationId)

    suspend fun getAllLocationEvents(campaignId: String): List<LocationEventEntity> =
        storyDao.getAllLocationEvents(campaignId)

    suspend fun saveLocationEvent(event: LocationEventEntity) {
        withStateLock(event.campaignId) { storyDao.saveLocationEvent(event) }
    }

    // --- Character (single source of truth: characters table) ---
    suspend fun getCharacterEntity(campaignId: String): CharacterEntity? =
        characterDao?.getForCampaign(campaignId)

    fun observeCharacterEntity(campaignId: String): Flow<CharacterEntity?> =
        characterDao?.observeForCampaign(campaignId) ?: emptyFlow()

    suspend fun saveCharacterEntity(entity: CharacterEntity) {
        withStateLock(entity.campaignId) { characterDao?.save(entity) }
    }

    suspend fun deleteCharacterForCampaign(campaignId: String) {
        withStateLock(campaignId) { characterDao?.deleteForCampaign(campaignId) }
    }

    suspend fun updateCharacterSheet(
        campaignId: String,
        transform: (CharacterSheet) -> CharacterSheet
    ): CharacterSheet? = withStateLock(campaignId) {
        val current = getCharacterSheet(campaignId) ?: return@withStateLock null
        val updated = transform(current)
        characterDao?.save(CharacterEntity(campaignId, updated.toJson().toString(), System.currentTimeMillis()))
        updated
    }

    val hasRoomMapStorage: Boolean
        get() = roomMapDao != null

    // --- Settlements & Shops (subordinate records linked to Location / Faction / NPC by ID) ---
    suspend fun getSettlementById(id: String): SettlementEntity? = settlementDao?.getById(id)

    suspend fun saveSettlement(settlement: SettlementEntity) {
        withStateLock(settlement.campaignId) { settlementDao?.save(settlement) }
    }

    suspend fun deleteSettlementCascade(campaignId: String, settlementId: String) {
        runAtomicTransaction(campaignId) {
            settlementDao?.delete(settlementId)
            shopDao?.getForSettlement(settlementId)?.forEach { shopDao.delete(it.id) }
        }
    }

    suspend fun getShopsForCampaign(campaignId: String): List<ShopEntity> =
        shopDao?.getAllForCampaign(campaignId).orEmpty()

    suspend fun getShopsForSettlement(settlementId: String): List<ShopEntity> =
        shopDao?.getForSettlement(settlementId).orEmpty()

    suspend fun getShopById(id: String): ShopEntity? = shopDao?.getById(id)

    suspend fun saveShop(shop: ShopEntity) {
        withStateLock(shop.campaignId) { shopDao?.save(shop) }
    }

    suspend fun getOfferedQuestsForLocation(
        campaignId: String,
        locationId: String,
        settlementId: String = ""
    ): List<QuestEntity> {
        val offered = storyDao.getQuests(campaignId).filter {
            it.status.equals("OFFERED", ignoreCase = true)
        }
        if (locationId.isBlank() && settlementId.isBlank()) return offered
        return offered.filter { q ->
            (locationId.isNotBlank() && q.targetLocationId == locationId) ||
                (settlementId.isNotBlank() && q.targetLocationId == settlementId)
        }
    }

    data class DmWorldContext(
        val canonDigest: String = "",
        val factionSummary: String = "",
        val recentWorldFacts: List<String> = emptyList()
    )

    suspend fun buildDmWorldContext(campaignId: String): DmWorldContext {
        val canonDigest = runCatching { loadActiveCanon(campaignId).toCompactDigest(260) }.getOrDefault("")
        val state = storyDao.getState(campaignId)
        val flagsObj = runCatching { JSONObject(state?.flags ?: "{}") }.getOrDefault(JSONObject())
        val factions = storyDao.getFactions(campaignId)
        val seasons = NestedFlagsCodec.getFactionSeasons(flagsObj)
        val kbEntriesById = runCatching { getKbEntries(campaignId).associateBy { it.id } }.getOrDefault(emptyMap())

        val matchedSeasonIds = mutableSetOf<String>()
        val factionLines = mutableListOf<String>()
        val factionsById = factions.associateBy { it.id }
        for (f in factions.take(6)) {
            val matchedSeason = seasons.firstOrNull { s ->
                s.factionId.equals(f.id, ignoreCase = true)
            }
            if (matchedSeason != null) matchedSeasonIds.add(matchedSeason.factionId)
            val goalFromEntity = f.goals.trim()
            val goalFromKb = if (goalFromEntity.isBlank() && f.kbEntryId.isNotBlank()) {
                kbEntriesById[f.kbEntryId]?.let { entry ->
                    val fields = KbNotes.getOrUpgradeData(entry).fields
                    val wants = (fields["Goals"] ?: fields["Goal"] ?: fields["Wants"] ?: "").toString().trim()
                    val progress = (fields["Progress"] ?: "").toString().trim()
                    val threshold = (fields["Threshold event"] ?: fields["Threshold"] ?: "").toString().trim()
                    listOfNotNull(
                        wants.takeIf { it.isNotBlank() },
                        progress.takeIf { it.isNotBlank() }?.let { "Progress: $it" },
                        threshold.takeIf { it.isNotBlank() }?.let { "Threshold: $it" }
                    ).joinToString(" | ")
                }.orEmpty()
            } else ""
            val baseGoal = goalFromEntity.ifBlank { goalFromKb }
            val seasonBits = matchedSeason?.let { s ->
                val targetBit = s.targetSettlementName.trim().takeIf { it.isNotBlank() }?.let { "Target: $it" }
                val agendaBit = s.agendaKind.name.lowercase().replace('_', ' ')
                listOfNotNull(
                    "Agenda: $agendaBit",
                    targetBit,
                    "Progress: ${s.currentStepIndex}/${s.targetEpisodes}"
                ).joinToString(" | ")
            }.orEmpty()
            val detail = listOf(baseGoal, seasonBits).filter { it.isNotBlank() }.joinToString(" | ")
            val standingTag = if (f.standing != 0) " (standing ${f.standing})" else ""
            if (detail.isNotBlank()) {
                factionLines.add("- ${f.name}$standingTag: $detail")
            } else if (f.ideology.isNotBlank()) {
                factionLines.add("- ${f.name}$standingTag: ${f.ideology}")
            } else {
                factionLines.add("- ${f.name}$standingTag")
            }
        }
        for (s in seasons) {
            if (s.factionId !in matchedSeasonIds && factionLines.size < 6) {
                val facName = factionsById[s.factionId]?.name ?: "Local Faction"
                val detail = listOfNotNull(
                    "Agenda: ${s.agendaKind.name.lowercase().replace('_', ' ')}",
                    s.targetSettlementName.trim().takeIf { it.isNotBlank() }?.let { "Target: $it" },
                    "Progress: ${s.currentStepIndex}/${s.targetEpisodes}"
                ).joinToString(" | ")
                factionLines.add("- $facName: $detail")
            }
        }

        val worldFacts = LinkedHashSet<String>()
        for (fact in NestedFlagsCodec.getWorldFacts(flagsObj).takeLast(5)) {
            val clean = fact.trim()
            if (clean.isNotBlank()) worldFacts.add(clean)
        }
        for (ev in storyDao.getAllLocationEvents(campaignId).takeLast(3)) {
            val clean = ev.text.trim()
            if (clean.isNotBlank()) worldFacts.add(clean)
        }

        return DmWorldContext(
            canonDigest = canonDigest,
            factionSummary = factionLines.joinToString("\n"),
            recentWorldFacts = worldFacts.toList().takeLast(6)
        )
    }

    suspend fun getResolvedSettlements(campaignId: String): List<ResolvedSettlement> {
        val settlements = settlementDao?.getAllForCampaign(campaignId).orEmpty()
        if (settlements.isEmpty()) return emptyList()
        val locsById = storyDao.getLocations(campaignId).associateBy { it.id }
        val factionsById = storyDao.getFactions(campaignId).associateBy { it.id }
        return settlements.map { s ->
            val linkedLoc = s.locationId.takeIf { it.isNotBlank() }?.let { locsById[it] }
            val linkedFac = s.controllingFactionId.takeIf { it.isNotBlank() }?.let { factionsById[it] }
            ResolvedSettlement(
                settlement = s,
                displayName = linkedLoc?.name?.takeIf { it.isNotBlank() } ?: s.name,
                displayDescription = linkedLoc?.baseDescription?.takeIf { it.isNotBlank() }
                    ?: linkedLoc?.region?.takeIf { it.isNotBlank() }
                    ?: s.description,
                controllingFactionName = linkedFac?.name?.takeIf { it.isNotBlank() } ?: s.controllingFaction
            )
        }
    }

    suspend fun getResolvedShops(campaignId: String): List<ResolvedShop> {
        val shops = shopDao?.getAllForCampaign(campaignId).orEmpty()
        if (shops.isEmpty()) return emptyList()
        val settlementsById = settlementDao?.getAllForCampaign(campaignId).orEmpty().associateBy { it.id }
        val locsById = storyDao.getLocations(campaignId).associateBy { it.id }
        val npcsById = storyDao.getNpcs(campaignId).associateBy { it.id }
        return shops.map { shop ->
            val parentLocId = settlementsById[shop.settlementId]?.locationId.orEmpty()
            val dedicatedLoc = shop.locationId
                .takeIf { it.isNotBlank() && it != parentLocId }
                ?.let { locsById[it] }
            val linkedNpc = shop.shopkeeperNpcId.takeIf { it.isNotBlank() }?.let { npcsById[it] }
            ResolvedShop(
                shop = shop,
                displayName = dedicatedLoc?.name?.takeIf { it.isNotBlank() } ?: shop.name,
                shopkeeperDisplayName = linkedNpc?.name?.takeIf { it.isNotBlank() } ?: shop.shopkeeperName
            )
        }
    }

    /**
     * Resolves missing ID links on existing settlements and shops within [campaignId].
     * Unresolved links remain empty string `""`.
     */
    suspend fun backfillSettlementAndShopLinks(campaignId: String): Pair<Int, Int> {
        val sDao = settlementDao
        val shDao = shopDao
        if (sDao == null && shDao == null) return 0 to 0
        var unresolvedSettlements = 0
        var unresolvedShops = 0
        runAtomicTransaction(campaignId) {
            val locPairs = storyDao.getLocations(campaignId).map { it.id to it.name }
            val facPairs = storyDao.getFactions(campaignId).map { it.id to it.name }
            val npcRefs = storyDao.getNpcs(campaignId).map {
                Migration36To37.NpcRowRef(it.id, it.name, it.settlementId, it.homeLocationId, it.lastSeenLocationId)
            }
            val settlementLocMap = LinkedHashMap<String, String>()
            if (sDao != null) {
                for (s in sDao.getAllForCampaign(campaignId)) {
                    val nextLocId = s.locationId.ifBlank {
                        Migration36To37.resolveLocationId(s.id, s.name, locPairs)
                    }
                    val nextFacId = s.controllingFactionId.ifBlank {
                        Migration36To37.resolveFactionId(s.controllingFaction, facPairs)
                    }
                    settlementLocMap[s.id] = nextLocId
                    if (nextLocId != s.locationId || nextFacId != s.controllingFactionId) {
                        sDao.save(s.copy(locationId = nextLocId, controllingFactionId = nextFacId))
                    }
                    if (nextLocId.isBlank() || (s.controllingFaction.isNotBlank() && nextFacId.isBlank())) {
                        unresolvedSettlements++
                    }
                }
            }
            if (shDao != null) {
                for (shop in shDao.getAllForCampaign(campaignId)) {
                    val nextLocId = shop.locationId.ifBlank {
                        settlementLocMap[shop.settlementId]?.takeIf { it.isNotBlank() }
                            ?: locPairs.firstOrNull { (id, _) -> id == shop.settlementId }?.first
                            ?: locPairs.firstOrNull { (_, name) -> name.equals(shop.name, ignoreCase = true) }?.first
                            ?: ""
                    }
                    val nextNpcId = shop.shopkeeperNpcId.ifBlank {
                        Migration36To37.resolveShopkeeperNpcId(shop.shopkeeperName, shop.settlementId, nextLocId, npcRefs)
                    }
                    if (nextLocId != shop.locationId || nextNpcId != shop.shopkeeperNpcId) {
                        shDao.save(shop.copy(locationId = nextLocId, shopkeeperNpcId = nextNpcId))
                    }
                    if (nextLocId.isBlank() || (shop.shopkeeperName.isNotBlank() && nextNpcId.isBlank())) {
                        unresolvedShops++
                    }
                }
            }
        }
        return unresolvedSettlements to unresolvedShops
    }

    // --- Frozen RoomMaps & Troops (routed through single door) ---
    suspend fun getRoomMap(mapId: String): RoomMapEntity? = roomMapDao?.getById(mapId)

    suspend fun getRoomMapForLocationFloor(campaignId: String, locationId: String, floorIndex: Int = 0): RoomMapEntity? =
        roomMapDao?.getForLocationFloor(campaignId, locationId, floorIndex)

    suspend fun getRoomMapsForCampaign(campaignId: String): List<RoomMapEntity> =
        roomMapDao?.getAllForCampaign(campaignId).orEmpty()

    suspend fun saveRoomMap(entity: RoomMapEntity) {
        withStateLock(entity.campaignId) { roomMapDao?.save(entity) }
    }

    suspend fun deleteRoomMapsForCampaign(campaignId: String) {
        withStateLock(campaignId) { roomMapDao?.deleteForCampaign(campaignId) }
    }

    suspend fun getTroop(id: String): TroopEntity? = troopDao?.getById(id)

    suspend fun getTroopsForTownMap(campaignId: String, townMapId: String): List<TroopEntity> =
        troopDao?.getForTownMap(campaignId, townMapId).orEmpty()

    suspend fun getTroopsForCampaign(campaignId: String): List<TroopEntity> =
        troopDao?.getAllForCampaign(campaignId).orEmpty()

    suspend fun saveTroop(troop: TroopEntity) {
        withStateLock(troop.campaignId) { troopDao?.save(troop) }
    }

    suspend fun saveTroops(campaignId: String, troops: List<TroopEntity>) {
        if (troops.isEmpty()) return
        withStateLock(campaignId) { troopDao?.saveAll(troops) }
    }

    suspend fun deleteTroop(campaignId: String, troopId: String) {
        withStateLock(campaignId) { troopDao?.delete(troopId) }
    }

    suspend fun deleteTroopsForCampaign(campaignId: String) {
        withStateLock(campaignId) { troopDao?.deleteForCampaign(campaignId) }
    }

    /**
     * Atomically seeds a complete campaign world (state, character sheet, locations, edges,
     * factions, NPCs, settlements) inside one locked transaction.
     */
    suspend fun createCampaignWorld(
        campaignId: String,
        initialState: StoryStateEntity,
        sheet: CharacterSheet? = null,
        locations: List<LocationEntity> = emptyList(),
        edges: List<LocationEdgeEntity> = emptyList(),
        factions: List<FactionEntity> = emptyList(),
        npcs: List<NpcEntity> = emptyList(),
        settlements: List<SettlementEntity> = emptyList()
    ) {
        runAtomicTransaction(campaignId) {
            if (sheet != null) {
                saveCharacterSheet(campaignId, sheet)
            }
            storyDao.saveState(initialState)
            if (locations.isNotEmpty()) storyDao.saveLocations(locations)
            if (edges.isNotEmpty()) storyDao.saveEdges(edges)
            if (factions.isNotEmpty()) storyDao.saveFactions(factions)
            if (npcs.isNotEmpty()) storyDao.saveNpcs(npcs)
            for (s in settlements) settlementDao?.save(s)
        }
    }

    /**
     * Single canonical writer for flipping a clue from not-found to `FOUND` in Room,
     * mirroring to KB notes, and emitting [EpisodeEvent.ClueFound] strictly on a real transition.
     * Returns `null` if the clue is missing or already `FOUND`/`SPENT` (preserving original `foundDay`).
     */
    suspend fun markClueFound(campaignId: String, clueTitleOrId: String): ClueEntity? {
        val inDispatch = EpisodeRunner.isInDispatchFor(campaignId)

        suspend fun flipUnlocked(): ClueEntity? {
            val state = storyDao.getState(campaignId) ?: StoryStateEntity(campaignId = campaignId)
            val flagsObj = runCatching { JSONObject(state.flags) }.getOrNull() ?: JSONObject()
            val activeEpClueIds = NestedFlagsCodec.getActiveEpisode(flagsObj)
                ?.takeIf { !it.completed }
                ?.clueIds
                ?.toSet()
                .orEmpty()
            val dbClues = storyDao.getClues(campaignId)
            fun matchesQuery(c: ClueEntity): Boolean =
                !c.found && (
                    c.id == clueTitleOrId ||
                        c.rosterId.equals(clueTitleOrId, ignoreCase = true) ||
                        c.title.equals(clueTitleOrId, ignoreCase = true)
                    )
            val match = (if (activeEpClueIds.isNotEmpty()) {
                dbClues.firstOrNull { it.id in activeEpClueIds && matchesQuery(it) }
            } else null) ?: dbClues.firstOrNull { matchesQuery(it) } ?: return null
            val updated = match.copy(status = "FOUND", foundDay = state.day)
            storyDao.saveClue(updated)
            return updated
        }

        val updated = if (inDispatch) {
            flipUnlocked()
        } else {
            withStateLock(campaignId) { flipUnlocked() }
        } ?: return null

        val clueEvent = EpisodeEvent.ClueFound(updated.rosterId.ifBlank { updated.id })
        if (inDispatch) {
            EpisodeRunner.enqueueEventIfInDispatch(campaignId, clueEvent, markMirrorDirty = false)
        } else {
            EpisodeRunner.dispatch(this, campaignId, clueEvent)
        }
        return updated
    }

    /**
     * Single canonical choke point for moving the player's `currentLocationId` during gameplay.
     * Persists state (and any optional [transform] flags) under [withStateLock] and emits
     * [EpisodeEvent.LocationEntered] strictly when `currentLocationId` actually changes.
     */
    suspend fun movePlayerTo(
        campaignId: String,
        newLocationId: String,
        transform: ((StoryStateEntity, JSONObject) -> StoryStateEntity)? = null
    ): Boolean {
        val targetLoc = newLocationId.trim()
        var moved = false
        withStateLock(campaignId) {
            val current = storyDao.getState(campaignId) ?: StoryStateEntity(campaignId = campaignId)
            val flagsObj = runCatching { JSONObject(current.flags) }.getOrNull() ?: JSONObject()
            val actuallyMoved = targetLoc.isNotBlank() && targetLoc != current.currentLocationId
            if (!actuallyMoved && transform == null) return@withStateLock

            val base = if (actuallyMoved) {
                if (current.currentLocationId.isNotBlank()) {
                    flagsObj.put("previousLocationId", current.currentLocationId)
                }
                NestedFlagsCodec.bumpSceneEpoch(flagsObj)
                current.copy(currentLocationId = targetLoc)
            } else current
            val next = if (transform != null) transform(base, flagsObj) else base
            val finalState = next.copy(flags = flagsObj.toString())
            storyDao.saveState(finalState)
            moved = actuallyMoved
        }
        if (moved) {
            EpisodeRunner.dispatch(this, campaignId, EpisodeEvent.LocationEntered(targetLoc))
        }
        return moved
    }

    fun clearCache(campaignId: String? = null) {
        if (campaignId != null) {
            importedCampaignIds.remove(campaignId)
            importFailureCooldowns.remove(campaignId)
        } else {
            importedCampaignIds.clear()
            importFailureCooldowns.clear()
        }
    }

    suspend fun clearStoryData(campaignId: String) {
        clearCache(campaignId)
        storyDao.deleteStateForCampaign(campaignId)
        storyDao.deleteLocationsForCampaign(campaignId)
        storyDao.deleteEdgesForCampaign(campaignId)
        storyDao.deleteNpcsForCampaign(campaignId)
        storyDao.deleteFactionsForCampaign(campaignId)
        storyDao.deleteQuestsForCampaign(campaignId)
        storyDao.deleteQuestStepsForCampaign(campaignId)
        storyDao.deleteCluesForCampaign(campaignId)
        storyDao.deleteEventsForCampaign(campaignId)
        storyDao.deleteLocationEventsForCampaign(campaignId)
    }

    // =========================================================================
    // PART 2: ONE-TIME CAMPAIGN OPEN & LEGACY KB IMPORTER (schemaVersion = 3)
    // =========================================================================

    data class CampaignOpenResult(
        val ok: Boolean,
        val migratedFromKb: Boolean = false,
        val schemaVersion: Int = 3,
        val errorMessage: String = "",
        val demotedPhantomOfferedCount: Int = 0
    )

    /**
     * One-time idempotent cleanup for existing saves (e.g., Void Flag / Black Flag):
     * demotes any `OFFERED` quest that has neither a `QUEST_OFFERED` StoryEvent nor a `MET` giver NPC
     * back to `LEAD`, recording `phantomOfferedCleanupV1 = true` and the demoted count in `story_state.flags`.
     */
    suspend fun cleanupPhantomOfferedQuests(campaignId: String): Int {
        var demoted = 0
        runAtomicTransaction(campaignId) {
            val state = storyDao.getState(campaignId) ?: return@runAtomicTransaction
            val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
            if (flagsObj.optBoolean("phantomOfferedCleanupV1", false)) return@runAtomicTransaction

            val quests = storyDao.getQuests(campaignId)
            val offeredQuests = quests.filter { it.status.equals("OFFERED", ignoreCase = true) }
            if (offeredQuests.isNotEmpty()) {
                val events = storyDao.getEvents(campaignId)
                val offeredEvents = events.filter { it.type.equals("QUEST_OFFERED", ignoreCase = true) }
                val npcsById = storyDao.getNpcs(campaignId).associateBy { it.id }

                for (q in offeredQuests) {
                    val hasOfferEvent = offeredEvents.any { ev ->
                        ev.targetId.equals(q.id, ignoreCase = true) ||
                            ev.payload.contains(q.id, ignoreCase = true) ||
                            (q.title.isNotBlank() && ev.payload.contains(q.title, ignoreCase = true))
                    }
                    val giverMet = q.giverNpcId.isNotBlank() &&
                        npcsById[q.giverNpcId]?.metState.equals("MET", ignoreCase = true)
                    if (!hasOfferEvent && !giverMet) {
                        val heroLvl = currentHeroLevelUnlocked(campaignId)
                        val skin = loadCampaignSkin(campaignId) ?: CampaignAliasResolver.getActiveSkin()
                        val (cxp, cgold, citems) = normalizeLeadReward(q.rewardXp, q.rewardGold, q.rewardItems, heroLvl, skin)
                        storyDao.saveQuest(q.copy(status = "LEAD", rewardXp = cxp, rewardGold = cgold, rewardItems = citems))
                        demoted++
                    }
                }
            }

            flagsObj.put("phantomOfferedCleanupV1", true)
            flagsObj.put("phantomOfferedDemotedCount", demoted)
            storyDao.saveState(state.copy(flags = flagsObj.toString()))
        }
        if (demoted > 0) {
            DndLogger.logTag("QUEST_CLEANUP", "Demoted $demoted phantom OFFERED quests to LEAD for campaign=$campaignId")
        }
        return demoted
    }

    /**
     * Transitions a seeded `LEAD` quest to `OFFERED` strictly on an in-play offer event,
     * recording a durable `QUEST_OFFERED` StoryEventEntity atomically under lock.
     */
    suspend fun markQuestOffered(
        campaignId: String,
        questId: String,
        offeredByNpcId: String = "",
        source: String = "NPC"
    ): QuestEntity? {
        var result: QuestEntity? = null
        runAtomicTransaction(campaignId) {
            val existing = storyDao.getQuests(campaignId).firstOrNull { it.id == questId } ?: return@runAtomicTransaction
            if (!existing.status.equals("LEAD", ignoreCase = true)) {
                result = existing
                return@runAtomicTransaction
            }
            val updated = existing.copy(
                status = "OFFERED",
                giverNpcId = existing.giverNpcId.ifBlank { offeredByNpcId }
            )
            storyDao.saveQuest(updated)
            val st = storyDao.getState(campaignId) ?: StoryStateEntity(campaignId = campaignId)
            val flagsObj = runCatching { JSONObject(st.flags) }.getOrDefault(JSONObject())
            NestedFlagsCodec.setQuestDeclinedUntilDay(flagsObj, updated.id, 0)
            val giverName = updated.giverNpcId.takeIf { it.isNotBlank() }?.let { gid ->
                storyDao.getNpcs(campaignId).firstOrNull { it.id == gid }?.name
            }.orEmpty()
            val bySuffix = when {
                giverName.isNotBlank() -> " by $giverName"
                source.equals("NOTICE_BOARD", ignoreCase = true) -> " on the notice board"
                else -> ""
            }
            val summary = "Quest offered$bySuffix: ${updated.title}"
            NestedFlagsCodec.setLastCommittedOutcome(flagsObj, summary)
            storyDao.saveState(st.copy(flags = flagsObj.toString()))
            storyDao.saveEvent(
                StoryEventEntity(
                    id = "ev_qoffer_${UUID.randomUUID().toString().take(8)}",
                    campaignId = campaignId,
                    day = st.day,
                    minute = st.minuteOfDay,
                    type = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.QUEST_OFFERED.name,
                    payload = summary,
                    source = "APP",
                    actorId = updated.giverNpcId.ifBlank { source },
                    targetId = updated.id,
                    locationId = st.currentLocationId,
                    magnitude = 1,
                    permanent = false
                )
            )
            result = updated
        }
        return result
    }

    suspend fun acceptOfferedQuest(
        campaignId: String,
        questId: String
    ): QuestEntity? {
        var result: QuestEntity? = null
        runAtomicTransaction(campaignId) {
            val existing = storyDao.getQuests(campaignId).firstOrNull { it.id == questId } ?: return@runAtomicTransaction
            if (!existing.status.equals("OFFERED", ignoreCase = true)) {
                result = if (existing.status.equals("ACTIVE", ignoreCase = true)) existing else null
                return@runAtomicTransaction
            }
            val activated = existing.copy(status = "ACTIVE")
            storyDao.saveQuest(activated)
            val steps = storyDao.getQuestSteps(campaignId)
                .filter { it.questId == activated.id && it.idx >= 0 }
                .sortedBy { it.idx }
            val firstPending = steps.firstOrNull { it.status.equals("PENDING", ignoreCase = true) }
            if (firstPending != null && steps.none { it.status.equals("ACTIVE", ignoreCase = true) }) {
                storyDao.saveQuestStep(firstPending.copy(status = "ACTIVE"))
            }
            val st = storyDao.getState(campaignId) ?: StoryStateEntity(campaignId = campaignId)
            recordConsequenceUnlocked(
                campaignId = campaignId,
                spec = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceSpec(
                    type = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.QUEST_ACCEPTED,
                    summary = "Accepted quest: ${activated.title}",
                    targetNpcId = activated.giverNpcId,
                    locationId = st.currentLocationId,
                    idempotencyKey = "qaccept_${activated.id}_d${st.day}",
                    allowWitnesses = false,
                    countAsFriction = false
                )
            )
            result = activated
        }
        return result
    }

    suspend fun declineOfferedQuest(
        campaignId: String,
        questId: String
    ): QuestEntity? {
        var result: QuestEntity? = null
        runAtomicTransaction(campaignId) {
            val existing = storyDao.getQuests(campaignId).firstOrNull { it.id == questId } ?: return@runAtomicTransaction
            if (!existing.status.equals("OFFERED", ignoreCase = true)) return@runAtomicTransaction
            val demoted = existing.copy(status = "LEAD")
            storyDao.saveQuest(demoted)
            val st = storyDao.getState(campaignId) ?: StoryStateEntity(campaignId = campaignId)
            val flagsObj = runCatching { JSONObject(st.flags) }.getOrDefault(JSONObject())
            NestedFlagsCodec.setQuestDeclinedUntilDay(
                flagsObj,
                demoted.id,
                st.day + com.dmgallery.campfire.dnd.ConsequenceEngine.QUEST_DECLINE_COOLDOWN_DAYS
            )
            storyDao.saveState(st.copy(flags = flagsObj.toString()))
            recordConsequenceUnlocked(
                campaignId = campaignId,
                spec = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceSpec(
                    type = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.QUEST_DECLINED,
                    summary = "Declined quest offer: ${demoted.title}",
                    targetNpcId = demoted.giverNpcId,
                    locationId = st.currentLocationId,
                    allowWitnesses = false,
                    countAsFriction = false
                )
            )
            result = demoted
        }
        return result
    }

    suspend fun recordQuestOutcome(
        campaignId: String,
        quest: QuestEntity,
        completed: Boolean
    ): com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceRecordResult {
        val giver = quest.giverNpcId.takeIf { it.isNotBlank() }?.let { gid ->
            storyDao.getNpcs(campaignId).firstOrNull { it.id == gid }
        }
        val st = storyDao.getState(campaignId)
        val locId = quest.targetLocationId.ifBlank { st?.currentLocationId.orEmpty() }
        return recordConsequenceEvent(
            campaignId = campaignId,
            spec = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceSpec(
                type = if (completed) {
                    com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.QUEST_COMPLETED
                } else {
                    com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.QUEST_FAILED
                },
                summary = if (completed) "Completed quest: ${quest.title}." else "Failed quest: ${quest.title}.",
                targetNpcId = giver?.id.orEmpty(),
                targetFactionId = giver?.factionId.orEmpty(),
                locationId = locId,
                idempotencyKey = "quest_${if (completed) "done" else "fail"}_${quest.id}",
                allowWitnesses = false,
                countAsFriction = !completed
            )
        )
    }

    suspend fun clearLastTurnLedgerNpcIds(campaignId: String) {
        updateStateFlags(campaignId, createIfMissing = false) { latest, flagsObj ->
            NestedFlagsCodec.setLastTurnLedgerNpcIds(flagsObj, emptySet())
            latest
        }
    }

    /**
     * Single atomic door for all consequential world events, attitude/standing/settlement mutations,
     * faction threshold enforcement, rival promotion/scheduling, and immediate reaction state effects.
     */
    suspend fun recordConsequenceEvent(
        campaignId: String,
        spec: com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceSpec
    ): com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceRecordResult {
        var out = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceRecordResult(recorded = false)
        runAtomicTransaction(campaignId) {
            out = recordConsequenceUnlocked(campaignId, spec)
        }
        return out
    }

    private suspend fun recordConsequenceUnlocked(
        campaignId: String,
        spec: ConsequenceEngine.ConsequenceSpec
    ): ConsequenceEngine.ConsequenceRecordResult {
        val st = storyDao.getState(campaignId) ?: StoryStateEntity(campaignId = campaignId)
        val flagsObj = runCatching { JSONObject(st.flags) }.getOrDefault(JSONObject())
        val existingEvents = storyDao.getEvents(campaignId)

        val eventId = if (spec.idempotencyKey.isNotBlank()) {
            "cons_${campaignId}_${spec.idempotencyKey}"
        } else {
            "ev_${spec.type.name.lowercase()}_${UUID.randomUUID().toString().take(8)}"
        }
        val duplicate = existingEvents.firstOrNull { it.id == eventId }
        if (duplicate != null) {
            return ConsequenceEngine.ConsequenceRecordResult(
                recorded = false,
                deduplicated = true,
                event = duplicate,
                appliedDeltas = ConsequenceEngine.AppliedDeltas.fromJsonString(duplicate.appliedDeltasJson)
            )
        }

        val effectiveLocId = spec.locationId.ifBlank { st.currentLocationId }
        val allNpcs = storyDao.getNpcs(campaignId).toMutableList()
        val allFactions = storyDao.getFactions(campaignId).toMutableList()
        val allSettlements = settlementDao?.getAllForCampaign(campaignId)?.toMutableList() ?: mutableListOf()
        val allShops = shopDao?.getAllForCampaign(campaignId).orEmpty()
        val merchantNpcIds = allShops.mapNotNull { it.shopkeeperNpcId.takeIf { id -> id.isNotBlank() } }.toSet()

        val targetNpcIdx = if (spec.targetNpcId.isNotBlank()) {
            allNpcs.indexOfFirst { it.id == spec.targetNpcId }
        } else -1
        val targetNpc = if (targetNpcIdx >= 0) allNpcs[targetNpcIdx] else null

        val witnessNpcs: List<NpcEntity> = if (!spec.allowWitnesses) {
            emptyList()
        } else if (spec.explicitWitnessIds != null) {
            val wSet = spec.explicitWitnessIds.toSet()
            allNpcs.filter { it.id in wSet && it.id != targetNpc?.id && it.isPresentAndTalkable() }
        } else if (effectiveLocId.isNotBlank()) {
            allNpcs.filter { npc ->
                npc.id != targetNpc?.id &&
                    npc.isPresentAndTalkable() &&
                    isVisiblyPresentAt(npc, effectiveLocId, flagsObj) &&
                    NpcGossipEngine.isAwakeAndListening(flagsObj, npc, st.minuteOfDay)
            }
        } else {
            emptyList()
        }

        val localSettlementIdx = when {
            spec.targetSettlementId.isNotBlank() -> allSettlements.indexOfFirst { it.id == spec.targetSettlementId }
            effectiveLocId.isNotBlank() -> allSettlements.indexOfFirst { it.locationId == effectiveLocId }
            else -> -1
        }
        val localSettlement = if (localSettlementIdx >= 0) allSettlements[localSettlementIdx] else null

        val targetShopSettlement = targetNpc?.let { tn ->
            val shop = allShops.firstOrNull { it.shopkeeperNpcId == tn.id }
            shop?.settlementId?.takeIf { it.isNotBlank() }?.let { sid -> allSettlements.firstOrNull { it.id == sid } }
        }

        val resolvedFactionId = listOf(
            spec.targetFactionId,
            targetNpc?.factionId.orEmpty(),
            targetShopSettlement?.controllingFactionId.orEmpty(),
            localSettlement?.controllingFactionId.orEmpty()
        ).firstOrNull { it.isNotBlank() }.orEmpty()
        val factionIdx = if (resolvedFactionId.isNotBlank()) {
            allFactions.indexOfFirst { it.id == resolvedFactionId }
        } else -1

        val priorAttackOnEncounter = if (spec.type == ConsequenceEngine.ConsequenceEventType.KILL_INNOCENT && spec.idempotencyKey.startsWith("kill_")) {
            val encSuffix = spec.idempotencyKey.removePrefix("kill_")
            existingEvents.firstOrNull { it.id == "cons_${campaignId}_attack_$encSuffix" }
        } else null
        val priorAttackApplied = priorAttackOnEncounter?.let { ConsequenceEngine.AppliedDeltas.fromJsonString(it.appliedDeltasJson) }

        val base = ConsequenceEngine.baseDeltasFor(spec.type)
        val rawTargetDelta = spec.explicitTargetAttitudeDelta ?: base.targetNpcDelta
        val rawWitnessDelta = base.witnessNpcDelta
        val rawFactionDelta = spec.explicitFactionDelta ?: base.factionDelta
        val rawSettlementDelta = spec.explicitSettlementDelta ?: base.settlementDelta

        val npcApplied = LinkedHashMap<String, Int>()
        val factionApplied = LinkedHashMap<String, Int>()
        val settlementApplied = LinkedHashMap<String, Int>()
        val touchedNpcIds = NestedFlagsCodec.getLastTurnLedgerNpcIds(flagsObj).toMutableSet()
        val worldFactsAdded = mutableListOf<String>()

        var updatedTargetNpc: NpcEntity? = targetNpc
        if (targetNpc != null) {
            var effectiveDelta = rawTargetDelta
            if (effectiveDelta > 0 && ConsequenceEngine.isRepeatableGiftType(spec.type)) {
                val cap = NestedFlagsCodec.getRepGiftCap(flagsObj, targetNpc.id)
                val todayUsed = if (cap.lastDay == st.day) cap.dayGain else 0
                val dayRemaining = (ConsequenceEngine.REPEATABLE_GIFT_DAILY_CAP - todayUsed).coerceAtLeast(0)
                val lifeRemaining = (ConsequenceEngine.REPEATABLE_GIFT_LIFETIME_CAP - cap.lifetimeGain).coerceAtLeast(0)
                effectiveDelta = minOf(effectiveDelta, dayRemaining, lifeRemaining)
                if (effectiveDelta > 0) {
                    NestedFlagsCodec.setRepGiftCap(
                        flagsObj,
                        targetNpc.id,
                        NestedFlagsCodec.RepGiftCapRecord(
                            lastDay = st.day,
                            dayGain = todayUsed + effectiveDelta,
                            lifetimeGain = cap.lifetimeGain + effectiveDelta
                        )
                    )
                }
            }
            val nextAtt = if (spec.type == ConsequenceEngine.ConsequenceEventType.KILL_INNOCENT) {
                ConsequenceEngine.ATTITUDE_MIN
            } else {
                (targetNpc.attitude + effectiveDelta).coerceIn(ConsequenceEngine.ATTITUDE_MIN, ConsequenceEngine.ATTITUDE_MAX)
            }
            val appliedDelta = nextAtt - targetNpc.attitude
            val nextStatus = if (spec.type == ConsequenceEngine.ConsequenceEventType.KILL_INNOCENT) "DEAD" else targetNpc.status
            val nextNpc = targetNpc.copy(attitude = nextAtt, status = nextStatus)
            if (nextNpc != targetNpc) {
                storyDao.saveNpc(nextNpc)
                allNpcs[targetNpcIdx] = nextNpc
                updatedTargetNpc = nextNpc
            }
            if (appliedDelta != 0) {
                npcApplied[targetNpc.id] = appliedDelta
                touchedNpcIds.add(targetNpc.id)
            }
        }

        val updatedWitnesses = mutableListOf<NpcEntity>()
        for (w in witnessNpcs) {
            val wIdx = allNpcs.indexOfFirst { it.id == w.id }
            if (wIdx < 0) continue
            val currentW = allNpcs[wIdx]
            var delta = rawWitnessDelta
            if (priorAttackApplied != null && delta < 0) {
                val alreadyApplied = priorAttackApplied.npcDeltas[w.id] ?: 0
                delta = (delta - alreadyApplied).coerceAtMost(0)
            }
            val nextAtt = (currentW.attitude + delta).coerceIn(ConsequenceEngine.ATTITUDE_MIN, ConsequenceEngine.ATTITUDE_MAX)
            val appliedDelta = nextAtt - currentW.attitude
            val nextW = if (appliedDelta != 0) currentW.copy(attitude = nextAtt) else currentW
            if (nextW != currentW) {
                storyDao.saveNpc(nextW)
                allNpcs[wIdx] = nextW
                npcApplied[w.id] = appliedDelta
                touchedNpcIds.add(w.id)
            }
            updatedWitnesses.add(nextW)
        }

        val withdrawnQuests = mutableListOf<String>()
        val restoredQuests = mutableListOf<String>()
        if (factionIdx >= 0 && rawFactionDelta != 0) {
            val fac = allFactions[factionIdx]
            var delta = rawFactionDelta
            if (priorAttackApplied != null && delta < 0) {
                val alreadyApplied = priorAttackApplied.factionDeltas[fac.id] ?: 0
                delta = (delta - alreadyApplied).coerceAtMost(0)
            }
            val nextStanding = (fac.standing + delta).coerceIn(ConsequenceEngine.STANDING_MIN, ConsequenceEngine.STANDING_MAX)
            val appliedFacDelta = nextStanding - fac.standing
            if (appliedFacDelta != 0) {
                val nextFac = fac.copy(standing = nextStanding)
                storyDao.saveFaction(nextFac)
                allFactions[factionIdx] = nextFac
                factionApplied[fac.id] = appliedFacDelta

                val facNpcIds = allNpcs.filter { it.factionId == fac.id }.map { it.id }.toSet()
                val facLocIds = allSettlements.filter { it.controllingFactionId == fac.id }
                    .mapNotNull { it.locationId.takeIf { id -> id.isNotBlank() } }.toSet()
                val questsNow = storyDao.getQuests(campaignId)
                if (nextStanding <= ConsequenceEngine.FACTION_HOSTILE_THRESHOLD) {
                    for (q in questsNow) {
                        val belongsToFac = (q.giverNpcId in facNpcIds) || (q.targetLocationId.isNotBlank() && q.targetLocationId in facLocIds)
                        if (belongsToFac && (q.status.equals("LEAD", ignoreCase = true) || q.status.equals("OFFERED", ignoreCase = true))) {
                            storyDao.saveQuest(q.copy(status = "WITHDRAWN"))
                            withdrawnQuests.add(q.title)
                        }
                    }
                } else if (nextStanding >= ConsequenceEngine.FACTION_WITHDRAWN_RECOVERY_THRESHOLD) {
                    for (q in questsNow) {
                        val belongsToFac = (q.giverNpcId in facNpcIds) || (q.targetLocationId.isNotBlank() && q.targetLocationId in facLocIds)
                        if (belongsToFac && q.status.equals("WITHDRAWN", ignoreCase = true)) {
                            storyDao.saveQuest(q.copy(status = "LEAD"))
                            restoredQuests.add(q.title)
                        }
                    }
                }
            }
        }

        if (localSettlementIdx >= 0 && rawSettlementDelta != 0) {
            val settle = allSettlements[localSettlementIdx]
            var delta = rawSettlementDelta
            if (priorAttackApplied != null && delta < 0) {
                val alreadyApplied = priorAttackApplied.settlementDeltas[settle.id] ?: 0
                delta = (delta - alreadyApplied).coerceAtMost(0)
            }
            val nextSettleAtt = (settle.attitude + delta).coerceIn(ConsequenceEngine.SETTLEMENT_ATTITUDE_MIN, ConsequenceEngine.SETTLEMENT_ATTITUDE_MAX)
            val appliedSettleDelta = nextSettleAtt - settle.attitude
            if (appliedSettleDelta != 0) {
                val nextSettle = settle.copy(attitude = nextSettleAtt)
                settlementDao?.save(nextSettle)
                allSettlements[localSettlementIdx] = nextSettle
                settlementApplied[settle.id] = appliedSettleDelta
            }
        }
        if (spec.type == ConsequenceEngine.ConsequenceEventType.SAVE_SETTLEMENT ||
            spec.type == ConsequenceEngine.ConsequenceEventType.HARM_SETTLEMENT ||
            (spec.type == ConsequenceEngine.ConsequenceEventType.KILL_INNOCENT && localSettlement != null)
        ) {
            val settleName = localSettlement?.name.orEmpty().ifBlank {
                storyDao.getLocations(campaignId).firstOrNull { it.id == effectiveLocId }?.name.orEmpty()
            }
            val fact = if (settleName.isNotBlank()) "[Day ${st.day}] ${spec.summary.trim()} ($settleName)" else "[Day ${st.day}] ${spec.summary.trim()}"
            NestedFlagsCodec.addWorldFact(flagsObj, fact)
            worldFactsAdded.add(fact)
        }

        var newlyPromotedRival: ConsequenceEngine.RivalRecord? = null
        val frictionPts = when {
            !spec.countAsFriction -> 0
            base.frictionPoints > 0 -> base.frictionPoints
            spec.type == ConsequenceEngine.ConsequenceEventType.SOCIAL_SHIFT && rawTargetDelta <= -2 -> 1
            else -> 0
        }
        if (frictionPts > 0) {
            val rivals = NestedFlagsCodec.getRivals(flagsObj)
            val frictionCandidates = buildList {
                if (updatedTargetNpc != null && updatedTargetNpc.status.equals("ALIVE", ignoreCase = true)) {
                    add(updatedTargetNpc)
                }
                if (spec.type == ConsequenceEngine.ConsequenceEventType.KILL_INNOCENT) {
                    updatedWitnesses.filter { it.status.equals("ALIVE", ignoreCase = true) }.forEach { add(it) }
                }
            }.distinctBy { it.id }

            for (cand in frictionCandidates) {
                val rIdx = rivals.indexOfFirst { it.npcId == cand.id }
                val existingRival = if (rIdx >= 0) rivals[rIdx] else ConsequenceEngine.RivalRecord(
                    npcId = cand.id,
                    npcName = cand.name,
                    factionId = cand.factionId
                )
                if (existingRival.resolved) continue
                val nextEvents = if (eventId in existingRival.distinctEventIds) {
                    existingRival.distinctEventIds
                } else {
                    existingRival.distinctEventIds + eventId
                }
                val addedPts = if (eventId in existingRival.distinctEventIds) 0 else frictionPts
                var nextRec = existingRival.copy(
                    npcName = cand.name,
                    factionId = cand.factionId.ifBlank { existingRival.factionId },
                    frictionScore = existingRival.frictionScore + addedPts,
                    distinctEventIds = nextEvents
                )
                val eligibleToPromote = !nextRec.promoted &&
                    nextRec.distinctEventIds.size >= ConsequenceEngine.RIVAL_PROMOTION_DISTINCT_EVENTS &&
                    nextRec.frictionScore >= ConsequenceEngine.RIVAL_PROMOTION_MIN_FRICTION &&
                    cand.attitude <= ConsequenceEngine.RIVAL_PROMOTION_MAX_ATTITUDE &&
                    cand.status.equals("ALIVE", ignoreCase = true)
                if (eligibleToPromote) {
                    val schedId = "rival_act_${cand.id}_1"
                    val triggerAbs = WorldClockEngine.absoluteMinute(st.day + 2, 600)
                    val schedEvt = ScheduledWorldEvent(
                        id = schedId,
                        title = "${cand.name} moves against you",
                        description = "${cand.name} has sworn to settle the score and sends trouble your way.",
                        triggerAbsoluteMinute = triggerAbs,
                        interrupts = false,
                        effects = listOf(
                            WorldEffectSpec(
                                kind = WorldEffectKind.REVEAL_FACT,
                                target = cand.id,
                                value = "[Day ${st.day + 2}] Your rival ${cand.name} strikes back against your reputation."
                            )
                        )
                    )
                    val schedList = WorldClockEngine.getScheduledEvents(flagsObj)
                    schedList.removeAll { it.id == schedId }
                    schedList.add(schedEvt)
                    WorldClockEngine.setScheduledEvents(flagsObj, schedList.sortedBy { it.triggerAbsoluteMinute })

                    nextRec = nextRec.copy(
                        promoted = true,
                        promotedDay = st.day,
                        escalationStage = 1,
                        scheduledEventId = schedId
                    )
                    newlyPromotedRival = nextRec
                    val rivalFact = "[Day ${st.day}] ${cand.name} has become your rival after repeated clashes."
                    NestedFlagsCodec.addWorldFact(flagsObj, rivalFact)
                    worldFactsAdded.add(rivalFact)
                    storyDao.saveEvent(
                        StoryEventEntity(
                            id = "ev_rival_prom_${cand.id}_${st.day}",
                            campaignId = campaignId,
                            day = st.day,
                            minute = st.minuteOfDay,
                            type = ConsequenceEngine.ConsequenceEventType.RIVAL_PROMOTED.name,
                            payload = "${cand.name} became your rival after repeated hostilities.",
                            source = "APP",
                            actorId = "PLAYER",
                            targetId = cand.id,
                            locationId = effectiveLocId,
                            magnitude = 3,
                            permanent = true
                        )
                    )
                }
                if (rIdx >= 0) rivals[rIdx] = nextRec else rivals.add(nextRec)
            }
            NestedFlagsCodec.setRivals(flagsObj, rivals)
        }

        val reactions = ConsequenceEngine.selectImmediateReactions(
            eventType = spec.type,
            targetNpc = updatedTargetNpc,
            witnesses = updatedWitnesses,
            merchantNpcIds = merchantNpcIds,
            inSettlement = localSettlement != null
        )
        val allLocationsForFlee = if (reactions.any { it.kind == ConsequenceEngine.ImmediateReactionKind.FLEE }) {
            storyDao.getLocations(campaignId).associateBy { it.id }
        } else emptyMap()
        val effectiveLocEntity = allLocationsForFlee[effectiveLocId]
        val effectiveParentId = effectiveLocEntity?.parentId.orEmpty().ifBlank { effectiveLocId }
        val effectiveRegion = effectiveLocEntity?.region.orEmpty()
        val allEdges = if (reactions.any { it.kind == ConsequenceEngine.ImmediateReactionKind.FLEE }) {
            storyDao.getEdges(campaignId)
        } else emptyList()
        var guardsScheduledThisEvent = false
        for (react in reactions) {
            when (react.kind) {
                ConsequenceEngine.ImmediateReactionKind.FLEE -> {
                    // Defect 2: fleeing witnesses retreat intra-town only — never teleport across world edges to another town.
                    val intraTownEdge = allEdges.firstOrNull { edge ->
                        !edge.locked && !edge.hidden && (edge.fromId == effectiveLocId || edge.toId == effectiveLocId) && run {
                            val candId = if (edge.fromId == effectiveLocId) edge.toId else edge.fromId
                            val candLoc = allLocationsForFlee[candId]
                            candLoc != null && (
                                candLoc.parentId == effectiveParentId ||
                                    candLoc.id == effectiveParentId ||
                                    (edge.travelMinutes <= 15 && (effectiveRegion.isBlank() || candLoc.region.equals(effectiveRegion, ignoreCase = true)))
                                )
                        }
                    }
                    val fleeDest = intraTownEdge?.let { if (it.fromId == effectiveLocId) it.toId else it.fromId }.orEmpty()
                    val rIdx = allNpcs.indexOfFirst { it.id == react.npcId }
                    if (rIdx >= 0) {
                        val fleeing = allNpcs[rIdx]
                        if (fleeDest.isNotBlank()) {
                            val movedNpc = fleeing.copy(lastSeenLocationId = fleeDest)
                            storyDao.saveNpc(movedNpc)
                            allNpcs[rIdx] = movedNpc
                        }
                        NestedFlagsCodec.setNpcAvoidingUntilDay(flagsObj, fleeing.id, st.day + 2)
                    }
                }
                ConsequenceEngine.ImmediateReactionKind.CALL_GUARDS -> {
                    if (!guardsScheduledThisEvent && effectiveLocId.isNotBlank()) {
                        guardsScheduledThisEvent = true
                        val curHeat = NestedFlagsCodec.getLocationHeat(flagsObj, effectiveLocId)
                        NestedFlagsCodec.setLocationHeat(flagsObj, effectiveLocId, curHeat + 1)
                        val triggerAbs = WorldClockEngine.absoluteMinute(st.day, st.minuteOfDay) + 10
                        val guardEvtId = "guard_resp_${effectiveLocId}_${st.day}_${st.minuteOfDay}"
                        val guardEvt = ScheduledWorldEvent(
                            id = guardEvtId,
                            title = "Local guards respond to the alarm",
                            description = "Local guards arrive to confront you over the disturbance.",
                            triggerAbsoluteMinute = triggerAbs,
                            interrupts = true,
                            effects = listOf(
                                WorldEffectSpec(
                                    kind = WorldEffectKind.SPAWN_ENCOUNTER,
                                    target = "Guard",
                                    amount = 1
                                )
                            )
                        )
                        val schedList = WorldClockEngine.getScheduledEvents(flagsObj)
                        schedList.removeAll { it.id == guardEvtId }
                        schedList.add(guardEvt)
                        WorldClockEngine.setScheduledEvents(flagsObj, schedList.sortedBy { it.triggerAbsoluteMinute })
                    }
                }
                ConsequenceEngine.ImmediateReactionKind.REFUSE_SERVICE -> {
                    NestedFlagsCodec.addServiceRefusal(flagsObj, react.npcId)
                }
                else -> Unit
            }
        }

        val applied = ConsequenceEngine.AppliedDeltas(
            npcDeltas = npcApplied,
            factionDeltas = factionApplied,
            settlementDeltas = settlementApplied
        )
        val witnessJson = JSONArray(updatedWitnesses.map { it.id }).toString()
        val eventEntity = StoryEventEntity(
            id = eventId,
            campaignId = campaignId,
            day = st.day,
            minute = st.minuteOfDay,
            type = spec.type.name,
            payload = spec.summary.trim(),
            source = spec.source,
            applied = true,
            actorId = spec.actorId,
            targetId = spec.targetNpcId.ifBlank { resolvedFactionId }.ifBlank { localSettlement?.id.orEmpty() },
            witnessIdsJson = witnessJson,
            locationId = effectiveLocId,
            magnitude = spec.magnitude.coerceIn(1, 3),
            permanent = spec.permanent || spec.magnitude >= 3,
            decayed = false,
            appliedDeltasJson = applied.toJsonString()
        )
        storyDao.saveEvent(eventEntity)

        NestedFlagsCodec.setLastTurnLedgerNpcIds(flagsObj, touchedNpcIds)
        if (spec.summary.isNotBlank()) {
            NestedFlagsCodec.setLastCommittedOutcome(flagsObj, spec.summary)
        }
        storyDao.saveState(st.copy(flags = flagsObj.toString()))

        return ConsequenceEngine.ConsequenceRecordResult(
            recorded = true,
            event = eventEntity,
            appliedDeltas = applied,
            immediateReactions = reactions,
            newlyPromotedRival = newlyPromotedRival,
            withdrawnQuestTitles = withdrawnQuests,
            restoredQuestTitles = restoredQuests,
            worldFactsAdded = worldFactsAdded
        )
    }

    /**
     * Daily non-permanent consequence decay (invoked by [WorldEcologyEngine.tickUpToDay]):
     * - Magnitude 1 events decay after 3 days; Magnitude 2 after 7 days; Magnitude 3 / permanent NEVER decay.
     * - Reverses ONLY actual negative NPC deltas recorded in `appliedDeltasJson`.
     * - At most +1 attitude recovery per NPC per daily tick, never crossing 0.
     * - Active promoted rivals never relax via decay.
     * - Faction standing and settlement attitude NEVER decay.
     */
    suspend fun applyEventDecayForDay(campaignId: String, currentDay: Int): Int {
        var decayedEventsCount = 0
        runAtomicTransaction(campaignId) {
            val st = storyDao.getState(campaignId) ?: return@runAtomicTransaction
            val flagsObj = runCatching { JSONObject(st.flags) }.getOrDefault(JSONObject())
            val activeRivalIds = NestedFlagsCodec.getRivals(flagsObj)
                .filter { it.promoted && !it.resolved }
                .map { it.npcId }
                .toSet()

            val allEvents = storyDao.getEvents(campaignId)
            val eligible = allEvents.filter { ConsequenceEngine.isEligibleForDecay(it, currentDay) }
            if (eligible.isEmpty()) return@runAtomicTransaction

            val npcs = storyDao.getNpcs(campaignId).toMutableList()
            val decayedNpcThisTick = mutableSetOf<String>()

            for (ev in eligible) {
                val applied = ConsequenceEngine.AppliedDeltas.fromJsonString(ev.appliedDeltasJson)
                val negEntries = applied.npcDeltas.filterValues { it < 0 }
                if (negEntries.isEmpty()) {
                    storyDao.saveEvent(ev.copy(decayed = true))
                    decayedEventsCount++
                    continue
                }
                val nextReversed = applied.reversedNpcDeltas.toMutableMap()
                var anyPendingNonRival = false

                for ((npcId, negDelta) in negEntries) {
                    val alreadyRev = nextReversed[npcId] ?: 0
                    val remaining = negDelta + alreadyRev
                    if (remaining >= 0) continue
                    if (npcId in activeRivalIds) continue

                    val nIdx = npcs.indexOfFirst { it.id == npcId }
                    if (nIdx < 0) continue
                    val npc = npcs[nIdx]
                    if (!npc.status.equals("ALIVE", ignoreCase = true)) continue

                    if (npcId !in decayedNpcThisTick && npc.attitude < 0) {
                        val nextAtt = (npc.attitude + 1).coerceAtMost(0)
                        if (nextAtt != npc.attitude) {
                            val updatedNpc = npc.copy(attitude = nextAtt)
                            storyDao.saveNpc(updatedNpc)
                            npcs[nIdx] = updatedNpc
                        }
                        decayedNpcThisTick.add(npcId)
                        nextReversed[npcId] = alreadyRev + 1
                        if (negDelta + alreadyRev + 1 < 0 && nextAtt < 0) {
                            anyPendingNonRival = true
                        }
                    } else if (npc.attitude < 0) {
                        anyPendingNonRival = true
                    }
                }

                val updatedApplied = applied.copy(reversedNpcDeltas = nextReversed)
                val markFullyDecayed = !anyPendingNonRival
                storyDao.saveEvent(
                    ev.copy(
                        decayed = markFullyDecayed,
                        appliedDeltasJson = updatedApplied.toJsonString()
                    )
                )
                if (markFullyDecayed) decayedEventsCount++
            }
        }
        return decayedEventsCount
    }

    fun isHiddenOrSecretSceneNpc(npc: NpcEntity): Boolean {
        val st = npc.status.trim().uppercase()
        if (st == "DEAD" || st == "DETAINED" || st == "MISSING" || st == "FLED" || st == "HIDDEN" || st == "UNCONSCIOUS") {
            return true
        }
        val met = npc.metState.trim().uppercase()
        if (met == "HIDDEN") return true
        val roleLow = npc.role.lowercase()
        val isPhysicallyConcealed = roleLow.contains("off-screen") ||
            roleLow.contains("offscreen") ||
            roleLow.contains("in hiding") ||
            roleLow.contains("concealed") ||
            roleLow.contains("unseen") ||
            roleLow.contains("hidden spy") ||
            roleLow.contains("secret agent") ||
            roleLow.contains("secret informant") ||
            roleLow.contains("undercover")
        if (met == "UNKNOWN" && isPhysicallyConcealed) return true
        return false
    }

    private fun isMaskedStrangerArchetype(npc: NpcEntity): Boolean {
        val roleLow = npc.role.lowercase()
        val nameLow = npc.name.lowercase()
        return roleLow.contains("innkeeper") ||
            roleLow.contains("barkeep") ||
            roleLow.contains("tavern") ||
            roleLow.contains("cultist") ||
            roleLow.contains("hidden") ||
            roleLow.contains("spy") ||
            nameLow.startsWith("brother ")
    }

    fun isVisiblyPresentAt(npc: NpcEntity, locationId: String, flagsObj: JSONObject? = null): Boolean {
        if (locationId.isBlank()) return false
        if (isHiddenOrSecretSceneNpc(npc)) return false
        if (flagsObj != null && TieredMapEngine.isNpcInTransit(flagsObj, npc.id)) {
            return false
        }
        val npcLoc = npc.lastSeenLocationId.ifBlank { npc.homeLocationId }
        return npcLoc == locationId
    }

    /**
     * Promotes visibly present ALIVE, non-hidden/non-secret NPCs at [locationId] from UNKNOWN -> MET
     * and records player-observed location in `npcObservedMemory`.
     * Hidden, secret, detained, dead, in-transit, and off-screen NPCs are never promoted.
     */
    suspend fun promoteVisiblyPresentNpcsAtLocation(
        campaignId: String,
        locationId: String,
        skipMaskedStrangerArchetypes: Boolean = false
    ): Int {
        if (locationId.isBlank()) return 0
        var promoted = 0
        runAtomicTransaction(campaignId) {
            val st = storyDao.getState(campaignId)
            val curDay = st?.day ?: 1
            val flagsObj = runCatching { JSONObject(st?.flags.orEmpty()) }.getOrDefault(JSONObject())
            var flagsChanged = false
            val npcs = storyDao.getNpcs(campaignId)
            for (npc in npcs) {
                if (!isVisiblyPresentAt(npc, locationId, flagsObj)) continue
                if (skipMaskedStrangerArchetypes && isMaskedStrangerArchetype(npc)) continue
                val existingObs = NestedFlagsCodec.getNpcObservedMemory(flagsObj, npc.id)
                if (existingObs == null || existingObs.locationId != locationId || existingObs.day != curDay) {
                    NestedFlagsCodec.setNpcObservedMemory(flagsObj, npc.id, locationId, curDay, "OBSERVED")
                    flagsChanged = true
                }
                if (!npc.metState.equals("MET", ignoreCase = true)) {
                    storyDao.saveNpc(
                        npc.copy(
                            metState = "MET",
                            lastSeenLocationId = locationId,
                            lastSeenDay = curDay
                        )
                    )
                    promoted++
                }
            }
            if (flagsChanged && st != null) {
                storyDao.saveState(st.copy(flags = flagsObj.toString()))
            }
        }
        return promoted
    }

    /**
     * Idempotently commits a named scene/encounter NPC into Room so combat, dialog, witnesses,
     * Journal People, and STATE reference one canonical NpcEntity.
     * Deduplicates by stable [sourceKey] (stored in `kbEntryId` as `src:<key>`), then by
     * exact normalized name at the location or campaign-wide alive NPC; repeated triggers never clone.
     */
    suspend fun ensureCommittedSceneNpc(
        campaignId: String,
        name: String,
        role: String = "Local contact",
        locationId: String = "",
        factionId: String = "",
        sourceKey: String = "",
        defaultAttitude: Int = 0
    ): NpcEntity {
        val cleanName = name.trim().ifBlank { "Local Contact" }
        val normalizedKey = sourceKey.trim().lowercase().replace(Regex("[^a-z0-9_:-]+"), "_")
        val sourceTag = if (normalizedKey.isNotBlank()) "src:$normalizedKey" else ""
        lateinit var result: NpcEntity
        runAtomicTransaction(campaignId) {
            val st = storyDao.getState(campaignId)
            val effectiveLocId = locationId.ifBlank { st?.currentLocationId.orEmpty() }
            val curDay = st?.day ?: 1
            val allNpcs = storyDao.getNpcs(campaignId)

            val existing = (if (sourceTag.isNotBlank()) {
                allNpcs.firstOrNull { it.kbEntryId.equals(sourceTag, ignoreCase = true) }
            } else null)
                ?: allNpcs.firstOrNull {
                    it.name.equals(cleanName, ignoreCase = true) &&
                        !it.status.equals("DEAD", ignoreCase = true) &&
                        (effectiveLocId.isBlank() ||
                            it.lastSeenLocationId == effectiveLocId ||
                            (it.lastSeenLocationId.isBlank() && it.homeLocationId == effectiveLocId))
                }
                ?: allNpcs.firstOrNull {
                    it.name.equals(cleanName, ignoreCase = true) && !it.status.equals("DEAD", ignoreCase = true)
                }

            if (existing != null) {
                val updated = existing.copy(
                    metState = if (isHiddenOrSecretSceneNpc(existing)) existing.metState else "MET",
                    lastSeenLocationId = effectiveLocId.ifBlank { existing.lastSeenLocationId },
                    lastSeenDay = curDay,
                    factionId = existing.factionId.ifBlank { factionId }
                )
                if (updated != existing) {
                    storyDao.saveNpc(updated)
                }
                result = updated
            } else {
                val nextRoster = nextRosterId("N", allNpcs.map { it.rosterId })
                val stableId = if (normalizedKey.isNotBlank()) {
                    "${campaignId}_scene_$normalizedKey"
                } else {
                    "${campaignId}_$nextRoster"
                }
                val created = NpcEntity(
                    id = stableId,
                    campaignId = campaignId,
                    rosterId = nextRoster,
                    name = cleanName,
                    kbEntryId = sourceTag,
                    factionId = factionId,
                    homeLocationId = effectiveLocId,
                    lastSeenLocationId = effectiveLocId,
                    lastSeenDay = curDay,
                    metState = "MET",
                    attitude = defaultAttitude.coerceIn(-10, 10),
                    status = "ALIVE",
                    role = role.trim().ifBlank { "Local contact" }
                )
                storyDao.saveNpc(created)
                result = created
            }
        }
        return result
    }

    /**
     * Commits opening scene state into Room BEFORE opening narration is generated:
     * starting location (visited), starting present NPCs (MET + public want), hero sheet
     * (inventory + currency), and quest initial statuses (`LEAD` unless explicitly active).
     */
    suspend fun commitOpeningState(
        campaignId: String,
        preferredLocationName: String = "",
        preferredPresentNpcNames: List<String> = emptyList(),
        allowActiveQuest: Boolean = false
    ): DmStateSnapshot {
        var openingLocForMerchant: LocationEntity? = null
        runAtomicTransaction(campaignId) {
            val st = storyDao.getState(campaignId) ?: StoryStateEntity(campaignId = campaignId, schemaVersion = 3)
            val flagsObj = runCatching { JSONObject(st.flags) }.getOrDefault(JSONObject())
            val locs = storyDao.getLocations(campaignId)
            val chosenLoc = preferredLocationName.trim().takeIf { it.isNotBlank() }?.let { hint ->
                locs.firstOrNull {
                    it.name.equals(hint, ignoreCase = true) ||
                        hint.contains(it.name, ignoreCase = true) ||
                        it.name.contains(hint, ignoreCase = true)
                }
            } ?: locs.firstOrNull { it.id == st.currentLocationId }
                ?: locs.firstOrNull()

            openingLocForMerchant = chosenLoc
            var updatedState = st
            if (chosenLoc != null) {
                if (!chosenLoc.visited) {
                    storyDao.saveLocation(
                        chosenLoc.copy(visited = true, firstVisitedDay = chosenLoc.firstVisitedDay.coerceAtLeast(1))
                    )
                }
                updatedState = updatedState.copy(currentLocationId = chosenLoc.id)
            }

            val allNpcs = storyDao.getNpcs(campaignId)
            val shopsHere = shopDao?.getAllForCampaign(campaignId).orEmpty()
                .filter { chosenLoc != null && it.locationId == chosenLoc.id }
            val shopByKeeperId = shopsHere.associateBy { it.shopkeeperNpcId }

            val presentCandidates = mutableListOf<NpcEntity>()
            if (preferredPresentNpcNames.isNotEmpty()) {
                for (nameHint in preferredPresentNpcNames) {
                    val clean = nameHint.trim()
                    if (clean.isBlank() || clean.equals("Player", ignoreCase = true)) continue
                    val matched = allNpcs.firstOrNull { npc ->
                        !isHiddenOrSecretSceneNpc(npc) &&
                            // Defect 2: never teleport an NPC anchored at another distinct world location into the starting town
                            (chosenLoc == null ||
                                npc.homeLocationId.isBlank() ||
                                npc.homeLocationId == chosenLoc.id ||
                                isVisiblyPresentAt(npc, chosenLoc.id, flagsObj)) &&
                            (npc.name.equals(clean, ignoreCase = true) || npc.name.startsWith(clean, ignoreCase = true))
                    }
                    if (matched != null && presentCandidates.none { it.id == matched.id }) {
                        presentCandidates.add(matched)
                    }
                }
            }
            if (chosenLoc != null) {
                for (npc in allNpcs) {
                    if (isVisiblyPresentAt(npc, chosenLoc.id, flagsObj) && presentCandidates.none { it.id == npc.id }) {
                        presentCandidates.add(npc)
                    }
                }
            }

            for (npc in presentCandidates) {
                val targetLocId = chosenLoc?.id ?: npc.lastSeenLocationId.ifBlank { npc.homeLocationId }
                val updatedNpc = npc.copy(
                    metState = "MET",
                    lastSeenLocationId = targetLocId,
                    lastSeenDay = updatedState.day
                )
                if (updatedNpc != npc) {
                    storyDao.saveNpc(updatedNpc)
                }
                if (targetLocId.isNotBlank()) {
                    NestedFlagsCodec.setNpcObservedMemory(flagsObj, npc.id, targetLocId, updatedState.day, "OBSERVED")
                }
                val existingProf = NestedFlagsCodec.getNpcProfile(flagsObj, npc.id)
                val existingWant = existingProf?.publicWant?.ifBlank { existingProf.wantsAndFears }.orEmpty()
                if (existingWant.isBlank()) {
                    val shop = shopByKeeperId[npc.id]
                    val safeWant = when {
                        shop != null -> "Trade wares at ${shop.name}"
                        npc.role.isNotBlank() && !isSecretRoleText(npc.role) -> "Tend to duties as ${npc.role.trim()}"
                        else -> "Keep local affairs running smoothly"
                    }
                    val nextProf = (existingProf ?: NpcCharacterProfile()).copy(
                        publicRole = existingProf?.publicRole?.ifBlank { if (isSecretRoleText(npc.role)) "local contact" else npc.role } ?: "",
                        publicWant = safeWant
                    )
                    NestedFlagsCodec.setNpcProfile(flagsObj, npc.id, nextProf)
                }
            }

            // Ensure CharacterSheet exists in characters table before opening narration
            val existingChar = characterDao?.getForCampaign(campaignId)
            val heroLevelForEconomy = if (existingChar != null) {
                runCatching { CharacterSheet.fromJson(JSONObject(existingChar.json)).level }.getOrDefault(1).coerceAtLeast(1)
            } else {
                if (characterDao != null) {
                    val defaultSheet = CharacterSheet()
                    characterDao.save(CharacterEntity(campaignId, defaultSheet.toJson().toString(), System.currentTimeMillis()))
                }
                1
            }

            // Enforce quest opening rules: seeded OFFERED quests start as LEAD; if !allowActiveQuest, seeded ACTIVE starts as LEAD too.
            // Amendment 2 / B.1.2: apply a minimal level-scaled economy ceiling across currency + anti-absurdity XP guardrail
            // for starter LEADs. Full quest economy authoring stays in Phase C.
            val openingSkin = loadCampaignSkin(campaignId) ?: CampaignAliasResolver.getActiveSkin()
            val quests = storyDao.getQuests(campaignId)
            val stepsByQuest = storyDao.getQuestSteps(campaignId).groupBy { it.questId }
            for (q in quests) {
                val shouldDemote = q.status.equals("OFFERED", ignoreCase = true) ||
                    (!allowActiveQuest && q.status.equals("ACTIVE", ignoreCase = true))
                val nextStatus = if (shouldDemote) "LEAD" else q.status
                val (normXp, normGold, normItems) = if (nextStatus.equals("LEAD", ignoreCase = true)) {
                    normalizeLeadReward(q.rewardXp, q.rewardGold, q.rewardItems, heroLevelForEconomy, openingSkin)
                } else {
                    Triple(q.rewardXp, q.rewardGold, q.rewardItems)
                }
                if (shouldDemote || normXp != q.rewardXp || normGold != q.rewardGold || normItems != q.rewardItems) {
                    storyDao.saveQuest(q.copy(status = nextStatus, rewardXp = normXp, rewardGold = normGold, rewardItems = normItems))
                }
                if (shouldDemote) {
                    for (step in stepsByQuest[q.id].orEmpty()) {
                        if (step.status.equals("ACTIVE", ignoreCase = true)) {
                            storyDao.saveQuestStep(step.copy(status = "PENDING"))
                        }
                    }
                }
            }

            flagsObj.put("phantomOfferedCleanupV1", true)
            storyDao.saveState(updatedState.copy(flags = flagsObj.toString(), schemaVersion = maxOf(updatedState.schemaVersion, 3)))
        }
        // Idempotently ensure a merchant + catalog exists when the opening location is a trade-capable settlement/trading post
        openingLocForMerchant?.let { loc ->
            val skin = loadCampaignSkin(campaignId) ?: CampaignAliasResolver.getActiveSkin() ?: CampaignSkin.defaultFantasy()
            com.dmgallery.campfire.dnd.DndTownService.ensureMerchantForLocationIfTradeCapable(
                campaignId = campaignId,
                location = loc,
                storyRepository = this,
                skin = skin
            )
        }
        val snapshot = buildDmStateSnapshot(campaignId)
        val openingOptions = com.dmgallery.campfire.dnd.TurnOptionGenerator.generate(snapshot)
        if (openingOptions.isNotEmpty() && snapshot.locationId.isNotBlank()) {
            updateStateFlags(campaignId, createIfMissing = false) { latest, fl ->
                NestedFlagsCodec.setLastGeneratedOptions(
                    fl,
                    NestedFlagsCodec.getSceneEpoch(fl),
                    snapshot.locationId,
                    openingOptions
                )
                latest
            }
        }
        return snapshot
    }

    /**
     * After opening narration is written, verify any ACTIVE quest was actually presented as the job
     * in the opening narration; if not, demote it to LEAD so no phantom active quest appears.
     */
    suspend fun reconcileOpeningActiveQuest(campaignId: String, openingNarration: String): Int {
        val narrLower = openingNarration.lowercase()
        var demoted = 0
        runAtomicTransaction(campaignId) {
            val activeQuests = storyDao.getQuests(campaignId).filter { it.status.equals("ACTIVE", ignoreCase = true) }
            if (activeQuests.isEmpty()) return@runAtomicTransaction
            val stepsByQuest = storyDao.getQuestSteps(campaignId).groupBy { it.questId }
            val stopWords = setOf("the", "and", "for", "with", "from", "that", "this", "into", "your", "their", "about", "find", "quest", "job", "task")
            for (q in activeQuests) {
                val titleLower = q.title.trim().lowercase()
                val titleMatch = titleLower.length >= 4 && narrLower.contains(titleLower)
                val keywords = (q.title + " " + stepsByQuest[q.id]?.firstOrNull()?.playerText.orEmpty())
                    .lowercase()
                    .split(Regex("[^a-z0-9]+"))
                    .filter { it.length >= 4 && it !in stopWords }
                    .distinct()
                val keywordHits = keywords.count { kw -> Regex("\\b${Regex.escape(kw)}\\b").containsMatchIn(narrLower) }
                val presented = titleMatch || (keywords.size >= 2 && keywordHits >= 2)
                if (!presented) {
                    val heroLvl = currentHeroLevelUnlocked(campaignId)
                    val skin = loadCampaignSkin(campaignId) ?: CampaignAliasResolver.getActiveSkin()
                    val (cxp, cgold, citems) = normalizeLeadReward(q.rewardXp, q.rewardGold, q.rewardItems, heroLvl, skin)
                    storyDao.saveQuest(q.copy(status = "LEAD", rewardXp = cxp, rewardGold = cgold, rewardItems = citems))
                    for (step in stepsByQuest[q.id].orEmpty()) {
                        if (step.status.equals("ACTIVE", ignoreCase = true)) {
                            storyDao.saveQuestStep(step.copy(status = "PENDING"))
                        }
                    }
                    demoted++
                }
            }
        }
        return demoted
    }

    // --- Atomic Commerce & Transfers (Single Door under runAtomicTransaction) ---

    suspend fun resolveTradePurchase(
        campaignId: String,
        itemName: String,
        quantity: Int = 1,
        unitPrice: Int,
        merchantName: String = "",
        locationId: String = "",
        merchantNpcId: String = ""
    ): TradeResolutionResult {
        val qty = quantity.coerceAtLeast(1)
        val price = unitPrice.coerceAtLeast(0)
        val totalCost = price * qty
        val skin = loadCampaignSkin(campaignId) ?: CampaignAliasResolver.getActiveSkin() ?: CampaignSkin.defaultFantasy()
        val currLabel = if (totalCost == 1) skin.currencySingular else skin.currencyPlural

        var outcome: TradeResolutionResult? = null
        runAtomicTransaction(campaignId) {
            val sheet = getCharacterSheetUnlocked(campaignId)
            if (sheet == null) {
                outcome = TradeResolutionResult(false, "No character sheet found.", failureReason = "NO_SHEET")
                return@runAtomicTransaction
            }
            if (sheet.gold < totalCost) {
                outcome = TradeResolutionResult(
                    success = false,
                    summary = "Not enough ${skin.currencyPlural} to buy $itemName (have ${sheet.gold}, need $totalCost $currLabel).",
                    failureReason = "INSUFFICIENT_FUNDS",
                    updatedSheet = sheet
                )
                return@runAtomicTransaction
            }
            val updated = sheet.withGoldChange(-totalCost).withItemAdded(itemName.trim(), qty)
            characterDao?.save(CharacterEntity(campaignId, updated.toJson().toString(), System.currentTimeMillis()))
            val st = storyDao.getState(campaignId) ?: StoryStateEntity(campaignId = campaignId)
            val fromPart = if (merchantName.isNotBlank()) " from $merchantName" else ""
            val qtyPart = if (qty > 1) "${qty}x " else ""
            val summary = "Bought $qtyPart${itemName.trim()}$fromPart for $totalCost $currLabel."
            recordConsequenceUnlocked(
                campaignId = campaignId,
                spec = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceSpec(
                    type = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.TRADE_BUY,
                    summary = summary,
                    targetNpcId = merchantNpcId,
                    locationId = locationId.ifBlank { st.currentLocationId },
                    allowWitnesses = false,
                    countAsFriction = false
                )
            )
            outcome = TradeResolutionResult(
                success = true,
                summary = summary,
                updatedSheet = updated,
                transfers = listOf("Paid $totalCost $currLabel", "Received $qtyPart${itemName.trim()}"),
                eventRecorded = true
            )
        }
        return outcome ?: TradeResolutionResult(false, "Trade could not be completed.", failureReason = "ERROR")
    }

    suspend fun resolveTradeSale(
        campaignId: String,
        itemName: String,
        quantity: Int = 1,
        unitPrice: Int,
        merchantName: String = "",
        locationId: String = "",
        merchantNpcId: String = ""
    ): TradeResolutionResult {
        val qty = quantity.coerceAtLeast(1)
        val price = unitPrice.coerceAtLeast(1)
        val totalEarned = price * qty
        val skin = loadCampaignSkin(campaignId) ?: CampaignAliasResolver.getActiveSkin() ?: CampaignSkin.defaultFantasy()
        val currLabel = if (totalEarned == 1) skin.currencySingular else skin.currencyPlural

        var outcome: TradeResolutionResult? = null
        runAtomicTransaction(campaignId) {
            val sheet = getCharacterSheetUnlocked(campaignId)
            if (sheet == null) {
                outcome = TradeResolutionResult(false, "No character sheet found.", failureReason = "NO_SHEET")
                return@runAtomicTransaction
            }
            val owned = sheet.inventory.firstOrNull {
                it.name.equals(itemName.trim(), ignoreCase = true) ||
                    it.name.contains(itemName.trim(), ignoreCase = true)
            }
            if (owned == null || owned.qty < qty) {
                outcome = TradeResolutionResult(
                    success = false,
                    summary = "You do not have ${itemName.trim()} to sell.",
                    failureReason = "ITEM_NOT_OWNED",
                    updatedSheet = sheet
                )
                return@runAtomicTransaction
            }
            val updated = sheet.withoutItem(ItemEntry(owned.name, qty)).withGoldChange(totalEarned)
            characterDao?.save(CharacterEntity(campaignId, updated.toJson().toString(), System.currentTimeMillis()))
            val st = storyDao.getState(campaignId) ?: StoryStateEntity(campaignId = campaignId)
            val toPart = if (merchantName.isNotBlank()) " to $merchantName" else ""
            val qtyPart = if (qty > 1) "${qty}x " else ""
            val summary = "Sold $qtyPart${owned.name}$toPart for $totalEarned $currLabel."
            recordConsequenceUnlocked(
                campaignId = campaignId,
                spec = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceSpec(
                    type = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.TRADE_SELL,
                    summary = summary,
                    targetNpcId = merchantNpcId,
                    locationId = locationId.ifBlank { st.currentLocationId },
                    allowWitnesses = false,
                    countAsFriction = false
                )
            )
            outcome = TradeResolutionResult(
                success = true,
                summary = summary,
                updatedSheet = updated,
                transfers = listOf("Sold $qtyPart${owned.name}", "Received $totalEarned $currLabel"),
                eventRecorded = true
            )
        }
        return outcome ?: TradeResolutionResult(false, "Sale could not be completed.", failureReason = "ERROR")
    }

    suspend fun resolveCurrencyPayment(
        campaignId: String,
        amount: Int,
        recipientNpcId: String = "",
        recipientName: String = "",
        reason: String = "",
        locationId: String = ""
    ): TradeResolutionResult {
        val payAmt = amount.coerceAtLeast(0)
        val skin = loadCampaignSkin(campaignId) ?: CampaignAliasResolver.getActiveSkin() ?: CampaignSkin.defaultFantasy()
        val currLabel = if (payAmt == 1) skin.currencySingular else skin.currencyPlural
        if (payAmt <= 0) {
            return TradeResolutionResult(false, "Payment amount must be greater than zero.", failureReason = "INVALID_AMOUNT")
        }

        var outcome: TradeResolutionResult? = null
        runAtomicTransaction(campaignId) {
            val sheet = getCharacterSheetUnlocked(campaignId)
            if (sheet == null) {
                outcome = TradeResolutionResult(false, "No character sheet found.", failureReason = "NO_SHEET")
                return@runAtomicTransaction
            }
            if (sheet.gold < payAmt) {
                outcome = TradeResolutionResult(
                    success = false,
                    summary = "Not enough ${skin.currencyPlural} to pay $payAmt $currLabel (have ${sheet.gold}).",
                    failureReason = "INSUFFICIENT_FUNDS",
                    updatedSheet = sheet
                )
                return@runAtomicTransaction
            }
            val st = storyDao.getState(campaignId) ?: StoryStateEntity(campaignId = campaignId)
            val effectiveLocId = locationId.ifBlank { st.currentLocationId }
            val resolvedRecipientName = if (recipientNpcId.isNotBlank()) {
                val npc = storyDao.getNpcs(campaignId).firstOrNull { it.id == recipientNpcId }
                val npcLoc = npc?.lastSeenLocationId?.ifBlank { npc.homeLocationId }.orEmpty()
                if (npc == null || !npc.isPresentAndTalkable() || (effectiveLocId.isNotBlank() && npcLoc != effectiveLocId)) {
                    outcome = TradeResolutionResult(
                        success = false,
                        summary = "${recipientName.ifBlank { "That person" }} is not here to accept payment.",
                        failureReason = "RECIPIENT_ABSENT",
                        updatedSheet = sheet
                    )
                    return@runAtomicTransaction
                }
                npc.name
            } else {
                recipientName.trim()
            }

            val updated = sheet.withGoldChange(-payAmt)
            characterDao?.save(CharacterEntity(campaignId, updated.toJson().toString(), System.currentTimeMillis()))
            val toPart = if (resolvedRecipientName.isNotBlank()) " to $resolvedRecipientName" else ""
            val reasonPart = if (reason.isNotBlank()) " ($reason)" else ""
            val summary = "Paid $payAmt $currLabel$toPart$reasonPart."
            recordConsequenceUnlocked(
                campaignId = campaignId,
                spec = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceSpec(
                    type = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.PAYMENT,
                    summary = summary,
                    targetNpcId = recipientNpcId,
                    locationId = effectiveLocId,
                    allowWitnesses = false,
                    countAsFriction = false
                )
            )
            outcome = TradeResolutionResult(
                success = true,
                summary = summary,
                updatedSheet = updated,
                transfers = listOf("Paid $payAmt $currLabel$toPart"),
                eventRecorded = true
            )
        }
        return outcome ?: TradeResolutionResult(false, "Payment could not be completed.", failureReason = "ERROR")
    }

    suspend fun resolveItemTransfer(
        campaignId: String,
        itemName: String,
        quantity: Int = 1,
        recipientNpcId: String = "",
        recipientName: String = "",
        locationId: String = ""
    ): TradeResolutionResult {
        val qty = quantity.coerceAtLeast(1)
        var outcome: TradeResolutionResult? = null
        runAtomicTransaction(campaignId) {
            val sheet = getCharacterSheetUnlocked(campaignId)
            if (sheet == null) {
                outcome = TradeResolutionResult(false, "No character sheet found.", failureReason = "NO_SHEET")
                return@runAtomicTransaction
            }
            val owned = sheet.inventory.firstOrNull {
                it.name.equals(itemName.trim(), ignoreCase = true) ||
                    it.name.contains(itemName.trim(), ignoreCase = true)
            }
            if (owned == null || owned.qty < qty) {
                outcome = TradeResolutionResult(
                    success = false,
                    summary = "You do not have ${itemName.trim()} to give.",
                    failureReason = "ITEM_NOT_OWNED",
                    updatedSheet = sheet
                )
                return@runAtomicTransaction
            }
            val st = storyDao.getState(campaignId) ?: StoryStateEntity(campaignId = campaignId)
            val effectiveLocId = locationId.ifBlank { st.currentLocationId }
            val resolvedRecipientName = if (recipientNpcId.isNotBlank()) {
                val npc = storyDao.getNpcs(campaignId).firstOrNull { it.id == recipientNpcId }
                val npcLoc = npc?.lastSeenLocationId?.ifBlank { npc.homeLocationId }.orEmpty()
                if (npc == null || !npc.isPresentAndTalkable() || (effectiveLocId.isNotBlank() && npcLoc != effectiveLocId)) {
                    outcome = TradeResolutionResult(
                        success = false,
                        summary = "${recipientName.ifBlank { "That person" }} is not here right now.",
                        failureReason = "RECIPIENT_ABSENT",
                        updatedSheet = sheet
                    )
                    return@runAtomicTransaction
                }
                npc.name
            } else {
                recipientName.trim()
            }

            val updated = sheet.withoutItem(ItemEntry(owned.name, qty))
            characterDao?.save(CharacterEntity(campaignId, updated.toJson().toString(), System.currentTimeMillis()))
            val toPart = if (resolvedRecipientName.isNotBlank()) " to $resolvedRecipientName" else ""
            val qtyPart = if (qty > 1) "${qty}x " else ""
            val summary = "Gave $qtyPart${owned.name}$toPart."
            recordConsequenceUnlocked(
                campaignId = campaignId,
                spec = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceSpec(
                    type = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.ITEM_GIVEN,
                    summary = summary,
                    targetNpcId = recipientNpcId,
                    locationId = effectiveLocId,
                    allowWitnesses = false,
                    countAsFriction = false
                )
            )
            outcome = TradeResolutionResult(
                success = true,
                summary = summary,
                updatedSheet = updated,
                transfers = listOf("Gave $qtyPart${owned.name}$toPart"),
                eventRecorded = true
            )
        }
        return outcome ?: TradeResolutionResult(false, "Item transfer could not be completed.", failureReason = "ERROR")
    }

    private suspend fun getCharacterSheetUnlocked(campaignId: String): CharacterSheet? {
        val raw = characterDao?.getForCampaign(campaignId)?.json ?: return null
        return runCatching { CharacterSheet.fromJson(JSONObject(raw)) }.getOrNull()
    }

    private fun isSecretRoleText(text: String): Boolean {
        val low = text.lowercase()
        return listOf("hidden", "secret", "cover", "spy", "traitor", "disguise", "cultist", "saboteur", "killer")
            .any { low.contains(it) }
    }

    /**
     * Single shared secret-masking resolver for NPC personality & voice, used identically by
     * [buildDmStateSnapshot] and [getJournalPeople] so narration personality always matches the journal
     * without leaking unexposed secrets.
     */
    internal fun resolveSafeNpcPersonalityAndVoice(
        npc: NpcEntity,
        profile: NpcCharacterProfile?,
        foundClueTexts: List<String>
    ): Pair<String, String> {
        val exposed = foundClueTexts.any { it.contains(npc.name, ignoreCase = true) }
        fun mask(raw: String, fallback: String): String {
            val clean = raw.trim()
            if (clean.isBlank()) return ""
            return if (!exposed && isSecretRoleText(clean)) fallback else clean
        }
        val safePersonality = profile?.publicPersonality?.trim()?.takeIf { it.isNotBlank() }
            ?: mask(npc.personality, "Guarded and reserved.")
        val safeVoice = profile?.voice?.trim()?.takeIf { it.isNotBlank() }
            ?: safePersonality
        return safePersonality to safeVoice
    }

    /**
     * Builds the single canonical, player-safe Room state snapshot for DM turns, opening scenes,
     * commerce resolution, and deterministic option generation.
     */
    suspend fun buildDmStateSnapshot(
        campaignId: String,
        sheetOverride: CharacterSheet? = null
    ): DmStateSnapshot {
        val state = storyDao.getState(campaignId) ?: StoryStateEntity(campaignId = campaignId)
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val locations = storyDao.getLocations(campaignId)
        val locById = locations.associateBy { it.id }
        val curLoc = locById[state.currentLocationId]
            ?: locations.firstOrNull { it.visited }
            ?: locations.firstOrNull()
        val curLocId = curLoc?.id.orEmpty()
        val prevLocId = flagsObj.optString("previousLocationId", "").trim()

        val edges = storyDao.getEdges(campaignId)
        val exits = if (curLocId.isNotBlank()) {
            edges.filter { !it.hidden && (it.fromId == curLocId || it.toId == curLocId) }
                .mapNotNull { e ->
                    val otherId = if (e.fromId == curLocId) e.toId else e.fromId
                    if (otherId == curLocId) return@mapNotNull null
                    val otherLoc = locById[otherId] ?: return@mapNotNull null
                    DmStateExit(
                        locationId = otherLoc.id,
                        name = otherLoc.name,
                        travelMinutes = e.travelMinutes,
                        visited = otherLoc.visited,
                        locked = e.locked,
                        isPreviousLocation = otherLoc.id == prevLocId
                    )
                }
                .distinctBy { it.locationId }
        } else emptyList()

        val rawPoiStr = curLoc?.pointsOfInterest?.trim().orEmpty()
        val parsedPois = if (rawPoiStr.startsWith("[")) {
            jsonArrayToStrings(rawPoiStr)
        } else if (rawPoiStr.isNotBlank()) {
            rawPoiStr.split(",", ";", "|").map { it.trim() }
        } else {
            emptyList()
        }
        val pois = parsedPois
            .filterNot { it.contains("DM only", ignoreCase = true) || it.contains("secret", ignoreCase = true) }
            .map { it.trim() }
            .filter { it.isNotBlank() }

        val allQuests = storyDao.getQuests(campaignId)
        val allSteps = storyDao.getQuestSteps(campaignId)
        val npcs = storyDao.getNpcs(campaignId)
        val allFactions = storyDao.getFactions(campaignId)
        val factionsById = allFactions.associateBy { it.id }
        val allSettlements = settlementDao?.getAllForCampaign(campaignId).orEmpty()
        val localSettlement = allSettlements.firstOrNull { curLocId.isNotBlank() && it.locationId == curLocId }
        val settlementsHere = allSettlements
            .filter { curLocId.isNotBlank() && it.locationId == curLocId }
            .associateBy { it.id }
        val allShops = shopDao?.getAllForCampaign(campaignId).orEmpty()
        val shopsAtLoc = allShops.filter { s ->
            curLocId.isNotBlank() && (s.locationId == curLocId || s.settlementId in settlementsHere)
        }
        val npcsById = npcs.associateBy { it.id }
        val serviceRefusals = NestedFlagsCodec.getServiceRefusals(flagsObj)
        val activeRivalIds = NestedFlagsCodec.getRivals(flagsObj)
            .filter { it.promoted && !it.resolved }
            .map { it.npcId }
            .toSet()

        val presentShops = shopsAtLoc.map { s ->
            val keeper = s.shopkeeperNpcId.takeIf { it.isNotBlank() }?.let { npcsById[it] }
            val shopSettlement = settlementsHere[s.settlementId] ?: localSettlement
            val facId = keeper?.factionId?.takeIf { it.isNotBlank() }
                ?: shopSettlement?.controllingFactionId.orEmpty()
            val facStanding = factionsById[facId]?.standing ?: 0
            val refused = (keeper?.id in serviceRefusals) ||
                com.dmgallery.campfire.dnd.FactionStandingPolicy.isServiceRefused(facStanding)
            val baseCatalog = ShopItem.fromJson(s.inventoryJson)
            val effCatalog = baseCatalog.map { item ->
                EffectiveShopItem(
                    name = item.name,
                    baseCostGp = item.costGp,
                    effectiveBuyPrice = com.dmgallery.campfire.dnd.ConsequenceEngine.effectiveBuyPrice(item.costGp, facStanding),
                    category = item.category,
                    description = item.description
                )
            }
            DmStateShop(
                shopId = s.id,
                displayName = s.name,
                type = s.type,
                keeperNpcId = keeper?.id ?: s.shopkeeperNpcId,
                keeperName = keeper?.name?.takeIf { it.isNotBlank() } ?: s.shopkeeperName,
                catalog = baseCatalog,
                controllingFactionId = facId,
                controllingFactionStanding = facStanding,
                serviceRefused = refused,
                effectiveCatalog = effCatalog
            )
        }
        val shopByKeeperId = presentShops.filter { it.keeperNpcId.isNotBlank() }.associateBy { it.keeperNpcId }

        val seasons = NestedFlagsCodec.getFactionSeasons(flagsObj)
        val declinedUntilDay = NestedFlagsCodec.getQuestDeclinedUntilDay(flagsObj)
        val leadNpcIds = buildSet {
            allQuests.filter { q ->
                val coolUntil = declinedUntilDay[q.id] ?: 0
                val isLeadAvailable = q.status.equals("LEAD", ignoreCase = true) && state.day >= coolUntil
                val isOffered = q.status.equals("OFFERED", ignoreCase = true)
                (isLeadAvailable || isOffered) && q.giverNpcId.isNotBlank()
            }.forEach { add(it.giverNpcId) }
            seasons.filter { it.status == SeasonStatus.ACTIVE && it.activeEpisodeId.isBlank() && it.leadNpcId.isNotBlank() }
                .forEach { add(it.leadNpcId) }
        }

        val presentNpcEntities = if (curLocId.isNotBlank()) {
            npcs.filter { isVisiblyPresentAt(it, curLocId, flagsObj) }
        } else emptyList()
        val presentNpcIds = presentNpcEntities.map { it.id }.toSet()
        // Keep presentShops strictly aligned with keeper presence when a keeperNpcId is assigned
        val presentShopsAligned = presentShops.filter { s ->
            s.keeperNpcId.isBlank() || s.keeperNpcId in presentNpcIds
        }
        val shopByKeeperIdAligned = presentShopsAligned.filter { it.keeperNpcId.isNotBlank() }.associateBy { it.keeperNpcId }
        val foundClueTexts = storyDao.getClues(campaignId).filter { it.found }.map { "${it.title} ${it.text}" }

        val presentNpcs = presentNpcEntities.map { npc ->
            val profile = NestedFlagsCodec.getNpcProfile(flagsObj, npc.id)
            val shop = shopByKeeperIdAligned[npc.id]
            val safeRole = profile?.publicRole?.takeIf { it.isNotBlank() }
                ?: npc.role.takeIf { it.isNotBlank() && !isSecretRoleText(it) }
                ?: shop?.let { "${it.type} keeper" }
                ?: "local"
            val publicWant = profile?.publicWant?.takeIf { it.isNotBlank() }
                ?: profile?.wantsAndFears?.takeIf { it.isNotBlank() }
                ?: shop?.let { "Sell wares at ${it.displayName}" }
                ?: ""
            val (safePersonality, safeVoice) = resolveSafeNpcPersonalityAndVoice(npc, profile, foundClueTexts)
            val facStanding = factionsById[npc.factionId]?.standing ?: (localSettlement?.controllingFactionId?.let { factionsById[it]?.standing } ?: 0)
            val refusesService = (npc.id in serviceRefusals) ||
                (shop?.serviceRefused == true) ||
                com.dmgallery.campfire.dnd.FactionStandingPolicy.isServiceRefused(facStanding)
            DmStateNpc(
                id = npc.id,
                displayName = NpcConversationEngine.publicDisplayName(npc),
                role = safeRole,
                attitudeWord = NoteFormat.attitudeLabel(npc.attitude),
                attitudeScore = npc.attitude,
                publicWant = publicWant,
                shopName = shop?.displayName.orEmpty(),
                shopCatalog = shop?.catalog.orEmpty(),
                hasQuestLead = npc.id in leadNpcIds,
                personality = safePersonality,
                voice = safeVoice,
                isRival = npc.id in activeRivalIds,
                refusesService = refusesService,
                effectiveShopCatalog = shop?.effectiveCatalog.orEmpty()
            )
        }

        val pinnedId = NestedFlagsCodec.getPinnedQuestId(flagsObj)
        val activeQuest = allQuests.firstOrNull { it.id == pinnedId && it.status.equals("ACTIVE", ignoreCase = true) }
            ?: allQuests.firstOrNull { it.status.equals("ACTIVE", ignoreCase = true) }
        val activeStepText = activeQuest?.let { aq ->
            val qSteps = allSteps.filter { it.questId == aq.id && it.idx >= 0 }.sortedBy { it.idx }
            val step = qSteps.firstOrNull { it.status.equals("ACTIVE", ignoreCase = true) }
                ?: qSteps.firstOrNull { it.status.equals("PENDING", ignoreCase = true) }
            step?.playerText?.ifBlank { PlayerSafeView.sanitizeObjective(step.text, curLoc?.name.orEmpty()) }.orEmpty()
        }.orEmpty()

        val offeredQuests = allQuests.filter { it.status.equals("OFFERED", ignoreCase = true) }
        val offeredQuestTitles = offeredQuests
            .map { it.title.trim() }
            .filter { it.isNotBlank() }
        val offeredQuestsHere = offeredQuests
            .filter { it.giverNpcId in presentNpcIds || (curLocId.isNotBlank() && it.targetLocationId == curLocId) }
            .map { it.id to it.title.trim() }
            .filter { it.second.isNotBlank() }

        val sheet = sheetOverride ?: getCharacterSheet(campaignId)
        val skin = loadCampaignSkin(campaignId) ?: CampaignAliasResolver.getActiveSkin() ?: CampaignSkin.defaultFantasy()

        val factions = allFactions.take(5).map { f ->
            val matchedSeason = seasons.firstOrNull { it.factionId.equals(f.id, ignoreCase = true) }
            val goalSummary = listOfNotNull(
                f.goals.trim().takeIf { it.isNotBlank() },
                matchedSeason?.let { "Step ${it.currentStepIndex}/${it.targetEpisodes}" }
            ).joinToString(" | ")
            DmStateFaction(
                id = f.id,
                name = f.name,
                standing = f.standing,
                goalSummary = goalSummary
            )
        }

        val recentEvents = LinkedHashSet<String>()
        com.dmgallery.campfire.dnd.ConsequenceEngine
            .filterEventsForDmState(storyDao.getEvents(campaignId), limit = 5)
            .forEach { ev ->
                val clean = PlayerSafeView.stripInternalTokens(ev.payload)
                if (clean.isNotBlank()) recentEvents.add(clean)
            }
        if (curLocId.isNotBlank()) {
            storyDao.getLocationEvents(campaignId, curLocId)
                .takeLast(3)
                .forEach { ev -> if (ev.text.isNotBlank()) recentEvents.add(ev.text.trim()) }
        }

        val worldFacts = NestedFlagsCodec.getWorldFacts(flagsObj)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .takeLast(4)

        val curEpoch = NestedFlagsCodec.getSceneEpoch(flagsObj)
        val curEpochTurns = NestedFlagsCodec.getEpochTurnCount(flagsObj)
        val recentActions = NestedFlagsCodec.getRecentTakenActions(flagsObj, curEpoch)
        val controllingFacId = localSettlement?.controllingFactionId.orEmpty()
        val controllingFacStanding = factionsById[controllingFacId]?.standing ?: 0

        return DmStateSnapshot(
            campaignId = campaignId,
            day = state.day,
            minuteOfDay = state.minuteOfDay,
            locationId = curLocId,
            locationName = curLoc?.name ?: "Unknown",
            locationRegion = curLoc?.region.orEmpty(),
            locationDescription = curLoc?.baseDescription.orEmpty(),
            previousLocationId = prevLocId,
            exits = exits,
            pois = pois,
            presentNpcs = presentNpcs,
            presentShops = presentShopsAligned,
            activeQuestTitle = activeQuest?.title.orEmpty(),
            activeQuestStep = activeStepText,
            offeredQuestTitles = offeredQuestTitles,
            inventory = sheet?.inventory.orEmpty(),
            currencyAmount = sheet?.gold ?: 0,
            currencySingular = skin.currencySingular.ifBlank { "gold coin" },
            currencyPlural = skin.currencyPlural.ifBlank { "gold coins" },
            factions = factions,
            recentConsequenceEvents = recentEvents.toList().takeLast(5),
            relevantWorldFacts = worldFacts,
            settlementId = localSettlement?.id.orEmpty(),
            settlementName = localSettlement?.name.orEmpty(),
            settlementAttitude = localSettlement?.attitude ?: 0,
            settlementAttitudeWord = com.dmgallery.campfire.dnd.ConsequenceEngine.settlementAttitudeLabel(localSettlement?.attitude ?: 0),
            controllingFactionId = controllingFacId,
            controllingFactionStanding = controllingFacStanding,
            sceneEpoch = curEpoch,
            epochTurnCount = curEpochTurns,
            recentTakenActions = recentActions,
            questDeclinedUntilDay = declinedUntilDay,
            offeredQuestsHere = offeredQuestsHere,
            lastCommittedOutcome = NestedFlagsCodec.getLastCommittedOutcome(flagsObj)
        )
    }

    /**
     * Renders the structured, strictly Room-grounded `STATE:` block injected into every DM turn prompt.
     */
    fun formatDmStateBlock(
        snapshot: DmStateSnapshot,
        includeExitsAndPois: Boolean = false,
        includeMerchantCatalog: Boolean = true
    ): String = buildString {
        appendLine("STATE (authoritative — narrate ONLY from this):")
        val regionSuffix = if (snapshot.locationRegion.isNotBlank()) " (${snapshot.locationRegion})" else ""
        val settleSuffix = if (snapshot.settlementName.isNotBlank()) {
            " [settlement mood: ${snapshot.settlementAttitudeWord}]"
        } else ""
        appendLine("Location: ${snapshot.locationName}$regionSuffix$settleSuffix")
        val npcLine = if (snapshot.presentNpcs.isEmpty()) {
            "none"
        } else {
            snapshot.presentNpcs.joinToString("; ") { npc ->
                val parts = mutableListOf("${npc.role}, ${npc.attitudeWord}")
                if (npc.isRival) parts.add("RIVAL")
                if (npc.personality.isNotBlank()) parts.add("personality: ${npc.personality.take(65)}")
                if (npc.voice.isNotBlank() && !npc.voice.equals(npc.personality, ignoreCase = true)) {
                    parts.add("voice: ${npc.voice.take(55)}")
                }
                if (npc.publicWant.isNotBlank()) parts.add("wants: ${npc.publicWant}")
                if (includeMerchantCatalog && npc.effectiveShopCatalog.isNotEmpty()) {
                    if (npc.refusesService) {
                        parts.add("refuses service")
                    } else {
                        val wares = npc.effectiveShopCatalog.take(4).joinToString(", ") {
                            "${it.name} (${it.effectiveBuyPrice} ${snapshot.currencyPlural})"
                        }
                        parts.add("sells: $wares")
                    }
                }
                "${npc.displayName} (${parts.joinToString("; ")})"
            }
        }
        appendLine("Present NPCs: $npcLine")
        val activeQuestLine = if (snapshot.activeQuestTitle.isNotBlank()) {
            if (snapshot.activeQuestStep.isNotBlank()) "${snapshot.activeQuestTitle} — ${snapshot.activeQuestStep}"
            else snapshot.activeQuestTitle
        } else {
            "none"
        }
        appendLine("Active Quest: $activeQuestLine")
        if (snapshot.offeredQuestTitles.isNotEmpty()) {
            appendLine("Offered Quests: ${snapshot.offeredQuestTitles.joinToString("; ")}")
        }
        val invLine = if (snapshot.inventory.isEmpty()) {
            "empty"
        } else {
            snapshot.inventory.take(12).joinToString(", ") { item ->
                if (item.qty > 1) "${item.name} x${item.qty}" else item.name
            }
        }
        appendLine("Inventory: $invLine")
        val currLabel = if (snapshot.currencyAmount == 1) snapshot.currencySingular else snapshot.currencyPlural
        appendLine("Currency: ${snapshot.currencyAmount} $currLabel")
        if (snapshot.factions.isNotEmpty()) {
            val facLine = snapshot.factions.joinToString("; ") { f ->
                val tier = com.dmgallery.campfire.dnd.FactionStandingPolicy.tierFor(f.standing).label
                val goalBit = if (f.goalSummary.isNotBlank()) " — ${f.goalSummary.take(65)}" else ""
                "${f.name} (standing ${f.standing}) [$tier]$goalBit"
            }
            appendLine("Factions: $facLine")
        }
        if (snapshot.recentConsequenceEvents.isNotEmpty()) {
            appendLine("Recent Events: ${snapshot.recentConsequenceEvents.joinToString(" | ")}")
        }
        if (snapshot.relevantWorldFacts.isNotEmpty()) {
            appendLine("World Facts: ${snapshot.relevantWorldFacts.joinToString(" | ")}")
        }
        if (includeExitsAndPois) {
            if (snapshot.exits.isNotEmpty()) {
                val exitStr = snapshot.exits.joinToString(", ") { ex ->
                    val lockTag = if (ex.locked) " (locked)" else ""
                    val prevTag = if (ex.isPreviousLocation) " [came from here]" else ""
                    "${ex.name} (${ex.travelMinutes}m)$lockTag$prevTag"
                }
                appendLine("Exits: $exitStr")
            }
            if (snapshot.pois.isNotEmpty()) {
                appendLine("Points of interest: ${snapshot.pois.joinToString("; ")}")
            }
        }
    }.trimEnd()

    /**
     * Single entry point when opening a campaign.
     * - If `storyState != null && storyState.schemaVersion >= 3`: fast-path Room read (zero KB reads)
     *   plus idempotent one-time phantom-OFFERED cleanup.
     * - If `storyState != null && storyState.schemaVersion in 1..2`: upgrades to schemaVersion = 3,
     *   backfills `campaigns.canonJson`/`skinJson`, and runs one-time phantom-OFFERED cleanup.
     * - If `storyState == null`: runs one-time legacy KB import into Room atomically and stamps
     *   `schemaVersion = 3`. On any error, leaves original KB notes untouched and returns
     *   `CampaignOpenResult(ok = false, errorMessage = ...)` — never opens an empty campaign silently.
     */
    suspend fun openCampaign(
        campaignId: String,
        corruptInputHook: (() -> Unit)? = null
    ): CampaignOpenResult {
        val existing = storyDao.getState(campaignId)
        if (existing != null && existing.schemaVersion >= 3 && corruptInputHook == null) {
            val demoted = cleanupPhantomOfferedQuests(campaignId)
            repairLeadQuestRewardsIfNeeded(campaignId)
            if (existing.currentLocationId.isNotBlank()) {
                promoteVisiblyPresentNpcsAtLocation(campaignId, existing.currentLocationId, skipMaskedStrangerArchetypes = true)
            }
            return CampaignOpenResult(
                ok = true,
                migratedFromKb = false,
                schemaVersion = existing.schemaVersion,
                demotedPhantomOfferedCount = demoted
            )
        }
        if (existing != null && existing.schemaVersion in 1..2 && corruptInputHook == null) {
            return try {
                runAtomicTransaction(campaignId) {
                    if (existing.schemaVersion == 1 && !existing.legacyMode) {
                        upgradeSchemaV1ToV2(campaignId)
                    }
                    backfillCampaignCanonAndSkinFromLegacy(campaignId, kbEntries = null)
                    backfillSettlementAndShopLinks(campaignId)
                    val refreshed = storyDao.getState(campaignId) ?: existing
                    storyDao.saveState(refreshed.copy(schemaVersion = 3))
                }
                val demoted = cleanupPhantomOfferedQuests(campaignId)
                repairLeadQuestRewardsIfNeeded(campaignId)
                CampaignOpenResult(
                    ok = true,
                    migratedFromKb = false,
                    schemaVersion = 3,
                    demotedPhantomOfferedCount = demoted
                )
            } catch (t: Throwable) {
                CampaignOpenResult(
                    ok = false,
                    migratedFromKb = false,
                    schemaVersion = existing.schemaVersion,
                    errorMessage = "Could not upgrade campaign state: ${t.message ?: "unknown error"}. Original data was preserved."
                )
            }
        }

        val (_, allEntries) = resolveKbIdAndEntries(campaignId)
        return try {
            val summary = importNotesIntoRoom(
                campaignId = campaignId,
                allEntries = allEntries,
                corruptInputHook = corruptInputHook,
                backfillFromKb = true
            )
            if (summary.errorReason != null) {
                CampaignOpenResult(
                    ok = false,
                    migratedFromKb = false,
                    schemaVersion = existing?.schemaVersion ?: 0,
                    errorMessage = summary.errorReason
                )
            } else {
                backfillSettlementAndShopLinks(campaignId)
                val demoted = cleanupPhantomOfferedQuests(campaignId)
                repairLeadQuestRewardsIfNeeded(campaignId)
                CampaignOpenResult(
                    ok = true,
                    migratedFromKb = allEntries.isNotEmpty(),
                    schemaVersion = 3,
                    demotedPhantomOfferedCount = demoted
                )
            }
        } catch (t: Throwable) {
            CampaignOpenResult(
                ok = false,
                migratedFromKb = false,
                schemaVersion = existing?.schemaVersion ?: 0,
                errorMessage = "Could not import legacy campaign: ${t.message ?: "unknown error"}. Original KB notes were preserved untouched."
            )
        }
    }

    /**
     * Direct Room materializer called by [CampaignBuilder] at the end of campaign generation.
     * Writes zero rows to `kb_entries` and stamps `schemaVersion = 3`.
     */
    suspend fun materializeCampaignFromNotes(
        campaignId: String,
        stagedNotes: List<KbEntryEntity>
    ): StoryImportSummary = importNotesIntoRoom(
        campaignId = campaignId,
        allEntries = stagedNotes,
        corruptInputHook = null,
        backfillFromKb = false
    )

    private suspend fun backfillCampaignCanonAndSkinFromLegacy(
        campaignId: String,
        kbEntries: List<KbEntryEntity>?
    ) {
        val camp = campaignDao?.getById(campaignId) ?: return
        var newCanonJson = camp.canonJson
        var newSkinJson = camp.skinJson
        if (newCanonJson.isBlank()) {
            val fromBuild = camp.buildState.takeIf { it.isNotBlank() }?.let {
                runCatching { CampaignCanon.fromJson(JSONObject(it).optJSONObject("canon")) }.getOrNull()
            }
            val fromKb = if (fromBuild == null || !fromBuild.hasContent()) {
                val entries = kbEntries ?: resolveKbIdAndEntries(campaignId).second
                val canonNote = entries.firstOrNull {
                    it.title.equals("World Canon", ignoreCase = true) ||
                        it.topic.equals("Canon", ignoreCase = true)
                }
                canonNote?.let { CampaignCanon.fromKbNoteFields(CampaignCanon.parseLabeledLines(it.content)) }
            } else null
            val resolved = fromBuild?.takeIf { it.hasContent() } ?: fromKb?.takeIf { it.hasContent() }
            if (resolved != null) {
                newCanonJson = resolved.toJson().toString()
            }
        }
        if (newSkinJson.isBlank() && camp.buildState.isNotBlank()) {
            val skinObj = runCatching {
                val root = JSONObject(camp.buildState)
                root.optJSONObject("skin") ?: root.optJSONObject("plan")?.optJSONObject("skin")
            }.getOrNull()
            if (skinObj != null) {
                newSkinJson = skinObj.toString()
            }
        }
        if (newCanonJson != camp.canonJson || newSkinJson != camp.skinJson) {
            campaignDao.save(camp.copy(canonJson = newCanonJson, skinJson = newSkinJson, updatedAt = System.currentTimeMillis()))
        }
    }

    private suspend fun importNotesIntoRoom(
        campaignId: String,
        allEntries: List<KbEntryEntity>,
        corruptInputHook: (() -> Unit)? = null,
        backfillFromKb: Boolean = true
    ): StoryImportSummary {
        return try {
            corruptInputHook?.invoke()

            val camp = campaignDao?.getById(campaignId)
            if (camp != null && camp.buildState.isNotBlank()) {
                val root = JSONObject(camp.buildState)
                if (root.optBoolean("corrupt_story_import", false)) {
                    throw IllegalStateException("Simulated corrupt story import flag in buildState")
                }
            }
            // Check if any note contains an explicit corruption marker for testing
            if (allEntries.any { it.title == "__CORRUPT_IMPORT__" || it.content.contains("__CORRUPT_IMPORT__") }) {
                throw IllegalArgumentException("Corrupt note encountered during story import")
            }

            // 1. Parse Locations (L1, L2, ...)
            val locEntries = allEntries.filter { e ->
                !e.topic.startsWith("DM Only", ignoreCase = true) && (
                    e.topic.equals("Locations", ignoreCase = true) ||
                        e.topic.equals("LOCATION", ignoreCase = true) ||
                        (e.data.isNotBlank() && KbNotes.getOrUpgradeData(e).kind == "LOCATION")
                    ) && e.title.isNotBlank()
            }.sortedWith(compareBy<KbEntryEntity> { it.createdAt }.thenBy { it.title.lowercase() })
                .distinctBy { WorldMap.normalize(it.title) }

            val locations = ArrayList<LocationEntity>()
            val connectedTextsByLocId = LinkedHashMap<String, String>()

            locEntries.forEachIndexed { idx, entry ->
                val data = KbNotes.getOrUpgradeData(entry)
                val rosterId = "L${idx + 1}"
                val locId = "${campaignId}_$rosterId"
                val desc = (data.fields["Description"]?.toString() ?: data.fields["Notes"]?.toString()).orEmpty().trim()
                val visitedRaw = data.fields[WorldMap.VISITED]?.toString()?.trim()?.lowercase().orEmpty()
                val visited = visitedRaw.startsWith("yes") || visitedRaw == "true"
                val poiRaw = (data.fields["Points of interest"] ?: data.fields["Points Of Interest"])?.toString().orEmpty()
                val poiArr = JSONArray()
                poiRaw.split(";").map { it.trim() }.filter { it.isNotBlank() }.forEach { poiArr.put(it) }
                val aliasesArr = JSONArray().apply {
                    val norm = WorldMap.normalize(entry.title)
                    if (norm.isNotBlank() && !norm.equals(entry.title.trim(), ignoreCase = true)) {
                        put(norm)
                    }
                    val head = WorldMap.headOf(entry.title)
                    if (head.isNotBlank() && !head.equals(entry.title.trim(), ignoreCase = true)) {
                        put(head)
                    }
                }
                val parentRaw = data.fields["Parent"]?.toString()?.trim().orEmpty()
                val probeLoc = LocationEntity(
                    id = locId,
                    campaignId = campaignId,
                    rosterId = rosterId,
                    name = entry.title.trim(),
                    parentId = parentRaw,
                    region = desc,
                    baseDescription = desc
                )
                val layoutType = if (parentRaw.isBlank() &&
                    com.dmgallery.campfire.dnd.DndTownMapGenerator.isSettlementOrTownLocation(probeLoc)
                ) {
                    com.dmgallery.campfire.dnd.TownLayoutType.infer(entry.title.trim(), desc).roomTypeTag
                } else {
                    BattleMap.inferLayoutType(entry.title, desc)
                }
                val locEntity = LocationEntity(
                    id = locId,
                    campaignId = campaignId,
                    rosterId = rosterId,
                    name = entry.title.trim(),
                    aliases = aliasesArr.toString(),
                    parentId = parentRaw,
                    region = desc,
                    visited = visited,
                    firstVisitedDay = if (visited) 1 else 0,
                    layoutType = layoutType,
                    pointsOfInterest = poiArr.toString(),
                    kbEntryId = entry.id,
                    autoCreated = false
                )
                locations.add(locEntity)
                connectedTextsByLocId[locId] = data.fields[WorldMap.CONNECTED]?.toString()?.trim().orEmpty()
            }

            // Check Opening Scene & Scene notes for current location & present NPCs
            val sceneEntries = allEntries.filter { e ->
                val d = KbNotes.getOrUpgradeData(e)
                d.kind == "SCENE" || e.topic.equals("Scene", ignoreCase = true) || e.title.equals("Current Scene", ignoreCase = true)
            }.sortedByDescending { it.updatedAt }.map { KbNotes.getOrUpgradeData(it) }.toMutableList()

            val openingNote = allEntries.firstOrNull {
                it.topic.equals("DM Only: Story", ignoreCase = true) && it.title.equals("Opening Scene", ignoreCase = true)
            }
            if (openingNote != null) {
                val parsedOpening = NoteFormat.parseContent(openingNote.content)
                val sceneContent = parsedOpening["Notes"] ?: openingNote.content
                if (sceneContent.contains("SCENE:", ignoreCase = true)) {
                    val sceneBlock = sceneContent.substringAfter("SCENE:").substringBefore("NARRATION:").trim()
                    val parsedScene = NoteFormat.parseContent(sceneBlock)
                    if (parsedScene.isNotEmpty()) {
                        val opData = NoteData("SCENE", "Opening Scene")
                        opData.fields.putAll(parsedScene)
                        sceneEntries.add(opData)
                    }
                }
            }

            val latestScene = sceneEntries.firstOrNull()
            val sceneLocRaw = latestScene?.fields?.get("Location")?.toString()?.trim().orEmpty()
            var currentLocationId = ""
            if (sceneLocRaw.isNotBlank()) {
                val matchIdx = WorldMap.matchPlace(sceneLocRaw, locations.map { it.name })
                if (matchIdx != null) {
                    val matched = locations[matchIdx]
                    currentLocationId = matched.id
                    locations[matchIdx] = matched.copy(visited = true, firstVisitedDay = 1)
                } else {
                    val rosterId = nextRosterId("L", locations.map { it.rosterId })
                    val locId = "${campaignId}_$rosterId"
                    val situation = latestScene?.fields?.get("Situation")?.toString()?.trim().orEmpty()
                    val cleanName = WorldMap.headOf(sceneLocRaw).ifBlank { sceneLocRaw }
                    val newLoc = LocationEntity(
                        id = locId,
                        campaignId = campaignId,
                        rosterId = rosterId,
                        name = cleanName,
                        aliases = JSONArray().put(WorldMap.normalize(cleanName)).toString(),
                        parentId = "",
                        region = situation,
                        visited = true,
                        firstVisitedDay = 1,
                        layoutType = BattleMap.inferLayoutType(cleanName, situation),
                        pointsOfInterest = "[]",
                        kbEntryId = "",
                        autoCreated = true
                    )
                    locations.add(newLoc)
                    currentLocationId = locId
                }
            } else if (locations.isNotEmpty()) {
                currentLocationId = locations.first().id
                locations[0] = locations[0].copy(visited = true, firstVisitedDay = 1)
            }

            // 2. Parse Location Edges (from "Connected to" + Escape State "Location chain")
            val edgePairs = LinkedHashSet<Pair<String, String>>()
            val normLocNames = locations.map { WorldMap.normalize(it.name) }
            for (i in locations.indices) {
                val fromLoc = locations[i]
                val connText = WorldMap.normalize(connectedTextsByLocId[fromLoc.id].orEmpty())
                if (connText.isBlank()) continue
                for (j in locations.indices) {
                    if (i == j) continue
                    val targetNorm = normLocNames[j]
                    if (targetNorm.length >= 3 && " $connText ".contains(" $targetNorm ")) {
                        val a = minOf(fromLoc.id, locations[j].id)
                        val b = maxOf(fromLoc.id, locations[j].id)
                        edgePairs.add(a to b)
                    }
                }
            }

            val escapeNote = allEntries.firstOrNull { it.title.equals("Escape State", ignoreCase = true) }
            val escapeFields = escapeNote?.let { NoteFormat.parseContent(it.content) }.orEmpty()
            val chainRaw = escapeFields["Location chain"].orEmpty()
            if (chainRaw.isNotBlank()) {
                val chainParts = chainRaw.split("->", ";", ",").map { it.trim() }.filter { it.isNotBlank() }
                val chainLocIds = chainParts.mapNotNull { part ->
                    WorldMap.matchPlace(part, locations.map { it.name })?.let { locations[it].id }
                }
                for (k in 0 until chainLocIds.size - 1) {
                    val a = minOf(chainLocIds[k], chainLocIds[k + 1])
                    val b = maxOf(chainLocIds[k], chainLocIds[k + 1])
                    if (a != b) edgePairs.add(a to b)
                }
            }

            val locByIdForEdges = locations.associateBy { it.id }
            val edges = edgePairs.mapIndexed { idx, (fromId, toId) ->
                val fromLoc = locByIdForEdges[fromId]
                val toLoc = locByIdForEdges[toId]
                val isIntraTown = fromLoc != null && toLoc != null && (
                    fromLoc.parentId == toLoc.id ||
                        toLoc.parentId == fromLoc.id ||
                        (fromLoc.parentId.isNotBlank() && fromLoc.parentId == toLoc.parentId)
                    )
                LocationEdgeEntity(
                    id = "${campaignId}_E${idx + 1}",
                    campaignId = campaignId,
                    fromId = fromId,
                    toId = toId,
                    travelMinutes = if (isIntraTown) 10 else 60,
                    locked = false,
                    hidden = false
                )
            }

            // 3. Parse Factions (F1, F2, ...)
            val factionEntries = allEntries.filter { e ->
                val d = KbNotes.getOrUpgradeData(e)
                d.kind == "FACTION" || (e.topic.equals("Factions", ignoreCase = true) && d.kind != "LINK")
            }.sortedBy { it.createdAt }

            val factions = factionEntries.mapIndexed { idx, entry ->
                val rosterId = "F${idx + 1}"
                val fields = KbNotes.getOrUpgradeData(entry).fields
                val ideology = (fields["Ideology"] ?: fields["Role"] ?: fields["Methods"] ?: "").toString().trim()
                val influence = (fields["Influence"] ?: "Moderate").toString().trim().ifBlank { "Moderate" }
                val wants = (fields["Goals"] ?: fields["Goal"] ?: fields["Wants"] ?: "").toString().trim()
                val progress = (fields["Progress"] ?: "").toString().trim()
                val threshold = (fields["Threshold event"] ?: fields["Threshold"] ?: "").toString().trim()
                val combinedGoals = listOfNotNull(
                    wants.takeIf { it.isNotBlank() },
                    progress.takeIf { it.isNotBlank() }?.let { "Progress: $it" },
                    threshold.takeIf { it.isNotBlank() }?.let { "Threshold: $it" }
                ).joinToString(" | ")
                val rivals = (fields["Rivals"] ?: fields["Rival"] ?: "").toString().trim()
                FactionEntity(
                    id = "${campaignId}_$rosterId",
                    campaignId = campaignId,
                    rosterId = rosterId,
                    name = entry.title.trim(),
                    kbEntryId = entry.id,
                    standing = 0,
                    ideology = ideology,
                    influence = influence,
                    goals = combinedGoals,
                    rivals = rivals
                )
            }

            // 4. Parse NPCs (N1, N2, ...)
            val metNamesLower = HashSet<String>().apply {
                allEntries.filter {
                    it.topic.equals("NPCs", ignoreCase = true) || it.topic.equals("NPC", ignoreCase = true)
                }.forEach { e ->
                    val metVal = KbNotes.getOrUpgradeData(e).fields["Met"]?.toString()?.trim()?.lowercase()
                    if (metVal == "yes" || metVal == "true") add(e.title.trim().lowercase())
                }
                for (sc in sceneEntries) {
                    val presStr = sc.fields["Present"]?.toString()?.trim().orEmpty()
                    if (presStr.isNotBlank()) {
                        for (rawName in DndJournal.splitPresentNpcs(presStr)) {
                            val clean = rawName.split("(", " - ", " – ", ":").first().trim().lowercase()
                            if (clean.isNotBlank()) add(clean)
                        }
                    }
                }
            }
            val lastSeenByNpcLower = LinkedHashMap<String, String>()
            for (sc in sceneEntries) {
                val locStr = sc.fields["Location"]?.toString()?.trim().orEmpty()
                val presStr = sc.fields["Present"]?.toString()?.trim().orEmpty()
                if (locStr.isNotBlank() && presStr.isNotBlank()) {
                    for (rawName in DndJournal.splitPresentNpcs(presStr)) {
                        val clean = rawName.split("(", " - ", " – ", ":").first().trim().lowercase()
                        if (clean.isNotBlank() && !lastSeenByNpcLower.containsKey(clean)) {
                            lastSeenByNpcLower[clean] = locStr
                        }
                        val first = clean.split(" ").firstOrNull()?.trim().orEmpty()
                        if (first.length >= 3 && !lastSeenByNpcLower.containsKey(first)) {
                            lastSeenByNpcLower[first] = locStr
                        }
                    }
                }
            }

            val npcEntries = allEntries.filter { e ->
                val d = KbNotes.getOrUpgradeData(e)
                d.kind == "NPC" || e.topic.equals("NPCs", ignoreCase = true) || e.topic.equals("NPC", ignoreCase = true)
            }.sortedWith(compareBy<KbEntryEntity> { it.createdAt }.thenBy { it.title.lowercase() })

            val importedNpcProfiles = LinkedHashMap<String, NpcCharacterProfile>()
            val importedNpcSecrets = LinkedHashMap<String, String>()
            val npcs = npcEntries.mapIndexed { idx, entry ->
                val d = KbNotes.getOrUpgradeData(entry)
                val rosterId = "N${idx + 1}"
                val npcId = "${campaignId}_$rosterId"
                val name = entry.title.trim()
                val nameLower = name.lowercase()
                val firstName = name.split(" ").firstOrNull()?.trim().orEmpty()

                val foundAtRaw = d.fields["Found at"]?.toString()?.trim().orEmpty()
                val homeLocId = if (foundAtRaw.isNotBlank()) {
                    WorldMap.matchPlace(foundAtRaw, locations.map { it.name })?.let { locations[it].id }.orEmpty()
                } else ""

                val lastSeenPlaceStr = lastSeenByNpcLower[nameLower]
                    ?: (if (firstName.length >= 3) lastSeenByNpcLower[firstName.lowercase()] else null)
                    ?: foundAtRaw
                val lastSeenLocId = if (lastSeenPlaceStr.isNotBlank()) {
                    WorldMap.matchPlace(lastSeenPlaceStr, locations.map { it.name })?.let { locations[it].id } ?: homeLocId
                } else homeLocId

                val isMet = nameLower in metNamesLower
                val metState = if (isMet) "MET" else "UNKNOWN"

                val attVal = d.fields["Attitude"]
                val attScore = when (attVal) {
                    is Int -> attVal
                    is String -> NoteFormat.attitudeScore(attVal)
                    else -> 0
                }.coerceIn(-10, 10)

                val statusRaw = d.fields["Status"]?.toString()?.trim()?.lowercase().orEmpty()
                val status = when {
                    statusRaw.contains("dead") || statusRaw.contains("killed") || statusRaw.contains("deceased") -> "DEAD"
                    statusRaw.contains("missing") || statusRaw.contains("gone") -> "MISSING"
                    statusRaw.contains("detained") || statusRaw.contains("arrested") || statusRaw.contains("captured") -> "DETAINED"
                    else -> "ALIVE"
                }

                val factionRaw = d.fields["Faction"]?.toString()?.trim().orEmpty()
                val factionId = factions.firstOrNull {
                    factionRaw.isNotBlank() && (it.name.equals(factionRaw, ignoreCase = true) || factionRaw.contains(it.name, ignoreCase = true))
                }?.id.orEmpty()

                val aliasesArr = JSONArray().apply {
                    if (firstName.length >= 3 && !firstName.equals(name, ignoreCase = true)) {
                        put(firstName)
                    }
                }

                val safeFields = PlayerSafeView.fields(entry)
                val pubRole = safeFields["Role"].orEmpty().ifBlank { "local resident" }
                val pubPersonality = safeFields["Personality"].orEmpty().ifBlank { "Grounded and direct." }
                val pubWant = safeFields["Public want"].orEmpty()
                    .ifBlank { "Go about their business safely." }
                val voiceStr = safeFields["Voice"].orEmpty()
                importedNpcProfiles[npcId] = NpcCharacterProfile(
                    publicRole = pubRole,
                    publicWant = pubWant,
                    publicPersonality = pubPersonality,
                    voice = voiceStr
                )
                val dmOnlySecret = d.fields["DM only"]?.toString()?.trim().orEmpty()
                if (dmOnlySecret.isNotBlank()) {
                    importedNpcSecrets[npcId] = dmOnlySecret
                }

                NpcEntity(
                    id = npcId,
                    campaignId = campaignId,
                    rosterId = rosterId,
                    name = name,
                    aliases = aliasesArr.toString(),
                    kbEntryId = entry.id,
                    factionId = factionId,
                    homeLocationId = homeLocId,
                    lastSeenLocationId = if (isMet && lastSeenLocId.isBlank()) currentLocationId else lastSeenLocId,
                    lastSeenDay = if (isMet) 1 else 0,
                    metState = metState,
                    attitude = attScore,
                    status = status,
                    role = d.fields["Role"]?.toString()?.trim().orEmpty(),
                    personality = d.fields["Personality"]?.toString()?.trim().orEmpty(),
                    motivation = d.fields["Motivation"]?.toString()?.trim().orEmpty()
                )
            }.toMutableList()

            // 5. Parse Clues (C1, C2, ...)
            val clueTrailNote = allEntries.firstOrNull { it.title.equals("Clue Trail", ignoreCase = true) }
            val clueProgressNote = allEntries.firstOrNull { it.title.equals("Clue Progress", ignoreCase = true) }
            val trackedClues = ClueTracker.parseClues(clueTrailNote?.content.orEmpty(), clueProgressNote?.content)
            val clues = trackedClues.mapIndexed { idx, tc ->
                val rosterId = "C${idx + 1}"
                val foundAt = tc.foundAt.trim()
                val locMatchId = if (foundAt.isNotBlank()) {
                    WorldMap.matchPlace(foundAt, locations.map { it.name })?.let { locations[it].id }.orEmpty()
                } else ""
                val npcMatchId = if (foundAt.isNotBlank()) {
                    matchNpcByName(foundAt, npcs)?.id.orEmpty()
                } else ""

                // If a clue mentions an UNKNOWN NPC, mark that NPC as HEARD_OF when found
                if (tc.found) {
                    for (nIdx in npcs.indices) {
                        val npc = npcs[nIdx]
                        if (npc.metState == "UNKNOWN" && (tc.clueText.contains(npc.name, ignoreCase = true) || tc.pointsTo.contains(npc.name, ignoreCase = true))) {
                            npcs[nIdx] = npc.copy(metState = "HEARD_OF")
                        }
                    }
                }

                ClueEntity(
                    id = "${campaignId}_$rosterId",
                    campaignId = campaignId,
                    rosterId = rosterId,
                    questId = null,
                    title = tc.title,
                    text = tc.clueText,
                    locationId = locMatchId,
                    npcId = npcMatchId,
                    route = tc.route,
                    pointsTo = tc.pointsTo,
                    foundDay = if (tc.found) 1 else 0,
                    status = if (tc.found) "FOUND" else "HIDDEN"
                )
            }

            // 6. Parse Quests & Quest Steps (Q1, Q1.1, Q1.2, ...)
            val questEntries = allEntries.filter { e ->
                val d = KbNotes.getOrUpgradeData(e)
                d.kind == "QUEST" || e.topic.equals("Quests", ignoreCase = true) || e.topic.equals("QUEST", ignoreCase = true)
            }.sortedBy { it.createdAt }

            val quests = ArrayList<QuestEntity>()
            val questSteps = ArrayList<QuestStepEntity>()

            questEntries.forEachIndexed { qIdx, entry ->
                val d = KbNotes.getOrUpgradeData(entry)
                val qRosterId = "Q${qIdx + 1}"
                val questId = "${campaignId}_$qRosterId"
                val statusRaw = d.fields["Status"]?.toString()?.trim()?.lowercase().orEmpty()
                val qStatus = when {
                    statusRaw.contains("done") || statusRaw.contains("complete") -> "DONE"
                    statusRaw.contains("fail") || statusRaw.contains("expired") || statusRaw.contains("lost") -> "FAILED"
                    statusRaw.contains("offer") || statusRaw.contains("available") || statusRaw.contains("lead") -> "LEAD"
                    statusRaw.contains("hidden") || statusRaw.contains("secret") -> "HIDDEN"
                    else -> "ACTIVE"
                }

                val giverRaw = d.fields["Giver"]?.toString()?.trim().orEmpty()
                val giverId = if (giverRaw.isNotBlank()) matchNpcByName(giverRaw, npcs)?.id.orEmpty() else ""

                val goalRaw = d.fields["Goal"]?.toString()?.trim().orEmpty()
                val playerObjRaw = d.fields["Player objective"]?.toString()?.trim().orEmpty()
                val nextRaw = d.fields["Next"]?.toString()?.trim().orEmpty()
                val stepsRaw = d.fields["Steps"]?.toString()?.trim().orEmpty()
                val routesRaw = d.fields["Routes"]?.toString()?.trim().orEmpty()
                val rewardRaw = d.fields["Reward"]?.toString()?.trim().orEmpty()
                val deadlineRaw = d.fields["Deadline"]?.toString()?.trim().orEmpty()

                val importSkin = loadCampaignSkin(campaignId) ?: CampaignAliasResolver.getActiveSkin()
                val importHeroLevel = currentHeroLevelUnlocked(campaignId)
                val parsedReward = parseRewardText(rewardRaw, importSkin)
                val normalizedReward = normalizeLeadReward(
                    xp = parsedReward.first,
                    gold = parsedReward.second,
                    itemsJson = parsedReward.third.toString(),
                    heroLevel = importHeroLevel,
                    skin = importSkin
                )
                val parsedDeadline = parseDeadlineText(deadlineRaw)

                val stepTexts = if (stepsRaw.isNotBlank()) {
                    stepsRaw.split(";").map { it.trim() }.filter { it.isNotBlank() }
                } else {
                    listOfNotNull(
                        nextRaw.takeIf { it.isNotBlank() },
                        goalRaw.takeIf { it.isNotBlank() && !it.equals(nextRaw, ignoreCase = true) }
                    ).ifEmpty { listOf("Complete ${entry.title}") }
                }

                val firstStepRoutesArr = JSONArray()
                routesRaw.split(";").map { it.trim() }.filter { it.isNotBlank() }.forEach { firstStepRoutesArr.put(it) }

                var targetLocId = ""
                val isPickupDeliver = goalRaw.contains("deliver", ignoreCase = true) ||
                    goalRaw.contains("courier", ignoreCase = true) ||
                    entry.title.contains("deliver", ignoreCase = true) ||
                    stepTexts.any { it.contains("pick up", ignoreCase = true) || it.contains("deliver", ignoreCase = true) }
                val inferredCarryItem = if (isPickupDeliver) inferCarryItemName(entry.title, goalRaw, stepTexts) else null

                stepTexts.forEachIndexed { sIdx, stepText ->
                    val stepRosterId = "$qRosterId.${sIdx + 1}"
                    val (trigType, trigRef) = inferStepTrigger(stepText, locations, npcs, clues)
                    if (trigType == "VISIT_LOCATION" && trigRef.isNotBlank()) {
                        targetLocId = trigRef
                    }
                    val stepStatus = when {
                        qStatus == "DONE" -> "DONE"
                        sIdx == 0 && qStatus == "ACTIVE" -> "ACTIVE"
                        else -> "PENDING"
                    }
                    val carryForThisStep = if (inferredCarryItem != null && sIdx >= 0) inferredCarryItem else null
                    val safePlayerText = if (sIdx == 0 && playerObjRaw.isNotBlank()) {
                        PlayerSafeView.sanitizeObjective(playerObjRaw, "")
                    } else {
                        PlayerSafeView.sanitizeObjective(stepText, "")
                    }
                    questSteps.add(
                        QuestStepEntity(
                            id = "${campaignId}_$stepRosterId",
                            campaignId = campaignId,
                            questId = questId,
                            rosterId = stepRosterId,
                            idx = sIdx + 1,
                            text = stepText,
                            status = stepStatus,
                            triggerType = trigType,
                            triggerRef = trigRef,
                            routes = if (sIdx == 0) firstStepRoutesArr.toString() else "[]",
                            carryItem = carryForThisStep,
                            playerText = safePlayerText
                        )
                    )
                }

                quests.add(
                    QuestEntity(
                        id = questId,
                        campaignId = campaignId,
                        rosterId = qRosterId,
                        title = entry.title.trim(),
                        status = qStatus,
                        giverNpcId = giverId,
                        targetLocationId = targetLocId,
                        rewardXp = normalizedReward.first,
                        rewardGold = normalizedReward.second,
                        rewardItems = normalizedReward.third,
                        rewardGranted = qStatus == "DONE",
                        deadlineDay = parsedDeadline.first,
                        deadlineMinute = parsedDeadline.second,
                        sortIndex = qIdx,
                        kbEntryId = entry.id
                    )
                )
            }

            // 7. Parse World Clock / Escape State / Story State
            val worldNote = allEntries.firstOrNull { it.title.equals("World State", ignoreCase = true) }
            val worldFields = worldNote?.let { NoteFormat.parseContent(it.content) }.orEmpty()

            val knobs = CampaignAliasResolver.getActiveKnobs()
            val flagsJson = JSONObject()
            var clockUnit = knobs.clockUnit
            var clockValue = 0
            var clockMax = 0
            var worldStage = ""

            if (escapeFields.isNotEmpty()) {
                val stages = EscapeClockManager.parseStages(escapeFields["Clock"].orEmpty())
                val turnsPerStage = (escapeFields["Turns per stage"]?.trim()?.toIntOrNull() ?: 3).coerceAtLeast(1)
                val turnCounter = escapeFields["Turn counter"]?.trim()?.toIntOrNull() ?: 0
                clockUnit = "turns"
                clockValue = turnCounter
                clockMax = (stages.size * turnsPerStage).coerceAtLeast(turnsPerStage)
                val rawCur = escapeFields["Current stage"].orEmpty().ifBlank { stages.firstOrNull().orEmpty() }
                worldStage = sanitizePlayerSafeStageLabel(rawCur)
                flagsJson.put("stages", JSONArray(stages))
                flagsJson.put("turnsPerStage", turnsPerStage)
                flagsJson.put("waveEnemy", escapeFields["Wave enemy"].orEmpty())
                flagsJson.put("scarcity", escapeFields["Scarcity"].orEmpty())
                flagsJson.put("saboteur", escapeFields["Saboteur"].orEmpty())
                flagsJson.put("objective", escapeFields["Objective"].orEmpty())
            } else if (worldFields.isNotEmpty()) {
                val stages = EscapeClockManager.parseStages(worldFields["Clock"].orEmpty())
                if (clockUnit == "none" && stages.isNotEmpty()) clockUnit = "days"
                clockValue = 0
                clockMax = stages.size.coerceAtLeast(1)
                val rawCur = worldFields["Current stage"].orEmpty().ifBlank { stages.firstOrNull().orEmpty() }
                worldStage = sanitizePlayerSafeStageLabel(rawCur)
                flagsJson.put("stages", JSONArray(stages))
                flagsJson.put("threat", worldFields["Threat"].orEmpty())
            }

            val storyArcNote = allEntries.firstOrNull { it.title.equals("Story Arc", ignoreCase = true) || it.topic.equals("DM Only: Story", ignoreCase = true) }
            val arcFields = storyArcNote?.let { NoteFormat.parseContent(it.content) }.orEmpty()
            if (arcFields.isNotEmpty()) {
                val currentBeat = arcFields["Current beat"] ?: arcFields["Current Beat"] ?: arcFields["Beat"]
                if (!currentBeat.isNullOrBlank() && worldStage.isBlank()) {
                    worldStage = sanitizePlayerSafeStageLabel(currentBeat.trim())
                }
                flagsJson.put("hook", arcFields["Hook"].orEmpty())
                flagsJson.put("currentBeat", currentBeat.orEmpty())
                flagsJson.put("acts", arcFields["Acts"] ?: arcFields["Act"].orEmpty())
                flagsJson.put("threat", arcFields["Threat"].orEmpty())
                flagsJson.put("secrets", arcFields["Secrets"] ?: arcFields["Secrets / Clues"].orEmpty())
            }

            val timeStr = latestScene?.fields?.get("Time")?.toString()?.trim().orEmpty()
            val initialMinute = parseTimeOfDayToMinutes(timeStr)

            importedNpcProfiles.forEach { (npcId, prof) ->
                if (NestedFlagsCodec.getNpcProfile(flagsJson, npcId) == null) {
                    NestedFlagsCodec.setNpcProfile(flagsJson, npcId, prof)
                }
            }
            NpcTier2Promoter.promoteGeneratedNpcSecrets(
                npcs = npcs,
                npcSecretsById = importedNpcSecrets,
                edges = edges,
                clues = clues,
                flagsObj = flagsJson
            )

            val stateEntity = StoryStateEntity(
                campaignId = campaignId,
                schemaVersion = 3,
                day = 1,
                minuteOfDay = initialMinute,
                currentLocationId = currentLocationId,
                worldStage = worldStage,
                clockUnit = clockUnit,
                clockValue = clockValue,
                clockMax = clockMax,
                flags = flagsJson.toString(),
                legacyMode = false
            )

            runAtomicTransaction(campaignId) {
                storyDao.saveLocations(locations)
                storyDao.saveEdges(edges)
                storyDao.saveFactions(factions)
                storyDao.saveNpcs(npcs)
                storyDao.saveClues(clues)
                storyDao.saveQuests(quests)
                storyDao.saveQuestSteps(questSteps)
                storyDao.saveState(stateEntity)
                if (backfillFromKb) {
                    backfillCampaignCanonAndSkinFromLegacy(campaignId, kbEntries = allEntries)
                }
            }
            com.dmgallery.campfire.dnd.NpcRoutineEngine.ensureAllOpenWorldNpcRoutines(this, campaignId)

            val summary = StoryImportSummary(
                campaignId = campaignId,
                legacyMode = false,
                locations = locations.size,
                edges = edges.size,
                npcs = npcs.size,
                factions = factions.size,
                quests = quests.size,
                questSteps = questSteps.size,
                clues = clues.size
            )
            DndLogger.logTag(
                "STORY_IMPORT",
                "campaign='$campaignId' locations=${summary.locations} edges=${summary.edges} npcs=${summary.npcs} " +
                    "factions=${summary.factions} quests=${summary.quests} steps=${summary.questSteps} clues=${summary.clues} " +
                    "clockUnit=$clockUnit currentLoc=$currentLocationId"
            )
            summary
        } catch (t: Throwable) {
            importFailureCooldowns[campaignId] = System.currentTimeMillis()
            DndLogger.logTag(
                "STORY_IMPORT",
                "ERROR: campaign='$campaignId' import failed (${t.message}); cooldown cached"
            )
            StoryImportSummary(
                campaignId = campaignId,
                legacyMode = false,
                errorReason = t.message ?: "Import failed"
            )
        }
    }

    // =========================================================================
    // PART 2: TWO-WAY MIRROR (Tables <-> Notes, with Tables winning on conflict)
    // =========================================================================
    // PART 3: ROOM-ONLY READERS (KB mirror deleted in Phase 2)
    // =========================================================================

    suspend fun buildWorldMapLayout(campaignId: String): WorldMapLayout {
        val state = storyDao.getState(campaignId) ?: return WorldMapLayout(emptyList(), emptyList(), 0, 0f)
        val locations = storyDao.getLocations(campaignId)
        val edges = storyDao.getEdges(campaignId)
        return WorldMap.buildLayoutFromTables(
            locations = locations,
            edges = edges,
            currentLocationId = state.currentLocationId,
            entries = emptyList(),
            legacyMode = false
        )
    }

    suspend fun getJournalQuests(campaignId: String): List<QuestJournalItem> {
        val state = storyDao.getState(campaignId) ?: return emptyList()
        val quests = storyDao.getQuests(campaignId).filter { it.status != "HIDDEN" && !it.status.equals("WITHDRAWN", ignoreCase = true) }
        if (quests.isEmpty()) return emptyList()

        val stepsByQuest = storyDao.getQuestSteps(campaignId).groupBy { it.questId }
        val npcsById = storyDao.getNpcs(campaignId).associateBy { it.id }
        val locsById = storyDao.getLocations(campaignId).associateBy { it.id }
        val foundClues = storyDao.getClues(campaignId).filter { it.found }
        val entriesById = emptyMap<String, KbEntryEntity>()
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val pinnedQuestId = NestedFlagsCodec.getPinnedQuestId(flagsObj)
        val activeCrawl = NestedFlagsCodec.getActiveCrawl(flagsObj)

        val journalSkin = loadCampaignSkin(campaignId) ?: CampaignAliasResolver.getActiveSkin()
        val currencySingular = journalSkin?.currencySingular?.ifBlank { "gold" } ?: "gold"
        val currencyPlural = journalSkin?.currencyPlural?.ifBlank { "gold" } ?: "gold"

        return quests.map { q ->
            val qSteps = stepsByQuest[q.id].orEmpty().sortedBy { it.idx }
            val currentStep = qSteps.lastOrNull { it.status == "ACTIVE" && it.rosterId.startsWith("LEAD_") }
                ?: qSteps.firstOrNull { it.status == "ACTIVE" }
                ?: qSteps.firstOrNull { it.status == "PENDING" }
            // Progressive reveal: show completed/failed steps + current active step + all active learned LEAD_* steps
            // Never show the synthetic BRIEFING step (idx -1) in the Steps list — the Briefing box already renders it.
            val visibleSteps = qSteps.filter { s ->
                s.idx >= 0 &&
                    !s.rosterId.equals("BRIEFING", ignoreCase = true) && (
                    s.status == "DONE" ||
                        s.status == "FAILED" ||
                        s.id == currentStep?.id ||
                        (s.status == "ACTIVE" && (s.idx == 0 || s.rosterId.startsWith("LEAD_")))
                    )
            }
            val stepItems = visibleSteps.map { s ->
                val bMeta = BeatMetaSpec.fromRoutesColumn(s.routes)
                QuestStepJournalItem(
                    rosterId = s.rosterId,
                    idx = s.idx,
                    text = DndJournal.scrubPlayerMetaTerms(s.text),
                    status = s.status,
                    routes = bMeta.plainRoutes.ifEmpty { jsonArrayToStrings(s.routes) }
                )
            }
            val arcMeta = NestedFlagsCodec.getArcMeta(flagsObj, q.id)
            val worldSummary = when (q.status) {
                "DONE" -> arcMeta?.onSuccess?.worldFactText?.takeIf { it.isNotBlank() }?.let { DndJournal.scrubPlayerMetaTerms(it) }
                "FAILED" -> arcMeta?.onFailure?.worldFactText?.takeIf { it.isNotBlank() }?.let { DndJournal.scrubPlayerMetaTerms(it) }
                else -> null
            }
            val note = entriesById[q.kbEntryId]
            val noteData = note?.let { KbNotes.getOrUpgradeData(it) }
            val goal = DndJournal.scrubPlayerMetaTerms(
                noteData?.fields?.get("Goal")?.toString()?.trim().orEmpty()
                    .ifBlank { qSteps.lastOrNull()?.text.orEmpty() }
            )
            val briefing = NestedFlagsCodec.getOneShotBriefing(flagsObj)?.takeIf { it.questId == q.id }
            val briefingNext = AllyBriefingEngine.nextUncompletedStepText(briefing)
            val nextStep = DndJournal.scrubPlayerMetaTerms(
                if (briefing != null && currentStep?.rosterId?.startsWith("LEAD_") != true && !briefingNext.isNullOrBlank()) {
                    briefingNext
                } else {
                    currentStep?.text
                        ?: noteData?.fields?.get("Next")?.toString()?.trim().orEmpty()
                }
            )

            val statusUi = when (q.status.uppercase()) {
                "DONE" -> "completed"
                "FAILED" -> "failed"
                "OFFERED" -> "offered"
                "LEAD" -> "lead"
                else -> "active"
            }

            val rewardParts = mutableListOf<String>()
            if (q.rewardXp > 0) rewardParts.add("${q.rewardXp} XP")
            if (q.rewardGold > 0) {
                val cWord = if (q.rewardGold == 1) currencySingular else currencyPlural
                rewardParts.add("${q.rewardGold} $cWord")
            }
            jsonArrayToStrings(q.rewardItems)
                .filterNot { isCurrencyLikeItem(it, journalSkin) }
                .forEach { rewardParts.add(it) }
            val rewardSummary = rewardParts.joinToString(", ")

            // Adventurer's journal never shows countdown deadlines, beat chips, or numeric evidence counters
            val deadlineSummary = ""

            val noteFound = (noteData?.fields?.get("Found") as? List<*>)
                ?.mapNotNull { it?.toString()?.trim() }?.filter { it.isNotBlank() }
                ?: (noteData?.fields?.get("Found") as? String)
                    ?.split("; ")?.map { it.trim() }?.filter { it.isNotBlank() }
                ?: foundClues.filter { it.questId == q.id }.map { "${it.title}: ${it.text}" }
            val tamperedClueNotes = storyDao.getClues(campaignId)
                .filter { it.questId == q.id && it.status.equals("TAMPERED", ignoreCase = true) }
                .map { "${it.title}: tampered / gone" }
            val allClueLines = (noteFound + tamperedClueNotes)
                .map { DndJournal.scrubPlayerMetaTerms(it) }
                .filter { it.isNotBlank() }
                .distinct()

            QuestJournalItem(
                id = q.kbEntryId.ifBlank { q.id },
                title = DndJournal.scrubPlayerMetaTerms(q.title),
                status = statusUi,
                goal = goal,
                nextStep = nextStep,
                clues = allClueLines,
                rosterId = q.rosterId,
                steps = stepItems,
                currentStepText = DndJournal.scrubPlayerMetaTerms(currentStep?.text.orEmpty()),
                giverName = npcsById[q.giverNpcId]?.name.orEmpty(),
                targetPlaceName = locsById[q.targetLocationId]?.name.orEmpty(),
                rewardSummary = rewardSummary,
                deadlineSummary = deadlineSummary,
                rawQuestId = q.id,
                isPinned = pinnedQuestId == q.id,
                currentBeatType = "",
                entryOrComplicationBadge = "",
                activeCrawlTitle = activeCrawl?.takeIf { it.questId == q.id }?.siteName,
                activeCrawlObjective = activeCrawl?.takeIf { it.questId == q.id }?.objectiveText,
                worldOutcomeSummary = worldSummary,
                briefing = briefing,
                evidenceCount = 0,
                evidenceTargetCount = 0,
                liveRuleSummary = ""
            )
        }.sortedWith(compareBy<QuestJournalItem> {
            when (it.status) {
                "active" -> 0
                "offered" -> 1
                "lead" -> 2
                "completed" -> 3
                else -> 4
            }
        }.thenBy { it.title })
    }

    suspend fun getJournalPeople(campaignId: String): List<NpcJournalItem> {
        val state = storyDao.getState(campaignId) ?: return emptyList()
        val npcs = storyDao.getNpcs(campaignId).filter {
            (it.metState == "MET" || it.metState == "HEARD_OF") &&
                !it.status.equals("HIDDEN", ignoreCase = true)
        }
        if (npcs.isEmpty()) return emptyList()

        val locsById = storyDao.getLocations(campaignId).associateBy { it.id }
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val foundClueTexts = storyDao.getClues(campaignId).filter { it.found }.map { "${it.title} ${it.text}" }
        val factionsById = storyDao.getFactions(campaignId).associateBy { it.id }
        val settlementsById = settlementDao?.getAllForCampaign(campaignId).orEmpty().associateBy { it.id }
        val shopsByKeeperId = shopDao?.getAllForCampaign(campaignId).orEmpty()
            .filter { it.shopkeeperNpcId.isNotBlank() }
            .associateBy { it.shopkeeperNpcId }
        val skin = loadCampaignSkin(campaignId) ?: CampaignAliasResolver.getActiveSkin() ?: CampaignSkin.defaultFantasy()
        val currencyPlural = skin.currencyPlural.ifBlank { "gold coins" }
        val activeRivalIds = NestedFlagsCodec.getRivals(flagsObj)
            .filter { it.promoted && !it.resolved }
            .map { it.npcId }
            .toSet()
        val serviceRefusals = NestedFlagsCodec.getServiceRefusals(flagsObj)

        return npcs.map { npc ->
            val profile = NestedFlagsCodec.getNpcProfile(flagsObj, npc.id)
            val exposed = foundClueTexts.any { it.contains(npc.name, ignoreCase = true) }
            val role = profile?.publicRole?.trim()?.takeIf { it.isNotBlank() }
                ?: if (!exposed && isSecretRoleText(npc.role)) "Local acquaintance" else npc.role.trim()
            val (personality, voice) = resolveSafeNpcPersonalityAndVoice(npc, profile, foundClueTexts)
            // Gate canonical Motivation out of the Player Journal on initial meet; only surface what was learned in play.
            val motivation = ""
            val obsMem = NestedFlagsCodec.getNpcObservedMemory(flagsObj, npc.id)
            val lastSeen = when {
                obsMem != null -> locsById[obsMem.locationId]?.name ?: "Unknown"
                npc.metState == "MET" -> {
                    val loc = locsById[npc.lastSeenLocationId]
                    if (loc != null && loc.visited) loc.name else "Unknown"
                }
                else -> "Unknown"
            }
            val attWord = NoteFormat.attitudeLabel(npc.attitude)
            val revealedIds = NestedFlagsCodec.getNpcRevealedFacts(flagsObj, npc.id)
            val revealedFactText = if (revealedIds.isNotEmpty()) {
                NestedFlagsCodec.getNpcGatedFacts(flagsObj, npc.id)
                    .lastOrNull { it.id in revealedIds }
                    ?.text
            } else null
            val learnedNotes = NestedFlagsCodec.getNpcJournalNotes(flagsObj, npc.id)
            val lastInteraction = revealedFactText
                ?: if (npc.metState == "MET") "Known" else "Heard of"

            val shop = shopsByKeeperId[npc.id]
            val shopFacId = npc.factionId.ifBlank { shop?.settlementId?.let { settlementsById[it]?.controllingFactionId }.orEmpty() }
            val shopFacStanding = factionsById[shopFacId]?.standing ?: 0
            val refused = (npc.id in serviceRefusals) ||
                com.dmgallery.campfire.dnd.FactionStandingPolicy.isServiceRefused(shopFacStanding)
            val shopWares = if (shop != null) {
                if (refused) {
                    listOf("Refuses service")
                } else {
                    ShopItem.fromJson(shop.inventoryJson).map { item ->
                        val price = com.dmgallery.campfire.dnd.ConsequenceEngine.effectiveBuyPrice(item.costGp, shopFacStanding)
                        "${item.name} — $price $currencyPlural"
                    }
                }
            } else emptyList()

            NpcJournalItem(
                id = npc.id,
                name = npc.name,
                role = role,
                attitudeWord = attWord,
                attitudeScore = npc.attitude,
                lastInteraction = lastInteraction,
                lastSeenLocation = lastSeen,
                links = emptyList(),
                personality = personality,
                motivation = motivation,
                learnedNotes = learnedNotes,
                voice = voice,
                shopName = shop?.name.orEmpty(),
                shopWares = shopWares,
                isRival = npc.id in activeRivalIds
            )
        }.sortedBy { it.name }
    }

    suspend fun getJournalPlaces(campaignId: String): List<PlaceJournalItem> {
        val state = storyDao.getState(campaignId) ?: return emptyList()
        val visitedLocs = storyDao.getLocations(campaignId).filter { it.visited || it.id == state.currentLocationId }
        if (visitedLocs.isEmpty()) return emptyList()
        val npcs = storyDao.getNpcs(campaignId).filter { it.metState == "MET" }
        val allEdges = storyDao.getEdges(campaignId)
        val settlementsByLoc = settlementDao?.getAllForCampaign(campaignId).orEmpty()
            .filter { it.locationId.isNotBlank() }
            .associateBy { it.locationId }
        val allShops = shopDao?.getAllForCampaign(campaignId).orEmpty()
        val factionsById = storyDao.getFactions(campaignId).associateBy { it.id }
        val skin = loadCampaignSkin(campaignId) ?: CampaignAliasResolver.getActiveSkin() ?: CampaignSkin.defaultFantasy()
        val currencyPlural = skin.currencyPlural.ifBlank { "gold coins" }

        return visitedLocs.map { loc ->
            val peopleHere = npcs.filter { it.lastSeenLocationId == loc.id }.map { it.name }
            val incomingEdges = allEdges.filter { it.toId == loc.id }
            val settle = settlementsByLoc[loc.id]
            val facStanding = settle?.controllingFactionId?.let { factionsById[it]?.standing } ?: 0
            val hostileBlocked = settle != null && com.dmgallery.campfire.dnd.FactionStandingPolicy.isEntryBlocked(facStanding)
            val lockMsg = when {
                hostileBlocked -> "Hostile faction bars entry."
                incomingEdges.isNotEmpty() && incomingEdges.all { it.locked } -> "Access is currently locked."
                else -> ""
            }
            val settleMood = settle?.let {
                com.dmgallery.campfire.dnd.ConsequenceEngine.settlementAttitudeLabel(it.attitude)
            }.orEmpty()
            val locShops = allShops.filter { s ->
                s.locationId == loc.id || (settle != null && s.settlementId == settle.id)
            }
            val shopSummaries = locShops.map { s ->
                val wares = ShopItem.fromJson(s.inventoryJson).take(4).joinToString(", ") { item ->
                    val price = com.dmgallery.campfire.dnd.ConsequenceEngine.effectiveBuyPrice(item.costGp, facStanding)
                    "${item.name} ($price $currencyPlural)"
                }
                if (wares.isNotBlank()) "${s.name}: $wares" else s.name
            }
            PlaceJournalItem(
                id = loc.id,
                name = loc.name,
                description = loc.baseDescription.ifBlank { loc.region },
                peopleLastSeen = peopleHere,
                lockedReason = lockMsg,
                settlementAttitudeWord = settleMood,
                shopSummaries = shopSummaries
            )
        }
    }

    suspend fun buildClueStatusLine(campaignId: String): String {
        val state = storyDao.getState(campaignId) ?: return ""

        val locations = storyDao.getLocations(campaignId)
        val npcs = storyDao.getNpcs(campaignId)
        val edges = storyDao.getEdges(campaignId)
        val curLoc = locations.firstOrNull { it.id == state.currentLocationId }
        val curLocName = curLoc?.name.orEmpty()
        val presentNpcs = npcs.filter { it.lastSeenLocationId == state.currentLocationId && it.metState == "MET" }.map { it.name }
        val pois = curLoc?.let { jsonArrayToStrings(it.pointsOfInterest) }.orEmpty()

        val connectedLocs = if (curLoc != null) {
            edges.filter { !it.hidden && (it.fromId == curLoc.id || it.toId == curLoc.id) }
                .mapNotNull { e ->
                    val otherId = if (e.fromId == curLoc.id) e.toId else e.fromId
                    locations.firstOrNull { it.id == otherId }?.name
                }.distinct()
        } else emptyList()

        val clueEntities = storyDao.getClues(campaignId)
        val tracked = clueEntities.map { c ->
            val foundAtName = locations.firstOrNull { it.id == c.locationId }?.name
                ?: npcs.firstOrNull { it.id == c.npcId }?.name
                ?: ""
            TrackedClue(
                title = c.title,
                text = c.text,
                location = foundAtName,
                route = c.route,
                pointsTo = c.pointsTo,
                found = c.found
            )
        }
        return ClueTracker.buildDmClueStatusLine(tracked, curLocName, presentNpcs, connectedLocations = connectedLocs, pointsOfInterest = pois)
    }

    suspend fun generateBattleMapForScene(
        campaignId: String,
        locationName: String = "",
        sceneDescription: String = ""
    ): BattleGrid {
        val state = storyDao.getState(campaignId)
        val locations = storyDao.getLocations(campaignId)
        val curLoc = if (state != null && !state.legacyMode) {
            locations.firstOrNull { it.id == state.currentLocationId }
                ?: locations.firstOrNull { it.name.equals(locationName, ignoreCase = true) }
        } else null

        val resolvedLocName = locationName.ifBlank { curLoc?.name ?: "Battlefield" }
        val resolvedDesc = sceneDescription.ifBlank { curLoc?.region.orEmpty() }
        val layoutType = curLoc?.layoutType.orEmpty()

        return BattleMap.generateForScene(
            locationName = resolvedLocName,
            sceneDescription = resolvedDesc,
            layoutType = layoutType
        )
    }

    // =========================================================================
    // PART 3: SINGLE TIME ADVANCEMENT, COMPACT STORY BLOCK (~200 TOKENS), QUICK OOC
    // =========================================================================

    /**
     * Single time advancement function for all exploration, search, travel, rest, combat, and OOC turns.
     *
     * Rules:
     * - Ordinary exploration turn: +5 minutes
     * - Deliberate search or examine: +10 minutes
     * - Travel along an edge: edge.travelMinutes (default 10)
     * - Short rest: 1 hour (+60 minutes)
     * - Long rest: 8 hours (+480 minutes)
     * - Combat end: +10 minutes
     * - OOC: +0 minutes
     *
     * Escape Clock Preservation Note:
     * Turn-counted threat clocks (such as the Escape/Siege clock where clockUnit == "turns")
     * continue to tick +1 turn per exploration turn and on roll consequences (via [tickWorldClock]),
     * while day-counted open-world clocks (clockUnit == "days") advance whenever [day] increments
     * (e.g., across a long rest or midnight rollover).
     */
    suspend fun scheduleWorldEvent(campaignId: String, event: ScheduledWorldEvent) {
        updateStateFlags(campaignId, createIfMissing = true) { latest, flagsObj ->
            val list = WorldClockEngine.getScheduledEvents(flagsObj)
            list.removeAll { it.id == event.id }
            list.add(event)
            WorldClockEngine.setScheduledEvents(flagsObj, list.sortedBy { it.triggerAbsoluteMinute })
            latest
        }
    }

    suspend fun setRestPolicy(campaignId: String, policy: RestPolicy) {
        updateStateFlags(campaignId, createIfMissing = true) { latest, flagsObj ->
            WorldClockEngine.setRestPolicy(flagsObj, policy)
            latest
        }
    }

    suspend fun upsertWorldCounter(campaignId: String, counter: WorldCounterState) {
        updateStateFlags(campaignId, createIfMissing = true) { latest, flagsObj ->
            val list = WorldClockEngine.getWorldCounters(flagsObj)
            list.removeAll { it.key.equals(counter.key, ignoreCase = true) }
            list.add(counter)
            WorldClockEngine.setWorldCounters(flagsObj, list)
            latest
        }
    }

    suspend fun recordLongRestCompleted(campaignId: String) {
        updateStateFlags(campaignId, createIfMissing = true) { latest, flagsObj ->
            val absNow = WorldClockEngine.absoluteMinute(latest.day, latest.minuteOfDay)
            WorldClockEngine.setLastLongRestAbsoluteMinute(flagsObj, absNow)
            latest
        }
    }

    /**
     * Executes generic [WorldEffectSpec] items (shared between scheduled events and Episode Skeleton modules).
     * All flag mutations run inside [updateStateFlags] for concurrency safety.
     */
    suspend fun applyWorldEffects(
        campaignId: String,
        effects: List<WorldEffectSpec>
    ): Pair<String?, Int> {
        var spawnedRole: String? = null
        var spawnedCount = 0
        val delegatedKinds = setOf(
            WorldEffectKind.END_EPISODE,
            WorldEffectKind.SET_NPC_STATE,
            WorldEffectKind.DELTA_NPC_ATTITUDE,
            WorldEffectKind.GIVE_ITEM,
            WorldEffectKind.SPEND_ITEM,
            WorldEffectKind.DELTA_GOLD,
            WorldEffectKind.SET_FLAG,
            WorldEffectKind.SET_STAGE,
            WorldEffectKind.APPLY_WORLD_MUTATION,
            WorldEffectKind.REVEAL_CLUE,
            WorldEffectKind.GRANT_XP
        )
        val peekState = storyDao.getState(campaignId)
        val peekFlags = runCatching { JSONObject(peekState?.flags.orEmpty()) }.getOrNull() ?: JSONObject()
        val peekEpisode = NestedFlagsCodec.getActiveEpisode(peekFlags)
        val hasActiveEpisode = peekEpisode != null && !peekEpisode.completed
        val delegatedToEpisode = mutableListOf<WorldEffectSpec>()

        for (eff in effects) {
            if (hasActiveEpisode && eff.kind in delegatedKinds) {
                delegatedToEpisode.add(eff)
                continue
            }
            when (eff.kind) {
                WorldEffectKind.SPAWN_ENCOUNTER -> {
                    spawnedRole = eff.target.ifBlank { eff.value }.ifBlank { CampaignAliasResolver.defaultMinionName() }
                    spawnedCount = eff.amount.coerceAtLeast(1)
                    if (hasActiveEpisode) {
                        val encRole = spawnedRole!!
                        val encCount = spawnedCount
                        updateStateFlags(campaignId, createIfMissing = true) { latest, flagsObj ->
                            val prev = NestedFlagsCodec.getPendingEpisodeEncounter(flagsObj)
                            val merged = if (prev != null && prev.enemyRole.equals(encRole, ignoreCase = true)) {
                                PendingEpisodeEncounter(prev.enemyRole, prev.enemyCount + encCount)
                            } else {
                                PendingEpisodeEncounter(encRole, encCount)
                            }
                            NestedFlagsCodec.setPendingEpisodeEncounter(flagsObj, merged)
                            latest
                        }
                    }
                }
                WorldEffectKind.SET_COUNTER, WorldEffectKind.DELTA_COUNTER -> {
                    if (eff.target.isNotBlank()) {
                        updateStateFlags(campaignId, createIfMissing = true) { latest, flagsObj ->
                            val list = WorldClockEngine.getWorldCounters(flagsObj)
                            val idx = list.indexOfFirst { it.key.equals(eff.target, ignoreCase = true) }
                            val nowAbs = WorldClockEngine.absoluteMinute(latest.day, latest.minuteOfDay)
                            if (idx >= 0) {
                                val cur = list[idx]
                                val nextVal = if (eff.kind == WorldEffectKind.SET_COUNTER) eff.amount else cur.value + eff.amount
                                list[idx] = cur.copy(value = nextVal.coerceIn(cur.min, cur.max))
                            } else {
                                list.add(
                                    WorldCounterState(
                                        key = eff.target,
                                        label = eff.value.ifBlank { eff.target },
                                        value = eff.amount.coerceIn(0, 100),
                                        lastTickAbsoluteMinute = nowAbs
                                    )
                                )
                            }
                            WorldClockEngine.setWorldCounters(flagsObj, list)
                            latest
                        }
                    }
                }
                WorldEffectKind.UNLOCK_LOCATION, WorldEffectKind.LOCK_LOCATION -> {
                    val locked = eff.kind == WorldEffectKind.LOCK_LOCATION
                    val locs = storyDao.getLocations(campaignId)
                    val targetLoc = locs.firstOrNull {
                        it.id == eff.target || it.rosterId.equals(eff.target, ignoreCase = true) ||
                            it.name.equals(eff.target, ignoreCase = true)
                    }
                    if (targetLoc != null) {
                        storyDao.getEdges(campaignId)
                            .filter { it.fromId == targetLoc.id || it.toId == targetLoc.id }
                            .forEach { edge ->
                                storyDao.saveEdge(edge.copy(locked = locked, hidden = if (!locked) false else edge.hidden))
                            }
                    }
                }
                WorldEffectKind.REVEAL_FACT -> {
                    val factText = eff.value.ifBlank { eff.target }.trim()
                    if (factText.isNotBlank()) {
                        updateStateFlags(campaignId, createIfMissing = true) { latest, flagsObj ->
                            val facts = NestedFlagsCodec.getWorldFacts(flagsObj)
                            if (facts.none { it.equals(factText, ignoreCase = true) }) {
                                facts.add(factText)
                                NestedFlagsCodec.setWorldFacts(flagsObj, facts)
                            }
                            latest
                        }
                    }
                }
                WorldEffectKind.REVEAL_CLUE -> {
                    val target = eff.target.ifBlank { eff.value }.trim()
                    if (target.isNotBlank()) {
                        markClueFound(campaignId, target)
                    }
                }
                WorldEffectKind.GRANT_XP -> {
                    val xpGain = eff.amount.coerceAtLeast(0)
                    if (xpGain > 0) {
                        val base = getCharacterSheet(campaignId)
                        if (base != null) {
                            saveCharacterSheet(campaignId, base.copy(xp = base.xp + xpGain))
                        }
                    }
                }
                WorldEffectKind.DELTA_NPC_ATTITUDE -> {
                    val targetNpc = storyDao.getNpcs(campaignId).firstOrNull {
                        it.id == eff.target || it.rosterId.equals(eff.target, ignoreCase = true) ||
                            it.name.equals(eff.target, ignoreCase = true)
                    }
                    if (targetNpc != null && eff.amount != 0) {
                        recordConsequenceEvent(
                            campaignId = campaignId,
                            spec = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceSpec(
                                type = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.SOCIAL_SHIFT,
                                summary = "${targetNpc.name}'s attitude shifted (${if (eff.amount > 0) "+${eff.amount}" else "${eff.amount}"}).",
                                targetNpcId = targetNpc.id,
                                explicitTargetAttitudeDelta = eff.amount.coerceIn(-3, 3),
                                allowWitnesses = false,
                                countAsFriction = eff.amount <= -2
                            )
                        )
                    }
                }
                WorldEffectKind.END_EPISODE,
                WorldEffectKind.SET_NPC_STATE,
                WorldEffectKind.GIVE_ITEM,
                WorldEffectKind.SPEND_ITEM,
                WorldEffectKind.DELTA_GOLD,
                WorldEffectKind.SET_FLAG,
                WorldEffectKind.SET_STAGE,
                WorldEffectKind.APPLY_WORLD_MUTATION,
                WorldEffectKind.UNKNOWN -> {
                    runCatching {
                        android.util.Log.d("WorldClockEngine", "Deferred/unknown effect kind: ${eff.kind} target=${eff.target}")
                    }
                }
            }
        }
        if (delegatedToEpisode.isNotEmpty()) {
            val (epRole, epCount) = EpisodeRunner.applyWorldEffectsForActiveEpisode(this, campaignId, delegatedToEpisode)
            if (epRole != null) {
                spawnedRole = epRole
                spawnedCount = epCount
            }
        }
        return spawnedRole to spawnedCount
    }

    suspend fun recordRollPassed(campaignId: String, rollKey: String) {
        updateStateFlags(campaignId, createIfMissing = true) { latest, flagsObj ->
            WorldClockEngine.addPassedRoll(flagsObj, rollKey)
            latest
        }
    }

    suspend fun evaluateConditions(
        campaignId: String,
        conditions: List<WorldConditionSpec>,
        sheet: CharacterSheet? = null
    ): Boolean {
        if (conditions.isEmpty()) return true
        val state = storyDao.getState(campaignId) ?: StoryStateEntity(campaignId = campaignId)
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val clues = storyDao.getClues(campaignId).filter { it.found }
        val foundClueTokens = LinkedHashSet<String>().apply {
            clues.forEach { c ->
                if (c.id.isNotBlank()) add(c.id)
                if (c.rosterId.isNotBlank()) add(c.rosterId)
                if (c.title.isNotBlank()) add(c.title)
            }
        }
        val npcAttitudes = LinkedHashMap<String, Int>().apply {
            storyDao.getNpcs(campaignId).forEach { n ->
                if (n.id.isNotBlank()) put(n.id, n.attitude)
                if (n.rosterId.isNotBlank()) put(n.rosterId, n.attitude)
                if (n.name.isNotBlank()) put(n.name, n.attitude)
            }
        }
        val visitedLocTokens = LinkedHashSet<String>().apply {
            storyDao.getLocations(campaignId).filter { it.visited || it.id == state.currentLocationId }.forEach { l ->
                if (l.id.isNotBlank()) add(l.id)
                if (l.rosterId.isNotBlank()) add(l.rosterId)
                if (l.name.isNotBlank()) add(l.name)
            }
        }
        val resolvedSheet = sheet ?: getCharacterSheet(campaignId)
        val heldItems = LinkedHashMap<String, Int>().apply {
            resolvedSheet?.inventory?.forEach { item ->
                if (item.qty > 0) put(item.name, (get(item.name) ?: 0) + item.qty)
            }
        }
        val ctx = DefaultWorldConditionContext(
            minuteOfDay = state.minuteOfDay,
            currentLocationId = state.currentLocationId,
            counters = WorldClockEngine.getWorldCounters(flagsObj),
            foundClues = foundClueTokens,
            npcAttitudes = npcAttitudes,
            visitedLocations = visitedLocTokens,
            heldItems = heldItems,
            passedRolls = WorldClockEngine.getPassedRolls(flagsObj)
        )
        return WorldClockEngine.evaluateAllConditions(conditions, ctx)
    }

    suspend fun advanceTime(
        campaignId: String,
        reason: String,
        minutesOverride: Int? = null,
        fromLocationId: String? = null,
        toLocationId: String? = null,
        allowInterruptions: Boolean = false,
        checkDangerEncounter: Boolean = false,
        random: kotlin.random.Random = kotlin.random.Random.Default
    ): TimeAdvanceResult {
        val state = storyDao.getState(campaignId) ?: StoryStateEntity(campaignId = campaignId)
        val normReason = reason.trim().lowercase()

        var newLocationId = state.currentLocationId
        val requestedDelta = minutesOverride ?: when {
            normReason == "ooc" || normReason.startsWith("ooc") -> 0
            normReason.contains("long_rest") || normReason.contains("long rest") -> WorldClockEngine.LONG_REST_MINUTES
            normReason.contains("short_rest") || normReason.contains("short rest") -> WorldClockEngine.SHORT_REST_MINUTES
            normReason.contains("combat") -> 10
            normReason.contains("search") || normReason.contains("examine") || normReason.contains("investigate") -> 10
            normReason.contains("travel") || normReason.contains("move") -> {
                val edges = storyDao.getEdges(campaignId)
                val fId = fromLocationId ?: state.currentLocationId
                val tId = toLocationId.orEmpty()
                if (tId.isNotBlank()) {
                    val edge = edges.firstOrNull { it.fromId == fId && it.toId == tId }
                    if (edge != null && !edge.locked && !edge.hidden) {
                        newLocationId = tId
                        edge.travelMinutes
                    } else {
                        0
                    }
                } else 10
            }
            else -> 5 // ordinary exploration turn
        }

        val startAbs = WorldClockEngine.absoluteMinute(state.day, state.minuteOfDay)
        val requestedEndAbs = startAbs + requestedDelta.coerceAtLeast(0)

        // Check scheduled events in chronological order
        val flagsSnapshot = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val isClosedCircleNow = EpisodeRunner.isClosedCircleActive(flagsSnapshot)
        val allNpcsPre = storyDao.getNpcs(campaignId).associateBy { it.id }
        val rivalsPre = NestedFlagsCodec.getRivals(flagsSnapshot)
        val dueEvents = if (requestedDelta > 0) {
            WorldClockEngine.getScheduledEvents(flagsSnapshot)
                .filter { !it.fired && it.triggerAbsoluteMinute in (startAbs + 1)..requestedEndAbs }
                .sortedBy { it.triggerAbsoluteMinute }
        } else emptyList()

        // Optional danger-based encounter interruption during rest/wait (suppressed in Allied settlements!)
        val localSettlementHere = settlementDao?.getAllForCampaign(campaignId).orEmpty()
            .firstOrNull { it.locationId == state.currentLocationId && state.currentLocationId.isNotBlank() }
        val localFacStandingHere = localSettlementHere?.controllingFactionId?.takeIf { it.isNotBlank() }?.let { fid ->
            storyDao.getFactions(campaignId).firstOrNull { it.id == fid }?.standing
        } ?: 0
        val hasAlliedShelter = com.dmgallery.campfire.dnd.FactionStandingPolicy.grantsAlliedShelterAndAid(localFacStandingHere)

        var dangerInterruptAbs: Int? = null
        if (allowInterruptions && checkDangerEncounter && requestedDelta >= 15 && !hasAlliedShelter) {
            val curLoc = storyDao.getLocations(campaignId).firstOrNull { it.id == state.currentLocationId }
            val danger = curLoc?.dangerLevel ?: 0
            val offset = WorldClockEngine.rollDangerInterruptionMinute(danger, requestedDelta, random)
            if (offset != null) {
                dangerInterruptAbs = startAbs + offset
            }
        }

        var actualEndAbs = requestedEndAbs
        var interrupted = false
        var interruptedEvent: ScheduledWorldEvent? = null
        var interruptionMsg = ""
        val firedEvents = mutableListOf<ScheduledWorldEvent>()
        val cancelledEventIds = mutableSetOf<String>()
        val rescheduledRivalEvents = mutableMapOf<String, Int>()
        val firedRivalSummaries = mutableListOf<String>()
        val triggeredEffects = mutableListOf<WorldEffectSpec>()
        var spawnedEnemyRole: String? = null
        var spawnedEnemyCount = 0
        var rivalFiredCount = 0

        for (evt in dueEvents) {
            if (dangerInterruptAbs != null && dangerInterruptAbs < evt.triggerAbsoluteMinute) {
                break
            }
            if (evt.id.startsWith("rival_act_")) {
                val (evtDay, _) = WorldClockEngine.dayAndMinuteFromAbsolute(evt.triggerAbsoluteMinute)
                val rivalRec = rivalsPre.firstOrNull { it.scheduledEventId == evt.id }
                    ?: rivalsPre.firstOrNull { evt.id.startsWith("rival_act_${it.npcId}_") }
                val rivalNpc = rivalRec?.let { allNpcsPre[it.npcId] }
                val shouldCancel = rivalRec == null || rivalRec.resolved || rivalNpc == null ||
                    !rivalNpc.status.equals("ALIVE", ignoreCase = true) || rivalNpc.attitude >= 0
                if (shouldCancel) {
                    cancelledEventIds.add(evt.id)
                    continue
                }
                val inCooldown = rivalRec.lastActionDay > 0 &&
                    (evtDay - rivalRec.lastActionDay) < com.dmgallery.campfire.dnd.ConsequenceEngine.RIVAL_ACTION_COOLDOWN_DAYS
                if (isClosedCircleNow || inCooldown || rivalFiredCount >= 1) {
                    val deferDay = maxOf(
                        WorldClockEngine.dayAndMinuteFromAbsolute(requestedEndAbs).first + 1,
                        rivalRec.lastActionDay + com.dmgallery.campfire.dnd.ConsequenceEngine.RIVAL_ACTION_COOLDOWN_DAYS
                    )
                    rescheduledRivalEvents[evt.id] = WorldClockEngine.absoluteMinute(deferDay, 600)
                    continue
                }
                rivalFiredCount++
                firedRivalSummaries.add(evt.description.ifBlank { evt.title })
            }
            firedEvents.add(evt)
            triggeredEffects.addAll(evt.effects)
            if (allowInterruptions && evt.interrupts) {
                actualEndAbs = evt.triggerAbsoluteMinute
                interrupted = true
                interruptedEvent = evt
                interruptionMsg = evt.description.ifBlank { evt.title }
                break
            }
        }

        if (!interrupted && dangerInterruptAbs != null && dangerInterruptAbs < actualEndAbs) {
            actualEndAbs = dangerInterruptAbs
            interrupted = true
            val enemyRole = CampaignAliasResolver.defaultMinionName()
            spawnedEnemyRole = enemyRole
            spawnedEnemyCount = 1
            interruptionMsg = "Your ${reason.replace('_', ' ')} is interrupted after ${WorldClockEngine.formatDuration(actualEndAbs - startAbs)} by an ambush ($enemyRole)!"
        }

        val deltaMinutes = (actualEndAbs - startAbs).coerceAtLeast(0)
        val (newDay, newMinute) = WorldClockEngine.dayAndMinuteFromAbsolute(actualEndAbs)
        val dayDelta = (newDay - state.day).coerceAtLeast(0)
        val finalLocationId = if (interrupted) state.currentLocationId else newLocationId

        // Persist clock, mark fired/cancelled/rescheduled events, bump sceneEpoch on move, and tick WorldCounterState atomically
        val counterNotes = mutableListOf<String>()
        var updatedState = updateStateFlags(campaignId, createIfMissing = true) { latest, flagsObj ->
            if (firedEvents.isNotEmpty() || cancelledEventIds.isNotEmpty() || rescheduledRivalEvents.isNotEmpty()) {
                val firedIds = firedEvents.map { it.id }.toSet()
                val curEvents = WorldClockEngine.getScheduledEvents(flagsObj).mapNotNull { e ->
                    when {
                        e.id in cancelledEventIds -> null
                        e.id in firedIds -> e.copy(fired = true)
                        rescheduledRivalEvents.containsKey(e.id) -> e.copy(triggerAbsoluteMinute = rescheduledRivalEvents[e.id]!!)
                        else -> e
                    }
                }.toMutableList()

                if (firedRivalSummaries.isNotEmpty() || cancelledEventIds.isNotEmpty()) {
                    val rivalsNow = NestedFlagsCodec.getRivals(flagsObj).map { r ->
                        when {
                            r.scheduledEventId in cancelledEventIds -> r.copy(resolved = true, scheduledEventId = "")
                            r.scheduledEventId in firedIds -> {
                                val nextStage = r.escalationStage + 1
                                val nextSchedId = "rival_act_${r.npcId}_$nextStage"
                                val nextTrigger = WorldClockEngine.absoluteMinute(
                                    newDay + com.dmgallery.campfire.dnd.ConsequenceEngine.RIVAL_ACTION_COOLDOWN_DAYS,
                                    600
                                )
                                curEvents.removeAll { it.id == nextSchedId }
                                curEvents.add(
                                    ScheduledWorldEvent(
                                        id = nextSchedId,
                                        title = "${r.npcName} escalates the feud",
                                        description = "${r.npcName} tightens pressure against you across the region.",
                                        triggerAbsoluteMinute = nextTrigger,
                                        interrupts = false,
                                        effects = listOf(
                                            WorldEffectSpec(
                                                kind = WorldEffectKind.REVEAL_FACT,
                                                target = r.npcId,
                                                value = "[Day ${newDay + com.dmgallery.campfire.dnd.ConsequenceEngine.RIVAL_ACTION_COOLDOWN_DAYS}] Rival ${r.npcName} continues working against you."
                                            )
                                        )
                                    )
                                )
                                r.copy(
                                    lastActionDay = newDay,
                                    escalationStage = nextStage,
                                    scheduledEventId = nextSchedId
                                )
                            }
                            else -> r
                        }
                    }
                    NestedFlagsCodec.setRivals(flagsObj, rivalsNow)
                }
                for (rMsg in firedRivalSummaries) {
                    NestedFlagsCodec.addPendingWorldBulletin(flagsObj, rMsg)
                }
                WorldClockEngine.setScheduledEvents(flagsObj, curEvents.sortedBy { it.triggerAbsoluteMinute })
            }
            if (deltaMinutes > 0) {
                val curCounters = WorldClockEngine.getWorldCounters(flagsObj)
                if (curCounters.isNotEmpty()) {
                    val (nextCounters, notes) = WorldClockEngine.advanceTimedCounters(curCounters, actualEndAbs)
                    counterNotes.addAll(notes)
                    WorldClockEngine.setWorldCounters(flagsObj, nextCounters)
                }
            }
            if (finalLocationId.isNotBlank() && finalLocationId != latest.currentLocationId) {
                if (latest.currentLocationId.isNotBlank()) {
                    flagsObj.put("previousLocationId", latest.currentLocationId)
                }
                NestedFlagsCodec.bumpSceneEpoch(flagsObj)
            }
            latest.copy(day = newDay, minuteOfDay = newMinute, currentLocationId = finalLocationId)
        } ?: state.copy(day = newDay, minuteOfDay = newMinute, currentLocationId = finalLocationId)

        // Record committed RIVAL_ACTION ledger events for any rival events that fired
        for (evt in firedEvents.filter { it.id.startsWith("rival_act_") }) {
            val rivalTargetId = evt.effects.firstOrNull()?.target.orEmpty()
            recordConsequenceEvent(
                campaignId = campaignId,
                spec = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceSpec(
                    type = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.RIVAL_ACTION,
                    summary = evt.description.ifBlank { evt.title },
                    actorId = rivalTargetId.ifBlank { "RIVAL" },
                    targetNpcId = "",
                    locationId = finalLocationId,
                    idempotencyKey = "rival_fire_${evt.id}_d$newDay",
                    allowWitnesses = false,
                    countAsFriction = false
                )
            )
        }

        // Notify episode runner if this time advance moved the player to a new location (outside lock)
        if (finalLocationId.isNotBlank() && finalLocationId != state.currentLocationId) {
            EpisodeRunner.dispatch(this, campaignId, EpisodeEvent.LocationEntered(finalLocationId))
        }

        // Execute effects from all fired scheduled events
        if (triggeredEffects.isNotEmpty()) {
            val (effRole, effCount) = applyWorldEffects(campaignId, triggeredEffects)
            if (effRole != null) {
                spawnedEnemyRole = effRole
                spawnedEnemyCount = effCount
            }
        }

        // Advance any NPCs currently traveling along graph edges by deltaMinutes, then evaluate open-world schedules
        val npcTravelMessages = mutableListOf<String>()
        if (deltaMinutes > 0) {
            val transitOutcomes = TieredMapEngine.advanceInTransitNpcs(this, campaignId, deltaMinutes)
            val scheduleOutcomes = TieredMapEngine.evaluateNpcSchedules(this, campaignId, elapsedMinutesForNewTrips = 0)
            val allTravel = (transitOutcomes + scheduleOutcomes).filter { it.message.isNotBlank() }
            for (outcome in allTravel) {
                npcTravelMessages.add(outcome.message)
                if (outcome.arrived && outcome.currentLocationId.isNotBlank()) {
                    storyDao.saveLocationEvent(
                        LocationEventEntity(
                            id = UUID.randomUUID().toString(),
                            campaignId = campaignId,
                            locationId = outcome.currentLocationId,
                            turnNumber = updatedState.clockValue,
                            day = newDay,
                            minute = newMinute,
                            text = outcome.message,
                            source = "APP"
                        )
                    )
                }
            }
            updatedState = storyDao.getState(campaignId) ?: updatedState
        }

        val formatted = formatDayAndTime(newDay, newMinute)
        DndLogger.logTag(
            "TIME_ADVANCE",
            "campaign='$campaignId' reason='$reason' delta=+${deltaMinutes}m interrupted=$interrupted " +
                "from=Day ${state.day} ${formatClockTime(state.minuteOfDay)} " +
                "to=Day $newDay ${formatClockTime(newMinute)}"
        )

        storyDao.saveEvent(
            StoryEventEntity(
                id = UUID.randomUUID().toString(),
                campaignId = campaignId,
                day = newDay,
                minute = newMinute,
                type = if (interrupted) "TIME_INTERRUPTED" else "TIME_ADVANCE",
                payload = if (interrupted) "$reason interrupted (+${deltaMinutes}m): $interruptionMsg" else "$reason (+${deltaMinutes}m)",
                source = "APP",
                applied = true
            )
        )

        var stageAdvanced = false
        var triggeredStage: String? = null
        var waveEnemies: String? = null

        // If a day passed and clockUnit == "days", advance the world clock by dayDelta
        if (dayDelta > 0 && updatedState.clockUnit == "days") {
            val clockRes = tickWorldClock(campaignId, ticks = dayDelta)
            stageAdvanced = clockRes.first
            triggeredStage = clockRes.second
            waveEnemies = clockRes.third
            updatedState = storyDao.getState(campaignId) ?: updatedState
        } else if (updatedState.clockUnit == "turns" && deltaMinutes > 0 && normReason != "ooc") {
            val clockRes = tickWorldClock(campaignId, ticks = 1)
            stageAdvanced = clockRes.first
            triggeredStage = clockRes.second
            waveEnemies = clockRes.third
            updatedState = storyDao.getState(campaignId) ?: updatedState
        }

        // Fire WorldEcologyEngine (season interlude deadlines + legacy ArcMetaSpec clocks + decay once per day; pauses in CLOSED_CIRCLE)
        val ecologyNotes = if (dayDelta > 0) {
            WorldEcologyEngine.tickUpToDay(this, campaignId, newDay)
        } else emptyList()
        if (ecologyNotes.isNotEmpty()) {
            updateStateFlags(campaignId, createIfMissing = false) { latest, flagsObj ->
                ecologyNotes.forEach { NestedFlagsCodec.addPendingWorldBulletin(flagsObj, it) }
                latest
            }
        }
        checkQuestDeadlines(campaignId)

        val result = TimeAdvanceResult(
            previousDay = state.day,
            previousMinute = state.minuteOfDay,
            newDay = newDay,
            newMinute = newMinute,
            deltaMinutes = deltaMinutes,
            reason = reason,
            formattedTime = formatted,
            dayAdvanced = dayDelta,
            clockStageAdvanced = stageAdvanced,
            triggeredStageText = triggeredStage,
            waveEnemies = waveEnemies,
            npcTravelMessages = npcTravelMessages,
            interrupted = interrupted,
            interruptedByEvent = interruptedEvent,
            interruptionMessage = interruptionMsg,
            triggeredEffects = triggeredEffects,
            counterNotes = counterNotes,
            spawnedEnemyRole = spawnedEnemyRole,
            spawnedEnemyCount = spawnedEnemyCount,
            phaseDescriptor = WorldClockEngine.phaseDescriptor(newMinute),
            ecologyNotes = ecologyNotes,
            rivalEventsFired = firedRivalSummaries
        )
        // Deterministic NPC gossip propagation on positive time advance (runs in BOTH open world and CLOSED_CIRCLE)
        if (deltaMinutes > 0) {
            NpcGossipEngine.propagateGossipOnTimeAdvance(this, campaignId, deltaMinutes)
        }
        // Dispatch TimeAdvanced outside any per-campaign lock (true no-op when no episode is active)
        EpisodeRunner.dispatch(this, campaignId, EpisodeEvent.TimeAdvanced(result))
        return result
    }

    suspend fun isLegacyEngine(campaignId: String): Boolean {
        if (campaignDao == null) return false
        val campaign = campaignDao.getById(campaignId) ?: return false
        val buildState = campaign.buildState
        if (buildState.isBlank()) return true
        return try {
            val json = org.json.JSONObject(buildState)
            val engine = json.optString("engine", "v1")
            engine != "v2" && !json.has("template")
        } catch (t: Throwable) {
            true
        }
    }

    /**
     * Builds the compact ~200-token StoryBlock for the DM prompt:
     * - Day and time of day
     * - Current location (with parent if any)
     * - Who is present with attitude words
     * - Active objective with current step, its routes, and any deadline in plain words
     * - Exits
     * - Points of interest here (without DM-only spoilers)
     * - World stage as a player-safe label only (DM-only stage detail enters the prompt only when that stage triggers)
     * Never includes DM-only secrets.
     */
    suspend fun buildStoryBlock(
        campaignId: String,
        triggeredStageDetail: String? = null
    ): String {
        val state = storyDao.getState(campaignId) ?: return ""
        val snapshot = buildDmStateSnapshot(campaignId)
        val safeStage = sanitizePlayerSafeStageLabel(state.worldStage)
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrNull()
        val activeRumor = flagsObj?.optString("activeRumor").orEmpty()
        val safeClock = getPlayerSafeClockIndicator(campaignId)

        return buildString {
            appendLine("[STORY STATE]")
            appendLine("Time: ${formatDayAndTime(state.day, state.minuteOfDay)}")
            appendLine(formatDmStateBlock(snapshot, includeExitsAndPois = true, includeMerchantCatalog = true))
            if (!safeClock.isNullOrBlank()) {
                appendLine("Clock: $safeClock")
            } else if (safeStage.isNotBlank()) {
                appendLine("World stage: $safeStage")
            }
            if (activeRumor.isNotBlank()) {
                appendLine("World rumor: $activeRumor")
            }
            if (!triggeredStageDetail.isNullOrBlank()) {
                appendLine("Stage triggered now: $triggeredStageDetail")
            }
        }.trim()
    }

    /**
     * Quick OOC answers computed directly by the app with no model call.
     * Supports chips and typed OOC queries:
     * - "Where am I" / "ooc where am i"
     * - "Current objective" / "ooc current objective"
     * - "Who is here" / "ooc who is here"
     * - "My HP and gear" / "ooc my hp and gear"
     */
    suspend fun answerQuickOoc(
        campaignId: String,
        rawText: String,
        sheet: CharacterSheet?
    ): String? {
        val cleaned = rawText.trim()
            .removePrefix("/ooc")
            .removePrefix("ooc:")
            .removePrefix("ooc")
            .trim()
            .lowercase()
            .trimEnd('?', '.', '!')

        val isWhereAmI = cleaned == "where am i" || cleaned == "location" || cleaned == "where are we"
        val isObjective = cleaned == "current objective" || cleaned == "objective" || cleaned == "my quest" || cleaned == "what is my objective"
        val isWhoIsHere = cleaned == "who is here" || cleaned == "who's here" || cleaned == "present"
        val isHpAndGear = cleaned == "my hp and gear" || cleaned == "hp and gear" || cleaned == "status and gear" || cleaned == "my gear"

        if (!isWhereAmI && !isObjective && !isWhoIsHere && !isHpAndGear) return null

        val state = storyDao.getState(campaignId) ?: StoryStateEntity(campaignId = campaignId)
        val locations = storyDao.getLocations(campaignId)
        val edges = storyDao.getEdges(campaignId)
        val npcs = storyDao.getNpcs(campaignId)
        val quests = storyDao.getQuests(campaignId)
        val steps = storyDao.getQuestSteps(campaignId)
        val locById = locations.associateBy { it.id }
        val curLoc = locById[state.currentLocationId] ?: locations.firstOrNull { it.visited } ?: locations.firstOrNull()

        return when {
            isWhereAmI -> {
                val exits = if (curLoc != null) {
                    edges.filter { !it.hidden && (it.fromId == curLoc.id || it.toId == curLoc.id) }
                        .mapNotNull { e -> locById[if (e.fromId == curLoc.id) e.toId else e.fromId]?.name }
                        .distinct()
                } else emptyList()
                val exitTail = if (exits.isNotEmpty()) " Exits lead to: ${exits.joinToString(", ")}." else ""
                "**OOC — Location:** You are at **${curLoc?.name ?: "Unknown"}** (${formatDayAndTime(state.day, state.minuteOfDay)}).$exitTail"
            }
            isObjective -> {
                val activeQuest = quests.firstOrNull { it.status == "ACTIVE" }
                if (activeQuest == null) {
                    "**OOC — Objective:** No active quest right now."
                } else {
                    val curStep = steps.filter { it.questId == activeQuest.id }.sortedBy { it.idx }
                        .firstOrNull { it.status == "ACTIVE" || it.status == "PENDING" }
                    val deadline = formatDeadlineTimeLeft(state, activeQuest)
                    val dlSuffix = if (deadline.isNotBlank()) " ($deadline)" else ""
                    "**OOC — Objective:** **${activeQuest.title}** — ${curStep?.text ?: "Complete the objective"}$dlSuffix."
                }
            }
            isWhoIsHere -> {
                val hereNpcs = if (curLoc != null) {
                    npcs.filter { it.isPresentAndTalkable() && it.lastSeenLocationId == curLoc.id && it.metState == "MET" }
                } else emptyList()
                if (hereNpcs.isEmpty()) {
                    "**OOC — Present:** No known NPCs are right here with you."
                } else {
                    "**OOC — Present:** " + hereNpcs.joinToString(", ") { "${it.name} (${NoteFormat.attitudeLabel(it.attitude)})" } + "."
                }
            }
            isHpAndGear -> {
                val s = sheet ?: characterDao?.getForCampaign(campaignId)?.let { CharacterSheet.fromJson(it.json) } ?: CharacterSheet()
                val currency = CampaignAliasResolver.getActiveSkin()?.let {
                    if (s.gold == 1) it.currencySingular else it.currencyPlural
                } ?: "gold"
                val weapons = s.attacks.joinToString(", ") { it.name }.ifBlank { "Unarmed" }
                val items = s.inventory.joinToString(", ") { if (it.qty > 1) "${it.name} x${it.qty}" else it.name }.ifBlank { "none" }
                "**OOC — HP & Gear:** **${s.hp}/${s.hpMax} HP**, AC ${s.ac} | Weapons: $weapons | Inventory: $items | Currency: ${s.gold} $currency."
            }
            else -> null
        }
    }

    // =========================================================================
    // PART 4: QUEST STEPS, TRIGGERS, REWARDS, AND DEADLINES
    // =========================================================================

    suspend fun evaluateQuestTriggers(
        campaignId: String,
        visitedLocationId: String? = null,
        metNpcId: String? = null,
        inventoryItems: List<String> = emptyList(),
        foundClueId: String? = null,
        flagKey: String? = null,
        manualStepRosterId: String? = null
    ): QuestTriggerOutcome {
        val state = storyDao.getState(campaignId) ?: return QuestTriggerOutcome()
        if (state.legacyMode) return QuestTriggerOutcome()

        val locations = storyDao.getLocations(campaignId)
        val npcs = storyDao.getNpcs(campaignId)
        val clues = storyDao.getClues(campaignId)
        val quests = storyDao.getQuests(campaignId).toMutableList()
        val allSteps = storyDao.getQuestSteps(campaignId).toMutableList()

        val locIdToCheck = visitedLocationId ?: state.currentLocationId
        val locNameToCheck = locations.firstOrNull { it.id == locIdToCheck }?.name.orEmpty()
        val metNpcsSet = npcs.filter { it.metState == "MET" }.map { it.id }.toMutableSet().apply {
            if (!metNpcId.isNullOrBlank()) add(metNpcId)
        }
        val metNpcNamesLower = npcs.filter { it.id in metNpcsSet }.map { it.name.lowercase() }.toSet()
        val foundClueIds = clues.filter { it.found }.map { it.id }.toMutableSet().apply {
            if (!foundClueId.isNullOrBlank()) add(foundClueId)
        }

        val charRecord = characterDao?.getForCampaign(campaignId)
        var currentSheet = charRecord?.let { CharacterSheet.fromJson(it.json) }
        val invLower = (inventoryItems + (currentSheet?.inventory?.map { it.name }.orEmpty()))
            .map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()

        val completedSteps = mutableListOf<QuestStepEntity>()
        val completedQuests = mutableListOf<QuestEntity>()
        val rewardLines = mutableListOf<String>()
        var totalXp = 0
        var totalGold = 0
        val grantedItems = mutableListOf<ItemEntry>()

        for (qIdx in quests.indices) {
            var q = quests[qIdx]
            if (q.status != "ACTIVE") continue

            val qSteps = allSteps.filter { it.questId == q.id }.sortedBy { it.idx }.toMutableList()
            if (qSteps.isEmpty()) continue

            // Only the lowest non-DONE step (in order) can complete!
            // Keep checking in a loop in case the next step is already satisfied?
            // Wait: Part 4 says "Only the lowest PENDING step can complete. A step triggered out of order does nothing."
            // So we evaluate ONLY the single lowest incomplete step per trigger call!
            val lowestIdx = qSteps.indexOfFirst { it.status == "PENDING" || it.status == "ACTIVE" }
            if (lowestIdx < 0) continue

            val step = qSteps[lowestIdx]
            val stepMatches = when (step.triggerType) {
                "VISIT_LOC", "VISIT_LOCATION" -> {
                    val ref = step.triggerRef.trim()
                    val targetLoc = locations.firstOrNull {
                        it.id == ref || it.rosterId.equals(ref, ignoreCase = true) || it.name.equals(ref, ignoreCase = true)
                    }
                    val targetIds = listOfNotNull(targetLoc?.id, targetLoc?.name, ref).filter { it.isNotBlank() }
                    val reachedLoc = targetIds.any { it == locIdToCheck || it.equals(locNameToCheck, ignoreCase = true) }
                    if (!reachedLoc) {
                        false
                    } else if (!step.carryItem.isNullOrBlank() && lowestIdx > 0) {
                        // Delivery step requires having the carryItem in inventory
                        val carryNorm = step.carryItem.trim().lowercase()
                        invLower.any { it.contains(carryNorm) || carryNorm.contains(it) }
                    } else {
                        true
                    }
                }
                "TALK_NPC", "MEET_NPC" -> {
                    val ref = step.triggerRef.trim()
                    val targetNpc = npcs.firstOrNull {
                        it.id == ref || it.rosterId.equals(ref, ignoreCase = true) || it.name.equals(ref, ignoreCase = true)
                    }
                    val targetNamesAndIds = listOfNotNull(targetNpc?.id, targetNpc?.name, ref).filter { it.isNotBlank() }
                    val npcMatched = if (!metNpcId.isNullOrBlank()) {
                        val justMetNpc = npcs.firstOrNull { it.id == metNpcId }
                        targetNamesAndIds.any { it == metNpcId || (justMetNpc != null && (it.equals(justMetNpc.name, ignoreCase = true) || it.equals(justMetNpc.id, ignoreCase = true))) }
                    } else {
                        targetNamesAndIds.any { it in metNpcsSet || it.lowercase() in metNpcNamesLower }
                    }
                    npcMatched
                }
                "HAVE_ITEM" -> {
                    val ref = step.triggerRef.trim().lowercase()
                    ref.isNotBlank() && invLower.any { it.contains(ref) || ref.contains(it) }
                }
                "CLUE_FOUND" -> {
                    val ref = step.triggerRef.trim()
                    val clueObj = clues.firstOrNull { it.id == ref || it.rosterId.equals(ref, ignoreCase = true) }
                    ref.isNotBlank() && (ref in foundClueIds || (clueObj != null && clueObj.id in foundClueIds))
                }
                "FLAG", "FLAG_SET" -> {
                    val flagMatched = !flagKey.isNullOrBlank() && step.triggerRef.equals(flagKey, ignoreCase = true)
                    val flagInState = if (state.flags.isNotBlank()) {
                        try {
                            val fObj = JSONObject(state.flags)
                            fObj.optBoolean(step.triggerRef, false)
                        } catch (_: Exception) { false }
                    } else false
                    flagMatched || flagInState
                }
                "MANUAL" -> {
                    val explicitManual = !manualStepRosterId.isNullOrBlank() &&
                        step.rosterId.equals(manualStepRosterId, ignoreCase = true)
                    // A manual step also completes when a clue the player just found is the
                    // thing the step asked them to investigate.
                    val clueCompleted = step.text.isNotBlank() && clues.any { c ->
                        c.found && (foundClueId == null || c.id == foundClueId) &&
                            c.title.isNotBlank() && hasWordMatch(step.text.lowercase(), c.title)
                    }
                    explicitManual || clueCompleted
                }
                else -> false
            } || (!manualStepRosterId.isNullOrBlank() && step.rosterId.equals(manualStepRosterId, ignoreCase = true))

            if (stepMatches) {
                val doneStep = step.copy(status = "DONE")
                storyDao.saveQuestStep(doneStep)
                qSteps[lowestIdx] = doneStep
                completedSteps.add(doneStep)

                DndLogger.logTag(
                    "QUEST_STEP_DONE",
                    "campaign='$campaignId' quest='${q.rosterId}' (${q.title}) step='${doneStep.rosterId}' idx=${doneStep.idx} text='${doneStep.text}'"
                )

                // If step 1 of a pickup-and-deliver job completed, add the carryItem to inventory if not present
                val questCarryItem = doneStep.carryItem?.takeIf { it.isNotBlank() }
                    ?: qSteps.mapNotNull { it.carryItem?.takeIf { c -> c.isNotBlank() } }.firstOrNull()

                if (!doneStep.carryItem.isNullOrBlank() && lowestIdx == 0 && currentSheet != null) {
                    val carryName = doneStep.carryItem.trim()
                    if (currentSheet.inventory.none { it.name.equals(carryName, ignoreCase = true) }) {
                        currentSheet = currentSheet.withItemAdded(carryName, 1)
                    }
                } else if (lowestIdx == qSteps.size - 1 && questCarryItem != null && currentSheet != null) {
                    // Delivery (last step) completes -> remove carryItem
                    val carryName = questCarryItem.trim()
                    currentSheet = currentSheet.withoutItem(ItemEntry(carryName, 1))
                }

                // Activate the next step if one exists, otherwise complete the quest!
                val nextStepIdx = qSteps.indexOfFirst { it.status == "PENDING" || it.status == "ACTIVE" }
                if (nextStepIdx >= 0) {
                    val nextStep = qSteps[nextStepIdx].copy(status = "ACTIVE")
                    storyDao.saveQuestStep(nextStep)
                    qSteps[nextStepIdx] = nextStep
                } else {
                    // Last step completed -> mark quest DONE and grant reward once!
                    q = q.copy(status = "DONE")
                    storyDao.saveQuest(q)
                    quests[qIdx] = q
                    completedQuests.add(q)

                    val rewardRes = grantQuestRewardIfNeeded(campaignId, q, currentSheet)
                    if (rewardRes != null) {
                        currentSheet = rewardRes.first
                        rewardLines.add(rewardRes.second)
                        totalXp += q.rewardXp
                        totalGold += q.rewardGold
                        val rewardSkin = loadCampaignSkin(campaignId) ?: CampaignAliasResolver.getActiveSkin()
                        jsonArrayToStrings(q.rewardItems)
                            .filterNot { isCurrencyLikeItem(it, rewardSkin) }
                            .forEach { grantedItems.add(ItemEntry(it, 1)) }
                    }
                    recordQuestOutcome(campaignId, q, completed = true)
                }
            }
        }

        if (currentSheet != null && charRecord != null) {
            characterDao?.save(CharacterEntity(campaignId, currentSheet.toJson().toString(), System.currentTimeMillis()))
        }

        val expired = checkQuestDeadlines(campaignId)

        return QuestTriggerOutcome(
            completedSteps = completedSteps,
            completedQuests = completedQuests,
            expiredQuests = expired,
            rewardChatLines = rewardLines,
            totalXpGranted = totalXp,
            totalGoldGranted = totalGold,
            itemsGranted = grantedItems
        )
    }

    internal suspend fun grantQuestRewardIfNeeded(
        campaignId: String,
        quest: QuestEntity,
        sheetIn: CharacterSheet?
    ): Pair<CharacterSheet?, String>? {
        val freshQuest = storyDao.getQuests(campaignId).firstOrNull { it.id == quest.id } ?: quest
        if (freshQuest.rewardGranted) return null

        val marked = freshQuest.copy(status = "DONE", rewardGranted = true)
        storyDao.saveQuest(marked)

        var sheet = sheetIn ?: characterDao?.getForCampaign(campaignId)?.let { CharacterSheet.fromJson(it.json) }
        val payoutSkin = loadCampaignSkin(campaignId) ?: CampaignAliasResolver.getActiveSkin()
        val itemNames = jsonArrayToStrings(marked.rewardItems)
            .filterNot { isCurrencyLikeItem(it, payoutSkin) }
        var leveledUpTo: Int? = null

        if (sheet != null) {
            if (marked.rewardXp > 0) {
                sheet = sheet.withXpAdded(marked.rewardXp)
                val targetLevel = DndRules.levelForXp(sheet.xp)
                while (sheet!!.level < targetLevel) {
                    sheet = sheet!!.levelUp()
                    leveledUpTo = sheet!!.level
                }
            }
            if (marked.rewardGold > 0) {
                sheet = sheet!!.withGoldChange(marked.rewardGold)
            }
            for (item in itemNames) {
                sheet = sheet!!.withItemAdded(item, 1)
            }
            characterDao?.save(CharacterEntity(campaignId, sheet!!.toJson().toString(), System.currentTimeMillis()))
        }

        val skin = CampaignAliasResolver.getActiveSkin()
        val currencyWord = if (marked.rewardGold == 1) {
            skin?.currencySingular ?: "gold"
        } else {
            skin?.currencyPlural ?: "gold"
        }
        val parts = mutableListOf<String>()
        if (marked.rewardXp > 0) parts.add("+${marked.rewardXp} XP")
        if (marked.rewardGold > 0) parts.add("+${marked.rewardGold} $currencyWord")
        itemNames.forEach { parts.add(it) }
        val rewardDetail = parts.joinToString(", ").ifBlank { "Quest complete" }
        val levelTail = if (leveledUpTo != null) " (Leveled up to Level $leveledUpTo!)" else ""
        val chatLine = "🏆 **Quest Complete: ${marked.title}** — Reward: $rewardDetail$levelTail"

        DndLogger.logTag(
            "REWARD_GRANTED",
            "campaign='$campaignId' quest='${marked.rosterId}' (${marked.title}) xp=${marked.rewardXp} gold=${marked.rewardGold} items=$itemNames levelUp=${leveledUpTo ?: "none"}"
        )
        return sheet to chatLine
    }

    suspend fun checkQuestDeadlines(campaignId: String): List<QuestEntity> {
        val state = storyDao.getState(campaignId) ?: return emptyList()
        if (state.legacyMode) return emptyList()
        val quests = storyDao.getQuests(campaignId)
        val expired = mutableListOf<QuestEntity>()

        for (q in quests) {
            if (q.status != "ACTIVE" && q.status != "OFFERED") continue
            val dlDay = q.deadlineDay ?: continue
            val dlMin = q.deadlineMinute ?: 1439

            val isExpired = if (state.clockUnit == "turns" && dlDay >= 1000) {
                // Turn-based deadline encoded as 1000 + maxTurn
                val maxTurn = dlDay - 1000
                state.clockValue > maxTurn
            } else {
                state.day > dlDay || (state.day == dlDay && state.minuteOfDay > dlMin)
            }

            if (isExpired) {
                val failed = q.copy(status = "FAILED")
                storyDao.saveQuest(failed)
                expired.add(failed)
                recordQuestOutcome(campaignId, failed, completed = false)
                DndLogger.logTag(
                    "QUEST_STEP_DONE",
                    "campaign='$campaignId' quest='${q.rosterId}' (${q.title}) FAILED due to expired deadline (day=${state.day}, min=${state.minuteOfDay}, clock=${state.clockValue})"
                )
            }
        }
        return expired
    }

    // =========================================================================
    // PART 5: SCRIBE ROSTER, VALIDATION, MET_NPC, LOC_VISITED, PROPOSAL CARDS
    // =========================================================================

    suspend fun buildScribeRosterBlock(campaignId: String): String {
        val quests = storyDao.getQuests(campaignId)
        val steps = storyDao.getQuestSteps(campaignId)
        val npcs = storyDao.getNpcs(campaignId)
        val locations = storyDao.getLocations(campaignId)

        return buildString {
            appendLine("ROSTER:")
            if (locations.isNotEmpty()) {
                appendLine("Places: " + locations.joinToString("; ") { "${it.rosterId}=${it.name}" })
            }
            if (npcs.isNotEmpty()) {
                appendLine("NPCs: " + npcs.joinToString("; ") { "${it.rosterId}=${it.name}" })
            }
            if (quests.isNotEmpty()) {
                val stepsByQ = steps.groupBy { it.questId }
                val qParts = quests.map { q ->
                    val sList = stepsByQ[q.id].orEmpty().sortedBy { it.idx }
                        .joinToString(", ") { "${it.rosterId}:${it.text} [${it.status}]" }
                    "${q.rosterId}=${q.title} [${q.status}] ($sList)"
                }
                appendLine("Quests: " + qParts.joinToString("; "))
            }
        }.trim()
    }

    /**
     * Validates scribe output against roster IDs, aliases, and legal transition rules:
     * - ID or name must resolve through aliases to an existing entity.
     * - Quest steps must complete in order; out-of-order jumps are rejected.
     * - Attitude change is clamped to -3..3 per turn (larger raw jumps log a rejection warning or are rejected if invalid).
     * - HP, gold, and item changes are allowed only when the DM reply explicitly states them.
     * - Scribe changes to quest rewards, deadlines, the clock, or time are rejected.
     * - App decides MET (when NPC is in scene at player's location on a scribe-confirmed turn, or player addressed them) and HEARD_OF.
     * - App decides visited (when currentLocationId changes, recording firstVisitedDay). Unmatched location names resolve through aliases and fuzzy matching first ("Spire hallway" -> "Spire"); if still unmatched, keeps the last known location and ignores the invented place.
     * - DM narration never mutates canon through pending proposals; unmatched inventions stay temporary flavor.
     */
    suspend fun validateAndApplyScribeJson(
        campaignId: String,
        rawScribeJson: String,
        playerAction: String,
        dmReply: String,
        turnNumber: Int = 1
    ): ScribeValidationOutcome {
        var state = storyDao.getState(campaignId) ?: StoryStateEntity(campaignId = campaignId)
        if (state.legacyMode) return ScribeValidationOutcome()

        val locations = storyDao.getLocations(campaignId).toMutableList()
        val npcs = storyDao.getNpcs(campaignId).toMutableList()
        val quests = storyDao.getQuests(campaignId).toMutableList()
        val allSteps = storyDao.getQuestSteps(campaignId).toMutableList()

        val rejectedReasons = mutableListOf<String>()
        var appliedCount = 0
        var newlyVisitedLocation: LocationEntity? = null
        val newlyMetNpcs = mutableListOf<NpcEntity>()

        fun reject(reason: String) {
            rejectedReasons.add(reason)
            DndLogger.logTag("SCRIBE_REJECTED", "campaign='$campaignId' $reason")
        }

        val trimmed = rawScribeJson.trim()
        val root: JSONObject = if (trimmed.startsWith("[") || (trimmed.contains("[") && (!trimmed.contains("{") || trimmed.indexOf("[") < trimmed.indexOf("{")))) {
            val arrStr = extractJsonArray(trimmed)
            val arr = arrStr?.let { runCatching { JSONArray(it) }.getOrNull() }
            if (arr != null) {
                val convertedRoot = JSONObject()
                val notesArr = JSONArray()
                val heroObj = JSONObject()
                var sceneObj: JSONObject? = null
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val kind = item.optString("kind").trim().uppercase()
                    val fields = item.optJSONObject("fields") ?: JSONObject()
                    when (kind) {
                        "SCENE" -> {
                            sceneObj = JSONObject()
                            if (fields.has("Location")) sceneObj.put("location", fields.optString("Location"))
                            if (fields.has("Present")) sceneObj.put("present", fields.optString("Present"))
                            if (fields.has("Time")) sceneObj.put("time", fields.optString("Time"))
                            if (fields.has("Situation")) sceneObj.put("situation", fields.optString("Situation"))
                        }
                        "PLAYER", "HERO" -> {
                            if (fields.has("HP change")) {
                                val v = fields.optString("HP change").replace("+", "").trim().toIntOrNull() ?: 0
                                heroObj.put("hp_change", v)
                            }
                            if (fields.has("Currency change")) {
                                val v = fields.optString("Currency change").replace("+", "").trim().toIntOrNull() ?: 0
                                heroObj.put("currency_change", v)
                            } else if (fields.has("Gold change")) {
                                val v = fields.optString("Gold change").replace("+", "").trim().toIntOrNull() ?: 0
                                heroObj.put("currency_change", v)
                            }
                            if (fields.has("Item gained")) {
                                heroObj.put("items_gained", JSONArray().put(fields.optString("Item gained")))
                            }
                        }
                        else -> {
                            val noteEntry = JSONObject()
                            noteEntry.put("kind", kind)
                            if (item.has("id")) noteEntry.put("id", item.optString("id"))
                            if (item.has("name")) noteEntry.put("name", item.optString("name"))
                            for (key in fields.keys()) {
                                val lowerKey = key.lowercase()
                                when {
                                    lowerKey.contains("attitude change") -> {
                                        val delta = fields.optString(key).replace("+", "").trim().toIntOrNull() ?: 0
                                        noteEntry.put("attitude", delta)
                                    }
                                    lowerKey == "attitude" -> {
                                        val v = fields.opt(key)
                                        if (v is Number) noteEntry.put("attitude", v.toInt())
                                        else {
                                            val delta = v.toString().replace("+", "").trim().toIntOrNull() ?: 0
                                            noteEntry.put("attitude", delta)
                                        }
                                    }
                                    lowerKey == "status" -> noteEntry.put("status", fields.optString(key))
                                    lowerKey == "type" -> noteEntry.put("type", fields.optString(key))
                                    lowerKey == "summary" || lowerKey == "notes" -> noteEntry.put("summary", fields.optString(key))
                                    lowerKey == "role" -> noteEntry.put("role", fields.optString(key))
                                    lowerKey == "step_done" -> noteEntry.put("step_done", fields.optInt(key))
                                    else -> noteEntry.put(key, fields.opt(key))
                                }
                            }
                            notesArr.put(noteEntry)
                        }
                    }
                }
                if (sceneObj != null) convertedRoot.put("scene", sceneObj)
                if (heroObj.length() > 0) convertedRoot.put("hero", heroObj)
                if (notesArr.length() > 0) convertedRoot.put("notes", notesArr)
                convertedRoot
            } else {
                val jsonStr = extractJsonObject(rawScribeJson) ?: return ScribeValidationOutcome()
                runCatching { JSONObject(jsonStr) }.getOrNull() ?: return ScribeValidationOutcome()
            }
        } else {
            val jsonStr = extractJsonObject(rawScribeJson) ?: return ScribeValidationOutcome()
            runCatching { JSONObject(jsonStr) }.getOrNull() ?: return ScribeValidationOutcome()
        }

        // 1. Reject any direct top-level scribe attempts to alter clock, time, rewards, or deadlines
        for (forbiddenTopKey in listOf("clock", "world_clock", "time_advance", "rewards", "deadline", "deadlines")) {
            if (root.has(forbiddenTopKey)) {
                reject("Scribe tried to modify '$forbiddenTopKey' (app owns time, clock, rewards, and deadlines)")
            }
        }

        // 2. Scene Location & Present NPCs (App decides LOC_VISITED and MET_NPC)
        val sceneObj = root.optJSONObject("scene")
        if (sceneObj != null) {
            if (sceneObj.has("time") || sceneObj.has("clock")) {
                reject("Rejected scribe scene.time/clock modification (app owns time and clock)")
            }
            val locRaw = sceneObj.optString("location").trim()
            if (locRaw.isNotBlank() && locRaw.lowercase() !in setOf("same", "unchanged", "none", "here")) {
                val matchedLoc = resolveLocationFuzzy(locRaw, locations)
                if (matchedLoc != null) {
                    if (matchedLoc.id != state.currentLocationId) {
                        val prevLocId = state.currentLocationId
                        val firstVisit = !matchedLoc.visited
                        val updatedLoc = if (firstVisit) {
                            matchedLoc.copy(visited = true, firstVisitedDay = state.day)
                        } else matchedLoc
                        if (firstVisit) {
                            storyDao.saveLocation(updatedLoc)
                            val idx = locations.indexOfFirst { it.id == updatedLoc.id }
                            if (idx >= 0) locations[idx] = updatedLoc
                        }
                        movePlayerTo(campaignId, updatedLoc.id)
                        state = storyDao.getState(campaignId) ?: state.copy(currentLocationId = updatedLoc.id)
                        newlyVisitedLocation = updatedLoc
                        DndLogger.logTag(
                            "LOC_VISITED",
                            "campaign='$campaignId' id='${updatedLoc.rosterId}' name='${updatedLoc.name}' firstVisit=$firstVisit day=${state.day} from='$prevLocId'"
                        )
                        appliedCount++
                    }
                } else {
                    // Unmatched location name: keep last known location; DM narration stays flavor.
                    reject("Ignored unmatched scene location '$locRaw' (keeping last known location)")
                }
            }

            // Present NPCs at current location -> MET
            val presentArr = sceneObj.optJSONArray("present")
            val presentNames = mutableListOf<String>()
            if (presentArr != null) {
                for (i in 0 until presentArr.length()) {
                    presentNames.addAll(DndJournal.splitPresentNpcs(presentArr.optString(i)))
                }
            } else {
                val presentStr = sceneObj.optString("present")
                presentNames.addAll(DndJournal.splitPresentNpcs(presentStr))
            }

            for (rawNpcName in presentNames) {
                val cleanNpc = rawNpcName.split("(", " - ", " – ", ":").first().trim()
                if (cleanNpc.isBlank() || cleanNpc.equals("Player", ignoreCase = true) || cleanNpc.equals("none", ignoreCase = true)) continue
                val matchedNpc = matchNpcByIdOrAlias(null, cleanNpc, npcs)
                if (matchedNpc != null) {
                    val npcActualLoc = matchedNpc.lastSeenLocationId.ifBlank { matchedNpc.homeLocationId }
                    if (npcActualLoc.isNotBlank() && npcActualLoc != state.currentLocationId) {
                        // App-side anti-teleport guard: Scribe/LLM cannot teleport an NPC from another location.
                        reject("Blocked NPC teleport: '${matchedNpc.name}' is at '$npcActualLoc', not '${state.currentLocationId}'")
                        if (matchedNpc.metState == "UNKNOWN") {
                            val heardNpc = matchedNpc.copy(metState = "HEARD_OF")
                            storyDao.saveNpc(heardNpc)
                            val nIdx = npcs.indexOfFirst { it.id == heardNpc.id }
                            if (nIdx >= 0) npcs[nIdx] = heardNpc
                        }
                        continue
                    }
                    val wasMet = matchedNpc.metState == "MET"
                    val updatedNpc = matchedNpc.copy(
                        metState = "MET",
                        lastSeenLocationId = npcActualLoc.ifBlank { state.currentLocationId },
                        lastSeenDay = state.day
                    )
                    storyDao.saveNpc(updatedNpc)
                    val nIdx = npcs.indexOfFirst { it.id == updatedNpc.id }
                    if (nIdx >= 0) npcs[nIdx] = updatedNpc
                    if (!wasMet) {
                        newlyMetNpcs.add(updatedNpc)
                        DndLogger.logTag(
                            "MET_NPC",
                            "campaign='$campaignId' id='${updatedNpc.rosterId}' name='${updatedNpc.name}' reason='present in scene at ${state.currentLocationId}' day=${state.day}"
                        )
                    }
                    appliedCount++
                }
            }
        }

        // Also check if the player directly addressed a known NPC who is ACTUALLY at the current location
        for (nIdx in npcs.indices) {
            val npc = npcs[nIdx]
            val npcActualLoc = npc.lastSeenLocationId.ifBlank { npc.homeLocationId }
            val isHere = npcActualLoc == state.currentLocationId
            if (isHere && npc.metState != "MET" && playerAction.contains(npc.name, ignoreCase = true)) {
                val updatedNpc = npc.copy(
                    metState = "MET",
                    lastSeenLocationId = npcActualLoc,
                    lastSeenDay = state.day
                )
                storyDao.saveNpc(updatedNpc)
                npcs[nIdx] = updatedNpc
                newlyMetNpcs.add(updatedNpc)
                DndLogger.logTag(
                    "MET_NPC",
                    "campaign='$campaignId' id='${updatedNpc.rosterId}' name='${updatedNpc.name}' reason='addressed by player at ${state.currentLocationId}' day=${state.day}"
                )
            } else if (npc.metState == "UNKNOWN" && (dmReply.contains(npc.name, ignoreCase = true) || playerAction.contains(npc.name, ignoreCase = true))) {
                val updatedNpc = npc.copy(metState = "HEARD_OF")
                storyDao.saveNpc(updatedNpc)
                npcs[nIdx] = updatedNpc
            }
        }

        // 3. Validate Hero / Character changes (HP, gold, items only when DM reply states them)
        var updatedSheet: CharacterSheet? = null
        val heroObj = root.optJSONObject("hero")
        if (heroObj != null) {
            val charRec = characterDao?.getForCampaign(campaignId)
            var sheet = charRec?.let { CharacterSheet.fromJson(it.json) }
            if (sheet != null) {
                var sheetChanged = false
                if (heroObj.has("hp_change")) {
                    val hpDelta = heroObj.optInt("hp_change", 0)
                    if (hpDelta != 0) {
                        val combatActiveNow = runCatching {
                            JSONObject(state.flags).optJSONObject("combatState")?.optBoolean("active", false) == true
                        }.getOrDefault(false)
                        if (combatActiveNow) {
                            reject("Rejected hero hp_change=$hpDelta during active combat (combat engine owns HP)")
                        } else {
                            val dmMentionsHpOrDamage = Regex("\\b(damage|hit|hurt|wound|heal|recover|restore|harm|scrape|bleed|burn|strike|\\d+\\s*hp)\\b", RegexOption.IGNORE_CASE)
                                .containsMatchIn(dmReply)
                            if (dmMentionsHpOrDamage) {
                                val maxLoss = maxOf(4, sheet.hpMax / 2)
                                val clampedHp = hpDelta.coerceIn(-maxLoss, sheet.hpMax)
                                if (clampedHp != hpDelta) {
                                    reject("Clamped out-of-bounds scribe hp_change=$hpDelta to $clampedHp")
                                }
                                sheet = sheet.withHpChange(clampedHp)
                                sheetChanged = true
                                appliedCount++
                            } else {
                                reject("Rejected hero hp_change=$hpDelta because DM reply did not state damage or healing")
                            }
                        }
                    }
                }
                val hasCurrencyChange = heroObj.has("currency_change") || heroObj.has("gold_change")
                if (hasCurrencyChange) {
                    val goldDelta = if (heroObj.has("currency_change")) {
                        heroObj.optInt("currency_change", 0)
                    } else {
                        heroObj.optInt("gold_change", 0)
                    }
                    if (goldDelta != 0) {
                        val currencySingular = Regex.escape(CampaignAliasResolver.getActiveSkin()?.currencySingular ?: "gold")
                        val currencyPlural = Regex.escape(CampaignAliasResolver.getActiveSkin()?.currencyPlural ?: "gold")
                        val goldRegex = Regex("\\b(gold|coins?|currency|pay|pays|paid|paying|$currencySingular|$currencyPlural)\\b", RegexOption.IGNORE_CASE)
                        if (goldRegex.containsMatchIn(dmReply)) {
                            val clampedGold = goldDelta.coerceIn(-500, 500)
                            if (clampedGold != goldDelta) {
                                reject("Clamped out-of-bounds scribe currency_change=$goldDelta to $clampedGold")
                            }
                            sheet = sheet!!.withGoldChange(clampedGold)
                            sheetChanged = true
                            appliedCount++
                        } else {
                            reject("Rejected hero currency_change=$goldDelta because DM reply did not state currency change")
                        }
                    }
                }
                val itemsGained = heroObj.optJSONArray("items_gained")
                if (itemsGained != null) {
                    for (i in 0 until itemsGained.length()) {
                        val item = itemsGained.optString(i).trim()
                        if (item.isNotBlank()) {
                            val itemWords = item.lowercase().split(" ").filter { it.length >= 3 }
                            val mentioned = dmReply.contains(item, ignoreCase = true) ||
                                (itemWords.isNotEmpty() && itemWords.all { dmReply.lowercase().contains(it) })
                            if (mentioned) {
                                sheet = sheet!!.withItemAdded(item, 1)
                                sheetChanged = true
                                appliedCount++
                            } else {
                                reject("Rejected item_gained '$item' because DM reply did not mention it")
                            }
                        }
                    }
                }
                val itemsLost = heroObj.optJSONArray("items_lost")
                if (itemsLost != null) {
                    for (i in 0 until itemsLost.length()) {
                        val item = itemsLost.optString(i).trim()
                        if (item.isNotBlank()) {
                            val itemWords = item.lowercase().split(" ").filter { it.length >= 3 }
                            val mentioned = dmReply.contains(item, ignoreCase = true) ||
                                (itemWords.isNotEmpty() && itemWords.all { dmReply.lowercase().contains(it) })
                            if (mentioned) {
                                val parsed = CharacterSheet.parseItem(item) ?: ItemEntry(item, 1)
                                val before = sheet!!
                                sheet = before.withoutItem(parsed)
                                if (sheet != before) {
                                    sheetChanged = true
                                    appliedCount++
                                }
                            } else {
                                reject("Rejected items_lost '$item' because DM reply did not mention it")
                            }
                        }
                    }
                }
                val allowedConditions = setOf(
                    "blinded", "charmed", "deafened", "exhaustion", "frightened", "grappled",
                    "incapacitated", "invisible", "paralyzed", "petrified", "poisoned",
                    "prone", "restrained", "stunned", "unconscious", "bloodied", "bleeding"
                )
                val condsAdded = heroObj.optJSONArray("conditions_added")
                if (condsAdded != null) {
                    for (i in 0 until condsAdded.length()) {
                        val cond = condsAdded.optString(i).trim().lowercase()
                        if (cond.isNotBlank()) {
                            if (cond in allowedConditions) {
                                sheet = sheet!!.withCondition(cond)
                                sheetChanged = true
                                appliedCount++
                            } else {
                                reject("Rejected unknown condition '$cond'")
                            }
                        }
                    }
                }
                val condsRemoved = heroObj.optJSONArray("conditions_removed")
                if (condsRemoved != null) {
                    for (i in 0 until condsRemoved.length()) {
                        val cond = condsRemoved.optString(i).trim().lowercase()
                        if (cond.isNotBlank()) {
                            val before = sheet!!
                            sheet = before.withoutCondition(cond)
                            if (sheet != before) {
                                sheetChanged = true
                                appliedCount++
                            }
                        }
                    }
                }
                val slotsUsedArr = heroObj.optJSONArray("spell_slots_used")
                if (slotsUsedArr != null) {
                    for (i in 0 until slotsUsedArr.length()) {
                        val slotLevel = slotsUsedArr.optInt(i, -1).takeIf { it in 1..9 }
                            ?: Regex("\\d+").find(slotsUsedArr.optString(i))?.value?.toIntOrNull()
                        if (slotLevel != null && slotLevel in 1..9) {
                            val before = sheet!!
                            sheet = before.useSlot(slotLevel)
                            if (sheet != before) {
                                sheetChanged = true
                                appliedCount++
                            }
                        } else {
                            reject("Rejected invalid spell_slots_used entry '${slotsUsedArr.optString(i)}'")
                        }
                    }
                }
                if (sheetChanged && sheet != null) {
                    characterDao?.save(CharacterEntity(campaignId, sheet.toJson().toString(), System.currentTimeMillis()))
                    updatedSheet = sheet
                }
            }
        }

        // 3b. Step 3(e): Validate & apply Scribe-proposed narrative location_events
        if (root.has("clues") || root.has("clue_status") || root.has("clue_updates")) {
            reject("Blocked Scribe clue status modification: clue status is strictly app-owned")
        }
        val locEventsArr = root.optJSONArray("location_events")
        if (locEventsArr != null) {
            val savedLocEvents = applyScribeLocationEventsArray(
                campaignId = campaignId,
                eventsArr = locEventsArr,
                locations = locations,
                state = state,
                turnNumber = turnNumber,
                onReject = ::reject
            )
            appliedCount += savedLocEvents.size
        }

        // 4. Validate Notes / Roster Entity Updates & Proposals
        val notesArr = root.optJSONArray("notes")
        if (notesArr != null) {
            for (i in 0 until notesArr.length()) {
                val noteObj = notesArr.optJSONObject(i) ?: continue
                val kind = noteObj.optString("kind").trim().uppercase()
                val rawId = noteObj.optString("id").trim()
                val rawName = noteObj.optString("name").trim()

                // Reject forbidden fields inside note updates
                var hadForbidden = false
                if (noteObj.has("reward") || noteObj.has("rewards") || noteObj.has("rewardXp") || noteObj.has("rewardGold")) {
                    reject("Rejected scribe reward modification on '${rawId.ifBlank { rawName }}' (app owns rewards)")
                    hadForbidden = true
                }
                if (noteObj.has("deadline") || noteObj.has("deadlineDay")) {
                    reject("Rejected scribe deadline modification on '${rawId.ifBlank { rawName }}' (app owns deadlines)")
                    hadForbidden = true
                }
                if (noteObj.has("clock") || noteObj.has("time")) {
                    reject("Rejected scribe clock/time modification on '${rawId.ifBlank { rawName }}' (app owns clock and time)")
                    hadForbidden = true
                }
                if (hadForbidden) continue

                if (kind == "PROPOSE") {
                    val propType = noteObj.optString("type").trim().uppercase().ifBlank { "NPC" }
                    reject("Ignored PROPOSE '$rawName' ($propType): pending proposals are disabled; DM narration does not mutate canon")
                    continue
                }

                // Check if rawId is an invented/unknown roster ID
                if (rawId.isNotBlank() && !isValidRosterId(rawId, locations, npcs, quests, allSteps)) {
                    reject("Rejected unknown or invented roster id '$rawId' for '${rawName.ifBlank { kind }}'")
                    continue
                }

                when (kind) {
                    "NPC" -> {
                        val npc = matchNpcByIdOrAlias(rawId, rawName, npcs)
                        if (npc == null) {
                            if (rawId.isNotBlank()) {
                                reject("Rejected NPC update with unknown id '$rawId'")
                            } else {
                                reject("Rejected unmatched NPC '$rawName' (not in campaign roster)")
                            }
                            continue
                        }
                        var updatedNpc = npc
                        val statusStr = noteObj.optString("status").trim().uppercase()
                        if (statusStr in setOf("ALIVE", "DEAD", "MISSING", "DETAINED")) {
                            updatedNpc = updatedNpc.copy(status = statusStr)
                        }
                        if (updatedNpc != npc) {
                            storyDao.saveNpc(updatedNpc)
                        }
                        if (noteObj.has("attitude")) {
                            val rawDelta = noteObj.optInt("attitude", 0)
                            if (rawDelta < -3 || rawDelta > 3) {
                                reject("Rejected out-of-bounds attitude change ($rawDelta) for NPC '${npc.rosterId}' (${npc.name}); clamped to -3..3")
                            }
                            val clampedDelta = rawDelta.coerceIn(-3, 3)
                            val stFlagsNow = runCatching { JSONObject(storyDao.getState(campaignId)?.flags.orEmpty()) }.getOrDefault(JSONObject())
                            val ledgerTouched = NestedFlagsCodec.getLastTurnLedgerNpcIds(stFlagsNow)
                            if (clampedDelta != 0 && npc.id !in ledgerTouched) {
                                recordConsequenceEvent(
                                    campaignId = campaignId,
                                    spec = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceSpec(
                                        type = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.SOCIAL_SHIFT,
                                        summary = "${npc.name}'s attitude shifted (${if (clampedDelta > 0) "+$clampedDelta" else "$clampedDelta"}).",
                                        targetNpcId = npc.id,
                                        explicitTargetAttitudeDelta = clampedDelta,
                                        source = "SCRIBE",
                                        allowWitnesses = false,
                                        countAsFriction = clampedDelta <= -2
                                    )
                                )
                                updatedNpc = storyDao.getNpcs(campaignId).firstOrNull { it.id == npc.id } ?: updatedNpc
                            }
                        }
                        val idx = npcs.indexOfFirst { it.id == updatedNpc.id }
                        if (idx >= 0) npcs[idx] = updatedNpc
                        appliedCount++
                    }
                    "QUEST", "QUEST_STEP" -> {
                        // Check if rawId refers to a quest step like Q1.2
                        if (rawId.contains(".")) {
                            val step = allSteps.firstOrNull { it.rosterId.equals(rawId, ignoreCase = true) }
                            if (step == null) {
                                reject("Rejected unknown quest step id '$rawId'")
                                continue
                            }
                            val qSteps = allSteps.filter { it.questId == step.questId }.sortedBy { it.idx }
                            val lowestPending = qSteps.firstOrNull { it.status == "PENDING" || it.status == "ACTIVE" }
                            if (lowestPending == null || lowestPending.id != step.id) {
                                reject("Rejected illegal out-of-order quest step jump to '${step.rosterId}' (expected '${lowestPending?.rosterId ?: "none"}')")
                                continue
                            }
                            evaluateQuestTriggers(campaignId, manualStepRosterId = step.rosterId)
                            appliedCount++
                        } else {
                            val quest = quests.firstOrNull {
                                (rawId.isNotBlank() && it.rosterId.equals(rawId, ignoreCase = true)) ||
                                    (rawName.isNotBlank() && it.title.equals(rawName, ignoreCase = true))
                            }
                            if (quest == null) {
                                if (rawId.isNotBlank()) {
                                    reject("Rejected unknown quest id '$rawId'")
                                } else {
                                    reject("Rejected unmatched quest '$rawName'")
                                }
                                continue
                            }
                            // Check if scribe tried to jump to a specific step index
                            val stepIdx = noteObj.optInt("step_done", -1)
                            if (stepIdx > 0) {
                                val qSteps = allSteps.filter { it.questId == quest.id }.sortedBy { it.idx }
                                val lowestPending = qSteps.firstOrNull { it.status == "PENDING" || it.status == "ACTIVE" }
                                if (lowestPending == null || lowestPending.idx != stepIdx) {
                                    reject("Rejected illegal step jump to step $stepIdx on quest '${quest.rosterId}' (expected step ${lowestPending?.idx ?: -1})")
                                    continue
                                }
                                evaluateQuestTriggers(campaignId, manualStepRosterId = lowestPending.rosterId)
                            }
                            appliedCount++
                        }
                    }
                    "LOCATION", "PLACE" -> {
                        val loc = if (rawId.isNotBlank()) {
                            locations.firstOrNull { it.rosterId.equals(rawId, ignoreCase = true) }
                        } else {
                            resolveLocationFuzzy(rawName, locations)
                        }
                        if (loc == null) {
                            if (rawId.isNotBlank()) {
                                reject("Rejected unknown location id '$rawId'")
                            } else if (rawName.isNotBlank()) {
                                reject("Rejected unmatched location '$rawName'")
                            }
                            continue
                        }
                        appliedCount++
                    }
                    "LINK" -> {
                        val rawFrom = noteObj.optString("From").ifBlank { noteObj.optString("from") }.trim()
                        val rawRel = noteObj.optString("Relation").ifBlank { noteObj.optString("relation") }.trim().lowercase()
                        val rawTo = noteObj.optString("To").ifBlank { noteObj.optString("to") }.trim()
                        if (rawRel !in DndConfig.ALLOWED_RELATIONS) {
                            reject("Rejected LINK with disallowed relation '$rawRel'")
                            continue
                        }
                        val factions = storyDao.getFactions(campaignId)
                        fun resolveStrictEntityName(ref: String): String? {
                            if (ref.isBlank()) return null
                            if (ref.equals("Player", ignoreCase = true) || ref.equals("Hero", ignoreCase = true)) return "Player"
                            npcs.firstOrNull { it.rosterId.equals(ref, ignoreCase = true) || it.name.equals(ref, ignoreCase = true) }?.let { return it.name }
                            locations.firstOrNull { it.rosterId.equals(ref, ignoreCase = true) || it.name.equals(ref, ignoreCase = true) }?.let { return it.name }
                            factions.firstOrNull { it.name.equals(ref, ignoreCase = true) }?.let { return it.name }
                            return null
                        }
                        val resolvedFrom = resolveStrictEntityName(rawFrom)
                        val resolvedTo = resolveStrictEntityName(rawTo)
                        if (resolvedFrom == null || resolvedTo == null || resolvedFrom.equals(resolvedTo, ignoreCase = true)) {
                            reject("Rejected LINK '$rawFrom' -[$rawRel]-> '$rawTo' (unresolved or self-referential entity)")
                            continue
                        }
                        val isSecret = rawRel == "secretly_serves" || noteObj.optBoolean("secret", false)
                        recordRelation(campaignId, resolvedFrom, rawRel, resolvedTo, secret = isSecret)
                        appliedCount++
                    }
                }
            }
        }

        // Evaluate automatic quest triggers for current location / met NPCs / inventory
        val triggerOutcome = evaluateQuestTriggers(
            campaignId = campaignId,
            visitedLocationId = newlyVisitedLocation?.id ?: state.currentLocationId,
            metNpcId = newlyMetNpcs.firstOrNull()?.id
        )

        return ScribeValidationOutcome(
            appliedCount = appliedCount,
            rejectedReasons = rejectedReasons,
            newlyVisitedLocation = newlyVisitedLocation,
            newlyMetNpcs = newlyMetNpcs,
            triggerOutcome = triggerOutcome,
            updatedSheet = updatedSheet
        )
    }

    suspend fun addLocation(campaignId: String, name: String, parentLocationId: String, region: String = ""): LocationEntity? {
        val existing = storyDao.getLocations(campaignId)
        val parent = existing.firstOrNull { it.id == parentLocationId || it.name.equals(parentLocationId, ignoreCase = true) } ?: existing.firstOrNull() ?: return null
        val newRosterId = nextRosterId("P", existing.map { it.rosterId })
        val newLoc = LocationEntity(
            id = "${campaignId}_$newRosterId",
            campaignId = campaignId,
            rosterId = newRosterId,
            name = name.trim(),
            region = region.ifBlank { "Discovered near ${parent.name}" },
            visited = true,
            autoCreated = true
        )
        storyDao.saveLocation(newLoc)
        val edges = storyDao.getEdges(campaignId)
        val edgeRoster = nextRosterId("E", edges.map { it.id.substringAfterLast("_") })
        storyDao.saveEdge(
            LocationEdgeEntity(
                id = "${campaignId}_$edgeRoster",
                campaignId = campaignId,
                fromId = parent.id,
                toId = newLoc.id,
                travelMinutes = 10
            )
        )
        return newLoc
    }

    suspend fun addNpc(campaignId: String, name: String, homeLocationId: String, attitude: Int = 0): NpcEntity? {
        val existing = storyDao.getNpcs(campaignId)
        val newRosterId = nextRosterId("N", existing.map { it.rosterId })
        val newNpc = NpcEntity(
            id = "${campaignId}_$newRosterId",
            campaignId = campaignId,
            rosterId = newRosterId,
            name = name.trim(),
            homeLocationId = homeLocationId,
            lastSeenLocationId = homeLocationId,
            status = "ALIVE",
            attitude = attitude,
            metState = "MET"
        )
        storyDao.saveNpc(newNpc)
        return newNpc
    }

    suspend fun updateNpcAttitude(campaignId: String, npcName: String, attitudeDelta: Int): Pair<Int, Int>? {
        val npcs = storyDao.getNpcs(campaignId)
        val npc = npcs.firstOrNull { it.name.equals(npcName, ignoreCase = true) } ?: return null
        val oldAtt = npc.attitude
        if (attitudeDelta != 0) {
            recordConsequenceEvent(
                campaignId = campaignId,
                spec = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceSpec(
                    type = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.SOCIAL_SHIFT,
                    summary = "${npc.name}'s attitude shifted (${if (attitudeDelta > 0) "+$attitudeDelta" else "$attitudeDelta"}).",
                    targetNpcId = npc.id,
                    explicitTargetAttitudeDelta = attitudeDelta,
                    allowWitnesses = false,
                    countAsFriction = attitudeDelta <= -2
                )
            )
        }
        val newAtt = storyDao.getNpcs(campaignId).firstOrNull { it.id == npc.id }?.attitude ?: oldAtt
        return oldAtt to newAtt
    }

    /**
     * Applies table-owned fields that were edited by hand in the KB editor (Attitude, Status,
     * Met, Visited) directly to the tables, then mirrors tables -> notes as usual. The mirror stays
     * strictly one-way, so a stale note can never revert the database.
     */
    suspend fun syncManualNoteToTables(campaignId: String, noteId: String) {
        val state = storyDao.getState(campaignId) ?: return
        if (state.legacyMode) return
        val (kbId, _) = resolveKbIdAndEntries(campaignId)
        val note = kbDao.getById(noteId, kbId) ?: return
        val data = KbNotes.getOrUpgradeData(note)

        val npcs = storyDao.getNpcs(campaignId)
        val npc = npcs.firstOrNull { it.kbEntryId == note.id }
            ?: npcs.firstOrNull { it.name.equals(note.title.trim(), ignoreCase = true) }
        if (npc != null) {
            var updated = npc
            val attRaw = data.fields["Attitude"]
            val att = when (attRaw) {
                is Int -> attRaw
                is String -> NoteFormat.attitudeScore(attRaw)
                else -> npc.attitude
            }.coerceIn(-10, 10)
            val attDelta = att - npc.attitude
            val statusRaw = data.fields["Status"]?.toString()?.trim()?.lowercase().orEmpty()
            val status = when {
                statusRaw.contains("dead") || statusRaw.contains("killed") || statusRaw.contains("deceased") -> "DEAD"
                statusRaw.contains("missing") || statusRaw.contains("gone") -> "MISSING"
                statusRaw.contains("detained") || statusRaw.contains("arrested") || statusRaw.contains("captured") -> "DETAINED"
                statusRaw.isBlank() -> npc.status
                else -> "ALIVE"
            }
            if (status != npc.status) updated = updated.copy(status = status)
            if (data.fields["Met"]?.toString()?.trim()?.lowercase() == "yes" && npc.metState != "MET") {
                updated = updated.copy(metState = "MET")
            }
            if (updated != npc) {
                storyDao.saveNpc(updated)
                DndLogger.logTag("STORY_SYNC", "campaign='$campaignId' manual note edit applied to npc='${npc.name}'")
            }
            if (attDelta != 0) {
                recordConsequenceEvent(
                    campaignId = campaignId,
                    spec = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceSpec(
                        type = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.SOCIAL_SHIFT,
                        summary = "Manual journal update adjusted ${npc.name}'s attitude.",
                        targetNpcId = npc.id,
                        explicitTargetAttitudeDelta = attDelta,
                        source = "USER",
                        allowWitnesses = false,
                        countAsFriction = false
                    )
                )
            }
        }

        val locations = storyDao.getLocations(campaignId)
        val loc = locations.firstOrNull { it.kbEntryId == note.id }
            ?: locations.firstOrNull { WorldMap.normalize(it.name) == WorldMap.normalize(note.title) }
        if (loc != null) {
            val visitedRaw = data.fields[WorldMap.VISITED]?.toString()?.trim()?.lowercase().orEmpty()
            val visited = when {
                visitedRaw.startsWith("yes") -> true
                visitedRaw.startsWith("no") -> false
                else -> loc.visited
            }
            if (visited != loc.visited) {
                storyDao.saveLocation(
                    loc.copy(
                        visited = visited,
                        firstVisitedDay = if (visited && loc.firstVisitedDay == 0) state.day else loc.firstVisitedDay
                    )
                )
                DndLogger.logTag("STORY_SYNC", "campaign='$campaignId' manual note edit applied to location='${loc.name}' visited=$visited")
            }
        }

    }

    suspend fun addClue(campaignId: String, title: String, text: String, locationId: String, pointsTo: String): ClueEntity? {
        val existing = storyDao.getClues(campaignId)
        val newRosterId = nextRosterId("C", existing.map { it.rosterId })
        val newClue = ClueEntity(
            id = "${campaignId}_$newRosterId",
            campaignId = campaignId,
            rosterId = newRosterId,
            title = title.trim(),
            text = text.trim(),
            locationId = locationId,
            pointsTo = pointsTo,
            status = "HIDDEN"
        )
        storyDao.saveClue(newClue)
        return newClue
    }

    // =========================================================================
    // PART 6: UNIFIED WORLD CLOCK
    // =========================================================================

    /**
     * Advances the unified world clock in [story_state] by [ticks] (in the campaign's clockUnit:
     * "turns" for escape/siege or "days" for open-world).
     *
     * Returns Triple(stageAdvanced, triggeredStageDetail, waveEnemiesOrNull).
     * - When an escape/threat clock stage advances, triggers a wave using the skin's enemy names!
     * - When an open-world clock stage advances, stores a player-safe rumor line in StoryState flags for StoryBlock!
     * - Never exposes DM-only stage details before that stage triggers!
     */
    suspend fun tickWorldClock(
        campaignId: String,
        ticks: Int = 1
    ): Triple<Boolean, String?, String?> {
        var stageAdvanced = false
        var oldVal = 0
        var newVal = 0
        var newStageIdx = 0
        var rawCurrentStage = ""
        var safeStageLabel = ""
        var clockUnit = "none"
        var clockMax = 0
        var triggeredDetail: String? = null
        var waveEnemies: String? = null
        var skipped = false

        val updated = updateStateFlags(campaignId) { state, flagsObj ->
            if (state.legacyMode || state.clockUnit == "none" || state.clockUnit == "per-job deadlines" || ticks <= 0) {
                skipped = true
                return@updateStateFlags state
            }
            clockUnit = state.clockUnit
            clockMax = state.clockMax
            val stagesArr = flagsObj.optJSONArray("stages") ?: JSONArray()
            val stages = (0 until stagesArr.length()).map { stagesArr.optString(it) }.filter { it.isNotBlank() }
            val turnsPerStage = if (state.clockUnit == "turns") {
                flagsObj.optInt("turnsPerStage", 3).coerceAtLeast(1)
            } else {
                1
            }

            oldVal = state.clockValue
            val maxCap = if (state.clockMax > 0) state.clockMax else Int.MAX_VALUE
            newVal = (oldVal + ticks).coerceIn(0, maxCap)
            val maxIdx = (stages.size - 1).coerceAtLeast(0)
            val oldStageIdx = if (stages.isNotEmpty()) (oldVal / turnsPerStage).coerceIn(0, maxIdx) else 0
            newStageIdx = if (stages.isNotEmpty()) (newVal / turnsPerStage).coerceIn(0, maxIdx) else 0
            stageAdvanced = stages.isNotEmpty() && newStageIdx > oldStageIdx

            rawCurrentStage = stages.getOrElse(newStageIdx) { state.worldStage }
            safeStageLabel = sanitizePlayerSafeStageLabel(rawCurrentStage)

            if (stageAdvanced) {
                triggeredDetail = rawCurrentStage.replace("[WAVE]", "").trim()
                val knobs = CampaignAliasResolver.getActiveKnobs()
                val isThreatClock = knobs.drive == "threat clock" || state.clockUnit == "turns" || rawCurrentStage.contains("[WAVE]", ignoreCase = true)
                if (isThreatClock) {
                    val defaultMinion = CampaignAliasResolver.defaultMinionName()
                    val rawWaveEnemy = flagsObj.optString("waveEnemy").trim()
                    waveEnemies = if (rawWaveEnemy.isNotBlank() && !rawWaveEnemy.contains("zombie", ignoreCase = true)) {
                        rawWaveEnemy
                    } else {
                        "$defaultMinion x2"
                    }
                } else {
                    // Open-world stage advance adds a rumor line to StoryBlock
                    flagsObj.put("activeRumor", triggeredDetail)
                }
            }

            state.copy(
                clockValue = newVal,
                worldStage = safeStageLabel
            )
        }
        if (updated == null || skipped) return Triple(false, null, null)

        DndLogger.logTag(
            "TIME_ADVANCE",
            "campaign='$campaignId' clockUnit='$clockUnit' ticks=+$ticks from=$oldVal to=$newVal max=$clockMax stageAdvanced=$stageAdvanced stage='$safeStageLabel'"
        )
        if (stageAdvanced) {
            DndLogger.logTag(
                "CLOCK_STAGE",
                "campaign='$campaignId' stageAdvanced=true index=$newStageIdx stage='$safeStageLabel' waveEnemies=${waveEnemies ?: "none"}"
            )
        }

        return Triple(stageAdvanced, triggeredDetail, waveEnemies)
    }

    /**
     * Player-safe clock indicator for the journal or character sheet when drive == "threat clock".
     * Never exposes DM-only stage details of future stages.
     */
    suspend fun getPlayerSafeClockIndicator(campaignId: String): String? {
        val state = storyDao.getState(campaignId) ?: return null
        val knobs = CampaignAliasResolver.getActiveKnobs()
        if (knobs.drive != "threat clock" && state.clockUnit != "turns") return null
        if (state.clockMax <= 0) return null
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrNull()
        val stagesArr = flagsObj?.optJSONArray("stages")
        val totalStages = (stagesArr?.length() ?: (state.clockMax / 3).coerceAtLeast(1)).coerceAtLeast(1)
        val turnsPerStage = if (state.clockUnit == "turns") {
            (flagsObj?.optInt("turnsPerStage", 3) ?: 3).coerceAtLeast(1)
        } else 1
        val stageNum = ((state.clockValue / turnsPerStage) + 1).coerceIn(1, totalStages)
        val stageLabel = state.worldStage.ifBlank { "Stage $stageNum" }
        return "Stage $stageNum of $totalStages — $stageLabel"
    }

    // =========================================================================
    // HELPERS
    // =========================================================================

    fun resolveLocationFuzzy(query: String, locations: List<LocationEntity>): LocationEntity? {
        val clean = query.trim()
        if (clean.isBlank()) return null
        val normQuery = WorldMap.normalize(clean)
        val headQuery = WorldMap.normalize(WorldMap.headOf(clean))

        // 1. Exact rosterId or name match
        locations.firstOrNull {
            it.rosterId.equals(clean, ignoreCase = true) ||
                WorldMap.normalize(it.name) == normQuery ||
                (headQuery.isNotBlank() && WorldMap.normalize(it.name) == headQuery)
        }?.let { return it }

        // 2. Alias match
        locations.firstOrNull { loc ->
            jsonArrayToStrings(loc.aliases).any { WorldMap.normalize(it) == normQuery || WorldMap.normalize(it) == headQuery }
        }?.let { return it }

        // 3. WorldMap.matchPlace
        WorldMap.matchPlace(clean, locations.map { it.name })?.let { return locations[it] }

        // 4. Prefix/token fuzzy match so e.g. "Spire hallway" matches "Spire" or "The Spire"
        locations.filter { loc ->
            val normLoc = WorldMap.normalize(loc.name)
            normLoc.length >= 4 && (" $normQuery ".contains(" $normLoc ") || normQuery.startsWith("$normLoc "))
        }.maxByOrNull { it.name.length }?.let { return it }

        return null
    }

    private fun isValidRosterId(
        id: String,
        locations: List<LocationEntity>,
        npcs: List<NpcEntity>,
        quests: List<QuestEntity>,
        steps: List<QuestStepEntity>
    ): Boolean {
        val clean = id.trim()
        return locations.any { it.rosterId.equals(clean, ignoreCase = true) } ||
            npcs.any { it.rosterId.equals(clean, ignoreCase = true) } ||
            quests.any { it.rosterId.equals(clean, ignoreCase = true) } ||
            steps.any { it.rosterId.equals(clean, ignoreCase = true) }
    }

    private fun matchNpcByIdOrAlias(
        rosterId: String?,
        name: String?,
        npcs: List<NpcEntity>
    ): NpcEntity? {
        if (!rosterId.isNullOrBlank()) {
            npcs.firstOrNull { it.rosterId.equals(rosterId.trim(), ignoreCase = true) }?.let { return it }
        }
        if (!name.isNullOrBlank()) {
            return matchNpcByName(name, npcs)
        }
        return null
    }

    private fun matchNpcByName(query: String, npcs: List<NpcEntity>): NpcEntity? {
        val clean = query.trim().lowercase()
        if (clean.isBlank()) return null
        npcs.firstOrNull { it.name.lowercase() == clean }?.let { return it }
        npcs.firstOrNull { npc ->
            jsonArrayToStrings(npc.aliases).any { it.lowercase() == clean }
        }?.let { return it }
        npcs.firstOrNull { npc ->
            val first = npc.name.split(" ").firstOrNull()?.trim()?.lowercase().orEmpty()
            (first.length >= 3 && first == clean) || npc.name.lowercase().contains(clean) || clean.contains(npc.name.lowercase())
        }?.let { return it }
        return null
    }

    private fun hasWordMatch(haystackLower: String, phrase: String): Boolean {
        val clean = phrase.trim().lowercase()
        if (clean.isBlank()) return false
        return Regex("\\b" + Regex.escape(clean) + "\\b").containsMatchIn(haystackLower)
    }

    private fun inferStepTrigger(
        stepText: String,
        locations: List<LocationEntity>,
        npcs: List<NpcEntity>,
        clues: List<ClueEntity>
    ): Pair<String, String> {
        val lower = stepText.lowercase()
        if (TALK_MEET_REGEX.containsMatchIn(lower)) {
            val mentioned = npcs.filter {
                hasWordMatch(lower, it.name) ||
                    (it.name.split(" ").first().length >= 4 && hasWordMatch(lower, it.name.split(" ").first()))
            }
            // Prefer the NPC named right after the talk verb, not just any name in the step.
            val verb = TALK_MEET_REGEX.find(lower)
            val tail = if (verb != null) lower.substring(verb.range.last + 1) else lower
            val matchedNpc = mentioned.firstOrNull { hasWordMatch(tail, it.name) } ?: mentioned.firstOrNull()
            if (matchedNpc != null) return "MEET_NPC" to matchedNpc.id
        }
        val matchedClue = clues.firstOrNull { it.title.isNotBlank() && hasWordMatch(lower, it.title) }
        if (matchedClue != null) return "CLUE_FOUND" to matchedClue.id

        // Only pure travel wording ("Travel to...", "Arrive at...") may complete a
        // VISIT_LOCATION step; anything with an investigation/action verb stays MANUAL.
        val isPureMovement = PURE_MOVEMENT_REGEX.containsMatchIn(lower)
        val isInvestigation = INVESTIGATION_ACTION_REGEX.containsMatchIn(lower)
        val matchedLoc = locations.firstOrNull { hasWordMatch(lower, it.name) || hasWordMatch(lower, it.rosterId) }
        if (matchedLoc != null && isPureMovement && !isInvestigation) {
            return "VISIT_LOCATION" to matchedLoc.id
        }

        if (ACQUIRE_ITEM_REGEX.containsMatchIn(lower)) {
            val itemGuess = stepText.substringAfterLast("the ", "").trim().trimEnd('.')
            if (itemGuess.isNotBlank()) return "HAVE_ITEM" to itemGuess
        }
        return "MANUAL" to ""
    }

    private fun inferCarryItemName(title: String, goal: String, steps: List<String>): String {
        val combined = "$title $goal ${steps.joinToString(" ")}"
        val match = CARRY_ITEM_REGEX.find(combined)
        return match?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() } ?: "Sealed Cargo"
    }

    private suspend fun currentHeroLevelUnlocked(campaignId: String): Int {
        val existingChar = characterDao?.getForCampaign(campaignId) ?: return 1
        return runCatching { CharacterSheet.fromJson(JSONObject(existingChar.json)).level }
            .getOrDefault(1)
            .coerceAtLeast(1)
    }

    /**
     * One-time idempotent repair pass on openCampaign for LEAD quests ONLY.
     * Moves any leaked currency strings (e.g. "000 Crowns", "500 Crowns") out of rewardItems
     * and applies level-scaled economy ceilings. NEVER rewrites ACTIVE, OFFERED, DONE, FAILED,
     * or already-granted quest rewards.
     */
    suspend fun repairLeadQuestRewardsIfNeeded(campaignId: String): Int {
        var repaired = 0
        runAtomicTransaction(campaignId) {
            val state = storyDao.getState(campaignId) ?: return@runAtomicTransaction
            val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
            if (flagsObj.optBoolean("questRewardRepairV1", false)) return@runAtomicTransaction

            val heroLevel = currentHeroLevelUnlocked(campaignId)
            val skin = loadCampaignSkin(campaignId) ?: CampaignAliasResolver.getActiveSkin()
            val quests = storyDao.getQuests(campaignId)
            for (q in quests) {
                if (!q.status.equals("LEAD", ignoreCase = true) || q.rewardGranted) continue
                val (nxp, ngold, nitems) = normalizeLeadReward(q.rewardXp, q.rewardGold, q.rewardItems, heroLevel, skin)
                if (nxp != q.rewardXp || ngold != q.rewardGold || nitems != q.rewardItems) {
                    storyDao.saveQuest(q.copy(rewardXp = nxp, rewardGold = ngold, rewardItems = nitems))
                    repaired++
                }
            }
            flagsObj.put("questRewardRepairV1", true)
            storyDao.saveState(state.copy(flags = flagsObj.toString()))
        }
        return repaired
    }

    private fun parseRewardText(raw: String, skin: CampaignSkin? = null): Triple<Int, Int, JSONArray> =
        Companion.parseRewardText(raw, skin)

    private fun parseDeadlineText(raw: String): Pair<Int?, Int?> {
        val clean = raw.trim().lowercase()
        if (clean.isBlank() || clean == "none" || clean == "n/a" || clean == "no") return null to null
        val turnMatch = TURN_REGEX.find(clean)
        if (turnMatch != null) {
            val turns = turnMatch.groupValues[1].toIntOrNull() ?: return null to null
            return (1000 + turns) to null
        }
        val dayMatch = DAY_REGEX.find(clean)
        if (dayMatch != null) {
            val days = dayMatch.groupValues[1].toIntOrNull() ?: return null to null
            return (1 + days) to 1080 // dusk on deadline day
        }
        val hourMatch = HOUR_REGEX.find(clean)
        if (hourMatch != null) {
            val hours = hourMatch.groupValues[1].toIntOrNull() ?: return null to null
            val totalMin = 480 + hours * 60
            return (1 + totalMin / 1440) to (totalMin % 1440)
        }
        return null to null
    }

    companion object {
        fun fromDatabase(database: ChatDatabase): StoryRepository = StoryRepository(
            storyDao = database.storyDao(),
            kbDao = database.kbEntryDao(),
            campaignDao = database.campaignDao(),
            characterDao = database.characterDao(),
            relationDao = database.relationDao(),
            settlementDao = database.settlementDao(),
            shopDao = database.shopDao(),
            roomMapDao = database.roomMapDao(),
            troopDao = database.troopDao(),
            database = database
        )

        internal fun withInitialLocation(state: StoryStateEntity, locationId: String): StoryStateEntity =
            state.copy(currentLocationId = locationId)

        /**
         * DAO-only fallback for unit tests calling [DndRoomService.traverseMapExit] without a [StoryRepository].
         */
        internal suspend fun updateLocationDirect(
            storyDao: StoryDao,
            campaignId: String,
            newLocationId: String,
            transform: ((StoryStateEntity, JSONObject) -> StoryStateEntity)? = null
        ) {
            val st = storyDao.getState(campaignId) ?: return
            val fl = runCatching { JSONObject(st.flags) }.getOrDefault(JSONObject())
            val nextLoc = newLocationId.ifBlank { st.currentLocationId }
            val base = st.copy(currentLocationId = nextLoc)
            val next = if (transform != null) transform(base, fl) else base
            storyDao.saveState(next.copy(flags = fl.toString()))
        }

        /**
         * Allocates a monotonic roster ID (`prefix + (maxExistingNumericSuffix + 1)`) so deletions,
         * mixed prefixes, or concurrent additions never collide with an existing Room primary key.
         */
        fun nextRosterId(prefix: String, existingIds: Iterable<String>): String {
            var maxNum = 0
            for (raw in existingIds) {
                val candidate = raw.trim()
                if (candidate.startsWith(prefix, ignoreCase = true)) {
                    val suffix = candidate.substring(prefix.length)
                    val num = suffix.takeWhile { it.isDigit() }.toIntOrNull()
                    if (num != null && num > maxNum) maxNum = num
                }
            }
            return "$prefix${maxNum + 1}"
        }

        private val TALK_MEET_REGEX = Regex("\\b(talk|speak|meet|ask|question|report to|interview|confront)\\b", RegexOption.IGNORE_CASE)
        private val PURE_MOVEMENT_REGEX = Regex(
            "^\\s*(go|travel|walk|head|move|return|enter|visit|ride|sail|climb|descend|journey|proceed|arrive)\\b",
            RegexOption.IGNORE_CASE
        )
        private val INVESTIGATION_ACTION_REGEX = Regex("\\b(search|find|inspect|unlock|disable|defeat|kill|clear|investigate|explore|solve)\\b", RegexOption.IGNORE_CASE)
        private val ACQUIRE_ITEM_REGEX = Regex("\\b(acquire|obtain|collect|retrieve|find the|pick up)\\b", RegexOption.IGNORE_CASE)
        private val CARRY_ITEM_REGEX = Regex("(?:pick up|deliver|transport|carry|collect)\\s+(?:the\\s+)?([A-Za-z0-9][A-Za-z0-9\\s-]{2,24}?)(?:\\s+from|\\s+to|\\s+at|;|\\.|$)", RegexOption.IGNORE_CASE)
        private val BASE_CURRENCY_TERMS = listOf(
            "gold pieces?", "gold coins?", "gold", "gp",
            "silver pieces?", "silver coins?", "silver", "sp",
            "copper pieces?", "copper coins?", "copper", "cp",
            "platinum pieces?", "platinum", "pp",
            "crowns?", "coins?", "credits?", "ducats?", "sovereigns?",
            "shillings?", "marks?", "buttons?", "tokens?", "caps?",
            "scrip", "studs?", "dollars?", "bucks?", "sterling", "florins?", "dinars?", "yen"
        )
        private val XP_REGEX = Regex("([\\d,]+)\\s*xp", RegexOption.IGNORE_CASE)
        private val AND_WORD_REGEX = Regex("\\band\\b", RegexOption.IGNORE_CASE)
        private val PURE_NUMBER_FRAGMENT_REGEX = Regex("^[\\d,]+$")

        private fun currencyRegexFor(skin: CampaignSkin?): Regex {
            val extra = listOfNotNull(
                skin?.currencySingular?.trim()?.takeIf { it.isNotBlank() }?.let { Regex.escape(it) },
                skin?.currencyPlural?.trim()?.takeIf { it.isNotBlank() }?.let { Regex.escape(it) }
            )
            val terms = (extra + BASE_CURRENCY_TERMS).distinct().joinToString("|")
            return Regex("([\\d,]+)\\s*(?:$terms)\\b", RegexOption.IGNORE_CASE)
        }

        private fun parseCommaInt(raw: String): Int =
            raw.replace(",", "").trim().toIntOrNull() ?: 0

        fun maxRewardGoldForLevel(heroLevel: Int): Int =
            (heroLevel.coerceAtLeast(1) * 100).coerceAtLeast(50)

        /** Anti-absurdity XP guardrail only; full quest economy authoring stays in Phase C. */
        fun maxRewardXpForLevel(heroLevel: Int): Int =
            (heroLevel.coerceAtLeast(1) * 250).coerceAtLeast(100)

        fun isCurrencyLikeItem(item: String, skin: CampaignSkin? = null): Boolean {
            val trimmed = item.trim()
            if (trimmed.isBlank()) return true
            if (PURE_NUMBER_FRAGMENT_REGEX.matches(trimmed)) return true
            val cRegex = currencyRegexFor(skin)
            val match = cRegex.find(trimmed) ?: return false
            // Treat as currency leak when the currency phrase is the entire (or nearly entire) item label
            return match.value.trim().length >= trimmed.length - 2
        }

        fun parseRewardText(raw: String, skin: CampaignSkin? = null): Triple<Int, Int, JSONArray> {
            if (raw.isBlank()) return Triple(50, 0, JSONArray())
            val cRegex = currencyRegexFor(skin)
            val xpMatch = XP_REGEX.find(raw)
            val xp = xpMatch?.groupValues?.get(1)?.let { parseCommaInt(it) } ?: 50
            val goldMatch = cRegex.find(raw)
            val gold = goldMatch?.groupValues?.get(1)?.let { parseCommaInt(it) } ?: 0

            val itemsArr = JSONArray()
            val cleaned = raw
                .replace(XP_REGEX, "")
                .replace(cRegex, "")
                .replace(AND_WORD_REGEX, ",")
            cleaned.split(",", ";")
                .map { it.trim().trim('.', '-', '+') }
                .filter { it.length >= 3 && !PURE_NUMBER_FRAGMENT_REGEX.matches(it) && !isCurrencyLikeItem(it, skin) }
                .forEach { itemsArr.put(it) }
            return Triple(xp.coerceAtLeast(0), gold.coerceAtLeast(0), itemsArr)
        }

        fun normalizeLeadReward(
            xp: Int,
            gold: Int,
            itemsJson: String,
            heroLevel: Int,
            skin: CampaignSkin? = null
        ): Triple<Int, Int, String> {
            val cRegex = currencyRegexFor(skin)
            var extractedGold = gold.coerceAtLeast(0)
            val cleanItems = JSONArray()
            val rawItems = runCatching { JSONArray(itemsJson) }.getOrNull()
            if (rawItems != null) {
                for (i in 0 until rawItems.length()) {
                    val item = rawItems.optString(i).trim()
                    if (item.isBlank() || PURE_NUMBER_FRAGMENT_REGEX.matches(item)) continue
                    if (isCurrencyLikeItem(item, skin)) {
                        val parsed = cRegex.find(item)?.groupValues?.get(1)?.let { parseCommaInt(it) } ?: 0
                        if (parsed > 0 && extractedGold == 0) {
                            extractedGold = parsed
                        }
                        continue
                    }
                    cleanItems.put(item)
                }
            }
            val cappedGold = extractedGold.coerceAtMost(maxRewardGoldForLevel(heroLevel))
            val cappedXp = xp.coerceAtLeast(0).coerceAtMost(maxRewardXpForLevel(heroLevel))
            return Triple(cappedXp, cappedGold, cleanItems.toString())
        }
        private val TURN_REGEX = Regex("(\\d+)\\s*turn", RegexOption.IGNORE_CASE)
        private val DAY_REGEX = Regex("(\\d+)\\s*day", RegexOption.IGNORE_CASE)
        private val HOUR_REGEX = Regex("(\\d+)\\s*hour", RegexOption.IGNORE_CASE)
        private val HHMM_REGEX = Regex("(\\d{1,2}):(\\d{2})\\s*(am|pm)?", RegexOption.IGNORE_CASE)

        fun parseTimeOfDayToMinutes(raw: String): Int {
            val s = raw.trim().lowercase()
            val hhmm = HHMM_REGEX.find(s)
            if (hhmm != null) {
                var h = hhmm.groupValues[1].toIntOrNull() ?: 8
                val m = hhmm.groupValues[2].toIntOrNull() ?: 0
                val ampm = hhmm.groupValues[3]
                if (ampm == "pm" && h < 12) h += 12
                if (ampm == "am" && h == 12) h = 0
                return (h * 60 + m).coerceIn(0, 1439)
            }
            return when {
                s.contains("dawn") || s.contains("sunrise") -> 360   // 6:00 AM
                s.contains("morning") -> 480                         // 8:00 AM
                s.contains("noon") || s.contains("midday") -> 720    // 12:00 PM
                s.contains("afternoon") -> 900                       // 3:00 PM
                s.contains("dusk") || s.contains("sunset") || s.contains("evening") -> 1080 // 6:00 PM
                s.contains("midnight") -> 0                          // 12:00 AM
                s.contains("night") || s.contains("late") -> 1320    // 10:00 PM
                else -> 480                                          // 8:00 AM default
            }
        }

        fun formatClockTime(minuteOfDay: Int): String {
            val norm = ((minuteOfDay % 1440) + 1440) % 1440
            val h24 = norm / 60
            val m = norm % 60
            val ampm = if (h24 < 12) "AM" else "PM"
            val h12 = when {
                h24 == 0 -> 12
                h24 > 12 -> h24 - 12
                else -> h24
            }
            val period = when (h24) {
                in 5..6 -> "dawn"
                in 7..11 -> "morning"
                12 -> "midday"
                in 13..16 -> "afternoon"
                in 17..20 -> "evening"
                else -> "night"
            }
            return String.format("%02d:%02d %s (%s)", h12, m, ampm, period)
        }

        fun formatDayAndTime(day: Int, minuteOfDay: Int): String =
            "Day $day, ${formatClockTime(minuteOfDay)}"
    }

    private fun formatDeadlineTimeLeft(state: StoryStateEntity, quest: QuestEntity): String {
        val dlDay = quest.deadlineDay ?: return ""
        if (quest.status == "DONE") return "Completed on time"
        if (quest.status == "FAILED") return "Deadline expired"
        if (dlDay >= 1000) {
            val maxTurn = dlDay - 1000
            val turnsLeft = (maxTurn - state.clockValue).coerceAtLeast(0)
            return "Deadline: $turnsLeft turns left"
        }
        val dlMin = quest.deadlineMinute ?: 1439
        val nowTotal = state.day * 1440 + state.minuteOfDay
        val dlTotal = dlDay * 1440 + dlMin
        val diffMin = (dlTotal - nowTotal).coerceAtLeast(0)
        return when {
            diffMin >= 1440 -> {
                val days = diffMin / 1440
                val hours = (diffMin % 1440) / 60
                if (hours > 0) "Deadline: $days day(s), $hours hr left" else "Deadline: $days day(s) left"
            }
            diffMin >= 60 -> "Deadline: ${diffMin / 60} hr ${diffMin % 60} min left"
            else -> "Deadline: $diffMin min left"
        }
    }

    private fun sanitizePlayerSafeStageLabel(rawStage: String): String {
        val clean = rawStage.replace("[WAVE]", "").trim()
        if (clean.isBlank()) return ""
        // Keep "Stage X: Short title" or the first clause, stripping any DM-only secret tail
        val head = clean.substringBefore(" — ").substringBefore(" - DM").trim()
        return head.take(80)
    }

    private fun jsonArrayToStrings(json: String): List<String> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).map { arr.optString(it).trim() }.filter { it.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    private fun extractJsonObject(raw: String): String? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        return if (start >= 0 && end > start) raw.substring(start, end + 1) else null
    }

    private fun extractJsonArray(raw: String): String? {
        val start = raw.indexOf('[')
        val end = raw.lastIndexOf(']')
        return if (start >= 0 && end > start) raw.substring(start, end + 1) else null
    }

    /**
     * Empty milestone checkpoint hook called automatically on beat completion, arc resolution,
     * and character death. Milestone 4 will persist snapshot copies here.
     */
    suspend fun checkpoint(campaignId: String, reason: String, refId: String = "") {
        DndLogger.logTag("CHECKPOINT", "campaign='$campaignId' reason='$reason' refId='$refId'")
    }

    suspend fun getActiveCrawlState(campaignId: String): ActiveCrawlState? {
        val state = storyDao.getState(campaignId) ?: return null
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        return NestedFlagsCodec.getActiveCrawl(flagsObj)
    }

    suspend fun getTieredMapSnapshot(campaignId: String): TieredMapSnapshot =
        TieredMapEngine.buildSnapshot(campaignId, this)

    suspend fun setPinnedQuest(campaignId: String, questId: String) {
        updateStateFlags(campaignId, createIfMissing = false) { latest, flagsObj ->
            val current = NestedFlagsCodec.getPinnedQuestId(flagsObj)
            NestedFlagsCodec.setPinnedQuestId(flagsObj, if (current == questId) "" else questId)
            latest
        }
    }

    suspend fun getJournalUnattachedFoundClues(campaignId: String): List<UnattachedClueJournalItem> {
        val visibleQuestIds = storyDao.getQuests(campaignId)
            .filter { it.status != "HIDDEN" }
            .map { it.id }
            .toSet()
        val locsById = storyDao.getLocations(campaignId).associateBy { it.id }
        return storyDao.getClues(campaignId)
            .filter { it.found && (it.questId.isNullOrBlank() || it.questId !in visibleQuestIds) }
            .map { c ->
                UnattachedClueJournalItem(
                    id = c.id,
                    title = DndJournal.scrubPlayerMetaTerms(c.title),
                    text = DndJournal.scrubPlayerMetaTerms(c.text),
                    locationName = locsById[c.locationId]?.name.orEmpty()
                )
            }
    }

    suspend fun getJournalVisitedPlaces(campaignId: String): List<VisitedPlaceJournalItem> {
        val state = storyDao.getState(campaignId) ?: return emptyList()
        val locations = storyDao.getLocations(campaignId)
        if (locations.isEmpty()) return emptyList()
        val visitedLocs = locations.filter { loc ->
            (loc.visited || loc.id == state.currentLocationId) && !EpisodeTownMap.isExteriorLocation(loc)
        }
        val settlements = settlementDao?.getAllForCampaign(campaignId).orEmpty()
        val factionsById = storyDao.getFactions(campaignId).associateBy { it.id }
        val metNpcs = storyDao.getNpcs(campaignId).filter {
            (it.metState == "MET" || it.metState == "HEARD_OF") && it.isPresentAndTalkable()
        }
        val allLocEvents = storyDao.getAllLocationEvents(campaignId)

        return visitedLocs.map { loc ->
            val normLoc = normalizeSettlementName(loc.name)
            val matchedSettlement = settlements.firstOrNull { it.locationId.isNotBlank() && it.locationId == loc.id }
                ?: settlements.firstOrNull { it.id == loc.id || it.name.equals(loc.name, ignoreCase = true) }
                ?: settlements.firstOrNull { normLoc.isNotBlank() && normalizeSettlementName(it.name) == normLoc }
            val resolvedFactionName = matchedSettlement?.let { s ->
                s.controllingFactionId.takeIf { it.isNotBlank() }?.let { factionsById[it]?.name }
                    ?: s.controllingFaction
            }.orEmpty()
            val peopleHere = metNpcs
                .filter { it.lastSeenLocationId.ifBlank { it.homeLocationId } == loc.id }
                .map { it.name }
            val recentNotes = allLocEvents
                .filter { it.locationId == loc.id && it.text.isNotBlank() }
                .map { DndJournal.scrubPlayerMetaTerms(it.text.trim()) }
                .filter { it.isNotBlank() }
                .distinct()
                .takeLast(3)
            VisitedPlaceJournalItem(
                id = loc.id,
                name = DndJournal.scrubPlayerMetaTerms(loc.name),
                description = DndJournal.scrubPlayerMetaTerms(loc.baseDescription.ifBlank { loc.region }),
                controllingFaction = resolvedFactionName,
                peopleLastSeen = peopleHere,
                recentNotes = recentNotes
            )
        }.sortedWith(
            compareBy<VisitedPlaceJournalItem> { if (it.id == state.currentLocationId) 0 else 1 }
                .thenBy { it.name }
        )
    }

    suspend fun getJournalWorldChangesAndRumors(campaignId: String): List<WorldChangeAndRumorItem> {
        val state = storyDao.getState(campaignId) ?: return emptyList()
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val items = mutableListOf<WorldChangeAndRumorItem>()

        // 1. Heard-of / RUMORED hooks only (UNDISCOVERED background clocks stay hidden; zero day-countdown tags)
        val quests = storyDao.getQuests(campaignId)
        val allMeta = NestedFlagsCodec.getAllArcMeta(flagsObj)
        for ((questId, meta) in allMeta) {
            if (meta.discoveryState == ArcDiscoveryState.RUMORED) {
                val q = quests.firstOrNull { it.id == questId } ?: continue
                val rawDetail = meta.rumorText.ifBlank {
                    "Locals are talking about developments tied to ${meta.factionOrFaithName.ifBlank { q.title }}."
                }
                items.add(
                    WorldChangeAndRumorItem(
                        title = DndJournal.scrubPlayerMetaTerms(q.title),
                        detail = DndJournal.scrubPlayerMetaTerms(rawDetail),
                        kind = "RUMOR"
                    )
                )
            }
        }

        // 2. Permanent World Changes (WORLD_FACTS)
        for (fact in NestedFlagsCodec.getWorldFacts(flagsObj).reversed()) {
            val cleanDetail = DndJournal.scrubPlayerMetaTerms(fact.replace(Regex("^\\[Day\\s+\\d+\\]\\s*", RegexOption.IGNORE_CASE), ""))
            if (cleanDetail.isNotBlank()) {
                items.add(
                    WorldChangeAndRumorItem(
                        title = "Recent Word",
                        detail = cleanDetail,
                        kind = "WORLD_CHANGE"
                    )
                )
            }
        }
        return items
    }

    suspend fun getCharacterSheet(campaignId: String): CharacterSheet? {
        val row = characterDao?.getForCampaign(campaignId) ?: return null
        return runCatching { CharacterSheet.fromJson(row.json) }.getOrNull()
    }

    suspend fun saveCharacterSheet(campaignId: String, sheet: CharacterSheet) {
        withStateLock(campaignId) {
            characterDao?.save(CharacterEntity(campaignId, sheet.toJson().toString(), System.currentTimeMillis()))
        }
    }

    private fun normalizeSettlementName(raw: String): String {
        val lower = raw.trim().lowercase()
            .replace(Regex("^(?:the\\s+)?(?:town|city|village|settlement|outpost|fort|hold|port)\\s+of\\s+"), "")
            .replace(Regex("^the\\s+"), "")
            .replace(Regex("\\s+(?:town|city|village|settlement|outpost)$"), "")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
        return lower
    }

    suspend fun getSettlements(campaignId: String): List<SettlementEntity> =
        settlementDao?.getAllForCampaign(campaignId).orEmpty()

    suspend fun updateSettlementControl(campaignId: String, settlementName: String, newControllingFaction: String) {
        val sDao = settlementDao ?: return
        val target = settlementName.trim()
        if (target.isBlank()) return
        withStateLock(campaignId) {
            val all = sDao.getAllForCampaign(campaignId)
            val locsById = storyDao.getLocations(campaignId).associateBy { it.id }
            val normTarget = normalizeSettlementName(target)
            val match = all.firstOrNull { it.locationId.isNotBlank() && it.locationId.equals(target, ignoreCase = true) }
                ?: all.firstOrNull { it.id.equals(target, ignoreCase = true) }
                ?: all.firstOrNull { s ->
                    val locName = s.locationId.takeIf { it.isNotBlank() }?.let { locsById[it]?.name }.orEmpty()
                    locName.equals(target, ignoreCase = true)
                }
                ?: all.firstOrNull { it.name.equals(target, ignoreCase = true) }
                ?: all.firstOrNull { s ->
                    val locName = s.locationId.takeIf { it.isNotBlank() }?.let { locsById[it]?.name }.orEmpty()
                    normTarget.isNotBlank() && (
                        normalizeSettlementName(locName) == normTarget ||
                            normalizeSettlementName(s.name) == normTarget
                        )
                }
                ?: all.firstOrNull { s ->
                    val effectiveName = s.locationId.takeIf { it.isNotBlank() }?.let { locsById[it]?.name } ?: s.name
                    val normS = normalizeSettlementName(effectiveName)
                    normS.length >= 4 && normTarget.length >= 4 &&
                        (normS.contains(normTarget) || normTarget.contains(normS))
                }
                ?: return@withStateLock
            val factions = storyDao.getFactions(campaignId)
            val facId = Migration36To37.resolveFactionId(
                controllingFaction = newControllingFaction,
                factions = factions.map { it.id to it.name }
            )
            val canonicalFacName = factions.firstOrNull { it.id == facId }?.name ?: newControllingFaction
            sDao.save(match.copy(controllingFaction = canonicalFacName, controllingFactionId = facId))
        }
    }

    suspend fun recordRelation(
        campaignId: String,
        fromName: String,
        rel: String,
        toName: String,
        secret: Boolean = false
    ) {
        val rDao = relationDao ?: return
        val normRel = rel.trim().lowercase()
        val kbId = DndConfig.campaignKbId(campaignId)
        val existing = rDao.getAllForKb(kbId).firstOrNull {
            it.fromName.equals(fromName, ignoreCase = true) &&
                it.rel.equals(normRel, ignoreCase = true) &&
                it.toName.equals(toName, ignoreCase = true)
        }
        if (existing != null) return
        val now = System.currentTimeMillis()
        rDao.save(
            RelationEntity(
                id = UUID.randomUUID().toString(),
                kbId = kbId,
                fromName = fromName,
                rel = normRel,
                toName = toName,
                secret = secret,
                note = "",
                createdAt = now,
                updatedAt = now
            )
        )
    }

    private suspend fun upgradeSchemaV1ToV2(campaignId: String) {
        val state = storyDao.getState(campaignId) ?: return
        if (state.schemaVersion >= 2 || state.legacyMode) return
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val quests = storyDao.getQuests(campaignId)
        val steps = storyDao.getQuestSteps(campaignId)

        for (q in quests) {
            val qSteps = steps.filter { it.questId == q.id }.sortedBy { it.idx }
            for ((i, s) in qSteps.withIndex()) {
                val existingMeta = BeatMetaSpec.fromRoutesColumn(s.routes)
                val inferredType = when (s.triggerType) {
                    "CLUE_FOUND" -> ArcBeatType.INVESTIGATE
                    "HAVE_ITEM" -> ArcBeatType.ACQUIRE
                    "VISIT_LOCATION", "VISIT_LOC" -> if (i == qSteps.lastIndex) ArcBeatType.TURN_IN else ArcBeatType.DUNGEON_CRAWL
                    "MEET_NPC", "TALK_NPC" -> ArcBeatType.TURN_IN
                    else -> existingMeta.beatType
                }
                val updatedMeta = existingMeta.copy(
                    beatType = inferredType,
                    isClimax = existingMeta.isClimax || (i == qSteps.lastIndex && inferredType == ArcBeatType.TURN_IN)
                )
                storyDao.saveQuestStep(s.copy(routes = updatedMeta.toJsonString()))
            }
            if (NestedFlagsCodec.getArcMeta(flagsObj, q.id) == null) {
                NestedFlagsCodec.putArcMeta(
                    flagsObj,
                    ArcMetaSpec(
                        questId = q.id,
                        arcTier = "SHORT_ARC",
                        discoveryState = if (q.status == "DONE" || q.status == "FAILED") ArcDiscoveryState.RESOLVED else ArcDiscoveryState.ACTIVE,
                        deadlineDay = q.deadlineDay ?: 0
                    )
                )
            }
        }
        storyDao.saveState(state.copy(schemaVersion = 2, flags = flagsObj.toString()))
    }

    suspend fun getConversationState(campaignId: String): ConversationModeState {
        val state = storyDao.getState(campaignId) ?: return ConversationModeState()
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        return NestedFlagsCodec.getConversationState(flagsObj)
    }

    suspend fun getActiveConversationNpcName(campaignId: String): String? {
        val state = storyDao.getState(campaignId) ?: return null
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val convState = NestedFlagsCodec.getConversationState(flagsObj)
        if (convState.mode != ChatInteractionMode.CONVERSATION) return null
        val npcId = convState.activeNpcId ?: return null
        val npc = storyDao.getNpcs(campaignId).firstOrNull {
            it.id == npcId &&
                it.isPresentAndTalkable() &&
                (it.lastSeenLocationId.ifBlank { it.homeLocationId }) == state.currentLocationId
        }
        return npc?.name
    }

    suspend fun getPresentNpcsAtCurrentLocation(campaignId: String): List<Pair<String, String>> {
        val state = storyDao.getState(campaignId) ?: return emptyList()
        val locId = state.currentLocationId
        return storyDao.getNpcs(campaignId)
            .filter {
                it.isPresentAndTalkable() &&
                    (it.lastSeenLocationId.ifBlank { it.homeLocationId }) == locId
            }
            .map { it.id to it.name }
    }

    suspend fun getNpcAssignedVoiceByName(campaignId: String, speakerName: String): String? {
        val state = storyDao.getState(campaignId) ?: return null
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val npc = storyDao.getNpcs(campaignId).firstOrNull { it.name.equals(speakerName, ignoreCase = true) }
            ?: return null
        return NestedFlagsCodec.getNpcAssignedVoice(flagsObj, npc.id)
    }

    /**
     * Step 3(e): Dedicated Scribe entry point for TurnEngine narration turns.
     * Parses ONLY narrative `location_events` validated against existing [LocationEntity] IDs.
     * Strictly rejects any clue-status or NPC-movement fields — clue status and NPC travel are 100% app-owned.
     */
    suspend fun applyScribeLocationEvents(
        campaignId: String,
        rawScribeJson: String,
        turnNumber: Int = 0
    ): Pair<List<LocationEventEntity>, List<String>> {
        val state = storyDao.getState(campaignId) ?: return emptyList<LocationEventEntity>() to emptyList()
        val locations = storyDao.getLocations(campaignId)
        val rejected = mutableListOf<String>()
        fun reject(reason: String) {
            rejected.add(reason)
            DndLogger.logTag("PROPOSAL_REJECTED", "campaign='$campaignId' $reason")
        }

        val jsonStr = extractJsonObject(rawScribeJson.trim()) ?: return emptyList<LocationEventEntity>() to rejected
        val root = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return emptyList<LocationEventEntity>() to rejected

        if (root.has("clues") || root.has("clue_status") || root.has("clue_updates")) {
            reject("Blocked Scribe clue status modification: clue status is strictly app-owned")
        }
        if (root.has("move_npc") || root.has("npc_moves") || root.has("npc_location")) {
            reject("Blocked Scribe NPC movement: NPC movement is strictly app-owned")
        }

        val eventsArr = root.optJSONArray("location_events") ?: return emptyList<LocationEventEntity>() to rejected
        val saved = applyScribeLocationEventsArray(
            campaignId = campaignId,
            eventsArr = eventsArr,
            locations = locations,
            state = state,
            turnNumber = turnNumber,
            onReject = ::reject
        )
        return saved to rejected
    }

    private suspend fun applyScribeLocationEventsArray(
        campaignId: String,
        eventsArr: JSONArray,
        locations: List<LocationEntity>,
        state: StoryStateEntity,
        turnNumber: Int,
        onReject: (String) -> Unit
    ): List<LocationEventEntity> {
        val saved = mutableListOf<LocationEventEntity>()
        val clueFoundPattern = Regex("\\b(found\\s+clue|clue\\s+found|discovered\\s+clue|marked\\s+found|status\\s*=\\s*found)\\b", RegexOption.IGNORE_CASE)

        for (i in 0 until eventsArr.length()) {
            val evObj = eventsArr.optJSONObject(i) ?: continue
            val locRef = evObj.optString("location_id").trim()
                .ifBlank { evObj.optString("locationId").trim() }
                .ifBlank { evObj.optString("location").trim() }
            val rawText = evObj.optString("text").trim()
                .ifBlank { evObj.optString("event").trim() }
                .take(140)

            if (locRef.isBlank() || rawText.isBlank()) {
                onReject("Rejected malformed location_event (missing location_id or text)")
                continue
            }
            if (clueFoundPattern.containsMatchIn(rawText)) {
                onReject("Blocked Scribe clue-found location_event '$rawText': clue discovery events are app-owned")
                continue
            }

            val matchedLoc = locations.firstOrNull { loc ->
                loc.id.equals(locRef, ignoreCase = true) ||
                    loc.rosterId.equals(locRef, ignoreCase = true) ||
                    loc.name.equals(locRef, ignoreCase = true)
            }
            if (matchedLoc == null) {
                onReject("Rejected location_event for unknown location '$locRef'")
                continue
            }

            val existingHere = storyDao.getLocationEvents(campaignId, matchedLoc.id)
            if (existingHere.any { it.text.equals(rawText, ignoreCase = true) }) {
                continue
            }

            val entity = LocationEventEntity(
                id = UUID.randomUUID().toString(),
                campaignId = campaignId,
                locationId = matchedLoc.id,
                turnNumber = turnNumber,
                day = state.day,
                minute = state.minuteOfDay,
                text = rawText,
                source = "SCRIBE"
            )
            storyDao.saveLocationEvent(entity)
            saved.add(entity)
            DndLogger.logTag(
                "LOCATION_EVENT_SCRIBE",
                "campaign='$campaignId' loc='${matchedLoc.id}' (${matchedLoc.name}) text='$rawText'"
            )
        }
        return saved
    }

    suspend fun clearActiveConversation(
        campaignId: String,
        llmSummarize: (suspend (systemPrompt: String, userPrompt: String) -> String)? = null
    ): String {
        return NpcConversationEngine.exitConversation(this, campaignId, llmSummarize)
    }
}
