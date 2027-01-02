package com.dmgallery.campfire

import androidx.compose.runtime.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

data class CombatSnapshot(
    val sheetJson: String,
    val lastMessageText: String
)

fun ChatViewModel.updateEnemyHp(enemyId: String, delta: Int) {
    val updatedEnemies = combatState.enemies.map {
        if (it.id == enemyId) it.copy(hp = (it.hp + delta).coerceAtLeast(0)) else it
    }
    combatState = combatState.copy(enemies = updatedEnemies)
    currentCampaignId?.let { saveCombatAndTurnState(it) }
}

fun ChatViewModel.refreshCanYieldFlag() {
    if (!combatState.active) {
        canYieldCurrentFight = false
        return
    }
    val enemies = combatState.enemies
    scope.launch {
        canYieldCurrentFight = runCatching { canCurrentFightSparePlayer(enemies) }.getOrDefault(false)
    }
}

fun ChatViewModel.performOutOfCombatRecover() {
    if (busy || combatState.active) return
    val currentSheet = sheet ?: return
    if (currentSheet.hp > 0) return
    val recovered = currentSheet.withHpChange(1)
    sheet = recovered
    playerFallen = false
    val cid = currentCampaignId
    if (cid != null) {
        scope.launch {
            storyRepository.saveCharacterSheet(cid, recovered)
        }
    }
    send("I catch my breath and slowly pull myself back to my feet.", "❤️ Recovered to 1 HP")
}

fun ChatViewModel.doTurnAction(action: (CharacterSheet) -> TurnOutcome) {
    val currentSheet = sheet ?: return
    turnMessage = ""
    val prevLogSize = turnState.log.size
    val outcome = action(currentSheet)
    if (!outcome.ok) {
        turnMessage = outcome.message
        return
    }
    val newBadges = CombatRollFormatter.parseLogLines(outcome.turn.log.drop(prevLogSize))
    newBadges.lastOrNull { it.isPlayer }?.let { lastPlayerCombatRoll = it }
    newBadges.lastOrNull { !it.isPlayer }?.let { lastEnemyCombatRoll = it }
    val foesInFight = outcome.combat.enemies.ifEmpty { combatState.enemies }
    emitMapMoveAnimations(outcome.moveAnimations)
    syncRoomMapFromCombatState(outcome.combat)

    val cid = currentCampaignId
    val activeEng = activeTroopEngagement
    if (outcome.combatOver && activeEng != null && cid != null) {
        sheet = outcome.sheet
        busy = true
        scope.launch {
            try {
                storyRepository.saveCharacterSheet(cid, outcome.sheet)
                val continued = handleWaveClearedOrFinishVictory(
                    campaignId = cid,
                    engagement = activeEng,
                    combat = outcome.combat,
                    turn = outcome.turn,
                    updatedSheet = outcome.sheet
                )
                if (!continued) {
                    val roundRes = CombatRoundResult(
                        playerAttack = null,
                        enemyAttacks = emptyList(),
                        updatedCombatState = CombatState.EMPTY,
                        updatedSheet = outcome.sheet,
                        combatEnded = true,
                        victory = true,
                        defeat = false,
                        dmCombatMessage = "[COMBAT] " + outcome.turn.dmPieces.joinToString(" "),
                        logSummary = outcome.turn.log.joinToString("\n"),
                        lootReward = DndRules.rollLoot(foesInFight, outcome.sheet.level)
                    )
                    sendCombatTurn(roundRes, foesInFight)
                }
            } finally {
                busy = false
            }
        }
        return
    }

    if (outcome.combatOver) {
        combatState = CombatState.EMPTY
        turnState = TurnState(allies = outcome.turn.allies)
        canYieldCurrentFight = false
    } else {
        combatState = outcome.combat
        turnState = outcome.turn
    }
    sheet = outcome.sheet

    if (cid != null) {
        scope.launch {
            storyRepository.saveCharacterSheet(cid, outcome.sheet)
        }
        saveCombatAndTurnState(cid)
    }

    if (outcome.combatOver) {
        val roundRes = CombatRoundResult(
            playerAttack = null,
            enemyAttacks = emptyList(),
            updatedCombatState = CombatState.EMPTY,
            updatedSheet = outcome.sheet,
            combatEnded = true,
            victory = true,
            defeat = false,
            dmCombatMessage = "[COMBAT] " + outcome.turn.dmPieces.joinToString(" "),
            logSummary = outcome.turn.log.joinToString("\n"),
            lootReward = DndRules.rollLoot(foesInFight, outcome.sheet.level)
        )
        busy = true
        scope.launch {
            try {
                sendCombatTurn(roundRes, foesInFight)
            } finally {
                busy = false
            }
        }
    } else if (outcome.shouldAutoEndTurn) {
        turnMessage = "All Movement, Action, and Bonus Action used — ending turn..."
        endPlayerTurn()
    }
}

suspend fun ChatViewModel.decideEnemyTurnsWithLlm(combat: CombatState, currentSheet: CharacterSheet): Map<String, EnemyTurnDecision> {
    val living = combat.enemies.filter { !it.isDown }
    if (living.isEmpty()) return emptyMap()
    val e = engine ?: return BattleMap.parseAndValidateEnemyDecisions("", combat)
    var rawOut = ""
    try {
        LlmEngineQueue.runExclusive {
            // Close any active conversation on the single LiteRT-LM engine before opening a tactical one
            conversation?.close()
            conversation = null
            val prompt = BattleMap.buildEnemyTacticalPrompt(combat, currentSheet)
            kotlinx.coroutines.withTimeout(6000L) {
                e.createConversation(
                    com.google.ai.edge.litertlm.ConversationConfig(
                        systemInstruction = com.google.ai.edge.litertlm.Contents.of("You decide enemy movement and actions on a D&D 5e battlegrid. Choose ONLY from the listed allowed actions and bonus actions. Never invent weapons."),
                        thinkingConfig = com.google.ai.edge.litertlm.ThinkingConfig(enableThinking = false),
                        samplerConfig = com.google.ai.edge.litertlm.SamplerConfig(topK = 20, topP = 0.9, temperature = 0.3),
                        maxOutputToken = 160
                    )
                ).use { c ->
                    c.sendMessageStream(prompt).collect { chunk -> rawOut += chunk.toString() }
                }
            }
        }
    } catch (_: Throwable) { }
    return BattleMap.parseAndValidateEnemyDecisions(rawOut, combat)
}

fun ChatViewModel.extractSceneAndNpcStats(allNotes: List<KbEntryEntity>, playerLevel: Int): Triple<String, String, Map<String, EnemyStats>> {
    val sceneNote = allNotes.firstOrNull { it.topic.equals("Scene", ignoreCase = true) || it.title.equals("Current Scene", ignoreCase = true) }
    val sceneFields = sceneNote?.let { NoteFormat.parseContent(it.content) }.orEmpty()
    val loc = sceneFields["Location"].orEmpty().ifBlank { "Battlefield" }
    val sit = sceneFields["Situation"].orEmpty()
    val statsMap = HashMap<String, EnemyStats>()
    for (n in allNotes) {
        if (n.topic.equals("NPC", ignoreCase = true) || n.topic.equals("NPCs", ignoreCase = true)) {
            val f = NoteFormat.parseContent(n.content)
            val st = f["Stats"].orEmpty()
            statsMap[n.title.trim().lowercase()] = CombatEngine.parseNpcStats(st, n.title, playerLevel)
        }
    }
    return Triple(loc, sit, statsMap)
}

suspend fun ChatViewModel.canCurrentFightSparePlayer(enemies: List<Enemy>): Boolean {
    val cid = currentCampaignId ?: return false
    val st = storyRepository.getState(cid) ?: return false
    val flagsObj = runCatching { JSONObject(st.flags) }.getOrDefault(JSONObject())
    val activeCrawl = NestedFlagsCodec.getActiveCrawl(flagsObj)
    val factions = storyRepository.getFactions(cid)
    return EnemyLethalityClassifier.canSparePlayer(
        enemies = enemies,
        isClimax = activeCrawl?.isClimax == true,
        entryState = activeCrawl?.entryState ?: CrawlEntryState.NORMAL,
        factions = factions
    )
}

fun ChatViewModel.endPlayerTurn() {
    if (busy) return
    val currentSheet = sheet ?: return
    busy = true
    scope.launch {
        try {
            val foesInFight = combatState.enemies
            val prevCombat = combatState
            val cidEarly = currentCampaignId
            if (prevCombat.enemies.isEmpty() && activePursuerNpcIds.isNotEmpty() && cidEarly != null) {
                stepActivePursuersOnCombatRound(cidEarly)
                return@launch
            }
            val canSpare = canCurrentFightSparePlayer(foesInFight)
            // Keep LLM calls minimal in combat: app-side deterministic tactics decide enemy & ally moves/attacks.
            val endRes = CombatTurns.endTurn(combatState, turnState, currentSheet, enemyDecisions = emptyMap(), canSparePlayer = canSpare)
            val roundRes = endRes.round
            val roundBadges = CombatRollFormatter.parseLogLines(roundRes.logSummary.lines())
            val enemyBadges = roundBadges.filter { !it.isPlayer }
            if (enemyBadges.isNotEmpty()) {
                val lastBadge = enemyBadges.last()
                lastEnemyCombatRoll = if (enemyBadges.size > 1) {
                    lastBadge.copy(outcomeText = "${lastBadge.outcomeText} (+${enemyBadges.size - 1})")
                } else {
                    lastBadge
                }
            }
            emitMapMoveAnimations(roundRes.moveAnimations)
            if (roundRes.updatedCombatState.active) {
                syncRoomMapFromCombatState(roundRes.updatedCombatState)
            } else {
                syncRoomMapFromCombatState(prevCombat)
            }

            val cid = currentCampaignId
            val activeEng = activeTroopEngagement
            if (roundRes.victory && activeEng != null && cid != null) {
                val continued = handleWaveClearedOrFinishVictory(
                    campaignId = cid,
                    engagement = activeEng,
                    combat = prevCombat.copy(round = roundRes.updatedCombatState.round.coerceAtLeast(prevCombat.round)),
                    turn = endRes.outcome.turn,
                    updatedSheet = roundRes.updatedSheet
                )
                if (continued) {
                    return@launch
                }
                sendCombatTurn(roundRes, foesInFight)
                return@launch
            }

            combatState = roundRes.updatedCombatState
            turnState = endRes.outcome.turn
            sheet = roundRes.updatedSheet

            if (cid != null) {
                storyRepository.saveCharacterSheet(cid, roundRes.updatedSheet)
                saveCombatAndTurnState(cid)
                if (roundRes.defeat && activeEng != null) {
                    abortWaveEngagementIfAny(cid, prevCombat, endRes.outcome.turn)
                } else if (!roundRes.combatEnded) {
                    stepTownTroopsOnCombatRound(cid)
                    stepActivePursuersOnCombatRound(cid)
                }
            }

            sendCombatTurn(roundRes, foesInFight)
        } catch (t: Throwable) {
            android.util.Log.e("Combat", "Error ending turn: ${t.message}")
        } finally {
            busy = false
        }
    }
}

fun ChatViewModel.performDeathSave() {
    if (busy) return
    val currentSheet = sheet ?: return
    busy = true
    scope.launch {
        try {
            val foesInFight = combatState.enemies
            val prevCombat = combatState
            val cidEarly = currentCampaignId
            if (prevCombat.enemies.isEmpty() && activePursuerNpcIds.isNotEmpty() && cidEarly != null) {
                stepActivePursuersOnCombatRound(cidEarly)
                return@launch
            }
            val canSpare = canCurrentFightSparePlayer(foesInFight)
            val endRes = CombatTurns.deathSaveTurn(combatState, turnState, currentSheet, canSparePlayer = canSpare)
            val roundRes = endRes.round
            emitMapMoveAnimations(roundRes.moveAnimations)
            if (roundRes.updatedCombatState.active) {
                syncRoomMapFromCombatState(roundRes.updatedCombatState)
            } else {
                syncRoomMapFromCombatState(prevCombat)
            }

            val cid = currentCampaignId
            val activeEng = activeTroopEngagement
            if (roundRes.victory && activeEng != null && cid != null) {
                val continued = handleWaveClearedOrFinishVictory(
                    campaignId = cid,
                    engagement = activeEng,
                    combat = prevCombat.copy(round = roundRes.updatedCombatState.round.coerceAtLeast(prevCombat.round)),
                    turn = endRes.outcome.turn,
                    updatedSheet = roundRes.updatedSheet
                )
                if (continued) return@launch
                sendCombatTurn(roundRes, foesInFight)
                return@launch
            }

            combatState = roundRes.updatedCombatState
            turnState = endRes.outcome.turn
            sheet = roundRes.updatedSheet

            if (cid != null) {
                storyRepository.saveCharacterSheet(cid, roundRes.updatedSheet)
                saveCombatAndTurnState(cid)
                if (roundRes.defeat && activeEng != null) {
                    abortWaveEngagementIfAny(cid, prevCombat, endRes.outcome.turn)
                } else if (!roundRes.combatEnded) {
                    stepTownTroopsOnCombatRound(cid)
                    stepActivePursuersOnCombatRound(cid)
                }
            }

            sendCombatTurn(roundRes, foesInFight)
        } catch (t: Throwable) {
            android.util.Log.e("Combat", "Error performing death save: ${t.message}")
        } finally {
            busy = false
        }
    }
}

fun ChatViewModel.performYieldAtZeroHp() {
    if (busy) return
    val currentSheet = sheet ?: return
    if (currentSheet.hp > 0 || !combatState.active) return
    val cid = currentCampaignId ?: return
    busy = true
    scope.launch {
        try {
            val foesInFight = combatState.enemies
            if (!canCurrentFightSparePlayer(foesInFight)) {
                status = "These enemies will not spare you!"
                return@launch
            }
            val yieldRes = CombatRoundResult(
                playerAttack = null,
                enemyAttacks = emptyList(),
                updatedCombatState = CombatState.EMPTY,
                updatedSheet = currentSheet,
                combatEnded = true,
                victory = false,
                defeat = true,
                fled = false,
                dmCombatMessage = "[COMBAT END] Unconscious and outnumbered, you yield and wake up hours later.",
                logSummary = "Yielded at 0 HP."
            )
            val prevWaveCombat = combatState
            val prevWaveTurn = turnState
            combatState = CombatState.EMPTY
            turnState = TurnState(allies = turnState.allies)
            canYieldCurrentFight = false
            saveCombatAndTurnState(cid)
            if (activeTroopEngagement != null) {
                abortWaveEngagementIfAny(cid, prevWaveCombat, prevWaveTurn)
            }
            sendCombatTurn(yieldRes, foesInFight, skipProgressionResolve = false, isYieldingAtZeroHp = true)
        } catch (t: Throwable) {
            android.util.Log.e("Combat", "Error yielding at 0 HP: ${t.message}")
        } finally {
            busy = false
        }
    }
}

fun ChatViewModel.performFlee() {
    if (busy) return
    val currentSheet = sheet ?: return
    if (!combatState.active) return
    if (currentSheet.hp <= 0 || currentSheet.conditions.any { it.equals("unconscious", ignoreCase = true) }) {
        turnMessage = "You are unconscious and cannot flee."
        return
    }
    busy = true
    scope.launch {
        try {
            val foesInFight = combatState.enemies
            val prevCombat = combatState
            val endRes = CombatTurns.fleeCombat(combatState, turnState, currentSheet)
            val roundRes = endRes.round
            emitMapMoveAnimations(roundRes.moveAnimations)
            if (roundRes.updatedCombatState.active) {
                syncRoomMapFromCombatState(roundRes.updatedCombatState)
            } else {
                syncRoomMapFromCombatState(prevCombat)
            }
            combatState = roundRes.updatedCombatState
            turnState = endRes.outcome.turn
            sheet = roundRes.updatedSheet

            val hpBeforeFlee = currentSheet.hp
            val cid = currentCampaignId
            if (cid != null) {
                storyRepository.saveCharacterSheet(cid, roundRes.updatedSheet)
                saveCombatAndTurnState(cid)
                if (roundRes.updatedSheet.hp != hpBeforeFlee) {
                    val stNow = storyRepository.getState(cid)
                    val foeNames = foesInFight.joinToString(", ") { it.label }.ifBlank { "enemy" }
                    storyRepository.saveEvent(
                        StoryEventEntity(
                            id = "hp_flee_${UUID.randomUUID().toString().take(8)}",
                            campaignId = cid,
                            day = stNow?.day ?: 1,
                            minute = stNow?.minuteOfDay ?: 480,
                            type = "HP_CHANGED",
                            payload = "Fleeing $foeNames: HP $hpBeforeFlee -> ${roundRes.updatedSheet.hp}/${roundRes.updatedSheet.hpMax}.",
                            source = "APP",
                            applied = true
                        )
                    )
                }
                val activeEng = activeTroopEngagement
                if (roundRes.fled && activeEng != null) {
                    handleWaveFleeReturnToTown(cid, activeEng, prevCombat, endRes.outcome.turn)
                } else if (!roundRes.combatEnded) {
                    stepTownTroopsOnCombatRound(cid)
                }
            }

            sendCombatTurn(roundRes, foesInFight)
        } catch (t: Throwable) {
            android.util.Log.e("Combat", "Error performing flee: ${t.message}")
        } finally {
            busy = false
        }
    }
}

fun ChatViewModel.addCompanion(name: String, template: String = name) {
    turnState = CombatTurns.addCompanion(turnState, name, template)
}

fun ChatViewModel.levelUp() {
    val currentSheet = sheet ?: return
    val (newSheet, notes) = DndData.levelUp(currentSheet)
    sheet = newSheet
    pendingLevelUp = DndRules.levelForXp(newSheet.xp).takeIf { it > newSheet.level }
    val cid = currentCampaignId
    if (cid != null) {
        scope.launch {
            storyRepository.saveCharacterSheet(cid, newSheet)
        }
    }
    status = "Leveled up to ${newSheet.level}! ${notes.joinToString("; ")}"
}

fun ChatViewModel.applyLevelUpWithChoices(choices: DndData.LevelUpChoices) {
    val currentSheet = sheet ?: return
    val (newSheet, notes) = DndData.applyLevelUpWithChoices(currentSheet, choices)
    sheet = newSheet
    pendingLevelUp = DndRules.levelForXp(newSheet.xp).takeIf { it > newSheet.level }
    val cid = currentCampaignId
    if (cid != null) {
        scope.launch {
            storyRepository.saveCharacterSheet(cid, newSheet)
            refreshHudStatus(cid)
        }
    }
    status = "Leveled up to ${newSheet.level}! ${notes.joinToString("; ")}"
}

fun ChatViewModel.claimPendingLoot() {
    val loot = pendingLoot ?: return
    val currentSheet = sheet ?: return
    var updated = currentSheet.withXpAdded(loot.xp).withGoldChange(loot.gold)
    if (loot.item != null) {
        updated = updated.withItem(loot.item)
    }
    sheet = updated
    pendingLoot = null
    val nextLvl = DndRules.levelForXp(updated.xp).takeIf { it > updated.level }
    if (nextLvl != null) pendingLevelUp = nextLvl
    val cid = currentCampaignId
    if (cid != null) {
        scope.launch {
            storyRepository.saveCharacterSheet(cid, updated)
        }
    }
    val itemPart = loot.item?.let { ", ${it.name}" }.orEmpty()
    status = "Collected loot: +${loot.xp} XP, +${loot.gold} gold$itemPart"
}

fun ChatViewModel.applyPendingLevelUp() {
    levelUp()
}

fun ChatViewModel.reviveFallenCharacter() {
    val currentSheet = sheet ?: return
    val revived = currentSheet.copy(
        hp = currentSheet.hpMax.coerceAtLeast(1),
        tempHp = 0,
        deathSaveSuccesses = 0,
        deathSaveFailures = 0,
        conditions = emptyList()
    )
    val prevCombat = combatState
    val prevTurn = turnState
    sheet = revived
    playerFallen = false
    combatState = CombatState.EMPTY
    turnState = TurnState(allies = turnState.allies)
    canYieldCurrentFight = false
    val cid = currentCampaignId
    if (cid != null) {
        scope.launch {
            storyRepository.saveCharacterSheet(cid, revived)
            if (activeTroopEngagement != null) {
                abortWaveEngagementIfAny(cid, prevCombat, prevTurn)
            }
        }
        saveCombatAndTurnState(cid)
    }
    status = "A new adventurer steps into the fray."
}

fun ChatViewModel.takeShortRest(hitDiceToSpend: Int) {
    val cid = currentCampaignId ?: return
    val currentSheet = sheet ?: return
    val vm = this
    scope.launch {
        val st = storyRepository.getState(cid) ?: StoryStateEntity(cid)
        val fl = runCatching { org.json.JSONObject(st.flags) }.getOrDefault(org.json.JSONObject())
        val elig = WorldClockEngine.checkRestEligibility(
            flagsObj = fl,
            day = st.day,
            minuteOfDay = st.minuteOfDay,
            isLongRest = false
        )
        if (!elig.allowed) {
            status = elig.blockReason
            return@launch
        }
        val curLoc = storyRepository.getLocations(cid).firstOrNull { it.id == st.currentLocationId }
        val adv = storyRepository.advanceTime(
            campaignId = cid,
            reason = "short_rest",
            allowInterruptions = true,
            checkDangerEncounter = elig.mode == RestPolicyMode.DANGER_CHECK
        )
        if (adv.interrupted) {
            val role = adv.spawnedEnemyRole
            if (!role.isNullOrBlank()) {
                vm.beginOrUpdateCombatOnActiveMap(
                    encounterPairs = listOf(role to adv.spawnedEnemyCount.coerceAtLeast(1)),
                    npcStatsMap = emptyMap(),
                    namedNpcList = emptyList(),
                    sceneLocation = curLoc?.name ?: "Camp",
                    sceneDescription = adv.interruptionMessage.ifBlank { "Your rest is interrupted!" }
                )
                dndOverlay = DndOverlay.Combat
            }
            refreshHudStatus(cid)
            status = "Short rest interrupted after ${adv.deltaMinutes}m! ${adv.interruptionMessage}"
            return@launch
        }

        if (walkableExplorationEnabled && adv.deltaMinutes >= 15) {
            com.dmgallery.campfire.dnd.NpcRoutineEngine.fastForwardNpcMapLocationsOnTimeSkip(cid, storyRepository)
        }
        val summary = currentSheet.shortRestDetailed(hitDiceToSpend)
        val restedSheet = summary.updatedSheet
        sheet = restedSheet
        storyRepository.saveCharacterSheet(cid, restedSheet)
        refreshHudStatus(cid)
        status = summary.toDisplayString(isLongRest = false)
    }
}

fun ChatViewModel.takeLongRest() {
    val cid = currentCampaignId ?: return
    val currentSheet = sheet ?: return
    val vm = this
    scope.launch {
        val st = storyRepository.getState(cid) ?: StoryStateEntity(cid)
        val fl = runCatching { org.json.JSONObject(st.flags) }.getOrDefault(org.json.JSONObject())
        val elig = WorldClockEngine.checkRestEligibility(
            flagsObj = fl,
            day = st.day,
            minuteOfDay = st.minuteOfDay,
            isLongRest = true
        )
        if (!elig.allowed) {
            status = elig.blockReason
            return@launch
        }
        val curLoc = storyRepository.getLocations(cid).firstOrNull { it.id == st.currentLocationId }
        val adv = storyRepository.advanceTime(
            campaignId = cid,
            reason = "long_rest",
            allowInterruptions = true,
            checkDangerEncounter = elig.mode == RestPolicyMode.DANGER_CHECK
        )
        if (adv.interrupted) {
            val role = adv.spawnedEnemyRole
            if (!role.isNullOrBlank()) {
                vm.beginOrUpdateCombatOnActiveMap(
                    encounterPairs = listOf(role to adv.spawnedEnemyCount.coerceAtLeast(1)),
                    npcStatsMap = emptyMap(),
                    namedNpcList = emptyList(),
                    sceneLocation = curLoc?.name ?: "Camp",
                    sceneDescription = adv.interruptionMessage.ifBlank { "Your long rest is interrupted!" }
                )
                dndOverlay = DndOverlay.Combat
            }
            refreshHudStatus(cid)
            status = "Long rest interrupted after ${adv.deltaMinutes}m! ${adv.interruptionMessage}"
            return@launch
        }

        if (walkableExplorationEnabled && adv.deltaMinutes >= 15) {
            com.dmgallery.campfire.dnd.NpcRoutineEngine.fastForwardNpcMapLocationsOnTimeSkip(cid, storyRepository)
        }
        val summary = currentSheet.longRestDetailed()
        val restedSheet = summary.updatedSheet
        sheet = restedSheet
        storyRepository.saveCharacterSheet(cid, restedSheet)
        storyRepository.recordLongRestCompleted(cid)
        refreshHudStatus(cid)
        status = summary.toDisplayString(isLongRest = true)
    }
}

fun ChatViewModel.waitForMinutes(minutes: Int) {
    val cid = currentCampaignId ?: return
    val clamped = minutes.coerceIn(1, WorldClockEngine.MAX_WAIT_MINUTES)
    val vm = this
    scope.launch {
        val st = storyRepository.getState(cid) ?: StoryStateEntity(cid)
        val fl = runCatching { org.json.JSONObject(st.flags) }.getOrDefault(org.json.JSONObject())
        val policy = WorldClockEngine.getRestPolicy(fl)
        val curLoc = storyRepository.getLocations(cid).firstOrNull { it.id == st.currentLocationId }
        val adv = storyRepository.advanceTime(
            campaignId = cid,
            reason = "wait",
            minutesOverride = clamped,
            allowInterruptions = true,
            checkDangerEncounter = policy.shortRestMode == RestPolicyMode.DANGER_CHECK
        )
        val role = adv.spawnedEnemyRole
        if (adv.interrupted && !role.isNullOrBlank()) {
            vm.beginOrUpdateCombatOnActiveMap(
                encounterPairs = listOf(role to adv.spawnedEnemyCount.coerceAtLeast(1)),
                npcStatsMap = emptyMap(),
                namedNpcList = emptyList(),
                sceneLocation = curLoc?.name ?: "Current Area",
                sceneDescription = adv.interruptionMessage.ifBlank { "Trouble arrives while you wait!" }
            )
            dndOverlay = DndOverlay.Combat
        }
        if (walkableExplorationEnabled && adv.deltaMinutes >= 15) {
            com.dmgallery.campfire.dnd.NpcRoutineEngine.fastForwardNpcMapLocationsOnTimeSkip(cid, storyRepository)
        }
        refreshHudStatus(cid)
        val durText = WorldClockEngine.formatDuration(adv.deltaMinutes)
        status = if (adv.interrupted) {
            "Wait interrupted after $durText! ${adv.interruptionMessage}"
        } else {
            val evNote = if (adv.counterNotes.isNotEmpty()) " (${adv.counterNotes.joinToString("; ")})" else ""
            "Waited $durText — Day ${adv.newDay}, ${adv.phaseDescriptor}$evNote."
        }
    }
}

fun ChatViewModel.saveCombatAndTurnState(campaignId: String) {
    val curCombat = combatState
    val curTurn = turnState
    if (!curCombat.active && dndOverlay is DndOverlay.Combat) {
        dndOverlay = DndOverlay.None
        highlightExitsForFlee = false
        activePursuerNpcIds = emptySet()
        activeLocalPursuitSummary = ""
        lastPlayerCombatRoll = null
        lastEnemyCombatRoll = null
    }
    scope.launch {
        var resumeTravelNext: TravelProgress? = null
        var completeTravelDestId: String? = null
        storyRepository.updateStateFlags(campaignId, createIfMissing = true) { currentState, flagsObj ->
            if (curCombat.active) {
                flagsObj.put("combatState", curCombat.toJson())
                flagsObj.put("turnState", curTurn.toJson())
                NestedFlagsCodec.clearLastGeneratedOptions(flagsObj)
            } else {
                flagsObj.remove("combatState")
                flagsObj.remove("turnState")
                NestedFlagsCodec.setActivePursuitJson(flagsObj, null)
                val tpJson = NestedFlagsCodec.getTravelProgressJson(flagsObj)
                if (tpJson != null && !playerFallen) {
                    val savedProg = TravelProgress.fromJson(tpJson)
                    if (savedProg != null && savedProg.pausedForEncounter) {
                        val nextIdx = savedProg.currentLegIndex + 1
                        if (nextIdx >= savedProg.plan.legs.size) {
                            NestedFlagsCodec.setTravelProgressJson(flagsObj, null)
                            completeTravelDestId = savedProg.plan.destId
                        } else {
                            val updatedProg = savedProg.copy(
                                currentLegIndex = nextIdx,
                                legProgressFraction = 0f,
                                pausedForEncounter = false,
                                pendingEncounterTitle = "",
                                pendingEncounterText = "",
                                pendingEncounterKind = "",
                                pendingEncounterEnemies = emptyList()
                            )
                            NestedFlagsCodec.setTravelProgressJson(flagsObj, updatedProg.toJson())
                            resumeTravelNext = updatedProg
                        }
                    }
                }
            }
            currentState
        }
        if (completeTravelDestId != null) {
            TieredMapEngine.completeTravel(storyRepository, campaignId, completeTravelDestId!!)
            activeTravelProgress = null
            if (walkableExplorationEnabled) {
                val arrivedMap = resolveOrCreatePersistentRoomMap(
                    campaignId = campaignId,
                    storyRepository = storyRepository,
                    campaignDao = campaignDao,
                    floorIndex = 0
                )
                if (arrivedMap != null) {
                    clearMapMoveAnimations()
                    activeRoomMap = arrivedMap
                    refreshActiveTownTroops(campaignId, arrivedMap)
                }
            }
            dndOverlay = DndOverlay.Result("Arrived", "With the road cleared, you reach your destination.")
        } else if (resumeTravelNext != null) {
            activeTravelProgress = resumeTravelNext
            if (dndOverlay is DndOverlay.None) {
                openTravelOverlay()
            }
        }
    }
}

fun ChatViewModel.takeCombatSnapshot() {
    val s = sheet ?: return
    val lastText = messages.lastOrNull()?.text.orEmpty()
    combatSnapshot = CombatSnapshot(s.toJson().toString(), lastText)
}

fun ChatViewModel.requestRetryCombatSnapshot() {
    showRetryCombatConfirmDialog = true
}

fun ChatViewModel.confirmRetryCombatSnapshot() {
    showRetryCombatConfirmDialog = false
    retryCombatSnapshot()
}

fun ChatViewModel.retryCombatSnapshot() {
    val snap = combatSnapshot ?: return
    try {
        val prevCombat = combatState
        val prevTurn = turnState
        val restoredSheet = CharacterSheet.fromJson(JSONObject(snap.sheetJson))
        sheet = restoredSheet
        combatState = CombatState.EMPTY
        turnState = TurnState(allies = turnState.allies)
        canYieldCurrentFight = false
        playerFallen = false

        val cid = currentCampaignId
        if (cid != null) {
            scope.launch {
                storyRepository.saveCharacterSheet(cid, restoredSheet)
                if (activeTroopEngagement != null) {
                    abortWaveEngagementIfAny(cid, prevCombat, prevTurn)
                }
            }
            saveCombatAndTurnState(cid)
        }

        status = "Restored fight snapshot"
    } catch (t: Throwable) {
        status = "Could not restore snapshot: ${t.message}"
    }
}

fun ChatViewModel.performCombatTextAction(promptText: String): Boolean {
    if (busy || !combatState.active) return false
    val currentSheet = sheet ?: return false
    val parsed = com.dmgallery.campfire.dnd.CombatTextActionParser.parse(promptText, combatState)
    if (!parsed.isHandledInCombat) return false

    val cid = currentCampaignId
    val target = combatState.enemies.firstOrNull { it.id == parsed.targetEnemyId && !it.isDown }
        ?: combatState.enemies.firstOrNull { !it.isDown }
        ?: return false

    // 1. Movement step (pure movement or first half of combined move+attack)
    var moveNote = ""
    if (parsed.moveDirection != null) {
        val dest = when (parsed.moveDirection) {
            com.dmgallery.campfire.dnd.CombatMoveDirection.CLOSER ->
                com.dmgallery.campfire.dnd.CombatTextActionParser.pickStepTowardTarget(combatState, turnState, target)
            com.dmgallery.campfire.dnd.CombatMoveDirection.AWAY ->
                com.dmgallery.campfire.dnd.CombatTextActionParser.pickStepAwayFromEnemies(combatState, turnState)
        }
        val scaleFt = combatState.grid.feetPerSquare
        val distBefore = BattleMap.chebyshevDistance(combatState.playerX, combatState.playerY, target.x, target.y)
        if (dest != null) {
            val moveOutcome = CombatTurns.movePlayer(combatState, turnState, currentSheet, dest.first, dest.second)
            if (moveOutcome.ok) {
                combatState = moveOutcome.combat
                turnState = moveOutcome.turn
                sheet = moveOutcome.sheet
                emitMapMoveAnimations(moveOutcome.moveAnimations)
                syncRoomMapFromCombatState(moveOutcome.combat)
                if (cid != null) {
                    scope.launch { storyRepository.saveCharacterSheet(cid, moveOutcome.sheet) }
                    saveCombatAndTurnState(cid)
                }
                val distAfter = BattleMap.chebyshevDistance(moveOutcome.combat.playerX, moveOutcome.combat.playerY, target.x, target.y)
                val movedFt = kotlin.math.abs(distBefore - distAfter) * scaleFt
                val remMoveFt = moveOutcome.turn.economy.movementLeft * scaleFt
                val distText = if (distAfter <= 1) "adjacent ($scaleFt ft)" else "${distAfter * scaleFt} ft away"
                moveNote = if (parsed.moveDirection == com.dmgallery.campfire.dnd.CombatMoveDirection.CLOSER) {
                    "You close $movedFt ft toward ${target.label} (now $distText; $remMoveFt ft movement left)."
                } else {
                    "You step back from ${target.label} (now $distText; $remMoveFt ft movement left)."
                }
            } else {
                moveNote = moveOutcome.message
            }
        } else {
            moveNote = when {
                parsed.moveDirection == com.dmgallery.campfire.dnd.CombatMoveDirection.CLOSER && distBefore <= 1 ->
                    "You are already adjacent to ${target.label} ($scaleFt ft)."
                turnState.economy.movementLeft <= 0 ->
                    "You have no movement left this turn (currently ${distBefore * scaleFt} ft from ${target.label})."
                else ->
                    "No clear path to move ${if (parsed.moveDirection == com.dmgallery.campfire.dnd.CombatMoveDirection.CLOSER) "closer to" else "away from"} ${target.label}."
            }
        }

        if (!parsed.hasAttack) {
            messages.add(ChatMessage(true, promptText))
            messages.add(ChatMessage(false, moveNote))
            turnMessage = moveNote
            return true
        }
    }

    // 2. Attack step (standalone attack or second half of combined move+attack)
    val liveSheet = sheet ?: currentSheet
    val liveTarget = combatState.enemies.firstOrNull { it.id == target.id && !it.isDown }
        ?: combatState.enemies.firstOrNull { !it.isDown }
        ?: return true
    val distNow = BattleMap.chebyshevDistance(combatState.playerX, combatState.playerY, liveTarget.x, liveTarget.y)
    val weaponRes = com.dmgallery.campfire.dnd.CombatWeaponResolver.resolve(promptText, liveSheet, distNow)
    if (weaponRes.attack == null) {
        val msg = listOf(moveNote, weaponRes.errorMessage).filter { it.isNotBlank() }.joinToString(" ")
        messages.add(ChatMessage(true, promptText))
        messages.add(ChatMessage(false, "⚠️ $msg"))
        turnMessage = msg
        return true
    }

    if (!DndRules.canUseWeaponAtDistance(weaponRes.attack.name, distNow)) {
        val scaleFt = combatState.grid.feetPerSquare
        val rangeMsg = "${liveTarget.label} is ${distNow * scaleFt} ft away — ${weaponRes.attack.name} cannot reach from here."
        val msg = listOf(moveNote, rangeMsg).filter { it.isNotBlank() }.joinToString(" ")
        messages.add(ChatMessage(true, promptText))
        messages.add(ChatMessage(false, "⚠️ $msg"))
        turnMessage = msg
        return true
    }

    if (moveNote.isNotBlank()) {
        turnMessage = moveNote
    }
    performCombatTurn(weaponRes.attack, liveTarget.id, RollMode.NORMAL)
    return true
}

fun ChatViewModel.performCombatTurn(
    playerAttack: Attack?,
    targetEnemyId: String?,
    mode: RollMode = RollMode.NORMAL
) {
    if (busy) return
    val currentSheet = sheet ?: return
    val unarmedBonus = currentSheet.mod(0) + currentSheet.profBonus
    val unarmedDmg = "${(1 + currentSheet.mod(0)).coerceAtLeast(1)} bludgeoning"
    val attackToUse = playerAttack ?: currentSheet.attacks.firstOrNull() ?: Attack("Unarmed Strike", unarmedBonus, unarmedDmg)
    busy = true

    scope.launch {
        try {
            if (!combatState.active) {
                val opened = CombatTurns.openCombat(combatState, turnState, currentSheet)
                combatState = opened.combat
                turnState = opened.turn
                sheet = opened.sheet
                if (opened.sheet != currentSheet) {
                    currentCampaignId?.let { storyRepository.saveCharacterSheet(it, opened.sheet) }
                }
            }

            val curCombat = combatState
            val curTurn = turnState
            val curSheet = sheet ?: currentSheet

            val attackOutcome = CombatTurns.playerAttack(
                combat = curCombat,
                turn = curTurn,
                sheet = curSheet,
                attack = attackToUse,
                targetId = targetEnemyId,
                mode = mode
            )

            if (!attackOutcome.ok) {
                messages.add(ChatMessage(false, "⚠️ ${attackOutcome.message}"))
                return@launch
            }

            val hpBeforeRound = curSheet.hp
            var updatedCombat = attackOutcome.combat
            var updatedTurn = attackOutcome.turn
            var updatedSheet = attackOutcome.sheet
            var endedRoundRes: CombatRoundResult? = null
            var roundLogLines: List<String> = attackOutcome.turn.log
            val allAnims = ArrayList<ActorMoveAnimation>(attackOutcome.moveAnimations)

            if (attackOutcome.combatOver || (updatedTurn.economy.actionUsed && updatedTurn.economy.attacksLeft <= 0)) {
                val canSpare = canCurrentFightSparePlayer(updatedCombat.enemies)
                val endRes = CombatTurns.endTurn(
                    combat = updatedCombat,
                    turn = updatedTurn,
                    sheet = updatedSheet,
                    canSparePlayer = canSpare
                )
                allAnims.addAll(endRes.round.moveAnimations)
                updatedCombat = endRes.outcome.combat
                updatedTurn = endRes.outcome.turn
                updatedSheet = endRes.outcome.sheet
                roundLogLines = endRes.round.logSummary.lines().filter { it.isNotBlank() }
                    .ifEmpty { attackOutcome.turn.log }
                if (endRes.round.combatEnded) endedRoundRes = endRes.round
            }

            emitMapMoveAnimations(allAnims)
            if (updatedCombat.active) {
                syncRoomMapFromCombatState(updatedCombat)
            } else {
                syncRoomMapFromCombatState(attackOutcome.combat)
            }

            val cid = currentCampaignId
            val activeEng = activeTroopEngagement
            val isWaveVictory = activeEng != null && cid != null && (attackOutcome.combatOver || endedRoundRes?.victory == true)
            if (isWaveVictory && cid != null && activeEng != null) {
                val continued = handleWaveClearedOrFinishVictory(
                    campaignId = cid,
                    engagement = activeEng,
                    combat = updatedCombat.takeIf { it.active } ?: attackOutcome.combat,
                    turn = updatedTurn,
                    updatedSheet = updatedSheet
                )
                if (continued) {
                    return@launch
                }
                val finalVictory = endedRoundRes ?: CombatRoundResult(
                    playerAttack = null,
                    enemyAttacks = emptyList(),
                    updatedCombatState = CombatState.EMPTY,
                    updatedSheet = updatedSheet,
                    combatEnded = true,
                    victory = true,
                    defeat = false,
                    dmCombatMessage = "[COMBAT] " + updatedTurn.dmPieces.joinToString(" "),
                    logSummary = updatedTurn.log.joinToString("\n"),
                    lootReward = DndRules.rollLoot(curCombat.enemies, updatedSheet.level)
                )
                sendCombatTurn(finalVictory, curCombat.enemies)
                return@launch
            }

            combatState = updatedCombat
            turnState = updatedTurn
            sheet = updatedSheet

            val targetEnemy = curCombat.enemies.firstOrNull { !it.isDown } ?: curCombat.enemies.firstOrNull()
            if (cid != null) {
                storyRepository.saveCharacterSheet(cid, updatedSheet)
                saveCombatAndTurnState(cid)
                if (updatedSheet.hp != hpBeforeRound) {
                    val stNow = storyRepository.getState(cid)
                    val foeLabel = targetEnemy?.label ?: "enemy"
                    storyRepository.saveEvent(
                        StoryEventEntity(
                            id = "hp_cbt_${UUID.randomUUID().toString().take(8)}",
                            campaignId = cid,
                            day = stNow?.day ?: 1,
                            minute = stNow?.minuteOfDay ?: 480,
                            type = "HP_CHANGED",
                            payload = "Combat vs $foeLabel: HP $hpBeforeRound -> ${updatedSheet.hp}/${updatedSheet.hpMax}.",
                            source = "APP",
                            applied = true
                        )
                    )
                }
                if (endedRoundRes != null && !endedRoundRes.combatEnded) {
                    stepTownTroopsOnCombatRound(cid)
                } else if (endedRoundRes == null && updatedTurn.economy.actionUsed && updatedTurn.economy.attacksLeft <= 0) {
                    stepTownTroopsOnCombatRound(cid)
                }
            }

            if (endedRoundRes != null) {
                sendCombatTurn(endedRoundRes, curCombat.enemies)
                return@launch
            }

            val parsedRolls = CombatRollFormatter.parseLogLines(roundLogLines)
            parsedRolls.lastOrNull { it.isPlayer }?.let { lastPlayerCombatRoll = it }
            parsedRolls.lastOrNull { !it.isPlayer }?.let { lastEnemyCombatRoll = it }

            val foeBefore = targetEnemy ?: curCombat.enemies.first()
            val updatedFoe = updatedCombat.enemies.firstOrNull { it.id == foeBefore.id } ?: foeBefore
            val distFt = BattleMap.chebyshevDistance(curCombat.playerX, curCombat.playerY, foeBefore.x, foeBefore.y) * curCombat.grid.feetPerSquare
            val combatRecord = CombatTurns.formatCombatExchangeRecord(
                enemyLabel = updatedFoe.label,
                distFt = distFt,
                enemyAc = updatedFoe.ac,
                enemyHpBefore = foeBefore.hp,
                enemyHpAfter = updatedFoe.hp,
                enemyHpMax = updatedFoe.hpMax,
                playerHpBefore = hpBeforeRound,
                playerHpAfter = updatedSheet.hp,
                playerHpMax = updatedSheet.hpMax,
                roundLogLines = roundLogLines
            )

            val chatId = currentChatId
            val now = System.currentTimeMillis()
            val recordMsgId = UUID.randomUUID().toString()
            messages.add(ChatMessage(fromUser = false, text = combatRecord, stats = "CombatRecord"))
            messageDao.save(
                MessageEntity(id = recordMsgId, chatId = chatId, fromUser = false, text = combatRecord, stats = "CombatRecord", createdAt = now)
            )
        } catch (t: Throwable) {
            android.util.Log.e("Combat", "Error during combat turn: ${t.message}")
        } finally {
            busy = false
        }
    }
}

suspend fun ChatViewModel.sendCombatTurn(
    roundRes: CombatRoundResult,
    enemiesInFight: List<Enemy> = emptyList(),
    skipProgressionResolve: Boolean = false,
    isYieldingAtZeroHp: Boolean = false
) {
    val userMessageId = UUID.randomUUID().toString()
    val assistantMessageId = UUID.randomUUID().toString()
    val chatId = currentChatId
    val now = System.currentTimeMillis()

    val dmText = roundRes.dmCombatMessage
    val logStats = roundRes.logSummary

    messages.add(ChatMessage(true, dmText, stats = logStats))
    messages.add(ChatMessage(false, ""))

    val replyIdx = messages.lastIndex

    messageDao.save(
        MessageEntity(
            id = userMessageId,
            chatId = chatId,
            fromUser = true,
            text = dmText,
            stats = logStats,
            createdAt = now
        )
    )

    val campId = currentCampaignId
    if (campId != null) {
        saveCombatAndTurnState(campId)
    }

    messageDao.save(
        MessageEntity(
            id = assistantMessageId,
            chatId = chatId,
            fromUser = false,
            text = "",
            createdAt = now + 1
        )
    )

    try {
        val skin = CampaignAliasResolver.getActiveSkin()
        val worldCtx = campId?.let { storyRepository.buildDmWorldContext(it) } ?: StoryRepository.DmWorldContext()
        val sysInst = DndConfig.dmPrompt(
            knobs = CampaignAliasResolver.getActiveKnobs(),
            skin = skin,
            canonDigest = worldCtx.canonDigest,
            factionSummary = worldCtx.factionSummary,
            recentWorldFacts = worldCtx.recentWorldFacts
        )
        val stateBlock = campId?.let {
            runCatching {
                val snap = storyRepository.buildDmStateSnapshot(it, sheetOverride = sheet)
                storyRepository.formatDmStateBlock(snap, includeExitsAndPois = true, includeMerchantCatalog = false)
            }.getOrDefault("")
        }.orEmpty()
        val combatPrompt = CombatTurns.buildGroundedCombatPrompt(
            dmText = dmText,
            stateBlock = stateBlock,
            opponentNames = enemiesInFight.map { it.label },
            isCombatEnd = roundRes.combatEnded || roundRes.fled || dmText.startsWith("[COMBAT END]")
        )

        val t0 = System.currentTimeMillis()
        var first = -1L
        var reply = ""
        var thought = ""

        try {
            LlmEngineQueue.runExclusive {
                conversation?.close()
                conversation = null
                val e = ensureEngine(vision = LlmEngineManager.VisionRequirement.TEXT_ONLY)
                kotlinx.coroutines.withTimeout(DndConfig.DM_TIMEOUT_MS) {
                    e.createConversation(
                        com.google.ai.edge.litertlm.ConversationConfig(
                            systemInstruction = com.google.ai.edge.litertlm.Contents.of(sysInst),
                            thinkingConfig = com.google.ai.edge.litertlm.ThinkingConfig(enableThinking = false),
                            samplerConfig = com.google.ai.edge.litertlm.SamplerConfig(topK = 40, topP = 0.95, temperature = 0.8),
                            maxOutputToken = DndConfig.DM_PLAY.maxTokens
                        )
                    ).use { conv ->
                        conv.sendMessageStream(combatPrompt).collect { chunk ->
                            if (first < 0) first = System.currentTimeMillis() - t0
                            val chunkText = chunk.toString()
                            reply += chunkText
                            val t = chunk.channels["thought"].orEmpty()
                            if (t.isNotEmpty()) {
                                thought = if (thought.isNotEmpty() && t.startsWith(thought)) t else thought + t
                            }

                            val displayReply = BeatTextCleaner.stripMarkdown(
                                reply
                                    .replace(Regex("<\\|tool_call\\>.*?(<\\|\\>|$)", RegexOption.DOT_MATCHES_ALL), "")
                                    .replace("<|tool_call>", "")
                                    .replace("<|observation>", "")
                                    .replace("<|>", "")
                                    .trim()
                            )

                            messages[replyIdx] = messages[replyIdx].copy(text = displayReply, thinking = thought)
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            reply = RepetitionGuard.trimToLastSentence(reply)
        }

        val cleanReply = BeatTextCleaner.stripMarkdown(
            reply
                .replace(Regex("<\\|tool_call\\>.*?<\\|\\>", RegexOption.DOT_MATCHES_ALL), "")
                .replace("<|tool_call>", "")
                .replace("<|observation>", "")
                .replace("<|>", "")
                .trim()
        )

        val total = System.currentTimeMillis() - t0
        val stats = "first text ${if (first >= 0) first else total} ms, total $total ms"

        messages[replyIdx] = messages[replyIdx].copy(text = cleanReply, stats = stats)

        messageDao.save(
            MessageEntity(
                id = assistantMessageId,
                chatId = chatId,
                fromUser = false,
                text = cleanReply,
                stats = stats,
                createdAt = now + 1,
                thinking = thought
            )
        )

        if (roundRes.combatEnded) {
            canYieldCurrentFight = false
            if (roundRes.victory && roundRes.lootReward != null) {
                pendingLoot = roundRes.lootReward
            }
            if (roundRes.defeat && roundRes.updatedSheet.deathSaveFailures >= 3 && !isYieldingAtZeroHp) {
                playerFallen = true
            }
            currentCampaignId?.let { cid ->
                storyRepository.advanceTime(cid, "combat")
                var workingSheet = roundRes.updatedSheet
                val epRes = EpisodeRunner.dispatch(
                    repo = storyRepository,
                    campaignId = cid,
                    event = EpisodeEvent.CombatEnded(
                        victory = roundRes.victory,
                        fled = roundRes.fled,
                        defeatedEnemyIds = enemiesInFight.filter { it.isDown }.map { it.id.ifBlank { it.label } }
                    ),
                    sheet = workingSheet
                )
                workingSheet = epRes.updatedSheet ?: storyRepository.getCharacterSheet(cid) ?: workingSheet
                sheet = workingSheet

                if (!skipProgressionResolve) {
                    val prog = NestedArcEngine.resolveCombatEnd(
                        repo = storyRepository,
                        campaignId = cid,
                        combatResult = roundRes.copy(updatedSheet = workingSheet),
                        enemiesInFight = enemiesInFight,
                        isYieldingAtZeroHp = isYieldingAtZeroHp
                    )
                    prog.updatedSheet?.let { updated ->
                        workingSheet = updated
                        sheet = updated
                    }
                    if (prog.statusMessages.isNotEmpty()) {
                        status = prog.statusMessages.last()
                    }
                }
                val nextLvl = DndRules.levelForXp(workingSheet.xp).takeIf { it > workingSheet.level }
                if (nextLvl != null) pendingLevelUp = nextLvl

                val combatLocId = storyRepository.getState(cid)?.currentLocationId.orEmpty()
                val encId = roundRes.updatedCombatState.encounterId.ifBlank { combatState.encounterId }
                    .ifBlank { "combat_${System.currentTimeMillis()}" }
                // Explicit Enemy.sourceNpcId mapping -> consequence ledger (never fuzzy-match random monster names)
                val linkedFoes = enemiesInFight.filter { it.sourceNpcId.isNotBlank() }
                if (linkedFoes.isNotEmpty()) {
                    val allNpcsNow = storyRepository.getNpcs(cid)
                    val allFactionsNow = storyRepository.getFactions(cid).associateBy { it.id }
                    for (enemy in linkedFoes) {
                        val npc = allNpcsNow.firstOrNull { it.id == enemy.sourceNpcId } ?: continue
                        val facStanding = npc.factionId.takeIf { it.isNotBlank() }?.let { allFactionsNow[it]?.standing }
                        val targetClass = com.dmgallery.campfire.dnd.ConsequenceEngine.classifyAttackTarget(
                            targetNpc = npc,
                            targetFactionStanding = facStanding,
                            enemyInitiatedFirst = false,
                            isAmbushOrRoadEncounter = false
                        )
                        if (enemy.isDown && roundRes.victory && targetClass == com.dmgallery.campfire.dnd.ConsequenceEngine.TargetClassification.INNOCENT) {
                            val keySuffix = if (linkedFoes.size == 1) encId else "${encId}_${npc.id}"
                            storyRepository.recordConsequenceEvent(
                                campaignId = cid,
                                spec = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceSpec(
                                    type = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.KILL_INNOCENT,
                                    summary = "You killed ${npc.name} in combat.",
                                    targetNpcId = npc.id,
                                    locationId = combatLocId,
                                    idempotencyKey = "kill_$keySuffix"
                                )
                            )
                        } else if (!enemy.isDown && targetClass == com.dmgallery.campfire.dnd.ConsequenceEngine.TargetClassification.INNOCENT) {
                            val keySuffix = if (linkedFoes.size == 1) encId else "${encId}_${npc.id}"
                            storyRepository.recordConsequenceEvent(
                                campaignId = cid,
                                spec = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceSpec(
                                    type = com.dmgallery.campfire.dnd.ConsequenceEngine.ConsequenceEventType.ATTACK_INNOCENT,
                                    summary = "You fought ${npc.name} in combat.",
                                    targetNpcId = npc.id,
                                    locationId = combatLocId,
                                    idempotencyKey = "attack_$keySuffix"
                                )
                            )
                        }
                    }
                }
                if (combatLocId.isNotBlank()) {
                    val combatOutcomeLabel = when {
                        roundRes.victory -> "won a fight"
                        roundRes.fled -> "fled from a fight"
                        else -> "was beaten in a fight"
                    }
                    val foeNames = enemiesInFight.mapNotNull { it.label.takeIf { l -> l.isNotBlank() } }.distinct().take(2).joinToString(" and ")
                    val againstPart = if (foeNames.isNotBlank()) " against $foeNames" else ""
                    NpcGossipEngine.recordRoomEvent(
                        repo = storyRepository,
                        campaignId = cid,
                        locationId = combatLocId,
                        kind = SecretKind.WITNESSED_COMBAT,
                        summary = "The traveler $combatOutcomeLabel$againstPart."
                    )
                }
                drainEpisodeMessagesToChat(cid)
                refreshHudStatus()
            }
        }
    } catch (t: Throwable) {
        status = "Combat narration error: ${t.message}"
    }
}

internal suspend fun ChatViewModel.stepActivePursuersOnCombatRound(campaignId: String) {
    if (!combatState.active) return
    val st = storyRepository.getState(campaignId) ?: return
    val fl = runCatching { JSONObject(st.flags) }.getOrDefault(JSONObject())
    val curPursuit = ActivePursuit.fromJson(NestedFlagsCodec.getActivePursuitJson(fl))
    if (curPursuit.pursuers.isEmpty()) {
        if (activePursuerNpcIds.isNotEmpty() || activeLocalPursuitSummary.isNotBlank()) {
            activePursuerNpcIds = emptySet()
            activeLocalPursuitSummary = ""
        }
        return
    }
    val (remaining, arriving) = Pursuit.resolvePursuitRound(curPursuit)
    storyRepository.updateStateFlags(campaignId, createIfMissing = true) { state, flagsObj ->
        NestedFlagsCodec.setActivePursuitJson(
            flagsObj,
            if (remaining.pursuers.isEmpty()) null else remaining.toJson()
        )
        state
    }
    activePursuerNpcIds = remaining.pursuers.map { it.npcId }.toSet()
    activeLocalPursuitSummary = when (remaining.pursuers.size) {
        0 -> ""
        1 -> "${remaining.pursuers.first().name} is still right behind you!"
        else -> "${remaining.pursuers.size} pursuers still closing in!"
    }

    if (arriving.isNotEmpty()) {
        val grid = combatState.grid ?: activeRoomMap?.grid ?: return
        val room = activeRoomMap
        val doorway = room?.exits?.firstOrNull()?.let { GridPos(it.x, it.y) }
            ?: GridPos(combatState.playerX, (combatState.playerY + 2).coerceIn(0, grid.height - 1))
        val occupied = HashSet<GridPos>().apply {
            add(GridPos(combatState.playerX, combatState.playerY))
            combatState.enemies.filter { !it.isDown }.forEach { add(GridPos(it.x, it.y)) }
        }
        val spawned = ArrayList<Enemy>()
        for (p in arriving) {
            val baseEnemy = runCatching { Enemy.fromJson(JSONObject(p.enemyJson)) }.getOrNull() ?: continue
            var bestPos = doorway
            var bestDist = Int.MAX_VALUE
            for (y in 0 until grid.height) {
                for (x in 0 until grid.width) {
                    if (!grid.isPassable(x, y)) continue
                    val gp = GridPos(x, y)
                    if (gp in occupied) continue
                    val d = BattleMap.chebyshevDistance(x, y, doorway.x, doorway.y)
                    if (d < bestDist) {
                        bestDist = d
                        bestPos = gp
                    }
                }
            }
            occupied.add(bestPos)
            spawned.add(baseEnemy.copy(x = bestPos.x, y = bestPos.y))
        }
        if (spawned.isNotEmpty()) {
            val updatedEnemies = combatState.enemies + spawned
            val updatedOrder = (combatState.turnOrder + spawned.map { it.id }).distinct()
            combatState = combatState.copy(
                round = combatState.round + 1,
                enemies = updatedEnemies,
                turnOrder = updatedOrder,
                grid = grid
            )
            turnState = TurnState(allies = turnState.allies)
            turnMessage = "${spawned.joinToString { it.label }} bursts through the doorway!"
            syncRoomMapFromCombatState(combatState)
            saveCombatAndTurnState(campaignId)
        }
    } else if (combatState.enemies.none { !it.isDown }) {
        // Delayed pursuer still approaching from previous space: advance round cleanly
        combatState = combatState.copy(round = combatState.round + 1)
        turnState = TurnState(allies = turnState.allies)
        turnMessage = activeLocalPursuitSummary.ifBlank { "Footsteps echo down the corridor behind you..." }
        saveCombatAndTurnState(campaignId)
    }
}

suspend fun ChatViewModel.ensureSheet(campaignId: String): CharacterSheet? {
    storyRepository.getCharacterEntity(campaignId)?.let { return CharacterSheet.fromJson(JSONObject(it.json)) }
    val hero = kbEntryDao.getAllForKb(campaignKbId(campaignId)).firstOrNull { it.topic == "Player" } ?: return null
    val made = CharacterSheet.fromNote(hero.title, hero.content)
    storyRepository.saveCharacterSheet(campaignId, made)
    return made
}

fun ChatViewModel.watchSheet(campaignId: String?) {
    if (campaignId == watchedCampaign) return
    watchedCampaign = campaignId
    sheetJob?.cancel()
    sheet = null
    if (campaignId == null) return
    sheetJob = scope.launch {
        ensureSheet(campaignId)
        storyRepository.observeCharacterEntity(campaignId).collect { row ->
            sheet = row?.let { try { CharacterSheet.fromJson(JSONObject(it.json)) } catch (t: Throwable) { null } }
        }
    }
}

fun ChatViewModel.updateSheet(change: (CharacterSheet) -> CharacterSheet) {
    val cid = currentCampaignId ?: return
    scope.launch {
        val row = storyRepository.getCharacterEntity(cid) ?: return@launch
        val updated = change(CharacterSheet.fromJson(JSONObject(row.json)))
        storyRepository.saveCharacterSheet(cid, updated)
    }
}

fun ChatViewModel.createBlankSheet() {
    val cid = currentCampaignId ?: return
    scope.launch {
        if (storyRepository.getCharacterEntity(cid) == null) {
            val sheet = DndData.buildCharacterSheet(name = "Adventurer", baseClass = "Fighter", baseRace = "Human", level = 1)
            storyRepository.saveCharacterSheet(cid, sheet)
        }
    }
}

// ------------------------------------------------ Phase 5: Wave & Background Troop Helpers

internal suspend fun ChatViewModel.stepTownTroopsOnCombatRound(campaignId: String) {
    val townId = activeTroopEngagement?.townMapId
        ?: activeRoomMap?.takeIf { com.dmgallery.campfire.dnd.DndTownMapGenerator.isTownMapType(it.roomType) }?.mapId
        ?: return
    val townEntity = storyRepository.getRoomMap(townId) ?: return
    val townMap = ActiveRoomMapState.fromEntity(townEntity) ?: return
    val engaged = activeTroopEngagement?.let { eng ->
        setOfNotNull(eng.alliedTroopId.takeIf { it.isNotBlank() }, eng.enemyTroopId)
    }.orEmpty()
    val res = TroopEngine.stepBackgroundTownTroops(
        campaignId = campaignId,
        townMap = townMap,
        storyRepository = storyRepository,
        campaignDao = campaignDao,
        rounds = 1,
        engagedTroopIds = engaged,
        playerOutOfCombat = false,
        stepSeed = System.currentTimeMillis()
    )
    activeTownTroops = res.updatedTroops
    if (activeRoomMap?.mapId == townMap.mapId && res.moveAnimations.isNotEmpty()) {
        emitMapMoveAnimations(res.moveAnimations)
    }
    if (res.autoResolveLogs.isNotEmpty()) {
        val logLine = res.autoResolveLogs.last()
        turnMessage = logLine
    }
}

internal suspend fun ChatViewModel.handleWaveClearedOrFinishVictory(
    campaignId: String,
    engagement: TroopEngagementState,
    combat: CombatState,
    turn: TurnState,
    updatedSheet: CharacterSheet
): Boolean {
    val res = TroopEngine.onWaveEnemiesDefeated(
        campaignId = campaignId,
        engagement = engagement,
        combat = combat,
        turn = turn,
        sheet = updatedSheet,
        storyRepository = storyRepository
    )
    activeTroopEngagement = res.engagement
    sheet = res.sheet
    storyRepository.saveCharacterSheet(campaignId, res.sheet)

    if (res.replenishedNextWave) {
        combatState = res.combatState
        turnState = res.turnState
        saveCombatAndTurnState(campaignId)
        turnMessage = res.statusMessage
        stepTownTroopsOnCombatRound(campaignId)
        activeTownTroops = storyRepository.getTroopsForTownMap(campaignId, engagement.townMapId)
        return true
    }

    combatState = CombatState.EMPTY
    turnState = res.turnState
    canYieldCurrentFight = false
    if (res.restoredTownMap != null) {
        activeRoomMap = res.restoredTownMap
    }
    activeTownTroops = storyRepository.getTroopsForTownMap(campaignId, engagement.townMapId)
    walkMapMessage = res.statusMessage
    saveCombatAndTurnState(campaignId)
    return false
}

internal suspend fun ChatViewModel.handleWaveFleeReturnToTown(
    campaignId: String,
    engagement: TroopEngagementState,
    combat: CombatState,
    turn: TurnState
) {
    val res = TroopEngine.fleeWaveEngagement(
        campaignId = campaignId,
        engagement = engagement,
        combat = combat,
        turn = turn,
        storyRepository = storyRepository
    )
    activeTroopEngagement = null
    canYieldCurrentFight = false
    turnState = TurnState(allies = res.restoredCompanions)
    res.restoredTownMap?.let { activeRoomMap = it }
    activeTownTroops = storyRepository.getTroopsForTownMap(campaignId, engagement.townMapId)
    walkMapMessage = res.statusMessage
}

internal suspend fun ChatViewModel.abortWaveEngagementIfAny(
    campaignId: String,
    combat: CombatState,
    turn: TurnState
) {
    val eng = activeTroopEngagement ?: return
    handleWaveFleeReturnToTown(campaignId, eng, combat, turn)
}
