package com.dmgallery.campfire

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.util.Random

interface TokenEstimator {
    fun countTokens(text: String): Int
}

/**
 * SentencePiece-aligned subword token estimator (~3.5 chars/token + punctuation/newline boundaries),
 * with an optional live engine hook when the native LiteRT-LM runtime exposes token counting.
 */
object SentencePieceTokenEstimator : TokenEstimator {
    private val TOKEN_SPLIT_REGEX = Regex("\\w+|[^\\s\\w]")

    override fun countTokens(text: String): Int {
        if (text.isBlank()) return 0
        var total = 0
        for (m in TOKEN_SPLIT_REGEX.findAll(text)) {
            val len = m.value.length
            total += when {
                len <= 4 -> 1
                len <= 9 -> 2
                else -> (len + 3) / 4
            }
        }
        return total.coerceAtLeast(1)
    }
}

/**
 * Single-engine serialization queue ensuring background crawl prefetching NEVER runs concurrently
 * with player narration, combat turns, or campaign building, and cancels immediately when the player acts.
 */
object LlmEngineQueue {
    val mutex: Mutex get() = LlmEngineManager.engineMutex
    @Volatile
    private var prefetchJob: Job? = null

    fun cancelPrefetch() {
        prefetchJob?.cancel()
        prefetchJob = null
    }

    suspend fun <T> runExclusive(block: suspend () -> T): T {
        cancelPrefetch()
        return mutex.withLock {
            block()
        }
    }

    fun launchBetweenTurnPrefetch(
        scope: CoroutineScope,
        block: suspend () -> Unit
    ) {
        if (mutex.isLocked) return
        prefetchJob?.cancel()
        prefetchJob = scope.launch(Dispatchers.IO) {
            if (mutex.isLocked) return@launch
            try {
                mutex.withLock {
                    block()
                }
            } catch (_: CancellationException) {
                // Yielded cleanly to player action
            } catch (t: Throwable) {
                DndLogger.logTag("PREFETCH", "Background crawl prefetch skipped: ${t.message}")
            }
        }
    }
}

object NestedArcGenerator {

    const val MAX_ARC_GEN_INPUT_TOKENS = 900
    const val MAX_CRAWL_GEN_INPUT_TOKENS = 700

    fun trimPromptToTokenBudget(
        prompt: String,
        maxTokens: Int,
        estimator: TokenEstimator = SentencePieceTokenEstimator
    ): String {
        if (estimator.countTokens(prompt) <= maxTokens) return prompt
        // Binary search safe char length to fit strict token budget
        var lo = 0
        var hi = prompt.length
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (estimator.countTokens(prompt.take(mid)) <= maxTokens) {
                lo = mid
            } else {
                hi = mid - 1
            }
        }
        return prompt.take(lo).trimEnd()
    }

    suspend fun generateOpenWorldArcHooks(
        repo: StoryRepository,
        campaignId: String,
        skin: CampaignSkin,
        llmCall: suspend (systemPrompt: String, userPrompt: String) -> String
    ): List<ArcHookSpec> {
        val dao = repo.storyDao
        val factions = dao.getFactions(campaignId)
        val locs = dao.getLocations(campaignId)
        val state = dao.getState(campaignId) ?: StoryStateEntity(campaignId)
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val worldFacts = NestedFlagsCodec.getWorldFacts(flagsObj).takeLast(5)
        val canonDigest = repo.loadActiveCanon(campaignId).toCompactDigest(300)

        val sysPrompt = "Design 2 to 3 Open World faction/faith arc hooks grounded in the campaign's World Canon and themes. Output blocks starting with HOOK: <title>, Faction:, Rumor:, Location:, Days:, Success:, Failure:, Unchecked:."
        val userPrompt = trimPromptToTokenBudget(
            buildString {
                if (canonDigest.isNotBlank()) append("WORLD CANON: $canonDigest\n")
                append("VOCAB: Currency=${skin.currencyPlural}; Enemies=${skin.allEnemyNamesFlat().take(4).joinToString(", ")}\n")
                append("FACTIONS: ${factions.joinToString("; ") { "${it.name} (${it.influence}${if (it.goals.isNotBlank()) " — ${it.goals.take(60)}" else ""})" }}\n")
                append("LOCATIONS: ${locs.take(5).joinToString(", ") { it.name }}\n")
                if (worldFacts.isNotEmpty()) append("WORLD FACTS:\n${worldFacts.joinToString("\n")}\n")
            },
            MAX_ARC_GEN_INPUT_TOKENS
        )

        val raw = runCatching { LlmEngineQueue.runExclusive { llmCall(sysPrompt, userPrompt) } }.getOrDefault("")
        val parsed = parseHookBlocks(raw, factions, locs)
        val hooks = if (parsed.isNotEmpty()) parsed else defaultFallbackHooks(factions, locs)

        val existingQuests = dao.getQuests(campaignId).toMutableList()
        val newMetas = mutableListOf<ArcMetaSpec>()
        for ((idx, hook) in hooks.withIndex()) {
            if (existingQuests.any { it.title.equals(hook.title, ignoreCase = true) }) continue
            val rosterId = StoryRepository.nextRosterId("QH", existingQuests.map { it.rosterId })
            val qId = "${campaignId}_$rosterId"
            val targetLoc = locs.firstOrNull { it.name.equals(hook.targetLocationName, ignoreCase = true) } ?: locs.firstOrNull()
            val q = QuestEntity(
                id = qId,
                campaignId = campaignId,
                rosterId = rosterId,
                title = hook.title,
                status = "OFFERED",
                targetLocationId = targetLoc?.id.orEmpty(),
                deadlineDay = state.day + hook.deadlineDays.coerceIn(4, 14),
                sortIndex = existingQuests.size
            )
            dao.saveQuest(q)
            existingQuests.add(q)
            newMetas.add(
                ArcMetaSpec(
                    questId = qId,
                    arcTier = "OPEN_WORLD_HOOK",
                    factionOrFaithName = hook.factionOrFaithName,
                    discoveryState = if (idx == 0) ArcDiscoveryState.RUMORED else ArcDiscoveryState.UNDISCOVERED,
                    rumorText = hook.rumorText,
                    deadlineDay = state.day + hook.deadlineDays.coerceIn(4, 14),
                    clockStage = 0,
                    maxClockStage = 3,
                    onSuccess = hook.onSuccess,
                    onFailure = hook.onFailure,
                    onUnchecked = hook.onUnchecked
                )
            )
        }
        repo.updateStateFlags(campaignId, createIfMissing = true) { latest, latestFlags ->
            for (meta in newMetas) NestedFlagsCodec.putArcMeta(latestFlags, meta)
            latest
        }
        return hooks
    }

    suspend fun expandHookIntoShortArc(
        repo: StoryRepository,
        campaignId: String,
        hookTitle: String,
        hookSummary: String,
        factionOrFaithName: String,
        @Suppress("UNUSED_PARAMETER") skin: CampaignSkin,
        existingQuestId: String? = null,
        @Suppress("UNUSED_PARAMETER") llmCall: suspend (systemPrompt: String, userPrompt: String) -> String
    ): ShortArcSpec {
        // Delegate hook expansion to the data-driven SeasonEngine (no legacy 4-beat LLM short-arc sprawl)
        val season = SeasonEngine.startSeasonFromHook(
            repo = repo,
            campaignId = campaignId,
            hookTitle = hookTitle,
            hookSummary = hookSummary,
            factionName = factionOrFaithName
        )
        val dao = repo.storyDao
        val locName = dao.getLocations(campaignId).firstOrNull { it.id == season?.leadLocationId }?.name.orEmpty()
        val npcName = dao.getNpcs(campaignId).firstOrNull { it.id == season?.leadNpcId }?.name.orEmpty()
        return ShortArcSpec(
            title = DndJournal.scrubPlayerMetaTerms(hookTitle.ifBlank { "Local Trouble" }),
            hookSummary = DndJournal.scrubPlayerMetaTerms(hookSummary.ifBlank { hookTitle }),
            factionOrFaithName = factionOrFaithName,
            startLocationName = locName,
            giverNpcName = npcName,
            beats = emptyList(),
            clues = emptyList(),
            onSuccess = season?.onSuccess ?: WorldMutationSpec(),
            onFailure = season?.onFailure ?: WorldMutationSpec()
        )
    }

    @Suppress("unused")
    private suspend fun legacyExpandHookIntoShortArcUnused(
        repo: StoryRepository,
        campaignId: String,
        hookTitle: String,
        hookSummary: String,
        factionOrFaithName: String,
        skin: CampaignSkin,
        existingQuestId: String? = null,
        llmCall: suspend (systemPrompt: String, userPrompt: String) -> String
    ): ShortArcSpec {
        val dao = repo.storyDao
        val state = dao.getState(campaignId) ?: StoryStateEntity(campaignId)
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val existingLocs = dao.getLocations(campaignId)
        val existingNpcs = dao.getNpcs(campaignId)
        val worldFacts = NestedFlagsCodec.getWorldFacts(flagsObj).takeLast(5)
        val sheet = repo.getCharacterSheet(campaignId)
        val canonDigest = repo.loadActiveCanon(campaignId).toCompactDigest(260)

        // Pre-roll non-colliding names from NameGenerator
        val rng = Random(campaignId.hashCode().toLong() + hookTitle.hashCode())
        val tradition = NameGenerator.selectTradition("", rng)
        val usedNames = existingNpcs.map { it.name.lowercase() }.toSet()
        val allowedNewNpcs = tradition.firstNames.zip(tradition.surnames)
            .map { "${it.first} ${it.second}" }
            .filter { it.lowercase() !in usedNames && it !in NameGenerator.BLACKLISTED_NAMES }
            .take(3)

        val sysPrompt = "Build a 4-beat Short Arc (INVESTIGATE -> ACQUIRE -> DUNGEON_CRAWL -> TURN_IN) grounded in the World Canon. " +
            "Output ARC: <title>, BEAT: <type> | <text> | <loc> | <npc> | <requiredItem> | <rewardItem>, " +
            "CLUE: <title> | <text> | <locOrNpc> | <beatIdx>, SUCCESS: <fact>, FAILURE: <fact>."
        val userPrompt = trimPromptToTokenBudget(
            buildString {
                if (canonDigest.isNotBlank()) append("WORLD CANON: $canonDigest\n")
                append("HOOK: $hookTitle — $hookSummary\n")
                if (factionOrFaithName.isNotBlank()) append("FACTION/FAITH: $factionOrFaithName\n")
                append("VOCAB: Enemies=${skin.allEnemyNamesFlat().take(4).joinToString(", ")}\n")
                append("LOCAL PLACES: ${existingLocs.filter { it.parentId.isBlank() }.take(4).joinToString(", ") { it.name }}\n")
                append("LOCAL NPCS: ${existingNpcs.take(4).joinToString(", ") { it.name }}\n")
                append("ALLOWED NEW NPCS: ${allowedNewNpcs.joinToString(", ")}\n")
                if (worldFacts.isNotEmpty()) append("RECENT WORLD FACTS:\n${worldFacts.joinToString("\n")}\n")
            },
            MAX_ARC_GEN_INPUT_TOKENS
        )

        val rawText = runCatching { LlmEngineQueue.runExclusive { llmCall(sysPrompt, userPrompt) } }.getOrDefault("")
        val parsed = parseShortArcSpec(rawText, hookTitle, hookSummary, factionOrFaithName, existingLocs, existingNpcs)
        val validated = NestedArcValidator.validateAndRepairArc(
            raw = parsed,
            existingLocationNames = existingLocs.map { it.name },
            existingNpcNames = existingNpcs.map { it.name },
            startingInventory = sheet?.inventory?.map { it.name }?.toSet().orEmpty()
        )

        // Materialize validated beats & clues into StoryDao
        val currentQuests = dao.getQuests(campaignId)
        val nextQ = StoryRepository.nextRosterId("Q", currentQuests.map { it.rosterId })
        val questId = existingQuestId ?: "${campaignId}_$nextQ"
        val existingQuest = currentQuests.firstOrNull { it.id == questId }
        val targetLoc = existingLocs.firstOrNull { it.name.equals(validated.startLocationName, ignoreCase = true) } ?: existingLocs.firstOrNull()
        val giverNpc = existingNpcs.firstOrNull { it.name.equals(validated.giverNpcName, ignoreCase = true) } ?: existingNpcs.firstOrNull()
        dao.saveQuest(
            QuestEntity(
                id = questId,
                campaignId = campaignId,
                rosterId = existingQuest?.rosterId ?: nextQ,
                title = validated.title,
                status = "ACTIVE",
                giverNpcId = giverNpc?.id.orEmpty(),
                targetLocationId = targetLoc?.id.orEmpty(),
                rewardXp = 350,
                rewardGold = 120,
                deadlineDay = state.day + 8
            )
        )

        for (b in validated.beats) {
            val beatLoc = dao.getLocations(campaignId).firstOrNull { it.name.equals(b.targetLocationName, ignoreCase = true) }
                ?: targetLoc
            val beatNpc = dao.getNpcs(campaignId).firstOrNull { it.name.equals(b.targetNpcName, ignoreCase = true) }
                ?: giverNpc
            val trigType = when (b.beatType) {
                ArcBeatType.INVESTIGATE -> "CLUE_FOUND"
                ArcBeatType.ACQUIRE -> "HAVE_ITEM"
                ArcBeatType.DUNGEON_CRAWL -> "VISIT_LOCATION"
                ArcBeatType.TURN_IN -> "MEET_NPC"
            }
            val trigRef = when (b.beatType) {
                ArcBeatType.ACQUIRE, ArcBeatType.TURN_IN -> beatNpc?.id ?: b.targetNpcName
                ArcBeatType.DUNGEON_CRAWL -> beatLoc?.id ?: b.targetLocationName
                ArcBeatType.INVESTIGATE -> "${questId}_C_B${b.idx}"
            }
            dao.saveQuestStep(
                QuestStepEntity(
                    id = "${questId}_S${b.idx + 1}",
                    campaignId = campaignId,
                    questId = questId,
                    rosterId = "Q.${b.idx + 1}",
                    idx = b.idx,
                    text = b.text,
                    status = if (b.idx == 0) "ACTIVE" else "PENDING",
                    triggerType = trigType,
                    triggerRef = trigRef,
                    carryItem = b.rewardItem.ifBlank { b.requiredEntryItem }.takeIf { it.isNotBlank() },
                    routes = BeatMetaSpec(
                        beatType = b.beatType,
                        crawlTopology = b.crawlTopology,
                        targetRoomName = b.targetRoomName,
                        requiredEntryItem = b.requiredEntryItem,
                        rewardItem = b.rewardItem,
                        isClimax = b.isClimax
                    ).toJsonString()
                )
            )
        }

        for ((cIdx, c) in validated.clues.withIndex()) {
            val locMatch = dao.getLocations(campaignId).firstOrNull { it.name.equals(c.locationOrNpc, ignoreCase = true) }
            val npcMatch = dao.getNpcs(campaignId).firstOrNull { it.name.equals(c.locationOrNpc, ignoreCase = true) }
            dao.saveClue(
                ClueEntity(
                    id = "${questId}_C${cIdx + 1}",
                    campaignId = campaignId,
                    rosterId = "C${cIdx + 1}_B${c.beatIdx}",
                    questId = questId,
                    title = c.title,
                    text = c.text,
                    locationId = locMatch?.id ?: targetLoc?.id.orEmpty(),
                    npcId = npcMatch?.id.orEmpty(),
                    route = c.route,
                    pointsTo = validated.factionOrFaithName.ifBlank { validated.title }
                )
            )
        }

        NestedFlagsCodec.putArcMeta(
            flagsObj,
            ArcMetaSpec(
                questId = questId,
                arcTier = "SHORT_ARC",
                factionOrFaithName = validated.factionOrFaithName,
                discoveryState = ArcDiscoveryState.ACTIVE,
                deadlineDay = state.day + 8,
                onSuccess = validated.onSuccess,
                onFailure = validated.onFailure,
                onUnchecked = validated.onUnchecked
            )
        )
        // Assign round-robin voice archetype for any new NPC if created later
        NestedArcValidator.assignNextVoiceArchetype(flagsObj)
        dao.saveState(state.copy(flags = flagsObj.toString()))

        return validated
    }

    suspend fun generateDungeonCrawlForBeat(
        repo: StoryRepository,
        campaignId: String,
        quest: QuestEntity,
        step: QuestStepEntity,
        skin: CampaignSkin,
        llmCall: suspend (systemPrompt: String, userPrompt: String) -> String
    ): DungeonCrawlSpec {
        val dao = repo.storyDao
        val state = dao.getState(campaignId) ?: StoryStateEntity(campaignId)
        val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
        val arcMeta = NestedFlagsCodec.getArcMeta(flagsObj, quest.id) ?: ArcMetaSpec(quest.id)
        val beatMeta = BeatMetaSpec.fromRoutesColumn(step.routes)
        val siteLoc = dao.getLocations(campaignId).firstOrNull {
            it.id == step.triggerRef || it.name.equals(step.triggerRef, ignoreCase = true)
        } ?: dao.getLocations(campaignId).firstOrNull()

        val siteName = siteLoc?.name ?: "${quest.title} Site"
        val topology = beatMeta.crawlTopology

        val sysPrompt = "Design a Dungeon Crawl room layout for topology ${topology.name}. " +
            "Output ROOM: <name> | <description> | <enemyName> | <enemyCount> | <isObjective:true/false>."
        val userPrompt = trimPromptToTokenBudget(
            buildString {
                append("PARENT ARC: ${quest.title}\n")
                append("OBJECTIVE: ${step.text}\n")
                append("SITE: $siteName | TARGET ROOM: ${beatMeta.targetRoomName.ifBlank { "Inner Sanctum" }}\n")
                append("ENTRY STATE: ${arcMeta.entryState.name}\n")
                append("ENEMIES: ${skin.allEnemyNamesFlat().take(4).joinToString(", ")}\n")
            },
            MAX_CRAWL_GEN_INPUT_TOKENS
        )

        val rawText = runCatching { llmCall(sysPrompt, userPrompt) }.getOrDefault("")
        val parsedRooms = parseRoomLines(rawText)
        val rawSpec = DungeonCrawlSpec(
            questId = quest.id,
            stepId = step.id,
            siteLocationId = siteLoc?.id ?: "${campaignId}_SITE",
            siteName = siteName,
            topology = topology,
            objectiveText = step.text,
            targetRoomName = beatMeta.targetRoomName.ifBlank { "$siteName Sanctum" },
            rewardItem = beatMeta.rewardItem.ifBlank { step.carryItem.orEmpty() },
            isClimax = beatMeta.isClimax,
            rooms = parsedRooms
        )
        return NestedArcValidator.validateAndRepairCrawl(rawSpec)
    }

    /**
     * Generates the next beat's DungeonCrawlSpec one beat ahead between turns on the shared
     * single-engine queue, cancelling immediately if the player acts.
     */
    fun prefetchUpcomingCrawlBetweenTurns(
        scope: CoroutineScope,
        repo: StoryRepository,
        campaignId: String,
        skin: CampaignSkin,
        llmCall: suspend (systemPrompt: String, userPrompt: String) -> String
    ) {
        LlmEngineQueue.launchBetweenTurnPrefetch(scope) {
            val dao = repo.storyDao
            val state = dao.getState(campaignId) ?: return@launchBetweenTurnPrefetch
            val flagsObj = runCatching { JSONObject(state.flags) }.getOrDefault(JSONObject())
            val quests = dao.getQuests(campaignId).filter { it.status == "ACTIVE" }
            for (q in quests) {
                val steps = dao.getStepsForQuest(q.id).sortedBy { it.idx }
                val activeIdx = steps.indexOfFirst { it.status == "ACTIVE" || it.status == "PENDING" }
                if (activeIdx < 0 || activeIdx + 1 >= steps.size) continue
                val nextStep = steps[activeIdx + 1]
                val nextMeta = BeatMetaSpec.fromRoutesColumn(nextStep.routes)
                if (nextMeta.beatType != ArcBeatType.DUNGEON_CRAWL) continue
                if (NestedFlagsCodec.getPrefetchedCrawl(flagsObj, nextStep.id) != null) continue

                val spec = generateDungeonCrawlForBeat(repo, campaignId, q, nextStep, skin, llmCall)
                repo.updateStateFlags(campaignId) { latest, freshFlags ->
                    NestedFlagsCodec.putPrefetchedCrawl(freshFlags, spec)
                    latest
                }
                break
            }
        }
    }

    private fun parseHookBlocks(raw: String, factions: List<FactionEntity>, locs: List<LocationEntity>): List<ArcHookSpec> {
        if (raw.isBlank()) return emptyList()
        val hooks = mutableListOf<ArcHookSpec>()
        val blocks = raw.split(Regex("(?=HOOK:)", RegexOption.IGNORE_CASE)).map { it.trim() }.filter { it.startsWith("HOOK:", ignoreCase = true) }
        for (b in blocks.take(3)) {
            val map = NoteFormat.parseContent(b)
            val title = b.lineSequence().firstOrNull()?.substringAfter(":")?.trim().orEmpty()
            if (title.isBlank()) continue
            val faction = map["Faction"].orEmpty().ifBlank { factions.firstOrNull()?.name.orEmpty() }
            hooks.add(
                ArcHookSpec(
                    title = title,
                    rumorText = map["Rumor"].orEmpty().ifBlank { "Rumors tie $faction to $title." },
                    factionOrFaithName = faction,
                    targetLocationName = map["Location"].orEmpty().ifBlank { locs.firstOrNull()?.name.orEmpty() },
                    deadlineDays = map["Days"]?.toIntOrNull()?.coerceIn(4, 14) ?: 6,
                    onSuccess = WorldMutationSpec(factionName = faction, factionInfluenceDelta = -1, worldFactText = map["Success"].orEmpty().ifBlank { "$title was thwarted." }),
                    onFailure = WorldMutationSpec(factionName = faction, factionInfluenceDelta = 1, worldFactText = map["Failure"].orEmpty().ifBlank { "$title ended in defeat." }),
                    onUnchecked = WorldMutationSpec(factionName = faction, factionInfluenceDelta = 1, worldFactText = map["Unchecked"].orEmpty().ifBlank { "$faction achieved its aim in $title." })
                )
            )
        }
        return hooks
    }

    private fun defaultFallbackHooks(factions: List<FactionEntity>, locs: List<LocationEntity>): List<ArcHookSpec> {
        val locName = locs.firstOrNull()?.name ?: "Town Square"
        return factions.take(2).ifEmpty { listOf(FactionEntity("f_def", "", "F1", "Shadow Syndicate")) }.map { f ->
            ArcHookSpec(
                title = "Counter ${f.name}",
                rumorText = "Locals whisper that ${f.name} is making a move near $locName.",
                factionOrFaithName = f.name,
                targetLocationName = locName,
                deadlineDays = 7,
                onSuccess = WorldMutationSpec(factionName = f.name, factionInfluenceDelta = -1, worldFactText = "${f.name}'s scheme at $locName was stopped."),
                onFailure = WorldMutationSpec(factionName = f.name, factionInfluenceDelta = 1, worldFactText = "${f.name} consolidated power at $locName."),
                onUnchecked = WorldMutationSpec(factionName = f.name, factionInfluenceDelta = 1, worldFactText = "${f.name} achieved its goal near $locName unopposed.")
            )
        }
    }

    private fun parseShortArcSpec(
        raw: String,
        hookTitle: String,
        hookSummary: String,
        factionOrFaithName: String,
        locs: List<LocationEntity>,
        npcs: List<NpcEntity>
    ): ShortArcSpec {
        val beats = mutableListOf<ArcBeatDraft>()
        val clues = mutableListOf<ArcClueDraft>()
        var successFact = ""
        var failureFact = ""

        for (line in raw.lines().map { it.trim() }.filter { it.isNotEmpty() }) {
            when {
                line.startsWith("BEAT:", ignoreCase = true) -> {
                    val parts = line.substringAfter(":").split("|").map { it.trim() }
                    val bType = ArcBeatType.parse(parts.getOrNull(0))
                    beats.add(
                        ArcBeatDraft(
                            idx = beats.size,
                            beatType = bType,
                            text = parts.getOrNull(1).orEmpty().ifBlank { "Advance ${bType.name.lowercase()} step." },
                            targetLocationName = parts.getOrNull(2).orEmpty(),
                            targetNpcName = parts.getOrNull(3).orEmpty(),
                            requiredEntryItem = parts.getOrNull(4).orEmpty(),
                            rewardItem = parts.getOrNull(5).orEmpty(),
                            isClimax = bType == ArcBeatType.TURN_IN
                        )
                    )
                }
                line.startsWith("CLUE:", ignoreCase = true) -> {
                    val parts = line.substringAfter(":").split("|").map { it.trim() }
                    clues.add(
                        ArcClueDraft(
                            title = parts.getOrNull(0).orEmpty().ifBlank { "Lead" },
                            text = parts.getOrNull(1).orEmpty().ifBlank { hookSummary },
                            locationOrNpc = parts.getOrNull(2).orEmpty(),
                            beatIdx = parts.getOrNull(3)?.toIntOrNull() ?: 0
                        )
                    )
                }
                line.startsWith("SUCCESS:", ignoreCase = true) -> successFact = line.substringAfter(":").trim()
                line.startsWith("FAILURE:", ignoreCase = true) -> failureFact = line.substringAfter(":").trim()
            }
        }

        return ShortArcSpec(
            title = hookTitle,
            hookSummary = hookSummary,
            factionOrFaithName = factionOrFaithName,
            giverNpcName = npcs.firstOrNull()?.name.orEmpty(),
            startLocationName = locs.firstOrNull()?.name.orEmpty(),
            beats = beats,
            clues = clues,
            onSuccess = WorldMutationSpec(factionName = factionOrFaithName, factionInfluenceDelta = -1, worldFactText = successFact),
            onFailure = WorldMutationSpec(factionName = factionOrFaithName, factionInfluenceDelta = 1, worldFactText = failureFact),
            onUnchecked = WorldMutationSpec(factionName = factionOrFaithName, factionInfluenceDelta = 1, worldFactText = "$factionOrFaithName completed $hookTitle unopposed.")
        )
    }

    private fun parseRoomLines(raw: String): List<CrawlRoomSpec> {
        val rooms = mutableListOf<CrawlRoomSpec>()
        for (line in raw.lines().map { it.trim() }) {
            if (!line.startsWith("ROOM:", ignoreCase = true)) continue
            val parts = line.substringAfter(":").split("|").map { it.trim() }
            val idx = rooms.size + 1
            rooms.add(
                CrawlRoomSpec(
                    roomIdSuffix = "R$idx",
                    name = parts.getOrNull(0).orEmpty().ifBlank { "Chamber $idx" },
                    description = parts.getOrNull(1).orEmpty().ifBlank { "A dimly lit room." },
                    enemyName = parts.getOrNull(2).orEmpty(),
                    enemyCount = parts.getOrNull(3)?.toIntOrNull()?.coerceIn(0, 4) ?: 0,
                    isObjectiveRoom = parts.getOrNull(4)?.equals("true", ignoreCase = true) == true,
                    canBypassWhenDisguised = idx <= 2
                )
            )
        }
        return rooms
    }
}
