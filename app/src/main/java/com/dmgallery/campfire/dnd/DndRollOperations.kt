package com.dmgallery.campfire

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

fun ChatViewModel.performRoll(
    rollRequest: String,
    mode: RollMode,
    difficulty: Difficulty = Difficulty.MEDIUM,
    actionContext: String = ""
) {
    if (busy || rollInFlight) return
    val resolved = RollEngine.modifierFor(sheet, rollRequest)
    val cid = currentCampaignId
    if (cid == null) {
        val rollResult = RollEngine.resolveSync(resolved, difficulty, mode)
        val rollTag = RollEngine.resultMessage(rollResult)
        val cardMsg = if (actionContext.isNotBlank()) "$actionContext\n\n$rollTag" else rollTag
        val dmMsg = RollEngine.dmMessage(rollResult, actionContext)
        send(dmMsg, cardMsg)
    } else {
        rollInFlight = true
        scope.launch {
            val rollResult = RollEngine.resolveAndReport(
                repo = storyRepository,
                campaignId = cid,
                rollKey = resolved.label.lowercase(),
                resolved = resolved,
                difficulty = difficulty,
                mode = mode,
                sheet = sheet
            )
            val rollTag = RollEngine.resultMessage(rollResult)
            val cardMsg = if (actionContext.isNotBlank()) "$actionContext\n\n$rollTag" else rollTag
            val dmMsg = try {
                resolveCampaignRollMessage(cid, rollResult, actionContext)
            } catch (_: Throwable) {
                RollEngine.dmMessage(rollResult, actionContext)
            } finally {
                rollInFlight = false
            }
            send(dmMsg, cardMsg)
        }
    }
}

suspend fun ChatViewModel.detectCampaignArchetype(campaignId: String, allNotes: List<KbEntryEntity>): String {
    val camp = campaignDao.getById(campaignId)
    if (camp != null && camp.buildState.isNotBlank()) {
        CampaignAliasResolver.loadFromBuildState(camp.id, camp.buildState)
        try {
            val st = JSONObject(camp.buildState)
            val knobsObj = st.optJSONObject("knobs")
            if (knobsObj != null) {
                val drive = knobsObj.optString("drive")
                if (drive.isNotBlank()) return drive
            }
            val plan = BuildPlan.fromJson(st.optJSONObject("plan"))
            if (plan.drive.isNotBlank() && plan.drive != "hidden answer") return plan.drive
            val arch = st.optString("archetype")
            if (arch.isNotBlank()) return arch
            if (plan.isEscapeOrSiege) return "threat clock"
            if (plan.isMystery) return "hidden answer"
            if (plan.isDungeon) return "dungeon"
            if (plan.isOpenWorld) return "hidden answer"
        } catch (_: Throwable) {}
    }
    if (allNotes.any { it.title.equals("Escape State", ignoreCase = true) }) return "threat clock"
    val premise = camp?.premise.orEmpty()
    return CampaignBuilder.classifyPremise(premise)
}

fun ChatViewModel.extractSceneContext(allNotes: List<KbEntryEntity>): Triple<String, List<String>, List<String>> {
    val sceneEntry = allNotes.firstOrNull {
        it.topic.equals("Scene", ignoreCase = true) || it.title.equals("Current Scene", ignoreCase = true)
    }
    val sceneFields = if (sceneEntry != null) NoteFormat.parseContent(sceneEntry.content) else emptyMap()
    val currentLocation = sceneFields["Location"].orEmpty().trim()
    val presentNpcs = sceneFields["Present"].orEmpty()
        .split(",", ";", "and", "&")
        .map { it.trim().substringBefore("(").trim() }
        .filter { it.isNotBlank() && !it.equals("Player", ignoreCase = true) && !it.equals(sheet?.name.orEmpty(), ignoreCase = true) }

    val locNote = allNotes.firstOrNull {
        (it.topic.equals("Locations", ignoreCase = true) || it.topic.equals("Location", ignoreCase = true)) &&
        currentLocation.isNotBlank() &&
        (it.title.equals(currentLocation, ignoreCase = true) ||
         it.title.contains(currentLocation, ignoreCase = true) ||
         currentLocation.contains(it.title, ignoreCase = true))
    }
    val connectedLocations = if (locNote != null) {
        NoteFormat.parseContent(locNote.content)["Connected to"].orEmpty()
            .split(",", ";", "->")
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.equals(currentLocation, ignoreCase = true) }
    } else {
        allNotes.filter {
            (it.topic.equals("Locations", ignoreCase = true) || it.topic.equals("Location", ignoreCase = true)) &&
            !it.title.equals(currentLocation, ignoreCase = true)
        }.map { it.title }.take(2)
    }
    return Triple(currentLocation, presentNpcs, connectedLocations)
}

suspend fun ChatViewModel.triggerWaveEncounter(allNotes: List<KbEntryEntity>, waveEnemy: String) {
    if (combatState.active) return
    val pairs = CombatEngine.parseEncounterTag("[ENCOUNTER: $waveEnemy]").ifEmpty {
        listOf(CampaignAliasResolver.defaultMinionName() to 2)
    }
    val namedNpcList = allNotes.map { it.title }
    val (sceneLoc, sceneDesc, npcStats) = extractSceneAndNpcStats(allNotes, sheet?.level ?: 1)
    beginOrUpdateCombatOnActiveMap(
        encounterPairs = pairs,
        npcStatsMap = npcStats,
        namedNpcList = namedNpcList,
        sceneLocation = sceneLoc,
        sceneDescription = sceneDesc
    )
}

suspend fun ChatViewModel.applyRollMechanics(
    campaignId: String,
    kbId: String,
    allNotes: List<KbEntryEntity>,
    currentLocation: String,
    presentNpcs: List<String>,
    consequence: RollConsequence?
): Pair<List<String>, String?> {
    if (consequence == null) return emptyList<String>() to null
    val summary = mutableListOf<String>()
    var waveNote: String? = null

    var currentSheet = sheet ?: ensureSheet(campaignId)
    var sheetModified = false

    if (consequence.hpDelta != 0 && currentSheet != null) {
        val oldHp = currentSheet.hp
        currentSheet = currentSheet.withHpChange(consequence.hpDelta)
        if (currentSheet.hp != oldHp) {
            sheetModified = true
            summary.add("HP $oldHp -> ${currentSheet.hp}")
            if (currentSheet.hp == 0) {
                summary.add("UNCONSCIOUS (0 HP — death saves required)")
            }
        }
    }

    if (consequence.lostSupply && currentSheet != null) {
        val supplyItem = currentSheet.inventory.firstOrNull {
            val n = it.name.lowercase()
            n.contains("ammo") || n.contains("med") || n.contains("kit") || n.contains("ration") ||
            n.contains("bandage") || n.contains("torch") || n.contains("battery") || n.contains("supply")
        } ?: currentSheet.inventory.lastOrNull()

        if (supplyItem != null) {
            CharacterSheet.parseItem(supplyItem.name)?.let { parsed ->
                currentSheet = currentSheet!!.withoutItem(parsed)
                sheetModified = true
                summary.add("Lost 1x ${supplyItem.name}")
            }
        } else if (currentSheet.gold > 0) {
            currentSheet = currentSheet.copy(gold = (currentSheet.gold - 1).coerceAtLeast(0))
            sheetModified = true
            summary.add("Lost 1 resource")
        }
    }

    if (sheetModified && currentSheet != null) {
        sheet = currentSheet
        storyRepository.saveCharacterSheet(campaignId, currentSheet)
        if (consequence.hpDelta != 0 && campaignId.isNotBlank()) {
            val stNow = storyRepository.getState(campaignId)
            storyRepository.saveEvent(
                StoryEventEntity(
                    id = "hp_${UUID.randomUUID().toString().take(8)}",
                    campaignId = campaignId,
                    day = stNow?.day ?: 1,
                    minute = stNow?.minuteOfDay ?: 480,
                    type = "HP_CHANGED",
                    payload = "Roll consequence (${consequence.label}): HP ${if (consequence.hpDelta > 0) "+${consequence.hpDelta}" else "${consequence.hpDelta}"} -> ${currentSheet.hp}/${currentSheet.hpMax}.",
                    source = "APP",
                    applied = true
                )
            )
        }
    }

    if (consequence.attitudeDelta != 0) {
        val allNpcs = storyRepository.getNpcs(campaignId)
        val curLocId = storyRepository.getState(campaignId)?.currentLocationId.orEmpty()
        val targetNpc = allNpcs.firstOrNull { npc ->
            presentNpcs.any { p -> npc.name.contains(p, ignoreCase = true) || p.contains(npc.name, ignoreCase = true) }
        } ?: allNpcs.firstOrNull { npc ->
            curLocId.isNotBlank() && (npc.lastSeenLocationId == curLocId || (npc.lastSeenLocationId.isBlank() && npc.homeLocationId == curLocId))
        }

        if (targetNpc != null) {
            val oldScore = targetNpc.attitude
            storyRepository.recordConsequenceEvent(
                campaignId = campaignId,
                spec = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceSpec(
                    type = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.SOCIAL_SHIFT,
                    summary = "${targetNpc.name}'s attitude shifted after a roll (${if (consequence.attitudeDelta > 0) "+${consequence.attitudeDelta}" else "${consequence.attitudeDelta}"}).",
                    targetNpcId = targetNpc.id,
                    locationId = curLocId,
                    explicitTargetAttitudeDelta = consequence.attitudeDelta,
                    allowWitnesses = false,
                    countAsFriction = consequence.attitudeDelta <= -2
                )
            )
            val newScore = storyRepository.getNpcs(campaignId).firstOrNull { it.id == targetNpc.id }?.attitude ?: oldScore
            summary.add("${targetNpc.name} Attitude ${NoteFormat.attitudeText(oldScore)} -> ${NoteFormat.attitudeText(newScore)}")
        }
    }

    if (!consequence.timeAdvance.isNullOrBlank()) {
        storyRepository.advanceTime(campaignId, "search", minutesOverride = 15)
        summary.add("Time advanced (${consequence.timeAdvance})")
    }

    if (consequence.clockTicks > 0) {
        // Clock progress has one authority (StoryRepository.tickWorldClock), which also
        // mirrors the Escape/World State notes. Never tick the note text separately.
        val (stageAdvanced, _, waveEnemies) = storyRepository.tickWorldClock(campaignId, consequence.clockTicks)
        if (stageAdvanced && consequence.triggersWaveCheck) {
            var shouldTriggerWave = false
            storyRepository.updateStateFlags(campaignId) { state, flagsObj ->
                val turnCount = flagsObj.optInt("turnCount", 0)
                val lastWaveTurn = flagsObj.optInt("lastWaveTurn", -99)
                val turnsSinceLastWave = turnCount - lastWaveTurn
                val isThreatClock = (state.clockUnit == "turns") || (flagsObj.optString("drive") == "threat clock")

                val locLower = currentLocation.lowercase()
                val isCivilArea = locLower.contains("tavern") || locLower.contains("inn") ||
                        locLower.contains("shop") || locLower.contains("exchange") ||
                        locLower.contains("market") || locLower.contains("settlement") ||
                        locLower.contains("town") || locLower.contains("dustfall")

                // Pacing guard: No wave encounters in first 4 turns, none in civil settlements, min 6 turns gap, and only for threat clocks
                if (isThreatClock && turnCount >= 4 && !isCivilArea && turnsSinceLastWave >= 6) {
                    flagsObj.put("lastWaveTurn", turnCount)
                    shouldTriggerWave = true
                }
                state
            }
            if (shouldTriggerWave) {
                val wave = waveEnemies ?: CampaignAliasResolver.defaultMinionName()
                triggerWaveEncounter(allNotes, wave)
                waveNote = "[ESCAPE CLOCK STAGE ADVANCED — Wave triggered ($wave). Narrate incoming wave breach and include [ENCOUNTER: $wave]!]"
            }
        }
        summary.add("Clock +${consequence.clockTicks} turn(s)")
    }

    return summary to waveNote
}

suspend fun ChatViewModel.resolveCampaignRollMessage(
    campaignId: String,
    rollResult: RollResult,
    actionContext: String
): String {
    val kbId = campaignKbId(campaignId)
    val allNotes = kbEntryDao.getAllForKb(kbId)
    val archetype = detectCampaignArchetype(campaignId, allNotes)
    val (currentLocation, presentNpcs, connectedLocations) = extractSceneContext(allNotes)

    val dbClues = storyRepository.getClues(campaignId)
    val clues = if (dbClues.isNotEmpty()) {
        val locNameById = storyRepository.getLocations(campaignId).associate { it.id to it.name }
        val npcNameById = storyRepository.getNpcs(campaignId).associate { it.id to it.name }
        dbClues.map { c ->
            TrackedClue(
                title = c.title,
                text = c.text,
                location = locNameById[c.locationId] ?: npcNameById[c.npcId] ?: "",
                route = c.route,
                pointsTo = c.pointsTo,
                found = c.found
            )
        }
    } else {
        val clueTrailNote = allNotes.firstOrNull { it.title.equals("Clue Trail", ignoreCase = true) }
        if (clueTrailNote != null) ClueTracker.parseClueTrail(clueTrailNote.content) else emptyList()
    }

    val isInvestigative = ClueTracker.isInvestigativeCheck(rollResult.resolved.label, actionContext)
    val nextClue = ClueTracker.pickNextUnrevealedClue(
        clues = clues,
        currentLocation = currentLocation,
        presentNpcs = presentNpcs,
        skill = rollResult.resolved.label,
        actionContext = actionContext
    )

    val nothingHiddenHere = isInvestigative && clues.isNotEmpty() && nextClue == null
    if (nothingHiddenHere) {
        return RollEngine.buildRollMessageWithDirective(
            r = rollResult,
            actionContext = actionContext,
            nothingHiddenHere = true
        )
    }

    val tier = rollResult.outcomeTier
    var revealedClue: TrackedClue? = null

    if (nextClue != null && (tier == RollOutcomeTier.CRIT_SUCCESS || tier == RollOutcomeTier.SUCCESS || tier == RollOutcomeTier.NEAR_MISS)) {
        revealedClue = nextClue
        if (campaignId.isNotBlank()) {
            storyRepository.markClueFound(campaignId, nextClue.title)
        }
    }

    val rawConsequence = RollConsequenceMenu.pick(
        genre = archetype,
        tier = tier,
        skill = rollResult.resolved.label,
        minionNameOverride = CampaignAliasResolver.defaultMinionName()
    )
    // Reconcile NEAR_MISS: never apply HP loss on a plain miss; if NEAR_MISS has no partial-success
    // objective achieved, drop HP damage so total miss + HP cost can never happen.
    val consequence = if (tier == RollOutcomeTier.NEAR_MISS && rawConsequence != null && rawConsequence.hpDelta < 0 && revealedClue == null && isInvestigative) {
        rawConsequence.copy(
            hpDelta = 0,
            label = "Time passes",
            narrative = "The attempt takes longer than expected and costs valuable time.",
            timeAdvance = "later"
        )
    } else {
        rawConsequence
    }
    val (mechSummary, waveNote) = applyRollMechanics(
        campaignId = campaignId,
        kbId = kbId,
        allNotes = allNotes,
        currentLocation = currentLocation,
        presentNpcs = presentNpcs,
        consequence = consequence
    )

    val altRoute = if (tier == RollOutcomeTier.FAIL || tier == RollOutcomeTier.NAT_1) {
        if (isInvestigative) {
            scope.launch(Dispatchers.IO) {
                val st = storyRepository.getState(campaignId)
                storyRepository.saveEvent(
                    StoryEventEntity(
                        id = UUID.randomUUID().toString(),
                        campaignId = campaignId,
                        day = st?.day ?: 1,
                        minute = st?.minuteOfDay ?: 0,
                        type = "SEARCH_FAILED",
                        payload = JSONObject().apply {
                            put("skill", rollResult.resolved.label)
                            put("context", actionContext)
                            put("location", currentLocation)
                        }.toString(),
                        source = "APP",
                        applied = true
                    )
                )
            }
        }
        ClueTracker.chooseAlternativeRoute(
            targetClue = nextClue,
            failedSkill = rollResult.resolved.label,
            currentLocation = currentLocation,
            presentNpcs = presentNpcs,
            connectedLocations = connectedLocations,
            allClues = clues
        )
    } else null

    return RollEngine.buildRollMessageWithDirective(
        r = rollResult,
        actionContext = actionContext,
        clue = revealedClue,
        nothingHiddenHere = false,
        consequence = consequence,
        alternativeRoute = altRoute,
        mechanicalSummary = mechSummary,
        waveTriggeredNote = waveNote
    )
}
