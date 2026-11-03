package com.dmgallery.campfire

import android.app.Application
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.content.Context
import android.net.Uri
import java.io.FileOutputStream
import java.io.IOException
import com.dmgallery.campfire.estimator.*
import com.dmgallery.campfire.estimator.DisplayMode
import com.dmgallery.campfire.estimator.ui.*
import com.dmgallery.campfire.estimator.receipts.*
import com.dmgallery.campfire.estimator.receipts.ui.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import kotlinx.coroutines.withContext
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import android.Manifest
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import com.dmgallery.campfire.ui.theme.CampfireTheme
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.AndroidViewModel
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.text.font.FontFamily
import com.google.ai.edge.litertlm.tool
import org.json.JSONArray
import org.json.JSONObject


const val MODEL_FILE = "gemma-4-E2B-it.litertlm"
const val KB_TEST_ENABLED = true
 const val GENERAL_KB_ID = "general"
const val DM_PROFILE_ID = "dnd-dm"
const val HELPER_PROFILE_ID = "dnd-helper"


fun campaignKbId(campaignId: String) = "campaign:$campaignId"
const val SYSTEM_PROMPT = "You are Campfire, a helpful AI assistant. You have access to tools for web search, an offline Kiwix reference library, and user notes. Use them when you need to verify facts, look up specifications, or find current information. Be helpful, friendly, and keep answers concise."

enum class AppScreen {
    HOME,
    CHAT,
    CREATE_PROFILE,
    RECENT_CHATS,
    MODEL_MANAGER,
    KIWIX_LIBRARY,
    KIWIX_READER,
    KIWIX_DOWNLOADER,
    KB_BROWSER,
    KB_HUB,
    DND_LIST,
    DND_CAMPAIGN,
    DND_BUILDER,
    DND_BUILDING,
    LOCAL_DREAM,
    VIEW_IMAGES,
    MUSIC_STUDIO,
    CREDITS,
    CHESS,
    ESTIMATOR_HOME,
    ESTIMATE_NEW,
    ESTIMATE_REVIEW,
    RECEIPT_CAPTURE,
    RECEIPT_REVIEW,
    RECEIPT_LIST,
    PROJECT_LIST,
    PROJECT_DETAIL,
    YEAR_ARCHIVE
}

enum class ModelCategory {
    LLM, STT, TTS, ZIM
}

data class ChatMessage(
    val fromUser: Boolean,
    val text: String,
    val stats: String = "",
    val thinking: String = "",
    val imagePath: String = ""
)

data class PresetModelInfo(
    val name: String,
    val description: String,
    val fileName: String,
    val downloadUrl: String,
    val sizeText: String
)

class ChatViewModel(app: Application) : AndroidViewModel(app) {
    private val database = DatabaseProvider.get(app)
    private val profileDao = database.profileDao()
    private val chatDao = database.chatDao()
    private val messageDao = database.messageDao()
    private val kbEntryDao = database.kbEntryDao()
    private val relationDao = database.relationDao()
    private val campaignDao = database.campaignDao()

    private val characterDao = database.characterDao()
    val voiceEngine = CampfireVoiceEngine(app)
    val storyDao = database.storyDao()
    val storyRepository = StoryRepository(storyDao, kbEntryDao, campaignDao, characterDao, relationDao)
    var sheet by mutableStateOf<CharacterSheet?>(null)
        private set
    var activeKbTools: KbTools? = null
    val turnGuard = TurnGuard()

    var showDndOptions by mutableStateOf(
        getApplication<Application>()
            .getSharedPreferences("prefs", android.content.Context.MODE_PRIVATE)
            .getBoolean("show_dnd_options", true)
    )
        private set

    fun updateShowDndOptions(enabled: Boolean) {
        showDndOptions = enabled
        getApplication<Application>()
            .getSharedPreferences("prefs", android.content.Context.MODE_PRIVATE)
            .edit()
            .putBoolean("show_dnd_options", enabled)
            .apply()
    }

    fun updateEnemyHp(enemyId: String, delta: Int) {
        val updatedEnemies = combatState.enemies.map {
            if (it.id == enemyId) it.copy(hp = (it.hp + delta).coerceAtLeast(0)) else it
        }
        combatState = combatState.copy(enemies = updatedEnemies)
    }

    var turnState by mutableStateOf(TurnState())
        private set

    var turnMessage by mutableStateOf("")
        private set

    fun doTurnAction(action: (CharacterSheet) -> TurnOutcome) {
        val currentSheet = sheet ?: return
        turnMessage = ""
        val outcome = action(currentSheet)
        if (!outcome.ok) {
            turnMessage = outcome.message
            return
        }
        combatState = outcome.combat
        turnState = outcome.turn
        sheet = outcome.sheet

        val cid = currentCampaignId
        if (cid != null) {
            scope.launch {
                characterDao.save(CharacterEntity(cid, outcome.sheet.toJson().toString(), System.currentTimeMillis()))
            }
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
                lootReward = DndRules.rollLoot(outcome.combat.enemies, outcome.sheet.level)
            )
            scope.launch { sendCombatTurn(roundRes) }
        } else if (outcome.shouldAutoEndTurn) {
            turnMessage = "All Movement, Action, and Bonus Action used — ending turn..."
            endPlayerTurn()
        }
    }

    private suspend fun decideEnemyTurnsWithLlm(combat: CombatState, currentSheet: CharacterSheet): Map<String, EnemyTurnDecision> {
        val living = combat.enemies.filter { !it.isDown }
        if (living.isEmpty()) return emptyMap()
        val e = engine ?: return BattleMap.parseAndValidateEnemyDecisions("", combat)
        var rawOut = ""
        try {
            val prompt = BattleMap.buildEnemyTacticalPrompt(combat, currentSheet)
            kotlinx.coroutines.withTimeout(6000L) {
                e.createConversation(
                    ConversationConfig(
                        systemInstruction = Contents.of("You decide enemy movement and actions on a D&D 5e battlegrid. Choose ONLY from the listed allowed actions and bonus actions. Never invent weapons."),
                        thinkingConfig = ThinkingConfig(enableThinking = false),
                        samplerConfig = SamplerConfig(topK = 20, topP = 0.9, temperature = 0.3),
                        maxOutputToken = 160
                    )
                ).use { c ->
                    c.sendMessageAsync(prompt).collect { chunk -> rawOut += chunk.toString() }
                }
            }
        } catch (_: Throwable) { }
        return BattleMap.parseAndValidateEnemyDecisions(rawOut, combat)
    }

    private fun extractSceneAndNpcStats(allNotes: List<KbEntryEntity>, playerLevel: Int): Triple<String, String, Map<String, EnemyStats>> {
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
    private val _unusedBattlemapMarker = 0
    private fun _noopMarker() {
        if (false) {
        }
    }

    fun endPlayerTurn() {
        if (busy) return
        val currentSheet = sheet ?: return
        busy = true
        scope.launch {
            try {
                val decisions = decideEnemyTurnsWithLlm(combatState, currentSheet)
                val endRes = CombatTurns.endTurn(combatState, turnState, currentSheet, enemyDecisions = decisions)
                val roundRes = endRes.round
                combatState = roundRes.updatedCombatState
                turnState = endRes.outcome.turn
                sheet = roundRes.updatedSheet

                val cid = currentCampaignId
                if (cid != null) {
                    characterDao.save(CharacterEntity(cid, roundRes.updatedSheet.toJson().toString(), System.currentTimeMillis()))
                }

                sendCombatTurn(roundRes)
            } catch (t: Throwable) {
                android.util.Log.e("Combat", "Error ending turn: ${t.message}")
            } finally {
                busy = false
            }
        }
    }

    fun performDeathSave() {
        if (busy) return
        val currentSheet = sheet ?: return
        busy = true
        scope.launch {
            try {
                val endRes = CombatTurns.deathSaveTurn(combatState, turnState, currentSheet)
                val roundRes = endRes.round
                combatState = roundRes.updatedCombatState
                turnState = endRes.outcome.turn
                sheet = roundRes.updatedSheet

                val cid = currentCampaignId
                if (cid != null) {
                    characterDao.save(CharacterEntity(cid, roundRes.updatedSheet.toJson().toString(), System.currentTimeMillis()))
                }

                sendCombatTurn(roundRes)
            } catch (t: Throwable) {
                android.util.Log.e("Combat", "Error performing death save: ${t.message}")
            } finally {
                busy = false
            }
        }
    }

    fun addCompanion(name: String, template: String = name) {
        turnState = CombatTurns.addCompanion(turnState, name, template)
    }

    fun levelUp() {
        val currentSheet = sheet ?: return
        val (newSheet, notes) = DndData.levelUp(currentSheet)
        sheet = newSheet
        val cid = currentCampaignId
        if (cid != null) {
            scope.launch {
                characterDao.save(CharacterEntity(cid, newSheet.toJson().toString(), System.currentTimeMillis()))
            }
        }
        status = "Leveled up to ${newSheet.level}! ${notes.joinToString("; ")}"
    }

    fun takeShortRest(hitDiceToSpend: Int) {
        val cid = currentCampaignId ?: return
        val currentSheet = sheet ?: return
        val restedSheet = currentSheet.shortRest(hitDiceToSpend)
        sheet = restedSheet
        scope.launch {
            characterDao.save(CharacterEntity(cid, restedSheet.toJson().toString(), System.currentTimeMillis()))
            storyRepository.advanceTime(cid, "short_rest")
            storyRepository.syncMirror(cid)
        }
        status = "Short rest taken: spent $hitDiceToSpend hit dice, HP is now ${restedSheet.hp}/${restedSheet.hpMax}."
    }

    fun takeLongRest() {
        val cid = currentCampaignId ?: return
        val currentSheet = sheet ?: return
        val restedSheet = currentSheet.longRest()
        sheet = restedSheet
        scope.launch {
            characterDao.save(CharacterEntity(cid, restedSheet.toJson().toString(), System.currentTimeMillis()))
            storyRepository.advanceTime(cid, "long_rest")
            storyRepository.syncMirror(cid)
        }
        status = "Long rest taken: HP and spell slots fully restored, 1 exhaustion cleared."
    }

    fun performRoll(rollRequest: String, mode: RollMode, difficulty: Difficulty = Difficulty.MEDIUM, actionContext: String = "") {
        if (busy) return
        val resolved = RollEngine.modifierFor(sheet, rollRequest)
        val rollResult = RollEngine.roll(resolved, difficulty, mode)
        val rollTag = RollEngine.resultMessage(rollResult)
        val cardMsg = if (actionContext.isNotBlank()) "$actionContext\n\n$rollTag" else rollTag
        val cid = currentCampaignId
        if (cid == null) {
            val dmMsg = RollEngine.dmMessage(rollResult, actionContext)
            send(dmMsg, cardMsg)
        } else {
            scope.launch {
                val dmMsg = try {
                    resolveCampaignRollMessage(cid, rollResult, actionContext)
                } catch (_: Throwable) {
                    RollEngine.dmMessage(rollResult, actionContext)
                }
                send(dmMsg, cardMsg)
            }
        }
    }

    private suspend fun detectCampaignArchetype(campaignId: String, allNotes: List<KbEntryEntity>): String {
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

    private fun extractSceneContext(allNotes: List<KbEntryEntity>): Triple<String, List<String>, List<String>> {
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

    private suspend fun tickEscapeClock(
        campaignId: String,
        kbId: String,
        allNotes: List<KbEntryEntity>,
        ticks: Int = 1
    ): String? {
        if (ticks <= 0) return null
        val escapeNote = allNotes.firstOrNull {
            it.title.equals("Escape State", ignoreCase = true) ||
            (it.title.equals("World State", ignoreCase = true) && it.content.contains("Turn counter", ignoreCase = true))
        } ?: return null

        val parsedFields = NoteFormat.parseContent(escapeNote.content)
        val clockUpdate = EscapeClockManager.advanceTurns(parsedFields, ticks) ?: return null

        val dataFields = LinkedHashMap<String, Any>()
        clockUpdate.updatedFields.forEach { (k, v) -> dataFields[k] = v }
        KbNotes.saveFromData(
            dao = kbEntryDao,
            kbId = kbId,
            id = escapeNote.id,
            noteData = NoteData("LORE", escapeNote.title, dataFields),
            pinned = true,
            topic = escapeNote.topic
        )

        if (clockUpdate.stageAdvanced) {
            val waveEnemy = clockUpdate.waveEnemy
            if (!combatState.active) {
                val pairs = CombatEngine.parseEncounterTag("[ENCOUNTER: $waveEnemy]").ifEmpty {
                    listOf(CampaignAliasResolver.defaultMinionName() to 2)
                }
                val namedNpcList = allNotes.map { it.title }
                val (sceneLoc, sceneDesc, npcStats) = extractSceneAndNpcStats(allNotes, sheet?.level ?: 1)
                takeCombatSnapshot()
                combatState = CombatEngine.startOrUpdateCombat(
                    currentState = combatState,
                    encounterPairs = pairs,
                    npcStatsMap = npcStats,
                    namedNpcList = namedNpcList,
                    sceneLocation = sceneLoc,
                    sceneDescription = sceneDesc
                )
                if (combatState.active && sheet != null) {
                    val opened = CombatTurns.openCombat(combatState, turnState, sheet!!)
                    combatState = opened.combat
                    turnState = opened.turn
                    sheet = opened.sheet
                }
            }
            return "[ESCAPE CLOCK STAGE ADVANCED — Turn ${clockUpdate.turnCounter}: ${clockUpdate.currentStageText}. WAVE TRIGGERED! Narrate the incoming wave ($waveEnemy) breaching the area and include [ENCOUNTER: $waveEnemy]!]"
        }
        return null
    }

    private suspend fun applyRollMechanics(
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
            characterDao.save(CharacterEntity(campaignId, currentSheet.toJson().toString(), System.currentTimeMillis()))
        }

        if (consequence.attitudeDelta != 0) {
            val npcNotes = allNotes.filter { it.topic.equals("NPC", ignoreCase = true) || it.topic.equals("NPCs", ignoreCase = true) }
            val targetNpc = npcNotes.firstOrNull { npc ->
                presentNpcs.any { p -> npc.title.contains(p, ignoreCase = true) || p.contains(npc.title, ignoreCase = true) }
            } ?: npcNotes.firstOrNull { npc ->
                currentLocation.isNotBlank() && npc.content.contains(currentLocation, ignoreCase = true)
            }

            if (targetNpc != null) {
                val noteData = KbNotes.getOrUpgradeData(targetNpc)
                val oldScore = (noteData.fields["Attitude"] as? Int)
                    ?: NoteFormat.attitudeScore(noteData.fields["Attitude"]?.toString())
                val newScore = (oldScore + consequence.attitudeDelta).coerceIn(-10, 10)
                noteData.fields["Attitude"] = newScore
                KbNotes.saveFromData(kbEntryDao, kbId, targetNpc.id, noteData, pinned = targetNpc.pinned, topic = targetNpc.topic)
                summary.add("${targetNpc.title} Attitude ${NoteFormat.attitudeText(oldScore)} -> ${NoteFormat.attitudeText(newScore)}")
            }
        }

        if (!consequence.timeAdvance.isNullOrBlank()) {
            val sceneEntry = allNotes.firstOrNull {
                it.topic.equals("Scene", ignoreCase = true) || it.title.equals("Current Scene", ignoreCase = true)
            }
            if (sceneEntry != null) {
                val noteData = KbNotes.getOrUpgradeData(sceneEntry)
                val oldTime = noteData.fields["Time"]?.toString().orEmpty()
                val newTime = if (oldTime.isBlank()) consequence.timeAdvance else "$oldTime (${consequence.timeAdvance})"
                noteData.fields["Time"] = newTime
                KbNotes.saveFromData(kbEntryDao, kbId, sceneEntry.id, noteData, pinned = true, topic = sceneEntry.topic)
                summary.add("Time advanced")
            }
        }

        if (consequence.clockTicks > 0) {
            waveNote = tickEscapeClock(campaignId, kbId, allNotes, consequence.clockTicks)
            summary.add("Clock +${consequence.clockTicks} turn(s)")
        }

        return summary to waveNote
    }

    private suspend fun resolveCampaignRollMessage(
        campaignId: String,
        rollResult: RollResult,
        actionContext: String
    ): String {
        val kbId = campaignKbId(campaignId)
        val allNotes = kbEntryDao.getAllForKb(kbId)
        val archetype = detectCampaignArchetype(campaignId, allNotes)
        val (currentLocation, presentNpcs, connectedLocations) = extractSceneContext(allNotes)

        val clueTrailNote = allNotes.firstOrNull { it.title.equals("Clue Trail", ignoreCase = true) }
        val clues = if (clueTrailNote != null) ClueTracker.parseClueTrail(clueTrailNote.content) else emptyList()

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
            val updatedClues = ClueTracker.markClueFound(clues, nextClue)
            if (clueTrailNote != null) {
                val trailData = NoteData("LORE", "Clue Trail", LinkedHashMap<String, Any>().apply {
                    put("DM only", ClueTracker.renderClueTrail(updatedClues))
                })
                KbNotes.saveFromData(kbEntryDao, kbId, clueTrailNote.id, trailData, pinned = clueTrailNote.pinned, topic = "DM Only: Story")
            }
            val progressNote = allNotes.firstOrNull { it.title.equals("Clue Progress", ignoreCase = true) }
            val progressData = NoteData("LORE", "Clue Progress", LinkedHashMap<String, Any>().apply {
                put("DM only", ClueTracker.renderClueProgress(updatedClues))
            })
            KbNotes.saveFromData(kbEntryDao, kbId, progressNote?.id, progressData, pinned = true, topic = "DM Only: Story")
        }

        val consequence = RollConsequenceMenu.pick(
            genre = archetype,
            tier = tier,
            skill = rollResult.resolved.label,
            minionNameOverride = CampaignAliasResolver.defaultMinionName()
        )
        val (mechSummary, waveNote) = applyRollMechanics(
            campaignId = campaignId,
            kbId = kbId,
            allNotes = allNotes,
            currentLocation = currentLocation,
            presentNpcs = presentNpcs,
            consequence = consequence
        )

        val altRoute = if (tier == RollOutcomeTier.FAIL || tier == RollOutcomeTier.NAT_1) {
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

    data class CombatSnapshot(
        val sheetJson: String,
        val lastMessageText: String
    )

    var combatSnapshot by mutableStateOf<CombatSnapshot?>(null)
        private set
    var playerFallen by mutableStateOf(false)
        private set

    fun takeCombatSnapshot() {
        val s = sheet ?: return
        val lastText = messages.lastOrNull()?.text.orEmpty()
        combatSnapshot = CombatSnapshot(s.toJson().toString(), lastText)
    }

    fun retryCombatSnapshot() {
        val snap = combatSnapshot ?: return
        try {
            val restoredSheet = CharacterSheet.fromJson(JSONObject(snap.sheetJson))
            sheet = restoredSheet
            combatState = CombatState.EMPTY
            playerFallen = false

            val cid = currentCampaignId
            if (cid != null) {
                scope.launch {
                    characterDao.save(CharacterEntity(cid, restoredSheet.toJson().toString(), System.currentTimeMillis()))
                }
            }

            if (snap.lastMessageText.isNotBlank()) {
                val idx = messages.indexOfFirst { it.text == snap.lastMessageText }
                if (idx >= 0 && idx < messages.size - 1) {
                    val toRemove = messages.subList(idx + 1, messages.size).toList()
                    messages.removeAll(toRemove)
                }
            }
            status = "Restored fight snapshot"
        } catch (t: Throwable) {
            status = "Could not restore snapshot: ${t.message}"
        }
    }

    fun performCombatTurn(
        playerAttack: Attack?,
        targetEnemyId: String?,
        mode: RollMode = RollMode.NORMAL
    ) {
        if (busy) return
        val currentSheet = sheet ?: return
        busy = true

        scope.launch {
            try {
                val roundRes = CombatEngine.processCombatRound(
                    currentState = combatState,
                    playerSheet = currentSheet,
                    playerAttack = playerAttack,
                    targetEnemyId = targetEnemyId,
                    mode = mode
                )

                combatState = roundRes.updatedCombatState
                sheet = roundRes.updatedSheet

                val cid = currentCampaignId
                if (cid != null) {
                    characterDao.save(CharacterEntity(cid, roundRes.updatedSheet.toJson().toString(), System.currentTimeMillis()))
                }

                sendCombatTurn(roundRes)
            } catch (t: Throwable) {
                android.util.Log.e("Combat", "Error during combat turn: ${t.message}")
            } finally {
                busy = false
            }
        }
    }

    private suspend fun sendCombatTurn(roundRes: CombatRoundResult) {
        val userMessageId = java.util.UUID.randomUUID().toString()
        val assistantMessageId = java.util.UUID.randomUUID().toString()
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
            val e = ensureEngine()
            val conv = conversation ?: newConversation(e, messageDao.observeForChat(chatId).first())

            val combatPrompt = "$dmText\n\n[Narrate this turn in 2 to 3 sentences. Something in the scene must change. Do not mention numbers, AC, HP or dice. Do not output options or tags.]"

            val t0 = System.currentTimeMillis()
            var first = -1L
            var reply = ""
            var thought = ""

            try {
                kotlinx.coroutines.withTimeout(DndConfig.DM_TIMEOUT_MS) {
                    conv.sendMessageAsync(combatPrompt).collect { chunk ->
                        if (first < 0) first = System.currentTimeMillis() - t0
                        val chunkText = chunk.toString()
                        reply += chunkText
                        val t = chunk.channels["thought"].orEmpty()
                        if (t.isNotEmpty()) {
                            thought = if (thought.isNotEmpty() && t.startsWith(thought)) t else thought + t
                        }

                        val displayReply = reply
                            .replace(Regex("<\\|tool_call\\>.*?(<\\|\\>|$)", RegexOption.DOT_MATCHES_ALL), "")
                            .replace("<|tool_call>", "")
                            .replace("<|observation>", "")
                            .replace("<|>", "")
                            .trim()

                        messages[replyIdx] = messages[replyIdx].copy(text = displayReply, thinking = thought)
                    }
                }
            } catch (t: Throwable) {
                reply = RepetitionGuard.trimToLastSentence(reply)
            }

            val cleanReply = reply
                .replace(Regex("<\\|tool_call\\>.*?<\\|\\>", RegexOption.DOT_MATCHES_ALL), "")
                .replace("<|tool_call>", "")
                .replace("<|observation>", "")
                .replace("<|>", "")
                .trim()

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

            // Scribe Timing: Run scribe ONCE when combat ends over the whole fight!
            if (roundRes.combatEnded) {
                currentCampaignId?.let { cid -> storyRepository.advanceTime(cid, "combat") }
                val fightMessages = messageDao.observeForChat(chatId).first().takeLast(12)
                val fullFightText = fightMessages.filter { !it.fromUser }.joinToString("\n") { it.text }
                runScribe(chatId, "Combat finished", fullFightText)
            }

            rebuildContext(chatId)
        } catch (t: Throwable) {
            status = "Combat narration error: ${t.message}"
        }
    }
    private var sheetJob: Job? = null
    private var watchedCampaign: String? = "-"
    var combatState by mutableStateOf(CombatState.EMPTY)
        private set

    var profiles by mutableStateOf<List<ProfileEntity>>(emptyList())
        private set
    var kbEntries by mutableStateOf<List<KbEntryEntity>>(emptyList())
        private set
    var campaigns by mutableStateOf<List<CampaignEntity>>(emptyList())
        private set
    var selectedCampaignId by mutableStateOf<String?>(null)
        private set
    var activeKbId by mutableStateOf(GENERAL_KB_ID)
        private set
    private var kbJob: Job? = null

    var pendingKbProposal by mutableStateOf<KbProposal?>(null)
        private set
    private var proposalDeferred: CompletableDeferred<KbDecision>? = null
    var buildSteps by mutableStateOf<List<BuildStep>>(emptyList())
        private set
    var buildLive by mutableStateOf("")
        private set
    var buildError by mutableStateOf<String?>(null)
        private set
    var buildRunning by mutableStateOf(false)
        private set
    var buildFinished by mutableStateOf(false)
        private set
    var buildCampaignId by mutableStateOf<String?>(null)
        private set
    var buildReviewKnobs by mutableStateOf(CampaignKnobs())
        private set
    var buildReviewSkinText by mutableStateOf("")
    private var buildJob: Job? = null

    private suspend fun loadBuildReviewState(campaignId: String) {
        val c = campaignDao.getById(campaignId) ?: return
        CampaignAliasResolver.loadFromBuildState(c.id, c.buildState)
        buildReviewKnobs = CampaignAliasResolver.getActiveKnobs()
        val skin = CampaignAliasResolver.getActiveSkin() ?: CampaignSkin.defaultFantasy()
        buildReviewSkinText = skin.toLabeledLines()
    }

    fun saveEditedSkin(campaignId: String, rawSkinText: String = buildReviewSkinText) {
        scope.launch {
            val c = campaignDao.getById(campaignId) ?: return@launch
            val updatedState = applyEditedSkinToBuildState(campaignId, c.buildState, rawSkinText)
            campaignDao.save(c.copy(buildState = updatedState, updatedAt = System.currentTimeMillis()))
            val skin = CampaignAliasResolver.getActiveSkin() ?: CampaignSkin.defaultFantasy()
            buildReviewSkinText = skin.toLabeledLines()
        }
    }

    fun rebuildCampaign(campaignId: String) {
        if (!ready || busy || buildRunning) return
        scope.launch {
            val c = campaignDao.getById(campaignId) ?: return@launch
            val oldState = try { JSONObject(c.buildState.ifBlank { "{}" }) } catch (_: Throwable) { JSONObject() }
            val inputObj = oldState.optJSONObject("input") ?: JSONObject()
            val resetState = JSONObject().put("input", inputObj).put("done", JSONArray()).toString()
            campaignDao.save(c.copy(buildState = resetState, updatedAt = System.currentTimeMillis()))
            kbEntryDao.deleteAllForKb(campaignKbId(campaignId))
            characterDao.deleteForCampaign(campaignId)
            resumeCampaignBuild(campaignId)
        }
    }

    private fun stepsFromState(state: String): List<BuildStep> {
        val done = HashSet<String>()
        try {
            JSONObject(state.ifBlank { "{}" }).optJSONArray("done")?.let {
                for (i in 0 until it.length()) done.add(it.getString(i))
            }
        } catch (t: Throwable) { }
        return ROUNDS.map { BuildStep(it.id, it.label, if (it.id in done) 2 else 0) }
    }

    private suspend fun ensureSheet(campaignId: String): CharacterSheet? {
        characterDao.getForCampaign(campaignId)?.let { return CharacterSheet.fromJson(JSONObject(it.json)) }
        val hero = kbEntryDao.getAllForKb(campaignKbId(campaignId)).firstOrNull { it.topic == "Player" } ?: return null
        val made = CharacterSheet.fromNote(hero.title, hero.content)
        characterDao.save(CharacterEntity(campaignId, made.toJson().toString(), System.currentTimeMillis()))
        return made
    }

    fun watchSheet(campaignId: String?) {
        if (campaignId == watchedCampaign) return
        watchedCampaign = campaignId
        sheetJob?.cancel()
        sheet = null
        if (campaignId == null) return
        sheetJob = scope.launch {
            ensureSheet(campaignId)
            characterDao.observeForCampaign(campaignId).collect { row ->
                sheet = row?.let { try { CharacterSheet.fromJson(JSONObject(it.json)) } catch (t: Throwable) { null } }
            }
        }
    }

    fun updateSheet(change: (CharacterSheet) -> CharacterSheet) {
        val cid = currentCampaignId ?: return
        scope.launch {
            val row = characterDao.getForCampaign(cid) ?: return@launch
            val updated = change(CharacterSheet.fromJson(JSONObject(row.json)))
            characterDao.save(CharacterEntity(cid, updated.toJson().toString(), System.currentTimeMillis()))
        }
    }

    fun createBlankSheet() {
        val cid = currentCampaignId ?: return
        scope.launch {
            if (characterDao.getForCampaign(cid) == null) {
                characterDao.save(CharacterEntity(cid, CharacterSheet().toJson().toString(), System.currentTimeMillis()))
            }
        }
    }

    private suspend fun applyPlayerBlocks(campaignId: String, blocks: List<ScribeBlock>): List<String> {
        val pb = blocks.filter { it.kind == "PLAYER" }
        if (pb.isEmpty()) return emptyList()
        val row = characterDao.getForCampaign(campaignId) ?: return emptyList()
        val start = CharacterSheet.fromJson(JSONObject(row.json))
        var s = start
        val changes = ArrayList<String>()
        for (b in pb) {
            for ((label, raw) in b.fields) {
                val v = NoteFormat.cleanValue(raw, 80) ?: continue
                val n = Regex("[+-]?\\d+").find(v)?.value?.toIntOrNull()
                when (label.lowercase()) {
                    "hp change" -> if (n != null && n != 0) {
                        val hurt = n > 0 && Regex("damage|hurt|lost|loses|took|takes", RegexOption.IGNORE_CASE).containsMatchIn(v)
                        val old = s.hp
                        s = s.withHpChange((if (hurt) -n else n).coerceIn(-60, 60))
                        if (s.hp != old) changes.add("HP $old → ${s.hp}")
                    }
                    "gold change" -> if (n != null && n != 0) {
                        val old = s.gold
                        s = s.copy(gold = (s.gold + n.coerceIn(-1000, 1000)).coerceAtLeast(0))
                        changes.add("Gold $old → ${s.gold}")
                    }
                    "gained item", "gained" -> CharacterSheet.parseItem(v)?.let { s = s.withItem(it); changes.add("+ ${it.name}") }
                    "lost item", "lost" -> CharacterSheet.parseItem(v)?.let { s = s.withoutItem(it); changes.add("− ${it.name}") }
                    "condition added", "condition" -> { s = s.withCondition(v); changes.add("Condition: ${v.lowercase()}") }
                    "condition removed" -> { s = s.withoutCondition(v); changes.add("Cured: ${v.lowercase()}") }
                    "spell slot used" -> if (n != null && n in 1..9) { s = s.useSlot(n); changes.add("Spell slot L$n used") }
                }
            }
        }
        if (s != start) characterDao.save(CharacterEntity(campaignId, s.toJson().toString(), System.currentTimeMillis()))
        return changes.map { "Character: $it" }
    }

    private suspend fun builderCall(e: Engine, system: String, input: String, s: GenSettings): String {
        var out = ""
        buildLive = ""
        e.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(system),
                thinkingConfig = ThinkingConfig(enableThinking = s.thinking),
                samplerConfig = SamplerConfig(
                    topK = s.topK,
                    topP = s.topP.toDouble(),
                    temperature = s.temperature.toDouble()
                ),
                maxOutputToken = s.maxTokens
            )
        ).use { c ->
            c.sendMessageAsync(input).collect { chunk ->
                out += chunk.toString()
                buildLive = out.takeLast(500)
            }
        }
        android.util.Log.d("Builder", "round output: ${out.take(600)}")
        return out.trim()
    }

    private suspend fun runBuild(id: String) {
        try {
            conversation?.close()
            conversation = null
            val e = reloadEngine(DndConfig.CONTEXT_WINDOW)
            val builder = CampaignBuilder(
                dao = kbEntryDao,
                campaignDao = campaignDao,
                characterDao = characterDao,
                relationDao = relationDao,
                call = { system, input, s -> builderCall(e, system, input, s) },
                onStep = { stepId, st ->
                    buildSteps = buildSteps.map { if (it.id == stepId) it.copy(state = st) else it }
                }
            )
            builder.run(id)
            loadBuildReviewState(id)
            buildFinished = true
        } catch (c: CancellationException) {
            buildError = "Stopped. Your progress is saved. Tap Resume to continue."
        } catch (t: Throwable) {
            buildError = t.message ?: t::class.simpleName
        } finally {
            stopBuildService()
            engine?.let { eng ->
                try { conversation = newConversation(eng) } catch (t: Throwable) { }
            }
            buildRunning = false
            busy = false
            buildLive = ""
        }
    }

    private fun startBuildService() {
        try {
            val context = getApplication<Application>()
            val intent = Intent(context, CampaignBuildService::class.java)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        } catch (_: Throwable) {}
    }

    private fun stopBuildService() {
        try {
            val context = getApplication<Application>()
            context.stopService(Intent(context, CampaignBuildService::class.java))
        } catch (_: Throwable) {}
    }

    fun startCampaignBuild(input: BuildInput) {
        if (!ready || busy || buildRunning) return
        startBuildService()
        val id = java.util.UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val state = JSONObject().put("input", input.toJson()).put("done", JSONArray()).toString()
        buildCampaignId = id
        buildSteps = stepsFromState(state)
        buildError = null
        buildFinished = false
        buildLive = ""
        buildRunning = true
        busy = true
        buildJob = scope.launch {
            try {
                campaignDao.save(
                    CampaignEntity(
                        id = id,
                        name = input.name.ifBlank { "New campaign" },
                        premise = input.idea.take(300),
                        createdAt = now,
                        updatedAt = now,
                        buildState = state
                    )
                )
            } catch (t: Throwable) {
                buildError = "Could not start: ${t.message}"
                buildRunning = false
                busy = false
                stopBuildService()
                return@launch
            }
            runBuild(id)
        }
    }

    fun resumeCampaignBuild(id: String) {
        if (!ready || busy || buildRunning) return
        startBuildService()
        buildCampaignId = id
        buildError = null
        buildFinished = false
        buildLive = ""
        buildRunning = true
        busy = true
        buildJob = scope.launch {
            buildSteps = stepsFromState(campaignDao.getById(id)?.buildState.orEmpty())
            runBuild(id)
        }
    }

    fun openBuildProgress(id: String) {
        if (buildRunning) return
        buildCampaignId = id
        buildError = null
        buildLive = ""
        scope.launch {
            val c = campaignDao.getById(id)
            buildSteps = stepsFromState(c?.buildState.orEmpty())
            val finished = c != null && !c.buildIncomplete()
            if (c != null) loadBuildReviewState(id)
            buildFinished = finished
        }
    }

    fun cancelBuild() {
        buildJob?.cancel()
    }

    fun splitOpeningScene(raw: String): Pair<String, String> {
        val clean = raw.trim()
        if (clean.isEmpty()) return "" to ""

        if (clean.contains("SCENE:", ignoreCase = true) && clean.contains("NARRATION:", ignoreCase = true)) {
            val scenePart = clean.substringAfter("SCENE:", "").substringBefore("NARRATION:", "").trim()
            val narrationPart = clean.substringAfter("NARRATION:", "").trim()
            return scenePart to narrationPart
        } else if (clean.contains("NARRATION:", ignoreCase = true)) {
            val scenePart = clean.substringBefore("NARRATION:", "").replace("SCENE:", "", ignoreCase = true).trim()
            val narrationPart = clean.substringAfter("NARRATION:", "").trim()
            return scenePart to narrationPart
        } else if (clean.contains("SCENE:", ignoreCase = true)) {
            val scenePart = clean.substringAfter("SCENE:", "").trim()
            return scenePart to ""
        }

        return "" to clean
    }

    private suspend fun repairStuckCampaign(campaignId: String, chatId: String) {
        val msgs = messageDao.observeForChat(chatId).first()
        val firstDmMsg = msgs.firstOrNull { !it.fromUser }
        if (firstDmMsg != null && (firstDmMsg.text.trim() == "The story begins." || firstDmMsg.text.trim() == "The story begins")) {
            val kbId = campaignKbId(campaignId)
            val allNotes = kbEntryDao.getAllForKb(kbId)
            val openingNote = allNotes.firstOrNull { it.topic == "DM Only: Story" && it.title.equals("Opening Scene", ignoreCase = true) }
            var rawOpening = openingNote?.content.orEmpty()
            if (rawOpening.isBlank()) {
                val camp = campaignDao.getById(campaignId)
                if (camp != null) {
                    rawOpening = try {
                        JSONObject(camp.buildState.ifBlank { "{}" }).optString("opening")
                    } catch (_: Throwable) { "" }
                }
            }
            if (rawOpening.isNotBlank()) {
                val (scenePart, narrationPart) = splitOpeningScene(rawOpening)
                val realNarration = narrationPart.ifBlank { rawOpening }
                if (realNarration.isNotBlank()) {
                    messageDao.save(firstDmMsg.copy(text = realNarration))
                }
                if (scenePart.isNotBlank()) {
                    val now = System.currentTimeMillis()
                    val existingScene = allNotes.firstOrNull { it.topic.equals("Scene", ignoreCase = true) || it.title.equals("Current Scene", ignoreCase = true) }
                    val sceneNote = (existingScene ?: KbEntryEntity(
                        id = java.util.UUID.randomUUID().toString(),
                        kbId = kbId,
                        topic = "Scene",
                        title = "Current Scene",
                        content = scenePart,
                        pinned = true,
                        createdAt = now,
                        updatedAt = now
                    )).copy(content = scenePart, topic = "Scene", pinned = true, updatedAt = now)
                    kbEntryDao.save(sceneNote)
                    try {
                        val sceneFields = NoteFormat.parseContent(scenePart)
                        WorldMap.recordVisit(kbEntryDao, kbId, sceneFields["Location"], null, sceneFields["Situation"])
                        val presentStr = sceneFields["Present"].orEmpty()
                        if (presentStr.isNotBlank()) {
                            val npcNames = presentStr.split(",", ";", "and", "&").map { it.trim().split("(", " - ").first().trim() }.filter { it.isNotBlank() && !it.equals("Player", ignoreCase = true) }
                            for (n in npcNames) {
                                val match = allNotes.firstOrNull { (it.topic.equals("NPC", ignoreCase = true) || it.topic.equals("NPCs", ignoreCase = true)) && (it.title.equals(n, ignoreCase = true) || it.title.startsWith(n, ignoreCase = true)) }
                                if (match != null) {
                                    val d = KbNotes.getOrUpgradeData(match)
                                    if (d.fields["Met"] != "yes") {
                                        d.fields["Met"] = "yes"
                                        KbNotes.saveFromData(kbEntryDao, kbId, match.id, d, pinned = match.pinned, topic = match.topic)
                                    }
                                }
                            }
                        }
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        android.util.Log.e("WorldMap", "Could not record the opening location", e)
                    }
                }
            }
        }
    }

    fun startBuiltCampaign(campaignId: String) {
        if (busy || buildRunning) return
        scope.launch {
            try {
                val camp = campaignDao.getById(campaignId) ?: return@launch
                val kbId = campaignKbId(campaignId)
                val allNotes = kbEntryDao.getAllForKb(kbId)
                val openingNote = allNotes.firstOrNull { it.topic == "DM Only: Story" && it.title.equals("Opening Scene", ignoreCase = true) }
                var rawOpening = openingNote?.content.orEmpty()
                if (rawOpening.isBlank()) {
                    rawOpening = try {
                        JSONObject(camp.buildState.ifBlank { "{}" }).optString("opening")
                    } catch (_: Throwable) { "" }
                }

                val (scenePart, narrationPart) = splitOpeningScene(rawOpening)
                val firstNarration = narrationPart.ifBlank { rawOpening }

                val now = System.currentTimeMillis()
                val chatId = java.util.UUID.randomUUID().toString()

                if (scenePart.isNotBlank()) {
                    val existingScene = allNotes.firstOrNull { it.topic.equals("Scene", ignoreCase = true) || it.title.equals("Current Scene", ignoreCase = true) }
                    val sceneNote = (existingScene ?: KbEntryEntity(
                        id = java.util.UUID.randomUUID().toString(),
                        kbId = kbId,
                        topic = "Scene",
                        title = "Current Scene",
                        content = scenePart,
                        pinned = true,
                        createdAt = now,
                        updatedAt = now
                    )).copy(content = scenePart, topic = "Scene", pinned = true, updatedAt = now)
                    kbEntryDao.save(sceneNote)
                    try {
                        val sceneFields = NoteFormat.parseContent(scenePart)
                        WorldMap.recordVisit(kbEntryDao, kbId, sceneFields["Location"], null, sceneFields["Situation"])
                        val presentStr = sceneFields["Present"].orEmpty()
                        if (presentStr.isNotBlank()) {
                            val npcNames = presentStr.split(",", ";", "and", "&").map { it.trim().split("(", " - ").first().trim() }.filter { it.isNotBlank() && !it.equals("Player", ignoreCase = true) }
                            for (n in npcNames) {
                                val match = allNotes.firstOrNull { (it.topic.equals("NPC", ignoreCase = true) || it.topic.equals("NPCs", ignoreCase = true)) && (it.title.equals(n, ignoreCase = true) || it.title.startsWith(n, ignoreCase = true)) }
                                if (match != null) {
                                    val d = KbNotes.getOrUpgradeData(match)
                                    if (d.fields["Met"] != "yes") {
                                        d.fields["Met"] = "yes"
                                        KbNotes.saveFromData(kbEntryDao, kbId, match.id, d, pinned = match.pinned, topic = match.topic)
                                    }
                                }
                            }
                        }
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        android.util.Log.e("WorldMap", "Could not record the opening location", e)
                    }
                }

                chatDao.save(
                    ChatEntity(
                        id = chatId,
                        title = "Session 1",
                        profileId = DM_PROFILE_ID,
                        createdAt = now,
                        updatedAt = now,
                        campaignId = campaignId
                    )
                )

                if (firstNarration.isNotBlank()) {
                    messageDao.save(
                        MessageEntity(
                            id = java.util.UUID.randomUUID().toString(),
                            chatId = chatId,
                            fromUser = true,
                            text = "Begin the campaign.",
                            createdAt = now
                        )
                    )
                    messageDao.save(
                        MessageEntity(
                            id = java.util.UUID.randomUUID().toString(),
                            chatId = chatId,
                            fromUser = false,
                            text = firstNarration,
                            createdAt = now + 1
                        )
                    )
                    selectCampaign(campaignId)
                    openChat(chatId)
                } else {
                    selectCampaign(campaignId)
                    openChat(chatId)
                    send("Begin the campaign.")
                }
            } catch (t: Throwable) {
                status = "Could not start the campaign: ${t.message}"
            }
        }
    }


    val kiwixCategoryDao = database.kiwixCategoryDao()
    var kiwixCategories by mutableStateOf<List<KiwixCategoryEntity>>(emptyList())
        private set

    fun addKiwixCategory(name: String) {
        if (name.isBlank()) return
        scope.launch {
            kiwixCategoryDao.save(KiwixCategoryEntity(name.trim()))
        }
    }

    fun deleteKiwixCategory(name: String) {
        if (name.equals("General", ignoreCase = true)) return
        scope.launch {
            kiwixCategoryDao.delete(name)
        }
    }

    fun assignKiwixBookCategory(bookName: String, category: String) {
        scope.launch {
            kiwixBookDao.save(KiwixBookEntity(bookName, category))
        }
    }

    fun requestKbApproval(proposal: KbProposal): KbDecision {
        val deferred = CompletableDeferred<KbDecision>()
        proposalDeferred = deferred
        pendingKbProposal = proposal
        val result = runBlocking { withTimeoutOrNull(5 * 60 * 1000L) { deferred.await() } }
        pendingKbProposal = null
        proposalDeferred = null
        return result ?: KbDecision(false, "", "", "")
    }

    fun resolveKbProposal(decision: KbDecision) {
        proposalDeferred?.complete(decision)
    }
    val kiwixBookDao = DatabaseProvider.get(getApplication()).kiwixBookDao()
    var generatingProfile by mutableStateOf(false)
        private set
    var profileGenerationText by mutableStateOf("")
        private set
    var profileEditorOpen by mutableStateOf(false)
        private set
    var editingProfileId by mutableStateOf<String?>(null)
        private set
    var profileNameDraft by mutableStateOf("")
        private set
    var profileDescriptionDraft by mutableStateOf("")
        private set
    var profilePromptDraft by mutableStateOf("")
        private set
    var profileThinkingDraft by mutableStateOf(true)
        private set

    // --- Kiwix Profile Draft States ---
    var profileKiwixEnabledDraft by mutableStateOf(false)
        private set
    var profileKiwixCategoriesDraft by mutableStateOf("")
        private set

    var profileToolsEnabledDraft by mutableStateOf(false)
        private set
    var profileWebSearchEnabledDraft by mutableStateOf(false)
        private set
    var profileKbEnabledDraft by mutableStateOf(false)
        private set

    fun setProfileToolsEnabled(enabled: Boolean) { profileToolsEnabledDraft = enabled }
    fun setProfileWebSearchEnabled(enabled: Boolean) { profileWebSearchEnabledDraft = enabled }
    fun setProfileKbEnabled(enabled: Boolean) { profileKbEnabledDraft = enabled }

    fun setProfileKiwixEnabled(enabled: Boolean) {
        profileKiwixEnabledDraft = enabled
        if (enabled && profileKiwixCategoriesDraft.isBlank()) {
            profileKiwixCategoriesDraft = "General"
        }
    }

    fun setProfileKiwixCategories(categories: String) {
        profileKiwixCategoriesDraft = categories
    }

    var profileVoiceDraft by mutableStateOf("disabled")
        private set

    fun setProfileVoice(voice: String) {
        profileVoiceDraft = voice
    }

    var profileAutoSpeakDraft by mutableStateOf(false)
        private set

    fun setProfileAutoSpeak(autoSpeak: Boolean) {
        profileAutoSpeakDraft = autoSpeak
    }

    fun getVoiceForProfile(profileId: String?): String {
        if (profileId == null) return "disabled"
        val prefs = getApplication<Application>().getSharedPreferences("campfire_persona_voices", android.content.Context.MODE_PRIVATE)
        return prefs.getString("voice_$profileId", "disabled") ?: "disabled"
    }

    fun saveVoiceForProfile(profileId: String, voiceId: String) {
        val prefs = getApplication<Application>().getSharedPreferences("campfire_persona_voices", android.content.Context.MODE_PRIVATE)
        prefs.edit().putString("voice_$profileId", voiceId).apply()
    }

    fun getAutoSpeakForProfile(profileId: String?): Boolean {
        if (profileId == null) return false
        val prefs = getApplication<Application>().getSharedPreferences("campfire_persona_voices", android.content.Context.MODE_PRIVATE)
        return prefs.getBoolean("auto_speak_$profileId", false)
    }

    fun saveAutoSpeakForProfile(profileId: String, autoSpeak: Boolean) {
        val prefs = getApplication<Application>().getSharedPreferences("campfire_persona_voices", android.content.Context.MODE_PRIVATE)
        prefs.edit().putBoolean("auto_speak_$profileId", autoSpeak).apply()
    }

    fun previewVoice(voiceId: String) {
        voiceEngine.speak("Greetings! Im campfire your assistant. This is a preview of my voice", voiceId, profileVoiceSpeedDraft)
    }

    fun speakMessage(text: String, voiceId: String? = null) {
        val voice = voiceId ?: getVoiceForProfile(currentProfileId)
        val activeVoice = if (voice != "disabled") voice else "system_voice_en-us-x-tpf-local"
        // last line of speakMessage:
        voiceEngine.speak(text, activeVoice, getSpeedForProfile(currentProfileId))
    }

    var profileVoiceSpeedDraft by mutableStateOf(1.0f)
        private set

    fun setProfileVoiceSpeed(speed: Float) { profileVoiceSpeedDraft = speed }

    fun getSpeedForProfile(profileId: String?): Float {
        if (profileId == null) return 1.0f
        val prefs = getApplication<Application>().getSharedPreferences("campfire_persona_voices", android.content.Context.MODE_PRIVATE)
        return prefs.getFloat("speed_$profileId", 1.0f)
    }

    fun saveSpeedForProfile(profileId: String, speed: Float) {
        val prefs = getApplication<Application>().getSharedPreferences("campfire_persona_voices", android.content.Context.MODE_PRIVATE)
        prefs.edit().putFloat("speed_$profileId", speed).apply()
    }

    fun stopSpeaking() {
        voiceEngine.stopSpeaking()
    }

    var profileMtpDraft by mutableStateOf(true)
        private set
    var profileTemperatureDraft by mutableStateOf(0.7f)
        private set
    var profileTopKDraft by mutableStateOf(40)
        private set
    var profileTopPDraft by mutableStateOf(0.95f)
        private set
    var profileMaxTokensDraft by mutableStateOf(1024)
        private set
    var profileContextWindowDraft by mutableStateOf(4096)
        private set

    // Model Manager states
    var installedModels by mutableStateOf<List<File>>(emptyList())
        private set
    var downloadingModel by mutableStateOf(false)
        private set
    var downloadProgress by mutableStateOf(0f)
        private set
    var downloadStatus by mutableStateOf("")
        private set
    var activeLoadedModelName by mutableStateOf(
        getApplication<Application>()
            .getSharedPreferences("prefs", android.content.Context.MODE_PRIVATE)
            .getString("active_loaded_model_name", MODEL_FILE)
            ?.ifBlank { MODEL_FILE } ?: MODEL_FILE
    )
        private set

    var currentProfileId by mutableStateOf("general")
        private set
    var currentCampaignId by mutableStateOf<String?>(null)
        private set
    var campaignChats by mutableStateOf<List<ChatEntity>>(emptyList())
        private set
    private var campaignChatsJob: Job? = null
    var chats by mutableStateOf<List<ChatEntity>>(emptyList())
        private set
    var currentChatId: String = java.util.UUID.randomUUID().toString()
        private set

    val messages = mutableStateListOf<ChatMessage>()
    var status by mutableStateOf("Loading model...")
    var ready by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set

    var pendingAttachmentPath by mutableStateOf<String?>(null)

    fun clearPendingAttachment() {
        pendingAttachmentPath = null
    }

    fun setPendingAttachment(uri: Uri) {
        val context = getApplication<Application>()
        scope.launch(Dispatchers.IO) {
            try {
                var orientation = ExifInterface.ORIENTATION_UNDEFINED
                try {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val exif = ExifInterface(stream)
                        orientation = exif.getAttributeInt(
                            ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_UNDEFINED
                        )
                    }
                } catch (e: Exception) {
                    android.util.Log.w("ChatViewModel", "Could not read EXIF orientation: ${e.message}")
                }

                val options = BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, options)
                }

                val origWidth = options.outWidth
                val origHeight = options.outHeight
                if (origWidth <= 0 || origHeight <= 0) {
                    android.util.Log.e("ChatViewModel", "Invalid image dimensions")
                    return@launch
                }

                val maxDimension = 1024
                var sampleSize = 1
                var w = origWidth
                var h = origHeight
                while (w > maxDimension * 2 || h > maxDimension * 2) {
                    w /= 2
                    h /= 2
                    sampleSize *= 2
                }

                val decodeOptions = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                }
                val rawBitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOptions)
                } ?: return@launch

                val longestEdge = Math.max(rawBitmap.width, rawBitmap.height)
                val scale = if (longestEdge > maxDimension) {
                    maxDimension.toFloat() / longestEdge.toFloat()
                } else {
                    1.0f
                }

                val matrix = Matrix()
                if (scale < 1.0f) {
                    matrix.postScale(scale, scale)
                }

                when (orientation) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                    ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                    ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                    ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
                    ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
                    ExifInterface.ORIENTATION_TRANSPOSE -> {
                        matrix.postRotate(90f)
                        matrix.postScale(-1f, 1f)
                    }
                    ExifInterface.ORIENTATION_TRANSVERSE -> {
                        matrix.postRotate(270f)
                        matrix.postScale(-1f, 1f)
                    }
                }

                val finalBitmap = if (!matrix.isIdentity) {
                    val transformed = Bitmap.createBitmap(
                        rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true
                    )
                    if (transformed != rawBitmap) {
                        rawBitmap.recycle()
                    }
                    transformed
                } else {
                    rawBitmap
                }

                val attachDir = File(context.filesDir, "chat_attachments")
                if (!attachDir.exists()) {
                    attachDir.mkdirs()
                }
                val outFile = File(attachDir, "img_${UUID.randomUUID()}.jpg")
                outFile.outputStream().use { fos ->
                    finalBitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos)
                }
                finalBitmap.recycle()

                withContext(Dispatchers.Main) {
                    pendingAttachmentPath = outFile.absolutePath
                }
            } catch (t: Throwable) {
                android.util.Log.e("ChatViewModel", "Failed to process attached image: ${t.message}", t)
                withContext(Dispatchers.Main) {
                    status = "Failed to attach image: ${t.localizedMessage ?: t.message}"
                }
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private val kiwixSources = mutableListOf<String>()
    private var lastBudgetChars = 8000

    private var engineCtx = DndConfig.CONTEXT_WINDOW


    private fun trimToBudget(messages: List<MessageEntity>, budgetChars: Int): List<MessageEntity> {
        var total = 0
        val kept = ArrayList<MessageEntity>()
        for (m in messages.asReversed()) {
            total += m.text.length + 20
            if (total > budgetChars && kept.isNotEmpty()) break
            kept.add(m)
        }
        kept.reverse()
        // The model's history has to start with a user message
        while (kept.isNotEmpty() && !kept.first().fromUser) kept.removeAt(0)
        return kept
    }

    private suspend fun summarizeMessages(chatId: String, batch: List<MessageEntity>): Boolean {
        val e = engine ?: return false
        val chat = chatDao.getById(chatId) ?: return false
        val transcript = batch.joinToString("\n\n") {
            (if (it.fromUser) "USER: " else "ASSISTANT: ") + it.text
        }
        val input = "EXISTING SUMMARY:\n${chat.summary.ifBlank { "(none yet)" }}\n\n" +
                "NEW MESSAGES:\n$transcript\n\nWrite the updated summary now."
        val s = DndConfig.SUMMARY
        var out = ""
        e.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(DndConfig.SUMMARY_PROMPT),
                thinkingConfig = ThinkingConfig(enableThinking = false),
                samplerConfig = SamplerConfig(
                    topK = s.topK,
                    topP = s.topP.toDouble(),
                    temperature = s.temperature.toDouble()
                ),
                maxOutputToken = s.maxTokens
            )
        ).use { c ->
            c.sendMessageAsync(input).collect { out += it.toString() }
        }
        val newSummary = out.trim()
        if (newSummary.length < 40) return false
        chatDao.save(
            chat.copy(
                summary = newSummary.take(2500),
                summarizedUpTo = batch.last().createdAt
            )
        )
        return true
    }

    private suspend fun rebuildContext(chatId: String) {
        val e = engine ?: return
        if (chatId != currentChatId) return
        val history = messageDao.observeForChat(chatId).first()
        conversation?.close()
        conversation = newConversation(e, history)

        try {
            var rounds = 0
            while (rounds < 3) {
                val chat = chatDao.getById(chatId) ?: break
                val unsummarized = history.filter { it.createdAt > chat.summarizedUpTo }
                val totalPromptEstimate = unsummarized.sumOf { it.text.length + 20 } + chat.summary.length + 1500
                val summaryTriggerChars = (DndConfig.CONTEXT_WINDOW * 4 * 0.75).toInt()
                if (totalPromptEstimate <= summaryTriggerChars) break

                val keep = trimToBudget(unsummarized, (lastBudgetChars * DndConfig.SUMMARY_KEEP_RATIO).toInt())
                val old = unsummarized.take(unsummarized.size - keep.size)
                if (old.isEmpty()) break

                val batch = ArrayList<MessageEntity>()
                var used = 0
                val strippedOld = DmHistoryStripper.prepareHistory(old, forSummarizer = true)
                for (m in strippedOld) {
                    if (used + m.text.length > DndConfig.SUMMARY_INPUT_CHARS && batch.isNotEmpty()) break
                    batch.add(m)
                    used += m.text.length
                }

                status = "Summarizing the story so far..."
                if (!summarizeMessages(chatId, batch)) break
                rounds++
            }
            if (rounds > 0) {
                conversation?.close()
                conversation = newConversation(e, history)
            }
        } catch (t: Throwable) {
            android.util.Log.d("Context", "summary failed: ${t.message}")
        } finally {
            if (status.startsWith("Summarizing")) status = "Ready"
        }
    }

fun File.toCustomCatalogEntry(kind: ModelKind): ModelCatalogEntry {
    val sizeMb = String.format(Locale.US, "%.1f MB", this.length() / (1024.0 * 1024.0))
    val sizeGb = String.format(Locale.US, "%.2f GB", this.length() / (1024.0 * 1024.0 * 1024.0))
    val sizeStr = if (this.length() >= 1024L * 1024L * 1024L) sizeGb else sizeMb

    val subDir = when (kind) {
        ModelKind.LLM -> "models/llm"
        ModelKind.STT -> "models/audio/stt"
        ModelKind.TTS -> "models/audio/tts"
        else -> ""
    }

    return ModelCatalogEntry(
        id = "custom_${this.name.hashCode()}",
        displayName = "${this.name} (Custom Imported)",
        kind = kind,
        files = listOf(
            ModelFileSpec(
                url = "",
                fileName = this.name,
                expectedSize = this.length()
            )
        ),
        unzip = false,
        creditText = "Custom local $kind model imported from device storage ($sizeStr).",
        relativeSubDir = if (this.parentFile?.name == "llm" || this.parentFile?.name == "stt" || this.parentFile?.name == "tts") subDir else ""
    )
}

    var installedSttModels by mutableStateOf<List<File>>(emptyList())
        private set
    var installedTtsModels by mutableStateOf<List<File>>(emptyList())
        private set

    var customModelEntries by mutableStateOf<List<ModelCatalogEntry>>(emptyList())
        private set

    val activeDownloadUrls = mutableStateListOf<String>()

    fun trackDownloadStarted(url: String) {
        if (url.isNotBlank() && !activeDownloadUrls.contains(url)) {
            activeDownloadUrls.add(url)
        }
    }

    fun trackDownloadCompleted(url: String) {
        if (url.isNotBlank()) {
            activeDownloadUrls.remove(url)
            refreshInstalledModels()
        }
    }

    var isImportingModel by mutableStateOf(false)
        private set
    var importProgressMessage by mutableStateOf("")
        private set

    fun refreshInstalledModels() {
        val context = getApplication<Application>()
        val dir = context.getExternalFilesDir(null) ?: return

        val knownLlmFiles = ModelCatalog.entries.filter { it.kind == ModelKind.LLM }.flatMap { it.files }.map { it.fileName }.toSet()
        val knownSttFiles = ModelCatalog.entries.filter { it.kind == ModelKind.STT }.flatMap { it.files }.map { it.fileName }.toSet()
        val knownTtsFiles = ModelCatalog.entries.filter { it.kind == ModelKind.TTS }.flatMap { it.files }.map { it.fileName }.toSet()

        // 1. LLM Models
        val llmDir = File(dir, "models/llm")
        val rootFiles = dir.listFiles { file ->
            file.isFile && (file.name.endsWith(".litertlm") || file.name.endsWith(".bin"))
        }?.toList().orEmpty()
        val llmFiles = if (llmDir.exists()) {
            llmDir.listFiles { file ->
                file.isFile && (file.name.endsWith(".litertlm") || file.name.endsWith(".bin"))
            }?.toList().orEmpty()
        } else emptyList()
        installedModels = (rootFiles + llmFiles).distinctBy { it.absolutePath }
        val customLlm = installedModels.filter { !knownLlmFiles.contains(it.name) }.map { it.toCustomCatalogEntry(ModelKind.LLM) }

        // 2. STT Models (Whisper)
        val sttDir = File(dir, "models/audio/stt")
        installedSttModels = if (sttDir.exists()) {
            sttDir.listFiles { file ->
                file.isFile && (file.name.endsWith(".bin") || file.name.endsWith(".onnx") || file.name.endsWith(".tflite") || file.name.endsWith(".json") || file.name.endsWith(".safetensors"))
            }?.toList().orEmpty().distinctBy { it.absolutePath }
        } else emptyList()
        val customStt = installedSttModels.filter { !knownSttFiles.contains(it.name) }.map { it.toCustomCatalogEntry(ModelKind.STT) }

        // 3. TTS Models (Piper/VITS)
        val ttsDir = File(dir, "models/audio/tts")
        installedTtsModels = if (ttsDir.exists()) {
            ttsDir.listFiles { file ->
                file.isFile && (file.name.endsWith(".onnx") || file.name.endsWith(".bin") || file.name.endsWith(".tflite") || file.name.endsWith(".json") || file.name.endsWith(".safetensors"))
            }?.toList().orEmpty().distinctBy { it.absolutePath }
        } else emptyList()
        val customTts = installedTtsModels.filter { !knownTtsFiles.contains(it.name) }.map { it.toCustomCatalogEntry(ModelKind.TTS) }

        customModelEntries = customLlm + customStt + customTts
    }

    private fun getFileNameFromUri(context: Context, uri: Uri): String {
        var name = "imported_model.gguf"
        if (uri.scheme == "content") {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (idx != -1) {
                        val displayName = cursor.getString(idx)
                        if (!displayName.isNullOrBlank()) {
                            name = displayName
                        }
                    }

                }
            }
        } else if (uri.scheme == "file") {
            uri.path?.let { p ->
                val fName = File(p).name
                if (fName.isNotBlank()) name = fName
            }
        }
        return name
    }

    fun importModelFromUri(context: Context, uri: Uri, category: ModelCategory = ModelCategory.LLM) {
        if (isImportingModel) return
        isImportingModel = true
        importProgressMessage = "Copying ${category.name} model file... Please wait."

        scope.launch(Dispatchers.IO) {
            try {
                val fileName = getFileNameFromUri(context, uri)
                val externalDir = context.getExternalFilesDir(null)
                    ?: throw java.io.IOException("External storage directory unavailable")

                val relativeSubDir = when (category) {
                    ModelCategory.LLM -> "models/llm"
                    ModelCategory.STT -> "models/audio/stt"
                    ModelCategory.TTS -> "models/audio/tts"
                    ModelCategory.ZIM -> "models/kiwix"
                }

                val targetDir = File(externalDir, relativeSubDir)
                if (!targetDir.exists()) {
                    targetDir.mkdirs()
                }

                val destinationFile = File(targetDir, fileName)
                val inputStream = context.contentResolver.openInputStream(uri)
                    ?: throw java.io.IOException("Could not open input stream from URI")
                val outputStream = FileOutputStream(destinationFile)

                val buffer = ByteArray(16 * 1024)
                var bytesRead: Int
                var totalCopied = 0L

                inputStream.use { input ->
                    outputStream.use { output ->
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            output.write(buffer, 0, bytesRead)
                            totalCopied += bytesRead
                            val mb = totalCopied / (1024 * 1024)
                            withContext(Dispatchers.Main) {
                                importProgressMessage = "Copying $fileName (${category.name})... ($mb MB copied)"
                            }
                        }
                    }

                }

                withContext(Dispatchers.Main) {
                    importProgressMessage = "Import complete: $fileName"
                    refreshInstalledModels()
                }
            } catch (e: Exception) {
                android.util.Log.e("ModelImport", "Error importing model from URI: $uri", e)
                withContext(Dispatchers.Main) {
                    importProgressMessage = "Import failed: ${e.message}"
                }
            } finally {
                withContext(Dispatchers.Main) {
                    isImportingModel = false
                }
            }
        }
    }

    fun downloadModel(urlStr: String, fileName: String, hfToken: String? = null) {
        android.util.Log.d("ModelDownload", "downloadModel called: url=$urlStr file=$fileName")
        if (downloadingModel || urlStr.isBlank() || fileName.isBlank()) {
            android.util.Log.d("ModelDownload", "downloadModel blocked: downloadingModel=$downloadingModel")
            return
        }
        downloadingModel = true
        downloadProgress = 0f
        downloadStatus = "Connecting..."

        scope.launch(Dispatchers.IO) {
            var inputStream: java.io.InputStream? = null
            var outputStream: java.io.OutputStream? = null
            var connection: HttpURLConnection? = null

            try {
                val context = getApplication<Application>()
                val targetFile = File(context.getExternalFilesDir(null), fileName)

                var currentUrl = urlStr
                var redirects = 0
                val maxRedirects = 10

                while (redirects < maxRedirects) {
                    val url = URL(currentUrl)
                    connection = (url.openConnection() as HttpURLConnection).apply {
                        connectTimeout = 15000
                        readTimeout = 30000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "Mozilla/5.0 (Android; Mobile; rv:120.0) CampfireApp/1.0")
                        setRequestProperty("Accept", "*/*")
                        setRequestProperty("Connection", "close")
                        if (!hfToken.isNullOrBlank() && url.host.contains("huggingface.co")) {
                            setRequestProperty("Authorization", "Bearer ${hfToken.trim()}")
                        }
                    }

                    val responseCode = connection.responseCode
                    if (responseCode == HttpURLConnection.HTTP_MOVED_PERM ||
                        responseCode == HttpURLConnection.HTTP_MOVED_TEMP ||
                        responseCode == HttpURLConnection.HTTP_SEE_OTHER ||
                        responseCode == 307 || responseCode == 308
                    ) {
                        val location = connection.getHeaderField("Location")
                        if (location != null) {
                            currentUrl = if (location.startsWith("http://") || location.startsWith("https://")) {
                                location
                            } else {
                                URL(url, location).toString()
                            }
                            redirects++
                            connection.disconnect()
                            continue
                        }
                    }

                    if (responseCode !in 200..299) {
                        val msg = if (responseCode == 401) {
                            "HTTP 401 Unauthorized: Model requires Hugging Face Access Token."
                        } else {
                            "HTTP $responseCode: ${connection.responseMessage}"
                        }
                        throw java.io.IOException(msg)
                    }
                    break
                }

                if (redirects >= maxRedirects) {
                    throw java.io.IOException("Too many redirects")
                }

                val activeConnection = connection ?: throw java.io.IOException("Failed to connect")
                val totalSizeHeader = activeConnection.getHeaderField("Content-Length")
                val totalSize = totalSizeHeader?.toLongOrNull() ?: activeConnection.contentLength.toLong()

                inputStream = activeConnection.inputStream
                outputStream = targetFile.outputStream()

                val buffer = ByteArray(65536)
                var bytesRead: Int
                var downloadedBytes = 0L
                var lastProgressUpdate = 0L

                while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                    outputStream.write(buffer, 0, bytesRead)
                    downloadedBytes += bytesRead

                    val now = System.currentTimeMillis()
                    if (now - lastProgressUpdate > 200 || downloadedBytes == totalSize) {
                        lastProgressUpdate = now
                        if (totalSize > 0) {
                            downloadProgress = (downloadedBytes.toDouble() / totalSize.toDouble()).toFloat()
                            val pct = (downloadProgress * 100).toInt()
                            val downloadedMb = downloadedBytes / (1024 * 1024)
                            val totalMb = totalSize / (1024 * 1024)
                            downloadStatus = "Downloading... $pct% ($downloadedMb / $totalMb MB)"
                        } else {
                            val downloadedMb = downloadedBytes / (1024 * 1024)
                            downloadStatus = "Downloading... $downloadedMb MB"
                        }
                    }

                }
                outputStream.flush()

                downloadStatus = "Download complete!"
                refreshInstalledModels()
            } catch (t: Throwable) {
                downloadStatus = "Failed: ${t.localizedMessage ?: t.message}"
            } finally {
                try { outputStream?.close() } catch (_: Exception) {}
                try { inputStream?.close() } catch (_: Exception) {}
                try { connection?.disconnect() } catch (_: Exception) {}
                downloadingModel = false
            }
        }
    }

    fun loadModel(file: File) {
        if (busy) return
        busy = true
        status = "Loading ${file.name}..."

        scope.launch(Dispatchers.IO) {
            try {
                conversation?.close()
                engine?.close()

                val context = getApplication<Application>()
                val activeProf = profiles.firstOrNull { it.id == currentProfileId }
                val ctxSize = activeProf?.contextWindowSize ?: 4096
                engineCtx = ctxSize
                val e = createEngineWithVisionFallback(file.absolutePath, ctxSize)
                engine = e
                setActiveModelName(file.name)
                val savedMessages = messageDao.observeForChat(currentChatId).first()
                conversation = newConversation(e, savedMessages)
                status = "Ready"
                ready = true
            } catch (t: Throwable) {
                status = "Error loading model: ${t.message}"
            } finally {
                busy = false
            }
        }
    }

    fun deleteModelFile(file: File) {
        try {
            file.delete()
            refreshInstalledModels()
            status = "Deleted ${file.name}"
        } catch (t: Throwable) {
            status = "Could not delete model: ${t.message}"
        }
    }

    fun deleteZimFile(file: File) {
        scope.launch(Dispatchers.IO) {
            try {
                if (file.exists()) {
                    file.delete()
                }
                kiwixBookDao.deleteByBookName(file.name)
                withContext(Dispatchers.Main) {
                    refreshInstalledModels()
                    status = "Deleted ${file.name}"
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    status = "Could not delete ZIM file: ${t.message}"
                }
            }
        }
    }
    private suspend fun newConversation(
        e: Engine,
        history: List<MessageEntity> = emptyList(),
        profileId: String = currentProfileId,
        genSettingsOverride: GenSettings? = null
    ): Conversation {
        val selectedProfile = (if (profileId.isNotBlank()) profiles.firstOrNull { it.id == profileId } ?: profileDao.getById(profileId) else null) ?: profileDao.getById("general")
        val campaign = currentCampaignId?.let { campaignDao.getById(it) }
        if (campaign != null) {
            CampaignAliasResolver.loadFromBuildState(campaign.id, campaign.buildState)
        }
        val toolKbId = campaign?.let { campaignKbId(it.id) } ?: GENERAL_KB_ID
        var prompt = when {
            campaign != null && profileId == HELPER_PROFILE_ID -> DndConfig.HELPER_PROMPT
            campaign != null -> DndConfig.DM_PROMPT
            else -> selectedProfile?.systemPrompt ?: SYSTEM_PROMPT
        }
        val kiwixEnabled = selectedProfile?.kiwixEnabled == true
        val toolsEnabled = selectedProfile?.toolsEnabled == true
        val webSearchEnabled = selectedProfile?.webSearchEnabled == true
        android.util.Log.d("KiwixTool", "newConversation: profile=${selectedProfile?.name} kiwixEnabled=$kiwixEnabled historySize=${history.size}")
        val allowedCategories = selectedProfile?.kiwixCategories.orEmpty()
            .split(",").map { it.trim() }.filter { it.isNotBlank() }



        if (kiwixEnabled) {
            prompt += "\n\nYou have two tools for an offline reference library, use them for all inquiries regarding facts but remain friendly and engaging to all conversations including jokes/creative writing/story telling. " +
                    "Well-known stable facts, such as capitals, famous dates, and basic science, you may answer from your own knowledge without searching. " +
                    "For anything specific, technical, or where a wrong answer could cause harm or cost money (repairs, building, electrical, plumbing, medical, measurements, specifications), " +
                    "or whenever you are not sure, use the library: " +
                    "first call searchKiwixLibrary with the formal name of the subject, such as 'World War II', without words like 'year' or 'start'. " +
                    "It returns a numbered list of candidate articles. Pick the one or two whose titles and previews best match the question, " +
                    "then call readKiwixArticle with their numbers. " +
                    "If none of the candidates look relevant, search again with different keywords, up to 2 more times. " +
                    "When you used an article, name it, and say so if the numbers only apply to one product. " +
                    "If you searched and the library did not have the answer, say so, and only then offer what you know from memory, clearly labeled as unverified. " +
                    "Do not use the library for greetings, casual chat, or live information like weather, news, or the time."
        }
        if (webSearchEnabled) {
            prompt += "\n\nWeb Search: Call webSearch when asked about current news, live facts, product specs, prices, or how-to steps. Never invoke webSearch for personal user notes or casual chat."
        }
        if (campaign == null && toolsEnabled) {
            val assistantPrompt = "You have phone assistant tools for date/time, notes, math, calendar, alarms, timers, and reminders.\n" +
                    "- For anything about today's date, the time, or relative dates (tomorrow, next Friday), call getDateTime first.\n" +
                    "- Private reference notes: call kbSave silently whenever the user states a lasting fact about themselves, family, vehicles, home, tools or projects, makes a decision, or mentions something they need to do or fix. Never ask permission and never announce saving. Before answering about the user's own stuff, call kbSearch or kbList first.\n" +
                    "- Never do arithmetic yourself. Use calculate for any math, fractions, feet-inches, or construction measurements.\n" +
                    "- Calendar & Phone Tools: use calendarToday/calendarUpcoming/calendarEvents, setAlarm, setTimer, addReminder, listReminders, cancelReminder, and saveToSamsungNotes for phone tasks.\n" +
                    "- Safety Rule: Creating alarms, timers, reminders, notes, or calendar events based on web search content requires explicit user confirmation. If a tool returns a refusal message, DO NOT retry the tool; ask the user directly for confirmation."
            prompt += "\n\n$assistantPrompt"
            val promptTokens = assistantPrompt.length / 4
            android.util.Log.d("Context", "Assistant tool-instruction prompt: ~$promptTokens tokens (${assistantPrompt.length} chars)")
        }
        var rulesChars = 0
        var premiseChars = 0
        var sheetChars = 0
        var storyBlockChars = 0
        var notesChars = 0
        var notesIndexChars = 0

        if (campaign != null) {
            rulesChars = when (profileId) {
                HELPER_PROFILE_ID -> DndConfig.HELPER_PROMPT.length
                else -> DndConfig.DM_PROMPT.length
            }
            premiseChars = campaign.premise.length
            prompt += "\n\n=== CAMPAIGN: ${campaign.name} ===\n${campaign.premise}"
            val charSheet = ensureSheet(campaign.id)
            if (charSheet != null) {
                val sheetText = charSheet.promptText()
                sheetChars = sheetText.length
                prompt += "\n\n=== PLAYER CHARACTER SHEET (current and authoritative) ===\n$sheetText"
            }

            val storyState = storyDao.getState(campaign.id) ?: run {
                storyRepository.ensureImported(campaign.id)
                storyDao.getState(campaign.id)
            }
            val useStoryBlock = storyState != null && !storyState.legacyMode

            if (useStoryBlock) {
                val storyBlock = storyRepository.buildStoryBlock(campaign.id)
                storyBlockChars = storyBlock.length
                if (storyBlock.isNotBlank()) {
                    prompt += "\n\n=== STORY STATE (current and authoritative) ===\n$storyBlock"
                }

                val allKbNotes = kbEntryDao.getAllForKb(toolKbId)
                val storyArcNote = allKbNotes.firstOrNull { it.title.equals("Story Arc", ignoreCase = true) || it.topic.equals("DM Only: Story", ignoreCase = true) }
                val worldNote = allKbNotes.firstOrNull { it.title.contains("World", ignoreCase = true) || it.topic.contains("World", ignoreCase = true) }

                val storyArcText = listOfNotNull(storyArcNote, worldNote)
                    .distinctBy { it.id }
                    .joinToString("\n\n") { "## ${it.title} [DM ONLY SECRET]\n${it.content}" }

                if (storyArcText.isNotBlank()) {
                    prompt += "\n\n=== STORY ARC & WORLD BACKGROUND (DM ONLY SECRETS) ===\n$storyArcText"
                }

                // The notes of NPCs present right now (capped at 2)
                val curLocId = storyState?.currentLocationId.orEmpty()
                val presentNpcEntries = if (curLocId.isNotBlank()) {
                    val npcs = storyDao.getNpcs(campaign.id).filter {
                        it.status == "ALIVE" &&
                            (it.lastSeenLocationId == curLocId || (it.lastSeenLocationId.isBlank() && it.homeLocationId == curLocId)) &&
                            it.metState == "MET"
                    }.take(2)
                    npcs.mapNotNull { npc ->
                        kbEntryDao.getAllForKb(toolKbId).firstOrNull { it.id == npc.kbEntryId || it.title.equals(npc.name, ignoreCase = true) }
                    }
                } else emptyList()

                if (presentNpcEntries.isNotEmpty()) {
                    val npcNotesText = presentNpcEntries.joinToString("\n\n") { "## ${it.title}\n${it.content.take(600)}" }
                    notesChars = npcNotesText.length
                    prompt += "\n\n=== PRESENT CHARACTERS ===\n$npcNotesText"
                }

                prompt += "\n\nWhenever a person, place, or faction appears in a scene, use its name and details exactly as written, " +
                        "and never rename it or invent a different version. Introduce NPCs by the name the notes give as soon as the scene allows."
            } else {
                // Legacy Mode pinned notes dump
                val allKbNotes = kbEntryDao.getAllForKb(toolKbId)
                val sceneNote = allKbNotes.firstOrNull { it.topic.equals("Scene", ignoreCase = true) || it.title.equals("Current Scene", ignoreCase = true) }
                val clueProgressNote = allKbNotes.firstOrNull { it.title.equals("Clue Progress", ignoreCase = true) }
                val stateNote = allKbNotes.firstOrNull { it.title.equals("Escape State", ignoreCase = true) || it.title.equals("World State", ignoreCase = true) || it.title.equals("Story Arc", ignoreCase = true) }
                val questNotes = allKbNotes.filter { it.topic.startsWith("Quest", ignoreCase = true) }
                val npcNotes = allKbNotes.filter { it.topic.startsWith("NPC", ignoreCase = true) }
                val prioritySet = (listOfNotNull(sceneNote, clueProgressNote, stateNote) + questNotes + npcNotes).distinctBy { it.id }
                val otherNotes = allKbNotes.filter { n -> prioritySet.none { p -> p.id == n.id } && n.topic != "Player" }

                val orderedNotes = prioritySet + otherNotes
                val sb = StringBuilder()
                for (e in orderedNotes) {
                    val secretHeader = if (e.topic.startsWith("DM Only", ignoreCase = true)) " [DM ONLY SECRET: DO NOT STATE OUTRIGHT]" else ""
                    val entryText = "## ${e.title}$secretHeader\n${e.content}\n\n"
                    if (sb.length + entryText.length > 3500 && sb.isNotEmpty()) break
                    sb.append(entryText)
                }
                val formattedNotes = sb.toString().trim()
                notesChars = formattedNotes.length
                if (formattedNotes.isNotBlank()) {
                    prompt += "\n\n=== CAMPAIGN NOTES (always true) ===\n$formattedNotes"
                }

                val unformattedOthers = allKbNotes.filter { !orderedNotes.contains(it) && it.topic != "Player" }
                if (unformattedOthers.isNotEmpty()) {
                    val indexText = unformattedOthers.joinToString("\n") { "- ${it.title} [${it.topic}]" }.take(1000)
                    notesIndexChars = indexText.length
                    prompt += "\n\n=== NOTES INDEX (titles only; the details arrive with each turn when relevant) ===\n$indexText"
                }
                prompt += "\n\nWhenever a person, place, or faction from the notes appears in a scene, use its name and details exactly as written, " +
                        "and never rename it or invent a different version. Introduce NPCs by the name the notes give as soon as the scene allows. " +
                        "For anything deeper, call kbSearch with 1 to 4 keywords, then kbRead."
            }
        }

        val dnd = if (campaign != null) {
            if (profileId == HELPER_PROFILE_ID) DndConfig.DM_HELPER else DndConfig.DM_PLAY
        } else null
        val thinkingEnabled = dnd?.thinking ?: selectedProfile?.thinkingEnabled ?: true
        val mtpEnabled = selectedProfile?.mtpEnabled ?: true
        val temperature = genSettingsOverride?.temperature ?: dnd?.temperature ?: selectedProfile?.temperature ?: 0.7f
        val topK = genSettingsOverride?.topK ?: dnd?.topK ?: selectedProfile?.topK ?: 40
        val topP = genSettingsOverride?.topP ?: dnd?.topP ?: selectedProfile?.topP ?: 0.95f
        val maxTokens = genSettingsOverride?.maxTokens ?: dnd?.maxTokens ?: selectedProfile?.maxTokens ?: 1024
        val chatRow = chatDao.getById(currentChatId)
        val summary = chatRow?.summary.orEmpty()
        val summaryChars = summary.length
        if (summary.isNotBlank()) {
            prompt += "\n\n=== EARLIER IN THIS CONVERSATION (summary of messages no longer shown) ===\n$summary"
        }
        val inputLimit = engineCtx - maxTokens - 200
        val budgetTokens = inputLimit - (prompt.length / 4) - 900 - 1000
        val budgetChars = (budgetTokens * 4).coerceAtLeast(600)
        if (budgetTokens < 0) {
            android.util.Log.w("Context", "System prompt is too big for this window: budgetTokens=$budgetTokens engineCtx=$engineCtx")
        }
        lastBudgetChars = budgetChars
        val recentHistory = trimToBudget(
            history.filter { it.createdAt > (chatRow?.summarizedUpTo ?: 0L) },
            budgetChars
        )
        val strippedRecentHistory = if (campaign != null) DmHistoryStripper.prepareHistory(recentHistory, forSummarizer = false) else recentHistory
        val historyChars = strippedRecentHistory.sumOf { it.text.length }
        val estPromptSize = prompt.length + historyChars
        val estPromptTokens = estPromptSize / 4
        val estRemainingOutputTokens = (DndConfig.CONTEXT_WINDOW - estPromptTokens).coerceAtLeast(0)

        android.util.Log.d(
            "Context",
            "budgetChars=$budgetChars recent=${strippedRecentHistory.size} of ${history.size} summaryChars=$summaryChars estPromptSize=$estPromptSize"
        )
        if (campaign != null && profileId != HELPER_PROFILE_ID) {
            val diagLog = "Rules: $rulesChars chars (~${rulesChars/4} tks) | " +
                    "Premise: $premiseChars chars (~${premiseChars/4} tks) | " +
                    "Sheet: $sheetChars chars (~${sheetChars/4} tks) | " +
                    "StoryBlock: $storyBlockChars chars (~${storyBlockChars/4} tks) | " +
                    "PinnedNotes: $notesChars chars (~${notesChars/4} tks) | " +
                    "NotesIndex: $notesIndexChars chars (~${notesIndexChars/4} tks) | " +
                    "Summary: $summaryChars chars (~${summaryChars/4} tks) | " +
                    "History: $historyChars chars (~${historyChars/4} tks) | " +
                    "TotalPrompt: $estPromptSize chars (~$estPromptTokens tks) | " +
                    "RemainingOutputCapacity: $estRemainingOutputTokens tks"
            DndLogger.log("DM_PLAY_DIAGNOSTICS", estPromptSize, dnd, diagLog)
        }

        fun safeTool(block: () -> com.google.ai.edge.litertlm.ToolProvider): com.google.ai.edge.litertlm.ToolProvider? {
            return try {
                block()
            } catch (t: Throwable) {
                android.util.Log.e("ChatViewModel", "Failed to register tool: ${t.message}", t)
                null
            }
        }

        val convConfig = ConversationConfig(
            systemInstruction = Contents.of(prompt),
            initialMessages = strippedRecentHistory.map { saved ->
                if (saved.fromUser) {
                    com.google.ai.edge.litertlm.Message.user(saved.text)
                } else {
                    com.google.ai.edge.litertlm.Message.model(saved.text)
                }
            },
            thinkingConfig = ThinkingConfig(enableThinking = thinkingEnabled),
            enableSpeculativeDecoding = mtpEnabled,
            samplerConfig = SamplerConfig(
                topK = topK,
                topP = topP.toDouble(),
                temperature = temperature.toDouble()
            ),
            maxOutputToken = maxTokens,
            // Pass the ToolProvider created by tool(KiwixTools())
            tools = buildList {
                if (selectedProfile != null) {
                    if (webSearchEnabled) {
                        safeTool { tool(WebSearchTool(
                            turnGuard = turnGuard,
                            onSources = { synchronized(kiwixSources) { kiwixSources.add(it) } }
                        )) }?.let { add(it) }
                    }

                    if (kiwixEnabled) {
                        safeTool {
                            tool(
                                KiwixTools(
                                    context = getApplication<Application>(),
                                    allowedCategories = allowedCategories,
                                    bookDao = kiwixBookDao,
                                    onSources = { q, titles ->
                                        synchronized(kiwixSources) {
                                            kiwixSources.add(
                                                "Searched \"$q\": " +
                                                        if (titles.isEmpty()) "no articles found" else titles.joinToString("; ")
                                            )
                                        }
                                    }
                                )
                            )
                        }?.let { add(it) }
                    }

                    if (campaign == null && toolsEnabled) {
                        val kbTools = KbTools(
                            kbId = toolKbId,
                            dao = kbEntryDao,
                            onSources = { q, titles ->
                                synchronized(kiwixSources) {
                                    kiwixSources.add(
                                        when (q) {
                                            "read" -> "Read note: ${titles.joinToString("; ")}"
                                            "save" -> "Saved note: ${titles.joinToString("; ")}"
                                            "list" -> "Listed notes: ${titles.joinToString("; ")}"
                                            else -> "Notes search \"$q\": " +
                                                    if (titles.isEmpty()) "no notes found" else titles.joinToString("; ")
                                        }
                                    )
                                }
                            },
                            allowWrites = true,
                            isWebSearchTurn = { turnGuard.isWebSearchTurn }
                        )
                        activeKbTools = kbTools
                        safeTool { tool(kbTools) }?.let { add(it) }

                        safeTool { tool(DateTimeTools(onSources = {
                            synchronized(kiwixSources) { kiwixSources.add(it) }
                        })) }?.let { add(it) }

                        safeTool { tool(CalculateTools(onSources = {
                            synchronized(kiwixSources) { kiwixSources.add(it) }
                        })) }?.let { add(it) }

                        safeTool { tool(CalendarTools(
                            context = getApplication<Application>(),
                            onSources = {
                                synchronized(kiwixSources) { kiwixSources.add(it) }
                            }
                        )) }?.let { add(it) }

                        safeTool { tool(AlarmTools(
                            context = getApplication<Application>(),
                            turnGuard = turnGuard,
                            onSources = { synchronized(kiwixSources) { kiwixSources.add(it) } }
                        )) }?.let { add(it) }

                        safeTool { tool(ReminderTools(
                            context = getApplication<Application>(),
                            turnGuard = turnGuard,
                            onSources = { synchronized(kiwixSources) { kiwixSources.add(it) } }
                        )) }?.let { add(it) }

                        safeTool { tool(SamsungNotesTools(
                            context = getApplication<Application>(),
                            turnGuard = turnGuard,
                            onSources = { synchronized(kiwixSources) { kiwixSources.add(it) } }
                        )) }?.let { add(it) }
                    }

                    if (campaign != null && selectedProfile.kbEnabled) {
                        safeTool {
                            tool(
                                KbTools(
                                    kbId = toolKbId,
                                    dao = kbEntryDao,
                                    onSources = { q, titles ->
                                        synchronized(kiwixSources) {
                                            kiwixSources.add(
                                                when (q) {
                                                    "read" -> "Read note: ${titles.joinToString("; ")}"
                                                    "save" -> "Saved note: ${titles.joinToString("; ")}"
                                                    "list" -> "Listed notes: ${titles.joinToString("; ")}"
                                                    else -> "Notes search \"$q\": " +
                                                            if (titles.isEmpty()) "no notes found" else titles.joinToString("; ")
                                                }
                                            )
                                        }
                                    },
                                    allowWrites = profileId == HELPER_PROFILE_ID
                                )
                            )
                        }?.let { add(it) }
                    }
                }
            }
        )

        return try {
            e.createConversation(convConfig)
        } catch (t: Throwable) {
            android.util.Log.w("ChatViewModel", "createConversation failed with tools (${t.message}). Retrying without tools.", t)
            e.createConversation(convConfig.copy(tools = emptyList()))
        }
    }

    private suspend fun scribeCall(e: Engine, input: String, systemInstruction: String = DndConfig.SCRIBE_PROMPT): String {
        val s = DndConfig.SCRIBE
        var out = ""
        e.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(systemInstruction),
                thinkingConfig = ThinkingConfig(enableThinking = false),
                samplerConfig = SamplerConfig(
                    topK = s.topK,
                    topP = s.topP.toDouble(),
                    temperature = s.temperature.toDouble()
                ),
                maxOutputToken = s.maxTokens
            )
        ).use { c ->
            c.sendMessageAsync(input).collect { out += it.toString() }
        }
        return out.trim()
    }

    fun acceptStoryProposal(proposalId: String) {
        val campId = currentCampaignId ?: return
        scope.launch {
            storyRepository.acceptProposal(campId, proposalId)
        }
    }

    fun rejectStoryProposal(proposalId: String) {
        val campId = currentCampaignId ?: return
        scope.launch {
            storyRepository.rejectProposal(campId, proposalId)
        }
    }

    private suspend fun runScribe(chatId: String, playerText: String, dmReply: String): List<String> {
        val e = engine ?: return emptyList()
        val campaignId = currentCampaignId ?: return emptyList()
        if (!DndConfig.SCRIBE_ENABLED || currentProfileId == HELPER_PROFILE_ID) return emptyList()
        if (dmReply.isBlank() || dmReply.contains("[ERROR:")) return emptyList()
        val kbId = campaignKbId(campaignId)

        return try {
            status = "Updating campaign notes..."
            val all = kbEntryDao.getAllForKb(kbId)
            val scene = all.firstOrNull { it.topic.equals("Scene", ignoreCase = true) || it.title.equals("Current Scene", ignoreCase = true) }
            val others = all.filter { !it.topic.equals("Scene", ignoreCase = true) && it.topic != "Player" && !it.topic.startsWith("DM Only", ignoreCase = true) }
            val names = others.take(40).joinToString(", ") { "${it.title} [${it.topic}]" }

            val exchange = (playerText + " " + dmReply).lowercase()
            val relevant = others.filter { e2 ->
                val t = e2.title.lowercase()
                val first = t.substringBefore(' ')
                exchange.contains(t) || (first.length >= 4 && exchange.contains(first))
            }.take(3)

            val input = buildString {
                append("CURRENT SCENE:\n").append(scene?.content?.take(600) ?: "(none yet)")
                append("\n\nEXISTING NOTES: ").append(if (names.isBlank()) "(none yet)" else names)
                if (relevant.isNotEmpty()) {
                    append("\n\nRELEVANT NOTES:\n")
                    relevant.forEach { append("## ${it.title}\n${it.content.take(600)}\n\n") }
                }
                append("\nEXCHANGE:\nPLAYER: ").append(playerText.take(800))
                append("\nDM: ").append(dmReply.take(3000))
                append("\n\nOutput the JSON array now, or [] if nothing changed.")
            }

            val rosterBlock = storyRepository.buildScribeRosterBlock(campaignId)
            val scribePromptText = DndConfig.scribePrompt(rosterBlock = rosterBlock)

            var out = scribeCall(e, input, systemInstruction = scribePromptText)
            var blocks = NoteFormat.parsePatch(out)
            val saidNone = out.trim('.', ' ', '\n', '[', ']').equals("NONE", ignoreCase = true) || out.trim() == "[]"
            if (blocks.isEmpty() && out.isNotBlank() && !saidNone) {
                out = scribeCall(
                    e,
                    input + "\n\nYour last answer was not in the required format. Output only the valid JSON array, or [].",
                    systemInstruction = scribePromptText
                )
                blocks = NoteFormat.parsePatch(out)
            }

            val validationOutcome = storyRepository.validateAndApplyScribeJson(
                campaignId = campaignId,
                rawScribeJson = out,
                playerAction = playerText,
                dmReply = dmReply,
                turnNumber = (messages.size / 2) + 1
            )
            if (validationOutcome.updatedSheet != null) {
                sheet = validationOutcome.updatedSheet
            }

            val validationSummary = mutableListOf<String>()
            if (validationOutcome.appliedCount > 0) {
                validationSummary.add("Applied ${validationOutcome.appliedCount} updates")
            }
            if (validationOutcome.newlyVisitedLocation != null) {
                validationSummary.add("Visited ${validationOutcome.newlyVisitedLocation!!.name}")
            }
            for (npc in validationOutcome.newlyMetNpcs) {
                validationSummary.add("Met ${npc.name}")
            }
            if (validationOutcome.shownProposal != null) {
                val pObj = runCatching { org.json.JSONObject(validationOutcome.shownProposal!!.payload) }.getOrNull()
                val pName = pObj?.optString("name") ?: "New entity"
                validationSummary.add("Proposed ${validationOutcome.shownProposal!!.kind}: $pName")
            }

            val legacyChanges = if (blocks.isNotEmpty()) {
                ScribeApplier(kbEntryDao, relationDao).apply(kbId, blocks) + applyPlayerBlocks(campaignId, blocks)
            } else emptyList()

            val combined = (validationSummary + legacyChanges).distinct()
            android.util.Log.d("Scribe", "raw=${out.take(500)} changes=$combined rejected=${validationOutcome.rejectedReasons}")
            combined
        } catch (t: Throwable) {
            android.util.Log.d("Scribe", "failed: ${t.message}")
            emptyList()
        } finally {
            if (status.startsWith("Updating campaign notes")) status = "Ready"
        }
    }

    private suspend fun runBackupScribe(
        userText: String,
        chatId: String,
        assistantMessageId: String,
        cleanReply: String,
        currentStats: String,
        thought: String,
        replyIdx: Int
    ) {
        val e = engine ?: return
        try {
            val scribeSysPrompt = """
                Extract lasting personal facts or to-dos about the user from their message into private reference notes.
                Categories allowed: User Info, User Projects, User Vehicles, User Home, User Tools, User Preferences, To Do, People, Decisions.
                Output ONLY a JSON array of objects with keys "category", "title", "facts".
                "facts" must be short "Key: value" lines.
                If there are no lasting facts, to-dos, or decisions to save, output [].
                Never invent facts. Do not save questions, small talk, or greetings.
                Output JSON only.
            """.trimIndent()

            var rawOut = ""
            e.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(scribeSysPrompt),
                    thinkingConfig = ThinkingConfig(enableThinking = false),
                    samplerConfig = SamplerConfig(
                        topK = 20,
                        topP = 0.9,
                        temperature = 0.3
                    ),
                    maxOutputToken = 300
                )
            ).use { c ->
                c.sendMessageAsync(userText).collect { rawOut += it.toString() }
            }

            android.util.Log.d("BackupScribe", "Extraction result: $rawOut")
            val cleanJson = if (rawOut.contains("[")) {
                "[" + rawOut.substringAfter("[").substringBeforeLast("]") + "]"
            } else ""

            if (cleanJson.isNotBlank() && cleanJson != "[]") {
                val arr = org.json.JSONArray(cleanJson)
                val savedList = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val item = arr.getJSONObject(i)
                    val cat = item.optString("category", "User Info")
                    val title = item.optString("title", "")
                    val facts = item.optString("facts", "")
                    if (title.isNotBlank() && facts.isNotBlank()) {
                        val (ok, savedTitle) = KbTools.upsertNote(kbEntryDao, GENERAL_KB_ID, cat, title, facts)
                        if (ok) {
                            savedList.add(savedTitle)
                            android.util.Log.d("BackupScribe", "Saved note: $savedTitle in $cat")
                        }
                    }
                }
                if (savedList.isNotEmpty()) {
                    val newStats = (if (currentStats.isNotBlank()) "$currentStats\n" else "") +
                            "Saved note: ${savedList.joinToString("; ")}"
                    withContext(Dispatchers.Main) {
                        if (replyIdx in messages.indices) {
                            messages[replyIdx] = messages[replyIdx].copy(stats = newStats)
                        }
                    }
                    messageDao.save(
                        MessageEntity(
                            id = assistantMessageId,
                            chatId = chatId,
                            fromUser = false,
                            text = cleanReply,
                            stats = newStats,
                            createdAt = System.currentTimeMillis(),
                            thinking = thought
                        )
                    )
                }
            }
        } catch (t: Throwable) {
            android.util.Log.d("BackupScribe", "Backup scribe error: ${t.message}")
        }
    }

    private var sendJob: Job? = null

    fun stopGeneration() {
        sendJob?.cancel()
        sendJob = null
        busy = false
        status = "Stopped by user"
        DndLogger.logEvent("Generation stopped by user")
    }

    fun send(text: String, rollCardStats: String = "", imagePath: String = pendingAttachmentPath.orEmpty()) {
        val attachedPath = imagePath
        clearPendingAttachment()
        val promptText = if (text.isBlank() && attachedPath.isNotBlank()) "Describe this image." else text
        if (busy || (promptText.isBlank() && attachedPath.isBlank())) return

        if (currentCampaignId != null && AttackDetector.isAttackIntent(promptText) && combatState.active) {
            val livingEnemies = combatState.enemies.filter { !it.isDown }
            val matchedNpcName = AttackDetector.findTargetNpcName(promptText, combatState.enemies.map { it.label }.joinToString(", "), combatState.enemies.map { it.baseName })
            val targetId = combatState.enemies.firstOrNull { it.label.equals(matchedNpcName, ignoreCase = true) || it.baseName.equals(matchedNpcName, ignoreCase = true) }?.id
                ?: livingEnemies.firstOrNull()?.id

            if (targetId != null) {
                val chosenAttack = sheet?.attacks?.firstOrNull { promptText.contains(it.name, ignoreCase = true) }
                    ?: Attack("Attack", 3, "1d6+1")
                performCombatTurn(chosenAttack, targetId, RollMode.NORMAL)
                return
            }
        }

        val userMessageId = java.util.UUID.randomUUID().toString()
        val assistantMessageId = java.util.UUID.randomUUID().toString()
        val chatId = currentChatId
        val now = System.currentTimeMillis()

        messages.add(ChatMessage(true, promptText, stats = rollCardStats, imagePath = attachedPath))
        messages.add(ChatMessage(false, ""))

        val replyIdx = messages.lastIndex
        busy = true

        sendJob = scope.launch {
            turnGuard.reset()
            activeKbTools?.savedThisTurn = false
            val activeProfile = currentProfileId?.let { profileDao.getById(it) }
            val campaignIdNow = currentCampaignId
            if (campaignIdNow != null) {
                val quickOoc = storyRepository.answerQuickOoc(campaignIdNow, promptText, sheet)
                if (quickOoc != null) {
                    messages[replyIdx] = messages[replyIdx].copy(text = quickOoc, stats = "App OOC")
                    messageDao.save(
                        MessageEntity(
                            id = userMessageId,
                            chatId = chatId,
                            fromUser = true,
                            text = promptText,
                            stats = rollCardStats,
                            imagePath = attachedPath,
                            createdAt = now
                        )
                    )
                    messageDao.save(
                        MessageEntity(
                            id = assistantMessageId,
                            chatId = chatId,
                            fromUser = false,
                            text = quickOoc,
                            stats = "App OOC",
                            createdAt = now + 1
                        )
                    )
                    storyRepository.advanceTime(campaignIdNow, "ooc")
                    busy = false
                    return@launch
                }
            }

            // Attack intent trigger
            if (currentCampaignId != null && AttackDetector.isAttackIntent(promptText)) {
                val allNotes = kbEntryDao.getAllForKb(campaignKbId(currentCampaignId!!))
                val presentText = allNotes.firstOrNull { it.topic.equals("Scene", ignoreCase = true) || it.title.equals("Current Scene", ignoreCase = true) }
                    ?.let { NoteFormat.parseContent(it.content)["Present"] }.orEmpty()
                val noteTitles = allNotes.map { it.title }

                val matchedNpcName = AttackDetector.findTargetNpcName(promptText, presentText, noteTitles)
                val targetName = matchedNpcName
                    ?: combatState.enemies.firstOrNull { !it.isDown }?.label
                    ?: presentText.split(",", "and", "&").map { it.trim() }.firstOrNull { !it.equals("Player", ignoreCase = true) }
                    ?: "Enemy"

                val wasActive = combatState.active
                if (!wasActive) takeCombatSnapshot()

                combatState = CombatEngine.startOrUpdateCombat(
                    currentState = combatState,
                    encounterPairs = listOf(targetName to 1),
                    npcStatsMap = extractSceneAndNpcStats(allNotes, sheet?.level ?: 1).third,
                    namedNpcList = noteTitles,
                    sceneLocation = extractSceneAndNpcStats(allNotes, sheet?.level ?: 1).first,
                    sceneDescription = extractSceneAndNpcStats(allNotes, sheet?.level ?: 1).second
                )
                if (!wasActive && combatState.active && sheet != null) {
                    val opened = CombatTurns.openCombat(combatState, turnState, sheet!!)
                    combatState = opened.combat
                    turnState = opened.turn
                    sheet = opened.sheet
                }
                if (false) CombatEngine.startOrUpdateCombat(combatState, emptyList(),
                    namedNpcList = noteTitles
                )
            }

            var finalPrompt = promptText

            synchronized(kiwixSources) { kiwixSources.clear() }
            if (campaignIdNow != null) {
                val isOocTurn = DmReplyParser.isOoc(promptText)
                val isSearch = promptText.contains("search", ignoreCase = true) || promptText.contains("examine", ignoreCase = true) || promptText.contains("investigate", ignoreCase = true)
                val isTravel = promptText.contains("travel", ignoreCase = true) || promptText.contains("head to", ignoreCase = true) || promptText.contains("go to", ignoreCase = true)
                val advanceReason = when {
                    isOocTurn -> "ooc"
                    isSearch -> "search"
                    isTravel -> "travel"
                    else -> "exploration"
                }
                val timeRes = if (!promptText.startsWith("[ROLL]")) {
                    storyRepository.advanceTime(campaignIdNow, advanceReason)
                } else null
                val waveNoteOnTurn = if (timeRes?.clockStageAdvanced == true) {
                    val waveEnemy = timeRes.waveEnemies ?: CampaignAliasResolver.defaultMinionName()
                    "[ESCAPE CLOCK STAGE ADVANCED — Wave triggered ($waveEnemy). Narrate incoming wave breach and include [ENCOUNTER: $waveEnemy]!]"
                } else if (!promptText.startsWith("[ROLL]") && !isOocTurn) {
                    val kbIdNow = campaignKbId(campaignIdNow)
                    val notesNow = kbEntryDao.getAllForKb(kbIdNow)
                    tickEscapeClock(campaignIdNow, kbIdNow, notesNow, ticks = 1)
                } else null
                val (refText, refLabels) = campaignContextFor(campaignIdNow, promptText)
                val statusLine = characterDao.getForCampaign(campaignIdNow)
                    ?.let { "[Player status right now: " + CharacterSheet.fromJson(JSONObject(it.json)).statusLine() + "]" }
                    .orEmpty()
                val liveStoryBlock = storyRepository.buildStoryBlock(campaignIdNow)
                val extra = listOfNotNull(
                    liveStoryBlock.ifBlank { null },
                    waveNoteOnTurn,
                    refText.ifBlank { null },
                    statusLine.ifBlank { null }
                ).joinToString("\n\n")
                if (extra.isNotBlank()) {
                    finalPrompt = promptText + "\n\n" + extra
                    if (refText.isNotBlank()) {
                        synchronized(kiwixSources) {
                            kiwixSources.add("Campaign notes loaded: " + refLabels.joinToString("; "))
                        }
                    }
                }
            }

            var retryCount = 0
            var needsRetry = false
            var finalCleanReply = ""
            var finalThought = ""
            var finalStats = ""

            val isDndTurn = (campaignIdNow != null || currentProfileId == DM_PROFILE_ID)

            do {
                needsRetry = false
                var reply = ""
                var thought = ""

                try {
                    val e = ensureEngine()
                    if (conversation == null) {
                        val savedMessages = messageDao.observeForChat(chatId).first()
                        conversation = newConversation(e, savedMessages)
                    }
                    val conv = conversation ?: throw java.io.IOException("Conversation unavailable")

                    if (retryCount == 0) {
                        messageDao.save(
                            MessageEntity(
                                id = userMessageId,
                                chatId = chatId,
                                fromUser = true,
                                text = promptText,
                                stats = rollCardStats,
                                imagePath = attachedPath,
                                createdAt = now
                            )
                        )
                        messageDao.save(
                            MessageEntity(
                                id = assistantMessageId,
                                chatId = chatId,
                                fromUser = false,
                                text = "",
                                createdAt = now + 1
                            )
                        )
                    }

                    val existing = chatDao.getById(chatId)
                    val needsTitle = existing == null || existing.title == "New chat"
                    chatDao.save(
                        ChatEntity(
                            id = chatId,
                            title = if (needsTitle) promptText.take(50) else existing?.title ?: promptText.take(50),
                            profileId = currentProfileId,
                            createdAt = existing?.createdAt ?: now,
                            updatedAt = System.currentTimeMillis(),
                            campaignId = existing?.campaignId ?: currentCampaignId,
                            summary = existing?.summary ?: "",
                            summarizedUpTo = existing?.summarizedUpTo ?: 0L
                        )
                    )

                    val activeProfile = currentProfileId?.let { profileDao.getById(it) }
                    val activeSettings = if (isDndTurn) DndConfig.DM_PLAY else null
                    if (isDndTurn) {
                        DndLogger.log("DM_PLAY_START", finalPrompt.length, activeSettings, "User turn: $promptText")
                    }

                    val t0 = System.currentTimeMillis()
                    var first = -1L

                    val previousDmMessages = if (isDndTurn) {
                        messages.take(replyIdx).filter { !it.fromUser }
                    } else emptyList()
                    val previousDmTexts = previousDmMessages.takeLast(2).map { it.text }
                    val previousDmReply = previousDmMessages.lastOrNull()?.text.orEmpty()

                    try {
                        kotlinx.coroutines.withTimeout(DndConfig.DM_TIMEOUT_MS) {
                            val msgFlow = if (attachedPath.isNotBlank() && File(attachedPath).exists()) {
                                conv.sendMessageAsync(Contents.of(Content.ImageFile(attachedPath), Content.Text(finalPrompt)))
                            } else {
                                conv.sendMessageAsync(finalPrompt)
                            }
                            msgFlow.collect { chunk ->
                                if (first < 0) first = System.currentTimeMillis() - t0
                                val chunkText = chunk.toString()
                                reply += chunkText

                                if (isDndTurn) {
                                    DndLogger.append(chunkText)
                                }

                                val t = chunk.channels["thought"].orEmpty()
                                if (t.isNotEmpty()) {
                                    thought = if (thought.isNotEmpty() && t.startsWith(thought)) t else thought + t
                                }

                                val displayReply = reply
                                    .replace(Regex("<\\|tool_call\\>.*?(<\\|\\>|$)", RegexOption.DOT_MATCHES_ALL), "")
                                    .replace("<|tool_call>", "")
                                    .replace("<|observation>", "")
                                    .replace("<|>", "")
                                    .trim()

                                messages[replyIdx] = messages[replyIdx].copy(text = displayReply, thinking = thought)

                                if (isDndTurn && displayReply.length >= 40) {
                                    val isRep = RepetitionGuard.hasRepetition(displayReply)
                                    val isNear = RepetitionGuard.isNearIdentical(displayReply, previousDmReply)
                                    val isOverlap = if (displayReply.length >= 150) RepetitionGuard.hasLongTextOverlap(displayReply, previousDmTexts, 220) else false

                                    if (isRep || isNear || isOverlap) {
                                        val first300 = displayReply.take(300)
                                        val matchedIndex = if (isNear) {
                                            previousDmMessages.lastIndex
                                        } else if (isOverlap) {
                                            previousDmMessages.indexOfLast { msg -> RepetitionGuard.hasLongTextOverlap(displayReply, listOf(msg.text), 220) }
                                        } else -1

                                        val matchedMsg = if (matchedIndex in previousDmMessages.indices) previousDmMessages[matchedIndex] else null
                                        val matchedSnippet = matchedMsg?.text?.take(200).orEmpty()

                                        DndLogger.logEvent("Guardrail tripped [attempt length=${displayReply.length} rep=$isRep near=$isNear overlap=$isOverlap]:\nFirst 300: \"$first300\"\nMatched msg index: $matchedIndex\nMatched snippet: \"$matchedSnippet\"")

                                        reply = RepetitionGuard.trimToLastSentence(displayReply)
                                        messages[replyIdx] = messages[replyIdx].copy(text = reply, thinking = thought)
                                        needsRetry = true
                                        throw kotlinx.coroutines.CancellationException("Repetition guard tripped")
                                    }
                                }
                            }
                        }
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.TimeoutCancellationException) {
                            DndLogger.logEvent("Timeout tripped (${DndConfig.DM_TIMEOUT_MS} ms)")
                            reply = RepetitionGuard.trimToLastSentence(reply)
                            messages[replyIdx] = messages[replyIdx].copy(text = reply, thinking = thought)
                        } else if (e.message?.contains("Failed to parse tool calls", ignoreCase = true) == true) {
                            withContext(Dispatchers.Main) {
                                messages.add(ChatMessage(false, "System: Invalid tool call format. Please try again using standard text.", stats = "Guardrail Catcher"))
                                messages.add(ChatMessage(false, ""))
                            }
                            val retryIdx = messages.lastIndex
                            var retryReply = ""
                            conv.sendMessageAsync("System: Invalid tool call format. Please try again using standard text.").collect { chunk ->
                                retryReply += chunk.toString()
                                messages[retryIdx] = messages[retryIdx].copy(text = retryReply)
                            }
                        } else if (e !is CancellationException) {
                            throw e
                        }
                    }

                    var cleanReply = reply
                        .replace(Regex("<\\|tool_call\\>.*?<\\|\\>", RegexOption.DOT_MATCHES_ALL), "")
                        .replace("<|tool_call>", "")
                        .replace("<|observation>", "")
                        .replace("<|>", "")
                        .trim()

                    val encounterTags = CombatEngine.parseEncounterTag(cleanReply)
                    if (encounterTags.isNotEmpty()) {
                        val allNotes = if (currentCampaignId != null) kbEntryDao.getAllForKb(campaignKbId(currentCampaignId!!)) else emptyList()
                        val namedNpcList = allNotes.map { it.title }
                        val wasActive = combatState.active
                        if (!wasActive) takeCombatSnapshot()

                        combatState = CombatEngine.startOrUpdateCombat(
                            currentState = combatState,
                            encounterPairs = encounterTags,
                            npcStatsMap = extractSceneAndNpcStats(allNotes, sheet?.level ?: 1).third,
                            namedNpcList = namedNpcList,
                            sceneLocation = extractSceneAndNpcStats(allNotes, sheet?.level ?: 1).first,
                            sceneDescription = extractSceneAndNpcStats(allNotes, sheet?.level ?: 1).second
                        )
                        if (!wasActive && combatState.active && sheet != null) {
                            val opened = CombatTurns.openCombat(combatState, turnState, sheet!!)
                            combatState = opened.combat
                            turnState = opened.turn
                            sheet = opened.sheet
                        }
                        if (false) CombatEngine.startOrUpdateCombat(combatState, emptyList(),
                            namedNpcList = namedNpcList
                        )
                    } else if (CombatEngine.parseCombatEndTag(cleanReply)) {
                        combatState = CombatState.EMPTY
                    }

                    val total = System.currentTimeMillis() - t0
                    val sourcesNote = synchronized(kiwixSources) {
                        if (kiwixSources.isEmpty()) {
                            if (activeProfile?.kiwixEnabled == true) "No library search this turn" else ""
                        } else {
                            kiwixSources.joinToString("\n")
                        }
                    }

                    var stats = "first text $first ms, total $total ms" +
                            if (sourcesNote.isNotBlank()) "\n$sourcesNote" else ""

                    val parsedDM = DmReplyParser.parse(cleanReply)
                    if (isDndTurn) {
                        parsedDM.unrecognizedBrackets.distinct().forEach {
                            DndLogger.logEvent("Unrecognized skill bracket: $it")
                        }
                    }

                    val previousParsedDM = DmReplyParser.parse(previousDmReply)
                    if (isDndTurn && DmOptionMatcher.isRepeated(parsedDM.options, previousParsedDM.options) && retryCount == 0) {
                        DndLogger.logEvent("Option repetition detected. Triggering retry.")
                        val optList = previousParsedDM.options.joinToString("; ") { it.text }
                        finalPrompt += "\n\nYour 3 options MUST be completely different from these previous options: $optList"
                        needsRetry = true
                    }

                    if (cleanReply.length < 20 && parsedDM.options.isEmpty() && parsedDM.pendingRoll == null) {
                        cleanReply = if (cleanReply.isBlank()) "Reply cut short. Tap to regenerate." else "$cleanReply\n\nReply cut short. Tap to regenerate."
                    }

                    if (needsRetry) {
                        retryCount++
                        if (retryCount > 1) {
                            if (!cleanReply.contains("Tap to regenerate")) {
                                cleanReply = if (cleanReply.isBlank()) "Reply cut short. Tap to regenerate." else "$cleanReply\n\nReply cut short. Tap to regenerate."
                            }
                            stats += "\nTap to regenerate"
                            needsRetry = false
                        } else {
                            DndLogger.logEvent("Automatic retry starting with T+0.1, K-10")
                            conversation?.close()
                            val retryConfig = DndConfig.DM_PLAY.copy(
                                temperature = (DndConfig.DM_PLAY.temperature + 0.1f).coerceAtMost(2.0f),
                                topK = (DndConfig.DM_PLAY.topK - 10).coerceAtLeast(1)
                            )
                            val savedMsgs = messageDao.observeForChat(chatId).first()
                            val msgsForRetry = savedMsgs.filter { it.id != assistantMessageId }
                            finalPrompt += "\n\nBegin with a new sentence. Do not reuse sentences from earlier turns."
                            conversation = newConversation(e, msgsForRetry, currentProfileId, retryConfig)
                        }
                    }

                    if (isDndTurn && !needsRetry && cleanReply.isNotBlank() && !cleanReply.contains("Reply cut short")) {
                        val currentParsed = DmReplyParser.parse(cleanReply)
                        val has3Options = currentParsed.options.size == 3
                        val hasRoll = currentParsed.pendingRoll != null
                        val hasEncounterOrCombatEnd = currentParsed.encounter != null || currentParsed.combatEnd
                        val isOoc = DmReplyParser.isOoc(cleanReply)

                        if (!has3Options && !hasRoll && !hasEncounterOrCombatEnd && !isOoc) {
                            val allNotes = if (currentCampaignId != null) kbEntryDao.getAllForKb(campaignKbId(currentCampaignId!!)) else emptyList()
                            val currentSceneNote = allNotes.firstOrNull { it.title.equals("Current Scene", ignoreCase = true) || it.topic.equals("Scene", ignoreCase = true) }?.content.orEmpty()

                            var followUpText = ""
                            val e = engine
                            if (e != null) {
                                try {
                                    e.createConversation(
                                        ConversationConfig(
                                            systemInstruction = Contents.of(
                                                "You are the Dungeon Master of a solo D&D campaign. Output ONLY 3 numbered options for the player's next move. Format each option as '1. [Skill, Difficulty] Option text' or '1. Option text' if no check is needed."
                                            ),
                                            thinkingConfig = ThinkingConfig(enableThinking = false),
                                            samplerConfig = SamplerConfig(40, 0.95, 0.6),
                                            maxOutputToken = 150
                                        )
                                    ).use { followUpConv ->
                                        val followUpPrompt = "Current scene:\n${currentSceneNote.ifBlank { "Unknown location" }}\n\nLast reply:\n$cleanReply\n\nProvide ONLY 3 numbered options for the player's next move, using the same bracket format for skill checks when applicable (e.g. [Persuasion, Medium]). Output ONLY the 3 numbered options."
                                        kotlinx.coroutines.withTimeout(15000L) {
                                            followUpConv.sendMessageAsync(followUpPrompt).collect { chunk ->
                                                followUpText += chunk.toString()
                                            }
                                        }
                                    }
                                } catch (t: Throwable) {
                                    DndLogger.logEvent("Follow-up options call failed: ${t.message}")
                                }
                            }

                            val parsedFollowUp = DmReplyParser.parse(followUpText)
                            val optionsToAdd = if (parsedFollowUp.options.size == 3) {
                                parsedFollowUp.options
                            } else {
                                listOf(
                                    DmOption("Look around", null, null),
                                    DmOption("Talk to someone here", null, null),
                                    DmOption("Move on", null, null)
                                )
                            }

                            val formattedOpts = optionsToAdd.mapIndexed { idx, opt ->
                                val bracket = if (opt.skill != null) {
                                    val diffName = opt.difficulty?.name?.lowercase()?.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() } ?: "Medium"
                                    "[${opt.skill}, $diffName] "
                                } else ""
                                "${idx + 1}. $bracket${opt.text}"
                            }.joinToString("\n")

                            val baseNarration = currentParsed.narration.ifBlank { cleanReply }
                            cleanReply = if (baseNarration.isBlank()) formattedOpts else "$baseNarration\n\n$formattedOpts"
                        }

                        if (campaignIdNow != null) {
                            val checkParsed = DmReplyParser.parse(cleanReply)
                            if (checkParsed.options.isNotEmpty() && checkParsed.pendingRoll == null) {
                                val allNotes = kbEntryDao.getAllForKb(campaignKbId(campaignIdNow))
                                val (curLoc, presNpcs, connLocs) = extractSceneContext(allNotes)
                                val clueNote = allNotes.firstOrNull { it.title.equals("Clue Trail", ignoreCase = true) }
                                val clues = if (clueNote != null) ClueTracker.parseClueTrail(clueNote.content) else emptyList()
                                val hasUnrevealedHere = if (clues.isEmpty()) true else ClueTracker.hasUnrevealedClueAt(clues, curLoc, presNpcs)
                                val curLocNote = allNotes.firstOrNull {
                                    (it.topic.equals("Locations", ignoreCase = true) || it.topic.equals("Location", ignoreCase = true)) &&
                                    curLoc.isNotBlank() &&
                                    (it.title.equals(curLoc, ignoreCase = true) || it.title.contains(curLoc, ignoreCase = true) || curLoc.contains(it.title, ignoreCase = true))
                                }
                                val poisHere = ClueTracker.extractPointsOfInterest(curLocNote?.content.orEmpty())
                                val lastRolledSkill = if (text.startsWith("[ROLL]")) {
                                    text.removePrefix("[ROLL]").trim().substringBefore(",").substringBefore(":").trim()
                                } else null

                                val filteredOpts = ClueTracker.filterOptionsForLocation(
                                    options = checkParsed.options,
                                    hasUnrevealedClueHere = hasUnrevealedHere,
                                    connectedLocations = connLocs,
                                    presentNpcs = presNpcs,
                                    lastRolledSkill = lastRolledSkill,
                                    pointsOfInterestHere = poisHere
                                )
                                if (filteredOpts != checkParsed.options) {
                                    val formattedOpts = filteredOpts.mapIndexed { idx, opt ->
                                        val bracket = if (opt.skill != null) {
                                            val diffName = opt.difficulty?.name?.lowercase()?.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() } ?: "Medium"
                                            "[${opt.skill}, $diffName] "
                                        } else ""
                                        "${idx + 1}. $bracket${opt.text}"
                                    }.joinToString("\n")
                                    val baseNarration = checkParsed.narration.ifBlank { cleanReply }
                                    cleanReply = if (baseNarration.isBlank()) formattedOpts else "$baseNarration\n\n$formattedOpts"
                                }
                            }
                        }
                    }

                    finalCleanReply = cleanReply
                    finalThought = thought
                    finalStats = stats
                    messages[replyIdx] = messages[replyIdx].copy(text = cleanReply, stats = stats)

                } catch (t: Throwable) {
                    if (t !is CancellationException) {
                        status = "Database error: ${t.message}"
                    }
                    needsRetry = false
                }
            } while (needsRetry && retryCount <= 1)

            try {
                if (finalCleanReply.isNotBlank()) {
                    messageDao.save(
                        MessageEntity(
                            id = assistantMessageId,
                            chatId = chatId,
                            fromUser = false,
                            text = finalCleanReply,
                            stats = finalStats,
                            createdAt = now + 1,
                            thinking = finalThought
                        )
                    )

                    val parsedDM = DmReplyParser.parse(finalCleanReply)
                    val capturePromptText = promptText
                    val captureCleanReply = finalCleanReply
                    val captureStats = finalStats
                    val captureThought = finalThought
                    val captureChatId = chatId
                    val captureAssistantId = assistantMessageId
                    val captureReplyIdx = replyIdx
                    val captureCampaignId = campaignIdNow

                    scope.launch(Dispatchers.IO) {
                        try {
                            if (parsedDM.pendingRoll == null && captureCleanReply.isNotBlank() && !captureCleanReply.contains("Reply cut short")) {
                                val scribeChanges = runScribe(captureChatId, capturePromptText, captureCleanReply)
                                if (scribeChanges.isNotEmpty()) {
                                    val newStats = captureStats + "\n" + scribeChanges.take(6).joinToString("\n") { "Scribe: $it" }
                                    withContext(Dispatchers.Main) {
                                        if (captureReplyIdx < messages.size) {
                                            messages[captureReplyIdx] = messages[captureReplyIdx].copy(stats = newStats)
                                        }
                                    }
                                    messageDao.save(
                                        MessageEntity(
                                            id = captureAssistantId,
                                            chatId = captureChatId,
                                            fromUser = false,
                                            text = captureCleanReply,
                                            stats = newStats,
                                            createdAt = now + 1,
                                            thinking = captureThought
                                        )
                                    )
                                }
                            }

                            if (captureCampaignId == null && activeProfile?.toolsEnabled == true && captureCleanReply.isNotBlank() && !captureCleanReply.contains("Reply cut short")) {
                                if (activeKbTools?.savedThisTurn == true) {
                                    android.util.Log.d("BackupScribe", "Skip backup scribe: kbSave already called this turn.")
                                } else {
                                    runBackupScribe(capturePromptText, captureChatId, captureAssistantId, captureCleanReply, captureStats, captureThought, captureReplyIdx)
                                }
                            }

                            if (captureCampaignId != null) {
                                val questTriggerOutcome = storyRepository.evaluateQuestTriggers(captureCampaignId)
                                if (questTriggerOutcome.rewardChatLines.isNotEmpty()) {
                                    withContext(Dispatchers.Main) {
                                        for (rewardLine in questTriggerOutcome.rewardChatLines) {
                                            messages.add(ChatMessage(false, rewardLine, stats = "Quest Reward"))
                                        }
                                    }
                                    for (rewardLine in questTriggerOutcome.rewardChatLines) {
                                        messageDao.save(
                                            MessageEntity(
                                                id = java.util.UUID.randomUUID().toString(),
                                                chatId = captureChatId,
                                                fromUser = false,
                                                text = rewardLine,
                                                stats = "Quest Reward",
                                                createdAt = System.currentTimeMillis()
                                            )
                                        )
                                    }
                                }
                            }
                        } catch (t: Throwable) {
                            android.util.Log.d("AsyncScribe", "Background processing error: ${t.message}")
                        }
                    }
                }

                rebuildContext(chatId)
                val existing = chatDao.getById(chatId)
                val needsTitle = existing == null || existing.title == "New chat"
                if (needsTitle) {
                    val title = generateTitle(text, finalCleanReply)
                    if (title.isNotBlank()) {
                        chatDao.getById(chatId)?.let { chatDao.save(it.copy(title = title)) }
                    }
                }

                val voiceId = getVoiceForProfile(currentProfileId)
                val autoSpeak = getAutoSpeakForProfile(currentProfileId)
                if (autoSpeak && voiceId != "disabled" && finalCleanReply.isNotBlank()) {
                    withContext(Dispatchers.Main) {
                        speakMessage(finalCleanReply, voiceId)
                    }
                }
            } catch (t: Throwable) {
                val errorText = finalCleanReply + "\n[ERROR: ${t::class.simpleName}: ${t.message}]"
                messages[replyIdx] = messages[replyIdx].copy(text = errorText)
                messageDao.save(
                    MessageEntity(
                        id = assistantMessageId,
                        chatId = chatId,
                        fromUser = false,
                        text = errorText,
                        createdAt = now + 1,
                        thinking = finalThought
                    )
                )
            } finally {
                busy = false
            }
        }
    }

    private suspend fun generateTitle(userText: String, reply: String): String {
        val e = engine ?: return ""
        return try {
            e.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(
                        "You write short chat titles. Reply with ONLY a title of 3 to 6 words. " +
                                "No quotes and no ending punctuation."
                    ),
                    thinkingConfig = ThinkingConfig(enableThinking = false)
                )
            ).use { c ->
                var out = ""
                c.sendMessageAsync(
                    "User: ${userText.take(300)}\nAssistant: ${reply.take(300)}\n\nTitle:"
                ).collect { out += it.toString() }
                out.trim().trim('"', '\'', '.', '*').lines().first().take(60)
            }
        } catch (t: Throwable) {
            ""
        }
    }

    fun newChat(inCampaign: Boolean = false) {
        val e = engine ?: return
        if (busy) return

        scope.launch {
            val newId = java.util.UUID.randomUUID().toString()

            try {
                val stayInCampaign = inCampaign && currentCampaignId != null
                if (!stayInCampaign && currentCampaignId != null) {
                    currentCampaignId = null
                    currentProfileId = "general"
                }

                currentChatId = newId
                conversation?.close()
                conversation = newConversation(e)
                messages.clear()
            } catch (t: Throwable) {
                status = "Database error: ${t.message}"
            }
        }
    }


    fun switchProfile(profileId: String) {
        if (busy || profileId == currentProfileId) return

        busy = true
        scope.launch {
            try {
                val profile = profileDao.getById(profileId) ?: return@launch
                status = "Loading profile '${profile.name}'..."
                val chat = chatDao.getById(currentChatId) ?: return@launch
                val savedMessages = messageDao.observeForChat(currentChatId).first()

                chatDao.save(chat.copy(profileId = profile.id))
                currentProfileId = profile.id

                val context = getApplication<Application>()
                context.getSharedPreferences("prefs", android.content.Context.MODE_PRIVATE)
                    .edit()
                    .putString("active_profile_id", profile.id)
                    .apply()
                val targetFile = resolveModelFile()
                val modelPath = targetFile.absolutePath

                val oldEngine = engine
                oldEngine?.close()
                engineCtx = profile.contextWindowSize
                val newEng = createEngineWithVisionFallback(modelPath, profile.contextWindowSize)
                engine = newEng

                conversation?.close()
                conversation = newConversation(newEng, savedMessages, profile.id)

                messages.clear()
                messages.addAll(
                    savedMessages.map { saved ->
                        ChatMessage(
                            fromUser = saved.fromUser,
                            text = saved.text,
                            stats = saved.stats,
                            thinking = saved.thinking,
                            imagePath = saved.imagePath
                        )
                    }
                )
                status = ""
            } catch (t: Throwable) {
                status = "Could not switch profile: ${t.message}"
            } finally {
                busy = false
            }
        }
    }

    fun updateActiveProfileParameters(
        temperature: Float,
        topK: Int,
        topP: Float,
        maxTokens: Int,
        contextWindowSize: Int,
        thinkingEnabled: Boolean,
        mtpEnabled: Boolean,
        toolsEnabled: Boolean,
        webSearchEnabled: Boolean,
        kiwixEnabled: Boolean,
        kiwixCategories: String,
        kbEnabled: Boolean
    ) {
        scope.launch {
            val currentProfile = profiles.firstOrNull { it.id == currentProfileId } ?: profileDao.getById(currentProfileId) ?: return@launch
            try {
                val updated = currentProfile.copy(
                    temperature = temperature,
                    topK = topK,
                    topP = topP,
                    maxTokens = maxTokens,
                    contextWindowSize = contextWindowSize,
                    thinkingEnabled = thinkingEnabled,
                    mtpEnabled = mtpEnabled,
                    toolsEnabled = toolsEnabled,
                    webSearchEnabled = webSearchEnabled,
                    kiwixEnabled = kiwixEnabled,
                    kiwixCategories = kiwixCategories,
                    kbEnabled = kbEnabled
                )
                profileDao.save(updated)

                val context = getApplication<Application>()
                val targetFile = resolveModelFile()
                val modelPath = targetFile.absolutePath

                val oldEngine = engine
                oldEngine?.close()
                engineCtx = contextWindowSize
                val newEng = createEngineWithVisionFallback(modelPath, contextWindowSize)
                engine = newEng

                val savedMessages = messageDao.observeForChat(currentChatId).first()
                conversation?.close()
                conversation = newConversation(newEng, savedMessages, updated.id)
                status = "Parameters updated"
            } catch (t: Throwable) {
                status = "Could not update parameters: ${t.message}"
            }
        }
    }

    fun generateProfile(idea: String) {
        if (busy || generatingProfile || idea.isBlank()) return

        val e = engine ?: return
        generatingProfile = true
        profileGenerationText = ""

        scope.launch {
            var generator: Conversation? = null

            try {
                generator = e.createConversation(
                    ConversationConfig(
                        systemInstruction = Contents.of(
                            """
                                You design reusable system prompts for AI assistants.
                                Turn the user's description into a useful, specific
                                system prompt.

                                Return exactly these three sections:

                                [NAME]
                                A short profile name

                                [DESCRIPTION]
                                A one-sentence description

                                [SYSTEM_PROMPT]
                                The complete system instructions for the profile

                                Do not add any other sections. Make the system prompt
                                detailed enough to guide behavior consistently.
                            """.trimIndent()
                        )
                    )
                )

                var result = ""

                generator.sendMessageAsync(
                    "Create a profile with these requirements:\n$idea"
                ).collect { chunk ->
                    result += chunk.toString()
                    profileGenerationText = result
                }
            } catch (t: Throwable) {
                profileGenerationText = "Generation failed: ${t::class.simpleName}: ${t.message}"
            } finally {
                generator?.close()
                generatingProfile = false
            }
        }
    }

    private fun extractProfileSection(text: String, section: String, nextSection: String?): String {
        val marker = "[$section]"
        val start = text.indexOf(marker, ignoreCase = true)
        if (start < 0) return ""

        val contentStart = start + marker.length
        val nextStart = nextSection?.let {
            text.indexOf("[$it]", startIndex = contentStart, ignoreCase = true)
        } ?: -1

        val end = if (nextStart >= 0) nextStart else text.length
        return text.substring(contentStart, end).trim()
    }

    fun startNewProfile() {
        editingProfileId = null
        profileNameDraft = ""
        profileDescriptionDraft = ""
        profilePromptDraft = ""
        profileThinkingDraft = false
        profileVoiceDraft = "disabled"
        profileAutoSpeakDraft = false
        profileVoiceSpeedDraft = 1.0f
        profileMtpDraft = false
        profileToolsEnabledDraft = false
        profileWebSearchEnabledDraft = false
        profileKbEnabledDraft = false
        profileTemperatureDraft = 0.7f
        profileTopKDraft = 40
        profileTopPDraft = 0.95f
        profileMaxTokensDraft = 1024
        profileContextWindowDraft = 8192
        profileEditorOpen = true
        profileKiwixEnabledDraft = false
        profileKiwixCategoriesDraft = ""
    }

    fun editProfile(profile: ProfileEntity) {
        editingProfileId = profile.id
        profileNameDraft = profile.name
        profileDescriptionDraft = ""
        profilePromptDraft = profile.systemPrompt
        profileThinkingDraft = profile.thinkingEnabled
        profileVoiceDraft = getVoiceForProfile(profile.id)
        profileAutoSpeakDraft = getAutoSpeakForProfile(profile.id)
        profileVoiceSpeedDraft = getSpeedForProfile(profile.id)
        profileMtpDraft = profile.mtpEnabled
        profileToolsEnabledDraft = profile.toolsEnabled
        profileWebSearchEnabledDraft = profile.webSearchEnabled
        profileKbEnabledDraft = profile.kbEnabled
        profileTemperatureDraft = profile.temperature
        profileTopKDraft = profile.topK
        profileTopPDraft = profile.topP
        profileMaxTokensDraft = profile.maxTokens
        profileContextWindowDraft = profile.contextWindowSize
        profileEditorOpen = true
        profileKiwixEnabledDraft = profile.kiwixEnabled
        profileKiwixCategoriesDraft = profile.kiwixCategories
    }

    fun prepareGeneratedProfile() {
        val generated = profileGenerationText

        editingProfileId = null
        profileNameDraft = extractProfileSection(generated, "NAME", "DESCRIPTION")
        profileDescriptionDraft = extractProfileSection(generated, "DESCRIPTION", "SYSTEM_PROMPT")
        profilePromptDraft = extractProfileSection(generated, "SYSTEM_PROMPT", null)

        if (profileNameDraft.isNotBlank() && profilePromptDraft.isNotBlank()) {
            profileThinkingDraft = false
            profileVoiceDraft = "disabled"
            profileAutoSpeakDraft = false
            profileVoiceSpeedDraft = 1.0f
            profileMtpDraft = false
            profileToolsEnabledDraft = false
            profileWebSearchEnabledDraft = false
            profileKbEnabledDraft = false
            profileTemperatureDraft = 0.7f
            profileTopKDraft = 40
            profileTopPDraft = 0.95f
            profileMaxTokensDraft = 1024
            profileContextWindowDraft = 8192
            profileEditorOpen = true
        } else {
            status = "Couldn't parse the generated profile. Try generating it again."
        }
    }

    fun cancelProfileEditor() {
        profileEditorOpen = false
        editingProfileId = null
    }

    fun saveGeneratedProfile(): Boolean {
        if (profileNameDraft.isBlank() || profilePromptDraft.isBlank()) {
            status = "Profile name and system prompt are required."
            return false
        }

        val targetId = editingProfileId ?: java.util.UUID.randomUUID().toString()

        scope.launch {
            try {
                val profile = ProfileEntity(
                    id = targetId,
                    name = profileNameDraft.trim(),
                    systemPrompt = profilePromptDraft.trim(),
                    createdAt = System.currentTimeMillis(),
                    thinkingEnabled = profileThinkingDraft,
                    mtpEnabled = profileMtpDraft,
                    temperature = profileTemperatureDraft,
                    topK = profileTopKDraft,
                    topP = profileTopPDraft,
                    maxTokens = profileMaxTokensDraft,
                    contextWindowSize = profileContextWindowDraft,
                    kiwixEnabled = profileKiwixEnabledDraft,
                    kiwixCategories = profileKiwixCategoriesDraft,
                    toolsEnabled = profileToolsEnabledDraft,
                    webSearchEnabled = profileWebSearchEnabledDraft,
                    kbEnabled = profileKbEnabledDraft
                )

                profileDao.save(profile)
                saveVoiceForProfile(profile.id, profileVoiceDraft)
                saveAutoSpeakForProfile(profile.id, profileAutoSpeakDraft)
                saveSpeedForProfile(profile.id, profileVoiceSpeedDraft)
                currentProfileId = profile.id
                profileEditorOpen = false
                editingProfileId = null

                val context = getApplication<Application>()
                context.getSharedPreferences("prefs", android.content.Context.MODE_PRIVATE)
                    .edit()
                    .putString("active_profile_id", profile.id)
                    .apply()
                val modelsDir = context.getExternalFilesDir(null)
                val targetFile = File(modelsDir, activeLoadedModelName)
                val modelPath = if (targetFile.exists()) targetFile.absolutePath else File(modelsDir, MODEL_FILE).absolutePath

                val oldEngine = engine
                oldEngine?.close()
                engineCtx = profileContextWindowDraft
                val newEng = createEngineWithVisionFallback(modelPath, profileContextWindowDraft)
                engine = newEng

                val savedMessages = messageDao.observeForChat(currentChatId).first()
                conversation?.close()
                conversation = newConversation(newEng, savedMessages, profile.id)

                status = "Profile saved: ${profile.name}"
            } catch (t: Throwable) {
                status = "Could not save profile: ${t.message}"
            }
        }
        return true
    }

    var activeRelations by mutableStateOf<List<RelationEntity>>(emptyList())
        private set
    private var relationJob: Job? = null

    fun openKb(kbId: String) {
        activeKbId = kbId
        kbEntries = emptyList()
        activeRelations = emptyList()
        kbJob?.cancel()
        kbJob = scope.launch {
            kbEntryDao.observeForKb(kbId).collect { kbEntries = it }
        }
        relationJob?.cancel()
        relationJob = scope.launch {
            relationDao.observeForKb(kbId).collect { activeRelations = it }
        }
    }

    fun deleteRelation(id: String) {
        scope.launch {
            try {
                relationDao.delete(id)
            } catch (_: Exception) {}
        }
    }

    fun saveKbEntry(existingId: String?, topic: String, title: String, content: String, pinned: Boolean) {
        if (title.isBlank() || content.isBlank()) return
        val kbId = activeKbId
        scope.launch {
            try {
                KbNotes.saveFromText(
                    dao = kbEntryDao,
                    kbId = kbId,
                    id = existingId,
                    kind = topic.trim().ifBlank { "General" },
                    title = title.trim(),
                    content = content.trim(),
                    pinned = pinned
                )
            } catch (t: Throwable) {
                status = "Could not save note: ${t.message}"
            }
        }
    }

    fun deleteKbEntry(id: String) {
        val kbId = activeKbId
        scope.launch {
            try {
                kbEntryDao.delete(id, kbId)
            } catch (t: Throwable) {
                status = "Could not delete note: ${t.message}"
            }
        }
    }

    fun selectCampaign(id: String?) {
        selectedCampaignId = id
        campaignChats = emptyList()
        campaignChatsJob?.cancel()
        if (id != null) {
            scope.launch {
                val c = campaignDao.getById(id)
                if (c != null) {
                    CampaignAliasResolver.loadFromBuildState(c.id, c.buildState)
                }
            }
            campaignChatsJob = scope.launch {
                chatDao.observeForCampaign(id).collect { campaignChats = it }
            }
        }
    }

    fun saveCampaign(existingId: String?, name: String, premise: String) {
        if (name.isBlank()) return
        scope.launch {
            try {
                val now = System.currentTimeMillis()
                val existing = existingId?.let { campaignDao.getById(it) }
                campaignDao.save(
                    CampaignEntity(
                        id = existing?.id ?: java.util.UUID.randomUUID().toString(),
                        name = name.trim(),
                        premise = premise.trim(),
                        createdAt = existing?.createdAt ?: now,
                        updatedAt = now
                    )
                )
            } catch (t: Throwable) {
                status = "Could not save campaign: ${t.message}"
            }
        }
    }

    fun deleteCampaign(id: String) {
        scope.launch {
            try {
                messageDao.deleteForCampaign(id)
                chatDao.deleteForCampaign(id)
                kbEntryDao.deleteAllForKb(campaignKbId(id))
                relationDao.deleteAllForKb(campaignKbId(id))
                if (currentCampaignId == id) {
                    currentCampaignId = null
                    currentProfileId = "general"
                    currentChatId = java.util.UUID.randomUUID().toString()
                    messages.clear()
                    engine?.let { eng ->
                        conversation?.close()
                        conversation = newConversation(eng)
                    }
                }
                characterDao.deleteForCampaign(id)
                campaignDao.delete(id)
                if (selectedCampaignId == id) selectedCampaignId = null
            } catch (t: Throwable) {
                status = "Could not delete campaign: ${t.message}"
            }
        }
    }
    fun resolveModelFile(): File {
        val context = getApplication<Application>()
        val modelsDir = context.getExternalFilesDir(null) ?: context.filesDir

        val savedModelName = context.getSharedPreferences("prefs", android.content.Context.MODE_PRIVATE)
            .getString("active_loaded_model_name", activeLoadedModelName)
            ?.ifBlank { activeLoadedModelName } ?: activeLoadedModelName

        val isLlmModel: (String) -> Boolean = { name ->
            name.endsWith(".litertlm", ignoreCase = true) || name.endsWith(".bin", ignoreCase = true)
        }

        // 1. Check models/llm/$savedModelName if it has valid LLM extension
        if (isLlmModel(savedModelName)) {
            val llmSubFile = File(modelsDir, "models/llm/$savedModelName")
            if (llmSubFile.exists() && llmSubFile.length() > 0) return llmSubFile

            // 2. Check root/$savedModelName
            val rootSavedFile = File(modelsDir, savedModelName)
            if (rootSavedFile.exists() && rootSavedFile.length() > 0) return rootSavedFile
        }

        // 3. Check MODEL_FILE default at root or models/llm
        val fallbackFile = File(modelsDir, MODEL_FILE)
        if (fallbackFile.exists() && fallbackFile.length() > 0) return fallbackFile
        val llmFallback = File(modelsDir, "models/llm/$MODEL_FILE")
        if (llmFallback.exists() && llmFallback.length() > 0) return llmFallback

        // 4. Any valid LLM model file in models/llm
        val llmDir = File(modelsDir, "models/llm")
        if (llmDir.exists()) {
            val found = llmDir.listFiles()?.firstOrNull {
                it.isFile && it.length() > 0 && isLlmModel(it.name)
            }
            if (found != null) return found
        }

        // 5. Any valid LLM model file at root
        val rootFound = modelsDir.listFiles()?.firstOrNull {
            it.isFile && it.length() > 0 && isLlmModel(it.name)
        }
        if (rootFound != null) return rootFound

        return File(modelsDir, MODEL_FILE)
    }

    fun setActiveModelName(name: String) {
        activeLoadedModelName = name
        getApplication<Application>()
            .getSharedPreferences("prefs", android.content.Context.MODE_PRIVATE)
            .edit()
            .putString("active_loaded_model_name", name)
            .apply()

        scope.launch(Dispatchers.IO) {
            try {
                withContext(Dispatchers.Main) {
                    status = "Loading model $name..."
                }
                reloadEngine()
                withContext(Dispatchers.Main) {
                    status = "Loaded model $name"
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    status = "Could not load model '$name': ${t.message ?: "Format error or incompatible model"}"
                }
            }
        }
    }

    suspend fun ensureEngine(ctxSize: Int = engineCtx): Engine {
        val currentEng = engine
        if (currentEng != null) return currentEng
        return reloadEngine(ctxSize)
    }

    fun unloadEngineForDream() {
        try {
            conversation?.close()
        } catch (e: Throwable) {
            android.util.Log.w("ChatViewModel", "Error closing conversation: ${e.message}")
        }
        conversation = null
        try {
            engine?.close()
        } catch (e: Throwable) {
            android.util.Log.w("ChatViewModel", "Error closing engine: ${e.message}")
        }
        engine = null
        ready = false
        status = "Model unloaded for Local Dream (will reload on next chat)"
    }

    fun unloadEngine() {
        try {
            conversation?.close()
        } catch (e: Throwable) {
            android.util.Log.w("ChatViewModel", "Error closing conversation: ${e.message}")
        }
        conversation = null
        try {
            engine?.close()
        } catch (e: Throwable) {
            android.util.Log.w("ChatViewModel", "Error closing engine: ${e.message}")
        }
        engine = null
        ready = false
        status = "Model unloaded"
    }

    fun closeAndExitApp(context: Context) {
        unloadEngine()
        (context as? android.app.Activity)?.finish()
    }

    suspend fun askChessCoach(
        systemPrompt: String,
        userPrompt: String,
        onChunk: (String) -> Unit
    ): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val e = ensureEngine()
        var tempConv: com.google.ai.edge.litertlm.Conversation? = null
        try {
            tempConv = e.createConversation(
                com.google.ai.edge.litertlm.ConversationConfig(
                    systemInstruction = com.google.ai.edge.litertlm.Contents.of(systemPrompt),
                    thinkingConfig = com.google.ai.edge.litertlm.ThinkingConfig(enableThinking = false),
                    samplerConfig = com.google.ai.edge.litertlm.SamplerConfig(
                        topK = 40,
                        topP = 0.9,
                        temperature = 0.6
                    ),
                    maxOutputToken = 350
                )
            )

            var output = ""
            tempConv.sendMessageAsync(userPrompt).collect { chunk ->
                val str = chunk.toString()
                output += str
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    onChunk(str)
                }
            }
            output
        } finally {
            try { tempConv?.close() } catch (_: Exception) {}
        }
    }

    suspend fun composeMusicFromPrompt(
        userPrompt: String,
        onChunk: (String) -> Unit = {}
    ): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        // 1) Ask the LLM ONLY for the 4-line settings spec. If anything fails,
        //    the composer still works from keywords in the user's prompt.
        var spec = ""
        var tempConv: com.google.ai.edge.litertlm.Conversation? = null
        try {
            val e = ensureEngine()
            tempConv = e.createConversation(
                com.google.ai.edge.litertlm.ConversationConfig(
                    systemInstruction = com.google.ai.edge.litertlm.Contents.of(
                        com.dmgallery.campfire.music.MusicTools.buildPromptForRequest(userPrompt)
                    ),
                    thinkingConfig = com.google.ai.edge.litertlm.ThinkingConfig(enableThinking = false),
                    samplerConfig = com.google.ai.edge.litertlm.SamplerConfig(
                        topK = 40, topP = 0.95, temperature = 0.3
                    ),
                    maxOutputToken = 64
                )
            )
            tempConv.sendMessageAsync("Request: $userPrompt").collect { chunk ->
                val str = chunk.toString()
                spec += str
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { onChunk(str) }
            }
        } catch (t: Throwable) {
            android.util.Log.w("ChatViewModel", "Spec generation failed, using keywords only", t)
            spec = ""
        } finally {
            try { tempConv?.close() } catch (_: Exception) {}
        }

        // 2) The composer builds the actual 45-60s, 4-channel song.
        com.dmgallery.campfire.music.MusicTools.composeFromPrompt(userPrompt, spec)
    }

    fun createEngineWithVisionFallback(modelPath: String, ctxSize: Int): Engine {
        val context = getApplication<Application>()
        // 1. Try Vision + GPU
        try {
            return Engine(
                EngineConfig(
                    modelPath = modelPath,
                    backend = Backend.GPU(),
                    maxNumTokens = ctxSize,
                    cacheDir = context.cacheDir.path,
                    visionBackend = Backend.GPU(),
                    maxNumImages = 1
                )
            ).apply { initialize() }
        } catch (e: Throwable) {
            android.util.Log.w("ChatViewModel", "Vision GPU engine initialization failed (${e.message}), trying text-only GPU engine", e)
        }

        // 2. Try Text-only GPU
        try {
            return Engine(
                EngineConfig(
                    modelPath = modelPath,
                    backend = Backend.GPU(),
                    maxNumTokens = ctxSize,
                    cacheDir = context.cacheDir.path
                )
            ).apply { initialize() }
        } catch (e: Throwable) {
            android.util.Log.w("ChatViewModel", "Text GPU engine initialization failed (${e.message}), falling back to CPU engine", e)
        }

        // 3. Fallback to CPU
        return Engine(
            EngineConfig(
                modelPath = modelPath,
                backend = Backend.CPU(),
                maxNumTokens = ctxSize,
                cacheDir = context.cacheDir.path
            )
        ).apply { initialize() }
    }

    suspend fun reloadEngine(ctxSize: Int = engineCtx): Engine {
        val context = getApplication<Application>()
        val targetFile = resolveModelFile()

        if (!targetFile.exists() || targetFile.length() == 0L) {
            status = "Model file '${targetFile.name}' not found or empty. Please download or import one in Model Manager."
            throw java.io.IOException("Model file not found: ${targetFile.name}")
        }

        conversation?.close()
        conversation = null
        engine?.close()
        engine = null

        engineCtx = ctxSize
        try {
            val newEng = createEngineWithVisionFallback(targetFile.absolutePath, ctxSize)
            engine = newEng
            status = "Ready"
            ready = true
            return newEng
        } catch (t: Throwable) {
            ready = false
            android.util.Log.e("ChatViewModel", "Engine initialization failed for model ${targetFile.name}", t)
            status = "Could not initialize model '${targetFile.name}': ${t.message ?: "Format error or incompatible model"}"
            throw t
        }
    }

    fun startCampaignSession(campaignId: String, profileId: String) {
        if (busy || !ready) return
        currentChatId = java.util.UUID.randomUUID().toString()
        currentCampaignId = campaignId
        currentProfileId = profileId
        messages.clear()
        busy = true
        scope.launch {
            try {
                val profile = profileDao.getById(profileId) ?: return@launch
                val e = reloadEngine(DndConfig.CONTEXT_WINDOW)
                conversation = newConversation(e, emptyList(), profileId)
                status = "Ready"
            } catch (t: Throwable) {
                status = "Could not start session: ${t.message}"
            } finally {
                busy = false
            }
        }
    }
    private val ctxStopWords = setOf(
        "the", "and", "for", "you", "are", "was", "but", "not", "can", "its", "his", "her", "she", "him",
        "they", "them", "that", "this", "with", "from", "have", "what", "your", "about", "into", "there",
        "their", "would", "could", "should", "then", "when", "where", "which", "while", "will", "just",
        "like", "some", "ask", "asks", "says", "say", "said", "walk", "look", "goes", "going", "does",
        "did", "how", "who", "why", "out", "get", "got"
    )

    private fun noteWords(s: String): Set<String> =
        s.lowercase().split(Regex("[^a-z]+"))
            .filter { it.length >= 3 && it !in ctxStopWords }
            .toSet()

    private var scribeJob: Job? = null
    var updatingNotes by mutableStateOf(false)
        private set
    var currentRollMode by mutableStateOf(RollMode.NORMAL)

    private fun cleanTrailingEmptyLines(text: String): String {
        val lines = text.lines().toMutableList()
        while (lines.isNotEmpty()) {
            val last = lines.last().trim()
            if (last.matches(Regex("^\\d+[.)]\\s*$"))) {
                lines.removeAt(lines.lastIndex)
            } else {
                break
            }
        }
        return lines.joinToString("\n").trimEnd()
    }

    private fun sendHiddenMessage(text: String) {
        val conv = conversation ?: return
        val assistantMessageId = java.util.UUID.randomUUID().toString()
        val chatId = currentChatId
        val now = System.currentTimeMillis()

        messages.add(ChatMessage(false, ""))
        val replyIdx = messages.lastIndex
        busy = true

        scope.launch {
            try {
                messageDao.save(
                    MessageEntity(
                        id = assistantMessageId,
                        chatId = chatId,
                        fromUser = false,
                        text = "",
                        createdAt = System.currentTimeMillis()
                    )
                )

                var reply = ""
                var thought = ""
                conv.sendMessageAsync(text).collect { chunk ->
                    reply += chunk.toString()
                    val t = chunk.channels["thought"].orEmpty()
                    if (t.isNotEmpty()) {
                        thought = if (thought.isNotEmpty() && t.startsWith(thought)) t else thought + t
                    }
                    messages[replyIdx] = messages[replyIdx].copy(text = cleanTrailingEmptyLines(reply), thinking = thought)
                }

                val cleanedReply = cleanTrailingEmptyLines(reply)
                messages[replyIdx] = messages[replyIdx].copy(text = cleanedReply, thinking = thought)

                messageDao.save(
                    MessageEntity(
                        id = assistantMessageId,
                        chatId = chatId,
                        fromUser = false,
                        text = cleanedReply,
                        createdAt = now + 1,
                        thinking = thought
                    )
                )

                rebuildContext(chatId)
            } catch (t: Throwable) {
                // error
            } finally {
                busy = false
            }
        }
    }

    fun generateAndSaveImage(prompt: String, chatId: String) {
        if (prompt.isBlank() || busy) return

        unloadEngineForDream()
        System.gc()

        val msgId = java.util.UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val context = getApplication<Application>()

        val tempMsg = ChatMessage(
            fromUser = false,
            text = "Generating scene: \"$prompt\"...",
            stats = "Local Dream NPU",
            thinking = ""
        )
        messages.add(tempMsg)
        val msgIdx = messages.lastIndex

        scope.launch(Dispatchers.IO) {
            try {
                unloadEngineForDream()
                System.gc()

                messageDao.save(
                    MessageEntity(
                        id = msgId,
                        chatId = chatId,
                        fromUser = false,
                        text = "Generating scene: \"$prompt\"...",
                        stats = "Local Dream NPU",
                        createdAt = now
                    )
                )

                val bitmap = LocalDreamEngine.generate(context, prompt)

                val imagesDir = File(context.filesDir, "images")
                if (!imagesDir.exists()) imagesDir.mkdirs()

                val imageFile = File(imagesDir, "dream_${java.util.UUID.randomUUID()}.png")
                imageFile.outputStream().use { out ->
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                }

                val imagePath = imageFile.absolutePath

                val finalEntity = MessageEntity(
                    id = msgId,
                    chatId = chatId,
                    fromUser = false,
                    text = "Generated Scene: $prompt",
                    stats = "Local Dream NPU Complete",
                    createdAt = now + 1,
                    imagePath = imagePath
                )
                messageDao.save(finalEntity)

                withContext(Dispatchers.Main) {
                    if (msgIdx in messages.indices) {
                        messages[msgIdx] = ChatMessage(
                            fromUser = false,
                            text = "Generated Scene: $prompt",
                            stats = "Local Dream NPU Complete",
                            imagePath = imagePath
                        )
                    }
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    if (msgIdx in messages.indices) {
                        messages[msgIdx] = messages[msgIdx].copy(
                            text = "Generation failed: ${t.message}"
                        )
                    }
                }
            } finally {
                LocalDreamEngine.releaseNative()
                try {
                    reloadEngine()
                } catch (e: Exception) {
                    android.util.Log.w("ChatViewModel", "Could not reload engine after image gen: ${e.message}")
                }
            }
        }
    }

    private suspend fun buildRelationshipsBlock(campaignId: String): String {
        val toolKbId = campaignKbId(campaignId)
        val allEntries = kbEntryDao.getAllForKb(toolKbId)

        val namesSet = mutableSetOf<String>()
        namesSet.add("player")

        val sceneEntry = allEntries.firstOrNull { it.topic.equals("Scene", ignoreCase = true) || it.title.equals("Scene", ignoreCase = true) }
        if (sceneEntry != null) {
            val sceneData = KbNotes.getOrUpgradeData(sceneEntry)
            val loc = sceneData.fields["Location"]?.toString()
            if (!loc.isNullOrBlank()) namesSet.add(loc.trim().lowercase())

            val present = sceneData.fields["Present"]
            val presentList = when (present) {
                is List<*> -> present.mapNotNull { it?.toString() }
                is String -> present.split(",", "and").map { it.trim() }
                else -> emptyList()
            }
            presentList.filter { it.isNotBlank() }.forEach { namesSet.add(it.lowercase()) }
        }

        val questEntries = allEntries.filter { it.topic.equals("Quests", ignoreCase = true) || it.topic.equals("Quest", ignoreCase = true) }
        for (q in questEntries) {
            val qData = KbNotes.getOrUpgradeData(q)
            val status = qData.fields["Status"]?.toString().orEmpty().lowercase()
            if (!status.contains("done") && !status.contains("completed") && !status.contains("failed")) {
                namesSet.add(q.title.trim().lowercase())
            }
        }

        if (namesSet.isEmpty()) return ""

        val relations = relationDao.getTouching(toolKbId, namesSet.toList(), limit = 8)
        if (relations.isEmpty()) return ""

        val lines = mutableListOf<String>()
        val seen = mutableSetOf<String>()

        for (r in relations) {
            val relFormatted = r.rel.replace('_', ' ')
            val secretSuffix = if (r.secret) " (DM only)" else ""
            val line = "- ${r.fromName} $relFormatted ${r.toName}$secretSuffix"
            val lineKey = "${r.fromName.lowercase()}_${r.rel.lowercase()}_${r.toName.lowercase()}"
            if (seen.add(lineKey)) {
                lines.add(line)
            }
        }

        if (lines.isEmpty()) return ""

        val header = "=== RELATIONSHIPS RIGHT NOW ==="
        val footer = "[DM-only items are secrets: use them to steer behavior and never state them outright unless asked.]"
        val body = lines.joinToString("\n")

        val result = "$header\n$body\n$footer"
        return if (result.length > 1200) result.take(1200) + "…" else result
    }

    private suspend fun campaignContextFor(
        campaignId: String,
        playerText: String
    ): Pair<String, List<String>> {
        val toolKbId = campaignKbId(campaignId)
        val allEntries = kbEntryDao.getAllForKb(toolKbId)
        val entries = allEntries.filter { it.topic != "Player" }
        if (allEntries.isEmpty()) return "" to emptyList()

        val (currentLocation, presentNpcs, connectedLocations) = extractSceneContext(allEntries)
        val locationMatch = currentLocation.ifBlank { null }

        val mandatoryNotes = mutableListOf<KbEntryEntity>()
        if (!locationMatch.isNullOrBlank()) {
            entries.firstOrNull { it.title.contains(locationMatch, ignoreCase = true) || it.topic.contains(locationMatch, ignoreCase = true) }?.let {
                mandatoryNotes.add(it)
            }
        }
        for (npc in presentNpcs) {
            entries.firstOrNull { it.title.contains(npc, ignoreCase = true) || it.topic.contains(npc, ignoreCase = true) }?.let {
                if (it !in mandatoryNotes) mandatoryNotes.add(it)
            }
        }

        val recentText = messages.dropLast(2).takeLast(2).joinToString(" ") { it.text }
        val playerLower = playerText.lowercase()
        val recentLower = recentText.lowercase()
        val playerWords = noteWords(playerText)
        val recentWords = noteWords(recentText) - playerWords

        val scored = entries.map { e ->
            val title = e.title.lowercase()
            val topic = e.topic.lowercase()
            val body = e.content.lowercase()
            var score = 0
            if (title.length > 2 && (playerLower.contains(title) || recentLower.contains(title))) score += 10
            for (w in playerWords) {
                if (title.contains(w)) score += 4
                if (topic.contains(w)) score += 2
                if (body.contains(w)) score += 1
            }
            for (w in recentWords) {
                if (title.contains(w)) score += 2
                if (body.contains(w)) score += 1
            }
            e to score
        }.filter { it.second >= 2 }
            .sortedByDescending { it.second }
            .map { it.first }

        val top = (mandatoryNotes + scored).distinctBy { it.id }.take(3)

        val clueTrailNote = allEntries.firstOrNull { it.title.equals("Clue Trail", ignoreCase = true) }
        val clues = if (clueTrailNote != null) ClueTracker.parseClueTrail(clueTrailNote.content) else emptyList()
        val currentLocNote = allEntries.firstOrNull {
            (it.topic.equals("Locations", ignoreCase = true) || it.topic.equals("Location", ignoreCase = true)) &&
            currentLocation.isNotBlank() &&
            (it.title.equals(currentLocation, ignoreCase = true) || it.title.contains(currentLocation, ignoreCase = true) || currentLocation.contains(it.title, ignoreCase = true))
        }
        val pointsOfInterestHere = ClueTracker.extractPointsOfInterest(currentLocNote?.content.orEmpty())
        val clueStatusLine = ClueTracker.buildDmClueStatusLine(
            clues = clues,
            currentLocation = currentLocation,
            presentNpcs = presentNpcs,
            connectedLocations = connectedLocations,
            pointsOfInterest = pointsOfInterestHere
        )

        val escapeStateNote = allEntries.firstOrNull { it.title.equals("Escape State", ignoreCase = true) }
        val escapeClockLine = if (escapeStateNote != null) {
            val ef = NoteFormat.parseContent(escapeStateNote.content)
            val stage = ef["Current stage"].orEmpty()
            val turn = ef["Turn counter"].orEmpty()
            val chain = ef["Location chain"].orEmpty()
            "[Escape Status — Turn $turn | Stage: $stage | Chain: $chain]"
        } else ""

        if (top.isEmpty() && clueStatusLine.isBlank() && escapeClockLine.isBlank()) return "" to emptyList()

        val header = "[Campaign reference notes for this turn, not spoken by the user. " +
                "Use these names and facts exactly. Notes marked DM Only are secrets: use them to steer the story " +
                "with hints and behavior, and never state them outright unless you are assisting the DM.]\n"
        val body = top.joinToString("\n\n") { "## ${it.title} [${it.topic}]\n${it.content.take(900)}" }
        val labels = top.map {
            if (it.topic.startsWith("DM Only", ignoreCase = true)) "a DM-only note" else it.title
        }

        val relBlock = buildRelationshipsBlock(campaignId)
        val bodyList = mutableListOf<String>()
        if (body.isNotBlank()) bodyList.add(body)
        if (relBlock.isNotBlank()) bodyList.add(relBlock)
        if (escapeClockLine.isNotBlank()) bodyList.add(escapeClockLine)
        if (clueStatusLine.isNotBlank()) bodyList.add(clueStatusLine)

        val fullBody = bodyList.joinToString("\n\n")
        return (header + fullBody) to labels
    }
    fun deleteProfile(profileId: String) {
        if (profileId == "general") {
            status = "Cannot delete default profile."
            return
        }

        scope.launch {
            try {
                profileDao.delete(profileId)
                if (currentProfileId == profileId) {
                    switchProfile("general")
                }
                if (editingProfileId == profileId) {
                    cancelProfileEditor()
                }
                status = "Profile deleted"
            } catch (t: Throwable) {
                status = "Could not delete profile: ${t.message}"
            }
        }
    }

    fun setProfileThinking(enabled: Boolean) {
        profileThinkingDraft = enabled
    }

    fun setProfileMtp(enabled: Boolean) {
        profileMtpDraft = enabled
    }

    fun setProfileName(name: String) {
        profileNameDraft = name
    }

    fun setProfileDescription(description: String) {
        profileDescriptionDraft = description
    }

    fun setProfilePrompt(prompt: String) {
        profilePromptDraft = prompt
    }

    fun setProfileTemperature(temp: Float) {
        profileTemperatureDraft = temp
    }

    fun setProfileTopK(topK: Int) {
        profileTopKDraft = topK
    }

    fun setProfileTopP(topP: Float) {
        profileTopPDraft = topP
    }

    fun setProfileMaxTokens(maxTokens: Int) {
        profileMaxTokensDraft = maxTokens
    }

    fun setProfileContextWindow(ctx: Int) {
        profileContextWindowDraft = ctx
    }

    fun openChat(chatId: String) {
        if (busy) return

        scope.launch {
            busy = true
            try {
                val chat = chatDao.getById(chatId) ?: return@launch
                if (chat.campaignId != null) {
                    repairStuckCampaign(chat.campaignId, chatId)
                }
                val savedMessages = messageDao.observeForChat(chatId).first()

                currentChatId = chat.id
                currentProfileId = chat.profileId ?: "general"
                currentCampaignId = chat.campaignId
                messages.clear()

                val e: Engine = if (chat.campaignId != null) {
                    reloadEngine(DndConfig.CONTEXT_WINDOW)
                } else {
                    conversation?.close()
                    ensureEngine()
                }
                conversation = newConversation(e, savedMessages)

                messages.addAll(
                    savedMessages.map { saved ->
                        ChatMessage(
                            fromUser = saved.fromUser,
                            text = saved.text,
                            stats = saved.stats,
                            thinking = saved.thinking,
                            imagePath = saved.imagePath
                        )
                    }
                )
            } catch (t: Throwable) {
                status = "Could not open chat: ${t.message}"
            } finally {
                busy = false
            }
        }
    }

    fun deleteChat(chatId: String) {
        if (busy) return

        scope.launch {
            try {
                messageDao.deleteForChat(chatId)
                chatDao.delete(chatId)

                if (currentChatId == chatId) {
                    val e = engine ?: return@launch
                    val wasCampaign = currentCampaignId != null
                    currentCampaignId = null
                    if (wasCampaign) currentProfileId = "general"
                    val newId = java.util.UUID.randomUUID().toString()

                    if (!wasCampaign) {
                        val now = System.currentTimeMillis()
                        chatDao.save(
                            ChatEntity(
                                id = newId,
                                title = "New chat",
                                profileId = currentProfileId,
                                createdAt = now,
                                updatedAt = now
                            )
                        )
                    }

                    currentChatId = newId
                    conversation?.close()
                    conversation = newConversation(e)
                    messages.clear()
                }
            } catch (t: Throwable) {
                status = "Could not delete chat: ${t.message}"
            }
        }
    }

    init {
        DndLogger.init(getApplication<Application>())
        refreshInstalledModels()

        // Observe DownloadState updates for active download tracking
        scope.launch {
            DownloadState.states.collect { statesMap ->
                val activeUrls = mutableSetOf<String>()
                for ((modelId, itemState) in statesMap) {
                    val entry = ModelCatalog.get(modelId)
                    val url = entry?.files?.firstOrNull()?.url.orEmpty()
                    if (itemState.status == DownloadStatus.QUEUED ||
                        itemState.status == DownloadStatus.DOWNLOADING ||
                        itemState.status == DownloadStatus.EXTRACTING ||
                        itemState.status == DownloadStatus.RETRYING) {
                        if (url.isNotBlank()) activeUrls.add(url)
                    }
                }

                activeDownloadUrls.removeAll { url -> !activeUrls.contains(url) }
                for (url in activeUrls) {
                    if (!activeDownloadUrls.contains(url)) {
                        activeDownloadUrls.add(url)
                    }
                }
            }
        }

        // Backfill structured NoteData for any existing KB entries missing data
        scope.launch(Dispatchers.IO) {
            try {
                val allNotes = kbEntryDao.getAllForKb(GENERAL_KB_ID)
                for (entry in allNotes) {
                    if (entry.data.isBlank()) {
                        KbNotes.saveFromText(
                            dao = kbEntryDao,
                            kbId = entry.kbId,
                            id = entry.id,
                            kind = entry.topic,
                            title = entry.title,
                            content = entry.content,
                            pinned = entry.pinned
                        )
                    }
                }
            } catch (_: Exception) {}
        }

        // Observe saved chats
        scope.launch {
            chatDao.observeGeneral().collect { savedChats ->
                chats = savedChats
            }
        }

        // Observe Kiwix categories
        scope.launch {
            kiwixCategoryDao.observeAll().collect { categories ->
                kiwixCategories = categories
            }
        }

        // Observe saved profiles
        scope.launch {
            profileDao.observeAll().collect { savedProfiles ->
                profiles = savedProfiles
            }
        }
        scope.launch {
            campaignDao.observeAll().collect { campaigns = it }
        }
        openKb(GENERAL_KB_ID)

        // Initialize database defaults and load LLM engine
        scope.launch {
            try {
                val generalProfile = profileDao.getById("general")
                if (generalProfile == null) {
                    profileDao.save(
                        ProfileEntity(
                            id = "general",
                            name = "Chat",
                            systemPrompt = SYSTEM_PROMPT,
                            createdAt = System.currentTimeMillis(),
                            temperature = 0.7f,
                            topK = 40,
                            topP = 0.95f,
                            maxTokens = 1024,
                            contextWindowSize = 8192,
                            thinkingEnabled = false,
                            mtpEnabled = false,
                            toolsEnabled = true,
                            webSearchEnabled = true,
                            kiwixEnabled = true,
                            kiwixCategories = "General",
                            kbEnabled = false
                        )
                    )
                } else if (!generalProfile.toolsEnabled && !generalProfile.webSearchEnabled && !generalProfile.kiwixEnabled) {
                    // Upgraded from legacy schema where defaults were 0; activate tools for general chat profile
                    profileDao.save(generalProfile.copy(
                        toolsEnabled = true,
                        webSearchEnabled = true,
                        kiwixEnabled = true,
                        kiwixCategories = if (generalProfile.kiwixCategories.isBlank()) "General" else generalProfile.kiwixCategories
                    ))
                }
                val nowMs = System.currentTimeMillis()
                if (profileDao.getById(DM_PROFILE_ID) == null) {
                    profileDao.save(
                        ProfileEntity(
                            id = DM_PROFILE_ID,
                            name = "Dungeon Master",
                            systemPrompt = DndConfig.DM_PROMPT,
                            createdAt = nowMs,
                            thinkingEnabled = false,
                            mtpEnabled = true,
                            temperature = 0.9f,
                            topK = 40,
                            topP = 0.95f,
                            maxTokens = 1536,
                            contextWindowSize = 8192,
                            kiwixEnabled = false,
                            kiwixCategories = ""
                        )
                    )
                }
                if (profileDao.getById(HELPER_PROFILE_ID) == null) {
                    profileDao.save(
                        ProfileEntity(
                            id = HELPER_PROFILE_ID,
                            name = "DM Helper",
                            systemPrompt = DndConfig.HELPER_PROMPT,
                            createdAt = nowMs,
                            thinkingEnabled = false,
                            mtpEnabled = true,
                            temperature = 0.8f,
                            topK = 40,
                            topP = 0.95f,
                            maxTokens = 1536,
                            contextWindowSize = 8192,
                            kiwixEnabled = false,
                            kiwixCategories = ""
                        )
                    )
                }
            } catch (t: Throwable) {
                status = "Profile database error: ${t.message}"
                return@launch
            }
            try {
                chatDao.deleteEmptyChats()
            } catch (t: Throwable) {
                status = "Database error: ${t.message}"
                return@launch
            }

            try {
                profiles = profileDao.observeAll().first()

                val prefs = getApplication<Application>().getSharedPreferences("prefs", android.content.Context.MODE_PRIVATE)
                val savedProfileId = prefs.getString("active_profile_id", null)

                val recentChats = chatDao.observeGeneral().first()
                val recentChat = recentChats.firstOrNull()

                if (recentChat != null) {
                    currentChatId = recentChat.id
                    val targetProfileId = savedProfileId?.ifBlank { null }
                        ?: recentChat.profileId
                        ?: "general"
                    currentProfileId = targetProfileId
                } else {
                    val targetProfileId = savedProfileId?.ifBlank { null } ?: "general"
                    currentProfileId = targetProfileId

                    val now = System.currentTimeMillis()
                    chatDao.save(
                        ChatEntity(
                            id = currentChatId,
                            title = "New chat",
                            profileId = currentProfileId,
                            createdAt = now,
                            updatedAt = now
                        )
                    )
                }

                val targetFile = resolveModelFile()
                activeLoadedModelName = targetFile.name

                val activeProf = profiles.firstOrNull { it.id == currentProfileId } ?: profileDao.getById(currentProfileId)
                val ctxSize = activeProf?.contextWindowSize ?: 8192
                engineCtx = ctxSize

                if (targetFile.exists() && targetFile.length() > 0) {
                    val e = withContext(Dispatchers.IO) {
                        createEngineWithVisionFallback(targetFile.absolutePath, ctxSize)
                    }
                    engine = e

                    val savedMessages = messageDao.observeForChat(currentChatId).first()
                    messages.clear()
                    messages.addAll(
                        savedMessages.map { saved ->
                            ChatMessage(
                                fromUser = saved.fromUser,
                                text = saved.text,
                                stats = saved.stats,
                                thinking = saved.thinking,
                                imagePath = saved.imagePath
                            )
                        }
                    )

                    conversation = newConversation(e, savedMessages, currentProfileId)
                    status = "Ready"
                    ready = true
                } else {
                    status = "Model file not found. Please download one in Model Manager."
                }
            } catch (t: Throwable) {
                status = "ERROR: ${t::class.simpleName}: ${t.message}"
            }
        }
    }

    override fun onCleared() {
        voiceEngine.release()
        scope.cancel()
        conversation?.close()
        engine?.close()
    }
}

class MainActivity : ComponentActivity() {
    private val vm: ChatViewModel by viewModels()
    private val chessVm: ChessViewModel by viewModels()
    private val estimatorVm: com.dmgallery.campfire.estimator.EstimatorViewModel by viewModels()
    private val receiptVm: com.dmgallery.campfire.estimator.receipts.ReceiptViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            val channel = android.app.NotificationChannel(
                "reminders_channel",
                "Reminders",
                android.app.NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifications for user reminders"
            }
            val notificationManager = getSystemService(android.content.Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
        setContent {
            CampfireTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    CampfireApp(vm, chessVm, estimatorVm, receiptVm)
                }
            }
        }
    }
}

@Composable
fun CampfireApp(
    vm: ChatViewModel,
    chessVm: ChessViewModel,
    estimatorVm: com.dmgallery.campfire.estimator.EstimatorViewModel,
    receiptVm: com.dmgallery.campfire.estimator.receipts.ReceiptViewModel
) {
    var currentScreen by rememberSaveable { mutableStateOf(AppScreen.HOME) }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = !(currentScreen == AppScreen.CHAT && vm.currentCampaignId != null),
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.surface,
                drawerShape = RoundedCornerShape(0.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(300.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Drawer Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Campfire AI",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(
                            onClick = {
                                if (vm.ready && !vm.busy) {
                                    vm.newChat()
                                    currentScreen = AppScreen.CHAT
                                    scope.launch { drawerState.close() }
                                }
                            }
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "New Chat")
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

                    // Section 1: Recent Chats
                    if (vm.chats.isNotEmpty()) {
                        Text(
                            "RECENT CHATS",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            vm.chats.take(8).forEach { chat ->
                                val isSelected = (chat.id == vm.currentChatId && currentScreen == AppScreen.CHAT)
                                NavigationDrawerItem(
                                    label = {
                                        Text(
                                            chat.title,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    selected = isSelected,
                                    onClick = {
                                        vm.openChat(chat.id)
                                        currentScreen = AppScreen.CHAT
                                        scope.launch { drawerState.close() }
                                    },
                                    shape = RoundedCornerShape(0.dp)
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    }

                    // Section 2: Modes & Tools
                    Text(
                        "MODES & TOOLS",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    NavigationDrawerItem(
                        label = { Text("💬 Active Chat") },
                        selected = currentScreen == AppScreen.CHAT,
                        onClick = {
                            currentScreen = AppScreen.CHAT
                            scope.launch { drawerState.close() }
                        },
                        shape = RoundedCornerShape(0.dp)
                    )

                    NavigationDrawerItem(
                        label = { Text("📚 Knowledge Bases") },
                        selected = currentScreen == AppScreen.KB_HUB || currentScreen == AppScreen.KB_BROWSER || currentScreen == AppScreen.KIWIX_LIBRARY,
                        onClick = {
                            currentScreen = AppScreen.KB_HUB
                            scope.launch { drawerState.close() }
                        },
                        shape = RoundedCornerShape(0.dp)
                    )

                    NavigationDrawerItem(
                        label = { Text("🏗️ Estimator") },
                        selected = currentScreen in setOf(
                            AppScreen.ESTIMATOR_HOME, AppScreen.ESTIMATE_NEW, AppScreen.ESTIMATE_REVIEW,
                            AppScreen.PROJECT_LIST, AppScreen.PROJECT_DETAIL, AppScreen.RECEIPT_CAPTURE,
                            AppScreen.RECEIPT_REVIEW, AppScreen.RECEIPT_LIST
                        ),
                        onClick = {
                            scope.launch { drawerState.close() }
                            currentScreen = AppScreen.ESTIMATOR_HOME
                        },
                        shape = RoundedCornerShape(0.dp)
                    )

                    NavigationDrawerItem(
                        label = { Text("🖼️ Image Generation") },
                        selected = currentScreen == AppScreen.LOCAL_DREAM,
                        onClick = {
                            vm.unloadEngineForDream()
                            currentScreen = AppScreen.LOCAL_DREAM
                            scope.launch { drawerState.close() }
                        },
                        shape = RoundedCornerShape(0.dp)
                    )

                    NavigationDrawerItem(
                        label = { Text("📷 View Generated Images") },
                        selected = currentScreen == AppScreen.VIEW_IMAGES,
                        onClick = {
                            currentScreen = AppScreen.VIEW_IMAGES
                            scope.launch { drawerState.close() }
                        },
                        shape = RoundedCornerShape(0.dp)
                    )

                    NavigationDrawerItem(
                        label = { Text("🎵 16-Bit Music Studio") },
                        selected = currentScreen == AppScreen.MUSIC_STUDIO,
                        onClick = {
                            currentScreen = AppScreen.MUSIC_STUDIO
                            scope.launch { drawerState.close() }
                        },
                        shape = RoundedCornerShape(0.dp)
                    )

                    NavigationDrawerItem(
                        label = { Text("🗡️ D&D Campaigns") },
                        selected = currentScreen == AppScreen.DND_LIST || currentScreen == AppScreen.DND_CAMPAIGN,
                        onClick = {
                            currentScreen = AppScreen.DND_LIST
                            scope.launch { drawerState.close() }
                        },
                        shape = RoundedCornerShape(0.dp)
                    )

                    NavigationDrawerItem(
                        label = { Text("♟️ Campfire Chess Suite") },
                        selected = currentScreen == AppScreen.CHESS,
                        onClick = {
                            currentScreen = AppScreen.CHESS
                            scope.launch { drawerState.close() }
                        },
                        shape = RoundedCornerShape(0.dp)
                    )

                    NavigationDrawerItem(
                        label = { Text("📦 Model Manager") },
                        selected = currentScreen == AppScreen.MODEL_MANAGER,
                        onClick = {
                            currentScreen = AppScreen.MODEL_MANAGER
                            scope.launch { drawerState.close() }
                        },
                        shape = RoundedCornerShape(0.dp)
                    )

                    NavigationDrawerItem(
                        label = { Text("ℹ️ Open-Source Credits") },
                        selected = currentScreen == AppScreen.CREDITS,
                        onClick = {
                            currentScreen = AppScreen.CREDITS
                            scope.launch { drawerState.close() }
                        },
                        shape = RoundedCornerShape(0.dp)
                    )
                }
            }
        }
    ) {
        when (currentScreen) {
            AppScreen.HOME -> HomeScreen(
                vm = vm,
                onNavigateToScreen = { screen ->
                    if (screen == AppScreen.LOCAL_DREAM) {
                        vm.unloadEngineForDream()
                    }
                    currentScreen = screen
                }
            )
            AppScreen.CHAT -> ActiveChatScreen(
                vm = vm,
                onOpenDrawer = { scope.launch { drawerState.open() } },
                onNavigateToModelManager = { currentScreen = AppScreen.MODEL_MANAGER },
                onNavigateToCreateProfile = { currentScreen = AppScreen.CREATE_PROFILE },
                onBackToCampaign = { currentScreen = AppScreen.DND_CAMPAIGN }
            )
            AppScreen.KB_HUB -> KnowledgeBasesHubScreen(
                vm = vm,
                onNavigateHome = { currentScreen = AppScreen.HOME },
                onNavigateToScreen = { currentScreen = it }
            )
            AppScreen.CREATE_PROFILE -> CreateProfileScreen(
                vm = vm,
                onNavigateHome = { currentScreen = AppScreen.HOME },
                onProfileSaved = { currentScreen = AppScreen.HOME }
            )
            AppScreen.RECENT_CHATS -> RecentChatsScreen(
                vm = vm,
                onNavigateHome = { currentScreen = AppScreen.HOME },
                onOpenChat = { chatId ->
                    vm.openChat(chatId)
                    currentScreen = AppScreen.CHAT
                }
            )
            AppScreen.MODEL_MANAGER -> ModelManagerScreen(
                vm = vm,
                onNavigateHome = { currentScreen = AppScreen.HOME }
            )
            AppScreen.KIWIX_LIBRARY -> KiwixLibraryScreen(
                vm = vm,
                onNavigateHome = { currentScreen = AppScreen.KB_HUB },
                onNavigateToDownloader = { currentScreen = AppScreen.KIWIX_DOWNLOADER },
                onNavigateToReader = { currentScreen = AppScreen.KIWIX_READER }
            )
            AppScreen.KIWIX_READER -> KiwixReaderScreen(
                vm = vm,
                onNavigateHome = { currentScreen = AppScreen.KIWIX_LIBRARY }
            )
            AppScreen.KIWIX_DOWNLOADER -> KiwixDownloaderScreen(
                vm = vm,
                onNavigateHome = { currentScreen = AppScreen.KIWIX_LIBRARY }
            )
            AppScreen.LOCAL_DREAM -> LocalDreamScreen(
                onNavigateHome = { currentScreen = AppScreen.HOME },
                onNavigateToViewImages = { currentScreen = AppScreen.VIEW_IMAGES },
                onPrepareMemory = {
                    vm.unloadEngineForDream()
                    System.gc()
                },
                onReloadLlm = {
                    try {
                        scope.launch { vm.reloadEngine() }
                    } catch (e: Exception) {
                        android.util.Log.w("MainActivity", "Error reloading LLM engine after LocalDream: ${e.message}")
                    }
                }
            )
            AppScreen.VIEW_IMAGES -> ViewImagesScreen(
                onNavigateHome = { currentScreen = AppScreen.HOME },
                onNavigateToDream = { currentScreen = AppScreen.LOCAL_DREAM }
            )
            AppScreen.MUSIC_STUDIO -> com.dmgallery.campfire.music.MusicStudioScreen(
                vm = vm,
                onNavigateHome = { currentScreen = AppScreen.HOME }
            )
            AppScreen.KB_BROWSER -> KbScreen(
                vm = vm,
                title = if (vm.activeKbId == GENERAL_KB_ID) "Knowledge Base" else "Campaign Notes",
                onNavigateHome = {
                    currentScreen = if (vm.activeKbId == GENERAL_KB_ID) AppScreen.KB_HUB else AppScreen.DND_CAMPAIGN
                }
            )
            AppScreen.DND_LIST -> DndListScreen(
                vm = vm,
                onNavigateHome = { currentScreen = AppScreen.HOME },
                onOpenCampaign = { id ->
                    vm.selectCampaign(id)
                    currentScreen = AppScreen.DND_CAMPAIGN
                },
                onBuild = { currentScreen = AppScreen.DND_BUILDER },
                onOpenBuild = { id ->
                    vm.openBuildProgress(id)
                    currentScreen = AppScreen.DND_BUILDING
                }
            )
            AppScreen.DND_BUILDER -> DndBuilderScreen(
                vm = vm,
                onBack = { currentScreen = AppScreen.DND_LIST },
                onStarted = { currentScreen = AppScreen.DND_BUILDING }
            )
            AppScreen.DND_BUILDING -> DndBuildProgressScreen(
                vm = vm,
                onBack = { currentScreen = AppScreen.DND_LIST },
                onStartPlaying = { currentScreen = AppScreen.CHAT },
                onOpenNotes = { id ->
                    vm.selectCampaign(id)
                    vm.openKb(campaignKbId(id))
                    currentScreen = AppScreen.KB_BROWSER
                }
            )
            AppScreen.DND_CAMPAIGN -> DndCampaignScreen(
                vm = vm,
                onBack = { currentScreen = AppScreen.DND_LIST },
                onOpenNotes = { campaignId ->
                    vm.openKb(campaignKbId(campaignId))
                    currentScreen = AppScreen.KB_BROWSER
                },
                onStartSession = { currentScreen = AppScreen.CHAT },
                onOpenSession = { chatId ->
                    vm.openChat(chatId)
                    currentScreen = AppScreen.CHAT
                }
            )
            AppScreen.CREDITS -> CreditsScreen(
                onNavigateHome = { currentScreen = AppScreen.HOME }
            )
            AppScreen.CHESS -> ChessHubScreen(
                vm = chessVm,
                chatVm = vm,
                onNavigateHome = { currentScreen = AppScreen.HOME }
            )

            // ── ESTIMATOR_HOME ──────────────────────────────────────────────────────────
            AppScreen.ESTIMATOR_HOME -> {
                val projects by estimatorVm.projects.collectAsState()
                EstimatorHomeScreen(
                    projectCount = projects.size,
                    onNewEstimate   = { currentScreen = AppScreen.ESTIMATE_NEW },
                    onUploadReceipt = { currentScreen = AppScreen.RECEIPT_CAPTURE },
                    onViewProjects  = { currentScreen = AppScreen.PROJECT_LIST },
                    onViewReceipts  = { currentScreen = AppScreen.RECEIPT_LIST },
                    onViewArchives  = { currentScreen = AppScreen.YEAR_ARCHIVE },
                    onBack          = { currentScreen = AppScreen.HOME }
                )
            }

            // ── ESTIMATE_NEW ────────────────────────────────────────────────────────────
            AppScreen.ESTIMATE_NEW -> {
                var photos by remember { mutableStateOf<List<String>>(emptyList()) }
                val generating by estimatorVm.generating.collectAsState()
                val progress by estimatorVm.progress.collectAsState()
                val pending by estimatorVm.pendingReview.collectAsState()
                val questionsLoading by estimatorVm.questionsLoading.collectAsState()
                val questionsSet by estimatorVm.questions.collectAsState()
                val pendingScopeWorkflow by estimatorVm.pendingScopeWorkflow.collectAsState()
                val pendingSpec by estimatorVm.pendingSpec.collectAsState()
                val specError by estimatorVm.specError.collectAsState()

                val capture = rememberPhotoCapture(MediaDirs.PROJECT_PHOTOS) { path ->
                    photos = photos + path
                }

                // When a run completes, advance to review.
                LaunchedEffect(pending) {
                    if (pending != null) currentScreen = AppScreen.ESTIMATE_REVIEW
                }

                when {
                    generating || (progress.stage.startsWith("Failed") && estimatorVm.hasSavedRun()) -> {
                        GenerationProgressScreen(
                            progress = progress,
                            onResume = if (progress.stage.startsWith("Failed")) {
                                {
                                    val session = CampfireLlmSession { vm.ensureEngine() }
                                    estimatorVm.resumeGeneration(session)
                                }
                            } else null
                        )
                    }
                    questionsLoading -> {
                        GenerationProgressScreen(progress)
                    }
                    questionsSet != null -> {
                        ClarifyQuestionsScreen(
                            questionSet = questionsSet!!,
                            onBack = { estimatorVm.clearQuestions() },
                            onGenerate = { answers ->
                                val session = if (vm.ready) CampfireLlmSession { vm.ensureEngine() } else null
                                estimatorVm.generateScopeWithAnswers(
                                    session = session,
                                    answers = answers
                                )
                            }
                        )
                    }
                    pendingScopeWorkflow != null -> {
                        ScopeApprovalScreen(
                            workflow = pendingScopeWorkflow!!,
                            onWorkflowChanged = { updated -> estimatorVm.updateScopeWorkflow(updated) },
                            onApprove = { approved ->
                                estimatorVm.approveScopeAndCalculateCost(approved)
                            },
                            onBack = { estimatorVm.clearPendingScope() }
                        )
                    }
                    pendingSpec != null -> {
                        SpecConfirmScreen(
                            initialSpec = pendingSpec!!,
                            errorBanner = specError,
                            onBack = { estimatorVm.clearSpec() },
                            onConfirm = { confirmed ->
                                val session = if (vm.ready) CampfireLlmSession { vm.ensureEngine() } else null
                                estimatorVm.confirmSpec(confirmed, session)
                            }
                        )
                    }
                    else -> {
                        NewEstimateScreen(
                            isModelReady = vm.ready,
                            onPhotosSelected = { capture.onPickFromGallery() },
                            photoCount = photos.size,
                            onGenerate = { name, brief, takeoff, useVision, _ ->
                                val session = if (vm.ready) CampfireLlmSession { vm.ensureEngine() } else null
                                estimatorVm.initiateScopeGeneration(
                                    session = session,
                                    name = name,
                                    brief = brief,
                                    takeoff = takeoff,
                                    photoPaths = photos,
                                    useVision = useVision
                                )
                            },
                            onBack = { currentScreen = AppScreen.ESTIMATOR_HOME }
                        )
                    }
                }
            }

            // ── ESTIMATE_REVIEW ─────────────────────────────────────────────────────────
            AppScreen.ESTIMATE_REVIEW -> {
                val pending by estimatorVm.pendingReview.collectAsState()
                val result = pending
                if (result == null) {
                    LaunchedEffect(Unit) { currentScreen = AppScreen.ESTIMATOR_HOME }
                } else {
                    val lines by estimatorVm.observeLines(result.estimateId)
                        .collectAsState(initial = result.lines)
                    val fees by estimatorVm.observeFees(result.estimateId)
                        .collectAsState(initial = result.fees)
                    val estimate by estimatorVm.observeEstimate(result.estimateId)
                        .collectAsState(initial = null)
                    val project by estimatorVm.observeProject(result.projectId)
                        .collectAsState(initial = null)
                    val context = LocalContext.current
                    var addLinePhase by remember { mutableStateOf<String?>(null) }

                    EstimateReviewScreen(
                        projectName = project?.name ?: "New estimate",
                        lines = lines.toMutableList(),
                        fees = fees.toMutableList(),
                        displayMode = estimate?.displayMode ?: DisplayMode.ITEMIZED,
                        hideMarkup = estimate?.hideMarkup ?: true,
                        gaps = result.gaps,
                        warnings = result.warnings,
                        onDisplayModeChange = { estimatorVm.setDisplayMode(result.estimateId, it) },
                        onHideMarkupChange  = { estimatorVm.setHideMarkup(result.estimateId, it) },
                        onEditLine   = { estimatorVm.updateLine(it) },
                        onDeleteLine = { estimatorVm.deleteLine(it) },
                        onAddLine    = { phase -> addLinePhase = phase },
                        onEditFee    = { estimatorVm.updateFee(it) },
                        onDeleteFee  = { estimatorVm.deleteFee(it) },
                        onAddFee     = { kind, label -> estimatorVm.addFee(result.estimateId, kind = kind, label = label) },
                        onRenamePhase = { oldPhase, newName -> estimatorVm.renamePhase(result.estimateId, oldPhase, newName) },
                        onDeletePhase = { estimatorVm.deletePhase(result.estimateId, it) },
                        onAddPhase   = { phaseName -> estimatorVm.addLine(result.estimateId, phaseName, "New Item", 1.0, "EA", 0.0) },
                        onExportPdf  = {
                            val est = estimate ?: EstimateEntity(
                                id = result.estimateId,
                                projectId = result.projectId,
                                title = project?.name ?: "Original Estimate",
                                displayMode = estimate?.displayMode ?: DisplayMode.ITEMIZED,
                                hideMarkup = estimate?.hideMarkup ?: true,
                                grandTotal = lines.sumOf { it.lineTotal } + fees.sumOf { it.computedAmount },
                                createdAt = System.currentTimeMillis()
                            )
                            val proj = project ?: ProjectEntity(
                                id = result.projectId,
                                name = "New Estimate",
                                createdAt = System.currentTimeMillis(),
                                updatedAt = System.currentTimeMillis()
                            )
                            val file = com.dmgallery.campfire.estimator.pdf.EstimatePdfGenerator(context).generate(
                                project = proj,
                                estimate = est,
                                lines = lines,
                                fees = fees,
                                scopeItems = emptyList()
                            )
                            com.dmgallery.campfire.estimator.pdf.PdfShareHelper.shareOrView(context, file, "Estimate - ${proj.name}")
                        },
                        onSave = {
                            estimatorVm.saveEstimate(result.estimateId, result.projectId)
                            estimatorVm.selectProject(result.projectId)
                            currentScreen = AppScreen.PROJECT_DETAIL
                        },
                        onDiscard = {
                            estimatorVm.clearPendingReview()
                            currentScreen = AppScreen.ESTIMATOR_HOME
                        }
                    )

                    val activeAddLinePhase = addLinePhase
                    if (activeAddLinePhase != null) {
                        AddLineDialog(
                            phase = activeAddLinePhase,
                            onDismiss = { addLinePhase = null },
                            onConfirm = { desc, qty, unit, cost ->
                                estimatorVm.addLine(result.estimateId, activeAddLinePhase, desc, qty, unit, cost)
                                addLinePhase = null
                            }
                        )
                    }
                }
            }

            // ── RECEIPT_CAPTURE ─────────────────────────────────────────────────────────
            AppScreen.RECEIPT_CAPTURE -> {
                val scan by receiptVm.scan.collectAsState()
                var reviewData by remember { mutableStateOf<Pair<ParsedReceipt, String>?>(null) }

                LaunchedEffect(scan) {
                    val s = scan
                    if (s is ReceiptViewModel.ScanState.Ready) {
                        reviewData = s.parsed to s.imagePath
                        currentScreen = AppScreen.RECEIPT_REVIEW
                    }
                }

                ReceiptCaptureScreen(
                    vm = receiptVm,
                    modelReady = vm.ready,
                    sessionProvider = {
                        if (vm.ready) {
                            CampfireLlmSession { vm.ensureEngine() }
                        } else null
                    },
                    onScanned = { /* handled by the LaunchedEffect above */ },
                    onOpenReceipts = { currentScreen = AppScreen.RECEIPT_LIST },
                    onBack = { currentScreen = AppScreen.ESTIMATOR_HOME }
                )
            }

            // ── RECEIPT_REVIEW ──────────────────────────────────────────────────────────
            AppScreen.RECEIPT_REVIEW -> {
                val scan by receiptVm.scan.collectAsState()
                val projects by receiptVm.observeProjects().collectAsState(initial = emptyList<ProjectEntity>())

                val s = scan
                if (s !is ReceiptViewModel.ScanState.Ready) {
                    LaunchedEffect(Unit) { currentScreen = AppScreen.RECEIPT_CAPTURE }
                } else {
                    ReceiptReviewScreen(
                        vm = receiptVm,
                        parsed = s.parsed,
                        imagePath = s.imagePath,
                        projects = projects,
                        onSaved = {
                            receiptVm.resetScan()
                            currentScreen = AppScreen.ESTIMATOR_HOME
                        },
                        onDiscard = {
                            receiptVm.resetScan()
                            currentScreen = AppScreen.RECEIPT_CAPTURE
                        }
                    )
                }
            }

            // ── RECEIPT_LIST ────────────────────────────────────────────────────────────
            AppScreen.RECEIPT_LIST -> {
                ReceiptListScreen(
                    vm = receiptVm,
                    onBack = { currentScreen = AppScreen.ESTIMATOR_HOME },
                    onNewReceipt = { currentScreen = AppScreen.RECEIPT_CAPTURE }
                )
            }

            // ── PROJECT_LIST ────────────────────────────────────────────────────────────
            AppScreen.PROJECT_LIST -> {
                val projects by estimatorVm.projects.collectAsState()
                ProjectListScreen(
                    projects = projects,
                    onOpenProject = {
                        estimatorVm.selectProject(it)
                        currentScreen = AppScreen.PROJECT_DETAIL
                    },
                    onOpenArchives = { currentScreen = AppScreen.YEAR_ARCHIVE },
                    onDeleteProject = { estimatorVm.deleteProject(it) },
                    onDeleteAllProjects = { estimatorVm.deleteAllProjects() },
                    onBack = { currentScreen = AppScreen.ESTIMATOR_HOME }
                )
            }

            // ── YEAR_ARCHIVE ─────────────────────────────────────────────────────────────
            AppScreen.YEAR_ARCHIVE -> {
                val context = LocalContext.current
                val database = remember { DatabaseProvider.get(context) }
                val yearArchiveDao = remember { database.yearArchiveDao() }
                val archives by yearArchiveDao.observeAll().collectAsState(initial = emptyList())
                val archiveManager = remember { YearArchiveManager(database, context.applicationContext) }
                val archiveScope = rememberCoroutineScope()

                YearArchiveScreen(
                    archives = archives,
                    onArchiveCurrentYear = { year, title ->
                        archiveScope.launch {
                            archiveManager.archiveYear(year, title)
                        }
                    },
                    onDeleteArchive = { id ->
                        archiveScope.launch {
                            yearArchiveDao.delete(id)
                        }
                    },
                    onBack = { currentScreen = AppScreen.ESTIMATOR_HOME }
                )
            }

            // ── PROJECT_DETAIL ──────────────────────────────────────────────────────────
            AppScreen.PROJECT_DETAIL -> {
                val projectId = estimatorVm.selectedProjectId.collectAsState().value
                if (projectId == null) {
                    LaunchedEffect(Unit) { currentScreen = AppScreen.PROJECT_LIST }
                } else {
                    val project by estimatorVm.observeProject(projectId).collectAsState(initial = null)
                    val estimates by estimatorVm.observeEstimates(projectId).collectAsState(initial = emptyList<EstimateEntity>())
                    val scope by estimatorVm.observeScope(projectId).collectAsState(initial = emptyList<ScopeItemEntity>())
                    val photos by estimatorVm.observePhotos(projectId).collectAsState(initial = emptyList<ProjectPhotoEntity>())

                    var activeEstimateId by remember(estimates) {
                        mutableStateOf(estimates.firstOrNull()?.id)
                    }
                    val linesFlow = remember(activeEstimateId) {
                        val estId = activeEstimateId
                        if (estId != null) estimatorVm.observeLines(estId)
                        else kotlinx.coroutines.flow.MutableStateFlow<List<EstimateLineEntity>>(emptyList())
                    }
                    val lines by linesFlow.collectAsState(initial = emptyList<EstimateLineEntity>())

                    val feesFlow = remember(activeEstimateId) {
                        val estId = activeEstimateId
                        if (estId != null) estimatorVm.observeFees(estId)
                        else kotlinx.coroutines.flow.MutableStateFlow<List<EstimateFeeEntity>>(emptyList())
                    }
                    val fees by feesFlow.collectAsState(initial = emptyList<EstimateFeeEntity>())

                    var actual by remember { mutableStateOf(0.0) }
                    LaunchedEffect(projectId, photos, scope) {
                        actual = estimatorVm.actualMaterialCost(projectId)
                    }

                    val allReceipts by receiptVm.observeReceipts().collectAsState(initial = emptyList<ReceiptEntity>())
                    val projectReceipts = remember(allReceipts, projectId) {
                        allReceipts.filter { it.defaultProjectId == projectId }
                    }

                    var pendingPhotoPhase by remember { mutableStateOf("") }
                    val capture = rememberPhotoCapture(MediaDirs.PROJECT_PHOTOS) { path ->
                        estimatorVm.addPhoto(projectId, pendingPhotoPhase, path)
                    }

                    var addScopePhase by remember { mutableStateOf<String?>(null) }

                    val p = project
                    if (p == null) {
                        GenerationProgressScreen(GenerationProgress("Loading project…"))
                    } else {
                        ProjectDetailScreen(
                            project = p,
                            estimates = estimates,
                            activeEstimateId = activeEstimateId,
                            lines = lines,
                            fees = fees,
                            scopeItems = scope,
                            photos = photos,
                            actualMaterialCost = actual,
                            receipts = projectReceipts,
                            onBack = { currentScreen = AppScreen.PROJECT_LIST },
                            onToggleScopeItem = { item, done -> estimatorVm.toggleScopeItem(item, done) },
                            onEditScopeItem   = { estimatorVm.updateScopeItem(it) },
                            onAddScopeItem    = { phase -> addScopePhase = phase },
                            onDeleteScopeItem = { estimatorVm.deleteScopeItem(it) },
                            onSelectEstimate  = { activeEstimateId = it },
                            onAddChangeOrder  = {
                                activeEstimateId?.let {
                                    estimatorVm.addChangeOrder(projectId, it)
                                }
                            },
                            onEditEstimate = {
                                activeEstimateId?.let { estimatorVm.openEstimateForReview(projectId, it) }
                                currentScreen = AppScreen.ESTIMATE_REVIEW
                            },
                            onAddPhoto = { phase ->
                                pendingPhotoPhase = phase
                                capture.onPickFromGallery()
                            },
                            onCompressPhotos = { estimatorVm.compressPhotos(projectId) },
                            onSetStatus = { estimatorVm.setProjectStatus(projectId, it) },
                            onScanReceipt = { currentScreen = AppScreen.RECEIPT_CAPTURE },
                            onDeleteReceipt = { receiptVm.deleteReceipt(it) },
                            onDeleteProject = {
                                estimatorVm.deleteProject(projectId)
                                currentScreen = AppScreen.PROJECT_LIST
                            }
                        )

                        val activeAddScopePhase = addScopePhase
                        if (activeAddScopePhase != null) {
                            AddScopeItemDialog(
                                phase = activeAddScopePhase,
                                onDismiss = { addScopePhase = null },
                                onConfirm = { desc, qty, unit ->
                                    estimatorVm.addScopeItem(projectId, activeAddScopePhase, desc, qty, unit)
                                    addScopePhase = null
                                }
                            )
                        }
                    }

                }
            }
        }
    }
    KbProposalDialog(vm)
}

@Composable
fun AddLineDialog(
    phase: String,
    onDismiss: () -> Unit,
    onConfirm: (description: String, qty: Double, unit: String, unitCost: Double) -> Unit
) {
    var description by remember { mutableStateOf("") }
    var qtyText by remember { mutableStateOf("1.0") }
    var unit by remember { mutableStateOf("ea") }
    var costText by remember { mutableStateOf("0.0") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Line (${Phases.display(phase)})") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { qtyText = it },
                        label = { Text("Qty") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = unit,
                        onValueChange = { unit = it },
                        label = { Text("Unit") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
                OutlinedTextField(
                    value = costText,
                    onValueChange = { costText = it },
                    label = { Text("Unit Cost ($)") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val qty = qtyText.toDoubleOrNull() ?: 1.0
                    val cost = costText.toDoubleOrNull() ?: 0.0
                    if (description.isNotBlank()) {
                        onConfirm(description, qty, unit, cost)
                    }
                }
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun AddScopeItemDialog(
    phase: String,
    onDismiss: () -> Unit,
    onConfirm: (description: String, qty: Double, unit: String) -> Unit
) {
    var description by remember { mutableStateOf("") }
    var qty by remember { mutableStateOf("1") }
    var unit by remember { mutableStateOf("EA") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Scope Item (${Phases.display(phase)})") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qty,
                        onValueChange = { qty = it },
                        label = { Text("Qty") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = unit,
                        onValueChange = { unit = it },
                        label = { Text("Unit (EA, BOX, HRS)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (description.isNotBlank()) {
                        onConfirm(description, qty.toDoubleOrNull() ?: 1.0, unit)
                    }
                }
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun GenerationProgressScreen(
    progress: GenerationProgress,
    onResume: (() -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "GENERATING ESTIMATE",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                if (progress.total > 0) {
                    LinearProgressIndicator(
                        progress = { progress.current.toFloat() / progress.total.toFloat() },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    CircularProgressIndicator()
                }
                Text(
                    text = progress.stage,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                if (progress.total > 0) {
                    Text(
                        text = "Step ${progress.current} of ${progress.total}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (progress.detail.isNotBlank()) {
                    Text(
                        text = progress.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (progress.stage.startsWith("Failed") && onResume != null) {
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = onResume,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Resume")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    vm: ChatViewModel,
    onNavigateToScreen: (AppScreen) -> Unit
) {
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.surface,
                drawerShape = RoundedCornerShape(0.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(300.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 24.dp)
                ) {
                    Spacer(Modifier.height(24.dp))
                    Text(
                        "Campfire Menu",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    NavigationDrawerItem(
                        label = { Text("💬 New Chat") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            if (vm.ready && !vm.busy) {
                                vm.newChat()
                                onNavigateToScreen(AppScreen.CHAT)
                            }
                        },
                        shape = RoundedCornerShape(0.dp)
                    )
                    NavigationDrawerItem(
                        label = { Text("📚 Knowledge Bases") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onNavigateToScreen(AppScreen.KB_HUB)
                        },
                        shape = RoundedCornerShape(0.dp)
                    )
                    NavigationDrawerItem(
                        label = { Text("🏗️ Estimator") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onNavigateToScreen(AppScreen.ESTIMATOR_HOME)
                        },
                        shape = RoundedCornerShape(0.dp)
                    )
                    NavigationDrawerItem(
                        label = { Text("🖼️ Image Generation") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onNavigateToScreen(AppScreen.LOCAL_DREAM)
                        },
                        shape = RoundedCornerShape(0.dp)
                    )
                    NavigationDrawerItem(
                        label = { Text("🎵 16-Bit Music Studio") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onNavigateToScreen(AppScreen.MUSIC_STUDIO)
                        },
                        shape = RoundedCornerShape(0.dp)
                    )
                    NavigationDrawerItem(
                        label = { Text("🗡️ D&D Campaigns") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onNavigateToScreen(AppScreen.DND_LIST)
                        },
                        shape = RoundedCornerShape(0.dp)
                    )
                    NavigationDrawerItem(
                        label = { Text("♟️ Campfire Chess") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onNavigateToScreen(AppScreen.CHESS)
                        },
                        shape = RoundedCornerShape(0.dp)
                    )
                    NavigationDrawerItem(
                        label = { Text("📦 Model Manager") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onNavigateToScreen(AppScreen.MODEL_MANAGER)
                        },
                        shape = RoundedCornerShape(0.dp)
                    )
                    NavigationDrawerItem(
                        label = { Text("⚙️ Manage AI Profiles") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onNavigateToScreen(AppScreen.CREATE_PROFILE)
                        },
                        shape = RoundedCornerShape(0.dp)
                    )
                    NavigationDrawerItem(
                        label = { Text("ℹ️ Open-Source Credits") },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            onNavigateToScreen(AppScreen.CREDITS)
                        },
                        shape = RoundedCornerShape(0.dp)
                    )
                }
            }
        }
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Campfire", fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, contentDescription = "Menu")
                        }
                    },
                    actions = {
                        var showStatusDialog by remember { mutableStateOf(false) }
                        if (showStatusDialog) {
                            AlertDialog(
                                onDismissRequest = { showStatusDialog = false },
                                title = { Text(if (vm.ready) "Model Status" else "Model Status / Error") },
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = if (vm.ready) "Model is loaded and ready: ${vm.activeLoadedModelName}" else vm.status,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    }
                                },
                                confirmButton = {
                                    if (!vm.ready) {
                                        TextButton(onClick = {
                                            showStatusDialog = false
                                            scope.launch { vm.reloadEngine() }
                                        }) { Text("Retry Load") }
                                    } else {
                                        TextButton(onClick = { showStatusDialog = false }) { Text("OK") }
                                    }
                                },
                                dismissButton = {
                                    if (!vm.ready) {
                                        TextButton(onClick = { showStatusDialog = false }) { Text("Close") }
                                    }
                                }
                            )
                        }

                        // Ready status pill in top right
                        Surface(
                            shape = RoundedCornerShape(0.dp),
                            color = if (vm.ready) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier
                                .padding(end = 12.dp)
                                .clickable { showStatusDialog = true },
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .background(if (vm.ready) Color(0xFF4CAF50) else Color(0xFFFF9800))
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (vm.ready) "Ready" else if (vm.status.startsWith("ERROR:")) "Error" else vm.status.take(15),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    HomeBigButton(
                        text = "New Chat",
                        onClick = {
                            if (vm.ready && !vm.busy) {
                                vm.newChat()
                                onNavigateToScreen(AppScreen.CHAT)
                            }
                        }
                    )

                    HomeBigButton(
                        text = "Knowledge Bases",
                        onClick = {
                            onNavigateToScreen(AppScreen.KB_HUB)
                        }
                    )

                    HomeBigButton(
                        text = "Image Generation",
                        onClick = {
                            onNavigateToScreen(AppScreen.LOCAL_DREAM)
                        }
                    )

                    HomeBigButton(
                        text = "16-Bit Music Studio",
                        onClick = {
                            onNavigateToScreen(AppScreen.MUSIC_STUDIO)
                        }
                    )

                    val homeContext = LocalContext.current
                    OutlinedButton(
                        onClick = {
                            vm.closeAndExitApp(homeContext)
                        },
                        modifier = Modifier.fillMaxWidth(0.85f),
                        shape = RoundedCornerShape(0.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Icon(Icons.Default.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Close App & Unload Model", fontWeight = FontWeight.Bold)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(0.85f),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                homeContext.startActivity(android.content.Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS))
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(0.dp)
                        ) {
                            Text("Enable Keyboard", textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.bodySmall)
                        }
                        OutlinedButton(
                            onClick = {
                                val imm = homeContext.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
                                imm?.showInputMethodPicker()
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(0.dp)
                        ) {
                            Text("Switch Keyboard", textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewImagesScreen(
    onNavigateHome: () -> Unit,
    onNavigateToDream: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var images by remember { mutableStateOf<List<File>>(emptyList()) }
    var selectedImageForPreview by remember { mutableStateOf<File?>(null) }
    var imageToDelete by remember { mutableStateOf<File?>(null) }
    var showDeleteAllDialog by remember { mutableStateOf(false) }

    fun refreshImages() {
        val list = mutableListOf<File>()
        val internalDir = File(context.filesDir, "images")
        if (internalDir.exists()) {
            internalDir.listFiles()?.filter { it.isFile && (it.name.endsWith(".png") || it.name.endsWith(".jpg") || it.name.endsWith(".jpeg")) }?.let { list.addAll(it) }
        }
        val externalBase = context.getExternalFilesDir(null)
        if (externalBase != null) {
            val externalDir = File(externalBase, "images")
            if (externalDir.exists()) {
                externalDir.listFiles()?.filter { it.isFile && (it.name.endsWith(".png") || it.name.endsWith(".jpg") || it.name.endsWith(".jpeg")) }?.let { list.addAll(it) }
            }
        }
        images = list.distinctBy { it.absolutePath }.sortedByDescending { it.lastModified() }
    }

    LaunchedEffect(Unit) {
        refreshImages()
    }

    fun shareImage(file: File) {
        try {
            val uri = androidx.core.content.FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share Image"))
        } catch (e: Exception) {
            android.widget.Toast.makeText(context, "Could not share image: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun deleteImage(file: File) {
        try {
            file.delete()
            refreshImages()
        } catch (_: Exception) {}
    }

    fun deleteAllImages() {
        images.forEach { it.delete() }
        refreshImages()
    }

    if (imageToDelete != null) {
        AlertDialog(
            onDismissRequest = { imageToDelete = null },
            title = { Text("Delete Image") },
            text = { Text("Are you sure you want to delete this image?") },
            confirmButton = {
                Button(
                    onClick = {
                        imageToDelete?.let { deleteImage(it) }
                        if (selectedImageForPreview == imageToDelete) {
                            selectedImageForPreview = null
                        }
                        imageToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(0.dp)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { imageToDelete = null }) { Text("Cancel") }
            },
            shape = RoundedCornerShape(0.dp)
        )
    }

    if (showDeleteAllDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAllDialog = false },
            title = { Text("Delete All Images") },
            text = { Text("Are you sure you want to delete all generated images?") },
            confirmButton = {
                Button(
                    onClick = {
                        deleteAllImages()
                        selectedImageForPreview = null
                        showDeleteAllDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(0.dp)
                ) { Text("Delete All") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAllDialog = false }) { Text("Cancel") }
            },
            shape = RoundedCornerShape(0.dp)
        )
    }

    if (selectedImageForPreview != null) {
        val file = selectedImageForPreview!!
        AlertDialog(
            onDismissRequest = { selectedImageForPreview = null },
            title = {
                Text(
                    file.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 350.dp),
                        shape = RoundedCornerShape(0.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    ) {
                        AsyncImage(
                            model = file,
                            contentDescription = "Preview",
                            modifier = Modifier.fillMaxWidth(),
                            contentScale = ContentScale.Fit
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        OutlinedButton(
                            onClick = { shareImage(file) },
                            shape = RoundedCornerShape(0.dp)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share")
                        }
                        OutlinedButton(
                            onClick = { imageToDelete = file },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            shape = RoundedCornerShape(0.dp)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Delete")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedImageForPreview = null }) { Text("Close") }
            },
            shape = RoundedCornerShape(0.dp)
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Generated Images", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateHome) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (images.isNotEmpty()) {
                        IconButton(onClick = { showDeleteAllDialog = true }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete All")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (images.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Icon(
                        Icons.Default.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.outline
                    )
                    Text("No Generated Images Yet", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Images generated using Local Dream will appear here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onNavigateToDream,
                        shape = RoundedCornerShape(0.dp)
                    ) {
                        Text("Generate Image with Local Dream")
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(images) { file ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedImageForPreview = file },
                        shape = RoundedCornerShape(0.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    ) {
                        Column {
                            AsyncImage(
                                model = file,
                                contentDescription = file.name,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(140.dp),
                                contentScale = ContentScale.Crop
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    file.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { imageToDelete = file },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Delete",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KnowledgeBasesHubScreen(
    vm: ChatViewModel,
    onNavigateHome: () -> Unit,
    onNavigateToScreen: (AppScreen) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Knowledge Bases", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateHome) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(0.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "Knowledge & Reference Hub",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Manage user notes, memories, and offline Kiwix ZIM reference libraries.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 1. NOTES & MEMORIES FEATURE LINK
            ActionCard(
                title = "Notes & Memories (Knowledge Base)",
                subtitle = "Browse, search, and manage your saved notes, preferences, and reference facts",
                icon = Icons.Default.Psychology,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                onClick = {
                    vm.openKb(GENERAL_KB_ID)
                    onNavigateToScreen(AppScreen.KB_BROWSER)
                }
            )

            // 2. KIWIX LIBRARY SETTINGS LINK
            ActionCard(
                title = "Kiwix Library Settings",
                subtitle = "Configure offline ZIM reference books, categories (Shop, Medical, General), and search options",
                icon = Icons.Default.Book,
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                onClick = {
                    onNavigateToScreen(AppScreen.KIWIX_LIBRARY)
                }
            )
        }
    }
}

@Composable
fun HomeBigButton(
    text: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth(0.85f)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(0.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    ) {
        Box(
            modifier = Modifier
                .padding(vertical = 24.dp, horizontal = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 2.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelManagerScreen(
    vm: ChatViewModel,
    onNavigateHome: () -> Unit
) {
    val context = LocalContext.current
    val filesDir = context.getExternalFilesDir(null) ?: context.filesDir
    val downloadStates by DownloadState.states.collectAsState()

    var selectedTab by remember { mutableStateOf(0) } // 0: LLMs, 1: Image, 2: Chess, 3: STT, 4: TTS
    var showCustomUrlDialog by remember { mutableStateOf(false) }
    var customModelUrl by rememberSaveable { mutableStateOf("") }
    var customFileName by rememberSaveable { mutableStateOf("") }
    var customHfToken by rememberSaveable { mutableStateOf("") }

    var pendingImportCategory by remember { mutableStateOf(ModelCategory.LLM) }
    var showCategoryDialog by remember { mutableStateOf(false) }

    var modelToDelete by remember { mutableStateOf<ModelCatalogEntry?>(null) }
    var modelToDeletePartial by remember { mutableStateOf<ModelCatalogEntry?>(null) }

    val usableSpace = remember(downloadStates) { filesDir.usableSpace }
    val freeGb = String.format(Locale.US, "%.2f GB", usableSpace / (1024.0 * 1024.0 * 1024.0))

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    val importModelLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { vm.importModelFromUri(context, it, pendingImportCategory) }
    }

    if (showCategoryDialog) {
        AlertDialog(
            onDismissRequest = { showCategoryDialog = false },
            title = { Text("Select Model Category", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Select where to import your model file:")
                    OutlinedButton(
                        onClick = {
                            pendingImportCategory = ModelCategory.LLM
                            showCategoryDialog = false
                            importModelLauncher.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(0.dp)
                    ) {
                        Text("LLM Model (Language / GGUF -> /models/llm)")
                    }
                    OutlinedButton(
                        onClick = {
                            pendingImportCategory = ModelCategory.STT
                            showCategoryDialog = false
                            importModelLauncher.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(0.dp)
                    ) {
                        Text("STT Model (Whisper -> /models/audio/stt)")
                    }
                    OutlinedButton(
                        onClick = {
                            pendingImportCategory = ModelCategory.TTS
                            showCategoryDialog = false
                            importModelLauncher.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(0.dp)
                    ) {
                        Text("TTS Voice (Piper/VITS -> /models/audio/tts)")
                    }
                    OutlinedButton(
                        onClick = {
                            pendingImportCategory = ModelCategory.ZIM
                            showCategoryDialog = false
                            importModelLauncher.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(0.dp)
                    ) {
                        Text("Kiwix Archive (.zim -> /models/kiwix)")
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showCategoryDialog = false }) { Text("Cancel") }
            },
            shape = RoundedCornerShape(0.dp)
        )
    }

    fun startDownload(entry: ModelCatalogEntry) {
        val url = entry.files.firstOrNull()?.url.orEmpty()
        if (url.isNotBlank()) {
            vm.trackDownloadStarted(url)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        val intent = Intent(context, ModelDownloadService::class.java).apply {
            putExtra(ModelDownloadService.EXTRA_ACTION, ModelDownloadService.ACTION_START)
            putExtra(ModelDownloadService.EXTRA_MODEL_ID, entry.id)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    fun cancelDownload(entry: ModelCatalogEntry) {
        val intent = Intent(context, ModelDownloadService::class.java).apply {
            putExtra(ModelDownloadService.EXTRA_ACTION, ModelDownloadService.ACTION_CANCEL)
            putExtra(ModelDownloadService.EXTRA_MODEL_ID, entry.id)
        }
        context.startService(intent)
    }

    fun deletePartial(entry: ModelCatalogEntry) {
        ModelDownloadService.deletePartial(filesDir, entry)
        DownloadState.update(entry.id, DownloadItemState(status = DownloadStatus.NOT_INSTALLED, message = ""))
    }

    fun deleteModel(entry: ModelCatalogEntry) {
        ModelDownloadService.deleteModel(filesDir, entry)
        DownloadState.update(entry.id, DownloadItemState(status = DownloadStatus.NOT_INSTALLED, message = ""))
        vm.refreshInstalledModels()
    }

    if (modelToDelete != null) {
        val target = modelToDelete!!
        AlertDialog(
            onDismissRequest = { modelToDelete = null },
            title = { Text("Delete Model") },
            text = { Text("Are you sure you want to delete ${target.displayName}? This will remove all downloaded model files from disk.") },
            confirmButton = {
                Button(
                    onClick = {
                        deleteModel(target)
                        modelToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(0.dp)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { modelToDelete = null }) { Text("Cancel") }
            },
            shape = RoundedCornerShape(0.dp)
        )
    }

    if (modelToDeletePartial != null) {
        val target = modelToDeletePartial!!
        AlertDialog(
            onDismissRequest = { modelToDeletePartial = null },
            title = { Text("Delete Partial File") },
            text = { Text("Are you sure you want to delete the partial download file for ${target.displayName}?") },
            confirmButton = {
                Button(
                    onClick = {
                        deletePartial(target)
                        modelToDeletePartial = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(0.dp)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { modelToDeletePartial = null }) { Text("Cancel") }
            },
            shape = RoundedCornerShape(0.dp)
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Model Manager", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateHome) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showCategoryDialog = true },
                        enabled = !vm.isImportingModel
                    ) {
                        Icon(Icons.Default.Download, contentDescription = "Import Model")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Free storage header
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(0.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Device Storage", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("Free Storage: $freeGb", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = { showCategoryDialog = true },
                        enabled = !vm.isImportingModel,
                        shape = RoundedCornerShape(0.dp)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Import Model")
                    }
                }
            }

            AnimatedVisibility(visible = vm.isImportingModel) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(0.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(
                            text = vm.importProgressMessage,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Tabs for Language Models vs Image Models vs Chess Models vs STT vs TTS
            ScrollableTabRow(
                selectedTabIndex = selectedTab,
                edgePadding = 8.dp,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("LLMs", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Image", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Chess", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
                )
                Tab(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    text = { Text("STT", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
                )
                Tab(
                    selected = selectedTab == 4,
                    onClick = { selectedTab = 4 },
                    text = { Text("TTS", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
                )
            }

            val currentKind = when (selectedTab) {
                0 -> ModelKind.LLM
                1 -> ModelKind.IMAGE
                2 -> ModelKind.CHESS
                3 -> ModelKind.STT
                else -> ModelKind.TTS
            }
            val currentEntries = (ModelCatalog.entries.filter { it.kind == currentKind } + vm.customModelEntries.filter { it.kind == currentKind }).distinctBy { it.id }

            currentEntries.forEach { entry ->
                val installed = ModelDownloadService.isInstalled(filesDir, entry)
                val rawState = downloadStates[entry.id] ?: DownloadItemState()
                val effectiveStatus = if (installed) DownloadStatus.INSTALLED else rawState.status

                val spec = entry.files.firstOrNull()
                val sizeText = if (spec != null && spec.expectedSize > 0) {
                    String.format(Locale.US, "~%.1f GB", spec.expectedSize / (1024.0 * 1024.0 * 1024.0))
                } else "Variable size"

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(0.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (effectiveStatus == DownloadStatus.INSTALLED) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surface
                    ),
                    border = BorderStroke(1.dp, if (effectiveStatus == DownloadStatus.INSTALLED) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text("$sizeText • ${spec?.fileName ?: ""}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                            }

                            if (effectiveStatus == DownloadStatus.INSTALLED) {
                                Surface(
                                    shape = RoundedCornerShape(0.dp),
                                    color = MaterialTheme.colorScheme.primary
                                ) {
                                    Text(
                                        "Installed",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                }
                            }
                        }

                        Text(entry.creditText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                        // Progress Bar & Status Message
                        if (effectiveStatus == DownloadStatus.DOWNLOADING || effectiveStatus == DownloadStatus.EXTRACTING || effectiveStatus == DownloadStatus.RETRYING) {
                            val progress = if (rawState.bytesTotal > 0) {
                                (rawState.bytesDone.toFloat() / rawState.bytesTotal.toFloat()).coerceIn(0f, 1f)
                            } else 0f

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    rawState.message.ifBlank { "Processing..." },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        } else if (rawState.message.isNotBlank() && effectiveStatus != DownloadStatus.INSTALLED) {
                            Text(
                                rawState.message,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (effectiveStatus == DownloadStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Action Buttons
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            when (effectiveStatus) {
                                DownloadStatus.NOT_INSTALLED -> {
                                    val isDownloading = vm.activeDownloadUrls.contains(spec?.url ?: "") ||
                                            effectiveStatus == DownloadStatus.QUEUED ||
                                            effectiveStatus == DownloadStatus.DOWNLOADING ||
                                            effectiveStatus == DownloadStatus.EXTRACTING ||
                                            effectiveStatus == DownloadStatus.RETRYING

                                    Button(
                                        onClick = { startDownload(entry) },
                                        enabled = !isDownloading && !vm.isImportingModel,
                                        shape = RoundedCornerShape(0.dp)
                                    ) {
                                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (isDownloading) "Downloading..." else "Download")
                                    }
                                }
                                DownloadStatus.QUEUED -> {
                                    Button(
                                        onClick = { },
                                        enabled = false,
                                        shape = RoundedCornerShape(0.dp)
                                    ) { Text("Queued") }
                                }
                                DownloadStatus.DOWNLOADING, DownloadStatus.EXTRACTING, DownloadStatus.RETRYING -> {
                                    OutlinedButton(
                                        onClick = { cancelDownload(entry) },
                                        shape = RoundedCornerShape(0.dp)
                                    ) { Text("Cancel") }
                                }
                                DownloadStatus.PAUSED, DownloadStatus.FAILED -> {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = { modelToDeletePartial = entry },
                                            enabled = !vm.isImportingModel,
                                            shape = RoundedCornerShape(0.dp)
                                        ) { Text("Delete partial") }
                                        Button(
                                            onClick = { startDownload(entry) },
                                            enabled = !vm.isImportingModel,
                                            shape = RoundedCornerShape(0.dp)
                                        ) { Text("Resume") }
                                    }
                                }
                                DownloadStatus.INSTALLED -> {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (entry.kind == ModelKind.LLM) {
                                            val specName = spec?.fileName ?: "___"
                                            val isCurrentlyActive = vm.activeLoadedModelName == specName || vm.activeLoadedModelName.endsWith(specName)
                                            if (isCurrentlyActive) {
                                                if (vm.ready) {
                                                    OutlinedButton(
                                                        onClick = { vm.unloadEngine() },
                                                        shape = RoundedCornerShape(0.dp),
                                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                                                    ) {
                                                        Text("Unload Model")
                                                    }
                                                } else {
                                                    Button(
                                                        onClick = { spec?.fileName?.let { vm.setActiveModelName(it) } },
                                                        shape = RoundedCornerShape(0.dp)
                                                    ) {
                                                        Text("Load Model")
                                                    }
                                                }
                                            } else {
                                                OutlinedButton(
                                                    onClick = { spec?.fileName?.let { vm.setActiveModelName(it) } },
                                                    shape = RoundedCornerShape(0.dp)
                                                ) {
                                                    Text("Select / Load")
                                                }
                                            }
                                        }

                                        OutlinedButton(
                                            onClick = { modelToDelete = entry },
                                            enabled = !vm.isImportingModel,
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                            shape = RoundedCornerShape(0.dp)
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Delete Model")
                                        }
                                    }
                                }
                            }
                        }
                    }

                }
            }

            if (currentKind == ModelKind.STT && vm.installedSttModels.isNotEmpty()) {
                Text("Imported STT Model Files (/models/audio/stt)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                vm.installedSttModels.forEach { file ->
                    val sizeMb = String.format(Locale.US, "%.1f MB", file.length() / (1024.0 * 1024.0))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(0.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(file.name, fontWeight = FontWeight.Bold)
                                Text("$sizeMb • ${file.absolutePath}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                            }
                            Surface(shape = RoundedCornerShape(0.dp), color = MaterialTheme.colorScheme.primary) {
                                Text("Installed", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.onPrimary)
                            }
                        }
                    }

                }
            }

            if (currentKind == ModelKind.TTS && vm.installedTtsModels.isNotEmpty()) {
                Text("Imported TTS Voice Files (/models/audio/tts)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                vm.installedTtsModels.forEach { file ->
                    val sizeMb = String.format(Locale.US, "%.1f MB", file.length() / (1024.0 * 1024.0))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(0.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(file.name, fontWeight = FontWeight.Bold)
                                Text("$sizeMb • ${file.absolutePath}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                            }
                            Surface(shape = RoundedCornerShape(0.dp), color = MaterialTheme.colorScheme.primary) {
                                Text("Installed", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.onPrimary)
                            }
                        }
                    }

                }
            }
        }
    }
}

data class OpenSourceCredit(
    val name: String,
    val description: String,
    val licenseText: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreditsScreen(
    onNavigateHome: () -> Unit
) {
    val creditsList = remember {
        listOf(
            OpenSourceCredit(
                name = "Absolute Reality / Local Dream",
                description = "Absolute Reality by Lykon, converted for Qualcomm NPU via the Local Dream project (xororz).",
                licenseText = "Licensed under CreativeML Open RAIL-M."
            ),
            OpenSourceCredit(
                name = "LiteRT (TensorFlow Lite)",
                description = "On-device AI inference engine for Android devices by Google.",
                licenseText = "Licensed under Apache License 2.0."
            ),
            OpenSourceCredit(
                name = "Gemma",
                description = "Open weight LLM models developed by Google.",
                licenseText = "Licensed under Gemma Terms of Use."
            ),
            OpenSourceCredit(
                name = "Qwen",
                description = "Open weight LLM models developed by Alibaba Cloud.",
                licenseText = "Licensed under Qwen License Agreement."
            ),
            OpenSourceCredit(
                name = "Stockfish Chess Engine",
                description = "World-class open-source chess evaluation & play engine.",
                licenseText = "Licensed under GNU General Public License v3.0 (GPLv3)."
            ),
            OpenSourceCredit(
                name = "Lc0 (Leela Chess Zero) & Maia Chess",
                description = "Neural network chess engine and human-like neural weights by CSSLab / University of Toronto.",
                licenseText = "Licensed under GNU General Public License v3.0 (GPLv3)."
            )
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Open-Source Credits", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateHome) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(creditsList) { credit ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(0.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            credit.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            credit.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            credit.licenseText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ActionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(0.dp),
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = contentColor
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(0.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        icon,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = contentColor
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline
            )
        }
    }
}

@Composable
fun RecentChatRowItem(
    chat: ChatEntity,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(0.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.Chat,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    chat.title,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    formatTimestamp(chat.updatedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "Delete chat",
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateProfileScreen(
    vm: ChatViewModel,
    onNavigateHome: () -> Unit,
    onProfileSaved: () -> Unit
) {
    var profileIdea by rememberSaveable { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Manage AI Profiles & Parameters", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateHome) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // MANUAL CREATE BUTTON
            OutlinedButton(
                onClick = { vm.startNewProfile() },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Create Blank Custom Profile")
            }

            // AI GENERATION CARD
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Generate Persona with AI",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(Modifier.height(12.dp))

                    OutlinedTextField(
                        value = profileIdea,
                        onValueChange = { profileIdea = it },
                        label = { Text("Describe the AI persona you want") },
                        placeholder = {
                            Text("e.g., A fantasy dungeon master, a senior code reviewer, a patient teacher...")
                        },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 4
                    )

                    Spacer(Modifier.height(12.dp))

                    Button(
                        onClick = { vm.generateProfile(profileIdea) },
                        enabled = vm.ready && !vm.busy && !vm.generatingProfile && profileIdea.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (vm.generatingProfile) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Generating...")
                        } else {
                            Text("Generate Profile")
                        }
                    }

                    if (vm.profileGenerationText.isNotBlank()) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = vm.profileGenerationText,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Generated Output") },
                            modifier = Modifier.fillMaxWidth(),
                            maxLines = 6
                        )

                        if (!vm.generatingProfile && !vm.profileGenerationText.startsWith("Generation failed:")) {
                            Spacer(Modifier.height(8.dp))
                            Button(
                                onClick = { vm.prepareGeneratedProfile() },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondary
                                )
                            ) {
                                Text("Edit & Finalize Generated Profile")
                            }
                        }
                    }

                }
            }

            // PROFILE EDITOR CARD
            if (vm.profileEditorOpen) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            if (vm.editingProfileId != null) "Edit Profile & Parameters" else "Create Custom Profile",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )

                        OutlinedTextField(
                            value = vm.profileNameDraft,
                            onValueChange = { vm.setProfileName(it) },
                            label = { Text("Profile Name") },
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = vm.profilePromptDraft,
                            onValueChange = { vm.setProfilePrompt(it) },
                            label = { Text("System Prompt") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 4,
                            maxLines = 10
                        )

                        HorizontalDivider()

                        Text(
                            "AI Generation Parameters",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )

                        // Context Window Size
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Context Window Size (Tokens)")
                                Text(
                                    "${vm.profileContextWindowDraft}",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Slider(
                                value = vm.profileContextWindowDraft.toFloat(),
                                onValueChange = { vm.setProfileContextWindow(it.toInt()) },
                                valueRange = 1024f..16384f,
                                steps = 10
                            )
                        }

                        // Temperature
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Temperature")
                                Text(
                                    String.format(
                                        Locale.getDefault(),
                                        "%.2f",
                                        vm.profileTemperatureDraft
                                    ), fontWeight = FontWeight.Bold
                                )
                            }
                            Slider(
                                value = vm.profileTemperatureDraft,
                                onValueChange = { vm.setProfileTemperature(it) },
                                valueRange = 0.0f..2.0f,
                                steps = 19
                            )
                        }

                        // Top K
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Top K")
                                Text("${vm.profileTopKDraft}", fontWeight = FontWeight.Bold)
                            }
                            Slider(
                                value = vm.profileTopKDraft.toFloat(),
                                onValueChange = { vm.setProfileTopK(it.toInt()) },
                                valueRange = 1f..100f,
                                steps = 98
                            )
                        }

                        // Top P
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Top P")
                                Text(
                                    String.format(
                                        Locale.getDefault(),
                                        "%.2f",
                                        vm.profileTopPDraft
                                    ), fontWeight = FontWeight.Bold
                                )
                            }
                            Slider(
                                value = vm.profileTopPDraft,
                                onValueChange = { vm.setProfileTopP(it) },
                                valueRange = 0.0f..1.0f,
                                steps = 19
                            )
                        }

                        // Max Tokens
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Max Output Tokens")
                                Text("${vm.profileMaxTokensDraft}", fontWeight = FontWeight.Bold)
                            }
                            Slider(
                                value = vm.profileMaxTokensDraft.toFloat(),
                                onValueChange = { vm.setProfileMaxTokens(it.toInt()) },
                                valueRange = 256f..4096f,
                                steps = 14
                            )
                        }

                        HorizontalDivider()

                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Enable Tools (Master Toggle)", modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold)
                            Switch(
                                checked = vm.profileToolsEnabledDraft,
                                onCheckedChange = { vm.setProfileToolsEnabled(it) }
                            )
                        }

                        AnimatedVisibility(visible = vm.profileToolsEnabledDraft) {
                            Column(
                                modifier = Modifier.padding(start = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("🌐 Web Search", modifier = Modifier.weight(1f))
                                    Switch(
                                        checked = vm.profileWebSearchEnabledDraft,
                                        onCheckedChange = { vm.setProfileWebSearchEnabled(it) }
                                    )
                                }

                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("📚 Kiwix Offline Search", modifier = Modifier.weight(1f))
                                    Switch(
                                        checked = vm.profileKiwixEnabledDraft,
                                        onCheckedChange = { vm.setProfileKiwixEnabled(it) }
                                    )
                                }

                                val ctx = androidx.compose.ui.platform.LocalContext.current
                                var hasCalPerm by remember {
                                    mutableStateOf(
                                        androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.READ_CALENDAR) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
                                        androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.WRITE_CALENDAR) == android.content.pm.PackageManager.PERMISSION_GRANTED
                                    )
                                }
                                val calLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                                    contract = androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
                                ) {
                                    hasCalPerm = androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.READ_CALENDAR) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
                                        androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.WRITE_CALENDAR) == android.content.pm.PackageManager.PERMISSION_GRANTED
                                }
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("📅 Calendar Access", modifier = Modifier.weight(1f))
                                    Switch(
                                        checked = hasCalPerm,
                                        onCheckedChange = { want ->
                                            if (want) {
                                                calLauncher.launch(arrayOf(android.Manifest.permission.READ_CALENDAR, android.Manifest.permission.WRITE_CALENDAR))
                                            }
                                        }
                                    )
                                }

                                if (vm.profileKiwixEnabledDraft) {
                                    Column(
                                        modifier = Modifier.padding(start = 32.dp, top = 4.dp, bottom = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            "Select Knowledge Categories",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold
                                        )

                                        val currentCategories = vm.profileKiwixCategoriesDraft
                                            .split(",")
                                            .map { it.trim() }
                                            .filter { it.isNotBlank() }
                                            .toMutableSet()

                                        val availableCategories = vm.kiwixCategories.map { it.name }.ifEmpty { listOf("General", "Shop", "Medical") }

                                        availableCategories.forEach { category ->
                                            val isChecked = currentCategories.contains(category)
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    category,
                                                    modifier = Modifier.weight(1f),
                                                    style = MaterialTheme.typography.bodyMedium
                                                )
                                                Switch(
                                                    checked = isChecked,
                                                    onCheckedChange = { checked ->
                                                        if (checked) {
                                                            currentCategories.add(category)
                                                        } else {
                                                            currentCategories.remove(category)
                                                        }
                                                        vm.setProfileKiwixCategories(
                                                            currentCategories.joinToString(", ")
                                                        )
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }

                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("🧠 Knowledge Base (Long-term Memory)", modifier = Modifier.weight(1f))
                                    Switch(
                                        checked = vm.profileKbEnabledDraft,
                                        onCheckedChange = { vm.setProfileKbEnabled(it) }
                                    )
                                }
                            }
                        }

                        HorizontalDivider()

                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Enable Thinking", modifier = Modifier.weight(1f))
                            Switch(
                                checked = vm.profileThinkingDraft,
                                onCheckedChange = { vm.setProfileThinking(it) }
                            )
                        }

                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Enable Speculative Decoding (MTP)",
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = vm.profileMtpDraft,
                                onCheckedChange = { vm.setProfileMtp(it) }
                            )
                        }

                        HorizontalDivider()

                        var voiceDropdownOpen by remember { mutableStateOf(false) }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "Chat Voice (Text-to-Speech)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(modifier = Modifier.weight(1f)) {
                                    OutlinedButton(
                                        onClick = { voiceDropdownOpen = true },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            vm.voiceEngine.getVoiceLabel(vm.profileVoiceDraft),
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                        )
                                        Icon(Icons.Default.ChevronRight, contentDescription = null)
                                    }
                                    DropdownMenu(
                                        expanded = voiceDropdownOpen,
                                        onDismissRequest = { voiceDropdownOpen = false }
                                    ) {
                                        vm.voiceEngine.getAvailableVoices().forEach { (vId, vLabel) ->
                                            DropdownMenuItem(
                                                text = { Text(vLabel) },
                                                onClick = {
                                                    vm.setProfileVoice(vId)
                                                    voiceDropdownOpen = false
                                                    if (vId != "disabled") {
                                                        vm.previewVoice(vId)
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                                if (vm.profileVoiceDraft != "disabled") {
                                    // Always (re)start the preview; previewVoice() supersedes any in-flight playback.
                                    IconButton(onClick = { vm.previewVoice(vm.profileVoiceDraft) }) {
                                        Icon(
                                            imageVector = Icons.Default.VolumeUp,
                                            contentDescription = "Play voice preview",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    if (vm.voiceEngine.isSpeaking) {
                                        IconButton(onClick = { vm.stopSpeaking() }) {
                                            Icon(
                                                imageVector = Icons.Default.VolumeOff,
                                                contentDescription = "Stop voice preview",
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Voice Speed", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    String.format(Locale.getDefault(), "%.2fx", vm.profileVoiceSpeedDraft),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Slider(
                                value = vm.profileVoiceSpeedDraft,
                                onValueChange = { vm.setProfileVoiceSpeed(it) },
                                onValueChangeFinished = {
                                    if (vm.profileVoiceDraft != "disabled") vm.previewVoice(vm.profileVoiceDraft)
                                },
                                valueRange = 0.6f..1.4f,
                                steps = 15,
                                enabled = vm.profileVoiceDraft != "disabled"
                            )
                            Text(
                                "Speaks AI assistant responses aloud in chat using Piper neural voices or system speech.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Auto-speak Responses",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Text(
                                        "Automatically speak responses when generated (otherwise tap speaker button)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = vm.profileAutoSpeakDraft,
                                    onCheckedChange = { vm.setProfileAutoSpeak(it) },
                                    enabled = vm.profileVoiceDraft != "disabled"
                                )
                            }
                        }

                        HorizontalDivider()

                        Row(
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = { vm.cancelProfileEditor() },
                                shape = RoundedCornerShape(8.dp)
                            ) { Text("Cancel") }
                            Button(
                                onClick = { vm.saveGeneratedProfile() },
                                shape = RoundedCornerShape(8.dp)
                            ) { Text(if (vm.editingProfileId != null) "Save Changes" else "Save Profile") }
                        }
                    }

                }
            }
            if (vm.profileEditorOpen) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = { vm.cancelProfileEditor() },
                        modifier = Modifier.weight(1f)
                    ) { Text("Cancel") }
                    Button(
                        onClick = { vm.saveGeneratedProfile() },
                        modifier = Modifier.weight(1f)
                    ) { Text("Save Profile") }
                }
            }
            // SAVED PROFILES LIST
            Text(
                "Saved Profiles",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            vm.profiles.forEach { profile ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                profile.name,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )

                            if (profile.id == vm.currentProfileId) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.padding(end = 6.dp)
                                ) {
                                    Text(
                                        "Active",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }

                            // Edit Button
                            IconButton(
                                onClick = { vm.editProfile(profile) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Default.Edit,
                                    contentDescription = "Edit Profile",
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            // Delete Button
                            IconButton(
                                onClick = { vm.deleteProfile(profile.id) },
                                enabled = profile.id != "general",
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Delete Profile",
                                    tint = if (profile.id != "general") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Ctx: ${profile.contextWindowSize} | Temp: ${profile.temperature} | Kiwix: ${if (profile.kiwixEnabled) "On" else "Off"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            profile.systemPrompt,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentChatsScreen(
    vm: ChatViewModel,
    onNavigateHome: () -> Unit,
    onOpenChat: (String) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Recent Chat Logs", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateHome) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    if (vm.ready && !vm.busy) {
                        vm.newChat()
                        onOpenChat(vm.currentChatId)
                    }
                }
            ) {
                Icon(Icons.Default.Add, contentDescription = "New Chat")
            }
        }
    ) { innerPadding ->
        if (vm.chats.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.History,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.outline
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "No saved chats found",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                items(vm.chats, key = { it.id }) { chat ->
                    RecentChatRowItem(
                        chat = chat,
                        onClick = { onOpenChat(chat.id) },
                        onDelete = { vm.deleteChat(chat.id) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActiveChatScreen(
    vm: ChatViewModel,
    onOpenDrawer: () -> Unit,
    onNavigateToModelManager: () -> Unit,
    onNavigateToCreateProfile: () -> Unit = {},
    onBackToCampaign: () -> Unit = {}
) {
    val ctx = LocalContext.current
    var input by rememberSaveable { mutableStateOf("") }
    var profileMenuExpanded by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var pendingRollRequest by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingRollDifficulty by rememberSaveable { mutableStateOf<Difficulty>(Difficulty.MEDIUM) }
    var pendingRollActionContext by rememberSaveable { mutableStateOf<String>("") }
    var pendingAttack by remember { mutableStateOf<Attack?>(null) }
    var showTargetSelectionDialog by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val selectedProfile = vm.profiles.firstOrNull { it.id == vm.currentProfileId }

    val pickMedia = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            vm.setPendingAttachment(uri)
        }
    }

    // Dialog state for active parameters including MTP and Thinking
    var activeCtx by remember(selectedProfile?.id) { mutableStateOf(selectedProfile?.contextWindowSize ?: 4096) }
    var activeTemp by remember(selectedProfile?.id) { mutableStateOf(selectedProfile?.temperature ?: 0.7f) }
    var activeTopK by remember(selectedProfile?.id) { mutableStateOf(selectedProfile?.topK ?: 40) }
    var activeTopP by remember(selectedProfile?.id) { mutableStateOf(selectedProfile?.topP ?: 0.95f) }
    var activeMaxTokens by remember(selectedProfile?.id) { mutableStateOf(selectedProfile?.maxTokens ?: 1024) }
    var activeThinking by remember(selectedProfile?.id) { mutableStateOf(selectedProfile?.thinkingEnabled ?: true) }
    var activeMtp by remember(selectedProfile?.id) { mutableStateOf(selectedProfile?.mtpEnabled ?: true) }
    var activeToolsEnabled by remember(selectedProfile?.id) { mutableStateOf(selectedProfile?.toolsEnabled ?: false) }
    var activeWebSearch by remember(selectedProfile?.id) { mutableStateOf(selectedProfile?.webSearchEnabled ?: false) }
    var activeKiwix by remember(selectedProfile?.id) { mutableStateOf(selectedProfile?.kiwixEnabled ?: false) }
    var activeKiwixCategories by remember(selectedProfile?.id) { mutableStateOf(selectedProfile?.kiwixCategories ?: "") }
    var activeKb by remember(selectedProfile?.id) { mutableStateOf(selectedProfile?.kbEnabled ?: false) }
    var showSheet by remember { mutableStateOf(false) }
    LaunchedEffect(vm.currentCampaignId) { vm.watchSheet(vm.currentCampaignId) }

    LaunchedEffect(Unit) {
        if (!vm.ready && !vm.busy) {
            try {
                vm.ensureEngine()
            } catch (t: Throwable) {
                android.util.Log.e("ActiveChatScreen", "Failed to reload engine: ${t.message}")
            }
        }
    }

    LaunchedEffect(vm.messages.size, vm.messages.lastOrNull()?.text, vm.messages.lastOrNull()?.thinking, vm.busy) {
        if (vm.messages.isNotEmpty()) {
            listState.scrollToItem(vm.messages.lastIndex)
        }
    }

    if (showSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            title = { Text("Active Chat Parameters") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Adjust generation parameters for ${selectedProfile?.name ?: "Current Profile"}:", style = MaterialTheme.typography.bodySmall)

                    // Context Window
                    Column {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Context Window Size")
                            Text("$activeCtx", fontWeight = FontWeight.Bold)
                        }
                        Slider(value = activeCtx.toFloat(), onValueChange = { activeCtx = it.toInt() }, valueRange = 1024f..16384f, steps = 10)
                    }

                    // Temperature
                    Column {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Temperature")
                            Text(String.format(Locale.getDefault(), "%.2f", activeTemp), fontWeight = FontWeight.Bold)
                        }
                        Slider(value = activeTemp, onValueChange = { activeTemp = it }, valueRange = 0.0f..2.0f)
                    }

                    // Top K
                    Column {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Top K")
                            Text("$activeTopK", fontWeight = FontWeight.Bold)
                        }
                        Slider(value = activeTopK.toFloat(), onValueChange = { activeTopK = it.toInt() }, valueRange = 1f..100f)
                    }

                    // Top P
                    Column {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Top P")
                            Text(String.format(Locale.getDefault(), "%.2f", activeTopP), fontWeight = FontWeight.Bold)
                        }
                        Slider(value = activeTopP, onValueChange = { activeTopP = it }, valueRange = 0.0f..1.0f)
                    }

                    // Max Tokens
                    Column {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Max Tokens")
                            Text("$activeMaxTokens", fontWeight = FontWeight.Bold)
                        }
                        Slider(value = activeMaxTokens.toFloat(), onValueChange = { activeMaxTokens = it.toInt() }, valueRange = 256f..4096f)
                    }

                    HorizontalDivider()

                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Enable Thinking", modifier = Modifier.weight(1f))
                        Switch(
                            checked = activeThinking,
                            onCheckedChange = { activeThinking = it }
                        )
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Enable MTP Decoding", modifier = Modifier.weight(1f))
                        Switch(
                            checked = activeMtp,
                            onCheckedChange = { activeMtp = it }
                        )
                    }

                    HorizontalDivider()

                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Enable Tools (Master Toggle)", modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold)
                        Switch(
                            checked = activeToolsEnabled,
                            onCheckedChange = { activeToolsEnabled = it }
                        )
                    }

                    AnimatedVisibility(visible = activeToolsEnabled) {
                        Column(
                            modifier = Modifier.padding(start = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("🌐 Web Search", modifier = Modifier.weight(1f))
                                Switch(
                                    checked = activeWebSearch,
                                    onCheckedChange = { activeWebSearch = it }
                                )
                            }

                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("📚 Kiwix Offline Search", modifier = Modifier.weight(1f))
                                Switch(
                                    checked = activeKiwix,
                                    onCheckedChange = { enabled ->
                                        activeKiwix = enabled
                                        if (enabled && activeKiwixCategories.isBlank()) {
                                            activeKiwixCategories = "General"
                                        }
                                    }
                                )
                            }

                            val sheetCtx = androidx.compose.ui.platform.LocalContext.current
                            var hasSheetCalPerm by remember {
                                mutableStateOf(
                                    androidx.core.content.ContextCompat.checkSelfPermission(sheetCtx, android.Manifest.permission.READ_CALENDAR) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
                                    androidx.core.content.ContextCompat.checkSelfPermission(sheetCtx, android.Manifest.permission.WRITE_CALENDAR) == android.content.pm.PackageManager.PERMISSION_GRANTED
                                )
                            }
                            val sheetCalLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                                contract = androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
                            ) {
                                hasSheetCalPerm = androidx.core.content.ContextCompat.checkSelfPermission(sheetCtx, android.Manifest.permission.READ_CALENDAR) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
                                    androidx.core.content.ContextCompat.checkSelfPermission(sheetCtx, android.Manifest.permission.WRITE_CALENDAR) == android.content.pm.PackageManager.PERMISSION_GRANTED
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("📅 Calendar Access", modifier = Modifier.weight(1f))
                                Switch(
                                    checked = hasSheetCalPerm,
                                    onCheckedChange = { want ->
                                        if (want) {
                                            sheetCalLauncher.launch(arrayOf(android.Manifest.permission.READ_CALENDAR, android.Manifest.permission.WRITE_CALENDAR))
                                        }
                                    }
                                )
                            }

                            if (activeKiwix) {
                                Column(
                                    modifier = Modifier.padding(start = 32.dp, top = 4.dp, bottom = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        "Select Knowledge Categories",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold
                                    )

                                    val currentCategories = activeKiwixCategories
                                        .split(",")
                                        .map { it.trim() }
                                        .filter { it.isNotBlank() }
                                        .toMutableSet()

                                    val availableCategories = vm.kiwixCategories.map { it.name }.ifEmpty { listOf("General", "Shop", "Medical") }

                                    availableCategories.forEach { category ->
                                        val isChecked = currentCategories.contains(category)
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                category,
                                                modifier = Modifier.weight(1f),
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                            Switch(
                                                checked = isChecked,
                                                onCheckedChange = { checked ->
                                                    if (checked) {
                                                        currentCategories.add(category)
                                                    } else {
                                                        currentCategories.remove(category)
                                                    }
                                                    activeKiwixCategories = currentCategories.joinToString(", ")
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("🧠 Knowledge Base (Long-term Memory)", modifier = Modifier.weight(1f))
                                Switch(
                                    checked = activeKb,
                                    onCheckedChange = { activeKb = it }
                                )
                            }
                        }
                    }

                    if (vm.currentProfileId == DM_PROFILE_ID || vm.currentCampaignId != null) {
                        HorizontalDivider()
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Show DM options as buttons", modifier = Modifier.weight(1f))
                            Switch(
                                checked = vm.showDndOptions,
                                onCheckedChange = { vm.updateShowDndOptions(it) }
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Show DCs on roll cards", modifier = Modifier.weight(1f))
                            Switch(
                                checked = DndConfig.SHOW_DC,
                                onCheckedChange = { DndConfig.SHOW_DC = it }
                            )
                        }
                    }

                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSettingsDialog = false
                        vm.updateActiveProfileParameters(
                            activeTemp,
                            activeTopK,
                            activeTopP,
                            activeMaxTokens,
                            activeCtx,
                            activeThinking,
                            activeMtp,
                            activeToolsEnabled,
                            activeWebSearch,
                            activeKiwix,
                            activeKiwixCategories,
                            activeKb
                        )
                    }
                ) {
                    Text("Apply & Restart")
                }
            },
            dismissButton = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = {
                            val logFile = DndLogger.getLogFile()
                            val logText = logFile?.takeIf { it.exists() }?.readText()?.takeLast(50000)
                            if (!logText.isNullOrBlank()) {
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, logText)
                                }
                                ctx.startActivity(Intent.createChooser(shareIntent, "Share Debug Log"))
                            }
                        }
                    ) {
                        Text("Share Log")
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { showSettingsDialog = false }) {
                        Text("Cancel")
                    }
                }
            }
        )
    }

    val isCampaignChat = (vm.currentCampaignId != null)
    val isDndMode = (vm.currentCampaignId != null || vm.currentProfileId == DM_PROFILE_ID)
    val liveSheet = vm.sheet

    val isAtBottom by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val totalItems = layoutInfo.totalItemsCount
            if (totalItems == 0) true
            else {
                val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= totalItems - 2
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (isCampaignChat) {
                        val campaignName = vm.campaigns.firstOrNull { it.id == vm.currentCampaignId }?.name ?: "Campaign"
                        Text(
                            campaignName,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Box {
                            TextButton(
                                onClick = { profileMenuExpanded = true },
                                enabled = vm.ready && !vm.busy
                            ) {
                                Text(
                                    "Profile: ${selectedProfile?.name ?: "General"}",
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            DropdownMenu(
                                expanded = profileMenuExpanded,
                                onDismissRequest = { profileMenuExpanded = false }
                            ) {
                                vm.profiles.forEach { profile ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                profile.name,
                                                fontWeight = if (profile.id == vm.currentProfileId) FontWeight.Bold else FontWeight.Normal
                                            )
                                        },
                                        onClick = {
                                            profileMenuExpanded = false
                                            vm.switchProfile(profile.id)
                                        }
                                    )
                                }
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("(create/Manage profiles)", fontWeight = FontWeight.Medium) },
                                    onClick = {
                                        profileMenuExpanded = false
                                        onNavigateToCreateProfile()
                                    }
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    if (isCampaignChat) {
                        IconButton(onClick = onBackToCampaign) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    } else {
                        IconButton(onClick = onOpenDrawer) {
                            Icon(Icons.Default.Menu, contentDescription = "Menu")
                        }
                    }
                },
                actions = {
                    if (!isCampaignChat) {
                        IconButton(
                            onClick = { vm.newChat(inCampaign = vm.currentCampaignId != null) },
                            enabled = vm.ready && !vm.busy
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "New Chat")
                        }
                        IconButton(onClick = onNavigateToModelManager) {
                            Icon(Icons.Default.Storage, contentDescription = "Model Manager")
                        }
                    }
                    IconButton(onClick = { showSettingsDialog = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Parameters")
                    }
                }
            )
        }
    )

    { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            // Status bar (only for non-campaign chat)
            if (!isCampaignChat && (!vm.ready || vm.busy)) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    shape = RoundedCornerShape(0.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = if (vm.busy && !vm.status.startsWith("Summarizing")) "Thinking..." else vm.status,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            // 1. Sticky Header (D&D Mode) - AbilityStrip removed for campaign chat cleanliness
            if (isDndMode && liveSheet != null) {
                PlayerStickyHeader(sheet = liveSheet, onExpandClick = { showSheet = true })
                Spacer(Modifier.height(4.dp))
            } else if (isDndMode) {
                TextButton(onClick = { vm.createBlankSheet(); showSheet = true }) { Text("+ Add a character sheet") }
            }

            // Message List
            LazyColumn(
                modifier = Modifier.weight(1f),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "combat-card") {
                    if (isDndMode && vm.combatState.active) {
                        CombatTurnPanel(vm = vm)
                    }
                }

                items(vm.messages) { m ->
                    val isDndDm = (!m.fromUser && isDndMode)
                    val parsedReply = remember(m.text) { DmReplyParser.parse(m.text) }
                    val isRollResult = remember(m.text) { m.text.contains("[ROLL]") && m.fromUser }
                    val displayText = if (isDndDm) parsedReply.narration else (if (m.text.isEmpty() && !m.fromUser) "..." else m.text)

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = if (m.fromUser) Alignment.End else Alignment.Start
                    ) {
                        if (isRollResult) {
                            val userActionText = remember(m.text) { m.text.substringBefore("[ROLL]").trim() }
                            val rollPartText = remember(m.text) { "[ROLL]" + m.text.substringAfter("[ROLL]") }

                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (userActionText.isNotBlank()) {
                                    SelectionContainer {
                                        Surface(
                                            modifier = Modifier.widthIn(max = 320.dp),
                                            shape = RoundedCornerShape(12.dp),
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                                            color = MaterialTheme.colorScheme.surfaceVariant
                                        ) {
                                            Text(
                                                text = userActionText,
                                                style = MaterialTheme.typography.bodyMedium,
                                                modifier = Modifier.padding(12.dp)
                                            )
                                        }
                                    }
                                }
                                RollCardView(cardText = rollPartText, showDc = DndConfig.SHOW_DC)
                            }
                        } else {
                            Column(
                                modifier = Modifier.widthIn(max = 320.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                horizontalAlignment = if (m.fromUser) Alignment.End else Alignment.Start
                            ) {
                                if (!m.fromUser && m.thinking.isNotBlank()) {
                                    ThinkingBlock(m.thinking, streaming = vm.busy && m.text.isEmpty())
                                }

                                if (displayText.isNotBlank() || m.imagePath.isNotBlank() || (m.stats.isNotBlank() && !m.stats.contains("Scribe:"))) {
                                    SelectionContainer {
                                        Surface(
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(0.dp),
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                                            color = if (m.fromUser) {
                                                MaterialTheme.colorScheme.surfaceVariant
                                            } else {
                                                MaterialTheme.colorScheme.surface
                                            }
                                        ) {
                                            Column(modifier = Modifier.padding(12.dp)) {
                                                if (displayText.isNotBlank()) {
                                                    Text(
                                                        text = displayText,
                                                        style = MaterialTheme.typography.bodyMedium
                                                    )
                                                }
                                                if (m.imagePath.isNotBlank()) {
                                                    val imgFile = remember(m.imagePath) { File(m.imagePath) }
                                                    if (imgFile.exists()) {
                                                        Spacer(Modifier.height(8.dp))
                                                        AsyncImage(
                                                            model = imgFile,
                                                            contentDescription = "Generated Scene",
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .heightIn(max = 280.dp)
                                                                .clip(RoundedCornerShape(0.dp)),
                                                            contentScale = ContentScale.FillWidth
                                                        )
                                                    }
                                                }
                                                if (m.stats.isNotBlank() && !m.stats.contains("Scribe:")) {
                                                    Spacer(Modifier.height(4.dp))
                                                    Text(
                                                        m.stats,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.outline
                                                    )
                                                }

                                                if (!m.fromUser && displayText.isNotBlank()) {
                                                    val cleanMsg = vm.voiceEngine.cleanTextForSpeech(displayText)
                                                    val isThisSpeaking = vm.voiceEngine.isSpeaking && vm.voiceEngine.currentlySpeakingText == cleanMsg
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.End
                                                    ) {
                                                        IconButton(
                                                            onClick = {
                                                                if (isThisSpeaking) {
                                                                    vm.stopSpeaking()
                                                                } else {
                                                                    vm.speakMessage(displayText)
                                                                }
                                                            },
                                                            modifier = Modifier.size(24.dp)
                                                        ) {
                                                            Icon(
                                                                imageVector = if (isThisSpeaking) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                                                                contentDescription = if (isThisSpeaking) "Stop speaking" else "Read aloud",
                                                                tint = if (isThisSpeaking) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                                                modifier = Modifier.size(16.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (!m.fromUser) {
                            val encounterTags = remember(m.text) { CombatEngine.parseEncounterTag(m.text) }
                            val isCombatEnd = remember(m.text) { CombatEngine.parseCombatEndTag(m.text) }
                            val hasScribeUpdate = remember(m.stats) { m.stats.contains("Scribe:") }

                            Column(
                                modifier = Modifier
                                    .widthIn(max = 320.dp)
                                    .padding(top = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (parsedReply.encounter != null) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
                                    ) {
                                        Text(
                                            text = "⚔️ Encounter: ${parsedReply.encounter}",
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                } else if (encounterTags.isNotEmpty()) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
                                    ) {
                                        Text(
                                            text = "⚔️ Encounter: " + encounterTags.joinToString(", ") { "${it.first} x${it.second}" },
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                } else if (parsedReply.combatEnd || isCombatEnd) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                                    ) {
                                        Text(
                                            text = "🕊️ Combat Ended",
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }

                                if (hasScribeUpdate) {
                                    AssistChip(
                                        onClick = { },
                                        label = { Text("📝 Notes updated") },
                                        colors = AssistChipDefaults.assistChipColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                                        )
                                    )
                                }
                            }
                        }
                    }

                }

                item(key = "campaign-loading-indicator") {
                    if (isCampaignChat && vm.busy) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "The DM is weaving the story...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            var showCustomActionDialog by remember { mutableStateOf(false) }
            var customActionInitialText by remember { mutableStateOf("") }

            if (showCustomActionDialog) {
                CustomActionDialog(
                    sheet = vm.sheet,
                    initialText = customActionInitialText,
                    onDismiss = {
                        showCustomActionDialog = false
                        customActionInitialText = ""
                    },
                    onSend = { actionText, selectedSkill ->
                        showCustomActionDialog = false
                        customActionInitialText = ""
                        if (vm.ready && !vm.busy) {
                            if (selectedSkill != null) {
                                vm.performRoll(
                                    rollRequest = selectedSkill,
                                    mode = RollMode.NORMAL,
                                    difficulty = Difficulty.MEDIUM,
                                    actionContext = actionText
                                )
                            } else {
                                vm.send(actionText)
                            }
                        }
                    }
                )
            }

            // 1.5. DM Story Proposal Card (at most one pending proposal per turn)
            if (isDndMode && vm.currentCampaignId != null) {
                val pendingProposals by remember(vm.currentCampaignId) {
                    vm.storyDao.observePendingProposals(vm.currentCampaignId!!)
                }.collectAsState(initial = emptyList())
                val proposalToShow = pendingProposals.firstOrNull()
                if (proposalToShow != null) {
                    StoryProposalCard(
                        proposal = proposalToShow,
                        onAccept = { vm.acceptStoryProposal(proposalToShow.id) },
                        onReject = { vm.rejectStoryProposal(proposalToShow.id) }
                    )
                }
            }

            // 2. Action Dock (D&D Mode)
            if (isDndMode) {
                val latestMsgText = vm.messages.lastOrNull()?.text.orEmpty()
                val parsedReply = remember(latestMsgText) { DmReplyParser.parse(latestMsgText) }

                DndActionDock(
                    vm = vm,
                    parsedReply = parsedReply,
                    pendingRollRequest = pendingRollRequest,
                    pendingRollDifficulty = pendingRollDifficulty,
                    showButtons = vm.showDndOptions,
                    forceCollapsed = (!isAtBottom || vm.busy),
                    onSelectOption = { option ->
                        if (vm.ready && !vm.busy) {
                            if (vm.combatState.active) {
                                val livingEnemies = vm.combatState.enemies.filter { !it.isDown }
                                val chosenAttack = vm.sheet?.attacks?.firstOrNull { option.text.contains(it.name, ignoreCase = true) }
                                    ?: Attack("Attack", 3, "1d6+1")

                                if (livingEnemies.size > 1) {
                                    pendingAttack = chosenAttack
                                    showTargetSelectionDialog = true
                                } else if (livingEnemies.size == 1) {
                                    val targetId = livingEnemies.first().id
                                    vm.performCombatTurn(chosenAttack, targetId, RollMode.NORMAL)
                                }
                            } else if (option.skill != null) {
                                vm.performRoll(
                                    rollRequest = option.skill,
                                    mode = RollMode.NORMAL,
                                    difficulty = option.difficulty ?: Difficulty.MEDIUM,
                                    actionContext = option.text
                                )
                            } else {
                                vm.send(option.text)
                            }
                        }
                    },
                    onEditOption = { option ->
                        customActionInitialText = option.text
                        showCustomActionDialog = true
                    },
                    onSelectQuickRoll = { skillName ->
                        if (vm.ready && !vm.busy) {
                            pendingRollRequest = skillName
                            pendingRollDifficulty = Difficulty.MEDIUM
                            pendingRollActionContext = ""
                        }
                    },
                    onSelectRollChip = { skill, difficulty ->
                        if (vm.ready && !vm.busy) {
                            pendingRollRequest = skill
                            pendingRollDifficulty = difficulty
                            pendingRollActionContext = parsedReply.narration
                        }
                    },
                    onSomethingElse = {
                        customActionInitialText = ""
                        showCustomActionDialog = true
                    },
                    enabled = vm.ready && !vm.busy
                )
            }

            // Input Bar
            val shouldShowInputBar = !isDndMode ||
                    !vm.showDndOptions ||
                    input.isNotBlank() ||
                    !vm.pendingAttachmentPath.isNullOrBlank() ||
                    vm.busy

            if (shouldShowInputBar) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    val pendingPath = vm.pendingAttachmentPath
                    if (!pendingPath.isNullOrBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                AsyncImage(
                                    model = File(pendingPath),
                                    contentDescription = "Attachment preview",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                IconButton(
                                    onClick = { vm.clearPendingAttachment() },
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(24.dp)
                                        .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Remove attachment",
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                pickMedia.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            enabled = vm.ready && !vm.busy,
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Image,
                                contentDescription = "Attach photo",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        Spacer(Modifier.width(8.dp))

                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(focusRequester),
                            enabled = vm.ready && !vm.busy,
                            placeholder = { Text(if (vm.voiceEngine.isListening) "Listening... Speak now" else "Type a message...") },
                            shape = RoundedCornerShape(24.dp)
                        )

                        Spacer(Modifier.width(8.dp))

                        val recordAudioLauncher = rememberLauncherForActivityResult(
                            contract = ActivityResultContracts.RequestPermission()
                        ) { isGranted ->
                            if (isGranted) {
                                vm.voiceEngine.startListening(
                                    onResult = { spokenText ->
                                        input = if (input.isBlank()) spokenText else "$input $spokenText"
                                    },
                                    onError = { err ->
                                        vm.status = err
                                    }
                                )
                            } else {
                                vm.status = "Microphone permission required for voice dictation"
                            }
                        }

                        IconButton(
                            onClick = {
                                if (vm.voiceEngine.isListening) {
                                    vm.voiceEngine.stopListening()
                                } else {
                                    recordAudioLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(
                                    if (vm.voiceEngine.isListening) MaterialTheme.colorScheme.errorContainer
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                        ) {
                            Icon(
                                imageVector = if (vm.voiceEngine.isListening) Icons.Default.MicOff else Icons.Default.Mic,
                                contentDescription = "Voice Dictation",
                                tint = if (vm.voiceEngine.isListening) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        Spacer(Modifier.width(8.dp))

                        if (vm.busy) {
                            FloatingActionButton(
                                onClick = { vm.stopGeneration() },
                                modifier = Modifier.size(50.dp),
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Stop",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        } else {
                            FloatingActionButton(
                                onClick = {
                                    if (input.isNotBlank() || !vm.pendingAttachmentPath.isNullOrBlank()) {
                                        vm.send(input)
                                        input = ""
                                    }
                                },
                                modifier = Modifier.size(50.dp),
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "Send",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                    }
                }
            }
        }
    }
    val panelSheet = vm.sheet
    if (showSheet && panelSheet != null) {
        CharacterSheetPanel(
            vm = vm,
            sheet = panelSheet,
            onDismiss = { showSheet = false },
            onShortRest = { count -> vm.takeShortRest(count) },
            onLongRest = { vm.takeLongRest() }
        )
    }

    if (pendingRollRequest != null) {
        DndRollDialog(
            pendingRollRequest = pendingRollRequest,
            onDismiss = {
                pendingRollRequest = null
                pendingRollActionContext = ""
            },
            onRoll = { mode ->
                pendingRollRequest?.let { req ->
                    vm.performRoll(
                        rollRequest = req,
                        mode = mode,
                        difficulty = pendingRollDifficulty,
                        actionContext = pendingRollActionContext
                    )
                }
                pendingRollRequest = null
                pendingRollActionContext = ""
            }
        )
    }

    if (showTargetSelectionDialog && pendingAttack != null) {
        SelectTargetDialog(
            enemies = vm.combatState.enemies,
            onDismiss = {
                showTargetSelectionDialog = false
                pendingAttack = null
            },
            onSelectTarget = { targetId ->
                val atk = pendingAttack!!
                showTargetSelectionDialog = false
                pendingAttack = null
                vm.performCombatTurn(atk, targetId, RollMode.NORMAL)
            }
        )
    }
}




fun formatTimestamp(timestamp: Long): String {
    val diff = System.currentTimeMillis() - timestamp
    val seconds = diff / 1000
    val minutes = seconds / 60
    val hours = minutes / 60
    val days = hours / 24

    return when {
        seconds < 60 -> "Just now"
        minutes < 60 -> "${minutes}m ago"
        hours < 24 -> "${hours}h ago"
        days < 7 -> "${days}d ago"
        else -> SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(timestamp))
    }
}

@Composable
fun ThinkingBlock(thinking: String, streaming: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (streaming) "Thinking..." else "Thought process",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Hide thinking" else "Show thinking",
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(18.dp)
                )
            }
            AnimatedVisibility(visible = expanded) {
                SelectionContainer {
                    Text(
                        thinking.trim(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 8.dp)
                    )
                }
            }
        }
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KbScreen(
    vm: ChatViewModel,
    title: String,
    onNavigateHome: () -> Unit
) {
    var editing by remember { mutableStateOf<KbEntryEntity?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<KbEntryEntity?>(null) }
    var showSpoilers by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateHome) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showSpoilers = !showSpoilers }) {
                        Icon(
                            if (showSpoilers) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                            contentDescription = "Show or hide DM-only lines"
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { creating = true }) {
                Icon(Icons.Default.Add, contentDescription = "Add note")
            }
        }
    ) { innerPadding ->
        if (vm.kbEntries.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.Psychology,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.outline
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "No notes yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.outline
                    )
                    Text(
                        "Tap + to add one.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
        } else {
            val grouped = vm.kbEntries.groupBy { it.topic }.toSortedMap()
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(top = 12.dp, bottom = 88.dp)
            ) {
                grouped.forEach { (topic, entries) ->
                    item(key = "topic-$topic") {
                        Text(
                            topic,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    items(entries, key = { it.id }) { entry ->
                        Card(
                            onClick = { editing = entry },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            entry.title,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (entry.pinned) {
                                            Spacer(Modifier.width(8.dp))
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.primaryContainer
                                            ) {
                                                Text(
                                                    "Pinned",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        NoteFormat.preview(entry.content, showSpoilers),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        "Updated ${formatTimestamp(entry.updatedAt)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.outline
                                    )
                                }
                                IconButton(onClick = { deleting = entry }) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Delete note",
                                        tint = MaterialTheme.colorScheme.outline,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                }
            }
        }
    }

    if (creating || editing != null) {
        val entry = editing
        key(entry?.id ?: "new") {
            KbEntryDialog(
                entry = entry,
                relations = vm.activeRelations,
                onDeleteRelation = { vm.deleteRelation(it) },
                onDismiss = {
                    creating = false
                    editing = null
                },
                onSave = { topic, title, content, pinned ->
                    vm.saveKbEntry(entry?.id, topic, title, content, pinned)
                    creating = false
                    editing = null
                }
            )
        }
    }

    deleting?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this note?") },
            text = { Text("\"${entry.title}\" will be removed from the knowledge base.") },
            confirmButton = {
                Button(
                    onClick = {
                        vm.deleteKbEntry(entry.id)
                        deleting = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun KbEntryDialog(
    entry: KbEntryEntity?,
    relations: List<RelationEntity> = emptyList(),
    onDeleteRelation: (String) -> Unit = {},
    onDismiss: () -> Unit,
    onSave: (topic: String, title: String, content: String, pinned: Boolean) -> Unit
) {
    var topic by rememberSaveable { mutableStateOf(entry?.topic ?: "") }
    var title by rememberSaveable { mutableStateOf(entry?.title ?: "") }
    var content by rememberSaveable { mutableStateOf(entry?.content ?: "") }
    var pinned by remember { mutableStateOf(entry?.pinned ?: false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (entry == null) "New note" else "Edit note") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = topic,
                    onValueChange = { topic = it },
                    label = { Text("Topic (e.g. Preferences, Project: Woodshed)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("Note") },
                    minLines = 4,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Pin to every chat")
                        Text(
                            "Pinned notes will be loaded automatically. Keep them short.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                    Switch(checked = pinned, onCheckedChange = { pinned = it })
                }

                if (entry != null) {
                    val touching = relations.filter { r ->
                        r.fromName.equals(entry.title, ignoreCase = true) || r.toName.equals(entry.title, ignoreCase = true)
                    }
                    if (touching.isNotEmpty()) {
                        HorizontalDivider()
                        Text(
                            "Connections",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        touching.forEach { r ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                val relDisplay = r.rel.replace('_', ' ')
                                val secretTag = if (r.secret) " (secret)" else ""
                                Text(
                                    "${r.fromName} — $relDisplay → ${r.toName}$secretTag",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { onDeleteRelation(r.id) },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Delete relation",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(topic, title, content, pinned) },
                enabled = title.isNotBlank() && content.isNotBlank()
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
@Composable
fun KbProposalDialog(vm: ChatViewModel) {
    vm.pendingKbProposal?.let { proposal ->
        var topic by remember(proposal) { mutableStateOf(proposal.topic) }
        var title by remember(proposal) { mutableStateOf(proposal.title) }
        var content by remember(proposal) { mutableStateOf(proposal.content) }

        AlertDialog(
            onDismissRequest = { },
            title = {
                Text(if (proposal.isEdit) "Update this note?" else "Save to knowledge base?")
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (proposal.isEdit && proposal.oldContent != null) {
                        Text(
                            "Current note:",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            proposal.oldContent,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                        Text(
                            "Proposed change:",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    OutlinedTextField(
                        value = topic,
                        onValueChange = { topic = it },
                        label = { Text("Topic") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = content,
                        onValueChange = { content = it },
                        label = { Text("Note") },
                        minLines = 3,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.resolveKbProposal(KbDecision(true, topic, title, content))
                    },
                    enabled = title.isNotBlank() && content.isNotBlank()
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        vm.resolveKbProposal(KbDecision(false, "", "", ""))
                    }
                ) { Text("Don't save") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DndListScreen(
    vm: ChatViewModel,
    onNavigateHome: () -> Unit,
    onOpenCampaign: (String) -> Unit,
    onBuild: () -> Unit, onOpenBuild: (String) -> Unit
) {
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<CampaignEntity?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("D&D", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateHome) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { creating = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Blank campaign")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            HomeBigButton(
                text = "CREATE A CAMPAIGN",
                onClick = onBuild
            )

            Text(
                "Campaigns",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 8.dp)
            )

            if (vm.campaigns.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(0.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "No campaigns yet. Tap 'Create a campaign' above to start one.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            } else {
                vm.campaigns.forEach { campaign ->
                    Card(
                        onClick = {
                            if (campaign.buildIncomplete()) onOpenBuild(campaign.id) else onOpenCampaign(campaign.id)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(0.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    campaign.name,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (campaign.buildIncomplete()) {
                                    Text(
                                        "Build unfinished. Tap to resume.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                if (campaign.premise.isNotBlank()) {
                                    Text(
                                        campaign.premise,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    "Updated ${formatTimestamp(campaign.updatedAt)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }
                            IconButton(onClick = { deleting = campaign }) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Delete campaign",
                                    tint = MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                }
            }
        }
    }

    if (creating) {
        CampaignDialog(
            campaign = null,
            onDismiss = { creating = false },
            onSave = { name, premise ->
                vm.saveCampaign(null, name, premise)
                creating = false
            }
        )
    }

    deleting?.let { campaign ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this campaign?") },
            text = {
                Text("\"${campaign.name}\" and all of its notes, sessions and messages will be permanently deleted.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.deleteCampaign(campaign.id)
                        deleting = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    ),
                    shape = RoundedCornerShape(0.dp)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DndCampaignScreen(
    vm: ChatViewModel,
    onBack: () -> Unit,
    onOpenNotes: (String) -> Unit,
    onStartSession: () -> Unit,
    onOpenSession: (String) -> Unit
) {
    val campaign = vm.campaigns.firstOrNull { it.id == vm.selectedCampaignId }
    var editing by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        campaign?.name ?: "Campaign",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (campaign != null) {
                        IconButton(onClick = { editing = true }) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit campaign")
                        }
                    }

                }
            )
        }
    ) { innerPadding ->
        if (campaign == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Text("Campaign not found.", color = MaterialTheme.colorScheme.outline)
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (campaign.premise.isNotBlank()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Text(
                            campaign.premise,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }

                ActionCard(
                    title = "Play",
                    subtitle = if (vm.campaignChats.any { it.profileId == DM_PROFILE_ID }) "Resume your adventure" else "Start the adventure",
                    icon = Icons.Default.PlayArrow,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    onClick = {
                        if (vm.ready && !vm.busy) {
                            val existingPlaySession = vm.campaignChats.firstOrNull { it.profileId == DM_PROFILE_ID }
                            if (existingPlaySession != null) {
                                vm.openChat(existingPlaySession.id)
                                onOpenSession(existingPlaySession.id)
                            } else {
                                vm.startCampaignSession(campaign.id, DM_PROFILE_ID)
                                onStartSession()
                            }
                        }
                    }
                )

                ActionCard(
                    title = "DM Helper",
                    subtitle = "You run the game and Gemma assists",
                    icon = Icons.Default.Chat,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    onClick = {
                        if (vm.ready && !vm.busy) {
                            vm.startCampaignSession(campaign.id, HELPER_PROFILE_ID)
                            onStartSession()
                        }
                    }
                )

                ActionCard(
                    title = "Campaign Notes",
                    subtitle = "World, NPCs, locations, and the story so far",
                    icon = Icons.Default.Book,
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    onClick = { onOpenNotes(campaign.id) }
                )

                val helperChats = vm.campaignChats.filter { it.profileId == HELPER_PROFILE_ID }
                if (helperChats.isNotEmpty()) {
                    Text(
                        "DM Helper Sessions",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    helperChats.forEach { chat ->
                        RecentChatRowItem(
                            chat = chat,
                            onClick = { onOpenSession(chat.id) },
                            onDelete = { vm.deleteChat(chat.id) }
                        )
                    }
                }
            }
        }
    }

    if (editing && campaign != null) {
        CampaignDialog(
            campaign = campaign,
            onDismiss = { editing = false },
            onSave = { name, premise ->
                vm.saveCampaign(campaign.id, name, premise)
                editing = false
            }
        )
    }
}

@Composable
fun CampaignDialog(
    campaign: CampaignEntity?,
    onDismiss: () -> Unit,
    onSave: (name: String, premise: String) -> Unit
) {
    var name by rememberSaveable { mutableStateOf(campaign?.name ?: "") }
    var premise by rememberSaveable { mutableStateOf(campaign?.premise ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (campaign == null) "New campaign" else "Edit campaign") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Campaign name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = premise,
                    onValueChange = { premise = it },
                    label = { Text("Premise (genre, tone, the basic idea)") },
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, premise) },
                enabled = name.isNotBlank()
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DndBuilderScreen(
    vm: ChatViewModel,
    onBack: () -> Unit,
    onStarted: () -> Unit
) {
    var name by rememberSaveable { mutableStateOf("") }
    var idea by rememberSaveable { mutableStateOf("") }
    var genres by remember { mutableStateOf(setOf<String>()) }
    var length by remember { mutableStateOf("Short arc") }
    var ownCharacter by remember { mutableStateOf(false) }
    var charName by rememberSaveable { mutableStateOf("") }
    var charRace by rememberSaveable { mutableStateOf("") }
    var charClass by rememberSaveable { mutableStateOf("") }
    var charHp by rememberSaveable { mutableStateOf("") }
    var charNotes by rememberSaveable { mutableStateOf("") }

    val allGenres = listOf(
        "High fantasy", "Dark fantasy", "Murder mystery", "Cyberpunk", "Space opera",
        "Western", "Horror", "Political intrigue", "Post-apocalyptic", "Pirates"
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Build a Campaign", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                "Describe the game you want, as little or as much as you like. Gemma will build the world, factions, places, NPCs, " +
                        "a story with secrets and clues, and your character. It takes a while, so plan on 10 to 20 minutes.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Campaign name (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = idea,
                onValueChange = { idea = it },
                label = { Text("Your idea (leave empty to be surprised)") },
                minLines = 5,
                maxLines = 12,
                modifier = Modifier.fillMaxWidth()
            )

            Text("Genre hints (optional)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                allGenres.forEach { g ->
                    FilterChip(
                        selected = g in genres,
                        onClick = { genres = if (g in genres) genres - g else genres + g },
                        label = { Text(g) }
                    )
                }
            }

            Text("Length", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("One-shot", "Short arc", "Long campaign").forEach { l ->
                    FilterChip(
                        selected = length == l,
                        onClick = { length = l },
                        label = { Text(l) }
                    )
                }
            }

            HorizontalDivider()

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("I'll create my character", fontWeight = FontWeight.Bold)
                    Text(
                        if (ownCharacter) "Fill in what you want. Anything you leave blank, Gemma chooses."
                        else "Off: Gemma creates a character that fits the story.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = ownCharacter, onCheckedChange = { ownCharacter = it })
            }

            if (ownCharacter) {
                OutlinedTextField(
                    value = charName,
                    onValueChange = { charName = it },
                    label = { Text("Character name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = charRace,
                        onValueChange = { charRace = it },
                        label = { Text("Race") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = charClass,
                        onValueChange = { charClass = it },
                        label = { Text("Class") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = charHp,
                    onValueChange = { charHp = it },
                    label = { Text("HP") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = charNotes,
                    onValueChange = { charNotes = it },
                    label = { Text("Anything else about them (optional)") },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Button(
                onClick = {
                    vm.startCampaignBuild(
                        BuildInput(
                            name = name.trim(),
                            idea = idea.trim(),
                            genres = genres.toList(),
                            length = length,
                            ownCharacter = ownCharacter,
                            charName = charName.trim(),
                            charRace = charRace.trim(),
                            charClass = charClass.trim(),
                            charHp = charHp.trim(),
                            charNotes = charNotes.trim()
                        )
                    )
                    onStarted()
                },
                enabled = vm.ready && !vm.busy && !vm.buildRunning,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Build campaign")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DndBuildProgressScreen(
    vm: ChatViewModel,
    onBack: () -> Unit,
    onStartPlaying: () -> Unit,
    onOpenNotes: (String) -> Unit
) {
    val view = LocalView.current
    DisposableEffect(vm.buildRunning) {
        view.keepScreenOn = vm.buildRunning
        onDispose { view.keepScreenOn = false }
    }
    val id = vm.buildCampaignId
    val campaign = vm.campaigns.firstOrNull { it.id == id }

    val funnyMessages = remember {
        listOf(
            "hiding bad guys in the bushes...",
            "planting magical trees...",
            "calculating fall damage...",
            "brewing dubious healing potions...",
            "summoning mimic chests...",
            "generating sarcastic bards...",
            "arguing over rules with gemma...",
            "dusting off ancient dungeon scrolls...",
            "rolling initiative for random tavern patrons...",
            "checking trap tripwires...",
            "honing dragon scales..."
        )
    }
    var funnyIndex by remember { mutableStateOf(0) }
    LaunchedEffect(vm.buildRunning) {
        while (vm.buildRunning) {
            kotlinx.coroutines.delay(2400)
            funnyIndex = (funnyIndex + 1) % funnyMessages.size
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        campaign?.name ?: "Building campaign",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                when {
                    vm.buildRunning -> "Building. Keep the app open and the screen on; progress is saved after every step."
                    vm.buildFinished -> "Your campaign is ready."
                    else -> "The build is not finished."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (vm.buildRunning) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(0.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = funnyMessages[funnyIndex],
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            vm.buildSteps.forEach { step ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                        when (step.state) {
                            1 -> CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            2 -> Text("✓", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            3 -> Text("✗", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                            else -> Text("○", color = MaterialTheme.colorScheme.outline)
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        step.label,
                        fontWeight = if (step.state == 1) FontWeight.Bold else FontWeight.Normal,
                        color = if (step.state == 0) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            if (vm.buildRunning && vm.buildLive.isNotBlank()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Gemma is writing...", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        Text(
                            vm.buildLive,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            vm.buildError?.let { err ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Text(
                        err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            when {
                vm.buildRunning -> OutlinedButton(
                    onClick = { vm.cancelBuild() },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Stop (progress is kept)") }

                vm.buildFinished && id != null -> {
                    var editingSkin by remember { mutableStateOf(false) }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Campaign Review", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            val k = vm.buildReviewKnobs
                            Text(
                                "Knobs: Scale=${k.scale} • Shape=${k.shape} • Drive=${k.drive} • Clock=${k.clockUnit} • Tone=${k.tone} • Naming=${k.naming}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            HorizontalDivider()
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Setting Skin", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                TextButton(onClick = {
                                    if (editingSkin) {
                                        vm.saveEditedSkin(id, vm.buildReviewSkinText)
                                    }
                                    editingSkin = !editingSkin
                                }) {
                                    Text(if (editingSkin) "Save Skin" else "Edit Skin")
                                }
                            }
                            if (editingSkin) {
                                OutlinedTextField(
                                    value = vm.buildReviewSkinText,
                                    onValueChange = { vm.buildReviewSkinText = it },
                                    minLines = 6,
                                    maxLines = 14,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                Text(
                                    vm.buildReviewSkinText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                vm.saveEditedSkin(id, vm.buildReviewSkinText)
                                vm.startBuiltCampaign(id)
                                onStartPlaying()
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Start") }
                        OutlinedButton(
                            onClick = { vm.rebuildCampaign(id) },
                            modifier = Modifier.weight(1f)
                        ) { Text("Rebuild") }
                    }
                    OutlinedButton(
                        onClick = { onOpenNotes(id) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("View campaign notes") }
                }

                id != null -> Button(
                    onClick = { vm.resumeCampaignBuild(id) },
                    enabled = vm.ready && !vm.busy,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Resume build") }
            }
        }
    }
}

