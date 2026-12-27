package com.dmgallery.campfire

import com.dmgallery.campfire.dnd.LayoutLab
import com.dmgallery.campfire.dnd.LayoutLabKind
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

fun ChatViewModel.loadCampaignState(campaignId: String) {
    scope.launch {
        var player = storyRepository.getPlayerState(campaignId)
        if (player == null) {
            val char = storyRepository.getCharacterEntity(campaignId)
            val sheet = char?.let { CharacterSheet.fromJson(JSONObject(it.json)) }
                ?: DndData.buildCharacterSheet(name = "Adventurer", baseClass = "Fighter", baseRace = "Human", level = 1)
            player = PlayerStateEntity(
                campaignId = campaignId,
                name = sheet.name.ifBlank { "Hero" },
                race = sheet.race.ifBlank { "Human" },
                className = sheet.cls.ifBlank { "Fighter" },
                level = sheet.level.coerceAtLeast(1),
                xp = sheet.xp,
                hpCurrent = if (sheet.hp > 0) sheet.hp else 20,
                hpMax = if (sheet.hpMax > 0) sheet.hpMax else 20,
                armorClass = if (sheet.ac > 0) sheet.ac else 14,
                str = sheet.abilities.getOrElse(0) { 14 },
                dex = sheet.abilities.getOrElse(1) { 12 },
                con = sheet.abilities.getOrElse(2) { 14 },
                intScore = sheet.abilities.getOrElse(3) { 10 },
                wis = sheet.abilities.getOrElse(4) { 10 },
                cha = sheet.abilities.getOrElse(5) { 10 },
                goldGp = sheet.gold.coerceAtLeast(10),
                inventoryJson = "[]"
            )
            storyRepository.savePlayerState(player)
        }
        activePlayerState = player

        // One-time cleanup: remove any old dummy "Oakhaven" mock seed from earlier versions
        val existingOakhaven = storyRepository.getSettlements(campaignId).filter {
            it.id.startsWith("mock_", ignoreCase = true) && it.name.equals("Oakhaven", ignoreCase = true)
        }
        for (oak in existingOakhaven) {
            storyRepository.deleteSettlementCascade(campaignId, oak.id)
        }

        activeSettlements = storyRepository.getSettlements(campaignId)
        activeJobs = storyRepository.getJobsForCampaign(campaignId)
        activeShops = storyRepository.getShopsForCampaign(campaignId)
        syncCampaignCompanions(campaignId)

        // Restore mid-conversation, mid-combat, and room-lockout UI state on restart
        val storyState = storyRepository.getState(campaignId)
        val flagsObj = runCatching { JSONObject(storyState?.flags.orEmpty()) }.getOrDefault(JSONObject())
        val convState = NestedFlagsCodec.getConversationState(flagsObj)
        if (convState.mode == ChatInteractionMode.CONVERSATION && !convState.activeNpcName.isNullOrBlank()) {
            activeConversationNpcName = convState.activeNpcName
            restoreConversationBubbles(convState)
            conversationCardExpanded = true
        } else {
            activeConversationNpcName = null
            conversationBubbles.clear()
        }
        presentSceneNpcs = storyRepository.getPresentNpcsAtCurrentLocation(campaignId)
        val resolvedRoomMap = if (walkableExplorationEnabled) {
            resolveOrCreatePersistentRoomMap(
                campaignId = campaignId,
                storyRepository = storyRepository,
                campaignDao = campaignDao
            )
        } else null
        clearMapMoveAnimations()
        activeRoomMap = resolvedRoomMap
        walkMapMessage = ""
        activeTroopEngagement = NestedFlagsCodec.getTroopEngagement(flagsObj)
        val troopTownId = activeTroopEngagement?.townMapId
            ?: resolvedRoomMap?.takeIf { com.dmgallery.campfire.dnd.DndTownMapGenerator.isTownMapType(it.roomType) }?.mapId
        activeTownTroops = if (walkableExplorationEnabled && troopTownId != null) {
            storyRepository.getTroopsForTownMap(campaignId, troopTownId)
        } else {
            emptyList()
        }

        combatState = CombatState.EMPTY
        turnState = TurnState()
        canYieldCurrentFight = false
        playerFallen = false
        pendingLoot = null
        pendingLevelUp = null
        val savedCombatObj = flagsObj.optJSONObject("combatState")
        if (savedCombatObj != null) {
            val restoredCombat = runCatching { CombatState.fromJson(savedCombatObj) }.getOrNull()
            if (restoredCombat != null && restoredCombat.active) {
                combatState = restoredCombat
                val savedTurnObj = flagsObj.optJSONObject("turnState")
                if (savedTurnObj != null) {
                    runCatching { TurnState.fromJson(savedTurnObj) }.getOrNull()?.let { turnState = it }
                }
                syncRoomMapFromCombatState(restoredCombat)
                refreshCanYieldFlag()
            }
        }
        val restoredTravel = TravelProgress.fromJson(NestedFlagsCodec.getTravelProgressJson(flagsObj))
        val restoredPursuit = ActivePursuit.fromJson(NestedFlagsCodec.getActivePursuitJson(flagsObj))
        activeTravelProgress = restoredTravel
        activePursuerNpcIds = restoredPursuit.pursuers.map { it.npcId }.toSet()
        activeLocalPursuitSummary = when (restoredPursuit.pursuers.size) {
            0 -> ""
            1 -> "${restoredPursuit.pursuers.first().name} is right behind you!"
            else -> "${restoredPursuit.pursuers.size} pursuers closing in behind you!"
        }
        val savedSummary = currentChatId.takeIf { it.isNotBlank() }
            ?.let { chatDao.getById(it)?.summary?.trim() }
            .orEmpty()
        dndOverlay = when {
            combatState.active -> DndOverlay.Combat
            !activeConversationNpcName.isNullOrBlank() -> {
                val npcId = storyRepository.getNpcs(campaignId)
                    .firstOrNull { it.name.equals(activeConversationNpcName, ignoreCase = true) }?.id.orEmpty()
                DndOverlay.Dialogue(npcId, activeConversationNpcName.orEmpty())
            }
            dndOverlay is DndOverlay.Result -> dndOverlay
            savedSummary.isNotBlank() && campaignId !in shownRecapCampaignIds -> {
                shownRecapCampaignIds.add(campaignId)
                DndOverlay.Result("Previously on...", savedSummary)
            }
            else -> DndOverlay.None
        }
        refreshHudStatus(campaignId)
    }
}

suspend fun ChatViewModel.syncCampaignCompanions(campaignId: String) {
    val kbId = campaignKbId(campaignId)
    val allNotes = kbEntryDao.getAllForKb(kbId)
    val companionNotes = allNotes.filter { note ->
        val isNpc = note.topic.equals("NPCs", ignoreCase = true) || note.topic.equals("NPC", ignoreCase = true)
        if (!isNpc) return@filter false
        val fields = NoteFormat.parseContent(note.content)
        val compFlag = fields["Companion"]?.trim()?.lowercase().orEmpty()
        val role = fields["Role"]?.trim()?.lowercase().orEmpty()
        val status = fields["Status"]?.trim()?.lowercase().orEmpty()
        !status.contains("dead") && !status.contains("detained") && (compFlag.startsWith("yes") || compFlag == "true" || role.contains("companion"))
    }
    if (companionNotes.isEmpty()) return
    val playerLevel = sheet?.level ?: activePlayerState?.level ?: 5
    for (note in companionNotes) {
        val fields = NoteFormat.parseContent(note.content)
        val templateHint = fields["Role"].orEmpty().ifBlank { "Guard" }
        val statsText = fields["Stats"].orEmpty()
        turnState = CombatTurns.addCompanion(
            turn = turnState,
            name = note.title,
            template = templateHint,
            level = playerLevel,
            statsText = statsText
        )
    }
}

fun ChatViewModel.modifyHeroHp(delta: Int) {
    val hero = activePlayerState ?: return
    scope.launch {
        val newHp = (hero.hpCurrent + delta).coerceIn(0, hero.hpMax)
        val updated = hero.copy(hpCurrent = newHp)
        storyRepository.savePlayerState(updated)
        activePlayerState = updated
    }
}

fun ChatViewModel.modifyHeroGold(deltaGp: Int) {
    val hero = activePlayerState ?: return
    scope.launch {
        val newGold = (hero.goldGp + deltaGp).coerceAtLeast(0)
        val updated = hero.copy(goldGp = newGold)
        storyRepository.savePlayerState(updated)
        activePlayerState = updated
    }
}

fun ChatViewModel.acceptStoryProposal(proposalId: String) {
    val campId = currentCampaignId ?: return
    scope.launch {
        storyRepository.acceptProposal(campId, proposalId)
    }
}

fun ChatViewModel.rejectStoryProposal(proposalId: String) {
    val campId = currentCampaignId ?: return
    scope.launch {
        storyRepository.rejectProposal(campId, proposalId)
    }
}

fun ChatViewModel.selectCampaign(id: String?) {
    selectedCampaignId = id
    showDmChatScreen = false
    campaignChats = emptyList()
    campaignChatsJob?.cancel()
    if (id != null) loadCampaignState(id) else {
        activePlayerState = null
        activeRoomMap = null
        activeTownTroops = emptyList()
        activeTroopEngagement = null
        walkMapMessage = ""
        activeSettlements = emptyList()
        activeJobs = emptyList()
        activeShops = emptyList()
        combatState = CombatState.EMPTY
        turnState = TurnState()
        canYieldCurrentFight = false
        playerFallen = false
        pendingLoot = null
        pendingLevelUp = null
    }
    if (id != null) {
        scope.launch {
            val openRes = storyRepository.openCampaign(id)
            if (!openRes.ok) {
                status = openRes.errorMessage.ifBlank { "Could not open campaign." }
                return@launch
            }
            val c = campaignDao.getById(id)
            if (c != null) {
                CampaignAliasResolver.loadFromCampaign(c)
            }
        }
        campaignChatsJob = scope.launch {
            chatDao.observeForCampaign(id).collect { campaignChats = it }
        }
    }
}

fun ChatViewModel.saveCampaign(existingId: String?, name: String, premise: String) {
    if (name.isBlank()) return
    scope.launch {
        try {
            val now = System.currentTimeMillis()
            val existing = existingId?.let { campaignDao.getById(it) }
            campaignDao.save(
                CampaignEntity(
                    id = existing?.id ?: UUID.randomUUID().toString(),
                    name = name.trim(),
                    premise = premise.trim(),
                    buildState = existing?.buildState.orEmpty(),
                    canonJson = existing?.canonJson.orEmpty(),
                    skinJson = existing?.skinJson.orEmpty(),
                    createdAt = existing?.createdAt ?: now,
                    updatedAt = now
                )
            )
        } catch (t: Throwable) {
            status = "Could not save campaign: ${t.message}"
        }
    }
}

fun ChatViewModel.deleteCampaign(id: String) {
    scope.launch {
        try {
            messageDao.deleteForCampaign(id)
            chatDao.deleteForCampaign(id)
            kbEntryDao.deleteAllForKb(campaignKbId(id))
            relationDao.deleteAllForKb(campaignKbId(id))
            storyRepository.clearStoryData(id)
            storyRepository.deleteRoomMapsForCampaign(id)
            storyRepository.deleteTroopsForCampaign(id)
            if (currentCampaignId == id) {
                currentCampaignId = null
                activeRoomMap = null
                activeTownTroops = emptyList()
                activeTroopEngagement = null
                walkMapMessage = ""
                currentProfileId = "general"
                currentChatId = UUID.randomUUID().toString()
                messages.clear()
                engine?.let { eng ->
                    conversation?.close()
                    conversation = newConversation(eng)
                }
            }
            storyRepository.deleteCharacterForCampaign(id)
            campaignDao.delete(id)
            if (selectedCampaignId == id) selectedCampaignId = null
        } catch (t: Throwable) {
            status = "Could not delete campaign: ${t.message}"
        }
    }
}

fun ChatViewModel.startCampaignSession(campaignId: String, profileId: String) {
    if (busy || !ready) return
    currentChatId = UUID.randomUUID().toString()
    currentCampaignId = campaignId
    currentProfileId = profileId
    messages.clear()
    watchSheet(campaignId)
    loadCampaignState(campaignId)
    busy = true
    scope.launch {
        try {
            val profile = profileDao.getById(profileId) ?: return@launch
            LlmEngineQueue.runExclusive {
                conversation?.close()
                conversation = null
                val e = ensureEngine(vision = LlmEngineManager.VisionRequirement.TEXT_ONLY)
                conversation = newConversation(e, emptyList(), profileId)
            }
            status = "Ready"
        } catch (t: Throwable) {
            status = "Could not start session: ${t.message}"
        } finally {
            busy = false
        }
    }
}

/**
 * Dev-only launcher (gated behind [EpisodeRunner.isDebugBuild] in UI):
 * builds a fresh minimal campaign, runs the normal [EpisodeRunner.startEpisode] path with
 * `defaultFallback` text (`filledTexts = emptyMap()`, no Session 0, no Gemma), creates a chat
 * with the opening hook, and opens it directly.
 */
private fun devRogueSheet(): CharacterSheet = DndData.buildCharacterSheet(
    name = "Kaelen",
    baseClass = "Rogue",
    baseRace = "Human",
    level = 4,
    background = "Criminal",
    feats = listOf("Alert")
)

fun ChatViewModel.launchDevEpisodeSkeleton(
    skeleton: EpisodeSkeleton,
    onOpened: (chatId: String) -> Unit
) {
    if (busy) return
    busy = true
    scope.launch {
        var chatIdToOpen: String? = null
        try {
            val now = System.currentTimeMillis()
            val cid = "dev_ep_${UUID.randomUUID().toString().take(8)}"
            val title = "[DEV] ${skeleton.titleField.defaultFallback.ifBlank { skeleton.skeletonId }}"
            val hook = skeleton.hookField.defaultFallback.ifBlank { "The episode begins." }

            campaignDao.save(
                CampaignEntity(
                    id = cid,
                    name = title,
                    premise = hook,
                    buildState = "",
                    createdAt = now,
                    updatedAt = now
                )
            )
            storyRepository.createCampaignWorld(
                campaignId = cid,
                initialState = StoryStateEntity(campaignId = cid, day = 1, minuteOfDay = 1200),
                sheet = devRogueSheet()
            )

            // Normal EpisodeRunner.startEpisode path with defaultFallback text (0 LLM calls)
            EpisodeRunner.startEpisode(
                repo = storyRepository,
                campaignId = cid,
                skeleton = skeleton,
                filledTexts = emptyMap()
            )

            val chatId = UUID.randomUUID().toString()
            chatDao.save(
                ChatEntity(
                    id = chatId,
                    title = title,
                    profileId = DM_PROFILE_ID,
                    createdAt = now,
                    updatedAt = now,
                    campaignId = cid
                )
            )
            messageDao.save(
                MessageEntity(
                    id = UUID.randomUUID().toString(),
                    chatId = chatId,
                    fromUser = false,
                    text = hook,
                    stats = "Episode",
                    createdAt = now + 1
                )
            )

            selectCampaign(cid)
            chatIdToOpen = chatId
        } catch (t: Throwable) {
            status = "Dev episode launch failed: ${t.message}"
        } finally {
            busy = false
        }
        chatIdToOpen?.let { id ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                onOpened(id)
            }
        }
    }
}

/**
 * Dev-only launcher for a 2-town, 2-faction open-world campaign with initial faction goals seeded
 * via [SeasonEngine.ensureInitialSeasons]. Strictly debug-only, 0 LLM calls.
 */
fun ChatViewModel.launchDevFactionSeason(
    onOpened: (chatId: String) -> Unit
) {
    if (busy) return
    busy = true
    scope.launch {
        var chatIdToOpen: String? = null
        try {
            val now = System.currentTimeMillis()
            val cid = "dev_fac_${UUID.randomUUID().toString().take(8)}"
            val title = "[DEV] Faction Frontier Town"
            val intro = "Rain taps the cobblestones of Oakhaven Square while riders arrive with urgent word from the harbor and the north road."

            campaignDao.save(
                CampaignEntity(
                    id = cid,
                    name = title,
                    premise = intro,
                    buildState = "",
                    createdAt = now,
                    updatedAt = now
                )
            )
            storyRepository.createCampaignWorld(
                campaignId = cid,
                initialState = StoryStateEntity(
                    campaignId = cid,
                    schemaVersion = 2,
                    day = 1,
                    minuteOfDay = 540,
                    currentLocationId = "${cid}_oakhaven"
                ),
                sheet = devRogueSheet(),
                locations = listOf(
                    LocationEntity(
                        id = "${cid}_oakhaven",
                        campaignId = cid,
                        rosterId = "L1",
                        name = "Oakhaven Square",
                        baseDescription = "A bustling harbor town square framed by timber warehouses.",
                        visited = true,
                        firstVisitedDay = 1
                    ),
                    LocationEntity(
                        id = "${cid}_millbrook",
                        campaignId = cid,
                        rosterId = "L2",
                        name = "Millbrook Crossing",
                        baseDescription = "A quiet riverside crossing two hours inland from the harbor.",
                        visited = false
                    )
                ),
                edges = listOf(
                    LocationEdgeEntity("${cid}_e1", cid, "${cid}_oakhaven", "${cid}_millbrook", travelMinutes = 120),
                    LocationEdgeEntity("${cid}_e2", cid, "${cid}_millbrook", "${cid}_oakhaven", travelMinutes = 120)
                ),
                factions = listOf(
                    FactionEntity(
                        id = "${cid}_fac_watch",
                        campaignId = cid,
                        rosterId = "F1",
                        name = "Oakhaven Watch",
                        standing = 1,
                        ideology = "Civic law and harbor defense",
                        influence = "Moderate",
                        goals = "Purge raiders from Millbrook Crossing and hold the harbor",
                        rivals = "Dockside Syndicate"
                    ),
                    FactionEntity(
                        id = "${cid}_fac_syndicate",
                        campaignId = cid,
                        rosterId = "F2",
                        name = "Dockside Syndicate",
                        standing = 0,
                        ideology = "Smuggling and back-alley leverage",
                        influence = "Moderate",
                        goals = "Seize control of Oakhaven warehouses through shadow leverage",
                        rivals = "Oakhaven Watch"
                    )
                ),
                npcs = listOf(
                    NpcEntity(
                        id = "${cid}_npc_warden",
                        campaignId = cid,
                        rosterId = "N1",
                        name = "Captain Helga",
                        factionId = "${cid}_fac_watch",
                        homeLocationId = "${cid}_oakhaven",
                        lastSeenLocationId = "${cid}_oakhaven",
                        metState = "MET",
                        attitude = 1,
                        status = "ALIVE",
                        role = "Watch Captain",
                        personality = "Direct and watchful."
                    ),
                    NpcEntity(
                        id = "${cid}_npc_broker",
                        campaignId = cid,
                        rosterId = "N2",
                        name = "Vesper Cole",
                        factionId = "${cid}_fac_syndicate",
                        homeLocationId = "${cid}_oakhaven",
                        lastSeenLocationId = "${cid}_oakhaven",
                        metState = "MET",
                        attitude = 0,
                        status = "ALIVE",
                        role = "Harbor Broker",
                        personality = "Smooth-talking and pragmatic."
                    )
                ),
                settlements = listOf(
                    SettlementEntity(
                        id = "${cid}_set_oakhaven",
                        campaignId = cid,
                        name = "Oakhaven Square",
                        type = "Town",
                        region = "Harbor Coast",
                        controllingFaction = "Oakhaven Watch",
                        description = "A bustling harbor town square framed by timber warehouses."
                    ),
                    SettlementEntity(
                        id = "${cid}_set_millbrook",
                        campaignId = cid,
                        name = "Millbrook Crossing",
                        type = "Village",
                        region = "North River",
                        controllingFaction = "Dockside Syndicate",
                        description = "A quiet riverside crossing two hours inland from the harbor."
                    )
                )
            )

            SeasonEngine.ensureInitialSeasons(storyRepository, cid)

            val chatId = UUID.randomUUID().toString()
            chatDao.save(
                ChatEntity(
                    id = chatId,
                    title = title,
                    profileId = DM_PROFILE_ID,
                    createdAt = now,
                    updatedAt = now,
                    campaignId = cid
                )
            )
            messageDao.save(
                MessageEntity(
                    id = UUID.randomUUID().toString(),
                    chatId = chatId,
                    fromUser = false,
                    text = intro,
                    stats = "OpenWorld",
                    createdAt = now + 1
                )
            )

            selectCampaign(cid)
            chatIdToOpen = chatId
        } catch (t: Throwable) {
            status = "Dev faction town launch failed: ${t.message}"
        } finally {
            busy = false
        }
        chatIdToOpen?.let { id ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                onOpened(id)
            }
        }
    }
}

/**
 * Dev-only Layout Lab launcher: creates a minimal campaign with the generated sample maps saved
 * in RoomMapDao, then opens the normal walkable DndWorldScreen on floor 1.
 */
fun ChatViewModel.launchLayoutLabSample(
    kind: LayoutLabKind,
    seed: Long,
    onOpened: (chatId: String) -> Unit
) {
    if (busy) return
    busy = true
    scope.launch {
        var chatIdToOpen: String? = null
        try {
            val now = System.currentTimeMillis()
            val cid = "dev_lab_${UUID.randomUUID().toString().take(8)}"
            val locId = "lab_${kind.name.lowercase()}"
            val title = "[DEV LAB] ${kind.label}"
            val sample = LayoutLab.generate(kind, seed, campaignId = cid, locationId = locId)

            campaignDao.save(
                CampaignEntity(
                    id = cid,
                    name = title,
                    premise = "Layout Lab sample: ${kind.limitation}",
                    buildState = "",
                    createdAt = now,
                    updatedAt = now
                )
            )
            val flags = JSONObject().also { NestedFlagsCodec.setActiveRoomMapId(it, sample.floors.first().mapId) }
            storyRepository.createCampaignWorld(
                campaignId = cid,
                initialState = StoryStateEntity(
                    campaignId = cid,
                    day = 1,
                    minuteOfDay = 1200,
                    currentLocationId = locId,
                    flags = flags.toString()
                ),
                sheet = devRogueSheet(),
                locations = listOf(
                    LocationEntity(
                        id = locId,
                        campaignId = cid,
                        rosterId = "layout_lab",
                        name = kind.label,
                        region = "Dev Layout Lab sample",
                        baseDescription = kind.limitation,
                        visited = true,
                        firstVisitedDay = 1,
                        layoutType = "",
                        dangerLevel = 0
                    )
                )
            )
            for (floor in sample.floors) {
                storyRepository.saveRoomMap(floor.toEntity())
            }

            val chatId = UUID.randomUUID().toString()
            chatDao.save(
                ChatEntity(
                    id = chatId,
                    title = title,
                    profileId = DM_PROFILE_ID,
                    createdAt = now,
                    updatedAt = now,
                    campaignId = cid
                )
            )
            messageDao.save(
                MessageEntity(
                    id = UUID.randomUUID().toString(),
                    chatId = chatId,
                    fromUser = false,
                    text = "Layout Lab sample: ${kind.label} (seed $seed).\n${kind.limitation}",
                    stats = "Dev",
                    createdAt = now + 1
                )
            )
            selectCampaign(cid)
            chatIdToOpen = chatId
        } catch (t: Throwable) {
            status = "Layout Lab open failed: ${t.message}"
        } finally {
            busy = false
        }
        chatIdToOpen?.let { id ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                onOpened(id)
            }
        }
    }
}
